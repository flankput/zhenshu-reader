# 阅页

一个以中文长文、小说插图和 Google Drive 导入为目标的安卓阅读器。当前仓库包含两层实现：

- **可点击高保真原型**：React + TypeScript，覆盖书库、模拟 Drive 导入、图文阅读器与设置。
- **原生安卓 MVP**：Kotlin + Jetpack Compose，位于 `android/`，构建可安装的 debug APK。首版通过系统文件选择器（SAF）导入 Google Drive 文件或文件夹，不需要 Google Cloud OAuth 配置。

## 产品范围

- TXT / Markdown 导入，小说允许标准 Markdown 图片、`<img>` 与同目录相对图片。
- 0.2.0 新增文字型 PDF 导入，保持章节和插图顺序。Android 提取文字层并逐页保存完整版面图，无文字层扫描件仍可查看页图；Web 提取文字层与内嵌图片并按坐标混排，无文字层或空白页可能跳过。两端呈现粒度不同，均不提供 OCR。
- TXT 只识别 `第X章`、`第X回`、`卷/篇` 等中文标题；Markdown 只识别一、二级标题。
- 没有有效章节标题的非空 TXT 作为整本单章，不生成伪章节。
- 日间纯白、护眼、夜间三套主题；字号、行距为全局阅读偏好。
- 章节目录、上下章、章节进度、全书进度、阅读位置恢复、插图查看。
- Android 0.2.0 默认左右分页，可在阅读设置中切换到章内滚动；两种模式共用内容位置，阅读偏好保存在本机。浏览器原型也提供分页和连续滚动。
- 单文件与文件夹导入；正式安卓版本保留相对图片路径，安全解压 ZIP 资源包。
- Android 在单文件处理期间可取消导入。取消后清理临时文件，书库保留已完成的导入。

明确不做：EPUB、书城、社交、云同步、朗读、跨设备进度、截图分享、手动换封面。PDF 仅支持本机导入的文档，不做云端 PDF 服务。

## 运行浏览器原型

需要 Node.js 22+ 和 pnpm。

```bash
pnpm install --config.node-linker=hoisted
pnpm run dev
```

打开 `http://127.0.0.1:5173`。建议使用 390×844 或 430×932 的手机视口。

```bash
pnpm test          # Vitest 单元与组件测试
pnpm run typecheck # TypeScript 严格检查
pnpm run build     # 生成 dist/
```

原型中的模拟 Drive、离线、下载与常亮均为**明确标注的交互模拟**，不会连接 Google 或真正阻止屏幕熄灭。0.2.0 支持选择本地 PDF 并在浏览器内解析；PDF 派生的内嵌图片保存在 IndexedDB，书籍索引和阅读进度保存在 localStorage，清除站点数据会丢失。

## 构建原生安卓 APK

需要 JDK 17、Android SDK Platform 36 和可访问依赖仓库的 Gradle 环境。

```bash
cd android
./gradlew :app:assembleDebug
```

Windows PowerShell 使用 `.\gradlew.bat :app:assembleDebug`。默认 applicationId 为 `com.yueye.reader`。

### 安装 APK

安装包 [阅页 0.2.0](<artifacts/yueye-0.2.0-debug.apk>) 适用于 Android 8.0 及以上，使用开发调试签名。构建与真机结果见 [0.2.0 验证报告](<docs/APP-0.2.0-VERIFICATION.md>)。

```bash
adb install -r artifacts/yueye-0.2.0-debug.apk
```

## Google Drive 导入

Android 使用系统文件选择器（SAF）：在导入页选择“从 Drive/系统选择文件夹”，再选择 Drive 里的小说文件夹。Drive 通过系统文档提供方授权，**不需要 Google Cloud OAuth 配置**。单个 TXT/Markdown/PDF 可用普通文件选择器导入。文字型 PDF 会先抽取文字，再逐页保存版面图片，导入后断网可读；扫描件没有文字层时只能查看页面图片。

文件夹根目录需恰有一个 TXT/Markdown 正文，图片保留 `images/` 等相对路径；导入后整本离线可读。真实 Drive 提供方权限与下载行为仍须真机验证，详见 [安卓说明](<android/README.md>)。

## 目录

| 路径 | 内容 |
|---|---|
| `src/` | 浏览器原型与测试 |
| `android/` | Kotlin/Compose 原生工程 |
| `samples/` | 可重复生成的长文、图文和异常测试样本；真实个人样本不要提交 |
| `scripts/` | 测试样本生成脚本 |
| `artifacts/` | debug APK 与可重复的验证样本/证据 |
| `TESTING.md` | 真机实测结果与未完成验收项 |
| `.trae/documents/` | 产品计划、交互状态、原型设计 brief、安卓架构 |

## 文档

- [产品需求](<PRODUCT.md>)
- [原型验收计划](<.trae/documents/prototype_plan.md>)
- [交互与状态清单](<.trae/documents/ui-states.md>)
- [高保真原型设计](<.trae/documents/design-brief.md>)
- [安卓技术架构](<.trae/documents/architecture.md>)
- [原生安卓说明](<android/README.md>)
- [测试记录与验收边界](<TESTING.md>)
- [0.2.0 需求与架构计划](<docs/APP-0.2.0-PLAN.md>)
- [0.2.0 验证报告](<docs/APP-0.2.0-VERIFICATION.md>)
- [第三方许可与测试资源来源](<THIRD_PARTY_NOTICES.md>)

## 验证边界

浏览器自动化不能证明真实 Google Drive 提供方权限、安卓文件权限、Drive 下载、屏幕常亮或大文本真机性能。每项真实能力都必须单独在设备上验证，未验证项不能标记为通过。
