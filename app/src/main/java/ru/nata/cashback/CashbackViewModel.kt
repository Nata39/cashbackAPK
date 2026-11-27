package ru.nata.cashback

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.nata.cashback.core.*
import java.time.LocalDate

class CashbackViewModel(application: Application) : AndroidViewModel(application) {
    private val store = Store(CashbackDb.open(application)) {
        ru.nata.cashback.widget.CashbackWidgetProvider.requestRefresh(application)
    }
    private val mutex = Mutex()
    private val _state = MutableStateFlow<State?>(null)
    val state = _state.asStateFlow()
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val recommendation = MutableStateFlow<Recommendation?>(null)
    val ocrReview = MutableStateFlow<List<Offer>?>(null)
    val ocrLimit = MutableStateFlow<Int?>(null)
    init { launch { _state.value = store.load() } }
    private fun launch(action: suspend () -> Unit) = viewModelScope.launch {
        try { mutex.withLock { action() } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            android.util.Log.e("CashbackAction", "Action failed", e)
            error.value = e.message ?: "Не удалось выполнить действие. Изменения не сохранены; попробуйте ещё раз."
        }
    }
    fun change(transform: (State) -> State) { launch {
        val before = _state.value
        val next = store.update(transform)
        _state.value = next
        if (before == null || before.offers != next.offers || before.active != next.active || before.months != next.months || before.categories != next.categories) recommendation.value = null
    } }
    fun offer(id: String, transform: (Offer) -> Offer) = change { s ->
        val original = s.offers.single { it.id == id }
        val updated = transform(original)
        Matching.remember(s.copy(offers = s.offers.map { if (it.id == id) updated else it }), updated)
    }
    fun saveOffer(offer: Offer, done: () -> Unit = {}) { launch { _state.value = store.update { Operations.saveOffer(it, offer) }; recommendation.value = null; done() } }
    fun saveDraft(bankId: String, target: String, done: () -> Unit) { launch {
        _state.value = store.update { it.withConfig(it.config(bankId, target).copy(draftFinished = true)).validate() }
        recommendation.value = null
        done()
    } }
    fun copyPrevious(bankId: String, target: String, done: () -> Unit) { launch {
        _state.value = store.update { Operations.copyActive(it, bankId, month(target).minusMonths(1).toString(), true, true) }
        recommendation.value = null
        done()
    } }
    fun clean() = change { Operations.cleanup(it, LocalDate.now()) }
    fun solve(target: String, subscriptions: Set<String>) { launch {
        busy.value = true
        try { recommendation.value = withContext(Dispatchers.Default) { Optimizer.solve(_state.value!!, target, subscriptions) } }
        finally { busy.value = false }
    } }
    fun activate(bankId: String, target: String, ids: Set<String>, subscriptions: Set<String>, done: () -> Unit) { launch {
        _state.value = store.update { Operations.activate(it, bankId, target, ids, true, subscriptions) }
        recommendation.value = null; done()
    } }
    fun recognize(uri: Uri, bankId: String, target: String, inferLimit: Boolean = true) { launch {
        busy.value = true
        try {
            val screenshot = withContext(Dispatchers.IO) { LocalOcr(getApplication()).recognizeScreenshot(uri) }
            val parsed = OcrParser.parse(screenshot, bankId, target, _state.value!!)
            require(parsed.isNotEmpty()) { "Названия и проценты не найдены. Можно добавить предложения вручную." }
            ocrLimit.value = if (inferLimit) OcrParser.selectionLimit(screenshot.text) else null
            ocrReview.value = parsed
        } finally { busy.value = false }
    } }
    fun activateReview(bankId: String, target: String, offers: List<Offer>, subscriptions: Set<String>, done: () -> Unit) { launch {
        _state.value = store.update { Operations.activateReview(it, bankId, target, offers, true, subscriptions) }
        ocrReview.value = null; recommendation.value = null; done()
    } }
    fun saveReview(offers: List<Offer>, done: (Set<String>) -> Unit) { launch {
        var ids: Set<String> = emptySet()
        _state.value = store.update { original ->
            val (withCategories, prepared) = Operations.resolveReviewCategories(original, offers)
            val result = Operations.saveReview(withCategories, prepared, ocrLimit.value)
            ids = result.second
            result.first
        }
        ocrReview.value = null; recommendation.value = null; done(ids)
    } }
    fun export(uri: Uri) { launch {
        withContext(Dispatchers.IO) {
            val csv = Backup.export(_state.value!!)
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter(Charsets.UTF_8).use { it.write(csv) }
        }
    } }
    fun import(uri: Uri, done: () -> Unit) { launch {
        val csv = withContext(Dispatchers.IO) {
            getApplication<Application>().contentResolver.openInputStream(uri)!!.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) { val n = input.read(buffer); if (n < 0) break; require(output.size() + n <= 16_000_000) { "Файл слишком большой" }; output.write(buffer, 0, n) }
                val bytes = output.toByteArray()
                require(bytes.size <= 16_000_000) { "Файл слишком большой" }
                Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            }
        }
        _state.value = store.import(csv); recommendation.value = null; ocrReview.value = null; done()
    } }
    override fun onCleared() { store.db.close(); super.onCleared() }
}
