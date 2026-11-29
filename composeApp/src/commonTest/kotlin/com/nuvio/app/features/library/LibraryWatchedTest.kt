package com.nuvio.app.features.library

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryWatchedTest {

    private fun libraryItem(id: String, type: String) = LibraryItem(
        id = id,
        type = type,
        name = "lib-$id",
        poster = "poster-$id",
        banner = "banner-$id",
        logo = "logo-$id",
        savedAtEpochMs = 0L,
    )

    private fun watched(id: String, type: String, at: Long, season: Int? = null, episode: Int? = null) =
        WatchedItem(id = id, type = type, name = id, poster = "hist-poster-$id", season = season, episode = episode, markedAtEpochMs = at)

    private fun progress(
        id: String,
        updatedAt: Long,
        season: Int? = null,
        episode: Int? = null,
        background: String? = null,
        completed: Boolean = false,
    ) = WatchProgressEntry(
        contentType = if (season == null) "movie" else "series",
        parentMetaId = id,
        parentMetaType = if (season == null) "movie" else "series",
        videoId = "$id:$season:$episode",
        title = id,
        background = background,
        seasonNumber = season,
        episodeNumber = episode,
        lastPositionMs = 1L,
        durationMs = 1L,
        lastUpdatedEpochMs = updatedAt,
        isCompleted = completed,
    )

    @Test
    fun `includes watched movies that are not saved to the library, newest first`() {
        val rows = buildLibraryWatchedRows(
            watchedItems = listOf(
                watched("tt-saved", "movie", at = 100),
                watched("tt-unsaved", "movie", at = 500),
            ),
            progressEntries = listOf(progress("tt-finished", updatedAt = 300, completed = true)),
            libraryItems = listOf(libraryItem("tt-saved", "movie")),
        )

        assertEquals(listOf("tt-unsaved", "tt-finished", "tt-saved"), rows.movies.map { it.id })
        assertTrue(rows.series.isEmpty())

        val saved = rows.movies.last()
        assertEquals("poster-tt-saved", saved.poster)
        assertEquals("banner-tt-saved", saved.banner)
        assertEquals("logo-tt-saved", saved.logo)

        val unsaved = rows.movies.first()
        assertEquals("hist-poster-tt-unsaved", unsaved.poster)
        assertNull(unsaved.banner)
        assertFalse(unsaved.needsArtwork)

        val finished = rows.movies[1]
        assertNull(finished.poster)
        assertTrue(finished.needsArtwork)
    }

    @Test
    fun `a series is one card for the whole show, in the series row`() {
        val rows = buildLibraryWatchedRows(
            watchedItems = listOf(
                watched("tt9", "series", at = 100, season = 1, episode = 3),
                watched("tt9", "series", at = 300, season = 2, episode = 8),
                watched("tt1", "movie", at = 200),
            ),
            progressEntries = listOf(
                progress("tt9", updatedAt = 300, season = 2, episode = 8, background = "show-backdrop"),
            ),
            libraryItems = emptyList(),
        )

        assertEquals(listOf("tt1"), rows.movies.map { it.id })
        val show = rows.series.single()
        assertEquals("tt9", show.id)
        assertEquals("hist-poster-tt9", show.poster)
        assertEquals("show-backdrop", show.banner)
        assertEquals(300L, show.lastWatchedEpochMs)
    }

    @Test
    fun `each row follows the chosen sort`() {
        val history = listOf(
            WatchedItem(id = "a", type = "movie", name = "The Zebra", markedAtEpochMs = 300),
            WatchedItem(id = "b", type = "movie", name = "Apple", markedAtEpochMs = 100),
            WatchedItem(id = "c", type = "movie", name = "Mango", markedAtEpochMs = 200),
            WatchedItem(id = "s1", type = "series", name = "Show B", season = 1, episode = 1, markedAtEpochMs = 50),
            WatchedItem(id = "s2", type = "series", name = "Show A", season = 1, episode = 1, markedAtEpochMs = 60),
        )
        fun sorted(option: LibraryWatchedSortOption) =
            buildLibraryWatchedRows(history, emptyList(), emptyList(), option)

        assertEquals(listOf("a", "c", "b"), sorted(LibraryWatchedSortOption.RECENTLY_WATCHED).movies.map { it.id })
        assertEquals(listOf("b", "c", "a"), sorted(LibraryWatchedSortOption.OLDEST_WATCHED).movies.map { it.id })
        // "The Zebra" sorts under Z, not T.
        assertEquals(listOf("b", "c", "a"), sorted(LibraryWatchedSortOption.TITLE_ASC).movies.map { it.id })
        assertEquals(listOf("s2", "s1"), sorted(LibraryWatchedSortOption.TITLE_ASC).series.map { it.id })
        assertEquals(listOf("s1", "s2"), sorted(LibraryWatchedSortOption.OLDEST_WATCHED).series.map { it.id })
    }

    @Test
    fun `the watched sort choice is remembered`() {
        val state = LibraryDisplaySettingsUiState(watchedSortOption = LibraryWatchedSortOption.TITLE_ASC)
        assertEquals(
            LibraryWatchedSortOption.TITLE_ASC,
            decodeLibraryDisplaySettings(encodeLibraryDisplaySettings(state)).watchedSortOption,
        )
        // Settings saved before this option existed fall back to Recently Watched.
        assertEquals(
            LibraryWatchedSortOption.RECENTLY_WATCHED,
            decodeLibraryDisplaySettings("""{"layout_mode":"HORIZONTAL","sort_option":"DEFAULT"}""").watchedSortOption,
        )
    }

    @Test
    fun `meta fills in a missing poster, backdrop and logo`() {
        val finished = buildLibraryWatchedRows(
            watchedItems = emptyList(),
            progressEntries = listOf(progress("tt1", updatedAt = 1, completed = true)),
            libraryItems = emptyList(),
        ).movies.single()
        assertTrue(finished.needsArtwork)

        val resolved = finished.withMeta(
            MetaDetails(id = "tt1", type = "movie", name = "M", poster = "meta-poster", background = "meta-backdrop", logo = "meta-logo"),
        )
        assertEquals("meta-poster", resolved.poster)
        assertEquals("meta-backdrop", resolved.banner)
        assertEquals("meta-logo", resolved.logo)
        assertFalse(resolved.needsArtwork)

        assertEquals(finished, finished.withMeta(null))
    }
}
