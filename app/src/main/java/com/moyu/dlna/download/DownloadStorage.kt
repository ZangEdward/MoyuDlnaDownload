package com.moyu.dlna.download

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.io.File

object DownloadStorage {

    const val PUBLIC_FOLDER = "墨鱼下载小助手"

    data class SavedFile(val path: String, val uri: Uri?)

    /** 下载过程中的临时工作目录，不需要任何存储权限 */
    fun workDir(context: Context): File {
        val base = context.getExternalFilesDir("Downloads") ?: context.cacheDir
        return File(base, "work").apply { mkdirs() }
    }

    /** 把成品放进系统下载目录；Android 10+ 用 MediaStore，低版本用公共目录 */
    fun saveToPublic(context: Context, source: File, displayName: String): SavedFile {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeOf(displayName))
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}/${PUBLIC_FOLDER}"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return SavedFile(source.absolutePath, null)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    source.inputStream().use { it.copyTo(out, 256 * 1024) }
                } ?: run {
                    context.contentResolver.delete(uri, null, null)
                    return SavedFile(source.absolutePath, null)
                }
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                context.contentResolver.update(uri, done, null, null)
                source.delete()
                return SavedFile("Download/$PUBLIC_FOLDER/$displayName", uri)
            } catch (_: Exception) {
                return SavedFile(source.absolutePath, null)
            }
        }

        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return SavedFile(source.absolutePath, null)

        return try {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                PUBLIC_FOLDER
            ).apply { mkdirs() }
            val target = File(dir, displayName)
            source.copyTo(target, overwrite = true)
            source.delete()
            SavedFile(target.absolutePath, Uri.fromFile(target))
        } catch (_: Exception) {
            SavedFile(source.absolutePath, null)
        }
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4" -> "video/mp4"
        "m4a", "aac" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "mkv" -> "video/x-matroska"
        "flv" -> "video/x-flv"
        "ts" -> "video/mp2t"
        else -> "application/octet-stream"
    }
}
