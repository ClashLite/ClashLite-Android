# Clash Lite Android 架构

[返回首页](../README.md) · [使用手册](GUIDE.md) · [界面设计](../design.md)

## 进程怎么分工

界面和 VPN 不在同一个进程里。关掉 Activity 只结束界面，`:vpn` 前台服务可以继续持有 Concord 和 TUN。只有断开、授权撤销或服务停止才会释放内核和文件描述符。

| 组件 | 入口 | 职责 |
| --- | --- | --- |
| 界面进程 | [MainActivity.kt](../app/src/main/java/app/clashlite/MainActivity.kt)、[ui/](../app/src/main/java/app/clashlite/ui/)、[home/](../app/src/main/java/app/clashlite/home/)、[pages/](../app/src/main/java/app/clashlite/pages/) | 窗口、五页导航、导入检查、设置和诊断展示。不持有内核或 TUN |
| VPN 服务 | [TunnelService.kt](../app/src/main/java/app/clashlite/vpn/TunnelService.kt)、[Concord.kt](../app/src/main/java/app/clashlite/vpn/Concord.kt) | 独立 `:vpn` 进程。建立 TUN，启动 Concord，执行测速、切节点、模式切换和停止 |
| 界面到服务 | [VpnClient.kt](../app/src/main/java/app/clashlite/vpn/VpnClient.kt) | 受限 Binder / Messenger。只传操作和文件标识，密文由服务从私有缓存读取 |
| 系统入口 | [Startup.kt](../app/src/main/java/app/clashlite/vpn/Startup.kt)、[QuickControls.kt](../app/src/main/java/app/clashlite/vpn/QuickControls.kt) | 始终开启 VPN 的无界面恢复、通知和快捷设置磁贴 |
| 订阅与规则 | [demo/](../app/src/main/java/app/clashlite/demo/)、[RuntimeConfig.kt](../app/src/main/java/app/clashlite/vpn/RuntimeConfig.kt) | 解析、校验、加密快照，并生成交给 Concord 的运行配置 |
| 原生内核 | [native/](../native/)、`app/src/main/jniLibs/arm64-v8a/` | JNI 桥和 Concord。`.so` 本地构建，不入库 |

禁止在 `Application` 里初始化 Compose 或内核。UI 通过快照观察状态，离开前台后停止界面采样。

## 目录

| 路径 | 内容 |
| --- | --- |
| `app/src/main/java/app/clashlite/ui/` | 主题、导航、弹层和复用控件 |
| `app/src/main/java/app/clashlite/home/` | 首页、流量、出口和地区地图 |
| `app/src/main/java/app/clashlite/pages/` | 节点、订阅、规则、设置和诊断页 |
| `app/src/main/java/app/clashlite/demo/` | 订阅、分组、规则和更新的数据与校验 |
| `app/src/main/java/app/clashlite/vpn/` | VPN 服务、策略、测量和系统入口 |
| `app/src/main/res/` | 双语字符串、图标、空状态插画和内置规则样本 |
| `app/src/main/assets/geo/` | 随包 GeoSite 与 Country 数据 |
| `app/src/test/` | JVM 单元测试，使用合成数据 |
| `native/` | 内核准备脚本、JNI 桥、许可和独立测试包入口 |
| `docs/` | 手册和架构说明 |

新增通用控件放进 `ui/Controls.kt` 或 `ui/Components.kt`。页面私有视图留在对应 `pages/` 或 `home/` 文件。界面文案同步写入 `values/` 和 `values-zh/`。

## 一次连接

1. 用户在界面确认订阅和节点。导入结果先校验，再加密保存。
2. 首页请求 VPN 授权。`VpnClient` 把操作交给 `:vpn`，服务读取当前快照并生成运行配置。
3. `TunnelService` 建立 TUN，把文件描述符交给 Concord。应用自身流量不进入该 VPN。
4. 服务通过 Binder 回传状态、流量和测速结果。通知和磁贴绑定当前会话。
5. 断开时按停止顺序关闭内核、回收 fd，并保存用量。异常退出后的明文配置残留在下次初始化时清理。

订阅、密钥、地址和日志不得写入 Bundle、截图、版本库或诊断输出。网络配置按不可信输入处理，限制大小、路径和外部引用，校验通过后才替换。
