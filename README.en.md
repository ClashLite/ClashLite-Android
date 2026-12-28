<p align="center"><img src="app/src/main/res/drawable/cat.png" width="84" height="84" alt=""></p>

<h1 align="center">Clash Lite</h1>

<p align="center">A lightweight proxy client for Android</p>

<p align="center">
  <a href="https://github.com/ClashLite/ClashLite-Android/releases/latest"><img src="https://img.shields.io/github/v/release/ClashLite/ClashLite-Android?logo=github&amp;color=0969da" alt="Latest release"></a>
  <a href="https://github.com/ClashLite/ClashLite-Android/releases"><img src="https://img.shields.io/github/downloads/ClashLite/ClashLite-Android/total?color=16875d" alt="Total downloads"></a>
  <a href="https://t.me/+aDylVteIMMJhZGU1"><img src="https://img.shields.io/badge/Telegram-Join-26A5E4?logo=telegram&amp;logoColor=white" alt="Telegram"></a>
</p>

<p align="center">
  <a href="https://github.com/ClashLite/ClashLite-Android/releases/latest">Download</a> ·
  <a href="https://github.com/ClashLite/ClashLite-Android/releases">Previews</a> ·
  <a href="docs/GUIDE.md">Guide</a> ·
  <a href="https://clashlite.github.io/ClashLite-web/">Site</a> ·
  <a href="README.md">中文</a>
</p>

Clash Lite routes device traffic through the system VPN and forwards it with the bundled [Concord](https://github.com/concord-net/concord) core. Bring your own subscription URL or local profile. The app does not provide nodes.

## Quick start

1. **Install Clash Lite.** Download `ClashLite-*-android-arm64-v8a.apk` from the [stable release page](https://github.com/ClashLite/ClashLite-Android/releases/latest). Requires Android 8.0 or later on an ARM64 device. Verify the file with the checksums on the release page.
2. **Add a profile.** In **Profiles**, paste an HTTPS subscription URL or a share link, import a local Clash YAML file or QR code, or receive a share from another app. Review the result before saving. The first imported profile is selected automatically.
   Node names after `#` can contain spaces, vertical bars and square brackets. To import an HTTP proxy without credentials, enter `http://host:port` as a share link.
3. **Pick a node and connect.** Test and choose a node in **Nodes**, then tap the power button on **Home** and accept the Android VPN prompt. Disconnect from Home or the foreground notification.

The VPN foreground service keeps running after you leave the app UI. Disconnect before replacing the active profile or updating the profile currently in use.

<details open>
<summary><strong>Packages and system requirements</strong></summary>
<br>

- **OS** Android 8.0 (API 26) or later.
- **ABI** Current packages are `arm64-v8a` only.
- **Install** Android may ask you to allow installs from the browser or file manager. Use signed packages from the official release page. Do not distribute debug-signed builds.
- **Upgrade** In-place upgrades must keep the same signing key and a higher `versionCode`. If the installed build uses the same signature, you can also update from **Settings → About → Check for updates**.

Packages include Concord and geographic rule data.

</details>

<details>
<summary><strong>Upgrades and preview builds</strong></summary>

Profiles, rules and settings live in the app's private storage. An in-place upgrade keeps that data. Uninstalling the app or clearing its storage removes it from the device.

[Preview builds](https://github.com/ClashLite/ClashLite-Android/releases) are tagged `-alpha`, `-beta` or `-rc` and may be unstable. Switch the in-app update channel to **Preview** to receive them.

</details>

## Nodes and routing

In **Nodes**, expand a proxy group, filter by region, then sort by latency or hide timed-out nodes. Built-in groups cover automatic selection, load balancing and manual PROXY selection. Custom groups and chains do not rewrite the original profile.

- **Split by app and site.** In **Rules**, send traffic direct, to a node, or to a proxy group. Use the profile's own rules, or the mainland / return-to-China presets. Reconnect after changing rules.
- **Update subscriptions.** Each remote profile can have its own refresh interval. A new download replaces the old profile only after validation. Refresh is deferred while the VPN is in use.
- **Minimal home.** Turn on **Minimal home** under **Settings → General → Appearance**. Tap the node name at the bottom of Home to search and switch nodes. Navigation and other pages stay the same.
- **Traffic and exit.** Home shows live rates plus today, this month and the last seven days. After connecting, the app can query the exit through IPQuery. When disconnected, look up the current public IP only on request.
- **Diagnostic report.** For connection, subscription or rule problems, open **Settings → Advanced → Logs → Export diagnostic report**. The report contains version, system, runtime state and redacted event categories, without subscription URLs, node names or IP addresses.
- Remote HTTPS node and rule providers in local YAML ask for per-site permission during import, then are stored in the encrypted snapshot and are not fetched while running. Each analysis allows up to 32 provider requests. Combined responses and the resulting snapshot are each limited to 512 KiB. Export redacted logs in Settings for failure details.
- **Notification and tile.** The foreground notification shows upload and download rates, and can switch nodes or disconnect. Add the ClashLite tile from the system Quick Settings editor.

Import limits, rule syntax, system VPN options and data storage are covered in the [guide](docs/GUIDE.md) (Chinese).

## Development

[Guide](docs/GUIDE.md) · [Architecture](docs/ARCHITECTURE.md) · [Contributing](CONTRIBUTING.md) · [Design](design.md) · [Plan](PLAN.md) · [Security](SECURITY.md) · [GitHub checks](.github/workflows/android.yml) · [Emulator check](.github/workflows/emulator.yml)

<details>
<summary>Build from source</summary>

Requires JDK 21 and Android SDK 36. The repository does not ship compiled `.so` files. Rebuilding native libraries also needs Rust 1.100.1, NDK 27.2.12479018, CMake 4.1.2, Git and Python. The same PowerShell scripts run on Windows and Linux.

```powershell
pwsh -File native/prepare.ps1
pwsh -File native/build.ps1
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

The first prepare step downloads the pinned Concord sources, Android standard library, CA bundle and build tools. See the [guide](docs/GUIDE.md#构建与复测) for the device-check package and release naming.

</details>

## License

Original Android code is licensed under [GPL-3.0-or-later](LICENSE). Concord is a separate program; see [native/Concord-LICENSE](native/Concord-LICENSE). Third-party icons, rule data and dependencies are listed in [NOTICE.md](NOTICE.md). Keep the license and notices when redistributing.

The desktop [Clash Lite](https://github.com/ClashLite/Clash-Lite) project uses a different license. Do not mix the two.
