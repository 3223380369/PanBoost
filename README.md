# PanBoost

Android 原生网盘加速下载器。登录网盘或粘贴分享链接，多线程分块下载到本地。

## 功能

- 网盘浏览下载：夸克、UC、百度、阿里云盘、天翼、迅雷、123、蓝奏云
  - Cookie 型（夸克/UC/百度/天翼/蓝奏）：官方网页登录采集 Cookie，或直接粘贴
  - 令牌型（阿里/迅雷/123）：网页登录抓取令牌，或手动粘贴令牌，走各家 Web 同源 API
- 分享解析：123、蓝奏云免登录；夸克、百度需登录转存取直链；Google Drive / Dropbox / OneDrive / Box / Yandex 公开直链
- 整夹递归下载，保留目录结构
- Range 分块并发，按网盘分档并发，CDN 节点轮换
- 块级 + 块内断点续传，进程重启/直链过期后恢复
- 分片摘要校验，损坏文件拒绝落盘
- 脏响应防护、僵尸连接看门狗、慢连接抢占、任务重试、限流退避
- 实时进度/速率、取消、重试、防重复排队、下载历史、崩溃日志

## 技术实现

- **语言/框架**：Kotlin + Jetpack Compose + Material 3，单 Activity + Navigation
- **架构**：`core/domain`（纯 Kotlin 领域层）· `core/data`（WorkManager 下载 Worker + 落盘）· `core/network`（OkHttp/Retrofit + 各网盘 API）· `feature/*`（首页/下载/分享/账号/历史/日志/登录）
- **依赖注入**：Hilt；构建：Gradle 约定插件（`build-logic`）
- **多线程下载**：`MultiThreadDownloadWorker` 按 Range 分块并发，`ChunkPreemptor` 慢连接抢占，`SequentialAssembler` 顺序落盘，`PartsManifest` + `PartDigests` 做断点与校验
- **稳定性**：`DownloadGuard` 脏响应防护、连接看门狗、`RetryAfter` 限流退避、`CrashReporter` 落盘
- **登录**：通用 WebView 登录屏，多域 Cookie 合并采集；`PanCatalog` 数据驱动（登录 URL / 采集域 / 特征键 / 令牌键）
- **登录凭证**：三条通路——
  - 扫码/网页登录登录页 → 轮询 `localStorage`/`sessionStorage`/Cookie 自动抓取凭证回填（`captureToken` 按网盘特征键判定）
  - 手动粘贴凭证回填（令牌或 Cookie），`LoginGuide` 提供每家精确的凭证获取步骤
  - 官方入口：一键在系统浏览器打开官方登录页/授权页
- **反 WebView 指纹**（`WebSpoofKit` + `WebViewSpoofSetup`）：
  - 页面由 WebView 原生加载，加载完成后注入指纹脚本，不重写 HTML（避免破坏 SPA 的 `<script>` 执行导致白屏）
  - UA 与 Client Hints（`Sec-CH-UA` 系）按档位对齐，桌面 Chrome / 移动 Android 两套画像
  - WebView settings 层 `setUserAgentMetadata` + `setRequestedWithHeaderOriginAllowList`，覆盖 XHR/iframe 请求
  - JS 注入补齐 `navigator.userAgentData` / `window.chrome` / `plugins` / `mimeTypes` / WebGL / `webdriver` / screen 指纹
  - 页面渲染修补脚本，修正 WebView 内 body 0 高白屏与 iframe 裁切

## 构建

JDK 17、Gradle 9、Android SDK 36/37。

```bash
cd android
gradle assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`
门禁：`python3 scripts/verify_apk.py <apk>`
单测：`gradle test`（287 项）

## License

见 [LICENSE](LICENSE)。
