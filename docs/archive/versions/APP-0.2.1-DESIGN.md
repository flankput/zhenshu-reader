# 阅页 0.2.1 技术设计稿

> 定位：从 Codex 接手 `阅页`（Android Kotlin/Compose + Web React/TS）后的 **0.2.1 专项修复与体验升级设计**。
> 状态：**已敲定（Approved）**，作为 0.2.1 开发与验收的权威基线文档。
>
> 本次聚焦两大核心问题：
> 1. **PDF 扫入/导入后的文字与图片问题**（整页截图重复冗余、碎行断句、转义符泄漏、章节正则缺陷、Web 坏图与扫描页丢失）
> 2. **滚动模式不生效 / 体验割裂问题**（Android 单章锁死 + 布局恢复竞态、Web 入口缺失 + 点击工具栏失效 + 图片加载死锁、双端设置页缺陷）

---

## 1. 接手基线与版本目标

| 项目 | 约定 |
|---|---|
| 接手基线 | `main`（已归档 Codex 0.2.0 收尾补丁：`INDEX_VERSION = 3` TXT 偏移修复 + 0.2.0 验证报告与交付 APK） |
| 目标版本 | Android `versionName = "0.2.1"`, `versionCode = 3`；Web `0.2.1` |
| 兼容原则 | 保留既有 TXT / Markdown / ZIP / 文件夹导入能力与旧书可读性；不做云同步、不做 OCR、不引入 Google OAuth |
| 敲定决策 | 1) PDF 默认采用「智能图文提取 + 扫描页自动回退整页图」，零新增第三方依赖，导入页提供可选「保留逐页原版面图」开关以备复杂表格/双栏 PDF；<br>2) Android 滚动模式升级为「全书连续跨章滚动」，阅读器内「Aa 阅读设置」改为半屏 `ModalBottomSheet`，双端统一「左右分页 / 上下滚动」分段控件；<br>3) 先独立归档 0.2.0 收尾基线，再单独提交本设计稿，随后在新对话严格按本文档实施 0.2.1。 |

---

## 2. 问题一：PDF 导入后文字与图片问题

### 2.1 根因诊断（基于源码与 0.2.0 真机证据）

| # | 端 | 根因与代码位置 | 用户实际看到的现象 |
|---|---|---|---|
| P1 | Android | **每页强行追加整页白底截图**：`PdfImporter.kt:38-63` 对每页调用 `PdfRenderer` 渲染整页白底 JPEG，`PdfPages.kt:24` 无条件追加 `![PDF 第 N 页](...)` | 纯文字页也会在正文后反复出现同一页文字的 A4 白底截图；夜间/护眼模式刺眼；真实插图无法内嵌在正文正确位置；存储膨胀（最多 160 MiB）且导入极慢 |
| P2 | 双端 | **硬折行（碎行）+ 整页粘连 + 未按位置排序**：Android `PdfTextPages.kt` 未设 `sortByPosition = true`，且原样保留 PDF 行尾 `\n`，`BookParser.kt` 又将整页所有行合并成单一巨型 `PARAGRAPH` 块；Web `src/lib/pdf.ts:122-129` 把每条视觉行当作独立块并用空行隔开 | 手机端二次折行呈锯齿状断句（见 0.2.0 真机截图 `artifacts/verification/0.2.0/final-fixed-pdf-ch17.png` 中的 `名，也记\n下每一次`、`旅人沿\n着河流`）；乱序流 PDF 文字错乱；页眉页脚和页码混入正文；Web 端每行变一段 |
| P3 | 双端 | **Markdown 转义字符泄漏**：Android `PdfPages.kt:43-48` 对 `![]#>*_~\` 添加反斜杠，但 `ReaderScreen.kt` 直接用 `Text(text)` 渲染从未反转义；Web `src/lib/pdf.ts:14` 转义后 `src/lib/markdown.tsx` 也未反转义 | 正文和标题中直接出现可见反斜杠，例如 `\!`、`\[注1\]`、`\*` |
| P4 | Android | **章节正则取错捕获组 + 标题双份渲染**：`PdfPages.kt:38` 误写 `heading.groupValues[1]`（章节号）而非 `groupValues[2]`（副标题），导致标点与 `bodyMarker` 过滤失效；且缺少 `序言/序章/楔子/尾声/后记/番外/Chapter N`。此外 `BookParser` 生成 `HEADING` 块而 `ReaderScreen` 又独立渲染章标题 | 含标点的正文句可能被误切章节，而“序言/尾声”无法识别；每章标题出现两次（分页模式甚至多出一页只有重复标题的空白页） |
| P5 | Web | **图片像素解码失败仍插入坏图占位 + 排序坐标偏差 + 扫描页丢失**：`src/lib/pdf.ts:109` 对 RGB 24bpp（`w*h*3`）和灰度图直接 `new ImageData()` 抛异常，被 `catch` 吞掉后第 116 行仍推入 `image` 块；未查 `page.commonObjs`；用图像底边 `ctm[5]` 排序导致图文错位；纯扫描页直接抛错被跳过 | PDF 内嵌插图出现“图片加载失败”坏图；图片跑到相邻段落下方；纯扫描版 PDF 导入为空或丢页 |
| P6 | Android | **阅读区安全区缺失与图片缩放问题**：`ReaderScreen.kt:347,360` 未加 `statusBarsPadding()` / `navigationBarsPadding()`；`SampledImage` 强制 `ContentScale.FillWidth`；全屏看图弹窗不可缩放 | 实机截图可见首行文字直接压进系统状态栏、末行文字与底部页码重叠；小图标被拉伸模糊；大图无法放大查看细节 |

---

### 2.2 0.2.1 目标架构：自适应 PDF 图文提取流水线

```mermaid
flowchart TD
    A["输入 PDF 文件"] --> B["逐页分析: 文字层 + 内嵌图对象"]
    B --> C{"有效文字层判断<br/>(剥离页眉页脚/页码后 >= 10 字且非原版面模式?)"}
    C -- "是: 文字型页面" --> D["按坐标提取文字行 (sortByPosition)"]
    C -- "是: 文字型页面" --> E["提取真实内嵌插图 + Y 坐标<br/>(过滤噪点小图 & 重复水印)"]
    D --> F["页眉/页脚/孤立页码剔除"]
    F --> G["智能段落重组 (去硬折行 + 跨页续段)"]
    E --> H["按垂直位置将真实插图与自然段混排"]
    G --> H
    C -- "否: 纯扫描页 / 原版面模式" --> I["单张全页位图直提 或 整页渲染回退"]
    H --> J["直接构建结构化章节/内容块索引<br/>(不经过转义破坏)"]
    I --> J
```

#### 核心设计细则

##### 1. Android 端：真实内嵌插图提取 + 扫描页智能回退（复用现有 `pdfbox-android:2.0.27.0`，零新增依赖）

新建模块 `android/app/src/main/kotlin/com/yueye/reader/core/PdfContentExtractor.kt`：

- **文字行提取**：自定义 `PositionedTextStripper : PDFTextStripper()`
  - 启用 `sortByPosition = true`；
  - 覆写 `writeString(text: String, textPositions: List<TextPosition>)`，采集每条视觉行的 `PdfTextLine(text, x, yTop, yBottom, width, fontSize, pageWidth, pageHeight)`。
- **内嵌图片提取**：自定义 `EmbeddedImageEngine(page) : PDFStreamEngine()`（或 `PDFGraphicsStreamEngine`）
  - 监听 `Do` 操作符（递归处理 `PDFormXObject` 以覆盖嵌套表单中的图片）以及内联图片 `BI`；
  - 从 `graphicsState.currentTransformationMatrix`（CTM）计算图片在页面上的真实显示区域 `(x, yTop, yBottom, displayWidth, displayHeight)`（统一转换到与 `TextPosition` 一致的“自顶向下”坐标系）；
  - 通过 `PDImageXObject.getImage()` 获取 `Bitmap`（超大图降采样到 `MAX_IMAGE_EDGE = 1600`，编码后立即 `recycle()` 控制峰值内存）；
  - **噪声与装饰图过滤规则**：
    - 忽略渲染尺寸或像素过小的装饰元素（`pixelWidth < 48 || pixelHeight < 48`，或 `displayWidth < 24pt || displayHeight < 24pt`）；
    - 忽略极端细长装饰线（宽高比 `> 15` 或 `< 1/15` 且短边 `< 24px`）；
    - 忽略纯单色/近纯白全页背景遮罩图（采样网格方差极小且覆盖全页）；
    - **重复页眉/页脚/Logo 去重**：计算图像内容 SHA-256，若同一哈希在全书 `>= 3` 页的顶部/底部 12% 区域重复出现且单图面积占页面积 `< 8%`，判定为装饰 Logo 并过滤；
    - 正常插图按哈希复用文件（`pdf-images/img-000001.jpg` / `.png`），避免重复写盘。
- **纯扫描页 / 无文字层回退**：
  - 若某页在剔除页眉/页脚/孤立页码后有效文字 `< 10` 个非空白字符：
    - 优先检查是否仅含 1 张覆盖页面面积 `>= 70%` 的 `PDImageXObject`，若有则直接保存该图像；
    - 否则调用 Android `PdfRenderer` 仅渲染该页保存为 `pdf-images/page-XXXXXX.jpg`，生成 `BlockKind.IMAGE`（alt 标注 `PDF 第 N 页（版面图）`）。
- **文字型页面不再追加整页截图**：
  - 默认智能模式下，普通文字型页面**只输出重组后的文字段落 + 按 Y 坐标混排的真实内嵌插图**；
  - 在导入页提供轻量可选开关「PDF 保留逐页原版面图」（默认关闭），仅当用户明确开启时才退回逐页整页渲染（适合双栏论文/复杂表格场景）。

##### 2. 双端统一：PDF 文本清洗、去硬折行与跨页续段（纯函数，JVM + Vitest 完整单测）

新建纯逻辑模块：Android `PdfTextReflow.kt` / Web `src/lib/pdfReflow.ts`，双端遵循一致规则：

1. **页眉、页脚与孤立页码剥离**
   - 收集所有页顶部 8% 与底部 8% 区域的边缘行，将数字归一化为 `#` 统计跨页出现频率；在总页数 `>= 4` 的文档中出现占比 `>= 40%` 且长度 `<= 40` 的行判定为重复页眉/页脚并剔除。
   - 剔除匹配孤立页码的行：`^\s*[-—–·•]?\s*\d{1,4}\s*[-—–·•]?\s*$`、`^第\s*\d+\s*页(?:\s*/\s*共\s*\d+\s*页)?$`、`^\d{1,4}\s*/\s*\d{1,4}$`。
2. **自然段重组（消除硬折行）**
   - 估算正文基准：`medianFontSize`、`medianLineGap`、`bodyLeft`、`bodyRight`。
   - 对同页内两张图片之间的连续文本行依次判断是否合并到当前段：
     - **强制新段条件**（任一满足则分段）：
       - 当前行是独立章节标题；
       - 垂直行距明显拉大（`lineGap > medianLineGap * 1.45`）；
       - 当前行存在明显首行缩进（`line.x - bodyLeft >= medianFontSize * 1.2`）；
       - 上一行明显未满行（`prev.right < bodyRight - medianFontSize * 2.5`）且以句末标点（`。！？!?…"”’》）】`）结尾；
       - 当前行以对话/列表/编号开头（如 `「`、`“`、`——`、`1.`、`•`、`·` 且上一行未满行）。
     - **否则合并为同一自然段**：
       - 上一行末尾或下一行开头为 CJK 字符/中文标点时直接无缝拼接；
       - 上一行以英文连字符 `[A-Za-z]-` 结尾且下一行以小写字母开头时去连字符拼接；
       - 均为拉丁字符/数字时中间补单个空格。
3. **跨页续段**
   - 第 `N` 页末尾是文字段（后无插图）、末行未以强句末标点（`。！？!?…」”`）结尾且非短标题行，且第 `N+1` 页开头是文字段（前无插图）、非章节标题且无首行缩进时，自动合为同一自然段。
4. **章节标题识别统一**
   - 修复 `PdfPages.kt:38` `groupValues[2]` 捕获组错误；
   - 双端统一支持：
     - 中文：`第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回卷篇节](?:\s+副标题)?`、`(?:序章|序言|楔子|引子|尾声|后记|番外)(?:\s+副标题)?`
     - 英文：`Chapter\s+[0-9IVXLCDM]+(?:[:：.\-—]\s*|\s+)?.{0,34}`
   - 严格过滤：总长 `<= 40`、副标题不含停顿/句末标点（`，,。.；;：:！!？?…`）、副标题不匹配正文标记词（`正文|插图|图片|开始|结束|之前|之后|续`）。

##### 3. 消除转义字符泄漏 & 消除章节标题双份渲染

- **Android**：
  - 新增 `BookParser.writeStructured(chaptersSpec, destination)`，由 `PdfImporter` 直接写入规范化 UTF-16LE `source.txt` 并生成精确 `Chapter` + `Block` 索引，不再经由转义 Markdown 中转：
    - 正文按自然段生成独立 `BlockKind.PARAGRAPH`，原样保留 `! [ ] * _ \` 等标点字符不加反斜杠；
    - 图片直接生成 `BlockKind.IMAGE`；
    - 章节标题只存于 `Chapter.title`，不再重复生成同名 `BlockKind.HEADING`（同时在 `ReaderScreen` 对旧 Markdown/TXT 书做防重保护：若首块为 `HEADING` 且文本等于 `chapter.title`，渲染时跳过重复标题）。
- **Web**：
  - `src/lib/pdf.ts` 接入 `pdfReflow` 输出自然段；
  - `src/lib/markdown.tsx` 的 `inline()` 补齐反斜杠转义还原（`\\([\\`*_\[\]<>!#])` → `$1`），彻底消除可见反斜杠。

##### 4. Web PDF 图片解码修复（`src/lib/pdf.ts`）

- 补全 `pdfImageToCanvas(image)` 像素格式兼容：
  - `image.bitmap`（`ImageBitmap`）→ `drawImage`；
  - RGBA（`w * h * 4`）→ 直接 `ImageData`；
  - RGB 24bpp（`w * h * 3`）→ 补 Alpha=255 转为 RGBA；
  - 8bpp/1bpp 灰度 → 展开为 RGBA；
  - `page.objs` 找不到时尝试 `page.commonObjs`。
- **原子入队**：仅当图片成功编码出非空 `Blob` 并存入 `assets` 后，才向 `events` 推入 `{ kind: 'image' }`，杜绝无资产的幽灵坏图。
- **坐标对齐**：使用图像垂直中点 `yMid = ctm[5] + ctm[3] / 2` 与文字基线对齐排序。
- **纯扫描页回退**：当一页无有效文字且无独立提取插图时，将 `decodePdfImagePage` 渲染的 Canvas 编码为 JPEG Blob 存入 IndexedDB 并输出页面图，不再跳过丢页。

##### 5. Android 阅读器安全区与图片查看修复

- `ReaderScreen.kt` 阅读容器补齐 `statusBarsPadding()` 与 `navigationBarsPadding()`，底部页码/状态栏预留独立高度，消除正文与状态栏、页码重叠。
- `SampledImage` 改用 `ContentScale.Fit` + 合理宽高约束（`heightIn(max = 460.dp)`），避免小图被强行横向拉伸模糊。
- 全屏灯箱支持双指缩放（`detectTransformGestures` 1x–4x）、拖拽平移与右上角显式 `48dp` 关闭按钮。

---

## 3. 问题二：滚动模式不生效问题

### 3.1 根因诊断（Android + Web）

| # | 端 | 根因与代码位置 | 用户实际感受 |
|---|---|---|---|
| S1 | Android | **滚动模式锁死在单章内**：`ReaderScreen.kt:347-359` 的 `LazyColumn` 只加载当前单章 `chapterBlocks`，滑到章尾撞墙必须点“下一章”；同时分页模式 `HorizontalPager` 内套了 `verticalScroll`，造成两种模式体感割裂甚至短章滚不动 | 打开滚动模式后感觉未生效，无法连续上下滚读全书 |
| S2 | Android | **滚动恢复缺少布局等待，偏移被强制清零**：`ReaderScreen.kt:290` 只为分页等待 `visiblePagesInfo.size > 0`，滚动模式未等待 `listState` 布局就绪就调用 `scrollToItem` 并检查 `visibleItemsInfo.none`，导致 `targetOffset` 总是被清零；且 `targetBlock == 0` 时滚过章标题 | 切滚动或重进书籍时总跳回开头、丢失段内位置且漏看章标题 |
| S3 | Android | **模式切换交互与状态门闩缺陷**：阅读器设置是全屏 `Dialog`，拨开关看不到背后变化；切模式瞬间若 `synchronizedTarget` 未就绪就返回，`saveNow()` 返回 `false` 阻止退出并弹失败 Toast | 切模式无即时反馈，偶发返回被卡住 |
| S4 | Android | **主设置页附带 Bug 与文案分裂**：`LibraryScreen.kt:269-270` `Stepper` 按钮 `enabled` 条件写反（`settings.fontSize <= 14`），导致默认状态下字号/行距 +/- 全禁用；文案分别叫“滚动阅读”与“滚动模式”；恢复默认未重置模式 | 设置页调不动字号/行距，模式文案前后不一致 |
| S5 | Web | **设置入口缺失 + 点击正文无法呼出工具栏**：`SettingsView.tsx` 与 `ReaderSettings.tsx` 均无模式开关；`ReaderView.tsx:127` 判断 `event.target === event.currentTarget`，点击 `<p>`/`<article>` 无法呼出工具栏 | Web 端在设置里找不到滚动模式，点正文也呼不出顶栏 |
| S6 | Web | **`pendingImages` 死锁拦截滚动监听**：`ReaderView.tsx:70-85, 128` 切到滚动模式时置 `pendingImages = true`，遇到 `loading="lazy"` 懒加载图片或未解析 `pdf-image://` 时可能永不触发 `onLoadCapture`，导致 `onScroll` 一直 `return` | 滚动不更新章节、不保存阅读进度，刷新丢位置 |

---

### 3.2 0.2.1 目标设计：双端“全书连续滚动 + 清晰分页”双模式

#### A. Android 滚动模式升级：全书连续跨章 `LazyColumn`

新建纯模型 `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderStreamModel.kt`：

1. **全书平坦虚拟索引（`BookStreamIndex`）**：
   - 基于内存已有的 `loaded.chapters` 与 `loaded.blocks` 生成轻量 `List<StreamItem>`（正文仍按需经 `BookParser.readBlock` 异步 IO 读取，不常驻全书文本）：
     - `StreamItem.MissingImageBanner`（如有缺图，置顶 1 条）
     - 每章：`StreamItem.ChapterHeader(chapterIndex, title)` + `StreamItem.ContentBlock(chapterIndex, localBlockIndex, block)` × N + `StreamItem.ChapterEnd(chapterIndex, isLastChapter)`
   - 预计算 `chapterToFirstItemIndex: IntArray` 与 `(chapterIndex, localBlockIndex) -> globalItemIndex` O(1) 映射。
2. **无缝跨章滚动与实时进度同步**：
   - 用户上下滑动无缝跨越章节分隔线进入上一章/下一章；
   - `snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }` 实时反查当前 `(chapterIndex, localBlockIndex, pixelOffset)`，同步更新顶部工具栏章名、目录高亮、底部轻量状态栏（`当前章名 · 第 X/N 章 · 全书 Y%`）及 500ms 防抖持久化。
3. **无竞态定位恢复 & 退出不阻塞**：
   - 滚动模式挂载或模式切换/目录跳转时：
     1. 先等待 `snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }`；
     2. `targetBlock == 0 && targetOffset == 0` 定位到该章 `ChapterHeader`，否则定位到对应 `ContentBlock` 与 `targetOffset`；
     3. 若 `targetOffset` 超出该块实测高度，仅回落到该块顶部（`offset = 0`），不丢失块锚点；
     4. 定位完成后开放 `synchronizedTarget`。
   - `exitReader()` 始终以最新内存快照完成非中断落盘并允许退出，不再因模式同步窗口卡死返回。

#### B. Android 分页模式优化与手势区分

- **分页模式（`HorizontalPager`，默认）**：
  - 新增页组合并器 `paginateChapterBlocks`：按当前字号/行距与可视高度预算，将多个连续短自然段合并为一页，长段或插图独立成页，消除“一行一页”或“整页溢出”；
  - 增加标准三区点击手势：左 28% 上一页、右 28% 下一页、中间 44% 呼出/收起工具栏；到章首/章尾可无缝翻入上一章/下一章；
  - 底部显示分页计数 `第 X/N 章 · 第 P/M 页`。
- **滚动模式（`LazyColumn`）**：
  - 连续上下滑动全书，无左右翻页冲突；点击阅读区呼出/收起工具栏；底部显示连续阅读状态栏。

#### C. Android 设置交互升级与附带 Bug 修复

- 阅读器内「Aa 阅读设置」从全屏 `Dialog` 改为半屏 `ModalBottomSheet`，拨动模式/字号/行距/主题时背后正文实时可见。
- 双端统一为分段选择器「阅读模式：`左右分页` / `上下滚动`」；`ReaderSettings` 统一托管 `scrollMode`（沿用 `"reader"` / `"scrollMode"` SharedPreferences 键），「恢复默认显示」同时重置模式。
- 修复 `LibraryScreen.kt:269-270` `Stepper` 禁用条件写反（`settings.fontSize > 14`、`settings.fontSize < 30`、`settings.lineSpacing > 1.3f`、`settings.lineSpacing < 2.5f`）。

#### D. Web 原型同步修复

1. `ReadingSettings`（`src/types.ts` + `src/store.tsx`）新增 `readerMode: 'paginated' | 'scroll'`，启动时兼容迁移旧键 `yueye:reader-mode`；
2. `SettingsView.tsx` 与 `ReaderSettings.tsx` 补齐「阅读模式：分页 / 滚动」分段控件，与顶栏切换联动；
3. 修复 `ReaderView.tsx:127` 点击正文无法呼出工具栏（点击非交互元素且无文本选区即切换工具栏）；
4. 修复 `pendingImages` 死锁：仅等待目标位置附近已有有效 `src` 的图片，并设 **300ms 超时兜底** 自动放行 `restored = true` 与滚动监听；
5. `.reader-scroll-chapter` 增加 `content-visibility: auto; contain-intrinsic-size: auto 600px;` 提升长书滚动性能。

---

## 4. 数据兼容与版本升级（0.2.0 → 0.2.1）

| 数据项 | 兼容策略 |
|---|---|
| `BookParser.INDEX_VERSION` | 升级至 `4` |
| 旧 TXT / Markdown 书 | 打开时沿用 `BookRepository.book()` 自动重建索引，保留原书 ID 与进度 |
| 旧 0.2.0 已导入 PDF 书 | 保留原 `pdf-pages/` 与进度完整可读，正常使用 0.2.1 滚动与分页；在书目详情给出轻量提示“此 PDF 由旧版本导入，重新导入可启用新版图文排版” |
| 0.2.1 新导入 PDF 书 | `meta.json` 记录 `"pdfPipelineVersion": 2` |
| 版本号 | Android `versionCode = 3`, `versionName = "0.2.1"`；Web `package.json`、`SettingsView.tsx`、`LibraryScreen.kt` 同步 `0.2.1` |

---

## 5. 改动文件清单

### Android (`android/`)
- **新增**：
  - `app/src/main/kotlin/com/yueye/reader/core/PdfContentExtractor.kt`
  - `app/src/main/kotlin/com/yueye/reader/core/PdfTextReflow.kt`
  - `app/src/main/kotlin/com/yueye/reader/ui/ReaderStreamModel.kt`
  - `app/src/test/kotlin/com/yueye/reader/core/PdfTextReflowTest.kt`
  - `app/src/test/kotlin/com/yueye/reader/core/PdfContentExtractorTest.kt`
  - `app/src/test/kotlin/com/yueye/reader/ui/ReaderStreamModelTest.kt`
- **修改**：
  - `app/build.gradle.kts`
  - `app/src/main/kotlin/com/yueye/reader/core/PdfImporter.kt`
  - `app/src/main/kotlin/com/yueye/reader/core/PdfPages.kt`
  - `app/src/main/kotlin/com/yueye/reader/core/BookParser.kt`
  - `app/src/main/kotlin/com/yueye/reader/data/BookStore.kt`
  - `app/src/main/kotlin/com/yueye/reader/ui/ReaderSettings.kt`
  - `app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt`
  - `app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt`
  - `app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt`
  - `app/src/test/kotlin/com/yueye/reader/core/PdfPagesTest.kt`
  - `app/src/test/kotlin/com/yueye/reader/core/BookParserTest.kt`
  - `app/src/test/kotlin/com/yueye/reader/ui/ReaderNavigationTest.kt`

### Web (`src/`)
- **新增**：
  - `src/lib/pdfReflow.ts`
  - `src/lib/pdfReflow.test.ts`
- **修改**：
  - `package.json`
  - `src/types.ts`
  - `src/store.tsx`
  - `src/lib/pdf.ts` & `src/lib/pdf.test.ts`
  - `src/lib/markdown.tsx` & `src/lib/markdown.test.tsx`
  - `src/components/ReaderView.tsx` & `src/components/reader.css` & `src/components/ReaderView.scroll.test.tsx`
  - `src/components/ReaderSettings.tsx`
  - `src/components/SettingsView.tsx`

---

## 6. 验收门禁（0.2.1）

1. **Web 自动化**：`pnpm test`、`pnpm run typecheck`、`pnpm run build` 全部 exit 0，覆盖 PDF 碎行重组、RGB 图片解码、扫描页回退、点击正文呼出工具栏、滚动模式无死锁保存与设置同步测试。
2. **Android 自动化**：`.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 全部 exit 0，0 错误，产出 `0.2.1 / versionCode 3` Debug APK 并归档至 `artifacts/yueye-0.2.1-debug.apk`。
3. **真机 / 浏览器实测**：
   - 文字+插图 PDF（≥20 章、含 PNG/JPEG 与页眉页脚）：无锯齿硬折行、无反斜杠泄漏、无重复整页白底截图、真实插图按位置嵌入且支持双指缩放、正文与状态栏/页码无重叠；
   - 纯扫描版 PDF：完整保留逐页版面图不丢页；
   - 滚动模式：在主设置与半屏阅读设置切换均即时生效且重启保持；支持从第 17 章平滑连续跨章滚入第 18 章及回滚；分页↔滚动切换、退出重进、杀进程重启均恢复同一章节与段内位置；`adb logcat -b crash` 零 FATAL；
   - 旧 0.2.0 书库覆盖安装后正常打开不丢进度；主设置页字号/行距 +/- 按钮正常可用。
4. **验证报告**：将完整命令、测试数、APK SHA-256 与真机/浏览器截图证据记录至 `docs/APP-0.2.1-VERIFICATION.md`。
