# 诊断用：放宽放行规则 + 开启 pktmon 抓包
# 目的：判定「手机→电脑」的 TCP/UDP 包到底有没有到达本机网卡
# 用法：提权运行本脚本（开始）→ 手机上触发操作 → 提权运行 -Stop（收尾并转换 pcap）

param([switch]$Stop)

$etl = "E:\claude\Z-Note\.tmp_net.etl"
$pcap = "E:\claude\Z-Note\.tmp_net.pcapng"

if ($Stop) {
    pktmon stop 2>&1 | Out-Null
    pktmon etl2pcap $etl -o $pcap 2>&1 | Out-Null
    pktmon etl2txt $etl --out "E:\claude\Z-Note\.tmp_net.txt" 2>&1 | Out-Null
    "抓包已停止并转换：$pcap / .tmp_net.txt"
    exit 0
}

# 1) 放行规则：RemoteAddress 放宽为 Any（LocalSubnet 对广播包不匹配）
foreach ($n in @("Z-Note Update Server (TCP 8000)", "Z-Note Update Server (UDP 8000)")) {
    Remove-NetFirewallRule -DisplayName $n -ErrorAction SilentlyContinue
}
New-NetFirewallRule -DisplayName "Z-Note Update Server (TCP 8000)" `
    -Direction Inbound -Action Allow -Protocol TCP -LocalPort 8000 -Profile Any -RemoteAddress Any | Out-Null
New-NetFirewallRule -DisplayName "Z-Note Update Server (UDP 8000)" `
    -Direction Inbound -Action Allow -Protocol UDP -LocalPort 8000 -Profile Any -RemoteAddress Any | Out-Null
Get-NetFirewallRule -DisplayName "Z-Note Update Server*" |
    Select-Object DisplayName, Enabled, Profile, Direction, Action | Format-Table -AutoSize

# 2) 开始抓包（只抓 TCP/UDP 到 8000 的入站；--comp nics = 网卡层）
pktmon filter remove 2>&1 | Out-Null
pktmon filter add -p 8000 2>&1 | Out-Null
pktmon start --capture --comp nics --pkt-size 0 --file-name $etl 2>&1 | Out-Null
"抓包已启动 → $etl"
