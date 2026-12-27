package com.glasstv.app.media

import android.app.Presentation
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

/**
 * Hosts a private 1920x1080 VirtualDisplay rendering directly into the MediaCodec input Surface
 * (no MediaProjection, no bitmap copies) and draws the Phase 1 moving test screen with timer.
 */
class TestScreenHost(
    private val context: Context,
    private val width: Int = 1920,
    private val height: Int = 1080,
    private val fps: Int = 30,
    private val streamOriginMs: Long = SystemClock.elapsedRealtime(),
) {
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: TestScreenPresentation? = null

    fun start(surface: Surface) {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        val dpi = if (width >= 1920) 320 else 213
        val vd = dm.createVirtualDisplay(
            "GlassTV-TestDisplay",
            width,
            height,
            dpi,
            surface,
            flags,
        )
        virtualDisplay = vd
        val pres = TestScreenPresentation(context, vd.display, width, height, fps, streamOriginMs)
        pres.show()
        presentation = pres
    }

    fun stop() {
        try {
            presentation?.dismiss()
        } catch (_: Exception) {
        }
        presentation = null
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null
    }
}

private class TestScreenPresentation(
    context: Context,
    display: Display,
    private val streamWidth: Int,
    private val streamHeight: Int,
    private val streamFps: Int,
    private val streamOriginMs: Long,
) : Presentation(context, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TestScreenView(context, streamWidth, streamHeight, streamFps, streamOriginMs))
    }
}

private class TestScreenView(
    context: Context,
    private val streamWidth: Int,
    private val streamHeight: Int,
    private val streamFps: Int,
    private val startMs: Long,
) : View(context) {
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var frameCounter = 0L
    private var nextFrameDeadlineNs = 0L
    private val targetFrameIntervalNs = 1_000_000_000L / streamFps.coerceAtLeast(1)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        isFakeBoldText = true
    }
    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val subClockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7DD3FC")
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val infoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
    }

    private val swatches = intArrayOf(
        Color.parseColor("#EF4444"),
        Color.parseColor("#F59E0B"),
        Color.parseColor("#22C55E"),
        Color.parseColor("#06B6D4"),
        Color.parseColor("#3B82F6"),
        Color.parseColor("#A855F7"),
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val scale = w / 1920f
        titlePaint.textSize = 52f * scale
        clockPaint.textSize = 160f * scale
        subClockPaint.textSize = 68f * scale
        infoPaint.textSize = 36f * scale
        ringPaint.strokeWidth = 6f * scale
        bgPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            Color.parseColor("#090E1A"),
            Color.parseColor("#111C33"),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val scale = w / 1920f
        val nowWall = System.currentTimeMillis()
        val elapsedMs = SystemClock.elapsedRealtime() - startMs
        frameCounter++

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Color bars along top edge for calibration & visual check
        val barH = 26f * scale
        val barW = w / swatches.size
        swatches.forEachIndexed { idx, col ->
            barPaint.color = col
            canvas.drawRect(idx * barW, 0f, (idx + 1) * barW, barH, barPaint)
        }

        val modeName = if (streamFps >= 60) "Smooth" else "Sharp"
        canvas.drawText(
            "GlassTV · Phase 2 A/V Sync ($modeName · ${streamWidth}×${streamHeight} @ ${streamFps}fps)",
            64f * scale,
            110f * scale,
            titlePaint,
        )

        // Wall clock with milliseconds (for delay photo comparison against phone screen)
        val wallStr = timeFmt.format(Date(nowWall))
        canvas.drawText(wallStr, w / 2f, h * 0.39f, clockPaint)

        // Elapsed timer
        val mins = (elapsedMs / 60_000L)
        val secs = (elapsedMs / 1_000L) % 60L
        val millis = elapsedMs % 1_000L
        val elapsedStr = String.format(Locale.US, "Elapsed  %02d:%02d.%03d", mins, secs, millis)
        canvas.drawText(elapsedStr, w / 2f, h * 0.50f, subClockPaint)

        // Visual flash synced to the exact 80 ms 880 Hz audio beep every 1.000 s
        val isBeeping = (elapsedMs % 1000L) < 80L
        if (isBeeping) {
            barPaint.color = Color.parseColor("#F59E0B")
            canvas.drawCircle(w / 2f, h * 0.80f, 38f * scale, barPaint)
            canvas.drawText("BEEP", w / 2f, h * 0.80f + 90f * scale, infoPaint)
        } else {
            barPaint.color = Color.parseColor("#1E293B")
            canvas.drawCircle(w / 2f, h * 0.80f, 24f * scale, barPaint)
        }

        // Smooth horizontal bouncing ball + sweep bar (makes stutter/drops immediately obvious)
        val tSec = elapsedMs / 1000.0
        val trackLeft = 140f * scale
        val trackRight = w - 140f * scale
        val trackY = h * 0.68f
        val trackW = trackRight - trackLeft
        val trackHalfH = 22f * scale

        barPaint.color = Color.parseColor("#1E293B")
        canvas.drawRoundRect(trackLeft, trackY - trackHalfH, trackRight, trackY + trackHalfH, trackHalfH, trackHalfH, barPaint)

        // 1-second sweep progress bar
        val sweepFrac = (elapsedMs % 1000L) / 1000f
        barPaint.color = Color.parseColor("#22C55E")
        canvas.drawRoundRect(trackLeft, trackY - trackHalfH, trackLeft + trackW * sweepFrac, trackY + trackHalfH, trackHalfH, trackHalfH, barPaint)

        // Bouncing orb
        val ballR = 46f * scale
        val ballX = trackLeft + ((sin(tSec * Math.PI) * 0.5 + 0.5) * trackW).toFloat()
        canvas.drawCircle(ballX, trackY, ballR, ballPaint)
        canvas.drawCircle(ballX, trackY, ballR, ringPaint)

        // Footer diagnostics
        canvas.drawText(
            "Frame #$frameCounter   ·   ${streamHeight}p${streamFps} Cast Streaming   ·   Compare clock with phone for delay",
            w / 2f,
            h - 90f * scale,
            infoPaint,
        )

        val nowNs = SystemClock.elapsedRealtimeNanos()
        if (nextFrameDeadlineNs == 0L) {
            nextFrameDeadlineNs = nowNs + targetFrameIntervalNs
        } else {
            nextFrameDeadlineNs += targetFrameIntervalNs
            if (nextFrameDeadlineNs < nowNs) {
                nextFrameDeadlineNs = nowNs + targetFrameIntervalNs
            }
        }
        val delayMs = ((nextFrameDeadlineNs - nowNs) / 1_000_000L).coerceAtLeast(1L)
        postInvalidateDelayed(delayMs)
    }
}
