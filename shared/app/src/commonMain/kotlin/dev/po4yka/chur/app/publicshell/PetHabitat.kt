package dev.po4yka.chur.app.publicshell

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** The light leaves this flower and the pet sleeps on the same bed at every viewport size. */
internal fun petFireflyOrigin(sceneWidth: Float, sceneHeight: Float) =
    Offset(sceneWidth * .78f, sceneHeight * .26f)

internal fun petSleepCorner(maxX: Float, maxY: Float) = Offset(maxX * .16f, maxY * .84f)

@Composable
internal fun PetHabitat(petSize: Float, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val sky = if (dark) Color(0xff172a30) else Color(0xffe0efec)
    val mist = if (dark) Color(0xff304945) else Color(0xfffaf1dc)
    val distantHill = if (dark) Color(0xff293e40) else Color(0xffcbded1)
    val meadow = if (dark) Color(0xff203433) else Color(0xffadcbba)
    val foliage = if (dark) Color(0xff71938a) else Color(0xff536f60)
    val moss = if (dark) Color(0xff546e5d) else Color(0xff829a70)
    val light = if (dark) Color(0xffffcb7f) else Color(0xffbd7837)
    Spacer(modifier.drawWithCache {
        val w = size.width
        val h = size.height
        val background = Brush.verticalGradient(listOf(sky, mist))
        val ridge = Path().apply {
            moveTo(0f, h * .72f)
            cubicTo(w * .27f, h * .59f, w * .50f, h * .87f, w, h * .59f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        val bank = Path().apply {
            moveTo(0f, h * .83f)
            cubicTo(w * .32f, h * .76f, w * .66f, h * .92f, w, h * .78f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        val corner = petSleepCorner((w - petSize).coerceAtLeast(0f), (h - petSize).coerceAtLeast(0f))
        val bed = corner + Offset(petSize * .5f, petSize * .88f)
        val flower = petFireflyOrigin(w, h)
        val unit = minOf(1.dp.toPx(), w / 165f, h / 220f)
        val stem = Path().apply {
            moveTo(w + unit, flower.y - 54f * unit)
            cubicTo(w - 26f * unit, flower.y - 45f * unit, flower.x + 4f * unit,
                flower.y - 55f * unit, flower.x, flower.y - 12f * unit)
        }
        val leaf = Path().apply {
            moveTo(flower.x + 13f * unit, flower.y - 38f * unit)
            quadraticTo(flower.x + 7f * unit, flower.y - 56f * unit, flower.x - 11f * unit, flower.y - 60f * unit)
            quadraticTo(flower.x - 7f * unit, flower.y - 43f * unit, flower.x + 13f * unit, flower.y - 38f * unit)
            close()
        }
        val bell = Path().apply {
            moveTo(flower.x, flower.y - 15f * unit)
            cubicTo(flower.x - 7f * unit, flower.y - 15f * unit, flower.x - 6f * unit,
                flower.y - 6f * unit, flower.x - 11f * unit, flower.y - unit)
            quadraticTo(flower.x, flower.y - 5f * unit, flower.x + 10f * unit, flower.y)
            cubicTo(flower.x + 5f * unit, flower.y - 6f * unit, flower.x + 7f * unit,
                flower.y - 14f * unit, flower.x, flower.y - 15f * unit)
            close()
        }
        val halo = Brush.radialGradient(listOf(light.copy(alpha = .25f), light.copy(alpha = 0f)),
            center = flower, radius = (30f * unit).coerceAtLeast(1f))
        val bedRadius = minOf(petSize * .44f, w * .4f)
        val leafBed = Path().apply {
            moveTo(bed.x - bedRadius, bed.y - 5f * unit)
            cubicTo(bed.x - bedRadius * .65f, bed.y - 6f * unit, bed.x, bed.y - 16f * unit,
                bed.x + bedRadius, bed.y - 12f * unit)
            cubicTo(bed.x + bedRadius * .66f, bed.y + 15f * unit, bed.x - bedRadius * .35f,
                bed.y + 23f * unit, bed.x - bedRadius, bed.y - 5f * unit)
            close()
        }
        val vein = Path().apply {
            moveTo(bed.x - bedRadius, bed.y - 5f * unit)
            quadraticTo(bed.x - bedRadius * .45f, bed.y + 10f * unit, bed.x + bedRadius, bed.y - 12f * unit)
            moveTo(bed.x - bedRadius * .23f, bed.y + 2f * unit)
            quadraticTo(bed.x - bedRadius * .2f, bed.y + 6f * unit, bed.x - bedRadius * .08f, bed.y + 10f * unit)
            moveTo(bed.x + bedRadius * .2f, bed.y - unit)
            quadraticTo(bed.x + bedRadius * .26f, bed.y + 2f * unit, bed.x + bedRadius * .38f, bed.y + 4f * unit)
        }
        onDrawBehind {
            drawRect(background)
            drawPath(ridge, distantHill)
            drawPath(bank, meadow)
            drawCircle(halo, 30f * unit, flower)
            drawPath(stem, foliage, style = Stroke(2.5f * unit))
            drawPath(leaf, foliage)
            drawCircle(light, 3.5f * unit, flower)
            drawPath(bell, moss)
            if (w >= petSize && h >= petSize) {
                drawOval(foliage.copy(alpha = .22f), bed - Offset(bedRadius * .8f, -5f * unit),
                    Size(1.65f * bedRadius, 11f * unit))
                drawPath(leafBed, moss)
                drawPath(vein, mist.copy(alpha = .76f), style = Stroke(1.4f * unit))
            }
        }
    })
}
