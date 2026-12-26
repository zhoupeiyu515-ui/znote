#!/usr/bin/env python3
"""模拟器「用户操作」冒烟走查 —— 用 adb 模拟手指，把主链路从头到尾走一遍。

**是什么**：不是 JVM 单测，也不是 Compose instrumentation test —— 而是通过
`adb shell input` + `uiautomator dump`，像用户一样点按钮、输入文字，逐屏断言。
每一步都记录耗时；走完打印一张报告。

**覆盖的链路**（和 2026-12-19 手工走查一致）：
    今日空态 → FAB 捕获 → 保存 → 待整理「→ 待办」→ 全部屏搜索（命中/空结果）
    → 详情页「标记完成」→ 更多 → 删除 → 我的 → 回收站 → 恢复

**用法**：
    python tools/walkthrough_smoke.py --serial emulator-5554
    python tools/walkthrough_smoke.py --serial emulator-5554 --reset   # 先 pm clear 清空数据

  --reset: 先 `pm clear app.znote` 再启动（会处理首次启动的「添加小部件」和
  「开启通知胶囊？」两个弹窗）。不带 --reset 则要求 App 当前是「今日」屏空态。

**已知坑（2026-12-19 实测）**：
  - 详情页底部「标记完成 / 更多」按钮下缘三键导航栏：[42,2281][859,2407] 的
    按钮中心 (450,2344) 落在 navigationBars（y≥2298）里，点中心会触发系统
    Home 键。本脚本的 tap 会自动把落进导航栏的 y 往回收 8px（点按钮上缘），
    这只是绕开，不是修复 —— 根因见走查报告。
  - Git Bash 直接跑 adb 时 /sdcard 会被 MSYS 改写成 C:/Program Files/Git/...；
    本脚本用 subprocess 调 adb（不走 shell），不受影响。

只依赖 Python 标准库。
"""

from __future__ import annotations

import argparse
import os
import dataclasses
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

# 2026-12-22 · B6：允许用环境变量指定包名（debug 构建的 applicationId 是 app.znote.debug）
PACKAGE = os.environ.get("ZNOTE_PACKAGE", "app.znote")
ACTIVITY = f"{PACKAGE}/app.znote.MainActivity"
CAPTURE_TEXT = "walkthrough01"

# 找不到 adb 时的兜底（本项目机器的 Android SDK）
ADB_FALLBACKS = [
    r"E:\dev\android-sdk\platform-tools\adb.exe",
    r"C:\Users\wind\AppData\Local\Android\Sdk\platform-tools\adb.exe",
]


def force_utf8() -> None:
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except (AttributeError, ValueError):
            pass


@dataclasses.dataclass
class Node:
    text: str
    cd: str
    bounds: tuple[int, int, int, int]  # x1 y1 x2 y2
    clickable: bool
    cls: str

    @property
    def center(self) -> tuple[int, int]:
        x1, y1, x2, y2 = self.bounds
        return (x1 + x2) // 2, (y1 + y2) // 2

    def __repr__(self) -> str:
        return f"<{self.cls.rsplit('.', 1)[-1]} {self.text!r} {self.cd!r} {self.bounds}>"


_BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


class Driver:
    def __init__(self, adb: str, serial: str):
        self.adb = adb
        self.serial = serial
        self._nav_top: int | None = None
        self.steps: list[tuple[str, bool, str]] = []

    # ---- 低层 ----
    def shell(self, *args: str, timeout: int = 60) -> str:
        r = subprocess.run(
            [self.adb, "-s", self.serial, "shell", *args],
            capture_output=True, timeout=timeout,
        )
        return r.stdout.decode("utf-8", "replace")

    def run_raw(self, *args: str, timeout: int = 60) -> bytes:
        r = subprocess.run(
            [self.adb, "-s", self.serial, *args],
            capture_output=True, timeout=timeout,
        )
        return r.stdout

    def dump(self) -> list[Node]:
        """抓当前界面 UI 树。

        ⚠️ `uiautomator dump` 在界面还在动画 / 输入法显示时会返回
        `ERROR: could not get idle state` 并且**不写新文件** —— 直接 cat 会读到
        上一屏留下的旧 XML（表现：屏幕上是 A 屏，dump 却仍是 B 屏的文字）。
        → 先删旧文件；每次都确认 dump 真的写出新文件；解析失败也重试。
        """
        last_err = ""
        for _ in range(5):
            self.shell("rm", "-f", "/sdcard/window_dump.xml")
            out = self.shell("uiautomator", "dump", "/sdcard/window_dump.xml")
            if "ERROR" in out or "dumped" not in out:
                last_err = out.strip()[:120]
                time.sleep(0.5)
                continue
            raw = self.run_raw("exec-out", "cat", "/sdcard/window_dump.xml")
            try:
                root = ET.fromstring(raw.decode("utf-8", "replace"))
            except ET.ParseError as e:
                last_err = f"uiautomator dump 解析失败: {e}"
                time.sleep(0.5)
                continue
            nodes: list[Node] = []
            for el in root.iter("node"):
                m = _BOUNDS_RE.fullmatch(el.get("bounds", ""))
                if not m:
                    continue
                b = tuple(int(v) for v in m.groups())
                nodes.append(Node(
                    text=el.get("text") or "",
                    cd=el.get("content-desc") or "",
                    bounds=b,
                    clickable=el.get("clickable") == "true",
                    cls=el.get("class") or "",
                ))
            return nodes
        raise RuntimeError(f"uiautomator dump 连续失败: {last_err}")

    def nav_top(self) -> int | None:
        """系统导航栏的顶边 y（从 dumpsys window 的 navigationBars frame 读）。"""
        if self._nav_top is None:
            out = self.shell("dumpsys", "window")
            m = re.search(r"type=navigationBars frame=\[0,(\d+)\]", out)
            self._nav_top = int(m.group(1)) if m else 0
        return self._nav_top

    def tap(self, x: int, y: int) -> None:
        """点屏幕 —— 若点落在系统导航栏里，往回收 8px 点按钮可见的上缘。"""
        nav = self.nav_top() or 0
        if nav and y >= nav:
            y = nav - 8
        self.shell("input", "tap", str(x), str(y))

    def tap_node(self, n: Node) -> None:
        cx, cy = n.center
        self.tap(cx, cy)

    def input_text(self, s: str) -> None:
        # input text 里空格要写 %s
        self.shell("input", "text", s.replace(" ", "%s"))

    def keyevent(self, code: str) -> None:
        self.shell("input", "keyevent", code)

    # ---- 高层 ----
    def wait_for(self, pred, timeout: float = 12.0, what: str = "条件") -> list[Node]:
        t0 = time.time()
        last: list[Node] = []
        while time.time() - t0 < timeout:
            last = self.dump()
            if pred(last):
                return last
            time.sleep(0.4)
        texts = [n.text for n in last if n.text][:12]
        raise AssertionError(f"等不到：{what}（最后看到的文字：{texts}）")

    def find_text(self, sub: str, exact: bool = False) -> Node | None:
        for n in self.dump():
            if (n.text == sub) if exact else (sub in n.text):
                return n
        return None

    def tap_text(self, sub: str, exact: bool = False) -> None:
        hits = [n for n in self.dump()
                if ((n.text == sub) if exact else (sub in n.text))]
        if not hits:
            raise AssertionError(f"界面上找不到文字：{sub!r}")
        # 多个同名时取最靠下的 —— 底部导航 tab 优先于同名标题/分组标签
        drv_node = max(hits, key=lambda n: n.bounds[3])
        self.tap_node(drv_node)

    def step(self, name: str):
        """上下文管理器：记录一步的耗时与失败。"""
        drv = self

        class _Ctx:
            t0 = 0.0

            def __enter__(self_inner):
                self_inner.t0 = time.time()
                print(f"  → {name} ...", end=" ", flush=True)
                return self_inner

            def __exit__(self_inner, exc_type, exc, tb):
                dt = time.time() - self_inner.t0
                ok = exc is None
                drv.steps.append((name, ok, f"{dt:.1f}s"))
                if ok:
                    print(f"✅ {dt:.1f}s")
                else:
                    print(f"❌ {dt:.1f}s: {exc}")
                return False  # 让异常继续往上抛

        return _Ctx()


def pass_onboarding(drv: Driver, timeout: float = 40.0) -> None:
    """走出 S22 首次设置向导（V2.68 起 `--reset` 冷启动后的必经路，V2.70 补进脚本）。

    五步：① 欢迎（开始）→ ② 恢复码（读 12 个词 → 打开「我已抄录」开关 → 下一步
    → 抽查 3 个词：按「第 N 个词」的序号填回刚才的词表 → 下一步）→ ③ 默认类型（跳过）
    → ④ 中继（下一步）→ ⑤ 明文出设备（完成）→ 今日屏。
    """
    words: dict[int, str] = {}
    state = {"toggled": False}
    t0 = time.time()
    last_texts: list[str] = []
    while time.time() - t0 < timeout:
        ns = drv.dump()
        texts = [n.text for n in ns]
        last_texts = texts
        joined = " ".join(texts)
        # 到达今日屏 → 向导走完了
        if any("项到期未完成" in t for t in texts):
            return
        # 首次启动的系统浮层（添加小部件 / 通知胶囊）
        if "暂不" in texts:
            drv.tap_text("暂不", exact=True); time.sleep(0.6); continue
        if "取消" in texts and any("小部件" in t for t in texts):
            drv.tap_text("取消", exact=True); time.sleep(0.6); continue
        # 桌面 Launcher 的「轻触并按住此微件…」添加微件界面（2026-12-20 实测：pm clear
        # 之后的首次启动会弹它，文字是「此微件」不是「小部件」→ 上一行匹配不到）→ 返回键关掉
        if any("此微件" in t for t in texts):
            drv.shell("input", "keyevent", "KEYCODE_BACK"); time.sleep(0.8); continue
        # 记住恢复码词表（抽查态会收起词表，题面只给序号）
        for t in texts:
            m = re.match(r"^(\d+)\.\s*([a-zA-Z]+)\s*$", t.strip())
            if m:
                words[int(m.group(1))] = m.group(2).lower()
        if "开始" in texts:
            drv.tap_text("开始", exact=True); time.sleep(0.8); continue
        if "抽查 3 个词" in joined:
            if not words:
                raise AssertionError("抽查页但没读到恢复码词表（dump 中找不到「N. word」行）")
            positions = []
            for t in texts:
                m = re.match(r"^第\s*(\d+)\s*个词$", t.strip())
                if m:
                    positions.append(int(m.group(1)))
            edits = sorted([n for n in ns if n.cls.endswith("EditText")], key=lambda n: n.bounds[1])
            for e, pos in zip(edits, positions):
                drv.tap_node(e); time.sleep(0.3)
                # ⚠️ 先清空输入框 —— 抽查答错重试时，直接在旧内容后面追加会变成
                #    `hoodhoodhoodhood`（2026-12-22 实测的假失败）。
                drv.shell("input", "keyevent", "KEYCODE_MOVE_END",
                          *(["KEYCODE_DEL"] * 25))
                drv.input_text(words.get(pos, "")); time.sleep(0.25)
            drv.tap_text("下一步", exact=True); time.sleep(0.9)
            state["toggled"] = False   # 若抽查失败会回到抄录态（开关已被取消）→ 允许再开
            continue
        if "我已抄录并妥善保存" in texts:
            if not state["toggled"]:
                row = next(n for n in ns if n.text == "我已抄录并妥善保存")
                sw = [n for n in ns if n.clickable and n.bounds[0] > row.bounds[0]
                      and n.bounds[1] < row.bounds[3] + 40 and n.bounds[3] > row.bounds[1] - 40]
                if sw:
                    drv.tap_node(sw[0]); time.sleep(0.5)
                    state["toggled"] = True
            drv.tap_text("下一步", exact=True); time.sleep(0.8); continue
        if "跳过剩余，直接开始" in texts:
            # V2.76：恢复码之后的步骤（默认类型 / 中继 / 明文出设备）底部多一条
            #        「跳过剩余，直接开始」→ 按默认值收尾直接进今日屏。
            #        ⚠️ 原先第 ③ 步那颗「跳过」已被它取代 —— 脚本必须跟着改，
            #        否则会卡在「默认类型」那步（找不到「跳过」）。
            drv.tap_text("跳过剩余，直接开始", exact=True); time.sleep(1.0); continue
        if "默认类型" in texts and "跳过" in texts:
            # V2.76 之前的安装包（第 ③ 步只有一颗「跳过」）—— 兜底，保证脚本对新旧包都能走完
            drv.tap_text("跳过", exact=True); time.sleep(0.7); continue
        if "明文出设备" in texts:
            drv.tap_text("完成", exact=True); time.sleep(1.0); continue
        if "中继" in texts and "下一步" in texts:
            drv.tap_text("下一步", exact=True); time.sleep(0.7); continue
        time.sleep(0.5)
    raise AssertionError("S22 向导超时没走完（最后看到的文字：" + str(last_texts[:8]) + "）")


def ensure_home(drv: Driver) -> None:
    """回到「今日」屏（点底部今日 tab，或按返回键兜底）。"""
    for _ in range(8):
        texts = [n.text for n in drv.dump()]
        # 「今日屏」的判定：有「N 项到期未完成」这行（V2.61 起眉标 Z-NOTE / TODAY 被去掉）
        if any("项到期未完成" in t for t in texts):
            return
        # 底部 tab 的「今日」离底最近
        cand = [n for n in drv.dump() if n.text == "今日"]
        if cand:
            drv.tap_node(max(cand, key=lambda n: n.bounds[3]))
        else:
            drv.keyevent("KEYCODE_BACK")
        time.sleep(0.6)
    raise AssertionError("回不到今日屏")


def run(drv: Driver, do_reset: bool) -> None:
    print("== Z-Note 模拟器用户操作冒烟走查 ==")
    t_all = time.time()

    if do_reset:
        with drv.step("pm clear + cold start"):
            drv.shell("pm", "clear", PACKAGE)
            drv.shell("am", "start", "-n", ACTIVITY)
            time.sleep(1.5)
            # 首次启动的系统浮层：添加小部件 → 取消；Z-Note 通知胶囊 → 暂不
            for _ in range(8):
                ns = drv.dump()
                texts = {n.text for n in ns}
                if "取消" in texts:
                    drv.tap_node(next(n for n in ns if n.text == "取消"))
                    time.sleep(0.8)
                elif "暂不" in texts:
                    drv.tap_node(next(n for n in ns if n.text == "暂不"))
                    time.sleep(0.8)
                else:
                    break
            # V2.68 起首次启动多了 S22 首次设置向导（欢迎 → 恢复码 → 抽查 → 默认类型 → 中继 → 明文）
            pass_onboarding(drv)
    else:
        drv.shell("am", "start", "-n", ACTIVITY)

    with drv.step("今日屏空态"):
        nodes = drv.wait_for(lambda ns: any("今天没有要做的事" in n.text for n in ns),
                             what="今日空态「今天没有要做的事」")
        texts = [n.text for n in nodes]
        assert "0 条待整理" in " ".join(texts) or any("0 条待整理" in t for t in texts)

    with drv.step("FAB → 「记一条」半屏 → 输入 → 保存"):
        # FAB 没有文字：找底部中央 (x≈540) 的 clickable 圆钮
        fab = None
        for n in drv.dump():
            if not n.clickable:
                continue
            cx, cy = n.center
            if 430 <= cx <= 650 and 2000 <= cy <= 2215:
                fab = n
                break
        assert fab is not None, "找不到中央 FAB"
        drv.tap_node(fab)
        # V2.60：FAB 弹的是「记一条」半屏（ZNoteSheet），不再是全屏 CaptureActivity
        drv.wait_for(lambda ns: any("此刻想写什么？" in n.text for n in ns),
                     what="「记一条」半屏「此刻想写什么？」")
        edit = next(n for n in drv.dump() if n.cls.endswith("EditText"))
        drv.tap_node(edit)
        time.sleep(0.3)
        drv.input_text(CAPTURE_TEXT)
        time.sleep(0.4)
        # V2.122（D77）：输入框右端的「保存」改名「发送」（对话框式输入条）——
        # 走查脚本跟着改；旧包（≤0.23.0）仍是「保存」，两个都认。
        send = next((n for n in drv.dump() if n.text in ("发送", "保存")), None)
        assert send is not None, "记一条半屏里找不到「发送」/「保存」"
        drv.tap_node(send)
        drv.wait_for(lambda ns: any("1 条待整理" in n.text for n in ns),
                     what="保存后「1 条待整理」")

    with drv.step("待整理屏 → 「→ 待办」"):
        drv.tap_text("待整理", exact=True)
        drv.wait_for(lambda ns: any("1 条未分类" in n.text for n in ns),
                     what="待整理「1 条未分类」")
        drv.tap_text("→ 待办")
        drv.wait_for(lambda ns: any("已归入待办" in n.text for n in ns),
                     what="「已归入待办」snackbar")

    with drv.step("回今日屏：待整理归零"):
        ensure_home(drv)
        drv.wait_for(lambda ns: any("0 条待整理" in n.text for n in ns),
                     what="「0 条待整理」")

    with drv.step("全部屏：搜索命中 / 空结果 / 清空"):
        drv.tap_text("全部", exact=True)
        # V2.62：眉标 Z-NOTE / ALL 已去掉 → 用搜索槽的占位文字认「全部屏」
        drv.wait_for(lambda ns: any("搜索正文" in n.text for n in ns), what="全部屏")
        edit = next(n for n in drv.dump() if n.cls.endswith("EditText"))
        drv.tap_node(edit)
        time.sleep(0.3)
        drv.input_text("walkthrough")
        drv.wait_for(lambda ns: any("「walkthrough」· 1 条" in n.text for n in ns),
                     what="搜索命中 1 条")
        drv.keyevent("KEYCODE_MOVE_END")
        for _ in range(len("walkthrough")):
            drv.keyevent("KEYCODE_DEL")
        drv.wait_for(lambda ns: any("1 条 · 最近更新" in n.text for n in ns),
                     what="清空搜索后回到 1 条")
        drv.input_text("zzznoexist")
        drv.wait_for(lambda ns: any("没找到匹配的内容" in n.text for n in ns),
                     what="空结果态")
        drv.keyevent("KEYCODE_MOVE_END")
        for _ in range(len("zzznoexist")):
            drv.keyevent("KEYCODE_DEL")
        time.sleep(0.5)

    with drv.step("详情页：标记完成"):
        hit = drv.find_text(CAPTURE_TEXT)
        assert hit is not None, "列表里找不到 walkthrough01"
        drv.tap_node(hit)
        drv.wait_for(lambda ns: any("状态" == n.text for n in ns), what="详情页")
        drv.tap_text("标记完成")
        drv.wait_for(lambda ns: any("已更新状态" in n.text for n in ns),
                     what="「已更新状态」snackbar")
        drv.wait_for(lambda ns: any("完成" == n.text for n in ns), what="状态=完成")

    with drv.step("详情页：更多 → 删除"):
        # Snackbar（有「撤销」动作）会占住底部按钮一段时间，等它让位再点
        drv.wait_for(lambda ns: any(n.text == "更多" for n in ns), timeout=20,
                     what="「更多」按钮重新出现")
        drv.tap_text("更多")
        drv.wait_for(lambda ns: any("删除" == n.text for n in ns), what="更多菜单")
        drv.tap_text("删除")
        drv.wait_for(lambda ns: any("已删除" in n.text for n in ns),
                     what="「已删除」snackbar")

    with drv.step("我的 → 回收站 → 恢复"):
        drv.tap_text("我的", exact=True)
        drv.wait_for(lambda ns: any("回收站" in n.text for n in ns), what="我的屏")
        drv.tap_text("回收站")
        drv.wait_for(lambda ns: any("删除的内容会留在回收站：3 天内高亮显示" in n.text for n in ns),
                     what="回收站页")
        assert any(CAPTURE_TEXT in n.text for n in drv.dump()), "回收站里没有 walkthrough01"
        drv.tap_text("恢复")
        drv.wait_for(lambda ns: any("已恢复" in n.text for n in ns), what="「已恢复」snackbar")
        drv.wait_for(lambda ns: any("回收站是空的" in n.text for n in ns), what="回收站空态")

    with drv.step("我的 → 唤醒与提醒（S15）"):
        # 2026-12-22 · B6：走查覆盖 S15。回收站页按返回 → 我的 → 进「唤醒与提醒」。
        drv.keyevent("KEYCODE_BACK")
        drv.wait_for(lambda ns: any("唤醒与提醒" in n.text for n in ns), what="回到我的屏")
        drv.tap_text("唤醒与提醒")
        # 首次进本屏会自动请求一次通知权限（B1）→ 系统弹窗出现就点允许（中文/英文两种文案都认）
        allow_texts = {"允许", "Allow"}
        ok = False
        deadline = time.time() + 15
        while time.time() < deadline:
            ns = drv.dump()
            texts = {n.text for n in ns}
            btn = next((n for n in ns if n.text in allow_texts), None)
            if btn is not None:
                drv.tap_node(btn)
                time.sleep(0.9)
                continue
            if (any("本地到期提醒" in t for t in texts) and any("到期提醒" in t for t in texts)
                    and any("提醒时间" in t for t in texts)):   # C2：可调时间控件
                ok = True
                break
            time.sleep(0.5)
        assert ok, "没到「唤醒与提醒」屏（S15）"
        # 返回「我的」（列表可滚动 → 用屏内一定可见的「类型管理」判定已回来）
        drv.keyevent("KEYCODE_BACK")
        drv.wait_for(lambda ns: any("类型管理" in n.text for n in ns), what="回到我的屏")

    with drv.step("我的 → 捕获入口（S14）"):
        # 2026-12-22 · B6：走查覆盖设置子页（S14 捕获入口设置）
        drv.tap_text("捕获入口")
        drv.wait_for(lambda ns: any("6 个入口都能在 2 次交互内记一条" in n.text for n in ns),
                     what="捕获入口设置页")
        drv.keyevent("KEYCODE_BACK")
        drv.wait_for(lambda ns: any("类型管理" in n.text for n in ns), what="回到我的屏")

    with drv.step("我的 → 关于与更新（S20）"):
        # 2026-12-22 · B6：覆盖关于与更新页（只读版本信息，不触发联网检查）
        # 「关于与更新」在列表下方 → 先上滑；找不到就再滑
        for _ in range(3):
            if any("关于与更新" in n.text for n in drv.dump()):
                break
            drv.shell("input", "swipe", "540", "1900", "540", "700", "250")
            time.sleep(0.6)
        drv.tap_text("关于与更新")
        drv.wait_for(lambda ns: any("当前版本" in n.text for n in ns), what="关于与更新屏（S20）")
        drv.keyevent("KEYCODE_BACK")
        drv.wait_for(lambda ns: any("关于与更新" in n.text for n in ns), what="回到我的屏")

    print()
    ok = sum(1 for _, s, _ in drv.steps if s)
    print(f"== 走查报告：{ok}/{len(drv.steps)} 步通过 · 总耗时 {time.time() - t_all:.1f}s ==")
    for name, s, dt in drv.steps:
        print(f"  {'✅' if s else '❌'} {dt:>6}  {name}")


def main() -> int:
    force_utf8()
    ap = argparse.ArgumentParser(description="Z-Note 模拟器用户操作冒烟走查")
    ap.add_argument("--serial", default="emulator-5554", help="adb 设备序列号")
    ap.add_argument("--reset", action="store_true", help="先 pm clear 清空数据（会重走首次弹窗）")
    args = ap.parse_args()

    adb = shutil.which("adb") or next((p for p in ADB_FALLBACKS if __import__("os").path.exists(p)), None)
    assert adb, "找不到 adb，请把 Android SDK platform-tools 加进 PATH 或用 --adb 指定"
    drv = Driver(adb, args.serial)
    run(drv, args.reset)
    return 0


if __name__ == "__main__":
    sys.exit(main())
