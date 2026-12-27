# 交接说明（HANDOFF）

> **给接手本项目的新会话。** 目标：5 分钟内恢复完整上下文，不重复讨论已定的事。
> **状态锚点：2026-11-15 · 阶段 B 进行中 · 工作区已全部入库（commit f7e52de）· 真机已验一轮**

---

## 0. 30 秒速览

**Z-Note** = 本地优先、端到端加密的**私人信息管家**（定位 v2 · D79 · `docs/DIRECTION-v2.md`；**开源 · GitHub 公开发布** · D64，2026-12-20）。手机（Android）为主端，Rust 核心做跨端逻辑，Cloudflare 中继做同步。

**现在在哪**：阶段 A（验证原型）已达标 → **阶段 B 进行中**。27 屏规格落地 **16 条路由**（+ 2 个迁移期别名），导出 + filter 引擎 + 删除/回收站闭环已通；**导航结构（四格底栏 + 中央记录）已定案（D38）并已在真机渲染确认**。2026-11-15 完成一轮结构体检 + 止血（P0 文档损坏 / N+1 / WAL / 搜索索引）+ **首轮真机验证**（抓到并修掉一个启动崩溃 P0，详见 docs/AUDIT-2026-11-15.md 的「真机验证」一节）。

**下一步做什么**：见 `CLAUDE.md` §8.2 —— 导航定案剩下的代码项（S01 收窄 / `all?view=` 迁移 / 时间线降级），再补剩余 11 屏。

**最大风险**：`relay/` 的同步中继（DO + oplog + 仲裁）是 0 行，`core-sync` 客户端无真实对端；项目所有「同步已完成」的表述都只能算集成(mock)。

---

## 1. 必读顺序（4 份）

| 顺序 | 文件 | 你会得到什么 |
|---|---|---|
| 1 | `CLAUDE.md` | 硬性约束（加密边界 / 写入者分区 / schema 准入 / 禁止清单 / 性能指标）—— 自动加载 |
| 2 | `docs/PRODUCT-plan.md` | 产品是什么、为谁做、凭什么算成功、什么条件下放弃 |
| 3 | `docs/DESIGN-decisions.md` | D1–D63 的理由与被否方案。**已定的不要再问**（D39–D61 是视觉 / 导航 / 权威源那一批，**别漏读**） |
| 4 | `docs/SPEC-screens.md` + `docs/SPEC-core-model.md` | 屏幕清单（27 屏 · **UI 形态以 `prototype/legacy/index.html` 为准**，D61）/ 数据模型与仲裁 |

> **🔴 若你是接着做「设计规范收口 / 设计蓝本」这条线**：
> **先读 `docs/HANDOFF-design-spec.md`**（2026-11-17 交接）—— 里面有
> 两个文件的角色分工、17 项门禁清单、5 条关键决策、**10 个环境坑**
> （cargo 守卫绕法 / PowerShell 改文件会损坏中文 / 生成器幂等性陷阱 …），
> 以及 26 屏对照表 `docs/SCREEN-MAP.md` 的位置。
> 接手第一步见该文件 §8。
>
> **⚠️ 权威源（2026-11-21 · D61）**：`prototype/legacy/index.html` 是 **UI 形态的唯一权威源**（默认档）；
> `prototype/architecture.html` 降级为「导航四层与形态规则的设计依据（已画 6 台设备，仅覆盖 22%）」。
> 冲突裁决顺序：`design-tokens.json`（token）→ 原型 → `SPEC-screens` → `PRODUCT-plan`。

> 版本历史 → `docs/CHANGELOG.md`（V1.0–V2.38）　·　设计探索过程 → `archive/design-2026-11/`　·　阶段 A 过程叙事 → `docs/archive/HANDOFF-steps-A.md`

---

## 2. 项目状态

**以 `CLAUDE.md` §8.1 为准**（该表随每批更新）。这里只记三个数字，避免两处维护：

- Rust：`cargo test` 全绿 + clippy 干净（**当前数见 `docs/CHANGELOG.md` 最新条目**）
- Android：Kotlin 测试全绿（**当前数见 `docs/CHANGELOG.md` 最新条目**），`assembleRelease` ✅，**真机启动/搜索/删除/回收站已验（2026-11-15）**
- 已落地路由：**16 条**（+ 2 个迁移期别名）/ 规格 **27 屏**（v1.4 · D61 起原型为形态权威源）

**当前阻塞**：① 导航定案的剩余代码项：S01 收窄为执行队列（`all?view=` / 底栏「全部」/ 时间线降视图 已于 V2.33 完成）② CF 账号 R2 未开通 → 中继无法部署 ③ 剩余 11 屏未实现（逐条见 `SPEC-screens.md` §3.1.2）

---

## 3. 真机实测记录（证据链）

> 以下为原始记录，回溯三轮真机验证（2026-11-11 / 11-12 / 11-13）。**平台行为一律以实测为准，禁止推算。**

### ✅ 模拟器验证（2026-12-19 · AOSP Android 16 / API 36 · Pixel 10 AVD）

> 本机此前**没有装模拟器**（SDK 只有 build-tools / platforms / platform-tools）→ 2026-12-19 补装 `emulator`。先建 `znote_api30`（Android 11 / Pixel 5）跑通下表全部验证；**当天改成与红米 K90 同代的 `znote_api36`**（Android 16 / API 36 / Pixel 10 · 1080×2424 · RAM 2G；AVD 放 `E:\android-avd`，用户变量 `ANDROID_AVD_HOME`），旧镜像与旧 AVD 已删。系统语言设为简体中文（`settings put system system_locales zh-CN` + 重启）。
> 这是 AOSP 镜像，**不是**红米 HyperOS 的 ROM —— 能验 App 自身逻辑，不能验厂商系统层行为。

| # | 项 | 结果 | 证据 |
|---|---|---|---|
| 1 | 安装 + 启动 | ✅ | `adb install -r app-release.apk` Success；`am start -n app.znote/.MainActivity` → mResumedActivity = app.znote/.MainActivity；crash buffer 空 |
| 2 | 今日屏空态 | ✅ | 刊头「今日 / 01 / 04」+ 统计四宫格全 0 + 队列/今日页签 + 空态「今天没有要做的事」+「记一条」 |
| 3 | 捕获 → 保存 | ✅ | 中央 + → 半屏「此刻想到什么？」→ 输入 → 保存 → 首页计数 0→1（今日 1 / 收集箱 1）·「待整理 1」卡片出现 |
| 4 | 导出 SAF（V2.56 新改动） | ✅ | 我的 → 导出 → JSON → documentsui PickActivity → SAVE → `/sdcard/Download/z-note-backup-20261219-0233.json`（3018 B，JSON 含刚捕获的条目）→ 回屏显示「上次导出：2026-12-19 02:33」+ snackbar「已保存导出文件」 |

**Android 16 复验**：`adb install -r` Success · 启动 → 主界面（首次启动的「添加小部件」系统浮层与「开启通知胶囊?」弹窗已点掉）· 今日屏空态渲染正常 · crash buffer 空 · 中文系统语言生效。

**未验（留给真机 / 红米）**：分享菜单 · QS 磁贴 · 通知胶囊 · 小部件 · 中文 IME · 冷启动耗时 · 国产 ROM 权限与后台行为。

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
- **双端同步**（原 README「电脑↔手机是同一份数据的两个端」的表述 2026-12-26 已删）—— 目前只有 CLI 驱动器，尚未兑现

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
- 每次发版 **`versionCode` 必须 +1**（漏了 = 用户收不到更新提示）；`versionName` 按 semver：**有新增功能 / 新交互 → minor +1**（0.22.0 → 0.23.0）、**纯修复 → patch +1**（0.21.0 → 0.21.1 是先例）；版本清单用 `python tools/serve_update.py --apk <apk>` 生成（**该脚本需要 JAVA_HOME 才能调 apksigner**，脚本内会自动探测）。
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
