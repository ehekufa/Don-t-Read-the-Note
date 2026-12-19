package com.dontreadnote.game

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Лёгкие звуки без файлов: тон и шум генерируются через AudioTrack.
 * Свист прыжка, стук, перелистывание, глитч, фанфары — как в Igra.md.
 */
class SoundManager {

    var enabled: Boolean = true

    private fun playTone(freq: Float, durationMs: Int, square: Boolean = false, volume: Float = 0.12f, slideTo: Float? = null) {
        if (!enabled) return
        try {
            val rate = 22050
            val n = (rate * durationMs / 1000)
            val data = ShortArray(n)
            for (i in 0 until n) {
                val t = i.toFloat() / rate
                val f = if (slideTo != null) {
                    freq + (slideTo - freq) * (i.toFloat() / n)
                } else freq
                val env = 1f - (i.toFloat() / n)
                val v = if (square) {
                    if (sin(2 * PI * f * t) >= 0) 1.0 else -1.0
                } else {
                    sin(2 * PI * f * t)
                }
                data[i] = (v * env * volume * Short.MAX_VALUE).toInt().toShort()
            }
            playPcm(data, rate)
        } catch (_: Exception) {
        }
    }

    private fun playNoise(durationMs: Int, volume: Float = 0.10f) {
        if (!enabled) return
        try {
            val rate = 22050
            val n = (rate * durationMs / 1000)
            val data = ShortArray(n)
            for (i in 0 until n) {
                val env = 1f - (i.toFloat() / n)
                data[i] = ((Random.nextFloat() * 2f - 1f) * env * volume * Short.MAX_VALUE).toInt().toShort()
            }
            playPcm(data, rate)
        } catch (_: Exception) {
        }
    }

    private fun playPcm(data: ShortArray, rate: Int) {
        val minBuf = AudioTrack.getMinBufferSize(
            rate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = maxOf(minBuf, data.size * 2)
        val track = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        } else {
            @Suppress("DEPRECATION")
            AudioTrack(
                AudioManager.STREAM_MUSIC,
                rate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize,
                AudioTrack.MODE_STATIC
            )
        }
        track.write(data, 0, data.size)
        track.play()
        track.setPlaybackParams(track.playbackParams.apply { speed = 1f })
        // Освобождаем чуть позже, чтобы звук успел доиграть.
        Thread {
            Thread.sleep((data.size.toLong() * 1000 / rate) + 120)
            try {
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
        }.start()
    }

    fun jump() = playTone(500f, 180, slideTo = 900f)
    fun doubleJump() = playTone(700f, 180, slideTo = 1200f)
    fun thud() {
        playTone(120f, 180, volume = 0.22f, slideTo = 60f)
        playNoise(80, 0.14f)
    }
    fun page() = playNoise(120, 0.09f)
    fun glitch() {
        playTone(1200f, 50, square = true, volume = 0.07f)
        playTone(300f, 50, square = true, volume = 0.07f)
        playTone(1500f, 50, square = true, volume = 0.07f)
    }
    fun bonus() {
        playTone(880f, 120)
        playTone(1320f, 160)
    }
    fun slip() = playTone(900f, 300, volume = 0.09f, slideTo = 200f)
    fun fanfare() {
        listOf(523f, 659f, 784f, 1046f).forEachIndexed { i, f ->
            Thread {
                Thread.sleep((i * 120).toLong())
                playTone(f, 220, volume = 0.14f)
            }.start()
        }
    }
}
