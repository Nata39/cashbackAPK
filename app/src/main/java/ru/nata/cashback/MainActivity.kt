package ru.nata.cashback

import android.os.Bundle
import android.os.Build
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.nata.cashback.core.*
import ru.nata.cashback.core.State
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var widgetOpenRequest by mutableIntStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.action == ru.nata.cashback.widget.CashbackWidgetProvider.ACTION_OPEN_SUMMARY) widgetOpenRequest++
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF176B5B),
                secondary = Color(0xFF42675F), secondaryContainer = Color(0xFFD8ECE5),
                surfaceContainer = Color(0xFFEEF2ED), surfaceContainerHighest = Color(0xFFE1E9E1),
                background = Color(0xFFF5F7F4), surface = Color(0xFFFDFDF9))) {
                CashbackApp(openCurrentMonthRequest = widgetOpenRequest)
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ru.nata.cashback.widget.CashbackWidgetProvider.ACTION_OPEN_SUMMARY) widgetOpenRequest++
    }
}
private fun monthLabel(value: String): String = month(value).format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru")))

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun CashbackApp(vm: CashbackViewModel = viewModel(), openCurrentMonthRequest: Int = 0) {
    val state by vm.state.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val recommendation by vm.recommendation.collectAsStateWithLifecycle()
    val review by vm.ocrReview.collectAsStateWithLifecycle()
    val recognizedLimit by vm.ocrLimit.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var target by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var bankId by rememberSaveable { mutableStateOf<String?>(null) }
    var resultMode by rememberSaveable { mutableStateOf(false) }
    var showRecommendations by rememberSaveable { mutableStateOf(false) }
    var monthPicker by remember { mutableStateOf(false) }
    var solvePrompt by remember { mutableStateOf(false) }
    var copyPrompt by remember { mutableStateOf(false) }
    var reviewActivation by rememberSaveable { mutableStateOf(false) }
    var reviewConfirm by remember { mutableStateOf(false) }
    var importPrompt by remember { mutableStateOf(false) }
    var calendarMonth by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    LaunchedEffect(openCurrentMonthRequest) {
        if (openCurrentMonthRequest > 0) {
            target = YearMonth.now().toString(); tab = 0; bankId = null; showRecommendations = false
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && bankId != null) vm.recognize(uri, bankId!!, target, inferLimit = !reviewActivation)
    }
    fun openImage(activate: Boolean = false) {
        reviewActivation = activate
        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun openBank(id: String, result: Boolean = false) {
        bankId = id; resultMode = result
        vm.change { it.copy(context = InputContext(id, target, result)) }
    }
    fun prepare(m: String) { target = m; tab = 1; bankId = null; showRecommendations = false }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { it?.let(vm::export) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.import(uri) { bankId = null; showRecommendations = false; target = YearMonth.now().toString(); tab = 0 }
    }
    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(lifecycle, tab, target, bankId) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) {
            val now = YearMonth.now().toString()
            if (tab == 0 && bankId == null && target == calendarMonth) target = now
            calendarMonth = now
            vm.clean()
        } }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    BackHandler(bankId != null || showRecommendations) {
        if (bankId != null) bankId = null else showRecommendations = false
    }
    Scaffold(
        topBar = { TopAppBar(title = { Column {
            Text(if (bankId != null) state?.banks?.find { it.id == bankId }?.name.orEmpty() else if (showRecommendations) "Результат подбора" else listOf("Мой кэшбэк", "Подготовка", "История", "Настройки")[tab])
            if (tab < 3) Text(monthLabel(target), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        } }, navigationIcon = {
            if (bankId != null || showRecommendations) IconButton(onClick = { if (bankId != null) bankId = null else showRecommendations = false }) { Icon(Icons.Outlined.ArrowBack, "Назад") }
        }, actions = { if (tab < 3) IconButton(onClick = { monthPicker = true }) { Icon(Icons.Outlined.DateRange, "Выбрать месяц и год") } }) },
        bottomBar = { NavigationBar {
            val icons = listOf(Icons.Outlined.AccountBalanceWallet, Icons.Outlined.EditNote, Icons.Outlined.History, Icons.Outlined.Settings)
            listOf("Сводка", "Подготовка", "История", "Настройки").forEachIndexed { i, label ->
                NavigationBarItem(selected = tab == i, onClick = {
                    tab = i; bankId = null; showRecommendations = false
                    if (i == 1) state?.context?.month?.let { target = it }
                }, icon = { Icon(icons[i], label) }, label = { Text(label) })
            }
        } },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val s = state
            if (s == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else when {
                bankId != null -> BankScreen(s, bankId!!, target, resultMode,
                    onMode = { resultMode = it; vm.change { s0 -> s0.copy(context = InputContext(bankId, target, it)) } },
                    onImage = { activate -> openImage(activate) }, onCopy = { copyPrompt = true }, onFinish = { bankId = null }, vm = vm)
                showRecommendations && recommendation != null -> Recommendations(s, target, recommendation!!, onBank = { openBank(it, true) })
                tab == 0 -> Summary(s, target, onPrepare = { prepare(target) }, onNext = { prepare(nextMonth(YearMonth.now().toString())) })
                tab == 1 -> Preparation(s, target, onBank = { openBank(it) }, onSolve = { solvePrompt = true }, onResume = {
                    s.context.bankId?.let { openBank(it, s.context.resultMode) }
                })
                tab == 2 -> History(s, onMonth = { target = it; tab = 0 })
                else -> Settings(s, vm, onExport = { export.launch("cashback-${java.time.LocalDate.now()}.csv") }, onImport = { importPrompt = true })
            }
            if (busy) Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = .95f), modifier = Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(); Spacer(Modifier.height(16.dp)); Text("Обработка на устройстве…")
                }
            }
        }
    }
    if (monthPicker) MonthPicker(target, onDismiss = { monthPicker = false }) {
        target = it; bankId = null; showRecommendations = false; monthPicker = false; vm.clean()
    }
    error?.let { message -> AlertDialog(onDismissRequest = { vm.error.value = null }, title = { Text("Не удалось выполнить действие") },
        text = { Text(message) }, confirmButton = { TextButton(onClick = { vm.error.value = null }) { Text("Понятно") } }) }
    val s = state
    if (s != null && solvePrompt) {
        val conditional = s.offers.filter { it.month == target && it.included && it.requiresSubscription }
        val missing = s.orderedBanks().filter { s.config(it.id, target).limit == null || !s.config(it.id, target).draftFinished }
        SubscriptionPrompt("Подобрать категории", conditional, s,
            if (missing.isEmpty()) "Активные предложения сохранятся. Результат — рекомендация; выбор в банках подтверждается отдельно."
            else "Подготовка не завершена: ${missing.joinToString { it.name }}. Можно подобрать по имеющимся данным. Активные сохранятся.",
            onDismiss = { solvePrompt = false }) { subscriptions ->
            solvePrompt = false; showRecommendations = true; vm.solve(target, subscriptions)
        }
    }
    if (s != null && copyPrompt && bankId != null) AlertDialog(onDismissRequest = { copyPrompt = false },
        title = { Text("Скопировать кэшбек из предыдущего месяца?") },
        text = { Text("${s.banks.find { it.id == bankId }?.name}: ${monthLabel(month(target).minusMonths(1).toString())} → ${monthLabel(target)}. " +
            "Кэшбек будет скопирован сразу в активные открытого месяца. " +
            if (s.activeIn(target, bankId).isNotEmpty()) "Существующий активный набор этого банка в открытом месяце будет полностью заменён. Сроки не продлеваются."
            else "Сроки не продлеваются.") },
        confirmButton = { TextButton(onClick = {
            vm.copyPrevious(bankId!!, target) { resultMode = true }; copyPrompt = false
        }) { Text("Подтвердить копирование") } }, dismissButton = { TextButton(onClick = { copyPrompt = false }) { Text("Отмена") } })
    if (importPrompt) AlertDialog(onDismissRequest = { importPrompt = false }, title = { Text("Заменить все данные из CSV?") },
        text = { Text("Текущая база будет полностью заменена после проверки файла. Сначала сохраните резервную копию. Повреждённый файл оставит базу неизменной; к истории применяется срок хранения.") },
        confirmButton = { TextButton(onClick = { importPrompt = false; import.launch(arrayOf("text/*", "application/octet-stream")) }) { Text("Выбрать файл для замены") } },
        dismissButton = { TextButton(onClick = { importPrompt = false }) { Text("Отмена") } })
    if (review != null && s != null && bankId != null) FullDialog(onDismiss = { reviewConfirm = false; vm.ocrReview.value = null }) {
        Text("Проверка распознавания", style = MaterialTheme.typography.headlineSmall)
        Text("${s.banks.find { it.id == bankId }?.name} · ${monthLabel(target)} · ${if (reviewActivation) "Активация по скриншоту" else "Черновик"}")
        Text("Категории доступны по умолчанию. Если на карточке есть замок, отметьте «Есть замок» в строке. Проверьте распознанные названия и проценты.")
        if (reviewActivation) Text("Загрузите скриншот уже выбранных категорий банка. Все строки без замка будут активированы после подтверждения. Новые названия добавятся в категории автоматически.")
        if (!reviewActivation) {
            OutlinedTextField(recognizedLimit?.toString().orEmpty(), { value ->
                if (value.isEmpty() || (value.all(Char::isDigit) && value.toIntOrNull() != null)) vm.ocrLimit.value = value.toIntOrNull()
            }, label = { Text("Лимит мест со скриншота") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = { Text(if (recognizedLimit == null) "Не распознан. Можно заполнить вручную сейчас или в черновике." else "Проверьте распознанное число мест.") },
                modifier = Modifier.fillMaxWidth())
        }
        OfferTable(s, review!!, onChange = { id, transform -> vm.ocrReview.value = vm.ocrReview.value?.map { if (it.id == id) transform(it) else it } },
            onDelete = { id -> vm.ocrReview.value = vm.ocrReview.value?.filterNot { it.id == id } },
            onCategory = { name, use ->
                val category = Category(name = name.trim())
                vm.change { it.copy(categories = it.categories + category) }; use(category.id)
            }, screenshotActivation = reviewActivation, autoCategoryNames = true)
        if (reviewActivation && review!!.none { it.availability != Availability.BLOCKED }) Text("Все строки отмечены замком. Нет доступных категорий для активации.")
        Button(enabled = review!!.isNotEmpty() && (!reviewActivation || review!!.any { it.availability != Availability.BLOCKED }), onClick = {
            if (reviewActivation) reviewConfirm = true else vm.saveReview(review!!) { resultMode = false }
        }) { Text(if (reviewActivation) "Активировать со скриншота" else "Добавить в черновик") }
    }
    if (reviewConfirm && review != null && s != null && bankId != null) {
        val available = review!!.filter { it.availability != Availability.BLOCKED }
        SubscriptionPrompt("Активировать категории со скриншота?", available.filter { it.requiresSubscription }, s,
            "${s.banks.find { it.id == bankId }?.name} · ${monthLabel(target)}\n\n" +
                available.joinToString("\n") { "${it.name} — ${it.percent?.value?.replace('.', ',') ?: "?"}%" } +
                "\n\nПодтвердите, что это уже выбранные кэшбэки в банковском приложении. Категории с замком не активируются. Уже активные сохранятся.",
            onDismiss = { reviewConfirm = false }) { subscriptions ->
            reviewConfirm = false
            vm.activateReview(bankId!!, target, review!!, subscriptions) {
                reviewConfirm = false; bankId = null; tab = 0
            }
        }
    }


}

@Composable internal fun Summary(state: State, target: String, onPrepare: () -> Unit, onNext: () -> Unit) {
    val rows = state.summary(target)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item { Text("Активные категории", style = MaterialTheme.typography.headlineMedium) }
        if (rows.isEmpty()) item {
            Card { Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Outlined.AccountBalanceWallet, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Кэшбэк на этот месяц ещё не выбран", style = MaterialTheme.typography.titleLarge)
                Button(onClick = onPrepare) { Text("Подготовить месяц") }
            } }
        }
        items(rows, key = { it.category.id }) { row ->
            Card { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CategoryLabel(row.category.name, style = MaterialTheme.typography.titleMedium)
                val max = row.entries.maxOf { it.percent.decimal }
                row.entries.distinctBy { it.bankId to it.percent.value }.forEach { a -> Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    MonochromeBankLogo(a.bankName)
                    Text(a.bankName, Modifier.weight(1f))
                    Text("${a.percent.value.replace('.', ',')}%", fontWeight = if (a.percent.decimal == max) FontWeight.Bold else FontWeight.Normal)
                } }
            } }
        }
        item { OutlinedButton(onClick = onNext, modifier = Modifier.fillMaxWidth()) { Text("Подготовить следующий месяц") } }
    }
}

@Composable private fun Preparation(state: State, target: String, onBank: (String) -> Unit, onSolve: () -> Unit, onResume: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item { Text("Соберите предложения", style = MaterialTheme.typography.headlineMedium); Text("Сначала черновики, затем подбор и подтверждение в каждом банке.") }
        if (state.context.bankId != null && state.context.month == target) item { TextButton(onClick = onResume) { Text("Продолжить ввод: ${state.banks.find { it.id == state.context.bankId }?.name}") } }
        items(state.orderedBanks(), key = { it.id }) { bank ->
            val cfg = state.config(bank.id, target)
            val drafts = state.offers.count { it.bankId == bank.id && it.month == target }
            val active = state.activeIn(target, bank.id).size
            val complete = cfg.selectionComplete
            val hasData = drafts > 0 || active > 0 || cfg.draftFinished || cfg.limit != null
            Card(onClick = { onBank(bank.id) }) { Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                BankLogo(bank.name)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(bank.name, style = MaterialTheme.typography.titleMedium)
                    Text(when { complete -> "Выбор завершён · $active активных"; active > 0 -> "Частично активирован · $active из ${cfg.limit ?: "?"}"; cfg.draftFinished -> "Черновик завершён · $drafts предложений"; hasData -> "Черновик · $drafts предложений"; else -> "Нет данных" }, style = MaterialTheme.typography.bodySmall)
                }
                Icon(when { complete -> Icons.Outlined.CheckCircle; hasData -> Icons.Outlined.Edit; else -> Icons.Outlined.HelpOutline }, if (complete) "Выбор завершён" else "Состояние банка")
            } }
        }
        item { Button(onClick = onSolve, modifier = Modifier.fillMaxWidth()) { Text("Подобрать по всем банкам") } }
    }
}

@Composable private fun BankScreen(state: State, bankId: String, target: String, resultMode: Boolean,
    onMode: (Boolean) -> Unit, onImage: (Boolean) -> Unit, onCopy: () -> Unit, onFinish: () -> Unit, vm: CashbackViewModel) {
    BankEditor(state, bankId, target, resultMode, onMode, onImage, onCopy,
        onLimit = { limit -> vm.change { it.withConfig(it.config(bankId, target).copy(limit = limit, draftFinished = false)) } },
        onOffer = vm::offer, onDelete = { id -> vm.change { it.copy(offers = it.offers.filterNot { o -> o.id == id }) } },
        onCategory = { name, use -> val c = Category(name = name.trim()); vm.change { it.copy(categories = it.categories + c) }; use(c.id) },
        onAdd = { vm.saveOffer(Offer(bankId = bankId, month = target)) },
        onSave = { vm.saveDraft(bankId, target, onFinish) })
}

@Composable internal fun BankEditor(state: State, bankId: String, target: String, resultMode: Boolean,
    onMode: (Boolean) -> Unit, onImage: (Boolean) -> Unit, onCopy: () -> Unit,
    onLimit: (Int?) -> Unit, onOffer: (String, (Offer) -> Offer) -> Unit, onDelete: (String) -> Unit,
    onCategory: (String, (String) -> Unit) -> Unit, onAdd: () -> Unit, onSave: () -> Unit) {
    val offers = state.offers.filter { it.bankId == bankId && it.month == target }
    val active = state.activeIn(target, bankId)
    val config = state.config(bankId, target)
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp).testTag("bank_editor_list"), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
            item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!resultMode, onClick = { onMode(false) }, label = { Text("Черновик") })
                FilterChip(resultMode, onClick = { onMode(true) }, label = { Text("Активные кэшбеки") })
            } }
            if (!resultMode) {
                item {
                    Button(onClick = { onImage(false) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.AddPhotoAlternate, null); Spacer(Modifier.width(8.dp)); Text("Заполнить черновик по скриншоту")
                    }
                }
                item {
                    var limitText by rememberSaveable(bankId, target, config.limit) { mutableStateOf(config.limit?.toString().orEmpty()) }
                    OutlinedTextField(limitText, onValueChange = { value ->
                        if (value.isEmpty() || (value.all(Char::isDigit) && value.toIntOrNull() != null)) {
                            limitText = value; onLimit(value.toIntOrNull())
                        }
                    }, label = { Text("Лимит мест на этот месяц") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        supportingText = { Text(if (config.limit == null) "Заполнится со скриншота. Если не распознано — укажите вручную." else "Можно исправить вручную.") },
                        modifier = Modifier.fillMaxWidth())
                }
            }
            item {
                OutlinedButton(onClick = { onMode(true); onImage(true) }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White)) {
                    Icon(Icons.Outlined.CheckCircle, null); Spacer(Modifier.width(8.dp)); Text("Активировать по скриншоту")
                }
            }
            if (resultMode) {
                if (active.isEmpty()) item { Text("На этот месяц активных кэшбэков пока нет.", style = MaterialTheme.typography.bodyLarge) }
                else item { Card { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    active.forEach { a -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MonochromeBankLogo(a.bankName)
                        Text("${a.name} — ${a.percent.value.replace('.', ',')}%", Modifier.weight(1f))
                    } }
                } } }
            }
            if (state.activeIn(month(target).minusMonths(1).toString(), bankId).isNotEmpty()) item {
                OutlinedButton(onClick = onCopy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.DateRange, null); Spacer(Modifier.width(8.dp)); Text("Скопировать кэшбек из предыдущего месяца")
                }
            }
            if (!resultMode) {
                item {
                    OfferTable(state, offers, onChange = onOffer, onDelete = onDelete, onCategory = onCategory)
                }
                item { OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Draw, null); Spacer(Modifier.width(8.dp)); Text("Добавить предложение вручную")
                } }
            }
        }
        if (!resultMode) Surface(shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
            Button(onClick = onSave, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Icon(Icons.Outlined.Save, null); Spacer(Modifier.width(8.dp)); Text("Сохранить")
            }
        }
    }
}

@Composable private fun Recommendations(state: State, target: String, result: Recommendation, onBank: (String) -> Unit) {
    var adjustments by remember(result) { mutableStateOf(result.offerIds) }
    val selected = state.offers.filter { it.id in adjustments }
    val score = Optimizer.score(result.pinned, selected)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item { Text("Покрыто категорий: ${score.coverage}", style = MaterialTheme.typography.headlineSmall)
            Text(if (result.provenOptimal) "Поиск завершён: найден оптимальный набор по заданным приоритетам." else "Найден допустимый вариант. Лимит поиска достигнут; оптимальность не доказана.")
            Text("Выберите категории в банковских приложениях, затем подтвердите фактический выбор отдельно по банкам.")
        }
        items(state.orderedBanks(), key = { it.id }) { bank ->
            val pinned = result.pinned.filter { it.bankId == bank.id }
            val options = state.offers.filter { it.bankId == bank.id && it.month == target && it.included &&
                it.incompleteReason(target, if (it.requiresSubscription && it.id in result.offerIds) setOf(it.id) else emptySet()) == null &&
                pinned.none { a -> a.sourceOfferId == it.id || a.fingerprint() == it.fingerprint() } }
            Card { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(bank.name, style = MaterialTheme.typography.titleLarge)
                if (pinned.isNotEmpty()) { Text("✓ Уже активен"); pinned.forEach { Text("${it.name} · ${it.percent.value}%") } }
                options.forEach { offer -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(offer.id in adjustments, onCheckedChange = { checked ->
                        val total = selected.count { it.bankId == bank.id } + pinned.size
                        if (!checked) adjustments = adjustments - offer.id
                        else if (total < (state.config(bank.id, target).limit ?: 0)) adjustments = adjustments + offer.id
                    }); Text("${offer.name} · ${offer.percent!!.value}%", Modifier.weight(1f))
                } }
                val count = selected.count { it.bankId == bank.id } + pinned.size
                Text("Места: $count из ${state.config(bank.id, target).limit ?: "?"}")
                result.notes[bank.id]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Button(onClick = { onBank(bank.id) }) { Text("Проверить фактический выбор") }
            } }
        }
    }
}

@Composable private fun History(state: State, onMonth: (String) -> Unit) {
    val months = state.active.map { it.month }.filter { month(it) < YearMonth.now() }.distinct().sortedDescending()
    LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("История месяцев", style = MaterialTheme.typography.headlineMedium); Text("Месяц хранится ещё 6 месяцев после его окончания.") }
        if (months.isEmpty()) item { Text("Подтверждённых прошлых месяцев пока нет.") }
        items(months) { m -> Card(onClick = { onMonth(m) }) { Text(monthLabel(m), Modifier.fillMaxWidth().padding(20.dp), style = MaterialTheme.typography.titleMedium) } }
    }
}

@Composable private fun Settings(state: State, vm: CashbackViewModel, onExport: () -> Unit, onImport: () -> Unit) {
    var adding by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text("Резервная копия", style = MaterialTheme.typography.headlineSmall)
            Text("Все данные хранятся на телефоне. Для восстановления после потери устройства нужна сохранённая CSV-копия.") }
        item { Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) { Text("Экспортировать всё в CSV") }
            OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Импортировать с полной заменой") } }
        item {
            Text("Виджет текущего месяца", style = MaterialTheme.typography.headlineSmall)
            Text("Компактный список всех активных категорий с прокруткой. Растяните виджет за края на весь свободный главный экран.")
            OutlinedButton(onClick = {
                val manager = android.appwidget.AppWidgetManager.getInstance(context)
                if (manager.isRequestPinAppWidgetSupported) manager.requestPinAppWidget(
                    android.content.ComponentName(context, ru.nata.cashback.widget.CashbackWidgetProvider::class.java), null, null)
                else vm.error.value = "На главном экране удерживайте пустое место → Виджеты → Мой кэшбэк."
            }, modifier = Modifier.fillMaxWidth()) { Text("Добавить виджет на главный экран") }
        }
        item { Text("Справочники", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { adding = "bank" }) { Text("+ Добавить банк") }
            TextButton(onClick = { adding = "category" }) { Text("+ Добавить категорию") }
            Text("Архивные элементы скрыты из нового ввода. История и активные наборы сохраняются.", style = MaterialTheme.typography.bodySmall) }
        item { Text("Банки", style = MaterialTheme.typography.titleMedium) }
        items(state.banks, key = { it.id }) { bank -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(bank.name, Modifier.weight(1f)); TextButton(onClick = { vm.change { it.copy(banks = it.banks.map { b -> if (b.id == bank.id) b.copy(archived = !b.archived) else b }) } }) { Text(if (bank.archived) "Вернуть" else "В архив") }
        } }
        item { Text("Категории", style = MaterialTheme.typography.titleMedium) }
        items(state.categories.sortedWith { a, b -> russianCollator.compare(a.name, b.name) }, key = { it.id }) { c -> Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryLabel(c.name, Modifier.weight(1f)); TextButton(onClick = { vm.change { it.copy(categories = it.categories.map { cat -> if (cat.id == c.id) cat.copy(archived = !cat.archived) else cat }) } }) { Text(if (c.archived) "Вернуть" else "В архив") }
        } }
        item { Text("Распознавание", style = MaterialTheme.typography.titleLarge)
            Text("Tesseract · русский и английский · на устройстве, без оплаты и передачи изображений. Каждый результат требует проверки. Скриншоты не сохраняются.")
            Text("Система этого устройства: Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}", Modifier.padding(top = 16.dp))
            Text("Мой кэшбэк ${context.getString(R.string.app_version)} · Android 8.0 и новее", style = MaterialTheme.typography.bodySmall) }
    }
    adding?.let { kind -> NameDialog(if (kind == "bank") "Новый банк" else "Новая категория", onDismiss = { adding = null },
        existing = if (kind == "bank") state.banks.map { it.name } else state.categories.map { it.name }) { name ->
        vm.change { if (kind == "bank") it.copy(banks = it.banks + Bank(name = name)) else it.copy(categories = it.categories + Category(name = name)) }; adding = null
    } }
}

@Composable private fun MonthPicker(current: String, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    var value by remember { mutableStateOf(month(current)) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Месяц и год") }, text = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) { TextButton(onClick = { value = value.minusYears(1) }) { Text("− год") }; Text(value.year.toString()); TextButton(onClick = { value = value.plusYears(1) }) { Text("+ год") } }
            Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onClick = { value = value.minusMonths(1) }) { Icon(Icons.Outlined.ChevronLeft, "Предыдущий месяц") }; Text(monthLabel(value.toString())); IconButton(onClick = { value = value.plusMonths(1) }) { Icon(Icons.Outlined.ChevronRight, "Следующий месяц") } }
        }
    }, confirmButton = { TextButton(onClick = { onSelect(value.toString()) }) { Text("Выбрать") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}
@Composable private fun SubscriptionPrompt(title: String, offers: List<Offer>, state: State, description: String, onDismiss: () -> Unit, onConfirm: (Set<String>) -> Unit) {
    var confirmed by remember { mutableStateOf<Set<String>>(emptySet()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(description)
        if (offers.isNotEmpty()) Text("Подтвердите наличие подписки сейчас. Ответ действует только для этого действия.", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        offers.forEach { o -> Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(o.id in confirmed, onCheckedChange = { confirmed = if (it) confirmed + o.id else confirmed - o.id })
            Text("${state.banks.find { it.id == o.bankId }?.name}: ${o.name}", Modifier.weight(1f))
        } }
    } }, confirmButton = { TextButton(onClick = { onConfirm(confirmed) }) { Text("Подтвердить") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}
@Composable internal fun NameDialog(title: String, existing: List<String>, onDismiss: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val valid = name.isNotBlank() && existing.none { normalized(it) == normalized(name) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true,
        isError = name.isNotBlank() && !valid, supportingText = { if (name.isNotBlank() && !valid) Text("Такое название уже есть") }) },
        confirmButton = { TextButton(enabled = valid, onClick = { onName(name.trim()) }) { Text("Добавить") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}
@Composable private fun FullDialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = onDismiss) { Text("Закрыть без сохранения") }; content()
            }
        }
    }
}
