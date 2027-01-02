package dev.po4yka.chur.app.publicshell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

internal enum class Landscape(val english: String, val russian: String) {
    HOME("Home", "Дом"), FOREST("Firefly forest", "Лес светлячков"), COAST("Sunset bay", "Бухта на закате"), PEAKS("Northern lights", "Северное сияние");
    val label get() = utilityText(english, russian)
    val next get() = entries[(ordinal + 1) % entries.size]
}

private fun DrawScope.star(at: Offset, radius: Float, color: Color) {
    val shape = Path()
    repeat(10) { i ->
        val angle = i * PI / 5 - PI / 2
        val r = if (i % 2 == 0) radius else radius * .5f
        val x = at.x + r * cos(angle).toFloat()
        val y = at.y + r * sin(angle).toFloat()
        if (i == 0) shape.moveTo(x, y) else shape.lineTo(x, y)
    }
    shape.close()
    drawPath(shape, color)
}

@Composable
internal fun StarTarget(point: Offset, number: Int, onCatch: () -> Unit) {
    val label = utilityText("Catch star $number", "Поймать звезду $number")
    Canvas(Modifier.absoluteOffset {
        IntOffset((point.x - 28.dp.toPx()).roundToInt(), (point.y - 28.dp.toPx()).roundToInt())
    }.size(56.dp).clickable(role = Role.Button, onClick = onCatch).semantics { contentDescription = label }) {
        drawCircle(Color(0xFF2B2050))
        drawCircle(Color(0xFFFFA326), size.width * .45f)
        star(center, size.width * .36f, Color(0xFFFFF9CE))
    }
}

@Composable
internal fun PetLandscape(scene: Landscape) {
    if (scene == Landscape.HOME) return
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val u = minOf(w, h)
        val coast = scene == Landscape.COAST
        val peaks = scene == Landscape.PEAKS
        val random = Random(scene.ordinal)
        val sky = when (scene) {
            Landscape.COAST -> listOf(Color(0xFF492B6B), Color(0xFFCA547B), Color(0xFFFFB269), Color(0xFF502B68))
            Landscape.PEAKS -> listOf(Color(0xFF121639), Color(0xFF35448D), Color(0xFF76C7CF), Color(0xFF293267))
            else -> listOf(Color(0xFF08192F), Color(0xFF185067), Color(0xFF319586), Color(0xFF102F46))
        }
        drawRect(Brush.verticalGradient(sky))
        if (peaks) {
            repeat(70) { i ->
                val x = w * i / 69
                val y = h * (.18f + .08f * sin(i * .1f))
                drawLine(Brush.verticalGradient(listOf(Color.Transparent, Color(0x754AEECA), Color.Transparent), y - h * .18f, y + h * .25f),
                    Offset(x, y - h * .18f), Offset(x - w * .14f, y + h * .25f), w / 56)
            }
        }
        repeat(54) {
            val point = Offset(random.nextFloat() * w, random.nextFloat() * h * .55f)
            drawCircle(Color.White.copy(alpha = random.nextFloat() * .6f + .18f), u * (.001f + random.nextFloat() * .003f), point)
        }
        val light = if (coast) Color(0xFFFFE694) else Color(0xFFFFF8D1)
        val orb = Offset(w * .74f, h * (if (coast) .31f else .18f))
        drawCircle(Brush.radialGradient(listOf(light.copy(alpha = .38f), Color.Transparent), orb, u * .37f), u * .37f, orb)
        drawCircle(light, u * (if (coast) .115f else .067f), orb)
        if (coast) {
            repeat(4) { i ->
                val x = w * (.13f + i * .065f)
                val y = h * (.21f - .025f * sin(i * 1.5f))
                val wing = u * .024f
                for (side in listOf(-1, 1)) drawLine(Color(0xFF572D55), Offset(x, y), Offset(x + side * wing, y - wing * .45f), u * .006f, StrokeCap.Round)
            }
        }
        fun ridge(base: Float, amplitude: Float, color: Color) {
            val path = Path()
            path.moveTo(0f, h)
            repeat(13) { i ->
                val y = base + sin(PI * i / 12).toFloat() * amplitude - random.nextFloat() * amplitude * .55f
                path.lineTo(w * i / 12, h * y)
            }
            path.lineTo(w, h)
            path.close()
            drawPath(path, color)
        }
        ridge(.51f, .2f, if (coast) Color(0xFF9D4569) else Color(0xFF435775))
        ridge(.59f, .18f, if (coast) Color(0xFF613561) else Color(0xFF223D5B))
        if (coast) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFFFE9866), Color(0xFF994C83), Color(0xFF342551)), h * .67f, h),
                Offset(0f, h * .67f), Size(w, h * .33f))
            repeat(55) {
                val y = h * (.68f + random.nextFloat() * .29f)
                val x = if (it % 2 == 0) orb.x + (random.nextFloat() - .5f) * u * .23f else random.nextFloat() * w
                drawLine(light.copy(alpha = .52f), Offset(x, y), Offset(x + u * random.nextFloat() * .12f, y), u * .004f, StrokeCap.Round)
            }
        } else {
            repeat(30) { i ->
                val x = w * i / 29
                val base = h * (.8f + .12f * sin(PI * i / 29).toFloat())
                val height = u * (.15f + random.nextFloat() * .36f)
                val pine = if (i % 3 == 0) Color(0xFF124654) else Color(0xFF142F46)
                repeat(4) { branch ->
                    val y = base - height + branch * height * .19f
                    val r = height * (.12f + branch * .035f)
                    drawPath(Path().apply {
                        moveTo(x, y); lineTo(x - r, y + height * .42f); lineTo(x + r, y + height * .42f); close()
                    }, pine)
                }
            }
            ridge(.76f, .12f, if (peaks) Color(0xFF95CDDC) else Color(0xFF17726B))
        }
        ridge(.86f, .1f, if (coast) Color(0xFF371F46) else if (peaks) Color(0xFF5179A2) else Color(0xFF103C46))
        repeat(28) {
            val point = Offset(random.nextFloat() * w, (.91f + random.nextFloat() * .09f) * h)
            val r = u * (.005f + random.nextFloat() * .009f)
            val dot = if (peaks) Color.White else if (it % 2 == 0) Color(0xFFFF8994) else Color(0xFFFFDE87)
            drawCircle(dot, r, point)
            drawCircle(dot.copy(alpha = .12f), r * 2, point)
        }
    }
}

internal fun DrawScope.drawPetJoy(origin: Offset, progress: Float) {
    val colors = listOf(Color(0xFFFF8AAE), Color(0xFF7FFAD5), Color(0xFFFFDA69))
    repeat(9) { i ->
        val angle = PI * (1.08 + i * .105)
        val distance = (58 + 30 * progress).dp.toPx()
        val at = origin + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * distance
        star(at, (if (i % 2 == 0) 8.dp else 5.dp).toPx(), colors[i % 3].copy(alpha = 1f - progress * progress))
    }
}
