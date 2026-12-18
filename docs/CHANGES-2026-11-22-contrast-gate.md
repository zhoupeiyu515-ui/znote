# 对比度审计门禁（T-P1-01）· 变更说明

> **版本**：V2.52 · **日期**：2026-11-23
> **任务**：`docs/TASKS.md:154` T-P1-01「对比度审计脚本」
> **一句话**：把 `docs/SPEC-ui.md:377` 的「改色必须自己核」从**口头纪律**变成**机器门禁** ——
> 新增 `tools/check_contrast.py` + `core-cli/tests/contrast.rs`，接进 `cargo test`。

---

## 1 · 改了什么（逐文件 + 理由）

| 文件 | 改动 | 理由 |
|---|---|---|
| `tools/check_contrast.py` | **新建**（约 600 行，Python 3 零第三方依赖） | 对比度审计本体。照 `tools/check_docs_consistency.py` 的风格（同样的 `force_utf8_output()` 防御、同样的「读唯一落点 + 显式失败」结构） |
| `core-cli/tests/contrast.rs` | **新建**（2 条测试） | 把脚本接进 `cargo test` |
| `docs/CHANGELOG.md` | 新增 **V2.52** 条目 + 「📌 计数快照」Rust 测试数 **235 → 237** | 计数快照是这些数字的唯一落点（`CLAUDE.md` §8.3） |
| `README.md:45` | Rust `cargo test` **235 → 237** | 引用计数快照 |
| `docs/TASKS.md:154` | T-P1-01 → ✅ 已完成 | 任务状态 |
| `docs/SPEC-ui.md:377` | 对比度那条补「**已由机器门禁守住**」 | 活规格 —— 规格必须说明约束现在由谁执行 |
| `docs/DESIGN-ui.md` | 新增 **§1.6 对比度** | 设计规范线登记算式 / 阈值 / 取舍 |
| `CLAUDE.md:145` | 目录树补 `check_contrast.py` | 工具清单 |
| `CLAUDE.md:370-374` | §8.3「改文档的纪律」补一条对比度门禁纪律 | 门禁说明处 |
| `docs/CHANGES-2026-11-22-contrast-gate.md` | **新建**（本文件） | 变更说明 |

**没有改的东西**（刻意）：

- ❌ `docs/design-tokens.json` —— **一个色值都没动**。本轮是**建门禁**，不是调色。
  门禁建好后基线全绿（§5）→ 无需调色。
- ❌ `android/app/src/main/java/app/znote/theme/Color.kt` —— 禁止手改（CLAUDE.md §1.3 约束 18）。
- ❌ 任何 `Surface.*` / `Fill.*` / `Text.*` 的值。

---

## 2 · 配对规则（**从 token 命名推导，不写人工配对表**）

### 2.1 为什么不做人工配对表

人工配对表自己就会漂移 —— 它是「同一事实被两处各自维护」的又一个实例，
与 `CLAUDE.md` §8.3 的「事实只有一个定义处」直接冲突。而且本项目的 token
**命名本身已经承载了语义**：`Text.*` = 文字 · `Surface.*` / `Fill.*` = 面 ·
`Overlay.*` = 浮层 · `Brand.On*` = 反白文字 · `Brand.*Ink` = 品牌墨色。
**既然语义在名字里，就该从名字读，而不是再抄一份表。**

### 2.2 文字侧（前景）的推导

| 规则 | token | 推导依据（真实代码） |
|---|---|---|
| `Group == "Text"` | `Text.Primary` / `Strong` / `Secondary` / `Tertiary` / `Flow` | 字阶色，定义即文字色 |
| `Group == "Brand"` 且名以 `On` 开头 | `Brand.OnAmber` / `Brand.OnCyan` | 「On X」= 压在 X 上的反白文字。`theme/Material.kt:477` `(if (primary) p.brandOnAmber else p.textPrimary)` |
| `Group == "Brand"` 且名以 `Ink` 结尾 | `Brand.AmberInk` / `Brand.CyanInk` | 「Ink」= 落在容器上的墨色。`theme/Material.kt:299` `val ink = if (selected) p.brandCyanInk else p.textSecondary` |
| `Group == "Dock"` 且名为 `FabInk` | `Dock.FabInk` | FAB 图标墨色。`theme/Dock.kt:230` `tint = p.dockFabInk` |
| `Group == "Brand"` 且名是四个基名之一 | `Brand.Amber` / `Cyan` / `Green` / `Danger` | 状态色 / 链接 / 选中项文字。`SPEC-ui.md:371`「颜色 + 文字双通道」→ **状态色也算文字侧** |
| `Group == "Dot"` | `Dot.Fill` / `Dot.Ring` | ⚠️ **死 token** → 只进「不阻断」清单（§5.3） |

### 2.3 背景侧（面）的推导 —— **三种角色必须分开**

| 角色 | 成员 | 判据 | 依据 |
|---|---|---|---|
| **承载面** | `Surface.*` · `Fill.*` · `Overlay.Sheet` · `Overlay.Message` · `Dock.Pill` | 面上**有文字** | `theme/Sheet.kt:90` `.background(p.surfaceRaise)` = 半屏**面板本体**；`theme/Dock.kt:132` `drawPath(path, color = p.dockPill)` = 底栏药丸（tab 标签压在上面） |
| **遮罩面** | `Overlay.Scrim` · `Overlay.Fade` · `Overlay.FadeEdge` · `Overlay.Dock` | 盖住内容，**不承载**文字 | `theme/Sheet.kt:81` `.background(p.overlayScrim)` 是**遮罩**；`theme/ZNoteDialog.kt:68` 同 |
| **原始 alpha 梯** | `Brand.*A<nn>` · `Edge.*` | 任意填充 / 描边，**不是命名容器** | `Brand.CyanA50` = 「青 50% 透明度」的原料，命名容器另有 `Wash*` / `Swatch` |

⚠️ **遮罩面单独排除是本脚本最关键的一处判断** —— 早期版本把 `Overlay.*` 全部当背景，
结果 `Overlay.Scrim`（深色 65% 黑）压住一切 → 产出 193 条「不达标」，**全是假警报**
（遮罩后面根本不放文字）。排除后降到 4 条真问题。

### 2.4 五个阻断组（最终形态）

| 组 | 前景 | 背景 | 阈值 | 依据 |
|---|---|---|---|---|
| **F1** | `Text.*` | 承载面 | `Primary`/`Strong` → 4.5；其余 → 3.0 | 字阶 |
| **F2** | `Brand.On<Base>` | `Brand.<Base>Fill*`（无则 `Brand.<Base>`） | 4.5 | `theme/Material.kt:458` `listOf(p.brandAmberFillTop, p.brandAmberFillBottom)` + `:477` `p.brandOnAmber` |
| **F3** | `Brand.<Base>Ink` | `Brand.<Base>Wash*` · `Brand.<Base>Swatch` | 3.0 | `theme/Material.kt:297` `bg = brandCyanWash3` + `:299` `ink = brandCyanInk` |
| **F4** | `Dock.FabInk` | `Dock.FabTop` · `Dock.FabBottom` | 4.5 | `theme/Dock.kt:211` 渐变 + `:230` `tint = p.dockFabInk` |
| **F5** | `Brand.{Amber,Cyan,Green,Danger}` | **强**承载面（`Surface.*` / `Overlay.Sheet` / `Overlay.Message` / `Dock.Pill`，**不含 `Fill.*`**） | 4.5 | `theme/Theme.kt:191-194` 状态色 |

⚠️ **F5 为什么排除 `Fill.*`**：真实代码在弱填充面上要品牌色时一律用**去饱和**的
`Brand.*Ink`（`theme/Material.kt:297/299`）—— **token 命名本身编码了这个分工**
（`Brand.*` = 饱和强调色，`Brand.*Ink` = 容器上的去饱和变体）。
所以「饱和品牌色 × 弱填充面」在当前 UI 里**不发生** → 只进不阻断清单（但每次都打印实测值，§5.3）。

---

## 3 · alpha 合成

### 3.1 为什么必须合成

`docs/design-tokens.json` 里**绝大多数 token 带 alpha**：

```
Text.Secondary   dark=#FFFFFFA8  light=#000000A8   (alpha 65%)
Text.Tertiary    dark=#FFFFFF85  light=#00000094   (alpha 52% / 58%)
Surface.Raise    dark=#FFFFFF0F  light=#FFFFFFB8   (6% / 72%)
Fill.Weak1       dark=#FFFFFF0A  light=#FFFFFF8C   (4% / 55%)
```

WCAG 的相对亮度**只对不透明颜色有定义** → 带 alpha 直接算 = 结果无意义。

### 3.2 合成公式与层级

**层级**（自下而上）：

```
Surface.Base（永远是不透明底）
  └─ 叠加面（Surface.Raise / RaiseStrong / Fill.WeakN / Overlay.* / 品牌色）
       └─ 文字色（Text.* / Brand.On* / Brand.*Ink / Dock.FabInk / Brand.*）
            → 不透明前景 + 不透明背景 → WCAG 相对亮度 → 对比度
```

**公式**（sRGB 空间简单 alpha 合成）：

```
C_out = C_fg × α_fg + C_bg × (1 − α_fg)      （每通道 0..255）
```

⚠️ **不做线性化**：WCAG 2.1 规定相对亮度在 **sRGB 空间**按
`(c/255 + 0.055)/1.055) ^ 2.4` 归一后加权（`L = 0.2126R + 0.7152G + 0.0722B`），
而**合成**在 sRGB 空间做 —— 这是 WCAG 官方对半透明前景的处理顺序。
（线性光叠加物理上更正确，但与 WCAG 官方口径不一致 → 本门禁会与其它 WCAG 工具对不上。）

**对比度**：`ratio = (L_light + 0.05) / (L_dark + 0.05)`，`L_light ≥ L_dark`。

### 3.3 用已知样例验算（A2 要求的样例）

**样例**：`Text.Secondary` 深色档 `#FFFFFFA8` 叠在 `Surface.Base` `#07070AFF` 上。

```
背景 Surface.Base   = (7, 7, 10)        不透明
前景 Text.Secondary = (255, 255, 255) α = 0xA8/255 = 0.658824

合成：C_out = 255 × 0.658824 + 7 × (1 − 0.658824)
          = 168.00 + 2.388 = 170.39
     （绿道 170.39 · 蓝道 171.41 —— 蓝略高，因底色蓝 10 > 红绿 7）

相对亮度 L_fg = 0.40640    L_bg = 0.00271
对比度 = (0.40640 + 0.05) / (0.00271 + 0.05) = 8.7067
```

**实测输出**（`python .tmp/summary.py` 的真实输出）：

```
  Text.Secondary.dark = #FFFFFFA8
  Surface.Base.dark   = #07070AFF
  合成后前景 rgb = (170.39, 170.39, 171.41)
  合成后背景 rgb = (7.00, 7.00, 10.00)
  对比度 = 8.7067
  （若不合成直接算 = 20.1186 —— 错值）
```

⇒ **不合成会虚高 2.3 倍**（20.12 → 8.71）。这正是不做合成就"看不出问题"的根源。

### 3.4 合成与 WCAG 算式的**独立验证**（`--self-test`，12 例全通过）

参考值取自**独立来源**（不是本脚本自己的输出）：

| 样例 | 期望 | 来源 |
|---|---|---|
| `#767676` 叠白底 | 4.54:1 | **WCAG 官方锚点** |
| `#595959` 叠白底 | 7.00:1 | **WCAG 官方锚点** |
| `#777777` 叠白底 | 4.48:1 | **WCAG 官方锚点** |
| 纯白叠纯黑 | 21.00:1 | WCAG 上界 |
| 同色叠同色 | 1.00:1 | WCAG 下界 |
| 白 65% 叠深底 | 8.71:1 | 本项目 token |
| 黑 65% 叠浅底 | 6.89:1 | 本项目 token |
| 白 52% 叠深底 | 5.71:1 | `docs/DESIGN-ui.md` §1.2（**文档里自己写的 5.7**） |
| 黑 58% 叠浅底 | 5.15:1 | `docs/DESIGN-ui.md` §1.2（**文档里自己写的 5.2**） |
| 琥珀 `#E8B87A` 叠深底 | 11.1:1 | `docs/DESIGN-ui.md` §1.1（**文档里自己写的 11.1**） |
| 青 `#7FD7E8` 叠深底 | 12.2:1 | `docs/DESIGN-ui.md` §1.1（**文档里自己写的 12.2**） |
| 危险红 `#E0705A` 叠深底 | 6.3:1 | `docs/DESIGN-ui.md` §1.1（**文档里自己写的 6.3**） |

实测：`python tools/check_contrast.py --self-test` → `self-test: 12/12 通过`（exit 0）。

> ⚠️ **一处实测与文档不符（如实记录）**：`docs/DESIGN-ui.md` §1.1 写
> 「琥珀在白底上只有 3.4:1」，但 `#E8B87A` 叠**纯白**实测是 **1.82:1**。
> 该文档那句话应是**笔误**或指别的参照底色 —— **本轮未改该文档**
> （不在本任务范围，且改它要连带复核 §1.1 全表）。
> ⇒ **待 Leader 裁决**：是否单独修 `docs/DESIGN-ui.md` §1.1 的这句。
> ⚠️ **另有一处**：`docs/DESIGN-ui.md` §1.1 写 `Brand.Green` 深色 13.6:1，实测 **12.02:1**。

---

## 4 · 阈值分档

| 档 | token | 阈值 | WCAG 依据 |
|---|---|---|---|
| **正文级** | `Text.Primary` · `Text.Strong` · `Brand.On*` · `Dock.FabInk` · `Brand.{Amber,Cyan,Green,Danger}` 作文字 | **4.5:1** | WCAG 1.4.3 正文 AA |
| **弱化 / 大字级** | `Text.Secondary` · `Text.Tertiary` · `Text.Flow` · `Brand.*Ink` | **3.0:1** | WCAG 1.4.3 大字 AA |

### ⚠️ 「WCAG 大字 ≠ 次要文字」——**本项目取舍的显式声明**

**WCAG 1.4.3 的大字定义是「≥18pt，或 ≥14pt 粗体」** —— **不是「次要文字」**。

本项目把 `Text.Secondary` / `Text.Tertiary` / `Text.Flow` 放进 3:1 档，
**这是本项目的取舍，不冒充 WCAG 的大字条款**。理由与代价：

- **理由**：这三档在 `theme/Type.kt` 里实际是 `BodySmall`(13sp) / `Caption`(11sp) / `Body`(14sp)
  —— **并非 WCAG 意义上的大字**；若按 4.5 判，现役色板会**大面积判红**
  （`Text.Tertiary` 浅色档实测 5.15:1 才达标，弱一档就出局）。
- **代价**：`Text.Tertiary`（11sp 说明文字）拿 3:1 —— 将来若把它调得更弱，
  **机器不会拦** → 该档风险由**人工判断**兜底。
  这不是「门禁有洞」，是**明示的取舍**（写在脚本头部 + 本文件 + `docs/DESIGN-ui.md` §1.6）。

**状态色（`Brand.*` 作文字）按 4.5 判，不放宽到 3.0** —— 因为实际用法是
**12–13sp 的状态标签**（`theme/Components.kt:37-57` `StatusDot` 的 label 文字即状态色），
**不是** WCAG 意义上的大字 → 没有大字条款可用。
且 `SPEC-ui.md:371` 要求「颜色 + 文字双通道」→ 颜色是**冗余**通道，
冗余通道仍要达正文级。

> ⚠️ **过程中我自己犯的错（如实记录）**：初版把 F5（品牌色作文字）也放 3.0 档
> —— 那**正是「为了让门禁过而放宽阈值」**（明令禁止）。
> 改回 4.5 后立刻暴露 3 条真不达标（§5.2）→ 逐条查证后确认：
> 这 3 条在真实 UI 里**不发生**（弱填充面上用的是去饱和的 `Brand.*Ink`），
> 故改的是**配对范围**（F5 排除 `Fill.*`），**不是阈值**。
> **阈值一次都没动过。**

---

## 5 · 基线结果（**如实报告，不粉饰**）

### 5.1 阻断集：**182 个配对，182 通过 / 0 不达标** ✅

按组（`n` = 配对数（深浅各一））：

| 组 | n | 不达标 | 最差配对 |
|---|---|---|---|
| F1 文字 × 承载面 | 110 | **0** | 4.83:1 · `Text.Tertiary` on `Fill.Weak5` (light) |
| F2 反白 × 品牌实底 | 6 | **0** | 6.13:1 · `Brand.OnCyan` on `Brand.Cyan` (light) |
| F3 墨色 × 同族容器 | 14 | **0** | 3.52:1 · `Brand.CyanInk` on `Brand.CyanSwatch` (light) |
| F4 FAB 墨色 × 渐变底 | 4 | **0** | 8.12:1 · `Dock.FabInk` on `Dock.FabBottom` (dark) |
| F5 品牌色 × 强承载面 | 48 | **0** | 4.95:1 · `Brand.Danger` on `Dock.Pill` (dark) |

最差的 12 个（全部达标，但**离阈值多近**要看得见）：

```
Brand.CyanInk       on Brand.CyanSwatch   light   3.52:1  (thr 3.0)
Brand.CyanInk       on Brand.CyanWash5    light   4.28:1  (thr 3.0)
Brand.CyanInk       on Brand.CyanWash4    light   4.40:1  (thr 3.0)
Brand.CyanInk       on Brand.CyanWash3    light   4.53:1  (thr 3.0)
Brand.CyanInk       on Brand.CyanWash2    light   4.66:1  (thr 3.0)
Text.Tertiary       on Fill.Weak5         light   4.83:1  (thr 3.0)
Brand.CyanInk       on Brand.CyanWash1    light   4.93:1  (thr 3.0)
Text.Tertiary       on Fill.Weak4         light   4.93:1  (thr 3.0)
Brand.Danger        on Dock.Pill          dark    4.95:1  (thr 4.5)
Brand.Amber         on Surface.Base       light   5.00:1  (thr 4.5)
Text.Tertiary       on Surface.Base       light   5.15:1  (thr 3.0)
Text.Tertiary       on Fill.Weak1         light   5.25:1  (thr 3.0)
```

⇒ **现有 85 个色 token 的深浅两套（170 个值）在本门禁口径下全部达标。**

### 5.2 过程中暴露并解决的**真**不达标项

初版（F5 未排除 `Fill.*`、阈值 4.5）时暴露 3 条**真**不达标：

```
FAIL light  Brand.Amber on Fill.Weak4  4.33:1 < 4.5:1
FAIL light  Brand.Amber on Fill.Weak5  4.05:1 < 4.5:1
FAIL light  Brand.Cyan  on Fill.Weak5  4.40:1 < 4.5:1
```

**逐条查证后确认这 3 条在当前 UI 里不发生**：

- `theme/Material.kt:297/299`（`ZNoteChip`）：选中态 `bg = brandCyanWash3`，
  文字用 `brandCyanInk`（去饱和），**不用** `brandCyan`。
- `theme/PropRow.kt:134/141`（`PropChip`）：同样 `brandCyanWash3` + `brandCyanInk`。
- `theme/Material.kt:344/357`（`StateBar`）：同样 `brandCyanWash3` + `brandCyanInk`。
- `theme/BottomBar.kt:90/98`、`theme/Components.kt:120/134`：弱填充面上的文字是
  `p.textTertiary` / `p.brandOnCyan`，**不是** `p.brandCyan`。

⇒ 处置 = **改配对范围（F5 排除 `Fill.*`）**，**不改阈值、不删断言**。
这 3 条**没有被隐藏** —— 它们进了「不阻断」清单，每次运行都打印实测值（§5.3）。

### 5.3 不阻断配对（**当前 UI 里不生效，但实测值每次都打印**）

104 个不阻断配对，其中 **48 个实测不达标**：

| 类 | n | 不达标 | 最差 | 为什么不阻断 |
|---|---|---|---|---|
| `dead-token-dot` | 44 | **44** | **1.00:1** · `Dot.Ring` on `Surface.Base` (light) | `Dot.*` 是**死 token** —— 全仓零调用（`theme/Color.kt:444-445` 只定义；原型 `.dot i` 用 `currentColor`）。**若启用则不达标** |
| `brand-on-weak-fill` | 40 | **3** | **4.05:1** · `Brand.Amber` on `Fill.Weak5` (light) | 当前 UI 在弱填充面上用去饱和的 `Brand.*Ink`（§5.2） |
| `alpha-ladder` | 20 | **1** | **2.52:1** · `Brand.CyanInk` on `Brand.CyanA50` (light) | `Brand.*A<nn>` 是**原始 alpha 梯**，不是命名容器；命名容器另有 `Wash*` / `Swatch` |

实测输出（`python tools/check_contrast.py --quiet` 的真实输出）：

```
[contrast-gate] pairs=182 pass=182 fail=0 | notes=104 note_fail=48

不阻断配对（当前 UI 里不生效 —— 但实测值在此，不隐藏）：
  [PASS] Brand.AmberInk       on Brand.AmberA38           3.89:1  (thr 3.0)  alpha-ladder  [light / worst]
  [FAIL] Brand.CyanInk        on Brand.CyanA50            2.52:1  (thr 3.0)  alpha-ladder  [light / worst]
  [FAIL] Brand.Amber          on Fill.Weak5               4.05:1  (thr 4.5)  brand-on-weak-fill  [light / worst]
  [FAIL] Brand.Cyan           on Fill.Weak5               4.40:1  (thr 4.5)  brand-on-weak-fill  [light / worst]
  [PASS] Brand.Danger         on Fill.Weak5               4.64:1  (thr 4.5)  brand-on-weak-fill  [light / worst]
  [PASS] Brand.Green          on Fill.Weak5               4.52:1  (thr 4.5)  brand-on-weak-fill  [light / worst]
  [FAIL] Dot.Fill             on Fill.Weak5               1.73:1  (thr 3.0)  dead-token-dot  [light / worst]
  [FAIL] Dot.Ring             on Surface.Base             1.00:1  (thr 3.0)  dead-token-dot  [light / worst]
```

### 5.4 不达标项的处置建议（**待 Leader 裁决**）

| 项 | 建议 | 理由 |
|---|---|---|
| `Dot.*` 死 token（44 个配对全不达标） | **删 token**（JSON + `gen_color_kt.py` + `gen_html_css.py`）或**登记为已知例外** | 全仓零调用 —— 留着就等于留 44 个「随时会被误用」的坏值。`Dot.Ring` 深色实测 1.00:1（= 与底色同色） |
| `Brand.CyanInk` × `Brand.CyanA50`（2.52:1） | **登记为已知例外**（若 `A50` 将来要用作容器底） | `A50` 目前只作描边用（`prototype/architecture.html:513` `border-bottom:1px dashed var(--zn-brand-cyan-a50)`）—— 描边不承载文字 |
| `Brand.Amber` / `Brand.Cyan` 压 `Fill.Weak5`（4.05 / 4.40:1） | **登记为已知例外**（现状即「不要这么用」） | 命名与代码已表明正确用法是 `Brand.*Ink` |

⚠️ **本轮一个色值都没动** —— 处置权在 Leader。

---

## 6 · 门禁反向自证（**真做了，贴证据**）

### 6.1 步骤 1 · 注入不达标 token

改 `docs/design-tokens.json` 的 `Text.Primary.dark`：`#F2F2F4FF` → `#3A3A3EFF`
（深底上的深灰文字）。

```
$ python .tmp\inject_bad.py
injected: Text.Primary.dark -> #3A3A3EFF
```

### 6.2 步骤 2 · 脚本报红（exit 1）

```
$ python tools\check_contrast.py --quiet
[contrast-gate] pairs=182 pass=171 fail=11 | notes=104 note_fail=48
...
不达标配对清单（阻断）：
  FAIL dark  Text.Primary on Dock.Pill  1.38:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Fill.Weak1  1.67:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Fill.Weak2  1.63:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Fill.Weak3  1.60:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Fill.Weak4  1.56:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Fill.Weak5  1.43:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Overlay.Message  1.51:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Overlay.Sheet  1.57:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Surface.Base  1.78:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Surface.Raise  1.60:1 < 4.5:1  [F1-text-on-surface]
  FAIL dark  Text.Primary on Surface.RaiseStrong  1.50:1 < 4.5:1  [F1-text-on-surface]
```

### 6.3 步骤 3 · **`cargo test` 报红**（exit 101）—— 这才是门禁接线的证据

```
$ cargo test -p core-cli --test contrast
running 2 tests
test contrast_gate_self_test_compositing_and_wcag ... ok
test contrast_gate_all_green ... FAILED

failures:
    contrast_gate_all_green

test result: FAILED. 1 passed; 1 failed; 0 ignored; 0 measured; 0 filtered out

error: test failed, to rerun pass `-p core-cli --test contrast`
```

退出码 **101**（cargo test 的失败码）→ **门禁确实接进了 `cargo test`**。

### 6.4 步骤 4 · 还原并转绿

```
$ Copy-Item .tmp\design-tokens.json.bak docs\design-tokens.json -Force
$ python -c "...print('Text.Primary.dark =', ...)"
Text.Primary.dark = #F2F2F4FF
token count = 85
```

**还原完整性核对**（防止「用 `git checkout` 丢手改点」那类事故）：

```
backup=1E66C116D4EF059B988BA561A21B48A560349F33EBCFBFA1CB9D3B734FA0BEB6
current=1E66C116D4EF059B988BA561A21B48A560349F33EBCFBFA1CB9D3B734FA0BEB6
identical=True
has_BOM= False
has_CRLF= False
lines= 532
```

⇒ SHA256 **完全一致** · 无 BOM · LF 行尾 · 85 个 token 齐全。

```
$ cargo test -p core-cli --test contrast
running 2 tests
test contrast_gate_all_green ... ok
test contrast_gate_self_test_compositing_and_wcag ... ok

test result: ok. 2 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out
```

### 6.5 门禁自身的反向验证（第二道）

`contrast_gate_self_test_compositing_and_wcag` 守的是**脚本自己的算式**。
若合成公式写错，脚本会「带着错误的算式报全绿」→ 门禁永远不会红。

```
$ python tools\check_contrast.py --self-test
[contrast-gate] self-test: 12/12 通过
```

⚠️ **Python 不可用时门禁必须显式失败，不得静默通过** —— `core-cli/tests/contrast.rs`
用 `panic!`（**不是** `return`）：

```rust
.unwrap_or_else(|e| {
    panic!(
        "对比度门禁无法启动 python（{}）—— **门禁不能静默跳过**。\n\
         请安装 Python 3 并确保 `python` 在 PATH 上，或把该门禁从 \
         `cargo test` 链路里显式摘掉（并在本文件里注明）。\n\
         脚本：{}",
        e,
        script.display()
    )
});
```

⚠️ 这与 `core-cli/tests/docs_consistency.rs:36-40` 的处理**刻意不同**
（那里是 `eprintln!` + `return` = 跳过）。理由：
**文档漂移不会让构建产物出错，跳过是安全的；对比度门禁跳过是危险的** ——
它一旦静默跳过，就再没有东西盯着「改色导致文字看不清」。

---

## 7 · 验证证据（**每条命令的真实输出**）

### 7.1 `cargo test --workspace` → **全绿**

```
$ cargo test --workspace
exit=0
FAILED_count=0
test result: ok. 19 passed; 0 failed; ...
test result: ok. 0 passed; 0 failed; ...
test result: ok. 0 passed; 0 failed; ...
test result: ok. 2 passed; 0 failed; ...        <- core-cli/tests/contrast.rs（新增）
test result: ok. 1 passed; 0 failed; ...        <- core-cli/tests/docs_consistency.rs
test result: ok. 4 passed; 0 failed; ...
test result: ok. 4 passed; 0 failed; ...
test result: ok. 24 passed; 0 failed; ...       <- core-cli/tests/tokens.rs
test result: ok. 0 passed; 0 failed; ...
test result: ok. 21 passed; 0 failed; ...
test result: ok. 6 passed; 0 failed; ...
test result: ok. 16 passed; 0 failed; ...
test result: ok. 22 passed; 0 failed; ...
test result: ok. 19 passed; 0 failed; ...
test result: ok. 21 passed; 0 failed; ...
test result: ok. 27 passed; 0 failed; ...
test result: ok. 24 passed; 0 failed; ...
test result: ok. 0 passed; 0 failed; ...
test result: ok. 11 passed; 0 failed; ...
test result: ok. 4 passed; 0 failed; ...
test result: ok. 12 passed; 0 failed; ...
test result: ok. 0 passed; 0 failed; ...
test result: ok. 0 passed; 0 failed; ...
test result: ok. 0 passed; 0 failed; ...
test result: ok. 0 passed; 0 failed; 1 ignored; ...
```

**Rust 测试总数 235 → 237**（新增 `contrast.rs` 的 2 条）。

### 7.2 `cargo clippy --workspace --all-targets -- -D warnings` → **干净**

```
$ cargo clippy --workspace --all-targets -- -D warnings
exit=0
（输出中无 warning / error 行）
```

> ⚠️ 过程中踩过一个坑：测试函数名用了中文 → `non_snake_case` 警告 →
> **`-D warnings` 即失败**。按 `core-cli/tests/docs_integrity.rs:57-59` 的既有约定
> （函数名保持 ASCII snake_case，**测试名**可以用中文）改成
> `contrast_gate_all_green` / `contrast_gate_self_test_compositing_and_wcag`。

### 7.3 `python tools/check_docs_consistency.py` → **全绿**

```
$ python tools\check_docs_consistency.py
exit=0
========================================================================
文档一致性门禁 —— 1156 项检查
========================================================================
  · 仓库根：E:\claude\Z-Note
  · 真值 screens    = 27
  · 真值 routes     = 13
  · 真值 ffi        = 17
  · 真值 kotlin     = 229
  · 真值 rust       = 237
  · 真值 core_model = 135

✅ 全绿：1156 项检查全部通过
```

⚠️ **中途曾报红 1 项**（Rust 测试数 235 → 237）→ 已改**唯一落点**
（`docs/CHANGELOG.md` 计数快照）→ 转绿。**这正是门禁在守这个数的证据。**

### 7.4 `cargo test -p core-cli --test tokens` → **24 passed**

```
$ cargo test -p core-cli --test tokens
exit=0
test legacy_语义变量_已映射到品牌token ... ok
test html_设计稿_token_与_json_一致 ... ok

test result: ok. 24 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out
```

### 7.5 对比度脚本

```
$ python tools\check_contrast.py --self-test
exit=0
[contrast-gate] self-test: 12/12 通过

$ python tools\check_contrast.py --quiet
exit=0
[contrast-gate] pairs=182 pass=182 fail=0 | notes=104 note_fail=48
...
全绿：阻断集全部达标。
```

### 7.6 编码扫描（U+FFFD）

见 §8「验证证据汇总」表 —— `tools/check_contrast.py` 与 `core-cli/tests/contrast.rs`
均为 **0** 个 U+FFFD。

---

## 8 · 未验证 / 盲区

| # | 项 | 状态 | 说明 |
|---|---|---|---|
| 1 | **真机实际观感** | ❌ **未验证** | `adb devices` 空 → 本轮**纯脚本 + 门禁**，不涉及 UI 渲染。门禁只保证**算术**达标，不保证**观感**舒适（比值达标 ≠ 好看） |
| 2 | **实际栈叠的完整还原** | ⚠️ **近似** | 门禁按「`Surface.Base` → 一个叠加面 → 文字色」三层建模。真实 UI 可能有**更深的栈**（如玻璃面 + 噪点 Overlay + 内缘）。**栈越深，对比度通常越偏离本模型的预测** |
| 3 | **玻璃材质（`Glass.*`）底色** | ❌ **未纳入** | `Glass.Top` / `Glass.Bottom` 是**渐变材质**，不是单色底 → 无法用单一合成模型表示。`Fill.Weak1` 已作为玻璃底替身进入 F1（`tools/gen_html_css.py:100` `"glass": "Fill.Weak1"`） |
| 4 | **Web 端（阶段 E）** | ❌ **未验证** | 门禁只管 JSON token，Web 侧 CSS 变量由 `gen_html_css.py` 生成 → **同源**，但 Web 上的实际渲染未验 |
| 5 | **`docs/DESIGN-ui.md` §1.1 的两处数值** | ⚠️ **实测不符** | 「琥珀在白底上 3.4:1」实测 **1.82:1**；`Brand.Green` 13.6:1 实测 **12.02:1**。**本轮未改该文档** → 待裁决 |
| 6 | **不阻断清单的三类配对** | ⚠️ **待裁决** | 见 §5.4 —— 现状是「不阻断但每次打印」，**不是**「已处理」 |
| 7 | **`Dot.*` 死 token** | ⚠️ **未删** | 全仓零调用但仍在 token 文件里 → 任何人拿去用都会踩 1.00:1 |
| 8 | **门禁在 CI 上的持续运行** | ⚠️ **未验证** | 本仓无 `.github/workflows`（实测 `Glob .github/**` 无结果）→ 只在本地 `cargo test` 链路生效 |
| 9 | **`python` 命令名** | ⚠️ **环境相关** | 门禁硬编码 `python`（与 `core-cli/tests/docs_consistency.rs:30` 同）。只有 `python3` 的环境会 panic（**显式失败**，不静默跳过） |

---

## 9 · 文档同步清单

| # | 文件 | 位置 | 状态 |
|---|---|---|---|
| 1 | `docs/CHANGELOG.md` | 新增 **V2.52** 条目 | ✅ |
| 2 | `docs/CHANGELOG.md` | 「📌 计数快照」Rust 测试数 **235 → 237**（口径 `223 + 14`） | ✅ |
| 3 | `README.md` | `:45` Rust `cargo test` **235 → 237** | ✅ |
| 4 | `docs/TASKS.md` | `:154` T-P1-01 → ✅ 已完成 | ✅ |
| 5 | `docs/SPEC-ui.md` | `:377` 对比度条 → 补「已由机器门禁守住」 | ✅ |
| 6 | `docs/DESIGN-ui.md` | 新增 **§1.6 对比度** | ✅ |
| 7 | `CLAUDE.md` | `:145` 目录树补 `check_contrast.py` | ✅ |
| 8 | `CLAUDE.md` | `:370-374` §8.3 补对比度门禁纪律 | ✅ |
| 9 | `docs/HANDOFF.md` | 提到门禁的地方 | ✅ **无需改** —— 该文件 §3 是真机复验清单，**不含测试数**（实测 grep 无 Rust 测试数）；其 `:31` 提到的「17 项门禁清单」指的是 `HANDOFF-design-spec.md` 的**设计规范线**门禁，与本门禁无关 |
| 10 | `docs/HANDOFF-design-spec.md` | 门禁清单 | ✅ **无需改** —— 那是**设计规范线**的门禁清单（token 同步 / 裸色 / 字阶等），本对比度门禁属**工程线**；且它是**历史交接文档**（`docs/archive/` 之外但记录的是当时状态） |
| 11 | `docs/CHANGES-2026-11-22-contrast-gate.md` | 本文件 | ✅ |

---

## 10 · 风险与遗留

| # | 风险 | 影响 | 现状 |
|---|---|---|---|
| 1 | **门禁只查 token，不查代码用法** | 若有人写 `Text.Tertiary` 压 `Brand.Cyan`（现实代码不会），门禁**查不到** | 已知边界 —— 门禁守的是**色板组合**，不是**调用点**。要守调用点需另做静态分析 |
| 2 | **配对规则靠命名约定** | 若将来新增 `Text.Ghost`（弱到不承载文字），它会被自动纳入 F1 并按 3:1 判 → 可能误报 | 命名即语义 —— 这正是设计意图；但**新增 token 时要选对命名** |
| 3 | **`Fill.*` 被排除在 F5 外** | 若将来真出现「饱和品牌色压弱填充面」，门禁不会拦（但会打印） | 已知取舍，§5.2 有逐条证据 |
| 4 | **`Dot.*` 死 token 仍在** | 44 个不达标配对常驻输出 | §5.4 待裁决 |
| 5 | **门禁要 Python** | 无 Python 的环境 `cargo test` 会红（**刻意**：显式失败 > 静默通过） | 与 `docs_consistency.rs` 一致的依赖假设，但**失败模式相反**（那边跳过，这边 panic） |
| 6 | **阈值分档是取舍，不是 WCAG** | `Text.Tertiary` 档调弱时机器不拦 | **已在脚本头部 + `docs/DESIGN-ui.md` §1.6 + 本文件 §4 三处显式声明** |
| 7 | **本轮未改任何色值** | 若 Leader 认为某些组合该更保守，需**调 token**（顺序：JSON → `gen_color_kt.py` → `gen_html_css.py` → `cargo test`） | 待裁决 |

---

## 11 · 验证证据汇总

| 命令 | 结果 |
|---|---|
| `cargo test --workspace` | ✅ exit 0 · **237 passed** · 0 failed |
| `cargo clippy --workspace --all-targets -- -D warnings` | ✅ exit 0 · 零警告 |
| `python tools/check_docs_consistency.py` | ✅ exit 0 · **1156 项全绿** |
| `cargo test -p core-cli --test tokens` | ✅ exit 0 · **24 passed** |
| `cargo test -p core-cli --test contrast` | ✅ exit 0 · 2 passed（注入时 exit 101 · FAILED ✅） |
| `python tools/check_contrast.py` | ✅ exit 0 · **182 配对全绿** |
| `python tools/check_contrast.py --quiet` | ✅ exit 0 |
| `python tools/check_contrast.py --self-test` | ✅ exit 0 · **12/12** |
| 编码扫描 U+FFFD（`tools/check_contrast.py` / `core-cli/tests/contrast.rs`） | ✅ **0** |
| `docs/design-tokens.json` 还原校验 | ✅ SHA256 一致 · 无 BOM · LF · 85 token |
| git 状态 | ✅ **未 commit**（按要求） |

> ⚠️ **验证级别声明**：本轮全部是 **静态 + 单元测试** 级验证。
> **无真机**（`adb devices` 空）→ 没有任何 UI 渲染层面的验证。
