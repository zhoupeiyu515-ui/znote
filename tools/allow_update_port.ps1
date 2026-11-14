# 为 Z-Note 局域网更新服务放行入站端口（TCP + UDP 8000）
# 用途：serve_update.py 的 HTTP 静态服务 + UDP 广播自动发现
# 范围：仅 Public profile（当前网络分类）、仅本地子网、仅 8000 端口
# 回退：以 -Remove 参数再次运行本脚本即可删除这两条规则
param([switch]$Remove)

$names = @("Z-Note Update Server (TCP 8000)", "Z-Note Update Server (UDP 8000)")

if ($Remove) {
    foreach ($n in $names) {
        Remove-NetFirewallRule -DisplayName $n -ErrorAction SilentlyContinue
    }
    Write-Output "已删除放行规则"
    exit 0
}

foreach ($n in $names) {
    Remove-NetFirewallRule -DisplayName $n -ErrorAction SilentlyContinue
}

New-NetFirewallRule -DisplayName "Z-Note Update Server (TCP 8000)" `
    -Direction Inbound -Action Allow -Protocol TCP -LocalPort 8000 `
    -Profile Public -RemoteAddress LocalSubnet | Out-Null

New-NetFirewallRule -DisplayName "Z-Note Update Server (UDP 8000)" `
    -Direction Inbound -Action Allow -Protocol UDP -LocalPort 8000 `
    -Profile Public -RemoteAddress LocalSubnet | Out-Null

Get-NetFirewallRule -DisplayName "Z-Note Update Server*" |
    Select-Object DisplayName, Enabled, Profile, Direction, Action | Format-Table -AutoSize
