package dev.po4yka.chur.app.vault

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.theme.PlayGlyph
import dev.po4yka.chur.app.theme.ViewerColors
import dev.po4yka.chur.ffi.ObjectDetail
import dev.po4yka.chur.ffi.StreamKind
import dev.po4yka.chur.vault.VaultRepository

class PlaybackSource(
    internal val vault: VaultRepository,
    internal val objectId: ByteArray,
    val contentType: String,
    val plaintextSize: Long,
    internal val kind: StreamKind = StreamKind.ORIGINAL,
    val onVerify: (() -> Unit)? = null,
    val offset: Long = 0,
    val length: Long = plaintextSize,
    val onExport: (() -> Unit)? = null,
) {
    val playable: Boolean
        get() = contentType.startsWith("video/") || contentType.startsWith("audio/")
}

@Composable
expect fun VaultPlayer(
    source: PlaybackSource,
    modifier: Modifier,
    poster: ImageBitmap?,
    controlsVisible: Boolean,
    controlsPinned: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    controlsPadding: PaddingValues,
    touches: Int,
)

@Composable
internal fun PlayerPoster(poster: ImageBitmap, onPlay: (() -> Unit)?) {
    Box(
        modifier = Modifier.fillMaxSize().background(ViewerColors.canvas),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = poster,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        if (onPlay != null) {
            IconButton(
                onClick = onPlay,
                modifier = Modifier.size(64.dp).background(ViewerColors.chromeScrim, CircleShape),
            ) {
                Icon(PlayGlyph, contentDescription = "Play", tint = ViewerColors.content, modifier = Modifier.size(32.dp))
            }
        }
    }
}

fun playbackFor(
    vault: VaultRepository,
    objectId: ByteArray,
    mediaKind: Int,
    detail: ObjectDetail?,
    onVerify: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
): PlaybackSource? {
    if (mediaKind != MEDIA_CLASS_VIDEO && mediaKind != MEDIA_CLASS_AUDIO) return null
    val record = detail ?: return null
    val source = PlaybackSource(vault, objectId, record.contentType, record.plaintextSize, onVerify = onVerify, onExport = onExport)
    return if (source.playable) source else null
}

const val MEDIA_CLASS_IMAGE = 1

const val MEDIA_CLASS_VIDEO = 2

const val MEDIA_CLASS_AUDIO = 3
