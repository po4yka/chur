package dev.po4yka.chur.app.publicshell

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.spirit.*
import dev.po4yka.chur.app.onboarding.*
import dev.po4yka.chur.app.theme.LocalChurMotion
import dev.po4yka.chur.app.theme.SettingsGlyph
import dev.po4yka.chur.app.PublicShell
import dev.po4yka.chur.app.notes.Disclosure
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PetScreen(onOpenSettings: () -> Unit, onSubmitCode: (String) -> Boolean,
              inputEpoch: Long = 0L, onNavigationBusy: (Boolean) -> Unit = {},
              showFirstWriteDisclosure: Boolean = false, onAcknowledgeDisclosure: () -> Unit = {}) {
    val guide = LocalGuide.current
    val guideToken = guide?.session?.collectAsState()?.value?.token
    val size = 144.dp
    val density = LocalDensity.current
    val sizePx = with(density) { size.toPx() }
    val reduced = LocalChurMotion.current.reducedMotion
    val store = LocalPublicUtilities.current
    val restored = remember(store) { runCatching { store.petRest() } }
    var rest by remember(store) { mutableStateOf(restored.getOrElse { PetRest() }) }
    var storageFailed by remember(store) { mutableStateOf(restored.isFailure) }
    var pet by remember(store) {
        val initial = PetState()
        mutableStateOf(if (rest.sleeping) initial.copy(activity = PetActivity.SLEEP,
            interaction = initial.interaction.copy(render = initial.interaction.render.copy(clip = "sleep_loop"))) else initial)
    }
    var room by remember { mutableStateOf(false) }
    var placed by remember { mutableStateOf(false) }
    var sceneSize by remember { mutableStateOf(IntSize.Zero) }
    var offered by remember { mutableStateOf(false) }
    var toy by remember { mutableStateOf(Offset.Zero) }
    var treat by remember { mutableFloatStateOf(0f) }
    var hand by remember(inputEpoch) { mutableStateOf<OfferedHand?>(null) }
    var treatSerial by remember { mutableIntStateOf(0) }
    var consentGiven by remember(store) { mutableStateOf(false) }
    val canSave = !showFirstWriteDisclosure || consentGiven
    var pendingSleep by remember(inputEpoch, store) { mutableStateOf<(() -> Unit)?>(null) }
    val focused = LocalWindowInfo.current.isWindowFocused
    var timerOpen by remember(inputEpoch) { mutableStateOf(false) }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // Only the activity is read at this level, so drags and toy steps recompose the scene, not the whole screen.
    val activity by remember { derivedStateOf { pet.activity } }
    val disposition by remember { derivedStateOf { pet.disposition } }
    val sleeping = activity == PetActivity.SLEEP
    val greetLabel = utilityText("Greet Chur", "Погладить Чура")
    val resetLabel = utilityText("Reset position", "Вернуть на место")
    val moveLabel = utilityText("Move Chur", "Переместить Чура")
    val sleepLabel = utilityText(if (sleeping) "Wake" else "Sleep", if (sleeping) "Разбудить" else "Сон")
    val timerLabel = utilityText("Sleep timer", "Таймер сна")
    val handLabel = utilityText("Offer hand", "Протянуть руку")
    fun offerHand(point: Offset, fromButton: Boolean) {
        val next = pet.act(PetAction.OFFER_HAND)
        if (next.activity != PetActivity.NUZZLE || pet.activity == PetActivity.NUZZLE) return
        val side = if (point.x >= pet.interaction.x + sizePx / 2) 1f else -1f
        hand = OfferedHand(point, side, fromButton)
        pet = next
    }
    fun offerBesidePet() {
        val i = pet.interaction
        val dx = if (i.x <= i.maxX / 2) sizePx * .8f else -sizePx * .8f
        val dy = if (i.y <= i.maxY / 2) sizePx * .35f else -sizePx * .35f
        offerHand(Offset((i.x + sizePx / 2 + dx).coerceIn(0f, i.maxX + sizePx),
            (i.y + sizePx / 2 + dy).coerceIn(0f, i.maxY + sizePx)), fromButton = true)
    }
    fun releaseHand() { hand = null; pet = pet.releaseHand() }
    fun event(step: GuideStep) { guide?.event(step, guideToken) }
    fun act(action: PetAction) { pet = pet.act(action) }
    fun updateRest(next: PetRest, save: Boolean) {
        rest = next
        if (save) {
            storageFailed = try { store.savePetRest(next); false } catch (_: Exception) { true }
        }
    }
    fun setSleep(sleep: Boolean, minutes: Int? = null) {
        fun apply() {
            val now = Clock.System.now().toEpochMilliseconds()
            updateRest(PetRest(sleep, minutes?.let { now + it * 60_000L }, PetRest.utcDay(now)), save = true)
            if ((pet.activity == PetActivity.SLEEP) != sleep) act(PetAction.SLEEP)
            event(GuideStep.PET_SLEEP)
        }
        if (canSave) apply() else pendingSleep = ::apply
    }
    // The clock is checked again on focus. The app does not schedule an alarm or service.
    LaunchedEffect(store, focused, canSave, rest.wakeAtMs, inputEpoch) {
        if (!focused) return@LaunchedEffect
        val now = Clock.System.now().toEpochMilliseconds()
        val today = PetRest.utcDay(now)
        if (!rest.sleeping && pet.activity == PetActivity.REST && rest.longAbsence(now)) act(PetAction.GREET)
        if (canSave && !rest.napEnded(now) && rest.day != today) updateRest(rest.copy(day = today), save = true)
        val deadline = rest.wakeAtMs ?: return@LaunchedEffect
        while (rest.wakeAtMs == deadline) {
            val current = Clock.System.now().toEpochMilliseconds()
            if (rest.napEnded(current)) {
                updateRest(PetRest(day = PetRest.utcDay(current)), save = canSave)
                if (pet.activity == PetActivity.SLEEP) act(PetAction.SLEEP)
                break
            }
            delay(deadline - current)
        }
    }
    val busy = timerOpen || pendingSleep != null
    DisposableEffect(busy) { onNavigationBusy(busy); onDispose { onNavigationBusy(false) } }
    LaunchedEffect(sleeping, pet.interaction.maxX, pet.interaction.maxY, reduced) {
        if (!sleeping || !room) return@LaunchedEffect
        val start = Offset(pet.interaction.x, pet.interaction.y)
        val bed = petSleepCorner(pet.interaction.maxX, pet.interaction.maxY)
        fun settle(fraction: Float) {
            val position = start + (bed - start) * fraction
            pet = pet.copy(interaction = pet.interaction.copy(x = position.x, y = position.y))
        }
        if (reduced || start == bed) settle(1f) else animate(0f, 1f, animationSpec = tween(420)) { value, _ -> settle(value) }
    }
    LaunchedEffect(reduced) { pet = pet.copy(interaction = pet.interaction.motion(reduced)) }
    LaunchedEffect(inputEpoch) { pet = pet.copy(interaction = pet.interaction.up(true)); if (pet.activity == PetActivity.TOY) act(PetAction.TOY) }
    LaunchedEffect(activity, disposition) {
        if (activity == PetActivity.REST && disposition != PetDisposition.CALM) {
            delay(8_000)
            pet = pet.copy(disposition = PetDisposition.CALM)
        }
    }
    LaunchedEffect(hand, activity, reduced, inputEpoch) {
        if (activity != PetActivity.NUZZLE) return@LaunchedEffect
        val offered = hand ?: run { pet = pet.releaseHand(); return@LaunchedEffect }
        val start = Offset(pet.interaction.x, pet.interaction.y)
        val destination = offered.point - Offset(sizePx * (.5f + offered.side * .17f), sizePx * .45f)
        fun approach(fraction: Float) {
            val i = pet.interaction
            val at = start + (destination - start) * fraction
            pet = pet.copy(interaction = i.copy(x = at.x.coerceIn(0f, i.maxX), y = at.y.coerceIn(0f, i.maxY)))
        }
        if (reduced) approach(1f)
        else animate(0f, 1f, animationSpec = tween(470)) { value, _ -> approach(value) }
        if (offered.fromButton) { delay(1_600); releaseHand() }
    }
    LaunchedEffect(treatSerial, activity, reduced) {
        if (activity != PetActivity.TREAT) return@LaunchedEffect
        treat = 0f
        if (!reduced) animate(0f, 1f, animationSpec = tween(disposition.treatDurationMs, easing = LinearEasing)) { value, _ -> treat = value }
        else { treat = .5f; delay(disposition.treatDurationMs.toLong()) }
        pet = pet.settleTreat()
        event(GuideStep.PET_TREAT)
    }
    val idle by remember { derivedStateOf { pet.activity == PetActivity.REST && !pet.interaction.pressed } }
    val mayOffer = idle && room && !busy && guideToken == null && focused
    OfferFirefly(mayOffer, reduced, sceneSize, sizePx, inputEpoch,
        petCenter = { Offset(pet.interaction.x + sizePx / 2, pet.interaction.y + sizePx / 2) },
        onNotice = {
            val current = pet.interaction
            pet = pet.copy(interaction = current.copy(render = current.render.copy(
                clip = "notice", clipSerial = current.render.clipSerial + 1)))
        },
        onFlight = { toy = it },
        onOffering = { offered = it })
    fun playWithFirefly() {
        if (!offered) toy = pet.toyOffer(sizePx).let { (x, y) -> Offset(x, y) }
        offered = false
        act(PetAction.TOY)
    }
    LaunchedEffect(activity, reduced, sizePx) {
        if (activity == PetActivity.TOY) {
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val destination = toy
                val target = Offset((destination.x - sizePx / 2).coerceIn(0f, pet.interaction.maxX),
                    (destination.y - sizePx / 2).coerceIn(0f, pet.interaction.maxY))
                pet = pet.follow(target.x, target.y, (now - last) / 1e9f)
                last = now
                val delta = Offset(pet.interaction.x, pet.interaction.y) - target
                if (delta.getDistance() < 1f || reduced) {
                    event(GuideStep.PET_TOY)
                    snapshotFlow { toy }.first { it != destination }
                    last = withFrameNanos { it }
                }
            }
        }
    }
    if (timerOpen) SleepTimerDialog(onSubmitCode = onSubmitCode, onStart = { setSleep(true, it) },
        onClose = { timerOpen = false })
    pendingSleep?.let { applySleep ->
        AlertDialog(onDismissRequest = { pendingSleep = null },
            title = { Text(utilityText("Data storage", "Хранение данных")) },
            text = { Text(Disclosure.storage(PublicShell.PET)) },
            confirmButton = { TextButton(onClick = {
                consentGiven = true
                onAcknowledgeDisclosure()
                pendingSleep = null
                applySleep()
            }) { Text(utilityText("Got it", "Понятно")) } },
            dismissButton = { TextButton(onClick = { pendingSleep = null }) { Text(utilityText("Cancel", "Отмена")) } })
    }
    Scaffold(topBar = { TopAppBar(title = { Text(utilityText("Chur", "Чур")) }, actions = {
        IconButton(onClick = onOpenSettings) { Icon(SettingsGlyph, utilityText("Settings", "Настройки")) }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged {
                sceneSize = it
                room = it.width >= sizePx && it.height >= sizePx
                toy = Offset(toy.x.coerceIn(0f, it.width.toFloat()), toy.y.coerceIn(0f, it.height.toFloat()))
                pet = pet.copy(interaction = pet.interaction.bounds(it.width.toFloat(), it.height.toFloat(), sizePx).up(true))
                if (!placed && room) {
                    val position = if (sleeping || restored.getOrNull()?.sleeping == true) petSleepCorner(pet.interaction.maxX, pet.interaction.maxY)
                        else Offset(pet.interaction.maxX / 2, pet.interaction.maxY / 2)
                    pet = pet.copy(interaction = pet.interaction.copy(x = position.x, y = position.y))
                    toy = Offset(it.width / 2f, it.height / 2f); placed = true
                }
            }.offerHandGesture(room && !busy && focused && (activity == PetActivity.REST || activity == PetActivity.NUZZLE),
                inputEpoch, sizePx, petCentre = { Offset(pet.interaction.x + sizePx / 2, pet.interaction.y + sizePx / 2) },
                offer = { offerHand(it, fromButton = false) }, release = ::releaseHand)
                .pointerInput(inputEpoch, sizePx) {
                awaitEachGesture {
                    // Read the current activity inside the gesture. Accepting an offer must keep the same drag.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (offered && pet.activity == PetActivity.REST &&
                        abs(down.position.x - toy.x) <= 24.dp.toPx() &&
                        abs(down.position.y - toy.y) <= 24.dp.toPx()) {
                        offered = false
                        act(PetAction.TOY)
                    } else if (pet.activity != PetActivity.TOY) return@awaitEachGesture
                    fun place(point: Offset) {
                        toy = Offset(point.x.coerceIn(0f, this@pointerInput.size.width.toFloat()),
                            point.y.coerceIn(0f, this@pointerInput.size.height.toFloat()))
                    }
                    place(down.position)
                    down.consume()
                    while (pet.activity == PetActivity.TOY) {
                        val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                        val current = changes.firstOrNull { it.id == down.id } ?: break
                        if (hasSecondarySpiritPointer(down.id.value, changes.filter { it.pressed }.map { it.id.value }) || !current.pressed) break
                        place(current.position)
                        current.consume()
                    }
                }
            }) {
                PetHabitat(sizePx, Modifier.matchParentSize())
                if (room) Box(Modifier.absoluteOffset { IntOffset(pet.interaction.x.roundToInt(), pet.treatY(treat, sizePx).roundToInt()) }
                    .size(size).guideTarget("pet").onGloballyPositioned { coordinates[0] = it }
                    .semantics {
                        contentDescription = if (sleeping) utilityText("Chur is sleeping", "Чур спит") else utilityText("Chur companion", "Питомец Чур")
                        if (activity == PetActivity.NUZZLE) {
                            stateDescription = utilityText("Leaning against your hand", "Прижался к руке")
                        } else if (activity == PetActivity.TREAT) {
                            stateDescription = when (disposition) {
                                PetDisposition.DROWSY -> utilityText("Slowly reaching for the treat", "Сонно тянется за угощением")
                                PetDisposition.PLAYFUL -> utilityText("Leaping for the treat", "Ловит угощение на лету")
                                PetDisposition.CALM -> utilityText("Taking the treat", "Берёт угощение")
                            }
                        }
                        if (activity == PetActivity.REST || activity == PetActivity.TREAT) {
                            onClick(greetLabel) { pet = pet.copy(interaction = pet.interaction.tap()); event(GuideStep.PET_GREET); true }
                            customActions = listOf(
                                CustomAccessibilityAction(resetLabel) { pet = pet.copy(interaction = pet.interaction.up(true).copy(x = pet.interaction.maxX / 2, y = pet.interaction.maxY / 2)); true },
                                CustomAccessibilityAction(moveLabel) {
                                    val moved = pet.moveToFarEdge()
                                    if (moved == pet) return@CustomAccessibilityAction false
                                    pet = moved
                                    event(GuideStep.PET_MOVE)
                                    true
                                })
                        }
                    // guideToken is a key: a running gesture loop otherwise keeps the token it started with.
                    }.pointerInput(activity == PetActivity.REST || activity == PetActivity.TREAT, sizePx, guideToken) {
                        if (activity == PetActivity.REST || activity == PetActivity.TREAT) awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (down.isConsumed) return@awaitEachGesture
                            val point = coordinates[0]?.takeIf { it.isAttached }?.localToRoot(down.position) ?: return@awaitEachGesture
                            pet = pet.copy(interaction = pet.interaction.down(point.x, point.y, down.uptimeMillis)); down.consume()
                            try {
                                while (true) {
                                    val changes = awaitPointerEvent().changes
                                    val change = changes.firstOrNull { it.id == down.id }
                                    if (change == null || change.isConsumed || hasSecondarySpiritPointer(down.id.value, changes.filter { it.pressed }.map { it.id.value })) break
                                    if (!change.pressed) {
                                        val moved = pet.interaction.dragging
                                        pet = pet.copy(interaction = pet.interaction.up())
                                        event(if (moved) GuideStep.PET_MOVE else GuideStep.PET_GREET); change.consume(); break
                                    }
                                    val current = coordinates[0]?.takeIf { it.isAttached }?.localToRoot(change.position) ?: break
                                    pet = pet.copy(interaction = pet.interaction.move(current.x, current.y, viewConfiguration.touchSlop, change.uptimeMillis, sizePx))
                                    change.consume()
                                }
                            } finally { pet = pet.copy(interaction = pet.interaction.up(true)) }
                        }
                    }) {
                    SpiritSurface(pet.interaction.render, Modifier.fillMaxSize().graphicsLayer {
                        if (activity == PetActivity.NUZZLE) {
                            rotationZ = (hand?.side ?: 0f) * 9f
                        } else if (offered && !reduced) {
                            val dx = toy.x - (pet.interaction.x + sizePx / 2)
                            rotationZ = (dx / sizePx).coerceIn(-1f, 1f) * 6f
                        } else rotationZ = 0f
                    })
                }
                if (activity == PetActivity.TOY || activity == PetActivity.TREAT) Canvas(Modifier.fillMaxSize()) {
                    val end = Offset(pet.interaction.x + sizePx / 2, pet.treatY(treat, sizePx) + sizePx * .43f)
                    val start = Offset(this.size.width / 2, this.size.height - 24.dp.toPx())
                    val flight = if (reduced) 1f else (treat * 1.5f).coerceAtMost(1f)
                    if (activity == PetActivity.TOY) drawFirefly(toy)
                    else drawCircle(Color(0xFFFFC45C), 9.dp.toPx(), start + (end - start) * flight)
                }
                if (offered && mayOffer) {
                    FireflyTarget(toy, onPlay = ::playWithFirefly)
                }
                if (!room) Text(utilityText("More room is needed to show Chur. The controls still work.", "Для Чура нужно больше места. Кнопки по-прежнему работают."), Modifier.padding(16.dp))
            }
            if (storageFailed) Text(utilityText("Pet state is unavailable on this device. You can still play.",
                "Не удаётся прочитать или сохранить состояние питомца. Вы можете продолжить игру."),
                Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !sleeping, modifier = Modifier.guideTarget("treat"), onClick = { act(PetAction.TREAT); treatSerial++ }) { Text(utilityText("Treat", "Угостить")) }
                TextButton(enabled = !sleeping, modifier = Modifier.guideTarget("toy"), onClick = {
                    playWithFirefly()
                }) { Text(when {
                    activity == PetActivity.TOY -> utilityText("Put toy away", "Убрать игрушку")
                    offered && mayOffer -> utilityText("Play", "Поиграть")
                    else -> utilityText("Toy", "Игрушка")
                }) }
                // TextButton has no long press, so match its role, shape, and text style by hand.
                Row(Modifier.guideTarget("sleep").clip(ButtonDefaults.textShape).combinedClickable(
                    role = Role.Button,
                    onClick = { setSleep(!sleeping) },
                    onLongClickLabel = timerLabel, onLongClick = { timerOpen = true },
                ).semantics {
                    customActions = listOf(CustomAccessibilityAction(timerLabel) { timerOpen = true; true })
                }.heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.primary)
                    Text("☾ ", Modifier.clearAndSetSemantics {}, style = style)
                    Text(sleepLabel, style = style)
                }
                TextButton(enabled = room && activity == PetActivity.REST, onClick = ::offerBesidePet) { Text(handLabel) }
            }
        }
    }
}
