package com.tempchat.app.media

import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import com.tempchat.app.protocol.AttachmentProtocol
import com.tempchat.app.storage.TempStorageCleaner
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID

sealed interface VoiceRecordingStopResult {
    data class Recorded(
        val file: File,
        val durationMillis: Long,
        val sizeBytes: Long,
    ) : VoiceRecordingStopResult

    data class Invalid(val message: String) : VoiceRecordingStopResult
}

/**
 * Records voice notes into TempChat's private temporary directory using AAC/M4A.
 */
class VoiceNoteRecorder(
    private val context: Context,
    private val storageCleaner: TempStorageCleaner,
) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtElapsedMillis: Long = 0L

    fun hasMicrophoneHardware(): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
    }

    fun startRecording(): Result<Unit> {
        if (!hasMicrophoneHardware()) {
            return Result.failure(IllegalStateException("Perangkat ini tidak memiliki mikrofon."))
        }
        cancelRecording()

        val id = UUID.randomUUID().toString()
        val targetFile = storageCleaner.createTempAttachmentFile(
            attachmentId = id,
            fileName = "voice_note.m4a",
            directionPrefix = "rec",
        )

        val instance = createMediaRecorder()
        return try {
            instance.setAudioSource(MediaRecorder.AudioSource.MIC)
            instance.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            instance.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            instance.setAudioSamplingRate(44_100)
            instance.setAudioEncodingBitRate(64_000)
            instance.setOutputFile(targetFile.absolutePath)
            instance.prepare()
            instance.start()

            recorder = instance
            outputFile = targetFile
            startedAtElapsedMillis = SystemClock.elapsedRealtime()
            Result.success(Unit)
        } catch (_: IOException) {
            safeReleaseRecorder(instance)
            storageCleaner.deleteTempFile(targetFile.absolutePath)
            Result.failure(IOException("Gagal memulai perekaman mikrofon."))
        } catch (_: RuntimeException) {
            safeReleaseRecorder(instance)
            storageCleaner.deleteTempFile(targetFile.absolutePath)
            Result.failure(IllegalStateException("Mikrofon sedang dipakai aplikasi lain atau tidak tersedia."))
        }
    }

    fun stopRecording(): VoiceRecordingStopResult {
        val activeRecorder = recorder ?: return VoiceRecordingStopResult.Invalid("Tidak ada rekaman aktif.")
        val targetFile = outputFile
        val elapsedMillis = (SystemClock.elapsedRealtime() - startedAtElapsedMillis).coerceAtLeast(0L)

        recorder = null
        outputFile = null
        startedAtElapsedMillis = 0L

        return try {
            activeRecorder.stop()
            safeReleaseRecorder(activeRecorder)

            if (targetFile == null || !targetFile.exists() || targetFile.length() <= 0L) {
                storageCleaner.deleteTempFile(targetFile?.absolutePath)
                VoiceRecordingStopResult.Invalid("Rekaman suara kosong atau terlalu singkat.")
            } else if (targetFile.length() > AttachmentProtocol.MAX_ATTACHMENT_BYTES) {
                storageCleaner.deleteTempFile(targetFile.absolutePath)
                VoiceRecordingStopResult.Invalid("Ukuran rekaman suara melebihi batas 25 MB.")
            } else {
                VoiceRecordingStopResult.Recorded(
                    file = targetFile,
                    durationMillis = elapsedMillis.coerceAtLeast(500L),
                    sizeBytes = targetFile.length(),
                )
            }
        } catch (_: RuntimeException) {
            safeReleaseRecorder(activeRecorder)
            storageCleaner.deleteTempFile(targetFile?.absolutePath)
            VoiceRecordingStopResult.Invalid("Rekaman terlalu singkat. Tahan lebih lama sebelum berhenti.")
        }
    }

    fun cancelRecording() {
        val activeRecorder = recorder
        val targetFile = outputFile
        recorder = null
        outputFile = null
        startedAtElapsedMillis = 0L

        if (activeRecorder != null) {
            try {
                activeRecorder.stop()
            } catch (_: RuntimeException) {
                // Ignore stop failure during cancellation.
            }
            safeReleaseRecorder(activeRecorder)
        }
        storageCleaner.deleteTempFile(targetFile?.absolutePath)
    }

    @Suppress("DEPRECATION")
    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            MediaRecorder()
        }
    }

    private fun safeReleaseRecorder(instance: MediaRecorder) {
        try {
            instance.reset()
        } catch (_: RuntimeException) {
            // Safe reset.
        }
        try {
            instance.release()
        } catch (_: RuntimeException) {
            // Safe release.
        }
    }

    companion object {
        fun formatDuration(millis: Long): String {
            val totalSeconds = (millis.coerceAtLeast(0L) / 1000L).toInt()
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
        }
    }
}
