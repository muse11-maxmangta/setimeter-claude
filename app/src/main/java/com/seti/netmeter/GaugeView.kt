package com.seti.netmeter

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

class GaugeView(context: Context) : View(context) {
    var max = 100f
        set(v) { field = v; invalidate() }
    private var value = 0f
    private var anim: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cyan = Color.parseColor("#38BDF8")
    private val green = Color.parseColor("#D946EF")

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    fun setSpeed(v: Float) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(value, v).apply {
            duration = 700
            addUpdateListener { value = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (width * 0.86f).toInt())
    }

    /** equal steps between uneven marks, so small speeds still move the needle */
    private fun marks() = floatArrayOf(0f, .001f, .005f, .01f, .05f, .1f, .2f, .5f, 1f).map { it * max }

    private fun fraction(v: Float): Float {
        val m = marks()
        if (v >= max) return 1f
        val i = (1 until m.size).first { v <= m[it] }
        return (i - 1 + (v - m[i - 1]) / (m[i] - m[i - 1])) / (m.size - 1)
    }

    private fun x(angle: Float, r: Float) = width / 2f + (cos(Math.toRadians(angle.toDouble())) * r).toFloat()
    private fun y(angle: Float, r: Float) = width * 0.46f + (sin(Math.toRadians(angle.toDouble())) * r).toFloat()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = width * 0.46f
        val r = width * 0.43f
        val sweep = 260f * fraction(value.coerceAtLeast(0f))
        fun box(k: Float) = RectF(cx - r * k, cy - r * k, cx + r * k, cy + r * k)

        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r, intArrayOf(Color.parseColor("#2A1B5E"),
            Color.parseColor("#0B0720"), Color.parseColor("#1B1146")), floatArrayOf(0f, .75f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * .025f
        p.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, cyan, green, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, p)

        p.shader = null
        p.strokeCap = Paint.Cap.BUTT
        p.strokeWidth = r * .11f
        p.color = Color.parseColor("#251D52")
        canvas.drawArc(box(.86f), 140f, 260f, false, p)
        val shader = SweepGradient(cx, cy, intArrayOf(cyan, green, green, cyan), floatArrayOf(0f, .72f, .86f, 1f))
        shader.setLocalMatrix(Matrix().apply { setRotate(135f, cx, cy) })
        p.shader = shader
        p.setShadowLayer(r * .1f, 0f, 0f, green)
        canvas.drawArc(box(.86f), 140f, sweep, false, p)
        p.clearShadowLayer()
        for (i in 0..64) {
            val a = 140f + i * 260f / 64
            p.strokeWidth = r * if (i % 8 == 0) .022f else .008f
            canvas.drawLine(x(a, r * if (i % 8 == 0) .69f else .74f), y(a, r * if (i % 8 == 0) .69f else .74f),
                x(a, r * .78f), y(a, r * .78f), p)
        }
        p.shader = null
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.color = Color.WHITE
        p.textSize = r * .085f
        val m = marks()
        for (i in m.indices) {
            val a = 140f + i * 260f / 8
            val text = java.math.BigDecimal(String.format(Locale.US, "%.2f", m[i])).stripTrailingZeros().toPlainString()
            canvas.drawText(text, x(a, r * .59f), y(a, r * .59f) + p.textSize / 3, p)
        }

        val a = 140f + sweep
        val needle = Path().apply {
            moveTo(x(a, r * .75f), y(a, r * .75f))
            lineTo(x(a + 90, r * .045f), y(a + 90, r * .045f))
            lineTo(x(a + 180, r * .13f), y(a + 180, r * .13f))
            lineTo(x(a - 90, r * .045f), y(a - 90, r * .045f))
            close()
        }
        p.color = Color.parseColor("#FF4FD8")
        p.setShadowLayer(r * .07f, 0f, 0f, p.color)
        canvas.drawPath(needle, p)
        p.clearShadowLayer()
        p.color = cyan
        canvas.drawCircle(cx, cy, r * .11f, p)
        p.color = Color.parseColor("#0B0720")
        canvas.drawCircle(cx, cy, r * .075f, p)
        p.color = Color.WHITE
        canvas.drawCircle(cx, cy, r * .03f, p)

        p.textSize = r * .25f
        p.isFakeBoldText = true
        p.setShadowLayer(r * .08f, 0f, 0f, cyan)
        canvas.drawText(String.format(Locale.US, "%.2f", value), cx, cy + r * .55f, p)
        p.isFakeBoldText = false
        p.clearShadowLayer()
        p.color = cyan
        p.textSize = r * .09f
        canvas.drawText("مگابایت بر ثانیه", cx, cy + r * .72f, p)
    }
}

class ChartView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val prefs = Store.prefs(context)
        val data = FloatArray(24) { prefs.getFloat("h$it", 0f) }
        val top = data.maxOf { it }.coerceAtLeast(0.1f)
        val w = width / 24f
        val base = height - w * 1.6f
        for (i in 0..23) {
            p.color = Color.parseColor(if (i % 2 == 0) "#38BDF8" else "#D946EF")
            val h = (data[i] / top * base).coerceAtLeast(3f)
            canvas.drawRoundRect(i * w + 3, base - h, (i + 1) * w - 3, base, 8f, 8f, p)
            if (i % 6 == 0) {
                p.color = Color.GRAY
                p.textSize = w
                canvas.drawText("$i", i * w, height - 4f, p)
            }
        }
    }
}

