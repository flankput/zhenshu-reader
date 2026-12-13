# 枕书（Zhenshu）1.3.0 Android 体验与性能专项验收报告

> **版本**：Android `1.3.0`（`versionCode = 10`、`versionName = "1.3.0"`）
> **专项定位**：彻底根治阅读器目录显隐上下波动与退出上移（四态 `ΔY = 0px`）；全链路消除主页面点击与切换 Tab 卡顿（P99 帧耗时由 `133ms` 降至 `22ms` / 最终包复测 `24ms`，下降 `83.5%` / `82.0%`）；引入 R8 字节码/资源优化直装包（较 Debug 体积缩减 `69.0%`）。
> **隐私与范围声明**：本报告仅记录脱敏后的工程改造、自动化单测、构建产物及合成测试样例的量化真机实测数据，不含任何个人隐私信息或仓库内截图文件；`src/`（Web 前端）、`server/` 与 `artifacts/` 既有产物均保持原样未修改。

---

## 一、改动文件清单与定稿方案对照

| 文件路径 | 改动性质 | 核心改造内容 |
| :--- | :--- | :--- |
| `android/app/build.gradle.kts` | 修改 | 版本升至 `versionCode = 10`、`versionName = "1.3.0"`；`release` 构建开启 `isMinifyEnabled = true`、`isShrinkResources = true`，使用 `debug` 签名配置与 `proguard-rules.pro` 输出可同包名直装覆盖的 R8 优化包。 |
| `android/app/proguard-rules.pro` | 新增 | 为 `com.tom_roush.pdfbox.**` / `fontbox` / `harmony`、Coil + AndroidSVG、Kotlin 元数据以及应用主题/书库/同步枚举与模型配置 R8 保护规则，保障 PDF / DOCX / ZIP / 同步 / 主题引擎全链路零反射异常。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt` | 修改 | ① 新增四边全覆盖的 `StableReaderSafeInsets`、`resolveStableEdgeInsetPx(...)` 与 `rememberStableReaderSafeInsets()`：基于 `WindowInsets.statusBarsIgnoringVisibility`、`navigationBarsIgnoringVisibility` 与 `displayCutout`，按屏幕方向、物理旋转角（`ROTATION_0/90/180/270`）与 `LayoutDirection` 锁存非零系统栏高度作为 ROM 兜底（无组合期快照状态写入，允许 3 键↔手势导航收缩更新），统一替换正文外层 `Column`、顶栏 `Row`、底部悬浮 Dock `Column` 与 `syncToast` 的四边系统栏/挖孔 padding；② 为 `ModalDrawerSheet` 显式传入 `windowInsets = WindowInsets(0, 0, 0, 0)`、按 `drawerWidth + safeInsets.start` 适配横屏左侧挖孔并下发 `safeTopPadding/safeBottomPadding/safeStartPadding`；③ 抽出纯函数 `shouldHideReaderSystemBars(...)` 并新增 `pendingDrawerOpen` 与防连点重入的 `openCatalogDrawer()`，综合判断 `drawerState.currentValue`、`drawerState.targetValue` 与 `pendingDrawerOpen`，彻底消除点击目录瞬间“先藏后显”闪烁；④ 复用父级缓存的 `colors` 与 `bodyStyle` 传入 `ReaderBlock`，底部常驻信息栏 `footerAlpha` 改为绘制层延迟读取；⑤ 将两个设置/外观 `ModalBottomSheet` 内的 `SideEffect` 改为 `LaunchedEffect`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderDrawerAndGallery.kt` | 修改 | `ReaderCatalogGalleryDrawerContent` 接收并应用 `safeTopPadding` / `safeBottomPadding` / `safeStartPadding` 替代原 `.statusBarsPadding().navigationBarsPadding()`，确保目录抽屉在系统栏显隐切换与横屏左侧挖孔场景下 0 像素抖动且不被遮挡。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderSettings.kt` | 修改 | 新增基于 `derivedStateOf` 的 `cachedUiPalette`、`cachedReaderPalette` 与 `cachedBodyStyle`；`palette(forReader)` 与 `bodyStyle()` 直接返回缓存结果，消除重组期间重复正则解析、`pow(2.4)` 亮度计算与字符串格式化开销。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt` | 修改 | ① `readerBookId` 改为 `rememberSaveable`，修复阅读中旋屏重建 Activity 退回书库的问题；② 顶层 `remember(context)` 读取系统动画开关并结合 `LocalLifecycleOwner` 在 `ON_RESUME` 刷新，通过 `LocalAnimationsEnabled` 全应用分发（0 子组件 Binder IPC 且支持运行期动态切换系统「移除动画」）；③ 将顶层系统栏明暗适配由每次重组执行的 `SideEffect` 改为 `LaunchedEffect(activePalette.isDark, view)`；④ 对 `colorScheme`、`shapes`、`styleState` 全部施加 `remember` 缓存。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/AppIconsAndButtons.kt` | 修改 | ① 定义 `LocalAnimationsEnabled = staticCompositionLocalOf { true }`，`rememberAnimationsEnabled()` 直接读取组合本地值（0 次子组件 Binder IPC）；② 移除 `Modifier.composed {}`，以 `ModifierNodeElement` + `LayoutModifierNode` (`placeWithLayer`) 重写 `pressDamping`，在绘制/图层阶段读取 `Animatable`（0 重组、0 Re-layout，附带 `isAttached` 防护与 `onAttach` 缩放复位），弹簧调优为 `dampingRatio = 0.78f, stiffness = 780f`；③ `AppIcon` 仅对 14 枚支持激活微动效的 Token 创建 `animateFloatAsState`（静态图标 0 动画开销），动效进度在 `graphicsLayer { ... }` 延迟读取（0 重组）；④ `SettingsSliderIcon` 改为 `progressProvider: () -> Float`，在 `Canvas` 绘制阶段读取（0 重组）。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt` | 修改 | ① 新增 `KeepAliveTabHost`（基于 `visitedTabs = remember { mutableStateOf(setOf(tab)) }` 懒创建 + 自定义 `Layout` 仅 `measure/place` 活跃页，兼容旋屏恢复当前 Tab 无白屏闪烁），切 Tab 几乎瞬切且保留各页滚动位置，非活跃页跳过绘制并彻底移出触摸/辅助功能/UIAutomator 树；② 将书库页拆为独立 `ShelfTabContent`，下沉 `query` / `searchOpen` / `recentFirst` / `sortExpanded` 并用 `remember` 缓存 `filtered` 与 `recent`，点击搜索/排序/视图切换不再波及外层与底栏；③ 重构 `FloatingCapsuleNavBar`，移除 `BoxWithConstraints` 与 `animateDpAsState + offset`，改为 `animateFloatAsState`（`dampingRatio = 0.78f, stiffness = 560f`）+ `fillMaxWidth(1f / tabs.size).graphicsLayer { translationX = indicatorProgressState.value * size.width }`（0 重组、0 Re-layout）；④ `BookCover` 与 `BookSpineThumb` 缓存 `File(book.dir, cover)`；⑤ `SettingsScreen` 接入 `appearanceStudioItems` 恢复懒加载，并将两处版本文案同步更新为 `v1.3.0` 与 `枕书（Zhenshu） 1.3.0`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/AppearanceStudio.kt` | 修改 | 抽出 `@Stable class AppearanceStudioState`、`rememberAppearanceStudioState`、`AppearanceSaveThemeDialog` 与 `LazyListScope.appearanceStudioItems(...)`，将设置页外观工作室拆为独立懒加载 item（实时预览、核心主题、图标/按键风格、高级折叠入口及展开后的 5 个子区）；保留 `AppearanceStudioContent` 供阅读器 `ModalBottomSheet` 复用；为 `ThemePresetTile`、`ReaderQuickThemeStrip`、快捷色块与自定义槽位的 `hexToComposeColor` 全部补齐 `remember` 缓存。 |
| `android/app/src/test/kotlin/com/yueye/reader/ui/ReaderNavigationTest.kt` | 修改 | 新增 `shouldHideReaderSystemBars` 10 态完整矩阵测试及 `resolveStableEdgeInsetPx` 边界测试（覆盖 ROM 归零兜底、挖孔优先、三键→手势导航收缩更新与横屏挖孔侧保护）。 |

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
| `:app:compileDebugKotlin` & `:app:compileReleaseKotlin` | ✅ 0 错误编译通过 |
| `:app:testDebugUnitTest` | ✅ **17 / 17** 测试套件通过，**107 / 107** 用例全部通过（0 失败，0 错误，0 跳过） |
| `:app:minifyReleaseWithR8` & `:app:lintVitalRelease` | ✅ R8 字节码混淆、资源压缩与 Vital Lint 全部通过 |
| `:app:assembleDebug` & `:app:assembleRelease` | ✅ 双包构建成功（`BUILD SUCCESSFUL in 2m 46s`） |

### 产物清单、体积与校验和

| 产物文件 | 体积（Bytes / MB） | SHA-256 | 状态 |
| :--- | :--- | :--- | :--- |
| `artifacts/yueye-1.3.0-debug.apk` | `28,913,788`（27.57 MB） | `5935A9E6A9B7CB69960813E87BDD8655B9FAE2DB57295C47797FD7246A7C1FFB` | ✅ 本次增量新增 |
| `artifacts/yueye-1.3.0-release-debugsigned.apk` | `8,962,240`（8.55 MB，较 Debug 缩减 **69.0%**） | `8199D25970F684AEEB177AB29135F3B05B36880303DBC4975DBA4F34FA7B9C80` | ✅ 本次增量新增（R8 优化直装包） |
| `artifacts/yueye-1.2.0-debug.apk` | `28,850,833` | — | ✅ 保留未改动 |
| `artifacts/yueye-1.1.0-debug.apk` | `28,717,983` | — | ✅ 保留未改动 |
| `artifacts/yueye-1.0.1-debug.apk` | `27,902,411` | — | ✅ 保留未改动 |
| `artifacts/yueye-server-windows-amd64.exe` | `16,555,008` | — | ✅ 保留未改动 |

---

## 三、真机量化对比验收（合成样例 · 脱敏）

- **测试设备**：ADB `8XLJ5HMBY9K7EY5T`（型号 `22041216C` / `xaga`，Android 14 SDK 34，1080×2460，手势导航）。
- **版本核验**：`1.3.0-debug` 与 `1.3.0-release-debugsigned` 均通过 `adb install -r` 同包名直装覆盖成功，`dumpsys package com.yueye.reader` 实测 `versionCode=10`、`versionName=1.3.0`。

### 3.1 主页面交互卡顿量化对比（`dumpsys gfxinfo`）

使用完全一致的 21 次固定交互脚本（冷启稳定后执行 `gfxinfo reset`，随后连续执行：书库 → 导入 → 设置 → 书库 × 3 轮、搜索栏开关、清单/画廊视图切换 × 2 轮、排序菜单开关 × 2 轮、设置 → 书库）：

| 性能指标 | 1.2.0 Debug（修复前基线） | 1.3.0 Debug | 1.3.0 Release（R8 优化） | 1.2.0 → 1.3.0 R8 改善幅度 |
| :--- | :--- | :--- | :--- | :--- |
| Total frames rendered | 1522 | 1290 | 1305 | -14.3%（消除冗余重组渲染帧） |
| **Janky frames (%)** | **54 (3.55%)** | 48 (3.72%) | **33 (2.53%)** | **-28.7%（掉帧数 -21）** |
| 50th percentile | 6ms | 6ms | 6ms | 持平（流畅基准） |
| 90th percentile | 11ms | 12ms | 12ms | 持平（稳定低于 16.6ms） |
| 95th percentile | 14ms | 14ms | 14ms | 持平 |
| **99th percentile（P99 卡顿尖刺）** | **133ms** | **53ms**（-60.2%） | **22ms** | **-83.5%（-111ms，百毫秒级尖刺彻底消除）** |
| **Number Missed Vsync** | **20** | **9**（-55.0%） | **5** | **-75.0%** |
| **Number Slow UI thread** | **51** | **43**（-15.7%） | **20** | **-60.8%** |

> **KeepAliveTabHost 双向保活与隔离实测**（1.3.0 R8 优化包实机 `uiautomator dump`）：
> - **书库页滚动保活（画廊视图 · 含三页多跳链路）**：在 6 本合成书架画廊视图中，由顶部（首行书卡 `星海纪元` 位于 `[55,1534][518,1613]`）向下滚动 `1262px`（锚点 `星海纪元` `[55,272][518,351]`，28 节点）切至设置页再切回书库，以及复测向下滚动 `1394px`（锚点 `星海纪元` `[55,140][518,219]`、`qa-130-sample` `[562,140][1025,219]`、`云端纪事` `[55,1081][518,1160]`、`pdf-20-chapters` `[55,2022][518,2101]`，27 节点）连续执行 `书库 → 设置 → 导入 → 书库` 三页多跳，设置页与导入页书库非活跃节点泄漏数均为 **0**，切回书库页后全部可见节点 `bounds` 逐项完全一致（`diffCount = 0`、`ΔX = 0px`、`ΔY = 0px`，**0px 滚动位置漂移**）。
> - **书库页清单视图 + 搜索展开态非零滚动保活**：画廊与清单视图共用 `ShelfTabContent` 内同一 `LazyVerticalGrid(state = gridState)`；在清单视图下展开搜索栏使内容超出一屏，向下滚动 `129px`（标题锚点 `y1: 229 → 100`），切至设置页核查书库非活跃节点泄漏数 = **0**，再切回书库页后全部 37 个可见节点 `bounds` 零差异（`diffCount = 0`、`ΔX = 0px`、`ΔY = 0px`），且搜索栏保持展开态。
> - **设置页滚动保活**：在设置页展开「高级外观定制」并滚动至某锚点（`y1 = 562, y2 = 641`），切回书库页后执行 `uiautomator dump` 核查：非活跃设置页节点泄漏数 = **0**；再切回设置页后，该锚点坐标仍精确保持在 `y1 = 562, y2 = 641`（**0px 滚动位置漂移**）。

### 3.2 阅读器目录四态零位移量化对比（`uiautomator dump`）

| 版本与模式 | 监测节点 | 纯阅读态（`y1..y2`） | 呼出工具栏态（`y1..y2`） | 打开目录态 | 退出目录态（`y1..y2`） | 最大垂直位移 `ΔY` |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **1.2.0 基线（分页模式）** | 正文首段 | `186..360`（章题 `50..136` 侵入顶栏安全区） | `286..460` | 抽屉覆层显示 | `186..360` | **+100px / -100px（明显上下跳动）** |
| **1.3.0 Debug（分页模式）** | 章题 / 正文首段 | 章题 `150..236` · 正文 `286..460` | 正文 `286..460` | 抽屉覆层（右侧正文与底栏像素零位移） | 章题 `150..236` · 正文 `286..460` | **0px ✅** |
| **1.3.0 Debug（分页模式）** | 底部常驻信息栏 | `2380..2458` | 淡出保留 `30dp` 占位 | 右侧百分比 `2380..2458` | `2380..2458` | **0px ✅** |
| **1.3.0 Release R8（分页模式）** | 章题 / 正文首段 / 信息栏 | `150..236` / `286..460` / `2380..2458` | 正文 `286..460` | 右侧正文与底栏像素零位移 | `150..236` / `286..460` / `2380..2458` | **0px ✅** |
| **1.3.0 Release R8（滚动模式）** | 第 2 章标题 / 正文首段 / 信息栏 | `709..795` / `856..1030` / `2380..2458` | `709..795` / `856..1030` | 右侧正文与底栏像素零位移 | `709..795` / `856..1030` / `2380..2458` | **0px ✅** |
| **1.3.0 Release R8（横屏 `ROTATION_90` 分页）** | 章题 / 正文首段 / 抽屉 / 信息栏 | `x=161..2399, y=150..236 / 286..360`（避让左侧 100px 挖孔） | 正文 `x=161..2399, y=286..360` | 抽屉宽 `980px`（`x=144` 起避让左侧挖孔），右侧正文零位移 | `x=161..2399, y=150..236 / 286..360` | **`ΔX = 0px, ΔY = 0px` ✅** |

> 复测确认：分页、滚动及横屏 `ROTATION_90` 模式下，「纯阅读态」与「退出目录态」实机截屏文件字节完全一致（竖屏分页：`63,471 B == 63,471 B`；竖屏滚动：`173,962 B == 173,962 B`；横屏分页：`66,332 B == 66,332 B`）；阅读中竖→横→竖旋转始终保持当前书籍不退出，设置页旋屏即时恢复不闪烁。复测 1.3.0 R8 最终包 21 次交互 `gfxinfo`：`Total=1230`、`Janky=36 (2.93%)`、`P99=24ms`（-82.0%）、`Missed Vsync=3`（-85.0%）、`Slow UI thread=17`（-66.7%）。

---

## 四、实机截屏自审与 R8 稳定性核查

1. **实机截屏逐张自审**（全部临时截图存于会话 Artifact 目录，仓库内 0 残留）：
   - **书库首页**：1.2.0 素白极简画廊视觉完整保留，底部悬浮胶囊导航栏、`书库` 炭黑激活胶囊、`设置` 镂空滑块图标与画廊/清单切换器清晰端正，无裁切无重叠。
   - **设置页（首屏 / 展开高级外观 / 底部）**：右上角 `v1.3.0` 与底部 `枕书（Zhenshu） 1.3.0 · 包名 com.yueye.reader` 准确展示；展开「高级外观定制」后 4 套氛围主题、6 槽位方案管理、12 色块、3 路渐变 HSV 取色器与 WCAG 对比度徽章（`19.2:1 · AAA 极佳`）在 R8 优化包下渲染与交互均正常。
   - **阅读器四态（分页 + 滚动）**：纯阅读态章题稳定位于状态栏/挖孔安全区下方（不再上顶侵入），工具栏与目录抽屉开关全过程正文和底部常驻信息栏严丝合缝零跳动，抽屉顶部和底部安全区对齐端正。
2. **R8 稳定性、多格式实机导入与 `logcat` 核查**：
   - 在 R8 优化直装包（`isMinifyEnabled = true` + `isShrinkResources = true`）下实机导入扫描 PDF（`scan-image-only.pdf`）、21 章文字排版 PDF（`pdf-20-chapters.pdf`）、含内嵌 PNG 的原生 DOCX（`qa-130-sample.docx`）与图文 Markdown ZIP（`illustrated-book.zip`）并打开阅读，全部成功解析渲染；APK 内 112 项 PDFBox/FontBox 资源资产完整保留；
   - 实机测试运行期动态切换系统无障碍「移除动画」（`animator_duration_scale = 0 ↔ 1`）并切回前台，`ON_RESUME` 刷新生效无异常；
   - 全流程检查应用进程 PID 与 `AndroidRuntime:E` 日志：**0 崩溃**、**0 `ClassNotFoundException`**、**0 `NoSuchMethodError`**、**0 `VerifyError`**。
3. **边界约束复查**：
   - 核对 `src/`（Web 前端）与 `server/` 目录文件修改时间均停留在 1.3.0 改造前（最近修改时间 `2026-12-10 00:01`，属既有工作区未提交增量），1.3.0 阶段未修改任何前端或服务端业务代码；
   - 未执行任何 `git reset`、`git checkout --` 或 `git commit`；
   - `artifacts/` 下既有 `1.0.1` / `1.1.0` / `1.2.0` 与 Windows 服务端产物均完好无损。
