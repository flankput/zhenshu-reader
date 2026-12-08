# 阅页原生安卓 MVP

Kotlin + Jetpack Compose 单模块应用，包名 `com.yueye.reader`，最低 Android 8.0（API 26），目标/编译 API 36。

## 已实现

- 书库：自动封面、搜索、最近阅读/书名排序、长按删除。
- 导入：系统 SAF 文件选择器导入 TXT/Markdown；ZIP 正文与相对路径图片一起导入；从 Google Drive 等文档提供方选择整个文件夹，保留 `images/` 相对路径。无需先配置 Google Cloud OAuth。
- 解析：UTF-8/UTF-16/GB18030、BOM、中文 `第X章/第X回/卷/篇` 与 Markdown 一/二级标题、长段落分块、标准 Markdown 图片与 `<img>`。
- 阅读：章节目录及搜索、上下章、字号、行距、日间/护眼/夜间、插图及点击查看、缺图占位、章节内像素位置与进度恢复、屏幕常亮。
- 存储：原文、图片、元数据与进度均在应用私有空间，导入后断网可读；无全盘存储权限、无云同步。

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

首版采用 Android Storage Access Framework（SAF）。在导入页选择“从 Drive/系统选择文件夹”，在系统文件选择器中打开 Drive，选择小说文件夹并授权。应用只读取用户选中的文件/文件夹，Drive 通过系统文档提供方授予权限；不需要 Google Cloud 项目、API Key、OAuth client ID、SHA-1 或全盘存储权限。单个 TXT/Markdown 也可用普通“选择文件”导入。

文件夹导入要求根目录恰有一个 TXT/Markdown 正文，图片放在 `images/` 等相对子目录。导入时逐项复制到应用私有空间，完成后断网可读。系统可能先要求文件被下载到本机；Drive 中的占位文件不能离线流式读取时，系统会显示自己的错误。

## 导入与安全限制

| 项目 | 限制 |
|---|---|
| 正文大小 | 单文件及 Drive 单文件下载均不超过 12 MiB |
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
- 当前版本不提供浏览器式 Drive 目录或云端账户管理；Drive 访问仅通过用户选定的 SAF 文件夹完成。

## 验证

单元测试覆盖章节识别、无标题单章、Markdown 图片、路径穿越、长段落与 emoji 边界、编码探测边界、BOM、同名 `source.txt` 和 12 MiB 限制。

```bash
./gradlew :app:testDebugUnitTest
```

真实设备验收与 Drive 系统选择器联调结果见仓库根目录 `TESTING.md`。真实 Drive 提供方权限、下载和账号授权必须在设备上验证，不能仅凭 SAF 代码存在就宣称通过。
