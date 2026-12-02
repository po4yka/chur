package dev.po4yka.chur.app.publicshell

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput

internal enum class VisitKind { CALL, EXPLORE, HAND, ACCESSIBLE_HAND }
internal data class PetVisit(val point: Offset, val kind: VisitKind)

internal fun Modifier.petSceneGesture(enabled: Boolean, epoch: Long, onTouch: (Boolean) -> Unit,
                                      call: (Offset) -> Unit, offer: (Offset) -> Unit, release: () -> Unit): Modifier =
    pointerInput(enabled, epoch) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            // Child touches and the firefly's initial-pass drag have priority.
            val down = awaitFirstDown()
            onTouch(true)
            try {
                val tapped = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { releasedHere(down) }
                when (tapped) {
                    true -> call(down.position)
                    false -> Unit
                    null -> {
                        offer(down.position)
                        try { releasedHere(down) } finally { release() }
                    }
                }
            } finally { onTouch(false) }
        }
    }

/** A lift is a tap. Slop, consumption, or a second finger cancels it. */
private suspend fun AwaitPointerEventScope.releasedHere(down: PointerInputChange): Boolean {
    while (true) {
        val current = awaitPointerEvent().changes.singleOrNull() ?: return false
        if (current.id != down.id || current.isConsumed ||
            (current.position - down.position).getDistance() > viewConfiguration.touchSlop) return false
        if (!current.pressed) return true
    }
}
