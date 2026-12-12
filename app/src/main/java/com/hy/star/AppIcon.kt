package com.hy.star

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

// App 图标: launcher activity-aliases (AndroidManifest), exactly one enabled. The state lives in the package manager,
// not in Store, so it is never synced or backed up and survives clearing app data the same way the launcher does.
// 2.8 新 Logo: "" = 星轨 (the default), "classic" = 经典 (the old 星图 artwork, .LauncherClassic).
// 星轨 is .LauncherDefault, or .LauncherStar for people who picked 星轨 in 2.7 (that alias now carries the same 星轨
// icon): their enabled alias is left alone, so the home-screen icon keeps its place after the update.
object AppIcon {
  val options = listOf("" to "星轨", "classic" to "经典")
  private fun alias(ctx: Context, name: String) = ComponentName(ctx, "${ctx.packageName}.$name")
  private fun enabled(ctx: Context, name: String) =
    ctx.packageManager.getComponentEnabledSetting(alias(ctx, name)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

  /** the launcher entry that is enabled now (the widget opens the app through it) */
  fun launcher(ctx: Context): ComponentName = alias(ctx, when {
    enabled(ctx, "LauncherClassic") -> "LauncherClassic"
    enabled(ctx, "LauncherStar") -> "LauncherStar"
    else -> "LauncherDefault"
  })

  fun current(ctx: Context): String = if (enabled(ctx, "LauncherClassic")) "classic" else ""

  fun set(ctx: Context, key: String) {
    if (key == current(ctx)) return
    val pm = ctx.packageManager
    val on = if (key == "classic") "LauncherClassic" else "LauncherDefault"
    // enable the new one first so there is never a moment with no launcher entry
    pm.setComponentEnabledSetting(alias(ctx, on), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
    for (off in listOf("LauncherDefault", "LauncherStar", "LauncherClassic") - on)
      pm.setComponentEnabledSetting(alias(ctx, off), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
    AtlasWidget.refreshAll(ctx)
  }
}
