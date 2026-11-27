package ru.nata.cashback

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.nata.cashback.core.*

class OfferInputTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lockCanBeChangedDirectlyWithoutOpeningAdditionalConditions() {
        val state = Defaults.create()
        val offer = OcrParser.parse("Аптеки 5%", state.banks.first().id, "2026-11", state).single()
        val rows = mutableStateOf(listOf(offer))
        compose.setContent { MaterialTheme { OfferTable(state, rows.value,
            onChange = { id, transform -> rows.value = rows.value.map { if (it.id == id) transform(it) else it } },
            onDelete = {}, onCategory = { _, _ -> }) } }
        compose.onNodeWithText("Процент").performTextClearance()
        compose.onNodeWithText("Процент").performTextInput("1,")
        compose.onNodeWithText("Процент").assertTextContains("1,")
        compose.onNodeWithText("Процент").performTextInput("5")
        compose.runOnIdle { assertEquals(Percent.parse("1.5"), rows.value.single().percent) }
        compose.onNodeWithText("Есть замок").assertIsDisplayed().performClick()
        compose.onNodeWithText("Есть замок — недоступно").assertIsDisplayed()
        compose.runOnIdle { assertEquals(Availability.BLOCKED, rows.value.single().availability) }
        compose.onNodeWithText("Есть замок — недоступно").performClick()
        compose.runOnIdle { assertNull(rows.value.single().incompleteReason("2026-11")) }
    }

    @Test fun roomSavesMixedReviewAtomicallyAndReopensBlockedRows() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "review-${newId()}.db"
        var db = CashbackDb.open(context, name)
        try {
            val store = Store(db)
            val base = store.load()
            val rows = OcrParser.parse("Аптеки 5%\n🔒 Книги 10%", base.banks.first().id, "2027-01", base)
            val saved = store.update { Operations.saveReview(it, rows, OcrParser.selectionLimit("Выберите 3 категории")).first }
            assertEquals(3, saved.config(base.banks.first().id, "2027-01").limit)
            assertEquals(2, saved.offers.size)
            try {
                store.update { Operations.saveReview(it, listOf(rows.first().copy(bankId = "missing"))).first }
                fail("Invalid review accepted")
            } catch (_: IllegalArgumentException) { }
            assertEquals(saved, store.load())
            db.close()
            db = CashbackDb.open(context, name)
            assertEquals(saved, Store(db).load())
        } finally { db.close(); context.deleteDatabase(name) }
    }
}
