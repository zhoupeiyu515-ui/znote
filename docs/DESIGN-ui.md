# Z-Note · 设计系统（DESIGN-ui）

> **状态**：v3.0，2026-11-08
> **性质**：**视觉与交互层**规范 —— 定义"用什么组件、哪些地方自己定"
> **边界**：不涉及架构与数据模型（见 [`SPEC-core-model.md`](SPEC-core-model.md) / [`SPEC-core-crypto.md`](SPEC-core-crypto.md)），
> 也不涉及产品定位与取舍（见 [`PRODUCT-plan.md`](PRODUCT-plan.md)）
> **决策依据**：[`DESIGN-decisions.md`](DESIGN-decisions.md) **D35**（取代 D30 的**视觉层**；D30 的交互层仍有效）
> **落地位置**：`android/app/src/main/java/app/znote/theme/`
> **跨端数据源**：[`design-tokens.json`](design-tokens.json)
> **原型**：`archive/design-2026-11/dir-16.html`（深色）· `archive/design-2026-11/dir-17.html`（浅色）

---

## 0 · 设计体系（**D35**）

> **固定品牌色板 + 全自建组件 + 自建字阶 + 玻璃材质，深浅两套并行。**

| 项 | 采用 |
|---|---|
| 配色 | **固定品牌色板**（琥珀 / 青 / 绿 / 危险红 + 类型色码），**深浅两套** |
| 排版 | **自建 5 级字阶**（衬线 Display / Title · 无衬线 Body · 全大写 Label · 等宽 Numeral） |
| 组件 | **全部自建**（玻璃面 / 玻璃条 / 底栏 / 状态条 / 刊头 / 数据片 / 搜索槽 …） |
| 材质 | **玻璃面**（半透明 + 背景模糊 + 顶缘高光 + 双色内缘 + 环境色投影 + 噪点） |
| 图标 | **自绘 SVG path**（底栏 4 个 + 捕获按钮） |
| 交互 | **Material Design 3**（D30 保留：手势、导航语义、返回行为、转场节奏） |

### 0.1 决定性论据：Material You 与玻璃材质**原理互斥**

动态取色是**给界面染色**的，玻璃是**让界面透出背后**的 —— 一个压平层次，一个制造层次，方向相反。
详见 [`DESIGN-decisions.md`](DESIGN-decisions.md) D35.1。

### 0.2 保留自 D30 的部分

| 保留项 | 理由 |
|---|---|
| **交互范式 = Material Design 3** | 换的是"长什么样"，不是"怎么用" |
| **间距 token `Space`**（4/8/12/16/24/32） | 与视觉无关，跨端同样适用 |
| **状态色固定**（"完成" = 固定的绿） | 状态是语义不是品牌 |
| **跨端 token 单一数据源** | 机制不变，内容从「状态色 + 尺寸」扩为「色板 + 字阶 + 尺寸」 |
| **排除 Fluent UI / 不采用 Apple HIG 作当前规范** | 平台语言选型与本条无关 |

### 0.3 撤销自 D30 的部分

| 撤销项 | 理由 |
|---|---|
| Material You 动态取色 | §0.1 —— 与玻璃材质互斥 |
| M3 视觉规范（颜色 / 组件 / 排版） | 全部自建（D35.3） |
| "不做混搭"的禁令 | D35 是**全自建**，比混搭更干净，无中间态 |

### 0.4 明确不做

- ❌ **逐像素折射 / 色散** —— 需要 `RuntimeShader` / AGSL（**API 33+**）+ 低版本降级分支，**多数用户会看到降级版**。
  本版用 **Solid Glass 配方**制造层次：玻璃面之下铺**多层径向渐变光斑**（`GlassBackdrop`），
  玻璃面在其上做半透明 + 高光 + 边缘。**零 GPU 特效、零性能开销、无降级分支**。
- ❌ **打包字体** —— 衬线用系统自带 Noto Serif CJK（`FontFamily.Serif`），零打包成本。
- ❌ **类型色码进 token 文件** —— 类型是用户可定义的数据（`type_def`），其默认色码随内置类型初始化数据走
  （D31：**差异落数据层**）。

---

## 1 · 色板

### 1.1 品牌色

| Token | 深色 | 浅色 | 用途 | 深色下对比度 |
|---|---|---|---|---|
| `Brand.Amber` | `#E8B87A` | `#8F5C1E` | 强调 · 到期 · 关键数据 | 11.1 : 1 |
| `Brand.Cyan` | `#7FD7E8` | `#0E6B7E` | 次强调 · 选中态 · 链接 | 12.2 : 1 |
| `Brand.Green` | `#9CD5AE` | `#2E6B4F` | **完成**（D30.4 保留：固定，不随主题） | 13.6 : 1 |
| `Brand.Danger` | `#E0705A` | `#A63A22` | 危险 · 删除确认 | 6.3 : 1 |

> **浅色版的强调色必须整体加深**：琥珀在白底上只有 3.4:1（浅色版取 `#8F5C1E`）；
> 青色同理（`#7FD7E8` → `#0E6B7E`）。这不是"微调"，是**另一套值**。

### 1.2 表面与文字

| Token | 深色 | 浅色 |
|---|---|---|
| `Surface.Base` | `#07070A` | `#F2F1EE` |
| `Surface.Raise` | `rgba(255,255,255,.06)` | `rgba(255,255,255,.72)` |
| `Surface.RaiseStrong` | `rgba(255,255,255,.085)` | `rgba(255,255,255,.80)` |
| `Text.Primary` | `#F2F2F4` | `#1A1A1C` |
| `Text.Secondary` | `rgba(255,255,255,.66)` | `rgba(0,0,0,.66)` |
| `Text.Tertiary` | `rgba(255,255,255,.52)` | `rgba(0,0,0,.58)` |

> ⚠️ **三级文字浅色版不是 52%**：白字 52% 有 5.7:1，**黑字 52% 只有 4.2:1** —— 浅色版取 **58%**（5.2:1）。

### 1.3 玻璃材质色

| Token | 深色 | 浅色 | 性质 |
|---|---|---|---|
| `Glass.Line` | `rgba(255,255,255,.14)` | `rgba(18,18,24,.13)` | **方向翻转**：亮边 → 暗边 |
| `Glass.Top` | `rgba(255,255,255,.40)` | `rgba(255,255,255,.92)` | 顶缘受光高光 |
| `Glass.Bottom` | `rgba(255,255,255,.05)` | `rgba(18,18,24,.08)` | **语义翻转**：深色靠暗边收，浅色靠暗边压 |
| `Edge.Cool` | `rgba(140,200,255,.22)` | `rgba(86,132,190,.24)` | 左上冷内缘 |
| `Edge.Warm` | `rgba(255,190,150,.18)` | `rgba(198,138,96,.20)` | 右下暖内缘 |

### 1.4 深浅两套不是反色（约一半 token 语义方向翻转）

| 类别 | 深色 → 浅色 | 性质 |
|---|---|---|
| 玻璃边线 | 亮边 → **暗边** | 浅底上靠暗边识别形状 |
| 玻璃底 | `rgba(255,255,255,.085)` → `rgba(255,255,255,.72)` | 浅底的"白"要**更实**才不与底色混 |
| 三级文字 | 白 52% → 黑 **58%** | 浅底上黑字必须更深 |
| 强调色 | 琥珀 `#E8B87A` → **`#8F5C1E`** | 整体加深 |
| 底栏药丸 | `#20232E`（不透明）→ `#FFFFFF`（不透明） | **始终不透明** |

> **落地含义**：浅色版**不是"改几个色值"，而是"再实现一次材质"**。
> 全部 67 个 token 各有第二套值，**没有一个可以通用**。

### 1.5 状态色

| 状态 | 深色 | 浅色 | 理由 |
|---|---|---|---|
| `inbox` 收集箱 | `Text.Tertiary` | `Text.Tertiary` | 未处理 → 弱 |
| `open` 进行中 | `Brand.Cyan` | `Brand.Cyan` | 当前活跃 → 次强调 |
| `done` 完成 | `Brand.Green` | `Brand.Green` | **状态是语义不是品牌** —— 不能因为壁纸是红的，"完成"就变红 |

> "完成"用固定的绿，是这套配色里**唯一必须钉死的语义**（D30.4 保留，D35 沿用）。
> 深色版必须比浅色版亮 —— 由 `core-cli/tests/tokens.rs` 断言。

---

## 2 · 字阶

| 级别 | 字号 / 行高 / 字重 | 字体族 | 用途 |
|---|---|---|---|
| `Display` | 34 / 38 / 600 | **衬线** | 刊头主标题 |
| `Title` | 20 / 28 / 600 | **衬线** | 区块标题、详情大标题 |
| `Body` | 14.5 / 25 / 400 | 无衬线 | 正文 |
| `Label` | 12 / 16 / 600 · 字距 **.18em** | 无衬线 | 分类标签、章节小标题（**全大写**） |
| `Numeral` | 26 / 26 / 500 | **等宽** | 所有数字与时间（等宽保证列对齐） |

> **字体从哪来**：`FontFamily.Serif` 映射到系统自带 **Noto Serif CJK**，`FontFamily.Monospace` 映射到 **Droid Sans Mono**
> —— **零打包成本**。原型里的 `NotoSerifSC-VF.ttf` 只是 Windows 预览用，**不进仓库、不进 APK**。
>
> ⚠️ **待真机确认**：Noto Serif CJK 的 Bold 字重是否随 API level 齐备；缺失时降级 `SemiBold`（本表已用 SemiBold 承载 600）。
>
> **Label 是全大写** —— Compose 没有 `text-transform`，由调用方显式 `.uppercase()`（`TextLabel` 组件已封装）。
> 组件内部允许 ±1sp 微调，**不得新造型**。

---

## 3 · 组件清单（**全部自建**）

| 组件 | 职责 | 关键属性 | 落地 |
|---|---|---|---|
| `GlassSurface` | 玻璃面（承载绝大多数卡片） | 半透明 + 顶缘高光 + 双色内缘 + 环境色投影 + 噪点 | ✅ `theme/Material.kt` |
| `GlassStrip` | 玻璃条（列表项） | `GlassSurface` 变体 + 类型大写标签 + 标题 + 元信息 | ✅ |
| `GlassBackdrop` | 背景层 | 底色 + **三层径向渐变光斑**（代替 backdrop blur，见 §4.1） | ✅ |
| `Masthead` | 刊头 | Display + 副标题 + 等宽编号 + 发丝线 | ✅ |
| `StatTile` | 数据片 | 等宽数字 + 语义色 + 全大写标签 | ✅ |
| `SearchSlot` | 搜索槽 | 玻璃面 + 内嵌输入 + 结果计数 | ✅ |
| `Chip`（`ZNoteChip`） | 胶囊标签 | 选中态 = 青色描边 + 半透明底；可带尾部插槽（删除标记） | ✅ |
| `ZNoteTopBar` | 顶栏 | 返回/关闭（可选）+ 衬线标题 + 可选右侧操作 + 底部发丝线 | ✅ |
| `ZNoteTextField` | 玻璃输入框 | 玻璃面 + 内嵌 `BasicTextField` + 占位符 + 错误文案 + 可自动聚焦 | ✅ |
| `ZNoteDivider` | 发丝线 | 1dp，`glassHair` 色 | ✅ |
| `ZNoteButton` | 按钮 | 主按钮 = 琥珀渐变实心；次按钮 = 玻璃面 | ✅ |
| `StateBar` | 底部状态条 | 三段（收集箱 / 进行中 / 完成），选中态青色描边 | ✅ |
| `NoteRow` | 条目行 | 2dp 类型色竖条 + 标题 + 等宽时间 + 状态 pill | ⬜ 阶段 B |
| `Dock`（`ZNoteDock`） | 底部导航 | **悬浮药丸** + 马鞍凹口 + 中央按钮 + 4 tab（2+2） | ✅ 组件，⬜ 挂载 |
| `CaptureFab` | 悬浮捕获按钮 | 与 Dock 中央按钮同一视觉（实心圆 + 琥珀渐变 + 剪贴板图标） | ✅ |
| `Sheet` / `Toast` | 底部弹层 / 提示条 | 弹层 = 实心面 + 发丝线顶边；提示条 = 浮起 + 中性投影 | ⬜ 阶段 B |
| `Calendar` | 日历选择器 | 周期范围头 + 周/月分段 + 一周日期行 + 有内容的日子打点 | ⬜ 阶段 B |
| `TimelineRail` | 竖向时间线轨 | 一天一个点；当前天 = 琥珀实心 + 光晕 | ⬜ 阶段 B |
| `Bell` | 通知设置入口 | 刊头右上角铃铛 + 未读点 + 底部弹层 | ⬜ 阶段 B |

### 3.1 底栏（Dock）几何 —— **照参考图，别改**

| 项 | 值 |
|---|---|
| 药丸高 / 圆角 | **68dp / 34dp**（= 一半高，完全胶囊） |
| 中央按钮直径 | **60dp**，**圆心落在药丸顶边线上**（只露出上半 30dp） |
| 马鞍凹口半径 | **32dp**（**略大于**按钮半径 30dp → 露出一圈窝边） |
| 药丸左右边距 / 离底 | **35dp / 16dp** |
| tab 布局 | 4 个分 **2 + 2**，中间留 **52dp** 缺口 |

**两条别改错的地方**：

1. **轮廓必须用 path 一次画完整形状**（药丸 + 凹口），描边会顺着凹口弧线走。
   **不要用 mask 挖洞** —— mask 的切边是硬边 + 锯齿，1.25× 缩放下会出现明显锯齿环。
2. **药丸必须不透明** —— 半透明会让背后条目透上来、tab 标签直接糊掉。

---

## 4 · 材质配方

| 效果 | 做法 | Compose API |
|---|---|---|
| 玻璃面 | 半透明底（背景层用渐变光斑） | `background(surfaceRaiseStrong)` + `GlassBackdrop` 的多层径向渐变 |
| 顶缘高光 | 顶部 2dp 内侧渐变 | `drawWithContent` 里 `Brush.verticalGradient` |
| 双色内缘 | 左上冷 / 右下暖各 1dp 线 | `drawLine` × 2 |
| 噪点 | 程序化生成 180×180 贴图，平铺 | `ImageShader` + `TileMode.Repeated` + `BlendMode.Overlay`（alpha 0.05） |
| 厚度 | 环境色投影（非纯黑） | `shadow(elevation, ambientColor, spotColor)` |
| 底栏凹口 | **path 一次画完整轮廓** | `Path` + `arcTo` + `drawPath` |
| 底栏浮起 | 药丸**不透明** + 描边 | `drawPath` 两次（填充 + `Stroke`） |
| 圆角 | `Radius.control 10 / card 12 / sheet 20 / pill 34` | `RoundedCornerShape` |

### 4.1 关于"背景模糊"的平台限制（**重要，别改错**）

CSS 的 `backdrop-filter`（背后内容被模糊）**在 Compose 里没有对应 API**：
`Modifier.blur` 模糊的是**它自己和子节点**，**不是背后的兄弟节点**。

> ⚠️ **曾经的错误实现**：把 `Modifier.blur(28.dp)` 加在 `GlassBackdrop`（页面最底层）上，
> 以为"玻璃面之下就是被模糊的内容"。**实际上那一层模糊的是它自己的纯色底与光斑** ——
> 玻璃面在它**上面**，根本看不到被模糊的东西。
> 结果：**既没有效果，又有 GPU 崩溃风险**（API 31 上 `RenderEffect` 在部分设备/GPU 上会崩）。

**现在的做法 —— Solid Glass 配方**：

```kotlin
Box {
    GlassBackdrop()          // 底层：底色 + 多层径向渐变光斑（环境色的柔和过渡）
    GlassSurface { ... }     // 上层：半透明 + 顶缘高光 + 双色内缘 + 投影 + 噪点
}
```

靠**渐变本身的柔和过渡**制造层次，不依赖任何 GPU 特效。

> ⚠️ 若将来真要"背后内容被模糊"，需要**自绘 backdrop**（把背后内容画进离屏 Bitmap 再模糊）
> 或引三方库 —— 那是另一个量级的工程，**不在当前范围内**。

> ⚠️ **每条列表项都是玻璃面** → 多层半透明叠加 + 噪点 + 投影有渲染成本，需真机测帧率
> （**冷启动 < 800ms 的约束不变**，`CLAUDE.md` §3.4）。

---

## 5 · 跨端 token 与一致性

```
docs/design-tokens.json                          ← 跨端唯一数据源
        │  （core-cli/tests/tokens.rs 断言一致性）
        ▼
android/app/src/main/java/app/znote/theme/
├── Color.kt       ZNoteColor（67 token × 深浅 2 套 = 134 常量）+ ZNotePalette（67 字段）
├── Type.kt        ZNoteType（5 级字阶）
├── Spacing.kt     Space（6 档）+ Radius（4 档）+ Dock（11 档）+ IconSize
├── Theme.kt       ZNoteTheme（固定色板 + 自建字阶）+ LocalZNotePalette + statusColorOf
├── Material.kt    玻璃材质与基础组件
├── Dock.kt        底部悬浮栏 + 悬浮捕获按钮 + 自绘图标
└── Components.kt  StatusDot / SectionLabel

prototype/architecture.html                        ← HTML 设计稿（定案载体）
        │  （core-cli/tests/tokens.rs 断言 CSS 变量与 JSON 一致）
        ▼
tools/gen_html_css.py  →  HTML 的 `@generated:design-tokens` 区块（--zn-* 变量）
                         →  HTML 的 `@generated:dock-path` 区块（药丸 path + 图标）
                         →  legacy 的 `@generated:legacy-tokens`（M3 语义 → 品牌）

docs/design-motion.json                           ← 动效 token（与 token 并列但独立）
        │  （core-cli/tests/tokens.rs 断言 ↔ nav/Motion.kt ↔ HTML）
        ▼
--zn-dur-* / --zn-ease-* / @keyframes（fadeIn / fadeUp / fadeDown）
```

> ⚠️ **动效为什么不进 `design-tokens.json`**
> 颜色/尺寸**跨端共享**，动效时长**跨端不共享**（Web 侧惯例不同）——
> 这是 `SPEC-ui.md` §5 `:421` 的明文决策。所以动效**另立** `docs/design-motion.json`，
> 与 token **并列但独立**。

### 5.1 改 token 的**正确顺序**（不要手改 Kotlin / HTML）

```
1. 改 docs/design-tokens.json
2. python tools/gen_color_kt.py        ← 重新生成 Color.kt
3. python tools/gen_html_css.py        ← 重新生成 HTML 的 @generated 区块
4. cargo test -p core-cli --test tokens ← 门禁断言三处一致
5. cargo test                            ← 全量
```

> ⚠️ `core-cli/tests/tokens.rs` 断言**双向全集一致**：
> JSON 有而 Kotlin 没有 → 红；Kotlin 有而 JSON 没有 → 红。
> HTML 侧另有两条：**生成区块外不得出现 `--zn-*`**（防绕过生成器手写）、
> **每个 `--zn-*` 的值必须能在 JSON 里找到出处**。

> ⚠️ **HTML 设计稿不是自由发挥的地方** —— 它是**定案载体**，数值全部来自 token。
> 要改设计稿的视觉，先改 JSON（唯一数据源），再跑生成器。

### 5.2 颜色字节序

| 端 | 格式 | 例 |
|---|---|---|
| JSON | CSS 惯例 `#RRGGBBAA`（alpha 在后） | `#E8B87AFF` |
| Compose | `Color(0xAARRGGBB)`（alpha 在前） | `Color(0xFFE8B87A)` |

测试把两边都归一到 **AARRGGBB** 再比。

### 5.3 各端如何消费

| 端 | 机制 |
|---|---|
| **Android（现在）** | `LocalZNotePalette`（深浅自动切换）+ `ZNoteType` + `Space`；与 JSON 同值由测试保证 |
| **桌面 / Web（阶段 E）** | 从 `design-tokens.json` 导出 CSS 变量（`--zn-*`） |
| **iOS（将来）** | **视觉另按 HIG 定**（不共用色板），交互层另做 —— 与本文件无共享 token |

### 5.4 纪律

1. **组件层只读 `LocalZNotePalette`**，不直接引用 `ZNoteColor` —— 保证深浅自动切换。
2. **颜色只能来自 palette**；**尺寸只能引用 `Space.*` / `Radius.*` / `Dock.*`**。
3. **新增 token → 先改 JSON + 生成器 + 本文件，再改代码**。
4. **M3 组件只作为过渡** —— 仍在用的界面靠 `MaterialTheme`（其 `colorScheme` 由固定色板构造），
   但新界面一律用自建组件。

---

## 6 · 无障碍补齐清单（自建组件的代价）

放弃 M3 组件后，这些**必须自己补**（M3 送的是"组件自带的语义"，不送"验收"）：

| 项 | 工作量 | 说明 |
|---|---|---|
| `semantics` / `role` / `contentDescription` | 30–45 行 | 每个组件 3–5 行；**图标按钮必须逐个标注** |
| **焦点陷阱** | **60–90 行** | 底部弹层 / 弹窗内焦点循环、关闭后焦点归还触发元素。**M3 也不自带这块** |
| 触摸目标 ≥ 48dp | 5–10 行 | `Modifier.minimumInteractiveComponentSize()`；主要看图标按钮 |
| 涟漪 / 按压反馈 | 20–30 行 | 自建 `Indication` 或 `MutableInteractionSource` |
| 字体缩放（`sp` 而非 `dp`） | 约 30 分钟 + 若干处修 | 1.3× / 2.0× 缩放下不得截断 |
| **TalkBack 手工验收** | 0.5 天 | 焦点顺序、朗读文本、弹层焦点 |
| **大字体走查** | 0.25 天 | 逐屏 × 2 档缩放 |
| **合计** | **120–180 行 + 1.5–2.5 人日** | 对比走 M3 组件只需 ~25 行 → **差额约 100–150 行** |

### 6.1 无障碍基线

| 项 | 要求 |
|---|---|
| 最小点击区域 | **≥ 48dp** |
| 状态识别 | **颜色 + 文字双通道**（`StatusDot`）→ 不依赖单一颜色 |
| 列表项朗读 | 「标题，状态，进行中，3 天前」—— **整条是一个无障碍节点** |
| 焦点顺序 | 搜索 → chip → 今日区块 → 列表 → 捕获按钮 |
| 对比度 | 由固定色板保证（**不再是"系统按壁纸生成时已校正"**）—— 改色必须自己核 |

---

## 7 · 分批落地

| 批次 | 内容 | 状态 |
|---|---|---|
| **V1 · 主题层** | 色板 / 字阶 / 间距 / `Theme` / 玻璃材质 / 底栏组件 / 捕获按钮 | ✅ **已完成** |
| **V2 · 首屏** | 刊头 + 统计四宫格 + 搜索槽 + chip 行 + 玻璃条列表 | ✅ **已完成** |
| **V3 · 详情页 / 捕获页 / 错误页** | ✅ **已完成（V2.13）** —— 全部换成自建组件；`DatePicker` 暂保留 M3（自建日历成本过高，配色已由固定色板驱动） | ✅ |
| **V4 · 底栏挂载** | `Dock` 接入导航（依赖 `SPEC-screens.md` 的屏幕落地） | ⬜ 阶段 B |
| **V5 · 辅助组件** | `Calendar` / `TimelineRail` / `Bell` | ⬜ 阶段 B |
| **V6 · 无障碍补齐** | §6 全部条目 + 两轮验收 | ⬜ 阶段 B |
| **V7 · 深浅主题切换** | ✅ **已完成（V2.13）** —— 首屏 `⋮` → 外观 → 跟随系统 / 深色 / 浅色；偏好持久化在 `ThemeStore` | ✅ |

> **纪律**：每个批次结束时 `assembleDebug` + `testDebugUnitTest` 必须绿；
> 视觉改动**不得**改数据层与仲裁规则。

---

## 8 · 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| v1 | 2026-11-05 | 初版。**浅色纸质感**基调；颜色 / 排版 / 间距 / 圆角四类 token；6 个基础组件；8 个自绘图标；深色"夜间纸张"策略；无障碍基线 |
| v2.0 | 2026-11-05 | **D30 反转**：全面改为 **Material Design 3 + Material You 动态取色**。放弃纸质感全套。保留三样：间距 token、状态语义色、`StatusDot` / `SectionLabel`。`design-tokens.json` 简化为「状态色 + 尺寸」 |
| **v3.0** | 2026-11-08 | **D35 反转（视觉层）**：改为**固定品牌色板 + 全自建组件 + 自建字阶 + 玻璃材质**，深浅两套并行。撤销 Material You 与 M3 视觉规范（交互层保留）。`design-tokens.json` 升 v3.0.0（67 token × 2 套 + 5 级字阶 + 16 个尺寸）；新增 `tools/gen_color_kt.py` 生成器；门禁扩展到颜色 / 字阶 / 尺寸三段双向断言。新增组件：`GlassSurface` / `GlassStrip` / `GlassBackdrop` / `Masthead` / `StatTile` / `SearchSlot` / `ZNoteChip` / `StateBar` / `ZNoteDock` / `CaptureFab`。新增 §4 平台限制说明与 §6 无障碍补齐清单 |
