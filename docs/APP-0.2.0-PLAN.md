# 阅页 APP 0.2.0 需求、架构与验收计划

> 范围：React 浏览器原型与 Kotlin/Compose Android APK 同步交付。本文已按 2026-12-08 最终源码同步实现现状，但静态核查不代表真机验证已通过；验收状态以独立验证报告为准。

## 1. 已确认目标与非目标

### 1.1 本版必须交付

1. 浏览器原型与 Android APK 同步实现、同步验收，版本号统一为 0.2.0。
2. 保留既有 TXT、Markdown、ZIP/文件夹相对图片导入能力；新增文字型 PDF 导入。
3. PDF 使用“可提取文字 + 图片/页图”混合模型，按页保持阅读顺序。Android 目标为每页完整页图一次且位于该页正文之后；Web 当前实现为文字与内嵌图片按坐标混排，不渲染完整页图，纯扫描页可能跳过。双端差异必须明确披露。
4. 双端均提供可点击分页与可切换的连续滚动模式，默认分页；不是删除分页只做滚动。0.1 Android 实际是章内 LazyColumn 滚动，0.2.0 是补齐分页并新增模式切换，不能表述为“在旧分页上增加滚动”。
5. 导入后整本书离线可读，进度与显示偏好只保存在本机，不做跨设备同步。
6. Android 使用系统文件选择器 SAF 访问 Drive 等提供方，不引入 Google OAuth；只把用户选择的正文/图片保存到应用目录。

### 1.2 非目标

- 不做云同步、账号体系、Google Drive API/OAuth。
- 不承诺 OCR。Android 无文字层 PDF 依赖完整页图显示、无正文目录；Web 当前可能跳过纯扫描页/空白页，不能据此承诺同等能力。
- 不承诺原始 PDF 的矢量版式逐像素复刻。当前双端 PDF 行为并不等价：Android 保留完整页图，Web 按坐标混排文字与内嵌图片；扫描页、空白页和复杂版式需按第 2.3 节的已知限制验收。
- 浏览器原型不假装完成真实 SAF 授权、磁盘持久化、APK 安装或真机性能验证。

## 2. 现状架构与差距

### 2.1 Web 原型（0.1 基线与 0.2 现状）

| 层 | 当前实现 | 差距 / 后续验证 |
|---|---|---|
| 应用状态 | `src/App.tsx` 组合书库、导入、阅读、设置；`src/store.tsx` 保存书与设置 | PDF 图片资源经 `src/lib/imageStore.ts` 存 IndexedDB；书目正文/元数据仍在 localStorage，存在大书配额风险，不能宣称二进制存储问题已全部解决 |
| 领域模型 | `src/types.ts` 已加入 PDF 格式；章节正文仍是完整字符串，以 Markdown 图片引用表达内容 | 逻辑上建议有序 Block/Asset 模型（第 4 节）；当前实现是轻量文本适配，不是双端统一 schema |
| 解析 | `src/lib/chapters.ts:7` 打开书时按标题全文分章；`src/lib/pdf.ts` 导入时提取 PDF 文字与图片并拼为 Markdown | 索引持久化与块级读取尚未落地；大书打开仍受全文分章/渲染成本影响 |
| Markdown | `src/lib/markdown.tsx` 在渲染时按章切行，支持 `pdf-image://` 资源引用与轻量 Markdown | 图文混排由 PDF 导入时的 Markdown 顺序承载；需验证图片与文字在分页/滚动中的顺序一致性 |
| 导入 | `src/components/ImportView.tsx` 的 Drive 仍是模拟流程；真实 PDF 经 `src/lib/pdf.ts` 的 PDF.js + Worker 提取 | PDF 有 100 MiB/600 页限制与失败资源清理；取消/重试和真实 Drive 不计入已验证能力 |
| 阅读 | `src/components/ReaderView.tsx` 与 `src/lib/pagination.ts` 已支持分页/滚动切换，默认分页，统一保存 chapterId + scrollRatio | 分页按约 700 加权字符估算，并非真实测量页面；字体/窗口变化和图片加载后的页内恢复仍需实测 |
| 存储 | PDF 图片 Blob 进 IndexedDB；书目/正文/设置仍在 localStorage | 大书仍可能触发 localStorage 配额限制；IndexedDB 刷新恢复、删除清理与配额失败需专项验证 |

### 2.2 Android（0.1 基线与 0.2 现状）

| 层 | 当前实现 | 差距 / 后续验证 |
|---|---|---|
| 解析 | `BookParser.kt:17-19,65` 已支持 Chapter/Block 和 UTF-16 位置索引，限制 12 MiB；`PdfImporter.kt`/`PdfTextPages.kt`/`PdfPages.kt` 已接入 PDF | PDFBox 提取文字，PdfRenderer 渲染完整页图，再复用 BookParser；需回归复杂排版和 600 页边界 |
| 持久化 | `BookStore.kt:17,63,80` 私有目录 + meta.json，原子写进度；PDF 页图写入 staging 后提交 | 原 PDF 是否长期保留、schema 迁移与失败清理需按实际代码/真机确认，不能仅凭设计声明通过 |
| 导入 | 单文件、ZIP、SAF 文件夹导入保留；`LibraryScreen.kt:50-57,106` 的 MIME 已包含 PDF，`PdfImporter` 支持进度/取消 | 限制为 100 MiB、600 页、单页 8 MiB、页图总计 160 MiB；真机 Drive/SAF 与中断恢复仍须验收 |
| 阅读 | `ReaderScreen.kt:77` 已接受 readerMode/onModeChange；分页用 HorizontalPager（每 block 一页），滚动用 LazyColumn；共用 chapter index + block + offset/anchor | 0.1 的 LazyColumn 是滚动模式；0.2 新增真正分页。块内滚动偏移与模式切换后的页内位置需真机验证 |
| 偏好 | `YueyeApp.kt:22-29` 的 scrollMode 默认 false，即默认分页；设置通过 SharedPreferences 持久化 | 与 ReaderSettings 分两处存储，语义可兼容；应验证设置页、阅读工具栏与重启后的状态一致 |

### 2.3 最终实现说明与已知限制（静态核查，不替代验收）

以下依据 2026-12-08 最终源码静态核查，不再沿用开发中间的签名/PDF 阻断结论。实现存在不等于验证通过；全部门禁与真机结果仍以 `docs/APP-0.2.0-VERIFICATION.md` 为准。

- **Android PDF**：`android/app/src/main/kotlin/com/yueye/reader/core/PdfImporter.kt:16-19,21-28` 限制输入 100 MiB、600 页（`PdfPages.MAX_PAGES`）、最长渲染边 1600、单页 JPEG 8 MiB、页图总计 160 MiB；PDFBox 提取文字，PdfRenderer 按页渲染完整页图，`PdfPages.markdown` 固定为“该页文字 → 该页页图”。导入提交后保留派生文字索引与页图，不长期保留用户选择的原 PDF 文件。
- **Android 模式**：`android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt:24` 默认 `scrollMode=false`；0.1 Android 只有 LazyColumn 章内滚动，0.2 补齐 HorizontalPager 分页并新增可切换的 LazyColumn 滚动，默认分页，不是“在旧分页上增加滚动”。`ReaderScreen.kt:77,214,227` 的两种视图共同使用 chapter index + block index + offset/text anchor 位置锚点。
- **Web PDF**：`src/lib/pdf.ts:38-45` 限制 100 MiB/600 页，PDF.js + Worker 提取文字和内嵌图片，按坐标混排为 Markdown，图片 Blob 存 IndexedDB；它不是 Android 的完整页图渲染，纯扫描页可能被跳过。
- **Web 模式**：`src/components/ReaderView.tsx` 默认 `paginated`，`src/lib/pagination.ts` 以约 700 加权字符估算分页；滚动模式展开所有章节。当前进度以 chapterId + scrollRatio 为主，并非第 4 节建议的完整 Block 锚点实现。
- **根因证据限制**：现有设备/应用日志缺少原始 FATAL EXCEPTION 堆栈或完整崩溃现场，不能声称现场故障已经复现，也不能把异常准确归因到某个业务函数。已证实的是代码与样本中的风险：旧图累计可达约 140 MiB、索引缺少容量/越界保护、进度保存与界面回写存在竞争窗口。修复前后必须记录可复现步骤、日志时间、代码版本和实际结果，不能把风险推断写成现场根因结论。
- **未决限制**：双端 PDF 呈现语义不同；Web 大书正文仍占 localStorage；Android 分页是“一块一页”，复杂块内仍需纵向滚动；纯函数测试不替代真机导入、模式切换和进程重启验证。Android PDF 若首页为空白页或首个正式标题之前存在内容，首章可能以书名命名并承载首页内容/页图，以避免封面丢失；该行为应视为已知章节命名差异，不能宣称所有 PDF 都严格从“第 1 章”开始。

## 3. 目标逻辑架构

```text
系统文件选择器 / PDF 文件输入
        ↓
ImportController（校验、进度、取消、重试）
        ↓
Parser / PdfImporter（标准化索引，不直接绑定 UI）
        ↓
BookRepository（原子提交、资源清单、schema 迁移）
        ↓
ReaderController（统一位置、模式、进度防抖）
        ↓
PagedRenderer / ScrollRenderer（同一 Block/PageDocument）
        ↓
书库 / 目录 / 设置 / 图片查看
```

原则：

- **一份内容模型，两种阅读视图。** 分页和滚动只负责排版与手势，不各自解析一份正文。
- **导入与阅读分离。** 打开书只读索引与可见块，不全书扫描、不重复解析。
- **位置以内容锚点为准。** 页码和像素偏移是缓存，章节 ID + block ID + 页内锚点才是可恢复事实。
- **所有外部路径先规范化。** 拒绝绝对路径、URL scheme、`..`、ZIP Slip；URI 解码后仍须校验。
- **失败显式化。** 空正文、加密 PDF、损坏 PDF、缺图、取消、超限均给可理解状态，不写入“成功”记录。

## 4. 跨端数据模型建议

下列为逻辑契约，不要求两个语言使用同一类名；枚举字符串、字段语义、版本迁移必须一致。

### 4.1 书目元数据 `BookRecord`

| 字段 | 类型 | 说明 |
|---|---|---|
| id | string | 本地 UUID/稳定 ID；同来源重复导入采用显式更新策略 |
| title / author | string | 作者可空；PDF 优先取文档元数据，否则用文件名 |
| format | `txt|md|pdf` | ZIP/文件夹是导入容器，不是内容格式 |
| sourceKind / sourceRef | string | `single|zip|tree`；sourceRef 只用于本机去重，不保存 OAuth token |
| schemaVersion / parserVersion | int | 必须可迁移，读取失败不得静默清空用户书库 |
| addedAt / lastReadAt | int64 | UTC epoch millis |
| chapterIds | string[] | 有序目录引用 |
| resourceManifestId | string | 指向资源清单，避免 meta 内联二进制 |
| progress | ReadingPosition | 当前统一阅读位置 |
| cover / status / errorCode | optional | 失败原因用稳定码，不用本地化文案判断 |

### 4.2 内容索引

```ts
type ChapterRecord = {
  id: string; index: number; title: string;
  blockIds: string[]; sourceStart?: number; sourceEnd?: number;
};
type BlockKind = 'paragraph'|'heading'|'image'|'quote'|'rule'|'pdf_page_image';
type ContentBlock = {
  id: string; chapterId: string; index: number; kind: BlockKind;
  sourceStart?: number; sourceEnd?: number; // UTF-16 code units or source-format units
  text?: string; imageId?: string; alt?: string;
};
type PdfPage = {
  pageNumber: number; imageId: string; textBlockIds: string[];
  width: number; height: number; hasText: boolean;
};
```

- `blockIds` 的顺序就是阅读顺序。目标契约中 PDF 每页固定为“该页文字 blocks… → 一个 pdf_page_image”，即使没有文字也保留页图；这是建议模型，Web 当前尚未完整实现该页图契约。
- 章节 id 必须稳定，不能由渲染时的数组位置临时生成。Android 现有 `Chapter.index + source offsets` 可映射为稳定 ID。
- 文本偏移保留来源信息以便后续重新排版/迁移；UI 不依赖文件字节偏移。

### 4.3 资源与进度

```ts
type AssetRecord = {
  id: string; bookId: string; role: 'page'|'illustration'|'cover';
  relativePath: string; mime: string; byteSize: number;
  width?: number; height?: number; hash?: string;
};
type ReadingSettings = {
  theme: 'day'|'sepia'|'night';
  fontSize: number; lineHeight: number; keepAwake: boolean;
  readerMode: 'paged'|'scroll';
};
type ReadingPosition = {
  chapterId: string; blockId?: string; pageNumber?: number;
  blockOrdinal?: number; intraBlockRatio?: number;
  textAnchor?: string; sourceRevision: string; mode: 'paged'|'scroll';
};
```

- 进度 `percent` 可缓存，但恢复时必须回落到锚点；PDF 至少能恢复到页/章，若宣称页内位置恢复则必须保存并验证页内比例。
- 切换模式前先保存当前锚点，再用同一锚点恢复目标模式。字号/行距/窗口变化后允许像素偏移变化，不允许串章。
- 图片缺失写入 `missingAssets` 并显示占位；不得因为缺图把整本书判失败。

### 4.4 双端存储建议

- **Web**：IndexedDB 保存 PDF/PDF.js 生成的 Blob、页图 Blob、封面与资源记录；localStorage 只保存书目摘要、进度、设置。刷新后根据 assetId 重新创建 Object URL，离开时释放。
- **Android**：沿用 `books/<id>/` 私有目录，`meta.json` 存索引，`assets/` 存页图与原文件；继续使用临时 staging + 原子提交。
- **迁移**：schema v1→v2 增加 format/resources/readerMode/progress.mode，并保留原书内容与进度。检测到不兼容版本时提供修复或导出提示，不能直接返回空书库。

## 5. 接口建议（跨端行为契约）

```ts
interface ImportRequest {
  source: { kind: 'file'|'folder'|'zip'; name: string; data: Blob | File };
  options?: { overwritePolicy: 'keep'|'update' };
}
type ImportStage = 'validating'|'reading'|'extracting_text'|'rendering_pages'|'committing';
interface ImportProgress { stage: ImportStage; completedUnits: number; totalUnits?: number; }
interface ImportResult {
  book: BookRecord; warnings: Array<{code: string; message: string}>;
}
interface BookRepository {
  import(req: ImportRequest, signal: AbortSignal,
    onProgress: (p: ImportProgress) => void): Promise<ImportResult>;
  getBook(id: string): Promise<BookRecord>;
  getChapter(id: string, chapterId: string): Promise<ChapterRecord>;
  getBlocks(ids: string[]): Promise<ContentBlock[]>;
  getAssetUrl(assetId: string): Promise<string>;
  saveProgress(id: string, position: ReadingPosition): Promise<void>;
  deleteBook(id: string): Promise<void>;
}
interface ReaderController {
  getDocument(bookId: string): Promise<ReaderDocument>;
  setMode(mode: ReaderMode): Promise<void>;
  goTo(position: ReadingPosition): Promise<void>;
  currentPosition(): ReadingPosition;
}
```

约束：

1. `signal` 必须真正停止后续工作；Android 协程取消后也要确保 staging 清理。
2. 进度回调带阶段与单位，UI 不得用定时器伪装真实速率。
3. `getBlocks` 只返回可见/预取范围；禁止每次渲染重新扫描整本书。
4. 错误码至少包括：`EMPTY_BODY`、`UNSUPPORTED_FORMAT`、`ENCRYPTED_PDF`、`CORRUPT_PDF`、`PDF_PAGE_LIMIT`、`ASSET_MISSING`、`PATH_UNSAFE`、`STORAGE_FULL`、`CANCELLED`。
5. 重复导入必须明确“保留原书/更新内容但保留进度”，不能悄悄生成重复书或重置进度。
6. 原型中的合成 Drive 流程可以保留，但必须标注“模拟”，不能把模拟成功计入真实 Drive 验收。

## 6. 0.2.0 验收清单

以下为发布前验收门禁，完成状态以独立验证报告为准。只有浏览器自动化、JVM 测试或静态检查的条目不得标为真机通过。

下表保存接手前的验收快照。交付包哈希、覆盖安装与最终复验见 [0.2.0 构建与验收](APP-0.2.0-VERIFICATION.md)。

标记口径（2026-12-08 代码冻结后）：`[x]` 已有对应端实测证据；`[~]` 部分完成，必须随项说明已验范围与缺口；`[ ]` 未验收。Android clean test/assemble 已通过（32 项测试、0 失败），0.2.0/versionCode 2 APK 已产出，SHA256 前缀 `2fea8a`；但真机安装因 MIUI `INSTALL_FAILED_USER_RESTRICTED` 失败且应用当前已卸载，最终 APK 真机 PDF、模式与第 17 章专项均为**未执行/阻塞**，不能以构建、单测或 Web 结果代替；整体结论仍为**未通过最终验收**。Web 证据来自最终冻结源码 16:58 门禁及 `docs/APP-0.2.0-VERIFICATION.md` 第 3.3 节。

### A. 交付与构建

- [x] Web `pnpm test`、`pnpm run typecheck`、`pnpm run build` 全部 exit 0；最终冻结源码 16:58 重跑为 11 个测试文件、55 项测试通过，见 `docs/APP-0.2.0-VERIFICATION.md` 第 3.3 节。
- [x] Android clean `:app:testDebugUnitTest`、`:app:assembleDebug` 全部 exit 0；JDK 17；**32 项测试、0 失败**；新鲜 APK 为 0.2.0/versionCode 2，SHA256 前缀 `2fea8a`。仅构建与 JVM 门禁通过，不代表真机通过。
- [ ] APK 安装到指定真机并可启动，版本显示 0.2.0；Web 版本展示同步。**未执行/阻塞**：MIUI 安装返回 `INSTALL_FAILED_USER_RESTRICTED`，当前应用已卸载；最终 APK 真机启动与版本显示未验证。
- [~] 复核 PDF 入口、ReaderScreen 调用签名与双端模式设置闭环；源码/界面无旧版“仅 TXT/Markdown”冲突提示。**部分完成**：Web 真实 PDF 入口与模式切换实测通过；Android 最终入口、界面文案和模式闭环因安装阻塞未执行。
- [x] 浏览器原型通过实际 harness URL 走完整流程，不以另一套静态页面替代。**已验证**：实际 harness 页面完成真实 42 页 PDF 选择器导入、目录、插图、17→18 章、模式切换、刷新恢复及删除；未落盘截图不作为截图证据。

### B. 导入与持久化

- [~] TXT、Markdown、ZIP/文件夹回归通过；相对图片顺序正确，缺图有占位。**部分完成**：0.1.0 合成 ZIP 真机导入、3 章、2 张 SVG 实际显示与章节进度有证据；0.2 双端最终回归、缺图占位及 JPEG 插图未全验。
- [~] 选择真实文字型 PDF 可导入；取消、损坏文件、空文件、加密文件、超限文件状态正确。**部分完成**：Web 真实 42 页文字型 PDF 导入通过；Android 真机导入因安装阻塞未执行，双端全部异常态未验收。
- [~] Android PDF 文字按页提取，完整页图按 1…N 渲染且每页仅一次，文字后紧跟该页页图；Web 验证文字与内嵌图片按页内坐标顺序显示。**部分完成**：Web 第 1、17、18 章 900×520 PNG 实际渲染及正文对应通过；Android 最终页图链路因安装阻塞未执行。
- [~] 至少 20 章、40 页、含内嵌 PNG/JPEG 的 PDF：目录无倒序/重复/缺章，17 章边界正确。**部分完成**：Web 42 页、20 章、6 PNG 样本目录完整，17→18 标题/正文无串章；样本未覆盖 JPEG、复杂版式，Android 真机因安装阻塞未执行。
- [ ] Android 无文字层 PDF 显示完整页图，不伪造正文/目录；Web 无文字层/空白页的跳过或失败行为已明确记录，含文字复杂插图顺序正确。**未执行/未验收**：Android 因安装阻塞未执行；Web 也缺少该专项实测证据。
- [~] 导入后断网仍可阅读；APK 杀进程后书籍仍在；Web 刷新后正文与图片仍可显示。**部分完成**：Web 刷新后 PDF、90% 进度、第 19 章 1/3 页及 6 张图片恢复通过；浏览器断网未验，APK 杀进程重启因安装阻塞未执行。
- [~] Web 的 PDF/页图图片二进制不进 localStorage；另用长书测试正文 localStorage 配额，记录实际限制与失败提示。**部分完成**：实测 IndexedDB 有 6 个 PNG Blob，localStorage 仅含 `pdf-image://` 引用、无 `data:image`；200 万字正文配额与失败提示未验收。
- [~] 重复导入不产生意外重复书，已读进度按明确策略保留。**部分完成**：0.1.0 同一 ZIP 真机重复导入生成了 2 本独立书籍，最近阅读保留第二章/33%；0.2 PDF 及双端最终重复导入策略未验，Android 最终 APK 因安装阻塞未执行。
- [~] 删除书籍同时删除原文件、页图、索引、进度与 Object URL，不残留孤儿资源。**部分完成**：Web 删除测试 PDF 后 IndexedDB keys 为 0、localStorage 回到 7 本样例书、刷新不再出现且控制台无错误；Android 删除因安装阻塞未执行，Object URL 释放未单独验收。

### C. 分页、滚动与进度

- [~] 0.2 双端默认分页，可前后翻页/进入下一章；滚动模式可连续阅读。明确 0.1 Android 是章内滚动，本版补齐分页。**部分完成**：Web 默认分页、第 1 章 1/4 页、滚动 20 个章节 section 实测通过；Android 最终默认分页与翻页因安装阻塞未执行。
- [~] 阅读设置中可切换两种模式，偏好持久化；重启后模式保持。**部分完成**：Web 设置切换与刷新后恢复阅读位置通过，未单独核对模式偏好重启保持；Android 设置切换及持久化因安装阻塞未执行。
- [~] 含图片长章节在两种模式间切换：内容不重复、不缺失、不串章，图片只出现一次。**部分完成**：Web 第 18 章 3/3 页切滚动仍定位第 18 章，继续到第 19 章后切回分页保持 19/20、1/3 页、90%；样本图片位于第 1/17/18 章，不能据此证明所有含图长章节均无重复/缺失，Android 因安装阻塞未执行。
- [~] 切换前保存、切换后恢复同一章节/块锚点；若宣称页内恢复，必须验证页内位置。**部分完成**：Web 切换后章/页/百分比恢复有 DOM 证据，但当前模型以 chapterId + scrollRatio 为主，不等于双端共同 block 锚点；Android 块内恢复因安装阻塞未执行。
- [ ] 改字号、行距、旋转屏幕/改变窗口后恢复不跳到其他章。**未验收**：双端均无对应专项证据。
- [~] 第 17 章进度在返回书库、重进、杀进程重启、切换模式后仍正确。**部分完成**：Web 已实测第 17→18 章边界与刷新后第 19 章进度恢复；未单独验证第 17 章返回书库/杀进程重启后的完整链路；Android 最终 APK 第 17 章 PDF、模式切换及杀进程恢复因安装阻塞**未执行**。
- [ ] 两本书进度互不串扰；首章“上一章”和末章“下一章”禁用。**未验收**：0.1 Android 末章“下一章”禁用有旧基线，但 0.2 双本书隔离及最终双端边界未验收。
- [ ] 进度防抖保存不阻塞滚动；快速切章时旧章保存不会覆盖新章位置。**未验收**：已有保存/回写竞争风险，缺最终快速连续操作实测。

### D. SAF / Drive 与安全

- [ ] 系统选择器能看到已安装并登录的 Drive；选择文件夹后只保存选中内容。**未验收/外部阻塞**：设备未安装 `com.google.android.apps.docs`，未检测到 Drive provider，无法完成真实 Drive 选择与下载。
- [~] APK 无 OAuth、无 client secret、无全盘存储权限；离线后已保存书可读。**部分完成**：交付路径采用 SAF、无 OAuth，旧版 ZIP 已保存到私有目录并可重进阅读；最终 APK 权限清单未完成设备核对，离线/杀进程专项因安装阻塞未执行。
- [ ] Drive 提供方拒绝权限、文件夹无正文、下载中断均有明确失败态。**未验收**：真实 Drive provider 缺失；其他 SAF 提供方异常态也未全验。
- [ ] ZIP/文件夹路径穿越、绝对路径、URL scheme、`..`、非法文件名被拒绝。**未验收**：解析/导入单测覆盖部分路径安全，但双端真实容器与非法文件名专项未完成，不以代码存在判通过。
- [ ] 外部 Markdown 中的远程图片不会绕过资源安全策略自动请求。**未验收**：缺双端运行时网络请求证据。

### E. 性能与设备证据

- [ ] 约 200 万字符 TXT/Markdown：导入、打开、快速滚动/翻页、切章、目录跳转不 ANR。**未执行/未验收**：长文真机性能与内存未执行，Android 最终 APK 因安装阻塞无法补测。
- [~] 40–100 页 PDF：导入耗时可接受，阅读时图片按可见范围解码；导入阶段一次性生成页图的峰值内存已记录。**部分完成**：Web 真实 42 页、20 章、6 PNG 已完成导入与阅读、控制台无错误；导入耗时阈值、图片按需解码无完整记录，Android 页图峰值内存因安装阻塞未执行，双端均未覆盖 100 页。
- [ ] 目标真机连续操作前后检查 `adb logcat -b crash`，无 FATAL EXCEPTION。**未执行/阻塞**：最终 APK 因 `INSTALL_FAILED_USER_RESTRICTED` 无法安装且当前已卸载，连续操作未执行，原始 FATAL 堆栈仍缺失。
- [ ] 48dp 触控目标、图片占位、设置面板焦点/Esc 返回、长文件名不破版。**未验收**：最终双端无可访问性/响应式专项证据。
- [~] 真机截图覆盖书库、导入、PDF 图文、分页、滚动、目录与设置；浏览器截图同步覆盖关键路径。**部分完成**：0.1 Android 有书库/Markdown 阅读/标题修复截图；0.2 Web 关键流程以 DOM、IndexedDB、localStorage、控制台数据验证，计划截图未实际落盘；最终 Android PDF/模式截图因安装阻塞未执行，0.2 浏览器截图未验收。

## 7. 关键风险与优先级

| 优先级 | 风险 | 影响 | 建议 |
|---|---|---|---|
| P0 | PDF 入口、模式接口或双端版本未闭环 | 无法编译/功能不可用 | 构建后核对最终源码、版本与界面，不用纯函数测试替代 |
| P0 | Android 文字与完整页图重复/乱序；Web 扫描页被跳过 | 核心需求失败或双端不等价 | Android 以页尾页图为唯一页图；Web 明确扫描页边界，必要时后续补齐整页渲染 |
| P0 | Web 大书正文仍存 localStorage | 配额溢出、刷新后丢书 | PDF 图片已进 IndexedDB；长书正文/索引需迁移或明确限制并验证 |
| P0 | 分页与滚动各自维护状态 | 切模式串章/丢进度 | 统一 ReadingPosition，切换前强制保存 |
| P0 | 旧图累计约 140 MiB，缺少及时释放/容量保护 | 长会话或重复导入导致内存压力、OOM 风险 | 修复资源释放与缓存上限，记录导入/切书/反复打开前后内存；不得声称已复现现场 OOM |
| P0 | 内容索引缺少容量与越界保护 | 损坏数据或边界样本可能触发异常 | 解析和读取两端校验 index/offset/长度；补空索引、越界、截断和超大块回归 |
| P0 | 进度保存与界面状态回写存在竞争 | 快速切章/切模式时旧位置覆盖新位置 | 引入位置修订号或串行写队列，切模式前 flush；用快速连续操作回归 |
| P1 | 一次性解析/解码整本书或整本 PDF | 2M 字与百页 PDF ANR/OOM | 已有限额/降采样不等于安全；补长书与百页 PDF 真机内存/耗时证据 |
| P1 | PDFBox 文字提取顺序受多栏/旋转/字体影响 | 目录错乱、正文乱序 | 用多栏/旋转样本回归；页图始终保留原页视觉，必要时退化为页图阅读 |
| P1 | Web Markdown 渲染器与 Android Block 语法不一致 | 双端体验漂移 | 建立共同样本集，统一支持范围并明确“轻量 Markdown”边界 |
| P1 | 资源迁移/删除产生孤儿或丢书 | 用户数据损失 | schema 迁移、原子提交、删除事务与刷新后恢复测试 |
| P1 | SAF 提供方名称、权限与下载行为差异 | Drive 导入失败 | 真机覆盖 Drive 成功/拒绝/离线/中断；原型模拟不计通过 |
| P2 | 图片 URL 解码、ZIP 路径与 Markdown 远程资源 | 路径穿越/隐私请求 | 规范化后 canonical 校验，默认禁止远程自动加载 |
| P2 | 版本号、文档与旧提示漂移 | 验收误判 | 版本与文案纳入发布检查；PRODUCT/README 由主负责人同步 |

## 8. 文档同步项（主负责人统一更新）

- [ ] `PRODUCT.md`：移除“仅 TXT/Markdown”“不做 PDF”的旧边界，说明 Android 完整页图与 Web 内嵌图片混排的实际差异。
- [ ] `PRODUCT.md`：明确“0.1 Android 为章内滚动，0.2 补齐分页并新增可切换滚动；双端默认分页”，避免沿用旧描述。
- [ ] `README.md`：更新 0.2.0 能力、启动/验证命令、PDF 与模式切换说明；保留“模拟 Drive 不等于真机 SAF 验证”的诚实边界。
- [ ] `android/README.md`：同步 PDF 依赖、SAF/Drive 流程、分页/滚动设置、版本与真机验证步骤。
- [ ] 版本展示：Web 与 APK 均显示 0.2.0；清理源码和文档中的旧版“仅 TXT/Markdown”冲突提示。

## 9. 推荐实施顺序

1. 最终实现已落地：核对双端 0.2.0 版本、Android HorizontalPager/LazyColumn 与共同位置锚点、PDF 入口和依赖解析，重跑构建门禁。
2. 回归双端 PDF：Android PDFBox 文字 + PdfRenderer 完整页图、Web PDF.js 真实内嵌图片坐标混排 → 有序内容 → 原子保存；覆盖 20 章/40 页样本。
3. 回归双端默认分页与滚动切换，验证共同位置锚点和 17 章边界。
4. 验证 IndexedDB 刷新/删除/配额；评估 Web 长书正文移出 localStorage。
5. 真机 SAF/Drive、长书、百页 PDF 与模式切换专项，最后更新独立验证报告。
6. 优先修复已证实的旧图约 140 MiB 泄漏、索引无保护、保存回写竞争风险；后续再落地共享 BookRecord/Chapter/Block/Asset/ReadingPosition schema，不把建议模型写成已实现。

## 10. 主要证据索引

- 产品边界与旧版差异：`PRODUCT.md`、`README.md`。
- Web 模型/解析：`src/types.ts`、`src/lib/chapters.ts:7`、`src/lib/markdown.tsx`。
- Web 流程：`src/components/ImportView.tsx`、`src/components/ReaderView.tsx`、`src/store.tsx`、`src/App.tsx`。
- Android 模型/解析/存储：`android/app/src/main/kotlin/com/yueye/reader/core/BookParser.kt:17-19,65`、`android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt:17,63,80`、`android/app/src/main/kotlin/com/yueye/reader/data/DocumentFolderImport.kt`。
- Android UI：`android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt:77,214,227`、`android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt:22-29,49`、`android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt:50-57,106`。
- PDF 依赖/实现：`android/app/build.gradle.kts:45`、`package.json:15`、`android/app/src/main/kotlin/com/yueye/reader/core/PdfPages.kt`、`android/app/src/main/kotlin/com/yueye/reader/core/PdfImporter.kt:16-28`、`android/app/src/test/kotlin/com/yueye/reader/core/PdfPagesTest.kt`、`src/lib/pdf.ts:18-45`、`src/lib/imageStore.ts`。
- 双端模式：`android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt:22-29`、`android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt:77,214,227`、`src/lib/pagination.ts:2`、`src/components/ReaderView.tsx:24`。
- 验证与证据边界：`docs/APP-0.2.0-VERIFICATION.md`（最终门禁、设备结果与未验证项以该报告为准）。
