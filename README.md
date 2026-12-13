# 枕书（原名阅页）

枕书是一款面向中文长文和图文小说的离线阅读器。仓库包含三个可以独立运行的部分。

| 模块 | 当前源码版本 | 功能 |
| --- | --- | --- |
| Android · Kotlin / Jetpack Compose | 2.3.0-r2 待验证测试版 | 网页登录、正文阅读、在线记录、无痕标注、目录追更、常用网站、统一分页、目录快滑、折叠设置、封面找书、TXT 下载、原生在线阅读与追更，导入 TXT、Markdown、PDF、DOCX、EPUB、ZIP 和 SAF 文件夹，支持分页、连续滚动、全文搜索、听书、书签划线和目录编辑 |
| Web · React / TypeScript | 1.2.0 | 本地文件与分段导入、图文阅读、阅读偏好、电脑书库连接，另有可单独体验的模拟 Drive 流程 |
| 电脑书库 · Go / SQLite | 1.1.0 | 扫描本地目录，向客户端提供书籍下载及阅读进度、偏好同步。部署步骤见 [服务端说明](server/README.md) |

Android 可单机使用。连接电脑书库后，Android 和 Web 可以同步进度与阅读偏好。Android 的 Google Drive 导入经系统文件选择器（SAF）授权。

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

原型中的模拟 Drive、离线、下载与常亮均为**明确标注的交互模拟**，不会连接 Google 或真正阻止屏幕熄灭。本地 PDF 在浏览器内解析；PDF 派生的内嵌图片保存在 IndexedDB，书籍索引和阅读进度保存在 localStorage，清除站点数据会丢失。

## 构建原生安卓 APK

需要 JDK 17、Android SDK Platform 36、Gradle 8.14.6 和可访问依赖仓库的构建环境。

```bash
cd android
./gradlew :app:assembleDebug
```

Windows PowerShell 使用 `.\gradlew.bat :app:assembleDebug`。默认 applicationId 为 `com.yueye.reader`。

### 安装 APK

当前源码构建的 APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`；最新归档包为 [2.3.0-r2 Release（调试证书）](artifacts/yueye-2.3.0-r2-release-debugsigned.apk)。[2.3.0 安装包与验收记录](docs/APP-2.3.0-ANDROID-VERIFICATION.md) 说明本轮测试和已知限制，使用方法见 [Android 说明](android/README.md)。历史版本包括 [2.2.2](docs/APP-2.2.2-ANDROID-VERIFICATION.md) 和 [2.2.1 安装包与验收记录](docs/APP-2.2.1-ANDROID-VERIFICATION.md) 包含个人使用的两种构建。仓库另存有 [2.0.0 历史安装包](artifacts/yueye-2.0.0-debug.apk) 和对应的 [发布验收记录](docs/APP-2.0.0-ANDROID-VERIFICATION.md)。

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

## Google Drive 导入

Android 使用系统文件选择器（SAF）：在导入页选择“从 Drive/系统选择文件夹”，再选择 Drive 里的小说文件夹。Drive 通过系统文档提供方授权，**不需要 Google Cloud OAuth 配置**。单个 TXT/Markdown/PDF 可用普通文件选择器导入。PDF 默认提取文字和插图，扫描页保留页面图。复杂版式可在导入时选择保留逐页原版面。

文件夹根目录需恰有一个 TXT/Markdown 正文，图片保留 `images/` 等相对路径；导入后整本离线可读。真实 Drive 提供方权限与下载行为仍须真机验证，详见 [安卓说明](<android/README.md>)。

## 目录

| 路径 | 内容 |
|---|---|
| `src/` | 浏览器原型与测试 |
| `android/` | Kotlin/Compose 原生工程 |
| `server/` | 电脑书库同步服务与 Go 测试 |
| `samples/` | 可重复生成的长文、图文和异常测试样本；真实个人样本不要提交 |
| `scripts/` | 测试样本生成脚本 |
| `artifacts/` | debug APK 与可重复的验证样本/证据 |
| `TESTING.md` | 真机实测结果与未完成验收项 |
| `.trae/documents/` | 产品计划、交互状态、原型设计 brief、安卓架构 |

## 文档

- [首版产品需求](<PRODUCT.md>)
- [原型验收计划](<.trae/documents/prototype_plan.md>)
- [交互与状态清单](<.trae/documents/ui-states.md>)
- [高保真原型设计](<.trae/documents/design-brief.md>)
- [安卓技术架构](<.trae/documents/architecture.md>)
- [原生安卓说明](<android/README.md>)
- [早期测试记录](<TESTING.md>)
- [0.2.0 需求与架构计划](<docs/APP-0.2.0-PLAN.md>)
- [0.2.0 验证报告](<docs/APP-0.2.0-VERIFICATION.md>)
- [第三方许可与测试资源来源](<THIRD_PARTY_NOTICES.md>)

## 验证边界

浏览器自动化不能证明真实 Google Drive 提供方权限、安卓文件权限、Drive 下载、屏幕常亮或大文本真机性能。每项真实能力都必须单独在设备上验证，未验证项不能标记为通过。
