# 枕书（Zhenshu）Android 1.7.3 验收报告

- **版本**：`1.7.3`（`versionCode = 20`，基于 `1.7.2` 增量演进）
- **改造范围**：仅限 Android 工程（`android/`），`src/` 与 `server/` 零改动；`artifacts/` 下既有 `0.1.0`～`1.7.2` 与服务端产物完好无改
- **定位目标**：彻底根治「听书时重新进入书籍（含超长段落/单块章、后台切回、跨章/跨页、改字号重排、停听秒进及通知栏进入）仍可能回退至当前章首页」的全部剩余路径

---

## 一、深度排查出的 6 类残留根因与 1.7.3 修复方案

1. **分页一次性 `pendingTtsCharOffset` 消费后重排回退章首**
   - **根因**：`ReaderScreen.kt` 分页恢复 `LaunchedEffect` 首次定位后即把 `pendingTtsCharOffset` 清为 `-1`，此后任何触发重分页/重排（如视口高度微调、改字号/行距/边距、`contentPageCount` 变化）均退化为 `pageIndexForBlockSlices(pageGroups, currentBlock)`；对超长段落或单块章节（`localBlockIndex == 0` 切分为多页），直接跌回第 1 页（章首）。
   - **修复**：新增纯 Kotlin 权威策略 `resolvePaginatedRestoreTargetPage(...)`（[ReaderTtsFollowPolicy.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsFollowPolicy.kt)），统一服务于 `rememberPagerState(initialPage)` 与分页恢复 `LaunchedEffect`；只要处于活跃听书自动跟随且同章，始终直读实时 `ttsState` 的 `localBlockIndex` 与 `maxOf(activeRawCharStart, spokenRawCharCursor)`；普通阅读重排优先按 `currentPageCharStart` 定位。
2. **后台跨页/跨章期间挂起与并发翻页污染跟随态**
   - **根因**：应用切后台（Home/锁屏/切其他 App）时无帧时钟，后台跨章会使分页恢复协程挂起在 `visiblePagesInfo.size > 0` 并锁定旧 `targetPage = 0`；同时 `activePagerJumpHandler` 并发启动 `animateScrollToPage`，相互取消后旧协程 `finally` 提前清空 `isProgrammaticTtsJump`，导致 `settledPage` 误解锁 `ttsAutoFollowEnabled = false`，切回前台直接落在章首。
   - **修复**：
     - 分页恢复 `LaunchedEffect` 在 `visiblePagesInfo.size > 0` **前后双重调用**实时 `resolvePaginatedRestoreTargetPage(...)`；
     - 串行化 `activePagerJumpHandler`（单槽位 `activePagerJumpJob` + 递增代际 `programmaticJumpGen` 防并发污染），后台或跨多页时由 `shouldUseImmediatePagerJump(...)` 判定直接走 `scrollToPage` 不挂起动画；
     - 新增 `ON_RESUME` 前台回归即时同步，切回前台瞬间按实时 `ttsState` 无延迟对齐。
3. **分页模式超长段/单块章未持久化页内字偏移（`charOffset`）**
   - **根因**：`BookRepository.saveProgress(...)` 仅保存块号 `scroll` 与滚动像素 `offset`（分页模式恒为 0），未记录分页切片字偏移 `charOffset`；一旦停听书、休眠结束或退出重进单块超长章，必回第 1 页章首。
   - **修复**：向后兼容新增 `Book.charOffset: Int = 0` 与 `meta.json` 的 `progress.charOffset`（[BookStore.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt)）；阅读器退出/快照与 `ReaderTtsManager.persistCurrentProgress(...)` 同步落盘精确 `charOffset`，退出时若处于活跃听书自动跟随则优先以实时 `ttsState` 落盘。
4. **迷你条停止听书后秒进书籍 / 后台同章久听进程被杀丢进度**
   - **根因**：`ReaderTtsManager` 同章跨段推进未定期刷新 `meta.json`，且 `stop()` 后 `persistCurrentProgress` 在 IO 线程异步写入；若用户 150ms 内秒点重进或系统回收进程，`meta.json` 仍是旧章首。
   - **修复**：
     - `ReaderTtsManager` 新增 `@Volatile var pendingPersistJob`（`YueyeApp` / `ReaderScreen` 感知在途落盘并等待完成）与同章跨段 8 秒节流自动落盘（[ReaderTtsManager.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsManager.kt)）；
     - `resolveReaderInitialAnchor(...)` 支持传入 `savedTtsBookmark` 与 `savedProgressUpdatedAt`，当非活跃重进且听书断点比 `meta.json` 更新时自动采纳新鲜断点。
5. **连续滚动模式单块超长首段（`localBlockIndex == 0`）重进回章首标题**
   - **根因**：`BookStreamIndex.itemIndexFor(ch, 0, 0)` 在 `localBlockIndex == 0 && pixelOffset == 0` 时返回 `ChapterHeader`，且初始定位未按实测段高定位句内位置。
   - **修复**：新增 `BookStreamIndex.itemIndexForBlock(...)`（[ReaderStreamModel.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/ReaderStreamModel.kt)）与 `shouldAnchorContinuousScrollToBlockItem(...)`，长首段进入句中时直接锚定正文块并在首帧测得 `itemHeightPx` 后精确滚至当前朗读句。
6. **系统听书通知栏点击直达阅读器**
   - **修复**：[ReaderTtsService.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsService.kt) 通知 `PendingIntent` 携带 `EXTRA_OPEN_TTS_BOOK`，经 [MainActivity.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/MainActivity.kt) 透传至 [YueyeApp.kt](file:///d:/阅读/android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt)，在书架点通知栏直接打开正在听的书籍并直达当前朗读页。

---

## 二、构建与全量单元测试

- **构建命令**：
  `Push-Location "d:\阅读\android"; $env:GRADLE_USER_HOME = "d:\阅读\android\.gradle-home"; .\gradlew.bat testDebugUnitTest assembleDebug assembleRelease "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe" --no-daemon`
- **结果**：`BUILD SUCCESSFUL`（0 错误、0 Kotlin 警告、`minifyReleaseWithR8` 与 `lintVitalRelease` 全通过）
- **单元测试**：**29 套件 / 185 项** 全部通过（0 失败、0 错误、0 跳过；在 1.7.2 的 182 项基础上新增 3 项覆盖 `spokenRawCharCursor`、新鲜书签兜底、`savedCharOffset`、`resolvePaginatedRestoreTargetPage` 重排保页、`shouldUseImmediatePagerJump` 后台直跳及 `shouldAnchorContinuousScrollToBlockItem` 连续滚动首段长段定位）

### 增量产物清单与校验

| 产物 | 体积 | SHA-256 |
| --- | --- | --- |
| [yueye-1.7.3-debug.apk](file:///d:/阅读/artifacts/yueye-1.7.3-debug.apk) | 28,145,235 bytes (26.84 MB) | `8E60583F98C0CD0B06C14F508A9DAE5AE912334C65DDD76D295FF2F9927A3BD9` |
| [yueye-1.7.3-release-debugsigned.apk](file:///d:/阅读/artifacts/yueye-1.7.3-release-debugsigned.apk) | 8,870,854 bytes (8.46 MB) | `7AD51265B02A255CFE08D27D704C6F895869139E8E91F3496313A5F859F3F146` |

---

## 三、真机 R8 Release 全链路实测与截屏人工自审

- **测试机型**：Android 14 真机（1080×2460，144Hz，手势导航，全部使用合成样例书籍，无隐私数据）
- **安装核验**：`versionCode = 20`、`versionName = 1.7.3`，设置页顶部显示 `v1.7.3`、页底显示 `枕书（Zhenshu） 1.7.3`

| 实测场景 | 实测结果 | 人工截屏核验 |
| --- | --- | --- |
| 常规长书分页播放中 → 退书架点「继续」重进 | 稳停 `第8章 沧海行纪 · 27/50 页`（未回章首） | 通过 |
| 退书架模拟点击听书通知栏（`EXTRA_OPEN_TTS_BOOK`） | 跳过书架直入 `27/50 页` 当前朗读句 | 通过 |
| 阅读器听书切桌面 Home 5s 后切回前台 | 稳停 `27/50 页`（未回章首） | 通过 |
| 句中暂停 → 退书架点迷你条重进 | 稳停 `27/50 页`，句内双层轻高亮与待续播字位完好 | 通过 |
| 书架迷你条点击停止（`×`）后 150ms 秒进书籍 | 等待在途落盘 + 新鲜断点兜底，稳停 `27/50 页` | 通过 |
| **单块超长段章节（1 块切 12 页）** 播放中退书架重进 | 稳停 `4/12 页` 第 18/55 句（未回 `1/12` 章首） | 通过 |
| **单块超长段章节** 听书中增大字号 +2sp 触发重排 | 页数由 12 变为 14，实时锚定 `5/14 页` 第 21/55 句（未回 `1/14`） | 通过 |
| **单块超长段章节** 停听书退书架再重进 | `charOffset` 持久化生效，稳停 `5/12 页`（未回 `1/12` 章首） | 通过 |
| **单块超长段章节** 连续滚动模式首段听书退书架重进 | 越过章首标题直达第 23/55 句中上部安全区（双层高亮清晰，避开播控条） | 通过 |
| 运行时稳定性（`logcat`） | 0 崩溃、0 `AndroidRuntime:E`、0 R8 异常 | 通过 |
