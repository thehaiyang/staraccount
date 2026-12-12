package com.hy.star

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** 启动画面 (2.9, Telegram-style): just the logo, centred on the page colour. The system splash
 *  (Theme.Atlas.Starting: @color/splash_bg + atlas_splash_icon) hands over to this overlay drawn at the same size and
 *  place on the same colour, so nothing moves; the logo then grows a little and fades while the first screen shows
 *  through (calm(), ≈ 0.45 s). A tap skips the short hold.
 *  The page colour follows the app's own theme: on Android 12+ the theme is handed to the system as the app's
 *  night mode (applyNight), so the system splash and values-night/splash_bg are already dark for 深色 and light
 *  for 浅色; before 12 the system splash follows the system.
 *  Not shown with the 应用锁 on (the lock screen comes first), with animations turned off (cut straight to the
 *  app), or for the CI screenshot launches; dialogs (更新, 合并, 上次意外退出) wait until it is gone. */
object Splash {
  var on by mutableStateOf(false)
  /** the 星轨 logo unless the App 图标 is 「经典」 (AppIcon); ClassicActivity's system splash shows the 经典 artwork */
  var star = true

  /** animations off in 开发者选项 / 无障碍 (remove animations) */
  fun reduceMotion(ctx: Context): Boolean =
    runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

  /** the icon's visible size on the system splash: 128dp inside its 288dp box (atlas_splash_icon) */
  const val ICON_DP = 128

  /** Android 12+: tell the system the app's theme (深色 / 浅色 / 跟随系统), persisted by the system, so the next
   *  launch's system splash (and values-night) already match the app instead of the system. Only when it changed. */
  fun applyNight(ctx: Context, theme: String) {
    if (Build.VERSION.SDK_INT < 31) return
    val mode = when (theme) { "light" -> UiModeManager.MODE_NIGHT_NO; "system" -> UiModeManager.MODE_NIGHT_AUTO; else -> UiModeManager.MODE_NIGHT_YES }
    val prefs = ctx.getSharedPreferences("atlas.splash", Context.MODE_PRIVATE)
    if (prefs.getInt("night", -1) == mode) return
    runCatching {
      (ctx.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).setApplicationNightMode(mode)
      prefs.edit().putInt("night", mode).apply()
    }
  }
}

@Composable
fun LaunchSplash() {
  if (!Splash.on) return
  // the same colour the system splash was drawn with (values / values-night, see Splash.applyNight)
  val bg = colorResource(R.color.splash_bg)
  val out = remember { Animatable(0f) }
  var skip by remember { mutableStateOf(false) }
  LaunchedEffect(skip) {
    if (!skip) delay(150)   // a short hold so the first screen has drawn underneath
    out.animateTo(1f, calm())
    Splash.on = false
  }
  Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - out.value }.background(bg)
    .clickable(remember { MutableInteractionSource() }, null) { skip = true }, contentAlignment = Alignment.Center) {
    val s = 1f + 0.12f * out.value
    Image(painterResource(if (Splash.star) R.drawable.atlas_rounded_icon else R.drawable.atlas_rounded_icon_classic), null,
      Modifier.size(Splash.ICON_DP.dp).graphicsLayer { scaleX = s; scaleY = s })
  }
}
