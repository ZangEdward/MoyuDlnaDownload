# 墨鱼下载小助手

> 这是送给小苏的专用下载器。

一个把局域网 DLNA 投屏内容保存到本地的 Android 应用。打开 App 会自动启动 DLNA 接收端（伪装成 MediaRenderer），当同一 WiFi 下的其他 App 投屏到「墨鱼下载小助手」时，它会捕获媒体地址，并提供手动下载或自动下载，最后合并、转封装为本地视频/音频文件。

项目原理参考 [lengyuxuan/dlna-download](https://github.com/lengyuxuan/dlna-download)，使用 Kotlin + Jetpack Compose 原生实现。

## 功能特性

- **打开即用**：启动 App 即自动拉起前台服务，进入 DLNA 接收端模式；支持后台常驻与开机自启。
- **DLNA 接收端**：SSDP 多播发现应答（M-SEARCH）与定时 NOTIFY 广播，提供设备描述、AVTransport、RenderingControl、ConnectionManager 等标准 SOAP 端点。
- **捕获投屏地址**：解析 `SetAVTransportURI` 中的 `CurrentURI` 与 DIDL-Lite 元数据，提取标题与媒体地址。
- **手动下载**：一键下载当前投屏的视频或音频。
- **自动下载**：收到投屏即按 URL 去重并自动开始下载。
- **合并转封装**：直链流式下载；HLS/m3u8 自动选择最高码率、分片并发下载并合并，再通过系统 `MediaExtractor` + `MediaMuxer` 无损转封装为 MP4（无需 FFmpeg）。
- **随机设备名**：首次安装生成 `小苏的墨鱼下载器-XXXX` 随机名称，可在设置中修改或重新随机，避免多设备混淆。
- **下载管理**：任务列表实时显示进度、状态，完成后可直接打开成品。
- **深色模式**：界面颜色跟随系统深浅主题，均可读。

## 工作原理

```text
手机 A（投屏端）                 手机 B（墨鱼下载小助手）
     |                                  |
     |--- SSDP M-SEARCH 组播 ---------->|  发现局域网设备
     |<-- SSDP NOTIFY / 应答 ------------|  伪装成 DLNA MediaRenderer
     |                                  |
     |--- SetAVTransportURI(媒体URL) -->|  捕获投屏地址与标题
     |                                  |
     |                                  |--> 手动 / 自动下载
     |                                  |--> 直链下载 或 m3u8 分片合并
     |                                  |--> MediaExtractor + MediaMuxer 转封装
     |                                  |--> 保存到 Download/墨鱼下载小助手/
```

接收端只做协议应答、不真正播放画面，因此部分投屏 App 可能提示「投屏失败」或画面无响应，但**媒体地址的捕获与下载不受影响**。

## 使用方法

1. 安装 APK 并打开，App 会自动启动接收端服务（状态卡片显示「已启动」及本机 IP）。
2. 确保两台设备处于**同一 WiFi / 局域网**。
3. 在另一款 App 中点击投屏，设备列表里选择以「小苏的墨鱼下载器」开头的设备。
4. 投屏后，App 首页会出现当前媒体卡片：
   - 点击「下载」手动保存；
   - 或在设置中打开「自动下载」，收到投屏即自动保存。
5. 在下载列表查看进度，完成后点击即可打开。
6. 若设备名重复或想区分设备，到「设置」修改设备名或点击「随机生成」，然后「重启接收端使设备名生效」。

成品保存位置：`Download/墨鱼下载小助手/`（Android 10+ 通过 MediaStore 写入）。

## 权限说明

| 权限 | 用途 |
|---|---|
| `INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` | 局域网投屏通信、获取本机 IP、监听网络变化 |
| `CHANGE_WIFI_MULTICAST_STATE` | SSDP 多播发现（接收 M-SEARCH、发送 NOTIFY） |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` / `POST_NOTIFICATIONS` | 前台服务保活与状态通知（Android 13+ 需运行时允许通知） |
| `WRITE_EXTERNAL_STORAGE`（仅 Android 9 及以下） | 写入公共下载目录；Android 10+ 使用 MediaStore，无需此权限 |
| `RECEIVE_BOOT_COMPLETED` | 可选的开机自启 |

## 下载 APK

- 每次推送到 `main` 分支后，GitHub Actions 会自动构建并上传 Debug APK，在对应 Run 页面的 Artifacts 中下载：`moyu-dlna-downloader-debug`
- 推送 `v*` 标签会自动发布到 GitHub Releases。
- 构建状态：

  [![Build APK](https://github.com/ZangEdward/MoyuDlnaDownload/actions/workflows/build-apk.yml/badge.svg)](https://github.com/ZangEdward/MoyuDlnaDownload/actions/workflows/build-apk.yml)

## 从源码构建

环境要求：JDK 17、Android SDK Platform 35 / Build Tools 35.0.0（Android Studio 可自动安装）。

Android Studio：直接打开项目根目录，等待 Gradle 同步后运行到设备，或执行 `Build > Generate APK`。

命令行：

```bash
./gradlew --no-daemon assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

GitHub Actions：`.github/workflows/build-apk.yml` 使用 Runner 预装的 Android SDK，在 push / PR / 手动触发时构建。

## 已知限制

- 接收端不真正播放画面，部分投屏 App 会提示「投屏失败」；地址捕获和下载不受影响。
- AES-128 加密的 HLS/m3u8 暂不支持，会给出明确失败提示。
- 依赖投屏 App 通过标准 `SetAVTransportURI` 传递直链；若媒体地址需要鉴权 Cookie 或来自私有协议，可能无法下载。
- 下载速度受源站与局域网状况影响。

## 技术栈

Kotlin · Jetpack Compose · Material 3 · 前台服务 · MulticastSocket(SSDP) · HttpServer(SOAP) · MediaExtractor / MediaMuxer · Gradle Kotlin DSL

## 参考

- [lengyuxuan/dlna-download](https://github.com/lengyuxuan/dlna-download) — 本项目的 DLNA 接收与下载原理来源。

本项目仅用于个人局域网投屏内容的备份与学习，请遵守当地法律法规和版权规定。
