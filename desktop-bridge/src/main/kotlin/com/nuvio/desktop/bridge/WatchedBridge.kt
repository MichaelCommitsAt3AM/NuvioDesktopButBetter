package com.nuvio.desktop.bridge

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryDisplaySettingsRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibraryWatchedEntry
import com.nuvio.app.features.library.LibraryWatchedSortOption
import com.nuvio.app.features.library.buildLibraryWatchedRows
import com.nuvio.app.features.library.withMeta
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The Library's Watched tab: a Movies row and a Series row built by the shared
 * Kotlin [buildLibraryWatchedRows] from the full watch history, in the remembered
 * watched sort. Each row carries a preview of its first titles; the row arrow
 * opens the full list through `catalog.open` with source `watched`.
 */
object WatchedBridge {
    internal const val PREVIEW_LIMIT = 18

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Fires when fetched artwork arrives, so the runtime re-emits the snapshot. */
    val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    // A few history entries carry no poster. Their meta is fetched once (a few at a
    // time) and kept for the session: it describes the title, not the profile.
    private val artwork = ConcurrentHashMap<String, MetaDetails>()
    private val requested = ConcurrentHashMap.newKeySet<String>()
    private val fetchLimit = Semaphore(4)

    suspend fun dispatch(method: String, params: JsonObject): JsonElement? = when (method) {
        "watched.snapshot" -> snapshot()
        "watched.setSort" -> {
            val sort = params["sort"]?.jsonPrimitive?.contentOrNull ?: error("sort is required")
            LibraryDisplaySettingsRepository.setWatchedSortOption(
                LibraryWatchedSortOption.entries.firstOrNull { it.name.equals(sort, ignoreCase = true) }
                    ?: error("Unknown watched sort: $sort"),
            )
            snapshot()
        }
        else -> null
    }

    fun snapshot(): JsonObject {
        WatchedRepository.ensureLoaded()
        WatchProgressRepository.ensureLoaded()
        LibraryRepository.ensureLoaded()
        LibraryDisplaySettingsRepository.ensureLoaded()
        val watched = WatchedRepository.uiState.value
        val sort = LibraryDisplaySettingsRepository.uiState.value.watchedSortOption
        val rows = buildLibraryWatchedRows(
            watchedItems = watched.items,
            progressEntries = WatchProgressRepository.uiState.value.entries,
            libraryItems = LibraryRepository.uiState.value.sections.flatMap { it.items },
            sortOption = sort,
        )
        val movies = rows.movies.take(PREVIEW_LIMIT)
        val series = rows.series.take(PREVIEW_LIMIT)
        requestArtwork(movies + series)
        return buildJsonObject {
            put("loading", !watched.isLoaded)
            put("sort", sort.name.lowercase())
            put("sortOptions", JsonArray(LibraryWatchedSortOption.entries.map { JsonPrimitive(it.name.lowercase()) }))
            put("movies", row("movie", movies, rows.movies.size))
            put("series", row("series", series, rows.series.size))
        }
    }

    private fun row(contentType: String, preview: List<LibraryWatchedEntry>, total: Int) = buildJsonObject {
        put("key", "watched:$contentType")
        put("total", total)
        put("items", JsonArray(preview.map { entry -> mediaJson(entry.withMeta(artwork[artworkKey(entry)]).toMetaPreview()) }))
    }

    private fun requestArtwork(entries: List<LibraryWatchedEntry>) {
        entries.filter { it.needsArtwork }.forEach { entry ->
            val key = artworkKey(entry)
            if (artwork.containsKey(key) || !requested.add(key)) return@forEach
            scope.launch {
                val meta = fetchLimit.withPermit {
                    runCatching { MetaDetailsRepository.fetch(entry.type, entry.id) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                }
                if (meta != null) {
                    artwork[key] = meta
                    changes.tryEmit(Unit)
                }
            }
        }
    }

    private fun artworkKey(entry: LibraryWatchedEntry) = "${entry.type}:${entry.id}"

    internal fun mediaJson(item: MetaPreview) = buildJsonObject {
        put("id", item.id)
        put("type", item.type)
        put("name", item.name)
        put("poster", item.poster?.let(::JsonPrimitive) ?: JsonNull)
        put("rawPoster", item.rawPosterUrl?.let(::JsonPrimitive) ?: JsonNull)
        put("background", (item.banner ?: item.landscapePoster)?.let(::JsonPrimitive) ?: JsonNull)
        put("logo", item.logo?.let(::JsonPrimitive) ?: JsonNull)
        put("description", item.description?.let(::JsonPrimitive) ?: JsonNull)
        put("releaseInfo", item.releaseInfo?.let(::JsonPrimitive) ?: JsonNull)
        put("rating", item.imdbRating?.let(::JsonPrimitive) ?: JsonNull)
        put("genres", JsonArray(item.genres.map(::JsonPrimitive)))
    }
}
