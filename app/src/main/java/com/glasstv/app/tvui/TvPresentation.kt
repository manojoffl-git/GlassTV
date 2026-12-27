package com.glasstv.app.tvui

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.view.Display
import android.view.Surface
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.glasstv.app.data.TvScreen
import com.glasstv.app.data.TvState
import com.glasstv.app.data.TvStateHolder
import com.glasstv.app.data.WatchHistoryStore
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Hosts a private VirtualDisplay rendering a Compose UI inside a [Presentation]
 * directly into the MediaCodec input Surface (zero bitmap copies).
 *
 * Uses identical dp dimensions in both Sharp (1920x1080 @ 320 dpi) and Smooth
 * (1280x720 @ 213 dpi) so the TV layout appears the exact same physical size.
 */
class TvPresentationHost(
    private val context: Context,
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val streamOriginMs: Long,
    private val stateHolder: TvStateHolder,
) {
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: ComposeTvPresentation? = null

    fun start(surface: Surface) {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        val dpi = if (width >= 1920) 320 else 213
        val vd = dm.createVirtualDisplay(
            "GlassTV-TvDisplay",
            width,
            height,
            dpi,
            surface,
            flags,
        )
        virtualDisplay = vd
        val pres = ComposeTvPresentation(context, vd.display, width, height, fps, streamOriginMs, stateHolder)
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

/**
 * Bridges Compose inside a [Presentation] by attaching Lifecycle, SavedState,
 * and ViewModelStore owners to the presentation's decorView and ComposeView.
 */
private class ComposeTvPresentation(
    context: Context,
    display: Display,
    private val streamWidth: Int,
    private val streamHeight: Int,
    private val streamFps: Int,
    private val streamOriginMs: Long,
    private val stateHolder: TvStateHolder,
) : Presentation(context, display), LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedStateController.performRestore(savedInstanceState)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
        }

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(this@ComposeTvPresentation)
            setViewTreeSavedStateRegistryOwner(this@ComposeTvPresentation)
            setViewTreeViewModelStoreOwner(this@ComposeTvPresentation)
            val watchStore = WatchHistoryStore(context)
            setContent {
                val tvState by stateHolder.state.collectAsState()
                LaunchedEffect(tvState.isPlaying, tvState.currentScreen) {
                    while (tvState.isPlaying && tvState.currentScreen != TvScreen.MOVIE_PLAYER) {
                        delay(1000L)
                        stateHolder.tickMusicPlayback()
                    }
                }
                Phase3TvCanvas(
                    state = tvState,
                    modeLabel = if (streamFps >= 60) "Smooth 720p60" else "Sharp 1080p30",
                    streamOriginMs = streamOriginMs,
                    fps = streamFps,
                    onSaveWatchProgress = { movieId, pos, dur ->
                        watchStore.save(movieId, pos, dur)
                        stateHolder.updatePlayerProgress(movieId, pos, dur)
                    },
                    onExitYouTubeToHome = { stateHolder.exitYouTubeToHome() },
                )
            }
        }
        setContentView(composeView)
    }

    override fun onStart() {
        super.onStart()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onStop() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onStop()
    }

    override fun dismiss() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        super.dismiss()
    }
}

@Composable
private fun Phase3TvCanvas(
    state: TvState,
    modeLabel: String,
    streamOriginMs: Long,
    fps: Int,
    onSaveWatchProgress: (movieId: String, positionMs: Long, durationMs: Long) -> Unit,
    onExitYouTubeToHome: () -> Unit,
) {
    var clockText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }
    var dayOfWeek by remember { mutableStateOf("") }

    LaunchedEffect(fps) {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
        val dateFmt = SimpleDateFormat("EEE, d MMMM", Locale.US)
        val dayFmt = SimpleDateFormat("EEEE", Locale.US)
        while (true) {
            val now = Date()
            clockText = timeFmt.format(now)
            dateText = dateFmt.format(now)
            dayOfWeek = dayFmt.format(now)
            delay(1000L)
        }
    }

    // Spring-animated lock screen vertical offset: 0f = fully visible, -1f = swiped up off screen
    val lockSlide by animateFloatAsState(
        targetValue = if (state.isLocked) 0f else -1.08f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "lockSlide",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // Underlying active TV screen (Home, Movies, Movie Details, or full-screen ExoPlayer)
        when (state.currentScreen) {
            TvScreen.HOME -> GlassHomeScreen(
                state = state,
                clockText = clockText.ifEmpty { "--:--" },
                modeLabel = modeLabel,
            )
            TvScreen.MOVIES -> MoviesLibraryScreen(
                state = state,
                clockText = clockText.ifEmpty { "--:--" },
                modeLabel = modeLabel,
            )
            TvScreen.MOVIE_DETAILS -> MovieDetailsScreen(
                state = state,
                clockText = clockText.ifEmpty { "--:--" },
            )
            TvScreen.MOVIE_PLAYER -> MoviePlayerScreen(
                state = state,
                onProgressSave = onSaveWatchProgress,
            )
            TvScreen.PROVIDER -> ProviderScreen(
                state = state,
                clockText = clockText.ifEmpty { "--:--" },
                modeLabel = modeLabel,
            )
            TvScreen.MUSIC -> MusicScreen(
                state = state,
                clockText = clockText.ifEmpty { "--:--" },
                modeLabel = modeLabel,
            )
            TvScreen.SETTINGS -> SettingsScreen(
                state = state,
                chromecastIp = "",
                catalogUrl = "",
                clockText = clockText.ifEmpty { "--:--" },
                modeLabel = modeLabel,
            )
            TvScreen.YOUTUBE -> YouTubeWebScreen(
                state = state,
                clockText = clockText.ifEmpty { "--:--" },
                modeLabel = modeLabel,
                onExitToHome = onExitYouTubeToHome,
            )
        }

        // Lock screen overlay that swipes UP with a spring on unlock
        if (lockSlide > -1.06f) {
            GlassLockScreen(
                state = state,
                clockText = clockText.ifEmpty { "--:--" },
                dateText = dateText.ifEmpty { "Today" },
                dayOfWeek = dayOfWeek.ifEmpty { "Day" },
                modifier = Modifier.graphicsLayer {
                    translationY = lockSlide * size.height
                },
            )
        }
    }
}
