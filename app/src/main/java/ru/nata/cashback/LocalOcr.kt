package ru.nata.cashback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import ru.nata.cashback.core.OcrCardText
import ru.nata.cashback.core.OcrScreenshot

class LocalOcr(private val context: Context) {
    fun recognize(uri: Uri): String = recognizeScreenshot(uri).text

    fun recognizeScreenshot(uri: Uri): OcrScreenshot {
        val root = File(context.filesDir, "ocr")
        val data = File(root, "tessdata").apply { mkdirs() }
        listOf("rus", "eng").forEach { language ->
            val file = File(data, "$language.traineddata")
            if (!file.exists()) {
                val temp = File(data, "$language.tmp")
                try {
                    context.assets.open("tessdata/$language.traineddata").use { input -> temp.outputStream().use { input.copyTo(it) } }
                    check(temp.renameTo(file)) { "Не удалось установить языковую модель" }
                } finally { temp.delete() }
            }
        }
        // Decode the chosen content URI directly: screenshots are never copied to disk.
        val decoded: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = maxOf(info.size.width, info.size.height).toFloat() / 4096
                if (scale > 1) decoder.setTargetSize((info.size.width / scale).toInt(), (info.size.height / scale).toInt())
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 4096) inSampleSize *= 2
            }
            context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options) }
                ?: error("Не удалось открыть изображение")
        }
        // Phone screenshots forwarded in chat may be very small. Restore readable glyph size in memory.
        val enlarge = minOf(1080f / decoded.width, 4096f / maxOf(decoded.width, decoded.height)).coerceAtLeast(1f)
        val bitmap = if (enlarge > 1f) Bitmap.createScaledBitmap(decoded,
            (decoded.width * enlarge).roundToInt(), (decoded.height * enlarge).roundToInt(), true).also { decoded.recycle() } else decoded
        val tess = try { TessBaseAPI() } catch (_: LinkageError) {
            bitmap.recycle()
            error("Движок OCR не поддерживается на этом устройстве. Используйте ручной ввод.")
        }
        var russian: TessBaseAPI? = null
        try {
            check(tess.init(root.absolutePath, "rus+eng")) { "Локальное распознавание недоступно. Используйте ручной ввод." }
            tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
            tess.setImage(bitmap)
            val raw = tess.utF8Text.orEmpty()
            val positioned = spatialLines(tess, bitmap.width, bitmap.height)
            val counter = positioned.counter?.let { rect ->
                val rus = TessBaseAPI().also {
                    russian = it
                    check(it.init(root.absolutePath, "rus")) { "Не удалось открыть русскую модель OCR" }
                    it.setImage(bitmap)
                }
                rus.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE
                rus.setVariable(TessBaseAPI.VAR_CHAR_WHITELIST, "0123456789из /")
                rus.setRectangle(rect)
                val value = rus.utF8Text.orEmpty()
                rus.setVariable(TessBaseAPI.VAR_CHAR_WHITELIST, "")
                "Выбрано $value"
            }.orEmpty()
            val cards = OcrCardRegions.find(bitmap).map { rect ->
                tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
                tess.setRectangle(rect.left, rect.top, rect.width(), (rect.height() * .55f).roundToInt())
                var headline = tess.utF8Text.orEmpty()
                // Retry mixed-script Cyrillic titles with the Russian model, not a merchant dictionary.
                val withoutDecorations = headline.replace(Regex("[®©™].*"), "").lines().filterNot { it.contains("%") }.joinToString(" ")
                if (Regex("[А-Яа-яЁё]").containsMatchIn(withoutDecorations) && Regex("\\b[ABCEHKMOPTXYU]{2,}\\b").containsMatchIn(withoutDecorations)) {
                    val rus = russian ?: TessBaseAPI().also {
                        russian = it
                        check(it.init(root.absolutePath, "rus")) { "Не удалось открыть русскую модель OCR" }
                        it.setImage(bitmap)
                    }
                    rus.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
                    rus.setRectangle(rect.left, rect.top, rect.width(), (rect.height() * .55f).roundToInt())
                    val alternative = rus.utF8Text.orEmpty()
                    if (Regex("[А-Яа-яЁё]").containsMatchIn(alternative)) headline = alternative
                }
                val detail = positioned.rows.joinToString("\n") { row ->
                    row.filter { (_, box) -> rect.contains(box.centerX(), box.centerY()) }
                        .sortedBy { it.second.left }.joinToString(" ") { it.first }
                }
                OcrCardText(headline, detail)
            }
            return OcrScreenshot(positioned.text + "\n" + raw + "\n" + counter, cards)
        } finally { russian?.recycle(); tess.recycle(); bitmap.recycle() }
    }
    /** Join words by their baseline, including counters split across opposite screen edges. */
    private data class SpatialText(val text: String, val counter: android.graphics.Rect?,
        val rows: List<List<Pair<String, android.graphics.Rect>>> = emptyList())

    private fun spatialLines(tess: TessBaseAPI, width: Int, height: Int): SpatialText {
        data class Word(val text: String, val box: android.graphics.Rect)
        val iterator = tess.resultIterator ?: return SpatialText("", null)
        val words = mutableListOf<Word>()
        try {
            iterator.begin()
            do {
                val text = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.trim().orEmpty()
                val box = iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                if (text.isNotBlank() && box != null) words += Word(text, box)
            } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
        } finally { iterator.delete() }
        val rows = mutableListOf<MutableList<Word>>()
        words.sortedBy { it.box.centerY() }.forEach { word ->
            val row = rows.lastOrNull()?.takeIf { row ->
                abs(row.first().box.centerY() - word.box.centerY()) <= maxOf(row.first().box.height(), word.box.height()) * .6f
            } ?: mutableListOf<Word>().also { rows += it }
            row += word
        }
        val label = words.firstOrNull { Regex("(?iu)^выбрано$").matches(it.text) }?.box
        val counter = label?.let { box -> android.graphics.Rect(maxOf(box.right, width / 2),
            (box.top - box.height() / 2).coerceAtLeast(0), width,
            (box.bottom + box.height() / 2).coerceAtMost(height)) }.takeIf { it == null || it.width() > 0 }
        return SpatialText(rows.joinToString("\n") { row -> row.sortedBy { it.box.left }.joinToString(" ") { it.text } }, counter, rows.map { row -> row.map { it.text to it.box } })
    }
}
