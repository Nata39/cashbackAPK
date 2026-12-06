package ru.nata.cashback

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import ru.nata.cashback.core.OcrCardText
import kotlin.math.abs
import kotlin.math.roundToInt

/** Read list rows in dark bank screens separately from their coloured icons and controls. */
internal object DarkListOcr {
    private val rate = Regex("(?iu)(?:до\\s*)?[−–-]?\\s*\\d+(?:[.,]\\d+)?\\s*%")
    private data class Word(val text: String, val box: Rect)
    private data class Anchor(val text: String, val box: Rect, val trailing: Boolean)
    data class Result(val text: String, val cards: List<OcrCardText>)

    fun isDark(bitmap: Bitmap): Boolean {
        var dark = 0; var count = 0
        for (y in bitmap.height / 10 until bitmap.height * 9 / 10 step maxOf(1, bitmap.height / 40)) {
            for (x in bitmap.width / 10 until bitmap.width * 9 / 10 step maxOf(1, bitmap.width / 40)) {
                val c = bitmap.getPixel(x, y)
                if (maxOf(Color.red(c), Color.green(c), Color.blue(c)) < 90) dark++
                count++
            }
        }
        return dark > count * .6f
    }

    fun read(bitmap: Bitmap, root: String, combined: TessBaseAPI, russian: TessBaseAPI, trace: ((String) -> Unit)?): Result {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        fun mask(neutralOnly: Boolean): Bitmap {
            val ink = IntArray(pixels.size) { i ->
                val c = pixels[i]; val hi = maxOf(Color.red(c), Color.green(c), Color.blue(c))
                val lo = minOf(Color.red(c), Color.green(c), Color.blue(c))
                if (neutralOnly) {
                    val gray = if (hi - lo <= 65) (255 - (lo - 70) * 255 / 150).coerceIn(0, 255) else 255
                    Color.rgb(gray, gray, gray)
                } else if (hi >= 120) Color.BLACK else Color.WHITE
            }
            return Bitmap.createBitmap(ink, bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        }
        var english: TessBaseAPI? = null
        val neutral = mask(true)
        val coloured = mask(false)
        val titles = Bitmap.createBitmap(IntArray(pixels.size) { i ->
            val c = pixels[i]; val hi = maxOf(Color.red(c), Color.green(c), Color.blue(c)); val lo = minOf(Color.red(c), Color.green(c), Color.blue(c))
            if (lo >= 145 && hi - lo <= 65) Color.BLACK else Color.WHITE
        }, bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        try {
            combined.setImage(neutral)
            combined.pageSegMode = TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
            val text = combined.utF8Text.orEmpty()
            val words = words(combined)
            // Right-aligned coloured rates (Yandex) need their own lane, without the Plus logo.
            val laneLeft = (bitmap.width * .845f).roundToInt()
            combined.setImage(coloured)
            combined.pageSegMode = TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
            combined.setVariable(TessBaseAPI.VAR_CHAR_WHITELIST, "0123456789.,%")
            combined.setRectangle(laneLeft, bitmap.height / 10, bitmap.width - laneLeft, bitmap.height * 85 / 100)
            combined.utF8Text
            val right = words(combined).filter { rate.containsMatchIn(it.text) && it.box.height() > bitmap.width * .018f }
            combined.setVariable(TessBaseAPI.VAR_CHAR_WHITELIST, "")
            val leading = words.filter { it.text.contains('%') && it.box.left > bitmap.width * .14f &&
                it.box.left < bitmap.width * .5f && it.box.top > bitmap.height * .08f }.mapNotNull { percent ->
                val before = words.filter { it.box.right <= percent.box.left && percent.box.left - it.box.right < percent.box.height() &&
                    abs(it.box.centerY() - percent.box.centerY()) < percent.box.height() * .6f &&
                    Regex("[−–-]?\\d+[.,]?").matches(it.text) }.maxByOrNull { it.box.right }
                val joined = if (before == null) percent.text else before.text + percent.text
                rate.find(joined)?.let { Word(it.value, Rect(percent.box).apply { if (before != null) union(before.box) }) }
            }
            val anchors = (leading.map { Anchor(rate.find(it.text)!!.value, it.box, false) } +
                if (leading.isEmpty() && right.size >= 2) right.map { Anchor(rate.find(it.text)!!.value, it.box, true) } else emptyList())
                .sortedBy { it.box.top }.fold(mutableListOf<Anchor>()) { result, anchor ->
                    if (result.none { abs(it.box.centerY() - anchor.box.centerY()) < maxOf(it.box.height(), anchor.box.height()) }) result += anchor
                    result
                }
            combined.setImage(neutral); russian.setImage(neutral)
            fun read(rect: Rect, single: Boolean = false, crisp: Boolean = false): String {
                fun candidate(api: TessBaseAPI): Pair<String, Int> {
                    api.setImage(if (crisp) titles else neutral)
                    api.pageSegMode = if (single) TessBaseAPI.PageSegMode.PSM_SINGLE_LINE else TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
                    api.setRectangle(rect)
                    var value = api.utF8Text.orEmpty().trim()
                    val confidence = api.meanConfidence()
                    if (value.contains('$')) {
                        val latin = english ?: TessBaseAPI().also {
                            english = it
                            check(it.init(root, "eng"))
                            it.setVariable(TessBaseAPI.VAR_CHAR_WHITELIST, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789")
                        }
                        words(api).filter { it.text.contains('$') }.forEach { word ->
                            latin.setImage(if (crisp) titles else neutral)
                            latin.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE
                            latin.setRectangle(Rect(maxOf(0, word.box.left - word.box.height() / 4), maxOf(0, word.box.top - word.box.height() / 4),
                                minOf(bitmap.width, word.box.right + word.box.height() / 4), minOf(bitmap.height, word.box.bottom + word.box.height() / 4)))
                            val token = latin.utF8Text.orEmpty().trim()
                            trace?.invoke("latin rect=${word.box} source=${word.text} token=$token")
                            if (Regex("[A-Za-z]+[0-9]+").matches(token)) value = value.replace(word.text, token)
                        }
                    }
                    return value to confidence
                }
                val values = listOf(candidate(combined), candidate(russian))
                val selected = values.filter { it.first.any(Char::isLetter) }.maxByOrNull { it.second }?.first.orEmpty()
                trace?.invoke("list rect=$rect candidates=$values selected=$selected")
                return selected
            }
            val sectionEnd = words.filter { it.text.equals("Уже", true) }.minOfOrNull { it.box.top } ?: bitmap.height
            val cards = anchors.mapIndexedNotNull { index, anchor ->
                if (anchor.box.top >= sectionEnd) return@mapIndexedNotNull null
                val h = anchor.box.height()
                val left = if (anchor.trailing) (bitmap.width * .2f).roundToInt() else maxOf(0, anchor.box.left - h / 5)
                val rightEdge = (bitmap.width * .78f).roundToInt()
                val nextTop = anchors.getOrNull(index + 1)?.box?.top ?: sectionEnd
                val top = maxOf(0, anchor.box.top - h / 4)
                val bottom = minOf(nextTop - h / 2, anchor.box.top + (h * 2.8f).roundToInt(), bitmap.height)
                if (bottom <= top || rightEdge <= left) return@mapIndexedNotNull null
                // Use the glyph height to separate title continuations from smaller-print conditions.
                val runs = mutableListOf<IntRange>()
                var start = -1
                for (y in top until bottom) {
                    var ink = 0
                    for (x in left until rightEdge) if (Color.red(neutral.getPixel(x, y)) < 110) ink++
                    if (ink >= 2 && start < 0) start = y
                    if ((ink < 2 || y == bottom - 1) && start >= 0) {
                        val end = if (ink >= 2) y else y - 1
                        if (runs.isNotEmpty() && start - runs.last().last <= maxOf(2, h / 8)) {
                            val previous = runs.removeAt(runs.lastIndex)
                            runs += previous.first..end
                        } else runs += start..end
                        start = -1
                    }
                }
                val first = runs.firstOrNull { it.last >= anchor.box.top && it.first <= anchor.box.bottom }
                    ?: return@mapIndexedNotNull null
                val titleRuns = runs.dropWhile { it != first }.takeWhile { it.count() >= first.count() * .55f }.take(2)
                val titleLines = titleRuns.map { run ->
                    read(Rect(left, maxOf(0, run.first - h / 5), rightEdge, minOf(bitmap.height, run.last + 1 + h / 5)), true,
                        crisp = h >= bitmap.width * .037f)
                }
                val percentage = if (anchor.trailing) anchor.text else {
                    val line = titleLines.firstOrNull().orEmpty()
                    rate.find(line)?.value ?: anchor.text
                }
                val title = titleLines.map { it.replace(rate, "").replace("|", "").trim() }
                    .takeWhile { !Regex("(?iu)^(при оплате|при заказе|покупки |оплата |скидка |билеты в|[сc]\\s+|кешб|кэшб|подробнее)").containsMatchIn(it) }
                    .filter { it.any(Char::isLetter) }.joinToString(" ")
                    .replace(Regex("^[^\\p{L}\\d]+|[^\\p{L}\\d]+$"), "")

                val detailBottom = minOf(nextTop - h / 2, sectionEnd, bitmap.height, anchor.box.top + (h * 10))
                val detail = if (detailBottom > top) read(Rect(left, top, rightEdge, detailBottom)) else title
                OcrCardText("$percentage\n$title", detail)
            }
            val heading = words.firstOrNull { it.text.equals("Выберите", true) || it.text.equals("Какие", true) }?.box
            val header = heading?.let { read(Rect((bitmap.width * .03f).roundToInt(), maxOf(0, it.top - it.height() / 2),
                (bitmap.width * .94f).roundToInt(), minOf(bitmap.height, it.top + it.height() * 4))) }.orEmpty()
            return Result(if (cards.isEmpty()) text else "$text\n$header", cards)
        } finally { english?.recycle(); neutral.recycle(); coloured.recycle(); titles.recycle() }
    }

    private fun words(api: TessBaseAPI): List<Word> {
        val iterator = api.resultIterator ?: return emptyList()
        val result = mutableListOf<Word>()
        try {
            iterator.begin()
            do {
                val text = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.trim().orEmpty()
                val box = iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                if (text.isNotBlank() && box != null) result += Word(text, box)
            } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
        } finally { iterator.delete() }
        return result
    }
}
