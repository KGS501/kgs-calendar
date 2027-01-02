package com.kgs.calendar.desktop

import java.awt.Container
import java.awt.Window
import java.lang.reflect.InvocationTargetException
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Picture
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceOrigin
import org.jetbrains.skia.SurfaceProps
import org.jetbrains.skiko.FrameDispatcher
import org.jetbrains.skiko.MainUIDispatcher
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.SkikoRenderDelegate

/**
 * Draws a window in step with its monitor on Windows.
 *
 * Skiko's own way of doing so stalls for a quarter of a second with some graphics drivers and is turned
 * off (see `main`). Without it, frames are drawn as fast as they can be, at times that have nothing to do
 * with those at which the monitor shows them: many are never seen, and movement looks uneven. Here
 * - a frame starts when the monitor starts showing a picture, one for each picture at most, and never
 *   waits once it is late;
 * - animations move by the time between the monitor's pictures rather than by the time it happens to be;
 * - the next frame is prepared while the last one is still being drawn, which are two threads' work, so
 *   that both together may take longer than a picture is shown.
 *
 * It takes the place of a part of Skiko that isn't meant to be replaced. Should a later Skiko look
 * different there, frames are drawn as they were before.
 */
class FramePacer private constructor(private val layer: SkiaLayer, window: Window) : AutoCloseable {
    private val clock = RefreshClock(window)

    /** What [layer] draws with at the moment; it is replaced when drawing with it fails. */
    private var redrawer: Any? = null

    /** From the time Skiko gives its frames to Java's. */
    private var timeOffset = 0L

    private val content = layer.renderDelegate
    private val pacedContent = PacedContent(checkNotNull(content))

    /** Where [drawUnseen] draws, and the context it belongs to. */
    private var unseen: Pair<DirectContext, Surface>? = null

    /**
     * Draws [picture] with the window's graphics context, but where nobody sees it. What is drawn for the
     * first time takes up to 150 ms longer, as Skia first compiles a program for the graphics card for
     * every kind of drawing; afterwards the window has them.
     */
    suspend fun drawUnseen(picture: Picture, width: Int, height: Int) = betweenFrames { context ->
        if (context == null) return@betweenFrames
        val surface = unseen?.takeIf { (of, it) -> of === context && it.width == width && it.height == height }?.second ?: run {
            unseen?.second?.close()
            unseen = null
            // As the window's own, or the programs wouldn't fit it.
            val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB)
            Surface.makeRenderTarget(context, false, info, 1, SurfaceOrigin.TOP_LEFT, SurfaceProps(pixelGeometry = layer.pixelGeometry))
                .also { unseen = context to it }
        }
        surface.canvas.clear(Color.TRANSPARENT)
        surface.canvas.drawPicture(picture)
        context.flushAndSubmit(surface)
    }

    /** Gives back what [drawUnseen] needed. */
    suspend fun endUnseen() = betweenFrames {
        unseen?.second?.close()
        unseen = null
    }

    /** Calls [action] while the window isn't being drawn, with the context it is drawn with, if it has one. */
    private suspend fun betweenFrames(action: (DirectContext?) -> Unit) {
        val redrawer = redrawer?.takeIf { SkikoParts.canPace(it) } ?: return
        withContext(SkikoParts.drawingThread) {
            synchronized(SkikoParts.drawLockOf(redrawer)) { action(SkikoParts.contextOf(redrawer)) }
        }
    }

    override fun close() {
        if (layer.renderDelegate === pacedContent) layer.renderDelegate = content
        clock.close()
    }

    private inner class PacedContent(private val content: SkikoRenderDelegate) : SkikoRenderDelegate {
        private var lastTime = Long.MIN_VALUE

        override fun onRender(canvas: Canvas, width: Int, height: Int, nanoTime: Long) {
            val current = SkikoParts.redrawerOf(layer)
            if (current !== redrawer) {
                redrawer = current
                timeOffset = System.nanoTime() - nanoTime
                takeOver(current)
            }
            // Frames that are drawn at once, while the window changes its size, come without the clock.
            lastTime = maxOf(lastTime, nanoTime - clock.sinceRefresh())
            content.onRender(canvas, width, height, lastTime)
        }
    }

    private fun takeOver(redrawer: Any?) {
        if (redrawer == null || !SkikoParts.canPace(redrawer)) return
        val frames = Frames(redrawer)
        // The dispatcher in place may be in the middle of this very frame. It is left to finish that one
        // and is never asked for another.
        SkikoParts.setFrameDispatcher(redrawer, FrameDispatcher(MainUIDispatcher) { frames.next(this) })
    }

    private inner class Frames(private val redrawer: Any) {
        private var drawing: Job? = null

        suspend fun next(scope: CoroutineScope) {
            if (!layer.isShowing) return
            clock.keepRunning()
            val start = System.nanoTime()
            SkikoParts.update(redrawer, start - timeOffset)
            drawing?.join()
            drawing = scope.launch(start = CoroutineStart.UNDISPATCHED) { SkikoParts.draw(redrawer) }
            clock.awaitRefreshAfter(start)
        }
    }

    /** The parts of Skiko that are not public, as of 0.9.37. */
    internal object SkikoParts {
        private val direct3D = Class.forName("org.jetbrains.skiko.redrawer.Direct3DRedrawer", false, SkiaLayer::class.java.classLoader)
        private val redrawer = SkiaLayer::class.java.getMethod("getRedrawer\$skiko")
        private val frameDispatcher = direct3D.getDeclaredField("frameDispatcher").apply { isAccessible = true }
        private val update = direct3D.getMethod("update", Long::class.javaPrimitiveType).apply { isAccessible = true }
        private val draw = direct3D.getDeclaredMethod("draw", Continuation::class.java).apply { isAccessible = true }
        private val drawLock = direct3D.getDeclaredField("drawLock").apply { isAccessible = true }
        private val contextHandler = direct3D.getDeclaredField("contextHandler").apply { isAccessible = true }
        private val context = Class.forName("org.jetbrains.skiko.context.ContextHandler", false, direct3D.classLoader)
            .getDeclaredMethod("getContext").apply { isAccessible = true }

        /** The thread that Skiko draws its windows on. */
        val drawingThread: CoroutineDispatcher = Class.forName("org.jetbrains.skiko.redrawer.DispatcherToBlockOnKt", true, direct3D.classLoader)
            .getMethod("getDispatcherToBlockOn").invoke(null) as CoroutineDispatcher

        init {
            check(frameDispatcher.type == FrameDispatcher::class.java) { "frames are dispatched by ${frameDispatcher.type}" }
        }

        fun redrawerOf(layer: SkiaLayer): Any? = redrawer.invoke(layer)

        fun canPace(redrawer: Any) = direct3D.isInstance(redrawer)

        fun setFrameDispatcher(redrawer: Any, dispatcher: FrameDispatcher) = frameDispatcher.set(redrawer, dispatcher)

        fun update(redrawer: Any, nanoTime: Long) {
            unwrapped { update.invoke(redrawer, nanoTime) }
        }

        suspend fun draw(redrawer: Any) {
            suspendCoroutineUninterceptedOrReturn<Unit> { continuation -> unwrapped { draw.invoke(redrawer, continuation) } }
        }

        /** Held while [redrawer] draws or goes away. */
        fun drawLockOf(redrawer: Any): Any = checkNotNull(drawLock.get(redrawer))

        /** What [redrawer] draws with; null before its first frame and once it is gone. */
        fun contextOf(redrawer: Any): DirectContext? =
            (context.invoke(contextHandler.get(redrawer)) as DirectContext?)?.takeUnless { it.isClosed }

        private inline fun <T> unwrapped(call: () -> T): T = try {
            call()
        } catch (failure: InvocationTargetException) {
            throw failure.targetException
        }
    }

    companion object {
        /** Paces [window]'s frames until the result is closed; null where that isn't possible. To be called on its thread. */
        fun install(window: Window): FramePacer? = runCatching {
            if (!RefreshClock.isAvailable) return null
            val layer = window.skiaLayer() ?: return null
            // Makes sure that all of them are there.
            SkikoParts.redrawerOf(layer)
            FramePacer(layer, window).also { layer.renderDelegate = it.pacedContent }
        }.onFailure { println("KGS frame pacing unavailable: $it") }.getOrNull()

        private fun Container.skiaLayer(): SkiaLayer? {
            for (component in components) {
                if (component is SkiaLayer) return component
                if (component is Container) component.skiaLayer()?.let { return it }
            }
            return null
        }
    }
}
