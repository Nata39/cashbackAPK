package ru.nata.cashback.core

object Defaults {
    val bankNames = listOf("Райф", "МКБ", "Т-Банк", "Яндекс", "Сбер", "Озон", "ВТБ", "Альфа")
    val categoryNames = listOf(
        "Вкусвилл.Тинькофф", "Маркетплейсы", "Супермаркеты", "Рестораны", "Фастфуд", "Яндекс.Еда", "Лавка",
        "Здоровье(клиники)", "Аптеки", "Оптика и ортопедия", "Еаптека", "Косметика", "Красота", "DNS",
        "Шоппинг Тинькофф", "Электроника", "Химчистка", "Цифровой контент", "Яндекс.Заправки", "АЗС",
        "Одежда и обувь", "ЖКХ", "Детские товары", "Ветклиники", "Зоотовары", "Аксессуары", "Сувениры",
        "Фитнес", "Развлечения", "Хобби", "Мебель", "Выставки и музеи", "Концерты.Тинькофф", "Театры и кино",
        "Строительные", "Цветы", "Автоуслуги", "Ювелирные изделия", "Книги", "Спорттовары", "Образование",
        "Такси", "ЖД", "Городской транспорт", "Все остальное", "Tinkoff.Premium",
    )
    fun create(): State {
        val banks = bankNames.map { Bank(name = it) }; val categories = categoryNames.map { Category(name = it) }
        fun mapping(source: String, target: String, bank: String? = null) = Mapping(source,
            listOf(categories.single { it.name == target }.id), bank?.let { name -> banks.single { it.name == name }.id })
        return ApprovedSynonyms.install(State(banks = banks, categories = categories, mappings = listOf(
            mapping("Все покупки", "Все остальное"), mapping("Все остальные покупки", "Все остальное"),
            mapping("Яндекс.Такси", "Такси"), mapping("Яндекс.Лавка", "Лавка"),
            mapping("Супермаркеты в Городе", "Вкусвилл.Тинькофф", "Т-Банк"),
        ))).validate()
    }
}

object Matching {
    fun categories(state: State, bankId: String, name: String): List<String> {
        val rules = state.mappings.filter { normalized(it.source) == normalized(name) }
        return rules.find { it.bankId == bankId }?.categoryIds ?: rules.find { it.bankId == null }?.categoryIds
            ?: state.categories.filter { !it.archived && normalized(it.name) == normalized(name) }.map { it.id }
    }
    fun defaultIncluded(state: State, bankId: String, name: String, restricted: Boolean): Boolean {
        val n = normalized(name)
        val exception = n in listOf("яндекс.такси", "яндекс.еда", "яндекс.лавка") ||
            (n == "супермаркеты в городе" && state.banks.find { it.id == bankId }?.name == "Т-Банк")
        val stores = listOf("dns", "еаптека", "вкусвилл", "вкусвилл.тинькофф", "шоппинг тинькофф", "концерты.тинькофф", "tinkoff.premium", "яндекс.заправки")
        // Unknown names require explicit review of their restrictions; no semantic guesses are made.
        return exception || (!restricted && n !in stores && categories(state, bankId, name).isNotEmpty())
    }
    fun remember(state: State, offer: Offer): State {
        if (!offer.coverageConfirmed || offer.name.isBlank() || offer.categoryIds.isEmpty()) return state
        val scoped = state.mappings.find { it.bankId == offer.bankId && normalized(it.source) == normalized(offer.name) }
        val bankId = scoped?.bankId
        return state.copy(mappings = state.mappings.filterNot {
            it.bankId == bankId && normalized(it.source) == normalized(offer.name)
        } + Mapping(offer.name.trim(), offer.categoryIds, bankId))
    }
}
