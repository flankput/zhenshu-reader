# 枕书（原阅页）Android 2.2.2 · 交付与交接

2026-12-12，个人使用版，com.yueye.reader，versionCode 25，minSdk 26，targetSdk 36。[设计和根因](APP-2.2.2-ANDROID-DESIGN.md) · [上版](APP-2.2.1-ANDROID-VERIFICATION.md) · [验收目录](../artifacts/verification/2.2.2/)

## 安装与升级

- [Release](../artifacts/yueye-2.2.2-release-debugsigned.apk) 9,216,682 字节，SHA-256 495971a05c33819a6d093758064892e7b43615e480481548e94d3a828a22735c。
- [Debug](../artifacts/yueye-2.2.2-debug.apk) 28,999,013 字节，SHA-256 d7b94684a648ff9f4c58c4294b0d87fbea5361416a33133bd77aafa84070aa17。
- [校验文件](../artifacts/yueye-2.2.2-SHA256.txt) · [包名、签名与 ZIP CRC](../artifacts/verification/2.2.2/packages.json)。两包与 2.2.1 Release 同证书，v2 通过。Release 沿用项目调试密钥、R8 和资源压缩，适合个人原位升级。两种构建共享数据，不能并存。未发布、未推送。
- 已按本轮追加授权将真机 22041216C（Android 14）从归档 2.2.1 Release 原位覆盖至 2.2.2 Release。首次安装时间仍为 12 月 8 日。未卸载或清空数据。[升级前哈希](../artifacts/verification/2.2.2/phone-old-sha.txt) · [升级后哈希](../artifacts/verification/2.2.2/phone-new-sha.txt) · [版本回读](../artifacts/verification/2.2.2/phone-package.txt)。

## 变更

- LibraryScreen 把网页置于根容器最后。WebSiteBrowserScreen 增加主页面错误、超时、重试与销毁回调保护。FindDetail 的书籍原页固定到所选来源。未调整开合书动画和 WebView 安全授权。
- FindWorkspace 将搜索范围与直接打开收藏分开，常用行横滑，管理集中到「全部」。保留最近搜索与下载入口。结果页移除重复标题，来源折叠，失败按站重试，列表统一加载。FindSearch 管理每轮请求、分页、追加顺序与过期响应隔离。
- 沿用原有网站授权、书籍和设置存储，无数据迁移。Web 1.2.0 未改。

## 验收结果

下表链接均为本轮实测证据。旧包、只调整层级的对照包、浏览器专项及搜索开发包的截图用于定位。phone 系列除 old、before 外来自最终 Release。

| 项目 | 结果与证据 |
|---|---|
| 旧版复现与对照 | 旧版失败，修复后通过。旧模拟器点击收藏[前](../artifacts/verification/2.2.2/old-before.png)和[后](../artifacts/verification/2.2.2/old-after.png)截图相同，[HTTP 200](../artifacts/verification/2.2.2/old-http.log)。[只移动挂载点](../artifacts/verification/2.2.2/layout-only.png)后可见。真机[旧原站](../artifacts/verification/2.2.2/phone-old-origin.png)与[新网站首页](../artifacts/verification/2.2.2/phone-source.png)。 |
| 真机书库、阅读与动画 | 通过。[升级前](../artifacts/verification/2.2.2/phone-before.png)与[升级后](../artifacts/verification/2.2.2/phone-after.png)均为 15 本，追更、Favorites 在，在线书 268 章，第十章 3%。[开书](../artifacts/verification/2.2.2/phone-reader.png)恢复 1/14 页，[合书](../artifacts/verification/2.2.2/phone-close-motion.png)回架。 |
| 真机网页 | 通过。[常用行](../artifacts/verification/2.2.2/phone-return-home.png)及[全部收藏](../artifacts/verification/2.2.2/phone-sites.png)均可打开[速读谷](../artifacts/verification/2.2.2/phone-live.png)。首页 → [分类](../artifacts/verification/2.2.2/phone-depth1.png) → [书页](../artifacts/verification/2.2.2/phone-depth2.png)可[滚动](../artifacts/verification/2.2.2/phone-scroll.png)。系统返回依次回到[分类](../artifacts/verification/2.2.2/phone-back1.png)、[首页](../artifacts/verification/2.2.2/phone-back2.png)、[收藏](../artifacts/verification/2.2.2/phone-back3.png)。 |
| 真机结果及详情 | 通过。[NBA](../artifacts/verification/2.2.2/phone-NBA.png)返回 1 本。来源网页关闭后[恢复展开](../artifacts/verification/2.2.2/phone-restored.png)，[书籍原页](../artifacts/verification/2.2.2/phone-book.png)书名和作者一致，× [返回详情](../artifacts/verification/2.2.2/phone-detail-return.png)。更换关键词后[空结果](../artifacts/verification/2.2.2/phone-noresults.png)独立显示。 |
| 真机分页 | 通过。关键词 1 首次 10 本，底部[连续点两次](../artifacts/verification/2.2.2/phone-more.png)，[原位置追加](../artifacts/verification/2.2.2/phone-more-done.png)至[20 本](../artifacts/verification/2.2.2/phone-more-count.png)，本站更多到 30 本，[网页关闭后仍为 30 本](../artifacts/verification/2.2.2/phone-single-return.png)。 |
| 隔离升级 | 通过。Android 13 模拟器由归档 Debug 24 覆盖到最终 Debug 25。[前](../artifacts/verification/2.2.2/data-before.txt)与[后](../artifacts/verification/2.2.2/data-after.txt)七个文件哈希一致。在线书和进度由旧版建立，书单、收藏、历史、偏好和标注使用测试数据。再装同版 Release，可见[书签](../artifacts/verification/2.2.2/reader-bookmarks.png)和[批注](../artifacts/verification/2.2.2/reader-notes.png)。 |
| 模拟器界面 | 通过。[零收藏](../artifacts/verification/2.2.2/empty.png)、[无授权](../artifacts/verification/2.2.2/range-none.png)、[单收藏](../artifacts/verification/2.2.2/one-enabled.png)、[多站横滑](../artifacts/verification/2.2.2/common-scroll.png)、[单删](../artifacts/verification/2.2.2/history-single.png)和[清空](../artifacts/verification/2.2.2/history-clear.png)仅操作合成历史。[软键盘](../artifacts/verification/2.2.2/keyboard.png)、320×560 dp、1.5 倍字、[素白](../artifacts/verification/2.2.2/small.png)及[墨砚](../artifacts/verification/2.2.2/dark-home.png)，[滚动前后对照起点](../artifacts/verification/2.2.2/small-scrolled.png)及[关闭后](../artifacts/verification/2.2.2/small-restored.png)。 |
| 错误和返回 | 通过。[断网全失败](../artifacts/verification/2.2.2/dark-offline.png)、[重试成功](../artifacts/verification/2.2.2/dark-success.png)、[网页断网](../artifacts/verification/2.2.2/dark-web-offline.png)和[重试](../artifacts/verification/2.2.2/dark-web-retry.png)。本地 [503](../artifacts/verification/2.2.2/browser-503.png)、[25 秒超时](../artifacts/verification/2.2.2/slow-end.png)。[工具栏](../artifacts/verification/2.2.2/toolbar-back.png)、[手势后退](../artifacts/verification/2.2.2/gesture-previous.png)与[退出](../artifacts/verification/2.2.2/gesture-exit.png)。 |
| 在线阅读和下载 | 模拟器 Release 通过。断网跳章[保持原位置](../artifacts/verification/2.2.2/reader-failed.png)，联网后[打开章节原页](../artifacts/verification/2.2.2/reader-web.png)，关闭[回到之前的第二章](../artifacts/verification/2.2.2/reader-web-return.png)。真实 TXT [268 章下载完成](../artifacts/verification/2.2.2/emu-download.png)，[入架](../artifacts/verification/2.2.2/emu-shelf.png)及[阅读](../artifacts/verification/2.2.2/download-read.png)。 |

## 构建和复测

JDK 17、Gradle 8.14.6、项目 android/.gradle-home 缓存。站点回放需要 ZHENSHU_SITE_SAMPLE 指向本机旧样本目录。进入 android 运行：

~~~powershell
.\gradlew.bat --offline --max-workers=4 -PsiteReplay :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
~~~

[构建成功](../artifacts/verification/2.2.2/build222.log)。[Debug](../artifacts/verification/2.2.2/tests-Debug.csv)与[Release](../artifacts/verification/2.2.2/tests-Release.csv)各 39 套件、257 项，无失败、错误或跳过。含 WebSiteStoreTest、SiteAdapterTest、OnlineBookTest、ReaderOnlineTest、DownloadTest、SiteReplayTest。新增 FindSearchTest 用模拟来源验证同书合并、作者区分、两站翻页一站到底、重复触发、单站超时重试、全部失败、空结果、取消旧词和撤销来源。完整 [Debug Lint](../artifacts/verification/2.2.2/lint-results-debug.txt) 0 错误 72 警告 8 提示，[Release Lint](../artifacts/verification/2.2.2/lint-results-release.txt) 0 错误 71 警告 8 提示。

[WebView 回归脚本](../android/tools/find_browser_smoke.py)在 Android 13 默认镜像、720×1440、320 dpi、字体 1.0 上使用。在模拟器找书首屏准备可见收藏「本地验证」，地址 http://10.0.2.2:18222/ 。主机 adb 加入 PATH，运行 python android/tools/find_browser_smoke.py emulator-5582，按实际端口替换。脚本启动本地页面并检查可见控件、两层链接、滚动、系统返回及 ×，不安装应用。[最终日志](../artifacts/verification/2.2.2/smoke.log)。首次脚本将整行中心当作短链接，已把测试链接改为整行命中并重跑。首次构建误用缺依赖的缓存，换项目缓存解决。早期 HTTP 503 提示被开始加载回调清掉的问题已修正并复测。

## 边界与下一步

- 无尚未解决的已执行用例失败。真实站点只有速读谷。多站并发和部分失败使用模拟数据，未验证真实跨站切换、不同账号授权、外部浏览器接管和其他厂商系统。未做帧率分析、低内存进程重建或所有历史数据的逐项比对。
- 真机保留原数据，应用可能更新最近阅读时间、网站缓存与 Cookie。未在手机新增下载、清空历史或修改搜站授权。旧版网页会话保护保留，跨会话操作可能要求重新确认。未逐包抓取搜索流量。
- 后续适配第二站时，优先验证多来源选择、异步追加与站点撤权。网络层可补充无敏感信息的请求计数，自动验证关闭网页时不会重复搜索。
