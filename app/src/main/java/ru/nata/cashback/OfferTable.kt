package ru.nata.cashback

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.nata.cashback.core.*
import ru.nata.cashback.core.State

@Composable internal fun OfferTable(state: State, offers: List<Offer>, onChange: (String, (Offer) -> Offer) -> Unit,
    onDelete: (String) -> Unit, onCategory: (String, (String) -> Unit) -> Unit, screenshotActivation: Boolean = false, autoCategoryNames: Boolean = false) {
    var categoriesFor by remember { mutableStateOf<String?>(null) }
    var detailsFor by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        offers.forEach { offer -> key(offer.id) {
            var name by rememberSaveable(offer.id) { mutableStateOf(offer.name) }
            var percent by rememberSaveable(offer.id) { mutableStateOf(offer.percent?.value.orEmpty()) }
            val locked = offer.availability == Availability.BLOCKED
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(name, onValueChange = { text ->
                            name = text
                            onChange(offer.id) { original ->
                                val wasAutomatic = original.categoryIds == Matching.categories(state, original.bankId, original.name)
                                val ids = if (!original.coverageConfirmed || wasAutomatic) Matching.categories(state, original.bankId, text) else original.categoryIds
                                original.copy(name = text, categoryIds = ids, coverageConfirmed = ids.isNotEmpty())
                            }
                        }, label = { Text("Категория в банке") }, modifier = Modifier.weight(1f), maxLines = 3)
                        OutlinedTextField(percent, onValueChange = { text ->
                            percent = text
                            onChange(offer.id) { it.copy(percent = Percent.parse(text), exactPercentConfirmed = if (it.upTo) false else it.exactPercentConfirmed) }
                        }, label = { Text("Процент") }, modifier = Modifier.width(96.dp), singleLine = true,
                            suffix = { Text("%") }, isError = Percent.parse(percent) == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    }
                    OutlinedButton(onClick = { categoriesFor = offer.id }, modifier = Modifier.fillMaxWidth()) {
                        val names = offer.categoryIds.mapNotNull { id -> state.categories.find { it.id == id }?.name }
                        if (names.isNotEmpty()) { CategorySymbol(names.singleOrNull().orEmpty(), Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
                        Text(names.joinToString("; ").ifBlank { if (screenshotActivation || autoCategoryNames) "Категория: ${offer.name.ifBlank { "введите название" }}" else "Выбрать мою категорию" })
                    }
                    if (autoCategoryNames && offer.categoryIds.isEmpty() && offer.name.isNotBlank()) {
                        Text("Синоним не найден. При сохранении будет отдельная категория «${offer.name}».",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(Modifier.fillMaxWidth().clickable {
                        onChange(offer.id) { it.copy(availability = if (locked) Availability.AVAILABLE else Availability.BLOCKED) }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(locked, onCheckedChange = { checked -> onChange(offer.id) {
                            it.copy(availability = if (checked) Availability.BLOCKED else Availability.AVAILABLE)
                        } })
                        Icon(if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (locked) "Есть замок — недоступно" else "Есть замок", Modifier.weight(1f))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!screenshotActivation) Checkbox(offer.included, enabled = !locked, onCheckedChange = { checked -> onChange(offer.id) { it.copy(included = checked) } })
                        Text(if (screenshotActivation) "Со скриншота выбранных кэшбэков" else "Учитывать в подборе", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = { detailsFor = offer.id }) { Icon(Icons.Outlined.Tune, "Дополнительные условия: ${offer.name}") }
                        IconButton(onClick = { onDelete(offer.id) }) { Icon(Icons.Outlined.DeleteOutline, "Удалить строку: ${offer.name}") }
                    }
                    val reason = offer.incompleteReason(offer.month).takeUnless { (screenshotActivation || (autoCategoryNames && offer.name.isNotBlank())) && (offer.categoryIds.isEmpty() || !offer.coverageConfirmed) && it == "Выберите категорию приложения для этой строки" }
                    if (reason != null) Text(reason, style = MaterialTheme.typography.bodySmall,
                        color = if (locked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                    if (offer.conditions.isNotBlank()) Text(offer.conditions, style = MaterialTheme.typography.bodySmall)
                }
            }
        } }
    }
    offers.find { it.id == categoriesFor }?.let { offer ->
        CategoryPicker(state, offer.categoryIds, onDismiss = { categoriesFor = null }, onAdd = onCategory) { ids ->
            onChange(offer.id) { it.copy(categoryIds = ids, coverageConfirmed = true) }; categoriesFor = null
        }
    }
    offers.find { it.id == detailsFor }?.let { offer ->
        OfferDetails(offer, onDismiss = { detailsFor = null }, onSave = { updated ->
            onChange(offer.id) { updated }; detailsFor = null
        })
    }
}

@Composable private fun CategoryPicker(state: State, current: List<String>, onDismiss: () -> Unit,
    onAdd: (String, (String) -> Unit) -> Unit, onConfirm: (List<String>) -> Unit) {
    var ids by remember { mutableStateOf(current.toSet()) }
    var adding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Моя категория") }, text = {
        Column {
            Text("Выберите, к какой категории приложения относится эта строка банка.")
            OutlinedTextField(query, { query = it }, label = { Text("Найти категорию") }, singleLine = true)
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                state.categories.filter { (!it.archived || it.id in ids) && it.name.contains(query, ignoreCase = true) }
                    .sortedWith { a, b -> russianCollator.compare(a.name, b.name) }.forEach { category ->
                    Row(Modifier.fillMaxWidth().clickable { ids = if (category.id in ids) ids - category.id else ids + category.id }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(category.id in ids, { ids = if (it) ids + category.id else ids - category.id }); CategoryLabel(category.name, Modifier.weight(1f))
                    }
                }
            }
            TextButton(onClick = { adding = true }) { Text("+ Добавить категорию") }
        }
    }, confirmButton = { TextButton(enabled = ids.isNotEmpty(), onClick = { onConfirm(ids.toList()) }) { Text("Выбрать") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
    if (adding) NameDialog("Новая категория", state.categories.map { it.name }, onDismiss = { adding = false }) { name ->
        onAdd(name) { ids = ids + it }; adding = false
    }
}

@Composable private fun OfferDetails(offer: Offer, onDismiss: () -> Unit, onSave: (Offer) -> Unit) {
    var conditions by remember { mutableStateOf(offer.conditions) }
    var from by remember { mutableStateOf(offer.validFrom.orEmpty()) }
    var to by remember { mutableStateOf(offer.validTo.orEmpty()) }
    var restricted by remember { mutableStateOf(offer.restricted) }
    var upTo by remember { mutableStateOf(offer.upTo) }
    var exact by remember { mutableStateOf(offer.exactPercentConfirmed) }
    var subscription by remember { mutableStateOf(offer.requiresSubscription) }
    val validDates = runCatching {
        if (from.isNotBlank()) java.time.LocalDate.parse(from)
        if (to.isNotBlank()) java.time.LocalDate.parse(to)
        require(from.isBlank() || to.isBlank() || from <= to)
    }.isSuccess
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Дополнительные условия") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(offer.name.ifBlank { "Новое предложение" }, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(conditions, { conditions = it }, label = { Text("Исходные условия / MCC") })
            OutlinedTextField(from, { from = it }, label = { Text("Начало срока: ГГГГ-ММ-ДД") }, singleLine = true, isError = !validDates)
            OutlinedTextField(to, { to = it }, label = { Text("Конец срока: ГГГГ-ММ-ДД") }, singleLine = true, isError = !validDates)
            Text("Без известного полного срока активируется только выбранный месяц. Полный срок закрепляет набор во всех его месяцах.", style = MaterialTheme.typography.bodySmall)
            CheckLine(restricted, { restricted = it }, "Магазин или ограниченный способ покупки/оплаты")
            CheckLine(upTo, { upTo = it; if (it) exact = false }, "Исходное предложение «до N%»")
            if (upTo) CheckLine(exact, { exact = it }, "Конкретный применимый процент проверен и введён")
            CheckLine(subscription, { subscription = it }, "Требуется подписка или пакет")
        }
    }, confirmButton = { TextButton(enabled = validDates, onClick = {
        onSave(offer.copy(conditions = conditions, validFrom = from.takeIf { it.isNotBlank() }, validTo = to.takeIf { it.isNotBlank() },
            restricted = restricted,
            upTo = upTo, exactPercentConfirmed = exact, requiresSubscription = subscription))
    }) { Text("Сохранить условия") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}
@Composable private fun CheckLine(value: Boolean, onChange: (Boolean) -> Unit, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(value, onChange); Text(label, Modifier.weight(1f)) }
}
