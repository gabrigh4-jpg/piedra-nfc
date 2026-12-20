package com.gabri.piedranfc

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.net.VpnService
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val dp by lazy { resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Para que se vea la notificación de "Bloqueo activo"
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        Timed.checkDue(this)
        BlockService.sync(this)
        DnsVpnService.sync(this)
        IconSwitcher.update(this)
        render()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN) {
            DnsVpnService.sync(this)
            render()
        }
    }

    private fun render() {
        val blocked = Store.blocked(this)
        val blockedWebs = Store.blockedDomains(this)
        val locked = blocked.isNotEmpty() || blockedWebs.isNotEmpty()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(24), px(20), px(40))
        }

        root.addView(TextView(this).apply {
            text = "Piedra NFC"
            textSize = 28f
        })

        // Estado actual
        root.addView(TextView(this).apply {
            text = if (locked) "🔒 Bloqueado ahora: ${blocked.size} apps, ${blockedWebs.size} webs" else "🔓 Todo desbloqueado"
            textSize = 17f
            setPadding(0, px(12), 0, px(6))
        })
        if (locked) {
            blocked.sortedBy { Util.label(this, it).lowercase() }
                .forEach { root.addView(Util.appRow(this, it, grey = true, sizeDp = 32)) }
            blockedWebs.sorted().forEach { d ->
                root.addView(TextView(this).apply {
                    text = "🌐  $d"
                    textSize = 16f
                    setTextColor(Color.GRAY)
                    setPadding(px(6), px(6), 0, px(6))
                })
            }
            root.addView(TextView(this).apply { setPadding(0, px(8), 0, 0) })
        }
        if (Timed.active(this)) {
            val left = Timed.until(this) - System.currentTimeMillis()
            root.addView(TextView(this).apply {
                text = "⏱ Bloqueo por tiempo hasta las ${Timed.hhmm(Timed.until(this@MainActivity))} (quedan ${duration(left)})"
                textSize = 16f
                setPadding(0, 0, 0, px(8))
            })
        }
        root.addView(button(if (Timed.active(this)) "⏱ Cambiar o ampliar el bloqueo por tiempo…" else "⏱ Bloquear hasta una hora…") {
            startTimedFlow()
        })

        // Permisos necesarios
        val nfc = NfcAdapter.getDefaultAdapter(this)
        if (nfc == null || !nfc.isEnabled) {
            root.addView(warn("El NFC está desactivado."))
            root.addView(button("Activar NFC") { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) })
        }
        if (!usageOn()) {
            root.addView(warn("Falta el permiso de «Acceso de uso»: sirve para saber qué app abres. Busca Piedra NFC en la lista y actívalo."))
            root.addView(button("Dar acceso de uso") { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) })
        }
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!power.isIgnoringBatteryOptimizations(packageName)) {
            root.addView(warn("El ahorro de batería puede cerrar el bloqueo al rato. Quítale la optimización de batería a Piedra NFC (elige «Permitir» o «Sin restricciones»)."))
            root.addView(button("Quitar optimización de batería") {
                try {
                    @Suppress("BatteryLife")
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }
            })
        }
        val usesWebs = Store.stickers(this).any { it.domains.isNotEmpty() }
        if (usesWebs && VpnService.prepare(this) != null) {
            root.addView(warn("Para bloquear webs, Piedra NFC necesita el permiso de VPN. Es una VPN local: solo mira los nombres de las webs y no envía nada fuera del móvil."))
            root.addView(button("Dar permiso de VPN") {
                VpnService.prepare(this)?.let {
                    @Suppress("DEPRECATION")
                    startActivityForResult(it, REQ_VPN)
                }
            })
        }
        if (!Settings.canDrawOverlays(this)) {
            root.addView(warn("Falta el permiso de «Mostrar sobre otras apps»: sirve para tapar la app bloqueada."))
            root.addView(button("Dar permiso") {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            })
        }

        // Pegatinas
        root.addView(TextView(this).apply {
            text = "Pegatinas"
            textSize = 20f
            setPadding(0, px(20), 0, px(4))
        })
        val list = Store.stickers(this)
        if (list.isEmpty()) {
            root.addView(TextView(this).apply { text = "Todavía no hay ninguna. Añade la primera." })
        }
        list.forEach { s ->
            val desc = Util.modeText(s.mode) + " · " +
                if (s.mode == Store.MODE_UNLOCK && s.apps.isEmpty() && s.domains.isEmpty()) "todo" else "${s.apps.size} apps, ${s.domains.size} webs"
            root.addView(Button(this).apply {
                text = "${s.name}\n$desc"
                isAllCaps = false
                setOnClickListener {
                    if (locked) lockedToast()
                    else startActivity(Intent(this@MainActivity, RegisterActivity::class.java).putExtra("uid", s.uid))
                }
                setOnLongClickListener {
                    if (locked) lockedToast()
                    else AlertDialog.Builder(this@MainActivity)
                        .setTitle("¿Borrar «${s.name}»?")
                        .setPositiveButton("Borrar") { _, _ -> Store.delete(this@MainActivity, s.uid); render() }
                        .setNegativeButton("Cancelar", null)
                        .show()
                    true
                }
            })
        }
        root.addView(button("+ Añadir pegatina") {
            if (locked) lockedToast() else startActivity(Intent(this, RegisterActivity::class.java))
        })
        root.addView(TextView(this).apply {
            text = "Toca una pegatina para editarla; mantén pulsado para borrarla."
            textSize = 13f
            setPadding(0, px(6), 0, 0)
        })

        // Desbloqueo de emergencia (por si pierdes la pegatina)
        if (locked) {
            root.addView(TextView(this).apply {
                text = "Emergencia"
                textSize = 20f
                setPadding(0, px(28), 0, px(4))
            })
            val at = Store.emergencyAt(this)
            val left = at + Store.EMERGENCY_WAIT_MS - System.currentTimeMillis()
            when {
                at == 0L -> root.addView(button("Pedir desbloqueo de emergencia (espera 10 min)") {
                    Store.setEmergency(this, System.currentTimeMillis()); render()
                })
                left > 0 -> {
                    root.addView(TextView(this).apply {
                        text = "Podrás desbloquear todo en ${left / 60000 + 1} min. Vuelve a abrir la app entonces."
                    })
                    root.addView(button("Cancelar la petición (las apps siguen bloqueadas)") { Store.setEmergency(this, 0L); BlockService.sync(this); render() })
                }
                else -> root.addView(button("Desbloquear todo ahora") {
                    Store.setBlockedDomains(this, emptySet()); Store.setBlocked(this, emptySet()); render()
                })
            }
        }

        // Opciones
        root.addView(TextView(this).apply {
            text = "Opciones"
            textSize = 20f
            setPadding(0, px(28), 0, px(4))
        })
        root.addView(CheckBox(this).apply {
            text = "Cambiar el icono de la app según el estado (piedra con musgo = bloqueado)"
            isChecked = IconSwitcher.enabled(this@MainActivity)
            setOnCheckedChangeListener { _, on -> IconSwitcher.setEnabled(this@MainActivity, on); render() }
        })
        root.addView(TextView(this).apply {
            text = "Icono activo según Android: " + IconSwitcher.current(this@MainActivity)
            textSize = 13f
            setTextColor(Color.GRAY)
        })
        root.addView(TextView(this).apply {
            text = "Si al cambiar el icono desaparece de tu pantalla de inicio, añádelo otra vez desde el cajón de apps; " +
                "algunos launchers lo hacen. También tienes el widget «Piedra» para la pantalla de inicio."
            textSize = 13f
        })

        root.addView(button("Diagnóstico (ver y copiar registro)") {
            val log = Diag.text()
            val tv = TextView(this).apply {
                text = log
                textSize = 11f
                setTextIsSelectable(true)
                setPadding(px(16), px(8), px(16), px(8))
            }
            AlertDialog.Builder(this)
                .setTitle("Registro del bloqueo")
                .setView(ScrollView(this).apply { addView(tv) })
                .setPositiveButton("Copiar") { _, _ ->
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Piedra NFC", log))
                    Toast.makeText(this, "Copiado: pégamelo en el chat", Toast.LENGTH_SHORT).show()
                }
                .setNeutralButton("Borrar") { _, _ -> Diag.clear() }
                .setNegativeButton("Cerrar", null)
                .show()
        })

        root.addView(TextView(this).apply {
            text = "Versión " + packageManager.getPackageInfo(packageName, 0).versionName
            textSize = 12f
            setTextColor(Color.GRAY)
            setPadding(0, px(32), 0, 0)
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun usageOn(): Boolean {
        val ops = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun lockedToast() =
        Toast.makeText(this, "Con apps bloqueadas no se puede cambiar la configuración", Toast.LENGTH_SHORT).show()

    private fun warn(t: String) = TextView(this).apply {
        text = "⚠️ $t"
        setBackgroundColor(Color.parseColor("#FFF3D6"))
        setPadding(px(12), px(12), px(12), px(12))
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun px(v: Int) = (v * dp).toInt()

    // ---- Bloqueo por tiempo ----

    /** 1) Qué bloquear  2) Hasta qué hora  3) Confirmar. */
    private fun startTimedFlow() {
        val lockers = Store.stickers(this).filter {
            it.mode != Store.MODE_UNLOCK && (it.apps.isNotEmpty() || it.domains.isNotEmpty())
        }
        if (lockers.isEmpty()) {
            Toast.makeText(this, "Primero configura una pegatina de bloqueo: ahí eliges qué apps y webs se bloquean.", Toast.LENGTH_LONG).show()
            return
        }
        val options = lockers.map { "${it.name}  (${it.apps.size} apps, ${it.domains.size} webs)" }.toMutableList()
        if (lockers.size > 1) options.add(0, "Todo lo de mis pegatinas de bloqueo")
        AlertDialog.Builder(this)
            .setTitle("¿Qué quieres bloquear?")
            .setItems(options.toTypedArray()) { _, which ->
                val chosen = if (lockers.size > 1 && which == 0) lockers else listOf(lockers[if (lockers.size > 1) which - 1 else which])
                val apps = chosen.flatMap { it.apps }.toSet()
                val domains = chosen.flatMap { it.domains }.toSet()
                pickEndTime(apps, domains)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pickEndTime(apps: Set<String>, domains: Set<String>) {
        val start = java.util.Calendar.getInstance().apply { add(java.util.Calendar.HOUR_OF_DAY, 1) }
        android.app.TimePickerDialog(this, { _, h, m ->
            val end = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, h)
                set(java.util.Calendar.MINUTE, m)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
                // Una hora que ya pasó hoy significa mañana
                if (timeInMillis <= System.currentTimeMillis() + 60_000) add(java.util.Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis
            val parts = listOfNotNull(
                if (apps.isNotEmpty()) "${apps.size} apps" else null,
                if (domains.isNotEmpty()) "${domains.size} webs" else null
            ).joinToString(" y ")
            AlertDialog.Builder(this)
                .setTitle("¿Bloquear hasta las ${Timed.hhmm(end)}?")
                .setMessage("Se bloquean $parts durante ${duration(end - System.currentTimeMillis())}. " +
                    "A esa hora se desbloquean solas. La pegatina de desbloqueo sigue funcionando por si lo necesitas antes.")
                .setPositiveButton("Bloquear") { _, _ ->
                    Timed.start(this, apps, domains, end)
                    Util.vibrate(this)
                    Toast.makeText(this, "🔒 Bloqueado hasta las ${Timed.hhmm(end)}", Toast.LENGTH_SHORT).show()
                    render()
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }, start.get(java.util.Calendar.HOUR_OF_DAY), 0, true).apply {
            setTitle("¿Hasta qué hora?")
        }.show()
    }

    private fun duration(ms: Long): String {
        val min = (ms / 60_000).coerceAtLeast(1)
        val h = min / 60
        val m = min % 60
        return when {
            h == 0L -> "$m min"
            m == 0L -> "$h h"
            else -> "$h h $m min"
        }
    }

    companion object {
        private const val REQ_VPN = 77
    }
}
