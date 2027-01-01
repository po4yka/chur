package dev.po4yka.chur.app.publicshell

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import dev.po4yka.chur.app.ChurController
import dev.po4yka.chur.app.PublicShell
import dev.po4yka.chur.app.onboarding.guideTarget
import dev.po4yka.chur.app.onboarding.publicShellLabel
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.LocalCardPadding
import dev.po4yka.chur.app.theme.PrimaryAction

@Composable
fun DiscreetSettings(controller: ChurController) {
    val enabled by controller.publicUtilities.discreet.collectAsState()
    val shell by controller.preferredPublicShell.collectAsState()
    val shellError by controller.publicShellError.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth().padding(bottom = ChurSpacing.gutterMedium)) {
        Column(Modifier.padding(LocalCardPadding.current), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
            TextButton(onClick = controller::startPrivateGuide) { Text(utilityText("Learn with Chur", "Обучение с Чуром")) }
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.guideTarget("discreet")) { Text(utilityText("Public applications", "Публичные приложения")) }
            if (expanded) {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                    PublicShell.entries.forEach { option ->
                        val selected = shell == option
                        Row(Modifier.fillMaxWidth().heightIn(min = ChurSize.target)
                            .selectable(selected, role = Role.RadioButton) { controller.setPublicShell(option) }
                            .padding(horizontal = ChurSpacing.three),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ChurSpacing.three)) {
                            RadioButton(selected = selected, onClick = null)
                            Text(publicShellLabel(option))
                        }
                    }
                }
                shellError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(when (shell) {
                    PublicShell.CALCULATOR -> utilityText("Press AC, enter the code, then press =.", "Нажмите AC, введите код и нажмите =.")
                    PublicShell.NOTES -> utilityText("Enter the code in Search notes and tap Search.", "Введите код в поиске заметок и нажмите «Найти».")
                    PublicShell.CAMERA -> utilityText("Hold Gallery, enter the code in Date and tap Find.", "Удерживайте галерею, введите код в поле даты и нажмите «Найти».")
                    PublicShell.PET -> utilityText("Hold the moon or sun, enter the code in Minutes and tap Start.", "Удерживайте луну или солнце, введите код в поле «Минуты» и нажмите «Запустить».")
                })
                Text(utilityText("The code opens authentication. You still need your password. If you forget the code, hold Version in Settings → About.",
                    "Код открывает экран входа. Для доступа нужен пароль. Если вы забыли код, удерживайте версию в разделе «Настройки → О приложении»."))
                if (enabled) TextButton(onClick = {
                    try { controller.disableDiscreetMode(); code = ""; repeated = ""; failure = null } catch (_: Exception) { failure = utilityText("Settings could not be saved.", "Не удалось сохранить настройки.") }
                }) { Text(utilityText("Disable discreet mode", "Отключить скрытый режим")) }
                OutlinedTextField(code, { code = it.filter { c -> c in '0'..'9' }.take(8) },
                    label = { Text(utilityText("New 8-digit transition code", "Новый код: 8 цифр")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(repeated, { repeated = it.filter { c -> c in '0'..'9' }.take(8) },
                    label = { Text(utilityText("Try the code again", "Повторите код для проверки")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                Text(utilityText("Start a trial, enter the code in the selected app, then authenticate. The mode is enabled only after both steps succeed. Returning through About cancels the trial.",
                    "Начните проверку, введите код в выбранном приложении и пройдите авторизацию. Режим включится только после обоих шагов. Вход через раздел «О приложении» отменяет проверку."))
                PrimaryAction(enabled = PublicUtilityStore.validCode(code) && repeated == code, onClick = {
                    try { val candidate = code; code = ""; repeated = ""; failure = null; controller.beginDiscreetSetup(candidate) }
                    catch (_: Exception) { failure = utilityText("Setup could not start.", "Не удалось начать настройку.") }
                }) { Text(utilityText("Test entry and enable", "Проверить вход и включить")) }
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
