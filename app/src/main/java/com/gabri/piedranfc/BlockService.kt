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
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager

/**
 * Solo está en marcha mientras hay apps bloqueadas (con una notificación fija).
 * Cada medio segundo mira qué app está delante (permiso "acceso de uso") y, si está bloqueada, la tapa.
 */
class BlockService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var current: String? = null
    private var currentTime = 0L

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
        hideOverlay()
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
            hideOverlay()
            stopSelf()
            return
        }
        val pkg = foregroundApp()
        // La capa está puesta mientras la app de delante esté bloqueada, y solo se quita cuando
        // Android confirma que delante hay otra app (nunca por pulsar un botón).
        if (pkg != null && pkg in blocked) showOverlay(pkg) else hideOverlay()
    }

    // ---- Capa de bloqueo dibujada encima de todo (no depende de abrir pantallas) ----

    private var overlay: View? = null
    private var overlayPkg: String? = null
    private var lastFallbackFor = 0L

    private fun showOverlay(pkg: String) {
        if (!Settings.canDrawOverlays(this)) {
            // Sin permiso de capa: plan B, abrir la pantalla como actividad (una vez por apertura)
            if (lastFallbackFor == currentTime) return
            lastFallbackFor = currentTime
            try {
                startActivity(
                    Intent(this, BlockedActivity::class.java).putExtra("pkg", pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            } catch (_: Exception) {
            }
            return
        }
        if (overlay != null && overlayPkg == pkg) return
        hideOverlay()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val v = BlockedScreen.build(this, pkg) { dismiss() }
        v.isFocusableInTouchMode = true
        v.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_BACK) {
                if (ev.action == KeyEvent.ACTION_UP) dismiss()
                true
            } else false
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )
        try {
            wm.addView(v, lp)
            v.requestFocus()
            overlay = v
            overlayPkg = pkg
        } catch (_: Exception) {
        }
    }

    private fun hideOverlay() {
        val v = overlay ?: return
        try {
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeViewImmediate(v)
        } catch (_: Exception) {
        }
        overlay = null
        overlayPkg = null
    }

    /**
     * "Vale" o atrás: pide ir a la pantalla de inicio, pero NO quita la capa.
     * La capa se quita sola cuando de verdad estás en otra app. Si Android no deja ir al inicio,
     * la capa sigue tapando y puedes salir con el gesto del sistema.
     */
    private fun dismiss() {
        BlockedScreen.goHome(this)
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
        if (latest != null && latestTime >= currentTime) {
            current = latest
            currentTime = latestTime
        }
        trackWebApps(usm, now)
        // Si estamos en el navegador que abrió una app web bloqueada, cuenta como esa app web
        val proxy = proxyBlocked
        if (proxy != null && current == proxyBrowser) return proxy
        return current
    }

    // ---- Apps web (las que se instalan desde Chrome): se abren un instante y pasan el control al navegador ----

    private var browsers: Set<String> = emptySet()
    private var lastProcessed = 0L
    private var lastBlockedPkg: String? = null
    private var lastBlockedTime = 0L
    private var proxyBlocked: String? = null
    private var proxyBrowser: String? = null

    /** Navegadores instalados: apps que abren enlaces web. */
    private fun loadBrowsers() {
        @Suppress("DEPRECATION")
        browsers = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_ALL
        ).map { it.activityInfo.packageName }.toSet()
    }

    /**
     * Si una app bloqueada pasa a primer plano y en menos de 4 s la sustituye un navegador,
     * ese navegador queda "marcado" como la app bloqueada hasta que se cambie a otra app.
     */
    private fun trackWebApps(usm: UsageStatsManager, now: Long) {
        if (browsers.isEmpty()) loadBrowsers()
        val blocked = Store.blocked(this)
        val from = if (lastProcessed == 0L) now - 60_000 else lastProcessed
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType != UsageEvents.Event.MOVE_TO_FOREGROUND || e.timeStamp <= lastProcessed) continue
            val p = e.packageName
            when {
                p in blocked -> {
                    lastBlockedPkg = p
                    lastBlockedTime = e.timeStamp
                    proxyBlocked = null
                    proxyBrowser = null
                }
                p in browsers && lastBlockedPkg != null && e.timeStamp - lastBlockedTime <= 4000 -> {
                    proxyBlocked = lastBlockedPkg
                    proxyBrowser = p
                }
                p != proxyBrowser -> {
                    proxyBlocked = null
                    proxyBrowser = null
                }
            }
            lastProcessed = e.timeStamp
        }
        // Si se desbloquea esa app, se olvida la marca
        if (proxyBlocked != null && proxyBlocked !in blocked) {
            proxyBlocked = null
            proxyBrowser = null
        }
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
