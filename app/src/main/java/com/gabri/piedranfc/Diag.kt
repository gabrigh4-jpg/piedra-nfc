package com.gabri.piedranfc

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registro de lo que ve el bloqueo (últimas 400 líneas), para encontrar fallos. Solo en memoria. */
object Diag {
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun log(s: String) {
        lines.addLast(fmt.format(Date()) + "  " + s)
        while (lines.size > 400) lines.removeFirst()
    }

    @Synchronized
    fun text(): String = if (lines.isEmpty()) "(vacío: todavía no ha pasado nada con el bloqueo activo)" else lines.joinToString("\n")
}
