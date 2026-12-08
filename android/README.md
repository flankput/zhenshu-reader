# 阅页原生安卓 MVP

Kotlin + Jetpack Compose 单模块应用，包名 `com.yueye.reader`，最低 Android 8.0（API 26），目标/编译 API 36。

## 已实现

- 书库：自动封面、搜索、最近阅读/书名排序、长按删除。
- 导入：系统 SAF 文件选择器导入 TXT/Markdown/PDF；PDF 使用 PDFBox 抽取文字层，并由 Android PdfRenderer 逐页保存版面图片，最多 600 页；ZIP 正文与相对路径图片一起导入；从 Google Drive 等文档提供方选择整个文件夹，保留 `images/` 相对路径。无需先配置 Google Cloud OAuth。
- 解析：UTF-8/UTF-16/GB18030、BOM、中文 `第X章/第X回/卷/篇` 与 Markdown 一/二级标题、长段落分块、标准 Markdown 图片与 `<img>`。
- 阅读：章节目录和搜索、上下章、字号、行距、三种主题、插图查看、缺图占位以及屏幕常亮。0.2.0 默认左右分页，可切换为章内滚动，两种模式共用章节和内容块位置。滚动模式在版式允许时恢复块内偏移。
- 单文件处理期间可取消导入。取消后清理暂存文件，书库中的现有书籍继续保留。
- 存储：原文、图片、元数据与进度均在应用私有空间，导入后断网可读；无全盘存储权限、无云同步。PDF 原文件不长期保留，提交成功后保存提取正文与逐页派生图。

## 构建

需要 JDK 17、Android SDK Platform 36、Build Tools 与可访问 Maven 仓库的网络。当前开发机 SDK 在 `D:\dev\android-sdk`。

```bash
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Windows 可使用 `build-debug.sh`（Bash）或 `gradlew.bat`。APK 输出：

```text
app/build/outputs/apk/debug/app-debug.apk
```

安装到已连接设备：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`local.properties`、Gradle 缓存、构建产物均不提交 Git。首次构建需下载依赖；网络不稳定时可使用 `settings.gradle.kts` 中的镜像。

## Google Drive 导入（无需 OAuth 配置）

首版采用 Android Storage Access Framework（SAF）。在导入页选择“从 Drive/系统选择文件夹”，在系统文件选择器中打开 Drive，选择小说文件夹并授权。应用只读取用户选中的文件/文件夹，Drive 通过系统文档提供方授予权限；不需要 Google Cloud 项目、API Key、OAuth client ID、SHA-1 或全盘存储权限。单个 TXT/Markdown/PDF 也可用普通“选择文件”导入。

文件夹导入要求根目录恰有一个 TXT/Markdown 正文，图片放在 `images/` 等相对子目录。导入时逐项复制到应用私有空间，完成后断网可读。系统可能先要求文件被下载到本机；Drive 中的占位文件不能离线流式读取时，系统会显示自己的错误。

## 导入与安全限制

| 项目 | 限制 |
|---|---|
| 正文大小 | 单文件及 Drive 单文件下载均不超过 12 MiB |
| PDF | 文件不超过 100 MiB、最多 600 页、提取正文不超过 12 MiB；逐页保存 JPEG 版面图并抽取文字层 |
| PDF 渲染资源 | 单页 JPEG 不超过 8 MiB，页面图合计不超过 160 MiB，最长渲染边 1600 px |
| PDF 文字 | 无文字层的扫描件仍可看页面图，但不进行 OCR |
| ZIP 项数 | 最多 5,000 |
| ZIP 解压总量 | 最多 512 MiB |
| ZIP 正文 | 根目录必须且只能有一个 TXT/Markdown 正文 |
| Drive/SAF 文件夹 | 同样最多 5,000 项、512 MiB，单文件不超过 12 MiB |
| 图片 | 本地相对路径；远程图片不下载，不保留可执行路径 |

ZIP 拒绝绝对路径、盘符、反斜杠、NUL 与 `..`；缺失图片保留明确占位。所有解析、复制、元数据读写均在 IO 线程，正文按块读取，避免把整本正文一次性装入阅读界面。

## 已知限制

- 单文件和 Drive/SAF 文件夹中的每个下载文件不超过 12 MiB；封面图也不例外。
- 图片语法仅支持独占一行的标准 Markdown 图片和 `<img>`；标题后缀、引用式图片、同一行多图暂不支持。
- 不执行 HTML/JavaScript，不下载远程图片；不支持的 Markdown 结构按原文本展示。
- 进度以章节和块位置保存；大幅改字号或换屏幕后仍回到最近阅读块，不保证跨设备逐像素一致。
- PDF 文字与图片按页顺序编排，不尝试还原任意 PDF 的双栏/绝对坐标排版；复杂版式以保真页面图为准。
- PDF 导入需在本机渲染，耗时随页数增加；单次导入最多 600 页。
- 当前版本不提供浏览器式 Drive 目录或云端账户管理；Drive 访问仅通过用户选定的 SAF 文件夹完成。

## 验证

单元测试覆盖章节识别、无标题单章、Markdown 图片、路径穿越、长段落与 emoji 边界、编码探测边界、BOM、同名 `source.txt` 和 12 MiB 限制；0.2.0 另覆盖 PDF 逐页文字与页图顺序、17/18 章边界、阅读器位置钳制、章节局部锚点、有界图片解码与保存防抖。最终 clean 门禁为 32 项测试、0 失败、0 错误、0 跳过。

```bash
./gradlew :app:testDebugUnitTest
```

真实设备验收与 Drive 系统选择器联调结果见仓库根目录 `TESTING.md`。真实 Drive 提供方权限、下载和账号授权必须在设备上验证，不能仅凭 SAF 代码存在就宣称通过。
