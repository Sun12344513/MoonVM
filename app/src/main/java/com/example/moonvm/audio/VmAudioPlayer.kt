package com.example.moonvm.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket

data class VmAudioState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val muted: Boolean = false,
    val volume: Float = 0.85f,
    val host: String = "127.0.0.1",
    val port: Int = 4714,
    val statusText: String = "Audio Off"
)

/**
 * Real TCP PCM Audio receiver using Android AudioTrack.
 * Connects to Termux PulseAudio module-simple-protocol-tcp
 * (rate=44100 format=s16le channels=2 source=auto_null.monitor record=true port=4714 listen=127.0.0.1)
 * to play live guest VM sound directly from Android speakers.
 */
class VmAudioPlayer {

    private val _state = MutableStateFlow(VmAudioState())
    val state: StateFlow<VmAudioState> = _state.asStateFlow()

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var track: AudioTrack? = null

    private var job: Job? = null

    fun setMuted(muted: Boolean) {
        _state.value = _state.value.copy(muted = muted)
        applyGain()
    }

    fun setVolume(volume: Float) {
        _state.value = _state.value.copy(volume = volume.coerceIn(0f, 1f))
        applyGain()
    }

    private fun applyGain() {
        val t = track ?: return
        val s = _state.value
        val gain = if (s.muted) 0f else s.volume
        runCatching { t.setVolume(gain) }
    }

    fun connect(scope: CoroutineScope, host: String = "127.0.0.1", port: Int = 4714) {
        disconnect()
        _state.value = _state.value.copy(
            host = host,
            port = port,
            connecting = true,
            connected = false,
            statusText = "Connecting $host:$port..."
        )
        job = scope.launch(Dispatchers.IO) {
            try {
                val s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), 3500)
                s.soTimeout = 0
                socket = s

                val sampleRate = 44100
                val channelMask = AudioFormat.CHANNEL_OUT_STEREO
                val encoding = AudioFormat.ENCODING_PCM_16BIT
                val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding).coerceAtLeast(8192)
                val audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(encoding)
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelMask)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track = audioTrack
                applyGain()
                audioTrack.play()

                _state.value = _state.value.copy(
                    connected = true,
                    connecting = false,
                    statusText = "Live Audio ($host:$port)"
                )

                val input = s.getInputStream()
                val buffer = ByteArray(4096)
                while (isActive && !s.isClosed) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    audioTrack.write(buffer, 0, read)
                }
                disconnect("Stream closed")
            } catch (e: Exception) {
                disconnect("Audio unavailable: ${e.message?.take(48) ?: "no stream"}")
            }
        }
    }

    fun disconnect(reason: String = "Audio Off") {
        job?.cancel()
        job = null
        runCatching { socket?.close() }
        socket = null
        runCatching {
            track?.stop()
            track?.release()
        }
        track = null
        _state.value = _state.value.copy(
            connected = false,
            connecting = false,
            statusText = reason
        )
    }
}
