#!/usr/bin/env python3
"""生成应用内更新的版本清单，并（可选）起一个局域网静态服务。

用途（见 `docs/SPEC-update.md` §4.2）：
  1. 计算 APK 的 sha256
  2. 提取 APK **签名证书**的 SHA-256 指纹（与文件哈希是两回事）
  3. 读取 APK 的 versionCode / versionName
  4. 生成 `latest.json`
  5. 起一个静态服务，手机端填 http://<电脑IP>:<端口> 即可「检查更新」

**只依赖 Python 标准库**（与 `tools/` 下其他工具一致）。签名信息只能由
Android SDK 的 `apksigner` 读出 —— 若找不到 SDK 工具，脚本明确报错而不是猜测。

用法：
    python tools/serve_update.py --apk android/app/build/outputs/apk/release/app-release.apk
    python tools/serve_update.py --apk <apk> --port 8000 --notes "阶段 B：唤醒层"
    python tools/serve_update.py --apk <apk> --no-serve      # 只生成清单

⚠️ 生成的 `latest.json` 与 APK **不含任何用户数据** —— 它只是应用二进制的分发元信息。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from datetime import datetime, timezone
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent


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


def build_manifest(apk: Path, sdk: Path, base_url: str, notes: str) -> dict:
    code, name = apk_version(apk, sdk)
    manifest = {
        "versionCode": code,
        "versionName": name,
        "url": f"{base_url.rstrip('/')}/{apk.name}",
        "size": apk.stat().st_size,
        "sha256": file_sha256(apk),
        "certSha256": cert_sha256(apk, sdk),
        "publishedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    }
    if notes:
        manifest["notes"] = notes
    return manifest


def serve(directory: Path, port: int, host: str) -> None:
    handler = partial(SimpleHTTPRequestHandler, directory=str(directory))
    httpd = ThreadingHTTPServer((host, port), handler)
    print(f"[serve] 目录 {directory}")
    print(f"[serve] 本机访问  http://127.0.0.1:{port}/latest.json")
    print(f"[serve] 局域网    http://<本机IP>:{port}/latest.json")
    print("[serve] 手机端：设置 → 更新源 → 填上面的局域网地址 → 检查更新")
    print("[serve] Ctrl+C 停止")
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\n[serve] 已停止")
    finally:
        httpd.server_close()


def local_ip_hint() -> str:
    """尽力猜出本机局域网 IP（仅用于提示）。"""
    import socket

    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("8.8.8.8", 80))  # 不发包，只为选路
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


# ---------------------------------------------------------------- main


def main() -> int:
    ap = argparse.ArgumentParser(description="生成应用内更新的版本清单（可选起本地服务）")
    ap.add_argument("--apk", required=True, type=Path, help="待分发的 APK 路径")
    ap.add_argument("--port", type=int, default=8000, help="静态服务端口（默认 8000）")
    ap.add_argument("--host", default="0.0.0.0", help="监听地址（默认 0.0.0.0 = 局域网可达）")
    ap.add_argument("--notes", default="", help="更新说明（≤200 字）")
    ap.add_argument("--no-serve", action="store_true", help="只生成 latest.json，不起服务")
    args = ap.parse_args()

    apk = args.apk.resolve()
    if not apk.is_file():
        print(f"✗ APK 不存在：{apk}", file=sys.stderr)
        print("  先构建：cd android && JAVA_HOME=... ./gradlew assembleRelease", file=sys.stderr)
        return 1

    sdk = find_sdk_root()
    if sdk is None:
        print("✗ 找不到 Android SDK（设 ANDROID_SDK_ROOT 或 ANDROID_HOME）", file=sys.stderr)
        return 1

    base_url = f"http://{local_ip_hint()}:{args.port}"
    try:
        manifest = build_manifest(apk, sdk, base_url, args.notes)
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
    print(f"  url         = {manifest['url']}")

    if args.no_serve:
        return 0

    serve(apk.parent, args.port, args.host)
    return 0


if __name__ == "__main__":
    sys.exit(main())
