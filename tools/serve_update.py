#!/usr/bin/env python3
"""生成应用内更新的版本清单，并（可选）起一个局域网静态服务。

用途（见 `docs/SPEC-update.md` §4.2 / §4.5）：
  1. 计算 APK 的 sha256
  2. 提取 APK **签名证书**的 SHA-256 指纹（与文件哈希是两回事）
  3. 读取 APK 的 versionCode / versionName
  4. 生成 `latest.json`
  5. 起一个静态服务（TCP），**并在同一端口上开 UDP 广播应答** ——
     手机点「检查更新」时自动找到本机，**不需要手填 IP**

**只依赖 Python 标准库**（与 `tools/` 下其他工具一致）。签名信息只能由
Android SDK 的 `apksigner` 读出 —— 若找不到 SDK 工具，脚本明确报错而不是猜测。

用法：
    python tools/serve_update.py --apk android/app/build/outputs/apk/release/app-release.apk
    python tools/serve_update.py --apk <apk> --port 8000 --notes "阶段 B：唤醒层"
    python tools/serve_update.py --apk <apk> --no-serve      # 只生成清单
    python tools/serve_update.py --apk <apk> --no-discovery   # 不开 UDP 自动发现

⚠️ 生成的 `latest.json` 与 APK **不含任何用户数据** —— 它只是应用二进制的分发元信息。

⚠️ **清单里的 `url` 是相对路径**（如 `app-release.apk`）—— 因为提供方可能有多块网卡，
    而手机能连上的那块**未必是默认路由那块**；写死绝对 URL 会让下载指向连不上的地址。
    客户端用「它实际连上的那个源」解析（SPEC-update §3.1.1）。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import threading
from datetime import datetime, timezone
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent

# ---------------------------------------------------------------- 自动发现协议
# 手机发来的探测包内容（SPEC-update §4.5）
DISCOVER_PROBE = b"ZNOTE-UPDATE-DISCOVER/1"

# 回应里的应用标识 —— 避免把局域网里别的服务误认成更新源
DISCOVER_APP_ID = "znote"


# ---------------------------------------------------------------- SDK 工具定位


def find_sdk_root() -> Path | None:
    """按优先级找 Android SDK 根目录。"""
    for env in ("ANDROID_SDK_ROOT", "ANDROID_HOME"):
        v = os.environ.get(env)
        if v and Path(v).is_dir():
            return Path(v)

    local = REPO_ROOT / "android" / "local.properties"
    if local.is_file():
        m = re.search(r"^sdk\.dir\s*=\s*(.+)$", local.read_text(encoding="utf-8"), re.M)
        if m:
            # local.properties 里 Windows 路径是 Gradle 转义形式：C\:\\Users\\...
            # 逐级反转义：先 \\ → \，再 \: → :
            raw = m.group(1).strip().replace("\\\\", "\\").replace("\\:", ":")
            p = Path(raw)
            if p.is_dir():
                return p
    return None


def find_build_tool(sdk: Path, stem: str) -> Path | None:
    """在 build-tools 下找指定工具的最新版本（apksigner / aapt2）。"""
    bt = sdk / "build-tools"
    if not bt.is_dir():
        return None

    def vkey(p: Path):
        return [int(x) if x.isdigit() else 0 for x in re.split(r"[.\-]", p.name)]

    for d in sorted((p for p in bt.iterdir() if p.is_dir()), key=vkey, reverse=True):
        for cand in (d / f"{stem}.bat", d / f"{stem}.exe", d / stem):
            if cand.exists():
                return cand
    return None


def java_env() -> dict[str, str]:
    """构造子进程环境，必要时补上 JAVA_HOME。

    ⚠️ `apksigner.bat` 是 Java 包装脚本 —— **没有 JAVA_HOME 会直接 exit 1**，
    而本机的 `java` 不在 PATH 上（见 `docs/HANDOFF.md` §5）。
    """
    env = os.environ.copy()
    if env.get("JAVA_HOME"):
        return env

    candidates = []
    for base in (os.environ.get("PROGRAMFILES"), os.environ.get("LOCALAPPDATA")):
        if base:
            candidates.append(Path(base) / "Android" / "Android Studio" / "jbr")
    candidates.append(Path(r"C:\Program Files\Android\Android Studio\jbr"))

    for c in candidates:
        if (c / "bin").is_dir():
            env["JAVA_HOME"] = str(c)
            return env

    java = shutil.which("java")
    if java:
        env["JAVA_HOME"] = str(Path(java).resolve().parent.parent)
    return env


def run_tool(tool: Path, args: list[str]) -> str:
    """跑 SDK 工具并返回 stdout。Windows 下 .bat 需要经 cmd /c。"""
    if os.name == "nt" and tool.suffix.lower() == ".bat":
        cmd = ["cmd", "/c", str(tool), *args]
    else:
        cmd = [str(tool), *args]
    p = subprocess.run(
        cmd,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        env=java_env(),
    )
    if p.returncode != 0:
        raise RuntimeError(
            f"{tool.name} 失败（exit {p.returncode}）："
            f"{(p.stderr or p.stdout).strip()[:400]}\n"
            "  提示：apksigner 是 Java 包装脚本，需要 JAVA_HOME —— "
            '设 JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"'
        )
    return p.stdout


# ---------------------------------------------------------------- 提取元信息


def file_sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def cert_sha256(apk: Path, sdk: Path) -> str:
    """APK **签名证书**的 SHA-256 指纹（小写 hex、无分隔符）。"""
    tool = find_build_tool(sdk, "apksigner")
    if tool is None:
        raise RuntimeError(
            "找不到 apksigner —— 无法读取 APK 的签名证书指纹。\n"
            "请确认已安装 Android SDK 且存在 build-tools，或设置 ANDROID_SDK_ROOT。\n"
            "（证书指纹是更新机制的关键校验项：没有它就无法确认下载的包没被换掉。）"
        )
    out = run_tool(tool, ["verify", "--print-certs", str(apk)])
    m = re.search(r"certificate SHA-256 digest:\s*([0-9a-fA-F]+)", out)
    if not m:
        raise RuntimeError("apksigner 输出里找不到证书 SHA-256 指纹 —— APK 是否已签名？")
    return m.group(1).lower()


def apk_version(apk: Path, sdk: Path) -> tuple[int, str]:
    """从 APK 读出 versionCode / versionName。"""
    tool = find_build_tool(sdk, "aapt2")
    if tool is None:
        raise RuntimeError("找不到 aapt2 —— 无法读取 APK 的版本号。")
    out = run_tool(tool, ["dump", "badging", str(apk)])
    m = re.search(r"versionCode='(\d+)'", out)
    v = re.search(r"versionName='([^']*)'", out)
    if not m:
        raise RuntimeError("aapt2 输出里找不到 versionCode。")
    return int(m.group(1)), (v.group(1) if v else "")


# ---------------------------------------------------------------- 清单与服务


def build_manifest(apk: Path, sdk: Path, notes: str, url_prefix: str = "") -> dict:
    code, name = apk_version(apk, sdk)
    # ⚠️ **相对路径，不是绝对 URL** —— 见 SPEC-update §3.1.1。
    #    提供方可能有多块网卡（WiFi / 有线 / VPN / 虚拟网卡），
    #    手机能连上的那块**未必是默认路由那块** → 写死绝对 URL 会让下载指向连不上的地址。
    #    客户端用「它实际连上的那个源」解析这个相对路径。
    #    `url_prefix` 用于发布到中继时对上 R2 的 key（如 `apk`）。
    #    ⚠️ 前缀**不带前导斜杠**（Git Bash 会把 `/apk` 路径转换掉）。
    prefix = url_prefix.strip().strip("/")
    url = f"{prefix}/{apk.name}" if prefix else apk.name
    manifest = {
        "versionCode": code,
        "versionName": name,
        "url": url,
        "size": apk.stat().st_size,
        "sha256": file_sha256(apk),
        "certSha256": cert_sha256(apk, sdk),
        "publishedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    }
    if notes:
        manifest["notes"] = notes
    return manifest


# ---------------------------------------------------------------- 自动发现


def local_ipv4_addresses() -> list[str]:
    """
    本机的**全部 IPv4**（排除回环）。

    ⚠️ 为什么要全部而不是一个：提供方可能同时挂着 WiFi / 有线 / VPN / 虚拟网卡，
    而手机**能连上的那个未必是默认路由的那个**（SPEC-update §4.5）。
    手机端挨个试探即可 —— 试错成本只是几次超时。
    """
    addrs: set[str] = set()

    # ① 主机名解析 —— Windows 上通常给出局域网网卡地址
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            addr = info[4][0]
            if addr and not addr.startswith("127."):
                addrs.add(addr)
    except OSError:
        pass

    # ② 默认出口网卡 —— UDP connect 不发包，只为让内核选路
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            s.settimeout(0.2)
            s.connect(("8.8.8.8", 80))
            addr = s.getsockname()[0]
            if addr and not addr.startswith("127."):
                addrs.add(addr)
        finally:
            s.close()
    except OSError:
        pass

    return sorted(addrs)


def serve_discovery(port: int, stop: threading.Event) -> None:
    """
    UDP 广播应答线程（SPEC-update §4.5）。

    手机发 `ZNOTE-UPDATE-DISCOVER/1` 广播包 → 这里回一份 JSON，
    内容是本机的全部 IPv4 + HTTP 端口。

    ⚠️ **UDP 与 TCP 同端口不冲突** —— 协议不同，内核各管一套。
    ⚠️ 端口被占用时**只警告不退出** —— 自动发现是锦上添花，
       HTTP 服务才是主线（手填地址仍可用）。
    """
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    except OSError:
        pass
    try:
        sock.bind(("0.0.0.0", port))
    except OSError as e:
        print(f"[discover] ⚠️ UDP {port} 绑定失败（{e}）—— 自动发现不可用，手填地址仍可", file=sys.stderr)
        return
    sock.settimeout(1.0)

    print(f"[discover] 已监听 UDP {port} —— 手机点「检查更新」即可找到本机")
    try:
        while not stop.is_set():
            try:
                data, addr = sock.recvfrom(2048)
            except socket.timeout:
                continue
            except OSError:
                break
            if data.strip() != DISCOVER_PROBE:
                continue
            # ⚠️ **必须打印** —— 「手机找不到本机」有两种完全不同的原因
            #    （探测包根本没到 / 到了但应答没回去），没有这行日志就分不清。
            #    flush 是必须的：后台运行时 stdout 是全缓冲的，不 flush 就看不到。
            print(f"[discover] 收到探测包 from {addr[0]}:{addr[1]}", flush=True)
            payload = json.dumps(
                {
                    "app": DISCOVER_APP_ID,
                    "port": port,
                    "ips": local_ipv4_addresses(),
                }
            ).encode("utf-8")
            try:
                sock.sendto(payload, addr)
            except OSError:
                pass
    finally:
        sock.close()


# ---------------------------------------------------------------- 服务


def serve(directory: Path, port: int, host: str, discovery: bool) -> None:
    handler = partial(SimpleHTTPRequestHandler, directory=str(directory))
    httpd = ThreadingHTTPServer((host, port), handler)

    ips = local_ipv4_addresses()
    print(f"[serve] 目录 {directory}")
    print(f"[serve] 本机访问  http://127.0.0.1:{port}/latest.json")
    for ip in ips:
        print(f"[serve] 局域网    http://{ip}:{port}/latest.json")
    if discovery:
        print("[serve] 自动发现  已开启 —— 手机端直接点「检查更新」即可，无需填地址")
        print("[serve] ⚠️ 若手机找不到本机，多半是 **Windows 防火墙拦了 Python 的入站 UDP**")
        print("[serve]    → 允许 Python 通过「专用网络」防火墙，或改用上面的地址手填")
    else:
        print("[serve] 自动发现  已关闭 —— 手机端需手动填写上面的地址")
    print("[serve] Ctrl+C 停止")

    stop = threading.Event()
    disco_thread = None
    if discovery:
        disco_thread = threading.Thread(
            target=serve_discovery, args=(port, stop), daemon=True
        )
        disco_thread.start()

    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\n[serve] 已停止")
    finally:
        stop.set()
        if disco_thread is not None:
            disco_thread.join(timeout=2.0)
        httpd.server_close()


# ---------------------------------------------------------------- main


def force_utf8_output() -> None:
    """
    强制 stdout / stderr 用 UTF-8。

    ⚠️ **Windows 控制台默认是 GBK（cp936）** —— 打印 `⚠️`（U+26A0）这种字符会
    直接抛 `UnicodeEncodeError` **让整个脚本崩掉**。
    这不是理论风险：本脚本的服务路径上就有一行 `⚠️` 提示防火墙，
    在默认编码的 cmd / PowerShell 里跑会**起服务失败**。

    `errors="replace"` 是第二道保险 —— 万一还有别的字符不认识，也只是显示成 `?`，
    而不是把脚本干掉。
    """
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except (AttributeError, ValueError):
            pass
    if os.name == "nt":
        try:
            import ctypes

            # 65001 = UTF-8 代码页 —— 让控制台按 UTF-8 解释我们写出去的字节
            ctypes.windll.kernel32.SetConsoleOutputCP(65001)
            ctypes.windll.kernel32.SetConsoleCP(65001)
        except Exception:
            pass


def main() -> int:
    force_utf8_output()
    ap = argparse.ArgumentParser(description="生成应用内更新的版本清单（可选起本地服务）")
    ap.add_argument("--apk", required=True, type=Path, help="待分发的 APK 路径")
    ap.add_argument("--port", type=int, default=8000, help="静态服务端口（默认 8000）")
    ap.add_argument("--host", default="0.0.0.0", help="监听地址（默认 0.0.0.0 = 局域网可达）")
    ap.add_argument(
        "--notes",
        default="",
        help="更新说明（**多行**：用 \\n 分隔；每行在 App 里渲染成一个条目）",
    )
    ap.add_argument(
        "--notes-file",
        type=Path,
        default=None,
        help="从文件读更新说明（**多行的推荐写法** —— 命令行传多行不方便）",
    )
    ap.add_argument("--no-serve", action="store_true", help="只生成 latest.json，不起服务")
    ap.add_argument(
        "--no-discovery",
        action="store_true",
        help="不开 UDP 广播自动发现（手机端需手动填地址）",
    )
    ap.add_argument(
        "--url-prefix",
        default="",
        help="清单里 url 的路径前缀，**相对源根**（发布到中继时用 apk，对上 R2 的 key）",
    )
    args = ap.parse_args()

    # ---- 更新说明（notes）----
    # ⚠️ **多行是常态** —— App 的「发现新版本」弹窗按行渲染成一个条目
    #    （SPEC-update §8.2）→ 命令行传多行不方便 → 推荐用 `--notes-file`。
    #    `--notes` 里的字面 `\n` 也转成真换行。
    notes = args.notes.replace("\\n", "\n").strip()
    if args.notes_file is not None:
        if not args.notes_file.is_file():
            print(f"✗ 更新说明文件不存在：{args.notes_file}", file=sys.stderr)
            return 1
        notes = args.notes_file.read_text(encoding="utf-8").strip()

    apk = args.apk.resolve()
    if not apk.is_file():
        print(f"✗ APK 不存在：{apk}", file=sys.stderr)
        print("  先构建：cd android && JAVA_HOME=... ./gradlew assembleRelease", file=sys.stderr)
        return 1

    sdk = find_sdk_root()
    if sdk is None:
        print("✗ 找不到 Android SDK（设 ANDROID_SDK_ROOT 或 ANDROID_HOME）", file=sys.stderr)
        return 1

    # ⚠️ **拒绝被 shell 路径转换过的前缀** —— Git Bash（MSYS）会把以 `/` 开头的
    #    参数当成路径转换掉（`/apk` → `C:/Program Files/Git/apk`），
    #    结果会生成一个指向本机目录的坏 URL。
    #    → 前缀一律**不带前导斜杠**（`apk` 而不是 `/apk`）——
    #      客户端解析相对路径时两种写法等价（SPEC §3.1.1）。
    if args.url_prefix and (":" in args.url_prefix or " " in args.url_prefix):
        print(
            "✗ --url-prefix 看起来被 shell 路径转换了 —— "
            "请**不要带前导斜杠**（例如 --url-prefix apk）",
            file=sys.stderr,
        )
        return 1

    try:
        manifest = build_manifest(apk, sdk, notes, args.url_prefix)
    except RuntimeError as e:
        print(f"✗ {e}", file=sys.stderr)
        return 1

    out = apk.parent / "latest.json"
    out.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    print("[manifest] 已生成", out)
    print(f"  versionCode = {manifest['versionCode']}   versionName = {manifest['versionName']}")
    print(f"  size        = {manifest['size'] / 1e6:.1f} MB")
    print(f"  sha256      = {manifest['sha256']}")
    print(f"  certSha256  = {manifest['certSha256']}")
    # ⚠️ 清单里是**相对路径**（SPEC-update §3.1.1）—— 这里打印绝对形式供人工使用
    print(f"  url         = {manifest['url']}  （相对路径，客户端按实际连上的源解析）")
    for ip in local_ipv4_addresses():
        print(f"               → http://{ip}:{args.port}/{manifest['url']}")

    if args.no_serve:
        return 0

    serve(apk.parent, args.port, args.host, discovery=not args.no_discovery)
    return 0


if __name__ == "__main__":
    sys.exit(main())
