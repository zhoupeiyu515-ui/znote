"""状态条/内容区色带探针（v2 —— 修正坐标映射 + 避开文字像素）。

坐标：PNG 像素。设备 PNG 范围由 find_device.py 给出。
方法：状态条区**只取左右两端 1/6**（那里没有文字/图标），
      内容区取**同一 x 位置**做同条件对比。

用法：python tools/probe_bands2.py <png> <devL> <devR> <devT> <devB>
"""
import sys
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")

path = sys.argv[1]
im = Image.open(path).convert("RGB")
W, H = im.size
L = int(sys.argv[2]); R = int(sys.argv[3]); T = int(sys.argv[4]); B = int(sys.argv[5])
W6 = (R - L) // 6


def avg(x0, y0, x1, y1):
    x0, y0, x1, y1 = max(0, x0), max(0, y0), min(W, x1), min(H, y1)
    if x1 <= x0 or y1 <= y0:
        return None
    d = list(im.crop((x0, y0, x1, y1)).getdata())
    n = len(d) or 1
    return (sum(p[0] for p in d) // n, sum(p[1] for p in d) // n, sum(p[2] for p in d) // n)


def L_(c):
    return sum(c) / 3.0 if c else 0


def sat(c):
    return (max(c) - min(c)) if c else 0


def warmth(c):
    return c[0] - c[2] if c else 0


sb_h = int((B - T) * 0.026)  # 状态条高度 ≈ 整机 2.6%
print("设备 PNG 范围 x=%d..%d y=%d..%d" % (L, R, T, B))
print("状态条带 y=%d..%d\n" % (T, T + sb_h))

zones = [("左端空白", L + 4, L + W6), ("中段", L + 3 * W6, L + 3 * W6 + W6),
         ("右端空白", R - W6, R - 4)]

print("=== 状态条区 vs 内容区顶部（同一 x 列，可直接比）===")
print("%-10s %-20s %-20s %s" % ("位置", "状态条区", "内容区顶部", "Δ"))
for name, a, b in zones:
    c1 = avg(a, T, b, T + sb_h)
    c2 = avg(a, T + sb_h + 2, b, T + sb_h + 16)
    if c1 and c2:
        print("%-10s %-20s %-20s ΔL=%+.1f Δsat=%+d Δ暖=%+d" % (
            name, str(c1), str(c2), L_(c2) - L_(c1), sat(c2) - sat(c1), warmth(c2) - warmth(c1)))

print("\n=== 状态条区横向色差（应小）===")
cs = [avg(a, T, b, T + sb_h) for _, a, b in zones]
for (name, _, _), c in zip(zones, cs):
    if c:
        print("  %-10s rgb=%-18s L=%6.1f sat=%3d 暖(R-B)=%+d" % (name, str(c), L_(c), sat(c), warmth(c)))
if all(cs):
    print("  → 左右 sat 差 = %d（<12 算平）  暖度差 = %d" % (
        abs(sat(cs[0]) - sat(cs[2])), abs(warmth(cs[0]) - warmth(cs[2]))))

print("\n=== 全屏纵向 12 带（找色带）===")
prev = None
for i in range(12):
    y0 = T + (B - T) * i // 12
    y1 = T + (B - T) * (i + 1) // 12
    c = avg(L + 4, y0, R - 4, y1)
    if c:
        flag = ""
        if prev:
            dl = L_(c) - L_(prev)
            if abs(dl) >= 6:
                flag = "  ⚠️ ΔL=%+.1f" % dl
        print("  %2d  y=%4d..%4d  rgb=%-18s L=%6.1f sat=%3d%s" % (i, y0, y1, str(c), L_(c), sat(c), flag))
        prev = c
