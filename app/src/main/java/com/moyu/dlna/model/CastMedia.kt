package com.moyu.dlna.model

data class CastMedia(
    val id: String,
    val title: String,
    val url: String,
    val protocolInfo: String = "",
    val metaData: String = "",
    val receivedAt: Long = System.currentTimeMillis(),
    val isAutoTarget: Boolean = false
) {
    val isHls: Boolean
        get() {
            val u = url.substringBefore('?').lowercase()
            return u.endsWith(".m3u8") || protocolInfo.contains("mpegurl", ignoreCase = true)
        }

    val isAudio: Boolean
        get() = protocolInfo.contains("audio/", ignoreCase = true)
}
