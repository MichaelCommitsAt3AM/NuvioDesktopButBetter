package com.nuvio.app.features.player.desktop

import com.nuvio.app.core.diagnostics.DesktopDiagnostics
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Warms a direct stream before mpv opens it (fork change, see docs/FORK_CHANGES.md).
 *
 * mpv opens a remote file with several requests in a row: header, index at the end of the file,
 * then the resume position. Debrid storage servers (TorBox measured) answer the first request for a
 * part of a file slowly (~1.2 s) and repeat requests quickly (~0.5 s). While the player window is
 * being prepared, this follows the addon link's redirects to the final download URL and fetches
 * those parts in parallel, so mpv's own requests hit warm storage. mpv then opens the final URL,
 * skipping the redirect hops. Measured on cold titles: resume start-up 13.7 s → 9.8 s on average.
 * Plays from the start only get the final URL: fetching parts there competes with mpv's own reads.
 *
 * Only the URL mpv opens changes; the app keeps using the addon URL everywhere else. Any failure,
 * timeout or unsupported source leaves playback exactly as before.
 */
object StreamStartupWarmup {
    private val engine = StreamStartupWarmupEngine()

    /** Starts warming [sourceUrl], replacing any warm-up still running for an earlier playback. */
    fun start(sourceUrl: String, requestHeaders: Map<String, String>, resumeFraction: Double?) =
        engine.start(sourceUrl, requestHeaders, resumeFraction)

    /** The URL mpv should open for [sourceUrl]: the warmed final URL if ready in time, else [sourceUrl]. */
    fun sourceForPlayer(sourceUrl: String): String = engine.sourceForPlayer(sourceUrl)

    fun cancel() = engine.cancel()
}

internal class StreamStartupWarmupEngine(
    private val client: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(5))
        .build(),
    private val allowLoopback: Boolean = false,
    /** How long after [start] mpv may wait for the final URL before opening the original one. */
    private val resolveBudgetMs: Long = RESOLVE_BUDGET_MS,
    private val warmFetchTimeoutMs: Long = WARM_FETCH_TIMEOUT_MS,
    private val entryLifetimeMs: Long = ENTRY_LIFETIME_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val sourceUrl: String, val startedAtMs: Long) {
        val resolved = CompletableFuture<Resolved?>()
        val tasks = mutableListOf<Future<*>>()
        @Volatile var cancelled = false
        @Volatile var consumed = false
    }

    internal data class Resolved(val url: String, val sizeBytes: Long?, val hops: Int)

    private val executor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "nuvio-stream-warmup").apply { isDaemon = true }
    }
    private val lock = Any()
    private var current: Entry? = null

    /** Ranges and outcome of the last warm-up, exposed for tests. */
    @Volatile internal var lastWarmRanges: List<LongRange> = emptyList()
        private set
    internal val lastWarmDone = CompletableFuture<Int>()

    fun start(sourceUrl: String, requestHeaders: Map<String, String>, resumeFraction: Double?) {
        cancel()
        if (!isEligible(sourceUrl, requestHeaders)) {
            DesktopDiagnostics.record("stream_warmup_skipped", "reason=ineligible")
            return
        }
        val entry = Entry(sourceUrl, clock())
        synchronized(lock) { current = entry }
        submit(entry) {
            val resolved = runCatching { resolve(entry, URI(sourceUrl)) }.getOrNull()
            entry.resolved.complete(resolved)
            if (entry.cancelled) return@submit
            if (resolved == null) {
                DesktopDiagnostics.record("stream_warmup_unresolved", "ms=${clock() - entry.startedAtMs}")
                return@submit
            }
            DesktopDiagnostics.record(
                "stream_warmup_resolved",
                "ms=${clock() - entry.startedAtMs} hops=${resolved.hops} sizeKnown=${resolved.sizeBytes != null}",
            )
            warm(entry, resolved, resumeFraction)
        }
    }

    fun sourceForPlayer(sourceUrl: String): String {
        val entry = synchronized(lock) {
            val candidate = current?.takeIf { it.sourceUrl == sourceUrl && !it.cancelled && !it.consumed }
            // Single use: a later reload of the same source goes through the addon as before.
            candidate?.consumed = true
            candidate
        } ?: return sourceUrl
        if (clock() - entry.startedAtMs > entryLifetimeMs) return sourceUrl
        val waitMs = (entry.startedAtMs + resolveBudgetMs - clock()).coerceAtLeast(0L)
        val resolved = runCatching { entry.resolved.get(waitMs, TimeUnit.MILLISECONDS) }.getOrNull()
        return if (resolved != null && resolved.url != sourceUrl) {
            DesktopDiagnostics.record("stream_warmup_used", "hops=${resolved.hops} msSinceStart=${clock() - entry.startedAtMs}")
            resolved.url
        } else {
            DesktopDiagnostics.record("stream_warmup_fallback", "resolved=${resolved != null}")
            sourceUrl
        }
    }

    fun cancel() {
        val previous = synchronized(lock) { current.also { current = null } } ?: return
        previous.cancelled = true
        previous.resolved.complete(null)
        synchronized(previous.tasks) { previous.tasks.forEach { it.cancel(true) } }
    }

    private fun isEligible(sourceUrl: String, requestHeaders: Map<String, String>): Boolean {
        // Streams that need custom headers keep their existing path untouched.
        if (requestHeaders.isNotEmpty()) return false
        val uri = runCatching { URI(sourceUrl) }.getOrNull() ?: return false
        if (!uri.isHttp() || uri.userInfo != null) return false
        if (!allowLoopback && isLoopbackHost(uri.host)) return false
        return true
    }

    /** Follows redirects with a one-byte range request; returns the final URL and the file size. */
    private fun resolve(entry: Entry, start: URI): Resolved? {
        var uri = start
        for (hops in 0..MAX_REDIRECTS) {
            if (entry.cancelled) return null
            val remainingMs = entry.startedAtMs + resolveBudgetMs - clock()
            if (remainingMs <= 0L) return null
            val response = send(uri, "bytes=0-0", remainingMs)
            response.body().use { body -> body.readBounded(1L) }
            val status = response.statusCode()
            val location = response.headers().firstValue("Location").orElse(null)
            when {
                status in REDIRECT_STATUSES && location != null -> {
                    uri = runCatching { uri.resolve(location) }.getOrNull()?.takeIf { it.isHttp() } ?: return null
                }
                status == 206 || status == 200 -> return Resolved(uri.toString(), totalSizeFrom(response), hops)
                else -> return null
            }
        }
        return null
    }

    private fun warm(entry: Entry, resolved: Resolved, resumeFraction: Double?) {
        // From the start, mpv reads the head itself straight away: parallel fetches only compete with
        // it for bandwidth (measured: no gain from the start, slower in the app). Resolve only.
        if (resumeFraction == null || resumeFraction <= 0.0 || resumeFraction >= 1.0) return
        val size = resolved.sizeBytes ?: return
        val ranges = warmRanges(size, resumeFraction)
        lastWarmRanges = ranges
        val uri = URI(resolved.url)
        val fetches = ranges.map { range ->
            val future = CompletableFuture<Boolean>()
            submit(entry) {
                val ok = runCatching {
                    val response = send(uri, "bytes=${range.first}-${range.last}", warmFetchTimeoutMs)
                    // Read at most the requested length even if the server ignores the range.
                    response.body().use { body -> body.readBounded(range.last - range.first + 1) }
                    response.statusCode() in 200..299
                }.getOrDefault(false)
                future.complete(ok)
            }
            future
        }
        CompletableFuture.allOf(*fetches.toTypedArray()).whenComplete { _, _ ->
            val ok = fetches.count { it.getNow(false) }
            lastWarmDone.complete(ok)
            if (!entry.cancelled) {
                DesktopDiagnostics.record("stream_warmup_fetched", "ms=${clock() - entry.startedAtMs} ranges=${ranges.size} ok=$ok")
            }
        }
    }

    private fun send(uri: URI, range: String, timeoutMs: Long): HttpResponse<InputStream> =
        client.send(
            HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(timeoutMs.coerceAtLeast(1L)))
                .header("Range", range)
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofInputStream(),
        )

    private fun submit(entry: Entry, task: () -> Unit) {
        synchronized(entry.tasks) {
            if (entry.cancelled) return
            entry.tasks += executor.submit { runCatching(task) }
        }
    }

    internal companion object {
        const val RESOLVE_BUDGET_MS = 5_000L
        const val WARM_FETCH_TIMEOUT_MS = 20_000L
        const val ENTRY_LIFETIME_MS = 120_000L
        const val MAX_REDIRECTS = 8
        private const val MB = 1L shl 20
        const val HEAD_BYTES = 4 * MB
        const val TAIL_BYTES = 4 * MB
        const val RESUME_BEFORE_BYTES = 2 * MB
        const val RESUME_AFTER_BYTES = 6 * MB
        private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)

        /** Start of the file, its end (where Matroska/MP4 indexes usually live) and the estimated resume area. */
        fun warmRanges(sizeBytes: Long, resumeFraction: Double?): List<LongRange> {
            if (sizeBytes <= 0L) return emptyList()
            val last = sizeBytes - 1
            val ranges = mutableListOf(0L..minOf(HEAD_BYTES - 1, last))
            if (sizeBytes > HEAD_BYTES) ranges += maxOf(HEAD_BYTES, sizeBytes - TAIL_BYTES)..last
            val fraction = resumeFraction?.takeIf { it > 0.0 && it < 1.0 }
            if (fraction != null) {
                val offset = (sizeBytes * fraction).toLong()
                val from = (offset - RESUME_BEFORE_BYTES).coerceIn(0L, last)
                val to = (offset + RESUME_AFTER_BYTES - 1).coerceIn(from, last)
                if (ranges.none { from >= it.first && to <= it.last }) ranges += from..to
            }
            return ranges
        }

        fun totalSizeFrom(response: HttpResponse<*>): Long? {
            response.headers().firstValue("Content-Range").orElse(null)?.let { contentRange ->
                return contentRange.substringAfterLast('/', "").trim().toLongOrNull()
            }
            if (response.statusCode() != 200) return null
            val length = response.headers().firstValueAsLong("Content-Length")
            return if (length.isPresent) length.asLong else null
        }

        fun isLoopbackHost(host: String): Boolean {
            val normalized = host.lowercase().trim('[', ']')
            return normalized == "localhost" || normalized.endsWith(".localhost") ||
                normalized == "::1" || normalized.startsWith("127.") || normalized == "0.0.0.0"
        }

        private fun URI.isHttp(): Boolean = scheme?.lowercase() in setOf("http", "https") && !host.isNullOrBlank()

        private fun InputStream.readBounded(maxBytes: Long) {
            val buffer = ByteArray(64 * 1024)
            var remaining = maxBytes
            while (remaining > 0) {
                val read = read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) break
                remaining -= read
            }
        }
    }
}
