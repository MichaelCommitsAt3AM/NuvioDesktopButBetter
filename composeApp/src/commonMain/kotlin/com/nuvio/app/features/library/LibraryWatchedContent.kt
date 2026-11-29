package com.nuvio.app.features.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.poster.withCustomPosterUrl
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.NuvioViewAllPillSize
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.home.components.HomeSkeletonRow
import kotlinx.coroutines.CancellationException
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.library_filter_sort
import nuvio.composeapp.generated.resources.library_sort_title_asc
import nuvio.composeapp.generated.resources.library_sort_watched_asc
import nuvio.composeapp.generated.resources.library_sort_watched_desc
import nuvio.composeapp.generated.resources.media_movies
import nuvio.composeapp.generated.resources.media_series
import org.jetbrains.compose.resources.stringResource

private const val LIBRARY_WATCHED_ROW_PREVIEW_LIMIT = 18

/** Placeholder rows while the watched history is still loading. */
internal fun LazyListScope.libraryWatchedSkeletonItems() {
    items(count = 2, key = { index -> "library-watched-skeleton:$index" }) {
        HomeSkeletonRow(
            modifier = libraryContentTransitionModifier(),
            horizontalPadding = 16.dp,
        )
    }
}

/**
 * The library's "Watched" tab: a Movies row and a Series row, using the same
 * poster cards as the home screen.
 */
internal fun LazyListScope.libraryWatchedRows(
    rows: LibraryWatchedRows,
    sortOption: LibraryWatchedSortOption,
    onSortSelected: (LibraryWatchedSortOption) -> Unit,
    posterPattern: String,
    onClick: ((MetaPreview) -> Unit)?,
    onLongClick: ((MetaPreview) -> Unit)?,
    onViewAllClick: ((contentType: String) -> Unit)?,
) {
    item(key = "library-watched-controls") {
        NuvioDropdownChip(
            title = stringResource(Res.string.library_filter_sort),
            label = libraryWatchedSortLabel(sortOption),
            selectedKey = sortOption.name,
            options = LibraryWatchedSortOption.entries.map { option ->
                NuvioDropdownOption(key = option.name, label = libraryWatchedSortLabel(option))
            },
            onSelected = { option ->
                LibraryWatchedSortOption.entries.firstOrNull { it.name == option.key }?.let(onSortSelected)
            },
            modifier = libraryContentTransitionModifier()
                .padding(horizontal = 16.dp),
        )
    }
    libraryWatchedRow("movies", rows.movies, sortOption, posterPattern, onClick, onLongClick, onViewAllClick?.let { { it("movie") } })
    libraryWatchedRow("series", rows.series, sortOption, posterPattern, onClick, onLongClick, onViewAllClick?.let { { it("series") } })
}

private fun LazyListScope.libraryWatchedRow(
    kind: String,
    entries: List<LibraryWatchedEntry>,
    sortOption: LibraryWatchedSortOption,
    posterPattern: String,
    onClick: ((MetaPreview) -> Unit)?,
    onLongClick: ((MetaPreview) -> Unit)?,
    onViewAllClick: (() -> Unit)?,
) {
    if (entries.isEmpty()) return
    item(key = "library-watched-row:$kind") {
        val rowState = rememberLazyListState()
        // A new sort order should start from its first title, not wherever the row was.
        var lastSortOption by remember { mutableStateOf(sortOption) }
        LaunchedEffect(sortOption) {
            if (sortOption != lastSortOption) {
                lastSortOption = sortOption
                rowState.scrollToItem(0)
            }
        }
        NuvioShelfSection(
            title = stringResource(if (kind == "movies") Res.string.media_movies else Res.string.media_series),
            // The row previews the first few; the arrow opens the full list.
            entries = entries.take(LIBRARY_WATCHED_ROW_PREVIEW_LIMIT),
            modifier = libraryContentTransitionModifier(),
            onViewAllClick = onViewAllClick,
            viewAllPillSize = NuvioViewAllPillSize.Compact,
            headerHorizontalPadding = 16.dp,
            rowContentPadding = PaddingValues(horizontal = 16.dp),
            key = ::libraryWatchedEntryKey,
            state = rowState,
        ) { entry ->
            LibraryWatchedCard(
                entry = entry,
                posterPattern = posterPattern,
                onClick = onClick,
                onLongClick = onLongClick,
            )
        }
    }
}

@Composable
private fun libraryWatchedSortLabel(option: LibraryWatchedSortOption): String =
    stringResource(
        when (option) {
            LibraryWatchedSortOption.RECENTLY_WATCHED -> Res.string.library_sort_watched_desc
            LibraryWatchedSortOption.OLDEST_WATCHED -> Res.string.library_sort_watched_asc
            LibraryWatchedSortOption.TITLE_ASC -> Res.string.library_sort_title_asc
        },
    )

@Composable
private fun LibraryWatchedCard(
    entry: LibraryWatchedEntry,
    posterPattern: String,
    onClick: ((MetaPreview) -> Unit)?,
    onLongClick: ((MetaPreview) -> Unit)?,
) {
    // A few history entries have no poster: look it up once the card is on screen.
    // Meta fetches are cached in memory, so scrolling back doesn't refetch.
    val resolved by produceState(initialValue = entry, entry) {
        if (!entry.needsArtwork) return@produceState
        val meta = runCatching { MetaDetailsRepository.fetchCardArtwork(entry.type, entry.id) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        value = entry.withMeta(meta)
    }
    val preview = remember(resolved, posterPattern) {
        resolved.toMetaPreview().let {
            if (posterPattern.isNotBlank()) it.withCustomPosterUrl(posterPattern) else it
        }
    }
    HomePosterCard(
        item = preview,
        // Everything on this tab is watched, so every card gets the tick.
        isWatched = true,
        onClick = onClick?.let { { it(preview) } },
        onLongClick = onLongClick?.let { { it(preview) } },
    )
}
