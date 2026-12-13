# 枕书（Zhenshu）1.7.1 Android 听书跟随解耦、逐字精准续播与直进开书验收报告

> **版本**：Android `1.7.1`（`versionCode = 18`、`versionName = "1.7.1"`）
> **版本定位**：在 1.7.0 句子级听书基线上，端到端完成 7 大模块增量升级——① **智能解锁跟随 + 双向浮标 + 连续滚动避让**（彻底根治「听书时手动翻离却被读完一句拽回原章/页」，引入「回到朗读处 / 从本页开听」克制胶囊、消除分页同页换句抖动、连续滚动跨章复用全书 `BookStreamIndex` 平滑居中偏上避让底部播控条，且暂停换章点底栏「听书」直接从当前浏览页起播）；② **逐字/词首精准暂停续播 + 无 `onRangeStart` 自校准兜底 + 调速/音调/音色字级无缝续播**（同句多次暂停累加零漂移，跨重启精确落字）；③ **句内已读/未读双层轻高亮**（`0.12f` 已读浅底 + `0.26f` 未读清晰底，零回流）；④ **播控条句序微标与更紧凑收起态**（展开态 `第 X/Y 句`、收起态含播放态/章节名/`X/Y`）；⑤ **单书累计阅读与听书时长展示**（兼容 1.7.0 旧 `reading_stats.json`，明暗双主题零紫偏）；⑥ **点击书籍零延迟直进**（默认 `animateOpen = false` 1 帧直入正文，完整保留返回书架合书动画）；⑦ **版本升级与 R8 保护检查**。
> **隐私与范围声明**：本报告仅记录脱敏后的工程改造、自动化单元测试、双包构建校验及合成样例真机实测结果，不含个人隐私数据或仓库内截图文件（所有临时截屏与脚本仅存放于会话 Artifact 目录 `device-shots-1.7.1/`）；`src/`（Web 前端）、`server/`（Go 服务端）与 `artifacts/` 下 `0.1.0`～`1.7.0` 既有产物均原样保留零改动，未执行 `git reset`、`git checkout --` 或 `git commit`。

---

## 一、改动文件清单

| 文件路径 | 改动性质 | 核心改造内容 |
| :--- | :--- | :--- |
| `android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsFollowPolicy.kt` | 新增 | 纯 Kotlin 听书跟随状态判定与几何计算：`isScrollItemInSafeTtsZone`（含超长单段句序比例安全区判定）、`computeTtsScrollCenterOffsetPx`（普通段顶部锚点 ~28% 负偏移避开播控条、超长段按句序比例平滑下移不回拉段首）、`resolvePaginatedFollowTargetPage`（同页返回 `null` 零跳动）、`isUserViewingTtsPosition`（连续滚动按目标项视口可见为准，兼容跨章接缝）、`resolveFollowAfterUserNavigation`、`shouldRestartTtsAtCurrentView`、`shouldShowTtsFollowDetachedBar`、`formatTtsSentenceProgress`。 |
| `android/app/src/main/kotlin/com/yueye/reader/tts/TtsTextSegmenter.kt` | 修改 | 新增 `alignSafeSpokenOffset`（避开 UTF-16 代理对、英文单词词首对齐、跳过前导空白）、`hasSpeakableContent` 与 `findSpokenOffsetInSentenceForRawOffset(map, sentence, rawCharOffset)`。 |
| `android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsManager.kt` & `ReaderTtsService.kt` | 修改 | `TtsPlaybackState` 增量新增 `spokenRawCharCursor`；新增自校准速率 `updateCalibratedCharsPerSec`（EMA 平滑，初值 `4.2f` 字/秒 @ 1.0x）、无 `onRangeStart` 兜底推算 `estimateSpokenOffsetFallback` 与 `sliceSentenceForUtterance`；`TtsPlaybackController` 与 `ReaderTtsManager` 统一维护句内字偏移与累加基址实现同句多次暂停零漂移，`start()` 立即取消旧朗读任务与 `activeUtteranceId` 杜绝切页起播竞态跳段，`setSpeechRate`/`setPitch`/`setVoice` 增加同值防重入早退，`AUDIOFOCUS_LOSS_TRANSIENT` 提前落盘精确字断点；`ReaderTtsService` 对 `state` 按媒体会话/通知字段 `distinctUntilChanged`，避免逐字 `onRangeStart` 高频刷屏 `NotificationManager.notify()`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt` | 修改 | ① 以 `derivedStateOf` 声明 `ttsActiveForBook` 杜绝 `pointerInput`/`DisposableEffect`/`settledPage` 协程闭包陈旧捕获，全面覆盖点击翻页区、滑动 `HorizontalPager`、拖动 `LazyColumn`、音量键滚动、目录抽屉、底部章节条、书内搜索与插图跳转，翻离朗读区立即解锁不拽回、手动滑回或目录回跳静默重衔接；② 在 `ReaderTtsFloatingBar` 上方浮现「回到朗读处 / 从本页开听」双向快捷胶囊（显式 `colors.surface` + `colors.line`，严守正文 `ΔY = 0px`）；③ 分页同页换句零 `pagerJumpNonce++`，连续滚动跨章及超长单段复用 `BookStreamIndex` 平滑避让播控条；④ 暂停换章点底栏「听书」按 `shouldRestartTtsAtCurrentView` 直起当前浏览页；⑤ 扩展 `applyTtsSentenceHighlight` 支持 `ttsRemainingRange` 双层非重叠背景（`0.12f` 已读 + `0.26f` 未读），并兼容光标落在 `**粗体**`/`[链接](url)` 等行内 Markdown 中间时的半开标记剥离；⑥ 展开态播控条展示 `第 X/Y 句`，收起态更紧凑；⑦ `TtsOptionsBottomSheet` 语速/音调滑块改为拖动预览 + `onValueChangeFinished` 统一提交。 |
| `android/app/src/main/kotlin/com/yueye/reader/data/ReadingStatsStore.kt` | 修改 | 向后兼容增量持久化 `byBookListeningSeconds`（兼容读取 1.7.0 旧 `reading_stats.json`），新增 `BookReadingDuration`、`bookDurationOf`、`formatBookDurationSummary` 与 `ReadingStatsRepository.bookDuration(bookId)`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt` | 修改 | 书架长按书籍弹出的操作/详情 `ModalBottomSheet` 元信息下方新增单书累计阅读与听书时长条（显式 `colors.surface` + `colors.line` 杜绝深色 M3 紫偏）；`LibraryScreen` 订阅 `ReaderTtsManager.state` 按迷你条字段 `distinctUntilChanged` 避免阅读期后台书架逐字无效重组；设置页顶部与页底版本号同步更新为 `v1.7.1` 与 `枕书（Zhenshu） 1.7.1`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/BookTransitionHost.kt` | 修改 | 增加 `animateOpen: Boolean = false` 默认直进开书：点击书架卡片/继续阅读/听书迷你条首帧即 `effectivePhase = OPEN` 1 帧直入正文（零开书覆盖层、底层书架首帧即跳过绘制），并在直切书籍时同步刷新 `transitionBook`，完整保留返回书架的平滑合书动画与防重入保护。 |
| `android/app/build.gradle.kts` & `android/app/proguard-rules.pro` | 修改 | 升级至 `versionCode = 18`、`versionName = "1.7.1"`；核查 `com.yueye.reader.tts.**` 与 `com.yueye.reader.data.**` R8 保护覆盖全部新增模型类并同步规则注释版本。 |
| 1 个新增测试套件 + 3 个扩展测试套件 | 新增/修改 | 新增 `ReaderTtsFollowPolicyTest.kt`（7 项），扩展 `TtsTextSegmenterTest.kt`（+1 项）、`TtsResumeAndControlTest.kt`（+5 项）、`ReadingStatsStoreTest.kt`（+1 项）。 |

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
| `:app:testDebugUnitTest` | ✅ **29 / 29** 测试套件全部通过，**180 / 180** 用例全部通过（既有 28 套件 / 166 项 + 新增 1 套件 / 14 项，0 失败、0 错误、0 跳过） |
| `:app:minifyReleaseWithR8` & `:app:lintVitalRelease` | ✅ R8 优化、资源压缩与 Vital Lint 全部通过 |
| `aapt2 dump badging` 校验 | ✅ `versionCode='18'`、`versionName='1.7.1'`、`application-label:'枕书'` |

### 增量产物清单、体积与 SHA-256 校验和

| 产物文件 | 体积（Bytes / MB） | SHA-256 | 状态 |
| :--- | :--- | :--- | :--- |
| `artifacts/yueye-1.7.1-debug.apk` | `29,337,584`（27.98 MB） | `875205655CE128C92BDC9D7E1810F0E54793AF18AE91A9A2BF08C0B9B7E5F508` | ✅ 1.7.1 新增 Debug 包 |
| `artifacts/yueye-1.7.1-release-debugsigned.apk` | `8,854,470`（8.44 MB，仅较 1.7.0 增 16.0 KB） | `AE8C6839151232C018FA37FD1A9ABD6A0AEF65FC1C7D1A2D7BE58268112C6A14` | ✅ 1.7.1 新增 R8 Release 包 |
| `artifacts/yueye-0.1.0`～`1.7.0` 既有 APK & 服务端产物 | 全部原字节 | — | ✅ 完整保留零改动 |

---

## 三、真机 R8 Release 全链路实测与截屏视觉自审

- **测试设备**：ADB `8XLJ5HMBY9K7EY5T`（Android 14，1080×2460，144Hz，手势导航）。
- **安装校验**：`adb install -r artifacts/yueye-1.7.1-release-debugsigned.apk` 直装成功，`dumpsys package com.yueye.reader` 确认 `versionCode=18`、`versionName=1.7.1`。

### 3.1 1.7.1 七大模块真机逐项验证（全部截屏经 `read_file` 人工视觉自审）

| 验证项 | 实测操作与客观证据 | 结论 |
| :--- | :--- | :---: |
| **版本号与首页零退化** | 实拍书架主页（`01-library-home.png`）及设置页顶/底（`02-settings-top.png`、`03-settings-bottom.png`）：大标题齐平，顶部显示 `v1.7.1`，页底显示 `枕书（Zhenshu） 1.7.1`。 | ✅ 通过 |
| **直进开书 + 保留合书动画** | 点击《青溪山居手记》封面卡片后 +180ms 截屏（`04-reader-open-instant.png`）已直接完整渲染阅读正文，零开书封面缩放遮挡；按系统返回键完整触发平滑合书动画回归书架（`05a-closing-midframe.png`、`05b-library-after-close.png`）。 | ✅ 通过 |
| **阅读器四态 `ΔY = 0px` 零退化** | 实拍纯阅读 / 呼出工具栏 / 打开目录抽屉 / 回归纯阅读四态（`06a-dy-pure.png`～`06d-dy-return.png`），经 Node PNG 像素行比对（`y=400..1900` 正文区）：`pure vs tools` 得 **`bestDy = 0px`（`avgRowDiff = 0.000`）**，`pure vs return` 得 **`bestDy = 0px`（`avgRowDiff = 0.000`）**。 | ✅ 通过 |
| **不拽回 + 双向快捷胶囊 + 手动滑离/静默滑回重衔接 + 从本页开听** | 分页模式第一章第 1/3 页开听后手动左滑至第 2/3 页，浮现「回到朗读处 \| 从本页开听」胶囊且零拽回；手动右滑返回第 1/3 页朗读页，胶囊自动静默收起并恢复跟随；播放中切至第三章点击「从本页开听」立即切播第三章首段且零竞态跳段。 | ✅ 通过 |
| **暂停换章点底栏「听书」直起当前页** | 在旧章暂停听书后切至第一章，点击底栏「听书」后未拉回旧章，直接从第一章当前页重新起播。 | ✅ 通过 |
| **逐字续播、句内双层轻高亮、滑块调速与强杀冷启字级断点恢复** | 第三章长句中途暂停呈现清晰已读浅底 + 未读深底双层轻高亮；`am force-stop` 强杀进程并冷启重进后点「听书」，直接从落盘的精确字符光标续播零回退；听书设置页拖动语速滑块至 `1.7x` 平滑提交零卡顿与零崩溃。 | ✅ 通过 |
| **连续滚动避让播控条 + 播控条句序与紧凑收起态** | 连续滚动模式跨章至第二章并切句，正在朗读的列表项自动平滑居中偏上，完全避开底部播控条遮挡（`22-scroll-avoidance-clean.png`）；展开态头部展示 `第 X/Y 句`（`07-tts-scroll-ch1.png`），收起态胶囊紧凑展示 `朗读 · 第一章 晨雾初散 · 1/1`（`08-tts-collapsed.png`）。 | ✅ 通过 |
| **书籍详情单书累计阅读与听书时长（明暗双主题零紫偏）** | 书架长按《青溪山居手记》，素白浅色（`17-book-detail-light.png`）与墨砚深色（`18-book-detail-dark.png`）均在元信息下方克制呈现「本书累计 50 分钟 · 阅读 49 分钟 · 听书 < 1 分钟」；深色弹窗背景与时长容器均纯净炭灰，**0 M3 紫偏**。 | ✅ 通过 |

### 3.2 流畅度复测（`dumpsys gfxinfo`）

| 测试场景 | 1.7.1 R8 Release 真机实测 | 结论 |
| :--- | :--- | :---: |
| **冷启动入屏** | `TotalTime 272ms`、Total `102`、Janky `5 (4.90%)`、P50 **`5ms`**、P90 **`7ms`**、P95 **`11ms`** | ✅ 流畅无退化 |
| **直进开书（《青溪山居手记》）** | Total `49`（较 1.7.0 94 帧大幅减少 48% 渲染帧数）、Janky `3 (6.12%)`、P50 **`10ms`**、P90 **`17ms`** | ✅ 1 帧直入，帧耗更低 |
| **合书返回（《青溪山居手记》）** | Total `76`、Janky `5 (6.58%)`、P50 **`11ms`**、P90 **`19ms`**、P99 **`38ms`** | ✅ 保留合书动效且平滑 |

### 3.3 稳定性与工程红线核查

- **全周期 `logcat` 核查**：`AndroidRuntime:E` **0 条**、`FATAL EXCEPTION` **0 条**、R8 反射/缺类异常与前台服务异常 **0 条**；
- **环境恢复**：真机已停止听书并还原至素白主题与离线书架 10 本合成样例状态；
- **仓库边界核查**：`src/` 与 `server/` 零改动，`d:\阅读\artifacts\` 既有 `0.1.0`～`1.7.0` 产物零覆盖，`d:\阅读\` 目录无截屏或临时样本残留。
