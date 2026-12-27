package com.glasstv.app.remote

import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasstv.app.CastStreamingService
import com.glasstv.app.cast.BindMode
import com.glasstv.app.cast.CAST_PORT
import com.glasstv.app.cast.CastDiscovery
import com.glasstv.app.cast.CastV2Client
import com.glasstv.app.cast.DiscoveredDevice
import com.glasstv.app.cast.LocalInterfaceInfo
import com.glasstv.app.cast.StreamStats
import com.glasstv.app.cast.VideoProfile
import com.glasstv.app.data.AppLauncher
import com.glasstv.app.data.LockWidgetType
import com.glasstv.app.data.RemoteAction
import com.glasstv.app.data.TmdbClient
import com.glasstv.app.data.TvScreen
import com.glasstv.app.data.TvState
import com.glasstv.app.data.TvStateHolder
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteScreen(
    context: Context,
    initialIp: String,
    initialProfile: VideoProfile,
    initialTmdbKey: String,
    initialCatalogUrl: String,
    onSaveProfile: (VideoProfile) -> Unit,
    onSaveTmdbKey: (String) -> Unit,
    onSaveCatalogUrl: (String) -> Unit,
    onRequestMirroring: (ip: String, bindMode: BindMode, profile: VideoProfile) -> Unit,
    client: CastV2Client,
    streamingService: CastStreamingService?,
    stateHolder: TvStateHolder,
    onSaveWidgets: (List<LockWidgetType>) -> Unit,
    onStartForegroundService: () -> Unit,
    logs: List<String>,
    onLog: (String) -> Unit,
    onClearLogs: () -> Unit,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val connState by client.state.collectAsState()
    val tvState by stateHolder.state.collectAsState()
    val streamStats by (streamingService?.stats?.collectAsState() ?: remember { mutableStateOf(StreamStats()) })
    val thermal by (streamingService?.thermalLabel?.collectAsState() ?: remember { mutableStateOf("Normal") })

    var ipText by remember { mutableStateOf(initialIp) }
    var bindMode by remember { mutableStateOf(BindMode.AUTO) }
    var selectedProfile by remember { mutableStateOf(initialProfile) }
    var toneEnabled by remember { mutableStateOf(false) }
    var showKeyboard by remember { mutableStateOf(false) }
    var keyboardText by remember { mutableStateOf("") }
    var tmdbKeyText by remember { mutableStateOf(initialTmdbKey) }
    var catalogUrlText by remember { mutableStateOf(initialCatalogUrl) }
    var showDetails by remember { mutableStateOf(false) }
    var showWidgets by remember { mutableStateOf(false) }

    var isDiscovering by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<DiscoveredDevice>>(emptyList()) }
    var interfaces by remember { mutableStateOf<List<LocalInterfaceInfo>>(CastDiscovery.listIpv4Interfaces()) }

    // Sync local volume slider from real Chromecast receiver status
    LaunchedEffect(connState.receiverStatus?.volumeLevel) {
        val realVol = connState.receiverStatus?.volumeLevel ?: return@LaunchedEffect
        stateHolder.syncVolume((realVol * 100).toInt())
    }

    // Fetch TMDB region IN titles whenever entering a provider screen
    LaunchedEffect(tvState.currentScreen, tvState.activeProvider, tmdbKeyText) {
        if (tvState.currentScreen == TvScreen.PROVIDER) {
            val prov = tvState.activeProvider
            stateHolder.setProviderLoading(prov)
            val res = TmdbClient.fetchProviderTitles(tmdbKeyText, prov, "IN")
            res.onSuccess { titles ->
                stateHolder.setProviderResults(prov, titles, null)
                onLog("TMDB: loaded ${titles.size} titles for ${prov.displayName} (IN)")
            }.onFailure { err ->
                stateHolder.setProviderResults(prov, null, err.message ?: "TMDB error")
                onLog("TMDB error (${prov.displayName}): ${err.message}")
            }
        }
    }

    // Launch official phone apps requested by the TV UI
    LaunchedEffect(tvState.launchRequestSeq) {
        val prov = tvState.pendingLaunchProvider
        if (prov != null) {
            val r = AppLauncher.launchProvider(context, prov)
            r.onSuccess { msg -> onLog("$msg (Hotspot phone: cast from second phone)") }
                .onFailure { e -> onLog(e.message ?: "App launch failed") }
            stateHolder.clearPendingLaunch()
        } else if (tvState.pendingLaunchYouTube) {
            val r = AppLauncher.launchYouTube(context)
            r.onSuccess { onLog(it) }.onFailure { onLog(it.message ?: "YouTube launch failed") }
            stateHolder.clearPendingLaunch()
        }
    }

    // Trigger MediaProjection screen-mirroring permission prompt when TV requests Cast
    LaunchedEffect(tvState.mirrorRequestSeq) {
        if (tvState.mirrorRequestSeq > 0 && connState.isConnected) {
            onRequestMirroring(ipText.trim(), bindMode, selectedProfile)
        }
    }

    fun send(action: RemoteAction) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        stateHolder.dispatch(action)
        if (action is RemoteAction.Volume) {
            val nextLevel = stateHolder.state.value.volumePercent / 100f
            client.setVolume(nextLevel)
        }
        if (action is RemoteAction.ToggleWidget || action is RemoteAction.MoveWidget) {
            onSaveWidgets(stateHolder.state.value.enabledWidgets)
        }
    }

    // While casting & locked: phone remote shows ONLY the Unlock button (per plan.md)
    if (tvState.isLocked && streamStats.active) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Button(
                onClick = { send(RemoteAction.Unlock) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0EA5E9)),
            ) {
                Text("Unlock", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        return
    }

    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header + live status pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "GlassTV Remote",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = if (streamStats.active) {
                        "Casting ${streamStats.profile.displayName} · ${String.format(Locale.US, "%.0f fps", streamStats.fps)}"
                    } else if (connState.isConnected) {
                        "Connected to ${connState.targetIp}"
                    } else {
                        "Not connected"
                    },
                    fontSize = 12.sp,
                    color = if (streamStats.active) Color(0xFF4ADE80) else Color(0xFF94A3B8),
                )
            }
            OutlinedButton(onClick = { showDetails = !showDetails }) {
                Text(if (showDetails) "Hide Info" else "Setup & Log", fontSize = 12.sp)
            }
        }

        // Big Cast button when not streaming
        if (!streamStats.active) {
            Button(
                onClick = {
                    onStartForegroundService()
                    if (!connState.isConnected) {
                        client.connect(ipText.trim(), CAST_PORT, bindMode)
                        onLog("Connecting to ${ipText.trim()}... tap Cast again once connected.")
                    } else {
                        streamingService?.startTestStream(client, ipText.trim(), bindMode, selectedProfile, onLog)
                    }
                },
                enabled = streamingService != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Text(
                    text = if (connState.isConnected) "Cast (${selectedProfile.displayName})" else "Connect & Cast",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // When locked: single Unlock button (matches plan.md)
        if (tvState.isLocked && streamStats.active) {
            Button(
                onClick = { send(RemoteAction.Unlock) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0EA5E9)),
            ) {
                Text("Unlock", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        } else {
            // Swipe / D-Pad Touch Pad
            val padLabel = when (tvState.currentScreen) {
                TvScreen.MOVIES -> tvState.filteredMovies.getOrNull(tvState.movieFocusIndex)?.title ?: "Movies"
                TvScreen.MOVIE_DETAILS -> if (tvState.movieDetailButtonIndex == 0) "Play / Resume" else "Start Over"
                TvScreen.MOVIE_PLAYER -> tvState.selectedMovie?.title ?: "Playing"
                TvScreen.PROVIDER -> tvState.filteredProviderTitles.getOrNull(tvState.providerFocusIndex)?.title ?: tvState.activeProvider.displayName
                TvScreen.MUSIC -> tvState.currentTrack.title
                TvScreen.SETTINGS -> "Settings"
                TvScreen.YOUTUBE -> "YouTube (focus box)"
                TvScreen.HOME -> tvState.focusedLabel
            }
            SwipePad(
                focusedLabel = padLabel,
                onDirection = ::send,
                onSelect = { send(RemoteAction.Select) },
            )

            // Extra music controls / live music pill
            if (tvState.currentScreen == TvScreen.MUSIC) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = { send(RemoteAction.MusicPrev) }, modifier = Modifier.weight(1f)) {
                        Text("Prev", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { send(RemoteAction.MusicNext) }, modifier = Modifier.weight(1f)) {
                        Text("Next", fontSize = 12.sp)
                    }
                    FilterChip(
                        selected = tvState.musicShowLyrics,
                        onClick = { send(RemoteAction.ToggleLyrics) },
                        label = { Text("Lyrics", fontSize = 12.sp) },
                    )
                    FilterChip(
                        selected = tvState.musicShowQueue,
                        onClick = { send(RemoteAction.ToggleQueue) },
                        label = { Text("Queue", fontSize = 12.sp) },
                    )
                }
            } else if (tvState.isPlaying && tvState.currentScreen != TvScreen.MOVIE_PLAYER) {
                // Compact Now Playing Music Pill when audio is active (per plan.md)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF141E30), RoundedCornerShape(999.dp))
                        .border(1.dp, Color(0xFF2B3B55), RoundedCornerShape(999.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "♪  ${tvState.currentTrack.title}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "⏮",
                            fontSize = 14.sp,
                            color = Color(0xFF7DD3FC),
                            modifier = Modifier.clickable { send(RemoteAction.MusicPrev) },
                        )
                        Text(
                            text = if (tvState.isPlaying) "❚❚" else "▶",
                            fontSize = 14.sp,
                            color = Color.White,
                            modifier = Modifier.clickable { send(RemoteAction.PlayPause) },
                        )
                        Text(
                            text = "⏭",
                            fontSize = 14.sp,
                            color = Color(0xFF7DD3FC),
                            modifier = Modifier.clickable { send(RemoteAction.MusicNext) },
                        )
                    }
                }
            }

            // Extra player controls while watching a movie
            if (tvState.currentScreen == TvScreen.MOVIE_PLAYER) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = { send(RemoteAction.Seek(-10_000L)) }, modifier = Modifier.weight(1f)) {
                        Text("-10s", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { send(RemoteAction.Seek(10_000L)) }, modifier = Modifier.weight(1f)) {
                        Text("+10s", fontSize = 12.sp)
                    }
                    FilterChip(
                        selected = tvState.playerSubtitlesEnabled,
                        onClick = { send(RemoteAction.ToggleSubtitles) },
                        label = { Text(if (tvState.playerSubtitlesEnabled) "CC ON" else "CC OFF", fontSize = 12.sp) },
                    )
                }
            }

            // Back / Home / Play-Pause / Lock
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { send(RemoteAction.Back) }, modifier = Modifier.weight(1f)) {
                    Text("Back", fontSize = 13.sp)
                }
                OutlinedButton(onClick = { send(RemoteAction.Home) }, modifier = Modifier.weight(1f)) {
                    Text("Home", fontSize = 13.sp)
                }
                OutlinedButton(onClick = { send(RemoteAction.PlayPause) }, modifier = Modifier.weight(1f)) {
                    Text(if (tvState.isPlaying) "Pause" else "Play", fontSize = 13.sp)
                }
                OutlinedButton(onClick = { send(RemoteAction.Lock) }, modifier = Modifier.weight(1f)) {
                    Text("Lock", fontSize = 13.sp)
                }
            }

            // Volume & Keyboard row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { send(RemoteAction.Volume(-10)) }, modifier = Modifier.weight(1f)) {
                    Text("Vol -")
                }
                Text(
                    text = "${tvState.volumePercent}%",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = Color(0xFFCBD5E1),
                )
                OutlinedButton(onClick = { send(RemoteAction.Volume(10)) }, modifier = Modifier.weight(1f)) {
                    Text("Vol +")
                }
                Button(onClick = { showKeyboard = !showKeyboard }, modifier = Modifier.weight(1.2f)) {
                    Text("Keyboard", fontSize = 12.sp)
                }
            }

            // Optional keyboard input
            AnimatedVisibility(visible = showKeyboard) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = keyboardText,
                        onValueChange = { keyboardText = it },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        label = { Text(if (tvState.currentScreen == TvScreen.YOUTUBE) "Search YouTube..." else "Send text to TV") },
                    )
                    Button(
                        onClick = {
                            send(RemoteAction.Text(keyboardText))
                            keyboardText = ""
                        },
                    ) {
                        Text("Send")
                    }
                }
            }
        }

        // User Setting: Picture Mode (kept on phone remote for now, moves to Settings later)
        CardBox(borderColor = Color(0xFF334155)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Picture Mode", fontWeight = FontWeight.SemiBold, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (showWidgets) "Hide Widgets" else "Lock Widgets",
                        color = Color(0xFF7DD3FC),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { showWidgets = !showWidgets },
                    )
                    if (streamStats.active) {
                        Text(
                            text = "Stop Cast",
                            color = Color(0xFFFCA5A5),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { streamingService?.stopStream(onLog) },
                        )
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoProfile.entries.forEach { profile ->
                    FilterChip(
                        selected = selectedProfile == profile,
                        onClick = {
                            if (selectedProfile != profile) {
                                selectedProfile = profile
                                onSaveProfile(profile)
                                onLog("Picture mode saved: ${profile.label}")
                                if (streamStats.active && connState.isConnected && streamingService != null) {
                                    onStartForegroundService()
                                    streamingService.switchProfileAndRestart(
                                        client,
                                        ipText.trim(),
                                        bindMode,
                                        profile,
                                        onLog,
                                    )
                                }
                            }
                        },
                        label = { Text(profile.label, fontSize = 12.sp) },
                    )
                }
            }
            if (connState.isConnected) {
                OutlinedButton(
                    onClick = { onRequestMirroring(ipText.trim(), bindMode, selectedProfile) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Mirror Phone Screen (asks permission)", fontSize = 12.sp)
                }
            }
        }

        // Lock Screen Widget Manager (add / remove / arrange from phone)
        AnimatedVisibility(visible = showWidgets) {
            CardBox(borderColor = Color(0xFF38BDF8)) {
                Text("Lock Screen Widgets", fontWeight = FontWeight.SemiBold, color = Color.White)
                Text(
                    text = "Tap chips to add/remove. Use ↑ / ↓ to arrange order.",
                    fontSize = 11.sp,
                    color = Color(0xFF94A3B8),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LockWidgetType.entries.forEach { type ->
                        val enabled = tvState.enabledWidgets.contains(type)
                        FilterChip(
                            selected = enabled,
                            onClick = { send(RemoteAction.ToggleWidget(type)) },
                            label = { Text(if (enabled) "✓ ${type.label}" else "+ ${type.label}", fontSize = 12.sp) },
                        )
                    }
                }
                if (tvState.enabledWidgets.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        tvState.enabledWidgets.forEachIndexed { idx, type ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF1E293B), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${idx + 1}. ${type.label}",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        text = "↑",
                                        fontSize = 16.sp,
                                        color = if (idx > 0) Color(0xFF7DD3FC) else Color(0xFF475569),
                                        modifier = Modifier.clickable(enabled = idx > 0) {
                                            send(RemoteAction.MoveWidget(type, -1))
                                        },
                                    )
                                    Text(
                                        text = "↓",
                                        fontSize = 16.sp,
                                        color = if (idx < tvState.enabledWidgets.lastIndex) Color(0xFF7DD3FC) else Color(0xFF475569),
                                        modifier = Modifier.clickable(enabled = idx < tvState.enabledWidgets.lastIndex) {
                                            send(RemoteAction.MoveWidget(type, 1))
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Expandable Setup, Discovery & Debug Panel
        AnimatedVisibility(visible = showDetails || !connState.isConnected) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Debug stats when streaming
                if (streamStats.active) {
                    CardBox(borderColor = Color(0xFF22C55E)) {
                        Text("Stream Debug", fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text(
                            text = String.format(
                                Locale.US,
                                "%s  ·  %.1f fps  ·  %.2f / %.1f Mbps  ·  UDP %d",
                                streamStats.profile.displayName,
                                streamStats.fps,
                                streamStats.bitrateMbps,
                                streamStats.targetBitrateMbps,
                                streamStats.udpPort,
                            ),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = Color(0xFFE2E8F0),
                        )
                        Text(
                            text = "Drop: ${streamStats.framesDropped}  ·  Resent: ${streamStats.packetsResent}  ·  Audio: ${if (streamStats.audioAccepted) "Opus OK" else "Waiting"}  ·  Thermal: $thermal",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = Color(0xFFCBD5E1),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = toneEnabled,
                                onClick = {
                                    toneEnabled = !toneEnabled
                                    streamingService?.setToneEnabled(toneEnabled, onLog)
                                },
                                label = { Text(if (toneEnabled) "Tone: ON" else "Tone: Muted", fontSize = 12.sp) },
                            )
                            OutlinedButton(onClick = { streamingService?.requestKeyFrame(onLog) }) {
                                Text("Keyframe", fontSize = 12.sp)
                            }
                        }
                    }
                }

                // Connection card
                CardBox {
                    Text("Chromecast Connection", fontWeight = FontWeight.SemiBold, color = Color.White)
                    OutlinedTextField(
                        value = ipText,
                        onValueChange = { ipText = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("IPv4 address (port $CAST_PORT)") },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BindMode.entries.forEach { mode ->
                            FilterChip(
                                selected = bindMode == mode,
                                onClick = { bindMode = mode },
                                label = { Text(mode.label, fontSize = 11.sp) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                interfaces = CastDiscovery.listIpv4Interfaces()
                                client.connect(ipText, CAST_PORT, bindMode)
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Connect") }
                        OutlinedButton(
                            enabled = !isDiscovering && !isScanning,
                            onClick = {
                                isDiscovering = true
                                scope.launch {
                                    val found = CastDiscovery.discoverMdns(context, 5000L, onLog)
                                    if (found.isNotEmpty()) discovered = found
                                    isDiscovering = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (isDiscovering) "Finding..." else "mDNS Find") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            enabled = !isDiscovering && !isScanning,
                            onClick = {
                                isScanning = true
                                scope.launch {
                                    val bind = bindMode != BindMode.DEFAULT_ROUTE
                                    val found = CastDiscovery.scanSubnetsForCast(ipText, bind, onLog = onLog)
                                    if (found.isNotEmpty()) discovered = found
                                    isScanning = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (isScanning) "Scanning..." else "Scan Subnet") }
                        if (connState.isConnected) {
                            OutlinedButton(
                                onClick = { client.disconnect() },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFCA5A5)),
                                modifier = Modifier.weight(1f),
                            ) { Text("Disconnect") }
                        }
                    }

                    discovered.forEach { dev ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF1E293B), RoundedCornerShape(8.dp))
                                .clickable {
                                    ipText = dev.ip
                                    onLog("Selected ${dev.ip} (${dev.source})")
                                }
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("${dev.name} (${dev.ip})", color = Color.White, fontSize = 12.sp)
                            Text("Use", color = Color(0xFF7DD3FC), fontSize = 12.sp)
                        }
                    }
                }

                // TMDB API key & catalog URL card
                CardBox {
                    Text("TMDB API Key & Catalog URL", fontWeight = FontWeight.SemiBold, color = Color.White)
                    OutlinedTextField(
                        value = tmdbKeyText,
                        onValueChange = {
                            tmdbKeyText = it
                            onSaveTmdbKey(it.trim())
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("TMDB v3 API key (TMDB · JustWatch)") },
                    )
                    OutlinedTextField(
                        value = catalogUrlText,
                        onValueChange = {
                            catalogUrlText = it
                            onSaveCatalogUrl(it.trim())
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Website catalog.json URL (optional)") },
                    )
                }

                // Log card
                CardBox {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Log (${logs.size})", fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text(
                            text = "Clear",
                            color = Color(0xFF7DD3FC),
                            fontSize = 12.sp,
                            modifier = Modifier.clickable { onClearLogs() },
                        )
                    }
                    logs.take(30).forEach { line ->
                        Text(
                            text = line,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = Color(0xFFCBD5E1),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SwipePad(
    focusedLabel: String,
    onDirection: (RemoteAction) -> Unit,
    onSelect: () -> Unit,
) {
    var accX by remember { mutableFloatStateOf(0f) }
    var accY by remember { mutableFloatStateOf(0f) }
    val stepThreshold = 72f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(230.dp)
            .background(Color(0xFF141B29), RoundedCornerShape(24.dp))
            .border(1.dp, Color(0xFF2B3B55), RoundedCornerShape(24.dp))
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onSelect() })
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        accX = 0f
                        accY = 0f
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        accX += dragAmount.x
                        accY += dragAmount.y
                        if (abs(accX) >= stepThreshold && abs(accX) >= abs(accY)) {
                            onDirection(if (accX > 0) RemoteAction.Right else RemoteAction.Left)
                            accX = 0f
                            accY = 0f
                        } else if (abs(accY) >= stepThreshold) {
                            onDirection(if (accY > 0) RemoteAction.Down else RemoteAction.Up)
                            accX = 0f
                            accY = 0f
                        }
                    },
                )
            },
    ) {
        // Directional quick-tap buttons on edges
        Text(
            text = "▲",
            fontSize = 20.sp,
            color = Color(0xFF7DD3FC),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .clickable { onDirection(RemoteAction.Up) }
                .padding(14.dp),
        )
        Text(
            text = "▼",
            fontSize = 20.sp,
            color = Color(0xFF7DD3FC),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .clickable { onDirection(RemoteAction.Down) }
                .padding(14.dp),
        )
        Text(
            text = "◀",
            fontSize = 20.sp,
            color = Color(0xFF7DD3FC),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .clickable { onDirection(RemoteAction.Left) }
                .padding(18.dp),
        )
        Text(
            text = "▶",
            fontSize = 20.sp,
            color = Color(0xFF7DD3FC),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .clickable { onDirection(RemoteAction.Right) }
                .padding(18.dp),
        )

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = focusedLabel.ifEmpty { "Swipe or tap" },
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = "Swipe to move · Tap for OK",
                fontSize = 12.sp,
                color = Color(0xFF64748B),
            )
        }
    }
}

@Composable
private fun CardBox(
    borderColor: Color = Color(0xFF263248),
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF141B29), RoundedCornerShape(14.dp))
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}
