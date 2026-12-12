package com.hy.star

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

// App 图标: launcher activity-aliases (AndroidManifest), exactly one enabled. The state lives in the package manager,
// never in Store, so it is not synced or backed up and survives clearing app data. "" = 星轨 (the default,
// .LauncherDefault), "classic" = 经典 (.LauncherClassic); the 星轨 alias .LauncherStar of 2.7 is left enabled as is.
object AppIcon {
  val options = listOf("" to "星轨", "classic" to "经典")
  private fun alias(ctx: Context, name: String) = ComponentName(ctx, "${ctx.packageName}.$name")
  private fun enabled(ctx: Context, name: String) =
    ctx.packageManager.getComponentEnabledSetting(alias(ctx, name)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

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
