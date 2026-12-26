# GitHub 模拟器任务专用。只安装独立测试包，使用合成回环节点，不连接真实订阅。
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$apk = Get-ChildItem "$root/app/build/outputs/apk/debug/*.apk" | Select-Object -First 1
if (!$apk) { throw 'Missing debug APK' }
$adb = Get-Command adb -ErrorAction SilentlyContinue
if (!$adb) { throw 'adb is not on PATH' }

function Invoke-Adb([string[]]$Command) {
    & adb @Command
    if ($LASTEXITCODE) { throw "adb $($Command -join ' ') failed" }
}

Invoke-Adb @('wait-for-device')
$fingerprint = (Invoke-Adb @('shell', 'getprop', 'ro.build.fingerprint') | Out-String).Trim()
if ($fingerprint -notlike 'google/sdk_gphone64_x86_64/emu64xa:*') {
    throw "Unexpected emulator fingerprint: $fingerprint"
}
Invoke-Adb @('install', '-r', '-t', $apk.FullName)
Invoke-Adb @('shell', 'appops', 'set', 'app.clashlite.devicecheck', 'ACTIVATE_VPN', 'allow')
Invoke-Adb @('logcat', '-c')
Invoke-Adb @('shell', 'am', 'start', '-W', '-n', 'app.clashlite.devicecheck/app.clashlite.vpn.TestHost', '--ez', 'tunnel', 'true')

$deadline = (Get-Date).AddMinutes(4)
do {
    Start-Sleep -Seconds 3
    $log = (Invoke-Adb @('logcat', '-d', '-s', 'LiteCheck:I') | Out-String)
    if ($log -match 'LiteCheck:\s+FAIL') {
        Write-Output $log
        throw 'Emulator check failed'
    }
    if ($log -match 'LiteCheck:\s+PASS') {
        Write-Output $log
        Invoke-Adb @('uninstall', 'app.clashlite.devicecheck')
        return
    }
} while ((Get-Date) -lt $deadline)

Write-Output $log
throw 'Emulator check timed out'
