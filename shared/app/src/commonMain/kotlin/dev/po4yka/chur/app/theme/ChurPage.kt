package dev.po4yka.chur.app.theme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

internal val LocalCardPadding = staticCompositionLocalOf { ChurSpacing.gutter }

@Composable
internal fun ChurPage(
    modifier: Modifier = Modifier,
    limit: Dp = ChurSize.body,
    content: @Composable BoxWithConstraintsScope.(PageGrid) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val grid = pageGrid(maxWidth, limit)
        CompositionLocalProvider(LocalCardPadding provides grid.cardPadding) {
            Box(Modifier.width(grid.width)) { content(this@BoxWithConstraints, grid) }
        }
    }
}

@Composable
internal fun ChurForm(
    modifier: Modifier = Modifier,
    centered: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    ChurPage(modifier.fillMaxSize(), ChurSize.form) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = ChurSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(
                ChurSpacing.gutter,
                if (centered) Alignment.CenterVertically else Alignment.Top,
            ),
            content = content,
        )
    }
}

@Composable
internal fun PrimaryAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = ChurSize.target),
        contentPadding = PaddingValues(horizontal = ChurSpacing.gutterMedium, vertical = ChurSpacing.three),
        content = content,
    )
}
