package com.gabri.piedranfc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Al reiniciar el móvil, si había apps bloqueadas, el bloqueo sigue. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) BlockService.sync(context)
    }
}
