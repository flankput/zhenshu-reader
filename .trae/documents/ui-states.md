# 阅页 MVP 原型：状态、可访问性与测试契约

> 配套 [design-brief.md](design-brief.md)。视觉基线已锁定用户选中的 [canon](../../.impeccable/mocks/decision/canon.html)：白底、主色 `#356859`、品牌 / 头像、继续阅读卡、双列封面、底部三项导航；日间默认纯白，护眼淡米色、夜间深灰高对比均实际可选。本文件定义四主流程必须覆盖的页面状态、可访问名称、`data-testid` 与可观察断言。技术实现可调整结构，但测试标识和语义不能丢失。所有 Drive 数据均为合成样例。

## 1. 全局规则

### 1.1 触控与布局

- 视口基线：390×844 CSS px；顶部状态栏安全区 24dp、底部手势安全区约 24dp。
- 所有可点击元素触控区 ≥48×48dp；列表行 ≥64dp；图标视觉尺寸可以更小，但热区不能缩小。
- 左右页面边距以 canon 为准 22dp，窄屏 16dp；正文 20–24dp；书架两列，列间距 16dp、行间距 24dp、封面高 146dp、书脊式圆角 `5px 10px 10px 5px`。
- 页面无水平溢出；200% 文字缩放后仍可滚动、可操作，不裁切关键按钮。
- 焦点必须可见；面板打开时聚焦内部，关闭后焦点回触发按钮；Esc 可关闭模态面板。
- 状态不能只用颜色：加载/错误/选中/离线必须同时有文字或图标。
- 尊重 `prefers-reduced-motion`，关闭非必要位移动效。

### 1.2 可访问名称与角色

| 元素 | 角色 | 可访问名称规则 |
|---|---|---|
| 底部导航 | `navigation`，当前项 `aria-current="page"` | 「书库」「导入」「设置」 |
| 图标按钮 | `button` | 动词 + 对象，如「打开章节目录」「关闭章节目录」 |
| 书籍封面卡 | `button` 或列表项内按钮 | 「阅读《书名》」，不要把装饰封面再读一遍 |
| 文件复选框 | `checkbox` | 「选择《书名》」；不可选时用 `disabled` 并附原因 |
| 主题选项 | `radio` / 可访问分段按钮 | 「日间主题，纯白」「护眼主题，淡米色」「夜间主题，深灰」 |
| 开关 | `switch` | 「屏幕常亮（原型模拟）」 |
| 进度 | `progressbar` | 有名称「《书名》导入进度」与 `aria-valuenow` |
| 轻提示 | `status` / `aria-live="polite"` | 不抢焦点 |
| 错误 | `alert` 或含 `role="alert"` 的结果卡 | 标题 + 原因 + 下一步 |
| 对话框 | `dialog` + `aria-modal="true"` | 有标题，焦点限制在内部 |

### 1.3 测试标识命名

- 使用 `data-testid`，采用 `对象.动作` 或 `页面.对象` 的点分结构，全小写英文与连字符。
- 动态项使用稳定 ID 后缀：`book-card-{bookId}`、`drive-file-row-{fileId}`、`import-task-{taskId}`、`chapter-row-{chapterId}`。
- 同一页面不重复静态标识；列表模板标识用于同类项。测试用 `getByTestId('book-card')` 后按书名 / ID 过滤。
- 图标必须有 `aria-label`；有可见文字的按钮不必把 `data-testid` 重复到内部文本。
- 关键区域同时给 `data-testid` 与语义角色，避免测试只能依赖颜色或 CSS 类名。

## 2. 全局反馈状态

| ID | 状态 | 触发条件 | 界面内容 | 主操作 | 测试标识 / 断言 |
|---|---|---|---|---|---|
| G01 | 在线 | 默认 | 不显示离线条 | — | `offline-banner` 数量为 0 |
| G02 | 离线 | 设置中原型工具切换模拟离线 | 图标 +「离线模式：已保存的书仍可阅读」 | 可关闭；离线时导入说明不可用 | `offline-banner` 可见且含文字 |
| G03 | 全局加载 | 初次读取本地书库 | 骨架卡 +「正在打开书库」 | 不提供重复点击 | `library-loading` 可见 |
| G04 | 全局错误 | 本地数据读取失败 | 错误卡 + 重试 + 清空损坏数据 | 重试 | `global-error`、`retry-global` |
| G05 | 权限/能力说明 | 点击 Drive 权限说明或常亮说明 | 面板列出模拟与真实能力差异 | 「知道了」 | `capability-sheet`、`capability-close` |
| G06 | 轻提示成功 | 设置保存、恢复默认等 | 短文字，不遮挡主按钮 | 自动消失 | `toast-success` |
| G07 | 轻提示错误 | 非阻塞错误 | 图标 + 原因，持续可读 | 可重试 | `toast-error` |

## 3. 书库流程

### 3.1 页面与导航

| 标识 | 元素 | 可访问名称 / 内容 |
|---|---|---|
| `app-shell` | 手机外框 / 应用根 | 无名称，仅测试定位 |
| `bottom-nav` | 底部导航 | `navigation`，名称「主导航」 |
| `nav-library` | 书库目的地 | 「书库」 |
| `nav-import` | 导入目的地 | 「导入」 |
| `nav-settings` | 设置目的地 | 「设置」 |
| `library-screen` | 书库根 | `main`，名称「书库」 |
| `library-title` | 品牌字 | 「阅页」；页面标题另见 `library-page-title` |
| `library-page-title` | 页面标题 | 「我的书架」 |
| `profile-avatar` | 头像 | 「我」，关于 / 账户入口，48dp 热区 |
| `library-search-button` | 搜索按钮 | 「搜索书籍」 |
| `library-sort-button` | 排序按钮 | 「排序书籍」 |
| `library-search-input` | 搜索框 | 名称「搜索书籍」 |
| `library-sort-menu` | 排序菜单 | 最近阅读 / 书名 |
| `library-grid` | 书架网格 | 列表语义 |

### 3.2 状态矩阵

| ID | 状态 | 前置 / 触发 | 界面与行为 | 测试标识与可观察断言 |
|---|---|---|---|---|
| L01 | 加载 | 首次打开或刷新读取本地状态 | 显示 2–4 个封面骨架与「正在打开书库」 | `library-loading` 可见；`library-grid` 尚未可用 |
| L02 | 首次空书库 | 无书籍 | 说明「书库还是空的」+「导入第一本书」+「载入样例书籍」 | `library-empty` 可见；两个操作均可点击 |
| L03 | 清空后空书库 | 设置中清空样例数据 | 空状态文案区分「已清空样例数据」 | `library-empty` 含「已清空」 |
| L04 | 有书 | 已导入至少一本书 | 继续阅读 + 书架；书名、章节 / 进度可见 | `book-card` 数量与数据一致 |
| L05 | 有最近阅读 | 阅读过书籍 | 顶部继续阅读卡显示书名、章节、进度 | `continue-card`、`continue-button` 可见 |
| L06 | 无最近阅读 | 有书但从未打开 | 不显示继续阅读卡；书架保持首屏主体 | `continue-card` 数量为 0 |
| L07 | 搜索无结果 | 输入不存在书名 | 空结果 +「清除搜索」 | `library-search-empty`、`clear-search` 可见 |
| L08 | 搜索有结果 | 输入书名片段 | 网格只显示匹配书 | `book-card` 数量正确；无匹配项不可见 |
| L09 | 排序切换 | 点击排序选「书名」 | 书架按书名排序，菜单显示选中态 | `sort-menu-book-title` 有选中态 |
| L10 | 封面回退 | 书籍无封面 | 标题封面 +「无封面」文字或可访问说明 | 对应 `book-card-{id}` 内可见完整书名 |
| L11 | 合成封面 | 书籍有样例封面 | 显示样例封面，不声称真实用户素材 | 封面 `img` 有名称；书籍卡可点击 |
| L12 | 离线可读 | 离线且书籍已保存 | 离线条 + 书籍仍显示「已保存」 | `offline-banner` 可见；点击书籍可进入 |
| L13 | 离线未保存占位 | 离线且存在异常未完成书 | 该书显示「未完成」且不可进入阅读 | `book-card-{id}` 含「未完成」；按钮禁用 |
| L14 | 删除确认 | 书籍详情点击删除 | 对话框说明会移除进度，取消 / 删除 | `delete-dialog`、`confirm-delete`、`cancel-delete` |
| L15 | 删除成功 | 确认删除 | 书籍从网格、继续阅读、目录引用中移除 | 对应 `book-card-{id}` 不存在；`toast-success` 可见 |
| L16 | 删除失败 | 模拟存储失败 | 对话框内或错误条显示原因，书籍保留 | `delete-error` 可见；书籍仍存在 |
| L17 | 详情加载 | 打开书籍详情 | 面板骨架，不显示错误动作 | `book-detail-loading` 可见 |
| L18 | 详情错误 | 数据缺失 | 说明无法打开，提供回书库 | `book-detail-error` 可见 |

### 3.3 控件清单

| `data-testid` | 可访问名称 | 类型 / 行为 |
|---|---|---|
| `continue-card` | 「继续阅读」区域 | 容器 |
| `continue-button` | 「继续阅读《书名》」 | 主按钮 |
| `import-first-book` | 「导入第一本书」 | 跳导入 |
| `load-sample-books` | 「载入样例书籍」 | 写入合成样例 |
| `book-card` | 「阅读《书名》」 | 书籍按钮模板 |
| `book-card-{bookId}` | 「阅读《书名》」 | 稳定单书定位 |
| `book-title` | 书名 | 文本 |
| `book-progress` | 「已读 36%」等 | 文本 |
| `book-cover` | 合成封面 / 标题封面 | 146dp 高、书脊式圆角；来源按同目录 cover → 正文首图 → 标题兜底 |
| `book-cover-fallback` | 「无封面」说明 | 与封面同尺寸；无手动换封面入口 |
| `book-offline-badge` | 「已保存到本机」 | 状态徽标 |
| `book-more-button` | 「《书名》的更多操作」 | 打开详情 |
| `book-detail-sheet` | 「《书名》的详情」 | 底部面板 |
| `book-detail-read` | 「继续阅读《书名》」 | 主按钮 |
| `book-detail-delete` | 「删除《书名》」 | 危险按钮 |
| `delete-dialog` | 「删除《书名》？」 | 确认对话框 |
| `confirm-delete` | 「确认删除」 | 危险确认 |
| `cancel-delete` | 「取消」 | 关闭确认 |
| `delete-error` | 「删除失败」 | 错误区域 |

## 4. Drive 模拟授权 / 选择 / 导入流程

### 4.1 页面骨架标识

| `data-testid` | 可访问名称 / 内容 |
|---|---|
| `import-screen` | `main`，名称「导入书籍」 |
| `import-title` | 「导入书籍」 |
| `prototype-badge` | 「原型样例 · 不会连接真实 Google」 |
| `drive-auth-screen` | 未登录 / 授权说明根 |
| `drive-auth-title` | 「连接 Google Drive」 |
| `drive-auth-description` | 权限与模拟说明 |
| `drive-auth-start` | 「模拟授权」 |
| `drive-auth-cancel` | 「暂不连接」 |
| `drive-account-card` | 样例账号卡 |
| `drive-account-email` | `reader.prototype@example.com` |
| `drive-permission-list` | 权限清单 |
| `drive-permission-note` | 浏览器原型不连接真实 Google 的说明 |
| `drive-allow` | 「允许模拟授权」 |
| `drive-deny` | 「拒绝」 |
| `drive-logout` | 「退出模拟账号」 |
| `drive-browser-screen` | 文件浏览根 |
| `drive-path` | 当前路径面包屑 |
| `drive-path-root` | 「我的 Drive」 |
| `drive-search-input` | 「搜索 Drive 文件」 |
| `drive-filter-supported` | 「仅显示支持的格式」 |
| `drive-file-list` | 文件 / 文件夹列表 |
| `drive-file-row` | 文件行模板 |
| `drive-file-row-{fileId}` | 「选择《文件名》」或「打开文件夹《名》」 |
| `drive-file-checkbox` | 选择文件复选框 |
| `drive-file-meta` | 类型、大小 / 书籍与图片数量 |
| `drive-file-disabled-reason` | 不支持原因 |
| `drive-selection-bar` | 底部选择摘要 |
| `drive-selection-count` | 「已选 2 本书 · 3 个文件」 |
| `drive-clear-selection` | 「清空选择」 |
| `drive-import-confirm` | 「导入 2 本书」 |
| `import-progress-screen` | 导入进度根 |
| `import-progress-title` | 「正在导入」 |
| `import-task` | 单书任务模板 |
| `import-task-{taskId}` | 单书任务 |
| `import-task-progress` | `progressbar`，「《书名》导入进度」 |
| `import-task-stage` | 扫描 / 下载 / 解析 / 关联图片 / 保存 |
| `import-cancel-one` | 「取消导入《书名》」 |
| `import-cancel-all` | 「取消全部导入」 |
| `import-cancel-dialog` | 「取消本次导入？」 |
| `import-cancel-confirm` | 「确认取消」 |
| `import-cancel-dismiss` | 「继续导入」 |
| `import-result-screen` | 导入结果根 |
| `import-result-card` | 单书结果模板 |
| `import-result-card-{taskId}` | 单书结果 |
| `import-result-title` | 成功 / 部分失败 / 导入失败 / 已取消 |
| `import-result-reason` | 原因 |
| `import-update-preserved` | 「已更新，阅读进度已保留」 |
| `import-progress-fallback` | 「原章节已变化，已定位到最接近章节」 |
| `import-result-read` | 「阅读《书名》」 |
| `import-result-retry` | 「重试《书名》」 |
| `import-result-done` | 「完成」 |
| `import-result-back-library` | 「返回书库」 |

### 4.2 状态矩阵

| ID | 状态 | 触发 / 前置 | 界面与行为 | 测试标识与断言 |
|---|---|---|---|---|
| D01 | 未登录说明 | 首次进入导入或退出模拟账号 | 说明 Drive 权限、原型不连接真实 Google | `drive-auth-screen` 可见；`prototype-badge` 含「不会连接」 |
| D02 | 授权加载 | 点击模拟授权后短暂等待 | 按钮禁用 +「正在准备模拟授权」 | `drive-auth-loading` 可见；不可重复提交 |
| D03 | 授权账号确认 | 模拟授权加载完成 | 样例账号、权限清单、允许 / 拒绝 | `drive-account-card` 可见；邮箱为合成地址 |
| D04 | 授权允许 | 点击允许 | 写入模拟登录态，进入文件浏览 | `drive-browser-screen` 可见；无真实网络跳转 |
| D05 | 授权拒绝 | 点击拒绝 | 回未登录说明，显示「未授权，仍可浏览样例书籍」 | `drive-auth-denied` 可见；未写登录态 |
| D06 | 授权错误 | 模拟 OAuth 错误开关 | 错误卡 + 重试 + 返回 | `drive-auth-error`、`drive-auth-retry` 可见 |
| D07 | 授权取消 | 未登录页点暂不连接 | 返回导入首页或书库，不写登录态 | `drive-auth-screen` 不再显示授权确认 |
| D08 | Drive 根目录 | 授权成功 | 样例文件夹与支持 / 不支持文件 | `drive-path-root` 可见；列表行齐全 |
| D09 | 子目录 | 打开「小说」文件夹 | 面包屑更新，显示 MD / TXT / images | `drive-path` 含「小说」 |
| D10 | 返回上级 | 点击面包屑或返回 | 回上一级，保留已选文件 | `drive-file-list` 更新；`drive-selection-count` 不变 |
| D11 | 单文件选择 | 勾选 TXT / MD | 复选框选中，底部摘要更新 | `drive-file-checkbox` 选中；计数 +1 |
| D12 | 文件夹选择 | 勾选含 2 本书与图片的文件夹 | 摘要显示「2 本书、5 张图片」 | `drive-selection-count` 文本正确 |
| D13 | 不支持格式 | 点击或尝试选择 PDF | 不可选 +「首版仅支持 TXT / Markdown」 | 对应行 `disabled`；原因可见 |
| D14 | 空文件夹 | 打开空文件夹 | 空状态 + 返回上级 | `drive-folder-empty` 可见 |
| D15 | 搜索无结果 | 输入不存在文件名 | 空结果 + 清除搜索 | `drive-search-empty` 可见 |
| D16 | 未选确认 | 0 项点击导入区域 | 主按钮禁用 | `drive-import-confirm` 为 `disabled` |
| D17 | 离线导入 | 离线状态点击导入 | 说明需联网选择 Drive 文件；可回书库 | `drive-offline-error` 可见 |
| D18 | 导入等待 | 确认导入 | 任务列表出现「等待中」 | `import-task` 可见；`import-cancel-all` 可用 |
| D19 | 扫描阶段 | 模拟任务开始 | 扫描文件与章节，阶段文字更新 | `import-task-stage` 含「扫描」 |
| D20 | 下载阶段 | 扫描完成 | 显示模拟百分比，不标真实速率 | `import-task-progress` 有 `aria-valuenow` |
| D21 | 解析阶段 | 下载完成 | 显示「正在自动分章」与章节数 | `import-task-stage` 含「解析」 |
| D22 | 图片关联 | MD 含相对 images 引用 | 显示「正在关联 5 张图片」 | `import-task-stage` 含「图片」 |
| D23 | 保存阶段 | 解析 / 图片完成 | 显示「正在保存到本机」 | `import-task-stage` 含「保存」 |
| D24 | 全部成功 | 所有任务完成 | 成功结果，新书加入书库；重复来源显示已更新且不新增重复卡 | `import-result-title` 含「成功」；新书 `book-card` 增加或原卡保持唯一 |
| D24a | 重复导入更新 | 相同稳定来源再次导入 | 更新正文、章节、图片与封面，保留进度；结果含「已更新，阅读进度已保留」 | 书库卡片数不变；`import-update-preserved` 可见；进度前后一致 |
| D24b | 更新后章节失效 | 更新内容删除了原章节 | 回退到最接近有效章节并提示 | `import-progress-fallback` 可见；进度记录仍指向有效章节 |
| D24c | 文件夹去重 | 文件夹与其中文件同时被选 | 按稳定来源去重，不重复导入 | `drive-selection-count` 与任务列表数量一致 |
| D25 | 单书失败 | 某任务模拟失败 | 失败原因 + 重试该书 | `import-result-card-{id}` 含错误图标 / 文字 |
| D26 | 部分失败 | 多任务中一项失败 | 成功项保留，失败项可重试 | 标题含「部分失败」；成功项 `import-result-read` 可见 |
| D27 | 全部失败 | 所有任务失败 | 错误说明 + 重试 + 返回选择 | `import-result-title` 含「导入失败」 |
| D28 | 取消确认 | 导入中点取消 | 对话框说明已成功项会保留 | `import-cancel-dialog` 可见 |
| D29 | 取消完成 | 确认取消 | 已成功项保留，未完成项「已取消」 | 标题含「已取消」；任务状态正确 |
| D30 | 刷新恢复 | 导入结果后刷新 | 从本地任务记录恢复结果 | 结果页重新出现；不显示仍在下载 |
| D31 | 重试成功 | 失败项点击重试 | 只重试失败书，成功项不重复 | 任务数正确；最终结果成功 |
| D32 | 缺图部分失败 | MD 引用不存在图片 | 正文可读，缺失图片有占位；结果提示资源缺失 | 阅读器 `reader-image-error` 可见 |
| D33 | 超大文件提示 | 选择超阈值样例 | 导入前提示体积与模拟限制，不伪装真实性能 | `drive-file-size-warning` 可见 |
| D34 | 空文件 | 完全空白的 TXT / Markdown | 可识别错误，不生成空白成功书 | `import-result-reason` 含「未找到正文」 |
| D35 | TXT 保守分章 | 正文含第X章 / 卷 / 回、纯数字与数字正文 | 仅明确章节标记拆章；纯数字不拆；无标记文本作为单章书 | `chapter-row` 数量符合规则；单章书目录有 1 项 |
| D36 | Markdown 保守分章 | 含一、二级与三级标题 | 仅一、二级标题拆章；三级及以下保留正文 | `chapter-row` 数量符合规则 |
| D37 | 封面 cover 优先 | 同目录存在有效 cover 图片 | 使用 cover，即使正文首图不同 | `book-cover` 来源为 cover |
| D38 | 封面首图次之 | 无 cover，正文有有效图片 | 使用第一张有效正文图片 | `book-cover` 来源为首图 |
| D39 | 封面标题兜底 | 无 cover、无首图或图片损坏 | 生成标题封面并保留「无封面」说明 | `book-cover-fallback` 可见 |
| D40 | 封面随更新 | 重复导入后封面资源变化 | 按 cover → 首图 → 标题规则重新确定 | 卡片唯一；`book-cover` 来源更新 |
| D41 | 不提供换封面 / 分享 | 查看书籍详情 | 不存在手动换封面、截图或分享入口 | 页面无对应控件；测试不得按书城惯例查找 |

## 5. 图文阅读器流程

### 5.1 控件清单

| `data-testid` | 可访问名称 / 内容 |
|---|---|
| `reader-screen` | 阅读器根；全屏，无底部主导航 |
| `reader-book-title` | 书名 |
| `reader-chapter-title` | 当前章节标题 |
| `reader-toolbar` | 顶部工具栏 |
| `reader-back` | 「返回书库」 |
| `reader-toc-button` | 「打开章节目录」 |
| `reader-settings-button` | 「打开阅读设置」 |
| `reader-content` | 正文滚动区域 |
| `reader-chapter-body` | 当前章正文 |
| `reader-paragraph` | 段落模板 |
| `reader-image` | 正文图片模板 |
| `reader-image-{imageId}` | 说明文本作为可访问名称 |
| `reader-image-error` | 「图片加载失败」+ 重试 |
| `reader-image-retry` | 「重新加载图片」 |
| `reader-prev-chapter` | 「上一章」 |
| `reader-next-chapter` | 「下一章」 |
| `reader-progress-text` | 「第 3 章 / 共 128 章 · 已读 36%」 |
| `toc-sheet` | 「章节目录」底部面板 |
| `toc-title` | 「章节目录」 |
| `toc-search-input` | 「搜索章节」 |
| `toc-list` | 章节列表 |
| `chapter-row` | 章节行模板 |
| `chapter-row-{chapterId}` | 「第 N 章 标题」 |
| `chapter-current` | 当前章标记「正在阅读」 |
| `toc-empty` | 无章节 / 搜索无结果 |
| `toc-close` | 「关闭章节目录」 |
| `image-viewer` | 「查看插图」全屏浮层 |
| `image-viewer-image` | 放大图片 |
| `image-viewer-caption` | 图片说明 |
| `image-viewer-close` | 「关闭插图」 |
| `reader-settings-sheet` | 阅读设置底部面板 |
| `reader-font-decrease` | 「减小字号」 |
| `reader-font-size-value` | 当前字号 |
| `reader-font-increase` | 「增大字号」 |
| `reader-line-height-compact` | 「行距：紧凑」 |
| `reader-line-height-standard` | 「行距：标准」 |
| `reader-line-height-relaxed` | 「行距：宽松」 |
| `reader-theme-day` | 「日间主题」 |
| `reader-theme-sepia` | 「护眼主题」 |
| `reader-theme-night` | 「夜间主题」 |
| `reader-keep-awake-switch` | 「屏幕常亮（原型模拟）」 |
| `reader-settings-reset` | 「恢复默认阅读设置」 |
| `reader-settings-close` | 「关闭阅读设置」 |

### 5.2 状态矩阵

| ID | 状态 | 触发 / 前置 | 界面与行为 | 测试标识与断言 |
|---|---|---|---|---|
| R01 | 正文加载 | 首次进入书 | 骨架段落 + 章节标题 | `reader-loading` 可见 |
| R02 | 加载失败 | 书籍数据损坏 | 错误卡 + 重试 + 返回 | `reader-error` 可见 |
| R03 | 正常阅读 | 加载完成 | 正文、当前章、进度；工具栏默认隐藏 | `reader-content` 可见；`reader-toolbar` 隐藏 |
| R04 | 工具栏显示 | 点击正文中央 | 返回、目录、设置出现 | `reader-toolbar` 可见 |
| R05 | 工具栏隐藏 | 再点正文或滚动 | 工具栏隐藏，正文位置不变 | `reader-toolbar` 不可见 |
| R06 | 目录打开 | 点击目录 | 底部面板，当前章高亮 | `toc-sheet` 可见；`chapter-current` 可见 |
| R07 | 目录搜索 | 输入章节关键词 | 列表实时过滤 | `chapter-row` 数量正确 |
| R08 | 目录无结果 | 搜索不存在章节 | 空结果 + 清除搜索 | `toc-empty` 可见 |
| R09 | 目录跳章 | 选择章节 | 关闭面板，正文切到目标章 | `reader-chapter-title` 为目标标题 |
| R10 | 下一章 | 点击下一章 | 章节 +1，正文置顶或恢复该章历史位置 | 章节标题更新；进度文本更新 |
| R11 | 上一章 | 点击上一章 | 章节 -1 | 章节标题更新 |
| R12 | 首章边界 | 第一章点上一章 | 按钮禁用 +「已是第一章」 | `reader-prev-chapter` 为 `disabled` |
| R13 | 末章边界 | 末章点下一章 | 按钮禁用 +「已是最后一章」 | `reader-next-chapter` 为 `disabled` |
| R14 | 恢复进度 | 离开后重新进入 | 恢复章节与相对滚动位置 | 章节标题一致；进度百分比近似一致 |
| R15 | 无历史进度 | 新书首次进入 | 从第一章开头进入 | 当前章为第 1 章 |
| R15a | TXT 分章 | 第X章 / 卷 / 回与纯数字混合样例 | 仅章节标记拆章；纯数字保留正文；无标记文本为单章 | `chapter-row` 数量符合规则；单章书可进入 |
| R15b | Markdown 分章 | 一、二、三级标题混合样例 | 一、二级拆章；三级及以下不拆 | `chapter-row` 数量符合规则 |
| R16 | 图片加载 | 图片接近视口 | 占位 → 图片，正文不塌陷 | `reader-image` 可见且可访问名称正确 |
| R17 | 图片失败 | 模拟缺图 | 说明 + 重试，正文继续可读 | `reader-image-error` 可见 |
| R18 | 图片查看 | 点击正文图片 | 全屏浮层，大图 + 说明 | `image-viewer` 可见 |
| R19 | 关闭图片 | 点击关闭 / Esc / 返回 | 回原阅读位置 | `image-viewer` 不可见；正文位置不变 |
| R20 | 字号调整 | 点击增大 / 减小 | 正文即时变化，设置页同步 | `reader-font-size-value` 更新 |
| R21 | 字号边界 | 达最小 / 最大 | 对应按钮禁用 | 边界按钮 `disabled` |
| R22 | 行距调整 | 选择紧凑 / 标准 / 宽松 | 正文行距即时变化 | 对应选项有选中态 |
| R23 | 日间主题 | 选择日间 | 纯白背景，深色正文 | `reader-theme-day` 选中；背景可测 |
| R24 | 护眼主题 | 选择护眼 | 淡米色背景，高对比正文 | `reader-theme-sepia` 选中；背景可测 |
| R25 | 夜间主题 | 选择夜间 | 深灰背景，高对比浅色正文 | `reader-theme-night` 选中；对比达标 |
| R26 | 常亮模拟 | 切换屏幕常亮 | 仅保存偏好 +「原型模拟」说明 | `reader-keep-awake-switch` 状态更新 |
| R27 | 设置同步 | 阅读器改偏好后回设置 | 设置页显示相同值 | 两处选中态 / 数值一致 |
| R28 | 刷新持久化 | 修改后刷新 | 书籍位置与显示偏好恢复 | 进度、字号、主题一致 |
| R29 | 空章节 | 异常章节无正文 | 显示「本章暂无内容」+ 下一章 | `reader-chapter-empty` 可见 |
| R30 | 长标题 / 长书名 | 超长样例 | 截断显示但可访问名称完整 | 无横向溢出；名称完整 |

## 6. 设置流程

### 6.1 控件清单

| `data-testid` | 可访问名称 / 内容 |
|---|---|
| `settings-screen` | `main`，名称「设置」 |
| `settings-title` | 「设置」 |
| `settings-display-section` | 「阅读显示」分组 |
| `settings-behavior-section` | 「阅读行为」分组 |
| `settings-prototype-section` | 「原型与数据」分组 |
| `settings-font-size` | 当前字号 |
| `settings-font-decrease` / `settings-font-increase` | 「减小字号」/「增大字号」 |
| `settings-line-height-compact` / `-standard` / `-relaxed` | 「行距：紧凑 / 标准 / 宽松」 |
| `settings-theme-day` / `-sepia` / `-night` | 「日间 / 护眼 / 夜间主题」 |
| `settings-theme-preview-day` 等 | 主题预览容器 |
| `settings-keep-awake-switch` | 「屏幕常亮（原型模拟）」 |
| `settings-keep-awake-note` | 原型与真实安卓能力差异 |
| `settings-progress-summary` | 本地保存的最近阅读进度 |
| `settings-reset-defaults` | 「恢复默认设置」 |
| `settings-reset-dialog` | 「恢复默认设置？」 |
| `settings-reset-confirm` | 「确认恢复」 |
| `settings-reset-cancel` | 「取消」 |
| `settings-clear-data` | 「清空样例数据」 |
| `settings-clear-dialog` | 「清空所有样例数据？」 |
| `settings-clear-confirm` | 「确认清空」 |
| `settings-clear-cancel` | 「取消」 |
| `settings-offline-toggle` | 「模拟离线状态」 |
| `settings-drive-scenarios` | 「Drive 异常场景演示」 |
| `settings-scenario-auth-error` | 「模拟授权失败」 |
| `settings-scenario-partial-failure` | 「模拟部分导入失败」 |
| `settings-scenario-missing-image` | 「模拟图片缺失」 |
| `settings-about-prototype` | 「关于此原型」 |
| `settings-version` | 原型版本 |

### 6.2 状态矩阵

| ID | 状态 | 触发 / 前置 | 界面与行为 | 测试标识与断言 |
|---|---|---|---|---|
| S01 | 默认设置 | 无本地偏好 | 日间、标准行距、默认字号、常亮关 | 默认选项有选中态 |
| S02 | 已保存设置 | 修改过偏好 | 显示当前本地值 | 与阅读器一致 |
| S03 | 保存中 | 修改后短暂写入 | 状态文字「正在保存」 | `settings-saving` 可见 |
| S04 | 保存成功 | 写入完成 | 「已自动保存」轻提示 | `toast-success` 可见 |
| S05 | 保存失败 | localStorage 不可用或模拟错误 | 错误条 + 重试；不静默丢失 | `settings-save-error`、`settings-save-retry` |
| S06 | 主题切换 | 选择护眼 / 夜间 | 三个预览与选中态更新 | 对应 `settings-theme-*` 选中 |
| S07 | 字号边界 | 达最小 / 最大 | 对应按钮禁用，当前值可读 | 边界按钮 `disabled` |
| S08 | 行距切换 | 选择宽松 | 当前选中更新并即时保存 | `settings-line-height-relaxed` 选中 |
| S09 | 常亮开启 | 切换开关 | 显示「原型仅记录偏好」 | 开关 `aria-checked=true`；说明可见 |
| S10 | 恢复默认确认 | 点击恢复默认 | 对话框说明不删书 | `settings-reset-dialog` 可见 |
| S11 | 恢复默认成功 | 确认 | 偏好回默认，书籍保留 | 日间 / 标准选中；`book-card` 仍在 |
| S12 | 清空数据确认 | 点击清空样例数据 | 对话框说明删除书籍、进度、偏好 | `settings-clear-dialog` 可见 |
| S13 | 清空成功 | 确认 | 回空书库，显示「已清空」 | `library-empty` 含「已清空」 |
| S14 | 清空取消 | 取消 | 数据与页面不变 | 对话框关闭；设置值不变 |
| S15 | 无阅读记录 | 新用户 | 「还没有阅读记录」 | `settings-progress-empty` 可见 |
| S16 | 有阅读记录 | 读过书 | 显示书名、章节、进度 | `settings-progress-summary` 文本正确 |
| S17 | 离线模拟开启 | 切换离线 | 全局离线条出现 | `offline-banner` 可见 |
| S18 | 离线模拟关闭 | 再次切换 | 离线条消失 | `offline-banner` 不可见 |
| S19 | 异常演示选择 | 选择授权失败 / 部分失败 / 缺图 | 下一次对应流程使用该场景 | 设置项有选中态；触发页表现对应状态 |
| S20 | 关于原型 | 点击关于 | 说明合成数据、非 APK、能力边界 | `settings-about-prototype` 面板可见 |

## 7. 主流程端到端测试路径

### E07 保守分章

1. 导入含「第1章」「第十二卷」「第三回」、纯数字行与普通数字正文的 TXT。
2. 打开章节目录，断言只生成明确章节，纯数字未拆章。
3. 导入无任何章节标记的非空 TXT，断言作为单章书成功且可阅读。
4. 导入 Markdown，断言一、二级标题拆章，三级标题保留在正文。
5. 导入完全空白文件，断言显示「未找到正文」且不生成空白书。

### E08 封面优先级

1. 导入同目录有 `cover.jpg` 且正文有首图的 MD，断言 `book-cover` 来源为 cover。
2. 移除 cover 后重复导入同来源，断言封面改为首图且进度保留。
3. 再移除首图后更新，断言显示 `book-cover-fallback`，仍不出现手动换封面入口。

### E09 重复导入与去重

1. 导入 TXT，读到第 5 章并记录进度。
2. 通过相同稳定来源再次导入更新内容，断言书库卡片数不变，显示 `import-update-preserved`，进度保留。
3. 同时选择文件夹与其中文件，断言选择计数与任务数去重。
4. 更新后删除原章节，断言显示 `import-progress-fallback` 并定位到有效章节。

### E01 首次导入并阅读

1. `load-sample-books` 或清空数据后打开 `library-empty`。
2. 点击 `import-first-book` → `drive-auth-start` → `drive-allow`。
3. 选择 `drive-file-row-{txtId}` 的复选框 → `drive-import-confirm`。
4. 等待 `import-result-title` 含「成功」→ `import-result-back-library`。
5. 断言 `book-card-{newBookId}` 存在。
6. 点击书籍卡 → `reader-chapter-title` 可见 → 点击 `reader-toc-button` → 选择章节 → 断言标题变化。
7. 返回书库 → `continue-button` 名称包含正确书名。

### E02 文件夹导入与部分失败

1. 授权后进入含 TXT、MD 与 `images/` 的样例文件夹。
2. 选择文件夹 → 断言 `drive-selection-count` 显示 2 本书与 5 张图片。
3. 在异常演示中选择「模拟部分导入失败」→ 确认导入。
4. 断言 `import-result-title` 含「部分失败」，成功项可读、失败项可重试。
5. 点击失败项 `import-result-retry` → 等待成功 → 返回书库。
6. 打开 MD 书 → 断言 `reader-image` 可见且可访问名称与说明一致。

### E03 取消导入

1. 选择至少两本书 → 开始导入。
2. 在进度阶段点击 `import-cancel-all` → `import-cancel-confirm`。
3. 断言结果含「已取消」，已完成项保留，未完成项不再显示进行中。
4. 返回书库，已完成书仍存在；刷新后结果不伪装继续下载。

### E04 阅读偏好与持久化

1. 进入阅读器 → `reader-settings-button`。
2. 增大字号、选择宽松、切换夜间、开启常亮模拟。
3. 关闭面板，断言正文可测样式变化。
4. 刷新 → 断言主题、字号、章节、进度保持。
5. 回设置 → 断言与阅读器值一致 → 恢复默认 → 书籍仍在。

### E05 离线与权限边界

1. 设置中开启 `settings-offline-toggle` → 断言 `offline-banner` 可见。
2. 已保存书籍仍可打开；进入导入时看到 `drive-offline-error`。
3. 点击常亮说明 → `capability-sheet` 显示「不会真正阻止屏幕熄灭」。
4. 关闭说明，焦点回触发按钮。

### E06 可访问与缩放

1. 视口 390×844，页面 `scrollWidth <= clientWidth`。
2. 所有按钮 / 复选框计算尺寸 ≥48×48 CSS px。
3. 设置文字缩放 200%，重复 E01–E04 关键路径，无重叠或不可达按钮。
4. 仅用 Tab / Enter / Esc 完成打开目录、跳章、关闭目录、打开设置、关闭设置。
5. 断言图标按钮均有非空可访问名称，隐藏面板不含可聚焦元素。

## 8. 实现注意事项（非页面代码）

- 导入进度与异常场景必须由可控制的模拟任务驱动，测试可以稳定等待阶段文本，不应依赖固定毫秒数。
- 状态持久化建议有版本字段；损坏数据进入 G04，而不是白屏。
- 所有样例书名、账号、文件、封面在图外或界面中至少一处标明「合成样例」，避免被当成真实用户数据。
- 真实 APK 能力（OAuth、下载、存储、图片缓存、屏幕常亮）只在说明中区分，不在浏览器伪造系统弹窗或真实网络成功。
- 本清单是验收契约，不限制实现框架；若改动标识，需同步测试与本文档。
