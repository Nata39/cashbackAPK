package ru.nata.cashback.core

import java.time.LocalDate
import java.time.YearMonth

enum class CategoryIcon {
    FUEL, PHARMACY, SERVICES, CARD, GROCERIES, BUS, ENTERTAINMENT, HOME, BOOK, BEAUTY, MEDICAL, CLOTHING, RESTAURANT, SALON, SPORTS, TAXI, ELECTRONICS, FITNESS, FASTFOOD, ART, CAR, TRAIN, CHILDREN, PETS, FLOWERS, CAMERA, SHOPPING, UTILITIES, EDUCATION, THEATER, JEWELRY, GIFT, CATEGORY
}

data class WidgetBank(val name: String, val percent: Percent, val best: Boolean)
data class WidgetLine(val categoryId: String, val categoryName: String, val icon: CategoryIcon, val banks: List<WidgetBank>) {
    val text: String get() = "$categoryName — " + banks.joinToString(" · ") { "${it.name} ${it.percent.value.replace('.', ',')}%" }
}
data class WidgetSummary(val month: String, val lines: List<WidgetLine>)

/** A read-only view of the calendar month. Never substitute drafts or a previous month. */
fun State.widgetSummary(today: LocalDate): WidgetSummary {
    val target = YearMonth.from(today).toString()
    val lines = summary(target).map { row ->
        val maximum = row.entries.maxOf { it.percent.decimal }
        WidgetLine(row.category.id, compactWidgetText(row.category.name), categoryIcon(row.category.name),
            row.entries.distinctBy { it.bankId to it.percent.value }.map {
                WidgetBank(compactWidgetText(it.bankName), it.percent, it.percent.decimal.compareTo(maximum) == 0)
            })
    }
    return WidgetSummary(target, lines)
}

private fun compactWidgetText(value: String): String = value.trim().replace(Regex("\\s+"), " ")

fun categoryIcon(name: String): CategoryIcon = when (normalized(name)) {
    "азс", "яндекс.заправки" -> CategoryIcon.FUEL
    "аптеки", "еаптека" -> CategoryIcon.PHARMACY
    "бытовые услуги", "химчистка" -> CategoryIcon.SERVICES
    "все остальное", "все покупки", "все остальные покупки" -> CategoryIcon.CARD
    "супермаркеты", "вкусвилл.тинькофф", "вкусвилл.т-банк", "вкусвилл т-банк", "лавка", "яндекс.лавка" -> CategoryIcon.GROCERIES
    "городской транспорт" -> CategoryIcon.BUS
    "развлечения" -> CategoryIcon.ENTERTAINMENT
    "строительные", "строительные материалы", "мебель" -> CategoryIcon.HOME
    "книги" -> CategoryIcon.BOOK
    "красота", "косметика", "парфюмерия и косметика" -> CategoryIcon.BEAUTY
    "медицина", "медицинские услуги", "здоровье(клиники)", "здоровье", "оптика и ортопедия" -> CategoryIcon.MEDICAL
    "одежда и обувь" -> CategoryIcon.CLOTHING
    "рестораны", "кафе", "кафе и рестораны", "яндекс.еда" -> CategoryIcon.RESTAURANT
    "салоны красоты" -> CategoryIcon.SALON
    "спорттовары", "спортивные товары" -> CategoryIcon.SPORTS
    "такси", "яндекс.такси" -> CategoryIcon.TAXI
    "электроника", "dns", "цифровой контент" -> CategoryIcon.ELECTRONICS
    "фитнес" -> CategoryIcon.FITNESS
    "фастфуд" -> CategoryIcon.FASTFOOD
    "хобби", "хобби и развлечения", "искусство", "выставки и музеи" -> CategoryIcon.ART
    "автоуслуги" -> CategoryIcon.CAR
    "жд", "ж/д билеты", "железнодорожные билеты" -> CategoryIcon.TRAIN
    "детские товары" -> CategoryIcon.CHILDREN
    "зоотовары", "ветклиники" -> CategoryIcon.PETS
    "цветы" -> CategoryIcon.FLOWERS
    "фото и видео" -> CategoryIcon.CAMERA
    "маркетплейсы", "шоппинг тинькофф" -> CategoryIcon.SHOPPING
    "жкх" -> CategoryIcon.UTILITIES
    "образование" -> CategoryIcon.EDUCATION
    "театры и кино", "концерты.тинькофф" -> CategoryIcon.THEATER
    "ювелирные изделия", "аксессуары" -> CategoryIcon.JEWELRY
    "сувениры" -> CategoryIcon.GIFT
    else -> CategoryIcon.CATEGORY
}
