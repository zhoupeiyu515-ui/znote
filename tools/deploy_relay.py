#!/usr/bin/env python3
"""部署 Z-Note 更新中继到 Cloudflare —— **一条命令走完**。

**它做什么**（按顺序）：

1. 检查 `wrangler` 登录状态 —— 没登录就**停下来**并告诉用户怎么登录
2. 创建 R2 桶（已存在则跳过）
3. 部署 Worker（`wrangler deploy`）
4. 用 `serve_update.py` 生成版本清单（`latest.json`）
5. 把清单与 APK 上传到 R2
6. 把中继地址写进 `android/local.properties` 的 `relay.updateUrl`
   → **下一个构建出来的 APK 自带这个固定地址**（客户端不用配置任何东西）
7. 端到端自检：拉清单 → 按清单的相对路径下载 APK → 校验 sha256

**用法**：

    python tools/deploy_relay.py                    # 完整流程
    python tools/deploy_relay.py --skip-deploy      # 只重新上传（Worker 没改时）
    python tools/deploy_relay.py --apk <path>       # 指定 APK（默认用 release 产物）

**前置条件**：Zpy 的 Cloudflare 账号 —— `cd relay && npx wrangler login`（浏览器授权，一次就够）。

⚠️ **只依赖 Python 标准库**（与 `tools/` 下其他工具一致）。
"""

from __future__ import annotations

import argparse
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
RELAY_DIR = REPO_ROOT / "relay"
LOCAL_PROPERTIES = REPO_ROOT / "android" / "local.properties"

WORKER_NAME = "znote-relay"
BUCKET_NAME = "znote-updates"
APK_CONTENT_TYPE = "application/vnd.android.package-archive"


def force_utf8_output() -> None:
    """Windows 控制台默认 GBK —— 打印 `✅` 会抛 UnicodeEncodeError 让脚本崩掉。"""
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except (AttributeError, ValueError):
            pass


def npx() -> str:
    """`npx` 的可执行名（Windows 上是 `npx.cmd`）。"""
    return "npx.cmd" if os.name == "nt" else "npx"


def run(args: list[str], cwd: Path, capture: bool = True) -> subprocess.CompletedProcess[str]:
    """跑一条命令 —— 失败时把输出打出来再抛。"""
    print(f"  $ {' '.join(args)}")
    proc = subprocess.run(
        args,
        cwd=str(cwd),
        capture_output=capture,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if proc.returncode != 0:
        sys.stderr.write((proc.stdout or "") + (proc.stderr or ""))
        raise SystemExit(f"命令失败（退出码 {proc.returncode}）：{' '.join(args)}")
    return proc


def ensure_logged_in() -> None:
    """没登录就直接停 —— 别让用户等到 deploy 中途才发现。"""
    proc = subprocess.run(
        [npx(), "wrangler", "whoami"],
        cwd=str(RELAY_DIR),
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if proc.returncode != 0 or "not authenticated" in (proc.stdout + proc.stderr).lower():
        print("❌ wrangler 未登录。请先执行：")
        print("     cd E:/claude/Z-Note/relay && npx wrangler login")
        raise SystemExit(1)
    who = (proc.stdout or "").strip().splitlines()
    print(f"✅ 已登录：{who[0] if who else '(账号信息见上)'}")


def ensure_bucket() -> None:
    """建桶 —— **已存在**才算成功；其他失败必须报出来（别把失败当「已存在」）。"""
    proc = subprocess.run(
        [npx(), "wrangler", "r2", "bucket", "create", BUCKET_NAME],
        cwd=str(RELAY_DIR),
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if proc.returncode == 0:
        print(f"✅ R2 桶已创建：{BUCKET_NAME}")
        return

    out = (proc.stdout or "") + (proc.stderr or "")
    lowered = out.lower()
    if "already exists" in lowered:
        print(f"✅ R2 桶已存在（跳过）：{BUCKET_NAME}")
        return

    # ⚠️ **别把失败当「已存在」** —— 2026-11-11 踩过：
    #    账号没开通 R2 时，create 失败但错误里**没有** "already exists"，
    #    一旦含糊处理就会一路错到 deploy 才炸。
    if "10042" in out or "enable r2" in lowered:
        raise SystemExit(
            "❌ **R2 服务未在该 Cloudflare 账号开通**。\n"
            "   请打开 Cloudflare Dashboard → 左侧「R2」→ 点「Enable R2 / 启用 R2」\n"
            "   （免费额度，无需绑卡；只需一次性确认条款）\n"
            "   开通后重跑本脚本。"
        )
    if "10021" in out or "name is not unique" in lowered:
        raise SystemExit(
            f"❌ 桶名 `{BUCKET_NAME}` **已被别的账号占用**（R2 桶名全局唯一）。\n"
            "   请改 `relay/wrangler.toml` 的 `bucket_name` 与 `preview_bucket_name`。"
        )
    sys.stderr.write(out)
    raise SystemExit(f"❌ 创建 R2 桶失败：{BUCKET_NAME}")


def deploy() -> str:
    """部署 Worker，返回它的公网地址。"""
    proc = subprocess.run(
        [npx(), "wrangler", "deploy"],
        cwd=str(RELAY_DIR),
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    # ⚠️ wrangler 把人类可读输出写到 **stderr** —— 两边都要看
    out = (proc.stdout or "") + (proc.stderr or "")
    if proc.returncode != 0:
        if "workers.dev subdomain" in out or "register a workers.dev" in out:
            raise SystemExit(
                "❌ **workers.dev 子域未注册**（每个账号第一次部署到 workers.dev 时要设一次）。\n"
                "   请打开 Cloudflare Dashboard → Workers & Pages → 首次进入时按提示设置子域名，\n"
                "   或直接访问 https://dash.cloudflare.com/<你的账号ID>/workers/subdomain\n"
                "   设完重跑本脚本。"
            )
        sys.stderr.write(out)
        raise SystemExit(f"❌ 部署失败（退出码 {proc.returncode}）")
    # wrangler 会打印 `https://znote-relay.<sub>.workers.dev`
    match = re.search(r"https://[a-z0-9.-]+\.workers\.dev", out)
    if not match:
        sys.stderr.write(out)
        raise SystemExit("❌ 没能从 deploy 输出里解析出 workers.dev 地址")
    url = match.group(0).rstrip("/")
    print(f"✅ 已部署：{url}")
    return url


def generate_manifest(apk: Path) -> Path:
    """复用 `serve_update.py` 生成清单（同一份代码 → 清单格式不会漂移）。"""
    run(
        [sys.executable, str(REPO_ROOT / "tools" / "serve_update.py"), "--apk", str(apk), "--no-serve"],
        cwd=REPO_ROOT,
    )
    manifest = apk.parent / "latest.json"
    if not manifest.exists():
        raise SystemExit(f"❌ 清单没生成：{manifest}")
    return manifest


def upload(key: str, path: Path, content_type: str) -> None:
    run(
        [
            npx(), "wrangler", "r2", "object", "put",
            f"{BUCKET_NAME}/{key}",
            "--file", str(path),
            "--content-type", content_type,
        ],
        cwd=RELAY_DIR,
    )


def write_local_properties(url: str) -> None:
    """把地址写进 `android/local.properties` → **构建期注入**（客户端零配置）。"""
    line = f"relay.updateUrl={url}"
    if LOCAL_PROPERTIES.exists():
        lines = LOCAL_PROPERTIES.read_text(encoding="utf-8").splitlines()
        lines = [l for l in lines if not l.strip().startswith("relay.updateUrl=")]
    else:
        lines = []
    lines.append(line)
    LOCAL_PROPERTIES.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"✅ 已写入 {LOCAL_PROPERTIES.relative_to(REPO_ROOT)}：{line}")
    print("   ⚠️ **需要重新构建 APK 才会带上这个地址** → android/ 下跑 ./gradlew assembleRelease")


def self_check(url: str, manifest_path: Path, apk: Path) -> None:
    """端到端自检 —— 拉清单 → 按相对路径下载 → 校验 sha256。"""
    import hashlib
    import json
    import urllib.request

    print("\n── 端到端自检 ──")
    with urllib.request.urlopen(f"{url}/latest.json", timeout=20) as r:
        manifest = json.loads(r.read().decode("utf-8"))
    print(f"  清单：versionCode={manifest['versionCode']} versionName={manifest['versionName']}")

    # ⚠️ **按清单里的相对路径解析**（与客户端同一套逻辑）→ 验证中继真的能提供它
    relative = manifest["url"]
    if relative.startswith(("http://", "https://")):
        download_url = relative
    else:
        download_url = f"{url}/{relative.lstrip('/')}"
    print(f"  下载：{download_url}")

    with urllib.request.urlopen(download_url, timeout=120) as r:
        payload = r.read()
    actual = hashlib.sha256(payload).hexdigest()
    if actual != manifest["sha256"]:
        raise SystemExit(f"❌ sha256 不一致\n     清单={manifest['sha256']}\n     实际={actual}")
    print(f"  sha256 一致 ✅（{len(payload) / 1024 / 1024:.1f} MB）")


def main() -> int:
    force_utf8_output()
    ap = argparse.ArgumentParser(description="部署 Z-Note 更新中继到 Cloudflare")
    ap.add_argument(
        "--apk",
        type=Path,
        default=REPO_ROOT / "android" / "app" / "build" / "outputs" / "apk" / "release" / "app-release.apk",
        help="要分发的 APK（默认 release 产物）",
    )
    ap.add_argument("--skip-deploy", action="store_true", help="只重新上传，不重新部署 Worker")
    args = ap.parse_args()

    apk = args.apk.resolve()
    if not apk.exists():
        raise SystemExit(f"❌ 找不到 APK：{apk}\n   先构建：cd android && ./gradlew assembleRelease")

    print("── 1/6 检查登录 ──")
    ensure_logged_in()

    url = None
    if not args.skip_deploy:
        print("\n── 2/6 创建 R2 桶 ──")
        ensure_bucket()
        print("\n── 3/6 部署 Worker ──")
        url = deploy()
    else:
        print("\n── 2~3/6 跳过建桶与部署 ──")

    print("\n── 4/6 生成版本清单 ──")
    manifest = generate_manifest(apk)

    print("\n── 5/6 上传到 R2 ──")
    upload("latest.json", manifest, "application/json")
    upload(f"apk/{apk.name}", apk, APK_CONTENT_TYPE)

    print("\n── 6/6 写入本地配置 ──")
    if url is None:
        url = read_deployed_url()
    write_local_properties(url)

    print("\n── 自检 ──")
    self_check(url, manifest, apk)

    print(f"\n✅ 全部完成。中继地址：{url}")
    print("   下一步：cd android && ./gradlew assembleRelease → 装到手机 → 进「关于与更新」页应自动检查")
    return 0


def read_deployed_url() -> str:
    """`--skip-deploy` 时从已有部署里读地址。"""
    proc = run([npx(), "wrangler", "deploy", "--dry-run"], cwd=RELAY_DIR)
    out = (proc.stdout or "") + (proc.stderr or "")
    match = re.search(r"https://[a-z0-9.-]+\.workers\.dev", out)
    if not match:
        raise SystemExit("❌ 读不到已部署的地址 —— 请去掉 --skip-deploy 完整跑一次")
    return match.group(0).rstrip("/")


if __name__ == "__main__":
    sys.exit(main())
