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
  <h1>Z-Note · 三方案对比预览</h1>
  <p>三屏并排，各跑一份<b>完整独立的 legacy</b>（iframe 隔离，避免 id 冲突）。<br>
  全部基于已定案的<b>玻璃体系</b>（`?glass=1`），只切换三个待定项：<br>
  <b>A</b> 元信息行瘦身（三级分层：状态=唯一强调色 / 类型标签=纯文字 / 日期右对齐）·
  <b>B</b> 通栏底栏（更 iOS：贴底全宽 + 顶部细线 + 中央键变 tab）·
  <b>C</b> 半屏面板升级（补回 architecture 的「记一条」设计语言：衬线标题 + 副标题 + 输入区 + 保存）<br>
  本页由 <code>tools/gen_glass_preview.py</code> 从 legacy 生成 —— <b>不改 legacy/index.html</b>，你看完再决定要不要落地。</p>
</div>
<div class="grid">
  <div class="col">
    <h2><span class="tg now">A</span> 元信息行瘦身</h2>
    <div class="frame"><iframe id="f-now" src="legacy/index.html?bare=1&glass=1&v=meta&cb=1#view"></iframe></div>
    <div class="note"><b>状态</b>用唯一强调色（青）· <b>类型与标签</b>降为纯文字（去底色块，用「·」隔开）· <b>日期</b>右对齐独立。<br>内容一个不少，只改呈现层级。</div>
  </div>
  <div class="col">
    <h2><span class="tg">B</span> 通栏底栏（更 iOS）</h2>
    <div class="frame"><iframe id="f-glass" src="legacy/index.html?bare=1&glass=1&v=tabbar&cb=1#today"></iframe></div>
    <div class="note">底栏贴底通栏 + 顶部 1px 细线 + 背景模糊，取代悬浮药丸。<br>中央键不再上探，改成底栏内的第 3 项（玻璃圆钮，只比 tab 略大）。</div>
  </div>
  <div class="col">
    <h2><span class="tg">C</span> 半屏面板升级</h2>
    <div class="frame"><iframe id="f-sheet" src="legacy/index.html?bare=1&glass=1&v=sheet&cb=1#today"></iframe></div>
    <div class="note">点中间那个 <b>＋</b> 就能看到「记一条」半屏。<br>衬线标题 + 副标题 + 内凹输入区 + 品牌青保存按钮 —— 补回 architecture 定案稿的设计语言。</div>
  </div>
</div>
<script>
/* 方案 C 的 iframe：自动点开中央键，让半屏面板直接可见 */
window.addEventListener('load', function(){
  setTimeout(function(){
    try{
      var f=document.getElementById('f-sheet');
      var d=f.contentDocument;
      var fab=d.querySelector('.zndock__fab');
      if(fab) fab.click();
    }catch(e){}
  }, 600);
});
</script>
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
