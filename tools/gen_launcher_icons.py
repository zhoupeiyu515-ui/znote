"""生成 launcher 图标的位图回退（各密度）+ 圆形版本。

**为什么需要位图回退**：

`mipmap-anydpi-v26/ic_launcher.xml` 只覆盖 **API 26+**。很多 launcher
（尤其国产 ROM 的部分桌面 / 分享面板 / 快捷方式 / 通知）会去找 **`mipmap/ic_launcher`
的位图版本** —— 找不到就显示空白或默认图标。

同时 `<monochrome>` 只能放在 **API 33+** 的资源目录（`mipmap-anydpi-v33`），
放在 `anydpi-v26` 里是规范错误 —— 部分 launcher 解析 adaptive-icon XML 遇到
不认识的标签会整个解析失败 → **图标完全不显示**。

**用法**（仓库根目录）：

```
python tools/gen_launcher_icons.py
```

几何与 `res/drawable/ic_launcher_foreground.xml` 的 vector 保持一致（108 viewport）。
"""

import os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "android", "app", "src", "main", "res")

BG = (28, 27, 31, 255)  # #1C1B1F —— 与 @color/ic_launcher_background 一致
FG = (255, 255, 255, 255)

# Z 主形轮廓（108 viewport 坐标，顺序同 vector path）
Z_OUTLINE = [
    (31, 28), (77, 28), (77, 38), (45, 67), (77, 67),
    (77, 78), (31, 78), (31, 67), (60, 38), (31, 38),
]

# 两行内容线（平行于 Z 的斜边）
LINES = [
    [(72, 44), (60, 56), (63, 60), (75, 49)],
    [(72, 56), (65, 63), (68, 67), (75, 60)],
]

# 各密度：目录名 / 边长 px
DENSITIES = [
    ("mipmap-mdpi", 48),
    ("mipmap-hdpi", 72),
    ("mipmap-xhdpi", 96),
    ("mipmap-xxhdpi", 144),
    ("mipmap-xxxhdpi", 192),
]

# 老式图标（无 1.5× 放大裁剪）→ Z 占比要比 adaptive 前景更大
Z_SCALE = 0.52


def draw_icon(size: int, round_shape: bool) -> Image.Image:
    """画一张完整图标（背景 + 白色 Z + 两行）。"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    if round_shape:
        draw.ellipse((0, 0, size - 1, size - 1), fill=BG)
    else:
        draw.rounded_rectangle((0, 0, size - 1, size - 1), radius=size // 5, fill=BG)

    # 108 viewport → 目标边长，Z 居中
    s = size / 108.0 * Z_SCALE * (108.0 / 46.0)
    offset_x = (size - 46 * s) / 2.0
    offset_y = (size - 50 * s) / 2.0

    def to_px(pt):
        return (offset_x + (pt[0] - 31) * s, offset_y + (pt[1] - 28) * s)

    draw.polygon([to_px(p) for p in Z_OUTLINE], fill=FG)
    for line in LINES:
        draw.polygon([to_px(p) for p in line], fill=FG)
    return img


def main() -> None:
    for folder, size in DENSITIES:
        target_dir = os.path.join(RES, folder)
        os.makedirs(target_dir, exist_ok=True)
        draw_icon(size, round_shape=False).save(
            os.path.join(target_dir, "ic_launcher.png"))
        draw_icon(size, round_shape=True).save(
            os.path.join(target_dir, "ic_launcher_round.png"))
        print("生成 %s/ic_launcher.png + ic_launcher_round.png（%dpx）" % (folder, size))


if __name__ == "__main__":
    main()
