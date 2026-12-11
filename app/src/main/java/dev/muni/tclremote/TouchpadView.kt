package dev.muni.tclremote

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * A swipe area that stands in for the d-pad: each swipe of about a fingertip's width moves
 * the TV's focus one step (keep dragging to move several), and a quick tap presses OK.
 */
class TouchpadView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    /** Called with a KEYCODE_DPAD_* code for every step of a swipe. */
    var onMove: ((Int) -> Unit)? = null

    /** Called for a tap (also for the accessibility "click" action). */
    var onTap: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val step = 34 * density
    private val radius = 28 * density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.surface) }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = context.getColor(R.color.stroke)
    }
    private val touchDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x553B82F6 }
    private val touchRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        color = context.getColor(R.color.blue)
    }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.muted)
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
    }
    private val hint1 = context.getString(R.string.touchpad_hint_1)
    private val hint2 = context.getString(R.string.touchpad_hint_2)

    private val rect = RectF()
    private var originX = 0f
    private var originY = 0f
    private var tx = 0f
    private var ty = 0f
    private var downAt = 0L
    private var moved = false
    private var touching = false

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val inset = border.strokeWidth / 2
        rect.set(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(rect, radius, radius, fill)
        canvas.drawRoundRect(rect, radius, radius, border)
        if (touching) {
            canvas.drawCircle(tx, ty, 30 * density, touchDot)
            canvas.drawCircle(tx, ty, 30 * density, touchRing)
        } else {
            val cy = height / 2f
            canvas.drawText(hint1, width / 2f, cy - 4 * density, hint)
            canvas.drawText(hint2, width / 2f, cy + hint.textSize + 2 * density, hint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true) // don't let the page scroll
                originX = e.x; originY = e.y
                tx = e.x; ty = e.y
                downAt = e.eventTime
                moved = false
                touching = true
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                tx = e.x; ty = e.y
                val dx = tx - originX
                val dy = ty - originY
                if (abs(dx) >= step || abs(dy) >= step) {
                    val code = if (abs(dx) > abs(dy)) {
                        if (dx > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                    } else {
                        if (dy > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
                    }
                    onMove?.invoke(code)
                    moved = true
                    originX = tx; originY = ty
                }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                touching = false
                if (!moved && e.eventTime - downAt < 350) performClick()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                touching = false
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onTap?.invoke()
        return true
    }
}
