package ru.nata.cashback.core

/** Text extraction. Rows are available unless an explicit lock/unavailability marker is present. */
object OcrParser {
    private val rate = Regex("(?iu)(до\\s*)?(\\d+(?:[.,]\\d+)?)\\s*%")
    /** Read an explicit selection allowance, never infer it from offer count or percentages. */
    fun selectionLimit(text: String): Int? {
        val flat = text.lowercase().replace(Regex("\\s+"), " ")
        val patterns = listOf(
            "(?:выберите|выбрать|выбирайте|доступно для выбора)\\s+(?:до\\s+)?(\\d{1,2})(?!\\d)\\s+категор",
            "выберите\\s+(\\d{1,2})\\s+из\\s+\\d+\\s+категор",
            "какие\\s+(\\d{1,2})\\s+категор[\\p{L}]*\\s+выбираете",
            "выбрано\\s*:?\\s*(?:\\d+\\s*)?(?:из|/)\\s*(\\d{1,2})(?!\\d)",
            "лимит(?:\\s+(?:мест|категорий))?\\s*[:—-]?\\s*(\\d{1,2})(?!\\d)",
            "(?<!\\d)(\\d{1,2})(?!\\d)\\s+категори[йияю]+\\s+на выбор",
        )
        val limits = patterns.flatMap { Regex(it).findAll(flat).map { match -> match.groupValues[1].toInt() }.toList() }.distinct()
        return limits.singleOrNull()
    }

    private fun meaningfulName(value: String): Boolean = value.count { it.isLetter() } >= 2 &&
        !Regex("\\d{1,2}:\\d{2}|(?iu)^(выбрано|подтвердить|выберите категории|из)$").containsMatchIn(value.trim())

    fun parse(screenshot: OcrScreenshot, bankId: String, target: String, state: State): List<Offer> {
        val cards = screenshot.cards.mapNotNull { card -> parseCard(card, bankId, target, state) }
        return if (screenshot.cards.isNotEmpty()) cards.distinctBy { it.fingerprint() } else parse(screenshot.text, bankId, target, state)
    }

    private fun isDiscount(value: String): Boolean = Regex("(?imu)^\\s*(?:[−–-]?\\s*\\d+(?:[.,]\\d+)?\\s*%\\s*)?скидк|скидка на доставку").containsMatchIn(value)

    private fun parseCard(card: OcrCardText, bankId: String, target: String, state: State): Offer? {
        val lines = card.headline.lines().map { it.replace(Regex("[®©™].*"), "").trim() }.filter { it.isNotBlank() }
        val index = lines.indexOfFirst { rate.containsMatchIn(it) }
        if (index < 0) return null
        val match = rate.find(lines[index])!!
        if (lines[index].take(match.range.first).trimEnd().lastOrNull() in listOf('-', '−', '–') ||
            isDiscount(card.detail)) return null
        val remainder = lines[index].replaceRange(match.range, "").trim(' ', '-', '—', ':', '|')
        val candidates = (listOf(remainder) + lines.drop(index + 1)).dropWhile { !meaningfulName(it) }
        val title = candidates.takeWhile { meaningfulName(it) &&
            !Regex("(?iu)^(на покупки|от \\d|с альфа|с подпис|дополняет|забрать)").containsMatchIn(it)
        }.take(2).joinToString(" ").trim()
        if (!meaningfulName(title)) return null
        val full = card.detail
        val conditions = full.lines().map { it.replace(Regex("[®©™].*"), "").trim() }.filter {
            Regex("(?iu)на покупки|от \\d|дополняет|альфа[- ]?смарт|premium|подписк|при оплате|оплата |покупки |билет|к[эе]шб[эе]к до|кроме |сайт|клиник").containsMatchIn(it) &&
                !rate.containsMatchIn(it)
        }.joinToString("\n")
        val rows = parse("$title ${match.value}", bankId, target, state)
        return rows.singleOrNull()?.let { offer -> offer.copy(
            conditions = listOf(offer.conditions, conditions).filter { it.isNotBlank() }.joinToString("\n"),
            requiresSubscription = offer.requiresSubscription || Regex("(?iu)альфа[- ]?смарт|premium|подписк").containsMatchIn(full),
            availability = if (Regex("(?iu)🔒|🔐|недоступн|заблокирован").containsMatchIn(full)) Availability.BLOCKED else offer.availability,
        ) }
    }

    fun parse(text: String, bankId: String, target: String, state: State): List<Offer> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        val rows = mutableListOf<Offer>()
        lines.forEachIndexed { i, line ->
            val match = rate.find(line) ?: return@forEachIndexed
            if (line.take(match.range.first).trimEnd().lastOrNull() in listOf('-', '−', '–') || isDiscount(line)) return@forEachIndexed
            val locked = Regex("(?iu)🔒|🔐|заблокирован[\\p{L}]*|недоступн[\\p{L}]*|замок").containsMatchIn(line)
            var name = line.replaceRange(match.range, "").replace(Regex("(?iu)🔒|🔐|заблокирован[\\p{L}]*|недоступн[\\p{L}]*|замок"), "").trim(' ', '—', '–', '-', ':')
            if (locked && name.isBlank()) return@forEachIndexed
            if (!meaningfulName(name)) {
                name = listOfNotNull(lines.getOrNull(i + 1), lines.getOrNull(i - 1))
                    .firstOrNull { !rate.containsMatchIn(it) && meaningfulName(it) }.orEmpty()
            }
            if (!meaningfulName(name)) return@forEachIndexed
            val upTo = match.groupValues[1].isNotBlank()
            // Exact known mappings are ready to use; unknown names stay editable in review.
            val categories = Matching.categories(state, bankId, name)
            val restricted = categories.isEmpty() || Regex("(?iu)магазин|на кассе|через|при оплате").containsMatchIn(name)
            rows += Offer(bankId = bankId, month = target, name = name, categoryIds = categories,
                percent = if (upTo) null else Percent.parse(match.groupValues[2]),
                conditions = if (upTo) "Исходный текст: $line" else "",
                included = true, restricted = restricted, coverageConfirmed = categories.isNotEmpty(),
                availability = if (locked) Availability.BLOCKED else Availability.AVAILABLE,
                upTo = upTo, requiresSubscription = Regex("(?iu)premium|премьер|подписк|пакет").containsMatchIn(line))
        }
        return rows.distinctBy { it.fingerprint() }
    }
}
