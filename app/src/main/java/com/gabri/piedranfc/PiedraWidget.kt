package com.gabri.piedranfc

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Widget de la pantalla de inicio: piedra con musgo y flores si hay bloqueo, piedra lisa si no. */
class PiedraWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refresh(context)
    }

    companion object {
        fun refresh(c: Context) {
            val manager = AppWidgetManager.getInstance(c)
            val ids = manager.getAppWidgetIds(ComponentName(c, PiedraWidget::class.java))
            if (ids.isEmpty()) return
            val locked = Store.blocked(c).isNotEmpty()
            val views = RemoteViews(c.packageName, R.layout.widget_piedra).apply {
                setImageViewResource(R.id.widget_stone, if (locked) R.drawable.piedra_musgo else R.drawable.piedra_lisa)
                setTextViewText(R.id.widget_text, if (locked) "Bloqueado" else "Desbloqueado")
                setOnClickPendingIntent(
                    R.id.widget_root,
                    PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                )
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
