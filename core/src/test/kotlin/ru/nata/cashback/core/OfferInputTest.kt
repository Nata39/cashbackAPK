package ru.nata.cashback.core

import kotlin.test.*

class OfferInputTest {
    private val target = "2026-11"

    @Test fun `recognition saves known categories without opening availability or coverage menus`() {
        val state = Defaults.create()
        val rows = OcrParser.parse("Аптеки 5%\nКниги 10%", state.banks.first().id, target, state)
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.included && it.incompleteReason(target) == null })
        val (saved, ids) = Operations.saveReview(state, rows)
        assertEquals(2, saved.offers.size)
        assertEquals(rows.map { it.id }.toSet(), ids)
        assertTrue(saved.active.isEmpty())
    }

    @Test fun `locked rows survive saving and CSV but cannot be selected or activated`() {
        val state = Defaults.create()
        val bank = state.banks.first().id
        val rows = OcrParser.parse("Аптеки 5%\n🔒 Книги 10%", bank, target, state)
        val (saved, ids) = Operations.saveReview(state.withConfig(MonthBank(bank, target, 2)), rows)
        assertEquals(2, saved.offers.size)
        assertEquals(setOf(rows.first().id), ids)
        assertEquals(saved, Backup.parse(Backup.export(saved)))
        assertEquals(ids, Optimizer.solve(saved, target).offerIds)
        assertFailsWith<IllegalArgumentException> { Operations.activate(saved, bank, target, setOf(rows.last().id), true) }
        val reopened = saved.offers.last().copy(availability = Availability.AVAILABLE)
        assertNull(reopened.incompleteReason(target))
    }

    @Test fun `retry keeps manual exclusions and accepts legacy unknown without changing active history`() {
        val state = Defaults.create()
        val row = OcrParser.parse("Аптеки 5%", state.banks.first().id, target, state).single()
        val first = Operations.saveOffer(state, row.copy(included = false, availability = Availability.UNKNOWN))
        val (second, ids) = Operations.saveReview(first, listOf(row.copy(id = newId())))
        assertEquals(1, second.offers.size)
        assertFalse(second.offers.single().included)
        assertEquals(Availability.AVAILABLE, second.offers.single().availability)
        assertEquals(setOf(row.id), ids)
        assertEquals(first.active, second.active)
    }
}
