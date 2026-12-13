# RC43 ACP 独立验收入口

2026-12-13。A 线基线 `48b46374e`。本页是操作步骤和通过条件，不是实机通过记录。

## 运行位置与隔离

开发机保持 source-only。Rust、生产 GUI 和平台矩阵在构建机／私有 `khor-build` 执行；已有 `session-import-environment` 保留真实 Rust bridge 和生产前端，不替换 API。新增 `faults` profile 与已有五种环境一起运行。

真实厂商测试使用独立 OS 测试用户和获授权的可丢弃测试账号，分别运行 Codex、Claude 和第三方 ACP。macOS 的 Keychain 不随 HOME 搬迁，单独设置 HOME 不能证明账号隔离。Windows 用独立测试登录、用户 PATH 和 APPDATA；Linux 同样用独立测试用户。不要复制日常账户的凭据、历史或 shell 配置。测试目录、证据和 Khor store 必须独立，证据留在私有机器，不上传真实消息、凭据或个人路径。

先记录候选 SHA、源码树、安装包摘要、实际安装版本、操作系统、厂商和适配器版本、完整启动 argv、本地历史路径。每个厂商创建不同的随机上下文标记和两个精确消息，在原厂宿主生成会话，记录完整 native ID 和绝对目录。退出原宿主须确认实际进程／writer 已退出；关闭窗口可能仍在后台运行。

## 独立 ACP 协议脚本

`apps/gui/scripts/check-acp-independent.mjs` 用绝对程序路径和原始参数数组直接启动 stdio ACP。它不安装程序，不调用 authenticate、新建或 fork；遇到交互请求明确失败。其环境只含测试 HOME、显式 PATH、平台运行必需变量及可选 `vendorEnv` 中的测试 CODEX_HOME／CLAUDE_CONFIG_DIR／DSH_HOME，不继承操作者 API Key 或代理。

在专用测试 OS 用户下建立私有 manifest。下面的值均须替换为实际测试环境；`isolatedOsTestAccount` 是操作者声明，脚本不能核验 OS 用户的身份归属。程序必须可直接执行；Windows `.cmd` 请改填实际 `.exe`／Node 解释器与脚本参数，脚本不会启用 shell 二次解析。

```json
{
  "isolatedOsTestAccount": true,
  "home": "/Users/khor-acp-test",
  "cwd": "/Users/khor-acp-test/disposable/项目 with spaces",
  "command": "/absolute/test-account/bin/third-party-agent",
  "args": ["--acp"],
  "path": "/absolute/test-account/bin:/usr/bin:/bin",
  "evidence": "/Users/khor-acp-test/evidence/rc43/provider-run-01",
  "nativeId": "complete-native-id",
  "expectedHistory": "random-context-marker",
  "ownerReleased": false,
  "prompt": "What was the unique identifier I asked you to remember?",
  "expectedReply": "random-context-marker"
}
```

从候选 `apps/gui` 目录运行，不要求构建前端：

```sh
node scripts/check-acp-independent.mjs /private/test-manifest.json inspect
node scripts/check-acp-independent.mjs /private/test-manifest.json preview
```

`inspect` 只握手、分页列举并核对完整 ID／目录。`preview` 另外要求握手明确声明 `_meta.sessionRead.supported`，调用 `_session/read` 并核对精确历史标记。无只读能力会失败，不能用 load／resume 代替。能力文件保存认证方法的 ID 和名称，广告登录方法本身不代表未登录。认证被拒的返回码及具体失败留在私有 result 中。

原宿主完全退出、人工记录已释放，并确认该次模型调用在授权范围内后，将 manifest 的 `ownerReleased` 改为 `true`，才运行：

```sh
node scripts/check-acp-independent.mjs /private/test-manifest.json continue
```

脚本按广告能力使用 resume 或 load，始终传原始 ID；显式返回另一 ID 时拒绝。后续 prompt 不能含历史标记，回答必须命中 `expectedReply`。不支持恢复、认证被拒、进程退出、交互请求或超时均失败，不回退 new。`ownerReleased` 只是操作前提，不是已验证的跨应用独占协议；此脚本不能在外部宿主仍运行时执行。

每个阶段保存 `*-capabilities.json`、`*-methods.json`、`*-result.json`、`*-stderr.txt`。文件保存在 manifest 的证据目录，默认权限为目录 0700、文件 0600；Windows ACL 由测试用户环境管理。重复运行同一阶段会覆盖同名文件，需为独立尝试配置新的 evidence 目录。脚本不保存原始消息回放；stderr 仍可能含厂商账号信息，保持私有。

这是直接 ACP 证据，不能计作 Khor GUI 导入、权限栅栏或原厂桌面验收。第三方实现至少实际执行一套独立实现；模拟的 `unlisted-tool` 不满足 P1-03。

## Khor GUI 真实原会话验收

对同一个外部原厂会话，依次完成以下步骤，完整保留 native ID 对照和截图／录屏：

1. 原宿主仍运行时刷新发现。未知或运行中只读；预览不能发 new／load／resume／prompt，不产生正式行或改变源历史。Khor 自身终端／GUI 已有会话应显示已存在，不能误报外部占用或重复导入。
2. 原宿主完全退出后刷新。核对来源机器、注册 ID、完整 native ID、绝对目录与精确消息。勾选仍不持久化；确认后才加入，重复确认只产生同一行。
3. 重启 Khor，从保存的正式行读到相同内容。明确执行继续原会话，确认可编辑且后台恢复使用原始 ID。首次继续失败必须保留历史、选中来源和未发送草稿，不能暗中新建。
4. 发送不含旧标记的新问题，回答应引用旧上下文；从厂商源记录核对同一个 native ID 增加这轮消息，GUI 不重复旧消息。再次重启复读，记录新增精确消息和总行数。
5. 分别拒绝认证、在恢复响应前中断进程、制造另一宿主占用及重试。另一宿主保持工作，不收到 Khor 的停止／接管请求；失败显示明确状态，解除原因后的显式重试继续同一原始 ID。

基线限制：仅 `load/resume` 能力、未归档、进程扫描不在，都不足以产生可信 Ended。当前正向结束入口为 `LiveKind::observed_execution_ended` → `recovery_attempt::observed_alias_ended`：完整身份一致，原 owner 退出／完整 foreground-absence 事实与已发布 run 等条件匹配，且没有 cleanup barrier；任意别名仍未知就拒绝。新发现外部会话可能保持 Unknown。该接管机制由主线单独协调，不能给测试手工写入 ended／Journal 或将只读通过记作继续成功。

## 模拟回归与边界

已有入口的同源构建继续执行，不在本机编译：

```sh
cargo test --locked -p khor-acp --test session_catalog
cargo test --locked -p khor-node --lib recovery_attempt::tests -- --test-threads=1
cargo test --locked -p khor-node --lib session_import -- --test-threads=1
```

在已构建 GUI 与 debug `bridge`／`khor` 的 `apps/gui` 目录：

```sh
npm run session-import-environment
IMPORT_ENGINE=webkit npm run session-import-environment
```

Windows 用相应 PowerShell 环境变量语法。Chromium 覆盖 macOS／Windows／Linux；WebKit 覆盖可用 Linux 环境。私有矩阵记录候选 SHA、工具链、浏览器版本和实际运行用例数，不能把语法检查记成执行通过。

新增 Rust 用例在真实 stdio 子进程上覆盖 load／resume 的认证拒绝、普通拒绝、断开与随后成功重试；所有恢复和 prompt 核对完整原始 ID，任何 new 都失败。GUI `faults` profile 覆盖 list 认证拒绝／断开、observe 认证拒绝／断开、选择保留、同源预览争用、解除故障重试、重启和去重；fixture 广告认证方法，但正常只读表面不能产生登录／原始消息导出噪声。预览争用测试不是跨宿主写入权测试，后者由真实恢复栅栏回归和实机项承担。

本轮 A 在 source-only 开发机仅运行 JavaScript 语法、Rust 格式、diff 检查及独立 runner 的合成 stdio 轻量验证。新增 Rust／真实 GUI 矩阵、真实账户与安装版验证尚待主线执行。
