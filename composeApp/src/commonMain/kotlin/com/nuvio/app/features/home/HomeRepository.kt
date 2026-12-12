package com.nuvio.app.features.home

import com.nuvio.app.features.profiles.forKidsCatalogs

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.reapplyCustomPosterUrls
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.collection.catalogRouteKey
import com.nuvio.app.features.collection.findCollectionCatalog
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.trakt.TraktPublicListSourceResolver
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.isDesktop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import kotlin.random.Random

private data class HomeCatalogUpdate(
    val request: HomeCatalogDefinition,
    val result: Result<HomeCatalogSection>,
    val complete: Boolean,
)

object HomeRepository {
    private val log = Logger.withTag("HomeRepository")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeRequestKey: String? = null
    private var currentRequestKey: String? = null
    private var currentDefinitions: List<HomeCatalogDefinition> = emptyList()
    private var cachedSections: Map<String, HomeCatalogSection> = emptyMap()
    private var cachedSectionTimestamps: Map<String, Long> = emptyMap()
    private var cachedCollectionHeroItems: List<MetaPreview> = emptyList()
    private var collectionHeroJob: Job? = null
    private var collectionHeroRequestKey: String? = null
    private var lastPublishedCatalogHeroEmpty: Boolean = true
    private var lastErrorMessage: String? = null
    private var publishedSectionsByKey: Map<String, HomeCatalogSection> = emptyMap()
    // The request whose catalog hero is on screen. While that request keeps loading,
    // its hero is kept as is so later catalog pages do not reshuffle the banner.
    private var publishedHeroRequestKey: String? = null

    fun refresh(
        addons: List<ManagedAddon>,
        force: Boolean = false,
        definitions: List<HomeCatalogDefinition>? = null,
    ) {
        val activeAddons = addons.enabledAddons().forKidsCatalogs()
        // Definitions built by the caller come from the unfiltered addon list:
        // keep only the ones the kids policy allows for the active profile.
        val requests = definitions
            ?.let { provided ->
                val allowedManifests = activeAddons.mapTo(mutableSetOf(), ManagedAddon::manifestUrl)
                provided.filter { it.manifestUrl in allowedManifests }
            }
            ?: buildHomeCatalogDefinitions(activeAddons)
        // A profile switch rebuilds the addon list before its manifests resolve.
        // An empty definition list then only means "not known yet", so keep the
        // section cache: catalogs shared with an already-visited profile are
        // reused once the manifests arrive instead of being re-fetched.
        val definitionsPending = requests.isEmpty() && activeAddons.any { it.manifest == null }
        currentDefinitions = requests
        if (!definitionsPending) {
            val requestCacheKeys = requests.mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey)
            cachedSections = cachedSections.filterKeys(requestCacheKeys::contains)
            cachedSectionTimestamps = cachedSectionTimestamps.filterKeys(requestCacheKeys::contains)
        }
        // Sorted: the server's addon list can come back in another order, which does not change
        // what the home has to load (rows are ordered by the home settings when published).
        val requestKey = requests.map(HomeCatalogDefinition::cacheKey).sorted().joinToString(separator = "|")
        currentRequestKey = requestKey

        if (!force && activeRequestKey == requestKey && _uiState.value.isLoading) return

        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        val requestsToFetch = if (force) {
            requests
        } else {
            requests.filter { request ->
                !isHomeCatalogCacheFresh(cachedSectionTimestamps[request.cacheKey], now)
            }
        }

        log.d {
            "refresh() — definitions=${requests.size} reused=${cachedSections.size} fetch=${requestsToFetch.size} pending=$definitionsPending"
        }

        if (requests.isEmpty()) {
            activeJob?.cancel()
            activeJob = null
            activeRequestKey = null
            if (!definitionsPending) {
                cachedSections = emptyMap()
                cachedSectionTimestamps = emptyMap()
            }
            lastErrorMessage = null
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
            )
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = force,
                refreshSources = true,
                requestKey = requestKey,
            )
            return
        }

        if (requestsToFetch.isEmpty()) {
            activeJob?.cancel()
            activeJob = null
            activeRequestKey = null
            lastErrorMessage = null
            publishCurrentState(isLoading = false, requestKey = requestKey)
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = false,
                refreshSources = false,
                requestKey = requestKey,
            )
            return
        }

        activeRequestKey = requestKey

        activeJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        // Publish any definition-matching cached sections before refreshing
        // expired or missing catalogs, so Home can paint immediately.
        publishCurrentState(isLoading = true, requestKey = requestKey)
        activeJob = scope.launch {
            val settingsSnapshot = HomeCatalogSettingsRepository.snapshot()
            val prioritizedRequests = prioritizeDefinitions(
                definitions = requestsToFetch,
                snapshot = settingsSnapshot,
            )
            val loadedSections = linkedMapOf<String, HomeCatalogSection>().apply {
                putAll(cachedSections)
            }
            val heroSourceKeys = prioritizedRequests
                .filter { definition ->
                    settingsSnapshot.heroEnabled &&
                        settingsSnapshot.preferences[definition.key]?.heroSourceEnabled != false
                }
                .mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey)
            val attemptedKeys = mutableSetOf<String>()
            val previewedKeys = mutableSetOf<String>()
            var firstErrorMessage: String? = null
            forEachHomeCatalogUpdate<HomeCatalogDefinition, HomeCatalogUpdate>(prioritizedRequests, HOME_CATALOG_FETCH_BATCH_SIZE, fetch = { request, publish ->
                try {
                    val section = request.toSection(forceRefresh = force, onPreview = { preview ->
                        publish(HomeCatalogUpdate(request, Result.success(preview), complete = false))
                    })
                    publish(HomeCatalogUpdate(request, Result.success(section), complete = true))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    publish(HomeCatalogUpdate(request, Result.failure(error), complete = true))
                }
            }) { (request, result, complete) ->
                if (activeRequestKey != requestKey) return@forEachHomeCatalogUpdate
                val section = result.getOrNull()
                if (section != null) {
                    loadedSections[request.cacheKey] = section
                    // Only a completed preview is fresh. A cancelled/failed
                    // continuation keeps its first page visible but retryable.
                    if (complete) {
                        cachedSectionTimestamps = cachedSectionTimestamps + (request.cacheKey to kotlin.time.Clock.System.now().toEpochMilliseconds())
                    } else {
                        cachedSectionTimestamps = cachedSectionTimestamps - request.cacheKey
                    }
                }
                if (firstErrorMessage == null) firstErrorMessage = result.exceptionOrNull()?.message
                // A hero source counts as resolved once its full fetch finished
                // (success or failure) or its first page has items. Desktop fetches
                // several pages per row, and waiting for all of them left the hero
                // empty long after every row had painted.
                if (complete) attemptedKeys += request.cacheKey
                if (section?.items?.isNotEmpty() == true) previewedKeys += request.cacheKey
                val heroSourcesResolved = heroSourceKeys.all { it in attemptedKeys || it in previewedKeys }
                cachedSections = loadedSections.toMap()
                lastErrorMessage = firstErrorMessage
                publishCurrentState(
                    isLoading = true,
                    requestKey = requestKey,
                    heroSourcesResolved = heroSourcesResolved,
                    keepPublishedHero = true,
                )
            }

            if (activeRequestKey != requestKey) return@launch

            cachedSections = loadedSections.toMap()
            lastErrorMessage = firstErrorMessage
            activeRequestKey = null
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
                keepPublishedHero = true,
            )
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = force,
                refreshSources = true,
                requestKey = requestKey,
            )
        }
    }

    fun applyCurrentSettings() {
        publishCurrentState(
            isLoading = _uiState.value.isLoading,
            requestKey = currentRequestKey,
        )
        ensureCollectionHeroFallback(
            addons = AddonRepository.uiState.value.addons.enabledAddons().forKidsCatalogs(),
            forceRefresh = false,
            refreshSources = false,
            requestKey = currentRequestKey,
        )
    }

    fun clear(preserveCatalogCache: Boolean = false) {
        activeJob?.cancel()
        activeJob = null
        activeRequestKey = null
        currentRequestKey = null
        currentDefinitions = emptyList()
        if (!preserveCatalogCache) {
            cachedSections = emptyMap()
            cachedSectionTimestamps = emptyMap()
        }
        cachedCollectionHeroItems = emptyList()
        collectionHeroJob?.cancel()
        collectionHeroJob = null
        collectionHeroRequestKey = null
        lastPublishedCatalogHeroEmpty = true
        lastErrorMessage = null
        publishedSectionsByKey = emptyMap()
        publishedHeroRequestKey = null
        _uiState.value = HomeUiState()
    }

    private fun publishCurrentState(
        isLoading: Boolean,
        requestKey: String?,
        heroSourcesResolved: Boolean = !isLoading,
        keepPublishedHero: Boolean = false,
    ) {
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        val preferences = snapshot.preferences
        val todayIsoDate = if (snapshot.hideUnreleasedContent) CurrentDateProvider.todayIsoDate() else null
        CustomPosterUrlRepository.ensureLoaded()
        val posterPattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        fun HomeCatalogSection.withReleaseFilter(): HomeCatalogSection =
            if (todayIsoDate == null) this else filterReleasedItems(todayIsoDate)
        fun HomeCatalogSection.withPosterOverlay(): HomeCatalogSection =
            copy(items = items.reapplyCustomPosterUrls(posterPattern))

        val nextPublishedSectionsByKey = mutableMapOf<String, HomeCatalogSection>()
        val sections = currentDefinitions
            .sortedBy { definition -> preferences[definition.key]?.order ?: Int.MAX_VALUE }
            .mapNotNull { definition ->
                val preference = preferences[definition.key]
                if (preference?.enabled == false) return@mapNotNull null

                val section = cachedSections[definition.cacheKey]
                    ?.withPosterOverlay()
                    ?.withReleaseFilter()
                    ?: return@mapNotNull null
                if (section.items.isEmpty()) return@mapNotNull null
                val customTitle = preference?.customTitle.orEmpty()
                val processedSection = section.copy(
                    title = customTitle.ifBlank { definition.titleFor(snapshot.showCatalogType) },
                    // The addon name is not part of the cache key, so a rename shows up here.
                    subtitle = definition.addonName,
                    addonName = definition.addonName,
                )
                // Reuse the previously published instance when nothing about it actually
                // changed. publishCurrentState runs repeatedly while a batch is still loading
                // (and again on unrelated settings changes), and rebuilding every section via
                // copy() on every call broke reference equality for sections that hadn't
                // changed at all — under Compose's strong-skipping mode, an unstable type like
                // HomeCatalogSection can still be skipped by reference equality, but not by
                // structural equality, so a fresh copy() forced every visible shelf to
                // recompose on every publish.
                val stableSection = publishedSectionsByKey[definition.key]
                    ?.takeIf { it == processedSection }
                    ?: processedSection
                nextPublishedSectionsByKey[definition.key] = stableSection
                stableSection
            }
        publishedSectionsByKey = nextPublishedSectionsByKey

        if (sections.isEmpty() && currentDefinitions.isNotEmpty()) {
            val disabledByPreferenceCount = currentDefinitions.count { preferences[it.key]?.enabled == false }
            val missingCachedSectionCount = currentDefinitions.count { definition ->
                preferences[definition.key]?.enabled != false && cachedSections[definition.cacheKey] == null
            }
            val emptyCachedSectionCount = currentDefinitions.count { definition ->
                preferences[definition.key]?.enabled != false &&
                    cachedSections[definition.cacheKey]?.items?.isEmpty() == true
            }
            log.w {
                "publishCurrentState() — 0 sections from ${currentDefinitions.size} definitions: " +
                    "disabledByPreference=$disabledByPreferenceCount missingCachedSection=$missingCachedSectionCount " +
                    "emptyCachedSection=$emptyCachedSectionCount isLoading=$isLoading requestKey=$requestKey"
            }
        }

        if (snapshot.heroEnabled && !heroSourcesResolved) {
            _uiState.value = HomeUiState(
                isLoading = isLoading,
                heroItems = _uiState.value.heroItems,
                sections = sections,
                errorMessage = if (sections.isEmpty()) lastErrorMessage else null,
            )
            return
        }

        val keptHeroItems = _uiState.value.heroItems.takeIf {
            keepPublishedHero && snapshot.heroEnabled && it.isNotEmpty() &&
                requestKey != null && requestKey == publishedHeroRequestKey
        }
        val catalogHeroItems = if (keptHeroItems != null) {
            keptHeroItems
        } else if (snapshot.heroEnabled) {
            val heroRandom = Random((requestKey?.hashCode() ?: 0).absoluteValue + 1)
            currentDefinitions
                .filter { definition -> preferences[definition.key]?.heroSourceEnabled != false }
                .mapNotNull { definition -> cachedSections[definition.cacheKey] }
                .map { section -> section.withPosterOverlay().withReleaseFilter() }
                .flatMap { section -> section.items }
                .distinctBy { item -> "${item.type}:${item.id}" }
                .shuffled(heroRandom)
                .take(HOME_HERO_ITEM_LIMIT)
        } else {
            emptyList()
        }
        lastPublishedCatalogHeroEmpty = snapshot.heroEnabled && catalogHeroItems.isEmpty()
        publishedHeroRequestKey = requestKey.takeIf { catalogHeroItems.isNotEmpty() }
        val heroItems = if (snapshot.heroEnabled) {
            catalogHeroItems.ifEmpty { cachedCollectionHeroItems }
        } else {
            emptyList()
        }

        val nextState = HomeUiState(
            isLoading = isLoading,
            heroItems = heroItems,
            sections = sections,
            errorMessage = if (sections.isEmpty()) lastErrorMessage else null,
        )
        if (_uiState.value != nextState) _uiState.value = nextState
    }

    private suspend fun HomeCatalogDefinition.toSection(
        forceRefresh: Boolean,
        onPreview: suspend (HomeCatalogSection) -> Unit,
    ): HomeCatalogSection {
        serverConnectionId?.let { connectionId -> return toServerSection(connectionId) }
        CustomPosterUrlRepository.ensureLoaded()
        val pattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        fun section(page: CatalogPage): HomeCatalogSection = toSection(page, pattern)
        val page = if (isDesktop) {
            fetchDesktopHomePreview(forceRefresh) { onPreview(section(it)) }
        } else {
            fetchCatalogPage(
                manifestUrl = manifestUrl,
                type = type,
                catalogId = catalogId,
                maxItems = HOME_CATALOG_PREVIEW_FETCH_LIMIT,
                forceRefresh = forceRefresh,
            )
        }
        return section(page)
    }

    private fun HomeCatalogDefinition.toSection(page: CatalogPage, pattern: String): HomeCatalogSection {
        val items = if (pattern.isNotBlank()) page.items.withCustomPosterUrls(pattern) else page.items
        if (items.isEmpty()) {
            return HomeCatalogSection(
                key = key,
                title = defaultTitle,
                subtitle = addonName,
                addonName = addonName,
                target = CatalogTarget.Addon(
                    manifestUrl = manifestUrl,
                    contentType = type,
                    catalogId = catalogId,
                    supportsPagination = supportsPagination,
                ),
                items = emptyList(),
                availableItemCount = 0,
                hasMore = false,
            )
        }

        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = CatalogTarget.Addon(
                manifestUrl = manifestUrl,
                contentType = type,
                catalogId = catalogId,
                supportsPagination = supportsPagination,
            ),
            items = items,
            availableItemCount = page.rawItemCount,
            hasMore = supportsPagination && page.nextSkip != null,
        )
    }

    private suspend fun HomeCatalogDefinition.fetchDesktopHomePreview(
        forceRefresh: Boolean,
        onPreview: suspend (CatalogPage) -> Unit,
    ): CatalogPage = loadHomeCatalogPreview(
        supportsPagination = supportsPagination,
        itemLimit = DESKTOP_HOME_CATALOG_PREVIEW_FETCH_LIMIT,
        maxPages = DESKTOP_HOME_CATALOG_PREVIEW_MAX_PAGES,
        fetch = { nextSkip, remaining ->
            fetchCatalogPage(
                manifestUrl = manifestUrl,
                type = type,
                catalogId = catalogId,
                skip = nextSkip,
                maxItems = remaining,
                forceRefresh = forceRefresh,
            )
        },
        onPreview = onPreview,
    )

    private suspend fun HomeCatalogDefinition.toServerSection(connectionId: String): HomeCatalogSection {
        val target = CatalogTarget.Server(connectionId, catalogId, type)
        val page = ServerCatalog.page(target, skip = 0, limit = HOME_CATALOG_PREVIEW_FETCH_LIMIT)
        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = target,
            items = page.items,
            availableItemCount = page.rawItemCount,
            hasMore = page.nextSkip != null,
        )
    }

    private fun ensureCollectionHeroFallback(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
        refreshSources: Boolean,
        requestKey: String?,
    ) {
        if (!lastPublishedCatalogHeroEmpty) return
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        if (!snapshot.heroEnabled) return
        val collections = enabledCollectionsForHero(snapshot)
        if (collections.isEmpty()) {
            cachedCollectionHeroItems = emptyList()
            collectionHeroRequestKey = null
            return
        }

        val nextRequestKey = collectionHeroRequestKey(
            collections = collections,
            addons = addons,
            snapshot = snapshot,
            requestKey = requestKey,
        )
        if (!refreshSources && collectionHeroRequestKey == nextRequestKey) return

        collectionHeroJob?.cancel()
        collectionHeroRequestKey = nextRequestKey
        cachedCollectionHeroItems = emptyList()
        publishCurrentState(
            isLoading = _uiState.value.isLoading,
            requestKey = requestKey,
        )

        collectionHeroJob = scope.launch {
            val sources = collectionHeroSources(collections)
            val sourceResults = sources.map { source ->
                async {
                    runCatching {
                        source.resolveCollectionHeroItems(
                            addons = addons,
                            forceRefresh = forceRefresh,
                        )
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()
            val random = Random((nextRequestKey.hashCode()).absoluteValue + 7)
            cachedCollectionHeroItems = roundRobinCollectionHeroItems(sourceResults)
                .distinctBy { item -> item.stableKey() }
                .shuffled(random)
                .take(HOME_HERO_ITEM_LIMIT)
            publishCurrentState(
                isLoading = _uiState.value.isLoading,
                requestKey = requestKey,
            )
        }
    }

    private fun enabledCollectionsForHero(snapshot: HomeCatalogSettingsSnapshot): List<Collection> {
        val preferences = snapshot.preferences
        return CollectionRepository.collections.value
            .filter { collection ->
                collection.folders.isNotEmpty() &&
                    preferences["collection_${collection.id}"]?.enabled != false
            }
            .sortedBy { collection ->
                preferences["collection_${collection.id}"]?.order ?: Int.MAX_VALUE
            }
    }

    private fun collectionHeroSources(collections: List<Collection>): List<CollectionSource> =
        collections
            .flatMap { collection -> collection.folders }
            .flatMap { folder -> folder.resolvedSources }
            .take(HOME_COLLECTION_HERO_SOURCE_LIMIT)

    private suspend fun CollectionSource.resolveCollectionHeroItems(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
    ): List<MetaPreview> {
        val page = when {
            isTmdb -> TmdbCollectionSourceResolver.resolve(source = this, page = 1)
            isTrakt -> TraktPublicListSourceResolver.resolve(source = this, page = 1)
            else -> {
                val catalogSource = addonCatalogSource() ?: return emptyList()
                val resolvedCatalog = addons.findCollectionCatalog(catalogSource) ?: return emptyList()
                fetchCatalogPage(
                    manifestUrl = resolvedCatalog.addon.manifestUrl,
                    type = catalogSource.type,
                    catalogId = catalogSource.catalogId,
                    genre = catalogSource.genre,
                    maxItems = HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT,
                    forceRefresh = forceRefresh,
                )
            }
        }
        val items = page.items
        return if (HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) {
            items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
        } else {
            items
        }
    }

    private fun roundRobinCollectionHeroItems(sourceResults: List<List<MetaPreview>>): List<MetaPreview> {
        val iterators = sourceResults.filter { it.isNotEmpty() }.map { it.iterator() }
        if (iterators.isEmpty()) return emptyList()
        val merged = mutableListOf<MetaPreview>()
        var hasMore = true
        while (hasMore && merged.size < HOME_COLLECTION_HERO_SOURCE_LIMIT * HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT) {
            hasMore = false
            iterators.forEach { iterator ->
                if (iterator.hasNext()) {
                    merged.add(iterator.next())
                    hasMore = true
                }
            }
        }
        return merged
    }

    private fun collectionHeroRequestKey(
        collections: List<Collection>,
        addons: List<ManagedAddon>,
        snapshot: HomeCatalogSettingsSnapshot,
        requestKey: String?,
    ): String = buildString {
        append(requestKey.orEmpty())
        append("|hideUnreleased=")
        append(snapshot.hideUnreleasedContent)
        append("|collections=")
        collections.forEach { collection ->
            val preference = snapshot.preferences["collection_${collection.id}"]
            append(collection.id)
            append(":")
            append(preference?.order ?: Int.MAX_VALUE)
            append(":")
            collection.folders.forEach { folder ->
                append(folder.id)
                append("[")
                folder.resolvedSources.forEach { source ->
                    append(collectionSourceKey(source))
                    append(",")
                }
                append("]")
            }
            append(";")
        }
        append("|addons=")
        addons.forEach { addon ->
            append(addon.manifest?.id.orEmpty())
            append(":")
            append(addon.manifestUrl)
            append(":")
            append(addon.manifest?.catalogs?.size ?: 0)
            append(";")
        }
    }

    private fun collectionSourceKey(source: CollectionSource): String =
        source.catalogRouteKey()
}

private const val HOME_HERO_ITEM_LIMIT = 8
private const val HOME_COLLECTION_HERO_SOURCE_LIMIT = 6
private const val HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT = 8
private const val HOME_CATALOG_FETCH_BATCH_SIZE = 4
internal const val HOME_CATALOG_CACHE_TTL_MS = 20 * 60 * 1000L
private const val HOME_CATALOG_PREVIEW_FETCH_LIMIT = 18
private const val DESKTOP_HOME_CATALOG_PREVIEW_FETCH_LIMIT = 64
private const val DESKTOP_HOME_CATALOG_PREVIEW_MAX_PAGES = 4

internal fun isHomeCatalogCacheFresh(fetchedAt: Long?, now: Long): Boolean =
    fetchedAt != null && now >= fetchedAt && now - fetchedAt < HOME_CATALOG_CACHE_TTL_MS

private fun prioritizeDefinitions(
    definitions: List<HomeCatalogDefinition>,
    snapshot: HomeCatalogSettingsSnapshot,
): List<HomeCatalogDefinition> {
    val orderedDefinitions = definitions.sortedBy { definition ->
        snapshot.preferences[definition.key]?.order ?: Int.MAX_VALUE
    }
    val (priority, remainder) = orderedDefinitions.partition { definition ->
        val preference = snapshot.preferences[definition.key]
        if (preference == null) {
            true
        } else {
            preference.enabled || (snapshot.heroEnabled && preference.heroSourceEnabled)
        }
    }
    return priority + remainder
}
