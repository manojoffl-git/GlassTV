package com.glasstv.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface RemoteAction {
    data object Up : RemoteAction
    data object Down : RemoteAction
    data object Left : RemoteAction
    data object Right : RemoteAction
    data object Select : RemoteAction
    data object Back : RemoteAction
    data object Home : RemoteAction
    data object Unlock : RemoteAction
    data object Lock : RemoteAction
    data class Text(val value: String) : RemoteAction
    data object PlayPause : RemoteAction
    data class Seek(val deltaMs: Long) : RemoteAction
    data class Volume(val deltaPercent: Int) : RemoteAction
    data class ToggleWidget(val type: LockWidgetType) : RemoteAction
    data class MoveWidget(val type: LockWidgetType, val delta: Int) : RemoteAction
    data object ToggleSubtitles : RemoteAction
    data object OpenMovies : RemoteAction
    data object MusicPrev : RemoteAction
    data object MusicNext : RemoteAction
    data object ToggleLyrics : RemoteAction
    data object ToggleQueue : RemoteAction
    data object RequestMirroring : RemoteAction
}

enum class WallpaperPreset(val label: String, val colorStart: Long, val colorEnd: Long) {
    MIDNIGHT("Midnight", 0xFF0F2744, 0xFF1E1B4B),
    OCEAN("Ocean", 0xFF0C4A6E, 0xFF0F766E),
    SUNSET("Sunset", 0xFF4C1D95, 0xFF9D174D),
    EMERALD("Emerald", 0xFF064E3B, 0xFF115E59),
}

enum class AccentPreset(val label: String, val hex: Long) {
    SKY("Sky", 0xFF7DD3FC),
    VIOLET("Violet", 0xFFC4B5FD),
    EMERALD("Emerald", 0xFF6EE7B7),
    AMBER("Amber", 0xFFFCD34D),
}

data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val colorStart: Long,
    val colorEnd: Long,
    val lyrics: List<String>,
)

enum class TvScreen {
    HOME,
    MOVIES,
    MOVIE_DETAILS,
    MOVIE_PLAYER,
    PROVIDER,
    MUSIC,
    SETTINGS,
    YOUTUBE,
}

enum class LockWidgetType(val label: String, val subtitle: String) {
    WEATHER("Weather", "29°C · Clear"),
    SUNRISE_SUNSET("Sunrise / Sunset", "06:18 · 18:11"),
    BATTERY("Phone Battery", "Live device %"),
    DATE("Date", "Today"),
}

enum class HomeZone {
    TOP_NAV,
    ROW_CONTINUE,
    ROW_RECENT,
    ROW_MYLIST,
    DOCK,
}

data class HomeItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val year: String,
    val tag: String,
    val colorStart: Long,
    val colorEnd: Long,
    val progress: Float = 0f,
)

data class TvState(
    val isLocked: Boolean = true,
    val unlockSeq: Int = 0,
    val currentScreen: TvScreen = TvScreen.HOME,
    val activeZone: HomeZone = HomeZone.ROW_CONTINUE,
    val topNavIndex: Int = 0,
    val continueIndex: Int = 0,
    val recentIndex: Int = 0,
    val myListIndex: Int = 0,
    val dockIndex: Int = 3, // highlights Movies by default
    val topNavItems: List<String> = TOP_NAV_LABELS,
    val continueRow: List<HomeItem> = CONTINUE_ITEMS,
    val recentRow: List<HomeItem> = RECENT_ITEMS,
    val myListRow: List<HomeItem> = MY_LIST_ITEMS,
    val dockItems: List<HomeItem> = DOCK_ITEMS,
    // Phase 6: Movies library & ExoPlayer state
    val movies: List<MovieEntry> = emptyList(),
    val movieSearchQuery: String = "",
    val movieFocusIndex: Int = 0,
    val movieDetailButtonIndex: Int = 0, // 0 = Play/Resume, 1 = Start Over, 2 = Offline/Download
    val selectedMovieId: String? = null,
    val watchProgress: Map<String, WatchProgress> = emptyMap(),
    val playerPositionMs: Long = 0L,
    val playerDurationMs: Long = 0L,
    val playerSeekRequestId: Int = 0,
    val playerSeekTargetMs: Long = 0L,
    val playerSubtitlesEnabled: Boolean = true,
    val playerHudVisible: Boolean = true,
    // Phase 7: TMDB Watch Provider section state
    val activeProvider: StreamingProvider = StreamingProvider.NETFLIX,
    val providerTitles: List<TmdbTitle> = emptyList(),
    val providerSearchQuery: String = "",
    val providerFocusIndex: Int = 0,
    val providerLoading: Boolean = false,
    val providerError: String? = null,
    val launchRequestSeq: Int = 0,
    val pendingLaunchProvider: StreamingProvider? = null,
    val pendingLaunchYouTube: Boolean = false,
    // Phase 8: Music screen state
    val musicTracks: List<MusicTrack> = DEFAULT_TRACKS,
    val musicTrackIndex: Int = 0,
    val musicElapsedSec: Int = 42,
    val musicBarFocusIndex: Int = 1, // 0=Prev, 1=Play/Pause, 2=Next, 3=Lyrics, 4=Queue
    val musicShowLyrics: Boolean = false,
    val musicShowQueue: Boolean = false,
    // Phase 9: Settings & mirroring state
    val settingsFocusIndex: Int = 0,
    val wallpaperPreset: WallpaperPreset = WallpaperPreset.MIDNIGHT,
    val accentPreset: AccentPreset = AccentPreset.SKY,
    val glassStrength: Float = 0.14f,
    val animationSpeed: String = "Normal",
    val lockTimeoutMinutes: Int = 15,
    val lowEffectsMode: Boolean = false,
    val mirrorRequestSeq: Int = 0,
    // Embedded YouTube WebView navigation state
    val webCommandSeq: Int = 0,
    val pendingWebCommand: String? = null,
    // Phase 5: Lock screen state
    val enabledWidgets: List<LockWidgetType> = DEFAULT_WIDGETS,
    val phoneBatteryPercent: Int = 85,
    val nowPlayingTitle: String = "Midnight Glass (Ambient)",
    val nowPlayingArtist: String = "GlassTV Sample Library",
    val nowPlayingProgress: Float = 0.38f,
    val bannerMessage: String? = null,
    val lastAction: String = "Ready",
    val actionCount: Long = 0,
    val typedText: String = "",
    val isPlaying: Boolean = true,
    val volumePercent: Int = 70,
    val positionMs: Long = 0L,
) {
    val filteredMovies: List<MovieEntry>
        get() = if (movieSearchQuery.isBlank()) {
            movies
        } else {
            val q = movieSearchQuery.trim().lowercase()
            movies.filter {
                it.title.lowercase().contains(q) ||
                    it.category.lowercase().contains(q) ||
                    it.year.contains(q)
            }
        }

    val selectedMovie: MovieEntry?
        get() = movies.firstOrNull { it.id == selectedMovieId } ?: filteredMovies.getOrNull(movieFocusIndex)

    val filteredProviderTitles: List<TmdbTitle>
        get() = if (providerSearchQuery.isBlank()) {
            providerTitles
        } else {
            val q = providerSearchQuery.trim().lowercase()
            providerTitles.filter { it.title.lowercase().contains(q) }
        }

    val currentTrack: MusicTrack
        get() = musicTracks.getOrElse(musicTrackIndex) { musicTracks.first() }
    val focusedLabel: String
        get() = when (activeZone) {
            HomeZone.TOP_NAV -> topNavItems.getOrElse(topNavIndex) { "Home" }
            HomeZone.ROW_CONTINUE -> continueRow.getOrElse(continueIndex) { continueRow.first() }.title
            HomeZone.ROW_RECENT -> recentRow.getOrElse(recentIndex) { recentRow.first() }.title
            HomeZone.ROW_MYLIST -> myListRow.getOrElse(myListIndex) { myListRow.first() }.title
            HomeZone.DOCK -> dockItems.getOrElse(dockIndex) { dockItems.first() }.title
        }

    val heroItem: HomeItem
        get() = when (activeZone) {
            HomeZone.ROW_CONTINUE -> continueRow.getOrElse(continueIndex) { continueRow.first() }
            HomeZone.ROW_RECENT -> recentRow.getOrElse(recentIndex) { recentRow.first() }
            HomeZone.ROW_MYLIST -> myListRow.getOrElse(myListIndex) { myListRow.first() }
            HomeZone.DOCK -> dockItems.getOrElse(dockIndex) { dockItems.first() }
            HomeZone.TOP_NAV -> continueRow.getOrElse(continueIndex) { continueRow.first() }
        }

    companion object {
        val TOP_NAV_LABELS = listOf("Home", "Music", "YouTube", "Cast", "Settings")

        val DEFAULT_WIDGETS = listOf(
            LockWidgetType.WEATHER,
            LockWidgetType.SUNRISE_SUNSET,
            LockWidgetType.BATTERY,
            LockWidgetType.DATE,
        )

        val DEFAULT_TRACKS = listOf(
            MusicTrack(
                id = "tr_midnight",
                title = "Midnight Glass",
                artist = "GlassTV Sample Library",
                album = "Liquid Sessions Vol. 1",
                durationSec = 214,
                colorStart = 0xFF0284C7,
                colorEnd = 0xFF4F46E5,
                lyrics = listOf(
                    "Soft reflections on the windowpane",
                    "City lights drift through the quiet rain",
                    "Hold the moment in a frame of blue",
                    "Floating slow beneath the evening hue",
                ),
            ),
            MusicTrack(
                id = "tr_horizon",
                title = "Horizon Drift",
                artist = "Public Domain Strings",
                album = "Nocturne Sketches",
                durationSec = 186,
                colorStart = 0xFF0F766E,
                colorEnd = 0xFF06B6D4,
                lyrics = listOf(
                    "Pale horizons fading into night",
                    "Waves returning underneath the light",
                    "Every echo settles in the air",
                    "Stillness lingers gently everywhere",
                ),
            ),
            MusicTrack(
                id = "tr_amber",
                title = "Amber Echoes",
                artist = "Archive Tape Trio",
                album = "Warm Analog",
                durationSec = 242,
                colorStart = 0xFFB45309,
                colorEnd = 0xFF9333EA,
                lyrics = listOf(
                    "Golden static humming from the tape",
                    "Quiet rhythms taking gentle shape",
                    "Turn the dial until the room glows warm",
                    "Shelter found inside a passing storm",
                ),
            ),
            MusicTrack(
                id = "tr_velvet",
                title = "Velvet Static",
                artist = "GlassTV Sample Library",
                album = "Late Broadcast",
                durationSec = 198,
                colorStart = 0xFF9D174D,
                colorEnd = 0xFF4338CA,
                lyrics = listOf(
                    "Signals crossing through the silver sky",
                    "Memories playing as the hours fly",
                    "Let the music carry us away",
                    "Back again before the break of day",
                ),
            ),
        )

        val CONTINUE_ITEMS = listOf(
            HomeItem("pd_night", "Night of the Living Dead", "Public domain classic · Resume at 18:42", "1968", "Horror · Own library", 0xFF1E293B, 0xFF475569, 0.34f),
            HomeItem("pd_charade", "Charade", "Public domain mystery · Resume at 42:10", "1963", "Thriller · Own library", 0xFF0F3D5E, 0xFF1D6FA5, 0.52f),
            HomeItem("pd_general", "The General", "Silent comedy masterpiece · Resume at 09:15", "1926", "Comedy · Own library", 0xFF3F2E21, 0xFF7C5A3D, 0.14f),
            HomeItem("pd_metropolis", "Metropolis", "Restored sci-fi landmark · Resume at 1:04:00", "1927", "Sci-Fi · Own library", 0xFF1E1B4B, 0xFF4338CA, 0.68f),
            HomeItem("pd_nosferatu", "Nosferatu", "Classic silent horror · Resume at 27:30", "1922", "Horror · Own library", 0xFF271C2E, 0xFF581C87, 0.44f),
        )

        val RECENT_ITEMS = listOf(
            HomeItem("rc_hisgirl", "His Girl Friday", "Fast-talking newsroom comedy", "1940", "Comedy", 0xFF064E3B, 0xFF0D9488),
            HomeItem("rc_moon", "A Trip to the Moon", "Early cinema fantasy short", "1902", "Fantasy", 0xFF172554, 0xFF2563EB),
            HomeItem("rc_carnival", "Carnival of Souls", "Atmospheric cult thriller", "1962", "Thriller", 0xFF31102F, 0xFF9333EA),
            HomeItem("rc_sherlock", "Sherlock Jr.", "Buster Keaton optical illusions", "1924", "Comedy", 0xFF422006, 0xFFB45309),
            HomeItem("rc_steamboat", "Steamboat Bill, Jr.", "Classic stunt comedy feature", "1928", "Adventure", 0xFF0C4A6E, 0xFF0284C7),
        )

        val MY_LIST_ITEMS = listOf(
            HomeItem("ml_caligari", "Cabinet of Dr. Caligari", "German Expressionist classic", "1920", "Mystery", 0xFF1F2937, 0xFF6B7280),
            HomeItem("ml_dementia", "Dementia 13", "Gothic Irish manor thriller", "1963", "Thriller", 0xFF1E293B, 0xFF0F766E),
            HomeItem("ml_house", "House on Haunted Hill", "Mid-century haunted mystery", "1959", "Horror", 0xFF3B0764, 0xFF7E22CE),
            HomeItem("ml_plan9", "Little Shop of Horrors", "Dark botanical cult comedy", "1960", "Comedy", 0xFF14532D, 0xFF16A34A),
            HomeItem("ml_detour", "Detour", "Sharp film-noir road story", "1945", "Noir", 0xFF450A0A, 0xFF991B1B),
        )

        val DOCK_ITEMS = listOf(
            HomeItem("dk_netflix", "Netflix", "Browse region IN titles in Phase 7", "IN", "Watch provider", 0xFF450A0A, 0xFFB91C1C),
            HomeItem("dk_prime", "Prime", "Browse region IN titles in Phase 7", "IN", "Watch provider", 0xFF0C4A6E, 0xFF0284C7),
            HomeItem("dk_hotstar", "Hotstar", "Browse region IN titles in Phase 7", "IN", "Watch provider", 0xFF1E1B4B, 0xFF2563EB),
            HomeItem("dk_movies", "Movies", "Your public domain catalog & offline player", "PD", "Own library", 0xFF064E3B, 0xFF10B981),
        )
    }
}

/**
 * Shared single-source-of-truth state holder driving `tvui/`.
 * `remote/` sends [RemoteAction] events to [dispatch].
 */
class TvStateHolder {
    private val _state = MutableStateFlow(TvState())
    val state: StateFlow<TvState> = _state.asStateFlow()

    fun syncVolume(percent: Int) {
        _state.update { it.copy(volumePercent = percent.coerceIn(0, 100)) }
    }

    fun syncBattery(percent: Int) {
        _state.update { it.copy(phoneBatteryPercent = percent.coerceIn(0, 100)) }
    }

    fun setWidgets(widgets: List<LockWidgetType>) {
        _state.update { it.copy(enabledWidgets = widgets) }
    }

    fun setMovies(movies: List<MovieEntry>, progress: Map<String, WatchProgress>) {
        _state.update { it.copy(movies = movies, watchProgress = progress) }
    }

    fun updatePlayerProgress(movieId: String, positionMs: Long, durationMs: Long) {
        _state.update { current ->
            val updatedMap = current.watchProgress.toMutableMap().apply {
                put(movieId, WatchProgress(positionMs, durationMs))
            }
            current.copy(
                playerPositionMs = positionMs,
                playerDurationMs = durationMs,
                watchProgress = updatedMap,
            )
        }
    }

    fun setProviderLoading(provider: StreamingProvider) {
        _state.update {
            it.copy(
                activeProvider = provider,
                providerLoading = true,
                providerError = null,
                providerFocusIndex = 0,
            )
        }
    }

    fun setProviderResults(provider: StreamingProvider, titles: List<TmdbTitle>?, error: String?) {
        _state.update {
            if (it.activeProvider != provider) return@update it
            it.copy(
                providerTitles = titles ?: emptyList(),
                providerLoading = false,
                providerError = error,
                providerFocusIndex = 0,
            )
        }
    }

    fun clearPendingLaunch() {
        _state.update { it.copy(pendingLaunchProvider = null, pendingLaunchYouTube = false) }
    }

    fun exitYouTubeToHome() {
        _state.update {
            it.copy(
                currentScreen = TvScreen.HOME,
                pendingWebCommand = null,
                lastAction = "Home",
            )
        }
    }

    fun tickMusicPlayback() {
        _state.update { current ->
            if (!current.isPlaying) return@update current
            val track = current.currentTrack
            val nextSec = (current.musicElapsedSec + 1) % track.durationSec.coerceAtLeast(1)
            val progress = (nextSec.toFloat() / track.durationSec.coerceAtLeast(1)).coerceIn(0f, 1f)
            current.copy(
                musicElapsedSec = nextSec,
                nowPlayingTitle = track.title,
                nowPlayingArtist = track.artist,
                nowPlayingProgress = progress,
            )
        }
    }

    fun dispatch(action: RemoteAction) {
        _state.update { current ->
            val nextCount = current.actionCount + 1
            if (current.isLocked &&
                action !is RemoteAction.Unlock &&
                action !is RemoteAction.ToggleWidget &&
                action !is RemoteAction.MoveWidget
            ) {
                return@update current.copy(lastAction = "Locked (tap Unlock)", actionCount = nextCount)
            }

            // Route actions based on active screen when unlocked
            when (action) {
                RemoteAction.OpenMovies -> return@update current.copy(
                    isLocked = false,
                    currentScreen = TvScreen.MOVIES,
                    movieFocusIndex = 0,
                    bannerMessage = null,
                    lastAction = "Opened Movies",
                    actionCount = nextCount,
                )

                RemoteAction.ToggleSubtitles -> return@update current.copy(
                    playerSubtitlesEnabled = !current.playerSubtitlesEnabled,
                    lastAction = if (!current.playerSubtitlesEnabled) "Subtitles ON" else "Subtitles OFF",
                    actionCount = nextCount,
                )

                RemoteAction.MusicPrev -> return@update switchMusicTrack(current, -1, nextCount)
                RemoteAction.MusicNext -> return@update switchMusicTrack(current, 1, nextCount)
                RemoteAction.ToggleLyrics -> return@update current.copy(
                    musicShowLyrics = !current.musicShowLyrics,
                    musicShowQueue = false,
                    lastAction = if (!current.musicShowLyrics) "Lyrics ON" else "Lyrics OFF",
                    actionCount = nextCount,
                )
                RemoteAction.ToggleQueue -> return@update current.copy(
                    musicShowQueue = !current.musicShowQueue,
                    musicShowLyrics = false,
                    lastAction = if (!current.musicShowQueue) "Queue ON" else "Queue OFF",
                    actionCount = nextCount,
                )

                RemoteAction.RequestMirroring -> return@update current.copy(
                    mirrorRequestSeq = current.mirrorRequestSeq + 1,
                    lastAction = "Requesting screen mirroring...",
                    actionCount = nextCount,
                )

                RemoteAction.Home -> return@update current.copy(
                    isLocked = false,
                    currentScreen = TvScreen.HOME,
                    activeZone = HomeZone.ROW_CONTINUE,
                    continueIndex = 0,
                    topNavIndex = 0,
                    bannerMessage = null,
                    lastAction = "Home",
                    actionCount = nextCount,
                )

                RemoteAction.Lock -> return@update current.copy(
                    isLocked = true,
                    bannerMessage = null,
                    lastAction = "Locked",
                    actionCount = nextCount,
                )

                RemoteAction.Unlock -> return@update current.copy(
                    isLocked = false,
                    unlockSeq = if (current.isLocked) current.unlockSeq + 1 else current.unlockSeq,
                    bannerMessage = null,
                    lastAction = "Unlocked",
                    actionCount = nextCount,
                )

                is RemoteAction.Volume -> {
                    val vol = (current.volumePercent + action.deltaPercent).coerceIn(0, 100)
                    return@update current.copy(volumePercent = vol, lastAction = "Volume $vol%", actionCount = nextCount)
                }

                is RemoteAction.ToggleWidget -> {
                    val list = current.enabledWidgets.toMutableList()
                    if (list.contains(action.type)) list.remove(action.type) else list.add(action.type)
                    return@update current.copy(enabledWidgets = list, lastAction = "Widgets updated", actionCount = nextCount)
                }

                is RemoteAction.MoveWidget -> {
                    val list = current.enabledWidgets.toMutableList()
                    val idx = list.indexOf(action.type)
                    if (idx >= 0) {
                        val target = (idx + action.delta).coerceIn(0, list.lastIndex)
                        if (target != idx) {
                            list.removeAt(idx)
                            list.add(target, action.type)
                        }
                    }
                    return@update current.copy(enabledWidgets = list, lastAction = "Reordered ${action.type.label}", actionCount = nextCount)
                }

                else -> Unit
            }

            when (current.currentScreen) {
                TvScreen.MOVIES -> handleMoviesScreen(current, action, nextCount)
                TvScreen.MOVIE_DETAILS -> handleMovieDetailsScreen(current, action, nextCount)
                TvScreen.MOVIE_PLAYER -> handleMoviePlayerScreen(current, action, nextCount)
                TvScreen.PROVIDER -> handleProviderScreen(current, action, nextCount)
                TvScreen.MUSIC -> handleMusicScreen(current, action, nextCount)
                TvScreen.SETTINGS -> handleSettingsScreen(current, action, nextCount)
                TvScreen.YOUTUBE -> handleYouTubeScreen(current, action, nextCount)
                TvScreen.HOME -> handleHomeScreen(current, action, nextCount)
            }
        }
    }

    private fun handleYouTubeScreen(current: TvState, action: RemoteAction, nextCount: Long): TvState {
        val cmd = when (action) {
            RemoteAction.Up -> "up"
            RemoteAction.Down -> "down"
            RemoteAction.Left -> "left"
            RemoteAction.Right -> "right"
            RemoteAction.Select -> "select"
            RemoteAction.Back -> "back"
            RemoteAction.PlayPause -> "playpause"
            is RemoteAction.Text -> "search:${action.value}"
            else -> return current
        }
        return current.copy(
            pendingWebCommand = cmd,
            webCommandSeq = current.webCommandSeq + 1,
            lastAction = "YouTube: $cmd",
            actionCount = nextCount,
        )
    }

    private fun handleSettingsScreen(current: TvState, action: RemoteAction, nextCount: Long): TvState {
        return when (action) {
            RemoteAction.Up -> current.copy(
                settingsFocusIndex = (current.settingsFocusIndex - 1).coerceAtLeast(0),
                actionCount = nextCount,
            )
            RemoteAction.Down -> current.copy(
                settingsFocusIndex = (current.settingsFocusIndex + 1).coerceAtMost(9),
                actionCount = nextCount,
            )
            RemoteAction.Left, RemoteAction.Right -> {
                val delta = if (action == RemoteAction.Right) 1 else -1
                when (current.settingsFocusIndex) {
                    0 -> {
                        val entries = WallpaperPreset.entries
                        val next = entries[(entries.indexOf(current.wallpaperPreset) + delta + entries.size) % entries.size]
                        current.copy(wallpaperPreset = next, actionCount = nextCount)
                    }
                    1 -> {
                        val entries = AccentPreset.entries
                        val next = entries[(entries.indexOf(current.accentPreset) + delta + entries.size) % entries.size]
                        current.copy(accentPreset = next, actionCount = nextCount)
                    }
                    2 -> {
                        val next = (current.glassStrength + delta * 0.04f).coerceIn(0.08f, 0.28f)
                        current.copy(glassStrength = next, actionCount = nextCount)
                    }
                    3 -> {
                        val speeds = listOf("Slow", "Normal", "Fast")
                        val next = speeds[(speeds.indexOf(current.animationSpeed).coerceAtLeast(1) + delta + speeds.size) % speeds.size]
                        current.copy(animationSpeed = next, actionCount = nextCount)
                    }
                    4 -> {
                        val opts = listOf(0, 5, 15, 30)
                        val idx = opts.indexOf(current.lockTimeoutMinutes).coerceAtLeast(0)
                        current.copy(lockTimeoutMinutes = opts[(idx + delta + opts.size) % opts.size], actionCount = nextCount)
                    }
                    5 -> current.copy(lowEffectsMode = !current.lowEffectsMode, actionCount = nextCount)
                    else -> current
                }
            }
            RemoteAction.Back -> current.copy(
                currentScreen = TvScreen.HOME,
                lastAction = "Home",
                actionCount = nextCount,
            )
            else -> current
        }
    }

    private fun switchMusicTrack(current: TvState, delta: Int, nextCount: Long): TvState {
        val size = current.musicTracks.size
        val nextIdx = (current.musicTrackIndex + delta + size) % size
        val track = current.musicTracks[nextIdx]
        return current.copy(
            musicTrackIndex = nextIdx,
            musicElapsedSec = 0,
            isPlaying = true,
            nowPlayingTitle = track.title,
            nowPlayingArtist = track.artist,
            nowPlayingProgress = 0f,
            lastAction = "Track: ${track.title}",
            actionCount = nextCount,
        )
    }

    private fun handleMusicScreen(current: TvState, action: RemoteAction, nextCount: Long): TvState {
        return when (action) {
            RemoteAction.Left -> current.copy(
                musicBarFocusIndex = (current.musicBarFocusIndex - 1).coerceAtLeast(0),
                actionCount = nextCount,
            )
            RemoteAction.Right -> current.copy(
                musicBarFocusIndex = (current.musicBarFocusIndex + 1).coerceAtMost(4),
                actionCount = nextCount,
            )
            RemoteAction.Select -> when (current.musicBarFocusIndex) {
                0 -> switchMusicTrack(current, -1, nextCount)
                1 -> current.copy(isPlaying = !current.isPlaying, lastAction = if (!current.isPlaying) "Play" else "Pause", actionCount = nextCount)
                2 -> switchMusicTrack(current, 1, nextCount)
                3 -> current.copy(musicShowLyrics = !current.musicShowLyrics, musicShowQueue = false, actionCount = nextCount)
                4 -> current.copy(musicShowQueue = !current.musicShowQueue, musicShowLyrics = false, actionCount = nextCount)
                else -> current
            }
            RemoteAction.PlayPause -> current.copy(
                isPlaying = !current.isPlaying,
                lastAction = if (!current.isPlaying) "Play" else "Pause",
                actionCount = nextCount,
            )
            RemoteAction.Back -> current.copy(
                currentScreen = TvScreen.HOME,
                musicShowLyrics = false,
                musicShowQueue = false,
                lastAction = "Home",
                actionCount = nextCount,
            )
            else -> current
        }
    }

    private fun handleProviderScreen(current: TvState, action: RemoteAction, nextCount: Long): TvState {
        val list = current.filteredProviderTitles
        return when (action) {
            RemoteAction.Left -> current.copy(
                providerFocusIndex = (current.providerFocusIndex - 1).coerceAtLeast(0),
                actionCount = nextCount,
            )
            RemoteAction.Right -> current.copy(
                providerFocusIndex = (current.providerFocusIndex + 1).coerceAtMost((list.size - 1).coerceAtLeast(0)),
                actionCount = nextCount,
            )
            RemoteAction.Select -> current.copy(
                pendingLaunchProvider = current.activeProvider,
                launchRequestSeq = current.launchRequestSeq + 1,
                lastAction = "Launching ${current.activeProvider.displayName}",
                actionCount = nextCount,
            )
            RemoteAction.Back -> current.copy(
                currentScreen = TvScreen.HOME,
                providerSearchQuery = "",
                lastAction = "Home",
                actionCount = nextCount,
            )
            is RemoteAction.Text -> current.copy(
                providerSearchQuery = action.value,
                providerFocusIndex = 0,
                lastAction = "Search: ${action.value}",
                actionCount = nextCount,
            )
            else -> current
        }
    }

    private fun handleMoviesScreen(current: TvState, action: RemoteAction, nextCount: Long): TvState {
        val list = current.filteredMovies
        return when (action) {
            RemoteAction.Left -> current.copy(
                movieFocusIndex = (current.movieFocusIndex - 1).coerceAtLeast(0),
                actionCount = nextCount,
            )
            RemoteAction.Right -> current.copy(
                movieFocusIndex = (current.movieFocusIndex + 1).coerceAtMost((list.size - 1).coerceAtLeast(0)),
                actionCount = nextCount,
            )
            RemoteAction.Select -> {
                val chosen = list.getOrNull(current.movieFocusIndex) ?: return current
                current.copy(
                    currentScreen = TvScreen.MOVIE_DETAILS,
                    selectedMovieId = chosen.id,
                    movieDetailButtonIndex = 0,
                    lastAction = "Details: ${chosen.title}",
                    actionCount = nextCount,
                )
            }
            RemoteAction.Back -> current.copy(
                currentScreen = TvScreen.HOME,
                movieSearchQuery = "",
                lastAction = "Home",
                actionCount = nextCount,
            )
            is RemoteAction.Text -> current.copy(
                movieSearchQuery = action.value,
                movieFocusIndex = 0,
                lastAction = "Search: ${action.value}",
                actionCount = nextCount,
            )
            else -> current
        }
    }

    private fun handleMovieDetailsScreen(current: TvState, action: RemoteAction, nextCount: Long): TvState {
        val movie = current.selectedMovie ?: return current.copy(currentScreen = TvScreen.MOVIES)
        return when (action) {
            RemoteAction.Left -> current.copy(
                movieDetailButtonIndex = (current.movieDetailButtonIndex - 1).coerceAtLeast(0),
                actionCount = nextCount,
            )
            RemoteAction.Right -> current.copy(
                movieDetailButtonIndex = (current.movieDetailButtonIndex + 1).coerceAtMost(1),
                actionCount = nextCount,
            )
            RemoteAction.Select -> {
                val startPos = if (current.movieDetailButtonIndex == 1) {
                    0L
                } else {
                    current.watchProgress[movie.id]?.positionMs ?: 0L
                }
                current.copy(
                    currentScreen = TvScreen.MOVIE_PLAYER,
                    isPlaying = true,
                    playerPositionMs = startPos,
                    playerSeekTargetMs = startPos,
                    playerSeekRequestId = current.playerSeekRequestId + 1,
                    playerHudVisible = true,
                    lastAction = "Playing ${movie.title}",
                    actionCount = nextCount,
                )
            }
            RemoteAction.Back -> current.copy(
                currentScreen = TvScreen.MOVIES,
                lastAction = "Back to Movies",
                actionCount = nextCount,
            )
            else -> current
        }
    }

    private fun handleMoviePlayerScreen(current: TvState, action: RemoteAction, nextCount: Long): TvState {
        return when (action) {
            RemoteAction.PlayPause -> current.copy(
                isPlaying = !current.isPlaying,
                playerHudVisible = true,
                lastAction = if (!current.isPlaying) "Play" else "Pause",
                actionCount = nextCount,
            )
            RemoteAction.Select -> current.copy(
                playerHudVisible = !current.playerHudVisible,
                actionCount = nextCount,
            )
            RemoteAction.Left -> {
                val target = (current.playerPositionMs - 5_000L).coerceAtLeast(0L)
                current.copy(
                    playerSeekTargetMs = target,
                    playerSeekRequestId = current.playerSeekRequestId + 1,
                    playerPositionMs = target,
                    playerHudVisible = true,
                    lastAction = "Seek -5s",
                    actionCount = nextCount,
                )
            }
            RemoteAction.Right -> {
                val maxDur = current.playerDurationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
                val target = (current.playerPositionMs + 5_000L).coerceAtMost(maxDur)
                current.copy(
                    playerSeekTargetMs = target,
                    playerSeekRequestId = current.playerSeekRequestId + 1,
                    playerPositionMs = target,
                    playerHudVisible = true,
                    lastAction = "Seek +5s",
                    actionCount = nextCount,
                )
            }
            is RemoteAction.Seek -> {
                val maxDur = current.playerDurationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
                val target = (current.playerPositionMs + action.deltaMs).coerceIn(0L, maxDur)
                current.copy(
                    playerSeekTargetMs = target,
                    playerSeekRequestId = current.playerSeekRequestId + 1,
                    playerPositionMs = target,
                    playerHudVisible = true,
                    lastAction = "Seek ${action.deltaMs / 1000}s",
                    actionCount = nextCount,
                )
            }
            RemoteAction.Back -> current.copy(
                currentScreen = TvScreen.MOVIE_DETAILS,
                isPlaying = false,
                lastAction = "Saved & exited player",
                actionCount = nextCount,
            )
            else -> current
        }
    }

    private fun handleHomeScreen(current: TvState, action: RemoteAction, nextCount: Long): TvState {
        return when (action) {
            RemoteAction.Up -> {
                val nextZone = when (current.activeZone) {
                    HomeZone.TOP_NAV -> HomeZone.TOP_NAV
                    HomeZone.ROW_CONTINUE -> HomeZone.TOP_NAV
                    HomeZone.ROW_RECENT -> HomeZone.ROW_CONTINUE
                    HomeZone.ROW_MYLIST -> HomeZone.ROW_RECENT
                    HomeZone.DOCK -> HomeZone.ROW_MYLIST
                }
                current.copy(activeZone = nextZone, bannerMessage = null, actionCount = nextCount)
                    .let { it.copy(lastAction = "Focus: ${it.focusedLabel}") }
            }

            RemoteAction.Down -> {
                val nextZone = when (current.activeZone) {
                    HomeZone.TOP_NAV -> HomeZone.ROW_CONTINUE
                    HomeZone.ROW_CONTINUE -> HomeZone.ROW_RECENT
                    HomeZone.ROW_RECENT -> HomeZone.ROW_MYLIST
                    HomeZone.ROW_MYLIST -> HomeZone.DOCK
                    HomeZone.DOCK -> HomeZone.DOCK
                }
                current.copy(activeZone = nextZone, bannerMessage = null, actionCount = nextCount)
                    .let { it.copy(lastAction = "Focus: ${it.focusedLabel}") }
            }

            RemoteAction.Left -> moveHorizontal(current, -1, nextCount)
            RemoteAction.Right -> moveHorizontal(current, 1, nextCount)

            RemoteAction.Select -> {
                if (current.activeZone == HomeZone.TOP_NAV && current.topNavIndex == 1) {
                    // Music in top nav
                    current.copy(
                        currentScreen = TvScreen.MUSIC,
                        musicBarFocusIndex = 1,
                        bannerMessage = null,
                        lastAction = "Opened Music",
                        actionCount = nextCount,
                    )
                } else if (current.activeZone == HomeZone.TOP_NAV && current.topNavIndex == 2) {
                    // YouTube in top nav -> open embedded WebView right inside GlassTV
                    current.copy(
                        currentScreen = TvScreen.YOUTUBE,
                        pendingWebCommand = "home",
                        webCommandSeq = current.webCommandSeq + 1,
                        bannerMessage = null,
                        lastAction = "Opened YouTube",
                        actionCount = nextCount,
                    )
                } else if (current.activeZone == HomeZone.TOP_NAV && current.topNavIndex == 3) {
                    // Cast (screen mirroring) in top nav
                    current.copy(
                        mirrorRequestSeq = current.mirrorRequestSeq + 1,
                        lastAction = "Requesting screen mirroring...",
                        actionCount = nextCount,
                    )
                } else if (current.activeZone == HomeZone.TOP_NAV && current.topNavIndex == 4) {
                    // Settings in top nav
                    current.copy(
                        currentScreen = TvScreen.SETTINGS,
                        settingsFocusIndex = 0,
                        bannerMessage = null,
                        lastAction = "Opened Settings",
                        actionCount = nextCount,
                    )
                } else if (current.activeZone == HomeZone.DOCK) {
                    when (current.dockIndex) {
                        0 -> current.copy(
                            currentScreen = TvScreen.PROVIDER,
                            activeProvider = StreamingProvider.NETFLIX,
                            providerFocusIndex = 0,
                            providerSearchQuery = "",
                            bannerMessage = null,
                            lastAction = "Opened Netflix",
                            actionCount = nextCount,
                        )
                        1 -> current.copy(
                            currentScreen = TvScreen.PROVIDER,
                            activeProvider = StreamingProvider.PRIME,
                            providerFocusIndex = 0,
                            providerSearchQuery = "",
                            bannerMessage = null,
                            lastAction = "Opened Prime",
                            actionCount = nextCount,
                        )
                        2 -> current.copy(
                            currentScreen = TvScreen.PROVIDER,
                            activeProvider = StreamingProvider.HOTSTAR,
                            providerFocusIndex = 0,
                            providerSearchQuery = "",
                            bannerMessage = null,
                            lastAction = "Opened Hotstar",
                            actionCount = nextCount,
                        )
                        3 -> current.copy(
                            currentScreen = TvScreen.MOVIES,
                            movieFocusIndex = 0,
                            bannerMessage = null,
                            lastAction = "Opened Movies",
                            actionCount = nextCount,
                        )
                        else -> current
                    }
                } else {
                    current.copy(
                        bannerMessage = "Selected: ${current.focusedLabel}",
                        lastAction = "Select: ${current.focusedLabel}",
                        actionCount = nextCount,
                    )
                }
            }

            RemoteAction.Back -> current.copy(
                bannerMessage = null,
                activeZone = if (current.bannerMessage != null) current.activeZone else HomeZone.ROW_CONTINUE,
                lastAction = "Back",
                actionCount = nextCount,
            )

            is RemoteAction.Text -> current.copy(
                typedText = action.value,
                bannerMessage = if (action.value.isNotEmpty()) "Typed: \"${action.value}\"" else null,
                lastAction = "Text: \"${action.value}\"",
                actionCount = nextCount,
            )

            RemoteAction.PlayPause -> current.copy(
                isPlaying = !current.isPlaying,
                lastAction = if (!current.isPlaying) "Play" else "Pause",
                actionCount = nextCount,
            )

            is RemoteAction.Seek -> {
                val pos = (current.positionMs + action.deltaMs).coerceAtLeast(0L)
                current.copy(positionMs = pos, lastAction = "Seek ${action.deltaMs / 1000}s", actionCount = nextCount)
            }

            else -> current
        }
    }

    private fun moveHorizontal(current: TvState, delta: Int, nextCount: Long): TvState {
        val updated = when (current.activeZone) {
            HomeZone.TOP_NAV -> current.copy(
                topNavIndex = (current.topNavIndex + delta).coerceIn(0, current.topNavItems.lastIndex),
            )
            HomeZone.ROW_CONTINUE -> current.copy(
                continueIndex = (current.continueIndex + delta).coerceIn(0, current.continueRow.lastIndex),
            )
            HomeZone.ROW_RECENT -> current.copy(
                recentIndex = (current.recentIndex + delta).coerceIn(0, current.recentRow.lastIndex),
            )
            HomeZone.ROW_MYLIST -> current.copy(
                myListIndex = (current.myListIndex + delta).coerceIn(0, current.myListRow.lastIndex),
            )
            HomeZone.DOCK -> current.copy(
                dockIndex = (current.dockIndex + delta).coerceIn(0, current.dockItems.lastIndex),
            )
        }
        return updated.copy(bannerMessage = null, lastAction = "Focus: ${updated.focusedLabel}", actionCount = nextCount)
    }
}
