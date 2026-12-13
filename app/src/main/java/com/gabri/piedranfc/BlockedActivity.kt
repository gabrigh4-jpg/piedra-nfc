package com.gabri.piedranfc

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Pantalla que tapa una app bloqueada: icono en gris, aviso, y abajo césped con flores. */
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
        val name = Util.label(this, pkg)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#2E2C29")) }

        // Centro: icono gris + mensaje + botón
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(32), 0, px(32), 0)
        }
        Util.greyIcon(this, pkg)?.let { icon ->
            center.addView(ImageView(this).apply {
                setImageDrawable(icon)
                layoutParams = LinearLayout.LayoutParams(px(88), px(88))
            })
        }
        center.addView(TextView(this).apply {
            text = "$name está bloqueada"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, px(18), 0, px(8))
        })
        center.addView(TextView(this).apply {
            text = "Ve a tu pegatina de desbloqueo para usarla."
            textSize = 16f
            setTextColor(Color.parseColor("#CFCAC2"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, px(28))
        })
        center.addView(Button(this).apply {
            text = "Vale"
            setOnClickListener { goHome() }
        })
        root.addView(center, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        ).apply { bottomMargin = px(120) })

        // Abajo: "Sal a tocar césped" + césped con flores
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        bottom.addView(TextView(this).apply {
            text = "Sal a tocar césped"
            textSize = 22f
            setTextColor(Color.parseColor("#D6E8BE"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, px(14))
        })
        bottom.addView(ImageView(this).apply {
            setImageResource(R.drawable.cesped)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_XY
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        root.addView(bottom, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        ))

        setContentView(root)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goHome()

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
