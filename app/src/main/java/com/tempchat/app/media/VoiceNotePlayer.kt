package com.tempchat.app.media

import android.media.MediaPlayer
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class VoicePlaybackState(
    val activeItemId: String? = null,
    val isPlaying: Boolean = false,
    val positionMillis: Long = 0L,
    val durationMillis: Long = 0L,
    val errorMessage: String? = null,
)

/**
 * Single-instance audio player for voice note preview and received chat voice notes.
 */
class VoiceNotePlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    private var player: MediaPlayer? = null
    private var tickerJob: Job? = null

    fun togglePlayback(itemId: String, filePath: String, fallbackDurationMillis: Long = 0L) {
        val current = _playbackState.value
        if (current.activeItemId == itemId && player != null) {
            if (current.isPlaying) {
                pauseCurrent()
            } else {
                resumeCurrent()
            }
            return
        }
        startNew(itemId, filePath, fallbackDurationMillis)
    }

    fun stop() {
        tickerJob?.cancel()
        tickerJob = null
        val active = player
        player = null
        if (active != null) {
            try {
                if (active.isPlaying) {
                    active.stop()
                }
            } catch (_: IllegalStateException) {
                // Ignore invalid state.
            }
            try {
                active.release()
            } catch (_: RuntimeException) {
                // Safe release.
            }
        }
        _playbackState.value = VoicePlaybackState()
    }

    private fun startNew(itemId: String, filePath: String, fallbackDurationMillis: Long) {
        stop()
        val file = File(filePath)
        if (!file.exists() || file.length() <= 0L) {
            _playbackState.value = VoicePlaybackState(
                errorMessage = "File rekaman suara tidak ditemukan atau sudah dihapus."
            )
            return
        }

        val mediaPlayer = MediaPlayer()
        try {
            mediaPlayer.setDataSource(file.absolutePath)
            mediaPlayer.prepare()
            val totalDuration = mediaPlayer.duration.toLong()
                .takeIf { it > 0L } ?: fallbackDurationMillis

            mediaPlayer.setOnCompletionListener {
                stop()
            }
            mediaPlayer.start()
            player = mediaPlayer
            _playbackState.value = VoicePlaybackState(
                activeItemId = itemId,
                isPlaying = true,
                positionMillis = 0L,
                durationMillis = totalDuration,
            )
            startTicker()
        } catch (_: IOException) {
            mediaPlayer.release()
            _playbackState.value = VoicePlaybackState(
                errorMessage = "Audio voice note tidak dapat diputar."
            )
        } catch (_: RuntimeException) {
            mediaPlayer.release()
            _playbackState.value = VoicePlaybackState(
                errorMessage = "Gagal memutar voice note."
            )
        }
    }

    private fun pauseCurrent() {
        val active = player ?: return
        try {
            if (active.isPlaying) {
                active.pause()
            }
            tickerJob?.cancel()
            _playbackState.update {
                it.copy(
                    isPlaying = false,
                    positionMillis = active.currentPosition.toLong(),
                )
            }
        } catch (_: IllegalStateException) {
            stop()
        }
    }

    private fun resumeCurrent() {
        val active = player ?: return
        try {
            active.start()
            _playbackState.update { it.copy(isPlaying = true) }
            startTicker()
        } catch (_: IllegalStateException) {
            stop()
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val active = player ?: break
                val pos = try {
                    active.currentPosition.toLong()
                } catch (_: IllegalStateException) {
                    break
                }
                _playbackState.update { it.copy(positionMillis = pos) }
                delay(200L)
            }
        }
    }
}
