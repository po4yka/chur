package dev.po4yka.chur.app.vault

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.ffi.QuerySort
import dev.po4yka.chur.ffi.QueryScope
import dev.po4yka.chur.ffi.ObjectQuery
import dev.po4yka.chur.app.ChurController
import dev.po4yka.chur.ffi.AlbumSummary
import dev.po4yka.chur.ffi.TagSummary

enum class MediaKindFilter(private val englishLabel: String, private val russianLabel: String, mediaClass: Int) {
    PHOTOS("Photos", "Фото", MEDIA_CLASS_IMAGE),
    VIDEOS("Videos", "Видео", MEDIA_CLASS_VIDEO),
    AUDIO("Audio", "Аудио", MEDIA_CLASS_AUDIO),
    FILES("Files", "Файлы", 4),
    ;

    val label: String get() = utilityText(englishLabel, russianLabel)

    val bit: Int = 1 shl (mediaClass - 1)
}

private val allKindsMask = MediaKindFilter.entries.fold(0) { mask, kind -> mask or kind.bit }

fun toggleKindFilter(current: Int, kind: MediaKindFilter): Int {
    val next = if (current == 0) kind.bit else current xor kind.bit
    return if (next == 0 || next == allKindsMask) 0 else next
}

fun sortChoices(album: Boolean): List<QuerySort> =
    if (album) listOf(QuerySort.ALBUM_MANUAL, QuerySort.CAPTURE_DESC,
        QuerySort.CAPTURE_ASC, QuerySort.IMPORT_DESC)
    else listOf(QuerySort.CAPTURE_DESC, QuerySort.CAPTURE_ASC, QuerySort.IMPORT_DESC)

fun sortLabel(sort: QuerySort, trash: Boolean): String = when (sort) {
    QuerySort.ALBUM_MANUAL -> utilityText("Manual order", "Вручную")
    QuerySort.CAPTURE_DESC -> if (trash) utilityText("Recently deleted", "Сначала недавно удалённые") else utilityText("Newest capture", "Сначала новые снимки")
    QuerySort.CAPTURE_ASC -> if (trash) utilityText("Oldest deleted", "Сначала давно удалённые") else utilityText("Oldest capture", "Сначала старые снимки")
    QuerySort.IMPORT_DESC -> utilityText("Recently imported", "Сначала недавно импортированные")
}

data class BrowseSearchScope(
    val destination: VaultDestination,
    val album: String?,
    val tag: String?,
    val favorites: Boolean,
    val trash: Boolean,
    val quarantine: Boolean,
    val recentlyAdded: Boolean,
)

fun browseSearchScope(
    destination: VaultDestination, album: AlbumSummary?, tag: TagSummary?,
    favorites: Boolean, trash: Boolean, quarantine: Boolean, recentlyAdded: Boolean,
) = BrowseSearchScope(destination, album?.id, tag?.id, favorites, trash, quarantine, recentlyAdded)

class BrowseNavigation {
    var destination by mutableStateOf(VaultDestination.LIBRARY)
    var searchFocusRequest by mutableStateOf<Long?>(null)
    var terms by mutableStateOf("")
    var openAlbum by mutableStateOf<AlbumSummary?>(null)
    var openTag by mutableStateOf<TagSummary?>(null)
    var favoritesOnly by mutableStateOf(false)
    var trashOpen by mutableStateOf(false)
    var quarantineOpen by mutableStateOf(false)
    var recentlyAdded by mutableStateOf(false)
    var selection by mutableStateOf(emptySet<String>())
    var mediaSort by mutableStateOf(QuerySort.CAPTURE_DESC)
    var albumSort by mutableStateOf(QuerySort.ALBUM_MANUAL)
    var mediaKinds by mutableStateOf(0)

    fun navigate(target: VaultDestination, album: AlbumSummary? = null) {
        destination = target
        terms = ""
        searchFocusRequest = null
        openAlbum = album.takeIf { target == VaultDestination.ALBUMS }
        openTag = null
        favoritesOnly = false
        trashOpen = false
        quarantineOpen = false
        recentlyAdded = false
        selection = emptySet()
    }

    fun toggleSelection(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }

    internal fun query(): ObjectQuery? = browseQuery(
        destination, openAlbum, openTag, favoritesOnly, trashOpen, terms,
        mediaSort, albumSort, mediaKinds, quarantineOpen, recentlyAdded,
    ) ?: if (destination == VaultDestination.SEARCH) ObjectQuery(QueryScope.SEARCH, terms = "") else null

    fun load(controller: ChurController) {
        val query = query()
        when {
            query != null -> controller.load(query)
            destination == VaultDestination.ALBUMS -> controller.loadAlbums()
            destination == VaultDestination.SETTINGS -> controller.loadSlots()
        }
    }
}

internal data class BrowseQueryLocation(
    val scope: BrowseSearchScope,
    val terms: String,
    val mediaSort: QuerySort,
    val albumSort: QuerySort,
    val kinds: Int,
) {
    fun isTextChangeFrom(previous: BrowseQueryLocation?): Boolean = previous != null &&
        previous.terms != terms && previous.copy(terms = terms) == this
}

fun browseQuery(
    destination: VaultDestination,
    album: AlbumSummary?,
    tag: TagSummary?,
    favorites: Boolean,
    trash: Boolean,
    terms: String,
    mediaSort: QuerySort,
    albumSort: QuerySort,
    kinds: Int,
    quarantine: Boolean = false,
    recentlyAdded: Boolean = false,
): ObjectQuery? {
    val normalizedTerms = terms.trim().takeIf { it.isNotEmpty() }
    return when {
        album != null -> ObjectQuery(QueryScope.ALBUM, sort = albumSort,
            kinds = kinds, scopeId = album.albumId)
        destination == VaultDestination.LIBRARY && trash ->
            ObjectQuery(QueryScope.TRASH, sort = mediaSort, kinds = kinds)
        destination == VaultDestination.LIBRARY && quarantine ->
            ObjectQuery(QueryScope.QUARANTINE, sort = mediaSort, kinds = kinds)
        destination == VaultDestination.LIBRARY && tag != null ->
            ObjectQuery(QueryScope.TAG, sort = mediaSort, kinds = kinds, scopeId = tag.tagId)
        destination == VaultDestination.LIBRARY && favorites ->
            ObjectQuery(QueryScope.FAVORITES, sort = mediaSort, kinds = kinds)
        destination == VaultDestination.LIBRARY && recentlyAdded ->
            ObjectQuery(QueryScope.TIMELINE, sort = QuerySort.IMPORT_DESC, kinds = kinds)
        destination == VaultDestination.LIBRARY ->
            ObjectQuery(QueryScope.TIMELINE, sort = mediaSort, kinds = kinds)
        destination == VaultDestination.SEARCH && terms.isNotBlank() ->
            ObjectQuery(QueryScope.SEARCH, sort = mediaSort, kinds = kinds)
        else -> null
    }?.let { query ->
        query.copy(terms = normalizedTerms.takeUnless { query.scope == QueryScope.TRASH })
    }
}

@Composable
fun MediaKindFilters(kinds: Int, onKinds: (Int) -> Unit) {
    val colors = LocalChurColors.current
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState())
            .padding(horizontal = ChurSpacing.gutter),
        horizontalArrangement = Arrangement.spacedBy(ChurSpacing.one),
    ) {
        FilterChip(
            selected = kinds == 0,
            onClick = { onKinds(0) },
            label = { Text(utilityText("All", "Все")) },
            leadingIcon = if (kinds == 0) ({ Text("✓") }) else null,
            modifier = Modifier.heightIn(min = 48.dp),
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = colors.accentSoft,
                selectedLabelColor = colors.accent,
                selectedLeadingIconColor = colors.accent,
            ),
        )
        MediaKindFilter.entries.forEach { kind ->
            val selected = kinds and kind.bit != 0
            FilterChip(
                selected = selected,
                onClick = { onKinds(toggleKindFilter(kinds, kind)) },
                label = { Text(kind.label) },
                leadingIcon = if (selected) ({ Text("✓") }) else null,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.accentSoft,
                    selectedLabelColor = colors.accent,
                    selectedLeadingIconColor = colors.accent,
                ),
            )
        }
    }
}

@Composable
fun MediaPresentationControls(
    view: ContentView,
    onViewChange: (ContentView) -> Unit,
    concealed: Boolean,
    onConcealedChange: (Boolean) -> Unit,
    sort: QuerySort? = null,
    album: Boolean = false,
    trash: Boolean = false,
    recentlyAdded: Boolean = false,
    onSort: (QuerySort) -> Unit = {},
) {
    val colors = LocalChurColors.current
    var expanded by remember { mutableStateOf(false) }
    val order = when {
        recentlyAdded -> utilityText("Recently added", "Недавно добавленные")
        sort != null -> sortLabel(sort, trash)
        else -> null
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ChurSpacing.gutter),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box {
            TextButton(onClick = { expanded = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(listOfNotNull(viewLabel(view), order).joinToString(" · ") + " ▾", color = colors.accent)
            }
            PrivateDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                ContentView.entries.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text("${if (view == choice) "✓ " else ""}${viewLabel(choice)}") },
                        onClick = { expanded = false; onViewChange(choice) },
                    )
                }
                if (sort != null && !recentlyAdded) {
                    HorizontalDivider()
                    sortChoices(album).forEach { choice ->
                        DropdownMenuItem(
                            text = { Text("${if (sort == choice) "✓ " else ""}${sortLabel(choice, trash)}") },
                            onClick = { expanded = false; onSort(choice) },
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.heightIn(min = 48.dp)
                .toggleable(value = concealed, role = Role.Switch, onValueChange = onConcealedChange)
                .padding(horizontal = ChurSpacing.one),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ChurSpacing.one),
        ) {
            Text(utilityText("Hide thumbnails", "Скрыть миниатюры"), style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
            Switch(checked = concealed, onCheckedChange = null)
        }
    }
}

private fun viewLabel(view: ContentView): String =
    if (view == ContentView.GRID) utilityText("Grid", "Сетка") else utilityText("List", "Список")
