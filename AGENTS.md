# 枕书（原名阅页）项目协作规范

- **语言偏好**：默认使用简体中文沟通；代码标识符、命令、文件路径与界面原文可保留英文。
- **仓库结构**：包含 Android 原生工程（`android/`）、Web 原型（`src/`）与电脑书库服务端（`server/`）。

## 版本更新与发版收尾必做项

1. **自动刷新 Gemini 阅读分析包**：每次完成版本更新或交付收尾（包括版本号升级、重要功能合入或验收文档更新）后，必须在仓库根目录执行：
   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts/export-gemini-bundle.ps1
   ```
   以刷新根目录的 `zhenshu-gemini-bundle.zip` 与 `zhenshu-gemini-context.md`，便于用户在 Gemini 桌面/网页版快速阅读分析与规划下一版本。
2. **保持 Git 仓库轻量**：`zhenshu-gemini-bundle.zip`、`zhenshu-gemini-context.md` 以及 `artifacts/` 下的 APK/EXE/验证截图/临时工具均保持在 `.gitignore` 中，不要提交到 Git；发布安装包统一通过 GitHub Release 附件分发。
3. **保护本地与真机数据**：严禁删除用户本地 `artifacts/` 下的历史 APK 或私人测试数据；操作真机时严禁卸载或清空现有应用数据。
