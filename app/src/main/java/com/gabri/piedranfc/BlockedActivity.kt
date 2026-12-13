package com.gabri.piedranfc

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** El dibujo de la pantalla de bloqueo: icono en gris, aviso, y abajo "Sal a tocar césped" con césped y flores. */
object BlockedScreen {
    fun build(c: Context, pkg: String, onOk: () -> Unit): View {
        val name = Util.label(c, pkg)
        val dp = c.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = FrameLayout(c).apply { setBackgroundColor(Color.parseColor("#2E2C29")) }

        val center = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(32), 0, px(32), 0)
        }
        Util.greyIcon(c, pkg)?.let { icon ->
            center.addView(ImageView(c).apply {
                setImageDrawable(icon)
                layoutParams = LinearLayout.LayoutParams(px(88), px(88))
            })
        }
        center.addView(TextView(c).apply {
            text = "$name está bloqueada"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, px(18), 0, px(8))
        })
        center.addView(TextView(c).apply {
            text = "Ve a tu pegatina de desbloqueo para usarla."
            textSize = 16f
            setTextColor(Color.parseColor("#CFCAC2"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, px(28))
        })
        center.addView(Button(c).apply {
            text = "Vale"
            setOnClickListener { onOk() }
        })
        root.addView(center, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        ).apply { bottomMargin = px(120) })

        val bottom = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        bottom.addView(TextView(c).apply {
            text = "Sal a tocar césped"
            textSize = 22f
            setTextColor(Color.parseColor("#D6E8BE"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, px(14))
        })
        bottom.addView(ImageView(c).apply {
            setImageResource(R.drawable.cesped)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_XY
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        root.addView(bottom, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        ))
        return root
    }

    fun goHome(c: Context) {
        try {
            c.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }
}

/** Plan B, solo si falta el permiso de "mostrar sobre otras apps": la misma pantalla como actividad normal. */
class BlockedActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show()
    }

    private fun show() {
        val pkg = intent.getStringExtra("pkg") ?: ""
        setContentView(BlockedScreen.build(this, pkg) { leave() })
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    private fun leave() {
        BlockedScreen.goHome(this)
        finish()
    }
}
