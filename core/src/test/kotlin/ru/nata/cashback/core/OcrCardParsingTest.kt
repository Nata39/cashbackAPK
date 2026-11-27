package ru.nata.cashback.core

import kotlin.test.*

class OcrCardParsingTest {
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
        assertTrue(rows.all { it.categoryIds.isEmpty() }) // Merchant offers must not become unrestricted supermarket rates.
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
