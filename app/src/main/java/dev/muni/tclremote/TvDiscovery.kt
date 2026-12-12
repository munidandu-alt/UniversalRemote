package dev.muni.tclremote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

data class TvDevice(
    val name: String,
    val host: String,
    val protocol: TvProtocol = TvProtocol.ANDROID_TV,
)

/**
 * Universal Wi-Fi TV discovery:
 * - mDNS (_androidtvremote2._tcp) for Google TV / Android TV (TCL, Sony, Hisense, Philips, Shield, Chromecast)
 * - SSDP multicast (239.255.255.250:1900) for Roku TVs, Samsung Tizen TVs, and LG webOS TVs.
 */
class TvDiscovery(context: Context, private val onFound: (TvDevice) -> Unit) {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val main = Handler(Looper.getMainLooper())
    private var lock: WifiManager.MulticastLock? = null
    private var listener: NsdManager.DiscoveryListener? = null
    private val pending = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    @Volatile private var active = false
    private val seen = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var ssdpSocket: DatagramSocket? = null

    fun start() {
        if (active) return
        active = true
        seen.clear()
        val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        lock = wifi.createMulticastLock("universalremote").apply {
            setReferenceCounted(false)
            acquire()
        }
        startMdns()
        startSsdp()
    }

    private fun emit(device: TvDevice) {
        val key = "${device.host}|${device.protocol.name}"
        if (seen.add(key)) {
            main.post { if (active) onFound(device) }
        }
    }

    private fun startMdns() {
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { main.post { enqueue(info) } }
            override fun onServiceLost(info: NsdServiceInfo) {}
        }
        listener = l
        try {
            nsd.discoverServices(ANDROID_TV_SERVICE, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (_: Exception) {
        }
    }

    private fun enqueue(info: NsdServiceInfo) {
        if (!active) return
        pending.addLast(info)
        resolveNext()
    }

    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving || !active) return
        val next = pending.removeFirstOrNull() ?: return
        resolving = true
        try {
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    main.post { resolving = false; resolveNext() }
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val addr = info.host?.hostAddress
                    main.post {
                        resolving = false
                        if (active && addr != null) {
                            emit(TvDevice(info.serviceName, addr, TvProtocol.ANDROID_TV))
                        }
                        resolveNext()
                    }
                }
            })
        } catch (_: Exception) {
            resolving = false
        }
    }

    private fun startSsdp() {
        thread(name = "tv-ssdp", isDaemon = true) {
            val targets = listOf(
                "roku:ecp",
                "urn:samsung.com:device:RemoteControlReceiver:1",
                "urn:lge-com:service:webos-second-screen:1",
                "urn:dial-multiscreen-org:service:dial:1",
            )
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket().apply { soTimeout = 1000 }
                ssdpSocket = sock
                val group = InetAddress.getByName("239.255.255.250")
                for (st in targets) {
                    if (!active) return@thread
                    val msg = ("M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\n" +
                        "ST: $st\r\n\r\n").toByteArray(Charsets.UTF_8)
                    try {
                        sock.send(DatagramPacket(msg, msg.size, group, 1900))
                    } catch (_: Exception) {
                    }
                }

                val deadline = System.currentTimeMillis() + 6500
                val buf = ByteArray(2048)
                while (active && System.currentTimeMillis() < deadline) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        val host = pkt.address?.hostAddress ?: continue
                        val resp = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        parseSsdpResponse(host, resp)
                    } catch (_: SocketTimeoutException) {
                        // continue until deadline
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { sock?.close() } catch (_: Exception) {}
                ssdpSocket = null
            }
        }
    }

    private fun parseSsdpResponse(host: String, resp: String) {
        val lower = resp.lowercase()
        val location = Regex("(?im)^location:\\s*(\\S+)").find(resp)?.groupValues?.getOrNull(1)
        val protocol = when {
            lower.contains("roku:ecp") || lower.contains("roku") -> TvProtocol.ROKU
            lower.contains("samsung") -> TvProtocol.SAMSUNG_TIZEN
            lower.contains("webos") || lower.contains("lge-com") || lower.contains("lg electronics") -> TvProtocol.LG_WEBOS
            else -> return
        }
        val defaultName = when (protocol) {
            TvProtocol.ROKU -> "Roku TV ($host)"
            TvProtocol.SAMSUNG_TIZEN -> "Samsung Smart TV ($host)"
            TvProtocol.LG_WEBOS -> "LG webOS TV ($host)"
            else -> "Smart TV ($host)"
        }
        val friendly = if (location != null) fetchFriendlyName(location) else null
        emit(TvDevice(friendly?.takeIf { it.isNotBlank() } ?: defaultName, host, protocol))
    }

    private fun fetchFriendlyName(locationUrl: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(locationUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 1500
                readTimeout = 1500
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            Regex("<friendlyName>([^<]+)</friendlyName>", RegexOption.IGNORE_CASE)
                .find(body)?.groupValues?.getOrNull(1)?.trim()
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun stop() {
        if (!active) return
        active = false
        listener?.let { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {} }
        listener = null
        pending.clear()
        try { ssdpSocket?.close() } catch (_: Exception) {}
        ssdpSocket = null
        lock?.release()
        lock = null
    }

    companion object {
        private const val ANDROID_TV_SERVICE = "_androidtvremote2._tcp"
    }
}
