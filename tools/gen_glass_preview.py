"""生成玻璃体系对比预览页（自包含单文件 · 两个独立 legacy 实例）。

**为什么用 iframe 而不是复制 DOM**：
legacy 的 `render()` 依赖**单例 id**（`#screen` / `#device` / `#crumb` / `#routehint` / `#notes`）
—— 复制 DOM 会造成 id 冲突与 id 去除后的布局塌陷（实测右侧渲染成空白）。
所以改为：**两个 iframe，各跑一份完整的 legacy**，
用 CSS 给右侧 iframe 的文档注入玻璃覆盖层。

产物：prototype/glass-preview.html（自包含，file:// 可直接打开）
"""
import io
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LEGACY = os.path.join(ROOT, "prototype", "legacy", "index.html")
OUT = os.path.join(ROOT, "prototype", "glass-preview.html")

with io.open(LEGACY, encoding="utf-8") as f:
    html = f.read()


# ⚠️ 玻璃 CSS 已移入 legacy/index.html（`?glass=1` 开关自带）——
#    预览页不再重复一份，避免两边配方漂移。

# legacy 的 body —— 只取 #device 那一段（评审台外壳不要）
m = re.search(r'(<div class="device-wrap">.*?</div>\s*</div>\s*</div>)', html, re.S)
device_html = m.group(1) if m else ""

PAGE = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>Z-Note · 玻璃体系效果预览（对比页）</title>
<style>
:root{--dev-w:412px;--dev-h:880px;--dev-scale:.80}
*{box-sizing:border-box}
html,body{margin:0;padding:0;background:#EDEAE5;color:#1A1A1C;
  font-family:system-ui,-apple-system,"Noto Sans SC","Microsoft YaHei",sans-serif}
.pagehead{padding:20px 26px 12px;border-bottom:1px solid #DEDAD2}
.pagehead h1{margin:0 0 5px;font-size:19px;font-weight:600}
.pagehead p{margin:0;font-size:12.5px;color:#575A62;line-height:1.65}
.grid{display:flex;flex-wrap:wrap;gap:26px;padding:24px}
.col{display:flex;flex-direction:column;gap:9px}
.col h2{font-size:13.5px;font-weight:600;margin:0;display:flex;align-items:center;gap:8px}
.col h2 .tg{font-size:11px;font-weight:600;padding:2px 8px;border-radius:6px;
  background:#0E6B7E1F;color:#0E6B7E}
.col h2 .tg.now{background:#8F5C1E1F;color:#8F5C1E}
.col .note{font-size:12px;color:#6E726F;line-height:1.6;max-width:412px}
/* legacy 的设备框自带缩放（--dev-scale:.82），且**按视口宽度重算档位**。
   → iframe 视口必须给足 412×880（legacy 的设计尺寸），让 legacy 按自己的
     规则缩放；预览页再用 CSS 把整个 iframe 缩到展示尺寸。
   → 不能给 iframe 一个「已经是缩放后」的视口 —— 那会让 legacy 二次缩放。 */
.frame{width:338px;height:722px;position:relative;overflow:hidden;
  border-radius:26px;border:8px solid #0B0B0D;background:#0B0B0D;
  box-shadow:0 16px 44px rgba(38,34,28,.22)}
.frame iframe{width:412px;height:880px;border:0;display:block;
  transform:scale(.82);transform-origin:top left}
</style>
</head>
<body>
<div class="pagehead">
  <h1>Z-Note · 定案外观与未采纳方案对比</h1>
  <p>三屏并排，各跑一份<b>完整独立的 legacy</b>（iframe 隔离，避免 id 冲突）。<br>
  <b>2026-11-19 定案</b>：玻璃体系 + <b>A</b> 元信息行瘦身 + <b>C</b> 半屏面板升级 <b>已并入默认档</b>（不带参数打开即生效）。<br>
  本页保留作对照：<b>①定案外观</b>（玻璃 + A + C）· <b>②B 通栏底栏</b>（未采纳）· <b>③浅色卡片版</b>（`?v=light` 回退基线）<br>
  本页由 <code>tools/gen_glass_preview.py</code> 从 legacy 生成 —— <b>不改 legacy/index.html</b>。</p>
</div>
<div class="grid">
  <div class="col">
    <h2><span class="tg now">定案</span> 玻璃 + A + C（默认）</h2>
    <div class="frame"><iframe id="f-now" src="legacy/index.html?bare=1&cb=1#/today"></iframe></div>
    <div class="note"><b>玻璃体系</b>：半透明卡片 + 背景光斑 + 底栏渐隐。<b>A · 元信息行</b>：状态=唯一强调色 / 类型与标签=纯文字（「·」隔开）/ 日期右对齐。<br>点中间那个 <b>＋</b> 看到 <b>C · 半屏「记一条」</b>：衬线标题 + 副标题 + 内凹输入区 + 品牌青保存按钮。</div>
  </div>
  <div class="col">
    <h2><span class="tg">未采纳</span> B · 通栏底栏（更 iOS）</h2>
    <div class="frame"><iframe id="f-tabbar" src="legacy/index.html?bare=1&v=tabbar&cb=1#/today"></iframe></div>
    <div class="note">底栏贴底通栏 + 顶部 1px 细线 + 背景模糊，取代悬浮药丸。<br>中央键不再上探，改成底栏内的第 3 项（玻璃圆钮，只比 tab 略大）。<br>开关保留：`?v=tabbar`。</div>
  </div>
  <div class="col">
    <h2><span class="tg">对照</span> 浅色卡片版（回退基线）</h2>
    <div class="frame"><iframe id="f-light" src="legacy/index.html?bare=1&v=light&cb=1#/today"></iframe></div>
    <div class="note">定案前的默认外观：纯色卡片 + 描边 + 无衬线刊头。<br>用途只剩「拿来对比玻璃体系到底高级在哪」。<br>开关保留：`?v=light`。</div>
  </div>
</div>
<script>
/* 说明：三个 iframe 都用 legacy 自己的参数——`?bare=1` 隐藏评审台外壳，
   无 `v` 参数 = 默认档（玻璃 + A + C）。
   ⚠️ 不做「自动点开中央键」：file:// 下父页面读 iframe 的 contentDocument 会被同源策略拦，
   该自动化不可靠 —— 半屏请手动点「＋」查看。 */
</script>
</body>
</html>
"""

out = PAGE
with io.open(OUT, "w", encoding="utf-8") as f:
    f.write(out)
print("生成 %s（%d 字节）" % (OUT, len(out)))
