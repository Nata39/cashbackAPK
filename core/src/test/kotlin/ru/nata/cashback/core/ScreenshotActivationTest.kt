package ru.nata.cashback.core

import kotlin.test.*

class ScreenshotActivationTest {
    private val target = "2026-11"

    @Test fun `screenshot activates without drafts mappings coverage flags or invented limit`() {
        val state = Defaults.create()
        val bank = state.banks.first().id
        val rows = OcrParser.parse("Новая категория 5%\nАптеки 3%\n🔒 Книги 10%", bank, target, state)
        val saved = Operations.activateReview(state, bank, target, rows, true)
        assertEquals(2, saved.active.size)
        assertTrue(saved.categories.any { it.name == "Новая категория" })
        assertNull(saved.config(bank, target).limit)
        assertFalse(saved.config(bank, target).selectionComplete)
        assertTrue(saved.active.none { it.name == "Книги" })
        assertEquals(saved, Backup.parse(Backup.export(saved)))
    }

    @Test fun `screenshot can reuse old unconfirmed category mapping and is idempotent`() {
        val state = Defaults.create()
        val bank = state.banks.first().id
        val row = OcrParser.parse("Аптеки 5%", bank, target, state).single().copy(coverageConfirmed = false)
        val saved = Operations.activateReview(state, bank, target, listOf(row), true)
        val repeated = Operations.activateReview(saved, bank, target, listOf(row.copy(id = newId())), true)
        assertEquals(saved.active, repeated.active)
        assertEquals(1, repeated.offers.size)
        assertEquals(state.categories, repeated.categories)
    }

    @Test fun `screenshot confirmation still checks rates subscriptions bank month and known limits`() {
        val state = Defaults.create()
        val bank = state.banks.first().id
        val row = OcrParser.parse("Аптеки 5%", bank, target, state).single()
        assertFails { Operations.activateReview(state, bank, target, listOf(row), false) }
        assertFails { Operations.activateReview(state, bank, "2026-12", listOf(row), true) }
        assertFails { Operations.activateReview(state, bank, target, listOf(row.copy(percent = null)), true) }
        assertFails { Operations.activateReview(state, bank, target, listOf(row.copy(upTo = true)), true) }
        assertFails { Operations.activateReview(state.withConfig(MonthBank(bank, target, 0)), bank, target, listOf(row), true) }
        assertFails { Operations.activateReview(state, bank, target, listOf(row.copy(availability = Availability.BLOCKED)), true) }
        val existing = Operations.saveOffer(state, row.copy(id = "draft", requiresSubscription = true))
        val subscribed = row.copy(id = "screen", requiresSubscription = true)
        assertFails { Operations.activateReview(existing, bank, target, listOf(subscribed), true) }
        assertEquals(1, Operations.activateReview(existing, bank, target, listOf(subscribed), true, setOf("screen")).active.size)
    }
}
