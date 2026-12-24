package com.ryderdavid.pilauncher.tiles

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A place to draw something that nobody sees, and to take its picture. */
interface Stage {
    /** Null when there is nothing to draw on. [then] gets the view, and a way to take its picture. */
    suspend fun <T> show(width: Int, height: Int, content: @Composable () -> Unit, then: suspend (ComposeView, shoot: suspend () -> Bitmap?) -> T): T?
}

/**
 * A display that exists only inside this app, so it also works while the app isn't on screen. The way it is made, resized instead of made
 * again, and waited for comes from Omalauncher (MIT, licenses/Omalauncher-MIT.txt), which learned it from phones that crashed.
 */
class HiddenStage(private val context: Context) : Stage {
    private val one = Mutex()
    /** Kept: Android 17 leaves something behind for each one that is let go, until the phone's own screen restarts. */
    private var kept: VirtualDisplay? = null

    override suspend fun <T> show(width: Int, height: Int, content: @Composable () -> Unit, then: suspend (ComposeView, shoot: suspend () -> Bitmap?) -> T): T? {
        // A display without a size stops the whole app on some folding phones.
        if (width !in 1..MOST || height !in 1..MOST) return null
        return one.withLock { withContext(Dispatchers.Main) { drawn(width, height, content, then) } }
    }

    private suspend fun <T> drawn(width: Int, height: Int, content: @Composable () -> Unit, then: suspend (ComposeView, shoot: suspend () -> Bitmap?) -> T): T? {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        var last: Image? = null
        reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.let { last?.close(); last = it } }, Handler(Looper.getMainLooper()))
        val owner = Owner()
        var window: Presentation? = null
        return try {
            val display = displayOf(width, height, reader)
            lateinit var view: ComposeView
            window = Presentation(context, display.display).apply {
                getWindow()?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                view = ComposeView(this.context).apply { setContent(content) }
                setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                getWindow()?.decorView?.let { it.setViewTreeLifecycleOwner(owner); it.setViewTreeSavedStateRegistryOwner(owner) }
                show()
            }
            then(view) { last?.let { image -> withContext(Dispatchers.Default) { copy(image, width, height) } } }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.w("PiLauncher", "a tile couldn't be drawn out of sight", e); null
        } finally {
            runCatching { window?.dismiss() }
            owner.end()
            runCatching { kept?.surface = null }
            last?.close(); reader.close()
        }
    }

    private suspend fun displayOf(width: Int, height: Int, reader: ImageReader): VirtualDisplay {
        val display = kept?.also { it.resize(width, height, DPI); it.surface = reader.surface }
            ?: context.getSystemService(DisplayManager::class.java).createVirtualDisplay("pi-tiles", width, height, DPI, reader.surface, 0).also { kept = it }
        // The new size arrives a moment later, and a window made before that has the old one.
        val size = android.graphics.Point()
        withTimeoutOrNull(1_000) { while (true) { @Suppress("DEPRECATION") display.display.getRealSize(size); if (size.x == width && size.y == height) break; delay(16) } }
        return display
    }
    /** Rows can be longer in memory than they are wide. */
    private fun copy(image: Image, width: Int, height: Int): Bitmap = image.planes[0].let { plane ->
        val whole = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, height, Bitmap.Config.ARGB_8888)
        whole.copyPixelsFromBuffer(plane.buffer.duplicate())
        if (whole.width == width) whole else Bitmap.createBitmap(whole, 0, 0, width, height).also { whole.recycle() }
    }

    /** What Compose needs from a window. An activity has it, and this one hasn't. */
    private class Owner : SavedStateRegistryOwner {
        private val life = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = life
        override val savedStateRegistry get() = saved.savedStateRegistry
        init { saved.performRestore(null); life.currentState = Lifecycle.State.RESUMED }
        fun end() { life.currentState = Lifecycle.State.DESTROYED }
    }
    private companion object { const val MOST = 8192; const val DPI = 240 }
}
