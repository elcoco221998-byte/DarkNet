package dev.darknet

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dev.darknet.data.Formatters
import dev.darknet.data.ShareState
import dev.darknet.data.ShareStatus

class DarkNetWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = buildViews(context, ShareService.status.value)
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, views)
        }
    }

    companion object {
        fun buildViews(context: Context, status: ShareStatus): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_darknet)
            val title = when (status.state) {
                ShareState.STARTING -> "Iniciando…"
                ShareState.ACTIVE -> "Compartiendo"
                ShareState.STOPPING -> "Deteniendo…"
                else -> "DarkNet"
            }
            val subtitle = if (status.isActive) {
                "${status.devices.size} conectados · ${Formatters.bytes(status.bytesUp + status.bytesDown)}"
            } else {
                "Toca para compartir"
            }
            rv.setTextViewText(R.id.widget_title, title)
            rv.setTextViewText(R.id.widget_subtitle, subtitle)
            rv.setInt(
                R.id.widget_icon,
                "setBackgroundResource",
                if (status.isActive) R.drawable.widget_dot_on else R.drawable.widget_dot_off
            )

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pending = when {
                status.isActive -> PendingIntent.getForegroundService(
                    context,
                    31,
                    Intent(context, ShareService::class.java).setAction(ShareService.ACTION_STOP),
                    flags
                )
                status.isBusy || ShizukuBridge.state.value != ShizukuState.READY -> PendingIntent.getActivity(
                    context,
                    32,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    flags
                )
                else -> PendingIntent.getForegroundService(
                    context,
                    33,
                    Intent(context, ShareService::class.java),
                    flags
                )
            }
            rv.setOnClickPendingIntent(R.id.widget_root, pending)
            return rv
        }

        fun updateAll(context: Context, status: ShareStatus) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context) ?: return
                val ids = mgr.getAppWidgetIds(ComponentName(context, DarkNetWidget::class.java))
                if (ids.isEmpty()) return
                val views = buildViews(context, status)
                for (id in ids) {
                    mgr.updateAppWidget(id, views)
                }
            }
        }
    }
}
