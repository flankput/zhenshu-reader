# 枕书（Zhenshu）1.2.0 Web 前端极简黑白 UI 重构设计方案

> **状态**：✅ 评审通过（定稿） · **归档参考 Demo**：[`docs/APP-1.2.0-DEMO.html`](./APP-1.2.0-DEMO.html)
> **目标版本**：Web `1.2.0`（`package.json`、`SettingsView.tsx`）
> **范围边界**：本阶段仅重构 Web 前端 UI、排版与图标微动效体系；Android 客户端与 Go Server 保持 `1.1.0` 稳定基线不动，严禁删除或覆盖 `artifacts/yueye-1.0.1-debug.apk`、`artifacts/yueye-1.1.0-debug.apk` 与 `artifacts/yueye-server-windows-amd64.exe`。

---

## 一、核心设计方向与评审决策

1. **现代画廊极简（纯白底 + 炭黑按键，零绿色）**：
   - 默认全面切换为 **纯白画布 `#FFFFFF` + 极浅冷灰分层 `#F6F6F8` + 炭黑主按键 `#111111`**，彻底移除 1.1.0 默认主题与 CSS fallback 中的绿色系（如 `#356859`、`#285447`、`#e7f0ec`、`#eef5f1`、`#dbe9e2` 等）；
   - 使用 `1px` 极细中性分割线 `#E8E8EC` 替代厚重色块与堆叠卡片，移除旧版顶部假手机状态栏（`.status-safe`）。
2. **响应式布局骨架（摆脱窄手机壳束缚）**：
   - **桌面宽屏（`≥ 768px`）**：居中 `max-width: 1080px` 宽幅画廊 + **顶部极简毛玻璃通栏导航**（左：品牌字标 `枕书 · Zhenshu`；中：居中胶囊三态导航「书库 / 导入 / 设置」带黑色弹簧指示器；右：版本标识与快捷区）；
   - **移动端（`< 768px`）**：极简页头 + **底部悬浮毛玻璃胶囊导航**（`backdrop-filter: blur(20px)` + 黑色弹性滑块）。
3. **1.1.0 外观定制能力完整保留并极简收纳**：
   - 完整保留 1.1.0 的 8 套主题预设、HSV 自由取色器、WCAG 2.1 对比度护栏、6 套自定义方案槽位、4 种程序化纸纹及 3 轴图标/按键样式；
   - 默认强调色全面转为炭黑/素白中性高反差，并将高级自由取色器与纸纹等收纳进可折叠展开区，保证设置页首屏极简清爽。

---

## 二、1.2.0 极简黑白设计系统规范（Design Tokens）

### 2.1 四套核心中性/书卷预设（默认零绿色）

| 语义变量 | `day` 素白（默认） | `night` 墨砚 | `sepia` 羊皮纸 | `oled` 极夜黑 | 用途说明 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `--surface` | `#FFFFFF` | `#121214` | `#F7F2E7` | `#000000` | 主页面背景 |
| `--surface-card` | `#F6F6F8` | `#1A1A1D` | `#EFE8D9` | `#111113` | 轻量分层卡片底色 |
| `--canvas` | `#F5F5F7` | `#0A0A0B` | `#EDE6D6` | `#000000` | 外层视口衬底 |
| `--ink` | `#0F0F10` | `#F5F5F7` | `#1F1D18` | `#EAEAEF` | 主文字（AAA 级对比度） |
| `--muted` | `#6E6E73` | `#98989F` | `#6C6558` | `#8E8E96` | 次文字（≥ 4.5:1） |
| `--line` | `#E8E8EC` | `#242428` | `#E0D7C5` | `#1E1E22` | `1px` 秩序分割线 |
| `--accent` | `#111111` | `#F5F5F7` | `#1F1D18` | `#FFFFFF` | 主按钮 / 选中态 / 进度条 |
| `--accent-soft` | `rgba(17,17,17,0.06)` | `rgba(245,245,247,0.09)` | `rgba(31,29,24,0.07)` | `rgba(255,255,255,0.10)` | 柔和选中衬底 |
| `--on-accent` | `#FFFFFF` | `#111111` | `#F7F2E7` | `#000000` | 主按钮前景色（≥ 4.5:1） |
| `--nav-bg` | `rgba(255,255,255,0.84)` | `rgba(22,22,25,0.84)` | `rgba(247,242,231,0.86)` | `rgba(14,14,16,0.88)` | 导航/阅读栏毛玻璃底 |

> 其余 `bamboo` / `blossom` / `slate` / `pine_night` 预设保留用于「高级外观定制」中可选，但首屏默认预设与 `ACCENT_PRESETS` 首项必须为 **炭墨黑 `#111111`**，彻底告别绿色默认。

### 2.2 动效与圆角 Token
- `--ease-out-expo: cubic-bezier(0.22, 1, 0.36, 1)`（页面入场、搜索展开、阅读栏显隐）
- `--ease-spring: cubic-bezier(0.34, 1.56, 0.64, 1)`（导航胶囊滑块、图标弹动、卡片悬停微抬、底部抽屉弹升）
- 按键形态（`soft` / `pill` / `minimal`）与图标风格（`outlined` / `rounded` / `twotone`）继续通过 `data-button-style` / `data-icon-style` 全局联动。

---

## 三、分页面精细排版规范

1. **书库页（`LibraryView.tsx`）**：
   - **大留白标题行**：左侧 `我的书架` + 书目计数；右侧工具群依次为搜索按钮（触发 `grid-template-rows: 0fr -> 1fr` 平滑展开）、排序按钮（弹窗浮层）、**画廊 / 清单双视图切换器**；
   - **轻盈「继续阅读」聚焦横条**：单行水平排布（`2:3` 迷你封面 + 书名/章节 + `3px` 极细炭黑进度条 + 右侧炭黑「继续阅读」主按钮）；
   - **画廊视图（默认）**：`2:3` 修长实体书封面比例，桌面端 4 列 / 平板 3 列 / 移动端 2 列；黑白灰四阶单色排版封面 + 书脊细线 + 悬停微抬；底部仅保留书名、进度/章节与三点更多按钮；
   - **清单视图**：瑞士编辑风 `1px` 细线列表行（迷你书脊缩略 + 书名 + 格式标签 + 章节数 + 进度条 + 更多操作）。
2. **设置页（`SettingsView.tsx` + `AppearanceStudio.tsx`）**：
   - **桌面非对称双栏（`340px 1fr`, gap `40px`）**：左侧 `position: sticky` 实时阅读预览画布（含纸纹、AAA 对比度徽章、炭黑主/次按钮预览）；右侧无嵌套卡片的 `1px` 细线分组控制流；
   - **移动端（`< 860px`）**：自动退化为单列流式排版；
   - 高级外观定制（8 套主题、HSV 渐变滑块自由取色、WCAG 徽章、6 套自定义方案槽位、4 种纸纹）默认折叠收纳，点击展开。
3. **导入页（`ImportView.tsx`）**：
   - **桌面非对称双栏（`1.15fr 0.85fr`, gap `32px`）**：左侧高呼吸感虚线拖拽/点选画布（炭黑圆形图标 + 导入箭头下落动效 + 支持格式标签）；右侧快捷操作与私有书库同步列表；
   - **移动端（`< 820px`）**：单列流式上下排布。
4. **阅读器（`ReaderView.tsx`）**：
   - 桌面宽屏采用居中 `max-width: 720px` 纸书版心，顶部全幅极简毛玻璃栏，底部居中收束悬浮胶囊 Dock（`max-width: 440px`）；
   - 轻触正文空白处平滑隐/现顶栏与底栏；快捷主题条与字体排版面板沿用 1.1.0 全部交互能力，视觉全面对齐黑白极简毛玻璃。

---

## 四、16 枚语义 SVG 图标微动效规格

在 `src/components/AppShell.tsx` 的 `<Icon />` 中保留 `icon-fill` + `icon-stroke` 双层结构与 `aria-hidden="true"`，为路径补充语义类名，并在新文件 `src/components/motion.css` 中统一编排动效（外层交互元素加 `.anim-trigger`，在 `:hover` / `.active` / `.is-playing` 时触发）：

| 图标名 | 动效分组类名 | 语义微动效行为 |
| :--- | :--- | :--- |
| `library` | `.ic-library-book1` / `.ic-library-tilt` | 左侧书脊轻抬，右侧倾斜书脊逆时针弹倾 `-10deg` |
| `import` | `.ic-import-arrow` | 向下箭头下落入托盘回弹（`dropArrow`） |
| `settings` | `.ic-settings-knob1` / `.ic-settings-knob2` | 上下两条滑轨圆点反向拨动 `±4px` |
| `search` | `.ic-search-group` | 放大镜轻探微转 `-12deg` 并轻微放大 `1.08` |
| `sort` | `.ic-sort-1` / `.ic-sort-2` / `.ic-sort-3` | 三条横线左对齐错落伸缩重排 |
| `gridView`（新增） | `.ic-grid-tl/tr/bl/br` | 四枚方块向四角轻盈舒展 `±1.2px` |
| `listView`（新增） | `.ic-toc-l1/l2/l3` | 三条列表线按 `0ms / 45ms / 90ms` 交错右滑 |
| `sun` | `.ic-sun-rays` | 光芒旋转 `45deg` 并微扩 `1.08` |
| `moon` | `.ic-moon-body` | 弯月柔倾 `-18deg` 并微浮 |
| `toc` | `.ic-toc-l1/l2/l3` | 三条目录线按序交错右滑展开 |
| `typography` | `.ic-typo-a` | 主字母 `A` 弹性微跃缩放（`popBounce`） |
| `palette` | `.ic-palette-body` | 调色板轻摆 `-14deg` |
| `book` | `.ic-book-left` / `.ic-book-right` | 左右书页以书脊为轴轻扬 `±6deg` |
| `close` | `.ic-close-x` | 叉号干脆旋转 `90deg` |
| `check` | `.ic-check-path` | `stroke-dasharray: 24` 路径描边勾勒 |
| `more` | `.ic-dot-1/2/3` | 三枚圆点按 `0ms / 70ms / 140ms` 波浪起伏 |

> **无障碍降级硬约束**：`motion.css` 必须包含 `@media (prefers-reduced-motion: reduce)`，将所有动画与过渡时长压降至 `0.01ms`（保留状态切换本身）。

---

## 五、Web 文件改造清单

- **新建**：`src/components/motion.css`（16 枚图标微动效、按压阻尼、抽屉/浮层弹簧过渡、`prefers-reduced-motion`）
- **修改**：
  - `src/lib/themeEngine.ts`（日/夜/羊皮纸/极夜黑默认强调色改炭黑/素白，`ACCENT_PRESETS` 首位改为「炭墨黑 `#111111`」，彻底去绿）
  - `src/components/AppShell.tsx`（桌面顶部居中胶囊导航条、移除 `.status-safe` 假状态栏、升级 `<Icon />` 语义分组并新增 `gridView` / `listView`）
  - `src/components/BottomNav.tsx`（移动端悬浮毛玻璃胶囊底栏 + `.nav-indicator` 弹性滑块 + `.anim-trigger`）
  - `src/components/LibraryView.tsx`（画廊/清单双视图切换、轻盈继续阅读横条、`2:3` 封面画廊、平滑搜索展开）
  - `src/components/ImportView.tsx`（桌面非对称双栏 + 移动流式单列）
  - `src/components/SettingsView.tsx`（版本号升至 `1.2.0`，桌面 Sticky 左预览双栏，保留全部既有 `data-testid`）
  - `src/components/AppearanceStudio.tsx`（保留 1.1.0 全部定制能力，将高级自由取色与自定义方案槽位折叠收纳）
  - `src/components/ReaderView.tsx`（桌面 `720px` 纸书版心、顶部全幅极简栏、底部居中收束悬浮胶囊 Dock）
  - `src/components/shell.css`、`src/components/reader.css`、`src/components/appearance.css`（全面切换为 1.2.0 黑白 Token 与响应式网格规则）
  - `package.json`（版本号升至 `1.2.0`）

---

## 六、兼容性、防踩坑铁律与验收门禁

1. **兼容与测试铁律**：
   - 严禁执行 `git reset`、`git checkout --`；严禁改动 `artifacts/` 既有产物；
   - 保持 `localStorage` `yueye:*`（`SCHEMA_VERSION = 1`）与 IndexedDB 库名不变；
   - 保留全部既有 `data-testid`（含 `settings-theme`、`settings-theme-day`、`settings-theme-sepia`、`settings-theme-night`、`settings-theme-value`、`library-grid`、`continue-card`、`bottom-nav`、`nav-library` 等）；
   - 避免新增与 `ReaderView.scroll.test.tsx` 冲突的同名按钮（`滚动` / `分页`）；
   - jsdom 调用 `scrollIntoView` 一律写 `?.()`；
   - 全局按钮重置必须继续使用 `:where(...)` 零优先级选择器（防止覆盖组件按钮样式）；
   - 聚焦管理使用 `useRef` + `useEffect` 仅在打开时聚焦一次，禁止内联 `ref` 每次渲染抢焦点；
   - 无彩色底色使用 `useStableHsv` 防止色相回弹；
   - 远端设置同步保持 `600ms` debounce 防抖。
2. **工具链与门禁标准**：
   - 无真实 Python，辅助脚本一律使用 `node`；
   - 若 Windows `%TEMP%` 受安全策略锁定导致 `pnpm run build` 报错，可临时设置局部 `$env:TEMP` / `$env:TMP`（如 `d:\阅读\.tmp-build`）并在构建后清理；
   - 门禁要求：`pnpm run typecheck`（0 错误）、`pnpm test`（扩充单测且全部通过）、`pnpm run build`（成功）；
   - 使用 Chrome Headless（`C:\Program Files\Google\Chrome\Application\chrome.exe`）对 `vite preview` 截取 **桌面 1280×800 与移动 390×844** × **日间纯白与夜间纯黑** 的书库（画廊+清单）/导入/设置/阅读器截图存入 Artifact `scratch/` 并逐张 `read_file` 自审，清理 `scratch/` 后输出脱敏验收报告 `docs/APP-1.2.0-VERIFICATION.md`（严禁将真实书名或截图写入仓库）。
