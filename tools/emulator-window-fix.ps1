# Z-Note 模拟器窗口位置修正 —— 供桌面「Z-Note 模拟器.bat」在启动 emulator 之后调用。
#
# 背景（2026-12-19 实测）：这台机器物理屏 2560x1440、系统缩放 150% → 可用区域 1707x960；
#   emulator 每次都会把窗口摆到 x=733 y=-492（窗口顶边在屏幕上方 492px 之外）
#   → 屏幕上只能看到手机画面的下半截。窗口尺寸本身是对的（426x961，客户区 411x923）。
#
# 做法：等 qemu 窗口出现（最多 90 秒）；只要窗口有任何一部分在屏幕外，就把它整块移进屏幕（60, 0）。
# 窗口已经完整在屏幕内时什么都不做。
Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
public class ZNoteWin32 {
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int L, T, R, B; }
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
    [DllImport("user32.dll")] public static extern bool MoveWindow(IntPtr h, int x, int y, int w, int hgt, bool repaint);
}
"@
Add-Type -AssemblyName System.Windows.Forms
$scr = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds

for ($i = 0; $i -lt 90; $i++) {
    Start-Sleep -Milliseconds 1000
    $p = Get-Process qemu-system-x86_64 -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
    if ($null -eq $p) { continue }
    $r = New-Object ZNoteWin32+RECT
    [ZNoteWin32]::GetWindowRect($p.MainWindowHandle, [ref]$r) | Out-Null
    $w = $r.R - $r.L
    $h = $r.B - $r.T
    if ($w -le 0 -or $h -le 0) { continue }
    $off = ($r.L -lt 0) -or ($r.T -lt 0) -or ($r.R -gt $scr.Width) -or ($r.B -gt $scr.Height)
    if ($off) {
        [ZNoteWin32]::MoveWindow($p.MainWindowHandle, 60, 0, $w, $h, $true) | Out-Null
        Write-Output ("window moved into screen: 60,0 " + $w + "x" + $h)
    }
    exit 0
}
exit 0
