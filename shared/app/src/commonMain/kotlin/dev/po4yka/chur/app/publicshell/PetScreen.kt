package dev.po4yka.chur.app.publicshell

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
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
import dev.po4yka.chur.app.theme.*
import dev.po4yka.chur.app.PublicShell
import dev.po4yka.chur.app.notes.Disclosure
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

@Composable
fun PetScreen(onOpenSettings: () -> Unit, onSubmitCode: (String) -> Boolean,
              inputEpoch: Long = 0L, onNavigationBusy: (Boolean) -> Unit = {},
              showFirstWriteDisclosure: Boolean = false, onAcknowledgeDisclosure: () -> Unit = {}) {
    MaterialTheme(colorScheme = PetColors) {
        PetScene(onOpenSettings, onSubmitCode, inputEpoch, onNavigationBusy, showFirstWriteDisclosure, onAcknowledgeDisclosure)
    }
}

private val PetColors = darkColorScheme(
    background = Color(0xFF323234), onBackground = Color(0xFFD9D7D4),
    primary = Color(0xFFD9D7D4), onPrimary = Color(0xFF262628),
    surface = Color(0xFF323234), surfaceContainerHigh = Color(0xFF403F41),
    surfaceTint = Color.Transparent,
)

private fun petSleepCorner(maxX: Float, maxY: Float) = Offset(maxX * .16f, maxY * .84f)

@Composable
private fun PetScene(onOpenSettings: () -> Unit, onSubmitCode: (String) -> Boolean,
                     inputEpoch: Long, onNavigationBusy: (Boolean) -> Unit,
                     showFirstWriteDisclosure: Boolean, onAcknowledgeDisclosure: () -> Unit) {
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
    var landscape by remember { mutableStateOf(Landscape.HOME) }
    var star by remember(inputEpoch) { mutableIntStateOf(0) }
    var joy by remember { mutableFloatStateOf(1f) }
    var celebration by remember { mutableIntStateOf(0) }
    LaunchedEffect(celebration, reduced) {
        if (celebration == 0) return@LaunchedEffect
        if (reduced) { joy = .3f; delay(850); joy = 1f }
        else animate(0f, 1f, animationSpec = tween(1000)) { value, _ -> joy = value }
    }
    var room by remember { mutableStateOf(false) }
    var placed by remember { mutableStateOf(false) }
    var sceneSize by remember { mutableStateOf(IntSize.Zero) }
    var offered by remember { mutableStateOf(false) }
    var toy by remember { mutableStateOf(Offset.Zero) }
    var treat by remember { mutableFloatStateOf(0f) }
    var visit by remember(inputEpoch) { mutableStateOf<PetVisit?>(null) }
    var sceneTouched by remember(inputEpoch) { mutableStateOf(false) }
    var justPlaced by remember(inputEpoch) { mutableStateOf(false) }
    var treatSerial by remember { mutableIntStateOf(0) }
    var consentGiven by remember(store) { mutableStateOf(false) }
    val canSave = !showFirstWriteDisclosure || consentGiven
    var pendingSleep by remember(inputEpoch, store) { mutableStateOf<(() -> Unit)?>(null) }
    val focused = LocalWindowInfo.current.isWindowFocused
    var timerOpen by remember(inputEpoch) { mutableStateOf(false) }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val activity by remember { derivedStateOf { pet.activity } }
    val disposition by remember { derivedStateOf { pet.disposition } }
    val sleeping = activity == PetActivity.SLEEP
    val greetLabel = utilityText("Greet Chur", "Погладить Чура")
    val resetLabel = utilityText("Reset position", "Вернуть на место")
    val moveLabel = utilityText("Move Chur", "Переместить Чура")
    val sleepLabel = utilityText(if (sleeping) "Wake" else "Sleep", if (sleeping) "Разбудить" else "Сон")
    val timerLabel = utilityText("Sleep timer", "Таймер сна")
    val handLabel = utilityText("Offer hand", "Протянуть руку")
    val callLabel = utilityText("Call Chur", "Позвать Чура")
    fun startVisit(point: Offset, kind: VisitKind) {
        if (pet.activity != PetActivity.REST || pet.interaction.pressed) return
        if (kind == VisitKind.HAND || kind == VisitKind.ACCESSIBLE_HAND) pet = pet.act(PetAction.OFFER_HAND)
        visit = PetVisit(point, kind)
    }
    fun offerBesidePet() {
        val i = pet.interaction
        val dx = if (i.x <= i.maxX / 2) sizePx * .8f else -sizePx * .8f
        val dy = if (i.y <= i.maxY / 2) sizePx * .35f else -sizePx * .35f
        startVisit(Offset((i.x + sizePx / 2 + dx).coerceIn(0f, i.maxX + sizePx),
            (i.y + sizePx / 2 + dy).coerceIn(0f, i.maxY + sizePx)), VisitKind.ACCESSIBLE_HAND)
    }
    fun releaseHand() { visit = null; pet = pet.releaseHand() }
    fun event(step: GuideStep) { guide?.event(step, guideToken) }
    fun act(action: PetAction) { star = 0; visit = null; pet = pet.act(action) }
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
    suspend fun glide(end: Offset, widthsPerSecond: Float, playful: Boolean = false) {
        val start = Offset(pet.interaction.x, pet.interaction.y)
        val path = end - start
        val length = path.getDistance()
        if (length < 1f) return
        val along = path / length
        val normal = Offset(-along.y, along.x)
        val bend = (length * .18f).coerceAtMost(sizePx * .24f)
        val duration = (210 + length / sizePx / widthsPerSecond * 1000).roundToInt()
        var previous = 0f
        animate(0f, 1f, animationSpec = tween(duration, easing = LinearEasing)) { t, _ ->
            val progress = t * t * (3f - 2f * t)
            val u = ((t - .64f) / .36f).coerceIn(0f, 1f)
            val pulse = 4f * u * (1f - u)
            val carry = if (playful) pulse * pulse * sizePx * .13f else 0f
            val point = start + path * progress + normal * (bend * 4f * progress * (1f - progress)) + along * carry
            pet = pet.copy(interaction = pet.interaction.glideTo(point.x, point.y, (t - previous) * duration / 1000f, sizePx))
            previous = t
        }
    }
    LaunchedEffect(sleeping, sceneSize, reduced, focused) {
        if (!sleeping || !room || !focused) return@LaunchedEffect
        val i = pet.interaction
        val bed = petSleepCorner(i.maxX, i.maxY)
        val delta = bed - Offset(i.x, i.y)
        val travelling = delta.getDistance() >= 1f
        if (!travelling && (i.render.clip == "sleep_enter" || i.render.clip == "sleep_loop")) return@LaunchedEffect
        if (travelling && !reduced && i.render.clip != "sleep_loop") {
            pet = pet.look(delta.x, delta.y, notice = true)
            glide(bed, widthsPerSecond = 1.8f)
        }
        val arrived = pet.interaction
        pet = pet.copy(interaction = arrived.copy(x = bed.x, y = bed.y, render = arrived.render.copy(
            lookX = 0f, lookY = 0f, dragX = 0f, dragY = 0f, clip = if (i.render.clip == "sleep_loop") "sleep_loop" else "sleep_enter",
            clipSerial = arrived.render.clipSerial + 1)))
    }
    LaunchedEffect(reduced) { pet = pet.copy(interaction = pet.interaction.motion(reduced)) }
    LaunchedEffect(inputEpoch) {
        pet = pet.releaseHand().look(0f, 0f)
        pet = pet.copy(interaction = pet.interaction.up(true))
        if (pet.activity == PetActivity.TOY) act(PetAction.TOY)
    }
    LaunchedEffect(activity, disposition) {
        if (activity == PetActivity.REST && disposition != PetDisposition.CALM) {
            delay(8_000)
            pet = pet.copy(disposition = PetDisposition.CALM)
        }
    }
    LaunchedEffect(visit, activity, room, sceneSize, focused, busy, reduced) {
        val request = visit ?: return@LaunchedEffect
        val nuzzle = request.kind == VisitKind.HAND || request.kind == VisitKind.ACCESSIBLE_HAND
        if (!room || !focused || busy || activity != (if (nuzzle) PetActivity.NUZZLE else PetActivity.REST)) {
            releaseHand()
            return@LaunchedEffect
        }
        val i = pet.interaction
        val start = Offset(i.x, i.y)
        val delta = request.point - start - Offset(sizePx / 2, sizePx / 2)
        val distance = delta.getDistance()
        val direction = delta / distance.coerceAtLeast(1f)
        pet = pet.look(delta.x, delta.y, notice = !nuzzle)
        val mood = pet.disposition
        val pause = when (mood) {
            PetDisposition.DROWSY -> 340L
            PetDisposition.CALM -> 170L
            PetDisposition.PLAYFUL -> 65L
        }
        val travel = if (nuzzle) delta - Offset(direction.x * sizePx * .16f, -sizePx * .05f)
            else direction * (distance - sizePx * .34f).coerceAtLeast(0f)
        val end = Offset((start.x + travel.x).coerceIn(0f, i.maxX), (start.y + travel.y).coerceIn(0f, i.maxY))
        val path = end - start
        val length = path.getDistance()
        val glanceOnly = request.kind == VisitKind.CALL && distance <= sizePx * .70f
        if (!reduced && !glanceOnly && length > sizePx * .15f) {
            delay(pause)
            val speed = when (mood) {
                PetDisposition.DROWSY -> 1.15f
                PetDisposition.CALM -> 2.1f
                PetDisposition.PLAYFUL -> 3.3f
            }
            glide(end, speed, playful = mood == PetDisposition.PLAYFUL && !nuzzle)
        }
        when (request.kind) {
            VisitKind.STAR -> {
                delay(180)
                if (star == 5) {
                    act(PetAction.GREET)
                    celebration++
                } else {
                    visit = null
                    star++
                }
            }
            VisitKind.HAND -> Unit
            VisitKind.ACCESSIBLE_HAND -> { delay(1_600); releaseHand() }
            else -> {
                if (request.kind == VisitKind.CALL) event(GuideStep.PET_MOVE)
                delay(600)
                val i = pet.interaction
                pet = pet.copy(interaction = i.copy(render = i.render.copy(clip = "idle_soft", lookX = 0f, lookY = 0f)))
                visit = null
            }
        }
    }
    LaunchedEffect(treatSerial, activity, reduced) {
        if (activity != PetActivity.TREAT) return@LaunchedEffect
        treat = 0f
        if (!reduced) animate(0f, 1f, animationSpec = tween(disposition.treatDurationMs, easing = LinearEasing)) { value, _ -> treat = value }
        else { treat = .5f; delay(disposition.treatDurationMs.toLong()) }
        pet = pet.settleTreat()
        celebration++
        event(GuideStep.PET_TREAT)
    }
    val idle by remember { derivedStateOf { pet.activity == PetActivity.REST && !pet.interaction.pressed } }
    val mayOffer = star == 0 && idle && room && !busy && guideToken == null && focused && visit == null && !sceneTouched
    LaunchedEffect(mayOffer, offered, reduced, sceneSize, justPlaced) {
        if (!mayOffer || offered || reduced) return@LaunchedEffect
        delay(if (justPlaced) Random.nextLong(16_000, 21_000) else Random.nextLong(5_000, 9_000))
        val i = pet.interaction
        fun nearby(at: Float, limit: Float): Float {
            val step = sizePx * Random.nextDouble(.5, .95).toFloat()
            val sign = when {
                at < step -> 1f
                at + step > limit -> -1f
                Random.nextBoolean() -> 1f
                else -> -1f
            }
            return (at + sign * step).coerceIn(0f, limit)
        }
        val x = nearby(i.x, i.maxX)
        val y = nearby(i.y, i.maxY)
        pet = pet.look(x - i.x, y - i.y, notice = true)
        delay(Random.nextLong(550, 1_000))
        justPlaced = false
        startVisit(Offset(x + sizePx / 2, y + sizePx / 2), VisitKind.EXPLORE)
    }
    OfferFirefly(mayOffer, reduced, sceneSize, sizePx, inputEpoch,
        petCenter = { Offset(pet.interaction.x + sizePx / 2, pet.interaction.y + sizePx / 2) },
        onNotice = { point ->
            pet = pet.look(point.x - pet.interaction.x - sizePx / 2, point.y - pet.interaction.y - sizePx / 2, notice = true)
        },
        onFlight = { toy = it },
        onOffering = { offered = it; if (!it && visit == null && pet.activity == PetActivity.REST) pet = pet.look(0f, 0f) })
    fun playWithFirefly() {
        if (!offered) toy = pet.toyOffer(sizePx).let { (x, y) -> Offset(x, y) }
        offered = false
        act(PetAction.TOY)
    }
    LaunchedEffect(activity, reduced, sizePx, sceneSize, focused, busy) {
        if (activity != PetActivity.TOY || !room || !focused || busy) return@LaunchedEffect
        var last = withFrameNanos { it }
        var lastLight: Offset? = null
        var target = Offset.Zero
        while (true) {
            val now = withFrameNanos { it }
            val light = toy
            if (light != lastLight) {
                val i = pet.interaction
                val delta = light - Offset(i.x + sizePx / 2, i.y + sizePx / 2)
                val distance = delta.getDistance()
                if (distance > 1f) pet = pet.look(delta.x, delta.y)
                val travel = delta * (1f - sizePx * .12f / distance.coerceAtLeast(1f)).coerceAtLeast(0f)
                target = Offset((i.x + travel.x).coerceIn(0f, i.maxX), (i.y + travel.y).coerceIn(0f, i.maxY))
                lastLight = light
            }
            pet = pet.follow(target.x, target.y, (now - last) / 1e9f, sizePx)
            last = now
            if (reduced || (pet.interaction.x == target.x && pet.interaction.y == target.y &&
                pet.velocityX == 0f && pet.velocityY == 0f)) {
                event(GuideStep.PET_TOY)
                snapshotFlow { toy }.first { it != light }
                last = withFrameNanos { it }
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
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (guideToken == null) {
                    IconButton(onClick = { landscape = landscape.next },
                        modifier = Modifier.semantics { stateDescription = landscape.label }) {
                        Icon(AlbumsGlyph, utilityText("Change scene", "Сменить пейзаж"), tint = Color(0xFF83E6D3))
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        TextButton(enabled = room && !sleeping && (star > 0 || activity == PetActivity.REST),
                            onClick = {
                                releaseHand()
                                if (star == 0) {
                                    if (landscape == Landscape.HOME) landscape = Landscape.FOREST
                                    star = 1
                                } else star = 0
                            }) {
                            Text(if (star == 0) utilityText("★  Catch stars", "★  Лови звёзды") else utilityText("Stop  ·  $star/5", "Стоп  ·  $star/5"),
                                color = if (sleeping) Color.Gray else Color(0xFFFFDC78), maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                } else Spacer(Modifier.weight(1f))
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(ChurSize.target)) {
                    Icon(SettingsGlyph, utilityText("Settings", "Настройки"), Modifier.size(20.dp))
                }
            }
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
            }.petSceneGesture(room && !busy && focused && (activity == PetActivity.REST || activity == PetActivity.NUZZLE),
                inputEpoch, onTouch = { down -> sceneTouched = down; if (down) releaseHand() },
                call = { startVisit(it, VisitKind.CALL) }, offer = { startVisit(it, VisitKind.HAND) }, release = ::releaseHand)
                .pointerInput(inputEpoch, sizePx) {
                awaitEachGesture {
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
                PetLandscape(landscape)
                if (room) Box(Modifier.absoluteOffset { IntOffset(pet.interaction.x.roundToInt(), pet.treatY(treat, sizePx).roundToInt()) }
                    .size(size).guideTarget("pet").onGloballyPositioned { coordinates[0] = it }
                    .semantics {
                        contentDescription = if (sleeping) utilityText("Chur is sleeping", "Чур спит") else utilityText("Chur companion", "Питомец Чур")
                        if (activity == PetActivity.NUZZLE) {
                            stateDescription = utilityText("Leaning against your hand", "Прижался к руке")
                        } else if (visit?.kind == VisitKind.CALL) {
                            stateDescription = utilityText("Responding to your call", "Откликается на зов")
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
                                CustomAccessibilityAction(callLabel) {
                                    if (pet.activity != PetActivity.REST) return@CustomAccessibilityAction false
                                    val (x, y) = pet.toyOffer(sizePx)
                                    startVisit(Offset(x, y), VisitKind.CALL)
                                    true
                                },
                                CustomAccessibilityAction(resetLabel) { visit = null; justPlaced = true; pet = pet.copy(interaction = pet.interaction.up(true).copy(x = pet.interaction.maxX / 2, y = pet.interaction.maxY / 2)); true },
                                CustomAccessibilityAction(moveLabel) {
                                    val moved = pet.moveToFarEdge()
                                    if (moved == pet) return@CustomAccessibilityAction false
                                    visit = null; justPlaced = true
                                    pet = moved
                                    event(GuideStep.PET_MOVE)
                                    true
                                })
                        }
                    }.pointerInput(activity == PetActivity.REST || activity == PetActivity.TREAT, sizePx, guideToken) {
                        if (activity == PetActivity.REST || activity == PetActivity.TREAT) awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (down.isConsumed) return@awaitEachGesture
                            val point = coordinates[0]?.takeIf { it.isAttached }?.localToRoot(down.position) ?: return@awaitEachGesture
                            visit = null
                            pet = pet.look(0f, 0f)
                            pet = pet.copy(interaction = pet.interaction.down(point.x, point.y, down.uptimeMillis)); down.consume()
                            try {
                                while (true) {
                                    val changes = awaitPointerEvent().changes
                                    val change = changes.firstOrNull { it.id == down.id }
                                    if (change == null || change.isConsumed || hasSecondarySpiritPointer(down.id.value, changes.filter { it.pressed }.map { it.id.value })) break
                                    if (!change.pressed) {
                                        val moved = pet.interaction.dragging
                                        pet = pet.copy(interaction = pet.interaction.up())
                                        if (moved) justPlaced = true
                                        event(if (moved) GuideStep.PET_MOVE else GuideStep.PET_GREET); change.consume(); break
                                    }
                                    val current = coordinates[0]?.takeIf { it.isAttached }?.localToRoot(change.position) ?: break
                                    pet = pet.copy(interaction = pet.interaction.move(current.x, current.y, viewConfiguration.touchSlop, change.uptimeMillis, sizePx))
                                    change.consume()
                                }
                            } finally { pet = pet.copy(interaction = pet.interaction.up(true)) }
                        }
                    }) {
                    val lean = when {
                        activity == PetActivity.NUZZLE -> pet.interaction.render.lookX * 9f
                        offered && !reduced -> {
                            val dx = toy.x - (pet.interaction.x + sizePx / 2)
                            (dx / sizePx).coerceIn(-1f, 1f) * 6f
                        }
                        else -> 0f
                    }
                    val contactTilt by animateFloatAsState(lean, tween(if (reduced) 0 else 200))
                    SpiritSurface(pet.interaction.render, Modifier.requiredSize(164.dp).graphicsLayer {
                        rotationZ = contactTilt
                    })
                }
                if (activity == PetActivity.TOY || activity == PetActivity.TREAT) Canvas(Modifier.fillMaxSize()) {
                    val end = Offset(pet.interaction.x + sizePx / 2, pet.treatY(treat, sizePx) + sizePx * .43f)
                    val start = Offset(this.size.width / 2, this.size.height - 24.dp.toPx())
                    val flight = if (reduced) 1f else (treat * 1.5f).coerceAtMost(1f)
                    if (activity == PetActivity.TOY) drawFirefly(toy)
                    else drawCircle(Color(0xFFFFC45C), 9.dp.toPx(), start + (end - start) * flight)
                }
                if (room && joy < 1f) Canvas(Modifier.fillMaxSize()) {
                    drawPetJoy(Offset(pet.interaction.x + sizePx / 2, pet.interaction.y + sizePx / 2), joy)
                }
                if (star > 0 && room && visit?.kind != VisitKind.STAR && activity == PetActivity.REST) {
                    val fraction = when (star) {
                        1 -> Offset(.15f, .22f)
                        2 -> Offset(.86f, .68f)
                        3 -> Offset(.65f, .07f)
                        4 -> Offset(.08f, .89f)
                        else -> Offset(.53f, .47f)
                    }
                    val inset = with(density) { 28.dp.toPx() }
                    val point = Offset(inset + (sceneSize.width - inset * 2) * fraction.x,
                        inset + (sceneSize.height - inset * 2) * fraction.y)
                    StarTarget(point, star) { startVisit(point, VisitKind.STAR) }
                }
                if (offered && mayOffer) {
                    FireflyTarget(toy, onPlay = ::playWithFirefly)
                }
                if (!room) Text(utilityText("More room is needed to show Chur. The controls still work.", "Для Чура нужно больше места. Кнопки по-прежнему работают."), Modifier.padding(ChurSpacing.gutter))
            }
            if (storageFailed) Text(utilityText("Pet state is unavailable on this device. You can still play.",
                "Не удаётся прочитать или сохранить состояние питомца. Вы можете продолжить игру."),
                Modifier.padding(horizontal = ChurSpacing.gutter), color = MaterialTheme.colorScheme.error)
            Row(Modifier.align(Alignment.CenterHorizontally).horizontalScroll(rememberScrollState()).padding(vertical = ChurSpacing.two),
                horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two), verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = !sleeping, colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0xFFFFBE85), contentColor = Color(0xFF50250F)),
                    modifier = Modifier.guideTarget("treat").size(ChurSize.target),
                    onClick = { act(PetAction.TREAT); treatSerial++ }) {
                    Icon(TreatGlyph, utilityText("Treat", "Угостить"))
                }
                IconButton(enabled = !sleeping, colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0xFF8DEAD8), contentColor = Color(0xFF123E43)),
                    modifier = Modifier.guideTarget("toy").size(ChurSize.target), onClick = ::playWithFirefly) {
                    when {
                        activity == PetActivity.TOY -> Icon(PutToyAwayGlyph, utilityText("Put toy away", "Убрать игрушку"))
                        offered && mayOffer -> Icon(PlayGlyph, utilityText("Play", "Поиграть"))
                        else -> Icon(BallGlyph, utilityText("Toy", "Игрушка"))
                    }
                }
                Box(Modifier.guideTarget("sleep").size(ChurSize.target).clip(CircleShape).background(Color(0xFFC3B5FF))
                    .combinedClickable(role = Role.Button, onClick = { setSleep(!sleeping) },
                        onLongClickLabel = timerLabel, onLongClick = { timerOpen = true })
                    .semantics { customActions = listOf(CustomAccessibilityAction(timerLabel) { timerOpen = true; true }) },
                    contentAlignment = Alignment.Center) {
                    Icon(if (sleeping) SunGlyph else MoonGlyph, sleepLabel, tint = Color(0xFF332756))
                }
                IconButton(enabled = room && activity == PetActivity.REST,
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0xFFFFA9C8), contentColor = Color(0xFF50223D)), onClick = ::offerBesidePet, modifier = Modifier.size(ChurSize.target)) {
                    Icon(HandGlyph, handLabel)
                }
            }
        }
    }
}
