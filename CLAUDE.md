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
16. **视觉层优先用自建组件**（D35）：**放弃 Material You 动态取色与 M3 视觉规范**（颜色 / 组件 / 排版全部自建）—— 决定性论据是**动态取色与玻璃材质原理互斥**（动态取色把界面染成壁纸色 → 背后无可折射内容 → 玻璃退化成"带壁纸色的模糊糊"）。**交互模型仍是 M3**（手势 / 导航语义 / 返回行为不变，D30 保留）。自建组件清单与材质配方见 `docs/DESIGN-ui.md` §3–§4。仍在用 M3 组件的过渡界面**必须**走固定色板（`MaterialTheme.colorScheme` 由 `ZNotePalette` 构造），**不得再引入动态取色**。
17. **设计体系 = 固定品牌色板 + 全自建组件 + 自建字阶 + 玻璃材质**（D35，取代 D30 的**视觉层**；D30 的交互层仍有效）：**不使用** Fluent UI（桌面平台语言，与手机捕获场景错配）；**不采用** Apple HIG 作当前规范（Android 无系统对应物；iOS 将来做时视觉与交互均另定）。**深浅两套并行**（深色为默认形态）—— 浅色版**不是反色**，约一半 token 语义方向翻转（亮边 → 暗边、强调色整体加深）。**不做逐像素折射**（需 AGSL + API 33 + 降级分支）。**不打包字体**（衬线用系统 Noto Serif CJK）。
18. **全部颜色都是固定值**（D35 起不再有任何"随壁纸变"的颜色），**状态色尤其必须固定**（"完成"不能变红）。跨端 token 唯一数据源 = `docs/design-tokens.json`（**67 个色 token × 深浅 2 套 + 5 级字阶 + 16 个尺寸**），Android 侧 Kotlin token 与之同值（由 `core-cli/tests/tokens.rs` **双向全集断言**）。**改 token 的顺序固定**：改 JSON → 跑 `python tools/gen_color_kt.py` → 跑 `cargo test` —— **禁止手改 Kotlin 常量**。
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
├── rust-toolchain.toml        # **Rust 版本要求**（版本钉项目里，安装位置在环境里）
├── .gitignore
├── core-model/                # 纯逻辑层：类型、合并、迁移。无 IO、无网络、无 Android
│   ├── Cargo.toml
│   └── src/
├── core-crypto/               # 密钥派生、AEAD 加解密、opid 签名
│   └── src/
├── core-sync/                 # oplog 客户端、中继协议、DO 存储实现
│   └── src/
├── core-cli/                  # core 的命令行封装 = 同步内核测试驱动器 + 桌面入口 —— **唯一允许引入 HTTP 依赖的 crate**（reqwest / axum / tokio）
│   └── src/
├── android/                   # Android App（Kotlin + Compose）
│   ├── app/                   # 主模块：UI + 系统集成
│   │   └── src/main/java/app/znote/theme/  # D35 视觉层：固定色板（Color.kt，**由生成器产出**）+ 自建字阶（Type.kt）+ 间距/圆角/底栏几何（Spacing.kt）+ 主题（Theme.kt）+ 玻璃材质与基础组件（Material.kt）+ 底栏与自绘图标（Dock.kt）+ 状态标记（Components.kt）
│   └── core-bridge/           # Rust NDK 绑定层（UniFFI / JNI）—— **阶段 B/C 接 Rust core 时才创建**
├── relay/                     # Cloudflare Worker（**更新分发**）+ wrangler 配置
│   ├── src/index.ts           # Worker：GET /latest.json + /apk/*（R2）+ /v1/health
│   └── wrangler.toml          # R2 桶绑定（⚠️ 部署需 Zpy 的 CF 账号 —— 当前唯一外部阻塞项）
├── docs/
    ├── SPEC-core-model.md     # core-model 权威规格（实现依据）
    ├── SPEC-core-crypto.md    # core-crypto 权威规格（密钥派生 / AEAD / 签名 / 换机 / 威胁模型）
    ├── SPEC-core-sync.md      # core-sync 权威规格（同步状态机 / 传输层 / 重试退避 / 附件通道 / 失败可见性）
    ├── SPEC-editor.md         # 编辑器交互规格（属性行渲染 / 类型化输入器 / AI 属性 / v1 边界裁决）
    ├── SPEC-screens.md        # 屏幕清单与导航拓扑（26 屏 / 路由表 / 状态覆盖矩阵）—— **页面清单唯一权威源**
    ├── SPEC-ui.md             # UI 布局与动效规格（屏幕结构 / 转场 / 动效 token / 手势 / 无障碍）
    ├── SPEC-update.md         # 应用内更新规格（版本清单 / 信任根 / 安装路径 / 失败文案）
    ├── AUDIT-stageA.md        # 阶段 A 审查报告（逐条对照规格 → 21 项发现 → 处置）
    ├── DESIGN-decisions.md    # 决策史：定了什么、为什么、否决了什么
    ├── RESEARCH-competitors.md # 竞品调研与借鉴清单
    ├── PRODUCT-plan.md        # 产品层规划（定位 / 原则 / 成功标准 / MVP / 路线图）
    ├── DESIGN-ui.md           # 设计系统（色彩 / 排版 / 间距 token / 组件 / 图标）
    ├── design-tokens.json     # 跨端设计 token 唯一数据源（颜色 / 尺寸）
    └── HANDOFF.md             # 交接说明（新会话入口）
├── prototype/                # 可交互 UI 原型（HTML 单文件，零依赖）—— 阶段 B 实现前的设计评审载体
│   └── index.html            # 26 屏全覆盖 · 对应 docs/SPEC-screens.md
├── tools/                    # 离线验证工具（Python，无第三方依赖）
│   ├── repro_startup_sql.py  # 复刻 Android 启动路径全部 SQL（--no-trigram 模拟 Android 12/13）
│   ├── check_dex_links.py    # dex 链接检查器：扫「调用了 APK 内不存在的方法」
│   ├── gen_color_kt.py      # **由 design-tokens.json 生成 theme/Color.kt**（改 token 后必跑，见 §1.3 约束 18）
│   ├── gen_launcher_icons.py # **生成 launcher 图标的位图回退**（各密度 + 圆形；adaptive icon 不覆盖所有 launcher）
│   ├── serve_update.py       # 应用内更新：算 APK sha256 + 签名证书指纹 → 生成 latest.json → 起局域网服务（**同端口 UDP 广播应答** → 手机自动发现）
│   └── measure_cold_start.py # **冷启动首帧测量**（A4 判据 p95 < 800ms）→ adb 多轮采样出 p50/p95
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
| `docs/SPEC-screens.md` | 屏幕清单与导航拓扑（26 屏 / 路由表 / 状态覆盖矩阵 / 功能→页面映射） | **改规格先改文档** |
| `docs/SPEC-ui.md` | UI 布局与动效规格（屏幕结构 / 导航 / 转场 / 动效 token / 手势 / 无障碍基线） | **改规格先改文档** |
| `docs/SPEC-update.md` | 应用内更新规格（版本清单协议 / 信任根 / 安装路径 / 失败文案 / 发版流程） | **改规格先改文档** |
| `docs/AUDIT-stageA.md` | 阶段 A 审查报告（规格逐条对照 / 21 项发现 / 本次改动 / 剩余待办） | 阶段变更时更新 |
| `docs/DESIGN-ui.md` | 设计系统（**D35：固定品牌色板 + 全自建组件 + 自建字阶 + 玻璃材质，深浅两套**） | 追加不删改 |
| `docs/design-tokens.json` | 跨端 token 唯一数据源（**67 色 token × 深浅 2 套 + 5 级字阶 + 16 尺寸**） | 与 `DESIGN-ui.md` 同步 |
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
| core-model 实现 | 🟡 进行中 | 类型 + 合并算法 + 类型定义扁平编解码（D22）+ 仲裁比较器去墙钟（D23）+ `Value::Num` 有限值校验（用例 20 / INV-11）+ **V2.25 删除语义按 D27 读法 A' 重写**（`cmp_block_deletion` / `apply_block_deletion` / `cmp_property` + `Property` 5 个属性级墓碑字段 + `trash` 可见期模块；**旧的 `deletion_wins` / `cmp_deletion_vs_prop` 已删除**）+ **V2.28 视图 filter 引擎**（`core-model/src/filter.rs`：递归下降解析 + 求值 + `prop_key` 存在性校验 + 相对日期基准 `today`/`today+N d` + 8 个预置视图）+ **V2.28 导出格式**（`core-model/src/export.rs`：JSON 完整镜像 + Markdown 按类型分组，**纯函数无 IO**）；`cargo clippy -D warnings` 干净，**210 测试全绿** |
| core-crypto | 🟡 进行中 | 密钥派生 / AEAD / Ed25519 签名 / 12 词恢复码已实现，21 条黄金向量测试；**换机密钥传递（X25519）、设备担保注册、§3.6 签名链待做** |
| core-sync | 🟡 进行中 | 9 步同步状态机 + **两个链头锚点**（`chain_head` / `verified_head`）+ **客户端侧验签验链**（T3 下中继的校验不可信）+ 退避重试（§4.1）+ **oplog 折叠与磁盘背压（§4.4，V2.17）**+ **V2.25 恢复 op + `apply_remote` 三路路由**（按**形态**判别 —— `key` 是否为空，**绝不按 `deleted` 布尔**；修掉了「恢复 op 掉进属性分支 → 块永远恢复不了」）；`cargo clippy -D warnings` 干净。**未做**：附件通道（R2）· 换机 join（X25519）· 同步触发时机表（§4.2）· 网络切换自适应（§4.3）· **属性级墓碑的 wire 形态（阶段 C）** |
| core-bridge | ✅ **V2.18 已通 · V2.25/28 扩展** | UniFFI 绑定层（Rust → .so → JNA → Kotlin）；typedef 编解码 4 个 + **V2.25 新增 6 个**（`lamport_next_after` / `cmp_arbitration_meta` / `is_visible_in_trash` / `remaining_visibility_days` / `merge_property` / `merge_block_deletion`）+ **V2.28 新增 7 个**（`parse_filter` / `eval_filter` / `preset_views` / `preset_view_expr` / `preset_view_label` / `export_json` / `export_markdown`）+ 4 个扁平 record（`UProperty` / `UBlockDeletion` / `UExportBlock` / `UFilterContext`）；Gradle 自动交叉编译 + 自动生成 Kotlin 绑定（**每次构建重新生成 → 不可能漂移**）；**31 条 JVM 单测真调 Rust**（加载宿主 `.dll`，**不需要真机**）。**未接**：core-crypto（B-2）· core-sync（B-3）· Android 侧改用 Rust 实现（当前手写实现仍在用） |
| core-cli | 🟡 进行中 | **HTTP 传输**（reqwest+rustls）+ **真 HTTP 双设备验证器**（`core-cli relay` / `core-cli sync-demo`）+ 退避重试端到端 + token 门禁；**未做**：中继 R2 源 |
| 中继（`relay/`） | 🟡 **更新分发已写**（V2.20） | **更新分发 Worker + R2 已写完**（`/latest.json` + `/apk/*` + `/v1/health`；零密钥零鉴权 —— 信任根是 Android 签名验证）。**⚠️ 同步中继（DO + oplog + 仲裁）仍未写**（阶段 C）；**部署验证阻塞在 Zpy 的 CF 账号 + `wrangler` 登录** |
| Android App | 🟡 **阶段 B 进行中（V2.25 地基三件套已落地）** | 工程骨架 + 数据层（手写 SQLite + **FTS5 trigram，带运行期探测与 LIKE 降级**）+ Share target / QS 磁贴 + 三视图 + 标签/截止编辑；**V2.25 阶段 B 地基三件套**：① **core-model/core-sync 删除语义按 D27 读法 A' 重写**（旧的 `deletion_wins` 已删）+ **core-bridge 扩到 10 个 FFI 导出**（lamport / 仲裁比较 / 回收站可见期 / 属性与块级合并）；② **Android 数据层**：`DB_VERSION` 1→2（`properties` 表补 5 个**属性级墓碑**列，`onUpgrade` 只做 `ALTER TABLE ADD COLUMN`，**绝不 DROP 表**）+ **lamport 改逻辑时钟**（墙钟做不到「恢复严格大于删除」→ 撤销会失效）+ 块级/属性级删除与恢复 + 回收站查询 + **所有读取路径加 `deleted = 0`**；③ **导航骨架**：`MainActivity` 的 if-else 硬切 → **NavHost + 26 屏路由表**（本轮登记 5 条）+ **返回键双机制互斥**（栈深 1 = 再按一次退出 / 栈深 > 1 = 逐级回退）+ **详情页 ⋮ 菜单 → 删除 → Snackbar 撤销 → 回收站 → 恢复**的完整闭环 + `BlockDetailScreen` ViewModel 化（`SPEC-ui` #16）；验证：`cargo test` **162 全绿** + clippy 干净 · Kotlin **87 测试全绿**（含 12 条**真调 Rust** 的删除语义测试）· `assembleDebug`/`assembleRelease` ✅（versionCode **17** / 0.17.0）· `tools/repro_startup_sql.py` 三模式全绿（v2 新库 / **v1→v2 迁移不丢数据** / 无 trigram）；**⚠️ 待真机复验**（导航返回栈 / 撤销 / 回收站 —— 见 `docs/HANDOFF.md` §3） |
| **阶段 A 审查** | ✅ **已完成（V2.7）** | 见 [`docs/AUDIT-stageA.md`](docs/AUDIT-stageA.md) —— 对照 §7.1（7 项）· §6.2（9 项）· E1–E15 · `SPEC-core-model` §11.1.2 · `CLAUDE.md` §1.3/§3.4/§7.2。**21 项发现**：🔴 5（全部已修）· 🟡 11（4 已修 / 7 归阶段 B）· 🟢 5 |
| **用户行为验证** | 🟢 **阶段 A 已达标** | Zpy 确认 A1 / A3 通过 → **阶段 B 开工**（V2.25）。⚠️ 阶段 B 的新功能**仍需真机验证**（导航返回栈 / 撤销 / 回收站） |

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
| **V2.8** | 2026-11-06 | **补齐「产品收敛 → 页面清单 → 可交互原型」这一层**（纯文档 + 原型，**代码零改动**）。**问题诊断**：Zpy 指出「产品功能上、定位上都不全面」→ 逐条核对后发现**功能层其实相当完整**（`PRODUCT-plan.md` §4.2 已按域列 30+ 项并分级），**真正的缺口是「功能 → 页面」的映射层不存在** —— `SPEC-ui.md` §1.1 只列 **5 屏**，而功能地图有 30+ 项，缺的那 20 屏既无页面规格、也无跳转关系。**三件交付**：① `PRODUCT-plan.md` 新增 **§4.0 核心功能分级总表**（**P0 核心 6 / P1 v1 必备 13 / P2 v1.1~C 阶段 8 / P3 阶段 D~E 明确延后 8 / ✕ 不做 10** —— 跨域单一视图，回答「这功能做不做、什么时候做」；**P0 不可砍**）；② 新建 **`docs/SPEC-screens.md`**（**页面清单唯一权威源**）—— **25 屏 + 2 个外部 Activity**、**25 条路由表**、导航拓扑图、**全局导航 6 条硬性要求**、**功能地图 → 屏幕的逐项映射**（3 项无落点 = 已定延后，非遗漏）、**25 屏 × 4 态（正常/空/加载/错误）状态覆盖矩阵**；③ 新建 **`prototype/index.html`**（**可交互原型**，单文件零依赖）—— 25 屏全覆盖 + 左侧页面索引面板 + 关键交互（chip 切换 / 搜索过滤 / 底部弹层 / 状态流转+Snackbar 撤销 / 删除+撤销 / 回收站恢复 / 属性定义编辑 / 首次设置 / 减弱动效开关）。**验证**：25 路由逐屏巡检 —— **无 JS 错误、无空屏、无 `undefined`/`NaN` 泄漏、弹层数量正确**；状态流转→Snackbar 撤销链路实测可用。**修掉的 4 个实现缺陷**：弹层挂 `#device` 导致**导航后旧弹层残留**（真 bug，已在 `render()` 中显式清理）· `SPEC-ui.md` §1.1 与新文件**两份屏幕清单会漂移**（改为指向 `SPEC-screens.md`）· `value_type` 的「改属性定义」与「改属性值」被混为一谈（拆为两种模式，前者写 `type_def` 零发版，后者写 `Property`）· 恢复码步骤的「下一步」**未被「已抄录」门控**（规格要求此步不可跳过，已加 `disabled`）。**同步**：`CLAUDE.md` §2.3 目录树（新增 `prototype/`）+ §6.1 文档体系表（新增 `SPEC-screens.md`）+ `HANDOFF.md` §1 必读顺序与 §2 状态表。**代码零改动，Rust 侧 99 测试仍全绿** |
| **V2.9** | 2026-11-08 | **D35 · 视觉体系定案：固定品牌色板 + 全自建组件 + 自建字阶 + 玻璃材质（取代 D30 的视觉层；D30 交互层仍有效）**（本次有代码改动）。**决定性论据**：**Material You 与玻璃材质原理互斥** —— 动态取色把整个界面染成壁纸色，**背后就没有可折射的内容了**，玻璃会退化成"一片带壁纸色的模糊糊"；动态取色是给界面染色，玻璃是让界面透出背后，方向相反。**D30.1 的论据（"不上架 → 自建视觉语言是纯成本"）被显式推翻** —— 保留其前提（个人自用、不上架），推翻其推论（辨识度的来源不是"和别的 App 不一样"，而是"这是我自己的东西"）。**D30 的交互层结论全部保留**：交互范式 = M3、间距 token、状态色固定、跨端 token 单一数据源、排除 Fluent 与 HIG。**文档层**：① `DESIGN-decisions.md` **追加 D35**（D30 原文不动，末尾加指向）；② `DESIGN-ui.md` **整篇重写 v3.0**（色板 / 字阶 / 组件清单 / 材质配方 / **背景模糊的平台限制** / 无障碍补齐清单 / 分批落地）；③ `design-tokens.json` **升 v3.0.0** —— 删除 Material You 说明段，新增 **67 个色 token（每个深浅两套）+ 5 级字阶 + 16 个尺寸**，格式统一 `#RRGGBBAA`；④ `SPEC-ui.md` 组件名与视觉引用同步；⑤ `CLAUDE.md` §1.3 约束 16/17/18 改指 D35 + §9 本条。**代码层**：① `theme/Color.kt` **由 `tools/gen_color_kt.py` 从 JSON 生成**（134 个常量 + 67 字段 palette；**改 token 必须走生成器，禁止手改**）；② 新建 `theme/Type.kt`（5 级自建字阶：衬线 Display/Title + 无衬线 Body + 全大写 Label + 等宽 Numeral，**用系统 Noto Serif CJK，不打包字体**）；③ `theme/Spacing.kt` 增 `Radius`（4 档）与 `Dock`（5 档几何）；④ `theme/Theme.kt` **删掉 `dynamicLight/DarkColorScheme`**，改为固定色板 + 自建字阶 + `LocalZNotePalette`；⑤ 新建 `theme/Material.kt`（玻璃材质：`GlassSurface`/`GlassStrip`/`GlassBackdrop`/`Masthead`/`StatTile`/`SearchSlot`/`ZNoteChip`/`StateBar`）+ `theme/Dock.kt`（`ZNoteDock` 悬浮药丸含**马鞍凹口 path** + `CaptureFab` + 4 个自绘 SVG 图标）；⑥ `theme/Components.kt` 换自建字阶与固定色板；⑦ `ui/HomeScreen.kt` 首屏改造（刊头 + 统计四宫格 + 搜索槽 + chip 行 + 玻璃条列表 + 悬浮捕获按钮）。**平台约束（如实记录）**：Compose **没有 CSS `backdrop-filter`**，`Modifier.blur` 只模糊自身与子节点 —— 故采用 `GlassBackdrop`（**背景层自己模糊**）方案，`Modifier.blur` 需 API 31，`minSdk = 31` → **全覆盖、无降级分支**；**不做逐像素折射**（需 AGSL + API 33 + 降级分支）。**门禁**：`core-cli/tests/tokens.rs` **重写** —— 从「状态色 + 尺寸」扩到 **颜色 / 字阶 / 尺寸三段双向全集断言**（JSON 有而 Kotlin 无 → 红；反之亦然），并断言"深色完成色更亮""浅色强调色更深"两条语义规则。**验证**：`cargo test` **100 全绿** + `cargo clippy --all-targets -- -D warnings` 干净；`assembleDebug` / `assembleRelease` / `testDebugUnitTest` ✅（**`--rerun-tasks` 强制重编译**，Kotlin 24 测试全绿）。**⚠️ 未做**：详情页 / 捕获页的视觉改造、底栏挂载（依赖阶段 B 导航）、§6 无障碍补齐清单的落地 —— 见 `docs/DESIGN-ui.md` §7 分批计划。**待真机复验** |
| **V2.10** | 2026-11-08 | **应用内更新的客户端实现（D34 落地）**（本次有代码改动）。**此前只有规格（`SPEC-update.md`）+ 服务端工具（`serve_update.py`），客户端零实现** —— 本次补齐。
**范围**（Zpy 拍板）：做「关于与更新」**最小屏**（S20 精简版，挂在 `MainActivity` 的 if-else 分支，**不引入 NavHost** —— 那是阶段 B 的 B-1）+ **只做局域网直连**（中继 R2 留阶段 C，接口按规格留好）。
**代码**：新建 `update/` 9 个文件 —— `UpdateManifest`（清单数据类 + 解析 + **5 条校验规则** + `UpdateError` 分类）、`UpdateSource`（接口 + `LanUpdateSource`）、`UpdateNetworkPolicy`（**私有网段判定**）、`ApkVerifier`（**sha256 + 证书指纹双校验**，指纹从**已安装版本动态读**，不硬编码）、`ApkDownloader`（下载 + 空间预检 + 失败不留半截文件）、`ApkInstaller`（`PackageInstaller.Session`）、`UpdateInstallReceiver`（**静态**回执）、`UpdateStore`（baseUrl / 上次检查 / **最高 versionCode**）、`UpdateViewModel`（状态机）；新建 `ui/AboutUpdateScreen.kt` + `res/xml/network_security_config.xml`；改 `AndroidManifest.xml`（加 `networkSecurityConfig` + 静态 receiver，**不加任何权限**）；改 `HomeScreen.kt`（刊头 `⋮` 菜单入口）+ `MainActivity.kt`（分支）。**零新依赖** —— `HttpURLConnection` + `org.json`（Android 内置）。
**三个必须记录的发现**：
① **Android 的 `networkSecurityConfig` 不支持 CIDR** —— `<domain>` 只能填主机名，而局域网 IP 是**动态的**，无法预列 → 「只对私有网段放行明文」**在 manifest 层做不到** → 策略挪到**代码层**（`UpdateNetworkPolicy`：http 只允许私有网段/localhost，其余强制 https）。**原则没被放弃，只是换了执行位置**（`SPEC-update.md` §4.3 已如实修正）。
② **网上常见的安装写法在新 SDK 下编译不过** —— `SessionInfo.getConfirmationIntent()` 与 `PackageManager.getInstallSessionInfo(int)` **都是 @hide**；公开 API 只有 `PackageInstaller.getSessionInfo(int)`；且**新 SDK 里 `PendingIntent` 不再继承 `IntentSender`**（要显式取 `.intentSender`）。**正确路径**：`Session.commit(statusReceiver)` → **提交后系统安装器自动弹确认框**（因为我们没有 `INSTALL_PACKAGES` 权限 → 系统判定 `USER_ACTION_REQUIRED`）→ **不需要中转 Activity**（本项目已写好又删掉）。回执 receiver 必须**静态注册**（动态注册的收不到 PendingIntent 广播），`IntentSender` 必须 `FLAG_MUTABLE`。
③ **`org.json` 的 `optInt` 会把字符串 `"3"` 静默转成 3** —— 规格要求「正整数」，所以必须查**原始类型**（`json.opt("versionCode") is Number`），否则场景 6 形同虚设。
**门禁**：新增 **17 条 JVM 单测**（清单校验 8 + 降级防护 4 + 网络策略 5）→ Kotlin **24 → 41 全绿**。
**端到端验证**：`serve_update.py` 生成的**真实清单**被客户端 parser 正确解析（`certSha256` = `c4621987…` 与 keystore 指纹一致）；`aapt2 dump` 确认 APK 里有 `networkSecurityConfig` + 静态 receiver，且**没有** `REQUEST_INSTALL_PACKAGES` / `INSTALL_PACKAGES`（**零权限属性保住**）。
**验证**：`cargo test` 100 全绿 + clippy 干净；`assembleDebug` / `assembleRelease` / `testDebugUnitTest` 经 `--rerun-tasks` ✅（Kotlin **41 测试全绿**）。
**⚠️ 未做 / 风险**：① **中继 R2 源**留阶段 C；② **完整设置导航**（S13/S20 的正式路由）留阶段 B 的 B-1；③ **国产 ROM 真机验证未做**（`PackageInstaller` 在小米/华为/vivo 的回调与 AOSP 有差异）；④ ⚠️ **真机现在装的是 debug 签名的包** —— 系统会拒绝 release 包覆盖安装，**第一次测更新前必须先卸载重装**（丢本地测试数据；这正是 D34 记录的那条）；⑤ 下载的 APK 只在 `cacheDir`，安装后清理；⑥ **检查更新只在设置页手动触发**，绝不进启动路径（守 §7.2）。 |
| **V2.11** | 2026-11-08 | **真机三问题排查：安装失败 / 启动闪退 / 图标不显示**（本次有代码改动）。**① 图标不显示 —— 三处配置错误，全部修掉**：（a）**只有 `mipmap-anydpi-v26/ic_launcher.xml`，没有任何位图回退** → 很多 launcher（尤其国产 ROM 的桌面 / 分享面板 / 快捷方式）去找 `mipmap/ic_launcher` 的**位图**，找不到就显示空白 → 新增 `tools/gen_launcher_icons.py`（PIL 生成 5 密度 + 圆形版本，几何与 vector 一致）；（b）**`<monochrome>` 放在 `mipmap-anydpi-v26`** —— 该标签需要 API 33，部分 launcher 解析 adaptive-icon XML 遇到不认识的标签会**整个解析失败 → 图标完全不显示** → 拆到 `mipmap-anydpi-v33/`；（c）**manifest 缺 `android:roundIcon`** → 补 `@mipmap/ic_launcher_round` + 对应的 anydpi-v26/v33 XML。验证：`aapt2 dump resources` 确认 APK 内有 5 密度 PNG + anydpi + anydpi-v33 三套变体，`xmltree` 确认 v26 版**无** monochrome、v33 版**有**。**② 背景模糊 —— 发现并修掉一个设计实现缺陷**：D35 §4.1 原写「`GlassBackdrop` 背景层自己模糊」，**但 Compose 的 `Modifier.blur` 模糊的是自身与子节点** → 放在页面最底层时，模糊的只是它自己的纯色底与光斑，**玻璃面在它上面根本看不到被模糊的内容** → 既无效果，**又有 GPU 崩溃风险**（API 31 上 `RenderEffect` 在部分设备/GPU 上会崩）。改为 **Solid Glass 配方**：多层径向渐变光斑（零 GPU 特效、零性能开销、无降级分支）。`DESIGN-ui.md` §4.1 已如实记录这段错误与修正。**③ 版本号递增到 3**（`versionCode 3` / `versionName 0.3.0`）→ debug + release 两个包均已出。**验证**：`assembleDebug` + `assembleRelease` 经 `--rerun-tasks` ✅；`aapt2 dump` 核对图标资源 ✅。**⚠️ 未解决**：**启动闪退的根因尚未定位** —— 设备未连 adb，拿不到 logcat；已排除的最可疑项（`Modifier.blur`）已修。**下一步**：装 **debug 包**（同 debug keystore 签名 → **可覆盖安装、数据保留、无需卸载**）验证闪退与图标；若仍闪退，用 `adb logcat -d -b crash` 抓堆栈，或**再打开一次看是否显示 V2.4 的错误页**（含 SQLite 版本 + trigram 状态 + 堆栈，截图即可定位）。 |
| **V2.12** | 2026-11-08 | **「点桌面图标闪退」的根因定位与诊断链加固**（本次有代码改动）。**根因（已定位）**：**捕获入口 ⑤ 的前台服务 `CapsuleService.onCreate` 用了两参数的 `startForeground(id, notification)`** —— **Android 14+（API 34）起，manifest 声明了 `foregroundServiceType` 时，两参数版本会抛 `IllegalArgumentException`**（调用传入的类型与 manifest 声明的不一致就被拒）→ **前台服务里抛异常 = 整个 App 进程被杀** → 表现就是「点桌面图标闪退」。⚠️ **调用方抓不到**：`CapsuleNotifier.start()` 的 try/catch 只包住 `startForegroundService()` 那一次调用，服务内部的崩溃发生在**另一个执行流**（服务的 onCreate）→ 完全不在 try 范围里。**修法**：① 改用 `ServiceCompat.startForeground(..., ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST)`（官方推荐，避开 API 34+ 的类型校验）；② **`CapsuleService.onCreate` 整个包 try/catch** —— 前台服务是「锦上添花」的功能，崩了最多没有常驻通知，**绝不能拖垮整个 App**；③ `CapsuleNotifier.ensureChannel` 也包 try（某些 ROM 上 `createNotificationChannel` 会抛，且它在**启动路径**上）；④ `CaptureShortcut.requestPinOnce` 补 try/catch（`requestPinShortcut` 会启动系统确认 Activity，各家 ROM 差异大）。
**同时修掉一个让问题「永远查不出来」的诊断 bug（V2.4 遗留）**：**`CrashReporter` 用 `apply()` 写崩溃记录 —— 异步写盘，而紧接着的 `previous.uncaughtException()` 会立刻杀进程 → 写盘没落盘，记录就没了** → **下次启动读不到崩溃记录 → 用户看到的永远是「闪退」，而不是可读的诊断页** → 永远定位不到问题。**改为 `commit()`（同步写盘）** —— 崩溃时阻塞主线程几十微秒完全可以接受。
**新增诊断链（让用户零工具就能把堆栈交出来）**：① 新建 `diag/BootTrace.kt` —— 启动路径每个关键节点**同步**写「最后已知步骤」（`app:onCreate` → `db:creating` → `db:created` → `store:defaultType` → `store:typesLoaded` → `store:indexEnsured` → `app:ready`），**崩溃记录丢失时它仍能指出崩在哪**；② `ErrorScreen` 增「**复制诊断信息**」按钮 → 剪贴板（**只含堆栈 + 环境 + 启动步骤，无业务数据**，守 §7.2）→ 用户粘给开发者即可，**不需要 adb**；③ `MainActivity` 的崩溃页 / DB 错误页都带上「上次启动步骤」。
**排查过程中排除的假设**（都查证过，不是猜）：启动路径的**全部 SQL**（`tools/repro_startup_sql.py --no-trigram` 全绿）、建表语句**无其他可选扩展依赖**（只有 FTS5，已探测）、`NoteStore` **不再依赖 JSON1**（V2.7 已改 LIKE）、图标资源（3 处配置错误已修）、`Modifier.blur`（V2.11 已改为径向渐变）、`themes.xml`（标准 parent）。
**版本号递增到 4**（`versionCode 4` / `versionName 0.4.0`）→ debug + release 两包均已出。
**验证**：`assembleDebug` / `assembleRelease` / `testDebugUnitTest` 经 `--rerun-tasks` ✅（Kotlin **41 测试全绿**）；`cargo test` 100 全绿。
**⚠️ 待确认**：**根因是「高度可能」而非「已验证」** —— 设备未连 adb，无法在本机复现。若装上 versionCode 4 后**仍然闪退**：再打开一次 App 应显示**错误页** → 点「**复制诊断信息**」→ 粘贴给我即可定位（**不必再装 adb**）。 |
| **V2.13** | 2026-11-08 | **D35 视觉落到全部界面 + 深浅主题切换**（本次有代码改动）。**上一轮只改了首屏**，详情页 / 捕获页 / 错误页仍是 M3 组件 —— 本轮补齐，**dir-16（深色）与 dir-17（浅色）两套设计稿现在都能在 App 里看到**。
**新增 D35 组件**（`theme/Material.kt`）：`ZNoteTopBar`（返回/关闭 + 衬线标题 + 发丝线，可换字形 `✕`）· `ZNoteTextField`（玻璃面 + 内嵌 `BasicTextField` + 占位符 + 错误文案 + 可自动聚焦）· `ZNoteDivider`（1dp `glassHair` 发丝线）· `ZNoteButton`（主 = 琥珀渐变实心 / 次 = 玻璃面）· `ZNoteChip` 增**尾部插槽**（标签的删除标记）。
**界面改造**：① `BlockDetailScreen` —— `TopAppBar`→`ZNoteTopBar`、`InputChip`/`AssistChip`/`FilterChip`→`ZNoteChip` + `StateBar`、`OutlinedTextField`→`ZNoteTextField`、`HorizontalDivider`→`ZNoteDivider`、`Scaffold`→`GlassBackdrop`（`DatePicker` 暂保留 M3 —— 自建日历成本过高，配色已由固定色板驱动）；② `capture/CaptureActivity` —— 同上换自建组件 + `imePadding`（保存按钮不被键盘顶出）+ 关闭用 `✕`（SPEC-ui §2.5 第 2 条）；③ `ui/ErrorScreen` —— `Card`→`GlassSurface` + 自建字阶（**错误页也必须符合设计**，它是最常被截图的一屏）。
**深浅主题切换（D35.5 的落地）**：新增 `theme/ThemeMode`（`SYSTEM` / `DARK` / `LIGHT`）+ `theme/ThemeStore`（SharedPreferences 持久化）；`ZNoteTheme(themeMode)` 取代原来的 `darkTheme` 参数；入口在**首屏刊头 `⋮` → 外观**；**独立 Activity（捕获页）也读同一偏好** —— 否则从磁贴拉起的捕获页与主 App 深浅不一致。浅色版不是反色，是**另一套材质**（约一半 token 语义方向翻转），两套都完整实现。
**版本号递增到 5**（`versionCode 5` / `versionName 0.5.0`）→ debug + release 两包均已出。**验证**：`assembleDebug` / `assembleRelease` / `testDebugUnitTest` 经 `--rerun-tasks` ✅（Kotlin **41 测试全绿**）；`cargo test` 100 全绿。
**⚠️ 下一步（后端）**：`core-sync` 客户端（Zpy 拍板）—— 按 `SPEC-core-sync.md` 实现 oplog 客户端 + 9 步状态机 + 两个链头锚点 + 重试退避 + 本地背压；**中继用假服务器测**（双设备收发），不依赖真实 CF 账号。**⚠️ 阶段 A 的真机复验（A1/A3 生死判据）仍零观测** —— 本轮的前端改造让「视觉方案落地」这件事可验证了，但**用户会不会用**仍未验证。 |
| **V2.14** | 2026-11-08 | **core-sync 客户端实现（Zpy 拍板的后端范围）**（本次有代码改动）。`core-sync` 从「仅骨架」变成可运行代码 —— **oplog / 状态表 / cursor / 两个链头锚点 / 验签验链 / 9 步同步状态机**。
**新增**（`core-sync/src/`）：`op.rs`（`SyncOp` 线上格式 + **`OpSigner`：签名在 op 产生时完成**，§2.2 —— 签名覆盖 `prev_hash`，发送时再签会让链序乱）· `state.rs`（**oplog 是唯一可信的真相**，D24）· `verify.rs`（**客户端侧验签 + 验链五步** —— T3 下中继的校验可被绕过，客户端必须在写进状态表**之前**自己验完）· `transport.rs`（**`Transport` trait**）· `client.rs`（**9 步状态机**）· `error.rs`（失败分类：可重试 / 不可重试）。
**两条硬约束的落地**：① **两个链头锚点不能合并**（`chain_head` 上链 / `verified_head` 验证）—— 合并会产生**假阳性断链告警**，那会训练用户忽略告警；② **仲裁比较器必须与中继、与其他客户端共用同一份定义**（D23）→ 给 `core-model` 追加 `cmp_arbitration_meta`（只比 `(lamport, device_id, instance)`），`cmp_arbitration` 改为调它 —— **一处定义**。
**架构纪律**：**core-sync 不引入 HTTP 客户端依赖**（core 是可移植纯逻辑，`CLAUDE.md` §2.3）—— 传输由 `Transport` trait 抽象，实现放 `core-cli` / Android 侧，**测试用假中继**跑双设备收发（不依赖真实 CF 账号）。
**配套改动**：`core-crypto` 追加 `build_sign_msg_v2`（签名链 v2 = `aad ‖ enc(nonce) ‖ enc(ciphertext) ‖ enc(prev_hash)`；v1 保留不动，**验证时依次尝试两种格式**，`SPEC-core-crypto.md` §3.6.3）。
**测试**：假中继 + **5 条端到端**（双设备收发 / **中继篡改密文被拒收且告警** / 幂等重推中继不重复存 / stale 被拒但**仍留在 oplog**（D24）/ **远端旧值不覆盖本地新值**）。
**⚠️ 测试抓到一个真实缺陷并已修**：**本地产生的 op 没进状态表** → 远端来一条**旧值**时会因「表里没有本地值」而直接覆盖它 → **本地新值被旧值顶掉**。修法：`record_local` 同时更新状态表（状态表是「当前值」的派生视图，本地 op 也是当前值）。
**验证**：`cargo test` **100 → 105 全绿** + `cargo clippy --all-targets -- -D warnings` 干净。
**⚠️ 未做**：HTTP 传输实现（`core-cli` 侧）· 附件通道（R2）· 退避与网络切换自适应（§4.1 / §4.3）· compaction（§4.4）· 换机 join 流程 · **中继侧（`relay/` 的 Worker + DO）仍是骨架** —— 本轮只做客户端。 |
| **V2.15** | 2026-11-08 | **HTTP 传输实现 + 双设备验证器（真 HTTP）**（本次有代码改动）。把 `core-sync` 的 `Transport` trait 接到**真 HTTP** 上 —— 此前只有内存假中继（`core-sync/tests/`），只验证了**协议语义**，没有验证**传输层**。
**代码**：`core-cli/src/http_transport.rs`（**`HttpTransport`**：reqwest + rustls，`GET /v1/changes?cursor=N` + `POST /v1/sync`，超时 30s / 连接 5s，§4.5）· `core-cli/src/relay.rs`（**测试用 HTTP 中继**（axum）：`/v1/changes` + `/v1/sync` + `/v1/health`；仲裁**直接调 `core_model::cmp_arbitration_meta`** —— 与客户端**共用同一份定义**，D23；**不解密 value**）· `core-cli/src/sync_demo.rs`（**双设备验证器**：两台设备经真 HTTP 双向收发 + 断言）· `core-cli/src/lib.rs`（抽出可复用部分供集成测试引用）· `main.rs` 加 `relay` / `sync-demo` 两个子命令。
**架构纪律（不变）**：**`core-sync` 仍然零 HTTP 依赖** —— HTTP 实现在 `core-cli`（桌面端）与 Android 侧（`HttpURLConnection`，与应用内更新同一套做法，避免把体积与 NDK 成本带进 APK）。**生产中继仍是 `relay/` 的 CF Worker + DO** —— 这里的 axum 中继**只用于本地双设备验证**；它用 Rust 的 `cmp_arbitration_meta` 保证与客户端一致，而生产中继是 TS，**必须逐字节照抄**（D23 的警告：JS Number 只能安全表示 2^53 → `lamport` 必须用 `BigInt`）。
**依赖**：新增 `reqwest` / `axum` / `tokio` —— **全部在 `core-cli`**，`core-*` 三个纯逻辑 crate 的依赖**零变化**。
**验证**：`core-cli/tests/http_sync.rs` —— **真起一个 axum 中继 + 两个客户端设备走 HTTP**，断言双向收发 ✅（自动化，不再只能手动跑）；`cargo test` **105 → 106 全绿** + `cargo clippy --all-targets -- -D warnings` 干净。**手动验证**：`core-cli relay --port 8080` + `core-cli sync-demo --relay http://127.0.0.1:8080` → 「🎉 双设备验证通过」。
**⚠️ 未做**：退避与网络切换自适应（§4.1 / §4.3）· compaction（§4.4）· 附件通道（R2）· 换机 join 流程 · **`relay/` 的 CF Worker + DO 仍是骨架**。 |
| **V2.16** | 2026-11-08 | **core-sync 的退避与重试（SPEC §4.1）**（本次有代码改动）。此前只有 `SyncError` 的分类，**没有退避计算、没有重试循环** —— 网络抖一下就整轮失败。
**代码**：`core-sync/src/retry.rs` —— `Backoff`（`delay(n) = min(base × 2^n, cap) × jitter`，base=2s / cap=5min / jitter=±20%）· `RetryPolicy`（**会话总时长预算 ≤ 5min** + 最大重试次数 `max_retries`）· `SyncError::is_retryable()`（**失败分类**）· `SyncError::is_user_visible_immediately()`。
**三条硬约束的落地**：① **必须带抖动** —— 不带抖动 → 多设备同时重试 → 打死中继；**抖动种子由调用方注入**（生产用时间戳、测试用固定值 → **测试确定性**）；② **不可重试类不进重试循环** —— 否则变成「疯狂重试一个必然失败的请求」；③ **总时长预算** —— 单次会话累计重试 ≤ 5 分钟，超出即结束本轮等下一个触发。
**HTTP 状态码映射**（§4.1 的分类表）：**5xx / 429 / 408 → 可重试**（网络类 / 限流 / 服务端临时不可用）；**其余 4xx → 不可重试**（`update_required` / `bad_signature` / `unknown_device`）。**一致性类（断链 / 锚点不符 / 验签失败）→ 不可重试且立即可见** —— 不能被自动重试掩盖（那会训练用户忽略告警）。
**架构纪律**：`core-sync` **仍零 runtime 依赖** —— 退避计算与分类是纯逻辑，**sleep 与循环由传输实现做**（core-cli 用 tokio、Android 侧用协程），两边**共用同一份退避公式**，不会漂移。
**语义澄清**（写测试时发现并消除的歧义）：`max_retries = N` → **总请求次数 = 1（首次）+ N（重试）**；字段名用 `max_retries` 而非 `max_attempts` 就是为了消除这个歧义。
**测试**：4 条纯逻辑（退避序列 / 抖动边界与可复现 / 会话预算 / 失败分类）+ **3 条 HTTP 端到端**（**5xx 会退避重试** / **4xx 绝不进重试循环** / 重试耗尽后交出最后一次错误）。
**验证**：`cargo test` **106 → 113 全绿** + `cargo clippy --all-targets -- -D warnings` 干净。
**⚠️ 未做**：§4.2 同步触发时机表（依赖 Android 侧调度，且**冷启动路径禁止联网**）· §4.3 网络切换自适应（依赖附件通道）· §4.4 oplog 背压与 compaction · **`relay/` 的 CF Worker 仍是骨架**。 |
| **V2.17** | 2026-11-09 | **core-sync 的 oplog 折叠与磁盘背压（SPEC §4.4）**（本次有代码改动）。`core-sync` 的纯逻辑部分至此收口。**代码**：`core-sync/src/compaction.rs`（`evaluate` 背压判定 / `Pressure` 三档文案 / `BackpressurePolicy` 阈值）· `state.rs`（`SyncState::compact` + `folded_head` 折叠点 + `chain_anchor` 验链起点 + `estimate_oplog_bytes`）· `client.rs`（**步骤 9 `maintain()`**）。
**三条硬约束的落地**：① **磁盘不足时捕获永远可用**（P1）—— 背压只决定「暂停什么」，**绝不拒绝本地写入**，不设「队列满就拒收」这条退路；② **折叠只能丢链首连续前缀** —— `prev_hash` 是**签名覆盖**的，丢链中间的 op 会让后面 op 指向不存在的 op → **验链断裂 → 「中继篡改」的假告警**（比没有告警更糟）；折叠点 = 被丢前缀末条的签名哈希 → 验链起点改用它，链仍自洽；③ **必须保留**胜者 / 每设备最新版本 / 全部墓碑 / **未被确认的 op**（丢了就是丢数据）。
**顺带修掉两个真实缺陷**（都是本轮实现逼出来的，各配回归测试）：① **块级删除事件根本同步不过去** —— 删除事件的 `device_id` 字段是**空串**（`create_delete_op` 只填 `deleted_device`）→ 验签分组按 `device_id` 分时所有删除事件混进一个空设备组 → 那组链永远验不上 → **D27 的删除语义在同步层直接失效**；修法：新增 `SyncOp::author_device()` 并改用它分组。② **同字段多版本会无限重推** —— 中继的 `accepted`/`rejected` 只给 `(block_id, key)` → 客户端分不清是哪一条被接受 → 只标第一条 → 其余永远「未确认」→ **每次同步都重推**（打死中继）且永远进不了可折叠集合；修法：**协议带上仲裁元信息**（`lamport`/`device_id`/`instance`）→ 客户端三元组全等匹配（**已同步改 `SPEC-core-model.md` §4.2**）。③ **客户端必须登记自己** —— 中继按 rev 返回**所有**变更（含同设备其他实例推的）→ 没登记自己的公钥就会报「未登记设备」的**假告警**（手动跑 demo 时暴露）。
**架构纪律**：`core-sync` **仍零 runtime / 零 HTTP 依赖** —— 磁盘数字（`oplog_bytes` / `free_disk_bytes`）**由调用方给**（Android 从 `StatFs` 取），core 只做判定与折叠。
**测试**：**10 条新用例**（背压三档 / 折叠保留规则 / 墓碑不丢 / 未确认不丢 / **折叠后验链仍自洽** / 折叠后本地写入照常可用 / 确认集合同步瘦身）+ **2 条回归**（删除事件能同步 / 同字段多版本不再重推）+ demo 端到端（真 HTTP 下折叠后同步正常，链未断）。
**验证**：`cargo test` **113 → 126 全绿** + `cargo clippy --all-targets -- -D warnings` 干净。
**⚠️ 已知局限**：前缀折叠在「链首存在必留 op」时会被挡住 → oplog 增长**放缓而非停止**；彻底解决需引入「跳跃区间表」（协议级改动），待 oplog 真逼近 200MB 时再做。
**⚠️ 未做**：附件通道（R2）· 换机 join（X25519）· §4.2 触发时机表 · §4.3 网络切换自适应 · **`relay/` 的 CF Worker 仍是骨架（需 Zpy 的 CF 账号）** · **Android 侧 `core-bridge` 未建（Rust core 还没接进 APK）** → **已在 V2.18 补上**。 |
| **V2.18** | 2026-11-09 | **core-bridge：Rust core 真正接进 APK（UniFFI）**（本次有代码改动）。此前 Rust core 只是"桌面端有、Android 端没有"—— Android 侧的 typedef 编解码是**手写第二套实现**（靠黄金向量防漂移）。本次打通 **Rust → .so → JNA → Kotlin** 整条链路。**新增 `core-bridge/` crate**（workspace 成员，依赖 core-model）：`#[uniffi::export]` 暴露 `encode_type_def` / `decode_type_def` / `validate_type_def` / `roundtrip_type_def`；`BridgeError` 与 `core-model` 的 `TypeDefCodecError` 变体一一对应。**Gradle 集成**（`android/app/build.gradle.kts`）：`generateRustCargoConfig`（从 `local.properties` 的 `sdk.dir` 推导 NDK 路径，**不硬编码**）→ `buildRustAndroidLibs`（cargo 交叉编译，**只编译本机已装的 Rust target**）→ `generateRustKotlinBindings`（`uniffi-bindgen` 从 `.so` 生成 Kotlin，**产物在 build 目录、每次构建重新生成 → 不可能漂移**）→ `buildRustHostLib`（宿主 `.dll`，给 JVM 单测）。**测试**：新增 `TypeDefBridgeTest`（**8 条真调 Rust**）—— 用同一份 `typedef-vectors.json` 黄金向量断言 Rust 侧编码结果与权威向量一致 + 往返稳定 + 三类错误路径。**JVM 单测能真调 Rust**：Android 的 `.so` 是 ELF、JVM 加载不了 → 单元测试加载**宿主平台 `.dll`**，**绑定代码完全相同** → **不需要真机或模拟器**。
**三个必须记录的坑**：① **UniFFI 的 metadata 在 `.symtab` 里**，而 workspace release profile 是 `strip = true` → `uniffi-bindgen` 报 "No UniFFI metadata found" → Android 交叉编译必须 `-C strip=none`；⚠️ 但打包进 APK 的那份要 strip（未剥离 4.5MB/ABI → 剥离 483KB → **release APK 19.9MB → 5.3MB**）→ **两份产物**：未剥离的生成绑定、剥离的打包。② **NDK 的 `aarch64-linux-android21-clang.cmd` 不能被 cargo 直接 spawn**（`.cmd` 是批处理，`CreateProcess` 不认）→ 用真正的 `clang.exe` + `--target=` 参数；`ring`（core-crypto 依赖）要编 C 代码，**cc-rs 必须显式给 `CC_<target>` / `CFLAGS_<target>` 环境变量**（`[target.X]` 段里的设置不会变成环境变量）。③ **JNA 必须锁 5.17.0** —— JNA 从 5.18 起**不再发布 Android 的 aar 变体**；且 JVM 单测加载 `.dll` 时 JNA 找不到库 → 用 UniFFI 的 `uniffi.component.<crate>.libraryOverride` 系统属性直接给绝对路径。
**顺带修掉一个真实规则分歧**（接 core-bridge 逼出来的）：**Rust 侧的 `TypeDef::validate` 缺「枚举选项属于属性 → 其 `value_type` 必须是 `Enum`」这条规则**（Android 手写实现一直有）→ 两侧行为不一致（Rust 更宽松）。**修法**：core-model 加 `DefinitionError::EnumValuesWithoutEnumType` + 校验 + 2 条 Rust 回归测试；黄金向量无变化 ✓。
**验证**：`cargo test` **126 → 132 全绿** + clippy 干净；Kotlin **41 → 49 全绿**（含 8 条真调 Rust）；`assembleDebug` / `assembleRelease` ✅，**APK 内含 4 个 ABI 的 `libznote_core_bridge.so`**（release 5.3MB）。
**⚠️ 未做**：`relay/` 的 CF Worker + DO（**需 Zpy 的 CF 账号**，本轮未动）· core-crypto / core-sync 的接入（B-2/B-3）· Android 侧**改用** Rust 实现（当前 Kotlin 手写实现仍在用，接上只是并行验证）· JNA aar 带入的 `libjnidispatch.so`（4 ABI 共 ~700KB）。 |
| **V2.19** | 2026-11-09 | **返回键修好 + 阶段 A 剩余工程活清零**（本次有代码改动）。**① 返回键**：此前 `MainActivity` 用 if-else 链做"导航"（首屏 / 详情 / 关于更新）且**没有 BackHandler** → 按返回键直接 finish 整个 Activity → **直接退出应用**；侧滑返回同理。修法：① 改成**单一界面栈**（`ZNoteScreen` sealed + `rememberSaveable` 的编码栈），返回键**逐级回退**；② 根界面按返回 → 提示「再按一次退出」，2 秒内再按才退出（防误退）；③ 用 **`PredictiveBackHandler`** 而不是 `BackHandler` —— 后者在 Android 13+ 的侧滑返回下**没有跟手动画**（会「一顿」地跳走）；④ manifest 加 **`android:enableOnBackInvokedCallback="true"`** —— targetSdk 35+ 时**不显式声明，系统侧滑就直接退出应用**（这正是用户看到的现象）。官方语义（activity-compose 的 KDoc）：`onBack` 收到 `Flow<BackEventCompat>`，**Flow 正常完成 = 手势被提交**、取消则抛 `CancellationException` → 所以**状态只能在提交后改**，否则界面提前跳走、动画就断了。
**② 阶段 A 剩余的两块工程活**（都直接服务 A1/A4 判据）：**近 7 日统计**（首屏原来只有「今日」→ A1 判据是「**7 日滚动**日均 ≥8」，只看今天会误判；数据表 `usage_stats` 本就有 `day` 字段 → 加 `NoteStore.capturedLast7Days()` + 首屏一行「近 7 日 N 条 · 日均 X」）· **冷启动测量脚本** `tools/measure_cold_start.py`（A4 判据 p95 < 800ms；`adb shell am start -W` 多轮采样 + 每轮 `am force-stop` 保证冷启动 + 丢弃预热轮 + **最近秩法**取 p50/p95 + 直接给是否达标；纯标准库）。
**③ `rust-toolchain.toml`** —— **版本要求钉在项目里，安装位置在环境里**（与 `android/local.properties` 指向 SDK 同理）。⚠️ 写 `channel = "1.97.1"` 会让 rustup **另装一套**（约 1GB，而本机 stable 就是 1.97.1 且已带 4 个 target）→ 改用 `channel = "stable"` + 注释写明实际版本号，零下载。
**④ 顺手修掉 Gradle 配置缓存告警** —— `doLast` 闭包里引用脚本级 val（`androidTriples`）与 Gradle 的 `layout` → 报 "cannot serialize Gradle script object references"；修法：**所有引用在配置块内先转成普通值**（File / String / Map）。
**验证**：`cargo test` **132 全绿** + clippy 干净；Kotlin **49 全绿**；`assembleDebug` / `assembleRelease` ✅（release 5.4MB，含 4 个 ABI 的 Rust core）。
**⚠️ 仍需真机验证**：返回键的**逐级回退**与**侧滑动画**（本机无设备、无模拟器）· 冷启动 p95 的**真实数字**（脚本已就绪，等你插上手机跑一条命令）· 阶段 A 的 A1/A3 连续 2 周观测（**仍是零观测，最大风险**）。 |
| **V2.20** | 2026-11-10 | **「检查更新」不再需要先配置**（本次有代码改动）。**触发问题**：Zpy 问「不能直接点检查更新就检测最新版下载安装吗？现在还得设置一下」。**排查发现更新功能此前根本不能用** —— 两个 APK **都缺 `INTERNET` 权限**（`aapt2 dump permissions` 实测），而文档里写的「刻意零权限」当时**只核对了安装类权限**（`REQUEST_INSTALL_PACKAGES` / `INSTALL_PACKAGES`），漏了「联网功能本身需要 INTERNET」→ `HttpURLConnection` 被系统直接拒绝，**填对地址也必然失败**。**修法**：① manifest 加 `INTERNET`（普通权限、无运行时弹窗）—— 文档表述同步改为「**无安装类权限 + 有 INTERNET**」（`SPEC-update` §6/§7）；② **清单的 `url` 改为相对路径**（§3.1.1）—— 原方案把提供方的**默认路由 IP** 写死进清单，而提供方可能有多块网卡、手机能连上的那块未必是默认路由那块 → 下载会指向连不上的地址；客户端改用「**实际连上的那个源**」解析；③ **多源按序尝试**（§4.4）：上次成功 → 中继 → 手填地址 → **局域网自动发现**，第一个取到清单的即采用，单源失败**不弹窗**（电脑没开机是正常情况）；④ **局域网自动发现协议**（§4.5，UDP 广播）：`serve_update.py` 在**同端口**开 UDP 应答（回本机**全部 IPv4** —— 多网卡时手机挨个试探），手机发 `ZNOTE-UPDATE-DISCOVER/1` 广播 → 拿到候选地址 → 逐个试 `latest.json`；⑤ **新建 `relay/`**（目录此前根本不存在）：更新分发 Worker（`/latest.json` + `/apk/*` 走 R2 + `/v1/health`）+ `wrangler.toml` + README —— **零密钥零鉴权**（信任根是 Android 签名验证，中继被控制也换不掉 APK）；中继地址经 `local.properties` 的 `relay.updateUrl` **构建期注入** `BuildConfig.RELAY_UPDATE_URL`（未配置 = 空串 = 跳过该候选源）；⑥ `SPEC-update` 升 **v1.2**。**顺带修掉两个真实缺陷**：**① `serve_update.py` 在 Windows 上直接崩** —— 控制台默认 GBK，打印 `⚠️`（U+26A0）抛 `UnicodeEncodeError` **让服务起不来** → 加 `force_utf8_output()`（`reconfigure(encoding="utf-8", errors="replace")` + 控制台代码页 65001）；**② Git Bash 把 `--url-prefix /apk` 路径转换成 `C:/Program Files/Git/apk`** → 生成指向本机目录的坏 URL → 前缀一律**不带前导斜杠** + 脚本检测到被转换的形态**直接报错**。**验证**：UDP 探测往返实测通过（回环 + 广播均收到 `{"app":"znote","port":8000,"ips":[…]}`）+ HTTP 端到端（清单相对 url → 客户端解析 → 下载 APK → **sha256 与清单一致** ✅）；Kotlin **63 测试全绿**（新增 8 条发现协议解析 + 6 条 URL 解析）；`assembleDebug` / `assembleRelease` ✅（versionCode **7** / 0.7.0）；`aapt2 dump permissions` 确认两个 APK **已有 `INTERNET`**。**⚠️ 未做**：**中继部署验证阻塞在 Zpy 的 CF 账号 + `wrangler` 登录**（代码已就绪，见 `relay/README.md`）· **同步中继（DO + oplog + 仲裁）仍未写**（阶段 C）· **Windows 防火墙可能拦 UDP 入站**（脚本会提示，手填地址可绕过）· 真机上的自动发现与安装流程**待验证** |
| **V2.21** | 2026-11-11 | **首次真机验证（vivo V2080A / Android 11 / API 30）**（本次有代码改动）。**① 阻塞点：`minSdk = 31` 装不上** —— vivo 报「解析软件包时出现问题」（设备 API 30 < 31）。**按 Zpy 决策降到 `minSdk = 30`**：依据是 `minSdk 31` 的原始理由「对齐 M3 动态取色」**已随 D35 失效**（改固定品牌色板）+ V2.11 移除 `Modifier.blur` → **代码已无 API 31+ 硬依赖**（无 `RequiresApi`、NDK 用 `android21`、Compose/Room/JNA 的 minSdk ≤21）。代价仅「Android 11 无侧滑返回动画」。**② 清单 10 项实测**：闪退✅ / 返回键逐级回退✅ / 二次退出✅ / **A4 冷启动 p95 = 334ms**（阈值 800，余量 58%）✅ / **A2 = 2 次交互**✅ / 图标+胶囊+小部件✅；**A1/A3 仍需连用 2 周**（零观测）。**顺带验过**：Share target 中文落盘✅、`block_search` 索引✅、**中文子串检索全命中**（这台走 LIKE 降级路径 —— Android 11 的 AOSP SQLite 3.28 **连 FTS5 模块都没有**，比「无 trigram」更靠前一层，但 V2.4 的运行期探测正确降级、未闪退）、`max_len` 拒绝✅。**③ 三个新发现**：**(a) 🐛 更新链路的「安装确认」在国产 ROM 上不成立（阻塞级）** —— 走完「发现新版本→下载→sha256+证书校验→提交安装器」后 UI 停在「已提交安装」，但**系统确认页用户看不到**（`dumpsys activity recents` 里 `com.android.packageinstaller/.InstallStart` 的 `ActivityStack` 是 **`sz=0`**，不在最近任务卡片里）→ 根因是 V2.10 的假设「`Session.commit(statusReceiver)` 后系统自动弹确认框、不需要中转 Activity」**只在 AOSP 成立**；**修法 = `UpdateInstallReceiver` 处理 `Intent.ACTION_CONFIRM_INSTALL` → `startActivity(EXTRA_INTENT + FLAG_ACTIVITY_NEW_TASK)`**（静态 receiver 加 `NEW_TASK` 即可，不破坏 V2.10 的「必须静态注册」结论）→ **待 Zpy 拍板**。**(b)**「上次成功的源」失效时客户端会先卡在它上面 → 换地址/换网络时「检查更新」明显变慢（非 bug，已记入 HANDOFF）。**(c)** 首屏右上角 `index = "01 / 03"` 是**硬编码字面量**（`HomeScreen.kt`），紧挨「今天记了 N 条」会被读成日期（SPEC-ui §2.1 写的是「等宽编号」→ 不违反规格但有歧义）→ **待 Zpy 定**。**④ 更新通道根因 = 不是 Z-Note，是这台电脑的 Windows 防火墙**：`pktmon` 网卡层抓包证明手机的 UDP 广播与 TCP SYN **都到了电脑网卡**（`192.168.71.83:55953 > 255.255.255.255:8000, UDP, length 23` / `192.168.71.83:38320 > 192.168.71.2:8000, Flags [S]`），电脑→手机 ping 通（无 AP 隔离），**临时关闭 Public 防火墙后 445/8000/ping 立刻全通**，但**加「允许所有入站」规则后重开防火墙仍不通**（`BlockAllInbound=False`、无冲突 Block 规则、Defender 网络保护=0）→ 疑似被第三方 WFP callout 接管（系统里有 `XLWFP.sys`（迅雷）/ `nfwfp.sys` / 在跑的 **FlClash**）→ **绕开办法已验证有效**：`adb reverse tcp:8000 tcp:8000` + 客户端填 `http://127.0.0.1:8000` 走 USB 通道（该路径已把「拉清单→版本比较→发现新版本→下载→sha256+证书校验→提交安装器」整条验通，**只卡在上面的 (a)**）。**⑤ 工具改动**：`tools/measure_cold_start.py` 补 `force_utf8_output()`（打印 `✅` 时在 Windows GBK 控制台**崩在最后一行**，与 `serve_update.py` 同款）；`tools/serve_update.py` 的 UDP 发现应答**加一行日志**（原来无法区分「包没到」与「应答没回去」）；`tools/` 新增 3 个一次性排查脚本（`allow_update_port.ps1` / `diag_update_port.ps1` / `diag_fw_toggle.ps1`，**用完可删**）。**⑥ `versionCode` 7 → 8**（验证「发现新版本」分支必需；**手机上的 8 尚未装上**，因 (a) 卡住）。**⑦ 文档**：`docs/HANDOFF.md` 新增「真机实测结果」节（含完整证据链与三个新问题）。**测试**：Rust 侧未改动仍 **132 全绿**；Kotlin 侧 `assembleDebug` / `assembleRelease` ✅（`--rerun-tasks` 强制重编译）；**未做**：A1/A3 的 2 周观测（仍是零观测，最大风险）· 安装确认缺陷未修（待拍板）· `relay/` 中继部署（仍阻塞在 Zpy 的 CF 账号） |
| **V2.22** | 2026-11-11 | **更新链路修两处 + 中继落地（本次有代码改动）**。**① 修「安装确认」在国产 ROM 上不成立（V2.21 的 (a)）** —— `UpdateInstallReceiver` 在状态回执里识别 **`EXTRA_STATUS == STATUS_PENDING_USER_ACTION`（=-1；注意 `STATUS_FAILURE` 是 1，不冲突）** → 取 `Intent.EXTRA_INTENT` → `startActivity(confirm + FLAG_ACTIVITY_NEW_TASK)`；静态 receiver 需 `NEW_TASK`（否则无 task 可依附直接抛异常）。**规格先改**（`SPEC-update.md` §6 把「系统自动弹确认框」标为证伪、补上「用户确认」行 + 「别搞错触发信号」行）。⚠️ **这个 bug 修了两次才对**（2026-11-11）：**第一版**以为收到的广播 action 是 `ACTION_CONFIRM_INSTALL`（其实那是**「要启动的那个确认 Intent」的 action**，不是我们的广播的）→ 真机复验时 `InstallStart` 仍是 `sz=0`；**第二版**改对判据后广播确实带对了参数（`dumpsys activity broadcasts` 可见 `STATUS=-1` + `EXTRA_INTENT` 齐全、`Deliver` 有记录）但**确认页仍不出现** —— 而**异常被 `runCatching` 吞掉了**（**违反 §3.3「禁止吞异常」**）→ 改成 `Log.e` 留痕。**遗留疑点**：广播里带 `options={android.pendingIntent.backgroundActivityAllowed=false}`，疑似**后台启动 Activity 被拦**；而 `PendingIntent.FLAG_ALLOW_BACKGROUND_ACTIVITY` **也是 @hide**（公开 SDK 拿不到 → 编译不过）→ 若确认是它，只能走「**用户主动点按钮**再启动」（App 在前台必允许）。**教训**：**平台行为不能靠推算**，每一步都要真机 + 可观测证据；**证据源优先级**：`dumpsys activity broadcasts` > 自己的日志 > `logcat`（vivo 关掉了 PackageInstaller 的 tag）。**② 加兜底路径** —— 无论后台启动是否被拦，「**用户主动点按钮**」这条一定可行（App 在前台 → 一定允许启动 Activity，且**不引入任何安装类权限**）：receiver 把确认 Intent 记在**进程内 `StateFlow`**（不持久化 —— 短生命周期，进程死了那 session 也过期了），更新页出现「**打开系统安装确认页**」按钮。装完（成功/失败/取消）清掉。⚠️ **用 `StateFlow` 而不是普通 getter** —— 后者不触发 Compose 重组，按钮不会自己出现。**② 「检查更新」改成通用软件形态（Zpy 定）** —— **进「关于与更新」页自动检查一次**，**只有开发者真的推送了新版本才在屏幕上提示**（弹对话框）；无更新与失败**都静默**（只更新「上次检查」时间戳，失败时**不写**时间戳 → 用户能看出没连上）；**手动点按钮一律给反馈**（成功说「已是最新版本」、失败给 §9 文案）。实现：`UpdateViewModel.check(silent)` + `UpdateUiState.Notice/Failed` 加 `silent` 标记 + **静默规则抽成纯函数 `shouldNotify`（可单测）**；新增 **6 条 JVM 单测**（静默规则）→ Kotlin **63 → 69 全绿**。**不违反 §7.2「启动路径禁网」** —— 进设置页是用户主动行为，首屏/冷启动仍零联网。**③ 中继 Worker 补 APK 路径形态** —— 清单 `url` 是**相对路径**（§3.1.1）→ 客户端解析成 `<源根>/<文件名>`，而 Worker 原来只认 `/apk/<name>` → **两者对不上、中继会 404** → Worker 改支持 `/<name>.apk` 与 `/apk/<name>` 两种形态（同一份清单要能同时给局域网源和中继源用）。**④ 中继的路由逻辑单测（不依赖 CF 账号）** —— 新建 `relay/test-worker-routes.mjs`（注入假 R2 桶直调 Worker 的 `fetch`）→ 8 项断言全过（清单/两种 APK 路径/路径穿越不出命名空间/405/404）；挂成 `npm test` 门禁。**⑤ 修 `relay/package.json` 依赖冲突** —— `@cloudflare/workers-types` v4 与 wrangler 4.160 的 peer 依赖（v5）冲突 → `npm install` 直接 ERESOLVE 失败 → 升到 `^5.0.0` + 加 `esbuild`。**⑥ 新建 `tools/deploy_relay.py`** —— 一条命令走完「建桶 → 部署 → 生成清单 → 上传 → 写 `local.properties` 的 `relay.updateUrl`（**构建期注入** → 下一个 APK 自带固定地址，客户端零配置）→ 端到端自检（拉清单 → 按相对路径下载 → 校验 sha256）」；错误处理区分「桶已存在 / R2 未开通 / 桶名被占用」。**验证**：`npm test`（relay）✅ 8 项全过 · `tsc --noEmit` ✅ · Kotlin **69 全绿** · `assembleDebug`/`assembleRelease` ✅（`--rerun-tasks`）；Rust 侧未改动仍 **132 全绿**。**⚠️ 未做**：**中继尚未部署成功** —— Zpy 已 `wrangler login`✅，但账号 **R2 服务未开通**（`code: 10042 Please enable R2 through the Cloudflare Dashboard`）**且 workers.dev 子域未注册** → 需 Zpy 在 Dashboard 各点一次；**安装确认修复待真机复验**（验证时手机 USB 断开）；**A1/A3 的 2 周观测**仍是零观测 |
| **V2.25** | **2026-11-12** | **阶段 B 地基三件套**（本次有代码改动）。**背景**：Zpy 确认阶段 A 的 A1/A3 判据达标 → **阶段 B 开工**；本轮做**地基三件套**（后续所有能力都建在它上面）。**① 修掉一个与已定决策相反的地基缺陷** —— `core-model` 的 `deletion_wins` 编码的是**读法 B**（删除 vs 属性写平等仲裁）→ **一条 lamport 更大的迟到的普通编辑能让已删的块复活**（用户看到「我明明删了，它又回来了」），与 **D27 读法 A'** 直接冲突。**修法**：删掉 `deletion_wins` / `cmp_deletion_vs_prop`（**零生产调用点 + 未发布 + 旧规则已被决策否决** → 零风险），新增形状正确的 `cmp_block_deletion` / `apply_block_deletion`（**只接受块级状态写入** → 「属性写不参与块级仲裁」**结构性成立**，不靠 if 判断）+ 属性级 `cmp_property`（墓碑与写入**同层级** → LWW → **再写一次即复活**）+ `Property` 补 5 个**属性级墓碑**字段 + `to_tombstone` / `revived`；`resolve` 平手兜底**同时归一 `deleted_at`**（否则 `resolve(a,b) != resolve(b,a)` → INV-3 破）。**② `core-sync` 修掉「恢复永远失效」** —— 恢复事件的 `deleted` 是 `false`，旧实现按**布尔**分流 → 恢复 op 掉进**属性分支**（`key` 为空）→ 永远不更新块级状态表 → **块永远恢复不了**。修法：引入 `OpKind`，**判别位是 `key` 是否为空**（**绝不按 `deleted` 布尔** —— 恢复事件的布尔是 `false`），`apply_remote` 改三路路由；`compaction` 的墓碑保留判据同步改（旧的 `op.deleted` 会**漏保留恢复事件** → 恢复被折叠掉 → 再也复活不了）。**③ `core-bridge` 扩到 10 个 FFI 导出** —— `lamport_next_after` / `cmp_arbitration_meta` / `is_visible_in_trash` / `remaining_visibility_days` / `merge_property` / `merge_block_deletion` + 2 个扁平 record；**规则全在 Rust**（`CLAUDE.md` §3.2：Android 侧不得复制 core 的规则）→ 仲裁比较器走 FFI 的硬理由：Rust `str::cmp` 是 **UTF-8 字节序**，Kotlin `String.compareTo` 是 **UTF-16 码元序** → 非 ASCII 时与中继的 TS 拷贝不一致 → **收敛性被破坏**。**④ Android 数据层** —— `DB_VERSION` 1→**2**（`properties` 表补 5 个墓碑列；`onUpgrade` **只做 `ALTER TABLE ADD COLUMN` + `PRAGMA` 探测幂等**，**绝不 DROP 表** —— V2.7 踩过的「静默删库」不能重蹈）+ **lamport 从墙钟毫秒改逻辑时钟**（阶段 A 用墙钟冒充 → 同毫秒平手 / 时钟回拨 → **撤销失效**，且违反 §7.2）+ 块级/属性级删除与恢复 + 回收站查询 + **所有读取路径加 `deleted = 0`**（`propertyText` / `propertyTags` / `readTypeEntries` / `reindex` / `recentTags` / `listByStatus`）+ 属性级删除后**强制重算检索索引**。**⑤ Android 导航骨架** —— `MainActivity` 的 if-else 硬切 + 手写 `stackCodes` → **NavHost + 26 屏路由表**（本轮登记 5 条：`home` / `search?q={q}` / `block/{id}` / `trash` / `settings/about`；**未落地的屏不登记** —— 登记了但里面是空白 = 死路）。⚠️ **最大的坑**：`NavHost` 内部 `remember(route, startDestination, builder)`，而 `NavControllerImpl.setGraph` 按**对象身份**比较图 → **builder 变 = 整个返回栈被清空**（用户按返回直接退出 App）→ 本项目**必然触发**（`onResume` 的 `refreshToken++` → 重组 → builder 重建）→ 修法：`remember` 钉死 builder + 只捕获**读取器函数**。**返回键双机制**用 `enabled` **精确互斥**（栈深 1 = 「再按一次退出」/ 栈深 > 1 = 逐级回退）→ 两个 handler 的启用区间**不重叠** → **不靠注册顺序碰运气**。**错误页留在 NavHost 之外**（`store == null` 时根本没有可导航的内容；崩溃门是启动期模态）。**⑥ 用户可见闭环** —— 详情页 `⋮` 菜单（复制 / 分享 / 删除）→ 删除 → **Snackbar 撤销** → 回收站（S12，逐条显示剩余天数 / **超期淡出但仍可恢复**）→ 恢复；「截止」行的「**清除**」chip → **属性级墓碑** → 行消失 → 可撤销（E7）。`BlockDetailScreen` **ViewModel 化**（`SPEC-ui` #16：IO 移出组合期 + 活过配置变化）。**⑦ 文档先行**（改规格必须先改文档）—— `SPEC-core-model` §6 **用例 3 改写为读法 A'**（原文仍是读法 B，与 §3.3.1 **直接冲突**）+ §3.6/§3.7 标注已落地 + **§4.2.1 新增「op 的形态判别位」**（中继必须按 `key === ""` 判别，**绝不按 `deleted` 布尔**）；`SPEC-screens` §3.1（`error` 载体 / `block` 参数类型改 String）+ §3.1.1 三条实现注记 + §3.2 要求 2 的例外；`SPEC-ui` §3.2（**Material3 1.4.0 的 `MotionScheme` 是 internal** → 一律显式 `tween`）+ §6.1 本轮处理项；`SPEC-editor` §8.1（E7/E11/E12/E13 的实现落点 + S12 渲染规则）。**验证**：`cargo test` **132 → 162 全绿** + `cargo clippy --all-targets -- -D warnings` 干净 · Kotlin **69 → 87 测试全绿**（新增 12 条**真调 Rust** 的删除语义测试 + 3 条路由 + 4 条**回收站可见期 SQL↔Rust 一致性**）· `assembleDebug` / `assembleRelease` ✅（**versionCode 16 → 17** / 0.17.0）· `tools/repro_startup_sql.py` **三模式全绿**（v2 新库 / **v1→v2 迁移不丢数据** / 无 trigram）· `tools/check_dex_links.py` 无悬空引用。**⚠️ 待真机复验**（导航返回栈 / 撤销 / 回收站 —— 见 `docs/HANDOFF.md` §3）· **未做**：属性级墓碑的 **wire 形态**（需 SPEC §4.2 补充 + 中继改造 → **阶段 C**）· 其余 19 屏 · 提醒/导出/附件/SQLCipher/本地 oplog/敏感模式/唤醒层/画布 → **后续批次** · **未提交**（工作区另有 V2.9–V2.24 的 54 个文件未提交） |
| **V2.26** | **2026-11-12** | **更新链路大修（真机证伪 → 换安装路径 + 修 4 个真 bug + 界面补齐）**（本次有代码改动）。**① 安装路径换掉：`PackageInstaller.Session` → `FileProvider` + `ACTION_VIEW`** —— 2026-11-12 在 vivo V2080A / Android 11 上实测，**三条路全部证伪**（`EXTRA_INTENT` 启动 / 自建 `CONFIRM_INSTALL` 隐式 Intent / 自建显式 Intent + Activity context 启动）：**系统安装确认页在国产 ROM 上根本起不来**（`startActivity` 不抛异常，但页面不出现）；对照组用 `adb shell am start -n com.android.packageinstaller/.InstallStart`（**shell 身份**）**能起来**且点「继续安装」装得上 → **vivo 不允许「应用自己」拉起确认页**。**Zpy 拍板改走 `FileProvider` + `ACTION_VIEW`**（系统安装器的标准入口，所有 ROM 同一条路）→ **代价**：manifest 加 `REQUEST_INSTALL_PACKAGES`（安装类，需用户在系统设置里授权一次，App 用 `canRequestPackageInstalls()` 检测并引导）；**顺带**：不再创建任何 install session → 实测堆积的 **823 个 session 从源头消失**。**规格先改**（`SPEC-update.md` §6 整节重写，附三条证伪证据）。**② 修「下载后文件丢失 → `FileNotFoundException` 直接崩进程」** —— 根因：`AboutUpdateScreen` 的 `DisposableEffect.onDispose → vm.cleanup()` 删掉临时 APK，而 `ApkVerifier.verify` / `ApkInstaller.install` **不是 suspend 函数、不检查取消** → 协程在 `qg1{Cancelling}` 状态下继续跑 → 文件已不在 → 抛异常 → 进程死。**修法**：① `cleanup()` **先取消协程再删文件**；② verify/install 前显式 `coroutineContext.isActive` 检查 + 文件存在性检查；③ **任何异常都不许逃出** `download()`（兜底 `catch`）。**③ `CancellationException` 不再被当普通失败吞掉**（违反 `CLAUDE.md` §3.3）—— `ApkDownloader.download` 的 `catch (e: Exception)` 会把协程取消转成 `DownloadFailed` → 协程在「已取消」状态下继续往下走 → 改为原样抛出。**④ 失败原因必须上屏** —— vivo 的 logcat **时灵时不灵**（同一台机器，有时能抓到 App 日志，有时一条都没有）→ 只写日志等于没写 → 新增 `UpdateError.InstallerUnavailable(reason)` + 安装失败时把状态置为 `Failed`（页面上的「更新失败：…」一直留着）。**⑤ 崩溃记录不再永久挡启动** —— 错误页的「忽略并继续」按钮原本在**长堆栈最底部**，够不着 = App 永远卡在错误页 → 按钮提到标题下方。**⑥ 更新界面补三处**（Zpy 提供的外部设计稿 → **逐条对照后采纳 3 条 / 剔除 8 条**）：**下载进度条 + 百分比 + 预计剩余时间**（速率在下载回调里现算，速率未知时**不显示**剩余时间）、**「发现新版本」弹窗加版本对比（`当前 X → Y`）+ 更新日志按行拆成条目（最多 8 条）+ 按钮改「立即更新 / 稍后再说」**、**检查中显示转圈 + 具体在干什么**（按钮同时禁用防重复点击）。**配套 ①**：新逻辑抽成纯函数 `update/UpdateFormat`（`notesLines` / `remainingSeconds` / `duration` / `percent`）+ **9 条 JVM 单测**（Kotlin 87 → **96 条**）—— 用户直接看见的字符串不能算错，尤其「速率未知时**不给**剩余时间」这条（宁可不给也不给错的）。**配套 ②**：`tools/serve_update.py` 增 `--notes-file`（**更新说明支持多行** —— 弹窗按行渲染成条目，而 `--notes` 原先只能传单行 ≤200 字；命令行传多行不方便 → 推荐用文件）。**剔除的 8 条**（强制更新 / 以后不再提示此版本 / 灰度 / 埋点 / 夜间静默更新 / 移动网络流量提示 / iOS 跳 App Store / 「已是最新」用弹窗）—— **Z-Note 是个人自用、不上架、无服务端、无用户群**，这些要么不成立、要么会伤害单人用户（「不再提示此版本」= 永久卡在旧版）。**⑦ `tools/verify_update_flow.sh` 修三个脚本级 bug** —— ① `adb shell input tap` 的参数是**空格分隔**（写成 `945,234` 这种 monkeyrunner 逗号写法 → `parseInt` 失败 → 只打 usage 却**照样 exit 0** → 静默点不到东西）；② Windows 上 Python `print` 的 `
| **V2.28** | **2026-11-13** | **阶段 B 第二批：导出 + 视图/filter**（本次有代码改动）。**背景**：Zpy 拍板 **C-6 = A 档**（汇总一条 + 7 天折叠 + 循环不补做）· 导出格式 = **Markdown + JSON** · 本轮做**导出 + 视图/filter**。**① 规格先行**：C-6 定案写进 `PRODUCT-plan` §9-C6 + `SPEC-core-model` §11.3.3；**定义导出格式**（`SPEC-core-model` §11.5：JSON schema + Markdown 结构 + 6 条 JSON 决策 + 5 条 Markdown 决策）；**统一预置视图清单**（此前 `core-model` §11.2.2 与 `SPEC-screens` S04 **两套互斥**，以 core-model 为准）；修 `due` 的 `ui_hint=CHIP` 冲突（→`ROW`，并加**定点补丁**机制，不整体覆盖用户的类型定义）+ `UiHint.isSearchable` 补 doc。**② `core-model::filter`（新模块，纯函数、无 IO、可单测）**：递归下降解析器 + 求值器 + **`prop_key` 存在性校验（引用不存在的属性 → 显式报错，不静默忽略**）+ 字面量**类型不匹配在解析期报错**（不静默返回 false）+ **相对日期基准** `today` / `today+N d`（自实现公历↔儒略日换算，**不引日期库**）+ **伪属性 `type`** + 8 个预置视图。**③ `core-model::export`（新模块）**：JSON **完整镜像**（类型定义 / `Value` 的 `t`+`v` 形状 / 块级与属性级墓碑）+ Markdown（按类型分组 / 属性按 `PropDef` 声明顺序 / 标签渲染成井号 / 枚举用**中文标签** / **回收站独立成章**）。**④ `core-bridge` 扩到 17 个导出**：`parse_filter` / `eval_filter` / `preset_views` / `preset_view_expr` / `preset_view_label` / `export_json` / `export_markdown`。**⑤ Android**：`core/ExportBridge.kt`（Kotlin↔FFI 映射）+ `nav/PresetViews.kt`（**预置视图清单从 Rust 取**）+ `ui/ExportScreen.kt`（S18：格式 chips + 范围 chips + 系统分享）+ `ui/ViewScreen.kt`（S04）+ `data/ExportBlock.kt` + `NoteStore` 加视图/导出查询。**验证**：`cargo test` **162 → 210 全绿** + clippy 干净 · Kotlin **87 → 105 全绿**（新增 9 条**真调 Rust** 的导出/filter 测试，含「用 org.json 真的解析一遍导出的 JSON」）· `assembleDebug`/`assembleRelease` ✅ · `tools/check_dex_links.py` 无悬空引用。**⚠️ 过程中我自己犯的错（如实记录）**：① 重建 `core-bridge/src/lib.rs` 时漏写 `s[i:]` → **文件后半截被截断**（丢了 filter 求值/导出的 FFI 与 6 条测试）→ 已重建并补回，测试数恢复（净多 3 条预置视图测试）；② **Rust 侧的 UniFFI record 字段是 snake_case**（只有**生成的 Kotlin** 才是 camelCase）→ 测试里写 camelCase 编译不过；③ 版本号一度误用 V2.26（已被历史占用）→ 已全部订正为 **V2.28**。**⚠️ 未做**：**提醒 + 过期策略**（C-6 已定 A 档，但需 `SCHEDULE_EXACT_ALARM` + AlarmManager + `BOOT_COMPLETED` 重注册 + 时钟跳变检测 E8 + 国产 ROM 真机验证 → 单独一批）· 导出**按日期段**范围 · **用户自定义视图**编辑 UI · 其余 17 屏 · 附件/SQLCipher/本地 oplog/敏感模式/唤醒层/画布 → 后续批次 |
| **V2.27** | **2026-11-13** | **真机复验：修两个 P0/P1 阻塞 + 打通到「系统安装器」门口**（本次有代码改动）。**① P0：release 包**启动即崩**（`UnsatisfiedLinkError: Can't obtain peer field ID for class com.sun.jna.Pointer`）** —— **根因**：release 开了 R8（`isMinifyEnabled = true`），而 UniFFI 生成的绑定里有一堆 `com.sun.jna.Structure` 子类（`RustBuffer` / `ForeignBytes` / `UniffiRustCallStatus` / `UProperty` …），**JNA 靠反射按名字读它们的字段** → **R8 把字段裁剪/改名** → JNA 找不到字段 → 建库后即死。**为什么 V2.18 到 V2.25 都没炸**：那时的导出只有 String 进出，**根本没走到 Structure 那条路**；**V2.25 新增结构体/字节缓冲相关的导出才踩到**。**修法**：`android/app/proguard-rules.pro`（**此前一直是占位文件**，注释里就写着「阶段 B/C 接入 Rust core 后要在这里保留 keep 规则」）补 UniFFI 官方那几条：`-keep class uniffi.** { *; }` + `-keepclassmembers class * extends com.sun.jna.Structure { *; }` + `-keep class com.sun.jna.** { *; }`。**代价**：release APK 6.27MB → 6.66MB（+390KB）。**② P1：`FileProvider` 取 URI 失败**（`Failed to find configured root that contains /data/data/app.znote/cache/znote-update.apk`）—— **第一版修法错了**（补两个 `<root-path>` 指向**文件路径**）→ 仍失败：**`FileProvider` 的 root 必须是目录**（内部是 `file.getAbsolutePath().startsWith(rootPath + "/")`；把文件路径当 root 永远匹配不上）。Android 上 `/data/data/<pkg>` 与 `/data/user/0/<pkg>` 是**同一个目录**（符号链接），而 FileProvider 的 root 与传入 `File` 的路径**各用一种写法** → `SimplePathStrategy` 用**字符串前缀比较** → 对不上。**修法**（双保险）：`file_paths.xml` 里 `<cache-path>` 之外再显式声明两个 `<root-path>`（两种写法都覆盖）；**最终修法 = 专用子目录**：APK 放 `cache/update/znote-update.apk`，`file_paths.xml` 写 `<cache-path path="update/" />` → root 与文件的 parent 都从同一个 `getCacheDir()` 派生 → **不可能因 `/data/data` vs `/data/user/0` 对不上**；`ApkLauncher` 另走 `File(apk.canonicalPath)` 兜底；路径构造收敛到 `ApkDownloader.targetFile()` 一个来源。**④ 真机全链路终于跑通（V2.21 以来第一次）** —— `01:29:23.546 已打开系统安装器：content://app.znote.fileprovider/update_apk_dir/znote-update.apk` → 系统安装器 `com.android.packageinstaller/.NewInstallInstalling` 起来 → **装上**（`lastUpdateTime` 更新）+ **数据完整保留**（3 条记录都在）。**⑤ 顺带修**：`cleanup()` 在 `ReadyToInstall` 状态下**不再删文件**（安装包已校验通过、等用户点安装时删掉 = 白下载）。**③ 真机验证（vivo V2080A / Android 11）全部走通到「系统安装器」门口** —— 「自动检查 → 弹「发现新版本」（**新排版生效**：版本对比 + 更新日志分条）→ 下载 6 MB → sha256+证书双校验 → 提交安装 → 点「立即更新」→ **失败原因直接上屏**（V2.26 加的诊断）→ 定位到 FileProvider 路径问题」。**教训**：**外部设计稿的每一条都要落到能验证的地方** —— V2.26 补的「失败原因上屏」正是这一轮能一次定位到 FileProvider 的原因（vivo 的 logcat 时灵时不灵）。**验证**：Kotlin **105 测试全绿** · `assembleRelease` ✅。**⚠️ 未完**：**中继部署**仍阻塞在 Zpy 的 CF 账号（R2 未开通 + workers.dev 子域未注册）。
` 污染坐标（bash 的 `$( )` 只剥 `
`）；③ `serve_update.py` 要调 aapt2/apksigner（起 JVM）→ 只 `sleep 6` 会拿到空清单。**验证**：Kotlin **87 测试全绿** · `assembleRelease` ✅ · 真机（vivo / Android 11）走完「自动检查 → 弹对话框 → 下载 5.65MB → sha256+证书双校验 → 提交安装 → 兜底按钮」全链路。 **⚠️ 未完**：系统安装器那一跳在 vivo 上仍未验证通过（失败原因已能上屏，待复验）；**中继部署**仍阻塞在 Zpy 的 CF 账号（R2 未开通 + workers.dev 子域未注册）。
| **V2.24** | **2026-11-11** | **语音转写路线定案 = 乙（端侧转写 + 文本上云整理）**（本次只有文档改动，代码零改动）。**来源**：外部 PRD 要求 OCR / 转写 / 摘要全部上云 → **联网调研**（`PRODUCT-plan.md` §9-C10，含来源链接）后由 Zpy 拍板。**三个决定性事实**：① **Android `SpeechRecognizer` 官方自述「likely to stream audio to remote servers」**（`EXTRA_PREFER_OFFLINE` 只是请求，厂商可忽略）→ **T3 下不可用**；② **ML Kit `text recognition` 是纯 OCR、没有语音**；新出的 GenAI Speech Recognition **需 API 31+ 且 alpha** → 本项目 minSdk **30** → **不能作主路径**；③ **端侧中文最准的不是 whisper**，是 **sherpa-onnx + SenseVoice / FireRedASR 系**（FireRedASR-AED **CER 0.57%** vs whisper.cpp large-v3 **6.7%**，且 whisper.cpp 在手机 CPU 上流式 **5× 慢于实时**）。**成本不是约束**（8 条×30 秒/天 → OpenAI $0.36–0.72/月、阿里云 ≈5 元/月）；**约束是隐私**：出设备体积「1 分钟音频 ≈1MB → 文字 ≈1KB」**小 1000–2000 倍**。**定案**：**主线 = 乙**（端侧转写 → 文本进 **A 档** → 云端整理）· **丙（音频直上云）v1 不做**（要给 D32 的 B 档为音频扩窗 = 在 T3 承重墙上开新口子）· **甲不需要单独实现**（是乙的降级形态：A 档关闭 / 离线时自动退化为全端侧）。**会议记录场景降级**（走乙 → 无说话人分离、无长音频结构化，不承诺逐字标注）。**三条硬约束**：模型按需下载不打包进 APK · **降级链不许偷偷走云端** · **不承诺「边说边出」**（CPU 约 0.3–1× 实时）。**落地形态零新数据结构**：S07 捕获页麦克风按钮 → 录音 → 端侧转写 → 文本填入**同一个输入框** → 与文本捕获同一条落盘路径（语音只是另一种输入方式）。决策留痕见 [`DESIGN-decisions.md`](DESIGN-decisions.md) **D37**。**未改动任何已定架构决策（D1–D36 全部有效）；代码零改动** |
| **V2.23** | **2026-11-11** | **吸收一份外部 PRD 的可取部分（D36 · 本次只有文档与原型改动，代码零改动）**。**来源**：Zpy 提供的一份外部 PRD（产品需求文档 v1.0，个人开发者初代版）。**逐条对照 D1–D35 与 §7.2 后**：**采纳 7 项** —— ① **异常场景与处理方案表（E1–E14）** → 新增 `PRODUCT-plan.md` §10（此前异常路径散落各 SPEC、无集中清单；**E8「用户手动改系统时间」此前零覆盖**，是本地闹钟的真实缺口）；② **笔记 ↔ 任务双向绑定规则** → 新增 `SPEC-editor.md` §3.6（去「标题快照」改实时解析 · 删除**不隐式级联** · 两端用同一个 `Ref`）；③ **每日计划看板 + 任务复盘** → **不新增屏**，并进 `SPEC-screens.md` **S03 今日**（改为「**计划 / 队列**」双页签 + 底部复盘卡）；④ **存储管理页** → **S26**（唯一新增屏，25 → **26 屏**）；⑤ **起步模板集**（灵感草稿 / 会议记录 / 读书笔记 / 每日计划 = 四组 `type_def`）→ `PRODUCT-plan.md` §5.7.3.1（D31 的第一个落地实例）；⑥ **任务类竞品对比 + 三个可攻击的短板** → `RESEARCH-competitors.md` §9（**标注为二手来源**，未经一手核验）；⑦ **厂商 ROM 适配清单** → `PRODUCT-plan.md` §10.3。**剔除 6 项**（冲突弹窗裁决 / iOS 视觉基线 / 准时性承诺 / 逐条加密 + 生物识别 / Flutter-RN / 悬浮球进 v1）；**改写 3 项**（去标题快照 · 默认不级联删除 · **5 个任务页 → 0 个独立屏**，全部用「类型即数据 + 视图 + S03 双页签」承载）。**同日二次修正**（Zpy：「加的东西适配进现有功能布局区，也可以改动原有布局」）—— 撤回原打算新增的 **S27 / S28 两屏**：它们与 S03 今日**共用同一个数据源**（条目上的 `plan/date`）→ 拆屏 = 同一内容两个入口；且**延期清单在 S04「已逾期」视图里已经有了** → 复盘屏属重复建设。**C-9 定案 = 方案 A**（痛点清单不动，只改写 §1.1 痛点 #3 的判定 + §1.4 竞争位置点名「笔记↔任务双向打通」）—— 理由：这条痛点**数据层早已覆盖**，缺的只是「让用户看见」；§1.1 的痛点结构牵动 §3 全部判据（A1/A3/放弃条件），**在阶段 A 零观测时改判据 = 没有基线就改尺子**。**关键裁决**：**外部文档是素材，不是规格** —— 冲突弹窗会让用户裁决本该机器判定的冲突（D23），且 **T3 下弹窗内容本身可被中继伪造**；**D35 视觉体系一行未动**（只借布局不借配色）。**验证**：原型 **26 路由逐屏巡检** —— 无 JS 错误、无空屏、无 `undefined`/`NaN`/`[object Object]` 泄漏；新增交互实测（S03 页签切换 / 拖拽排序 / 标记完成 / 生成复盘笔记 / 存储清理）全部可用；`cargo test` **132 全绿** + clippy 干净（Rust 侧未改动）。**⚠️ 未做**：阶段 B 交付物 ⑱⑲⑳（存储管理 / S03 双页签与复盘卡 / 异常场景落地）**尚未进入代码** · **语音转写路线仍未定**（端侧 vs 云端，见 §10 E9/E10）· **A1/A3 的 2 周观测**仍是零观测（最大风险） |
