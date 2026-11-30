package com.tempchat.app.transfer

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.tempchat.app.protocol.AttachmentKind
import com.tempchat.app.protocol.AttachmentMetadata
import com.tempchat.app.protocol.AttachmentProtocol
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import java.util.UUID

sealed interface PreparedAttachmentResult {
    data class Ready(
        val metadata: AttachmentMetadata,
        val uri: Uri,
    ) : PreparedAttachmentResult

    data class Invalid(val message: String) : PreparedAttachmentResult
}

/**
 * Resolves metadata and streams user-selected documents into/out of TempChat's private temporary storage
 * without loading entire files into RAM.
 */
object AttachmentFileHelper {

    fun inspectDocumentUri(
        contentResolver: ContentResolver,
        uri: Uri,
    ): PreparedAttachmentResult {
        var displayName = "lampiran"
        var reportedSize = -1L

        try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) {
                        val rawName = cursor.getString(nameIndex)
                        if (!rawName.isNullOrBlank()) {
                            displayName = rawName
                        }
                    }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        reportedSize = cursor.getLong(sizeIndex)
                    }
                }
            }
        } catch (_: SecurityException) {
            return PreparedAttachmentResult.Invalid("Tidak memiliki izin membaca file yang dipilih.")
        }

        if (reportedSize == 0L) {
            return PreparedAttachmentResult.Invalid("File kosong (0 byte) tidak dapat dikirim.")
        }

        if (reportedSize > AttachmentProtocol.MAX_ATTACHMENT_BYTES) {
            return PreparedAttachmentResult.Invalid(
                "Ukuran file melebihi batas maksimal 25 MB untuk transfer Bluetooth."
            )
        }

        val resolvedSize = if (reportedSize > 0L) {
            reportedSize
        } else {
            measureStreamSizeBounded(contentResolver, uri)
                ?: return PreparedAttachmentResult.Invalid(
                    "Ukuran file tidak dapat dibaca atau melebihi batas maksimal 25 MB."
                )
        }

        if (resolvedSize <= 0L) {
            return PreparedAttachmentResult.Invalid("File kosong (0 byte) tidak dapat dikirim.")
        }

        val mimeType = contentResolver.getType(uri)?.takeIf { it.isNotBlank() }
            ?: "application/octet-stream"

        val detectedKind = if (mimeType.startsWith("image/")) {
            AttachmentKind.PHOTO
        } else {
            AttachmentKind.FILE
        }

        return PreparedAttachmentResult.Ready(
            metadata = AttachmentMetadata(
                id = UUID.randomUUID().toString(),
                fileName = displayName,
                mimeType = mimeType,
                sizeBytes = resolvedSize,
                kind = detectedKind,
                durationMillis = null,
            ),
            uri = uri,
        )
    }

    fun copyUriToTempFile(
        contentResolver: ContentResolver,
        uri: Uri,
        destinationFile: File,
        expectedSizeBytes: Long,
    ): Long {
        val buffer = ByteArray(AttachmentProtocol.CHUNK_SIZE_BYTES)
        var totalCopied = 0L
        val input = if (uri.scheme == ContentResolver.SCHEME_FILE || uri.scheme == null) {
            val path = uri.path ?: throw IOException("Path file tidak valid.")
            FileInputStream(File(path))
        } else {
            contentResolver.openInputStream(uri)
                ?: throw IOException("File sumber tidak dapat dibuka.")
        }

        input.use { source ->
            FileOutputStream(destinationFile).use { target ->
                while (true) {
                    val read = source.read(buffer)
                    if (read == -1) break
                    totalCopied += read
                    if (totalCopied > AttachmentProtocol.MAX_ATTACHMENT_BYTES) {
                        throw IOException("Ukuran file melebihi batas maksimal 25 MB.")
                    }
                    target.write(buffer, 0, read)
                }
                target.flush()
            }
        }
        if (totalCopied <= 0L || (expectedSizeBytes > 0L && totalCopied != expectedSizeBytes)) {
            throw IOException("Ukuran file berubah atau tidak terbaca penuh.")
        }
        return totalCopied
    }

    fun exportTempFileToUri(
        contentResolver: ContentResolver,
        sourceFile: File,
        destinationUri: Uri,
    ) {
        val output = contentResolver.openOutputStream(destinationUri)
            ?: throw IOException("Lokasi penyimpanan tujuan tidak dapat dibuka.")
        output.use { dest ->
            exportTempFileToStream(sourceFile, dest)
        }
    }

    fun exportTempFileToStream(
        sourceFile: File,
        destinationStream: OutputStream,
    ) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            throw IOException("File sementara tidak ditemukan atau sudah dibersihkan.")
        }
        val buffer = ByteArray(AttachmentProtocol.CHUNK_SIZE_BYTES)
        FileInputStream(sourceFile).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                destinationStream.write(buffer, 0, read)
            }
            destinationStream.flush()
        }
    }

    fun formatByteSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.getDefault(), "%.2f MB", mb)
    }

    private fun measureStreamSizeBounded(
        contentResolver: ContentResolver,
        uri: Uri,
    ): Long? {
        val buffer = ByteArray(AttachmentProtocol.CHUNK_SIZE_BYTES)
        var total = 0L
        return try {
            val input = contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                while (true) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > AttachmentProtocol.MAX_ATTACHMENT_BYTES) {
                        return null
                    }
                }
            }
            total
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }
}
