# 枕书（Zhenshu）1.4.0 Android 极简视觉与信息降噪专项验收报告

> **版本**：Android `1.4.0`（`versionCode = 11`、`versionName = "1.4.0"`）
> **专项定位**：严格按已批准的「枕书 Android 1.4.0 极简视觉与信息降噪定稿方案」落地底部紧凑纯图标胶囊导航、三页顶部大标题水平齐平、导入页 Apple 设置风格分组卡片与 `?` 帮助弹窗收纳、设置页「电脑书库同步」默认折叠与未登录跨页自动展开联动、全局静态冗余小字清理；并完成深色/羊皮纸/双色柔光/书卷方正/圆润胶囊多主题与特大系统字号（`font_scale = 1.4`）实机复审修复，同时保证 1.3.0 性能架构与既有功能 100% 零退化（R8 包 21 次交互掉帧率 `1.94%`、P99 `23ms`、阅读器目录四态 `ΔY = 0px`）。
> **隐私与范围声明**：本报告仅记录脱敏后的工程改造、自动化单测、构建产物及合成测试样例的量化真机实测数据，不含任何个人隐私信息或仓库内截图文件（所有临时截屏均仅存放于当前会话 Artifact 目录）；`src/`（Web 前端）、`server/` 与 `artifacts/` 既有产物均保持原样未修改。

---

## 一、改动文件清单

| 文件路径 | 改动性质 | 核心改造内容 |
| :--- | :--- | :--- |
| `android/app/build.gradle.kts` | 修改 | 版本升至 `versionCode = 11`、`versionName = "1.4.0"`，完整保留 Debug + R8 Release（`isMinifyEnabled = true`、`isShrinkResources = true`、`debug` 签名）双构建配置。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/AppIconsAndButtons.kt` | 修改 | 在 `AppIconToken` 新增静态图标 `HELP`（不纳入 `supportsActiveMotion()`，零额外动画开销），在 `vectorFor` 中映射至 `Icons.AutoMirrored.Rounded.HelpOutline` / `Icons.AutoMirrored.Outlined.HelpOutline`；新增 `appSwitchColors` 统一开关配色辅助函数，消除默认 M3 浅紫未选滑轨与低对比度关闭态圆点；将 `supportsActiveMotion()` 调整为 `internal` 以便单测直验。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt` | 修改 | ① **底部悬浮胶囊导航栏（`FloatingCapsuleNavBar`）**：去除三项文字标签与 `Spacer`，外框收窄为 `204.dp × 54.dp` 精致短药丸，图标放大至 `21.dp`，完整保留 `graphicsLayer` 零重组弹簧滑块与 `pressDamping`，通过 `Modifier.selectable(role = Role.Tab)` + `contentDescription = "书库" / "导入" / "设置"` 保持无障碍与 UIAutomator 可定位语义；② **书库页顶部减法（`ShelfTabContent`）**：移除 `shelf-brand`（「枕书 ZHENSHU」），`contentPadding.top` 调至 `18.dp` 且移除 `shelf-title` 上方多余 `4.dp`，使书库/导入/设置三页大标题严格水平齐平；③ **导入页极简分组重构（`ImportScreen`）**：`contentPadding.top = 18.dp`，去除副标题并在标题右侧新增 `?` 帮助按钮弹出「导入说明」`AlertDialog`（`containerColor = colors.surface` 消除深色主题紫偏，收纳多选归类、格式体积限制与 SAF 说明）；电脑书库卡压缩为单行（`CLOUD_DOWNLOAD` + 标题 + `已连接`/`未登录` 不折行状态词 + `CHEVRON_RIGHT`）；本机 4 项合并为 1 张与同页卡片色调统一的 `colors.surface` Apple 风格分组卡片（`ImportGroupRow`，热区 `≥ 54.dp`，按图标风格自动对齐 `52.dp`/`54.dp` 缩进分割线，去除 `（可多选）` 与静态小字）；PDF 开关卡压缩为整行可点击 `toggleable(Role.Switch)` 单行卡并应用 `appSwitchColors`；移除页底长段文字；④ **设置页降噪与跨页联动（`SettingsScreen` & `LibraryScreen`）**：`contentPadding.top = 18.dp`，版本文案同步为 `v1.4.0` 与 `枕书（Zhenshu） 1.4.0`；「电脑书库同步」改为与「高级外观定制」一致的单行折叠入口卡（默认收起 + `AnimatedVisibility` 展开登录表单/已连接信息与动态反馈，收起态存在后台同步报错时显示单行错误提示）；`syncSectionLazyIndex(advancedOpen)` 改由 `APPEARANCE_STUDIO_BASE_ITEM_COUNT` / `APPEARANCE_STUDIO_ADVANCED_ITEM_COUNT` 共享常量计算，从导入页未登录态点击电脑书库导入时自动切至设置页、自动展开同步卡片并滚动至可视区；移除阅读排版 4 项开关与本地数据下方静态说明小字，4 项开关支持整行 `toggleable` 并使用 `appSwitchColors`；⑤ **Snackbar 体验修复**：修复深色 `Snackbar` 内「知道了」按钮对比度（使用 `inverseOnSurface`），并增加 3.5 秒自动消失与登录成功自动清除机制，避免提示条跨页长期滞留。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/DriveBrowser.kt` | 修改 | 将 `DriveImportSection` 压缩为与本机导入一致的单行入口卡（`AppIconToken.FOLDER` + `"Google Drive / 系统文件夹"` + `CHEVRON_RIGHT`，点击热区 `≥ 54.dp`，标题支持大字号下最多 2 行自然折行防截断），移除两段长说明文字与重复副标题行，仅在导入中/有状态结果时动态展示 `LinearProgressIndicator` 与状态文案。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/AppearanceStudio.kt` | 修改 | ① 收紧 `LiveReadingPreviewCard`：移除 `"实时外观预览"` 标签，将 `"山水清音集 · 第一章"` 与对比度徽章（`AAA 19.2:1`，强制单行不折行）合并为同一顶行，内边距由 `16.dp` 调至 `13.dp`、内间距由 `10.dp` 调至 `8.dp`；② 清理 5 处外观分区静态小字（`AppearanceCoreThemesSection`、`AppearanceAdvancedToggleCard`、`AppearanceCustomSlotsSection`、`AppearanceColorPickerSection`、`AppearanceTextureSection`），`手动微调正文字色` 动态值精简为 `自动` / 色值，完整保留 WCAG 警告徽章与「一键优化」按钮；③ 导出 `APPEARANCE_STUDIO_BASE_ITEM_COUNT` 与 `APPEARANCE_STUDIO_ADVANCED_ITEM_COUNT` 常量消除滚动索引魔法数，`FilterChip` 改为 `heightIn(min = 40.dp)` 适配大字号，同步开关接入 `appSwitchColors` 与整行 `toggleable`。 |
| `android/app/src/test/kotlin/com/yueye/reader/ui/ReaderNavigationTest.kt` | 修改 | 新增 `APPEARANCE_STUDIO_BASE_ITEM_COUNT` / `APPEARANCE_STUDIO_ADVANCED_ITEM_COUNT`、`syncSectionLazyIndex` 在高级外观收起（`6`）/ 展开（`11`）双态下的映射测试，以及 `AppIconToken.HELP` 枚举与 `!supportsActiveMotion()` 静态无动画校验。 |

---

## 二、定稿方案逐条核对表

| 编号 | 定稿要求 | 实测验收结果 |
| :--- | :--- | :--- |
| 1 | 版本号同步更新为 `1.4.0`（`versionCode = 11`），设置页顶/底文案同步 | ✅ `dumpsys package` 实测 `versionCode=11, versionName=1.4.0`；设置页顶栏 `v1.4.0`、页底 `枕书（Zhenshu） 1.4.0` |
| 2 | 底部胶囊导航改为三纯图标短药丸（`204.dp × 54.dp`，图标 `21.dp`），保留零重组滑块与无障碍语义 | ✅ 实测 3 格 bounds 为 `[274,2287][451,2419]`、`[451,2287][629,2419]`、`[629,2287][807,2419]`（单格约 `64.4dp × 48dp`），`content-desc` 与 `selected`/`Role.Tab` 语义完整 |
| 3 | 书库页移除「枕书 ZHENSHU」，三页顶部大标题水平齐平（`top = 18.dp`） | ✅ UIAutomator 实测三页大标题像素坐标完全一致：`我的书架`、`导入书籍`、`设置` 均为 `y1 = 150, y2 = 249`（`ΔY = 0px`） |
| 4 | 导入页右上角 `?` 弹窗收纳全部说明，电脑书库单行，本机 4 项合并为 1 张分组白卡，PDF 开关单行，Drive 单行 | ✅ 实机截屏确认整页一屏清爽呈现，无 `（可多选）` 与页底长段文字；点击 `?` 正常弹出 3 分段「导入说明」弹窗 |
| 5 | 设置页「电脑书库同步」默认折叠，未登录态从导入页点击自动跳转设置页、自动展开并滚动至可视区 | ✅ 实测**热态切换**、**冷启动首次访问**及**高级外观已展开（`advancedOpen = true`，索引 `11`）**三条链路均自动切 Tab、自动展开同步卡并滚动至可视区，登录表单完整可视，且 Snackbar 在 3.5 秒后自动消失不滞留 |
| 6 | 设置页实时外观预览卡收紧、外观分区与阅读排版 4 个开关、本地数据全面清理静态冗余小字 | ✅ 实机截屏逐屏确认设置页首屏、高级外观展开态、阅读排版底部与阅读器外观 Sheet 均零冗余小字，WCAG 徽章与动态状态完整保留 |
| 7 | 1.3.0 性能架构、阅读器目录零位移与全部既有外观/书库能力零退化 | ✅ 21 次固定交互 `gfxinfo` 优于 1.3.0 基线；阅读器纯阅读↔目录退出截屏字节 100% 一致（`ΔY = 0px`） |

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
| `:app:compileDebugKotlin` & `:app:compileReleaseKotlin` | ✅ 0 错误编译通过 |
| `:app:testDebugUnitTest` | ✅ **17 / 17** 测试套件通过，**108 / 108** 用例全部通过（0 失败，0 错误，0 跳过） |
| `:app:minifyReleaseWithR8` & `:app:lintVitalRelease` | ✅ R8 字节码混淆、资源压缩与 Vital Lint 全部通过 |
| `:app:assembleDebug` & `:app:assembleRelease` | ✅ 双包构建成功（`BUILD SUCCESSFUL in 2m 47s`） |

### 产物清单、体积与 SHA-256 校验和

| 产物文件 | 体积（Bytes / MB） | SHA-256 | 状态 |
| :--- | :--- | :--- | :--- |
| `artifacts/yueye-1.4.0-debug.apk` | `28,917,251`（27.58 MB） | `1D3CF527ED2BC48CEEB9B27166B5E2149B188CA7991C539F009904718FCDBE8F` | ✅ 本次增量新增 |
| `artifacts/yueye-1.4.0-release-debugsigned.apk` | `8,962,240`（8.55 MB，较 Debug 缩减 **69.0%**） | `DE0825A160ED94839BA56D2E2895B1B781FFA7E631392D4A1D5E85F12CD0615F` | ✅ 本次增量新增（R8 优化直装包） |
| `artifacts/yueye-1.3.0-debug.apk` | `28,913,788` | — | ✅ 保留未改动 |
| `artifacts/yueye-1.3.0-release-debugsigned.apk` | `8,962,240` | — | ✅ 保留未改动 |
| `artifacts/yueye-1.2.0-debug.apk` | `28,850,833` | — | ✅ 保留未改动 |
| `artifacts/yueye-1.1.0-debug.apk` | `28,717,983` | — | ✅ 保留未改动 |
| `artifacts/yueye-1.0.1-debug.apk` | `27,902,411` | — | ✅ 保留未改动 |
| `artifacts/yueye-server-windows-amd64.exe` | `16,555,008` | — | ✅ 保留未改动 |

---

## 四、真机实测、流畅度对比与逐屏视觉自审（合成样例 · 脱敏）

- **测试设备**：ADB `8XLJ5HMBY9K7EY5T`（Android 14，1080×2460，手势导航，均使用 AI 合成测试书架数据，无个人隐私信息）。
- **双包安装验证**：`yueye-1.4.0-debug.apk` 与 `yueye-1.4.0-release-debugsigned.apk` 均通过 `adb install -r` 同包名直装覆盖成功，`dumpsys package com.yueye.reader` 实测 `versionCode=11`、`versionName=1.4.0`。

### 4.1 流畅度不退化复测（21 次固定交互 `dumpsys gfxinfo`）

使用与 1.3.0 完全一致的 21 次固定交互脚本（冷启稳定后 `gfxinfo reset`，依次执行：书库 → 导入 → 设置 → 书库 × 3 轮、搜索开关 × 1 轮、清单/画廊双视图切换 × 2 轮、排序菜单开关 × 2 轮、设置 → 书库）：

| 性能指标 | 1.2.0 Debug 基线 | 1.3.0 Release（首测 / 终测） | 1.4.0 Release（R8 优化） | 对比 1.3.0 结论 |
| :--- | :--- | :--- | :--- | :--- |
| Total frames rendered | 1522 | 1305 / 1230 | **1186** | ✅ 持平略优 |
| **Janky frames (%)** | 54 (3.55%) | 33 (2.53%) / 36 (2.93%) | **23 (1.94%)** | ✅ 优于基线（无退化） |
| 50th percentile | 6ms | 6ms | **7ms** | ✅ 远低于 16.6ms 帧预算 |
| 90th percentile | 11ms | 12ms | **11ms** | ✅ 稳定低于 16.6ms |
| 95th percentile | 14ms | 14ms | **13ms** | ✅ 稳定低于 16.6ms |
| **99th percentile（P99）** | 133ms | 22ms / 24ms | **23ms** | ✅ 持平基线（较 1.2.0 降 **82.7%**） |
| **Number Missed Vsync** | 20 | 5 / 3 | **3** | ✅ 持平基线 |
| **Number Slow UI thread** | 51 | 20 / 17 | **15** | ✅ 优于基线 |

### 4.2 实机逐屏截屏人工自审结论

全部 14 张实机截屏均保存于当前会话 Artifact 目录（`device-shots-1.4.0/`）并逐张打开图像完成人工复核，仓库内零截屏文件残留：

1. **书库页（画廊视图 + 清单视图）**：左上角「枕书 ZHENSHU」已彻底移除，「我的书架 · 6 本」顶部留白舒展，右侧搜索/排序/双视图切换器垂直居中；底部居中短药丸（`204dp × 54dp`）三纯图标比例精炼，选中态炭黑胶囊与镂空设置滑块清晰端正。
2. **导入页（已连接态 + 未登录态 + `?` 导入说明弹窗态）**：顶栏「导入书籍」与右侧 `?` 按钮视觉轻盈；电脑书库卡单行紧凑并按登录态准确区分 `已连接` / `未登录`；本机 4 项合并为 1 张带缩进细分割线的分组白卡，PDF 开关卡与 Google Drive 入口卡均为干净单行；点击 `?` 弹出的「导入说明」弹窗三段信息清晰无裁切。
3. **跨页自动展开联动与 Snackbar 修复**：在未登录态（含冷启动首次未访问设置页场景）点击「从我的电脑书库导入」，准确自动切换至设置页、自动展开「电脑书库同步」并滚动至顶部可视区；初轮截屏自审发现素白主题下深色 Snackbar 内「知道了」按钮对比度偏低，已当场修正为 `inverseOnSurface` 高对比度白字并重编双包复测通过。
4. **设置页（首屏默认态 + 展开同步态 + 展开高级外观态 + 底部排版与本地数据态）**：顶部实时预览卡已合并章题与 `AAA 19.2:1` 徽章为单行并收紧内边距；「高级外观定制」与「电脑书库同步」样式完全统一，展开/收起流畅；展开高级外观后自定义方案、自由背景色、手动正文字色（`自动`）、4 张纸纹卡均清爽无冗余描述；底部 4 项阅读开关与本地数据单行工整，页底版本 `枕书（Zhenshu） 1.4.0` 清晰无遮挡。
5. **阅读器防退化抽检**：进书呼出「外观与自由配色」Sheet 同步享受极简降噪效果；验证纯阅读态 → 工具栏态 → 目录抽屉态 → 退出目录态，插图节点 `[61,919][1019,1558]` 与底部信息栏 `[169,2380][920,2458]` 全程 **`ΔY = 0px`**，前后纯阅读截屏字节完全一致（`2,638,217 B == 2,638,217 B`）。
6. **多主题风格、大字号与复审专项修复**：
   - 在真机补测**墨砚 + 双色柔光 + 书卷方正**、**极夜黑 + 双色柔光 + 圆润胶囊**、**羊皮纸 + 清雅线框 + 现代圆角**与系统大字号（`font_scale = 1.4`）四组极端组合；
   - 发现并修复：① 导入页本机 4 项分组卡底色误用 `colors.background` 导致在墨砚/极夜黑/羊皮纸下塌陷割裂，统一为 `colors.surface` 并按 `TWOTONE` 动态对齐分割线缩进；② 未选中 `Switch` 沿用 M3 默认浅紫滑轨与 `outline=line` 导致关闭态圆点几乎不可见，新增 `appSwitchColors` 彻底恢复四主题高对比度单色质感；③ 深色主题下「导入说明」`AlertDialog` 带 M3 紫偏，显式绑定 `containerColor = colors.surface`；④ `font_scale = 1.4` 下 `Google Drive / 系统文件夹` 单行截断为 `系统文...`，放宽为 `maxLines = 2` 并加固状态词单行不折行；⑤ Snackbar 增加 3.5s 自动消失，并实机验证 `advancedOpen = true` 时的跨页联动滚动定位准确无误。
7. **R8 稳定性与边界核查**：
   - 全流程监控应用进程 PID 与 `logcat`：**0 崩溃**、**0 `AndroidRuntime:E`**、**0 R8 反射异常（`ClassNotFoundException` / `NoSuchMethodError` / `VerifyError`）**；
   - `src/`（最近修改 `2026-12-10 00:01`）与 `server/`（最近修改 `2026-12-09 20:10`）100% 未改动；
   - `artifacts/` 下既有 `1.0.1` / `1.1.0` / `1.2.0` / `1.3.0` 与服务端程序完好无损；未执行 `git reset`、`git checkout --` 或 `git commit`。
