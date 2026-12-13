# Android 工具与验证脚本说明

本目录存放《枕书》Android 工程的活跃验证工具与受控测试脚本；早期 2.2/2.3 时代的旧脚本已归档至 `archive/`。

## 活跃脚本清单

| 脚本 | 用途 | 典型运行命令 |
|---|---|---|
| `reading_rules_test.cjs` | 基于 Node.js + jsdom 的网页正文提取与翻章规则 DOM 契约测试，校验 `android/app/src/main/assets/reading.js` 的改版检测、多规则共存、隐藏文本过滤、登录/付费门控与导航排除。 | `node android/tools/reading_rules_test.cjs` |
| `web240_lab.mjs` | 2.4.x 网页阅读与听书真机受控实验 HTTP 服务（默认绑定 `127.0.0.1:18240`），提供静态 15 章连续小说、分页与 504 缺页模拟、动态按钮翻章、短章节听书跨章自动连读样本与完整目录，配合 `adb reverse tcp:18240 tcp:18240` 供真机实测。 | `node android/tools/web240_lab.mjs [logPath] [port]` |
| `device_ui.py` | ADB + UIAutomator 真机控件树导出（`dump`）、按文本/描述点击（`tap`）与截屏（`shot`）基础辅助工具。 | `python android/tools/device_ui.py --serial <SERIAL> dump` |
| `device_flow.py` | 基于 `device_ui.py` 的守卫式真机 UI 流程驱动模块，提供精确文本点击与后置条件等待。 | 作为 Python 模块导入使用 |
| `check_kt_syntax.py` | 轻量 Kotlin 源码括号配对与块注释闭合静态快检脚本，适合大文件拆分后的快速预检。 | `python android/tools/check_kt_syntax.py <path/to/File.kt>` |

## 历史归档（`archive/`）

以下脚本已由 `web240_lab.mjs` 替代或仅面向早期 2.2/2.3 模拟器/单场景调试，保留在 `android/tools/archive/` 仅供追溯：

- `web230_lab.py`、`web230_cases.py`、`web230_follow.py`、`web230_paging.py`、`web230_ranges.py`
- `find_browser_smoke.py`
