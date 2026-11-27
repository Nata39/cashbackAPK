package ru.nata.cashback.widget

import android.content.Context
import kotlinx.serialization.decodeFromString
import ru.nata.cashback.CashbackDb
import ru.nata.cashback.core.State
import ru.nata.cashback.core.WidgetSummary
import ru.nata.cashback.core.stateJson
import ru.nata.cashback.core.widgetSummary
import java.time.LocalDate

internal data class WidgetContent(val summary: WidgetSummary, val failed: Boolean = false) {
    companion object {
        suspend fun read(context: Context, today: LocalDate = LocalDate.now()): WidgetContent {
            return try {
                val db = CashbackDb.open(context)
                try {
                    // Read only. Rendering a home-screen widget must not initialize or clean the database.
                    val stored = db.stateDao().read()
                    val state = stored?.let { stateJson.decodeFromString<State>(it.json).validate() } ?: State()
                    WidgetContent(state.widgetSummary(today))
                } finally { db.close() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { WidgetContent(State().widgetSummary(today), failed = true) }
        }
    }
}
