package ru.nata.cashback

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.*
import ru.nata.cashback.core.*

@RunWith(AndroidJUnit4::class)
class PersistenceTest {
    @Test fun roomReopenAtomicInvalidImportAndOneTimeDefaults() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-${newId()}.db"
        var db = CashbackDb.open(context, name)
        try {
            var store = Store(db)
            val defaults = store.load(); assertEquals(46, defaults.categories.size)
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
