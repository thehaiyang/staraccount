# 星流账号 · StarAccount

<img src="./docs/screenshots/logo.png" width="104" align="right" />

> 一个把「我的账号散在哪儿」和「我的两步验证码」收进同一处的 **本地优先** Android 应用。
> 基于上游 [账号星图 Atlas](https://github.com/Ckxkx/account-atlas) 二次开发，验证码内核移植自 [Stratum](https://github.com/stratumauth/app)。

![license](https://img.shields.io/badge/license-GPL--3.0-blueviolet)
![platform](https://img.shields.io/badge/platform-Android%208.0%2B-3ddc84)
![kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7f52ff)
![compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285f4)
![version](https://img.shields.io/badge/version-1.0.0-lightgrey)
![tests](https://img.shields.io/badge/unit%20tests-192-brightgreen)

---

## 目录

- [为什么会有这个 App](#为什么会有这个-app)
- [上游项目与开源合规](#上游项目与开源合规)
- [特点](#特点)
- [界面](#界面)
- [功能详解](#功能详解)
- [数据放在哪、怎么加密](#数据放在哪怎么加密)
- [备份与恢复](#备份与恢复)
- [验证码导入支持矩阵](#验证码导入支持矩阵)
- [和同类工具的区别](#和同类工具的区别)
- [下载与安装](#下载与安装)
- [自己构建](#自己构建)
- [项目结构](#项目结构)
- [测试](#测试)
- [已知限制](#已知限制)
- [路线图](#路线图)
- [常见问题](#常见问题)
- [贡献](#贡献)
- [许可证与致谢](#许可证与致谢)

---

## 为什么会有这个 App

大多数人手里有十几个账号，散在几个邮箱、两张手机卡、几个第三方登录上；每个重要账号又都开了两步验证，
验证码躺在另一个 App 里。真出事的时候 —— 换手机、某个邮箱要停用、某个网站要改绑 —— **没人说得清哪个账号挂在哪个身份上**，
更别说一个个去找验证码。

已有的工具都把这两件事分开做：密码管理器管密码，验证器管验证码，而「这个邮箱注册过哪些站、绑过哪些第三方登录」
从来没有一张图。星流账号就是把这份**账号地图**和**验证码**放进同一个数据模型：

```
身份（邮箱 / 手机号 / 微信 QQ 卡）
  └── 网站与 App（可挂多个身份）── 分类、备注、图标、密码
                                      └── 验证码（TOTP / HOTP / Steam / …）
```

于是「GitHub 用的是哪个邮箱」「这个手机号还绑着哪些站」「停用这个邮箱会影响几个账号」都能直接看到。

## 上游项目与开源合规

**星流账号是非官方衍生版本，不是账号星图，也不是 Stratum。**

| 角色 | 项目 | 作者 | 许可证 | 本项目用到了什么 |
|---|---|---|---|---|
| 上游（主要来源） | [账号星图 Atlas](https://github.com/Ckxkx/account-atlas)（`account-atlas`，包名 `dev.huichen.atlas`） | Ckxkx（阿chen） | **GPL-3.0** | Android 端的全部源码基础：Compose 界面、数据模型与合并语义、加密同步信封、卡片/图标体系、备份格式、应用锁 |
| 上游（验证码来源） | [Stratum](https://github.com/stratumauth/app)（原名 Authenticator Pro，C# / .NET MAUI） | Jamie Hodgson | **GPL-3.0** | 验证码内核（TOTP / HOTP / Steam / Yandex / mOTP）、`CodeGrouping`、`otpauth://` 解析、17 种导出格式的解析逻辑与官方测试样本 |

本项目的改动（相对上游 account-atlas）：

1. 整体移植与改名：包名 `dev.huichen.atlas` → `com.hy.star`，品牌「账号星图」→「星流账号」（33 个 main 源文件 + 19 个测试）；
2. **新增完整的验证码模块**（约 2900 行）：内核、界面、扫码、9 种加密导出 + 12 种明文导出的导入、KeePass KDBX4 解析、独立加密同步文件与专属墓碑；
3. 同步方式收敛为 WebDAV（含飞牛OS 预设），移除 Gitee / GitHub Gist 的入口（底层仍兼容老配置）；
4. 备份导出支持验证码与密码（加密导出时可选，明文导出永不携带）；
5. 新增「关于」页：上游署名、GPL-3.0 声明与全文、第三方组件、品牌素材说明；
6. 检查更新改读自己的 GitHub Releases。

**GPL-3.0 合规要点**（本项目自身也遵守）：

- 本项目的**全部源代码**在本仓库公开，随 APK 一同提供；
- 你可以使用、修改、再分发（含商用），但**分发修改版或衍生作品时必须同样以 GPL-3.0 授权、提供完整对应源码**，并保留原有版权与许可声明；
- 本程序按现状提供，**不附带任何担保**（GPL-3.0 §15–17）；
- 应用内「设置 → 关于」同样展示这些信息与许可证全文，满足「随程序提供声明」的要求。

**品牌素材不在 GPL 范围内**：上游的名称、Logo 与应用图标版权归原作者所有（保留所有权利），不得用于以官方名义发布衍生版本；
`icons/` 下的各网站与 App 图标是各自所有者的商标与美术作品，仅用于识别对应服务。本项目的名称与图标与上游无关。

## 特点

- **账号地图**：身份卡（邮箱 / 手机号 / 微信 QQ）↔ 网站与 App 多对多关联，外加一张关系图总览；「最近添加」按时间回顾。
- **验证码就在旁边**：TOTP / HOTP / Steam / Yandex / mOTP，5 位 Steam 码、9 位数字、自定义周期、SHA1/256/512 都对；倒计时环、点击复制、HOTP 计数器自动前推。
- **导入是重头戏**：12 种明文 + 9 种加密导出（含 KeePass KDBX4、AuthPlus SQLCipher、Ente、WinAuth），全部用上游官方样本验证过；错误密码必须报错，绝不静默失败。
- **本地优先 + 端到端加密同步**：数据只在本机，同步是可选项，服务端只看到密文；验证码与密码各有独立加密文件，网页版 / iOS 永远碰不到它们。
- **密码不裸存**：密码进系统钥匙串（AES-256-GCM，`AAD = 条目 id`，API 30+ 每次查看都要指纹 / 锁屏密码），复制后 30 秒自动清剪贴板。
- **备份能真的救回来**：一个 JSON 带走身份、站点、验证码、密码；加密导出可以勾选带哪几样，明文导出永不带密钥和密码。
- **一眼看得懂的界面**：Liquid Glass 玻璃质感、4 个 tab、sheet 栈式详情页、深浅色主题、可换启动图标。

## 界面

| 卡包 | 验证码 |
|---|---|
| ![卡包](./docs/screenshots/wallet.png) | ![验证码](./docs/screenshots/otp-list.png) |

| 导出备份 | 关于（开源合规） |
|---|---|
| ![导出备份](./docs/screenshots/export.png) | ![关于](./docs/screenshots/about.png) |

启动图标：白底 + 蓝色环标，两套配色（「星轨」原色渐变 / 「经典」单色蓝），都由 `icon-src/icon-star-1024.png`、
`icon-src/icon-classic-1024.png` 在构建期生成；这两张源图可以用 `icon-src/make_icons.py` 从一张白底 logo 图重新生成
（抠蓝像素 → 去 JPEG 噪点 → 按外环居中 → 出两套 1024 PNG）。

<img src="./docs/screenshots/launcher.png" width="300" />

## 功能详解

### 卡包（tab 1）

- 三类身份：邮箱、手机号、微信 / QQ / Apple 登录卡；一张卡可被多个网站引用，也可绑定到另一个身份上（「这个微信号绑在哪个手机号」）。
- 隐私分两级：**默认隐藏账号值**（`me•••@example.com`，点眼睛才显示，切后台自动重新隐藏）、**隐藏用户名**（标签与 handle 一起遮）。
- 卡片支持自定义颜色与背景图；小组件显示当前卡包摘要。

### 全部 App（tab 2）

- 每条记录：名称、域名、112 个内置站点图标、分类（可自定义排序）、备注、挂在哪些身份上。
- 「最近添加」按时间回顾；搜索、分组、长按菜单；复制账号 / 编辑 / 删除，删除带撤销。
- 一张**关系图**（tab 4）：身份、网站、第三方登录的连线，用来回答「停用这个邮箱会牵连谁」。

### 验证码（tab 3）

- 五种类型：TOTP、HOTP、Steam（26 字符表 + 5 位码）、Yandex（PIN + SHA-256 + base26）、mOTP（md5 前 6 位十六进制）。
- 列表：搜索、分类 chips、按「分类 → 自定义顺序 → 名称」排序；倒计时环；点击复制（震动 + Toast，30 秒后自动清剪贴板）；HOTP 显示「第 N 个」并可手动前推。
- 详情：大号验证码、复制、HOTP「下一个」、信息行、删除。
- 表单：类型切换、服务名 / 账号 / 密钥 / PIN、算法 / 位数 / 周期 / 计数器、分组与备注；支持粘贴 `otpauth://` 链接自动解析。
- 扫码：`otpauth://` 建条目，Google 迁移码批量入库。
- 三种添加方式：**扫描二维码 / 输入提供的密钥 / 导入备份**。

### 导入（重点）

支持「来源 chips + 自动识别」，错误密码会明确提示，不会静默失败。明细见[支持矩阵](#验证码导入支持矩阵)。

### 同步（可选）

- 方式：**WebDAV**，内置 9 个预设：坚果云、群晖 NAS、飞牛OS、Nextcloud、AList、InfiniCLOUD、Koofr、pCloud、自定义。
  飞牛OS 预设直接给 `http://NAS地址:5005/`（HTTP 5005 / HTTPS 5006，根路径即共享文件夹列表）。
- 端到端加密：`PBKDF2-HMAC-SHA256(310k) → AES-256-GCM`，随机 salt + iv，信封格式与网页版 / iOS 一致（有跨端测试向量）。
- 三类文件各管各的：`atlas.enc.json`（身份 / 站点）、`atlas.otp.enc.json`（验证码）、`atlas.pw.enc.json`（密码）。
- 合并语义：按 `updatedAt` 取新、墓碑（删除时间）优先、90 天前的墓碑自动清理；身份 / 站点与验证码的墓碑分两张表，谁也不污染谁。

### 应用锁

- 指纹 / 面部 / 锁屏密码；可设「离开多久后重新锁定」；开启后查看完整账号也要先验证。
- 开启后不显示截屏 / 录屏 / 应用切换缩略图。

## 数据放在哪、怎么加密

| 数据 | 位置 | 加密 |
|---|---|---|
| 身份、网站、验证码 secret | `files/atlas.json`（应用沙箱） | 依赖系统沙箱隔离；验证码 secret 为明文（见[已知限制](#已知限制)） |
| 密码 | 系统钥匙串 `AndroidKeyStore`（`atlas.pw.v1`）+ `shared_prefs/atlas_pw.xml` | AES-256-GCM，StrongBox 优先，`AAD = 条目 id`，API 30+ 每次使用都要认证 |
| 密码暂存 / 同步账本 | `shared_prefs/atlas_pwsync.xml` | 设备密钥（无认证）封装，换机不迁移 |
| 云端（你开启同步才会有） | 你的 WebDAV 空间 | 同步密码派生的 AES-256-GCM，服务端只见密文 |

- 没有账号体系、没有统计、没有遥测；除「检查更新（读 GitHub Releases）」与你配置的同步空间外不访问任何服务器。
- `allowBackup="false"`；密钥库与被封装的密码不参与云备份与设备间迁移。

## 备份与恢复

「设置 → 导出备份」生成一个 JSON（可选密码加密，默认开）：

```json
{
  "app": "atlas",
  "version": 1,
  "exportedAt": "2026-12-12T10:03:45Z",
  "identities": [ … ],
  "accounts":   [ … ],
  "otp": [ { "id": "o1", "issuer": "GitHub", "secret": "JBSWY3D…", "digits": 6, "period": 30 } ],
  "pw":  { "a1": { "p": "…", "u": 1797069477296 } }
}
```

- **两个独立开关**：「包含验证码」「包含密码」，都只在**加密导出**时可用；取消加密会立刻置灰 —— 明文文件永远不带密钥和密码。
- 导入规则只有一条：**看文件里有没有那个键**。有就恢复，没有就保留本机现有数据（所以旧版 / 网页版备份不会清空你的验证码和密码）。
- 密码导入先进设备加密的暂存区，第一次「显示 / 复制」时才写进系统钥匙串 —— 导入不需要为每条密码验证一次。
- 导入前会自动存一份「恢复点」，出错可在设置里一键退回。

## 验证码导入支持矩阵

**明文（12 种，官方样本验证）**

| 来源 | 识别依据 |
|---|---|
| URI 列表 / Ente 明文 | 文本含 `otpauth://` |
| HTML（Stratum 导出） | `<!doctype` / `<table` |
| Google 验证器 | `otpauth-migration://`（protobuf） |
| andOTP | `[` 开头的 JSON 数组 |
| Aegis | JSON 有 `db` |
| Bitwarden / Bitwarden Auth | JSON 有 `items`（`login.totp`） |
| FreeOTP+ | JSON 有 `tokens` |
| 2FAS | JSON 有 `services` / `servicesEncrypted` |
| Proton | JSON 有 `entries` |
| LastPass | JSON 有 `accounts` |

**加密（9 种，全部用上游官方样本 + 其测试口令验证）**

| 来源 | KDF / 加密 | 备注 |
|---|---|---|
| Stratum 备份 | Argon2id(t=3, m=64MiB, p=4) + AES-256-GCM | 文件头 `AUTHENTICATORPRO`；旧格式 PBKDF2-SHA1 + AES-CBC |
| Aegis | scrypt + 两层 AES-GCM | `key_params` 为下划线命名 |
| andOTP | PBKDF2-SHA1 + AES-GCM | **salt 是 12 字节**，不是 16 |
| 2FAS | PBKDF2-SHA256 10000 + AES-GCM | `密文:salt:iv` |
| Bitwarden | PBKDF2-SHA256 / Argon2id + AES-256-CBC + HMAC | Argon2 的 salt 还要再 SHA-256 |
| TOTP Authenticator | SHA-256(密码) + AES-CBC/PKCS7 | 整个文件是 base64，JSON 前后有杂字节 |
| WinAuth | 传统 ZipCrypto | 自写 zip 解析 + raw Inflate |
| AuthPlus | SQLCipher 3 | `PRAGMA cipher_compatibility=3` 必须写在 `preKey` |
| Ente | Argon2id + XChaCha20-Poly1305 secretstream | MAC 校验降级为格式校验（见已知限制） |
| KeePass | KDBX4：AES-KDF / Argon2d / Argon2id；外层 AES-CBC / ChaCha20 / Twofish-CBC | 只支持 KDBX4 + 纯密码；跳过 History 与回收站 |

## 和同类工具的区别

| | 星流账号 | 密码管理器（Bitwarden / 1Password） | 验证器（Aegis / Stratum） |
|---|---|---|---|
| 管密码 | ✅ 存系统钥匙串 | ✅ 存库 | ❌ |
| 管验证码 | ✅ 内置，可导入上表全部格式 | 部分支持 | ✅ 专业 |
| 账号 ↔ 身份关系图 | ✅ 核心功能 | ❌ | ❌ |
| 数据默认只在本机 | ✅ | 视配置 | ✅ |
| 端到端加密同步 | ✅ WebDAV / Gist | ✅ 官方云 | 部分 |
| 加密备份带验证码与密码 | ✅ 可选 | ✅ | ✅ |
| 开源 | ✅ GPL-3.0 | 部分 | ✅ |

一句话：**它不是为了替代专业密码管理器，而是给「我到底有哪些账号、挂在哪」这个问题一张地图，顺手把验证码放在隔壁。**

## 下载与安装

从 [Releases](https://github.com/thehaiyang/staraccount/releases) 下载 APK，覆盖安装即可，数据不会丢（首次安装需允许「安装未知来源应用」）。

- 系统要求：Android 8.0（API 26）及以上；
- 内置 `arm64-v8a` 原生库（SQLCipher，用于 AuthPlus 备份导入）；
- 发版说明（更新日志）会自动出现在应用「设置 → 软件更新」里。

## 自己构建

需要 Android SDK 与 JDK。本机验证过的组合：

| 组件 | 版本 | 备注 |
|---|---|---|
| Gradle | 9.6.0（wrapper） | 已缓存就别动版本 |
| AGP | 9.5.1 | 由 `gradle/libs.versions.toml` 提供 |
| Kotlin | 2.2.10 | AGP 9 内置，不再 `apply org.jetbrains.kotlin.android` |
| compileSdk / targetSdk / minSdk | 37 / 36 / 26 | `compileSdk { version = release(37) }` 新 DSL |
| JDK | 25（Adoptium） | 给 Gradle 守护进程用 |

```bash
export JAVA_HOME=/path/to/jdk-25
# 拉 AAR 需要代理时（可选）
export GRADLE_OPTS="-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7890 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7890"

./gradlew :app:assembleDebug          # → app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest      # 192 个单测
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

发布构建：`STAR_VERSION=1.0.0 STAR_BUILD=1 ./gradlew :app:assembleRelease`（版本号来自环境变量，默认 `1.0.0` / `1`）。

`local.properties` 里的 `sdk.dir` 指向你自己的 SDK（该文件不入库）。

## 项目结构

```
app/src/main/java/com/hy/star/
  MainActivity.kt     Shell：4 个 tab（卡包 / 验证码 / 全部 App / 关系图）、sheet 栈、TabBar
  WalletScreen.kt     卡包      SitesScreen.kt  全部 App    MapScreen.kt  关系图
  Model.kt            数据模型 AtlasData / Identity / Account / OtpAccount、Merge（合并与墓碑）
  Store.kt            单例状态、撤销、时间戳、持久化、备份导出 / 导入、墓碑归属
  Crypto.kt           同步信封（PBKDF2 310k + AES-GCM）与加密备份（PBKDF2 210k）
  Sync.kt             加密同步主流程（WebDAV / Gist，兼容老配置）
  OtpSync.kt          验证码独立通道（atlas.otp.enc.json）
  PwSync.kt           密码账本 + 设备密钥封装（无认证，供静默同步）
  SavedSync.kt        已保存的同步连接（AAD = id，端内加密）
  Password.kt         密码：AndroidKeyStore（按条认证）、剪贴板 30 秒自清
  Otp.kt              验证码内核：Base32、HMAC-SHA1/256/512、RFC 4226 截断、5 种类型、otpauth 解析
  OtpConvert.kt       17 种导出格式的解析（明文 + 加密）
  OtpImport.kt        Stratum 备份（AUTHENTICATORPRO）+ JSON 映射
  KeePass.kt          KDBX4：头部 TLV / VariantDictionary / Argon2 / 分块 HMAC / 内层流
  OtpScreen.kt        验证码界面；Forms.kt / Components.kt / Glass.kt  共用 UI 组件与玻璃质感
  AppLock.kt          应用锁；About.kt 关于与许可证；Updates.kt / UpdateModel.kt 检查更新
  Categories.kt       分类；Presets.kt 站点预设；Icons.kt / AppIcon.kt 图标；Widget.kt 小组件
app/src/test/java/com/hy/star/   192 个单测（加密向量 / 导入样本 / 合并语义 / 备份 / 更新解析）
icons/  backgrounds/  icon-src/   构建期资源：112 个站点图标、卡片背景、启动图标源图
tools/testvectors/                与网页版 / iOS 共用的加密测试向量
```

## 测试

```bash
./gradlew :app:testDebugUnitTest
```

192 个 JVM 单测，覆盖：

- **算法**：RFC 4226 十组 HOTP、RFC 6238 SHA1/256/512 全向量、Steam / Yandex / mOTP 逐字节比对；
- **导入**：12 种明文 + 9 种加密格式，官方样本 + 正确/错误口令断言（错误必须抛异常）、KeePass 11 个样本（含回收站、KDBX3、篡改文件）；
- **同步与合并**：取新、墓碑优先、两张墓碑表互不污染、90 天过期、跨端加密向量（与网页版 / iOS 互通）；
- **备份**：验证码与密码段的写入 / 读回 / 「有没有那个键」的两种语义、加密信封、`PwMerge.absorb` 规则；
- **更新**：GitHub Release 解析、markdown 拆分、多 apk 选择、404 语义、一天一次的限流。

## 已知限制

- 验证码 secret 在本机 `atlas.json` 里是明文（依赖应用沙箱隔离；云端那份是加密的）。后续会加 Keystore 派生密钥。
- KeePass 只支持 KDBX4 + 纯密码；KDBX3、key file、`TimeOtp-*` 老字段还不支持（会明确报错）。
- Ente 备份的 MAC 校验被降级为格式校验（明文正确，完整性校验未能逐字节复刻）。
- 同步方式只剩 WebDAV 入口（Gist 底层保留，老配置继续可用）。
- `targetSdk` 36；升 37 前需要跑一遍全量回归。

## 路线图

- [ ] 验证码 secret 的 Keystore 加密（需配合手动导出，避免换机丢种子）
- [ ] KeePass KDBX3 + key file 支持
- [ ] Ente MAC 校验恢复（照 libsodium 源码对 nonce 增量）
- [ ] 自建备份的「一键换机」流程打磨
- [ ] 桌面 / 网页端只读视图（账号地图）

## 常见问题

**Q：它和账号星图是什么关系？**
星流账号是账号星图 Android 端的**移植 + 二次开发**（GPL-3.0 允许，但必须同样开源）。界面与数据模型来自上游，
验证码模块是本项目新增，其内核与导入能力移植自 Stratum。两者都是 **GPL-3.0**，本项目源码已公开在仓库里。

**Q：会把我的数据上传吗？**
不会。默认只在本机；只有你自己开启同步后，才会把**加密后的**文件写进你自己的 WebDAV / Gist 空间。

**Q：为什么明文备份不能带验证码和密码？**
一是不想给用户一个「以为安全其实全是明文密钥」的文件，二是备份的主要用途是「换机能恢复」，而恢复只需要加密备份就能做到。

**Q：记录丢了怎么办？**
「设置 → 导入备份」旁边有「恢复…」——每次导入 / 清空 / 载入示例之前都会自动存一份恢复点。

**Q：能导入我心里的那个老 App 吗？**
看[支持矩阵](#验证码导入支持矩阵)。若它导出的格式不在表里，欢迎提 issue 并附一份脱敏样本。

## 贡献

欢迎 issue 与 PR：

1. 新导入格式：在 `OtpConvert.Source` 加枚举 → `detect()` 加识别分支 → `parse()` 加分支 → 官方样本放进 `app/src/test/resources/import/` 并补用例（**错误密码必须断言失败**）；
2. UI / 文案改动：请附截图；
3. 提交前跑 `./gradlew :app:testDebugUnitTest`（必须全绿）。

由于是 GPL-3.0 项目，提交 PR 即表示你同意以 GPL-3.0 授权你的改动。

## 许可证与致谢

本项目以 **GNU General Public License v3.0** 发布，全文见 [LICENSE](LICENSE)。
自由软件，按现状提供，**不附带任何担保**；分发修改版或衍生作品时，必须同样以 GPL-3.0 授权、提供完整对应源码，并保留原有版权与许可声明。

- 上游：[账号星图 Atlas](https://github.com/Ckxkx/account-atlas) · Copyright (C) 2026 Ckxkx（阿chen） · GPL-3.0
- 上游：[Stratum](https://github.com/stratumauth/app) · Jamie Hodgson · GPL-3.0
- 第三方组件：Kotlin / Jetpack Compose / AndroidX（Apache-2.0）、zxing-android-embedded（Apache-2.0）、OkHttp（Apache-2.0）、Bouncy Castle（MIT 风格）、SQLCipher for Android（Zetetic，BSD 风格）
- 品牌素材：上游的名称、Logo 与应用图标**不在 GPL 范围内**，版权归原作者所有；`icons/` 下的站点图标归各自所有者，仅用于识别对应服务。详见 [NOTICE.md](NOTICE.md)。

应用内「设置 → 关于」展示了同样的上游署名、许可证全文与品牌说明。
