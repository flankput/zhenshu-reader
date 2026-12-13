# 阅页 0.3.0 构建与验收（本机直连个人书库与跨端同步）

> 依据设计基线：[APP-0.3.0-DESIGN.md](./APP-0.3.0-DESIGN.md)（分支 `main`，基线提交 `c514df2`）。
> 隐私原则：书籍文件、书目索引与阅读进度完全留在用户自己的个人电脑与个人设备本地，不经过任何第三方或共享服务器。

## 交付产物与校验信息

| 产物 | 版本 / 平台 | 文件大小 | SHA-256 |
|---|---|---|---|
| [yueye-server-windows-amd64.exe](../artifacts/yueye-server-windows-amd64.exe) | `0.3.0` / `windows/amd64`（零 CGO 纯 Go SQLite） | `10,853,376` 字节 | `4bec400daf6b696f55fd6bc52c8913e7456b94d571f966b9166abf75ed704e88` |
| [yueye-0.3.0-debug.apk](../artifacts/yueye-0.3.0-debug.apk) | `0.3.0` / `versionCode = 4` / `com.yueye.reader`（minSdk 26 / targetSdk 36） | `26,815,686` 字节 | `8914f70d6e1a1dbc075950e16beada473a4af8a678ae5b5c9ce4b7199bf4a892` |
| Linux 交叉编译验证 | `linux/amd64` (`10,539,192` 字节) · `linux/arm64` (`9,961,656` 字节) | 已通过 `CGO_ENABLED=0` 交叉编译验证 | — |
| 真机覆盖安装校验 | Android 14 真机（`22041216C` / `xaga`，序列号 `8XLJ5HMBY9K7EY5T`）从 `0.2.1 / 3` 覆盖升级至 `0.3.0 / 4` 成功，设备 `/data/app/.../base.apk` SHA-256 与交付 APK 完全一致。 | — | `8914f70d6e1a1dbc075950e16beada473a4af8a678ae5b5c9ce4b7199bf4a892` |

## 本次实现摘要

1. **阶段一：Go 本机个人书库同步服务（`server/`）**
   - 单二进制入口 `server/cmd/yueye-server/main.go` 支持 `init-admin`、`serve`、`rescan`、`create-invite`、`reset-password` 与 `version` 子命令；提供 Windows 一键启动脚本 `server/start-yueye-server.bat`、`server/start-yueye-server.ps1` 与示例配置 `server/config.example.json`。
   - `server/internal/db/`：基于 `modernc.org/sqlite`（零 CGO）启用 SQLite WAL 模式，幂等创建 6 张多账户隔离表（`users`、`invite_codes`、`refresh_tokens`、`library_entries`、`reading_progress`、`user_settings`），默认注册策略 `invite_only`。
   - `server/internal/auth/`：`argon2id` 密码哈希、Access JWT（HS256，2 小时）+ Refresh Token（30 天，SHA-256 存库、轮换即吊销旧令牌、重放拒绝）与登录 IP 滑动窗口限流（15 分钟内失败 10 次返回 HTTP 429）。
   - `server/internal/scanner/`：严格只读扫描本地书库目录，拒绝路径穿越与指向书库根目录外的符号链接；支持 TXT / Markdown / PDF / ZIP 单文件与图文文件夹小说 `FOLDER_ZIP` 实时确定性流式打包（固定排序与时间戳、与下载字节流一致的 SHA-256）；按 `(size, mtime)` 与文件夹指纹增量缓存 SHA-256，支持定时增量扫描与手动刷新。
   - `server/internal/httpapi/`：完整实现 `/api/v1` REST 契约（健康检查、认证轮换/吊销、按 `library_subdir` 隔离的书目查询/刷新/流式下载含 `Range` 与 `ETag` 304、LWW 进度与设置同步、CORS）；启动自动探测并打印本机、局域网 Wi-Fi 与 Tailscale（`100.64.0.0/10`）直连地址。
2. **阶段二：Android 离线优先同步客户端（`android/`）**
   - 新增 `com.yueye.reader.sync`（`SyncModels.kt`、`SyncSessionStore.kt`、`SyncApiClient.kt`、`SyncCoordinator.kt`），基于标准 `HttpURLConnection` + `org.json` + 协程，零新增重型网络依赖；新增 `res/xml/network_security_config.xml` 支持局域网 / Tailscale `http://` 直连。
   - 向后兼容扩展 `Book` 与 `meta.json`（可选 `contentSha256`、`remoteBookId`、`progressUpdatedAt`），0.2.0 / 0.2.1 旧书库零迁移保留可读。
   - 「设置」Tab 新增「电脑书库同步」卡片（标明「局域网 / Tailscale 直连」）；「导入」Tab 顶部新增「从我的电脑书库导入」入口与 `RemoteLibraryScreen.kt`（搜索、格式筛选、刷新扫描、一键流式下载并复用 0.2.1 `ImportRepository` 落盘离线读）。
   - 打开书籍时以 2 秒超时快速检查远端更新（不拖慢离线开书），翻页与退出先写本地 `meta.json` 再异步上报，离线时自动入队待补传并在重连后补传；阅读显示设置按 `updatedAt` 双向 LWW 同步。
3. **阶段三：Web 原型同步客户端（`src/`）**
   - 新增 `src/lib/syncClient.ts` 对接同一套 `/api/v1` API（含 401 自动 Refresh、主题/行距映射与基于锚点匹配兼容双端章节偏移的 `resolveWebChapterFromRemote`）。
   - `SettingsView.tsx` 接入「电脑书库同步」登录/立即同步/退出卡片；`ImportView.tsx` 接入「从电脑书库导入」面板（拉取 PDF 直接复用 0.2.1 图文提取引擎）；未登录时 100% 保持既有纯本地原型行为。
4. **版本号统一升级为 `0.3.0`**
   - Android `versionCode = 4`, `versionName = "0.3.0"`（`LibraryScreen.kt` 页脚 `阅页 0.3.0 · 包名 com.yueye.reader`）；Web `package.json` 与 `SettingsView.tsx`（`v0.3.0 · 原型` / `0.3.0 · 本机直连同步`）；Server `yueye-server 0.3.0`。

## 自动化门禁结果

| 端 | 执行命令 | 实测结果 |
|---|---|---|
| Server 单测 | `cd server; $env:CGO_ENABLED="0"; go test -v ./...` | **5 个包、12 项测试全部通过**（`auth` 4、`config` 2、`db` 2、`httpapi` 2、`scanner` 2；覆盖多账户隔离、路径穿越防护、文件夹 ZIP 确定性打包、Token 轮换/吊销、登录限流、Range/ETag 与 LWW 合并） |
| Server 构建与交叉编译 | `GOOS=windows GOARCH=amd64`、`GOOS=linux GOARCH=amd64`、`GOOS=linux GOARCH=arm64`（均 `CGO_ENABLED=0`） | 全部成功；Windows 单文件已归档至 `artifacts/yueye-server-windows-amd64.exe` |
| Web 单测 | `pnpm test` | **13 个测试文件、67 项全部通过**（0 失败、0 跳过，新增 `src/lib/syncClient.test.ts` 4 项） |
| Web 类型检查 | `pnpm run typecheck` | 通过（exit 0） |
| Web 生产构建 | `pnpm run build` | 通过（exit 0，产物 `dist/`） |
| Android 单测 | `$env:GRADLE_USER_HOME="d:\阅读\android\.gradle-home"; .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe"` | **8 个测试套件、64 项全部通过**（`BookParserTest` 15、`PdfBoxTextPagesTest` 2、`PdfContentExtractorTest` 4、`PdfPagesTest` 12、`PdfTextReflowTest` 6、`SyncClientTest` 4、`ReaderNavigationTest` 15、`ReaderStreamModelTest` 6；0 失败、0 跳过） |
| Android Lint | `:app:lintDebug` | **0 错误**，29 警告，0 提示 |
| Android APK | `:app:assembleDebug` | 成功，已归档至 `artifacts/yueye-0.3.0-debug.apk` |

## 本机 + 真机 + Web 端到端实测

- **服务端环境**：本机运行 `artifacts/yueye-server-windows-amd64.exe serve`，只读扫描测试书库目录（`pdf-20-chapters.pdf`、`long-novel.txt`、图文文件夹 `长夜行舟/`），启动耗时 `10ms`（增量缓存重扫 `1ms`），自动探测并打印本机地址 `http://127.0.0.1:8080` 及局域网 Wi-Fi 地址 `http://192.168.183.120:8080`；真机通过 `adb reverse tcp:8080 tcp:8080` 直连。
- **真机环境**：`22041216C / xaga`（Android 14，序列号 `8XLJ5HMBY9K7EY5T`）。
- **Web 环境**：`pnpm run preview -- --port 4173`（生产构建 `dist/`，Headless Chrome 412×915 移动视口实测）。

| 验收项 | 实测过程与观察结果 | 实测截图 / 证据 |
|---|---|---|
| 0.2.1 → 0.3.0 覆盖升级与旧书保留 | 覆盖安装 `0.3.0 / 4` 后，既有 9 本离线书与进度 100% 保留；下载 2 本电脑书后书库共 `11 本 · 离线可读`，设置页脚显示 `阅页 0.3.0 · 包名 com.yueye.reader`。 | [升级后书库](../artifacts/verification/0.3.0/01-library-upgraded.png) |
| 真机登录电脑书库与刷新扫描 | 设置页输入服务地址与管理员账号登录成功，展示「局域网 / Tailscale 直连」、上次同步时间与同步完成状态；进入导入页「从我的电脑书库导入」，点击右上角刷新扫描返回 `共 3 本书（新增 0，更新 0）`，同时列出 PDF、TXT 与 `长夜行舟`（`图文文件夹(ZIP) · 1.5 KB`）。 | [设置页已连接](../artifacts/verification/0.3.0/02-settings-connected.png) · [导入页入口](../artifacts/verification/0.3.0/03-import-entry.png) · [电脑书库列表](../artifacts/verification/0.3.0/04-remote-library-list.png) |
| 一键流式下载图文 PDF 与 `FOLDER_ZIP` 离线入库 | 点击下载 `pdf-20-chapters.pdf`（322.9 KB），5 秒内完成流式下载与 0.2.1 图文 PDF 解析入库并切换为「已离线 / 打开离线阅读」；随后点击下载 `长夜行舟`（`FOLDER_ZIP` 实时流式打包），同样完成下载并离线保存。 | [PDF 下载完成](../artifacts/verification/0.3.0/05-remote-pdf-downloaded.png) · [FOLDER_ZIP 下载完成](../artifacts/verification/0.3.0/05b-folder-zip-downloaded.png) |
| 真机翻至第 17 章自动上报云端进度 | 在真机离线打开刚下载的 `pdf-20-chapters`，通过目录跳至 `第17章 崩溃回归`（`第 18/21 章 · 第 1/9 页`）；服务端 `/api/v1/sync/state` 随即收到 `deviceName: "22041216C (xaga)"`、`chapterIndex: 17`、`percent: 80.95` 及锚点文本 `第17章正文开始。这是用户指定重点验证的章节...`。 | [真机第 17 章同步](../artifacts/verification/0.3.0/06-android-ch17-synced.png) |
| Web 生产构建登录并拉取一致的第 17 章进度 | 在 `http://127.0.0.1:4173`（412×915）进入设置页验证 `v0.3.0 · 原型` 并登录 `http://127.0.0.1:8080`；进入导入页「从电脑书库导入」可见 `pdf-20-chapters` 标注云端进度 `81%`，点击「拉取阅读」后复用 0.2.1 PDF 引擎提取图文并直接落位于 **`第17章 崩溃回归`**（`第 17 章 / 共 20 章 · 已读 79% · 7 张图`），全程 **0 控制台报错、0 坏图**。 | [Web 设置已登录](../artifacts/verification/0.3.0/07-web-settings-connected.png) · [Web 第 17 章一致进度](../artifacts/verification/0.3.0/08-web-ch17-synced.png) |
| 停止服务端：纯离线可读与离线补传队列 | 停止 `yueye-server.exe`（确认 `127.0.0.1:8080` 不可达）后冷重启真机 App，点击继续阅读秒开 `pdf-20-chapters` 的 `第17章 崩溃回归` 不阻塞；在纯离线状态下跳至 `第18章 边界之后` 并返回设置页，明确显示 **`离线待补传队列：1 项（连上电脑后自动补传）`**。 | [断服纯离线可读](../artifacts/verification/0.3.0/09-android-offline-readable.png) · [离线待补传队列](../artifacts/verification/0.3.0/10-android-offline-queue.png) |
| 重启服务端：重连自动补传队列清零 | 重新启动 `yueye-server.exe` 后在真机点击「立即同步进度与设置」，待补传队列清零并显示 `同步完成（拉取 0 条进度，上报 1 条）`；查询服务端 `/api/v1/sync/state` 确认 `chapterIndex` 已更新为 `18`（`percent: 85.71`，锚点 `第18章正文开始...`）。 | [重启补传完成](../artifacts/verification/0.3.0/11-android-reconnected-flushed.png) |
| 真机崩溃日志检查 | 全流程结束后执行 `adb -s 8XLJ5HMBY9K7EY5T logcat -b crash -d`，**零 FATAL / 零 `com.yueye.reader` 崩溃记录**。 | 命令行实测记录 |
