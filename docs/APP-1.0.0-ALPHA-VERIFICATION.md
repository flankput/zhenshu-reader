# 阅页 1.0.0-alpha.1 构建与验收报告（分段导入、自动归类与增量同步）

> 权威设计基线：[APP-1.0.0-ALPHA-DESIGN.md](./APP-1.0.0-ALPHA-DESIGN.md)
> 隐私与仓库洁净：本次全流程验收均使用合成、非敏感测试样本，本地临时目录、服务端临时配置与真机临时下载目录已全部清理，仓库内不含任何个人真实书籍名称、隐私正文或真实书籍截图。

---

## 一、交付产物与校验信息

| 产物 | 版本 / 平台 | 文件大小 | SHA-256 |
|---|---|---|---|
| [yueye-1.0.0-alpha.1-debug.apk](../artifacts/yueye-1.0.0-alpha.1-debug.apk) | `1.0.0-alpha.1` / `versionCode = 6` / `com.yueye.reader`（minSdk 26 / targetSdk 36） | `27,012,302` 字节 | `649DD8A60C6CDB95A4E59883ECE2DFC7920728F2964588F580511BBE1E5CE372` |
| [yueye-server-windows-amd64.exe](../artifacts/yueye-server-windows-amd64.exe) | `1.0.0-alpha.1` / `windows/amd64`（零 CGO 纯 Go SQLite） | `10,962,432` 字节 | `5EC73E88E73916F3C9D3114679C8F4B4266B5C0AC574E8882BD31986970BF419` |
| Linux 交叉编译验证 | `linux/amd64`、`linux/arm64`（`CGO_ENABLED=0`） | 已验证编译通过（临时输出已清理） | — |
| 真机覆盖升级校验 | Android 14 真机（`22041216C / xaga`，序列号 `8XLJ5HMBY9K7EY5T`）安装并核验 `versionCode = 6, versionName = "1.0.0-alpha.1"` 成功 | — | — |

---

## 二、全四阶段实现摘要

1. **阶段一：三端共享算法与跨端测试向量**
   - **Android (`android/`)**：新增 [SeriesTitleParser.kt](../android/app/src/main/kotlin/com/yueye/reader/core/SeriesTitleParser.kt) 与 [BookSegmentMerger.kt](../android/app/src/main/kotlin/com/yueye/reader/core/BookSegmentMerger.kt)。
   - **Go Server (`server/`)**：新增 [series.go](../server/internal/series/series.go)（含 `ParseFileName`、`NormalizeTitle`、`SeriesKeyFromNormalized` 及分类目录防护 `ResolveDirectoryGroups`）。
   - **Web (`src/`)**：新增 [series.ts](../src/lib/series.ts)（含纯 TS 同步 SHA-256）与 [segmentMerger.ts](../src/lib/segmentMerger.ts)。
   - **跨端一致性验证**：8 条跨端测试向量（`星海纪元 第1-3章.docx`、`星海纪元_02.txt`、`星海纪元（番外一）.md`、`《星海纪元》-Part 2.pdf`、`星海纪元-上.txt`、`三体.txt`、`第6-10章.docx`、`03.txt`）在三端均生成完全一致的 `baseTitle`、`segmentLabel`、`isPureSegmentName` 与 `seriesKey = "series:d49f3746bbcc98eb"`，并严格执行「新章实质空白绝不覆盖已有正文」硬约束。

2. **阶段二：Android 存储、同步与完整 UI**
   - [BookParser.kt](../android/app/src/main/kotlin/com/yueye/reader/core/BookParser.kt)：`INDEX_VERSION` 升至 `6`，新增 `MAX_MERGED_BODY_BYTES = 32 MiB`、`writeStructured(..., maxBytes)` 与 `extractStructuredChapters`。
   - [BookStore.kt](../android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt)：实现 `segments/<segId>.json` 快照、`seg_<segId>/` 图片隔离、`0.4.0` 旧书无损懒生成 `seg_legacy`、`createBookFromSegment`、`appendSegment`（整文件 SHA-256 幂等）、`removeSegment`、`detachSegmentToNewBook`、`mergeBooks`、`renameBook` 及合并后进度锚点重对齐；顺带修复原 `BookRepository.delete` 误用 `parentFile` 的隐患为 `book.dir.deleteRecursively()`。
   - [SyncModels.kt](../android/app/src/main/kotlin/com/yueye/reader/sync/SyncModels.kt)、[SyncApiClient.kt](../android/app/src/main/kotlin/com/yueye/reader/sync/SyncApiClient.kt)、[SyncCoordinator.kt](../android/app/src/main/kotlin/com/yueye/reader/sync/SyncCoordinator.kt)：支持 `RemoteSeries`、`seriesKey` + `chapterTitle` + `anchor` 三重进度同步及按 `sha256` 增量下载合并新分段。
   - [LibraryScreen.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/LibraryScreen.kt) & [RemoteLibraryScreen.kt](../android/app/src/main/kotlin/com/yueye/reader/ui/RemoteLibraryScreen.kt)：接入 `OpenMultipleDocuments` 多选导入、高置信自动归入「撤销 / 另存新书」底部提示条、纯章节名/模糊选书弹窗、书内「追加章节 / 分段管理 / 合并到其他书 / 重命名书籍」、电脑书库「按书分组 / 按文件」切换与一键增量拉取；修复 `Icons.AutoMirrored.Filled.Article` 弃用提示；[build.gradle.kts](../android/app/build.gradle.kts) 升级 `versionCode = 6`、`versionName = "1.0.0-alpha.1"`。

3. **阶段三：Go Server 与 Web 端全功能齐步**
   - **Go Server (`server/`)**：[config.go](../server/internal/config/config.go) 升级 `"1.0.0-alpha.1"`；[db.go](../server/internal/db/db.go) 通过 `PRAGMA table_info` 幂等迁列 `library_entries`（`series_key`, `series_title`, `segment_label`, `segment_order`）与 `reading_progress`（`chapter_title`）；[scanner.go](../server/internal/scanner/scanner.go) 接入 `series.ResolveDirectoryGroups`；[httpapi.go](../server/internal/httpapi/httpapi.go) 在 `GET /api/v1/books` 返回 `series` 聚合列表并向后兼容 `0.4.0` 客户端。
   - **Web (`src/`)**：[package.json](../package.json) 升级 `"1.0.0-alpha.1"`；新增 [segmentStore.ts](../src/lib/segmentStore.ts)（IndexedDB `yueye-segments` 持久化）；更新 [types.ts](../src/types.ts)、[imageStore.ts](../src/lib/imageStore.ts)、[syncClient.ts](../src/lib/syncClient.ts)、[store.tsx](../src/store.tsx)、[ImportView.tsx](../src/components/ImportView.tsx)、[LibraryView.tsx](../src/components/LibraryView.tsx)、[SettingsView.tsx](../src/components/SettingsView.tsx)、[App.tsx](../src/App.tsx)。

---

## 三、自动化门禁执行结果

| 端 | 执行命令 | 实测结果 |
|---|---|---|
| Android 单测、Lint 与 APK | `cd d:\阅读\android; $env:GRADLE_USER_HOME="d:\阅读\android\.gradle-home"; .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-Pandroid.aapt2FromMavenOverride=D:\dev\android-sdk\build-tools\36.0.0\aapt2.exe"` | **`BUILD SUCCESSFUL`**；`testDebugUnitTest` 全部通过（含 `SeriesTitleParserTest`、`BookSegmentMergerTest`、`BookStoreSegmentTest`、`SyncModelsTest` 及既有单测）；`:app:lintDebug` **0 错误**；`:app:assembleDebug` 产出 `1.0.0-alpha.1` APK |
| Go Server 单测 | `cd d:\阅读\server; $env:CGO_ENABLED="0"; go test -v ./...` | **全部 6 个包、19 项测试通过**（含 `series` 跨端向量与分类目录防护、`db` 幂等迁列、`scanner` 分类目录防误合、`httpapi` `series` 聚合与 `chapterTitle` 同步） |
| Go Server 多平台编译 | `GOOS=windows GOARCH=amd64`、`GOOS=linux GOARCH=amd64`、`GOOS=linux GOARCH=arm64`（`CGO_ENABLED=0`） | 全部编译通过 |
| Web 单测 | `pnpm test` | **16 个测试文件、86 项测试全部通过**（0 失败、0 跳过） |
| Web 类型检查与构建 | `pnpm run typecheck` && `pnpm run build` | **通过**（`tsc -b` 0 错误，`vite build` 顺利产出 `dist/`） |

---

## 四、真机端到端全矩阵实测（`22041216C / xaga`，Android 14）

| 验收场景 | 实测过程与量化指标 | 结论 |
|---|---|---|
| **1. 自动归类 + 乱序补档 + 修订更新 + 新章空白保旧** | 依次导入 `星海纪元 第1-3章.docx`、记录第 2 章阅读进度，再多选导入 `星海纪元 第7-9章.md` 与 `星海纪元 第4-6章.txt`（附第 3 章修订版与第 2 章空白占位）：高置信自动归入并弹出「撤销 / 另存新书」提示条（实测「撤销」可用）；`meta.json` 与 `source.txt` 实测共 **9 章按 1–9 升序**、`format: "MIXED"`、`parserVersion: 6`、`seriesKey: "series:d49f3746bbcc98eb"`；第 3 章更新为修订版；**第 2 章保留原正文未被空白覆盖**；重进阅读器锚点零偏移。 | **通过** |
| **2. 纯章节名弹窗 + 跨格式混拼与同名图片隔离** | 导入纯章节名 `第10-12章.pdf` 触发「选择归属书籍」弹窗并手动并入《星海纪元》；导入含同名 `word/media/image1.png`（绿金双色）的 `星海纪元_02.docx` 自动归入：《星海纪元》收敛为 **13 章、5 份跨格式分段（DOCX/MD/TXT/DOCX/PDF）、`missingImages: []`**；`seg_3e1155cc5af9/docx-images/img-000001.png` 与 `seg_f36358da8038/docx-images/img-000001.png` 完全隔离，真机阅读第 1 章（红蓝图）与第 13 章（绿金图）截屏均清晰独立渲染。 | **通过** |
| **3. 可逆分段管理 + 拆出/重命名 + 手动合书** | 打开《星海纪元》「已导入分段管理 (5)」弹窗，将 `星海纪元 第7-9章.md` 拆为独立书籍；对拆出的独立书籍执行重命名（改为 `StarSeaExtra`）后再执行「合并到其他书」并回《星海纪元》，书架收敛回 **1 本书、13 章完整恢复**。 | **通过** |
| **4. 电脑书库分组防误合 + 增量拉取 + 跨端进度同步** | 真机登录 `http://127.0.0.1:8080`，电脑书库「按书分组」视图下 `科幻/alpha_a.txt` 与 `科幻/alpha_b.txt` 各自独立不误合；下载《云端纪事》第 1 段后向服务端写入 `第3-4章.md` 并刷新扫描，卡片显示 **`有 1 份新章节` / `增量拉取 (1)`**，一键拉取合并后变为 **`已全部同步`**；打开《云端纪事》翻至第 4 章，服务端 `/api/v1/books` 与 `/api/v1/sync/state` 实测持久化 `bookKey: "series:bd5e70befc93fe7d"`、`chapterIndex: 3`、`chapterTitle: "第4章 云端终章"`、`anchor: "第四章增量同步完成。"`。 | **通过** |
| **5. 稳定性与环境清理** | `adb -s 8XLJ5HMBY9K7EY5T logcat -b crash -d` 确认 **0 崩溃**；已停止临时 `yueye-server` 后台进程、移除 `adb reverse`、删除真机 `/sdcard/Download/yueye-test/` 与 `/sdcard/ui.xml`、彻底清理 `d:\阅读\.verify-tmp` 与 `d:\阅读\artifacts\config.json`。 | **通过** |
