package com.gabri.piedranfc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/**
 * Solo está en marcha mientras hay apps bloqueadas (con una notificación fija).
 * Cada medio segundo mira qué app está delante (permiso "acceso de uso") y, si está bloqueada, la tapa.
 */
class BlockService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var current: String? = null

    private val tick = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        goForeground()
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (Store.blocked(this).isEmpty()) stopSelf()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        // Si nos cierran con apps todavía bloqueadas, volvemos a arrancar
        if (Store.blocked(this).isNotEmpty()) Watchdog.restartSoon(this)
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (Store.blocked(this).isNotEmpty()) Watchdog.restartSoon(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun goForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Bloqueo activo", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lock)
            .setContentTitle("🔒 Bloqueo activo")
            .setContentText("Pasa la pegatina de desbloqueo para liberar las apps")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    private fun check() {
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!power.isInteractive) return
        val blocked = Store.blocked(this)
        if (blocked.isEmpty()) {
            stopSelf()
            return
        }
        val pkg = foregroundApp() ?: return
        if (pkg in blocked) {
            try {
                startActivity(
                    Intent(this, BlockedActivity::class.java)
                        .putExtra("pkg", pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            } catch (_: Exception) {
            }
        }
    }

    /** Última app que pasó a primer plano, según el registro de uso de Android. */
    private fun foregroundApp(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        // Se mira siempre una ventana de 30 s (no solo lo nuevo desde la última vez): algunos móviles
        // registran la apertura de una app con retraso, y así no se escapa ninguna.
        val now = System.currentTimeMillis()
        val from = if (current == null) now - 10 * 60_000 else now - 30_000
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        var latestTime = -1L
        var latest: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.timeStamp >= latestTime) {
                latestTime = e.timeStamp
                latest = e.packageName
            }
        }
        if (latest != null) current = latest
        return current
    }

    companion object {
        private const val CHANNEL = "bloqueo"

        /** Arranca el vigilante si hay apps bloqueadas y lo para si no. */
        fun sync(c: Context) {
            val i = Intent(c, BlockService::class.java)
            if (Store.blocked(c).isEmpty()) {
                Watchdog.cancel(c)
                c.stopService(i)
            } else {
                Watchdog.schedule(c)
                try {
                    c.startForegroundService(i)
                } catch (_: Exception) {
                }
            }
        }
    }
}
