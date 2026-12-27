package com.glasstv.app.tvui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasstv.app.data.MusicTrack
import com.glasstv.app.data.TvState
import java.util.Locale

private fun fmtSec(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/**
 * Phase 8 Music Screen:
 *  - Blurred album art background tinted to active track
 *  - Cover carousel with current track large in the center
 *  - Optional Lyrics / Queue glass overlay
 *  - Bottom glass bar: Previous, Play/Pause, Next, mini track card with progress, Lyrics, Queue, Volume
 */
@Composable
fun MusicScreen(
    state: TvState,
    clockText: String,
    modeLabel: String,
) {
    val tracks = state.musicTracks
    val active = state.currentTrack
    val prevTrack = tracks[(state.musicTrackIndex - 1 + tracks.size) % tracks.size]
    val nextTrack = tracks[(state.musicTrackIndex + 1) % tracks.size]
    val progress = (state.musicElapsedSec.toFloat() / active.durationSec.coerceAtLeast(1)).coerceIn(0f, 1f)

    GlassBackdrop(
        accentStart = Color(active.colorStart),
        accentEnd = Color(active.colorEnd),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 30.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Music · GlassTV Library", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(
                    text = "$modeLabel · $clockText",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Color(0xFFCBD5E1),
                )
            }

            // Center Carousel + optional Lyrics / Queue panel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Previous cover (smaller, dimmed)
                AlbumCoverCard(
                    track = prevTrack,
                    sizeDp = 132,
                    isCenter = false,
                    modifier = Modifier.alpha(0.55f),
                )
                Spacer(Modifier.width(28.dp))

                // Current cover (large, center)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AlbumCoverCard(
                        track = active,
                        sizeDp = 212,
                        isCenter = true,
                    )
                    Text(
                        text = active.title,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = "${active.artist} · ${active.album}",
                        fontSize = 12.sp,
                        color = Color(0xFFCBD5E1),
                    )
                }

                Spacer(Modifier.width(28.dp))

                // Next cover (smaller, dimmed)
                AlbumCoverCard(
                    track = nextTrack,
                    sizeDp = 132,
                    isCenter = false,
                    modifier = Modifier.alpha(0.55f),
                )
            }

            // Bottom Liquid-Glass Control Bar
            LiquidGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp),
                shape = RoundedCornerShape(22.dp),
                fillAlpha = 0.18f,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MusicBarChip("⏮", state.musicBarFocusIndex == 0)
                    MusicBarChip(if (state.isPlaying) "❚❚" else "▶", state.musicBarFocusIndex == 1)
                    MusicBarChip("⏭", state.musicBarFocusIndex == 2)

                    Spacer(Modifier.width(6.dp))

                    // Mini track card with progress
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = active.title,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${fmtSec(state.musicElapsedSec)} / ${fmtSec(active.durationSec)}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = Color(0xFFCBD5E1),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color.White.copy(alpha = 0.24f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress)
                                    .height(4.dp)
                                    .background(Color(0xFF7DD3FC)),
                            )
                        }
                    }

                    Spacer(Modifier.width(6.dp))

                    MusicBarChip("Lyrics", state.musicBarFocusIndex == 3, active = state.musicShowLyrics)
                    MusicBarChip("Queue", state.musicBarFocusIndex == 4, active = state.musicShowQueue)

                    Text(
                        text = "Vol ${state.volumePercent}%",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = Color(0xFFCBD5E1),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }

        // Slide-over Lyrics Panel
        AnimatedVisibility(
            visible = state.musicShowLyrics,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 30.dp, bottom = 76.dp),
        ) {
            LiquidGlassPanel(
                modifier = Modifier.width(260.dp),
                shape = RoundedCornerShape(18.dp),
                fillAlpha = 0.26f,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("LYRICS", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF7DD3FC))
                    val activeLine = (state.musicElapsedSec / 6) % active.lyrics.size
                    active.lyrics.forEachIndexed { idx, line ->
                        Text(
                            text = line,
                            fontSize = if (idx == activeLine) 14.sp else 12.sp,
                            fontWeight = if (idx == activeLine) FontWeight.Bold else FontWeight.Normal,
                            color = if (idx == activeLine) Color.White else Color(0xFF94A3B8),
                        )
                    }
                }
            }
        }

        // Slide-over Queue Panel
        AnimatedVisibility(
            visible = state.musicShowQueue,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 30.dp, bottom = 76.dp),
        ) {
            LiquidGlassPanel(
                modifier = Modifier.width(260.dp),
                shape = RoundedCornerShape(18.dp),
                fillAlpha = 0.26f,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("UP NEXT", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF7DD3FC))
                    tracks.forEachIndexed { idx, t ->
                        val isNow = idx == state.musicTrackIndex
                        Text(
                            text = "${if (isNow) "▶ " else ""}${t.title}  ·  ${fmtSec(t.durationSec)}",
                            fontSize = 12.sp,
                            fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal,
                            color = if (isNow) Color(0xFF7DD3FC) else Color(0xFFE2E8F0),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumCoverCard(
    track: MusicTrack,
    sizeDp: Int,
    isCenter: Boolean,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(
        targetValue = if (isCenter) 1.0f else 0.92f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "coverScale",
    )
    Box(
        modifier = modifier
            .scale(scale)
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(if (isCenter) 24.dp else 18.dp))
            .background(Brush.linearGradient(listOf(Color(track.colorStart), Color(track.colorEnd))))
            .border(
                width = if (isCenter) 2.dp else 1.dp,
                color = if (isCenter) Color.White.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.25f),
                shape = RoundedCornerShape(if (isCenter) 24.dp else 18.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "♪",
            fontSize = if (isCenter) 74.sp else 42.sp,
            color = Color.White.copy(alpha = 0.88f),
        )
    }
}

@Composable
private fun MusicBarChip(
    label: String,
    focused: Boolean,
    active: Boolean = false,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    focused -> Color.White.copy(alpha = 0.30f)
                    active -> Color(0xFF7DD3FC).copy(alpha = 0.24f)
                    else -> Color.White.copy(alpha = 0.10f)
                }
            )
            .then(
                if (focused) Modifier.border(1.2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(999.dp))
                else Modifier
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}
