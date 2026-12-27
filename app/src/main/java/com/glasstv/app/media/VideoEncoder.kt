package com.glasstv.app.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.view.Surface
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Low-latency H.264 surface encoder locked at 1920x1080 @ 30 fps.
 *  - No B-frames
 *  - Prepends cached SPS/PPS codec config to every IDR keyframe
 *  - Repeats previous frame when idle (100 ms)
 *  - Supports on-demand keyframes and dynamic bitrate updates
 */
class VideoEncoder(
    private val width: Int = 1920,
    private val height: Int = 1080,
    private val fps: Int = 30,
    private val initialBitrateBps: Int = 8_000_000,
    private val onEncodedFrame: (data: ByteArray, isKeyFrame: Boolean, ptsUs: Long) -> Unit,
    private val onLateFrameDropped: () -> Unit,
    private val onLog: (String) -> Unit,
) {
    private var codec: MediaCodec? = null
    private var drainThread: Thread? = null
    private val running = AtomicBoolean(false)

    @Volatile
    private var codecConfigBytes: ByteArray? = null

    var inputSurface: Surface? = null
        private set

    fun start(): Surface {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, initialBitrateBps)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L) // 100ms idle repeat
            setInteger(MediaFormat.KEY_LATENCY, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileMain)
            setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel41)
        }

        val enc = tryConfigureEncoder(format) ?: run {
            // Fallback without explicit CBR/profile/level if device rejects Main/4.1 or CBR
            val fallback = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, initialBitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
                setInteger(MediaFormat.KEY_LATENCY, 0)
            }
            onLog("Encoder: falling back to default H.264 profile/level")
            tryConfigureEncoder(fallback)
                ?: throw IllegalStateException("Failed to configure H.264 encoder for ${width}x${height}")
        }

        val surface = enc.createInputSurface()
        enc.start()

        codec = enc
        inputSurface = surface
        running.set(true)

        drainThread = Thread(::drainLoop, "GlassTV-VideoEncoder").apply { start() }
        onLog("Encoder started: ${enc.name} (${width}x${height}@${fps}fps, ${initialBitrateBps / 1_000_000f} Mbps)")
        return surface
    }

    private fun tryConfigureEncoder(format: MediaFormat): MediaCodec? {
        return try {
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc
        } catch (e: Exception) {
            onLog("Encoder config rejected: ${e.message}")
            null
        }
    }

    fun requestKeyFrame() {
        val enc = codec ?: return
        try {
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            }
            enc.setParameters(params)
        } catch (_: Exception) {
        }
    }

    fun setBitrate(bitrateBps: Int) {
        val enc = codec ?: return
        try {
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitrateBps)
            }
            enc.setParameters(params)
        } catch (_: Exception) {
        }
    }

    fun stop() {
        running.set(false)
        try {
            drainThread?.join(1500L)
        } catch (_: Exception) {
        }
        drainThread = null

        try {
            codec?.stop()
        } catch (_: Exception) {
        }
        try {
            codec?.release()
        } catch (_: Exception) {
        }
        codec = null

        try {
            inputSurface?.release()
        } catch (_: Exception) {
        }
        inputSurface = null
        codecConfigBytes = null
        onLog("Encoder stopped")
    }

    private fun drainLoop() {
        val enc = codec ?: return
        val info = MediaCodec.BufferInfo()
        val frameIntervalUs = 1_000_000L / fps
        var lastEmittedPtsUs = -1L

        while (running.get()) {
            val outIndex = try {
                enc.dequeueOutputBuffer(info, 25_000L)
            } catch (_: Exception) {
                break
            }

            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val fmt = enc.outputFormat
                    extractCodecConfig(fmt)?.let {
                        codecConfigBytes = it
                        onLog("Encoder: cached SPS/PPS (${it.size} bytes) from output format")
                    }
                }

                outIndex >= 0 -> {
                    val outBuf: ByteBuffer? = enc.getOutputBuffer(outIndex)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val bytes = ByteArray(info.size)
                        outBuf.get(bytes)

                        val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        val isKey = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0

                        if (isConfig) {
                            codecConfigBytes = bytes
                        } else {
                            // Drop stale non-keyframe if encoder queued multiple frames behind schedule
                            val isTooSoon = lastEmittedPtsUs >= 0L && (info.presentationTimeUs - lastEmittedPtsUs) < (frameIntervalUs / 3)
                            if (isTooSoon && !isKey) {
                                onLateFrameDropped()
                            } else {
                                lastEmittedPtsUs = info.presentationTimeUs
                                val payload = if (isKey && codecConfigBytes != null) {
                                    val cfg = codecConfigBytes!!
                                    ByteArray(cfg.size + bytes.size).also {
                                        System.arraycopy(cfg, 0, it, 0, cfg.size)
                                        System.arraycopy(bytes, 0, it, cfg.size, bytes.size)
                                    }
                                } else {
                                    bytes
                                }
                                onEncodedFrame(payload, isKey, info.presentationTimeUs)
                            }
                        }
                    }
                    enc.releaseOutputBuffer(outIndex, false)
                }
            }
        }
    }

    private fun extractCodecConfig(fmt: MediaFormat): ByteArray? {
        val out = ByteArrayOutputStream()
        listOf("csd-0", "csd-1").forEach { key ->
            if (fmt.containsKey(key)) {
                val bb = fmt.getByteBuffer(key) ?: return@forEach
                val dup = bb.duplicate()
                val arr = ByteArray(dup.remaining())
                dup.get(arr)
                out.write(arr)
            }
        }
        return if (out.size() > 0) out.toByteArray() else null
    }
}
