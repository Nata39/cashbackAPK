package ru.nata.cashback

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.roundToInt

/** Find light neutral card surfaces, independently of bank, column count and reading order. */
internal object OcrCardRegions {
    fun find(bitmap: Bitmap): List<Rect> {
        val width = minOf(360, bitmap.width)
        val height = (bitmap.height.toFloat() * width / bitmap.width).roundToInt()
        val small = Bitmap.createScaledBitmap(bitmap, width, height, false)
        val pixels = IntArray(width * height)
        small.getPixels(pixels, 0, width, 0, 0, width, height)
        if (small !== bitmap) small.recycle()
        val mask = BooleanArray(pixels.size) { i ->
            val color = pixels[i]
            val r = color shr 16 and 255; val g = color shr 8 and 255; val b = color and 255
            val hi = maxOf(r, g, b); val lo = minOf(r, g, b)
            hi - lo <= 14 && lo >= 220 && hi <= 249
        }
        val queue = IntArray(pixels.size)
        val regions = mutableListOf<Rect>()
        for (seed in mask.indices) {
            if (!mask[seed]) continue
            var read = 0; var size = 1
            queue[0] = seed; mask[seed] = false
            var left = width; var top = height; var right = 0; var bottom = 0
            while (read < size) {
                val i = queue[read++]; val x = i % width; val y = i / width
                left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y)
                fun add(n: Int) { if (mask[n]) { mask[n] = false; queue[size++] = n } }
                if (x > 0) add(i - 1)
                if (x + 1 < width) add(i + 1)
                if (y > 0) add(i - width)
                if (y + 1 < height) add(i + width)
            }
            val w = right - left + 1; val h = bottom - top + 1
            if (w < width * .2f || h < width * .12f || h > height * .45f || size < w * h * .45f) continue
            val scale = bitmap.width.toFloat() / width
            regions += Rect((left * scale).toInt(), (top * scale).toInt(),
                ((right + 1) * scale).roundToInt().coerceAtMost(bitmap.width),
                ((bottom + 1) * scale).roundToInt().coerceAtMost(bitmap.height))
        }
        return regions.sortedWith(compareBy<Rect> { it.top / maxOf(1, width / 20) }.thenBy { it.left })
    }
}
