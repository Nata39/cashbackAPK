package ru.nata.cashback.core

import java.time.LocalDate
import java.time.YearMonth

object Operations {
    fun saveOffer(state: State, offer: Offer): State {
        val same = state.offers.find { it.bankId == offer.bankId && it.month == offer.month && it.fingerprint() == offer.fingerprint() && it.id != offer.id }
        require(same == null) { "Такое предложение уже есть. Исправьте существующую строку." }
        val updated = state.copy(offers = state.offers.filterNot { it.id == offer.id } + offer,
            months = state.months.map { if (it.bankId == offer.bankId && it.month == offer.month) it.copy(draftFinished = false) else it })
        return Matching.remember(updated, offer).validate()
    }

    /** Save the whole review atomically, including locked rows, without activating anything. */
    fun saveReview(original: State, offers: List<Offer>, recognizedLimit: Int? = null): Pair<State, Set<String>> {
        var state = original
        val availableIds = mutableSetOf<String>()
        offers.forEach { offer ->
            val same = state.offers.find { it.bankId == offer.bankId && it.month == offer.month && it.fingerprint() == offer.fingerprint() }
            val existing = same ?: state.offers.find { it.id == offer.id }
            val updated = offer.copy(id = existing?.id ?: offer.id,
                included = existing?.included ?: offer.included,
                availability = if (offer.availability == Availability.UNKNOWN) Availability.AVAILABLE else offer.availability)
            state = saveOffer(state, updated)
            if (updated.availability != Availability.BLOCKED) availableIds.add(updated.id)
        }
        if (recognizedLimit != null && offers.isNotEmpty()) {
            val first = offers.first()
            require(offers.all { it.bankId == first.bankId && it.month == first.month }) { "На скриншоте смешаны банки или месяцы" }
            state = state.withConfig(state.config(first.bankId, first.month).copy(limit = recognizedLimit, draftFinished = false)).validate()
        }
        return state to availableIds
    }

    /** Preserve unfamiliar screenshot names as their own categories after the user reviews them. */
    fun resolveReviewCategories(original: State, offers: List<Offer>): Pair<State, List<Offer>> {
        var state = original
        val prepared = offers.map { offer ->
            if (offer.availability == Availability.BLOCKED || offer.name.isBlank()) offer else {
                val ids = offer.categoryIds.ifEmpty {
                    val known = Matching.categories(state, offer.bankId, offer.name)
                    if (known.isNotEmpty()) known else {
                        val category = state.categories.find { normalized(it.name) == normalized(offer.name) }
                            ?: Category(name = offer.name.trim()).also { state = state.copy(categories = state.categories + it) }
                        listOf(category.id)
                    }
                }
                offer.copy(categoryIds = ids, coverageConfirmed = true)
            }
        }
        return state to prepared
    }

    /** Screenshot of an already selected bank set; commit review and activation together. */
    fun activateReview(original: State, bankId: String, target: String, offers: List<Offer>,
        confirmed: Boolean, subscriptions: Set<String> = emptySet()): State {
        require(confirmed) { "Подтвердите категории со скриншота" }
        require(offers.isNotEmpty()) { "На скриншоте нет категорий для активации" }
        require(offers.all { it.bankId == bankId && it.month == target }) { "Скриншот относится к другому банку или месяцу" }
        val (state, prepared) = resolveReviewCategories(original, offers)
        val (saved, ids) = saveReview(state, prepared)
        val confirmedSubscriptions = prepared.filter { it.id in subscriptions }.mapNotNull { offer ->
            saved.offers.find { it.bankId == bankId && it.month == target && it.fingerprint() == offer.fingerprint() }?.id
        }.toSet()
        return activate(saved, bankId, target, ids, true, confirmedSubscriptions, allowUnknownLimit = true)
    }

    /** Only explicitly checked ids, never the entire recommendation. Existing snapshots are immutable. */
    fun activate(state: State, bankId: String, target: String, ids: Set<String>, confirmed: Boolean,
                 subscriptions: Set<String> = emptySet(), allowUnknownLimit: Boolean = false): State {
        require(confirmed) { "Нужно явное подтверждение" }
        val bank = state.banks.single { it.id == bankId }
        val selected = ids.map { id -> state.offers.single { it.id == id && it.bankId == bankId && it.month == target } }
        require(selected.isNotEmpty()) { "Нет доступных категорий для активации. Проверьте строки со скриншота." }
        selected.forEach { require(it.incompleteReason(target, subscriptions) == null) { "«${it.name}»: ${it.incompleteReason(target, subscriptions)}" } }
        selected.forEach { offer ->
            state.activeIn(target, bankId).filter { it.sourceOfferId == offer.id }.forEach { active ->
                require(active.fingerprint() == offer.fingerprint() && active.categories.map { it.id }.toSet() == offer.categoryIds.toSet()) {
                    "«${offer.name}» отличается от уже активного снимка. Дополнение не может заменить активные данные."
                }
            }
        }
        val snapshots = selected.flatMap { offer ->
            val targets = if (offer.validFrom != null && offer.validTo != null) {
                val first = YearMonth.from(LocalDate.parse(offer.validFrom)); val last = YearMonth.from(LocalDate.parse(offer.validTo))
                require(java.time.temporal.ChronoUnit.MONTHS.between(first, last) <= 120) { "Слишком большой срок: максимум 10 лет" }
                generateSequence(first) { it.plusMonths(1) }.takeWhile { it <= last }.map { it.toString() }.toList()
            } else listOf(target)
            targets.map { m -> Active(bankId = bankId, bankName = bank.name, month = m,
                sourceOfferId = offer.id, name = offer.name, categories = offer.categoryIds.map { id ->
                    state.categories.single { it.id == id }.let { CategorySnapshot(it.id, it.name) }
                }, percent = offer.percent!!, conditions = offer.conditions, validFrom = offer.validFrom, validTo = offer.validTo) }
        }
        val additions = snapshots.filter { s -> state.active.none {
            it.bankId == s.bankId && it.month == s.month && (it.sourceOfferId == s.sourceOfferId || it.fingerprint() == s.fingerprint())
        } }
        var result = state.copy(active = state.active + additions)
        (snapshots.map { it.month } + target).distinct().forEach { m ->
            val old = result.config(bankId, m)
            val limit = old.limit ?: if (m != target) state.config(bankId, target).limit else null
            require(limit != null || allowUnknownLimit) { "Укажите лимит мест банка" }
            require(limit == null || result.activeIn(m, bankId).size <= limit) { "Выбор превышает лимит банка в $m" }
            result = result.withConfig(old.copy(limit = limit, selectionComplete = limit != null && result.activeIn(m, bankId).size == limit))
        }
        return result.validate()
    }

    fun copyActive(state: State, bankId: String, from: String, confirmed: Boolean, replaceConfirmed: Boolean): State {
        require(confirmed) { "Нужно подтверждение копирования" }
        val target = nextMonth(from)
        val source = state.activeIn(from, bankId)
        require(source.isNotEmpty()) { "Нет активных предложений для копирования" }
        require(source.all { it.validIn(target) }) { "Срок заканчивается до следующего месяца. Копирование не продлевает его." }
        require(state.activeIn(target, bankId).isEmpty() || replaceConfirmed) { "Подтвердите замену активного набора целевого банка" }
        val config = state.config(bankId, target)
        val limit = config.limit ?: state.config(bankId, from).limit ?: source.size
        require(source.size <= limit) { "Выбор превышает лимит следующего месяца" }
        return state.copy(active = state.active.filterNot { it.bankId == bankId && it.month == target } +
            source.map { it.copy(id = newId(), month = target) })
            .withConfig(config.copy(limit = limit, selectionComplete = true)).validate()
    }

    fun cleanup(state: State, today: LocalDate): State {
        // January is retained through July 31; the first expired month on August 1 is January.
        fun keep(m: String): Boolean = !today.isAfter(month(m).plusMonths(7).atDay(1).minusDays(1))
        return state.copy(offers = state.offers.filter { keep(it.month) }, months = state.months.filter { keep(it.month) },
            active = state.active.filter { keep(it.month) })
    }
}
