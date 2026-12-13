# 枕书（Zhenshu）1.0.1 构建与验收报告

> 隐私与仓库洁净：本次全流程验收均使用合成、非敏感测试样本，真机测试目录 `/sdcard/Download/yueye-test/`、临时 `/sdcard/ui.xml` 及测试保存到相册的合成图片已全部清理，仓库内不含任何个人真实书籍名称、隐私正文或真实书籍截图。

---

## 一、交付产物与校验信息

| 产物 | 版本 / 平台 | 文件大小 | SHA-256 |
|---|---|---|---|
| [yueye-1.0.1-debug.apk](../artifacts/yueye-1.0.1-debug.apk) | `1.0.1` / `versionCode = 7` / `com.yueye.reader`（minSdk 26 / targetSdk 36） | `27,902,411` 字节 | `289CEEACCFAEFC395D68FE8E6003B628EEECAD3520C296118CE344DAAEC69CEE` |
| [yueye-server-windows-amd64.exe](../artifacts/yueye-server-windows-amd64.exe) | `1.0.1` / `windows/amd64`（零 CGO 纯 Go SQLite） | `16,532,992` 字节 | `9AFE032DD705792E3AABB020E55D80E355C202BBADA7FD800F260D563E83D921` |
| Linux 交叉编译验证 | `linux/amd64`、`linux/arm64`（`CGO_ENABLED=0`） | 已验证编译通过（临时输出已清理） | — |
| 真机覆盖升级校验 | Android 14 真机（`22041216C / xaga`，序列号 `8XLJ5HMBY9K7EY5T`）安装并核验 `versionCode = 7, versionName = "1.0.1"` 成功 | — | — |

---

## 二、核心功能实现摘要

1. **彻底根治 PDF 照片跑到「最后一章之下」（Android + Web 双端对称）**：
   - **章节标题分隔符增强**（[PdfPages.kt](../android/app/src/main/kotlin/com/yueye/reader/core/PdfPages.kt)、[pdfReflow.ts](../src/lib/pdfReflow.ts)）：放宽中文/特殊章节分隔符规则，兼容 `第 123 章 · 副标题`、`第123章·副标题`、`第 2 章：A、B` 等格式，同时保留 `，,。.；;！!？?…` 防止正文误切。
   - **大图 + 短章标题（`< 10` 字）不丢文字**（[PdfImporter.kt](../android/app/src/main/kotlin/com/yueye/reader/core/PdfImporter.kt)、[pdf.ts](../src/lib/pdf.ts)）：只要 `effectiveChars >= 10 || hasStandaloneHeading` 即保留文字层；Android 端对短标题矢量/蒙版页回退渲染整页图。
   - **章前插图自动吸附至紧邻章首**（[PdfTextReflow.kt](../android/app/src/main/kotlin/com/yueye/reader/core/PdfTextReflow.kt)、[pdfReflow.ts](../src/lib/pdfReflow.ts)）：首页纯图不建伪章直接吸附至首章顶部；同页标题上方图及独立纯图页紧接下一章时自动剥离并前置吸附至下一章顶部；文中图、尾图与纯图 PDF 保持原位。
   - **分段合并锚点重排 + 旧书一键无损重整**（[BookSegmentMerger.kt](../android/app/src/main/kotlin/com/yueye/reader/core/BookSegmentMerger.kt)、[BookStore.kt](../android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt)、[segmentMerger.ts](../src/lib/segmentMerger.ts)、[store.tsx](../src/store.tsx)、[LibraryScreen.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt)、[LibraryView.tsx](../src/components/LibraryView.tsx)）：新增 `reorganizeSnapshotChapters` 与源分段锚点排序；Android `BookRepository.reorganizeBook` 与 Web `reorganizeBook` 支持在「分段管理」中一键重整旧书章节与插图并自动重对齐阅读进度。

2. **左侧全高抽屉——「目录 / 插图」双标签（Android + Web）**：
   - **Android**（[ReaderDrawerAndGallery.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/ReaderDrawerAndGallery.kt)、[ReaderScreen.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt)）：接入 `ModalNavigationDrawer`（`gesturesEnabled = drawerState.isOpen` 防手势冲突），宽度 `min(320.dp, 86% 屏宽)`，支持「目录（N 章）」自动定位当前章、搜索清除、正倒序、仅看含图、含图角标，以及「插图（M 张）」3 列按章分组 Coil 下采样缩略图网格。
   - **Web**（[readerGallery.ts](../src/lib/readerGallery.ts)、[ReaderView.tsx](../src/components/ReaderView.tsx)、[reader.css](../src/components/reader.css)）：升级为左侧全高滑出抽屉，完整实现同款双标签、角标、正倒序、仅看含图与 3 列分组画廊。

3. **底部快捷控制栏、全屏连看插图、沉浸式阅读与音量键翻页**：
   - **底部快捷控制栏**：呼出菜单时同步显隐上排 `上一章` + 章节进度滑块（拖动实时预览目标章名与百分比，松手跳转）+ `下一章` 与下排 4 枚快捷按钮（`目录`、`主题循环`、`阅读模式`、`排版`）。
   - **全屏连看查看器**（[GalleryImageLightbox](../android/app/src/main/kotlin/com/yueye/reader/ui/ReaderDrawerAndGallery.kt)、[ImageLightbox.tsx](../src/components/ImageLightbox.tsx)）：支持全书插图左右连看（Android `HorizontalPager` `userScrollEnabled = scale <= 1.05f` 防误翻，支持 1x–4x 缩放与双击切换）、`第 X/N 张 · 所属章节`、一键「跳至此章」及「保存到相册 / 下载」（Android 10+ 免权限写入 `Pictures/Zhenshu`）。
   - **沉浸式与音量键翻页**（[ReaderSettings.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/ReaderSettings.kt)、[MainActivity.kt](../android/app/src/main/kotlin/com/yueye/reader/MainActivity.kt)）：新增 `volumeKeyPaging` 与 `immersiveMode` 设置项；`WindowCompat.getInsetsController` 阅读态自动隐藏系统栏；`onKeyDown` / `onKeyUp` 仅在阅读正文且无遮挡面板时拦截音量键翻页/滚动；底部常驻精简信息栏展示 `HH:mm` · 当前章名与页码/章序 · 全书 `%`。

---

## 三、自动化门禁执行结果

| 端 | 执行命令 | 实测结果 |
|---|---|---|
| Android 单测、Lint 与 APK | `cd d:\阅读\android; $env:GRADLE_USER_HOME="d:\阅读\android\.gradle-home"; .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe"` | **`BUILD SUCCESSFUL`**；`testDebugUnitTest` 全部通过（含 `PdfPagesTest`、`PdfTextReflowTest`、`BookSegmentMergerTest`、`BookStoreSegmentTest`、`ReaderDrawerAndGalleryTest` 等）；`:app:lintDebug` **0 错误**；产出 `1.0.1` APK |
| Web 单测、类型检查与构建 | `pnpm test && pnpm run typecheck && pnpm run build` | **16 个测试文件、89 项测试全部通过**（0 失败、0 跳过）；`tsc -b` **0 错误**；`vite build` 顺利产出 `dist/` |
| Go Server 单测与编译 | `cd d:\阅读\server; $env:CGO_ENABLED="0"; go test -v ./...` | **全部 6 个包、19 项测试通过**；Windows `amd64` 与 Linux `amd64`/`arm64` 交叉编译全部通过 |

---

## 四、真机端到端验收矩阵（`22041216C / xaga`，Android 14）

| 验收场景 | 实测过程与量化指标 | 结论 |
|---|---|---|
| **1. 版本号与新设置项核验** | 真机覆盖安装 `yueye-1.0.1-debug.apk`，核验 `versionCode = 7, versionName = "1.0.1"`；设置页底栏显示 `枕书（Zhenshu） 1.0.1 · 包名 com.yueye.reader`，`音量键翻页` 与 `沉浸式全屏阅读` 开关默认开启且可切换。 | **通过** |
| **2. 合成 PDF 导入与章节/插图位置核验** | 导入含首页纯图、短标题（`< 10` 字 + `·` 分隔符）、文中图、独立纯图页、同页标题上方图（`：` / `、` 分隔符）与封底尾图的合成 PDF；读取 `meta.json` 实测严格为 **3 章**（`第 1 章 · 初雪`、`第 2 章：林间、渡口`、`第 3 章 归途`），`missingImages: []`，**6 张插图全部精准吸附归属对应章节（ch0: 3 张、ch1: 2 张、ch2: 1 张），0 伪章、0 跑尾**。 | **通过** |
| **3. 沉浸阅读、音量键翻页与底栏控制** | 打开阅读器确认系统状态栏与导航栏自动隐藏，底部常驻信息栏清晰展示 `时间 · 章名与页码 · %`；发送 `KEYCODE_VOLUME_DOWN` 精准翻至 `2/5 页` 且不弹出系统音量条；点击正文呼出顶栏与底部快捷控制栏（滑块与 4 枚快捷按钮）。 | **通过** |
| **4. 左侧抽屉双标签与全屏连看查看器** | 展开左侧全高抽屉：「目录（3 章）」显示 `3图 / 2图 / 1图` 角标、当前章高亮、搜索与仅看含图/正倒序筛选；「插图（6 张）」按章分组 3 列网格展示；全屏查看器左滑切换至 `第 4/6 张 · 第 2 章：林间、渡口`，点击「保存到相册」成功写入 `/sdcard/Pictures/Zhenshu/` 并弹提示，点击「跳至此章」精准跳至第 2 章。 | **通过** |
| **5. 分段重整与稳定性清理** | 长按书库卡片进入「分段管理」点击「重整章节与插图」，提示 `已完成章节与插图重整（共 3 章）` 且阅读进度（第 2 章 / 44%）保真；`adb logcat -b crash -d` 确认 **0 崩溃**；测试样本与真机临时文件已全部清理。 | **通过** |
