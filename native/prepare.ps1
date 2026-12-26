# Prerequisites: Rust 1.100.1, NDK 27.2.12479018, Android CMake 4.1.2, Git, Python and tar.
$ErrorActionPreference = 'Stop'
$work = "$PSScriptRoot/../work"
New-Item -ItemType Directory -Force $work | Out-Null
Set-Location $work
if (!(Test-Path concord)) {
    git clone --depth 1 --branch v0.1.0+3 https://github.com/concord-net/concord.git concord
}
if ((git -C concord rev-parse HEAD) -ne '62ba5f98e7de41dc517dc0166fa4b15f241a26c4') { throw 'Unexpected Concord revision' }
function Get-CheckedAsset($url,$out,$hash) {
    if (!(Test-Path $out) -or (Get-Item $out).Length -eq 0) {
        curl.exe -fsSL --retry 3 --max-time 240 $url -o "$out.partial"
        if ($LASTEXITCODE -or (Get-FileHash "$out.partial").Hash -ne $hash) {throw "Invalid $out"}
        Move-Item -LiteralPath "$out.partial" -Destination $out -Force
    }
    if ((Get-FileHash $out).Hash -ne $hash) {throw "Unexpected digest $out"}
}
Get-CheckedAsset 'https://curl.se/ca/cacert-2026-09-25.pem' 'concord/assets/ca-certificates.crt' 'a41b5d356aea97a529fe27e0f7316d2f9d946d75927476cf9cf1b90637d00505'
Get-CheckedAsset 'https://static.rust-lang.org/dist/2026-11-27/rust-std-1.100.1-aarch64-linux-android.tar.xz' 'target.tar.xz' 'd9daf1a486f35c2fa586ec6404c523bdbb45fc5de4bb491a7e5f8c0f6b798e64'
if (!(Test-Path rust-std-1.100.1-aarch64-linux-android)) {
    tar -xf target.tar.xz
    if ($LASTEXITCODE) { throw 'Cannot extract Rust sysroot' }
}
if (!(Test-Path libclang/clang/native/libclang.dll)) {
    python -m pip install --target ./libclang libclang==18.1.1 --disable-pip-version-check
    if ($LASTEXITCODE) {throw 'Cannot install libclang'}
}
