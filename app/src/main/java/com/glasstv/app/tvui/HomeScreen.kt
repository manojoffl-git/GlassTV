package com.glasstv.app.tvui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasstv.app.data.HomeItem
import com.glasstv.app.data.HomeZone
import com.glasstv.app.data.TvState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Liquid-Glass TV Home screen with Phase 5 staggered fly-in on unlock:
 *  - Top glass pill flies in from top
 *  - Hero spotlight & poster rows fly in from edges (30 ms stagger)
 *  - Bottom glass dock flies in from bottom
 */
@Composable
fun GlassHomeScreen(
    state: TvState,
    clockText: String,
    modeLabel: String,
) {
    val hero = state.heroItem

    // Staggered entrance progress driven by state.unlockSeq
    val topAlpha = remember { Animatable(if (state.isLocked) 0f else 1f) }
    val heroAlpha = remember { Animatable(if (state.isLocked) 0f else 1f) }
    val row1Alpha = remember { Animatable(if (state.isLocked) 0f else 1f) }
    val row2Alpha = remember { Animatable(if (state.isLocked) 0f else 1f) }
    val row3Alpha = remember { Animatable(if (state.isLocked) 0f else 1f) }
    val dockAlpha = remember { Animatable(if (state.isLocked) 0f else 1f) }

    LaunchedEffect(state.isLocked, state.unlockSeq) {
        if (state.isLocked) {
            topAlpha.snapTo(0f)
            heroAlpha.snapTo(0f)
            row1Alpha.snapTo(0f)
            row2Alpha.snapTo(0f)
            row3Alpha.snapTo(0f)
            dockAlpha.snapTo(0f)
        } else {
            val spec = spring<Float>(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow,
            )
            // 30 ms stagger as specified in plan.md
            launch { delay(60L); topAlpha.animateTo(1f, spec) }
            launch { delay(90L); heroAlpha.animateTo(1f, spec) }
            launch { delay(120L); row1Alpha.animateTo(1f, spec) }
            launch { delay(150L); row2Alpha.animateTo(1f, spec) }
            launch { delay(180L); row3Alpha.animateTo(1f, spec) }
            launch { delay(210L); dockAlpha.animateTo(1f, spec) }
        }
    }

    GlassBackdrop(
        accentStart = Color(hero.colorStart),
        accentEnd = Color(hero.colorEnd),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar: flies in from top edge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = topAlpha.value
                        alpha = p
                        translationY = (1f - p) * -48f
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "GlassTV",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.92f),
                )

                LiquidGlassPanel(
                    shape = RoundedCornerShape(999.dp),
                    focused = state.activeZone == HomeZone.TOP_NAV,
                    fillAlpha = 0.14f,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        state.topNavItems.forEachIndexed { idx, label ->
                            GlassNavPill(
                                label = label,
                                isFocused = state.activeZone == HomeZone.TOP_NAV && state.topNavIndex == idx,
                                isActive = idx == 0,
                            )
                        }
                    }
                }

                Text(
                    text = "$modeLabel · Vol ${state.volumePercent}% · $clockText",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Color(0xFFCBD5E1),
                )
            }

            // Hero Spotlight: flies in from left edge
            LiquidGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp)
                    .graphicsLayer {
                        val p = heroAlpha.value
                        alpha = p
                        translationX = (1f - p) * -72f
                    },
                shape = RoundedCornerShape(20.dp),
                fillAlpha = 0.13f,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${hero.tag}  ·  ${hero.year}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF7DD3FC),
                        )
                        Text(
                            text = hero.title,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = hero.subtitle,
                            fontSize = 12.sp,
                            color = Color(0xFFCBD5E1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(18.dp))
                    Box(
                        modifier = Modifier
                            .width(142.dp)
                            .height(80.dp)
                            .background(
                                Brush.linearGradient(listOf(Color(hero.colorStart), Color(hero.colorEnd))),
                                RoundedCornerShape(14.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = hero.year,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
            }

            // Three poster rows: alternating edge fly-ins
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PosterRowSection(
                    title = "Continue watching",
                    items = state.continueRow,
                    focusedIndex = if (state.activeZone == HomeZone.ROW_CONTINUE) state.continueIndex else -1,
                    modifier = Modifier.graphicsLayer {
                        val p = row1Alpha.value
                        alpha = p
                        translationX = (1f - p) * 76f
                    },
                )
                PosterRowSection(
                    title = "Recently opened",
                    items = state.recentRow,
                    focusedIndex = if (state.activeZone == HomeZone.ROW_RECENT) state.recentIndex else -1,
                    modifier = Modifier.graphicsLayer {
                        val p = row2Alpha.value
                        alpha = p
                        translationX = (1f - p) * -76f
                    },
                )
                PosterRowSection(
                    title = "My list",
                    items = state.myListRow,
                    focusedIndex = if (state.activeZone == HomeZone.ROW_MYLIST) state.myListIndex else -1,
                    modifier = Modifier.graphicsLayer {
                        val p = row3Alpha.value
                        alpha = p
                        translationX = (1f - p) * 76f
                    },
                )
            }

            // Bottom Glass Dock: flies in from bottom edge
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = dockAlpha.value
                        alpha = p
                        translationY = (1f - p) * 60f
                    },
                contentAlignment = Alignment.Center,
            ) {
                LiquidGlassPanel(
                    modifier = Modifier.fillMaxWidth(0.72f),
                    shape = RoundedCornerShape(20.dp),
                    focused = state.activeZone == HomeZone.DOCK,
                    fillAlpha = 0.16f,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        state.dockItems.forEachIndexed { idx, item ->
                            GlassDockTile(
                                item = item,
                                isFocused = state.activeZone == HomeZone.DOCK && state.dockIndex == idx,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        // Transient selection toast
        AnimatedVisibility(
            visible = state.bannerMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 28.dp, bottom = 72.dp),
        ) {
            LiquidGlassPanel(
                shape = RoundedCornerShape(999.dp),
                focused = true,
            ) {
                Text(
                    text = state.bannerMessage.orEmpty(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun PosterRowSection(
    title: String,
    items: List<HomeItem>,
    focusedIndex: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = title,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (focusedIndex >= 0) Color.White else Color(0xFF94A3B8),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items.forEachIndexed { idx, item ->
                GlassPosterCard(
                    item = item,
                    isFocused = idx == focusedIndex,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
