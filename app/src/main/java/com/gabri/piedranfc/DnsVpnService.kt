package com.gabri.piedranfc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.widget.Toast
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Bloqueo de webs en TODOS los navegadores y apps.
 *
 * Es una "VPN" que no sale del móvil: solo recibe las consultas de nombres (DNS, "¿qué IP tiene
 * youtube.com?"). Si el nombre está bloqueado responde "no existe"; si no, la reenvía al DNS normal.
 * El resto del tráfico (lo que de verdad descargan las apps) no pasa por aquí.
 */
class DnsVpnService : VpnService() {

    private var tun: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    // Como mucho 8 consultas a la vez y 100 en espera: si se acumulan (red caída), se descartan
    // las nuevas en vez de llenar la memoria.
    private val pool = java.util.concurrent.ThreadPoolExecutor(
        2, 8, 30, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.ArrayBlockingQueue(100),
        java.util.concurrent.ThreadPoolExecutor.DiscardPolicy()
    )
    private val main = Handler(Looper.getMainLooper())
    private val lastToast = HashMap<String, Long>()
    @Volatile private var upstream: List<InetAddress> = emptyList()
    @Volatile private var realNet: android.net.Network? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Diag.init(this)
        goForeground()
        if (Store.blockedDomains(this).isEmpty()) {
            // Cerrar la VPN de verdad: Android la mantiene viva mientras esté conectada
            stopVpn()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (tun == null) startVpn()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        stopVpn()
        pool.shutdownNow()
        super.onDestroy()
    }

    override fun onRevoke() {
        Diag.log("webs: el permiso de VPN se ha quitado (otra VPN o desde ajustes)")
        stopVpn()
        super.onRevoke()
    }

    private fun goForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "Webs bloqueadas", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat_lock)
            .setContentTitle("🌐 Webs bloqueadas")
            .setContentText(Store.blockedDomains(this).sorted().joinToString(", "))
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(2, n)
    }

    private fun findUpstream(): List<InetAddress> {
        // DNS de la red real (wifi / datos), para que funcione también en redes que bloquean DNS externos
        val found = mutableListOf<InetAddress>()
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            @Suppress("DEPRECATION")
            for (net in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                if (realNet == null) realNet = net
                cm.getLinkProperties(net)?.dnsServers?.filterIsInstance<Inet4Address>()?.let { found += it }
            }
        } catch (_: Exception) {
        }
        found += InetAddress.getByName("1.1.1.1")
        found += InetAddress.getByName("8.8.8.8")
        return found.distinct()
    }

    private fun startVpn() {
        try {
            upstream = findUpstream()
            val b = Builder()
                .setSession("Piedra NFC")
                .addAddress(VPN_ADDR, 32)
                .addDnsServer(DNS_ADDR)
                .addRoute(DNS_ADDR, 32) // solo el DNS falso entra en la VPN
                .setMtu(1500)
            if (Build.VERSION.SDK_INT >= 29) b.setBlocking(true)
            // MUY IMPORTANTE: si la VPN no configura IPv6, Android BLOQUEA todo el tráfico IPv6 del móvil.
            // Esta VPN solo filtra el DNS, así que el IPv6 (y el IPv4 que no va al DNS falso) sale por la red normal.
            b.allowFamily(android.system.OsConstants.AF_INET6)
            b.allowFamily(android.system.OsConstants.AF_INET)
            try { b.addDisallowedApplication(packageName) } catch (_: Exception) {}
            tun = b.establish()
            if (tun == null) {
                Diag.log("webs: falta el permiso de VPN")
                return
            }
            Diag.log("webs: bloqueo activo (${Store.blockedDomains(this).size} webs)")
            val t = Thread({ loop() }, "dns-vpn")
            reader = t
            t.start()
        } catch (e: Exception) {
            Diag.log("webs: no se pudo arrancar: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun stopVpn() {
        reader?.interrupt()
        reader = null
        try { tun?.close() } catch (_: Exception) {}
        if (tun != null) Diag.log("webs: bloqueo parado")
        tun = null
    }

    private fun loop() {
        val fd = tun ?: return
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val buf = ByteArray(32767)
        while (!Thread.currentThread().isInterrupted) {
            val n = try { input.read(buf) } catch (e: Exception) { break }
            if (n <= 0) continue
            val pkt = buf.copyOf(n)
            pool.execute { try { handle(pkt, output) } catch (_: Exception) {} }
        }
    }

    /** Un paquete IPv4/UDP dirigido al puerto 53 (DNS). */
    private fun handle(p: ByteArray, out: FileOutputStream) {
        if (p.size < 28 || (p[0].toInt() shr 4) != 4 || p[9].toInt() != 17) return
        val ihl = (p[0].toInt() and 0x0f) * 4
        val dstPort = u16(p, ihl + 2)
        if (dstPort != 53) return
        val udpLen = u16(p, ihl + 4)
        val dns = p.copyOfRange(ihl + 8, minOf(p.size, ihl + udpLen))
        val name = qname(dns) ?: return

        val reply: ByteArray = if (isBlocked(name)) {
            notifyBlocked(name)
            nxdomain(dns)
        } else {
            forward(dns) ?: return
        }
        // Una respuesta que no cabe en un paquete se manda "truncada": el móvil la repite por otra vía
        val fitted = if (reply.size > 1400) truncated(dns) else reply
        val resp = wrap(p, ihl, fitted)
        synchronized(out) { out.write(resp) }
    }

    private fun isBlocked(name: String): Boolean {
        val blocked = Store.blockedDomains(this)
        for (d in blocked) {
            for (x in withAliases(d)) {
                if (name == x || name.endsWith(".$x")) return true
            }
        }
        return false
    }

    private var failures = 0
    private var lastFailLog = 0L
    private var lastResolverLog = 0L

    /** Reenvía la consulta al DNS normal y devuelve la respuesta (o null si no contesta nadie). */
    private fun forward(q: ByteArray): ByteArray? {
        if (failures >= 3) { realNet = null; upstream = findUpstream() }
        // 1) El resolvedor de Android, por la red real (wifi / datos). Esta app está fuera de su
        //    propia VPN, así que "red por defecto" para ella es la de verdad.
        if (Build.VERSION.SDK_INT >= 29) {
            val r = viaSystemResolver(q)
            if (r != null) { failures = 0; return r }
        }
        // 2) Plan B: preguntar directamente a los DNS de la red o a 1.1.1.1 / 8.8.8.8
        for (server in upstream) {
            try {
                DatagramSocket().use { s ->
                    protect(s)
                    s.soTimeout = 2500
                    s.send(DatagramPacket(q, q.size, server, 53))
                    val rb = ByteArray(4096)
                    val rp = DatagramPacket(rb, rb.size)
                    s.receive(rp)
                    failures = 0
                    return rb.copyOf(rp.length)
                }
            } catch (_: Exception) {
            }
        }
        failures++
        val now = System.currentTimeMillis()
        if (now - lastFailLog > 10_000) {
            lastFailLog = now
            Diag.log("webs: el DNS normal no contesta ($failures fallos seguidos)")
        }
        return null
    }

    private fun viaSystemResolver(q: ByteArray): ByteArray? {
        if (Build.VERSION.SDK_INT < 29) return null
        val latch = java.util.concurrent.CountDownLatch(1)
        var answer: ByteArray? = null
        var error: String? = null
        try {
            android.net.DnsResolver.getInstance().rawQuery(
                realNet, q, android.net.DnsResolver.FLAG_EMPTY, java.util.concurrent.Executor { it.run() }, null,
                object : android.net.DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(a: ByteArray, rcode: Int) { answer = a; latch.countDown() }
                    override fun onError(e: android.net.DnsResolver.DnsException) { error = "${e.code}"; latch.countDown() }
                }
            )
            latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: Exception) {
            error = e.javaClass.simpleName
        }
        if (answer == null && error != null) {
            val now = System.currentTimeMillis()
            if (now - lastResolverLog > 60_000) { lastResolverLog = now; Diag.log("webs: resolvedor de Android falló ($error), pruebo plan B") }
        }
        return answer
    }

    private fun notifyBlocked(name: String) {
        val now = System.currentTimeMillis()
        val key = Store.blockedDomains(this).firstOrNull { d -> withAliases(d).any { name == it || name.endsWith(".$it") } } ?: name
        synchronized(lastToast) {
            if (now - (lastToast[key] ?: 0L) < 8000) return
            lastToast[key] = now
        }
        Diag.log("webs: bloqueada $name")
        main.post { Toast.makeText(applicationContext, "🔒 $key está bloqueada", Toast.LENGTH_SHORT).show() }
    }

    companion object {
        private const val CH = "webs"

        @Volatile
        var running = false
        private const val VPN_ADDR = "10.111.222.1"
        private const val DNS_ADDR = "10.111.222.2"

        /** Otros dominios que son la misma web (enlaces cortos, versión alternativa...). */
        private val ALIASES = mapOf(
            "youtube.com" to listOf("youtu.be", "youtube-nocookie.com", "youtubekids.com"),
            "instagram.com" to listOf("instagr.am"),
            "twitter.com" to listOf("x.com", "t.co"),
            "x.com" to listOf("twitter.com", "t.co"),
            "facebook.com" to listOf("fb.com", "fb.me", "fb.watch"),
            "reddit.com" to listOf("redd.it"),
            "tiktok.com" to listOf("tiktokv.com"),
            "twitch.tv" to listOf("twitch.com"),
            "wallapop.com" to listOf("wallapop.es"),
            "amazon.es" to listOf("amzn.to", "amzn.eu"),
            "amazon.com" to listOf("amzn.to", "amzn.eu")
        )

        fun withAliases(d: String): List<String> = listOf(d) + (ALIASES[d] ?: emptyList())

        /** Arranca o para el bloqueo de webs según haya webs bloqueadas y permiso de VPN. */
        fun sync(c: Context, from: String = "app") {
            val i = Intent(c, DnsVpnService::class.java)
            if (Store.blockedDomains(c).isEmpty()) {
                // Si está en marcha, se le avisa para que cierre la VPN y se pare solo
                if (running) {
                    try { c.startForegroundService(i) } catch (_: Exception) { c.stopService(i) }
                }
                return
            }
            if (VpnService.prepare(c) != null) {
                Diag.log("webs: no puedo bloquear, falta dar el permiso de VPN en la app")
                return
            }
            try {
                c.startForegroundService(i)
            } catch (e: Exception) {
                Diag.log("webs: Android no deja arrancar el bloqueo (desde $from): ${e.javaClass.simpleName}")
            }
        }

        private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xff) shl 8) or (b[o + 1].toInt() and 0xff)

        /** Nombre consultado en un mensaje DNS ("www.youtube.com"). */
        private fun qname(d: ByteArray): String? {
            if (d.size < 17) return null
            val sb = StringBuilder()
            var i = 12
            while (i < d.size) {
                val len = d[i].toInt() and 0xff
                if (len == 0) break
                if (len > 63 || i + 1 + len > d.size) return null
                if (sb.isNotEmpty()) sb.append('.')
                for (k in 1..len) sb.append((d[i + k].toInt() and 0xff).toChar())
                i += len + 1
            }
            return sb.toString().lowercase().trimEnd('.').ifEmpty { null }
        }

        /** Respuesta vacía con la marca "truncada" (TC), para respuestas demasiado grandes. */
        private fun truncated(q: ByteArray): ByteArray {
            val r = nxdomain(q)
            r[2] = (r[2].toInt() or 0x02).toByte()
            r[3] = 0x80.toByte() // RA, sin error
            return r
        }

        /** Respuesta "ese nombre no existe" a partir de la pregunta. */
        private fun nxdomain(q: ByteArray): ByteArray {
            // cabecera (12 bytes) + pregunta, sin respuestas
            var end = 12
            while (end < q.size && q[end].toInt() != 0) end += (q[end].toInt() and 0xff) + 1
            end = minOf(q.size, end + 1 + 4) // byte 0 final + tipo + clase
            val r = q.copyOf(end)
            r[2] = (0x80 or (q[2].toInt() and 0x79)).toByte() // respuesta, mismo opcode, RD
            r[3] = 0x83.toByte() // RA + NXDOMAIN
            r[4] = 0; r[5] = 1 // 1 pregunta
            for (k in 6..11) r[k] = 0 // 0 respuestas / autoridad / adicionales
            return r
        }

        /** Mete la respuesta DNS en un paquete IPv4/UDP de vuelta hacia quien preguntó. */
        private fun wrap(req: ByteArray, ihl: Int, payload: ByteArray): ByteArray {
            val total = 20 + 8 + payload.size
            val r = ByteArray(total)
            r[0] = 0x45; r[1] = 0
            r[2] = (total shr 8).toByte(); r[3] = total.toByte()
            r[4] = 0; r[5] = 0; r[6] = 0x40; r[7] = 0 // no fragmentar
            r[8] = 64; r[9] = 17
            System.arraycopy(req, 16, r, 12, 4) // origen = nuestro DNS
            System.arraycopy(req, 12, r, 16, 4) // destino = quien preguntó
            var sum = 0
            for (k in 0 until 20 step 2) sum += u16(r, k)
            while (sum shr 16 != 0) sum = (sum and 0xffff) + (sum shr 16)
            val cs = sum.inv() and 0xffff
            r[10] = (cs shr 8).toByte(); r[11] = cs.toByte()
            // UDP: puertos intercambiados, sin checksum (permitido en IPv4)
            r[20] = req[ihl + 2]; r[21] = req[ihl + 3]
            r[22] = req[ihl]; r[23] = req[ihl + 1]
            val ul = 8 + payload.size
            r[24] = (ul shr 8).toByte(); r[25] = ul.toByte()
            r[26] = 0; r[27] = 0
            System.arraycopy(payload, 0, r, 28, payload.size)
            return r
        }
    }
}
