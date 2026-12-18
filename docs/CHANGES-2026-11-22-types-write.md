# T-P0-05 · S09 类型管理写操作（新建 / 排序 / 删除）

> **日期**：2026-11-22 · **版本**：V2.49
> **范围**：Android（Kotlin + Compose）· **Rust 侧零改动**
> **状态**：编译 + JVM 单测 + 静态核对全绿 · **未做真机验证**（`adb devices` 空）

---

## 1 · 改了什么

### 1.1 新增文件

| 文件 | 作用 | 理由 |
|---|---|---|
| `android/app/src/main/java/app/znote/model/TypeDraft.kt` | 类型管理的**判定规则**（纯函数） | UI 渲染在 JVM 上没法断言 → 把「id 合法性 / 新类型定义 / 删除影响计数 / 本机排序」抽成纯函数才可测（与 `DefaultTypePatches` / `PlanText` 同一套路） |
| `android/app/src/main/java/app/znote/data/TypeOrderStore.kt` | 类型页的**本机顺序表**（SharedPreferences） | 排序 = **本机 UI 状态** → 与今日屏 `PlanOrderStore`（`data/PlanOrderStore.kt:26`）**同一模式** |
| `android/app/src/test/java/app/znote/model/TypeDraftTest.kt` | 27 条单测 | 覆盖验收 A2 / A3 / A4 与决策③ |

### 1.2 修改文件

| 文件:行号 | 改动 | 理由 |
|---|---|---|
| `data/NoteStore.kt:192-342` | **新增 4 个 type_def 写 API**：`createType`（`:226`）/ `deleteType`（`:292`）/ `restoreType`（`:319`）/ `countItemsOfType`（`:334`）+ 2 个私有辅助（`typeBlockId` `:337` / `typeExists` `:340`） | S09 需要能写 `type_def`；落点照 `migrateDefaultType` 的**成熟模式**（幂等 + 事务 + 只改明确键 + 同步注册表） |
| `data/NoteStore.kt:12` | 新增 `import app.znote.model.TypeDraft` | `createType` 用它的 `newTypeEntries` |
| `ui/TypesScreen.kt`（全文重写，196 → 566 行） | 从**只读**改为**可写** | 验收 A1–A5 |
| `ui/MeScreen.kt:43` | 签名加 `store: NoteStore` | 「类型管理」行的摘要要**真实类型数**（不能写死） |
| `ui/MeScreen.kt:51` | 签名加 `onOpenTypes: () -> Unit` | `SPEC-screens.md:324`：**S09 的入口 = S13 我的 → 类型管理**（此前 `Routes.TYPES` 已注册但**无任何入口**） |
| `ui/MeScreen.kt:65-68` | 加真实类型数读取（`LaunchedEffect` + IO 线程） | 类型数会变 → 必须实时读，不能写死 |
| `ui/MeScreen.kt:97-103` | 「数据」组加「类型管理」行 | 入口归位 |
| `ui/MeScreen.kt:12, 24, 34-35` | 新增 `LaunchedEffect` / `NoteStore` / 协程 import | 类型数要**在 IO 线程**读，不在组合期查库 |
| `nav/ZNoteNavHost.kt:195-201` | `TypesScreen` 传 `snackbar = snackbar()` | 删除类型的「撤销」要走 Snackbar（SnackbarHost 挂在 NavHost **之外** → 离开本页后仍可按） |
| `nav/ZNoteNavHost.kt:212-222` | `MeScreen` 传 `store` + `onOpenTypes = { navController.navigate(Routes.TYPES) }`（`:221`） | 入口归位 |
| `ui/BlockDetailScreen.kt:310-323` | 加「**这条属于的类型已被删除**」明示横幅 | 决策①要求「**明示**而非静默变待办」—— 静默回落成「条目」会让用户以为数据丢了 |

### 1.3 未改动（刻意）

- **Rust 侧零改动** —— `core-model` / `core-bridge` / `core-cli` 全部不碰。
- **`theme/Color.kt` / `design-tokens.json`** —— 未手改任何 token（D35 纪律）。
- **`theme/` 下的组件** —— **未新建视觉组件**：全部复用既有的 `ZNoteSheet` / `ZNoteDialog` / `ZNoteEmptyState` / `ZNoteButton` / `ZNoteTextField` / `GlassSurface` / `ZNoteIcon`（**零 M3 视觉组件**）。
- **`SPEC-editor.md:67-75`** —— 捕获路径**零改动**（捕获时不得出现类型选择器 → 新建类型**不影响捕获路径**）。

---

## 2 · 数据层写 API 的设计

### 2.1 `createType`

```kotlin
fun createType(typeId: String, label: String): Boolean
```

| 维度 | 设计 | 依据 |
|---|---|---|
| **签名** | `(typeId, label) -> Boolean`（`true` = 真的建了） | 幂等时「没建」必须与「建了」可区分 → 返回布尔 |
| **幂等** | 已存在（且未删）→ **直接返回 `false`，一个键都不写、连事务都不开** | 与 `migrateDefaultType:394`（`if (toWrite.isEmpty()) return`）同一道保险 |
| **幂等（已删）** | 已删的类型**不算存在** → 允许重建。块级墓碑 + 普通写入是**同一层级** → LWW → **再写一次即复活**（`SPEC-core-model.md` §3.6.3 / §3.6.5） | `putProperty` 的注释（`NoteStore.kt:564`）已写明这条语义 |
| **事务边界** | **整个类型定义在一个事务里写**（`writable.beginTransaction()` … `setTransactionSuccessful()` … `endTransaction()`） | `label` / `schema_version` / `sort` 段 / `prop` 段都是**解码必填字段** —— 逐键裸写时进程在两个必填键之间被杀 → 老库留半截定义 → **下次启动这个类型从注册表消失**。与 `migrateDefaultType:401-409` 同理 |
| **只改明确键** | 只写这个新类型自己的 `type:<typeId>` 块 —— **不碰任何其它块**（尤其不碰条目） | 「只改明确键」是硬要求；`type_def` 是普通块 + 扁平属性（D31） |
| **注册表同步** | 写完调 `loadTypes()`（`NoteStore.kt:141`）→ `types` 注册表与库里一致 | 验收 **A1**：类型**立即**出现在列表，**不需重启 App** |
| **校验** | `TypeDefCodec.isValidIdentifier(typeId)` —— **非法直接返回 `false`，不落库** | 非法 type_id 写进去 = 一个解不回来的类型（解码失败 → 从注册表消失） |

**块的写入用 `CONFLICT_IGNORE` 而不是 `CONFLICT_REPLACE`** —— REPLACE 的语义是「删旧行 + 插新行」→ 会把**块级墓碑**连同 `deleted_lamport` 一起抹掉（D14 / `SPEC-core-model.md` §3.6.1）。IGNORE 命中已删的行 → 后面显式 `restoreBlock(blockId)` 把它翻回存活。

### 2.2 `deleteType`

```kotlin
fun deleteType(typeId: String): Boolean
```

| 维度 | 设计 |
|---|---|
| **物理删除** | **绝不**。只对 `type:<typeId>` 块写 `deleted = 1`（复用 `deleteBlock`，`NoteStore.kt:604`）→ **块级墓碑**，墓碑永远保留（D14） |
| **条目** | **一个都不碰** —— 条目的 `type_id` / `status` **不动**（决策①） |
| **幂等** | 已删的类型再删一次 → `false`（判据 `typeExists` = 查「未删」的行） |
| **出厂类型保护** | `typeId == DEFAULT_TYPE_ID` → **直接返回 `false`**。理由见 §3.4 |
| **注册表同步** | 删成功后 `loadTypes()` → 类型**立即**从列表消失 |

### 2.3 `restoreType`

```kotlin
fun restoreType(typeId: String): Boolean
```

| 维度 | 设计 |
|---|---|
| **语义** | **翻转块级状态**（复用 `restoreBlock`，`NoteStore.kt:630`）—— **不是「重新写一遍定义」**（那会覆盖用户在类型存活期间的任何改动） |
| **lamport** | `restoreBlock` 内部用逻辑时钟抬 `deleted_lamport` → **严格大于删除时的值** → 恢复事件能胜出（§3.6.3 大者胜） |
| **幂等** | 恢复一个**没被删**的类型 → `false`（`restoreBlock` 的 WHERE 是 `deleted = 1`） |
| **注册表同步** | 恢复成功后 `loadTypes()` |

### 2.4 `countItemsOfType`

```kotlin
fun countItemsOfType(typeId: String): Int = countByType(typeId)
```

**只数不写**（决策①）—— 这是一次 `COUNT(*)` 查询，**不改任何条目**。
⚠️ 用 `COUNT(*)` 而不是 `listByType(...).size` —— 后者带 `LIMIT`，超过上限后数字是错的（与 `NoteStore.kt:971-980` 的注释同一纪律）。

### 2.5 事务边界汇总

| 操作 | 事务 | 块级状态 | 属性级状态 |
|---|---|---|---|
| `createType` | ✅ 整个定义一个事务 | 插入（或复活已删行） | 逐键写入（`putProperty` 走 UPDATE-then-INSERT，保留墓碑语义） |
| `deleteType` | ❌ 单条 UPDATE（原子） | 块级墓碑 `deleted = 1` | **不动** |
| `restoreType` | ❌ 单条 UPDATE（原子） | 块级状态翻转 `deleted = 0` | **不动** |

---

## 3 · 三个设计决策的落地方式

### 3.1 决策① · 删除类型 = 软删除，不改条目的 `type_id`

**落地**：
- `NoteStore.deleteType` 只调 `deleteBlock("type:$typeId")` → **块级墓碑**。
- 其下条目**一个字节都不改** —— `type_id` / `status` 原样保留。
- **可撤销** → `restoreType` → `restoreBlock` 翻回。

**为什么不做原型的「条目落到收集箱」**：
原型（`prototype/legacy/index.html:3229`）说「该类型下的 N 条条目不会消失 —— 它们落到收集箱，内容保留」。落地「落到收集箱」要改**每一条**的 `type_id` + `status`：
- 条目属**历史数据**（用户当时就在那个类型下写的东西）；
- 类型定义**可恢复**（块级墓碑 + 撤销）;
- 两者**无法同步恢复** —— 类型恢复了、条目却已经在别的类型下 → 需要反向迁移逻辑，且必然出错。
- 「**删除类型**」与「**迁移条目**」是**两件事**。本轮只做前者。

**受影响的条目如何计数（只数不写）**：
- 数据来源：`NoteStore.countItemsOfType(typeId)` → `COUNT(*) FROM blocks WHERE deleted = 0 AND type_id = ?`。
- **只数**：这条 SQL 是纯 SELECT，**没有任何 UPDATE/DELETE**。
- 计数口径与 `TypesScreen` 列表里那个「M 条」**同源**（都是 `countByType`）→ 确认框里的 N 和列表里的 M **不会打架**。
- 计数进确认框的**文案**（`TypeDraft.DeleteImpact.confirmBody()`），**不写进任何条目**。

**条目侧「类型已删除」如何明示**：
- 删除类型后，条目的 `type_id` 仍指向那个已删的类型 → `store.type(typeId)` 返回 `null`。
- `ui/BlockDetailScreen.kt:310-323` —— `def == null` 时在顶栏下方**显式渲染**一条说明：
  > 这条属于的类型已被删除 —— 内容保留，可正常搜索与查看。恢复该类型后属性区会重新出现。
- **为什么必须明示**：静默回落成顶栏「条目」+ 空属性区 → 用户会以为**数据丢了**（其实是类型定义没了，属性值都还在）。这正是决策①要求的「**明示**而非静默变待办」。
- ⚠️ **遗留**：条目详情顶栏回落成「条目」（拿不到类型名了）—— 这是 `null` 兜底的既有行为，本轮未改。

### 3.2 决策② · 排序 = 本机 UI 状态

**落地**：
- `data/TypeOrderStore.kt` —— SharedPreferences（`PREFS_NAME = "znote_types"` / `KEY_TYPE_ORDER = "type_order"`），存**逗号分隔的 type_id 列表**。
- **不写进 `type_def`** —— `type_def` 的键路径（`SPEC-core-model.md` §1.2.1）里**没有「顺序」这个字段**；硬塞一个 = **扩展 core 的数据模型**，违反 `CLAUDE.md` §3.2。
- **不跨端同步** —— 排序是**无冲突的纯偏好**，同步要处理 LWW / 合并却换不到正确性（与 `PlanOrderStore.kt:10-16` 的论证同源）。
- **立即生效**（验收 A3）：`TypeDraft.move` 算出新顺序 → `typeOrderStore.save(next)` → **就地重排 `rows`**（不重查库 —— 顺序与计数无关）→ 列表顺序**当场变**。

**排序规则的纯函数**（`TypeDraft.order` / `TypeDraft.move`），口径与原型 `index.html:3189-3196` 的 `orderedTypes` 及今日屏 `PlanText.order` 一致：
1. 顺序表里有的 → 按顺序表；
2. 顺序表里没有的（新类型 / 上轮遗留）→ 按传入顺序**追加在后**；
3. 顺序表里指向已不存在类型的 id → **静默丢弃**；
4. 重复 id → 只出现一次。

**边界**：已在首的上移 / 已在尾的下移 → **返回原顺序**（不报错）→ 调用方据此**禁用按钮**（原型 `:3206-3207` 是 `disabled`，不是「点了没反应」）。

### 3.3 决策③ · 新建类型带最小出厂属性集

**落地**：`TypeDraft.minimalProps` = `title`（`ui_hint = Title`）+ `body`（`ui_hint = Body`），与默认类型**同源**（同 key、同 hint、同 `max_len = 8192`）。

**为什么不是空壳**：S10 类型编辑屏不在本轮范围 → 新类型建出来后**没有 UI 能给它加属性**。空壳类型 = 捕获进去没有属性可填、详情页没有属性区可渲染 → 「立刻生效」名不副实（验收 A1 的实质）。

**其它约束**：
- `defaults = emptyMap()` —— 新类型**没有** `status` 这类枚举属性 → 默认值表必须为空（`TypeDef.validate` 会拒绝「默认值引用了未声明的属性」，`TypeDefs.kt:475-479`）。
- `sortSpec.primary = SortKey("body", Dir.ASC)` —— 主排序键**指向真实存在的属性**（与默认类型同源）。
- `schemaVersion = 1` —— 类型定义自身的版本号，不是 App 版本。
- 扁平条目走 `TypeDefCodec.encode`（`TypeDraft.newTypeEntries`）→ **不手写扁平键** → 与解码器逐键对齐，不会「写进去解不出来」。

### 3.4 决策④（补充）· 出厂默认类型 `todo` 保护为不可删

**落地**：`NoteStore.deleteType` 里 `if (typeId == DEFAULT_TYPE_ID) return false`；UI 侧半屏**不显示**「删除类型」按钮，改为一行说明「「待办」是出厂默认类型 —— 捕获的固定落点，不能删除。」

**理由**（硬事实，不是偏好）：
- `capture()` 的默认 `typeId = DEFAULT_TYPE_ID`（`NoteStore.kt:499`）→ **捕获的固定落点**；
- 「待整理」屏的数据源是 `status == inbox` 的块，而 `inbox` 是 `type:todo` 的**默认 status 值**（`NoteStore.kt:475`）→ 删了 `todo` = **待整理屏也一起坏**；
- `ensureDefaultType()` 只在**类型不存在**时写默认值 → 类型被删后**不会自动重建**（它见到墓碑行就跳过）→ 捕获将找不到类型定义 → 属性写不进去。

**代价（如实记录）**：用户**不能**删掉默认类型。这是有意的 —— 它是捕获链路的地基，不是普通用户数据。

---

## 4 · 验证证据

> ⚠️ **全部是「编译 + JVM 单测 + 静态核对」级别。** 无真机（`adb devices` 空）→ **未验证任何实际渲染或触控行为**。

### 4.1 `assembleDebug` + `testDebugUnitTest`

```
$ cd E:\claude\Z-Note\android
$ $env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"
$ .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --offline --rerun-tasks

BUILD SUCCESSFUL in 24s
```
（`--rerun-tasks` 强制重编译 —— V2.3 记录的教训：「`37 tasks up-to-date` 根本没编译」）

产物：`android/app/build/outputs/apk/debug/app-debug.apk`（68,961,258 字节，2026-11-22 17:52:42）

### 4.2 Kotlin 单测（**读 XML 的 `testsuite` 属性，不用 `[xml]` 解析**）

```
$ cd E:\claude\Z-Note\android\app\build\test-results\testDebugUnitTest
files=19 tests=192 skipped=0 failures=0 errors=0
```
- **192** = 165（基线） + **27**（`TypeDraftTest`）
- 静态 `@Test` 计数交叉核对：`android/app/src/test` 全量 = **192**（与 XML 一致）
- 编译警告：**0 条来自本轮改动的文件**（`compileDebugKotlin --rerun-tasks` 只剩 2 条**既有**警告：`BlockDetailScreen.kt:961` 的 `Redundant call of conversion method` 与 `LanDiscovery.kt:59` 的 `when` 非穷尽 —— `git diff --stat` 确认 `LanDiscovery.kt` **本轮零改动**）

### 4.3 Rust

```
$ cargo test --workspace
test result: ok. 19 passed; 0 failed; ... (× N)
...
test result: ok. 24 passed; 0 failed; ...   ← tokens
```
- **全绿，0 failed**（含 `core-cli` 的 `docs_consistency` 用例 —— 它会把文档门禁当测试跑）
- 静态计数：workspace 235 / core-model 135 / **本轮零改动**（门禁输出「真值 rust = 235 / core_model = 135」与基线一致）

```
$ cargo clippy --workspace --all-targets -- -D warnings
    Finished `dev` profile [unoptimized + debuginfo] target(s) in 0.65s
```
（**零 warning** —— `-D warnings` 下没有任何输出）

```
$ cargo test -p core-cli --test tokens
test result: ok. 24 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out
```

### 4.4 文档门禁

```
$ python tools/check_docs_consistency.py
========================================================================
文档一致性门禁 —— 1120 项检查
========================================================================
  · 真值 screens    = 27
  · 真值 routes     = 13
  · 真值 ffi        = 17
  · 真值 kotlin     = 192
  · 真值 rust       = 235
  · 真值 core_model = 135

✅ 全绿：1120 项检查全部通过
```

### 4.5 编码扫描（U+FFFD）

```
$ # 遍历 android/app/src/**/*.kt
total U+FFFD = 0
```

### 4.6 零调用方扫描

新加的每个 API 都有调用方（按符号名 grep 全 `android/app/src`）：

| 符号 | 命中文件数 |
|---|---|
| `createType` | 3（声明 + `TypesScreen` + 测试） |
| `deleteType` | 3 |
| `restoreType` | 3 |
| `countItemsOfType` | 2（声明 + `TypesScreen`） |
| `TypeOrderStore` | 2（声明 + `TypesScreen`） |
| `TypeDraft`（全部成员） | 5 |
| `TypeDraft.move` / `.order` / `.checkTypeId` / `.deleteImpact` / `.newTypeEntries` | 均有 ≥2 个文件 |

**未引入零调用方的新组件 / 新方法。**

---

## 5 · 未验证 / 盲区

### 5.1 无真机（硬限制）

`adb devices` 为空 → **验证上限 = 编译 + JVM 单测 + 静态核对**。
**没有看过任何实际渲染，也没有碰过任何触控。** 具体未验证项：

| 未验证 | 具体是什么 |
|---|---|
| **半屏排版** | 「新建类型」半屏（类型名 + type_id 两个输入框 + 错误文案 + 创建/取消）在 360dp 窄屏上是否挤 |
| **对话框排版** | 删除确认框的正文（3 段 + 一个数字）在 `Dialog.width`（280dp）内是否会截断 |
| **grip 触控区** | 「⣿」是 20dp 宽的 `Text` —— 实际可点面积比 20dp 视觉宽度小（`PlanCard` 同样形态，未改） |
| **列表行排版** | 「N 个属性 · M 条 · P%」+ type_id 在窄屏上是否换行 / 截断 |
| **Snackbar「撤销」时序** | 删除 → Snackbar 出现 → 点撤销 → 类型恢复，**这条完整链路没跑过** |
| **空态位置** | 空态在 `LazyColumn` item 内（V2.47 记录过同类问题：可能贴顶而非居中） |
| **返回键** | 半屏的返回键关闭（`ZNoteSheet` 自带 `BackHandler`）与「我的 → 类型管理」这一层的返回栈行为 |

### 5.2 设计判断的不确定性

| 判断 | 不确定性 |
|---|---|
| **删除类型后条目「类型已删除」横幅** | 本轮**只做了详情页**的明示。列表页（`AllScreen`）的行**不显示类型名**（用 `GlassStrip` 无 `typeLabel`）→ 列表里看不出「这条的类型已删了」。**是否需要列表侧也明示，未定** —— 属 S05/S04 的范围 |
| **确认框文案** | 沿用原型语义（「条目不会消失」「删除类型 ≠ 删除条目」），但**去掉了「它们落到收集箱」**（决策①下这句是假的）。用户可能期望「条目去哪了」的答案 —— 当前答案是「还在原地，只是没有类型了」 |
| **排序 = 本机** | 沿用原型 `:3203-3204` + `PlanOrderStore` 口径。**若将来引入多端同步**，这个决定要重新审视（排序进 `type_def` 是**改 core 数据模型**，不是小改动） |
| **最小属性集 = `title` + `body`** | 与默认类型同源。但**不含** `status` → 新类型**没有状态属性** → 「待办状态流转」这类操作对新类型不适用。这是否可接受，未验证 |
| **出厂 `todo` 不可删** | 硬约束（捕获地基）。但**用户视角**：一个自用工具里「有些东西不能删」是合理的，然而 SPEC 没写这条 → **本轮是在实现里加的约束**，若老大认为应可删，需同步改 `capture` 的默认落点（范围更大） |

### 5.3 明确不做（范围边界）

- **S10 类型编辑屏 / S11 属性编辑屏**（依赖 T-P0-06 / T-P0-21）→ 新类型的属性**只能**是新建时的最小集。
- **人群模板集**（`PRODUCT-plan.md` §5.7.3.1 四组 type_def）→ 新建入口**只做「从空白开始」**（原型 `:3186` 的「先选一个模板，或从空白开始」只落地后者）。
- **捕获路径的类型选择器** → `SPEC-editor.md:67-75` 明令**捕获时不得出现类型选择器** → 新建类型**不影响捕获路径**（本轮 `capture` 零改动）。
- **删除类型的「迁移条目」功能**（决策①）。
- **Rust 侧任何改动**。

---

## 6 · 文档同步清单

| 文件 | 行号 | 改了什么 |
|---|---|---|
| `docs/CHANGELOG.md` | **V2.49 新条目**（`:146`） | 完整变更说明（含三个决策、未做项、验证级别、盲区） |
| `docs/CHANGELOG.md` | `:156` | **计数快照**：Kotlin 测试 **165 → 192**（**这些数字的唯一落点**） |
| `docs/TASKS.md` | `:42` | T-P0-05 状态 **🆕 → ✅** + 现状/验收补写（真机未验证） |
| `docs/TASKS.md` | `:79` | 路径①「S09 类型管理」行：**⚠️ Android 只读 → ✅ 已可写** |
| `docs/SPEC-screens.md` | `:328`（新增行） | S09 段补「**写操作落点**」行（新建 / 排序 / 删除各落哪、type_id ASCII 校验） |
| `docs/SPEC-screens.md` | `:688` | 功能映射「类型定义」：**S09 已落地但只读 → S09 已可写**（S10/S11 仍未落地） |
| `docs/SPEC-screens.md` | `:691` | 功能映射「人群模板」：**S09 只读，无「新建类型」入口 → 已有入口**（模板集本身仍未落地） |
| `docs/SPEC-screens.md` | `:692` | 功能映射「起步模板集」：同步同上 |
| `docs/DESIGN-ui.md` | `:183-186` | 组件表**登记 4 个新条目**：`TypeRowCard` / `NewTypeSheet` / `TypeDraft` / `TypeOrderStore`（纪律：新组件先登记，不许在 Screen 里就地手写） |
| `README.md` | `:45` | Kotlin 测试数 **165 → 192**（引用计数快照） |

**未改动**：`CLAUDE.md`（其计数引用快照）· `docs/SPEC-editor.md`（捕获路径零改动）· `docs/design-tokens.json`（零 token 改动）· `prototype/`（原型层本轮零改动）。

---

## 7 · 风险与遗留

### 7.1 风险

| # | 风险 | 等级 | 说明 / 缓解 |
|---|---|---|---|
| R1 | **事务边界写错 → 类型从注册表消失** | ~~高~~ **已缓解** | `createType` 把整个定义放一个事务里（与 `migrateDefaultType` 同理）。若拆成逐键裸写，进程在两个必填键之间被杀 → 半截定义 → **下次启动这个类型读不出来** |
| R2 | **非法 type_id 落库 → 静默损坏** | ~~高~~ **已缓解** | `createType` 先 `isValidIdentifier` 再落库；UI 侧**即时**校验 + 明确错误提示 |
| R3 | **`CONFLICT_REPLACE` 抹掉块级墓碑** | ~~高~~ **已缓解** | 用 `CONFLICT_IGNORE` + 显式 `restoreBlock`（与 `putProperty` 的 UPDATE-then-INSERT 同一纪律） |
| R4 | **删除类型后条目「看起来丢了」** | **中** | 已在详情页加「类型已删除」明示；但**列表页无明示**（`AllScreen` 的行不显示类型名 → 用户看不出差别）→ **本轮已知遗留** |
| R5 | **排序不跨端** | **中（刻意）** | 符合原型与 D31；但若用户用两台设备 → 排序不一致。**已在 UI 上明说**「仅本机，不跨端同步」 |
| R6 | **新类型不能被捕获选中** | **中（刻意）** | `SPEC-editor.md:67-75` 明令捕获时不得有类型选择器 → 新类型**建了但捕获流程用不到**（只能被 `type_id` 引用）。**这削弱了「新建类型立刻生效」的实用价值** —— 但违反捕获零决策原则去加选择器更糟 |
| R7 | **S10 未落地 → 新类型属性不可改** | **中** | 最小属性集是权宜之计；S10 落地前用户无法给新类型加属性 |
| R8 | **真机未验证** | **中** | 见 §5.1 |

### 7.2 遗留（本轮明确不做，留给后续任务）

1. **列表页的「类型已删除」明示** —— `AllScreen` / `InboxScreen` / `HomeScreen` 的条目行**不显示类型名** → 用户在列表里看不出类型已被删。
2. **S10 / S11** —— 类型属性编辑 / 属性值编辑（T-P0-06 / T-P0-21）。
3. **人群模板集**（`PRODUCT-plan.md` §5.7.3.1）—— 独立交付物⑮。
4. **「删除类型」与「迁移条目」分离后的迁移入口** —— 用户想批量改条目类型时没有 UI。
5. **类型改名 / 改 label** —— 本轮只能新建和删除，**不能改**（S10）。
6. **`type_def` 的 `schema_version` 演进策略** —— 新类型写 1，但 `type:todo` 已是 3；两者语义不同（一个 = 定义版本，一个是 App 版本），**文档里没写清这个区别**。
7. **回收站里看不到被删的类型** —— `NoteStore.trash` 排除了 `type_id = type_def` 的块（`NoteStore.kt:711`）→ 被删的类型**只靠 Snackbar 撤销**（时限内），**过期后无法从 UI 恢复**。这是「回收站 = 墓碑的可见视图」原则与「类型不物理删除」之间的**未决张力**。

---

## 8 · 验收项对照

| 验收 | 要求 | 落地 | 验证级别 |
|---|---|---|---|
| **A1** | 新建类型后**立即**出现在列表（读同一份 `types` 注册表，不需重启） | `createType` → `loadTypes()` → `types` 注册表同步 → `TypesScreen` 重读 | 静态核对 + 单测（注册表同步路径已实现；**列表渲染未真机看**） |
| **A2** | type_id 走 ASCII 校验（`TypeDefCodec.isValidIdentifier`），中文只能作 label；非法输入有明确错误提示 | `TypeDraft.checkTypeId`（三态：Ok / Blank / Invalid）+ `TypeDraftTest` 抽样核对与编解码器**同源** | ✅ **单测覆盖**（`TypeDraftTest` 8 条） |
| **A3** | 排序改完立即生效，**不写进 type_def**（本机 UI 状态） | `TypeOrderStore`（SharedPreferences）+ `TypeDraft.move` → 就地重排 `rows` | ✅ **单测覆盖**（`TypeDraftTest` 10 条）+ 静态核对 |
| **A4** | 删除走**块级墓碑**（不物理删除），**可撤销**；确认框明写「该类型下的 N 条条目不会消失」+「删除类型 ≠ 删除条目」 | `deleteType` → `deleteBlock`（块级墓碑）；`restoreType` → `restoreBlock`；文案 `TypeDraft.DeleteImpact.confirmBody()` | ✅ **单测覆盖**（文案断言）+ 静态核对（墓碑路径复用既有 `deleteBlock` / `restoreBlock`） |
| **A5** | 空态有行动按钮，不是死路 | `ZNoteEmptyState(action = { ZNoteButton("新建类型") })` | 静态核对（**未真机看**） |
| **A6** | `NoteStore` 新增 type_def 写 API，**幂等 + 事务包裹 + 只改明确键**，且**同步更新 `types` 注册表** | `createType` / `deleteType` / `restoreType` | 静态核对（幂等与事务边界**在代码注释里写明**，但**要 SQLite 才能跑 → 未能单测**） |
| **A7** | 纯函数 + 单测覆盖：type_id 合法性、创建/删除/恢复幂等性、排序重排规则、删除时受影响条目**只数不写**的计数 | `model/TypeDraft.kt` + `TypeDraftTest`（**27 条**） | ✅ **单测覆盖**（type_id 合法性 ✅ / 排序重排 ✅ / 删除计数 ✅）。⚠️ **创建/删除/恢复的幂等性本身要 SQLite → 未能单测**（幂等判据在 `NoteStore` 里，规则已写明但**未被测试直接覆盖**） |
| **A8** | `assembleDebug` BUILD SUCCESSFUL；Kotlin 单测全绿且 ≥165；`cargo test --workspace` 全绿；clippy 干净；文档门禁全绿；tokens 24 passed | 见 §4 | ✅ **全部实测通过**（Kotlin **192** ≥ 165） |
| **A9** | 文档同步 | 见 §6 | ✅ |

### ⚠️ A7 的一处诚实说明

「**创建/删除/恢复幂等性**」这条要求**单测覆盖**，但本轮**没有直接的单测**覆盖它 —— 因为 `createType` / `deleteType` / `restoreType` 都需要 SQLite（项目**无 Robolectric / 无 instrumented test**，见 `docs/CHANGELOG.md` V2.31 的记录）。
**已做的替代**：把**可测的部分**（幂等所依赖的判定规则、`TypeDef` 编码解码自洽、排序规则、计数口径）全部抽成纯函数并测；**幂等判据本身**（`typeExists` 查未删行 / `restoreBlock` 的 `WHERE deleted = 1`）是**既有已验证的 SQL 模式**（与 `deleteBlock` / `restoreBlock` 同款）。
**未做的**：一个能真跑 SQLite 的测试层（需引入 Robolectric 或新建 `tools/verify_note_store_sql.py` 那样的 Python 复刻脚本）—— **建议列为后续任务**。
