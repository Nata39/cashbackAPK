package ru.nata.cashback.core

import kotlin.test.*

class OcrCardParsingTest {
    @Test fun `discount cards do not become cashback through fallback parsing`() {
        val state = Defaults.create()
        val bank = state.banks.first().id
        listOf("-100% Еда и Деливери", "−100% Еда и Деливери", "3% Скидка за покупки на WB").forEach {
            assertTrue(OcrParser.parse(it, bank, "2026-12", state).isEmpty())
        }
        val screenshot = OcrScreenshot("100% Еда и Деливери", listOf(
            OcrCardText("100%\nЕда и Деливери", "Скидка на доставку")))
        assertTrue(OcrParser.parse(screenshot, bank, "2026-12", state).isEmpty())
    }

    @Test fun `wrapped names preserve scope and unknown synonyms remain unresolved`() {
        val state = Defaults.create()
        val bank = state.banks.single { it.name == "Т-Банк" }.id
        val row = OcrParser.parse(OcrScreenshot("", listOf(OcrCardText("5%\nСупермаркеты\nв Городе", ""))), bank, "2026-12", state).single()
        assertEquals("Супермаркеты в Городе", row.name)
        assertEquals("Вкусвилл.Тинькофф", state.categories.single { it.id == row.categoryIds.single() }.name)
        val unmatched = OcrParser.parse("Неизвестный сервис 7%", bank, "2026-12", state).single()
        assertTrue(unmatched.categoryIds.isEmpty())
        assertFalse(unmatched.coverageConfirmed)
        val saved = Operations.resolveReviewCategories(state, listOf(unmatched)).first
        assertTrue(saved.categories.any { it.name == "Неизвестный сервис" })
        assertEquals(state.mappings, saved.mappings) // No new synonym without approval.
    }

    @Test fun `separate cards pair each rate with its own title and ignore screen status`() {
        val state = Defaults.create()
        val screenshot = OcrScreenshot("19:25 86%\nВыберите категории\nВыбрано 0 из 3", listOf(
            OcrCardText("4% О\nПятёрочка", "4%\nПятёрочка\nНа покупки от 1000 р"),
            OcrCardText("30% []\nДикси\nДоставка", "30%\nДикси Доставка"),
            OcrCardText("7%\nТехника ® a", "7%\nТехника\nС Альфа-Смарт"),
        ))
        val rows = OcrParser.parse(screenshot, state.banks.first().id, "2026-12", state)
        assertEquals(listOf("Пятёрочка", "Дикси Доставка", "Техника"), rows.map { it.name })
        assertEquals(listOf("4", "30", "7"), rows.map { it.percent?.value })
        assertTrue(rows.last().requiresSubscription)
        assertTrue(rows.first().conditions.contains("1000"))
        assertTrue(rows.filter { it.name != "Дикси Доставка" }.all { it.categoryIds.isEmpty() })
        assertEquals(listOf("Дикси Доставка"), rows[1].categoryIds.map { id -> state.categories.single { it.id == id }.name })
        assertEquals(3, OcrParser.selectionLimit(screenshot.text))
    }

    @Test fun `cards retain explicit locks upper rates and decimal rates`() {
        val state = Defaults.create()
        val screenshot = OcrScreenshot("", listOf(
            OcrCardText("до 10%\nАптеки", "до 10%\nАптеки"),
            OcrCardText("1,5%\nКниги", "1,5%\nКниги\nНедоступно"),
        ))
        val rows = OcrParser.parse(screenshot, state.banks.first().id, "2026-12", state)
        assertNull(rows.first().percent)
        assertTrue(rows.first().upTo)
        assertEquals("1.5", rows.last().percent?.value)
        assertEquals(Availability.BLOCKED, rows.last().availability)
    }

    @Test fun `fallback text does not create categories out of a clock or punctuation`() {
        val state = Defaults.create()
        val rows = OcrParser.parse("19:25 86%\n+\n4%\nАптеки", state.banks.first().id, "2026-12", state)
        assertEquals(listOf("Аптеки"), rows.map { it.name })
        assertEquals("4", rows.single().percent?.value)
    }
}
