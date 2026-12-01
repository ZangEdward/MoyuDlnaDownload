package com.moyu.dlna

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale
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
        if (sp.getString(KEY_DEVICE_NAME, null).isNullOrBlank()) {
            sp.edit().putString(KEY_DEVICE_NAME, generateDeviceName()).apply()
        }
    }

    private fun generateDeviceName(): String {
        val suffix = UUID.randomUUID().toString().replace("-", "").take(4).uppercase(Locale.ROOT)
        return "小苏的墨鱼下载器-$suffix"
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
        get() = sp.getString(KEY_DEVICE_NAME, null)?.takeIf { it.isNotBlank() } ?: generateDeviceName()
        set(value) {
            val name = value.trim().ifBlank { generateDeviceName() }
            edit { putString(KEY_DEVICE_NAME, name) }
        }

    fun regenerateDeviceName(): String {
        val name = generateDeviceName()
        deviceName = name
        return name
    }

    val uuid: String
        get() = sp.getString(KEY_UUID, null) ?: "uuid:00000000000000000000000000000000"
}
