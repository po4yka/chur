package dev.po4yka.chur.app.spirit

import kotlin.math.exp

enum class PetActivity { REST, TOY, TREAT, SLEEP, NUZZLE }
enum class PetAction { GREET, TREAT, TOY, SLEEP, OFFER_HAND }

enum class PetDisposition(val treatDurationMs: Int) { CALM(650), DROWSY(1250), PLAYFUL(480) }

/** Session-only public artwork. No clock, score, identity, or persistent progression. */
data class PetState(
    val interaction: SpiritInteraction = SpiritInteraction(),
    val activity: PetActivity = PetActivity.REST,
    val disposition: PetDisposition = PetDisposition.CALM,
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
        val clip = when {
            next == PetActivity.SLEEP -> "sleep_enter"
            activity == PetActivity.SLEEP -> "wake"
            next == PetActivity.NUZZLE -> "hold_enter"
            next == PetActivity.TREAT && disposition == PetDisposition.DROWSY -> "wake"
            next == PetActivity.TREAT && disposition == PetDisposition.PLAYFUL -> "tap_react"
            action == PetAction.GREET -> "tap_react"
            next == PetActivity.TREAT || next == PetActivity.TOY -> "notice"
            else -> "idle_soft"
        }
        val mood = when {
            activity == PetActivity.SLEEP -> PetDisposition.DROWSY
            next == PetActivity.TOY -> PetDisposition.PLAYFUL
            next == PetActivity.SLEEP -> PetDisposition.CALM
            else -> disposition
        }
        return copy(activity = next, disposition = mood, interaction = interaction.up(true).let {
            it.copy(render = it.render.copy(clip = clip, clipSerial = it.render.clipSerial + 1))
        })
    }

    fun settleTreat(): PetState = if (activity == PetActivity.TREAT) act(PetAction.GREET) else this

    fun releaseHand(): PetState {
        if (activity != PetActivity.NUZZLE) return this
        val render = interaction.render
        return copy(activity = PetActivity.REST,
            interaction = interaction.copy(render = render.copy(clip = "release_settle", clipSerial = render.clipSerial + 1)))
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

    fun follow(x: Float, y: Float, seconds: Float): PetState {
        if (activity != PetActivity.TOY || !x.isFinite() || !y.isFinite() || !seconds.isFinite()) return this
        val fraction = if (interaction.render.reducedMotion) 1f else 1f - exp(-seconds.coerceIn(0f, .1f) * 6f)
        val nx = x.coerceIn(0f, interaction.maxX)
        val ny = y.coerceIn(0f, interaction.maxY)
        return copy(interaction = interaction.copy(
            x = interaction.x + (nx - interaction.x) * fraction,
            y = interaction.y + (ny - interaction.y) * fraction,
        ))
    }
}
