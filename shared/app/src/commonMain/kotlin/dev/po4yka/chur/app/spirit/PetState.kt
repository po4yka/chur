package dev.po4yka.chur.app.spirit

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

enum class PetActivity { REST, TOY, TREAT, SLEEP, NUZZLE }
enum class PetAction { GREET, TREAT, TOY, SLEEP, OFFER_HAND }

enum class PetDisposition(val treatDurationMs: Int) { CALM(650), DROWSY(1250), PLAYFUL(480) }

/** Session-only public artwork. No clock, score, identity, or persistent progression. */
data class PetState(
    val interaction: SpiritInteraction = SpiritInteraction(),
    val activity: PetActivity = PetActivity.REST,
    val disposition: PetDisposition = PetDisposition.CALM,
    val velocityX: Float = 0f,
    val velocityY: Float = 0f,
) {
    fun act(action: PetAction): PetState {
        if (activity == PetActivity.SLEEP && action != PetAction.SLEEP) return this
        val next = when (action) {
            PetAction.OFFER_HAND -> if (activity == PetActivity.REST && !interaction.pressed) PetActivity.NUZZLE else return this
            PetAction.GREET -> PetActivity.REST
            PetAction.TREAT -> PetActivity.TREAT
            PetAction.TOY -> if (activity == PetActivity.TOY) PetActivity.REST else PetActivity.TOY
            PetAction.SLEEP -> if (activity == PetActivity.SLEEP) PetActivity.REST else PetActivity.SLEEP
        }
        val mood = when {
            activity == PetActivity.SLEEP -> PetDisposition.DROWSY
            activity == PetActivity.TOY -> PetDisposition.PLAYFUL
            next == PetActivity.SLEEP -> PetDisposition.CALM
            else -> disposition
        }
        val clip = when {
            next == PetActivity.SLEEP -> "sleep_enter"
            activity == PetActivity.SLEEP -> "wake"
            next == PetActivity.NUZZLE -> "hold_enter"
            next == PetActivity.TREAT && mood == PetDisposition.DROWSY -> "wake"
            next == PetActivity.TREAT && mood == PetDisposition.PLAYFUL -> "tap_react"
            action == PetAction.GREET -> "tap_react"
            next == PetActivity.TREAT || next == PetActivity.TOY -> "notice"
            else -> "idle_soft"
        }
        return copy(activity = next, disposition = mood, velocityX = 0f, velocityY = 0f, interaction = interaction.up(true).let {
            it.copy(render = it.render.copy(dragX = 0f, dragY = 0f, lookX = 0f, lookY = 0f, clip = clip, clipSerial = it.render.clipSerial + 1))
        })
    }

    fun settleTreat(): PetState = if (activity == PetActivity.TREAT) act(PetAction.GREET) else this

    fun releaseHand(): PetState {
        if (activity != PetActivity.NUZZLE) return this
        val render = interaction.render
        return copy(activity = PetActivity.REST,
            interaction = interaction.copy(render = render.copy(lookX = 0f, lookY = 0f, clip = "release_settle", clipSerial = render.clipSerial + 1)))
    }

    /** A sleepy reach is toward the arriving treat. A playful catch rises to meet it. */
    fun treatY(progress: Float, size: Float): Float {
        if (activity != PetActivity.TREAT) return interaction.y
        val p = progress.coerceIn(0f, 1f)
        val reach = when (disposition) {
            PetDisposition.DROWSY -> .12f
            PetDisposition.PLAYFUL -> -.27f
            PetDisposition.CALM -> 0f
        }
        return (interaction.y + size * reach * (4f * p * (1f - p))).coerceIn(0f, interaction.maxY)
    }

    fun moveToFarEdge(): PetState {
        val i = interaction
        return when {
            i.maxX > 0f -> copy(interaction = i.copy(x = if (i.x <= i.maxX / 2) i.maxX else 0f))
            i.maxY > 0f -> copy(interaction = i.copy(y = if (i.y <= i.maxY / 2) i.maxY else 0f))
            else -> this
        }
    }

    /** Toy centre on the far side of the scene, so the pet visibly travels to it. */
    fun toyOffer(size: Float): Pair<Float, Float> {
        val destination = moveToFarEdge().interaction
        return Pair(destination.x + size / 2, destination.y + size / 2)
    }

    fun look(dx: Float, dy: Float, notice: Boolean = false): PetState {
        val distance = hypot(dx, dy).coerceAtLeast(1f)
        val render = interaction.render
        return copy(interaction = interaction.copy(render = render.copy(
            lookX = dx / distance, lookY = dy / distance,
            clip = if (notice) "notice" else render.clip,
            clipSerial = if (notice) render.clipSerial + 1 else render.clipSerial,
        )))
    }

    /** A damped spring retains momentum when the light changes direction. Speed is in pet widths per second. */
    fun follow(x: Float, y: Float, seconds: Float, size: Float): PetState {
        if (activity != PetActivity.TOY || !x.isFinite() || !y.isFinite() ||
            !seconds.isFinite() || seconds <= 0f || !size.isFinite() || size <= 0f) return this
        val i = interaction
        val targetX = x.coerceIn(0f, i.maxX)
        val targetY = y.coerceIn(0f, i.maxY)
        if (i.render.reducedMotion) return copy(velocityX = 0f, velocityY = 0f)
        val frequency = when (disposition) {
            PetDisposition.DROWSY -> 5f
            PetDisposition.CALM -> 8f
            PetDisposition.PLAYFUL -> 10f
        }
        val damping = if (disposition == PetDisposition.PLAYFUL) .64f else .96f
        val limit = size * frequency * .48f
        val elapsed = seconds.coerceAtMost(.1f)
        val steps = ceil(elapsed * 120f).toInt()
        val dt = elapsed / steps
        var px = i.x
        var py = i.y
        var vx = velocityX
        var vy = velocityY
        repeat(steps) {
            val ax = (targetX - px) * frequency * frequency - 2f * damping * frequency * vx
            val ay = (targetY - py) * frequency * frequency - 2f * damping * frequency * vy
            val maxAcceleration = size * frequency * 2.8f
            val impulse = dt * maxAcceleration / hypot(ax, ay).coerceAtLeast(maxAcceleration)
            vx += ax * impulse
            vy += ay * impulse
            val scale = limit / hypot(vx, vy).coerceAtLeast(limit)
            vx *= scale
            vy *= scale
            px = (px + vx * dt).coerceIn(0f, i.maxX)
            py = (py + vy * dt).coerceIn(0f, i.maxY)
            if ((px == 0f && vx < 0f) || (px == i.maxX && vx > 0f)) vx = 0f
            if ((py == 0f && vy < 0f) || (py == i.maxY && vy > 0f)) vy = 0f
        }
        if (abs(px - targetX) + abs(py - targetY) < size * .004f && hypot(vx, vy) < size * .035f) {
            px = targetX; py = targetY; vx = 0f; vy = 0f
        }
        return copy(interaction = i.glideTo(px, py, elapsed, size), velocityX = vx, velocityY = vy)
    }
}
