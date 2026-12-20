package com.gabri.piedranfc

import android.app.Activity
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Añadir una pegatina (se escanea, se graba y se configura) o editar una ya registrada (extra "uid").
 */
class RegisterActivity : Activity(), NfcAdapter.ReaderCallback {

    private var nfc: NfcAdapter? = null
    private var scanning = false
    private val dp by lazy { resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nfc = NfcAdapter.getDefaultAdapter(this)
        val uid = intent.getStringExtra("uid")
        if (uid != null) {
            showForm(uid, Store.sticker(this, uid), null)
        } else {
            showScanScreen()
        }
    }

    override fun onResume() {
        super.onResume()
        if (scanning) startReader()
    }

    override fun onPause() {
        super.onPause()
        nfc?.disableReaderMode(this)
    }

    private fun startReader() {
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        nfc?.enableReaderMode(this, this, flags, null)
    }

    private fun showScanScreen() {
        scanning = true
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(px(32), 0, px(32), 0)
        }
        root.addView(TextView(this).apply {
            text = "📲"
            textSize = 56f
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "Acerca la pegatina a la parte de atrás del móvil"
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(0, px(16), 0, px(8))
        })
        root.addView(TextView(this).apply {
            text = "Mantenla quieta un segundo: la app la va a grabar para reconocerla."
            textSize = 14f
            gravity = Gravity.CENTER
        })
        setContentView(root)
    }

    /** Se ejecuta en otro hilo cuando el lector detecta una pegatina. */
    override fun onTagDiscovered(tag: Tag) {
        val uid = Util.uid(tag)
        val written = writeOurRecord(tag)
        runOnUiThread {
            if (!scanning) return@runOnUiThread
            scanning = false
            nfc?.disableReaderMode(this)
            Util.vibrate(this)
            showForm(uid, Store.sticker(this, uid), written)
        }
    }

    /**
     * Graba en la pegatina un registro propio (tipo MIME + nombre de la app).
     * Gracias a eso, Android abre Piedra NFC directamente al detectarla, sin preguntar.
     */
    private fun writeOurRecord(tag: Tag): Boolean {
        val msg = NdefMessage(
            arrayOf(
                NdefRecord.createMime("application/vnd.piedranfc", "1".toByteArray()),
                NdefRecord.createApplicationRecord(packageName)
            )
        )
        return try {
            val ndef = Ndef.get(tag)
            if (ndef != null) {
                ndef.connect()
                val ok = ndef.isWritable && ndef.maxSize >= msg.byteArrayLength
                if (ok) ndef.writeNdefMessage(msg)
                ndef.close()
                ok
            } else {
                val f = NdefFormatable.get(tag) ?: return false
                f.connect()
                f.format(msg)
                f.close()
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun showForm(uid: String, existing: Sticker?, written: Boolean?) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(20), px(20), px(40))
        }

        root.addView(TextView(this).apply {
            text = if (existing == null) "Nueva pegatina" else "Editar pegatina"
            textSize = 24f
        })
        if (written == false) {
            root.addView(TextView(this).apply {
                text = "⚠️ No se ha podido grabar la pegatina (¿está protegida?). Funcionará igual, pero puede que Android te pregunte con qué app abrirla."
                textSize = 13f
                setPadding(0, px(8), 0, 0)
            })
        }

        root.addView(label("Nombre"))
        val name = EditText(this).apply {
            hint = "Ej. Piedra escritorio"
            setText(existing?.name ?: "")
            setSingleLine()
        }
        root.addView(name)

        root.addView(label("¿Qué hace?"))
        val modes = listOf(Store.MODE_LOCK, Store.MODE_UNLOCK, Store.MODE_TOGGLE)
        val group = RadioGroup(this)
        modes.forEachIndexed { i, m ->
            group.addView(RadioButton(this).apply {
                id = 1000 + i
                text = Util.modeText(m)
            })
        }
        group.check(1000 + modes.indexOf(existing?.mode ?: Store.MODE_LOCK).coerceAtLeast(0))
        root.addView(group)

        // Webs: una por línea. Se bloquea el dominio entero (y sus enlaces), en cualquier navegador.
        root.addView(label("Webs"))
        root.addView(TextView(this).apply {
            text = "Una por línea. Con poner «youtube.com» se bloquea toda la web, también los enlaces a vídeos y la versión móvil, en cualquier navegador. Puedes pegar un enlace entero."
            textSize = 13f
            setPadding(0, 0, 0, px(4))
        })
        val webs = EditText(this).apply {
            hint = "youtube.com\ninstagram.com"
            setText(existing?.domains?.sorted()?.joinToString("\n") ?: "")
            minLines = 2
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = false
        }
        root.addView(webs)

        root.addView(label("Apps"))
        val hint = TextView(this).apply {
            textSize = 13f
            setPadding(0, 0, 0, px(8))
        }
        root.addView(hint)
        fun updateHint() {
            hint.text = if (group.checkedRadioButtonId == 1001)
                "Si no marcas ninguna app ni pones ninguna web, esta pegatina lo desbloquea todo."
            else
                "Marca las apps que quieres bloquear."
        }
        group.setOnCheckedChangeListener { _, _ -> updateHint() }
        updateHint()

        // Cada app: icono + nombre + casilla. Tocar en cualquier parte de la fila marca la casilla.
        val boxes = Util.launchableApps(this).map { (pkg, _) ->
            val row = Util.appRow(this, pkg, grey = false)
            row.getChildAt(1).layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            val box = CheckBox(this).apply {
                tag = pkg
                isChecked = existing?.apps?.contains(pkg) == true
            }
            row.addView(box)
            row.setOnClickListener { box.isChecked = !box.isChecked }
            root.addView(row)
            box
        }

        root.addView(Button(this).apply {
            text = "Guardar"
            setOnClickListener {
                val n = name.text.toString().trim()
                val mode = modes[group.checkedRadioButtonId - 1000]
                val apps = boxes.filter { it.isChecked }.map { it.tag as String }.toSet()
                val lines = webs.text.toString().split('\n', ',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
                val bad = lines.filter { Store.cleanDomain(it) == null }
                val domains = lines.mapNotNull { Store.cleanDomain(it) }.toSet()
                when {
                    n.isEmpty() -> toast("Ponle un nombre")
                    bad.isNotEmpty() -> toast("No entiendo esta web: ${bad.first()}")
                    mode != Store.MODE_UNLOCK && apps.isEmpty() && domains.isEmpty() -> toast("Elige al menos una app o una web")
                    else -> {
                        Store.upsert(this@RegisterActivity, Sticker(uid, n, mode, apps, domains))
                        toast("Guardada")
                        finish()
                    }
                }
            }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun label(t: String) = TextView(this).apply {
        text = t
        textSize = 16f
        setPadding(0, px(20), 0, px(4))
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    private fun px(v: Int) = (v * dp).toInt()
}
