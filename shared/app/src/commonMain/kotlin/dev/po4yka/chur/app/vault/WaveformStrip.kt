package dev.po4yka.chur.app.vault

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.imports.Waveform

@Composable
fun WaveformStrip(
    record: ByteArray?,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val peaks = record?.let { Waveform.peaksOf(it) } ?: return
    if (peaks.isEmpty()) return

    Box(modifier = modifier.fillMaxWidth().padding(ChurSpacing.gutter)) {
        Canvas(modifier = Modifier.fillMaxWidth().height(WAVEFORM_HEIGHT)) {
            val columns = (size.width / COLUMN_STRIDE).toInt().coerceAtLeast(1)
            val middle = size.height / 2f
            for (column in 0 until columns) {
                val from = column.toLong() * peaks.size / columns
                val to = ((column + 1).toLong() * peaks.size / columns).coerceAtMost(
                    peaks.size.toLong(),
                )
                var loudest = 0
                var index = from
                while (index < to) {
                    val value = peaks[index.toInt()].toInt() and 0xff
                    if (value > loudest) loudest = value
                    index++
                }
                val half = (loudest / 255f) * middle
                val x = column * COLUMN_STRIDE + COLUMN_STRIDE / 2f
                drawLine(
                    color = color,
                    start = Offset(x, middle - half),
                    end = Offset(x, middle + half),
                    strokeWidth = COLUMN_WIDTH,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

private val WAVEFORM_HEIGHT = 96.dp
private const val COLUMN_STRIDE = 4f
private const val COLUMN_WIDTH = 2f
