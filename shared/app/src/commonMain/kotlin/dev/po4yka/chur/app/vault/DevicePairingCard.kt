package dev.po4yka.chur.app.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.rememberSensitiveCopy
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.po4yka.chur.app.privateKeyboardOptions
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.churOutlinedTextFieldColors

/** Public pairing codes stay in memory on the protected vault screen. */
data class DevicePairingUiState(
    val devices: List<dev.po4yka.chur.ffi.PairedDevice>? = null,
    val requestCode: String? = null,
    val requestFingerprint: String? = null,
    val inspectedRequestCode: String? = null,
    val inspectedFingerprint: String? = null,
    val approvalReady: Boolean = false,
    val busy: Boolean = false,
)

/** Explicit approval connects a restored vault using signed peer approval. */
@Composable
internal fun DevicePairingCard(
    state: DevicePairingUiState,
    canApprove: Boolean,
    busy: Boolean,
    onPrepare: () -> Unit,
    onInspect: (String) -> Unit,
    onApprove: (String, String) -> Unit,
    onSaveApproval: () -> Unit,
    onOpenApproval: () -> Unit,
    onLoadDevices: () -> Unit,
    onRevokeDevice: (dev.po4yka.chur.ffi.PairedDevice) -> Unit,
    onNavigationBusyChange: (Boolean) -> Unit = {},
) {
    var revoke by remember { mutableStateOf<dev.po4yka.chur.ffi.PairedDevice?>(null) }
    revoke?.let { peer ->
        PrivateAlertDialog(
            onDismissRequest = { revoke = null },
            title = { Text(utilityText("Revoke this device?", "Отозвать доступ устройства?")) },
            text = { Text(utilityText(
                "Device fingerprint: ${peer.fingerprint}\n\nThis device loses new object-key access after peers receive the revocation. Copies it already received cannot be recalled.",
                "Отпечаток устройства: ${peer.fingerprint}\n\nПосле получения отзыва другими устройствами это устройство теряет доступ к новым ключам объектов. Уже полученные копии отозвать невозможно.",
            )) },
            confirmButton = {
                TextButton(onClick = { revoke = null; onRevokeDevice(peer) }, enabled = !busy) { Text(utilityText("Revoke device", "Отозвать доступ")) }
            },
            dismissButton = { TextButton(onClick = { revoke = null }) { Text(utilityText("Cancel", "Отмена")) } },
        )
    }
    var request by remember { mutableStateOf("") }
    val copy = rememberSensitiveCopy()
    var confirmed by remember(request) { mutableStateOf(false) }
    NavigationBusyEffect(request.isNotEmpty() || revoke != null, onNavigationBusyChange)
    val inspectedFingerprint = state.inspectedFingerprint.takeIf {
        request.isNotBlank() && state.inspectedRequestCode == request
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(ChurSpacing.three),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
        ) {
            Text(utilityText("Connect another device", "Подключить другое устройство"), style = MaterialTheme.typography.titleMedium)
            Text(
                utilityText(
                    "Restore an encrypted backup on the new device first. Keep both apps open on a network where they can reach each other. " +
                        "Compare the new device fingerprint on both devices before you approve access to the whole vault.",
                    "Сначала восстановите зашифрованную резервную копию на новом устройстве. Оставьте оба приложения открытыми в сети, где устройства доступны друг другу. " +
                        "Сверьте отпечаток нового устройства на обоих устройствах, прежде чем разрешить доступ ко всему хранилищу.",
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            if (!canApprove) {
                Text(utilityText("On the new device", "На новом устройстве"))
                Button(onClick = onPrepare, enabled = !busy) { Text(utilityText("Create pairing request", "Создать запрос на сопряжение")) }
                state.requestFingerprint?.let { Text(utilityText("New device fingerprint: $it", "Отпечаток нового устройства: $it")) }
                state.requestCode?.let { code ->
                    Text(utilityText("Send this request to your connected device:", "Отправьте этот запрос на подключённое устройство:"))
                    Text(code, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { copy(utilityText("Chur pairing request", "Запрос Чура на сопряжение"), code) }) { Text(utilityText("Copy request", "Скопировать запрос")) }
                }
                Text(utilityText(
                    "Open the encrypted approval file from your connected device then connect directly to finish pairing.",
                    "Откройте зашифрованный файл подтверждения с подключённого устройства, затем установите прямое соединение для завершения сопряжения.",
                ))
                Button(onClick = onOpenApproval, enabled = !busy) {
                    Text(utilityText("Open approval file", "Открыть файл подтверждения"))
                }
            } else {
                Text(utilityText("Paired devices", "Сопряжённые устройства"), style = MaterialTheme.typography.titleSmall)
                Button(onClick = onLoadDevices, enabled = !busy) { Text(utilityText("Refresh devices", "Обновить список устройств")) }
                state.devices?.forEach { peer ->
                    Text(peer.fingerprint, style = MaterialTheme.typography.bodySmall)
                    Text(if (peer.current) utilityText("This device", "Это устройство") else if (peer.active) utilityText("Access active", "Доступ разрешён") else utilityText("Access revoked locally", "Доступ отозван на этом устройстве"))
                    if (!peer.current && peer.active) {
                        Button(onClick = { revoke = peer }, enabled = !busy) {
                            Text(utilityText("Revoke access", "Отозвать доступ"))
                        }
                    }
                }
                Text(utilityText("On the connected device", "На подключённом устройстве"))
                OutlinedTextField(
                    colors = churOutlinedTextFieldColors(),
                    value = request,
                    onValueChange = { request = it.take(PAIRING_CODE_MAX_CHARS) },
                    label = { Text(utilityText("New device pairing request", "Запрос на сопряжение нового устройства")) },
                    keyboardOptions = privateKeyboardOptions(),
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                )
                Button(onClick = { onInspect(request) }, enabled = request.isNotBlank() && !busy) {
                    Text(utilityText("Check new device", "Проверить новое устройство"))
                }
                inspectedFingerprint?.let { fingerprint ->
                    Text(utilityText("New device fingerprint: $fingerprint", "Отпечаток нового устройства: $fingerprint"))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
                        Text(
                            utilityText(
                                "I compared this fingerprint with the new device and approve access to the whole vault.",
                                "Я сверил отпечаток с новым устройством и разрешаю доступ ко всему хранилищу.",
                            ),
                            modifier = Modifier.padding(top = ChurSpacing.two),
                        )
                    }
                    Button(onClick = { onApprove(request, fingerprint) }, enabled = confirmed && !busy) {
                        Text(utilityText("Approve device", "Разрешить доступ"))
                    }
                }
                if (state.approvalReady && inspectedFingerprint != null) {
                    Text(utilityText(
                        "Save the encrypted approval file and send it to the new device.",
                        "Сохраните зашифрованный файл подтверждения и отправьте его на новое устройство.",
                    ))
                    Button(onClick = onSaveApproval, enabled = !busy) { Text(utilityText("Save approval file", "Сохранить файл подтверждения")) }
                }
            }
        }
    }
}

/** Bounds pasted public codes before native canonical decoding. */
internal const val PAIRING_CODE_MAX_CHARS = 1_024
