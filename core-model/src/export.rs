//! 导出格式 —— **纯函数、无 IO**（`SPEC-core-model.md` §11.5）。
//!
//! ## 为什么要放在 core-model
//!
//! 导出格式是**数据形状**的一部分 —— Android 侧从 SQLite 读出数据、组装成
//! [`ExportBlock`]、交给这里渲染成 Markdown / JSON。**格式规则只有这一份**
//! （`CLAUDE.md` §3.2「Android 侧不得复制实现 core 的规则」）。
//!
//! ## 两种格式
//!
//! | 格式 | 用途 | 原则 |
//! |---|---|---|
//! | **JSON** | 完整镜像 —— 可被 [`crate::import::parse_export_json`] 读回（D65） | 字段级完整，含类型定义与墓碑元信息 |
//! | **Markdown** | 人类可读 —— 能用任何文本工具打开 | 按类型分组，属性按声明顺序 |
//!
//! ⚠️ **JSON 是双向的**（D65：导出的 JSON 可导入回填，合并策略只增不改 ——
//!    见 `docs/SPEC-core-model.md` §11.6）；**Markdown 仍是单向的**（人类可读格式，
//!    不解析）。

use crate::types::{Dir, PropDef, SortSpec, TypeDef, Value, ValueType};
use std::collections::BTreeMap;

/// 导出的**格式版本** —— 将来格式变了靠它区分。
pub const EXPORT_FORMAT_VERSION: u32 = 1;

/// 一个待导出的**类型定义**。
#[derive(Debug, Clone, PartialEq)]
pub struct ExportType {
    /// 类型定义本体。
    pub def: TypeDef,
}

/// 一个待导出的**块**。
#[derive(Debug, Clone, PartialEq)]
pub struct ExportBlock {
    /// 块 ID。
    pub id: String,
    /// 类型 ID。
    pub type_id: String,
    /// 创建时间（墙钟，毫秒）。
    pub created_at: i64,
    /// 更新时间（墙钟，毫秒）。
    pub updated_at: i64,
    /// 是否已删除（块级墓碑）。
    pub deleted: bool,
    /// 删除时间（墙钟，毫秒）。
    pub deleted_at: i64,
    /// 删除状态的逻辑时钟。
    pub deleted_lamport: u64,
    /// 删除状态的写入设备。
    pub deleted_device: String,
    /// 删除状态的设备实例。
    pub deleted_instance: String,
    /// 块的**存活属性**（key → 值）。
    pub properties: BTreeMap<String, Value>,
    /// 块的**属性级墓碑**（key → 墓碑元信息）。
    pub property_tombstones: BTreeMap<String, PropertyTombstone>,
}

/// 属性级墓碑的元信息。
#[derive(Debug, Clone, PartialEq)]
pub struct PropertyTombstone {
    /// 删除时间（墙钟，毫秒）。
    pub deleted_at: i64,
    /// 删除的逻辑时钟。
    pub deleted_lamport: u64,
    /// 删除的写入设备。
    pub deleted_device: String,
    /// 删除的设备实例。
    pub deleted_instance: String,
}

/// 导出选项。
#[derive(Debug, Clone, PartialEq)]
pub struct ExportOptions {
    /// 导出时间（墙钟，毫秒）—— 写进 JSON 的 `exported_at`。
    pub exported_at: i64,
    /// 只导出某个类型的块（`None` = 全部）。
    pub type_filter: Option<String>,
    /// 是否包含**回收站**里的条目（块级墓碑 + 属性级墓碑）。
    ///
    /// ⚠️ 默认应为 `true` —— D14：墓碑是数据的一部分，不含就**丢数据**。
    pub include_trashed: bool,
    /// 导出时间的**本地时间文本**（如 `2026-11-13 20:00`）。
    ///
    /// ⚠️ **core-model 不知道设备时区** —— 所以本地时间由调用方（Android）格式化后传进来。
    ///    `None` → 用 UTC 文本并标注「UTC」（**不谎称是本地时间**）。
    pub exported_at_local: Option<String>,
}

impl ExportOptions {
    /// 默认选项：全部类型、含回收站。
    #[must_use]
    pub fn new(exported_at: i64) -> Self {
        Self {
            exported_at,
            type_filter: None,
            include_trashed: true,
            exported_at_local: None,
        }
    }

    /// 只导出某个类型。
    #[must_use]
    pub fn with_type(mut self, type_id: Option<String>) -> Self {
        self.type_filter = type_id;
        self
    }
}

// ---------------------------------------------------------------- JSON

/// 导出为 JSON。
///
/// ⚠️ **手写序列化**（不引 serde_json）—— `core-model` 刻意保持「无第三方依赖」的
///    纯逻辑层定位（`Cargo.toml` 只有 `serde` / `thiserror`）。手写换来的是
///    **对输出格式的完全控制**（字段顺序、缩进、转义）。
///
/// @param types 类型定义（**全部导出** —— 即使只导出一个类型的块，
///    类型定义也要全部带上，否则导出的文件不自洽）
/// @param blocks 待导出的块
/// @param options 导出选项
/// @returns JSON 文本
#[must_use]
pub fn to_json(types: &[ExportType], blocks: &[ExportBlock], options: &ExportOptions) -> String {
    let mut out = String::with_capacity(4096);
    out.push_str("{\n");
    out.push_str("  \"format\": \"znote-export\",\n");
    out.push_str(&format!(
        "  \"version\": {EXPORT_FORMAT_VERSION},\n"
    ));
    out.push_str(&format!(
        "  \"exported_at\": {},\n",
        json_string(&iso_utc(options.exported_at))
    ));

    // ---- types
    out.push_str("  \"types\": [\n");
    for (i, t) in types.iter().enumerate() {
        if i > 0 {
            out.push_str(",\n");
        }
        out.push_str("    {\n");
        out.push_str(&format!("      \"type_id\": {},\n", json_string(&t.def.type_id)));
        out.push_str(&format!("      \"label\": {},\n", json_string(&t.def.label)));
        out.push_str(&format!(
            "      \"icon\": {},\n",
            match &t.def.icon {
                Some(i) => json_string(i),
                None => "null".to_owned(),
            }
        ));
        out.push_str(&format!(
            "      \"schema_version\": {},\n",
            t.def.schema_version
        ));
        out.push_str("      \"props\": [\n");
        for (j, p) in t.def.props.iter().enumerate() {
            if j > 0 {
                out.push_str(",\n");
            }
            out.push_str("        ");
            out.push_str(&prop_to_json(p));
        }
        out.push_str("\n      ],\n");
        out.push_str("      \"defaults\": {");
        let mut first = true;
        for (k, v) in &t.def.defaults {
            if !first {
                out.push_str(", ");
            }
            first = false;
            out.push_str(&format!("{}: {}", json_string(k), value_to_json(v)));
        }
        out.push_str("},\n");
        out.push_str(&format!(
            "      \"sort_spec\": {}\n",
            sort_spec_to_json(&t.def.sort_spec)
        ));
        out.push_str("    }");
    }
    out.push_str("\n  ],\n");

    // ---- blocks
    out.push_str("  \"blocks\": [\n");
    let mut first_block = true;
    for b in blocks {
        if !first_block {
            out.push_str(",\n");
        }
        first_block = false;
        out.push_str("    {\n");
        out.push_str(&format!("      \"id\": {},\n", json_string(&b.id)));
        out.push_str(&format!(
            "      \"type_id\": {},\n",
            json_string(&b.type_id)
        ));
        out.push_str(&format!("      \"created_at\": {},\n", b.created_at));
        out.push_str(&format!("      \"updated_at\": {},\n", b.updated_at));
        out.push_str(&format!(
            "      \"deleted\": {},\n",
            if b.deleted { "true" } else { "false" }
        ));
        out.push_str(&format!("      \"deleted_at\": {},\n", b.deleted_at));
        out.push_str(&format!(
            "      \"deleted_lamport\": {},\n",
            b.deleted_lamport
        ));
        out.push_str(&format!(
            "      \"deleted_device\": {},\n",
            json_string(&b.deleted_device)
        ));
        out.push_str(&format!(
            "      \"deleted_instance\": {},\n",
            json_string(&b.deleted_instance)
        ));
        out.push_str("      \"properties\": {");
        let mut first_prop = true;
        for (k, v) in &b.properties {
            if !first_prop {
                out.push_str(", ");
            }
            first_prop = false;
            out.push_str(&format!("{}: {}", json_string(k), value_to_json(v)));
        }
        out.push_str("},\n");
        out.push_str("      \"property_tombstones\": {");
        let mut first_tomb = true;
        for (k, t) in &b.property_tombstones {
            if !first_tomb {
                out.push_str(", ");
            }
            first_tomb = false;
            out.push_str(&format!(
                "{}: {{\"deleted_at\": {}, \"deleted_lamport\": {}, \"deleted_device\": {}, \"deleted_instance\": {}}}",
                json_string(k),
                t.deleted_at,
                t.deleted_lamport,
                json_string(&t.deleted_device),
                json_string(&t.deleted_instance)
            ));
        }
        out.push_str("}\n");
        out.push_str("    }");
    }
    out.push_str("\n  ]\n");
    out.push_str("}\n");
    out
}

/// 属性定义 → JSON 对象。
fn prop_to_json(p: &PropDef) -> String {
    let mut out = String::new();
    out.push('{');
    out.push_str(&format!("\"key\": {}, ", json_string(&p.key)));
    out.push_str(&format!("\"label\": {}, ", json_string(&p.label)));
    out.push_str(&format!(
        "\"value_type\": {}, ",
        json_string(value_type_literal(p.value_type))
    ));
    out.push_str("\"values\": [");
    for (i, v) in p.values.iter().enumerate() {
        if i > 0 {
            out.push_str(", ");
        }
        out.push('{');
        out.push_str(&format!("\"value\": {}, ", json_string(&v.value)));
        out.push_str(&format!("\"label\": {}, ", json_string(&v.label)));
        out.push_str(&format!(
            "\"color\": {}, ",
            match &v.color {
                Some(c) => json_string(c),
                None => "null".to_owned(),
            }
        ));
        out.push_str(&format!("\"terminal\": {}, ", v.terminal));
        out.push_str(&format!("\"order\": {}", v.order));
        out.push('}');
    }
    out.push_str("], ");
    out.push_str(&format!("\"required\": {}, ", p.required));
    out.push_str(&format!(
        "\"writer\": {}, ",
        json_string(writer_literal(p.writer))
    ));
    out.push_str(&format!(
        "\"ui_hint\": {}, ",
        json_string(ui_hint_literal(p.ui_hint))
    ));
    out.push_str(&format!(
        "\"default_value\": {}, ",
        match &p.default_value {
            Some(v) => value_to_json(v),
            None => "null".to_owned(),
        }
    ));
    out.push_str(&format!(
        "\"max_len\": {}",
        match p.max_len {
            Some(m) => m.to_string(),
            None => "null".to_owned(),
        }
    ));
    out.push('}');
    out
}

/// 排序规格 → JSON 对象。
fn sort_spec_to_json(s: &SortSpec) -> String {
    let mut out = String::from("{\"primary\": ");
    out.push_str(&sort_key_to_json(&s.primary));
    out.push_str(", \"fallback\": ");
    match &s.fallback {
        Some(k) => out.push_str(&sort_key_to_json(k)),
        None => out.push_str("null"),
    }
    out.push('}');
    out
}

/// 排序键 → JSON 对象。
fn sort_key_to_json(k: &crate::types::SortKey) -> String {
    format!(
        "{{\"prop\": {}, \"dir\": {}}}",
        json_string(&k.prop),
        json_string(dir_literal(k.dir))
    )
}

/// `Value` → JSON（`{"t":..,"v":..}` —— 与本地存储 / serde 形状**完全一致**）。
fn value_to_json(v: &Value) -> String {
    let (t, payload) = match v {
        Value::Text(s) => ("Text", json_string(s)),
        Value::Num(n) => ("Num", format!("{n}")),
        Value::Bool(b) => ("Bool", b.to_string()),
        Value::Date(s) => ("Date", json_string(s)),
        Value::Tags(list) => {
            let items: Vec<String> = list.iter().map(|s| json_string(s)).collect();
            ("Tags", format!("[{}]", items.join(", ")))
        }
        Value::Ref(list) => {
            let items: Vec<String> = list.iter().map(|s| json_string(s)).collect();
            ("Ref", format!("[{}]", items.join(", ")))
        }
        Value::Enum(s) => ("Enum", json_string(s)),
    };
    format!("{{\"t\": {}, \"v\": {}}}", json_string(t), payload)
}

/// JSON 字符串转义（含控制字符）。
fn json_string(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 2);
    out.push('"');
    for c in s.chars() {
        match c {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out.push('"');
    out
}

/// `ValueType` 的字面量（与 `TypeDef` 扁平编码一致）。
fn value_type_literal(vt: ValueType) -> &'static str {
    match vt {
        ValueType::Text => "Text",
        ValueType::Num => "Num",
        ValueType::Bool => "Bool",
        ValueType::Date => "Date",
        ValueType::Tags => "Tags",
        ValueType::Ref => "Ref",
        ValueType::Enum => "Enum",
    }
}

/// `Writer` 的字面量。
fn writer_literal(w: crate::types::Writer) -> &'static str {
    match w {
        crate::types::Writer::User => "User",
        crate::types::Writer::System => "System",
    }
}

/// `UiHint` 的字面量。
fn ui_hint_literal(h: crate::types::UiHint) -> &'static str {
    use crate::types::UiHint;
    match h {
        UiHint::Title => "Title",
        UiHint::Body => "Body",
        UiHint::Badge => "Badge",
        UiHint::Chip => "Chip",
        UiHint::Row => "Row",
        UiHint::Counter => "Counter",
        UiHint::Hidden => "Hidden",
    }
}

/// `Dir` 的字面量。
fn dir_literal(d: Dir) -> &'static str {
    match d {
        Dir::Asc => "Asc",
        Dir::Desc => "Desc",
    }
}

// ---------------------------------------------------------------- Markdown

/// 导出为 Markdown。
///
/// 结构（`SPEC-core-model.md` §11.5.3）：
/// ```text
/// # Z-Note 导出
/// 导出时间：…
/// 条目数：N · 类型数：M
///
/// ## 待办                       ← 按类型分组
///
/// ### 开会讨论定价方案            ← 每条一个 `###`，标题取 Title 属性
///
/// - **状态**：进行中
/// - **标签**：#工作 #会议
///
/// ---
///
/// ## 回收站                      ← 回收站**单独一个章节**
///
/// ### 旧条目
/// ```
///
/// @param types 类型定义（用于取类型名与属性顺序）
/// @param blocks 待导出的块
/// @param options 导出选项
/// @returns Markdown 文本
#[must_use]
pub fn to_markdown(types: &[ExportType], blocks: &[ExportBlock], options: &ExportOptions) -> String {
    let mut out = String::with_capacity(4096);
    out.push_str("# Z-Note 导出\n\n");
    // ⚠️ **本地时间由调用方提供** —— core-model 不知道设备时区，
    //    没提供就**如实标注 UTC**（不谎称是本地时间）。
    out.push_str(&format!(
        "导出时间：{}\n\n",
        match &options.exported_at_local {
            Some(local) => local.clone(),
            None => format!("{}（UTC）", local_time_text(options.exported_at)),
        }
    ));

    let live: Vec<&ExportBlock> = blocks.iter().filter(|b| !b.deleted).collect();
    let trashed: Vec<&ExportBlock> = blocks.iter().filter(|b| b.deleted).collect();
    out.push_str(&format!(
        "条目数：{} · 类型数：{}\n\n",
        live.len(),
        types.len()
    ));

    // ---- 正常条目：按类型分组
    for t in types {
        let group: Vec<&ExportBlock> = live.iter().copied().filter(|b| b.type_id == t.def.type_id).collect();
        if group.is_empty() {
            continue;
        }
        out.push_str(&format!("## {}\n\n", t.def.label));
        for b in group {
            out.push_str(&render_markdown_block(b, &t.def, false));
            out.push_str("\n---\n\n");
        }
    }

    // ---- 回收站：单独一个章节
    // ⚠️ **绝不与正常条目混在一起** —— 混了用户会以为已删除的还在用。
    if options.include_trashed && !trashed.is_empty() {
        out.push_str("## 回收站\n\n");
        for b in &trashed {
            let def = types
                .iter()
                .find(|t| t.def.type_id == b.type_id)
                .map(|t| &t.def)
                .unwrap_or(&DEFAULT_TYPE_FOR_RENDER);
            out.push_str(&render_markdown_block(b, def, true));
            out.push('\n');
        }
    }

    out
}

/// 回收站条目找不到类型定义时的兜底（只用于取属性顺序）。
static DEFAULT_TYPE_FOR_RENDER: std::sync::LazyLock<TypeDef> = std::sync::LazyLock::new(|| TypeDef {
    type_id: String::new(),
    label: String::new(),
    icon: None,
    props: Vec::new(),
    defaults: Vec::new(),
    sort_spec: SortSpec {
        primary: crate::types::SortKey {
            prop: String::new(),
            dir: Dir::Asc,
        },
        fallback: None,
    },
    schema_version: 1,
});

/// 渲染一个块（Markdown）。
fn render_markdown_block(b: &ExportBlock, def: &TypeDef, trashed: bool) -> String {
    let mut out = String::new();

    // 标题：取 `Title` 属性的值；没有则退回正文首行；再没有就用块 ID。
    let title = def
        .props
        .iter()
        .find(|p| p.ui_hint == crate::types::UiHint::Title)
        .and_then(|p| b.properties.get(&p.key))
        .and_then(|v| v.as_text().map(str::to_owned))
        .or_else(|| {
            b.properties
                .get("body")
                .and_then(|v| v.as_text().map(str::to_owned))
        })
        .filter(|s| !s.trim().is_empty())
        .unwrap_or_else(|| format!("（无标题 · {}）", b.id));

    // ⚠️ **标题必须压成单行** —— 值里可能有换行（用户正文里就有），
    //    直接写进 `### 标题` 会让 Markdown 结构错乱（标题跨行 → 后面的行变成正文）。
    let title = single_line(&title);

    if trashed {
        out.push_str(&format!("### 已删除：{title}\n\n"));
        out.push_str(&format!(
            "- **删除时间**：{}\n\n",
            local_time_text(b.deleted_at)
        ));
        out.push_str("> 该条目已删除，在 Z-Note 里保留几天可见期。\n");
        return out;
    }

    out.push_str(&format!("### {title}\n\n"));

    // 其余属性：按 `PropDef` 声明顺序
    for p in &def.props {
        if p.ui_hint == crate::types::UiHint::Title {
            continue; // 标题已经当标题用了
        }
        if p.ui_hint == crate::types::UiHint::Hidden {
            continue; // Hidden 属性不显示（§3.2）
        }
        let Some(value) = b.properties.get(&p.key) else {
            continue;
        };
        let Some(text) = markdown_value(value, p.value_type) else {
            continue;
        };
        if text.is_empty() {
            continue;
        }
        // ⚠️ **枚举用「显示标签」而不是字面量** —— `open` 对人类没意义，
        //    「进行中」才有（JSON 里仍用字面量 —— 那是机器可读的形态）。
        let text = match value {
            Value::Enum(literal) => p
                .values
                .iter()
                .find(|o| o.value == *literal)
                .map(|o| o.label.clone())
                .unwrap_or_else(|| literal.clone()),
            _ => text,
        };
        out.push_str(&format!("- **{}**：{}\n", p.label, text));
    }

    // 正文（`Body` 提示的属性）单独成段
    for p in &def.props {
        if p.ui_hint != crate::types::UiHint::Body {
            continue;
        }
        let Some(value) = b.properties.get(&p.key) else {
            continue;
        };
        let Some(text) = markdown_value(value, p.value_type) else {
            continue;
        };
        if text.trim().is_empty() {
            continue;
        }
        out.push('\n');
        out.push_str(&text);
        out.push('\n');
    }

    // 属性级墓碑：注明哪些属性被清除了
    if !b.property_tombstones.is_empty() {
        out.push('\n');
        let names: Vec<String> = b
            .property_tombstones
            .keys()
            .filter_map(|key| def.prop(key).map(|p| p.label.clone()))
            .collect();
        if !names.is_empty() {
            out.push_str(&format!(
                "> 已清除的属性：{}\n",
                names.join("、")
            ));
        }
    }

    out
}

/// 把文本压成**单行** —— 把换行与制表符换成空格，其余控制字符丢掉。
///
/// ⚠️ Markdown 的标题 / 列表项**必须单行** —— 值里可能有换行（用户正文里就有），
///    直接写进去会让结构错乱。
fn single_line(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut last_was_space = false;
    for c in s.chars() {
        if c == '\n' || c == '\r' || c == '\t' {
            if !last_was_space {
                out.push(' ');
                last_was_space = true;
            }
        } else if (c as u32) < 0x20 {
            // 其余控制字符直接丢掉
        } else {
            out.push(c);
            last_was_space = false;
        }
    }
    out.trim().to_owned()
}

/// 值 → Markdown 文本（`None` = 不该显示）。
fn markdown_value(v: &Value, vt: ValueType) -> Option<String> {
    match v {
        Value::Text(s) => Some(s.clone()),
        Value::Date(s) => Some(s.clone()),
        Value::Enum(s) => Some(s.clone()),
        Value::Bool(b) => Some(if *b { "是" } else { "否" }.to_owned()),
        Value::Num(n) => Some(format!("{n}")),
        // ⚠️ **标签渲染成 `#标签`**（空格分隔）—— 标签的通用写法（§11.5.3 决策 4）
        Value::Tags(list) => Some(
            list.iter()
                .map(|t| format!("#{t}"))
                .collect::<Vec<_>>()
                .join(" "),
        ),
        // Ref 是块 ID 列表 → 对人类无意义，不显示
        Value::Ref(_) => {
            let _ = vt;
            None
        }
    }
}

// ---------------------------------------------------------------- 时间文本

/// 墙钟毫秒 → ISO8601 UTC 字符串（`2026-11-13T12:00:00Z`）。
///
/// ⚠️ **纯算法实现**（不引 chrono）—— 与 [`crate::filter`] 的日期算术同一路子。
#[must_use]
pub fn iso_utc(ms: i64) -> String {
    let days = ms.div_euclid(86_400_000);
    let rem = ms.rem_euclid(86_400_000);
    let (y, m, d) = civil_from_days(days);
    let hour = rem / 3_600_000;
    let minute = (rem % 3_600_000) / 60_000;
    let second = (rem % 60_000) / 1_000;
    format!("{y:04}-{m:02}-{d:02}T{hour:02}:{minute:02}:{second:02}Z")
}

/// 墙钟毫秒 → 本地时间文本（`2026-11-13 20:00`）。
///
/// ⚠️ **本地时区由调用方决定** —— `core-model` 不知道设备时区，
///    所以这里只出 **UTC** 版本；Android 侧要用本地时间就自己格式化后传进来。
#[must_use]
pub fn local_time_text(ms: i64) -> String {
    let s = iso_utc(ms);
    // `2026-11-13T12:00:00Z` → `2026-11-13 12:00`
    if s.len() >= 16 {
        format!("{} {}", &s[..10], &s[11..16])
    } else {
        s
    }
}

/// 儒略日序数 → 公历（Howard Hinnant 算法）。
fn civil_from_days(z: i64) -> (i64, i64, i64) {
    let z = z + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    (if m <= 2 { y + 1 } else { y }, m, d)
}
