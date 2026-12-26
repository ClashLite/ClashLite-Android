# Clash Lite Android 界面设计指南

适用于本仓库的 Compose / Material 3 界面。**复用优先**：改动或新建任何界面前，必须先查 [Controls.kt](app/src/main/java/app/clashlite/ui/Controls.kt)、[Components.kt](app/src/main/java/app/clashlite/ui/Components.kt) 和相近页面。能用已有组件、参数或组合实现的，**严禁在页面内重造同类控件或硬编码颜色、圆角和尺寸**。颜色、尺寸、状态和交互以共享实现为准。

桌面端对照见只读仓库 ClashLite 的 `design.md`。移动端保留五页导航、触控热区和系统安全区，不照搬桌面侧栏密度。

## 如何选择组件

| 需求 | 优先使用 | 参考位置 |
| --- | --- | --- |
| 卡片、可点卡片、空状态、辅助说明 | `Panel`、`ClickablePanel`、`EmptyHint`、`Caption` | [首页](app/src/main/java/app/clashlite/home/Home.kt) |
| 主操作、次操作、工具按钮 | `LiteAction`、`LiteTool` | [订阅](app/src/main/java/app/clashlite/pages/Profiles.kt) |
| 纯图标按钮、可切换图标按钮 | `IconTool`、`IconToggleTool` | [节点](app/src/main/java/app/clashlite/pages/Nodes.kt) |
| 筛选芯片 | `LiteFilter` | [节点](app/src/main/java/app/clashlite/pages/Nodes.kt) |
| 分段切换、可滚动分段 | `LiteSegments`、`ScrollableSegments` | [规则](app/src/main/java/app/clashlite/pages/Rules.kt)、[设置](app/src/main/java/app/clashlite/pages/Settings.kt) |
| 开关、输入、搜索、进度 | `LiteSwitch`、`LiteField`、`Meter` | [设置](app/src/main/java/app/clashlite/pages/Settings.kt) |
| 设置行、选择器、数值 | `SettingRow`、`SettingAction`、`SettingSelect`、`NumericSetting`、`AdaptiveTabs` | [Preferences.kt](app/src/main/java/app/clashlite/ui/Preferences.kt) |
| 下拉与菜单 | `ChoiceMenu`、`LitePopupMenu`、`LiteMenuOption` | [Components.kt](app/src/main/java/app/clashlite/ui/Components.kt) |
| 弹窗、底部抽屉、底栏 | `LiteDialog`、`LiteSheet`、`DialogFooter` | [导入](app/src/main/java/app/clashlite/pages/Import.kt) |
| 一次性操作结果 | `Capsule`，经 `Notice` 显示 | [Notice.kt](app/src/main/java/app/clashlite/ui/Notice.kt) |
| 图标 | `Glyph` | 各页 |

五页共用这些控件。禁止在页面里手写散落的按钮样式或弹窗底栏。

## 新文件放在哪里

| 新增内容 | 存放位置 | 接入方式 |
| --- | --- | --- |
| 通用控件、主题和尺寸 | [ui/Controls.kt](app/src/main/java/app/clashlite/ui/Controls.kt)、[ui/Components.kt](app/src/main/java/app/clashlite/ui/Components.kt) | 简单控件直接写成函数，由页面调用 |
| 导航壳层 | [ui/Dock.kt](app/src/main/java/app/clashlite/ui/Dock.kt) | 复用现有五页 `Page` 和 `DockFrame` |
| 设置行与分类 | [ui/Preferences.kt](app/src/main/java/app/clashlite/ui/Preferences.kt) | 设置页组合现有行组件 |
| 页面专属组件或弹窗 | `pages/<页面>.kt` 或 `home/` | 仅与单页绑定的片段留在该页 |
| 新的一级页面 | 先扩展 `Page`，再接入 `DockFrame` | 保留旧设置兼容，页面不可见时停止刷新 |
| 通用图标 | `app/src/main/res/drawable/ic_*.xml` | 24 dp 网格 VectorDrawable，描边与现有图标一致 |
| 厂商标识 | `app/src/main/res/drawable/mark_*.xml` | 只用于固定测试目标，补充 [NOTICE.md](NOTICE.md) |
| 空状态插画 | `home_sleep_*`、`nodes_*`、`rules_*` | 由所属页面引入，保留深浅色 |
| 界面文案 | `values/strings.xml` 及分文件，`values-zh/` 同步 | 两种语言同名键，占位符一致 |
| 测试 | [app/src/test/](app/src/test/) | 纯逻辑就近测试，使用合成数据 |

## 新增图标

1. 先搜索已有 `ic_*` 和 `mark_*`。形状相同就复用。优先选用与现有 Hugeicons 线框风格一致且授权明确的素材，复制所需文件到本仓库，禁止依赖本机相邻仓库路径。
2. 文件名用小写英文和下划线，与现有资源一致。通用线框图标采用 24 dp 视口、圆角端点，描边与同组图标一致。尺寸和状态色由调用方传入。品牌图保留原比例、配色和授权要求。
3. VectorDrawable 只保留渲染所需内容。第三方素材记录来源、版本和许可。
4. 页面通过 `Glyph` 或 `painterResource` 引用，避免用文本字符模拟图标。纯图标按钮必须提供可读名称。

## 新增组件与页面

1. **严格复用已有组件。** 先检索上表，再看相近页面如何组合。已有按钮、输入框、开关、标签、弹窗或卡片能完成的，直接调用。多个页面需要同一新能力时，优先扩展共享组件并保持默认行为兼容。
2. **划分职责。** 控件只接收展示数据、可用状态、忙碌状态和回调。页面负责业务绑定。订阅校验、内核和持久化不放进 Composable。默认使用 `internal`，按调用范围开放。
3. **沿用共享 Token 与交互态。** 新控件复用 `palette`、`controlColors`、`controlShape`、`panelShape` 和现有按压反馈。确需新增通用颜色或尺寸时，收敛到 `ui/` 按语义命名，并提供亮暗主题值。
4. **接入导航。** 新增一级页面时检查 `Page`、`DockFrame` 和默认启动页。列表使用稳定 key。离开前台停止 UI 采样。
5. **补齐验证。** 共享控件补充本表。至少检查可用与禁用。新页面检查入口、返回、深浅色、中英文长文本、大字体和旋转。

## 布局与样式

手机优先 360–430 dp。正文边距 16 dp，卡片间距 12 dp。卡片圆角 22 dp（`panelShape`），弹层 26 dp。触控区至少 48 dp。标题约 22 sp，正文 14–16 sp，辅助说明用 `Caption`。品牌猫使用桌面原图。默认强调蓝 `#2F63D0` / `#7AA6FF`，上传用青色。阴影集中在悬浮导航和胶囊提示。

可用宽度至少 600 dp 且高度至少 280 dp 时，底栏改为左侧栏。列表尾部避开导航和系统安全区。Android 12 起底栏可复用绘制图层做局部磨砂，旧版用实底。

### 按钮、筛选与表单

**所有操作按钮（`LiteAction` / `LiteTool` 任意 `Tone`）统一可见高度 40 dp、全圆角胶囊、无硬描边、字号 14 sp，点击热区至少 48 dp。** 同行禁止出现大小不一。主操作和选中态使用实色或强调色底，次操作使用较低浓度的不透明底，删除使用红色，禁用时改用中性色。按钮图标与文字共用前景色，可用按钮文字对比度至少 4.5∶1。主操作默认自适应宽度，禁止在列表顶部无理由拉满整行。

`IconTool` 可见底片为圆钮，热区 48 dp。筛选芯片 `LiteFilter` 仅用于切换或过滤，选中时使用 `primaryContainer`。`LiteSegments` 与首页模式选择器同款，选中底片无描边。`LiteField` 圆角 16 dp，聚焦显示蓝边；搜索框保留放大镜和清空。多行配置使用等宽字体。输入错误就近提示。

弹窗统一使用 `LiteDialog` / `LiteSheet`。标题单行省略，提示说明使用 `Caption`，禁止把长句子当标题。底部按钮复用 `DialogFooter`：可选分割线，左侧放破坏性操作，右侧放取消和主操作。弹窗最大宽度约 460 dp。含密码的编辑窗口使用 `secure` 并禁止截屏。

一次性提示 `Capsule` 固定在底部居中，避开悬浮底栏。同一次手动操作只提示一次。后台自动任务成功时保持静默。输入校验、长耗时进度和需要查看的数据留在对应位置。

### 页面结构

保留五项导航：首页、节点、订阅、规则、设置。选中块使用蓝色底片和图标着色，去掉选中描边。连接、日志、测试位于设置的诊断工具中。

- **首页**　服务卡承载当前节点与搜索。断开时展示今日、本月用量和最近记录，无记录时使用休眠插画。未连接时，当前网络 IP 仅在点击后查询，与 VPN 出口分开展示。宽屏在可用宽度足够时分栏，字号增大时提高分栏阈值。
- **节点**　代理组放在节点卡片内。组内选择、折叠、搜索和地区筛选共享原有控件。链式组入口固定在首位。未订阅、直连分别使用点阵地图和直连纸飞机。
- **订阅**　导入先检查再确认。卡片显示额度、到期和更新时间。管理页默认遮挡链接。
- **规则**　应用与网站分流、自定义规则、规则集、智能分流为同级页签，复用分段控件。窄屏使用短标题。空订阅使用深浅色猫和路牌插图。
- **设置**　标题栏提供跨分类搜索。设置行左侧为标题和必要说明，右侧显示值、操作或选择器。网络页保留 IPv6、域名嗅探和端口。服务运行时禁止编辑端口。

关于页的品牌图标、应用名称和版本号、检查更新分为三列。版本号保持单行。

### 色彩、延迟与隐私

- 页面底、卡片和输入使用主题表面色，避免再套一层带边框的子卡片。
- 强调色用于选中态、主操作、品牌标识和关键焦点。协议、端口、地区等常规元信息使用中性文字。
- 延迟颜色与桌面一致：未测为辅助色，超时为错误色，1–99 ms 为成功色，100–299 ms 为强调色，300–500 ms 为警告色，更高为错误色。同一指标只用一种主编码。
- 订阅地址、节点凭据和完整出口地址默认隐藏。通知只显示节点在当前组中的序号和总数。截图和测试使用合成数据。
- 系统保护状态由 VPN 服务返回。无法读取时显示「请查看系统」。系统接管时，断开入口引导至系统 VPN 设置。

## 视觉红线

1. 禁止盒套盒：不在卡片内再嵌套无意义的描边容器，优先用留白、字重和分隔线划分信息。
2. 禁止多重视觉编码：延迟、速率、连接状态同一指标只用一种主编码。
3. 禁止纯装饰插画进入业务卡片。空状态和首次引导除外。
4. 禁止同屏重复强调已经在主区域展示的状态。
5. 禁止满屏彩色胶囊。常规元信息用中性文本。
6. 禁止控件被纵向容器拉满后留下大片空白底。分段条和次级按钮按内容或既定规格排版。
7. 禁止绕过共享组件私造轮子，也不要在页面中散落硬编码色值、非标圆角或随意间距。

## 交互与验收

- 手动操作完成后用底部胶囊提示一次。耗时操作显示忙碌态并阻止重复点击。
- 开关保存失败时回显真实状态。连接中切换节点或模式，等待内核确认后再保存。
- 文案走字符串资源，同步检查中英文。敏感信息默认隐藏。
- 变更涉及的页面检查亮暗主题、窄宽布局、大字体、旋转、返回和取消。覆盖空数据、加载、成功、失败与重试。区分子模拟器、真机和仅编译结果，未测项写入 [PLAN.md](PLAN.md)。

[贡献指南](CONTRIBUTING.md) · [架构说明](docs/ARCHITECTURE.md) · [开发清单](PLAN.md)
