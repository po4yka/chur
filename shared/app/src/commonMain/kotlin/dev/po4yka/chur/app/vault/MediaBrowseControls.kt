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
import dev.po4yka.chur.ffi.AlbumSummary
import dev.po4yka.chur.ffi.TagSummary

/** The catalog's four allocated media classes, encoded as ObjectQuery.kinds bits. */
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

/** Zero means all classes. Toggling the last selected kind returns to all. */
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

/** The visible search owner, excluding its text so consecutive edits share one scope. */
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

/** Keeps the same native search responder only while a text edit registers its query. */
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

/** One query builder for both hosts, so a filter always runs before paging. */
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
        // `DESIGN.md` §20.3: quarantined objects stay out of the ordinary library; this is where they stay reachable.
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
        // Trash has no retained FTS rows; its contents are deliberately not searchable.
        query.copy(terms = normalizedTerms.takeUnless { query.scope == QueryScope.TRASH })
    }
}

/** Controls query-backed ordering and class filtering before pagination occurs. */
@Composable
fun MediaSortFilterControls(
    sort: QuerySort,
    kinds: Int,
    album: Boolean,
    trash: Boolean,
    onSort: (QuerySort) -> Unit,
    onKinds: (Int) -> Unit,
    recentlyAdded: Boolean = false,
) {
    val colors = LocalChurColors.current
    var expanded by remember { mutableStateOf(false) }
    Column {
        Row(modifier = Modifier.padding(horizontal = ChurSpacing.gutter)) {
            if (recentlyAdded) {
                Text(utilityText("Order: Recently added", "Порядок: недавно добавленные"),
                    modifier = Modifier.heightIn(min = 48.dp).padding(vertical = 12.dp),
                    color = colors.inkMuted)
            } else Box {
                TextButton(onClick = { expanded = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(utilityText("Sort: ${sortLabel(sort, trash)} ▾", "Сортировка: ${sortLabel(sort, trash)} ▾"), color = colors.accent)
                }
                PrivateDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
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
}

/** The state and label form one switch node, including during selection. */
@Composable
fun MediaPresentationControls(
    view: ContentView,
    onViewChange: (ContentView) -> Unit,
    concealed: Boolean,
    onConcealedChange: (Boolean) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ChurSpacing.gutter),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        ContentViewToggle(view, onViewChange, modifier = Modifier)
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
