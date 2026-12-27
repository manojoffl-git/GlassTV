package com.glasstv.app.tvui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasstv.app.data.HomeItem

/**
 * Atmospheric liquid-glass wallpaper backdrop tinted by the currently focused item.
 * Applies a soft RenderEffect blur on Android 12+ over glowing color orbs.
 */
@Composable
fun GlassBackdrop(
    accentStart: Color,
    accentEnd: Color,
    lowEffects: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val animStart by animateColorAsState(
        targetValue = accentStart,
        animationSpec = spring(stiffness = Spring.StiffnessVeryLow),
        label = "bgStart",
    )
    val animEnd by animateColorAsState(
        targetValue = accentEnd,
        animationSpec = spring(stiffness = Spring.StiffnessVeryLow),
        label = "bgEnd",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060A13)),
    ) {
        // Soft blurred wallpaper orbs (skipped in Low effects mode)
        val blurModifier = if (!lowEffects && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier.blur(56.dp)
        } else {
            Modifier
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(blurModifier),
        ) {
            Box(
                modifier = Modifier
                    .size(460.dp)
                    .offset(x = (-60).dp, y = (-80).dp)
                    .background(
                        Brush.radialGradient(listOf(animStart.copy(alpha = 0.55f), Color.Transparent)),
                        CircleShape,
                    ),
            )
            Box(
                modifier = Modifier
                    .size(520.dp)
                    .align(Alignment.TopEnd)
                    .offset(x = 120.dp, y = (-40).dp)
                    .background(
                        Brush.radialGradient(listOf(animEnd.copy(alpha = 0.45f), Color.Transparent)),
                        CircleShape,
                    ),
            )
            Box(
                modifier = Modifier
                    .size(420.dp)
                    .align(Alignment.BottomCenter)
                    .offset(y = 140.dp)
                    .background(
                        Brush.radialGradient(listOf(Color(0xFF38BDF8).copy(alpha = 0.22f), Color.Transparent)),
                        CircleShape,
                    ),
            )
        }

        // Subtle dark scrim for crisp text legibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF050811).copy(alpha = 0.35f),
                            Color(0xFF060A14).copy(alpha = 0.58f),
                            Color(0xFF04070E).copy(alpha = 0.80f),
                        )
                    )
                ),
        )

        content()
    }
}

/**
 * Reusable liquid-glass panel: translucent surface, diagonal specular sheen,
 * thin bright edge rim, and optional focused glow.
 */
@Composable
fun LiquidGlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    focused: Boolean = false,
    fillAlpha: Float = 0.14f,
    borderWidth: Dp = if (focused) 1.5.dp else 0.8.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val fillBrush = Brush.linearGradient(
        colors = if (focused) {
            listOf(
                Color.White.copy(alpha = 0.26f),
                Color.White.copy(alpha = 0.12f),
            )
        } else {
            listOf(
                Color.White.copy(alpha = fillAlpha + 0.05f),
                Color.White.copy(alpha = fillAlpha * 0.45f),
            )
        },
    )

    val rimBrush = Brush.linearGradient(
        colors = if (focused) {
            listOf(
                Color.White.copy(alpha = 0.85f),
                Color(0xFF7DD3FC).copy(alpha = 0.72f),
                Color.White.copy(alpha = 0.35f),
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.34f),
                Color.White.copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.18f),
            )
        },
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(fillBrush, shape)
            .border(borderWidth, rimBrush, shape),
        content = content,
    )
}

@Composable
fun GlassNavPill(
    label: String,
    isFocused: Boolean,
    isActive: Boolean,
) {
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.08f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "navScale",
    )
    val bgAlpha = when {
        isFocused -> 0.28f
        isActive -> 0.16f
        else -> 0.0f
    }

    Box(
        modifier = Modifier
            .scale(scale)
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = bgAlpha))
            .then(
                if (isFocused) {
                    Modifier.border(1.dp, Color.White.copy(alpha = 0.75f), RoundedCornerShape(999.dp))
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (isFocused || isActive) FontWeight.Bold else FontWeight.Medium,
            color = if (isFocused) Color.White else if (isActive) Color(0xFFBAE6FD) else Color(0xFFCBD5E1),
        )
    }
}

@Composable
fun GlassPosterCard(
    item: HomeItem,
    isFocused: Boolean,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.07f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "posterScale",
    )

    val cardBrush = Brush.linearGradient(
        colors = listOf(Color(item.colorStart), Color(item.colorEnd)),
    )
    val rimColor = if (isFocused) Color(0xFFE0F2FE) else Color.White.copy(alpha = 0.22f)

    Box(
        modifier = modifier
            .scale(scale)
            .height(82.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(cardBrush)
            .border(if (isFocused) 2.dp else 0.8.dp, rimColor, RoundedCornerShape(14.dp)),
    ) {
        // Soft top-edge glass sheen
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (isFocused) 0.22f else 0.10f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.52f),
                        )
                    )
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = item.year,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.78f),
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = item.title,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.progress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.25f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(item.progress)
                                .height(3.dp)
                                .background(Color(0xFF7DD3FC)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GlassDockTile(
    item: HomeItem,
    isFocused: Boolean,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.09f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "dockScale",
    )

    LiquidGlassPanel(
        modifier = modifier
            .scale(scale)
            .height(42.dp),
        shape = RoundedCornerShape(14.dp),
        focused = isFocused,
        fillAlpha = if (item.id == "dk_movies") 0.20f else 0.12f,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(item.colorStart).copy(alpha = if (isFocused) 0.55f else 0.28f),
                            Color(item.colorEnd).copy(alpha = if (isFocused) 0.45f else 0.20f),
                        )
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = item.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (isFocused) Color.White else Color(0xFFE2E8F0),
            )
        }
    }
}
