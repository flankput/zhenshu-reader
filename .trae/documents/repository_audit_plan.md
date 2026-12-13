# 枕书项目审查 · 2026-12-12

范围为当前工作树中的 Android 2.0.0、Web 1.2.0、Go 服务 1.1.0，以及构建脚本、测试、样本和说明。既有未提交修改与未跟踪源码一并纳入。第三方依赖、历史安装包和截图按清单检查。未在日用设备上安装或修改书库。

## 验收计划

| ID | 范围 | 验收 |
| --- | --- | --- |
| A | Android BookRepository、BookParser 和分段存储测试 | 未读进度为零。缺失或损坏的快照中止重建并保留可读原书。移除首段后支持重新导入。运行 testDebugUnitTest、assembleDebug、assembleRelease、lintDebug。 |
| W | Web store、分段数据与回归测试 | 书库与设置独立恢复，保留损坏的原始数据和可见提示。重建保留系列键并刷新去重依据。运行 pnpm test、pnpm run typecheck、pnpm run build。 |
| S | Go 扫描与系列顺序、启动说明与 Git 忽略 | 中文数字章节排序正确，扫描失败不把未读取的书标记为缺失。本地数据库和密钥不进入 Git。运行 go test ./...、go vet ./...、git check-ignore。 |
| R | 项目入口、源码、历史材料与构建产物 | 纠正当前 README、移除失效的一次性修补脚本，通过回归和差异检查，在答复中列出需审查的事项。 |

## 修复和验证

- A 通过。分段损坏时终止重建，移除及拆分时延后清理源段，按实际引用复制目录插图。修正未读进度 NaN、移除首段后误判重复、两处 Compose 听书状态读取，以及 gradlew.bat 把构建失败返回为成功。32 套件 208 项通过，Debug、Release、lintDebug 成功。Lint 有 64 条警告和 8 条提示。Release 使用项目原有调试签名。
- W 通过。书库与偏好独立容错，修复同批追加、远端系列键、去重、UTF-8 识别、退出后旧响应恢复登录，以及 PDF.js 变换矩阵读取。分段查询限定主键范围，避免在有 IndexedDB 时再缓存整份正文。React 单独打包后，默认生产构建通过。17 个文件 118 项通过，类型检查通过。Chrome 临时环境验证 IndexedDB 排序和相邻书籍的删除隔离。PDF 新回归使用模拟操作列表。
- S 通过。改进中文数字章序、扫描出错处理、目录循环、图文包范围和成员下载路径校验。启动脚本遵守配置文件的监听地址并传递退出码。Go 六个测试包、go vet、编译均通过。隔离配置验证默认地址来源和显式覆盖，未使用个人书库。已确认本地服务密钥、数据库、配置被 Git 忽略，示例配置可跟踪。
- R 通过。核对 16 个合成样本的 SHA-256，更新三处 README，移除会将合法 Kotlin 双反斜杠整体替换的一次性脚本。Git 差异检查按 Windows CRLF 处理。

## 待审查

| 顺序 | 位置 | 风险与决策 |
| --- | --- | --- |
| 1 | Android data/BookStore.kt 的 rematerializeLocked 和 applyChapterEdits | source.txt 和 meta.json 依次替换，写入中断可能出现新正文搭配旧索引。建议先用磁盘写满、进程中断模拟验证，再决定是否采用双版本目录及恢复记录。 |
| 2 | Android data/BookStore.kt 的 mergeBooks、rematerializeLocked | 追加或合并按原始快照重建并清除自定义目录标记。自定义排序、改名和删章可能被重置。需决定自动重放编辑还是在冲突时由用户选择。合并后源书笔记、书签和听书位置的归属也需明确。 |
| 3 | Android sync/SyncCoordinator.kt 的 persistUpdatedSession、syncNow、syncRemoteSeries | 退出、令牌刷新和多段下载有并发窗口，需模拟延迟响应、连续刷新和切换账号。Android 和 Web 下载还应核对目录摘要、响应摘要与实收字节不一致时的重试策略。 |
| 4 | src/store.tsx、src/lib/imageStore.ts | 进度变化仍会序列化整库，清理图片仍会扫描所有图片。分段、插图和书库分属不同存储，配额耗尽时可能出现孤立资源。迁移到按书存储前需验证旧数据兼容和断电恢复。 |
| 5 | Android core/SeriesTitleParser.kt、src/lib/series.ts、server/internal/series/series.go | Android 支持紧贴书名的数字尾号，另两端的归并规则不同。统一规则会改变已有系列键，需先决定同名书和旧进度如何迁移。 |
| 6 | android/app/build.gradle.kts、network_security_config.xml、server/internal/config/config.go | 当前 Release 使用调试签名，Android 允许 HTTP，服务默认监听所有网卡并允许任意跨域来源。需按个人局域网或公开发行决定签名与连接策略。 |
| 7 | artifacts/、PRODUCT.md、TESTING.md、android/build-debug.sh | 31 个历史 APK 合计约 622 MiB，早期文档与当前功能有差异，Bash 脚本带本机固定路径。待决定历史包的保留范围及跨机器构建要求。 |

未覆盖真机升级、连续听书、真实 Drive、跨设备断网恢复、超大书库耗时、损坏文件的全部变体和 Windows 符号链接权限组合。
