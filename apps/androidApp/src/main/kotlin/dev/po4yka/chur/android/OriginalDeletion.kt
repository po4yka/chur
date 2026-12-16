package dev.po4yka.chur.android

import android.Manifest
import android.app.Activity
import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.po4yka.chur.app.ChurController
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.vault.SourceDeletionCopy
import dev.po4yka.chur.vault.VaultState
import java.io.DataInputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val originalLocation: String get() = utilityText("your Photos or Files app", "приложение «Фото» или «Файлы»")

internal class ImportedOriginal(val uri: Uri, val objectId: ByteArray, val generation: Long)

internal fun matchesImportedBytes(source: InputStream, size: Long, read: (Long, Int) -> ByteArray): Boolean {
    if (size <= 0L) return false
    val input = DataInputStream(source)
    var offset = 0L
    while (offset < size) {
        val length = minOf(size - offset, 256L * 1024).toInt()
        val expected = read(offset, length)
        val actual = ByteArray(length)
        try {
            if (expected.size != length) return false
            input.readFully(actual)
            if (!actual.contentEquals(expected)) return false
        } catch (_: java.io.EOFException) {
            return false
        } finally {
            expected.fill(0)
            actual.fill(0)
        }
        offset += length
    }
    return input.read() == -1
}

private suspend fun ImportedOriginal.verifiedRow(resolver: ContentResolver, controller: ChurController): Uri? {
    val row = originalRow(resolver, uri) ?: return null
    val vault = controller.vault
    return try {
        val reader = vault.leaseReader(objectId, expectedGeneration = generation)
        try {
            val info = vault.readerContentInfo(reader)
            if (!info.complete) return null
            resolver.openInputStream(row)?.use { source ->
                row.takeIf {
                    matchesImportedBytes(source, info.plaintextSize) { offset, length ->
                        vault.readLeased(reader, offset, length)
                    }
                }
            }
        } finally {
            vault.releaseReader(reader)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

@Composable
internal fun rememberOriginalDeletion(controller: ChurController): (List<ImportedOriginal>) -> Unit {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<List<ImportedOriginal>>(emptyList()) }
    var found by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var prompt by remember { mutableStateOf<Long?>(null) }
    val answered = {
        val current = prompt?.let(controller::endPrompt) == true
        prompt = null
        current
    }
    val finish = { deleted: Int ->
        controller.report(SourceDeletionCopy.outcome(picked.size, found.size, deleted, originalLocation))
        picked = emptyList()
        found = emptyList()
    }
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (answered()) finish(if (result.resultCode == Activity.RESULT_OK) found.size else 0)
    }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (!answered()) return@rememberLauncherForActivityResult
        scope.launch {
            found = withContext(Dispatchers.IO) { picked.mapNotNull { it.verifiedRow(resolver, controller) } }
            val current = (controller.vaultState.value as? VaultState.Unlocked)?.generation
            val request = if (found.isNotEmpty() && picked.all { it.generation == current } && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { MediaStore.createDeleteRequest(resolver, found) }.getOrNull()
            } else {
                null
            }
            if (request == null) {
                found = emptyList()
                finish(0)
            } else {
                prompt = controller.beginPrompt()
                confirm.launch(IntentSenderRequest.Builder(request.intentSender).build())
            }
        }
    }
    return { uris ->
        picked = uris
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            finish(0)
        } else {
            prompt = controller.beginPrompt()
            access.launch(readPermissions(resolver, uris.map { it.uri }))
        }
    }
}

private fun readPermissions(resolver: ContentResolver, uris: List<Uri>): Array<String> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    val kinds = uris.mapNotNull { kindOf(resolver, it) }.toSet()
    return buildList {
        if ("image" in kinds) add(Manifest.permission.READ_MEDIA_IMAGES)
        if ("video" in kinds) add(Manifest.permission.READ_MEDIA_VIDEO)
        if ("audio" in kinds) add(Manifest.permission.READ_MEDIA_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && ("image" in kinds || "video" in kinds)) {
            add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        }
    }.toTypedArray()
}

private fun kindOf(resolver: ContentResolver, uri: Uri): String? =
    runCatching { resolver.getType(uri) }.getOrNull()?.substringBefore('/')

private const val LOCAL_PICKER = "com.android.providers.media.photopicker"

internal fun originalRow(resolver: ContentResolver, uri: Uri): Uri? = runCatching {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority != MediaStore.AUTHORITY) return null
    val segments = uri.pathSegments
    val picker = segments.firstOrNull() in setOf("picker", "picker_get_content")
    val volume = if (picker) {
        if (segments.size != 5 || segments[2] != LOCAL_PICKER || segments[3] != "media") return null
        if (segments[1].toIntOrNull() != Process.myUid() / 100_000) return null
        MediaStore.VOLUME_EXTERNAL
    } else {
        if (segments.size != 4 || segments[2] != "media") return null
        segments[0]
    }
    val id = segments.lastOrNull()?.toLongOrNull()?.takeIf { it > 0 } ?: return null
    val kind = kindOf(resolver, uri)
    if (!picker && segments[1] != when (kind) {
            "image" -> "images"
            "video" -> "video"
            "audio" -> "audio"
            else -> return null
        }
    ) return null
    val collection = when (kind) {
        "image" -> MediaStore.Images.Media.getContentUri(volume)
        "video" -> MediaStore.Video.Media.getContentUri(volume)
        "audio" -> MediaStore.Audio.Media.getContentUri(volume)
        else -> return null
    }
    val size = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
        ?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            if (cursor.isNull(0)) null else cursor.getLong(0)
        }
    val rows = resolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE),
        "${MediaStore.MediaColumns._ID} = ?",
        arrayOf(id.toString()),
        null,
    )?.use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to (if (cursor.isNull(1)) null else cursor.getLong(1))) }
    }.orEmpty()
    val row = rows.singleOrNull() ?: return null
    if (row.first != id || (size != null && row.second != null && row.second != size)) return null
    ContentUris.withAppendedId(collection, id)
}.getOrNull()
