package dev.po4yka.chur.app.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

private fun glyph(name: String, build: androidx.compose.ui.graphics.vector.ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(build).build()

private fun androidx.compose.ui.graphics.vector.ImageVector.Builder.stroke(
    pathBuilder: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
) = path(
    stroke = SolidColor(Color.Black),
    strokeLineWidth = 2f,
    strokeLineCap = StrokeCap.Round,
    pathBuilder = pathBuilder,
)

val PlusGlyph: ImageVector = glyph("Plus") {
    stroke {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(5f, 12f); lineTo(19f, 12f)
    }
}

val BackGlyph: ImageVector = glyph("Back") {
    stroke {
        moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f)
    }
}

val SettingsGlyph: ImageVector = glyph("Settings") {
    stroke {
        moveTo(10f, 2.5f); lineTo(14f, 2.5f); lineTo(14.4f, 4.3f)
        lineTo(16.2f, 5f); lineTo(17.8f, 4f); lineTo(20f, 6.2f)
        lineTo(19f, 7.8f); lineTo(19.7f, 9.6f); lineTo(21.5f, 10f)
        lineTo(21.5f, 14f); lineTo(19.7f, 14.4f); lineTo(19f, 16.2f)
        lineTo(20f, 17.8f); lineTo(17.8f, 20f); lineTo(16.2f, 19f)
        lineTo(14.4f, 19.7f); lineTo(14f, 21.5f); lineTo(10f, 21.5f)
        lineTo(9.6f, 19.7f); lineTo(7.8f, 19f); lineTo(6.2f, 20f)
        lineTo(4f, 17.8f); lineTo(5f, 16.2f); lineTo(4.3f, 14.4f)
        lineTo(2.5f, 14f); lineTo(2.5f, 10f); lineTo(4.3f, 9.6f)
        lineTo(5f, 7.8f); lineTo(4f, 6.2f); lineTo(6.2f, 4f)
        lineTo(7.8f, 5f); lineTo(9.6f, 4.3f); close()
        moveTo(12f, 9f)
        arcToRelative(3f, 3f, 0f, true, true, 0f, 6f)
        arcToRelative(3f, 3f, 0f, true, true, 0f, -6f)
    }
}

val LibraryGlyph: ImageVector = glyph("Library") {
    stroke {
        moveTo(4f, 4f); lineTo(10f, 4f); lineTo(10f, 10f); lineTo(4f, 10f); close()
        moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f); lineTo(14f, 10f); close()
        moveTo(4f, 14f); lineTo(10f, 14f); lineTo(10f, 20f); lineTo(4f, 20f); close()
        moveTo(14f, 14f); lineTo(20f, 14f); lineTo(20f, 20f); lineTo(14f, 20f); close()
    }
}

val AlbumsGlyph: ImageVector = glyph("Albums") {
    stroke {
        moveTo(6f, 7f); lineTo(18f, 7f)
        moveTo(4f, 11f); lineTo(20f, 11f); lineTo(20f, 20f); lineTo(4f, 20f); close()
    }
}

val SearchGlyph: ImageVector = glyph("Search") {
    stroke {
        moveTo(11f, 4f)
        arcToRelative(7f, 7f, 0f, true, true, 0f, 14f)
        arcToRelative(7f, 7f, 0f, true, true, 0f, -14f)
        moveTo(16.5f, 16.5f); lineTo(20f, 20f)
    }
}

val FavoriteGlyph: ImageVector = glyph("Favorite") {
    stroke {
        moveTo(12f, 20f)
        lineTo(4.5f, 12.5f)
        arcToRelative(4.5f, 4.5f, 0f, true, true, 7.5f, -5f)
        arcToRelative(4.5f, 4.5f, 0f, true, true, 7.5f, 5f)
        close()
    }
}

val FavoriteFilledGlyph: ImageVector = glyph("Favorite filled") {
    path(fill = SolidColor(Color.Black)) {
        moveTo(12f, 20f)
        lineTo(4.5f, 12.5f)
        arcToRelative(4.5f, 4.5f, 0f, true, true, 7.5f, -5f)
        arcToRelative(4.5f, 4.5f, 0f, true, true, 7.5f, 5f)
        close()
    }
}

val LockGlyph: ImageVector = glyph("Lock") {
    stroke {
        moveTo(6f, 11f); lineTo(18f, 11f); lineTo(18f, 20f); lineTo(6f, 20f); close()
        moveTo(8.5f, 11f); lineTo(8.5f, 7.5f)
        arcToRelative(3.5f, 3.5f, 0f, true, true, 7f, 0f)
        lineTo(15.5f, 11f)
    }
}

val ExportGlyph: ImageVector = glyph("Export") {
    stroke {
        moveTo(12f, 4f); lineTo(12f, 14f)
        moveTo(8f, 10f); lineTo(12f, 14f); lineTo(16f, 10f)
        moveTo(5f, 18f); lineTo(19f, 18f)
    }
}

val DeleteGlyph: ImageVector = glyph("Delete") {
    stroke {
        moveTo(5f, 7f); lineTo(19f, 7f)
        moveTo(10f, 7f); lineTo(10f, 4f); lineTo(14f, 4f); lineTo(14f, 7f)
        moveTo(7f, 7f); lineTo(8f, 20f); lineTo(16f, 20f); lineTo(17f, 7f)
    }
}

val PlayGlyph: ImageVector = glyph("Play") {
    stroke {
        moveTo(8f, 5.5f); lineTo(18.5f, 12f); lineTo(8f, 18.5f); close()
    }
}

val AudioGlyph: ImageVector = glyph("Audio") {
    stroke {
        moveTo(10f, 17f); lineTo(10f, 5f); lineTo(19f, 3f); lineTo(19f, 15f)
        moveTo(10f, 9f); lineTo(19f, 7f)
        moveTo(10f, 17f)
        curveTo(10f, 19f, 8f, 21f, 6f, 21f)
        curveTo(4f, 21f, 3f, 20f, 3f, 19f)
        curveTo(3f, 17f, 6f, 16f, 10f, 17f)
        moveTo(19f, 15f)
        curveTo(19f, 17f, 17f, 19f, 15f, 19f)
        curveTo(13f, 19f, 12f, 18f, 12f, 17f)
        curveTo(12f, 15f, 15f, 14f, 19f, 15f)
    }
}

val IntegrityGlyph: ImageVector = glyph("Integrity") {
    stroke {
        moveTo(12f, 3f); lineTo(19f, 6f); lineTo(19f, 12f)
        curveTo(19f, 17f, 15f, 20f, 12f, 21f)
        curveTo(9f, 20f, 5f, 17f, 5f, 12f)
        lineTo(5f, 6f)
        close()
    }
}

val FileGlyph: ImageVector = glyph("File") {
    stroke {
        moveTo(6f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 21f); lineTo(6f, 21f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
        moveTo(9f, 12f); lineTo(16f, 12f)
        moveTo(9f, 16f); lineTo(16f, 16f)
    }
}

internal val TreatGlyph = glyph("Treat") {
    stroke {
        moveTo(12f, 8f)
        curveTo(5f, 4f, 2f, 11f, 6f, 17f)
        curveTo(8f, 21f, 10f, 21f, 12f, 20f)
        curveTo(15f, 22f, 18f, 19f, 20f, 14f)
        curveTo(22f, 8f, 18f, 5f, 12f, 8f); close()
        moveTo(12f, 8f); quadTo(12f, 4f, 16f, 3f)
    }
}

internal val BallGlyph = glyph("Ball") {
    stroke {
        moveTo(12f, 3f); arcToRelative(9f, 9f, 0f, true, true, 0f, 18f)
        arcToRelative(9f, 9f, 0f, true, true, 0f, -18f)
        moveTo(5.5f, 6f); quadTo(15f, 6f, 18.5f, 18f)
        moveTo(5f, 17.5f); quadTo(13f, 16f, 15.5f, 4f)
    }
}

internal val PutToyAwayGlyph = glyph("Stop play") {
    stroke {
        moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close()
    }
}

internal val MoonGlyph = glyph("Sleep") {
    stroke {
        moveTo(20f, 14f)
        arcToRelative(9f, 9f, 0f, false, true, -10f, -11f)
        arcToRelative(9f, 9f, 0f, true, false, 10f, 11f); close()
    }
}

internal val SunGlyph = glyph("Wake") {
    stroke {
        moveTo(12f, 7.5f); arcToRelative(4.5f, 4.5f, 0f, true, true, 0f, 9f)
        arcToRelative(4.5f, 4.5f, 0f, true, true, 0f, -9f)
        moveTo(12f, 2f); lineTo(12f, 4f); moveTo(12f, 20f); lineTo(12f, 22f)
        moveTo(2f, 12f); lineTo(4f, 12f); moveTo(20f, 12f); lineTo(22f, 12f)
        moveTo(5f, 5f); lineTo(6.5f, 6.5f); moveTo(17.5f, 17.5f); lineTo(19f, 19f)
        moveTo(5f, 19f); lineTo(6.5f, 17.5f); moveTo(17.5f, 6.5f); lineTo(19f, 5f)
    }
}

internal val HandGlyph = glyph("Offer hand") {
    stroke {
        moveTo(8f, 13f); lineTo(8f, 6f); curveTo(8f, 4f, 11f, 4f, 11f, 6f); lineTo(11f, 11f)
        moveTo(11f, 8f); lineTo(11f, 4f); curveTo(11f, 2f, 14f, 2f, 14f, 4f); lineTo(14f, 11f)
        moveTo(14f, 8f); lineTo(14f, 5.5f); curveTo(14f, 3.5f, 17f, 3.5f, 17f, 5.5f); lineTo(17f, 12f)
        moveTo(17f, 9f); curveTo(17f, 7f, 20f, 7f, 20f, 9f); lineTo(20f, 14f)
        curveTo(20f, 22f, 12f, 24f, 8f, 18f); lineTo(4f, 12f)
        curveTo(3f, 10f, 5f, 9f, 6.5f, 11f); lineTo(8f, 13f)
    }
}

internal val HistoryGlyph = glyph("History") {
    stroke {
        moveTo(3f, 10f); curveTo(5f, 0f, 21f, 1f, 21f, 12f)
        curveTo(21f, 22f, 7f, 24f, 3.5f, 15.5f)
        moveTo(3f, 5f); lineTo(3f, 10f); lineTo(8f, 10f)
        moveTo(12f, 7f); lineTo(12f, 12f); lineTo(16f, 14f)
    }
}

internal val GridGlyph = glyph("Grid") {
    stroke {
        for (x in listOf(4f, 14f)) for (y in listOf(4f, 14f)) {
            moveTo(x, y); horizontalLineTo(x + 6); verticalLineTo(y + 6); horizontalLineTo(x); close()
        }
    }
}

internal val RowsGlyph = glyph("Rows") {
    stroke {
        for (y in listOf(5f, 12f, 19f)) {
            moveTo(4f, y); horizontalLineTo(5f); moveTo(9f, y); horizontalLineTo(20f)
        }
    }
}

internal val ComposeGlyph = glyph("Compose") {
    stroke {
        moveTo(11f, 4f); horizontalLineTo(4f); verticalLineTo(20f); horizontalLineTo(20f); verticalLineTo(13f)
        moveTo(9f, 15f); lineTo(10f, 11f); lineTo(19f, 2f); lineTo(22f, 5f); lineTo(13f, 14f); close()
    }
}

internal val SortGlyph = glyph("Sort") {
    stroke {
        moveTo(3f, 6f); horizontalLineTo(21f)
        moveTo(3f, 12f); horizontalLineTo(15f)
        moveTo(3f, 18f); horizontalLineTo(9f)
    }
}

internal val ChecklistGlyph = glyph("Checklist") {
    stroke {
        for (y in listOf(7f, 16f)) {
            moveTo(2f, y); lineTo(4f, y + 2); lineTo(8f, y - 3)
            moveTo(12f, y); horizontalLineTo(21f)
        }
    }
}
