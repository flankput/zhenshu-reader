# 枕书（Zhenshu）Android 1.7.2 验收报告

> **发布日期**：2026-12-11  
> **版本标识**：Android `versionName = "1.7.2"` / `versionCode = 19`（基于 `1.7.1` 最小增量修复，未改动 `src/` 与 `server/`）  
> **修复主题**：根治「听书时重新进入书籍回到当前章首页」缺陷

---

## 一、问题根因与修复方案

### 1.1 根因定位
在 `1.7.1` 基线上，当用户开启听书并退出阅读器（或后台继续推进至当前章中后段/后续章节），随后从书架卡片、继续阅读卡片或听书迷你条重新进入该书籍时，存在 4 处耦合缺陷导致画面回到或闪回当前章首页：

1. **初始锚点忽略活跃听书态**：`ReaderScreen` 初始化 `chapterIndex`、`currentBlock`、`currentOffset` 及 `LaunchedEffect(bookId)` 均直接采用书籍持久化元数据 `loaded.chapterIndex / loaded.scroll`（听书跨章落盘或未更新段内进度时常为 `scroll = 0`，即当前章首页），未优先锚定至当前活跃的 `ReaderTtsManager.state`；若开启云同步，`quickPullBookProgress` 还可能在 2 秒内以旧云端进度回写。
2. **分页首屏与缓存预热未消费听书字偏移**：`rememberPagerState(initialPage = ...)` 与缓存预热仅按 `pageIndexForBlockSlices(pageGroups, currentBlock)` 定位，遇到长段跨页或听书句位于该块后续页时默认落至块首页。
3. **分页初始化与听书跟随竞态**：`LaunchedEffect(1981)`（初始定位 `scrollToPage`）与 `LaunchedEffect(1400)`（听书跟随 `activePagerJumpHandler`）并发执行且缺少 `paginatedPagerReady` 门禁，听书跟随刚启动翻页即可能被 `scrollToPage(targetPage)` 打断并拉回首页；`activePagerJumpHandler` 翻页后亦未同步更新 `currentBlock`。
4. **后台听书落盘后书架内存缓存陈旧**：`ReaderTtsManager.persistCurrentProgress` 在跨章、暂停或迷你条停止听书时写入 `meta.json`，但 `YueyeApp.books` 内存列表未刷新，导致停播后再开书仍把旧 `activeBook`（`scroll = 0`）经 `initialBook` 快路径送入阅读器。

### 1.2 1.7.2 最小精准改动清单

| 文件 | 改动说明 |
|---|---|
| `android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsFollowPolicy.kt` | 新增纯 Kotlin 数据模型 `ReaderInitialAnchor` 与锚点解析函数 `resolveReaderInitialAnchor(...)`：当 `ttsState.active && ttsState.bookId == bookId` 时直接锚定至 `ttsState.chapterIndex / localBlockIndex / activeRawCharStart`，否则按持久化进度恢复。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt` | ① 首帧即通过 `resolveReaderInitialAnchor(...)` 初始化 `chapterIndex / currentBlock / currentOffset / pendingTtsCharOffset`；② `LaunchedEffect(bookId)` 活跃听书态不覆盖旧进度且拦截云端旧进度回写；③ 分页预热与 `rememberPagerState(initialPage)` 优先使用 `pageIndexForBlockAndChar`；④ 新增 `paginatedPagerReady` 门禁消除分页初始化与听书跟随竞态，并在 `activePagerJumpHandler` 落页后同步更新 `currentBlock` 与 `latestPercent`；⑤ 连续滚动模式首帧直接居中偏上锚定至当前朗读块，零回跳首页。 |
| `android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsManager.kt` | 新增轻量 `progressRevision: StateFlow<Long>`，仅在 `persistCurrentProgress` 成功落盘后递增（零逐句/逐字开销）。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt` | 监听 `ReaderTtsManager.progressRevision`（`drop(1)`），当处于书架页（`readerBookId == null`）时刷新 `libraryVersion`，确保迷你条停播或后台跨章后书架内存缓存与磁盘一致。 |
| `android/app/src/test/kotlin/com/yueye/reader/tts/ReaderTtsFollowPolicyTest.kt` | 新增 2 组回归单测，覆盖同章播放中重进、跨章暂停态/长段字偏移重进、切换他书/停播恢复、越界索引安全钳制。 |
| `android/app/build.gradle.kts` / `LibraryScreen.kt` / `proguard-rules.pro` | 升级至 `versionCode = 19`、`versionName = "1.7.2"`，设置页顶部同步 `v1.7.2`、页底同步 `枕书（Zhenshu） 1.7.2`。 |

---

## 二、全量单元测试与双 APK 构建校验

- **构建与测试命令**：`.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe" --no-daemon`
- **结果**：`BUILD SUCCESSFUL`（0 错误、0 Kotlin 警告，`minifyReleaseWithR8` 与 `lintVitalRelease` 全部通过）
- **单元测试**：**29 套件 / 182 项**全部通过（0 失败、0 跳过；在 `1.7.1` 的 180 项基础上增量新增 2 项回归单测）

| 产物文件名 | 体积 | SHA-256 |
|---|---|---|
| `artifacts/yueye-1.7.2-debug.apk` | 26.83 MB（28,128,851 B） | `729F871883A6CE26C4FC66746E62EBD73EB9DDB152631B3BA8FB4DF71018EC7F` |
| `artifacts/yueye-1.7.2-release-debugsigned.apk` | 8.44 MB（8,854,470 B） | `2676CB71176088BB393603587E344714229B862F8E416B41AEE88E43C23B509E` |

既有 `0.1.0`～`1.7.1` 安装包与服务端产物保持完好无改动。

---

## 三、真机 R8 Release 全链路实测（脱敏）

- **测试设备**：Android 14 真机（1080×2460，144Hz，手势导航，合成样例书籍）
- **安装包核验**：`versionCode=19`、`versionName=1.7.2`，设置页顶部 `v1.7.2` 与页底 `枕书（Zhenshu） 1.7.2` 显示准确无误。

| 场景 | 操作路径 | 预期与实测结果 | 截屏自审 |
|---|---|---|---|
| **分页 · 播放中同章重进** | 第 8 章第 13/50 页开听 → 手动退至第 8 章第 1/50 页并退出至书架（落盘 `scroll=0`）→ 点击「继续」重进书籍 | **通过**：首帧直达第 8 章 **13/50 页（第75段 第 2/3 句）**，未回到当前章首页 | 已人工核验 |
| **分页 · 暂停态同章重进** | 第 8 章第 13/50 页句中暂停 → 手动退至第 8 章第 1/50 页并退出至书架 → 点击书封重进书籍 | **通过**：首帧直达第 8 章 **13/50 页**，句内已读浅底 + 未读深底双层高亮精确保留 | 已人工核验 |
| **分页 · 书架迷你条停播后重进** | 退至第 8 章第 1/50 页退出书架 → 点击迷你条关闭听书（触发落盘与 `progressRevision` 刷新）→ 重进书籍 | **通过**：首帧直达第 8 章 **13/50 页**，未退回第 1/50 页 | 已人工核验 |
| **连续滚动 · 播放中重进** | 切换「上下滚动」开听第 8 章第 78 段 → 向上滑离至前文并退出书架 → 点击迷你条重进书籍 | **通过**：直接居中偏上落位于**第 8 章第 78 段**，避开底部播控条，未跳回章首 | 已人工核验 |
| **稳定性与异常门禁** | 全程 `logcat` 扫描 | **通过**：0 崩溃、0 `AndroidRuntime:E`、0 R8/反射异常 | CLEAN |

---

## 四、结论

`1.7.2` 精准修复了「听书时重新进入书籍回到当前章首页」缺陷，完整保持 `1.3.0`～`1.7.1` 全部功能、视觉与性能基线零退化，全量 29 套件 / 182 项单元测试、R8 Release 构建与真机实测均一次性通过。
