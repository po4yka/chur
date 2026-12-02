package dev.po4yka.chur.app.publicshell

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.random.Random

/** Only the visible, idle scene owns this invitation. Ignoring it does not change the pet. */
@Composable
internal fun OfferFirefly(eligible: Boolean, reduced: Boolean, scene: IntSize, petSize: Float, inputEpoch: Long,
                         petCenter: () -> Offset, onNotice: (Offset) -> Unit, onFlight: (Offset) -> Unit,
                         onOffering: (Boolean) -> Unit) {
    LaunchedEffect(eligible, reduced, scene, inputEpoch) {
        if (!eligible) return@LaunchedEffect
        delay(Random.nextLong(2_800, 3_600))
        try {
            while (true) {
                val width = scene.width.toFloat()
                val height = scene.height.toFloat()
                val center = petCenter()
                val home = Offset(width - petSize / 6, height * .26f)
                val side = if (home.x <= center.x) -1 else 1
                val margin = petSize / 6 // Half the 48 dp touch target.
                val target = Offset(
                    (center.x + side * petSize * .52f).coerceIn(margin, width - margin),
                    (center.y - petSize * .32f).coerceIn(margin, height - margin))
                onFlight(if (reduced) target else home)
                onOffering(true)
                onNotice(target)
                if (!reduced) animate(0f, 1f, animationSpec = tween(900)) { fraction, _ ->
                    val arc = petSize * .6f * fraction * (1f - fraction)
                    onFlight(Offset(home.x + (target.x - home.x) * fraction,
                        (home.y + (target.y - home.y) * fraction - arc).coerceIn(margin, height - margin)))
                }
                delay(Random.nextLong(7_500, 10_500))
                onOffering(false)
                delay(Random.nextLong(24_000, 34_000))
            }
        } finally {
            onOffering(false)
        }
    }
}

@Composable
internal fun FireflyTarget(point: Offset, onPlay: () -> Unit) {
    val name = utilityText("Firefly", "Светлячок")
    val play = utilityText("Play", "Поиграть")
    Canvas(Modifier.absoluteOffset {
        IntOffset((point.x - 24.dp.toPx()).roundToInt(), (point.y - 24.dp.toPx()).roundToInt())
    }.size(48.dp).semantics {
        role = Role.Button
        contentDescription = name
        onClick(play) { onPlay(); true }
    }) {
        drawFirefly(center)
    }
}

internal fun DrawScope.drawFirefly(point: Offset) {
    val gold = Color(0xFFFFC45C)
    drawCircle(gold.copy(alpha = .24f), 13.dp.toPx(), point)
    drawCircle(Color(0xFF805B26), 6.dp.toPx(), point)
    drawCircle(gold, 4.dp.toPx(), point)
}
