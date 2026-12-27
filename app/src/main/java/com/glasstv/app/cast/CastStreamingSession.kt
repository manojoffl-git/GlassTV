package com.glasstv.app.cast

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.security.SecureRandom

enum class VideoProfile(
    val displayName: String,
    val shortLabel: String,
    val label: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateBps: Int,
    val minBitrateBps: Int,
    val thermalCapBps: Int,
) {
    FHD_30(
        displayName = "Sharp",
        shortLabel = "1080p30",
        label = "Sharp (1080p30)",
        width = 1920,
        height = 1080,
        fps = 30,
        bitrateBps = 8_000_000,
        minBitrateBps = 2_500_000,
        thermalCapBps = 4_000_000,
    ),
    HD_60(
        displayName = "Smooth",
        shortLabel = "720p60",
        label = "Smooth (720p60)",
        width = 1280,
        height = 720,
        fps = 60,
        bitrateBps = 6_000_000,
        minBitrateBps = 2_000_000,
        thermalCapBps = 3_500_000,
    ),
}

data class StreamStats(
    val active: Boolean = false,
    val status: String = "Idle",
    val profile: VideoProfile = VideoProfile.FHD_30,
    val udpPort: Int = 0,
    val fps: Float = 0f,
    val bitrateMbps: Float = 0f,
    val targetBitrateMbps: Float = 8f,
    val framesSent: Long = 0,
    val framesDropped: Long = 0,
    val packetsSent: Long = 0,
    val packetsResent: Long = 0,
    val keyFramesSent: Long = 0,
    val audioFramesSent: Long = 0,
    val audioAccepted: Boolean = false,
    val rttMs: Long = 0,
    val lastAckFrameId: Int = -1,
    val startedAtMs: Long = 0L,
)

/**
 * Manages the Cast Streaming session:
 *  1. Launches receiver app 0F5096E8 (Cast Streaming) over CASTV2.
 *  2. Connects to its transportId.
 *  3. Sends OFFER on urn:x-cast:com.google.cast.webrtc for 1920x1080@30fps H.264.
 *  4. Receives ANSWER containing the receiver UDP port and SSRC.
 *  5. Sends encrypted Cast RTP packets over UDP and listens for RTCP Feedback (CSTF ACK/NACK, PLI).
 */
class CastStreamingSession(
    private val castClient: CastV2Client,
    private val targetIp: String,
    private val bindMode: BindMode,
    private val videoProfile: VideoProfile = VideoProfile.FHD_30,
    private val onStatsUpdate: (StreamStats) -> Unit,
    private val onKeyFrameRequested: () -> Unit,
    private val onBitrateAdjustment: (Int) -> Unit,
    private val onLog: (String) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val random = SecureRandom()

    private val senderSsrc = 11
    private val payloadType = 96
    private val aesKey = ByteArray(16).also { random.nextBytes(it) }
    private val aesIvMask = ByteArray(16).also { random.nextBytes(it) }
    private val packetizer = CastRtpPacketizer(
        ssrc = senderSsrc,
        payloadType = payloadType,
        aesKey = aesKey,
        aesIvMask = aesIvMask,
        maxCachedFrames = (videoProfile.fps * 3) / 2,
    )

    // Audio (Opus 48 kHz stereo) stream state
    private val audioSsrc = 1
    private val audioPayloadType = 127
    private val audioAesKey = ByteArray(16).also { random.nextBytes(it) }
    private val audioAesIvMask = ByteArray(16).also { random.nextBytes(it) }
    private val audioPacketizer = CastRtpPacketizer(
        ssrc = audioSsrc,
        payloadType = audioPayloadType,
        aesKey = audioAesKey,
        aesIvMask = audioAesIvMask,
        maxCachedFrames = 75, // 1.5s of 20ms Opus frames
    )
    @Volatile
    private var audioAccepted = false
    @Volatile
    private var audioReceiverSsrc = 0
    @Volatile
    private var currentAudioFrameId = 0
    @Volatile
    private var audioFramesSent = 0L
    @Volatile
    private var audioPacketsSent = 0L
    @Volatile
    private var audioOctetsSent = 0L
    @Volatile
    private var lastAudioRtpTimestamp48k = 0L
    @Volatile
    var streamOriginMs = 0L
        private set

    @Volatile
    private var udpSocket: DatagramSocket? = null
    @Volatile
    private var receiverAddress: InetAddress? = null
    @Volatile
    private var receiverUdpPort: Int = 0
    @Volatile
    private var receiverSsrc: Int = 0
    @Volatile
    private var sessionId: String = ""
    @Volatile
    private var transportId: String = ""
    @Volatile
    private var running = false

    private var rtcpJob: Job? = null
    private var srJob: Job? = null
    private var transportDeferred: CompletableDeferred<Pair<String, String>>? = null
    private var answerDeferred: CompletableDeferred<JSONObject>? = null

    @Volatile
    private var loggedFirstRtcp = false
    @Volatile
    private var loggedFirstCstf = false
    @Volatile
    private var lastRtpTimestamp90k = 0L
    @Volatile
    private var totalOctetsSent = 0L

    @Volatile
    private var currentFrameId = 0
    private var framesSent = 0L
    private var framesDropped = 0L
    private var packetsSent = 0L
    private var packetsResent = 0L
    private var keyFramesSent = 0L
    private var lastAckFrameId = -1
    private var rttMs = 0L
    private var targetBitrateBps = videoProfile.bitrateBps
    private var startedAtMs = 0L

    // Rolling bitrate/fps window
    private var windowStartMs = 0L
    private var windowFrames = 0L
    private var windowBytes = 0L
    private var currentFps = 0f
    private var currentBitrateMbps = 0f
    private var lastNackTimeMs = 0L
    private var lastGoodTimeMs = 0L

    suspend fun start(): Boolean {
        if (running) return true
        val tDef = CompletableDeferred<Pair<String, String>>()
        val aDef = CompletableDeferred<JSONObject>()
        transportDeferred = tDef
        answerDeferred = aDef

        castClient.setMessageListener(::handleCastMessage)

        onStatsUpdate(StreamStats(active = false, status = "Launching receiver 0F5096E8..."))
        castClient.launchApp(CastV2Client.CAST_STREAMING_APP_ID)

        val (sid, tid) = try {
            withTimeout(12_000L) { tDef.await() }
        } catch (e: Exception) {
            onLog("CastStream: timed out waiting for receiver app 0F5096E8")
            stop()
            return false
        }
        sessionId = sid
        transportId = tid
        onLog("CastStream: receiver ready (sessionId=$sid, transportId=$tid)")

        castClient.connectToTransport(tid)
        sendOffer(tid)

        val answerJson = try {
            withTimeout(10_000L) { aDef.await() }
        } catch (e: Exception) {
            onLog("CastStream: timed out waiting for ANSWER")
            stop()
            return false
        }

        val answerObj = answerJson.optJSONObject("answer")
        if (answerObj == null || answerJson.optString("result") != "ok") {
            onLog("CastStream: OFFER rejected: $answerJson")
            stop()
            return false
        }

        receiverUdpPort = answerObj.optInt("udpPort", 0)
        val ssrcs = answerObj.optJSONArray("ssrcs")
        val sendIndexes = answerObj.optJSONArray("sendIndexes")
        receiverSsrc = 0
        audioReceiverSsrc = 0
        audioAccepted = false
        if (sendIndexes != null && ssrcs != null) {
            for (i in 0 until sendIndexes.length()) {
                val idx = sendIndexes.optInt(i, -1)
                val rSsrc = if (i < ssrcs.length()) ssrcs.optInt(i, 0) else 0
                if (idx == VIDEO_STREAM_INDEX) receiverSsrc = rSsrc
                if (idx == AUDIO_STREAM_INDEX) {
                    audioAccepted = true
                    audioReceiverSsrc = rSsrc
                }
            }
        } else if (ssrcs != null && ssrcs.length() > 0) {
            receiverSsrc = ssrcs.optInt(0, 0)
        }

        if (receiverUdpPort <= 0) {
            onLog("CastStream: invalid udpPort in ANSWER: $answerJson")
            stop()
            return false
        }

        onLog("CastStream: ANSWER ok (udpPort=$receiverUdpPort, videoSsrc=$receiverSsrc, audioAccepted=$audioAccepted)")

        // Open UDP socket bound to matching subnet interface when applicable
        val bindInfo = when (bindMode) {
            BindMode.DEFAULT_ROUTE -> null
            BindMode.HOTSPOT_IFACE -> CastDiscovery.findBestBindAddress(targetIp)
            BindMode.AUTO -> CastDiscovery.listIpv4Interfaces().firstOrNull { it.matchesSubnet24(targetIp) }
        }

        val socket = if (bindInfo != null) {
            DatagramSocket(InetSocketAddress(bindInfo.address, 0)).also {
                onLog("CastStream: UDP bound to ${bindInfo.name} (${bindInfo.ip}:${it.localPort})")
            }
        } else {
            DatagramSocket().also {
                onLog("CastStream: UDP on default route port ${it.localPort}")
            }
        }
        socket.sendBufferSize = 1024 * 1024
        socket.receiveBufferSize = 512 * 1024
        socket.soTimeout = 1000

        udpSocket = socket
        receiverAddress = InetAddress.getByName(targetIp)
        running = true
        streamOriginMs = android.os.SystemClock.elapsedRealtime()
        startedAtMs = System.currentTimeMillis()
        windowStartMs = startedAtMs
        lastGoodTimeMs = startedAtMs

        startRtcpListener(socket)
        startSenderReportLoop(socket)
        emitStats("Streaming ${videoProfile.label}")
        return true
    }

    fun sendEncodedFrame(data: ByteArray, isKeyFrame: Boolean, presentationTimeUs: Long) {
        if (!running) return
        val socket = udpSocket ?: return
        val addr = receiverAddress ?: return
        val port = receiverUdpPort
        if (port <= 0) return

        val frameId = currentFrameId++
        val elapsedMs = (android.os.SystemClock.elapsedRealtime() - streamOriginMs).coerceAtLeast(0L)
        val rtpTimestamp = elapsedMs * 90L
        lastRtpTimestamp90k = rtpTimestamp

        val packets = packetizer.packetizeFrame(frameId, isKeyFrame, rtpTimestamp, data)
        var sentBytes = 0L
        val paceEvery = if (packets.size > 16) 6 else 10
        val paceDelayNs = if (isKeyFrame) 250_000L else 150_000L
        for (i in packets.indices) {
            val pkt = packets[i]
            try {
                socket.send(DatagramPacket(pkt, pkt.size, addr, port))
                packetsSent++
                sentBytes += pkt.size
                totalOctetsSent += pkt.size
            } catch (_: Exception) {
                framesDropped++
                return
            }
            // Light micro-pacing avoids overflowing hotspot/Chromecast UDP buffers on large 1080p frames
            if (packets.size > 10 && (i + 1) % paceEvery == 0 && i + 1 < packets.size) {
                java.util.concurrent.locks.LockSupport.parkNanos(paceDelayNs)
            }
        }

        framesSent++
        if (isKeyFrame) keyFramesSent++

        val now = System.currentTimeMillis()
        windowFrames++
        windowBytes += sentBytes
        val elapsed = now - windowStartMs
        if (elapsed >= 1000L) {
            currentFps = (windowFrames * 1000f) / elapsed
            currentBitrateMbps = (windowBytes * 8f) / (elapsed * 1000f)
            windowStartMs = now
            windowFrames = 0
            windowBytes = 0

            // Gentle adaptive bitrate recovery when no NACKs for 4s
            if (now - lastNackTimeMs > 4000L && now - lastGoodTimeMs > 4000L && targetBitrateBps < videoProfile.bitrateBps) {
                targetBitrateBps = (targetBitrateBps + 500_000).coerceAtMost(videoProfile.bitrateBps)
                onBitrateAdjustment(targetBitrateBps)
                lastGoodTimeMs = now
            }

            emitStats("Streaming ${videoProfile.label}")
        }
    }

    fun sendEncodedAudioFrame(data: ByteArray, rtpTimestamp48k: Long) {
        if (!running || !audioAccepted) return
        val socket = udpSocket ?: return
        val addr = receiverAddress ?: return
        val port = receiverUdpPort
        if (port <= 0) return

        val frameId = currentAudioFrameId++
        lastAudioRtpTimestamp48k = rtpTimestamp48k
        val packets = audioPacketizer.packetizeFrame(
            frameId = frameId,
            isKeyFrame = true, // every Opus frame is independent
            rtpTimestamp90kHz = rtpTimestamp48k,
            accessUnit = data,
        )
        for (pkt in packets) {
            try {
                socket.send(DatagramPacket(pkt, pkt.size, addr, port))
                audioPacketsSent++
                audioOctetsSent += pkt.size
            } catch (_: Exception) {
                return
            }
        }
        audioFramesSent++
    }

    fun recordDroppedFrame() {
        framesDropped++
    }

    fun setThermalCap(isHot: Boolean) {
        val cap = if (isHot) videoProfile.thermalCapBps else videoProfile.bitrateBps
        if (targetBitrateBps > cap) {
            targetBitrateBps = cap
            onBitrateAdjustment(targetBitrateBps)
            onLog("CastStream: thermal cap applied -> ${cap / 1_000_000f} Mbps (keeping ${videoProfile.shortLabel})")
        }
    }

    fun stop() {
        running = false
        rtcpJob?.cancel()
        rtcpJob = null
        srJob?.cancel()
        srJob = null
        castClient.setMessageListener(null)
        packetizer.clearCache()
        audioPacketizer.clearCache()
        audioAccepted = false

        try {
            udpSocket?.close()
        } catch (_: Exception) {
        }
        udpSocket = null

        val sid = sessionId
        sessionId = ""
        transportId = ""
        if (sid.isNotEmpty()) {
            castClient.stopApp(sid)
        }
        emitStats("Stopped")
    }

    private fun handleCastMessage(msg: CastV2Message) {
        val body = msg.payloadUtf8 ?: return
        when (msg.namespace) {
            CastV2Client.NS_RECEIVER -> {
                val root = runCatching { JSONObject(body) }.getOrNull() ?: return
                if (root.optString("type") == "RECEIVER_STATUS") {
                    val apps = root.optJSONObject("status")?.optJSONArray("applications") ?: return
                    for (i in 0 until apps.length()) {
                        val app = apps.optJSONObject(i) ?: continue
                        if (app.optString("appId") == CastV2Client.CAST_STREAMING_APP_ID) {
                            val sid = app.optString("sessionId", "")
                            val tid = app.optString("transportId", "")
                            if (sid.isNotEmpty() && tid.isNotEmpty()) {
                                transportDeferred?.complete(sid to tid)
                            }
                        }
                    }
                }
            }

            CastV2Client.NS_WEBRTC -> {
                val root = runCatching { JSONObject(body) }.getOrNull() ?: return
                val type = root.optString("type")
                onLog("RX WEBRTC [$type]: $body")
                if (type == "ANSWER") {
                    answerDeferred?.complete(root)
                }
            }
        }
    }

    private fun sendOffer(destTransportId: String) {
        val videoStream = JSONObject()
            .put("index", VIDEO_STREAM_INDEX)
            .put("type", "video_source")
            .put("codecName", "h264")
            .put("rtpProfile", "cast")
            .put("rtpPayloadType", payloadType)
            .put("ssrc", senderSsrc)
            .put("maxFrameRate", "${videoProfile.fps * 1000}/1000")
            .put("timeBase", "1/90000")
            .put("maxBitRate", videoProfile.bitrateBps)
            .put("targetDelay", 400)
            .put("profile", "main")
            .put("level", "4.1")
            .put("useTdls", false)
            .put("receiverRtcpEventLog", false)
            .put("aesKey", aesKey.toHexString())
            .put("aesIvMask", aesIvMask.toHexString())
            .put(
                "resolutions",
                JSONArray().put(
                    JSONObject()
                        .put("width", videoProfile.width)
                        .put("height", videoProfile.height)
                )
            )

        val audioStream = JSONObject()
            .put("index", AUDIO_STREAM_INDEX)
            .put("type", "audio_source")
            .put("codecName", "opus")
            .put("rtpProfile", "cast")
            .put("rtpPayloadType", audioPayloadType)
            .put("ssrc", audioSsrc)
            .put("bitRate", 128000)
            .put("sampleRate", 48000)
            .put("channels", 2)
            .put("timeBase", "1/48000")
            .put("targetDelay", 400)
            .put("receiverRtcpEventLog", false)
            .put("aesKey", audioAesKey.toHexString())
            .put("aesIvMask", audioAesIvMask.toHexString())

        val offer = JSONObject()
            .put("castMode", "mirroring")
            .put("receiverGetStatus", true)
            .put("supportedStreams", JSONArray().put(videoStream).put(audioStream))

        val payload = JSONObject()
            .put("type", "OFFER")
            .put("seqNum", 1)
            .put("offer", offer)
            .toString()

        onLog("CastStream: sending OFFER (H.264 ${videoProfile.label}, ${videoProfile.bitrateBps / 1_000_000f} Mbps + Opus 48kHz)")
        castClient.sendNamespaceMessage(destTransportId, CastV2Client.NS_WEBRTC, payload)
    }

    private fun startSenderReportLoop(socket: DatagramSocket) {
        srJob?.cancel()
        srJob = scope.launch {
            while (isActive && running) {
                kotlinx.coroutines.delay(500L)
                val addr = receiverAddress ?: continue
                val port = receiverUdpPort
                if (port <= 0) continue
                try {
                    val nowMs = System.currentTimeMillis()
                    val elapsedMs = (android.os.SystemClock.elapsedRealtime() - streamOriginMs).coerceAtLeast(0L)
                    // Shared NTP timestamp maps BOTH 90kHz video and 48kHz audio to the exact same instant
                    val videoSr = buildSenderReport(senderSsrc, nowMs, elapsedMs * 90L, packetsSent, totalOctetsSent)
                    socket.send(DatagramPacket(videoSr, videoSr.size, addr, port))
                    if (audioAccepted) {
                        val audioSr = buildSenderReport(audioSsrc, nowMs, elapsedMs * 48L, audioPacketsSent, audioOctetsSent)
                        socket.send(DatagramPacket(audioSr, audioSr.size, addr, port))
                    }
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }
    }

    private fun buildSenderReport(ssrc: Int, nowMs: Long, rtpTimestamp: Long, pktCount: Long, octetCount: Long): ByteArray {
        val ntpSeconds = (nowMs / 1000L) + 2208988800L // Unix epoch to NTP epoch (1900)
        val ntpFrac = ((nowMs % 1000L) * 0x100000000L) / 1000L

        val buf = ByteBuffer.allocate(28)
        buf.put(0x80.toByte()) // V=2, P=0, RC=0
        buf.put(200.toByte())  // PT=200 (Sender Report)
        buf.putShort(6.toShort()) // length in 32-bit words minus 1 (28/4 - 1 = 6)
        buf.putInt(ssrc)
        buf.putInt(ntpSeconds.toInt())
        buf.putInt(ntpFrac.toInt())
        buf.putInt(rtpTimestamp.toInt())
        buf.putInt(pktCount.toInt())
        buf.putInt(octetCount.toInt())
        return buf.array()
    }

    private fun startRtcpListener(socket: DatagramSocket) {
        rtcpJob?.cancel()
        rtcpJob = scope.launch {
            val buf = ByteArray(2048)
            while (isActive && running) {
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    socket.receive(pkt)
                    handleRtcpPacket(pkt.data, pkt.length, socket)
                } catch (_: java.net.SocketTimeoutException) {
                    // normal loop check
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }
    }

    private fun handleRtcpPacket(data: ByteArray, length: Int, socket: DatagramSocket) {
        if (!loggedFirstRtcp) {
            loggedFirstRtcp = true
            onLog("RTCP: first feedback packet received ($length bytes)")
        }
        var offset = 0
        while (offset + 4 <= length) {
            val header0 = data[offset].toInt() and 0xFF
            val fmtOrCount = header0 and 0x1F
            val pt = data[offset + 1].toInt() and 0xFF
            val words = ((data[offset + 2].toInt() and 0xFF) shl 8) or (data[offset + 3].toInt() and 0xFF)
            val pktLen = (words + 1) * 4
            if (pktLen < 4 || offset + pktLen > length) break

            when (pt) {
                // PSFB (Payload-Specific Feedback Message)
                206 -> {
                    when (fmtOrCount) {
                        1 -> {
                            // PLI (Picture Loss Indication) -> request keyframe
                            onLog("RTCP: PLI received -> requesting keyframe")
                            onKeyFrameRequested()
                        }

                        15 -> {
                            // Cast Feedback (CSTF)
                            parseCastFeedback(data, offset, pktLen, socket)
                        }
                    }
                }
                // RR (Receiver Report) - keep simple; could estimate RTT with SR later
                201 -> Unit
            }

            offset += pktLen
        }
    }

    private fun parseCastFeedback(data: ByteArray, offset: Int, pktLen: Int, socket: DatagramSocket) {
        // Header (4) + sender SSRC (4) + media SSRC (4) + "CAST" (4) + checkpointFrameId (1) + numLossFields (1) + playoutDelayMs (2)
        if (pktLen < 20) return
        val buf = ByteBuffer.wrap(data, offset, pktLen)
        buf.position(offset + 8)
        val mediaSsrc = buf.int
        val isAudio = mediaSsrc == audioSsrc
        val c1 = buf.get().toInt().toChar()
        val c2 = buf.get().toInt().toChar()
        val c3 = buf.get().toInt().toChar()
        val c4 = buf.get().toInt().toChar()
        if (c1 != 'C' || c2 != 'S' || c3 != 'T' || c4 != 'F') return

        val checkpointTrunc = buf.get().toInt() and 0xFF
        val numLossFields = buf.get().toInt() and 0xFF
        val refFrameId = if (isAudio) currentAudioFrameId else currentFrameId
        val ackedFrameId = CastRtpPacketizer.reconstructFrameId(checkpointTrunc, refFrameId)
        if (!loggedFirstCstf && !isAudio) {
            loggedFirstCstf = true
            onLog("RTCP CSTF: first video ACK frame=$ackedFrameId, lossFields=$numLossFields")
        }
        if (!isAudio && ackedFrameId > lastAckFrameId) {
            lastAckFrameId = ackedFrameId
        }
        buf.short // target playout delay ms

        if (numLossFields > 0 && buf.remaining() >= 4) {
            val addr = receiverAddress ?: return
            val port = receiverUdpPort
            val activePacketizer = if (isAudio) audioPacketizer else packetizer
            var resentThisFeedback = 0
            for (i in 0 until numLossFields) {
                if (buf.remaining() < 4) break
                val missingFrameTrunc = buf.get().toInt() and 0xFF
                val missingPacketId = buf.short.toInt() and 0xFFFF
                val bitmask = buf.get().toInt() and 0xFF

                val pidList = if (missingPacketId == 0xFFFF) {
                    emptyList()
                } else {
                    val list = mutableListOf(missingPacketId)
                    for (bit in 0 until 8) {
                        if ((bitmask and (1 shl bit)) != 0) {
                            list.add(missingPacketId + 1 + bit)
                        }
                    }
                    list
                }

                val retransmit = activePacketizer.getPacketsForRetransmit(missingFrameTrunc, pidList, refFrameId)
                for (rpkt in retransmit) {
                    try {
                        socket.send(DatagramPacket(rpkt, rpkt.size, addr, port))
                        packetsResent++
                        resentThisFeedback++
                    } catch (_: Exception) {
                    }
                }
            }

            if (!isAudio && resentThisFeedback > 0) {
                val now = System.currentTimeMillis()
                lastNackTimeMs = now
                // Step down bitrate slightly if heavy loss occurs
                if (resentThisFeedback >= 8 && targetBitrateBps > videoProfile.minBitrateBps) {
                    targetBitrateBps = (targetBitrateBps - 750_000).coerceAtLeast(videoProfile.minBitrateBps)
                    onBitrateAdjustment(targetBitrateBps)
                    onLog("CastStream: NACK loss ($resentThisFeedback pkts) -> bitrate ${targetBitrateBps / 1_000_000f} Mbps")
                }
            }
        }
    }

    private fun emitStats(status: String) {
        onStatsUpdate(
            StreamStats(
                active = running,
                status = status,
                profile = videoProfile,
                udpPort = receiverUdpPort,
                fps = currentFps,
                bitrateMbps = currentBitrateMbps,
                targetBitrateMbps = targetBitrateBps / 1_000_000f,
                framesSent = framesSent,
                framesDropped = framesDropped,
                packetsSent = packetsSent,
                packetsResent = packetsResent,
                keyFramesSent = keyFramesSent,
                audioFramesSent = audioFramesSent,
                audioAccepted = audioAccepted,
                rttMs = rttMs,
                lastAckFrameId = lastAckFrameId,
                startedAtMs = startedAtMs,
            )
        )
    }

    private fun ByteArray.toHexString(): String =
        joinToString("") { "%02x".format(it) }

    companion object {
        const val VIDEO_STREAM_INDEX = 0
        const val AUDIO_STREAM_INDEX = 1
        const val INITIAL_BITRATE_BPS = 8_000_000
        const val MAX_BITRATE_BPS = 8_000_000
        const val MIN_BITRATE_BPS = 2_500_000
    }
}
