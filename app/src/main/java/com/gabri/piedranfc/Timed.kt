package com.gabri.piedranfc

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bloqueo por tiempo: bloquea unas apps y webs hasta una hora y luego las desbloquea solo.
 * Guarda qué bloqueó el temporizador para quitar solo eso al terminar.
 */
object Timed {
    private fun prefs(c: Context) = c.getSharedPreferences("piedra", Context.MODE_PRIVATE)

    fun until(c: Context): Long = prefs(c).getLong("timed_until", 0L)

    fun active(c: Context) = until(c) > System.currentTimeMillis()

    fun hhmm(t: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

    fun start(c: Context, apps: Set<String>, domains: Set<String>, endAt: Long) {
        val p = prefs(c)
        val tApps = (p.getStringSet("timed_apps", emptySet()) ?: emptySet()) + apps
        val tDoms = (p.getStringSet("timed_domains", emptySet()) ?: emptySet()) + domains
        p.edit()
            .putLong("timed_until", endAt)
            .putStringSet("timed_apps", HashSet(tApps))
            .putStringSet("timed_domains", HashSet(tDoms))
            .commit()
        Store.setBlockedDomains(c, Store.blockedDomains(c) + domains)
        Store.setBlocked(c, Store.blocked(c) + apps)
        schedule(c, endAt)
        Diag.log("bloqueo por tiempo hasta las ${hhmm(endAt)}: ${apps.size} apps, ${domains.size} webs")
    }

    /** Termina el bloqueo por tiempo: quita lo que bloqueó el temporizador. */
    fun end(c: Context, why: String) {
        val p = prefs(c)
        if (p.getLong("timed_until", 0L) == 0L) return
        val tApps = p.getStringSet("timed_apps", emptySet()) ?: emptySet()
        val tDoms = p.getStringSet("timed_domains", emptySet()) ?: emptySet()
        clear(c)
        Store.setBlockedDomains(c, Store.blockedDomains(c) - tDoms)
        Store.setBlocked(c, Store.blocked(c) - tApps)
        Diag.log("fin del bloqueo por tiempo ($why)")
    }

    /** Olvida el temporizador sin tocar lo bloqueado (p. ej. si ya se desbloqueó todo con la pegatina). */
    fun clear(c: Context) {
        prefs(c).edit().remove("timed_until").remove("timed_apps").remove("timed_domains").commit()
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi(c))
    }

    /** Por si la alarma no llegó (móvil apagado, etc.): si ya pasó la hora, termina. */
    fun checkDue(c: Context) {
        val u = until(c)
        if (u != 0L && u <= System.currentTimeMillis()) end(c, "hora pasada")
    }

    fun schedule(c: Context, endAt: Long) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi(c))
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi(c))
            }
        } catch (e: Exception) {
            Diag.log("no se pudo programar el fin del bloqueo: ${e.message}")
        }
    }

    private fun pi(c: Context) = PendingIntent.getBroadcast(
        c, 21, Intent(c, TimedEndReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}

class TimedEndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Diag.init(context)
        if (Timed.until(context) == 0L) return
        Timed.end(context, "llegó la hora")
        Toast.makeText(context.applicationContext, "🔓 Fin del bloqueo por tiempo", Toast.LENGTH_LONG).show()
    }
}
