#!/usr/bin/env bash
# 真机验证「应用内更新」全链路 —— **解锁后全自动跑完**。
#
# ## 为什么需要它
#
# vivo 的 `adb install` 会弹确认框（锁屏时弹不出来 → 系统直接判「用户拒绝」），
# 而「App 内更新」这条路**不经过** vivo 的安装确认拦截：
# App 自己提交 install session → 系统发回执广播 → 我们把「确认安装页」拉起来。
#
# ## 流程
#
# 1. 等手机解锁（唯一需要人的一步）
# 2. 手机上装 v9（含「安装确认」修复 + 兜底按钮 + 诊断日志）
# 3. 起本地更新服务（清单 versionCode 抬高到 10，APK 仍是 v9）
# 4. App 内点「检查更新 → 下载并安装」→ v9 的 receiver 收到
#    `STATUS_PENDING_USER_ACTION` → 尝试自动拉起确认页
# 5. 看结果：
#    - 确认页出来了 → 说明自动拉起**可行**
#    - 没出来 → 回 App 点「打开系统安装确认页」兜底按钮 → 再看
# 6. 点系统的「安装」→ 验证装上 + **数据保留**
#
# ## 输出
#
# 每一步都打印 `[V]` 前缀；最后打印 `RESULT:` 汇总。

set -u
export PATH="$PATH:/e/dev/android-sdk/platform-tools"
export MSYS2_ARG_CONV_EXCL='*'
export PYTHONIOENCODING=utf-8
cd /e/claude/Z-Note

PKG=app.znote
ADB="adb"

say() { echo "[V] $*"; }

dump_find() {  # dump_find <文本> [--exact] → 打印匹配节点的 center 坐标
  $ADB shell uiautomator dump /sdcard/vui.xml > /dev/null 2>&1
  $ADB pull /sdcard/vui.xml .tmp_vui.xml > /dev/null 2>&1
  # ⚠️ **必须用 stdout.buffer.write** —— Python 在 Windows 上 `print` 会把 "\n"
  #    转成 "\r\n"，而 bash 的 `$( )` 只剥 "\n" 不剥 "\r" →
  #    坐标变成 "945,234\r" → tap 参数带尾随 \r → 解析失败。
  #    （2026-11-12 真机验证踩中；同一天还踩了 `input tap` 的**逗号 vs 空格**语法坑，
  #     两处叠加导致「整个更新流程根本没触发」，后面全是假失败。）
  python - "$1" "${2:-}" <<'EOF'
import re, sys
xml = open(r"E:\claude\Z-Note\.tmp_vui.xml", encoding="utf-8").read()
want = sys.argv[1]
exact = len(sys.argv) > 2 and sys.argv[2] == "--exact"
for m in re.finditer(r'<node[^>]*text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    t = m.group(1)
    if t == want or (not exact and want and want in t):
        x1, y1, x2, y2 = map(int, m.groups()[1:])
        sys.stdout.buffer.write(f"{(x1+x2)//2},{(y1+y2)//2}\n".encode("utf-8"))
        break
EOF
}

tap_text() {  # tap_text <文本>
  local xy; xy=$(dump_find "$1")
  if [ -z "$xy" ]; then say "❌ 找不到「$1」"; return 1; fi
  say "点「$1」@ $xy"
  # ⚠️ **`input tap` 的参数是空格分隔**（`tap <x> <y>`）——
  #    写成 `tap 945,234`（monkeyrunner 的逗号写法）→ parseInt 失败 →
  #    input 只打一段 usage 然后**照样 exit 0** → 静默点不到东西（2026-11-12 踩中）。
  $ADB shell input tap ${xy%,*} ${xy#*,}
  sleep 2
}

dump_texts() {  # dump_texts → 打印当前屏幕所有可见文本（诊断用）
  $ADB shell uiautomator dump /sdcard/vui.xml > /dev/null 2>&1
  $ADB pull /sdcard/vui.xml .tmp_vui.xml > /dev/null 2>&1
  python - <<'EOF'
import re, sys
xml = open(r"E:\claude\Z-Note\.tmp_vui.xml", encoding="utf-8").read()
out = []
for m in re.finditer(r'<node[^>]*text="([^"]+)"', xml):
    if m.group(1).strip():
        out.append(m.group(1))
sys.stdout.buffer.write(" | ".join(out).encode("utf-8") + b"\n")
EOF
}

say "=== 1/7 等手机解锁 ==="
# ⚠️ **超时必须退出** —— 否则会在锁屏状态下继续空跑，
#    后面每一步都「找不到元素」，看起来像一堆假失败（2026-11-11 踩过）。
MAX_WAIT=${MAX_WAIT:-86400}   # 默认等 24 小时（用户什么时候解锁都接得住）
WAITED=0
while [ "$WAITED" -lt "$MAX_WAIT" ]; do
  L=$($ADB shell "dumpsys window | grep -o 'isKeyguardShowing=[a-z]*' | head -1" 2>/dev/null)
  if [ "$L" = "isKeyguardShowing=false" ]; then say "已解锁（等了 ${WAITED}s）"; break; fi
  sleep 5
  WAITED=$((WAITED + 5))
done
if [ "$WAITED" -ge "$MAX_WAIT" ]; then
  say "❌ 等了 ${MAX_WAIT}s 手机仍未解锁 —— 退出（不空跑）"
  say "RESULT: 未执行（需要人工解锁手机）"
  exit 1
fi
$ADB shell svc power stayon true > /dev/null 2>&1

say "=== 2/7 装旧版（手机上已装的版本） ==="
# OLD_APK = 装到手机上的那个；NEW_APK = 更新服务里发布的新版。
# 两者不同 → 走**真实升级路径**（versionCode 真的会变），而不是「同版本重装」。
OLD_APK=${OLD_APK:-android/app/build/outputs/apk/release/app-release.apk}
NEW_APK=${NEW_APK:-android/app/build/outputs/apk/release/app-release.apk}
for i in $(seq 1 40); do
  OUT=$($ADB install -r "$OLD_APK" 2>&1 | tail -1)
  if echo "$OUT" | grep -q "Success"; then say "✅ 安装成功: $OLD_APK"; break; fi
  sleep 5
done
$ADB shell "dumpsys package $PKG | grep -E 'versionCode|versionName'" | head -2

# ⚠️ **预授权「安装未知来源应用」** —— 自动化没法在系统设置里拨开关。
#    App 自己的引导路径（`canRequestPackageInstalls()` → 跳设置页）另行人工验证。
$ADB shell appops set $PKG REQUEST_INSTALL_PACKAGES allow > /dev/null 2>&1
say "已预授权 REQUEST_INSTALL_PACKAGES"

say "=== 3/7 起更新服务（发布新版 APK） ==="
PID=$(netstat -ano 2>/dev/null | grep "0.0.0.0:8000" | grep LISTENING | head -1 | awk '{print $5}')
# ⚠️ 本脚本全局设了 MSYS2_ARG_CONV_EXCL='*' → `//PID` **不会**被转成 `/PID`
#    → 必须直接写 `/PID`（否则 taskkill 报参数错，旧服务占着端口 → 新服务起不来）
[ -n "$PID" ] && taskkill /PID "$PID" /F > /dev/null 2>&1
sleep 2
# ⚠️ **更新说明用文件传** —— 多行在命令行里传不方便（`--notes` 的字面 `\n` 也行）。
#    带上真实的更新日志，验证「发现新版本」弹窗的日志分条排版（SPEC §8.2）。
NOTES_FILE=.tmp_notes.txt
cat > "$NOTES_FILE" <<'NOTES_EOF'
新增：更新界面补齐（进度条 + 预计剩余时间 + 版本对比）
修复：下载完成后临时文件被删导致闪退
优化：安装路径改为 FileProvider + ACTION_VIEW
NOTES_EOF
python -u tools/serve_update.py --apk "$NEW_APK" --port 8000 --notes-file "$NOTES_FILE" > .tmp_serve.log 2>&1 &
# ⚠️ **必须等清单真的生成** —— serve_update.py 要调 aapt2/apksigner（起 JVM）→ ~10 秒。
#    只 sleep 6 秒会拿到空清单 → 手机拉到 404 → 整个流程假失败。
MANIFEST=android/app/build/outputs/apk/release/latest.json
for i in $(seq 1 30); do
  [ -s "$MANIFEST" ] && break
  sleep 2
done
# 清单的 versionCode / versionName 由 serve_update.py **从 APK 本身读出**（aapt2）
# → 不用手工改，改了反而与 APK 对不上。
# ⚠️ **例外：自动化测试** —— 只构建一个版本时，用 MANIFEST_VERSION_CODE 抬高清单里的
#    versionCode 来制造「有新版」（手机里装的就是这个 APK，校验照样过）。
if [ -n "${MANIFEST_VERSION_CODE:-}" ]; then
  python - "$MANIFEST_VERSION_CODE" <<'EOF'
import json, io, sys
p = r"E:\claude\Z-Note\android\app\build\outputs\apk\release\latest.json"
m = json.load(io.open(p, encoding="utf-8"))
m["versionCode"] = int(sys.argv[1])
io.open(p, "w", encoding="utf-8").write(json.dumps(m, indent=2, ensure_ascii=False))
print("[V] 清单 versionCode 抬高为", m["versionCode"])
EOF
fi
say "清单内容: $(cat "$MANIFEST" 2>/dev/null | tr -d '\r\n' | head -c 400)"
$ADB reverse tcp:8000 tcp:8000 > /dev/null 2>&1

say "=== 4/7 App 内走更新流程 ==="
$ADB shell am force-stop $PKG
$ADB logcat -c
$ADB shell am start -n $PKG/.MainActivity > /dev/null 2>&1
sleep 3
# ⚠️ **上次崩溃会让 App 停在「上次启动时崩溃了」错误页**（V2.4 的诊断链）→
#    不点「忽略并继续」就进不去更新页。诊断信息已显示在那一屏上，点掉即可。
# ⚠️ **按钮在长堆栈最下方**（v13 起已提到顶部，这里兼容旧版）→ 反复往下滚直到找到。
for i in 1 2 3 4 5 6 7 8; do
  [ -n "$(dump_find "忽略并继续")" ] && break
  $ADB shell input swipe 540 1800 540 500 250 > /dev/null 2>&1
  sleep 1
done
if [ -n "$(dump_find "忽略并继续")" ]; then
  say "App 停在崩溃错误页 → 点「忽略并继续」"
  tap_text "忽略并继续"
  sleep 2
  $ADB shell input swipe 540 500 540 1800 250 > /dev/null 2>&1
  sleep 1
else
  say "❌ 找不到「忽略并继续」—— 错误页没滚到底"
fi
tap_text "⋮"
tap_text "关于与更新"
say "页面文本: $(dump_texts)"
$ADB exec-out screencap -p > .tmp_v0_page.png 2>/dev/null
# ⚠️ 进页面会**自动检查** → 拉到清单后弹「发现新版本」对话框（要给它时间）
FOUND=""
for w in 3 3 3 3 3 3 3 3; do
  sleep $w
  FOUND=$(dump_find "下载并安装")
  if [ -n "$FOUND" ]; then
    say "「发现新版本」对话框已出现"
    break
  fi
done
if [ -z "$FOUND" ]; then
  say "❌ 没等到「发现新版本」对话框 —— 当前页面文本: $(dump_texts)"
  $ADB exec-out screencap -p > .tmp_v0_nodialog.png 2>/dev/null
else
  tap_text "下载并安装"
  # ⚠️ **vivo 把 logcat 掐到只剩 35 行** → 没法靠日志定位卡在哪一步。
  #    唯一的证据通道 = **App 的 UI 状态**（页面文本随状态机变化）。
  #    → 每 2 秒采一次页面文本，只在变化时打印（否则刷屏）。
  say "--- 状态快照（页面文本变化时打印）---"
  PREV=""
  for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    sleep 2
    TXT=$(dump_texts)
    if [ "$TXT" != "$PREV" ]; then
      say "[$((i * 2))s] $TXT"
      PREV="$TXT"
    fi
  done
  say "--- install session 状态 ---"
  $ADB shell "dumpsys package installer" 2>&1 | grep -A22 "Active install sessions:" | head -26
  say "--- 历史 session（已完成的）---"
  $ADB shell "dumpsys package installer" 2>&1 | grep -A12 "Historical install sessions:" | head -16
  say "--- 回执广播（PackageInstaller 发给我们的）---"
  $ADB shell "dumpsys activity broadcasts" 2>&1 | grep -A3 -i "znote" | head -30
fi

say "=== 5/7 点「安装更新」→ 交给系统安装器 ==="
# ⚠️ **App 不再自动拉起确认页**（2026-11-12）—— 安装必须由用户点一下触发
#    （`FileProvider` + `ACTION_VIEW`，见 SPEC-update §6.1）。
READY=""
for i in 1 2 3 4 5 6 7 8; do
  READY=$(dump_find "安装更新")
  [ -n "$READY" ] && break
  sleep 2
done
if [ -n "$READY" ]; then
  say "「安装更新」按钮已出现"
  tap_text "安装更新"
  sleep 5
else
  say "❌ 没等到「安装更新」按钮 —— 当前页面文本: $(dump_texts)"
fi
$ADB shell dumpsys activity activities 2>&1 | grep -E "mResumedActivity" | head -1
$ADB exec-out screencap -p > .tmp_v1.png 2>/dev/null
$ADB logcat -d -s ZNote.Update 2>&1 | tail -20

say "=== 6/7 系统安装器是否在前台 ==="
FOCUS=$($ADB shell dumpsys activity activities 2>&1 | grep -E "mResumedActivity" | head -1)
say "前台: $FOCUS"
$ADB shell dumpsys activity activities 2>&1 | grep -E "mResumedActivity" | grep -q installer \
  && say "✅ 系统安装器已拉起" \
  || say "❌ 系统安装器没起来（页面文本: $(dump_texts)）"

say "=== 7/7 点系统的「安装」并验证 ==="
if $ADB shell dumpsys activity activities 2>&1 | grep -E "mResumedActivity" | grep -q installer; then
  # 确认页在前台 → 点「安装」
  # ⚠️ vivo 的按钮文案是「**继续安装**」；AOSP 是「安装」。
  #    先试精确的「安装」，再试「继续安装」，最后才用包含匹配（可能命中长文本 → 点错地方）。
  for i in 1 2 3 4 5; do
    XY=""
    for BTN in "继续安装" "安装"; do
      XY=$(dump_find "$BTN" --exact)
      [ -n "$XY" ] && break
    done
    [ -z "$XY" ] && XY=$(dump_find "继续安装")
    if [ -n "$XY" ]; then say "点系统「安装」@ $XY"; $ADB shell input tap ${XY%,*} ${XY#*,}; break; fi
    sleep 2
  done
  sleep 8
  # 安装期间可能还有后续步骤（vivo 的超级守护 / 权限确认）→ 继续点「继续安装」
  for i in 1 2 3 4 5 6; do
    XY=$(dump_find "继续安装" --exact)
    if [ -n "$XY" ]; then
      say "还有后续确认 → 再点「继续安装」@ $XY"
      $ADB shell input tap ${XY%,*} ${XY#*,}
      sleep 4
    else
      break
    fi
  done
  sleep 8
fi
say "--- 装完没有 ---"
$ADB shell "dumpsys package $PKG | grep -E 'versionCode|versionName'" | head -2
# 安装是否真的发生 —— 看 versionCode 有没有变成新版 + lastUpdateTime
$ADB shell "dumpsys package $PKG | grep -E 'lastUpdateTime|firstInstallTime'" | head -2
say "当前页面文本: $(dump_texts)"

say "=== 结论 ==="
say "RESULT: 见上面输出（前台 Activity / ZNote.Update 日志 / 最终 versionCode + lastUpdateTime）"

# ⚠️ **必须把清单恢复成真实版本号** —— 否则手机端会一直显示「发现新版本」
#    （清单 vc 被抬高过，而手机装的是真实版本的 APK）。
#    ⚠️ 这个假象真实骗过一次（2026-11-13，Zpy 问「我本来是最新版为什么还提示更新」）。
if [ -n "${MANIFEST_VERSION_CODE:-}" ]; then
  say "=== 恢复清单为真实版本号（否则手机会一直看到假的「发现新版本」） ==="
  python -u tools/serve_update.py --apk "$NEW_APK" --no-serve \
    ${NOTES_FILE:+--notes-file "$NOTES_FILE"} > /dev/null 2>&1 \
    && say "✅ 清单已恢复" \
    || say "⚠️ 清单恢复失败，请手动跑：python tools/serve_update.py --apk $NEW_APK --no-serve"
fi
