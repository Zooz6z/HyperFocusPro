package com.zeyad.hyperfocus

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

object GlassPalette {
    const val BG_DEEP = 0xFF050C18.toInt()
    const val BG_MID = 0xFF09162B.toInt()
    const val CYAN = 0xFF38BDF8.toInt()
    const val SAPPHIRE = 0xFF0EA5E9.toInt()
    const val ICE = 0xFFE0F2FE.toInt()
    const val EMERALD = 0xFF34D399.toInt()
    const val AMBER = 0xFFFBBF24.toInt()
    const val CORAL = 0xFFFB7185.toInt()
    const val TEXT_PRIMARY = 0xFFF4F9FF.toInt()
    const val TEXT_SECONDARY = 0xFFB4CBE4.toInt()
    const val TEXT_MUTED = 0xFF7B95B5.toInt()
}

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()
fun Context.dpF(value: Float): Float = value * resources.displayMetrics.density

class OpticalGlassDrawable(
    private val cornerRadiusPx: Float,
    private val tintColor: Int = 0x26122B4C,
    private val accentColor: Int = GlassPalette.CYAN,
    private val strokeWidthPx: Float = 2.4f,
    private val active: Boolean = false
) : Drawable() {

    private val rect = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val inset = strokeWidthPx / 2f
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)

        val topFill = if (active) blendAlpha(accentColor, 0x48) else tintColor
        val bottomFill = if (active) blendAlpha(accentColor, 0x22) else 0x38071325
        fillPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(topFill, bottomFill),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, fillPaint)

        // Top specular glass reflection
        highlightPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.top + rect.height() * 0.42f,
            intArrayOf(if (active) 0x38FFFFFF else 0x24FFFFFF, 0x00FFFFFF),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, highlightPaint)

        // Optical rim refraction border
        val borderTop = if (active) blendAlpha(accentColor, 0xCC) else 0x52D8EEFF
        val borderMid = if (active) blendAlpha(accentColor, 0x66) else 0x1E69B7F5
        val borderBot = if (active) 0x44FFFFFF else 0x2AFFFFFF
        borderPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(borderTop, borderMid, borderBot),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, borderPaint)
    }

    private fun blendAlpha(color: Int, alpha: Int): Int {
        return (alpha shl 24) or (color and 0x00FFFFFF)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        highlightPaint.alpha = alpha
        borderPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

class EdgeHandleDrawable(
    private val onRightEdge: Boolean,
    private val glowColor: Int = GlassPalette.CYAN
) : Drawable() {

    private val rect = RectF()
    private val barRect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val r = w * 0.55f

        rect.set(2f, 2f, w - 2f, h - 2f)
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(0xAA0C1E38.toInt(), 0xCC061122.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, r, r, bgPaint)

        borderPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(0x99E0F2FE.toInt(), (0xAA shl 24) or (glowColor and 0x00FFFFFF)),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, r, r, borderPaint)

        // Luminous inner indicator bar
        val barW = (w * 0.28f).coerceAtLeast(4f)
        val barH = h * 0.54f
        val barX = if (onRightEdge) w * 0.36f else w * 0.64f - barW
        val barY = (h - barH) / 2f
        barRect.set(barX, barY, barX + barW, barY + barH)
        glowPaint.color = glowColor
        canvas.drawRoundRect(barRect, barW / 2f, barW / 2f, glowPaint)
    }

    override fun setAlpha(alpha: Int) {
        bgPaint.alpha = alpha
        borderPaint.alpha = alpha
        glowPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bgPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

class AmbientBackdropView(context: Context) : View(context) {
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orb1Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orb2Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orb3Paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        basePaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xFF040A14.toInt(), 0xFF08162C.toInt(), 0xFF051120.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
        orb1Paint.shader = RadialGradient(
            w * 0.14f, h * 0.10f, w * 0.72f,
            intArrayOf(0x380EA5E9, 0x100284C7, Color.TRANSPARENT),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        orb2Paint.shader = RadialGradient(
            w * 0.88f, h * 0.36f, w * 0.68f,
            intArrayOf(0x2E38BDF8, 0x0C06B6D4, Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        orb3Paint.shader = RadialGradient(
            w * 0.35f, h * 0.86f, w * 0.76f,
            intArrayOf(0x2634D399, 0x0A0EA5E9, Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), basePaint)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), orb1Paint)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), orb2Paint)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), orb3Paint)
    }
}

class GlassToggle(context: Context, initialChecked: Boolean = false) : View(context) {

    var isChecked: Boolean = initialChecked
        private set
    var onCheckedChanged: ((Boolean) -> Unit)? = null

    private var progress: Float = if (initialChecked) 1f else 0f
    private var animator: ValueAnimator? = null
    private val trackRect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dpF(1.1f)
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener {
            setChecked(!isChecked, notify = true)
        }
    }

    fun setChecked(checked: Boolean, notify: Boolean = false) {
        if (isChecked == checked) return
        isChecked = checked
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, if (checked) 1f else 0f).apply {
            duration = 210L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        if (notify) onCheckedChanged?.invoke(checked)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(50f), context.dp(28f))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        val pad = context.dpF(1.2f)
        trackRect.set(pad, pad, w - pad, h - pad)

        trackPaint.color = blendColor(0x381E3A5F, 0xCC0EA5E9.toInt(), progress)
        canvas.drawRoundRect(trackRect, r, r, trackPaint)

        borderPaint.color = blendColor(0x44B4CBE4, 0xBB7DD3FC.toInt(), progress)
        canvas.drawRoundRect(trackRect, r, r, borderPaint)

        val thumbRadius = h * 0.37f
        val minX = h * 0.5f
        val maxX = w - h * 0.5f
        val cx = minX + (maxX - minX) * progress
        val cy = h * 0.5f

        thumbPaint.color = Color.WHITE
        canvas.drawCircle(cx, cy, thumbRadius, thumbPaint)
    }

    private fun blendColor(from: Int, to: Int, ratio: Float): Int {
        val a = (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * ratio).toInt()
        val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * ratio).toInt()
        val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * ratio).toInt()
        val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * ratio).toInt()
        return Color.argb(a, r, g, b)
    }
}

fun attachSpringTouch(view: View) {
    view.setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(85L).start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.animate().scaleX(1f).scaleY(1f)
                    .setDuration(170L)
                    .setInterpolator(OvershootInterpolator(1.6f))
                    .start()
            }
        }
        false
    }
}
