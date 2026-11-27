package ru.nata.cashback

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.nata.cashback.core.*

class BankEditorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun draftHasOrderedActionsPinnedSaveAndSeparateActiveTab() {
        val base = Defaults.create()
        val bank = base.banks.first().id
        val target = "2026-11"
        val offers = (1..15).map { Offer(bankId = bank, month = target, name = "Черновая строка $it", percent = Percent.parse("5")) }
        val state = base.copy(offers = offers, active = listOf(Active(bankId = bank, bankName = "Райф", month = target,
            sourceOfferId = "selected", name = "Активная строка", categories = listOf(CategorySnapshot(base.categories.first().id, base.categories.first().name)),
            percent = Percent.parse("7")!!, conditions = "")))
        val result = mutableStateOf(false)
        var saved = 0
        var screenshotMode: Boolean? = null
        compose.setContent { MaterialTheme { BankEditor(state, bank, target, result.value,
            onMode = { result.value = it }, onImage = { screenshotMode = it }, onCopy = {},
            onLimit = {}, onOffer = { _, _ -> }, onDelete = {}, onCategory = { _, _ -> }, onAdd = {}, onSave = { saved++ }) } }
        fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top("Заполнить черновик по скриншоту") < top("Лимит мест на этот месяц"))
        assertTrue(top("Лимит мест на этот месяц") < top("Активировать по скриншоту"))
        compose.onNodeWithText("Активная строка — 7%").assertDoesNotExist()
        val saveTop = top("Сохранить")
        compose.onNodeWithTag("bank_editor_list").performScrollToNode(hasText("Добавить предложение вручную"))
        compose.onNodeWithText("Сохранить").assertIsDisplayed()
        assertEquals(saveTop, top("Сохранить"), 1f)
        compose.onNodeWithText("Сохранить").performClick()
        compose.runOnIdle { assertEquals(1, saved) }
        compose.onNodeWithTag("bank_editor_list").performScrollToIndex(0)
        compose.onNodeWithText("Заполнить черновик по скриншоту").performClick()
        compose.runOnIdle { assertEquals(false, screenshotMode) }
        compose.onNodeWithText("Активные кэшбеки").performClick()
        compose.onNodeWithText("Активная строка — 7%").assertIsDisplayed()
        compose.onNodeWithText("Сохранить").assertDoesNotExist()
        compose.onNodeWithText("Черновая строка 1").assertDoesNotExist()
    }
}
