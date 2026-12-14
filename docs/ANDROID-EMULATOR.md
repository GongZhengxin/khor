# Android 模拟器验收记录

> 2026-12-15。本文记录在 Windows 主机上用 Android Emulator 实际安装、
> 启动并操作 Khor 的过程与结果；构建前提仍见 [ANDROID.md](ANDROID.md)。
> 模拟器通过不等于真机全部通过；未验证项集中在文末。

## 环境

- 主机：Windows 10.0.26100 x86_64；Android Emulator `37.3.10`；
  WHPX 加速（`emulator -accel-check`：`WHPX(10.0.26100) is installed and usable`）。
- 镜像：`system-images;android-36;google_apis;x86_64`（`x86_64-36_r07`，
  Android 16 / API 36）。
- AVD：`khor-api36`，设备模板 Pixel 7（1080×2400，420 dpi），
  数据分区 6 GB；启动命令：

  ```powershell
  emulator -avd khor-api36 -accel on -gpu auto `
    -no-snapshot -no-boot-anim -no-audio -cores 4 -memory 4096
  ```

- 模拟器首次启动用 `-no-snapshot`；确认 `adb devices` 出现
  `emulator-5554` 且 `getprop sys.boot_completed` 为 `1`。
- 本机 `sdkmanager` 直连下载系统镜像过慢，最终把同一官方
  `x86_64-36_r07` 镜像分片下载、解压到 SDK 目录；`emulator` 由
  `sdkmanager` 安装。标准环境直接执行：

  ```powershell
  sdkmanager --sdk_root=$env:ANDROID_HOME `
    "emulator" "system-images;android-36;google_apis;x86_64"
  ```

## 构建与安装

`x86_64` 调试包：

```powershell
cd apps/gui
npm ci
npm run android:build:x64
```

本机没有 Windows 开发者模式/符号链接权限，Tauri CLI 在 Rust 库编完后仍会
卡在 `.so` 符号链接；验收用的 APK 按 [ANDROID.md](ANDROID.md)「本机验证
路径说明」用 Tauri CLI 生成接线 + 手工复制 `libkhor_gui.so`/
`libc++_shared.so` + Gradle `assembleUniversalDebug` 组装。为了在模拟器上
快速装卸，测试包对 `libkhor_gui.so` 做了 `llvm-strip --strip-all`
（只去掉符号/调试信息；JNI 导出符号仍在 `.dynsym`）。正式构建不应依赖
这个剥离步骤。

```powershell
adb -s emulator-5554 install -r app-universal-debug.apk
adb -s emulator-5554 shell am start -W \
  -n io.github.colehank.khor/.MainActivity
```

调试 WebView 可打开 CDP：`adb forward tcp:9222
localabstract:webview_devtools_remote_<pid>` 后访问
`http://127.0.0.1:9222/json`。截图必须先在设备上 `screencap -p` 再
`adb pull`（PowerShell 直接重定向二进制会损坏 PNG）。

## 已跑通的场景

以下都在 API 36 x86_64 模拟器、绑定宿主机上的隔离节点 `host-lab`
（`KHOR_HOME=F:\khor-host\home`，`khor serve`）时完成：

| 场景 | 实际操作与结果 |
|---|---|
| 冷启动/主界面 | 装卸 APK 后冷启动成功；Sessions 列表、底部五栏、字体与安全区正常渲染。 |
| 配对与同步 | 手机从 Machines → New → Khor Host → Join network，经相机权限（模拟器无可用预览）切到手工接线；粘贴 `khor invite` 的 ticket 后加入 `host-lab`，宿主机 `khor devices` 看到手机，手机 Machines 显示 `host-lab` 为 Direct，`sync_now` 正常。 |
| 远程终端 | 宿主机 `khor open -d --title lab-shell -- cmd.exe` 建会话；手机同步后打开 `lab-shell`，终端显示 PowerShell/CMD 提示符，输入 `echo ...` 并收到回显。 |
| 软键盘/安全区 | 点终端输入区后系统键盘出现；页面 `data-keyboard`、`--app-h` 生效，工具栏抬到键盘上方；返回键先收键盘，页面恢复，再返回回到上一级。 |
| 系统返回 | 在机器/设置/配对弹层中返回先关表层；根列表返回调用 `moveTaskToBack`，前台切回桌面；曾修掉隐藏 `<dialog data-state="closed">` 吞返回的缺陷。 |
| SAF 目录 | 直接调用 `term_pick_folders` 打开系统目录选择器，选 Download/khor-test/folder 并 ALLOW；Rust 暂存目录中 `a.txt`/`b.txt` 内容完整，Kotlin cache 批次被清理。 |
| SAF 单文件 | `pick_key_file` 选择 Download/khor-test/sshkey.txt；文件复制到 `files/khor-imports/<uuid>/sshkey.txt`。 |
| 导出另存 | `file_export_begin/append/finish` 生成 30 字节文件，`file_handoff_save` 打开 `ACTION_CREATE_DOCUMENT`，保存到 Download/khor-test/khor-export.txt，内容一致。 |
| 打开原件 | 对同一 ready id 调 `file_handoff_open` 返回成功，弹出系统解析器（ResolverActivity）；模拟器镜像没有默认文本查看器。 |
| 外部浏览器 | `open_link` 打开 `https://example.com` 落到系统 Chrome。 |
| 通知 | 新装后首次 `notify_finished` 弹 Android 13+ 通知权限：允许后通知实际出现在通知栏；拒绝后无通知、Promise 正常返回；第二次调用在权限已授予时可立即发布。 |
| 通知权限期间不冻结 | 权限弹窗显示时页面仍可执行 CDP 脚本（如 `1+1`），日志只有 `system UI still using this app; keep the resident awake`，没有 `Suspended`；允许后通知真实发布。 |
| 系统选择器/权限弹窗不误休眠 | SAF 目录选择器打开期间日志同样只有 `system UI still using this app; keep the resident awake`；取消返回后恢复。去 Chrome 仍正常打印 `Background ... Suspend`，回 app 打印 `Foreground ... Resume`，且新 Tauri 不再出现旧的 `android context was not initialized` 日志。 |
| 网络切换回调 | 飞行模式切换时 `KhorNetwork` 打印 `default network changed: 2 -> 0` / `0 -> 2`，JNI 侧打印 `khor android network: usable=false/true`；stripped `.so` 的 `.dynsym` 仍导出 `Java_cloud_khor_files_KhorFilesPlugin_nativeNetworkChanged`。 |
| 内容标签文件锁 | 直接调用 `tabs_open`（kind=content）和 `tabs_list` 成功；说明 Android 上 `tabs.rs` 的 `lock`/`unlock` 已走 `flock`，不再报 `try_lock() not supported`。 |
| 返回表层判定 | DOM 注入被动通知（`role=dialog data-notice-island`）、`data-state=closed` 对话框、忙的附件面板后 `__khorAndroidBack()` 均返回 `false`；注入图片标注层返回 `true`。 |
| 文件投递 | 宿主机 `khor drop --on <手机名> <file>` 把文件放到手机 `files/khor-drop/`，文件大小一致。 |

## 模拟器暴露并修掉的 Android 差异

这些不是编译问题，而是 Android 真机约束，已在模拟器上复现并验证修复：

1. **Rust 启动早于 `MainActivity.onCreate` 的环境安装**：首启 session list
   报只读文件系统，仓库落到 `/`。环境安装移到
   `KhorApplication.attachBaseContext`，并设置 `HOME`、`KHOR_HOME`、
   `TMPDIR`、`LANG`、`KHOR_NAME`、`KHOR_ANDROID_ID`。
2. **SELinux 拒绝应用数据文件硬链接**：`identity.key` 发布失败。身份密钥与
   根密钥在 Android 改用 `renameat2(RENAME_NOREPLACE)`；不再依赖
   `std::fs::hard_link`。
3. **Rust 标准库文件锁在 Android 不支持**：`try_lock() not supported`
   使会话列表/同步/文件租约失败。新增 `crates/fslock`，Android 走
   `flock(2)`，并迁移文档传输状态、会话行锁、同步、handoff、内容标签
   （`tabs.rs` 含 `unlock`）、chat、recognition、A2A、runtime/update
   等生产文件锁；便携取消标记的 hard_link 也换成 Android 复制 + 独占
   rename。
4. **隐藏弹层吞系统返回**：关闭的 `<dialog>` 仍在 DOM，按返回不会退后台。
   返回/Escape 只把有布局矩形的表层当成打开。
5. **通知权限同步命令冻结 WebView**：首次权限弹窗期间页面脚本无法执行。
   `notify_finished` 改为 async + `off_main`，并升级
   `tauri-plugin-notification 2.8.1`。
6. **系统选择器/权限弹窗误触发节点挂起**：SAF/另存/通知权限往返期间
   Activity 会暂停。Rust `AndroidSystemUiGuard` 在这类系统 UI 期间不把
   Suspended 转成后台，并且只把真正发过的 Background 与后续 Resumed
   配对；真正去浏览器/Home 仍然挂起。
7. **Android 网络切换无主动通知**：新增 `ConnectivityManager` 默认网络
   监听，JNI 通知 resident 的 `mobile_network_changed` 并重连。
8. **Tauri 安全版本**：升级到 `tauri 2.12.7`、
   `tauri-plugin-notification 2.8.1`、`@tauri-apps/api 2.12.5`，覆盖
   `GHSA-w28w-mhc8-qvjv` 修复版本；升级后旧日志里的
   `ndk-context ... android context was not initialized` 不再出现。

## 调试备注

- 反复卸载重装会为每次安装生成新的节点身份；测试宿主机上会留下同名
  `Down` 旧设备，重装后需要重新配对。这是身份密钥不落备份的设计结果，
  不是配对残留 bug。
- 模拟器的相机预览是黑屏；只验证了相机权限和扫码页挂载，没有可扫的
  画面。若需要，可用「Photos」入口配一张二维码图片验证图片识别路径。

## 还没在模拟器/真机过完

- 真实相机扫码（模拟器没有可用的相机画面；只验证了权限弹窗和扫码入口）。
- 真实 arm64 设备安装、启动和手感；API 37 行为、16 KB page size。
  arm64 APK 在 x86_64 模拟器的 ARM 翻译层里只到达 UI，resident 报
  `serve did not start: Read-only file system`，原生 arm64 运行未验证。
- 中文输入法组字、刘海/挖孔几何、横屏、三键/手势导航矩阵。
- 切 Wi-Fi/蜂窝/飞行模式后的重新入网时长、后台期间网络变化的补报时机。
- 通知点击回会话、拒绝后再次请求、通知渠道/声音设置。
- 大目录 SAF 的进度/取消/低磁盘行为；Android 没有系统分享面板；内嵌网页
  与借网仍是完整迁移的主要缺口。
- `adjustResize` 与原生 IME 在旧 WebView 上是否可能重复扣减键盘高度、
  横屏左右安全区变量、本应用发起的相机权限弹窗不在 `AndroidSystemUiGuard`
  范围内、旧内核/文件系统不支持 `renameat2(RENAME_NOREPLACE)` 时的身份
  创建，仍需 API 24–29/真机验证。

模拟器证据（截图、UI XML、APK、日志）保存在仓库外的
`F:\#Gong\#AI4S\khor\artifacts\android\`；最终交付记录在
[ANDROID.md](ANDROID.md) 的「验证记录」。
