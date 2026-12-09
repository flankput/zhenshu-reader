# 阅页 0.2.1 构建与验收

> 依据设计基线：[APP-0.2.1-DESIGN.md](./APP-0.2.1-DESIGN.md)（分支 `main`，基线提交 `b9b49e0`）。

## 安装包与产物

| 项目 | 结果 |
|---|---|
| 文件 | [yueye-0.2.1-debug.apk](../artifacts/yueye-0.2.1-debug.apk) |
| 版本 | `0.2.1` / `versionCode = 3` |
| 包名 | `com.yueye.reader` |
| 系统 | Android 8.0（API 26）及以上，`compileSdk = 36` / `targetSdk = 36` |
| 大小 | `26,954,146` 字节 |
| SHA-256 | `1830fc01d22b3abddcd01d011fa37574be94efc878b9ce0824d72e276a2450a9` |
| 真机覆盖安装 | 在 Android 14 真机（`22041216C` / `xaga`，序列号 `8XLJ5HMBY9K7EY5T`）从 `0.2.0 / 2` 覆盖安装至 `0.2.1 / 3` 成功，设备 `/data/app/.../base.apk` 的 SHA-256 与交付副本完全一致。 |

## 本次实现摘要

1. **Android PDF 智能图文重构（零新增依赖）**：
   - 新增 `PdfContentExtractor.kt` 与 `PdfTextReflow.kt`：文字页启用 `sortByPosition = true`，剥离重复页眉/页脚与孤立页码，按行距/缩进/句末未满行重组自然段并支持跨页续段；通过 `PDFStreamEngine` 提取真实内嵌插图（覆盖 `PDFormXObject` 嵌套与内联图 `BI`），过滤噪点小图、细长装饰线、纯色背景遮罩与边缘重复 Logo，按阅读顺序与正文混排，不再为普通文字页追加整页白底截图。
   - 纯扫描/无文字层页自动回退单张全页图直提或 `PdfRenderer` 单页渲染；导入页新增「PDF 保留逐页原版面图」可选开关（默认关闭）。
   - 修复 `PdfPages.kt` `groupValues[2]` 捕获组错误并统一章节标题规则（含 `序章/序言/楔子/引子/尾声/后记/番外/Chapter N`）；新增 `BookParser.writeStructured()`（`INDEX_VERSION = 4`），消除正文 Markdown 反斜杠转义泄漏与章节标题双份渲染；`meta.json` 记录 `pdfPipelineVersion = 2`，旧 0.2.0 PDF 完整保留可读并在书目详情提示重导。
2. **Android 全书连续滚动、分页优化与设置修复**：
   - 新增 `ReaderStreamModel.kt`：`BookStreamIndex` 实现全书平坦虚拟索引与 O(1) 定位，支持无缝跨章上下滚动；`paginateChapterBlocks` 按字号/行距/可视高度合并连续短自然段并隔离插图与超长段；新增左 28% / 中 44% / 右 28% 三区点击翻页手势。
   - 修复 `ReaderScreen.kt` 滚动恢复未等待 `LazyColumn` 布局就绪导致的偏移清零竞态、退出保存拦截、状态栏/导航栏与底部状态条重叠、`HorizontalPager` 外侧 `contentPadding` 导致的左右相邻页露边、`SampledImage` 拉伸模糊，以及全屏双指缩放灯箱（1x–4x + 双击缩放 + 显式关闭按钮）。
   - 阅读器内「Aa 阅读设置」改为半屏 `ModalBottomSheet`（可实时预览背后正文）；`ReaderSettings` 统一托管与重置 `scrollMode`；双端统一「左右分页 / 上下滚动」分段控件；修复 `LibraryScreen.kt` `Stepper` +/- 禁用条件写反的缺陷。
3. **Web 原型同步修复**：
   - 新增 `src/lib/pdfReflow.ts`，修复 `src/lib/pdf.ts` RGB 24bpp / 8bpp & 1bpp 灰度解码、`commonObjs` 回退、原子入队防坏图、Y 中点排序与纯扫描页 Canvas 回退；在 `src/lib/markdown.tsx` 补齐反斜杠反转义。
   - 在 `src/types.ts`、`src/store.tsx`、`SettingsView.tsx`、`ReaderSettings.tsx` 统一同步 `readerMode` 并兼容迁移旧键 `yueye:reader-mode`；修复 `ReaderView.tsx` 点击正文无法呼出工具栏与 `pendingImages` 死锁（仅等待有有效 `src` 的邻近图并设 300ms 超时兜底），为 `.reader-scroll-chapter` 增加 `content-visibility: auto`。

## 自动化门禁

| 端 | 命令 | 结果 |
|---|---|---|
| Web 单测 | `pnpm test` | **12 个测试文件、63 项全部通过**（0 失败，0 跳过） |
| Web 类型检查 | `pnpm run typecheck` | 通过（exit 0） |
| Web 生产构建 | `pnpm run build` | 通过（exit 0，产物 `dist/`，含 PDF.js 模块 Worker） |
| Android 单测 | `$env:GRADLE_USER_HOME="d:\阅读\android\.gradle-home"; .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe"` | **7 个测试套件、60 项全部通过**（`BookParserTest` 15、`PdfBoxTextPagesTest` 2、`PdfContentExtractorTest` 4、`PdfPagesTest` 12、`PdfTextReflowTest` 6、`ReaderNavigationTest` 15、`ReaderStreamModelTest` 6；0 失败、0 跳过） |
| Android Lint | `:app:lintDebug` | **0 错误**，17 警告，0 提示 |
| Android APK | `:app:assembleDebug` | 成功，已归档至 `artifacts/yueye-0.2.1-debug.apk` |

> 注：本工作区路径含中文目录名 `d:\阅读`，Windows 下 Gradle 缓存内嵌的 AAPT2 需通过 `-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe` 指定 ASCII 路径的 SDK AAPT2。

## Android 真机实测（22041216C / xaga / Android 14）

| 验收项 | 实测过程与观察结果 | 证据 |
|---|---|---|
| 0.2.0 → 0.2.1 覆盖升级与旧书保留 | 覆盖安装前设备有 7 本 0.2.0 书籍；升级至 `0.2.1 / 3` 后 7 本书与阅读进度完整保留（`story` 40%、`long-novel-gb18030` 99%、旧版 `pdf-20-chapters` 81%）。长按旧版 PDF 书目详情明确显示「此 PDF 由旧版本导入，重新导入可启用新版图文排版」，点击「继续阅读」可正常打开并恢复至原第 17 章。 | [升级后书库](../artifacts/verification/0.2.1/01-library-upgraded.png) · [旧版 PDF 提示](../artifacts/verification/0.2.1/04-legacy-pdf-hint.png) · [旧版 PDF 可读](../artifacts/verification/0.2.1/04b-legacy-pdf-opened.png) |
| 主设置页 `Stepper` 修复与版本号 | 进入设置页，字号 `18sp` 与行距 `1.8` 的 `-` / `+` 按钮均为 `enabled=true`，点击 `+` 即时变为 `19sp` / `1.9`、点击 `-` 恢复 `18sp` / `1.8`；阅读模式展示「左右分页 / 上下滚动」分段控件；页脚显示 `阅页 0.2.1 · 包名 com.yueye.reader`。 | [主设置页](../artifacts/verification/0.2.1/02-settings-main.png) |
| 导入页开关与图文 PDF 导入 | 导入页「PDF 保留逐页原版面图」开关默认关闭。通过系统 SAF 导入 42 页图文 `pdf-20-chapters.pdf`（耗时 11s）：总占用 **142,921 字节（约 139 KB，对比旧版 4,727 KB 体积减少约 97%）**，无 `pdf-pages/` 整页白底截图；`pdf-images/` 提取 5 张真实内嵌 PNG + 2 张稀疏页回退图；`parserVersion = 4`、`pdfPipelineVersion = 2`、21 章（封面 + 第 01–20 章）、`HEADING = 0`、`PARAGRAPH = 182`、`IMAGE = 7`；`source.txt` 37,549 字符，**0 个反斜杠**，无断行锯齿。 | [导入页](../artifacts/verification/0.2.1/03-import-screen.png) · [新版 PDF 元数据](../artifacts/verification/0.2.1/new-pdf-20-meta.json) |
| 第 17 章图文排版、安全区与全屏双指缩放 | 跳至 `第17章 崩溃回归`：正文行尾自然折行无锯齿、无重复标题、无顶部状态栏/底部页码重叠、无左右相邻页露边；右区点击翻至第 8/9 页清晰居中展示真实内嵌插图 `CH17 ILLUSTRATION`（无 A4 白底）；点击插图打开深色全屏灯箱，显示右上角关闭按钮与 `PDF 第 35 页插图 · 双指缩放 1.0x`。 | [第 17 章正文](../artifacts/verification/0.2.1/05-new-pdf-ch17-paginated.png) · [第 17 章内嵌插图](../artifacts/verification/0.2.1/06-new-pdf-ch17-image.png) · [全屏缩放灯箱](../artifacts/verification/0.2.1/07-lightbox-zoomable.png) |
| 半屏阅读设置、连续跨章滚动与冷重启恢复 | 呼出工具栏打开 `Aa` 半屏 `ModalBottomSheet`（背后正文与插图实时可见），切换至「上下滚动」立即生效；连续上滑无缝跨越章尾分隔线从 `第17章 崩溃回归 · 第 18/21 章 · 全书 84%` 进入 `第18章 边界之后 · 第 19/21 章 · 全书 86%`，顶栏章名同步更新；下滑可平滑回滚至 `第17章 崩溃回归`（83%）。再次滑至第 18 章（86%）后退出、`adb shell am force-stop com.yueye.reader` 杀进程冷重启并重开，UI 树确认直接恢复至滚动模式 `第18章 边界之后`（`18-1`～`18-3`、`第 19/21 章 · 全书 86%`）；随后切回「左右分页」仍停留在 `第18章 边界之后`（`18-2`，`第 19/21 章 · 第 2/9 页`）。 | [半屏阅读设置](../artifacts/verification/0.2.1/08-reader-settings-sheet.png) · [跨章滚动至第 18 章](../artifacts/verification/0.2.1/09-scroll-ch17-to-ch18.png) · [冷重启打开瞬间截图](../artifacts/verification/0.2.1/10-scroll-restart-restored.png) |
| 纯扫描版 PDF 导入与阅读 | 通过 SAF 导入 2 页纯图片 `scan-image-only.pdf`（耗时 <1s）：`parserVersion = 4`、`pdfPipelineVersion = 2`、`BLOCKS = 2`、`IMAGES = 2`，完整保留 `pdf-images/page-000001.jpg` 与 `page-000002.jpg`（各 70,051 字节），阅读器正常展示第 `1/2` 页不丢页。 | [纯扫描 PDF 元数据](../artifacts/verification/0.2.1/new-scan-meta.json) · [纯扫描 PDF 阅读](../artifacts/verification/0.2.1/11-scan-pdf-reader.png) |
| 崩溃日志检查 | 全流程结束后执行 `adb logcat -b crash -d`，**零 FATAL / 零崩溃记录**。 | 命令行实测记录 |

> 注：[10-scroll-restart-restored.png](../artifacts/verification/0.2.1/10-scroll-restart-restored.png) 抓拍于冷重启进入阅读器异步锚点定位刚落位前的首帧（底栏已显示 `第18章 边界之后 · 第 19/21 章 · 全书 86%`），紧随其后 200ms 抓取的真机 UI 树已落位至 `18-1`～`18-3` 段落且切回分页直接对应 `18-2`。

## Web 生产构建浏览器实测（`vite preview` @ `http://127.0.0.1:4173`）

| 验收项 | 实测结果 | 证据 |
|---|---|---|
| 设置页版本与阅读模式 | 412×915 移动视口下，`设置` 页展示 `v0.2.1 · 原型` 与 `0.2.1 · 可点击原型`；「阅读模式」分段控件含 `左右分页` / `上下滚动`，双向点击 `aria-checked` 切换正常；全程 0 控制台报错、0 失败请求。 | 浏览器实测记录 |
| 正文点击呼出工具栏、阅读内设置与连续滚动 | 加载样例书并打开《长夜行舟》，直接点击正文 `<p>` 文本可呼出顶部工具栏；`Aa` 阅读设置面板内存在「阅读模式」分段控件，切至 `上下滚动` 后 3 章连续渲染（`.reader-scroll-chapter` = 3），3 张插图均正常显示（`.reader-image-error` = 0）；滚动并刷新页面重开后仍保持滚动模式。 | [Web 滚动阅读截图](../artifacts/verification/0.2.1/12-web-scroll-reader.png) |
| 浏览器端真实 PDF 导入与阅读（图文 + 纯扫描） | 在 412×915 移动视口下通过 `<input type="file">` 实测导入 `pdf-20-chapters.pdf` 与 `scan-image-only.pdf`，全程 **0 控制台报错**：<br>1) `pdf-20-chapters.pdf` 成功识别 **20 章**（`第01章 晨光`～`第20章 终章`）；点击正文呼出顶栏正常；跳至 `第17章 崩溃回归` 后无反斜杠泄漏，自然段合并完整（首屏 3 段字符数 `[43, 259, 259]`）；切至滚动模式后 20 章连续渲染（`.reader-scroll-chapter` = 20）、`.reader-image-error` = 0，刷新页面后书库恢复「上次读到 · 第 17 章 / 读至 79%」且设置保持 `上下滚动`（注：滚过第 18 章标题边缘时进度条仍停在第 17 章/79%，为 `content-visibility: auto` 与滚动容器高度估算联动差异，留作后续微调观察项）。<br>2) `scan-image-only.pdf` 完整保留并渲染 2 张扫描页图（`img[data-testid="reader-image"]` = 2，`blob:` URL 均正常可见，`.reader-image-error` = 0，底栏显示 `进度已自动保存 · 2 张图`）。 | [Web 纯扫描 PDF 实测截图](../artifacts/verification/0.2.1/13-web-scan-pdf.png) |
