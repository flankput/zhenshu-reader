# 《枕书》Android 2.4.1 构建、自动化测试与真机回归验收报告

- **验证版本**：Android `2.4.1`（`versionCode 29`，由 `2.4.0` / `versionCode 28` 原位升级）
- **包名与签名**：`com.yueye.reader`，沿用原调试签名（SHA-256: `2f48cae83f803b78b2b610083de0e4b121358f9b7bfe620549a0288945bda7c5`）
- **测试真机**：型号 `22041216C`，ADB 序列号 `<ADB_SERIAL>`
- **证据目录**：本地归档于 `artifacts/verification/2.4.1/`（受 `.gitignore` 保护，不提交至 Git）

---

## 一、构建产物与签名校验

离线构建环境：`D:\dev\jdk-17` + `D:\dev\android-sdk` + `D:\dev\gradle-8.14.6\bin\gradle.bat` + `D:\阅读\android\.gradle-home`。

执行命令：
```powershell
gradle --offline --max-workers=2 '-Pkotlin.compiler.execution.strategy=in-process' :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
```
结果：**`BUILD SUCCESSFUL`**。

| 产物 | 本地归档路径 | 字节数 | SHA-256 | apksigner / aapt 核验 |
| --- | --- | ---: | --- | --- |
| 2.4.1 Release（最终交付） | `artifacts/yueye-2.4.1-release-debugsigned.apk` | 9,314,493 | `eb2c8368d935276de53ba5c7782def2c7107218492a75952b4f5d05ee2669172` | 签名一致，`versionCode='29' versionName='2.4.1' sdkVersion='26' targetSdkVersion='36'`，无 `DEBUGGABLE` |
| 2.4.1 Debug（真机回归） | `artifacts/yueye-2.4.1-debug.apk` | 29,444,635 | `e13235da4a2ced08b7dfebb534b7340f4633b9df6938d2acda12ac1791ebda4e` | 签名一致，`versionCode='29' versionName='2.4.1' sdkVersion='26' targetSdkVersion='36'` |
| 校验清单 | `artifacts/yueye-2.4.1-SHA256.txt` | — | 已记录上述双包校验值 | 与 `artifacts/verification/2.4.1/packages.json` 一致 |

---

## 二、自动化单元测试、规则契约与 Lint 结果

| 验证项 | 执行命令 / 范围 | 结果 |
| --- | --- | --- |
| Debug 单元测试 | `:app:testDebugUnitTest` | **41 套件 / 291 项测试：0 errors / 0 failures / 0 skipped** |
| Release 单元测试 | `:app:testReleaseUnitTest` | **41 套件 / 291 项测试：0 errors / 0 failures / 0 skipped** |
| 网页阅读规则契约 | `node android/tools/reading_rules_test.cjs` | **PASS**（日志：`artifacts/verification/2.4.1/layout-test.txt`） |
| Debug Lint | `:app:lintDebug` | **0 errors, 16 warnings, 0 hints**（2.4.0 基线为 73 warnings, 8 hints） |
| Release Lint | `:app:lintRelease` | **0 errors, 15 warnings, 0 hints**（2.4.0 基线为 72 warnings, 8 hints） |

---

## 三、真机保数据原位升级回归（2.4.0 → 2.4.1 Debug → 2.4.1 Release）

### 3.1 原位升级与数据零丢失核验

严格禁止卸载与清空应用数据，全程仅使用 `adb install -r` 同签名覆盖安装。

| 检查维度 | 升级前（2.4.0 Release） | 升至 2.4.1 Debug 后 | 清理测试数据后 | 最终 2.4.1 Release |
| --- | --- | --- | --- | --- |
| `versionCode` / `versionName` | `28` / `2.4.0` | `29` / `2.4.1` | `29` / `2.4.1` | **`29` / `2.4.1`** |
| `firstInstallTime` | `2026-12-08 17:19:49` | `2026-12-08 17:19:49`（不变） | `2026-12-08 17:19:49`（不变） | **`2026-12-08 17:19:49`（不变）** |
| `ceDataInode` | `612485` | `612485`（不变） | `612485`（不变） | **`612485`（不变）** |
| `DEBUGGABLE` 标记 | 无 | 有（Debug 回归用） | 有 | **无（`flags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]`）** |
| 用户书籍 / 未上架 | `16` / `0` | `16` / `0` | `16` / `0` | 首页可见 **`我的书架 · 16 本`** |
| 书签 / 划线 / 收藏网站 | `3` / `1` / `4` | `3` / `1` / `4` | `3` / `1` / `4` | 完整保留 |
| 应用目录文件全量 SHA-256 | 495 个文件 | 升级瞬间 0 用户文件差异 | 495 个文件（16 本原书正文/标注/收藏 0 丢失） | 冷启动 `236 ms`，首页渲染正常 |

> 清理前后明细记录于 `phone-before-raw.txt`、`phone-clean-raw.txt`、`phone-before-summary.txt`、`phone-clean-summary.txt`、`phone-final.txt`、`phone-release-start.txt` 与最终截图 `reg-final-release-home.png`。

### 3.2 核心功能零退化回归矩阵

通过 `adb reverse tcp:18923 tcp:18240` 连接受控实验服务 `android/tools/web240_lab.mjs`，在不修改用户现有 4 个网站收藏的前提下完成全链路实测：

| 回归场景 | 实测结果 | 证据截图 / 日志 |
| --- | --- | --- |
| 书架渲染与设置版本检查 | 书架 16 本书籍及封面/进度正常显示；设置页版本号显示 `v2.4.1` | `reg-01-home.png`、`reg-02-settings.png` |
| 本地多格式阅读（EPUB《青溪山居手记》） | 沉浸正文排版、点击呼出顶底控制栏、底部设置面板交互与返回书架全部正常 | `reg-03-local-reader.png`、`reg-04-local-chrome.png`、`reg-05-local-settings-sheet.png` |
| 发现页与内置站点浏览器 | 4 个收藏站点完整展示，进入实验站索引与章节页正常 | `reg-06-find.png`、`reg-06b-lab-index.png` |
| 网页沉浸分页与主题/图标一致性 | 进入纯净阅读、点击呼出控制栏、打开外观面板切换墨砚/素白主题无硬编码色差与图标异常 | `reg-07-web-immersive.png`、`reg-08-web-chrome.png`、`reg-09-web-appearance-night.png` |
| 连续跨章滚动（3 章滑动窗口） | 第 6 章下滑连续拼入第 7、第 8 章，实验服日志确认 `/b/7`、`/b/8` 各自单次 `GET -> 200` 去重请求，滚动顺滑无跳动 | `reg-10-web-scroll.png`、`lab-requests.log` |

---

## 四、补齐 2.4.0 遗留的 2 项自动化验证死角

### 4.1 补测一：无痕模式段落长按标注二次确认弹窗（取消 + 确认）

- **根因修正**：`WebReader` 覆盖在 `WebSiteBrowserScreen` 之上，UIAutomator 树中底层 WebView 节点排前、顶层 Compose 正文节点排后；修正定位策略为命中顶层带首行缩进的正文段落节点 `(540, 1479)`（`bounds=[61,1092,1019,1866]`），并在弹出 `段落标注` 半展开面板后上滑展开底部操作区。
- **取消分支实测**：在站点无痕模式进入第 1 章 -> 长按正文弹出 `段落标注` -> 点击 `保存书签` -> 弹出 `无痕隐私二次确认` 卡片 -> 点击 `取消`。结果：卡片关闭，应用存储中书籍总数保持 `16`（`CANCEL_ZERO_WRITE=true`，零文件写入）。
- **确认分支实测**：再次点击 `保存书签` -> 点击 `确认保存`。结果：创建极简记录目录 `files/books/web-f5572da3-8ee6-467b-b803-de0c5d182318`，目录内**仅含** `annotations.json`、`meta.json`、`web.json`，**无 `web/` 章节缓存目录、无 `source.txt`、无阅读进度写入**（已在回归结束清理该临时测试目录）。
- **留存证据**：`patch2-incognito-reader.png`、`patch2-incognito-annotation-sheet.png`、`patch2-incognito-sheet-expanded.png`、`patch2-incognito-confirm-popup.png`、`patch2-incognito-after-cancel.png`、`patch2-incognito-after-confirm.png`、`patch2-incognito-confirm-evidence.txt`。

### 4.2 补测二：普通模式网页听书整章播完自动连读下一章

- **受控实验样本**：在 `android/tools/web240_lab.mjs` 新增 `/tts-short-toc` 与 `/tts-short/1..3`（每章 >290 字、满足 `reading.js` 高置信正文提取门槛且便于短时自然播完）。
- **端到端实测过程**：
  1. 关闭该实验站无痕模式切回普通模式，进入 `/tts-short/1`（`第1章 短章听书`），点击底栏 `听书` 启动前台朗读，在听书选项内将语速调至 `2.2x` 后关闭选项面板并等待自然播放完毕。
  2. 约 15 秒后第 1 章自然朗读结束，系统自动连读切换至 **`第2章 短章听书`**，并同步预取下一章 `/tts-short/3`：
     - UI 实时跟随更新至第 2 章（`UI_HAS_CH2=true`）；
     - 系统 `ZhenshuTtsMediaSession` 处于 `PLAYING(3)`，`speed=2.2`，`metadata` 更新为 `第2章 短章听书, 短章连读测试, 枕书网页听书`（`MEDIA_HAS_CH2=true`）；
     - 磁盘 `meta.json` 普通模式进度自动推进至 `chapterIndex: 1`、`percent: 0.33333334`；
     - 实验服务日志记录完整链路：`GET /tts-short/1 -> 200` → `GET /tts-short-toc -> 200` → `GET /tts-short/2 -> 200` → `GET /tts-short/3 -> 200`。
  3. 退出阅读器后校验 `dumpsys activity services`，确认无听书前台服务残留（`TTS_FOREGROUND_AFTER_EXIT=false`）。
- **留存证据**：`patch1-tts-ch1-start.png`、`patch1-tts-ch1-chrome.png`、`patch1-tts-auto-ch2.png`、`patch1-tts-auto-evidence.txt`、`patch1-tts-exit-check.txt`、`lab-requests.log`。

---

## 五、边界说明与后续人工抽检建议

- 本版全部自动化单测、Lint、受控实验站与真机保数据回归均已通过；最终交付机已原位安装 **2.4.1 Release** 并冷启动确认 16 本原书、书签、划线与收藏站点零丢失。
- 以下依赖用户个人外部站点账号或物理按键的场景，建议日常使用时顺手抽检：
  1. 真实第三方小说站点（含登录态、短信验证码或 Cookie 过期场景）的网页连续滚动与听书连读；
  2. 物理蓝牙耳机/锁屏媒体按键在后台息屏状态下的上一句/下一句/暂停恢复响应。
