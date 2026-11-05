# Z-Note

> 本地优先、端到端加密的个人捕获工作台。让「随手记一件事」的成本低到接近零，并且自动变成结构化的待办与笔记。

**状态**：架构决策（D1–D25）与产品层规划已完成，`core-model` / `core-crypto` 实现中。尚未可运行。

---

## 它解决什么

三个反复出现的痛点：

1. **记下来太麻烦** → 看到东西想记，得先打开 App、找入口、想分类。多数时候就算了。
2. **记下来找不到** → 内容躺在一个时间序列里，几百条之后再也翻不到某条信息。
3. **待办和笔记是两个世界** → 同一个念头，拆两遍。

Z-Note 的回答：**一切都记成同一种块**，分类和待办状态由数据定义的「视图」给出；捕捉靠系统级入口（分享菜单 / 输入法工具栏 / 桌面小部件）而不是 App 界面；电脑↔手机是同一份数据的两个端。

---

## 架构一览

```
Android App (Kotlin + Compose)
  ├─ 捕获层：Share target · Gboard IME 工具栏 · 桌面小部件 · 快捷方式
  ├─ 本地库：SQLite (Room + SQLCipher, 页级加密)
  └─ 整理层：打开 App 时批量整理 + 分类建议（写前可撤销）
        ↕  端到端加密的 oplog
Cloudflare 中继
  ├─ Worker + Durable Object：per-field LWW 仲裁（只见密文）
  └─ R2：附件
Rust 核心（core-model / core-crypto / core-sync / core-cli）
  └─ 跨端复用：Android NDK 绑定 · CLI 测试驱动器 · 未来 iOS
```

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
| 找回 | **全文检索优先于分类** | 分类只解决"按维度找"，检索才解决"按内容找"——**检索必须与捕获同期上线** |
| 验证 | **先做 2 周原型，再写同步内核** | 架构严谨 ≠ 会被使用；先证伪再投入 |

完整决策史见 [`docs/DESIGN-decisions.md`](docs/DESIGN-decisions.md)。

---

## 目录

```
core-model/    纯逻辑：类型、合并算法、schema 迁移（无 IO）
core-crypto/   HKDF 派生、ChaCha20-Poly1305、签名
core-sync/     oplog 客户端与中继协议
core-cli/      核心的命令行封装 = 同步验证器 + 桌面入口
android/       Kotlin + Compose 应用
relay/         Cloudflare Worker + Durable Object
docs/          规格、决策史、竞品调研、交接说明
```

---

## 开发

```bash
cargo build
cargo test
cargo clippy -- -D warnings
```

## 文档

| 文档 | 内容 |
|---|---|
| [`CLAUDE.md`](CLAUDE.md) | 项目级规范与硬性约束（AI 接手必读） |
| [`docs/PRODUCT-plan.md`](docs/PRODUCT-plan.md) | **产品层规划**：定位 / 原则 / 成功标准 / MVP / 路线图 |
| [`docs/SPEC-core-model.md`](docs/SPEC-core-model.md) | core-model 权威规格 |
| [`docs/SPEC-core-crypto.md`](docs/SPEC-core-crypto.md) | core-crypto 权威规格（密钥派生 / AEAD / 签名 / 换机） |
| [`docs/DESIGN-decisions.md`](docs/DESIGN-decisions.md) | 决策史与理由 |
| [`docs/RESEARCH-competitors.md`](docs/RESEARCH-competitors.md) | 竞品借鉴清单 |
| [`docs/HANDOFF.md`](docs/HANDOFF.md) | 交接说明 |

---

## 许可

个人自用项目，未设定公开许可。
