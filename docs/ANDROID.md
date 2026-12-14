# Android

> 2026-12-14 首版落地：同一份 Tauri 2 app，Android 工程、调试 APK 构建、
> SAF 目录/文件选择与保存、安全区/输入法让位、系统返回键都已走通。
> **本页写现状、构建入口和还没验到的地方。** iOS 的对应文档是 [IOS.md](IOS.md)。

Android 不需要另起一套手机端：页面仍是 `apps/gui` 的窄档，
节点仍是嵌在 app 里的同一个 Rust resident，手机不托管会话、终端和对话。
Android 第一阶段能构建调试 APK；签名分发、真机手感与后台策略见「还没验到」。

## 怎么构建

准备（`2026-12-14` 本机验证过的版本）：

- Rust `1.95.0`，并安装目标：
  `rustup target add aarch64-linux-android x86_64-linux-android`
  （要为模拟器出包就装 `x86_64`；真机/aarch64 是 `android:build` 的默认目标）。
- JDK 17（AGP 9.3 的最低要求；在 `JAVA_HOME` 或 `PATH` 里）。
- Android SDK：`platform-tools`、`platforms;android-37.0`（app 的 `compileSdk = 37`）、
  `platforms;android-36`（Tauri 及插件库的 `compileSdk = 36`）、
  `build-tools;37.0.0`、`ndk;29.0.14206865`。`ANDROID_HOME` 指向 SDK，
  `NDK_HOME` 指向 NDK 目录（或让 `ANDROID_HOME/ndk` 里有唯一候选）。
- Node 22.19+。Windows 上用 npm 11+ 安装 `apps/gui`：
  npm 10 无法创建锁文件里 `no-elk` 覆盖的符号链接（Linux/macOS 的 `npm ci` 不受影响）。
- `cargo-tauri` 2.12.4 在 `PATH` 里。Tauri 生成的 Gradle Rust 任务会调用
  `cargo tauri android android-studio-script`；`@tauri-apps/cli` 本身不提供
  `cargo tauri` 子命令。
- Windows 上把仓库放在**不含 `#` 的路径**再构建：Vite 会把路径里的 `#`
  当成 URL 片段，入口 HTML 解析不到。`F:\#Gong\...` 这类目录用 worktree
  或普通拷贝到 `F:\khor-android` 再构建即可，仓库内容与分支不变。
- Windows 还需要允许创建符号链接（设置 → 系统 → 开发者选项 → 开发人员模式，
  或以有 `SeCreateSymbolicLinkPrivilege` 的终端运行）：Tauri 把
  `libkhor_gui.so` 与 `libc++_shared.so` 符号链接进 `jniLibs`，普通用户没有
  这个权限时会在 Rust 库编完后报 `Creation symbolic link is not allowed`。
  Linux/macOS 构建不受这条影响。

```sh
cd apps/gui
npm ci
npm run mobile:static        # 源码契约；现在同时检查 Android（无需 SDK）
npm run android:build        # 调试 APK，aarch64；会先跑 beforeBuildCommand
```

`npm run android:build` 等于：

```sh
npm run tauri -- android build --debug --apk --target aarch64
```

模拟器（x86_64）：

```sh
npm run android:build:x64
```

产物在 `src-tauri/gen/android/app/build/outputs/apk/` 下。
调试包由 Android 调试密钥签名，可直接 `adb install -r`；正式签名和 AAB 尚未接入。

`gen/android` 是 `tauri android init` 生成的工程，**整个进仓库**（见
`apps/gui/.gitignore`），构建留下的 `build/`、`tauri.properties`、
`tauri.settings.gradle` 等由它自己的 `.gitignore` 挡住。不要重跑
`tauri android init`：它会覆盖下面的手改资源。

## 进了仓库的是什么

- `apps/gui/src-tauri/gen/android/`：Gradle 工程（AGP 9.3.1 / Gradle 9.6.1 /
  Kotlin 2.2.10）。`KhorApplication.kt` 在 `attachBaseContext` 里、任何
  Activity/ContentProvider/Rust 启动之前设置进程环境（模拟器实测
  `MainActivity.onCreate` 已经太晚，Rust 会把仓库落到只读的 `/`）；
  `MainActivity.kt` 安装安全区/输入法 insets 监听和系统返回键回调；
  `AndroidManifest.xml` 声明
  网络、相机、通知、振动权限，关闭备份并挂上 `data_extraction_rules.xml`
  排除 `.khor` 身份仓库；`res/` 是 Khor 的图标和主题。
- `scripts/android_icon.py`：从唯一安装图标母图
  `apps/gui/src-tauri/icons/Icon.icon/Assets/app-icon.png` 派生 Android
  legacy/round mipmap、adaptive foreground、背景色与 `mipmap-anydpi-v26`。
  改母图后跑 `npm run android:icons`（在 `apps/gui`）。
- `apps/gui/native-files/android/.../KhorFilesPlugin.kt`：Rust 原生适配器。
  `open` 继续用 FileProvider 把 app 缓存里的原件只读交给 `ACTION_VIEW`；
  新增 `openUrl`（系统浏览器）、`pickFolders`（SAF 目录）、`pickFile`
  （SSH 密钥文件，复制进 app 私有目录）、`saveAs`（`ACTION_CREATE_DOCUMENT`）、
  `vibrate`（触觉）与 `setSystemBars`（状态栏/导航栏图标明暗）。
- `apps/gui/native-files/src/lib.rs`：插件命令的 Rust 包装；
  `apps/gui/src-tauri/src/lib.rs` 的 Android 分支接入 `term_pick_folders`、
  `pick_key_file`、`pick_paths`、`file_handoff_save`、`open_link`、
  `haptic` / `bell_haptic` / `joy_haptic` 与 `set_window_theme`。
- `crates/node/src/tree.rs`：Android 的独占重命名用直接内核 syscall
  （`renameat2` 的 `RENAME_NOREPLACE`；bionic 的 libc 包装到 API 30 才有，
  低于本 app 的 minSdk 24）；不支持的 ABI 拒绝，不退回 precheck + rename。
  没有它，SAF 目录暂存、远端目录落盘和本机重命名都会失败。
- `crates/net/src/atomic.rs`：Android 的 SELinux 禁止 `untrusted_app` 对
  应用数据文件建硬链接，身份密钥和根密钥的原子发布改用
  `renameat2(RENAME_NOREPLACE)`；仍然拒绝覆盖已有身份。
- `crates/fslock`：Rust 标准库的文件锁在 Android 上返回
  “try_lock() not supported”；Android 用 bionic 的 `flock(2)`，其他平台沿用
  std。文档传输状态门、会话行锁、同步块锁与文件移交租约都经过它。
- 前端：`lib/here.ts` 对 Android app 关掉 `pagesHere`（没有内嵌网页）并隐藏
  「借网」；聊天/终端/Markdown 的链接改走系统浏览器，Android 的导航里不
  出现浏览器落点；`lib/viewport.ts` 接 `__khorAndroidInsets`，把系统栏与
  IME inset 折算成 `--safe-top`/`--safe-bottom` 和键盘让位；`App.tsx` 安装
  `__khorAndroidBack`，系统返回先关弹层/菜单/附件面板，再按左缘滑动的
  同一目的地返回；Android 上不再启用页面自己的左缘手势（系统手势已经会
  调回同一个回调）。
- `apps/gui/scripts/check-mobile-static.mjs`：`mobile:static` 新增 Android
  源码契约（manifest 权限与备份规则、环境变量含 TMPDIR、insets/返回键、
  SAF 插件命令、链接路由、Android 独占重命名与文件锁、图标资源）。

## 启动与手机边界

- **数据根**：`KhorApplication.installEnvironment()` 在 `attachBaseContext`
  里设 `HOME` 和 `KHOR_HOME` 到 `filesDir`、`TMPDIR` 到 `cacheDir`（Rust 的
  `temp_dir()` 否则回落到只读的 `/tmp`）、`LANG` 到系统语言、`KHOR_NAME` 到
  机型、`KHOR_ANDROID_ID` 到 `Settings.Secure.ANDROID_ID`。
  Rust 因此照常使用 `Node::root_from_env()`；`Node::root_from_env_default()`
  与 `Node::claim_store_stamp()` 也把 Android 当应用沙箱。
- **身份**：`crates/node/src/hardware.rs` 读取 `KHOR_ANDROID_ID` 再做与
  macOS/Linux/iOS 相同的哈希；`ANDROID_ID` 随应用签名密钥、用户和设备
  变化，不随改设备名变化。
- **系统栏**：`MainActivity` 在 `decorView` 上监听
  `systemBars() | displayCutout()` 与 `ime()`，把 CSS 像素写给
  `window.__khorAndroidInsets`；页面没加载完时延后重推几次。
- **返回**：`OnBackPressedCallback` 先调页面 `__khorAndroidBack()`；页面
  处理了（关闭表层或返回上一级）就留在前台，否则 `moveTaskToBack`。
  没有页面可见表层时不会直接销毁 WebView。
- **通知/相机**：仍用已有的官方 `tauri-plugin-notification` 与
  `tauri-plugin-barcode-scanner`（`capabilities/scan.json` 已含 android）。
  `POST_NOTIFICATIONS`、`CAMERA` 权限由 app manifest 明示。
- **无内嵌网页**：Android 首版不做 `phone_page` 的 Kotlin WebView 实现。
  `open_page` 仍以 `page-needs-desktop` 拒绝；普通超链接交给系统浏览器；
  浏览器落点和机器卡「借网」不出现。需要经某台电脑的 `localhost` 打开的
  内网页，Android 首版不支持。
- **PDF/Office**：Android 没有 iOS Quick Look/PDFKit 的原生呈现；
  PDF 走页面里的 PDF 预览或「用其他应用打开」，Office 走页面渲染/提取或
  外部应用。

## 还没验到 / 首版限制

- **真机与模拟器验收尚未完成**。目前证据是源码契约、Rust/Gradle 编译和
  APK 构建；Android 的相机扫码、系统文件选择器、返回手势、软键盘、
  安全区（挖孔/刘海、手势与三键导航、横屏）、通知权限弹窗、后台恢复、
  触觉和外部应用打开都必须在真机上过一遍。`docs/IOS.md` 真机清单里的
  键盘/相机/安全区项对 Android 同样适用。
- **生命周期**：Android 的 `WindowEvent::Suspended/Resumed` 仍按
  Tauri 成对事件走 `front_worker`。打开 SAF 选择器、系统浏览器或权限弹窗
  会让 Activity 暂停，节点会放掉连接、回来再恢复；持续传输和手机发出的
  推送没有 iOS 那样的后台宽限。需要真机验证后决定是否改成
  `ProcessLifecycleOwner`/前台服务或在暂停上去抖。
- **网络切换**：Android 没有接 `ConnectivityManager.NetworkCallback`；
  切 Wi-Fi/蜂窝后依赖 iroh 自身探测和回前台的恢复，未做主动通知与省电策略。
- **SAF 目录**：先由 Kotlin 复制整棵树到 cache，再由 Rust
  `term_drop_stage_native` 复制到 app 暂存；没有进度/取消 UI，复制阶段没有
  字节/条目上限，最终暂存仍受树传输的 200 MB 限制。大目录会失败或很慢。
  选中后 `tree::rename_new` 的 Android 分支保证最终落盘不覆盖已有名字。
- **保存/分享**：`file_handoff_save` 用 `ACTION_CREATE_DOCUMENT` 让用户选
  保存位置；「用其他应用打开」仍是 FileProvider + `ACTION_VIEW`。
  没有 Android 的系统分享面板路径，也没有 MIME 未知扩展名的应用推荐。
- **通知**：`notify_finished` 仍从 Rust 调通知插件的权限请求，且插件锁定在
  `tauri-plugin-notification 2.4.0`；Android 13+ 首次授权、已授权或被拒绝
  的路径需真机确认，必要时升级插件/改成前端权限流程。
- **签名与分发**：当前只构建调试 APK；没有正式的 keystore、release 签名、
  AAB、Google Play 或 GitHub Release 接入。`docs/RELEASE.md` 的「Android
  安装包尚未接入分发」仍然成立。
- **安全公告**：Tauri 核心仍锁在 `2.11.5`；`GHSA-w28w-mhc8-qvjv` 的修复
  版本是 `2.11.6`。这不只影响 Android，但 Android 首版发布前应一并处理
  并回归。
- **CI**：`npm run mobile:static` 已包含 Android 契约；还没有 Android APK
  的托管 CI job。当前构建证据来自本机 Windows 工具链。

## 验证记录

2026-12-14，Windows 10.0.26100 x86_64；Rust 1.95.0、Node 22.19.0、npm 11.6.2、
JDK 17.0.6、Tauri CLI 2.12.4、Gradle 9.6.1、AGP 9.3.1、Android SDK
`android-37.0`/`android-36`、Build-Tools 37.0.0、NDK 29.0.14206865：

- `npm run mobile:static`：通过（含新增 Android 契约）。
- `npm run build`（`tsc --noEmit` + `vite build`）：通过；在无 `#` 的
  Windows worktree 路径构建。
- Rust：`cargo build --package khor-gui --target aarch64-linux-android --lib`
  通过（36 个既有 warning，无 error）。
- Kotlin/Gradle：`:tauri-plugin-khor-files:compileDebugKotlin` 与
  `assembleUniversalDebug` 通过；产物
  `apps/gui/src-tauri/gen/android/app/build/outputs/apk/universal/debug/app-universal-debug.apk`
  （577,933,586 bytes；SHA-256
  `7050E6AC1B75F2A5DF4C81AD6A1846AB925D0C153E638EC4DE5375B6ECC23221`）。
- APK 检查：`aapt2 dump badging` 为 `io.github.colehank.khor`、versionName
  `0.2.0`、versionCode `2000`、minSdk `24`、targetSdk `37`；权限含
  INTERNET / ACCESS_NETWORK_STATE / CAMERA / POST_NOTIFICATIONS / VIBRATE；
  manifest 中 `allowBackup=false`、`fullBackupContent=false`、
  `dataExtractionRules` 指向排除 `.khor` 的规则、窗口软键盘模式
  `adjustResize`、FileProvider authority 为
  `io.github.colehank.khor.khor.files`。`apksigner verify` 通过
  （APK Signature Scheme v2，Android Debug 证书）。APK 内含
  `lib/arm64-v8a/libkhor_gui.so`、`libc++_shared.so` 及
  `res/xml/data_extraction_rules.xml`。

**本机验证路径说明**：这台 Windows 环境没有开发者模式/符号链接权限，
Tauri CLI 在 Rust 库编完、准备把 `.so` 符号链接进 `jniLibs` 时被
`Creation symbolic link is not allowed` 挡住（见「怎么构建」的 Windows 前提）。
验证时改为等价的两段：Tauri CLI 先完成前端、Rust 库和 `tauri.settings.gradle` /
`tauri.build.gradle.kts` 接线；随后把 `libkhor_gui.so` 与 `libc++_shared.so`
复制进 `jniLibs/arm64-v8a`，用 Gradle 9.6.1 直接执行
`assembleUniversalDebug -PabiList=arm64-v8a -ParchList=arm64 -PtargetList=aarch64`
并跳过再次写符号链接的 `rustBuild*` 任务。因此
`npm run android:build` 的端到端脚本在无开发者模式的 Windows 上并未跑通；
在开启开发者模式的 Windows 或 Linux/macOS 上应直接走 Tauri CLI 的符号链接路径。

**未执行**：真机/模拟器安装与启动、相机扫码、SAF 选择器与另存、通知权限、
软键盘与安全区实际几何、系统返回手势、触觉、切网/后台恢复、外部应用打开。
本机未连接 Android 设备，也未安装模拟器系统镜像。

**宿主机编译检查**：`cargo check --locked -p khor-gui`（Windows 宿主 target）
未完成：本机 rustc 1.95.0 在编译 `winapi`/`windows` 依赖 crate 时以
`STATUS_STACK_BUFFER_OVERRUN` 崩溃，失败发生在进入 `khor-gui` 之前，
不能算作本轮 Rust 改动的回归结果；Android target 的完整编译与 APK 组装已通过。
