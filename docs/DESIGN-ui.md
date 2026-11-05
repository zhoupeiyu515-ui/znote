# Z-Note · 设计系统（DESIGN-ui）

> **状态**：v2.0，2026-11-05
> **性质**：**视觉与交互层**规范 —— 定义"用什么组件、哪些地方自己定"
> **边界**：不涉及架构与数据模型（见 [`SPEC-core-model.md`](SPEC-core-model.md) / [`SPEC-core-crypto.md`](SPEC-core-crypto.md)），
> 也不涉及产品定位与取舍（见 [`PRODUCT-plan.md`](PRODUCT-plan.md)）
> **决策依据**：[`DESIGN-decisions.md`](DESIGN-decisions.md) **D30**（取代 D29）
> **落地位置**：`android/app/src/main/java/app/znote/theme/` —— 保留的 token 与自定义组件集中在此
> **跨端数据源**：[`design-tokens.json`](design-tokens.json)

---

## 0. 设计体系（**D30**）

> **全面采用 Material Design 3 视觉规范 + Material You 动态取色。**

| 项 | 采用 |
|---|---|
| 配色 | **Material You 动态取色**（跟随系统壁纸，`dynamicLightColorScheme` / `dynamicDarkColorScheme`） |
| 排版 | M3 默认 `Typography()`（Roboto） |
| 形状 | M3 默认 `Shapes()` 层级（4 / 8 / 12 / 16 / 28） |
| 抬升 | M3 **tonal elevation**（色调层，非阴影） |
| 组件 | M3 官方组件集 + `material-icons-extended` 图标 |
| 交互 | Material Design 3（系统返回、手势、导航） |

### 0.1 决定性论据：「个人自用工具不需要品牌识别」

D29 曾主张"工具类 App 应固定品牌色"，**漏掉了一个前提**：

> Z-Note 是**个人自用工具，不上架应用商店**（`CLAUDE.md` §1.1）。
> 品牌识别的价值来自**陌生人之间的区分** —— 而 Z-Note 只服务于 Zpy 一个人。
> **为不存在的用户维护一套品牌语言，是纯成本、零收益。**

这直接把"自建纸质感视觉语言"的天平推倒了。完整论证与风险记录见 `DESIGN-decisions.md` D30。

### 0.2 放弃的自建视觉语言（D29 的纸质感全套）

| 放弃项 | 原值 |
|---|---|
| 暖米白纸面 / 纯白卡片 | ~~`PaperBackground #F7F4EE`~~ |
| 零阴影 + 1dp 边框分层 | → M3 **tonal elevation** |
| 衬线标题 | → **Roboto** |
| 3 个固定强调色 | → M3 **动态 tonal palette** |
| 小圆角 10dp | → M3 **形状层级** |
| 自绘 8 个线性图标 | → **Material Icons** |
| 手工 `PaperCard` / `StatusDot` / Canvas 插画 | → M3 标准组件 |

### 0.3 明确不做

- ❌ **自建色彩体系** —— 动态取色已覆盖
- ❌ **Material You 的 fallback 配色** —— `minSdk = 31`（Android 12）保证**全部设备都支持**动态取色
- ❌ **混搭**（M3 配色 + 纸质感组件）—— 两套渲染逻辑互相拆台，要么整体 M3，要么整体自建

---

## 1. 组件映射：Z-Note 场景 → M3 组件

> 原则：**先用官方组件**。下表只有"官方没有完全对应的"才自己写。

| Z-Note 场景 | 采用 |
|---|---|
| 顶栏 | `TopAppBar` |
| 搜索框 | `OutlinedTextField` + `leadingIcon = Icons.Default.Search` |
| 视图切换（收集箱 / 最近 / 按类型） | `FilterChip`（单选态） |
| 条目列表 | `Card(onClick = ...)` + 内部 `Column` 布局 |
| 空状态 | `Icon`（48dp, `outline` 色）+ `Text`（M3 无对应组件） |
| 分隔线 | `HorizontalDivider` |
| 详情页状态切换 | `FilterChip`（单选态） |
| 捕获输入 | `OutlinedTextField`（`weight(1f)` 占满）+ `Button` |
| 图标 | `material-icons-extended`：`Icons.Outlined.Inbox` / `Icons.Outlined.History` / `Icons.Outlined.Category` / `Icons.Default.Search` / `Icons.AutoMirrored.Filled.ArrowBack` |

> ⚠️ **图标库版本**：Material 图标在 **1.8 之后与 Compose 主版本解耦、不再跟进**，最新为 **1.7.8**。
> 必须**显式指定版本**，不能依赖 Compose BOM 管理（compose 1.12.1 对应的图标版本不存在）。

---

## 2. 保留的三样自定义（M3 没有覆盖的）

### 2.1 间距 token —— `Space`

M3 有形状层级与配色，**没有间距 token**，而布局规范是需要的。4 的倍数，与 M3 隐含栅格一致。

| Token | 值 | 用途 |
|---|---|---|
| `Space.xs` | 4dp | 极小间隙 |
| `Space.sm` | 8dp | 图标与文字、芯片之间 |
| `Space.md` | 12dp | 紧凑内边距 |
| `Space.lg` | 16dp | **页面左右边距、卡片内边距** |
| `Space.xl` | 24dp | 区块之间 |
| `Space.xxl` | 32dp | 空状态大留白 |

> 这是 D30 之后**唯一保留的布局 token 组**。与动态取色无关，跨端同样适用。

### 2.2 状态语义色 —— `StatusColor`

**Material You 的动态调色板让 `primary` / `secondary` / `tertiary` 全部随壁纸漂移。
但状态是语义，不是品牌。**

| 状态 | 取色 | 理由 |
|---|---|---|
| `inbox` 收集箱 | `onSurfaceVariant` | 未处理 → 弱。动态但只是弱化，不承载识别 |
| `open` 进行中 | `primary` | **动态是对的** —— "当前活跃"就该跟系统强调色一致 |
| `done` 完成 | **固定绿**（`#2E6B4F` / `#9CD5AE`） | **不能因为壁纸是红的，"完成"就变红** |

> "完成"是这套动态配色里**唯一必须钉死的值**。深色版必须比浅色版亮 —— 由
> `core-cli/tests/tokens.rs` 断言。

### 2.3 两个自定义组件

| 组件 | 用途 | 为什么不用官方组件 |
|---|---|---|
| `StatusDot` | **小圆点 + 文字**的状态标记 | M3 的 `Badge` 是"计数"语义，`AssistChip` 是"可点击筛选"语义；这里要表达的是"这条内容处于什么状态" |
| `SectionLabel` | 区块标题 + 可选右侧计数 | M3 无对应组件 |

> `StatusDot` 同时用颜色与文字表达状态 → **不依赖单一颜色识别**（无障碍）。

---

## 3. 动态取色的边界

| 项 | 结论 |
|---|---|
| **可用性** | `minSdk = 31`（Android 12）→ **全部设备支持**，不需要 fallback 分支 |
| **深浅色** | 跟随系统；动态色下进一步跟随壁纸色调 |
| **不可控的部分** | 部分壁纸提取不出主色时，系统会 fallback 到默认紫色 —— **这是系统行为**，不是我们能控的 |
| **不受动态影响的部分** | 状态语义色（§2.2）、间距 token（§2.1）、全部产品层交互规格 |

---

## 4. 跨端 token 与一致性

```
docs/design-tokens.json                          ← 跨端唯一数据源
        │  （core-cli/tests/tokens.rs 断言一致性）
        ▼
android/app/src/main/java/app/znote/theme/
├── Color.kt       状态语义色（DoneLight / DoneDark）
├── Spacing.kt     间距 token（Space 6 档）
├── Theme.kt       ZNoteTheme（动态取色 + M3 默认 Typography / Shapes）
└── Components.kt  StatusDot / SectionLabel
```

**各端如何消费**：

| 端 | 机制 |
|---|---|
| **Android（现在）** | 直接引用 Kotlin token（编译期常量、IDE 补全）；与 JSON 同值由测试保证 |
| **桌面 / Web（阶段 E）** | 从 `design-tokens.json` 导出 CSS 变量 |
| **iOS（将来）** | **视觉另按 HIG 定**（不用 M3），交互层另做 —— 与本文件无共享 token |

> ⚠️ **iOS 与 Android 的视觉会分叉**：这是 D30 的必然结果（iOS 用 HIG，Android 用 M3），
> 不是待修复的问题。

**纪律**：

1. **优先用 M3 官方组件**；只有"官方没有完全对应的"才自己写，且写进 §2.3
2. 颜色只能来自 `MaterialTheme.colorScheme.*` 或 `theme/Color.kt` 的状态色
3. 尺寸只能引用 `Space.*`
4. 新增 token → **先改 `design-tokens.json` + 本文件，再改代码**

---

## 5. 无障碍

| 项 | 要求 |
|---|---|
| 最小字号 | M3 默认 `labelSmall` 11sp —— 不再自建排版层级，随 M3 演进 |
| 点击区域 | M3 组件默认 ≥ 48dp |
| 状态识别 | **颜色 + 文字双通道**（`StatusDot`）→ 不依赖单一颜色 |
| 对比度 | 由 M3 动态色板保证（系统按壁纸生成时已做对比度校正） |

---

## 6. 代码映射

```
android/app/src/main/java/app/znote/theme/
├── Color.kt       状态语义色
├── Spacing.kt     间距 token
├── Theme.kt       ZNoteTheme（Material You）
└── Components.kt  StatusDot / SectionLabel
```

界面代码（`ui/`、`capture/`）**不出现字面色值与尺寸数字**，只引用 `Space.*` 与
`MaterialTheme.colorScheme.*`。修改 UI 前先读本文件。

---

## 7. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| v1 | 2026-11-05 | 初版。确立**浅色纸质感**基调；定义颜色 / 排版 / 间距 / 圆角四类 token；6 个基础组件；8 个自绘图标；深色"夜间纸张"策略；无障碍基线 |
| **v2.0** | 2026-11-05 | **D30 反转**：全面改为 **Material Design 3 + Material You 动态取色**。放弃纸质感全套（暖米白纸面 / 零阴影 / 衬线标题 / 3 固定强调色 / 小圆角 / 自绘图标 / 手工组件）。**保留三样**：间距 token `Space`、状态语义色（"完成"必须固定）、`StatusDot` / `SectionLabel` 两个自定义组件。新增组件映射表与动态取色边界说明。`design-tokens.json` 简化为「状态色 + 尺寸」，一致性测试机制不变 |
