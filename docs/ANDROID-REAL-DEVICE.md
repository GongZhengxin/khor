# Android / HarmonyOS 真机验收记录

> 2026-12-15 起记录真实设备测试。手机为 HUAWEI EBG-AN00（HarmonyOS 4.2.0）。
> 当前状态：**debug arm64 已安装并冷启动，页面已渲染，已与 `host-lab`
> 配对；尚未做功能验收，未修改系统设置。**

## 首次安装与配对（2026-12-15）

- 安装包：`khor-android-debug-arm64.apk`（SHA-256 `058D0D66…`，Debug
  keystore 签名），`firstInstallTime=2026-12-15 14:05:15`，versionName
  `0.2.0`（`pm list packages` 之前无 Khor）。
- 华为安装流程：系统「风险提示」→「继续安装」→ AppGallery 风险页
  （勾选“已了解…风险”）→ 出现 HMS“找回密码/设置新密码”界面；**未输入、
  未修改账号，按返回退出**，安装最终成功（`adb install` 返回 Success）。
- 冷启动：`am start -W` 报告冷启动成功，耗时约 0.55–0.58 s；
  `KhorApplication` 安装 env：home=`/data/user/0/io.github.colehank.khor/files`、
  tmp=`…/cache`、lang=`zh_Hans_CN`、model=`EBG-AN00`；
  `WebViewFactory` 加载 `com.huawei.webview 114.0.5.302`；
  `khor app ui` 加载 `index-Btn4QJVe.js`。日志只有既有的
  `khor: cannot ask the window about full screen` 控制台提示。
- 界面：中文界面正常渲染，**未出现 WebView 更新提示页**；Screenshot：
  `01-huawei-debug-launch.png`（会话页）与 `02-huawei-paired.png`
  （机器页，`host-lab` 已列出）。CDP 可用，`document.body.innerText`
  读到“会话/khor/子会话/空闲/…”等中文文案。
- 配对：从手机「机器 → 新建 → Khor 主机 → 加入网络」打开相机扫码页（相机
  权限弹窗出现，随后 `CAMERA` 已为 granted），改用「输入凭据」粘贴宿主机
  `khor invite` 生成的一次性凭据。配对后：
  - 宿主机 `khor devices` 出现 `EBG-AN00`，状态 **Direct**；
  - 手机机器列表出现 `host-lab`，当时显示“中继”，延迟约 1.2–3 s；
  - `POST_NOTIFICATIONS` 与 `CAMERA` 权限均为 granted。
- 证据：`artifacts/android/real-device/01-huawei-debug-launch.png`、
  `02-huawei-paired.png`、`install-pair.log`。

下一步才是功能验收（会话同步、远程终端、SAF、通知、键盘/返回、相机等）。

## 设备与环境探测

| 项 | 值 |
|---|---|
| ADB 序列号 | `DSLDU20A13001042` |
| 厂商 / 型号 / 代号 | HUAWEI / `EBG-AN00` / `HWEBG` |
| 系统 | HarmonyOS `4.2.0.121(C00E121R6P4)` / `EmotionUI_14.2.0` |
| Android / API | Android 12 / API 31 |
| 构建 | `user`（`ro.debuggable=0`，无 ADB root） |
| SoC | `kirin990` |
| ABI | `arm64-v8a,armeabi-v7a,armeabi` |
| 页大小 | 4096（4 KB） |
| 屏幕 | 1080×2340，物理密度 480，override 408 |
| 语言 / 输入法 | `zh-Hans-CN`；`com.baidu.input_huawei/.ImeService` |
| 安全补丁 | 2021-10-05 |
| 电池 / 存储 | 100% 充电中；`/data` 可用 67 GB |
| 网络 | Wi-Fi 已连接并 validated（airplane=0） |
| 相机 / NFC | 前后相机、对焦、闪光灯、NFC 均存在 |
| 已装 Khor | 否 |

### 系统 WebView

- provider：`com.huawei.webview`，版本 **`114.0.5.302`**
  （lastUpdateTime 2026-05-22）。
- `dumpsys webviewupdate` 显示 Multiprocess enabled，当前/首选均为
  `com.huawei.webview, 114.0.5.302`；`settings get global webview_provider`
  为 `null`（系统 provider 接管）。
- 不是 Google WebView/Chrome；基于 Chromium 114。Khor 的 WebView 门禁需要
  `oklch`/`color-mix`/`:has`（约 Chromium 111+），**预期会通过门禁并渲染
  正常界面**；安装后以实际截图与 `document.body.innerText` 为准。
- WebView 114 具备 Tauri 所需的基础能力，但华为定制 WebView 的真实行为
  （尤其 `ProxyController`、系统权限弹窗、后台生命周期）仍需真机验证。

### 主机准备

- `host-lab` 是本机 Windows 上的隔离 Khor 节点
  （`KHOR_HOME=F:\khor-host\home`，`KHOR_NAME=host-lab`），不是另一台
  物理电脑。本机没有安装 Khor 桌面 GUI（`khor gui` 提示未安装）；本机
  可见界面是 `host-lab` 的 Web face（`khor web` → `127.0.0.1:5467`，
  带一次性 key）。2026-12-15 在 Edge 打开该页面，机器列表可见
  `EBG-AN00 直连 19 ms`、`host-lab 本机`。
- 宿主机 `host-lab` 节点 `serve` 运行中，`khor devices` 可见本机。
- 待安装产物（均为 Debug keystore 签名，与文档哈希一致）：
  - `khor-android-debug-arm64.apk`（253.5 MB，`058D0D66…`）
  - `khor-android-release-test-arm64.apk`（177.2 MB，`63A396F9…`）
- 设备为 4 KB 页；16 KB 对齐 APK 可正常安装，但这不构成 16 KB 真机页验证。
- 无已装 Khor，不存在签名冲突；当前屏幕亮起、未锁屏，停在开发人员选项。

### 已确认可用/待确认

- 可用：ADB 授权（`device`）、`arm64-v8a`、Wi-Fi、存储、截图/logcat/shell
  所需权限（uid 2000）。
- 待确认：华为的 ADB 安装确认/纯净模式、Tauri WebView 在华为 WebView 114
  上的实际渲染、系统权限弹窗/生命周期、相机预览与扫码、中文输入法、
  SAF/分享/通知/切网/后台恢复。

## 手机端准备步骤（首次安装前）

1. 手机保持解锁并连接 USB；若系统弹出「允许通过 USB 安装应用」或
   「纯净模式」拦截，请在手机上允许本次安装。
2. 首次配对需在宿主机重新运行 `khor invite`（Khor 手机端手工输入凭据优先；
   真实扫码另排）。
3. 测试过程中只安装 Khor 并产生 app 私有数据/日志，不恢复出厂、不删除
   用户数据；结束后按用户要求卸载。

## 后续测试顺序（等待用户确认后开始）

1. 安装 debug arm64，冷启动，记录 `KhorApplication`、WebView provider、
   截图、`document.body.innerText`，确认不出现更新提示页。
2. 配对 `host-lab`：验证 Direct 同步、会话列表、远程终端、文件/SAF。
3. 真机专项：真实相机权限/扫码、中文 IME、横竖屏/挖孔、通知点击/拒绝、
   系统返回/后台挂起、SAF 复制进度/取消、系统分享、`file://`、飞行模式切网。
4. release arm64（R8）同路径复验，并记录设备型号/系统/WebView/APK 哈希与日志。
