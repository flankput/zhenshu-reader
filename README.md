<div align="center">

# 枕书

**极简、无广告的开源中文阅读器**  
免费本地与网页听书 · 自由添加任意阅读网站 · 全格式本地离线阅读

[![License: MIT](https://img.shields.io/badge/License-MIT-black.svg)](LICENSE)
[![Release](https://img.shields.io/badge/Android-v2.4.1%20%7C%20API%2026%2B-black.svg)](https://github.com/flankput/zhenshu-reader/releases/latest)
[![Ad-Free](https://img.shields.io/badge/广告-零广告%20·%20开源纯净-black.svg)](#为什么选择枕书)

[⬇️ 下载最新 Android APK](https://github.com/flankput/zhenshu-reader/releases/latest) · [👀 界面预览](#界面预览) · [❓ 快速上手与 FAQ](#快速上手与常见问题) · [🛠️ 开发者指南](#开发者指南)

</div>

---

## 为什么选择枕书

市面上的阅读器往往充斥着开屏广告、弹窗推广、会员听书限制或繁杂的社区信息流。**枕书**只做一件事：**把阅读本身还给读者**。

| 核心差异 | 枕书的体验 |
| --- | --- |
| **极简无广告** | 零开屏、零弹窗、零信息流、零会员解锁，打开即读。 |
| **免费听书（本地 + 网页）** | 调用系统 TTS 免费离线朗读，支持后台前台服务播放、系统媒体栏/锁屏播控、语速与定时停止，以及网页章节播完**自动连读下一章**。 |
| **自由放置阅读网站** | 不内置违规书源，支持自由收藏与打开你常看的任意小说/文章网站，一键切入纯净正文阅读（支持沉浸三区分页、3 章滑动窗口连续跨章滚动与抽屉目录检索）。 |
| **多格式本地离线阅读** | 支持 `TXT`、`EPUB`、`PDF`、`DOCX`、`Markdown`、`ZIP` 及系统文件夹（SAF）导入；全文搜索、目录顺序编辑、书签/划线、书单与系列归类一应俱全。 |
| **黑白极简视觉体系** | 素白 / 羊皮纸 / 墨砚 / 极夜黑与自由配色纸纹定制，统一线性/填充图标控件，长时间阅读干净护眼。 |
| **无痕隐私边界** | 网页阅读支持单站无痕模式，不落盘正文缓存与阅读历史；无痕下长按段落保存书签前强制二次确认，避免误写入。 |

---

## 界面预览

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/images/preview-reader.png" alt="沉浸正文排版" width="100%" /><br />
      <sub><b>沉浸正文排版</b><br />纯素白留白，零干扰阅读</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/images/preview-web-reader.png" alt="网页纯净阅读" width="100%" /><br />
      <sub><b>自定义网页阅读</b><br />一键净读 · 无痕 · 分页/滚动</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/images/preview-tts.png" alt="免费听书播控" width="100%" /><br />
      <sub><b>免费听书朗读</b><br />句级高亮 · 语速 · 自动连读</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/images/preview-appearance.png" alt="黑白极简外观" width="100%" /><br />
      <sub><b>黑白极简外观</b><br />墨砚 / 极夜黑与排版定制</sub>
    </td>
  </tr>
</table>

---

## 下载与安装

- **系统要求**：Android 8.0 及以上（`minSdk 26` / `targetSdk 36`）
- **下载地址**：前往 [GitHub Releases](https://github.com/flankput/zhenshu-reader/releases/latest) 下载最新版 `yueye-*-release-debugsigned.apk` 直接安装即可。
- **保留数据升级**：后续同签名新版本支持直接覆盖安装，已有书架、阅读进度、书签划线与收藏网站均自动保留，无需卸载旧版。
- **完整性校验**：每个 Release 均附带对应 `*-SHA256.txt` 校验文件供核对。

---

## 快速上手与常见问题

<details>
<summary><b>1. 如何添加自己常看的阅读网站？</b></summary>

1. 打开底部 **「发现」** 页，点击添加网站，输入你常看的小说或文章站点网址并保存；
2. 在内置浏览器中点开任意章节正文页，点击底部栏 **「阅读」**（或无痕模式下的 **「无痕读」**），即可一键切换为纯净阅读模式；
3. 阅读页内点击屏幕中央可呼出控制栏，自由切换 **左右分页 / 连续跨章滚动**、开启 **听书**、查看 **目录** 或将作品 **入架追更**。
</details>

<details>
<summary><b>2. 为什么不内置任何书源？</b></summary>

枕书定位为**通用本地文档与网页阅读工具**，不内置任何书源、爬取规则或版权内容。你可以自由导入自己合法拥有的本地电子书，或在发现页自行收藏常用的公开阅读站点。
</details>

<details>
<summary><b>3. 如何让免费听书的人声更自然？</b></summary>

枕书直接调用 Android 系统 TTS 引擎进行完全免费的本地朗读。你可以在手机 **「系统设置 → 辅助功能 / 语言与输入法 → 文字转语音（TTS）输出」** 中切换更自然的系统语音包或第三方离线语音引擎（如 MultiTTS、讯飞/微软离线语音等），无需在 App 内付费。
</details>

<details>
<summary><b>4. 能否在电脑和手机间同步书库与阅读进度？</b></summary>

可以。枕书默认完全单机离线运行，零账号依赖；如果你有多端同步需求，可按需在电脑上运行仓库内自带的轻量 Go 服务端（[server/README.md](server/README.md)），在局域网内同步本地书籍与阅读进度。
</details>

---

## 开发者指南

仓库包含三个独立模块，当前活跃演进聚焦 **Android 原生端**：

| 模块 | 当前版本 | 维护状态 | 说明 |
| --- | --- | --- | --- |
| **Android**（`android/`，Kotlin / Jetpack Compose） | **2.4.1**（`versionCode 29`） | **活跃演进（主端）** | 原生离线与网页阅读器主工程，详见 [Android 工程说明](android/README.md) |
| **电脑书库服务端**（`server/`，Go / SQLite） | 1.1.0 | **按需使用（稳定保留）** | 扫描电脑本地目录，提供书籍下载与进度/偏好同步，见 [服务端说明](server/README.md) |
| **Web 原型**（`src/`，React / TypeScript） | 1.2.0 | **历史参考（源码冻结）** | 早期界面探索与基础图文阅读原型，不再同步新增 Android 2.x 网页阅读/听书特性 |

### 构建原生安卓 APK

环境要求：JDK 17、Android SDK Platform 36、Gradle 8.14.6。

```powershell
cd android
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

离线全量构建、单测与 Lint 示例（使用预缓存 `.gradle-home`）：

```powershell
gradle --offline --max-workers=2 '-Pkotlin.compiler.execution.strategy=in-process' :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
```

默认 `applicationId` 为 `com.yueye.reader`，默认构建输出位于 `android/app/build/outputs/apk/debug/app-debug.apk`。覆盖安装到已连接真机：

```powershell
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

### 运行 Web 原型（历史参考）

需要 Node.js 22+ 和 pnpm：

```bash
pnpm install --config.node-linker=hoisted
pnpm run dev
```

打开 `http://127.0.0.1:5173`（建议 390×844 或 430×932 手机视口）。校验命令：`pnpm test`、`pnpm run typecheck`、`pnpm run build`。

### 目录结构

| 路径 | 内容 |
| --- | --- |
| `android/` | Kotlin / Jetpack Compose 原生安卓工程（主端） |
| `android/tools/` | 活跃验证工具与受控实验服务（见 [工具脚本说明](android/tools/README.md)） |
| `server/` | Go / SQLite 电脑书库同步服务端（1.1.0，按需使用） |
| `src/` | React / TypeScript 浏览器原型（1.2.0，历史参考） |
| `docs/` | 近期版本设计、Code Review、验收报告与预览图；早期 0.2.0–2.2.2 记录归档于 `docs/archive/` |
| `samples/` | 可重复生成的长文、图文与异常测试样本（真实个人样本不入库） |
| `scripts/` | 测试样本生成与项目快照导出脚本（`export-gemini-bundle.ps1`） |
| `artifacts/` | 本地归档的 APK、校验摘要与脱敏验证证据（`.gitignore` 忽略，不提交 Git） |

### 核心文档索引

- [产品定位与能力全景](PRODUCT.md)
- [Android 工程与功能说明](android/README.md)
- [Android 工具与验证脚本说明](android/tools/README.md)
- [电脑书库服务端说明](server/README.md)
- [2.4.1 代码审查、重构与 Lint 治理报告](docs/APP-2.4.1-ANDROID-REVIEW.md)
- [2.4.1 构建与真机保数据回归验收报告](docs/APP-2.4.1-ANDROID-VERIFICATION.md)
- [2.4.0 网页阅读与听书设计记录](docs/APP-2.4.0-ANDROID-DESIGN.md) · [2.4.0 验收报告](docs/APP-2.4.0-ANDROID-VERIFICATION.md)
- [2.3.0 设计记录](docs/APP-2.3.0-ANDROID-DESIGN.md) · [2.3.0 验收报告](docs/APP-2.3.0-ANDROID-VERIFICATION.md)
- [测试样本生成说明](docs/SAMPLES.md)
- [第三方许可与测试资源来源](THIRD_PARTY_NOTICES.md)

### 验证边界

浏览器自动化与纯单测不能替代真实 Android 设备上的系统文件选择器（SAF）权限、WebView 站点交互、前台听书服务与保数据原位升级验证。每项真机能力须在真机上单独核验并留存证据，未验证项均如实标注。

---

## 开源协议与免责声明

- 本项目源码采用 [MIT License](LICENSE) 开源；所依赖的第三方组件与测试资源许可声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 本软件为通用本地文档与网页阅读工具，**不内置任何书源、版权书籍或爬取规则**。用户自行导入的本地文档或主动访问的外部网页内容，其合法性与版权责任由用户自行承担。

## 参与贡献

欢迎通过 [Issues](https://github.com/flankput/zhenshu-reader/issues) 反馈问题、提出建议或提交 Pull Request。提交代码前请确认：
- Android UI 颜色统一取自 `ThemeEngine.kt` 语义色板，图标统一使用 `AppIconsAndButtons.kt` 中的 `AppIconToken`；
- 本地测试全部通过（`./gradlew :app:testDebugUnitTest` 与 `node android/tools/reading_rules_test.cjs`）；
- 源码与文档保持 UTF-8 + LF 行尾（仓库根目录 `.gitattributes` 已自动约束）。
