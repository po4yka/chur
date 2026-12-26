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
    val gap = if (widthClass == WidthClass.COMPACT) ChurSpacing.hairline else ChurSpacing.one
    return GridGeometry(columns, gap)
}

fun gutterFor(widthDp: Int): Dp = when (WidthClass.of(widthDp)) {
    WidthClass.COMPACT -> ChurSpacing.gutter
    WidthClass.MEDIUM -> ChurSpacing.gutterMedium
    WidthClass.EXPANDED -> ChurSpacing.gutterExpanded
}

internal object ChurSize {
    val rowRadius = 12.dp
    val target = 48.dp
    val field = 56.dp
    val form = 480.dp
    val dialog = 560.dp
    val body = 672.dp
    val page = 1280.dp
}

internal data class PageGrid(
    val width: Dp,
    val columns: Int,
    val gap: Dp,
    val cardPadding: Dp,
    val groupSpacing: Dp,
) {
    fun span(count: Int): Dp = (width + gap) * count / columns - gap

    val splitSettings: Boolean get() = columns >= 8 && span(columns / 2) >= 320.dp

    fun albumColumns(fontScale: Float): Int {
        val minimum = 160.dp * fontScale.coerceAtLeast(1f)
        return (2..columns).firstOrNull { columns % it == 0 && span(it) >= minimum }
            ?.let { columns / it } ?: 1
    }
}

internal fun pageGrid(available: Dp, limit: Dp = ChurSize.page): PageGrid {
    val widthDp = available.value.toInt()
    val width = (available - gutterFor(widthDp) * 2).coerceIn(0.dp, limit)
    return when (WidthClass.of(widthDp)) {
        WidthClass.COMPACT -> PageGrid(width, 4, ChurSpacing.gutter, ChurSpacing.gutter, ChurSpacing.gutterExpanded)
        WidthClass.MEDIUM -> PageGrid(width, 8, ChurSpacing.gutter, ChurSpacing.gutterMedium, ChurSpacing.largeGroup)
        WidthClass.EXPANDED -> PageGrid(width, 12, ChurSpacing.gutterMedium, ChurSpacing.gutterMedium, ChurSpacing.largeGroup)
    }
}

private const val MIN_COLUMNS = 3
private const val MAX_COLUMNS = 8
