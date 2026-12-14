package com.gabri.piedranfc

import android.app.Activity
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/**
 * Android la abre sola al detectar una pegatina grabada por la app.
 * No tiene pantalla: aplica la acción (bloquear / desbloquear), vibra y se cierra.
 */
class TagActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        handle(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
        finish()
    }

    private fun handle(i: Intent?) {
        if (i == null) return
        val tag: Tag = (if (Build.VERSION.SDK_INT >= 33) {
            i.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            i.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }) ?: return

        val s = Store.sticker(this, Util.uid(tag))
        if (s == null) {
            // Una tarjeta cualquiera (bus, banco...) no debe molestar: solo avisamos si es una pegatina nuestra
            if (i.action == NfcAdapter.ACTION_NDEF_DISCOVERED) {
                Toast.makeText(applicationContext, "Pegatina no registrada en Piedra NFC", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val msg = Store.use(this, s)
        Diag.log("pegatina «${s.name}»: $msg")
        Util.vibrate(this)
        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
    }
}
