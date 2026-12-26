# Clash Lite Android 编程助手指南

本文件适用于整个仓库。使用简体中文。界面规范以 [design.md](design.md) 为准，模块职责见 [架构说明](docs/ARCHITECTURE.md)，用户可见行为见 [使用手册](docs/GUIDE.md)。

## 按任务查阅

| 任务 | 先读 |
| --- | --- |
| 红线（设备、网络、验证、提交、日志、测试） | 本文件以下各节，每次任务必读 |
| 下一步、未验收项 | [PLAN.md](PLAN.md) |
| README、手册、发布说明 | [README.md](README.md)、[docs/GUIDE.md](docs/GUIDE.md) |
| 模块职责、进程边界、目录 | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) |
| 界面设计、组件复用、尺寸 | [design.md](design.md) |
| 代码、测试、资源和待发布更新 | [CONTRIBUTING.md](CONTRIBUTING.md) |
| GitHub 检查、Issue 和 PR 模板 | [.github/](.github/) |

只在本目录开发，兄弟项目只读。禁止改宿主代理、路由或手机上的系统 VPN 选项。

## 开始前

1. 阅读本文件和相关模块，检查 `git status -sb`。保留工作区中其他人的改动，限定本次任务范围。
2. 不读取或展示与任务无关的用户配置。测试使用合成订阅、临时目录和回环地址。
3. 仅用 `adb` 指定已确认的真机序列号验证。电脑内存有限，未经用户明确要求不启动模拟器。真机安装和 VPN 授权分别征得用户同意。设备上若已有活动 VPN，先停止，不要并行接管。

## 实现与验证

- 单 app 模块。[MainActivity](app/src/main/java/app/clashlite/MainActivity.kt) 管窗口与导航。`ui` 放主题、导航、弹层和复用控件，`home` 放首页，`pages` 放其余页面，`demo` 放订阅与规则数据，`vpn` 放服务与内核接入。私有或 `internal` 优先。跨页面复用组件和双语资源。注释解释生命周期、线程、权限和数据所有权。增加依赖前记录必要性、许可与体积影响。
- 界面必须组件化：按钮、图标按钮、筛选芯片、表单与弹窗底栏一律复用 `ui/Controls.kt` 与 `ui/Components.kt`。禁止在页面里手写散落的按钮样式或弹窗底栏。所有操作按钮统一高度、圆角和字号，同行不得大小不一；主按钮默认自适应宽度。提示 `Capsule` 固定在底部居中。
- 仅 `:vpn` 持有内核、TUN 和规则。UI 用受限 Binder 获取快照。禁止在 `Application` 初始化 Compose 或内核。列表用稳定 key，Canvas 局部刷新，离开前台停止 UI 采样。先测量再优化。
- 网络配置不可信，限制大小、路径、监听与外部引用，校验后原子替换并可回滚。订阅、密钥、地址及日志不得写入 Bundle、截图、版本库或诊断输出。默认禁用局域网监听。
- 每阶段运行 `assembleDebug` 和相关测试，记录命令、结果和未测项。改 UI 检查深浅、中英、字体、旋转和返回。改内核检查授权撤销、断线、重启与 fd 释放。性能报告附设备、版本、负载、时长和原始记录。原始记录留在被忽略的 `work/`。
- GitHub 托管检查见 [.github/workflows/android.yml](.github/workflows/android.yml)：在 Ubuntu 上编译 ARM64 Concord，再跑 JVM 单测和 Debug 组装。GitHub 没有 Android 真机池。模拟器检查只通过手动触发的 [.github/workflows/emulator.yml](.github/workflows/emulator.yml) 运行，使用 API 35 Google x86_64 镜像、独立测试包和合成回环节点。常规提交和 PR 不启动模拟器。真机验证仍走授权设备。
- 同步更新 [PLAN.md](PLAN.md) 和 [ChangeLog.md](ChangeLog.md)。用户可见行为变化时同步 [README.md](README.md)、[README.en.md](README.en.md) 和 [docs/GUIDE.md](docs/GUIDE.md)。

## AI 修改约定

- 开始前列明目标行为和验证方式。发现已有改动时先区分来源，保留其他人的工作。只读审查停在结论。
- 优先使用项目现有组件、服务消息和平台封装。注释写清原因、约束与失败边界。不要把聊天过程、临时调试输出或个人路径写入源码。
- 修复时说明哪些输入曾经失败、现在如何验证。区分单测、独立测试包、构建和真机结果。编译通过不能代替设备实测。
- 不要忽略整个 `app/src/main/res/` 或 `docs/`。移动资源前查找所有引用。`work/`、`preview/`、`.so`、APK、日志、`local.properties` 和签名材料不得提交。
- 每次交付前对照 `git status -sb`、`git diff` 和未跟踪文件核对范围。只处理本次任务相关改动。

## Git 与发布

- 默认不提交、不推送、不发布。用户明确要求提交后，检查差异与敏感文件，按单一目的提交。
- Agent 创建的提交使用小写类型前缀：`feat`、`fix`、`perf`、`refactor`、`style`、`docs`、`test`、`ci`、`build`、`chore`、`release`、`revert`。标题格式为 `类型: 简短说明` 或 `类型(范围): 简短说明`。
- 另获发布授权后递增 `versionCode` 和版本号，审核许可及源码提供义务，验证 R8、ABI 和基线配置、签名与摘要。私钥、调试校验文件和 `signing.properties` 留在仓库外。
- 发布标签、预发布标记和 APK 文件名遵循 [官网 Android 下载说明](https://github.com/ClashLite/ClashLite-web#android-下载)。

## 待发布更新

- 每次修改都检查根目录 [ChangeLog.md](ChangeLog.md)。具体的新增功能、交互调整、缺陷修复和性能优化随代码逐条记录，一行一项。写清限制，不写计划、测试过程或未完成的功能。
- 不要把多项独立变更揉进同一条总结。仅纯文档、测试、格式化或无运行行为变化的内部整理可豁免，交付时说明原因。
- 不得改写已发布版本的记录。
