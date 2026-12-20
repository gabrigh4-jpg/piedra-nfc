package com.gabri.piedranfc

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * Vigilante del vigilante: si Android (o el ahorro de batería del fabricante) mata el servicio de bloqueo,
 * esto lo vuelve a arrancar.
 */
class WatchdogJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        BlockService.sync(this, "vigilante cada 15 min")
        DnsVpnService.sync(this, "vigilante cada 15 min")
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}

object Watchdog {
    private const val JOB_ID = 42

    /** Tarea periódica (cada ~15 min, lo mínimo que permite Android) mientras haya apps bloqueadas. */
    fun schedule(c: Context) {
        val js = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        if (js.getPendingJob(JOB_ID) != null) return
        js.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(c, WatchdogJob::class.java))
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build()
        )
    }

    fun cancel(c: Context) {
        (c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler).cancel(JOB_ID)
    }

    /** Rearranque rápido (en ~2 s) cuando el servicio se cierra sin que lo hayamos pedido. */
    fun restartSoon(c: Context) {
        Diag.log("programado rearranque en 2 s")
        val pi = PendingIntent.getForegroundService(
            c, 7, Intent(c, BlockService::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 2000, pi)
    }
}
