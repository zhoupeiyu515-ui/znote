# Shortcut registration diagnostic -- one shot.
# Goal: distinguish "app never called binder" from "system rejected the shortcuts".
$ErrorActionPreference = 'Continue'
$adb = 'E:\dev\android-sdk\platform-tools\adb.exe'
$pkg = 'app.znote'

if (-not (Test-Path $adb)) { Write-Host "ABORT: adb not found at $adb"; exit 1 }

$dev = (& $adb devices) -join "`n"
Write-Host "=== 1. devices ==="
Write-Host $dev
if ($dev -notmatch "\tdevice") { Write-Host "ABORT: no device (check USB debugging authorization)"; exit 1 }

Write-Host "`n=== 2. installed package name ==="
& $adb shell pm list packages | Select-String -Pattern 'znote'

Write-Host "`n=== 3. clear logcat, cold start ==="
& $adb logcat -c
& $adb shell am force-stop $pkg
& $adb shell am start -n "$pkg/.MainActivity"
Start-Sleep -Seconds 7

Write-Host "`n=== 4. logcat: shortcut related ==="
& $adb logcat -d -v time 2>$null |
  Select-String -Pattern 'ZNote|ShortcutService|ShortcutManager|shortcut' |
  Select-Object -Last 60

Write-Host "`n=== 5. dumpsys shortcut: app.znote section ==="
& $adb shell dumpsys shortcut 2>$null |
  Select-String -Pattern 'app\.znote' -Context 0,30

Write-Host "`n=== 6. dumpsys shortcut: header / limits ==="
& $adb shell dumpsys shortcut 2>$null |
  Select-String -Pattern 'MaxShortcuts|maxShortcuts|Shortcut cap|RateLimit|Reset at|User ' -Context 0,2

Write-Host "`n=== 7. dumpsys package: shortcut-relevant decls ==="
& $adb shell dumpsys package $pkg 2>$null |
  Select-String -Pattern 'shortcut|Shortcut' -Context 0,1

Write-Host "`n=== 8. app version actually installed ==="
& $adb shell dumpsys package $pkg 2>$null |
  Select-String -Pattern 'versionName|lastUpdateTime|firstInstallTime'

Write-Host "`nDONE. Paste sections 4-5 if any are empty."
