package com.glasstv.app.cast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

enum class BindMode(val label: String) {
    AUTO("Auto (match subnet)"),
    DEFAULT_ROUTE("Default route"),
    HOTSPOT_IFACE("Bind hotspot iface"),
}

data class CastAppInfo(
    val appId: String,
    val displayName: String,
    val statusText: String,
    val sessionId: String,
    val transportId: String = "",
)

data class CastReceiverStatus(
    val volumeLevel: Double? = null,
    val muted: Boolean? = null,
    val isStandBy: Boolean? = null,
    val isActiveInput: Boolean? = null,
    val apps: List<CastAppInfo> = emptyList(),
    val rawJson: String = "",
)

data class CastConnectionState(
    val phase: String = "Disconnected",
    val isConnected: Boolean = false,
    val targetIp: String = "",
    val localAddress: String = "",
    val tlsProtocol: String = "",
    val connectLatencyMs: Long? = null,
    val lastHeartbeatMs: Long? = null,
    val receiverStatus: CastReceiverStatus? = null,
    val lastError: String? = null,
)

class CastV2Client(
    private val onLog: (String) -> Unit,
    private val onConnectionSucceeded: (String) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requestIdCounter = AtomicInteger(1)
    private val writeLock = Any()

    private val _state = MutableStateFlow(CastConnectionState())
    val state: StateFlow<CastConnectionState> = _state.asStateFlow()

    @Volatile
    private var activeSocket: SSLSocket? = null

    @Volatile
    private var activeOutput: OutputStream? = null

    @Volatile
    private var shouldStayConnected = false

    private var connectionJob: Job? = null
    private var heartbeatJob: Job? = null
    private var lastPingSentAt = 0L

    @Volatile
    private var messageListener: ((CastV2Message) -> Unit)? = null

    fun setMessageListener(listener: ((CastV2Message) -> Unit)?) {
        messageListener = listener
    }

    fun launchApp(appId: String) {
        val out = activeOutput ?: run {
            onLog("LAUNCH skipped: not connected")
            return
        }
        scope.launch {
            try {
                val reqId = requestIdCounter.getAndIncrement()
                sendJson(
                    out,
                    destinationId = RECEIVER_ID,
                    namespace = NS_RECEIVER,
                    json = JSONObject()
                        .put("type", "LAUNCH")
                        .put("appId", appId)
                        .put("requestId", reqId)
                        .toString(),
                )
                onLog("Sent LAUNCH appId=$appId (requestId=$reqId)")
            } catch (e: Exception) {
                onLog("LAUNCH failed: ${e.message}")
            }
        }
    }

    fun stopApp(sessionId: String) {
        val out = activeOutput ?: return
        scope.launch {
            try {
                val reqId = requestIdCounter.getAndIncrement()
                sendJson(
                    out,
                    destinationId = RECEIVER_ID,
                    namespace = NS_RECEIVER,
                    json = JSONObject()
                        .put("type", "STOP")
                        .put("sessionId", sessionId)
                        .put("requestId", reqId)
                        .toString(),
                )
                onLog("Sent STOP sessionId=$sessionId")
            } catch (e: Exception) {
                onLog("STOP failed: ${e.message}")
            }
        }
    }

    fun connectToTransport(transportId: String) {
        val out = activeOutput ?: return
        scope.launch {
            try {
                sendJson(
                    out,
                    destinationId = transportId,
                    namespace = NS_CONNECTION,
                    json = JSONObject().put("type", "CONNECT").toString(),
                )
                onLog("Sent CONNECT to transport $transportId")
            } catch (e: Exception) {
                onLog("CONNECT to transport failed: ${e.message}")
            }
        }
    }

    fun sendNamespaceMessage(destinationId: String, namespace: String, json: String) {
        val out = activeOutput ?: run {
            onLog("SEND [$namespace] skipped: not connected")
            return
        }
        scope.launch {
            try {
                sendJson(out, destinationId, namespace, json)
            } catch (e: Exception) {
                onLog("SEND [$namespace] failed: ${e.message}")
            }
        }
    }

    fun connect(ip: String, port: Int = CAST_PORT, bindMode: BindMode = BindMode.AUTO) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) {
            onLog("Connect: IP is empty")
            return
        }

        disconnect(quiet = true)
        shouldStayConnected = true

        connectionJob = scope.launch {
            var attempt = 0
            while (isActive && shouldStayConnected) {
                attempt++
                if (attempt > 1) {
                    val backoffMs = (attempt * 1500L).coerceAtMost(6000L)
                    _state.value = _state.value.copy(
                        phase = "Reconnecting in ${backoffMs / 1000}s (attempt $attempt)...",
                        isConnected = false,
                    )
                    onLog("Reconnect: waiting ${backoffMs}ms before attempt #$attempt")
                    delay(backoffMs)
                }

                try {
                    runSession(cleanIp, port, bindMode)
                    if (shouldStayConnected) {
                        onLog("Connection ended; will auto-reconnect")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = "${e.javaClass.simpleName}: ${e.message}"
                    onLog("ERROR: $msg")
                    _state.value = _state.value.copy(
                        phase = "Failed",
                        isConnected = false,
                        lastError = msg,
                    )
                    if (!shouldStayConnected) break
                } finally {
                    closeSocketQuietly()
                }
            }
        }
    }

    fun requestStatus() {
        val out = activeOutput
        if (out == null || !_state.value.isConnected) {
            onLog("GET_STATUS skipped: not connected")
            return
        }
        scope.launch {
            try {
                val reqId = requestIdCounter.getAndIncrement()
                sendJson(
                    out,
                    destinationId = RECEIVER_ID,
                    namespace = NS_RECEIVER,
                    json = JSONObject()
                        .put("type", "GET_STATUS")
                        .put("requestId", reqId)
                        .toString(),
                )
                onLog("Sent GET_STATUS (requestId=$reqId)")
            } catch (e: Exception) {
                onLog("GET_STATUS failed: ${e.message}")
            }
        }
    }

    fun setVolume(level: Float) {
        val out = activeOutput ?: return
        val clamped = level.coerceIn(0f, 1f).toDouble()
        scope.launch {
            try {
                val reqId = requestIdCounter.getAndIncrement()
                val volObj = JSONObject()
                    .put("level", clamped)
                    .put("muted", clamped <= 0.001)
                sendJson(
                    out,
                    destinationId = RECEIVER_ID,
                    namespace = NS_RECEIVER,
                    json = JSONObject()
                        .put("type", "SET_VOLUME")
                        .put("volume", volObj)
                        .put("requestId", reqId)
                        .toString(),
                )
                onLog("Sent SET_VOLUME level=${(clamped * 100).toInt()}%")
            } catch (e: Exception) {
                onLog("SET_VOLUME failed: ${e.message}")
            }
        }
    }

    fun disconnect(quiet: Boolean = false) {
        shouldStayConnected = false
        heartbeatJob?.cancel()
        heartbeatJob = null
        connectionJob?.cancel()
        connectionJob = null
        closeSocketQuietly()
        _state.value = CastConnectionState(phase = "Disconnected")
        if (!quiet) onLog("Disconnected by user")
    }

    private suspend fun runSession(ip: String, port: Int, bindMode: BindMode) {
        _state.value = CastConnectionState(
            phase = "Connecting to $ip:$port...",
            targetIp = ip,
        )

        val bindInfo = when (bindMode) {
            BindMode.DEFAULT_ROUTE -> null
            BindMode.HOTSPOT_IFACE -> CastDiscovery.findBestBindAddress(ip)
            BindMode.AUTO -> CastDiscovery.listIpv4Interfaces().firstOrNull { it.matchesSubnet24(ip) }
        }

        val bindLabel = bindInfo?.let { "${it.name} (${it.ip})" } ?: "default route"
        onLog("Connecting to $ip:$port via $bindLabel [mode=${bindMode.name}]")

        val startMs = System.currentTimeMillis()
        val rawSocket = Socket()
        rawSocket.tcpNoDelay = true
        if (bindInfo != null) {
            rawSocket.bind(InetSocketAddress(bindInfo.address, 0))
        }
        rawSocket.connect(InetSocketAddress(ip, port), 5000)

        val sslContext = createTrustAllSslContext()
        val sslSocket = sslContext.socketFactory.createSocket(rawSocket, ip, port, true) as SSLSocket
        sslSocket.soTimeout = 15000
        sslSocket.startHandshake()

        val latencyMs = System.currentTimeMillis() - startMs
        val localAddr = sslSocket.localAddress?.hostAddress ?: "unknown"
        val tlsProto = sslSocket.session?.protocol ?: "unknown"

        activeSocket = sslSocket
        val output = sslSocket.outputStream
        val input = sslSocket.inputStream
        activeOutput = output

        onLog("TLS connected in ${latencyMs}ms (local=$localAddr, protocol=$tlsProto)")
        onConnectionSucceeded(ip)

        _state.value = _state.value.copy(
            phase = "Connected",
            isConnected = true,
            localAddress = localAddr,
            tlsProtocol = tlsProto,
            connectLatencyMs = latencyMs,
            lastError = null,
        )

        sendJson(
            output,
            destinationId = RECEIVER_ID,
            namespace = NS_CONNECTION,
            json = JSONObject().put("type", "CONNECT").toString(),
        )
        onLog("Sent CONNECT to $RECEIVER_ID")

        val reqId = requestIdCounter.getAndIncrement()
        sendJson(
            output,
            destinationId = RECEIVER_ID,
            namespace = NS_RECEIVER,
            json = JSONObject()
                .put("type", "GET_STATUS")
                .put("requestId", reqId)
                .toString(),
        )
        onLog("Sent GET_STATUS (requestId=$reqId)")

        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && activeSocket == sslSocket) {
                delay(5000L)
                try {
                    lastPingSentAt = System.currentTimeMillis()
                    sendJson(
                        output,
                        destinationId = RECEIVER_ID,
                        namespace = NS_HEARTBEAT,
                        json = JSONObject().put("type", "PING").toString(),
                    )
                } catch (_: Exception) {
                    break
                }
            }
        }

        readLoop(input, output)
    }

    private fun readLoop(input: InputStream, output: OutputStream) {
        while (shouldStayConnected) {
            val msg = CastV2Message.readFramedFrom(input)
            val body = msg.payloadUtf8 ?: "(binary ${msg.payloadBinary?.size ?: 0}B)"
            when (msg.namespace) {
                NS_HEARTBEAT -> {
                    val type = runCatching { JSONObject(body).optString("type") }.getOrDefault("")
                    if (type == "PING") {
                        sendJson(
                            output,
                            destinationId = msg.sourceId,
                            namespace = NS_HEARTBEAT,
                            json = JSONObject().put("type", "PONG").toString(),
                        )
                    } else if (type == "PONG" && lastPingSentAt > 0L) {
                        val rtt = System.currentTimeMillis() - lastPingSentAt
                        _state.value = _state.value.copy(lastHeartbeatMs = rtt)
                    }
                }

                NS_RECEIVER -> {
                    val status = parseReceiverStatus(body)
                    if (status != null) {
                        _state.value = _state.value.copy(receiverStatus = status)
                        val appsSummary = if (status.apps.isEmpty()) {
                            "none"
                        } else {
                            status.apps.joinToString { "${it.displayName} (${it.appId})" }
                        }
                        val volPct = status.volumeLevel?.let { "${(it * 100).toInt()}%" } ?: "?"
                        onLog("RECEIVER_STATUS: vol=$volPct muted=${status.muted} standby=${status.isStandBy} apps=[$appsSummary]")
                    } else {
                        onLog("RX [$NS_RECEIVER]: $body")
                    }
                }

                else -> {
                    onLog("RX [${msg.namespace}]: $body")
                }
            }
            messageListener?.invoke(msg)
        }
    }

    private fun parseReceiverStatus(rawJson: String): CastReceiverStatus? {
        return try {
            val root = JSONObject(rawJson)
            if (root.optString("type") != "RECEIVER_STATUS") return null
            val statusObj = root.optJSONObject("status") ?: return null
            val volObj = statusObj.optJSONObject("volume")
            val appsArray = statusObj.optJSONArray("applications")
            val apps = mutableListOf<CastAppInfo>()
            if (appsArray != null) {
                for (i in 0 until appsArray.length()) {
                    val app = appsArray.optJSONObject(i) ?: continue
                    apps.add(
                        CastAppInfo(
                            appId = app.optString("appId", ""),
                            displayName = app.optString("displayName", "Unknown"),
                            statusText = app.optString("statusText", ""),
                            sessionId = app.optString("sessionId", ""),
                            transportId = app.optString("transportId", ""),
                        )
                    )
                }
            }
            CastReceiverStatus(
                volumeLevel = if (volObj != null && volObj.has("level")) volObj.optDouble("level") else null,
                muted = if (volObj != null && volObj.has("muted")) volObj.optBoolean("muted") else null,
                isStandBy = if (statusObj.has("isStandBy")) statusObj.optBoolean("isStandBy") else null,
                isActiveInput = if (statusObj.has("isActiveInput")) statusObj.optBoolean("isActiveInput") else null,
                apps = apps,
                rawJson = root.toString(2),
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun sendJson(output: OutputStream, destinationId: String, namespace: String, json: String) {
        val msg = CastV2Message(
            sourceId = SENDER_ID,
            destinationId = destinationId,
            namespace = namespace,
            payloadUtf8 = json,
        )
        synchronized(writeLock) {
            msg.writeFramedTo(output)
        }
    }

    private fun closeSocketQuietly() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        activeOutput = null
        val sock = activeSocket
        activeSocket = null
        try {
            sock?.close()
        } catch (_: Exception) {
        }
    }

    private fun createTrustAllSslContext(): SSLContext {
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
        )
        return SSLContext.getInstance("TLS").apply {
            init(null, trustAll, SecureRandom())
        }
    }

    companion object {
        const val SENDER_ID = "sender-0"
        const val RECEIVER_ID = "receiver-0"
        const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
        const val NS_WEBRTC = "urn:x-cast:com.google.cast.webrtc"
        const val CAST_STREAMING_APP_ID = "0F5096E8"
    }
}
