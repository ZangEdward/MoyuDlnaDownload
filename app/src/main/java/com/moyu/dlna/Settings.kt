package com.moyu.dlna

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

object Settings {

    private const val FILE_NAME = "moyu_settings"
    private const val KEY_AUTO_DOWNLOAD = "auto_download"
    private const val KEY_BOOT_START = "boot_start"
    private const val KEY_DEVICE_NAME = "device_name"
    private const val KEY_UUID = "device_uuid"

    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        if (::sp.isInitialized) return
        sp = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        if (sp.getString(KEY_UUID, null).isNullOrBlank()) {
            val uuid = "uuid:" + UUID.randomUUID().toString().replace("-", "")
            sp.edit().putString(KEY_UUID, uuid).apply()
        }
    }

    private fun edit(block: SharedPreferences.Editor.() -> Unit) {
        sp.edit().apply(block).apply()
    }

    var autoDownload: Boolean
        get() = sp.getBoolean(KEY_AUTO_DOWNLOAD, false)
        set(value) = edit { putBoolean(KEY_AUTO_DOWNLOAD, value) }

    var bootStart: Boolean
        get() = sp.getBoolean(KEY_BOOT_START, false)
        set(value) = edit { putBoolean(KEY_BOOT_START, value) }

    var deviceName: String
        get() = sp.getString(KEY_DEVICE_NAME, "墨鱼下载小助手") ?: "墨鱼下载小助手"
        set(value) = edit { putString(KEY_DEVICE_NAME, value.trim().ifBlank { "墨鱼下载小助手" }) }

    val uuid: String
        get() = sp.getString(KEY_UUID, null) ?: "uuid:00000000000000000000000000000000"
}
