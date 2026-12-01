package com.moyu.dlna.download

import android.content.Context
import com.moyu.dlna.model.CastMedia
import com.moyu.dlna.model.DownloadTask
import com.moyu.dlna.state.AppState
import com.moyu.dlna.util.FileUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger

object DownloadEngine {

    private const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 MoyuDownloader/1.0"

    private lateinit var context: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(2)
    private val autoSeen = Collections.synchronizedSet(HashSet<String>())

    private data class Result(val file: File, val extension: String)

    fun init(context: Context) {
        if (!::context.isInitialized) this.context = context.applicationContext
    }

    fun enqueue(media: CastMedia, auto: Boolean) {
        if (!::context.isInitialized) return
        if (auto && !autoSeen.add(media.url)) return

        val taskId = UUID.randomUUID().toString()
        AppState.addTask(
            DownloadTask(
                id = taskId,
                title = media.title,
                url = media.url,
                auto = auto,
                detail = if (auto) "自动下载已排队" else "手动下载已排队"
            )
        )

        scope.launch {
            permits.acquire()
            try {
                val result = if (media.isHls) downloadHls(media, taskId) else downloadDirect(media, taskId)
                AppState.updateTask(taskId) {
                    it.copy(status = DownloadTask.Status.MERGING, detail = "正在保存到下载目录", progress = 100)
                }
                val displayName = FileUtils.ensureExtension(media.title, result.extension)
                val saved = DownloadStorage.saveToPublic(context, result.file, displayName)
                AppState.updateTask(taskId) {
                    it.copy(
                        status = DownloadTask.Status.DONE,
                        detail = "已保存：${saved.path}",
                        outputPath = saved.path,
                        outputUri = saved.uri?.toString(),
                        progress = 100
                    )
                }
            } catch (e: Exception) {
                AppState.updateTask(taskId) {
                    it.copy(
                        status = DownloadTask.Status.FAILED,
                        detail = e.message?.take(160)?.ifBlank { "未知错误" } ?: "未知错误"
                    )
                }
            } finally {
                permits.release()
            }
        }
    }

    private suspend fun downloadDirect(media: CastMedia, taskId: String): Result {
        val conn = openConnection(media.url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("服务器返回 HTTP $code")
            val contentType = conn.contentType.orEmpty()
            val redirected = conn.url?.toString() ?: media.url

            if (contentType.contains("mpegurl", true) ||
                redirected.substringBefore('?').endsWith(".m3u8", true)
            ) {
                return downloadHls(media.copy(url = redirected), taskId)
            }

            val ext = FileUtils.extensionFrom(contentType, redirected)
            val output = File(DownloadStorage.workDir(context), "$taskId.$ext")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                FileOutputStream(output).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var read = 0L
                    var lastReport = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count <= 0) break
                        out.write(buffer, 0, count)
                        read += count
                        if (read - lastReport >= 400 * 1024) {
                            lastReport = read
                            val percent = if (total > 0) (read * 100 / total).toInt().coerceAtMost(99) else -1
                            if (percent > 0) updateProgress(taskId, percent, "已下载 ${FileUtils.humanSize(read)}")
                        }
                    }
                }
            }

            if ((ext == "ts" || ext == "m2ts") && output.length() > 0) {
                val mp4 = File(DownloadStorage.workDir(context), "${taskId}_remux.mp4")
                if (Mp4Remuxer.remuxToMp4(output, mp4)) {
                    output.delete()
                    return Result(mp4, "mp4")
                }
            }
            return Result(output, ext)
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun downloadHls(media: CastMedia, taskId: String): Result {
        var playlist = M3u8Parser.parse(fetchText(media.url), media.url)
        var baseUrl = media.url
        if (playlist.isMaster) {
            val best = playlist.variants.maxByOrNull { it.bandwidth }
                ?: throw IOException("无法解析 m3u8 码率列表")
            baseUrl = best.url
            playlist = M3u8Parser.parse(fetchText(baseUrl), baseUrl)
        }
        if (playlist.encrypted) throw IOException("加密流（AES-128）暂不支持")
        val urls = playlist.segments
        if (urls.isEmpty()) throw IOException("m3u8 中没有可下载的分片")

        val work = File(DownloadStorage.workDir(context), "hls_$taskId").apply { mkdirs() }
        val files = urls.mapIndexed { index, _ -> File(work, String.format("%06d.part", index)) }
        val segmentPermits = Semaphore(6)
        val finished = AtomicInteger(0)

        coroutineScope {
            val jobs = urls.mapIndexed { index, url ->
                async(Dispatchers.IO) {
                    segmentPermits.acquire()
                    try {
                        downloadToFile(url, files[index])
                        val count = finished.incrementAndGet()
                        val percent = (count * 100 / urls.size).coerceAtMost(99)
                        updateProgress(taskId, percent, "分片 $count/${urls.size}")
                    } finally {
                        segmentPermits.release()
                    }
                }
            }
            jobs.awaitAll()
        }

        AppState.updateTask(taskId) {
            it.copy(status = DownloadTask.Status.MERGING, detail = "合并 ${urls.size} 个分片", progress = 99)
        }

        val merged = File(DownloadStorage.workDir(context), "${taskId}_merged.ts")
        FileOutputStream(merged).use { out ->
            files.forEach { part ->
                part.inputStream().use { input -> input.copyTo(out, 256 * 1024) }
            }
        }
        files.forEach { it.delete() }
        work.delete()

        val mp4 = File(DownloadStorage.workDir(context), "${taskId}_final.mp4")
        return if (Mp4Remuxer.remuxToMp4(merged, mp4)) {
            merged.delete()
            Result(mp4, "mp4")
        } else {
            val fallback = if (urls.any { it.substringBefore('?').endsWith(".m4s", true) }) "mp4" else "ts"
            Result(merged, fallback)
        }
    }

    private fun readLimited(input: java.io.InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (total < max) {
            val count = input.read(buffer, 0, minOf(buffer.size, max - total))
            if (count < 0) break
            out.write(buffer, 0, count)
            total += count
        }
        return out.toByteArray()
    }

    private fun fetchText(url: String): String {
        val conn = openConnection(url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("读取播放列表失败：HTTP $code")
            return conn.inputStream.use { readLimited(it, 2 * 1024 * 1024).toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadToFile(url: String, target: File) {
        val conn = openConnection(url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("分片下载失败：HTTP $code")
            conn.inputStream.use { input ->
                FileOutputStream(target).use { out -> input.copyTo(out, 64 * 1024) }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 40_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "*/*")
        return conn
    }

    private fun updateProgress(taskId: String, progress: Int, detail: String) {
        AppState.updateTask(taskId) {
            it.copy(progress = maxOf(it.progress, progress), detail = detail)
        }
    }
}
