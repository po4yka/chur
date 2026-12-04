package dev.po4yka.chur.app.vault

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import dev.po4yka.chur.ffi.ObjectProjection

fun viewerPages(objects: List<ObjectProjection>, viewing: ObjectProjection): List<ObjectProjection> =
    if (objects.any { it.id == viewing.id }) objects else listOf(viewing)

internal fun wantsNextPage(settledPage: Int, pageCount: Int, canLoadMore: Boolean): Boolean =
    canLoadMore && settledPage >= pageCount - LOAD_AHEAD

private const val LOAD_AHEAD = 3

@Composable
internal fun ViewerPager(
    pages: List<ObjectProjection>,
    viewing: ObjectProjection,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    onSettled: (ObjectProjection) -> Unit,
    userScrollEnabled: Boolean,
    modifier: Modifier = Modifier,
    page: @Composable (projection: ObjectProjection, settled: Boolean) -> Unit,
) {
    val latestPages by remember { mutableStateOf(pages, referentialEqualityPolicy()) }.apply { value = pages }
    val viewingId by rememberUpdatedState(viewing.id)
    val settle by rememberUpdatedState(onSettled)
    val moreToLoad by rememberUpdatedState(canLoadMore)
    val loadMore by rememberUpdatedState(onLoadMore)
    val state = remember {
        PagerState(currentPage = pages.indexOfFirst { it.id == viewing.id }.coerceAtLeast(0)) { latestPages.size }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.settledPage }.collect { index ->
            latestPages.getOrNull(index)?.takeIf { it.id != viewingId }?.let(settle)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { wantsNextPage(state.settledPage, latestPages.size, moreToLoad) }
            .collect { wanted -> if (wanted) loadMore() }
    }
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        HorizontalPager(
            state = state,
            modifier = modifier,
            beyondViewportPageCount = 0,
            userScrollEnabled = userScrollEnabled,
            key = { pages[it].id },
        ) { index ->
            val projection = pages[index]
            page(projection, projection.id == viewing.id)
        }
    }
}
