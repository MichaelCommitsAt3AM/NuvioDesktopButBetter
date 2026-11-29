package com.nuvio.app.features.library

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry

/**
 * One card on the library's "Watched" tab: a watched movie or series from the
 * watch history, saved to the library or not. A series is one card for the whole
 * show, however many episodes were watched.
 */
internal data class LibraryWatchedEntry(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val releaseInfo: String? = null,
    val lastWatchedEpochMs: Long = 0L,
) {
    val isMovie: Boolean get() = type == "movie"

    val needsArtwork: Boolean get() = poster == null

    fun toMetaPreview(): MetaPreview =
        MetaPreview(id = id, type = type, name = name, poster = poster, banner = banner, logo = logo, releaseInfo = releaseInfo)
}

enum class LibraryWatchedSortOption {
    RECENTLY_WATCHED,
    OLDEST_WATCHED,
    TITLE_ASC,
}

internal data class LibraryWatchedRows(
    val movies: List<LibraryWatchedEntry>,
    val series: List<LibraryWatchedEntry>,
) {
    val isEmpty: Boolean get() = movies.isEmpty() && series.isEmpty()
}

internal fun libraryWatchedEntryKey(entry: LibraryWatchedEntry): String =
    "library-watched:${entry.type}:${entry.id}"

/**
 * Builds the Watched tab from the full watch history: watched movies, series with
 * at least one watched episode, and anything whose progress reached the end.
 * Artwork comes from the library copy of a title when there is one, then from the
 * history and watch progress; titles still without a poster are filled in from
 * their meta by the UI ([withMeta]). Split into movies and series, each ordered by
 * [sortOption].
 */
internal fun buildLibraryWatchedRows(
    watchedItems: List<WatchedItem>,
    progressEntries: List<WatchProgressEntry>,
    libraryItems: List<LibraryItem>,
    sortOption: LibraryWatchedSortOption = LibraryWatchedSortOption.RECENTLY_WATCHED,
): LibraryWatchedRows {
    val libraryById = HashMap<String, LibraryItem>()
    libraryItems.forEach { item ->
        libraryById.getOrPut(item.id) { item }
        item.imdbId?.let { libraryById.getOrPut(it) { item } }
    }
    val progressById = progressEntries.groupBy { it.parentMetaId }
    // Keyed by content id: the history mixes series summaries and single episodes.
    val watchedById = watchedItems.groupBy { it.id }

    val ids = LinkedHashSet<String>().apply {
        addAll(watchedById.keys)
        progressEntries.filter { it.isEffectivelyCompleted }.forEach { add(it.parentMetaId) }
    }

    val entries = ids.mapNotNull { id ->
        val watched = watchedById[id].orEmpty()
        val progress = progressById[id].orEmpty()
        val library = libraryById[id]
        val firstWatched = watched.firstOrNull()
        val firstProgress = progress.firstOrNull()
        val type = library?.type ?: firstWatched?.type ?: firstProgress?.parentMetaType ?: return@mapNotNull null
        val name = library?.name ?: firstWatched?.name ?: firstProgress?.title ?: return@mapNotNull null

        LibraryWatchedEntry(
            id = id,
            type = type,
            name = name,
            poster = library?.poster.nonBlank()
                ?: watched.firstNotNullOfOrNull { it.poster.nonBlank() }
                ?: progress.firstNotNullOfOrNull { it.poster.nonBlank() },
            banner = library?.banner.nonBlank() ?: progress.firstNotNullOfOrNull { it.background.nonBlank() },
            logo = library?.logo.nonBlank() ?: progress.firstNotNullOfOrNull { it.logo.nonBlank() },
            releaseInfo = library?.releaseInfo ?: firstWatched?.releaseInfo,
            lastWatchedEpochMs = maxOf(
                watched.maxOfOrNull { it.markedAtEpochMs } ?: 0L,
                progress.maxOfOrNull { it.lastUpdatedEpochMs } ?: 0L,
            ),
        )
    }.sortedWith(sortOption.comparator)

    val (movies, series) = entries.partition { it.isMovie }
    return LibraryWatchedRows(movies = movies, series = series)
}

/** Fills in the poster, backdrop, logo and release info from the title's meta. */
internal fun LibraryWatchedEntry.withMeta(meta: MetaDetails?): LibraryWatchedEntry =
    if (meta == null) {
        this
    } else {
        copy(
            poster = poster ?: meta.poster.nonBlank(),
            banner = banner ?: meta.background.nonBlank(),
            logo = logo ?: meta.logo.nonBlank(),
            releaseInfo = releaseInfo ?: meta.releaseInfo,
        )
    }

private val LibraryWatchedSortOption.comparator: Comparator<LibraryWatchedEntry>
    get() = when (this) {
        LibraryWatchedSortOption.RECENTLY_WATCHED ->
            compareByDescending<LibraryWatchedEntry> { it.lastWatchedEpochMs }.thenBy { watchedTitleSortKey(it) }
        LibraryWatchedSortOption.OLDEST_WATCHED ->
            compareBy<LibraryWatchedEntry> { it.lastWatchedEpochMs }.thenBy { watchedTitleSortKey(it) }
        LibraryWatchedSortOption.TITLE_ASC ->
            compareBy<LibraryWatchedEntry> { watchedTitleSortKey(it) }.thenByDescending { it.lastWatchedEpochMs }
    }

private val LeadingTitleArticle = Regex("^(the|an|a)\\s+", RegexOption.IGNORE_CASE)

/** Leading "The", "A" and "An" are ignored, matching the Saved tab's title sort. */
private fun watchedTitleSortKey(entry: LibraryWatchedEntry): String =
    entry.name.ifBlank { entry.id }.trim().lowercase().replace(LeadingTitleArticle, "")

private fun String?.nonBlank(): String? = this?.takeIf { it.isNotBlank() }
