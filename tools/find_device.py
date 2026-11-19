"""从整页截图里自动定位「手机画面」的像素范围。

思路：手机画面是**连续的大块浅色区域**（浅色档 L>200），
      评审台是深色（L<80）。按行扫描，找每行的浅色连续段，
      再在纵向聚合 → 得到手机的 bbox。

用法：python tools/find_device.py <png>
"""
import sys
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")

path = sys.argv[1]
im = Image.open(path).convert("RGB")
W, H = im.size
px = im.load()
print("图 %dx%d" % (W, H))


def is_light(x, y):
    r, g, b = px[x, y]
    return (r + g + b) / 3 > 190


# 逐行找浅色连续段
rows = []
for y in range(0, H, 4):
    segs = []
    start = None
    for x in range(0, W, 2):
        if is_light(x, y):
            if start is None:
                start = x
        else:
            if start is not None and x - start > 40:
                segs.append((start, x))
            start = None
    if start is not None and W - start > 40:
        segs.append((start, W))
    rows.append((y, segs))

# 统计各 x 出现在多少行里 → 手机列区间
from collections import Counter
cnt = Counter()
for y, segs in rows:
    for a, b in segs:
        for x in range(a, b, 4):
            cnt[x] += 1

best = None
for x in range(0, W, 4):
    c = cnt.get(x, 0)
    if c > 0:
        if best is None or c > best[1]:
            best = (x, c)
print("最可能的手机左缘 x=%d（命中 %d 行）" % best if best else "没找到")

# 从 best 出发向右扩展
if best:
    x0 = best[0]
    thr = best[1] * 0.5
    x1 = x0
    while x1 < W - 4 and cnt.get(x1, 0) >= thr:
        x1 += 4
    # 纵向
    ys = [y for y, segs in rows for a, b in segs if a <= x0 + 10 <= b]
    if ys:
        print("手机画面 bbox ≈ x=%d..%d  y=%d..%d（宽 %d 高 %d）" % (
            x0, x1, min(ys), max(ys), x1 - x0, max(ys) - min(ys)))
        print("  → 相对 CSS 像素需除以 dpr")
