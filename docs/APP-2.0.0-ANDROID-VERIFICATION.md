# 枕书（Zhenshu）Android 2.0.0 验收报告

- **版本**：`2.0.0`（`versionCode = 21`，基于 `1.7.3` 基线增量演进）
- **改造范围**：仅限 Android 工程（`android/`），`src/` 与 `server/` 零改动；`artifacts/` 下既有 `0.1.0`～`1.7.3` 与服务端产物完好无改
- **核心交付**：5 大功能模块全链路落地（常用找书网站收藏 + App 内防外跳/防弹窗 WebView 浏览器直存系统 Download、目录章节自定义拖拽排序/重命名/删废章双入口 + 三端原子联动、书架外露批量整理 + 批量合并 + 封面管理升级、同系列 `小棠1/2/3` 识别归并 + 无「第x章」自然数字排序、版本号升级与 R8 保护）

---

## 一、5 大模块改动摘要

### 模块 1：内置「常用找书网站」收藏 + App 内 WebView 浏览器
- **数据层**：新建 [WebSiteStore.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/data/WebSiteStore.kt)（`filesDir/web_bookmarks.json` 原子持久化），提供纯函数 `normalizeBookmarkUrl`（自动补全 `https://`，严格拒绝 `javascript:`/`file:`/`content:`/`data:`/`intent:` 等非 HTTP/HTTPS 协议）、`sortWebSiteBookmarks`（置顶降序 → `sortOrder` 升序）、`exportBookmarksJson` / `importBookmarksJson`（按规范化 URL 去重合并）与 `classifyWebNavigationUrl`（区分 `ALLOW_IN_WEBVIEW` / `BLOCK_EXTERNAL_SCHEME` / `BLOCK_UNSAFE`）。
- **内置浏览器**：新建 [WebSiteBrowserScreen.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/WebSiteBrowserScreen.kt)，与 `RemoteLibraryScreen` 同级全屏承载；顶栏含关闭、标题/Host、已拦截计数微标与更多菜单，下方 2dp 细进度条；底栏含后退、前进、刷新/停止与外部浏览器打开；`shouldOverrideUrlLoading` 拦截第三方外跳 Scheme 并在底栏上方弹出确认条（仍要打开 / 忽略），兼容 `blob:`/`data:` 内嵌下载友好提示且放行空白子帧；启用 `setSupportMultipleWindows(true)` + `javaScriptCanOpenWindowsAutomatically = false` 拦截非手势广告弹窗，用户主动点击 `target="_blank"` 新窗链接采用 `view.post` 异步安全转发至当前 WebView 并销毁临时 WebView（杜绝 Chromium 原生回调栈重入崩溃）；`setDownloadListener` 优先按 RFC 5987 解码 UTF-8 中文文件名并透传 `Cookie`/`User-Agent`/`Referer` 通过系统 `DownloadManager` 直存 `Environment.DIRECTORY_DOWNLOADS`；退出 `DisposableEffect` 完整清理并销毁 WebView。
- **导入页集成**：在 [LibraryScreen.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt)「导入书籍」页顶部新增「常用找书网站」卡片，支持直开内置 WebView、添加/编辑、置顶/上下排序、删除及 JSON 剪贴板/文件导出与去重恢复。

### 模块 2：目录章节自定义拖拽排序 + 重命名 + 删除废章（双入口 + 三端联动）
- **核心算法**：新建 [ChapterOrderHelper.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/core/ChapterOrderHelper.kt)，提供 `ChapterEditItem`、`smartSortChapterEdits`、`buildChapterRemap` 与 `resolveRemappedCurrentChapter`。
- **三端原子同步**：
  - [BookStore.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt) 新增 `Book.customChapterOrder`、`applyChapterEdits`（先调用 `ensureLegacySegmentLocked` 保护原始分段快照，再原子重建 `source.txt`/`meta.json` 并精准重映射阅读进度）与 `resetChaptersToDefault`（基于原始分段快照重建默认顺序并找回被删章节）；
  - [AnnotationStore.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/data/AnnotationStore.kt) 新增 `remapChapters` 同步更新书签与划线的章节索引及标题、自动清理指向已删章的条目；
  - [TtsBookmarkStore.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/tts/TtsBookmarkStore.kt) 新增 `remapChapter`，[ReaderTtsManager.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsManager.kt) 新增 `stopIfActiveForBook` 与 `stopAndRemapChaptersIfNeeded`。
- **编辑器与双入口**：新建 [ChapterOrderEditorDialog.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/ChapterOrderEditorDialog.kt)（纯 Compose `pointerInput` 拖拽手柄 + 边界滚动 + 置顶/置底/上移/下移/重命名/删除菜单 + 一键按数字智能重排 + 恢复默认二次确认 + 全屏无黑条 Edge-to-Edge 适配），同时接入 [ReaderDrawerAndGallery.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/ReaderDrawerAndGallery.kt) / [ReaderScreen.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt)（保存后热刷新 `loaded`、`annotations` 与 `BlockTextCache` 并原地保持原章新索引）及 [LibraryScreen.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt) 单书详情面板。

### 模块 3：书架外露批量整理 + 批量合并 + 封面管理升级
- **书架外露与批量合并**：[LibraryScreen.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt) 书架非空时顶栏直接外露「整理」入口（同步优化顶栏间距确保多位数书籍计数下「我的书架」零截断）；`BatchFloatingActionBar` 升级为「移入书单 | 合并 | 删除」，选中 >=2 本支持弹窗选主书顺序合并为一体并清理源书；单选 1 本时顶栏提供快捷「换封面」。
- **封面管理升级**：单书详情面板头部升级为左侧 56×84dp 2:3 实景封面卡片（带右下角编辑徽标，点击直进封面设置）+ 右侧书名/作者/状态信息；[BookStore.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt) 新增 `setCustomCoverFromBookImage`（同时兼容位图裁切 2:3 JPEG 与书内 SVG 插图直设自定义封面，并由 `clearCustomCover` 统一恢复默认）；封面弹窗支持相册选图、3 列书内插图网格点选与恢复默认。

### 模块 4：同系列归并识别优化（`小棠1/2/3`）+ 无「第x章」自然数字排序
- **同系列识别**：[SeriesTitleParser.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/core/SeriesTitleParser.kt) 新增紧贴阿拉伯尾号（`小棠1`/`小棠03`/`小棠12`）与括号/分隔符中文数字尾号（`小棠(二)`/`小棠_三`）解析，避开 4 位年份（`1984`/`2025`/`小棠2025`）与短前缀（`A1`）；`createBookFromSegment` 对无显式章/卷词缀的紧贴数字首本保留显示书名 `小棠1` 同时持久化基名 `seriesKey`；`matchTargetBook` 双向归一化兼容旧版 `1.7.3` 书架已存在的《小棠1》；新增 `compareNaturalFileNames` 在多选导入前对文件按自然数字预排序。
- **自然数字排章**：[BookSegmentMerger.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/core/BookSegmentMerger.kt) 新增 `parseFallbackChapterOrder`（开头序号、括号序号、末尾序号、纯数字，排除 4 位年份与卷首/序章），实现 `小棠1 → 小棠2 → 小棠3 → 小棠10` 自然数值排序；优化 `backfillSingleChapterTitle` 在 `segmentLabel` 为纯数字时保留完整可读章节名（如 `小棠2`）；保持显式章节与兜底数字章去重键分离防误覆盖。

### 模块 5：版本升级与 R8 规则
- [build.gradle.kts](file:///d:/阅读/android/app/build.gradle.kts) 升级至 `versionCode = 21`、`versionName = "2.0.0"`；
- [LibraryScreen.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt) 设置页顶部同步为 `v2.0.0`，页底同步为 `枕书（Zhenshu） 2.0.0`；
- [proguard-rules.pro](file:///d:/阅读/android/app/proguard-rules.pro) 补全 `ParsedSeriesName`、`ChapterEditItem`、`RemappedProgressTarget` 保护规则。

---

## 二、构建与全量单元测试

- **构建命令**：
  `Push-Location "d:\阅读\android"; $env:GRADLE_USER_HOME = "d:\阅读\android\.gradle-home"; .\gradlew.bat testDebugUnitTest assembleDebug assembleRelease "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe" --no-daemon`
- **构建结果**：`BUILD SUCCESSFUL`（0 编译错误、0 Kotlin 警告、`minifyReleaseWithR8` 与 `lintVitalRelease` 全通过）
- **单元测试**：**32 套件 / 205 项** 全部通过（0 失败、0 错误、0 跳过；完整保留既有 29 套件 / 185 项并新增 3 套件 / 20 项，覆盖 `WebSiteStoreTest`、`ChapterOrderEditTest`、`BookStoreTest` 及扩展后的 `SeriesTitleParserTest`、`BookSegmentMergerTest`）

### 增量产物清单与校验

| 产物 | 体积 | SHA-256 |
| --- | --- | --- |
| [yueye-2.0.0-debug.apk](file:///d:/阅读/artifacts/yueye-2.0.0-debug.apk) | 29,946,146 bytes (28.56 MB) | `477D86F7E64F6B89A361910E5C5FC81C774E31A2253FAF8D07978FFB952304D2` |
| [yueye-2.0.0-release-debugsigned.apk](file:///d:/阅读/artifacts/yueye-2.0.0-release-debugsigned.apk) | 8,969,162 bytes (8.55 MB) | `75F73042F1F740BBA8F7491CF4D6430A3312C0B0E6AA1ED057AA7C85647C90F9` |

---

## 三、真机 R8 Release 全链路实测与截屏人工自审

- **测试环境**：Android 14 真机（1080×2460，144Hz，手势导航，全部使用合成样例书籍与本地环回测试页，无隐私数据）
- **安装与升级兼容**：覆盖安装 `versionCode = 21` / `versionName = 2.0.0`，既有 `1.7.3` 本地书库 11 本离线书及阅读进度 100% 兼容显示

| 实测场景 | 实测结果 | 人工截屏审查 |
| --- | --- | --- |
| 常用找书网站添加、置顶、管理与复制 JSON 备份 | 导入页顶部卡片正常展示与排序，管理弹窗复制备份 JSON 成功 | 通过 |
| 内置 WebView 加载、站内跳转 + 返回键后退 | 正常加载测试页与第 2 页，按返回键优先网页后退而非退出浏览器 | 通过 |
| 内置 WebView 拦截 `intent://` 外跳与无应用兜底 | 顶栏显示「已拦截 1」微标，底部弹出克制确认条（忽略 / 仍要打开）；点「仍要打开」且本机无对应应用时给出友好提示零崩溃 | 通过 |
| 内置 WebView `target="_blank"` 新窗转发与 `Blob` 下载 | 点击 `target="_blank"` 安全在当前 WebView 打开第 2 页且返回键正常回退；触发 `Blob` 下载展示内嵌下载外跳提示条 | 通过（已修复复测暴露的 `onCreateWindow` 同步销毁原生崩溃） |
| 内置 WebView 直链下载与 RFC 5987 中文文件名落盘 | 唤起系统 `DownloadManager`，实测落盘 `/sdcard/Download/zhenshu-demo-2.0.0.txt` 与 `/sdcard/Download/小棠番外.txt` | 通过 |
| 同系列乱序导入（`小棠1.txt` → `小棠3.txt` → `小棠2.txt`，无「第x章」） | 底部浮现「已自动归入《小棠1》· 撤销 / 另存新书」，目录自然排为 `小棠1 → 小棠2 → 小棠3` | 通过 |
| 目录编辑器双入口 + 30 章折行不等高真机拖拽排序 | 真机连续拖拽跨越双行折行章节（第 1 章拖至第 5 位、第 2 章拖至第 10 位）及保存持久化均精准无回弹；重命名/删废章/恢复默认三端同步（含改名章节正文哈希映回） | 通过（已修复首轮顶栏黑条与跨不等高行拖拽回弹锁死） |
| 书架顶栏外露「整理」+ 批量合并 + 批量删除 + 单选换封面 | 顶栏完整显示「我的书架 12 本 [整理]」零截断；合并 `杂记甲` + `杂记乙` 为 2 章一体书；批量删除正常 | 通过（已修复首轮实测 12 本时标题省略，复测无截断） |
| 单书详情封面缩略图 + 从本书插图选封面 + 恢复默认 | 详情头部 56×84dp 实景封面 + 编辑徽标清晰；点选书内插图（含 SVG）设为封面并成功恢复默认 | 通过（已补齐 SVG 插图直设自定义封面支持并复测通过） |
| 明暗双主题（素白 / 墨砚）视觉与零紫偏核验 | 墨砚深色下书架、单书详情 Sheet、全屏目录编辑器均为纯正中性炭黑，零 M3 紫偏 | 通过 |
| 零退化门禁（版本号 / 阅读器 `ΔY` / 1.7.3 听书重进 / `logcat`） | 设置页顶部 `v2.0.0`、页底 `枕书（Zhenshu） 2.0.0`；阅读器 `yHidden=280px, yTools=280px, ΔY=0px`；听书暂停退出重进稳停 `小棠2`；`logcat` 0 `AndroidRuntime:E`、0 崩溃、0 R8 异常 | 通过 |
