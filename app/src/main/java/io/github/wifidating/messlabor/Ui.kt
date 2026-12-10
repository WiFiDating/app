package io.github.wifidating.messlabor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Farben und Bausteine im Stil des Labors (dunkel, Rosa/Blau-Verlauf). */
object Ui {
    val BG = Color.parseColor("#11143A")
    val CARD = Color.parseColor("#1B1F4D")
    val LINE = Color.parseColor("#34388A")
    val LINE3 = Color.parseColor("#4A4FA8")
    val TXT = Color.parseColor("#F4F5FF")
    val SOFT = Color.parseColor("#DFE2FF")
    val SUB = Color.parseColor("#A8AEDB")
    val PINK = Color.parseColor("#FF8FAB")
    val BLUE = Color.parseColor("#6FD0FF")
    val RED = Color.parseColor("#FF8A8A")

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun card(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(c, 16); setPadding(p, p, p, p)
        background = GradientDrawable().apply { setColor(CARD); cornerRadius = dp(c, 18).toFloat(); setStroke(dp(c, 1), LINE) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(c, 12) }
    }

    fun text(c: Context, t: String, size: Float = 16f, color: Int = SOFT, bold: Boolean = false) = TextView(c).apply {
        text = t; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    fun button(c: Context, t: String, primary: Boolean, f: () -> Unit) = Button(c).apply {
        text = t; isAllCaps = false; textSize = 16f; minHeight = dp(c, 52); minimumHeight = dp(c, 52)
        setTextColor(if (primary) BG else TXT); setTypeface(typeface, if (primary) Typeface.BOLD else Typeface.NORMAL)
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (primary) intArrayOf(PINK, BLUE) else intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT)
        ).apply { cornerRadius = dp(c, 16).toFloat(); if (!primary) setStroke(dp(c, 1), LINE3) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 8) }
        setOnClickListener { f() }
    }

    fun edit(c: Context, hint: String, value: String, number: Boolean = false) = EditText(c).apply {
        this.hint = hint; setText(value); textSize = 16f
        setTextColor(TXT); setHintTextColor(SUB)
        if (number) inputType = android.text.InputType.TYPE_CLASS_NUMBER
        val p = dp(c, 14); setPadding(p, p, p, p)
        background = GradientDrawable().apply { setColor(BG); cornerRadius = dp(c, 14).toFloat(); setStroke(dp(c, 1), LINE) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 8) }
    }

    fun check(c: Context, t: String, on: Boolean) = CheckBox(c).apply {
        text = t; isChecked = on; textSize = 16f; setTextColor(SOFT); minHeight = dp(c, 48)
        buttonTintList = android.content.res.ColorStateList.valueOf(BLUE)
    }
}

/** Live-Kurve: Akku (blau) und Strom (rosa) seit Messstart. */
class LiveChart(c: Context) : View(c) {
    private val pl = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.SUB; textSize = 11f * c.resources.displayMetrics.scaledDensity }
    private val gp = Paint().apply { color = Ui.LINE; style = Paint.Style.STROKE; strokeWidth = 2f }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(context, 170))

    override fun onDraw(cv: Canvas) {
        val d = MeasureService.hist.toList()
        val l = Ui.dp(context, 8).toFloat(); val r = width - l; val t = Ui.dp(context, 10).toFloat(); val b = height - Ui.dp(context, 26).toFloat()
        cv.drawRect(l, t, r, b, gp)
        if (d.size < 2) { cv.drawText("Kurve erscheint nach ein paar Takten", l + 12, (t + b) / 2, tp); return }
        val x1 = d.last()[0].coerceAtLeast(1f)
        fun line(idx: Int, col: Int) {
            val v = d.map { it[idx] }.filter { it >= 0 }
            if (v.size < 2) return
            var lo = v.min(); var hi = v.max(); if (hi - lo < 1f) { hi += 1f; lo -= 1f }
            val path = Path()
            d.forEachIndexed { i, p ->
                val x = l + p[0] / x1 * (r - l); val y = t + (1 - (p[idx] - lo) / (hi - lo)) * (b - t)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            pl.color = col; cv.drawPath(path, pl)
        }
        line(2, Ui.PINK); line(1, Ui.BLUE)
        cv.drawText("blau: Akku %   rosa: Strom mA   ${(x1 / 60).toInt()} Min", l, height - 6f, tp)
    }
}
