package com.glasstv.app.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

data class DiscoveredDevice(
    val ip: String,
    val name: String,
    val source: String,
    val port: Int = CAST_PORT,
)

data class LocalInterfaceInfo(
    val name: String,
    val ip: String,
    val prefixLength: Int,
    val address: Inet4Address,
) {
    val isHotspotCandidate: Boolean
        get() = name.startsWith("ap") ||
            name.startsWith("swlan") ||
            name.startsWith("softap") ||
            name.startsWith("wlan") ||
            name.startsWith("rndis") ||
            name.startsWith("bt-pan")

    fun subnetPrefix24(): String {
        val parts = ip.split(".")
        return if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}" else ip
    }

    fun matchesSubnet24(targetIp: String): Boolean {
        val targetParts = targetIp.trim().split(".")
        val localParts = ip.split(".")
        return targetParts.size == 4 && localParts.size == 4 &&
            targetParts[0] == localParts[0] &&
            targetParts[1] == localParts[1] &&
            targetParts[2] == localParts[2]
    }
}

const val CAST_PORT = 8009
const val CAST_MDNS_TYPE = "_googlecast._tcp."

object CastDiscovery {

    fun listIpv4Interfaces(): List<LocalInterfaceInfo> {
        val result = mutableListOf<LocalInterfaceInfo>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (ifAddr in iface.interfaceAddresses) {
                    val addr = ifAddr.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        result.add(
                            LocalInterfaceInfo(
                                name = iface.name,
                                ip = addr.hostAddress ?: continue,
                                prefixLength = ifAddr.networkPrefixLength.toInt(),
                                address = addr,
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Return whatever we collected
        }
        return result.sortedWith(
            compareByDescending<LocalInterfaceInfo> { it.isHotspotCandidate }
                .thenBy { it.name }
        )
    }

    fun findBestBindAddress(targetIp: String): LocalInterfaceInfo? {
        val ifaces = listIpv4Interfaces()
        return ifaces.firstOrNull { it.matchesSubnet24(targetIp) }
            ?: ifaces.firstOrNull { it.name.startsWith("ap") || it.name.startsWith("swlan") || it.name.startsWith("softap") }
    }

    suspend fun discoverMdns(
        context: Context,
        timeoutMs: Long = 5000L,
        onLog: (String) -> Unit,
    ): List<DiscoveredDevice> = withContext(Dispatchers.Main) {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsdManager == null) {
            onLog("mDNS: NsdManager unavailable")
            return@withContext emptyList()
        }

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("GlassTV-mDNS")?.apply {
            setReferenceCounted(false)
            try {
                acquire()
            } catch (_: Exception) {
            }
        }

        val found = LinkedHashMap<String, DiscoveredDevice>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                onLog("mDNS: scanning $regType for ${timeoutMs / 1000}s...")
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                onLog("mDNS: found service ${service.serviceName}")
                @Suppress("DEPRECATION")
                nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        onLog("mDNS: resolve failed for ${serviceInfo.serviceName} (err=$errorCode)")
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val host = serviceInfo.host?.hostAddress ?: return
                        val friendlyName = try {
                            serviceInfo.attributes["fn"]?.let { String(it) }
                        } catch (_: Exception) {
                            null
                        } ?: serviceInfo.serviceName
                        val device = DiscoveredDevice(
                            ip = host,
                            name = friendlyName,
                            source = "mDNS",
                            port = if (serviceInfo.port > 0) serviceInfo.port else CAST_PORT,
                        )
                        synchronized(found) { found[host] = device }
                        onLog("mDNS: resolved $friendlyName at $host:${device.port}")
                    }
                })
            }

            override fun onServiceLost(service: NsdServiceInfo) {}

            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                onLog("mDNS: start discovery failed (err=$errorCode)")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }

        try {
            nsdManager.discoverServices(CAST_MDNS_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            delay(timeoutMs)
        } catch (e: Exception) {
            onLog("mDNS error: ${e.message}")
        } finally {
            try {
                nsdManager.stopServiceDiscovery(listener)
            } catch (_: Exception) {
            }
            try {
                if (multicastLock?.isHeld == true) multicastLock.release()
            } catch (_: Exception) {
            }
        }

        synchronized(found) { found.values.toList() }
    }

    suspend fun scanSubnetsForCast(
        hintIp: String,
        bindToHotspotInterface: Boolean,
        timeoutMs: Int = 300,
        onLog: (String) -> Unit,
    ): List<DiscoveredDevice> = withContext(Dispatchers.IO) {
        val interfaces = listIpv4Interfaces()
        val prefixes = LinkedHashSet<String>()

        for (iface in interfaces) {
            if (iface.isHotspotCandidate || iface.matchesSubnet24(hintIp)) {
                prefixes.add(iface.subnetPrefix24())
            }
        }

        val hintParts = hintIp.trim().split(".")
        if (hintParts.size == 4 && hintParts.all { it.toIntOrNull() in 0..255 }) {
            prefixes.add("${hintParts[0]}.${hintParts[1]}.${hintParts[2]}")
        }

        if (prefixes.isEmpty()) {
            onLog("Scan: no local IPv4 subnets found")
            return@withContext emptyList()
        }

        onLog("Scan: probing port $CAST_PORT on ${prefixes.joinToString { "$it.0/24" }} (bind=$bindToHotspotInterface)...")

        val semaphore = Semaphore(32)
        val discovered = mutableListOf<DiscoveredDevice>()

        coroutineScope {
            val jobs = prefixes.flatMap { prefix ->
                val sampleIp = "$prefix.1"
                val bindAddr = if (bindToHotspotInterface) {
                    findBestBindAddress(sampleIp)?.address
                } else {
                    null
                }
                (1..254).map { host ->
                    val ip = "$prefix.$host"
                    async {
                        semaphore.withPermit {
                            if (probeTcpPort(ip, CAST_PORT, timeoutMs, bindAddr)) {
                                DiscoveredDevice(
                                    ip = ip,
                                    name = "Cast device ($ip)",
                                    source = if (bindAddr != null) "Subnet scan (bound ${bindAddr.hostAddress})" else "Subnet scan",
                                    port = CAST_PORT,
                                )
                            } else {
                                null
                            }
                        }
                    }
                }
            }
            discovered.addAll(jobs.awaitAll().filterNotNull())
        }

        if (discovered.isEmpty()) {
            onLog("Scan: nothing answered on TCP port $CAST_PORT")
        } else {
            discovered.forEach { onLog("Scan: FOUND ${it.ip}:${it.port} via ${it.source}") }
        }
        discovered
    }

    private fun probeTcpPort(ip: String, port: Int, timeoutMs: Int, bindAddr: Inet4Address?): Boolean {
        val socket = Socket()
        return try {
            if (bindAddr != null) {
                socket.bind(InetSocketAddress(bindAddr, 0))
            }
            socket.connect(InetSocketAddress(ip, port), timeoutMs)
            true
        } catch (_: Exception) {
            false
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }
}
