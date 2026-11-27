package ru.nata.cashback

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import ru.nata.cashback.core.Active
import ru.nata.cashback.core.CategorySnapshot
import ru.nata.cashback.core.Percent
import ru.nata.cashback.core.State

class SummaryPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun summaryShowsCategoryBankAndRateWithoutRepeatingSourceOfferNames() {
        fun entry(id: String, bank: String, rate: String, source: String) = Active(
            id = id, bankId = bank, bankName = bank, month = "2026-11", sourceOfferId = id,
            name = source, categories = listOf(CategorySnapshot("pharmacy", "Аптеки")),
            percent = Percent.parse(rate)!!, conditions = "",
        )
        val state = State(active = listOf(
            entry("one", "Альфа", "5", "Аптеки и уход в банке"),
            entry("duplicate", "Альфа", "5", "Другое предложение того же банка"),
            entry("two", "Т-Банк", "1.5", "Здоровье по карте"),
            entry("custom", "Мой банк", "3", "Название исходного предложения"),
        ))
        compose.setContent { MaterialTheme { Summary(state, "2026-11", {}, {}) } }
        compose.onNodeWithText("Аптеки").assertIsDisplayed()
        compose.onAllNodesWithText("Альфа").assertCountEquals(1)
        compose.onNodeWithText("Т-Банк").assertIsDisplayed()
        compose.onNodeWithText("Мой банк").assertIsDisplayed()
        listOf("5%", "1,5%", "3%").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        state.active.forEach { compose.onNodeWithText(it.name).assertDoesNotExist() }
        org.junit.Assert.assertEquals("Presentation must preserve all saved snapshots", 4, state.active.size)
    }
}
