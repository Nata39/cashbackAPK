package ru.nata.cashback

import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import ru.nata.cashback.core.*
import java.io.File

/** Same OCR → parser → review → save path as draft screenshot import; no access to the user's DB. */
class DecemberScreenshotOcrTest {
    private data class Case(val asset: String, val bank: String, val limit: Int?, val expected: List<Pair<String, String>>,
        val categories: List<List<String>>)
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun cases(): List<Case> = instrumentation.context.assets.open("ocr/december-cases.tsv")
        .bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith('#') }.map { it.split('\t') }.toList()
                .groupBy { it[0] }.map { (name, rows) ->
                    Case(name, rows.first()[1], rows.first()[2].toIntOrNull(), rows.map { it[3] to it[4] }, rows.map { it[5].split('|') })
                }
        }

    @Test fun sberDraft() = check("sber-draft")
    @Test fun tbankDraft() = check("tbank-draft")
    @Test fun yandexDraft() = check("yandex-draft")
    @Test fun vtbDraft() = check("vtb-draft")
    @Test fun ozonDraft() = check("ozon-draft")
    @Test fun yandexSelectedSetImportedAsDraft() = check("yandex-active")
    @Test fun tbankSelectedSetImportedAsDraft() = check("tbank-active")

    private fun check(name: String) {
        val case = cases().single { it.asset == name }
        val base = Defaults.create()
        val (screenshot, rows) = recognize(case, base)
        assertEquals(name, case.expected, rows.map { it.name to it.percent?.value })
        assertEquals(name, case.categories, rows.map { row -> row.categoryIds.map { id -> base.categories.single { it.id == id }.name } })
        assertTrue(name, rows.all { it.coverageConfirmed })
        assertEquals(name, case.limit, OcrParser.selectionLimit(screenshot.text))
        assertEquals(name, rows.size, rows.map { normalized(it.name) }.distinct().size)
        val (prepared, review) = Operations.resolveReviewCategories(base, rows)
        assertEquals(name, base.categories, prepared.categories) // All approved names reuse dictionary categories.
        val saved = Operations.saveReview(prepared, review, case.limit).first
        val repeated = Operations.saveReview(saved, review, case.limit).first
        assertEquals(name, rows.size, repeated.offers.size)
        assertEquals(name, case.limit, repeated.config(rows.first().bankId, "2026-12").limit)
        assertTrue(repeated.active.isEmpty())
        assertTrue(repeated.offers.all { it.categoryIds.isNotEmpty() && it.coverageConfirmed })
        assertEquals(repeated, Backup.parse(Backup.export(repeated)))
    }

    @Test fun repeatAndOverlappingScreenshotsDoNotDuplicateDrafts() {
        var state = Defaults.create()
        cases().forEach { case ->
            repeat(2) {
                val (screenshot, rows) = recognize(case, state)
                assertEquals(case.asset, case.expected, rows.map { it.name to it.percent?.value })
                val (prepared, review) = Operations.resolveReviewCategories(state, rows)
                state = Operations.saveReview(prepared, review, OcrParser.selectionLimit(screenshot.text)).first
            }
        }
        assertEquals(51, state.offers.size) // 59 visible cashback rows, eight overlap between screenshots.
        assertEquals(51, state.offers.distinctBy { Triple(it.bankId, normalized(it.name), it.percent) }.size)
        assertTrue(state.active.isEmpty())
    }

    private fun recognize(case: Case, state: State): Pair<OcrScreenshot, List<Offer>> {
        val available = instrumentation.context.assets.list("ocr/december-private").orEmpty().contains("${case.asset}.jpg")
        if (InstrumentationRegistry.getArguments().getString("requirePrivateOcrFixtures") == "true") {
            assertTrue("Missing private fixture ${case.asset}; see docs/OCR_REGRESSIONS.md", available)
        }
        assumeTrue("Private fixture ${case.asset} is deliberately excluded from Git", available)
        val fixture = File(instrumentation.targetContext.cacheDir, "december-regression.jpg")
        try {
            instrumentation.context.assets.open("ocr/december-private/${case.asset}.jpg").use { input ->
                fixture.outputStream().use { input.copyTo(it) }
            }
            val screenshot = LocalOcr(instrumentation.targetContext).recognizeScreenshot(Uri.fromFile(fixture))
            val bank = state.banks.single { it.name == case.bank }.id
            val rows = OcrParser.parse(screenshot, bank, "2026-12", state)
            Log.i("DecemberOCR", "${case.asset}: ${rows.map { it.name to it.percent?.value }}; limit=${OcrParser.selectionLimit(screenshot.text)}")
            Log.i("DecemberOCR", "${case.asset}: unmatched=${rows.filter { it.categoryIds.isEmpty() }.map { it.name }}")
            return screenshot to rows
        } finally { fixture.delete() }
    }
}
