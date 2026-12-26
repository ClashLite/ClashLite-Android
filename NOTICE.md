# 第三方声明

品牌猫来自 Clash Lite 桌面项目的应用图标，保留原项目权利声明。品牌标识权利归原权利人。

通用图标取自 Rain UI 的 icons/hugeicons.json（Hugeicons 4.4），已按 24 dp 网格转换为 Android VectorDrawable，描边统一为 1.75。使用 home-01、globe-02、rss、filter、settings-02、sliders-horizontal、server-stack-01、arrow-right-01、search-01、cancel-01、tick-02、arrow-down-01、arrow-up-01、sorting-05、flash、plus-sign、star、link-01、code、qr-code、refresh、eye、eye-off、delete-02。star 另有填充版本。许可依据为 Rain UI 的 icons/README.md 和 [Iconify 图标集元数据](https://github.com/iconify/icon-sets/blob/master/collections.json) 的 hugeicons 条目。

GitHub 标记来自桌面 `assets/marks`（Simple Icons，CC0）。Telegram 标记复用官网 `assets/marks`。测速目标使用的 Google、Cloudflare、Apple、Microsoft 标识仅用于固定测试入口，商标归各自所有者。

## MIT License

Copyright (c) Hugeicons

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## 规则样本

`app/src/main/res/raw` 中的 `mainland.yaml` 与 `overseas.yaml` 取自 ClashLite-Rules 本地版本 `2d512a6`，复制前核对 `manifest.json` 中两份 SHA-256。内置预设来自 [ClashLite-Rules](https://github.com/ClashLite/ClashLite-Rules)。分发时保留数据来源与许可说明。

## 导入组件

- `com.google.zxing:core:3.5.3`，Apache License 2.0。纯 Java QR 读写，通过系统选择图片或拍照返回缩略图，不附带相机界面或后台服务。
- `org.snakeyaml:snakeyaml-engine:2.9`，Apache License 2.0。用于检查 YAML 语法、重复键和配置结构。应用先限制文件大小、嵌套和别名。
- 两项均固定版本，许可依据为 Maven 对应 POM。

界面还使用 AndroidX Compose 与 Material 3，许可随各依赖发布。

## Rust Concord 与 JNI

- [Concord Android 源码](https://github.com/concord-net/concord/tree/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/bins/android)，v0.1.0+3，GPL-3.0-or-later。[许可证](native/Concord-LICENSE) 与 [上游第三方声明](native/Concord-THIRD_PARTY_NOTICES.md) 随项目保留。CA 使用上游 CI 指定的 Mozilla 证书包 `cacert-2026-09-25.pem`，MPL-2.0，SHA-256 `a41b5d356aea97a529fe27e0f7316d2f9d946d75927476cf9cf1b90637d00505`。
- ARM64 版本按锁文件编译，关闭 LTO，`codegen-units` 为 8，未构建可选的 Go tsnet。JNI 由 `native/bridge.c` 生成，均使用 16 KiB ELF 段对齐。编译工具 libclang 18.1.1 只用于 bindgen。仓库不包含编译的内核。发布前复核完整许可证、对应源码和可重建资料。
- 本地构建记录过的库摘要会随重新编译变化，发布时以当次产物和发布页校验值为准。

## 规则与地理数据

`GeoSite.dat` 与 `Country.mmdb` 来自 [MetaCubeX/meta-rules-dat](https://github.com/MetaCubeX/meta-rules-dat/tree/ad186cc)，适用各自上游许可。Android 原创代码按 [GPL-3.0-or-later](LICENSE) 提供。
