# 阅页 Android MVP 架构方案与评审

- 文档状态：0.1 可实施基线；0.2 增补见 [APP-0.2.0-PLAN.md](../../docs/APP-0.2.0-PLAN.md)。Drive 文件夹下载与 Picker 授权边界仍须真机原型验收，不能按本方案文字直接宣称支持。
- 评审范围：Kotlin + Jetpack Compose 原生 Android；TXT / Markdown 单本 200 万字以上、多本离线、Markdown 本地图片、Drive 选文件/文件夹后整本下载、本机进度、白色竖向滚动阅读。
- 需求依据：[PRODUCT.md](../../PRODUCT.md)、[prototype_plan.md](prototype_plan.md)。
- 证据时间：2026-12-07。Google API 可能变化，实施时以文末官方链接和真机结果复核为准。

## 1. 评审结论

**主体可行，瓶颈不在 Compose，而在“大文件不要整体加载、图片不要整体解码、Drive 不要越过用户选择范围”。**

| 决策 | 结论 | 理由 / 前置条件 |
|---|---|---|
| 只做单本连续竖向滚动 | 0.2 调整 | 0.2 保留原分页并新增滚动模式；两者共用有序 Block、章节与章内锚点，目录和上下章仍是位置操作。 |
| 导入时流式解析一次并生成章节索引 | 采用 | 阅读时按章读取，不能每次启动扫描 200 万字；不得把全文常驻内存。 |
| 原文、图片与派生索引分离 | 采用 | 原文可重解析，索引可重建；不需要“原文件 + 全文数据库 + 全文字符串”三份重复存储。 |
| 正文预解析为轻量 Block，阅读时局部排版 | 采用 | Markdown 的行内语法按可见块处理，图片只保留描述符；避免每帧解析 Markdown。 |
| 图片以文件懒加载，限制采样尺寸 | 采用 | Compose 图片按目标 px 解码；限制缓存与并发；图片必须离线保存。 |
| Drive 自建 Compose 选择界面 + REST | 首选 | 能统一文件与文件夹选择、展示图片授权状态、避免 Picker 的浏览器往返限制。 |
| Drive Picker 作为可选路径 | 有条件验证 | 官方支持移动应用 Picker 和 `allow_folder_selection=true`，但它只允许 `drive.file`，文件夹所选范围与 API 下载权限必须真机验证。 |
| 只请求 `drive.file` | 采用 | 仅导入用户选择的文件/文件夹；不请求全盘 `drive` 或 `drive.readonly`。 |
| 文件夹内未选择/未授权图片 | 不静默忽略 | 先展示缺失清单并允许补齐授权；无法自动取得时给出可操作错误，不能把缺图当成功离线。 |
| 本机保存进度、不建账号后端 | 采用 | 首版无跨设备同步；Drive 账号只用于授权与导入，不用于标识书库主键。 |

**不建议的捷径**：WebView 装整本 HTML、把全文塞进一个 TextView/一个 Lazy item、整个 JSON 解析、图片直接 `BitmapFactory.decodeFile` 后缓存原图、使用已停用的 Google Drive Android API、请求全盘 scope 换取文件夹遍历。它们都能做出演示，但无法满足长文、多书和离线目标。

## 2. 目标与非目标

### 2.1 首版必须实现

1. 本地书库：封面（无封面时标题回退）、最近阅读、导入进度/结果、继续阅读、删除。
2. 导入 TXT/Markdown 与同目录图片；保存后断网可读。
3. 自动分章、章节目录、跳章、上一章/下一章。
4. 0.2 默认原分页阅读，可切换滚动模式；字号、行距、日间/夜间/护眼主题、屏幕常亮。
5. 每本书保存章节、章内位置、页内像素偏移和少量定位上下文；重启恢复。
6. Google Drive 应用内授权，选择文件或文件夹，整本下载；失败可重试、可取消。

### 2.2 首版明确不做

- 跨设备进度同步、账号体系、书城、搜索全文、批注、朗读、翻译、OCR、EPUB。0.2 的 PDF 仅本机导入，不做 OCR/云端转换。
- 左侧翻页仿真、自动翻页、漫画分页。
- Markdown 表格、公式、脚注、任务列表等完整 CommonMark/GFM 渲染；保留原文本并降级展示。
- 在线图片、HTML/CSS/脚本执行、远程链接加载。
- Drive 后台自动同步、修订历史、冲突合并、实时监听远端变化。
- 云端备份、多用户切换、分享导出、广告和支付。
- 应用内 WebView Picker；官方说明移动版 Picker 在默认浏览器显示，不能假定可嵌入 WebView。

## 3. 推荐技术与模块边界

Kotlin、Compose、Material 3、Coroutine/Flow、Room、WorkManager、OkHttp + kotlinx.serialization。编码嗅探/编码转换使用成熟库（例如 juniversalchardet），Markdown 解析优先评估已有库，首版只生成支持子集，不为“完整 Markdown”引入重排版引擎。

```text
app
├─ ui/library       书库、导入入口、进度与错误状态
├─ ui/drive        授权说明、账号、文件/文件夹浏览、授权补齐
├─ ui/reader       白色竖向滚动、目录、阅读设置、常亮
└─ ui/settings     阅读偏好、存储用量、关于
core
├─ model           Book / Chapter / Block / Progress / DriveItem
├─ parser          TXT 解码、流式行读取、分章、Markdown 子集
├─ repository      BookRepository / ImportRepository / DriveRepository
├─ importer        下载计划、断点续传、两阶段落盘、重解析
├─ reader          章节读取、进度锚点、图片请求
└─ storage         Room、受控文件目录、原子替换、schema 版本
data
├─ local           Room DAO、FileBookStore
├─ drive           DriveRestApi、授权/令牌、Picker 适配器（可选）
└─ work             ImportWorker、解析 Worker
```

依赖方向：UI → repository/use-case → 接口；Drive REST、Room、文件系统位于 data 层。ViewModel 不持有 Activity、Context 或 Bitmap。阅读器只接收稳定的 bookId/chapterId/锚点，不接收整本 Book 对象。

## 4. 导入、解析与索引流水线

### 4.1 统一状态机

`PLANNED → DOWNLOADING → DOWNLOADED → PARSING → READY`；存在缺失图片时停在 `READY_MISSING_IMAGES`。`FAILED/CANCELLED` 可从任一阶段进入。

失败状态必须带 `stage`、可读原因、是否可重试、已保留的断点。应用被杀后从持久化任务记录恢复；不能仅靠内存 Flow 表示导入。

### 4.2 下载阶段

1. 生成新的 `bookId` 与 staging 目录，记录 Drive 账号、文件 ID、文件名、大小、MIME、版本标识（若可得）。
2. 文件按原相对路径保存到 `staging/<relativePath>`，路径规范化后必须仍在 staging 内；拒绝 `..`、绝对路径、异常符号链接。
3. 单文件通过 Drive `files.get(alt=media)` 流式写临时 `.part` 文件；边写边校验长度，完成后原子改名为正式文件名。断点续传只在服务端确认支持时使用，否则从头重试当前文件。
4. 对文件夹建立有限深度的遍历与下载计划。限制文件数、总字节、单文件字节、图片数量；先预览大小，再让用户确认。限额不能只做 UI 提示，repository 必须强制。
5. 先下载全部 TXT/Markdown 与可达图片，再解析正文；图片与正文的相对关系不能丢。
6. 缺图时导入进入 `READY_MISSING_IMAGES` 而不是完整 `READY`，书库与阅读器明确提示并允许补齐；不能静默显示空白，也不能把缺图计为验收通过。

### 4.3 TXT 解析

- 逐块读取字节（建议 64–128 KiB），用增量解码器处理 UTF-8/GB18030 等，不能整文件 `readBytes()` 后转字符串。
- 规范换行、BOM；不要一次性 `split("\n")` 生成数十万字符串。
- TXT 仅识别用户允许的章节标记：`第X章`、`第X回`、`卷/篇`；不把“节”、普通序号或任意短行当章节标题。识别器按行扫描，保留原始行。
- 整本没有任何有效章节标记时，必须作为**整本单章**，标题回退为书名或“正文”，目录只有这一项；不得生成“第 N 节”等伪章节。
- 阅读分块与章节分离：无论是否存在章节，正文都可按 20–40 KiB 的内部 Block 分段读取和定位，但 Block 不进入章节目录、不改变章节数量。块大小需在真机上根据排版内存调整。
- 每章记录 UTF-8 字节起止、字符偏移、标题、序号。大章或单章整本仍在阅读时按 Block/可见范围读取，不能把全章字符串常驻。

### 4.4 Markdown 解析

- 使用流式 Block 解析，不构建整份 AST；支持标题、段落、分割线、引用、列表的基础展示，以及 `![alt](images/x.jpg)`、`<img src="images/x.jpg">`。
- 行内强调、链接、行内代码在 Block 内处理；不支持的结构降级为原文本，不能让内容消失。
- `<img>` 只解析允许的属性（`src`、`alt`、可选 `title`）；禁止 HTML/JavaScript 执行和远程 URL。
- 图片引用按“相对 Markdown 所在目录”规范化，大小写按 Android 文件系统实际规则处理；不依据正文拼接工作目录。
- URL 百分号解码、查询串、`file://` 默认拒绝；首版只接受书籍目录内相对路径。失败图进入显式错误状态，不无限重试。
- 图片引用在解析时登记到 manifest，便于导入阶段校验缺失文件和阅读阶段按需加载。

### 4.5 两阶段提交与恢复

- staging 完成后才写入 Room 的 `READY` 元数据；缺图时写入 `READY_MISSING_IMAGES`。未完成书籍在书库显示为可继续导入。
- 解析失败保留原文和错误，用户可重试解析；不能删除唯一原文。
- 重新导入产生新 bookId 或显式“替换内容并保留进度”的独立事务，不能半途覆盖当前正在阅读的书。
- 定期把章节索引、图片 manifest、任务记录写入 Room；大事务分批，避免一次事务卡顿。

## 5. 存储格式与数据模型

### 5.1 存储布局

```text
filesDir/books/<bookId>/
  source.txt | source.md         原始文本，保留以便重解析
  images/...                    下载后的本地图片，保持相对层级
  manifest.json                 版本、相对路径、MIME、大小、SHA-256、Drive 来源
```

- 原文保留一份；Room 只存元数据、章节/块索引和进度，不重复存全文。
- 图片按引用懒加载，不复制成 Bitmap 存数据库。
- 文本块、索引、断点使用 Room；封面和图片使用文件。缓存（缩略图、图片解码缓存）可清理，不能是唯一副本。
- `source` 和 `manifest` 完成前使用 staging 目录；读者只能看到 `READY` / `READY_MISSING_IMAGES` 数据。

### 5.2 Room 实体（建议字段）

```kotlin
data class Book(
  val id: String,                 // UUID，不随 Drive 账号变化
  val title: String,
  val format: BookFormat,         // TXT, MARKDOWN
  val sourcePath: String,
  val parserVersion: Int,
  val importState: ImportState,
  val chapterCount: Int,
  val createdAt: Long,
  val lastReadAt: Long?,
  val storageBytes: Long
)

data class Chapter(
  val bookId: String,
  val index: Int,
  val title: String,
  val startOffset: Long,          // UTF-8 字节偏移
  val endOffset: Long,
  val blockStartIndex: Int
)

data class TextBlock(
  val bookId: String,
  val chapterIndex: Int,
  val indexInChapter: Int,
  val startOffset: Long,
  val endOffset: Long,
  val kind: BlockKind,
  val rawText: String?             // 可空；常规段落保存原文，长块按范围读取
)

data class ImageRef(
  val bookId: String,
  val chapterIndex: Int,
  val blockIndex: Int,
  val relativePath: String,
  val alt: String,
  val existsLocally: Boolean,
  val width: Int?,
  val height: Int?
)

data class ReadingProgress(
  val bookId: String,
  val chapterIndex: Int,
  val blockIndex: Int,
  val charOffsetInBlock: Int,
  val scrollPx: Int,
  val anchorSnippet: String,
  val anchorHash: Long,
  val updatedAt: Long,
  val layoutSignature: String        // 字号/行距/宽度/版本
)

data class ImportTask(
  val id: String,
  val bookId: String,
  val stage: ImportStage,
  val planJson: String,
  val completedItemsJson: String,
  val totalBytes: Long,
  val downloadedBytes: Long,
  val errorCode: String?,
  val retryable: Boolean
)
```

索引字段根据实现调整，但必须满足：`bookId + chapterIndex` 可定位、章内块按顺序遍历、进度可恢复到可见内容。`manifest.json` 保存文件清单与哈希，供完整性检查和缺图定位。

## 6. 阅读器与进度恢复

### 6.1 渲染

- 每章一个 `LazyColumn`；标题、段落、图片、引用等各为独立 item，图片 item 根据内容高度占位。
- 只加载当前章附近块；上一章/下一章跳转重新设置 `LazyListState`。章与章之间共享同一阅读设置。
- 字体缩放使用 `sp`，行距使用可调倍数；系统字体缩放不破坏 48dp 触控目标。
- 常亮使用阅读界面生命周期内的 `FLAG_KEEP_SCREEN_ON`，离开阅读界面或进入后台恢复系统行为，不申请额外权限。
- 白色日间、夜间、护眼三套明确配色；白色是默认且保持正文优先。

### 6.2 图片懒加载

- 图片 item 进入预加载窗口才请求；离开窗口取消请求并释放引用。
- 先用文件头读取尺寸，再用目标显示尺寸和屏幕密度计算 `inSampleSize`，避免把 4000×3000 图片解成 48MP Bitmap。
- 推荐同时只允许 2–4 个图片解码任务；限制解码缓存（例如 16–32 MiB，按真机内存调整），使用有界 LRU。
- 等比例显示，限制最大显示高度；保留原始文件用于点击查看时的高分辨率按需解码。
- 解码在后台调度器执行；损坏、超大、缺图均显示可读占位，不能让阅读器崩溃。

### 6.3 进度算法

1. 停止滚动后保存：`chapterIndex + blockIndex + block 内字符偏移 + scrollPx + 前后短锚点`。
2. 重启优先按 bookId/chapter/block 加载；用 `scrollToItem` 恢复 item，再用 `scrollBy` 微调 `scrollPx`。
3. 若索引重建导致 block 变化，用字符偏移和锚点片段重新定位；全文 hash 变化时降级到章首并提示，不能假装精确恢复。
4. 布局签名变化时优先恢复“同一内容锚点”，像素值只作为近似值。
5. 进度写入采用短防抖（约 300–500 ms）加节流（约 1–2 秒）；退出、切后台和书籍切换时强制落盘。Room 写入走 IO dispatcher。

## 7. 关键接口

```kotlin
interface BookRepository {
  fun observeLibrary(): Flow<List<Book>>
  suspend fun getBook(bookId: String): Book?
  suspend fun chapters(bookId: String): List<Chapter>
  suspend fun block(bookId: String, chapterIndex: Int, blockIndex: Int): TextBlock?
  suspend fun imagePath(bookId: String, relativePath: String): File?
  suspend fun saveProgress(progress: ReadingProgress)
  suspend fun progress(bookId: String): ReadingProgress?
}

interface ImportRepository {
  fun observe(taskId: String): Flow<ImportTask>
  suspend fun plan(request: ImportRequest): ImportPlan
  suspend fun start(plan: ImportPlan): String
  suspend fun retry(taskId: String)
  suspend fun cancel(taskId: String)
  suspend fun repairMissingImages(taskId: String)
}

interface DriveRepository {
  suspend fun currentAccount(): DriveAccount?
  suspend fun authorize(scopes: List<String>): AuthResult
  suspend fun listFolder(parentId: String, pageToken: String?): DrivePage
  suspend fun download(fileId: String, destination: File, progress: (Long) -> Unit)
  suspend fun resolveShortcut(file: DriveFile): DriveFile?
}
```

界面错误统一映射为 `AUTH_REQUIRED`、`PERMISSION_DENIED`、`NOT_FOUND`、`QUOTA`、`NETWORK`、`STORAGE_FULL`、`UNSUPPORTED_TYPE`、`IMAGE_MISSING`、`PARSER_FAILED`。401 只允许一次受控刷新/重试，404 不重试，403 不无限重试。所有网络调用可取消；刷新令牌失败回到重新授权，不弹无限循环。

## 8. Google Drive 可行性与安全评审

### 8.1 三条路径对比

| 路径 | 文件选择 | 文件夹选择 | 优势 | 风险 / 结论 |
|---|---|---|---|---|
| 自建 Compose UI + Drive REST | 可 | 可 | 一套界面、可校验图片、可做下载计划 | 需处理分页、scope、错误；**推荐主线** |
| 官方桌面/移动 Picker + REST | 支持 | 官方有 `allow_folder_selection=true` | Google UI、用户选择成本低 | 只允许 `drive.file`，浏览器回调，文件夹后代授权需实测 |
| Google Drive Android API | 历史方案 | 历史方案 | 旧代码可能熟悉 | 官方已标注弃用并停止服务；**禁止新用** |

### 8.2 Picker 能确认的事实

根据官方[移动/桌面 Picker 文档](https://developers.google.com/workspace/drive/picker/guides/desktop-mobile-picker?hl=zh-cn)和[概览](https://developers.google.com/workspace/drive/picker/guides/overview?hl=zh-cn)：

1. 移动应用 Picker 会跳转默认浏览器，并通过回调 URL 返回应用。
2. 可选 `allow_folder_selection=true` 允许同时选择文件夹。
3. 这类应用只能使用 `drive.file`，不能与其他 scope 组合。
4. 该模式是 OAuth URL 参数 + HTTP 重定向，不是可直接嵌入的 Android 原生 View。

**不能直接推断**：选择文件夹返回后，应用能自动列出并下载文件夹内任意 TXT 和图片。必须真机验证：返回体包含什么、文件夹 ID 是否可直接用于 `files.list(q="'<id>' in parents")`、未在 Picker 中逐项授权的图片能否读取、401/403 如何处理。若无法满足，就退回“自建 Compose 文件夹浏览，用户确认下载计划”，或要求用户补齐图片授权。

### 8.3 两条实现路线与文件夹回退

**路线 A：自建 Compose 选择器（主线）**

1. 请求 `drive.file`，按官方选择器流程打开授权页或系统浏览器，让用户明确选择/授权目标文件或文件夹。
2. 将选择结果映射为 `DriveFile(id, name, mimeType, parents, size, shortcutDetails)`；文件夹进入 `ImportPlan`，TXT/Markdown 作为候选正文。
3. 用 `files.list` 分页枚举已获授权文件夹的子项，遇到 403 记录 `PERMISSION_DENIED` 子项，不假装遍历成功。
4. 先列计划：正文、图片、缺失/无权限项、总大小；用户确认后流式下载。
5. 若目标图片无权限，提供“重新选择/补齐授权”，仅补齐缺失项后进入 `READY`。

**路线 B：Picker（可选实验）**

1. 按官方移动流程构造 OAuth URL，仅 `drive.file`，设置 `trigger_onepick=true`；文件场景按需 `allow_multiple=true`，文件夹场景设置 `allow_folder_selection=true`。
2. 系统浏览器回调返回后校验一次性状态，解析选中的文件/文件夹 ID。
3. 尝试对文件夹执行 `files.list`。**若可列出并下载全部候选项**，走相同下载计划；**若只能列出部分、返回空或子项下载 403**，保留已选正文并标记缺图，切换到路线 A 补齐授权。
4. Picker 不得与 `drive.readonly` 等 scope 混用；若产品要求无弹窗浏览整个 Drive，本方案不满足，应由用户明确接受额外权限或调整目标。

**共同约束**：`drive.file` 是逐文件/逐项授权，不是全盘浏览权。自建 UI 的根列表、共享驱动、快捷键、文件夹枚举能力必须用真实账号测试，不能只测一个自己创建的文件夹。
- 文件/文件夹使用稳定 ID；`files.list` 必须分页，不能拿第一页当全部。
- 下载只读取 blob 内容；Google Docs/Sheets/Slides 不是 TXT/Markdown，明确提示不支持，不擅自转换。
- 快捷键需解析 `shortcutDetails.targetId/targetMimeType`，否则可能把快捷方式当正文或文件夹。

### 8.4 OAuth 与令牌安全

- 使用 Google Identity 当前推荐的 Android 授权方式；Credential Manager 负责用户身份，Google API 的 Drive scope 通过授权客户端请求。不要使用已弃用的 `GoogleAuthUtil.getToken` 反模式。
- 若采用 Picker，严格按其移动流程处理 `state`、PKCE（流程要求时）、回调 scheme、一次性 transaction；回调校验失败立即丢弃，不接受其他应用伪造的选择结果。
- 令牌只保存在进程内或 Android Keystore 保护的安全存储；不得写日志、SharedPreferences 明文、Room、备份文件或 Git。
- 不把 client secret 放进 APK。Android OAuth client 不是“密钥”；APK 可被提取，安全边界是包名/签名绑定、最小 scope 和用户授权，而非隐藏字符串。
- 只请求导入所需 scope；设置页提供撤销授权/断开账号。撤销后保留已离线书籍，不假装还能继续下载。
- 429/5xx 使用指数退避 + jitter，尊重 `Retry-After`；403 权限错误不按网络错误重试。
- 文本和图片路径都做规范化与大小限制；禁止远程图片 URL，避免 SSRF、越界读取和恶意 HTML。

## 9. Google Cloud 配置步骤

### 9.1 用户/实施者需要提供

1. 最终 Android applicationId（建议在项目创建时固定，例如 `com.<用户命名>.yueye`，不能由架构文档擅自决定）。
2. 调试签名证书 SHA-1；若发布，还需发布/Play App Signing SHA-1。
3. 一个 Google 账号作为 OAuth 测试用户。
4. Drive 中用于验收的 TXT、Markdown、同目录图片和至少一个测试文件夹。
5. 真机 Android 版本、Google Play services 版本、可用存储空间。

### 9.2 控制台步骤

1. 在 [Google Cloud Console](https://console.cloud.google.com/) 创建项目，关联结算账号（Drive API 配额按项目计费/限额，是否收费以当前 Google Cloud 政策为准）。
2. “API 和服务 → 库”启用 **Google Drive API**。若实现 Picker，再启用 **Google Picker API**。
3. 配置 OAuth 同意屏幕：用户类型先用 **External**（个人 Gmail 通常如此）；填写应用名、支持邮箱、开发者联系方式、隐私政策链接（若要求）。
4. 发布状态先设 **Testing**，把验收 Google 账号加入测试用户；Testing 状态只有测试用户可调用需要授权的 API。测试用户上限以当前控制台为准，个人自用通常添加本人即可。
5. “凭据 → 创建凭据 → OAuth 客户端 ID → Android”：填写包名和 SHA-1。调试 APK 使用 debug keystore 的 SHA-1，发布 APK 使用实际发布证书 SHA-1。
6. 若需要 Picker 的 Web/浏览器回调能力，按官方移动 Picker 文档创建对应 Web client/回调配置；不要用“Web application”替代 Android client 去调用 Drive REST。
7. scope 在同意屏幕声明 `https://www.googleapis.com/auth/drive.file`。代码运行时也只请求该 scope。
8. 若创建 API key，限制到 Android 应用（包名 + SHA-1）并只允许所需 API；Android 客户端 REST 调用通常用 OAuth token，不能把 API key 当授权替代品。
9. 不把任何 secret、令牌或 `google-services.json` 中的敏感配置提交 Git；客户端 ID 可按项目政策放入资源，secret 不得放入。
10. 测试模式下 token/刷新行为、同意页和错误信息需真机验证；发布前按 Google 当前要求完成验证和隐私披露。

参考：[OAuth 应用状态](https://developers.google.com/identity/protocols/oauth2/production-readiness/overview?hl=zh-cn)、[Android 客户端认证与 SHA-1](https://developers.google.com/android/guides/client-auth?hl=zh-cn)、[Drive scope 选择](https://developers.google.com/workspace/drive/api/guides/api-specific-auth?hl=zh-cn)。

## 10. 真机测试与验收

### 10.1 测试矩阵

| 类别 | 用例 | 通过标准 |
|---|---|---|
| 规模 | 2,000,000–3,000,000 中文字 TXT，含 500+ 章 | 首次导入完成；目录可跳；内存不随全文线性增长 |
| 规模 | 单章 20–50 万字、无章节标记 200 万字 | 无标记时目录仅“整本单章”，内部 Block 定位有效；滚动无长时间 ANR |
| 格式 | UTF-8、GB18030、BOM、CRLF | 中文不乱码，章节边界正确 |
| Markdown | `![](images/x.jpg)`、`<img>`、缺图、损坏图 | 可见图片正确；缺图/损坏图不崩溃 |
| 多书 | 5 本以上不同书与图片 | 书库/进度互不串扰，可删除单本 |
| 进度 | 中途杀进程、重启、改字号、改行距 | 恢复同一内容附近；布局变化不丢书 |
| Drive 文件 | 授权、下载、取消、断网、401、403、404、429 | 状态明确；可恢复；无无限重试 |
| Drive 文件夹 | 单文件、多层目录、图片、快捷键、分页、大文件夹 | 下载计划完整；权限边界符合预期 |
| Picker | 文件选择、`allow_folder_selection=true`、回调取消、伪造回调 | 真机记录结果；不能只凭文档判定 |
| 存储 | 空间不足、导入中断、重复导入、删除 | 不破坏已 READY 书籍；staging 可清理 |
| 阅读 | 快速滚动、图片快速进出、后台/前台、常亮 | 无 OOM、无卡死、图片及时释放 |
| 安全 | 撤销授权、换账号、路径穿越样本、日志扫描 | 离线书仍可读；无令牌泄露；无越界文件访问 |

### 10.2 性能预算（建议验收门槛）

- 200 万字导入在目标真机上目标 ≤ 60 秒，至少必须可取消且显示阶段进度；最终以实测为准。
- 阅读器稳态 PSS 不随已读字数持续上升；目标比基线增长 ≤ 30–50 MiB，图片峰值另记。
- 跳章目标 ≤ 500 ms；进度恢复目标 ≤ 1 秒。
- 快速滚动无 ANR；连续滚动 10 分钟 PSS 回落后不持续单调增长。
- 大章节、长图片和低内存设备单独测；不能用模拟器小样本代替。

### 10.3 必做工具

- Android Studio Profiler / Perfetto：记录导入、解析、滚动、图片解码与 GC。
- `adb shell dumpsys meminfo <package>`：比较基线/导入后/滚动后的 PSS。
- Macrobenchmark 或可重复脚本：固定样本、冷启动、跳章、滚动。
- 记录 APK 版本、applicationId、签名 SHA-1、设备型号、Android 与 Play services 版本、样本文件大小/编码。

## 11. 风险登记与回退

| 风险 | 影响 | 应对 / 回退 |
|---|---|---|
| Picker 文件夹选择不等于全内容授权 | 无法整包离线 | 先做 1 天真机 spike；不通过则主线改 Compose + REST，用户补齐图片授权 |
| `drive.file` 不能枚举预期目录 | 文件选择可用但文件夹浏览受限 | 主线先让用户授权目标文件夹；列出计划时对 403 项标记无权限并允许补齐；仍不满足则回退具体文件选择，不扩大 scope 静默绕过 |
| 超大章节或长行 | 内存峰值、布局卡顿 | 分块、限制单块大小、长行按可见区排版；必要时二次拆分 |
| 中文编码误判 | 乱码且章节错位 | 多编码评分、人工覆盖编码、保留原文可重解析 |
| 图片巨大或数量多 | OOM、存储耗尽 | 文件清单预检、采样解码、并发/缓存上限、导入前容量检查 |
| Drive 下载限流 | 导入慢/失败 | 有界并发、指数退避、断点任务、可重试 |
| 文本索引重建 | 进度漂移 | parserVersion + 锚点恢复；不保证跨内容变更精确恢复 |
| 真机签名与 Cloud 配置不一致 | 授权失败 | 统一 debug/release 签名流程，输出 SHA-1 核对清单 |
| 后台任务被系统终止 | 导入中断 | WorkManager + 持久化断点；前台导入时显示可取消通知并遵循平台 FGS 类型限制 |
| 测试账号/同意页状态变化 | 真机偶发授权失败 | 固定测试用户，记录当前 scope 与错误码，不用日志记录令牌 |

## 12. 实施顺序与关卡

1. **Spike：Drive 权限**。用临时最小 APK 验证文件选择、文件夹枚举、图片下载、撤销授权；输出真机结果，决定 Picker 是否值得保留。
2. **Spike：长文**。生成 200 万字段落，验证流式解码、章节索引、分块读取与内存曲线。
3. **数据层**：Room schema、文件目录、两阶段导入、任务恢复。
4. **阅读器**：章节 LazyColumn、Markdown 子集、图片懒加载、进度锚点。
5. **Drive 接入**：授权、文件/文件夹 UI、下载计划、错误映射。
6. **设置与验收**：主题/字号/行距/常亮、真机矩阵、性能预算、安全检查。

每个关卡不通过就缩小范围或调整方案，不能把未验证的 Drive 行为包装成已完成功能。

## 13. 官方依据

- [Picker 概览：Web 与移动/桌面差异、移动版仅 drive.file](https://developers.google.com/workspace/drive/picker/guides/overview?hl=zh-cn)
- [移动/桌面 Picker 集成、allow_folder_selection、浏览器回调](https://developers.google.com/workspace/drive/picker/guides/desktop-mobile-picker?hl=zh-cn)
- [Drive API scopes 与逐文件 drive.file](https://developers.google.com/workspace/drive/api/guides/api-specific-auth?hl=zh-cn)
- [files.list 查询与分页](https://developers.google.com/workspace/drive/api/reference/rest/v3/files/list?hl=zh-cn)
- [下载文件：files.get alt=media](https://developers.google.com/workspace/drive/api/guides/manage-downloads?hl=zh-cn)
- [Drive 快捷键](https://developers.google.com/workspace/drive/api/guides/shortcuts?hl=zh-cn)
- [Android OAuth client 与 SHA-1](https://developers.google.com/android/guides/client-auth?hl=zh-cn)
- [请求附加 scopes](https://developers.google.com/identity/sign-in/android/additional-scopes?hl=zh-cn)
- [OAuth 测试/发布状态](https://developers.google.com/identity/protocols/oauth2/production-readiness/overview?hl=zh-cn)
- [Android 共享存储/文档选择器](https://developer.android.com/training/data-storage/shared/documents-files?hl=zh-cn)
- [Compose 列表状态](https://developer.android.com/develop/adaptive-apps/cookbook/recyclerview-state?hl=zh-cn)
- [Google Drive Android API 已弃用](https://developers.google.com/android/reference/com/google/android/gms/drive/Drive)
