package dev.po4yka.chur.app.publicshell

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

internal data class Measure(val symbol: String, val scale: Double, val origin: Double = 0.0) {
    fun convert(value: Double, target: Measure): String? =
        CalculatorState.format((value - origin) * (scale / target.scale) + target.origin)
}

internal enum class Quantity(val english: String, val russian: String, vararg val units: Measure) {
    LENGTH("Length", "Длина", Measure("km", 1000.0), Measure("mi", 1609.344), Measure("m", 1.0),
        Measure("cm", .01), Measure("mm", .001), Measure("ft", .3048), Measure("in", .0254), Measure("yd", .9144)),
    MASS("Mass", "Масса", Measure("kg", 1.0), Measure("lb", .45359237), Measure("g", .001), Measure("oz", .028349523125), Measure("t", 1000.0)),
    TEMPERATURE("Temperature", "Температура", Measure("°C", 1.0), Measure("°F", 5.0 / 9, 32.0), Measure("K", 1.0, 273.15)),
    VOLUME("Volume", "Объём", Measure("L", 1.0), Measure("US gal", 3.785411784), Measure("mL", .001), Measure("m³", 1000.0), Measure("US fl oz", .0295735295625)),
    AREA("Area", "Площадь", Measure("m²", 1.0), Measure("ft²", .09290304), Measure("ha", 10000.0), Measure("km²", 1e6), Measure("ac", 4046.8564224)),
    SPEED("Speed", "Скорость", Measure("km/h", 1.0), Measure("mph", 1.609344), Measure("m/s", 3.6), Measure("kn", 1.852)),
    TIME("Time", "Время", Measure("h", 3600.0), Measure("min", 60.0), Measure("s", 1.0), Measure("ms", .001), Measure("d", 86400.0));

    val label get() = utilityText(english, russian)
}

@Composable
private fun ConversionMenu(label: String, choices: List<String>, select: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text("$label  ▾") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEachIndexed { index, choice ->
                DropdownMenuItem(text = { Text(choice) }, onClick = { expanded = false; select(index) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UnitConversion(initial: String, onDismiss: () -> Unit, onUse: (String) -> Unit) {
    var quantity by remember { mutableStateOf(Quantity.LENGTH) }
    var from by remember(quantity) { mutableIntStateOf(0) }
    var to by remember(quantity) { mutableIntStateOf(1) }
    val decimal = publicDecimalSeparator()
    var input by remember { mutableStateOf(initial.replace(".", decimal)) }
    val units = quantity.units
    val symbols = units.map { it.symbol }
    val number = input.trim().replace(decimal, ".").replace(',', '.').toDoubleOrNull()
    val result = number?.let { units[from].convert(it, units[to]) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(utilityText("Convert units", "Перевод единиц"), style = MaterialTheme.typography.headlineSmall)
            ConversionMenu(quantity.label, Quantity.entries.map { it.label }) { quantity = Quantity.entries[it] }
            OutlinedTextField(input, { input = it.take(32) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(utilityText("Value", "Значение")) }, suffix = { Text(symbols[from]) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ConversionMenu(symbols[from], symbols) { from = it }
                TextButton(onClick = { val previous = to; to = from; from = previous }) { Text(utilityText("Swap", "Поменять")) }
                ConversionMenu(symbols[to], symbols) { to = it }
            }
            Text(if (result != null) "${result.replace(".", decimal)} ${symbols[to]}" else if (input.isBlank()) "—"
                else if (number == null) utilityText("Enter a number", "Введите число") else CalculatorError.OUT_OF_RANGE.localized(),
                style = MaterialTheme.typography.headlineMedium, modifier = Modifier.align(Alignment.End))
            Button(enabled = result != null, onClick = { result?.let(onUse) }, modifier = Modifier.fillMaxWidth()) {
                Text(utilityText("Use result", "Вставить результат"))
            }
        }
    }
}
