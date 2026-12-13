# 枕书（Zhenshu）1.1.0 多元主题、自由配色、程序化纸纹与按键图标系统验收报告

> 报告说明：本文档已严格脱敏，仅记录架构设计、自动化测试结果、门禁构建校验、脱敏合成样例真机视觉验收记录与产物哈希，不含任何个人真实书名或截图。

## 一、版本信息与兼容性基线

- **版本号**：统一升级至 `1.1.0`（Android `versionCode = 8` / `versionName = "1.1.0"`；Web `package.json` & `SettingsView.tsx`；Go Server `config.go` & `README.md`）。
- **稳定基线保留**：`artifacts/yueye-1.0.1-debug.apk`（`27,902,411` 字节）保持原样未修改。
- **技术标识兼容**：
  - Android 保持 `applicationId = "com.yueye.reader"`、`package com.yueye.reader.*`、`Theme.Yueye` 及 `MainActivity.kt` 既有 `onKeyDown`/`onKeyUp` 音量键拦截不变；
  - Web 保持 `localStorage` `yueye:*` 键名（`SCHEMA_VERSION = 1` 平滑迁移）、IndexedDB 库名与全部既有 `data-testid` 不变；
  - Go Server 保持 `go.mod`、`YUEYE_*` 环境变量、`yueye.db`、API 路径不变，并保证 1.0.1 旧客户端上报设置时不覆盖服务端已有的 1.1.0 外观配置。

---

## 二、核心功能实现摘要

### 1. 三端对称语义色彩引擎（Android `ThemeEngine.kt` ↔ Web `src/lib/themeEngine.ts`）
- **8 套东方书卷/夜读内置预设 + `custom` 自定义主题**：`素白 (day/light)`、`羊皮纸 (sepia/eyecare)`、`竹韵青 (bamboo)`、`暮霞笺 (blossom)`、`晴岚灰 (slate)`、`墨砚 (night/dark)`、`暗夜松 (pine_night)`、`极夜黑 (oled)`、`自定义 (custom)`。
- **WCAG 2.1 相对亮度与对比度安全护栏**：
  - 统一 sRGB 线性化（阈值 `0.04045`）与 `isDark = L(bg) < 0.22` 明暗判定；
  - 自动文字配色算法保证正文与背景对比度 **≥ 7.0:1（AAA）**，次要文字 **≥ 4.5:1（AA）**，主按钮前景 `onAccent` **≥ 4.5:1**；
  - 深色底且强调色对比度 `< 3.0` 时自动在 HSV 空间提亮派生可读版本；
  - 手动微调正文字色时实时展示精确对比度徽章（`AAA 极佳` / `AA 良好` / `对比度偏低，阅读易疲劳`）与「一键优化可读性」按钮。
- **全量 Token 层次色阶与作用域控制**：
  - 彻底清理 Web `shell.css` / `reader.css` 与 Android `LibraryScreen.kt` / `ReaderScreen.kt` 的硬编码残留绿块；
  - 支持 `bgApplyGlobal` 开关：关闭时仅阅读器正文区保留自定义背景色与纸纹，书库/导入/设置依据明暗自动回退中性底色（`#FFFFFF` / `#171A19`），强调色与按键图标风格仍全局生效。
- **自定义方案槽位与防抖同步**：
  - 支持最多保存 **6 套** 自定义方案（含自定义命名、留空自动命名、应用、覆盖更新、删除）；
  - Android `SyncCoordinator` 与 Web `store.tsx` 均对远端设置推送实施 **600ms debounce 防抖**，拖动 HSV 滑块零卡顿且不产生请求风暴。
- **4 种轻量程序化纸纹**（零图片包体增长）：`纯净无纹 (none)`、`素纸细纹 (paper)`、`羊皮纸感 (parchment)`、`柔和微渐变 (gradient)`（Android `drawWithCache` 缓存绘制，Web `pointer-events: none` 伪层）。
- **按键与图标 3 轴定制**：
  - 图标风格：`清雅线框 (outlined)` / `温润实心 (rounded)` / `双色柔光 (twotone)`；
  - 按键形态：`现代圆角 (soft)` / `圆润胶囊 (pill)` / `书卷方正 (minimal)`；
  - 图标色彩：`中性素雅 (neutral)` / `主题染色 (accent)`；
  - Web 阅读器顶栏与底栏全面升级为矢量 `<Icon />`，保留原有 `aria-label` 与 `data-testid`。
- **交互入口与系统栏适配**：
  - 设置页内嵌「外观工作室」，顶部常驻实时阅读预览卡片；
  - 阅读器底部「主题」按钮展开紧凑快捷主题条（一键切日/夜 + 横滑直选全部预设与自定义方案 +「更多定制」半透明实时调色弹层）；
  - Android 根视图与 `ModalBottomSheet` 均动态同步 `isAppearanceLightStatusBars` / `isAppearanceLightNavigationBars`，杜绝深底黑字与浅底白字。

---

## 三、自动化测试与构建门禁记录

| 平台 | 执行命令 | 结果 |
|---|---|---|
| **Go Server** | `$env:CGO_ENABLED="0"; go test -v ./...` + 实跑二进制 E2E | **全部通过**（`auth`、`config`、`db`、`httpapi`、`scanner`、`series` 含 1.1.0 幂等迁移、LWW 同步、非法 HEX/超长 JSON/`"null"` 清洗与 1.0.1 兼容测试，并实跑 `yueye-server-windows-amd64.exe` 验证健康检查与全链路同步） |
| **Go 交叉编译** | `windows/amd64` + `linux/amd64` + `linux/arm64` | **全部通过** |
| **Web TypeScript** | `pnpm run typecheck` | **0 错误通过** |
| **Web Vitest** | `pnpm test` | **17 测试文件 / 106 项测试全部通过**（含既有 89 项零回归 + 新增 `themeEngine.test.ts`、`SettingsView`、`ReaderView`、`AppShell`、`syncClient`、`store` 600ms debounce 假时钟、四字段方案高亮与聚焦/HSV 稳定性用例） |
| **Web 生产构建** | `pnpm run build` | **通过**（`dist/` 产物完整生成） |
| **Android 单元 + Lint + 构建** | `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | **BUILD SUCCESSFUL**（17 个测试类 / **102 项 JVM 单测 0 失败 0 跳过**；`:app:lintDebug` **0 错误**） |

---

## 四、真机视觉验收记录（合成样例 · 脱敏）

- **测试设备**：ADB `8XLJ5HMBY9K7EY5T`（型号 `22041216C` / `xaga`，Android 14，1080×2460）。
- **验证场景与自审修复闭环**：
  1. **设置页「外观工作室」与 8 套预设**：实时阅读预览卡排版清晰，8 套预设底色、行线缩略与强调色点准确无误；状态栏深色文字清晰。
  2. **自由取色（深海靛夜 `#141A24` + 琥珀棕 `#8E6B32` + 羊皮纸感）**：HSV 渐变三轴滑块轨道实时渲染彩虹/饱和度/明度渐变，对比度徽章显示 `11.0:1 · AAA 极佳`，书库全局无任何残留绿块，系统状态栏图标自动切换为纯白。
  3. **关闭「背景色同步应用于书库与设置」**：书库平滑回退至中性墨砚底 `#171A19` 且不带纸纹，同时琥珀强调色与自定义图标/按键风格全局保留；进入阅读器后正文区仍保持 `#141A24` 自定义底色与羊皮纸感纸纹。
  4. **保存自定义方案 + 3 轴图标与按键定制**：成功保存自定义方案并切换至「双色柔光 + 书卷方正 + 主题染色」，卡片与输入框呈现方正 1dp 细描边与双色柔光图标。
  5. **阅读器底部「主题」快捷条与「更多定制」弹层**：快捷条准确展示一键日/夜切、预设横滑与「更多定制」按钮；点击展开半透明外观定制弹层，可实时预览背后正文变化。
  6. **视觉自审发现并即时修复的 2 处细节**：
     - 初次验收发现 3 列按键形态胶囊中「现代微圆角」在窄屏右侧略微裁切，已统一调整为对称四字标签「现代圆角」并居中对齐，复验无裁切；
     - 初次验收发现深色模式下阅读器 `ModalBottomSheet` 独立窗口状态栏图标回落为暗色，已在 `ModalBottomSheet` 窗口补充 `DialogWindowProvider` + `WindowCompat.getInsetsController` 明暗同步，复验状态栏保持清晰纯白。
  7. **稳定性与清理**：全流程 `adb logcat -s AndroidRuntime:E FATAL:E` **0 崩溃**；验收后已清理设备残留测试配置（`shared_prefs/reader.xml`）及临时文件，并恢复系统自动旋转设置。

### Web 真实浏览器视觉自审与修复（Chrome Headless · `430×932@2x`）
- 实测深色自定义（`#141A24` + `#8E6B32` + `parchment` + `twotone` + `minimal`）与浅色暮霞笺（`blossom` + `paper` + `rounded` + `pill`）两套配置下的书库、设置页外观工作室、阅读器底部快捷主题条与「更多定制」半透明弹层：
  - 发现 `.reader-screen button` 裸选择器优先级高于 `.reader-quick-*` 导致快捷主题条边框/底色被覆盖，已改用 `:where(.reader-screen button)` 零优先级重置；
  - 发现 `parchment` 纸纹 `repeating-radial-gradient` 在大面积深底上产生同心圆摩尔纹，已替换为柔和四角暗角 + 双错位微粒点阵，复拍暗/浅双模截图均自然清晰且 0 遮挡。

---

## 五、归档产物清单与校验和

| 产物路径 | 大小 (Bytes) | SHA-256 | 说明 |
|---|---:|---|---|
| `artifacts/yueye-1.1.0-debug.apk` | `28,717,983` | `2E1842B4CEA08F97B74B27B9737DA08AA5E485EEE57EE7B53111CA67A9F2ABCC` | 枕书 Android 1.1.0 (`versionCode=8`) 正式验收包 |
| `artifacts/yueye-server-windows-amd64.exe` | `16,555,008` | `DD1DD9559F1B2D7CBBBC0127FCE055A2CDF171C4BF2101F25EF28FFB8F1756BB` | `yueye-server` 1.1.0 Windows x64 零 CGO 服务端 |
| `artifacts/yueye-1.0.1-debug.apk` | `27,902,411` | `289CEEACCFAEFC395D68FE8E6003B628EEECAD3520C296118CE344DAAEC69CEE` | 1.0.1 稳定回退基线（原样保留） |
