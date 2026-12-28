<p align="center"><img src="app/src/main/res/drawable/cat.png" width="84" height="84" alt=""></p>

<h1 align="center">Clash Lite</h1>

<p align="center">适用于 Android 的轻量代理客户端</p>

<p align="center">
  <a href="https://github.com/ClashLite/ClashLite-Android/releases/latest"><img src="https://img.shields.io/github/v/release/ClashLite/ClashLite-Android?logo=github&amp;color=0969da" alt="最新稳定版"></a>
  <a href="https://github.com/ClashLite/ClashLite-Android/releases"><img src="https://img.shields.io/github/downloads/ClashLite/ClashLite-Android/total?color=16875d" alt="总下载量"></a>
  <a href="https://t.me/+aDylVteIMMJhZGU1"><img src="https://img.shields.io/badge/Telegram-Join-26A5E4?logo=telegram&amp;logoColor=white" alt="Telegram"></a>
</p>

<p align="center">
  <a href="https://github.com/ClashLite/ClashLite-Android/releases/latest">下载稳定版</a> ·
  <a href="https://github.com/ClashLite/ClashLite-Android/releases">预览版</a> ·
  <a href="docs/GUIDE.md">手册</a> ·
  <a href="https://clashlite.github.io/ClashLite-web/">官网</a> ·
  <a href="README.en.md">English</a>
</p>

Clash Lite 通过系统 VPN 接管设备流量，由随包提供的 [Concord](https://github.com/concord-net/concord) 转发。请自备订阅链接或本地配置，本应用不提供节点。

## 快速上手

1. **安装客户端**　从[稳定版发布页](https://github.com/ClashLite/ClashLite-Android/releases/latest)下载 `ClashLite-*-android-arm64-v8a.apk`。需要 Android 8.0 及以上的 ARM64 设备。安装前可用发布页的校验信息核对文件。
2. **导入订阅**　在「订阅」粘贴 HTTPS 订阅地址或节点分享链接，也可以导入本地 Clash YAML、二维码，或从系统分享接收。检查通过后再确认。首次导入会自动启用。
   分享链接的节点名可包含空格、竖线和方括号。无认证 HTTP 代理请在「分享链接」中输入 `http://主机:端口`。
3. **选择节点并连接**　在「节点」测速并选择线路，回到「首页」点电源，确认 Android 的 VPN 请求。连接后可用首页或前台通知断开。

关掉应用界面后，VPN 前台服务会继续运行。更换当前订阅或更新正在使用的配置前，请先断开。

<details open>
<summary><strong>安装包与系统要求</strong></summary>
<br>

- **系统**　Android 8.0（API 26）及以上。
- **架构**　当前仅提供 `arm64-v8a`。
- **安装**　首次从浏览器或文件管理器安装时，系统可能要求允许该来源安装应用。请使用官方发布页的签名包，不要分发调试签名。
- **升级**　覆盖安装须保持签名一致，并使用更高的 `versionCode`。已安装同签名旧版时，也可在「设置 → 关于 → 检查更新」中升级。

安装包内含 Concord 和地理规则数据。

</details>

<details>
<summary><strong>升级与预览版</strong></summary>

订阅、规则和设置保存在应用私有目录。覆盖升级会保留这些数据；卸载或清除应用数据后无法从本机恢复。

[预览版](https://github.com/ClashLite/ClashLite-Android/releases)带有 `-alpha`、`-beta` 或 `-rc` 标记，可能不稳定。要在应用内接收预览版，请将更新通道切换为「预览版」。

</details>

## 节点与分流

在「节点」展开代理组，按地区筛选，测速后按延迟排序或隐藏超时节点。内置「自动选择」「负载均衡」和手动选择的 PROXY。自定义分组和链式代理不会改写原订阅。

- **按应用和网站分流**　在「规则」里指定直连、节点或代理组。可使用原订阅规则，或国内 / 回国预设。更改规则后需重新连接。
- **自动更新订阅**　每份远程订阅可单独设置更新周期。新配置通过校验后才会替换旧配置。VPN 正在使用时会推迟刷新。
- **极简首页**　在「设置 → 常规 → 外观」开启，点首页底部的节点名称展开搜索列表。其他页面和导航保持不变。
- **查看流量和出口**　首页显示实时速率，以及今日、本月和近七日用量。连接后可通过 IPQuery 查询出口；未连接时需手动查询当前网络公网 IP。
- **导出诊断报告**　遇到连接、订阅或规则问题时，进入「设置 → 高级 → 日志 → 导出诊断报告」。报告只包含版本、系统、运行状态和脱敏事件类别，不包含订阅链接、节点名或 IP 地址。
- 本地 YAML 里的远程 HTTPS 节点源和规则集会在导入时逐站请求授权，授权后保存为加密快照，运行时不再访问远程来源。每次分析最多请求 32 个附属文件，响应合计和整理后的配置各限 512 KiB。失败时可在设置中导出脱敏日志查看原因。
- **通知与磁贴**　前台通知显示上传和下载速率，并可切换节点或断开。可在系统快捷设置中添加 ClashLite 磁贴。

更完整的导入范围、规则语法、系统 VPN 和数据保存方式见[使用手册](docs/GUIDE.md)。

## 开发与贡献

[使用手册](docs/GUIDE.md) · [架构说明](docs/ARCHITECTURE.md) · [贡献指南](CONTRIBUTING.md) · [界面设计](design.md) · [开发清单](PLAN.md) · [安全漏洞报告](SECURITY.md) · [GitHub 检查](.github/workflows/android.yml) · [模拟器检查](.github/workflows/emulator.yml)

<details>
<summary>从源码构建</summary>

需要 JDK 21 和 Android SDK 36。仓库不含编译好的 `.so`，先准备内核。重新构建原生库还需要 Rust 1.100.1、NDK 27.2.12479018、CMake 4.1.2、Git 和 Python。Windows 与 Linux 都使用下面的 PowerShell 脚本。

```powershell
pwsh -File native/prepare.ps1
pwsh -File native/build.ps1
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

首次准备会下载固定版本的 Concord 源码、Android 目标标准库、CA 数据和构建工具。编译依赖按锁文件固定。更完整的步骤、独立测试包和发布约定见[使用手册](docs/GUIDE.md#构建与复测)。

</details>

## 许可

Android 原创代码以 [GPL-3.0-or-later](LICENSE) 发布。Concord 是随包分发的独立程序，许可见 [native/Concord-LICENSE](native/Concord-LICENSE)。第三方图标、规则数据和依赖见 [NOTICE.md](NOTICE.md)。再分发请保留许可和第三方声明。

桌面版 [Clash Lite](https://github.com/ClashLite/Clash-Lite) 使用另一套许可，请勿混用。
