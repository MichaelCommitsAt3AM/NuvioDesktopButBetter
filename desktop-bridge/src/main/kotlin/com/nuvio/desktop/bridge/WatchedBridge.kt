package com.nuvio.desktop.bridge

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryDisplaySettingsRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibraryWatchedEntry
import com.nuvio.app.features.library.LibraryWatchedSortOption
import com.nuvio.app.features.library.buildLibraryWatchedRows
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
    /** Titles a row starts with, and how many more each `watched.loadMore` adds. */
    internal const val PAGE_SIZE = 18

    // How many titles each row ("movie", "series") currently shows. Rows grow as the
    // user scrolls them; this is a view setting, so it isn't saved.
    private val rowLimits = ConcurrentHashMap<String, Int>()
    private fun rowLimit(row: String) = rowLimits[row] ?: PAGE_SIZE

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Fires when fetched artwork arrives, so the runtime re-emits the snapshot. */
    val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    // Many history entries (especially ones synced from another device) carry no
    // poster. Their artwork is fetched from the title's meta, which is slow (add-on
    // plus TMDB enrichment), so what comes back is saved on disk and reused on later
    // launches. It describes the title, not the profile.
    @Serializable
    internal data class SavedArtwork(
        val poster: String? = null,
        val background: String? = null,
        val logo: String? = null,
        val releaseInfo: String? = null,
    )
    private val json = Json { ignoreUnknownKeys = true }
    private val store by lazy { DesktopStorage.store("nuvio_watched_artwork") }
    private val artwork = ConcurrentHashMap<String, SavedArtwork>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    // A lookup that found nothing (add-ons still loading, offline) is retried on a
    // later snapshot, but not more than once a minute.
    private val failedAt = ConcurrentHashMap<String, Long>()
    private const val RETRY_AFTER_MS = 60_000L
    private const val MAX_ARTWORK_REQUEST = 60
    private val fetchLimit = Semaphore(8)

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
        "watched.loadMore" -> {
            val row = params["row"]?.jsonPrimitive?.contentOrNull
            require(row == "movie" || row == "series") { "row must be movie or series" }
            rowLimits[row] = rowLimit(row) + PAGE_SIZE
            snapshot()
        }
        // The UI reports the poster-less cards that are on screen; only those are looked up.
        "watched.artwork" -> {
            val requested = (params["items"] as? JsonArray).orEmpty().mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val type = item["type"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val id = item["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                type to id
            }
            requestArtwork(requested.take(MAX_ARTWORK_REQUEST))
            buildJsonObject { put("requested", requested.size.coerceAtMost(MAX_ARTWORK_REQUEST)) }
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
        val movies = rows.movies.take(rowLimit("movie"))
        val series = rows.series.take(rowLimit("series"))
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
        put("hasMore", preview.size < total)
        put("items", JsonArray(preview.map { entry -> mediaJson(entry.withSavedArtwork().toMetaPreview()) }))
    }

    private fun requestArtwork(titles: List<Pair<String, String>>) {
        val now = System.currentTimeMillis()
        titles.forEach { (type, id) ->
            val key = artworkKey(type, id)
            if (saved(key) != null) return@forEach
            if ((failedAt[key] ?: 0L) + RETRY_AFTER_MS > now) return@forEach
            if (!inFlight.add(key)) return@forEach
            scope.launch {
                try {
                    val meta = fetchLimit.withPermit {
                        runCatching { MetaDetailsRepository.fetchCardArtwork(type, id) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                    }
                    if (meta == null || meta.poster.isNullOrBlank()) {
                        failedAt[key] = System.currentTimeMillis()
                    } else {
                        save(key, meta)
                        failedAt.remove(key)
                        changes.tryEmit(Unit)
                    }
                } finally {
                    inFlight.remove(key)
                }
            }
        }
    }

    private fun artworkKey(type: String, id: String) = "$type:$id"

    private fun saved(key: String): SavedArtwork? = artwork[key]
        ?: store.getString(key)
            ?.let { runCatching { json.decodeFromString<SavedArtwork>(it) }.getOrNull() }
            ?.also { artwork[key] = it }

    private fun save(key: String, meta: MetaDetails) {
        val value = SavedArtwork(
            poster = meta.poster?.takeIf { it.isNotBlank() },
            background = meta.background?.takeIf { it.isNotBlank() },
            logo = meta.logo?.takeIf { it.isNotBlank() },
            releaseInfo = meta.releaseInfo?.takeIf { it.isNotBlank() },
        )
        artwork[key] = value
        store.putString(key, json.encodeToString(SavedArtwork.serializer(), value))
    }

    private fun LibraryWatchedEntry.withSavedArtwork(): LibraryWatchedEntry {
        val art = saved(artworkKey(type, id)) ?: return this
        return copy(
            poster = poster ?: art.poster,
            banner = banner ?: art.background,
            logo = logo ?: art.logo,
            releaseInfo = releaseInfo ?: art.releaseInfo,
        )
    }

    /** The full-screen Watched list reuses the saved artwork, so its posters show at once too. */
    fun withSavedArtwork(item: MetaPreview): MetaPreview {
        val art = saved(artworkKey(item.type, item.id)) ?: return item
        return item.copy(
            poster = item.poster ?: art.poster,
            banner = item.banner ?: art.background,
            logo = item.logo ?: art.logo,
            releaseInfo = item.releaseInfo ?: art.releaseInfo,
        )
    }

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
