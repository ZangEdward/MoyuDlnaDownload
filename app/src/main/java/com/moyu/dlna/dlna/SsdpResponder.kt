package com.moyu.dlna.dlna

import android.content.Context
import com.moyu.dlna.util.NetworkUtils
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets

/**
 * SSDP 应答器：在局域网内宣告自己是一台 MediaRenderer。
 * 收到控制端 M-SEARCH 后单播回应；同时定期组播 NOTIFY。
 */
class SsdpResponder(
    private val context: Context,
    private val ip: String,
    private val port: Int,
    private val uuid: String
) {
    companion object {
        private const val SSDP_ADDR = "239.255.255.250"
        private const val SSDP_PORT = 1900
        private const val SERVER = "Android/13 UPnP/1.0 DLNADOC/1.50 MoyuDMR/1.0"
    }

    @Volatile
    private var running = false
    private var socket: MulticastSocket? = null
    private var listener: Thread? = null
    private var notifier: Thread? = null
    private val group: InetAddress = InetAddress.getByName(SSDP_ADDR)

    private val location get() = "http://$ip:$port/desc.xml"

    fun start() {
        if (running) return
        running = true
        val s = createSocket()
        socket = s
        listener = Thread { listenLoop(s) }.apply {
            name = "moyu-ssdp-listener"
            isDaemon = true
            start()
        }
        notifier = Thread { notifyLoop() }.apply {
            name = "moyu-ssdp-notifier"
            isDaemon = true
            start()
        }
    }

    private fun createSocket(): MulticastSocket {
        val s = MulticastSocket(null)
        s.reuseAddress = true
        val iface = NetworkUtils.findMulticastInterface(ip)
        try {
            // SSDP 必须监听 1900 端口，且应绑定通配地址才能收到组播 M-SEARCH。
            s.bind(InetSocketAddress(SSDP_PORT))
        } catch (_: Exception) {
            // 端口被其他应用占用时退化为随机端口：NOTIFY 仍可用，M-SEARCH 应答可能不可用。
            s.bind(InetSocketAddress(0))
        }
        try {
            if (iface != null) s.networkInterface = iface
            s.joinGroup(group)
        } catch (_: Exception) {
        }
        s.soTimeout = 1000
        return s
    }

    private fun listenLoop(s: MulticastSocket) {
        val buffer = ByteArray(8192)
        while (running && !s.isClosed) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                s.receive(packet)
                val message = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                if (!message.startsWith("M-SEARCH", ignoreCase = true)) continue
                val st = headerValue(message, "ST") ?: "upnp:rootdevice"
                sendSearchResponse(s, packet.address, packet.port, st)
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: Exception) {
                if (!running) break
            }
        }
    }

    private fun notifyLoop() {
        // 启动后连续广播几次，避免因控制端刚进入局域网而错过第一次 NOTIFY。
        repeat(3) {
            if (!running) return
            sendAllAlive()
            try {
                Thread.sleep(800)
            } catch (_: InterruptedException) {
                return
            }
        }
        while (running) {
            try {
                Thread.sleep(30_000)
            } catch (_: InterruptedException) {
                break
            }
            if (running) sendAllAlive()
        }
    }

    private fun sendAllAlive() {
        val types = serviceTypes()
        types.forEach { (nt, usn) -> sendNotify(nt, usn, alive = true) }
    }

    private fun sendAllBye() {
        serviceTypes().forEach { (nt, usn) -> sendNotify(nt, usn, alive = false) }
    }

    private fun serviceTypes(): List<Pair<String, String>> = listOf(
        "upnp:rootdevice" to "$uuid::upnp:rootdevice",
        uuid to uuid,
        "urn:schemas-upnp-org:device:MediaRenderer:1" to "$uuid::urn:schemas-upnp-org:device:MediaRenderer:1",
        "urn:schemas-upnp-org:service:AVTransport:1" to "$uuid::urn:schemas-upnp-org:service:AVTransport:1",
        "urn:schemas-upnp-org:service:ConnectionManager:1" to "$uuid::urn:schemas-upnp-org:service:ConnectionManager:1",
        "urn:schemas-upnp-org:service:RenderingControl:1" to "$uuid::urn:schemas-upnp-org:service:RenderingControl:1"
    )

    private fun resolveTarget(st: String): Pair<String, String> {
        val value = st.trim().trim('"')
        return when {
            value.contains("ssdp:all", true) -> "upnp:rootdevice" to "$uuid::upnp:rootdevice"
            value.contains("upnp:rootdevice", true) -> "upnp:rootdevice" to "$uuid::upnp:rootdevice"
            value.contains("MediaRenderer", true) ->
                "urn:schemas-upnp-org:device:MediaRenderer:1" to "$uuid::urn:schemas-upnp-org:device:MediaRenderer:1"
            value.contains("AVTransport", true) ->
                "urn:schemas-upnp-org:service:AVTransport:1" to "$uuid::urn:schemas-upnp-org:service:AVTransport:1"
            value.contains("ConnectionManager", true) ->
                "urn:schemas-upnp-org:service:ConnectionManager:1" to "$uuid::urn:schemas-upnp-org:service:ConnectionManager:1"
            value.contains("RenderingControl", true) ->
                "urn:schemas-upnp-org:service:RenderingControl:1" to "$uuid::urn:schemas-upnp-org:service:RenderingControl:1"
            value.contains(uuid, true) -> uuid to uuid
            else -> "upnp:rootdevice" to "$uuid::upnp:rootdevice"
        }
    }

    private fun sendSearchResponse(s: MulticastSocket, address: InetAddress, clientPort: Int, st: String) {
        val (responseSt, usn) = resolveTarget(st)
        val text = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("CACHE-CONTROL: max-age=1800\r\n")
            append("EXT:\r\n")
            append("LOCATION: $location\r\n")
            append("OPT: \"http://schemas.upnp.org/upnp/1/0/\"; ns=01\r\n")
            append("SERVER: $SERVER\r\n")
            append("ST: $responseSt\r\n")
            append("USN: $usn\r\n")
            append("BOOTID.UPNP.ORG: 1\r\n")
            append("CONTENT-LENGTH: 0\r\n\r\n")
        }
        val data = text.toByteArray(StandardCharsets.UTF_8)
        try {
            s.send(DatagramPacket(data, data.size, address, clientPort))
        } catch (_: Exception) {
        }
    }

    private fun sendNotify(nt: String, usn: String, alive: Boolean) {
        val s = socket ?: return
        if (s.isClosed) return
        val text = buildString {
            append("NOTIFY * HTTP/1.1\r\n")
            append("HOST: $SSDP_ADDR:$SSDP_PORT\r\n")
            if (alive) {
                append("CACHE-CONTROL: max-age=1800\r\n")
                append("LOCATION: $location\r\n")
                append("SERVER: $SERVER\r\n")
            }
            append("NT: $nt\r\n")
            append("NTS: ${if (alive) "ssdp:alive" else "ssdp:byebye"}\r\n")
            append("USN: $usn\r\n")
            if (alive) append("BOOTID.UPNP.ORG: 1\r\n")
            append("\r\n")
        }
        val data = text.toByteArray(StandardCharsets.UTF_8)
        try {
            s.send(DatagramPacket(data, data.size, group, SSDP_PORT))
        } catch (_: Exception) {
        }
    }

    private fun headerValue(message: String, name: String): String? {
        for (line in message.lineSequence()) {
            val index = line.indexOf(':')
            if (index > 0 && line.substring(0, index).trim().equals(name, ignoreCase = true)) {
                return line.substring(index + 1).trim()
            }
        }
        return null
    }

    fun stop() {
        if (!running) return
        running = false
        sendAllBye()
        listener?.interrupt()
        notifier?.interrupt()
        try {
            socket?.leaveGroup(group)
        } catch (_: Exception) {
        }
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }
}
