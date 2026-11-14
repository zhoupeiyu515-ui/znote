# Z-Note 三方向完整版 · 共同技术规约（三个构建者都读这份）

> 本文件是**技术层**规约。内容层见 `spec.md`，方向层见各自的卡片 `cards/dir-N.md`。

---

## 1. 硬性技术约束（违反即返工）

| # | 约束 | 理由 |
|---|---|---|
| T1 | **单文件 HTML**，输出到 `design-demos/dir-N.html` | 双击即开 |
| T2 | **零外部依赖**：不引 React / Babel / 任何 CDN / 任何图片文件 / 任何字体文件 | 本机网络对 unpkg / Google Fonts 不稳；离线必须能看 |
| T3 | **纯原生 JS**（`const state = {...}` + `render()` + 事件委托），不用任何框架 | 同上；也避免 Babel 运行时错误 |
| T4 | 设备框**照搬 `assets/android_frame.jsx` 的几何**：外框 `padding:10` + `border-radius:44` + `#1a1a1a` 底 + `box-shadow:0 0 0 2px #2a2a2a, 0 20px 60px rgba(0,0,0,.3)`；屏 `border-radius:36`、`overflow:hidden`；状态栏高 `32px`；**punch-hole 圆点** `14×14`、距顶 `10px`、水平居中；底部手势条 `100×4` 圆角、距底 `24px` 区内 | 设备框是**已校准资产**，手写会撞位置 bug |
| T5 | 屏内容区 = `position:absolute; top:32px; bottom:24px`，**左右不溢出** | 与 `android_frame.jsx` 一致 |
| T6 | 字体只用 **Windows 自带**：`"PingFang SC","Microsoft YaHei","Noto Sans SC",system-ui,sans-serif`；需要衬线用 `"Songti SC","SimSun",Georgia,serif`；需要等宽用 `"Consolas","SF Mono",monospace` | CDN 不可靠 |
| T7 | 中文正文 ≥ **14px**、标签 ≥ **12px**；正文对比度 ≥ 4.5:1 | 可读性底线 |
| T8 | 间距只用 **4 的倍数**（4/8/12/16/24/32/48），沿用项目 `Space` token 语义 | 项目规范 `DESIGN-ui.md` §2.1 |
| T9 | **不出现左滑删除**、不做滑动删除手势 | 项目既有规格 `SPEC-ui.md` §4 明确「左滑删除/右滑完成：明确不存在」—— dir-2 若要挑战它，**只能做右滑标记完成**，且必须同时有可见按钮 |
| T10 | 「完成」状态色**固定**（浅色 `#2E6B4F` / 深色 `#9CD5AE`），不随主题走 | D30.4 |

---

## 2. 共同内容数据（三版必须用同一批条目，只换设计）

```js
const NOTES = [
  { id:'n1', type:'todo',   typeLabel:'待办', body:'下周一 14:00 交渲染测试报告',
    summary:'周五前要交第一版渲染测试报告', due:'2026-11-09', status:'open', tags:['工作','渲染'], time:'11-05 21:40', ai:true },
  { id:'n2', type:'todo',   typeLabel:'待办', body:'周五前还《渲染农场》',
    summary:'下周三前还书', due:'2026-11-06', status:'inbox', tags:['个人'], time:'11-05 19:12' },
  { id:'n3', type:'todo',   typeLabel:'待办', body:'给 TD 组同步 UE5 Nanite 排查结论',
    summary:'把 Nanite 排查结论整理成文档同步给 TD 组', due:'2026-11-12', status:'open', tags:['工作','UE5'], time:'11-04 23:05', pinned:true },
  { id:'n4', type:'study',  typeLabel:'学习', body:'Nanite 的 Virtualized Geometry 原理',
    summary:'分簇 → 简化 → 合并三阶段，把几何体切成 cluster',
    tags:['UE5','图形'], time:'11-04 22:18', ai:true, body2:'先按屏幕空间误差做 cluster 划分，再对每个 cluster 简化，最后合并 LOD。关键是简化误差要在合并后依然可控。' },
  { id:'n5', type:'study',  typeLabel:'学习', body:'Principled BSDF 各通道含义与常见误用',
    summary:'Metallic / Roughness / IOR 三个通道最容易配错',
    tags:['Blender','着色'], time:'11-03 15:30',
    body2:'常见误用：把 Metallic 当 0/1 之外的值用；Roughness 贴图没接法线；IOR 保持 1.45 但基底是金属。' },
  { id:'n6', type:'study',  typeLabel:'学习', body:'色彩管理：ACES vs AgX 的取舍',
    summary:'ACES 保留高光色相更激进，AgX 更保守但更"正确"',
    tags:['色彩','管线'], time:'11-02 20:44' },
  { id:'n7', type='material',typeLabel:'素材', body:'leibox.pantoria.cn/docs —— 玻璃拟态交互合集',
    summary:'一套可运行的玻璃/流体/粒子交互归档，含源码与许可',
    tags:['交互','参考'], time:'11-05 18:02' },
  { id:'n8', type:'material',typeLabel:'素材', body:'角色设计短片：Acne Studios 的材质分层思路',
    summary:'短片里拆解了三种材质的分层与过渡', tags:['参考','角色'], time:'11-04 12:20' },
  { id:'n9', type:'material',typeLabel:'素材', body:'Procreate 笔刷参数速查',
    summary:'常用笔刷的间距/流量/压感参数对照表', tags:['工具','绘画'], time:'11-01 09:15' },
  { id:'n10',type:'daily',  typeLabel:'日常', body:'周三下午和 A 工作室确认外包报价',
    summary:'约周三下午两点，核对报价单第二页',
    tags:['工作','外包'], time:'11-05 12:30' },
  { id:'n11',type:'daily',  typeLabel:'日常', body:'楼下咖啡店换了新的烘豆机（浅烘）',
    summary:'浅烘豆子，磨好第二天风味更干净', tags:['日常'], time:'11-04 08:05' },
  { id:'n12',type:'daily',  typeLabel:'日常', body:'周五前把旧显卡的线材理一下',
    summary:'机箱后面理线，顺便换掉发黄的两根', tags:['日常'], time:'11-03 21:11' },
];
```

> **附件位**：Z-Note 的图片是用户自己的截图/照片。**不要配无关图库照片**。用**程序化色块占位**（纯色 / 渐变 + 极淡网格纹理），并在图位下标注真实尺寸比。dir-3 若做双列卡片，卡片里**不放图位**，改用类型色块 + 文字（因为条目以文字为主）。

**今日队列数据**（唤醒层，三版共用）：
- 到期 3 项（n1 到期 11-09、n2 到期 11-06、n3 到期 11-12）
- 复习到期 1 项（n4）
- 待整理 7 项（收集箱共 7 条）
- 回顾 2 项（n6、n8）

---

## 3. 每版必须实现的交互（三版等量）

| # | 交互 | 验收方式 |
|---|---|---|
| I1 | **一级导航切换**（该版的主导航形态） | 点导航项 → 对应屏内容变，**不能是死链接** |
| I2 | **搜索**：输入即过滤，输入框有真实结果/无结果两态 | 输入 `Nanite` → 只剩 n4；输入 `zzz` → 空结果态 |
| I3 | **条目详情打开**：列表点条目 → 详情屏（属性行 + 状态流转） | 从每一屏点条目都能进详情 |
| I4 | **状态流转**：详情页底部点「完成」→ 状态变 + **有反馈**（Snackbar / 状态条 / 卡片位移） | 点完能看见变化 |
| I5 | **底部弹层**：至少一处底部弹层（属性编辑 / 视图选择 / 捕获） | 能弹出、能关闭（点遮罩或取消） |
| I6 | **捕获**：点捕获入口 → 捕获层（只有输入框 + 保存），保存后有反馈 | 能输入、能保存 |
| I7 | **空态**：至少一屏有真空态（不是白屏） | 切到"待整理已清空"或搜索无结果 |

**禁止**：静态摆拍 —— 所有屏幕必须可点，且状态改变要有可见结果。

---

## 4. 展板构图规约（三版构图必须不一样）

**不是**一排等大手机。必须：

1. **主次**：最能代表该版的那一屏放大到 **1.2–1.4×**，放在视觉中心；其余缩小错落围着它，高低不齐
2. **板面排版**：展板有标题区（App 名 + 一句定位 + 方向卡的一句话），字体/颜色用**这个方向自己的系统**（不是统一白画布）
3. **底色跟随方向**：深色方向用深底板，浅色方向用浅底板
4. **屏幕标签**：每台旁边一行小字说明这是哪个界面（≥12px）
5. **流程串联**：至少一个方向用细线把屏与屏串起来，标注"点了哪里 → 去了哪屏"
6. 单台宽度 **≥ 300px**（缩小的也要看得清字）
7. 每台都能点（不缩到看不清，但可交互）

---

## 5. 交付自检（每个构建者必须做，并如实报告）

```bash
# 1) 语法与运行检查（无 pageerror、无 undefined/NaN 泄漏）
python "C:/Users/wind/.claude/skills/huashu-design/scripts/verify.py" design-demos/dir-N.html
# 2) 设计体检（红灯必修；黄灯=模板装饰，删掉）
python "C:/Users/wind/.claude/skills/huashu-design/scripts/design_lint.py" check design-demos/dir-N.html
# 3) 截图（自己看一眼，别交没看过的稿）
npx playwright screenshot --full-page file:///E:/claude/Z-Note/design-demos/dir-N.html design-demos/shot-dir-N.png --viewport-size=1600,1200
```

**截图后必须用看图能力打开 `shot-dir-N.png` 亲眼看**，确认：没有空白屏、没有文字溢出、没有 `undefined`、展板构图有主次。
发现问题就修，修完重新截图再看一遍。

**报告格式**（< 250 字）：实现了哪些屏 / 交互清单逐条打勾 / 三条命令的输出结果 / 截图里发现并修掉的问题 / 落地到 Compose 的改动量估计。

---

## 6. 禁止项

- ❌ 不写 Lorem ipsum、不写"标题文字"、不写 `undefined`/`NaN`
- ❌ 不用紫渐变、emoji 图标、左彩条圆角卡片、SVG 画人
- ❌ 不在标题上放全大写小标签、不用 `01/02/03` 编号（内容不是序列时）
- ❌ 不配无关 stock photo
- ❌ 不改项目任何既有文件（`android/`、`docs/`、`prototype/` 一律不动；本轮只写 `design-demos/`）
- ❌ 不引入账号/协作/富文本排版/长图排版等「明确不做」的功能
