package dev.po4yka.chur.app.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import dev.po4yka.chur.app.privateKeyboardOptions
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.rememberSensitiveCopy
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.churOutlinedTextFieldColors
import dev.po4yka.chur.app.peerCopy
import dev.po4yka.chur.sync.PeerSyncPhase
import dev.po4yka.chur.sync.PeerSyncStatus

/** One foreground connection. Invitations are secrets and are never saved or copied automatically. */
@Composable
internal fun PeerConnectionCard(
    state: PeerSyncStatus,
    invitation: String,
    onEditInvitation: (String) -> Unit,
    onListen: (String) -> Unit,
    onConnect: () -> Unit,
    onStop: () -> Unit,
) {
    var address by remember { mutableStateOf("") }
    val copy = rememberSensitiveCopy()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(ChurSpacing.three), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
            Text(utilityText("Direct device sync", "Прямая синхронизация устройств"), style = MaterialTheme.typography.titleMedium)
            Text(utilityText(
                "No account or service. Keep both vaults open. Use the same local network or another direct route between your devices.",
                "Без учётной записи и сервера. Оставьте оба хранилища открытыми. Подключите устройства к одной локальной сети или обеспечьте другой прямой маршрут между ними.",
            ))
            if (!state.busy) {
                if (state.canApprove) {
                    OutlinedTextField(value = address, onValueChange = { address = it.take(128) },
                        label = { Text(utilityText("This device's IPv4 address", "IPv4-адрес этого устройства")) }, singleLine = true,
                        keyboardOptions = privateKeyboardOptions(), colors = churOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    Button(onClick = { onListen(address) }, enabled = address.isNotBlank()) { Text(utilityText("Create one-time invitation", "Создать одноразовое приглашение")) }
                }
                OutlinedTextField(value = invitation, onValueChange = { onEditInvitation(it.take(256)) },
                    label = { Text(utilityText("Invitation from your other device", "Приглашение с другого устройства")) },
                    keyboardOptions = privateKeyboardOptions(), colors = churOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth(), maxLines = 4)
                if (invitation.isNotEmpty()) TextButton(onClick = { onEditInvitation("") }) { Text(utilityText("Clear invitation", "Очистить приглашение")) }
                Button(onClick = onConnect, enabled = invitation.isNotBlank()) { Text(utilityText("Connect and sync", "Подключить и синхронизировать")) }
            } else {
                state.invitation?.let { code ->
                    Text(utilityText(
                        "Enter this invitation on your other device. Share it only with that device; it expires when you stop or leave the app.",
                        "Введите приглашение на другом устройстве. Оно предназначено только для этого устройства и истекает при остановке подключения или выходе из приложения.",
                    ))
                    Text(code, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { copy(utilityText("Chur sync invitation", "Приглашение Чура к синхронизации"), code) }) { Text(utilityText("Copy invitation", "Скопировать приглашение")) }
                }
                OutlinedButton(onClick = onStop) { Text(utilityText("Stop connection", "Остановить соединение")) }
            }
            (state.failure?.let(::peerCopy) ?: state.phase?.let { peerStatusText(it, state) })?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

private fun peerStatusText(phase: PeerSyncPhase, state: PeerSyncStatus): String = when (phase) {
    PeerSyncPhase.APPROVAL_VERIFIED -> utilityText(
        "Approval verified. Connect directly to the approving device to finish pairing.",
        "Подтверждение проверено. Для завершения сопряжения подключитесь напрямую к устройству, которое одобрило запрос.",
    )
    PeerSyncPhase.PREPARING -> utilityText(
        "Preparing direct connection…",
        "Подготовка прямого соединения…",
    )
    PeerSyncPhase.WAITING -> utilityText(
        "Waiting for the other device. Keep both apps open.",
        "Ожидание другого устройства. Оставьте оба приложения открытыми.",
    )
    PeerSyncPhase.SYNCING -> utilityText(
        "Synchronizing directly…",
        "Прямая синхронизация…",
    )
    PeerSyncPhase.SYNCED -> utilityText(
        "Synced directly with the other device.",
        "Синхронизация с другим устройством завершена.",
    )
    PeerSyncPhase.PARTIAL -> utilityText(
        "Sync incomplete. Pending changes: ${state.pendingChanges}. Unavailable originals: ${state.missingOriginals}.",
        "Синхронизация неполная. Изменений в ожидании: ${state.pendingChanges}. Недоступно оригиналов: ${state.missingOriginals}.",
    )
    PeerSyncPhase.STOPPED -> utilityText(
        "Connection stopped.",
        "Соединение остановлено.",
    )
}
