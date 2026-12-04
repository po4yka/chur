package dev.po4yka.chur.app.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import dev.po4yka.chur.app.ActiveOperation
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import dev.po4yka.chur.app.onboarding.GuideLessonVariant
import dev.po4yka.chur.app.onboarding.guideTarget
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.secretKeyboardOptions
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.churOutlinedTextFieldColors

@Composable
fun CreateVaultScreen(
    busy: Boolean,
    error: String?,
    onCreate: (password: String, offerRecovery: Boolean) -> Unit,
    onCancel: () -> Unit,
    onRestore: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null,
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var usePin by remember { mutableStateOf(false) }
    var offerRecovery by remember { mutableStateOf(true) }
    var confirmationFocused by remember { mutableStateOf(false) }
    var confirmationChecked by remember { mutableStateOf(false) }
    val colors = LocalChurColors.current
    val matching = password.isNotEmpty() && password == confirmation &&
        (if (usePin) isValidVaultPin(password) else isAcceptableNewPassword(password))
    val confirmationMismatch = confirmationChecked && confirmation.isNotEmpty() && password != confirmation
    val confirmationHint = when {
        confirmationMismatch -> if (usePin) utilityText("PINs do not match.", "ПИН-коды не совпадают.") else utilityText("Passwords do not match.", "Пароли не совпадают.")
        matching -> if (usePin) utilityText("PINs match. Ready to create vault.", "ПИН-коды совпадают. Можно создать хранилище.") else utilityText("Passwords match. Ready to create vault.", "Пароли совпадают. Можно создать хранилище.")
        usePin -> utilityText(
            "Enter the same 12–20 digit PIN in both fields to enable Create vault.",
            "Введите один и тот же ПИН-код из 12–20 цифр в оба поля, чтобы создать хранилище.",
        )
        else -> utilityText(
            "Enter the same password of at least 12 characters in both fields to enable Create vault.",
            "Введите один и тот же пароль длиной от 12 символов в оба поля, чтобы создать хранилище.",
        )
    }
    Surface(color = colors.canvas, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(ChurSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.three),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(ChurSpacing.three),
            ) {
                onHide?.let { hide ->
                    TextButton(onClick = hide) { Text(utilityText("Lock and hide", "Заблокировать и скрыть")) }
                }
                Text(utilityText("Create a vault", "Создать хранилище"), style = MaterialTheme.typography.headlineSmall)
                Text(
                    utilityText(
                        "A vault keeps photos, video, and audio on this device, encrypted. " +
                            "There is no server copy and no support path: if you lose the " +
                            "${if (usePin) "PIN" else "password"} and the recovery phrase, the contents are gone.",
                        "Хранилище шифрует фотографии, видео и аудио на этом устройстве. " +
                            "Копии на сервере нет, и поддержка не сможет вернуть доступ: если вы потеряете " +
                            "${if (usePin) "ПИН-код" else "пароль"} и фразу восстановления, содержимое будет утрачено.",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkMuted,
                )
                TextButton(
                    onClick = {
                        usePin = !usePin
                        password = ""
                        confirmation = ""
                        confirmationChecked = false
                    },
                    enabled = !busy,
                ) {
                    Text(if (usePin) utilityText("Use a password instead", "Использовать пароль") else utilityText("Use a PIN instead", "Использовать ПИН-код"))
                }
                if (usePin) {
                    Text(
                        utilityText(
                            "Choose 12–20 digits. This vault PIN is separate from your device PIN.",
                            "Введите от 12 до 20 цифр. ПИН-код хранилища не связан с кодом устройства.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }
                OutlinedTextField(
                    colors = churOutlinedTextFieldColors(),
                    value = password,
                    onValueChange = {
                        if (!usePin || (it.length <= 20 && it.all { digit -> digit in '0'..'9' })) {
                            password = it
                        }
                    },
                    singleLine = true,
                    enabled = !busy,
                    label = { Text(if (usePin) utilityText("PIN", "ПИН-код") else utilityText("Password", "Пароль")) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = secretKeyboardOptions(pin = usePin, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    colors = churOutlinedTextFieldColors(),
                    value = confirmation,
                    onValueChange = {
                        if (!usePin || (it.length <= 20 && it.all { digit -> digit in '0'..'9' })) {
                            confirmation = it
                            confirmationChecked = false
                        }
                    },
                    singleLine = true,
                    enabled = !busy,
                    label = { Text(if (usePin) utilityText("Repeat PIN", "Повторите ПИН-код") else utilityText("Repeat password", "Повторите пароль")) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = secretKeyboardOptions(pin = usePin),
                    isError = confirmationMismatch,
                    supportingText = { Text(confirmationHint) },
                    modifier = Modifier.fillMaxWidth().onFocusChanged { focus ->
                        if (confirmationFocused && !focus.isFocused) confirmationChecked = true
                        confirmationFocused = focus.isFocused
                    },
                )
                Column(verticalArrangement = Arrangement.spacedBy(ChurSpacing.one)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(
                                value = offerRecovery,
                                enabled = !busy,
                                role = Role.Checkbox,
                                onValueChange = { offerRecovery = it },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = offerRecovery,
                            onCheckedChange = null,
                            enabled = !busy,
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.accent,
                                checkmarkColor = colors.onInk,
                            ),
                        )
                        Text(utilityText("Create a recovery phrase", "Создать фразу восстановления"), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        text = if (offerRecovery) {
                            utilityText(
                                "You will see 24 words once. Write them down and keep them offline.",
                                "Вы увидите 24 слова только один раз. Запишите их и храните вне сети.",
                            )
                        } else {
                            utilityText(
                                "Without a recovery phrase, a forgotten ${if (usePin) "PIN" else "password"} cannot be " +
                                    "recovered. You can set one up later in Settings. Chur asks for your " +
                                    "screen lock first.",
                                "Без фразы восстановления вы не сможете восстановить забытый ${if (usePin) "ПИН-код" else "пароль"}. " +
                                    "Фразу можно настроить позже в настройках. Сначала Чур попросит подтвердить личность " +
                                    "с помощью блокировки экрана.",
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }
                FormMessage(error)
                Button(
                    onClick = { onCreate(password, offerRecovery) },
                    enabled = !busy && matching,
                    modifier = Modifier.fillMaxWidth().guideTarget("create", !busy && matching,
                        if (usePin) GuideLessonVariant.CREATE_PIN else null),
                ) {
                    Text(if (busy) utilityText("Creating", "Создание…") else utilityText("Create vault", "Создать хранилище"))
                }
                if (onRestore != null) {
                    TextButton(onClick = onRestore, enabled = !busy) {
                        Text(utilityText("Restore a backup or archive", "Восстановить резервную копию или архив"))
                    }
                }
                TextButton(onClick = onCancel, enabled = !busy) { Text(utilityText("Not now", "Не сейчас")) }
            }
        }
    }
}

@Composable
fun RecoveryPhraseScreen(
    phrase: String,
    onAcknowledged: () -> Unit,
    onLock: () -> Unit,
    onPanic: () -> Unit,
) {
    val words = remember(phrase) { phrase.split(" ") }
    var step by remember(phrase) { mutableStateOf(PhraseStep.EXPLAIN) }
    val positions = remember(phrase) { words.indices.shuffled().take(CHECKED_WORDS).sorted() }
    val answers = remember(phrase) { mutableStateListOf(*Array(CHECKED_WORDS) { "" }) }
    val colors = LocalChurColors.current
    Surface(color = colors.canvas, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(ChurSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.three),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(ChurSpacing.three),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        utilityText("Your recovery phrase", "Ваша фраза восстановления"),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f).guideTarget("recovery"),
                    )
                    LockControl(onLock = onLock, onPanic = onPanic)
                }
                Text(
                    if (step == PhraseStep.CHECK) utilityText(
                        "Nothing is saved until you confirm the words. If the app locks or " +
                            "you leave it before then, the words are discarded.",
                        "Слова сохраняются только после подтверждения. Если до этого приложение заблокируется " +
                            "или вы из него выйдете, слова будут сброшены.",
                    ) else utilityText(
                        "These 24 words open your vault without the password. You see them " +
                            "once, on this screen. Nothing is saved until you confirm them. If " +
                            "the app locks or you leave it before then, the words are discarded.",
                        "Эти 24 слова открывают хранилище без пароля. Вы увидите их один раз на этом экране. " +
                            "Слова сохраняются только после подтверждения. Если до этого приложение заблокируется " +
                            "или вы из него выйдете, слова будут сброшены.",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkMuted,
                )
                when (step) {
                    PhraseStep.EXPLAIN, PhraseStep.WORDS -> {
                        Text(
                            utilityText(
                                "Write the words on paper, in order. Do not keep them on or beside " +
                                    "this phone while it is unlocked. Do not take a screenshot or copy them.",
                                "Запишите слова на бумаге по порядку. Не храните их на разблокированном устройстве или рядом с ним. " +
                                    "Не делайте снимок экрана и не копируйте слова.",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (step == PhraseStep.EXPLAIN) {
                            Button(onClick = { step = PhraseStep.WORDS }, modifier = Modifier.fillMaxWidth()) {
                                Text(utilityText("Show words", "Показать слова"))
                            }
                        } else {
                            PhraseGrid(words)
                            Button(onClick = { step = PhraseStep.CHECK }, modifier = Modifier.fillMaxWidth()) {
                                Text(utilityText("I have written them down", "Я записал слова"))
                            }
                        }
                    }
                    PhraseStep.CHECK -> {
                        Text(
                            utilityText("To check what you wrote, enter these words from your paper.", "Для проверки введите указанные слова с листа."),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        positions.forEachIndexed { index, position ->
                            val expected = words[position]
                            val answer = answers[index]
                            val wrong = answer.trim().length >= expected.take(MATCHED_LETTERS).length &&
                                !recoveryWordMatches(expected, answer)
                            OutlinedTextField(
                                colors = churOutlinedTextFieldColors(),
                                value = answer,
                                onValueChange = { answers[index] = it },
                                singleLine = true,
                                label = { Text(utilityText("Word ${position + 1}", "Слово ${position + 1}")) },
                                isError = wrong,
                                supportingText = if (wrong) {
                                    { Text(utilityText("Word ${position + 1} does not match.", "Слово ${position + 1} не совпадает.")) }
                                } else {
                                    null
                                },
                                keyboardOptions = secretKeyboardOptions(
                                    imeAction = if (index < positions.lastIndex) ImeAction.Next else ImeAction.Done,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Button(
                            onClick = onAcknowledged,
                            enabled = positions.indices.all { recoveryWordMatches(words[positions[it]], answers[it]) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(utilityText("Continue", "Продолжить"))
                        }
                        TextButton(
                            onClick = { step = PhraseStep.WORDS },
                            modifier = Modifier.padding(bottom = 8.dp),
                        ) {
                            Text(utilityText("Show the words again", "Показать слова ещё раз"))
                        }
                    }
                }
            }
        }
    }
}

private enum class PhraseStep { EXPLAIN, WORDS, CHECK }

private const val CHECKED_WORDS = 3

private const val MATCHED_LETTERS = 4

internal fun recoveryWordMatches(expected: String, typed: String): Boolean =
    typed.trim().lowercase().take(MATCHED_LETTERS) == expected.take(MATCHED_LETTERS)

@Composable
private fun PhraseGrid(words: List<String>) {
    val colors = LocalChurColors.current
    val style = MaterialTheme.typography.bodyLarge
    val cells = remember(words, colors.inkMuted) {
        words.mapIndexed { index, word ->
            buildAnnotatedString {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = colors.inkMuted)) {
                    append("${index + 1}".padStart(2) + ".")
                }
                append(" $word")
            }
        }
    }
    val measurer = rememberTextMeasurer()
    val widest = remember(cells, style, measurer) {
        cells.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
    }
    val density = LocalDensity.current
    Surface(
        color = colors.surfaceSunken,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(modifier = Modifier.padding(ChurSpacing.gutter)) {
            val twoColumns = with(density) { widest.toDp() } * 2 + ChurSpacing.gutter <= maxWidth
            Column(verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                Text("chur-recovery-v1", style = style.copy(fontFamily = FontFamily.Monospace))
                Row(horizontalArrangement = Arrangement.spacedBy(ChurSpacing.gutter)) {
                    cells.chunked(if (twoColumns) cells.size / 2 else cells.size).forEach { column ->
                        Column(
                            modifier = Modifier.weight(1f).semantics { isTraversalGroup = true },
                            verticalArrangement = Arrangement.spacedBy(ChurSpacing.one),
                        ) {
                            column.forEach { Text(it, style = style) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RestoreBackupScreen(
    busy: Boolean,
    preparing: Boolean,
    error: String?,
    cancelled: Boolean,
    operation: ActiveOperation? = null,
    onChoose: (password: String) -> Unit,
    onBack: () -> Unit,
    onCancel: () -> Unit = {},
) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        RestoreArchiveContent(busy, preparing, error, cancelled, operation, onChoose, onBack, onCancel)
    }
}

@Composable
private fun RestoreArchiveContent(
    busy: Boolean,
    preparing: Boolean,
    error: String?,
    cancelled: Boolean,
    operation: ActiveOperation?,
    onChoose: (String) -> Unit,
    onBack: () -> Unit,
    onCancel: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { password = "" } }
    val colors = LocalChurColors.current
    Surface(color = colors.canvas, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(ChurSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.three),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(ChurSpacing.three),
            ) {
                Text(utilityText("Restore a backup or archive", "Восстановить резервную копию или архив"), style = MaterialTheme.typography.headlineSmall)
                Text(
                    utilityText(
                        "Restore creates a separate vault and keeps existing data. " +
                            "If this device cannot add another vault, use an empty installation. " +
                            "To add items to your current vault instead, use Import encrypted archive.",
                        "Восстановление создаёт отдельное хранилище и сохраняет существующие данные. " +
                            "Если на устройстве нельзя добавить хранилище, используйте чистую установку. " +
                            "Чтобы добавить объекты в текущее хранилище, выберите импорт зашифрованного архива.",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkMuted,
                )
                OutlinedTextField(
                    colors = churOutlinedTextFieldColors(),
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    enabled = !busy,
                    label = { Text(utilityText("Archive or backup password", "Пароль архива или резервной копии")) },
                    supportingText = { Text(utilityText(
                        "For a backup, you can also enter its recovery phrase.",
                        "Для резервной копии также подойдёт её фраза восстановления.",
                    )) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = secretKeyboardOptions(),
                    modifier = Modifier.fillMaxWidth(),
                )
                FormMessage(error, color = if (cancelled) colors.inkMuted else colors.error)
                Button(
                    onClick = { val entered = password; password = ""; onChoose(entered) },
                    enabled = !busy && password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().guideTarget("restore", !busy && password.isNotEmpty()),
                ) {
                    Text(if (preparing) utilityText("Opening file", "Открытие файла") else if (busy) utilityText("Restoring", "Восстановление…") else utilityText("Choose backup or archive", "Выбрать копию или архив"))
                }
                if (operation != null) {
                    OperationProgressCard(operation, onCancel)
                } else if (preparing) {
                    TextButton(onClick = onCancel) { Text(utilityText("Cancel", "Отмена")) }
                }
                TextButton(onClick = onBack, enabled = !busy) { Text(utilityText("Back", "Назад")) }
            }
        }
    }
}
