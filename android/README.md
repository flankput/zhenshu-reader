# 枕书 Android

Kotlin + Jetpack Compose 单模块应用，包名 `com.yueye.reader`，最低 Android 8.0（API 26），目标 / 编译 API 36。

- **当前版本**：**2.4.1**（`versionCode 29`，纯维护优化版）—— 见 [2.4.1 代码审查与重构报告](../docs/APP-2.4.1-ANDROID-REVIEW.md) 与 [2.4.1 验收报告](../docs/APP-2.4.1-ANDROID-VERIFICATION.md)。
- **上一功能基线**：[2.4.0 设计记录](../docs/APP-2.4.0-ANDROID-DESIGN.md) · [2.4.0 验收报告](../docs/APP-2.4.0-ANDROID-VERIFICATION.md) · [2.3.0 验收报告](../docs/APP-2.3.0-ANDROID-VERIFICATION.md)。
- **历史版本归档**：0.2.0–2.2.2 版本设计与验收文档位于 `docs/archive/versions/`。
- **本机安装包归档路径**（`.gitignore` 忽略，不提交 Git）：`artifacts/yueye-2.4.1-release-debugsigned.apk`、`artifacts/yueye-2.4.1-debug.apk`、`artifacts/yueye-2.4.1-SHA256.txt`。

## 从网站阅读与听书

1. 在「找书」打开常用网站，使用网站自有表单登录。主页面默认允许脚本；需要跨站登录时可在右上菜单单独开启第三方 Cookie，用后可关闭。
2. 进入小说章节，首次识别时核对正文首尾，选择自动进入阅读器或保留手动切换。选区不准确时可点击「调整选区」或打开「自定义正文与翻章规则」，点击正文或导航元素并预览确认。
3. 沉浸式网页阅读器默认隐藏顶底栏，点击屏幕中央 1/3 显隐顶底栏，左/右区域或左右滑动翻页；章末/章首可顺滑跨章，目录侧边抽屉支持关键词筛选与当前章高亮。
4. 快捷外观面板提供素白、羊皮纸、墨砚、极夜黑四套黑白极简核心主题及字号/行距调节，并支持一键切入连续跨章滚动（3 章滑动窗口去重预加载，动态翻章站与缺页站点显示清晰分隔卡）。
5. 网页听书（TTS）支持句级高亮、迷你播控条、语速/音色/定时调节与切后台 `ReaderTtsService` 前台维持；普通模式静态章播完自动连读下一章，动态站/缺页/末章自动停住；无痕模式零落盘且退出即停。
6. 普通阅读自动记录至「找书 → 在线记录」，点击「入架」后显示在书库中；按站点开启无痕后沿用站点登录态但不落盘正文/进度，仅当主动长按段落或点击「标注」并二次确认时，才写入必要本地记录。
7. 可靠目录的新书默认追更，并支持按单章、后续 10/50/100 章、全部或自定义起止章批量离线缓存；清理临时缓存时自动保留主动下载章节、当前章与标注。

## 本地书库与阅读功能

- **书库**：自动生成或读取同目录封面、搜索、最近阅读 / 书名排序、书单分组、系列合并、批量管理与长按删除。
- **多格式导入**：通过系统 SAF 文件选择器导入 TXT、Markdown、EPUB、DOCX、PDF、ZIP 以及 Google Drive / 系统文件夹（保留 `images/` 相对路径，无需配置 Google Cloud OAuth）。单文件处理中可随时取消并清理暂存。
- **文本与排版解析**：自动探测 UTF-8 / UTF-16 / GB18030 与 BOM；识别中文 `第X章 / 第X回 / 卷 / 篇` 与 Markdown 一/二级标题、长段落分块、独占一行标准 Markdown 图片与 `<img>`。
- **本地阅读与听书**：左右分页（默认）与连续滚动双模式共用章节/块进度；支持章节目录、目录重排编辑、全文搜索、书签/划线/笔记、插图放大查看、屏幕常亮、本地 TTS 听书与黑白极简外观工作室。
- **数据存储与可选同步**：正文、图片、元数据与阅读进度均存于应用私有目录，断网可用；可按需连接 `server/` 电脑书库服务端（1.1.0）同步进度与偏好。

## 核心源码结构（2.4.1 模块化）

核心包位于 `android/app/src/main/kotlin/com/yueye/reader/`：

- `core/`：多格式解析与导入（TXT/Markdown、EPUB、DOCX、PDF 文字与页图、ZIP）。
- `data/`：书库持久化（`BookStore.kt`）、标注存储（`AnnotationStore.kt`）、SAF 文件夹导入。
- `online/`：网页正文识别、站点规则、目录与章节缓存、追更与在线记录。
- `tts/`：系统 TTS 引擎封装（`ReaderTtsManager.kt`）、前台服务（`ReaderTtsService.kt`）与网页听书策略（`WebTtsPolicy.kt`）。
- `sync/`：电脑书库同步客户端与协调器。
- `ui/`：黑白主题引擎（`ThemeEngine.kt`）、统一图标与按钮系统（`AppIconsAndButtons.kt`），以及已同包拆分维护的三大主界面模块：
  - 书库：`LibraryScreen.kt` + 拆分后的导入/弹窗/统计子文件
  - 本地阅读：`ReaderScreen.kt` + 拆分后的沉浸栏/辅助面板/阅读渲染子文件
  - 网页阅读：`WebReader.kt` + `WebReaderModels.kt` + `WebReaderSheets.kt` + 拆分后的滚动流/分页/听书桥接子文件

## 构建与验证

环境要求：JDK 17、Gradle 8.14.6、Android SDK Platform 36（本机 SDK 位于 `D:\dev\android-sdk`）。

```powershell
cd android
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

离线全量构建、单测与 Lint：

```powershell
gradle --offline --max-workers=2 '-Pkotlin.compiler.execution.strategy=in-process' :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
```

站点规则 DOM 契约测试（在仓库根目录运行）：

```powershell
node android/tools/reading_rules_test.cjs
```

更多受控实验服务与真机辅助脚本见 [Android 工具说明](tools/README.md)。原位覆盖安装（严禁卸载清数据）：

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 导入与安全限制

| 项目 | 限制 |
| --- | --- |
| 正文大小 | 单文件正文不超过 12 MiB，合并正文不超过 32 MiB |
| PDF | 文件不超过 100 MiB、最多 600 页、提取正文不超过 12 MiB；支持逐页保留原版面 |
| PDF 渲染资源 | 单页 JPEG 不超过 8 MiB，页面图合计不超过 160 MiB，最长渲染边 1600 px |
| PDF 文字 | 无文字层扫描件保留页面图展示，不执行 OCR |
| ZIP / SAF 文件夹 | 最多 5,000 项、总计 512 MiB，根目录须恰有一个 TXT/Markdown 正文 |
| 图片与安全 | 仅加载本地相对路径图片；拒绝路径穿越（`..`、绝对路径、反斜杠、NUL），不执行正文 HTML/JS |

## 已知限制

- 图片语法仅支持独占一行的标准 Markdown 图片和 `<img>`；引用式图片、同行多图暂不支持。
- 进度以章节与内容块锚点保存；大幅改字号或更换屏幕后回到最近阅读块，不保证跨设备逐像素一致。
- PDF 文字与图片按页顺序编排，复杂双栏版式以逐页原版面图为准。
- Drive 访问仅通过系统 SAF 文件/文件夹选择器完成，不内嵌云端账户浏览或 OAuth 令牌管理。
- 真实外部小说网站的登录验证、短信验证码与长期 Cookie 保持受目标站点策略影响，需用户在实际站点核验。
