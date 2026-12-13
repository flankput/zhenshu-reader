# 枕书（原名阅页）

[![License: MIT](https://img.shields.io/badge/License-MIT-black.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-2.4.1%20%7C%20API%2026%2B-black.svg)](https://github.com/flankput/zhenshu-reader/releases)

枕书是一款面向中文长篇小说与图文混排书籍的开源个人离线与网页阅读器。仓库包含三个独立模块，当前演进聚焦 **Android 原生端**。

| 模块 | 当前源码版本 | 维护状态 | 核心定位与能力 |
| --- | --- | --- | --- |
| **Android**（`android/`，Kotlin / Jetpack Compose） | **2.4.1**（`versionCode 29`） | **活跃演进（主端）** | 本地多格式阅读（TXT/Markdown/PDF/DOCX/EPUB/ZIP/SAF 文件夹）、分页与连续滚动、全文搜索、书单/系列/目录编辑、黑白极简外观系统、本地与网页听书（TTS）及后台播控；网页阅读沉浸式三区手势、抽屉目录筛选、M3 快捷外观、3 章窗口连续跨章滚动、无痕边界与追更离线缓存；可选连接电脑书库同步 |
| **电脑书库服务端**（`server/`，Go / SQLite） | 1.1.0 | **按需使用（稳定保留）** | 扫描电脑本地目录，向客户端提供书籍下载及阅读进度、偏好同步；部署与使用见 [服务端说明](server/README.md) |
| **Web 原型**（`src/`，React / TypeScript） | 1.2.0 | **历史参考（源码冻结）** | 早期界面探索与基础图文阅读、电脑书库连接及模拟 Drive 演示原型，不再同步新增 Android 2.x 网页阅读/听书特性 |

Android 可完全单机离线使用；需要多端同步时，可按需运行 `server/` 电脑书库服务端。Android 的 Google Drive 导入通过系统文件选择器（SAF）授权，无需配置 Google Cloud OAuth。

## 构建原生安卓 APK（主端）

需要 JDK 17、Android SDK Platform 36、Gradle 8.14.6。详细配置、功能使用说明与安全限制见 [Android 工程说明](android/README.md)。

```powershell
cd android
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

离线全量构建、单测与 Lint 示例（使用仓库内预缓存 `.gradle-home`）：

```powershell
gradle --offline --max-workers=2 '-Pkotlin.compiler.execution.strategy=in-process' :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
```

默认 `applicationId` 为 `com.yueye.reader`，默认构建输出位于 `android/app/build/outputs/apk/debug/app-debug.apk`。原位覆盖安装到已连接真机：

```powershell
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

> **安装包下载与分发说明**：可直接前往 [GitHub Releases](https://github.com/flankput/zhenshu-reader/releases) 下载已编译的 Android APK 与 SHA-256 校验文件。仓库本地 `artifacts/` 目录归入 `.gitignore`、不提交至 Git。

## 运行 Web 原型（历史参考）

需要 Node.js 22+ 和 pnpm：

```bash
pnpm install --config.node-linker=hoisted
pnpm run dev
```

打开 `http://127.0.0.1:5173`（建议 390×844 或 430×932 手机视口）。校验命令：`pnpm test`、`pnpm run typecheck`、`pnpm run build`。原型中的模拟 Drive、离线、下载与常亮均为明确标注的交互模拟，不代表真机原生行为。

## 目录结构

| 路径 | 内容 |
| --- | --- |
| `android/` | Kotlin / Jetpack Compose 原生安卓工程（主端） |
| `android/tools/` | 活跃验证工具与受控实验服务（见 [工具脚本说明](android/tools/README.md)） |
| `server/` | Go / SQLite 电脑书库同步服务端（1.1.0，按需使用） |
| `src/` | React / TypeScript 浏览器原型（1.2.0，历史参考） |
| `docs/` | 近期版本设计、Code Review 与验收报告；早期 0.2.0–2.2.2 历史记录归档于 `docs/archive/` |
| `samples/` | 可重复生成的长文、图文与异常测试样本（真实个人样本不入库） |
| `scripts/` | 测试样本生成与 Gemini 项目快照导出脚本（`export-gemini-bundle.ps1`） |
| `artifacts/` | 本地归档的 APK、校验摘要与脱敏验证证据（`.gitignore` 忽略，不提交 Git） |

## 核心文档

- [产品定位与能力全景](PRODUCT.md)
- [Android 工程与功能说明](android/README.md)
- [Android 工具与验证脚本说明](android/tools/README.md)
- [电脑书库服务端说明](server/README.md)
- [2.4.1 代码审查、重构与 Lint 治理报告](docs/APP-2.4.1-ANDROID-REVIEW.md)
- [2.4.1 构建与真机保数据回归验收报告](docs/APP-2.4.1-ANDROID-VERIFICATION.md)
- [2.4.0 网页阅读与听书设计记录](docs/APP-2.4.0-ANDROID-DESIGN.md)
- [2.4.0 验收报告](docs/APP-2.4.0-ANDROID-VERIFICATION.md)
- [2.3.0 设计记录](docs/APP-2.3.0-ANDROID-DESIGN.md) · [2.3.0 验收报告](docs/APP-2.3.0-ANDROID-VERIFICATION.md)
- [测试样本生成说明](docs/SAMPLES.md)
- [第三方许可与测试资源来源](THIRD_PARTY_NOTICES.md)

早期 0.2.0–2.2.2 版本文档、旧 Web 原型产物与早期测试记录已归档至 `docs/archive/`（分 `versions/`、`prototype/`、`legacy/` 三个子目录）保留备查。

## 验证边界

浏览器自动化与纯单测不能替代真实 Android 设备上的系统文件选择器（SAF）权限、WebView 站点交互、前台听书服务与保数据原位升级验证。每项真机能力须在真机上单独核验并留存证据，未验证项均如实标注。

## 开源协议与免责声明

- 本项目源码采用 [MIT License](LICENSE) 开源；所依赖的第三方组件与测试资源许可声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 本软件为通用本地文档与网页阅读工具，**不内置任何书源、版权书籍或爬取规则**。用户自行导入的本地文档或主动访问的外部网页内容，其合法性与版权责任由用户自行承担。

## 参与贡献

欢迎通过 Issue 反馈问题、提出建议或提交 Pull Request。提交前请确认：
- Android UI 颜色统一取自 `ThemeEngine.kt` 语义色板，图标统一使用 `AppIconsAndButtons.kt` 中的 `AppIconToken`；
- 本地测试全部通过（`./gradlew :app:testDebugUnitTest` 与 `node android/tools/reading_rules_test.cjs`）；
- 源码与文档保持 UTF-8 + LF 行尾（仓库根目录 `.gitattributes` 已自动约束）。
