package com.nuvio.app.features.player

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration
import com.nuvio.app.isDesktop
import com.nuvio.app.features.usenet.UsenetPlayback
import com.nuvio.app.isIos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SOURCE_FALLBACK_POLL_COUNT = 30
private const val SOURCE_FALLBACK_POLL_INTERVAL_MS = 500L

private val log = Logger.withTag("PlayerSourceFallback")

/**
 * Plays [stream] at [url] in place of the current source. Before playback has started the
 * pending resume position is kept, otherwise playback continues from the current position.
 */
internal fun PlayerScreenRuntime.playReplacementSource(stream: StreamItem, url: String, videoId: String) {
    if (playerSettingsUiState.streamReuseLastLinkEnabled) {
        saveDirectStreamForReuse(stream, url, videoId, activeSeasonNumber, activeEpisodeNumber)
    }
    if (activeSourceUrl == autoSelectedSourceUrl) autoSelectedSourceUrl = url
    if (initialLoadCompleted) {
        activeInitialPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
        activeInitialProgressFraction = null
    }
    flushWatchProgress()
    stopActiveP2pStream()
    // A newer engine session has already replaced it; otherwise the source it played is left.
    UsenetPlayback.release(activeSourceUrl)
    externalSubtitles = stream.externalSubtitles
    activeSourceUrl = url
    activeSourceAudioUrl = null
    activeSourceHeaders = sanitizePlaybackHeaders(stream.behaviorHints.proxyHeaders?.request)
    activeSourceResponseHeaders = sanitizePlaybackResponseHeaders(stream.behaviorHints.proxyHeaders?.response)
    activeStreamType = stream.streamType
    activeSourceIdentityKey = stream.playerSourceIdentityKey() ?: activeSourceIdentityKey
    activeSourceFilename = stream.behaviorHints.filename
    activeStreamTitle = stream.streamLabel
    activeStreamSubtitle = stream.streamSubtitle
    activeStreamFilename = streamPlaybackFilename(stream, url)
    activeProviderName = stream.addonName
    activeProviderAddonId = stream.addonId
    activeStream = stream
    currentStreamBingeGroup = stream.behaviorHints.bingeGroup
    activeSubtitleExtras = SubtitleRequestExtras.from(stream.behaviorHints, url)
    currentStreamFilename = stream.behaviorHints.filename
    currentStreamInfoHash = stream.infoHash
    showSourcesPanel = false
    controlsVisible = true
}

/** Shows [message] as the playback error unless the next matching source is tried instead. */
internal fun PlayerScreenRuntime.showErrorUnlessSourceFallback(message: String?) {
    if (tryNextUsenetReleaseAfterError(message)) return
    if (tryFallbackToNextSourceAfterError(message)) return
    errorMessage = message
    controlsVisible = !playerControlsLocked
}

/**
 * When the engine gave up on the Usenet release playing now, plays the next release of its
 * automatic Usenet fallback, from the current position. It applies to releases the user picked
 * too, and only while Automatic Usenet fallback is on.
 *
 * Returns `true` when a fallback was started and the error must not be shown yet.
 */
internal fun PlayerScreenRuntime.tryNextUsenetReleaseAfterError(message: String?): Boolean {
    if (usenetFallbackJob?.isActive == true) return true
    val failedUrl = activeSourceUrl
    if (!UsenetPlayback.failedForGood(failedUrl)) return false
    val session = usenetFallbackSession?.takeIf { it.ownsPlayback(failedUrl) }
        ?: UsenetPlayback.takeFallback(failedUrl)?.also { usenetFallbackSession = it }
        ?: return false
    if (!session.canFallbackFrom(failedUrl)) return false
    val videoId = activeVideoId ?: return false
    val season = activeSeasonNumber
    val episode = activeEpisodeNumber
    session.playbackFailed()
    errorMessage = null

    usenetFallbackJob = scope.launch {
        val next = session.resolveNext { candidate, attempt ->
            NuvioToastController.show(UsenetPlayback.nextReleaseMessage(attempt, session.lastFailureReason))
            UsenetPlayback.prepare(candidate, season, episode)
        }
        // The user switched source or left meanwhile; that choice wins.
        if (activeSourceUrl != failedUrl || usenetFallbackSession !== session) return@launch
        val url = next?.playableDirectUrl
        if (next == null || url.isNullOrBlank()) {
            errorMessage = UsenetPlayback.exhaustedMessage(session, otherwise = message)
            controlsVisible = !playerControlsLocked
            return@launch
        }
        log.i { "Usenet release failed, falling back to the next release from ${next.addonName}" }
        playReplacementSource(next, url, videoId)
    }
    return true
}

/**
 * When the auto-selected source fails before playback starts, quietly plays the next source that
 * auto source selection would pick, up to the configured number of further sources. It never
 * applies to a source the user picked, and it excludes the engine switch on error.
 *
 * Returns `true` when a fallback was started and the error must not be shown yet.
 */
internal fun PlayerScreenRuntime.tryFallbackToNextSourceAfterError(message: String?): Boolean {
    if (sourceFallbackJob?.isActive == true) return true
    val settings = playerSettingsUiState
    if (!settings.streamAutoPlayFallbackActive) return false
    if (!isIos && !isDesktop && settings.autoSwitchPlaybackEngineOnError) return false
    if (initialLoadCompleted) return false
    val failedUrl = activeSourceUrl
    if (failedUrl.isBlank() || failedUrl != autoSelectedSourceUrl) return false
    if (sourceFallbackAttempts >= settings.streamAutoPlayFallbackMaxSources) return false
    val videoId = activeVideoId ?: return false
    startSourceFallback(message, videoId, failedUrl, settings.streamAutoPlayMode)
    return true
}

/**
 * Fork change (docs/FORK_CHANGES.md): some debrid services (StremThru seen) answer a link that no
 * longer works with a short "Something went wrong" video instead of an error, so the player starts
 * "successfully" and plays it. When the first duration the player reports looks like such a clip
 * (see [looksLikeErrorClip]), this quietly plays the next source auto source selection would pick,
 * up to the configured number of further sources. Unlike [tryFallbackToNextSourceAfterError] it
 * also applies to a source the user picked and when falling back on failure is off: an error clip
 * is never what the user wanted to watch. Checked once per source.
 *
 * Returns `true` when a fallback was started (or is running) and the clip must not keep playing.
 */
internal fun PlayerScreenRuntime.tryFallbackAfterErrorClip(): Boolean {
    if (sourceFallbackJob?.isActive == true) return true
    val failedUrl = activeSourceUrl
    val durationMs = playbackSnapshot.durationMs
    if (failedUrl.isBlank() || durationMs <= 0L || errorClipCheckedSourceUrl == failedUrl) return false
    errorClipCheckedSourceUrl = failedUrl
    val stream = activeStream
    val settings = playerSettingsUiState
    if (settings.externalPlayerEnabled) return false
    if (!looksLikeErrorClip(
            durationMs = durationMs,
            sourceUrl = failedUrl,
            advertisedSizeBytes = stream?.behaviorHints?.videoSize,
            isYouTube = stream?.ytId != null,
        )
    ) return false
    log.i {
        "Source from ${activeProviderName ?: "unknown add-on"} played a ${durationMs / 1000}s clip " +
            "(host=${sourceHostForLog(failedUrl)}, advertised=${stream?.behaviorHints?.videoSize ?: "unknown"} bytes); " +
            "treating it as an error video"
    }
    val message = playerErrorClipMessage
    val videoId = activeVideoId
    if (videoId == null || sourceFallbackAttempts >= settings.streamAutoPlayFallbackMaxSources) {
        shouldPlay = false
        removeFailedStreamFromCache()
        errorMessage = message
        controlsVisible = !playerControlsLocked
        return true
    }
    // Keep the resume position of the title, not the clip's position, for the next source.
    initialLoadCompleted = false
    shouldPlay = false
    // Every later source counts as auto-selected, so a failure to start falls back as usual.
    autoSelectedSourceUrl = failedUrl
    val mode = settings.streamAutoPlayMode.takeIf { it != StreamAutoPlayMode.MANUAL } ?: StreamAutoPlayMode.FIRST_STREAM
    startSourceFallback(message, videoId, failedUrl, mode, resumePlayback = true)
    return true
}

/**
 * Plays the next matching source in place of [failedUrl], searching with [mode]. Shows [message]
 * as the playback error when no further source can be played.
 */
private fun PlayerScreenRuntime.startSourceFallback(
    message: String?,
    videoId: String,
    failedUrl: String,
    mode: StreamAutoPlayMode,
    resumePlayback: Boolean = false,
) {
    activeStream?.playerSourceIdentityKey()?.let(sourceFallbackTriedKeys::add)
    val failedInfoHash = activeStream?.p2pInfoHash ?: currentStreamInfoHash
    val failedAddonId = activeProviderAddonId
    val season = activeSeasonNumber
    val episode = activeEpisodeNumber
    errorMessage = null

    sourceFallbackJob = scope.launch {
        try {
            // Joins the shared source search, so results the stream screen already found are reused.
            PlayerStreamsRepository.loadSources(
                type = contentType ?: parentMetaType,
                parentMetaId = parentMetaId,
                videoId = videoId,
                season = season,
                episode = episode,
            )
            var polls = 0
            while (sourceFallbackAttempts < playerSettingsUiState.streamAutoPlayFallbackMaxSources) {
                val state = PlayerStreamsRepository.sourceState.value
                val next = nextSourceFallbackCandidate(
                    streams = state.groups.flatMap { it.streams },
                    settings = playerSettingsUiState.copy(streamAutoPlayMode = mode),
                    triedKeys = sourceFallbackTriedKeys,
                    failedAddonId = failedAddonId,
                    failedInfoHash = failedInfoHash,
                )
                if (next == null) {
                    val searchDone = state.emptyStateReason != null || (!state.isAnyLoading && state.groups.isNotEmpty())
                    if (searchDone || polls >= SOURCE_FALLBACK_POLL_COUNT) break
                    delay(SOURCE_FALLBACK_POLL_INTERVAL_MS)
                    polls++
                    continue
                }
                next.playerSourceIdentityKey()?.let(sourceFallbackTriedKeys::add)
                sourceFallbackAttempts++

                val playable = if (next.needsUsenetPreparation) {
                    try {
                        UsenetPlayback.prepare(next, season, episode)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // The engine remembered a release that cannot play; the next one is tried.
                        null
                    }
                } else {
                    when (val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(next, season, episode)) {
                        is DirectDebridPlayableResult.Success -> resolved.stream
                        else -> null
                    }
                }
                val url = playable?.playableDirectUrl
                if (playable == null || url.isNullOrBlank() || url == failedUrl) {
                    log.d { "Fallback source from ${next.addonName} has no playable link, trying the next one" }
                    continue
                }
                log.i { "Source failed to start, falling back to ${playable.streamLabel} from ${playable.addonName}" }
                playReplacementSource(playable, url, videoId)
                if (resumePlayback) shouldPlay = true
                return@launch
            }
        } finally {
            PlayerStreamsRepository.stopSourcesLoading()
        }
        // The last source that failed may have been saved for reuse.
        removeFailedStreamFromCache()
        errorMessage = message
        controlsVisible = !playerControlsLocked
    }
}

/**
 * The best stream auto source selection would pick from [streams], leaving out the sources
 * already tried and other copies of the torrent that failed.
 */
internal fun nextSourceFallbackCandidate(
    streams: List<StreamItem>,
    settings: PlayerSettingsUiState,
    triedKeys: Set<String>,
    failedAddonId: String?,
    failedInfoHash: String?,
    installedAddonNames: Set<String> = AddonRepository.uiState.value.addons.enabledAddons().map { it.displayTitle }.toSet() +
        UsenetPlayback.autoPlayAddonNames(),
    debridEnabled: Boolean = DebridSettingsRepository.snapshot().canResolvePlayableLinks,
    activeResolverProviderId: String? = DebridSettingsRepository.snapshot().activeResolverProviderId,
): StreamItem? {
    val untried = streams.filterNot { stream ->
        val key = stream.playerSourceIdentityKey()
        (key != null && key in triedKeys) ||
            (failedInfoHash != null && stream.addonId == failedAddonId &&
                stream.p2pInfoHash.equals(failedInfoHash, ignoreCase = true))
    }
    return StreamAutoPlaySelector.evaluateAutoPlayStream(
        streams = untried,
        mode = settings.streamAutoPlayMode,
        regexPattern = settings.streamAutoPlayRegex,
        source = settings.streamAutoPlaySource,
        installedAddonNames = installedAddonNames,
        selectedAddons = settings.streamAutoPlaySelectedAddons,
        selectedPlugins = settings.streamAutoPlaySelectedPlugins,
        debridEnabled = debridEnabled,
        activeResolverProviderId = activeResolverProviderId,
    ).readyStreams.firstOrNull()
}

/** Advertised sizes below this may be genuinely short videos, so their short duration is not suspicious. */
internal const val ERROR_CLIP_MIN_ADVERTISED_BYTES = 100L shl 20

/**
 * Whether a source whose player reports [durationMs] is an error clip rather than the title: a
 * remote (non-loopback) HTTP source under the real-content length used for watch progress
 * ([isShortPlaceholderDuration], about two minutes). A source advertising a small size, or a
 * YouTube video, may really be that short and is left alone.
 */
internal fun looksLikeErrorClip(
    durationMs: Long,
    sourceUrl: String,
    advertisedSizeBytes: Long?,
    isYouTube: Boolean,
): Boolean {
    if (!isShortPlaceholderDuration(durationMs) || isYouTube) return false
    if (advertisedSizeBytes != null && advertisedSizeBytes < ERROR_CLIP_MIN_ADVERTISED_BYTES) return false
    val scheme = sourceUrl.substringBefore("://", "").lowercase()
    if (scheme != "http" && scheme != "https") return false
    val host = sourceHostForLog(sourceUrl).lowercase().trim('[', ']')
    // Local servers (torrent streaming, downloads) serve the real file.
    return host.isNotEmpty() && host != "localhost" && !host.startsWith("127.") && host != "::1" && host != "0.0.0.0"
}

/** Only the host of [url], for logs: stream URLs carry tokens. */
internal fun sourceHostForLog(url: String): String =
    url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringAfterLast('@').let { authority ->
        if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
    }
