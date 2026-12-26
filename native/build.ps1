$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/..").Path.Replace('\', '/')
$work = "$root/work"
$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT) | Where-Object { $_ } | Select-Object -First 1
if (!$sdk) { throw 'Set ANDROID_HOME or ANDROID_SDK_ROOT' }
$sdk = $sdk.Replace('\', '/')
$hostTag = if ($IsWindows -or $env:OS -eq 'Windows_NT') { 'windows-x86_64' }
    elseif ($IsLinux) { 'linux-x86_64' }
    else { throw 'Native Android libraries are built on Windows or Linux x86_64' }
$exe = if ($hostTag -eq 'windows-x86_64') { '.exe' } else { '' }
$cmd = if ($hostTag -eq 'windows-x86_64') { '.cmd' } else { '' }
$env:CARGO_HOME = "$work/cargo"
$env:RUSTUP_TOOLCHAIN = '1.100.1'
$ndk = "$sdk/ndk/27.2.12479018"
$bin = "$ndk/toolchains/llvm/prebuilt/$hostTag/bin"
if (!(Test-Path $bin)) { throw "Missing NDK toolchain $bin" }
$env:ANDROID_NDK_HOME = $ndk
$env:ANDROID_NDK_ROOT = $ndk
$cmakeBin = "$sdk/cmake/4.1.2/bin"
$env:PATH = "$cmakeBin$([IO.Path]::PathSeparator)$bin$([IO.Path]::PathSeparator)$env:PATH"
$env:CC_aarch64_linux_android = "$bin/aarch64-linux-android26-clang$cmd"
$env:CXX_aarch64_linux_android = "$bin/aarch64-linux-android26-clang++$cmd"
$env:AR_aarch64_linux_android = "$bin/llvm-ar$exe"
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = "$bin/clang$exe"
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS = "--sysroot=$work/rust-std-1.100.1-aarch64-linux-android/rust-std-aarch64-linux-android -C link-arg=--target=aarch64-linux-android26 -C link-arg=-Wl,-z,max-page-size=16384"
$env:CMAKE_TOOLCHAIN_FILE_aarch64_linux_android = "$work/ndk.cmake"
$env:CMAKE_GENERATOR_aarch64_linux_android = 'Ninja'
$env:CMAKE_BUILD_PARALLEL_LEVEL = '4'
$env:CMAKE_POLICY_VERSION_MINIMUM = '3.5'
$env:LIBCLANG_PATH = "$work/libclang/clang/native"
$clangInclude = Get-ChildItem "$bin/../lib/clang" -Directory | Sort-Object Name -Descending | Select-Object -First 1
if (!$clangInclude) { throw 'Missing NDK clang headers' }
$env:BINDGEN_EXTRA_CLANG_ARGS_aarch64_linux_android = "--sysroot=$bin/../sysroot --target=aarch64-linux-android26 -I$($clangInclude.FullName.Replace('\','/'))/include"
$env:BORING_BSSL_RUST_CPPLIB = 'c++_static'
$env:CFLAGS_aarch64_linux_android = '-DNDEBUG'
$env:CXXFLAGS_aarch64_linux_android = '-DNDEBUG'
$env:CARGO_PROFILE_RELEASE_LTO = 'off'
$env:CARGO_PROFILE_RELEASE_CODEGEN_UNITS = '8'
@"
set(ANDROID_ABI "arm64-v8a")
set(ANDROID_PLATFORM "android-26")
set(ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES ON)
include("$ndk/build/cmake/android.toolchain.cmake")
"@ | Set-Content -Encoding ascii "$work/ndk.cmake"
Push-Location "$work/concord"
try {
if ((git rev-parse HEAD) -ne '62ba5f98e7de41dc517dc0166fa4b15f241a26c4') { throw 'Concord revision mismatch' }
if ((Get-FileHash assets/ca-certificates.crt).Hash -ne 'a41b5d356aea97a529fe27e0f7316d2f9d946d75927476cf9cf1b90637d00505') { throw 'Run native/prepare.ps1 to provision the pinned CA bundle' }
cargo build -j 5 --locked --release --target aarch64-linux-android -p concord-android
if ($LASTEXITCODE) { throw 'Native build failed' }
$out = "$root/app/src/main/jniLibs/arm64-v8a"
New-Item -ItemType Directory -Force $out | Out-Null
Copy-Item "$work/concord/target/aarch64-linux-android/release/libconcord.so" $out
& "$bin/clang$exe" --target=aarch64-linux-android26 -shared -fPIC -Os '-Wl,-z,max-page-size=16384' '-Wl,-z,defs' '-Wl,-soname,liblite.so' "$root/native/bridge.c" "-L$out" -lconcord -o "$out/liblite.so"
if ($LASTEXITCODE) { throw 'JNI failed' }
} finally {
    Pop-Location
}
