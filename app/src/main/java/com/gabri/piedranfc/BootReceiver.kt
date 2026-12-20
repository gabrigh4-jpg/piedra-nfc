package com.gabri.piedranfc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Al reiniciar el móvil o actualizar la app, si había apps bloqueadas, el bloqueo sigue. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Al encender el móvil y al instalar una versión nueva: si había bloqueo, vuelve a arrancar
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Diag.log("aviso del sistema: ${intent.action?.substringAfterLast('.')}")
            Timed.checkDue(context)
            if (Timed.active(context)) Timed.schedule(context, Timed.until(context))
            BlockService.sync(context, "sistema")
            DnsVpnService.sync(context, "sistema")
        }
    }
}
