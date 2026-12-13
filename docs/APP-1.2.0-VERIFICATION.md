# 枕书（Zhenshu）1.2.0 Web 前端重构验收报告

> **版本**：Web `1.2.0`（`package.json`、`SettingsView.tsx`）
> **基线依据**：[`docs/APP-1.2.0-DESIGN.md`](./APP-1.2.0-DESIGN.md) · [`docs/APP-1.2.0-DEMO.html`](./APP-1.2.0-DEMO.html)
> **隐私与范围声明**：本报告仅记录脱敏后的工程改动、自动化测试与合成样例视口核查结论，不含任何个人真实书名、正文或截图；`android/`、`server/` 与 `artifacts/` 既有产物保持原样未修改。

---

## 一、改动文件清单与设计对照

| 文件路径 | 改动性质 | 核心改造内容 |
| :--- | :--- | :--- |
| `package.json` | 修改 | Web 版本号由 `1.1.0` 升至 `1.2.0`。 |
| `src/lib/themeEngine.ts` | 修改 | 切换 1.2.0 默认黑白/书卷 Token：`day`（`#FFFFFF`/`#0F0F10`/`#111111`）、`night`（`#121214`/`#F5F5F7`/`#F5F5F7`）、`sepia`（`#F7F2E7`/`#1F1D18`/`#1F1D18`）、`oled`（`#000000`/`#EAEAEF`/`#FFFFFF`）；`ACCENT_PRESETS` 首位改为「炭墨黑 `#111111`」；中性表面、1px 细线与毛玻璃 `navBg` 彻底去绿；向后兼容 1.1.0 全部 8 套预设、自由取色、6 套自定义方案与 wireKey 映射。 |
| `src/components/motion.css` | 新建 | 编排 16 枚语义 SVG 图标微动效（`.anim-trigger` 在 `:hover`/`.active`/`.is-playing` 触发）、按压阻尼、搜索与折叠区 `grid-template-rows: 0fr -> 1fr` 平滑展开、抽屉/浮层弹簧过渡，以及 `@media (prefers-reduced-motion: reduce)` 无障碍降级（`0.01ms`）。 |
| `src/components/AppShell.tsx` | 修改 | 移除旧版顶部假手机状态栏（`.status-safe`）；新增桌面端（`≥ 768px`）顶部居中毛玻璃胶囊三态导航与黑色弹簧滑块；升级 `<Icon />` 保留双层 `icon-fill`/`icon-stroke` 结构，新增 `gridView` / `listView` 并为 16 枚核心图标补充语义动效分组类名。 |
| `src/components/BottomNav.tsx` | 修改 | 升级为移动端（`< 768px`）悬浮毛玻璃胶囊底栏（`.floating-nav`）+ `.nav-indicator` 弹簧指示器 + `.anim-trigger`，保留 `bottom-nav` / `nav-library` / `nav-import` / `nav-settings`。 |
| `src/components/Cover.tsx` | 修改 | 默认标题封面升级为 1.2.0 四阶极简黑白单色画廊风格（`tone-ink` / `tone-paper` / `tone-stone` / `tone-charcoal`），新增 `spine` 迷你书脊尺寸用于清单视图。 |
| `src/components/LibraryView.tsx` | 修改 | 大留白标题行 + 平滑搜索展开（`useRef` + `useEffect` 仅在打开时聚焦一次）+ 排序浮层 + **画廊 / 清单双视图切换**（状态持久化至 `yueye:library-view-mode`）；轻盈「继续阅读」聚焦横条；`2:3` 封面画廊（桌面 4 列 / 平板 3 列 / 手机 2 列）与瑞士风 `1px` 细线清单视图。 |
| `src/components/ImportView.tsx` | 修改 | 升级为桌面端 `1.15fr 0.85fr` 非对称双栏（左拖拽/点选本地文档画布 + 右私有书库同步与模拟 Drive 面板），移动端自动退化为流式单列，保留全部既有测试标识符与多步骤流程。 |
| `src/components/SettingsView.tsx` | 修改 | 版本号升至 `1.2.0`；桌面端升级为 `340px 1fr` 非对称双栏（左 `position: sticky` 实时阅读预览卡 + 右无嵌套 `1px` 细线分组），移动端单列流式排版；保留全部既有 `data-testid`。 |
| `src/components/AppearanceStudio.tsx` | 修改 | 抽出可复用的 `AppearancePreviewCard`；首屏展示 4 套核心黑白/书卷主题与图标/按键风格，将 1.1.0 高级外观定制（其余 4 套主题、6 套自定义方案槽位、HSV 自由取色器、WCAG 2.1 对比度护栏、4 种程序化纸纹、图标色彩模式）默认折叠收纳至 `.collapse-body` 展开区，保持 `useStableHsv` 防回弹逻辑。 |
| `src/components/ReaderView.tsx` | 修改 | 为顶栏、底部悬浮 Dock 及抽屉图标按键补充 `.anim-trigger`，保持 1.1.0 全部目录、插图画廊、快捷主题条与排版能力，未引入与滚动/分页测试冲突的同名按钮。 |
| `src/components/shell.css` / `appearance.css` / `reader.css` | 修改 | 全面切换为 1.2.0 黑白极简 Token、响应式网格与零绿色 fallback；`shell.css` 与 `reader.css` 全局按钮重置均采用 `:where(...)` 零优先级选择器；阅读器桌面 `720px` 居中纸书版心与底部居中收束悬浮胶囊 Dock（`max-width: 440px`）。 |
| `src/lib/themeEngine.test.ts` / `src/components/shell.test.tsx` | 修改 | 扩充 1.2.0 主题默认黑白 Token 与零绿色校验、旧配置迁移兼容、书库画廊/清单双视图切换、设置页高级外观折叠切换、无 `.status-safe` 校验及 16 枚语义 SVG 图标动效结构校验。 |

---

## 二、自动化测试与构建门禁结果

| 门禁项 | 执行命令 | 实测结果 |
| :--- | :--- | :--- |
| TypeScript 类型检查 | `pnpm run typecheck` | ✅ 0 错误通过 |
| Vitest 单元测试 | `pnpm test` | ✅ **17 / 17** 测试文件通过，**111 / 111** 用例全部通过 |
| 生产构建 | `pnpm run build` | ✅ 构建成功（`dist/index.html`、`dist/assets/*` 正常产出，临时构建目录已清理） |

---

## 三、Chrome Headless 双视口双模视觉自审结论

通过 `vite preview` + 本机 Chrome Headless 对脱敏合成样例数据完成 **11 张** 实机渲染截图自审（验收完成后已彻底清理临时 `scratch/` 目录并停止预览服务）：

1. **桌面宽屏（`1280×800`）**：
   - **日间纯白（书库画廊 / 书库清单 / 导入 / 设置含展开高级外观 / 阅读器）**：纯白画布 `#FFFFFF` 与 `#111111` 炭黑按键层级清晰、零绿色默认残留；顶部居中毛玻璃胶囊导航与版本标识对齐端正；书库 4 列 `2:3` 画廊、轻盈继续阅读横条与瑞士风 1px 细线清单视图对齐精准；导入页 `1.15fr 0.85fr` 双栏留白均衡；设置页左侧 Sticky 预览卡（`AAA 19.2:1` 徽章）与右侧折叠式高级外观定制层级清爽；阅读器 `720px` 纸书版心与底部居中悬浮胶囊 Dock 视觉克制。
   - **夜间纯黑（书库 / 阅读器）**：`#121214` 墨砚底色与 `#F5F5F7` 反白按键对比度充沛，快捷主题条在悬浮 Dock 内清晰可读。
2. **移动端（`390×844`）**：
   - **日间纯白（书库 / 设置 / 阅读器）& 夜间纯黑（书库）**：旧版假状态栏已彻底移除；书库 2 列画廊与底部悬浮毛玻璃胶囊底栏无遮挡冲突；设置页自动退化为单列流式布局；阅读器顶栏与底部居中悬浮 Dock 在 390px 宽度下无溢出。
3. **自审与对抗复审发现并修复的视觉与无障碍缺陷**：
   - **清单视图有封面书缩略图尺寸异常**：初版 `.book-cover.spine` 缺少固定宽高导致带封面图的样例书在清单视图中被撑大；已补充 `.book-cover.spine` `32×48px` 约束并复测复截确认修复。
   - **阅读器底部悬浮 Dock 水平偏移**：初版 `.reader-bottom-bar` 同时使用 `transform: translateX(-50%)` 与 `popUp` `transform` 关键帧动画导致水平居中被覆盖；已改为 `left: 0; right: 0; margin-inline: auto;` 居中方案并在桌面/移动双视口复截确认严格居中。
   - **320px 超窄屏书库标题竖排折行 & 阅读器 Dock 按钮换行**：补充 `≤ 440px` `.page-title-group` 纵向排布与 `h1` 不折行，并为 `.reader-bottom-slider-row` 按钮补充 `white-space: nowrap; flex: none;` 与滑块 `min-width: 0;`。
   - **设置页折叠区收起态键盘 Tab 焦点泄露**：为 `.collapse-body` 补充 `aria-hidden={!advancedOpen}` 及 `.collapse-inner` 延迟 `visibility: hidden` 过渡，收起态可聚焦隐藏控件由 31 个降至 0 个，同时保持既有单测兼容。
   - **`settings` 图标激活胶囊实心化 & `twotone`/`rounded` 内腔被遮挡**：改为三层 SVG 结构（`underlay` 滑轨与 `--icon-cutout` 镂空圆 → `icon-fill` → `icon-stroke`），激活态 `--icon-cutout: var(--accent)` 呈现通透镂空圆环。
   - **全局纸纹伪层重复叠加、搜索栏关闭动画中断与 `theme-color` 残留**：移除 `.app-canvas` 冗余 `data-bg-texture` 仅保留在 `.app-shell`；搜索栏改为保留 DOM + `visibility: hidden` 实现双向平滑展开/收起；`index.html` `<meta name="theme-color">` 更新为 `#FFFFFF`。

---

## 四、边界与洁净度核查

- `android/` 与 `server/` 目录：`0` 改动。
- `artifacts/` 目录：`yueye-1.0.1-debug.apk`、`yueye-1.1.0-debug.apk`、`yueye-server-windows-amd64.exe` 均保持原样未改动。
- 工作区未执行任何 `git reset`、`git checkout --` 或 `git commit`；临时构建目录 `.tmp-build` 与 Artifact `scratch/` 已彻底清理。
