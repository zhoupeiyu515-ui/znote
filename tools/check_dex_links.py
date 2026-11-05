"""
APK 的 dex 链接检查 —— 找出「调用了 APK 内不存在的方法」。

## 为什么需要它

Android 的 dex 允许引用不存在的类 / 方法（不会在打包期报错），
**直到运行时才抛 `NoSuchMethodError` / `NoClassDefFoundError` / `NoSuchFieldError`**。
这正是「装得上、点图标就闪退」的典型成因。

本脚本把整个 APK 的所有 dex 合并分析：

1. 收集 **定义集合** —— 每个 `class_def` 的 `class_data` 里实际定义的方法
   （key = 类的类型描述符 + 方法名 + 原型）
2. 收集 **引用集合** —— 每个 dex 的 `method_ids` 表（定义与外部引用都在其中）
3. 对每个引用，若它指向的**类确实在 APK 内定义**，但**该方法不在定义集合** →
   这就是一条悬空引用 → 运行时必然 `NoSuchMethodError`

框架方法（`android.*` / `java.*` / `kotlin.*` 等）指向的类不在 APK 内 → 跳过。

## 用法

    python tools/check_dex_links.py <apk 路径>
"""

import struct
import sys
import zipfile
from collections import defaultdict


# --------------------------------------------------------------- dex 基础解析

class Dex:
    def __init__(self, data: bytes):
        self.d = data
        if data[:4] != b"dex\n":
            raise ValueError("不是 dex 文件")
        # dex header（offset 32 起共 20 个 u32）：
        #   [0]file_size [1]header_size [2]endian_tag [3]link_size [4]link_off
        #   [5]map_off [6]string_ids_size [7]string_ids_off
        #   [8]type_ids_size [9]type_ids_off [10]proto_ids_size [11]proto_ids_off
        #   [12]field_ids_size [13]field_ids_off [14]method_ids_size [15]method_ids_off
        #   [16]class_defs_size [17]class_defs_off [18]data_size [19]data_off
        h = struct.unpack_from("<20I", data, 32)
        (self.string_ids_size, self.string_ids_off,
         self.type_ids_size, self.type_ids_off,
         self.proto_ids_size, self.proto_ids_off,
         self.field_ids_size, self.field_ids_off,
         self.method_ids_size, self.method_ids_off,
         self.class_defs_size, self.class_defs_off) = h[6:18]

    # --- uleb128
    def uleb(self, off):
        result = 0
        shift = 0
        while True:
            b = self.d[off]
            off += 1
            result |= (b & 0x7F) << shift
            if not (b & 0x80):
                return result, off
            shift += 7

    def u32(self, off):
        return struct.unpack_from("<I", self.d, off)[0]

    def u16(self, off):
        return struct.unpack_from("<H", self.d, off)[0]

    # --- 字符串 / 类型 / 原型
    def string(self, idx):
        off = self.u32(self.string_ids_off + idx * 4)
        _, off = self.uleb(off)  # utf16_size
        end = self.d.index(b"\x00", off)
        return self.d[off:end].decode("utf-8", "replace")

    def type_desc(self, idx):
        return self.string(self.u32(self.type_ids_off + idx * 4))

    def proto(self, idx):
        base = self.proto_ids_off + idx * 12
        ret = self.type_desc(self.u32(base + 4))
        params_off = self.u32(base + 8)
        params = []
        if params_off:
            size = self.u32(params_off)
            for i in range(size):
                params.append(self.type_desc(self.u16(params_off + 4 + i * 2)))
        return f"({''.join(params)}){ret}"

    # --- 方法 id
    def method(self, idx):
        base = self.method_ids_off + idx * 8
        cls_idx = self.u16(base)
        proto_idx = self.u16(base + 2)
        name_idx = self.u32(base + 4)
        return (self.type_desc(cls_idx), self.string(name_idx), self.proto(proto_idx))

    # --- 类定义里定义的方法
    def defined_methods(self):
        out = []
        for i in range(self.class_defs_size):
            base = self.class_defs_off + i * 32
            class_idx = self.u32(base)
            class_data_off = self.u32(base + 24)
            if not class_data_off:
                continue
            off = class_data_off
            static_fields, off = self.uleb(off)
            instance_fields, off = self.uleb(off)
            direct_methods, off = self.uleb(off)
            virtual_methods, off = self.uleb(off)

            # encoded_field[]：跳过
            for _ in range(static_fields + instance_fields):
                _, off = self.uleb(off)  # field_idx_diff
                _, off = self.uleb(off)  # access_flags

            for count in (direct_methods, virtual_methods):
                method_idx = 0
                for _ in range(count):
                    diff, off = self.uleb(off)
                    _, off = self.uleb(off)  # access_flags
                    _, off = self.uleb(off)  # code_off
                    method_idx += diff
                    out.append(self.method(method_idx))
        return out


# ------------------------------------------------------------------- 主流程

# 这些包的类不在 APK 内定义 → 其方法引用不是悬空
EXTERNAL_PREFIXES = (
    "Landroid/", "Ljava/", "Ljavax/", "Lkotlin/", "Lkotlinx/",
    "Lorg/json/", "Lorg/intellij/", "Lorg/jetbrains/", "Lsun/",
    "Ldalvik/", "Lcom/android/internal/",
)


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    apk = sys.argv[1]

    with zipfile.ZipFile(apk) as z:
        dex_names = sorted(
            n for n in z.namelist()
            if n.startswith("classes") and n.endswith(".dex")
        )
        if not dex_names:
            print("APK 里没有 dex")
            return 2
        print(f"APK: {apk}")
        print(f"dex 文件: {len(dex_names)} 个 -> {', '.join(dex_names)}\n")

        defined = set()          # (class_desc, name, proto) —— 全 APK 合并
        defined_classes = set()  # class_desc
        refs = defaultdict(set)  # class_desc -> {(name, proto)}
        # 全 APK 的 (方法名, 原型) —— 用于剔除「继承来的方法」造成的假阳性：
        # 子类的 class_data 里不含从父类/接口继承的方法，但它们在运行时是存在的。
        defined_names = set()

        for name in dex_names:
            dex = Dex(z.read(name))
            for m in dex.defined_methods():
                defined.add(m)
                defined_classes.add(m[0])
                defined_names.add((m[1], m[2]))
            for i in range(dex.method_ids_size):
                cls, mname, proto = dex.method(i)
                refs[cls].add((mname, proto))
            print(f"  {name}: {dex.class_defs_size} 类 / {dex.method_ids_size} 方法引用")

    print(f"\n全 APK 定义类数: {len(defined_classes)}")
    print(f"全 APK 定义方法数: {len(defined)}")

    dangling = []
    for cls, methods in refs.items():
        if cls not in defined_classes:
            continue  # 类的定义不在本 APK（框架 / 外部库）→ 不是悬空
        for mname, proto in methods:
            if (cls, mname, proto) in defined:
                continue
            if (mname, proto) in defined_names:
                continue  # 继承自父类 / 接口的方法 → 运行时存在
            dangling.append((cls, mname, proto))

    print("\n" + "=" * 66)
    if not dangling:
        print("结果：无悬空方法引用 —— APK 内所有调用都有对应定义。")
        print("      → 排除「库之间二进制不兼容」这一类闪退原因。")
    else:
        print(f"结果：发现 {len(dangling)} 条悬空方法引用（运行时必抛 NoSuchMethodError）：")
        for cls, mname, proto in sorted(dangling):
            print(f"  {cls} . {mname} {proto}")
    print("=" * 66)
    return 0 if not dangling else 1


if __name__ == "__main__":
    sys.exit(main())
