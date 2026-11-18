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
  <h1>Z-Note · 玻璃体系效果预览</h1>
  <p><b>左 = 现在的浅色卡片版</b>（本轮已交付）· <b>右 = 玻璃体系版</b>（D35 固定色板 + 玻璃材质 + 衬线刊头 + 玻璃底栏 + 玻璃半屏）。<br>
  两侧各跑一份<b>完整独立的 legacy</b>（iframe 隔离，避免 id 冲突）；右侧额外注入玻璃覆盖层。<br>
  本页由 <code>tools/gen_glass_preview.py</code> 从 legacy 生成 —— <b>不改 legacy/index.html</b>，你看完再决定要不要落地。</p>
</div>
<div class="grid">
  <div class="col">
    <h2><span class="tg now">现在</span> 浅色卡片版</h2>
    <div class="frame"><iframe id="f-now" src="legacy/index.html?bare=1#today"></iframe></div>
    <div class="note">纯色卡片 + 描边。层次靠明暗差，边界硬。<br>圆角已 iOS 化（12/16/28），选中态已修（青底青字）。</div>
  </div>
  <div class="col">
    <h2><span class="tg">方案</span> 玻璃体系版</h2>
    <div class="frame"><iframe id="f-glass" src="legacy/index.html?bare=1&glass=1#today"></iframe></div>
    <div class="note">半透明玻璃 + backdrop-blur + 顶缘高光 + 衬线刊头 + 玻璃底栏 + 玻璃半屏。<br>层次靠「透出背后」，边界软 —— 与 architecture.html 定案稿同一套语言。</div>
  </div>
</div>
<script>
/* 说明：两侧 iframe 都用 legacy 自己的 `?bare=1` 参数隐藏评审台外壳，
   `?glass=1` 开启玻璃体系 —— 这里不需要任何额外的注入逻辑。 */
</script>
</body>
</html>
"""

out = PAGE
with io.open(OUT, "w", encoding="utf-8") as f:
    f.write(out)
print("生成 %s（%d 字节）" % (OUT, len(out)))
