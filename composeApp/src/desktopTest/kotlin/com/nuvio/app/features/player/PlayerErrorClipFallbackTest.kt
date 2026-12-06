package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Error clips (fork change, see docs/FORK_CHANGES.md). The fallback job itself is not started here: it searches add-ons. */
class PlayerErrorClipFallbackTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val failedUrl = "https://example.com/failed.mkv"

    @After
    fun cleanup() {
        scope.cancel()
    }

    @Test
    fun shortRemoteClipsLookLikeErrorVideos() {
        val url = "https://cdn.example.com/error.mp4?token=secret"
        assertTrue(looksLikeErrorClip(30_000L, url, advertisedSizeBytes = 4L shl 30, isYouTube = false))
        assertTrue(looksLikeErrorClip(30_000L, url, advertisedSizeBytes = null, isYouTube = false))
        // Real titles, small advertised files, YouTube, local servers and unknown durations are left alone.
        assertFalse(looksLikeErrorClip(5_400_000L, url, advertisedSizeBytes = 4L shl 30, isYouTube = false))
        assertFalse(looksLikeErrorClip(30_000L, url, advertisedSizeBytes = 20L shl 20, isYouTube = false))
        assertFalse(looksLikeErrorClip(30_000L, url, advertisedSizeBytes = null, isYouTube = true))
        assertFalse(looksLikeErrorClip(30_000L, "http://127.0.0.1:8090/stream/file.mkv", null, isYouTube = false))
        assertFalse(looksLikeErrorClip(30_000L, "http://localhost:8090/play", null, isYouTube = false))
        assertFalse(looksLikeErrorClip(30_000L, "file:///C:/Downloads/movie.mkv", null, isYouTube = false))
        assertFalse(looksLikeErrorClip(0L, url, null, isYouTube = false))
    }

    @Test
    fun logsShowOnlyTheSourceHost() {
        assertEquals("cdn.example.com", sourceHostForLog("https://user:pw@cdn.example.com:8443/a/b.mkv?token=secret"))
        assertEquals("cdn.example.com", sourceHostForLog("https://cdn.example.com?token=secret"))
        assertEquals("[::1]", sourceHostForLog("http://[::1]:8090/x"))
        assertEquals("", sourceHostForLog("not a url"))
    }

    @Test
    fun anErrorClipFromAPickedSourceIsCaughtEvenWithFallbackOff() {
        val runtime = runtime(autoSelected = false)
        runtime.playerSettingsUiState = runtime.playerSettingsUiState.copy(
            streamAutoPlayFallbackOnFailure = false,
            streamAutoPlayFallbackMaxSources = 2,
        )
        runtime.playerErrorClipMessage = "error video"
        // No further source allowed: the clip is stopped and the error shown instead.
        runtime.sourceFallbackAttempts = 2
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, durationMs = 30_000L)

        assertTrue(runtime.tryFallbackAfterErrorClip())
        assertEquals("error video", runtime.errorMessage)
        assertFalse(runtime.shouldPlay)
        // Checked once per source.
        assertFalse(runtime.tryFallbackAfterErrorClip())
    }

    @Test
    fun aRealLengthSourceIsNotAnErrorClip() {
        val runtime = runtime()
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, durationMs = 5_400_000L)

        assertFalse(runtime.tryFallbackAfterErrorClip())
        assertNull(runtime.errorMessage)
        assertTrue(runtime.shouldPlay)
    }

    @Test
    fun theClipCheckWaitsForAKnownDuration() {
        val runtime = runtime()
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(durationMs = 0L)
        assertFalse(runtime.tryFallbackAfterErrorClip())

        runtime.sourceFallbackAttempts = runtime.playerSettingsUiState.streamAutoPlayFallbackMaxSources
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, durationMs = 30_000L)
        assertTrue(runtime.tryFallbackAfterErrorClip())
    }

    private fun runtime(autoSelected: Boolean = true) = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = 1,
            title = "Movie",
            sourceUrl = failedUrl,
            sourceAudioUrl = null,
            sourceHeaders = emptyMap(),
            sourceResponseHeaders = emptyMap(),
            streamType = null,
            providerName = "Test",
            streamTitle = "Failed",
            streamSubtitle = null,
            initialBingeGroup = null,
            pauseDescription = null,
            onBack = {},
            onOpenInExternalPlayer = null,
            onOpenExternalUrl = null,
            modifier = Modifier,
            logo = null,
            poster = null,
            background = null,
            seasonNumber = null,
            episodeNumber = null,
            episodeTitle = null,
            episodeThumbnail = null,
            contentType = "movie",
            videoId = "tt2026",
            parentMetaId = "tt2026",
            parentMetaType = "movie",
            providerAddonId = "test",
            torrentInfoHash = null,
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = null,
            stream = StreamItem(name = "Failed", url = failedUrl, addonName = "Test", addonId = "test"),
            sourceAutoSelected = autoSelected,
        ),
    ).apply {
        scope = this@PlayerErrorClipFallbackTest.scope
        playerSettingsUiState = PlayerSettingsUiState(
            streamAutoPlayMode = StreamAutoPlayMode.FIRST_STREAM,
            streamAutoPlayFallbackOnFailure = true,
            streamReuseLastLinkEnabled = false,
        )
    }
}
