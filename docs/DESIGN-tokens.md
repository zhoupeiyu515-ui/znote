# Z-Note · 令牌表（DESIGN-tokens）

> **交付**：2026-12-27（承诺 12-29，提前交）· v1 · 设计师
> **数据源**：`docs/design-tokens.json` v4.1.0（颜色 / 字阶 / 尺寸 / 状态 / 响应式） + `docs/design-motion.json` v1.0.0 + `nav/Motion.kt`（动效）
> **四列**：名称 / 语义 / 数值 / 用在哪些屏。「用在哪些屏」= 对 `android/app/src/main/java/app/znote` 的引用扫描（2026-12-27）
> **hex 字节序**：`#RRGGBBAA`（末尾两位是 alpha）。CSS 可直接抄；Compose 的 `Color(0xAARRGGBB)` 顺序相反，转写时必须重排，照抄会得到错色。
> **屏编号**：S1 首次设置 · S2 记一条（捕获） · S3 今日（队列 / 计划） · S4 待办详情（含日期选择器） · S5 全部 / 搜索 · S6 我的 · S7 导出 / 导入 · 「其他」= S1–S7 之外的屏 · 「组件（跨屏）」= 只经 theme 组件被使用 ·「—」= 无界面引用（只在 Color.kt 定义）；「原型（web）」= Android 不引用、web 原型的交互态（hover / active / focus / disabled）用
> **豁免清单**：只有令牌定义文件本身（本文件不产生数值，数值的唯一定义是 `design-tokens.json` / `design-motion.json`）；平台绘制物另列，见 §7

---

## 1 · 颜色（86）

深浅两套并行。D70 黑白墨稿后，界面只剩墨阶 + 危险红 + 类型数据色；旧品牌色 token 的数值已退化为墨阶。

| 名称 | 语义 | 深色 | 浅色 | 用在哪些屏 |
|---|---|---|---|---|
| `Brand.Amber` | 旧品牌琥珀；D70 后退化为中灰墨档 | `#B5B0A3FF` | `#615D54FF` | S2 |
| `Brand.Cyan` | 主强调（D70：墨） | `#F2EFE6FF` | `#1A1915FF` | S1 S2 S3 S4 S5 其他（+组件） |
| `Brand.Green` | 旧成功色（D70 后退化为中灰墨） | `#C9C4B5FF` | `#615D54FF` | 其他（+组件） |
| `Brand.Danger` | 危险红（D70 唯一保留的彩色） | `#E8806AFF` | `#AD3B28FF` | S1 S2 S6 其他（+组件） |
| `Brand.AmberFillTop` | 旧琥珀渐变上端（D70 退化） | `#3B362EFF` | `#2E2B25FF` | — |
| `Brand.AmberFillBottom` | 旧琥珀渐变下端（D70 退化） | `#2A2722FF` | `#1A1915FF` | — |
| `Brand.OnAmber` | 琥珀底上的反白字 | `#F2EFE6FF` | `#FFFFFFFF` | 组件（跨屏） |
| `Brand.AmberInk` | 琥珀墨色文字 | `#B5B0A3FF` | `#6A665CFF` | 其他（+组件） |
| `Brand.CyanInk` | 强调墨色（选中态文字） | `#F2EFE6FF` | `#1A1915FF` | S2 S4 S6 其他（+组件） |
| `Brand.OnCyan` | 强调底上的反白（选中块内图标） | `#1A1915FF` | `#FFFFFFFF` | S3（+组件） |
| `Brand.CyanWash1` | 强调洗色 1（最浅） | `#F2EFE60A` | `#1A19150A` | — |
| `Brand.CyanWash2` | 强调洗色 2 | `#F2EFE612` | `#1A191512` | — |
| `Brand.CyanWash3` | 强调洗色 3 | `#F2EFE618` | `#1A191518` | 组件（跨屏） |
| `Brand.CyanWash4` | 强调洗色 4 | `#F2EFE61F` | `#1A19151F` | — |
| `Brand.CyanWash5` | 强调洗色 5（最深） | `#F2EFE626` | `#1A191526` | — |
| `Brand.CyanSwatch` | 选中态色块填充 | `#F2EFE659` | `#1A19154C` | — |
| `Brand.CyanEdge1` | 强调描边 1 档 | `#F2EFE673` | `#1A191573` | — |
| `Brand.CyanEdge2` | 强调描边 2 档 | `#F2EFE680` | `#1A191580` | 组件（跨屏） |
| `Brand.CyanEdge3` | 强调描边 3 档 | `#F2EFE68C` | `#1A19158C` | — |
| `Brand.AmberWash` | 琥珀洗色 | `#B5B0A329` | `#6A665C21` | — |
| `Brand.AmberGlow` | 琥珀光晕 | `#B5B0A32E` | `#6A665C2E` | — |
| `Surface.Base` | 页面底色 | `#16150FFF` | `#F5F1E8FF` | 组件（跨屏） |
| `Surface.Raise` | 卡片面 | `#24221BFF` | `#FFFFFFFF` | S4 其他（+组件） |
| `Surface.RaiseStrong` | 强抬升面（弹层/输入） | `#2C2921FF` | `#FFFFFFFF` | 其他（+组件） |
| `Surface.Soft` | 软底（chip / 次级块） | `#33302AFF` | `#E8E3D6FF` | S1 S2 S4 S6 其他（+组件） |
| `Surface.Tint` | 淡着色底（选中弱底） | `#2E2B24FF` | `#EFEBDFFF` | 组件（跨屏） |
| `Surface.Line` | 分隔线 | `#F2EFE61A` | `#EDE9DEFF` | S6（+组件） |
| `Text.Primary` | 一级文字（墨） | `#F2EFE6FF` | `#1A1915FF` | S1 S2 S3 S4 S5 S6 S7 其他（+组件） |
| `Text.Secondary` | 二级文字（中灰） | `#B5B0A3FF` | `#6A665CFF` | S1 S2 S3 S4 S5 S6 S7 其他（+组件） |
| `Text.Tertiary` | 三级文字（辅灰） | `#8B877CFF` | `#7E7A6EFF` | S1 S2 S3 S4 S5 S6 S7 其他（+组件） |
| `Text.Strong` | 强调文字（纯黑白） | `#FFFFFFFF` | `#1A1915FF` | — |
| `Text.Flow` | 流内文字（长文本节录） | `#F2EFE6FA` | `#1A1915E0` | — |
| `Glass.Line` | 容器描边 | `#F2EFE624` | `#1A191521` | 组件（跨屏） |
| `Glass.Top` | 容器顶部高光 | `#FFFFFF66` | `#FFFFFFEB` | — |
| `Glass.Bottom` | 容器底部色 | `#FFFFFF0D` | `#1A19150F` | — |
| `Glass.Hair` | 细描边（hairline） | `#F2EFE617` | `#1A19151A` | S5 其他（+组件） |
| `Glass.HairStrong` | 强细描边 | `#F2EFE629` | `#1A191533` | — |
| `Fill.Weak1` | 弱填充 1（最浅） | `#F2EFE60A` | `#FFFFFFF0` | — |
| `Fill.Weak2` | 弱填充 2 | `#F2EFE60D` | `#FFFFFFF5` | — |
| `Fill.Weak3` | 弱填充 3 | `#F2EFE612` | `#FFFFFFFF` | 组件（跨屏） |
| `Fill.Weak4` | 弱填充 4 | `#F2EFE614` | `#1A19150C` | 组件（跨屏） |
| `Fill.Weak5` | 弱填充 5（最深） | `#F2EFE61F` | `#1A191514` | — |
| `Edge.Pill` | 胶囊描边（chip / pill） | `#F2EFE61F` | `#1A19151F` | S3 S4（+组件） |
| `Edge.Fab` | 中央记键外描边 | `#F2EFE63D` | `#1A19152E` | — |
| `Edge.Swatch` | 色块描边 | `#F2EFE624` | `#1A191524` | — |
| `Edge.Dashed` | 虚线框（空态 / 拖放区） | `#F2EFE64C` | `#1A191545` | — |
| `Edge.Rail` | 导轨描边 | `#F2EFE657` | `#1A191540` | — |
| `Edge.FabInner` | 中央记键内缘 | `#FFFFFF52` | `#FFFFFFFF` | — |
| `Edge.Cool` | 冷侧描边 | `#F2EFE61F` | `#1A19151F` | — |
| `Edge.Warm` | 暖侧描边 | `#F2EFE61F` | `#1A19151F` | — |
| `Rail.SpecialTop` | 导轨特例顶色 | `#FFFFFF47` | `#FFFFFFFF` | — |
| `Dock.Pill` | 底栏药丸底（legacy Dock） | `#25231DFF` | `#FFFFFFFF` | 组件（跨屏） |
| `Dock.PillLine` | 底栏药丸描边 | `#F2EFE61A` | `#1A191512` | 组件（跨屏） |
| `Dock.PillSocket` | 底栏凹口底 | `#1B1A14FF` | `#F0EDE3FF` | — |
| `Dock.FabTop` | 中央记键渐层上端 | `#2D2A23FF` | `#FFFFFFFF` | 组件（跨屏） |
| `Dock.FabBottom` | 中央记键渐层下端 | `#26241EFF` | `#F1EEE6FF` | 组件（跨屏） |
| `Dock.FabLine` | 中央记键描边 | `#F2EFE61F` | `#1A191512` | 组件（跨屏） |
| `Dock.FabInk` | 中央记键图标墨色 | `#F2EFE6FF` | `#1A1915FF` | 组件（跨屏） |
| `Overlay.Scrim` | 遮罩底（弹层后） | `#000000A8` | `#1A191566` | 组件（跨屏） |
| `Overlay.Sheet` | 半屏面板底 | `#24221CFF` | `#FFFFFFFF` | 组件（跨屏） |
| `Overlay.Message` | 消息条底（Snackbar） | `#2B2922FF` | `#FFFFFFFF` | 组件（跨屏） |
| `Overlay.Fade` | 列表边缘淡出渐层 | `#16150FCC` | `#F5F1E8DB` | — |
| `Overlay.FadeEdge` | 淡出渐层透明端 | `#16150F00` | `#F5F1E800` | — |
| `Overlay.Dock` | 底栏背后渐隐 | `#16150FC7` | `#F5F1E8D6` | — |
| `Input.Background` | 输入框底 | `#F2EFE614` | `#1A19150A` | — |
| `Shadow.Level1` | 阴影 1 级 | `#00000073` | `#26221C24` | 组件（跨屏） |
| `Shadow.Level2` | 阴影 2 级 | `#00000080` | `#26221C29` | 组件（跨屏） |
| `Shadow.Level3` | 阴影 3 级 | `#0000008C` | `#26221C2E` | — |
| `Shadow.Level4` | 阴影 4 级（最深） | `#0000009E` | `#26221C33` | — |
| `Brand.CyanA07` | 强调 alpha 7% | `#F2EFE612` | `#1A191512` | — |
| `Brand.CyanA12` | 强调 alpha 12% | `#F2EFE61F` | `#1A19151F` | — |
| `Brand.CyanA20` | 强调 alpha 20% | `#F2EFE633` | `#1A191533` | — |
| `Brand.CyanA28` | 强调 alpha 28% | `#F2EFE647` | `#1A191547` | — |
| `Brand.CyanA35` | 强调 alpha 35% | `#F2EFE659` | `#1A191559` | — |
| `Brand.CyanA50` | 强调 alpha 50% | `#F2EFE680` | `#1A191580` | — |
| `Brand.AmberA08` | 琥珀 alpha 8% | `#B5B0A314` | `#6A665C14` | — |
| `Brand.AmberA22` | 琥珀 alpha 22% | `#B5B0A338` | `#6A665C38` | — |
| `Brand.AmberA26` | 琥珀 alpha 26% | `#B5B0A342` | `#6A665C42` | — |
| `Brand.AmberA38` | 琥珀 alpha 38% | `#B5B0A361` | `#6A665C61` | — |
| `Brand.GreenA10` | 成功 alpha 10% | `#C9C4B51A` | `#6A665C1A` | — |
| `Brand.GreenA26` | 成功 alpha 26% | `#C9C4B542` | `#6A665C42` | — |
| `Brand.GreenA38` | 成功 alpha 38% | `#C9C4B561` | `#6A665C61` | — |
| `Brand.DangerA06` | 危险红 alpha 6% | `#E0705A0F` | `#C24A360F` | — |
| `Brand.DangerA10` | 危险红 alpha 10% | `#E0705A1A` | `#C24A361A` | — |
| `Brand.DangerA30` | 危险红 alpha 30% | `#E0705A4C` | `#C24A364C` | 其他 |
| `Brand.DangerA48` | 危险红 alpha 48% | `#E0705A7A` | `#C24A367A` | — |

> 无界面引用的 color token：**50 / 86**（D70 之后旧材质留下的，只在 `Color.kt` 定义）。不阻塞本期，已记进「下一轮候选池」。
> 处置：仍留在表内 —— 原型里用到**不算**表外值，但新屏不新用；收口排下一轮。

## 2 · 字阶（8 级）

| 名称 | 语义 | 字号 sp | 行高 sp | 字重 | 字距 em | 大写 | 用在哪些屏 |
|---|---|---|---|---|---|---|---|
| `Display` | 刊头大标题 | 30 | 38 | 800 | 0.0 | 否 | S1 S4（+组件） |
| `Title` | 屏标题 | 22 | 30 | 800 | 0.0 | 否 | 其他（+组件） |
| `Numeral` | 数字强调（计数） | 23 | 26 | 800 | 0.0 | 否 | S1 S5 其他（+组件） |
| `Subtitle` | 小标题 / 卡片标题 | 15 | 22 | 600 | 0.0 | 否 | S1 S3 S6（+组件） |
| `Body` | 正文 | 14 | 21 | 400 | 0.0 | 否 | S1 S2 S3 S4 S6 S7 其他（+组件） |
| `BodySmall` | 正文小（次要说明） | 13 | 19 | 400 | 0.0 | 否 | S1 S2 S3 S4 S5 S6 S7 其他（+组件） |
| `Label` | 全大写小标签（栏名） | 12 | 16 | 600 | 0.18 | 是 | S1 S4 S5 其他（+组件） |
| `Caption` | 注脚 / 最小字 | 11 | 16 | 400 | 0.0 | 否 | S2 S3 S4 S6 其他（+组件） |

## 3 · 间距与尺寸（52，单位 dp）

| 名称 | 数值 dp | 语义 | 用在哪些屏 |
|---|---|---|---|
| `Space.xs` | 4 | 同一元素内部的极小间隙 | S1 S2 S3 S4 S5 S6 S7 其他（+组件） |
| `Space.sm` | 8 | 图标与文字之间、芯片之间 | S1 S2 S3 S4 S5 S6 S7 其他（+组件） |
| `Space.md` | 12 | 元素内边距（紧凑） | S1 S2 S3 S4 S5 S6 S7 其他（+组件） |
| `Space.lg` | 16 | 页面左右边距、卡片内边距（标准） | S1 S3 S4 S5 S6 S7 其他（+组件） |
| `Space.xl` | 24 | 区块之间的间隔 | S1 S3 S4 S5 S6 其他（+组件） |
| `Space.xxl` | 32 | 空状态的大留白 | S2 S6 其他 |
| `Space.page` | 18 | 页边距（黑白墨稿 spec：18） | S1 S2 S3 S4 S5 S6 S7 其他 |
| `IconSize.small` | 20 | 小图标 | S3 S4（+组件） |
| `IconSize.medium` | 24 | 标准图标 | S4（+组件） |
| `IconSize.large` | 48 | 大图标（空态） | 组件（跨屏） |
| `Radius.control` | 16 | 控件圆角 | S1 S3 S4 S5 其他（+组件） |
| `Radius.card` | 16 | 卡片圆角 | S5 S6 其他（+组件） |
| `Radius.sheet` | 30 | 半屏面板圆角 | 组件（跨屏） |
| `Radius.pill` | 34 | 药丸圆角 | — |
| `SwitchMetrics.trackWidth` | 38 | 开关轨道宽 | 组件（跨屏） |
| `SwitchMetrics.trackHeight` | 22 | 开关轨道高 | 组件（跨屏） |
| `SwitchMetrics.thumbSize` | 18 | 开关拇指直径 | 组件（跨屏） |
| `SwitchMetrics.thumbInset` | 2 | 开关拇指内缩 | 组件（跨屏） |
| `PropRow.labelWidth` | 76 | 属性行标签列宽 | 组件（跨屏） |
| `BottomBar.verticalPadding` | 10 | 底部条纵向内边距 | 组件（跨屏） |
| `BottomBar.gap` | 10 | 底部条项间距 | — |
| `Sheet.grabWidth` | 36 | 半屏把手宽 | 组件（跨屏） |
| `Sheet.bottomPadding` | 22 | 半屏底部内边距 | 其他（+组件） |
| `Dialog.width` | 280 | 对话框宽 | 组件（跨屏） |
| `Dock.height` | 68 | legacy 底栏高 | — |
| `Dock.fabDiameter` | 70 | legacy 中央记键直径 | — |
| `Dock.fabLift` | 26 | legacy 中央记键上探 | — |
| `Dock.notchHalfWidth` | 32 | legacy 凹口半宽 | — |
| `Dock.notchDepth` | 32 | legacy 凹口深度 | — |
| `Dock.sideMargin` | 16 | legacy 底栏侧边距 | — |
| `Dock.bottomMargin` | 8 | legacy 底栏离底 | — |
| `Dock.tabPadding` | 18 | legacy tab 内边距 | — |
| `Dock.tabIconSize` | 28 | legacy tab 图标 | — |
| `Dock.tabLabelSize` | 11 | legacy tab 字号 | — |
| `Dock.tabDotSize` | 3 | legacy tab 圆点 | — |
| `Dock.fabIconSize` | 26 | legacy 记键图标 | — |
| `Dock.pillRadius` | 24 | legacy 药丸圆角 | — |
| `DockBar.height` | 56 | 底栏胶囊高（D70） | 组件（跨屏） |
| `DockBar.radius` | 28 | 底栏胶囊圆角 | — |
| `DockBar.top` | 14 | 底栏顶部 | 组件（跨屏） |
| `DockBar.fabDiameter` | 42 | 中央记键直径（D70） | 组件（跨屏） |
| `DockBar.fabTop` | 12 | 中央记键上探 | 组件（跨屏） |
| `DockBar.pressRadius` | 17 | 底栏按压半径 | — |
| `DockBar.containerHeight` | 72 | 底栏容器总高 | S3 S5 S6 其他（+组件） |
| `DockBar.sideMargin` | 14 | 底栏侧边距 | 组件（跨屏） |
| `DockBar.bottomMargin` | 16 | 底栏离底 | S3 S5 S6 其他 |
| `DockBar.tabIconSize` | 24 | tab 图标 | 组件（跨屏） |
| `DockBar.tabIconSelectedSize` | 22 | tab 图标（选中） | 组件（跨屏） |
| `DockBar.tabBadgeSize` | 30 | tab 徽标 | 组件（跨屏） |
| `DockBar.tabBadgeRadius` | 10 | tab 徽标圆角 | 组件（跨屏） |
| `DockBar.tabLabelSize` | 10.6 | tab 字号 | 组件（跨屏） |
| `DockBar.fabIconSize` | 20 | 记键图标 | 组件（跨屏） |

> 无界面引用的尺寸 token：**17 / 52** —— 其中 `Dock.*`（13 个）是 legacy 底栏几何（D70 已换 `DockBar.*`，保留给旧原型），其余 4 个（`Radius.pill`、`BottomBar.gap`、`DockBar.radius`、`DockBar.pressRadius`）待收口。同样不阻塞本期。处置同上：留表内、不算表外值、新屏不新用。

## 4 · 交互状态（stateTokens）

| 名称 | 语义 | 深色 | 浅色 | 用在哪些屏 |
|---|---|---|---|---|
| `hoverFill` | 悬停——轻微提亮，不改布局 | `#FFFFFF12` | `#1212180D` | 原型（web） |
| `activeFill` | 按下——再提亮一档 | `#FFFFFF1C` | `#12121816` | 原型（web） |
| `focusRing` | 焦点描边（:focus-visible，2px） | `#7FD7E8FF` | `#0E6B7EFF` | 原型（web） |
| `disabledTextAlpha` | 禁用文字透明度 | `0.38` | `0.38` | 原型（web） |
| `disabledFill` | 禁用填充 | `#FFFFFF08` | `#1212180A` | 原型（web） |

## 5 · 动效（design-motion.json v1.0.0 · 时长跨端不共享，独立于 design-tokens.json）

| 名称 | 语义 | 数值 ms | 用在哪些屏 |
|---|---|---|---|
| `durationMs.extraShort` | 极短——状态点变色、图标切换 | 100 | 全屏 |
| `durationMs.short` | 短——chip 选中、checkbox、Snackbar 进出、捕获页关闭 | 150 | 全屏 |
| `durationMs.medium` | 中——展开/折叠、筛选切换、底部弹层、FAB 展开 | 250 | 全屏 |
| `durationMs.standard` | 标准——屏幕转场、对话框、共享元素 | 300 | 全屏 |
| `durationMs.long` | 长——容器转场、跨层级共享元素 | 400 | 全屏 |
| `VIEW_SWITCH`（Motion.kt，SPEC-ui §3.3 单列） | 视图切换（chip） | 200 | S5 |
| `REDUCED_MAX_MS`（MotionLevel.REDUCED 上限） | 减弱动效上限 | 50 | 全屏（随系统设置） |
| `OFF`（MotionLevel.OFF） | 关动效——立即切换 | 0 | 全屏（随系统设置） |

三档 MotionLevel：**FULL**（默认，用上表原值）· **REDUCED**（≤50ms 淡入淡出，位移取消）· **OFF**（0ms，立即切换）。

| 缓动 | cubic-bezier | 语义 |
|---|---|---|
| `easing.standard` | (0.2, 0, 0, 1) | 位置/尺寸变化 |
| `easing.decelerate` | (0, 0, 0, 1) | 进入 |
| `easing.accelerate` | (0.3, 0, 1, 1) | 退出 |
| `easing.linear` | (0, 0, 1, 1) | 线性 |

关键帧：`fadeIn`（opacity 0→1，short，standard）· `fadeUp`（opacity 0→1 + translateY 8→0，short，decelerate）· `fadeDown`（translateY -8→0，short，decelerate）。

## 6 · 响应式 / 安全区

| 名称 | 数值 | 语义 |
|---|---|---|
| `baseWidthDp` | 412 | 基准屏宽 |
| `scaleMin` / `scaleMax` | 0.86 / 1.12 | 缩放系数上下限 |
| `scale` | `clamp(screenWidthDp / 412, 0.86, 1.12)` | 随屏宽缩放（只缩 Dock 几何，不缩 tab 图标/文字） |
| `breakpoints.compact` | 360 dp | 断点（只改缩放系数） |
| `breakpoints.standard` | 393 dp | 断点（只改缩放系数） |
| `breakpoints.reference` | 412 dp | 断点（只改缩放系数） |
| `breakpoints.large` | 430 dp | 断点（只改缩放系数） |
| `fontScale.levels` | [1.0, 1.15, 1.3]（默认 1.0） | 系统字体倍率（只放大字号，不放大间距） |
| `safeArea.none` | top 24 / bottom 16 dp | 无刘海 · 三键 |
| `safeArea.notch` | top 44 / bottom 24 dp | 挖孔屏 · 手势条 |
| `safeArea.island` | top 54 / bottom 34 dp | 大刘海 · 手势条 |

## 7 · 范围外（豁免清单）

| 项 | 理由 | 记法 |
|---|---|---|
| `docs/design-tokens.json` · `docs/design-motion.json`（及由它们生成的 `Color.kt` / `Type.kt` / `Spacing.kt`） | 令牌定义文件本身 | 不计入表外值 |
| 系统 TimePicker（`选择时间…`） | 平台绘制，不受令牌控制 | 写入「平台绘制物」备注 |
| 系统 SAF 文件选择器 / 系统分享面板 | 平台绘制 | 同上 |
| 系统通知（提醒） | 平台绘制 | 同上 |
| 类型数据色 `TypeDataColors`（6 彩点） | D70 保留、不随主题变 | 固定表，不参与灰阶扫描 |

## 8 · 表外值扫描（01-02 原型 v0 发布时执行）

- 扫原型里全部颜色、字号、间距、圆角、时长字面量 → 逐条对回本表；对不上即表外值。
- 本表数值列与 `design-tokens.json` / `design-motion.json` 同源；两者由 `core-cli/tests/tokens.rs` 断言一致。
- 令牌版本号随原型锁定：v0 记录令牌表 hash，之后只对差异处补跑。

---

变更记录：2026-12-27 v1 首版（从 design-tokens.json v4.1.0 / design-motion.json v1.0.0 生成，补「语义」「用在哪些屏」两列）。
