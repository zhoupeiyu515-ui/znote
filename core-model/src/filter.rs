//! 视图 filter —— **声明式查询表达式**（`SPEC-core-model.md` §11.2）。
//!
//! ## 为什么是「声明式」而不是硬编码视图
//!
//! 预置视图（今天 / 本周到期 / 已逾期 / …）**本质是预置 filter**，
//! 用户改一个预置视图 → 它变成用户自己的视图 → **底层仍是同一条表达式**
//! → **不为视图写第二套查询逻辑**。
//!
//! ## 三条硬约束（§11.2.2）
//!
//! 1. **filter 只能作用于显式建模的属性**，**不能搜正文**
//!    （竞品教训：Todoist 的 filter 读不到 comment → 分类维度必须显式建模）。
//! 2. filter 引用的 `prop_key` 必须在**当前可见的类型定义**里存在
//!    → **否则解析失败（显式报错，不静默忽略）**。
//! 3. **filter 是纯函数**，落在 `core-model`（无 IO）→ 可单测。
//!
//! ## 文法（§11.2.2 + V2.26 澄清）
//!
//! ```text
//! filter      := or_expr
//! or_expr     := and_expr ( "OR" and_expr )*
//! and_expr    := not_expr ( "AND" not_expr )*
//! not_expr    := [ "NOT" ] atom
//! atom        := "(" filter ")" | prop_condition | has_prop
//! prop_condition := <prop_key> <op> <literal>
//! has_prop        := "has" <prop_key>
//! op          := "=" | "!=" | "<" | "<=" | ">" | ">="
//! ```

use crate::types::{TypeDef, Value, ValueType};
use std::cmp::Ordering;
use std::fmt;

// ---------------------------------------------------------------- 错误

/// filter 解析 / 求值的错误。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum FilterError {
    /// 语法错误（附带出错位置）。
    Syntax {
        /// 出错位置（字节偏移）。
        pos: usize,
        /// 说明。
        reason: String,
    },
    /// 引用了**不存在**的属性 —— **显式报错，不静默忽略**（§11.2.2 约束 2 / 用例 16）。
    UnknownProp {
        /// 属性名。
        key: String,
    },
    /// 字面量类型与属性的 `value_type` 不匹配 —— **解析期报错**
    /// （不静默返回 false，那会让用户以为「没匹配」而不是「写错了」）。
    TypeMismatch {
        /// 属性名。
        key: String,
        /// 该属性期望的类型。
        expected: ValueType,
        /// 字面量的实际类型。
        got: LiteralKind,
    },
}

impl fmt::Display for FilterError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Syntax { pos, reason } => write!(f, "filter 语法错误（位置 {pos}）：{reason}"),
            Self::UnknownProp { key } => {
                write!(f, "filter 引用了不存在的属性 `{key}`")
            }
            Self::TypeMismatch {
                key,
                expected,
                got,
            } => write!(
                f,
                "属性 `{key}` 的字面量类型不匹配：期望 {expected:?}，实际 {got:?}"
            ),
        }
    }
}

impl std::error::Error for FilterError {}

/// 字面量的类型 —— 用于类型不匹配的报错。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LiteralKind {
    /// 字符串字面量。
    Str,
    /// 数字字面量。
    Num,
    /// 布尔字面量。
    Bool,
    /// **相对日期基准**（`today` / `today+N d`）。
    Date,
}

impl fmt::Display for LiteralKind {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Str => write!(f, "字符串"),
            Self::Num => write!(f, "数字"),
            Self::Bool => write!(f, "布尔"),
            Self::Date => write!(f, "日期基准"),
        }
    }
}

// ---------------------------------------------------------------- 字面量

/// filter 里的字面量。
#[derive(Debug, Clone, PartialEq)]
pub enum Literal {
    /// 字符串。
    Str(String),
    /// 数字。
    Num(f64),
    /// 布尔。
    Bool(bool),
    /// **「今天」** —— 求值时的日期基准（不是固定值）。
    Today,
    /// **「今天 + N 天」** —— 求值时的日期基准 + 偏移。
    TodayPlusDays(i64),
    /// **「本周一」**（自然周 · 一周从**周一**起）—— 求值基准所在自然周的周一，加偏移天数。
    ///
    /// ⚠️ V2.124：「本周到期」原来是滚动 7 天（`today < due <= today+7d`）——
    ///    用户说的「本周」是**现实中的本周**（周一 ~ 周日），滚动 7 天会把下周一算进来。
    WeekStart(i64),
    /// **「本周日」** —— 与 [Literal::WeekStart] 同一个自然周的周日，加偏移天数。
    WeekEnd(i64),
}

impl Literal {
    /// 该字面量的类型。
    #[must_use]
    pub fn kind(&self) -> LiteralKind {
        match self {
            Self::Str(_) => LiteralKind::Str,
            Self::Num(_) => LiteralKind::Num,
            Self::Bool(_) => LiteralKind::Bool,
            Self::Today | Self::TodayPlusDays(_) => LiteralKind::Date,
            Self::WeekStart(_) | Self::WeekEnd(_) => LiteralKind::Date,
        }
    }

    /// 把字面量转成该属性期望的 `Value` —— 类型不匹配则报错。
    ///
    /// ⚠️ **不做隐式转换** —— `Num` 属性与字符串字面量比较必须**报错**，
    ///    不能「转换后比」也不能「静默返回 false」（§11.2.2 V2.26 澄清）。
    ///
    /// @param key 属性名（报错时用）
    /// @param expected 该属性的 `value_type`
    /// @param today 「今天」（ISO8601 日期字符串）—— `Today` / `TodayPlusDays` 的基准
    ///
    /// # 错误
    ///
    /// 类型不匹配 → [`FilterError::TypeMismatch`]；
    /// `today` 基准算不出目标日期 → [`FilterError::Syntax`]（基准格式非法）。
    pub fn to_value(
        &self,
        key: &str,
        expected: ValueType,
        today: &str,
    ) -> Result<Value, FilterError> {
        let mismatch = || FilterError::TypeMismatch {
            key: key.to_owned(),
            expected,
            got: self.kind(),
        };
        match (self, expected) {
            (Self::Str(s), ValueType::Text) => Ok(Value::Text(s.clone())),
            // ⚠️ **Date 必须转成 `Value::Date`** —— 转成 `Value::Text` 会让比较走
            //    「文本比较」分支，而日期可能是 `2026-11-13`（10 字符）或
            //    `2026-11-13T00:00:00Z`（20 字符）→ **长度不同 → 字符串比较结果错**
            //    （`"2026-11-13" < "2026-11-13T00:00:00Z"` → 今天 <= 今天 变成假）。
            (Self::Str(s), ValueType::Date) => Ok(Value::Date(s.clone())),
            (Self::Str(s), ValueType::Enum) => Ok(Value::Enum(s.clone())),
            (Self::Num(n), ValueType::Num) => Ok(Value::Num(*n)),
            (Self::Bool(b), ValueType::Bool) => Ok(Value::Bool(*b)),
            (Self::Today, ValueType::Date) => Ok(Value::Date(today.to_owned())),
            (Self::TodayPlusDays(n), ValueType::Date) => {
                let target = add_days(today, *n).ok_or_else(|| FilterError::Syntax {
                    pos: 0,
                    reason: format!("日期基准 `{today}` 格式非法"),
                })?;
                Ok(Value::Date(target))
            }
            // ⚠️ V2.124：自然周基准（周一 / 周日）—— 由 `today` 算出它所在自然周的边界。
            (Self::WeekStart(n), ValueType::Date) => {
                week_bounds(today)
                    .and_then(|(start, _)| add_days(&start, *n))
                    .map(Value::Date)
                    .ok_or_else(|| FilterError::Syntax {
                        pos: 0,
                        reason: format!("日期基准 `{today}` 格式非法"),
                    })
            }
            (Self::WeekEnd(n), ValueType::Date) => {
                week_bounds(today)
                    .and_then(|(_, end)| add_days(&end, *n))
                    .map(Value::Date)
                    .ok_or_else(|| FilterError::Syntax {
                        pos: 0,
                        reason: format!("日期基准 `{today}` 格式非法"),
                    })
            }
            _ => Err(mismatch()),
        }
    }
}

// ---------------------------------------------------------------- 表达式

/// 比较算子。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CompareOp {
    /// `=`
    Eq,
    /// `!=`
    Ne,
    /// `<`
    Lt,
    /// `<=`
    Le,
    /// `>`
    Gt,
    /// `>=`
    Ge,
}

impl CompareOp {
    /// 按该算子比较两个**已转成同一类型**的值。
    #[must_use]
    pub fn apply(&self, left: &Value, right: &Value) -> bool {
        let ord = compare_values(left, right);
        match self {
            Self::Eq => ord == Ordering::Equal,
            Self::Ne => ord != Ordering::Equal,
            Self::Lt => ord == Ordering::Less,
            Self::Le => ord != Ordering::Greater,
            Self::Gt => ord == Ordering::Greater,
            Self::Ge => ord != Ordering::Less,
        }
    }
}

/// 比较两个值 —— **同类可比**。
///
/// ⚠️ `Value::Tags` / `Value::Ref` **不可比** → 返回 `Equal`（两个相等才算相等）。
///    filter 不该对标签集合做大小比较（那是集合运算，不是排序）。
fn compare_values(a: &Value, b: &Value) -> Ordering {
    match (a, b) {
        (Value::Text(x), Value::Text(y)) => x.cmp(y),
        // ⚠️ **日期只比「日期部分」**（前 10 个字符 `YYYY-MM-DD`）——
        //    存的值可能是 `2026-11-13`，也可能是 `2026-11-13T00:00:00Z`；
        //    直接比全串会因**长度不同**得出错误结果。
        //    ISO8601 的日期部分是定长零填充的 → **字典序 == 时间序** ✓
        (Value::Date(x), Value::Date(y)) => date_part(x).cmp(date_part(y)),
        // ⚠️ **枚举必须单独比** —— `Value::Enum` 是独立变体（`types.rs` §1.2.1：
        //    枚举属性实际存储用 `Value::Enum`）→ 不比的话会落到 `_` 分支
        //    → 恒为 `Equal` → `status = "done"` 对 `Enum("open")` 也成立。
        (Value::Enum(x), Value::Enum(y)) => x.cmp(y),
        (Value::Num(x), Value::Num(y)) => x.total_cmp(y),
        (Value::Bool(x), Value::Bool(y)) => x.cmp(y),
        _ => Ordering::Equal,
    }
}

/// 取 ISO 日期的**日期部分**（`YYYY-MM-DD`）—— 不足 10 字符就整体返回。
fn date_part(s: &str) -> &str {
    if s.len() >= 10 && s.as_bytes()[4] == b'-' && s.as_bytes()[7] == b'-' {
        &s[..10]
    } else {
        s
    }
}

/// filter 表达式。
#[derive(Debug, Clone, PartialEq)]
pub enum FilterExpr {
    /// 逻辑或。
    Or(Vec<FilterExpr>),
    /// 逻辑与。
    And(Vec<FilterExpr>),
    /// 逻辑非。
    Not(Box<FilterExpr>),
    /// 属性比较。
    Compare {
        /// 属性名（`type` 是伪属性）。
        key: String,
        /// 比较算子。
        op: CompareOp,
        /// 右值字面量。
        literal: Literal,
    },
    /// 属性存在性。
    Has {
        /// 属性名。
        key: String,
    },
}

/// 伪属性名 —— 映射到块的 `type_id`（§11.2.2 V2.26）。
pub const PSEUDO_PROP_TYPE: &str = "type";

// ---------------------------------------------------------------- 解析

/// 词法单元。
#[derive(Debug, Clone, PartialEq)]
enum Token {
    /// 标识符（属性名 / `has` / `AND` / `OR` / `NOT`）。
    Ident(String),
    /// 字符串字面量（已解转义）。
    Str(String),
    /// 数字字面量。
    Num(f64),
    /// 比较算子。
    Op(CompareOp),
    /// 左括号。
    LParen,
    /// 右括号。
    RParen,
}

/// 词法分析器 —— 把文本切成 token。
struct Lexer<'a> {
    src: &'a str,
    bytes: &'a [u8],
    pos: usize,
}

impl<'a> Lexer<'a> {
    fn new(src: &'a str) -> Self {
        Self {
            src,
            bytes: src.as_bytes(),
            pos: 0,
        }
    }

    fn syntax(&self, reason: &str) -> FilterError {
        FilterError::Syntax {
            pos: self.pos,
            reason: reason.to_owned(),
        }
    }

    ///  peek 当前字符（不消费）—— 用于识别 `today+7d` 这种紧贴写法。
    fn peek_char(&self) -> Option<u8> {
        self.bytes.get(self.pos).copied()
    }

    /// 跳��空白。
    fn skip_ws(&mut self) {
        while self.pos < self.bytes.len() && self.bytes[self.pos].is_ascii_whitespace() {
            self.pos += 1;
        }
    }

    /// 取下一个 token。
    fn next_token(&mut self) -> Result<Option<Token>, FilterError> {
        self.skip_ws();
        if self.pos >= self.bytes.len() {
            return Ok(None);
        }
        let c = self.bytes[self.pos];
        match c {
            b'(' => {
                self.pos += 1;
                Ok(Some(Token::LParen))
            }
            b')' => {
                self.pos += 1;
                Ok(Some(Token::RParen))
            }
            b'=' => {
                self.pos += 1;
                // ⚠️ **`==` 是 `=` 的别名** —— 用户写「等于」时最自然的写法就是 `==`
                //    （SQL / JS / Python 都这么写）。拒绝它只会让用户莫名其妙。
                if self.pos < self.bytes.len() && self.bytes[self.pos] == b'=' {
                    self.pos += 1;
                }
                Ok(Some(Token::Op(CompareOp::Eq)))
            }
            b'!' => {
                if self.pos + 1 < self.bytes.len() && self.bytes[self.pos + 1] == b'=' {
                    self.pos += 2;
                    Ok(Some(Token::Op(CompareOp::Ne)))
                } else {
                    Err(self.syntax("`!` 后面必须是 `=`"))
                }
            }
            b'<' => {
                self.pos += 1;
                if self.pos < self.bytes.len() && self.bytes[self.pos] == b'=' {
                    self.pos += 1;
                    Ok(Some(Token::Op(CompareOp::Le)))
                } else {
                    Ok(Some(Token::Op(CompareOp::Lt)))
                }
            }
            b'>' => {
                self.pos += 1;
                if self.pos < self.bytes.len() && self.bytes[self.pos] == b'=' {
                    self.pos += 1;
                    Ok(Some(Token::Op(CompareOp::Ge)))
                } else {
                    Ok(Some(Token::Op(CompareOp::Gt)))
                }
            }
            b'"' => Ok(Some(self.lex_string()?)),
            b'-' | b'0'..=b'9' => Ok(Some(self.lex_number()?)),
            c if c.is_ascii_alphabetic() || c == b'_' => Ok(Some(self.lex_ident()?)),
            _ => Err(self.syntax(&format!("无法识别的字符 `{}`", c as char))),
        }
    }

    /// 读字符串字面量（支持 `\"` 与 `\\` 转义）。
    fn lex_string(&mut self) -> Result<Token, FilterError> {
        self.pos += 1; // 开头的 `"`
        let mut out = String::new();
        while self.pos < self.bytes.len() {
            let c = self.bytes[self.pos];
            match c {
                b'"' => {
                    self.pos += 1;
                    return Ok(Token::Str(out));
                }
                b'\\' => {
                    self.pos += 1;
                    if self.pos >= self.bytes.len() {
                        return Err(self.syntax("转义符后面没有字符"));
                    }
                    let esc = self.bytes[self.pos];
                    out.push(match esc {
                        b'n' => '\n',
                        b't' => '\t',
                        other => other as char,
                    });
                    self.pos += 1;
                }
                _ => {
                    // ⚠️ **多字节 UTF-8 按字符推进** —— 按字节推进会截断中文
                    let ch = self.src[self.pos..].chars().next().unwrap_or('\u{fffd}');
                    out.push(ch);
                    self.pos += ch.len_utf8();
                }
            }
        }
        Err(self.syntax("字符串没有闭合"))
    }

    /// 读数字字面量。
    fn lex_number(&mut self) -> Result<Token, FilterError> {
        let start = self.pos;
        if self.bytes[self.pos] == b'-' {
            self.pos += 1;
        }
        while self.pos < self.bytes.len() && self.bytes[self.pos].is_ascii_digit() {
            self.pos += 1;
        }
        if self.pos < self.bytes.len() && self.bytes[self.pos] == b'.' {
            self.pos += 1;
            while self.pos < self.bytes.len() && self.bytes[self.pos].is_ascii_digit() {
                self.pos += 1;
            }
        }
        self.src[start..self.pos]
            .parse::<f64>()
            .map(Token::Num)
            .map_err(|_| self.syntax("数字字面量格式非法"))
    }

    /// 读标识符。
    fn lex_ident(&mut self) -> Result<Token, FilterError> {
        let start = self.pos;
        while self.pos < self.bytes.len()
            && (self.bytes[self.pos].is_ascii_alphanumeric() || self.bytes[self.pos] == b'_')
        {
            self.pos += 1;
        }
        Ok(Token::Ident(self.src[start..self.pos].to_owned()))
    }
}

/// 相对日期基准 —— filter 里的 `today` / `week_start` / `week_end`（V2.124）。
///
/// ⚠️ 它们**不是属性名** —— 是求值时按「今天」算出来的日期（`SPEC-core-model.md` §11.2.2）。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum RelativeBase {
    /// `today` —— 今天。
    Today,
    /// `week_start` —— 今天所在自然周的**周一**（一周从周一开始）。
    WeekStart,
    /// `week_end` —— 今天所在自然周的**周日**。
    WeekEnd,
}

/// 标识符 → 相对日期基准（不是基准时返回 `None`）。
fn relative_base_of(name: &str) -> Option<RelativeBase> {
    if name.eq_ignore_ascii_case("today") {
        Some(RelativeBase::Today)
    } else if name.eq_ignore_ascii_case("week_start") {
        Some(RelativeBase::WeekStart)
    } else if name.eq_ignore_ascii_case("week_end") {
        Some(RelativeBase::WeekEnd)
    } else {
        None
    }
}

/// 语法分析器 —— 递归下降。
struct Parser<'a> {
    lexer: Lexer<'a>,
    /// 预读的 token。
    lookahead: Option<Token>,
    /// 位置（用于报错）。
    pos: usize,
}

impl<'a> Parser<'a> {
    fn new(src: &'a str) -> Self {
        Self {
            lexer: Lexer::new(src),
            lookahead: None,
            pos: 0,
        }
    }

    fn syntax(&self, reason: &str) -> FilterError {
        FilterError::Syntax {
            pos: self.pos,
            reason: reason.to_owned(),
        }
    }

    /// 取下一个 token（带预读）。
    fn advance(&mut self) -> Result<Option<Token>, FilterError> {
        if let Some(t) = self.lookahead.take() {
            return Ok(Some(t));
        }
        let t = self.lexer.next_token()?;
        if t.is_some() {
            self.pos = self.lexer.pos;
        }
        Ok(t)
    }

    /// 预读一个 token（不消费）。
    fn peek(&mut self) -> Result<Option<&Token>, FilterError> {
        if self.lookahead.is_none() {
            self.lookahead = self.lexer.next_token()?;
        }
        Ok(self.lookahead.as_ref())
    }

    /// 解析整个表达式。
    fn parse(&mut self) -> Result<FilterExpr, FilterError> {
        let expr = self.parse_or()?;
        if self.peek()?.is_some() {
            return Err(self.syntax("表达式后面有多余的内容"));
        }
        Ok(expr)
    }

    /// `or_expr := and_expr ( "OR" and_expr )*`
    fn parse_or(&mut self) -> Result<FilterExpr, FilterError> {
        let mut items = vec![self.parse_and()?];
        while let Some(Token::Ident(kw)) = self.peek()? {
            if !kw.eq_ignore_ascii_case("OR") {
                break;
            }
            self.advance()?;
            items.push(self.parse_and()?);
        }
        if items.len() == 1 {
            Ok(items.pop().expect("刚 push 过"))
        } else {
            Ok(FilterExpr::Or(items))
        }
    }

    /// `and_expr := not_expr ( "AND" not_expr )*`
    fn parse_and(&mut self) -> Result<FilterExpr, FilterError> {
        let mut items = vec![self.parse_not()?];
        while let Some(Token::Ident(kw)) = self.peek()? {
            if !kw.eq_ignore_ascii_case("AND") {
                break;
            }
            self.advance()?;
            items.push(self.parse_not()?);
        }
        if items.len() == 1 {
            Ok(items.pop().expect("刚 push 过"))
        } else {
            Ok(FilterExpr::And(items))
        }
    }

    /// `not_expr := [ "NOT" ] atom`
    fn parse_not(&mut self) -> Result<FilterExpr, FilterError> {
        if let Some(Token::Ident(kw)) = self.peek()? {
            if kw.eq_ignore_ascii_case("NOT") {
                self.advance()?;
                let inner = self.parse_not()?;
                return Ok(FilterExpr::Not(Box::new(inner)));
            }
        }
        self.parse_atom()
    }

    /// 解析「左值是相对日期基准」的比较 —— `today <= due` 这类等价写法。
    ///
    /// ⚠️ 这类写法**语义上要左右互换**（基准在左边）→ 这里把它转成
    ///    `due >= today`（运算符也要跟着反）。
    fn parse_relative_literal(
        &mut self,
        already_consumed: bool,
        base: RelativeBase,
    ) -> Result<FilterExpr, FilterError> {
        let literal = self.parse_relative_value(already_consumed, base)?;
        let op = match self.advance()? {
            Some(Token::Op(op)) => op,
            _ => return Err(self.syntax("相对日期基准后面必须是比较算子")),
        };
        let key = match self.advance()? {
            Some(Token::Ident(k)) => k,
            _ => return Err(self.syntax("相对日期基准后面必须是属性名")),
        };
        let flipped = match op {
            CompareOp::Eq => CompareOp::Eq,
            CompareOp::Ne => CompareOp::Ne,
            CompareOp::Lt => CompareOp::Gt,
            CompareOp::Le => CompareOp::Ge,
            CompareOp::Gt => CompareOp::Lt,
            CompareOp::Ge => CompareOp::Le,
        };
        Ok(FilterExpr::Compare {
            key,
            op: flipped,
            literal,
        })
    }

    /// 解析 `today` / `today+7d` / `week_start` / `week_end`（可带 `+N d` 偏移）。
    ///
    /// @param already_consumed 基准关键字这个 token 是否**已经被消费**
    ///    （左值场景是 true —— 调用方已 advance 掉；右值场景是 false —— 只 peek 过）
    fn parse_relative_value(
        &mut self,
        already_consumed: bool,
        base: RelativeBase,
    ) -> Result<Literal, FilterError> {
        if !already_consumed {
            // 只 peek 过 → 先消费它
            self.advance()?;
        }
        // 后面可能紧贴 `+7d`（无空格）
        let mut chars = String::new();
        while let Some(c) = self.lexer.peek_char() {
            if c == b'+' || c.is_ascii_digit() || c == b'd' {
                chars.push(c as char);
                self.lexer.pos += 1;
            } else {
                break;
            }
        }
        let days = if chars.is_empty() {
            None
        } else {
            let spec = chars
                .strip_prefix('+')
                .ok_or_else(|| self.syntax("日期偏移必须写成 `+N d`"))?;
            let spec = spec
                .strip_suffix('d')
                .ok_or_else(|| self.syntax("日期偏移必须以 `d` 结尾（如 `+7d`）"))?;
            let days: i64 = spec
                .parse()
                .map_err(|_| self.syntax("日期偏移的天数必须是整数"))?;
            Some(days)
        };
        Ok(match (base, days) {
            (RelativeBase::Today, None) => Literal::Today,
            (RelativeBase::Today, Some(n)) => Literal::TodayPlusDays(n),
            // ⚠️ V2.124：自然周基准（`week_start` = 本周一 / `week_end` = 本周日）
            (RelativeBase::WeekStart, n) => Literal::WeekStart(n.unwrap_or(0)),
            (RelativeBase::WeekEnd, n) => Literal::WeekEnd(n.unwrap_or(0)),
        })
    }

    /// `atom := "(" filter ")" | prop_condition | has_prop`
    fn parse_atom(&mut self) -> Result<FilterExpr, FilterError> {
        match self.peek()? {
            Some(Token::LParen) => {
                self.advance()?;
                let inner = self.parse_or()?;
                match self.advance()? {
                    Some(Token::RParen) => Ok(inner),
                    _ => Err(self.syntax("括号没有闭合")),
                }
            }
            Some(Token::Ident(name)) => {
                let name = name.clone();
                self.advance()?;
                if name.eq_ignore_ascii_case("has") {
                    // `has_prop := "has" <prop_key>`
                    let key = match self.advance()? {
                        Some(Token::Ident(k)) => k,
                        _ => return Err(self.syntax("`has` 后面必须是属性名")),
                    };
                    return Ok(FilterExpr::Has { key });
                }
                // ⚠️ **`today` / `today+N d` / `week_start` / `week_end` 是相对日期基准**，
                //    不是普通属性名。它们的右边**没有比较算子**（`due <= today` 里的
                //    `today` 是右值）。这里处理的是「基准出现在左值位置」的情况 ——
                //    预置视图里基准只出现在右边，但用户手写 filter 可能写成
                //    `today <= due`（等价写法）→ 允许，且求值时左右互换。
                if let Some(base) = relative_base_of(&name) {
                    // ⚠️ `already_consumed = true` —— 上面那行 `self.advance()` 已消费掉
                    //    基准关键字这个 token；再消费一次就会读到**下一个** token。
                    return self.parse_relative_literal(true, base);
                }
                let op = match self.advance()? {
                    Some(Token::Op(op)) => op,
                    _ => return Err(self.syntax(&format!("属性 `{name}` 后面必须是比较算子"))),
                };
                // ⚠️ **`today` / `today+N d` / `week_start` / `week_end`** —— 相对日期基准
                //    （§11.2.2 的预置视图用它 · V2.124 加自然周基准）。
                //    先单独判出来：`peek()` 的借用不能带进下面的 `advance()`。
                let rel_base = match self.peek()? {
                    Some(Token::Ident(kw)) => relative_base_of(kw),
                    _ => None,
                };
                let literal = if let Some(base) = rel_base {
                    // ⚠️ 这里只 peek 过 → 还没消费
                    self.parse_relative_value(false, base)?
                } else {
                    match self.peek()? {
                        Some(Token::Str(s)) => {
                            let s = s.clone();
                            self.advance()?;
                            Literal::Str(s)
                        }
                        Some(Token::Num(n)) => {
                            let n = *n;
                            self.advance()?;
                            Literal::Num(n)
                        }
                        Some(Token::Ident(kw)) if kw.eq_ignore_ascii_case("true") => {
                            self.advance()?;
                            Literal::Bool(true)
                        }
                        Some(Token::Ident(kw)) if kw.eq_ignore_ascii_case("false") => {
                            self.advance()?;
                            Literal::Bool(false)
                        }
                        _ => return Err(self.syntax(&format!("属性 `{name}` 后面必须是字面量"))),
                    }
                };
                Ok(FilterExpr::Compare {
                    key: name,
                    op,
                    literal,
                })
            }
            _ => Err(self.syntax("这里应该是属性条件或括号")),
        }
    }
}

/// 解析 filter 表达式。
///
/// @param src 表达式文本
///
/// # 错误
///
/// 语法错误 → [`FilterError::Syntax`]。
pub fn parse(src: &str) -> Result<FilterExpr, FilterError> {
    Parser::new(src).parse()
}

/// 解析并**校验** filter 表达式 —— 引用的属性必须存在。
///
/// ⚠️ **这是 §11.2.2 约束 2 的落点**：filter 引用的 `prop_key` 必须在
///    **当前可见的类型定义**里存在 → 否则**显式报错，不静默忽略**（用例 16）。
///
/// @param src 表达式文本
/// @param visible_types 当前可见的类型定义（**其属性的并集**就是合法属性集）
///
/// # 错误
///
/// 语法错误 → [`FilterError::Syntax`]；
/// 引用未知属性 → [`FilterError::UnknownProp`]。
pub fn parse_checked(src: &str, visible_types: &[&TypeDef]) -> Result<FilterExpr, FilterError> {
    let expr = parse(src)?;
    check_props(&expr, visible_types)?;
    Ok(expr)
}

/// 递归校验表达式里引用的属性都存在。
fn check_props(expr: &FilterExpr, visible_types: &[&TypeDef]) -> Result<(), FilterError> {
    match expr {
        FilterExpr::Or(items) | FilterExpr::And(items) => {
            for item in items {
                check_props(item, visible_types)?;
            }
            Ok(())
        }
        FilterExpr::Not(inner) => check_props(inner, visible_types),
        FilterExpr::Has { key } => {
            if prop_exists(key, visible_types) {
                Ok(())
            } else {
                Err(FilterError::UnknownProp { key: key.clone() })
            }
        }
        FilterExpr::Compare {
            key,
            literal,
            ..
        } => {
            if !prop_exists(key, visible_types) {
                return Err(FilterError::UnknownProp { key: key.clone() });
            }
            // ⚠️ **字面量类型必须与属性的 `value_type` 一致**（V2.26 澄清）——
            //    `Num` 属性与字符串字面量比较要**报错**，不能「转换后比」也不能
            //    「静默返回 false」（那会让用户以为「没匹配」而不是「写错了」）。
            if let Some(expected) = prop_value_type(key, visible_types) {
                literal
                    .to_value(key, expected, "1970-01-01")
                    .map(|_| ())
                    .map_err(|e| match e {
                        FilterError::TypeMismatch { .. } => e,
                        // ⚠️ 日期基准格式问题在这里不该出现（用的是合法基准）→ 归为类型错误
                        _ => FilterError::TypeMismatch {
                            key: key.clone(),
                            expected,
                            got: literal.kind(),
                        },
                    })?;
            }
            Ok(())
        }
    }
}

/// 取属性的 `value_type`（`type` 是伪属性 → `Text`）。
fn prop_value_type(key: &str, visible_types: &[&TypeDef]) -> Option<ValueType> {
    if key == PSEUDO_PROP_TYPE {
        return Some(ValueType::Text);
    }
    visible_types
        .iter()
        .find_map(|t| t.prop(key).map(|p| p.value_type))
}

/// 属性是否存在（`type` 是伪属性，永远存在）。
fn prop_exists(key: &str, visible_types: &[&TypeDef]) -> bool {
    if key == PSEUDO_PROP_TYPE {
        return true;
    }
    visible_types
        .iter()
        .any(|t| t.prop(key).is_some())
}

// ---------------------------------------------------------------- 求值

/// 求值所需的上下文 —— 块 + 它的属性。
pub trait FilterContext {
    /// 块的类型 ID。
    fn type_id(&self) -> &str;
    /// 取块上某个属性的**当前值**（`None` = 属性不存在或已被墓碑删除）。
    fn prop(&self, key: &str) -> Option<Value>;
    /// 块的类型定义（用于取属性的 `value_type`）。
    fn type_def(&self) -> Option<&TypeDef>;
}

/// 求值一个 filter 表达式。
///
/// ⚠️ **属性不存在 → 条件为假**（`has` 为假、比较为假）。
///    这与「静默忽略不存在的属性」**不是一回事** —— 那条约束说的是
///    **解析期**必须报错（[`parse_checked`]）；运行期属性被删掉了就该不匹配。
///
/// @param expr 表达式
/// @param ctx 求值上下文
/// @param today 「今天」—— 用于日期比较的基准（ISO8601 日期字符串）
///
/// # 错误
///
/// 无。求值**不失败** —— 类型不匹配在解析期就已被 [`parse_checked`] 拦下。
#[must_use]
pub fn eval(expr: &FilterExpr, ctx: &dyn FilterContext, today: &str) -> bool {
    match expr {
        FilterExpr::Or(items) => items.iter().any(|i| eval(i, ctx, today)),
        FilterExpr::And(items) => items.iter().all(|i| eval(i, ctx, today)),
        FilterExpr::Not(inner) => !eval(inner, ctx, today),
        FilterExpr::Has { key } => lookup(ctx, key).is_some(),
        FilterExpr::Compare { key, op, literal } => {
            let Some(value) = lookup(ctx, key) else {
                return false;
            };
            // ⚠️ **伪属性 `type` 没有 `PropDef`** —— 它的值是块的 `type_id`（字符串）
            let expected = if key == PSEUDO_PROP_TYPE {
                ValueType::Text
            } else {
                let Some(def) = ctx.type_def() else {
                    return false;
                };
                let Some(prop) = def.prop(key) else {
                    return false;
                };
                prop.value_type
            };
            let Ok(right) = literal.to_value(key, expected, today) else {
                // ⚠️ 理论上不会走到（解析期已校验）→ 保守返回 false
                return false;
            };
            op.apply(&value, &right)
        }
    }
}

/// 取属性值 —— `type` 是伪属性（映射到块的 `type_id`）。
fn lookup(ctx: &dyn FilterContext, key: &str) -> Option<Value> {
    if key == PSEUDO_PROP_TYPE {
        return Some(Value::Text(ctx.type_id().to_owned()));
    }
    ctx.prop(key)
}

/// 预置视图 —— **本质是预置 filter**（§11.2.2）。
///
/// ⚠️ 「最近」**不是 filter** —— 它是「按 `updated_at` 倒序取 N 条」的时间窗视图，
///    没有条件可比 → 单列在 [`PresetView::Kind::Recent`]。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PresetView {
    /// 按 filter 过滤。
    Filter {
        /// 视图 ID（路由用）。
        id: &'static str,
        /// 显示名。
        label: &'static str,
        /// 过滤表达式（**不含日期基准的部分** —— 日期在求值时注入）。
        expr: &'static str,
    },
    /// 最近（按更新时间倒序）。
    Recent {
        /// 视图 ID（路由用）。
        id: &'static str,
        /// 显示名。
        label: &'static str,
    },
}

impl PresetView {
    /// 视图 ID（路由用）。
    #[must_use]
    pub fn id(&self) -> &'static str {
        match self {
            Self::Filter { id, .. } | Self::Recent { id, .. } => id,
        }
    }

    /// 显示名。
    #[must_use]
    pub fn label(&self) -> &'static str {
        match self {
            Self::Filter { label, .. } | Self::Recent { label, .. } => label,
        }
    }
}

/// 全部预置视图（权威清单 —— `SPEC-core-model.md` §11.2.2）。
///
/// ⚠️ 顺序 = UI 里的展示顺序。
pub const PRESET_VIEWS: &[PresetView] = &[
    PresetView::Filter {
        id: "inbox",
        label: "收集箱",
        expr: "status == \"inbox\"",
    },
    PresetView::Filter {
        id: "today",
        label: "今天",
        expr: "has due AND due <= today AND status != \"done\"",
    },
    PresetView::Filter {
        id: "week",
        label: "本周到期",
        // ⚠️ **V2.124：现实中的自然周**（周一 ~ 周日 · 含本周已过去的日期）——
        //    原来是滚动 7 天（`due > today AND due <= today+7d`），会把**下周一**算进来
        //    （owner：「本周到期就是现实中的本周，不是在此基础上加七天」）。
        expr: "has due AND due >= week_start AND due <= week_end AND status != \"done\"",
    },
    PresetView::Filter {
        id: "overdue",
        label: "已逾期",
        expr: "has due AND due < today AND status != \"done\"",
    },
    PresetView::Filter {
        id: "no_due",
        label: "无日期",
        expr: "NOT has due AND status != \"done\"",
    },
    PresetView::Filter {
        id: "done",
        label: "已完成",
        expr: "status == \"done\"",
    },
    PresetView::Filter {
        id: "by_type",
        label: "按类型",
        expr: "type == \"todo\"",
    },
    PresetView::Recent {
        id: "recent",
        label: "最近",
    },
];

/// 按 ID 取预置视图。
#[must_use]
pub fn preset_view(id: &str) -> Option<&'static PresetView> {
    PRESET_VIEWS.iter().find(|v| v.id() == id)
}


// ---------------------------------------------------------------- 日期算术

/// 在 ISO 日期（`YYYY-MM-DD`）上加天数。
///
/// ⚠️ **纯算法实现** —— `core-model` 是**纯逻辑层**（无 IO、无 OS 依赖），
///    引入日期库会破坏这个约束。用 Howard Hinnant 的「days from civil」算法
///    （公历 ↔ 儒略日序数的标准换算）。
///
/// @param iso ISO 日期字符串（`YYYY-MM-DD`）
/// @param days 要加的天数（可为负）
///
/// @returns 加完后的 ISO 日期；**输入格式非法时返回 `None`**
#[must_use]
pub fn add_days(iso: &str, days: i64) -> Option<String> {
    let (y, m, d) = parse_iso_date(iso)?;
    let z = days_from_civil(y, m, d) + days;
    let (y2, m2, d2) = civil_from_days(z);
    Some(format!("{y2:04}-{m2:02}-{d2:02}"))
}

/// `today` 所在**自然周**（周一为一周开始）的起止日期 —— `(本周一, 本周日)`。
///
/// ⚠️ **V2.124**：给 filter 表达式加 `week_start` / `week_end` 两个相对日期基准
///    （「本周到期」= 截止日落在自然周内，不是滚动 7 天）。日期库仍**不引入**
///    （`core-model` 是纯逻辑层）—— 星期由儒略日序数算出来：
///    1970-01-01（序数 0）是**周四** → `(z + 3) mod 7` 就是「周一 = 0」的星期号。
///
/// @param today ISO 日期（`YYYY-MM-DD`）
/// @returns `(周一, 周日)`；**输入格式非法时返回 `None`**
///
/// 例：`2026-12-24`（周四）→ `("2026-12-21", "2026-12-27")`；
///    `2026-12-28`（周一）→ `("2026-12-28", "2027-01-03")`（跨年）。
#[must_use]
pub fn week_bounds(today: &str) -> Option<(String, String)> {
    let (y, m, d) = parse_iso_date(today)?;
    let z = days_from_civil(y, m, d);
    // 周一 = 0 … 周日 = 6（`rem_euclid` 让 1970 之前的负数也对）
    let weekday_mon0 = (z + 3).rem_euclid(7);
    let monday = z - weekday_mon0;
    let (y1, m1, d1) = civil_from_days(monday);
    let (y2, m2, d2) = civil_from_days(monday + 6);
    Some((
        format!("{y1:04}-{m1:02}-{d1:02}"),
        format!("{y2:04}-{m2:02}-{d2:02}"),
    ))
}

/// 解析 ISO 日期 → `(年, 月, 日)`。
fn parse_iso_date(iso: &str) -> Option<(i64, i64, i64)> {
    let bytes = iso.as_bytes();
    if bytes.len() != 10 || bytes[4] != b'-' || bytes[7] != b'-' {
        return None;
    }
    let y: i64 = iso[0..4].parse().ok()?;
    let m: i64 = iso[5..7].parse().ok()?;
    let d: i64 = iso[8..10].parse().ok()?;
    if !(1..=12).contains(&m) || !(1..=31).contains(&d) {
        return None;
    }
    Some((y, m, d))
}

/// 公历 → 儒略日序数（Howard Hinnant 算法）。
fn days_from_civil(y: i64, m: i64, d: i64) -> i64 {
    let y = if m <= 2 { y - 1 } else { y };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400;
    let mp = if m > 2 { m - 3 } else { m + 9 };
    let doy = (153 * mp + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe - 719_468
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
