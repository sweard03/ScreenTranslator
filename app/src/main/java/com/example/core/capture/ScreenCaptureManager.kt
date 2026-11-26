package com.example.core.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager

class ScreenCaptureManager(
    context: Context,
    private val mediaProjection: MediaProjection,
    private val onProjectionStopped: () -> Unit = {}
) {
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var lastCachedFrame: Bitmap? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var isOverlayCurrentlyHidden: Boolean = true

    var width: Int = 1080
        private set
    var height: Int = 2400
        private set
    private var density: Int = 420

    init {
        readDisplayMetrics(context)
        setupVirtualDisplay()
    }

    private fun readDisplayMetrics(context: Context): Triple<Int, Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val w: Int
        val h: Int
        val d: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            w = bounds.width().coerceAtLeast(360)
            h = bounds.height().coerceAtLeast(360)
            d = context.resources.configuration.densityDpi
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            w = metrics.widthPixels.coerceAtLeast(360)
            h = metrics.heightPixels.coerceAtLeast(360)
            d = metrics.densityDpi
        }
        width = w
        height = h
        density = d
        return Triple(w, h, d)
    }

    private fun setupVirtualDisplay() {
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        mediaProjection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                releaseInternal(stopProjection = false)
                onProjectionStopped()
            }
        }, mainHandler)

        virtualDisplay = mediaProjection.createVirtualDisplay(
            "ScreenTranslatorCapture",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            mainHandler
        )
    }

    /**
     * Dynamically adapts VirtualDisplay and ImageReader to screen rotation (Portrait <-> Landscape).
     * Returns true if dimensions changed and buffers were reinitialized.
     */
    @Synchronized
    fun updateDisplayMetricsIfNeeded(context: Context): Boolean {
        val oldW = width
        val oldH = height
        val (newW, newH, newD) = readDisplayMetrics(context)
        if (newW == oldW && newH == oldH) {
            return false
        }

        lastCachedFrame?.let { if (!it.isRecycled) it.recycle() }
        lastCachedFrame = null

        val oldReader = imageReader
        val newReader = ImageReader.newInstance(newW, newH, PixelFormat.RGBA_8888, 2)
        imageReader = newReader

        val vd = virtualDisplay
        if (vd != null) {
            runCatching {
                vd.resize(newW, newH, newD)
                vd.surface = newReader.surface
            }
        }
        runCatching { oldReader?.close() }
        return true
    }

    /**
     * Returns a newly rendered frame from ImageReader ONLY if the screen surface actually changed.
     * Protects [lastCachedFrame] from being overwritten when the translation overlay is visible on screen.
     */
    @Synchronized
    fun acquireNewFrameOnly(allowCacheUpdate: Boolean = false): Bitmap? {
        val reader = imageReader ?: return null
        val image = try {
            reader.acquireLatestImage()
        } catch (e: Exception) {
            null
        } ?: return null

        val extracted = try {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            // Полная ширина строки буфера в пикселях: rowStride байт / pixelStride байт на пиксель.
            // Раньше ширина считалась как width + (rowStride - pixelStride * width) / pixelStride,
            // что молча ломалось, если rowStride не делился на pixelStride без остатка.
            val paddedWidth = if (pixelStride > 0) rowStride / pixelStride else width
            val padded = Bitmap.createBitmap(
                paddedWidth.coerceAtLeast(width),
                height,
                Bitmap.Config.ARGB_8888
            )
            // copyPixelsFromBuffer читает от текущей позиции буфера — гарантируем начало.
            plane.buffer.rewind()
            padded.copyPixelsFromBuffer(plane.buffer)
            if (paddedWidth <= width) {
                padded
            } else {
                val clean = Bitmap.createBitmap(padded, 0, 0, width, height)
                if (padded != clean) padded.recycle()
                clean
            }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { image.close() }
        }

        // Only update the clean reference cache when the overlay & floating panel are hidden
        if (extracted != null && (allowCacheUpdate || isOverlayCurrentlyHidden)) {
            lastCachedFrame?.let { if (!it.isRecycled) it.recycle() }
            lastCachedFrame = extracted.copy(Bitmap.Config.ARGB_8888, false)
        }
        return extracted
    }

    /**
     * Used when taking a clean snapshot for OCR (while overlay & bubble are hidden):
     * returns a fresh clean frame from ImageReader and updates [lastCachedFrame],
     * or returns a copy of the protected clean [lastCachedFrame].
     */
    @Synchronized
    fun captureCurrentFrame(): Bitmap? {
        val fresh = acquireNewFrameOnly(allowCacheUpdate = true)
        if (fresh != null) return fresh
        val cached = lastCachedFrame
        if (cached != null && !cached.isRecycled) {
            return cached.copy(Bitmap.Config.ARGB_8888, false)
        }
        return null
    }

    /**
     * Drains any pending frame in ImageReader right after our own overlay is drawn
     * without touching [lastCachedFrame].
     */
    @Synchronized
    fun drainPendingFrames() {
        val reader = imageReader ?: return
        try {
            reader.acquireLatestImage()?.close()
        } catch (_: Exception) {
        }
    }

    fun release() {
        releaseInternal(stopProjection = true)
    }

    @Synchronized
    private fun releaseInternal(stopProjection: Boolean) {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        lastCachedFrame?.let { if (!it.isRecycled) it.recycle() }
        lastCachedFrame = null
        if (stopProjection) {
            runCatching { mediaProjection.stop() }
        }
    }
}
