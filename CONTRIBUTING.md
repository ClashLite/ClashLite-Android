# 参与 Clash Lite Android

欢迎提交 Bug 报告、文档修订、界面改进和性能优化。项目以 `main` 为主分支。较大的交互改动、协议变化或新增依赖，建议先在 [Issues](https://github.com/ClashLite/ClashLite-Android/issues) 说明使用场景和代价。

## 1. 准备工作区

按 [构建说明](docs/GUIDE.md#构建与复测) 安装 JDK 21、Android SDK 36，并准备 Concord 原生库。然后：

```powershell
git clone https://github.com/YOUR-ACCOUNT/ClashLite-Android.git
cd ClashLite-Android
pwsh -File native/prepare.ps1
pwsh -File native/build.ps1
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

先阅读 [架构说明](docs/ARCHITECTURE.md) 和 [界面设计](design.md)。使用合成配置。不要用开发中的安装包维持日常网络，也不要改宿主电脑的代理或路由。

## 2. 设计与代码规范

### 界面

新增或修改界面前先阅读 [design.md](design.md)。共享组件的用法、交互约定和验证清单以该文档为准。

- 使用 Compose 和 Material 3。优先复用 `ui/Controls.kt` 与 `ui/Components.kt`，保持亮暗主题和交互反馈一致。
- 依据可用宽度排版。窄屏使用底栏，宽屏使用侧栏。长文本可截断并提供查看方式，操作按钮和关键数值应完整可见。
- 为加载、空数据、失败和重试提供明确反馈。状态同时使用文字或图标，避免只靠颜色传达含义。

### 界面文案与多语言

- 界面文字写在 `app/src/main/res/values/` 和 `values-zh/`，代码通过 `stringResource` 或现有双语辅助读取。不要在界面代码中直接写死中文或英文。
- 新增键时两种语言同步，占位符保持一致。系统语言没有对应翻译时回退到英文资源。
- 中文文案与现有页面用词保持一致：首页、节点、订阅、规则、设置。按钮标签不加句号。

### 代码与注释

- 每次修改围绕一个可验证的行为。先查已有组件、校验和 VPN 封装。避免同时修改无关文件或批量格式化。
- 注释说明设计原因、兼容条件、资源所有权或失败后必须保持的状态。直接从代码能读出的步骤无需复述。
- 不把聊天过程、临时调试输出或个人路径写入源码。

### 单元测试与回归

- 修复缺陷时优先用能复现问题的最小输入写回归测试。默认测试应离线、可重复，使用合成数据。
- 完成原生库准备后，运行 `pwsh -File native/check/protocols.ps1`。它与 JVM 单测共用 `app/src/test/resources/` 中的合成 YAML 和分享链接，使用锁定的 Concord 配置库检查节点、组和规则。新增协议时同步补充样本和数量断言。此检查不发起连接。
- 执行完整的 `:app:testDebugUnitTest` 后运行 `pwsh -File native/check/protocols.ps1 -Routing`。Rust 引擎使用 Kotlin 生成的规则、内置 Geo 文件和合成 TCP/UDP 元数据验证出口。修改应用预设时同步检查 `native/check/routing.rs` 的预期包名及数量。系统 UID 归属和实际 TUN 流量需另做授权设备检查。
- 需要真机、VPN 或外网的检查单独标明前提和清理流程。不得通过删断言或跳过失败案例让检查通过。
- GitHub 上的 [Android checks](.github/workflows/android.yml) 会在 Ubuntu 上编译 ARM64 原生库，并运行 JVM 单测和 Debug 组装。它不启动模拟器。模拟器合成隧道检查见手动触发的 [Android emulator check](.github/workflows/emulator.yml)。GitHub 托管跑批机不是真机测试环境。
- 正式包由 [Android release](.github/workflows/release.yml) 工作流生成。签名材料只放在仓库的 GitHub Actions Secrets 中，使用 `CLASHLITE_KEYSTORE_BASE64`、`CLASHLITE_KEYSTORE_PASSWORD` 和 `CLASHLITE_KEY_ALIAS`，不得提交私钥文件。共创者可以正常运行测试和构建 Debug，正式包由有发布权限的维护者触发。
- 独立测试包使用 `native/check/check.gradle`，测完后重新构建普通 APK。测试代码不进入常规包。

### 资源与仓库范围

- 图标、插画、Geo 数据和内置规则样本放在 `app/src/main/`。新增资源时核对引用和授权。
- 本地构建产物、截图、设备日志和性能采样留在 `build/`、`preview/`、`work/`。不要提交 `.so`、APK、`local.properties`、签名材料和调试校验文件。
- 临时计划和个人实验不要放进版本库。公开指南、锁文件和第三方许可需要保留。

### 网络安全与恢复

- 将订阅视为不可信输入。限制大小、路径、重定向和外部引用。
- 更新先校验候选内容，失败时保留可用旧版本。
- 仅 `:vpn` 持有内核和 TUN。停止时回收文件描述符。默认不开启局域网监听。

使用 AI 协作时请一并阅读 [AGENTS.md](AGENTS.md)。

## 待发布更新

直接提交、分支和 PR 共用根目录 [ChangeLog.md](ChangeLog.md)。每一项具体的新增功能、交互调整、缺陷修复和性能优化都要单独记录，注明限制。仅纯文档、测试、格式化或无运行行为变化的内部整理可豁免。

安全问题请按 [SECURITY.md](SECURITY.md) 私下报告，不要在公开 Issue 中附上真实订阅或未脱敏日志。
