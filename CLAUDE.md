# Z-Note · 项目级规范

> **优先级声明**：本文件所有规则优先级高于 AI 默认行为。与全局 `C:\Users\wind\.claude\CLAUDE.md` 叠加生效，全局规则同样必须遵守。
> **框架来源**：`项目级_CLAUDE.md_标准完整框架.docx`（已按本项目裁剪重写）。第 2.2 / 2.3 / 3.4 / 5.3 / 6 / 7 / 8 节为本项目专用，与原框架的通用脚本项目内容不同。

---

## 一、项目总览（Project Overview）

### 1.1 项目简介

| 项 | 内容 |
|---|---|
| 项目名称 | Z-Note |
| 定位 | **个人自用工具**（非商业、非团队、非交付型项目） |
| 核心目标 | 让「随手记一件事」的成本低到接近零，并且自动变成结构化的待办与笔记，电脑↔手机无缝 |
| 产出物 | ① Android App（Kotlin + Compose）② Rust 核心库（core-model / core-crypto / core-sync / core-cli）③ Cloudflare 中继（Worker + Durable Object + R2） |
| 一句话 | 本地优先、端到端加密的「捕获 → 自动整理 → 待办 → 定时回顾」个人工作台 |

### 1.2 使用场景与约束

- **手机是唯一主端**，Android 优先；桌面端**后置**（`core-cli` 是唯一现成的桌面入口）。
- **离线优先**：断网时捕获、整理、查看必须完整可用；中继只是同步通道，不是真相来源。
- **单用户**：无多租户、无组织、无分享、无账号体系（见 1.3 硬性约束）。
- **数据规模**：个人量级（预计 1 万条块 / 10 万条属性以内）。所有设计以「单人自用」为前提，**不做企业级扩展性投入**。

### 1.3 项目整体约束（硬性，不可擅自更改）

> 这些是已定架构决策，任何改动必须先经 Zpy 明确同意，并同步更新 `docs/DESIGN-decisions.md`。

1. **端到端加密**：`k_data` 只存在于设备上；中继只见密文。中继可见的只有元数据（块 ID、属性 key、lamport、时间戳、设备 ID）。
2. **两把密钥分离**：`k_auth`（服务端持有，可验签）与 `k_data`（仅设备持有）由 root seed 经 HKDF 以不同 `info` label 派生，**互不可推**。
3. **写入者分区**：每个属性声明 `Writer::User` 或 `Writer::System`。User 属性只能被人写，System 属性只能被 AI/定时任务写。**分区是冲突的第一道防线，不依赖合并算法兜底**。
4. **服务端单一仲裁**：中继做 per-field LWW 仲裁（只比较明文元数据 lamport/device/instance，**不解密 value**）。收敛性由服务端保证，不依赖客户端行为一致。
5. **墓碑永不清理**：删除写 `deleted=true` + 删除仲裁元信息，不做物理删除、不做宽限期。个人量级下墓碑成本可忽略，却彻底避免「旧设备复活已删内容」。
6. **schema 版本准入**：客户端与服务端 schema 版本不匹配 → 服务端拒绝写入并返回 `update_required`。**不支持混合 schema 并存**（静默数据损坏的主要来源）。
7. **设计即数据，行为是代码**：类型/字段/状态选项/图标/排序是 `type_def` 里的数据，改了经同步链路自动生效、无需发版；渲染与交互逻辑是代码，需要发版。**两者不可混淆，不得用"改配置"承诺无法做到的免发版能力**。
8. **存储层不认识业务概念**：数据表中不存在 `kind` / `status` 等业务枚举的硬编码列。业务概念只存在于 `type_def`。
9. **定时任务分两类**：纯提醒 → 手机本地系统闹钟（准时）；需要执行逻辑的 → 「用户打开 App 时」执行 + 设备唤醒尽力而为。**不承诺手机后台无人值守的准时性**。
10. **自动整理发生在用户打开 App 时**，不在后台悄悄执行（这是保住端到端加密的必要条件）。
11. **第一版不做 AI 分类**：先用手动分类积累标注数据，再上 AI。避免早期命中率低导致用户永久放弃自动分类。
12. **全文检索是必需能力，不是可选项**：痛点 #2「记下来找不到」的唯一解法是**检索**，不是分类（分类只解决"按维度找"）。**检索必须与捕获同期上线**——晚于捕获上线检索，等于让用户先积累一堆找不到的东西再放弃。规格见 `docs/SPEC-core-model.md` §11.1。
13. **数据必须可导出**：任意时刻可导出为开放格式（Markdown / JSON），不设门槛、不需联系作者。这是产品原则 P7，**不可延后、不可砍**。
14. **删除绝对生效 + 回收站是可见视图**：删除写墓碑，且**普通编辑不触碰 `Block.deleted`** → 删除**永不被自动复活**（INV-6）；恢复必须是**用户显式的恢复操作**（写 `deleted=false` + 更大 `deleted_lamport`）。**回收站可见期默认 3 天，但数据永不物理删除**（D14 不变）。见 `docs/SPEC-core-model.md` §3.3.1 / §3.7。
15. **威胁模型已定档 T3**：中继侧校验**可被绕过**（平台被攻破）→ **客户端必须自己验签 + 验签名链**，任何一层都不得只依赖中继的校验结果。签名链（`sign_msg` 末尾加 32 字节 `prev_hash`）是必做项。见 `docs/SPEC-core-crypto.md` §0.1 / §0.2 / §3.6。
16. **优先用 Material 3 官方组件**：D30 起全面采用 M3 视觉规范 + Material You 动态取色。**自建视觉语言已放弃**。只有"M3 没有完全对应的"才自己写，且必须写进 `docs/DESIGN-ui.md`。规范见该文件。
17. **设计体系 = Material Design 3 视觉 + Material You 动态取色**（D30，取代 D29）：**不使用** Fluent UI（桌面平台语言，与手机捕获场景错配）；**不采用** Apple HIG 作当前规范（Android 无系统对应物；iOS 将来做时视觉与交互均另定）。`minSdk = 31` → 全部设备支持动态取色，**不做 fallback 配色**。**不做混搭**（M3 配色 + 自建组件）。
18. **状态色是唯一必须固定的一类颜色**（"完成"不能随壁纸变）；`primary` 用于"进行中"是**正确的**。跨端 token 唯一数据源 = `docs/design-tokens.json`（状态色 + 尺寸），Android 侧 Kotlin token 与之同值（由 `core-cli/tests/tokens.rs` 断言）。
19. **差异化共存模型**：多种记录范式 / 人群垂直 / 价值链路的差异**必须落在 `type_def`（数据）层** —— 差异落在数据里 = 新增形态只需插数据 + 加渲染器；差异落在代码里 = 每加一种形态多一份发版成本，"共存"变成负债。**不得为某类人群或某条范式新建独立的架构分支或独立数据模型**。见 `docs/PRODUCT-plan.md` §5.7 与 `docs/DESIGN-decisions.md` D31。
20. **应用更新的信任根 = Android 签名验证（独立于中继）**：更新通道（局域网 / 中继）**一律视为不可信**，客户端**必须**校验 APK 的**签名证书指纹**与**已安装版本**一致（动态读取，不硬编码），并**本地记录已安装过的最高 `versionCode`** 以防降级。**release 必须用专用 keystore**（不得依赖 SDK 自动生成的公开 debug keystore）。**禁止静默安装**（平台不允许，也不需要）。见 `docs/SPEC-update.md` 与 D34。

**AI 行为总规则**：全局遵守全局与本文件所有规则；**项目级配置 > 全局默认配置**。

---

## 二、技术栈与环境规范（Tech Stack & Env）

### 2.1 技术栈清单

| 领域 | 选型 | 版本 | 说明 |
|---|---|---|---|
| 核心语言 | Rust | 1.97+ | 跨端复用（Android JNI / 未来 iOS / CLI） |
| 移动端 | Kotlin + Jetpack Compose | Kotlin 2.x | 系统级捕获能力需原生实现 |
| 中继 | Cloudflare Workers + Durable Objects + R2 | — | DO 用 SQLite 后端；R2 存附件 |
| 加密 | HKDF-SHA256 / ChaCha20-Poly1305 / **Ed25519** / **X25519** | — | 见 `core-crypto` 与 `docs/SPEC-core-crypto.md`。**Ed25519** = 每设备写入签名（D25：中继只持公钥，仲裁前验签）；**X25519** = 换机时密钥交换（Ed25519 只能签名不能加密） |
| 本地库 | SQLite（Android: Room + SQLCipher） | — | SQLCipher 页级加密，天然懒解密。**阶段 A 实际用 `SQLiteOpenHelper` 手写**（Room 的 `@Fts5` 无法指定 `tokenize='trigram'`，而中文子串检索依赖它）—— 见 `docs/PRODUCT-plan.md` §6.4 |
| 调度 | Android AlarmManager(exact) + WorkManager | — | exact alarm 需 `SCHEDULE_EXACT_ALARM` 特殊权限 |
| 推送 | FCM | — | 推送是加速器，**不是唯一真相通道** |
| 构建 | Cargo workspace + Gradle | — | Android 侧集成 Rust 走 NDK |

**未使用**：Blender / UE5 / Nuke / Python / pip / conda（本项目无 DCC、无渲染、无 Python 环节）。若未来引入需在 Update Log 记录理由。

### 2.2 环境配置标准

- **开发环境**：Windows 11（主力）+ Android 真机优先（模拟器无法验证 IME / 分享菜单 / 小部件）。
- **构建命令**：
  ```bash
  cargo build                 # Rust workspace
  cargo test                  # 全量测试（必须全绿）
  cargo test -p core-model    # 单 crate
  cargo clippy -- -D warnings # lint 门禁
  ```
- **包管理**：Rust 侧仅用 crates.io；Android 侧 Gradle + version catalog。**不引入第三方面包源**。
- **密钥管理**：
  - root seed **绝不进仓库、不进日志、不进云端**。首次设置时展示恢复码，要求用户抄录。
  - 中继访问凭据存本地 OS 钥匙串（Android Keystore）。
  - **日志与错误信息中禁止出现 value 明文、seed、密文**（见 7.2）。

### 2.3 目录结构规范（本项目专用）

> 通用脚本项目的 `src/config/assets/output` 结构**不适用于本项目**（Rust workspace + Android 多模块 + 中继 Worker 三段式）。以下为唯一合法结构，**新增目录必须先更新本节**。

```
Z-Note/
├── CLAUDE.md                  # 本文件（项目级规范，自动加载）
├── README.md                  # 项目简介与快速开始
├── Cargo.toml                 # Cargo workspace 根
├── .gitignore
├── core-model/                # 纯逻辑层：类型、合并、迁移。无 IO、无网络、无 Android
│   ├── Cargo.toml
│   └── src/
├── core-crypto/               # 密钥派生、AEAD 加解密、opid 签名
│   └── src/
├── core-sync/                 # oplog 客户端、中继协议、DO 存储实现
│   └── src/
├── core-cli/                  # core 的命令行封装 = 同步内核测试驱动器 + 桌面入口
│   └── src/
├── android/                   # Android App（Kotlin + Compose）
│   ├── app/                   # 主模块：UI + 系统集成
│   │   └── src/main/java/app/znote/theme/  # M3 主题包装 + 保留的 token（间距 / 状态色）与 2 个自定义组件
│   └── core-bridge/           # Rust NDK 绑定层（UniFFI / JNI）—— **阶段 B/C 接 Rust core 时才创建**
├── relay/                     # Cloudflare Worker + DO + wrangler 配置
├── docs/
    ├── SPEC-core-model.md     # core-model 权威规格（实现依据）
    ├── SPEC-core-crypto.md    # core-crypto 权威规格（密钥派生 / AEAD / 签名 / 换机 / 威胁模型）
    ├── SPEC-core-sync.md      # core-sync 权威规格（同步状态机 / 传输层 / 重试退避 / 附件通道 / 失败可见性）
    ├── SPEC-editor.md         # 编辑器交互规格（属性行渲染 / 类型化输入器 / AI 属性 / v1 边界裁决）
    ├── SPEC-ui.md             # UI 布局与动效规格（屏幕结构 / 转场 / 动效 token / 手势 / 无障碍）
    ├── SPEC-update.md         # 应用内更新规格（版本清单 / 信任根 / 安装路径 / 失败文案）
    ├── AUDIT-stageA.md        # 阶段 A 审查报告（逐条对照规格 → 21 项发现 → 处置）
    ├── DESIGN-decisions.md    # 决策史：定了什么、为什么、否决了什么
    ├── RESEARCH-competitors.md # 竞品调研与借鉴清单
    ├── PRODUCT-plan.md        # 产品层规划（定位 / 原则 / 成功标准 / MVP / 路线图）
    ├── DESIGN-ui.md           # 设计系统（色彩 / 排版 / 间距 token / 组件 / 图标）
    ├── design-tokens.json     # 跨端设计 token 唯一数据源（颜色 / 尺寸）
    └── HANDOFF.md             # 交接说明（新会话入口）
├── tools/                    # 离线验证工具（Python，无第三方依赖）
│   ├── repro_startup_sql.py  # 复刻 Android 启动路径全部 SQL（--no-trigram 模拟 Android 12/13）
│   ├── check_dex_links.py    # dex 链接检查器：扫「调用了 APK 内不存在的方法」
│   └── serve_update.py       # 应用内更新：算 APK sha256 + 签名证书指纹 → 生成 latest.json → 起局域网服务
```

**目录职责**：
- `core-*` 是**可移植纯逻辑**，禁止依赖 Android / 特定 OS API。
- `android/` 禁止直接操作 SQLite（数据访问一律经 `core-sync` + `core-bridge`）。
- `relay/` 禁止放置任何解密逻辑（服务端不得持有 `k_data`）。
- `docs/SPEC-*.md` 是实现依据，**改规格必须先改文档再改代码**。

---

## 三、编码 & 工程规范（Code Standard）

### 3.1 代码风格强制规则

- Rust：`rustfmt` 默认；`clippy -D warnings` 门禁；公开 API 必须有 `///` 文档注释（含入参、出参、错误条件）。
- Kotlin：`ktlint`；Compose Composable 一律 `private` 除非确需复用；`@Composable` 函数不得含副作用（副作用走 `LaunchedEffect` / `remember`）。
- 命名：Rust `snake_case` 函数 / `PascalCase` 类型 / `SCREAMING_SNAKE` 常量；Kotlin `camelCase` / `PascalCase` 类名。
- 禁止：冗余代码、死代码、无效 `println!`/`printStackTrace`、注释掉的代码块。
- 注释写**为什么**，不写**是什么**。复杂逻辑与并发/加密路径必须有注释说明正确性依据。
- **禁止未使用依赖**：`cargo udeps` / Gradle lint 必须干净。

### 3.2 模块化原则

- 功能解耦：`core-model`（类型与规则）/ `core-crypto`（密钥与密文）/ `core-sync`（协议与传输）/ `android-app`（UI 与系统集成）四层，依赖单向向下，**不允许反向依赖或循环依赖**。
- 可复用逻辑一律抽到 `core-*`，**Android 侧不得复制实现 core 的规则**。
- 硬编码参数分两类处理：
  - **环境相关**（中继地址、DO 名、R2 bucket、限流阈值）→ `relay/wrangler.toml` + 环境变量。
  - **业务定义**（类型、字段、状态选项）→ **数据库 `type_def` 表**（设计即数据，见 1.3.7），**不进配置文件、不进代码常量**。

### 3.3 错误处理规范

- Rust：库代码用 `thiserror` 定义类型化错误，禁止 `unwrap()` / `expect()` 于可失败路径（测试代码除外）；`core-*` 边界处禁止 panic。
- Kotlin：禁止吞异常；`Result`/密封类显式表达失败；失败必须给用户可读文案 + 可定位信息。
- 错误信息格式统一：`{层级}: {操作} 失败: {原因} (device={device_id}, lamport={n})` —— **不得包含 value 明文**。
- 日志分级：`error`（需人工介入）/ `warn`（已降级）/ `info`（关键状态迁移）/ `debug`（默认关闭，Release 构建必须剥离）。

### 3.4 性能约束（本项目专用）

无渲染/无显存，约束对象如下：

| 指标 | 目标 | 约束手段 |
|---|---|---|
| 冷启动首帧 | **< 800ms** | 只读本地库渲染，**绝不等网络、不等同步握手、不等 seed 解密** |
| 同步 | 后台并行 | 与首帧完全解耦；同步失败不阻塞 UI |
| 解密 | 毫秒级 | SQLCipher 页级加密；禁止整库解密、禁止启动时全量解密 |
| 单属性大小 | ≤ 8KB 正文 / 64KB 其他 | `PropDef.max_len` 强制，服务端二次校验 |
| 单次同步载荷 | ≤ 1MB | 分批推送 + 压缩 |
| 内存 | 常驻 ≤ 150MB | 列表分页 + LRU，禁止一次性载入全库到内存 |

---

## 四、AI 输出强制规则（核心优先级）

### 4.1 优先级声明

本项目 `CLAUDE.md` 所有规则优先级最高，覆盖 AI 默认行为。后续所有对话、代码生成、修改、重构、答疑必须严格遵循本文件。

### 4.2 输出文风规则

- 技术输出：严谨、工程化、无废话、结构清晰、可直接落地。
- 文档输出：总分结构、逻辑分层、段落规整；统一 Markdown 层级。
- 拒绝口语化、拒绝重复堆砌、拒绝低质量凑字。
- **对不确定的事必须标注不确定**（如同理心的 Rust 草案需注明"未编译验证"），不得把推测写成结论。

### 4.3 修改与迭代规则

- 修改代码：只改目标模块，不扩散改动。**不顺手重构、不顺手改注释格式、不顺手"优化"**。
- 重构前：先分析结构，再逐段优化；给出影响范围与回退方式。
- 每次输出必须：可直接使用、可编译/可运行、无已知 bug。
- **未实际执行验证的，不得声称"已完成"**。做不到就写"未完成 + 受阻原因"。

### 4.4 上下文优化规则

- 精简冗余描述，保留核心信息。
- 长代码分段输出，避免超长单次输出。
- 优先读 `docs/SPEC-core-model.md` 与 `docs/DESIGN-decisions.md`，**不要重复追问已定的决策**（避免重复询问基础信息）。

---

## 五、项目开发流程规范（Workflow）

### 5.1 开发流程标准

```
需求 → 结构设计 → 编码实现 → 单元测试 → 静态检查(clippy/ktlint) → 集成验证 → 交付
```

### 5.2 迭代规则

- 小步迭代、逐功能闭环；**每次提交必须保留可运行版本**。
- 提交前必须：`cargo test` 全绿 + `cargo clippy -- -D warnings` 干净 + Android 侧 `assembleDebug` 通过。
- **不在未验证状态下推进下一阶段**。

### 5.3 测试标准（本项目专用）

本项目是分布式同步系统，测试按三档组织，缺一不可：

1. **不变量测试（必须 100% 覆盖）**：`SPEC-core-model.md` §7 的 `INV-1` ~ `INV-11`，写成断言，不可跳过。
2. **边界用例测试（必须 100% 覆盖）**：`SPEC-core-model.md` §6 的 20 个场景，每个至少一个测试。
3. **加密黄金向量测试**：`core-crypto` 必须有固定输入 → 固定密文的向量测试，防止算法实现漂移。

额外要求：
- **合并算法必须做属性测试**（proptest 或穷举）：随机生成操作序列，断言合并满足交换律、结合律、幂等性（INV-2/3/4）。
- **回放测试**：录制一份真实同步会话的 oplog 序列，重放并断言结果确定。
- 每个缺陷修复必须**补一个能复现的回归测试**。

---

## 六、文档与交付规范（Docs & Deliverable）

### 6.1 文档体系

| 文档 | 职责 | 稳定性 |
|---|---|---|
| `CLAUDE.md` | 项目级规范（本文） | 高频微调 |
| `docs/SPEC-core-model.md` | core-model 权威规格 | **改规格先改文档** |
| `docs/SPEC-core-crypto.md` | core-crypto 权威规格（密钥派生 / AEAD / 签名 / 换机 / 黄金向量清单） | **改规格先改文档** |
| `docs/SPEC-core-sync.md` | core-sync 权威规格（同步状态机 / 传输层 / 重试退避 / 附件通道 / 失败可见性） | **改规格先改文档** |
| `docs/SPEC-editor.md` | 编辑器交互规格（属性行 / 输入器 / AI 属性展示 / v1 边界裁决） | **改规格先改文档** |
| `docs/SPEC-ui.md` | UI 布局与动效规格（屏幕结构 / 导航 / 转场 / 动效 token / 手势 / 无障碍基线） | **改规格先改文档** |
| `docs/SPEC-update.md` | 应用内更新规格（版本清单协议 / 信任根 / 安装路径 / 失败文案 / 发版流程） | **改规格先改文档** |
| `docs/AUDIT-stageA.md` | 阶段 A 审查报告（规格逐条对照 / 21 项发现 / 本次改动 / 剩余待办） | 阶段变更时更新 |
| `docs/DESIGN-ui.md` | 设计系统（D30：M3 视觉 + Material You + 保留的三样自定义） | 追加不删改 |
| `docs/design-tokens.json` | 跨端 token 唯一数据源（状态色 + 尺寸） | 与 `DESIGN-ui.md` 同步 |
| `docs/DESIGN-decisions.md` | 决策史（定了什么 / 为什么 / 否决了什么） | 追加不删改 |
| `docs/RESEARCH-competitors.md` | 竞品借鉴清单 | 追加不删改 |
| `docs/HANDOFF.md` | 交接说明 | 每次阶段变更更新 |
| `README.md` | 简介与快速开始 | 随代码更新 |

### 6.2 交付物清单

- 源码（Rust workspace + Android 工程）
- 依赖清单（`Cargo.lock` 提交入库；Gradle 依赖版本锁定）
- 使用手册（安装、首次设置、恢复码保存、换机流程）
- 中继部署说明（`relay/README.md`：wrangler 配置、密钥注入、备份）

---

## 七、禁止行为清单（黑名单）

### 7.1 框架通用禁止项

- 禁止随意修改项目目录结构（见 2.3，改动须先更新该节）
- 禁止生成冗余、无效、重复代码
- 禁止跳过报错直接给出不完整方案
- 禁止口语化、低专业度输出
- **禁止擅自更改项目技术方案**（见 1.3，改动须经 Zpy 明确同意）

### 7.2 本项目专项禁止项

- **禁止把 value 明文、seed、密文、恢复码写入日志 / 错误信息 / 崩溃上报 / 剪贴板**
- 禁止在中继（Worker/DO）侧实现任何解密逻辑或持有 `k_data`
- 禁止引入用户账号体系、邮箱注册、多租户、组织/成员/权限表
- 禁止引入服务端可读的明文字段。**明文出设备只有两个显式窗口，且都必须可一键关闭**：
  - **A 档 · 后台自动**（AI 自动分类 / 整理）→ **恒为单条**「待分类文本」，用户在设置里**预先开启**
  - **B 档 · 用户主动批量**（多选成稿 / 多选整理 / 批量关联推荐）→ 用户**当场勾选 ≤10 条**（正文合计 ≤32KB）并**逐次确认**（展示将要发送的清单、可逐条取消、**不记忆授权**）
- 禁止在合并算法里依赖墙钟时间做**唯一**仲裁依据（墙钟只能做 tiebreak，回拨会破坏正确性）
- 禁止物理删除已删除的块（墓碑必须保留）
- 禁止用 TTL 抑制/时间窗口去判断「这是不是用户的编辑」——会误判延迟事件（yaos 的教训）
- 禁止在 App 启动路径上做网络请求、seed 解密、全库解密
- 禁止把「手机后台准时执行」写进任何用户可见承诺
- 禁止在 `core-*` crate 里 `#![deny]` 之外引入 Android / OS 特定依赖

---

## 八、项目当前状态 & 待办清单

### 8.1 当前进度

| 阶段 | 状态 | 说明 |
|---|---|---|
| 需求与架构决策 | ✅ 已完成 | 见 `docs/DESIGN-decisions.md` |
| 竞品调研 | ✅ 已完成 | 见 `docs/RESEARCH-competitors.md` |
| **产品层规划** | ✅ **已完成（V1.6 新增）** | 见 `docs/PRODUCT-plan.md`（定位 / 原则 / 成功标准 / 功能地图 / MVP / 路线图 / 7 条待决策） |
| **差异化共存模型** | ✅ **已定（D31）** | `docs/PRODUCT-plan.md` §5.7 —— 底座统一 + 差异落在 `type_def`（数据）层；四类人群 / 四种范式 / 三条价值链路的落点 |
| **UI 布局与动效** | ✅ **规格已补齐（V2.5）** | 见 `docs/SPEC-ui.md`（屏幕结构 / 导航 / 转场 / 动效 token / 减弱动效 / 无障碍 + 16 项现状差距清单）。**阶段 A 代码尚未按它改造** |
| core-model 规格 | ✅ 已完成 | 见 `docs/SPEC-core-model.md`（v1.7：§3.3.1 删除语义定案、§3.6 属性级删除、§3.7 回收站、§11 产品层规格扩展、**§6 用例 20 / INV-11 `Value::Num` 有限值约束**） |
| core-model 实现 | 🟡 进行中 | 类型 + 合并算法 + 类型定义扁平编解码（D22）+ 仲裁比较器去墙钟（D23）+ `Value::Num` 有限值校验（用例 20 / INV-11）+ 15/20 边界用例 + 9/11 不变量已落地；`cargo clippy -D warnings` 干净，**99 测试全绿**。**⚠️ 现有 `deletion_wins` 语义需按读法 A' 重审** |
| core-crypto | 🟡 进行中 | 密钥派生 / AEAD / Ed25519 签名 / 12 词恢复码已实现，21 条黄金向量测试；**换机密钥传递（X25519）、设备担保注册、§3.6 签名链待做** |
| core-sync / 中继 | ⬜ 未开始 | 仅骨架 |
| core-cli | ⬜ 未开始 | 仅骨架 |
| Android App | 🟡 阶段 A 进行中 | 工程骨架 + 数据层（手写 SQLite + **FTS5 trigram，带运行期探测与 LIKE 降级**）+ Share target / QS 磁贴 + 三视图 + **标签/截止编辑**已落地；**V2.3 修掉了此前「编译不过但被 Gradle 缓存掩盖」的 7 处错误**；**V2.4 修掉了真机「点桌面图标闪退」**（根因：Android 12/13 的系统 SQLite 是 3.32a，**没有 trigram** → 建库事务内抛异常 = 整库回滚 + 进程崩溃；修法 = 探测 + 降级 + 启动失败显示错误页不再闪退）；**V2.7 做了逐条对照审查（21 项发现，5 项高危全修）→ [`docs/AUDIT-stageA.md`](docs/AUDIT-stageA.md)** —— `assembleDebug` / `assembleRelease` / `testDebugUnitTest` ✅（Kotlin **24 测试全绿**）；**待真机复验**（`docs/HANDOFF.md` §3 步骤 3） |
| **阶段 A 审查** | ✅ **已完成（V2.7）** | 见 [`docs/AUDIT-stageA.md`](docs/AUDIT-stageA.md) —— 对照 §7.1（7 项）· §6.2（9 项）· E1–E15 · `SPEC-core-model` §11.1.2 · `CLAUDE.md` §1.3/§3.4/§7.2。**21 项发现**：🔴 5（全部已修）· 🟡 11（4 已修 / 7 归阶段 B）· 🟢 5 |
| **用户行为验证** | ⬜ **零** | ⚠️ **当前最大风险** —— 详见 `docs/PRODUCT-plan.md` §7.1 阶段 A |

### 8.2 下一阶段目标

> ⚠️ **执行顺序已按 `docs/PRODUCT-plan.md` §7 重排**：**先做阶段 A（2 周验证原型），再做 `core-sync`**。
> 理由：项目当前在解决"数据不会错"，但**尚未回答"用户会不会用"**。
> 阶段 A 不通过，后面所有阶段都不该开工。

1. **阶段 A · 验证原型（2 周）** —— 见 `docs/PRODUCT-plan.md` §6.2。
   Android 最小 App（Compose）+ Room + **FTS5 全文检索** + `core-model` 接入 + Share target + QS 磁贴 + 三个视图 + 本地统计。
   **不加密、不同步、无 AI、不做附件。** 目标是验证"日均捕获 ≥ 8 条"与"找回率 ≥ 9/10"两个生死判据。
2. **~~定夺 3 条待决策~~** ✅ **已全部定案（V1.7）**：**C-1 威胁模型 = T3**（→ D26，D25 保留加码、签名链必做、D24 不降级）→ **C-2 D24 不降级** → **C-7 删除语义 = 读法 A'**（→ D27，删除绝对生效 + 回收站可见期 3 天）。**剩余待决：C-4 块级元数据仲裁、C-6 过期提醒策略、C-8 第二份副本形态。**
3. **阶段 B · 可日常使用的 v1（4–6 周）**：补齐 6 个捕获入口 + **附件/图片捕获** + **提醒与过期策略** + **导出** + 视图/filter + **撤销/回收站** + 整理交互改版（静默生效 + 一键撤销）。
4. **阶段 C · 同步与加密收敛（6–8 周）**：`core-sync` + `relay` + `core-cli` 双假设备验证器 + 换机流程。补 `core-model` 遗留的边界用例 #8/#9 与不变量 INV-1/INV-8。
5. **阶段 E · 桌面端与多端**：**桌面捕获入口（浏览器扩展 / 全局快捷键）优先级高于灵动岛** —— README 承诺的"电脑↔手机两个端"目前只有 CLI 驱动器，尚未兑现。

### 8.3 交接须知（新会话必读）

接手本项目的新会话，**按此顺序读**：

1. `CLAUDE.md`（本文件，自动加载）—— 硬性约束在这里
2. `docs/PRODUCT-plan.md` —— **产品是什么、为谁做、做成什么样算成功、按什么顺序做**（含成功标准与放弃条件）
3. `docs/DESIGN-decisions.md` —— 为什么是这样，不要重复讨论已定的事
4. `docs/SPEC-core-model.md` —— 当前实现依据

**已定不要再问的事**（会浪费 Zpy 时间）：同步走自建中继、中继用 CF Workers + DO + R2、Android 优先手机为主、AI 混合分层、自动整理放在「打开 App 时」、端到端加密不可降级、写入者分区、schema 准入、墓碑不清理。

---

## 九、版本更新记录（Update Log）

| 版本 | 时间 | 内容 |
|---|---|---|
| V1.0 | 2026-11-04 | 初始化项目规范、目录结构、AI 约束规则。落地已完成的架构决策与 core-model 规格，建立 Rust workspace 骨架 |
| V1.1 | 2026-11-04 | 转接评审后修订：新增 D21（捕捉面 / 灵动岛定位）与 D22（类型定义打平成扁平 `Property`，`Value` 枚举不变）；SPEC 升 v1.2（新增 §1.2.1、INV-9）；`core-model` 落地 `typedef` 编解码模块，40 测试全绿。记录 D-2 / D-3 / D-4 三个待决实现级决策（见 `docs/HANDOFF.md` §3 步骤 0） |
| V1.2 | 2026-11-04 | D-2 定案为 D23（仲裁比较器去墙钟，客户端与中继共用一份规则）；引入 `thiserror` 并统一 `ValueError` / `WriteError` / `TypeDefCodecError`；新增 `TypeDef::validate` + `DefinitionError`、`type_id_from_block_id` / `block_id_for_type`；SPEC 升 v1.3。`core-model` 70 测试全绿。剩余未决：D-3 / D-4 |
| V1.3 | 2026-11-04 | D-3 定案为 D24（服务端保留 loser + 客户端完整 append-only oplog + 换机旧设备直传；D13 服务端单一仲裁不变）；SPEC 升 v1.4（新增 §3.4、§4.1 加 `block_property_history`、§4.2 加 loser 归档分支）。剩余未决：**D-4**（签名覆盖范围与密钥模型） |
| V1.4 | 2026-11-04 | D-4 定案为 D25（每设备 Ed25519 + 签名覆盖全部仲裁元信息 + 中继仲裁前验签 + 扫码/X25519 换机）；新建 `docs/SPEC-core-crypto.md`；§2.1 加密选型表补 Ed25519 / X25519。**步骤 0 的四个实现级决策全部定完** |
| V1.5 | 2026-11-04 | `core-crypto` 实现落地：HKDF 派生 / ChaCha20-Poly1305（随机 nonce + AAD 绑定全部仲裁元信息）/ Ed25519 签名 / **BIP39 12 词恢复码** / Crockford Base32 设备 ID + **21 条黄金向量测试**。SPEC-core-crypto 升 v1.1（恢复码形式定案、换机引导文案、中继一致性检测轻量方案）。全 workspace **91 测试全绿** |
| V1.6 | 2026-11-04 | **补齐产品层**。新建 `docs/PRODUCT-plan.md`：目标用户与不服务清单、10 条产品原则、可量化成功标准与**放弃条件**、五层功能地图、核心体验规格、MVP 定义与 Go/No-Go、**3–6 个月路线图**（阶段 A 验证原型 → B v1 → C 同步加密 → D 组织自动化 → E 桌面端）与砍掉顺序、风险登记册、7 条候选修订待 Zpy 决策。回填规格缺口：`SPEC-core-model.md` 升 v1.5（新增 §3.6 属性级删除与撤销、§11 产品层规格扩展 = 全文检索 FTS5-trigram / 视图 filter / 循环任务 RRULE / 附件；边界用例 12→17 例、不变量 9→10 条，**均标注"实现未落地"**）；`SPEC-core-crypto.md` 升 v1.2（新增 §0.1 威胁模型三档 T1/T2/T3，论证 D25 只在 T1 下有意义）。**CLAUDE.md §1.3 新增两条硬性约束**（全文检索必需 / 数据必须可导出）。**回填过程中发现两处既有规格冲突**：块级元数据无法仲裁、§3.3 与 INV-6 关于删除是否绝对生效的字面冲突（均列为待决策）。**未改动任何已定架构决策（D1–D25 全部有效），代码零改动，91 测试仍全绿** |
| V1.7 | 2026-11-04 | **三条待决策全部定案**（C-1 / C-2 / C-7）→ 新增 **D26 / D27 / D28**。**D26 威胁模型定档 T3**（CF 失陷后果都不能接受 + 平台被攻破也要抵住 + 重度敏感数据）→ **D25 保留且加码**、**签名链升为必做**（格式位置早已预留，旧 op 仍有效）、**D24 不降级**（结论反转）、信任点从「中继」移到「客户端」。**D27 删除语义定案读法 A'** → **消解 §3.3 与 INV-6 的字面冲突**；配套**回收站 = 墓碑的可见视图**（可见期 3 天，**数据永不物理删除**）。**D28 远程擦除缺口如实记录为不可解** → 敏感数据模式 v1 / per-device 信封 v2 预留 / 合规彻底删除不做。规格同步：`SPEC-core-crypto.md` v1.3（§0.1 定档、**§0.2 四道防线 + P0 缺口**、**§3.6 签名链**）、`SPEC-core-model.md` v1.6（§3.3.1 / §3.6 / **§3.7 回收站**、用例 17→19）。**CLAUDE.md §1.3 新增两条硬性约束**（删除绝对生效+回收站 / 威胁模型 T3）。**代码零改动，91 测试仍全绿** |
| V1.8 | 2026-11-05 | **设备失窃问题论证收紧（决策反转）**：**per-device 信封 + key epoch 在本产品模型下不是解药** —— 多端共享全量数据 → 每台设备必有全库解密能力 → 攻击者拿到已解锁设备时**本地已有一份完整数据** → epoch 轮换只保护"未来"。该方案属"多人共编"场景 → **已撤销 v2 预留**（`SPEC-core-crypto.md` §0.2.2.1 / §0.2.4 记录以防将来误投工程量）。**真正有效的是 Keystore 密钥绑定 user-auth + 敏感类型独立密钥**（§0.2.2.2 / §0.2.3 加强版）。**阶段 A 开工**：工具链（Android Studio 2026.2.2.8 + SDK platform-37.2 + build-tools 37.0.0 + Gradle 9.8.2）+ `android/` 工程骨架 + 数据层（手写 SQLite + **FTS5 trigram**）+ Share target / QS 磁贴 + 三视图；`gradlew assembleDebug` ✅ BUILD SUCCESSFUL。**等价性测试落地**：`core-cli vectors typedef` 导出 5 组黄金向量 → Kotlin 侧 **12 个单元测试全绿**（保证阶段 B/C 切 UniFFI 前后不漂移）。Rust 侧 91 测试仍全绿、clippy 干净 |
| V1.9 | 2026-11-05 | **补齐设计系统**。新建 `docs/DESIGN-ui.md`：确立**浅色纸质感**基调（米白底 + 细线分隔 + 衬线标题 + 稀疏色彩），5 条设计原则、色彩 / 排版 / 间距 / 圆角四类 token、6 个基础组件、8 个自绘图标、深色"夜间纸张"策略、无障碍基线。落地 `android/app/src/main/java/app/znote/theme/`（`Color` / `Type` / `Spacing` / `Icons` / `Theme` / `Components`）—— **全部 token 集中于此，界面代码不再出现字面色值与字号**。三个界面（首页 / 详情 / 捕获）按新规范重做：搜索框改为"仅底线"、视图切换改为"文字 + 短横线"、状态改为"圆点 + 文字"、卡片改为"边框无阴影"、空状态为 Canvas 手绘纸片。**CLAUDE.md §1.3 新增约束 16**（视觉 token 单一来源） |
| V1.10 | 2026-11-05 | **D29 · 设计体系定案**。澄清 Material / Fluent / Apple HIG **不在同一层级**（平台设计语言 vs 产品视觉语言）→ 选定 **Material Design 3 的交互模型 + Z-Note 自有纸质感视觉语言**；**排除 Fluent**（桌面语言，与手机碎片捕获场景错配，Compose 无官方实现）、**不采用 HIG 作当前规范**（Android 无系统对应物；iOS 将来做时作交互规范预留）。**明确放弃 Material You 动态取色**。跨端约束落地：**新端规划 = 桌面走 Web（阶段 E）+ iOS 晚于桌面** → 视觉 token 必须三端共享 → 新建 **`docs/design-tokens.json` 作为跨端唯一数据源**（颜色 + 尺寸），Android 侧 Kotlin token 与之同值，由 **`core-cli/tests/tokens.rs` 断言**（含"夜间强调色必须更亮"等语义规则，不只数值比对）→ 阶段 E 的 Web 侧直接从 JSON 导出 CSS 变量。**CLAUDE.md §1.3 新增约束 17 / 18**（设计体系定案 / 跨端 token 唯一数据源）。测试 91 → **94 全绿** |
| V1.11 | 2026-11-05 | **D30 · 设计体系反转：改为 Material You**（取代 D29 的视觉层部分，保留其交互层与 Fluent/HIG 排除结论）。**决定性论据**：Z-Note 是**个人自用工具、不上架** → 品牌识别的收益项不存在 → 自建视觉语言是纯成本。连带：① `theme/` 大改 —— `Theme.kt` 改 `dynamicLightColorScheme`/`dynamicDarkColorScheme`，删 `Type.kt`（改 M3 默认 Roboto）与 `Icons.kt`（改 `material-icons-extended`，**注意图标库 1.8 后与 Compose 解耦、最新 1.7.8，必须显式指定版本**），`Color.kt` 只留状态语义色，`Spacing.kt` 只留 `Space`；② 三个界面回到 M3 组件（`OutlinedTextField` / `FilterChip` / `Card` / `HorizontalDivider` / M3 图标），release 开启 R8 + shrinkResources（图标库 2000+ 必须收缩）；③ `design-tokens.json` 简化为「状态色 + 尺寸」，一致性测试重构为通用 `object` 解析器；④ `DESIGN-ui.md` 升 v2.0（组件映射表 + 动态取色边界 + 保留三样：间距 token / 状态语义色 / `StatusDot`+`SectionLabel`）。**CLAUDE.md §1.3 约束 16/17/18 相应修正**。测试 94 全绿 |
| **V2.0** | 2026-11-05 | **补齐编辑器交互层**。新建 **`docs/SPEC-editor.md`** —— 此前规格体系有数据模型、仲裁、加密、检索、视图、附件，**唯独没有「用户怎么编辑一个条目」**。含：术语澄清（Z-Note 是**结构化条目编辑器**，不是文档编辑器；一条捕获 = 一个块 = 一件事）、三种编辑面（捕获 / 条目编辑 / 组织）、捕获面零决策规格（≤2 次交互）、属性行渲染表（7 种 `UiHint`）、**7 种类型化输入器**（`Text`/`Num`/`Bool`/`Date`/`Tags`/`Ref`/`Enum`）、清空 vs 删除的语义陷阱、`Hidden` 属性、AI 属性（`writer=System`）的虚线淡色展示 + 转正 + 批量撤销、**两个模型缺口的 v1 裁决**（块内多结构化子项 = **v1 不做**；长正文 > 8KB = **拆成多条、不自动拼接**，避免属性分片撕裂 per-field LWW）、明确不做清单、性能约束、15 条交互验收用例。**未改动 `core-model` 的任何类型 / 仲裁规则**（`Value` 枚举不变、`Block` 不加字段）。同步：`SPEC-core-model.md` 升 **v1.7**（新增 §6 用例 **#20** + §7 **INV-11**）；§2.3 目录树 + §6.1 文档体系表补 `SPEC-editor.md` / `DESIGN-ui.md` / `design-tokens.json`；§5.3 测试标准数字校正（`INV-1`~`INV-11`、20 个边界用例）；§8.1 进度表同步。**代码零改动** |
| **V2.1** | 2026-11-05 | **修复 `Value::Num` 非有限值缺口（唯一一次代码改动）**。**缺口是真的**：serde_json 把 `NaN`/`Infinity` **序列化成 `null`（不报错）**，而 `null` 反序列化回 `f64` 会失败 → **该 op 写得出去、读不回来**（静默损坏）；而 `ValueType::accepts` 只比对变体 → **写入侧零校验**。**修复**：`core-model/src/types.rs` 新增 `Value::is_finite()` + `ValueError::NotFinite`，`PropDef::validate` 在类型匹配后拦截 → **写入路径（`TypeDef::check_write`）与定义路径（默认值校验）双双覆盖**。**测试**：`core-model/tests/definition_tests.rs` 新增 **5 条**（含「禁用校验 → 3 条测试立即失败」的反向验证 + 「serde_json 把 NaN 写成 null」的成因钉桩）。**改动仅限 `core-model` 类型与校验层，未触碰合并 / 仲裁 / 加密**。测试 94 → **99 全绿**，`cargo clippy --all-targets -- -D warnings` 干净。规格 `SPEC-core-model.md` v1.7 同步标记为已实现 |
| **V2.2** | 2026-11-05 | **补齐传输层规格 + 修文档结构**。① 新建 **`docs/SPEC-core-sync.md`** —— 此前 `SPEC-core-model.md` §4 只定义了**协议**（API 形状），从未定义**传输工程**：9 步同步状态机、**两个链头锚点**（`chain_head` 上链 / `verified_head` 验证 —— 合并成一个会在"离线未推送"时产生**假阳性断链告警**，那会训练用户忽略告警）、失败分类与退避公式、**网络切换自适应**、**本地 oplog 背压**（明确"磁盘不足时捕获仍可用"，守 P1「捕获永不失败」）、同步触发时机表（**明确禁止冷启动路径联网**）、附件通道（分片 / 断点续传 / 延迟上传 / 与主同步解耦）、失败可见性文案原则、中继侧限流、15 条验收场景。② **修 `SPEC-core-model.md` 章节错乱**：`## 4.` 标题重复出现两次、§3.6 被插在 §4 标题之后、§3.7 排在 §3.6 之前 → 已重排为 `3.5 → 3.6 → 3.7 → 4`，**内容逐字节未变**（sha256 比对），15/15 锚点完整、标题编号单调、跨文件引用逐条核对无失效。③ `HANDOFF.md` §5 补 **`JAVA_HOME` 的确切路径与命令**（本机 `java` 不在 PATH，直接跑 `./gradlew` 会失败）。**代码零改动**，99 测试仍全绿 |
| **V2.3** | 2026-11-05 | **发现并修复「Android 编译不过是被 Gradle 缓存掩盖的」**。**V1.8 / V1.11 记录的「`assembleDebug` ✅ BUILD SUCCESSFUL」是被缓存骗的** —— 输出为 `37 tasks up-to-date`，**根本没有编译**。强制 `--rerun-tasks` 后暴露 **7 处真实编译错误**：① `SQLiteDatabase.sqliteVersion()` —— **Android 没有这个 API**（3 处）→ 改用 SQLite 内置函数 `SELECT sqlite_version()`，新增 `data/ZNoteDb.kt::sqliteEngineVersion()`；② `ZNoteApp.store` 的可空性**未在调用点处理**（4 处）→ `MainActivity` 的 `when` 改为 **if-else 链**（Kotlin 对**无 subject 的 when 不做智能转换**，if-else 才收窄），`CaptureActivity` / `ShareTargetActivity` 补 null 分流。**保留「初始化失败不闪退」的原有设计意图**（`ZNoteApp` 注释里写明的）。**教训已写进 `HANDOFF.md` §3 步骤 3 的坑列表第 4 条：验证 Android 构建必须加 `--rerun-tasks`**。**验证**：`assembleDebug` + `testDebugUnitTest` 经 `--rerun-tasks` **强制重编译** ✅（APK 62MB、Kotlin 12 测试全绿）；Rust 侧 99 测试仍全绿、clippy 干净 |
| **V2.4** | 2026-11-05 | **修掉真机首次安装即暴露的「装得上、点桌面图标就闪退」**。**根因**：`docs` 与代码注释一直写着「trigram 需 SQLite ≥ 3.34，**Android 12 起**自带」—— **该前提错误**。查 AOSP `external/sqlite` 的 `README.version`：**Android 12 / 13（API 31/32）= 3.32a（无 trigram）**，**Android 14（API 33）= 3.39.2（有）**。`CREATE VIRTUAL TABLE ... tokenize='trigram'` 在 12/13 上抛 `SQLiteException: fts5: no such tokenizer: trigram`，而 `onCreate` 位于 `SQLiteOpenHelper` 建库事务内 → **异常外抛 = 整库回滚 + 进程崩溃**（debug / release 同症）。**修复**：① `ZNoteDb.trigramAvailable` —— FTS 建表 try/catch，失败即降级、**不外抛**；② `NoteStore.search` —— trigram 不可用则走 `LIKE` 包含匹配（扫 `body` + `tags`）；③ `NoteStore.reindex` —— 不可用则跳过 FTS 写入；④ **启动路径加固** —— `ZNoteApp` 装 `UncaughtExceptionHandler`（堆栈落 `SharedPreferences`）+ DB 初始化 try/catch，`MainActivity` 在初始化失败 / 上次崩溃时**显示错误页**（SQLite 版本 + trigram 状态 + 堆栈，截图即可定位，**不再闪退**），`CaptureActivity` / `ShareTargetActivity` 补 store 为 null 的分流。**排查方法沉淀为两个离线工具**：`tools/repro_startup_sql.py`（复刻启动路径全部 SQL，可 `--no-trigram` 模拟 Android 12/13）与 `tools/check_dex_links.py`（dex 链接检查器，扫「调用了不存在的方法」）。**过程中排除的假设**：APK 签名（两个都有效，release 用的就是 debug keystore）、manifest、图标库 1.7.8 ↔ Compose 1.12.1 二进制兼容（18 个调用点逐一核对）、全 APK 无悬空方法引用（dex 扫描）、全部 SQL 语法（本地 SQLite 3.50.4 通过）。**验证**：两场景 SQL 复现全绿（含降级路径命中正确块）、release APK 无悬空引用、R8 mapping 确认降级分支未被优化掉、`assembleDebug` + `assembleRelease` + `testDebugUnitTest` ✅（Kotlin 12 测试全绿）。**文档同步**：`SPEC-core-model.md` §11.1.2 补平台门槛与降级要求、`HANDOFF.md` 补「第五个坑」。**教训**：**平台能力的版本门槛不能靠推算，必须查 AOSP 源码**。**待办**：真机复验 |
| **V2.5** | 2026-11-05 | **差异化共存模型 + 唤醒层 + 画布视图 + UI/动效规格**。**新增 D31 / D32 / D33**。**D31 差异化共存模型** —— **底座统一 + 差异落在 `type_def`（数据）层**：多范式 / 多人群 / 多价值链路共用同一套块模型（人群 = 类型定义组合 · 范式 = 视图/入口 · 价值链路 = 消费层动作）；**核心律「差异必须落在数据层，不得为某类人群或某条范式新建独立架构分支」**（写入 §1.3 约束 19）。**D32 明文出设备窗口分两档** —— A 档后台自动**恒为单条** + B 档用户主动**当场勾选 ≤10 条 / 正文 ≤32KB / 逐次确认 / 不记忆授权**；**改写 §7.2 硬性条款**（Zpy 明确同意）；新增 `SPEC-core-crypto.md` §0.2.5。**D33 空间画布降级**为「某 type 的专属画布视图」（有边界 4000×4000 / 缩放 [0.5, 2.0] / 照常进 FTS / 列表永久可用并自动回落）→ 阶段 B；完整无限画布留给阶段 E 桌面端。**新建 `docs/SPEC-ui.md`** —— 屏幕清单与导航架构（**捕获页必须保持独立 Activity**）、布局规范（首屏 / 今日区块 / 详情 / 捕获 / FAB / 画布 / 空错态）、**动效规范**（三原则 + 时长缓动 token + 转场表 + 微交互 + 打断规则 + **减弱动效** + 触觉 + 性能预算）、无障碍基线、**16 项现状差距清单**、阶段 B 六个落地批次。规格同步：`PRODUCT-plan.md` v1.6（新增 §5.7 / §5.8 / §5.9 + 功能地图 + 阶段 B/D 交付物）、`SPEC-core-crypto.md` v1.5。**代码零改动，99 测试仍全绿** |
| **V2.7** | 2026-11-05 | **阶段 A 逐条对照审查 + 补齐编辑能力**（本次有代码改动）。**新建 [`docs/AUDIT-stageA.md`](docs/AUDIT-stageA.md)** —— 对照 §7.1（7 项）· §6.2（9 项）· §6.5（A1–A6）· `SPEC-editor` §8（E1–E15）· `SPEC-core-model` §11.1.2 · `CLAUDE.md` §1.3/§3.4/§7.2 → **21 项发现**。**🔴 高危 5 项全部修掉**：① `capture()` **不校验 `max_len`**（违反 §3.4「单属性 ≤8KB 正文」+ E14）→ 加**字节级**校验并**显式拒绝**（不截断），捕获页显示错误、分享路径 Toast 告知；② `listByStatus` 依赖 **JSON1（编译期可选扩展）** → 不可用时「收集箱」视图直接崩溃（与 trigram 同源的未探测风险）→ 改为对 JSON 编码的**精确 LIKE 匹配**，不依赖任何可选扩展；③ `onUpgrade` **DROP 全部表** = 静默删库（违反 D14 精神）→ 改为不删数据 + 警告日志；④ `putProperty` 用 `CONFLICT_REPLACE`（删旧行+插新行）→ 将来会抹掉属性级墓碑、**已删属性复活**（违反 D27 / INV-6）→ 改为 UPDATE-then-INSERT；⑤ 统计的「今日」按 **UTC** 切分 → 中国凌晨 0–8 点的捕获算进昨天，**直接污染 A1 生死判据的数据源** → 统一改用本地时区。**🟡 中危 4 项已修**：类型名未进全文索引（§11.1.2 要求）· LIKE 命中 JSON 结构字段（搜 "Text" 返回全部）→ 新增 `block_search` 纯文本表 · LIKE 通配符未转义 → `LikePattern` · 老库缺索引行 → `ensureSearchIndex()` 自愈。**实现 E5/E6**：详情页**标签编辑**（已选 chips + 回车成词 + 历史标签建议）+ **截止日期编辑**（今天/明天/下周 + Material3 日期选择器，存 ISO8601 UTC）。**新增** `model/Dates.kt` + `data/LikePattern.kt`（纯逻辑，可 JVM 单测）+ 12 个单元测试（Kotlin 侧 12 → **24**）。**验证**：`assembleDebug` / `assembleRelease` / `testDebugUnitTest` 经 `--rerun-tasks` **强制重编译** ✅（96 个任务全部实跑，Kotlin **24 测试全绿**）；Rust 侧 99 测试仍全绿、clippy 干净。**⚠️ 阶段 A 仍未完成 —— A1/A3/A4/A5/A6 零观测，真机复验是唯一出口** |
| **V2.6** | 2026-11-05 | **应用内更新（D34）+ release 签名改造（本次有代码改动）**。**问题**：release 原用 **debug keystore**（**公开密钥**，密码固定 `android`）签名 → 任何人可签出同签名 APK 覆盖安装，与 D26 的 **T3** 冲突；且反复手装包是真实摩擦。**决策 D34**：① release 改**专用 keystore**（`android/znote-release.jks` + `android/keystore.properties`，**均不入库**；`build.gradle.kts` 在文件缺失时**回落 debug** 以保证无密钥环境仍可构建）；② **两种版本源同一接口** —— 局域网直连（现在）/ 中继 R2（阶段 C）；③ 安装走 **`PackageInstaller.Session`**（**不引入 `REQUEST_INSTALL_PACKAGES`**，保住阶段 A 的零权限 manifest）；④ 校验双保险 —— APK `sha256` + **签名证书指纹**（动态读已装版本，不硬编码）；⑤ **降级防护** —— 本地记录已装过的最高 `versionCode`，不信服务端；⑥ **检查更新只在设置页手动触发**（守 §7.2 启动路径禁网）。**决定性论证**：Android 的签名验证把信任根放在**平台**上 → **中继被完全控制也换不掉 APK**，最多只能**阻止更新**（不能降级，客户端自防）→ **T3 下安全**，且**局域网可用明文 HTTP**（信任来自指纹，不来自 TLS）。**代码改动**：`android/app/build.gradle.kts`（读 `keystore.properties` + `signingConfigs.znoteRelease` + `versionCode` 1→2 / `versionName` 0.2.0）、`.gitignore`（忽略 `keystore.properties`）、**新建 `tools/serve_update.py`**（算 APK sha256 + 签名证书指纹 → 生成 `latest.json` → 起局域网服务；纯标准库；**自动补 JAVA_HOME**，否则 apksigner 会 exit 1）。**新建 `docs/SPEC-update.md`**（平台边界 / 信任根 / 清单协议 / 两种源 / 客户端流程 / 安装路径 / 相容性核对 / UI / 失败文案 / 发版流程 / 18 条验收场景）。`CLAUDE.md` §1.3 新增约束 20（更新信任根）。**验证**：`assembleRelease` ✅ BUILD SUCCESSFUL；APK 证书指纹 `c4621987…` == keystore 指纹 ✅；`serve_update.py` 端到端 ✅（versionCode 2 / 0.2.0 / 2.3 MB）。**⚠️ 换密钥后旧版本无法覆盖 → 需卸载重装一次（丢本地数据）**；**keystore + 密码必须备份到项目目录之外** |
