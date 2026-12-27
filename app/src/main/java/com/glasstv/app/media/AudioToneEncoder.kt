package com.glasstv.app.media

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates a 48 kHz stereo 16-bit PCM test tone synchronized to [streamOriginMs]
 * (a crisp 880 Hz beep for 80 ms every 1.000 second with 5 ms fade-in/out)
 * and encodes it to Opus for Cast Streaming audio.
 */
class AudioToneEncoder(
    private val streamOriginMs: Long,
    private val sampleRate: Int = 48_000,
    private val channels: Int = 2,
    private val bitrateBps: Int = 128_000,
    private val onEncodedAudio: (data: ByteArray, rtpTimestamp48k: Long) -> Unit,
    private val onLog: (String) -> Unit,
) {
    private var codec: MediaCodec? = null
    private var workerThread: Thread? = null
    private val running = AtomicBoolean(false)

    @Volatile
    var toneEnabled: Boolean = true

    fun start() {
        if (running.get()) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onLog("Audio: Opus MediaCodec requires Android 10+ (API 29)")
            return
        }

        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME_BYTES * 2)
        }

        val enc = try {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS).also {
                it.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                it.start()
            }
        } catch (e: Exception) {
            onLog("Audio: failed to start Opus encoder: ${e.message}")
            return
        }

        codec = enc
        running.set(true)
        workerThread = Thread(::runLoop, "GlassTV-AudioTone").apply { start() }
        onLog("Audio started: ${enc.name} (Opus ${sampleRate}Hz ${channels}ch, ${bitrateBps / 1000} kbps)")
    }

    fun stop() {
        running.set(false)
        try {
            workerThread?.join(1500L)
        } catch (_: Exception) {
        }
        workerThread = null
        try {
            codec?.stop()
        } catch (_: Exception) {
        }
        try {
            codec?.release()
        } catch (_: Exception) {
        }
        codec = null
        onLog("Audio stopped")
    }

    private fun runLoop() {
        val enc = codec ?: return
        val info = MediaCodec.BufferInfo()
        val pcmBuf = ByteArray(FRAME_BYTES)
        val pcmShorts = ByteBuffer.wrap(pcmBuf).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()

        // Start sample counter aligned with current elapsed time since streamOriginMs
        val initialElapsedMs = (SystemClock.elapsedRealtime() - streamOriginMs).coerceAtLeast(0L)
        var totalSamplesSent = (initialElapsedMs * sampleRate) / 1000L
        val nextFrameStartNs = SystemClock.elapsedRealtimeNanos()
        var frameIndex = 0L

        while (running.get()) {
            // Pace strictly to 20 ms per Opus frame against monotonic clock
            val targetNs = nextFrameStartNs + (frameIndex * 20_000_000L)
            val sleepMs = (targetNs - SystemClock.elapsedRealtimeNanos()) / 1_000_000L
            if (sleepMs > 1L) {
                try {
                    Thread.sleep(sleepMs)
                } catch (_: InterruptedException) {
                    break
                }
            }

            // Generate 960 stereo samples (20 ms @ 48 kHz)
            pcmShorts.clear()
            for (i in 0 until SAMPLES_PER_FRAME) {
                val samplePos = totalSamplesSent + i
                val msInSec = (samplePos % sampleRate) * 1000.0 / sampleRate
                val sampleVal: Short = if (toneEnabled && msInSec < BEEP_DURATION_MS) {
                    val env = when {
                        msInSec < FADE_MS -> msInSec / FADE_MS
                        msInSec > BEEP_DURATION_MS - FADE_MS -> (BEEP_DURATION_MS - msInSec) / FADE_MS
                        else -> 1.0
                    }
                    val phase = 2.0 * PI * TONE_HZ * (samplePos.toDouble() / sampleRate)
                    (sin(phase) * env * AMPLITUDE).toInt().toShort()
                } else {
                    0
                }
                pcmShorts.put(sampleVal) // L
                pcmShorts.put(sampleVal) // R
            }

            val ptsUs = (totalSamplesSent * 1_000_000L) / sampleRate
            totalSamplesSent += SAMPLES_PER_FRAME
            frameIndex++

            // Feed PCM to Opus encoder
            val inIdx = try {
                enc.dequeueInputBuffer(10_000L)
            } catch (_: Exception) {
                break
            }
            if (inIdx >= 0) {
                val inBuf = enc.getInputBuffer(inIdx)
                if (inBuf != null) {
                    inBuf.clear()
                    inBuf.put(pcmBuf)
                    enc.queueInputBuffer(inIdx, 0, pcmBuf.size, ptsUs, 0)
                }
            }

            // Drain encoded Opus packets
            while (running.get()) {
                val outIdx = try {
                    enc.dequeueOutputBuffer(info, 0L)
                } catch (_: Exception) {
                    break
                }
                if (outIdx < 0) break
                val outBuf = enc.getOutputBuffer(outIdx)
                if (outBuf != null && info.size > 0) {
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val opusBytes = ByteArray(info.size)
                        outBuf.get(opusBytes)
                        val rtpTs48k = (info.presentationTimeUs * 48L) / 1000L
                        onEncodedAudio(opusBytes, rtpTs48k)
                    }
                }
                enc.releaseOutputBuffer(outIdx, false)
            }
        }
    }

    companion object {
        const val SAMPLES_PER_FRAME = 960 // 20 ms at 48 kHz
        const val FRAME_BYTES = SAMPLES_PER_FRAME * 2 * 2 // stereo 16-bit PCM
        const val TONE_HZ = 880.0
        const val BEEP_DURATION_MS = 80.0
        const val FADE_MS = 5.0
        const val AMPLITUDE = 10_000.0 // comfortable ~30% peak amplitude
    }
}
