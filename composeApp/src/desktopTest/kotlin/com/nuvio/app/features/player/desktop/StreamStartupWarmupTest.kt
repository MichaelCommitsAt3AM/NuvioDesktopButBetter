package com.nuvio.app.features.player.desktop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamStartupWarmupTest {
    private lateinit var server: HttpServer
    private val fileSize = 64L shl 20
    private val ranges: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val stall = CountDownLatch(1)
    private val bodyBytesServed = java.util.concurrent.atomic.AtomicLong()

    private val base get() = "http://127.0.0.1:${server.address.port}"

    @BeforeTest fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/addon/resolve") { exchange ->
            exchange.responseHeaders.add("Location", "/hop2")
            exchange.sendResponseHeaders(302, -1); exchange.close()
        }
        server.createContext("/hop2") { exchange ->
            exchange.responseHeaders.add("Location", "$base/cdn/file.mkv?token=abc")
            exchange.sendResponseHeaders(307, -1); exchange.close()
        }
        server.createContext("/cdn/file.mkv") { exchange -> serveRange(exchange) }
        server.createContext("/slow") { exchange ->
            stall.await(10, TimeUnit.SECONDS)
            exchange.sendResponseHeaders(204, -1); exchange.close()
        }
        server.createContext("/norange") { exchange ->
            // Ignores Range and would send the whole (large) body.
            exchange.sendResponseHeaders(200, fileSize)
            exchange.responseBody.use { out ->
                val chunk = ByteArray(64 * 1024)
                runCatching {
                    var sent = 0L
                    while (sent < fileSize) { out.write(chunk); sent += chunk.size; bodyBytesServed.addAndGet(chunk.size.toLong()) }
                }
            }
        }
        server.start()
    }

    @AfterTest fun stopServer() {
        stall.countDown()
        server.stop(0)
    }

    private fun serveRange(exchange: HttpExchange) {
        val header = exchange.requestHeaders.getFirst("Range").orEmpty()
        ranges += header
        val (from, to) = header.removePrefix("bytes=").split('-').let { it[0].toLong() to it[1].toLong() }
        val length = to - from + 1
        exchange.responseHeaders.add("Content-Range", "bytes $from-$to/$fileSize")
        exchange.sendResponseHeaders(206, length)
        exchange.responseBody.use { out ->
            val chunk = ByteArray(64 * 1024)
            var sent = 0L
            while (sent < length) {
                val n = minOf(chunk.size.toLong(), length - sent).toInt()
                out.write(chunk, 0, n); sent += n
            }
        }
    }

    private fun engine(budgetMs: Long = 5_000L) = StreamStartupWarmupEngine(allowLoopback = true, resolveBudgetMs = budgetMs)

    @Test fun followsRedirectsAndHandsThePlayerTheFinalUrl() {
        val engine = engine()
        val source = "$base/addon/resolve"
        engine.start(source, emptyMap(), resumeFraction = null)
        assertEquals("$base/cdn/file.mkv?token=abc", engine.sourceForPlayer(source))
    }

    @Test fun warmsStartEndAndResumeAreaInParallel() {
        val engine = engine()
        val source = "$base/addon/resolve"
        engine.start(source, emptyMap(), resumeFraction = 0.5)
        engine.sourceForPlayer(source)
        assertEquals(3, engine.lastWarmDone.get(10, TimeUnit.SECONDS))
        val mb = 1L shl 20
        val half = fileSize / 2
        val expected = setOf(
            "bytes=0-${4 * mb - 1}",
            "bytes=${fileSize - 4 * mb}-${fileSize - 1}",
            "bytes=${half - 2 * mb}-${half + 6 * mb - 1}",
        )
        assertTrue(ranges.containsAll(expected), "warm ranges were $ranges")
    }

    @Test fun playsFromTheStartOnlyResolveAndFetchNothing() {
        val engine = engine()
        val source = "$base/addon/resolve"
        engine.start(source, emptyMap(), resumeFraction = null)
        assertEquals("$base/cdn/file.mkv?token=abc", engine.sourceForPlayer(source))
        Thread.sleep(300)
        assertEquals(listOf("bytes=0-0"), ranges.toList())
        assertTrue(engine.lastWarmRanges.isEmpty())
    }

    @Test fun theWarmedUrlIsUsedOnlyOnce() {
        val engine = engine()
        val source = "$base/addon/resolve"
        engine.start(source, emptyMap(), resumeFraction = null)
        assertEquals("$base/cdn/file.mkv?token=abc", engine.sourceForPlayer(source))
        assertEquals(source, engine.sourceForPlayer(source))
    }

    @Test fun aSlowResolveFallsBackToTheOriginalUrlWithinTheBudget() {
        val engine = engine(budgetMs = 300L)
        val source = "$base/slow"
        engine.start(source, emptyMap(), resumeFraction = null)
        val started = System.nanoTime()
        assertEquals(source, engine.sourceForPlayer(source))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2_000, "player waited past the budget")
    }

    @Test fun otherSourcesAndHeaderStreamsAreLeftUntouched() {
        val engine = engine()
        engine.start("$base/addon/resolve", mapOf("Referer" to "https://example.com"), resumeFraction = null)
        assertEquals("$base/addon/resolve", engine.sourceForPlayer("$base/addon/resolve"))
        engine.start("$base/addon/resolve", emptyMap(), resumeFraction = null)
        assertEquals("$base/other", engine.sourceForPlayer("$base/other"))
    }

    @Test fun loopbackAndNonHttpSourcesAreNotWarmedByDefault() {
        val engine = StreamStartupWarmupEngine()
        engine.start("$base/addon/resolve", emptyMap(), resumeFraction = null)
        assertEquals("$base/addon/resolve", engine.sourceForPlayer("$base/addon/resolve"))
        engine.start("file:///C:/video.mkv", emptyMap(), resumeFraction = null)
        assertEquals("file:///C:/video.mkv", engine.sourceForPlayer("file:///C:/video.mkv"))
        assertTrue(ranges.isEmpty())
    }

    @Test fun aServerIgnoringRangesIsNotDownloadedInFull() {
        val engine = engine()
        val source = "$base/norange"
        engine.start(source, emptyMap(), resumeFraction = 0.3)
        engine.sourceForPlayer(source)
        engine.lastWarmDone.get(10, TimeUnit.SECONDS)
        // Head 4 MB + tail 4 MB + resume 8 MB, plus socket buffering; never the 64 MB file.
        assertTrue(bodyBytesServed.get() < 40L shl 20, "served ${bodyBytesServed.get()} bytes")
    }

    @Test fun cancelStopsAPendingWarmUp() {
        val engine = engine()
        val source = "$base/slow"
        engine.start(source, emptyMap(), resumeFraction = null)
        engine.cancel()
        assertEquals(source, engine.sourceForPlayer(source))
    }

    @Test fun warmRangesStayInsideSmallFilesAndSkipCoveredResumeAreas() {
        val mb = 1L shl 20
        assertEquals(listOf(0L..(mb - 1)), StreamStartupWarmupEngine.warmRanges(mb, 0.5))
        val tenMb = 10 * mb
        val early = StreamStartupWarmupEngine.warmRanges(tenMb, 0.05)
        // Resume at 5% = 0.5 MB: its window starts at 0 (clamped) and runs to 6.5 MB.
        assertEquals(listOf(0L..(4 * mb - 1), (6 * mb)..(tenMb - 1), 0L..(6 * mb + mb / 2 - 1)), early)
        // A resume area already inside the tail fetch is not requested twice.
        assertEquals(2, StreamStartupWarmupEngine.warmRanges(tenMb, 0.95).size)
        assertEquals(emptyList(), StreamStartupWarmupEngine.warmRanges(0, null))
    }
}
