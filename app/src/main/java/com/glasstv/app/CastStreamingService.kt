package com.glasstv.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.glasstv.app.cast.BindMode
import com.glasstv.app.cast.CastStreamingSession
import com.glasstv.app.cast.CastV2Client
import com.glasstv.app.cast.StreamStats
import com.glasstv.app.cast.VideoProfile
import com.glasstv.app.data.TvStateHolder
import com.glasstv.app.media.AudioToneEncoder
import com.glasstv.app.media.VideoEncoder
import com.glasstv.app.tvui.TvPresentationHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class CastStreamingService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): CastStreamingService = this@CastStreamingService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _stats = MutableStateFlow(StreamStats())
    val stats: StateFlow<StreamStats> = _stats.asStateFlow()

    private val _thermalLabel = MutableStateFlow("Normal")
    val thermalLabel: StateFlow<String> = _thermalLabel.asStateFlow()

    val stateHolder = TvStateHolder()

    private var castSession: CastStreamingSession? = null
    private var videoEncoder: VideoEncoder? = null
    private var audioEncoder: AudioToneEncoder? = null
    private var tvPresentationHost: TvPresentationHost? = null
    private var mediaProjection: MediaProjection? = null
    private var mirrorVirtualDisplay: VirtualDisplay? = null
    private var toneEnabled: Boolean = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var thermalJob: Job? = null
    private var restartJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundSafe("GlassTV ready", isProjection = false)
        return START_NOT_STICKY
    }

    private fun startForegroundSafe(text: String, isProjection: Boolean) {
        val notification = buildNotification(text)
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (isProjection) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                }
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } catch (_: Exception) {
            // Avoid crashing if OS denies foreground promotion transiently
        }
    }

    fun startTestStream(
        castClient: CastV2Client,
        targetIp: String,
        bindMode: BindMode,
        profile: VideoProfile = VideoProfile.FHD_30,
        onLog: (String) -> Unit,
    ) {
        restartJob?.cancel()
        restartJob = null
        stopStreamInternal(onLog)
        acquireLocks()
        startForegroundSafe("Streaming ${profile.label} to $targetIp", isProjection = false)

        val session = CastStreamingSession(
            castClient = castClient,
            targetIp = targetIp,
            bindMode = bindMode,
            videoProfile = profile,
            onStatsUpdate = { st -> _stats.value = st },
            onKeyFrameRequested = { videoEncoder?.requestKeyFrame() },
            onBitrateAdjustment = { bps -> videoEncoder?.setBitrate(bps) },
            onLog = onLog,
        )
        castSession = session

        serviceScope.launch {
            val ok = session.start()
            if (!ok) {
                onLog("Stream failed to start")
                stopStream(onLog)
                return@launch
            }

            try {
                val originMs = session.streamOriginMs

                val encoder = VideoEncoder(
                    width = profile.width,
                    height = profile.height,
                    fps = profile.fps,
                    initialBitrateBps = profile.bitrateBps,
                    onEncodedFrame = { data, isKey, ptsUs ->
                        session.sendEncodedFrame(data, isKey, ptsUs)
                    },
                    onLateFrameDropped = {
                        session.recordDroppedFrame()
                    },
                    onLog = onLog,
                )
                val surface = encoder.start()
                videoEncoder = encoder

                val host = TvPresentationHost(
                    context = this@CastStreamingService,
                    width = profile.width,
                    height = profile.height,
                    fps = profile.fps,
                    streamOriginMs = originMs,
                    stateHolder = stateHolder,
                )
                host.start(surface)
                tvPresentationHost = host

                val audio = AudioToneEncoder(
                    streamOriginMs = originMs,
                    onEncodedAudio = { data, rtpTs48k ->
                        session.sendEncodedAudioFrame(data, rtpTs48k)
                    },
                    onLog = onLog,
                ).apply {
                    this.toneEnabled = this@CastStreamingService.toneEnabled
                    start()
                }
                audioEncoder = audio

                onLog("Phase 3 TV UI started (${profile.label}, audio tone=${if (toneEnabled) "ON" else "OFF"})")

                startThermalMonitor(session)
            } catch (e: Exception) {
                onLog("Encoder/Display start error: ${e.message}")
                stopStream(onLog)
            }
        }
    }

    fun startScreenMirroring(
        castClient: CastV2Client,
        targetIp: String,
        bindMode: BindMode,
        profile: VideoProfile,
        resultCode: Int,
        permissionData: Intent,
        onLog: (String) -> Unit,
    ) {
        restartJob?.cancel()
        restartJob = null
        stopStreamInternal(onLog)
        acquireLocks()
        startForegroundSafe("Mirroring phone (${profile.label})", isProjection = true)

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = try {
            mpm.getMediaProjection(resultCode, permissionData)
        } catch (e: Exception) {
            onLog("Mirroring error: ${e.message}")
            stopStream(onLog)
            return
        }
        if (projection == null) {
            onLog("Mirroring cancelled: permission denied")
            stopStream(onLog)
            return
        }
        mediaProjection = projection

        val session = CastStreamingSession(
            castClient = castClient,
            targetIp = targetIp,
            bindMode = bindMode,
            videoProfile = profile,
            onStatsUpdate = { st -> _stats.value = st },
            onKeyFrameRequested = { videoEncoder?.requestKeyFrame() },
            onBitrateAdjustment = { bps -> videoEncoder?.setBitrate(bps) },
            onLog = onLog,
        )
        castSession = session

        serviceScope.launch {
            val ok = session.start()
            if (!ok) {
                onLog("Mirroring failed to connect receiver")
                stopStream(onLog)
                return@launch
            }
            try {
                val encoder = VideoEncoder(
                    width = profile.width,
                    height = profile.height,
                    fps = profile.fps,
                    initialBitrateBps = profile.bitrateBps,
                    onEncodedFrame = { data, isKey, ptsUs ->
                        session.sendEncodedFrame(data, isKey, ptsUs)
                    },
                    onLateFrameDropped = { session.recordDroppedFrame() },
                    onLog = onLog,
                )
                val surface = encoder.start()
                videoEncoder = encoder

                val dpi = if (profile.width >= 1920) 320 else 213
                mirrorVirtualDisplay = projection.createVirtualDisplay(
                    "GlassTV-Mirror",
                    profile.width,
                    profile.height,
                    dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    surface,
                    null,
                    null,
                )
                onLog("Screen mirroring started (${profile.label})")
                startThermalMonitor(session)
            } catch (e: Exception) {
                onLog("Mirroring encoder error: ${e.message}")
                stopStream(onLog)
            }
        }
    }

    fun setToneEnabled(enabled: Boolean, onLog: (String) -> Unit) {
        toneEnabled = enabled
        audioEncoder?.toneEnabled = enabled
        onLog("Test tone ${if (enabled) "enabled" else "muted"}")
    }

    fun switchProfileAndRestart(
        castClient: CastV2Client,
        targetIp: String,
        bindMode: BindMode,
        newProfile: VideoProfile,
        onLog: (String) -> Unit,
    ) {
        onLog("Switching picture mode to ${newProfile.label} and restarting stream...")
        restartJob?.cancel()
        stopStreamInternal(onLog)
        restartJob = serviceScope.launch {
            _stats.value = StreamStats(active = false, status = "Restarting as ${newProfile.displayName}...", profile = newProfile)
            delay(600L) // give Chromecast receiver time to finish STOP
            startTestStream(castClient, targetIp, bindMode, newProfile, onLog)
        }
    }

    fun requestKeyFrame(onLog: (String) -> Unit) {
        videoEncoder?.requestKeyFrame()
        onLog("Requested manual IDR keyframe")
    }

    fun stopStream(onLog: (String) -> Unit) {
        restartJob?.cancel()
        restartJob = null
        stopStreamInternal(onLog)
    }

    private fun stopStreamInternal(onLog: (String) -> Unit) {
        thermalJob?.cancel()
        thermalJob = null

        audioEncoder?.stop()
        audioEncoder = null

        tvPresentationHost?.stop()
        tvPresentationHost = null

        try {
            mirrorVirtualDisplay?.release()
        } catch (_: Exception) {
        }
        mirrorVirtualDisplay = null

        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null

        videoEncoder?.stop()
        videoEncoder = null

        castSession?.stop()
        castSession = null

        releaseLocks()
        _stats.value = StreamStats(active = false, status = "Idle")
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        onLog("Stream stopped")
    }

    private fun startThermalMonitor(session: CastStreamingSession) {
        thermalJob?.cancel()
        thermalJob = serviceScope.launch {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            while (isActive) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
                    val status = pm.currentThermalStatus
                    val label = when (status) {
                        PowerManager.THERMAL_STATUS_NONE -> "None"
                        PowerManager.THERMAL_STATUS_LIGHT -> "Light"
                        PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
                        PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
                        PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
                        PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
                        PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
                        else -> "Unknown ($status)"
                    }
                    _thermalLabel.value = label
                    session.setThermalCap(status >= PowerManager.THERMAL_STATUS_SEVERE)
                } else {
                    _thermalLabel.value = "N/A"
                }
                delay(5000L)
            }
        }
    }

    private fun acquireLocks() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (wakeLock == null && pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GlassTV::StreamWakeLock").apply {
                setReferenceCounted(false)
                acquire(60 * 60 * 1000L) // max 1h safety timeout
            }
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wifiLock == null && wm != null) {
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "GlassTV::StreamWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
        wifiLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "GlassTV Streaming",
                NotificationManager.IMPORTANCE_LOW,
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("GlassTV")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopStream { }
        serviceScope.cancel()
    }

    companion object {
        private const val CHANNEL_ID = "glasstv_streaming"
        private const val NOTIFICATION_ID = 1001
    }
}
