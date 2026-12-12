package com.nuvio.app.features.player.desktop

import com.nuvio.app.core.diagnostics.DesktopDiagnostics
import java.net.URI

/**
 * Writes network/cache breadcrumbs to nuvio-player.log so mid-playback buffering stalls can be
 * diagnosed: a periodic "player_net" line while playing, and "player_stall_*" lines when mpv
 * starts waiting on its cache. Reads only mpv properties through the existing stringProperty JNI
 * call, so it needs no native rebuild. Logs the stream host (never the full URL).
 */
internal class PlaybackStallDiagnostics {
    private var readProperty: (String) -> String = { "" }
    private var sourceDescription: String = ""
    private var lastNetLogNanos = 0L
    private var lastStallLogNanos = 0L
    private var stallStartNanos = 0L
    private var stallStartPositionMs = 0L
    private var stallCount = 0
    private var hasPlayed = false
    private var lastPositionMs = -1L

    fun onSourceAttached(sourceUrl: String) {
        sourceDescription = describeSource(sourceUrl)
        lastNetLogNanos = 0L
        stallStartNanos = 0L
        stallCount = 0
        hasPlayed = false
        lastPositionMs = -1L
        DesktopDiagnostics.record("player_source", sourceDescription)
    }

    fun onSnapshot(
        readProperty: (String) -> String,
        isLoading: Boolean,
        isEnded: Boolean,
        positionMs: Long,
        durationMs: Long,
    ) {
        this.readProperty = readProperty
        val now = System.nanoTime()
        val pausedForCache = readProperty("paused-for-cache") == "yes"
        val seeking = readProperty("seeking") == "yes"
        // Startup buffering is not a stall; only count waits after the first frame played.
        val stalled = hasPlayed && !isEnded && (pausedForCache || (isLoading && !seeking))
        if (!isLoading && !isEnded) hasPlayed = true

        if (stalled && stallStartNanos == 0L) {
            stallStartNanos = now
            stallStartPositionMs = positionMs
            stallCount += 1
            lastStallLogNanos = now
            DesktopDiagnostics.record(
                "player_stall_begin",
                "n=$stallCount pausedForCache=$pausedForCache loading=$isLoading " +
                    "pos=${positionMs.fmt()} dur=${durationMs.fmt()} " +
                    "sinceLastNetLogMs=${(now - lastNetLogNanos) / 1_000_000} ${cacheState()} $sourceDescription",
            )
        } else if (stalled && now - lastStallLogNanos >= StallLogIntervalNanos) {
            lastStallLogNanos = now
            DesktopDiagnostics.record(
                "player_stall_progress",
                "n=$stallCount waitedMs=${(now - stallStartNanos) / 1_000_000} " +
                    "pausedForCache=$pausedForCache ${cacheState()}",
            )
        } else if (!stalled && stallStartNanos != 0L) {
            DesktopDiagnostics.record(
                "player_stall_end",
                "n=$stallCount waitedMs=${(now - stallStartNanos) / 1_000_000} " +
                    "pos=${positionMs.fmt()} stallPos=${stallStartPositionMs.fmt()} ${cacheState()}",
            )
            stallStartNanos = 0L
        }

        if (!seeking && lastPositionMs >= 0 && kotlin.math.abs(positionMs - lastPositionMs) > SeekJumpMs) {
            DesktopDiagnostics.record("player_seek", "from=${lastPositionMs.fmt()} to=${positionMs.fmt()}")
        }
        if (!seeking) lastPositionMs = positionMs

        if (!stalled && hasPlayed && now - lastNetLogNanos >= NetLogIntervalNanos) {
            lastNetLogNanos = now
            DesktopDiagnostics.record(
                "player_net",
                "pos=${positionMs.fmt()} dur=${durationMs.fmt()} loading=$isLoading ${cacheState()}",
            )
        }
    }

    private fun cacheState(): String {
        fun p(name: String) = readProperty(name).ifBlank { "-" }
        // demuxer-cache-state is a node; its string form carries fw-bytes, raw-input-rate,
        // cache-end, reader-pts, eof, underrun and idle.
        val state = readProperty("demuxer-cache-state")
            .replace(Regex("\"seekable-ranges\":\\[[^\\]]*\\],?"), "")
            .replace(Regex("\\s+"), "")
            .take(400)
        return "cacheDur=${p("demuxer-cache-duration")} cacheSpeed=${p("cache-speed")} " +
            "cacheIdle=${p("demuxer-cache-idle")} bufferingState=${p("cache-buffering-state")} " +
            "streamPos=${p("stream-pos")} fileSize=${p("file-size")} " +
            "viaNetwork=${p("demuxer-via-network")} vbitrate=${p("video-bitrate")} " +
            "abitrate=${p("audio-bitrate")} dropped=${p("frame-drop-count")} " +
            "cacheState=${state.ifBlank { "-" }}"
    }

    private fun Long.fmt(): String = if (this < 0) "-" else "%.1fs".format(this / 1000.0)

    private companion object {
        const val NetLogIntervalNanos = 10L * 1_000_000_000L
        const val StallLogIntervalNanos = 2L * 1_000_000_000L
        const val SeekJumpMs = 3_000L

        fun describeSource(url: String): String {
            val uri = runCatching { URI(url) }.getOrNull()
            val host = uri?.host.orEmpty()
            val loopback = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]"
            val path = uri?.path.orEmpty()
            val ext = path.substringAfterLast('/').substringAfterLast('.', "").take(8)
            return "scheme=${uri?.scheme ?: "?"} host=$host port=${uri?.port ?: -1} loopback=$loopback ext=$ext"
        }
    }
}
