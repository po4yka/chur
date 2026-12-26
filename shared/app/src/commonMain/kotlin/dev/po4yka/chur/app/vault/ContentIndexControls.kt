package dev.po4yka.chur.app.vault

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.po4yka.chur.app.ContentIndexState
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.LocalChurMotion

@Composable
internal fun ContentIndexControls(state: ContentIndexState, actions: VaultActions) {
    if (!state.available) return
    var expanded by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val colors = LocalChurColors.current
    val motion = LocalChurMotion.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.testTag("content-index-details")
            .semantics { stateDescription = if (expanded) utilityText("Expanded", "Развёрнуто") else utilityText("Collapsed", "Свёрнуто") }) {
            Text(utilityText("Local content search", "Поиск по содержимому на устройстве"))
        }
        if (state.running) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = ChurSpacing.two))
            if (state.clearing) Text(utilityText("Clearing content index…", "Очистка поискового индекса…"), style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted)
            Text(utilityText(
                "${state.indexed} indexed · ${state.partial} partial · ${state.failed} need retry",
                "Обработано: ${state.indexed} · Частично: ${state.partial} · Ошибок: ${state.failed}",
            ) +
                if (state.pages > 0) utilityText(" · Page ${state.page} of ${state.pages}", " · Страница ${state.page} из ${state.pages}") else "",
                style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            if (!state.clearing) TextButton(onClick = actions.onCancelContentIndex, enabled = !state.stopping,
                modifier = Modifier.testTag("content-index-cancel")) {
                Text(if (state.stopping) utilityText("Stopping…", "Остановка…") else utilityText("Stop indexing", "Остановить индексацию"))
            }
        } else {
            state.message?.let { message ->
                Text(message, style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            }
            if (state.message != null || state.partial > 0 || state.failed > 0) {
                Text(utilityText(
                    "${state.indexed} indexed · ${state.partial} partial · ${state.failed} need retry",
                    "Обработано: ${state.indexed} · Частично: ${state.partial} · Ошибок: ${state.failed}",
                ),
                    style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            }
        }
        AnimatedVisibility(visible = expanded,
            enter = fadeIn(tween(motion.stateDurationMillis)), exit = fadeOut(tween(motion.stateDurationMillis))) {
            Column {
                Text(utilityText(
                    "Local OCR for photos, PDFs, and UTF-8 text. The index stays encrypted. OCR can miss words.",
                    "Текст на фото, в PDF и файлах UTF-8 распознаётся на устройстве. Индекс зашифрован. Распознавание может пропускать слова.",
                ),
                    style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
                if (!state.running) {
                    TextButton(onClick = actions.onIndexContent, modifier = Modifier.testTag("content-index-start")) {
                        Text(utilityText("Index new items and retry failures", "Обработать новые файлы и повторить неудачные попытки"))
                    }
                    TextButton(onClick = { options = true }, modifier = Modifier.testTag("content-index-options")) {
                        Text(utilityText("Index options", "Параметры индекса"))
                    }
                }
            }
        }
    }
    if (options) PrivateAlertDialog(
        onDismissRequest = { options = false },
        title = { Text(utilityText("Content index", "Поисковый индекс")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(utilityText(
                    "Photos and PDF pages use local English and Russian OCR. Text files must use UTF-8. PDFs are limited to 32 MiB and 100 pages; extracted text is limited to 256 KiB per item. Partial results are marked in the scan summary. Other file formats are skipped.",
                    "Текст на фото и страницах PDF распознаётся на устройстве на русском и английском. Для текстовых файлов нужна кодировка UTF-8. Ограничения PDF — 32 МиБ и 100 страниц, извлечённого текста — 256 КиБ на объект. Неполные результаты отмечаются в сводке. Другие форматы пропускаются.",
                ))
                TextButton(onClick = { options = false; actions.onRebuildContentIndex() }) { Text(utilityText("Rebuild all supported items", "Заново обработать все поддерживаемые файлы")) }
                TextButton(onClick = { options = false; clear = true }) { Text(utilityText("Clear content index", "Очистить поисковый индекс")) }
            }
        },
        confirmButton = { TextButton(onClick = { options = false }) { Text(utilityText("Close", "Закрыть")) } },
    )
    if (clear) PrivateAlertDialog(
        onDismissRequest = { clear = false },
        title = { Text(utilityText("Clear content index?", "Очистить поисковый индекс?")) },
        text = { Text(utilityText(
            "This removes recognized text from content search. Your files, filenames, captions, and tags remain available. You can rebuild the index later.",
            "Распознанный текст исчезнет из поиска. Файлы, их названия, подписи и метки останутся. Индекс можно создать заново.",
        )) },
        confirmButton = { TextButton(onClick = { clear = false; actions.onClearContentIndex() }) { Text(utilityText("Clear index", "Очистить индекс")) } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text(utilityText("Cancel", "Отмена")) } },
    )
}
