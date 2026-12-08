# 阅页

一个以中文长文、小说插图和 Google Drive 导入为目标的安卓阅读器。当前仓库包含两层实现：

- **可点击高保真原型**：React + TypeScript，覆盖书库、模拟 Drive 导入、图文阅读器与设置。
- **原生安卓 MVP**：Kotlin + Jetpack Compose，位于 `android/`，构建可安装的 debug APK。首版通过系统文件选择器（SAF）导入 Google Drive 文件或文件夹，不需要 Google Cloud OAuth 配置。

## 产品范围

- TXT / Markdown 导入，小说允许标准 Markdown 图片、`<img>` 与同目录相对图片。
- TXT 只识别 `第X章`、`第X回`、`卷/篇` 等中文标题；Markdown 只识别一、二级标题。
- 没有有效章节标题的非空 TXT 作为整本单章，不生成伪章节。
- 日间纯白、护眼、夜间三套主题；字号、行距为全局阅读偏好。
- 章节目录、上下章、章节进度、全书进度、阅读位置恢复、插图查看。
- 单文件与文件夹导入；正式安卓版本保留相对图片路径，安全解压 ZIP 资源包。

明确不做：EPUB/PDF、书城、社交、云同步、朗读、跨设备进度、截图分享、手动换封面。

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

原型中的 Drive、离线、下载与常亮均为**明确标注的交互模拟**，不会连接 Google、读取系统文件或真正阻止屏幕熄灭。书籍和阅读进度保存在浏览器 localStorage；清除站点数据会丢失。

## 构建原生安卓 APK

环境要求：JDK 17、Android SDK（至少 API 35）、可用的 Gradle 网络连接。

```bash
cd android
./gradlew :app:assembleDebug
```

Windows PowerShell 使用 `.\gradlew.bat :app:assembleDebug`。默认 applicationId 为 `com.yueye.reader`。

### 安装首版 APK

已构建并真机安装的 debug 包位于 `artifacts/yueye-0.1.0-debug.apk`。SHA-256：`2254e964839c70e5aa0a8b8d972553aa17c25a7a642aefb57708bd2a8abd1b92`。这是开发调试签名包，不是上架发布包。

```bash
adb install -r artifacts/yueye-0.1.0-debug.apk
```

## Google Drive 导入

首版使用 Android 系统文件选择器（SAF）：在导入页选择“从 Drive/系统选择文件夹”，再选择 Drive 里的小说文件夹。Drive 通过系统文档提供方授权，**不需要 Google Cloud OAuth 配置**。单个 TXT/Markdown 可用普通文件选择器导入。

文件夹根目录需恰有一个 TXT/Markdown 正文，图片保留 `images/` 等相对路径；导入后整本离线可读。真实 Drive 提供方权限与下载行为仍须真机验证，详见 [安卓说明](<android/README.md>)。

## 目录

| 路径 | 内容 |
|---|---|
| `src/` | 浏览器原型与测试 |
| `android/` | Kotlin/Compose 原生工程 |
| `samples/` | 可重复生成的长文、图文和异常测试样本；真实个人样本不要提交 |
| `scripts/` | 测试样本生成脚本 |
| `artifacts/` | 可直接安装的 debug APK |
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

## 验证边界

浏览器自动化不能证明真实 Google Drive 提供方权限、安卓文件权限、Drive 下载、屏幕常亮或大文本真机性能。每项真实能力都必须单独在设备上验证，未验证项不能标记为通过。
