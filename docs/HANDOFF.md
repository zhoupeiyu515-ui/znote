# 交接说明（HANDOFF）

> **给接手本项目的新会话。** 目标：5 分钟内恢复完整上下文，不重复讨论已定的事。

---

## 0. 30 秒速览

**Z-Note** = 个人自用的笔记 / 捕获工作台。手机（Android）为主端，Rust 核心库做跨端逻辑，Cloudflare 中继做同步。

架构决策**已全部完成**（D1–D30），**产品层规划与编辑器规格已补齐**（V1.6 / V2.0），`core-model` / `core-crypto` 实现进行中。
当前阶段：**阶段 A 验证原型（2 周，工程已落地，待真机验证 + 连用 2 周）→ 阶段 B v1 → 阶段 C 同步与加密 → 阶段 D 组织自动化 → 阶段 E 桌面端**。

> ⚠️ **执行顺序在 V1.6 被重排**：**不要直接写 `core-sync`**。
> 项目此前把 ~100% 精力放在"数据不会错"，却**从未验证过"用户会不会用"**。
> 阶段 A（2 周验证原型）不通过，后面所有阶段都不该开工 —— 见 §3 步骤 3 与 [`PRODUCT-plan.md`](PRODUCT-plan.md) §6/§7。

> ✅ **步骤 0 的四个实现级决策已全部定完**（D-1 / D-2 / D-3 / D-4）——见 §3 步骤 0 的速查表，**不要再讨论**。
> ✅ **三条待决策已全部定案（V1.7）** → **D26 / D27 / D28**，见 §3 步骤 2。
> ⚠️ **T3 定档的连带影响**：D25 **保留且加码**（签名链升为必做）、D24 **不降级**、信任点从「中继」移到「客户端」。
> ⚠️ **一个无法用软件解决的缺口已如实记录**：设备物理失窃后**无法远程擦除**（`SPEC-core-crypto.md` §0.2）。**不要在 UI 或文档里承诺"可彻底删除"。**

---

## 1. 必读顺序（4 份，不要跳）

| 顺序 | 文件 | 你会得到什么 |
|---|---|---|
| 1 | [`../CLAUDE.md`](../CLAUDE.md) | **硬性约束**（加密边界、写入者分区、schema 准入、禁止清单、性能指标、测试要求）。这份会被自动加载 |
| 2 | [`PRODUCT-plan.md`](PRODUCT-plan.md) | **产品层**（目标用户、10 条原则、成功标准与放弃条件、功能地图、MVP、路线图、7 条待决策）。**先读这份，才知道该做什么** |
| 3 | [`DESIGN-decisions.md`](DESIGN-decisions.md) | **28 条决策 + 理由 + 被否决的方案 + 未决项**。已定的别再问 |
| 4 | [`SPEC-core-model.md`](SPEC-core-model.md) | **core-model 权威规格**（类型、合并算法、SQL、API、17 个边界用例、10 条不变量 + §11 产品层规格扩展） |
| 5 | [`SPEC-core-crypto.md`](SPEC-core-crypto.md) | **core-crypto 权威规格**（密钥派生、AEAD、签名、换机、**§0.1 威胁模型**、黄金向量清单） |
| 6 | [`SPEC-editor.md`](SPEC-editor.md) | **编辑器交互规格**（术语澄清：结构化条目编辑器而非文档编辑器 / 属性行渲染 / 7 种类型化输入器 / AI 属性转正 / v1 边界裁决）。**做 UI 前必读** |
| 7 | [`SPEC-core-sync.md`](SPEC-core-sync.md) | **同步与传输层规格**（9 步同步状态机 / 两个链头锚点 / 重试退避 / 网络切换 / oplog 背压 / 附件通道 / 失败可见性）。**写 `core-sync` 前必读** |
| 8 | [`DESIGN-ui.md`](DESIGN-ui.md) | **设计系统**（D30：Material You 动态取色 + M3 组件映射 + 保留的三样自定义）。**改 UI 前必读** |
| 9 | [`design-tokens.json`](design-tokens.json) | **跨端 token 唯一数据源**（状态色 + 尺寸）。新增 token **先改这里**，Kotlin 侧由测试守护一致性 |
| 10 | 本文 §3 步骤 0–3 | **已定决策速查 + 3 条待决策 + 当前的下一步** |

想了解外部参考 → [`RESEARCH-competitors.md`](RESEARCH-competitors.md)

---

## 2. 项目状态

```
需求与架构决策   ✅ 完成（D1 ~ D30）
竞品调研         ✅ 完成
产品层规划       ✅ 完成（V1.6 新增 · PRODUCT-plan.md）
编辑器规格       ✅ 完成（V2.0 新增 · SPEC-editor.md · **全部未实现**）
同步传输层规格   ✅ 完成（V2.2 新增 · SPEC-core-sync.md · **全部未实现**）
core-model 规格  ✅ 完成 (v1.7 · §3.6 属性级删除 + §3.7 回收站 + §11 产品层扩展 + 用例 20 / INV-11，**均未实现**)
core-model 实现  🟡 类型 + 合并算法 + 类型定义扁平编解码（D22）+ 仲裁比较器去墙钟（D23）
                  + `Value::Num` 有限值校验（用例 20 / INV-11）
                  + 15/20 边界用例 + 9/11 不变量已落地并通过
                  （剩余 5 边界用例 + 2 不变量属新规格与传输层）
core-crypto      🟡 派生 / AEAD / 签名 / 助记词 / 设备 ID 已实现（21 条黄金向量）；
                  换机密钥传递（X25519）与设备担保注册待做
core-sync/relay  ⬜ 未开始（仅骨架）
core-cli         ⬜ 未开始（仅骨架）
android/         🟡 **阶段 A 进行中**（工程骨架 + 手写 SQLite + FTS5 trigram（带降级）+ Share target / QS 磁贴 + 三视图已落地；**V2.3 修掉了此前「编译不过但被缓存掩盖」的 7 处错误**，`--rerun-tasks` 强制重编译 ✅；**V2.4 修掉了真机「点图标闪退」（trigram 平台门槛，见下）**；**待真机验证**）
用户行为验证     ⬜ **零** ← **当前最大风险**（PRODUCT-plan.md §7.1 阶段 A）
实现前待决策     ✅ **C-1 / C-2 / C-7 已定案（V1.7）** → D26 / D27 / D28（见 §3 步骤 2）
                  剩余待决：C-4 块级元数据仲裁　C-6 过期提醒策略　C-8 第二份副本形态
```

**当前验证状态**（2026-11-05 实测）：

```bash
cargo clippy --all-targets -- -D warnings   # ✅ 无告警
cargo test                                  # ✅ 99 passed / 0 failed
                                             #   core-model 75（17 merge + 24 typedef + 20 definition + 14 arbitration）
                                             #   core-crypto 21（黄金向量）
                                             #   core-cli 3
cargo run -p core-cli                       # ✅ 可运行
```

> ✅ **V2.0 为纯文档改动，代码零改动**；**V2.1 修复了 `Value::Num` 非有限值缺口**（代码改动仅限 `core-model` 类型与校验层）。

> 注意：首次构建需从 crates.io 下载依赖，国内网络已配置镜像
> （`.cargo/config.toml` → rsproxy）。若该镜像失效，可临时注释掉 `replace-with`。

---

## 3. 下一步该做什么（按优先级）

### 步骤 0 — ✅ 四个实现级决策已全部定完（**不要再讨论**）

| # | 决策 | 结论 | 落地位置 |
|---|---|---|---|
| **D-1** | 类型定义的存储形态 | **打平成扁平 `Property`**（key 路径语法），`Value` 枚举不变 | `SPEC-core-model.md` §1.2.1 · `core-model/src/typedef.rs` |
| **D-2** | 唯一的仲裁比较器 | `(lamport, device_id, instance)`，**墙钟退出仲裁**，客户端与中继共用一份 | `SPEC-core-model.md` §3.2 · `core-model/src/merge.rs` |
| **D-3** | 离线并发的数据保全 | 服务端保留 loser + **客户端完整 oplog**；换机旧设备直传 | `SPEC-core-model.md` §3.4 · §4.1 |
| **D-4** | 写入签名 | **每设备 Ed25519**，覆盖全部仲裁元信息，**中继仲裁之前验签** | `SPEC-core-crypto.md` §3 |

**三条"为什么"，别再重新推导**：

- **D-2 为什么墙钟必须退出仲裁**：①`ts` 是明文且**中继可改写** → 参与仲裁等于把胜负开关交给中继 ②墙钟会回拨 ③「后写的赢」本就由 lamport 保证（INV-5）。
- **D-3 的关键观察**：`rejected` 机制**本来就要求客户端保存 loser** → 客户端的历史存储是既有需求，存成完整 oplog 的增量成本极小，却换来「并发不丢 + 中继破坏可发现 + 冲突可见」。
- **D-4 的决定性理由**：**对称密钥体系在「中继被入侵」威胁模型下无解**（中继自己就能算 HMAC → 压制攻击依然成立）→ 必须非对称。中继只持公钥。

**仍需在实现阶段处理的 3 处**（不是决策，是实现细节）：

1. `SPEC §4.2` 的服务端伪代码**缺「收到对已删除块的属性写入」分支** → 接受 = 块复活，拒绝 = 删除变绝对，两者都违反 §3.3。
2. **块级元数据无法仲裁**：`block_meta` 表只有 `rev`，**没有 lamport / device_id / instance** → 服务端对块级写（如改 `type_id`）只能按到达顺序 last-write-wins，两端并发时无规则。D-24 的仲裁规则只覆盖**属性级**。留给 `core-sync` 阶段定。
3. 中继是 TS/JS：`lamport` 是 u64，**JS Number 只能安全表示 2^53** → 必须用 `BigInt`；DO 的 SQLite `INTEGER` 是 i64 → `u64::MAX` 存不进去。

> ✅ 已实测：`cargo test` 91 passed / `cargo clippy --all-targets -- -D warnings` 干净。
> **仍然存在的测试盲区**：`case04_offline_reconnect_keeps_both` 测的是不同字段的本地合并，没经过服务端仲裁 → 离线并发丢数据那条路径**仍然没被测试覆盖**（D-24 已定方案，但实现与测试都在 `core-sync` 阶段）。

### 步骤 1 — `core-crypto` ✅ 已完成（核心部分）

**权威规格：[`SPEC-core-crypto.md`](SPEC-core-crypto.md)（v1.1）。**

已落地：HKDF 派生（`k_data` / `k_auth` / `device_seed`）、ChaCha20-Poly1305（**随机 nonce**、
AAD 绑定全部仲裁元信息）、Ed25519 签名与验签、BIP39 **12 词**恢复码、Crockford Base32 设备 ID、
规范编码（`build_aad` / `build_sign_msg`）、**21 条黄金向量测试**。

**未做**（属换机 / 平台层，随 `core-sync` 与 Android 一起）：
- 换机密钥传递（X25519 一次性临时密钥 + 加密 seed，规格 §4.1）
- 设备担保注册与吊销的**协议实现**（签名逻辑已就绪，缺的是"担保消息"的构造与中继侧流程）

`core-model` 的纯逻辑层已验证通过。剩余的 2 个边界用例（#8 中继丢历史、#9 并发 push）与 2 条不变量（INV-1 中继唯一真相、INV-8 存储不含明文）**本质属于传输层**，应随 `core-sync` 一起补，不要为了凑数在 core-model 里造测试。

### 步骤 2 — ✅ 三条待决策已定案 → **D26 / D27 / D28**（**写代码时必须遵守**）

| # | 决策 | 结论 | 落地要求 |
|---|---|---|---|
| **C-1** | **威胁模型定档** | ✅ **T3**（CF 失陷后果都不能接受 + 平台被攻破也要抵住 + 重度敏感数据）→ **D26** | ① **D25 保留且加码** → **签名链升为必做**（`SPEC-core-crypto.md` §3.6）② **D24 不降级** ③ **客户端必须自己验签 + 验链**，不得只信中继的校验结果 |
| **C-2** | **D24 是否降级** | ✅ **不降级**（T3 下完整 oplog 是承重墙：链状态 + 重建来源 + 换机带走历史） | compaction 与换机直传**照原计划做**，不要为了省事砍掉 |
| **C-7** | **删除语义** | ✅ **读法 A'**（删除绝对生效 / 普通编辑不触碰 `Block.deleted` / 恢复为显式块级写入）→ **D27** | ① 现有 `deletion_wins` / `cmp_deletion_vs_prop` 语义**需按读法 A' 重审** ② **回收站 = 墓碑的可见视图**，可见期默认 3 天，**数据永不物理删除** |

**连带的两条硬性约束**（`CLAUDE.md` §1.3 新增 14 / 15）：

- **不得只依赖中继的校验结果** —— T3 下中继侧验签可被绕过。
- **不得承诺"彻底删除"** —— 端到端加密 + 设备可被物理接触 → 已下载数据不可擦除
  （`SPEC-core-crypto.md` §0.2；D28）。当前**不做** purge 通道。

**剩余待决**（不阻塞阶段 A/B）：**C-4** 块级元数据仲裁（`core-sync` 前定）·
**C-6** 过期提醒策略（阶段 B 前定）· **C-8** 第二份副本形态（阶段 C 前定）。

### 步骤 3 — 🆕 阶段 A：验证原型（2 周）← **当前的下一步**

> **先证明"用户会用"，再投入"同步内核"。**
> 理由：项目当前把 ~100% 精力放在"数据不会错"，但**从未回答过"用户会不会用"**。
> 阶段 A 不通过，后面所有阶段都不该开工。

**交付物**（清单见 `PRODUCT-plan.md` §6.2）：

- Android 最小 App（Compose）+ **SQLite FTS5 全文检索**（`SPEC-core-model.md` §11.1）
- **Share target** + **QS 快捷磁贴** 两个捕获入口
- **唯一默认类型 + `status` 属性**（验证"类型即数据"在真实 UI 里成不成立）
- 三个视图（今天 / 最近 / 按类型）+ 本地统计（仅计数，不记正文）
- **不加密、不同步、无 AI、无附件、无提醒**

**✅ 工程骨架与数据层已落地（2026-11-05）**：

| 项 | 状态 |
|---|---|
| 工具链 | Android Studio 2026.2.2.8 + cmdline-tools + `platforms/android-37.2` + `build-tools/37.0.0`；Gradle 9.8.2；**JDK 用 Android Studio 自带的 JBR 25** |
| 版本组合 | AGP 9.5.0 · Kotlin 2.4.21 · Compose BOM 2026.09.00 · Room 2.8.5 · KSP 2.3.13 · compileSdk 37 · minSdk 31 |
| 工程 | `android/`（settings/build/version catalog/wrapper）+ `app` 模块；`gradlew assembleDebug` **✅ BUILD SUCCESSFUL**（APK 30MB） |
| 数据层 | `data/ZNoteDb.kt`（手写 SQLite）+ `data/NoteStore.kt` + **FTS5 trigram 虚表（运行期探测，不可用则降级 LIKE）** + 本地统计表 |
| 数据形状 | `model/Values.kt`（Value 编解码）+ `model/TypeDefs.kt`（TypeDef 编解码，**与 core-model 逐字段对应**） |
| 捕获 | `capture/ShareTargetActivity.kt`（零 UI 直接落盘）+ `capture/CaptureTileService.kt` + `capture/CaptureActivity.kt`（零决策输入界面） |
| 消费 | `ui/HomeScreen.kt`（搜索 + 三视图 + 空状态）+ 条目详情与状态流转 |
| **等价性测试** | ✅ `core-cli vectors typedef` 导出 5 组黄金向量 → `src/test/resources/typedef-vectors.json`；**Kotlin 侧 12 个单元测试全绿**（V2.7 后共 **24 个**） |
| **编辑能力** | ✅ **V2.7 补齐** —— 条目详情可编辑**标签**（chips + 回车成词 + 历史标签建议）与**截止日期**（今天/明天/下周 + 日期选择器）；`model/Dates.kt` + `data/LikePattern.kt` 为纯逻辑单测 |
| **阶段 A 审查** | ✅ **V2.7 完成逐条对照审查** → [`AUDIT-stageA.md`](AUDIT-stageA.md)。**21 项发现**：🔴 高危 5（**全部已修**：`max_len` 无校验 / JSON1 未探测 / `onUpgrade` 静默删库 / `CONFLICT_REPLACE` 会抹掉未来墓碑 / 统计按 UTC 切分）· 🟡 中危 11（4 已修 / 7 归阶段 B）· 🟢 低危 5。**Kotlin 侧测试 12 → 23 全绿** |

> ⚠️ **阶段 A 仍未完成** —— 工程侧已达标且已审查，但 **A1 / A3 / A4 / A5 / A6 五个判据零观测**。
> 阶段 A 的目的是**验证**，不是"把功能写完"。下一步只有一个：**装到真机，连用 2 周**。

**⚠️ 四个必须知道的坑（都已在代码注释里标注）**：

1. **AGP 9.0 起内置 Kotlin 支持** → `org.jetbrains.kotlin.android` 插件**不能再声明**（会构建失败）。
2. **最新版 androidx 要求 `compileSdk ≥ 37`** → compileSdk 用 37；`targetSdk` 保持 36（compileSdk 只管「能用哪些 API」）。
3. **AGP 9 已移除 `android.kotlinOptions`** → 用 `kotlin { compilerOptions { jvmTarget } }`。
4. ⚠️ **Gradle 缓存会骗人 —— 这是本项目踩过最贵的一个坑**：
   `BUILD SUCCESSFUL` + `37 actionable tasks: 37 up-to-date` 意味着**根本没有编译**。
   **验证必须加 `--rerun-tasks`**，或至少确认输出里有 task 真的执行了。
   > **V1.8 / V1.11 记录的「`gradlew assembleDebug` ✅ BUILD SUCCESSFUL」是被缓存骗的** ——
   > 当时代码**根本编译不过**：`SQLiteDatabase.sqliteVersion()` 这个 API **不存在**（3 处），
   > 且 `ZNoteApp.store` 的可空性**未在调用点处理**（4 处）。
   > 直到 V2.3 强制重编译才暴露。**已修复**（见下）。

**⚠️ 第五个坑：trigram 的平台门槛比想象中高得多**（V2.4，真机首次安装即暴露）：

> 之前所有文档都写着「trigram 需要 SQLite ≥ 3.34，**Android 12 起**自带」——
> **这个前提是错的**。AOSP 的实际版本（`external/sqlite` 的 `README.version`）是：
>
> | Android | API | AOSP SQLite | trigram |
> |---|---|---|---|
> | 12 | 31 | **3.32a** | ❌ 无 |
> | 13 | 32 | **3.32a** | ❌ 无 |
> | 14 | 33 | 3.39.2 | ✅ 有 |
>
> `CREATE VIRTUAL TABLE ... tokenize='trigram'` 在 Android 12/13 上抛
> `SQLiteException: fts5: no such tokenizer: trigram`；而 `onCreate` 在
> `SQLiteOpenHelper` 的建库事务内 → 异常外抛 = **整库回滚 + 进程崩溃** = 点图标闪退。
>
> **修法（V2.4 已落地）**：
> - `ZNoteDb.trigramAvailable`：建 FTS 表用 try/catch，失败即降级，**不外抛**；
> - `NoteStore.search`：trigram 不可用 → 走 `LIKE` 包含匹配（扫 `body` + `tags`）；
> - `NoteStore.reindex`：trigram 不可用 → 直接跳过 FTS 写入；
> - **启动路径加固**：`ZNoteApp` 装 `UncaughtExceptionHandler` + DB 初始化 try/catch；
>   `MainActivity` 在初始化失败 / 上次崩溃时**显示错误页**（含 SQLite 版本、trigram 状态、堆栈），
>   **不再闪退** —— 用户截图即可定位，不需要 adb。
>
> **教训**：**平台能力的版本门槛不能靠推算，必须查 AOSP 源码**（`README.version`）。
> 之前「minSdk 31 是为了 trigram」的理由因此也不成立 —— minSdk 31 现在只对应 M3 动态取色。

**📌 下一步（阶段 A 剩余）**：
- **真机验证**：装到手机上跑一遍 —— ① Share target 能否落盘 ② QS 磁贴能否拉起输入框 ③ **中文检索是否真的命中**（trigram 的 2 字词降级路径）④ 首帧耗时
- 补齐阶段 A 剩余项：本地统计的「今日捕获数」显示、条目详情的标签/截止编辑
- **观测指标**：连用 2 周，验证 A1（日均 ≥ 8 条）与 A3（找回率 ≥ 9/10）

> 🐛 **V2.4 修掉了「装得上、点图标就闪退」**（真机首次安装即暴露）。根因与验证见下方
> **「⚠️ 第五个坑：trigram 的平台门槛」**。修法是运行期探测 + LIKE 降级 + 启动失败显示错误页
> （不再闪退，错误信息直接显示在屏幕上，截图即可定位）。

**退出判据**（`PRODUCT-plan.md` §6.5）：

| 编号 | 判据 | 阈值 |
|---|---|---|
| A1 | 日均有效捕获（7 日滚动） | **≥ 8 条** |
| A2 | 捕获路径交互次数 | **≤ 2 次**（打开 + 保存） |
| A3 | 找回率（抽 10 条旧记录，30 秒内） | **≥ 9/10** |
| A4 | 冷启动首帧 p95 | **< 800ms** |

> ⚠️ **A1 + A3 是两个生死判据**，任一不过，阶段 B 不开工。
> ⚠️ 阶段 A 的数据用**独立测试库**（无加密、无 oplog，无法直接进正式库）。

### 步骤 4 — 阶段 B：可日常使用的 v1（4–6 周）

**包含 Android v1 捕捉面 6 项**（排期原则：**低成本高覆盖率的在前，高价值但不确定的 spike 单独限时**；
**QS 快捷磁贴是 Gboard IME spike 失败时的兜底方案**，是 v1 必须保留的底线）：

| 顺序 | 入口 | 权限成本 | 价值 | 说明 |
|---|---|---|---|---|
| 1 | **Share target** | 无 | 高 | 系统标准入口，最便宜 |
| 2 | **快捷方式** | 无 | 中 | static/dynamic shortcut，几乎零成本 |
| 3 | **QS 快捷磁贴** | 无（用户手动加磁贴） | **高** | 任何 App 里下拉点一下即弹输入框；**IME spike 失败的兜底** |
| 4 | **桌面小部件** | 无 | 中 | |
| 5 | **通知胶囊提醒** | `POST_NOTIFICATIONS` | 中 | 持续通知 + Android 16 Live Updates；是 overlay 灵动岛的**低成本前置** |
| 6 | **Gboard IME 工具栏** | 输入法设置里开启 | **最高，有不确定性** | **限时 2 天的 spike**，go/no-go 判据见 §6 |

**本阶段还必须完成**（`PRODUCT-plan.md` §4.2 组织/消费层）：

- **附件 / 图片捕获**（`SPEC-core-model.md` §11.4）—— 让 Share target 的价值不打折
- **导出**（Markdown / JSON）—— 不可再推（`CLAUDE.md` §1.3 新增约束 13）
- **提醒 + 过期策略**（§5.4 / §9-C6）
- **视图 / filter**（`SPEC-core-model.md` §11.2）
- **撤销 / 回收站**（`SPEC-core-model.md` §3.6 属性级删除 + §3.7 回收站）
- **整理交互改版**：静默生效 + 整批一键撤销（§5.2）——**不是逐条确认**
- **编辑器交互规格落地**（[`SPEC-editor.md`](SPEC-editor.md)）—— 属性行渲染 + 7 种类型化输入器 + AI 属性转正 + **组织面「类型管理页」**
- **UI 布局与动效规格落地**（[`SPEC-ui.md`](SPEC-ui.md)）—— 导航改 `NavHost`（现状是 `MainActivity` 里 `if-else` 硬切）+ 动效 token + 转场 + 减弱动效；**§5 的 16 项差距清单按 B-1~B-6 六个批次做**
- **应用内更新（局域网直连版）**（[`SPEC-update.md`](SPEC-update.md)）—— 检查 → 下载 → 校验 → `PackageInstaller` 安装。**信任根 = Android 签名验证**，不依赖中继。配套工具 `tools/serve_update.py`（已落地）
- **唤醒层**（`PRODUCT-plan.md` §5.8）—— 一个队列多路来源；本地唤醒默认开、云端唤醒默认关
- **画布视图**（`PRODUCT-plan.md` §5.9 / D33）—— 某 type 的专属，有边界；列表视图永久可用并自动回落
- SQLCipher 上线 + 本地 oplog 落地（为阶段 C 铺路）

### 步骤 5 — 阶段 C：`core-sync` + `relay` + `core-cli`（6–8 周）

DO 表结构与 API 见 `SPEC-core-model.md` §4。**传输层规格见 [`SPEC-core-sync.md`](SPEC-core-sync.md)** —— 9 步同步状态机、重试退避、网络切换、oplog 背压、附件通道、失败可见性。核心是**服务端 per-field LWW 仲裁**（只比明文元数据，不解密 value）。

- 裁决结果必须回传 `accepted` / `rejected`，客户端据此更新本地 oplog
- **D-25 的中继义务**：**先验签再仲裁**（`SPEC-core-model.md` §4.2 第 0 步）；中继维护设备公钥表（`vault_id, device_id → pubkey`），支持吊销
- **D-24 的服务端义务**：accept 时把 loser **挪进 `block_property_history`**（§4.1 / §4.2）
- **D-24 的客户端义务**：本地维护**完整 append-only oplog**（§3.4），不是只存被覆盖的旧值
  （**已定：不降级** —— 见步骤 2 的 C-2 / D26）
- **D-24 的检测义务**：周期性**全量对账** + 「用本地 oplog 重建中继」的自愈动作（§3.5）
- **传输层（新增）**：按 [`SPEC-core-sync.md`](SPEC-core-sync.md) 实现 9 步同步状态机、
  **两个链头锚点**、失败分类与退避、网络切换策略、oplog 背压、附件分片续传、失败可见性
- 中继侧用 `BigInt` 处理 lamport（见步骤 0 配套第 3 条）
- 补齐 `SPEC-core-model.md` §6 的用例 #8/#9 与 §7 的 INV-1/INV-8
- 补齐 `SPEC-core-sync.md` §8 的 15 条传输层验收场景（S1–S15）
- 换机密钥传递（X25519）+ 设备担保注册与吊销（`SPEC-core-crypto.md` §4 / §3.3）

**`core-cli` 是本阶段的关键验证器**（两个"假设备" + 一个"假中继"互相写）。
必须覆盖的场景（**含步骤 0 的两个验证点**）：

- 同字段并发 / 跨字段并发 / 删除 vs 编辑
- **离线 3 天且 lamport 落后** → 验证 D-24 的策略真的不丢数据（现有 `case04` 没覆盖这个）：
  loser 必须同时出现在 **① 被覆盖设备的本地 oplog** 与 **② 服务端的 `block_property_history`**
- **元数据全同、值不同** → 验证 INV-3 交换律真的成立
- 时钟回拨

### 步骤 6 — 阶段 D：组织与自动化（4–6 周，**可无限期延后**）

- 端侧规则分类（日期/时间/关键词）→ 手动标注积累（D17 的数据基础）→ 云端 LLM 深度整理
- 云端 LLM **单条待分类文本**出设备（**A 档**），可一键关闭；**B 档**（用户当场勾选 ≤10 条 + 逐次确认）见 `CLAUDE.md` §7.2 两档口径
- 关联（`Ref` 反向索引）· 每日回顾 / 日报
- **退出判据**：分类接受率 ≥ 70%（`PRODUCT-plan.md` §3.2）

### 步骤 7 — 阶段 E：桌面端与多端（6–8 周）

- **桌面捕获入口**（浏览器扩展：选中网页一键存 / 全局快捷键）—— **优先级高于灵动岛**
- 桌面端最小 UI（浏览 + 检索 + 快速捕获），`core-cli` 已是入口
- **兑现 README 的"电脑↔手机是同一份数据的两个端"** —— 目前只有 CLI 驱动器，尚未兑现

### 步骤 8 — Overlay 灵动岛（**最可延后，随时可砍**）

**形态（Zpy 已定）：两者都要**——常驻胶囊（下一件待办 / 到期提醒）**+** 点击展开快速输入。

- 权限：`SYSTEM_ALERT_WINDOW`（**用户手动进设置授予，开启率是真实流失点**）+ 持续前台服务 + `POST_NOTIFICATIONS`
- 开机自启（`BOOT_COMPLETED`），否则重启即失效
- ROM 适配：华为 / 小米 / vivo 的官方灵动岛第三方 API **各一套、各要过审**；通用 overlay 方案能覆盖全厂商，但视觉上不是系统灵动岛
- **前置**：先做阶段 B 的「通知胶囊提醒」，验证"常驻可见提醒"这个需求是否真实存在，再决定投入
- ⚠️ **砍掉顺序第 1 位**（`PRODUCT-plan.md` §7.7）——灵动岛提升的是捕获频率（已由 6 入口 + 磁贴覆盖），桌面端补的是**一整个缺失的入口**

> ⚠️ **定位边界（写代码时不要越界）**：灵动岛是**提醒的可见性增强**，**不是准时性的保障**——准时性靠 AlarmManager exact alarm。CLAUDE.md §7.2 禁止把"手机后台准时执行"写进任何用户可见承诺，灵动岛**不改变**这一点。

---

## 4. 已定、不要再讨论的事

> 重复问这些会浪费 Zpy 的时间。要改，先看 `DESIGN-decisions.md` 的理由，再提改动方案。

- 同步走**自建中继**，不是第三方 BaaS；**无账号体系、无多租户**
- 中继 = **CF Workers + Durable Objects + R2**（不用 D1 做主存储）
- **手机唯一主端，Android 优先**；桌面端后置，只有 `core-cli`
- AI **混合分层**（端侧规则/转写 + 云端 LLM 深度整理）
- **自动整理在「打开 App 时」执行**，不在后台
- 定时任务分两类：纯提醒走本地系统闹钟，需逻辑走打开时执行
- **端到端加密不可降级**；中继只见密文；明文出设备只有 **A 档（后台自动 · 恒为单条）** 与 **B 档（用户主动 · 当场勾选 ≤10 条 + 逐次确认）** 两个窗口，且都可关闭
- **写入者分区**是冲突第一道防线，不是靠合并算法兜底
- **schema 版本准入**，不兼容即拒绝写入
- **墓碑永不清理**
- **类型定义是数据**（`type_def`），加新用法 = 插一行数据、自动同步、无需发版
- **类型定义打平成扁平 `Property`**（D22，`Value` 枚举不变）——per-field LWW 因此真正作用到 `type_def`，且不动序列化格式
- **仲裁比较器唯一且不含墙钟**（D23）——`(lamport, device_id, instance)`，客户端与中继**共用同一份定义**；墙钟 `ts` 只用于显示排序。**中继侧 `lamport` 必须用 `BigInt`**
- **离线并发 = 服务端保留 loser + 客户端完整 oplog**（D24，**D13 服务端单一仲裁不变**）——并发 loser 永不丢且换机能带走；**换机 = 旧设备直传 oplog**（不经中继，不突破 E2EE 边界；旧设备不可用时降级为「当前状态正确、冲突历史丢失」）
- **写入签名 = 每设备 Ed25519**（D25）——签名覆盖**全部仲裁元信息 + nonce + 密文**；**中继在仲裁之前验签**；中继只持公钥 → 能识别设备、能吊销单台设备。**对称密钥体系在「中继被入侵」威胁模型下无解 → 必须非对称**
- **换机密钥传递 = 扫码 + X25519 + 人工核对校验短语**（D25）——Ed25519 只能签名不能加密，故加 X25519 做密钥交换；校验短语满足 D11「授权需人确认」，**不是「扫码即完全信任」**
- **第一版不做 AI 分类**（先手动积累标注）
- **捕捉面 v1 六项**：Share target → 快捷方式 → **QS 快捷磁贴** → 桌面小部件 → **通知胶囊提醒** → Gboard IME 工具栏（spike）
- **QS 快捷磁贴进 v1**，定位为 **IME spike 不可行时的兜底捕获口**（零特殊权限，半天到一天）
- **灵动岛定位**：v1 只做「通知胶囊提醒」；**v1.1 做 overlay 灵动岛，形态 = 常驻胶囊 + 点击展开输入（两者都要）**。与 IME 工具栏分工明确：**IME 负责"输入时捕获"，灵动岛负责"不输入也能看见 + 想记时一键弹"**，不重复造输入功能
- **灵动岛只是提醒的可见性增强，不是准时性的保障**（准时性靠 AlarmManager exact alarm）——不改变 §7.2「不承诺手机后台准时执行」

**V1.6 新增（产品层，同属"已定"）**：

- **全文检索是必需能力**（`CLAUDE.md` §1.3 约束 12）—— 痛点 #2 的唯一解法是检索不是分类；**必须与捕获同期上线**
- **数据必须可导出**（约束 13）—— 不可延后、不可砍
- **执行顺序：先阶段 A 验证原型（2 周），再写 `core-sync`** —— **不要直接动 `core-sync`**
- **捕获时零决策**（产品原则 P1）—— v1 只有一种可见类型；类型选择在事后整理，不在捕获路径上
- **整理是"静默生效 + 整批一键撤销"，不是"写入前逐条确认"**（§5.2）
- **产品层规格见 `PRODUCT-plan.md`**（10 条原则、成功标准与放弃条件、MVP、路线图、7 条待决策）

**V1.7 新增（架构层，同属"已定"）**：

- **威胁模型 = T3**（D26）—— 中继侧校验可被绕过 → **客户端自己验签 + 验签名链**；签名链（`sign_msg` 末尾加 32 字节 `prev_hash`）**必做**，格式位置已预留、**旧 op 仍有效**
- **D24 不降级**（D26）—— 客户端完整 oplog 是 T3 下的承重墙；compaction 与换机直传**照原计划做**
- **删除绝对生效**（D27）—— 普通编辑**不触碰 `Block.deleted`** → 不会被自动复活；恢复是**用户显式的块级写入**
- **回收站 = 墓碑的可见视图**（D27）—— 可见期默认 3 天，**超期只淡出、不物理删除**（D14 不变）
- **不承诺"彻底删除"**（D28）—— 设备物理失窃后无法远程擦除是**密码学边界**；当前**不做** purge 通道；**别在 UI 或文案里承诺**
- **设备失窃在本产品模型下不可消除**（D28 · V1.8 论证）—— 多端共享全量数据 → 每台设备必有全库解密能力 → 单台失窃 = 全库失窃。**真正有效的是 Keystore 密钥绑定 user-auth + 敏感类型独立密钥**；**per-device 信封 + key epoch 不是解药，已撤销该预留**（`SPEC-core-crypto.md` §0.2.2.1）

**V1.11 新增（设计体系，同属"已定"）**：

- **设计体系 = Material Design 3 视觉 + Material You 动态取色**（D30，**取代 D29 的纸质感视觉层**）—— Z-Note 是个人自用工具、不上架 → 品牌识别的收益项不存在 → 自建视觉语言是纯成本
- **不做 fallback 配色**（`minSdk = 31` → 全部设备支持动态取色）
- **不做混搭**（M3 配色 + 自建组件）—— 要么整体 M3，要么整体自建
- **"完成"状态色必须固定**（不能随壁纸变）；"进行中"用 `primary` 是正确的
- **Material 图标库最新 1.7.8**（1.8 后与 Compose 主版本解耦）→ 依赖里**必须显式指定版本**，不能靠 BOM

---

## 5. 环境

```bash
# Rust 1.97.1 / cargo 1.97.1 已就绪
cd E:/claude/Z-Note
cargo build && cargo test && cargo clippy -- -D warnings
```

Android 侧工程已初始化：AGP 9.5.0 · Gradle 9.8.2 · **JDK 用 Android Studio 自带的 JBR 25** · compileSdk 37 · minSdk 31。
**Rust core 的 NDK 绑定（`core-bridge/`）仍待创建** —— 阶段 B/C 切 UniFFI 时才做（此前靠 `core-cli vectors typedef` 的黄金向量保证等价性）。

**release 签名**：用**专用 keystore** —— `android/znote-release.jks` + `android/keystore.properties`，**两者都不入库**（`.gitignore` 已忽略）。

- `keystore.properties` 缺失时 `build.gradle.kts` **自动回落到 debug keystore** → 无密钥环境仍可构建，但**签出来的包与线上版签名不同 → 无法覆盖更新**。
- ⚠️ **`keystore.properties` + `znote-release.jks` 必须备份到项目目录之外** —— **丢了 = 已安装版本永远无法覆盖更新**（只能卸载重装 = 丢数据）。这是**唯一能一次毁掉更新能力**的东西。
- ⚠️ **换密钥后旧版本无法覆盖安装** → 需卸载重装一次（**会丢本地数据**）→ 换密钥的时机要在意（D34）。
- 每次发版 **`versionCode` 必须 +1**（漏了 = 用户收不到更新提示）；版本清单用 `python tools/serve_update.py --apk <apk>` 生成（**该脚本需要 JAVA_HOME 才能调 apksigner**，脚本内会自动探测）。

> ⚠️ **跑 Android 侧命令前必须设 `JAVA_HOME`** —— 本机 `java` 不在 PATH 上，
> 直接跑 `./gradlew` 会报 `JAVA_HOME is not set and no 'java' command could be found`：
>
> ```bash
> cd E:/claude/Z-Note/android
> JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew assembleDebug
> JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew testDebugUnitTest
> ```
>
> （Git Bash 语法；PowerShell 用 `$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"`）

---

## 6. 风险清单（接手时心里有数）

| 风险 | 影响 | 应对 |
|---|---|---|
| **Gboard 输入法工具栏不可行** | 捕捉面设计需重排 | **限时 2 天的 spike**，go/no-go 判据 = 工具栏图标能否出现在 Gboard 工具条上并注入文本；判据不成立立刻走 Share target + 磁贴路线，**不要沉没成本**。兜底 = QS 快捷磁贴（v1 步骤 4） |
| **overlay 灵动岛开启率低** | `SYSTEM_ALERT_WINDOW` 需用户进「特殊权限」手动开，大量用户不会开 → 形态再好也白做 | v1 先用通知胶囊验证"常驻可见提醒"是否真是需求；v1.1 再投入 |
| **中继仲裁元信息未被签名覆盖** | 中继被入侵后可改 lamport/device_id → **全局写入冻结**、压制其他设备 | ✅ 已解决（D25）；实现时必须保证**验签在仲裁之前**，且签名覆盖范围与 `SPEC-core-crypto.md` §3.4 一致 |
| **客户端 oplog 只增不减** | 本地存储无界增长 | 必须实现 compaction（保留规则见 `SPEC-core-model.md` §3.4.1） |
| **换机时旧设备不可用** | 冲突历史丢失（**当前状态仍正确**） | 降级路径已定义（`SPEC-core-model.md` §3.4.2）；必要时补服务端的 history 拉取接口 |
| Rust 核心接 Android NDK 构建复杂 | 可能被迫换 Kotlin Multiplatform | core 与 Android 解耦，替换成本可控 |
| CF 免费额度是否够 | 中继部署形态需调整 | 个人量级预计充足；但注意 **DO 冷启动唤醒延迟**与 SQLite 查询也计入配额 |
| 「自动整理放在打开时」无同类验证 | 可能用户觉得不够自动 | 先上线观察，再决定是否对 System 属性放开云端处理 |
| 合并算法正确性 | 一旦错就是**静默数据丢失** | 强制属性测试 + 不变量测试 + 回放测试（CLAUDE.md §5.3） |
| **用户根本不用**（当前最大风险） | 全部工程投入白费 | 阶段 A 2 周验证原型 + Go/No-Go（`PRODUCT-plan.md` §6.5 A1/A3）；**A1 或 A3 不过则阶段 B 不开工** |
| **找回失败**（记了但找不到） | 用户判定"没用"→ 停止使用 | 全文检索进 MVP（FTS5 **trigram**，中文必需，规格见 `SPEC-core-model.md` §11.1） |
| **威胁模型未定义导致过度设计** | 白花 2–3 周做用不上的密码学 | 先答 `SPEC-core-crypto.md` §0.1 的三个问题（`PRODUCT-plan.md` §9-C1） |
| **单人项目动力衰减** | 3 个月后没有正反馈 | 阶段 A 尽快产出正反馈；A1 达标本身就是奖励 |
| **功能蔓延 / Notion 化** | 需求把产品拽向多维数据库 | `PRODUCT-plan.md` §2 P8 明令不做 + §1.2 不服务清单 |
| **删除语义未定** | ~~已定案~~ | ✅ **D27 读法 A'**（删除绝对生效 + 回收站可见期 3 天）。⚠️ 但**现有 `deletion_wins` 语义需重审** → 阶段 B 落地时同步改 `core-model` + 补回归测试 |
| **签名链未实现**（T3 连带） | 中继删改数据无法在增量阶段发现，只能靠天级全量对账 | `SPEC-core-crypto.md` §3.6 已写清规格；**阶段 C 必须做**（客户端侧验签 + 验链 + 链头锚点） |
| **敏感数据模式的保护有限** | 用户可能误以为"标了敏感 = 丢不了" | 敏感数据模式**只缩小暴露面**，**不解决设备失窃**（D28 / `SPEC-core-crypto.md` §0.2.2）。UI 文案必须说清楚，**不得承诺"已彻底删除"** |
| **user-auth 绑定的体验代价** | 每次查看敏感内容都要生物识别 → 用户嫌烦 → 关掉敏感模式 → 保护形同虚设 | 只对**敏感类型**加门禁（普通内容无感）；认证 timeout 可配；**在 UI 上说明为什么**（这是 D28 的核心保护手段，关掉就等于放弃） |
| **误以为 per-device 信封能解决设备失窃** | 将来有人重提这个方案 → 白投数周工程 | 已在 `SPEC-core-crypto.md` §0.2.2.1 / §0.2.4 **明确论证并撤销该预留** —— 写在那里就是为了防止这件事 |
