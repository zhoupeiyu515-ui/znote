"""找红色层在 PNG 里的起止行（坐标系反推）。

用法：python tools/find_red.py <png>
"""
import sys
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
im = Image.open(sys.argv[1]).convert("RGB")
W, H = im.size
px = im.load()
print("图 %dx%d" % (W, H))
# 找最红的一列附近：扫描每行，找 R 高且 G/B 低的像素
for y in range(0, H, 2):
    reds = 0
    for x in range(600, 960, 6):
        r, g, b = px[x, y]
        if r > 180 and g < 90 and b < 90:
            reds += 1
    if reds > 30:
        print("  y=%4d 红色像素 %d/60" % (y, reds))
