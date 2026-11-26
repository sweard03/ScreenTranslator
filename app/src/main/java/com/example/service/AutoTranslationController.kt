package com.example.service

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View
import com.example.core.model.TranslatedBlock
import com.example.core.model.TranslationStatus
import com.example.core.ocr.OcrEngine
import com.example.core.settings.OverlaySettingsRepository
import com.example.core.translation.TranslationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class AutoTranslationController(
    private val ocrEngine: OcrEngine,
    private val translationRepo: TranslationRepository,
    private val overlayView: OverlayRenderView,
    private val capturePassiveNewFrame: suspend () -> Bitmap?,
    private val captureCleanFrame: suspend () -> Bitmap?,
    private val onDrainOverlayFrames: suspend () -> Unit,
    private val getBubbleRectOnScreen: () -> Rect?
) {
    companion object {
        private const val GRID_W = 40
        private const val GRID_H = 80
    }

    private var autoJob: Job? = null
    private var settleJob: Job? = null
    private var activeScope: CoroutineScope? = null

    /** Область для повторного перевода по кнопке «Перевести сейчас» (вне авто-режима). */
    private var manualScope: CoroutineScope? = null

    private var baselineGrid: IntArray? = null
    private var baselineScreenW: Int = 1080
    private var baselineScreenH: Int = 2400
    private var activeTranslatedRects: List<Rect> = emptyList()

    private val touchGeneration = AtomicInteger(0)
    private val isTranslatingAtomic = AtomicBoolean(false)
    private val captureAndTranslateMutex = Mutex()

    @Volatile
    var isTranslationLocked: Boolean = false
        private set

    val isCurrentlyTranslating: Boolean
        get() = isTranslatingAtomic.get()

    @Volatile
    private var pendingRetranslate: Boolean = false

    @Volatile
    private var lastUserTouchTimeMs: Long = 0L

    /**
     * Called on the Main thread the exact millisecond the user touches/scrolls the screen
     * (`MotionEvent.ACTION_OUTSIDE`).
     * Immediately clears the old translation (0ms delay), invalidates any in-flight stale OCR/HTTP
     * job via [touchGeneration], and starts a scroll-settle watcher.
     */
    fun notifyUserTouchedScreen() {
        lastUserTouchTimeMs = System.currentTimeMillis()
        touchGeneration.incrementAndGet()
        isTranslationLocked = false
        baselineGrid = null

        if (OverlaySettingsRepository.settings.value.hideOnScroll) {
            overlayView.clear()
            overlayView.visibility = View.INVISIBLE
        }

        val scope = activeScope ?: return
        startSettleAndTranslateJob(scope)
    }

    private fun startSettleAndTranslateJob(scope: CoroutineScope) {
        settleJob?.cancel()
        settleJob = scope.launch(Dispatchers.Default) {
            delay(180L)
            waitForScreenToSettle()
            if (isActive) {
                performCleanScreenTranslation(isManualTap = false)
            }
        }
    }

    private suspend fun waitForScreenToSettle() {
        var prevGrid: IntArray? = null
        var stillCount = 0
        var hasObservedMovement = false
        var loopCount = 0
        val waitStartMs = System.currentTimeMillis()

        while (loopCount < 20) {
            loopCount++
            val now = System.currentTimeMillis()
            val sinceTouch = now - lastUserTouchTimeMs
            val elapsedWait = now - waitStartMs

            if (elapsedWait > 2100L) {
                break
            }

            val frame = capturePassiveNewFrame()
            if (frame == null) {
                if (!hasObservedMovement && sinceTouch < 380L && loopCount < 3) {
                    delay(100L)
                    continue
                }
                stillCount++
                if (stillCount >= 2) {
                    break
                }
                delay(100L)
            } else {
                try {
                    val curGrid = extractGrid(frame)
                    val prev = prevGrid
                    prevGrid = curGrid
                    if (prev != null) {
                        val diff = computeFastGridDiff(prev, curGrid)
                        if (diff <= 0.016f) {
                            if (hasObservedMovement || sinceTouch >= 380L || loopCount >= 3) {
                                stillCount++
                                if (stillCount >= 2) {
                                    break
                                }
                            }
                        } else {
                            hasObservedMovement = true
                            stillCount = 0
                            if (OverlaySettingsRepository.settings.value.hideOnScroll) {
                                withContext(Dispatchers.Main) {
                                    if (overlayView.visibility == View.VISIBLE) {
                                        overlayView.clear()
                                        overlayView.visibility = View.INVISIBLE
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
                delay(105L)
            }
        }
    }

    fun startAutoMode(scope: CoroutineScope) {
        stopAutoMode()
        activeScope = scope
        autoJob = scope.launch(Dispatchers.Default) {
            delay(140L)
            performCleanScreenTranslation(isManualTap = false)

            // Continuous watchdog loop respecting user-configured scanIntervalMs (Bug #2 fix)
            while (isActive) {
                val targetIntervalMs = OverlaySettingsRepository.settings.value.scanIntervalMs
                    .coerceIn(500L, 4000L)
                var waitedMs = 0L
                val stepMs = 200L
                while (isActive && waitedMs < targetIntervalMs) {
                    delay(stepMs)
                    waitedMs += stepMs
                    // Wake up early if screen was unlocked (e.g., language/filter changed or scroll finished)
                    if (!isTranslationLocked && !isCurrentlyTranslating && settleJob?.isActive != true) {
                        break
                    }
                }

                if (!isActive) break
                if (isCurrentlyTranslating || settleJob?.isActive == true) {
                    continue
                }

                if (!isTranslationLocked) {
                    performCleanScreenTranslation(isManualTap = false)
                    continue
                }

                val passiveBmp = capturePassiveNewFrame() ?: continue
                try {
                    val refGrid = baselineGrid
                    val currentGrid = extractGrid(passiveBmp)
                    if (refGrid == null) {
                        baselineGrid = currentGrid
                    } else {
                        val nonOverlayDiff = computeNonOverlayDiffRatio(
                            gridA = refGrid,
                            gridB = currentGrid,
                            screenW = baselineScreenW,
                            screenH = baselineScreenH,
                            excludedRects = activeTranslatedRects,
                            bubbleRect = getBubbleRectOnScreen()
                        )
                        if (nonOverlayDiff > 0.075f) {
                            isTranslationLocked = false
                            baselineGrid = null
                            if (OverlaySettingsRepository.settings.value.hideOnScroll) {
                                withContext(Dispatchers.Main) {
                                    overlayView.clear()
                                    overlayView.visibility = View.INVISIBLE
                                }
                            }
                            waitForScreenToSettle()
                            performCleanScreenTranslation(isManualTap = false)
                        }
                    }
                } finally {
                    if (!passiveBmp.isRecycled) passiveBmp.recycle()
                }
            }
        }
    }

    fun translateOnce(scope: CoroutineScope) {
        manualScope = scope
        scope.launch(Dispatchers.Default) {
            performCleanScreenTranslation(isManualTap = true)
        }
    }

    /**
     * Thread-safe clean screen capture & translation protected by [captureAndTranslateMutex]
     * and [isTranslatingAtomic] (Fixes Bug #3 race condition where two threads could overlap
     * alpha = 0f / 1f transitions and capture our own overlay onto the screenshot).
     */
    private suspend fun performCleanScreenTranslation(isManualTap: Boolean) {
        // Если перевод уже идёт — второй НЕ запускаем. Раньше ручной тап при активном
        // авто-переводе всё равно входил в блокировку и делал вторую (а вместе с флагом
        // pendingRetranslate — третью) трансляцию. Теперь просим ровно один повтор после текущего.
        if (!isTranslatingAtomic.compareAndSet(false, true)) {
            pendingRetranslate = true
            return
        }

        captureAndTranslateMutex.withLock {
            val startGen = touchGeneration.get()

            try {
                val settings = OverlaySettingsRepository.settings.value
                val cleanFrame = captureCleanFrame() ?: return@withLock
                try {
                    if (!isManualTap && touchGeneration.get() != startGen) {
                        pendingRetranslate = true
                        return@withLock
                    }

                    baselineScreenW = cleanFrame.width.coerceAtLeast(360)
                    baselineScreenH = cleanFrame.height.coerceAtLeast(360)
                    val capturedGrid = extractGrid(cleanFrame)

                    val blocks = ocrEngine.recognizeScreen(cleanFrame)

                    if (!isManualTap && touchGeneration.get() != startGen) {
                        pendingRetranslate = true
                        return@withLock
                    }

                    if (blocks.isNotEmpty()) {
                        val translated = translationRepo.translateBlocks(
                            blocks = blocks,
                            sourceLang = settings.sourceLang,
                            targetLang = settings.targetLang,
                            saveToHistory = settings.saveToHistory,
                            sourceType = if (isManualTap) "Экран (Тап)" else "Экран (Авто)",
                            offlineOnly = settings.offlineOnlyMode
                        )

                        if (!isManualTap && touchGeneration.get() != startGen) {
                            pendingRetranslate = true
                            return@withLock
                        }

                        baselineGrid = capturedGrid
                        activeTranslatedRects = translated.map { it.boundingBox }

                        // Блоки с неуспешным переводом не рисуем: раньше вместо перевода
                        // в оверлей попадала строка "[Ожидание сети: <исходный текст>]",
                        // то есть исходный текст экрана показывался как «перевод».
                        val successful = translated.filter { it.isSuccessful }

                        withContext(Dispatchers.Main) {
                            if (successful.isNotEmpty()) {
                                overlayView.setTranslations(successful)
                                overlayView.visibility = View.VISIBLE
                            } else {
                                overlayView.clear()
                                overlayView.visibility = View.INVISIBLE
                            }
                        }

                        reportTranslationOutcome(translated)

                        delay(110L)
                        if (touchGeneration.get() == startGen) {
                            onDrainOverlayFrames()
                            isTranslationLocked = true
                        }

                        OverlaySettingsRepository.updateDiagnostics { diag ->
                            diag.copy(
                                framesCapturedCount = diag.framesCapturedCount + 1,
                                blocksTranslatedCount = diag.blocksTranslatedCount + successful.size,
                                lastStatusMessage = "Переведено блоков: ${successful.size} (v1.5.6)"
                            )
                        }
                    } else {
                        // QA-02 Fix: When the new screen contains no recognized text, always clear and hide
                        // any previously drawn translation boxes (essential when hideOnScroll is disabled
                        // or when navigating from a text page to a blank/image/splash screen).
                        baselineGrid = capturedGrid
                        activeTranslatedRects = emptyList()
                        withContext(Dispatchers.Main) {
                            overlayView.clear()
                            overlayView.visibility = View.INVISIBLE
                        }
                        if (touchGeneration.get() == startGen) {
                            onDrainOverlayFrames()
                            isTranslationLocked = true
                        }
                        OverlaySettingsRepository.updateDiagnostics { diag ->
                            diag.copy(
                                framesCapturedCount = diag.framesCapturedCount + 1,
                                lastStatusMessage = "Текст на экране не обнаружен — плашки очищены (v1.5.6)"
                            )
                        }
                    }
                } finally {
                    if (!cleanFrame.isRecycled) cleanFrame.recycle()
                }
            } finally {
                isTranslatingAtomic.set(false)
            }
        }

        if (pendingRetranslate && settleJob?.isActive != true) {
            pendingRetranslate = false
            val scope = activeScope ?: manualScope
            scope?.launch(Dispatchers.Default) {
                performCleanScreenTranslation(isManualTap = false)
            }
        }
    }

    /**
     * Сообщает пользователю о проблеме перевода БЕЗ исходного текста экрана.
     * Раньше ошибка отдавалась строкой с оригиналом, который затем попадал в оверлей.
     */
    private fun reportTranslationOutcome(translated: List<TranslatedBlock>) {
        if (translated.isEmpty()) return
        val failed = translated.filter { !it.isSuccessful }
        if (failed.isEmpty()) return
        val statuses = failed.map { it.status }.distinct()
        val message = when {
            statuses.contains(TranslationStatus.NETWORK_UNAVAILABLE) ->
                "Нет связи с переводчиком — текст экрана не отправлен, показан офлайн-перевод"
            statuses.contains(TranslationStatus.MODEL_UNAVAILABLE) ->
                "Модель перевода недоступна — скачайте её заранее или включите онлайн-режим"
            statuses.contains(TranslationStatus.UNSUPPORTED_LANGUAGE) ->
                "Выбранная языковая пара не поддерживается офлайн-переводчиком"
            else -> "Не удалось перевести часть блоков на экране"
        }
        OverlaySettingsRepository.recordError(message)
    }

    fun invalidateSignature() {
        isTranslationLocked = false
        baselineGrid = null
    }

    fun stopAutoMode() {
        settleJob?.cancel()
        settleJob = null
        autoJob?.cancel()
        autoJob = null
        activeScope = null
        manualScope = null
        pendingRetranslate = false
        isTranslationLocked = false
        // isTranslatingAtomic здесь НЕ сбрасываем: перевод может ещё идти.
        // Флаг снимет тот поток, который его выставил, в своём finally.
        baselineGrid = null
        activeTranslatedRects = emptyList()
    }

    private fun extractGrid(bmp: Bitmap): IntArray {
        val grid = IntArray(GRID_W * GRID_H)
        val w = bmp.width
        val h = bmp.height
        for (gy in 0 until GRID_H) {
            val py = ((gy + 0.5f) * h / GRID_H).toInt().coerceIn(0, h - 1)
            for (gx in 0 until GRID_W) {
                val px = ((gx + 0.5f) * w / GRID_W).toInt().coerceIn(0, w - 1)
                grid[gy * GRID_W + gx] = bmp.getPixel(px, py)
            }
        }
        return grid
    }

    private fun computeFastGridDiff(gridA: IntArray, gridB: IntArray): Float {
        var diff = 0
        var total = 0
        val startIdx = (GRID_H * 0.08f).toInt() * GRID_W
        val endIdx = (GRID_H * 0.94f).toInt() * GRID_W
        for (i in startIdx until endIdx step 2) {
            total++
            val c1 = gridA[i]
            val c2 = gridB[i]
            val gDiff = abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            val rDiff = abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            if (gDiff + rDiff > 28) diff++
        }
        return if (total > 0) diff.toFloat() / total.toFloat() else 0f
    }

    private fun computeNonOverlayDiffRatio(
        gridA: IntArray,
        gridB: IntArray,
        screenW: Int,
        screenH: Int,
        excludedRects: List<Rect>,
        bubbleRect: Rect?
    ): Float {
        var diffCount = 0
        var comparedCount = 0
        val marginPx = 18

        val startGy = (GRID_H * 0.06f).toInt()
        val endGy = (GRID_H * 0.95f).toInt()

        for (gy in startGy until endGy) {
            val py = ((gy + 0.5f) * screenH / GRID_H).toInt()
            for (gx in 2 until (GRID_W - 2)) {
                val px = ((gx + 0.5f) * screenW / GRID_W).toInt()

                if (bubbleRect != null &&
                    px >= bubbleRect.left - marginPx &&
                    px <= bubbleRect.right + marginPx &&
                    py >= bubbleRect.top - marginPx &&
                    py <= bubbleRect.bottom + marginPx
                ) {
                    continue
                }

                var insideTranslatedText = false
                for (r in excludedRects) {
                    if (px >= r.left - marginPx &&
                        px <= r.right + marginPx &&
                        py >= r.top - marginPx &&
                        py <= r.bottom + marginPx
                    ) {
                        insideTranslatedText = true
                        break
                    }
                }
                if (insideTranslatedText) continue

                comparedCount++
                val c1 = gridA[gy * GRID_W + gx]
                val c2 = gridB[gy * GRID_W + gx]

                val rDiff = abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
                val gDiff = abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
                val bDiff = abs((c1 and 0xFF) - (c2 and 0xFF))

                if (rDiff + gDiff + bDiff > 52) {
                    diffCount++
                }
            }
        }

        if (comparedCount < 20) return 0f
        return diffCount.toFloat() / comparedCount.toFloat()
    }
}
