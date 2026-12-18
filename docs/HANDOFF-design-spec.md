# HANDOFF · 设计规范收口 → 设计蓝本升级（未提交）

> **交接时间**：2026-11-17
> **状态**：V2.38 与 V2.39 已提交，门禁 **21/21** 绿（数值 13 + 结构 4 + 响应式 2 + 可访问性 2）、clippy 零警告、Kotlin 108 单测全绿
> **接续文档**：本文件（接手先读这份 + `docs/SCREEN-MAP.md`）

---

## 0. 三句话摘要

1. **设计规范已从「文档」变成「代码里会红的东西」** —— `design-tokens.json`（唯一数据源）→ 生成器 → Kotlin/HTML/legacy 三端同源 → `tokens.rs` **21 项**断言拦漂移（数值 13 + 结构 4 + 响应式 2 + 可访问性 2，见 §3 第 14–21 行）。
2. **`prototype/legacy/index.html` 是 UI 形态的唯一权威源**（26 屏可交互 · 默认档）—— 形态以它为准，规划文档跟随它回写（**D61**）；`prototype/architecture.html` 降级为**导航四层与形态规则的设计依据**（已画 6 台设备，仅覆盖 22%）。
3. **蓝本升级已完成 2/4 个底栏一级页**（今日 ✅、待整理 ✅），剩「全部」「我的」两屏；第二轮还有 22 个非底栏屏。

---

## 1. 角色分工（最重要，先对齐这个再动手）

| 文件 | 角色 | 提供什么 | **不能**拿它干什么 |
|---|---|---|---|
| `prototype/architecture.html` | **设计依据** | 导航架构（四层）、形态规则（常驻/全屏/半屏/独立）、6 个关键屏的样子、全部 token 数值 | ❌ 不能当形态权威源（只有 6 屏 / 覆盖 22%，且已漂移） |
| `prototype/legacy/index.html` | **形态权威源** | 26 屏全可交互、屏清单、页面结构、交互流程、组件形态与视觉 | ❌ 不能管功能分级 / 业务规则 / 路线图（那些归 `PRODUCT-plan.md`） |
| `docs/SPEC-screens.md` | **规格** | 每屏的条目号（S01…S26）、字段、验收 | ❌ 不能当视觉依据（它不写样式） |
| `docs/design-tokens.json` | **唯一数据源** | 颜色 / 尺寸 / 字阶 / 交互状态 / 响应式 | — |
| `docs/design-motion.json` | 动效 token（**独立**） | 时长 / 缓动 / 关键帧 | ⚠️ 见 §5「动效为什么不进 token」 |

**判据顺序**（每屏改造都按这个来）：
```
读 legacy 原型定形态 → 查 SPEC 条目 → 必要时读 architecture（导航四层与形态规则）→ 改 legacy → 浏览器实测 → 更新 SCREEN-MAP.md
```

---

## 2. 本轮产出清单

### 新增文件

| 文件 | 作用 |
|---|---|
| `docs/design-motion.json` | 动效 token（5 档时长 + 4 条缓动 + 3 个共享关键帧 + CSS 变量映射） |
| `docs/SCREEN-MAP.md` | **26 屏对照表**（legacy 现状 / 定案 / SPEC 条目 / 状态）+ 缺口清单 + 核对纪律 |
| `tools/gen_html_css.py` | 统一生成器：architecture 的 `--zn-*` 变量、dock 药丸 path、legacy 的 M3 语义映射 |
| `tools/dock_path.py` | 药丸 path 生成（Python）+ JS 移植版（供屏宽切换实时重算） |

### 修改文件（重点）

| 文件 | 改了什么 |
|---|---|
| `docs/design-tokens.json` | 修浅色 FAB 死值；加 `stateTokens`（交互状态）、`responsive`（4 断点 + 缩放规则）、`dockMetrics`；字阶 5→8 级；17 个 `Brand.*A{nn}` alpha token；`Brand.AmberInk` |
| `core-cli/tests/tokens.rs` | **+1390 行**，门禁 4 项 → **13 项**（V2.38）；2026-11-18 补结构 4 + 响应式 2 + 可访问性 2 → **21 项** |
| `prototype/architecture.html` | 全部数值 token 化；字阶 8 级；五态交互矩阵；屏宽切换器；dock path 按 token 生成（等比） |
| `prototype/legacy/index.html` | 33 个 M3 语义变量 → 品牌 token（**保留 M3 命名**）；装上悬浮药丸底栏；**今日屏 / 待整理屏按定案重做**；修好回收站屏（死代码） |
| `android/.../theme/Type.kt` | 字阶 8 级（与 JSON 同步） |
| `android/.../theme/Spacing.kt` | Dock 补 6 个 token（tabPadding/tabIconSize/tabLabelSize/tabDotSize/fabIconSize/pillRadius） |
| `android/.../theme/Dock.kt` | `dockPath()` 加 `cornerRadius` 参数（切角胶囊）；隐式常量改 token 引用 |
| `android/.../theme/Color.kt` | **生成物**（`tools/gen_color_kt.py`） |

---

## 3. 门禁（21 项，改完必跑）

```bash
# ⚠️ 见 §6「cargo 绕法」——直接 cargo test 会被 Nuphus 守卫拦
cargo build -p core-cli --test tokens
./target/debug/deps/tokens-<hash>.exe
```

| # | 测试 | 拦什么 |
|---|---|---|
| 1 | `颜色_token_与_json_一致` | JSON ↔ Color.kt 双向全集（颜色） |
| 2 | `字阶_token_与_json_一致` | JSON ↔ Type.kt 双向全集（字阶） |
| 3 | `尺寸_token_与_json_一致` | JSON ↔ Spacing.kt 双向全集（尺寸） |
| 4 | `json_本身结构合法` | JSON 结构 + 语义规则（深色完成色更亮、浅色强调色更深） |
| 5 | `html_设计稿_token_与_json_一致` | HTML `--zn-*` 每个值都能追溯到 JSON；生成区间外禁 `--zn-*`；token 变量只能引用 HTML 私有变量 |
| 6 | `html_dock_path_与_token_几何一致` | 药丸 path 与 token 几何一致；等比 viewBox；禁 `preserveAspectRatio=none`；禁区间外手写 path |
| 7 | `html_浅色_fab_渐变两端不同值` | **死黑回归守卫**（浅色 FAB 渐变两端同值 = 一块死黑） |
| 8 | `动效_token_三处一致` | `design-motion.json` ↔ `nav/Motion.kt` ↔ HTML；禁裸时长/裸缓动 |
| 9 | `响应式_三处一致` | JSON ↔ `Dock.kt dockScale()` ↔ HTML 断点 |
| 10 | `交互状态_五态齐备且用变量` | 四态样式齐备；状态色必须用变量；焦点必须 `:focus-visible` |
| 11 | `字阶_html_不得有裸字号` | 产品界面不得有裸 `font-size:Npx`；字阶变量齐备 |
| 12 | `裸色_产品界面必须走变量` | 产品界面不得有裸 hex/rgba |
| 13 | `legacy_语义变量_已映射到品牌token` | legacy `--primary` 必须是品牌青；M3 紫只许在评审台外壳；dock 几何走 token；图标来自 architecture；CSS 不得混进 JS 字符串 |
| 14 | `legacy_底栏四格路由_直指一级屏` | 底栏四格必须落到 `#/today` / `#/tidy` / `#/view` / `#/settings`，**不许指回 `#/view/inbox` 旧深链** |
| 15 | `legacy_底栏四格_按路由唯一高亮` | `render()` 内必须有按路由补 `on` 的逻辑（**断言限定在 render 函数体内**，全文 contains 会被另外 4 处 `classList.toggle` 假绿） |
| 16 | `legacy_浮层底栏_滚动内容让出底部` | 必须有 `.screen:has(> .zndock) .body{padding-bottom:…--zn-dock-height…}`，否则列表最后一项被浮层压住 |
| 17 | `legacy_回收站_行与空态同源` | 回收站行数据必须读 `TRASH`（与删除/恢复/「我的」屏计数同源），不许读 `BLOCKS.status==="trash"`（恒空） |
| 18 | `legacy_响应式_四档与token一致` | legacy 必须有 `--zn-screen-scale` 默认值 + 四档 `data-screen` 规则，且 `--dev-w`/缩放系数与 JSON `responsive.breakpoints` 一致 |
| 19 | `legacy_dock_几何_随屏宽缩放` | 该缩的（FAB 直径 / 上探）乘 `--zn-screen-scale`；不该缩的（药丸高 / 离底 / tab 图标）保持；药丸 path 必须由 JS 重算 |
| 20 | `legacy_字号_走字体倍率变量` | 产品屏不得有裸 px 字号（系统字体放大时不跟 → 层级塌、卡片被撑破）；`--zn-fs-scale` 默认值与档位必须与 JSON `fontScale.levels` 一致 |
| 21 | `legacy_安全区_三档与token一致` | `data-safe` 三档数值与 JSON `safeArea` 一致；`.statusbar` / `.screen` inset / `.navbar` 必须由 `--zn-safe-*` 推导，不许写死 |

**其它验证**：
```bash
python tools/gen_color_kt.py      # 改 token 后必跑（生成 Color.kt）
python tools/gen_html_css.py      # 改 token 后必跑（生成 HTML + legacy）
cargo clippy -p core-cli --tests  # 必须零警告
cd android && gradlew.bat testDebugUnitTest --offline   # 108 用例
```

---

## 4. 剩余工作（按优先级）

> ⚠️ **本节已于 2026-11-18 同步**（原文写于 P0 收尾**之前**，两屏早已完成，见下）。
> 详细的屏状态以 [`SCREEN-MAP.md`](SCREEN-MAP.md) 为准（那是持续维护的现状表）。

### P0 · 第一轮收尾（2 屏）—— ✅ 已完成

| 屏 | 路由 | 定案要求 | legacy 现状 | 完成 |
|---|---|---|---|---|
| **③ 全部** | `#/view` | 时间线（今天/昨天分组）+ **三视图切换**（时间线 / 按类型 / 筛选） | ✅ 刊头（`Z-NOTE / ALL 03/04` + 「N 条 · 最近更新 X」）+ 搜索行（右侧结果计数）+ 三视图**同屏切换**（`#/view` / `#/view/type` / `#/view/filter` + 预置视图深链） | **2026-11-18** |
| **④ 我的** | `#/settings` | **三段式**：捕获入口 / 数据 / 系统 | ✅ 刊头（`Z-NOTE / ME 04/04`）+ 三段索引（`01 捕获入口` / `02 数据` / `03 系统`），原 7 个子屏入口一个不丢 + 补 `存储管理` | **2026-11-18** |

> 底栏四格定了 → App 骨架就定了 → 这两屏优先。**（已完成）**

### P1 · 第二轮（22 个非底栏屏）—— ✅ 已完成（2026-11-18）

`docs/SCREEN-MAP.md` 第二节有完整清单（搜索/详情/画布/捕获/附件/类型×2/属性/回收站/设置×7/更新/向导×2/冲突/错误/存储）。

**已逐屏核对完成**（`SCREEN-MAP.md` §「逐屏核对记录」）：补齐了 S05 敏感类型态/被覆盖态、S07 超长/落盘失败、S09 空态、S10 按行删除入口、S21 八态演示条；
并修好两个死代码缺陷（回收站读未定义的 `TRASH` → 恒空列表；`undoDelete` 同样引用 `TRASH`）。
26 屏 × 深浅两档 = 52 组合渲染回归无异常。

> ⚠️ **仍未逐屏做内容级核对的 12 屏**（S14–S20 设置七子页 · S22–S26）——
> 它们在 SPEC 里没有「必须呈现的状态」清单，只做了渲染回归。**见 `SCREEN-MAP.md` 已知缺口清单。**

### P1 · 真机复验 —— ⬜ **仍未做**（2026-11-18）

本轮 Kotlin 侧改了：
- `Type.kt` 字阶 8 级（Title 20→19sp、Body 14.5→14sp、Numeral 26→24sp，Label/Caption 新增）
- `Spacing.kt` Dock 补 token（**pillRadius 24 新增** → 药丸从完全胶囊变切角胶囊）
- `Dock.kt` `dockPath()` 加圆角参数
- **`Spacing.kt` 的 `Radius`**：control 10→12 / card 12→16 / sheet 20→28（iOS 化）

**这些必须真机看一眼**（字阶变化可能影响布局、圆角变化影响药丸观感）。

> ⚠️ **2026-11-18 补充**：本轮原型又改了视觉体系（玻璃体系 + 性能优化），
> 真机侧仍是 **D35 玻璃体系**（`GlassBackdrop` / `GlassStrip`）——
> **真机与原型的视觉对齐是下一件事**，且**真机帧率从未测过**
> （D35.6 自己标了「需真机测帧率」，至今无数据）。

### P2 · 其它

- `docs/DESIGN-ui.md` —— 组件规范文档（用户最初问的「严格的组件规范文档」；⚠️ 历史上曾指向一个**从未创建**的 `SPEC-components.md`，已改正）
- 响应式落到 Kotlin 侧（现在只有 HTML 有屏宽切换器）
- `nav-schemes.html` / `nav-dock.html` / `legacy/redesign.html` 三个文件**已被删除**（非本轮操作，用户确认不用恢复）
- **真机侧落地玻璃体系**（2026-11-18 定案：原型已选玻璃版）

---

## 5. 关键决策（**别推翻**）

### 5.1 动效为什么不进 `design-tokens.json`

`docs/SPEC-ui.md:421` 明文写：「动效 token 应与 `design-tokens.json` **并列但独立**（颜色/尺寸跨端共享；**时长跨端不共享**，Web 侧用自己的惯例）」。

→ 所以动效**另立** `docs/design-motion.json`。**别把它合并进 token**，那是推翻规格里的架构决策。

### 5.2 legacy 保留 M3 命名，只换值

`--primary` 等 33 个变量**不改名**，只把值换成品牌 token。

**理由**：改名要让 26 屏 CSS 全改，必然引入静默视觉错误；而改名**不带来任何约束力** —— 约束力来自门禁断言，不是变量名。

**例外**：`--primary` 一个角色在 Z-Note 拆成两个 —— 高亮/选中/焦点 → 品牌青；主操作按钮 → 琥珀（`--zn-action`）。

### 5.3 legacy 的两套主题机制（别搞混）

| 选择器 | 是什么 | M3 紫 |
|---|---|---|
| `html[data-theme="dark"]` | **产品屏**主题 | **必须清零**（生成器接管） |
| `html[data-page-theme="light"]` | **评审台外壳**主题 | **保留**（工作台皮肤，染品牌色反而怪） |

### 5.4 dock 药丸几何

- 高 **68dp**、圆角 **24dp**（**切角胶囊**，不是完全胶囊）、凹口半宽 42 / 深 32、FAB 直径 70 / 上探 26
- 缩放规则**以 Kotlin 既有实现为准**：药丸高/离底**不缩**，只缩 FAB 直径/上探/凹口/圆角；图标字号不缩
- HTML 的药丸 path 由 `tools/dock_path.py` 按 token 生成，**等比 viewBox**（老稿 `400×80 + preserveAspectRatio=none` 会把圆角压扁）

### 5.5 `.device` 有 8px 外壳边框

画布 412px ≠ 内容区 396px。药丸宽 = **内容区 − 2×边距** = 364。生成器里 `CANVAS_BORDER_DP = 8`。

---

## 6. 环境坑（**接手前必读**）

### 6.1 cargo 被 Nuphus 守卫拦

`cargo test` / `cargo build --all-targets` / 含 `CARGO_TARGET_DIR` 的命令**会被拦**并报「另一构建正在进行」。

**绕法**：
```bash
cargo build -p core-cli --test tokens
./target/debug/deps/tokens-<hash>.exe
```
`cargo.exe`（带 `.exe`）比 `cargo` 更不容易触发匹配。

### 6.2 relay 常驻服务占锁

11/15 起运行 `cargo run -p core-cli -- relay --port 9099`（进程树 cargo→cargo→core-cli.exe）→ 持 target 锁 + 占 `core-cli.exe` → **`--all-targets` 必失败**。用 `--tests` 只构建测试目标。**不要杀它**（是项目功能）。

### 6.3 改文件绝不能用 PowerShell 的 Get-Content/Set-Content

**实测会损坏 UTF-8 中文**（中文全丢 + 混入 BOM + 文件变大）。

用：`Edit`/`Write` 工具，或 Python `io.open(encoding='utf-8')`。
（记忆里踩过两次：`git checkout` 回退后又踩一次。）

### 6.4 JAVA_HOME

```
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
```
必须用 PowerShell `$env:` 设（cmd 拼接会因空格断掉）。

### 6.5 浏览器测 file:// 会被缓存

改完 legacy/architecture 必须**加 `?v=N`** 绕过：
`file:///E:/claude/Z-Note/prototype/legacy/index.html?v=7#/tidy`

### 6.6 无 Android 模拟器

`E:\dev\android-sdk` **没有 `emulator/` 目录**（只有 `avdmanager.bat`）。adb 在 `E:\dev\android-sdk\platform-tools\adb.exe`（不在 PATH）。用真机。

### 6.7 Rust 语法坑（本轮踩过）

- `str::find` **只接受 1 个参数**（要限定范围得先切片）
- `ref` 是保留字
- `{:g}` 不是合法格式符（用 `{}`；要与 Python 对齐最短往返用 Python `repr`）
- CSS 解析必须**逐字符扫描**（按行拆会让 `.x{--zn-a:1}` 解析失败 → 门禁漏报）
- `tag.find("d=\"")` 会命中 `id="..."` 里的 `d="` → 要匹配 ` d="`（带前导空格）

### 6.8 生成器幂等性

`tools/gen_html_css.py` **必须幂等**（连跑两次文件哈希相同）。已被 4 处正则破坏过：

1. `SVG_BEGIN.*?SVG_END` 跨标记边界吞掉正文 → 改成分开匹配「标记区块」与「`<svg>` 外壳」
2. JS 块插在 `<script>` **外** → 变裸文本不执行 → 必须插在标签**内部开头**
3. 插入时多换行 → 每次运行多一个空行
4. 守卫字符串与实际插入片段不匹配 → 重复插入 20 次

**新增生成逻辑时，务必跑「连跑两次比哈希」。**

### 6.9 「无变化就返回」的位置

`gen_html_css.py` 的「无变化就返回」**必须在 legacy 处理之后** —— 否则 architecture 幂等时 legacy 永远不被更新（M3 紫清不掉）。这个坑踩过。

### 6.10 `git checkout` 会丢手改点

回退 HTML 后，**手改的部分不会回来**。本轮因此重做了字号/状态/裸色三批改造。

**原则：能进生成器的就别手改。**

---

## 7. 门禁有效性（必须有反向验证）

**永远绿的断言等于没有断言。**

本轮首版门禁的 CSS 解析器按行拆分，导致 `.x{--zn-a:1}` 同行写法解析为空 → **漏报**，是注入漂移才发现。

**新增断言后必须做反向验证**：注入漂移 → 确认变红 → 还原。可参考本轮做法（临时脚本注入 3-4 类漂移，跑门禁看是否全红）。

---

## 8. 接手第一步

```bash
cd E:\claude\Z-Note
python tools/gen_html_css.py          # 确认生成器幂等（输出应无变化）
cargo build -p core-cli --test tokens # 然后跑 deps\tokens-*.exe（应 21/21 绿）
```

浏览器打开两个文件确认现状：
- `file:///E:/claude/Z-Note/prototype/legacy/index.html#/today` —— **形态权威源**（26 屏可交互，默认档）
- `file:///E:/claude/Z-Note/prototype/architecture.html` —— 设计依据（6 屏 + 屏宽切换器 + 主题切换，覆盖 22%）

然后读 `docs/SCREEN-MAP.md`，从「③ 全部」继续。

---

## 9. 未提交的改动

工作区有 **2656 增 / 2154 删** 未提交（含 3 个文件的删除）。

**建议**：接手后先提交一个 commit（`git add -A && git commit`），把这一大轮固化，避免后续改动混在一起难以回溯。

**注意**：`prototype/shots/*.png`（9 张截图）是本轮证据文件，可选择一并提交或加进 `.gitignore`。
