package dev.po4yka.chur.app.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class GridGeometry(val columns: Int, val gap: Dp)

enum class WidthClass {
    COMPACT,

    MEDIUM,

    EXPANDED,
    ;

    companion object {
        fun of(widthDp: Int): WidthClass = when {
            widthDp < 600 -> COMPACT
            widthDp < 840 -> MEDIUM
            else -> EXPANDED
        }
    }
}

fun gridGeometry(widthDp: Int): GridGeometry {
    val widthClass = WidthClass.of(widthDp)
    val target = when (widthClass) {
        WidthClass.COMPACT -> 112
        WidthClass.MEDIUM -> 148
        WidthClass.EXPANDED -> 180
    }
    val columns = (widthDp / target).coerceIn(MIN_COLUMNS, MAX_COLUMNS)
    val gap = if (widthClass == WidthClass.COMPACT) 2.dp else 4.dp
    return GridGeometry(columns, gap)
}

fun gutterFor(widthDp: Int): Dp = when (WidthClass.of(widthDp)) {
    WidthClass.COMPACT -> ChurSpacing.gutter
    WidthClass.MEDIUM -> ChurSpacing.gutterMedium
    WidthClass.EXPANDED -> ChurSpacing.gutterExpanded
}

private const val MIN_COLUMNS = 3
private const val MAX_COLUMNS = 8
