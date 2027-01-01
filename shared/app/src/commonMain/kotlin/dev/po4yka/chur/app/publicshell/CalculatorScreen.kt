package dev.po4yka.chur.app.publicshell

import dev.po4yka.chur.app.notes.Disclosure
import dev.po4yka.chur.app.PublicShell
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.theme.ChurPage
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.SettingsGlyph

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalculatorScreen(onOpenSettings: () -> Unit, modifier: Modifier = Modifier, onSubmitCode: (String) -> Boolean = { false },
    inputEpoch: Long = 0L, showFirstWriteDisclosure: Boolean = false, onAcknowledgeDisclosure: () -> Unit = {}) {
    val store = LocalPublicUtilities.current
    val keyboardFocus = remember { FocusRequester() }
    val clipboard = LocalClipboardManager.current
    var basic by remember { mutableStateOf(CalculatorState()) }
    var scientific by remember { mutableStateOf(false) }
    var functions by remember { mutableStateOf(false) }
    LaunchedEffect(scientific) { if (!scientific) keyboardFocus.requestFocus() }
    var expression by remember { mutableStateOf("") }
    var scientificResult by remember { mutableStateOf("0") }
    var scientificError by remember { mutableStateOf<CalculatorError?>(null) }
    var degrees by remember { mutableStateOf(true) }
    val historyResult = remember { runCatching { store.history() } }
    var history by remember { mutableStateOf(historyResult.getOrDefault(emptyList())) }
    var showingHistory by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf(if (historyResult.isFailure) utilityText("History is unavailable. Its saved data has not been changed.", "История недоступна. Сохранённые данные не изменены.") else null) }
    var directEntry by remember { mutableStateOf("") }
    var pendingHistory by remember { mutableStateOf<Calculation?>(null) }
    var acceptedDisclosure by remember { mutableStateOf(false) }
    LaunchedEffect(inputEpoch) {
        if (directEntry.isNotEmpty() && basic.pendingExpression.isEmpty()) basic = CalculatorState()
        directEntry = ""
        if (expression.isNotEmpty() && expression.all { it in '0'..'9' }) {
            expression = ""
            scientificError = null
            scientificResult = "0"
        }
    }
    val decimal = publicDecimalSeparator()
    fun record(row: Calculation) {
        if (showFirstWriteDisclosure && !acceptedDisclosure) { pendingHistory = row; return }
        try {
            history = store.appendCalculation(row)
            message = null
        } catch (_: Exception) { message = utilityText("History could not be saved. Your result is still available.", "Не удалось сохранить историю. Результат остаётся на экране.") }
    }
    fun submit() {
        val candidate = if (scientific) expression else directEntry.takeIf {
            basic.pendingExpression.isEmpty() && basic.error == null && basic.display == it.trimStart('0').ifEmpty { "0" }
        }.orEmpty()
        if (onSubmitCode(candidate)) {
            directEntry = ""; expression = ""; scientificResult = "0"; scientificError = null; basic = CalculatorState(); showingHistory = false
            return
        }
        if (!scientific) directEntry = ""
        if (scientific) {
            try {
                scientificResult = ScientificCalculator.evaluate(expression, degrees)
                scientificError = null
                record(Calculation(expression, scientificResult))
            } catch (error: CalculationException) {
                scientificError = error.reason
            }
        } else {
            val original = basic
            basic = basic.press(CalculatorKey.EQUALS)
            if (basic.error == null) original.calculationExpression?.let { record(Calculation(it, basic.display)) }
        }
    }
    fun press(key: CalculatorKey) {
        message = null
        if (key == CalculatorKey.EQUALS) { submit(); return }
        if (scientific) {
            expression = when (key) {
                CalculatorKey.CLEAR -> {
                    scientificResult = "0"
                    scientificError = null
                    ""
                }
                CalculatorKey.BACKSPACE -> expression.dropLast(1)
                CalculatorKey.SIGN -> ScientificCalculator.toggleOperandSign(expression)
                else -> (expression + if (key == CalculatorKey.DECIMAL) decimal else key.symbol).take(512)
            }
        } else {
            directEntry = when {
                key.digit != null -> (directEntry + key.digit).take(16)
                key == CalculatorKey.BACKSPACE -> directEntry.dropLast(1)
                else -> ""
            }
            basic = basic.press(key)
        }
    }
    pendingHistory?.let { row -> AlertDialog(onDismissRequest = { pendingHistory = null },
        title = { Text(utilityText("Data storage", "Хранение данных")) },
        text = { Text(Disclosure.storage(PublicShell.CALCULATOR)) },
        confirmButton = { TextButton(onClick = { acceptedDisclosure = true; onAcknowledgeDisclosure(); pendingHistory = null; record(row) }) { Text(utilityText("Got it", "Понятно")) } },
        dismissButton = { TextButton(onClick = { pendingHistory = null }) { Text(utilityText("Cancel", "Отмена")) } }) }
    if (showingHistory) ModalBottomSheet(onDismissRequest = { showingHistory = false }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = ChurSpacing.gutter), verticalAlignment = Alignment.CenterVertically) {
            Text(utilityText("History", "История"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(enabled = history.isNotEmpty(), onClick = {
                try { store.saveHistory(emptyList()); history = emptyList() } catch (_: Exception) { message = utilityText("History could not be cleared.", "Не удалось очистить историю.") }
            }) { Text(utilityText("Clear", "Очистить")) }
        }
        if (history.isEmpty()) Text(utilityText("Your calculations will appear here.", "Здесь появятся ваши вычисления."), Modifier.padding(ChurSpacing.gutter))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            itemsIndexed(history) { index, row ->
                Column(Modifier.fillMaxWidth().padding(horizontal = ChurSpacing.gutter, vertical = ChurSpacing.two),
                    verticalArrangement = Arrangement.spacedBy(ChurSpacing.one), horizontalAlignment = Alignment.End) {
                    Text(row.expression, textAlign = androidx.compose.ui.text.style.TextAlign.End, style = MaterialTheme.typography.bodyMedium)
                    Text(row.result, textAlign = androidx.compose.ui.text.style.TextAlign.End, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                        TextButton(onClick = {
                            if (scientific) expression = row.result else basic = basic.replaceOperand(row.result) ?: basic
                            directEntry = ""; showingHistory = false
                        }) { Text(utilityText("Use", "Вставить")) }
                        TextButton(onClick = {
                            val next = history.filterIndexed { i, _ -> i != index }
                            try { store.saveHistory(next); history = next } catch (_: Exception) { message = utilityText("History could not be saved.", "Не удалось сохранить историю.") }
                        }) { Text(utilityText("Delete", "Удалить")) }
                    }
                }
            }
        }
    }
    if (functions) ModalBottomSheet(onDismissRequest = { functions = false }) {
        FlowRow(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(ChurSpacing.gutter),
            horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
            for (function in listOf("sin(", "cos(", "tan(", "π", "e", "sqrt(", "ln(", "log(", "^", "(", ")", "^2", "abs(", "exp(", "1/")) {
                OutlinedButton(onClick = {
                    expression = (expression + function).take(512)
                    functions = false
                }, modifier = Modifier.sizeIn(minWidth = ChurSize.field, minHeight = ChurSize.target),
                    contentPadding = PaddingValues(ChurSpacing.two)) { Text(function) }
            }
        }
    }
    Scaffold(modifier = modifier.focusRequester(keyboardFocus).focusable().onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isMetaPressed || event.isAltPressed) false
        else {
            val key = when (event.key) {
                Key.Enter, Key.NumPadEnter -> CalculatorKey.EQUALS
                Key.Backspace -> CalculatorKey.BACKSPACE
                Key.Escape -> CalculatorKey.CLEAR
                else -> CalculatorKey.entries.firstOrNull { it.symbol == event.utf16CodePoint.toChar().toString() }
                    ?: when (event.utf16CodePoint.toChar()) { '*' -> CalculatorKey.MULTIPLY; '/' -> CalculatorKey.DIVIDE; '-' -> CalculatorKey.SUBTRACT; ',' -> CalculatorKey.DECIMAL; else -> null }
            }
            if (key != null && !scientific) { press(key); true } else false
        }
    }, topBar = { TopAppBar(title = { Text(utilityText("Calculator", "Калькулятор"), style = MaterialTheme.typography.titleMedium) }, actions = {
        IconButton(onClick = onOpenSettings) { Icon(SettingsGlyph, utilityText("Settings", "Настройки")) }
    }) }) { padding ->
        ChurPage(Modifier.fillMaxSize().padding(padding)) { grid ->
            val compact = maxHeight < 620.dp || LocalDensity.current.fontScale > 1.2f
            val gap = if (compact) ChurSpacing.one else ChurSpacing.two
            val split = grid.width >= 520.dp && maxHeight < 480.dp
            val keyHeight = if (split) ChurSize.target else ((maxHeight - 252.dp) / 5).coerceIn(ChurSize.target, 80.dp)
            val display: @Composable (Modifier) -> Unit = { area ->
                Column(area.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                        TextButton(onClick = { showingHistory = true }) { Text(utilityText("History", "История")) }
                        FilterChip(selected = scientific, onClick = { scientific = !scientific; message = null }, label = { Text(utilityText("Scientific", "Научный")) })
                        if (scientific) TextButton(onClick = { functions = true }, modifier = Modifier.semantics { contentDescription = utilityText("Functions", "Функции") }) { Text("ƒx") }
                        if (scientific) TextButton(onClick = { degrees = !degrees }) { Text(if (degrees) "DEG" else "RAD") }
                    }
                    if (scientific) OutlinedTextField(expression, { expression = it.take(512) }, singleLine = true,
                        label = { Text(utilityText("Expression", "Выражение")) }, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { submit() }))
                    else Text(basic.pendingExpression.ifEmpty { " " }, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium)
                    val error = if (scientific) scientificError else basic.error
                    val result = if (scientific) scientificResult else basic.display
                    val readout = error?.localized() ?: result.replace('.', decimal.first())
                    val readoutModifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = if (error == null) utilityText("Calculator result: $readout", "Результат: $readout") else readout
                        liveRegion = LiveRegionMode.Polite
                    }
                    if (error != null) {
                        Text(readout, modifier = readoutModifier, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                            style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.error)
                    } else {
                        Row(readoutModifier.horizontalScroll(rememberScrollState(), reverseScrolling = true), horizontalArrangement = Arrangement.End) {
                            Text(readout, style = (if (compact) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.displayLarge).copy(fontFeatureSettings = "tnum"), maxLines = 1)
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two, Alignment.End)) {
                        TextButton(enabled = error == null, onClick = { clipboard.setText(AnnotatedString(result)) }) { Text(utilityText("Copy", "Копировать")) }
                        TextButton(onClick = {
                            val text = clipboard.getText()?.text.orEmpty().trim()
                            val parsed = basic.replaceOperand(text)
                            if (parsed == null) message = utilityText("Paste a finite number.", "Вставьте конечное число.")
                            else if (scientific) expression = if (PublicUtilityStore.validCode(text)) text else parsed.display
                            else {
                                basic = parsed
                                directEntry = text.takeIf(PublicUtilityStore::validCode).orEmpty()
                            }
                        }) { Text(utilityText("Paste", "Вставить")) }
                    }
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth()) }
                }
            }
            val keypad: @Composable (Modifier) -> Unit = { area ->
                Column(area, verticalArrangement = Arrangement.spacedBy(gap)) {
                    for (row in calculatorRows) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                        row.forEach { key ->
                            val active = !scientific && key.isOperator && basic.pendingExpression.endsWith(key.symbol)
                            FilledTonalButton(onClick = { press(key) }, modifier = Modifier.weight(1f).heightIn(min = keyHeight).semantics { contentDescription = key.accessibleLabel() },
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = when {
                                    key == CalculatorKey.EQUALS || active -> MaterialTheme.colorScheme.primary
                                    key.isOperator -> MaterialTheme.colorScheme.primaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainer
                                }, contentColor = if (key == CalculatorKey.EQUALS || active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface),
                                contentPadding = PaddingValues(ChurSpacing.one)) { Text(if (key == CalculatorKey.DECIMAL) decimal else key.symbol, style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall) }
                        }
                    }
                }
            }
            if (split) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(ChurSpacing.gutter)) {
                    display(Modifier.weight(1f))
                    keypad(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                }
            } else {
                val scroll = maxHeight < 400.dp || LocalDensity.current.fontScale > 1.3f
                val area = if (scroll) Modifier.fillMaxSize().verticalScroll(rememberScrollState()) else Modifier.fillMaxSize()
                Column(area.padding(vertical = gap), verticalArrangement = Arrangement.spacedBy(gap)) {
                    display(if (scroll) Modifier.fillMaxWidth().heightIn(max = 600.dp) else Modifier.weight(1f))
                    keypad(Modifier.fillMaxWidth())
                }
            }
        }
    }
}
private val calculatorRows = listOf(
    listOf(CalculatorKey.CLEAR, CalculatorKey.BACKSPACE, CalculatorKey.PERCENT, CalculatorKey.DIVIDE),
    listOf(CalculatorKey.SEVEN, CalculatorKey.EIGHT, CalculatorKey.NINE, CalculatorKey.MULTIPLY),
    listOf(CalculatorKey.FOUR, CalculatorKey.FIVE, CalculatorKey.SIX, CalculatorKey.SUBTRACT),
    listOf(CalculatorKey.ONE, CalculatorKey.TWO, CalculatorKey.THREE, CalculatorKey.ADD),
    listOf(CalculatorKey.SIGN, CalculatorKey.ZERO, CalculatorKey.DECIMAL, CalculatorKey.EQUALS),
)

private fun CalculatorKey.accessibleLabel(): String = utilityText(label, when (this) {
    CalculatorKey.DECIMAL -> "Десятичный разделитель"
    CalculatorKey.ADD -> "Прибавить"
    CalculatorKey.SUBTRACT -> "Вычесть"
    CalculatorKey.MULTIPLY -> "Умножить"
    CalculatorKey.DIVIDE -> "Разделить"
    CalculatorKey.EQUALS -> "Равно"
    CalculatorKey.SIGN -> "Сменить знак"
    CalculatorKey.PERCENT -> "Процент"
    CalculatorKey.CLEAR -> "Очистить всё"
    CalculatorKey.BACKSPACE -> "Удалить последнюю цифру"
    else -> label
})
