package com.hy.star

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 关于 (2.13). 合规信息都摆在这一页上，不藏在别处：
 *   - 这是什么：account-atlas 的 Android 端移植 + 二次开发，OTP 内核与导入能力移植自 Stratum；非官方版本
 *   - 上游项目：名字、作者、许可证、仓库地址（可直接点开）
 *   - 许可证：本程序整体 GPL-3.0，附「查看全文」；修改版 / 衍生作品分发时必须同样以 GPL-3.0 提供源码
 *   - 第三方组件与各自的许可证
 *   - 品牌与图标：上游 Logo / 应用图标不在 GPL 范围内（版权归原作者），站点图标归各自所有者
 *
 * 上游 account-atlas 的 NOTICE.md 要求：保留版权与许可声明、不得以官方版名义发布。本页就是那个「保留声明」。
 */

private const val ATLAS_REPO = "https://github.com/Ckxkx/account-atlas"
private const val ATLAS_URL = "https://huichen.dev/account-atlas"
private const val STRATUM_REPO = "https://github.com/stratumauth/app"

@Composable
fun AboutPage(back: () -> Unit, showLicense: () -> Unit) {
  val uri = LocalUriHandler.current
  Column {
    SheetBar("设置", "关于", null, onLeft = back, leftIcon = true)
    FormScroll {
      Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.mipmap.ic_launcher_flat), null, Modifier.size(76.dp).clip(RoundedCornerShape(17.dp)))
        Spacer(Modifier.height(12.dp))
        T("星流账号", 20f, FontWeight.SemiBold)
        T("版本 " + Updater.installed + " · GNU GPL v3.0", 14f, color = pal.secondary, modifier = Modifier.padding(top = 4.dp))
      }

      FormGroup(header = "这是什么") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Para("星流账号是「账号星图」（account-atlas）Android 端的移植与二次开发：界面、数据模型、加密同步（WebDAV / Gist）与卡片样式都来自它，在此之上增加了完整的动态口令（验证码）模块。")
          Para("验证码的内核（TOTP / HOTP / Steam / Yandex / mOTP）以及各家 App 导出格式的导入能力（Aegis、andOTP、2FAS、Bitwarden、KeePass 等）移植自 Stratum。")
          Para("本项目是非官方版本：与上面两个项目的作者没有隶属、赞助或背书关系，官方版本只从各自仓库发布。")
          Para("本项目的全部改动同样以 GPL-3.0 开源，源码公开在下面的仓库里。")
        }
      }

      FormGroup(header = "上游项目") {
        SettingRow(Icons.Outlined.Code, "账号星图 Atlas", trailing = { T("Ckxkx（阿chen） · GPL-3.0", 13f, color = pal.secondary) }, chevron = true) {
          runCatching { uri.openUri(ATLAS_REPO) }
        }
        Divider()
        SettingRow(Icons.Outlined.Code, "Stratum · 2FA", trailing = { T("Jamie Hodgson · GPL-3.0", 13f, color = pal.secondary) }, chevron = true) {
          runCatching { uri.openUri(STRATUM_REPO) }
        }
      }

      FormGroup(header = "许可证", footer = "本程序不提供任何担保，包括适销性和特定用途适用性的担保（GPL-3.0 §15–17）。") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Para("本程序是自由软件：你可以按自由软件基金会发布的 GNU 通用公共许可证第 3 版（GPL-3.0）的条款使用、修改和再分发，包括商用。")
          Para("分发修改版或衍生作品时，必须同样以 GPL-3.0 授权、提供完整对应源码，并保留原有的版权与许可声明。")
        }
        Divider()
        SettingRow(Icons.Outlined.Description, "查看 GNU GPL v3.0 全文", color = pal.accent, chevron = true, onClick = showLicense)
      }

      FormGroup(header = "第三方组件") {
        Comp("Kotlin · Jetpack Compose", "Apache-2.0")
        Divider()
        Comp("zxing-android-embedded", "Apache-2.0")
        Divider()
        Comp("OkHttp", "Apache-2.0")
        Divider()
        Comp("Bouncy Castle", "MIT 风格（Bouncy Castle Licence）")
        Divider()
        Comp("SQLCipher for Android（Zetetic）", "BSD 风格")
        Divider()
        Comp("AndroidX · Material Icons", "Apache-2.0")
      }

      FormGroup(header = "品牌与图标", footer = "如需以本项目的名义分发衍生版本，请替换这些素材为自己的图标。") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Para("上游项目的名称、Logo 与应用图标不在 GPL 范围内，版权归原作者所有（保留所有权利），本页仅作署名与来源说明。")
          Para("应用内的各网站与 App 图标（icons/）是各自所有者的商标与美术作品，仅用于识别对应服务，不在本项目许可范围内。")
        }
      }

      FormGroup(header = "本项目") {
        SettingRow(Icons.Outlined.Code, "GitHub 仓库", trailing = { T("thehaiyang/staraccount", 13f, color = pal.secondary) }, chevron = true) {
          runCatching { uri.openUri(UpdateInfo.REPO_URL) }
        }
        Divider()
        SettingRow(Icons.Outlined.NewReleases, "版本发布（Releases）", chevron = true) {
          runCatching { uri.openUri(UpdateInfo.RELEASES) }
        }
      }
    }
  }
}

@Composable
private fun Para(text: String, color: androidx.compose.ui.graphics.Color = pal.secondary) {
  Text(text, fontSize = 13.sp, color = color, lineHeight = 19.sp)
}

@Composable
private fun Comp(name: String, license: String) {
  Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    T(name, 15f, modifier = Modifier.weight(1f))
    T(license, 13f, color = pal.secondary)
  }
}

/** GPL-3.0 全文（res/raw/license_gpl3.txt，与上游 LICENSE 同一份文本） */
@Composable
fun LicensePage(back: () -> Unit) {
  val ctx = LocalContext.current
  val text = remember {
    runCatching { ctx.resources.openRawResource(R.raw.license_gpl3).bufferedReader().use { it.readText() } }
      .getOrDefault("许可证文本读不出来")
  }
  Column {
    SheetBar("关于", "开源许可证", null, onLeft = back, leftIcon = true)
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
      Text(
        text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = pal.secondary,
        lineHeight = 16.sp, textAlign = TextAlign.Start,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 32.dp),
      )
    }
  }
}
