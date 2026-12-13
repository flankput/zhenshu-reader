# 枕书 Android 2.3.0 / 2.3.0-r2 验收报告

**交付状态为待验证测试版。** 最新归档与真机安装均为 **2.3.0-r2（versionCode 27）**，已同签名覆盖安装最终 Release 包到真机。真实短信、私人账号登录与保持、登录自然过期后续读及付费/受限内容仍缺少通过证据。下文脱敏证据分目录归档于[初版证据目录](../artifacts/verification/2.3.0/)（versionCode 26）和[r2 补测证据目录](../artifacts/verification/2.3.0-r2/)（versionCode 27）。另见[设计记录](APP-2.3.0-ANDROID-DESIGN.md)和[使用说明](../android/README.md)。

## 包与安装

从 com.yueye.reader 2.2.2（25）升级到 2.3.0（26），并于 2.3.0-r2（27）补充修复与验收，最低 API 26，目标 API 36。所有 APK 均为项目原 Android 调试证书签名，v2 验证通过。Release 启用压缩，仍是个人使用签名。证书 SHA-256 为 2f48cae83f803b78b2b610083de0e4b121358f9b7bfe620549a0288945bda7c5，与旧包一致。

| 版本 / 产物 | 字节 | SHA-256 |
|---|---:|---|
| [2.3.0-r2 Release](../artifacts/yueye-2.3.0-r2-release-debugsigned.apk)（最新，versionCode 27） | 9285669 | 3e927105afd2e09f614e26d2d6c6b5313ef39d4bf2ccbbfd3d7558194cd2bcd0 |
| [2.3.0-r2 Debug](../artifacts/yueye-2.3.0-r2-debug.apk)（versionCode 27） | 31007700 | 9cdf1434b47efe3f1afed63f21634aa257b69987a2a913932303e2ee8c8b3672 |
| [2.3.0 Release](../artifacts/yueye-2.3.0-release-debugsigned.apk)（初版归档，versionCode 26） | 9285537 | c5e6522631fcad5fa112e0f91857a51a8e84261975aaf2e9b9b21b06a77149c6 |
| [2.3.0 Debug](../artifacts/yueye-2.3.0-debug.apk)（初版归档，versionCode 26） | 30833779 | 9c51eea73218cc5cac6fc2ef49ace41b099ebb18f144a1fe4f301f7b7a32fd68 |

使用 Android Build Tools 36.0.0 的 apksigner.bat verify --verbose --print-certs 和 aapt.exe dump badging，检查 ZIP 全部条目 CRC、包内 assets/reading.js 与源码一致性，并用 Get-FileHash 复算归档。r2 见 [packages.json](../artifacts/verification/2.3.0-r2/packages.json) 和[r2 校验清单](../artifacts/yueye-2.3.0-r2-SHA256.txt)；初版见 [2.3.0 packages.json](../artifacts/verification/2.3.0/packages.json) 和[初版校验清单](../artifacts/yueye-2.3.0-SHA256.txt)。保留历史包，未推送或修改 Web 端。

## 升级与原数据

1. 先用 Reader222 模拟器 emulator-5582，Android 13，WebView 101.0.4951.61，720×1440。保留 2.2.2 Debug 的本地测试样本 D:/dev/yueye222/sample230.tar，核对归档条目。升级后 2 本书、5 个收藏、1 个书签、1 条带笔记划线，15 个文件摘要全部一致。见 emu-before.json、emu-after.json 和对应 emu-metrics 文件。
2. 用 adb devices -l 核对真机 22041216C，Android 14，WebView 130.0.6723.86。指定设备执行 adb -s 8XLJ5HMBY9K7EY5T install -r，未卸载、未清数据。初始 Release 的 base.apk 与 2.2.2 归档一致。因 Release 不允许 run-as，先在原版本号覆盖同签名 2.2.2 Debug 以便只读采集摘要，再升级 2.3.0 Debug，完成测试和清理后装最终 Release。
3. 对照 phone-before.json、phone-after.json、phone-clean.json 及对应 phone-metrics 文件。书库和网站收藏共 91 个文件，90 个摘要相同。唯一变化为 web.json，按同摘要副本对照，268 个目录项相同，原字段值保留，新增 pendingFrom、reliable、rendered，见 phone-index.txt。清理后与首次升级后 91 项一致。后续已减少无变化时重写索引。

| 真机项目 | 旧版 | 升级后 | 清理后 |
|---|---:|---:|---:|
| 书籍和逐书进度摘要一致的书 | 15 | 15 | 15 |
| 网站收藏 | 4 | 4 | 4 |
| 书签 | 3 | 3 | 3 |
| 划线 / 其中带笔记 | 1 / 1 | 1 / 1 | 1 / 1 |
| 主动离线章 | 2 | 2 | 2 |

4. 删除的内容限于本轮两个不同来源的《山海测试》及测试标注、下载和缓存等、两部公开书的本次未入架记录。重置本轮站点规则，保留原收藏，真机临时端口映射已撤除。搜索 NBA、浏览、追更检查可能改变搜索历史、最近使用时间、检查时间和 WebView 存储。未采集私人正文或登录凭据。摘要范围不包括整个应用私有目录。
5. [2.3.0 初版真机记录](../artifacts/verification/2.3.0/phone-final.txt)及 phone-install.txt、phone-release-start.txt 显示安装成功，首次安装时间仍为 2026-12-08 17:19:49，真机 APK 的 SHA-256 与上表 2.3.0 Release 一致。初版包重启可见 15 本书，复查脚本按钮、正文预览和取消，见 phone-release-lab.png、phone-release-preview.png。
6. **2.3.0-r2 原位升级与最终真机状态**：从 2.3.0 Release（[before-apk.txt](../artifacts/verification/2.3.0-r2/before-apk.txt)）同签名覆盖安装 r2 Debug 补测并恢复数据，[time-check.log](../artifacts/verification/2.3.0-r2/time-check.log) 显示原有 91 个文件 `0` 项变更，[cleanup.txt](../artifacts/verification/2.3.0-r2/cleanup.txt) 显示测试任务归零。随后同签名覆盖安装最终 **2.3.0-r2 Release**（[phone-install.txt](../artifacts/verification/2.3.0-r2/phone-install.txt)），[phone-final.txt](../artifacts/verification/2.3.0-r2/phone-final.txt) 确认 `versionCode=27`、`firstInstallTime=2026-12-08 17:19:49`、无 `DEBUGGABLE` 标志且真机 SHA-256 与上表 `2.3.0-r2 Release` 一致；[phone-release-start.txt](../artifacts/verification/2.3.0-r2/phone-release-start.txt) 确认冷启动 `Status: ok`、`TotalTime: 233` ms、主窗口存活无崩溃。最终 Release 未再读取内部书库。下列细项主要在阶段 Debug 包验证，未将它们全部在最终包重跑。

## 网页交互与公开网站

2.2.2 默认关闭主网页脚本，临时授权按完整地址绑定，换页失效。旧包普通新窗口已能打开。新版保持脚本及 DOM 存储，第三方 Cookie 默认关闭、按站开启，限制非手势弹窗和危险跳转。子窗口仍转交安全链接，复杂跨窗授权需另测。

| 场景与预期 | 实际结果 | 证据 |
|---|---|---|
| 本地同页交互对照 | 旧包脚本按钮、空输入无反馈，同模拟器系统 WebView Browser Tester 有反馈。新版空值提示，测试输入一次点击一次请求，首次 503 后重试成功，显示 60s。未验证逐秒递减。无自动广告窗请求。真机主动开窗、返回及 302 后脚本可用 | old-buttons.png、old-window.png、external.png、new-buttons.png、retry.png、countdown.png、phone-window.png、phone-redirect.png |
| The Internet 公开演示登录、开窗、动态加载 | 模拟器空表单报错，公开账号成功进入 Secure Area，可见 Logout。新窗可返回，延迟显示 Hello World。重启后采样仅看到本地入口，无法确认登录保持 | demo.txt、demo-restart.txt、winpage.png、newwindow.png、windowback.png、delay2.png |
| 17K 登录入口 | 真机表单可见，空输入登录键灰态，无额外提示，能切换短信页。未发送短信 | phone-17k-form.png、phone-17k-empty.png、phone-17k-sms.png |
| 速读谷搜索、正文和目录 | 真机 NBA 搜索返回 1 本。从原站打开《没钱修什么仙？》第一章并读到第二章。网页阅读目录只确认两章，完整目录未通过，整书下载受限。离线站点回放通过 | phone-search.png、phone-site.png、phone-detail.png、phone-reader.txt、phone-second.txt、phone-toc.txt |
| 中文维基文库《西游记》连续翻章 | 真机第一回至第二回，初测第二回后缺导航。补充同书相邻回目识别后，最终 Release 模拟器第一至第三回连续通过 | phone-wiki-next.png、release-wiki1.png、release-wiki2.png、release-wiki3.png |

public.txt、public-retry.txt 有轮询过早命中旧页面的情况，以稳定后截图和 demo.txt 为准。系统浏览器对照只覆盖本地页，未逐站做手机 Chrome 对照。

## 受控实验与回归

使用 python -B 分别运行 android/tools/ 下的 web230_lab.py、web230_cases.py、web230_paging.py、web230_follow.py，对应本机端口 18222、18230、18231、18232。真机经 adb reverse 访问，仅断开测试服务或端口映射模拟失败。

| 验收目标 | 实测和证据 |
|---|---|
| 选正文、预览、调整和保存 | 真机点选、扩大、预览保存成功。phone-pick.png、phone-rule.png、phone-rule-saved.png |
| 同网址换章与分页缺失 | 模拟器固定网址从 3 读到 5，见 dyn3.png、dyn5.png。真机第 1 页先显示，第 2 页延迟，第 3 页首次 504，保留前两页并阻止跳章，重试只补第 3 页。phone-first-part.png、phone-gap.png、phone-gap-retry.png、paging-service.txt |
| 预加载、回看与网页返回 | 第 3 章第 7/8 页回翻再跨阈值，只请求一次第 4 章且未递归。由 4 回看 3，主进度留在 4，可回进度、打开当前原网页或退回静态原页。preload.txt、phone-80.png、phone-review.txt、phone-current-page.png、phone-back.png |
| 失败与验证 | 服务中断可见失败。模拟验证取消留第 4 章，验证成功恢复到第 5 章。phone-failure.png、phone-verify-cancel.png、phone-verify-ok.png |
| 无痕首次标注 | 取消未入架，确认后保存第 3 章书签、第 4 章笔记。重启无本次进度、正文缓存和在线记录，追更关，转普通阅读保留原选择。private.txt、private-restart.txt、ordinary.txt、phone-private-saved.png。无痕范围不含站点 Cookie 与网站自身存储 |
| 记录和书架隔离 | 未入架重启续读第 2 章再删除。已入架删除仅少 history，主动保存章可断开服务阅读。混选取消后再确认，书架及标注保留。phone-resume.txt、delete-checked.txt、before-shelf-record-delete.json、after-shelf-record-delete.json、mixed-cancel.txt、mixed-confirm.txt、phone-offline.png |
| 前台追更 | 普通新书默认开、无痕新书关。连续两次启动只发一次目录请求，15 变 16，新增待核验，无新增正文请求。follow-defaults.txt、follow-service.txt、follow-start1-completed.txt、follow-start2.txt、phone-follow.png |
| 下载与清缓存 | 手动下载第 4 至 13 章共 10 章。清缓存后 10 章仍在，撤除映射后第 4 章能打开。download-requests.txt、phone-download-done.png、phone-clean.png、phone-downloaded-offline.png |
| 最终 Release 模拟器 | 本地 TXT《神宠供应商》第一章 1/31。两层链接、滚动、返回、关闭回归通过。release-local.txt、smoke.log |

## 2.3.0-r2 补充修复与复测

以下项目于 `2.3.0-r2`（`versionCode 27`）在真机 Debug 包及自动化脚本完成修复与补测，脱敏证据位于 `artifacts/verification/2.3.0-r2/`：

| 补测项目 | 实测和证据 |
|---|---|
| 速读谷完整目录与末章边界 | 1089 章有序去重抓取通过，968→969 跨千章边界、第 1056 末章识别及「已到末章」提示修复通过。catalog.txt、boundary.txt、boundary-ui.txt、end.txt、end-next-before.txt、end-fixed.txt |
| 离线下载全范围与完整性 | 后续 50 章、100 章、自选 103–108 章及全部 1–130 章下载通过；130/130 哈希与 1300/1300 段落完整性校验通过，断网可打开第 2 章。range50.txt、range100.txt、custom.txt、all.txt、all-ui.txt、offline-integrity.txt、offline-open.txt |
| 低内存 / 进程回收恢复 | `am-kill` 模拟进程回收后重启，恢复至第 2 章阅读界面。trim.txt |
| 改版、多规则与门控 DOM 契约 | 使用 `android/tools/reading_rules_test.cjs` 覆盖改版检测、多规则共存、失效正文/导航选区、隐藏文本、登录/验证码/付费门控与导航排除。layout-test.txt |
| 倒计时、会话保持与追更到期 | 验证码倒计时逐秒递减（57s → 48s → 0s）、重启后会话保持、6 小时间隔到期自动检查及登录挑战阻塞/恢复通过。countdown.txt、session.txt、persistent.txt、follow.txt、gate.log、lab2.log |

## 自动检查和修复记录

Windows，JDK 17，Gradle 8.14.6。在 android 目录使用项目 .gradle-home，ZHENSHU_SITE_SAMPLE 指向临时目录中的 yueye-site-test-26。最终命令如下，第二条从项目根目录运行。

~~~powershell
gradle --offline --max-workers=2 '-Pkotlin.compiler.execution.strategy=in-process' -PsiteReplay :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
python -B android/tools/find_browser_smoke.py emulator-5582
~~~

`2.3.0` 初版[构建记录](../artifacts/verification/2.3.0/delivery.log)用时 8 分 9 秒，40 套件 272 项全过（0 错误 / 0 失败 / 0 跳过）。`2.3.0-r2` 补充修复后重跑全量构建（[verified-build.log](../artifacts/verification/2.3.0-r2/verified-build.log)，用时 5 分 50 秒；包校验见 [package.log](../artifacts/verification/2.3.0-r2/package.log)），`SiteAdapterTest` 由 11 项增至 15 项、`WebReadingTest` 由 15 项增至 22 项，详见 `2.3.0-r2/` 下的 tests-debug.csv、tests-release.csv 和两份 lint-results 文本。

| 构建（2.3.0-r2） | 套件 | 测试 | 错误 / 失败 / 跳过 | Lint 错误 / 警告 / 提示 |
|---|---:|---:|---|---|
| Debug | 40 | 283 | 0 / 0 / 0 | 0 / 73 / 8 |
| Release | 40 | 283 | 0 / 0 / 0 | 0 / 72 / 8 |

初版曾因 Windows 虚拟内存不足，关闭模拟器后限制两个 worker 并改进程内编译；曾有 267 项中 1 项失败（UTF-16 BOM 偏移），修正后补测至 272 项。r2 阶段曾出现 `SiteAdapterTest.kt` 编译错误（`candidate.log`），修正后全量 283 项通过。仍有实验选项和 Gradle 9 弃用提示。Git 默认空白检查报告 BookParser.kt 等 CRLF 行尾，按 cr-at-eol 复查通过，未全库重排行尾。

## 剩余验证

- 真实网站的私人账号登录保持、第三方跨窗授权、真实短信验证码送达、登录自然过期后重新登录续读仍未确认。未测试付费或受限内容。站点脚本、跨域框架、动态目录及无稳定标识的章节可能影响识别、离线与追更。原生覆盖层没有移植本地阅读器全部听书和全文检索功能。
- 未完成退出或账号切换时全部并发情况、同址 128 章真机全流程及标注写入失败真机复现的端到端验证（同址 128 章与标注写入失败已有单元测试覆盖）。
- 私人验证由本人在枕书打开常用站，亲自登录并按需发送一次验证码，观察校验、送达、登录结果和重启保持。进入公开章节检查首尾、目录、翻章、返回位置，待登录自然过期后检查重新登录能否续读。反馈站名、步骤和现象即可，勿提供密码、验证码、Cookie 或带令牌的网址。
