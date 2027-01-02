package dev.po4yka.chur.app.publicshell

import dev.po4yka.chur.app.notes.Disclosure
import dev.po4yka.chur.app.PublicShell
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.po4yka.chur.app.theme.HistoryGlyph
import dev.po4yka.chur.app.theme.LocalChurColors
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
    val dark = LocalChurColors.current.dark
    val apple = appleUtilities
    val surface = when {
        apple -> Color.Black
        dark -> Color(0xFF111318)
        else -> Color(0xFFF9F9FF)
    }
    val ink = if (dark || apple) Color.White else Color(0xFF191C21)
    val accent = if (apple) Color(0xFFFFA00A) else if (dark) Color(0xFFADC6FF) else Color(0xFF245AA9)
    var memory by remember(inputEpoch) { mutableStateOf<String?>(null) }
    var converting by remember(inputEpoch) { mutableStateOf(false) }
    var equation by remember(inputEpoch) { mutableStateOf("") }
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
    fun useNumber(number: String) {
        if (scientific) expression = number else basic = basic.replaceOperand(number) ?: return
        directEntry = ""
        equation = ""
        scientificError = null
        message = null
    }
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
            memory = null; equation = ""; directEntry = ""; expression = ""; scientificResult = "0"; scientificError = null; basic = CalculatorState(); showingHistory = false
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
            if (basic.error == null) original.calculationExpression?.let {
                equation = "$it ="
                record(Calculation(it, basic.display))
            }
        }
    }
    fun press(key: CalculatorKey) {
        message = null
        if (key == CalculatorKey.EQUALS) { submit(); return }
        equation = ""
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
                            useNumber(row.result)
                            showingHistory = false
                        }) { Text(utilityText("Use", "Вставить")) }
                        TextButton(onClick = { clipboard.setText(AnnotatedString(row.result)) }) { Text(utilityText("Copy", "Копировать")) }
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
    val result = if (scientific) scientificResult else basic.display
    val error = if (scientific) scientificError else basic.error
    if (converting) UnitConversion(result, onDismiss = { converting = false }) { useNumber(it); converting = false }
    val palette = MaterialTheme.colorScheme.copy(primary = accent, onSurface = ink, surface = surface,
        onSurfaceVariant = ink.copy(alpha = .72f), outline = ink.copy(alpha = .42f),
        error = if (dark || apple) Color(0xFFFFB4AA) else Color(0xFFB3261E))
    MaterialTheme(colorScheme = palette) {
        Scaffold(containerColor = surface, contentColor = ink, modifier = modifier.focusRequester(keyboardFocus).focusable().onPreviewKeyEvent { event ->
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
        }, topBar = {
            TopAppBar(title = {
                Text(utilityText("Calculator", "Калькулятор"),
                    style = if (LocalDensity.current.fontScale > 1.5f) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium)
            }, navigationIcon = {
                IconButton(onClick = { showingHistory = true }) { Icon(HistoryGlyph, utilityText("History", "История"), tint = accent) }
            }, actions = {
                IconButton(onClick = onOpenSettings) { Icon(SettingsGlyph, utilityText("Settings", "Настройки")) }
            })
        }) { padding ->
            ChurPage(Modifier.fillMaxSize().padding(padding), limit = 760.dp) { grid ->
                val fontScale = LocalDensity.current.fontScale
                val compact = maxHeight < 620.dp || fontScale > 1.2f
                val gap = if (compact) 4.dp else if (apple) 12.dp else 8.dp
                val split = grid.width >= 520.dp && maxHeight < 480.dp
                val keyWidth = ((if (split) grid.width / 2 - 8.dp else minOf(grid.width, 480.dp)) - gap * 3) / 4
                val overhead = (if (scientific) 170.dp else 128.dp) + (if (compact) 56.dp else 88.dp)
                val keyHeight = ((maxHeight - (if (split) 0.dp else overhead) - gap * 6) / 5)
                    .coerceIn(ChurSize.target, if (apple) maxOf(ChurSize.target, keyWidth) else 108.dp)
                val display: @Composable (Modifier) -> Unit = { area ->
                    Column(area, verticalArrangement = Arrangement.Bottom) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { scientific = !scientific; message = null }, modifier = Modifier.semantics { selected = scientific }) {
                                Text(if (scientific) utilityText("Basic", "Обычный") else utilityText("Scientific", "Научный"))
                            }
                            if (scientific) {
                                TextButton(onClick = { functions = true }, modifier = Modifier.semantics { contentDescription = utilityText("Functions", "Функции") }) { Text("ƒx") }
                                TextButton(onClick = { degrees = !degrees }) { Text(if (degrees) "DEG" else "RAD") }
                            }
                            TextButton(enabled = error == null, onClick = { converting = true }) { Text(utilityText("Convert", "Единицы")) }
                            TextButton(enabled = error == null, onClick = { clipboard.setText(AnnotatedString(result)) }) { Text(utilityText("Copy", "Копировать")) }
                            TextButton(onClick = {
                                val text = clipboard.getText()?.text.orEmpty().trim()
                                val parsed = basic.replaceOperand(text)
                                if (parsed == null) message = utilityText("Paste a finite number.", "Вставьте конечное число.")
                                else {
                                    useNumber(parsed.display)
                                    if (PublicUtilityStore.validCode(text)) {
                                        if (scientific) expression = text else directEntry = text
                                    }
                                }
                            }) { Text(utilityText("Paste", "Вставить")) }
                        }
                        if (scientific) OutlinedTextField(expression, { expression = it.take(512) }, singleLine = true,
                            label = { Text(utilityText("Expression", "Выражение")) }, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { submit() }))
                        else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), reverseScrolling = true),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            val preview = basic.preview
                            if (preview != null) Text("≈ ${preview.replace(".", decimal)}", color = accent,
                                modifier = Modifier.padding(end = 16.dp), style = MaterialTheme.typography.titleLarge)
                            else Spacer(Modifier.width(1.dp))
                            Text(basic.pendingExpression.ifEmpty { equation }.replace(".", decimal).ifEmpty { " " },
                                color = ink.copy(alpha = .65f), style = MaterialTheme.typography.titleLarge)
                        }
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
                                val size = minOf(if (compact) 48f else 76f, (grid.width.value / (.6f * readout.length)).coerceAtLeast(28f))
                                Text(readout, style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum",
                                    fontWeight = if (apple) FontWeight.Light else FontWeight.Normal,
                                    fontSize = size.sp, lineHeight = (size * 1.12f).sp), maxLines = 1)
                            }
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.SpaceEvenly) {
                            for (action in listOf("MC", "MR", "M+", "M−")) {
                                val stored = memory
                                TextButton(enabled = if (action == "MC" || action == "MR") stored != null else error == null,
                                    colors = ButtonDefaults.textButtonColors(contentColor = if (stored != null) accent else ink.copy(alpha = .7f),
                                        disabledContentColor = ink.copy(alpha = .4f)),
                                    onClick = {
                                        when (action) {
                                            "MC" -> memory = null
                                            "MR" -> stored?.let(::useNumber)
                                            else -> {
                                                val sum = (stored?.toDouble() ?: 0.0) + result.toDouble() * (if (action == "M+") 1 else -1)
                                                val next = CalculatorState.format(sum)
                                                if (next != null) { memory = next; message = null }
                                                else message = CalculatorError.OUT_OF_RANGE.localized()
                                            }
                                        }
                                    }) { Text(action) }
                            }
                        }
                        message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth()) }
                    }
                }
                val keypad: @Composable (Modifier) -> Unit = { area ->
                    Column(area, verticalArrangement = Arrangement.spacedBy(gap)) {
                        for (row in calculatorRows) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                            row.forEach { key ->
                                val active = !scientific && key.isOperator && basic.pendingExpression.endsWith(key.symbol)
                                val operator = key.isOperator || key == CalculatorKey.EQUALS
                                val utility = row === calculatorRows.first()
                                val fill = when {
                                    apple && active -> Color.White
                                    apple && operator -> accent
                                    apple && utility -> Color(0xFF5C5C5F)
                                    apple -> Color(0xFF2A2A2C)
                                    active || key == CalculatorKey.EQUALS -> accent
                                    key == CalculatorKey.CLEAR -> if (dark) Color(0xFF215044) else Color(0xFFAEF1D9)
                                    operator || utility -> if (dark) Color(0xFF283F63) else Color(0xFFD6E4FF)
                                    dark -> Color(0xFF24282F)
                                    else -> Color(0xFFE9EDF5)
                                }
                                val foreground = when {
                                    apple && active -> Color(0xFFBC5900)
                                    apple -> Color.White
                                    active || key == CalculatorKey.EQUALS -> if (dark) Color(0xFF092F62) else Color.White
                                    else -> ink
                                }
                                FilledTonalButton(onClick = { press(key) }, modifier = Modifier.weight(1f).heightIn(min = keyHeight)
                                    .semantics { contentDescription = key.accessibleLabel() },
                                    shape = RoundedCornerShape(if (active && !apple) 30 else 50),
                                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = fill, contentColor = foreground),
                                    contentPadding = PaddingValues(2.dp)) {
                                    val label = when (key) {
                                        CalculatorKey.DECIMAL -> decimal
                                        CalculatorKey.SIGN -> "±"
                                        else -> key.symbol
                                    }
                                    Text(label, maxLines = 1, style = if (fontScale > 1.3f) MaterialTheme.typography.titleLarge
                                        else if (compact || utility) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge)
                                }
                            }
                        }
                    }
                }
                if (split) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(ChurSpacing.gutter)) {
                        display(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                        keypad(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                    }
                } else {
                    val displayHeight = maxOf(0.dp, maxHeight - keyHeight * 5 - gap * 6)
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = gap),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        display(Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(min = displayHeight))
                        keypad(Modifier.widthIn(max = 480.dp).fillMaxWidth())
                    }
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
