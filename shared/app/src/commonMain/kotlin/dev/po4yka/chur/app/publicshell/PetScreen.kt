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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PetScreen(onOpenSettings: () -> Unit, onSubmitCode: (String) -> Boolean,
              inputEpoch: Long = 0L, onNavigationBusy: (Boolean) -> Unit = {}) {
    val guide = LocalGuide.current
    val guideToken = guide?.session?.collectAsState()?.value?.token
    val size = 144.dp
    val density = LocalDensity.current
    val sizePx = with(density) { size.toPx() }
    val reduced = LocalChurMotion.current.reducedMotion
    var pet by remember { mutableStateOf(PetState()) }
    var room by remember { mutableStateOf(false) }
    var placed by remember { mutableStateOf(false) }
    var sceneSize by remember { mutableStateOf(IntSize.Zero) }
    var offered by remember { mutableStateOf(false) }
    var toy by remember { mutableStateOf(Offset.Zero) }
    var treat by remember { mutableFloatStateOf(0f) }
    var treatSerial by remember { mutableIntStateOf(0) }
    val sceneScope = rememberCoroutineScope()
    var wakeTimer by remember { mutableStateOf<Job?>(null) }
    var timerOpen by remember(inputEpoch) { mutableStateOf(false) }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // Only the activity is read at this level, so drags and toy steps recompose the scene, not the whole screen.
    val activity by remember { derivedStateOf { pet.activity } }
    val sleeping = activity == PetActivity.SLEEP
    val greetLabel = utilityText("Greet Chur", "Погладить Чура")
    val resetLabel = utilityText("Reset position", "Вернуть на место")
    val moveLabel = utilityText("Move Chur", "Переместить Чура")
    val sleepLabel = utilityText(if (sleeping) "Wake" else "Sleep", if (sleeping) "Разбудить" else "Сон")
    val timerLabel = utilityText("Sleep timer", "Таймер сна")
    fun event(step: GuideStep) { guide?.event(step, guideToken) }
    fun act(action: PetAction) { pet = pet.act(action) }
    DisposableEffect(timerOpen) { onNavigationBusy(timerOpen); onDispose { onNavigationBusy(false) } }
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
    LaunchedEffect(treatSerial) {
        if (treatSerial == 0) return@LaunchedEffect
        treat = 0f
        if (!reduced) animate(0f, 1f, animationSpec = tween(600, easing = LinearEasing)) { value, _ -> treat = value }
        else { treat = 1f; delay(100) }
        pet = pet.settleTreat()
        event(GuideStep.PET_TREAT)
    }
    val idle by remember { derivedStateOf { pet.activity == PetActivity.REST && !pet.interaction.pressed } }
    val mayOffer = idle && room && !timerOpen && guideToken == null && LocalWindowInfo.current.isWindowFocused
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
    if (timerOpen) SleepTimerDialog(onSubmitCode = onSubmitCode, onStart = { minutes ->
        wakeTimer?.cancel()
        if (pet.activity != PetActivity.SLEEP) act(PetAction.SLEEP)
        event(GuideStep.PET_SLEEP)
        wakeTimer = sceneScope.launch {
            delay(minutes * 60_000L)
            if (pet.activity == PetActivity.SLEEP) act(PetAction.SLEEP)
        }
    }, onClose = { timerOpen = false })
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
                    val position = if (sleeping) petSleepCorner(pet.interaction.maxX, pet.interaction.maxY)
                        else Offset(pet.interaction.maxX / 2, pet.interaction.maxY / 2)
                    pet = pet.copy(interaction = pet.interaction.copy(x = position.x, y = position.y))
                    toy = Offset(it.width / 2f, it.height / 2f); placed = true
                }
            }.pointerInput(inputEpoch, sizePx) {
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
                if (room) Box(Modifier.absoluteOffset { IntOffset(pet.interaction.x.roundToInt(), pet.interaction.y.roundToInt()) }
                    .size(size).guideTarget("pet").onGloballyPositioned { coordinates[0] = it }
                    .semantics {
                        contentDescription = if (sleeping) utilityText("Chur is sleeping", "Чур спит") else utilityText("Chur companion", "Питомец Чур")
                        // Mirror touch: a tap only reacts, and the pet ignores direct input while it plays with the toy.
                        if (!sleeping && activity != PetActivity.TOY) {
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
                    }.pointerInput(sleeping, activity == PetActivity.TOY, sizePx, guideToken) {
                        if (!sleeping && activity != PetActivity.TOY) awaitEachGesture {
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
                        if (offered && !reduced) {
                            val dx = toy.x - (pet.interaction.x + sizePx / 2)
                            rotationZ = (dx / sizePx).coerceIn(-1f, 1f) * 6f
                        } else rotationZ = 0f
                    })
                }
                if (activity == PetActivity.TOY || activity == PetActivity.TREAT) Canvas(Modifier.fillMaxSize()) {
                    val end = Offset(pet.interaction.x + sizePx / 2, pet.interaction.y + sizePx / 2)
                    val start = Offset(this.size.width / 2, this.size.height - 24.dp.toPx())
                    if (activity == PetActivity.TOY) drawFirefly(toy)
                    else drawCircle(Color(0xFFFFC45C), 9.dp.toPx(), start + (end - start) * treat)
                }
                if (offered && mayOffer) {
                    FireflyTarget(toy, onPlay = ::playWithFirefly)
                }
                if (!room) Text(utilityText("More room is needed to show Chur. The controls still work.", "Для Чура нужно больше места. Кнопки по-прежнему работают."), Modifier.padding(16.dp))
            }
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
                    onClick = { wakeTimer?.cancel(); act(PetAction.SLEEP); event(GuideStep.PET_SLEEP) },
                    onLongClickLabel = timerLabel, onLongClick = { timerOpen = true },
                ).semantics {
                    customActions = listOf(CustomAccessibilityAction(timerLabel) { timerOpen = true; true })
                }.heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.primary)
                    Text("☾ ", Modifier.clearAndSetSemantics {}, style = style)
                    Text(sleepLabel, style = style)
                }
            }
        }
    }
}
