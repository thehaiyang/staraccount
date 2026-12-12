# NOTICE · 星流账号 StarAccount

Copyright (C) 2026 thehaiyang — https://github.com/thehaiyang/staraccount

## 本项目的许可证 / License of this project: GPL-3.0

本程序是自由软件：你可以按自由软件基金会发布的 GNU 通用公共许可证第 3 版
（GPL-3.0，见 [LICENSE](LICENSE)）的条款使用、修改和再分发，包括商用。
分发修改版或衍生作品时，必须同样以 GPL-3.0 授权、提供完整对应源码，并保留原有的版权与许可声明。
本程序按现状提供，不附带任何担保（GPL-3.0 §15–17）。

## 上游项目 / Upstream projects

本项目的 Android 端代码来自 **账号星图 Atlas（account-atlas）** 的移植与二次开发，
验证码内核与各 App 导出格式的解析逻辑移植自 **Stratum**。两者都以 GPL-3.0 授权：

| 项目 | 版权 | 许可证 | 仓库 |
|---|---|---|---|
| 账号星图 Atlas（account-atlas） | Copyright (C) 2026 Ckxkx（阿chen） | GPL-3.0 | https://github.com/Ckxkx/account-atlas |
| Stratum（原名 Authenticator Pro） | Jamie Hodgson 及其贡献者 | GPL-3.0 | https://github.com/stratumauth/app |

本项目不是官方版本：与上述项目的作者没有隶属、赞助或背书关系。
官方版本只从各自仓库发布。

## 品牌素材 / Brand assets — 不在 GPL 范围内

上游项目的名称、Logo 与应用图标 **不在 GPL-3.0 或其他开源许可范围内**，
版权归原作者所有（保留所有权利），不得用于以官方名义发布衍生版本。

`icons/` 目录下的各网站与 App 图标是其各自所有者的商标与美术作品，
仅用于识别对应服务，不在本项目的许可范围内。

本项目的名称「星流账号 / StarAccount」与其启动图标与上游项目无关。

## 第三方组件 / Third-party components

| 组件 | 许可证 |
|---|---|
| Kotlin、Jetpack Compose、AndroidX | Apache-2.0 |
| zxing-android-embedded | Apache-2.0 |
| OkHttp | Apache-2.0 |
| Bouncy Castle | Bouncy Castle Licence（MIT 风格） |
| SQLCipher for Android（Zetetic） | BSD 风格 |

应用内「设置 → 关于」展示了上述信息与 GPL-3.0 全文。
