package com.glasstv.app

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.projection.MediaProjectionManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import com.glasstv.app.cast.BindMode
import com.glasstv.app.cast.CastV2Client
import com.glasstv.app.cast.VideoProfile
import com.glasstv.app.data.LockWidgetType
import com.glasstv.app.data.MovieCatalogRepository
import com.glasstv.app.data.TvState
import com.glasstv.app.data.TvStateHolder
import com.glasstv.app.data.WatchHistoryStore
import com.glasstv.app.remote.RemoteScreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PREFS_NAME = "glasstv_phase0"
private const val KEY_LAST_IP = "last_chromecast_ip"
private const val KEY_VIDEO_PROFILE = "video_profile"
private const val KEY_LOCK_WIDGETS = "lock_widgets"
private const val KEY_TMDB_KEY = "tmdb_api_key"
private const val KEY_CATALOG_URL = "catalog_url"
private const val DEFAULT_IP = ""

class MainActivity : ComponentActivity() {

    private val logs = mutableStateListOf<String>()
    private val fallbackStateHolder = TvStateHolder()
    private lateinit var castClient: CastV2Client

    private var streamingService by mutableStateOf<CastStreamingService?>(null)
    private var serviceBound = false
    private var pendingMirrorParams: Triple<String, BindMode, VideoProfile>? = null

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val params = pendingMirrorParams
        pendingMirrorParams = null
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null && params != null) {
            ContextCompat.startForegroundService(this, Intent(this, CastStreamingService::class.java))
            streamingService?.startScreenMirroring(
                castClient = castClient,
                targetIp = params.first,
                bindMode = params.second,
                profile = params.third,
                resultCode = result.resultCode,
                permissionData = data,
                onLog = ::addLog,
            )
        } else {
            addLog("Screen mirroring cancelled")
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val local = binder as? CastStreamingService.LocalBinder ?: return
            val svc = local.getService()
            streamingService = svc
            serviceBound = true
            syncBatteryAndWidgets(svc.stateHolder)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            streamingService = null
            serviceBound = false
        }
    }

    private fun syncBatteryAndWidgets(holder: TvStateHolder) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedWidgets = prefs.getString(KEY_LOCK_WIDGETS, null)
        if (savedWidgets != null) {
            val parsed = savedWidgets
                .split(",")
                .filter { it.isNotBlank() }
                .mapNotNull { name -> LockWidgetType.entries.firstOrNull { it.name == name } }
            holder.setWidgets(parsed)
        }
        val bm = getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 85
        if (pct in 0..100) holder.syncBattery(pct)

        val catalog = MovieCatalogRepository(this).loadFromAssets()
        val history = WatchHistoryStore(this).getAll(catalog.map { it.id })
        holder.setMovies(catalog, history)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initialIp = prefs.getString(KEY_LAST_IP, DEFAULT_IP) ?: DEFAULT_IP
        val initialProfileName = prefs.getString(KEY_VIDEO_PROFILE, VideoProfile.FHD_30.name)
        val initialProfile = VideoProfile.entries.firstOrNull { it.name == initialProfileName } ?: VideoProfile.FHD_30
        val initialTmdbKey = prefs.getString(KEY_TMDB_KEY, "") ?: ""
        val initialCatalogUrl = prefs.getString(KEY_CATALOG_URL, "") ?: ""

        castClient = CastV2Client(
            onLog = { line -> addLog(line) },
            onConnectionSucceeded = { ip ->
                prefs.edit().putString(KEY_LAST_IP, ip).apply()
            },
        )

        val serviceIntent = Intent(this, CastStreamingService::class.java)
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE)

        addLog("GlassTV Phase 3 ready (IP: $initialIp, mode: ${initialProfile.label})")

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF7DD3FC),
                    background = Color(0xFF0B0F17),
                    surface = Color(0xFF141B29),
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val activeHolder = streamingService?.stateHolder ?: fallbackStateHolder
                    RemoteScreen(
                        context = this,
                        initialIp = initialIp,
                        initialProfile = initialProfile,
                        initialTmdbKey = initialTmdbKey,
                        initialCatalogUrl = initialCatalogUrl,
                        onSaveProfile = { profile ->
                            prefs.edit().putString(KEY_VIDEO_PROFILE, profile.name).apply()
                        },
                        onSaveTmdbKey = { key ->
                            prefs.edit().putString(KEY_TMDB_KEY, key).apply()
                        },
                        onSaveCatalogUrl = { url ->
                            prefs.edit().putString(KEY_CATALOG_URL, url).apply()
                        },
                        onRequestMirroring = { ip, bindMode, profile ->
                            pendingMirrorParams = Triple(ip, bindMode, profile)
                            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
                        },
                        client = castClient,
                        streamingService = streamingService,
                        stateHolder = activeHolder,
                        onSaveWidgets = { widgets ->
                            prefs.edit().putString(KEY_LOCK_WIDGETS, widgets.joinToString(",") { it.name }).apply()
                        },
                        onStartForegroundService = {
                            ContextCompat.startForegroundService(this, Intent(this, CastStreamingService::class.java))
                        },
                        logs = logs,
                        onLog = ::addLog,
                        onClearLogs = { logs.clear() },
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
        castClient.disconnect(quiet = true)
    }

    private fun addLog(message: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        runOnUiThread {
            logs.add(0, "[$ts] $message")
            if (logs.size > 120) logs.removeAt(logs.lastIndex)
        }
    }
}
