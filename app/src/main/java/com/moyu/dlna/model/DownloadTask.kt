package com.moyu.dlna.model

data class DownloadTask(
    val id: String,
    val title: String,
    val url: String,
    val status: Status = Status.QUEUED,
    val progress: Int = 0,
    val detail: String = "",
    val outputPath: String? = null,
    val outputUri: String? = null,
    val auto: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    enum class Status {
        QUEUED, DOWNLOADING, MERGING, DONE, FAILED;

        val label: String
            get() = when (this) {
                QUEUED -> "等待中"
                DOWNLOADING -> "下载中"
                MERGING -> "合并转封装中"
                DONE -> "已完成"
                FAILED -> "失败"
            }
    }
}
