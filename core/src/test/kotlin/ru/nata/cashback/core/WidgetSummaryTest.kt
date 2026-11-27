package ru.nata.cashback.core

import java.time.LocalDate
import kotlin.test.*

class WidgetSummaryTest {
    private val today = LocalDate.of(2026, 11, 20)
    private fun active(id: String, category: String, bank: String, percent: String, target: String = "2026-11") = Active(
        id = id, bankId = bank, bankName = bank, month = target, sourceOfferId = id, name = category,
        categories = listOf(CategorySnapshot(category, category)), percent = Percent.parse(percent)!!, conditions = "",
    )

    @Test fun `all active banks appear sorted by exact rate with decimal comma and tied maxima`() {
        val state = State(active = listOf(
            active("a", "Аптеки", "Альфа", "5"), active("b", "Аптеки", "Т-Банк", "5"),
            active("c", "Аптеки", "Райф", "1.5"), active("d", "АЗС", "ВТБ", "0"),
            active("e", "Все остальное", "Яндекс", "1"),
        ))
        val view = state.widgetSummary(today)
        assertEquals("2026-11", view.month)
        assertEquals(listOf("Все остальное", "АЗС", "Аптеки"), view.lines.map { it.categoryName })
        val pharmacy = view.lines.last()
        assertEquals(CategoryIcon.PHARMACY, pharmacy.icon)
        assertEquals("Аптеки — Альфа 5% · Т-Банк 5% · Райф 1,5%", pharmacy.text)
        assertEquals(listOf(true, true, false), pharmacy.banks.map { it.best })
        assertEquals("АЗС — ВТБ 0%", view.lines[1].text)
    }

    @Test fun `empty current month never falls back to previous month drafts or recommendations`() {
        val state = State(active = listOf(active("old", "Аптеки", "Т-Банк", "99", "2026-10")),
            offers = listOf(Offer(bankId = "b", month = "2026-11", name = "Черновик", percent = Percent.parse("100"))))
        assertTrue(state.widgetSummary(today).lines.isEmpty())
        assertEquals("2026-11", state.widgetSummary(today).month)
    }

    @Test fun `calendar date selects the right year and month without extending terms`() {
        val state = State(active = listOf(active("dec", "Книги", "Яндекс", "10", "2026-12"),
            active("jan", "Такси", "Сбер", "7", "2027-01"),
            active("expired", "АЗС", "ВТБ", "15", "2027-01").copy(validTo = "2026-12-31")))
        assertEquals(listOf("Книги"), state.widgetSummary(LocalDate.of(2026, 12, 31)).lines.map { it.categoryName })
        assertEquals(listOf("Такси"), state.widgetSummary(LocalDate.of(2027, 1, 1)).lines.map { it.categoryName })
    }

    @Test fun `display uses immutable snapshots and retains unlimited rows and long bank lists`() {
        val entries = (1..120).map { i -> active("$i", "Новая категория $i", "Мой длинный банк", "2.123456789") }
        val state = State(active = entries, banks = listOf(Bank("other", "Переименованный банк")))
        val view = state.widgetSummary(today)
        assertEquals(120, view.lines.size)
        assertTrue(view.lines.all { it.text.contains("Мой длинный банк 2,123456789%") })
        assertEquals(entries, state.active)
        assertEquals(CategoryIcon.CATEGORY, view.lines.first().icon)
    }

    @Test fun `identical bank and percent are shown once while different active rates remain`() {
        val state = State(active = listOf(active("1", "Книги", "Яндекс", "5"), active("2", "Книги", "Яндекс", "5"), active("3", "Книги", "Яндекс", "3")))
        assertEquals("Книги — Яндекс 5% · Яндекс 3%", state.widgetSummary(today).lines.single().text)
        assertEquals(3, state.active.size)
    }
}
