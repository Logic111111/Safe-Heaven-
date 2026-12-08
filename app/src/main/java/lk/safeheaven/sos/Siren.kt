package lk.safeheaven.sos

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.sin

/**
 * Loud deterrent: a rising and falling siren on the alarm stream at full volume, plus the torch
 * flashing once a second (slow on purpose: fast strobes can trigger seizures). Only ever started by her.
 */
object Siren {
    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on

    fun toggle(ctx: Context) = if (_on.value) stop() else start(ctx)

    fun stop() {
        _on.value = false
    }

    fun start(ctx: Context) {
        if (_on.value) return
        _on.value = true
        val app = ctx.applicationContext
        Thread {
            val am = app.getSystemService(AudioManager::class.java)
            val before = am.getStreamVolume(AudioManager.STREAM_ALARM)
            runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
            val cams = app.getSystemService(CameraManager::class.java)
            val torch = runCatching {
                cams.cameraIdList.firstOrNull { cams.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            }.getOrNull()
            val rate = 22_050
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(rate)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            val chunk = ShortArray(rate / 10) // 100 ms
            var phase = 0.0
            var sample = 0L
            var chunks = 0
            try {
                track.play()
                while (_on.value) {
                    for (i in chunk.indices) {
                        val cycle = (sample % (rate * 2)) / (rate * 2.0) // 2 s up, down
                        val freq = 700 + 900 * (if (cycle < 0.5) cycle * 2 else (1 - cycle) * 2)
                        phase = (phase + 2 * PI * freq / rate) % (2 * PI)
                        chunk[i] = (sin(phase) * 30_000).toInt().toShort()
                        sample++
                    }
                    track.write(chunk, 0, chunk.size) // blocks, so this loop runs in real time
                    if (torch != null && chunks % 5 == 0) runCatching { cams.setTorchMode(torch, (chunks / 5) % 2 == 0) }
                    chunks++
                }
            } finally {
                runCatching { track.stop() }
                track.release()
                if (torch != null) runCatching { cams.setTorchMode(torch, false) }
                runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, before, 0) }
                _on.value = false
            }
        }.apply { name = "siren"; start() }
    }
}
