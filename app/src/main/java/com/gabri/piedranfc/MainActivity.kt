package com.gabri.piedranfc

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val dp by lazy { resources.displayMetrics.density }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val blocked = Store.blocked(this)
        val locked = blocked.isNotEmpty()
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
            text = if (locked)
                "🔒 Bloqueadas: " + blocked.map { Util.label(this@MainActivity, it) }.sorted().joinToString(", ")
            else
                "🔓 Todo desbloqueado"
            textSize = 17f
            setPadding(0, px(12), 0, px(12))
        })

        // Permisos necesarios
        val nfc = NfcAdapter.getDefaultAdapter(this)
        if (nfc == null || !nfc.isEnabled) {
            root.addView(warn("El NFC está desactivado."))
            root.addView(button("Activar NFC") { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) })
        }
        if (!accessibilityOn()) {
            root.addView(
                warn(
                    "Falta el permiso de accesibilidad: sin él la app no puede bloquear nada.\n\n" +
                        "Ajustes → Accesibilidad → Apps instaladas → Piedra NFC → activar.\n\n" +
                        "Si sale gris o te dice que es un «ajuste restringido»: abre la info de la app, " +
                        "pulsa ⋮ (arriba a la derecha) → «Permitir ajustes restringidos», y vuelve a intentarlo."
                )
            )
            root.addView(button("Abrir accesibilidad") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
            root.addView(button("Abrir info de la app") {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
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
                if (s.mode == Store.MODE_UNLOCK && s.apps.isEmpty()) "todas las apps" else "${s.apps.size} apps"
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
                    root.addView(button("Cancelar") { Store.setEmergency(this, 0L); render() })
                }
                else -> root.addView(button("Desbloquear todo ahora") {
                    Store.setBlocked(this, emptySet()); render()
                })
            }
        }

        root.addView(TextView(this).apply {
            text = "Versión " + packageManager.getPackageInfo(packageName, 0).versionName
            textSize = 12f
            setTextColor(Color.GRAY)
            setPadding(0, px(32), 0, 0)
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun accessibilityOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val full = "$packageName/${BlockService::class.java.name}"
        val short = "$packageName/.BlockService"
        return enabled.split(':').any { it.equals(full, true) || it.equals(short, true) }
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
}
