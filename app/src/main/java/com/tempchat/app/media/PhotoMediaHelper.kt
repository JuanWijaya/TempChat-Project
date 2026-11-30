package com.tempchat.app.media

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Safe image decoding, EXIF orientation correction, and JPEG compression for ephemeral photos.
 */
object PhotoMediaHelper {

    fun hasCameraHardware(context: Context): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }

    fun decodeSampledBitmap(filePath: String, maxDimensionPx: Int): Bitmap? {
        val file = File(filePath)
        if (!file.exists() || file.length() <= 0L) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

        val rotated = applyExifOrientation(file.absolutePath, decoded)
        if (rotated !== decoded) {
            decoded.recycle()
        }
        return rotated
    }

    /**
     * Optimizes captured JPEG dimensions and quality for reliable Bluetooth Classic transfer.
     */
    fun optimizeCapturedJpeg(
        photoFile: File,
        maxDimensionPx: Int = 1600,
        jpegQuality: Int = 85,
    ): Long {
        if (!photoFile.exists() || photoFile.length() <= 0L) {
            throw IOException("File foto hasil kamera tidak ditemukan.")
        }

        val bitmap = decodeSampledBitmap(photoFile.absolutePath, maxDimensionPx)
            ?: throw IOException("Foto tidak dapat dibaca.")

        try {
            val scaled = scaleDownIfNeeded(bitmap, maxDimensionPx)
            try {
                FileOutputStream(photoFile).use { out ->
                    if (!scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)) {
                        throw IOException("Gagal menyimpan kompresi foto.")
                    }
                    out.flush()
                }
            } finally {
                if (scaled !== bitmap) {
                    scaled.recycle()
                }
            }
        } finally {
            bitmap.recycle()
        }
        return photoFile.length()
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val largest = maxOf(width, height)
        while ((largest / inSampleSize) > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun applyExifOrientation(filePath: String, bitmap: Bitmap): Bitmap {
        val orientation = try {
            ExifInterface(filePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } catch (_: IOException) {
            return bitmap
        }

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }

        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
