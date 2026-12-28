# 使用与 JVM 测试相同的合成输入，不创建隧道或连接。
param([switch]$Routing)
$ErrorActionPreference = 'Stop'
Push-Location "$PSScriptRoot/../.."
try {
    $env:CARGO_HOME = (Resolve-Path work/cargo).Path
    $env:RUSTUP_TOOLCHAIN = '1.100.1'
    $crate = if ($Routing) { 'concord-rules' } else { 'concord-config' }
    $artifacts = cargo build --manifest-path work/concord/Cargo.toml --locked -j 2 -p $crate --message-format=json |
        ForEach-Object { ConvertFrom-Json -InputObject $_ -AsHashtable } |
        Where-Object { $_.reason -eq 'compiler-artifact' }
    if ($LASTEXITCODE) { throw "Cannot build $crate" }
    $lib = $artifacts | Where-Object { $_.target.name -eq 'concord_config' } |
        ForEach-Object { $_.filenames } | Where-Object { $_ -like '*.rlib' } | Select-Object -First 1
    if (!$lib) { throw 'Missing concord-config library' }
    $artifacts | ForEach-Object { $_.filenames } | ForEach-Object { "-Ldependency=$(Split-Path -Parent $_)" } |
        Sort-Object -Unique | Set-Content work/protocols.args -Encoding utf8NoBOM
    $exe = if ($IsWindows) { './work/protocols.exe' } else { './work/protocols' }
    if ($Routing) {
        $libs = foreach ($name in @('concord_common','concord_rules')) {
            $path = $artifacts | Where-Object { $_.target.name -eq $name } |
                ForEach-Object { $_.filenames } | Where-Object { $_ -like '*.rlib' } | Select-Object -First 1
            if (!$path) { throw "Missing $name" }
            '--extern'
            "$name=$path"
        }
        rustc --edition 2024 native/check/routing.rs '@work/protocols.args' @libs -o $exe
        if ($LASTEXITCODE) { throw 'Cannot build routing checks' }
        & $exe
        if ($LASTEXITCODE) { throw 'Routing checks failed' }
        return
    }
    rustc --edition 2024 native/check/protocols.rs '@work/protocols.args' --extern "concord_config=$lib" -o $exe
    if ($LASTEXITCODE) { throw 'Cannot build protocol checks' }
    & $exe
    if ($LASTEXITCODE) { throw 'Protocol checks failed' }
} finally {
    Pop-Location
}
