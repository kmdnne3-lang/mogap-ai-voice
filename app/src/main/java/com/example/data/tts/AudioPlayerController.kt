package com.example.data.tts

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class PlayerState(
    val activeRecordId: String? = null,
    val activeTitle: String = "",
    val activeVoiceLabel: String = "",
    val activeFormat: String = "wav",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val peaks: List<Float> = emptyList()
) {
    val progress: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

class AudioPlayerController(private val scope: CoroutineScope) {
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    fun playOrToggle(
        recordId: String,
        title: String,
        voiceLabel: String,
        format: String,
        file: File,
        peaks: List<Float>,
        speed: Float = 1.0f,
        pitch: Float = 1.0f,
        volume: Float = 1.0f
    ) {
        val current = _state.value
        val mp = mediaPlayer
        if (current.activeRecordId == recordId && mp != null) {
            if (mp.isPlaying) {
                mp.pause()
                stopProgressTicker()
                _state.update { it.copy(isPlaying = false, positionMs = mp.currentPosition.toLong()) }
            } else {
                applyPlaybackParams(mp, speed, pitch, volume)
                mp.start()
                startProgressTicker()
                _state.update { it.copy(isPlaying = true) }
            }
            return
        }

        stop()
        val newPlayer = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setDataSource(file.absolutePath)
            setOnPreparedListener { player ->
                applyPlaybackParams(player, speed, pitch, volume)
                player.start()
                _state.value = PlayerState(
                    activeRecordId = recordId,
                    activeTitle = title,
                    activeVoiceLabel = voiceLabel,
                    activeFormat = format,
                    isPlaying = true,
                    positionMs = 0L,
                    durationMs = player.duration.toLong().coerceAtLeast(1L),
                    peaks = peaks
                )
                startProgressTicker()
            }
            setOnCompletionListener {
                stopProgressTicker()
                _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
            }
            setOnErrorListener { _, _, _ ->
                stopProgressTicker()
                _state.update { it.copy(isPlaying = false) }
                true
            }
            prepareAsync()
        }
        mediaPlayer = newPlayer
    }

    fun seekTo(fraction: Float) {
        val mp = mediaPlayer ?: return
        val dur = mp.duration.toLong().coerceAtLeast(0L)
        val target = (dur * fraction.coerceIn(0f, 1f)).toInt()
        runCatching {
            mp.seekTo(target)
            _state.update { it.copy(positionMs = target.toLong()) }
        }
    }

    fun updateLiveParams(speed: Float, pitch: Float, volume: Float) {
        val mp = mediaPlayer ?: return
        applyPlaybackParams(mp, speed, pitch, volume)
    }

    private fun applyPlaybackParams(mp: MediaPlayer, speed: Float, pitch: Float, volume: Float) {
        val vol = volume.coerceIn(0.05f, 1.0f)
        runCatching { mp.setVolume(vol, vol) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val params = PlaybackParams()
                    .setSpeed(speed.coerceIn(0.5f, 2.0f))
                    .setPitch(pitch.coerceIn(0.5f, 2.0f))
                mp.playbackParams = params
            }
        }
    }

    private fun startProgressTicker() {
        stopProgressTicker()
        progressJob = scope.launch {
            while (true) {
                val mp = mediaPlayer
                if (mp != null && runCatching { mp.isPlaying }.getOrDefault(false)) {
                    _state.update {
                        it.copy(
                            positionMs = mp.currentPosition.toLong(),
                            durationMs = mp.duration.toLong().coerceAtLeast(it.durationMs)
                        )
                    }
                }
                delay(60L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }

    fun stop() {
        stopProgressTicker()
        mediaPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
        _state.update { it.copy(isPlaying = false, positionMs = 0L) }
    }

    fun release() {
        stop()
        _state.value = PlayerState()
    }
}
