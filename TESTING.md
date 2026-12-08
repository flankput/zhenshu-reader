# 测试记录

阅页 0.2.0 的安装包、补充修复和本轮设备证据见 [0.2.0 构建与验收](docs/APP-0.2.0-VERIFICATION.md)。

本文件记录已发生的验证证据，不把模拟、单元测试或代码存在等同于真机验收通过。

## 环境

- 开发环境：JDK 17、Android SDK API 26–36。
- 真机：一加（OnePlus）xaga，Android 14，serial `8XLJ5HMBY9K7EY5T`。
- 浏览器原型：React + TypeScript，书籍与进度保存在浏览器 localStorage。

## 已完成的验证

### 浏览器原型

- Vitest：**39 项测试、6 个测试文件通过**。
- 测试目录：`src/lib/chapters.test.ts`、`src/lib/markdown.test.tsx`、`src/store.test.tsx`、`src/components/ImportView.test.tsx`、`src/components/ReaderView.test.tsx`、`src/components/shell.test.tsx`。
- 原型中的 Drive、下载、离线与常亮是明确标注的交互模拟，不能证明真实 Drive 或安卓文件能力。

### 原生安卓单元测试

- `BookParserTest` 共 **12 项测试**，覆盖章节识别、无标题单章、Markdown 图片与路径安全、长段落与代理对、UTF-8 探测边界、BOM/emoji、CRLF 偏移、同名 `source.txt`、12 MiB 限制与 GB18030 解码。
- 测试文件：`android/app/src/test/kotlin/com/yueye/reader/core/BookParserTest.kt`。
- 最终执行：**12 项全部通过，0 失败、0 跳过**。`android/build-tests-verified.log` 显示 `BUILD SUCCESSFUL`，测试报告 XML 为 `tests="12" failures="0" errors="0"`。长段落测试的正确预期是首块 24×1024 个 UTF-16 单元；代理对不被截断由完整文本重建断言验证。

### 真机导入与图文阅读

- 已成功把 `samples/generated/illustrated-book.zip` 导入应用私有目录。
- 书库显示 **1 本书**，正文解析为 **3 章**，**2 张 SVG 插图实际显示**，不是仅检查文件存在。
- 证据截图：[native-reader-01.png](<docs/screenshots/native-reader-01.png>)、[native-reader-02.png](<docs/screenshots/native-reader-02.png>)。
- 第二次导入同一 ZIP 后，书库显示 **2 本独立离线书籍**；最近阅读显示第二章、全书 33%，重新进入该书仍在第二章，`meta.json` 的 `progress.chapterIndex=1`，证明章节进度已持久化。
- 跳到末章后“下一章”按钮正确禁用，显示 `3 / 3 · 全书 66%`。这是按章节位置的保守进度，不是按滚动深度的精确百分比。
- 最终包修复了 Markdown 标题显示原始 `##` 的问题并增加对应回归断言；重新安装后真机确认只显示“第二章 来信”。证据：[native-heading-fixed.png](<docs/screenshots/native-heading-fixed.png>)。
- 最终原生执行（2026-12-08 13:40）：`BUILD SUCCESSFUL`，测试 XML 为 12 项、0 失败、0 跳过；APK 安装返回 `Success`。
- 该结果证明合成 ZIP 的导入、章节解析、私有目录图片保存、阅读显示与章节进度持久化链路可用；不代表全部异常样本或长文性能已验收。

## APP 0.2.0 验证记录（2026-12-08）

- 完整命令、样本和未执行项见 [docs/APP-0.2.0-VERIFICATION.md](<docs/APP-0.2.0-VERIFICATION.md>)。本节不把上述 0.1.0 结果当作 0.2.0 通过。
- 基线 Web：`pnpm test` 通过 6 个测试文件、39 项测试；`pnpm run typecheck` 与 `pnpm run build` exit 0。该基线早于 PDF/滚动模式最终实现，最终门禁必须重跑。
- 基线 Android：默认 Gradle 初始化脚本与 `FAIL_ON_PROJECT_REPOS` 冲突；隔离 `GRADLE_USER_HOME` 后，开发中间态 `android/app/src/main/kotlin/com/yueye/reader/ui/YueyeApp.kt:49–51` 编译失败，未取得最终 APK。
- 设备检测通过：serial `8XLJ5HMBY9K7EY5T` 在线，Android 14；安装包仍需由最终 APK 覆盖，不能用旧包结果代替。
- PDF 专项样本已生成：20 章、42 页、6 个内嵌 PNG 位图，330611 bytes；样本生成不代表 PDF 导入、图片渲染或进度恢复已通过。
- 修复前 Web 最终门禁已实际执行：`pnpm test` 通过 11 个测试文件、53 项测试，0 失败；`pnpm run typecheck` 与 `pnpm run build` exit 0。日志为 `artifacts/verification/web-final-gate.log`。真实 PDF 导入发现 P0：20 章样本被拆成 61 章，因此该门禁结果只代表当时代码，不能作为 PDF 验收通过。
- 0.1.0 基线已确认私有目录内为 21 章（序言 + 第 1–20 章）、266 个正文块，第 17/18 章各含 2 张图片，无缺失资源；导入本身成功，旧版本信息与最终安装包分开记录。
- 最终文案冻结后 lead 于 16:58 重新执行 Web 三门禁：`pnpm test` 通过 11 个文件、55 项测试；`pnpm run typecheck`、`pnpm run build` 均 exit 0，主 JS 310.55 kB。真实日志：[lead-final-gate.log](<artifacts/verification/lead-final-gate.log>)。
- Web 真实 PDF 复验通过：单次导入 42 页样本为 20 章，第 1 章 `1 / 20 章 · 1 / 4 页`、6 张图，第 1/17/18 章 900×520 PNG 实际渲染；17→18 顺序与正文正确。滚动含 20 个章节 section；第 18 章 3/3 页切滚动仍保持章节，继续滚动后切回分页保持第 19 章 1/3 页、90%；刷新后继续阅读恢复同一锚点。
- Web IndexedDB 中 6 个正文图片均为 PNG Blob（17973–18147 bytes），localStorage 无图片 data URL；删除 PDF 后 IndexedDB keys 为 0，localStorage 回到 13235 chars、7 本书。DOM、IndexedDB 与存储数据见 [独立验证报告](<docs/APP-0.2.0-VERIFICATION.md>)；修复后三张计划截图未实际落盘，不作为截图证据。
- Android 早期门禁曾为32项；最终门闩包已强制重跑，39项、0失败/错误/跳过，见本节当前门闩包记录。
- PDF 专项 APK [yueye-0.2.0-debug.apk](<artifacts/yueye-0.2.0-debug.apk>) 已保留，26602147 bytes，SHA256 `2fea8a987be2fab87f87a8434ae0267beebc99212b908d81ceaa76e7456c50d4`，versionName 0.2.0、versionCode 2。首次覆盖安装成功；卸载后 MIUI 曾拒绝再次安装。该历史阻塞后续经人工授权解除，不能继续作为当前未执行原因。
- 110 章 TXT 点书 FATAL 已由 lead 真机复现：`IndexOutOfBoundsException: Index -1 out of bounds for length 2 at ReaderScreen.kt:249`。第三版 [yueye-0.2.0-open-fix-debug.apk](<artifacts/yueye-0.2.0-open-fix-debug.apk>) 为 26814016 bytes，SHA256 `3327a3c7eff887ff541649356fd2c8d4fcd435154555d4ba450ae184545cb928`，版本 0.2.0/code2；verifier 独立核对哈希、大小与设备版本。lead 回传最新 clean 构建 `BUILD SUCCESSFUL in 1m31s`、41 tasks、XML 33 tests/0 failures/0 errors/0 skipped。
- 18:21:11–18:25:06 全量 18 项真机运行 exit 1：**9 PASS / 0 FAIL / 9 NOT_RUN**。PASS 为 111 章样本、点击打开、实际序言、第17章、分页前进/后退、真实下一章、真实上一章稳定性、crash buffer 本包 FATAL 计数 0。下一章到 19/111·1/6；上一章回 18/111·1/5，CH17 标题与中央 footer 首次及 6 秒后均正确。证据 [final-acceptance-results.json](<artifacts/verification/open-crash/final-acceptance-results.json>)、[final-acceptance-run.log](<artifacts/verification/open-crash/final-acceptance-run.log>)。
- NOT_RUN：切换滚动、滚动正文、切回分页、再切滚动、模式锚点、保存第17章进度、force-stop 恢复、第二本书进度隔离、邻书后重开目标书。原因是设置弹层有 `android.widget.ScrollView` 但 `scrollable=false`，多路径慢拖与分段 motionevent 均无法露出“滚动模式/屏幕常亮”；不是 App FATAL，也不能仅凭该属性断言具体根因。证据 [settings-scroll-probe.log](<artifacts/verification/open-crash/settings-scroll-probe.log>)。
- 第四版 APK（26814211 bytes，SHA256 `4be8e318210f85ff178923f1b93cbfef85fba9954c7f249fb2f10518c4d97487`）设置快速探针仍失败：ScrollView `[0,1731][1080,2460]`、`scrollable=false`，首屏无“滚动模式/屏幕常亮”。全量 18 项未启动，不沿用第三版结果；证据 [final-v4-settings-initial.png](<artifacts/verification/open-crash/final-v4-settings-initial.png>)。
- 第五版 APK（26815916 bytes，SHA256 `505d565f1cb6b897af74cb51a5a1609ba33e7ae8c3ea51dd9497d674bf85186e`）已改为全屏 Dialog 设置页，标题行“关闭”可见；冷启动后不做拖拽，ScrollView `[0,100][1080,2460]`，但首屏仍无“滚动模式/屏幕常亮”。未达到无需拖动可见的探针标准，全量 18 项未启动；证据 [final-v5-settings-initial.png](<artifacts/verification/open-crash/final-v5-settings-initial.png>)。
- 第六版 APK（26815914 bytes，SHA256 `0b48d5af87f3bcd53f2609168e7da9890bad956f72df5f641c5e7c651040151f`）无拖拽设置探针仍失败：主题 chip 未排成独立一行，“日间”与行距行同带，“夜间”仍纵向换行，Switch 被推到右侧裁切，滚动模式/屏幕常亮文本不可见。全量 18 项未启动；证据 [final-final-v6-settings-initial.png](<artifacts/verification/open-crash/final-final-v6-settings-initial.png>)。
- 第七版 APK（26814932 bytes，SHA256 `107d0aaded70c967bd841397e744bbfd1a745ea0eab211b50dcb98ee6d3e2a9c`）无拖拽设置探针 PASS：主题 chip 同行，滚动模式/屏幕常亮文本及两个 `android.view.View` toggle 均在屏内；已修正脚本按标签右侧同行 `checkable` 节点配对。19:06:11–19:11:12 全量 18 项 exit 1：**14 PASS / 1 FAIL / 3 NOT_RUN**。点书、序言、第17章、分页前进/后退、17→18→17边界、滚动/分页往返与首段锚点、crash buffer 本包FATAL计数0均通过；保存第17章进度时私有meta为 `progress={}`，后续force-stop恢复、多书隔离、邻书后重开未执行。受控工具栏/系统返回均能保存，原失败未复现但不能排除立即模式往返竞态。原始结果归档 [prior-seventh-1911](<artifacts/verification/open-crash/prior-seventh-1911/>)，诊断见 [exit-save-comparison-summary.json](<artifacts/verification/open-crash/exit-save-comparison-summary.json>)；证据 [final-final-v7-settings-initial.png](<artifacts/verification/open-crash/final-final-v7-settings-initial.png>)。
- 历史缺陷包（SHA256 `fadb953f5eeeb3ae3cffa5b03eb44b3115f644faff4a0797fddfead2d5bcc93b`，26653793 bytes、0.2.0/code2）19:37单路径探针发现同章再选第017章后目录不关闭：该行已打勾且meta已保存chapterIndex17，但目录仍保留；第二次系统返回才关闭。直接点一次模式Switch后设置Dialog仍在，未重复点击。源码 `goTo` 同章return早于关闭目录，lead已确认并冻结修复；该历史包结果不套用到后续新包。证据 [probe-exit-save-once.log](<artifacts/verification/open-crash/probe-exit-save-once.log>)、[probe-exit-catalog-current.png](<artifacts/verification/open-crash/probe-exit-catalog-current.png>)、[diagnose-catalog-once.log](<artifacts/verification/open-crash/diagnose-catalog-once.log>)。
- 历史同章关闭+保存保护包 [yueye-0.2.0-open-fix-debug.apk](<artifacts/yueye-0.2.0-open-fix-debug.apk>) 为 26653793 bytes、SHA256 `20cba32316cb1141eedbf66a6ee31b12fdf0dcdc9dc1f43483b38c2da8144cf0`、0.2.0/code2；该包完整18项历史结果不作为当前交付结论。
- 当前门闩包 [yueye-0.2.0-position-gate-debug.apk](<artifacts/yueye-0.2.0-position-gate-debug.apk>) 为 26653793 bytes、SHA256 `73c46a0fd39dc11c2b064f6a8fa55d8de40ed3fc2ab4ceebfda42cb7c7de1dc6`、0.2.0/code2，已安装运行。最终 Web 门禁新鲜通过：11 文件、55 项测试、typecheck/build exit 0；Android 强制重跑 `BUILD SUCCESSFUL in 1m30s`，XML 共 **39 项、0 失败、0 错误、0 跳过**。日志：[final-web-build.log](<artifacts/verification/final-web-build.log>)、[final-android-tests-rerun.log](<artifacts/verification/final-android-tests-rerun.log>)。
- 真实107204汉字、110编号章TXT点书崩溃已在门闩包完成三轮非零分页位置回归：立即/2秒/3秒重开均恢复 `18 / 111 · 2 / 5`、chapterIndex=17/scroll=1/offset=0，appFatalCount=0。结果：[final-mode-reopen-reproduction.json](<artifacts/verification/open-crash/final-mode-reopen-reproduction.json>)。
- 完整18项 TXT 与原生 PDF 专项正在最终执行。原生PDF因序言应为21章，脚本离线计划已通过；真机结果未收集前不标记通过。取消导入UI无控件，明确NOT_RUN。
- 旧脚本误判与产品问题分开记录：短序言被长度阈值过滤、封面坐标不触发、隐藏工具栏、目录拖动落点错误均不是产品崩溃；第二版 footer 白页是真实异常，第三版已复验关闭。原生 PDF 20 章、17/18 页图、异常 PDF 与取消导入仍未执行；详见 [独立验证报告](<docs/APP-0.2.0-VERIFICATION.md>)。

## Drive 与 SAF 边界

- 首版 UI 使用 Android Storage Access Framework（SAF）系统文件/文件夹选择器，**不需要 Google Cloud OAuth 配置**。
- `DriveRepository` 是旧 OAuth 实验代码，不在首版 UI 路径上，不能把它当作已交付的 OAuth 功能。
- 本次设备文档选择器中**没有 Drive provider**，设备上**未安装 `com.google.android.apps.docs`**。
- 因此真实 Google Drive 的端到端选择、授权、下载与离线阅读**未完成，不得标记为通过**。

## 尚未完成

- 200 万字长文及 GB18030 长文的真机导入、目录跳转、滚动与内存验收。
- 空文件、缺图、损坏图片、路径穿越、纯数字行、章前有序言等全部异常样本的真机验收。
- 真实 Drive provider 下的 SAF 文件夹导入端到端验收。
- 杀进程、改字号/行距后的进度恢复，以及多本书互不串扰验证（已验证应用重启后的章节进度恢复）。

## 复现命令与目录

在仓库根目录执行浏览器检查：

```bash
pnpm test
pnpm run typecheck
pnpm run build
```

生成或核对合成样本：

```bash
python scripts/generate_samples.py
```

样本说明与哈希清单见 [docs/SAMPLES.md](<docs/SAMPLES.md>) 和 [samples/generated/manifest.json](<samples/generated/manifest.json>)。

在 `android/` 目录执行原生测试与构建（Windows PowerShell）：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

APK 输出目录：`android/app/build/outputs/apk/debug/`。安卓测试报告：`android/app/build/reports/tests/testDebugUnitTest/index.html`。

最终确认（2026-12-08）：原生 12 项单元测试全部通过；合成 ZIP 图文真机导入、阅读、插图渲染、重复导入与章节进度恢复通过。真实 Google Drive 端到端仍因设备缺少 Drive 应用与 provider 而未验收，这是首版唯一已知外部阻塞，不能表述为“Drive 已实测通过”。
