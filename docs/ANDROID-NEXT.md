# Android 下一阶段计划

> 2026-12-15。模拟器首版验收（[ANDROID-EMULATOR.md](ANDROID-EMULATOR.md)）
> 已完成；本文记录**完整迁移 / 真机可用**还缺的工作与优先级。
> 构建和当前限制见 [ANDROID.md](ANDROID.md)。

## 已完成到哪

- x86_64 API 36 模拟器跑通：主界面、配对/同步、远程终端、SAF 目录与单文件、
  导出另存、FileProvider 打开、系统浏览器、通知允许/拒绝、键盘/安全区、
  系统返回、网络回调与系统 UI 生命周期保护。
- Android 启动/运行必需的三类系统差异已处理：Application 级环境安装、
  SELinux 禁 hard_link 的原子发布、Rust 标准库文件锁缺失（`flock`）。
- Tauri 安全版本升级到 2.12.7；通知插件 2.8.1；NPM API 对齐 2.12。

## P0：真机与可分发基线

1. **真实 arm64 设备验收**：目前 arm64 只有构建/签名证据；在 x86_64 模拟器
   ARM 翻译层仅起 UI，resident 报 `serve did not start: Read-only file
   system`。需要一台 API 34–37 的真机跑配对、终端、SAF、通知、键盘、
   返回、切网，并记录设备型号/系统版本/WebView 版本/APK 哈希。
2. **release 签名与升级测试**：生成/保管正式 keystore，在 Gradle 接入
   release signing config；构建 arm64 release APK（以及 AAB），验证同签名
   升级保留身份、R8 后 Kotlin 插件/JNI 方法不被裁掉（`@Keep`）。
3. **Android CI**：Linux runner 上 `npm ci`、`mobile:static`、Gradle
   `assembleUniversalDebug`（arm64 + x86_64）、`apksigner verify`；
   第二阶段在 KVM runner 上跑模拟器 smoke 并归档截图/logcat。当前只有
   Windows 本机手工验证。
4. **API 37 / 16 KB page size**：用 API 37 镜像或真机验证 targetSdk 37；
   `zipalign -c -P 16`、NDK `llvm-readelf` 检查 `.so` 对齐。

## P1：手机可靠性补完

1. **SAF 大目录预算**：Kotlin 复制树期间按实际字节、条目数、深度限制并
   上报失败；与 Rust 的 200 MB / 20,000 条目 / 深度 64 对齐；加取消/低磁盘
   处理，避免先无限复制再让 Rust 拒绝。
2. **系统分享**：给原件增加 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`
   (`ClipData` 只读 URI)，与「打开」「另存」保持三个独立语义。
3. **file:// 终端链接**：`openSystemFileUri` 现在直接进 `open_link`，Android
   会抛 FileUriExposedException；应在 app 可读路径上映射到 FileProvider
   content URI，或回去走远程路径的预览路径。
4. **相机权限与生命周期**：barcode-scanner 插件自行请求 CAMERA 权限，
   未纳入 `AndroidSystemUiGuard`；扫码权限弹窗仍可能误挂起 resident。
   若后台传输成为需求，再评估仅传输期间启动的 dataSync 前台服务与
   `push_grace` 等价宽限。
5. **旧系统矩阵**：API 24–29 的 `adjustResize`/IME 是否重复扣高、横屏
   left/right 安全区、`renameat2(RENAME_NOREPLACE)` 在旧内核/F2FS 的
   可用性；不支持时给身份创建一个安全降级，而不是失败。
6. **通知**：权限引导页（拒绝后的再次请求策略）、通知点击回会话、
   渠道/声音、免打扰下的表现。

## P2：内嵌网页/借网（完整迁移最大缺口）

Android 现在 `pagesHere=false`：`open_page` 拒绝，链接交给系统浏览器，
机器卡「借网」隐藏。完整迁移需要真正移植 `phone_page` 的语义，而不是
把 iframe 或 `shouldInterceptRequest` 当透明代理。

**硬约束**：AndroidX `ProxyController` 的代理设置是应用内 WebView 全局的，
不能让每个浏览标签拥有独立出口，也不能影响 Tauri 主 WebView 的 IPC。
必须先做架构验证：

- 方案 A（同进程、单出口）：所有网页共用一个出口；切出口时销毁并重建
  页面，产品上明确接受的限制。验证主界面/IPC 不受影响、localStorage/
  Cookie 不跨出口、页面几何与返回/键盘协调。
- 方案 B（独立浏览进程）：代理只作用于浏览进程；验证跨进程视图嵌入、
  输入/IME/无障碍、生命周期、独立 WebView 数据目录。不能把跨进程 View
  直接 `addView`。
- 验证样例：两台机器同名域名和同端口 localhost 返回不同内容；HTTP/HTTPS/
  POST/重定向/WS/WSS；页面后台连接时切出口；Cookie 不串；关闭标签/
  Activity 重建后租约释放。
- 通过前不恢复 `pagesHere`。页面桥只允许必要消息，校验来源/main frame/
  tab 代次；外部页面不得注入 Tauri 通用 IPC。

实现建议：独立 `native-pages` Tauri 插件（Kotlin WebView + Rust tab
生命周期/borrow_web/代理租约），与 `native-files` 分工；几何、返回、
sheet/deck、下载/上传、弹窗事件按 iOS `phone_page` 行为对齐。

## P3：分发

- AAB / Play 或 GitHub Release 侧载渠道；版本号与 `versionName` 在
  release 标签上的门禁；崩溃/日志收集；隐私与权限说明。
- 与 iOS 一样，手机端不托管本地会话/终端；保持这一边界。
