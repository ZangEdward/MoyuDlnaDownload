package com.moyu.dlna.download

import java.net.URL

object M3u8Parser {

    data class Variant(val bandwidth: Int, val url: String)

    data class Playlist(
        val isMaster: Boolean,
        val variants: List<Variant>,
        val segments: List<String>,
        val encrypted: Boolean
    )

    fun resolve(base: String, reference: String): String = try {
        URL(URL(base), reference).toString()
    } catch (_: Exception) {
        reference
    }

    fun parse(text: String, baseUrl: String): Playlist {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val variants = mutableListOf<Variant>()
        val segments = mutableListOf<String>()
        var encrypted = false
        var pendingBandwidth: Int? = null
        var pendingSegment = false

        lines.forEach { line ->
            when {
                line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) -> {
                    pendingBandwidth = Regex("BANDWIDTH\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE)
                        .find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                }

                line.startsWith("#EXT-X-KEY", ignoreCase = true) -> {
                    if (line.contains("METHOD=AES-128", ignoreCase = true)) encrypted = true
                }

                line.startsWith("#EXT-X-MAP", ignoreCase = true) -> {
                    val uri = Regex("URI\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                        .find(line)?.groupValues?.get(1)
                    if (!uri.isNullOrBlank()) segments.add(resolve(baseUrl, uri))
                }

                line.startsWith("#EXTINF", ignoreCase = true) -> pendingSegment = true

                !line.startsWith("#") -> {
                    val bandwidth = pendingBandwidth
                    when {
                        bandwidth != null -> {
                            variants.add(Variant(bandwidth, resolve(baseUrl, line)))
                            pendingBandwidth = null
                        }
                        pendingSegment || looksLikeSegment(line) -> {
                            segments.add(resolve(baseUrl, line))
                            pendingSegment = false
                        }
                    }
                }
            }
        }

        return Playlist(
            isMaster = variants.isNotEmpty(),
            variants = variants,
            segments = segments.distinct(),
            encrypted = encrypted
        )
    }

    private fun looksLikeSegment(line: String): Boolean {
        val path = line.substringBefore('?').lowercase()
        return path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".mp4")
    }
}
