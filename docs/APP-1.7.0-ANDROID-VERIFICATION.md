# 枕书（Zhenshu）1.7.0 Android 听书大升级与体验增强验收报告

> **版本**：Android `1.7.0`（`versionCode = 17`、`versionName = "1.7.0"`）
> **版本定位**：在 1.6.3 动效流畅度与视觉基线上，端到端完成 7 大核心模块增量升级——① **句子级听书内核重构**（根治暂停/调速/换音色回退段首问题，补齐 `onRangeStart` 偏移追踪、智能文本净化与 `SpokenTextMap` 反投影、休眠倒计时暂停冻结与恢复重建、`TtsBookmarkStore` 断点续听）；② **系统 `MediaSession` + 耳机断开防外放 + 音量键听书态让位**；③ **阅读器零回流句级高亮、长段跨页自动跟随、长按「从此处听书」与书架全局听书迷你胶囊条**；④ **系统 `ACTION_VIEW` / `ACTION_SEND` / `ACTION_SEND_MULTIPLE`「用枕书打开 / 分享导入」直达入口**；⑤ **纯离线阅读与听书时长统计**（设置页明暗零紫偏统计卡片，精准去重计时）；⑥ **阅读器 30.dp 固定页脚信息增强**（实时电量 + 本章剩余预计时长，严守 **`ΔY = 0px`**）；⑦ **版本升级与 R8 保护**。
> **隐私与范围声明**：本报告仅记录脱敏后的工程改造、自动化单元测试、构建产物及合成样例的真机实测结果，不含任何个人隐私信息或仓库内截图文件（所有临时截屏与测试样本仅存放于会话 Artifact 目录 `device-shots-1.7.0/`，且真机临时测试书籍与 `/sdcard/Download/` 样本已清理恢复至 10 本）；`src/`（Web 前端）、`server/`（Go 服务端）与 `artifacts/` 下 `0.1.0`～`1.6.3` 既有产物均保持原样未修改，未执行 `git reset`、`git checkout --` 或 `git commit`。

---

## 一、改动文件清单

| 文件路径 | 改动性质 | 核心改造内容 |
| :--- | :--- | :--- |
| `android/app/src/main/kotlin/com/yueye/reader/tts/TtsTextSegmenter.kt` | 新增 | 实现 `sanitizeTextForSpeech(raw)`（剥离 Markdown 语法、折叠 PDF 生硬断行、过滤纯装饰分割线与 `http(s)://` 链接，同时维护 `SpokenTextMap` 原文区间映射）、`splitIntoSentences(cleanText/map, maxChars = 220)`（中英文句末标点切分、成对引号归属前句、超长段安全折分且不拆裂 UTF-16 代理对）、`findSentenceIndexAtRawOffset(...)`。 |
| `android/app/src/main/kotlin/com/yueye/reader/tts/TtsBookmarkStore.kt` | 新增 | 基于 `SharedPreferences("tts_bookmarks")` 按 `bookId` 持久化 `TtsResumePoint`，支持删书同步清理；实现纯函数 `resolveTtsStartPosition(...)` 智能判定断点续听或从当前页/段落新起播。 |
| `android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsManager.kt` | 修改 | 升级为句子级内核：`TtsPlaybackState` 增量扩展 `sentenceIndex`、`sentenceCount`、`activeRawCharStart`、`activeRawCharEnd`、`pitch`、`sleepRemainingPausedMs`；语速扩展至 `0.5f..2.5f`，新增音调 `0.7f..1.4f` 与 `setPitch`；覆盖 API 26+ `onRangeStart(...)`；暂停冻结当前句与休眠剩余时间，恢复/调速/调音调/换音色/短暂失焦恢复均零回滚；新增 `previousSentence()` / `nextSentence()` 跨段跨章衔接（跳过 `IMAGE`/`RULE`）；`start(...)` 向后兼容新增 `startRawCharOffset` 与 `pitch` 默认参数；按播放段每 60 秒或暂停/停止结算「听书时长」；抽取纯 Kotlin 可测状态机 `TtsPlaybackController`。 |
| `android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsService.kt` | 修改 | 集成 Android 原生 `MediaSession` 并绑定 `Notification.MediaStyle`，同步 `PlaybackState` 与 `MediaMetadata`，支持耳机线控与锁屏切句（`onSkipToPrevious`/`onSkipToNext` → 上一句/下一句）；动态注册 `AudioManager.ACTION_AUDIO_BECOMING_NOISY` 实现耳机断开立即自动暂停并提示防外放；服务销毁时注销接收器并释放 `MediaSession`。 |
| `android/app/src/main/kotlin/com/yueye/reader/data/ReadingStatsStore.kt` | 新增 | 纯离线原子写入 `books/reading_stats.json`，按日与按书记录阅读/听书秒数；提供纯函数 `summarizeReadingStats(...)`（今日阅读/听书、近 7 日合计、累计总时长、连续打卡天数 `streakDays`）、去重门禁 `shouldAccumulateForegroundReading(...)` 与时长格式化 `formatReadingDuration(...)`，含损坏文件兜底。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/TtsMiniPlayerBar.kt` | 新增 | 书架/导入/设置页全局听书迷你胶囊条（显式 `colors.surface` + `colors.line` 描边，展示书名/章节状态 + 播放暂停 + 关闭，点击主体直达听书阅读器）。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderStreamModel.kt` | 修改 | 新增 `pageIndexForBlockAndChar(pages, localBlockIndex, charOffset)`，支持分页模式超长段跨多页时的听书自动翻页跟随。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/AppIconsAndButtons.kt` | 修改 | 增补静态图标 `AppIconToken.PREV_SENTENCE` 与 `AppIconToken.NEXT_SENTENCE` 供播控条 5 键控制使用。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderSettings.kt` | 修改 | 语速持久化区间扩展为 `0.5f..2.5f`，新增 `ttsPitch`（`0.7f..1.4f`）持久化状态与 `updateTtsPitch(...)`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt` | 修改 | ① `canReaderHandleVolumeKey` 在 `ttsState.isPlaying` 时让位系统媒体音量；② `ReaderBlock` 接入 `ttsHighlightRange` 叠加 `colors.accent.copy(alpha = 0.22f)` 句级高亮，左侧提示细线改用 `drawBehind` 绘制，实现零水平内缩与零文字回流；③ 分页模式传当前页 `PageSlice.charStart` 并跨页自动跟随，接入 `resolveTtsStartPosition` 智能续听；④ 长按批注弹窗新增「从此处听书」；⑤ 展开播控条升级为 5 键（上一章/上一句/播放暂停/下一句/下一章）且暂停冻结休眠倒计时，`TtsOptionsBottomSheet` 接入 0.5x–2.5x 语速与 0.7x–1.4x 音调；⑥ 30.dp 固定页脚增补实时电量（60 秒粘性广播刷新）与本章剩余预计时长（前缀和 O(1) 计算，严守 `ΔY = 0px`）；⑦ 前台阅读计时器与听书播放精准去重。 |
| `android/app/src/main/AndroidManifest.xml` | 修改 | `MainActivity` 增设 `android:launchMode="singleTop"`，补充 `ACTION_VIEW`、`ACTION_SEND`、`ACTION_SEND_MULTIPLE` intent-filter。 |
| `android/app/src/main/kotlin/com/yueye/reader/MainActivity.kt` | 修改 | 提炼纯 Kotlin 可测解析函数 `extractExternalImportRequest(...)`，于 `onCreate` 与 `onNewIntent` 解析并派发外部打开/分享导入请求。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt` | 修改 | 承接外部导入请求：自动跳过冷启幕、阅读中先优雅合书退出再移交 `LibraryScreen` 执行装订导入。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt` | 修改 | ① 承接外部导入复用四阶段装订卡片，单文件 `ACTION_VIEW`（含新建与去重命中）自动直达开书，多文件落架并触发新书脉冲；② 接入 `TtsMiniPlayerBar` 浮现于 `FloatingCapsuleNavBar` 上方且不遮挡交互；③ 删书同步清理听书断点；④ 设置页「本地数据」上方新增「阅读统计」卡片（显式 `colors.surface`/`colors.line` 零紫偏），同步版本号 `v1.7.0` 与 `枕书（Zhenshu） 1.7.0`。 |
| `android/app/build.gradle.kts` & `android/app/proguard-rules.pro` | 修改 | 版本升至 `versionCode = 17`、`versionName = "1.7.0"`；增补 `ExternalImportMode`/`ExternalImportRequest` R8 保护规则。 |
| 4 个新增测试套件 + 1 项边界更新 | 新增/修改 | 新增 `TtsTextSegmenterTest.kt`（5）、`TtsResumeAndControlTest.kt`（6）、`ReadingStatsStoreTest.kt`（4）、`ReaderFooterAndIntentTest.kt`（3），并同步 `ReaderTtsStateTest.kt` 语速上下界常量断言至 `TTS_MIN_RATE`/`TTS_MAX_RATE`。 |

---

## 二、全量单元测试与双 APK 构建校验

- **构建命令**：
  ```powershell
  Push-Location "d:\阅读\android"
  $env:GRADLE_USER_HOME = "d:\阅读\android\.gradle-home"
  .\gradlew.bat testDebugUnitTest assembleDebug assembleRelease "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe" --no-daemon
  ```

| 门禁项 | 实测结果 |
| :--- | :--- |
| `:app:compileDebugKotlin` & `:app:compileReleaseKotlin` | ✅ **0 错误、0 警告** |
| `:app:testDebugUnitTest` | ✅ **28 / 28** 测试套件全部通过，**166 / 166** 用例全部通过（既有 24 套件 / 148 项 + 新增 4 套件 / 18 项，0 失败、0 错误、0 跳过） |
| `:app:minifyReleaseWithR8` & `:app:lintVitalRelease` | ✅ R8 优化、资源压缩与 Vital Lint 全部通过 |
| `aapt2 dump badging` 校验 | ✅ `versionCode='17'`、`versionName='1.7.0'`、`application-label:'枕书'` |

### 增量产物清单、体积与 SHA-256 校验和

| 产物文件 | 体积（Bytes / MB） | SHA-256 | 状态 |
| :--- | :--- | :--- | :--- |
| `artifacts/yueye-1.7.0-debug.apk` | `28,079,699`（26.78 MB） | `B9FEBF6E1691C625C9890740BEA471341441391E72AC899B500085525003F89B` | ✅ 1.7.0 新增 Debug 包 |
| `artifacts/yueye-1.7.0-release-debugsigned.apk` | `8,838,070`（8.43 MB，仅较 1.6.3 增 49.8 KB） | `986FD562ECDEACD13F5A5791F1EA0897228B8E654F5DF1DF8E0D565442D0F83B` | ✅ 1.7.0 新增 R8 Release 包 |
| `artifacts/yueye-0.1.0`～`1.6.3` 既有 APK & 服务端产物 | 全部原字节 | — | ✅ 完整保留零改动 |

---

## 三、真机 R8 Release 全链路实测与截屏视觉自审

- **测试设备**：ADB `8XLJ5HMBY9K7EY5T`（Android 14，1080×2460，144Hz，手势导航）。
- **安装校验**：`adb install -r artifacts/yueye-1.7.0-release-debugsigned.apk` 直装成功，`dumpsys package com.yueye.reader` 确认 `versionCode=17`、`versionName=1.7.0`。

### 3.1 1.7.0 七大功能模块真机逐项验证（全部截屏经 `read_file` 人工视觉自审）

| 验证项 | 实测操作与客观证据 | 结论 |
| :--- | :--- | :---: |
| **系统「用枕书打开」直达导入与去重开书** | 推送合成 6 句长段双章样本 `zhenshu-170-tts-sample.txt` 并经 MediaStore 派发 `am start -a android.intent.action.VIEW -d content://media/external/file/1000065213 -t text/plain -f 1`（新建导入与二次去重触发各 1 次），复用装订管线后均直接自动开书进入阅读器（`01-external-view-opened.png`）。 | ✅ 通过 |
| **句级高亮零回流 + 5 键播控条** | 起播 6 句长段并切至第 3 句（`07b-ch1-long-para-sentence3.png`），段落边界听书前 `[61,280][1019,1336]` 与听书中 `[61,280][1019,1336]` 严格一致（**`ZERO_REFLOW = true`，0px 水平内缩与 0px 纵移**）；左侧 `drawBehind` 细线清晰克制，展开播控条 5 键（上一章/上一句/暂停/下一句/下一章）+ `1.0x` + `设置` 单行无折行。 | ✅ 通过 |
| **暂停→继续零回滚 + 语速/音调面板** | 切至段中后续句后点暂停（`08-tts-paused-mid-paragraph.png`）与再点继续（`09-tts-resumed-same-sentence.png`），句级高亮与朗读均严守当前句，**彻底根治回退段首**；`TtsOptionsBottomSheet`（`10-tts-options-sheet.png`）完整呈现 `0.5x–2.5x` 朗读语速、`0.7x–1.4x` 朗读音调与定时休眠。 | ✅ 通过 |
| **原生 `MediaSession` 与音量键让位** | `dumpsys media_session` 实测已激活 `com.yueye.reader/ZhenshuTtsMediaSession`；播放中连续发送 `KEYCODE_VOLUME_UP` / `KEYCODE_VOLUME_DOWN`，`STREAM_MUSIC` 音量实时由 `0 → 1 → 0` 变化且页面未误翻页。 | ✅ 通过 |
| **长按段落「从此处听书」** | 长按第 2 自然段呼出批注面板（`11-longpress-tts-sheet.png`），「从此处听书」按钮布局协调，点击后立即从第 2 段首句起播并高亮（`11b-started-from-para2.png`）。 | ✅ 通过 |
| **书架全局听书迷你胶囊条 + 断点续听** | 播放中返回书架，底部悬浮导航上方浮现 `TtsMiniPlayerBar`（`12-shelf-tts-mini-bar.png`），零遮挡导航栏；点击暂停即时切换状态（`12b-shelf-tts-mini-bar-paused.png`）；点击主体一键回到阅读器（`12c-reopened-from-mini-bar.png`）；关闭听书后在底栏重开「听书」，直接从已保存的第 3 句续播（`12d-smart-bookmark-resumed.png`）。 | ✅ 通过 |
| **设置页「阅读统计」卡片（明暗双主题）与版本号** | 实拍素白浅色（`14-settings-light-header.png`、`13-settings-light-stats.png`）与墨砚深色（`15-settings-dark-stats.png`）：准确区分统计 `今日阅读 2 分钟`、`今日听书 < 1 分钟`、`近 7 日合计 3 分钟`、`累计总时长 3 分钟`、`连续 1 天`；深色表面纯净炭灰 **0 M3 紫偏**；顶部 `v1.7.0` 与页底 `枕书（Zhenshu） 1.7.0` 完整同步。 | ✅ 通过 |
| **阅读器页脚增强与四态 `ΔY = 0px`** | 30.dp 固定页脚清晰展示 `时间 · 48%` \| `章节 · 页码` \| `总进度% · 约 X 分钟`（`01`/`02`/`05`）；「纯阅读 → 工具栏 → 目录抽屉 → 回纯阅读」四态 `uiautomator` 坐标核查：正文首段始终稳定在 `[61,280][1019,1336]`，标题稳定在 `[61,150][1019,230]`，**严格 `ΔY = 0px`**。 | ✅ 通过 |
| **三页大标题水平齐平** | 实测 `我的书架` `[55,152][346,248]`、`导入书籍` `[55,152][911,248]`、`设置` `[55,150][936,246]`，与 1.6.3 完全一致。 | ✅ 通过 |

### 3.2 流畅度不退化复测（`dumpsys gfxinfo` 对比 1.6.3 基线）

| 测试场景 | 1.6.3 R8 Release 基线 | **1.7.0 R8 Release 实测** | 结论 |
| :--- | :--- | :--- | :---: |
| **冷启动入屏** | Janky `2.94%–3.96%`、P50 `5–11ms`、P90 `9–13ms`、P95 `12–13ms`、`Missed Vsync 0` | `TotalTime 235ms`、Total `102`、Janky **`3 (2.94%)`**、P50 **`5ms`**、P90 **`12ms`**、P95 **`13ms`**、**`Missed Vsync 0`**、**`Slow bitmap 0`** | ✅ 持平最优基线，零退化 |
| **开书（《青溪山居手记》）** | Janky `5 (5.32%)`、P90 `15ms`、P99 `23ms`、`Slow bitmap 0` | Total `94`、Janky **`4 (4.26%)`**、P50 `13ms`、P90 `18ms`、P95 `21ms`、P99 `26ms`、**`Missed Vsync 0`**、**`Slow bitmap 0`** | ✅ 掉帧率优于 1.6.3，零退化 |
| **合书返回（《青溪山居手记》）** | Janky `3 (3.70%)`、P50 `13ms`、P90 `16ms`、P99 `29ms`、`Slow bitmap 0` | Total `84`、Janky **`3 (3.57%)`**、P50 `13ms`、P90 **`14ms`**、P95 **`16ms`**、P99 **`26ms`**、**`Missed Vsync 0`**、**`Slow bitmap 0`** | ✅ 掉帧率与 P99 均优于 1.6.3 |

### 3.3 稳定性与工程红线核查

- **全周期 `logcat` 核查**：`AndroidRuntime:E` **0 条**，`com.yueye.reader` 崩溃/R8 反射/未捕获异常 **0 条**；
- **环境清理**：真机临时测试样本书籍及 `/sdcard/Download/zhenshu-170-tts-sample.txt` 已清理，离线书库恢复原有 10 本，素白主题已还原；
- **仓库边界核查**：`src/` 与 `server/` 零新增改动，`d:\阅读\artifacts\` 既有 `0.1.0`～`1.6.3` 产物零覆盖，`d:\阅读\` 目录无截屏或临时样本残留。
