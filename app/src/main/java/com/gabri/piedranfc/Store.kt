package com.gabri.piedranfc

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.Drawable
import android.nfc.Tag
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.os.VibrationEffect
import android.os.Vibrator
import org.json.JSONArray
import org.json.JSONObject

/** Una pegatina registrada. mode: "lock" (solo bloquea), "unlock" (solo desbloquea), "toggle" (alterna). */
data class Sticker(
    val uid: String,
    val name: String,
    val mode: String,
    val apps: Set<String>,
    val domains: Set<String> = emptySet() // webs: "youtube.com" bloquea también m.youtube.com, www..., etc.
)

/** Todo se guarda en el móvil, en SharedPreferences. Nada sale del teléfono. */
object Store {
    const val MODE_LOCK = "lock"
    const val MODE_UNLOCK = "unlock"
    const val MODE_TOGGLE = "toggle"
    const val EMERGENCY_WAIT_MS = 10 * 60 * 1000L

    private fun prefs(c: Context) = c.getSharedPreferences("piedra", Context.MODE_PRIVATE)

    fun stickers(c: Context): List<Sticker> {
        val arr = JSONArray(prefs(c).getString("stickers", "[]"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val a = o.getJSONArray("apps")
            val d = o.optJSONArray("domains") ?: JSONArray()
            Sticker(
                o.getString("uid"),
                o.getString("name"),
                o.getString("mode"),
                (0 until a.length()).map { a.getString(it) }.toSet(),
                (0 until d.length()).map { d.getString(it) }.toSet()
            )
        }
    }

    private fun save(c: Context, list: List<Sticker>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("uid", s.uid)
                    .put("name", s.name)
                    .put("mode", s.mode)
                    .put("apps", JSONArray(s.apps.toList()))
                    .put("domains", JSONArray(s.domains.toList()))
            )
        }
        prefs(c).edit().putString("stickers", arr.toString()).commit()
    }

    fun sticker(c: Context, uid: String): Sticker? = stickers(c).find { it.uid == uid }

    fun upsert(c: Context, s: Sticker) = save(c, stickers(c).filter { it.uid != s.uid } + s)

    fun delete(c: Context, uid: String) = save(c, stickers(c).filter { it.uid != uid })

    fun blocked(c: Context): Set<String> = prefs(c).getStringSet("blocked", emptySet())?.toSet() ?: emptySet()

    fun setBlocked(c: Context, apps: Set<String>) {
        val e = prefs(c).edit().putStringSet("blocked", HashSet(apps))
        if (apps.isEmpty()) e.putLong("emergency", 0L)
        e.commit()
        if (apps.isEmpty() && blockedDomains(c).isEmpty()) Timed.clear(c)
        BlockService.sync(c)
        PiedraWidget.refresh(c)
        IconSwitcher.update(c)
    }

    /** Webs bloqueadas ahora mismo (dominios). */
    fun blockedDomains(c: Context): Set<String> = prefs(c).getStringSet("blocked_domains", emptySet())?.toSet() ?: emptySet()

    fun setBlockedDomains(c: Context, d: Set<String>) {
        prefs(c).edit().putStringSet("blocked_domains", HashSet(d)).commit()
        DnsVpnService.sync(c)
    }

    /** ¿Hay algo bloqueado (apps o webs)? */
    fun anyBlocked(c: Context) = blocked(c).isNotEmpty() || blockedDomains(c).isNotEmpty()

    fun emergencyAt(c: Context): Long = prefs(c).getLong("emergency", 0L)

    fun setEmergency(c: Context, t: Long) {
        prefs(c).edit().putLong("emergency", t).commit()
    }

    /** Aplica la acción de una pegatina (apps y webs) y devuelve el mensaje para el usuario. */
    fun use(c: Context, s: Sticker): String {
        val b = blocked(c).toMutableSet()
        val d = blockedDomains(c).toMutableSet()
        val lock = when (s.mode) {
            MODE_LOCK -> true
            MODE_UNLOCK -> false
            else -> s.apps.none { it in b } && s.domains.none { it in d }
        }
        return if (lock) {
            b.addAll(s.apps)
            d.addAll(s.domains)
            setBlockedDomains(c, d)
            setBlocked(c, b)
            val parts = listOfNotNull(
                if (s.apps.isNotEmpty()) "${s.apps.size} apps" else null,
                if (s.domains.isNotEmpty()) "${s.domains.size} webs" else null
            )
            "🔒 ${s.name}: ${parts.joinToString(" y ")} bloqueadas"
        } else {
            if (s.apps.isEmpty() && s.domains.isEmpty()) {
                b.clear(); d.clear()
            } else {
                b.removeAll(s.apps); d.removeAll(s.domains)
            }
            setBlockedDomains(c, d)
            setBlocked(c, b)
            if (b.isEmpty() && d.isEmpty()) "🔓 ${s.name}: todo desbloqueado" else "🔓 ${s.name}: desbloqueado"
        }
    }

    /**
     * Convierte lo que escribe el usuario en un dominio limpio:
     * "https://www.YouTube.com/watch?v=x" -> "youtube.com".
     */
    fun cleanDomain(raw: String): String? {
        var t = raw.trim().lowercase()
        if (t.isEmpty()) return null
        t = t.substringAfter("://")
        t = t.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        t = t.removePrefix("www.").removePrefix("m.").trim('.')
        if (!t.contains('.') || t.any { !(it.isLetterOrDigit() || it == '.' || it == '-') }) return null
        return t
    }
}

object Util {
    fun uid(tag: Tag): String = tag.id.joinToString("") { "%02X".format(it) }

    fun modeText(mode: String) = when (mode) {
        Store.MODE_LOCK -> "Solo bloquea"
        Store.MODE_UNLOCK -> "Solo desbloquea"
        else -> "Bloquea y desbloquea (alterna)"
    }

    /** Apps con icono en el menú, ordenadas por nombre. */
    fun launchableApps(c: Context): List<Pair<String, String>> {
        val pm = c.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        return pm.queryIntentActivities(i, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .filter { it.first != c.packageName }
            .sortedBy { it.second.lowercase() }
    }

    fun label(c: Context, pkg: String): String = try {
        val pm = c.packageManager
        @Suppress("DEPRECATION")
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pkg
    }

    fun icon(c: Context, pkg: String): Drawable? = try {
        c.packageManager.getApplicationIcon(pkg)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** Icono en gris y semitransparente, para las apps bloqueadas. */
    fun greyIcon(c: Context, pkg: String): Drawable? = icon(c, pkg)?.mutate()?.apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        alpha = 130
    }

    /** Fila con icono + nombre de app. Si grey = true, la pinta en gris. */
    fun appRow(c: Context, pkg: String, grey: Boolean, sizeDp: Int = 40): LinearLayout {
        val dp = c.resources.displayMetrics.density
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * dp).toInt(), 0, (4 * dp).toInt())
        }
        row.addView(ImageView(c).apply {
            setImageDrawable(if (grey) greyIcon(c, pkg) else icon(c, pkg))
            layoutParams = LinearLayout.LayoutParams((sizeDp * dp).toInt(), (sizeDp * dp).toInt())
        })
        row.addView(TextView(c).apply {
            text = label(c, pkg)
            textSize = 16f
            if (grey) setTextColor(Color.GRAY)
            setPadding((12 * dp).toInt(), 0, 0, 0)
        })
        return row
    }

    fun vibrate(c: Context) {
        try {
            @Suppress("DEPRECATION")
            val v = c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createOneShot(70, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }
}
