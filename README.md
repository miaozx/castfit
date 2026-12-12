# 雨落投屏 (CastFit)

Android TV 上的 **DLNA 接收端（DMR / MediaRenderer）**：手机视频 App 点「投屏」选择「雨落投屏」，画面自动弹出，可按 85/80/75/70/65/60/55 寸缩放（画面靠底部，四周留黑）。

- 包名：`com.mz.castfit`
- 版本：**3.2-tv**（`versionCode=24`）
- minSdk 21，compileSdk 34
- 目标机型：TCL 85T7M Ultra / Android 14（已实测）

## 最终方案（★ 不需要电脑、不需要悬浮窗）

一次性在 TCL 里把本 App 的 **「应用自动启动」设为允许**：

```
安全卫士（TGuard）→ 权限管理 → 应用自动启动 → 雨落投屏 → 允许
```

> 注意：**每次更新 App 后，TCL 会重置这个设置**，需要重新打开一次。

流程：

```
开机
 ├─ BootReceiver → CastService（前台 Service，mediaPlayback）
 │                   ├─ jUPnP DMR 常驻广播
 │                   └─ ExoPlayer
 └─ 系统绑定 CastLaunchAccessibilityService（无障碍）
        │
        ▼  手机投屏（SetAVTransportURI）
   CastService 准备媒体 → 无障碍服务 startActivity
        ▼
   MainActivity 出现，onStart 挂 Surface → 播放
```

- **手动打开**：单击图标显示等待页，查看电视 IP、发现状态和局域网搜索与回复计数。按返回关闭页面，后台接收继续。
- **开机启动**：BootReceiver 只启动后台服务。若电视固件主动恢复桌面入口，则会显示等待页。
- **从 Aerial 投屏自动弹画面**：无障碍服务在开机时自动绑定，不需要 `SYSTEM_ALERT_WINDOW`、不需要电脑。
- **双击返回**：停止投屏并回 Aerial，Service 不退出。
- 稳定 UDN：按 `ANDROID_ID` 生成，升级后手机不会再看到新设备。

## 关键设计

| 层 | 组件 |
|---|---|
| 发现/控制/传输 | `jUPnP 3.0.5`（AVTransport / RenderingControl / ConnectionManager） |
| 解码 | `Media3/ExoPlayer 1.4.1`（HLS / MP4） |
| 后台常驻 | `CastService`（前台 Service，`mediaPlayback`） |
| 开机 | `BootReceiver`（BOOT_COMPLETED / MY_PACKAGE_REPLACED）→ `CastService` |
| 桌面入口 | `LauncherActivity`（投屏等待页） |
| 后台拉起界面 | `CastLaunchAccessibilityService`（系统绑定，绕过后台启动限制） |
| 播放 UI/Surface | `MainActivity`（非导出、非桌面入口；`onStart` attach，`onStop` detach + 停止） |
| 画面尺寸 | `PlayerController.applySize()`：目标寸/面板寸，靠底部，非 85 寸留 40dp 缝 |
| URL 解析 | 优先 DIDL-Lite 里的视频 `<res>`，避免选到 audio-only 流 |
| 发现速度 | 自建 SSDP 应答器**立即回复** MediaRenderer / DLNA / rootdevice / 三个服务 / ssdp:all（实测首次响应 80–250ms），不等 jUPnP 的随机延迟 |
| 百度网盘 | `pan.baidu.com/share/streaming`、`/api/streaming`，以及任何带 `type=m3u8`/`casttype=m3u8` 的地址都强制按 **HLS** 解析，并带 `User-Agent: pan.baidu.com` + Referer（接口返回 `application/x-mpegURL`，URL 却不带 `.m3u8`） |

## Aerial 桌面闪屏的修复

TCL 不允许把 Aerial 设为默认 HOME（`cmd role` / `set-home-activity` 都被拒绝），所以 Aerial 靠守护接管主页键，和 TCL 桌面会闪。已写入 Aerial 官方适配项：

```json
{"models":["Smart TV Pro"],"filterHomeAlways":true}
```

作用：屏幕亮着时一直拦截主页键，按 Home 不再闪原桌面。**代价（官方说明）**：按住音量键只会走一格。撤销：

```bash
adb shell "am broadcast -a app.orchard.tv.CONFIG -n app.orchard.tv/.guard.ConfigReceiver --es device_profile default"
```

## 构建

```bash
export ANDROID_HOME=$HOME/Android
export ANDROID_SDK_ROOT=$HOME/Android
GRADLE=$HOME/.gradle/wrapper/dists/gradle-8.3-all/6en3ugtfdg5xnpx44z4qbwgas/gradle-8.3/bin/gradle
cd ~/castfit-legacy
$GRADLE assembleDebug
$GRADLE assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`

> release 版当前用 `~/.android/debug.keystore` 签名，便于覆盖安装；正式分发前换独立 keystore。

## 安装到 TCL（adb install 会被固件拒绝）

```bash
adb -s <序列号> reverse tcp:8765 tcp:8765
cd ~/castfit/app/build/outputs/apk/release
python3 -m http.server 8765 --bind 127.0.0.1 &
python3 <tcast-push.py> <电视IP> http://127.0.0.1:8765/app-release.apk com.mz.castfit "雨落投屏" <versionCode> 300
```

电视弹「多屏互动」时按「右 → 同意」。也可用 `uiautomator dump` + `input tap` 自动点同意。

## 使用

1. 电视开机后不用管，Service 后台待命，界面保持 Aerial。
2. 手机视频 App 点「投屏」，选 **「雨落投屏」**。
3. 画面自动弹出，遥控器：
   - `OK`：播放 / 暂停（中央短暂显示小图标）
   - `← / →`：快退 / 快进 **5 秒**
   - `↑ / ↓`：画面尺寸 **85 / 80 / 75 / 70 / 65 / 60 / 55**
   - **连续按两次返回**：停止投屏并回 Aerial，Service 不退出
4. 默认目标 **60 寸**；非 85 寸底部留约 40dp 缝隙，85 寸贴底。
5. 控制层 5 秒无操作自动隐藏，按任意键重新出现。

## 已验证（2026-11-14）

- SSDP 发现、设备描述 `雨落投屏` / `DMR-1.50`，UDN 稳定 `6cccedd9-…`。
- AVTransport / RenderingControl / ConnectionManager 全部可用。
- MP4、HLS（含腾讯视频真实 `ltsyd.qq.com/...m3u8`）均可收到并播放。
- **百度网盘**：`/share/streaming` 和 `/api/streaming?...type=M3U8_AUTO_1080` 都会强制 HLS + `User-Agent: pan.baidu.com`，正常 `PLAYING`（日志：`baidu source: hls`，视频解码器启动）。
- 从 Aerial 首页投屏：Service 自动拉起界面，`PLAYING`、进度推进、视频解码器启动。
- **重启电视**（`SYSTEM_ALERT_WINDOW=default`、没有电脑补授权）：
  - 焦点保持 Aerial，TCL 桌面只启动 `LauncherActivity`，**MainActivity 不出现**
  - `CastService` 自动启动、DMR 广播
  - `CastLaunchAccessibilityService` 自动绑定（日志：`accessibility service connected`）
  - 投屏后自动弹出画面并 `PLAYING`（日志：`started MainActivity via accessibility service`）
- 按 Home：Service 继续运行、DMR 继续广播。
- 发现速度：自建 SSDP 应答器让 MediaRenderer 首次响应约 214ms、DLNA 约 246ms、ssdp:all 约 80ms，手机投屏列表出现更早。
- 尺寸：目标 55 / 面板 85 时 SurfaceView 为 1242×699。

## 已知限制

- **更新 App 后** TCL 会重置「应用自动启动」，需在 安全卫士里重新允许一次。
- **DRM 内容**：Widevine 需额外 DRM 配置；当前按普通 HTTP/HLS 播放。
- **其他私有协议**：不走标准 DLNA 的投屏版本不会出现在接收端列表；百度网盘已通过 HLS 兼容。
- 百度网盘的 `share/streaming` 地址可能需要重新投屏获取新的 `sign/timestamp`，过期会失效。
- **release 签名**：当前为调试签名，正式分发请换独立 keystore。
- Aerial 的 `filterHomeAlways` 会让“按住音量只走一格”；可随时按上面的命令撤销。

## 备用方案（未启用）

使用 `scripts/keep-overlay.sh` 前，请设置环境变量 `ANDROID_SERIAL`，或将电视的 ADB 序列号写入本地文件 `scripts/.tv-serial`。

`scripts/keep-overlay.sh` 可在电脑上每 5 秒检查并把 `SYSTEM_ALERT_WINDOW` 补回 `allow`，仅在没有 TCL 自动启动权限时作为后备；当前不需要。

## 目录

```
castfit/
├── scripts/keep-overlay.sh                    # 备用：电脑补悬浮窗权限
├── app/src/main/java/com/mz/castfit/
│   ├── CastService.java                       # 前台常驻（UPnP + 播放器）
│   ├── BootReceiver.java                      # 开机/升级启动 Service
│   ├── CastLaunchAccessibilityService.java    # 无障碍：后台拉起播放界面
│   ├── LauncherActivity.java                  # 手动打开的投屏等待页
│   ├── MainActivity.java                      # 播放 UI + Surface（非导出）
│   ├── PlayerController.java                  # ExoPlayer、尺寸、URL 解析
│   ├── UpnpManager.java                       # jUPnP 绑定 + DMR 注册
│   ├── DmrDeviceFactory.java                  # MediaRenderer（稳定 UDN）
│   ├── DlnaSsdpResponder.java                 # DLNA device type 广播
│   ├── BootActivity.java                      # 可选开机跳板（未使用）
│   ├── avt/AVTransportServiceImpl.java
│   ├── rcs/RenderingControlServiceImpl.java
│   └── cm/ConnectionManagerServiceImpl.java
└── app/src/main/res/…                         # 小女孩图标、banner、底部渐变、细进度条
```
