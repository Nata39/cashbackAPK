package ru.nata.cashback

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import ru.nata.cashback.core.*
import java.time.LocalDate

/** A single versioned aggregate is committed atomically by Room/SQLite. Data volume is personal
 * (six months); immutable active snapshots are independent of mutable draft/category objects. */
@Entity(tableName = "app_state")
data class StateRecord(@PrimaryKey val id: Int = 1, val json: String)
@Dao interface StateDao {
    @Query("SELECT * FROM app_state WHERE id = 1") suspend fun read(): StateRecord?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun write(record: StateRecord)
}
@Database(entities = [StateRecord::class], version = 1, exportSchema = true)
abstract class CashbackDb : RoomDatabase() {
    abstract fun stateDao(): StateDao
    companion object {
        fun open(context: Context, name: String = "cashback.db"): CashbackDb =
            Room.databaseBuilder(context, CashbackDb::class.java, name).build()
    }
}
class Store(val db: CashbackDb, private val onActiveChanged: () -> Unit = {}) {
    suspend fun load(): State = update { Operations.cleanup(it, LocalDate.now()) }
    suspend fun update(transform: (State) -> State): State = withContext(Dispatchers.IO) {
        val (next, activeChanged) = db.withTransaction {
            val stored = db.stateDao().read()
            // Presence of this record, not dictionary size, controls one-time defaults.
            val state = stored?.let { stateJson.decodeFromString<State>(it.json).validate() } ?: Defaults.create()
            val next = transform(ApprovedSynonyms.install(state)).validate()
            db.stateDao().write(StateRecord(json = stateJson.encodeToString(next)))
            next to (next.active != state.active)
        }
        if (activeChanged) runCatching(onActiveChanged)
        next
    }
    suspend fun import(csv: String): State {
        val parsed = withContext(Dispatchers.Default) { Operations.cleanup(Backup.parse(csv), LocalDate.now()).validate() }
        return update { ApprovedSynonyms.install(parsed) }
    }
}
