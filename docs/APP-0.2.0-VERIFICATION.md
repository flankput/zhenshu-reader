# 阅页 0.2.0 构建与验收

## 安装包

| 项目 | 结果 |
|---|---|
| 文件 | [yueye-0.2.0-debug.apk](../artifacts/yueye-0.2.0-debug.apk) |
| 版本 | 0.2.0 / 2 |
| 包名 | `com.yueye.reader` |
| 系统 | Android 8.0（API 26）及以上 |
| 大小 | 26,655,071 字节 |
| SHA-256 | `bede08c24a88ae2e37e880248e2440604702c12aad279c5caace915408f1f5fe` |
| 签名与安装 | APK v2 签名验证通过。证书与仓库 0.1.0 安装包一致。在 Android 14 设备（22041216C / xaga）覆盖安装并启动成功。 |

## 本次补齐

- 文件选择器给 PDF 单独提供筛选入口。单文件导入可在提交到书库前取消，后台结束后清理暂存文件。
- 阅读位置先解析存档锚点，再由当前阅读模式恢复。修复默认分页打开时等待未挂载列表的问题，修正滚动模式正文块偏移，并处理短章与旧版像素偏移超出版面时的恢复。
- 滚动模式收起分页计数。分页和滚动都按每本书保存位置。
- Web 回归样本随源码保留，检查命令只扫描当前工作区的测试。生产构建直接使用 PDF.js 提供的模块 Worker 文件。

## 自动化门禁

| 检查 | 结果 |
|---|---|
| Web `pnpm test` | 11 个文件、55 项通过 |
| Web `pnpm run typecheck` / `pnpm run build` | 均通过 |
| Chrome 生产构建 | 模块 Worker 成功启动，42 页 PDF 导入后目录有 20 章，IndexedDB 保存 6 张内嵌图，第 17 章可打开，页面无异常。[浏览器结果](../artifacts/verification/0.2.0/browser-pdf.json) |
| Android `:app:testDebugUnitTest` | 39 项通过，0 失败、0 跳过 |
| Android `:app:lintDebug` | 0 错误，11 警告、3 提示 |
| Android `:app:assembleDebug` | 成功。交付副本和构建产物 SHA-256 一致。 |

在 `android/` 目录可执行以下检查和构建。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```
