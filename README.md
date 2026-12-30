# Ferry Android

Ferry 文件传输功能的 Android 客户端，从 rustyfiles PC 端 Ferry 模块移植，与 rustyfiles PC 端协议互通（`rustyfiles-nearby/1`）。

- 局域网 mDNS 发现，QUIC + TLS 1.3 双向认证点对点传输
- 包名 `com.ferry.transfer`，minSdk 26，targetSdk 35
- 版本 `0.3.0`（versionCode 4）

## 功能

- 附近设备：mDNS 发现，按已配对 / 未配对分组，已配对按最近传输时间倒序，显示设备 IP
- 配对与可见性：6 位配对码；可见性支持无人 / 仅受信任设备 / 所有人（10 分钟）
- 发送：图片视频选择器（日期倒序、预览播放、多选）、文件 / 文件夹选择器（预览、多选、整目录）、拍照、文本、剪贴板转 TXT；发送前待发送清单确认
- 接收：手动确认或已配对设备自动接收，临时文件校验后原子落盘，可配置接收目录
- 历史记录：上传 / 下载 Tab、日期倒序、查看文件、重发、删除记录可同时删除本地文件
- 测速：上行 / 下行吞吐、RTT、带宽估算，弹窗展示
- 缓存管理：私有缓存统计与清理
- 系统分享：可从相册、文件管理器等其它 App 分享单个/多个文件或文本，复制到缓存后选择已配对设备并进入发送前确认
- 版本更新：GitHub Releases API 检测新版本、APK 下载与进度显示、调起系统安装器
- 后台：`connectedDevice` 前台服务、`START_STICKY`；仅传输中持有 CPU / Wi-Fi 锁；电池白名单跳转、开机自启开关

## 技术栈

- Kotlin 2.0.21、Jetpack Compose（Material 3）、Coroutines / StateFlow
- Rust `ferry-core`：tokio、quinn 0.11、rustls 0.23（ring）、rcgen、mdns-sd、blake3，JNI 桥接
- 证书与设备身份保存在应用私有目录；设备 ID 为证书指纹前 20 位十六进制

## 目录

```text
ferry-android/
├─ app/                         Android 模块
│  ├─ build.gradle.kts
│  ├─ proguard-rules.pro
│  └─ src/main/
│     ├─ AndroidManifest.xml
│     ├─ java/com/ferry/transfer/
│     │  ├─ core/               状态、设置、历史、JNI 桥
│     │  ├─ data/               数据模型
│     │  ├─ platform/           文件、媒体、通知、缓存、电源锁
│     │  ├─ service/            前台服务、通知动作、开机广播
│     │  └─ ui/                 Compose 页面与组件
│     ├─ jniLibs/               libferry_core.so（arm64-v8a / x86_64）
│     └─ res/
├─ rust/ferry-core/             Rust 传输核心
├─ gradle/                      Gradle Wrapper
├─ build.gradle.kts / settings.gradle.kts / gradle.properties
└─ README.md
```

## 构建

环境：JDK 17、Android SDK 35、Gradle 8.11.1 Wrapper；重编 Rust 需 Rust（edition 2024）、Android NDK、`cargo-ndk`。

1. 创建 `local.properties`（已忽略）：

   ```properties
   sdk.dir=/path/to/Android/Sdk
   ```

2. Debug（`arm64-v8a` + `x86_64`）：

   ```bash
   ./gradlew :app:assembleDebug
   ```

   产物：`app/build/outputs/apk/debug/app-debug.apk`

3. Release（R8 + 资源压缩，仅 `arm64-v8a`）：

   ```bash
   ./gradlew :app:assembleRelease
   ```

   产物：`app/build/outputs/apk/release/app-release.apk`

   本地签名配置放在根目录 `keystore.properties`（已忽略）：`storeFile / storePassword / keyAlias / keyPassword`。CI 使用同名环境变量 `KEYSTORE_FILE / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD` 与 Secrets `KEYSTORE_BASE64`。

### 重新编译 Rust 核心

仓库包含预编译 `.so`，仅修改 `rust/ferry-core` 后需要重建：

```bash
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk
cd rust/ferry-core
cargo ndk -t arm64-v8a -t x86_64 -o ../../app/src/main/jniLibs build --release
```

测试：

```bash
cd rust/ferry-core
cargo test
```

## 权限

| 权限 | 用途 |
|---|---|
| `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE` | 发现、传输、读取链路信息 |
| `CHANGE_WIFI_MULTICAST_STATE` | 后台接收 mDNS 组播 |
| `WAKE_LOCK` | 传输期间保持 CPU 唤醒 |
| `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CONNECTED_DEVICE` | 前台服务常驻 |
| `POST_NOTIFICATIONS` | 常驻通知、接收与配对通知 |
| `MANAGE_EXTERNAL_STORAGE`、`READ/WRITE_EXTERNAL_STORAGE`（旧版本） | 浏览发送公共目录文件、保存接收文件 |
| `READ_MEDIA_IMAGES`、`READ_MEDIA_VIDEO` | 读取图片 / 视频 |
| `RECEIVE_BOOT_COMPLETED` | 开机自启 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 跳转电池优化白名单设置 |
| `REQUEST_INSTALL_PACKAGES` | 安装下载的更新 APK |

## 数据

- 不收集或上传数据，无统计与广告组件
- 设备信息、证书、配对表、历史记录保存在应用私有目录
- 缓存文件仅位于私有 cache 目录，卸载后清除
- 接收文件保存到配置的接收目录

## 许可证

MIT License，与原 PC 端 rustyfiles 项目一致。见 `LICENSE`（Copyright (c) 2026 Özer Güzel (gelenmedya)）。