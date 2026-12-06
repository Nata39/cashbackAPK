package ru.nata.cashback

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.*
import ru.nata.cashback.core.*

@RunWith(AndroidJUnit4::class)
class PersistenceTest {
    @Test fun oldRoomRecordAndBackupReceiveApprovedDictionaryExactlyOnce() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "dictionary-${newId()}.db"
        var db = CashbackDb.open(context, name)
        try {
            val base = Defaults.create()
            val bank = base.banks.single { it.name == "Сбер" }
            val home = Category("old-home", "Товары для дома")
            val row = Offer(bankId = bank.id, month = "2027-01", name = home.name, categoryIds = listOf(home.id),
                percent = Percent.parse("4"), coverageConfirmed = true)
            val legacy = State(banks = base.banks, categories = base.categories.take(46) + home,
                mappings = listOf(Mapping(home.name, listOf(home.id))), offers = listOf(row),
                context = InputContext(bank.id, row.month)).validate()
            val legacyJson = stateJson.encodeToString(legacy)
            assertFalse(legacyJson.contains("dictionaryRevision"))
            db.stateDao().write(StateRecord(json = legacyJson))
            val updated = Store(db).load()
            val building = legacy.categories.single { it.name == "Строительные" }.id
            assertEquals(listOf(building), Matching.categories(updated, bank.id, home.name))
            assertEquals(legacy.offers, updated.offers)
            assertEquals(legacy.context, updated.context)
            assertEquals(ApprovedSynonyms.REVISION, updated.dictionaryRevision)
            val manuallyEdited = Store(db).update { state -> state.copy(mappings = state.mappings.filterNot {
                it.bankId == bank.id && it.source == home.name
            }) }
            db.close(); db = CashbackDb.open(context, name)
            assertEquals(manuallyEdited, Store(db).load())
            val imported = Store(db).import(Backup.export(legacy))
            assertEquals(listOf(building), Matching.categories(imported, bank.id, home.name))
            assertEquals(legacy.offers, imported.offers)
            assertEquals(imported.categories.size, imported.categories.map { normalized(it.name) }.distinct().size)
            assertEquals(imported, Store(db).load())
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun roomReopenAtomicInvalidImportAndOneTimeDefaults() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-${newId()}.db"
        var db = CashbackDb.open(context, name)
        try {
            var store = Store(db)
            val defaults = store.load(); assertEquals(63, defaults.categories.size)
            val bank = defaults.banks.first()
            store.update { it.copy(context = InputContext(bank.id, "2027-01", true),
                offers = listOf(Offer(bankId = bank.id, month = "2027-01", name = "Ручное исключение", included = false))) }
            db.close(); db = CashbackDb.open(context, name); store = Store(db)
            val reopened = store.load()
            assertFalse(reopened.offers.single().included); assertEquals("2027-01", reopened.context.month)
            try { store.import(Backup.export(reopened).dropLast(30)); fail("Damaged file accepted") } catch (_: IllegalArgumentException) { }
            assertEquals(reopened, store.load())
            store.update { State() }; db.close(); db = CashbackDb.open(context, name)
            assertTrue(Store(db).load().categories.isEmpty())
            assertTrue(Store(db).load().banks.isEmpty())
        } finally { db.close(); context.deleteDatabase(name) }
    }
}
