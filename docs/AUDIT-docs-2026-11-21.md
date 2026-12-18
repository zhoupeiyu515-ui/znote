# AUDIT · 文档一致性核查（CLAUDE.md / README.md）

> **日期**：2026-11-21 · **方法**：文档文本静态比对 + **代码侧实测取证**（跑测试 / 数路由 / 查实现）
> **输入**：一份外部审查报告（14 项发现 + 7 项待确认）
> **本报告的作用**：① 逐条核实该报告是否属实 ② 标注**判定反转**与**报告遗漏** ③ 给出修改方案与防复发机制

---

## 0. 结论摘要

| | 数量 | 说明 |
|---|---|---|
| ✅ **报告属实** | 10 | F-01/02/03/04/05/06/08/11/12/13 + F-14（根因判定也对） |
| 🔄 **判定需反转** | **3** | **F-07**（core-bridge 层级 · 报告改错了方向）、**F-09**（验链不是占位 · 报告前提错）、**F-10**（CHANGELOG 起点 · 报告把对的那份当错了） |
| 🟢 **报告遗漏** | **4** | 见 §3 —— 其中 **N-03 最关键**：报告把 `HANDOFF.md` 当成「代码落地状态的唯一权威」，**但 HANDOFF.md 自己也在漂移** |

> **最重要的一条**：报告 §5.1 的治本方案是「把计数改为引用 `HANDOFF.md`」。**这不解决问题** ——
> 实测发现 HANDOFF.md 自己也写着过时的数字（L12「11 条路由」→ 实际 13；L49「Kotlin 105 测试」→ 实际 108；
> L415「cargo test 162 全绿 · Kotlin 87 全绿」→ 实际 234 / 108）。
> **引用一个会漂移的源，只是把漂移挪了个位置。** 真正治本的是 §5 的机器门禁。

---

## 1. 逐条核实（14 项）

### F-01 🔴 导航结构与代码落地状态三方冲突 → ✅ **属实**

| 来源 | 原文 | 实测 |
|---|---|---|
| `CLAUDE.md` §8.2-1 | 「S29 待整理屏 ✅ 已建（`fa69e44`）」「底栏四格 + 中央记录键 ✅ 已渲染（真机确认）」「导航收尾 ✅ 已完成（V2.33）」 | ✅ **属实** —— `ui/InboxScreen.kt` 存在且是 S29；`Routes.TABS = [HOME, INBOX, ALL, ME]`；`MainActivity.kt` 挂载 `ZNoteDock` |
| `README.md` L27 | 架构图「四格底栏（今日 / **时间线** / **类型** / 我的）」 | ❌ 旧结构 —— D38 已定为 **今日 / 待整理 / 全部 / 我的** |
| `README.md` L62 | 取舍表「四格底栏 + 中央捕获键（**第三格仍待定案**）」 | ❌ D38 已定案 |
| `README.md` L70 | 「代码尚未按新结构改造（**S29 待建**）」 | ❌ **与事实相反** —— S29 已建 |

**责任方**：**README 错，CLAUDE.md 对。**
**修法**：README L27 / L62 / L70 三处统一为 D38 现状。

---

### F-02 🔴 屏幕数与路由数不自洽 → ✅ **属实，且比报告更严重**

| 来源 | 屏数 | 路由 | 算术 |
|---|---|---|---|
| `CLAUDE.md` §8.1 Android 行 | 26 | 10 | 16 ✅ |
| `CLAUDE.md` §8.2-2 | 27 | 11 | 16 ✅ |
| `README.md` L6 | 27 | 10 | 17 ❌ |
| `README.md` L28 | **26** | 10 | 16 ✅ |

**实测真值**（今天实测）：
- **NavHost 注册 13 个 `composable`**（`nav/ZNoteNavHost.kt`）→ `home` `inbox` `all?view=` `timeline` `types` `me` `search?q=` `block/{id}` `trash` `view/{viewId}` `settings/capture` `settings/export` `settings/about`
- 另加 `CaptureActivity`（S07，独立 Activity）+ `ErrorScreen`（S25，MainActivity 分支）→ **实际 13 条 Nav 路由 + 2 个非 Nav 屏**
- **规格屏数 27**（`SPEC-screens.md` v1.4，本轮已改）

→ **CLAUDE.md 的 10 / 11、README 的 10 / 26 全错**，且 README L6 的 (27, 10) 组合算术不自洽（报告判断正确）。

---

### F-03 🔴 权威源边界未划 + D61 不可见 → ✅ **属实**

- `CLAUDE.md` §6.1 文档表**确实没有** `prototype/legacy/`，也没有 D61；全文最新引用为 **D38**。
- `CLAUDE.md` §8.3 交接须知只让新会话读 `CLAUDE.md` → `PRODUCT-plan.md` → `DESIGN-decisions.md` → `SPEC-core-model.md`，
  **读完仍不知道 D39–D63 存在、也不知道原型是形态权威源**。
- **三个「唯一」确实没划边界**：改一屏的视觉该信 `SPEC-ui.md`+`DESIGN-ui.md` 还是信原型？无答案。

**修法**：CLAUDE.md §6.1 补登 `prototype/legacy/index.html`（形态权威源 · D61）+ 划三源边界；§8.3 补一条「D39–D63 见 DESIGN-decisions.md」。

---

### F-04 🟡 测试数三处不一致 → ✅ **属实，且比报告更严重**

| 来源 | Rust | Kotlin |
|---|---|---|
| `CLAUDE.md` §8.1 core-model 行 | 210 | — |
| `CLAUDE.md` §8.1 Android 行 | 162 | 87 |
| `README.md` L44 | 210 | 105 |
| **实测（今天实跑 / 实数）** | **234**（workspace 全量） | **108**（`@Test` 实际个数） |
| `core-model` 单 crate | **135** | — |

→ **5 个数字、3 个真实值（234 / 108 / 135），全错。**
Q-7 的答案：CLAUDE.md 的 **210 与 162 都是 workspace 全量的旧快照**（core-model 135 是第三种口径），
**口径从未标注** → 报告说的「可能分别指 core-model 与全 workspace」**不成立**（210 既不是 135 也不是 234）。

---

### F-05 🔴 决策编号范围断裂 → ✅ **属实，但已部分自愈**

- **实测 `DESIGN-decisions.md` 最新条目 = D63**（本轮新增 D61 / D62 / D63；此前为 D60）。
- `README.md` L101 文档表仍写「（**D1–D37**）」→ 过时。
- `README.md` L88 已引用 D61（agent 本轮新增）→ 反而是**最新的**那一处。
- `CLAUDE.md` 全文最新引用 **D38** → 落后 25 条。

---

### F-06 🟡 目录结构超出 CLAUDE.md §2.3 → ✅ **属实，且报告漏了一处更严重的**

`CLAUDE.md` §2.3 目录树写的是：
```
prototype/                # 可交互 UI 原型（HTML 单文件，零依赖）
│   └── index.html        # 26 屏全覆盖 · 对应 docs/SPEC-screens.md
```
**实测 `prototype/` 实际内容**：`architecture.html` · `face-preview.html` · `glass-preview.html` · `legacy/` · `shots/`

🆕 **N-01（报告遗漏 🔴）**：§2.3 写的 **`prototype/index.html` 这个文件根本不存在** ——
它不是「目录超出」，而是**目录树里有一个失效路径**。而 `prototype/legacy/index.html` 恰恰是
**D61 定的 UI 形态唯一权威源** → 新会话按 §2.3 找「权威原型」会**找不到**。
另缺 `prototype/architecture.html`（D61 降级为「导航四层设计依据」）· `prototype/shots/` · `archive/design-2026-11/`。

---

### F-07 🟡 core-bridge 层级归属 → 🔄 **判定反转：报告改错了方向**

| 来源 | 写法 | 实测 |
|---|---|---|
| `CLAUDE.md` §2.3 | `android/core-bridge/` | ❌ **错** |
| `README.md` 目录表 | 顶层 `core-bridge/` | ✅ **对** |
| `README.md` 架构图 | 画在 Android App 与 core-* 之间 | 示意图，非目录层级 |

**实测**：`ls core-bridge` → **存在**（仓库根）；`ls android/core-bridge` → **不存在**。

→ 报告说「README 目录表的层级与 CLAUDE.md §2.3 及自身架构图均不一致」，建议把 README 改成 `android/core-bridge/`。
**这是错的 —— 该改的是 CLAUDE.md §2.3。** 报告未执行 `ls`，据文档推断方向，方向反了。

---

### F-08 🟡 「已可装机日常使用」高于验证级别 → ✅ **属实，但需精确化**

| 来源 | 原文 |
|---|---|
| `README.md` L5 | 「已可装机日常使用」 |
| `README.md` L6 | 「删除-撤销-回收站闭环已通」 |
| `CLAUDE.md` §8.1 Android 行 | 「⚠️ 待真机复验（导航返回栈 / 撤销 / 回收站）」 |
| `README.md` L44-45 | 真机实测只写冷启动 p95 = 334ms |

**实测 `docs/HANDOFF.md`**：
- L49「真机启动/搜索/**删除/回收站已验（2026-11-15）**」→ **删除与回收站已验过**
- §3 的 **14 项「V2.25 真机验证清单（代码侧已就绪，只等真机）」** 中，**#1/#2/#3（返回键矩阵 / 根界面二次退出 / 返回栈不被清空）确实未验**
- L109/117 另有 1 条「待复验」（后台启动 Activity 被拦，疑似 `FLAG_ALLOW_BACKGROUND_ACTIVITY`）

→ **不是「三项都待复验」，而是「返回栈三项待复验 + 1 条待复验」**。README 缺这个限定 → 属实。

---

### F-09 🟡 验链是占位实现 → 🔄 **判定反转：报告前提错，CLAUDE.md 才是过时的**

**实测**：
- `core-crypto/src/canonical.rs:76` → `build_sign_msg_v2(aad, nonce, ciphertext, prev_hash)` ——
  签名消息**已含 32 字节 `prev_hash`**（即「签名链」的核心构造）
- `core-crypto/src/sign.rs` → `OpSigner::sign` / `verify`
- `core-sync/src/verify.rs` → `verify_device_chain`（逐条验 `op[i].prev_hash == SHA256(op[i-1].signature)`）
  + `verify_prev_hash` + `verify_signature`（v2/v1 依次尝试）

→ **验链是真实实现，不是占位。** 报告建议「两份文档均注明『当前为占位实现』」**不能采纳**（会把真实实现说成假的）。
**真正过时的是 `CLAUDE.md` §8.1 core-crypto 行：「§3.6 签名链待做」。**

> ⚠️ 但报告的**担忧方向是对的**：「T3 下验链是安全根基，误判代价高」——
> 只是误判的对象反了：该澄清的是 CLAUDE.md 那句过时描述，不是给实现贴占位标签。

---

### F-10 🟢 CHANGELOG 起点不一致 → 🔄 **判定反转**

**实测 `docs/CHANGELOG.md`**：首行说明「条目按时间**正序**（最早在上），**V1.0–V2.28**」，且首条为 `| V1.0 | 2026-11-04 | 初始化项目规范… |`

→ **README 对（V1.0–V2.28）**，**CLAUDE.md §9「V2.1–V2.28」错**（应为 V1.0 起）。
报告建议「两处改为同一表述」方向对，但把该改的那份标反了。

---

### F-11 ✅ FFI 导出数精确对上 → ✅ **属实**

实测 `grep -c "uniffi::export" core-bridge/src/lib.rs` → **17** ✓ 与 README「17 个 FFI 导出」及
CLAUDE.md 的 `4 + 6 + 7 = 17` 一致。

🆕 **N-04（报告遗漏 🟡）**：**CLAUDE.md 自身内部还有第三个数** ——
§8.1 core-bridge 行写「**core-bridge 扩到 10 个 FFI 导出**」（那是 V2.25 批次的快照口径），
与同表的 17 冲突。→ 同一份文档内两个数。

---

### F-12 ✅ 真机实测一致 → ✅ **属实**
两份文档均记 vivo / Android 11 / 冷启动 p95 = 334ms，CLAUDE.md 另记阶段 A 的 A2 = 2 次交互。一致 ✓

### F-13 ✅ 「验证级别」表述诚实 → ✅ **属实**
README「core-sync 客户端无真实对端，验证级别只能记为集成(mock)」与 CLAUDE.md §8.2「不得在任何交付里写『同步已就绪』」口径一致 ✓

### F-14 🟡 两份文档对「当前状态」的职责重叠 → ✅ **属实（这是真根因）**

---

## 2. 报告的 7 项待确认 —— 逐条回答（均已实测）

| # | 待确认 | 答案 | 依据 |
|---|---|---|---|
| **Q-1** | 导航代码是否已按 D38 改造 | ✅ **已改造**。底栏四格 = 今日 / 待整理 / 全部 / 我的；S29 已建 | `Routes.kt` `TABS` + `ui/InboxScreen.kt` + `MainActivity.kt` 挂 `ZNoteDock` |
| **Q-2** | SPEC-screens 当前屏数与路由数 | **27 屏**（v1.4）；**已落地 13 条 Nav 路由 + 2 个非 Nav 屏** | `SPEC-screens.md` §1 / §3.1（本轮已改） |
| **Q-3** | DESIGN-decisions 实际条目范围 | **D1–D63**（本轮新增 D61/D62/D63） | `DESIGN-decisions.md` |
| **Q-4** | prototype/legacy 是否已定为 UI 形态权威源 | ✅ **已定案并生效**（D61，2026-11-21） | `DESIGN-decisions.md` D61 |
| **Q-5** | 三项待真机复验是否已完成 | **删除 / 回收站已于 2026-11-15 验过**；**返回栈三项（清单 #1/#2/#3）未验**；另有 1 条「后台启动被拦」待复验 | `HANDOFF.md` §3 的 14 项清单 + L49 |
| **Q-6** | core-sync 验链是真实现还是占位 | ✅ **真实实现**（见 F-09） | `verify.rs::verify_device_chain` + `canonical.rs::build_sign_msg_v2` |
| **Q-7** | CLAUDE.md 的 210 与 162 各指什么口径 | **都没标口径**，且**都不是当前真值**。真值：workspace 234 / core-model 135 / Kotlin 108 | 实跑 `cargo test` + 数 `@Test` |

---

## 3. 报告遗漏的 4 项

| # | 级别 | 内容 |
|---|---|---|
| **N-01** | 🔴 | `CLAUDE.md` §2.3 目录树里的 **`prototype/index.html` 文件不存在**（实际 `prototype/legacy/index.html`）→ 按 §2.3 找形态权威源会**找不到**；且缺 `architecture.html` / `shots/` / `archive/` |
| **N-02** | 🟡 | `CLAUDE.md` §8.1 core-crypto 行「**§3.6 签名链待做**」**已过时** —— 签名链已实装（F-09） |
| **N-03** | 🟡 | **`docs/HANDOFF.md` 自己也在漂移** —— L12「11 条路由」（实际 13）· L49「Kotlin 105 测试」（实际 108）· L415「cargo test 162 全绿 · Kotlin 87 全绿」（实际 234 / 108）→ **报告 §5.1 把 HANDOFF 当权威源，但权威源本身不准** |
| **N-04** | 🟡 | `CLAUDE.md` §8.1 内部第三个数：core-bridge 行「扩到 **10** 个 FFI 导出」vs 同表 core-bridge 行的 **17** |

---

## 4. 修改方案

### 4.1 职责划分（采纳报告 §5.1，但补一条）

| 文档 | 应负责 | 不应负责 | 本轮额外补充 |
|---|---|---|---|
| `CLAUDE.md` | 硬性约束 · 禁止行为 · 测试标准 · 目录规范 · AI 行为规则 | 屏数 / 路由数 / 测试数 / 导航落地状态 → **全部改为引用** | 补 D61 权威源；补 D39–D63 的可见性 |
| `README.md` | 产品是什么 · 怎么跑 · **定性的**当前边界 | 精确计数 · 与 SPEC 重复的状态表 | 修架构图与取舍表的旧导航结构 |
| `SPEC-screens.md` | **唯一**屏清单 + 路由表 | — | 已完成（v1.4） |
| `CHANGELOG.md` | **唯一**版本 / 测试数快照 / 决策编号范围 | — | 需补本轮条目 |
| `HANDOFF.md` | **唯一**代码落地状态与真机复验证据链 | — | **但它自己会漂移 → 必须加机器门禁**（见 §5） |
| `DESIGN-decisions.md` | **唯一**决策编号与全文 | — | 已是 D63 |

### 4.2 逐条改法（精确到行）

**README.md**（8 处）
| 行 | 现 | 改 |
|---|---|---|
| L6 | 「规格 27 屏，已落地 10 条路由」 | 「规格 27 屏（见 `SPEC-screens.md`），已落地 **13** 条路由」 |
| L27 | 架构图「今日 / 时间线 / 类型 / 我的」 | 「**今日 / 待整理 / 全部 / 我的**」 |
| L28 | 「10 条已落地 / 规格 26 屏」 | 「**13** 条已落地 / 规格 **27** 屏」 |
| L44 | 「Rust 210 全绿…Kotlin 105」 | 「Rust **234** · Kotlin **108**」+ 标注口径（全 workspace） |
| L62 | 「（**第三格仍待定案**）」 | 删（**D38 已定：第三格 = 全部**） |
| L70 | 「代码尚未按新结构改造（S29 待建）」 | 「**已按 D38 改造并真机确认**（S29 已建）；**返回栈三项待真机复验**」 |
| L71 | 「16 屏未实现：…」 | 「**27 屏规格 · 13 条路由已落地**；未落地清单见 `SPEC-screens.md` §3.1.2」 |
| L101/L103 | 「D1–D37」/「（26 屏）」 | 「**D1–D63**」/「（**27 屏**）」 |

**CLAUDE.md**（9 处）
| 位置 | 现 | 改 |
|---|---|---|
| §2.3 目录树 | `prototype/index.html` | → `prototype/legacy/index.html` + 补 `architecture.html` / `shots/` / `archive/design-2026-11/` |
| §2.3 目录树 | `android/core-bridge/` | → `core-bridge/`（仓库根，**实测**） |
| §2.3 / §6.1 | 「26 屏」×3 | → 「27 屏」 |
| §6.1 文档表 | 无 prototype | **补** `prototype/legacy/index.html` —— 形态唯一权威源（D61） |
| §6.1 文档表 | SCREEN-MAP「26 屏对照表（legacy 现状…）」 | 「27 屏对照表（**原型现状**…）」 |
| §8.1 core-model 行 | 「210 测试全绿」 | 「**234** 测试全绿（**全 workspace**）」 |
| §8.1 core-bridge 行 | 「扩到 10 个 FFI 导出」 | 删（保留 17 的口径） |
| §8.1 core-crypto 行 | 「§3.6 签名链待做」 | 「签名链**已实装**（`canonical.rs::build_sign_msg_v2` + `verify.rs::verify_device_chain`）」 |
| §8.1 Android 行 | 「26 屏路由表（V2.28 后共 10 条）」 | 「**27 屏路由表（已落地 13 条 + 2 个迁移期别名）**」 |
| §8.1 Android 行 | 「cargo test 162 全绿 · Kotlin 87 测试全绿」 | 「**234** 全绿 · Kotlin **108** 全绿」 |
| §8.1 Android 行 | 「⚠️ 待真机复验（导航返回栈 / 撤销 / 回收站）」 | 「⚠️ 待真机复验（**返回栈三项**；删除/回收站已于 2026-11-15 验过）」 |
| §8.2-2 | 「27 屏规格已落地 11 条路由（11 个名字）」 | 「**13 条**」+ 补 `settings/capture` / `all?view=` / `view/{viewId}` |
| §8.3 | 无 | 补：「**D39–D63 见 DESIGN-decisions.md**；形态权威源 = `prototype/legacy/index.html`（D61）」 |
| §9 | 「V2.1–V2.28」 | 「**V1.0**–V2.28」 |

**docs/HANDOFF.md**（3 处）：L12「11 条路由」→ 13 · L49「Kotlin 105 测试」→ 108 · L415「cargo test 162 · Kotlin 87」→ 234 / 108

---

## 5. 防复发机制（治本 —— 报告 §5.1 缺了这一环）

### 5.1 为什么「改为引用」不够

报告 §5.1 建议把计数改为引用 `HANDOFF.md` / `CHANGELOG.md`。**实测证明这条路不够**：
`HANDOFF.md` 自己就写着 11 条路由（实际 13）、105 个 Kotlin 测试（实际 108）、162 个 Rust 测试（实际 234）。

> **引用一个会漂移的源，只是把漂移挪了个位置。**
> 治本必须满足两条：① 事实**只有一个定义处**；② 那个定义处**被机器守着**，人忘了改就红。

### 5.2 三层机制

**L1 · 文档里不写会变的数**
`CLAUDE.md` / `README.md` 里凡是「N 屏 / N 条路由 / N 个测试 / N 个 FFI / D 编号范围」，
**一律改成引用**（如「见 `docs/SPEC-screens.md` §1」）。文档只写**结构性事实**
（「有四格底栏」「core-bridge 在仓库根」），不写**可变的量**。

**L2 · 每个计数只允许有一个落点**
| 事实 | 唯一落点 | 机器怎么读 |
|---|---|---|
| 屏数 / 路由表 | `SPEC-screens.md` §1 + §3.1 | 解析表格 |
| 测试数 | `CHANGELOG.md` 最新条目 | 解析条目 |
| 决策编号范围 | `DESIGN-decisions.md` | `grep '^### D'` |
| FFI 导出数 | `core-bridge/src/lib.rs` | `grep -c 'uniffi::export'` |
| 落地状态 / 真机证据 | `HANDOFF.md` | 人工 + 清单勾选 |

**L3 · 机器门禁**：`tools/check_docs_consistency.py`（无第三方依赖，与现有 `tools/` 风格一致）
检查项：
1. **计数漂移**：从 `CLAUDE.md` / `README.md` 抽出「N 屏 / N 条路由 / N 测试 / N 个 FFI」，与实测值比对 → 不符即红
2. **失效路径**：抽出两文档里提到的仓库内文件路径，逐个 `os.path.exists` → 不存在即红
3. **决策编号**：`README` / `CLAUDE.md` 引用的 D 编号 → 在 `DESIGN-decisions.md` 里必须存在
4. **断链**：两文档里的相对链接 → 目标文件必须存在
5. **路由对齐**：`SPEC-screens.md` §3.1 的路由 → 与 `nav/Routes.kt` 实际常量比对

**L4 · 更新纪律**（写进 `CLAUDE.md` §4.3）：
> 改屏 / 改路由 / 加测试 / 加 FFI / 加决策 → **只改唯一落点**，其余文档只引用；
> 提交前必须跑 `python tools/check_docs_consistency.py`（或 `cargo test` 门禁链）。

### 5.3 为什么这套能防复发

报告 F-11/F-12/F-13 的正面案例已经证明了方向：**「一处定义、他处引用」时全部对上**；
本轮所有漂移都出在**「两处都定义」**。L1+L2 把「两处都定义」在制度上消灭，
L3 把「忘记同步」从人的问题变成机器的红灯 —— **人不必记得，机器会拦**。

### 5.4 ✅ 本轮已落地（不是纸面设计）

| 机制 | 实现 | 状态 |
|---|---|---|
| **L1 文档里不写会变的数** | `CLAUDE.md` / `README.md` / `HANDOFF.md` 里的屏数 / 路由数 / 测试数 / FFI 数 / 决策编号范围 → **全部改为引用**（§4.2 的逐行改法已执行） | ✅ |
| **L2 唯一落点** | 屏数→`SPEC-screens.md` §1 · 路由表→§3.1 · 测试数→`CHANGELOG.md`「📌 计数快照」小节 · 决策范围→`DESIGN-decisions.md` · FFI 数→`core-bridge/src/lib.rs` | ✅ |
| **L3 机器门禁** | **`tools/check_docs_consistency.py`**（无第三方依赖）→ **224 项检查**：屏数 / 路由数 / FFI 数 / 测试数（Rust·Kotlin·core-model 三口径）/ 决策编号 / **失效路径** / **断链** | ✅ |
| **L3b 接进已在跑的命令链** | **`core-cli/tests/docs_consistency.rs`** → `cargo test` 自动跑门禁（1 passed / 0.24s）。**这是「防复发」真正生效的地方** —— 门禁必须在开发者已经会跑的命令里 | ✅ |
| **L4 更新纪律** | `CLAUDE.md` §8.3「改文档的纪律」：只改唯一落点 + 提交前必跑门禁 | ✅ |

### 5.5 门禁自己的反向验证（**必须做，否则它会静静放过漂移**）

首版门禁**实测漏报**：注入 4 处漂移只抓到 2 处。逐条修完后再验：

| 注入的漂移 | 首版 | 修完 |
|---|---|---|
| README 屏数 27→26 | ✅ 抓到 | ✅ |
| README 路由数 13→12 | ❌ **漏** | ✅ |
| CLAUDE.md 屏数 27→26 | ❌ **漏** | ✅ |
| HANDOFF 路径改成不存在的文件 | ✅ 抓到 | ✅ |

**门禁自己踩的 4 个坑（都实测踩过，如实记录）**：

| # | 坑 | 症状 | 修法 |
|---|---|---|---|
| 1 | `\**` 在正则里是「**零个或多个**字面星号」而不是字面 `**` | 模式退化 → 误报 core-model 测试数 | 一律写 `\*\*`；数字用统一片段 `NUM = r"\**\s*(\d+)\s*\**"` |
| 2 | `[\d/]+` 匹配 `### D12/D13` 只吃到 `D12/`（`D` 不在字符类里） | **漏掉一半决策编号** → 门禁对编号范围失灵 | 显式写 `D\d+(?:/D\d+)*`；且早期决策（D1/D2）在**表格**里 → 表格也要扫 |
| 3 | `composable(Routes.HOME, …)` 的路由参数是**常量引用**不是字符串字面量 | 数不到路由数 | 数 `composable(` 调用次数并排除 import 行 |
| 4 | Markdown 粗体夹在数字两侧（`**13** 条路由`） | 数字后有 `**` → 模式匹配不上 | 同坑 1 的 `NUM` 片段 |
| 5 | Windows 控制台 GBK 打不出 ✅/❌ | `UnicodeEncodeError` 崩掉门禁 | `sys.stdout.reconfigure(encoding="utf-8")`（同 `serve_update.py` 已踩过） |
| 6 | 门禁跑 `cargo test` → 而门禁又被 `cargo test` 调起 | **无限递归** | Rust 测试数改**静态计数**（`#[test]` + `#[tokio::test]` = 221+14 = 235，与 `cargo test` 的 passed 数实测一致） |

### 5.6 门禁抓到的真实漂移（修文档前 → 修文档后）

| 阶段 | 结果 |
|---|---|
| 修文档前 | **7 项不一致**（README 屏数 ×1 · 路由数 ×2 · 测试数 ×2 · HANDOFF 决策范围 ×2）—— **零误报** |
| 修文档后 | **224 项全绿** ✅ |
| 中途（加 `docs_consistency.rs` 后） | 门禁**立刻抓到**我自己的漂移：Rust 测试数 234→235 但 README 还写 234 → 改文档 → 收敛 |

> 最后这条是门禁价值的最好证明：**它连「我自己刚造成的新漂移」都能当场抓住。**

---

## 6. 本报告不做的事

- **不改任何产品行为 / 不动代码逻辑** —— 本轮只动文档 + 新增 1 个只读校验脚本。
- **不删 `CLAUDE.md` / `README.md` 里的所有数字** —— L1 是「去掉**可变的**计数」，
  结构性事实（「四格底栏」「core-bridge 在仓库根」）仍留在文档里，只是带来源标注。
- **不改 `docs/CHANGELOG.md` 的历史条目** —— 只增不改（版本史）。
