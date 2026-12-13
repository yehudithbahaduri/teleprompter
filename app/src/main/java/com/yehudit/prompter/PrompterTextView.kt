package com.yehudit.prompter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.util.TypedValue
import android.view.View

/**
 * מציג טקסט גדול עם גלילה בתת-פיקסלים (חלקה).
 * כיוון הטקסט נקבע לכל פסקה לפי התו החזק הראשון, וברירת המחדל היא ימין לשמאל.
 */
class PrompterTextView(context: Context) : View(context) {

    private val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setShadowLayer(dp(2f), 0f, 0f, Color.BLACK)
    }
    private var layout: StaticLayout? = null
    private val padH = dp(16f).toInt()
    var padTop = dp(12f).toInt()
        set(v) { field = v; invalidate() }

    var text: CharSequence = ""
        set(v) { field = v; rebuild(); offset = 0f }

    /** כמה פיקסלים הטקסט גלל מההתחלה. */
    var offset = 0f
        set(v) { field = v.coerceIn(0f, maxOffset); invalidate() }

    /** הגלילה מסתיימת כשהשורה האחרונה עוברת את ראש החלון. */
    val maxOffset: Float get() = (layout?.height ?: 0).toFloat()

    val atEnd: Boolean get() = offset >= maxOffset - 0.5f

    fun setTextSizeSp(sp: Int) {
        val ratio = if (maxOffset > 0f) offset / maxOffset else 0f
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp.toFloat(), resources.displayMetrics)
        rebuild()
        offset = ratio * maxOffset
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) {
            val ratio = if (maxOffset > 0f) offset / maxOffset else 0f
            rebuild()
            offset = ratio * maxOffset
        }
    }

    private fun rebuild() {
        val w = width - 2 * padH
        layout = if (w <= 0) null else
            StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                .setLineSpacing(0f, 1.2f)
                .setIncludePad(true)
                .build()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return
        canvas.save()
        canvas.translate(padH.toFloat(), padTop - offset)
        l.draw(canvas)
        canvas.restore()
    }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}
