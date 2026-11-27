package ru.nata.cashback

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import ru.nata.cashback.core.*
import java.io.File

class RealScreenshotOcrTest {
    @Test fun alfaTwoColumnScreenshotPreservesAllNineCardsAndTheirRates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val fixture = File(context.cacheDir, "alfa-grid-regression.jpg")
        try {
            instrumentation.context.assets.open("ocr/alfa-grid.jpg").use { input -> fixture.outputStream().use { input.copyTo(it) } }
            val screenshot = LocalOcr(context).recognizeScreenshot(Uri.fromFile(fixture))
            val state = Defaults.create()
            val bank = state.banks.single { it.name == "Альфа" }.id
            val rows = OcrParser.parse(screenshot, bank, "2026-12", state)
            val diagnostic = "text=${screenshot.text}\ncards=${screenshot.cards}\nrows=${rows.map { it.name to it.percent?.value }}"
            assertEquals(diagnostic, 3, OcrParser.selectionLimit(screenshot.text))
            assertEquals(diagnostic, 9, rows.size)
            val expected = linkedMapOf("Пятёрочка" to "4", "Дикси Доставка" to "30", "Техника" to "7",
                "РИВ ГОШ" to "11", "Tasty Coffee" to "10", "Продукты" to "3", "Аптеки" to "2",
                "Альфа-Маркет" to "10", "Альфа-Афиша" to "5")
            assertEquals(diagnostic, expected, rows.associate { it.name to it.percent?.value })
            assertTrue(diagnostic, rows.single { it.name == "Пятёрочка" }.conditions.contains("1000"))
            val (withCategories, prepared) = Operations.resolveReviewCategories(state, rows)
            val saved = Operations.saveReview(withCategories, prepared, OcrParser.selectionLimit(screenshot.text)).first
            assertEquals(diagnostic, 9, saved.offers.size)
            assertEquals(diagnostic, 3, saved.config(bank, "2026-12").limit)
            assertTrue(diagnostic, saved.offers.all { it.categoryIds.isNotEmpty() && it.coverageConfirmed })
            assertTrue(saved.active.isEmpty())
            assertEquals(saved, Backup.parse(Backup.export(saved)))
            assertTrue(diagnostic, rows.single { it.name == "Техника" }.requiresSubscription)
            assertEquals(diagnostic, listOf("Аптеки"), rows.filter { it.categoryIds.isNotEmpty() }.map { it.name })
        } finally { fixture.delete() }
    }
}
