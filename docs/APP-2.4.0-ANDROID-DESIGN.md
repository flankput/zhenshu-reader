# 枕书 Android 2.4.0 网页阅读器体验升级设计记录

本版由 2.3.0-r2（`versionCode 27`）升级至 **2.4.0（`versionCode 28`）**，包名 `com.yueye.reader`，沿用原调试签名（SHA-256 `2f48cae83f803b78b2b610083de0e4b121358f9b7bfe620549a0288945bda7c5`），未修改 Web 端（`src/`）与电脑书库服务端（`server/`）。

实测与校验记录见[2.4.0 验收报告](APP-2.4.0-ANDROID-VERIFICATION.md)。

## 架构路线与视觉一致性

- **渐进增强 `WebReader.kt`**：未将网页阅读合并进 `ReaderScreen.kt`，而是从 `ReaderScreen.kt` 抽取 `TtsSleepCountdownBadge`、`ReaderTtsFloatingBar`、`TtsOptionsBottomSheet` 至 `TtsMiniPlayerBar.kt` 共享复用，并将网页抽屉/面板拆分为 `WebReaderSheets.kt`，纯 Kotlin 状态机与数学模型下沉至 `WebReaderModels.kt` 与 `tts/WebTtsPolicy.kt`。
- **100% 消费语义主题引擎**：`YueyeApp.kt` 将 `isInReader = readerBookId != null || readerWeb != null`，确保在 `WebSiteBrowserScreen` 与 `WebReader` 内即使未开启全局背景，依然完整消费 `settings.palette(forReader = true)` 与 `Modifier.paperTexture(...)`。核心四套黑白极简主题（素白 `#FFFFFF/#0F0F10/#111111`、羊皮纸 `#F7F2E7/#1F1D18/#1F1D18`、墨砚 `#121214/#F5F5F7/#F5F5F7`、极夜黑 `#000000/#EAEAEF/#FFFFFF`）及所有自定义主题在顶底栏、目录抽屉、BottomSheet、听书迷你条与章节分隔卡中完全一致。
- **100% 复用 `AppIconsAndButtons.kt`**：新增 `AppIconToken.VISIBILITY_OFF` 用于无痕徽标，所有控件严格遵守 `LocalAppearanceStyle`（`buttonShape`、`cardShape`、`chipShape`、`inputShape`、`appSwitchColors`、`pressDamping`），无任何硬编码绿或散落 `Icons.Default.*`。

## 三阶段能力设计

### 阶段一：沉浸式阅读手感 + UI 质感 + 完整快捷外观面板
- **沉浸手势与三区点击**：取消常驻顶底栏，默认进入全屏沉浸阅读（`WindowInsetsCompat.Type.systemBars()` + `FLAG_KEEP_SCREEN_ON`）。`resolveWebTapZone` 严格按 1/3 划分：中央 1/3 显隐悬浮顶底栏，菜单展开时点击任意区优先收起菜单；分页模式支持左/右 1/3 翻页、章末右点或左滑切下一章、章首左点或右滑回上一章末页（`toEnd = true`），目录末章止步提示「已到末章」；段落长按触发标注与点击互不冲突。
- **抽屉与 ModalBottomSheet**：彻底移除 `AlertDialog`，目录改为 `ModalNavigationDrawer`（支持「开头 / 当前 / 末尾」定位、关键词筛选、高亮当前章并在关闭抽屉时自动收起软键盘）；外观、更多操作、段落标注、书签与笔记、听书设置全部采用 Material 3 `ModalBottomSheet`（同步系统栏明暗极性）。
- **快捷外观面板与隐私边界**：实时双向同步阅读模式、核心主题与已保存自定义主题（支持展开全部 8 套主题 Studio）、字号（14–30）、行距（1.3–2.5）、段距、页边距（16/22/30）、字体（无衬线/衬线）、首行缩进与屏幕常亮；严守首次标注入架确认与无痕隐私二次确认。

### 阶段二：连续跨章无缝上下滚动模式
- **模式互转零跳首**：`convertPaginatedToScrollPosition` / `convertScrollToPaginatedPosition` 在「左右分页 / 上下滚动」间切换时保留当前活跃章与段落/字符偏移。
- **3 章内存滑动窗口与偏移保护**：滚动至当前流 ≥ 80% 时，通过 `evaluateWebStreamNextEligibility` 校验静态同源下一章并发起单次去重预加载与无缝拼接；`appendChapterToWindow` 严格维持最多 3 章窗口，拼接第 4 章时回收最早一章并通过 `adjustScrollIndexAfterEviction` 修正 `LazyListState` 滚轴下标，保证长篇连续阅读不 OOM、视口不跳动。
- **动态与异常安全边界**：遇到无独立 URL 的动态翻章按钮站、504 缺页、待网页验证或目录末章时，停止自动拼接并在流末尾展示 `WebStreamTailCard` 分隔卡（「点此加载下一章（动态站）」「重试补页 / 网页验证」「已到末章」），由用户主动点按触发。

### 阶段三：网页阅读接入听书（TTS）
- **句子级高亮与自动跟随**：`ReaderTtsManager.startWeb` 在内存中构建单章合成载体，零本地文件 I/O；朗读时正文通过 `applyTtsSentenceHighlight` + 左侧细线高亮当前句，分页模式自动翻页、滚动模式通过 `isScrollItemInSafeTtsZone` 与 `computeTtsScrollCenterOffsetPx` 平滑居中跟随。
- **后台播控、连读与无痕边界**：`ReaderTtsService` 维持前台媒体服务与通知栏播控；普通模式下静态同源章播完自动连读下一章并同步持久化进度，遇动态站/缺页/验证安全暂停，遇末章停止；无痕模式下仅内存态朗读与连读，`WebTtsPolicy` 严格禁止写入 `TtsBookmarkStore`、在线进度记录、本地正文缓存与听书时长统计，且通知栏/MediaMetadata 脱敏显示为「无痕朗读」。
- **退出即停生命周期**：切后台/锁屏保持朗读；按返回键或「查看当前章节原网页」退出 `WebReader` 覆盖层时，`finish(web)` 与 `DisposableEffect` 立即调用 `ReaderTtsManager.stopWebSession()`、取消未完成预加载并清空无痕内存现场。
