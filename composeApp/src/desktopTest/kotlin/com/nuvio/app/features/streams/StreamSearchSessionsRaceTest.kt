package com.nuvio.app.features.streams

import com.nuvio.app.features.servers.ServerStreamSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Two stream requests for the same title arriving together (fork change, docs/FORK_CHANGES.md):
 * the older one being cancelled must never leave the newer one with "No streams found".
 */
class StreamSearchSessionsRaceTest {
    private val loads = AtomicInteger()

    @BeforeTest
    fun reset() = runBlocking {
        StreamSearchSessions.clear()
        loads.set(0)
    }

    @Test
    fun aCancelledSearchDoesNotReplaceTheNewerOne(): Unit = runBlocking {
        val gate = CompletableDeferred<Unit>()
        // The newer request's search is running and has no results yet.
        val newer = async(Dispatchers.Default) {
            StreamSearchSessions.search(PROFILE, targets(gate), forceRefresh = true).toList()
        }
        waitForLoads(1)
        // The older request was cancelled but reaches the session lock afterwards.
        launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            coroutineContext.job.cancel()
            StreamSearchSessions.search(PROFILE, targets(gate), forceRefresh = true).toList()
        }.join()
        gate.complete(Unit)

        val results = withTimeout(5_000) { newer.await() }
        assertEquals(1, results.size)
        assertEquals(1, (results.single() as StreamLoadCompletion.Addon).group.streams.size)
        assertEquals(1, loads.get(), "the cancelled request started a search of its own")
    }

    @Test
    fun aSearchReplacedBeforeAnyResultFollowsItsReplacement(): Unit = runBlocking {
        val firstGate = CompletableDeferred<Unit>()
        val viewer = async(Dispatchers.Default) {
            StreamSearchSessions.search(PROFILE, targets(firstGate), forceRefresh = true).toList()
        }
        waitForLoads(1)
        // Another screen refreshes the same title: the first search is dropped.
        val refreshed = StreamSearchSessions.search(PROFILE, targets(CompletableDeferred(Unit)), forceRefresh = true).first()

        val results = withTimeout(5_000) { viewer.await() }
        assertEquals(listOf(refreshed), results)
        firstGate.complete(Unit)
    }

    private suspend fun waitForLoads(count: Int) = withTimeout(5_000) {
        while (loads.get() < count) delay(5)
        assertTrue(loads.get() >= count)
    }

    private fun targets(gate: CompletableDeferred<Unit>) = StreamSearchTargets(
        type = "series",
        videoId = "tt3596174:4:5",
        season = 4,
        episode = 5,
        streamAddons = emptyList(),
        serverSources = listOf(
            ServerStreamSource(addonId = "server:test", addonName = "Server", preferred = false) {
                loads.incrementAndGet()
                gate.await()
                listOf(StreamItem(name = "1080p", url = "https://example.com/s4e5.mkv", addonName = "Server", addonId = "server:test"))
            },
        ),
        pluginProviderGroups = emptyList(),
        debridConfiguration = "none",
    )

    private companion object {
        const val PROFILE = 1
    }
}
