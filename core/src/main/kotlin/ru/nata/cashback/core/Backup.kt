package ru.nata.cashback.core

import java.security.MessageDigest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

/** Versioned RFC4180 CSV. Typed payloads retain every field; readable columns are checked too.
 * SHA-256 footer detects partial files (including truncation on a valid record boundary). */
object Backup {
    private val header = listOf("type", "id", "bank_id", "month", "name", "percent", "data")
    private fun safe(s: String): String = if (s.startsWith("'") || s.trimStart().firstOrNull() in listOf('=', '+', '-', '@') || s.startsWith('\t') || s.startsWith('\r')) "'$s" else s
    private fun unsafe(s: String): String = if (s.startsWith("'")) s.drop(1) else s
    private fun line(cells: List<String>): String = cells.joinToString(",") { "\"${safe(it).replace("\"", "\"\"")}\"" } + "\r\n"
    private fun hash(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun records(s: State): List<List<String>> = buildList {
        add(header)
        add(listOf("meta", "1", "", "", "", "", stateJson.encodeToString(s.copy(banks = emptyList(), categories = emptyList(), mappings = emptyList(), offers = emptyList(), months = emptyList(), active = emptyList()))))
        s.banks.forEach { add(listOf("bank", it.id, "", "", it.name, "", stateJson.encodeToString(it))) }
        s.categories.forEach { add(listOf("category", it.id, "", "", it.name, "", stateJson.encodeToString(it))) }
        s.mappings.forEachIndexed { i, it -> add(listOf("mapping", i.toString(), it.bankId.orEmpty(), "", it.source, "", stateJson.encodeToString(it))) }
        s.months.forEachIndexed { i, it -> add(listOf("month", i.toString(), it.bankId, it.month, "", "", stateJson.encodeToString(it))) }
        s.offers.forEach { add(listOf("offer", it.id, it.bankId, it.month, it.name, it.percent?.value.orEmpty(), stateJson.encodeToString(it))) }
        s.active.forEach { add(listOf("active", it.id, it.bankId, it.month, it.name, it.percent.value, stateJson.encodeToString(it))) }
    }
    fun export(state: State): String {
        state.validate()
        val body = records(state).joinToString("") { line(it) }
        return "\uFEFF" + body + line(listOf("sha256", hash(body), "", "", "", "", ""))
    }
    fun parse(csv: String): State {
        require(csv.length <= 16_000_000) { "Файл слишком большой" }
        val rows = parseRows(csv.removePrefix("\uFEFF"))
        require(rows.size >= 3 && rows.first() == header && rows.all { it.size == 7 }) { "Неверная структура CSV" }
        val footer = rows.last()
        require(footer[0] == "sha256" && footer[1] == hash(rows.dropLast(1).joinToString("") { line(it) })) { "Нарушена целостность резервной копии" }
        val body = rows.drop(1).dropLast(1)
        require(body.count { it[0] == "meta" } == 1) { "Нет единственной версии схемы" }
        val meta = stateJson.decodeFromString<State>(body.single { it[0] == "meta" }[6])
        require(meta.banks.isEmpty() && meta.categories.isEmpty() && meta.mappings.isEmpty() && meta.months.isEmpty() && meta.offers.isEmpty() && meta.active.isEmpty())
        val result = meta.copy(
            banks = body.filter { it[0] == "bank" }.map { stateJson.decodeFromString<Bank>(it[6]) },
            categories = body.filter { it[0] == "category" }.map { stateJson.decodeFromString<Category>(it[6]) },
            mappings = body.filter { it[0] == "mapping" }.map { stateJson.decodeFromString<Mapping>(it[6]) },
            months = body.filter { it[0] == "month" }.map { stateJson.decodeFromString<MonthBank>(it[6]) },
            offers = body.filter { it[0] == "offer" }.map { stateJson.decodeFromString<Offer>(it[6]) },
            active = body.filter { it[0] == "active" }.map { stateJson.decodeFromString<Active>(it[6]) },
        ).validate()
        require(records(result) == rows.dropLast(1)) { "Неизвестные строки или несогласованные поля CSV" }
        return result
    }
    private fun parseRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val field = StringBuilder()
        var quoted = false; var closed = false; var i = 0
        fun cell() { row.add(unsafe(field.toString())); field.setLength(0); closed = false }
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ }
                    else { quoted = false; closed = true }
                } else field.append(c)
            } else when (c) {
                '"' -> { require(field.isEmpty() && !closed) { "Некорректные кавычки CSV" }; quoted = true }
                ',' -> cell()
                '\r', '\n' -> {
                    cell(); rows.add(row); row = mutableListOf()
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                }
                else -> { require(!closed) { "Текст после закрывающей кавычки" }; field.append(c) }
            }
            i++
        }
        require(!quoted) { "Незакрытые кавычки CSV" }
        if (field.isNotEmpty() || row.isNotEmpty() || closed) { cell(); rows.add(row) }
        return rows
    }
}
