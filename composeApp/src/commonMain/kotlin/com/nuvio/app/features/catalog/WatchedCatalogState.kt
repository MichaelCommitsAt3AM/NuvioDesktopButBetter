package com.nuvio.app.features.catalog

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryUiState
import com.nuvio.app.features.library.buildLibraryWatchedRows
import com.nuvio.app.features.watched.WatchedUiState
import com.nuvio.app.features.watchprogress.WatchProgressUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The full-screen list behind a Watched-tab row's arrow: every watched movie (or
 * series) from the watch history, in the order the tab was sorted by when opened.
 */
internal fun watchedCatalogStates(
    target: CatalogTarget.Watched,
    watched: Flow<WatchedUiState>,
    progress: Flow<WatchProgressUiState>,
    library: Flow<LibraryUiState>,
): Flow<CatalogUiState> =
    combine(watched, progress, library) { watchedState, progressState, libraryState ->
        watchedCatalogState(target, watchedState, progressState, libraryState)
    }.distinctUntilChanged()

internal fun watchedArtworkKey(item: MetaPreview): String = "${item.type}:${item.id}"

/** Fills posters (and backdrops / logos) the watch history didn't have from fetched meta. */
internal fun List<MetaPreview>.withMetaArtwork(artwork: Map<String, MetaDetails>): List<MetaPreview> =
    if (artwork.isEmpty()) {
        this
    } else {
        map { item ->
            val meta = artwork[watchedArtworkKey(item)] ?: return@map item
            item.copy(
                poster = item.poster ?: meta.poster?.takeIf { it.isNotBlank() },
                banner = item.banner ?: meta.background?.takeIf { it.isNotBlank() },
                logo = item.logo ?: meta.logo?.takeIf { it.isNotBlank() },
                releaseInfo = item.releaseInfo ?: meta.releaseInfo,
            )
        }
    }

internal fun watchedCatalogState(
    target: CatalogTarget.Watched,
    watched: WatchedUiState,
    progress: WatchProgressUiState,
    library: LibraryUiState,
): CatalogUiState {
    val rows = buildLibraryWatchedRows(
        watchedItems = watched.items,
        progressEntries = progress.entries,
        libraryItems = library.sections.flatMap { it.items },
        sortOption = target.sortOption,
    )
    val entries = if (target.contentType == "movie") rows.movies else rows.series
    return CatalogUiState(
        items = entries.map { it.toMetaPreview() }.let(::dedupeCatalogItems),
        isLoading = !watched.isLoaded,
    )
}
