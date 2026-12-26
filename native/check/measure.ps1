# 仅读取本应用的进程统计，不启动应用、不改变 VPN 状态、不重置帧统计。
param(
    [Parameter(Mandatory)][string]$Serial,
    [ValidateRange(1,60)][int]$Samples = 5,
    [ValidateRange(1,60)][int]$IntervalSeconds = 2
)
$ErrorActionPreference = 'Stop'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
$package = 'app.clashlite'
function Read-DeviceOutput([string[]]$Command) {
    $lines = & $adb -s $Serial shell @Command
    if ($LASTEXITCODE -ne 0) { throw "adb command failed: $($Command[0])" }
    return ($lines -join "`n")
}
function Read-AppPss([string]$Name) {
    $raw = Read-DeviceOutput @('dumpsys','meminfo',$Name)
    if ($raw -match 'No process found') { return $null }
    if ($raw -notmatch ('MEMINFO in pid (\d+) \[' + [regex]::Escape($Name) + '\]')) {
        throw "Missing process header for $Name"
    }
    $processId = $Matches[1]
    if ($raw -notmatch 'TOTAL PSS:\s+(\d+)' -and $raw -notmatch '(?m)^\s*TOTAL\s+(\d+)') {
        throw "Missing PSS for $Name"
    }
    return [pscustomobject]@{Pid=$processId; KiB=[long]$Matches[1]}
}
$directory = Join-Path $PSScriptRoot '../../work'
New-Item -ItemType Directory -Force -Path $directory | Out-Null
$report = Join-Path $directory ("pss-" + (Get-Date -Format 'yyyyMMdd-HHmmss') + ".csv")
$model = Read-DeviceOutput @('getprop','ro.product.model')
$version = Read-DeviceOutput @('dumpsys','package',$package)
if ($version -notmatch 'versionName=(\S+)') { throw 'Package not installed' }
$versionName = $Matches[1]
for ($i = 0; $i -lt $Samples; $i++) {
    if ($i -gt 0) { Start-Sleep -Seconds $IntervalSeconds }
    $ui = Read-AppPss $package
    $vpn = Read-AppPss "$package`:vpn"
    $service = Read-DeviceOutput @('dumpsys','activity','services',"$package/.vpn.TunnelService")
    $row = [pscustomobject]@{
        Time=(Get-Date -Format o); Model=$model; Version=$versionName
        UiPid=$ui.Pid; UiKiB=$ui.KiB; VpnPid=$vpn.Pid; VpnKiB=$vpn.KiB
        TotalKiB=if ($ui -or $vpn) { [long]$ui.KiB + [long]$vpn.KiB }
        ForegroundFlag=($service -match 'isForeground=true')
    }
    $row | Export-Csv -LiteralPath $report -Append -Encoding utf8
    $row
}
Write-Host "CSV: $report"
