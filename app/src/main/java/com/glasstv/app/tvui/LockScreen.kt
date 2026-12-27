package com.glasstv.app.tvui

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasstv.app.data.LockWidgetType
import com.glasstv.app.data.TvState

/**
 * Phase 5 Lock Screen:
 *  - Atmospheric night/dusk wallpaper with soft blurred aurora glow
 *  - Large frosted glass clock with depth effect (foreground ridge silhouette drawn OVER clock base)
 *  - Date above the clock
 *  - Now Playing liquid-glass card with progress & playback status
 *  - Configurable widget grid arranged and toggled from the phone remote
 *
 * Uses identical dp sizing across Sharp (1080p30 @ 320 dpi) and Smooth (720p60 @ 213 dpi).
 */
@Composable
fun GlassLockScreen(
    state: TvState,
    clockText: String,
    dateText: String,
    dayOfWeek: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF071326),
                        Color(0xFF0F2744),
                        Color(0xFF1A3A5C),
                        Color(0xFF0A1628),
                    )
                )
            ),
    ) {
        // Blurred sky glow behind the clock
        val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(48.dp) else Modifier
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(blurMod),
        ) {
            Box(
                modifier = Modifier
                    .size(380.dp)
                    .align(Alignment.TopCenter)
                    .offset(y = (-40).dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFF38BDF8).copy(alpha = 0.42f), Color.Transparent)
                        ),
                        CircleShape,
                    ),
            )
            Box(
                modifier = Modifier
                    .size(300.dp)
                    .align(Alignment.CenterStart)
                    .offset(x = (-60).dp, y = (-30).dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFF818CF8).copy(alpha = 0.30f), Color.Transparent)
                        ),
                        CircleShape,
                    ),
            )
            Box(
                modifier = Modifier
                    .size(320.dp)
                    .align(Alignment.CenterEnd)
                    .offset(x = 80.dp, y = 10.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFF2DD4BF).copy(alpha = 0.28f), Color.Transparent)
                        ),
                        CircleShape,
                    ),
            )
        }

        // Layer 1: Date & giant frosted glass clock (BACK layer of depth effect)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = dateText.uppercase(),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
                color = Color(0xFFE0F2FE).copy(alpha = 0.90f),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = clockText.ifEmpty { "--:--" },
                style = TextStyle(
                    fontSize = 138.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-4).sp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.96f),
                            Color(0xFFBAE6FD).copy(alpha = 0.72f),
                            Color(0xFF7DD3FC).copy(alpha = 0.38f),
                        )
                    ),
                ),
            )
        }

        // Layer 2: Crisp foreground mountain/ridge silhouette drawn OVER the bottom edge of the clock
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Distant soft ridge
            val backRidge = Path().apply {
                moveTo(0f, h * 0.56f)
                cubicTo(w * 0.18f, h * 0.43f, w * 0.34f, h * 0.52f, w * 0.50f, h * 0.39f)
                cubicTo(w * 0.64f, h * 0.29f, w * 0.78f, h * 0.49f, w, h * 0.44f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = backRidge,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF10243E).copy(alpha = 0.88f),
                        Color(0xFF07111F).copy(alpha = 0.96f),
                    ),
                    startY = h * 0.30f,
                    endY = h,
                ),
            )

            // Foreground peak overlapping clock bottom center for depth separation
            val frontRidge = Path().apply {
                moveTo(0f, h * 0.66f)
                cubicTo(w * 0.20f, h * 0.55f, w * 0.37f, h * 0.59f, w * 0.51f, h * 0.42f)
                cubicTo(w * 0.61f, h * 0.31f, w * 0.76f, h * 0.58f, w, h * 0.62f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = frontRidge,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0D1D33),
                        Color(0xFF050A14),
                    ),
                    startY = h * 0.32f,
                    endY = h,
                ),
            )

            // Subtle moonlit rim highlight along the foreground peak edge
            val highlight = Path().apply {
                moveTo(w * 0.36f, h * 0.57f)
                cubicTo(w * 0.42f, h * 0.51f, w * 0.47f, h * 0.46f, w * 0.51f, h * 0.42f)
                cubicTo(w * 0.55f, h * 0.38f, w * 0.59f, h * 0.40f, w * 0.64f, h * 0.47f)
            }
            drawPath(
                path = highlight,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0xFF7DD3FC).copy(alpha = 0.55f),
                        Color.Transparent,
                    ),
                    start = Offset(w * 0.36f, h * 0.57f),
                    end = Offset(w * 0.64f, h * 0.47f),
                ),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f),
            )
        }

        // Layer 3: Bottom content — Now Playing card + configurable widget grid
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                // Now Playing glass card
                LiquidGlassPanel(
                    modifier = Modifier
                        .weight(1.15f)
                        .height(106.dp),
                    shape = RoundedCornerShape(20.dp),
                    fillAlpha = 0.16f,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // Album art gradient square
                        Box(
                            modifier = Modifier
                                .size(74.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF0284C7), Color(0xFF6366F1))
                                    )
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "♪",
                                fontSize = 30.sp,
                                color = Color.White.copy(alpha = 0.90f),
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = if (state.isPlaying) "NOW PLAYING" else "PAUSED",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp,
                                color = Color(0xFF7DD3FC),
                            )
                            Text(
                                text = state.nowPlayingTitle,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = state.nowPlayingArtist,
                                fontSize = 11.sp,
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(Color.White.copy(alpha = 0.22f)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(state.nowPlayingProgress)
                                        .height(4.dp)
                                        .background(Color(0xFF7DD3FC)),
                                )
                            }
                        }

                        Text(
                            text = if (state.isPlaying) "❚❚" else "▶",
                            fontSize = 16.sp,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }

                // Configurable widget grid (up to 4 widgets, arranged from the phone)
                if (state.enabledWidgets.isNotEmpty()) {
                    val rows = state.enabledWidgets.chunked(2)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rows.forEach { rowWidgets ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowWidgets.forEach { widget ->
                                    LockWidgetCard(
                                        type = widget,
                                        batteryPercent = state.phoneBatteryPercent,
                                        dateText = dateText,
                                        dayOfWeek = dayOfWeek,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowWidgets.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // Subtle unlock hint at bottom
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Tap Unlock on your phone remote",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.55f),
                )
            }
        }
    }
}

@Composable
private fun LockWidgetCard(
    type: LockWidgetType,
    batteryPercent: Int,
    dateText: String,
    dayOfWeek: String,
    modifier: Modifier = Modifier,
) {
    LiquidGlassPanel(
        modifier = modifier.height(49.dp),
        shape = RoundedCornerShape(14.dp),
        fillAlpha = 0.14f,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            when (type) {
                LockWidgetType.WEATHER -> {
                    Text(
                        text = "WEATHER",
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF7DD3FC),
                    )
                    Text(
                        text = "29°C · Clear sky",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                    )
                }

                LockWidgetType.SUNRISE_SUNSET -> {
                    Text(
                        text = "SUN",
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFCD34D),
                    )
                    Text(
                        text = "↑ 06:18   ↓ 18:11",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                    )
                }

                LockWidgetType.BATTERY -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "PHONE",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF86EFAC),
                        )
                        Text(
                            text = "$batteryPercent%",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.22f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(batteryPercent / 100f)
                                .height(5.dp)
                                .background(
                                    if (batteryPercent <= 20) Color(0xFFF87171) else Color(0xFF4ADE80)
                                ),
                        )
                    }
                }

                LockWidgetType.DATE -> {
                    Text(
                        text = dayOfWeek.uppercase(),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFC4B5FD),
                    )
                    Text(
                        text = dateText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
