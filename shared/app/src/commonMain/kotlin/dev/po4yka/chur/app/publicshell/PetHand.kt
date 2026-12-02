package dev.po4yka.chur.app.publicshell

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput

internal data class OfferedHand(val point: Offset, val side: Float, val fromButton: Boolean)

internal fun Modifier.offerHandGesture(enabled: Boolean, epoch: Long, sizePx: Float,
                                      petCentre: () -> Offset, offer: (Offset) -> Unit, release: () -> Unit): Modifier =
    pointerInput(enabled, epoch, sizePx) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            // The pet and the firefly consume their own touches before the surrounding scene.
            val down = awaitFirstDown()
            if ((down.position - petCentre()).getDistance() > sizePx * 1.5f) return@awaitEachGesture
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                awaitHandWithdrawal(down)
                true
            }
            if (ended == true) return@awaitEachGesture
            offer(down.position)
            try { awaitHandWithdrawal(down) } finally { release() }
        }
    }

private suspend fun AwaitPointerEventScope.awaitHandWithdrawal(down: PointerInputChange) {
    while (true) {
        val changes = awaitPointerEvent().changes
        val single = changes.singleOrNull() ?: return
        if (single.id != down.id || !single.pressed || single.isConsumed ||
            (single.position - down.position).getDistance() > viewConfiguration.touchSlop) return
    }
}
