# Z-Note

> **你一个人的私人信息管家**：随手丢进来的零碎，它替你收拾好。本地优先 · 端到端加密 · 开源 · 单机（定位 v2 · [`docs/DIRECTION-v2.md`](docs/DIRECTION-v2.md)）。

**状态**：阶段 A（验证原型）已达标 → **阶段 B 进行中，已可装机日常使用**。
规格 27 屏（见 [`docs/SPEC-screens.md`](docs/SPEC-screens.md)），已落地 **17** 条路由；
导出 / filter 引擎 / 删除-撤销-回收站闭环已通。
同步中继尚未实现（见下方「当前边界」）。

---

## 它解决什么

三个反复出现的痛点：

1. **记下来太麻烦** → 看到东西想记，得先打开 App、找入口、想分类。多数时候就算了。
2. **记下来找不到** → 内容躺在一个时间序列里，几百条之后再也翻不到某条信息。
3. **待办和笔记是两个世界** → 同一个念头，拆两遍。

Z-Note 的回答：**一切都记成同一种块**，分类和待办状态由数据定义的「视图」给出；捕捉靠系统级入口（分享菜单 / QS 磁贴 / 桌面小部件 / 通知胶囊）而不是 App 界面；**目前只有 Android 单机**（同步中继与桌面端均未实现，v1.0 不含）。

---

## 架构

```
Android App (Kotlin + Compose)
  ├─ 一级导航：四格底栏（今日 / 待整理 / 全部 / 我的）+ 中央捕获键
  ├─ 二级：NavHost 路由（16 条已落地 / 规格 27 屏）
  ├─ 捕获层：Share target · QS 磁贴 · 桌面快捷方式 · 小部件 · 通知胶囊
  ├─ 本地库：手写 SQLite + FTS5 trigram（运行期探测 + LIKE 降级）
  └─ 视觉体系：固定色板 + 全自建组件 + 玻璃材质（D35，深浅两套）
        ↕ JNA ← UniFFI 自动生成绑定（每次构建重新生成，不可能漂移）
core-bridge（20 个 FFI 导出：typedef / 仲裁合并 / 回收站 / filter / export / import / 恢复码）
  ├─ core-model    类型 · 合并 · 删除语义 · filter 引擎 · 导出（JSON / Markdown）· 导入（JSON）
  ├─ core-crypto   密钥派生 · AEAD · Ed25519 · 12 词恢复码
  ├─ core-sync     9 步状态机 · 两个链头锚点 · 客户端验签验链 · oplog 折叠与背压
  └─ core-cli      双设备验证器 · 本地中继 · 同步演示
        ↕ 端到端加密的 oplog（中继只见密文，只见元数据）
GitHub Pages（gh-pages 分支，D66）
  └─ 更新分发：latest.json + APK（https://zhoupeiyu515-ui.github.io/znote/）
Cloudflare（规划中）
  ├─ Worker · 更新分发（已写，未部署 —— D66 起改用 GitHub Pages）
  └─ Worker + Durable Object · 同步中继（**未写**，阶段 C：per-field LWW 仲裁）
```

**验证级别**：Rust `cargo test` **257** 全绿 + clippy 干净；Kotlin **401** 测试全绿（含真调 Rust）；
真机实测三轮（vivo / Android 11），冷启动 p95 = 334ms。
`core-sync` 客户端**无真实对端**，其验证级别只能记为集成(mock)。

---

## 关键设计取舍

| 决策 | 选择 | 理由 |
|---|---|---|
| 同步 | 自建中继 + 事件流 | 无第三方锁定，中继是自己的 |
| 加密 | 端到端，中继只见密文 | 中继被入侵也读不到内容 |
| 自动整理 | **打开 App 时**执行 | 保住端到端加密；人在场可确认分类 |
| 冲突 | 写入者分区 + per-field LWW | 人写的和 AI 写的物理隔离，冲突从根上避免 |
| 数据模型 | 类型定义是**数据**不是代码 | 加一种新用法 = 插一行数据，自动同步全设备，无需发版 |
| 平台 | Android 优先 | 捕捉入口的价值高于桌面端能力 |
| 找回 | **全文检索优先于分类** | 分类只解决「按维度找」，检索才解决「按内容找」 |
| 视觉 | 固定色板 + 自建组件（D35） | 动态取色与玻璃材质原理互斥：界面被染成壁纸色后，玻璃背后没有可折射的内容 |
| 导航 | 四格底栏 + 中央捕获键 | 按用户意图分区，不按数据形态分区（D38 定案：第三格 = 全部） |
| 验证 | 先做 2 周原型，再写同步内核 | 架构严谨 ≠ 会被使用；先证伪再投入 |

---

## 当前边界（不要误读）

- **同步不可用**：`relay/` 只有更新分发，DO + oplog + 仲裁 = 0 行。任何「同步已就绪」的表述都是错的。
- **导航已定案并已改造（D38）**：今日 / 待整理 / 全部 / 我的 + 中央记录，**已在真机渲染确认**（S29 待整理已建）。
  ⚠️ **返回栈三项待真机复验**（返回键矩阵 / 根界面二次退出 / 返回栈不被清空）—— 见 `docs/HANDOFF.md` §3 的验证清单；删除与回收站已于 2026-11-15 验过。
- **未落地的屏**：规格 27 屏 / 已落地 16 条路由，**逐屏对照见 `docs/SPEC-screens.md` §3.1.2**（canvas / 附件 / 类型编辑 / 属性编辑 / 外观 / 存储 / 同步 / 换机 / 冲突旧值 等）。
- **未加密**：SQLCipher 与本地 oplog 在阶段 C/D，当前数据库明文。

---

## 目录

```
android/         Android App（Kotlin + Compose）
core-model/      数据模型 · 合并 · filter · 导出
core-crypto/     端到端加密
core-sync/       同步状态机与客户端
core-cli/        命令行验证器（双设备）
core-bridge/     UniFFI 绑定层（Rust → JNI）
relay/           Cloudflare Worker（当前仅更新分发）
docs/            规格体系（见下）
prototype/       当前导航基线：architecture.html · legacy/index.html
prototype/legacy/ 可交互原型（26 屏）—— UI 形态的唯一权威源（D61）
archive/         归档：design-2026-11（D35 定案前的 17 个方向稿）
tools/           构建 · 真机验证 · 更新分发脚本
```

---

## 文档

| 文档 | 内容 |
|---|---|
| [`CLAUDE.md`](CLAUDE.md) | 项目级规范与硬性约束（AI 接手必读，自动加载） |
| [`docs/PRODUCT-plan.md`](docs/PRODUCT-plan.md) | 产品层规划：定位 / 原则 / 成功标准 / MVP / 路线图 |
| [`docs/ROADMAP-oss.md`](docs/ROADMAP-oss.md) | **开源公开发布路线**（D64）：三阶段 · 里程碑 · 未落地屏二分 · 风险 |
| [`docs/DESIGN-decisions.md`](docs/DESIGN-decisions.md) | 决策史与理由（D1–D66） |
| [`docs/DESIGN-ui.md`](docs/DESIGN-ui.md) | 设计系统（D35：固定色板 / 自建组件 / 字阶 / 玻璃） |
| [`docs/SPEC-screens.md`](docs/SPEC-screens.md) | 屏幕清单与导航拓扑（27 屏）—— **屏幕清单与路由表的唯一权威源**（D61） |
| [`prototype/legacy/index.html`](prototype/legacy/index.html) | 可交互原型 —— **UI 形态的唯一权威源**（D61）：屏内容 / 交互 / 组件形态 / 视觉 |
| [`docs/SPEC-ui.md`](docs/SPEC-ui.md) | 布局骨架 / 转场 / 动效 token |
| [`docs/SPEC-editor.md`](docs/SPEC-editor.md) | 属性行渲染与七种输入器 |
| [`docs/SPEC-core-model.md`](docs/SPEC-core-model.md) | core-model 权威规格 |
| [`docs/SPEC-core-crypto.md`](docs/SPEC-core-crypto.md) | core-crypto 权威规格 |
| [`docs/SPEC-core-sync.md`](docs/SPEC-core-sync.md) | 同步与传输层规格 |
| [`docs/SPEC-update.md`](docs/SPEC-update.md) | 更新链路规格 |
| [`docs/CHANGELOG.md`](docs/CHANGELOG.md) | 版本更新记录（V1.0 起）—— **版本与测试数快照的唯一落点** |
| [`docs/HANDOFF.md`](docs/HANDOFF.md) | 交接说明 + 真机实测证据链 |
| [`docs/design-tokens.json`](docs/design-tokens.json) | 跨端 token 唯一数据源 |

---

## 构建与测试

要求：Rust（stable）、Android SDK + NDK、JDK 17。
`core-bridge` 的本地 cargo 配置（NDK 路径）由 Gradle 生成，`android/local.properties` 不入库。

```bash
cargo test
cargo clippy --all-targets -- -D warnings

cd android && ./gradlew testDebugUnitTest
cd android && ./gradlew assembleRelease
```

真机验证脚本在 `tools/`（冷启动测量 / 更新链路 / 中继部署）。
契约检查：`cargo test -p core-cli --test tokens` 断言 `docs/design-tokens.json` 与 Kotlin 常量全集一致
—— **改 token 的顺序固定**：改 JSON → `python tools/gen_color_kt.py` → `cargo test`，禁止手改 Kotlin。

---

## 许可

[AGPL-3.0](LICENSE)（`AGPL-3.0-or-later`）。

> 定位见 [`docs/DESIGN-decisions.md`](docs/DESIGN-decisions.md) **D64**（2026-12-20）：开源 · GitHub 公开发布 · 免费 · GitHub Releases 分发。公开发布的路线见 [`docs/ROADMAP-oss.md`](docs/ROADMAP-oss.md)。
