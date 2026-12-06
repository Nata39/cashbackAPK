package ru.nata.cashback.core

/** Explicitly approved correspondences, scoped to the bank shown in the reviewed screenshots. */
object ApprovedSynonyms {
    const val REVISION = 1
    private data class Rule(val banks: Set<String>, val source: String, val targets: List<String>)
    private fun rule(bank: String, source: String, vararg targets: String) = Rule(bank.split('|').toSet(), source, targets.toList())
    private val rules = listOf(
        rule("Сбер", "Салоны красоты", "Красота"),
        rule("Сбер", "На все покупки", "Все остальное"),
        rule("Сбер", "Хобби и развлечения", "Хобби", "Развлечения"),
        rule("Сбер", "Парфюмерия и косметика", "Косметика"),
        rule("Сбер", "Товары для дома", "Строительные"),
        rule("Сбер", "Кино и театр", "Театры и кино"),
        rule("Сбер", "Связь, Интернет и ТВ", "Связь, интернет и ТВ"),
        rule("Т-Банк", "Авиабилеты в Т-Банк Путешествиях", "Авиабилеты.Т-Банк"),
        rule("Т-Банк", "Топливо в Городе", "Топливо в Городе"),
        rule("Т-Банк", "Шопинг в Городе", "Шоппинг Тинькофф"),
        rule("Т-Банк", "Ж/д билеты", "ЖД"),
        rule("Яндекс", "Яндекс Лавка", "Лавка"),
        rule("Яндекс", "Яндекс Заправки", "Яндекс.Заправки"),
        rule("Яндекс", "Свои Плюсы в S7", "Свои Плюсы в S7"),
        rule("Яндекс", "Кинопоиск", "Кинопоиск: билеты"),
        rule("Яндекс", "ОСАГО", "ОСАГО"),
        rule("ВТБ", "Wildberries", "Wildberries"),
        rule("ВТБ", "Магнит в ВТБ Онлайн", "Магнит в ВТБ Онлайн"),
        rule("ВТБ", "Авито Путешествия", "Авито Путешествия"),
        rule("ВТБ", "FIT SERVICE", "FIT SERVICE"),
        rule("ВТБ", "ВТБ Афиша", "ВТБ Афиша"),
        rule("ВТБ|Озон", "Искусство", "Искусство"),
        rule("ВТБ|Озон", "МЕДСИ", "МЕДСИ"),
        rule("ВТБ|Озон", "Дикси Доставка", "Дикси Доставка"),
        rule("Озон", "Авиабилеты", "Авиабилеты"),
        rule("Озон", "Дом и ремонт", "Строительные"),
        rule("Озон", "СберЗдоровье Анализы", "СберЗдоровье: анализы"),
        rule("Озон", "Туту Отели", "Туту: отели"),
    )

    private fun bankName(value: String): String = when (normalized(value).replace(Regex("[ .-]"), "")) {
        "сбер", "сбербанк" -> "Сбер"
        "тбанк", "тинькофф", "тинькоффбанк", "tbank", "tinkoff" -> "Т-Банк"
        "яндекс", "яндексбанк", "yandex" -> "Яндекс"
        "втб", "банквтб", "vtb" -> "ВТБ"
        "озон", "ozon", "озонбанк", "ozonбанк", "ozonbank" -> "Озон"
        else -> value
    }

    /** One-time additive rollout for existing installations and old backups, keeping all IDs/data. */
    fun install(original: State): State {
        if (original.dictionaryRevision >= REVISION) return original
        var state = original
        original.banks.forEach { bank ->
            rules.filter { bankName(bank.name) in it.banks }.forEach { rule ->
                val ids = rule.targets.map { name ->
                    state.categories.find { normalized(it.name) == normalized(name) }?.id ?: Category(name = name).also {
                        state = state.copy(categories = state.categories + it)
                    }.id
                }
                // This approval replaces this exact bank/source rule, including old self-mappings.
                state = state.copy(mappings = state.mappings.filterNot {
                    it.bankId == bank.id && normalized(it.source) == normalized(rule.source)
                } + Mapping(rule.source, ids, bank.id))
            }
        }
        return state.copy(dictionaryRevision = REVISION).validate()
    }
}
