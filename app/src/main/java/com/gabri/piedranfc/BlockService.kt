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
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager

/**
 * Solo está en marcha mientras hay apps bloqueadas (con una notificación fija).
 * Cada medio segundo mira qué app está delante (permiso "acceso de uso") y, si está bloqueada, la tapa.
 */
class BlockService : Service() {

    // La capa se pone y se quita en el hilo principal; las comprobaciones van en un hilo aparte,
    // para que nada de la app pueda frenarlas.
    private val handler = Handler(Looper.getMainLooper())
    private val worker = HandlerThread("vigilante").apply { start() }
    private val wh = Handler(worker.looper)
    @Volatile private var current: String? = null
    @Volatile private var currentTime = 0L
    private var lastTick = 0L

    private val tick = object : Runnable {
        override fun run() {
            val t0 = SystemClock.elapsedRealtime()
            if (lastTick > 0 && t0 - lastTick > 2500) Diag.log("RETRASO: %.1f s sin poder mirar".format((t0 - lastTick) / 1000.0))
            lastTick = t0
            try {
                check()
            } catch (e: Exception) {
                Diag.log("ERROR al comprobar: ${e.javaClass.simpleName}: ${e.message}")
            }
            val took = SystemClock.elapsedRealtime() - t0
            if (took > 1000) Diag.log("Android tardó %.1f s en responder".format(took / 1000.0))
            wh.postDelayed(this, 500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        Diag.log("servicio arrancado · batería sin restricciones: " + (if (pm.isIgnoringBatteryOptimizations(packageName)) "sí" else "NO") +
            " · capa: " + (if (Settings.canDrawOverlays(this)) "sí" else "NO"))
        goForeground()
        wh.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (Store.blocked(this).isEmpty()) stopSelf()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        Diag.log("servicio parado (apps bloqueadas: ${Store.blocked(this).size})")
        wh.removeCallbacks(tick)
        worker.quitSafely()
        hideOverlay()
        // Si nos cierran con apps todavía bloqueadas, volvemos a arrancar
        if (Store.blocked(this).isNotEmpty()) Watchdog.restartSoon(this)
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Diag.log("app quitada de recientes")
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
            handler.post { hideOverlay() }
            stopSelf()
            return
        }
        val pkg = foregroundApp()
        // La capa está puesta mientras la app de delante esté bloqueada, y solo se quita cuando
        // Android confirma que delante hay otra app (nunca por pulsar un botón).
        if (pkg != null && pkg in blocked) handler.post { showOverlay(pkg) } else handler.post { hideOverlay() }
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
            Diag.log("CAPA ON  $pkg")
        } catch (ex: Exception) {
            Diag.log("CAPA ERROR ${ex.javaClass.simpleName}: ${ex.message}")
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
        Diag.log("CAPA OFF (delante: $current)")
    }

    /**
     * "Vale" o atrás: pide ir a la pantalla de inicio, pero NO quita la capa.
     * La capa se quita sola cuando de verdad estás en otra app. Si Android no deja ir al inicio,
     * la capa sigue tapando y puedes salir con el gesto del sistema.
     */
    private fun dismiss() {
        BlockedScreen.goHome(this)
    }

    // ---- Qué apps están abiertas en pantalla ----
    // Se sigue app por app con los eventos de "abierta" (RESUMED) y "cerrada" (PAUSED/STOPPED/DESTROYED).
    // Una app bloqueada queda tapada hasta que Android diga que ESA app se ha cerrado, da igual en qué
    // orden lleguen los eventos de otras apps (el inicio o recientes a veces llegan desordenados).

    /** Estado de cada pantalla (actividad) que Android dice que está a la vista. */
    private class Shown(val pkg: String, var time: Long, var paused: Boolean)

    private val shown = HashMap<String, Shown>() // "paquete/actividad" -> estado
    private val seen = HashMap<String, Long>()
    private var lastEventTime = 0L
    private var homes: Set<String> = emptySet()
    private var lastHomeResume = 0L
    private var lastHomePause = 0L

    private fun loadHomes() {
        @Suppress("DEPRECATION")
        homes = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_ALL
        ).map { it.activityInfo.packageName }.toSet()
    }

    private fun foregroundApp(): String? {
        if (homes.isEmpty()) loadHomes()
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val from = if (lastEventTime == 0L) now - 10 * 60_000 else lastEventTime - 5000
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val type = e.eventType
            if (type != EV_RESUMED && type != EV_PAUSED && type != EV_STOPPED && type != EV_DESTROYED) continue
            val pkg = e.packageName ?: continue
            val cls = e.className ?: ""
            val key = "${e.timeStamp}|$type|$pkg|$cls"
            if (seen.containsKey(key)) continue
            seen[key] = e.timeStamp
            val comp = "$pkg/$cls"
            val short = cls.substringAfterLast('.')
            when (type) {
                EV_RESUMED -> {
                    if (pkg == packageName) shown.clear() // abrir Piedra NFC lo limpia todo
                    shown[comp] = Shown(pkg, e.timeStamp, false)
                    if (pkg in homes) lastHomeResume = maxOf(lastHomeResume, e.timeStamp)
                    if (e.timeStamp >= currentTime) {
                        current = pkg
                        currentTime = e.timeStamp
                    }
                    Diag.log("abre   $pkg $short")
                }
                EV_PAUSED -> {
                    // En pausa NO es cerrada: la app puede seguir a la vista (diálogo, permiso...)
                    shown[comp]?.let { it.paused = true; it.time = e.timeStamp }
                    if (pkg in homes) lastHomePause = maxOf(lastHomePause, e.timeStamp)
                    Diag.log("pausa  $pkg $short")
                }
                else -> {
                    // Oculta o destruida: ahora sí ha desaparecido de la pantalla
                    if (shown.remove(comp) != null) Diag.log("oculta $pkg $short")
                }
            }
            if (e.timeStamp > lastEventTime) lastEventTime = e.timeStamp
        }
        seen.entries.removeAll { it.value < lastEventTime - 15_000 }

        trackWebApps(usm, now)
        val blocked = Store.blocked(this)
        val homeActive = lastHomeResume > lastHomePause
        // Una app bloqueada sigue tapada mientras esté a la vista: abierta, o en pausa SIN que
        // se haya abierto el inicio justo al pausarse (que es lo que pasa al salir de verdad).
        val hit = shown.values.filter { s ->
            s.pkg in blocked && (!s.paused || !(homeActive && lastHomeResume >= s.time - 300))
        }.maxByOrNull { it.time }?.pkg
        if (hit != null) return hit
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
        private const val EV_RESUMED = 1
        private const val EV_PAUSED = 2
        private const val EV_STOPPED = 23
        private const val EV_DESTROYED = 24

        /** Arranca el vigilante si hay apps bloqueadas y lo para si no. */
        fun sync(c: Context, from: String = "app") {
            val i = Intent(c, BlockService::class.java)
            if (Store.blocked(c).isEmpty()) {
                if (!Store.anyBlocked(c)) {
                    Watchdog.cancel(c)
                    Heartbeat.cancel(c)
                } else {
                    Heartbeat.schedule(c)
                }
                c.stopService(i)
            } else {
                Watchdog.schedule(c)
                Heartbeat.schedule(c)
                if (running) return
                try {
                    c.startForegroundService(i)
                    Diag.log("arrancar vigilante (desde $from)")
                } catch (e: Exception) {
                    Diag.log("ANDROID NO DEJA arrancar el vigilante (desde $from): ${e.javaClass.simpleName}")
                }
            }
        }

        @Volatile
        var running = false
    }
}
