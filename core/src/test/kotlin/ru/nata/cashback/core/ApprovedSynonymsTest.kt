package ru.nata.cashback.core

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.*

class ApprovedSynonymsTest {
    private fun names(state: State, bank: String, source: String): List<String> =
        Matching.categories(state, state.banks.single { it.name == bank }.id, source)
            .map { id -> state.categories.single { it.id == id }.name }

    @Test fun `all approved bindings match the independently reviewed table`() {
        val state = Defaults.create()
        javaClass.getResourceAsStream("/approved-synonyms.tsv")!!.bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith('#') }.forEach { line ->
                val (bank, source, targets) = line.split('\t')
                assertEquals(targets.split('|'), names(state, bank, source), "$bank / $source")
            }
        }
        assertEquals(ApprovedSynonyms.REVISION, state.dictionaryRevision)
        assertFalse(state.categories.any { it.name == "Товары для дома" })
        assertEquals(names(state, "Сбер", "Товары для дома"), names(state, "Озон", "Дом и ремонт"))
        assertEquals(listOf("Авиабилеты.Т-Банк"), names(state, "Т-Банк", "Авиабилеты в Т-Банк Путешествиях"))
        assertEquals(listOf("Авиабилеты"), names(state, "Озон", "Авиабилеты"))
        assertTrue(names(state, "ВТБ", "Яндекс Лавка").isEmpty())
        assertTrue(names(state, "Сбер", "Супермаркеты в Городе").isEmpty())
    }

    @Test fun `upgrade reuses existing IDs and updates only the approved bank rules once`() {
        val bank = Bank("sber", "Сбербанк")
        val building = Category("building", "Строительные")
        val oldHome = Category("old-home", "Товары для дома")
        val custom = Category("custom", "Моя категория")
        val offer = Offer(id = "draft", bankId = bank.id, month = "2026-12", name = oldHome.name,
            categoryIds = listOf(oldHome.id), percent = Percent.parse("4"), coverageConfirmed = true)
        val snapshot = Active(bankId = bank.id, bankName = bank.name, month = offer.month, sourceOfferId = offer.id,
            name = offer.name, categories = listOf(CategorySnapshot(oldHome.id, oldHome.name)), percent = offer.percent!!, conditions = "")
        val untouched = Mapping("Мой магазин", listOf(custom.id), bank.id)
        val original = State(banks = listOf(bank), categories = listOf(building, oldHome, custom), offers = listOf(offer),
            active = listOf(snapshot), months = listOf(MonthBank(bank.id, offer.month, 3)), context = InputContext(bank.id, offer.month),
            mappings = listOf(Mapping(oldHome.name, listOf(oldHome.id)), Mapping(oldHome.name, listOf(oldHome.id), bank.id), untouched)).validate()
        val migrated = ApprovedSynonyms.install(original)
        assertEquals(listOf(building.id), Matching.categories(migrated, bank.id, oldHome.name))
        assertTrue(untouched in migrated.mappings)
        assertTrue(Mapping(oldHome.name, listOf(oldHome.id)) in migrated.mappings) // Other banks' global rule remains.
        original.categories.forEach { assertTrue(it in migrated.categories) }
        assertEquals(original.offers, migrated.offers)
        assertEquals(original.active, migrated.active)
        assertEquals(original.months, migrated.months)
        assertEquals(original.context, migrated.context)
        assertEquals(migrated, ApprovedSynonyms.install(migrated))
        val edited = migrated.copy(mappings = migrated.mappings.filterNot { it.bankId == bank.id && it.source == oldHome.name } +
            Mapping(oldHome.name, listOf(custom.id), bank.id))
        assertEquals(edited, ApprovedSynonyms.install(edited)) // A later manual change is not overwritten on launch.
        assertEquals(migrated, Backup.parse(Backup.export(migrated)))
    }

    @Test fun `legacy JSON and CSV keep their canonical representation and deliberately empty dictionaries`() {
        val legacyCsv = javaClass.getResourceAsStream("/legacy-empty-v1.csv")!!.readBytes().toString(Charsets.UTF_8)
        val legacy = Backup.parse(legacyCsv)
        assertEquals(State(), legacy)
        assertEquals(legacyCsv, Backup.export(legacy))
        assertFalse(stateJson.encodeToString(legacy).contains("dictionaryRevision"))
        val upgraded = ApprovedSynonyms.install(legacy)
        assertTrue(upgraded.banks.isEmpty())
        assertTrue(upgraded.categories.isEmpty())
        assertEquals(upgraded, stateJson.decodeFromString<State>(stateJson.encodeToString(upgraded)))
        assertEquals(upgraded, Backup.parse(Backup.export(upgraded)))
        val emptied = Defaults.create().copy(banks = emptyList(), categories = emptyList(), mappings = emptyList())
        assertEquals(emptied, ApprovedSynonyms.install(emptied))
    }

    @Test fun `composite approved cashback still occupies one bank slot`() {
        val state = Defaults.create()
        val bank = state.banks.single { it.name == "Сбер" }.id
        val row = OcrParser.parse("Хобби и развлечения 7%", bank, "2026-12", state).single()
        assertEquals(2, row.categoryIds.size)
        val saved = Operations.activateReview(state.withConfig(MonthBank(bank, "2026-12", 1)), bank, "2026-12", listOf(row), true)
        assertEquals(1, saved.active.size)
        assertEquals(2, saved.summary("2026-12").size)
    }
}
