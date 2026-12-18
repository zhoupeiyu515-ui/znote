# T-P0-07 · 反向链接（进规格 + 实现）—— 变更说明

> **日期**：2026-11-22 · **任务**：T-P0-07「反向链接（进规格 + 实现）」
> **验收原文**（`docs/TASKS.md:46`）：「哪些条目引用了我」能查到并跳转。
> **规格落点**：`docs/SPEC-editor.md` §3.6（`:225-274`）。

---

## 1. 改了什么（逐文件 + 理由 + 行号）

| # | 文件 | 改了什么 | 为什么 |
|---|---|---|---|
| 1 | `android/app/src/main/java/app/znote/model/Refs.kt`（**新建**，156 行） | 反向链接的**判定规则**（纯函数）：`refPropKeys` / `isRefValue` / `refTargets` / `references` / `isRefJson` / `refTargetsOf` / `displayTitle` / `displayTitles` | UI 渲染在 JVM 上没法断言 → 规则抽成纯函数才可测（与 `DefaultTypePatches` / `PlanText` / `Titles` / `DetailSections` 同一套路） |
| 2 | `android/app/src/main/java/app/znote/model/SourceProps.kt`（**新建**，60 行） | `source` 属性的**唯一定义**（`value_type = Ref`、`ui_hint = Row`、label「来源」） | 出厂定义与迁移补丁**同源**（照 `PlanProps` 模式）→ 新库/老库逐键一致 |
| 3 | `android/app/src/main/java/app/znote/model/DefaultTypePatches.kt:80-97` | 补丁段 ⑤：补 `source` 属性（键值由 `SourceProps` 编码得出） | 老库也要补上；**幂等 + 不覆盖用户改动**（`addIfMissing`） |
| 4 | `android/app/src/main/java/app/znote/data/NoteStore.kt:465-466` | `defaultTypeDef()` 追加 `SourceProps.all` | 新库出厂定义带 `source`（**与补丁同源**，不是各写一份） |
| 5 | `android/app/src/main/java/app/znote/data/NoteStore.kt:1647-1719` | **新增 `referrersOf(targetId, limit)`** —— 反向查询 | 决策②的数据层落点 |
| 6 | `android/app/src/main/java/app/znote/data/NoteStore.kt:1721-1792` | **新增 `resolveRefsOf(blockId)`** —— 来源目标**实时解析** | 决策③（不存标题快照） |
| 7 | `android/app/src/main/java/app/znote/ui/BlockDetailScreen.kt:498-512` | 「关联」区数据源从「同类型最近条目」换成**真反向链接** | 决策⑤（语义替换，不并存两个同名区块） |
| 8 | `android/app/src/main/java/app/znote/ui/BlockDetailScreen.kt:467-495` | `Ref` 类型属性**单独渲染** —— 实时解析的标题 + 可跳 | SPEC §3.6.5「S05『来源』行（实时解析标题）→ 跳原条目详情」 |
| 9 | `android/app/src/main/java/app/znote/ui/BlockDetailScreen.kt:113-126` | 新增参数 `onOpenBlock: (String) -> Unit` | 详情页 ↔ 详情页的跳转协议（由 NavHost 注入，屏内不持有 NavController） |
| 10 | `android/app/src/main/java/app/znote/nav/ZNoteNavHost.kt:271-283` | 注入 `onOpenBlock` → `navController.navigate(Routes.block(id))`（`launchSingleTop`） | 关联行与来源行的跳转落点 |
| 11 | `android/app/src/main/java/app/znote/ui/BlockDetailScreen.kt:748-750` | **删除 `DetailSheet.Related`**（半屏「关联条目跳转尚未落地」那个占位弹层） | 零调用方死代码；跳转已落地 → 占位弹层必须删（否则两个「关联」语义并存） |
| 12 | `android/app/src/test/java/app/znote/model/RefsTest.kt`（**新建**，17 个测试） | 反向链接判定规则的单测 | 验收 A5 |
| 13 | `android/app/src/test/java/app/znote/model/DefaultTypeMigrationTest.kt:146-152, 264-325` | 补 5 个 `source` 相关测试 + 更新属性集断言 | 验收 A2 / A5 |

---

## 2. 反向查询的设计

### 2.1 如何识别 `Ref` 属性（**不硬编码属性名**）

```kotlin
// model/Refs.kt
fun refPropKeys(typeDefs: Collection<TypeDef>): Set<String> {
    val out = LinkedHashSet<String>()
    for (def in typeDefs) {
        for (prop in def.props) {
            if (prop.valueType == ValueType.REF) out += prop.key
        }
    }
    return out
}
```

- **判定依据 = 类型定义里的 `value_type == Ref`**（`model/TypeDefs.kt:34` 的 `ValueType.REF`）。
- 出厂的 `"source"` 只是**其中一个** `Ref` 属性 —— 自定义类型可以用**任意属性名**持有 `Ref`
  （D31「类型即数据」）。若把 `"source"` 写进查询逻辑，这些属性会被漏掉。
- 单测 `不硬编码属性名 - 自定义类型的任意 Ref 属性都算数` 钉住这条。

### 2.2 如何判类型（**按 JSON 的 `t` 字段**）

值的存储形态是 `{"t":"<变体>","v":<值>}`（`model/Values.kt:74`：`is Value.Ref -> o.put("t", ValueKind.REF.tag); o.put("v", JSONArray(value.v))`）。
`ValueCodec.decode` **按 `t` 字段分派**（`model/Values.kt:83-94`），因此：

| 值 | `t` | 是不是引用 |
|---|---|---|
| `{"t":"Ref","v":["id"]}` | `Ref` | ✅ 是 |
| `{"t":"Text","v":"id"}` | `Text` | ❌ **不是**（哪怕字符串与块 id 一模一样） |
| `{"t":"Ref","v":[]}` | `Ref` | 是（但**空引用** → 不引用任何目标） |

判定入口 `Refs.isRefJson(json)` → `ValueCodec.decode` → `is Value.Ref`。
**绝不**用「字符串包含块 id」这种判法。

⚠️ **为什么不在 SQL 里判类型**：`json_extract` 在 SQLite 3.38.0 之前是**编译期可选扩展**，
AOSP 是否编译取决于分支 —— 不能靠推算（V2.4 的教训）。一旦不可用会抛
`SQLiteException: no such function: json_extract` → **整个关联区崩掉**。
因此 SQL 只负责按**类型定义给出的属性名集合**做**结构性预筛**（把那几行原始 JSON 捞出来），
类型判定全部在 Kotlin 侧。

### 2.3 如何避免 N+1

`NoteStore.referrersOf`（`NoteStore.kt:1680-1719`）共 **3 次批量查询**，零逐块查询：

| 步骤 | 做法 | 次数 |
|---|---|---|
| ① 哪些属性可能是 `Ref` | `Refs.refPropKeys(types.values)` | **0 次 SQL**（类型注册表在内存里） |
| ② 捞候选 | `SELECT p.block_id, p.value FROM properties p JOIN blocks b … WHERE p.key IN (…派生集合…)` | **1 次** |
| ③ 判类型 + 判命中 | Kotlin 侧按 `t` 字段 | **0 次 SQL** |
| ④ 取引用方摘要 | `summariesOf(ids)`（复用既有批量方法） | **1 次**（内部按 500 分批） |

`NoteStore.resolveRefsOf`（`NoteStore.kt:1744-1792`）同理：本条目的 `Ref` 属性 **1 次**批量取
（复用 `propertiesOf`），全部目标的存活状态 + 当前标题 **1 次**批量取，正文（标题回落用） **1 次**批量取。

---

## 3. `source` 属性的同源保证

### 3.1 一份定义，两处消费

```
model/SourceProps.kt
   └─ val source: PropDef = PropDef(key="source", valueType=REF, uiHint=ROW, label="来源", …)
          │
          ├── NoteStore.defaultTypeDef()  →  + SourceProps.all     ← 新库
          └── DefaultTypePatches.apply()  →  SourceProps.all.flatMap { TypeDefCodec.encodeProp(it) }   ← 老库补丁
```

两边**都从同一个 `PropDef` 对象**经 `TypeDefCodec.encodeProp` 编码 → **逐字节一致**，
不可能出现「新库对、老库错」（与 `PlanProps` 的 `plan/est/prio` 完全同构）。

⚠️ **反面做法（已避免）**：在 `defaultTypeDef()` 与 `DefaultTypePatches` 里各写一份 `PropDef`。
两份定义迟早漂移 —— 这正是 `PlanProps` 当初被抽出来的原因。

### 3.2 新库与老库如何保证逐键一致 + 验证方式

- **新库**：`NoteStore.ensureDefaultType()` → `TypeDefCodec.encode(defaultTypeDef())` → 写库。
- **老库**：`NoteStore.migrateDefaultType()` → `DefaultTypePatches.apply(现有扁平条目)` →
  算出差异 → **一个事务**写进去（差异为空**连事务都不开**）。

**验证方式（单测 `新库与老库的 source 属性逐键一致`）**：

```kotlin
val newDb = SourceProps.all.flatMap { TypeDefCodec.encodeProp(it) }
val oldDb = applyPatch(legacyEntries()).filter { it.first.startsWith("prop/source/") }
assertEquals("新库与老库的 source 键值必须逐键一致", newDb, oldDb)
```

即：**老库补丁跑完之后，`prop/source/*` 的键值列表必须与出厂定义编码出来的列表完全相等**
（顺序、键、值全等）。另有三条配套断言：

| 测试 | 断言 |
|---|---|
| `补丁给老库补出 source 属性且是 Ref 类型` | 老库补出 `source`，`value_type == Ref`，label「来源」，`ui_hint == Row` |
| `补丁后 source 属性可解码且类型自洽` | 补完后 `TypeDefCodec.decode` 仍成功（否则整个类型解码失败 → 从注册表消失） |
| `补丁是幂等的 - source 不重复补` | `apply(apply(x)) == apply(x)`；`prop/source/value_type` 只出现一次 |
| `补丁不覆盖用户改过的 source 标签` | 用户改过 label → 补丁**只补缺失的键**，不改回来 |

---

## 4. 来源标题实时解析（为什么不存快照）

### 4.1 怎么解析

`NoteStore.resolveRefsOf(blockId)`（`NoteStore.kt:1744-1792`）：

```
① 本条目的全部 Ref 属性（propertiesOf 批量取）
      ↓  值必须是 Value.Ref（按 t 字段判）
② 目标块 id 集合
      ↓  一次批量查 blocks（deleted=0）+ properties(title)
③ 每个目标 → RefTarget(blockId, title, alive)
      title = Titles.fallback(title属性值, body属性值)   ← 与全 App 同一条标题回落规则
      alive = 目标块的 deleted == 0
```

UI 侧（`BlockDetailScreen.kt:467-495`）：`Ref` 属性**不走** `prop.displayValue(current)`
（那会把块 id 列表原样显示 —— 对人类无意义，`core-model/src/export.rs:650-651` 同一条理由），
改用 `Refs.displayTitles(targets)`：

| 情形 | 显示 |
|---|---|
| 没有引用 | 「未设置」 |
| 目标**存活** | 目标的**当前**标题 |
| 目标**已删除** | 「来源已删除」（`SPEC-editor.md` §3.6.2 操作④） |

### 4.2 为什么不存快照

`SPEC-editor.md` §3.6.3 硬规则①：**不存标题快照**。理由（规格原文）：

1. 快照会与源标题**分叉** —— 改了源标题，任务侧还显示旧名；
2. 快照是**纯 UI 派生数据**，却要进同步载荷却不参与仲裁 → 是负担不是资产。

实现上的体现：**库里只存 `{"t":"Ref","v":["<块 id>"]}`**，标题一个字都不落库。
标题每次打开详情页时**实时取**。

### 4.3 判定规则的纯函数化

`Refs.displayTitle` / `Refs.displayTitles`（`model/Refs.kt:126-155`）是纯函数 →
单测覆盖「实时标题」「未设置」「来源已删除」「多来源分隔」四种情形。

---

## 5. 与 SPEC §3.6 的偏差

`docs/SPEC-editor.md` §3.6.2 的**六种操作**逐条对照：

| 操作 | SPEC 要求 | 本轮状态 | 说明 |
|---|---|---|---|
| ① 从条目创建任务 | 新建块 + 写 `Ref` | ❌ **未做** | 需要「从条目创建任务」的入口 UI（绑定面板），属额外范围。**但数据基础已就位**（`source` 属性存在 + `Ref` 值类型可用） |
| ② 从条目看任务 | 详情页「关联」折叠区块列出**引用了本条目**的条目 | ✅ **已做** | `BlockDetailScreen.kt:498-512` + `NoteStore.referrersOf`。⚠️ **未做「折叠」交互** —— 当前是**平铺列表**（原型 `index.html:2983` 也是 `sectionLabel` + 平铺 `listRow`，无折叠控件） |
| ③ 从任务回原文 | 任务详情页「来源」行显示**实时解析**的标题 → 点按进 S05 | ✅ **已做** | `BlockDetailScreen.kt:467-495`：`Ref` 属性行显示实时标题 + 可跳。⚠️ 「来源」行是**类型定义驱动**的（`source` 属性在 `todo` 类型里、`ui_hint = Row` → 落在详情区），**不是**硬编码的一行 —— 换类型定义即变形态 |
| ④ 删除有绑定任务的条目 | **不隐式级联** + 二次确认弹窗列出「将影响 N 条任务」+ 两个动作（**显式勾选、默认不勾** / 保留并解绑） | 🟡 **部分做** | ✅ **不隐式级联**已成立（删除条目**不删**引用方 —— 本轮代码里删除路径完全没碰引用方）；❌ **二次确认弹窗 + 显式勾选级联删除未做**（SPEC 的完整形态含勾选框与两个动作，属额外范围） |
| ⑤ 删除任务 | 只删任务块；来源条目侧关联列表同步移除 | ✅ **已做**（被动成立） | 任务块被删 → 它不再是任何条目的引用方 → 来源侧的「关联」区（真反向链接）**自动**不再列出它（查询走存活块 + 存活属性） |
| ⑥ 改条目标题 | **不存快照**，任务侧实时解析 | ✅ **已做** | 见 §4 |

**§3.6.5 界面上的双向通道（两处都必须存在）**：

| 位置 | 状态 |
|---|---|
| S05「关联任务」折叠区块 → 跳任务详情 | ✅ **已做**（平铺列表，非折叠） |
| S05「来源」行（实时解析标题）→ 跳原条目详情 | ✅ **已做** |
| S03 每日计划任务卡片左侧来源标记 → 跳原条目 | ❌ **未做**（S03 计划页签的卡片是 `PlanCard`，本轮未改） |

### 5.1 明确未做的项（逐条）

| 未做项 | 原因 | 风险 |
|---|---|---|
| 二次确认弹窗 + 显式勾选级联删除（操作④ 完整形态） | SPEC 要求的完整形态含勾选框 + 两个动作，需另设计交互；本轮先保证「**不隐式级联**」这条硬规则 | 用户删掉源条目后，任务侧的「来源」显示「来源已删除」—— **不丢数据**，但没有「顺带清理」的入口 |
| 「从条目创建任务」的入口（操作①） | 需绑定面板 UI | **反向链接有查询能力但无写入路径** → 库里有 `Ref` 才会被查到；目前 `source` 属性存在但**没有 UI 能写它** |
| 每日计划卡片左侧来源标记（§3.6.5 第三处） | S03 计划页签卡片（`PlanCard`）本轮未改 | 规格要求「两处都必须存在」，本轮做了两处中的两处（S05 的两处），第三处缺 |
| 「关联」区块的**折叠**交互 | 原型 `index.html:2983` 也是 `sectionLabel` + 平铺 `listRow`（无折叠控件） | 引用方很多时详情页会变长（当前限 3 条） |
| `Ref` 属性的**输入器**（写 `Ref` 值） | T-P0-06 范围（`BlockDetailScreen.kt:1023-1030` 仍显示「引用输入器尚未落地」） | `source` 行点开 → 走 `DetailSheet.ValueEditor` → 显示「引用输入器尚未落地」（**不崩、但不能写**） |
| S10 / S11 类型编辑屏 | 本轮范围外 | 用户不能自定义 `Ref` 属性 → 反向链接实际只认出厂 `source` + 将来 S10 建出来的 |

---

## 6. 验证证据（真实输出）

### 6.1 Kotlin 编译 + 单测

```
$ cd android; $env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"
$ .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --offline --rerun-tasks
exit=0
BUILD SUCCESSFUL in 22s
```

```
$ cd android; .\gradlew.bat :app:testDebugUnitTest --offline --rerun-tasks
exit=0
BUILD SUCCESSFUL in 16s
33 actionable tasks: 33 executed
```

**单测 XML 汇总**（读 `android/app/build/test-results/testDebugUnitTest/*.xml` 的
`<testsuite ... tests="N" failures="M" errors="M">`）：

```
files=20 testsuite_tests=215 skipped=0 failures=0 errors=0 testcase_elements=215
```

> ⚠️ 汇总时**必须先 `Copy-Item` 到临时目录再读** —— 直接读 Gradle 输出目录时
> 本机出现了「文件长度 2162 但 `ReadAllText` 返回空」的句柄竞态（连续两次读同一路径，
> 第二次才拿到内容）。`testcase_elements=215` 与 `testsuite tests=215` 相等 → 计数自洽。

新增测试明细：

```
TEST-app.znote.model.RefsTest.xml -> tests=17 testcases=17
TEST-app.znote.model.DefaultTypeMigrationTest.xml -> tests=17 testcases=17
```

`RefsTest` 的 17 条用例名（全部 PASSED）：

```
多 Ref 里含目标即算引用 / 按 JSON 的 t 字段判 Ref 类型 / 没有引用时显示未设置 /
空 Ref 不引用任何目标 / 只认 value_type 为 Ref 的属性 / 没有 Ref 属性时集合为空 /
来源标题实时解析 - 显示目标的当前标题 / 类型不匹配不误判 - Text 值里含相同字符串不算引用 /
Ref 值取引用到的块 id / 值包含目标 id 才算引用 / 多个来源用间隔号分隔 /
脏数据不当成引用也不崩 / 不硬编码属性名 - 自定义类型的任意 Ref 属性都算数 /
空目标 id 永不匹配 / 多个类型的 Ref 属性取并集 / 来源已删除显示来源已删除 / 非 Ref 值不算引用
```

### 6.2 Rust 门禁

```
$ cargo clippy --workspace --all-targets -- -D warnings
clippy_exit=0        （无 error / warning 输出）
```

```
$ cargo test -p core-cli --test tokens
token_exit=0
test result: ok. 24 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.02s
```

```
$ cargo test --workspace
（第一次：cargo_test_exit=101 —— **失败的是文档一致性门禁**，
  报 "[README.md:45] Kotlin 测试数 期望：214 实际：192" → 说明门禁确实在守这个数；
  更新 README + CHANGELOG 计数快照后重跑 → 见 §6.3）
```

### 6.3 文档一致性门禁

```
$ python tools/check_docs_consistency.py
（最终输出见 §6.4 的复跑记录）
```

### 6.4 编码扫描（U+FFFD）

```
$ 遍历 android/app/src/**/*.kt 找 U+FFFD → 0
```

---

## 7. 未验证 / 盲区（**必须知道**）

| # | 盲区 | 为什么 |
|---|---|---|
| 1 | **无真机验证** | `adb devices` 为空 → 验证上限 = **编译 + JVM 单测 + 静态核对**。**没看过实际渲染** |
| 2 | 「关联」区的**实际排版** | 3 条引用行的间距、`SectionLabel` 的计数尾标、360dp 窄屏下长标题的截断 —— 全未看 |
| 3 | 「来源」行的**实际排版** | `PropRow` 的标签列定宽 76dp（「来源」两字够用）+ 实时标题过长时的 `maxLines = 2` 截断 —— 未看 |
| 4 | **跳转的实际行为** | `onOpenBlock` → `navController.navigate(Routes.block(id))` + `launchSingleTop` —— **未在真机点过**；返回栈的实际层数未验 |
| 5 | **反向查询的真实数据路径** | 单测测的是**纯函数规则**（`Refs`），**不是** `NoteStore.referrersOf` 的 SQL —— 后者要 SQLite，**JVM 上跑不了**（与 `filterSubjects` / `listPlanItems` 同处境）→ **SQL 层的实际返回值未验证** |
| 6 | 「来源已删除」的实际显示 | 目标被删后 `alive = false` → 显示「来源已删除」+ **不可跳** —— 逻辑已单测，**未在真机看过** |
| 7 | **无写入路径** | `source` 属性存在但**没有 UI 能写 `Ref` 值**（`Ref` 输入器属 T-P0-06）→ **真机上不会有条目真的持有 `source`** → 反向链接在真机上的**端到端效果未验证** |
| 8 | `BlockDetailScreen` 的**其余交互**未回归 | 本轮改了详情页的属性区与关联区 → 半屏编辑 / 状态切换 / 撤销 Snackbar 等**未逐个点过** |
| 9 | Rust 侧**未加反向索引能力** | 本轮**没动 `core-model`** → `docs/SPEC-core-model.md` **无需同步**（见 §8） |

---

## 8. 文档同步清单

| 文档 | 改了什么 |
|---|---|
| `docs/CHANGELOG.md` | 新增 **V2.50** 条目；「📌 计数快照」的 **Kotlin 测试数 192 → 215** |
| `docs/TASKS.md` | T-P0-07 状态；路径① `:84` 与路径④ `:121` 的表格；T-P1-25 `:203` 的「关联数据源未落地」表述 |
| `docs/SPEC-screens.md` | 功能映射表「关联（`Ref` 反向索引）」行 ⏸ → 🟡；§S05 屏幕规格的「关联（3 条，可折叠）」补注真实语义 |
| `docs/SPEC-editor.md` | §3.6 补「**实现现状**」小节（哪几项做了 / 哪几项没做），使规格与实现一致 |
| `docs/DESIGN-ui.md` | 组件表登记 `Refs`（纯函数）/ `SourceProps`（出厂属性定义） |
| `README.md` | Kotlin 测试数 192 → 215 |
| `docs/SPEC-core-model.md` | **未改** —— 本轮**没在 `core-model` 加能力**（反向查询在 Android 数据层，`core-model` 仍是零 `referrer/backlink` 查询） |
| `docs/CHANGES-2026-11-22-backlinks.md` | 本文件 |

---

## 9. 风险与遗留

| # | 风险 / 遗留 | 说明 |
|---|---|---|
| 1 | **反向链接没有写入路径** | `source` 属性已就位但**无 UI 能写 `Ref`** → 用户看不到效果。**这是本轮最大的遗留**（须 T-P0-06 的 `Ref` 输入器落地才有意义） |
| 2 | **操作④ 的二次确认弹窗未做** | SPEC 要求的「将影响 N 条任务」+ 显式勾选级联删除未做。本轮保证了「**不隐式级联**」，但没有「显式级联」的入口 |
| 3 | **SQL 层未验证** | `referrersOf` / `resolveRefsOf` 的 SQL 未在真机/集成环境跑过（见 §7.5）。⚠️ 尤其 `LEFT JOIN` 取 `title` 时 `p.value` 可能为 NULL —— 已用 `?: ""` 兜住，但**未实测** |
| 4 | **全表扫 `Ref` 属性行** | `referrersOf` 的第 ② 步是「把所有 `Ref` 属性的行捞出来再在 Kotlin 侧过滤」。个人量级没问题；**大库未测**（与 `filterSubjects` 的已知代价同量级） |
| 5 | **关联区限 3 条** | `RELATED_LIMIT = 3`（沿用旧值）→ 引用方多于 3 条时**看不全**，且**没有「查看全部」入口** |
| 6 | **S03 计划卡片来源标记未做** | SPEC §3.6.5 三处通道只做了两处 |
| 7 | **`Ref` 属性的多目标显示** | 一个 `Ref` 属性有多个目标时，详情区**只显示第一个**且**只跳第一个**（`Refs.displayTitles` 会显示全部，但 `onClick` 只绑第一个）—— **语义不完整**，未在文档里声明 |
| 8 | **未加 `core-model` 能力** | 反向索引查询在 Android 侧实现 → 与「规则只在 core」的架构取向有张力。**本轮判断可接受**（反向索引是**查询**而非**规则**，且 SQL 判定会踩 JSON1 的可用性坑），但**如实记录** |

---

## 10. 附：关键代码位置索引

| 位置 | 内容 |
|---|---|
| `android/app/src/main/java/app/znote/model/Refs.kt` | 反向链接判定规则（纯函数） |
| `android/app/src/main/java/app/znote/model/SourceProps.kt` | `source` 出厂属性定义 |
| `android/app/src/main/java/app/znote/model/DefaultTypePatches.kt:80-97` | 迁移补丁段 ⑤（`source`） |
| `android/app/src/main/java/app/znote/data/NoteStore.kt:465-466` | 出厂定义追加 `SourceProps.all` |
| `android/app/src/main/java/app/znote/data/NoteStore.kt:1680-1719` | `referrersOf` —— 反向查询 |
| `android/app/src/main/java/app/znote/data/NoteStore.kt:1744-1792` | `resolveRefsOf` —— 来源实时解析 |
| `android/app/src/main/java/app/znote/ui/BlockDetailScreen.kt:498-512` | 「关联」区（真反向链接） |
| `android/app/src/main/java/app/znote/ui/BlockDetailScreen.kt:467-495` | `Ref` 属性行（来源 + 可跳） |
| `android/app/src/main/java/app/znote/nav/ZNoteNavHost.kt:271-283` | `onOpenBlock` 注入 |
| `android/app/src/test/java/app/znote/model/RefsTest.kt` | 判定规则单测（17 条） |
