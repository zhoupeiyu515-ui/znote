# 诊断用：恢复 Public 防火墙 + 加一条「全放行入站」对照规则
# 目的：区分「按端口规则匹配失效」与「profile 级整体阻断」
param([switch]$Restore)

if ($Restore) {
    Remove-NetFirewallRule -DisplayName "Z-Note DIAG Allow All Inbound" -ErrorAction SilentlyContinue
    Set-NetFirewallProfile -Profile Public -Enabled True
    "已恢复防火墙并删除对照规则"
    Get-NetFirewallProfile -Profile Public | Select-Object Name, Enabled, DefaultInboundAction, BlockAllInbound | Format-Table -AutoSize
    exit 0
}

Remove-NetFirewallRule -DisplayName "Z-Note DIAG Allow All Inbound" -ErrorAction SilentlyContinue
New-NetFirewallRule -DisplayName "Z-Note DIAG Allow All Inbound" `
    -Direction Inbound -Action Allow -Profile Any -RemoteAddress Any | Out-Null

Set-NetFirewallProfile -Profile Public -Enabled True

"防火墙已开启（Public），对照规则已加："
Get-NetFirewallProfile -Profile Public | Select-Object Name, Enabled, DefaultInboundAction, BlockAllInbound, AllowInboundRules | Format-Table -AutoSize
Get-NetFirewallRule -DisplayName "Z-Note*" | Select-Object DisplayName, Enabled, Profile, Action | Format-Table -AutoSize
