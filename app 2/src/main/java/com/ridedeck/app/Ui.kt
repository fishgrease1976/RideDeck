package com.ridedeck.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

object Palette {
    val BG = Color.parseColor("#10151D")
    val CARD = Color.parseColor("#1B2430")
    val CARD_ALT = Color.parseColor("#26323F")
    val ACCENT = Color.parseColor("#56D6A0")
    val TEXT = Color.parseColor("#F4F7FA")
    val MUTED = Color.parseColor("#9AA9B8")
    val DANGER = Color.parseColor("#FF6B6B")
    val WARN = Color.parseColor("#FFC857")
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.roundRect(color: Int, radiusDp: Int = 14): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

fun Context.label(
    text: String,
    sizeSp: Float = 14f,
    color: Int = Palette.TEXT,
    bold: Boolean = false
): TextView {
    val tv = TextView(this)
    tv.text = text
    tv.textSize = sizeSp
    tv.setTextColor(color)
    if (bold) tv.typeface = Typeface.DEFAULT_BOLD
    return tv
}

fun Context.button(text: String, filled: Boolean = false, size: Float = 13f, onClick: () -> Unit): TextView {
    val tv = TextView(this)
    tv.text = text
    tv.textSize = size
    tv.typeface = Typeface.DEFAULT_BOLD
    tv.gravity = Gravity.CENTER
    tv.setTextColor(if (filled) Palette.BG else Palette.ACCENT)
    tv.background = roundRect(if (filled) Palette.ACCENT else Palette.CARD_ALT, 12)
    tv.setPadding(dp(14), dp(12), dp(14), dp(12))
    tv.isClickable = true
    tv.setOnClickListener { onClick() }
    return tv
}

fun Context.card(): LinearLayout {
    val l = LinearLayout(this)
    l.orientation = LinearLayout.VERTICAL
    l.background = roundRect(Palette.CARD, 16)
    l.setPadding(dp(14), dp(12), dp(14), dp(12))
    return l
}

fun linear(w: Int, h: Int, weight: Float = 0f): LinearLayout.LayoutParams =
    LinearLayout.LayoutParams(w, h, weight)

const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

/**
 * Lets the text grow or shrink to fill its box, so numbers stay as large as the screen allows
 * on any aspect ratio. The view needs a bounded size (match_parent or a layout weight).
 */
fun TextView.autoSize(minSp: Int, maxSp: Int) {
    maxLines = 1
    setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
}

/**
 * Pads a view so its content stays clear of the camera cut-out and system bars on every side,
 * on top of the given base padding. Without this, content near a screen edge can be hidden.
 */
fun View.applySafeInsets(baseLeft: Int, baseTop: Int, baseRight: Int, baseBottom: Int) {
    setPadding(baseLeft, baseTop, baseRight, baseBottom)
    setOnApplyWindowInsetsListener { v, insets ->
        var l = 0
        var t = 0
        var r = 0
        var b = 0
        if (Build.VERSION.SDK_INT >= 30) {
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            l = i.left; t = i.top; r = i.right; b = i.bottom
        } else {
            @Suppress("DEPRECATION")
            run {
                l = insets.systemWindowInsetLeft; t = insets.systemWindowInsetTop
                r = insets.systemWindowInsetRight; b = insets.systemWindowInsetBottom
            }
            if (Build.VERSION.SDK_INT >= 28) {
                insets.displayCutout?.let {
                    l = maxOf(l, it.safeInsetLeft); t = maxOf(t, it.safeInsetTop)
                    r = maxOf(r, it.safeInsetRight); b = maxOf(b, it.safeInsetBottom)
                }
            }
        }
        v.setPadding(baseLeft + l, baseTop + t, baseRight + r, baseBottom + b)
        insets
    }
    post { requestApplyInsets() }
}

/** Small dark dialog with one text box, used for naming rides. */
fun Activity.promptText(title: String, initial: String, positive: String, onResult: (String) -> Unit) {
    val input = EditText(this)
    input.setText(initial)
    input.setSelectAllOnFocus(true)
    input.setSingleLine()
    input.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
    val box = LinearLayout(this)
    box.setPadding(dp(20), dp(8), dp(20), 0)
    box.addView(input, linear(MATCH, WRAP))
    AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(title)
        .setView(box)
        .setPositiveButton(positive) { _, _ -> onResult(input.text.toString()) }
        .setNegativeButton("Cancel", null)
        .show()
    input.requestFocus()
}
