# 枕书 2.2.0 RC3 测试机记录

2026-12-12，用户确认当前连接的是测试机并授权覆盖和数据测试。仅操作 22041216C（xaga，Android 14），未卸载、未清空应用数据。最终保留 RC3 Release。下列相对证据均位于 [device](../artifacts/verification/2.2.0/device/)。

## 升级与发布故障

- 起始安装包与归档 2.0.0 Release 摘要一致。覆盖 2.1.0 Debug，记录 13 本样书、Favorites、3 个网站收藏。再覆盖首轮 2.2.0 Debug 并启动。21-sha.txt 中的 74 项在 22-sha.txt 中逐一匹配，新增 shared_prefs/site_session.xml。范围为 files/books、网站收藏和共享偏好。此对照发生在新增测试数据前，不代表直接从 2.1.0 Release 升级到 RC3 的全量检验。
- **请勿安装 yueye-2.2.0-test-release-debugsigned.apk**。首轮包两次冷启动遇到 ART VerifyError（rc1-verify-error.txt）。R8 映射指向 ReaderScreen。RC2 仅保留入口后可以启动，打开正文依旧崩溃（rc2-error.txt）。放弃此规则，使用非内联 ReaderSection 分离进度持久化及界面逻辑，保留原压缩配置。下载任务操作改为 FlowRow。构建曾因 classes.dex 被占用失败，重试通过。
- RC3 Debug 可读合成旧书与下载 TXT。RC3 Release 重新覆盖，冷启动、下载记录进入 TXT 第一章、返回、联网阅读、强停后冷启动及旋转测试均未再观察到崩溃。安装后从 pm path 回读 base.apk，installed-sha.txt 与 packages.json 中 Release 一致。

## 网站和阅读

| 步骤 | 观察 | 记录 |
|---|---|---|
| 添加速读谷，仅开启该站，搜索《神宠供应商》和轻泉流响 | 书名 1 项，作者 3 项，目录 268 章。RC3 重测书名 | rc2-author.txt、rc2-detail.txt、rc3-results.txt |
| RC2 选 Favorites，默认等待 Wi-Fi，暂停后强停重开 | 仍暂停，单次允许使用移动流量后完成 1 卷，书架变 14 本。RC3 从同一记录进入正文 | paused-restart.txt、mobile-retry.txt |
| RC3 首章预览 | 可选关联本地 268 章版或单独入架。选择独立追更，书架 15 本。首章切至第二章，预取后已缓存 3 章，检查更新回报目录最新、核对 1 章 | rc3-shelf.txt |
| 第二章翻到第 2 页加书签，指定 2–3 章保存离线 | 2/2 章完成。测试机使用移动数据，未计量精确流量 | rc3-page.txt、rc3-offline.txt |
| 关闭数据、强停、重启、继续阅读 | 无默认网络。第二章 2/17 页、工具栏可取消书签，下一章进入第三章 1/14 页 | offline-network.txt、restored.txt、bookmark.txt、next.txt |
| 上下滚动、横竖屏、恢复左右分页 | 横屏和竖屏均显示第三章，恢复分页重开为第三章 1/14 页。未断言跨模式像素位置完全相同 | 手工观察 |
| 再次断网，目录选择未下载的第十章 | 提示已保留原位置，恢复网络后重试进入第十章 1/14 页 | rc3-gap.txt、rc3-gap-retry.txt |

结束时返回书架。恢复移动数据和自动旋转，系统值均为 1。移除设备临时输入工具、界面树和截图。保留网站、下载记录、TXT 与在线书、书签和阅读进度供复测。

## 仍需验证

单台 Android 14 不能覆盖旧系统和厂商差异。尚未完整验证实际 TTS 及锁屏通知、真实登录切换、长时间后台及重启调度、公共目录另存、低空间和断电、多卷网络中断、全格式升级、真实电脑书库同步及删除竞态。详见[完整清单](APP-2.2.0-ANDROID-VERIFICATION.md)。
