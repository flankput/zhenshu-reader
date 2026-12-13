# 枕书（原名阅页）项目协作规范

- **语言偏好**：默认使用简体中文沟通；代码标识符、命令、文件路径与界面原文可保留英文。
- **仓库结构**：
  - `android/`：Android 原生主工程（当前活跃演进版本 2.4.1）。
  - `server/`：Go 电脑书库服务端（1.1.0，按需使用，保持稳定）。
  - `src/`：Web 浏览器原型（1.2.0，历史参考，源码冻结）。
  - `docs/`：近期版本设计、Code Review 与验收文档；0.2.0–2.2.2 历史记录与旧原型资料归档在 `docs/archive/`。
  - `android/tools/`：活跃验证脚本（旧脚本归档在 `android/tools/archive/`）。

## 工程与视觉红线

1. **主题与图标一致性**：所有 Android UI 颜色必须取自 `ThemeEngine.kt` 语义色板（素白/羊皮纸/墨砚/极夜黑及自定义预设），所有图标必须使用 `AppIconsAndButtons.kt` 中的 `AppIconToken` + `AppearanceStyleState`，禁止散落硬编码色值或裸写 `Icons.*`。
2. **行尾与编码规范**：根目录 `.gitattributes` 规定源码文件（`*.kt`、`*.kts`、`*.xml`、`*.md`、`*.js`、`*.mjs`、`*.cjs`、`*.py`、`*.ts`、`*.tsx`、`*.go` 等）统一使用 UTF-8 + LF，`*.bat`、`*.ps1` 保持 CRLF。

## 版本更新与发版收尾必做项

1. **自动刷新用于 Gemini 版本设计的项目包**：每次完成版本更新、重要功能合入或交付/验收文档更新收尾时，必须在仓库根目录执行：
   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts/export-gemini-bundle.ps1
   ```
   以刷新根目录的 `zhenshu-gemini-bundle.zip` 与 `zhenshu-gemini-context.md`（脚本默认自动排除 `docs/archive/` 与 `android/tools/archive/`，保持导出包精简），便于用户在 Gemini 桌面/网页版快速阅读分析与进行下一版本设计。执行后必须核验压缩包内已包含本次新增的未提交源码/文档及最新版 `docs/APP-<version>-ANDROID-DESIGN.md` / `REVIEW.md` / `VERIFICATION.md`，并在最终交付汇报中明确说明压缩包的更新状态、包含文件数与大小。
2. **保持 Git 仓库轻量**：`zhenshu-gemini-bundle.zip`、`zhenshu-gemini-context.md` 以及 `artifacts/` 下的 APK/EXE/验证截图/临时工具均保持在 `.gitignore` 中，不要提交到 Git；发布安装包统一通过 GitHub Release 附件分发。
3. **保护本地与真机数据**：严禁删除用户本地 `artifacts/` 下的历史 APK 或私人测试数据；操作真机时严禁卸载或清空现有应用数据。
