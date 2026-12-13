# 枕书（Zhenshu）1.5.0 Android 旗舰功能升级专项验收报告

> **版本**：Android `1.5.0`（`versionCode = 12`、`versionName = "1.5.0"`）
> **专项定位**：严格按已批准的「枕书（Zhenshu）Android 1.5.0 旗舰功能升级定稿方案」，零重型三方依赖端到端落地四大旗舰模块——**原生 EPUB 2/3 解析**、**深度阅读套件（书签 / 流式全文搜索 / 4 色莫兰迪划线批注 / Markdown 书摘导出）**、**后台离线听书（TTS + `mediaPlayback` 前台媒体服务 + 定时休眠）与阅读器独立亮度**、**渐进显露书架进阶管理（自定义书单 / 换封面 / 置顶 / 批量整理）**；在完整守住 1.3.0 / 1.4.0 架构、极简首屏零噪音与阅读器稳定安全区（`ΔY = 0px`）的基础上，R8 Release 包较 1.4.0 仅增约 128 KiB（`9,093,576 B` / `8.67 MB`），终版 21 次固定交互 3 轮冷启复测中位数为 `Janky 2.61%`、`P50 7ms`、`P90 13ms`、`P95 14ms`、`P99 26ms`（热态稳态 `Janky 1.95%`、`P99 18ms`、`Missed Vsync 2`、`Slow bitmap uploads 0`，全程 0 崩溃）。
> **隐私与范围声明**：本报告仅记录脱敏后的工程改造、自动化单测、构建产物及 AI 合成样例的量化真机实测数据，不含任何个人隐私信息或仓库内截图文件（所有临时截屏与测试样本均仅存放于当前会话 Artifact 目录 `device-shots-1.5.0/`）；`src/`（Web 前端）、`server/`（Go 服务端）与 `artifacts/` 既有产物均保持原样未修改。

---

## 一、改动文件清单

| 文件路径 | 改动性质 | 核心改造内容 |
| :--- | :--- | :--- |
| `android/app/build.gradle.kts` | 修改 | 版本升至 `versionCode = 12`、`versionName = "1.5.0"`，保持 Debug + R8 Release（`isMinifyEnabled = true`、`isShrinkResources = true`、`debug` 签名）双构建配置。 |
| `android/app/src/main/AndroidManifest.xml` | 修改 | 新增 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`POST_NOTIFICATIONS` 权限；新增 Android 11+ `<queries>` 声明 `android.intent.action.TTS_SERVICE` 保证 `targetSdk = 36` 可绑定系统语音引擎；注册 `mediaPlayback` 前台服务 `.tts.ReaderTtsService`。 |
| `android/app/proguard-rules.pro` | 修改 | 补充 `-keep class com.yueye.reader.tts.** { *; }` 与 `BookSearchHit` / `BookSearchResult` / `EpubImportResult` R8 保护规则。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/AppIconsAndButtons.kt` | 修改 | 补充 `BOOKMARK`、`BOOKMARK_FILLED`、`HEADPHONES`、`PAUSE`、`TIMER`、`BRIGHTNESS`、`PIN`、`FOLDER_PLUS`、`CHECKLIST`、`SHARE`、`EDIT_NOTE`、`EPUB`、`COPY`、`SKIP_PREV`、`SKIP_NEXT`、`DONE_ALL` 等静态图标令牌，适配三套图标风格与双色柔光，不加入 `supportsActiveMotion()`（零额外动画开销）。 |
| `android/app/src/main/kotlin/com/yueye/reader/core/EpubImporter.kt` | 新建 | 原生零重型依赖 EPUB 2/3 解析器（`ZipInputStream` + `XmlPullParser`/JVM SAX 适配 + `BitmapFactory`）：防 ZIP Slip、单文件 `100 MiB` / `5,000` 项 / `512 MiB` 解压限额、单图 `8 MiB` / `1600px` 缩放 / 总图 `160 MiB`；支持 BOM 与 XML `encoding`（UTF-16/GBK 等）解码及含内部 DTD 子集的 `<!DOCTYPE ... [...]>` 预处理；解析 `META-INF/encryption.xml` 放行字体混淆并拒绝 DRM 加密正文；完整解析 `container.xml`、OPF 元数据（书名、作者、封面 4 级回退）、EPUB 3 `nav.xhtml` 与 EPUB 2 `toc.ncx` 目录映射、XHTML 正文（`h1`～`h6`/`p`/`div`/`strong`/`em`/`blockquote`/`li`/`hr`/`img`/SVG `image`）。 |
| `android/app/src/main/kotlin/com/yueye/reader/core/SeriesTitleParser.kt` | 修改 | 文件扩展名正则补充 `epub`，原生支持多卷 EPUB 系列归类合并。 |
| `android/app/src/main/kotlin/com/yueye/reader/core/BookSearchEngine.kt` | 新建 | 复用 `BookParser.readBlock` 流式逐块检索 `source.txt`（永不整本载入内存），先剥离行内/块级 Markdown 标记以支持跨加粗/斜体边界检索且摘录无源码符号残留，支持协程取消（`ensureActive()`）、大小写无关匹配、命中上下文片段与高亮区间定位、单次上限保护（`200` 条）。 |
| `android/app/src/main/kotlin/com/yueye/reader/data/AnnotationStore.kt` | 新建 | 每本书独立懒加载仓储（`books/<bookId>/annotations.json`，原子写）：4 套明暗适配莫兰迪高亮色 `HighlightColor`（`SAND`/`SAGE`/`MIST`/`ROSE`）、不可变模型 `BookmarkEntry` / `HighlightEntry`、`AnnotationRepository` 书签去重切换、划线批注增改删及按章分组 `exportToMarkdown`。 |
| `android/app/src/main/kotlin/com/yueye/reader/data/ShelfStore.kt` | 新建 | 全局自定义书单仓储（`books/shelves.json`，原子写），支持书单创建、重命名、删除（仅解除书籍关联不删书）；提供纯 Kotlin 置顶优先排序与状态/书单/作者筛选引擎 `sortAndFilterShelfBooks`。 |
| `android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt` | 修改 | `importFormat` 增加 `.epub` → `"EPUB"`；`Book` 向后兼容新增 `author`、`pinnedAt`、`shelfIds`、`finished`、`customCover`、`customCoverUpdatedAt` 及 `displayCover`（自定义封面 → 原封面 → 单色精装，启动加载期核查存在性避免主线程 `stat()`）；`StagedSegment` 与 `ImportRepository` 接入 `EpubImporter.extract(...)` 并复制封面与作者；`BookRepository` 新增 `setPinned`、`setFinished`、`updateBookShelves`、`removeShelfFromAllBooks`、`updateCustomCover`（有界 16 MiB 流式读取 + `isSupportedImageHeader` 魔数头校验拒绝非图片输入 + `computeCoverSampleSize` 极端宽高比像素/最长边防 OOM 降采样 + 解码异常/损坏拒绝覆写与临时文件清理 + 居中 `2:3` 裁切保存为 `600×900` JPEG `custom_cover.jpg` 并递增缓存时间戳，支持连续二次换图即时刷新）、`clearCustomCover`、`batchDelete`、`batchAssignShelf`；`detachSegmentToNewBook` / `mergeBooks` 保留继承 `author`。 |
| `android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsManager.kt` | 新建 | 进程内单例离线听书管理器（`StateFlow<TtsPlaybackState>`）：封装原生 `TextToSpeech`（离线中文音色优先）、`AudioFocusRequest` 焦点抢占暂停/恢复、逐段朗读队列（自动跳过 `IMAGE`/`RULE`、跨章及暂停/停止均持久化阅读进度）、连续 3 次朗读错误熔断保护、休眠壁钟截止时间强校验、删书联动停播（`stopIfBookDeleted`）、Markdown 朗读清洗与超长段按句切分、语速 `0.6x`～`2.0x` 钳位及 6 档定时休眠（仅写固定截止时间戳，零正文每秒重组）。 |
| `android/app/src/main/kotlin/com/yueye/reader/tts/ReaderTtsService.kt` | 新建 | `mediaPlayback` 前台媒体服务，采用 `Notification.MediaStyle` + `CATEGORY_TRANSPORT` + `VISIBILITY_PUBLIC` 在通知栏与锁屏直接展示书名、当前章节与上一章/播放暂停/下一章/关闭 4 项控制；严格遵守 `onStartCommand` 首行无条件 `startForeground` 铁律并通过运行态标志避免后台恢复重拉服务，停止或休眠到期立即 `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderSettings.kt` | 修改 | 持久化新增 `ttsSpeechRate`（默认 `1.0f`）、`ttsVoiceName`、`readerBrightness`（默认 `-1f` 跟随系统，`0.05f..1.0f` 独立亮度）。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderDrawerAndGallery.kt` | 修改 | 左侧抽屉升级为紧凑 4 页签 `目录` · `书签` · `笔记` · `插图`（单行不折行适配 `font_scale = 1.4`）；新增书签直达/删除、笔记彩色竖条卡片、编辑/删除及「导出 Markdown」「复制」按钮。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/ReaderScreen.kt` | 修改 | ① 顶栏右侧去重为「书内搜索」+「一键书签」（当前段高亮）；② 段落级长按划线批注（不干扰单点翻页、工具栏呼出与 `HorizontalPager` 横滑），含 4 色莫兰迪高亮底色、批注角标、纯文本摘录清洗与搜索跳转 1.2s 脉冲高亮；③ 极简 4 键底栏 `目录` · `听书` · `主题` · `排版`，Android 13+ 首次听书按需请求 `POST_NOTIFICATIONS` 且拒绝优雅降级；④ 可折叠底部听书播控条（独立倒计时子作用域）+ 语速/定时/音色 Sheet + 当前朗读段竖条高亮自动跟随；⑤ 排版 Sheet 顶部新增独立亮度行（亮度图标 + `Slider` + `跟随系统` `Switch` 使用 `appSwitchColors`），退书自动恢复 `BRIGHTNESS_OVERRIDE_NONE`；⑥ 新增全部 Sheet 接入 `shouldHideReaderSystemBars` 且显式绑定 `containerColor = colors.surface`。 |
| `android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt` | 修改 | ① 导入页本机分组白卡新增 `EPUB 电子书` 入口并同步更新 `?` 导入说明；② 默认未建书单与未开筛选时首屏 100% 保持 1.4.0 零噪音布局，创建书单/开启筛选后渐进显露单行横滑胶囊条（`全部` · 自定义书单… · `未读` · `已读完` · `+ 书单`）；③ 顶栏不增键，排序菜单分割线下新增「新建书单」「按状态筛选」「批量整理」；④ 书籍详情 Sheet 展示作者与「置顶/加入书单/换封面/标为读完」4 联快捷行，封面右上角/清单标题旁克制展示置顶图钉，换封面与追加章节目标书籍 ID 使用 `rememberSaveable` 防止系统选择器期间 Activity 重建丢状态；⑤ 批量整理模式通过 `AnimatedContent` 将底部胶囊平滑切换为居中 `移入书单 | 删除` 悬浮条，退出无缝还原三纯图标短药丸；⑥ 设置页版本号更新为 `v1.5.0` / `枕书（Zhenshu） 1.5.0`，全部弹窗与下拉菜单绑定 `containerColor = colors.surface`。 |
| `android/app/src/test/kotlin/com/yueye/reader/...` | 新增 / 修改 | 新增 5 个测试套件：`EpubImporterTest.kt`、`AnnotationStoreTest.kt`、`BookSearchEngineTest.kt`、`ShelfStoreTest.kt`、`ReaderTtsStateTest.kt`，并在 `ReaderNavigationTest.kt` 追加 1.5.0 新 Sheet 沉浸状态与静态图标校验（未修改任何既有单测）。 |

---

## 二、四大模块定稿核对表

| 模块 | 核心定稿项 | 验收结果 |
| :--- | :--- | :--- |
| **模块 1：EPUB 2/3** | 零重型依赖解析 OPF / `nav.xhtml` / `toc.ncx` / 作者 / 封面 / 内嵌图 / 行内样式 / DRM 拒绝 / 多卷合并 / 导入页入口与说明 | ✅ 单测全覆盖（`EpubImporterTest` 6 用例）；真机导入合成 EPUB `青溪山居手记`，水墨封面、作者 `沈云溪`、3 章目录、粗斜体/引用/列表/分割线与湖景插图完整渲染 |
| **模块 2：深度阅读套件** | 顶栏搜索+一键书签、流式全文搜索高亮跳转脉冲、长按段落 4 色莫兰迪划线与批注（不干扰翻页/横滑）、4 Tab 抽屉与 Markdown 书摘导出 | ✅ 单测全覆盖（`AnnotationStoreTest` 3 用例 + `BookSearchEngineTest` 4 用例，共 7 用例）；真机实拍书签高亮、竹青划线与批注角标、书内搜索 `R8` 高亮与跳转脉冲、四 Tab 抽屉书签/笔记/导出 Markdown |
| **模块 3：离线听书与独立亮度** | 4 键底栏、按需通知权限与拒绝降级、原生离线 TTS + `mediaPlayback` 前台服务、跨章跟随、零重组倒计时、排版 Sheet 顶部独立亮度滑块与退出复原 | ✅ 单测全覆盖（`ReaderTtsStateTest` 5 用例）；真机实测弹出按需通知授权、`ReaderTtsService` `isForeground=true (types=0x2, actions=4)` 真实调用小米离线中文音色跨章朗读与自动跟随、停止后服务完全注销无残留；独立亮度行完整渲染 |
| **模块 4：渐进显露书架管理** | 默认首屏零噪音、排序菜单收纳入口、创建书单后渐进显露胶囊条、置顶排序与图钉标识、自定义 2:3 换封面（含非图片头拒绝与损坏图片解码保护）与恢复默认、批量多选底部悬浮切换 | ✅ 单测全覆盖（`ShelfStoreTest` 7 用例）；真机实测默认首屏与 1.4.0 零差异、创建 `Favorites` 书单后浮现胶囊条、置顶升首位、相册换封面与恢复默认秒生效、伪装文本 `.jpg` 与合法 PNG 头损坏体在真机实点均准确弹出拒绝提示且原封面无损、批量多选底部胶囊平滑切换与无缝还原 |

> 另有 `ReaderNavigationTest` 追加 1 项 1.5.0 专项回归用例（新增 Sheet 沉浸态防隐藏与静态图标断言），本次共新增 **26 项** 单元测试（`6 + 7 + 5 + 7 + 1 = 26`）。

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
| `:app:compileDebugKotlin` & `:app:compileReleaseKotlin` | ✅ 0 错误、0 警告编译通过 |
| `:app:testDebugUnitTest` | ✅ **22 / 22** 测试套件通过，**134 / 134** 用例全部通过（0 失败，0 错误，0 跳过；既有 108 项 + 本次新增 26 项） |
| `:app:minifyReleaseWithR8` & `:app:lintVitalRelease` | ✅ R8 代码混淆优化、资源压缩与 Vital Lint 全部通过 |
| `:app:assembleDebug` & `:app:assembleRelease` | ✅ 双包构建成功（终版全量复测 `BUILD SUCCESSFUL in 2m 40s`） |

### 产物清单、体积与 SHA-256 校验和

| 产物文件 | 体积（Bytes / MB） | SHA-256 | 状态 |
| :--- | :--- | :--- | :--- |
| `artifacts/yueye-1.5.0-debug.apk` | `29,493,427`（28.13 MB） | `9DB3DFB9BD65A0100CF4B579B2AE707336F5A6B75808675B5A7AE3CCD1683262` | ✅ 本次增量新增 |
| `artifacts/yueye-1.5.0-release-debugsigned.apk` | `9,093,576`（8.67 MB，较 Debug 缩减 **69.2%**，较 1.4.0 仅增 `131,336 B` / 约 `128 KiB`） | `48F54F179D637ACE5896736CCA8FF43CC60BE156765DD75508BC493F7A7B88B9` | ✅ 本次增量新增（R8 优化直装包） |
| `artifacts/yueye-1.4.0-debug.apk` | `28,917,251` | — | ✅ 保留未改动 |
| `artifacts/yueye-1.4.0-release-debugsigned.apk` | `8,962,240` | — | ✅ 保留未改动 |
| `artifacts/yueye-1.3.0-debug.apk` / `release` 等既有产物 | 全部原字节 | — | ✅ 保留未改动 |
| `artifacts/yueye-server-windows-amd64.exe` | `16,555,008` | — | ✅ 保留未改动 |

---

## 四、真机端到端实测、流畅度对比与截屏自审（合成样例 · 脱敏）

- **测试设备**：ADB `8XLJ5HMBY9K7EY5T`（Android 14，1080×2460，手势导航，全部使用 AI 合成样例，无个人隐私数据）。
- **安装校验**：Debug 与 R8 Release 双包均通过 `adb install -r` 直装覆盖成功，`dumpsys package com.yueye.reader` 实测 `versionCode=12`、`versionName=1.5.0`。

### 4.1 流畅度不退化复测（21 次固定交互 `dumpsys gfxinfo`）

使用与 1.3.0 / 1.4.0 完全一致的 21 次固定交互脚本（冷启稳定后 `gfxinfo reset`，书库 → 导入 → 设置 → 书库 × 3 轮、搜索开关 × 1 轮、清单/画廊双视图切换 × 2 轮、排序菜单开关 × 2 轮、设置 → 书库），在终版 R8 Release 包（含 7 本书、EPUB 封面及已开启 `Favorites` 自定义书单胶囊条，较 1.4.0 基线多 1 本封面书与书单栏）上连续执行 3 轮冷启复测与 1 轮热态稳态复测并如实记录：

| 性能指标 | 1.3.0 Release 基线 | 1.4.0 Release 基线 | 1.5.0 Release 终版（3 轮冷启 R1 / R2 / R3） | 1.5.0 冷启中位数（热态稳态） | 对比结论 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Total frames rendered | 1305 / 1230 | 1186 | `1271` / `1271` / `1264` | **1271**（1283） | ✅ 帧样本充分稳定 |
| **Janky frames (%)** | 33 (2.53%) / 36 (2.93%) | 23 (1.94%) | `32 (2.52%)` / `38 (2.99%)` / `33 (2.61%)` | **33 (2.61%)**（**1.95%**） | ✅ 热态稳态持平 1.4.0（1.95% vs 1.94%），冷启处于 1.3.0 区间且含书单栏+EPUB 封面负载 |
| 50th percentile | 6ms | 7ms | `7ms` / `7ms` / `7ms` | **7ms**（7ms） | ✅ 持平 1.4.0，远低于 16.6ms 帧预算 |
| 90th percentile | 12ms | 11ms | `13ms` / `13ms` / `14ms` | **13ms**（12ms） | ✅ 稳定低于 16.6ms |
| 95th percentile | 14ms | 13ms | `14ms` / `14ms` / `15ms` | **14ms**（13ms） | ✅ 稳定低于 16.6ms |
| **99th percentile（P99）** | 22ms / 24ms | 23ms | `22ms` / `27ms` / `26ms` | **26ms**（**18ms**） | ✅ 热态稳态降至 18ms（优于 1.4.0 的 23ms），冷启 R1 为 22ms |
| **Number Missed Vsync** | 5 / 3 | 3 | `2` / `5` / `2` | **2**（**2**） | ✅ 优于 1.3.0/1.4.0 基线 |
| **Number Slow UI thread** | 20 / 17 | 15 | `17` / `20` / `21` | **20**（**13**） | ✅ 热态稳态 13 优于 1.4.0（15） |
| **Number Slow bitmap uploads** | — | — | `0` / `0` / `0` | **0**（0） | ✅ 零位图上传卡顿 |

### 4.2 实机逐屏人工自审与现场修复闭环

全部实机截屏均仅保存在会话 Artifact 目录（`device-shots-1.5.0/`）并逐张通过图像读取完成人工自审，发现两项真实问题并在发包前当场根治重编复测：

1. **现场发现并根治 #1（高危）：Android 11+ `<queries>` 包可见性与 `ForegroundServiceDidNotStartInTimeException`**：
   - 初轮实机点击「听书」并授予通知权限后触发前台服务超时崩溃。根因：`targetSdk = 36` 未在 `AndroidManifest.xml` 声明 `<queries><intent><action android:name="android.intent.action.TTS_SERVICE"/></intent></queries>` 导致无法绑定设备系统 TTS 引擎，`onInit` 失败立刻置 `active=false`，而 `ReaderTtsService.onStartCommand` 在退出分支跳过了 `startForeground()`；
   - **彻底修复**：补齐 `<queries>` 声明；在 `ReaderTtsService.onStartCommand` 首行无条件调用 `startForeground` 后再判停；在 `ReaderTtsManager` 中待 TTS 就绪后再拉起前台服务；同时将 `Notification.Action.Builder` 升级为 `Icon` 构造消除全部编译警告。重编 R8 包复测后，`dumpsys activity services` 实测 `ReaderTtsService` 稳定以 `isForeground=true (types=0x02 mediaPlayback, actions=4)` 运行并成功调用本机离线中文音色自动跨章朗读，点击退出后服务彻底注销（`[]`）。
2. **现场发现并根治 #2（视觉润色）：书签/划线摘录预览残留 Markdown 符号**：
   - 初轮截屏自审发现 EPUB 加粗/斜体段落在长按预览、书签页与笔记页摘录中显示原始 `**淡墨般的轮廓**` / `*松针与泥土*`；
   - **彻底修复**：统一在书签、划线、预览、复制及 `BookSearchEngine` 流式检索链路剥离 Markdown 标记，既支持跨加粗/斜体边界检索，又保证摘录与搜索片段零源码符号残留。
3. **复审攻防闭环修复 #3（通知栏媒体控制、权限拒绝降级与鲁棒性加固）**：
   - 真机实测撤销 `POST_NOTIFICATIONS`（`granted=false`）后点击听书：零崩溃且前台持续自动翻页朗读；
   - 真机下拉通知栏实测暴露 MIUI/Android 14 下普通通知样式折叠隐藏 4 枚播控按钮与 `vis=PRIVATE` 锁屏遮蔽问题，升级 `Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2)` + `CATEGORY_TRANSPORT` + `VISIBILITY_PUBLIC` 后复测，通知栏首屏直出 `⏮ / ⏸ / ⏭` 紧致播控，真机实点「暂停 → 后台继续 → 上一章 → 点击卡片回前台 → 退出停服」全链路双向同步通过且服务彻底注销（`(nothing)`）；
   - 同步根治连续二次换自定义封面时 `Book` 相等跳过重组与 Coil 缓存未失效问题（`customCoverUpdatedAt` + 移除主线程 `File.isFile`/`lastModified` 磁盘调用）、流式有界封面读取与极端宽高比降采样防 OOM（`computeCoverSampleSize`）、自定义封面魔数文件头校验（`isSupportedImageHeader` 校验 JPEG/PNG/GIF/WebP/BMP/HEIF/AVIF）与 Android 端解码失败拒绝覆写保护（已在真机 `8XLJ5HMBY9K7EY5T` 实点伪装 `.jpg` 文本与合法 PNG 头损坏体，分别实拍确认 Snackbar 展示 `所选文件不是有效的图片格式` 与 `封面图片损坏或无法解码` 且原封面无损）、换封面/追加章节目标书籍 ID `rememberSaveable` 防重建丢失、EPUB 内部 DTD 子集与 GBK/UTF-16 编码解析、TTS 暂停/停止进度落盘与连续错误熔断、搜索脉冲零逐帧重组零文字回流、分页点击区相对容器偏移修正及批量多选切书单自动清空防误删。
4. **全场景逐屏自审通过**：
   - **默认首屏零噪音 & 三页大标题齐平**：未建书单时书架首屏与 1.4.0 一致；`我的书架` `[55,152][346,248]`、`导入书籍` `[55,152][911,248]`、`设置` `[55,150][929,246]`（顶部高度一致）；导入页新增 `EPUB 电子书` 行与 `?` 弹窗完整呈现；设置页顶部 `v1.5.0` 与页底 `枕书（Zhenshu） 1.5.0` 清晰准确；
   - **EPUB 实拍**：`青溪山居手记` 水墨封面、正文行内粗斜体、湖景插图、引用块、列表与分割线完整呈现；
   - **深度阅读套件实拍**：顶栏「书内搜索 + 一键书签」、长按段落 4 色莫兰迪浮层、竹青高亮与批注角标、书内全文搜索 `R8` 高亮匹配与点击跳转脉冲高亮、4 Tab 抽屉（目录 / 书签 / 笔记与 Markdown 导出 / 插图）均布局工整；
   - **听书与独立亮度实拍**：极简 4 键 Dock、听书运行态悬浮播控条 + 朗读段竖条高亮、听书设置 Sheet（语速 + 6 档定时 + 本机离线中文音色）、排版 Sheet 顶部独立亮度滑块与 `跟随系统` 开关全部通过；
   - **书架进阶管理实拍**：排序菜单新增项、创建 `Favorites` 书单后渐进显露胶囊条、书籍详情展示作者 `沈云溪` 与 4 联快捷按钮、置顶排序与封面右上角图钉标识、相册换封面与恢复默认即时生效、批量多选顶部操作栏与底部居中悬浮 `移入书单 | 删除` 胶囊平滑切换；
   - **墨砚深色主题 + 特大字号（`font_scale = 1.4`）复审**：书架胶囊条、管理书单弹窗、4 Tab 抽屉（`目录`/`书签`/`笔记`/`插图` 全部单行无折行无截断）与长按划线批注浮层均为纯中性深灰底色，**零 M3 紫偏、零遮挡、零截断**；
   - **阅读器安全区 `ΔY = 0px` 防退化**：实测纯阅读态 → 工具栏 → 目录抽屉 → 退出目录前后，正文与底部信息栏坐标完全一致，截屏 PNG 字节严格相等（`2,723,724 B == 2,723,724 B`，`ΔY = 0px`）；
   - **R8 稳定性与边界核查**：复测全程 `logcat` **0 崩溃**、**0 `AndroidRuntime:E`**、**0 R8 反射异常**；`src/`（最近修改 `2026-12-10 00:01:58`）与 `server/`（最近修改 `2026-12-09 20:10:04`）零改动；`artifacts/` 既有产物完好无损；仓库内零截屏与临时测试文件残留；未执行 `git reset`、`git checkout --` 或 `git commit`。
