package ru.nata.cashback.core

import kotlin.test.*
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.random.Random
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

class CoreTest {
    private val target = "2026-12"
    private fun rate(p: String) = Percent.parse(p)!!
    private fun fixture(): State = State(banks = listOf(Bank("a", "А"), Bank("b", "Б")), categories = listOf(Category("food", "Продукты"), Category("health", "Аптеки"), Category("cafe", "Кафе")),
        months = listOf(MonthBank("a", target, 1), MonthBank("b", target, 1)))
    private fun offer(id: String, bank: String, cats: List<String>, p: String, name: String = id) = Offer(id = id, bankId = bank, month = target, name = name,
        categoryIds = cats, percent = rate(p), coverageConfirmed = true, availability = Availability.AVAILABLE)
    @Test fun `defaults preserve original categories and append approved service categories`() {
        val s = Defaults.create()
        assertEquals(Defaults.categoryNames, s.categories.take(46).map { it.name })
        assertEquals(63, s.categories.size); assertEquals(8, s.banks.size); assertTrue(s.offers.isEmpty()); assertTrue(s.active.isEmpty())
        assertEquals(listOf("Райф", "МКБ", "Альфа", "ВТБ", "Озон", "Сбер", "Т-Банк", "Яндекс"), s.orderedBanks().map { it.name })
    }
    @Test fun `decimal percent accepts separators without rounding and rejects invalid input`() {
        assertEquals(rate("1.50"), rate("1,5")); assertEquals("0", rate("0").value); assertEquals("100", rate("100,000").value)
        assertEquals("1.23456789123456789", rate("1,23456789123456789").value)
        listOf("", "-1", "100.01", "abc", "1%", "1e2", "NaN", "1,2.3").forEach { assertNull(Percent.parse(it), it) }
    }
    @Test fun `joint optimizer chooses coverage before highest single percent`() {
        val s = fixture().copy(offers = listOf(offer("a-food", "a", listOf("food"), "10"), offer("a-health", "a", listOf("health"), "5"), offer("b-food", "b", listOf("food"), "7")))
        val r = Optimizer.solve(s, target)
        assertEquals(setOf("a-health", "b-food"), r.offerIds); assertTrue(r.provenOptimal)
        assertEquals(2, r.score.coverage); assertEquals(BigDecimal("12"), r.score.bestPercentSum)
    }
    @Test fun `composite offer occupies one slot and sum uses only category maxima`() {
        val s = fixture().copy(offers = listOf(offer("combo", "a", listOf("food", "health"), "4.5"), offer("food", "a", listOf("food"), "20"), offer("b", "b", listOf("food"), "7")))
        val r = Optimizer.solve(s, target)
        assertEquals(setOf("combo", "b"), r.offerIds); assertEquals(BigDecimal("11.5"), r.score.bestPercentSum)
    }
    @Test fun `best sum breaks equal coverage ties and remaining repeats fill with highest percent`() {
        val s = fixture().copy(months = listOf(MonthBank("a", target, 2), MonthBank("b", target, 1)), offers = listOf(
            offer("x", "a", listOf("food"), "9"), offer("y", "a", listOf("health"), "5"), offer("z", "a", listOf("food"), "3"),
            offer("b1", "b", listOf("food"), "8"), offer("b2", "b", listOf("food"), "2")))
        assertEquals(setOf("x", "y", "b1"), Optimizer.solve(s, target).offerIds)
    }
    @Test fun `active snapshots are pinned immutable and free places can be filled`() {
        val original = fixture().copy(months = listOf(MonthBank("a", target, 3)), offers = listOf(
            offer("one", "a", listOf("food"), "2"), offer("two", "a", listOf("health"), "3"), offer("three", "a", listOf("cafe"), "4")))
        val s = Operations.activate(original, "a", target, setOf("one", "two"), true)
        val edited = s.copy(offers = s.offers.map { it.copy(percent = rate("99"), categoryIds = listOf("cafe"), included = false) },
            categories = s.categories.map { it.copy(name = "Изменено ${it.id}") })
        assertEquals(s.active, edited.active)
        assertEquals(setOf("three"), Optimizer.solve(s, target).offerIds)
        assertEquals(s.active, Optimizer.solve(edited, target).pinned)
        assertEquals(2, edited.summary(target).size)
        assertFails { Operations.activate(original, "a", target, setOf("one"), false) }
        assertEquals(2, Operations.activate(s, "a", target, setOf("one"), true).active.size)
        assertFails { Operations.activate(edited, "a", target, setOf("one"), true) }
    }
    @Test fun `filters availability up-to subscriptions dates and explicit include are enforced`() {
        val base = offer("good", "a", listOf("food"), "1")
        val excluded = base.copy(id = "excluded", included = false)
        val locked = base.copy(id = "locked", availability = Availability.BLOCKED)
        val unknown = base.copy(id = "unknown", percent = null)
        val upTo = base.copy(id = "upto", upTo = true)
        val subscription = base.copy(id = "sub", requiresSubscription = true)
        val expired = base.copy(id = "expired", validTo = "2026-11-30")
        val s = fixture().copy(offers = listOf(excluded, locked, unknown, upTo, subscription, expired))
        assertTrue(Optimizer.solve(s, target).offerIds.isEmpty())
        assertEquals(setOf("sub"), Optimizer.solve(s, target, setOf("sub")).offerIds)
        assertTrue(Optimizer.solve(s, target).offerIds.isEmpty(), "Subscription consent cannot survive a solve")
        assertEquals(setOf("excluded"), Optimizer.solve(s.copy(offers = listOf(excluded.copy(included = true))), target).offerIds)
        assertEquals(setOf("upto"), Optimizer.solve(s.copy(offers = listOf(upTo.copy(exactPercentConfirmed = true))), target).offerIds)
        assertEquals(Availability.BLOCKED, Operations.saveOffer(fixture(), locked).offers.single().availability)
    }
    @Test fun `empty places are explained and limits cannot be exceeded during confirmation`() {
        val s = fixture().copy(months = listOf(MonthBank("a", target, 3)), offers = listOf(offer("only", "a", listOf("food"), "0")))
        val r = Optimizer.solve(s, target); assertEquals(setOf("only"), r.offerIds); assertTrue(r.notes.getValue("a").contains("2"))
        assertFails { Operations.activate(s.withConfig(MonthBank("a", target, 0)), "a", target, setOf("only"), true) }
    }
    @Test fun `bank scoped and global mappings do not transfer rates and preserve special categories`() {
        val s = Defaults.create(); val t = s.banks.single { it.name == "Т-Банк" }.id; val other = s.banks.first().id
        assertEquals("Вкусвилл.Тинькофф", s.categories.single { it.id in Matching.categories(s, t, "Супермаркеты в Городе") }.name)
        assertTrue(Matching.categories(s, other, "Супермаркеты в Городе").isEmpty())
        assertEquals(1, Matching.categories(s, t, "Все покупки").size)
        assertFalse(Matching.defaultIncluded(s, t, "DNS", false)); assertFalse(Matching.defaultIncluded(s, t, "Новый магазин", false))
        assertFalse(Matching.defaultIncluded(s, t, "Вкусвилл.Тинькофф", false))
        assertFalse(Matching.defaultIncluded(s, t, "Яндекс.Заправки", false))
        listOf("Яндекс.Такси", "Яндекс.Еда", "Яндекс.Лавка", "Супермаркеты в Городе").forEach { assertTrue(Matching.defaultIncluded(s, t, it, true)) }
        val o = Offer(bankId = t, month = target, name = "Общее имя", categoryIds = listOf(s.categories.first().id), percent = rate("55"), coverageConfirmed = true)
        assertEquals(o.categoryIds, Matching.categories(Matching.remember(s, o), other, o.name))
    }
    @Test fun `quarter propagates as active but raif without dates never inherits a quarter`() {
        val o = offer("q", "a", listOf("food"), "5").copy(month = "2026-10", validFrom = "2026-10-01", validTo = "2026-12-31")
        val s = fixture().copy(offers = listOf(o), months = listOf(MonthBank("a", "2026-10", 1)))
        val activated = Operations.activate(s, "a", "2026-10", setOf(o.id), true)
        listOf("2026-10", "2026-11", "2026-12").forEach { assertEquals(1, activated.activeIn(it).size) }
        assertTrue(activated.activeIn("2027-01").isEmpty())
        assertFails { Operations.copyActive(activated, "a", "2026-12", true, true) }
        val unknown = Operations.activate(fixture().copy(offers = listOf(offer("r", "a", listOf("food"), "2"))), "a", target, setOf("r"), true)
        assertTrue(unknown.activeIn("2027-01").isEmpty())
    }
    @Test fun `December copying needs replacement confirmation preserves source other banks and terms`() {
        val s = Operations.activate(fixture().copy(offers = listOf(offer("x", "a", listOf("food"), "1"), offer("y", "b", listOf("health"), "2"))), "a", target, setOf("x"), true)
        val next = Operations.copyActive(s, "a", target, true, false)
        assertEquals(s.activeIn(target), next.activeIn(target)); assertEquals("2027-01", next.active.last().month)
        assertFails { Operations.copyActive(s, "a", target, false, false) }
        assertFails { Operations.copyActive(next, "a", target, true, false) }
        val replaced = Operations.copyActive(next, "a", target, true, true)
        assertEquals(1, replaced.activeIn("2027-01").size); assertEquals(next.activeIn(target), replaced.activeIn(target))
    }
    @Test fun `cleanup at exact six month boundary retains dictionaries future and valid quarter`() {
        val s = fixture().copy(offers = listOf(offer("old", "a", listOf("food"), "2").copy(month = "2026-01"), offer("future", "a", listOf("health"), "3")))
        assertEquals(2, Operations.cleanup(s, LocalDate.parse("2026-07-31")).offers.size)
        val cleaned = Operations.cleanup(s, LocalDate.parse("2026-08-01"))
        assertEquals(listOf("future"), cleaned.offers.map { it.id }); assertEquals(s.categories, cleaned.categories); assertEquals(s.banks, cleaned.banks)
        assertTrue(Operations.cleanup(s, LocalDate.parse("2028-08-01")).offers.isEmpty())
    }
    @Test fun `CSV roundtrip preserves every entity Unicode decimals multiline formula text and exclusions`() {
        val o = offer("x", "a", listOf("food", "health"), "2,123456789").copy(name = "=HYPERLINK(\"русский, текст\")", conditions = "'строка\r\nвторая, \"кавычки\"", included = false)
        val s = Operations.activate(fixture().copy(offers = listOf(o)), "a", target, setOf("x"), true).copy(context = InputContext("a", target, true))
        val csv = Backup.export(s); assertTrue(csv.contains("'=HYPERLINK"))
        assertEquals(s, Backup.parse(csv)); assertEquals(csv, Backup.export(Backup.parse(csv)))
        assertEquals(s, stateJson.decodeFromString<State>(stateJson.encodeToString(s)))
        listOf(csv.dropLast(100), csv.replace("2.123456789", "99"), csv + "garbage", csv.replace("\"bank\"", "\"alien\""), "broken").forEach { assertFails { Backup.parse(it) } }
    }
    @Test fun `OCR defaults to available and retains locked rows without guessing up-to rates`() {
        val s = Defaults.create(); val b = s.banks.first().id
        val parsed = OcrParser.parse("Аптеки 5,5%\nСупермаркеты до 10%\nНедоступно 99%\n🔒 Оптика 20%", b, target, s)
        assertEquals(3, parsed.size); assertEquals(rate("5.5"), parsed.first().percent); assertNull(parsed[1].percent)
        assertTrue(parsed[1].upTo); assertEquals(Availability.AVAILABLE, parsed.first().availability)
        assertTrue(parsed.first().coverageConfirmed); assertEquals(Availability.BLOCKED, parsed.last().availability)
        val upper = OcrParser.parse("Аптеки ДО 20%", b, target, s).single()
        assertTrue(upper.upTo); assertNull(upper.percent)
        assertEquals(setOf(parsed.first().id), Optimizer.solve(s.copy(offers = parsed).withConfig(MonthBank(b, target, 1)), target).offerIds)
        val corrected = parsed.first().copy(name = "Исправлено", percent = rate("2.25"), coverageConfirmed = true, availability = Availability.AVAILABLE)
        assertNull(corrected.incompleteReason(target)); assertEquals("Исправлено", Operations.saveOffer(s, corrected).offers.single().name)
    }
    @Test fun `broken references duplicate ids reversed terms and active limit conflicts are rejected`() {
        val s = fixture()
        assertFails { s.copy(offers = listOf(offer("bad", "missing", listOf("food"), "5"))).validate() }
        assertFails { s.copy(offers = listOf(offer("bad", "a", listOf("missing"), "5"))).validate() }
        assertFails { s.copy(banks = s.banks + s.banks.first()).validate() }
        assertFails { s.copy(offers = listOf(offer("bad", "a", listOf("food"), "5").copy(validFrom = "2027-01-01", validTo = "2026-01-01"))).validate() }
        val active = Operations.activate(s.copy(offers = listOf(offer("good", "a", listOf("food"), "5"))), "a", target, setOf("good"), true)
        assertFails { active.withConfig(MonthBank("a", target, 0)).validate() }
    }
    @Test fun `exact solver agrees with independent exhaustive subset enumeration on 80 small random problems`() {
        val random = Random(537)
        repeat(80) {
            val banks = (0..2).map { Bank("b$it", "Банк $it") }; val cats = (0..4).map { Category("c$it", "Категория $it") }
            val configs = banks.map { MonthBank(it.id, target, random.nextInt(1, 3)) }
            val offers = banks.flatMap { b -> (0..2).map { i -> offer("${b.id}-$i", b.id, cats.shuffled(random).take(random.nextInt(1, 3)).map { it.id }, random.nextInt(0, 16).toString()) } }
            val s = State(banks = banks, categories = cats, months = configs, offers = offers)
            var exhaustive = Score(-1, BigDecimal.ZERO, BigDecimal.ZERO)
            for (mask in 0 until (1 shl offers.size)) {
                val selection = offers.filterIndexed { idx, _ -> mask and (1 shl idx) != 0 }
                if (configs.any { c -> selection.count { it.bankId == c.bankId } > c.limit!! }) continue
                val score = Optimizer.score(emptyList(), selection)
                if (score > exhaustive) exhaustive = score
            }
            val result = Optimizer.solve(s, target, nodeBudget = Long.MAX_VALUE)
            assertTrue(result.provenOptimal); assertEquals(0, result.score.compareTo(exhaustive))
        }
    }
    @Test fun `realistic eight bank workload is bounded feasible and honest about proof`() {
        val random = Random(904); val base = Defaults.create()
        val offers = base.banks.flatMap { b -> (0..6).map { i -> offer("${b.id}-$i", b.id, base.categories.shuffled(random).take(if (i == 0) 2 else 1).map { it.id }, random.nextInt(1, 16).toString()) } }
        val s = base.copy(offers = offers, months = base.banks.mapIndexed { i, b -> MonthBank(b.id, target, 3 + i % 3) })
        val start = System.nanoTime(); val result = Optimizer.solve(s, target)
        val elapsed = (System.nanoTime() - start) / 1_000_000
        println("8 banks x 7 offers: ${elapsed}ms, nodes=${result.visitedNodes}, proven=${result.provenOptimal}, coverage=${result.score.coverage}")
        assertTrue(result.visitedNodes <= 200_000)
        s.months.forEach { c -> assertEquals(c.limit, offers.count { it.id in result.offerIds && it.bankId == c.bankId }) }
        val limited = Optimizer.solve(s, target, nodeBudget = 1)
        assertFalse(limited.provenOptimal)
    }
}
