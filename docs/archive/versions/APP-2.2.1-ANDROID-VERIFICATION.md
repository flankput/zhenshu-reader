# 枕书 Android 2.2.1 · 搜索、设置与目录快滑

2026-12-12 · 个人测试版。包名 com.yueye.reader，versionCode 24，最低 API 26，目标 36。[设计简报](https://chatgpt.com/space/page_0f4a45571b248191a3e3ea6431b41272)

## 安装与校验

- [Release，8.77 MiB](../artifacts/yueye-2.2.1-release-debugsigned.apk) · SHA-256 `d6d2f3e2892362a5292e3f1bd5f442743e772c2221768a870a806fdfe1169e52`
- [Debug，29.21 MiB](../artifacts/yueye-2.2.1-debug.apk) · SHA-256 `5eef9afefa91a9ab3605eb95de7a11bffac71e9d6431ed47e1a0e7f4ff9f9ab7`
- aapt2 与 apksigner 核对两版四包。与 2.2.0 RC3 使用同一调试证书，v2 验证通过。两包共享应用数据，无法并存。安装前建议备份，勿卸载原应用。[包和证书摘要](../artifacts/verification/2.2.1/packages.json) · [测试机回读摘要](../artifacts/verification/2.2.1/device/installed-sha.txt)

## 更新与实现

- 找书首页保留搜索框、范围、网站管理与下载图标。沿用历史开关，开启后展示最近三条，可展开至 20 条、单删或清空。未配置来源时从范围入口管理网站。首页、管理、结果独立记忆列表位置。
- 搜索结果使用小封面、书名、作者、来源和最新章节。缺图时显示同尺寸书名。来源状态默认折叠，失败可直接重试，展开后保留原站和更多。沿用原有站点授权和搜索逻辑。
- 设置分为阅读排版、阅读操作、外观、找书与下载、电脑书库同步、阅读统计和本地数据。每次展开一组。外观组包含恢复默认显示，电脑同步快捷入口根据组位置展开。保留原版底部图标与黑白风格。
- 阅读器目录使用当前排序、筛选后的章节列表。可以滚动时右侧显示滑块。拖动只请求列表定位，浮窗分行显示目录位置与原章名，避免网站跳号引起混淆。点击章节才走原来的阅读与加载流程。

## 验收

- [最终构建日志](../artifacts/verification/2.2.1/build221-final.log)含两个 APK、R8、资源压缩、lintVitalRelease。JDK 17，Gradle 8.14.6，额外使用 -PsiteReplay 与本机历史站点样本。[38 套件、253 项](../artifacts/verification/2.2.1/tests.csv)通过，无跳过。含空目录、单章、5,000 项坐标映射、倒序含图筛选与设置互斥切换。[Lint](../artifacts/verification/2.2.1/lint-results-debug.txt) 0 错误、72 警告、8 提示，数量与上版相同。
- 授权测试机 22041216C，Android 14。2.2.0 RC3 覆盖至首轮 2.2.1 Release，再覆盖最终 2.2.1 Release。书架 15 本，原在线书 268 章、3%。首轮验证字号 18→19、打开阅读操作再回排版仍为 19，恢复 18。同步表单与找书偏好可展开。在线书从第十章拖至末尾关闭仍为第十章，倒序到顶为第 268 章，筛选单章隐藏滑块，点选后加载第 268 章。
- 最终包复测速读谷搜索「轻泉流响」返回 3 本，来源可展开。确认设置 18sp、四个导航图标、在线目录向前快滑与筛选、本地 TXT 快滑到末尾后关闭仍为第一章。在线书恢复第十章第 1/14 页。测试使用移动网络，产生少量浏览记录和章节缓存。已恢复自动旋转并移除手机临时工具。
- [找书首页](../artifacts/verification/2.2.1/device/find.png) · [最终搜索结果](../artifacts/verification/2.2.1/device/final-author.png) · [最终设置页](../artifacts/verification/2.2.1/device/final-settings.png) · [最终目录拖动](../artifacts/verification/2.2.1/device/final-drag.png) · [全部记录](../artifacts/verification/2.2.1/device/)
- 未做其他机型、大字体、屏幕阅读器、低内存与 5,000 章实机性能验证。未强制构造真站封面失效与超时，也未使用真实账号登录或验证完整电脑同步。Debug 仅构建与签名核验。
