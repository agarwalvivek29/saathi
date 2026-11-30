package com.saathi.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.sin

enum class BubbleState { IDLE, LISTENING, THINKING, SPEAKING, WAITING }

/** Full-screen, touch-through layer: highlight ring, tap ripples, caption card, mode chip. */
class Layer(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    var highlight: Rect? = null
    var caption: String = ""
    var heard: String = ""
    var mode: String = ""
    private var ripple: PointF? = null
    private var rippleAt = 0L
    private val loc = IntArray(2)

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#FF8A00") }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.parseColor("#33FF8A00") }
    private val dim = Paint().apply { color = Color.parseColor("#66000000") }
    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F21B1F3B") }
    private val chip = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 16 * d; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val sp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B8C1FF"); textSize = 12 * d }
    private val cp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 10 * d; typeface = Typeface.DEFAULT_BOLD }
    private val rp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#FF8A00") }

    fun tap(x: Float, y: Float) { ripple = PointF(x, y); rippleAt = SystemClock.uptimeMillis(); invalidate() }

    override fun onDraw(c: Canvas) {
        getLocationOnScreen(loc)
        c.translate(-loc[0].toFloat(), -loc[1].toFloat())
        val now = SystemClock.uptimeMillis()
        var animating = false
        val w = width.toFloat() + loc[0]
        val h = height.toFloat() + loc[1]

        highlight?.let { r ->
            val pad = 10 * d
            val rf = RectF(r.left - pad, r.top - pad, r.right + pad, r.bottom + pad)
            // dim everything except the target
            val path = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(0f, 0f, w, h, Path.Direction.CW)
                addRoundRect(rf, 18 * d, 18 * d, Path.Direction.CW)
            }
            c.drawPath(path, dim)
            val pulse = ((sin(now / 220.0) + 1) / 2).toFloat()
            c.drawRoundRect(RectF(rf.left - 8 * d * pulse, rf.top - 8 * d * pulse, rf.right + 8 * d * pulse, rf.bottom + 8 * d * pulse), 22 * d, 22 * d, glow)
            ring.strokeWidth = 4 * d
            c.drawRoundRect(rf, 18 * d, 18 * d, ring)
            animating = true
        }

        ripple?.let { p ->
            val t = (now - rippleAt) / 600f
            if (t < 1f) {
                rp.strokeWidth = 5 * d * (1 - t)
                rp.alpha = (255 * (1 - t)).toInt()
                c.drawCircle(p.x, p.y, 14 * d + 40 * d * t, rp)
                glow.alpha = (120 * (1 - t)).toInt()
                c.drawCircle(p.x, p.y, 16 * d, glow)
                glow.alpha = 255
                glow.color = Color.parseColor("#33FF8A00")
                animating = true
            } else ripple = null
        }

        if (caption.isNotEmpty()) {
            val margin = 14 * d
            val inner = 14 * d
            val cw = (w - 2 * margin - 2 * inner).toInt()
            val main = StaticLayout.Builder.obtain(caption, 0, caption.length, tp, cw).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.1f).build()
            val sub = if (heard.isNotEmpty()) "Aapne kaha: \"$heard\"" else ""
            val subL = if (sub.isNotEmpty()) StaticLayout.Builder.obtain(sub, 0, sub.length, sp, cw).setMaxLines(2).build() else null
            val chipH = if (mode.isNotEmpty()) 22 * d else 0f
            val ch = inner * 2 + main.height + (subL?.height?.plus(8 * d) ?: 0f) + chipH
            val targetBottom = highlight?.let { it.centerY() > h * 0.55f } ?: true
            val top = if (targetBottom) loc[1] + 60 * d else h - ch - 70 * d
            val rf = RectF(margin, top, w - margin, top + ch)
            c.drawRoundRect(rf, 22 * d, 22 * d, card)
            var y = top + inner
            if (mode.isNotEmpty()) {
                val label = if (mode == "guide") "GUIDE ME" else "DO IT FOR ME"
                chip.color = Color.parseColor(if (mode == "guide") "#FF8A00" else "#22A06B")
                val tw = cp.measureText(label)
                c.drawRoundRect(RectF(margin + inner, y, margin + inner + tw + 16 * d, y + 17 * d), 8.5f * d, 8.5f * d, chip)
                c.drawText(label, margin + inner + 8 * d, y + 12.3f * d, cp)
                y += chipH
            }
            if (subL != null) { c.save(); c.translate(margin + inner, y); subL.draw(c); c.restore(); y += subL.height + 8 * d }
            c.save(); c.translate(margin + inner, y); main.draw(c); c.restore()
        }
        if (animating) postInvalidateOnAnimation()
    }
}

/** The floating Saathi button. */
@SuppressLint("ViewConstructor")
class Bubble(ctx: Context, private val wm: WindowManager, private val lp: WindowManager.LayoutParams,
             private val onTap: () -> Unit, private val onLong: () -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    var state = BubbleState.IDLE
        set(v) { field = v; postInvalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 30 * d; typeface = Typeface.DEFAULT_BOLD }
    private var downX = 0f; private var downY = 0f; private var startX = 0; private var startY = 0; private var downAt = 0L; private var moved = false

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = 30 * d
        val now = SystemClock.uptimeMillis()
        val color = when (state) {
            BubbleState.IDLE -> "#FF8A00"; BubbleState.LISTENING -> "#E5484D"; BubbleState.THINKING -> "#5B6CFF"
            BubbleState.SPEAKING -> "#22A06B"; BubbleState.WAITING -> "#FF8A00"
        }
        if (state == BubbleState.LISTENING) {
            p.color = Color.parseColor("#55E5484D")
            c.drawCircle(cx, cy, r + 6 * d + 14 * d * Recorder.level, p)
        }
        if (state == BubbleState.WAITING || state == BubbleState.SPEAKING) {
            p.color = Color.parseColor(if (state == BubbleState.WAITING) "#44FF8A00" else "#4422A06B")
            c.drawCircle(cx, cy, r + 4 * d + 6 * d * ((sin(now / 250.0) + 1) / 2).toFloat(), p)
        }
        p.color = Color.parseColor(color)
        p.setShadowLayer(8 * d, 0f, 3 * d, Color.parseColor("#55000000"))
        c.drawCircle(cx, cy, r, p)
        p.clearShadowLayer()
        if (state == BubbleState.THINKING) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 4 * d; p.color = Color.WHITE
            val a = (now / 3 % 360).toFloat()
            c.drawArc(RectF(cx - r + 7 * d, cy - r + 7 * d, cx + r - 7 * d, cy + r - 7 * d), a, 100f, false, p)
            p.style = Paint.Style.FILL
        } else {
            c.drawText("स", cx, cy + 10 * d, tp)
        }
        if (state != BubbleState.IDLE) postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; downAt = SystemClock.uptimeMillis(); moved = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX; val dy = e.rawY - downY
                if (abs(dx) > 12 * d || abs(dy) > 12 * d) moved = true
                if (moved) { lp.x = startX - dx.toInt(); lp.y = startY + dy.toInt(); wm.updateViewLayout(this, lp) }
            }
            MotionEvent.ACTION_UP -> if (!moved) {
                if (SystemClock.uptimeMillis() - downAt > 700) onLong() else onTap()
            }
        }
        return true
    }

    companion object {
        fun params(d: Float) = WindowManager.LayoutParams(
            (76 * d).toInt(), (76 * d).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.END or Gravity.TOP; x = (8 * d).toInt(); y = (520 * d).toInt() }
    }
}
