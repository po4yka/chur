package dev.po4yka.chur.app

import dev.po4yka.chur.app.vault.MediaKindFilter
import dev.po4yka.chur.app.vault.BrowseNavigation
import dev.po4yka.chur.app.vault.BrowseQueryLocation
import dev.po4yka.chur.app.vault.browseSearchScope
import dev.po4yka.chur.app.vault.ThumbnailRendition
import dev.po4yka.chur.app.vault.VaultUiState
import dev.po4yka.chur.app.vault.thumbnailRendition
import dev.po4yka.chur.app.vault.VaultDestination
import dev.po4yka.chur.app.vault.browseQuery
import dev.po4yka.chur.app.vault.sortChoices
import dev.po4yka.chur.app.vault.toggleKindFilter
import dev.po4yka.chur.app.vault.sortLabel
import dev.po4yka.chur.ffi.AlbumSummary
import dev.po4yka.chur.ffi.TagSummary
import dev.po4yka.chur.ffi.QueryScope
import dev.po4yka.chur.ffi.QuerySort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaBrowseControlsTest {
    @Test
    fun changing_destination_resets_selection_and_dispatches_the_correct_page() {
        val browse = BrowseNavigation()
        val album = AlbumSummary(ByteArray(16) { 7 }, 0, "Album")
        browse.navigate(VaultDestination.ALBUMS, album)
        assertEquals(QueryScope.ALBUM, browse.query()?.scope)
        browse.toggleSelection("one")
        browse.toggleSelection("two")
        browse.toggleSelection("one")
        assertEquals(setOf("two"), browse.selection)
        browse.terms = "old"
        browse.navigate(VaultDestination.SEARCH)
        assertTrue(browse.selection.isEmpty())
        assertNull(browse.openAlbum)
        assertEquals(QueryScope.SEARCH, browse.query()?.scope)
        assertEquals("", browse.query()?.terms)
        browse.navigate(VaultDestination.SETTINGS)
        assertNull(browse.query())
        browse.navigate(VaultDestination.ALBUMS)
        assertNull(browse.query())
    }

    @Test
    fun an_unlocked_session_hides_photos_video_posters_and_audio_covers_by_default() {
        val state = VaultUiState()
        assertTrue(state.thumbnailsConcealed)
        listOf(1, 2, 3).forEach { mediaKind ->
            assertEquals(ThumbnailRendition.Mosaic, thumbnailRendition(mediaKind, state.thumbnailsConcealed))
            assertEquals(ThumbnailRendition.Plain, thumbnailRendition(mediaKind, concealed = false))
        }
        listOf(4).forEach { mediaKind ->
            assertEquals(ThumbnailRendition.Plain, thumbnailRendition(mediaKind, state.thumbnailsConcealed))
        }
    }

    @Test
    fun kind_chips_form_a_catalog_bitmask_and_all_resets_it() {
        val photos = toggleKindFilter(0, MediaKindFilter.PHOTOS)
        val both = toggleKindFilter(photos, MediaKindFilter.VIDEOS)
        assertEquals(1, photos)
        assertEquals(3, both)
        assertEquals(2, toggleKindFilter(both, MediaKindFilter.PHOTOS))
        assertEquals(0, toggleKindFilter(photos, MediaKindFilter.PHOTOS))
        assertEquals(0, toggleKindFilter(7, MediaKindFilter.FILES))
    }

    @Test
    fun query_keeps_sort_and_kind_filter_inside_each_scope() {
        val album = AlbumSummary(ByteArray(16) { 7 }, 0, "Album")
        val albumQuery = browseQuery(VaultDestination.ALBUMS, album, null, false, false,
            "", QuerySort.IMPORT_DESC, QuerySort.ALBUM_MANUAL, 3)!!
        assertEquals(QueryScope.ALBUM, albumQuery.scope)
        assertEquals(QuerySort.ALBUM_MANUAL, albumQuery.sort)
        assertEquals(3, albumQuery.kinds)
        assertTrue(albumQuery.scopeId!!.contentEquals(album.albumId))

        val search = browseQuery(VaultDestination.SEARCH, null, null, false, false,
            "  kittens  ", QuerySort.CAPTURE_ASC, QuerySort.ALBUM_MANUAL, 4)!!
        assertEquals(QueryScope.SEARCH, search.scope)
        assertEquals(QuerySort.CAPTURE_ASC, search.sort)
        assertEquals(4, search.kinds)
        assertEquals("kittens", search.terms)
        assertNull(browseQuery(VaultDestination.SEARCH, null, null, false, false,
            "   ", QuerySort.CAPTURE_DESC, QuerySort.ALBUM_MANUAL, 0))
        assertTrue(QuerySort.ALBUM_MANUAL !in sortChoices(album = false))

        val tag = TagSummary(ByteArray(16) { 8 }, "Trip")
        val tagged = browseQuery(VaultDestination.LIBRARY, null, tag, true, false,
            "", QuerySort.IMPORT_DESC, QuerySort.ALBUM_MANUAL, 2)!!
        assertEquals(QueryScope.TAG, tagged.scope)
        assertTrue(tagged.scopeId!!.contentEquals(tag.tagId))
        assertEquals(QuerySort.IMPORT_DESC, tagged.sort)
        assertEquals(2, tagged.kinds)
        assertEquals(QueryScope.TRASH, browseQuery(VaultDestination.LIBRARY, null, null,
            false, true, "", QuerySort.CAPTURE_ASC, QuerySort.ALBUM_MANUAL, 0)!!.scope)
        assertEquals("Oldest deleted", sortLabel(QuerySort.CAPTURE_ASC, trash = true))
    }
    @Test
    fun recently_added_uses_import_order_and_keeps_the_kind_filter_in_the_timeline_query() {
        val query = browseQuery(VaultDestination.LIBRARY, null, null, false, false,
            "", QuerySort.CAPTURE_ASC, QuerySort.ALBUM_MANUAL, 8, recentlyAdded = true)!!
        assertEquals(QueryScope.TIMELINE, query.scope)
        assertEquals(QuerySort.IMPORT_DESC, query.sort)
        assertEquals(8, query.kinds)
        assertNull(query.scopeId)
        assertNull(query.terms)
        val ordinary = browseQuery(VaultDestination.LIBRARY, null, null, false, false,
            "", QuerySort.CAPTURE_ASC, QuerySort.ALBUM_MANUAL, 8)!!
        assertEquals(QuerySort.CAPTURE_ASC, ordinary.sort, "leaving the scope preserves the chosen library order")
        assertNull(browseQuery(VaultDestination.SEARCH, null, null, false, false,
            "", QuerySort.CAPTURE_ASC, QuerySort.ALBUM_MANUAL, 0, recentlyAdded = true))
    }

    @Test
    fun search_terms_filter_the_original_scope_without_changing_album_identity_order_or_kinds() {
        val album = AlbumSummary(ByteArray(16) { 7 }, 0, "Album")
        val tag = TagSummary(ByteArray(16) { 8 }, "Tag")
        val albumQuery = browseQuery(VaultDestination.ALBUMS, album, null, false, false,
            "  indexed words  ", QuerySort.CAPTURE_ASC, QuerySort.ALBUM_MANUAL, 3)!!
        assertEquals(QueryScope.ALBUM, albumQuery.scope)
        assertTrue(album.albumId.contentEquals(albumQuery.scopeId))
        assertEquals(QuerySort.ALBUM_MANUAL, albumQuery.sort)
        assertEquals(3, albumQuery.kinds)
        assertEquals("indexed words", albumQuery.terms)

        fun query(favorites: Boolean = false, trash: Boolean = false,
            quarantine: Boolean = false, recent: Boolean = false, withTag: Boolean = false) =
            browseQuery(VaultDestination.LIBRARY, null, tag.takeIf { withTag }, favorites, trash,
                "  indexed words  ", QuerySort.CAPTURE_ASC, QuerySort.ALBUM_MANUAL, 4,
                quarantine = quarantine, recentlyAdded = recent)!!
        listOf(
            QueryScope.TIMELINE to query(), QueryScope.FAVORITES to query(favorites = true),
            QueryScope.QUARANTINE to query(quarantine = true),
            QueryScope.TAG to query(withTag = true), QueryScope.TIMELINE to query(recent = true),
        ).forEach { (scope, scoped) ->
            assertEquals(scope, scoped.scope)
            assertEquals("indexed words", scoped.terms)
            assertEquals(4, scoped.kinds)
        }
        assertEquals(QueryScope.TRASH, query(trash = true).scope)
        assertNull(query(trash = true).terms, "Trash deliberately retains no searchable FTS rows")
        assertTrue(tag.tagId.contentEquals(query(withTag = true).scopeId))
        assertEquals(QuerySort.IMPORT_DESC, query(recent = true).sort)
    }

    @Test
    fun clearing_a_scoped_search_restores_the_original_scope_but_blank_global_search_stays_empty() {
        val album = AlbumSummary(ByteArray(16) { 7 }, 0, "Album")
        val query = browseQuery(VaultDestination.ALBUMS, album, null, false, false,
            "  ", QuerySort.CAPTURE_DESC, QuerySort.ALBUM_MANUAL, 0)!!
        assertEquals(QueryScope.ALBUM, query.scope)
        assertTrue(album.albumId.contentEquals(query.scopeId))
        assertNull(query.terms)
        assertNull(browseQuery(VaultDestination.SEARCH, null, null, false, false,
            "  ", QuerySort.CAPTURE_DESC, QuerySort.ALBUM_MANUAL, 0))
    }

    @Test
    fun only_text_edits_keep_the_native_search_responder_across_query_registration() {
        val album = AlbumSummary(ByteArray(16) { 7 }, 0, "Album")
        val scope = browseSearchScope(VaultDestination.ALBUMS, album, null, false, false, false, false)
        val previous = BrowseQueryLocation(scope, "cat", QuerySort.CAPTURE_DESC, QuerySort.ALBUM_MANUAL, 0)
        val edited = previous.copy(terms = "cats")
        assertTrue(edited.isTextChangeFrom(previous))
        assertTrue(previous.copy(terms = "").isTextChangeFrom(previous))
        assertFalse(previous.isTextChangeFrom(previous))
        assertFalse(edited.isTextChangeFrom(null))
        assertFalse(edited.copy(kinds = 1).isTextChangeFrom(previous))
        assertFalse(edited.copy(albumSort = QuerySort.IMPORT_DESC).isTextChangeFrom(previous))
        assertFalse(edited.copy(scope = scope.copy(album = "another-album")).isTextChangeFrom(previous))
        assertFalse(edited.copy(scope = scope.copy(destination = VaultDestination.SEARCH, album = null)).isTextChangeFrom(previous))
    }

}
