package ru.nata.cashback

import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import ru.nata.cashback.core.*
import java.io.File

class RealScreenshotOcrTest {
    @Test fun alfaTwoColumnScreenshotPreservesAllNineCardsAndTheirRates() = checkFixture("ocr/alfa-grid.jpg")

    @Test fun fullResolutionScreenshotPreservesAllNineCardsAndTheirRates() {
        // The private original is optional and is deliberately excluded from Git.
        assumeTrue(InstrumentationRegistry.getInstrumentation().context.assets.list("ocr")?.contains("alfa-grid-full.jpg") == true)
        checkFixture("ocr/alfa-grid-full.jpg")
    }

    @Test fun resizedOriginalPreservesNamesWithoutCheckboxPrefixes() {
        listOf(720, 1440).forEach { width -> checkFixture("ocr/alfa-grid.jpg", width, exactText = false) }
    }

    private fun checkFixture(asset: String, scaledWidth: Int? = null, exactText: Boolean = true) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val fixture = File(context.cacheDir, "alfa-grid-regression.jpg")
        try {
            instrumentation.context.assets.open(asset).use { input ->
                if (scaledWidth == null) fixture.outputStream().use { input.copyTo(it) }
                else {
                    val original = BitmapFactory.decodeStream(input)
                    val scaled = Bitmap.createScaledBitmap(original, scaledWidth,
                        (original.height.toFloat() * scaledWidth / original.width).toInt(), true)
                    try { fixture.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
                    finally { scaled.recycle(); if (original !== scaled) original.recycle() }
                }
            }
            val traces = mutableListOf<String>()
            val screenshot = LocalOcr(context) { traces += it }.recognizeScreenshot(Uri.fromFile(fixture))
            val state = Defaults.create()
            val bank = state.banks.single { it.name == "Альфа" }.id
            val rows = OcrParser.parse(screenshot, bank, "2026-12", state)
            val diagnostic = "asset=$asset width=$scaledWidth\ntraces=$traces\ntext=${screenshot.text}\ncards=${screenshot.cards}\nrows=${rows.map { it.name to it.percent?.value }}"
            if (exactText) assertEquals(diagnostic, 3, OcrParser.selectionLimit(screenshot.text))
            assertEquals(diagnostic, 9, rows.size)
            val expected = linkedMapOf("Пятёрочка" to "4", "Дикси Доставка" to "30", "Техника" to "7",
                "РИВ ГОШ" to "11", "Tasty Coffee" to "10", "Продукты" to "3", "Аптеки" to "2",
                "Альфа-Маркет" to "10", "Альфа-Афиша" to "5")
            if (exactText) assertEquals(diagnostic, expected, rows.associate { it.name to it.percent?.value })
            else {
                // Rescaling an already compressed public image is intentionally lossy: check geometry,
                // not exact spelling of low-confidence glyphs. The private original is checked exactly.
                assertEquals(diagnostic, expected.values.toList(), rows.map { it.percent?.value })
                assertTrue(diagnostic, rows.none { Regex("^(UO|OO|CO|CJ|0)\\s+").containsMatchIn(it.name) })
            }
            if (exactText) assertTrue(diagnostic, rows.single { it.name == "Пятёрочка" }.conditions.contains("1000"))
            val (withCategories, prepared) = Operations.resolveReviewCategories(state, rows)
            val saved = Operations.saveReview(withCategories, prepared, OcrParser.selectionLimit(screenshot.text)).first
            assertEquals(diagnostic, 9, saved.offers.size)
            assertEquals(diagnostic, OcrParser.selectionLimit(screenshot.text), saved.config(bank, "2026-12").limit)
            assertTrue(diagnostic, saved.offers.all { it.categoryIds.isNotEmpty() && it.coverageConfirmed })
            assertTrue(saved.active.isEmpty())
            assertEquals(saved, Backup.parse(Backup.export(saved)))
            assertTrue(diagnostic, rows.single { it.name == "Техника" }.requiresSubscription)
            assertEquals(diagnostic, listOf("Дикси Доставка", "Аптеки"), rows.filter { it.categoryIds.isNotEmpty() }.map { it.name })
        } finally { fixture.delete() }
    }
}
