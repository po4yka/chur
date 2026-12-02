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
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.PublicShell
import dev.po4yka.chur.app.publicshell.*
import dev.po4yka.chur.app.theme.BackGlyph

/** Ordinary utility settings. Recovery still uses the normal authentication gate. */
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
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(utilityText("Appearance", "Оформление"), style = MaterialTheme.typography.titleMedium)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val choices = listOf("system" to utilityText("System", "Системная"),
                    "light" to utilityText("Light", "Светлая"), "dark" to utilityText("Dark", "Тёмная"))
                choices.forEach { (key, label) ->
                    val selected = appearance == key
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = selected, role = Role.RadioButton) {
                                try { store.setAppearance(key); failure = null }
                                catch (_: Exception) { failure = utilityText("Settings could not be saved.", "Не удалось сохранить настройки.") }
                            }.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Text(label)
                    }
                }
            }
            TextButton(onClick = onTutorial) { Text(utilityText("How to use this app", "Как пользоваться приложением")) }
            HorizontalDivider()
            Text(utilityText("Data storage", "Хранение данных"), style = MaterialTheme.typography.titleMedium)
            Text(utilityText(Disclosure.SETTINGS, "Заметки, история вычислений, фото и видео не зашифрованы приложением. Их может просматривать любой, у кого есть доступ к разблокированному устройству. Эти данные могут попасть в системную резервную копию."))
            if (!discreet) {
                // Existing installations keep their entry until the user tests and enables discreet mode.
                onEncryptExternalFiles?.let { encrypt ->
                    TextButton(onClick = encrypt) { Text(utilityText("Encrypt external files", "Зашифровать внешние файлы")) }
                }
                TextButton(onClick = onOpenVault) { Text(utilityText(Disclosure.VAULT_ENTRY, "Приватное хранилище")) }
            }
            ListItem(headlineContent = { Text(utilityText("About", "О приложении")) },
                modifier = Modifier.combinedClickable(onClick = { about = !about }))
            if (about) {
                Text(utilityText(selectedShell.label, when (selectedShell) { PublicShell.NOTES -> "Заметки"; PublicShell.CALCULATOR -> "Калькулятор"; PublicShell.CAMERA -> "Камера"; PublicShell.PET -> "Чур" }), style = MaterialTheme.typography.titleMedium)
                Text(utilityText("Version ", "Версия ") + PublicPresentation.version, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .combinedClickable(onClick = {}, onLongClickLabel = utilityText("Open access", "Открыть доступ"), onLongClick = onOpenVault)
                    .semantics { customActions = listOf(CustomAccessibilityAction(utilityText("Open access", "Открыть доступ")) { onOpenVault(); true }) }
                    .padding(vertical = 12.dp))
            }
            (failure ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
