# 阅页 0.4.0 构建与验收报告（智能分章清洗、中文长文精排与 DOCX 原生导入）

> 权威设计基线：[APP-0.4.0-DESIGN.md](./APP-0.4.0-DESIGN.md)
> 隐私与仓库洁净：本次全流程验收均使用合成、非敏感测试样本，临时目录与真机临时下载目录已全部清理，仓库内不含任何个人真实云盘书籍、隐私正文或真实书籍截图。

---

## 一、交付产物与校验信息

| 产物 | 版本 / 平台 | 文件大小 | SHA-256 |
|---|---|---|---|
| [yueye-0.4.0-debug.apk](../artifacts/yueye-0.4.0-debug.apk) | `0.4.0` / `versionCode = 5` / `com.yueye.reader`（minSdk 26 / targetSdk 36） | `26,897,606` 字节 | `F62E32CD4A26170F334BB6078B3E16A6F08EB66E01370CC9F7A62AB3068BFE80` |
| [yueye-server-windows-amd64.exe](../artifacts/yueye-server-windows-amd64.exe) | `0.4.0` / `windows/amd64`（零 CGO 纯 Go SQLite） | `16,377,856` 字节 | `63F84FD165178FD319ADE20376D63BC9D112BD38C035ADC99352B2CD22976AF3` |
| Linux 交叉编译验证 | `linux/amd64`、`linux/arm64`（`CGO_ENABLED=0`） | 已验证编译通过（临时输出已清理） | — |
| 真机覆盖升级校验 | Android 14 真机（`22041216C / xaga`，序列号 `8XLJ5HMBY9K7EY5T`）由 `0.3.0 / 4` 覆盖安装至 `0.4.0 / 5` 成功 | — | — |

---

## 二、全四阶段实现摘要

1. **阶段一：共享分章清洗引擎与 DOCX 解析核心**
   - **Android (`android/`)**：
     - 新增纯 Kotlin 模块 [ChapterSanitizer.kt](../android/app/src/main/kotlin/com/yueye/reader/core/ChapterSanitizer.kt)：实现文前引导式目录（`章节目录 / 目录 / Table of Contents`）与无引导连排目录（带字数后缀 `（xxxx 字）`、点线页码或与后文正文章号重复）的识别剥离；兜底禁止产生空章；保护短日记与卷首插图/序言不被误删。
     - 更新 [BookParser.kt](../android/app/src/main/kotlin/com/yueye/reader/core/BookParser.kt)：`BlockKind` 新增 `SUBHEADING`（`###`–`######` 不再触发分章）与 `LIST_ITEM`；`INDEX_VERSION` 升至 `5`；接入 `ChapterSanitizer.sanitizeIndexed`。
     - 新增 [DocxImporter.kt](../android/app/src/main/kotlin/com/yueye/reader/core/DocxImporter.kt)：零重型依赖（标准 `ZipInputStream` + `XmlPullParser`），安全解压校验（`<= 100 MiB`、`<= 5000` 项、`<= 512 MB`、防 `../` 路径穿越），解析 `word/_rels/document.xml.rels`、`word/styles.xml`、`word/document.xml` 及 `word/media/*`（降采样最长边 `<= 1600px`），兼容 `Heading1`/`Heading2`/`标题 1`/`标题 2` 与正则回退分章。
     - 更新 [PdfTextReflow.kt](../android/app/src/main/kotlin/com/yueye/reader/core/PdfTextReflow.kt) 接入 `ChapterSanitizer.sanitizeStructured`；[ReaderScreen.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt) 与 [ReaderStreamModel.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/ReaderStreamModel.kt) 升级为**字符数加权进度** `readerWeightedProgressPercent`。
   - **Web (`src/`)**：
     - 更新 [chapters.ts](../src/lib/chapters.ts) 与 [pdfReflow.ts](../src/lib/pdfReflow.ts) 实现与 Android 等价的目录剥离与禁空章清洗。
     - 新增 [docx.ts](../src/lib/docx.ts) 实现零重型依赖 `.docx` 解压解析与图片存入 IndexedDB。

2. **阶段二：Android 中文精排、Markdown 富文本、分页精化与旧书迁移**
   - [ReaderSettings.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/ReaderSettings.kt) 新增 4 项全局设置并在 `reset()` 中一并重置：`firstLineIndent`（默认 `true`）、`paragraphSpacingDp`（`4..28`，步进 `4`，默认 `12`）、`horizontalMarginDp`（`16 / 22 / 30`，默认 `22`）、`fontFamily`（`"sans"` / `"serif"`，默认 `"sans"`）。
   - 新增 [MarkdownInlineParser.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/MarkdownInlineParser.kt)（Compose `AnnotatedString` 解析粗体、斜体、删除线、行内代码、链接与反转义，智能跳过标题/小节/引用/列表/已有缩进段落）与 [BlockTextCache.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/BlockTextCache.kt)（单书 256 块 / `< 2 MB` LRU + `±8` 块异步预取）。
   - 升级 `ReaderStreamModel.kt` 与 `ReaderScreen.kt`：新增 `PageSlice` 与 `paginateChapterSlices` 对超长自然段按中文句末标点自动切片并移除分页内嵌 `verticalScroll`；移除每章末尾空白 `ChapterFooter` 页实现平滑跨章（全书末页保留「—— 全书完 —— / 返回书库」）；滚动模式章尾统一为 `—— 本章完 ——` / `—— 全书完 ——`；修正分页图片页左右 28% 翻页区不误触大图灯箱。
   - [BookStore.kt](../android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt)、[LibraryScreen.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt)、[RemoteLibraryScreen.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/RemoteLibraryScreen.kt) 接入 `.docx` 导入与筛选；`BookRepository.book(id)` 对旧版 TXT/MD 与 `pdfPipelineVersion >= 2` PDF 自动清洗空章并按标题/锚点重对齐进度。
   - `android/app/build.gradle.kts` 升级 `versionName = "0.4.0"`、`versionCode = 5`。

3. **阶段三：Go Server 与 Web 端全功能齐步**
   - **Go Server (`server/`)**：[config.go](../server/internal/config/config.go) 升级 `"0.4.0"`；[scanner.go](../server/internal/scanner/scanner.go) 新增 `.docx` → `"DOCX"` 且不折叠含 `.docx` 目录为 `FOLDER_ZIP`；[db.go](../server/internal/db/db.go) 通过 `PRAGMA table_info(user_settings)` 幂等迁移 4 新列；[httpapi.go](../server/internal/httpapi/httpapi.go) 支持 4 项新字段且向后兼容 `0.3.0` 旧客户端（缺省字段保留服务端已有值）。
   - **Web (`src/`)**：`package.json` 升级 `"0.4.0"`；同步更新 `types.ts`、`store.tsx`、`syncClient.ts`、`pagination.ts`、`markdown.tsx`、`reader.css`、`ReaderView.tsx`、`ReaderSettings.tsx`、`SettingsView.tsx`、`ImportView.tsx`。

---

## 三、自动化门禁执行结果

| 端 | 执行命令 | 实测结果 |
|---|---|---|
| Android 单测、Lint 与 APK | `cd d:\阅读\android; $env:GRADLE_USER_HOME="d:\阅读\android\.gradle-home"; .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe"` | **`BUILD SUCCESSFUL`**；`testDebugUnitTest` 全部通过（含 `ChapterSanitizerTest`、`DocxImporterTest`、`BookParserTest`、`MarkdownInlineParserTest`、`ReaderStreamModelTest`、`ReaderNavigationTest` 等）；`:app:lintDebug` **0 错误**；`:app:assembleDebug` 产出 `0.4.0` APK |
| Go Server 单测 | `cd d:\阅读\server; $env:CGO_ENABLED="0"; go test -v ./...` | **全部 5 个包、15 项测试通过**（含 `TestScanDetectsDocxAndDoesNotCollapseMixedFolder`、`TestIdempotentSettingsColumnMigration`、`TestSettingsSyncBackwardCompatibility`） |
| Go Server 多平台编译 | `GOOS=windows GOARCH=amd64`、`GOOS=linux GOARCH=amd64`、`GOOS=linux GOARCH=arm64`（`CGO_ENABLED=0`） | 全部编译通过 |
| Web 单测 | `pnpm test` | **14 个测试文件、73 项全部通过**（0 失败、0 跳过） |
| Web 类型检查与构建 | `pnpm run typecheck` && `pnpm run build` | **通过**（`tsc -b` 0 错误，`vite build` 顺利产出 `dist/`） |

---

## 四、真机端到端全矩阵实测（`22041216C / xaga`，Android 14）

| 验收场景 | 实测过程与量化指标 | 结论 |
|---|---|---|
| **1. 旧书自动迁移（`0.3.0 -> 0.4.0`）** | 在 `0.3.0` 导入合成带目录 PDF `toc-7ch-sample.pdf`，`meta.json` 记录 `parserVersion: 4`、文前产生 8 个空目录章、跳至正文第 1 章后虚高显示 `chapterIndex: 8, percent: 0.5333`（53%）。覆盖安装 `0.4.0` 后直接打开该书：`meta.json` 自动升级为 `parserVersion: 5`、章节精确收敛为 **7 章、0 空章**，`chapterIndex` 重对齐回 `0`、`percent: 0%` 且完整保留原阅读锚点；分页平滑跨入第 2 章；滚动章尾显示 `—— 本章完 ——`。 | **通过** |
| **2. 合成 DOCX 原生导入** | 通过系统 SAF（「Word / DOCX 文档」）导入 `rich-sample.docx`，`meta.json` 显示 `format: DOCX`、文前目录已剥离为 **3 章 0 空章**、`kinds` 含 `SUBHEADING / PARAGRAPH / QUOTE / LIST_ITEM / IMAGE`、`missingImages: []`；真机阅读截屏确认粗体、斜体、删除线、引用卡片、列表与内嵌插图完整渲染；连接电脑书库后 `DOCX` 筛选芯片正常列出 `rich-sample` 并按 SHA-256 匹配「已离线」。 | **通过** |
| **3. 超长段图文 Markdown/ZIP** | 导入含 **5,850 字连续单段**与插图的 `long-para-illustrated.zip`：分页模式下第 2 章超长单段自动按中文句末标点切分为 **19 页**，截屏确认每页末尾落在完整中文句号处、无文字溢出、无内嵌上下滚动；第 1 章插图页点击右侧 28% 翻页区直接翻入第 3/3 页（0 误触大图灯箱），点击中部正常弹出灯箱；平滑跨入第 3 章（无空白章尾页），全书末页正常展示「—— 全书完 —— / 返回书库」。 | **通过** |
| **4. 跨端设置同步（Android ↔ Server ↔ Web）** | 在真机修改「宽松边距 (`30`) + 衬线宋体 (`serif`)」，`/api/v1/sync/state` 立即持久化新字段；反向通过服务端提交 `firstLineIndent: false, paragraphSpacing: 20, horizontalMargin: 22, fontFamily: "sans"` 后在真机点击「立即同步进度与设置」，`shared_prefs/reader.xml` 实测已双向更新为一致值。 | **通过** |
| **5. 稳定性与环境清理** | 全流程结束后执行 `adb -s 8XLJ5HMBY9K7EY5T logcat -b crash -d` 确认 **0 崩溃**；已停止临时 `yueye-server` 后台进程、清理 `d:\阅读\.verify-tmp`、移除 `adb reverse` 并清理真机 `/sdcard/Download/yueye-test/` 临时测试目录。 | **通过** |
