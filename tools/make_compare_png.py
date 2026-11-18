"""把两张单屏截图并排合成一张对比图。

用途：玻璃体系 vs 浅色卡片版的最终选型参考图。
输入：prototype/shots/cmp-now-today.png 与 cmp-glass-today.png
输出：prototype/shots/cmp-final.png
"""
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SHOTS = os.path.join(ROOT, "prototype", "shots")
A = os.path.join(SHOTS, "cmp-now-today.png")
B = os.path.join(SHOTS, "cmp-glass-today.png")
OUT = os.path.join(SHOTS, "cmp-final.png")


def read_png(path):
    """读 PNG → (width, height, RGBA bytes)。只支持 8-bit RGB/RGBA。"""
    with open(path, "rb") as f:
        data = f.read()
    assert data[:8] == b"\x89PNG\r\n\x1a\n", "不是 PNG"
    pos = 8
    w = h = bitdepth = colortype = None
    idat = b""
    while pos < len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        ctype = data[pos + 4:pos + 8]
        chunk = data[pos + 8:pos + 8 + length]
        if ctype == b"IHDR":
            w, h, bitdepth, colortype = struct.unpack(">IIBB", chunk[:10])
        elif ctype == b"IDAT":
            idat += chunk
        elif ctype == b"IEND":
            break
        pos += 12 + length
    assert bitdepth == 8, "只支持 8-bit"
    channels = {0: 1, 2: 3, 4: 2, 6: 4}[colortype]
    raw = zlib.decompress(idat)
    stride = w * channels
    out = bytearray(w * h * 4)
    prev = bytearray(stride)
    p = 0
    for y in range(h):
        ft = raw[p]
        p += 1
        line = bytearray(raw[p:p + stride])
        p += stride
        # 反滤波
        if ft == 1:
            for i in range(channels, stride):
                line[i] = (line[i] + line[i - channels]) & 0xFF
        elif ft == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif ft == 3:
            for i in range(stride):
                a = line[i - channels] if i >= channels else 0
                line[i] = (line[i] + ((a + prev[i]) >> 1)) & 0xFF
        elif ft == 4:
            for i in range(stride):
                a = line[i - channels] if i >= channels else 0
                b = prev[i]
                c = prev[i - channels] if i >= channels else 0
                pa, pb, pc = abs(b - c), abs(a - c), abs(a + b - 2 * c)
                pr = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                line[i] = (line[i] + pr) & 0xFF
        for x in range(w):
            s = x * channels
            d = (y * w + x) * 4
            if channels == 3:
                out[d:d + 3] = line[s:s + 3]
                out[d + 3] = 255
            elif channels == 4:
                out[d:d + 4] = line[s:s + 4]
            elif channels == 1:
                v = line[s]
                out[d:d + 3] = bytes([v, v, v])
                out[d + 3] = 255
        prev = line
    return w, h, bytes(out)


def write_png(path, w, h, rgba):
    raw = bytearray()
    stride = w * 4
    for y in range(h):
        raw.append(0)
        raw += rgba[y * stride:(y + 1) * stride]

    def chunk(tag, payload):
        return (struct.pack(">I", len(payload)) + tag + payload
                + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF))

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def main():
    wa, ha, pa = read_png(A)
    wb, hb, pb = read_png(B)
    gap = 24
    W = wa + gap + wb
    H = max(ha, hb)
    canvas = bytearray(b"\xED\xEA\xE5\xFF" * (W * H))
    for y in range(ha):
        src = y * wa * 4
        dst = y * W * 4
        canvas[dst:dst + wa * 4] = pa[src:src + wa * 4]
    off = wa + gap
    for y in range(hb):
        src = y * wb * 4
        dst = y * W * 4 + off * 4
        canvas[dst:dst + wb * 4] = pb[src:src + wb * 4]
    write_png(OUT, W, H, bytes(canvas))
    print("生成 %s（%dx%d）" % (OUT, W, H))


if __name__ == "__main__":
    main()
