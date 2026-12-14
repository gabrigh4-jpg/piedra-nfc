package com.gabri.piedranfc

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de lo que ve el bloqueo, para encontrar fallos. Se guarda en un archivo para que
 * sobreviva aunque Android cierre la app (últimas ~600 líneas).
 */
object Diag {
    private val fmt = SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.US)
    private var file: File? = null

    fun init(c: Context) {
        if (file == null) file = File(c.applicationContext.filesDir, "diagnostico.txt")
    }

    @Synchronized
    fun log(s: String) {
        val f = file ?: return
        try {
            f.appendText(fmt.format(Date()) + "  " + s + "\n")
            if (f.length() > 120_000) {
                val keep = f.readLines().takeLast(600)
                f.writeText(keep.joinToString("\n") + "\n")
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun text(): String {
        val f = file ?: return "(sin registro)"
        return try {
            if (!f.exists() || f.length() == 0L) "(vacío)" else f.readLines().takeLast(400).joinToString("\n")
        } catch (e: Exception) {
            "(no se pudo leer: ${e.message})"
        }
    }

    @Synchronized
    fun clear() {
        try { file?.writeText("") } catch (_: Exception) {}
    }
}
