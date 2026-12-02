package com.ridedeck.app

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar

/** Opening screen: the RideDeck rider and name for a moment, then the dashboard. */
class SplashActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)

        val root = FrameLayout(this)
        root.setBackgroundColor(Palette.BG)

        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER_HORIZONTAL

        val logo = ImageView(this)
        logo.setImageResource(R.drawable.ic_launcher_foreground)
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        column.addView(logo, linear(dp(150), dp(150)))

        val name = label("RIDEDECK", 34f, Palette.TEXT, true)
        name.letterSpacing = 0.08f
        name.gravity = Gravity.CENTER
        column.addView(name, linear(WRAP, WRAP).also { it.topMargin = dp(4) })

        val bar = ProgressBar(this)
        bar.isIndeterminate = true
        bar.indeterminateTintList = ColorStateList.valueOf(Palette.ACCENT)
        column.addView(bar, linear(dp(30), dp(30)).also { it.topMargin = dp(14) })

        root.addView(column, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        setContentView(root)

        main.postDelayed({
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }, 1600)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
