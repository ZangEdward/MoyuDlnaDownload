package com.moyu.dlna.util

import java.util.Locale

object FileUtils {

    private val ILLEGAL = Regex("[\\\\/:*?\"<>|\\r\\n\\t]")

    fun sanitize(name: String): String {
        val cleaned = ILLEGAL.replace(name, "_").trim().trim('.')
        return cleaned.take(120).ifBlank { "未命名媒体" }
    }

    fun humanSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024 * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
    }

    fun extensionFrom(contentType: String?, url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val fromUrl = path.substringAfterLast('.', "")
        if (fromUrl.length in 2..5 && fromUrl.all { it.isLetterOrDigit() }) {
            return fromUrl.lowercase()
        }
        return when {
            contentType?.contains("mpegurl", true) == true -> "m3u8"
            contentType?.contains("mp4", true) == true -> "mp4"
            contentType?.contains("flv", true) == true -> "flv"
            contentType?.contains("matroska", true) == true -> "mkv"
            contentType?.contains("mpeg", true) == true -> "mpg"
            contentType?.contains("mp3", true) == true || contentType?.contains("audio/mpeg", true) == true -> "mp3"
            contentType?.contains("audio/mp4", true) == true -> "m4a"
            contentType?.contains("wav", true) == true -> "wav"
            contentType?.contains("aac", true) == true -> "aac"
            else -> "bin"
        }
    }

    fun ensureExtension(name: String, extension: String): String {
        val clean = sanitize(name)
        return if (clean.contains('.') && clean.substringAfterLast('.').length in 2..5) {
            clean
        } else {
            "$clean.$extension"
        }
    }

    /** 简单 XML 转义，用于 SOAP 响应与 DIDL 元数据 */
    fun xmlEscape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    fun xmlUnescape(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
