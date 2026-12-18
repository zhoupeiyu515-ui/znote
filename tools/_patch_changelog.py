#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""一次性修补脚本 —— 在 CHANGELOG 的 V2.48 条目里补一句「⑥ 顺带修一处同类问题」。

⚠️ **用完即删**（临时产物）。
⚠️ **必须保持 LF 无 BOM** → 只写字节 + 断言无 CRLF。
"""
import io
import sys

PATH = "docs/CHANGELOG.md"

OLD = "检索仍走 `NoteStore.search`（FTS5 trigram / LIKE 降级，**离线可用**）。"
NEW = (
    "检索仍走 `NoteStore.search`（FTS5 trigram / LIKE 降级，**离线可用**）。"
    "**⑥ 顺带修一处同类问题**：搜索态下**刊头副标题也改跟着搜索走**"
    "（「「关键词」· N 条」）—— 否则同屏出现两个矛盾的数字"
    "（刊头 N 条 vs 搜索槽 M 条），**与本轮修的刊头口径是同一类毛病**。"
)

with io.open(PATH, "rb") as f:
    raw = f.read()

assert not raw.startswith(b"\xef\xbb\xbf"), "文件带 BOM —— 期望无 BOM"
text = raw.decode("utf-8")

n = text.count(OLD)
if n != 1:
    print("FAIL: expected 1 hit, got %d" % n)
    sys.exit(1)
text = text.replace(OLD, NEW)

out = text.encode("utf-8")
assert b"\r\n" not in out, "CRLF appeared"
with io.open(PATH, "wb") as f:
    f.write(out)

print("OK: patched 1 occurrence, LF preserved, no BOM")
