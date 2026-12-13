# 阅页 1.0.0-alpha.1 技术设计稿（分段导入、自动归类与增量同步）

> 定位：MVP（`0.4.0`）已完成单文件解析、精排、分页与跨端同步闭环。正式进入 Alpha 阶段（`1.0.0-alpha.1`），解决连载追更与分卷导入的核心痛点——**分段导入书籍并自动归类到同一本书**，支持乱序补档、跨格式混拼、新章空白防覆盖、可逆分段管理与电脑书库增量拉取。
> 状态：**已敲定（Approved）**，作为 `1.0.0-alpha.1` 全端开发、自动化测试与真机验收的权威基线文档。

---

## 1. 基线、目标版本与已敲定决策

| 项目 | 约定 |
|---|---|
| 接手基线 | `0.4.0`（Android `versionCode = 5`, `versionName = "0.4.0"`；Go Server `0.4.0`；Web `0.4.0`） |
| 目标版本 | Android `versionName = "1.0.0-alpha.1"`, `versionCode = 6`；Go Server `1.0.0-alpha.1`；Web `1.0.0-alpha.1` |
| 覆盖范围 | **全端统一演进（Android + Go Server + Web）**，兼容既有 `0.4.0` 旧书与 `0.4.0` 同步客户端 |

### 已敲定的 6 项核心产品与架构决策
1. **全端统一支持**：Android、Go Server（电脑书库）与 Web 端共享同一套书名提取、逻辑书键（`seriesKey`）、分段快照与确定性合并语义；本地导入与电脑书库均可分段追加，跨端阅读进度不因追加章节而断裂。
2. **智能自动归类交互**：
   - 高置信匹配（同基础书名、同书库分段目录、或书内「追加章节」）直接自动归入，并在底部弹出带 **「撤销 / 另存新书」** 快捷操作的提示条；
   - 纯章节文件名（如 `第6-10章.docx`、`02.txt`）或模糊多候选时弹出「选择归属书籍」对话框，供用户选书或新建书籍；
   - 书架详情内直接提供 **「追加章节」** 定向导入入口。
3. **确定性章节重排、去重与新章空白保旧**：
   - 有明确章号按 `(卷号, 章号)` 升序自动重排（支持乱序补档），无章号按导入顺序追加；
   - 重复章节内容一致时静默跳过，内容有变更时默认以新版覆盖并提示「新增 / 更新 / 跳过」数量；
   - **硬约束**：新章节实质空白（无图片且去除重复标题后无有效正文）时，**绝不覆盖已有正文，自动保留旧章节内容**。
4. **跨格式混拼与多选批量导入**：
   - 同一本书支持混拼不同格式分段（TXT / Markdown / PDF / DOCX / 图文 ZIP），各分段图片按 `seg_<segmentId>/` 命名空间隔离，互不覆盖；
   - Android SAF 与 Web 端支持一次多选多个文件，自动按书名聚类归入各自书籍。
5. **电脑书库轻量归组与增量拉取**：
   - Go Server 支持「同书分段子目录」与「同名平铺文件」归组，严格防护分类子目录（如 `科幻/三体.txt`、`科幻/球状闪电.txt`）不被误合并；
   - 客户端按逻辑书聚合展示「有新分段」，点击后仅按 `sha256` 差量下载未导入的分段并自动合并；
   - 跨端进度同步升级为稳定的 `seriesKey` + `chapterTitle` + `anchor` 三重定位，同时向后兼容 `0.4.0` 旧客户端。
6. **完整可逆分段管理**：
   - 底层采用**「分段快照 + 确定性合并物化」**架构，阅读器零侵入、零额外运行时开销；
   - 书籍详情支持查看已导入分段清单、单独删除或拆出误导分段（剩余章节自动无损重算）；书架支持手动合并两本书与重命名书籍。

---

## 2. 核心架构：「分段快照 + 确定性合并物化」存储模型

```mermaid
flowchart TD
    A["导入入口<br/>SAF多选 / 书内追加 / 电脑书库增量 / Web多选"] --> B["格式解析器<br/>TXT / MD / PDF / DOCX / ZIP"]
    B --> C["ChapterSanitizer<br/>剥离目录与空章"]
    C --> D["SeriesTitleParser & Matcher<br/>基础书名提取 + 书库匹配"]
    D -->|高置信 / 定向追加| E["自动归入目标书<br/>提示条支持撤销与另存新书"]
    D -->|纯章节名 / 模糊多候选| F["弹窗选书或新建"]
    D -->|无匹配且有书名| G["新建书籍<br/>书名为清洗后基础书名"]
    E & F & G --> H["落盘分段快照<br/>Android: segments/seg_xxx.json<br/>Web: IndexedDB segmentStore"]
    H --> I["BookSegmentMerger<br/>章号排序 + 去重覆盖 + 新章空白保旧"]
    I --> J["确定性物化<br/>source.txt + meta.json + 进度锚点重对齐"]
    J --> K["现有阅读器零侵入读取<br/>分页 / 滚动 / 同步"]
```

### 2.1 Android 存储布局（`filesDir/books/<bookId>/`）
- `segments/<segId>.json`：保存单个分段的 `SegmentSnapshot`（字段：`segmentId`, `sourceName`, `format`, `sha256`, `remoteBookId`, `importedAt`, `segmentLabel`, `chapters: List<BookParser.StructuredChapter>`）。
- `seg_<segId>/...`：该分段携带或提取的所有图片目录（例如 `seg_a1b2c3/images/01.png`）；合并时写入 `StructuredBlock.Image.path`，不同分段即使同为 `image1.png` 也完全隔离；删除或拆出分段时可直接安全清理对应 `seg_<segId>/` 目录。
- `meta.json`：
  - 新增 `seriesKey: String` 与 `segments: List<SegmentMeta>`（轻量清单：`id`, `sourceName`, `format`, `sha256`, `remoteBookId`, `importedAt`, `chapterCount`, `firstChapterTitle`, `lastChapterTitle`）；
  - `parserVersion` 升级为 `BookParser.INDEX_VERSION = 6`。
- **正文容量上限**：单分段仍维持 `BookParser.MAX_BODY_BYTES = 12 MiB` 安全护栏；合并后整书物化上限新增 `BookParser.MAX_MERGED_BODY_BYTES = 32L * 1024 * 1024`（`32 MiB`）。
- **`0.4.0` 旧书无损懒升级**：
  - 既有 `0.4.0` 单文件书籍保持零感知可读；
  - 首次向其追加分段、打开分段管理或参与手动合书时，自动调用 `BookParser.extractStructuredChapters(source, chapters, blocks)` 从当前 `source.txt` 懒生成初始分段快照 `seg_legacy` 并写入 `segments/seg_legacy.json`（旧图片保留原相对路径不搬迁，确保已有引用不失效）。

### 2.2 Web 端存储分层（规避 `localStorage` 5 MiB 配额）
- 新增 IndexedDB 模块 `src/lib/segmentStore.ts`（库名 `yueye-segments`，或复用独立 objectStore），持久化每个分段的 `BookSegmentSnapshot`（含结构化章节文本与分段元数据）。
- `localStorage` 中的 `Book` 仅保留轻量元数据与阅读物化视图：新增 `seriesKey?: string`、`segments?: BookSegmentMeta[]`，以及合并物化后的 `content`、`chapterCount`。既有 `ReaderView` 与 `pagination.ts` 零改动即可直接阅读。

---

## 3. 三端一致的书名归一化、分段提取与匹配规则（`SeriesTitleParser`）

Android（Kotlin）、Go Server（Go）、Web（TypeScript）必须实现**完全等价**的算法，并通过同一套跨端测试向量校验 `seriesKey` 字节一致。

### 3.1 预处理与分段标记迭代剥离
1. **输入预处理**：
   - 去除文件扩展名（`.txt` / `.md` / `.markdown` / `.pdf` / `.docx` / `.zip`，忽略大小写）；
   - 全角空格（`\u3000`）、全角括号 `（）【】`、全角波浪线 `～` 与长破折号归一化为半角或标准空格，收敛连续空白。
2. **迭代剥离尾部/括号分段标记**（从右向左最多迭代 4 轮，每次剥离后记录被剥离的片段拼接为 `segmentLabel`）：
   - **范围章节**：
     - `第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[-~—至到]\s*第?\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回卷节篇话集]`
     - `[0-9]+\s*[-~—至到]\s*[0-9]+\s*[章回卷节篇话集]`
   - **单章/单卷**：
     - `第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回卷节篇话集部册]`
     - `(?:卷|部|篇)\s*[0-9零〇一二三四五六七八九十百千万两]+`
   - **英文分段**（忽略大小写）：
     - `(?:Part|Pt|Vol|Volume|Ch|Chapter|Book|Ep)\s*\.?\s*[0-9]+(?:\s*[-~]\s*[0-9]+)?`
   - **分隔符/括号后的附加段**（必须前置空格/下划线/连字符或成对括号，防止误切书名本体如《三体》《活着》）：
     - `(?:上|中|下|终|完结|大结局|序章|序言|楔子|尾声|后记|番外[0-9一二三四五六七八九十]*|续[0-9一二三四五六七八九十]*)`
   - **尾部纯序号**：
     - `[_\-\s·]+(?:[0-9]{1,3})$` 或 `[\(\[（【]\s*[0-9]{1,3}\s*[\)\]）】]$`
3. **书名规范化与逻辑书键 `seriesKey`**：
   - 去掉首尾空白、分隔符 `- _ ·` 与书名号 `《》` 后得到 `baseTitle`；
   - `normalizedTitle`：去掉所有空白、书名号及常见标点（`· - _ : ：`）并转小写；
   - `seriesKey = "series:" + sha256Hex(utf8(normalizedTitle)).substring(0, 16)`（当 `normalizedTitle` 为空时为空字符串）；
   - `isPureSegmentName = normalizedTitle.isEmpty()`（如 `第6-10章.docx`、`02.txt`）。
4. **单章无显式标题自动回填**：
   - 当某分段解析后仅有 1 章、且该章 `title` 等于原文件去扩展名后的完整名称（说明正文内部无章标题），若提取到非空 `segmentLabel`（如 `第15章`、`番外一`），自动以 `segmentLabel` 替代该章标题，使其可正常参与章号排序。

### 3.2 三档置信度匹配（`matchTargetBook`）
给定待导入文件的 `ParsedSeriesName` 与本地书架已有 `books`：
1. **`EXACT`（高置信自动归入）**：
   - `!parsed.isPureSegmentName`，且书架中存在唯一一本 `book.seriesKey == parsed.seriesKey`（或归一化书名完全一致）；
   - 或调用方已显式传入 `targetBookId`（如书内「追加章节」或电脑书库同一逻辑书分组下载）。
2. **`AMBIGUOUS`（需弹窗选书）**：
   - `parsed.isPureSegmentName == true`（纯章节文件名，无法靠文件名判断归属）；
   - 或 `seriesKey` 命中多本同名书；
   - 或未精确命中但存在前缀包含关系（如 `三体全集` vs `三体`）的候选书。
3. **`NONE`（直接新建书籍）**：
   - `!parsed.isPureSegmentName` 且书架无任何精确或模糊候选，直接以 `parsed.baseTitle` 为书名创建新书。

### 3.3 跨端一致性测试向量（Android / Go / Web 必测）

| 输入文件名 | `baseTitle` | `segmentLabel` | `isPureSegmentName` | 备注 |
|---|---|---|---|---|
| `星海纪元 第1-3章.docx` | `星海纪元` | `第1-3章` | `false` | 空格+范围章节 |
| `星海纪元_02.txt` | `星海纪元` | `02` | `false` | 尾部纯序号 |
| `星海纪元（番外一）.md` | `星海纪元` | `番外一` | `false` | 全角括号附加段 |
| `《星海纪元》-Part 2.pdf` | `星海纪元` | `Part 2` | `false` | 书名号+英文分段 |
| `星海纪元-上.txt` | `星海纪元` | `上` | `false` | 分隔符后附加段 |
| `三体.txt` | `三体` | `""` | `false` | 普通完整书名（不误切） |
| `第6-10章.docx` | `""` | `第6-10章` | `true` | 纯章节名，触发弹窗选书 |
| `03.txt` | `""` | `03` | `true` | 纯序号，触发弹窗选书 |

---

## 4. 确定性章节合并引擎（`BookSegmentMerger`）

```mermaid
flowchart LR
    S["有序分段列表<br/>按 importedAt 升序"] --> K["提取每章排序键与去重键<br/>(volNum, chapNum) 或 normTitle"]
    K --> M{"是否已有同键章节?"}
    M -->|否| ADD["加入结果集<br/>stats.added++"]
    M -->|是| E{"新章是否实质空白?"}
    E -->|是| KEEP["硬约束：保留旧章<br/>stats.skippedBlank++"]
    E -->|否| H{"新旧内容哈希相同?"}
    H -->|是| SKIP["静默跳过<br/>stats.skipped++"]
    H -->|否| UPD["用新章覆盖旧章<br/>stats.updated++"]
    ADD & KEEP & SKIP & UPD --> SORT["确定性排序<br/>卷首序/图 → 有章号按(vol,章)升序 → 无章号按导入序"]
```

### 4.1 排序与去重规则
1. **章号解析**：从章标题识别中文数字（`零〇一二三四五六七八九十百千万两`）与阿拉伯数字，提取 `(volumeNum: Int?, chapterNum: Int?)`。
2. **去重键 `dedupeKey`**：
   - 有明确章号时使用 `chap:<vol ?: 0>:<chap>`；
   - 无明确章号时使用 `title:<normalizeTitle(chapter.title)>`。
3. **实质空白判定 `isEffectivelyEmpty(chapter)`**：
   - 若包含任意 `IMAGE` 块 → 判定为**非空**（`false`）；
   - 过滤掉与 `chapter.title.trim()` 完全一致的纯标题重复段落以及 `RULE` 分隔线后，若剩余文本块去空白后的总字符数为 `0` → 判定为**实质空白**（`true`）。
4. **冲突处理优先级**（同一 `dedupeKey` 冲突时按顺序执行）：
   - **硬约束**：若 `isEffectivelyEmpty(newChapter) == true` 且已有旧章非空 → **强制保留旧章**，`stats.skippedBlank++`；
   - 计算章节内容规范哈希（按各块 `kind` + 去首尾空白文本 / `imagePath` 计算 SHA-256）；若与旧章相同 → 静默跳过，`stats.skipped++`；
   - 否则用新版替换旧章，`stats.updated++`（旧分段快照仍独立保存在磁盘/IndexedDB，后续若删除新分段可无损恢复旧章内容）。
5. **稳定排序规则**：
   - 组 0：卷首序言 / 卷首插图（如 `卷首插图`、`序言`、`楔子`）；
   - 组 1：有明确章号的章节，按 `(volumeNum ?: 0, chapterNum)` 升序；
   - 组 2：无章号的正文章节，保持分段 `importedAt` 升序及段内原序。
6. **整文件 SHA-256 幂等**：若待导入文件的 `sha256` 已存在于目标书 `segments` 中，直接拦截跳过并提示「该文件已导入过《书名》」。

### 4.2 合并后阅读进度无损重对齐
每次合并、删除分段或拆出分段重建 `source.txt` 后，按以下优先级重对齐原阅读位置：
1. 在新章节列表中匹配原阅读章标题（或同 `(volumeNum, chapterNum)`）；
2. 若在目标章（或全书）内命中原 `anchor` 文本前缀，精准定位到对应 `block` 索引；
3. 若原章被删除则兜底钳制到 `[0, chapters.lastIndex]`；
4. 使用 `0.4.0` 字符数加权公式重新计算 `percent` 并原子写回 `meta.json`。

---

## 5. Android 端改造清单（`android/`）

| 状态 | 文件 | 核心职责与改造点 |
|---|---|---|
| `[NEW]` | `core/SeriesTitleParser.kt` | 书名剥离、分段副标题提取、`seriesKey` 计算、三档匹配 `matchTargetBook`、纯章节名识别 |
| `[NEW]` | `core/BookSegmentMerger.kt` | `SegmentSnapshot` JSON 序列化/反序列化、章号解析、`isEffectivelyEmpty`、确定性合并、图片前缀重写 |
| `[MODIFY]` | `core/BookParser.kt` | `INDEX_VERSION = 6`；新增 `MAX_MERGED_BODY_BYTES = 32L * 1024 * 1024`；`writeStructured` 支持 `maxBytes` 参数；新增 `extractStructuredChapters` 用于旧书懒快照 |
| `[MODIFY]` | `data/BookStore.kt` | `Book` 与 `meta.json` 扩展 `seriesKey`、`segments`；`ImportRepository` 支持分段快照暂存、`seg_<id>/` 图片隔离、自动归类与批量多选导入；`BookRepository` 新增 `appendSegment`、`removeSegment`、`detachSegmentToNewBook`、`mergeBooks`、`renameBook` 与进度重对齐 |
| `[MODIFY]` | `sync/SyncModels.kt` | `RemoteBook` 新增 `seriesKey`、`seriesTitle`、`segmentLabel`、`segmentOrder`；新增 `RemoteSeries`；`RemoteProgress` 新增可选 `chapterTitle` |
| `[MODIFY]` | `sync/SyncCoordinator.kt` | 进度同步 `bookKey` 优先使用 `book.seriesKey`（兼容旧 `contentSha256` 迁移）；拉取远端进度支持 `chapterTitle` + `anchor` 重定位；新增 `syncRemoteSeries` 按分段 `sha256` 差量下载并自动合并 |
| `[MODIFY]` | `ui/LibraryScreen.kt` | 接入 `OpenMultipleDocuments` 多选导入；高置信自动归入弹出底部提示条支持「撤销 / 另存新书」；模糊/纯章节名弹出归类选择对话框；书架详情新增「追加章节」「已导入分段管理（查看/删除/拆为新书）」「合并到其他书」「重命名」；修复第 412 行 `Icons.AutoMirrored.Filled.Article` 弃用警告；版本文案更新为 `1.0.0-alpha.1` |
| `[MODIFY]` | `ui/RemoteLibraryScreen.kt` | 顶部支持「按书分组 / 按文件」视图切换；分组卡片展示服务端分段数与本地同步状态（「已全部同步」/「有 N 份新章节」/「未离线」），一键增量下载合并 |
| `[MODIFY]` | `app/build.gradle.kts` | `versionCode = 6`，`versionName = "1.0.0-alpha.1"` |

---

## 6. Go Server 书库分组与跨端同步协议（`server/`）

| 状态 | 文件 | 核心职责与改造点 |
|---|---|---|
| `[NEW]` | `internal/series/series.go` | 与 Android/Web 完全一致的 `ParseFileName`、`NormalizeTitle`、`SeriesKey` 与目录归组判定 `ResolveDirectoryGroups` |
| `[MODIFY]` | `internal/config/config.go` | `AppVersion = "1.0.0-alpha.1"` |
| `[MODIFY]` | `internal/db/db.go` | `Store.migrate` 通过 `PRAGMA table_info` 幂等迁列：`library_entries` 新增 `series_key`、`series_title`、`segment_label`、`segment_order`；`reading_progress` 新增 `chapter_title` |
| `[MODIFY]` | `internal/scanner/scanner.go` | 保留 `isIllustratedBookDir` 不变；扫描后对非 `FOLDER_ZIP` 目录执行 `ResolveDirectoryGroups`，写入分组字段 |
| `[MODIFY]` | `internal/httpapi/httpapi.go` | `/api/v1/health` 返回 `1.0.0-alpha.1`；`GET /api/v1/books` 保留 `books`（含新字段）并新增 `series` 聚合列表；`PUT /api/v1/sync/progress/{bookKey}` 支持可选 `chapterTitle` |

### 6.1 分类目录防护规则（`ResolveDirectoryGroups`）
对同一相对子目录 `dirRel`（非根目录 `""`）下扫描到的文件集合：
1. 若文件数 `>= 2`，且**所有文件**均满足以下任一条件：`isPureSegmentName == true` 或 `NormalizeTitle(baseTitle) == NormalizeTitle(dirName)` → 判定为**同书分段目录**，全部归入以 `dirName` 计算的 `seriesKey`（按 `segmentLabel` 内章号或文件名自然排序生成 `segmentOrder`）；
2. 否则（例如 `科幻/三体.txt` 与 `科幻/球状闪电.txt`）→ 判定为**分类目录**，每个文件各自按自身的 `baseTitle` 计算 `seriesKey`（根目录平铺的 `三体 第1-5章.docx` 与 `三体 第6-10章.docx` 仍自动聚入同一 `seriesKey`）。

### 6.2 `GET /api/v1/books` 兼容扩展格式
```json
{
  "books": [
    {
      "id": "entry_1",
      "title": "星海纪元 第1-3章",
      "format": "DOCX",
      "entryKind": "FILE",
      "sizeBytes": 42100,
      "sha256": "...",
      "relPath": "星海纪元/星海纪元 第1-3章.docx",
      "fileName": "星海纪元 第1-3章.docx",
      "updatedAt": 1796790000000,
      "seriesKey": "series:a1b2c3d4e5f60718",
      "seriesTitle": "星海纪元",
      "segmentLabel": "第1-3章",
      "segmentOrder": 1
    }
  ],
  "series": [
    {
      "seriesKey": "series:a1b2c3d4e5f60718",
      "title": "星海纪元",
      "segmentCount": 2,
      "totalBytes": 89500,
      "formats": ["DOCX", "MARKDOWN"],
      "updatedAt": 1796790050000,
      "segments": ["..."],
      "progress": {
        "bookKey": "series:a1b2c3d4e5f60718",
        "chapterIndex": 2,
        "chapterTitle": "第3章 远航",
        "percent": 31.5,
        "anchor": "..."
      }
    }
  ],
  "total": 2,
  "lastScanAt": 1796790060000
}
```

---

## 7. Web 端改造清单（`src/`）

| 状态 | 文件 | 核心职责与改造点 |
|---|---|---|
| `[MODIFY]` | `package.json` | `"version": "1.0.0-alpha.1"` |
| `[MODIFY]` | `src/types.ts` | 新增 `BookSegmentMeta`、`BookSegmentSnapshot`、`MergeStats`；`Book` 新增 `seriesKey?: string`、`segments?: BookSegmentMeta[]` |
| `[NEW]` | `src/lib/series.ts` | 与 Android / Go 一致的书名提取、`seriesKey`（Web Crypto / 纯 TS SHA-256 同步实现以便单测与即时匹配）及三档置信度匹配 |
| `[NEW]` | `src/lib/segmentMerger.ts` | 确定性合并引擎（章号排序 + 重复更新 + 新章空白保旧 + 物化 Markdown 正文与 `chapterCount` + 阅读进度重对齐） |
| `[NEW]` | `src/lib/segmentStore.ts` | IndexedDB 分段快照存储与清理 |
| `[MODIFY]` | `src/store.tsx` | 扩展分段导入、追加章节、删除/拆出分段、手动合书、重命名书籍、电脑书库按系列增量同步 |
| `[MODIFY]` | `src/lib/syncClient.ts` | 解析 `series` 字段；进度同步改用 `seriesKey`（兼容旧 `contentSha256`）并携带 `chapterTitle` |
| `[MODIFY]` | `src/components/ImportView.tsx` | 本地文件选择器开启 `multiple` 多选，自动聚类归类；展示「撤销 / 另存新书」提示条及模糊/纯章节名选书弹窗；电脑书库支持按书分组与增量拉取 |
| `[MODIFY]` | `src/components/LibraryView.tsx` | 书籍操作菜单新增「追加章节」「分段管理（查看/删除/拆为新书）」「合并到其他书」「重命名」 |
| `[MODIFY]` | `src/components/SettingsView.tsx` | 版本文案更新为 `1.0.0-alpha.1` |

---

## 8. 四阶段开发路线、门禁命令与本机环境注意事项

### 8.1 开发阶段划分
1. **阶段一：三端共享算法与测试向量**：完成 `SeriesTitleParser` / `series.go` / `series.ts` 与 `BookSegmentMerger` / `segmentMerger.ts`，全部跨端测试向量与「新章空白保旧」单测通过。
2. **阶段二：Android 存储、同步与完整 UI**：完成 `BookParser`、`BookStore`、`SyncCoordinator`、`LibraryScreen`、`RemoteLibraryScreen` 与 `build.gradle.kts` 升级，通过 Android 全套门禁。
3. **阶段三：Go Server 与 Web 端齐步**：完成 Go Server 分组/迁列/API 与 Web 端 IndexedDB 分段管理/UI，通过 Go + Web 全套门禁，并验证 Go Windows/Linux 交叉编译。
4. **阶段四：真机端到端验收与归档**：在真机联动本机 `yueye-server` 与 Web 完成全矩阵实测并产出交付物。

### 8.2 三端自动化门禁命令
- **Android**：
  ```powershell
  cd d:\阅读\android
  $env:GRADLE_USER_HOME="d:\阅读\android\.gradle-home"
  .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe"
  ```
- **Go Server**：
  ```powershell
  cd d:\阅读\server
  $env:CGO_ENABLED="0"
  go test -v ./...
  go build -trimpath -ldflags="-s -w" -o ..\artifacts\yueye-server-windows-amd64.exe .\cmd\yueye-server
  # 交叉编译验证：
  $env:GOOS="linux"; $env:GOARCH="amd64"; go build -o $env:TEMP\yueye-server-linux-amd64 .\cmd\yueye-server
  $env:GOOS="linux"; $env:GOARCH="arm64"; go build -o $env:TEMP\yueye-server-linux-arm64 .\cmd\yueye-server
  ```
- **Web**：
  ```powershell
  cd d:\阅读
  pnpm test
  pnpm run typecheck
  pnpm run build
  ```

### 8.3 本机环境与约束备忘
1. **严禁回滚既有未提交改动**：工作区存在 `0.3.0` 与 `0.4.0` 的未提交演进代码，严禁执行 `git reset`、`git checkout --` 或覆盖既有功能。
2. **零重型依赖**：Android DOCX 仅使用 `ZipInputStream` + `XmlPullParser`（含现有 `SaxPullParserAdapter` JVM 桩测试回退），Web 端不引入重型文档框架。
3. **本机工具链**：本机无真实 Python（仅为 WindowsApps stub），合成测试样本生成与脚本请使用 `node`（Node.js）及 `msedge.exe --headless --print-to-pdf`。
4. **沙盒路径权限**：`yueye-server` 子进程在当前沙盒下对 `%USERPROFILE%\.gemini\...` 无写权限；真机联调时的临时服务器数据/书库目录可建在工作区临时目录（如 `d:\阅读\.verify-tmp`），验收完毕后务必彻底删除。
5. **隐私与仓库洁净**：严禁将任何个人真实书籍名称、正文或截图写入 `d:\阅读\` 仓库；所有验收全部使用合成、非敏感样本。

---

## 9. 真机端到端验收矩阵与最终交付物

验收设备：`22041216C / xaga`（Android 14，ADB `8XLJ5HMBY9K7EY5T`），配合 `adb reverse tcp:8080 tcp:8080`。

| 编号 | 验收场景（全部使用合成非敏感样本） | 核验要点 |
|---|---|---|
| **1** | **自动归类 + 乱序补档 + 修订更新 + 新章空白保旧** | 依次导入 `星海纪元 第1-3章.docx`、`星海纪元 第7-9章.md`、`星海纪元 第4-6章.txt`（附带第 3 章修订版与第 2 章空白占位）→ 自动归为同一本《星海纪元》，共 9 章按 1–9 升序排布；第 3 章更新为修订版；**第 2 章保留原正文未被空白覆盖**；事先停在第 2 章阅读进度，追加第 7–9 章后重进阅读器位置零偏移；弹窗提示条「撤销 / 另存新书」可用。 |
| **2** | **多选批量导入 + 无书名弹窗 + 跨格式图片隔离** | 一次多选多份分段文件及纯 `第10-12章.pdf` → 纯章节名触发选书弹窗并手动归入《星海纪元》；不同分段均含同名 `image1.png` 时各自正常显示、互不覆盖。 |
| **3** | **可逆分段管理 + 手动合书 + 重命名** | 打开《星海纪元》分段管理，删除/拆出其中一份分段 → 章节数与正文精确回退且无报错；创建两本测试书测试手动合并与重命名。 |
| **4** | **电脑书库分组防误合 + 增量拉取 + 跨端进度同步** | 电脑书库放置分类目录（`科幻/alpha_a.txt`、`科幻/alpha_b.txt`）与同书目录（`云端纪事/第1-2章.docx`、`云端纪事/第3-4章.md`）→ 分类目录不误合；同书目录聚合显示「有新分段」，增量拉取仅下载新增分段；Android ↔ Server ↔ Web 同步追加章节后的阅读进度精准对齐。 |
| **5** | **稳定性与环境清理** | `adb logcat -b crash -d` 零 `yueye` 崩溃；停止临时服务、移除 `adb reverse`、删除工作区临时目录与真机 `/sdcard/Download/yueye-test/`。 |

### 最终归档交付物
1. `d:\阅读\artifacts\yueye-1.0.0-alpha.1-debug.apk`
2. `d:\阅读\artifacts\yueye-server-windows-amd64.exe`
3. `d:\阅读\docs\APP-1.0.0-ALPHA-VERIFICATION.md`（附各端单测/构建输出、真机实测指标与验证结论）
