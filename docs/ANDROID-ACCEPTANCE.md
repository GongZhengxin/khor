# Android 最终验收摘要（2026-12-15）

> 本页是交付与审计索引，**不是“完整迁移已完成”的声明**。模拟器基线与
> 真机第一轮核心验收已通过；内嵌网页/借网、旧系统矩阵、正式分发与真机
> 长时/边界项仍缺，详见末节。

## 结论

- **已验证**：API 37 / 16 KB 页大小的 x86_64 模拟器上，debug 与 release
  （R8，Debug keystore）均可安装、冷启动并走通主界面、`host-lab` 配对
  Direct、远程终端、SAF 选择与复制/取消、`file://` FileProvider 打开、
  系统浏览器、系统分享、通知、相机权限弹窗生命周期、系统返回与键盘安全区。
- **真实设备第一轮（2026-12-15）**：HUAWEI EBG-AN00（HarmonyOS 4.2.0 /
  Android 12 API31 / 华为 WebView 114）debug arm64 与 release arm64
  均通过冷启动、`host-lab` 直连、会话同步、远程终端、SAF 目录复制与取消、
  分享/FileProvider 打开、通知、相机权限 guard/预览、百度中文 IME 组字；
  release（R8）无 FATAL/`_mcp_worker`。发现并修复 Windows 远程路径在
  Android 上变成整个文件名的问题（`3a107f8a2`）。随后第二轮真机复验
  发现 **R8 release 打开扫码即崩溃**（ML Kit 与 AGP 9 strict full mode
  不兼容），在 `4f8902407` 关闭该 strict 模式后修复；修复后 release
  相机预览不再崩溃，且从系统相册选 QR 图片可解码出
  “加入 host-lab 的网络？凭据已填入”。详见
  [ANDROID-REAL-DEVICE.md](ANDROID-REAL-DEVICE.md)。
- **已验证的构建**：debug x86_64/arm64、release x86_64/arm64、双 ABI
  universal release APK 与 AAB；APK 通过 `apksigner` v2 与 16 KB
  `zipalign`。
- **未达成“完整迁移/真机可用”**：内嵌网页/借网尚未产品化
（`pagesHere=false`，只有三轮一次性架构探针）；API 24–29 旧系统矩阵
未覆盖；没有生产 release keystore、Play 分发、实际运行过的托管 CI；
也没有手机本地 Khor Agent/MCP worker。

## 代码与产物

- 分支：`feat/android-app`（未推送）
- 最终功能代码：`4f8902407`（在 `f404fee0d` 的相机权限 guard + 系统分享 +
  SAF 复制进度/取消之上，修复 Windows 远程路径在 POSIX 上取 basename，
  并修复 AGP 9 R8 下 ML Kit 条码扫码 release 崩溃）
- 文档提交：见主仓库 `git log`；本页所在提交之后的演进以 `git log` 为准
- 工作区：只保留用户原有的未跟踪笔记
  `docs/handoff/history/tauri_调查.txt`

| 产物 | 大小 | SHA-256 |
|---|---:|---|
| `khor-android-debug-x86_64.apk` | 303,143,370 | `E30D08D7F22537AC374292BDCC0259053597E108A44D47A7EC1B556A9008D707` |
| `khor-android-debug-arm64.apk` | 265,787,846 | `81FECD87B3096A9063377497BA09660358816FF1A01CC4274AAA0B0BF90320FB` |
| `khor-android-release-test-x86_64.apk` | 203,036,529 | `400BC0ECA460862F5D7E27E1F054729F046F0135B7CFB7F955BF8CDC59039B3C` |
| `khor-android-release-test-arm64.apk` | 185,784,173 | `7D1A995A79014786E0D61DEE7AFD9F7AA31831D263ABA26EE5875DC165DF29E6` |
| `khor-android-release-test-universal.apk` | 370,645,172 | `69CAD1ABCD98D0B5505374397BC51CCB1248CD61B676630170B5286A5CD5B027` |
| `khor-android-release-test-universal.aab` | 169,170,091 | `AB19BB8E83148E571B0CF151F76FA5475B81AF4B58B2D7658F4C601E99817B86` |

所有产物在 `artifacts/android/`，含 `verification-*.txt`（aapt2 /
apksigner / zipalign）与截图/日志证据。release 包全部使用 Android
**Debug keystore** 签名，不是生产发布包。

**验证边界**：真机两轮实际复验的是 debug arm64 与最终 release arm64
（表中 `81FECD87…` / `7D1A995A…`）；debug x64、release x64 与 universal
APK/AAB 已从 `4f8902407` 重建并通过签名/16 KB 对齐，但本轮未在
API 37 模拟器或真机重跑；旧 release arm64 `D3052576…` 的扫码崩溃是已修复
的历史版本。先前 `f404fee0d` 的模拟器结果不属于这些新哈希。

## 最终审计（本轮实际执行的检查）

| 检查 | 结果 |
|---|---|
| `tsc --noEmit` | 通过 |
| `node scripts/check-mobile.mjs --static-only` | 通过 |
| `.github/workflows/android.yml` YAML 解析 | 通过（未在 GitHub runner 执行） |
| 5 个 APK `apksigner verify` | 全部通过 |
| 5 个 APK `zipalign -c -P 16 4` | 全部 exit 0 |
| 产物哈希与 docs / artifacts README / verification 对齐 | 一致 |
| 残留模拟器/后台任务 | 无（API37 已停止） |
| 用户原有未跟踪笔记 | 保留、未提交、未删除 |

## 证据索引

- [ANDROID.md](ANDROID.md)：构建入口、已知限制、完整验证记录
- [ANDROID-EMULATOR.md](ANDROID-EMULATOR.md)：模拟器环境、逐场景操作、探针结果
- [ANDROID-NEXT.md](ANDROID-NEXT.md)：剩余能力与优先级
- [artifacts/android/README.md](../../artifacts/android/README.md)：最终产物表与证据目录
- 关键证据：
  - `artifacts/android/emulator/final-lifecycle-network.log`
  - `artifacts/android/emulator/23-api37-camera-permission.png`、`camera-guard-permission.log`
  - `artifacts/android/emulator/24-api37-share-sheet.png`、`share-sheet.log`
  - `artifacts/android/emulator/25-api37-saf-copy-notification.png`、
    `saf-copy-progress-cancel.log`、`saf-copy-release-cancel.log`
  - `artifacts/android/emulator/21-api29-polyfills.png`、`22-api29-webview-gate.png`
  - P2 探针：`proxy-probe.log`、`borrow-probe.log`、`borrow-probe2.log`
    及对应 `*.py` 脚本

## 仍未完成 / 阻塞

1. **内嵌网页/借网**：无 Android `native-pages` 插件；`pagesHere=false`。
   已完成 ProxyController/第二 WebView、真实 borrow、HTTPS/CONNECT、
   302、POST 的机制验证，并定位 loopback 默认绕过代理（可复用
   `khor_gui_core::web::hold_loopback`）；WS/WSS、Cookie/存储隔离、几何/
   IME、切换出口重建、下载/上传、弹窗、`page_shim` 注入仍未验证。
2. **真实 arm64 设备**：2026-12-15 已接入 HUAWEI EBG-AN00（HarmonyOS
   4.2.0，Android 12 / API 31，华为 WebView 114.0.5.302），完成第一轮
   debug + release 真机验收与一个分享文件名修复，见
   [ANDROID-REAL-DEVICE.md](ANDROID-REAL-DEVICE.md)。仍未完成：实体摄像头
   对真实二维码的实时扫描（相册 QR 图片解码已通过）、锁屏恢复、30 分钟/
   进程被杀后的恢复、长断网或网络漫游、横屏下终端重载/状态保持（见真机记录）；
   第三轮已实测亮屏充电下 5m15s 后台存活，以及 Wi-Fi 关闭→真实离线（UI 显示不通）
   →恢复后终端执行成功。正式发布前还需
   用最终修复版本重跑相应真机用例。
3. **旧系统/旧 WebView**：API 29 stock WebView 74 只能显示「更新
   Android System WebView」提示页（Tailwind 4 CSS 不支持），且当前
   WebView 145 的 `minSdkVersion=32` 装不进 Android 10；实际基线更接近
   Android 12+。API 24 镜像在本机模拟器启动失败。
4. **正式分发**：无生产 keystore、无 Google Play/GitHub Release 流程；
   `.github/workflows/android.yml` 未在托管 runner 实际运行。
5. **其他**：实体摄像头实时扫码；横屏下终端重载慢/换行与转回竖屏落回列表的
   行为确认；通知点击回会话；锁屏/30 分钟后台；后台传输；SAF in-app 进度 UI、
   通知权限被拒时的取消入口、低磁盘失败路径；手机本地 Khor Agent/MCP
   worker（当前禁用）。
