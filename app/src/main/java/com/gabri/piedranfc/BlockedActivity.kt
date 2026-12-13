package com.gabri.piedranfc

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Pantalla que tapa una app bloqueada. */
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

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#2E2C29"))
            setPadding((32 * dp).toInt(), 0, (32 * dp).toInt(), 0)
        }
        val grey = Util.greyIcon(this, pkg)
        if (grey != null) {
            root.addView(ImageView(this).apply {
                setImageDrawable(grey)
                layoutParams = LinearLayout.LayoutParams((88 * dp).toInt(), (88 * dp).toInt())
            })
        }
        root.addView(TextView(this).apply {
            text = "🔒"
            textSize = if (grey != null) 32f else 64f
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "$name está bloqueada"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, (16 * dp).toInt(), 0, (8 * dp).toInt())
        })
        root.addView(TextView(this).apply {
            text = "Ve a tu pegatina de desbloqueo para usarla."
            textSize = 16f
            setTextColor(Color.parseColor("#CFCAC2"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (32 * dp).toInt())
        })
        root.addView(Button(this).apply {
            text = "Vale"
            setOnClickListener { goHome() }
        })
        setContentView(root)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goHome()

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
