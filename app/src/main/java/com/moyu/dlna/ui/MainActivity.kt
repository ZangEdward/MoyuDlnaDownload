package com.moyu.dlna.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.moyu.dlna.Settings
import com.moyu.dlna.download.DownloadEngine
import com.moyu.dlna.dlna.DlnaForegroundService
import com.moyu.dlna.model.CastMedia
import com.moyu.dlna.model.DownloadTask
import com.moyu.dlna.state.AppState
import com.moyu.dlna.ui.theme.MoyuTheme
import com.moyu.dlna.ui.theme.errorColor
import com.moyu.dlna.ui.theme.successColor
import com.moyu.dlna.ui.theme.warningColor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        setContent {
            MoyuTheme {
                MainScreen()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // 必须在 Activity 进入前台后启动前台服务；在 Compose 首次组合（onCreate 阶段）
        // 启动会被 Android 12+ 判定为后台启动并拒绝。
        DlnaForegroundService.start(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val running by AppState.running.collectAsState()
    val address by AppState.address.collectAsState()
    val cast by AppState.cast.collectAsState()
    val tasks by AppState.tasks.collectAsState()
    val message by AppState.message.collectAsState()

    var notificationGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    var storageGranted by remember { mutableStateOf(hasStoragePermission(context)) }
    var autoDownload by remember { mutableStateOf(Settings.autoDownload) }
    var bootStart by remember { mutableStateOf(Settings.bootStart) }
    var deviceName by remember { mutableStateOf(Settings.deviceName) }

    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationGranted = it
    }
    val requestStorage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        storageGranted = it
    }

    LaunchedEffect(Unit) {
        if (!hasNotificationPermission(context)) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!hasStoragePermission(context)) {
            requestStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("墨鱼下载小助手", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("DLNA 投屏接收 · 本地下载", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    IconButton(onClick = { DlnaForegroundService.restart(context) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "重启接收端")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 12.dp, 16.dp, 32.dp)
        ) {
            item {
                StatusCard(
                    running = running,
                    address = address,
                    message = message,
                    onStart = { DlnaForegroundService.start(context) },
                    onRestart = { DlnaForegroundService.restart(context) },
                    onStop = { DlnaForegroundService.stop(context) }
                )
            }

            if (!notificationGranted || !storageGranted) {
                item {
                    PermissionCard(
                        text = if (!notificationGranted) "需要通知权限，用于后台保活与下载提示"
                        else "需要存储权限，用于保存到下载目录（Android 9 及以下）",
                        onGrant = {
                            if (!notificationGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else if (!storageGranted) {
                                requestStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            }
                        }
                    )
                }
            }

            item {
                CastCard(
                    cast = cast,
                    onDownload = { cast?.let { DownloadEngine.enqueue(it, auto = false) } },
                    onCopy = { value ->
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("投屏地址", value))
                        Toast.makeText(context, "地址已复制", Toast.LENGTH_SHORT).show()
                    }
                )
            }

            item {
                SettingsCard(
                    deviceName = deviceName,
                    onDeviceNameChange = {
                        deviceName = it
                        Settings.deviceName = it
                    },
                    onRandomizeName = { deviceName = Settings.regenerateDeviceName() },
                    autoDownload = autoDownload,
                    onAutoDownloadChange = {
                        autoDownload = it
                        Settings.autoDownload = it
                    },
                    bootStart = bootStart,
                    onBootStartChange = {
                        bootStart = it
                        Settings.bootStart = it
                    },
                    onRestart = { DlnaForegroundService.restart(context) }
                )
            }

            item {
                Text(
                    "下载任务",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            if (tasks.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface)
                    ) {
                        Text(
                            "暂无任务。收到投屏后点击“下载并合并到本地”，或打开自动下载。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                items(tasks, key = { it.id }) { task ->
                    TaskItem(task = task, onOpen = { openSavedFile(context, it) })
                }
            }

            item {
                AboutCard()
            }

            item {
                Text(
                    "仅用于个人局域网投屏内容的备份与学习，请遵守当地法律法规和版权规定。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun StatusCard(
    running: Boolean,
    address: String,
    message: String,
    onStart: () -> Unit,
    onRestart: () -> Unit,
    onStop: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(10.dp).background(
                        if (running) successColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                        RoundedCornerShape(50)
                    )
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (running) "接收端运行中" else "接收端未运行",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("设备名：${Settings.deviceName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "服务地址：${address.ifBlank { "尚未启动" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (message.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(14.dp))
            Row {
                if (running) {
                    OutlinedButton(onClick = onRestart, modifier = Modifier.weight(1f)) {
                        Text("重启接收端")
                    }
                    Spacer(Modifier.width(10.dp))
                    OutlinedButton(onClick = onStop, modifier = Modifier.weight(1f)) {
                        Text("停止服务")
                    }
                } else {
                    Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                        Text("启动服务")
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(text: String, onGrant: () -> Unit) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, contentDescription = null, tint = warningColor())
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f))
            TextButton(onClick = onGrant) { Text("去授权") }
        }
    }
}

@Composable
private fun CastCard(cast: CastMedia?, onDownload: () -> Unit, onCopy: (String) -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Cast, contentDescription = null,
                    tint = if (cast != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "当前投屏",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(12.dp))

            if (cast == null) {
                Text(
                    "尚未收到投屏。打开视频或音乐 App，点击投屏按钮，选择「${Settings.deviceName}」即可。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    cast.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val tag = when {
                    cast.isHls -> "HLS 流"
                    cast.isAudio -> "音频"
                    else -> "视频"
                }
                Text(
                    "$tag · ${formatTime(cast.receivedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    cast.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = onDownload, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("下载并合并到本地")
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = { onCopy(cast.url) }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "复制地址")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    deviceName: String,
    onDeviceNameChange: (String) -> Unit,
    onRandomizeName: () -> Unit,
    autoDownload: Boolean,
    onAutoDownloadChange: (Boolean) -> Unit,
    bootStart: Boolean,
    onBootStartChange: (Boolean) -> Unit,
    onRestart: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(
                "设置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = deviceName,
                onValueChange = onDeviceNameChange,
                label = { Text("接收端设备名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    IconButton(onClick = onRandomizeName) {
                        Icon(Icons.Filled.Refresh, contentDescription = "随机生成设备名")
                    }
                }
            )
            Text(
                "投屏时选择这个名字；首次安装已随机生成，避免和其他设备重名。修改后建议重启接收端。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = onRestart) { Text("重启接收端使设备名生效") }
            Spacer(Modifier.height(4.dp))
            ToggleRow(
                title = "自动下载",
                subtitle = "收到投屏后自动开始下载并合并",
                checked = autoDownload,
                onCheckedChange = onAutoDownloadChange
            )
            Spacer(Modifier.height(6.dp))
            ToggleRow(
                title = "开机自启",
                subtitle = "设备重启后自动启动接收端",
                checked = bootStart,
                onCheckedChange = onBootStartChange
            )
        }
    }
}

@Composable
private fun AboutCard() {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "关于",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "这是送给小苏的专用下载器。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "墨鱼下载小助手 · v1.0",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "基于 DLNA MediaRenderer 原理，把局域网投屏的视频/音频保存到本地。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun TaskItem(task: DownloadTask, onOpen: (DownloadTask) -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                StatusChip(task.status)
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { task.progress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline
            )
            Spacer(Modifier.height(8.dp))
            Text(
                task.detail.ifBlank { task.url },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (task.status == DownloadTask.Status.DONE) {
                TextButton(onClick = { onOpen(task) }) { Text("打开文件") }
            }
        }
    }
}

@Composable
private fun StatusChip(status: DownloadTask.Status) {
    val color = when (status) {
        DownloadTask.Status.DONE -> successColor()
        DownloadTask.Status.FAILED -> errorColor()
        else -> MaterialTheme.colorScheme.primary
    }
    Box(
        Modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(status.label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

private fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

private fun hasStoragePermission(context: Context): Boolean =
    Build.VERSION.SDK_INT > Build.VERSION_CODES.P ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestamp))

private fun openSavedFile(context: Context, task: DownloadTask) {
    val uri: Uri? = task.outputUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        ?: task.outputPath?.let { path ->
            runCatching { File(path) }.getOrNull()?.let { file ->
                if (file.exists()) {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                } else null
            }
        }
    if (uri == null) {
        Toast.makeText(context, "文件已不存在", Toast.LENGTH_SHORT).show()
        return
    }
    val extension = (task.outputPath ?: "").substringAfterLast('.', "").lowercase()
    val mime = when (extension) {
        "mp4" -> "video/mp4"
        "m4a", "aac" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "ts" -> "video/mp2t"
        "flv" -> "video/x-flv"
        else -> "*/*"
    }
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "没有可打开该文件的应用", Toast.LENGTH_SHORT).show()
    }
}
