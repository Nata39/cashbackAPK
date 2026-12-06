package ru.nata.cashback.core

import kotlin.test.*

class DraftLimitTest {
    @Test fun `explicit allowances and selected counters provide the total limit`() {
        mapOf("Выберите 3 категории" to 3, "Можно выбрать до 5 категорий" to 5,
            "Выбрано 0 из 4" to 4, "Выбрано из 3" to 3, "Выбрано: 2/5" to 5,
            "Лимит мест: 6" to 6, "3 категории на выбор" to 3,
            "Выберите\n4\nкатегории" to 4,
            "Какие 4 категории\nвыбираете на декабрь?" to 4,
            "Выберите 5 из 12\nкатегорий на декабрь" to 5,
            "Выберите 4 категории кешбэка\nДобавьте +1 категорию с Premium" to 4).forEach { (text, limit) ->
            assertEquals(limit, OcrParser.selectionLimit(text), text)
        }
    }

    @Test fun `rates amounts offered category counts and conflicting limits are not guessed`() {
        listOf("Аптеки 5%\nКниги 3%", "Кэшбэк до 5000 рублей", "Доступно 10 категорий",
            "100 категорий на выбор", "Выберите 3 категории\nВыбрано 0 из 5", "20.11.2026").forEach {
            assertNull(OcrParser.selectionLimit(it), it)
        }
    }

    @Test fun `limit and recognized drafts save together without activating cashback`() {
        val base = Defaults.create()
        val bank = base.banks.first().id
        val rows = OcrParser.parse("Аптеки 5%", bank, "2026-11", base)
        val (saved, _) = Operations.saveReview(base, rows, 3)
        assertEquals(3, saved.config(bank, "2026-11").limit)
        assertTrue(saved.active.isEmpty())
        assertEquals(3, Operations.saveReview(saved, rows, null).first.config(bank, "2026-11").limit)
        assertFails { Operations.saveReview(base, rows, -1) }
    }
}
