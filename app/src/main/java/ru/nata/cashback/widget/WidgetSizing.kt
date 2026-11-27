package ru.nata.cashback.widget

import android.content.Context
import android.util.SizeF
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import ru.nata.cashback.R
import ru.nata.cashback.core.WidgetLine
import kotlin.math.roundToInt

/** Measure the actual row layout, including its icon column, rich text, wrapping and system font scale. */
internal object WidgetSizing {
    const val MIN_SP = 12f
    const val MAX_SP = 28f

    fun textSize(context: Context, rows: List<WidgetLine>, size: SizeF): Float {
        if (rows.isEmpty()) return MIN_SP
        val density = context.resources.displayMetrics.density
        // Root padding: 20dp; header: 36dp. Keep 8dp for host rounding and the last row.
        val width = ((size.width - 20f) * density).roundToInt().coerceAtLeast(1)
        val height = ((size.height - 64f) * density).roundToInt().coerceAtLeast(0)
        val row = LayoutInflater.from(context).inflate(R.layout.cashback_widget_row, FrameLayout(context), false)
        val label = row.findViewById<TextView>(R.id.widget_row_text)
        val texts = rows.map(WidgetViews::text)
        fun fits(sp: Float): Boolean {
            label.textSize = sp
            var used = 0
            for (text in texts) {
                label.text = text
                row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                used += row.measuredHeight
                if (used > height) return false
            }
            return true
        }
        // A long list keeps the readable minimum and scrolls. Otherwise grow in quarter-sp steps.
        if (!fits(MIN_SP)) return MIN_SP
        var low = (MIN_SP * 4).toInt()
        var high = (MAX_SP * 4).toInt()
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (fits(mid / 4f)) low = mid else high = mid - 1
        }
        return low / 4f
    }
}
