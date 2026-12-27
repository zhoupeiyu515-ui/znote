# Z-Note · 项目级规范

> **优先级声明**：本文件所有规则优先级高于 AI 默认行为。与全局 `C:\Users\wind\.claude\CLAUDE.md` 叠加生效，全局规则同样必须遵守。
> **框架来源**：`项目级_CLAUDE.md_标准完整框架.docx`（已按本项目裁剪重写）。第 2.2 / 2.3 / 3.4 / 5.3 / 6 / 7 / 8 节为本项目专用，与原框架的通用脚本项目内容不同。

---

## 一、项目总览（Project Overview）

### 1.1 项目简介

| 项 | 内容 |
|---|---|
| 项目名称 | Z-Note |
| 定位 | **你一个人的私人信息管家**（定位 v2 · D79，2026-12-27；`docs/DIRECTION-v2.md`）· **开源 · GitHub 公开发布**（D64，2026-12-20；非团队、非交付型项目） |
| 核心目标 | 让「随手记一件事」的成本低到接近零，并且自动变成结构化的待办与笔记，电脑↔手机无缝 |
| 产出物 | ① Android App（Kotlin + Compose）② Rust 核心库（core-model / core-crypto / core-sync / core-cli）③ Cloudflare 中继（Worker + Durable Object + R2） |
| 一句话 | **你一个人的私人信息管家**：随手丢进来的零碎，它替你收拾好。本地优先、端到端加密（`docs/DIRECTION-v2.md`） |

### 1.2 使用场景与约束

- **手机是唯一主端**，Android 优先；桌面端**后置**（`core-cli` 是唯一现成的桌面入口）。
- **离线优先**：断网时捕获、整理、查看必须完整可用；中继只是同步通道，不是真相来源。
- **单用户**：无多租户、无组织、无分享、无账号体系（见 1.3 硬性约束）。
- **数据规模**：个人量级（预计 1 万条块 / 10 万条属性以内）。所有设计以「单用户」为前提，**不做企业级扩展性投入**（D64：公开发布不改变此约束）。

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
18. **全部颜色都是固定值**（D35 起不再有任何"随壁纸变"的颜色），**状态色尤其必须固定**（"完成"不能变红）。跨端 token 唯一数据源 = `docs/design-tokens.json`（**85 个色 token × 深浅 2 套 + 8 级字阶 + 27 个尺寸 + 交互状态 + 响应式**），动效另立 `docs/design-motion.json`（**与 token 并列但独立** —— SPEC-ui §5 明文决策，时长跨端不共享）。Android 侧 Kotlin token 与之同值、HTML 设计稿与 legacy 原型与之同源（均由 `core-cli/tests/tokens.rs` **双向全集断言**，共 13 项）。**改 token 的顺序固定**：改 JSON → 跑 `python tools/gen_color_kt.py` → 跑 `python tools/gen_html_css.py` → 跑 `cargo test` —— **禁止手改 Kotlin 常量、禁止手改 HTML 的 `@generated` 区块**。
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
├── core-bridge/               # Rust NDK 绑定层（UniFFI / JNI）—— **在仓库根，不在 android/ 下**；Gradle 交叉编译产物 .so 进 APK
├── android/                   # Android App（Kotlin + Compose）
│   ├── app/                   # 主模块：UI + 系统集成
│   │   └── src/main/java/app/znote/theme/  # D35 视觉层：固定色板（Color.kt，**由生成器产出**）+ 自建字阶（Type.kt）+ 间距/圆角/底栏几何（Spacing.kt）+ 主题（Theme.kt）+ 玻璃材质与基础组件（Material.kt）+ 底栏与自绘图标（Dock.kt）+ 状态标记（Components.kt）
│   └── (无 core-bridge 子目录)  # ⚠️ core-bridge/ 是**仓库根的 Rust crate**（V2.18 已通），不是 android/ 的子目录
├── relay/                     # Cloudflare Worker（**更新分发**）+ wrangler 配置
│   ├── src/index.ts           # Worker：GET /latest.json + /apk/*（R2）+ /v1/health
│   └── wrangler.toml          # R2 桶绑定（⚠️ 部署需 Zpy 的 CF 账号 —— 当前唯一外部阻塞项）
├── docs/
    ├── SPEC-core-model.md     # core-model 权威规格（实现依据）
    ├── SPEC-core-crypto.md    # core-crypto 权威规格（密钥派生 / AEAD / 签名 / 换机 / 威胁模型）
    ├── SPEC-core-sync.md      # core-sync 权威规格（同步状态机 / 传输层 / 重试退避 / 附件通道 / 失败可见性）
    ├── SPEC-editor.md         # 编辑器交互规格（属性行渲染 / 类型化输入器 / AI 属性 / v1 边界裁决）
    ├── SPEC-screens.md        # 屏幕清单与导航拓扑（27 屏 / 路由表 / 状态覆盖矩阵）—— **页面清单唯一权威源**
    ├── SPEC-ui.md             # UI 布局与动效规格（屏幕结构 / 转场 / 动效 token / 手势 / 无障碍）
    ├── SPEC-update.md         # 应用内更新规格（版本清单 / 信任根 / 安装路径 / 失败文案）
    ├── AUDIT-stageA.md        # 阶段 A 审查报告（逐条对照规格 → 21 项发现 → 处置）
    ├── DESIGN-decisions.md    # 决策史：定了什么、为什么、否决了什么
    ├── RESEARCH-competitors.md # 竞品调研与借鉴清单
    ├── PRODUCT-plan.md        # 产品层规划（定位 / 原则 / 成功标准 / MVP / 路线图）
    ├── DESIGN-ui.md           # 设计系统（色彩 / 排版 / 间距 token / 组件 / 图标）
    ├── design-tokens.json     # 跨端设计 token 唯一数据源（颜色 / 尺寸）
    └── HANDOFF.md             # 交接说明（新会话入口）
├── prototype/                # 可交互 UI 原型（HTML 单文件，零依赖）
│   ├── legacy/index.html     # **UI 形态的唯一权威源**（D61）· 27 屏 · 对应 docs/SPEC-screens.md
│   ├── architecture.html     # 导航四层与形态规则的设计依据（已画 6 台设备，覆盖 22%）
│   ├── shots/                # 评审截图证据
│   └── face-preview.html     # D55 卡片背景三版对比页
├── archive/                  # 归档：design-2026-11（D35 定案前的 17 个方向稿）
├── tools/                    # 离线验证工具（Python，无第三方依赖）
│   ├── repro_startup_sql.py  # 复刻 Android 启动路径全部 SQL（--no-trigram 模拟 Android 12/13）
│   ├── check_dex_links.py    # dex 链接检查器：扫「调用了 APK 内不存在的方法」
│   ├── gen_color_kt.py      # **由 design-tokens.json 生成 theme/Color.kt**（改 token 后必跑，见 §1.3 约束 18）
│   ├── gen_launcher_icons.py # **生成 launcher 图标的位图回退**（各密度 + 圆形；adaptive icon 不覆盖所有 launcher）
│   ├── serve_update.py       # 应用内更新：算 APK sha256 + 签名证书指纹 → 生成 latest.json → 起局域网服务（**同端口 UDP 广播应答** → 手机自动发现）
│   ├── check_docs_consistency.py # **文档一致性门禁**（屏数/路由数/测试数/FFI 数/决策编号/失效路径/断链）→ 提交前必跑
│   ├── check_contrast.py        # **对比度审计门禁**（WCAG 文字色×背景色，alpha 先合成）→ 接进 `cargo test`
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
| `docs/SPEC-screens.md` | 屏幕清单与导航拓扑（27 屏 / 路由表 / 状态覆盖矩阵 / 功能→页面映射）—— **页面清单与路由表的唯一权威源** | **改规格先改文档** |
| `docs/SPEC-ui.md` | UI 布局与动效规格（屏幕结构 / 导航 / 转场 / 动效 token / 手势 / 无障碍基线） | **改规格先改文档** |
| `docs/SPEC-update.md` | 应用内更新规格（版本清单协议 / 信任根 / 安装路径 / 失败文案 / 发版流程） | **改规格先改文档** |
| `docs/TASKS.md` | **任务清单的唯一落点**（P0/P1/P2 排序 · 已定不做 · 待 Zpy 拍板） | 每轮迭代后重排优先级 |
| `docs/archive/AUDIT-stageA.md` | 阶段 A 审查报告（规格逐条对照 / 21 项发现 / 本次改动 / 剩余待办） | 阶段变更时更新 |
| `docs/DESIGN-ui.md` | 设计系统（**D35：固定品牌色板 + 全自建组件 + 自建字阶 + 玻璃材质，深浅两套**） | 追加不删改 |
| `docs/design-tokens.json` | 跨端 token 唯一数据源（**85 色 token × 深浅 2 套 + 8 级字阶 + 27 尺寸 + 交互状态 + 响应式**） | 与 `DESIGN-ui.md` 同步 |
| `docs/design-motion.json` | 动效 token（**与 token 并列但独立** —— 时长跨端不共享，SPEC-ui §5 决策） | 与 `SPEC-ui.md` §3.2 同步 |
| `docs/SCREEN-MAP.md` | **27 屏对照表**（**原型现状** / 定案 / SPEC 条目 / 状态）—— 改原型前必查 | 逐屏核对时更新 |
| `prototype/legacy/index.html` | **UI 形态的唯一权威源**（D61）—— 屏内容 / 交互动作 / 组件形态 / 视觉 | 改形态先改原型，再回写 `SPEC-screens.md` |
| `docs/REQUIREMENTS-round3.md` | 本轮需求清单（原型为权威后的待办总表 + 逐条证据 + App 侧待办） | 每轮需求讨论后更新 |
| `docs/AUDIT-docs-2026-11-21.md` | 文档一致性核查报告（14 项发现的逐条核实 + 判定反转 + 防复发机制） | 追加不删改 |
| `docs/DESIGN-decisions.md` | 决策史（定了什么 / 为什么 / 否决了什么） | 追加不删改 |
| `docs/RESEARCH-competitors.md` | 竞品借鉴清单 | 追加不删改 |
| `docs/HANDOFF.md` | 交接说明（主入口） | 每次阶段变更更新 |
| `docs/HANDOFF-design-spec.md` | **设计规范线交接**（角色分工 / 13 项门禁 / 关键决策 / 环境坑） | 该线变更时更新 |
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
| core-model 实现 | 🟡 进行中 | 类型 + 合并算法 + 类型定义扁平编解码（D22）+ 仲裁比较器去墙钟（D23）+ `Value::Num` 有限值校验（用例 20 / INV-11）+ **V2.25 删除语义按 D27 读法 A' 重写**（`cmp_block_deletion` / `apply_block_deletion` / `cmp_property` + `Property` 5 个属性级墓碑字段 + `trash` 可见期模块；**旧的 `deletion_wins` / `cmp_deletion_vs_prop` 已删除**）+ **V2.28 视图 filter 引擎**（`core-model/src/filter.rs`：递归下降解析 + 求值 + `prop_key` 存在性校验 + 相对日期基准 `today`/`today+N d` + 8 个预置视图）+ **V2.28 导出格式**（`core-model/src/export.rs`：JSON 完整镜像 + Markdown 按类型分组，**纯函数无 IO**）；`cargo clippy -D warnings` 干净；测试数见 `docs/CHANGELOG.md` 最新条目 |
| core-crypto | 🟡 进行中 | 密钥派生 / AEAD / Ed25519 签名 / 12 词恢复码已实现，21 条黄金向量测试；**签名链已实装**（`canonical.rs::build_sign_msg_v2` 把 32 字节 `prev_hash` 纳入签名消息 + `verify.rs::verify_device_chain` 逐条验链）；**换机密钥传递（X25519）、设备担保注册待做** |
| core-sync | 🟡 进行中 | 9 步同步状态机 + **两个链头锚点**（`chain_head` / `verified_head`）+ **客户端侧验签验链**（T3 下中继的校验不可信）+ 退避重试（§4.1）+ **oplog 折叠与磁盘背压（§4.4，V2.17）**+ **V2.25 恢复 op + `apply_remote` 三路路由**（按**形态**判别 —— `key` 是否为空，**绝不按 `deleted` 布尔**；修掉了「恢复 op 掉进属性分支 → 块永远恢复不了」）；`cargo clippy -D warnings` 干净。**未做**：附件通道（R2）· 换机 join（X25519）· 同步触发时机表（§4.2）· 网络切换自适应（§4.3）· **属性级墓碑的 wire 形态（阶段 C）** |
| core-bridge | ✅ **V2.18 已通 · V2.25/28 扩展** | UniFFI 绑定层（Rust → .so → JNA → Kotlin）；typedef 编解码 4 个 + **V2.25 新增 6 个**（`lamport_next_after` / `cmp_arbitration_meta` / `is_visible_in_trash` / `remaining_visibility_days` / `merge_property` / `merge_block_deletion`）+ **V2.28 新增 7 个**（`parse_filter` / `eval_filter` / `preset_views` / `preset_view_expr` / `preset_view_label` / `export_json` / `export_markdown`）+ **D65 新增 1 个**（`import_json` —— 导入回填，FFI 共 20 个）+ 4 个扁平 record（`UProperty` / `UBlockDeletion` / `UExportBlock` / `UFilterContext`）+ `UImportArchive`；Gradle 自动交叉编译 + 自动生成 Kotlin 绑定（**每次构建重新生成 → 不可能漂移**）；**30 条 JVM 单测真调 Rust**（加载宿主 `.dll`，**不需要真机**）。**未接**：core-crypto（B-2 —— V2.68 起已接 `RootSeed` 的恢复码生成/校验）· core-sync（B-3）· Android 侧改用 Rust 实现（当前手写实现仍在用） |
| core-cli | 🟡 进行中 | **HTTP 传输**（reqwest+rustls）+ **真 HTTP 双设备验证器**（`core-cli relay` / `core-cli sync-demo`）+ 退避重试端到端 + token 门禁；**未做**：中继 R2 源 |
| 中继（`relay/`） | 🟡 **更新分发已写**（V2.20） | **更新分发 Worker + R2 已写完**（`/latest.json` + `/apk/*` + `/v1/health`；零密钥零鉴权 —— 信任根是 Android 签名验证）。**⚠️ 同步中继（DO + oplog + 仲裁）仍未写**（阶段 C）；**部署验证阻塞在 Zpy 的 CF 账号 + `wrangler` 登录** |
| Android App | 🟡 **阶段 B 进行中（V2.25 地基三件套已落地）** | 工程骨架 + 数据层（手写 SQLite + **FTS5 trigram，带运行期探测与 LIKE 降级**）+ Share target / QS 磁贴 + 三视图 + 标签/截止编辑；**V2.25 阶段 B 地基三件套**：① **core-model/core-sync 删除语义按 D27 读法 A' 重写**（旧的 `deletion_wins` 已删）；② **Android 数据层**：`DB_VERSION` 1→2（`properties` 表补 5 个**属性级墓碑**列，`onUpgrade` 只做 `ALTER TABLE ADD COLUMN`，**绝不 DROP 表**）+ **lamport 改逻辑时钟**（墙钟做不到「恢复严格大于删除」→ 撤销会失效）+ 块级/属性级删除与恢复 + 回收站查询 + **所有读取路径加 `deleted = 0`**；③ **导航骨架**：`MainActivity` 的 if-else 硬切 → **NavHost + 27 屏路由表**（**已落地 15 条** + 2 个迁移期别名 `timeline` / `view/{viewId}`；逐条见 `docs/SPEC-screens.md` §3.1）+ **返回键双机制互斥**（栈深 1 = 再按一次退出 / 栈深 > 1 = 逐级回退）+ **详情页 ⋮ 菜单 → 删除 → Snackbar 撤销 → 回收站 → 恢复**的完整闭环 + `BlockDetailScreen` ViewModel 化（`SPEC-ui` #16）；验证：测试数见 `docs/CHANGELOG.md` 最新条目 · `assembleDebug`/`assembleRelease` ✅（versionCode **17** / 0.17.0）· `tools/repro_startup_sql.py` 三模式全绿（v2 新库 / **v1→v2 迁移不丢数据** / 无 trigram）；**⚠️ 待真机复验**（**返回栈三项** —— 返回键矩阵 / 根界面二次退出 / 返回栈不被清空；**删除与回收站已于 2026-11-15 验过**，见 `docs/HANDOFF.md` §3） |
| **阶段 A 审查** | ✅ **已完成（V2.7）** | 见 [`docs/archive/AUDIT-stageA.md`](docs/archive/AUDIT-stageA.md) —— 对照 §7.1（7 项）· §6.2（9 项）· E1–E15 · `SPEC-core-model` §11.1.2 · `CLAUDE.md` §1.3/§3.4/§7.2。**21 项发现**：🔴 5（全部已修）· 🟡 11（4 已修 / 7 归阶段 B）· 🟢 5 |
| **用户行为验证** | 🟢 **阶段 A 已达标** | Zpy 确认 A1 / A3 通过 → **阶段 B 开工**（V2.25）。⚠️ 阶段 B 的新功能**仍需真机验证**（导航返回栈 / 撤销 / 回收站） |

### 8.2 下一阶段目标

> **阶段 A 已达标**（2026-11-11 真机实测：冷启动 p95 = 334ms、A2 = 2 次交互；A1/A3 由 Zpy 确认）。当前在**阶段 B**。
> 阶段 B 的核心不是继续铺屏，是**先把导航定案写进规格**。

1. ~~导航定案并回写规格~~ ✅ **已完成（V2.29 · D38）** —— 方案 A：**今日 / 待整理 / 全部 / 我的 + 中央记录**，已写入 `docs/SPEC-screens.md` v1.3（新增 S29、S01 收窄、S03 并入、§3 拓扑重画为四层）。**代码落地进度**：① S29 待整理屏 ✅ 已建（`fa69e44`）；② 底栏四格 + 中央记录键 ✅ 已渲染（真机确认）；③ **导航收尾 ✅ 已完成（V2.33）**：`all?view=` 路由 + 底栏第 3 格「全部」+ 时间线降为视图（旧 `timeline` / `view/{viewId}` 保留别名一个版本）；④ **仍待做**：S01 收窄为执行队列（搜索框与视图切换要移入 S04）· `types` 降为设置子页。
2. **阶段 B 剩余屏幕** —— 27 屏规格已落地 **15 条路由**（home / inbox / all?view= / types / me / search?q= / block / trash / settings-capture / settings-export / settings/about / **settings-privacy** / **onboarding** + `CaptureActivity` + 错误页；另有 `timeline` / `view/{viewId}` 两个迁移期别名）；其余按批次补，**逐屏清单见 `docs/SPEC-screens.md` §3.1.2**。
3. **阶段 B 剩余能力** —— 提醒与过期策略（C-6 已定 A 档）/ 附件 / 属性级墓碑的 wire 形态（阶段 C）。
4. **阶段 C · 同步与加密收敛** —— `relay/` 目前只有更新分发（`/latest.json` + APK + health），**DO + oplog + per-field LWW 仲裁仍是 0 行**；`core-sync` 客户端已写但**无真实对端** → 验证级别只能记为「集成(mock)」，**不得在任何交付里写「同步已就绪」**。
5. **阶段 E · 桌面端与多端** —— 桌面捕获入口（浏览器扩展 / 全局快捷键）优先于灵动岛；README 承诺的「电脑↔手机两个端」目前只有 CLI 驱动器。

### 8.3 交接须知（新会话必读）

接手本项目的新会话，**按此顺序读**：

1. `CLAUDE.md`（本文件，自动加载）—— 硬性约束在这里
2. `docs/PRODUCT-plan.md` —— **产品是什么、为谁做、做成什么样算成功、按什么顺序做**（含成功标准与放弃条件）
3. `docs/DESIGN-decisions.md` —— 为什么是这样，不要重复讨论已定的事
   （**当前到 D63**；D39–D61 是视觉 / 导航 / 权威源那一批，本文件只引用到 D38 —— **不要漏读**）
4. `docs/SPEC-core-model.md` —— 当前实现依据
5. `prototype/legacy/index.html` —— **UI 形态的唯一权威源**（D61）：改界面先看它，别照着过期截图改

**改文档的纪律（防止同一事实被两处各自维护）**：
- **屏数 / 路由数 / 测试数 / FFI 数 / 决策编号范围** 这些**会变的数**只在唯一落点写
  （`SPEC-screens.md` §1+§3.1 · `CHANGELOG.md` 最新条目 · `DESIGN-decisions.md` · `core-bridge/src/lib.rs`），
  其余文档**只引用**，不重复写数字。
- 提交前必须跑 **`python tools/check_docs_consistency.py`**（门禁：屏数 / 路由数 / 测试数 / FFI 数 /
  决策编号 / 失效路径 / 断链 —— 全绿才算过）。
- **改色必须自己核**这条已**由机器门禁守住**：`cargo test` 会跑 `tools/check_contrast.py`
  （WCAG 2.1 · alpha 先合成到不透明底 · 正文级 ≥ 4.5:1 / 弱化大字级 ≥ 3:1）→
  改出色觉问题 = 门禁变红。**改 token 的顺序固定**：改 `docs/design-tokens.json` →
  `python tools/gen_color_kt.py` → `python tools/gen_html_css.py` → `cargo test`。
  ⚠️ **禁止为了让门禁过而放宽阈值或删断言**（阈值分档是本项目的显式取舍，见脚本头部文档）。
- 详见 `docs/AUDIT-docs-2026-11-21.md`（一次完整核查 + 判定反转 + 防复发机制）。

**已定不要再问的事**（会浪费 Zpy 时间）：同步走自建中继、中继用 CF Workers + DO + R2、Android 优先手机为主、AI 混合分层、自动整理放在「打开 App 时」、端到端加密不可降级、写入者分区、schema 准入、墓碑不清理。

---


## 九、版本更新记录（Update Log）

> **已迁移** → [`docs/CHANGELOG.md`](docs/CHANGELOG.md)（**V1.0** 起全部条目；**当前最新条目 = 版本 / 测试数 / 计数快照的唯一落点**）。
> 版本日志曾占本文件约 76% 的字节，把规范淹没在历史里。
> **新条目一律写进 `docs/CHANGELOG.md`，不再写入本文件。**

