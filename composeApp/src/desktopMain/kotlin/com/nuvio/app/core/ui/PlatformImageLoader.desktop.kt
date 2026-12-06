package com.nuvio.app.core.ui

import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import coil3.request.crossfade
import coil3.network.CacheStrategy
import coil3.network.NetworkClient
import coil3.network.NetworkFetcher
import coil3.network.NetworkHeaders
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.NetworkResponseBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.Path

internal actual val platformProvidesImageLoader: Boolean = false

// Coil defaults both fetching and decoding to Dispatchers.IO, which is 64 threads on the JVM.
// Compose Desktop draws from a single thread, so a shelf scrolling into view would hand ~18
// full Skia decodes to 18 cores at once and the render thread would lose its frame budget
// until the memory cache went warm — the "laggy until every poster has loaded" symptom.
// Bounded pools keep image work off the frame budget: loading is still as parallel as the
// network can usefully feed it, just never at the UI's expense.
private const val FetchParallelism = 6
private val DecodeParallelism = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 3)

// Decoding is pure CPU burn, so it also runs below normal priority: when the pool and the
// render thread do compete for a core, the scheduler resolves it in the UI's favour.
private val ImageDecodeContext: CoroutineContext = run {
    val threadIndex = AtomicInteger()
    Executors.newFixedThreadPool(DecodeParallelism) { runnable ->
        Thread(runnable, "nuvio-image-decode-${threadIndex.incrementAndGet()}").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }.asCoroutineDispatcher()
}

// Fetching is mostly suspended on the network, so it stays on the elastic IO pool; the cap is
// there to keep launch from opening dozens of TLS connections at once.
private val ImageFetchContext: CoroutineContext = Dispatchers.IO.limitedParallelism(FetchParallelism)

private val DesktopImageOkHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            },
        )
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
}

private object DesktopOkHttpNetworkClient : NetworkClient {
    override suspend fun <T> executeRequest(
        request: NetworkRequest,
        block: suspend (response: NetworkResponse) -> T,
    ): T {
        val okHttpRequest = request.toOkHttpRequest()
        val call = DesktopImageOkHttpClient.newCall(okHttpRequest)
        val response = awaitCall(call)
        return response.use { res ->
            block(res.toNetworkResponse())
        }
    }
}

private suspend fun awaitCall(call: Call): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation {
        runCatching { call.cancel() }
    }
    call.enqueue(
        object : Callback {
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    continuation.resume(response) { _, res, _ ->
                        res.close()
                    }
                } else {
                    response.close()
                }
            }

            override fun onFailure(call: Call, e: IOException) {
                if (!call.isCanceled() && continuation.isActive) {
                    continuation.resumeWithException(e)
                }
            }
        },
    )
}

private suspend fun NetworkRequest.toOkHttpRequest(): Request {
    val builder = Request.Builder().url(url)
    for ((key, values) in headers.asMap()) {
        for (value in values) {
            builder.addHeader(key, value)
        }
    }
    val okHttpBody = body?.let { requestBody ->
        val buffer = Buffer()
        requestBody.writeTo(buffer)
        buffer.readByteArray().toRequestBody(headers["Content-Type"]?.toMediaTypeOrNull())
    }
    builder.method(method, okHttpBody)
    return builder.build()
}

private fun Response.toNetworkResponse(): NetworkResponse {
    val responseHeaders = NetworkHeaders.Builder().apply {
        for (i in 0 until headers.size) {
            add(headers.name(i), headers.value(i))
        }
    }.build()
    val responseBody = body?.source()?.let(::OkHttpSourceResponseBody)
    return NetworkResponse(
        code = code,
        requestMillis = sentRequestAtMillis,
        responseMillis = receivedResponseAtMillis,
        headers = responseHeaders,
        body = responseBody,
        delegate = this,
    )
}

private class OkHttpSourceResponseBody(
    private val source: BufferedSource,
) : NetworkResponseBody {
    override suspend fun writeTo(sink: BufferedSink) {
        withContext(Dispatchers.IO) {
            source.use { it.readAll(sink) }
        }
    }

    override suspend fun writeTo(fileSystem: FileSystem, path: Path) {
        withContext(Dispatchers.IO) {
            source.use { input ->
                fileSystem.write(path) {
                    writeAll(input)
                }
            }
        }
    }

    override fun close() {
        source.close()
    }
}

internal actual fun ImageLoader.Builder.configurePlatformImageLoader(): ImageLoader.Builder = this
    // Disable multi-frame alpha crossfades on desktop so scrolling through poster rows does not
    // continuously composite dozens of transitioning image layers on top of scroll frames.
    // Requests that set their own crossfade (rememberNuvioImageRequest) still override this.
    .crossfade(false)
    .fetcherCoroutineContext(ImageFetchContext)
    .decoderCoroutineContext(ImageDecodeContext)
    .eventListenerFactory(NuvioImageEventListener.factory)
    // Decoded bitmaps are Skia-native allocations sized off physical RAM (see
    // DesktopImageCacheConfig) — Coil's non-Android default is 15% of a hardcoded 512MB
    // assumption, which bears no relation to the machine this actually runs on.
    .memoryCache {
        MemoryCache.Builder()
            .maxSizeBytes(DesktopImageCacheConfig.memoryCacheMaxSizeBytes)
            .build()
    }
    // Coil's non-Android disk cache default lives under the OS temp directory, which Storage
    // Sense and cleaner tools purge — making a "warm" start regularly turn into a cold one.
    // This is a real, app-owned directory with an explicit cap instead of a percent-of-disk one.
    .diskCache {
        DiskCache.Builder()
            .directory(DesktopImageCacheConfig.diskCacheDirectory().toFile())
            .maxSizeBytes(DesktopImageCacheConfig.DiskCacheMaxSizeBytes)
            .build()
    }

internal actual fun ComponentRegistry.Builder.addPlatformImageComponents(): ComponentRegistry.Builder =
    // Decoder factories are tried in registration order. SkiaGifDecoder only claims GIFs
    // (returns null otherwise), so it must come before NuvioSkiaImageDecoder — which claims
    // everything — for animated GIFs to reach it; every other format falls through to the
    // layout-sized decoder as before.
    add(SkiaGifDecoder.Factory())
        .add(NuvioSkiaImageDecoder.Factory())

internal actual fun ComponentRegistry.Builder.addPlatformDecoders() {
    // Prefer HTTP/2 multiplexed OkHttp with direct disk-cache hits over HTTP/1.1 Ktor CIO on desktop.
    add(
        NetworkFetcher.Factory(
            networkClient = { DesktopOkHttpNetworkClient },
            cacheStrategy = { CacheStrategy.DEFAULT },
        ),
    )
    add(SvgEmbeddedImageDecoder.Factory())
    // Upstream's HighQualitySkiaImageDecoder is not registered: NuvioSkiaImageDecoder (added in
    // addPlatformImageComponents) already does the same mipmapped downscale with bounded reads,
    // on the fork's low-priority decode pool. Registering both would let whichever comes first
    // claim every raster image.
}
