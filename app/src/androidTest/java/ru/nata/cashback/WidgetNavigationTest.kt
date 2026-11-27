package ru.nata.cashback

import android.content.Intent
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import ru.nata.cashback.widget.CashbackWidgetProvider
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

class WidgetNavigationTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun widgetOpensCurrentMonthAndRecreationPreservesSubsequentUserNavigation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = Intent(context, MainActivity::class.java).setAction(CashbackWidgetProvider.ACTION_OPEN_SUMMARY)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            val format = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru"))
            val current = YearMonth.now()
            compose.onNodeWithText(current.format(format)).assertIsDisplayed()
            compose.onNodeWithContentDescription("Выбрать месяц и год").performClick()
            compose.onNodeWithText("+ год").performClick()
            compose.onNodeWithText("Выбрать").performClick()
            compose.onNodeWithText(current.plusYears(1).format(format)).assertIsDisplayed()
            scenario.recreate()
            compose.onNodeWithText(current.plusYears(1).format(format)).assertIsDisplayed()
        }
    }
}
