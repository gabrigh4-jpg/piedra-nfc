package com.gabri.piedranfc

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Cambia el icono de la app según el estado: piedra con musgo si hay bloqueo, piedra lisa si no.
 * Funciona con dos "alias" de la pantalla principal, cada uno con su icono; se activa uno y se desactiva el otro.
 */
object IconSwitcher {
    private const val PREF = "icon_dinamico"

    fun enabled(c: Context) = c.getSharedPreferences("piedra", Context.MODE_PRIVATE).getBoolean(PREF, true)

    fun setEnabled(c: Context, on: Boolean) {
        c.getSharedPreferences("piedra", Context.MODE_PRIVATE).edit().putBoolean(PREF, on).commit()
        update(c)
    }

    fun update(c: Context) {
        val musgo = enabled(c) && Store.blocked(c).isNotEmpty()
        // Primero se activa el nuevo y luego se apaga el viejo, para que nunca se quede sin icono
        if (musgo) {
            set(c, "IconMusgo", true); set(c, "IconLisa", false)
        } else {
            set(c, "IconLisa", true); set(c, "IconMusgo", false)
        }
    }

    private fun set(c: Context, alias: String, on: Boolean) {
        val cn = ComponentName(c, "${c.packageName}.$alias")
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (c.packageManager.getComponentEnabledSetting(cn) == state) return
        var flags = PackageManager.DONT_KILL_APP
        if (Build.VERSION.SDK_INT >= 33) flags = flags or PackageManager.SYNCHRONOUS
        c.packageManager.setComponentEnabledSetting(cn, state, flags)
    }

    /** Qué icono tiene activo Android ahora mismo (para comprobar que el cambio se ha aplicado). */
    fun current(c: Context): String {
        val cn = ComponentName(c, "${c.packageName}.IconMusgo")
        return if (c.packageManager.getComponentEnabledSetting(cn) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) "piedra con musgo" else "piedra lisa"
    }
}
