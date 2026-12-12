package com.hy.star

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews

/** 桌面小组件: the app icon, scaled to fit and centred, with 星流账号 under it once the widget is tall enough.
 *  Plain RemoteViews (no Glance); nothing to refresh, so it is only drawn when placed or resized. */
class AtlasWidget : AppWidgetProvider() {
  override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
    ids.forEach { draw(ctx, mgr, it, mgr.getAppWidgetOptions(it)) }
  }

  override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, opts: Bundle) {
    draw(ctx, mgr, id, opts)
  }

  companion object {
    /** the name shows from this size up (dp) */
    private const val NAMED_W = 56f
    private const val NAMED_H = 92f

    private fun open(ctx: Context): PendingIntent {
      // the same launch as the home-screen icon: back to the running app, or a fresh start
      // through the enabled launcher alias, so the launch screen shows the chosen App 图标 (星轨 / 经典)
      val i = Intent().setComponent(AppIcon.launcher(ctx)).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
      return PendingIntent.getActivity(ctx, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun views(ctx: Context, named: Boolean): RemoteViews =
      RemoteViews(ctx.packageName, if (named) R.layout.widget_atlas_named else R.layout.widget_atlas).apply {
        setOnClickPendingIntent(R.id.widget_root, open(ctx))
      }

    /** re-point every placed widget after the App 图标 changed */
    fun refreshAll(ctx: Context) {
      val mgr = AppWidgetManager.getInstance(ctx)
      runCatching { mgr.getAppWidgetIds(android.content.ComponentName(ctx, AtlasWidget::class.java)).forEach { draw(ctx, mgr, it, mgr.getAppWidgetOptions(it)) } }
    }

    fun draw(ctx: Context, mgr: AppWidgetManager, id: Int, opts: Bundle?) {
      val rv = if (Build.VERSION.SDK_INT >= 31) {
        // the launcher picks the layout for the widget's real size (both orientations)
        RemoteViews(mapOf(SizeF(1f, 1f) to views(ctx, false), SizeF(NAMED_W, NAMED_H) to views(ctx, true)))
      } else {
        // portrait: width = min width, height = max height
        val w = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val h = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
        views(ctx, w >= NAMED_W && h >= NAMED_H)
      }
      mgr.updateAppWidget(id, rv)
    }
  }
}
