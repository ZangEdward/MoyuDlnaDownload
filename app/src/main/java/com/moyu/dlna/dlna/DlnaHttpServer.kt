package com.moyu.dlna.dlna

import android.content.Context
import com.moyu.dlna.R
import com.moyu.dlna.Settings
import com.moyu.dlna.model.CastMedia
import com.moyu.dlna.state.AppState
import com.moyu.dlna.util.FileUtils
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * 轻量 HTTP 服务器，冒充 DLNA MediaRenderer。
 * 控制端 POST SetAVTransportURI 时把视频/音频地址交给回调方。
 */
class DlnaHttpServer(
    private val context: Context,
    private val ip: String,
    private val uuid: String,
    private val onMediaCaptured: (CastMedia) -> Unit
) {
    companion object {
        private const val AVT = "urn:schemas-upnp-org:service:AVTransport:1"
        private const val RENDER = "urn:schemas-upnp-org:service:RenderingControl:1"
        private const val CONN = "urn:schemas-upnp-org:service:ConnectionManager:1"
        private const val UA = "Mozilla/5.0 (Linux; Android) MoyuDownloader/1.0"
    }

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val counter = AtomicInteger()

    @Volatile
    private var currentUri = ""

    @Volatile
    private var currentMetaData = ""

    private var boundPort: Int = 0
        private set

    private val scpd by lazy {
        mapOf(
            "/AVTransport/scpd.xml" to readRaw(R.raw.avtransport_scpd),
            "/ConnectionManager/scpd.xml" to readRaw(R.raw.connectionmanager_scpd),
            "/RenderingControl/scpd.xml" to readRaw(R.raw.renderingcontrol_scpd)
        )
    }

    private val subscriptions = mutableMapOf<String, String>()

    fun start(): Int {
        val socket = bindServer()
        serverSocket = socket
        boundPort = socket.localPort
        running = true
        acceptThread = Thread {
            while (running && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    Thread { handleClient(client) }.apply {
                        name = "moyu-http-${counter.incrementAndGet()}"
                        isDaemon = true
                        start()
                    }
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }.apply {
            name = "moyu-http-accept"
            isDaemon = true
            start()
        }
        return boundPort
    }

    private fun bindServer(): ServerSocket {
        for (candidate in 7024..7033) {
            try {
                return ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(candidate))
                }
            } catch (_: Exception) {
            }
        }
        return ServerSocket(0)
    }

    private fun readRaw(id: Int): String = try {
        context.resources.openRawResource(id).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    } catch (_: Exception) {
        "<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\"/>"
    }

    private fun handleClient(client: Socket) {
        client.soTimeout = 15_000
        try {
            val input = DataInputStream(client.getInputStream())
            val requestLine = readLine(input) ?: return
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().uppercase()] = line.substring(idx + 1).trim()
            }
            val length = headers["CONTENT-LENGTH"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val bodyBytes = ByteArray(length)
            if (length > 0) input.readFully(bodyBytes)
            val body = String(bodyBytes, StandardCharsets.UTF_8)
            val parts = requestLine.split(' ')
            val method = parts.getOrNull(0)?.uppercase() ?: "GET"
            val path = parts.getOrNull(1) ?: "/"

            dispatch(client.getOutputStream(), method, path, headers, body)
        } catch (_: Exception) {
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun dispatch(out: OutputStream, method: String, path: String, headers: Map<String, String>, body: String) {
        val cleanPath = path.substringBefore('?')

        if (method == "GET") {
            when (cleanPath) {
                "/desc.xml" -> {
                    respond(out, "200 OK", "text/xml; charset=utf-8",
                        DlnaXml.deviceDescription(ip, boundPort, uuid, Settings.deviceName))
                    return
                }
                "/" -> {
                    respond(out, "200 OK", "text/html; charset=utf-8", """
                        <!doctype html><meta charset="utf-8"><title>墨鱼下载小助手</title>
                        <h2>墨鱼下载小助手 · DLNA 接收端</h2>
                        <p>服务运行中：<code>$ip:$boundPort</code></p>
                        <p><a href="/desc.xml">设备描述</a></p>
                    """.trimIndent())
                    return
                }
                else -> {
                    val scpdXml = scpd[cleanPath]
                    if (scpdXml != null) {
                        respond(out, "200 OK", "text/xml; charset=utf-8", scpdXml)
                        return
                    }
                }
            }
        }

        when {
            method == "POST" && cleanPath == "/AVTransport/control.xml" -> {
                val meta = headers["SOAPACTION"] ?: headers["SOAP_ACTION"]
                val action = DlnaXml.parseSoapAction(meta)?.second ?: findActionName(body)
                respond(out, "200 OK", "text/xml; charset=utf-8", handleAvTransport(action, body))
            }

            method == "POST" && cleanPath == "/RenderingControl/control.xml" -> {
                val action = DlnaXml.parseSoapAction(headers["SOAPACTION"])?.second ?: findActionName(body)
                respond(out, "200 OK", "text/xml; charset=utf-8", DlnaXml.actionResponse(RENDER, action))
            }

            method == "POST" && cleanPath == "/ConnectionManager/control.xml" -> {
                val action = DlnaXml.parseSoapAction(headers["SOAPACTION"])?.second ?: findActionName(body)
                respond(out, "200 OK", "text/xml; charset=utf-8", DlnaXml.actionResponse(CONN, action))
            }

            method == "SUBSCRIBE" || method == "UNSUBSCRIBE" -> {
                if (method == "SUBSCRIBE") {
                    val callback = headers["CALLBACK"]?.trim()?.trim('<', '>')
                    val sid = "uuid:${UUID.randomUUID()}"
                    if (!callback.isNullOrBlank()) subscriptions[callback] = sid
                    respond(out, "200 OK", "text/xml; charset=utf-8", "",
                        "SID: $sid\r\nTIMEOUT: Second-1800\r\n")
                } else {
                    respond(out, "200 OK", "text/xml; charset=utf-8", "")
                }
            }

            else -> respond(out, "404 Not Found", "text/plain; charset=utf-8", "not found")
        }
    }

    private fun handleAvTransport(action: String, body: String): String {
        if (action == "SetAVTransportURI") {
            val args = DlnaXml.parseSetAvTransportUri(body)
            val meta = args.metaData.orEmpty()
            var url = args.currentUri?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: DlnaXml.extractResUrl(meta)
            if (url.isNullOrBlank()) url = args.currentUri

            currentUri = url.orEmpty()
            currentMetaData = meta

            if (!url.isNullOrBlank()) {
                val title = DlnaXml.extractTitle(meta)?.takeIf { it.isNotBlank() }
                    ?: runCatching {
                        URL(url).path.substringAfterLast('/').let { java.net.URLDecoder.decode(it, "UTF-8") }
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                    ?: "未命名媒体"

                val media = CastMedia(
                    id = UUID.randomUUID().toString(),
                    title = FileUtils.sanitize(title),
                    url = url,
                    protocolInfo = DlnaXml.extractProtocolInfo(meta),
                    metaData = meta
                )
                AppState.onCastReceived(media)
                onMediaCaptured(media)
            }
        }
        return DlnaXml.actionResponse(AVT, action, currentUri, currentMetaData)
    }

    private fun findActionName(body: String): String {
        val regex = Regex("<(?:[\\w.-]+:)?(\\w+)(?:\\s[^>]*)?>")
        return regex.findAll(body).map { it.groupValues[1] }
            .firstOrNull { it.endsWith("Request", ignoreCase = true) } ?: "Unknown"
    }

    private fun respond(
        out: OutputStream,
        status: String,
        contentType: String,
        body: String,
        extra: String = ""
    ) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append(extra)
            append("\r\n")
        }
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun readLine(input: DataInputStream): String? {
        val buffer = ByteArrayOutputStream()
        var current: Int
        while (true) {
            current = input.read()
            if (current == -1) {
                return if (buffer.size() == 0) null else String(buffer.toByteArray(), StandardCharsets.UTF_8)
            }
            if (current == '\n'.code) break
            buffer.write(current)
        }
        var bytes = buffer.toByteArray()
        if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) {
            bytes = bytes.copyOf(bytes.size - 1)
        }
        return String(bytes, StandardCharsets.UTF_8)
    }

    fun stop() {
        running = false
        acceptThread?.interrupt()
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }
}
