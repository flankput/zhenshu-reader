# 枕书 Android 2.4.0 验收报告

**当前版本：2.4.0（`versionCode 28`）**，包名 `com.yueye.reader`，沿用原调试签名（证书 SHA-256 `2f48cae83f803b78b2b610083de0e4b121358f9b7bfe620549a0288945bda7c5`）。已完成开发、单元测试、全量构建与 Lint、本地受控实验真机实测与保数据原位覆盖升级，最终 **2.4.0 Release** 已原位安装至测试真机。脱敏证据归档于 [2.4.0 证据目录](../artifacts/verification/2.4.0/)，设计说明见 [2.4.0 设计记录](APP-2.4.0-ANDROID-DESIGN.md)。

## 包与签名校验

| 版本 / 产物 | 字节 | SHA-256 |
|---|---:|---|
| [2.4.0 Release](../artifacts/yueye-2.4.0-release-debugsigned.apk)（最新，`versionCode 28`） | 9353109 | `7d41f9dbde154d5f74ad4731cb48000d3b38fd619510b976cedbd6af96358cf8` |
| [2.4.0 Debug](../artifacts/yueye-2.4.0-debug.apk)（`versionCode 28`） | 31408639 | `656000c3c9acbf6b858b44d861cc7e0dfc4fde70fee5163fcbc6e93c60f3b6b9` |

使用 Android Build Tools 36.0.0 `apksigner.bat verify --verbose --print-certs` 与 `aapt.exe dump badging` 校验双包签名均通过（`minSdk 26`、`targetSdk 36`），校验清单见 [packages.json](../artifacts/verification/2.4.0/packages.json) 与 [2.4.0 SHA256](../artifacts/yueye-2.4.0-SHA256.txt)。

## 自动化测试与 Lint

在 `D:\阅读\android` 使用 JDK 17、Android SDK 36、Gradle 8.14.6 离线执行：

```powershell
gradle --offline --max-workers=2 '-Pkotlin.compiler.execution.strategy=in-process' :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
```

| 构建变体 | 测试套件 | 用例总数 | 错误 / 失败 / 跳过 | Lint 错误 / 警告 / 提示 |
|---|---:|---:|---|---|
| Debug | 41 | 291 | 0 / 0 / 0 | 0 / 73 / 0 |
| Release | 41 | 291 | 0 / 0 / 0 | 0 / 72 / 0 |

- 新增 `WebReader240Test`（覆盖三区手势与跨章/末章边界、目录关键词筛选、3 章滚动窗口与回收偏移保护、分页/滚动位置互转、黑白核心主题与 `VISIBILITY_OFF` 图标）与 `WebTtsStateTest`（覆盖静态连读/动态与缺页暂停/末章停止、普通落盘 vs 无痕零落盘、退出即停）。
- `node android/tools/reading_rules_test.cjs` 站点规则契约测试通过（`layout-test.txt`）。

## 真机原位保数据升级对照

目标设备：`22041216C`（序列号 `<ADB_SERIAL>`），全程严禁卸载或清空应用数据。

| 核验项 | 升级前（2.3.0-r2） | 升级后（2.4.0 Debug） | 清理测试数据后 | 证据 |
|---|---:|---:|---:|---|
| 书架书籍数 | 16 | 16 | 16 | `phone-before-raw.txt` / `phone-clean-raw.txt` |
| 书签 / 划线 | 4 / 1 | 4 / 1 | 4 / 1 | `phone-before-summary.txt` |
| 网站收藏 | 4 | 4 | 4 | `web_bookmarks.json` 计数 |
| 原有书籍与索引文件 SHA-256 | 基线 | 0 差异 | 0 差异（除 `reading_stats.json` / `profileInstalled`） | `phone-after-upgrade-raw.txt` |

- 最终原位安装 **2.4.0 Release**（`phone-final.txt`）：`versionCode=28`、`versionName=2.4.0`、`firstInstallTime=2026-12-08 17:19:49`、无 `DEBUGGABLE` 标志；冷启动 `am start -W` 返回 `Status: ok`、`TotalTime: 523 ms`（`phone-release-start.txt`）。

## 三阶段真机实测结果（受控实验服务 `web240_lab.mjs`）

| 实测场景 | 结果 | 脱敏证据 |
|---|---|---|
| 沉浸默认态与中央 1/3 显隐顶底栏 | 通过 | `stage1-immersive.png`、`stage1-immersive-fixed.png`、`stage1-chrome.png` |
| 三区点击翻页、章末跨第 7 章、章首回第 6 章末页、第 15 章末章提示「已到末章」 | 通过 | `ui-ch7.xml`、`ui-ch6-end.xml`、`stage1-last-chapter.png` |
| 侧边目录抽屉、关键词筛选、高亮当前章 | 通过 | `stage1-drawer-filter.png` |
| 快捷外观 ModalBottomSheet 与素白/羊皮纸/墨砚/极夜黑四套黑白主题切换 | 通过 | `stage1-appearance-sheet.png`、`stage1-theme-eye/night/oled.png` |
| 连续跨章滚动（第 6→13 章单次去重预加载、3 章窗口平稳滚动、末章分隔卡） | 通过 | `stage2-scroll-3win.png`、`stage2-scroll-stream.png`、`lab-requests.log` |
| 动态站（`/dyn`）与 504 缺页（`/b/3?page=3`）滚动流分隔卡 | 通过 | `stage2-dynamic-card.png`、`stage2-missing-card.png` |
| 网页听书普通模式：句级高亮、迷你播控条、听书设置、切后台 `ReaderTtsService` 前台维持、按返回退出即停 | 通过 | `stage3-tts-bar.png`、`stage3-tts-sheet.png`、`stage3-tts-fg/bg/exit.txt` |
| 无痕模式听书零落盘（`web-tts` 书签计数为 0，无新增正文缓存） | 通过 | `stage3-incognito-check.txt` |

## 剩余待用户亲自验证项（请勿视为已通过）

- 真实私人小说网站的账号密码 / 短信验证码登录、第三方跨窗授权与 Cookie 长期保持；
- 真实网站在自然登录过期后，触发网页验证并续读/连读的表现；
- 真机上无痕模式段落长按标注二次确认弹窗的实际点击确认/取消交互（该交互路径已由代码审查覆盖，但自动化脚本中长按坐标未命中段落导致弹窗未在实机截图中完整留存）；
- 网页听书跨章自动连读（普通模式整章自然播完后切入下一章）与锁屏媒体控制键实际物理按键交互。
