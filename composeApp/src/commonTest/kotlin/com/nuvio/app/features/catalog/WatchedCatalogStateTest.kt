package com.nuvio.app.features.catalog

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryUiState
import com.nuvio.app.features.library.LibraryWatchedSortOption
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.WatchedUiState
import com.nuvio.app.features.watchprogress.WatchProgressUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchedCatalogStateTest {

    private val watched = WatchedUiState(
        items = listOf(
            WatchedItem(id = "m1", type = "movie", name = "Zulu", markedAtEpochMs = 300),
            WatchedItem(id = "m2", type = "movie", name = "Alpha", markedAtEpochMs = 100),
            WatchedItem(id = "s1", type = "series", name = "Show", season = 1, episode = 2, markedAtEpochMs = 200),
            WatchedItem(id = "s1", type = "series", name = "Show", season = 1, episode = 3, markedAtEpochMs = 250),
        ),
        isLoaded = true,
    )

    @Test
    fun `lists every watched title of the row's type in the chosen order`() {
        val movies = watchedCatalogState(
            CatalogTarget.Watched(contentType = "movie", sortOption = LibraryWatchedSortOption.TITLE_ASC),
            watched,
            WatchProgressUiState(),
            LibraryUiState(),
        )
        assertEquals(listOf("m2", "m1"), movies.items.map { it.id })
        assertFalse(movies.isLoading)

        val series = watchedCatalogState(
            CatalogTarget.Watched(contentType = "series"),
            watched,
            WatchProgressUiState(),
            LibraryUiState(),
        )
        assertEquals(listOf("s1"), series.items.map { it.id })
    }

    @Test
    fun `missing posters are filled from fetched meta without touching existing ones`() {
        val items = listOf(
            MetaPreview(id = "a", type = "movie", name = "A"),
            MetaPreview(id = "b", type = "movie", name = "B", poster = "own-poster"),
        )
        val artwork = mapOf(
            "movie:a" to MetaDetails(id = "a", type = "movie", name = "A", poster = "meta-poster-a", background = "meta-bg-a"),
            "movie:b" to MetaDetails(id = "b", type = "movie", name = "B", poster = "meta-poster-b"),
        )

        val filled = items.withMetaArtwork(artwork)

        assertEquals("meta-poster-a", filled[0].poster)
        assertEquals("meta-bg-a", filled[0].banner)
        assertEquals("own-poster", filled[1].poster)
    }

    @Test
    fun `shows loading until the watch history has loaded`() {
        val state = watchedCatalogState(
            CatalogTarget.Watched(contentType = "movie"),
            WatchedUiState(isLoaded = false),
            WatchProgressUiState(),
            LibraryUiState(),
        )
        assertTrue(state.isLoading)
        assertTrue(state.items.isEmpty())
    }
}
