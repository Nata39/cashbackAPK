package ru.nata.cashback.core

import java.math.BigDecimal
import java.text.Collator
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

fun newId(): String = UUID.randomUUID().toString()
fun normalized(text: String): String = text.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
fun month(value: String): YearMonth = YearMonth.parse(value).also { require(it.year in 1900..9999) }
fun nextMonth(value: String): String = month(value).plusMonths(1).toString()

/** Canonical decimal text on disk; all comparisons and arithmetic use BigDecimal. */
@Serializable
data class Percent(val value: String) {
    init {
        require(Regex("\\d+(\\.\\d+)?").matches(value)) { "Нужен числовой процент" }
        require(BigDecimal(value) >= BigDecimal.ZERO && BigDecimal(value) <= BigDecimal(100)) { "Процент от 0 до 100" }
        require(value == BigDecimal(value).stripTrailingZeros().toPlainString()) { "Неканонический процент" }
    }
    val decimal: BigDecimal get() = BigDecimal(value)
    companion object {
        fun parse(text: String): Percent? {
            val clean = text.trim().replace(',', '.')
            if (!Regex("\\d+(\\.\\d+)?").matches(clean)) return null
            return runCatching { Percent(BigDecimal(clean).stripTrailingZeros().toPlainString()) }.getOrNull()
        }
    }
}

@Serializable data class Bank(val id: String = newId(), val name: String, val archived: Boolean = false)
@Serializable data class Category(val id: String = newId(), val name: String, val archived: Boolean = false)
@Serializable data class Mapping(val source: String, val categoryIds: List<String>, val bankId: String? = null)
@Serializable enum class Availability { UNKNOWN, AVAILABLE, BLOCKED }
@Serializable data class Offer(
    val id: String = newId(), val bankId: String, val month: String,
    val name: String = "", val categoryIds: List<String> = emptyList(), val percent: Percent? = null,
    val conditions: String = "", val validFrom: String? = null, val validTo: String? = null,
    val included: Boolean = true, val coverageConfirmed: Boolean = false,
    val availability: Availability = Availability.AVAILABLE,
    val upTo: Boolean = false, val exactPercentConfirmed: Boolean = false,
    val requiresSubscription: Boolean = false, val restricted: Boolean = false,
) {
    fun validIn(target: String): Boolean {
        val m = month(target)
        return (validFrom == null || LocalDate.parse(validFrom) <= m.atEndOfMonth()) &&
            (validTo == null || LocalDate.parse(validTo) >= m.atDay(1))
    }
    fun incompleteReason(target: String, subscriptions: Set<String> = emptySet()): String? = when {
        availability == Availability.BLOCKED -> "Недоступно: на скриншоте есть замок"
        name.isBlank() -> "Нет названия"
        percent == null -> "Неизвестный процент"
        categoryIds.isEmpty() || !coverageConfirmed -> "Выберите категорию приложения для этой строки"
        upTo && !exactPercentConfirmed -> "Нужен подтверждённый конкретный процент вместо «до»"
        !validIn(target) -> "Срок не включает выбранный месяц"
        requiresSubscription && id !in subscriptions -> "Наличие подписки не подтверждено для этого действия"
        else -> null
    }
    fun fingerprint(): String = listOf(normalized(name), percent?.value.orEmpty(), conditions.trim(), validFrom, validTo).joinToString("\u001f")
}
@Serializable data class MonthBank(
    val bankId: String, val month: String, val limit: Int? = null,
    val draftFinished: Boolean = false, val selectionComplete: Boolean = false,
)
@Serializable data class CategorySnapshot(val id: String, val name: String)
@Serializable data class Active(
    val id: String = newId(), val bankId: String, val bankName: String, val month: String,
    val sourceOfferId: String, val name: String, val categories: List<CategorySnapshot>,
    val percent: Percent, val conditions: String,
    val validFrom: String? = null, val validTo: String? = null,
) {
    fun validIn(target: String): Boolean = Offer(bankId = bankId, month = month, validFrom = validFrom, validTo = validTo).validIn(target)
    fun fingerprint(): String = listOf(normalized(name), percent.value, conditions.trim(), validFrom, validTo).joinToString("\u001f")
}
@Serializable data class InputContext(val bankId: String? = null, val month: String? = null, val resultMode: Boolean = false)
@OptIn(ExperimentalSerializationApi::class)
@Serializable data class State(
    val schema: Int = 1, val initialized: Boolean = true,
    val banks: List<Bank> = emptyList(), val categories: List<Category> = emptyList(),
    val mappings: List<Mapping> = emptyList(), val offers: List<Offer> = emptyList(),
    val months: List<MonthBank> = emptyList(), val active: List<Active> = emptyList(),
    val context: InputContext = InputContext(),
    // Omit zero to preserve the canonical JSON/CSV representation of pre-dictionary backups.
    @EncodeDefault(EncodeDefault.Mode.NEVER) val dictionaryRevision: Int = 0,
) {
    fun activeIn(target: String, bankId: String? = null): List<Active> = active.filter {
        it.month == target && (bankId == null || it.bankId == bankId) && it.validIn(target)
    }
    fun config(bankId: String, target: String): MonthBank = months.find { it.bankId == bankId && it.month == target } ?: MonthBank(bankId, target)
    fun withConfig(value: MonthBank): State = copy(months = months.filterNot { it.bankId == value.bankId && it.month == value.month } + value)
    fun validate(): State {
        require(schema == 1 && initialized) { "Неподдерживаемая версия данных" }
        require(dictionaryRevision >= 0) { "Некорректная версия словаря" }
        fun unique(ids: List<String>) { require(ids.all { it.isNotBlank() } && ids.toSet().size == ids.size) { "Повторяющиеся идентификаторы" } }
        unique(banks.map { it.id }); unique(categories.map { it.id }); unique(offers.map { it.id }); unique(active.map { it.id })
        listOf(banks.map { it.name }, categories.map { it.name }).forEach { names ->
            require(names.none { it.isBlank() } && names.map(::normalized).distinct().size == names.size) { "Пустые или повторяющиеся названия" }
        }
        val bankIds = banks.map { it.id }.toSet(); val categoryIds = categories.map { it.id }.toSet()
        fun coverage(ids: List<String>) { require(ids.distinct().size == ids.size && ids.all { it in categoryIds }) { "Повреждены связи категорий" } }
        fun dates(from: String?, to: String?) {
            from?.let(LocalDate::parse); to?.let(LocalDate::parse)
            require(from == null || to == null || from <= to) { "Начало срока позже окончания" }
        }
        require(months.map { it.bankId to it.month }.distinct().size == months.size)
        months.forEach { require(it.bankId in bankIds); month(it.month); require(it.limit == null || it.limit >= 0) }
        mappings.forEach { require(it.source.isNotBlank() && (it.bankId == null || it.bankId in bankIds)); coverage(it.categoryIds) }
        require(mappings.map { normalized(it.source) to it.bankId }.distinct().size == mappings.size)
        offers.forEach {
            require(it.bankId in bankIds); month(it.month); coverage(it.categoryIds); dates(it.validFrom, it.validTo)
        }
        active.forEach {
            require(it.bankId in bankIds && it.bankName.isNotBlank() && it.name.isNotBlank() && it.sourceOfferId.isNotBlank())
            month(it.month); dates(it.validFrom, it.validTo); require(it.validIn(it.month))
            require(it.categories.isNotEmpty() && it.categories.all { c -> c.name.isNotBlank() })
            coverage(it.categories.map { c -> c.id })
        }
        require(active.map { Triple(it.bankId, it.month, it.sourceOfferId) }.distinct().size == active.size) { "Дубли активных записей" }
        require(active.map { Triple(it.bankId, it.month, it.fingerprint()) }.distinct().size == active.size) { "Повтор активного предложения" }
        months.forEach { cfg -> require(cfg.limit == null || activeIn(cfg.month, cfg.bankId).size <= cfg.limit) { "Активный набор превышает лимит" } }
        context.month?.let(::month); require(context.bankId == null || context.bankId in bankIds)
        return this
    }
}

val stateJson = Json { encodeDefaults = true; ignoreUnknownKeys = false }
val russianCollator: Collator get() = Collator.getInstance(Locale.forLanguageTag("ru-RU"))
fun State.orderedBanks(): List<Bank> {
    val fixed = listOf("Райф", "МКБ")
    return banks.filterNot { it.archived }.sortedWith { a, b ->
        val ai = fixed.indexOf(a.name).let { if (it < 0) 2 else it }
        val bi = fixed.indexOf(b.name).let { if (it < 0) 2 else it }
        if (ai != bi) ai - bi else russianCollator.compare(a.name, b.name)
    }
}
data class SummaryRow(val category: CategorySnapshot, val entries: List<Active>)
fun State.summary(target: String): List<SummaryRow> = activeIn(target).flatMap { a -> a.categories.map { it to a } }
    .groupBy { it.first.id }.map { (_, items) ->
        SummaryRow(items.first().first, items.map { it.second }.sortedWith(compareByDescending<Active> { it.percent.decimal }.thenBy { it.bankName }))
    }.sortedWith { a, b ->
        when { a.category.name == b.category.name -> 0; a.category.name == "Все остальное" -> -1; b.category.name == "Все остальное" -> 1; else -> russianCollator.compare(a.category.name, b.category.name) }
    }
