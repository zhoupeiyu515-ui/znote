# SPEC · core-model

> **状态**：v1.6，已实现核心类型与合并算法（见 `core-model/src/`）；**§3.6 / §3.7 / §11 为 v1.5–v1.6 新增规格，实现未落地**。
> **权威性**：本文件是 `core-model` 的实现依据。**改规格先改本文，再改代码。**
> **相关**：[DESIGN-decisions.md](DESIGN-decisions.md) 决策史 · [../CLAUDE.md](../CLAUDE.md) 硬性约束 · [PRODUCT-plan.md](PRODUCT-plan.md) 产品层规划

---

## 0. 三条设计原则

1. **存储层不认识业务概念**。表里没有 `kind` 枚举、没有 `status` 枚举。业务概念住在 `type_def` 里，是数据不是代码。
2. **定义是数据，行为是代码**。类型、字段、状态选项、图标、排序——改了同步即生效，不用发版。渲染交互永远在代码里。
3. **一切写入都是「对某属性的一个值」，带版本**。没有"更新卡片"这种整体操作。

---

## 1. 数据模型

### 1.1 命名空间

| ID 形式 | 用途 |
|---|---|
| `01J...`（ULID） | 普通内容块 |
| `type:todo` | 类型定义（也是块，走同一套同步机制） |
| `meta:schema` | vault 元数据（schema_version 等） |

**类型定义走普通块的存储路径**——这是「改一处设计其他设备自动同步」的实现基础：改类型定义 = 改几个属性 = 几条普通 oplog。

### 1.2 类型定义

```rust
/// 属性值：受控 JSON，不允许任意嵌套
///
/// 使用**显式 tag**（`{"t":"Text","v":"..."}`）而非 untagged：untagged 下
/// `Text(String)` 与 `Enum(String)` 在反序列化时无法区分，会静默把枚举值变成普通文本。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "t", content = "v")]
pub enum Value {
    Text(String),
    /// 数值。**必须是有限值**（见 §6 用例 20 / §7 INV-11）—— ✅ 已在
    /// `PropDef::validate` 中强制（`ValueError::NotFinite`）
    ///
    /// ⚠️ `NaN` / `±Infinity` 会被 serde_json **序列化成 `null`（不报错）**，
    /// 而 `null` 反序列化回 `f64` 会失败 → **该 op 写得出去、读不回来**（静默损坏）。
    /// 写入侧必须拒绝非有限值。
    Num(f64),
    Bool(bool),
    /// ISO8601 UTC
    Date(String),
    Tags(Vec<String>),
    Ref(Vec<BlockId>),
    Enum(String),
}

/// 枚举值的一个选项
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ValueOption {
    /// 实际存储的字面量
    pub value: String,
    /// 显示名
    pub label: String,
    pub color: Option<String>,
    /// 终态（如 done）→ 影响自动归档
    pub terminal: bool,
    pub order: i32,
}

/// 属性在 UI 上扮演的角色 —— 决定渲染方式
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum UiHint {
    Title,   // 卡片主标题
    Body,    // 正文块
    Badge,   // 右上角小胶囊（状态）
    Chip,    // 行内标签
    Row,     // 详情行
    Counter, // 数字计数器
    Hidden,  // 只存不显示
}

/// 谁有权写这个属性 —— 冲突避免的核心机制
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum Writer {
    /// 只有人（手机 / 编辑器）能写
    User,
    /// 只有 AI / 定时任务能写
    System,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum ValueType {
    Text, Num, Bool, Date, Tags, Ref, Enum,
}

/// 一个属性的定义
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct PropDef {
    pub key: String,
    pub label: String,
    pub value_type: ValueType,
    /// 非空即为枚举。**枚举属于属性，不属于类型**
    /// （todo.status 有枚举，habit.count 没有）
    pub values: Vec<ValueOption>,
    pub required: bool,
    pub writer: Writer,
    pub ui_hint: UiHint,
    pub default_value: Option<Value>,
    /// 密文前明文上限，防单条撑爆同步
    pub max_len: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SortSpec {
    pub primary: SortKey,
    pub fallback: Option<SortKey>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SortKey {
    pub prop: String,
    pub dir: Dir,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum Dir {
    Asc,
    Desc,
}

/// 一个类型的定义
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct TypeDef {
    pub type_id: TypeId,
    pub label: String,
    pub icon: Option<String>,
    pub props: Vec<PropDef>,
    /// 新建块时的默认属性值
    pub defaults: Vec<(String, Value)>,
    pub sort_spec: SortSpec,
    pub schema_version: u32,
}
```

#### 1.2.1 类型定义的存储形态（D22 · 打平成扁平 Property）

`TypeDef` **不作为一个整体值存储**。它被**打平**成一组扁平的 `Property`，
每条 Property 的 `key` 用路径语法寻址，`value` 只用 §1.2 已有的 7 个 `Value` 变体。

**为什么打平**（详见 [`DESIGN-decisions.md`](DESIGN-decisions.md) D22）：打平后 per-field LWW 才真正作用到类型定义上（§6 用例 11/12 从「文档成立」变成「实现成立」），且 **`Value` 枚举不变**——序列化格式稳定，不影响加密方案与未来密文结构。

**key 语法**：

```
<顶层字段>              label | icon | schema_version
sort/primary/<字段>     prop | dir
sort/fallback/<字段>    prop | dir                     （可缺省）
default/<prop_key>      该属性的默认值（Value）
prop/<prop_key>/<字段>  label | value_type | required | writer | ui_hint | max_len
prop/<prop_key>/default                              默认值（Value，可缺省）
prop/<prop_key>/values/<字面量>/<字段>  value | label | color | terminal | order
```

**取值映射**：

| 字段 | `Value` 变体 | 说明 |
|---|---|---|
| `label` / `icon` | `Text` | `icon` 缺失 = 无图标 |
| `schema_version` | `Num` | 整数值 |
| `sort/*/prop` | `Text` | 属性 key |
| `sort/*/dir` | `Text` | `"Asc"` / `"Desc"` |
| `default/<prop_key>` | 任意 | 类型默认属性值 |
| `prop/*/label` | `Text` | 显示名 |
| `prop/*/value_type` | `Text` | `"Text"`/`"Num"`/`"Bool"`/`"Date"`/`"Tags"`/`"Ref"`/`"Enum"` |
| `prop/*/required` | `Bool` | |
| `prop/*/writer` | `Text` | `"User"` / `"System"` |
| `prop/*/ui_hint` | `Text` | `"Title"`/`"Body"`/`"Badge"`/`"Chip"`/`"Row"`/`"Counter"`/`"Hidden"` |
| `prop/*/max_len` | `Num` | 字节上限 |
| `prop/*/values/*/value` | `Text` | 枚举字面量（**同时用于寻址**） |
| `prop/*/values/*/label` | `Text` | 显示名 |
| `prop/*/values/*/color` | `Text` | 可缺省 |
| `prop/*/values/*/terminal` | `Bool` | |
| `prop/*/values/*/order` | `Num` | |

**编解码规则**（纯函数，落在 `core-model/src/typedef.rs`）：

- **编码** `TypeDef → Vec<(String, Value)>`：按上表逐字段展开；`None` 字段不产出条目。
  **输出顺序是确定的**：`props` 按 key 排序、`values` 按枚举**字面量**排序、`defaults` 按 key 排序 → 相同输入永远得到相同字节序列（幂等同步的前提）。
- **解码** `Vec<(String, Value)> → TypeDef`：按 key 前缀归类后组装。
  - **未知 key 一律忽略**（向前兼容：新版本写的字段，旧客户端跳过，而不是整个 type_def 读不出来）。
  - **已知 key 的取值非法一律报错**（如 `value_type` 写成 `"Textt"`）。
  - 必填字段缺失 → 报错。
  - **枚举选项的顺序由业务字段 `order` 决定**（`order` 相同时按字面量兜底），不是字面量字典序——字面量字典序只用于编码时的确定性输出。
  - **枚举选项属于属性**：若某属性声明了枚举选项（`prop/*/values/*`），它的 `value_type` **必须是 `Enum`** —— 否则那些选项**永远无法被写入**（写入路径只接受 `Value::Enum`），定义自相矛盾 → 编解码与校验都要拒绝。
    > ⚠️ 这条规则是 V2.18 接 `core-bridge` 时**暴露出来的**：Android 侧的手写实现一直有这条校验，
    > 而 Rust 侧此前**根本没有** → 两侧行为不一致（Rust 更宽松）。已在 `core-model` 补齐
    > （`DefinitionError::EnumValuesWithoutEnumType`）。
- **缺省值**（这是**协议缺省**，不是业务规则）：`required`=`false`、`writer`=`User`、`ui_hint`=`Body`、`max_len`=无、`default`=无、`icon`=无、`sort/fallback`=无。

**两条必需的字符集约束**：

- **属性 key** 限定 `[A-Za-z0-9_-]+`，长度 1..64。属性 key 要进路径段，不能含 `/`。
- **枚举字面量**（`ValueOption.value`）限定 `[A-Za-z0-9_-]+`，长度 1..64。
  枚举选项用**字面量**寻址（`prop/status/values/done/...`）而非数组下标——
  插入或删除某个选项不会让后续项错位。`ValueOption.label`（显示名）仍是自由文本，不受此约束。

### 1.3 内容与属性

```rust
/// 内容块：不含业务字段
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Block {
    pub id: BlockId,
    pub type_id: TypeId,
    /// wall clock，仅用于显示
    pub created_at: i64,
    pub updated_at: i64,
    pub deleted: bool,
    /// 删除时间（wall clock，仅用于显示）
    pub deleted_at: i64,
    /// 删除的仲裁元信息（墓碑永不清理）
    pub deleted_lamport: u64,
    pub deleted_device: DeviceId,
    pub deleted_instance: String,
}

/// 一个属性的当前值
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Property {
    pub block_id: BlockId,
    pub key: String,
    pub value: Value,
    /// 合并仲裁用
    pub lamport: u64,
    pub device_id: DeviceId,
    /// 同设备多实例 tiebreak
    pub instance: String,
    /// wall clock，仅用于显示排序
    pub ts: i64,
}
```

### 1.4 示例：两个类型的定义（纯数据）

> 下面是**逻辑形态**（`TypeDef` 的内存表示，便于阅读）。
> **存储形态**按 §1.2.1 打平成扁平 Property——这两者不是一回事，别混。

```jsonc
// type:todo 的 props
[
  { "key": "body",  "label": "内容", "value_type": "Text", "ui_hint": "Title",
    "writer": "User", "required": true, "max_len": 8192 },
  { "key": "status","label": "状态", "value_type": "Enum", "ui_hint": "Badge",
    "writer": "User", "values": [
      {"value":"inbox","label":"收集箱","order":0},
      {"value":"open","label":"进行中","order":1},
      {"value":"done","label":"完成","terminal":true,"order":2}
    ]},
  { "key": "due",   "label": "截止", "value_type": "Date", "ui_hint": "Chip",
    "writer": "User" },
  { "key": "tags",  "label": "标签", "value_type": "Tags", "ui_hint": "Chip",
    "writer": "User" },
  { "key": "ai_tags","label": "AI标签","value_type": "Tags", "ui_hint": "Chip",
    "writer": "System" }
]

// type:habit 的 props
[
  { "key": "body",  "label": "习惯", "value_type": "Text", "ui_hint": "Title",
    "writer": "User", "required": true },
  { "key": "count", "label": "今日次数", "value_type": "Num", "ui_hint": "Counter",
    "writer": "User", "defaults": [[ "count", 0 ]] },
  { "key": "streak","label": "连续天数", "value_type": "Num", "ui_hint": "Badge",
    "writer": "System" }
]
```

**「加一种新用法」的完整成本**：插入 `type:habit` 的一块定义 + 属性定义 = **一批普通写入**（按 §1.2.1 打平成 N 条 `Property`），**零代码改动，零迁移，自动同步到所有设备**。

> 打平的代价：可能存在「一半新一半旧」的中间态（如 A 改了 `label`、B 改了某个 prop 的 `label`）。
> 这是 per-field 合并的固有代价，§6 用例 11 已承认「各自独立生效」。

---

## 2. 写入者分区（冲突的第一道防线）

`PropDef.writer` 决定谁能写哪个属性：

```
User   属性：body / status / due / tags      ← 只有人能写
System 属性：ai_tags / streak / summary_ts  ← 只有 AI 和定时任务能写
```

于是 **AI 整理永远不会覆盖用户写的内容**——不是靠冲突解决碰运气，而是靠权限分区从根上杜绝。

配套 UI 规则：`tags` 与 `ai_tags` 在卡片上合并显示，但 AI 的用虚线/淡色区分。用户可「转正」某个 AI 标签——一笔普通写入（写 `tags` + 删 `ai_tags` 中对应项）。

---

## 3. 时间与合并

### 3.1 两套时间，各司其职

| 字段 | 用途 | 能否回拨 |
|---|---|---|
| `lamport: u64` | 合并仲裁（正确性） | 不可能（逻辑时钟） |
| `ts: i64`（wall clock） | 显示排序「3 分钟前」 | 会，但无害 |

**Lamport clock 规则**：

```
本地写入:  counter = max(counter, 本地已存 op 的 max lamport) + 1
收到远端:  counter = max(counter, remote.lamport) + 1
```

⚠️ **counter 必须持久化，且重启后从本地已有 op 的最大值恢复**。归零会导致新写入被旧 op 压制——这类系统最经典的静默 bug。

### 3.2 仲裁比较器（D23 · 唯一权威定义）

```rust
/// 仲裁比较器：先 lamport，再 device_id，最后 instance。**不含墙钟。**
pub fn cmp_arbitration(a: &Property, b: &Property) -> Ordering {
    a.lamport
        .cmp(&b.lamport)
        .then(a.device_id.cmp(&b.device_id))
        .then(a.instance.cmp(&b.instance))
}
```

**客户端与中继必须用同一份规则**。中继是 TS/JS 实现：`lamport` 是 u64，
而 **JS Number 只能安全表示 2^53** → 中继侧必须用 `BigInt`，否则比较结果会错。

**为什么去掉墙钟 `ts`**：

| 理由 | 说明 |
|---|---|
| **中继能操纵它** | `value` 是密文（中继读不到），但 `ts` 是明文且**中继可改写** → 墙钟一旦参与仲裁，中继就能操纵胜负 |
| **墙钟会回拨** | 回拨后写入的值会输给先前的，违反「后写的赢」的直觉 |
| **lamport 已经保证「后写的赢」** | 同一实例 lamport 严格递增（INV-5）；收到远端后本地 lamport 必然更大 |

**代价**：两台设备 lamport 相等时，胜者由 `device_id` 字典序决定，而不是「谁更晚」。
lamport 相等意味着两设备看到了**相同的因果历史**，差异只在毫秒级 → 用户无感。

**全序前提**（即 INV-5）：同一 `(device_id, instance)` 的 lamport 严格递增且不复用。
在此前提下本比较器构成**严格全序**。

**异常路径的兜底**：仲裁元信息**完全相同**时（只可能来自同一来源的 lamport 复用，
即 INV-5 被破坏），比较器返回 `Equal`。此时合并仍必须给出**与参数顺序无关**的确定结果，
否则 INV-3 不成立 → 退到 `Value::total_cmp`（值的全序），并把 `ts` 归一到较小者。
**这条兜底不参与服务端仲裁**——中继看不到明文 `value`，无法比较它。

**注意**：`device_id` 必须是**等长随机串**（base32 定长），才能保证字典序等价于随机序。

### 3.3 删除 vs 编辑

删除用**墓碑**，且**永不物理清理**（个人数据量下墓碑成本可忽略，却能彻底避免「旧设备复活已删内容」）。

```
块被删除 ⟺ deleted=true + deleted_lamport/device/instance
```

#### 3.3.1 删除语义（v1.6 定案 · 读法 A'）

> **已定案**（2026-11-04，Zpy）。此前 §3.3 与 §7 INV-6 存在字面冲突，现已消解。

**核心区分：把「删除」与「复活」拆成两类事件。**

| 事件 | 谁产生 | 写什么 | 能否复活块 |
|---|---|---|---|
| **删除** | 用户点删除 | `deleted=true` + `deleted_lamport=L` | — |
| **普通编辑** | 用户改内容 | 只写属性，**完全不触碰 `Block.deleted`** | ❌ **不能** |
| **恢复（反删除）** | 用户点「恢复」 | `deleted=false` + `deleted_lamport=L'`（`L' > L`） | ✅ 能 |

**仲裁规则**：

```
块级删除状态由 (deleted_lamport, deleted_device, deleted_instance) 仲裁：
  比较大者胜 → 该端的 deleted 状态生效
  平手 → 保持先到的值（幂等）

⚠️ 属性写入**不参与**块级删除状态的仲裁 ——
   普通编辑在语义上是「修改内容」，不是「修改删除状态」。
```

**由此得到两条性质**：

| 性质 | 成立原因 |
|---|---|
| ✅ **INV-6 成立**：删除**永不被普通编辑自动复活** | 编辑不触碰 `Block.deleted` → 墓碑状态不受影响 |
| ✅ **撤销成立**：用户可显式恢复 | 恢复是一次**显式的状态写入**，`lamport` 更大 → 仲裁胜出 |

> **关键澄清**：INV-6 的原表述是「删除**永远不被自动复活**」。
> 「自动」= 普通编辑；**用户显式点「恢复」不是自动复活，是撤销操作**。
> 这两个词必须区分清楚，否则会得出"不可撤销"的错误结论。

**与旧规则（"大者胜 → 块消失 / 编辑保留"）的差别**：
旧规则下，一条**迟到的编辑**（更大的 lamport）能让已删除的块复活 —— 用户会看到
"我明明删了，它又回来了"。新规则下这不会发生；恢复只能由用户显式发起。

被覆盖掉的旧值**不会消失**——它进入客户端的**完整 oplog**（§3.4）与服务端的
`block_property_history`（§4.1），用于「这条被另一台设备改过」的提示和回滚。

### 3.4 客户端 oplog（D24 · 真相的另一半）

> 中继是「状态表 + 单一仲裁」（D13 / Profile A）。
> **客户端是完整 append-only oplog**——两者都是真相的组成部分，缺一不可。

客户端本地保留**每一次写入过的值**，包括被服务端 reject 的、被别的设备覆盖的。
它不是「只存被覆盖的旧值」，而是**全部写入历史**。

```
client_oplog
  id           INTEGER PRIMARY KEY   -- 单调递增，仅本地使用
  block_id     TEXT NOT NULL
  key          TEXT NOT NULL
  value        BLOB NOT NULL         -- 密文
  lamport      INTEGER NOT NULL
  device_id    TEXT NOT NULL
  instance     TEXT NOT NULL
  ts           INTEGER NOT NULL      -- 墙钟，仅显示用
  deleted      INTEGER NOT NULL DEFAULT 0   -- 0=写入, 1=墓碑
```

**这不改变中继架构**：中继仍是状态表 + 单一仲裁，`accepted` / `rejected` 协议不变。
oplog 是**客户端侧**的东西，也是中继之外的第二份真相。

**它解决什么**：

| 问题 | 只存「被覆盖的旧值」 | **完整 oplog** |
|---|---|---|
| 离线并发时客户端写的内容被覆盖 | 只在原设备上可见，换机即丢 | 一直在 oplog 里，**换机也能带走** |
| 中继被入侵删数据 | 客户端察觉不到 | 本地有完整真相，比对即知 |
| 冲突可见性 | 只有推送时被 reject 的才知道 | 每个版本都在，天然可见 |

**oplog 内容与中继载荷的关系**：oplog 的每一条都是一个 `Property`（或一条墓碑），
加密后的密文 + 明文元信息。**oplog 是密文存储** → 不破坏端到端加密边界。

#### 3.4.1 compaction（只增不减 → 必须折叠）

oplog 只增不减，所以必须有 compaction：把一串 op 折叠成
「当前状态快照 + 仍值得保留的历史」。

**保留规则**（对每个 `(block_id, key)`）：

1. **胜者**必须保留（按 §3.2 仲裁得出）
2. **每个其他 `device_id` 的最新版本**必须保留
   —— 理由：用户要裁决冲突时，只需看「各台设备最后都说了什么」。
   同一设备自己的更早版本没有同步层面的回滚价值（想看自己的编辑历史是另一个功能）。
3. **所有墓碑必须保留**（D14：墓碑永不清理）

**丢弃**：同一 `device_id` 的更早版本（被自己后续连续覆盖的中间过程）。

> 这是**启发式**，不是数学保证。若将来发现"需要保留某设备的更早版本"，
> 调整的是规则里的保留条件，不是架构。

**⚠️ 追加约束：只能丢「链首连续前缀」**（实现依据见 `SPEC-core-sync.md` §4.4）

op 的 `prev_hash` 是**签名覆盖**的（`SPEC-core-crypto.md` §3.6）→ 链一旦成立就改不了。
丢掉链**中间**的 op，后面 op 的 `prev_hash` 就指向一个不存在的 op → **验链断裂**
→ 用户看到「中继数据被篡改」的**假告警**（比没有告警更糟 —— 会训练用户忽略告警）。

因此追加两条：

4. **未被中继确认的 op 一律不丢** —— 还没推上去的本地记录，丢了就是丢数据
5. 折叠只沿着链首往前走，遇到**必须保留**的 op 就停 —— 被丢弃的是一段**连续前缀**，
   折叠点（= 该前缀最后一条 op 的签名哈希）记进本地状态，验链起点改用它 → 链仍自洽

> ✅ 这**不影响其他设备验链**：验链的对象是**中继发来的 op**（中继保留全量历史，D24），
> 不是本地 oplog。

#### 3.4.2 换机：旧设备直传 oplog

oplog **不经过中继**，由旧设备直接传给新设备。

- **传输通道**：蓝牙 / 局域网 / 二维码分片 / 任何端到端加密的信道
- **加密**：oplog 内容已是密文（value）+ 明文元信息 → 传输层再套一层通道加密
- **中继不参与** → 中继不持有历史 → **端到端加密边界不被突破**
- **新设备流程**：拿到 oplog → 重放出当前状态 → 再与中继同步（正常走 §4.2 流程）

**降级路径**：旧设备不可用（丢失 / 损坏）时，**无法直传** →
新设备只能从中继拉当前状态。结果是**当前状态正确、冲突历史丢失**。
这是可接受的降级，不是数据损坏。

> 与 D11「换机需人确认」一致：直传过程仍需用户在旧设备上**明确授权**
> （旧设备确认把 vault 与 oplog 交给这台新设备），不允许静默接管。

---

### 3.5 中继数据一致性检测（轻量方案）

D-24 给了客户端一份完整 oplog，于是**客户端有独立真相** → 中继删改数据可以被发现。
但"怎么发现"必须有具体机制，否则只是一句漂亮话。

**基础方案：周期性全量对账 + 自愈**（任何档位都要有 —— 它不依赖任何密码学）

```
1. 客户端定期（建议：每次同步后随机延迟一段时间，或每天一次）做一次**全量对账**：
   拉取中继当前状态 → 与本地 oplog 派生的当前状态**逐条比对**
2. 发现差异 → 向用户提示「中继的数据与本机不一致」，
   并提供动作：**用本地 oplog 重建中继**（把本地完整 oplog 重新推上去覆盖）
```

**主力方案：签名 hash chain**（✅ **T3 定档后升级为必做**，规格见 `SPEC-core-crypto.md` §3.6）

全量对账能发现，但代价是**每次都要全量拉**。签名链让**增量同步即可发现断链**：

| 方案 | 定位 | 发现延迟 |
|---|---|---|
| **签名 hash chain** | **T3 下的主力** —— 中继删改任何 op 都会断链 | 增量，秒级 |
| **全量对账 + 自愈** | **兜底** —— 覆盖链检测不到的异常（链被完整重写等） | 天级 |

| 仍不做的事 | 为什么 |
|---|---|
| **中继快照到独立凭证的 R2** | R2 与 DO 同属中继 → 同一威胁域 → 攻击者能同时删两处。除非 R2 用**独立凭证**且密钥不在中继手里，否则价值有限。属于"部署形态"问题，不是协议问题 |

**这套轻量方案能覆盖什么、不能覆盖什么**：

- ✅ 中继**删除**了数据 → **签名链断链**（增量发现）+ 全量对账兜底 → 自愈
- ✅ 中继**回滚**了某条到旧版本 → 链头与本地锚点不符 → 发现 → 自愈
- ⚠️ 中继**篡改**了 `lamport` 等元信息 → 客户端 **AEAD 认证失败**（AAD 绑定全部元信息，`SPEC-core-crypto.md` §2.3）→ 该条被拒 + 签名验不过（D25）→ 双保险
- ⚠️ 中继**完整重写某设备的整条链** → 该设备后续 op 的私钥在中继手里不存在 → 签名验不过 → 发现
- ❌ 中继**持续地、有针对性地**只改客户端不检查的部分 → 检测不到（但那需要客户端本地也被攻破，超出当前威胁模型）

### 3.6 属性级删除与撤销（v1.5 新增 · **v1.8 已落地**）

> **本节是产品层缺口回填，不是新决策**：它**不改变** D12 / D14 / D23 的任何原则，
> 只是把「删除用墓碑、墓碑永不清理、仲裁用同一套比较器」从**块级**延伸到**属性级**。
> 产品侧理由见 [`PRODUCT-plan.md`](PRODUCT-plan.md) §9-C3。
>
> **v1.8 落地落点**：`core-model` 的 `Property`（5 个墓碑字段）· `cmp_property`（属性级比较器）·
> `Property::to_tombstone` / `Property::revived`；Android 侧经 `core-bridge` 调用，
> **规则只有一份**（`CLAUDE.md` §3.2「Android 侧不得复制实现 core 的规则」）。

#### 3.6.1 为什么需要

D22 把类型定义打平成扁平 `Property` 之后，用户对类型定义的**正常操作是「增删属性」「增删枚举选项」**。
但 §1.3 的 `Property` **没有删除语义** → 这些操作在当前模型里**无法表达**。

同时，D14 的块级墓碑保证「删除永不被复活」，其代价是**误删 = 永久消失**（没有任何入口能看到已删内容）。

#### 3.6.2 模型增量

```rust
/// 一个属性的当前值
pub struct Property {
    pub block_id: BlockId,
    pub key: String,
    pub value: Value,
    /// 合并仲裁用
    pub lamport: u64,
    pub device_id: DeviceId,
    /// 同设备多实例 tiebreak
    pub instance: String,
    /// wall clock，仅用于显示排序
    pub ts: i64,
    /// 【v1.5 新增】属性级墓碑：该属性已删除，但块本身还在
    pub deleted: bool,
    /// 【v1.5 新增】属性级删除的仲裁元信息（与块级同构）
    pub deleted_lamport: u64,
    pub deleted_device: DeviceId,
    pub deleted_instance: String,
    /// 【v1.6 新增】属性级删除时间（wall clock，仅用于回收站可见期，不参与仲裁）
    pub deleted_at: i64,
}
```

**缺省**：`deleted` = `false`，其余三个删除元信息 = 0 / 空串 / 空串，`deleted_at` = 0。
**新写入的属性一律 `deleted = false`** —— 复活就是一次普通写入。

> `deleted_at` 与块级 `Block.deleted_at` 同义：**只用于显示与回收站可见期，不参与仲裁**
> （§3.2 的墙钟禁令只针对**仲裁**，不针对**展示**）。

#### 3.6.3 属性级「删除 vs 编辑」仲裁

与 §3.2 **同一套比较器**（**不含墙钟**）：

```
比较 (deleted_lamport, deleted_device, deleted_instance)
与   (prop.lamport, prop.device_id, prop.instance)
大者胜 → 属性从当前状态中消失 / 编辑保留
平手 → 删除不赢，编辑保留（结果与比较方向无关，是确定的）
```

实现上应复用 §3.2 的 `cmp_arbitration`，**不得**另写一套。

> **与块级规则的差异（必须理解，否则会实现错）**：
> - **属性级**：墓碑与"同属性的写入"是**同一层级**的东西 → 走 LWW → **再写一次即复活**。
> - **块级**：墓碑在 `Block` 上，属性写入**不触碰它** → **普通编辑不能复活块**（§3.3.1）。
>
> 层级不同，规则不同，这不是不一致，而是"删除的粒度决定了谁能撤销它"。

#### 3.6.4 与块级删除的关系

| 情形 | 语义 |
|---|---|
| 块被删除（§3.3） | 块整体消失，**其全部属性（含属性级墓碑）不再显示** |
| 仅属性被删除 | 只影响**单个 `(block_id, key)`**，块仍在，其余属性照常 |
| **块删除 vs 属性写入** | ✅ **已定案**（§3.3.1 读法 A'）：**服务端接受该属性写入，但不改变块的删除状态** —— 写入进入 oplog 与 `block_property_history`（供审计与恢复），但**块不复活**。用户要恢复必须**显式执行恢复操作** |

> ✅ **这条同时消解了 `HANDOFF.md` §3 步骤 0 记录的缺口**
> （「服务端伪代码缺『收到对已删除块的属性写入』分支」）：
> 接受写入 + 不复活块，两者不再冲突。
> 服务端仲裁分支应写成：
> ```
> if block_meta.deleted:
>     该属性写入 → accept（进 history），但不修改 block_meta.deleted
> ```

#### 3.6.5 撤销（Undo）

| 撤销对象 | 做法 | 落在哪套规则里 |
|---|---|---|
| **属性级删除** | **再写一次该属性**（`deleted=false`，新 `lamport`） | §3.6.3 的 LWW → 新值胜出 → 属性复活 |
| **块级删除** | **显式恢复事件**：写 `deleted=false` + 新的 `deleted_lamport`（更大） | §3.3.1 的块级状态仲裁 → 恢复胜出 |

> **关键**：块级撤销**不是**"再写一次属性"—— 那只会写属性，不会复活块。
> 必须是一次**显式的块级状态写入**（恢复按钮触发）。
> 属性值本身在墓碑期间**并未消失**（仍在 oplog 与服务端 `block_property` 表里），
> 因此恢复后内容自然回来，不需要重新上传。

> **产品侧结论**：墓碑机制让「误删可恢复」几乎免费 —— UI 只需一个「最近删除」列表
> （§3.7）+ 一个恢复按钮。**没有额外的数据搬运成本。**
> 并允许重新写入即可。**回收站的实现成本 ≈ 一个过滤视图。**

### 3.7 回收站（v1.6 新增 · **v1.8 已落地**）

> **产品需求来源**：Zpy 2026-11-04 ——
> 「删除一条记录可以保留三天数据，是不是可以加入一个最近删除功能」。
>
> **v1.8 落地落点**：可见期判定在 `core-model::trash`
> （`is_visible_in_trash` / `remaining_visibility_days`）→ Android 侧经 `core-bridge` 调用；
> **SQL 侧的过滤条件必须与之一致**（两侧漂移 = 「回收站里有 / 没有」的显示不一致）。

#### 3.7.1 关键设计：回收站是「墓碑的可见视图」，不是「物理保留期」

| 方案 | 含义 | 结论 |
|---|---|---|
| **A** | **回收站可见期 3 天**；超期后从列表淡出，但**数据与墓碑仍在、绝不物理删除** | ✅ **采纳** —— 完全兼容 D14 与分布式正确性 |
| **B** | 物理保留期 3 天；超期彻底抹掉数据（含中继与各设备） | ❌ **否决** —— 推翻 D14（墓碑永不清理），且会让「旧设备复活已删内容」重新成为可能 |

#### 3.7.2 规格

| 项 | 规则 |
|---|---|
| **可见期** | 默认 **3 天**；用户可调（1–30 天）；**这是本地设置，不参与同步**（各设备的可见期可以不同，不影响数据一致性） |
| **判定** | `deleted_at + 可见期 > now` → 该条目在回收站内 |
| **超期后** | **从回收站列表淡出，但墓碑与数据仍在**（D14 不变，**永不物理删除**） |
| **恢复** | 显式恢复事件（§3.3.1 / §3.6.5）→ 条目回到删除前的状态 |
| **恢复的数据来源** | 属性值**一直都在** oplog 与服务端 `block_property` 表里 → 恢复只是**状态翻转**，不搬运数据、零同步开销 |
| **属性级删除** | 同样进回收站，可见期**独立计时**（`Property.deleted_at`） |
| **回收站视图** | 一个预置 filter（§11.2）：`deleted == true AND deleted_at + 可见期 > now` |

#### 3.7.3 为什么超期不物理删除

1. **D14（墓碑永不清理）是分布式正确性的保证**，不是 UX 决策 ——
   物理清理会让「旧设备复活已删内容」重新成为可能，而那正是 D14 要消灭的问题。
2. **「保留」与「删除」是两个不同的需求**：
   - **误删恢复** → 回收站（3 天可见）✓ 已覆盖
   - **合规彻底删除**（数据必须真正不可恢复）→ **另一条通道**，见 §3.7.4
3. **存储成本可忽略**（个人量级：墓碑条数 = 历史删除数）。

#### 3.7.4 ⚠️ 已知缺口：合规彻底删除（**当前架构做不到**）

> **在「重度敏感数据」定位下，这个缺口必须如实记录，不回避。**

当前架构**无法**提供「彻底删除某条敏感数据且不可恢复」：

| 障碍 | 说明 |
|---|---|
| 墓碑不清理 | 数据仍在本地 oplog 与服务端 `block_property` / `block_property_history` |
| 附件独立存储 | R2 对象需独立清理（§11.4） |
| **T3 下无法保证"真的删干净"** | 中继可能被攻破 → 攻击者可保留已下载的副本；**任何"已删除"承诺在中继不可信时都不成立** |
| 与 D14 直接冲突 | 物理清理会破坏"旧设备不复活"的保证 |

**处置**：
- **v1 不实现**，也不在 UI 上承诺"彻底删除"这个能力。
- 用户如果需要真正的 purge 通道 → 列为 **v2 议题**（需重新评估 D14 + T3 下的可验证性）。
- **现阶段能做的替代**：把该条目**标记为敏感**（§0.2.3 的敏感数据模式）→ 不进 FTS 索引、不落明文缓存 → 缩小暴露面（但**不是**"已删除"）。

> **诚实结论**：Z-Note 提供的是「**加密 + 可发现 + 可恢复**」，**不是「可证明的合规删除」**。
> 若后者是硬需求，正确答案是选一个有合规认证的产品，而不是自己实现。

---

## 4. 中继：服务端仲裁

### 4.1 权威状态表（不是 append-only 日志）

```sql
-- 每个 (块, 属性) 一行，per-field LWW 的实体
CREATE TABLE block_property (
  block_id   TEXT NOT NULL,
  key        TEXT NOT NULL,
  value      BLOB NOT NULL,     -- 密文
  lamport    INTEGER NOT NULL,
  device_id  TEXT NOT NULL,
  instance   TEXT NOT NULL,
  ts         INTEGER NOT NULL,
  rev        INTEGER NOT NULL,  -- 全局单调，客户端拉取游标
  PRIMARY KEY (block_id, key)
);
CREATE INDEX idx_rev ON block_property(rev);

CREATE TABLE block_meta (
  block_id         TEXT PRIMARY KEY,
  type_id          TEXT NOT NULL,
  created_at       INTEGER NOT NULL,
  deleted          INTEGER NOT NULL DEFAULT 0,
  deleted_at       INTEGER NOT NULL DEFAULT 0,   -- 墙钟，仅显示用（D-23 后不参与仲裁）
  deleted_lamport  INTEGER NOT NULL DEFAULT 0,
  deleted_device   TEXT,
  deleted_instance TEXT,
  rev              INTEGER NOT NULL
);
CREATE INDEX idx_meta_rev ON block_meta(rev);

-- 被覆盖的值（D24）：每个 (块, 属性) 保留**最新的一条**被覆盖版本。
-- 目的：让「丢数据」变成「冲突可见」——换机后新设备也能看到另一个版本存在。
-- 表大小固定 = 属性数，不随冲突次数增长。
CREATE TABLE block_property_history (
  block_id   TEXT NOT NULL,
  key        TEXT NOT NULL,
  value      BLOB NOT NULL,     -- 密文
  lamport    INTEGER NOT NULL,
  device_id  TEXT NOT NULL,
  instance   TEXT NOT NULL,
  ts         INTEGER NOT NULL,
  rev        INTEGER NOT NULL,  -- 全局单调
  PRIMARY KEY (block_id, key)
);
CREATE INDEX idx_hist_rev ON block_property_history(rev);
```

> **⚠️ `rev` 必须来自同一个全局序列**：`block_property` / `block_property_history` /
> `block_meta` 三张表的 `rev` 由 **同一个 `next_rev()`** 分配（DO 里用一个 meta 表 +
> 事务实现）。否则 `GET /v1/changes?cursor=N` 的单一游标语义就不成立。
>
> **⚠️ `lamport` 是 u64，SQLite `INTEGER` 是 i64** → 上限 `i64::MAX`。
> 客户端必须拒绝超过该上限的 lamport（服务端也要再校验一次），否则写入会溢出。
> 中继侧（TS/JS）另需注意 **JS Number 只能安全表示 2^53** → 必须用 `BigInt`。

**状态表方案的额外好处**：不存在 log 膨胀，不需要 journal/checkpoint 压缩机制。日志只作为**可选的历史/审计表**，与同步主路径解耦。

### 4.2 同步 API

```
POST /v1/sync
{
  "vault_id": "...", "device_id": "...", "instance": "...",
  "cursor": 1234,
  "changes": [
    { "block_id":"01J...", "key":"body", "value":"<密文>",
      "lamport":501, "device_id":"...", "instance":"...", "ts":1730000000000 },
    { "block_id":"01J...", "key":"status", "value":"<密文>",
      "lamport":502, ... },
    { "block_id":"01J...", "deleted":true, "deleted_lamport":503, ... }
  ],
  "schema_version": 3
}

→ 200
{
  "cursor": 1502,
  "accepted":  [ { "block_id":"01J...","key":"body",
                   "lamport":501,"device_id":"...","instance":"..." }, ... ],
  "rejected":  [ { "block_id":"01J...","key":"status",
                   "lamport":503,"device_id":"...","instance":"...",
                   "reason":"stale","winner_lamport":507 } ],
  "changes":   [ ...来自其他设备的变更（密文）... ],
  "schema_status": "ok" | "update_required"
}
```

> ⚠️ **`accepted` / `rejected` 必须带仲裁元信息**（`lamport` / `device_id` / `instance`），
> **不能只给 `(block_id, key)`**。
> 理由：同一字段在一次推送批次里可能有**多个版本**（离线设备攒了 3 条改写）。
> 只给 `(block_id, key)` 的话客户端**分不清是哪一条被接受** → 只能标记第一条 →
> 其余永远标成「未确认」→ **每次同步都重推**（无限重推，打死中继），
> 且这些 op 永远进不了 compaction 的可丢弃集合（oplog 只增不减）。
> —— 该缺陷由 `core-sync/tests/sync_tests.rs` 的「同字段多版本一次推送」用例钉住。

服务端仲裁逻辑（DO 内单线程，天然串行）：

```
# ⚠️ 第一步永远是**验签**（D25 / SPEC-core-crypto.md §3.5），验签通过才进入仲裁
# 比较器 = §3.2 的 cmp_arbitration，**中继侧必须逐字节照抄**
for each incoming change:
    0. verify_signature(device_id, signature, payload)
         失败 → reject(bad_signature) / reject(unknown_device)   ← **在仲裁之前**
    1. existing = lookup(block_id, key)
    2. if existing is None                        → accept, rev = next_rev()
    3. else if incoming.cmp(existing) == Greater:
        → accept
        → **把 existing 挪进 block_property_history**（连同它的密文）
        → 覆盖 block_property, rev = next_rev()
    4. else if incoming.cmp(existing) == Equal    → **幂等**：保留先到的值，不覆盖
    5. else                                       → reject(stale)，并把 winner 的值回传
```

> **验签与仲裁的顺序不可交换**：先仲裁再验签，等于让**未经验证的 `lamport` 参与决定胜负**——
> 那正是 D-4 要堵的洞（中继改写 `lamport` → 全局写入冻结）。

> `Equal` 分支是**重传**场景（同一写入被提交两次）。中继保留先到的值即可——
> 客户端本来就持有同一个值，不覆盖就不会产生分歧。**中继无法比较密文**，
> 因此这条分支不能也不需要判断"两次的值是否相同"。

> **`accept` 时把 loser 挪进 history 是 D-24 的关键**：没有这一步，
> 服务端就是"只留赢家"——离线设备的并发写入被覆盖后，**除了被覆盖者自己的
> 客户端 oplog，无处可寻**。有了它，"丢数据"降级为"冲突可见"，
> 且**换机后新设备也能看到**（服务端持有）。

> ⚠️ **尚未定义：块级元数据的仲裁**。`block_meta` 表只有 `rev`（拉取游标），
> **没有 lamport / device_id / instance** → 服务端对块级写（如把一条笔记从
> `todo` 改成 `note`）**只能按到达顺序 last-write-wins**，两端并发时无规则。
> D-24 的仲裁规则只覆盖了**属性级**（`block_property`）。块级要么也补齐仲裁元信息，
> 要么明确"块级写不参与并发仲裁、由中继按到达顺序定"。**这一条留给 `core-sync` 阶段定。**

#### 4.2.1 ⚠️ op 的**形态判别位**（中继必须逐字节照抄）

一条 op 是「属性写」还是「**块级状态写入**（删除 / 恢复）」，判别位是 **`key` 是否为空**
—— **不是 `deleted` 布尔**。

| 形态 | 判据 | 仲裁元信息 | `deleted` 的值 |
|---|---|---|---|
| **属性写** | `key` **非空** | `(lamport, device_id, instance)` | `false` |
| **块级状态写入** | `key` **为空** | `(deleted_lamport, deleted_device, deleted_instance)` | 删除 = `true`；**恢复 = `false`** |

> ⚠️ **为什么不能靠 `deleted` 布尔判别**：**恢复事件的 `deleted` 是 `false`**，
> 但它同样是块级状态写入，同样用删除元信息三元组仲裁（§3.3.1）。
> 靠布尔判别会让恢复 op 走错分支 → 用它空的写入元信息去仲裁 →
> 三元组恒为 `(0, "", "")` → **永远排最前 → 恢复永远失效**。
>
> ⚠️ **中继侧（TS/JS）必须按 `key === ""` 判别形态，绝不按 `deleted` 布尔。**
> 且 `lamport` 是 u64 → **JS 必须用 `BigInt`**（`Number` 只安全到 2^53）。

**块级状态写入的仲裁规则**（与 §3.2 同源，中继逐字节照抄）：

```
块级状态由 (deleted_lamport, deleted_device, deleted_instance) 仲裁：
  比较大者胜 → 该端的 deleted 状态生效
  平手 → 保持先到的值（幂等）
```

⚠️ **属性写入不参与块级删除状态的仲裁** —— 普通编辑在语义上是「修改内容」，
不是「修改删除状态」。因此服务端对「已删除块上的属性写」应当：
**接受该写入（进 `block_property` 与 `block_property_history`），但不修改块的删除状态**。

`rejected` 这一项很关键：**客户端必须知道自己某个字段被别人的更新覆盖了**，否则本地显示会和服务端不一致。它收到 rejected 后用 winner 覆盖本地，并把本地旧值存进历史表。

### 4.3 拉取

```
GET /v1/changes?cursor=N  →  WHERE rev > N （block_property + block_meta 合并）
```

v1 直接全量拉（个人数据量 = 几万行 = 几百 KB，gzip 后更小），游标优化后置。

### 4.4 两个加密 Profile

| | Profile A（**当前采用**） | Profile B |
|---|---|---|
| 服务端仲裁 | ✅ per-field LWW | ❌ 无法比较（key 也加密了） |
| 中继可见 | 结构（有哪些块、哪些属性、时间线、设备数） | 几乎为零 |
| 收敛性 | **由服务端保证** | 依赖所有客户端拿到同一 op 集合 + 同一合并规则 |
| 代价 | 元数据泄露 | 每次要全量 log、客户端各自仲裁、快照/裁剪逻辑复杂 |

Profile A 的威胁模型：中继被入侵时，攻击者知道你有 300 条笔记、其中 12 条有 `due` 属性，但**读不到任何内容**。对个人自用可接受。

---

## 5. Schema 演进

```
meta:schema / version = 3
```

- 客户端启动时上报 `schema_version`
- 服务端记录每设备版本；发现不匹配 → 返回 `update_required`，**拒绝写入**（不兼容 schema 并存 = 静默数据损坏的主要来源）
- 迁移在客户端做：`fn migrate(from: u32, to: u32) -> Result<()>`，纯函数，必须有单测覆盖每一版
- 准入策略意味着**不需要服务端做 schema 迁移**，服务端只存和转发

---

## 6. 边界用例表（写测试的清单）

| # | 场景 | 期望行为 |
|---|---|---|
| 1 | 两设备同时改**不同**字段 | 两个字段都保留（per-field LWW） |
| 2 | 两设备同时改**同一**字段 | 大 lamport 胜；败方收 `rejected` + 冲突提示；旧值入历史 |
| 3 | A 删块 / B 同时编辑该块 | 块级删除状态**只由块级状态写入仲裁**，属性编辑**不参与**（§3.3.1 读法 A'）→ **块保持删除态**；该编辑**被接受**并进 oplog / `block_property_history`（§3.6.4）。与用例 15 同源 |
| 4 | 离线 3 天后重连 | 全部合并，无丢失；离线期间编辑若 lamport 更大则胜出 |
| 5 | 墙钟回拨 | 不影响合并正确性；显示排序可能异常，UI 需钳制 |
| 6 | 设备重启 | lamport 从本地 max+1 恢复，**不归零** |
| 7 | 同设备多实例 | `instance` 参与 tiebreak，结果确定 |
| 8 | 中继丢历史 | 状态表即当前状态，恢复不受影响（仅审计丢失） |
| 9 | 两客户端并发 push 同字段 | DO 串行仲裁，只有一个 accepted |
| 10 | 单属性值超长 | 超 `max_len` 拒绝写入并报错，不静默截断 |
| 11 | 类型定义被两设备同时改**不同**属性 | 各自独立生效（label 改了不影响 icon） |
| 12 | 类型定义被同时改**同一**属性 | LWW，另一方收 rejected |
| 13 | **属性级删除** vs 同属性编辑（并发） | 按属性级删除仲裁元信息比较，大者胜；平手 → 删除不赢（与 §3.3 同构，§3.6.3） |
| 14 | 属性被删后**重写该属性** | 新写入 `lamport` 更大 → **属性复活**（这是 Undo 的实现路径，§3.6.5） |
| 15 | **块已删除**，另一端提交**更大 lamport** 的属性写 | ✅ **接受写入但不复活块**（§3.6.4）；块保持删除态；该写入进 `block_property_history` 供审计与恢复。**不违反 INV-6** |
| 16 | filter 引用**不存在的** `prop_key` | **显式报错**，不静默忽略（§11.2.2） |
| 17 | 中文检索**2 字**词 | `trigram` 最小 3 字符 → 降级为 `LIKE '%query%'` **包含**匹配，仍应返回合理结果（§11.1.2） |
| 18 | 块已删除后，某端提交**恢复事件**（`deleted=false`，更大的 `deleted_lamport`） | ✅ 恢复胜出 → **块复活**；属性值一直在 oplog / 服务端 → 内容完整回来，**无需重新上传**（§3.3.1 / §3.6.5） |
| 19 | 已删除条目的**回收站可见期**判定 | `deleted_at + 可见期 > now` → 在回收站内；超期 → **从列表淡出但数据仍在**（D14 不变，§3.7.2） |
| 20 | 写入 `Value::Num(NaN)` 或 `±Infinity` | **拒绝写入并报错**（非有限值）。理由：serde_json 把 `NaN`/`Inf` 序列化为 `null`（**不报错**）→ 反序列化回 `f64` 失败 → **该 op 读不回来**（静默损坏，比直接报错更糟）。校验点：`ValueType::accepts` / 写入入口 |

> 用例 11/12 在 D22 打平后才**真正成立**：类型定义是普通 `Property` 的集合，
> per-field LWW 与 `rejected` 反馈对它与对普通块属性**完全同构**，不需要任何特判。
>
> 用例 13–19 随 v1.5 / v1.6 新增（§3.6 / §3.7 / §11）。
> 用例 #15 原本暴露的规格冲突（§3.3 与 INV-6）**已在 v1.6 定案消解**（§3.3.1 读法 A'）。
>
> **v1.8 落地状态**：
> - 用例 **13 / 14**（属性级删除与复活）→ ✅ **core-model 已实现**
>   （`cmp_property` / `Property::to_tombstone` / `Property::revived`）。
> - 用例 **15**（接受写入但不复活块）→ ✅ **core-model + core-sync 已实现**
>   （`apply_block_deletion` 只接受块级状态写入；`core-sync` 的 `apply_remote`
>   按 op 形态三路路由，属性写**进不了**块级状态表）。
> - 用例 **18**（恢复事件胜出）→ ✅ **core-model + core-sync 已实现**
>   （`create_restore_op` + 块级状态写入的大者胜规则）。
> - 用例 **19**（回收站可见期判定）→ ✅ **core-model 已实现**
>   （`core_model::trash::is_visible_in_trash` / `remaining_visibility_days`）；
>   Android 侧经 `core-bridge` 调用，**规则只有一份**。
> - ⚠️ **属性级墓碑的线上形态仍未定**（`key` 非空 + `deleted=true`）→ **阶段 C**
>   （需本文件 §4.2 补充 op 字段语义 + 中继改造）。
> - 用例 20 随 v1.7 新增（`Value::Num` 非有限值）→ ✅ **已实现**（V2.1）。

---

## 7. 不变量清单（可直接写成断言）

```
INV-1  任一属性上，全局不存在两个都被"接受"的值（中继唯一真相）
INV-2  合并是幂等的：merge(merge(a,b),c) == merge(a,merge(b,c))
INV-3  合并满足交换律：merge(a,b) == merge(b,a)
INV-4  合并满足结合律 → 收敛性（依赖 cmp 是全序）
INV-5  lamport 单调递增，跨设备收到后不倒退
INV-6  删除永远不被自动复活（墓碑存在期间，任何编辑都无法清除 deleted）
INV-7  System 属性永远不会被 User 写入路径修改（分区是编译期+运行期双重约束）
INV-8  中继存储中不含任何 Value 明文
INV-9  类型定义与其扁平存储可逆：decode(encode(t)) 语义等价于 t（编解码幂等、未知字段宽容）
INV-10 属性级删除与块级删除遵守同一套仲裁规则（§3.6.3）；Undo 复用既有 LWW 规则，不引入新分支
INV-11 `Value::Num` 永远是有限值（NaN / ±Infinity 一律拒绝写入）—— 否则该 op 序列化后读不回来
```

> ✅ **INV-3 / INV-4 的边界缺陷已修（D23）**：旧比较器 `cmp_prop` 在仲裁元信息全同时
> 返回 `Equal`，导致 `resolve(a,b) != resolve(b,a)`。现改为 `cmp_arbitration`
> + `Value::total_cmp` 兜底，**交换律在元数据全同的边界上依然成立**。
> 回归测试见 `core-model/tests/arbitration_tests.rs`（旧实现撞不到这个边界：
> `inv04` 的随机空间里 `ts` 几乎必然打破平局）。
>
> ✅ **INV-6 的措辞已定案（v1.6，§3.3.1 读法 A'）**：
>
> - **原表述成立且精确**：墓碑存在期间，**普通编辑无法清除 `deleted`** ——
>   因为普通编辑**完全不触碰 `Block.deleted`**，它只写属性。
> - **「自动」的准确含义** = **普通编辑**；**用户显式点「恢复」不是自动复活，是撤销操作**
>   （写一次显式的块级状态变更，`deleted_lamport` 更大 → 仲裁胜出）。
> - 曾经的读法 B（删除与编辑按同一比较器平等仲裁 → 迟到的编辑能让块复活）**已否决**：
>   它会让用户看到「我明明删了，它又回来了」。
>
> **属性级**的规则不同但同样精确：属性墓碑与「同属性的写入」是**同一层级** →
> 走 LWW → **再写一次即复活**（§3.6.3 / §3.6.5）。
>
> 边界用例 #15 的期望行为见 §6。

---

## 8. 落地顺序

```
core-model   （本规格的 Rust 类型 + merge + cmp + migrate）  ← 无 IO，可纯单测
core-crypto  （HKDF 派生、ChaCha20-Poly1305、opid 签名）
core-sync    （oplog 客户端 / 中继协议 / DO 存储实现）
core-cli     （驱动器 + 测试夹具）
```

`core-model` 是纯函数层，**不碰 IO、不碰网络、不碰 Android**——所以可以先写完并跑通 §6 的 19 个用例 + §7 的 10 条不变量，再往上叠。

---

## 9. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| v1 | 2026-11-04 | 初版。含一处重要修正：服务端**可以**做 per-field 仲裁（只需比较明文元数据 lamport/device/instance，不需要解密 value）——推翻了早期"服务端无法合并"的结论，架构从「客户端各自合并」改为「服务端单一仲裁点」 |
| v1.1 | 2026-11-04 | 与 `core-model` 实现对齐：`Value` 改为显式 tag 序列化；`Block` 增加 `deleted_at`；补入 §10 实现现状 |
| v1.2 | 2026-11-04 | **D22 定案**：类型定义改**打平成扁平 `Property`**（新增 §1.2.1），`Value` 枚举不变；§1.4 成本表述修正为「一批普通写入」；§6 用例 11/12 澄清为「打平后才真正成立」。同时记录 D-2 / D-3 / D-4 三个待决实现级决策（见 `HANDOFF.md` §3 步骤 0） |
| v1.3 | 2026-11-04 | **D23 定案**：`cmp_prop` → `cmp_arbitration`，**墙钟 `ts` 退出仲裁**（§3.2 / §3.3 / §4.2 同步）；新增 `Value::total_cmp` 作异常路径的全序兜底；§7 记录 INV-3 / INV-4 的边界缺陷已修。另新增 `TypeDef::validate` 与 `DefinitionError`、`type_id_from_block_id` / `block_id_for_type` |
| v1.4 | 2026-11-04 | **D24 定案**：新增 §3.4「客户端 oplog」（完整 append-only oplog + compaction 保留规则 + 换机旧设备直传）；§3.3 末尾改写（被覆盖的旧值不再只进本地历史表）；§4.1 加 `block_property_history` 表、`block_meta` 补 `deleted_at` 列，并警示 `rev` 必须同源序列、`lamport` 受 i64 上界约束；§4.2 仲裁伪代码加「accept 时把 loser 挪进 history」分支 |
| v1.5 | 2026-11-04 | **产品层缺口回填**（不改任何已定决策）：新增 **§3.6 属性级删除与撤销**（`Property` 增 `deleted` + 删除仲裁元信息；属性级删除 vs 编辑复用 §3.2 同一比较器；Undo 落在既有 LWW 规则内，无需新分支）；新增 **§11 产品层规格扩展** —— §11.1 全文检索（FTS5 **trigram** 分词器，中文必需）、§11.2 视图与 filter（声明式 filter 表达式 + 5 个预置视图）、§11.3 循环任务（**不新增 `Value` 变体**，用 `Text` 属性承载 RRULE）、§11.4 附件（元数据与内容分离，内容用 `k_data` 加密走 R2）。**全部标注「实现未落地」**；产品侧优先级见 `PRODUCT-plan.md` |
| v1.6 | 2026-11-04 | **删除语义定案 + 回收站**：§3.3 拆出 **§3.3.1 读法 A'** —— 删除（墓碑）**绝对生效**，普通编辑**不触碰 `Block.deleted`** → **INV-6 精确成立**；恢复是**用户显式的块级状态写入**（`deleted=false` + 更大 `deleted_lamport`）→ 撤销成立。**消解了 §3.3 与 INV-6 的既有字面冲突**。新增 **§3.7 回收站**：可见期默认 **3 天**，**是墓碑的可见视图而非物理保留期**（D14 不变，超期只淡出不删除）；§3.6.2 的 `Property` 增 `deleted_at`；§3.6.4 的「块删除 vs 属性写入」定案为**接受写入但不复活块**；边界用例 17→**19 例**（新增 #18 恢复事件、#19 回收站可见期）；§3.5 的一致性检测改为**签名链为主 + 全量对账兜底**（T3 定档连带）。**§3.6 / §3.7 / #15 / #18 / #19 全部未实现** |
| **v1.7** | 2026-11-05 | **补 `Value::Num` 的非有限值约束，并已实现**。新增：§1.2 `Value::Num` 加"必须是有限值"的文档约束；§6 边界用例新增 **#20**（写入 `NaN`/`±Inf` → 拒绝）；§7 新增 **INV-11**。**发现依据**：写 [`SPEC-editor.md`](SPEC-editor.md) 时需要定义"清空数值型属性"的语义 → 追查发现 serde_json 把 `NaN`/`Infinity` **序列化成 `null`（不报错）**，而 `null` 反序列化回 `f64` 会失败 → **该 op 写得出去、读不回来**（静默损坏，比直接报错更糟）。**实现**：`core-model/src/types.rs` 新增 `Value::is_finite()` + `ValueError::NotFinite`，`PropDef::validate` 在类型匹配后拦截非有限值 → **写入路径（`check_write`）与定义路径（默认值校验）双双覆盖**。**测试**：`core-model/tests/definition_tests.rs` 新增 5 条（含「禁用校验即失败」的反向验证 + 「serde_json 把 NaN 写成 null」的成因钉桩）。**代码改动仅限 `core-model` 的类型与校验层，未触碰合并 / 仲裁 / 加密**。测试 94 → **99 全绿**，clippy 干净 |
| **v1.9** | **2026-12-22** | **§11.1.2 补第 6 条「结果排序」**：FTS 可用按相关度（`rank`）；降级 LIKE 按 `updated_at DESC`（不得按块 ID 升序 = 最早在前）；命中达到 `limit` 时 UI 写明「仅前 N 条」（配合 `SPEC-screens.md` S04 读取上限行 / V2.85）。 |

---

## 10. 实现现状与代码映射

> 本节记录**代码与规格的对应关系及差异**，改动规格时须同步本节。

| 规格位置 | 代码位置 | 状态 |
|---|---|---|
| §1.2 类型定义 | `core-model/src/types.rs` | ✅ 已落地 |
| §1.2.1 类型定义的扁平存储形态 | `core-model/src/typedef.rs` | ✅ 已落地（`encode_type_def` / `decode_type_def` 纯函数 + 标识符约束 + 协议缺省） |
| §3.4 客户端 oplog | `core-sync`（未开始）+ Android 本地库 | ⬜ **未实现**：oplog 存储、compaction、换机直传均属传输层 / 平台层 |
| §1.3 Block / Property | `core-model/src/types.rs` | ✅ 已落地（`Block` 额外有 `deleted_at`） |
| §2 写入者分区 | `types.rs` → `TypeDef::check_write` | ✅ 已落地（`WriterViolation` 错误） |
| §3.1 Lamport | `merge.rs` → `LamportClock` | ✅ 已落地（方法名 `next_lamport`） |
| §3.2 仲裁比较器 | `merge.rs` → `cmp_arbitration` | ✅ 已落地（D23：不含墙钟；异常路径用 `Value::total_cmp` 兜底） |
| §3.3 删除 vs 编辑 | `merge.rs` → `cmp_deletion_vs_prop` / `deletion_wins` | ✅ 已落地 |
| §4.4 Profile A | `merge.rs` → `merge_maps`（客户端侧） | ⚠️ **服务端仲裁尚未实现**，在 `core-sync` + `relay` |
| §6 边界用例 | `core-model/tests/merge_tests.rs`、`tests/typedef_tests.rs`、`tests/definition_tests.rs` | 🟡 20 例中 **15 例已覆盖**；#8（中继丢历史）、#9（并发 push）属传输层，留待 `core-sync`；#13–19（v1.5 / v1.6 新增）**全部未实现**；**#20（v1.7 新增，`Value::Num` 非有限值）✅ 已实现** |
| §7 不变量 | `core-model/tests/merge_tests.rs`、`tests/typedef_tests.rs`、`tests/arbitration_tests.rs` | 🟡 **11 条中 9 条已覆盖**；INV-1（中继唯一真相）、INV-8（存储不含明文）需 `core-sync` / `relay` 层覆盖。INV-3 / INV-4 的边界缺陷已修（D23）。**INV-10（v1.5 新增）未实现**；**INV-11（v1.7 新增）✅ 已实现**；**INV-6 措辞已定案（v1.6 §3.3.1），但读法 A' 的实现未落地** |
| **`Value::Num` 有限值校验**（§1.2 / 用例 20 / INV-11） | `core-model/src/types.rs` → `Value::is_finite` + `PropDef::validate` + `ValueError::NotFinite` | ✅ **已落地**（v1.7）：写入路径（`TypeDef::check_write`）与定义路径（`TypeDef::validate` 的默认值检查）**均拒绝** `NaN` / `±Infinity`；`core-model/tests/definition_tests.rs` 5 条测试覆盖，含「禁用校验即失败」的反向验证 |
| **§3.6 属性级删除与撤销** | 待落 `core-model/src/types.rs` + `merge.rs` | ⬜ **未实现**（v1.5 / v1.6）：`Property` 增 `deleted` + 3 个删除仲裁字段 + `deleted_at`；需新增属性级删除仲裁分支 + 回归测试 |
| **§3.3.1 块级删除语义（读法 A'）** | 待落 `core-model/src/types.rs` + `merge.rs` | ⬜ **未实现**（v1.6）：普通编辑**不触碰 `Block.deleted`**；恢复为显式块级状态写入。**现有 `deletion_wins` / `cmp_deletion_vs_prop` 的语义需按读法 A' 重审** |
| **§11.1 全文检索** | 待落 Android 层（FTS5） | ⬜ **未实现**（v1.5 新增）：纯本地能力，不进 `core-model` |
| **§11.2 视图与 filter** | 待落 `core-model`（纯函数） | ⬜ **未实现**（v1.5 新增）：filter 表达式解析与求值是纯函数，**应落在 `core-model`** 以便单测 |
| **§11.3 循环任务** | 待落 `core-model`（RRULE 展开为纯函数） | ⬜ **未实现**（v1.5 新增）：展开逻辑是纯函数，可落 `core-model`；触发时机在 Android 层 |
| **§11.4 附件** | 待落 Android 层 + `relay` | ⬜ **未实现**（v1.5 新增）：本地表 + R2 通道 + 中继侧垃圾回收 |

### 与草案的差异

1. **`Value` 序列化改为显式 tag**（`{"t":"Text","v":"..."}`）。
   原草案的 `untagged` 有缺陷：`Text(String)` 与 `Enum(String)` 在反序列化时无法区分，
   枚举值会被静默还原成普通文本，进而绕过 `PropDef::validate` 的枚举取值检查。
2. **`Block` 增加 `deleted_at`**。删除仲裁需要删除事件的墙钟时间做 tiebreak，
   复用 `updated_at` 会把「内容最后修改时间」和「删除时间」混为一谈。
3. **`LamportClock::next` 改名 `next_lamport`**。避免与 `Iterator::next` 混淆
   （`clippy::should_implement_trait` 会拦）。
4. **`resolve_all` 返回 `Option<&Property>`** 而非 `Option<Property>`，避免多余克隆。
5. **新增 `PropDef::validate` / `TypeDef::check_write`**：把「类型匹配、枚举取值、
   长度上限、写入者分区」四类校验集中在一处，是 INV-7 的运行时执行点。
6. **类型定义打平成扁平 `Property`**（D22，见 §1.2.1）：`Value` 枚举**不变**；
   新增 `core-model/src/typedef.rs` 提供 `encode_type_def` / `decode_type_def` 两个纯函数。
   随之新增两条标识符字符集约束（属性 key、枚举字面量限定 `[A-Za-z0-9_-]+`，长度 1..64）。
   配套在 `types.rs` 增加 `is_valid_identifier` 与 `ValueType` / `UiHint` / `Writer` / `Dir`
   的字面量解析（`from_literal`）。
7. **`ValueOption` 顺序由 `order` 决定**：解码后枚举选项按 `(order, 字面量)` 排序，
   不是字面量字典序。字面量字典序只用于**编码**时的确定性输出（幂等同步的前提）。
8. **仲裁比较器改名并去墙钟**（D23）：`cmp_prop` → `cmp_arbitration`，
   比较 `(lamport, device_id, instance)`，**移除 `ts`**。
   配套新增 `Value::total_cmp`（值的确定全序），仅在仲裁元信息全同时兜底，
   保证 `resolve(a,b) == resolve(b,a)`（INV-3 在该边界成立）。
   `cmp_deletion_vs_prop` 同步移除 `deleted_at` / `prop.ts`。
9. **新增 `TypeDef::validate`**（`DefinitionError`）：类型定义自洽性的**唯一**校验入口——
   属性 key 合法且不重复、枚举字面量合法且不重复、默认值符合属性类型、
   `defaults` 引用的是已声明的属性。编解码两端共用这套规则。
   另新增 `type_id_from_block_id` / `block_id_for_type`，把 `type:<id>` 命名空间规则
   收在一个地方。

### 尚未实现（明确不在 core-model 范围）

- `migrate(from, to)` 的 schema 迁移函数（等第一批类型定义稳定后再写，避免白写）
- 加密与签名（`core-crypto`）
- 中继仲裁与协议（`core-sync` + `relay`）
- **客户端 oplog 与 compaction**（§3.4，`core-sync` + Android 层）
- 本地持久化（Android 层 SQLite；`core-*` 不碰 IO）
- **属性级删除与撤销**（§3.6，v1.5 新增）
- **块级删除语义（读法 A'）与回收站**（§3.3.1 / §3.7，v1.6 新增）
- **检索 / 视图 / 循环任务 / 附件**（§11，v1.5 新增）

---

## 11. 产品层规格扩展（v1.5 新增 · **实现未落地**）

> **本节是产品层缺口回填，不是新决策。** 它不改变 D1–D25 的任何原则，
> 只补上「产品要成立、但规格里从未定义过」的四块：**检索、视图、循环任务、附件**。
> 背景与优先级见 [`PRODUCT-plan.md`](PRODUCT-plan.md) §4.2 / §7.2。

### 11.1 全文检索

#### 11.1.1 为什么必须有

原始痛点 #2 是「**记下来找不到**」。当前规格给出的解法是「分类」，但**分类 ≠ 检索**：

- 分类解决的是「按维度找」（按类型、按标签），
- 检索解决的是「**按内容找**」（"上次群里那个链接"、"那个 UE 材质的参数"）。

记到 2000 条量级后，**分类再准也找不回一条内容里出现过某个词的记录**。
且检索是**唯一**能在不依赖 AI 分类质量的前提下兑现痛点 #2 的手段。

#### 11.1.2 规格

**索引范围**（只索引「用户会拿来搜」的字段）：

| 内容 | 来源 |
|---|---|
| 正文 | `ui_hint = Body` 的 `Text` 属性 |
| 标题 | `ui_hint = Title` 的 `Text` 属性 |
| 标签 | `Tags` 属性的**元素**（不是整个数组） |
| 类型名 | 该块所属 `TypeDef.label` |
| **枚举的显示名** | `Enum` 属性取 `ValueOption.label`（**v1.8 新增**） |

> **不索引**：`Num` / `Bool` / `Date` / `Ref` 的值 —— 它们由**视图 filter**（§11.2）表达，
> 不需要全文索引。**索引里出现的都是用户写出来的自然语言。**
>
> ### 为什么 `Enum` 要索引「显示名」而不是「存储值」（v1.8 · 2026-11-15）
>
> 枚举的**存储值是 literal**（`open` / `inbox` / `done`），而**界面上显示的是 label**
> （「进行中」/「收集箱」/「已完成」）。只索引 literal 时，用户照着界面上的词
> 搜「进行中」→ **一条都搜不到**。而状态是**每一条待办都有**的属性 →
> 这不是边缘情况，是主力检索路径上的洞。
>
> **实现口径**：`reindex` 对 `Value.Enum` 先查所属 `PropDef.values` 里
> `value == literal` 的 `ValueOption`，取 `label` 入索引；**literal 同时保留**
> （兼容「知道内部值直接搜英文」）。`Num`/`Bool`/`Date`/`Ref` **仍然不索引**
> —— 它们没有「用户看得见却在索引里没有」的问题。
>
> ⚠️ **改了索引内容 = 必须 bump 索引版本号**（Android 侧
> `ZNoteDb.SEARCH_INDEX_VERSION`）→ 否则老库「索引行数没变」不会重建，
> 新规则对老用户不生效。版本表见 `ZNoteDb.CREATE_SEARCH_META`。
>
> **仍然不索引「派生状态」**：「已逾期」不是一个存储值，而是
> `due < today AND status != done` 的**派生条件** → 用**预置视图**（§11.2.2 的
> `overdue`）表达，**不要**指望全文检索命中它。

**实现约束**：

1. **必须用 SQLite FTS5 的 `trigram` 分词器**，不能用默认的 `unicode61`。
   `unicode61` 按空白切词 → **中文整句会变成一个 token，检索等于失效**；
   `trigram` 按 3 字符滑窗切分，支持中文子串匹配。
   > ⚠️ **平台门槛（v1.7 修正）**：trigram tokenizer 由 SQLite **3.34.0** 引入，而 AOSP 的系统 SQLite 是
   > **Android 12 / 13（API 31/32）= 3.32a（无 trigram）**、**Android 14（API 33）= 3.39.2（有 trigram）**。
   > 来源：`external/sqlite` 的 `README.version`（android12-release / android13-release 分支均为 3.32a）。
   > **不能在建库时无条件建 trigram 虚表** —— 在 Android 12/13 上会抛
   > `SQLiteException: fts5: no such tokenizer: trigram`，而 `onCreate` 位于建库事务内，
   > 异常外抛 = **整库回滚 + 进程崩溃**。
   > **要求**：运行期探测 trigram 可用性；不可用时**降级为 `LIKE` 包含匹配**
   > （扫 `body` + `tags`），检索能力保留，只是没有 FTS 索引加速。
   >
   > ⚠️ `trigram` 的最小匹配长度是 3 字符 → **单字与双字查询（如"钱""会议"）会命中不了**。
   > 缓解：检索层对 <3 字符的查询降级为 `LIKE` 匹配。
2. **FTS 表与业务表解耦**（外部内容表 + 应用层维护），**不要**在 `block_property` 上直接建 FTS：
   EAV 结构里 `value` 列混着枚举值、内部字段，直接建索引会把噪声也索引进去。

   ```
   CREATE VIRTUAL TABLE block_fts USING fts5(
       body,
       block_id UNINDEXED,
       tokenize = 'trigram'
   );
   ```
3. **索引维护在应用层**：写入属性时判断该 `(block_id, key)` 是否属于索引范围 → 是则 upsert `block_fts`；
   属性被删（§3.6）→ 从 `block_fts` 删除。
4. **索引与密文的关系**：`block_fts` 存在**本地** SQLCipher 加密库内 → 索引页同样被加密。
   中继侧**不需要检索**（只见密文）→ 无冲突。
5. **性能目标**：1 万块 / 10 万属性量级，检索 p95 **< 100ms**（`PRODUCT-plan.md` §7.2 退出判据）。
6. **结果排序**：FTS 可用时按相关度（`rank`）；降级 LIKE 路径按 **`updated_at DESC`**（最近更新的在前）——
   **不得**按块 ID 升序（ULID 升序 = 最早命中的排在最前，用户搜到的永远是旧结果）。
   命中数达到 `limit` 时 UI 必须写明「仅前 N 条」（`SPEC-screens.md` S04）。

#### 11.1.3 明确不做

- ❌ 语义检索 / 向量检索（等 AI 阶段，且不作为主路径）
- ❌ 跨设备全文检索（检索是**纯本地**能力，不走中继）
- ❌ 拼音搜索（可作为后续增强，不进 v1）

### 11.2 视图与 filter

#### 11.2.1 现状缺口

`TypeDef.sort_spec` 只定义**排序**，没有**过滤** → 当前只能"按类型分视图"，
无法回答"**本周到期有哪些**"。而后者是待办类工具的核心动作。

#### 11.2.2 规格

**视图 = 声明式查询**，不是硬编码视图，也不是"智能列表"的魔法。

**Filter 表达式**（最小可用集）：

```
filter      := or_expr
or_expr     := and_expr ( "OR" and_expr )*
and_expr    := not_expr ( "AND" not_expr )*
not_expr    := [ "NOT" ] atom
atom        := "(" filter ")"
             | prop_condition
             | has_prop
prop_condition := <prop_key> <op> <literal>
has_prop        := "has" <prop_key>
op          := "=" | "!=" | "<" | "<=" | ">" | ">="
```

**约束**：

- **filter 只能作用于显式建模的属性**，**不能搜正文**
  （`RESEARCH-competitors.md` §1 已记录这条竞品教训：Todoist 的 filter 读不到 comment 文本
  → **分类维度必须显式建模，不能靠正文**）。
- filter 引用的 `prop_key` 必须在**当前可见的类型定义**里存在 → 否则解析失败（显式报错，不静默忽略）。
- **filter 是纯函数**，落在 `core-model`（无 IO）→ 可单测。

**v1 预置视图**（本质是预置 filter，不是硬编码分支）：

> ⚠️ **V2.28 统一了此前两处互相矛盾的清单** —— 本表与 [`SPEC-screens.md`](SPEC-screens.md) S04
> 原本各列一套（core-model 有「今天/即将到期/无日期/已完成」而 screens 没有，
> screens 有「收集箱/最近/按类型/本周到期/已逾期」而 core-model 没有）。
> **以本表为准**（它是 filter 表达式，sides 那张是 UI 清单）。

| 视图 | filter | 备注 |
|---|---|---|
| **收集箱** | `status == inbox` | 首屏默认视图 |
| **今天** | `has due AND due <= today AND status != done` | |
| **本周到期** | `has due AND due >= week_start AND due <= week_end AND status != done` | **V2.124：现实中的自然周**（`week_start` = 本周一、`week_end` = 本周日 · 周一为一周开始）—— 含本周已过去的日期与今天；**不是**滚动 7 天（原 `due > today AND due <= today + 7d` 会把下周一算进来）。例：2026-12-24（周四）→ 12-21 ~ 12-27，**12-28 不再命中** |
| **已逾期** | `has due AND due < today AND status != done` | ⚠️ 显示**全部**逾期条目；C-6 的 7 天阈值只管「是否还主动通知」 |
| **无日期** | `NOT has due AND status != done` | |
| **已完成** | `status == done` | |
| **按类型** | `type == <type_id>` | `type` 是**伪属性**（映射到块的 `type_id`） |
| **最近** | —— | ⚠️ **不是 filter** —— 它是「按 `updated_at` 倒序取 N 条」的时间窗视图，没有条件可比 |

> **设计意图**：预置视图是**用户可编辑的 filter 的实例**。用户改一个预置视图 → 它变成用户自己的视图，
> 底层仍是同一条 filter 表达式 → **不为视图写第二套查询逻辑**。

**伪属性**（可用于 filter，但不是块上的属性）：

| 伪属性 | 映射到 | 说明 |
|---|---|---|
| `type` | `Block.type_id` | 让「按类型」成为普通 filter，无需特殊分支 |

**文法补充**（V2.28 澄清，原文法未定义 token 分隔）：

- `has_prop := "has" <prop_key>` —— `has` 与 key 之间**至少一个空白**。
- `NOT has <prop_key>` 是合法的 `not_expr`（`not_expr` 可包 `has_prop`）→ 「无日期」视图即用此写法。
- 字面量：`"双引号字符串"`（支持 `"` 转义）· 数字（整数或小数）· `true` / `false`。
- **相对日期基准**（求值时按「今天」算，可带 `+N d` 偏移）：
  `today`（今天）· **`week_start`（今天所在自然周的周一）** · **`week_end`（同一自然周的周日）**
  —— 自然周**周一开始**；星期由儒略日序数算出（**仍不引日期库**，`core-model` 是纯逻辑层）。
  它们也能写在左值位置（`week_start <= due` 等价 `due >= week_start`，算子随之反向）。
- **比较的类型由属性的 `value_type` 决定** —— `Num` 属性与字符串字面量比较 → **解析期报错**
  （不静默返回 false，那会让用户以为「没匹配」而不是「写错了」）。

**§11.2 落地状态（V2.28）**：✅ filter 表达式**解析与求值**已落地（`core-model::filter`，纯函数、无 IO、可单测）；
⬜ **用户自定义视图的编辑 UI** 未做（阶段 B 后续批次）。

### 11.3 循环任务与提醒

#### 11.3.1 现状缺口

`Value::Date` 是 **ISO8601 单值** → 表达不了"每周一三五"这类重复规则。
而 `SPEC` §1.4 的 `type:habit` 示例（`count` / `streak`）直接依赖重复概念。

#### 11.3.2 规格

**不新增 `Value` 变体**（保持 D22「`Value` 枚举不变」的原则）。

循环规则用**一个独立的 `Text` 属性**承载 **ISO 5545 RRULE** 字符串：

```
属性 key : repeat
value_type: Text
值        : "RRULE:FREQ=WEEKLY;BYDAY=MO,WE,FR"
```

**为什么用属性而不是新变体**：
① `Value` 变体增加会波及 §1.2 的 7 变体约束、编解码、黄金向量；
② RRULE 本身是**成熟的外部标准**，用字符串承载可与任何外部系统互操作；
③ 用户可以手写 RRULE → 与 `OBSERVATORY` 的"分类结果是一条可读的查询"同一思路。

**展开时机**（关键：**不在后台批量展开**）：

| 时机 | 行为 |
|---|---|
| **打开 App 时** | 按当前时间展开未来 N 次（N=3）→ 生成待办条目 |
| **本地闹钟触发时** | 展开下一周期 → 触发提醒 |
| **后台** | **不展开** —— 遵循 D8「不承诺后台准时执行」，也避免堆积 |

**规则**：

- **循环任务不补做**：错过一次只推进到下个周期（否则 3 天没开 App 会积压 3 份）。
- 已完成的一次**不阻塞**下一周期的生成。
- 展开生成的实例带 `parent_block_id` 指向模板块（用 `Ref` 表达）。

#### 11.3.3 提醒的过期策略 —— **已定：A 档，折叠阈值 7 天**（V2.28）

到期提醒在用户长时间未打开 App 时的处置**已定案**（2026-11-13 · Zpy 拍板）：

| 情形 | 定案 |
|---|---|
| 到期时手机在用 | 即时通知 |
| 到期时未解锁 / 未运行 | AlarmManager 下次唤醒时**补发一条汇总**（「有 N 项已到期」），**不逐条轰炸** |
| 过期 **> 7 天** | 折叠进「逾期」视图，**不再主动通知**（条目仍在、仍可见、可恢复 —— D14 不变） |
| 循环任务错过 | **不补做**，只推进到下一个周期（避免堆积） |

> 决策背景与候选 A/B/C 的对比见 [`PRODUCT-plan.md`](PRODUCT-plan.md) §9-C6。
> ⚠️ **「逾期」视图与 7 天阈值是两件事** —— 视图显示**全部**逾期条目；
>    7 天阈值只决定「**是否还主动通知**」。
> ⚠️ 本批次**不实现提醒**（需 `SCHEDULE_EXACT_ALARM` 权限 + AlarmManager exact alarm +
>    `BOOT_COMPLETED` 重注册 + 时钟跳变检测（`PRODUCT-plan.md` §10 E8）+ 国产 ROM 真机验证）。

### 11.4 附件

#### 11.4.1 现状缺口

R2 已在技术栈里（`CLAUDE.md` §2.1），但**没有任何附件的数据模型或产品路径**。
而「分享菜单捕获」最有价值的场景恰恰是**分享图片与链接** —— 只做文本捕获，Share target 的价值减半。

#### 11.4.2 规格

**元数据与附件分离**（借鉴 Zotero，见 `RESEARCH-competitors.md` §2）：

| 部分 | 走哪条通道 | 中继可见性 |
|---|---|---|
| **附件元数据**（大小 / MIME / 引用关系） | 与普通属性一起走 `block_property`（密文） | 只见密文 |
| **附件内容** | 独立走 R2 | 只见密文 blob |

**附件内容必须用 `k_data` 加密后上传** —— R2 与 DO 同属中继（同一威胁域，见 `SPEC-core-model.md` §3.5），
明文 blob 等于把内容交给中继。

**本地表**（Android 层，不参与 `core-model`）：

```
block_attachment
  attachment_id TEXT PRIMARY KEY
  block_id      TEXT NOT NULL
  r2_key        TEXT          -- 中继侧对象键
  size          INTEGER NOT NULL
  mime          TEXT          -- 明文：类型泄露的信息量极小，换取可查性
  hash          TEXT NOT NULL -- 内容哈希（明文）：用于去重与完整性校验
  filename_enc  BLOB          -- 文件名加密
  deleted       INTEGER NOT NULL DEFAULT 0
```

> **`mime` 明文、`filename_enc` 加密**是刻意的取舍：
> 文件名常含敏感信息（"客户A报价.xlsx"）→ 加密；
> MIME 类型泄露的信息量极小 → 明文，换取"按图片/按 PDF 筛选"这类基础能力。

**与块级墓碑的关系**：

- 块被删除 → **附件不立即删**（墓碑可恢复 → 附件也必须留着，否则恢复后内容残缺）。
- 附件的清理走**独立策略**：块墓碑过期后（例如 90 天）才真正删除 R2 对象。
- 因此中继侧需要一条**附件垃圾回收**的定时任务（CF Worker cron 即可，不涉及明文）。

#### 11.4.3 明确不做

- ❌ 附件的在线预览与编辑（只存不加工）
- ❌ 附件的 OCR / 内容检索（会把图片变成明文索引，破坏 E2EE 边界）
- ❌ 附件的版本管理（一次上传一条，替换走新的 `attachment_id`）

### 11.5 导出格式（V2.28 新增）

> **来源**：`PRODUCT-plan.md` §4.2 原文写着「D19 提过『导出/备份优先』，但**格式从未定义**」——
> 本节补上这块空白。**硬性约束**：`CLAUDE.md` §1.3 约束 13（数据必须可导出，不设门槛、不可延后不可砍）。

#### 11.5.1 两种格式

| 格式 | 用途 | 原则 |
|---|---|---|
| **JSON** | **完整镜像** —— 可导入回填（**双向**，D65，见 §11.6） | 字段级完整，含类型定义与墓碑元信息 |
| **Markdown** | **人类可读** —— 能用任何文本工具打开、粘进别处 | 按类型分组，属性按声明顺序（**单向**，不解析） |

**JSON 是双向的**（D65：导出的 JSON 可导入回填，合并策略只增不改 —— §11.6）；
**Markdown 仍是单向的**（人类可读格式，**不做** Markdown 导入 —— 结构有损）。
导入入口只挑 `application/json`；选到 `.md` 时明确提示「仅支持 JSON」。

#### 11.5.2 JSON 格式

```json
{
  "format": "znote-export",
  "version": 1,
  "exported_at": "2026-11-13T12:00:00Z",
  "types": [
    {
      "type_id": "todo",
      "label": "待办",
      "icon": null,
      "schema_version": 3,
      "props": [
        { "key": "body", "label": "内容", "value_type": "Text",
          "values": [], "required": true, "writer": "User",
          "ui_hint": "Title", "default_value": null, "max_len": 8192 }
      ],
      "defaults": { "status": { "t": "Enum", "v": "inbox" } },
      "sort_spec": { "primary": { "prop": "body", "dir": "Asc" }, "fallback": null }
    }
  ],
  "blocks": [
    {
      "id": "01ABCDEFGHJKMNPQRSTVWXYZ01",
      "type_id": "todo",
      "created_at": 1762300000000,
      "updated_at": 1762300000000,
      "deleted": false,
      "deleted_at": 0,
      "deleted_lamport": 0,
      "deleted_device": "",
      "deleted_instance": "",
      "properties": {
        "body": { "t": "Text", "v": "开会讨论定价方案" },
        "status": { "t": "Enum", "v": "open" },
        "tags": { "t": "Tags", "v": ["工作", "会议"] },
        "due": { "t": "Date", "v": "2026-12-01T00:00:00Z" }
      },
      "property_tombstones": {
        "due": { "deleted_at": 1762300000000, "deleted_lamport": 42,
                 "deleted_device": "local", "deleted_instance": "a" }
      }
    }
  ]
}
```

**六条定案**：

| # | 决策 | 理由 |
|---|---|---|
| 1 | **含类型定义**（顶层 `types` 数组） | 类型定义是**数据**（D31）—— 导出丢了它，导入端就不知道 `body` 是什么类型 |
| 2 | **含回收站条目**（`deleted: true` 的块照常导出） | D14：墓碑是数据的一部分 —— 不含就**丢数据** |
| 3 | **含属性级墓碑**（`property_tombstones`） | 同上；且属性级回收站的可见期是**本地设置**，导出必须带上「这个属性被删过」的事实 |
| 4 | **`Value` 用 `{"t":..,"v":..}` 编码** | 与本地存储、`core-model` 的 serde 形状**完全一致** → 将来导入直接反序列化，不用转换 |
| 5 | **不含附件** | v1 没有附件（§11.4 未落地）→ 导出格式里预留不了没实现的字段 |
| 6 | **`exported_at` 用 UTC ISO8601** | 墙钟只用于显示；导出文件可能被跨时区读取 → 统一 UTC |

#### 11.5.3 Markdown 格式

```markdown
# Z-Note 导出

导出时间：2026-11-13 20:00（本地时间）
条目数：12 · 类型数：1

## 待办

### 开会讨论定价方案

- **状态**：进行中
- **标签**：#工作 #会议
- **截止**：2026-12-01

正文段落……

---

### 已删除：旧条目

- **删除时间**：2026-11-10 09:30

> 该条目已删除，在 Z-Note 里保留 3 天可见期。

## 回收站

### 旧条目

- **删除时间**：2026-11-10 09:30 · 已过可见期
```

**五条定案**：

| # | 决策 | 理由 |
|---|---|---|
| 1 | **按类型分组**（`##` = 类型名） | 类型是数据的组织维度 —— Markdown 天然是层级结构 |
| 2 | **每条一个 `###`**，标题取 `Title` 属性的值 | `Title` 是块的主标识；没有则退回正文首行 |
| 3 | **其余属性按 `PropDef` 声明顺序**渲染成 `- **标签**：值` | 与界面上的属性顺序一致 → 用户看到的东西和导出一致 |
| 4 | **`Tags` 渲染成 `#标签`**（空格分隔） | 标签的通用写法 |
| 5 | **回收站单独一个 `##` 章节**，与正常条目**分开** | ⚠️ **绝不与正常条目混在一起** —— 混了用户会以为已删除的还在用 |

#### 11.5.4 导出范围

| 范围 | 含义 |
|---|---|
| **全部** | 所有块（含回收站）+ 所有类型定义 |
| **按类型** | 只导出某个类型的块；**类型定义仍全部导出**（导出的文件要自洽） |

> **按日期段**（`SPEC-screens.md` S18 原列的第三种）→ **本轮不做**（需要日期范围选择器 UI），
> 后续批次补。⚠️ 日期段**不改变** JSON 的结构，只减少 `blocks` 数组的内容。

#### 11.5.5 安全提示

⚠️ **导出文件是明文** —— 里面是用户写的一切。`PRODUCT-plan.md` §10 要求**误导出时二次确认**
（列出将导出的条目数与类型）。⚠️ **不得把导出文件写进应用私有目录**（那等于没导出）
→ 走系统分享 / 文件选择器（`ACTION_CREATE_DOCUMENT`）。

#### 11.5.6 落地状态（V2.28；**V2.71 · D65 补导入回填**）

- ✅ **格式生成**已落地：`core-model::export`（`to_markdown` / `to_json`，纯函数、无 IO、可单测）。
- ✅ Android 侧 S18 屏（格式 chips + 范围 chips + 生成 + 系统分享/文件保存）。
- ✅ **导入回填**已落地（**D65**）：`core-model::import`（解析 + 校验）→ FFI `import_json` →
  `NoteStore.importArchive`（一个事务）→ S18 的「导入 JSON…」入口（**预览 + 确认**）。
  规则见 §11.6。
- ⬜ **按日期段**范围未做（后续批次）。
- ⬜ **Markdown 导入**不做（单向格式 —— D65）。

### 11.6 导入（D65 新增）

> **来源**：Zpy 2026-12-20 拍板 —— **导出改为双向**（JSON 可导回），并同步 `DESIGN-decisions.md` **D65**。
> **硬性约束**：`CLAUDE.md` §1.3 约束 13（数据必须可导出）的对偶面 —— 「导得出去」也要「导得回来」，
> 否则用户换机 / 重装后那份明文快照只是一堆读不懂的文本。

#### 11.6.1 格式范围

| 文件 | 能否导入 | 说明 |
|---|---|---|
| `znote-export` **JSON**（`version = 1`） | ✅ | 完整镜像 —— 类型定义 + 块 + 墓碑都能读回 |
| **Markdown** | ❌ | 人类可读格式，**结构有损**（属性顺序 / 隐藏属性 / 墓碑都不在）→ 明确提示「仅支持 JSON」 |
| 其它 JSON / 其它 `format` / 其它 `version` | ❌ | 见 §11.6.2 的校验 |

⚠️ **导出格式（§11.5.2）一个字段都没为导入改动** —— 导入是照着现有形状读回来。

#### 11.6.2 校验（失败**不写任何东西**）

`core-model::import::parse_export_json(text) -> Result<ImportedArchive, ImportError>`：

| 检查 | 失败错误 | 用户可见的原因 |
|---|---|---|
| JSON 语法 | `InvalidJson` | 「不是合法的 JSON：…」 |
| 顶层是对象、`format == "znote-export"` | `Malformed` / `UnsupportedFormat` | 「不是 Z-Note 导出文件…」 |
| `version == 1` | `UnsupportedVersion` | 「不支持的导出版本…」 |
| `exported_at` 存在且为字符串 | `Malformed` | 缺字段 |
| `types` / `blocks` 是数组；每条字段齐全、类型对 | `Malformed` | 字段路径 + 原因（**不含正文**） |
| 值编码是合法 `{"t":..,"v":..}`（7 个变体之一、数值有限） | `Malformed` | 「值编码非法…」 |
| 类型定义自洽（`TypeDef::validate`） | `Malformed` | key 合法且不重复 / 枚举字面量合法 / 默认值类型对得上 |
| 同一 `type_id` / 同一块 `id` 在文件里出现两次 | `Malformed` | 「同一块在文件里出现了两次」 |

> **整份拒绝**：任一处不合格 → `Err`，**不产出半份数据** → 调用方一个字节都不该写。
> **不做合并判断**的「错误」：块引用的类型在文件里没有、块已存在、`blocks` 为空 —— 这些都不是错误，
> 是 §11.6.3 的合并规则要处理的。

#### 11.6.3 合并策略：**只增不改（skip-if-exists）**

| 对象 | 规则 |
|---|---|
| **类型** | `type_id` 本地**不存在** → 写入完整定义（`type:<id>` 块 + 扁平属性）；**已存在 → 跳过**（**不覆盖**用户改过的定义） |
| **块** | `id` 本地**不存在**（**含已删除的块也算存在** —— 墓碑在，就说明这条来过）→ 插入；**已存在 → 整块跳过**（**不做逐属性合并**） |
| **缺类型** | 块的 `type_id` **既不在文件的 `types` 里、也不在本地** → 跳过该块并计数 |
| **类型定义块** | `type:<id>`（`type_id = type_def`）**不是条目** → 不插入（导出本来就不含它们） |

- **幂等**：同一份文件导两次 → 第二次**全部跳过**（连事务都不开，零写入）。
- **为什么不做逐属性合并**：块是写入单位；半块合并会产生本地从未有过的属性组合。
- **为什么跳过而不是覆盖**：导入文件是用户手选的一份**快照**，不是同步对端 —— 覆盖等于用旧快照
  静默抹掉本地的新内容（与 D14「墓碑永不清理」同向）。

#### 11.6.4 写入字段与 lamport 分配

| 数据 | 怎么写 |
|---|---|
| 块的 `id / type_id / created_at / updated_at / deleted / deleted_at / deleted_lamport / deleted_device / deleted_instance` | **按文件原样**（那是导出时那台设备的仲裁依据） |
| 属性级墓碑的 `deleted_at / deleted_lamport / deleted_device / deleted_instance` | **按文件原样** |
| 属性级 `lamport / device_id / instance / ts`（**导出格式里没有**） | 本机补：`lamport.next()`（`LamportClock`）、`LOCAL_DEVICE_ID`、`LOCAL_INSTANCE`、当前时间 |
| 时钟 | 写入前 **`observe` 到导入数据里的最大 `deleted_lamport`**（块级 + 属性级）—— 否则本机之后的新写入会**输给导入进来的墓碑**（§3.6.3 的大者胜） |
| 新的类型定义行 | 同样走本机 lamport（`putProperty`），`type:<id>` 块行 `created_at/updated_at` = 当前时间 |
| 墓碑行的 `value` 列（NOT NULL） | 写一个合法编码的空文本（`{"t":"Text","v":""}`）—— 读取一律 `deleted = 0` 过滤，值不会被看到 |

**事务与索引**：整份导入在**一个事务**里（中途失败整份回滚）；每写完一个块 **`reindex`**
（检索索引是派生数据，不重建的话导入的条目搜不到 —— 检索是 P0 能力，§11.1）；
类型写入后重载类型注册表（`reindex` 要按 `type_def` 决定索引范围）。

#### 11.6.5 错误文案（**不含正文**）

| 场景 | 文案 |
|---|---|
| 非 JSON / 截断 | 「导入失败：不是合法的 JSON：…」 |
| `format` / `version` 不符 | 「导入失败：不是 Z-Note 导出文件…」/「不支持的导出版本…」 |
| 字段缺失或取值非法 | 「导入失败：导出文件字段非法（`blocks[2].properties.body`）：…」 |
| 选中 Markdown 文件 | 「导入仅支持 JSON 文件（Markdown 是单向导出格式）」 |
| 空文件 | 「文件是空的，没有可导入的内容」 |
| 过大（> 32MB） | 「导入失败：文件超过 32MB，无法导入」 |
| 读不到 | 「导入失败：无法读取所选文件」 |
| 全部跳过（幂等） | 「没有可导入的新内容：N 条已存在 · K 个类型已存在」 |
| 成功 | 「已导入 N 条（跳过 M 条）」 |

⚠️ 错误信息里**不出现 value 明文、seed、密文**（`CLAUDE.md` §7.2）—— `ImportError` 的 `Display`
只含**字段路径与固定原因短语**。

#### 11.6.6 验收：往返等价

1. **往返等价**：`export_to_json(types, blocks, opts)` → `parse_export_json` → 得到的 `types` / `blocks`
   与原始**逐字段相等**（含块级墓碑、属性级墓碑、7 个 `Value` 变体）。
2. **只增不改**：本地已有的类型 / 块（**含已删除的块**）一律跳过 —— 本地内容一个字节不改。
3. **幂等**：同一文件导两次 → 第二次零写入。
4. **校验失败不写**：坏文件一律 `Err`，库里没有任何变化。
5. **预览 + 确认**：导入前显示「将新增 N 条 · 跳过 M 条 · 新增类型 K 个」，确认后才写。
6. **导入后搜得到**：`reindex` 已执行 → 检索能命中导入的条目。


