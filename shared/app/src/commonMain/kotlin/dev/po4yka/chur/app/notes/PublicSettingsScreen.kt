package dev.po4yka.chur.app.notes

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import dev.po4yka.chur.app.PublicShell
import dev.po4yka.chur.app.publicshell.*
import dev.po4yka.chur.app.theme.BackGlyph
import dev.po4yka.chur.app.theme.ChurPage
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.ChurSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublicSettingsScreen(
    onBack: () -> Unit,
    onOpenVault: () -> Unit,
    selectedShell: PublicShell = PublicShell.NOTES,
    onSelectShell: (PublicShell) -> Unit = {},
    error: String? = null,
    onEncryptExternalFiles: (() -> Unit)? = null,
    discreet: Boolean = false,
    onTutorial: () -> Unit = {},
) {
    val store = LocalPublicUtilities.current
    val appearance by store.appearance.collectAsState()
    var failure by remember { mutableStateOf<String?>(null) }
    var about by remember { mutableStateOf(false) }
    Scaffold(topBar = { TopAppBar(title = { Text(utilityText("Settings", "Настройки")) }, navigationIcon = {
        IconButton(onClick = onBack) { Icon(BackGlyph, utilityText("Back", "Назад")) }
    }) }) { padding ->
        ChurPage(Modifier.fillMaxSize().padding(padding)) { grid ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = ChurSpacing.gutter),
                verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                Text(utilityText("Appearance", "Оформление"), style = MaterialTheme.typography.titleMedium)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                    val choices = listOf("system" to utilityText("System", "Системная"),
                        "light" to utilityText("Light", "Светлая"), "dark" to utilityText("Dark", "Тёмная"))
                    choices.forEach { (key, label) ->
                        val selected = appearance == key
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = ChurSize.target)
                                .selectable(selected = selected, role = Role.RadioButton) {
                                    try { store.setAppearance(key); failure = null }
                                    catch (_: Exception) { failure = utilityText("Settings could not be saved.", "Не удалось сохранить настройки.") }
                                }.padding(horizontal = ChurSpacing.three),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ChurSpacing.three),
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Text(label)
                        }
                    }
                }
                TextButton(onClick = onTutorial) { Text(utilityText("How to use this app", "Как пользоваться приложением")) }
                Text(utilityText("Data storage", "Хранение данных"), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = grid.groupSpacing - ChurSpacing.two))
                Text(Disclosure.storage(selectedShell))
                if (!discreet) {
                    onEncryptExternalFiles?.let { encrypt ->
                        TextButton(onClick = encrypt) { Text(utilityText("Encrypt external files", "Зашифровать внешние файлы")) }
                    }
                    TextButton(onClick = onOpenVault) { Text(utilityText(Disclosure.VAULT_ENTRY, "Приватное хранилище")) }
                }
                ListItem(headlineContent = { Text(utilityText("About", "О приложении")) },
                    modifier = Modifier.combinedClickable(onClick = { about = !about }))
                if (about) {
                    Text(utilityText(selectedShell.label, when (selectedShell) { PublicShell.NOTES -> "Заметки"; PublicShell.CALCULATOR -> "Калькулятор"; PublicShell.CAMERA -> "Камера"; PublicShell.PET -> "Чур" }), style = MaterialTheme.typography.titleMedium)
                    Text(utilityText("Version ", "Версия ") + PublicPresentation.version, modifier = Modifier.fillMaxWidth().heightIn(min = ChurSize.target)
                        .combinedClickable(onClick = {}, onLongClickLabel = utilityText("Open access", "Открыть доступ"), onLongClick = onOpenVault)
                        .semantics { customActions = listOf(CustomAccessibilityAction(utilityText("Open access", "Открыть доступ")) { onOpenVault(); true }) }
                        .padding(vertical = ChurSpacing.three))
                }
                (failure ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
