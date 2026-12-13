# 阅页 0.3.0 技术设计稿（本机直连个人书库与跨端同步）

> 定位：在 `0.2.1` 离线个人阅读器基线之上，新增**运行在用户自己电脑上的轻量个人书库同步服务（Go 单二进制 + SQLite）+ Android / Web 离线优先同步客户端**。
> 隐私原则：**书籍内容完全不经过任何共享/第三方服务器**，全部留在用户自己的 Google Drive、个人电脑与个人手机本地。
> 状态：**已敲定（Approved）**，作为 `0.3.0` 开发与验收的权威基线文档。

---

## 1. 基线与目标约定

| 项目 | 约定 |
|---|---|
| 接手基线 | `main` 提交 `a357b2f`（阅页 `0.2.1`，Android `versionCode = 3` / Web `0.2.1`） |
| 目标版本 | Android `versionName = "0.3.0"`, `versionCode = 4`；Web `0.3.0`；`yueye-server` `0.3.0` |
| 运行位置 | **用户个人 Windows 电脑**（原生单文件 `yueye-server.exe`，同时保留 Linux `amd64`/`arm64` 交叉编译与未来迁移能力） |
| 网络连接 | 家庭局域网 Wi-Fi 直连（如 `http://192.168.x.x:8080`）；外出 4G/5G 时可选搭配免费 **Tailscale** 点对点加密组网（如 `http://100.x.y.z:8080`），零公网暴露 |
| 后端技术栈 | **Go 1.24 + 纯 Go SQLite（`modernc.org/sqlite`，零 CGO）**，常驻内存 `< 40 MB` |
| 账户策略 | **当下个人自用、架构原生支持多账户**：全表按 `user_id` 隔离，默认 `invite_only`（首次初始化 1 个管理员账号，后续可按需开放邀请码/建号，未来迁移到个人独享 Linux 服务器时接口与表结构零重写） |
| 兼容原则 | **离线优先、零破坏**：不连接电脑服务时，Android 与 Web 的全部本地导入、离线阅读、旧书库与进度 100% 保持原样；手机从电脑拉书后整本离线保存，电脑关机、出门断网照常阅读 |

---

## 2. 总体架构：Google Drive → 个人电脑直连 → 手机 / Web 离线阅读

```mermaid
flowchart LR
    GD["Google Drive 指定文件夹"] -->|"Google Drive 桌面版镜像<br/>(或 rclone)"| DIR["电脑本地书库目录<br/>(如 D:/YueyeBooks)"]
    DIR -->|"只读扫描 + 文件变化监听<br/>(不重复复制书本)"| SRV["电脑本机 yueye-server.exe<br/>(Go + SQLite WAL)"]
    SRV <-->|"Wi-Fi 局域网 / Tailscale 加密直连<br/>账号认证 · 书库目录 · 流式下载 · 进度与设置同步"| AND["Android 阅页 App<br/>(下载后走 0.2.1 本地引擎离线读)"]
    SRV <-->|"localhost / 局域网直连"| WEB["Web 阅页原型<br/>(共享同一份进度与阅读设置)"]
```

### 相比共享服务器的优势
1. **绝对隐私**：书籍文件、书名、目录与阅读记录只存在于你的个人电脑和个人手机，不触碰共享 Linux 服务器，合伙人完全不可见。
2. **零重复存盘、免额外上传工具**：`yueye-server.exe` 直接读取你 Google Drive 桌面版同步下来的本地文件夹，新增一本书几秒内手机端就能看到并拉取，不需要再配一套上传 CLI。
3. **局域网极速下载**：千兆/Wi-Fi 局域网传 50 MB PDF 只需 1–2 秒，远超 2C2G 小带宽云服务器。
4. **未来平滑演进**：服务端采用标准 REST API + `user_id` 隔离 + 可插拔书库目录/托管存储抽象；未来若购入个人独享 Linux VPS 或想给家人开多账户，直接交叉编译部署即可无缝切换。

---

## 3. 本机书库同步服务设计（`server/`）

### 3.1 模块结构
- `server/cmd/yueye-server/main.go`：单二进制入口，支持子命令：
  - `yueye-server init-admin`：初始化管理员账号密码与默认书库目录
  - `yueye-server serve`：启动 HTTP 服务、后台监听书库目录变化，并在控制台打印**局域网 IP、Tailscale IP（如有）与连接地址**
  - `yueye-server rescan`：手动触发全量重扫
  - `yueye-server create-invite` / `reset-password`：多账户扩展管理命令
- `server/internal/config/`：配置加载（支持环境变量 + 本地 `config.json`）
- `server/internal/db/`：SQLite WAL 初始化与幂等 Schema 迁移（数据库与缓存默认放 `D:\dev\yueye-server\data\` 或可执行文件同级 `data/` 目录）
- `server/internal/auth/`：`argon2id` 密码哈希、Access JWT（2 小时）+ 可吊销 Refresh Token（30 天，SHA-256 存库）、登录限流防爆破
- `server/internal/scanner/`：本地 Google Drive 书库目录只读扫描器
  - 识别 `.txt`、`.md`、`.markdown`、`.pdf`、`.zip` 单文件；
  - **智能识别图文文件夹小说**：若子目录内恰有 1 个根目录 `.txt`/`.md` + 图片子目录（如 `images/`），自动索引为 `FOLDER_ZIP` 书目，手机下载时流式实时打包为标准 ZIP（确定性顺序与固定时间戳），直接复用 Android 0.2.1 现有 ZIP 导入引擎保留全部插图；
  - 计算并缓存每个文件的 `(rel_path, size, mtime, sha256)`，仅当 `size` 或 `mtime` 变化时才重算 SHA-256，大书库扫描极快；
  - 支持定时轻量增量扫描（默认每 30 秒，可配置）+ 手动接口触发立即刷新，兼容 Google Drive 桌面版各种文件系统写盘方式。
- `server/internal/httpapi/`：标准库 `net/http` REST 接口、鉴权中间件、流式文件下载（支持 HTTP `Range` 断点续传与 `ETag`）、CORS 配置（允许 Web 端连接）。

### 3.2 SQLite 数据模型（原生多账户隔离）

| 表名 | 核心字段 | 说明 |
|---|---|---|
| `users` | `id`, `username` (UNIQUE), `password_hash`, `role` (`admin`/`member`), `library_subdir`, `status`, `created_at` | `library_subdir` 支持后续多账户各看各自子目录（管理员默认看根目录） |
| `invite_codes` | `code` (PK), `created_by`, `library_subdir`, `max_uses`, `used_count`, `expires_at`, `created_at` | 后续多账户邀请注册预留 |
| `refresh_tokens` | `id`, `user_id`, `token_hash`, `device_name`, `expires_at`, `revoked_at`, `created_at` | 手机/Web 长期免重登与单设备吊销 |
| `library_entries` | `id`, `rel_path` (UNIQUE), `title`, `format` (`TXT`/`MARKDOWN`/`PDF`/`ZIP`), `entry_kind` (`FILE`/`FOLDER_ZIP`), `size_bytes`, `mtime_ns`, `sha256`, `missing`, `updated_at` | 电脑本地书库目录索引缓存（不复制原文件） |
| `reading_progress` | `user_id`, `book_key` (内容 `sha256`), `chapter_index`, `scroll_block`, `scroll_offset`, `percent`, `anchor`, `device_name`, `updated_at` | PK `(user_id, book_key)`；按内容哈希绑定进度，换设备重下同一本书自动续读 |
| `user_settings` | `user_id` (PK), `font_size`, `line_spacing`, `theme`, `reader_mode`, `keep_awake`, `updated_at` | 跨端显示与阅读模式偏好 |

### 3.3 REST API 契约（`/api/v1`）

- **健康检查与发现**
  - `GET /api/v1/health` → `{ version: "0.3.0", mode: "local_folder", registration: "invite_only", serverTime }`
- **认证与账户**
  - `POST /api/v1/auth/login`：`{ username, password, deviceName }` → `{ accessToken, refreshToken, user }`
  - `POST /api/v1/auth/register`：`{ username, password, inviteCode }`（仅启用邀请码时可用）
  - `POST /api/v1/auth/refresh`：`{ refreshToken }` → 轮换新 `accessToken` + `refreshToken`
  - `POST /api/v1/auth/logout`：吊销当前 `refreshToken`
- **电脑书库浏览与下载**
  - `GET /api/v1/books?q=&format=`：返回当前用户可见的电脑书库列表（含 `id`, `title`, `format`, `sizeBytes`, `sha256`, `relPath`, `updatedAt`, 及当前用户该书最新云端进度摘要）
  - `POST /api/v1/books/rescan`：触发立即扫描电脑 Google Drive 同步目录并返回最新数量
  - `GET /api/v1/books/{id}/download`：流式下载原文件（`FILE` 支持 `Range` 断点续传；`FOLDER_ZIP` 实时流式输出 ZIP）
- **进度与阅读设置同步**
  - `GET /api/v1/sync/state?since=<unix_ms>`：增量拉取 `reading_progress` 与 `user_settings`
  - `PUT /api/v1/sync/progress/{bookKey}`：上报单本书进度（携带 `updatedAt`，服务端按 LWW 比较，若服务端更新则返回最新快照由客户端处理）
  - `PUT /api/v1/sync/settings`：上报阅读设置（按 `updatedAt` LWW 合并）

### 3.4 安全边界
1. **严格只读沙箱**：扫描与下载严格校验 `filepath.Clean` 与目录前缀，绝不跟随指向书库目录外的符号链接，绝不修改或删除用户 Google Drive 文件夹中的任何原文件。
2. **认证强制保护**：除 `/api/v1/health` 与登录/注册接口外，所有书库列表、下载和同步接口必须携带有效 `Bearer accessToken`；登录接口按 IP 限流防爆破。
3. **局域网/Tailscale 友好**：支持直接用 `http://192.168.x.x:8080` 或 `http://100.x.y.z:8080` 访问，无需申请域名与证书；同时预留可选 TLS 证书参数以便未来公网部署。

---

## 4. Android 与 Web 客户端同步设计

### 4.1 Android 端（`android/`）

1. **轻量网络层（零臃肿依赖）**：
   - 新增 `com.yueye.reader.sync.SyncModels.kt`、`SyncSessionStore.kt`、`SyncApiClient.kt`（基于 Android 标准 `HttpURLConnection` + `org.json` + 协程 `Dispatchers.IO`，零新增大型第三方依赖）。
   - 新增 `res/xml/network_security_config.xml` 并在 `AndroidManifest.xml` 声明 `INTERNET` 权限与网络配置，支持直连局域网 / Tailscale 的 `http://` 地址（并在设置页标明「局域网 / Tailscale 直连」）。
2. **本地书籍元数据向后兼容扩展**：
   - `Book` 与 `meta.json` 新增可选字段：`contentSha256: String? = null`、`remoteBookId: String? = null`、`progressUpdatedAt: Long = 0L`。
   - 所有既有 `0.2.0` / `0.2.1` 本地书无需迁移即可正常离线阅读；导入新书时顺带记录原文件 `contentSha256`，方便同本书跨端匹配进度。
3. **设置页：我的电脑书库连接**：
   - 在「设置」Tab 新增「电脑书库同步」卡片：
     - 输入电脑服务地址（如 `http://192.168.1.8:8080`）、用户名、密码 → 测试连通并登录；
     - 已登录后显示连接地址、账号、上次同步时间、「立即同步进度与设置」与「退出登录」。
4. **导入页：浏览电脑书库并一键下载离线**：
   - 在「导入」Tab 顶部新增「**从我的电脑书库导入**」入口（已登录时点开进入电脑书库列表页，支持搜索、按格式筛选、下拉/点击刷新扫描电脑目录）；
   - 每本书明确标注「已离线」或「点击下载（大小 / 格式）」；点击下载后流式落到临时文件，直接复用 `0.2.1` 既有 `ImportRepository`（TXT / MD / 智能图文 PDF / ZIP）入库并绑定 `contentSha256`；
   - 下载完成后彻底离线，关电脑、断网都能正常看。
5. **进度与阅读设置自动双向同步（不阻塞离线体验）**：
   - **打开书籍时**：若已登录且电脑在线（2 秒超时快速失败，绝不拖慢离线开书），拉取该书最新进度；若远端 `updatedAt > 本地 updatedAt` 且位置不同，自动定位并给出轻量提示；
   - **翻页防抖保存 / 退出阅读时**：始终先写本地 `meta.json`，再后台异步静默上报；电脑关机或离线时静默记录待同步标记，下次连上电脑自动补传；
   - **阅读设置同步**：字号、行距、主题、阅读模式（左右分页/上下滚动）、屏幕常亮按 `updatedAt` 双向同步。

### 4.2 Web 端（`src/`）

- 新增 `src/lib/syncClient.ts`：对接同一套 `/api/v1` API；
- `SettingsView.tsx` 新增「电脑书库同步」连接/登录卡片与「立即同步」按钮；
- `ImportView.tsx` 新增「从电脑书库导入」面板（已登录时列出电脑书库，点击拉取直接进入 Web 阅读器，复用 0.2.1 PDF 图文提取与排版）；
- 已登录时自动同步阅读设置与跨端阅读进度；未登录时 100% 保持现有纯本地原型行为。

---

## 5. 分阶段实施路线与验收门禁（0.3.0）

| 阶段 | 内容 | 验收门禁 |
|---|---|---|
| **阶段一：Go 本机书库服务 (`server/`)** | 实现 SQLite WAL、多账户鉴权、只读目录扫描与图文文件夹流式打 ZIP、REST API、局域网/Tailscale 地址自动探测与一键启动脚本 | `go test ./...` 全部通过（覆盖多账户隔离、路径穿越防护、文件夹 ZIP 确定性打包、Token 轮换/吊销、进度 LWW 合并）；编译产出 `artifacts/yueye-server-windows-amd64.exe`（并同步验证 Linux `amd64`/`arm64` 交叉编译） |
| **阶段二：Android 同步客户端** | `SyncApiClient`、`SyncSessionStore`、`network_security_config`、设置页登录卡片、电脑书库浏览与一键下载、进度/设置双向同步与离线补传 | Android 单元测试 + `:app:lintDebug`（0 错误）+ `:app:assembleDebug`（`0.3.0 / versionCode 4`） |
| **阶段三：Web 同步客户端** | `syncClient.ts`、设置页登录与立即同步、导入页拉取电脑书库、进度/设置双向同步、版本号升级 `0.3.0` | `pnpm test`、`pnpm run typecheck`、`pnpm run build` 全部通过 |
| **阶段四：本机 + 真机端到端实测与交付** | 在当前 Windows 电脑启动 `yueye-server.exe` 指向测试书库目录，通过局域网 / ADB `adb reverse` 连接真机（`22041216C / xaga`）与浏览器：实测登录 → 刷新电脑书库 → 下载图文 PDF 到手机离线读 → 手机翻至第 17 章同步进度 → Web 端拉取进度一致 → 断开服务端验证手机纯离线可读与重连补传；`adb logcat -b crash` 零崩溃 | 归档 `artifacts/yueye-0.3.0-debug.apk` 与 `artifacts/yueye-server-windows-amd64.exe`，输出 `docs/APP-0.3.0-VERIFICATION.md` |
