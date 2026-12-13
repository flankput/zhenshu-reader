# 阅页 0.4.0 技术设计稿（智能分章清洗、中文长文精排与 DOCX 原生导入）

> 定位：基于 `0.3.0` 真机实测暴露出的「文前章节目录误切空章」「长段中文阅读排版粗糙」「分页模式长段溢出与章尾卡顿」「缺少 Google Docs 最佳导出格式 DOCX 原生支持」四大痛点，进行**全端（Android + Go Server + Web）阅读内核与排版体验升级**。
> 状态：**已敲定（Approved）**，作为 `0.4.0` 开发与验收的权威基线文档。

---

## 1. 基线、目标版本与已敲定决策

| 项目 | 约定 |
|---|---|
| 接手基线 | `0.3.0`（Android `versionCode = 4`, `versionName = "0.3.0"`；Web `0.3.0`；`yueye-server` `0.3.0`） |
| 目标版本 | Android `versionName = "0.4.0"`, `versionCode = 5`；Web `0.4.0`；`yueye-server` `0.4.0` |
| 覆盖范围 | **全端齐步 + 自动修复旧书**：Android、Go Server 与 Web 同步演进，已导入旧书打开时自动重索引清理空章，跨端排版设置向后兼容 `0.3.0` |

### 已敲定的 5 项核心产品与架构决策
1. **输入格式策略（零 OAuth 复杂度）**：主导入路径继续沿用 Google Docs 导出后经系统文件选择器（SAF）或电脑端 `yueye-server` 导入；**新增 `.docx` 原生导入**（Google Docs 导出 DOCX 比 PDF 天然保留标题层级、自然段边界与无损原图，从源头消除 PDF 硬折行与页眉页脚噪声）。
2. **统一分章清洗策略**：自动识别并剥离文前冗余「章节目录 / 字数统计」区块（App 自带可跳转目录），同时兜底禁止生成空章、改用字符数加权进度，并将滚动模式章尾分隔文案统一为 `—— 本章完 ——`。
3. **中文长文精排与 Markdown 完整渲染**：默认开启首行缩进两字（可开关），新增段距、页边距、无衬线/衬线字体选择；Android 补齐行内加粗/斜体/删除线/行内代码/链接与小节标题/引用/列表渲染，并引入 `BlockTextCache` 块预取缓存消除快速滑动时的高度跳动。
4. **分页模式体验精化**：对超长自然段按中文句末标点自动切片分页，消除分页模式下单页内嵌上下滚动的割裂感；移除每章末尾强制停顿的空白 `ChapterFooter` 页，实现平滑跨章翻页；并修复图片页点击左右翻页区误触大图灯箱的问题。
5. **跨端设置同步与旧书迁移**：SQLite `user_settings` 与 `/api/v1/sync/settings` 幂等扩展排版字段（`first_line_indent`、`paragraph_spacing`、`horizontal_margin`、`font_family`）；`BookParser.INDEX_VERSION` 升至 `5`，打开旧书时自动迁移清洗空章并重对齐进度锚点。

---

## 2. 0.3.0 真机实测证据与根因诊断

### 2.1 实测环境与测试样本说明
- **验收设备**：`22041216C / xaga`（Android 14），运行已安装的 `com.yueye.reader` `0.3.0`（`versionCode = 4`）。
- **关于 `.gdoc` 源文件说明**：用户指定的 `小棠生活日记-20261204-1911.gdoc` 为 Google Drive 桌面版虚拟快捷方式（188 字节占位文件，Windows 本地读取报 `Incorrect function`，且当前环境 `gdrive` CLI 访问 Google API 受代理网络影响返回 502）。本次采用以下两份高保真样本在真机完成端到端实测：
  1. **样本 A（同盘真实多章图文长文 ZIP）**：总正文 `177,971` 字节（`59,089` 非空白字符，7 章，121 个自然段，平均每段 `488` 字，单段最长 `5,347` 字；含 `4.72 MB` PNG 插图 1 张），打包为标准图文 ZIP 导入。
  2. **样本 B（复现 Google Docs 导出特征的合成带目录 PDF 与 MD）**：文首包含「章节目录」及 7 条带字数后缀（`（1681 字）` 等）的目录项，后接 7 章含 `###` 小节、`>` 引用、`**加粗**` 及长自然段的合成正文，渲染为文字层 PDF（`247.7 KB`）与对照 MD（`36.7 KB`）导入。

### 2.2 真机实测观测指标与现象
| 实测对象 | 实测观测结果与量化指标 |
|---|---|
| **样本 B（带目录 PDF）** | 7 章正文在 `meta.json` 中膨胀为 **15 章**：第 `[0]` 章仅含 `"章节目录"` 5 字节；第 `[1]..[7]` 章全部为 `blockStart == blockEnd`（0 block、0 字节）的空章；滚动模式开篇连续刷屏 `第 112/113/114/115 章 …（1681 字）` 与 `—— 第 2/3/4/5 章完 ——`；分页模式翻入空章显示 `本章暂无内容`；刚读到正文第 1 章（第 9/15 章）时，底部与书库即虚高显示 **全书 56% / 55%**。 |
| **样本 A（真实 7 章长文 ZIP）** | 1) 卷首插图被单独切为第 `[0]` 章（`chars=64`），总章数变为 8 章；<br>2) 第 4–6 章单章仅 6 个 block，单段高达 `3,716`–`5,365` 字符，第 5 章全章 `8,381` 字在分页模式下仅分出 **5 页**，单页塞入 `1,712` 字导致文本框溢出屏幕，必须靠内嵌 `verticalScroll` 上下滑动；<br>3) 在插图页点击屏幕右侧翻页区时，因 `SampledImage` 占满横宽且拦截点击事件，会误触弹出大图灯箱而非翻页；<br>4) 全文无首行缩进、段距紧、大段纯文字阅读压迫感强；`adb logcat -b crash` 全程 **0 崩溃**。 |

### 2.3 源码级根因定位表
| 问题域 | 代码位置 | 根因说明 |
|---|---|---|
| **目录误切空章** | `PdfTextReflow.kt:206-289`<br>`BookParser.kt:23-289`<br>`src/lib/chapters.ts:3-31` | 未区分「文前目录清单」与「正文标题」，连续出现的 `第 X 章 …（XXXX 字）` 被逐行切为章节；`BookParser` 与 `PdfTextReflow` 均允许 `blocks.isEmpty()` 的空章入库。 |
| **进度虚高与章尾错误** | `ReaderScreen.kt:106-107`<br>`ReaderScreen.kt:447-455` | `readerProgressPercent` 按 `(chapter + block/blockCount) / chapterCount` 等权均分，7 个空章直接占去 50%+ 进度；滚动模式章尾硬编码 `—— 第 ${chapterIndex + 1} 章完 ——`，与原书章号脱节。 |
| **长段分页溢出与空白章尾页** | `ReaderStreamModel.kt:136-199`<br>`ReaderScreen.kt:567-577` | `paginateChapterBlocks` 遇到 `estimatedHeight >= budget * 0.85` 直接独立成页并依赖内嵌 `verticalScroll`；每章末尾强插空白 `ChapterFooter` 页，打断连续阅读心流。 |
| **排版粗糙与源码裸露** | `ReaderSettings.kt:122`<br>`ReaderScreen.kt:882-939` | 仅支持字号/行距/主题；Android `ReaderBlock` 直接用 `Text(text)` 渲染正文，未解析 `**`、`*`、`###`、`>`、列表与反斜杠；块文本在 `LaunchedEffect` 异步加载前为空字符串，快速滑动时列表项高度从 0 跳变。 |
| **缺少 DOCX 导入** | `BookStore.kt:232-237`<br>`scanner.go:574-587`<br>`src/types.ts:3` | 仅支持 TXT/MD/PDF/ZIP，无法直接接收 Google Docs 导出最干净的 `.docx` 格式。 |

---

## 3. 核心设计一：统一分章清洗引擎（`ChapterSanitizer` / `chapters.ts`）

### 3.1 算法规则（Android 与 Web 双端严格对齐）
在 Android 新增纯 Kotlin 模块 `com.yueye.reader.core.ChapterSanitizer.kt`，并在 Web `src/lib/chapters.ts` 实现完全等价逻辑，作为 `BookParser`、`PdfTextReflow` 与 `DocxImporter` 的统一后处理守门员：

```mermaid
flowchart TD
    A["输入初始章节列表 (Title + Blocks)"] --> B["识别文前冗余目录区块"]
    B --> C{"第 0 章或前导无正文段落是否为目录?<br/>1. 含 '章节目录/目录/Table of Contents' 引导<br/>2. 连续 >= 2 条章节标题行且无正文<br/>3. 含字数后缀/点线页码 或 与后文正文章号重复"}
    C -- "是" --> D["剥离该文前目录区块与对应空标题"]
    C -- "否" --> E["保留卷首内容 (如序言/卷首插图)"]
    D --> F["空章合并与清洗 Pass"]
    E --> F
    F --> G{"当前章 blocks 为空<br/>(或仅含与标题重复的 HEADING)?"}
    G -- "是" --> H["丢弃空章，不生成空 Chapter"]
    G -- "否" --> I["输出有效正文章节"]
```

#### 边界与误伤防护规则
1. **目录特征联合判定（避免误删短日记/目录式正文）**：
   - **情形 A（文前引导式）**：若前导章节或首章开头存在独立引导行 `^(?:章节目录|目录|Contents|Table of Contents)$`（忽略大小写与冒号），其后紧跟的连续 `>= 2` 条无正文章节标题（允许夹杂空行或纯分隔线）判定为冗余目录，整段剥离。
   - **情形 B（无引导头连排目录）**：文首连续出现 `>= 3` 条无正文块（`blocks.isEmpty()`）的相邻章节标题，且满足以下任一特征：
     - 标题末尾带字数或页码标记：如 `（\d+\s*字）`、`\(\d+字\)`、`\.{3,}\s*\d+$`；
     - 目录条目的核心章号（如 `第 112 章`）在后文存在带正文的同名/同号章节。
2. **禁止产生空章**：清洗后任何章节必须至少包含 1 个有效内容块（`PARAGRAPH` / `IMAGE` / `QUOTE` / `LIST_ITEM`），否则不予单独成章（除非全书没有任何内容）。
3. **Markdown 小节降级保护**：`###` 至 `######`（3–6 级标题）解析为章内 `BlockKind.SUBHEADING`，永不触发分章。
4. **卷首插图与序言保护**：如样本 A 首行自带封面/插图而无章节标题时，保留在卷首序章（或若全书仅 1 张卷首图 + 后续章节，保留为「卷首插图」章），不误删。

### 3.2 字符数加权进度与章尾文案
- **Android `readerProgressPercent` 升级**：
  - 按 `Chapter.start .. Chapter.end` 字节/字符跨度为权重，计算全书总有效字符跨度 `totalSpan = chapters.sumOf { (it.end - it.start).coerceAtLeast(1L) }`；
  - 当前进度 = `(已完成章节跨度之和 + 当前章已读块字符跨度) / totalSpan`，彻底消除长短章或序章导致的进度跳跃。
- **章尾分隔文案**：`ReaderScreen` 滚动模式 `StreamItem.ChapterEnd` 统一显示 `—— 本章完 ——`（末章显示 `—— 全书完 ——`），不再拼接易与原书章号混淆的 `第 ${index + 1} 章完`。

### 3.3 已导入旧书自动迁移（`INDEX_VERSION = 5`）
- 将 `BookParser.INDEX_VERSION` 从 `4` 升至 `5`。
- 扩展 `BookRepository.book(id)` 的迁移条件：
  - 既有 TXT / Markdown 书若 `parserVersion < 5`，直接调用 `BookParser.reindex()` 并经过 `ChapterSanitizer` 重建索引；
  - 既有 PDF 书（`pdfPipelineVersion >= 2` 且 `parserVersion < 5`），基于已落盘的 `source.txt` 与旧 `blocks` 元数据，执行纯内存 `ChapterSanitizer` 清洗并写回 `meta.json`（无需重新解析原始 PDF 文件）；
  - **进度锚点重对齐**：迁移后优先按原 `chapter.title`（或 `anchor` 文本前缀）在新章节列表中定位对应的 `chapterIndex` 与 `scroll`，保障老书在 0.4.0 打开后直接从当前在读位置续读且空章自动消失。

---

## 4. 核心设计二：中文长文精排与富文本渲染（Android + Web）

### 4.1 扩展排版偏好模型（`ReaderSettings` / `ReadingSettings`）
| 设置项 | 类型与默认值 | 取值范围 / 选项 | 说明 |
|---|---|---|---|
| `firstLineIndent` | `Boolean = true` | `true` / `false` | 首行缩进 2 个全角汉字宽度；智能跳过标题、小节、引用、列表、图片及已自带 `\u3000\u3000` / 2+ 半角空格的段落 |
| `paragraphSpacingDp` | `Int = 12` | `4..28`（步进 `4`） | 自然段间距，缓解大段文本压迫感 |
| `horizontalMarginDp` | `Int = 22` | `16`（紧凑）/ `22`（标准）/ `30`（宽松） | 左右页边距三档预设 |
| `fontFamily` | `String = "sans"` | `"sans"`（系统默认无衬线）/ `"serif"`（衬线宋体） | 同时作用于正文与标题层级 |

- **UI 分布**：Android `ReaderScreen` 底部设置面板与 `SettingsScreen`、Web `ReaderSettings.tsx` 与 `SettingsView.tsx` 同步新增上述 4 项控件，点击「恢复默认显示」时一并重置。

### 4.2 Android 富文本解析与 `BlockTextCache` 防跳动
1. **扩展 `BlockKind`**：新增 `SUBHEADING`（`###`–`######`）与 `LIST_ITEM`（`- ` / `* ` / `1. ` 列表项），与现有 `PARAGRAPH`、`HEADING`、`IMAGE`、`QUOTE`、`RULE` 共同构成语义化排版块。
2. **行内样式解析器（`MarkdownInlineParser.kt`）**：
   - 将正文与引用文本解析为 Compose `AnnotatedString`：支持 `**粗体**`、`*斜体*`、`~~删除线~~`、`` `行内代码` ``、`[文字](链接)`，以及反转义 `\\([\\`*_\[\]<>!#])` → `$1`；
   - `PARAGRAPH` 在开启 `firstLineIndent` 且非缩进开头时，在渲染层通过 `ParagraphStyle(textIndent = TextIndent(firstLine = (fontSize * 2).sp))` 实现精确 2em 缩进（不污染底层 `source.txt` 与进度锚点 `anchor`）；
   - 中文正文默认配合 `TextAlign.Start` / `LineBreak.Paragraph` 优化断行。
3. **块文本内存缓存与预取（`BlockTextCache`）**：
   - 维护单书有界 LRU 缓存（容量 256 个 `Block`，总文本 `< 2 MB`，退出阅读器自动释放）；
   - `ReaderBlock` 渲染时先同步查 `BlockTextCache`，命中则首帧直接排版出真实高度；未命中时异步读取并触发当前可见块前后 `±8` 块的预读，大幅消除 `LazyColumn` 快速滑动时的高度跳动。

### 4.3 Web 端排版同步
- `src/types.ts` 的 `ReadingSettings` 新增 `firstLineIndent`, `paragraphSpacing`, `horizontalMargin`, `fontFamily`；
- `src/components/reader.css` 通过 CSS 变量 `--reader-indent`、`--reader-para-gap`、`--reader-margin-x`、`--reader-font-family` 驱动；
- `src/lib/markdown.tsx` 保留对 `~~删除线~~`、无序/有序列表的语义化渲染与缩进排除（`blockquote`、`h3`、`li` 不缩进）。

---

## 5. 核心设计三：原生 DOCX 导入流水线（Android + Server + Web）

### 5.1 零重型依赖架构设计
DOCX 本质为标准的 OPC ZIP 包（内含 XML 与图片资源），无需引入 Apache POI 等数 10 MB 重型库。Android 端使用标准 `ZipInputStream` + `XmlPullParser`（`DocxImporter.kt`），Web 端使用轻量 ZIP 解压 + 浏览器原生 `DOMParser`（`src/lib/docx.ts`）。

```mermaid
flowchart TD
    A["输入 .docx 文件 (<= 100 MiB)"] --> B["安全解压校验<br/>(<= 5000 项, <= 512 MB, 防 ../ 穿越)"]
    B --> C["读取 word/_rels/document.xml.rels<br/>建立 rId -> media/* 映射"]
    B --> D["流式解析 word/document.xml"]
    C --> D
    D --> E["段落样式映射:<br/>Heading1/2/标题1/2 -> 分章<br/>Heading3+ -> SUBHEADING<br/>Quote/List -> QUOTE/LIST_ITEM"]
    D --> F["Run 样式映射:<br/>w:b / w:i / w:strike -> 行内标记<br/>a:blip r:embed -> 提取 word/media/*"]
    E --> G["ChapterSanitizer<br/>剥离文前目录并禁空章"]
    F --> H["图片降采样 (<= 1600px) 落盘"]
    G --> I["BookParser.writeStructured 写入 UTF-16LE + meta.json"]
    H --> I
```

### 5.2 安全边界与格式映射细节
- **限额与防护**：单 `.docx` 文件上限 `100 MiB`，ZIP 项数上限 `5,000`，解压总上限 `512 MB`；严格校验 `safeZipPath` 拒绝绝对路径、盘符与 `../`；内嵌图片最长边降采样至 `MAX_RENDER_EDGE = 1600` 并限制总图包大小 `<= 160 MiB`。
- **样式兼容**：兼容 Google Docs 导出 DOCX 与 Microsoft Word 中文模板常见的样式 ID（`Heading1`/`Heading 1`/`1`/`标题 1`、`Heading2`/`标题 2` 等）；若全篇无样式标题，则自动回退到中文文本分章正则（`第 X 章 / 回 / 卷`）。
- **全端接入点**：
  - Android：`ImportRepository`、`LibraryScreen` 导入页新增「Word / DOCX 文档」入口（`MIME: application/vnd.openxmlformats-officedocument.wordprocessingml.document`）、`RemoteLibraryScreen` 新增 `DOCX` 筛选芯片；
  - Go Server：`server/internal/scanner/scanner.go` `detectFileFormat` 新增 `.docx` → `"DOCX"`，并更新 `isIllustratedBookDir` 遇到 `.docx` 时不折叠为 `FOLDER_ZIP`；
  - Web：`src/lib/docx.ts` + `ImportView.tsx` 接入 `.docx` 文件选择与电脑书库拉取。

---

## 6. 核心设计四：分页模式精化（长段切分 + 平滑跨章）

### 6.1 超长自然段句界切片（`PageSlice`）
针对样本 A 实测发现的「单段 5,365 字导致单页溢出被迫内嵌滚动」问题，升级 `ReaderStreamModel.kt` 分页器：
- 当单个 `PARAGRAPH` 块按当前 `fontSize`、`lineSpacing`、`paragraphSpacingDp` 与 `horizontalMarginDp` 计算出的预估行数超过单页可视高度预算时，**不再直接将其锁死为单页**，而是按字符预算在优先句末标点（`。！？…”』`）处拆分为多个虚拟切片 `PageSlice(localBlockIndex, charStart, charEnd)`；
- `ReaderBlock` 支持按 `[charStart, charEnd)` 渲染片段（仅首片段应用 `firstLineIndent`），彻底取消分页模式内的 `Column.verticalScroll`，确保每一页都严丝合缝铺满单屏且无需上下滑。
- **Web 端对齐**：`src/lib/pagination.ts` 保留并动态联动 `settings.fontSize`、`settings.lineHeight`、`settings.paragraphSpacing` 计算单页字符预算，在长段切分时按中文句末标点优先断页。

### 6.2 移除空白章尾页与防图片误触翻页
- **平滑跨章**：移除 `HorizontalPager` 每章末尾独立的空白 `ChapterFooter` 页（`totalPagerPages = contentPageCount`，仅全书最后一章末页保留「全书完 / 返回书库」轻量卡片）；向右翻过本章最后一页直接无缝进入下一章第 1 页，向左翻过本章第 1 页无缝回到上一章末页。
- **图片页翻页手势修正**：在分页模式下，图片点击事件仅在落入 `TapZone.CENTER`（屏幕中部 44% 区域）且未触发翻页时打开大图灯箱；落入左/右 28% 翻页区时优先执行上一页/下一页翻页，消除「在图片页点右侧想翻页却弹出大图」的误触。

---

## 7. 跨端同步与数据库兼容扩展（0.3.0 → 0.4.0）

### 7.1 Go Server SQLite 幂等迁移（`server/internal/db/db.go`）
在 `Store.migrate` 中通过 `PRAGMA table_info(user_settings)` 检测并幂等追加 4 个新列（均设与客户端一致的默认值）：
- `first_line_indent INTEGER NOT NULL DEFAULT 1`
- `paragraph_spacing INTEGER NOT NULL DEFAULT 12`
- `horizontal_margin INTEGER NOT NULL DEFAULT 22`
- `font_family TEXT NOT NULL DEFAULT 'sans'`

### 7.2 REST API 向后兼容约定
- `GET /api/v1/health`：`version` 升级为 `"0.4.0"`。
- `PUT /api/v1/sync/settings` 与 `GET /api/v1/sync/state`：
  - 新增可选 JSON 字段：`firstLineIndent`、`paragraphSpacing`、`horizontalMargin`、`fontFamily`；
  - 若 `0.3.0` 旧客户端上报不含新字段的请求，服务端保留该用户既有的新字段值（或使用默认值），不覆盖重置；旧客户端拉取到含新字段的响应时安全忽略未知字段，保证双版本混用零破坏。

---

## 8. 分阶段实施计划与验收门禁

| 阶段 | 核心交付内容 | 验收门禁 |
|---|---|---|
| **阶段一：分章清洗与 DOCX 核心** | Android `ChapterSanitizer.kt`、`DocxImporter.kt`、字符数加权进度；Web `chapters.ts` 清洗与 `src/lib/docx.ts` | JVM 单元测试覆盖：带字数后缀目录剥离、无引导连排目录剥离、短日记不误杀、DOCX 标题/图片/样式提取与路径穿越防护；Web `pnpm test` 全部通过 |
| **阶段二：Android 排版、分页与迁移** | `MarkdownInlineParser.kt`、`BlockTextCache`、`ReaderSettings` 4 项新配置、长段 `PageSlice` 分页、平滑跨章与图片翻页修正、`INDEX_VERSION = 5` 自动迁移 | Android 单元测试 + `:app:lintDebug`（0 错误）+ `:app:assembleDebug`（`0.4.0 / versionCode 5`） |
| **阶段三：Go Server 与 Web 全功能齐步** | `scanner.go` `.docx` 识别、`db.go` 幂等迁列、`httpapi` 设置兼容；Web 排版 CSS 变量、分页预算联动与设置同步 | `go test ./...` 全部通过；Web `pnpm test`、`pnpm run typecheck`、`pnpm run build` 全部通过 |
| **阶段四：真机端到端实测与交付** | 在真机 `22041216C / xaga` 实测：<br>1) 导入带目录 PDF，验证空章清零（15 章 → 7 章）、进度准确与「本章完」文案；<br>2) 导入 Google Docs 导出 DOCX，验证标题/样式/无损插图完整还原；<br>3) 打开 7 章 59,089 字长文（含 5,365 字单段），验证首行缩进精排、分页切片无溢出、无空白章尾页、图片页翻页不误触；<br>4) 验证旧书打开自动清洗并保留进度、跨端同步新排版设置；`adb logcat -b crash` 零崩溃 | 归档 `artifacts/yueye-0.4.0-debug.apk`、`artifacts/yueye-server-windows-amd64.exe` 与 `docs/APP-0.4.0-VERIFICATION.md` |
