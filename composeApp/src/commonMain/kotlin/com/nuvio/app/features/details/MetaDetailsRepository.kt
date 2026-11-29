package com.nuvio.app.features.details

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.addons.supportsResource
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.servers.ServerUserStateProjection
import com.nuvio.app.features.servers.message
import com.nuvio.app.features.servers.serverFailure
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.tmdb.TmdbSettings
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.trakt.TraktConnectionMode
import com.nuvio.app.features.trakt.TraktRelatedRepository
import com.nuvio.app.features.trakt.MoreLikeThisSourcePreference
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.trakt.shouldUseTraktMoreLikeThis
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

object MetaDetailsRepository {
    private data class CachedMetaEntry(
        val baseMeta: MetaDetails,
        val metaScreenMeta: MetaDetails? = null,
        val metaScreenSettingsFingerprint: String? = null,
    )

    private val log = Logger.withTag("MetaDetailsRepo")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _uiState = MutableStateFlow(MetaDetailsUiState())
    val uiState: StateFlow<MetaDetailsUiState> = _uiState.asStateFlow()
    private var activeRequestKey: String? = null
    private var activeLoadJob: Job? = null
    private val cachedMetaByRequestKey = mutableMapOf<String, CachedMetaEntry>()
    private val enrichmentJobsByRequestKey = mutableMapOf<String, Job>()
    private val enrichmentTokensByRequestKey = mutableMapOf<String, Any>()
    private val loadingSectionsByRequestKey = mutableMapOf<String, Set<MetaDetailsSection>>()

    fun load(type: String, id: String) {
        log.d { "load() called — type=$type id=$id" }
        val requestKey = "$type:$id"
        ServerItemRef.parse(id)?.let { ref ->
            loadServerMeta(requestKey, ref)
            return
        }
        val currentState = _uiState.value
        val mdbListSettings = MdbListSettingsRepository.snapshot()
        val metaScreenSettingsFingerprint = buildMetaScreenSettingsFingerprint(mdbListSettings)

        if (activeRequestKey != requestKey) {
            activeLoadJob?.cancel()
            activeLoadJob = null
            cancelEnrichmentsExcept(requestKey)
        }

        cachedMetaByRequestKey[requestKey]?.let { cachedEntry ->
            cachedEntry.metaScreenMeta
                ?.takeIf { cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint }
                ?.let { cachedMeta ->
                    _uiState.value = MetaDetailsUiState(meta = cachedMeta.withUnreleasedFilter())
                    activeRequestKey = requestKey
                    return
                }

            val cachedBaseMeta = cachedEntry.baseMeta
            if (enrichmentJobsByRequestKey[requestKey]?.isActive == true) {
                // Do not fall back to the addon-only snapshot while a richer result is
                // already on screen; that would flash the page back to unenriched data.
                val currentMeta = currentState.meta?.takeIf { it.id == id && it.type == type }
                _uiState.value = MetaDetailsUiState(
                    meta = (currentMeta ?: cachedBaseMeta).withUnreleasedFilter(),
                    loadingSections = loadingSectionsByRequestKey[requestKey].orEmpty(),
                )
                activeRequestKey = requestKey
                return
            }
            activeRequestKey = requestKey
            startBackgroundEnrichment(
                requestKey, cachedBaseMeta, id, type, mdbListSettings, metaScreenSettingsFingerprint,
            )
            val visibleMeta = currentState.meta?.takeIf { it.id == id && it.type == type }
            _uiState.value = MetaDetailsUiState(
                meta = (visibleMeta ?: cachedBaseMeta).withUnreleasedFilter(),
                loadingSections = loadingSectionsByRequestKey[requestKey].orEmpty(),
            )
            return
        }

        if (currentState.meta?.type == type && currentState.meta.id == id && !currentState.isLoading) {
            log.d { "Skipping reload for cached meta — type=$type id=$id" }
            activeRequestKey = requestKey
            return
        }

        if (currentState.isLoading && activeRequestKey == requestKey) {
            log.d { "Request already in flight — type=$type id=$id" }
            return
        }

        activeRequestKey = requestKey
        _uiState.value = MetaDetailsUiState(isLoading = true)

        activeLoadJob = scope.launch {
            try {
            val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
            val manifests = findReadyMetaManifests(type = type, id = metaLookupId)

            if (manifests.isEmpty()) {
                val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id)
                if (tmdbMeta != null) {
                    publishLoadedMeta(
                        requestKey = requestKey,
                        meta = tmdbMeta,
                        fallbackItemId = id,
                        fallbackItemType = type,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    )
                    return@launch
                }

                log.w { "No addon provides meta for type=$type id=$id" }
                _uiState.value = MetaDetailsUiState(
                    errorMessage = getString(Res.string.details_no_addon_meta),
                )
                activeRequestKey = null
                return@launch
            }

            for (manifest in manifests) {
                val result = withContext(Dispatchers.Default) {
                    tryFetchMeta(
                        manifest = manifest,
                        type = type,
                        id = metaLookupId,
                        includeTmdb = false,
                        includeMdbList = false,
                    )
                }
                if (result != null) {
                    if (activeRequestKey != requestKey) return@launch
                    publishLoadedMeta(
                        requestKey = requestKey,
                        meta = result,
                        fallbackItemId = metaLookupId,
                        fallbackItemType = type,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    )
                    return@launch
                }
            }

            val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id)
            if (tmdbMeta != null) {
                if (activeRequestKey != requestKey) return@launch
                publishLoadedMeta(
                    requestKey = requestKey,
                    meta = tmdbMeta,
                    fallbackItemId = id,
                    fallbackItemType = type,
                    mdbListSettings = mdbListSettings,
                    metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                )
                return@launch
            }

            if (activeRequestKey == requestKey) {
                _uiState.value = MetaDetailsUiState(
                    errorMessage = getString(Res.string.details_load_failed_all_addons),
                )
                activeRequestKey = null
            }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log.e(e) { "Failed to load details — type=$type id=$id" }
                if (activeRequestKey == requestKey) {
                    _uiState.value = MetaDetailsUiState(
                        errorMessage = e.message?.takeIf { it.isNotBlank() }
                            ?: getString(Res.string.details_load_failed_all_addons),
                    )
                    activeRequestKey = null
                }
            }
        }
    }

    fun peek(type: String, id: String): MetaDetails? {
        val requestKey = "$type:$id"
        val currentMeta = _uiState.value.meta?.takeIf { it.type == type && it.id == id }
        if (currentMeta != null) return currentMeta

        val metaScreenSettingsFingerprint = buildMetaScreenSettingsFingerprint(MdbListSettingsRepository.snapshot())
        val cachedEntry = cachedMetaByRequestKey[requestKey] ?: return null
        val cachedMeta = cachedEntry.metaScreenMeta
            ?.takeIf { cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint }
            ?: cachedEntry.baseMeta
        return cachedMeta.withUnreleasedFilter()
    }

    fun clear() {
        activeLoadJob?.cancel()
        activeLoadJob = null
        activeRequestKey = null
        enrichmentJobsByRequestKey.values.forEach(Job::cancel)
        enrichmentJobsByRequestKey.clear()
        enrichmentTokensByRequestKey.clear()
        loadingSectionsByRequestKey.clear()
        cachedMetaByRequestKey.clear()
        _uiState.value = MetaDetailsUiState()
    }

    suspend fun fetch(type: String, id: String, cacheResult: Boolean = true): MetaDetails? {
        val requestKey = "$type:$id"
        cachedMetaByRequestKey[requestKey]?.let { return it.baseMeta }
        ServerItemRef.parse(id)?.let { ref ->
            return runCatching { ServerCatalog.details(ref).meta }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
                ?.also { if (cacheResult) cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = it) }
        }

        val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
        val manifests = findReadyMetaManifests(type = type, id = metaLookupId)

        for (manifest in manifests) {
            // Fork: the add-on request alone is bounded by FETCH_TIMEOUT_MS. TMDB
            // enrichment of long series can outlast it, and must then fall back to
            // the add-on's metadata instead of discarding it (which left streams
            // opened from Continue Watching without title details).
            val base = withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                tryFetchMeta(
                    manifest = manifest,
                    type = type,
                    id = metaLookupId,
                    includeTmdb = false,
                    includeMdbList = false,
                )
            }
            val result = base?.let { meta ->
                try {
                    withTimeoutOrNull(FETCH_TMDB_ENRICH_TIMEOUT_MS) {
                        TmdbMetadataService.enrichMeta(
                            meta = meta,
                            fallbackItemId = metaLookupId,
                            settings = TmdbSettingsRepository.snapshot(),
                        )
                    } ?: meta
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    log.e(error) { "TMDB enrichment failed for $type:$metaLookupId; using add-on metadata" }
                    meta
                }
            }
            if (result != null) {
                if (cacheResult) {
                    cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = result)
                }
                return result
            }
        }

        return tryFetchTmdbFallbackMeta(type = type, id = id)?.also { result ->
            if (cacheResult) {
                cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = result)
            }
        }
    }

    private fun loadServerMeta(requestKey: String, ref: ServerItemRef) {
        if (_uiState.value.isLoading && activeRequestKey == requestKey) return
        activeRequestKey = requestKey
        _uiState.value = MetaDetailsUiState(
            isLoading = true,
            meta = cachedMetaByRequestKey[requestKey]?.baseMeta,
        )
        scope.launch {
            val result = runCatching { ServerCatalog.details(ref) }
            if (activeRequestKey != requestKey) return@launch
            result.fold(
                onSuccess = { details ->
                    val meta = details.meta
                    ServerUserStateProjection.apply(details)
                    cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = meta)
                    _uiState.value = MetaDetailsUiState(meta = meta)
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    log.w { "Server details failed: ${error.serverFailure()}" }
                    val cached = cachedMetaByRequestKey[requestKey]?.baseMeta
                    _uiState.value = MetaDetailsUiState(
                        meta = cached,
                        errorMessage = if (cached == null) getString(error.serverFailure().message()) else null,
                    )
                    if (cached == null) activeRequestKey = null
                },
            )
        }
    }

    private const val FETCH_TIMEOUT_MS = 5_000L
    // Fork: separate budget for TMDB enrichment in fetch(); slower enrichment keeps the add-on metadata.
    private const val FETCH_TMDB_ENRICH_TIMEOUT_MS = 8_000L
    private const val METADATA_PROVIDER_READY_TIMEOUT_MS = 10_000L
    private const val TMDB_ENRICH_TIMEOUT_MS = 30_000L
    private const val MDBLIST_ENRICH_TIMEOUT_MS = 5_000L

    /**
     * Artwork for a poster card (poster, backdrop, logo, release info): the first
     * add-on's meta as is, without TMDB or MDBList enrichment, which only the details
     * page needs and which makes a lookup several times slower. The full details
     * meta is reused when it is already cached. Results are not cached, so the
     * details page still loads its enriched meta. The standalone TMDB meta is only
     * a last resort, for titles no add-on serves.
     */
    suspend fun fetchCardArtwork(type: String, id: String): MetaDetails? {
        cachedMetaByRequestKey["$type:$id"]?.let { return it.baseMeta }
        ServerItemRef.parse(id)?.let { ref ->
            return runCatching { ServerCatalog.details(ref).meta }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }
        val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
        for (manifest in findReadyMetaManifests(type = type, id = metaLookupId)) {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                tryFetchMeta(manifest = manifest, type = type, id = metaLookupId, includeTmdb = false, includeMdbList = false)
            }?.let { return it }
        }
        return tryFetchTmdbFallbackMeta(type = type, id = id)
    }

    private suspend fun tryFetchMeta(
        manifest: AddonManifest,
        type: String,
        id: String,
        includeTmdb: Boolean,
        includeMdbList: Boolean,
    ): MetaDetails? {
        val url = buildAddonResourceUrl(
            manifestUrl = manifest.transportUrl,
            resource = "meta",
            type = type,
            id = id,
        )

        return try {
            TmdbSettingsRepository.ensureLoaded()
            log.d { "Fetching meta from: $url" }
            val payload = fetchAddonResponseText(url)
            log.d { "Raw payload length=${payload.length}, first 500 chars: ${payload.take(500)}" }
            val result = MetaDetailsParser.parse(payload)
            val tmdbEnriched = if (includeTmdb) {
                withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                    TmdbMetadataService.enrichMeta(
                        meta = result,
                        fallbackItemId = id,
                        settings = TmdbSettingsRepository.snapshot(),
                    )
                } ?: result
            } else {
                result
            }
            val enriched = if (includeMdbList) {
                MdbListSettingsRepository.ensureLoaded()
                withTimeoutOrNull(MDBLIST_ENRICH_TIMEOUT_MS) {
                    MdbListMetadataService.enrichMeta(
                        meta = tmdbEnriched,
                        fallbackItemId = id,
                        settings = MdbListSettingsRepository.snapshot(),
                    )
                } ?: tmdbEnriched
            } else {
                tmdbEnriched
            }
            log.d { "Parsed meta: type=${enriched.type}, name=${enriched.name}, videos=${enriched.videos.size}" }
            if (enriched.videos.isNotEmpty()) {
                val first = enriched.videos.first()
                log.d { "First video: id=${first.id} title=${first.title} s=${first.season} e=${first.episode} embeddedStreams=${first.streams.size}" }
            }
            enriched
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log.e(e) { "Failed to fetch/parse meta from $url (manifest=${manifest.transportUrl})" }
            null
        }
    }

    private suspend fun findReadyMetaManifests(type: String, id: String): List<AddonManifest> {
        AddonRepository.initialize()

        findMetaManifests(AddonRepository.uiState.value, type, id).takeIf { it.isNotEmpty() }?.let { return it }

        if (!AddonRepository.uiState.value.hasPendingEnabledAddonManifests()) {
            return emptyList()
        }

        val readyState = withTimeoutOrNull(METADATA_PROVIDER_READY_TIMEOUT_MS) {
            AddonRepository.uiState.first { state ->
                findMetaManifests(state, type, id).isNotEmpty() ||
                    !state.hasPendingEnabledAddonManifests()
            }
        } ?: AddonRepository.uiState.value

        return findMetaManifests(readyState, type, id)
    }

    private fun findMetaManifests(state: com.nuvio.app.features.addons.AddonsUiState, type: String, id: String): List<AddonManifest> =
        state.addons
            .enabledAddons()
            .mapNotNull { it.manifest }
            .filter { manifest -> manifest.supportsResource("meta", type, id) }

    private fun com.nuvio.app.features.addons.AddonsUiState.hasPendingEnabledAddonManifests(): Boolean =
        addons.enabledAddons().any { addon -> addon.manifest == null && addon.isRefreshing }

    private suspend fun resolveMetaLookupId(itemId: String, itemType: String): String {
        val tmdbId = itemId
            .takeIf { it.startsWith("tmdb:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.substringBefore(':')
            ?.toIntOrNull()
            ?: return itemId

        return withTimeoutOrNull(FETCH_TIMEOUT_MS) {
            TmdbService.tmdbToImdb(tmdbId = tmdbId, mediaType = itemType)
        }
            ?.takeIf { it.isNotBlank() }
            ?: itemId
    }

    private suspend fun tryFetchTmdbFallbackMeta(type: String, id: String): MetaDetails? =
        withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
            TmdbMetadataService.fetchStandaloneMeta(
                type = type,
                id = id,
                settings = TmdbSettingsRepository.snapshot(),
            )
        }

    private suspend fun publishLoadedMeta(
        requestKey: String,
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
        mdbListSettings: com.nuvio.app.features.mdblist.MdbListSettings,
        metaScreenSettingsFingerprint: String,
    ) {
        if (activeRequestKey != requestKey) return
        val cachedEntry = CachedMetaEntry(baseMeta = meta)
        cachedMetaByRequestKey[requestKey] = cachedEntry
        activeRequestKey = requestKey

        startBackgroundEnrichment(
            requestKey = requestKey,
            meta = meta,
            fallbackItemId = fallbackItemId,
            fallbackItemType = fallbackItemType,
            mdbListSettings = mdbListSettings,
            metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
        )
        _uiState.value = MetaDetailsUiState(
            meta = meta.withUnreleasedFilter(),
            loadingSections = loadingSectionsByRequestKey[requestKey].orEmpty(),
        )
    }

    private fun startBackgroundEnrichment(
        requestKey: String,
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
        mdbListSettings: com.nuvio.app.features.mdblist.MdbListSettings,
        metaScreenSettingsFingerprint: String,
    ) {
        if (enrichmentJobsByRequestKey[requestKey]?.isActive == true) return

        val tmdbSettings = TmdbSettingsRepository.snapshot()
        loadingSectionsByRequestKey[requestKey] = pendingTmdbSections(
            meta = meta,
            settings = tmdbSettings,
            hasAccess = TmdbSettingsRepository.hasEffectiveAccess(),
        )
        val token = Any()
        enrichmentTokensByRequestKey[requestKey] = token
        enrichmentJobsByRequestKey[requestKey] = scope.launch {
            try {
                var latestTmdbMeta = meta
                val tmdbAttempt = withContext(Dispatchers.Default) {
                    withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                        TmdbMetadataService.enrichMeta(
                            meta = meta,
                            fallbackItemId = fallbackItemId,
                            settings = tmdbSettings,
                            includeEpisodes = false,
                            onProgress = { partial, pending ->
                                withContext(Dispatchers.Main) {
                                    if (enrichmentTokensByRequestKey[requestKey] !== token) return@withContext
                                    latestTmdbMeta = partial
                                    val remaining = buildSet {
                                        if (com.nuvio.app.features.tmdb.TmdbEnrichmentStage.TRAILERS in pending) add(MetaDetailsSection.TRAILERS)
                                        if (com.nuvio.app.features.tmdb.TmdbEnrichmentStage.MORE_LIKE_THIS in pending) add(MetaDetailsSection.MORE_LIKE_THIS)
                                        if (com.nuvio.app.features.tmdb.TmdbEnrichmentStage.COLLECTION in pending) add(MetaDetailsSection.COLLECTION)
                                    }
                                    loadingSectionsByRequestKey[requestKey] = remaining
                                    if (activeRequestKey == requestKey) {
                                        _uiState.value = MetaDetailsUiState(
                                            meta = partial.withUnreleasedFilter(), loadingSections = remaining,
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
                if (enrichmentTokensByRequestKey[requestKey] !== token) return@launch
                loadingSectionsByRequestKey.remove(requestKey)
                val tmdbEnrichedMeta = tmdbAttempt ?: latestTmdbMeta
                cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = meta)
                if (activeRequestKey == requestKey) {
                    _uiState.value = MetaDetailsUiState(meta = tmdbEnrichedMeta.withUnreleasedFilter())
                }
                val enrichedMeta = if (shouldEnrichForMetaScreen(tmdbEnrichedMeta, fallbackItemId, mdbListSettings)) {
                    withContext(Dispatchers.Default) {
                        enrichForMetaScreen(
                            requestKey = requestKey,
                            meta = tmdbEnrichedMeta,
                            fallbackItemId = fallbackItemId,
                            fallbackItemType = fallbackItemType,
                            settings = mdbListSettings,
                            settingsFingerprint = metaScreenSettingsFingerprint,
                        )
                    }
                } else {
                    tmdbEnrichedMeta
                }

                if (enrichmentTokensByRequestKey[requestKey] !== token) return@launch
                cachedMetaByRequestKey[requestKey] = CachedMetaEntry(
                    baseMeta = meta,
                    metaScreenMeta = enrichedMeta,
                    metaScreenSettingsFingerprint = metaScreenSettingsFingerprint.takeIf { tmdbAttempt != null },
                )
                if (activeRequestKey == requestKey) {
                    _uiState.value = MetaDetailsUiState(meta = enrichedMeta.withUnreleasedFilter())
                }

                // Episode metadata can require one request per season. Run it
                // only after the core details and related titles are visible.
                val episodeEnrichedMeta = withContext(Dispatchers.Default) {
                    withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                        TmdbMetadataService.enrichEpisodes(
                            meta = enrichedMeta,
                            fallbackItemId = fallbackItemId,
                            settings = tmdbSettings,
                        )
                    } ?: enrichedMeta
                }
                if (enrichmentTokensByRequestKey[requestKey] !== token) return@launch
                if (episodeEnrichedMeta != enrichedMeta) {
                    cachedMetaByRequestKey[requestKey] = CachedMetaEntry(
                        baseMeta = meta,
                        metaScreenMeta = episodeEnrichedMeta,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint.takeIf { tmdbAttempt != null },
                    )
                    if (activeRequestKey == requestKey) {
                        _uiState.value = MetaDetailsUiState(meta = episodeEnrichedMeta.withUnreleasedFilter())
                    }
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                log.w(error) { "Background metadata enrichment failed for $requestKey; keeping addon metadata" }
            } finally {
                if (enrichmentTokensByRequestKey[requestKey] === token) {
                    loadingSectionsByRequestKey.remove(requestKey)
                    enrichmentTokensByRequestKey.remove(requestKey)
                    enrichmentJobsByRequestKey.remove(requestKey)
                    if (activeRequestKey == requestKey) {
                        _uiState.value = _uiState.value.copy(loadingSections = emptySet())
                    }
                }
            }
        }
    }

    private fun cancelEnrichmentsExcept(requestKey: String) {
        enrichmentJobsByRequestKey
            .filterKeys { it != requestKey }
            .values
            .forEach(Job::cancel)
        enrichmentJobsByRequestKey.keys.retainAll(setOf(requestKey))
        enrichmentTokensByRequestKey.keys.retainAll(setOf(requestKey))
        loadingSectionsByRequestKey.keys.retainAll(setOf(requestKey))
    }

    private suspend fun enrichForMetaScreen(
        requestKey: String,
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
        settingsFingerprint: String,
    ): MetaDetails {
        val mdbListEnrichedMeta = withTimeoutOrNull(MDBLIST_ENRICH_TIMEOUT_MS) {
            MdbListMetadataService.enrichMeta(
                meta = meta,
                fallbackItemId = fallbackItemId,
                settings = settings,
            )
        } ?: meta
        val enrichedMeta = applyMoreLikeThisSource(
            meta = mdbListEnrichedMeta,
            fallbackItemId = fallbackItemId,
            fallbackItemType = fallbackItemType,
        )

        cachedMetaByRequestKey[requestKey] = cachedMetaByRequestKey[requestKey]
            ?.copy(
                metaScreenMeta = enrichedMeta,
                metaScreenSettingsFingerprint = settingsFingerprint,
            )
            ?: CachedMetaEntry(
                baseMeta = meta,
                metaScreenMeta = enrichedMeta,
                metaScreenSettingsFingerprint = settingsFingerprint,
            )

        return enrichedMeta
    }

    private suspend fun applyMoreLikeThisSource(
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
    ): MetaDetails {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()

        val trackingSettings = TrackingSettingsRepository.uiState.value
        val isTraktAuthenticated = TraktAuthRepository.uiState.value.mode == TraktConnectionMode.CONNECTED

        // Simkl source
        if (shouldUseSimklMoreLikeThis(trackingSettings.moreLikeThisSource) &&
            supportsMoreLikeThis(meta, fallbackItemType)
        ) {
            val items = runCatching {
                com.nuvio.app.features.simkl.SimklRelatedRepository.getRelated(
                    meta = meta,
                    fallbackItemId = fallbackItemId,
                    fallbackItemType = fallbackItemType,
                )
            }.onFailure { error ->
                log.w { "Failed to load Simkl related titles for ${meta.id}: ${error.message}" }
            }.getOrDefault(emptyList())

            return meta.copy(
                moreLikeThis = items,
                moreLikeThisSource = MoreLikeThisSource.SIMKL.takeIf { items.isNotEmpty() },
            )
        }

        // Trakt source
        val shouldUseTrakt = shouldUseTraktMoreLikeThis(
            isAuthenticated = isTraktAuthenticated,
            source = trackingSettings.moreLikeThisSource,
        ) && supportsMoreLikeThis(meta, fallbackItemType)

        if (shouldUseTrakt) {
            val items = runCatching {
                TraktRelatedRepository.getRelated(
                    meta = meta,
                    fallbackItemId = fallbackItemId,
                    fallbackItemType = fallbackItemType,
                )
            }.onFailure { error ->
                log.w { "Failed to load Trakt related titles for ${meta.id}: ${error.message}" }
            }.getOrDefault(emptyList())

            if (items.isNotEmpty()) {
                return meta.copy(
                    moreLikeThis = items,
                    moreLikeThisSource = MoreLikeThisSource.TRAKT,
                )
            }

            // Trakt can legitimately return no related titles for a valid item.
            // Keep recommendations already supplied by TMDB instead of clearing
            // the entire section because the preferred source was empty.
            if (meta.moreLikeThis.isNotEmpty()) {
                return meta.copy(moreLikeThisSource = MoreLikeThisSource.TMDB)
            }
        }

        val tmdbSettings = TmdbSettingsRepository.snapshot()
        if (!tmdbSettings.enabled || !tmdbSettings.useMoreLikeThis) {
            return meta.copy(moreLikeThis = emptyList(), moreLikeThisSource = null)
        }

        return meta.copy(
            moreLikeThisSource = MoreLikeThisSource.TMDB.takeIf { meta.moreLikeThis.isNotEmpty() },
        )
    }

    private fun shouldFetchMdbListOnMetaScreen(
        meta: MetaDetails,
        fallbackItemId: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): Boolean = MdbListMetadataService.shouldFetchForMeta(
        meta = meta,
        fallbackItemId = fallbackItemId,
        settings = settings,
    )

    private fun shouldEnrichForMetaScreen(
        meta: MetaDetails,
        fallbackItemId: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): Boolean {
        if (shouldFetchMdbListOnMetaScreen(meta, fallbackItemId, settings)) return true
        return shouldApplyMoreLikeThisSource(meta)
    }

    private fun shouldApplyMoreLikeThisSource(meta: MetaDetails): Boolean {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()

        val trackingSettings = TrackingSettingsRepository.uiState.value
        val isTraktAuthenticated = TraktAuthRepository.uiState.value.mode == TraktConnectionMode.CONNECTED
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        return shouldUseTraktMoreLikeThis(
            isAuthenticated = isTraktAuthenticated,
            source = trackingSettings.moreLikeThisSource,
        ) || !tmdbSettings.enabled || !tmdbSettings.useMoreLikeThis || meta.moreLikeThisSource == null && meta.moreLikeThis.isNotEmpty()
    }

    private fun buildMetaScreenSettingsFingerprint(
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): String {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()
        val providers = settings.enabledProvidersInPriorityOrder().joinToString(",")
        val trackingSettings = TrackingSettingsRepository.uiState.value
        val traktAuthMode = TraktAuthRepository.uiState.value.mode
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        return buildString {
            append("${settings.enabled}:${settings.apiKey.trim()}:$providers")
            append("|mdblist_account=${settings.accountScope.takeUnless { settings.hasApiKey }}")
            append("|more_like=${trackingSettings.moreLikeThisSource}:$traktAuthMode")
            append("|tmdb=${tmdbSettings.enabled}:${tmdbSettings.useMoreLikeThis}:${tmdbSettings.language}")
            append("|tmdb_modules=${tmdbSettings.useTrailers}:${tmdbSettings.useArtwork}:${tmdbSettings.useBasicInfo}:${tmdbSettings.useDetails}:${tmdbSettings.useCredits}:${tmdbSettings.useProductions}:${tmdbSettings.useNetworks}:${tmdbSettings.useEpisodes}:${tmdbSettings.useSeasonPosters}:${tmdbSettings.useCollections}")
        }
    }

    private fun supportsMoreLikeThis(meta: MetaDetails, fallbackItemType: String): Boolean =
        normalizeMoreLikeThisType(meta.type) != null || normalizeMoreLikeThisType(fallbackItemType) != null

    private fun shouldUseSimklMoreLikeThis(source: MoreLikeThisSourcePreference): Boolean {
        if (source != MoreLikeThisSourcePreference.SIMKL) return false
        com.nuvio.app.features.simkl.SimklAuthRepository.ensureLoaded()
        return com.nuvio.app.features.simkl.SimklAuthRepository.isAuthenticated.value
    }

    private fun normalizeMoreLikeThisType(value: String?): String? =
        when (value?.trim()?.lowercase()) {
            "movie", "film" -> "movie"
            "series", "show", "tv", "tvshow" -> "series"
            else -> null
        }

    private fun MetaDetails.withUnreleasedFilter(): MetaDetails {
        val posterPattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let {
            it.ensureLoaded()
            it.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.DETAILS)
        }
        val base = withCustomPosterUrls(posterPattern)
        if (!HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) return base
        val todayIsoDate = CurrentDateProvider.todayIsoDate()
        val releasedMoreLikeThis = base.moreLikeThis.filterReleasedItems(todayIsoDate)
        return base.copy(
            moreLikeThis = releasedMoreLikeThis,
            moreLikeThisSource = base.moreLikeThisSource.takeIf { releasedMoreLikeThis.isNotEmpty() },
            collectionItems = base.collectionItems.filterReleasedItems(todayIsoDate),
        )
    }

   
    fun findEmbeddedStreams(videoId: String): List<com.nuvio.app.features.streams.StreamItem> {
        val meta = _uiState.value.meta ?: return emptyList()
        val videosWithStreams = meta.videos.filter { it.streams.isNotEmpty() }
        if (videosWithStreams.isEmpty()) return emptyList()

        val directMatch = videosWithStreams.firstOrNull { it.id == videoId }
        if (directMatch != null) return directMatch.streams

        val parts = videoId.split(":")
        if (parts.size >= 3) {
            val season = parts[parts.size - 2].toIntOrNull()
            val episode = parts[parts.size - 1].toIntOrNull()
            if (season != null && episode != null) {
                val episodeMatch = videosWithStreams.firstOrNull { it.season == season && it.episode == episode }
                if (episodeMatch != null) return episodeMatch.streams
            }
        }

        val prefixMatch = videosWithStreams.firstOrNull { it.id.startsWith("$videoId:") }
        if (prefixMatch != null) return prefixMatch.streams

        if (videoId == meta.id && videosWithStreams.size == 1) {
            return videosWithStreams.first().streams
        }

        if (videoId == meta.id && videosWithStreams.isNotEmpty()) {
            return videosWithStreams.flatMap { it.streams }
        }

        return emptyList()
    }
}

/**
 * Sections that will be filled by the running TMDB enrichment. Only enabled modules and
 * still-empty sections are included, so a copied add-on value is never replaced by a skeleton.
 */
internal fun pendingTmdbSections(
    meta: MetaDetails,
    settings: TmdbSettings,
    hasAccess: Boolean,
): Set<MetaDetailsSection> {
    if (!settings.enabled || !hasAccess) return emptySet()
    return buildSet {
        if (settings.useDetails && listOf(
                meta.status,
                meta.runtime,
                meta.ageRating,
                meta.country,
                meta.language,
            ).any { it.isNullOrBlank() }
        ) add(MetaDetailsSection.DETAILS)
        if ((settings.useProductions || settings.useNetworks) &&
            meta.productionCompanies.isEmpty() && meta.networks.isEmpty()
        ) add(MetaDetailsSection.PRODUCTION)
        if (settings.useCredits && meta.cast.isEmpty()) add(MetaDetailsSection.CAST)
        if (settings.useTrailers && meta.trailers.isEmpty()) add(MetaDetailsSection.TRAILERS)
        if (settings.useMoreLikeThis && meta.moreLikeThis.isEmpty()) add(MetaDetailsSection.MORE_LIKE_THIS)
    }
}
