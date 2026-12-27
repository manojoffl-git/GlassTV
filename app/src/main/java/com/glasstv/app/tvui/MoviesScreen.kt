package com.glasstv.app.tvui

import android.net.Uri
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.glasstv.app.data.MovieEntry
import com.glasstv.app.data.TvState
import com.glasstv.app.media.SampleClipGenerator
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", m, s)
}

@Composable
fun MoviesLibraryScreen(
    state: TvState,
    clockText: String,
    modeLabel: String,
) {
    val list = state.filteredMovies
    val focused = list.getOrNull(state.movieFocusIndex) ?: list.firstOrNull()

    GlassBackdrop(
        accentStart = Color(focused?.colorStart ?: 0xFF0F3D5E),
        accentEnd = Color(focused?.colorEnd ?: 0xFF0284C7),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 30.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Header + Search pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Movies · Public Domain",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )

                LiquidGlassPanel(
                    shape = RoundedCornerShape(999.dp),
                    fillAlpha = 0.16f,
                ) {
                    Text(
                        text = if (state.movieSearchQuery.isBlank()) {
                            "Search: use phone Keyboard"
                        } else {
                            "Search: \"${state.movieSearchQuery}\""
                        },
                        fontSize = 11.sp,
                        color = if (state.movieSearchQuery.isBlank()) Color(0xFF94A3B8) else Color(0xFF7DD3FC),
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

            // Featured Banner
            if (focused != null) {
                val prog = state.watchProgress[focused.id]
                LiquidGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(145.dp),
                    shape = RoundedCornerShape(22.dp),
                    fillAlpha = 0.14f,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "${focused.category} · ${focused.year} · ${focused.source}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF7DD3FC),
                            )
                            Text(
                                text = focused.title,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                            )
                            Text(
                                text = focused.description,
                                fontSize = 12.sp,
                                color = Color(0xFFCBD5E1),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (prog != null && prog.positionMs > 1000L) {
                                Text(
                                    text = "Resume available at ${formatMs(prog.positionMs)} / ${formatMs(prog.durationMs)}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF4ADE80),
                                )
                            }
                        }
                        Spacer(Modifier.width(20.dp))
                        Box(
                            modifier = Modifier
                                .width(190.dp)
                                .height(104.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(listOf(Color(focused.colorStart), Color(focused.colorEnd)))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = focused.year,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }

            // Movie row
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Catalog (${list.size}) · Tap OK for details · Back for Home",
                    fontSize = 12.sp,
                    color = Color(0xFF94A3B8),
                )
                if (list.isEmpty()) {
                    Text(
                        text = "No movies match \"${state.movieSearchQuery}\".",
                        fontSize = 15.sp,
                        color = Color(0xFFCBD5E1),
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        list.forEachIndexed { idx, movie ->
                            val isFocused = idx == state.movieFocusIndex
                            val prog = state.watchProgress[movie.id]
                            MoviePosterTile(
                                movie = movie,
                                isFocused = isFocused,
                                progressFraction = prog?.fraction ?: 0f,
                                resumeLabel = if (prog != null && prog.positionMs > 1000L) "Resume ${formatMs(prog.positionMs)}" else movie.category,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun MoviePosterTile(
    movie: MovieEntry,
    isFocused: Boolean,
    progressFraction: Float,
    resumeLabel: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .scale(if (isFocused) 1.05f else 1.0f)
            .height(148.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(Color(movie.colorStart), Color(movie.colorEnd))))
            .border(
                width = if (isFocused) 2.5.dp else 1.dp,
                color = if (isFocused) Color(0xFFE0F2FE) else Color.White.copy(alpha = 0.22f),
                shape = RoundedCornerShape(18.dp),
            )
            .padding(14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = movie.year,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.8f),
            )
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = movie.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = resumeLabel,
                    fontSize = 11.sp,
                    color = Color(0xFFBAE6FD),
                )
                if (progressFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.25f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progressFraction)
                                .height(4.dp)
                                .background(Color(0xFF4ADE80)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MovieDetailsScreen(
    state: TvState,
    clockText: String,
) {
    val movie = state.selectedMovie ?: return
    val prog = state.watchProgress[movie.id]
    val hasResume = prog != null && prog.positionMs > 1000L

    GlassBackdrop(
        accentStart = Color(movie.colorStart),
        accentEnd = Color(movie.colorEnd),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 42.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "← Back to Movies",
                    fontSize = 12.sp,
                    color = Color(0xFFCBD5E1),
                )
                Text(
                    text = clockText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = Color(0xFFCBD5E1),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "${movie.category}  ·  ${movie.year}  ·  ${movie.source}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF7DD3FC),
                )
                Text(
                    text = movie.title,
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = movie.description,
                    fontSize = 15.sp,
                    color = Color(0xFFE2E8F0),
                    modifier = Modifier.fillMaxWidth(0.75f),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    LiquidGlassPanel(
                        focused = state.movieDetailButtonIndex == 0,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = if (hasResume) "▶  Resume (${formatMs(prog!!.positionMs)})" else "▶  Play",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                        )
                    }
                    LiquidGlassPanel(
                        focused = state.movieDetailButtonIndex == 1,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = "↺  Start Over",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFE2E8F0),
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                        )
                    }
                }
            }

            Text(
                text = "Swipe Left/Right to pick button · Tap OK to play · H.264 local MP4",
                fontSize = 12.sp,
                color = Color(0xFF94A3B8),
            )
        }
    }
}

/**
 * Full-screen Media3 ExoPlayer rendered into a TextureView (so VirtualDisplay captures it cleanly).
 * Saves exact resume position periodically and on exit.
 */
@Composable
fun MoviePlayerScreen(
    state: TvState,
    onProgressSave: (movieId: String, positionMs: Long, durationMs: Long) -> Unit,
) {
    val context = LocalContext.current
    val movie = state.selectedMovie ?: return

    var mediaReadyFile by remember(movie.id) { mutableStateOf<File?>(null) }
    var currentPosMs by remember { mutableLongStateOf(state.playerPositionMs) }
    var durationMs by remember { mutableLongStateOf(state.playerDurationMs) }
    var isPreparing by remember(movie.id) { mutableStateOf(true) }

    // Ensure local sample MP4 exists on device
    LaunchedEffect(movie.id) {
        val dest = File(File(context.filesDir, "movies").apply { mkdirs() }, "${movie.id}.mp4")
        val file = SampleClipGenerator.ensureLocalClip(movie, dest)
        mediaReadyFile = file
        isPreparing = false
    }

    val exoPlayer = remember(movie.id) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    // Bind media file once generated
    LaunchedEffect(mediaReadyFile) {
        val file = mediaReadyFile ?: return@LaunchedEffect
        exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        exoPlayer.prepare()
        if (state.playerSeekTargetMs > 0L) {
            exoPlayer.seekTo(state.playerSeekTargetMs)
        }
        exoPlayer.playWhenReady = state.isPlaying
    }

    // Sync play/pause
    LaunchedEffect(state.isPlaying) {
        exoPlayer.playWhenReady = state.isPlaying
    }

    // Sync seek commands from remote
    LaunchedEffect(state.playerSeekRequestId) {
        if (state.playerSeekRequestId > 0 && mediaReadyFile != null) {
            exoPlayer.seekTo(state.playerSeekTargetMs)
            currentPosMs = state.playerSeekTargetMs
        }
    }

    // Poll playback position & persist resume timestamp every second
    LaunchedEffect(movie.id, mediaReadyFile) {
        if (mediaReadyFile == null) return@LaunchedEffect
        while (true) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            currentPosMs = pos
            if (dur > 0L) {
                durationMs = dur
                onProgressSave(movie.id, pos, dur)
            }
            delay(500L)
        }
    }

    DisposableEffect(movie.id) {
        onDispose {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            if (dur > 0L) {
                onProgressSave(movie.id, pos, dur)
            }
            exoPlayer.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (isPreparing) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Preparing local clip: ${movie.title}…",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
                Text(
                    text = "First playback generates a 20s H.264 MP4 test clip on device",
                    fontSize = 12.sp,
                    color = Color(0xFF94A3B8),
                )
            }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).also { tv ->
                        exoPlayer.setVideoTextureView(tv)
                    }
                },
            )
        }

        // Subtitle overlay (sample timed caption cue when enabled)
        if (state.playerSubtitlesEnabled && !isPreparing) {
            val cueText = when ((currentPosMs / 5000L) % 4L) {
                0L -> "[CC] ${movie.title} — Local public domain sample playback"
                1L -> "[CC] Press Left/Right or Seek -10s/+10s on your phone remote"
                2L -> "[CC] Press Back anytime to save your resume position"
                else -> "[CC] Toggle subtitles with the CC button on your remote"
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 86.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    text = cueText,
                    fontSize = 14.sp,
                    color = Color.White,
                )
            }
        }

        // Glass HUD overlay
        AnimatedVisibility(
            visible = state.playerHudVisible || !state.isPlaying,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 18.dp),
        ) {
            LiquidGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                fillAlpha = 0.22f,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${if (state.isPlaying) "▶" else "❚❚"}  ${movie.title}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = "${formatMs(currentPosMs)} / ${formatMs(durationMs)}   ·   CC ${if (state.playerSubtitlesEnabled) "ON" else "OFF"}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = Color(0xFFE2E8F0),
                        )
                    }
                    val frac = if (durationMs > 0L) (currentPosMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.24f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .height(5.dp)
                                .background(Color(0xFF7DD3FC)),
                        )
                    }
                }
            }
        }
    }
}
