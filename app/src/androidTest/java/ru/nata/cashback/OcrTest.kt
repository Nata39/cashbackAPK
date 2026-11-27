package ru.nata.cashback

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.*
import ru.nata.cashback.core.*
import java.io.File
import kotlinx.coroutines.runBlocking

@RunWith(AndroidJUnit4::class)
class OcrTest {
    @Test fun syntheticRussianScreenshotIsRecognizedLocallyAndNeedsReview() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = Bitmap.createBitmap(1080, 1200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap); canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 64f }
        canvas.drawText("Выберите 3 категории", 80f, 100f, paint)
        canvas.drawText("Аптеки 5,5%", 80f, 250f, paint)
        canvas.drawText("Супермаркеты 3%", 80f, 500f, paint)
        val fixture = File(context.cacheDir, "synthetic-ocr.png")
        try {
            fixture.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val before = context.cacheDir.listFiles()!!.map { it.name }.toSet()
            val text = LocalOcr(context).recognize(Uri.fromFile(fixture))
            assertTrue("Russian text not recognized: $text", text.contains("Аптеки", ignoreCase = true))
            assertEquals("Explicit selection limit must be recognized from the screenshot", 3, OcrParser.selectionLimit(text))
            val state = Defaults.create()
            val rows = OcrParser.parse(text, state.banks.first().id, "2027-01", state)
            assertTrue(rows.isNotEmpty())
            assertTrue(rows.all { it.availability == Availability.AVAILABLE && it.coverageConfirmed })
            assertEquals(before, context.cacheDir.listFiles()!!.map { it.name }.toSet())
            runBlocking {
                val name = "screenshot-activation-${newId()}.db"
                val db = CashbackDb.open(context, name)
                try {
                    val store = Store(db)
                    val original = store.load()
                    val bank = original.banks.first().id
                    val recognized = OcrParser.parse(text, bank, "2027-01", original)
                    val saved = store.update { Operations.activateReview(it, bank, "2027-01", recognized, true) }
                    assertEquals(recognized.size, saved.active.size)
                    assertEquals(saved, store.load())
                    assertNull(saved.config(bank, "2027-01").limit)
                    try {
                        store.update { Operations.activateReview(it, bank, "2027-01",
                            listOf(recognized.first().copy(id = newId(), name = "Другая категория", categoryIds = emptyList(), percent = null)), true) }
                        fail("Invalid screenshot accepted")
                    } catch (_: IllegalArgumentException) { }
                    assertEquals("Failed activation must roll back categories, drafts and snapshots", saved, store.load())
                } finally { db.close(); context.deleteDatabase(name) }
            }

        } finally { fixture.delete(); bitmap.recycle() }
    }
}
