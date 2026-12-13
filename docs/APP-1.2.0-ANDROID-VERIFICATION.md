# 枕书（Zhenshu）1.2.0 Android（Jetpack Compose）重构验收报告

> **版本**：Android `1.2.0`（`versionCode = 9`、`versionName = "1.2.0"`）
> **基线依据**：[`docs/APP-1.2.0-DESIGN.md`](./APP-1.2.0-DESIGN.md) · [`docs/APP-1.2.0-VERIFICATION.md`](./APP-1.2.0-VERIFICATION.md)
> **隐私与范围声明**：本报告仅记录脱敏后的工程改动、自动化单测与构建打包实测结论，不含任何个人真实书名、正文或截图；`src/`（Web 前端）、`server/` 与 `artifacts/` 既有产物均保持原样未修改。

---

## 一、改动文件清单与设计对照

| 文件路径 | 改动性质 | 核心改造内容 |
| :--- | :--- | :--- |
| `android/app/build.gradle.kts` | 修改 | 版本号由 `1.1.0`（`versionCode = 8`）升至 `1.2.0`（`versionCode = 9`）。 |
| `android/app/src/main/res/values/themes.xml` | 修改 | 移除默认绿色 `android:colorAccent`（`#356859`），切换为炭黑 `#111111` 并补充 `#FFFFFF` 启动窗口底色。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ThemeEngine.kt` | 修改 | 1:1 对齐 Web `1.2.0` 核心主题 Token：`day`（`#FFFFFF`/`#0F0F10`/`#111111`）、`night`（`#121214`/`#F5F5F7`/`#F5F5F7`）、`sepia`（`#F7F2E7`/`#1F1D18`/`#1F1D18`）、`oled`（`#000000`/`#EAEAEF`/`#FFFFFF`）；`ACCENT_PRESETS` 首位改为「炭墨黑 `#111111`」；中性表面（`#F6F6F8` / `#1A1A1D` / `#EFE8D9` / `#111113`）与 `1dp` 细线（`#E8E8EC` / `#242428` / `#E0D7C5` / `#1E1E22`）彻底去绿；向后兼容 1.1.0 全部 8 套预设、自定义方案、HSV 算法与 `wireKey` 映射。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderSettings.kt` | 修改 | 新增 `libraryViewMode`（`grid` / `list`）持久化状态与 `normalizeLibraryViewMode()` 归一化函数，完全兼容既有 `SharedPreferences` 与远端同步字段。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/AppIconsAndButtons.kt` | 修改 | 保留 3 种图标风格（`outlined` / `rounded` / `twotone`）；新增 `GRID_VIEW`、`LIST_VIEW`、`SORT`、`MORE_VERT`、`EXPAND_MORE` 令牌；为核心交互图标补充 Compose 弹簧微动效（`animateFloatAsState` / `spring`）与按压阻尼（`pressDamping`），遵循系统 `ANIMATOR_DURATION_SCALE` 无障碍设置；`SETTINGS` 滑块图标采用分段滑轨 + 真透明镂空圆环绘制（`computeSliderTrackSegments` 精确在圆环边界处断开滑轨），无论底色是黑/白激活胶囊、半透明毛玻璃还是双色柔光衬底均 100% 通透镂空、零穿透零实心化；清理 `paperTexture` 中残余的微绿基色。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt` | 修改 | 替换为底部悬浮胶囊导航底栏（`FloatingCapsuleNavBar`，圆角胶囊 + `1dp` 细线描边 + 轻阴影 + 滑动弹簧炭黑指示器 + `navigationBarsPadding()`）；书库/导入/设置列表底部 `contentPadding` 动态叠加 `WindowInsets.navigationBars` 底部安全区，避免三键导航下末项被悬浮底栏遮挡；书库页升级为大留白标题行（含窄屏/大字号防折行约束）+ 平滑展开搜索栏（遵循系统无障碍动画缩放）+ 排序下拉 + **画廊 / 清单双视图切换** + 轻盈「继续阅读」聚焦横条（使用 `BookSpineThumb` 避免 `40×60dp` 小封面正文挤压，播放按钮含按压阻尼与微动效）+ `2:3` 四阶单色画廊封面（竖屏 2 列 / 宽屏 3 列）与瑞士风 `1dp` 细线清单视图（`32×48dp` 带书脊细线的迷你缩略图）；导入页与设置页改为极简无嵌套 `1dp` 细线分组，设置页关于区版本更新为 `1.2.0`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/AppearanceStudio.kt` | 修改 | 升级顶部实时阅读预览卡（含 WCAG 2.1 对比度徽章、`1dp` 细线边框、独立底色避免纸纹多层叠加）；首屏保留 4 套核心黑白/书卷主题与图标/按键风格；将 1.1.0 高级外观定制（其余 4 套氛围主题、6 套自定义方案槽位、HSV 自由取色器、纸纹质感、图标色彩模式）默认折叠收纳进遵循无障碍动画缩放的 `AnimatedVisibility` 展开区；同步更新 `ReaderQuickThemeStrip` 1.2.0 细线胶囊视觉、单行防折行约束与 HEX 提示示例（`#111111`）。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/DriveBrowser.kt` & `RemoteLibraryScreen.kt` | 修改 | 统一为 1.2.0 `1dp` 细线极简分组视觉，清理未使用的 Material Filled 图标导入，完整保留 SAF 文件夹导入与电脑私有书库增量同步流程。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt` & `ReaderDrawerAndGallery.kt` | 修改 | 升级为极简全幅顶栏（不透明 `colors.background` 消除正文大字重影 + `1dp` 底部分割线 + 遵循无障碍动画缩放的 `AnimatedVisibility` 滑入滑出）与底部居中收束悬浮胶囊 Dock（`widthIn(max = 440.dp)` + `RoundedCornerShape(24.dp)` + `1dp` 细线描边 + `navigationBarsPadding()`）；常驻底部信息栏在控制栏显示时通过 `graphicsLayer { alpha }` 平滑淡出至 `0f`（保留 `30.dp` 占位防止重分页，杜绝 Dock 压字）；顶栏返回/目录/排版与底栏 4 枚按键均接入按压阻尼（`pressDamping`）与图标弹簧微动效，并补充单行不折行约束；阅读设置抽屉快捷主题行补齐全部 4 套核心 1.2.0 主题（素白 / 羊皮纸 / 墨砚 / 极夜黑）；目录与插图抽屉切换 1.2.0 `1dp` 细线视觉。 |
| `android/app/src/test/kotlin/com/yueye/reader/ui/ThemeEngineTest.kt` | 修改 | 更新 1.2.0 中性暗色回退断言，新增核心黑白主题 Token、表面/细线色值、零绿色默认值、`normalizeLibraryViewMode` 及 `computeSliderTrackSegments` 镂空滑轨分段单元测试。 |

---

## 二、Gradle 单元测试与构建门禁实测

- **执行环境与命令**：在 `d:\阅读\android` 使用项目隔离 Gradle 缓存目录（`GRADLE_USER_HOME=d:\阅读\android\.gradle-home`）并指定纯 ASCII 路径下的 `aapt2.exe`（规避 Windows 中文路径下 AAPT2 Daemon 启动限制），执行 `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon`。
- **静态绿色残留复查**：全量扫描 `android/app/src/main/` 确认零 `#356859`、`#285447`、`#E7F0EC`、`#EEF5F1`、`#DBE9E2`、`#8FC4AE`、`#647650`、`#F4F6F5`、`#EEF1EF` 等旧版绿色默认值残留。

| 门禁项 | 实测结果 |
| :--- | :--- |
| `:app:compileDebugKotlin` | ✅ 0 错误编译通过 |
| `:app:testDebugUnitTest` | ✅ **17 / 17** 测试套件通过，**105 / 105** 用例全部通过（0 失败，0 错误，0 跳过） |
| `:app:assembleDebug` | ✅ 构建成功（总耗时 41s，含真机复审修复后增量编译） |

---

## 三、复审发现与修复记录

1. **「继续阅读」横条小封面正文挤压**：初版 `ContinueCard` 直接复用全尺寸 `BookCover`（内边距 `start=18dp, end=14dp`）渲染在 `40×60dp` 缩略图内，导致无封面书仅剩 `8dp` 宽度显示三段文字；已切换为带书脊压痕细线的 `BookSpineThumb`。
2. **三键导航底部安全区末项遮挡**：书库、导入、设置三页列表原硬编码 `bottom = 112.dp`，未叠加 `WindowInsets.navigationBars`；已改为动态计算 `96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()`。
3. **设置滑块图标半透明底色穿透与双色衬底色差**：初版 `SettingsSliderIcon` 绘制整条贯穿滑轨再以半透明 `palette.navBg`（`alpha = 0.92`）盖圆，存在约 8% 线条穿透与 `TWOTONE` 衬底色差；已重构为 `computeSliderTrackSegments` 几何分段滑轨，圆环内腔 100% 真透明镂空，并补充单测验证。
4. **阅读设置抽屉缺少 `极夜黑 (OLED)` 快捷主题**：已补齐全部 4 套核心 1.2.0 主题（素白 / 羊皮纸 / 墨砚 / 极夜黑）。
5. **系统无障碍「移除动画」与核心图标微动效补齐**：为搜索栏、高级外观折叠区与阅读器顶/底栏 `AnimatedVisibility` 接入 `rememberAnimationsEnabled()` 降级；为阅读器顶栏、底部 Dock 与继续阅读播放键接入 `pressDamping` 与图标激活弹簧反馈，消除死代码分支；为窄屏与大字号下的紧凑标签补齐 `maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis`。

---

## 四、安装包产物与边界核查

| 产物文件 | 体积（Bytes） | 状态 |
| :--- | :--- | :--- |
| `artifacts/yueye-1.2.0-debug.apk` | `28,850,833`（SHA-256：`2341E17B6D1A7894367C43704C13EACE3B545466E6637C42CC3C4FF410C9E315`） | ✅ 本次增量新增输出（含真机实测修复） |
| `artifacts/yueye-1.1.0-debug.apk` | `28,717,983` | ✅ 保留未改动 |
| `artifacts/yueye-1.0.1-debug.apk` | `27,902,411` | ✅ 保留未改动 |
| `artifacts/yueye-server-windows-amd64.exe` | `16,555,008` | ✅ 保留未改动 |

- **范围与洁净度**：`src/` 与 `server/` 零改动；未执行任何 `git reset`、`git checkout --` 或 `git commit`；真机与本地临时文件均已清理，仓库内无任何截图或真实个人书籍数据。

---

## 五、真机安装与实机截屏验收记录（合成样例 · 脱敏）

- **测试设备**：ADB `8XLJ5HMBY9K7EY5T`（型号 `22041216C` / `xaga`，Android 14 SDK 34，1080×2460，440 dpi，手势导航 `navigation_mode=2`）。
- **安装与版本核验**：`adb install -r -t artifacts/yueye-1.2.0-debug.apk` 成功，`dumpsys package com.yueye.reader` 实测 `versionCode=9`、`versionName=1.2.0`。
- **实机全场景截屏核查（12 张实拍图，均已逐张目视审查）**：
  1. **素白书库（画廊 / 清单 / 搜索展开）**：纯白画布 `#FFFFFF` 与炭黑 `#111111` 按键层级清爽，零旧版绿色残留；`ContinueCard` 与清单视图内 `BookSpineThumb` 书脊细线与格式标识清晰无挤压；底部悬浮胶囊底栏与滑动指示器居中端正，顶部状态栏深色图标清晰。
  2. **素白导入页 & 设置页（首屏 / 展开高级外观 / 最底部）**：导入页 `1dp` 细线分组清晰；设置页 `v1.2.0` 与 `AAA 19.2:1` 实时预览卡清晰，激活态黑胶囊中 `SettingsSliderIcon` 圆环内腔 100% 真透明镂空（透出纯正炭黑底色，零穿透横线）；展开高级外观定制区并滚至最底部，关于区 `枕书 (Zhenshu) 1.2.0 · 包名 com.yueye.reader` 完整展示在悬浮底栏上方无遮挡。
  3. **素白阅读器（顶/底悬浮 Dock / 阅读设置抽屉 / 左侧目录抽屉）**：设置抽屉完整呈现全部 4 套核心 1.2.0 主题（素白 / 羊皮纸 / 墨砚 / 极夜黑）无裁切；左侧目录抽屉 `1dp` 细线与选中态清晰；
     - **真机实测发现并闭环修复的 2 处视觉瑕疵**：初版实拍发现阅读器顶栏使用半透明 `palette.navBg` 导致正文顶部章名透字重影，且呼出 Dock 时底部常驻信息栏被 Dock 下边缘压字裁切；已在 `ReaderScreen.kt` 将顶栏与 Dock 改用不透明 `colors.background`，并在 `showTools` 为 `true` 时平滑淡出常驻信息栏（保留 `30.dp` 占位防止重分页），重新编译安装并复截确认重影与压字均已彻底消除。
  4. **夜间模式「墨砚」（书库 & 阅读器 Dock + 快捷主题条）**：`#121214` 底色与 `#F5F5F7` 反白按键对比度充沛，状态栏自动反转为纯白图标，暗色下 `SettingsSliderIcon` 镂空与快捷主题条清晰可读。
- **稳定性验证**：全流程 `adb logcat -d -s AndroidRuntime:E FATAL:E` 输出为空，**0 崩溃**。
