# 阶段 A 过程记录（归档）

> 本文件原为 `docs/HANDOFF.md` §3（步骤 0–3）。2026-11-14 归档。
> 归档原因：其中的进度判断停在阶段 A，与当前状态（阶段 B）冲突，会误导接手者。
> **技术教训仍有价值**（trigram 平台门槛 / 前台服务类型校验 / 签名与备份恢复 / 捕获入口四根因），故保留原文。
> 当前状态请看 `CLAUDE.md` §8 与 `docs/HANDOFF.md`。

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

**权威规格：[`SPEC-core-crypto.md`](../SPEC-core-crypto.md)（v1.1）。**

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

