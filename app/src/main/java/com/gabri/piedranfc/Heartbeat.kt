package com.gabri.piedranfc

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock

/**
 * Latido cada minuto mientras haya apps bloqueadas: si Android ha matado al vigilante
 * (por ejemplo, por falta de memoria con un juego pesado abierto), lo vuelve a arrancar.
 * Usa alarmas exactas, que Android sí deja que arranquen el vigilante aunque la app esté cerrada.
 */
class HeartbeatReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Diag.init(context)
        Timed.checkDue(context)
        if (!Store.anyBlocked(context)) return
        if (Store.blocked(context).isNotEmpty() && !BlockService.running) {
            Diag.log("latido: el vigilante no estaba en marcha, lo arranco")
            BlockService.sync(context, "latido")
        }
        DnsVpnService.sync(context, "latido")
        Heartbeat.schedule(context)
    }
}

object Heartbeat {
    private const val EVERY_MS = 60_000L

    private fun pi(c: Context) = PendingIntent.getBroadcast(
        c, 11, Intent(c, HeartbeatReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun schedule(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = SystemClock.elapsedRealtime() + EVERY_MS
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi(c))
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi(c))
            }
        } catch (e: Exception) {
            Diag.log("no se pudo programar el latido: ${e.message}")
        }
    }

    fun cancel(c: Context) {
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi(c))
    }
}
