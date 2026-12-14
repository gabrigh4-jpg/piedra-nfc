package com.gabri.piedranfc

import android.app.Application

/** Se ejecuta al arrancar el proceso de la app, antes que nada. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
        Diag.log("--- proceso de la app arrancado ---")
    }
}
