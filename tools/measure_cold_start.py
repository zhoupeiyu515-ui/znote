#!/usr/bin/env python3
"""测量冷启动首帧耗时 —— **A4 判据**（`docs/PRODUCT-plan.md` §6.5：p95 < 800ms）。

**为什么需要这个脚本**
A4 是「冷启动首帧 p95 < 800ms」。手敲 `adb shell am start -W` 一次只能看一个样本，
判据要的是 **p95**（不是平均值 —— 平均值会被大量快样本拉低，掩盖偶发的慢启动）。
本脚本跑 N 轮、丢掉预热轮、算出 p50 / p95 / 最大值，并直接给出**是否达标**。

**只依赖 Python 标准库**（与 `tools/` 下其他工具一致）。

用法：
    python tools/measure_cold_start.py                    # debug 包，跑 20 轮
    python tools/measure_cold_start.py --package app.znote # release 包
    python tools/measure_cold_start.py --runs 30 --serial 1234ABCD

⚠️ **必须用 release 包测** —— debug 包没有 R8 收缩、也没有优化，测出来的数
    **比用户实际用的慢得多**，会给出偏悲观的结论。脚本默认用 debug（因为好装），
    但会在输出里提示这一点。

⚠️ **测量口径**：`adb shell am start -W` 的 `TotalTime` 是「Activity 启动请求
    到首帧绘制完成」的耗时 —— 这是 Android 官方的冷启动指标口径，与本项目
    `CLAUDE.md` §3.4 的「冷启动首帧」一致（**不含**进程创建前的部分）。
    每轮都先 `am force-stop` 杀掉进程 → 保证是**冷**启动。
"""

from __future__ import annotations

import argparse
import math
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent

# A4 判据（docs/PRODUCT-plan.md §6.5）
THRESHOLD_MS = 800


def force_utf8_output() -> None:
    """
    强制 stdout / stderr 用 UTF-8。

    ⚠️ **Windows 控制台默认是 GBK（cp936）** —— 打印 `✅`（U+2705）会抛
    `UnicodeEncodeError`，**让脚本在最后一行崩掉**（判据结论已经算出来了却打印不出来）。
    这不是理论风险：本脚本第 220 行就要打印 `✅ 达标` / `❌ 不达标`。

    与 `tools/serve_update.py` 的同名函数保持一致（V2.20 已在那里踩过这个坑）。
    `errors="replace"` 是第二道保险 —— 万一还有别的字符不认识，也只是显示成 `?`。
    """
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except (AttributeError, ValueError):
            pass


# ---------------------------------------------------------------- adb 定位


def find_sdk_root() -> Path | None:
    """按优先级找 Android SDK 根目录（与 serve_update.py 一致）。"""
    for env in ("ANDROID_SDK_ROOT", "ANDROID_HOME"):
        v = os.environ.get(env)
        if v and Path(v).is_dir():
            return Path(v)

    local = REPO_ROOT / "android" / "local.properties"
    if local.is_file():
        m = re.search(r"^sdk\.dir\s*=\s*(.+)$", local.read_text(encoding="utf-8"), re.M)
        if m:
            # local.properties 里 Windows 路径是 Gradle 转义形式：C\:\\Users\\...
            raw = m.group(1).strip().replace("\\\\", "\\").replace("\\:", ":")
            p = Path(raw)
            if p.is_dir():
                return p
    return None


def find_adb() -> str | None:
    """找 adb：先看 PATH，再看 SDK 的 platform-tools。"""
    found = shutil.which("adb")
    if found:
        return found
    sdk = find_sdk_root()
    if sdk is None:
        return None
    for cand in (
        sdk / "platform-tools" / "adb.exe",
        sdk / "platform-tools" / "adb",
    ):
        if cand.exists():
            return str(cand)
    return None


# ---------------------------------------------------------------- 采集


def run_adb(adb: str, args: list[str], serial: str | None = None, timeout: int = 60) -> str:
    """跑一条 adb 命令，返回输出文本（失败时抛异常，附上 stderr）。"""
    cmd = [adb]
    if serial:
        cmd += ["-s", serial]
    cmd += args
    proc = subprocess.run(
        cmd,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout,
    )
    if proc.returncode != 0:
        raise RuntimeError(
            f"adb {' '.join(args)} 失败（exit {proc.returncode}）：\n"
            f"{proc.stdout}\n{proc.stderr}"
        )
    return proc.stdout


def parse_total_time(output: str) -> int | None:
    """从 `am start -W` 的输出里解析 `TotalTime: 123`（毫秒）。"""
    m = re.search(r"^TotalTime:\s*(\d+)\s*$", output, re.M)
    return int(m.group(1)) if m else None


def measure_once(adb: str, package: str, activity: str, serial: str | None) -> int | None:
    """跑一轮冷启动，返回首帧耗时（毫秒）；解析不到返回 None。"""
    # 先杀掉进程 → 保证下一轮是【冷】启动（否则 am start -W 量的是热启动）
    run_adb(adb, ["shell", "am", "force-stop", package], serial)
    out = run_adb(
        adb,
        ["shell", "am", "start", "-W", "-n", f"{package}/{activity}"],
        serial,
    )
    return parse_total_time(out)


def percentile(values: list[int], p: float) -> int:
    """最近秩法取分位数（样本少时比线性插值更稳，也更好解释）。

    ⚠️ 刻意**不**用线性插值 —— 样本只有 20 个时，插值出来的 p95
    是个没人测过的中间值；最近秩给的是**真实测到过的那个数**。
    """
    if not values:
        return 0
    ordered = sorted(values)
    k = max(1, min(len(ordered), math.ceil(p / 100.0 * len(ordered))))
    return ordered[k - 1]


# ---------------------------------------------------------------- 主流程


def main() -> int:
    force_utf8_output()
    ap = argparse.ArgumentParser(description="测量 Z-Note 冷启动首帧耗时（A4 判据）")
    ap.add_argument("--package", default="app.znote.debug", help="应用包名（debug 默认 app.znote.debug）")
    ap.add_argument("--activity", default=".MainActivity", help="启动的 Activity")
    ap.add_argument("--runs", type=int, default=20, help="总轮数（含预热）")
    ap.add_argument("--warmup", type=int, default=3, help="预热轮数（丢弃，不计入统计）")
    ap.add_argument("--serial", default=None, help="指定设备（adb serial）")
    args = ap.parse_args()

    adb = find_adb()
    if adb is None:
        print(
            "找不到 adb —— 请安装 Android SDK 的 platform-tools，\n"
            "或在 android/local.properties 里配好 sdk.dir。",
            file=sys.stderr,
        )
        return 2

    # 设备在不在
    try:
        devices = run_adb(adb, ["devices"], args.serial)
    except Exception as e:  # noqa: BLE001
        print(f"adb 调用失败：{e}", file=sys.stderr)
        return 2
    connected = [
        line.split("\t")[0]
        for line in devices.splitlines()[1:]
        if "\tdevice" in line and not line.startswith("*")
    ]
    if not connected:
        print(
            "没有连上的设备 —— 插上手机并允许 USB 调试。\n"
            "（模拟器也行，但**模拟器的数字没有参考意义**，真机才是用户的环境）",
            file=sys.stderr,
        )
        return 2

    print(f"设备: {', '.join(connected)}    包名: {args.package}")
    if args.package.endswith(".debug"):
        print(
            "⚠️ **这是 debug 包** —— 没开 R8 收缩、也没优化，"
            "测出来的数比用户实际用的慢。\n"
            "   要看真数字请装 release 包（--package app.znote）。"
        )

    samples: list[int] = []
    failed = 0
    total = args.runs
    for i in range(total):
        try:
            ms = measure_once(adb, args.package, args.activity, args.serial)
        except Exception as e:  # noqa: BLE001
            failed += 1
            print(f"  第 {i + 1} 轮失败：{e}", file=sys.stderr)
            continue
        if ms is None:
            failed += 1
            print(f"  第 {i + 1} 轮：没解析到 TotalTime（Activity 可能没启动？）")
            continue
        if i >= args.warmup:
            samples.append(ms)
            print(f"  第 {i + 1} 轮: {ms} ms")
        else:
            print(f"  第 {i + 1} 轮: {ms} ms（预热，丢弃）")

    if not samples:
        print(f"\n没有有效样本（失败 {failed} 轮）", file=sys.stderr)
        return 1

    p50 = percentile(samples, 50)
    p95 = percentile(samples, 95)
    worst = max(samples)
    ok = p95 < THRESHOLD_MS

    print("\n──────── 冷启动首帧 ────────")
    print(f"样本: {len(samples)} 轮（丢弃预热 {args.warmup} 轮，失败 {failed} 轮）")
    print(f"p50  = {p50} ms")
    print(f"p95  = {p95} ms")
    print(f"最大 = {worst} ms")
    print(f"A4 判据: p95 < {THRESHOLD_MS} ms → {'✅ 达标' if ok else '❌ 不达标'}")
    if not ok:
        print(
            "\n不达标时先查（`CLAUDE.md` §3.4）：\n"
            "  · 启动路径有没有误触发解密 / 网络请求（§7.2 禁止启动路径联网）\n"
            "  · 首屏有没有一次性把整库读进内存（应分页 + LRU）\n"
            "  · 本项目的首屏只读本地库 → 若已达标就别再优化"
        )
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
