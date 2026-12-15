# Android 最终验收摘要（2026-12-15）

> 本页是交付与审计索引，**不是“完整迁移已完成”的声明**。模拟器上的核心
> 基线已经通过；真机、内嵌网页/借网、旧系统矩阵、正式分发等仍缺，详见末节。

## 结论

- **已验证**：API 37 / 16 KB 页大小的 x86_64 模拟器上，debug 与 release
  （R8，Debug keystore）均可安装、冷启动并走通主界面、`host-lab` 配对
  Direct、远程终端、SAF 选择与复制/取消、`file://` FileProvider 打开、
  系统浏览器、系统分享、通知、相机权限弹窗生命周期、系统返回与键盘安全区。
- **已验证的构建**：debug x86_64/arm64、release x86_64/arm64、双 ABI
  universal release APK 与 AAB；APK 通过 `apksigner` v2 与 16 KB
  `zipalign`。
- **未达成“完整迁移/真机可用”**：内嵌网页/借网尚未产品化
  （`pagesHere=false`，只有三轮一次性架构探针）；没有真实 arm64 设备运行
  证据；API 24–29 旧系统矩阵未覆盖；没有生产 release keystore、Play 分发、
  实际运行过的托管 CI，也没有手机本地 Khor Agent/MCP worker。

## 代码与产物

- 分支：`feat/android-app`（未推送）
- 最终功能代码：`f404fee0d`（相机权限 guard + 系统分享 + SAF 复制进度/取消）
- 文档提交：见主仓库 `git log`；本页所在提交之后的演进以 `git log` 为准
- 工作区：只保留用户原有的未跟踪笔记
  `docs/handoff/history/tauri_调查.txt`

| 产物 | 大小 | SHA-256 |
|---|---:|---|
| `khor-android-debug-x86_64.apk` | 303,143,370 | `F8A41FF78D6A441F9983576DFEE6A5730EEAAA964BE482BB3C9BED3FD30CF222` |
| `khor-android-debug-arm64.apk` | 265,787,846 | `058D0D66B4EC5502D3E2E62061B9B0F24D9ECA43E50C8391C77DE2205478CB8D` |
| `khor-android-release-test-x86_64.apk` | 203,036,529 | `67EFEA21D9230E218158B3DA1EB7D0AB6C406BF21C31DD6AF9B8C70126C7B61B` |
| `khor-android-release-test-arm64.apk` | 185,784,173 | `63A396F9DCCF468EBCFE8419EFA591870F00BD1D39FD1E442498830785DE81F4` |
| `khor-android-release-test-universal.apk` | 370,645,172 | `A474B4F5C2776FB9CB3DB48861BB8397EBD18F92C3C61CE0357879D7D9B24508` |
| `khor-android-release-test-universal.aab` | 169,170,630 | `05EE7015CD7227DD3A4C96C4C9AAB67A5B032BC27CE39F3899C4E9D0556CD155` |

所有产物在 `artifacts/android/`，含 `verification-*.txt`（aapt2 /
apksigner / zipalign）与截图/日志证据。release 包全部使用 Android
**Debug keystore** 签名，不是生产发布包。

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
2. **真实 arm64 设备**：arm64 debug/release 只有构建、签名、16 KB 对齐
   证据；x86_64 模拟器 ARM 翻译层曾只起 UI，resident 报
   `serve did not start: Read-only file system`。
   2026-12-15 已接入一台 HUAWEI EBG-AN00（HarmonyOS 4.2.0，Android 12 /
   API 31，华为 WebView 114.0.5.302）并完成只读探测；debug arm64 已安装、
   冷启动并渲染中文界面，已与 `host-lab` 配对（宿主机看到 Direct），见
   [ANDROID-REAL-DEVICE.md](ANDROID-REAL-DEVICE.md)。功能验收与 release
   真机验证尚未进行。
3. **旧系统/旧 WebView**：API 29 stock WebView 74 只能显示「更新
   Android System WebView」提示页（Tailwind 4 CSS 不支持），且当前
   WebView 145 的 `minSdkVersion=32` 装不进 Android 10；实际基线更接近
   Android 12+。API 24 镜像在本机模拟器启动失败。
4. **正式分发**：无生产 keystore、无 Google Play/GitHub Release 流程；
   `.github/workflows/android.yml` 未在托管 runner 实际运行。
5. **其他**：真实相机扫码；中文 IME 组字、横屏/挖孔；通知点击回会话；
   后台传输；SAF in-app 进度 UI、通知权限被拒时的取消入口、低磁盘失败
   路径；手机本地 Khor Agent MCP worker（当前禁用）。
