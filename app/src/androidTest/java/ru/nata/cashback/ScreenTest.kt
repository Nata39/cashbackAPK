package ru.nata.cashback

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

/** Runs on a clean emulator database; verifies navigation without banking/network services. */
class ScreenTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun emptySummaryPreparationAndSettingsAreAvailable() {
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Кэшбэк на этот месяц ещё не выбран").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Подготовить месяц").performClick()
        compose.onNodeWithText("Соберите предложения").assertIsDisplayed()
        compose.onNodeWithText("Райф", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Лимит мест на этот месяц").assertIsDisplayed()
        compose.onNodeWithText("Настройки").performClick()
        compose.onNodeWithText("Экспортировать всё в CSV").assertIsDisplayed()
        compose.onNodeWithText("Сводка").performClick()
        compose.onNodeWithText("Кэшбэк на этот месяц ещё не выбран").assertIsDisplayed()
    }
}
