# 竞品调研与借鉴清单（RESEARCH-competitors）

> 数据来自 2026-11-04 的实际抓取（GitHub README / 官网文档 / 帮助中心）。查不到的一律标「未查到」，未做凭记忆的补充。
> 标注含义：**[必抄]** 直接对应本项目某个明确需求 · **[可抄]** 值得借鉴 · **[别抄]** 同类产品的坑，明确规避。
>
> ⚠️ **§1–§7 为一手抓取；§9 为二手来源**（一份外部 PRD 的竞品对比章节，2026-11-11 补入）——
> **未经一手核验**，引用前应自行复核。其结论只用于「差异化论证」，不作为功能取舍的唯一依据。

---

## 0. 一句话结论

这个赛道的产品**几乎全部在"功能堆砌"和"扔给用户裁决"之间摇摆**。真正值得抄的三件事：

1. **分类结果必须在写入前可编辑**（TickTick）——防「分类黑洞」
2. **冲突必须可见**（Bear）——不能静默覆盖
3. **类型/字段是数据不是代码**（Anytype / Capacities / Tana）——「改一处设计其他设备同步」的实现基础

而**端到端加密 + 手机优先 + 自动整理放在打开时**这个组合，市场上没找到同类。这既是机会也是风险（无人验证过的路径）。

---

## 1. 笔记 + 待办融合

| 来源 | 借鉴点 | 标记 |
|---|---|---|
| **TickTick** | 收集箱即 inbox（`projectId` 缺省即 inbox）；8 个固定 Smart Lists（All/Today/Tomorrow/Next 7 Days/Assigned to Me/Won't Do/Completed/Inbox）可显隐 | [可抄] |
| **TickTick** | **Smart Recognition**：文本内识别日期（"Meeting at 9 tomorrow"），识别结果在输入框**高亮**，按 Delete 即取消；分类是**写入前的可编辑草稿，不阻塞落盘**；可在设置整体关闭 | **[必抄]** ← 直接对应 D17「分类可见性优先于准确率」 |
| **TickTick** | 数据模型：`Task{title, content, desc, dueDate, startDate, timeZone, priority(0/1/3/5), status(0/2), items[], reminders[]}`；reminder 用 ISO8601 时长；repeat 用 `RRULE:FREQ=DAILY;INTERVAL=1`；`Project.kind ∈ {TASK, NOTE}` | [可抄] |
| **Todoist** | filter 是声明式查询：`& \| ! %label #Project /Section date before: May 5 deadline: today p1..p4 assigned to: me recurring`。**注意其限制：filter 读不到 comment 文本 → 分类维度必须显式建模，不能靠正文** | [可抄] |
| **Tana** | supertag = 类型模板；每行=node，每列=field；Content template 含 Fields / Pinned fields / Optional fields / Search nodes | [可抄] ← 与本项目 `type_def` 同构 |
| **Anytype** | Object = Type + Property + Link，内置 Task 类型，属性即字段 | [可抄] |
| **Capacities** | 「待办」是 `structureId=RootTask` 的普通对象，与 `RootDailyNote` 同级；全 UUID | [可抄] |
| **Notion** | `@remind next Thursday 4pm` 语法简单，但官方 FAQ 明确**循环提醒不支持** | [别抄] |
| **Mem** | 后台自动关联「人/项目/决策/优先级」，条目可见但**归因不透明** | **[别抄]** ← 分类黑洞的典型 |

---

## 2. 本地优先同步（对本项目最关键）

| 来源 | 借鉴点 | 标记 |
|---|---|---|
| **yaos**（`kavinsood/yaos`，1072★） | **架构几乎与本项目同构**：Obsidian 插件 + Cloudflare Worker，Yjs + Durable Object + SQLite。全链路自建 | **[必抄]** ← 现成参考实现，优先读它的源码 |
| yaos | 1 vault = 1 DO room = 1 Y.Doc；持久化 = checkpoint + journal，**journal > 50 条或 1MB 触发压缩**，SHA-256 校验 | [可抄] ← 本项目用状态表，天然无膨胀；但历史表可借 |
| yaos | **receipt 语义**：只表示「服务端已存」，**不代表他端已收**；不提供 pending 计数，断言语义直接写进 UI | **[必抄]** ← 直接对应「accepted / rejected」反馈设计 |
| yaos | **写入归属判定**：写磁盘前记录内容指纹，只有观测内容匹配指纹才抑制事件；**TTL 抑制会把延迟事件误判为外部编辑**；**删除是弱证据** | [必抄]（若将来做文件导出） |
| yaos | **schema 版本准入**：客户端与服务端同一版本，不匹配直接 `update_required`，不支持混合 schema 写入；换 epoch 重新 baseline | **[必抄]** ← D15 已采用 |
| yaos | tombstone + **宽限期**防旧设备复活 | [别抄] ← 本项目用「墓碑永不清理」，更强且更简单（D14） |
| **obsidian-livesync**（12.9k★） | CouchDB/对象存储；分块 + 元数据；简单冲突自动合并；E2EE | [可抄] |
| **Logseq DB 版 / logseq-selfhost** | 自建服务器地址在 Settings>Advanced；sync-worker 用 Wrangler 本地跑 D1/DO/R2，Cognito JWT，暴露 `/mcp`、`/openapi.json`、`/api-docs` | [可抄] ← 中继的 API 文档化做法 |
| **Obsidian Sync**（闭源参考） | E2EE(默认)/standard 双模式、AES-256-GCM + scrypt + 盐；**Sync history 侧栏**本质是「编辑历史」 | [可抄] |
| **Joplin** | 驱动抽象（read/write/delete/list）；冲突不是覆盖，而是丢进名为 **Conflict** 的笔记本让用户裁决；E2EE 用 Master Key；`joplin sync` 可进 cron | [别抄] ← 冲突副本会积压成垃圾箱；本项目用字段级合并 + 历史（D12） |
| **SilverBullet** | offline-first；全量同步约 20s、当前文件 2-3s；同文件同时改 → 服务端安全合并，否则「editor 内可解决冲突」 | [可抄] |
| **Remnote 官方 Turso+Workers sync template** | **未查到**（GitHub 代码搜索、remnoteio 组织全部 16 个仓库、help.remnote.com 全站 sitemap、Wayback CDX 均无；remnote.io/remnote 等 404）。早期记忆有误，已弃用 | — |
| **Remnote**（可验证的部分） | 官方本地 MCP Server（Settings>Desktop App，可开只读，请求不过 RemNote 服务器） | [可抄] ← 本项目「AI 只在本地/设备侧改数据」的可比做法 |
| **Zotero** | 元数据同步与附件同步**分离**，附件不入元数据通道；冲突弹选择框让用户选；官方明确把数据目录放网盘「extremely likely to corrupt」 | [可抄] ← 附件走 R2 独立通道 |

### 三套同步架构备选（调研时的横向对比）

| | A. 文件优先 | **B. 服务端 CRDT + 轻客户端** | C. 服务端集中式条目库 |
|---|---|---|---|
| 做法 | 数据=Markdown，git merge / 时间戳 | 客户端 Y.Doc，服务端 DO+SQLite，附件 R2 | 客户端只存条目+版本 |
| 复杂度 | 低 | 高 | 中 |
| 移动端体验 | 差（iOS 文件 App + 后台受限） | 好（只当编辑器） | 好（纯 API） |
| 冲突率 | 中（副本冲突） | ≈0（合并） | 低但需人工裁决 |
| 运维 | ≈0 | 中（CF 免费额度内） | 中 |

**调研当时推荐 B**，理由是"文件必须是唯一 UI 真相"。**但本项目不采用 B**：Z-Note 的真相来源本来就是数据库（不是 Markdown 文件），"CRDT 与磁盘双向镜像的归属判定"这个 B 的最大复杂度来源在本场景**不存在**。→ 改为「**服务端 per-field LWW 仲裁（Profile A）+ 客户端字段级合并**」，见 `SPEC-core-model.md` §4.4。

---

## 3. 自动分类 / 自动整理

| 来源 | 借鉴点 | 标记 |
|---|---|---|
| **TickTick** | 识别结果高亮 + Delete 取消（见 §1） | **[必抄]** |
| **Granola** | 左侧「My notes」右侧「Enhanced」——**人工输入与 AI 增强并列显示而不是互相覆盖**；结束产出 notes/actions/follow-ups | **[必抄]** ← 与 D7「打开时整理 + 当场可改」同构 |
| **Obsidian Tasks / Dataview** | 分类结果 = **一条可读的查询**，不是黑盒标签（`due before tomorrow` / `sort by due reverse`）；甚至能反过来问「你怎么理解这条查询」 | [可抄] ← 分类界面应该长成可编辑规则 |
| **Obsidian Properties** | 属性类型由**属性名全局绑定**（同名属性全库同类型）；不支持嵌套与批量编辑 | [可抄] ← 属性级定义优于嵌套 schema |
| **Logseq 属性** | 类型自动探测 Number/Date/Checkbox/Url/Node/Text，冲突时取更宽松的 Text | [可抄] |
| **agent-remnote** | 「**Never modify remnote.db directly**」；所有写走 operation queue → WebSocket → 官方插件执行器；Automation Bridge = AI agent → MCP → WS → 插件，带版本兼容检查 | **[必抄]** ← 对应本项目「AI 只能通过 core 写、不能直接改库」 |
| **Remnote** | 属性值非法时**高亮为潜在错误**（非数字标红） | [可抄] |

---

## 4. 定时任务 / 提醒

| 来源 | 借鉴点 | 标记 |
|---|---|---|
| **Android WorkManager** | 周期任务**最小 15 分钟**；flexInterval 可把执行收窄到周期末段；constraints（NetworkType/BatteryNotLow/RequiresCharging/DeviceIdle/StorageNotLow）全满足才跑，运行中被打破会中断并重排；重试 `Result.retry()`，backoff 默认 EXPONENTIAL 30s；**expedited 有配额**，超额策略 DROP/RUN_AS_NON_EXPEDITED | **[必抄]** ← 实证「手机端准时不可保证」，支撑 D8 |
| **Home Assistant** | triggers/conditions/actions 三段式；`mode ∈ {single(默认), restart, queued, parallel}`；`max` 默认 10（queued/parallel 生效）；`max_exceeded ∈ {warning, silent}` | [可抄] ← 定时配方该抄的语义（D8 里的「上一轮没跑完怎么办」） |
| **OpenAI ChatGPT Scheduled** | 一/周期任务 + 事件触发任务；活动任务上限 Free/Go 3、Plus 5、Business/Edu 10、Pro/Enterprise 15；Free 每天最多一次且只能用 morning/afternoon/night 模糊时段；需审批的动作会让任务 paused | [可抄] ← 连 OpenAI 都在限制定时额度，说明资源成本真实 |
| **IFTTT** | Applet = trigger + query + action；service 的 API 端点与 trigger/query/action 一一对应 | [可抄] |
| **服务端 vs 客户端分工** | 桌面可做客户端定时（cron + `joplin sync`），移动端只做唤醒与拉取 | [可抄] |

---

## 5. 移动端 / 桌面端互通

| 来源 | 借鉴点 | 标记 |
|---|---|---|
| **Bear** | **冲突版本全部搬到 Note List 最顶部**（置顶之上）、标题旁冲突图标、相关笔记之间画连线、用户可在两版本间搬内容再删多余版本；成因写得很直白：「离线 iPhone 回来时与在线设备同改一条」 | **[必抄]** ← 冲突可见性的范式 |
| **Bear** | 同步底座是 CloudKit 而非 iCloud 文件；Web 版用同一 iCloud 凭据登录 | [可抄] |
| **Zotero** | 冲突弹选择界面让用户选保留哪个版本 | [可抄] |
| **Obsidian 移动端** | 只给 Sync history 下拉（移动版不是完整客户端）；但桌面 **Headless Sync CLI** 让 agent/CI 也能读写同一 vault | [可抄] ← 对应本项目 `core-cli` 作为桌面入口 |
| **Capacities** | 用 API 把「手机产出的对象」变成可脚本写入的结构化数据（`GET /object`、`GET /objects/structure`、`GET /space/structures`） | [可抄] |
| **Dropbox/OneDrive + Obsidian** | 多端同时编辑必然产生副本冲突 | **[别抄]** |
| **Granola / Otter / Mem / Readwise** | 见 §6 | [可抄] |

---

## 6. 语音速记

| 来源 | 借鉴点 | 标记 |
|---|---|---|
| **Granola** | 后台转写且**不进会**（no bot）；产出 notes/actions/follow-ups；MCP Connector 把笔记喂给外部 agent | [可抄] |
| **Otter** | Meeting Bot API / Desktop Recording SDK（Mac+Windows）/ Mobile Recording SDK 三档分离；「Automate the action items」把行动项外发 | [可抄] |
| **Mem** | **Push-to-Remember** 全局快捷键（Mac/Win）语音倾倒「说一次就行」；后台关联人物/项目/决策，但条目保持**可见可改** | [可抄] |
| **Readwise Reader** | local-first；highlight 即时入库 → Daily Review 间隔重复；可导出到 Obsidian/Notion/Logseq/Evernote | [可抄] |
| **Recall.ai** | 只是会议 API（转录/录制/参会者），没有知识库与实体关联 | **[别抄]** ← 别当笔记产品参考 |

---

## 7. Agent 桌面工作台类（为「打开时批量整理」与遥控交互提供参照）

| 来源 | 借鉴点 | 标记 |
|---|---|---|
| **agentbox** | **收件箱式 UX**：每任务独立 agent + worktree + 分支，「回信给 Agent」，E 键接受 / 数字键选项 | **[必抄]** ← 降低整理时的操作成本 |
| **Craft Agents** | Inbox 多会话模型替代项目树；状态 Todo → In Progress → **Needs Review** → Done；`@source`/`@skill` 唤起；权限三档 Explore(只读)/Ask to Edit(默认)/Auto，`SHIFT+TAB` 循环 | [可抄] |
| **Craft Agents** | source 类型统一 MCP / REST API / 本地 FS / 数据库；凭据 AES-256-GCM 本地加密 | [可抄] |
| **Goose** | **Recipe 声明式**：`parameters`（含 `user_prompt`）、`activities`（桌面端可点气泡）、`response.json_schema` 校验最终输出、`retry.checks` + `on_failure`、`sub_recipes`（独立上下文隔离，默认并行） | [可抄] ← 定时任务配方结构 |
| **Goose** | 工具权限按 extension→tool 三档；官方建议**启用工具少于 25 个**以保准确率 | [可抄] |
| **Goose** | retry 用 shell 检查 + **重置消息历史重跑**（隐藏副作用）；`sub_recipes` 隐式注入 `summon` 扩展 | **[别抄]** |
| **Happy** | CLI → **常驻 daemon**（持锁、注册机器、开 `127.0.0.1` 控制服务）→ relay → 手机推送；**客户端端到端加密**（AES-256-GCM / NaCl secretbox），服务端对内容全盲；会话协议仅 9 种事件，envelope 带 `subagent` 支持嵌套 | [可抄] ← 事件信封 + 本机 daemon 代理模型 |
| **Happy** | 沙箱开启则强制 `bypassPermissions` | **[别抄]** ← 安全开关与放权方向反了 |
| **Happy** | relay 托管 + JWT 账号体系 | [别抄] ← 违背本地优先（除非自持最小中继） |
| **Vibe Kanban** | 工作区四栏 + Context 三视图（Changes/Logs/Preview）+ Details（Git/Terminal/Notes）+ 浮动 context bar + Cmd+K；侧栏三态 Running/Idle/**Needs Attention**；「issue 描述 = agent 收到的 prompt」 | [可抄] ← **Needs Attention** 三态适合手机端聚合 |
| **Vibe Kanban** | Cloud 多租户/组织/成员体系；agent profile 预置 `dangerously_skip_permissions` 档位 | **[别抄]** |
| **Vibe Kanban** | 用浏览器 xterm.js 替代真实终端 | [别抄]（本项目保留真实终端） |
| **Zed Agent Panel / Claude Code VS Code 扩展** | Zed 的 Threads 侧栏 + Review Changes 多 buffer 逐块接受/拒绝；VS Code 扩展的逐行 diff 审阅 + checkpoint/rewind/fork | [可抄] ← 历史与 fork 能力值得后续补 |

---

## 8. 明确规避的坑（汇总）

1. 黑盒自动整理（Mem 式归因不透明）→ 分类结果必须写入前可见可撤
2. 冲突副本 + 「Conflict 笔记本」式用户裁决 → 字段级合并 + 历史保留
3. 依赖第三方网盘的文件同步 → 必然产生副本冲突
4. 沙箱开启即绕过权限 → 安全开关与放权方向不能反
5. 「开云端 AI 就把库交出去」→ 明文出设备只有两个窗口：A 档后台自动（**恒为单条**）+ B 档用户主动（当场勾选 ≤10 条 + 逐次确认），且都可一键关闭
6. 混合 schema 并存 → 版本准入，不兼容就拒绝写入
7. TTL 抑制判断「是否用户编辑」→ 会误判延迟事件
8. 把「手机后台准时执行」写进承诺 → Android 15min 下限 + iOS 系统决定
9. 功能宫格首页 → 首屏应是工作区，不是功能列表
10. **半 iOS 半 Android 的视觉拼贴** → 界面像 iOS、系统行为像 Android，**两边都不认**；视觉要么跟平台、要么**自成一套**（D35），不做拼贴
11. **把「冲突裁决」做成弹窗推给用户** → 本项目的冲突是机器可判定的（D23）；弹窗在 T3 下**本身可被中继伪造**（`PRODUCT-plan.md` §10.2 裁决 1）
12. **给某一类内容新建独立数据模型**（如「任务表」） → 差异必须落在 `type_def`（D31）；新建模型 = 架构分叉（`SPEC-editor.md` §3.6）

---

## 9. 任务类竞品的移动端短板（2026-11-11 补充）

> **补充来源**：一份外部 PRD（2026-11-11）的竞品对比章节。
> 本文件此前侧重**笔记类**竞品与**同步架构**，`§1` 虽有 TickTick / Todoist 的数据模型，
> 但**没有回答「任务 App 在移动端到底缺什么」** —— 而这正是 Z-Note 差异化主张的立足点。
>
> ⚠️ **本节是二手来源，未经一手抓取核验**（与 §1–§7 不同）。下表的「移动端短板」是**待验证的判断**，
> 不是已证事实 —— 用作差异化论证可以，用作决策依据前应自行复核。

### 9.1 对照表

| 竞品 | 强在哪 | 移动端短板 | Z-Note 的落点 |
|---|---|---|---|
| **滴答清单 TickTick** | 定时提醒 / 重复任务成熟；Smart Lists（见 §1）；优先级 / 预估时长的字段设计可直接抄 | **笔记能力弱** —— 任务与原始素材割裂；记下来的思考无处安放 | **任务与笔记同源**（D18 统一块模型）：一条捕获既能是笔记也能是任务，只差属性 |
| **番茄 ToDo** | 专注计时 + 极简清单 | **无知识沉淀** —— 做完就消失；不记「为什么做这件事」 | 任务背后挂**原始素材**（`Ref`），复盘时能回溯当时的思考 |
| **印象笔记 Evernote** | 素材收纳强；**OCR 成熟**（值得抄的技术点） | 臃肿、启动慢、任务体系薄弱 | **端侧 OCR 优先**（零明文出设备）+ 轻量本地库（冷启动 p95 < 800ms） |
| **Notion 移动端** | 数据库强大，可搭任务表 | 移动端操作繁琐、卡顿；**碎片记录体验差** | 捕获走系统级入口（6 个），**不要求在 App 内做决策**（P1） |
| **Obsidian 移动端** | 双链知识库强 | 移动端交互重；任务体系弱；上手门槛高 | v1 只做标签 + 视图，**关联推迟到阶段 D**（§1 的 Tana/Anytype 同构思路） |
| **系统备忘录**（Apple Notes / 安卓自带） | 启动快、原生体验、记录稳定 | 任务能力弱；笔记难转任务；多模态管理差 | 笔记一键提取任务 + 每日计划看板（**但视觉不自成一套**，见 §8 第 10 条） |

### 9.2 三个可攻击的短板（差异化论证）

| # | 行业通病 | Z-Note 的反制 | 落点 |
|---|---|---|---|
| **1** | **笔记与任务是两个独立模块，只做简单跳转** | **原生双向绑定** —— 同一个 `Ref` 的两端（`SPEC-editor.md` §3.6），不是「点一下跳过去」 | `SPEC-editor.md` §3.6 |
| **2** | 移动端笔记 App 臃肿，碎片记录效率低 | **捕获优先**（P1）· 6 个系统级入口 · 冷启动 p95 < 800ms | `PRODUCT-plan.md` §4.0 P0 |
| **3** | 纯任务 App 缺原始素材记录，**保存不了任务背后的思考** | 任务块挂 `Ref` 指向素材；复盘能回溯 | `SPEC-screens.md` S03 |

> **诚实边界（不得夸大）**：第 1 条是**结构性优势**（架构层已经做到）。
> 它原本**只存在于规格里、缺席于产品里**（`PRODUCT-plan.md` §1.1 原判「后端优势，用户第一周感觉不到」）。
> **2026-11-11 已修**：S03 的「计划 / 队列」双页签补上了承载它的界面 ——
> 把它变成**可感知的差异**，靠的是这一屏，而不是再写一套模型。
> 定位层面的动作见 `PRODUCT-plan.md` §9-**C-9**（✅ 已定**方案 A**：痛点清单不动，只改表述 + §1.4 点名）。

### 9.3 「AI 只做候选」这条原则的外部佐证

Granola（§3 已抄）的做法是**人工输入与 AI 增强并列显示**、产出 notes / actions / follow-ups；
TickTick 的 Smart Recognition 是**写入前的可编辑草稿，不阻塞落盘**。
两者共同印证：**AI 结果必须与原始记录分开陈列，且用户可改** —— 与本项目
「AI 属性虚线淡色 + 转正/撤销」（`SPEC-editor.md` §4.2）同构。

> ⚠️ **但要注意区别**：AI **分类**走「静默生效 + 一键撤销」（`PRODUCT-plan.md` §5.2），
> AI **创建任务**走「逐条确认」（§4.2 转正语义）；而 **D32 的「逐次确认」是第三件事** ——
> 那是**明文出设备的授权**。三者常被混为一谈，**不是同一件事**。
