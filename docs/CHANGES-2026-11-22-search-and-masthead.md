# 变更说明 · V2.48 —— 独立搜索屏下线 + 搜索寄生 S04 + 今日刊头口径自洽

> **日期**：2026-11-22 · **基线**：`ea8103f` + 工作区未提交的 V2.44–V2.47 成果
> **范围**：Android 层（Kotlin）+ 文档层 · **Rust 侧零改动**（`core-model` / `core-bridge` 未动）
> **详细版本条目**：`docs/CHANGELOG.md` V2.48 · **任务条目**：`docs/TASKS.md` T-P1-32 / T-P1-33

---

## 0. 一句话

> **S02 不再有独立屏**（`SearchScreen.kt` 已删）→ 搜索寄生进 S04「全部」（搜索槽 + 二次筛选 chip + 结果列表）；
> 旧深链 `search?q=xxx` **仍在 NavHost 注册**，渲染同一个 `AllScreen` 的搜索模式 → **不落空、不死路**；
> 刊头「到期」改为**文案 == 统计 == 跳转目标**三者同源（都指向 S04 的「今天」视图）。

---

## 1. 改了什么

### 1.1 Android 代码

| 文件 | 改动 | 理由 | 位置 |
|---|---|---|---|
| `ui/SearchScreen.kt` | **删除**（138 行） | S02 不再有独立屏（D61） | — |
| `nav/ZNoteNavHost.kt` | S02 的 composable 由 `SearchScreen(...)` 改为 `AllScreen(..., initialQuery = q)`；删 `import SearchScreen` | 旧深链落到 S04 搜索模式 | `ZNoteNavHost.kt:220-255`、`:21` |
| `nav/Routes.kt` | `SEARCH` 常量**保留**、补注释说明「下线的是独立屏，不是这条 URL」 | `SPEC-screens.md:597` 明文要求 URL 兼容 | `Routes.kt:24-34` |
| `ui/AllScreen.kt` | 新增参数 `initialQuery`；新增搜索态（搜索槽 / 二次筛选 chip 行 / 结果列表 / 两种空态）；**刊头副标题在搜索态下跟着搜索走**（避免同屏两个数字）；`runView` 改走 `Views.summaries` | 搜索寄生 S04（`SPEC-screens.md:201`） | `AllScreen.kt:89-151`、`:171-192`、`:196-266`、`:306-354`、`:506-517` |
| `ui/SearchMode.kt` | **新增**（纯函数）：二次筛选 `Filter`（类型/状态/时间三维度）+ `apply` + `emptyStateOf` | UI 渲染在 JVM 上无法断言 → 规则抽成纯函数可单测 | 全文件 |
| `ui/Views.kt` | **新增**：预置视图的**唯一求值入口**（`subjectIds` / `summaries` / `count`） | 刊头计数与 S04 视图求值必须**同源**，否则数字对不上 | 全文件 |
| `model/DueBuckets.kt` | **新增**：刊头文案 + 跳转视图 ID + 「今天」基准 | 文案/统计/跳转三者的**共同定义处** | 全文件 |
| `ui/HomeScreen.kt` | 刊头计数改用 `Views.count(store, "today", ...)`；文案改 `DueBuckets.dueCountLabel`；跳转目标改 `today` 视图；删 `OVERDUE_VIEW_ID` 常量 | 三者自洽 | `HomeScreen.kt:96-105`、`:165-166`、`:183-185`、`:207-208`、`:314-323`、`:115` |
| `data/NoteStore.kt` | `filterCandidates()` → `filterSubjects(propertyKey)`（属性批量取，消除 N+1）；新增 `summariesOf(ids)` / `propertiesOfAll(ids)` | 刊头计数与视图求值要复用同一条批量路径 | `NoteStore.kt:1168-1278` |
| `nav/Motion.kt` | `searchIn`/`searchOut` 的用途改为「进入搜索模式」这条路由 | 保持有调用方（不制造新的死代码），且符合 `SPEC-ui §3.3`（淡入淡出不位移） | `Motion.kt:92-102` |

### 1.2 文档

| 文件 | 行 | 改动 |
|---|---|---|
| `docs/CHANGELOG.md` | 新增 V2.48 条目；计数快照 Kotlin **149 → 165**、日期改 2026-11-22 | 本轮产出 + 数字唯一落点 |
| `README.md` | `:45` Kotlin 测试数 **149 → 165** | 门禁「其他文档只引用不重写」 |
| `docs/SPEC-screens.md` | `:64` S02 总表行；`:201`/`:205` S02 正文；`:597` 路由表行 | 反映新现状（原写「代码现状仍注册着 → App 侧待办」） |
| `docs/REQUIREMENTS-round3.md` | `:157` §5 S5 | 状态改为 ✅ 已解决 |
| `docs/TASKS.md` | `:115` 路径④；`:174-175` 新增 T-P1-32 / T-P1-33 | 搜索相关 + 刊头口径相关任务状态 |
| `docs/DESIGN-ui.md` | `:153` `SearchSlot` | 落地状态改为「已接入 S04」 |

---

## 2. 刊头口径的最终方案

### 2.1 文案原文

```
N 项到期未完成
```

（`model/DueBuckets.kt:dueCountLabel`）

### 2.2 统计口径的精确定义

**集合 = S04「今天」预置视图所覆盖的集合**，由 **Rust 权威清单**的表达式定义：

```
has due AND due <= today AND status != "done"
```

（`core-model/src/filter.rs:906-910` 的 `PRESET_VIEWS` → `today` 项）

逐条展开：

| 条件 | 含义 |
|---|---|
| `has due` | 该块**有** `due` 属性（且非墓碑） |
| `due <= today` | `due` 的**日期部分** ≤ 今天的日期部分 → **含已逾期**（`due < today` 也满足）+ **含今天**，**不含未来** |
| `status != "done"` | 状态不是终态 |

### 2.3 due 日期比较的存储形态证据

⚠️ **`due` 存的不是纯日期，而是完整 ISO8601 UTC 时间戳。**

| 证据 | 位置 |
|---|---|
| 写入路径：`Dates.toIsoUtc(date)` → `date.atStartOfDay(zone).toInstant().toString()` → 形如 `2026-11-19T16:00:00Z` | `model/Dates.kt:30-31` |
| 详情页保存日期：`Value.Date(Dates.toIsoUtc(date))` | `ui/BlockDetailScreen.kt:947` |
| 序列化：`{"t":"Date","v":"2026-11-19T16:00:00Z"}` | `model/Values.kt:28`、`:67-76` |
| Rust 侧比较：**只比前 10 个字符**（`date_part`） | `core-model/src/filter.rs:230`、`:241-248` |

→ 因此**纯字符串比较全串是错的**（`"2026-11-13" < "2026-11-13T00:00:00Z"` 会让「今天 <= 今天」变成假），
Rust 侧已用 `date_part` 处理。**本轮的计数没有自己写字符串比较** —— 它**复用 Rust 的同一条表达式**，
所以自动继承同一套日期语义。

**「今天」基准** = `LocalDate.now()`（本地日历日），与 Android 侧其它地方同源：
`model/DueBuckets.kt:52-53` · `AllScreen.kt:508`（Rust 侧 `today` 由调用方注入，两侧同一天）。

### 2.4 跳转目标

```
S04「全部」屏 → today 视图
```

（`ui/HomeScreen.kt:320` → `onOpenView(DueBuckets.TODAY_VIEW_ID)`，`TODAY_VIEW_ID = "today"`；
`nav/ZNoteNavHost.kt` 的 `Routes.view(viewId)` 渲染 `AllScreen(viewId = "today")`）

### 2.5 三者自洽的证明

**关键做法：口径不在 Kotlin 里重写一遍。**

```
文案  DueBuckets.dueCountLabel(n)
统计  Views.count(store, "today", today)
        └→ PresetViews.exprOf("today")        ← Rust 权威表达式
        └→ ExportBridge.matches(...)          ← Rust 求值引擎
跳转  AllScreen(viewId = "today")
        └→ Views.summaries(store, "today", …)  ← 同一个入口、同一批表达式
```

- **统计与跳转**：都调用 `ui/Views.kt` 的**同一入口**、用**同一条表达式**、用**同一个 `today` 基准**、
  用**同一批类型定义** → **集合按构造相等**（不是靠人工对齐，测试里直接断言这一点）。
- **文案与统计**：文案由 `dueCountLabel(count)` 生成，`count` 就是统计值 → **不可能不一致**。
- **文案与跳转**：文案说的是「到期未完成」，跳转到的 `today` 视图就是「有 due + 未完成 + 已到期」→
  集合名称与集合内容一致。

**单测断言**（`android/app/src/test/java/app/znote/model/DueBucketsTest.kt:76-107`）：
**真调 Rust 的 `today` 表达式**，逐条断言五种情形 ——

| 情形 | `due` | `status` | 期望 | 实测 |
|---|---|---|---|---|
| 今天到期 | `2026-11-22` | `open` | ✅ 计入 | ✅ |
| 已逾期 | `2026-11-01` | `open` | ✅ 计入 | ✅ |
| 未来到期 | `2026-12-01` | `open` | ❌ 不计入 | ✅ |
| 已完成（今天到期） | `2026-11-22` | `done` | ❌ 不计入 | ✅ |
| 已完成（已逾期） | `2026-11-01` | `done` | ❌ 不计入 | ✅ |
| 无 `due` | — | `open` | ❌ 不计入 | ✅ |

### 2.6 为什么「今天」视图而不是「已逾期」视图

原实现跳 `overdue`（只含 `due < today`），统计却是**不限日期** → 差集 = 今天到期 + 未来到期。
改用 `today` 视图后，集合 = 刊头数字，**口径一次对齐**。
⚠️ **Rust 的 `PRESET_VIEWS` 一行未改** → 不触发 FFI/文档门禁连锁。

---

## 3. 搜索下线的最终形态

### 3.1 新路由形态

| 路由 | 状态 | 渲染 |
|---|---|---|
| `search?q={q}` | **保留注册**（别名） | `AllScreen(viewId = "timeline", initialQuery = q)` |
| `all?view={viewId}` | 底栏第 3 格 | `AllScreen(viewId = viewId)` |

> ⚠️ **「下线」= 不再有独立屏，不是删路由。** 删掉 `search?q=` → 旧深链落空 → 死路
> → 违反 `SPEC-screens.md` 的全局导航硬性要求 #5 与 `SPEC-screens.md:597` 的 URL 兼容要求。

### 3.2 S04 搜索模式的交互

```
┌─────────────────────────────────────┐
│  全部                       03 / 04  │
├─────────────────────────────────────┤
│  ⌕ 搜索正文 / 标题 / 标签 / 类型名  12│  ← SearchSlot（就地过滤，不换屏）
│  [按时间] [收集箱] [进行中] [完成]    │  ← 二次筛选 chip（仅搜索态出现）
│  [待办] [笔记] …                     │    维度 = 类型 / 状态 / 时间
│  · 结果 1                          │
│  · 结果 2                          │
└─────────────────────────────────────┘
```

| 要素 | 实现 | 位置 |
|---|---|---|
| **搜索槽位置** | 刊头**下方**、视图切换 chip 行**上方** | `AllScreen.kt:196-205` |
| **刊头副标题** | **搜索态下跟着搜索走**（「「关键词」· N 条」）—— 否则同屏出现两个矛盾的数字（刊头 N 条 vs 搜索槽 M 条），**与本轮修的刊头口径同类问题** | `AllScreen.kt:171-192` |
| **结果计数** | `SearchSlot` 右侧 = **二次筛选后**的条数 | `AllScreen.kt:202` |
| **二次筛选维度** | **类型 / 状态 / 时间**（`SPEC-screens.md:205`）；各自**可独立开关、可叠加** | `AllScreen.kt:222-237`、`SearchMode.kt:33-79` |
| **chip 清单来源** | 类型 → 各 `type_def` 的 `label`；状态 → `status` 属性的 `ValueOption.label` → **不硬编码类型 id 与状态字面量** | `AllScreen.kt:325-329` |
| **结果列表** | `GlassStrip`（与列表同款），点击 → S05 详情 | `AllScreen.kt:249-265` |
| **空态 ①** | 一个都没命中 → 「没找到匹配的内容」+「试试更短的关键词，或换个筛选条件。」 | `SearchMode.kt:98-102` |
| **空态 ②** | 命中了但被二次筛选滤光 → 「当前筛选下没有结果」+「有 N 条命中了搜索，放宽筛选条件就能看到。」 | `SearchMode.kt:103-107` |
| **检索引擎** | `NoteStore.search`（FTS5 trigram / LIKE 降级，**离线可用**） | `AllScreen.kt:135-145` |

> ⚠️ **两种空态文案必须不同** —— 把「命中了但被筛光」说成「没找到」会让用户以为搜索坏了。
> ⚠️ **就地过滤，不换屏**（`SPEC-screens.md:201` 硬性要求）→ 搜索时**不触发任何导航**。

### 3.3 深链行为

| 输入 | 落地 | 结果 |
|---|---|---|
| `search?q=你好` | S04「全部」屏 + **搜索槽预填「你好」** + 二次筛选 chip 行出现 | **直接出结果**（检索在 `LaunchedEffect(query)` 里跑，`AllScreen.kt:135-145`） |
| `search?q=` | S04「全部」屏（时间线视图） | 不落空 —— 落在一个正常的屏上 |
| `search?q=不存在的词` | S04 搜索模式 | **空态 ①** + 下一步引导（不是死路） |

---

## 4. 验证证据

### 4.1 编译

```
$ cd android; $env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"
$ .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --offline
> Task :app:dexBuilderDebug
BUILD SUCCESSFUL in 14s
GRADLE_EXIT=0
```

### 4.2 Kotlin 单测

```
$ .\gradlew.bat :app:testDebugUnitTest --offline
BUILD SUCCESSFUL
```

XML 汇总（`android/app/build/test-results/testDebugUnitTest/*.xml`，**按 `tests=` 属性读取，非 `[xml]` 解析**）：

```
tests=165 skipped=0 failures=0 errors=0     （18 个测试文件）
```

交叉验证 —— `@Test` 静态计数（门禁 `check_docs_consistency.py` 用的同一口径）：

```
atTest_count=165
```

**基线 149 → 165**（+16：`DueBucketsTest` 5 · `SearchModeTest` 9 · `RoutesTest` +2）

### 4.3 Rust

```
$ cargo test --workspace
test result: ok. 19 passed; 0 failed; ... （24 个测试二进制全部 ok，0 failed）
CARGO_TEST_EXIT=0

$ cargo clippy --workspace -- -D warnings
    Finished `dev` profile [unoptimized + debuginfo] target(s) in 0.50s
CLIPPY_EXIT=0        （无 warning 输出）
```

### 4.4 两个门禁

```
$ python tools/check_docs_consistency.py --fast
========================================================================
文档一致性门禁 —— 1120 项检查
========================================================================
  · 真值 screens    = 27
  · 真值 routes     = 13
  · 真值 ffi        = 17
  · 真值 kotlin     = 165
  · 真值 rust       = 235
  · 真值 core_model = 135

✅ 全绿：1120 项检查全部通过
GATE_EXIT=0
```

> ⚠️ **门禁在过程中真的抓到了漂移**（不是走过场）：改完 Kotlin 测试数后它报
> 「`README.md:45` Kotlin 测试数 期望 165 实际 149」→ 据此修正了 README。
> Rust 侧的 `docs_consistency` 测试同样报红 → 据此更新了 CHANGELOG 的计数快照。

```
$ cargo test -p core-cli --test tokens
test result: ok. 24 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.03s
```

### 4.5 编码扫描（U+FFFD 替换字符）

```
$ 遍历 android/app/src/**/*.kt
total_replacement_chars=0
```

### 4.6 零调用方扫描

| 符号 | 引用数 | 判定 |
|---|---|---|
| `SearchSlot` | 5 | ✅ 有调用方（`AllScreen.kt:192`） |
| `Views.count` | 1 | ✅ `HomeScreen.kt:193` |
| `Views.summaries` | 1 | ✅ `AllScreen.kt:508` |
| `DueBuckets.dueCountLabel` | 1 | ✅ `HomeScreen.kt:319` |
| `SearchMode.apply` | 1 | ✅ `AllScreen.kt:148` |
| `SearchMode.emptyStateOf` | 1 | ✅ `AllScreen.kt:150` |
| `filterSubjects` | 2 | ✅ `Views.kt:48` |
| `summariesOf` | 3 | ✅ `Views.kt:69` |
| `Motion.searchIn` / `searchOut` | 4 / 3 | ✅ `ZNoteNavHost.kt:236-239` |

**未留下零调用方的新组件 / 新方法。**

---

## 5. 未验证 / 盲区

### 5.1 无真机（**硬性上限**）

`adb devices` 为空 → **验证上限 = 编译 + JVM 单测 + 静态核对**。
**本轮未做任何真机行为验证**，以下全部**只经过编译与静态核对，没看过实际渲染**：

- 搜索槽在刊头下方的**实际排版**（与刊头副标题、视图 chip 行的间距）；
- **二次筛选 chip 行在 360dp 窄屏**的横向滚动（`LazyRow`）表现；
- 空态是否**贴顶而非居中**（`ZNoteEmptyState` 在 `Column` 里，非 `LazyColumn` item）；
- 搜索结果列表滚动到底时**是否被底栏药丸压住**（`AllScreen` 的 `padding(bottom = Dock.height + …)` 应已让出，但**没看过**）；
- 旧深链 `search?q=` 落地后的**返回键行为**（它是独立栈帧 → 返回回到 `home` 而非 `all`；**这与「它是 S04 的别名」在直觉上略有出入**，未在真机确认是否符合预期）；
- 刊头「N 项到期未完成」的**实际字号与换行**（文案比原「N 项今天到期」长 2 字）。

### 5.2 未跑过的交互

- **搜索输入的实际响应延迟**（FTS5 在 Android 14+ 走 trigram，12/13 走 LIKE 全表扫 —— 真机未测）；
- **1–2 字查询**的 LIKE 降级路径（`NoteStore.search` 的既有逻辑，本轮未改，但**未在真机验证**）；
- 二次筛选 chip **叠加多个维度**的实际点击序列（单测只验了纯函数结果）；
- `type_def` 被用户改动后，**chip 清单的动态刷新**（`AllScreen` 里 `store.allTypesForExport()` 在每次重组时读，**未验证**重组时机）。

### 5.3 设计判断的不确定性

| 判断 | 不确定点 |
|---|---|
| **刊头跳 `today` 视图** | 「今天」视图的语义（`due <= today` 含逾期）适合当刊头入口；但**用户可能期望看到「今天到期 + 已逾期」分两组**。原型只给了「已逾期」这一个目标，本轮选了集合自洽优先。 |
| **文案「N 项到期未完成」** | 保留了「到期未完成」四字以表达「含逾期」，但**不够口语**；备选「N 项到期（含逾期）」更准确但更长。**未与用户确认**。 |
| **二次筛选维度 = 类型/状态/时间** | `SPEC-screens.md:205` 写的是「类型 / 状态 / 时间」，原型的 `Q_FILTERS` 却是「全部/待办/笔记/灵感/代码/按时间」（**按类型 + 按时间**）。本轮按 **SPEC** 走（三个维度），比原型多一个「状态」维度 —— **这是我的判断，未与用户确认**。 |
| **状态 chip 的清单来源** | 取**所有类型 `status` 属性的并集**（去重取首个 label）。若两个类型给同一字面量不同 label，**只显示第一个** —— 未验证是否该分组。 |
| **搜索模式下仍显示视图 chip 行** | 搜索态下「时间线 / 今天 / 已逾期…」这些视图 chip **仍然可见但不生效**（内容被搜索结果取代）。**这可能让人困惑** —— 原型在搜索态下也保留视图 chip（`index.html:2900-2911`），故照做，但**未在真机确认观感**。 |

### 5.4 其它未验证项

- **刊头计数的性能**：走 Rust filter **逐块求值**（个人量级可接受；**大库未测**）。
- **`due` 的时区边界**：存 UTC 瞬时、显示本地日历日 → **跨时区用户可能差一天**。
  这是 `model/Dates.kt:22-25` **已记录的已知代价**，本轮**沿用未改**（改它需动 `Dates` 与 Rust 两侧语义，超出本轮范围）。
- **搜索结果分页**：未做（`NoteStore.search` 默认 `limit = 50`）。

---

## 6. 文档同步清单

| 文件 | 行 | 改了什么 |
|---|---|---|
| `docs/CHANGELOG.md` | 新增 V2.48 | 版本条目（本轮完整记录） |
| `docs/CHANGELOG.md` | 计数快照 | Kotlin **149 → 165**；快照日期 → 2026-11-22（路由数 13 / Rust 235 / core-model 135 **不变**） |
| `README.md` | `:45` | Kotlin 测试数 149 → 165 |
| `docs/SPEC-screens.md` | `:64` | S02 总表行 → 路由列填 `search?q={q}`（**别名**），加「2026-11-22 已落地」注记 |
| `docs/SPEC-screens.md` | `:201` | S02「进入」行 → 补落地说明（旧深链路由保留并渲染该模式） |
| `docs/SPEC-screens.md` | `:205` | S02「二次筛选」行 → 补实现说明（三维度 + 清单从 `type_def` 取） |
| `docs/SPEC-screens.md` | `:597` | 路由表行 → 从「⚠️ 代码现状仍注册着 → App 侧待办」改为「**别名** → S04 搜索模式」 |
| `docs/REQUIREMENTS-round3.md` | `:157` | §5 **S5** 状态 → ✅ 已解决 |
| `docs/TASKS.md` | `:115` | 路径④「找回」链路 → `S04 全部`（含搜索模式）→ `S05 详情` |
| `docs/TASKS.md` | `:174` | 新增 **T-P1-32**（搜索屏下线 + 寄生 S04）✅ |
| `docs/TASKS.md` | `:175` | 新增 **T-P1-33**（刊头口径自洽）✅ |
| `docs/DESIGN-ui.md` | `:153` | `SearchSlot` 落地状态 → 「已接入 S04」 |

> **编号说明**：新任务用 **T-P1-32 / T-P1-33** —— `T-P1-18` / `T-P1-19` 已被 §2.3 组件组占用
> （`TASKS.md` 的纪律：「ID 稳定引用，**不重排不复用**」）。

---

## 7. 风险与遗留

### 7.1 风险

| # | 风险 | 影响 | 缓解 |
|---|---|---|---|
| 1 | **刊头计数每次进首页都要跑一遍 Rust filter**（逐块求值 + 批量取属性） | 大库时首屏变慢 | 已用 `filterSubjects("due")` 做**结构性预筛**（只取有 `due` 的块）；个人量级可接受。**大库未测** —— 若真慢，应改为「SQL 预筛 due <= today」+ 批量求值。 |
| 2 | **`search?q=` 是独立栈帧**，返回键回 `home` 而非 `all` | 用户从旧深链进搜索后按返回 → 回今日屏而非「全部」屏 | **设计取舍**：保留独立栈帧才能让深链**直接落地到搜索态**。**未在真机确认**是否符合预期。 |
| 3 | **搜索态下视图 chip 仍可见但不生效** | 可能让人以为视图可切 | 照原型做法（`index.html:2900-2911` 保留视图 chip）。**观感未验证**。 |
| 4 | **口径依赖 Rust 表达式** | 改 `PRESET_VIEWS` 会同时改刊头数字与视图内容 | 这是**优点**（单一落点）；但若将来有人改 `today` 表达式，刊头文案「到期未完成」可能不再贴切 → **文案需随表达式复核**（`DueBuckets.dueCountLabel` 的注释已提醒）。 |
| 5 | **`due` 的时区边界** | 跨时区用户可能差一天 | `model/Dates.kt` 已记录的**已知代价**，本轮沿用。**未改**。 |

### 7.2 遗留

| # | 遗留 | 归属 |
|---|---|---|
| 1 | **S02 的「索引不可用提示」状态**（`SPEC-screens.md:734` 四态之④）**未做** | `TASKS.md` T-P1-10 |
| 2 | **搜索 snippet 高亮 + 保存的视图** | `TASKS.md` T-P1-07 |
| 3 | **2 字查询的排序提示** | `TASKS.md` T-P1-12 |
| 4 | **搜索结果分页**（现上限 50 条） | 未登记（可并入 T-P1-12） |
| 5 | **`SearchScreen` 的空态文案**（「换个词试试，或者回首屏用…」）已随文件删除 | 新空态文案见 §3.2 |
| 6 | **Rust 侧零改动** → `core-model` 的 `PRESET_VIEWS` 一字未动 | — |

---

## 8. 未提交（按指示）

工作区改动**未 `git commit`** —— 含前两轮（V2.44–V2.47）成果与本轮，由老大决定何时提交。
