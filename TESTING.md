# 测试记录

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
