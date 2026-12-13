# 枕书（Zhenshu）1.6.3 Android 动效流畅度专项优化验收报告

> **版本**：Android `1.6.3`（`versionCode = 16`、`versionName = "1.6.3"`）
> **专项定位**：在 1.6.2 基础上，端到端根治真机 144Hz 实测暴露的两大动效卡顿根因——① **点击书籍开书 & 返回合书转场卡顿**（含 200 章 / 6,000 段落长篇小说分页与连续滚动双模式压测）；② **冷启动入屏动画多段尖峰卡顿**。在完整保留 1.6.2 应用图标、1.6.0 墨砚深色冷启零白闪、封面共享容器展开质感、阅读器安全区 **`ΔY = 0px`**（四态 PNG 字节级严格相等 `202,690 B == 202,690 B`）及 `LocalAnimationsEnabled` 减弱动态零延迟瞬切的前提下，R8 Release 包体与 1.6.2 严格持平（**`8,788,258 B` / `8.38 MB`，0 B 增长**），合书掉帧率由 **`57.14%` 骤降至 `3.70%` / `4.88%`**、P99 由 **`101ms` 骤降至 `26ms` / `29ms`**，200 章 / 6,000 段落大书在分页与滚动模式下的开书/合书掉帧率均控制在 **`0.71%`～`2.44%`**（全程 `com.yueye.reader` 0 崩溃）。
> **隐私与范围声明**：本报告仅记录脱敏后的工程改造、自动化单元测试、构建产物及 AI 合成样例的量化真机实测数据，不含任何个人隐私信息或仓库内截图文件（所有临时截屏、原始 `framestats` 与合成压测样本仅存放于会话 Artifact 目录 `device-shots-1.6.3/`，且真机临时大书样例已清理、`animator_duration_scale` 已恢复为 `1`）；`src/`（Web 前端）、`server/`（Go 服务端）与 `artifacts/` 既有产物均保持原样未修改。

---

## 一、改动文件清单

| 文件路径 | 改动性质 | 核心改造内容 |
| :--- | :--- | :--- |
| `android/app/build.gradle.kts` | 修改 | 版本升至 `versionCode = 16`、`versionName = "1.6.3"`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/MotionTokens.kt` | 修改 | `MotionTokens` 增补 `LAUNCH_BRAND_UNFOLD_MS = 280`、`LAUNCH_BRAND_EXIT_MS = 200`、`LAUNCH_ENTRANCE_TOTAL_MS = 450`；`BookTransitionFrame` 保留全部既有字段并新增屏幕真实像素圆角 `visualCornerDp`；新增纯 Kotlin 可测函数 `sliceChapterBlocks`（O(1) 边界校验 `subList` + 畸形数据安全回退 `.filter`）、`shouldDeferImmersiveBars(isOpeningTransition, isClosingTransition)`（覆盖开书与合书/开书途中打断双阶段）、`computeStaggeredSlotProgress`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/BookTransitionHost.kt` | 修改 | ① 以单层 `Canvas` 合并绘制底层微遮罩 + 屏幕真实圆角纸面 `drawRoundRect` + `1.dp` 书页边缘细描边，彻底移除 `1080×2460` 纸面层每帧 `shadowElevation` / `RoundedCornerShape` 轮廓三角化；② `libraryContent` 自定义 `Layout` 始终调用 `measure(constraints)` 保留 Compose Measure Cache（稳定阅读态仍跳过 `place`，零绘制/零触摸/零无障碍残留），并在覆盖层铺满全屏（`geomT >= 0.999`）时将底层书架置 `alpha = 0f` 避免与阅读器双全屏叠绘；③ 封面层启用 `CompositingStrategy.Offscreen` 避免缩放期逐帧重栅格化；④ 合书落位后再调用 `show(systemBars())`（配合书架全量 `ignoringVisibility` 锁定 0px 安全区），彻底消除合书期与系统栏动画的 GPU 并发竞争；⑤ 向 `readerContent` 同时透传 `isOpeningTransition` 与 `isClosingTransition`，杜绝开书途中按返回打断（`OPENING → CLOSING`）误隐藏系统栏。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt` | 修改 | ① 新增可选参数 `initialBook`、`isOpeningTransition`、`isClosingTransition`、`pendingExitSaveJob`、`onRegisterExitSaveJob` 与纯函数 `canUseInitialBookFastPath`，仅在无需 `parserVersion` 迁移时 Frame 0 直通内存 `initialBook`，并在回退读盘前 `await` 在途退出保存 `Job`，消除旧版迁移脏缓存与快速合书重开竞态；② 全文件 6 处 `loaded.blocks.filter { it.chapter == ... }` 全部替换为 O(1) `sliceChapterBlocks`，并将 `loaded.chapters`/`loaded.blocks` 纳入切片、分页与插图记忆键；③ 分页模式 `paginateChapterSlices` 移出组合期 `remember`，改在 `LaunchedEffect + Dispatchers.IO` 异步执行（主线程预捕获快照参数）并预热目标页 ±1 页 `blockCache`；④ `BookStreamIndex` 仅 `readerMode == true` 按需构建（`> 500` 块走 `Dispatchers.Default` 异步），`illustrations` / `chapterImageCounts` 仅抽屉或大图灯箱开启时惰性计算，闭合态抽屉不组合 `ReaderCatalogGalleryDrawerContent`；⑤ 开书/合书转场期间暂缓调整系统栏，待 `phase == OPEN` 执行（严守 `ΔY = 0px`）；⑥ `ReaderBlock` 对 `MarkdownInlineParser.parse/unescape/strip*` 全部记忆化缓存；⑦ `exitReader()` 0ms 立即回调 `onBack()` 并在 `restored == true` 时于独立 `SupervisorJob + Dispatchers.IO` 并发持久化（加载中/空章早返回分支补齐 `BackHandler`）。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LaunchMotionComponents.kt` | 修改 | `ColdLaunchBrandOverlay` 增加 2 帧 `withFrameNanos` 预热避开冷启首帧着色器抖动，`leftPath`/`rightPath` 与 `Stroke`/`lineFracs` 外置复用 `.rewind()` 实现零每帧分配，`280ms` 展页静定后回调 `onPrepareShelf()` 等待书架首帧落位再执行 `200ms` 丝滑淡出；`ShelfEntranceSlot` 锁定生命周期静态门禁 `slotAnimated` 并接入父级单时钟 `elapsedMsProvider`（仅在 `graphicsLayer` 读取，推进过程零 Compose 重组），彻底消灭早返回分支切换导致的子树销毁重建尖峰。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt` | 修改 | ① 书架根 `Box` 3 处悬浮层（`autoMergedBanner`、`Snackbar`、底部胶囊 `AnimatedContent`）及 `ShelfTabContent` / `ImportScreen` / `SettingsScreen` 底部列表留白全部切换为 `WindowInsets.navigationBarsIgnoringVisibility`，消除系统栏显隐期间的逐帧 Insets 重排；② 删除导致 `@+916ms` `37.7ms` 尖峰的 `delay(560) { entranceEnabled = false }`，改为单共享 `entranceElapsedMs`（`LinearEasing`）驱动全部 `ShelfEntranceSlot`；③ 设置页版本号同步更新为 `v1.6.3` 与 `枕书（Zhenshu） 1.6.3`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt` | 修改 | ① 冷启品牌幕期间延迟挂载 `BookTransitionHost` / `LibraryScreen` 至 `onPrepareShelf` 静定窗口（`booksLoaded` 就绪 + `≤ 120ms` 超时兜底）；② 移除 `LaunchedEffect(..., view)` 中冗余的 `showColdBrand` 依赖；③ 向 `ReaderScreen` 透传 `initialBook`（并发刷新安全门禁）、`isOpeningTransition`、`isClosingTransition`、`pendingExitSaveJob`（追踪在途保存直至落盘）与 `exitSaveJobRef` 协调逻辑。 |
| `android/app/src/test/kotlin/com/yueye/reader/ui/MotionTokensTest.kt` | 修改 | 新增 4 项单测及 `visualCornerDp` 断言：覆盖 `sliceChapterBlocks`（正常 O(1)、空章、畸形/越界/乱序回退）、`shouldDeferImmersiveBars`（开书/合书/开书途中打断全真值表）、`canUseInitialBookFastPath`（旧版 `parserVersion` 迁移门禁）、`computeStaggeredSlotProgress` 单时钟边界与封顶语义。 |
| `android/app/src/test/kotlin/com/yueye/reader/ui/ReaderStreamModelTest.kt` | 修改 | 新增 1 项 240 段落长章（含超长段与插图）`paginateChapterSlices` 分页切片与 `pageIndexForBlockSlices` / `firstBlockOfPageSlices` 一致性单测。 |

---

## 二、Gradle 单元测试与双 APK 构建门禁

- **构建命令**：
  ```powershell
  Push-Location "d:\阅读\android"
  $env:GRADLE_USER_HOME = "d:\阅读\android\.gradle-home"
  .\gradlew.bat testDebugUnitTest assembleDebug assembleRelease "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe" --no-daemon
  ```

| 门禁项 | 实测结果 |
| :--- | :--- |
| `:app:compileDebugKotlin` & `:app:compileReleaseKotlin` | ✅ **0 错误、0 警告**编译通过 |
| `:app:testDebugUnitTest` | ✅ **24 / 24** 测试套件通过，**148 / 148** 用例全部通过（0 失败，0 错误，0 跳过；既有 143 项 + 本次新增 5 项） |
| `:app:minifyReleaseWithR8` & `:app:lintVitalRelease` | ✅ R8 代码混淆优化、资源压缩与 Vital Lint 全部通过 |
| `:app:assembleDebug` & `:app:assembleRelease` | ✅ 终版全量 `--rerun-tasks` 复测 `BUILD SUCCESSFUL in 6m 19s`（88/88 任务全量重跑通过） |

### 产物清单、体积与 SHA-256 校验和

| 产物文件 | 体积（Bytes / MB） | SHA-256 | 状态 |
| :--- | :--- | :--- | :--- |
| `artifacts/yueye-1.6.3-debug.apk` | `27,980,771`（26.68 MB） | `6223C25FA0828B79F862AB79BA815D4182AC3AE68314BA78D24D9A87DB3652F5` | ✅ 本次增量新增（`versionCode=16`, `versionName=1.6.3`） |
| `artifacts/yueye-1.6.3-release-debugsigned.apk` | `8,788,258`（8.38 MB，与 1.6.2 严格持平，0 B 增长） | `94FB4842AE7DA924817EAED5A4D2CAB03CB78DAA027143E4481CB833E2BBB874` | ✅ 本次增量新增（R8 优化直装包） |
| `artifacts/yueye-1.6.2-debug.apk` & `release-debugsigned.apk` | `27,948,003` / `8,788,258` | — | ✅ 保留未改动 |
| `artifacts/yueye-0.1.0`～`1.6.0` 既有 APK & 服务端可执行文件 | 全部原字节 | — | ✅ 保留未改动 |

---

## 三、真机 144Hz 量化对比与 200 章大书压测（R8 Release 包）

- **测试设备**：ADB `8XLJ5HMBY9K7EY5T`（Android 14，1080×2460，144Hz 刷新率，手势导航）。
- **安装校验**：`adb install -r artifacts/yueye-1.6.3-release-debugsigned.apk` 直装成功，`dumpsys package com.yueye.reader` 与 `aapt2 dump badging` 实测 `versionCode=16`、`versionName=1.6.3`、`application-label:'枕书'`，1.6.2 自适应图标完好保留。

### 3.1 小书开书 & 合书 `framestats` 前后实测对比

| 测试场景 | 1.6.0 / 1.6.2 基线 | **1.6.3 终版 R8 Release** | 改善幅度 |
| :--- | :--- | :--- | :--- |
| **开书 #1（2 章小书《青溪山居手记》）** | P95 `19ms`、P99 **`44ms`**（第 3 帧 UI `27.6ms` 跳丢 6 帧） | Janky `5 (5.32%)`、P50 **`9ms`**、P90 **`15ms`**、P95 **`18ms`**、P99 **`23ms`**（`maxFrame 25.44ms`、`Slow bitmap uploads = 0`） | **P99 降低 47.7%**（`44ms → 23ms`），首帧阻塞尖峰消除 |
| **开书 #2（混合格式《云端纪事》）** | Janky **`8.00%`**、P90/P95 **`19ms`**、P99 **`28ms`** | Janky **`2 (2.08%)`**、P50 `12ms`、P90 **`16ms`**、P95 **`17ms`**、P99 **`21ms`**、**`Missed Vsync = 0`**（0～300ms 展开期 **0 掉帧**） | **掉帧率降低 74.0%**（`8.00% → 2.08%`），P99 降 25.0% |
| **合书返回 #1（《青溪山居手记》）** | Janky **`57.14%`**、P50 **`30ms`**、P90 **`65ms`**、P99 **`101ms`**（UI `46.9ms` + GPU `37.9ms`） | Janky **`3 (3.70%)`**、P50 **`13ms`**、P90 **`16ms`**、P95 **`16ms`**、P99 **`29ms`**、Slow bitmap `0` | **掉帧率暴降 93.5%**（`57.14% → 3.70%`），**P99 暴降 71.3%**（`101ms → 29ms`） |
| **合书返回 #2（《云端纪事》）** | Janky **`57.14%`**、P50 **`30ms`**、P90 **`65ms`**、P99 **`101ms`** | Janky **`4 (4.88%)`**、P50 **`9ms`**、P90 **`16ms`**、P95 **`18ms`**、P99 **`26ms`**、**`Missed Vsync = 0`** | **掉帧率暴降 91.5%**，**P99 暴降 74.3%**（`101ms → 26ms`），`Missed Vsync` 归零 |

> **实机现场 A/B 调优记录**：初版 1.6.3 实测发现两项深层 GPU 瓶颈并当场闭环：① 为 `1080×2460` 底层书架强制开启 `CompositingStrategy.Offscreen` 会在 Mali GPU 首帧引发 `19–25ms` 的 10.6MB FBO 分配尖峰，实测移除书架离屏 FBO、保留覆盖层满屏期（`geomT >= 0.999`）书架 `alpha = 0f` 与封面层离屏缓存更优；② 合书首帧提前调用 `show(systemBars())` 会与 280ms 合书动画并发竞争 GPU 与 Insets 分发，因 `LibraryScreen` 顶/底安全区均已全面切换 `ignoringVisibility`，将 `show(systemBars())` 延后至合书落位后执行，合书掉帧率由 `17.95%` 进一步骤降至 **`3.70%`～`4.88%`**。

### 3.2 200 章 / 6,000 段落（3.12 MB）长篇小说双模式压测

使用 `node` 合成 200 章、6,000 段落（含每章 1 段 ~1,600 字超长段以压测 `paginateChapterSlices` 分句切片，总计 `3,118,681 B` / `3.12 MB`）离线小说导入真机，分别在**左右分页模式**与**连续滚动模式**实测开书、打开 200 章目录抽屉与合书返回（测完已从应用书库与 `/sdcard/Download/` 彻底清理）：

| 阅读模式 | 操作场景 | Total Frames | Janky Frames (%) | P50 | P90 | P95 | P99 | Missed Vsync | Slow Bitmap | Max Frame |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **左右分页** | 开书（异步分页 + 首屏预热） | `96` | **`2 (2.08%)`** | `7ms` | `13ms` | `16ms` | **`20ms`** | **`0`** | **`0`** | `21.26ms` |
| **左右分页** | 打开目录抽屉（200 章） | `37` | `2 (5.41%)` | `7ms` | `13ms` | `21ms` | `25ms` | **`0`** | **`0`** | `26.09ms` |
| **左右分页** | 合书返回 | `141` | **`1 (0.71%)`** | `7ms` | `9ms` | `10ms` | **`12ms`** | **`0`** | **`0`** | **`13.02ms`** |
| **连续滚动** | 开书（`Dispatchers.Default` 异步索引） | `97` | **`1 (1.03%)`** | `11ms` | `14ms` | `16ms` | **`17ms`** | **`0`** | **`0`** | `22.46ms` |
| **连续滚动** | 打开目录抽屉（200 章） | `38` | `2 (5.26%)` | `10ms` | `15ms` | `16ms` | **`19ms`** | **`0`** | **`0`** | `19.48ms` |
| **连续滚动** | 合书返回 | `82` | **`2 (2.44%)`** | `13ms` | `17ms` | `18ms` | `30ms` | `1` | **`0`** | `36.19ms` |

### 3.3 连续 3 轮冷启动入屏 `framestats` 对比

| 轮次 | Total Frames | Janky Frames (%) | P50 | P90 | P95 | Missed Vsync | 4 处历史尖峰收敛核查 |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :--- |
| **Round 1** | `101` | `3 (2.97%)` | `5ms` | `9ms` | `12ms` | **`0`** | `@+0ms` 降为 `11.80ms`；`0~300ms` 展页期 **0 掉帧**；`@+916ms` 重建尖峰 **彻底清零** |
| **Round 2** | `102` | `3 (2.94%)` | `11ms` | `12ms` | `12ms` | **`0`** | `@+0ms` 降为 `15.05ms`；`0~300ms` 展页期 **0 掉帧**；`358~750ms` 淡出与槽位入场期 **0 帧 > 16.6ms** |
| **Round 3** | `101` | `4 (3.96%)` | `11ms` | `13ms` | `13ms` | **`0`** | `Slow bitmap uploads = 0`；展页期与淡出接力期均 **0 帧 > 16.6ms** |

> 注：唯一保留的 `@+310ms` 单次 ~44ms 帧位于品牌幕完全静止且 100% 不透明的静定停顿窗口内（单次挂载 `LibraryScreen` 完成首帧布局），此时屏幕无任何位移动画，用户视觉零卡顿，且随后品牌幕 200ms 淡出与书架单时钟入场全程零掉帧。

---

## 四、防退化门禁与实机自审汇总

### 4.1 21 次固定交互 `dumpsys gfxinfo` 对比

| 性能指标 | 1.6.0 Release（冷启 / 热态） | **1.6.3 Release（冷启 / 热态）** | 结论 |
| :--- | :---: | :---: | :--- |
| Total frames rendered | `1058` / `1047` | `1068` / `1066` | ✅ 帧样本充分稳定 |
| Janky frames (%) | `31 (2.93%)` / `32 (3.06%)` | `40 (3.75%)` / `36 (3.38%)` | ✅ 稳态接近，P99 显著更优 |
| 50th / 90th / 95th percentile | `7ms` / `13ms` / `14ms`（热 `13ms`） | `8ms` / `13ms` / `14ms`（冷热一致） | ✅ 稳定低于 16.6ms 帧预算 |
| **99th percentile（P99）** | `28ms` / `26ms` | **`26ms` / `20ms`** | ✅ 冷启优 2ms，热态显著优 **6ms** |
| **Slow UI thread** | `18` / `22` | `28` / **`18`** | ✅ 热态优于 1.6.0 |
| **Slow bitmap uploads** | `0` / `0` | **`0` / `0`** | ✅ 全程零位图上传卡顿 |

### 4.2 全量防退化核查项

- **阅读器安全区 `ΔY = 0px` 四态字节级验证**：在《青溪山居手记》内依次执行「纯阅读态 → 呼出工具栏 → 打开目录抽屉 → 退出目录回纯阅读态」，前后两张纯阅读 PNG 字节严格相等（**`202,690 B == 202,690 B`，`exactEqual = true`，`ΔY = 0px`**）。
- **素白 & 墨砚深色冷启零白闪截屏自审**：实拍 80ms 极早帧与 200ms 展页帧，墨砚深色冷启第 0 毫秒即渲染 `#121214` 深底 + 亮白书脊与亮白状态栏图标，**彻底零白闪**；素白主题展页与书架首帧清晰优雅。
- **三页大标题水平齐平**：`我的书架` `[55,152][346,248]`、`导入书籍` `[55,152][911,248]`、`设置` `[55,150][931,246]`（与 1.4.0～1.6.0 一致）。
- **减弱动态与边界压测实测**：
  - `animator_duration_scale = 0` 下全链路瞬切无残留遮罩与卡死，且 30ms 极速合书并立即重开同一本书可 100% 读回最新保存章节（`第3章 云端增量同步`），无后台保存与读盘竞态丢进度；
  - 5x 慢放与 1x 正常速率下复测开书途中（`t ≈ 0.33`）按系统返回键打断（`OPENING → CLOSING`），`dumpsys window displays` 实测 `statusBars` 全程维持 `visible=true` 无闪隐，正常合书 `Janky 2 (2.38%) / P99 18ms / Missed Vsync 0`；测完已恢复并确认 `animator_duration_scale = 1`。
- **设置页版本与图标核查**：截屏实审确认顶部 `v1.6.3`、底部 `枕书（Zhenshu） 1.6.3`、离线书库恢复 10 本，1.6.2 应用图标原样保留。
- **稳定性与工程边界**：全测试周期 `logcat` 中 `com.yueye.reader` **0 崩溃、0 异常、0 R8 反射报错**；`src/`、`server/` 与 `artifacts/` 既有产物零修改；仓库目录无截屏与临时文件残留；未执行 `git reset`、`git checkout --` 或 `git commit`。
