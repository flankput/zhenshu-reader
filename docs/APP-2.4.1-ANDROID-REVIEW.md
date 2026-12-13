# 《枕书》Android 2.4.1 Code Review 与维护重构报告

- **版本**：Android `2.4.1`（`versionCode 29`，由 `2.4.0` / `versionCode 28` 演进）
- **定位**：纯维护优化版（**零新增业务功能、零功能退化**）
- **包名与签名**：`com.yueye.reader`，沿用原调试签名（SHA-256: `2f48cae83f803b78b2b610083de0e4b121358f9b7bfe620549a0288945bda7c5`）
- **基线约束**：保留 `server/`（Go 电脑书库 1.1.0）与 `src/`（Web 原型 1.2.0）源码不动；严格遵守 `ThemeEngine.kt` 语义色板与 `AppIconsAndButtons.kt` 统一图标体系。

---

## 一、仓库清理、历史归档与文档焕新

### 1.1 历史文档与旧原型归档（保留完整历史，清理主目录噪音）

| 归档目标目录 | 归档内容 | 数量/说明 |
| --- | --- | --- |
| `docs/archive/versions/` | `0.2.0`–`2.2.2` 全部历史设计/验收/发版文档及 `APK-ARCHIVE-2.1.0.md` | 38 份历史 Markdown 文档 |
| `docs/archive/prototype/` | `APP-1.2.0-DEMO.html`、`prototype-verification.json`、`screenshots/`（0.2.0 旧原型截图） | 旧 Web 原型演示与截图资产 |
| `docs/archive/legacy/` | `枕书-Android-2.3.0-新对话开工提示词.txt`、原根目录过时 `TESTING.md`（含 20+ 死链）、`trae-documents/`（原 `.trae/documents/` 下 5 份 0.2.0 早期“阅页 MVP”文档） | 7 份旧文档，归档后移除空目录 `.trae/` |
| `android/tools/archive/` | `web230_lab.py`、`web230_cases.py`、`web230_follow.py`、`web230_paging.py`、`web230_ranges.py`、`find_browser_smoke.py` | 6 个已被 `web240_lab.mjs` 替代的旧脚本，同步移除 `__pycache__/` |

### 1.2 临时/坏文件清理与保护红线

- **已清理过期临时产物（55 项）**：根目录 19 个历史 `*.log`、`.reader-selfcheck/`、`.reader-selfcheck-data/`、`android/` 下 31 个旧 `*.log`（含 5 个 JVM 崩溃日志 `hs_err_pid*.log`）、`android/jstack-build.txt`、`android/android/` 空嵌套目录、`android/build-inspect/`。
- **明确保留的受保护文件**：
  - `samples/generated/illustrated/empty.txt`（单元测试使用的空文本样本，严禁误删）；
  - `artifacts/` 下全部历史版本 APK、校验文件与验收证据目录（0 删除）。

### 1.3 核心文档焕新与打包脚本优化

- 重写 [PRODUCT.md](../PRODUCT.md)：移除 0.2.0 时期“暂名阅页 / 绿色 #356859 / 首版不支持同步”等过时内容，对齐 2.4.x 真实产品全景（本地多格式阅读、网页通用阅读与连续跨章滚动、听书 TTS、黑白极简外观系统、电脑书库同步）。
- 刷新 [README.md](../README.md)、[android/README.md](../android/README.md)、[AGENTS.md](../AGENTS.md)，新增 [android/tools/README.md](../android/tools/README.md)：区分 Git 仓库内路径与本地 `artifacts/` 归档路径，明确标注 `server/`（1.1.0 按需使用）与 `src/`（1.2.0 历史参考、源码冻结）维护状态，实现核心文档 0 死链。
- 优化 [scripts/export-gemini-bundle.ps1](../scripts/export-gemini-bundle.ps1)：默认排除 `docs/archive/` 与 `android/tools/archive/`，并纳入 `docs/APP-*-ANDROID-REVIEW.md`，使导出的 `zhenshu-gemini-bundle.zip` 仅包含活跃源码与近期版本文档。

---

## 二、2.4.0 深度 Code Review 发现与修复

逐文件审阅了 `WebReader.kt`、`WebReaderModels.kt`、`WebReaderSheets.kt`、`WebTtsPolicy.kt`、`ReaderTtsManager.kt`、`ReaderTtsService.kt`、`TtsMiniPlayerBar.kt`、`BrowserReading.kt` 与 `AppIconsAndButtons.kt`，共定位并修复 **9 项真实缺陷与隐患**：

| # | 位置 | 风险类型 | 问题根因与修复方案 |
| --- | --- | --- | --- |
| 1 | `WebReaderTtsBridge.kt` (`loadPreviousChapter`) | 状态不一致 | 网页听书切回上一章/上一句时，虽返回上一章数据给 TTS，但未同步回写 `streamChapters`（滚动窗口前插或分页替换）及普通模式持久化，导致高亮与 UI 脱节。修复为同步更新 `streamChapters` 并在非无痕模式下持久化。 |
| 2 | `WebReader.kt` (`persist`) | 会话竞态写回 | `saved == true` 分支持锁写入磁盘前缺少 `epoch == Sites.session() && sameSession(chapterToSave.url)` 复核，切号或清 Cookie 瞬间可能发生旧会话脏写。修复为在锁内强制校验会话一致。 |
| 3 | `WebReader.kt` / `WebReaderTtsBridge.kt` | 协程泄漏 / 闭包陈旧 | 退出或销毁时 `preload`（`Deferred`）与 `statusJob` 未彻底取消；`preload` 消费后未置空；`rememberWebTtsChapterProvider` 闭包存在陈旧引用风险。修复为在 `DisposableEffect(Unit)` 与 `finish()` 取消并清理，使用 `rememberUpdatedState` 持有最新回调。 |
| 4 | `WebReaderStream.kt` | 3 章窗口回收越界/跳动 | 3 章滑动窗口回收头部章节（`streamPendingEvictionDelta > 0`）期间，`snapshotFlow` 仍可能触发位置回写或 80% 预取。修复为回收补偿期间跳过回写与预取，并以 `LaunchedEffect(streamPendingEvictionDelta, streamItems.size)` 精确驱动索引校正，异常时始终基于最新窗口尾部判定。 |
| 5 | `ReaderTtsManager.kt` / `WebReader.kt` | 协程取消吞没 & 提示残留 | `requestWebChapter` 捕获广义异常可能吞掉 `CancellationException`；`stopWebSession()` 未清空旧 `statusMessage`；`WebReader.kt` 仅在 `ttsState.active` 时消费提示导致末章/定时停止提示丢失。修复为显式重抛 `CancellationException`、停播清空状态并在非活跃态也可消费终止提示。 |
| 6 | `ReaderTtsService.kt` / `WebReader.kt` | 通知描述不准确 & 无痕内存清理 | 通知渠道描述仍仅提离线听书，更新为“离线与网页听书后台朗读控制通知”；无痕模式离开时在 `DisposableEffect` 显式清空 `streamChapters`，杜绝内存态正文滞留。 |
| 7 | `WebReaderSheets.kt` / `TtsMiniPlayerBar.kt` / `ReaderBlockAndSheets.kt` / `LibraryBookDialogs.kt` | 重复代码 | 6 处重复的 `DialogWindowProvider` 底部弹窗系统栏同步逻辑抽取为共享组件 `SyncSheetSystemBars(isDark)`，消除样板代码与暗色状态栏行为分叉。 |
| 8 | `WebReader.kt` (`switchReadingMode`) | 模式切换定位 | 翻页/滚动模式切换抽离为统一函数 `switchReadingMode()`，并在切入连续滚动模式时显式下发 `streamJumpRequest = activeKey to pos.blockIndex`，保证段落衔接平滑。 |
| 9 | `WebReader.kt` (`loadDynamicPage`) | 返回键取消不彻底 | 抽离重复的动态翻页按钮加载逻辑 `loadDynamicPage()`，并将协程句柄绑定至 `turning`，确保用户按返回键可立即中止加载。 |

### 主题与图标红线审计结果

- **图标红线**：全 `android/app/src/main/kotlin/` 扫描确认，除 `AppIconsAndButtons.kt` 统一封装层外，业务 UI 代码中裸写 `Icons.*` 的数量为 **0**。
- **主题红线**：`ui/` 目录无任何散落硬编码业务色值（`Color(0x...)` 仅存在于 `ThemeEngine.kt` 语义色板、`AppearanceStudio.kt` 预设预览、纸纹叠加层及黑白默认封面色调）。

---

## 三、三大巨型 UI 文件同包拆分

严格保持 `package com.yueye.reader.ui` 及全部对外/测试可见函数与类签名不变，现有 **41 套件 / 291 项单元测试**无需修改导入即全程绿灯护航。

| 原始巨型文件 | 拆分前行数 | 拆分后文件清单与职责 | 拆分后行数 | 主入口瘦身幅度 |
| --- | ---: | --- | ---: | ---: |
| `WebReader.kt` | **2,070** | `WebReader.kt`（状态编排与会话/持久化主入口）<br>`WebReaderStream.kt`（连续跨章滚动流引擎与 3 章窗口回收）<br>`WebReaderPaged.kt`（沉浸分页、热区手势与双页/页脚渲染）<br>`WebReaderTtsBridge.kt`（网页听书章节桥接与自动跟随） | 1,365<br>408<br>487<br>263 | **-34.1%** |
| `ReaderScreen.kt` | **4,391** | `ReaderScreen.kt`（本地阅读器主状态机与排版核心）<br>`ReaderScreenHelpers.kt`（章节导航、进度/搜索/听书辅助逻辑）<br>`ReaderChromeOverlay.kt`（顶底沉浸栏、手势控制与浮层）<br>`ReaderBlockAndSheets.kt`（段落渲染、设置/标注/搜索弹窗） | 2,459<br>522<br>709<br>1,018 | **-44.0%** |
| `LibraryScreen.kt` | **4,651** | `LibraryScreen.kt`（书库导航骨架、状态协调与筛选）<br>`LibraryShelfViews.kt`（书架网格/列表、系列卡片与阅读统计视图）<br>`LibraryImportAndSettings.kt`（导入向导、进度弹窗与全局设置页）<br>`LibraryBookDialogs.kt`（书籍更多操作、系列合并与管理弹窗） | 1,368<br>1,529<br>862<br>1,424 | **-70.6%** |

> 注：以上均已同步配合 `WebReaderModels.kt`（344 行）与 `WebReaderSheets.kt`（997 行）形成清晰分层，单文件职责边界明确。

---

## 四、Lint 告警系统治理与行尾规范化

### 4.1 Lint 警告压降对比

| 变体 | 2.4.0 基线 | 2.4.1 治理后 | 压降幅度 | Errors |
| --- | --- | --- | ---: | ---: |
| `:app:lintDebug` | 73 warnings, 8 hints | **16 warnings, 0 hints** | **-78.1%**（Hints -100%） | **0** |
| `:app:lintRelease` | 72 warnings, 8 hints | **15 warnings, 0 hints** | **-79.2%**（Hints -100%） | **0** |

### 4.2 已消除的真实告警分类

- **`UseKtx`（54 处，横跨 15 个文件）**：全面迁移至 AndroidX KTX 扩展（`prefs.edit { ... }`、`Uri.toUri()` 等），覆盖 `ReaderSettings.kt`、`TtsBookmarkStore.kt`、`SyncSessionStore.kt`、`Sites.kt`、`FindWorkspace.kt`、`Online.kt`、`MainActivity.kt`、`YueyeApp.kt`、`ChapterOrderEditorDialog.kt`、`WebSiteBrowserScreen.kt`、`BookStore.kt`、`DocxImporter.kt`、`EpubImporter.kt`、`PdfImporter.kt`、`LibraryScreen.kt`。
- **`AutoboxingStateCreation`（8 处）**：`ReaderSettings.kt` 中基本类型状态改用 `mutableIntStateOf` / `mutableFloatStateOf`，消除多余装箱分配。
- **`ConfigurationScreenWidthHeight`（1 处）**：`ReaderScreen.kt` 改用 `LocalWindowInfo.current.containerSize` 计算视口宽高，替代弃用 `LocalConfiguration.screenWidthDp/screenHeightDp`。
- **`ObsoleteSdkInt`（1 处）**：因 `minSdk = 26`，将 `res/mipmap-anydpi-v26/` 迁移为 `res/mipmap-anydpi/`。
- **`ImplicitSamInstance`（1 处）**：`ReaderTtsManager.kt` 中音频焦点监听器固定为显式 `AudioManager.OnAudioFocusChangeListener` 实例，避免隐式 SAM 包装导致 `abandonAudioFocus` 匹配失效隐患。
- **数据提取规则补齐**：新增 `android/app/src/main/res/xml/data_extraction_rules.xml` 并在 `AndroidManifest.xml` 显式配置 `android:dataExtractionRules`，明确云备份与设备迁移策略。

### 4.3 剩余告警留存说明（16 Debug / 15 Release）

| Lint ID | 数量 | 来源与留存原因 |
| --- | ---: | --- |
| `TrustAllX509TrustManager` | 3 | 来自第三方依赖 `pdfbox-android` 传递引入的 `org.bouncycastle:bcpkix-jdk15to18:1.72` 内部字节码，非本工程业务代码，且应用未调用其 TLS TrustManager。 |
| `UsableSpace` | 5 | `online/` 层 5 处 `File.usableSpace` 用于纯 JVM 单元测试可执行的存储空间检查，无法直接依赖 Android `StorageManager` Context，已在逻辑中保留 16MB 安全余量。 |
| `IconLauncherShape` | 5 | `mipmap-mdpi`～`xxxhdpi/ic_launcher.png` 为旧系统兜底方形图标；本应用 `minSdk = 26`，实际桌面图标已由 `mipmap-anydpi/` 自适应图标承载。 |
| `InsecureBaseConfiguration` | 1 | `network_security_config.xml` 允许明文 HTTP，因用户需连接局域网电脑书库（`http://192.168.x.x`）及部分 HTTP 小说站/本地测试服务，属于核心产品场景刚需。 |
| `DataExtractionRules` | 1 | 提示 `minSdk = 26` 时可额外声明 `android:fullBackupContent` 覆盖 API 26–30；应用已显式设置 `android:allowBackup="false"` 禁止旧版备份，无隐私泄露风险。 |
| `AndroidGradlePluginVersion` | 1（仅 Debug） | 离线构建环境固定使用本地预置 Gradle `8.14.6`（Lint 提示可用 `8.14.8`），不涉及功能或安全问题。 |

### 4.4 行尾统一与 `.gitattributes`

- 批量将全仓 **25 个 CRLF 行尾的 `.kt` 文件**统一转换为 **UTF-8 + LF**，转换后全仓 `.kt` 剩余 CRLF 文件数为 **0**。
- 在仓库根目录新增 [.gitattributes](../.gitattributes)，强制规范 `*.kt`、`*.kts`、`*.xml`、`*.md`、`*.js`、`*.mjs`、`*.cjs`、`*.py`、`*.ts`、`*.tsx`、`*.go` 等源码与文档使用 LF，`*.bat`、`*.ps1` 保持 CRLF，杜绝跨平台 diff 污染。
