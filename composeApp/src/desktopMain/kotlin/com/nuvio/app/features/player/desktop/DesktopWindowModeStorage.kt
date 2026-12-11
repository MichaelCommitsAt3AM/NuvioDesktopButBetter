package com.nuvio.app.features.player.desktop

import com.nuvio.app.core.storage.DesktopStorage
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Persists desktop window mode/geometry across launches:
 * - whether the app was last closed in fullscreen mode
 * - the last windowed (non-fullscreen) position and size
 *
 * This is intentionally a global (non profile-scoped) preference: it reflects
 * the state of the OS window itself rather than per-user app data.
 */
internal data class DesktopWindowGeometry(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
) {
    // A window caught mid-transition (fullscreen toggle, monitor change) can report
    // a sliver such as 1x38. Restoring that leaves an invisible window (#1116).
    val hasUsableSize: Boolean
        get() = width >= MinUsableSize && height >= MinUsableSize

    companion object {
        const val MinUsableSize = 200f
    }
}

internal object DesktopWindowModeStorage {
    // A window driven to a degenerate size by a transient glitch (Windows' own minimum window
    // rect is 132x37) must never be stored as if the user had chosen it: the next launch would
    // restore the sliver, be saved again on exit, and the app would never recover on its own.
    private const val MinPlausibleWidth = 400f
    private const val MinPlausibleHeight = 300f
    private const val PersistDebounceMs = 150L
    private const val WasFullscreenKey = "was_fullscreen"
    private const val WasMaximizedKey = "was_maximized"
    private const val WindowXKey = "window_x"
    private const val WindowYKey = "window_y"
    private const val WindowWidthKey = "window_width"
    private const val WindowHeightKey = "window_height"
    private val store = DesktopStorage.store("nuvio_window_state")
    private val writeLock = Any()
    private val writer = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "nuvio-window-state-writer").apply { isDaemon = true }
    }
    private var pendingFullscreen: Boolean? = null
    private var pendingGeometry: DesktopWindowGeometry? = null
    private var scheduledWrite: ScheduledFuture<*>? = null

    fun loadWasFullscreen(): Boolean =
        store.getBoolean(WasFullscreenKey) ?: false

    fun saveWasFullscreen(fullscreen: Boolean) {
        synchronized(writeLock) {
            pendingFullscreen = fullscreen
            scheduleWriteLocked()
        }
    }

    fun loadWasMaximized(): Boolean? =
        store.getBoolean(WasMaximizedKey)

    fun saveWasMaximized(maximized: Boolean) {
        store.putBoolean(WasMaximizedKey, maximized)
    }

    fun loadWindowedGeometry(): DesktopWindowGeometry? {
        val x = store.getFloat(WindowXKey) ?: return null
        val y = store.getFloat(WindowYKey) ?: return null
        val width = store.getFloat(WindowWidthKey) ?: return null
        val height = store.getFloat(WindowHeightKey) ?: return null
        val geometry = DesktopWindowGeometry(x = x, y = y, width = width, height = height)
        if (!isPlausible(geometry)) return null
        // A geometry saved on a monitor that is no longer attached would open off-screen.
        val onScreen = runCatching {
            java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { device ->
                val bounds = device.defaultConfiguration.bounds
                val centerX = x + width / 2
                val centerY = y + height / 2
                centerX >= bounds.x && centerX < bounds.x + bounds.width &&
                    centerY >= bounds.y && centerY < bounds.y + bounds.height
            }
        }.getOrDefault(true)
        if (!onScreen) return null
        return geometry
    }

    fun saveWindowedGeometry(geometry: DesktopWindowGeometry) {
        if (!isPlausible(geometry)) return
        synchronized(writeLock) {
            pendingGeometry = geometry
            scheduleWriteLocked()
        }
    }

    // NaN and infinities fail these comparisons too, so a corrupted store is rejected as well.
    private fun isPlausible(geometry: DesktopWindowGeometry): Boolean =
        geometry.hasUsableSize && geometry.width >= MinPlausibleWidth && geometry.height >= MinPlausibleHeight

    fun flushPendingWrites() {
        runCatching {
            writer.submit(::persistPending).get(2, TimeUnit.SECONDS)
        }
    }

    private fun scheduleWriteLocked() {
        scheduledWrite?.cancel(false)
        scheduledWrite = writer.schedule(::persistPending, PersistDebounceMs, TimeUnit.MILLISECONDS)
    }

    private fun persistPending() {
        val (fullscreen, geometry) = synchronized(writeLock) {
            val pending = pendingFullscreen to pendingGeometry
            pendingFullscreen = null
            pendingGeometry = null
            scheduledWrite = null
            pending
        }
        if (fullscreen == null && geometry == null) return

        buildMap<String, String?> {
            fullscreen?.let { value -> put(WasFullscreenKey, value.toString()) }
            geometry?.let { value ->
                put(WindowXKey, value.x.toString())
                put(WindowYKey, value.y.toString())
                put(WindowWidthKey, value.width.toString())
                put(WindowHeightKey, value.height.toString())
            }
        }.also(store::putStrings)
    }
}
