package com.gabri.piedranfc

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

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
        set(c, "IconMusgo", musgo)
        set(c, "IconLisa", !musgo)
    }

    private fun set(c: Context, alias: String, on: Boolean) {
        val cn = ComponentName(c, "${c.packageName}.$alias")
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (c.packageManager.getComponentEnabledSetting(cn) == state) return
        c.packageManager.setComponentEnabledSetting(cn, state, PackageManager.DONT_KILL_APP)
    }
}
