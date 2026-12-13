# 阅页 0.2.0 构建与验收

## 安装包

| 项目 | 结果 |
|---|---|
| 文件 | [yueye-0.2.0-debug.apk](../artifacts/yueye-0.2.0-debug.apk) |
| 版本 | 0.2.0 / 2 |
| 包名 | `com.yueye.reader` |
| 系统 | Android 8.0（API 26）及以上 |
| 大小 | 26,655,732 字节 |
| SHA-256 | `54d40a5e3c20aa2777f315237e9e062e34b1db7d75dc856204c22d34c65ff9a1` |
| 签名与安装 | APK v2 签名验证通过。证书与仓库 0.1.0 安装包一致。在 Android 14 设备（22041216C / xaga）覆盖安装并启动成功，设备上的 APK 和交付文件哈希一致。 |

## 本次补齐

- 文件选择器给 PDF 单独提供筛选入口。单文件导入可在提交到书库前取消，后台结束后清理暂存文件。
- 阅读位置先解析存档锚点，再由当前阅读模式恢复。修复默认分页打开时等待未挂载列表的问题，修正滚动模式正文块偏移，并处理短章与旧版像素偏移超出版面时的恢复。
- 滚动模式收起分页计数。分页和滚动都按每本书保存位置。
- 修复 Markdown 和 PDF 在标题或插图后可能引用错误正文位置的问题。旧书首次打开时重建章节和内容块索引，沿用原书 ID、文件和进度记录。
- Web 回归样本随源码保留，检查命令只扫描当前工作区的测试。生产构建直接使用 PDF.js 提供的模块 Worker 文件。

## 自动化门禁

| 检查 | 结果 |
|---|---|
| Web `pnpm test` | 11 个文件、55 项通过 |
| Web `pnpm run typecheck` / `pnpm run build` | 均通过 |
| Chrome 生产构建 | 模块 Worker 成功启动，42 页 PDF 导入后目录有 20 章，IndexedDB 保存 6 张内嵌图，第 17 章可打开，页面无异常。[浏览器结果](../artifacts/verification/0.2.0/browser-pdf.json) |
| Android `:app:testDebugUnitTest` | 40 项通过，0 失败、0 跳过 |
| Android `:app:lintDebug` | 0 错误，11 警告、3 提示 |
| Android `:app:assembleDebug` | 成功。交付副本和构建产物 SHA-256 一致。 |

在 `android/` 目录可执行以下检查和构建。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

## Android PDF 真机检查

- 通过系统选择器导入一份 42 页文字型 PDF。目录包含序言和 20 个编号章，每页提取的文字后紧跟对应的页图。42 张 JPEG 文件均可解码，6 页内嵌插图通过像素核对。[文字与页图的配对记录](../artifacts/verification/0.2.0/page-pairs.json)
- 处理中取消 360 页 PDF 后，界面显示已取消，书库条目集合和暂存目录与导入前一致。[取消结果](../artifacts/verification/0.2.0/final-cancel-import-cleaned.png)
- 两页无文字层的合成文档只保留两个图片块，真机可以查看页图。[纯图片 PDF 截图](../artifacts/verification/0.2.0/final-scan-image-only.png)
- 空、损坏、加密和 601 页 PDF 都展示导入失败提示，书库条目集合保持一致。以上导入专项在正文索引修复前执行。
- 最终 APK 打开已有的 42 页 PDF 时将索引从版本 1 更新到 2，原正文文件哈希、书籍 ID 和页图集合保持一致。第 17 章前后翻页、页尾按钮从第 17 章到第 18 章再返回均通过，正文属于对应章节。[索引修复结果](../artifacts/verification/0.2.0/pdf-index-repair.json) · [第 17 章正文](../artifacts/verification/0.2.0/final-fixed-pdf-ch17.png) · [第 18 章正文](../artifacts/verification/0.2.0/final-fixed-pdf-ch18.png)
