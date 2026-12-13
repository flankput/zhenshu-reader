# 枕书 Android 2.2.0 · 网站适配与真实响应验证

2026-12-12（上海时间）。范围限于用户指定的速读谷公开页面。站点持续更新，以下数字只描述采样时刻。应用不包含样本书、预置收藏或推荐站点。

## 真实网站验证

在 Windows 上先读取原始 HTML，按页面实际表单和锚点发起 GET。另用 JDK 17、jsoup 1.18.3 和 Kotlin 编译项目的 Sites、SiteHttp、Sudugu、下载文本处理及 BookParser 做联网调用与回放。独立 JVM 中仅将 Android CookieManager 桥接成无 Cookie 状态，未连接手机，未启动 WebView，未安装 APK。实测不涉及登录、付费或验证绕过。

| 项目 | 实际行为与结果 |
| --- | --- |
| 网站与搜索 | [首页](https://www.sudugu520.com/)指向[搜索表单](https://www.sudugu520.com/i/so.aspx)。表单为 GET，action 是相对地址 sor.aspx，字段 key。[书名查询](https://www.sudugu520.com/i/sor.aspx?key=神宠供应商)返回 1 项，[作者查询](https://www.sudugu520.com/i/sor.aspx?key=轻泉流响)返回 3 项。两者通过生产网络代码再次验证。 |
| 分页和无结果 | [短关键词查询](https://www.sudugu520.com/i/sor.aspx?key=神)首屏 10 项，显示 1/16，下一页链接含 p=2。真实 HTML 回放解析出 next=2。不存在的完整关键词返回共 0 本。未遍历全部搜索页。 |
| 目录和下载入口 | [神宠供应商目录](https://www.sudugu520.com/275/)首次解析 264 项，开头、末尾与开始阅读、最新章相符。[下载页](https://www.sudugu520.com/275/txt.html)给出 1 份 TXT，实际锚点为 [/txt/?id=275&p=1](https://www.sudugu520.com/txt/?id=275&p=1)。返回 HTTP 200，application/octet-stream，UTF-8，分块传输且附件名带章范围。未提供服务端 SHA-256，实收字节指纹见下表。 |
| 多分卷 | 由作者结果进入[另一部作品的目录](https://www.sudugu520.com/773/)及[下载页](https://www.sudugu520.com/773/txt.html)。真实 HTML 解析出 714 个目录项，卷 1 覆盖 1–500，卷 2 覆盖 501–714。只核实入口、排序与标题切片，未整本下载第二部作品。站点卷范围以目录位置计，包括公告，标题中的章号存在跳号、重号。 |
| 跨页章节 | 第 264 章按“下一页”依次读取[首页](https://www.sudugu520.com/275/1996132.html)、[第 2 页](https://www.sudugu520.com/275/1996132-2.html)、[第 3 页](https://www.sudugu520.com/275/1996132-3.html)、[第 4 页](https://www.sudugu520.com/275/1996132-4.html)。4 页共 99 段，按换行拼接长 3,345 个 UTF-16 代码单元。恢复 TXT 的 CRLF 和段首缩进后，全部段落在真实 TXT 中连续逐字匹配，覆盖首尾、三处接缝和顺序。再次联机读取原章与该结果完全一致。 |
| 真实更新 | 后一次 Sites.detail 已返回 268 项，原有 264 项的标题与 URL 逐项相等。独立 JVM 直接提取并编译 OnlineIndex.kt 中 OnlineMeta 和 compare 原方法，旧目录比较新详情返回空冲突，新增 4 项。Sites.chapter 成功加载新的末章，返回 3,141 个 UTF-16 代码单元。此处只验证目录比较和抓取，未模拟用户点击并持久化追更状态。 |
| 首章预览 | 从新版目录“开始阅读”进入[首章](https://www.sudugu520.com/275/311572.html)，再按页内链接依次采集[第 2 页](https://www.sudugu520.com/275/311572-2.html)、[第 3 页](https://www.sudugu520.com/275/311572-3.html)、[第 4 页](https://www.sudugu520.com/275/311572-4.html)。全部 HTTP 200，共 185 段，按 TXT 格式连接后在新版原文件中连续逐字匹配。第 4 页指向下一章，未将其拼入。 |
| 解析 | 两次真实 TXT 均经过 Sites.normalize 校验和清理，再由 BookParser.parse 生成 264、268 章。Android 书架、阅读交互与设备上的网络行为需另验。 |

| 用户指定样本 | 字节 | 实收 SHA-256 |
| --- | ---: | --- |
| 首次，curl 下载 | 2,985,672 | `098c2be2d60c718983ef1d0690a4ab1a44b507c40e55a078188b2063376f83fe` |
| 再次，Sites.download 下载 | 3,026,180 | `bda9219f63be12a6ec63092533d109ce97bba4b081ce524fdced696bb347e2ab` |

实收摘要可验证本地文件是否被更改。网站未发布可信摘要时，无法单凭此值证明远端原件完整。原始 HTTP 响应、下载文件及正文不随仓库分发。

## 实现与扩展

代码目录为 [online](../android/app/src/main/kotlin/com/yueye/reader/online/)。所有站点请求均由用户行为触发。站点收藏和授权由界面与仓储管理，适配器注册表只决定能力。

1. 先核实站点公开页面的表单字段、结果和翻页、书籍稳定编号、目录锚点及可下载范围。确认授权条件和登录流程，不采用推测的接口。
2. 为该站创建实现 [SiteAdapter](../android/app/src/main/kotlin/com/yueye/reader/online/Sites.kt) 的对象，使用明确的 HTTPS 主机名，将其加入 Sites.adapters。不要给默认收藏列表添加数据。结果、详情、分卷与章节共用 [SiteModels](../android/app/src/main/kotlin/com/yueye/reader/online/SiteModels.kt)。
3. 参照 [Sudugu](../android/app/src/main/kotlin/com/yueye/reader/online/SiteSudugu.kt)，将 HTML 解析与传输分开。searchUrl 只生成经表单核实的本站搜索请求。results 提取书名、作者、最新章和可信来源。detail 以整份目录为基准，检查首末、重复、链接归属和分卷连续性。找不到可靠下载入口时保留可用的在线目录和失败原因。
4. chapter 必须确认页序、前后页关系、章标识与标题，遇缺页、循环、跨章或验证页抛出 SiteVerificationException，不提交部分正文。现有实现限制每章 64 页、50 万字符。未适配网站仅检查当前页的可读区域，检测到疑似分页即拒绝保存，其他情况需用户审阅后确认单篇。
5. TXT 入口由 verifyVolume 检查站点格式与完整性标志，normalize 逐行对照作者、书名、目录及正文，向本地导入管道输出清理后的文本。现有管道只接收经验证的纯文本。不同格式需先扩展验证与存储流程。
6. 复用 [SiteHttp](../android/app/src/main/kotlin/com/yueye/reader/online/SiteHttp.kt) 进行同源传输，不执行网页脚本，不跟随自动重定向。登录状态仅按当前 HTTPS 地址读取，响应前后核对 Cookie 和会话代次。请求间隔至少 450 毫秒，同时最多 2 个，单页上限 2 MiB，单卷上限 12 MiB。下载任务可通过 DownloadRoute 固定 Android 网络。新增站点若需要额外登录状态识别，先单独验证，无法确认时保持待验证。
7. 用本地构造的响应补充可重复测试。实站验证另行按授权执行，记录访问日期、章数、可用摘要和失败条件，避免将完整作品或 Cookie 写入测试资源。

## 可重复验证与边界

[SiteAdapterTest](../android/app/src/test/kotlin/com/yueye/reader/online/SiteAdapterTest.kt) 独立 JUnit 运行 11 项通过，覆盖撤销搜索授权、旧会话、来源和关键词编码、去重、搜索与分页、目录和分卷、缺卷与重复、跨页拼接及异常、通用识别、响应类型与摘要。常规回归可在 android 目录执行 `.\gradlew.bat :app:testDebugUnitTest --tests com.yueye.reader.online.SiteAdapterTest`。

真实站点验证不覆盖 Android TLS 环境、Cookie 生命周期、账号识别、强杀恢复、仅 Wi-Fi 下载时网络切换、验证码交互、设备端 APK 压缩兼容性。网页模板或限制变更后可能需要重新适配。
