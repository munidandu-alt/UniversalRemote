package dev.muni.tclremote

import android.content.Context
import android.util.AttributeSet
import android.widget.RelativeLayout
import kotlin.math.min

/**
 * Keeps the physical D-pad ring a crisp, generous circle that scales cleanly to fit
 * any phone height without clipping or requiring vertical scrolling.
 */
class SquareDpadFrame(context: Context, attrs: AttributeSet?) : RelativeLayout(context, attrs) {
    private val maxPx = (248f * resources.displayMetrics.density).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availW = MeasureSpec.getSize(widthMeasureSpec)
        val availH = MeasureSpec.getSize(heightMeasureSpec)
        val side = min(min(availW, availH), maxPx).coerceAtLeast(1)
        val exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
        super.onMeasure(exact, exact)
    }
}
