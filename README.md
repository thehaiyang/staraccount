# 星流账号

![星流账号](./docs/screenshots/logo.png)

> 这个邮箱注册过什么？那个手机号还绑着哪些 App？验证码又躺在哪个 App 里？
> 一个应用里看完，顺手就能取码。安卓原生，数据只放在你自己的设备上。

[下载 APK](https://github.com/thehaiyang/staraccount/releases/latest) · [看截图](#它长什么样) · [从别的 App 搬过来](#从别的验证器搬过来) · [开源许可](#许可)

| 卡包 | 验证码 | 导出备份 |
|---|---|---|
| ![卡包](./docs/screenshots/wallet.png) | ![验证码](./docs/screenshots/otp-list.png) | ![导出备份](./docs/screenshots/export.png) |

> **它是怎么来的**：星流账号是在开源项目 [账号星图 Atlas](https://github.com/Ckxkx/account-atlas) 的安卓端基础上继续做的，
> 补上了完整的动态口令（验证码）功能；验证码的内核和各家的导入格式来自另一个开源项目 [Stratum](https://github.com/stratumauth/app)。
> 两个上游都是 GPL-3.0，本项目同样以 GPL-3.0 开源，署名与细节写在[许可](#许可)里。

## 它能做什么

- **卡包**：每个邮箱、手机号都是一张 Wallet 风格的卡，左右翻看；手机号做成 SIM 卡的样子。微信 / QQ / Apple 这类第三方登录也是卡，能挂在某个手机号或邮箱下面。
- **关系图**：左边身份、右边 App，自动连线，一眼看清谁连着谁。想停用一个邮箱之前，先看看它会牵连到几个账号。
- **点选添加**：内置 100+ 常用网站和 App，挑好了再选用哪个邮箱或手机号；同一个网站可以记多个账号名。
- **验证码**：GitHub、Google、Steam、币安这些的两步验证码直接在应用里出。支持时间型（TOTP）、计数型（HOTP）、Steam（5 位字母数字）、Yandex、mOTP；SHA1 / SHA256 / SHA512、6 到 9 位、自定义周期都对。列表里点一下复制，30 秒后自动清空剪贴板；计数型还会显示「第几个」并自动往后推。
- **扫码添加**：扫一下就建好；扫 Google 验证器那种迁移码可以一次搬一堆进来。
- **密码**：可以给某个网站存一个密码，放在系统的钥匙串里。想看它、复制它，都要验一次指纹或锁屏密码；复制后 30 秒自动清除。
- **隐私模式**：账号默认打码成 `me•••@qq.com`，点眼睛才显示；「隐藏用户名」可再把标签一起遮住。切到后台自动重新遮住。
- **加密同步（可选）**：数据用你的同步密码在本地加密，再放进**你自己的** WebDAV 空间（坚果云、群晖、飞牛OS、Nextcloud、AList、InfiniCLOUD、Koofr、pCloud 都有预设）。云端只有密文。
- **备份与换机**：导出一个 JSON 文件，可选密码加密，可选带不带验证码和密码；换新手机导进去就回来了。
- **深色 / 浅色**、可换启动图标、拖动排序、删除可撤销、离线可用。

## 它长什么样

| 关于（开源信息都在这里） | 启动图标 |
|---|---|
| ![关于](./docs/screenshots/about.png) | ![启动图标](./docs/screenshots/launcher.png) |

导出备份的时候可以自己决定要不要把验证码和密码一起带走（带密码那几个要逐个验证一次）：

![导出备份](./docs/screenshots/export.png)

## 从别的验证器搬过来

正在用别的验证器？大部分都能直接吃它的导出文件，不用一条条重录：

- **验证器**：Aegis、andOTP、2FAS、FreeOTP+、Ente、TOTP Authenticator、WinAuth、Stratum（原名 Authenticator Pro）
- **密码管理器里的验证码**：Bitwarden、LastPass、Proton
- **通用格式**：`otpauth://` 链接列表、Google 验证器的迁移二维码、Stratum 导出的 HTML
- **KeePass**：`.kdbx` 数据库（4.x，密码保护）里每条记录的 OTP 字段

加了密码的导出文件也能解 —— 在导入页选好来源、填上它要的密码就行：

| 来源 | 需要什么 |
|---|---|
| Stratum 备份 | 备份密码 |
| Aegis | 备份密码 |
| andOTP | 备份密码 |
| 2FAS | 备份密码 |
| Bitwarden | 导出时的密码 |
| TOTP Authenticator | 导出时的密码 |
| WinAuth | 压缩包密码 |
| AuthPlus | 数据库密码 |
| Ente | 备份密码 |
| KeePass | 数据库密码（仅 KDBX 4.x） |

密码不对会明确告诉你「密码不对」，不会悄悄导进一堆空条目。

## 隐私

- **数据默认只在这台手机上**，没有账号、没有服务器、没有统计和埋点。
- 开了加密同步，云端只有**加密后的文件**：账号一份、验证码一份、密码一份，三份都只有你的同步密码能解开。别的客户端（比如网页版）读不到也不会覆盖验证码和密码。
- **密码不裸存**：存在系统钥匙串里，查看要验证；备份默认加密。
- **备份文件的取舍**：勾了「设置密码加密」才会带验证码和密码；不加密时这两个选项直接变灰——明文备份里永远不会出现能出码的密钥和能登录的密码。

## 备份与换机

「设置 → 导出备份」，得到一个 JSON 文件：

1. 默认勾上「设置密码加密」，输入一个你记得住的密码（忘了就真找不回来了）；
2. 想连验证码、密码一起带走，就把下面两个勾留着；只想备份账号关系的，可以取消；
3. 换手机时在新机上「导入备份」，选这个文件、输入密码即可。

导入前会自动存一份「恢复点」，导错了能在设置里退回去。从别的版本或网页版导出的老备份里没有验证码/密码段，导入时会**保留你手机上现有的**，不会把它们清空。

## 安装

从 [Releases](https://github.com/thehaiyang/staraccount/releases/latest) 下载 APK 直接装。以后的版本签名相同，覆盖安装，数据保留。

- 需要 Android 8.0 及以上；
- 首次安装要允许「安装未知来源应用」。

## 仓库结构

```
Android/        安卓客户端（Kotlin + Jetpack Compose）
docs/           截图等文档资源
README.md · LICENSE · NOTICE.md
```

## 自己构建

```bash
cd Android
./gradlew :app:assembleDebug        # → app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest    # 192 个单元测试
```

需要 Android SDK 和 JDK；本项目验证过的组合是 Gradle 9.6、AGP 9.5、Kotlin 2.2、compileSdk 37、JDK 25。
拉依赖需要代理时，`GRADLE_OPTS` 里带上 `-Dhttps.proxyHost` / `-Dhttps.proxyPort` 即可。

启动图标的源图在 `Android/icon-src/`（`icon-star-1024.png` 原色、`icon-classic-1024.png` 单色），构建时自动生成各密度图标；
想换成自己的，跑一次 `python icon-src/make_icons.py 你的图.jpg`，会输出两张 1024 源图和一张圆形遮罩预览。

## 参与

用着顺手就给个 Star；发现 bug 或者想要新功能，欢迎[提 Issue](https://github.com/thehaiyang/staraccount/issues)，代码改进直接提 Pull Request。
新增一种验证器导入格式只需三处改动：`Android/app/src/main/java/com/hy/star/OtpConvert.kt` 里加枚举、加识别分支、加解析函数，再把官方样本放进 `Android/app/src/test/resources/import/` 补一条用例（错误密码必须断言失败）。

## 许可

本项目以 [GNU GPL v3.0](LICENSE) 发布，自由软件，按现状提供，不附带任何担保。

- ✅ 可以：使用、修改、二次创作、再分发，包括商用
- ⚠️ 条件：分发修改版或衍生作品时，必须同样以 GPL-3.0 开源、公开完整源码，并保留原有的版权和许可声明
- 📄 应用内「设置 → 关于」也能看到完整的 GPL-3.0 全文

**上游项目**（同为 GPL-3.0，在此致谢）：

| 项目 | 作者 | 用到了什么 |
|---|---|---|
| [账号星图 Atlas](https://github.com/Ckxkx/account-atlas) | Ckxkx（阿chen） | 安卓端的界面、数据模型、加密同步、卡片与图标体系——星流账号是在它的基础上继续做的 |
| [Stratum](https://github.com/stratumauth/app) | Jamie Hodgson | 验证码内核与各家导出格式的解析（TOTP / HOTP / Steam / Yandex / mOTP） |

星流账号是非官方版本，与上面两位作者没有隶属或背书关系。上游的名称、Logo 和应用图标不在 GPL 范围内（版权归原作者），
本项目的名称与图标是自己的；应用内各网站与 App 的图标归各自所有者，只用来标识对应的服务。

第三方组件：Kotlin / Jetpack Compose / AndroidX（Apache-2.0）、zxing-android-embedded（Apache-2.0）、
OkHttp（Apache-2.0）、Bouncy Castle（MIT 风格）、SQLCipher for Android（Zetetic，BSD 风格）。详见 [NOTICE](NOTICE.md)。
