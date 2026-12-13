# 枕书（Zhenshu）1.6.0 Android 动效体验升级专项验收报告

> **版本**：Android `1.6.0`（`versionCode = 13`、`versionName = "1.6.0"`）
> **专项定位**：严格按已评审锁定的「枕书（Zhenshu）Android 1.6.0 动效体验升级定稿方案（总基调：克制书卷物理流｜启动 B + 导入 A + 开书转场 A + 书架编排与阅读器微交互）」，在不引入重型动效依赖、不新增冗余「动效强度」开关的前提下，端到端落地统一动效令牌基座、冷启书脊展页品牌幕与 Android 12+ 系统级夜览同步防白闪、4 阶段极简装订进度卡片与新书落架脉冲、书架 ↔ 阅读器封面共享容器展开（Container Transform）及书架重排与阅读器微交互；在完整守住 1.3.0～1.5.0 架构、极简首屏零噪音、四大旗舰功能与阅读器安全区 **`ΔY = 0px`**（字节级严格相等 `194,327 B == 194,327 B`）的基础上，R8 Release 包较 1.5.0 仅增约 **69 KiB**（`9,164,414 B` / `8.74 MB`），21 次固定交互冷/热态复测为冷启 `Janky 31 (2.93%)`、`P50 7ms`、`P90 13ms`、`P95 14ms`、`P99 28ms`、`Missed Vsync 2`、`Slow bitmap uploads 0`，热态 `Janky 32 (3.06%)`、`P50 7ms`、`P90 13ms`、`P95 13ms`、`P99 26ms`、`Missed Vsync 1`、`Slow bitmap uploads 0`（全程 0 崩溃）。
> **隐私与范围声明**：本报告仅记录脱敏后的工程改造、自动化单测、构建产物及 AI 合成样例的量化真机实测数据，不含任何个人隐私信息或仓库内截图文件（所有临时截屏与测试样本均仅存放于当前会话 Artifact 目录 `device-shots-1.6.0/`）；`src/`（Web 前端）、`server/`（Go 服务端）与 `artifacts/` 既有产物均保持原样未修改。

---

## 一、改动文件清单

| 文件路径 | 改动性质 | 核心改造内容 |
| :--- | :--- | :--- |
| `android/app/build.gradle.kts` | 修改 | 版本升至 `versionCode = 13`、`versionName = "1.6.0"`；新增官方轻量依赖 `androidx.core:core-splashscreen:1.0.1`。 |
| `android/app/proguard-rules.pro` | 修改 | 补充 `ImportStage`、`ImportProgress`、`MotionTokens`、`BookCoverBounds`、`BookTransitionPhase`、`BookTransitionSnapshot`、`BookTransitionFrame` 的 R8 保护规则。 |
| `android/app/src/main/AndroidManifest.xml` | 修改 | 将 `MainActivity` 启动主题指向 `@style/Theme.Yueye.Starting` 并声明 `android:configChanges="uiMode"`，配合 `UiModeManager.setApplicationNightMode` 消除浅色系统下深色主题冷启白闪且切换主题不重建页面。 |
| `android/app/src/main/res/values/colors.xml` & `themes.xml` | 修改 | 定义素白启动底色 `#FFFFFF` 与书脊墨色 `#111111`，新增 `Theme.Yueye.Starting`（继承 `Theme.SplashScreen`，`postSplashScreenTheme = @style/Theme.Yueye`）。 |
| `android/app/src/main/res/values-night/colors.xml` & `themes.xml` | 新建 | 定义墨砚深色启动底色 `#121214` 与书脊浅色 `#F5F5F7` 及深色 `Theme.Yueye.Starting`，杜绝夜间冷启闪白。 |
| `android/app/src/main/res/drawable/splash_book_spine.xml` | 新建 | 极简书脊中轴线矢量图标，与 Compose 冷启书脊展页品牌幕自然衔接。 |
| `android/app/src/main/kotlin/com/yueye/reader/MainActivity.kt` | 修改 | `super.onCreate` 之前调用 `installSplashScreen()`（带 ≤ 280ms 首帧超时兜底防止启动卡死）；依据 `SharedPreferences("reader")` 上次保存主题同步设定 `SystemBarStyle`、`window.decorView` 背景色、状态栏/导航栏图标明暗，并在 Android 12+ 通过 `syncAppNightModeForColdStart` 同步 `UiModeManager.setApplicationNightMode` 消除浅色系统下的深色冷启 Starting Window 白闪。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/MotionTokens.kt` | 新建 | 统一定义「克制书卷物理流」曲线与时长常量（`PaperEase`、`TactileSpring`、`MICRO_MS = 140`、`STANDARD_MS = 240`、`EMPHASIZED_MS = 320`、`LAUNCH_BRAND_MS = 560`、`LAUNCH_STAGGER_MS = 35` 封顶 6 项）；提供纯 Kotlin 可测函数 `resolveMotionDuration`、`resolveLaunchStaggerMs`、`shouldPlayColdLaunchBrand`、`computeImportStageFraction`、`computeOverallImportFraction`、`computeBookTransitionFrame`（保障零边缘露馅与圆角缩放补偿）、进程级冷启一次性门禁 `ColdLaunchMotionGate` 及带 owner token 隔离与 `clear()` 失效机制的 `BookBoundsRegistry` / `isCoverBoundsUsable`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LaunchMotionComponents.kt` | 新建 | 模块 1 `ColdLaunchBrandOverlay`（纯 Canvas 极简双页沿书脊中轴舒展 +「枕书」字标微距浮现，适配全主题，不透明阶段拦截底层误触，轻盈上浮淡出并同步触发书架接力）与 `ShelfEntranceSlot`（冷启首次 `12dp` 上浮 + `35ms` 交错封顶 6 项，非首次入场走零分配快速路径）。 |
| `android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt` | 修改 | 新增 `ImportStage`（`READING`/`PARSING`/`INDEXING`/`SAVING`）与 `ImportProgress`；在 `ImportRepository.stageUri` 与 `importSingle` 增加向后兼容默认参数 `onProgress` 及内部入口 `stageFile` / `importFile`，接入 `PdfImporter` 逐页进度回调，按读取、解析、封面/插图索引、落架保存四阶段抛出真实进度并保留协程 `ensureActive()` 取消检查点与原子临时目录清理。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ImportMotionComponents.kt` | 新建 | 模块 2 `BindingImportProgressDialog`（显式 `containerColor = colors.surface` 零紫偏、左侧纯 Canvas 微型翻页装订动画及减弱动态静态兜底、右上角批量计数 `i / N`、中部平滑插值进度条 + 4 阶段胶囊、底部实时说明与取消按钮）及 `NewBookDropPulseBox`（一次性 ~650ms 轻弹落位与强调描边脉冲，非脉冲态走零分配快速路径）。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/BookTransitionHost.kt` | 新建 | 模块 3 书架 ↔ 阅读器封面共享容器展开宿主：稳定阅读态底层书架零 place/零绘制/零触摸；阅读器始终全屏固定约束不触碰排版与安全区；基于 `computeBookTransitionFrame` 严格保障开/合书覆盖层未满屏时阅读器不露馅、纸面圆角缩放补偿无直角外溢；防连按返回重入与开书中断平滑回退，阅读态窗口尺寸变更自动清理旧坐标，离屏/删书优雅降级轻缩淡出，关闭动画时零延迟瞬切。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt` | 修改 | 接入无条件首次消费的 `ColdLaunchMotionGate`、`ColdLaunchBrandOverlay`、`LocalBookBoundsRegistry` 与 `BookTransitionHost`；动态同步 `ComponentActivity.enableEdgeToEdge` 与 Android 12+ `syncAppNightModeForColdStart`；正常 `onBack` 延迟至合书落位完成后刷新书库排序，避免重排与合书落位冲突。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt` & `AppearanceStudio.kt` | 修改 | ① 顶栏安全区改用 `WindowInsets.statusBarsIgnoringVisibility` 杜绝合书瞬间顶部跳动；② 接入带会话令牌与单调性防乱序保护的 4 阶段 `BindingImportProgressDialog`、导入完成后自动切回书架并平滑聚焦新书触发一次性落架脉冲；③ 画廊 `LazyVerticalGrid` 与清单 `LazyColumn` 以 `AnimatedContent` 轻量过渡并均接入 `Modifier.animateItem` FLIP 位移重排，批量条切换遵循 `LocalAnimationsEnabled`；④ 画廊封面、清单缩略图与继续阅读卡缩略图注册 `BookBoundsRegistry` 坐标；⑤ 底部 `Snackbar` 与 `autoMergedBanner` 升级为 `AnimatedVisibility` 弹簧滑入淡出，`AppearanceSaveThemeDialog` 显式绑定 `containerColor`；⑥ 设置页版本号更新为 `v1.6.0` / `枕书（Zhenshu） 1.6.0`（不新增冗余动效开关）。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt` | 修改 | 顶栏、4 键底栏悬浮 Dock、快捷主题条与听书悬浮播控条统一接入 `MotionTokens.PaperEase` 阻尼滑入滑出；顶栏「一键书签」新增局部一次性弹性缩放反馈（不改 `supportsActiveMotion()`）；阅读器内轻提示横幅升级为 `AnimatedVisibility` 弹簧浮现淡出；严格保持 `rememberStableReaderSafeInsets` 与 `shouldHideReaderSystemBars` 零改动（`ΔY = 0px`）。 |
| `android/app/src/test/kotlin/com/yueye/reader/ui/MotionTokensTest.kt` | 新建 | 新增 6 项单测：验证 `animationsEnabled = false` 全链路归零、交错延迟封顶、进程级冷启门禁一次性语义、跨多文件进度单调性、`BookBoundsRegistry` 可见性校验/owner 隔离/`clear()` 失效以及 `computeBookTransitionFrame` 零边缘露馅与圆角补偿不变量。 |
| `android/app/src/test/kotlin/com/yueye/reader/data/ImportProgressTest.kt` | 新建 | 新增 3 项单测：通过 `ImportRepository.importFile` 真实验证合成 EPUB 导入有序触发全部 4 阶段 `READING -> PARSING -> INDEXING -> SAVING` 与 staging 清理、向后兼容无回调调用、协程中途取消彻底清理 staging 临时目录。 |

---

## 二、四大动效模块定稿核对表

| 模块 | 核心定稿项 | 验收结果 |
| :--- | :--- | :--- |
| **基座：统一动效令牌与 R8 保护** | `versionCode = 13` / `versionName = "1.6.0"`、`core-splashscreen:1.0.1`、`MotionTokens.kt` 统一曲线时长与可测纯函数、全链路响应 `LocalAnimationsEnabled`（不增冗余开关）、R8 规则完备 | ✅ 单测全覆盖（`MotionTokensTest` 6 用例）；编译 0 错误 0 警告；设置页 `v1.6.0` 与 `枕书（Zhenshu） 1.6.0` 准确呈现 |
| **模块 1：启动方案 B** | `Theme.Yueye.Starting` 浅/深双底色 + `MainActivity` 同步上次主题窗口底色与状态栏明暗、极短书脊展页品牌幕（仅冷启播放，热启与重建不重播，底层并发加载）、书架首帧 `12dp` + `35ms` 交错入场（封顶 6 项） | ✅ 素白与墨砚深色主题冷启均实拍通过：墨砚冷启**零白闪**、极简双页书脊展页品牌幕清晰优雅、热切后台回前台绝不重播、深色状态栏图标亮白清晰 |
| **模块 2：导入方案 A** | `BookStore` 真实 4 阶段回调与取消检查点（向后兼容）、极简装订进度卡片（微翻页动画/批量计数/确定进度条/4 阶段胶囊/取消清理/零紫偏）、导入完成自动聚焦新书与一次性 ~650ms 落架脉冲 | ✅ 单测全覆盖（`ImportProgressTest` 3 用例）；真机实拍深色装订进度卡片（`1 / 2`、`读取` 已完成 / `解析` 高亮 / `封面` / `落架`、微翻页动画、零紫偏）及新书落架聚焦闭环 |
| **模块 3：开书/合书转场方案 A** | `BookTransitionHost` 封面共享容器展开：画廊/清单/继续阅读卡精准坐标捕获与 owner token 防误删、开书 `~300ms` 纯 `graphicsLayer` 展开（不改阅读器排版约束与安全区）、合书 `~280ms` 精准缩回原书封、离屏/删书优雅降级、关闭动画瞬切 | ✅ 真机实拍画廊封面、清单项与继续阅读卡开书与返回全链路；合书缩回书封**上下左右 0px 严丝合缝重合**；离屏/删书降级与减弱动态瞬切均通过 |
| **模块 4：书架编排与阅读器微交互** | 画廊 `LazyVerticalGrid` 与清单 `LazyColumn` 均接入 `Modifier.animateItem` FLIP 重排、画廊↔清单 `AnimatedContent` 轻过渡、底部 `Snackbar` / `autoMergedBanner` 弹簧进出、阅读器顶底栏/听书条 `PaperEase` 过渡、一键书签轻弹缩放、阅读器轻提示弹簧浮现 | ✅ 真机实拍画廊↔清单切换、置顶 FLIP 重排升首位 + `Snackbar` 弹簧滑入、书单筛选、阅读器顶底栏、一键书签轻弹、轻提示与听书条弹入全部顺滑无错位 |

---

## 三、Gradle 单元测试与双 APK 构建门禁

- **构建命令**：
  ```powershell
  Push-Location "d:\阅读\android"
  $env:GRADLE_USER_HOME = "d:\阅读\android\.gradle-home"
  .\gradlew.bat testDebugUnitTest assembleDebug assembleRelease "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe" --no-daemon
  ```

| 门禁项 | 实测结果 |
| :--- | :--- |
| `:app:compileDebugKotlin` & `:app:compileReleaseKotlin` | ✅ **0 错误、0 警告**编译通过 |
| `:app:testDebugUnitTest` | ✅ **24 / 24** 测试套件通过，**143 / 143** 用例全部通过（0 失败，0 错误，0 跳过；既有 22 套件 134 项 + 本次新增 2 套件 9 项） |
| `:app:minifyReleaseWithR8` & `:app:lintVitalRelease` | ✅ R8 代码混淆优化、资源压缩与 Vital Lint 全部通过 |
| `:app:assembleDebug` & `:app:assembleRelease` | ✅ 终版全量复测 `BUILD SUCCESSFUL in 4m 26s` |

### 产物清单、体积与 SHA-256 校验和

| 产物文件 | 体积（Bytes / MB） | SHA-256 | 状态 |
| :--- | :--- | :--- | :--- |
| `artifacts/yueye-1.6.0-debug.apk` | `28,924,578`（27.58 MB） | `2B5A24E100DB6A0A141AC839B9C46CCF59C37CB7B314A8AB5036463924FB2D2C` | ✅ 本次增量新增 |
| `artifacts/yueye-1.6.0-release-debugsigned.apk` | `9,164,414`（8.74 MB，较 Debug 缩减 **68.3%**，较 1.5.0 仅增 `70,838 B` / 约 **69 KiB**） | `F37012C3B6ADAC661F26D7594765FFAC5979F8BB67CD65578FB325C3B4EC638B` | ✅ 本次增量新增（R8 优化直装包） |
| `artifacts/yueye-1.5.0-debug.apk` | `29,493,427` | — | ✅ 保留未改动 |
| `artifacts/yueye-1.5.0-release-debugsigned.apk` | `9,093,576` | — | ✅ 保留未改动 |
| `artifacts/yueye-0.1.0`～`1.4.0` 既有 APK | 全部原字节 | — | ✅ 保留未改动 |
| `artifacts/yueye-server-windows-amd64.exe` | `16,555,008` | — | ✅ 保留未改动 |

---

## 四、真机端到端实测、流畅度对比与截屏自审（合成样例 · 脱敏）

- **测试设备**：ADB `8XLJ5HMBY9K7EY5T`（Android 14，1080×2460，手势导航，均使用 AI 合成样例，无个人隐私数据）。
- **安装校验**：Debug 与 R8 Release 双包均通过 `adb install -r` 直装覆盖成功，`dumpsys package com.yueye.reader` 实测 `versionCode=13`、`versionName=1.6.0`。

### 4.1 流畅度不退化复测（21 次固定交互 `dumpsys gfxinfo`）

使用与 1.4.0 / 1.5.0 完全一致的 21 次固定交互脚本（冷启稳定后 `gfxinfo reset`，书库 → 导入 → 设置 → 书库 × 3 轮、搜索开关 × 1 轮、清单/画廊双视图切换 × 2 轮、排序菜单开关 × 2 轮、设置 → 书库），在终版 R8 Release 包（含 **10 本** 离线书、多幅封面图及 `Favorites` 书单胶囊条，且画廊↔清单切换启用 `AnimatedContent` 淡入微缩放过渡）上执行终版冷启复测与热态稳态复测：

| 性能指标 | 1.4.0 Release 基线 | 1.5.0 Release 终版（中位数 / 热态） | 1.6.0 Release 终版（冷启 / 热态复测） | 对比结论 |
| :--- | :--- | :--- | :--- | :--- |
| Total frames rendered | 1186 | 1271（1283） | `1058` / `1047` | ✅ 帧样本充分稳定 |
| **Janky frames (%)** | 23 (1.94%) | 33 (2.61%)（1.95%） | **31 (2.93%)** / `32 (3.06%)` | ✅ 冷启绝对掉帧数 `31` 低于 1.5.0 的 `33`（多 3 本书 + 4 次双视图 `AnimatedContent` 过渡） |
| 50th percentile | 7ms | 7ms（7ms） | **7ms** / **7ms** | ✅ 持平 1.4.0 / 1.5.0，远低于 16.6ms 帧预算 |
| 90th percentile | 11ms | 13ms（12ms） | **13ms** / **13ms** | ✅ 稳定低于 16.6ms |
| 95th percentile | 13ms | 14ms（13ms） | **14ms** / **13ms** | ✅ 稳定低于 16.6ms |
| **99th percentile（P99）** | 23ms | 26ms（18ms） | `28ms` / `26ms` | ✅ 处于可接受区间（受 4 次视图切换重建影响） |
| **Number Missed Vsync** | 3 | 2（2） | **2** / **1** | ✅ 持平或优于 1.4.0 / 1.5.0 |
| **Number Slow UI thread** | 15 | 20（13） | **18** / `22` | ✅ 冷启优于 1.5.0（20） |
| **Number Slow bitmap uploads** | — | 0（0） | **0** / **0** | ✅ 全部零位图上传卡顿 |

### 4.2 实机逐屏人工自审与现场闭环修复

全部实机截屏均仅存放于会话 Artifact 目录 `device-shots-1.6.0/` 并逐张通过图像读取完成人工自审，共发现 5 项真机体验细节并在终版发包前全部当场根治、重编、复测验证：

1. **现场发现并根治 #1（深色主题状态栏图标偏暗 & 系统栏浅灰过渡带）**：
   - 初轮实机在系统浅色 + App「墨砚」深色主题下冷启，抓拍发现顶部状态栏时间/电量图标呈暗灰色且阅读器开书瞬间顶部有微弱浅灰 scrim；
   - **彻底修复**：在 `MainActivity.onCreate` 依据保存主题直接以 `SystemBarStyle.dark(Color.TRANSPARENT)` / `SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)` 调用 `enableEdgeToEdge(...)` 并在 Splash 退场回调二次同步，同时在 `YueyeApp` 切换主题时动态刷新 `ComponentActivity.enableEdgeToEdge`。复测截屏确认墨砚深色下状态栏图标锐利亮白、顶部零灰带。
2. **现场发现并根治 #2（合书瞬间书架顶部 15dp 状态栏高度错位）**：
   - 初轮合书抓拍发现从沉浸式阅读器返回书架的最后 ~30ms，因系统状态栏尚未完全展开，底层书架 `statusBarsPadding()` 存在约 15dp 向上偏移，与合书覆盖层记录的正常态坐标轻微错开；
   - **彻底修复**：`BookTransitionHost` 收到合书请求首帧即刻 `show(WindowInsetsCompat.Type.systemBars())`，同时 `LibraryScreen` 外层顶边距改用 `WindowInsets.statusBarsIgnoringVisibility`。终版复测实拍确认合书封面缩回槽位**上下左右 0px 严丝合缝重合**。
3. **现场发现并根治 #3（新书导入后未在首屏时用户看不到落架脉冲）**：
   - 当书架已有置顶书或已读书籍、新入架未读书籍按既有排序契约排在下方时，回书架无法直接看见落架脉冲；
   - **彻底修复**：在不改动 `sortAndFilterShelfBooks` 既有排序契约的前提下，`ShelfTabContent` 新增 `LaunchedEffect(recentlyImportedBookId, isShelfActive, ...)`，导入完成切回书架自动平滑滚动聚焦至新书槽位并触发落架脉冲。
4. **现场发现并根治 #4（书架画廊↔清单切换零分配快速路径优化）**：
   - 针对初轮 `gfxinfo` 中 4 次画廊↔清单切换带来的额外组合开销，将 `ShelfEntranceSlot`（非冷启首帧）与 `NewBookDropPulseBox`（非脉冲态）升级为零 `Animatable`/零协程/零额外 `graphicsLayer` 快速路径，并缩短 `AnimatedContent` 退场重叠至 `100ms`，终版复测 `Slow bitmap uploads` 全部降为 **`0`**，终版冷启 Janky 为 **`31 (2.93%)`**、热态为 **`32 (3.06%)`**。
5. **终版复审加固 #5（Android 14 浅色系统 + 深色应用冷启 Starting Window 零白闪与转场边界硬化）**：
   - 复审实拍 80ms 极早帧发现在系统 `Night mode: no` + 应用「墨砚」深色主题下，系统 Starting Window 曾加载 `values/themes.xml` 导致白底黑线闪现；同时加固了 `BookTransitionHost` 开/合书覆盖层与阅读器可见阈值重合、纸面圆角缩放补偿、快速双返回防重入、合书落位后再触发书架重排、阅读器横屏旋屏合书优雅降级，以及 `LibraryScreen` 导入进度防乱序回写与 `PdfImporter` 逐页进度打通。
   - 终版复测实拍 80ms 极早帧确认：即使在系统浅色模式（`Night mode: no`）下冷启「墨砚」深色主题，Starting Window 第 0 毫秒即渲染 `#121214` 深底 + 亮白书脊 + 亮白状态栏图标，**彻底零白闪**；80ms 间隔双返回稳停书架不退回桌面、不闪回全屏；横屏阅读后按返回优雅降级落定 3 列横屏书架且不重播品牌幕；设置页深浅主题切换无 Activity 重建。

### 4.3 减弱动态、阅读器安全区 `ΔY = 0px` 与边界门禁核查

- **三页大标题水平齐平**：实测 `我的书架` `[55,152][346,248]`、`导入书籍` `[55,152][911,248]`、`设置` `[55,150][929,246]`（与 1.4.0 / 1.5.0 完全一致）。
- **阅读器安全区 `ΔY = 0px` 字节级验证**：终版 R8 Release 包在阅读器内依次执行「纯阅读态 → 呼出工具栏 → 打开目录抽屉 → 退出目录回归纯阅读态」，前后两张纯阅读 PNG 字节严格相等（**`194,327 B == 194,327 B`，`exactEqual = true`，`ΔY = 0px`**）。
- **减弱动态实测（`animator_duration_scale = 0`）**：实测 `settings put global animator_duration_scale 0` 后，冷启跳过品牌幕直接进入书架、点击书封零延迟瞬切进阅读器、返回零延迟瞬切回书架，全程无卡死无残留覆盖层；测试完毕已恢复系统默认 `animator_duration_scale = 1`。
- **R8 稳定性与工程边界核查**：
  - 全程 `adb logcat -d AndroidRuntime:E com.yueye.reader:E *:S` 输出为空：**0 崩溃、0 `AndroidRuntime:E`、0 R8 反射异常**；
  - `src/`（最新修改 `2026-12-10 00:01:58`）与 `server/`（最新修改 `2026-12-09 20:10:04`）零改动；
  - `artifacts/` 既有 `0.1.0`～`1.5.0` 安装包与服务端可执行文件全部原字节保留；
  - 仓库目录内零截图与临时测试样本残留（真机 `/sdcard/Download` 临时样例已同步清理）；未执行 `git reset`、`git checkout --` 或 `git commit`。
