package ru.nata.cashback.core

import java.math.BigDecimal

data class Score(val coverage: Int, val bestPercentSum: BigDecimal, val fillPercentSum: BigDecimal) : Comparable<Score> {
    override fun compareTo(other: Score): Int = compareValues(coverage, other.coverage).takeIf { it != 0 }
        ?: bestPercentSum.compareTo(other.bestPercentSum).takeIf { it != 0 }
        ?: fillPercentSum.compareTo(other.fillPercentSum)
}
data class Recommendation(
    val offerIds: Set<String>, val pinned: List<Active>, val score: Score,
    val provenOptimal: Boolean, val visitedNodes: Long, val notes: Map<String, String>,
)

/** Joint branch and bound. A deterministic node/combination budget bounds work on the phone.
 * Exhausted search is explicitly labelled approximate; no bank is optimized in isolation. */
object Optimizer {
    fun score(active: List<Active>, offers: List<Offer>): Score {
        val best = mutableMapOf<String, BigDecimal>()
        fun add(ids: List<String>, p: BigDecimal) { ids.forEach { best[it] = best[it]?.max(p) ?: p } }
        active.forEach { add(it.categories.map { c -> c.id }, it.percent.decimal) }
        offers.forEach { add(it.categoryIds, it.percent!!.decimal) }
        return Score(best.size, best.values.fold(BigDecimal.ZERO, BigDecimal::add),
            (active.map { it.percent.decimal } + offers.map { it.percent!!.decimal }).fold(BigDecimal.ZERO, BigDecimal::add))
    }

    fun solve(state: State, target: String, subscriptions: Set<String> = emptySet(), nodeBudget: Long = 200_000,
              combinationBudget: Int = 10_000): Recommendation {
        val pinned = state.activeIn(target)
        val notes = mutableMapOf<String, String>()
        var complete = true
        val groups = state.orderedBanks().map { bank ->
            val locked = pinned.filter { it.bankId == bank.id }
            val limit = state.config(bank.id, target).limit
            require(limit == null || locked.size <= limit) { "Активный набор ${bank.name} превышает лимит" }
            val candidates = state.offers.filter { o ->
                o.bankId == bank.id && o.month == target && o.included && o.incompleteReason(target, subscriptions) == null &&
                    locked.none { it.sourceOfferId == o.id || it.fingerprint() == o.fingerprint() }
            }
            val free = ((limit ?: locked.size) - locked.size).coerceAtLeast(0)
            if (limit == null) notes[bank.id] = "Не указан лимит мест; новые предложения не добавлены"
            else if (candidates.size < free) notes[bank.id] = "Свободно ${free - candidates.size}: недостаточно допустимых проверенных предложений"
            val count = minOf(free, candidates.size)
            val options = mutableListOf<List<Offer>>()
            fun combinations(index: Int, chosen: List<Offer>) {
                if (options.size >= combinationBudget) { complete = false; return }
                if (chosen.size == count) { options += chosen; return }
                if (candidates.size - index < count - chosen.size) return
                for (i in index..candidates.size - (count - chosen.size)) {
                    combinations(i + 1, chosen + candidates[i])
                    if (options.size >= combinationBudget) { complete = false; break }
                }
            }
            combinations(0, emptyList())
            // Ensure the budgeted search also considers a strong high-rate combination.
            if (!complete) options += candidates.sortedByDescending { it.percent!!.decimal }.take(count)
            options.ifEmpty { listOf(emptyList()) }
        }.sortedBy { it.size }

        // Sequential warm start, then joint single-bank replacements until no improvement remains.
        var chosen = groups.map { it.first() }
        repeat(4) {
            var changed = false
            groups.forEachIndexed { i, options ->
                val others = chosen.filterIndexed { idx, _ -> idx != i }.flatten()
                val best = options.maxBy { score(pinned, others + it) }
                if (score(pinned, others + best) > score(pinned, chosen.flatten())) {
                    chosen = chosen.toMutableList().also { it[i] = best }; changed = true
                }
            }
            if (!changed) return@repeat
        }
        var bestOffers = chosen.flatten()
        var bestScore = score(pinned, bestOffers)
        val allIds = (pinned.flatMap { it.categories.map { c -> c.id } } + groups.flatten().flatten().flatMap { it.categoryIds }).distinct()
        val index = allIds.withIndex().associate { it.value to it.index }
        data class Option(val offers: List<Offer>, val values: Array<BigDecimal?>, val raw: BigDecimal)
        fun option(offers: List<Offer>): Option {
            val values = arrayOfNulls<BigDecimal>(allIds.size)
            offers.forEach { o -> o.categoryIds.forEach { id -> val i = index.getValue(id); values[i] = values[i]?.max(o.percent!!.decimal) ?: o.percent!!.decimal } }
            return Option(offers, values, offers.fold(BigDecimal.ZERO) { a, o -> a + o.percent!!.decimal })
        }
        val options = groups.map { g -> g.map(::option).sortedByDescending { score(pinned, it.offers) } }
        val suffix = Array(options.size + 1) { arrayOfNulls<BigDecimal>(allIds.size) }
        val suffixRaw = Array(options.size + 1) { BigDecimal.ZERO }
        for (depth in options.indices.reversed()) {
            suffix[depth] = suffix[depth + 1].copyOf()
            options[depth].forEach { o -> o.values.forEachIndexed { i, p -> if (p != null) suffix[depth][i] = suffix[depth][i]?.max(p) ?: p } }
            suffixRaw[depth] = suffixRaw[depth + 1] + options[depth].maxOf { it.raw }
        }
        val initial = arrayOfNulls<BigDecimal>(allIds.size)
        pinned.forEach { a -> a.categories.forEach { c -> val i = index.getValue(c.id); initial[i] = initial[i]?.max(a.percent.decimal) ?: a.percent.decimal } }
        val initialRaw = pinned.fold(BigDecimal.ZERO) { a, o -> a + o.percent.decimal }
        var visited = 0L
        fun walk(depth: Int, values: Array<BigDecimal?>, raw: BigDecimal, selected: List<Offer>) {
            if (visited >= nodeBudget) { complete = false; return }; visited++
            var upperCoverage = 0; var upperSum = BigDecimal.ZERO
            values.forEachIndexed { i, p ->
                val upper = when { p == null -> suffix[depth][i]; suffix[depth][i] == null -> p; else -> p.max(suffix[depth][i]!!) }
                if (upper != null) { upperCoverage++; upperSum += upper }
            }
            if (Score(upperCoverage, upperSum, raw + suffixRaw[depth]) <= bestScore) return
            if (depth == options.size) {
                val s = Score(values.count { it != null }, values.filterNotNull().fold(BigDecimal.ZERO, BigDecimal::add), raw)
                if (s > bestScore) { bestScore = s; bestOffers = selected }
                return
            }
            for (o in options[depth]) {
                if (visited >= nodeBudget) { complete = false; break }
                val next = values.copyOf()
                o.values.forEachIndexed { i, p -> if (p != null) next[i] = next[i]?.max(p) ?: p }
                walk(depth + 1, next, raw + o.raw, selected + o.offers)
            }
        }
        walk(0, initial, initialRaw, emptyList())
        return Recommendation(bestOffers.map { it.id }.toSet(), pinned, bestScore, complete, visited, notes)
    }
}
