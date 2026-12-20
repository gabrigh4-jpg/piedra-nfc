package com.gabri.piedranfc

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Se ejecuta al arrancar el proceso de la app, antes que nada. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
        Diag.log("--- proceso de la app arrancado ---")
        logWhyLastProcessDied()

        // Si la app se cuelga por un fallo mío, que quede apuntado en el registro
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            Diag.log("FALLO DE LA APP en hilo '${thread.name}': ${e.javaClass.simpleName}: ${e.message}")
            e.stackTrace.take(6).forEach { Diag.log("    en $it") }
            previous?.uncaughtException(thread, e)
        }
    }

    /** Android guarda por qué se cerró la app la última vez (Android 11+). Lo apuntamos. */
    private fun logWhyLastProcessDied() {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val prefs = getSharedPreferences("piedra", Context.MODE_PRIVATE)
            val seen = prefs.getLong("ultimo_cierre_visto", 0L)
            val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US)
            val exits = am.getHistoricalProcessExitReasons(packageName, 0, 5)
                .filter { it.timestamp > seen }
                .sortedBy { it.timestamp }
            for (x in exits) {
                Diag.log(
                    "cierre anterior (${fmt.format(Date(x.timestamp))}): ${reason(x.reason)}" +
                        (x.description?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                        " · señal/estado ${x.status}" +
                        " · prioridad al morir: ${importance(x.importance)}" +
                        " · memoria ${x.pss / 1024} MB"
                )
            }
            exits.maxOfOrNull { it.timestamp }?.let { prefs.edit().putLong("ultimo_cierre_visto", it).apply() }
        } catch (e: Exception) {
            Diag.log("no se pudo leer el motivo del cierre: ${e.message}")
        }
    }

    /** Lo "importante" que era la app para Android cuando la mató (cuanto más bajo, antes la mata). */
    private fun importance(i: Int) = when {
        i <= 100 -> "primer plano ($i)"
        i <= 125 -> "servicio en primer plano ($i)"
        i <= 230 -> "perceptible ($i)"
        i <= 300 -> "servicio ($i)"
        i <= 400 -> "en caché, la primera en morir ($i)"
        else -> "sin proceso ($i)"
    }

    private fun reason(r: Int) = when (r) {
        1 -> "la app se cerró sola"
        2 -> "Android la mató (señal)"
        3 -> "FALTA DE MEMORIA en el móvil"
        4 -> "FALLO de la app"
        5 -> "FALLO interno de la app"
        6 -> "la app no respondía (ANR)"
        7 -> "fallo al arrancar"
        8 -> "cambio de permisos"
        9 -> "gasto excesivo de recursos"
        10 -> "cerrada por el usuario (forzar detención)"
        11 -> "detenida por el usuario"
        12 -> "cayó otra app de la que dependía"
        14 -> "congelada por el sistema"
        15, 16 -> "actualización de la app"
        else -> "otro motivo ($r)"
    }
}
