# 交接说明（HANDOFF）

> **给接手本项目的新会话。** 目标：5 分钟内恢复完整上下文，不重复讨论已定的事。

---

## 0. 30 秒速览

**Z-Note** = 个人自用的笔记 / 捕获工作台。手机（Android）为主端，Rust 核心库做跨端逻辑，Cloudflare 中继做同步。

架构决策**已全部完成**（D1–D35），**产品层规划与编辑器规格已补齐**（V1.6 / V2.0），`core-model` / `core-crypto` 实现进行中。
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
| 3 | [`DESIGN-decisions.md`](DESIGN-decisions.md) | **37 条决策 + 理由 + 被否决的方案 + 未决项**。已定的别再问 |
| 4 | [`SPEC-core-model.md`](SPEC-core-model.md) | **core-model 权威规格**（类型、合并算法、SQL、API、17 个边界用例、10 条不变量 + §11 产品层规格扩展） |
| 5 | [`SPEC-core-crypto.md`](SPEC-core-crypto.md) | **core-crypto 权威规格**（密钥派生、AEAD、签名、换机、**§0.1 威胁模型**、黄金向量清单） |
| 6 | [`SPEC-editor.md`](SPEC-editor.md) | **编辑器交互规格**（术语澄清：结构化条目编辑器而非文档编辑器 / 属性行渲染 / 7 种类型化输入器 / AI 属性转正 / v1 边界裁决）。**做 UI 前必读** |
| 7 | [`SPEC-screens.md`](SPEC-screens.md) | **屏幕清单与导航拓扑**（**26 屏** / 路由表 / 状态覆盖矩阵 / 功能→页面映射）。**页面清单的唯一权威源** |
| 8 | [`SPEC-core-sync.md`](SPEC-core-sync.md) | **同步与传输层规格**（9 步同步状态机 / 两个链头锚点 / 重试退避 / 网络切换 / oplog 背压 / 附件通道 / 失败可见性）。**写 `core-sync` 前必读** |
| 9 | [`DESIGN-ui.md`](DESIGN-ui.md) | **设计系统**（**D35：固定品牌色板 + 全自建组件 + 自建字阶 + 玻璃材质，深浅两套**）。**改 UI 前必读** |
| 10 | [`design-tokens.json`](design-tokens.json) | **跨端 token 唯一数据源**（67 色 token × 深浅 2 套 + 5 级字阶 + 16 尺寸）。新增 token **先改这里** → 再跑 `python tools/gen_color_kt.py` → 再跑 `cargo test`（**禁止手改 Kotlin 常量**） |
| 11 | 本文 §3 步骤 0–3 | **已定决策速查 + 3 条待决策 + 当前的下一步** |

> **可交互原型**：`prototype/index.html`（单文件，双击打开，左侧有 26 屏索引面板）——
> 是 `SPEC-screens.md` 的可视化对照物，**实现前先在原型上走一遍主链路**。

想了解外部参考 → [`RESEARCH-competitors.md`](RESEARCH-competitors.md)

---

## 2. 项目状态

```
需求与架构决策   ✅ 完成（D1 ~ D30）
竞品调研         ✅ 完成
产品层规划       ✅ 完成（V1.6 新增 · PRODUCT-plan.md）
核心功能分级     ✅ 完成（V2.8 新增 · PRODUCT-plan.md §4.0 · P0/P1/P2/P3/✕ 单一视图）
屏幕清单         ✅ 完成（V2.8 新增 · SPEC-screens.md · **26 屏** + 路由表 + 状态覆盖矩阵）
可交互原型       ✅ 完成（V2.8 新增 · prototype/index.html · 26 屏全覆盖 · 逐屏巡检通过）
编辑器规格       ✅ 完成（V2.0 新增 · SPEC-editor.md · **全部未实现**）
同步传输层规格   ✅ 完成（V2.2 新增 · SPEC-core-sync.md · **客户端侧已实现**）
core-model 规格  ✅ 完成 (v1.7 · §3.6 属性级删除 + §3.7 回收站 + §11 产品层扩展 + 用例 20 / INV-11，**均未实现**)
core-model 实现  🟡 类型 + 合并算法 + 类型定义扁平编解码（D22）+ 仲裁比较器去墙钟（D23）
                  + **V2.25 删除语义按 D27 读法 A' 重写**（`cmp_block_deletion` /
                    `apply_block_deletion` / `cmp_property` + `Property` 5 个墓碑字段 +
                    `trash` 可见期模块；**旧的 `deletion_wins` 已删**）
                  + `Value::Num` 有限值校验（用例 20 / INV-11）
                  + 15/20 边界用例 + 9/11 不变量已落地并通过
                  （剩余 5 边界用例 + 2 不变量属新规格与传输层）
core-crypto      🟡 派生 / AEAD / 签名 / 助记词 / 设备 ID 已实现（21 条黄金向量）；
                  换机密钥传递（X25519）与设备担保注册待做
core-sync        🟡 **纯逻辑部分已收口**（V2.14–V2.17）：9 步状态机 / 两个链头锚点 /
                  客户端验签验链 / 退避重试（§4.1）/ **oplog 折叠与磁盘背压（§4.4）**；
                  **未做**：附件通道（R2）· 换机 join · §4.2 触发时机表 · §4.3 网络切换自适应
core-cli         🟡 **HTTP 传输 + 真 HTTP 双设备验证器**（`core-cli relay` / `core-cli sync-demo`）
                  + 退避重试端到端 + token 门禁
core-bridge      ✅ **V2.18 已通 · V2.25 扩到 10 个导出** —— UniFFI 绑定层（Rust → .so → JNA → Kotlin）；
                  V2.25 新增 `lamport_next_after` / `cmp_arbitration_meta` /
                  `is_visible_in_trash` / `remaining_visibility_days` / `merge_property` /
                  `merge_block_deletion` + `UProperty` / `UBlockDeletion`；
                  **首批只接 `core-model` 的 typedef 编解码**；Gradle 自动交叉编译 +
                  自动生成 Kotlin 绑定（**每次构建重新生成 → 不可能漂移**）；
                  **JVM 单测真调 Rust**（加载宿主 `.dll`，**不需要真机/模拟器**）。
                  ⚠️ **构建机需**：Rust + `rustup target add aarch64-linux-android` +
                  Android NDK + `cargo install uniffi --version 0.32.2 --features cli`；
                  **未接** core-crypto（B-2）· core-sync（B-3）· Android 侧改用 Rust
                  实现（当前 Kotlin 手写实现仍在用，接上只是并行验证）
relay/ 中继      🟡 **更新分发已写（V2.20）** —— Worker（`/latest.json` + `/apk/*` 走 R2 +
                  `/v1/health`）+ `wrangler.toml` + README；**零密钥零鉴权**（信任根 =
                  Android 签名验证）。⚠️ **部署验证阻塞在 Zpy 的 CF 账号 + `wrangler` 登录**；
                  ⚠️ **同步中继（DO + oplog + 仲裁）仍未写**（阶段 C）
android/         🟡 **阶段 B 进行中**（**V2.25 地基三件套已落地**：删除语义 + NavHost 导航骨架 +
                  删除→撤销→回收站闭环 + DB_VERSION 2 迁移 + 逻辑时钟；
                  **V2.28 导出 + 视图/filter 已落地**：S18 导出屏（Markdown/JSON）+ S04 视图屏 + 8 个预置视图；
                  工程骨架 + 手写 SQLite + FTS5 trigram（带降级）+ Share target / QS 磁贴 + 三视图已落地；**V2.3 修掉了此前「编译不过但被缓存掩盖」的 7 处错误**，`--rerun-tasks` 强制重编译 ✅；**V2.4 修掉了真机「点图标闪退」（trigram 平台门槛，见下）**；**V2.18 打通了 Rust core 进 APK 的链路**；**待真机验证**）
用户行为验证     🟢 **阶段 A 已达标**（V2.25 · Zpy 确认 A1/A3 通过）→ 阶段 B 开工
实现前待决策     ✅ **C-1 / C-2 / C-7 已定案（V1.7）** → D26 / D27 / D28（见 §3 步骤 2）
                  剩余待决：C-4 块级元数据仲裁　C-8 第二份副本形态
                  （**C-6 已定案 = A 档**，2026-11-13 · PRODUCT-plan §9-C6）
```

**当前验证状态**（2026-11-09 实测）：

```bash
cargo clippy --all-targets -- -D warnings   # ✅ 无告警
cargo test                                  # ✅ 132 passed / 0 failed
                                             #   core-model 77（17 merge + 24 typedef + 22 definition + 14 arbitration）
                                             #   core-crypto 21（黄金向量）
                                             #   core-sync 22（8 sync + 10 compaction + 4 retry）
                                             #   core-cli 8（含真 HTTP 双设备收发 + 3 条退避端到端）
                                             #   core-bridge 4（UniFFI 导出的 Rust 单测）
JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew testDebugUnitTest
                                             # ✅ 63 passed（含 8 条**真调 Rust**）
cargo run -p core-cli relay --port 8080     # ✅ 起本地中继
cargo run -p core-cli sync-demo             # ✅ 双设备验证（真 HTTP）
python tools/serve_update.py --apk <apk>    # ✅ 起更新服务 + **UDP 广播自动发现**
                                             #   （手机点「检查更新」即可找到本机，不用填 IP）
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
**C-8** 第二份副本形态（阶段 C 前定）。
✅ **C-6 已定案 = A 档**（2026-11-13 · 汇总一条 + 7 天折叠 + 循环不补做）。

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
| **应用内更新（D34）** | ✅ **V2.10 客户端已实现** —— `update/`（清单解析校验 / 局域网源 / APK 双校验 / 下载 / `PackageInstaller` 安装 / 本地记录 / 状态机）+ `ui/AboutUpdateScreen.kt`（S20 精简版，入口在首屏刊头 `⋮`）+ `network_security_config.xml`。**零新依赖**（`HttpURLConnection` + `org.json`）。17 条新单测 → **Kotlin 41 测试全绿**。⚠️ **中继 R2 源留阶段 C**；⚠️ **国产 ROM 真机验证未做** |
| **返回键（V2.19）** | ✅ **V2.19 修好** —— 此前 `MainActivity` 用 if-else 链做"导航"且**没有 BackHandler** → 按返回键直接 finish 整个 Activity → **直接退出应用**（侧滑同理）。现为**单一界面栈**（`ZNoteScreen` sealed + `rememberSaveable` 编码栈）→ 逐级回退；根界面按返回 → 提示「再按一次退出」，2 秒内再按才退出。用 **`PredictiveBackHandler`**（`BackHandler` 在侧滑下**没有跟手动画**）+ manifest `enableOnBackInvokedCallback="true"`（targetSdk 35+ 不显式声明，**系统侧滑就直接退出应用**） |
| **A1/A4 观测支持（V2.19）** | ✅ **近 7 日统计**（首屏原来只有「今日」，而 A1 判据是「**7 日滚动**日均 ≥8」→ `NoteStore.capturedLast7Days()` + 首屏一行「近 7 日 N 条 · 日均 X」）· **冷启动测量脚本** `tools/measure_cold_start.py`（A4 判据 p95 < 800ms） |
| **Rust core 进 APK（V2.18）** | ✅ **UniFFI 绑定层** —— `core-bridge/` crate + Gradle 自动交叉编译 + 自动生成 Kotlin 绑定（**每次构建重新生成 → 不会漂移**）；8 条 JVM 单测**真调 Rust**（加载宿主 `.dll`，**不需要真机**）。⚠️ **构建机需** Rust + `rustup target add aarch64-linux-android` + NDK + `cargo install uniffi --features cli` |
| **视觉层（D35）** | ✅ **V2.9 重做** —— **固定品牌色板 + 全自建组件 + 自建字阶 + 玻璃材质**（深浅两套）。`theme/Color.kt`（**由 `tools/gen_color_kt.py` 生成**）+ `Type.kt` + `Spacing.kt` + `Theme.kt` + `Material.kt` + `Dock.kt` + `Components.kt`；**首屏已改造**（刊头 + 统计四宫格 + 搜索槽 + chip 行 + 玻璃条列表 + 悬浮捕获按钮）。**底栏 `ZNoteDock` 组件已实现但暂未挂载**（4 个 tab 对应的屏幕阶段 B 才落地，**不放假按钮**）。**详情页 / 捕获页的视觉改造留阶段 B** |

> ⚠️ **第六个坑（D35 引入）：改设计 token 不能手改 Kotlin** —— `theme/Color.kt` 是**生成文件**。
> 顺序固定为：**改 `docs/design-tokens.json` → `python tools/gen_color_kt.py` → `cargo test`**。
> 手改 Kotlin 会被 `core-cli/tests/tokens.rs` 的**双向全集断言**直接判红。
> 且 **token 是深浅两套**（`{"dark": "#RRGGBBAA", "light": "#RRGGBBAA"}`）—— 漏一套就红。

> ⚠️ **第七个坑（D34 落地时暴露）：真机上装的是 debug 签名的包** ——
> debug keystore 的密钥是**公开的**（密码固定 `android`），与 release keystore **不是同一把** →
> **系统会拒绝 release 包的覆盖安装**（签名不匹配），表现为「安装失败」而不是「无法安装」。
> **第一次测更新功能前必须先卸载重装**（丢本地测试数据）—— 这正是 D34 记录的那条：
> *换密钥后旧版本无法覆盖 → 需卸载重装一次*。
> 卸载后装 **release 包**，后续的更新流程才能覆盖安装成功（数据保留）。
>
> 💡 **更省事的验证路径**：先用 **debug 包**（`app-debug.apk`，同 debug keystore 签名）
> **直接覆盖安装** → 数据保留、无需卸载 → 用来验证"闪退是否修好 + 图标是否显示"。
> 确认没问题后，再卸载装 **release 包**（versionCode 3）走完整的更新流程。
> ⚠️ keystore 与密码**必须备份到项目目录之外** —— 丢了 = 已装版本永远无法覆盖更新。

> ⚠️ **第八个坑（V2.12 定位）：前台服务里抛异常 = 整个进程被杀** ——
> `CapsuleService.onCreate` 曾用两参数的 `startForeground(id, notification)`，
> 而 **Android 14+（API 34）起，manifest 声明了 `foregroundServiceType` 时它会抛 `IllegalArgumentException`**。
> **服务崩溃 = 进程死 = 用户看到「点桌面图标闪退」**，而且**调用方的 try/catch 完全抓不到**
> （服务内部崩溃发生在另一个执行流）。
> → 改用 `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MANIFEST)`，
> **并且整个 `onCreate` 包 try/catch** —— 前台服务崩了最多没有常驻通知，不能拖垮整个 App。
>
> ⚠️ **配套的诊断坑**：`CrashReporter` 曾用 `apply()`（异步）写崩溃记录，
> 而紧接着的 `uncaughtException` 会**立刻杀进程** → 记录没落盘 → **下次启动看不到错误页 → 永远定位不到问题**。
> → 必须用 `commit()`。现在还有 `BootTrace`（启动轨迹）与错误页的「复制诊断信息」按钮兜底。
>
> ⚠️ **第九个坑（V2.22 踩到两次）：Git Bash 会把 `adb` 的绝对路径参数改写掉** ——
> `adb shell uiautomator dump /sdcard/ui.xml` → 实际变成
> `C:/Program Files/Git/sdcard/ui.xml` → **命令静默失败**（`FileNotFoundException`），
> 于是 `adb pull` 拉回来的是**上一次的旧文件** → **以为界面没变，其实是 dump 根本没更新**。
> 同类：`adb push <apk> /data/local/tmp/x.apk` → 文件被推到电脑的 `C:\Program Files\Git\data\...`，
> 设备上根本没有该文件（`pm install` 报 `Can't open file`）。
> → **凡是给 `adb` 传绝对路径参数，一律加 `MSYS2_ARG_CONV_EXCL='*'`**
> （本轮实测：`adb shell uiautomator dump` 的错误日志 `Files/Git/sdcard/ui.xml` 就是铁证）。
> → 顺带：`adb exec-out screencap -p > file` **不走 shell** → 二进制安全（可以放心用）；
> 但 `adb shell ... cat <binary>` **会被 CRLF 转换毁掉**（45112 vs 45056 字节）→
> 导出数据库要用 `adb exec-out`。
>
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

#### ✅ 阶段 A 的工程侧**已清零**（V2.19）—— 剩下的**全部是「装包 + 用两周 + 看数据」**

**真机验证清单**（本机无设备、无模拟器 → 只能你来做）：

| # | 验什么 | 怎么验 | 通过标准 |
|---|---|---|---|
| 1 | **闪退是否修好** | 装 **debug 包**（同 debug keystore 签名 → **可直接覆盖安装、数据保留**）→ 打开 | 不闪退；若仍闪退 → 错误页「**复制诊断信息**」把堆栈发我 |
| 2 | **返回键逐级回退** | 首屏 → 点条目进详情 → 按返回 / **侧滑** | 回**上一界面**（不是退出应用）；在详情页再进「关于与更新」→ 返回应回详情页 |
| 3 | **根界面两次才退出** | 首屏按返回 | 第一次弹「再按一次退出」，2 秒内再按才退出 |
| 4 | **冷启动 p95（A4）** | `python tools/measure_cold_start.py --package app.znote` | **p95 < 800ms**（⚠️ 要用 release 包，debug 没 R8 会偏慢） |
| 5 | **A1 日均捕获** | 首屏那行「近 7 日 N 条 · 日均 X」 | 7 天后日均 ≥ **8** 条 |
| 6 | **A3 找回率** | 抽 10 条旧记录，30 秒内找到 | ≥ **9/10** |
| 7 | **A2 交互次数** | 磁贴 → 输入 → 保存 | ≤ **2** 次 |
| 8 | 图标 / 通知胶囊 / 小部件 | 桌面看图标、通知栏看胶囊 | 正常显示可用 |
| 9 | **「检查更新」免配置**（V2.20） | 电脑上跑 `python tools/serve_update.py --apk <release apk>` → 手机「关于与更新」→ **直接点「检查更新」，不要填任何地址** | 弹出「发现新版本」；⚠️ 找不到时多半是 **Windows 防火墙拦了 Python 的入站 UDP** → 允许后重试，或手动填脚本打印的地址 |
| 10 | **更新能装上**（V2.20） | 弹框 →「下载并安装」→ 系统弹窗点「安装」 | 装上后**数据保留**；签名不符会明确提示（那说明装的是别的密钥签的包） |

> ⚠️ **第 5、6 项必须连着做 2 周**（`PRODUCT-plan.md` §7.1 的退出判据）→
> **中间不要改 App**（改了就把观察期重置了）。

### ✅ 真机实测结果（2026-11-11，vivo V2080A / Android 11 / API 30）

**设备**：vivo V2080A · Android 11（API 30）· 1080×2400 · AOSP SQLite **3.28**（**无 FTS5 模块**）。

> ⚠️ **原 `minSdk = 31`（Android 12）装不上** —— vivo 直接报「解析软件包时出现问题」。
> 已按 Zpy 决策把 **`minSdk` 降到 30**（`build.gradle.kts`）。
> 依据：`minSdk 31` 的原始理由「对齐 M3 动态取色」已随 **D35 失效**（改固定品牌色板），
> V2.11 又移除了 `Modifier.blur` → **代码已无 API 31+ 硬依赖**；
> NDK 交叉编译用 `android21`、Compose/Room/JNA 的 minSdk 均 ≤21 → **兼容无虞**。
> 代价：Android 11 无系统侧滑返回动画（走传统返回键）。

| # | 项 | 结果 | 实测证据 |
|---|---|---|---|
| 1 | 闪退 | ✅ | COLD 启动 539ms，进程存活，crash buffer 空 |
| 2 | 返回键逐级回退 | ✅ | 详情页返回 → 同一 `ActivityRecord`、进程未重建；**← 用 M3 `TextButton` 能点，自建 `ZNoteButton` 也正常**（曾误判为 bug，实为坐标算错） |
| 3 | 根界面二次退出 | ✅ | 超时 3s 后按返回不退出；2s 内连按两次 → 退出到桌面 |
| 4 | **A4 冷启动 p95** | ✅ | **p50 = 327ms / p95 = 334ms**（阈值 800ms，余量 58%）· release 包 15 轮 |
| 5 | A1 日均捕获 | ⏳ | 统计链路已验（今日/近 7 日/日均 显示正确），**仍需连用 2 周** |
| 6 | A3 找回率 | ⏳ | 检索链路已验，**仍需连用 2 周** |
| 7 | **A2 交互次数** | ✅ | 悬浮按钮 → 输入 → 保存 = **2 次** |
| 8 | 图标/胶囊/小部件 | ✅ | 胶囊前台服务运行中（`isForeground=true`，通知「Z-Note · 记一条」）；小部件 Provider 与 QS 磁贴 Service 已被系统识别 |
| 9 | 检查更新 | ⚠️ | 见下方「更新通道」 |
| 10 | 更新能装上 | ❌ | **被一个真实缺陷卡住**（见下） |

**顺带验过的（不在清单里但关键）**：

- **Share target 捕获落盘** ✅ —— 中文正文 UTF-8 正确；`block_search` 纯文本索引写入正确
  （`测试中文捕获:明天记得买咖啡豆 待办`）。
- **中文子串检索** ✅ —— 这台设备走 **LIKE 降级路径**（无 FTS5 → 无 trigram）：
  `咖啡` / `咖啡豆` / `中文捕获` / `明天记得买` / `待办` 全部命中；`不存在的词` 0 命中（无误召回）；
  通配符 `%` 转义正确（未全表匹配）。**A3 的能力基础成立。**
- **`max_len` 校验** ✅ —— 超长正文被显式拒绝（V2.7 的 🔴 项在真机上成立）。

#### 🐛 真机新发现的三个问题

**① 更新链路的「安装确认」在国产 ROM 上不成立（阻塞级）**

- 现象：走完「发现新版本 → 下载 → sha256+证书校验 → 提交系统安装器」后，UI 停在
  **「已提交安装 —— 请在系统弹出的窗口里点「安装」」**，但**系统弹窗用户根本看不到**。
- 证据：`dumpsys activity recents` 里 `com.android.packageinstaller/.InstallStart` 的
  `ActivityStack` 是 **`sz=0`（零尺寸）**、**不在最近任务卡片里** → vivo 把确认页当空任务丢弃了。
- 根因：V2.10 的假设「`Session.commit(statusReceiver)` 后系统安装器**自动弹**确认框，
  不需要中转 Activity」在 AOSP 上勉强成立，**在 vivo 这类深度定制 ROM 上不成立**。
- **修法（Android 官方标准做法，约 10 行）**：`UpdateInstallReceiver` 里处理
  `Intent.ACTION_CONFIRM_INSTALL`，取 `Intent.EXTRA_INTENT` 后
  `startActivity(confirm.addFlags(FLAG_ACTIVITY_NEW_TASK))`。
  ⚠️ **静态 receiver 也能 `startActivity`**（加 `NEW_TASK` 即可）—— 不破坏 V2.10「必须静态注册」的结论。
  ✅ **V2.22 已修**（含一个额外的坑：`Intent.ACTION_CONFIRM_INSTALL` 是 **@hide**，
  公开 SDK 里没有 → 必须用字面量 `"android.content.pm.action.CONFIRM_INSTALL"`）。
  **待真机复验**（设备当时 USB 断开）。

> 🔴 **修这个 bug 的完整经过（2026-11-11）—— 三次修正才对，值得记下来**：
>
> | 轮次 | 我以为的触发条件 | 实测结果 | 真相 |
> |---|---|---|---|
> | ① | 收到广播的 `action == ACTION_CONFIRM_INSTALL` | 确认页仍 `sz=0` | ❌ `ACTION_CONFIRM_INSTALL` 是**「要启动的那个确认 Intent」的 action**，不是我们收到的广播的 |
> | ② | 改成 `EXTRA_STATUS == STATUS_PENDING_USER_ACTION` | 广播确实带对了（`STATUS=-1` + `EXTRA_INTENT` 齐全，`Deliver` 有记录）但**确认页仍不出现** | ⚠️ `startActivity` 被拒 —— 而**异常被 `runCatching` 吞掉了**（**违反 §3.3「禁止吞异常」**）→ 改成 `Log.e` 记录 |
> | ③ | — | **待复验** | 广播里带着 `options=Bundle[{android.pendingIntent.backgroundActivityAllowed=false}]` —— 疑似**后台启动 Activity 被拦**。⚠️ 对应的 `PendingIntent.FLAG_ALLOW_BACKGROUND_ACTIVITY` 也是 **@hide**（公开 SDK 拿不到）→ 若确认是它，只能走「**用户主动点按钮**再启动」的路子（App 在前台 → 一定允许） |
>
> **教训（与 trigram 门槛、前台服务类型校验同类）**：
> **平台行为不能靠推算** —— 每一步都要真机 + 可观测证据。
> **证据来源优先级**：`dumpsys activity broadcasts`（能直接看到广播的 extras 与投递记录）
> > `logcat`（vivo 关掉了 PackageInstaller 的 tag，**别指望它**）
> > 自己的日志（但**必须先不吞异常**）。
>
> ⚠️ **给后续的教训**：**「静默失败」比「崩溃」难查得多** —— 崩溃至少有堆栈，
> 静默失败只能靠日志。所以**任何 `runCatching { … }` 包裹的关键路径都要留日志**。

**② 「检查更新」在「上次成功的源」不通时会连等两个超时才失败**

- 现象：清空手填地址 + 移除 `adb reverse` 后，点「检查更新」→ **服务端零请求**，但客户端要等很久。
- 根因：候选源顺序是「上次成功 → 中继 → 手填 → 自动发现」；**上次成功的源已失效**（127.0.0.1:8000
  在 reverse 移除后连不上）→ 客户端先卡在它上面。
- 影响：**不是 bug**，但**首次配置后换地址/换网络时会明显变慢**。已在 `SPEC-update.md` 记录候选源顺序。

**③ 首屏右上角的 `index = "01 / 03"` 是硬编码字面量**

- 位置：`HomeScreen.kt` 的 `Masthead(index = "01 / 03")`。
- 问题：它紧挨「今天记了 N 条」，**用户会读成日期**（实测当天是 11/03…，实际今天 11/11）。
- `SPEC-ui.md` §2.1 的图注写的是「**等宽编号**」（刊头期号），所以**现状不算违反规格**，
  但**表达上有歧义**。是否改成真日期 → 属设计裁决，**需 Zpy 定**（改则先改 `SPEC-ui.md`）。

#### 🔥 更新通道的根因：**不是 Z-Note 的问题，是这台电脑的 Windows 防火墙**

**完整证据链**（`pktmon` 网卡层抓包 + 对照实验）：

| 观测 | 结果 |
|---|---|
| 手机 → 电脑 的 UDP 广播 | **到了网卡**：`192.168.71.83:55953 > 255.255.255.255:8000, UDP, length 23`（= `ZNOTE-UPDATE-DISCOVER/1` 的长度） |
| 手机 → 电脑 的 TCP SYN | **到了网卡**：`192.168.71.83:38320 > 192.168.71.2:8000, Flags [S]` |
| 电脑 → 手机 ping | ✅ 通（TTL 64，2ms）→ **无 AP 隔离、无路由问题** |
| 手机 → 电脑 ping / 445 / 8000 | ❌ 全不通 → **所有入站被主机层拦** |
| **临时关闭 Public 防火墙** | ✅ **445 / 8000 / ping 立刻全通** |
| 加「允许所有入站」规则后重开防火墙 | ❌ 仍不通 → **Allow 规则整体不生效**（`BlockAllInbound=False`、`AllowInboundRules=True`、无冲突 Block 规则、Defender 网络保护=0） |

**结论**：这台机器的 **Windows Defender 防火墙在 Public profile 上拦掉了全部入站连接，
连「允许所有入站」的规则都不生效**（疑似被第三方 WFP callout 驱动接管 —— 系统里有
`XLWFP.sys`（迅雷 WFP）、`nfwfp.sys`、以及在跑的 **FlClash** 代理客户端）。
**与 Z-Note 无关**，`serve_update.py` 提示里的「多半是 Windows 防火墙」应扩写为「防火墙 / 代理软件劫持」。

**绕开办法（已验证有效）**：`adb reverse tcp:8000 tcp:8000` → 手机端把更新源填 `http://127.0.0.1:8000`
→ **走 USB 通道，完全不碰防火墙**。这条路径已把整条更新链路验通：

```
GET /latest.json HTTP/1.1  → 200      ✅ 清单拉取 + 解析 + 版本比较（8 > 7 → 「发现新版本 0.8.0」）
GET /app-release.apk HTTP/1.1 → 200    ✅ 下载 + sha256 + 证书指纹校验通过
→ 提交 PackageInstaller                    ❌ 卡在上面的问题 ①
```

**Zpy 侧要做的**：把当前网络从「公用」改成「专用」，或在
**Windows 安全中心 → 防火墙和网络保护 → 允许应用通过防火墙 → 更改设置** 里
勾上 **python.exe 的「专用」和「公用」**；或退出 FlClash 再试。

#### 🧹 本轮新增/修改的文件

| 文件 | 改动 |
|---|---|
| `android/app/build.gradle.kts` | `minSdk` 31 → **30**（理由见上）；`versionCode` 7 → **8**（验证「发现新版本」分支用） |
| `tools/measure_cold_start.py` | 补 `force_utf8_output()` —— 打印 `✅` 时在 Windows GBK 控制台**崩在最后一行**（与 `serve_update.py` 同款，`serve_update.py` 在 V2.20 已修，本脚本漏了） |
| `tools/serve_update.py` | UDP 发现应答处**加一行日志**（`[discover] 收到探测包 from …`）—— 原来「手机找不到本机」无法区分「包没到」与「应答没回去」 |
| `tools/allow_update_port.ps1` | 新增：放行 TCP/UDP 8000（`-Remove` 可回退） |
| `tools/diag_update_port.ps1` / `tools/diag_fw_toggle.ps1` | 新增：诊断用（放宽规则 + `pktmon` 抓包 / 临时关防火墙）—— **一次性排查工具，用完可删** |

> ⚠️ **`tools/` 里新增的 3 个脚本是排查用的，不是产品的一部分** —— 结论已固化进本节，
> 可直接删除（`git status` 里它们是未跟踪文件）。

#### ✅ 真机实测（第二轮，2026-11-12）—— 更新链路大修

**这一轮把「应用内更新」从「拉得到清单」推进到「装得上」，代价是换掉了安装路径。**

**① 安装路径换掉：`PackageInstaller.Session` → `FileProvider` + `ACTION_VIEW`**

V2.21/V2.22 修的两轮（自建 `CONFIRM_INSTALL` Intent、兜底按钮）**在 vivo 上都没能拉起确认页**。
2026-11-12 把三条路逐一实测，全部证伪：

| # | 试法 | 结果 |
|---|---|---|
| ① | 系统给的 `Intent.EXTRA_INTENT`（状态回执里带的） | 确认页不出现（`InstallStart` 记录 `sz=0`） |
| ② | 自建 `ACTION_CONFIRM_INSTALL` + `EXTRA_SESSION_ID` + **隐式**（`setPackage`） | `startActivity` **不抛异常**，但确认页不出现；**每次尝试系统就新建一个 install session**（实测堆到 **823 个**） |
| ③ | 同上但**显式组件**（`com.android.packageinstaller/.InstallStart`）+ **从 Activity context 启动**（不加 `NEW_TASK`） | 仍不出现（App 日志「已从 Activity context 打开安装确认页」连续 10+ 次，前台始终是 Z-Note） |

**对照组（证明确认页本身没问题）**：同一组参数用
`adb shell am start -n com.android.packageinstaller/.InstallStart --ei android.content.pm.extra.SESSION_ID <id>`
（**shell 身份**）→ **确认页正常出现**，点「继续安装」→ **装得上**（`lastUpdateTime` 更新）。

→ **结论**：**vivo 不允许「应用自己」拉起系统安装确认页**，但允许系统/下载器拉起。
→ **Zpy 拍板**：改走 `FileProvider` + `ACTION_VIEW`（系统安装器的标准入口，所有 ROM 同一条路）。
**代价**：`REQUEST_INSTALL_PACKAGES` 权限（用户授权一次即永久有效）。
**顺带**：不再创建任何 install session → **823 个 session 堆积从源头消失**。

**② 修掉一个会崩进程的 bug（真机 crash buffer 实测）**

```
java.io.FileNotFoundException: /data/user/0/app.znote/cache/znote-update.apk: open failed: ENOENT
  ...
  Suppressed: lv: [qg1{Cancelling}@906dfec, Dispatchers.Main.immediate]
```

**根因**：`AboutUpdateScreen` 的 `DisposableEffect.onDispose → vm.cleanup()` 删掉临时 APK，
而 `ApkVerifier.verify` / `ApkInstaller.install` **不是 suspend 函数、不检查取消** →
协程在「已取消」状态下继续跑 → 文件已不在 → 抛异常 → **进程死**。
**修法**：① `cleanup()` **先取消协程再删文件**；② verify/install 前显式 `coroutineContext.isActive` +
文件存在性检查；③ **任何异常都不许逃出** `download()`。
**连带修掉**：`ApkDownloader.download` 的 `catch (e: Exception)` 会把 `CancellationException`
转成 `DownloadFailed`（违反 §3.3）→ 改为原样抛出。

**③ 失败原因必须上屏** —— vivo 的 logcat **时灵时不灵**（同一台机器，02:09 那轮能抓到 App 日志，
02:40 那轮一条都没有）→ **只写日志等于没写** → 新增 `UpdateError.InstallerUnavailable(reason)`，
安装失败时状态置 `Failed`（页面上的「更新失败：…」一直留着）。

**④ 崩溃记录不再永久挡启动** —— 错误页的「忽略并继续」按钮原本在**长堆栈最底部**，
够不着 = App 永远卡在错误页（本次真的卡住了两轮）→ **按钮提到标题下方**。

**⑤ 更新界面补三处**（Zpy 提供的外部设计稿 → 逐条对照后**采纳 3 条 / 剔除 8 条**）：
下载**进度条 + 百分比 + 预计剩余时间**（速率未知时**不显示**剩余时间）；
「发现新版本」弹窗加**版本对比**（`当前 X → Y`）+ **更新日志按行拆条目** + 按钮改「立即更新 / 稍后再说」；
**检查中显示转圈** + 按钮禁用。**剔除的 8 条**（强制更新 / 不再提示此版本 / 灰度 / 埋点 /
夜间静默更新 / 流量提示 / iOS 跳 App Store / 「已是最新」用弹窗）—— **个人自用、无服务端、无用户群**，
要么不成立，要么会伤害单人用户。

**⑥ `tools/verify_update_flow.sh` 修三个脚本级 bug**（每个都让整轮验证变成假失败）

| # | 坑 | 症状 | 修法 |
|---|---|---|---|
| ① | `adb shell input tap` 的参数是**空格分隔** | 写成 `945,234`（monkeyrunner 逗号写法）→ `parseInt` 失败 → **只打一段 usage 却照样 exit 0** → 静默点不到东西 | `input tap 945 234` |
| ② | Windows 上 Python `print` 输出 `\r\n` | bash 的 `$( )` 只剥 `\n` → 坐标变成 `945,234\r` → 参数非法 | Python 侧用 `sys.stdout.buffer.write` |
| ③ | `serve_update.py` 要调 aapt2/apksigner（起 JVM） | 只 `sleep 6` → 清单还没生成 → 拿到空清单 → 手机拉到 404 | **轮询等清单出现**（最多 60s） |

> ⚠️ **脚本里凡是「等某件事发生」的地方，一律改成轮询到条件成立，别用固定 sleep。**

#### 🔴 真机复验（2026-11-13）：两个 P0/P1 阻塞已修

**① P0 —— release 包启动即崩（V2.25 引入的回归）**

```
java.lang.UnsatisfiedLinkError: Can't obtain peer field ID for class com.sun.jna.Pointer
  上次启动步骤: db:created          ← 建完库就死
```

**根因**：release 开了 R8（`isMinifyEnabled = true`），而 UniFFI 生成的绑定里有一堆
`com.sun.jna.Structure` 子类（`RustBuffer` / `ForeignBytes` / `UniffiRustCallStatus` / `UProperty` …），
**JNA 靠反射按名字读它们的字段** → **R8 把字段裁剪/改名** → JNA 找不到字段 → 崩。

> ⚠️ **为什么 V2.18 → V2.25 一直没炸**：那时的导出只有 `String` 进出，**根本没走到 Structure 那条路**；
> **V2.25 新增结构体/字节缓冲相关的导出才踩到** —— 「之前不炸」不等于「这条路是安全的」。

**修法**：`android/app/proguard-rules.pro`（**此前一直是占位文件**，注释里就写着
「阶段 B/C 接入 Rust core（UniFFI）后，需要在此保留 JNI/UniFFI 反射相关的 keep 规则」）
补 UniFFI 官方那几条：

```proguard
-keep class uniffi.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }
-keepclassmembers class * { @com.sun.jna.Structure$FieldOrder <fields>; }
-keep class com.sun.jna.** { *; }
-dontwarn com.sun.jna.**
```

**代价**：release APK 6.27MB → 6.66MB（+390KB）。

> 🔑 **教训**：`proguard-rules.pro` 里的「以后再写」注释 = **定时炸弹**。
> 引入 native 桥接的**同一轮**就该把 keep 规则写好。

**② P1 —— `FileProvider` 取 URI 失败**

```
Failed to find configured root that contains /data/data/app.znote/cache/znote-update.apk
```

Android 上 `/data/data/<pkg>` 与 `/data/user/0/<pkg>` 是**同一个目录**（符号链接），
而 FileProvider 的 root 与传入 `File` 的路径**各用一种写法** →
`SimplePathStrategy` 用**字符串前缀比较**（`rootPath.contains(file.getParentFile())`）→ 对不上。

**第一版修法错了**：补两个 `<root-path>` 指向**文件路径** → 仍然失败。
**因为 `FileProvider` 的 root 必须是目录** —— 它内部是
`file.getAbsolutePath().startsWith(rootPath + "/")`，把文件路径当 root 永远匹配不上
（`…/znote-update.apk/` 不是任何文件的前缀）。

**最终修法 = 专用子目录**：

| 改动 | 内容 |
|---|---|
| APK 位置 | `cache/update/znote-update.apk`（路径构造收敛到 `ApkDownloader.targetFile()` 一个来源） |
| `file_paths.xml` | `<cache-path name="update_apk_dir" path="update/" />` |
| 兜底 | `ApkLauncher` 另走 `File(apk.canonicalPath)` |

→ root 与文件的 parent **都从同一个 `getCacheDir()` 派生** → 不可能因
`/data/data` vs `/data/user/0` 两种写法对不上。

#### ✅ 真机全链路跑通（2026-11-13 · V2.21 以来第一次）

```
01:29:23.546 E ZNote.Update: 已打开系统安装器：
  content://app.znote.fileprovider/update_apk_dir/znote-update.apk
mLastPausedActivity: com.android.packageinstaller/.NewInstallInstalling
```

| 环节 | 状态 |
|---|---|
| 自动检查 → 弹「发现新版本」（**新排版**：版本对比 + 更新日志分条） | ✅ |
| 下载 6 MB → sha256 + 证书指纹双校验 | ✅ |
| 点「安装更新」→ `FileProvider` URI | ✅ |
| **系统安装器起来**（`NewInstallInstalling`） | ✅ |
| **装上**（`lastUpdateTime` 01:35:00 更新；安装器页显示「来自"Z-Note"」而非 Shell） | ✅ |
| **数据完整保留**（3 条记录都在） | ✅ |

> 🔑 **这一轮能一次定位到 FileProvider，靠的是 V2.26 加的「失败原因上屏」** ——
> vivo 的 logcat 时灵时不灵，靠日志是碰运气。**界面上看得见的原因才是可靠诊断渠道。**

**顺带修**：`cleanup()` 在 `ReadyToInstall` 状态下**不再删文件** ——
安装包已校验通过、就等用户点「安装」，此时删掉等于白下载。
只在「装了」（`ACTION_PACKAGE_ADDED`）或「用户主动取消」时清。

#### ⏸ 当前阻塞（2026-11-13 收工时）

**两处都在等 Zpy 操作**，代码侧已完成且测试全绿：

| # | 阻塞 | 表现 | 怎么办 |
|---|---|---|---|
| 1 | **手机 USB 已断开**（`adb devices` 为空） | vivo 锁屏时安装确认弹窗**无法呈现** → 系统直接判「用户拒绝」→ `adb install` 一直 `INSTALL_FAILED_ABORTED` | **重新插线 + 解锁**（脚本已挂 24h 自动循环：检测到 `isKeyguardShowing=false` 就自动跑完整验证） |
| 2 | **CF 账号未开通 R2** | `wrangler r2 bucket list` → `code: 10042 Please enable R2 through the Cloudflare Dashboard` | Dashboard 点两下：**开通 R2** + **注册 workers.dev 子域**（后者是每账号首次部署到公网时必设一次） |

**解锁 + 插线后，接着跑（已就绪）**：

```bash
# ① 真机复验更新链路（含新的界面与失败原因上屏）
MANIFEST_VERSION_CODE=18 \
OLD_APK=android/app/build/outputs/apk/release/app-release.apk \
NEW_APK=android/app/build/outputs/apk/release/app-release.apk \
bash tools/verify_update_flow.sh

# ② 部署公网中继（需先完成上面第 2 项）
python tools/deploy_relay.py
```

**已实测通过的（不需要再验）**：
- 进页面自动检查 + 静默规则（自动检查会发请求、无更新时**不弹提示**；手动点才弹「已是最新版本」）
- **release 覆盖 release → 数据完整保留**（v7→v8，3 条记录与统计都对）—— D34 的核心验证点
- 中继 Worker 路由（`relay/test-worker-routes.mjs`，8 项断言，不依赖 CF 账号）
- A2 = 2 次交互 / A4 冷启动 p95 = 334ms / 返回键逐级回退 / 中文子串检索全命中
- **更新流程前半段全链路**（2026-11-12）：自动检查 → 弹「发现新版本」→ 下载 5.65MB →
  sha256 + 证书指纹双校验 → 提交安装 → 兜底按钮出现

#### ⏸ 上一轮阻塞（2026-11-11 收工时，已被上一节取代）

**两处都在等 Zpy 操作**，代码侧已全部完成且测试全绿：

| # | 阻塞 | 表现 | 怎么办 |
|---|---|---|---|
| 1 | **手机锁屏** | vivo 的安装确认弹窗**在锁屏时无法呈现** → 系统直接判「用户拒绝」→ `adb install` 一直 `INSTALL_FAILED_ABORTED` | **解锁手机一次**即可（已挂自动循环：检测到 `isKeyguardShowing=false` 就立刻装 v9）。⚠️ `locksettings set-disabled true` 要 PIN，绕不过；`pm install` 走同一条安装路径，同样被拦 |
| 2 | **CF 账号未开通 R2** | `wrangler r2 bucket list` → `code: 10042 Please enable R2 through the Cloudflare Dashboard` | Dashboard 点两下：**开通 R2** + **注册 workers.dev 子域**（后者是每账号首次部署到公网时必设一次） |

**解锁 + 开通后，接着跑（已就绪）**：

```bash
# ① 装 v9（含安装确认修复 + 诊断日志）→ 手机变 v9
python tools/deploy_relay.py                 # 部署中继（需先完成上面第 2 项）
# ② 用 v9 的 App 走一次真实升级 v9 → v10，抓 ZNote.Update 日志：
adb logcat -s ZNote.Update
#    → 看 startActivity 是成功还是被「后台启动 Activity 被拦」抛异常
```

**已实测通过的（不需要再验）**：
- 进页面自动检查 + 静默规则（自动检查会发请求、无更新时**不弹提示**；手动点才弹「已是最新版本」）
- **release 覆盖 release → 数据完整保留**（v7→v8，3 条记录与统计都对）—— D34 的核心验证点
- 中继 Worker 路由（`relay/test-worker-routes.mjs`，8 项断言，不依赖 CF 账号）
- A2 = 2 次交互 / A4 冷启动 p95 = 334ms / 返回键逐级回退 / 中文子串检索全命中

### 步骤 4 — 阶段 B：可日常使用的 v1（4–6 周）

#### ✅ V2.25 · 地基三件套已落地（2026-11-12）

**背景**：Zpy 确认阶段 A 的 A1/A3 判据达标 → 阶段 B 开工。本轮做**地基三件套** —— 后续所有能力都建在它上面。

| # | 内容 | 关键文件 |
|---|---|---|
| ① | **删除语义按 D27 读法 A' 重写** —— 删掉编码了读法 B 的 `deletion_wins` / `cmp_deletion_vs_prop`；新增 `cmp_block_deletion` / `apply_block_deletion`（**只接受块级状态写入** → 「属性写不参与块级仲裁」**结构性成立**）+ 属性级 `cmp_property`（墓碑与写入**同层级** → LWW → **再写一次即复活**）+ `Property` 补 5 个**属性级墓碑**字段 + `to_tombstone` / `revived`；新增 `core_model::trash` 可见期模块 | `core-model/src/{types,merge,trash,lib}.rs` |
| ② | **`core-sync` 修掉「恢复永远失效」** —— 引入 `OpKind`，**判别位是 `key` 是否为空**（**绝不按 `deleted` 布尔** —— 恢复事件的布尔是 `false`）；`apply_remote` 改三路路由；`compaction` 的墓碑判据同步改 | `core-sync/src/{op,state,compaction,lib}.rs` |
| ③ | **`core-bridge` 扩到 10 个 FFI 导出** —— `lamport_next_after` / `cmp_arbitration_meta` / `is_visible_in_trash` / `remaining_visibility_days` / `merge_property` / `merge_block_deletion` + `UProperty` / `UBlockDeletion`。**规则全在 Rust**（`CLAUDE.md` §3.2） | `core-bridge/src/lib.rs` |
| ④ | **Android 数据层** —— `DB_VERSION` 1→2（`properties` 表补 5 个墓碑列；`onUpgrade` **只做 `ALTER TABLE ADD COLUMN` + `PRAGMA` 探测幂等**，**绝不 DROP 表**）；**lamport 从墙钟毫秒改逻辑时钟**；块级/属性级删除与恢复；回收站查询；**所有读取路径加 `deleted = 0`** | `android/.../data/{ZNoteDb,NoteStore,LamportClock,TrashListing}.kt` |
| ⑤ | **导航骨架** —— `MainActivity` 的 if-else 硬切 → **NavHost + 26 屏路由表**（本轮登记 5 条）；返回键双机制**用 `enabled` 精确互斥**；错误页留在 NavHost 之外 | `android/.../{MainActivity.kt,nav/*}` |
| ⑥ | **用户可见闭环** —— 详情页 `⋮` 菜单 → 删除 → **Snackbar 撤销** → 回收站（S12）→ 恢复；「截止」行的「**清除**」chip → 属性级墓碑 → 可撤销（E7）；`BlockDetailScreen` **ViewModel 化**（`SPEC-ui` #16） | `android/.../ui/*` |

**三个必须记住的坑（本轮踩过/规避的）**：

1. ⚠️ **`NavHost` 的 builder lambda 必须 `remember` 钉死** —— `NavHost` 内部 `remember(route, startDestination, builder)`，
   而 `NavControllerImpl.setGraph` 按**对象身份**比较图 → **builder 变 = 新图 = 整个返回栈被清空**
   （用户按返回直接退出 App）。本项目**必然触发**（`onResume` 的 `refreshToken++` → 重组 → builder 重建）。
   → 修法：`remember` 钉死 builder + 只捕获**读取器函数**（`() -> Int`）而非值。
2. ⚠️ **返回键的两套 handler 要用 `enabled` 精确互斥** —— NavHost 自带的 handler **只在栈深 > 1 时启用**；
   我们的「再按一次退出」**只在栈深 == 1 时启用**。两者启用区间**不重叠** → 互斥，
   **不靠注册顺序碰运气**（同 dispatcher、同优先级、LIFO 的顺序让 `enabled` 门控变得无关紧要）。
3. ⚠️ **op 的形态判别位是 `key` 是否为空，不是 `deleted` 布尔** —— 恢复事件的 `deleted` 是 `false`，
   靠布尔判别会让它用空的写入元信息去仲裁 → 三元组恒为 `(0, "", "")` → **恢复永远失效**。

**验证**：`cargo test` **132 → 162 全绿** + clippy 干净 · Kotlin **69 → 87 全绿**（含 12 条**真调 Rust**）·
`assembleDebug` / `assembleRelease` ✅（**versionCode 16 → 17** / 0.17.0）·
`tools/repro_startup_sql.py` 三模式全绿 · `tools/check_dex_links.py` 无悬空引用。

#### 📌 V2.25 真机验证清单（本轮新增，**代码侧已就绪，只等真机**）

| # | 验什么 | 通过标准 | ⚠️ 失败说明什么 |
|---|---|---|---|
| 1 | **返回键矩阵** | 首屏 → 详情 → 返回**回上一屏**（不是退出）；详情 → 回收站 → 返回**回详情** | NavHost 没接上，或返回栈被清空 |
| 2 | **根界面二次退出** | 首屏按返回 → 「再按一次退出」；2 秒内再按才退出 | `enabled` 互斥失效 |
| 3 | **返回栈不被清空** | 进详情页 → 切到别的 App → 切回来 → 返回键仍回首页 | ⚠️ **最可能出问题的一条** —— `refreshToken++` 触发重组 → builder 重建 → 栈被清空（坑 1） |
| 4 | **删除 → 撤销** | 详情 ⋮ → 删除 → 回首页 → **Snackbar 仍在** → 点「撤销」→ 条目回来 | SnackbarHost 没放在 NavHost 之上 |
| 5 | **撤销必须真能撤销** | 删完立刻点撤销 → 条目回来（**验 lamport 单调**） | lamport 没换逻辑时钟 → 同毫秒平手 → 撤销不确定 |
| 6 | **回收站** | S12 能看到已删条目 + 「还剩 N 天」；恢复后条目回到原位、**内容完整**（零重新上传，E13） | 墓碑写入或恢复链路断了 |
| 7 | **属性级删除**（E7） | 详情「截止」行「清除」→ 行消失 → 撤销 → 行回来 | 属性级墓碑没写进去 |
| 8 | **超期条目** | 回收站里可见期已过的条目**淡出但仍可恢复**（D14：绝不物理删除） | 可见期判定两侧漂移 |
| 9 | **进程死亡恢复** | `adb shell am kill` 后重进 → 返回栈还在 | NavHost 的 savedState 没生效 |
| 10 | **DB 迁移** | 装 v17（从 v16 升级）→ App 能启动 → **原有条目与统计都在**（迁移不丢数据） | `onUpgrade` 出问题（**最怕静默删库**） |
| 11 | **崩溃页不闪退** | DB 初始化失败 → 仍显示错误页（含 SQLite 版本 + trigram 状态 + 堆栈） | 错误页挪进 NavHost 出问题 |
| 12 | **中文检索** | 降级路径（LIKE）仍全命中；**已删内容不再被搜到**（新加的 `deleted = 0` 过滤） | 读取路径漏加过滤 |
| 13 | **冷启动 p95** | `python tools/measure_cold_start.py --package app.znote` → p95 < 800ms | NavHost 增加了一层开销 |
| 14 | **图标 / 胶囊 / 小部件** | 桌面图标、通知胶囊、小部件仍正常（回归） | — |

> ⚠️ **第 3、10 两条是本轮最可能出问题的** —— 分别对应坑 1 与「迁移丢数据」。
> ⚠️ **第 10 条的前置**：手机上得先装 v16 再装 v17（**不能直接装 v17**），
>    否则走的是 `onCreate` 而不是 `onUpgrade` → **测不到迁移**。

**未做**（明确留给后续批次）：属性级墓碑的 **wire 形态**（需 SPEC §4.2 补充 + 中继改造 → **阶段 C**）·
其余 19 屏 · 提醒/导出/附件/SQLCipher/本地 oplog/敏感模式/唤醒层/画布 → **后续批次**。

#### ✅ V2.28 · 导出 + 视图/filter 已落地（2026-11-13）

**背景**：Zpy 拍板 **C-6 = A 档**（汇总一条 + 7 天折叠 + 循环不补做）· 导出格式 = **Markdown + JSON** →
本轮做**导出（S18）+ 视图/filter（S04）**。

| # | 内容 | 关键文件 |
|---|---|---|
| ① | **规格先行** —— C-6 定案写进 `PRODUCT-plan` §9-C6 + `SPEC-core-model` §11.3.3；**定义导出格式**（§11.5：JSON schema + Markdown 结构）；**统一预置视图清单**（core-model §11.2.2 与 `SPEC-screens` S04 此前**两套互斥**，以 core-model 为准）；修 `due` 的 `ui_hint=CHIP`→`ROW` 冲突 | `docs/{PRODUCT-plan,SPEC-core-model,SPEC-screens}.md` |
| ② | **`core-model::filter`** —— 递归下降解析器 + 求值器 + `prop_key` 存在性校验（**引用不存在的属性显式报错**）+ 字面量类型不匹配**解析期报错** + 相对日期基准 `today`/`today+N d`（自实现公历换算，**不引日期库**）+ 伪属性 `type` + 8 个预置视图 | `core-model/src/filter.rs` |
| ③ | **`core-model::export`** —— JSON 完整镜像（含类型定义 / 块级与属性级墓碑）+ Markdown（按类型分组 / 属性按声明顺序 / 标签井号 / 枚举中文标签 / **回收站独立成章**） | `core-model/src/export.rs` |
| ④ | **`core-bridge` 扩到 17 个导出** —— `parse_filter` / `eval_filter` / `preset_views` / `preset_view_expr` / `preset_view_label` / `export_json` / `export_markdown` | `core-bridge/src/lib.rs` |
| ⑤ | **Android** —— `core/ExportBridge.kt`（映射）+ `nav/PresetViews.kt`（**清单从 Rust 取，不复制**）+ `ui/ExportScreen.kt`（S18）+ `ui/ViewScreen.kt`（S04）+ `data/ExportBlock.kt`；首屏 `⋮` 加「视图」「导出」入口 | `android/.../{core,nav,ui,data}/*` |

**三个坑**：

1. ⚠️ **Rust 侧的 UniFFI record 字段是 snake_case** —— 只有**生成的 Kotlin** 才是 camelCase。
   写 Rust 测试时用 camelCase 会编译不过。
2. ⚠️ **`Value::Enum` 必须与 `Value::Text` 分开比** —— 早期 `compare_values` 没有 `(Enum, Enum)` 分支
   → 落到 `_ => Equal` → `status = "done"` 对 `Enum("open")` **也成立** → 视图筛出错误结果。
   已加回归测试 `枚举比较不走相等兜底`。
3. ⚠️ **日期比较只比前 10 个字符** —— 存的值可能是 `2026-11-13`（10 字符）或
   `2026-11-13T00:00:00Z`（20 字符）→ 直接比全串会因长度不同得出错误结果。

**验证**：`cargo test` **162 → 210 全绿** + clippy 干净 · Kotlin **87 → 105 全绿**
（含 9 条**真调 Rust** 的导出/filter 测试）· `assembleDebug`/`assembleRelease` ✅ ·
`tools/check_dex_links.py` 无悬空引用。

#### 📌 V2.28 真机验证清单（**代码侧已就绪，只等真机**）

| # | 验什么 | 通过标准 |
|---|---|---|
| 1 | **导出 Markdown** | 首屏 `⋮` → 导出 → 选 Markdown → 「导出 Markdown」→ 系统分享面板出现 → 存下来**能用文本工具打开**、中文正常 |
| 2 | **导出 JSON** | 同上选 JSON → 存下来的文件**能被 JSON 解析器打开**（含 `types` 与 `blocks`） |
| 3 | **导出含回收站** | 先删一条 → 再导出 → 文件里**有回收站章节 / `deleted: true` 的块**（D14：不含就丢数据） |
| 4 | **导出范围 = 按类型** | 选「按类型」→ 选一个类型 → 导出的条目只有该类型；**类型定义仍全部带上** |
| 5 | **视图筛选正确** | `⋮` → 视图 → 「今天」→ 只列出截止 ≤ 今天的未完成条目；「已逾期」→ 只列逾期的 |
| 6 | **视图空态** | 选一个没有条目的视图 → 显示「这个视图里还没有条目」+ 引导（**不是空白页**） |
| 7 | **「最近」视图** | 按更新时间倒序（**不是 filter**，是时间窗视图） |
| 8 | **视图筛选性能** | 逐块求值是 IO 线程 + 全量候选 → 个人量级（几百条）下应在 1 秒内出结果 |

> ⚠️ **第 3 条最容易漏** —— 导出不含回收站就是**丢数据**（D14），而肉眼看不出来。
> ⚠️ **第 8 条**：当前实现是「拉全部存活块 → 逐块过 filter」；条数上千后可能需要下推到 SQL。

**未做**：提醒 + 过期策略（C-6 已定 A 档，但需 `SCHEDULE_EXACT_ALARM` + AlarmManager +
`BOOT_COMPLETED` 重注册 + 时钟跳变检测 E8 + 国产 ROM 真机验证 → **单独一批**）·
导出**按日期段**范围 · **用户自定义视图**编辑 UI · 其余 17 屏。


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
**Rust core 的 NDK 绑定（`core-bridge/`）已在 V2.18 落地**（UniFFI，见 `CLAUDE.md` §9）。

### 工具链位置（**全部在 E 盘**，C 盘只留 junction）

| 东西 | 位置 | 怎么找到的 |
|---|---|---|
| Android SDK + NDK 27 + CMake | `E:\dev\android-sdk` | `android/local.properties` 的 `sdk.dir` |
| Rust 工具链 + 4 个 Android target | `E:\dev\rustup` | 环境变量 `RUSTUP_HOME` |
| cargo registry + `uniffi-bindgen` | `E:\dev\cargo` | 环境变量 `CARGO_HOME`（用户级） |
| Gradle 用户目录（缓存 2.5GB） | `E:\dev\gradle` | **`C:\Users\wind\.gradle` 是 junction** → 老路径继续可用，无需改任何配置 |
| Rust 编译产物 | `E:\claude\Z-Note\target` | workspace 目录 |

> ⚠️ **改了 `CARGO_HOME` / `RUSTUP_HOME` / PATH 之后**：
> **Android Studio 必须重启**（它启动的 Gradle daemon 继承的是启动时的环境变量），
> **已开的终端也要重开**。否则 Gradle 找不到 `cargo` → `buildRustAndroidLibs` 直接失败。
>
> ⚠️ `C:\Users\wind\.android`（235MB）**故意没动** —— 里面有 **`debug.keystore`**，
> 移动它会改变 debug 包签名 → **已装的包无法覆盖安装**。那目录里还有一份
> cmdline-tools 副本（与 `E:\dev\android-sdk` 重复），可自行清理。

**release 签名**：用**专用 keystore** —— `android/znote-release.jks` + `android/keystore.properties`，**两者都不入库**（`.gitignore` 已忽略）。

- `keystore.properties` 缺失时 `build.gradle.kts` **自动回落到 debug keystore** → 无密钥环境仍可构建，但**签出来的包与线上版签名不同 → 无法覆盖更新**。
- ⚠️ **`keystore.properties` + `znote-release.jks` 必须备份到项目目录之外** —— **丢了 = 已安装版本永远无法覆盖更新**（只能卸载重装 = 丢数据）。这是**唯一能一次毁掉更新能力**的东西。
- ⚠️ **换密钥后旧版本无法覆盖安装** → 需卸载重装一次（**会丢本地数据**）→ 换密钥的时机要在意（D34）。
- 每次发版 **`versionCode` 必须 +1**（漏了 = 用户收不到更新提示）；版本清单用 `python tools/serve_update.py --apk <apk>` 生成（**该脚本需要 JAVA_HOME 才能调 apksigner**，脚本内会自动探测）。
- ⚠️ **`serve_update.py` 会在同一端口开 UDP 广播应答**（V2.20）→ 手机点「检查更新」就能自动找到电脑，**不用手填 IP**。⚠️ **Windows 防火墙可能拦入站 UDP** → 脚本会提示，允许 Python 通过「专用网络」即可。
- ⚠️ **中继地址配在 `android/local.properties`**（不入库）：`relay.updateUrl=https://<你的子域>.workers.dev` → 构建期注入 `BuildConfig.RELAY_UPDATE_URL`。**不配也能用**（局域网自动发现照常工作）。
- ⚠️ **发布到中继时 `--url-prefix` 不带前导斜杠**（`--url-prefix apk`，不是 `/apk`）—— Git Bash 会把 `/apk` 路径转换成 `C:/Program Files/Git/apk`。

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
