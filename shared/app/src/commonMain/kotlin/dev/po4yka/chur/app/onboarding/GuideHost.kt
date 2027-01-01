package dev.po4yka.chur.app.onboarding

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.*
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.spirit.SpiritRenderState
import dev.po4yka.chur.app.spirit.SpiritSurface
import dev.po4yka.chur.app.theme.ChurForm
import dev.po4yka.chur.app.theme.ChurPage
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.LocalChurMotion

internal val LocalGuide = staticCompositionLocalOf<GuideCoordinator?> { null }

internal fun Modifier.guideTarget(id: String, enabled: Boolean = true, variant: GuideLessonVariant? = null): Modifier = composed {
    val guide = LocalGuide.current
    val owner = remember(guide, id) { Any() }
    val session = guide?.session?.collectAsState()?.value
    var visible by remember { mutableStateOf(false) }
    SideEffect { guide?.target(owner, id, visible, enabled, variant) }
    DisposableEffect(guide, owner) { onDispose { guide?.releaseTargets(owner) } }
    onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow()
        visible = coordinates.isAttached && bounds.width >= coordinates.size.width - 1 &&
            bounds.height >= coordinates.size.height - 1 && bounds.width > 0 && bounds.height > 0
    }.then(if (visible && enabled && session?.step?.target == id) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small) else Modifier)
}

@Composable
fun GuideHost(controller: ChurController, route: AppRoute, onDockHeight: (Float) -> Unit = {}, content: @Composable () -> Unit) {
    val guide = controller.guide
    val session by guide.session.collectAsState()
    val shell by controller.publicShell.collectAsState()
    val discreet by controller.publicUtilities.discreet.collectAsState()
    val obscured by controller.guideObscured.collectAsState()
    val targets by guide.targets.collectAsState()
    val preferenceError by controller.publicShellError.collectAsState()
    val current = session
    val density = LocalDensity.current.density
    val publicRoute = route == AppRoute.PublicShell || route == AppRoute.PublicSettings
    val introductory = current?.step in listOf(GuideStep.CHOOSE, GuideStep.PRIVACY)
    val show = !obscured && current != null && (current.publicOnly && publicRoute || !current.publicOnly &&
        ((!publicRoute && route != AppRoute.AppUnlock && route != AppRoute.AppRecover) || introductory && !discreet))
    val dock = show && WindowInsets.ime.getBottom(LocalDensity.current) == 0
    DisposableEffect(dock, route) { if (!dock) onDockHeight(0f); onDispose { onDockHeight(0f) } }
    CompositionLocalProvider(LocalGuide provides if (show) guide else null) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val guideHeight = (maxHeight * .4f).coerceAtMost(240.dp)
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    if (show && current?.step == GuideStep.CHOOSE) {
                        Surface(color = LocalChurColors.current.canvas, modifier = Modifier.fillMaxSize()) { ChurForm(Modifier.safeDrawingPadding()) {
                            Text(utilityText("Meet Chur", "Знакомьтесь: Чур"), style = MaterialTheme.typography.headlineSmall)
                            SpiritSurface(SpiritRenderState(clip = "notice", reducedMotion = LocalChurMotion.current.reducedMotion), Modifier.size(120.dp))
                            Text(utilityText("Choose your public app. You can use it without a vault.", "Выберите публичное приложение. Им можно пользоваться без хранилища."))
                            preferenceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            PublicShell.entries.forEach { option ->
                                TextButton(onClick = { controller.chooseInitialShell(option) }) {
                                    Text(if (option == PublicShell.PET) utilityText("Chur the pet", "Питомец Чур") else publicShellLabel(option))
                                }
                            }
                        } }
                    } else content()
                }
                if (dock && current != null) {
                    val step = current.step
                    val target = targets[step.target]
                    val targetVisible = step.target == null || target?.visible == true
                    Surface(tonalElevation = 3.dp, modifier = Modifier.onSizeChanged { onDockHeight(it.height / density) }) {
                        ChurPage(Modifier.heightIn(max = guideHeight).navigationBarsPadding()) {
                            Column(Modifier.fillMaxWidth().padding(vertical = ChurSpacing.two)) {
                                Row(Modifier.weight(1f, fill = false)) {
                                    if (step != GuideStep.CHOOSE && !(route == AppRoute.PublicShell && shell == PublicShell.PET)) {
                                        SpiritSurface(SpiritRenderState(clip = "notice", clipSerial = current.index,
                                            reducedMotion = LocalChurMotion.current.reducedMotion), Modifier.padding(end = ChurSpacing.two).size(ChurSize.target))
                                    }
                                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                        if (step != GuideStep.CHOOSE) {
                                            Text(if (step == GuideStep.PUBLIC_APP) publicAppText(shell) else guideText(step, target?.variant), style = MaterialTheme.typography.bodyMedium)
                                        }
                                        if (!targetVisible) Text(utilityText("Open the matching screen or scroll to the control. You can also skip this step.",
                                            "Откройте нужный экран или прокрутите к элементу. Этот шаг можно пропустить."), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                                    if (step == GuideStep.PRIVACY) Button(onClick = {
                                        guide.event(step, current.token); controller.openVaultEntry()
                                    }) { Text(utilityText("Set up vault", "Настроить хранилище")) }
                                    if (step.informational && step != GuideStep.PRIVACY) Button(enabled = step.target == null || target?.actionable == true,
                                        onClick = { guide.event(step, current.token) }) { Text(utilityText("Got it", "Понятно")) }
                                    TextButton(onClick = {
                                        if (step == GuideStep.CHOOSE) controller.chooseInitialShell(PublicShell.NOTES)
                                        else if (step == GuideStep.PRIVACY) { guide.stop(); if (shell == PublicShell.PET) guide.startPet() }
                                        else guide.skip()
                                    }) {
                                        Text(if (step == GuideStep.CHOOSE) utilityText("Skip and use Notes", "Пропустить и открыть заметки")
                                            else utilityText("Skip step", "Пропустить шаг"))
                                    }
                                    TextButton(onClick = { guide.stop() }, colors = ButtonDefaults.textButtonColors(contentColor = LocalChurColors.current.inkMuted)) { Text(utilityText("Finish tutorial", "Завершить обучение")) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun publicShellLabel(shell: PublicShell): String = utilityText(shell.label, when (shell) {
    PublicShell.NOTES -> "Заметки"
    PublicShell.CALCULATOR -> "Калькулятор"
    PublicShell.CAMERA -> "Камера"
    PublicShell.PET -> "Чур"
})

@Composable
private fun guideText(step: GuideStep, variant: GuideLessonVariant?): String = when (step) {
    GuideStep.PUBLIC_APP, GuideStep.CHOOSE -> ""
    GuideStep.PRIVACY -> utilityText("Public apps are not vault-encrypted. A private vault uses a separate password. Let us set one up, or skip to use only the public app.", "Публичные приложения не зашифрованы хранилищем. У приватного хранилища отдельный пароль. Настроим его или пропустим этот шаг.")
    GuideStep.CREATE -> if (variant == GuideLessonVariant.CREATE_PIN) {
        utilityText("Choose a PIN of 12–20 digits and repeat it. Create the vault, or restore a backup or archive.",
            "Введите PIN-код длиной от 12 до 20 цифр и повторите его. Создайте хранилище или восстановите резервную копию либо архив.")
    } else utilityText("Choose a strong password and repeat it. Create the vault, or restore a backup or archive.", "Задайте надёжный пароль и повторите его. Создайте хранилище или восстановите резервную копию либо архив.")
    GuideStep.RESTORE -> utilityText("Enter the archive password. For a backup, enter its password or recovery phrase. Then choose the file. Restore runs only after your choice. You can cancel or retry; existing data is not replaced.", "Введите пароль архива. Для резервной копии подойдёт её пароль или фраза восстановления. Затем выберите файл. Восстановление начнётся только после выбора. Можно отменить выбор или повторить попытку; существующие данные не заменяются.")
    GuideStep.RESTORE_UNLOCK -> utilityText("The archive is restored. Use normal authentication to open the vault. Restoring a file does not open a private session.", "Архив восстановлен. Пройдите обычную авторизацию, чтобы открыть хранилище. Восстановление файла не открывает приватную сессию.")
    GuideStep.RECOVERY -> utilityText("Keep the recovery words offline, away from this device. Words restore access to an existing vault; they cannot replace a backup or recreate lost files. I cannot read or save them. Complete the screen's confirmation; skipping this tip does not skip that confirmation.", "Храните слова восстановления офлайн, отдельно от устройства. Фраза возвращает доступ к существующему хранилищу; она не заменяет копию и не восстанавливает потерянные файлы. Я не читаю и не сохраняю её. Пройдите подтверждение на экране: пропуск подсказки не отменяет его.")
    GuideStep.IMPORT -> utilityText("In Library, use Import and select a file. This step completes only after it is saved. You can cancel or skip.", "В библиотеке нажмите «Импорт» и выберите файл. Шаг завершится после сохранения. Выбор можно отменить, а шаг — пропустить.")
    GuideStep.OPEN -> utilityText("Open an item in Library. Return to Library after viewing it. If it is empty, skip this step.", "Откройте элемент библиотеки, затем вернитесь назад. Если библиотека пуста, пропустите шаг.")
    GuideStep.SEARCH -> utilityText("Return to Library and open Search. Submit a query to search your files; an empty result is also a result.", "Вернитесь в библиотеку и откройте «Поиск». Выполните поиск; отсутствие совпадений тоже считается результатом.")
    GuideStep.LOCK -> utilityText("Tap Lock to close the vault. Hold it for Lock and hide. Both hide private content immediately. Locking also closes this tutorial; restart it from private Settings.", "Нажмите «Заблокировать», чтобы закрыть хранилище. Удерживайте кнопку, чтобы заблокировать и скрыть его. Приватное содержимое скрывается сразу. Блокировка также закрывает обучение; повтор доступен в приватных настройках.")
    GuideStep.AUTO_LOCK -> utilityText("Open Settings and find Auto-lock. Choose how long an idle vault may remain open. This guide never changes that choice.", "В «Настройках» откройте «Автоблокировка». Здесь задаётся время до блокировки. Проводник не меняет настройку за вас.")
    GuideStep.UNLOCK -> utilityText("In Settings, review Access. A password is portable; device unlock requires a supported, configured device. Recovery needs a previously saved phrase.", "В «Настройках» откройте «Доступ». Пароль переносим; разблокировка устройством требует его поддержки и настройки. Для восстановления нужна ранее сохранённая фраза.")
    GuideStep.BACKUP -> utilityText("Find Write a backup file in Settings. Only an explicit export creates a portable encrypted backup. This guide does not export or restore anything.", "В «Настройках» найдите «Создать резервную копию». Переносимая зашифрованная копия создаётся только при явном экспорте. Проводник ничего не экспортирует и не восстанавливает.")
    GuideStep.DISCREET -> utilityText("Open Public applications in Settings. Choose an app and a transition code. In Chur, hold the moon to enter it. Test the entry and authenticate. Holding Version in About is the fallback.", "Откройте «Публичные приложения» в настройках. Выберите оболочку и код. В «Чуре» удерживайте луну для ввода. Проверьте переход и пройдите авторизацию. Запасной вход — удержание версии в «О приложении».")
    GuideStep.PET_GREET -> utilityText("Tap Chur to greet. There are no needs, scores, or penalties.", "Коснитесь Чура, чтобы погладить. Здесь нет потребностей, счёта и наказаний.")
    GuideStep.PET_MOVE -> utilityText("Tap an open spot to call Chur. Hold to offer your hand. Drag Chur to move it, or use the Move action.", "Коснитесь свободного места, чтобы позвать Чура. Задержите палец, чтобы протянуть руку. Перетащите Чура или выберите действие «Переместить».")
    GuideStep.PET_TREAT -> utilityText("Use Treat to offer a firefly. You never run out of treats.", "Нажмите «Угостить», чтобы предложить огонёк. Угощения не заканчиваются.")
    GuideStep.PET_TOY -> utilityText("Use Toy, then move the firefly. Chur follows it. Press again to put the toy away.", "Нажмите «Игрушка» и двигайте огонёк: Чур следует за ним. Повторное нажатие убирает игрушку.")
    GuideStep.PET_SLEEP -> utilityText("Tap the moon to let Chur sleep. Tap again to wake up, or hold the moon to set a nap timer. Sleep continues between visits.", "Нажмите луну, чтобы Чур уснул. Нажмите ещё раз, чтобы разбудить, или удерживайте луну, чтобы задать таймер сна. Чур продолжает спать между посещениями.")
}


@Composable
private fun publicAppText(shell: PublicShell): String = when (shell) {
    PublicShell.NOTES -> utilityText("Create a note, search, and use More to organize or import. Notes and attachments are not vault-encrypted.", "Создавайте заметки, ищите их, используйте «Ещё» для организации и импорта. Заметки и вложения не зашифрованы хранилищем.")
    PublicShell.CALCULATOR -> utilityText("Use the keypad to calculate. Scientific mode has more functions. History lets you reuse or delete results.", "Вводите вычисления на клавиатуре. Научный режим добавляет функции. В истории можно повторить или удалить результат.")
    PublicShell.CAMERA -> utilityText("Choose Photo or Video, then capture. Open the gallery to view, export, or delete. Photos and videos are not vault-encrypted.", "Выберите фото или видео и начните съёмку. В галерее можно просмотреть, экспортировать или удалить файлы. Фото и видео не зашифрованы хранилищем.")
    PublicShell.PET -> ""
}
