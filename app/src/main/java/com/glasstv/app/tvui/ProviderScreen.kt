package com.glasstv.app.tvui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasstv.app.data.TmdbClient
import com.glasstv.app.data.TmdbTitle
import com.glasstv.app.data.TvState

/**
 * Phase 7 Provider Section (Netflix / Prime / Hotstar) using GlassTV's own design:
 *  - Featured banner, poster row with live TMDB posters, Search indicator, Play hint
 *  - Hotspot casting notice (protected video shows black when mirrored)
 *  - TMDB and JustWatch attribution credit (required by TMDB terms)
 */
@Composable
fun ProviderScreen(
    state: TvState,
    clockText: String,
    modeLabel: String,
) {
    val provider = state.activeProvider
    val titles = state.filteredProviderTitles
    val focused = titles.getOrNull(state.providerFocusIndex) ?: titles.firstOrNull()

    GlassBackdrop(
        accentStart = Color(provider.accentStart),
        accentEnd = Color(provider.accentEnd),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${provider.displayName} · Region IN",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                LiquidGlassPanel(shape = RoundedCornerShape(999.dp), fillAlpha = 0.14f) {
                    Text(
                        text = if (state.providerSearchQuery.isBlank()) "Search: use phone Keyboard" else "Search: \"${state.providerSearchQuery}\"",
                        fontSize = 11.sp,
                        color = Color(0xFFCBD5E1),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
                Text(
                    text = "$modeLabel · $clockText",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Color(0xFFCBD5E1),
                )
            }

            // Content body
            if (state.providerLoading) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("Loading ${provider.displayName} titles from TMDB…", fontSize = 16.sp, color = Color.White)
                }
            } else if (state.providerError != null) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    LiquidGlassPanel(shape = RoundedCornerShape(20.dp), fillAlpha = 0.16f) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = state.providerError,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFFCD34D),
                            )
                            Text(
                                text = "Open Setup & Log on the phone remote to enter your TMDB API key, then tap Retry.",
                                fontSize = 12.sp,
                                color = Color(0xFFCBD5E1),
                            )
                            Text(
                                text = "Tap OK on the phone remote to open the official ${provider.displayName} app.",
                                fontSize = 12.sp,
                                color = Color(0xFF7DD3FC),
                            )
                        }
                    }
                }
            } else {
                // Hero banner for focused title
                if (focused != null) {
                    LiquidGlassPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        shape = RoundedCornerShape(22.dp),
                        fillAlpha = 0.15f,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(18.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = "${focused.year}  ·  ★ ${focused.rating}  ·  Tap OK to open ${provider.displayName}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF7DD3FC),
                                )
                                Text(
                                    text = focused.title,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = focused.overview.ifBlank { "No description available." },
                                    fontSize = 12.sp,
                                    color = Color(0xFFCBD5E1),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Hotspot phone: cast protected titles from your second phone.",
                                    fontSize = 10.sp,
                                    color = Color(0xFFFCD34D),
                                )
                            }
                            Spacer(Modifier.width(16.dp))
                            PosterImageBox(
                                url = focused.posterUrl,
                                fallbackTitle = focused.year,
                                modifier = Modifier
                                    .width(74.dp)
                                    .height(106.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        }
                    }
                }

                // Poster row (first 5 visible items around focus)
                val windowStart = (state.providerFocusIndex - 2).coerceIn(0, (titles.size - 5).coerceAtLeast(0))
                val visible = titles.drop(windowStart).take(5)

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Popular on ${provider.displayName} (IN)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFCBD5E1),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        visible.forEachIndexed { localIdx, item ->
                            val actualIdx = windowStart + localIdx
                            val isFocused = actualIdx == state.providerFocusIndex
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .scale(if (isFocused) 1.06f else 1.0f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                PosterImageBox(
                                    url = item.posterUrl,
                                    fallbackTitle = item.title,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(150.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(
                                            width = if (isFocused) 2.5.dp else 1.dp,
                                            color = if (isFocused) Color(0xFFE0F2FE) else Color.White.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(14.dp),
                                        ),
                                )
                                Text(
                                    text = item.title,
                                    fontSize = 11.sp,
                                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isFocused) Color.White else Color(0xFFCBD5E1),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Required TMDB + JustWatch attribution credit
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Back for Home · OK opens official ${provider.displayName} app on phone",
                    fontSize = 10.sp,
                    color = Color(0xFF94A3B8),
                )
                Text(
                    text = "Data: TMDB · Watch providers: JustWatch",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF94A3B8),
                )
            }
        }
    }
}

@Composable
private fun PosterImageBox(
    url: String?,
    fallbackTitle: String,
    modifier: Modifier = Modifier,
) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(url) {
        if (url != null) {
            bitmap = TmdbClient.loadPosterBitmap(url)
        }
    }

    Box(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(Color(0xFF1E293B), Color(0xFF0F172A)))
        ),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = fallbackTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = fallbackTitle,
                fontSize = 11.sp,
                color = Color(0xFF94A3B8),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}
