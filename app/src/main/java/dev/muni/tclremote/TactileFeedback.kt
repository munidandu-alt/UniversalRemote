package dev.muni.tclremote

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.HapticFeedbackConstants
import android.view.View
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Generates a subtle, warm rubber-dome tactile click sound in memory (no audio files needed)
 * and pairs it with crisp Android haptic feedback so every press feels like a real TV remote.
 */
class TactileFeedback {
    var hapticsEnabled: Boolean = true
    var soundEnabled: Boolean = true

    private var track: AudioTrack? = null
    private val sampleRate = 22050
    private val clickSamples: ShortArray by lazy { synthesizeRubberClick() }

    private fun synthesizeRubberClick(): ShortArray {
        // 14 ms damped low-mid thock + tiny crisp contact transient (like a soft rubber TV key)
        val count = (sampleRate * 0.014).toInt()
        val buf = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 360.0)
            val body = sin(2.0 * PI * 420.0 * t) * 0.65
            val snap = sin(2.0 * PI * 1450.0 * t) * exp(-t * 900.0) * 0.35
            val sample = ((body + snap) * env * 11_000.0).toInt().coerceIn(-32767, 32767)
            buf[i] = sample.toShort()
        }
        return buf
    }

    private fun ensureTrack(): AudioTrack? {
        track?.let { return it }
        return try {
            val bytes = clickSamples.size * 2
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(bytes)
                .build()
            t.write(clickSamples, 0, clickSamples.size)
            track = t
            t
        } catch (_: Throwable) {
            null
        }
    }

    fun trigger(view: View?, heavy: Boolean = false) {
        if (hapticsEnabled) {
            val constant = if (heavy) {
                HapticFeedbackConstants.LONG_PRESS
            } else {
                HapticFeedbackConstants.VIRTUAL_KEY
            }
            view?.performHapticFeedback(constant)
        }
        if (soundEnabled) {
            try {
                val t = ensureTrack() ?: return
                if (t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    t.stop()
                }
                t.reloadStaticData()
                t.play()
            } catch (_: Throwable) {
            }
        }
    }

    fun release() {
        try { track?.release() } catch (_: Throwable) {}
        track = null
    }
}
