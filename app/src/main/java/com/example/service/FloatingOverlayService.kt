package com.example.service

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.graphics.BitmapFactory
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.capture.ScreenCaptureManager
import com.example.core.model.OverlaySettings
import com.example.core.model.SupportedLanguages
import com.example.core.model.TranslationMode
import com.example.core.ocr.OcrEngine
import com.example.core.settings.OverlaySettingsRepository
import com.example.core.translation.OfflinePrivacyGuard
import com.example.core.translation.TranslationRepository
import android.graphics.Bitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class FloatingOverlayService : Service() {
    companion object {
        const val ACTION_STOP_SERVICE = "com.example.service.ACTION_STOP_SERVICE"
        const val EXTRA_RESULT_CODE = "RESULT_CODE"
        const val EXTRA_DATA_INTENT = "DATA_INTENT"

        /**
         * QA-01 Fix: Safely hides the overlay & floating control views during clean frame capture
         * and guarantees restoration of their previous alpha values and isOverlayCurrentlyHidden flag
         * on Dispatchers.Main even if the coroutine is cancelled mid-delay.
         */
        suspend fun captureFrameSafelyWithTemporaryHide(
            renderView: OverlayRenderView,
            controlView: View?,
            delayMs: Long = 50L,
            onHiddenStateChanged: (Boolean) -> Unit,
            acquireBitmap: suspend () -> Bitmap?
        ): Bitmap? {
            var prevRenderAlpha = 1f
            var prevControlAlpha = 1f
            withContext(Dispatchers.Main) {
                prevRenderAlpha = if (renderView.alpha > 0.05f) renderView.alpha else 1f
                prevControlAlpha = if ((controlView?.alpha ?: 1f) > 0.05f) (controlView?.alpha ?: 1f) else 1f
                renderView.alpha = 0f
                renderView.invalidate()
                controlView?.alpha = 0f
                controlView?.invalidate()
                onHiddenStateChanged(true)
            }
            return try {
                // 50ms (~3 vsyncs) guarantees SurfaceFlinger composites and pushes a fresh clean frame
                delay(delayMs)
                acquireBitmap()
            } finally {
                withContext(NonCancellable + Dispatchers.Main) {
                    renderView.alpha = prevRenderAlpha
                    renderView.invalidate()
                    controlView?.alpha = prevControlAlpha
                    controlView?.invalidate()
                    onHiddenStateChanged(!renderView.hasActiveTranslations())
                }
            }
        }
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var wm: WindowManager
    private var overlayView: OverlayRenderView? = null
    private var controlRootLayout: LinearLayout? = null
    private var bubbleLayoutParams: WindowManager.LayoutParams? = null
    private var mainBubbleBtn: TextView? = null
    private var quickPanelLayout: LinearLayout? = null
    private var langPairBtn: TextView? = null
    private var modeSwitchBtn: TextView? = null

    private var captureManager: ScreenCaptureManager? = null
    private var autoController: AutoTranslationController? = null
    private val ocrEngine = OcrEngine()
    private lateinit var translationRepo: TranslationRepository

    private var isAutoRunning = false
    private var isQuickPanelExpanded = false
    private var isOverlayAdded = false
    private var lastAppliedFunctionalSettings: OverlaySettings? = null

    override fun onCreate() {
        super.onCreate()
        OverlaySettingsRepository.init(this)
        // Bug #7 fix: use shared singleton TranslationRepository across app and overlay service
        translationRepo = TranslationRepository.getInstance(this)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        scope.launch {
            OverlaySettingsRepository.settings.collectLatest { settings ->
                // Глобальный запрет сети: ни один путь в коде не сможет уйти в интернет,
                // пока включён приватный режим.
                OfflinePrivacyGuard.setNetworkForbidden(settings.offlineOnlyMode)
                overlayView?.updateSettings(settings)
                updateControlText()

                // Bug #2 fix: only invalidate screen lock & trigger re-OCR when functional OCR/translation
                // parameters change, NOT when user moves visual sliders (fontScale, alpha, cornerRadius, theme)
                val prev = lastAppliedFunctionalSettings
                val functionalChanged = prev == null ||
                    prev.sourceLang != settings.sourceLang ||
                    prev.targetLang != settings.targetLang ||
                    prev.offlineOnlyMode != settings.offlineOnlyMode ||
                    prev.skipHeadersAndTitles != settings.skipHeadersAndTitles ||
                    prev.skipAuthorsAndMeta != settings.skipAuthorsAndMeta ||
                    prev.translationMode != settings.translationMode
                lastAppliedFunctionalSettings = settings

                if (functionalChanged && prev != null) {
                    autoController?.invalidateSignature()
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Bug #6 fix: dynamically resize VirtualDisplay & ImageReader on screen rotation
        // and clamp floating button inside new screen boundaries
        captureManager?.updateDisplayMetricsIfNeeded(this)
        overlayView?.clear()
        autoController?.invalidateSignature()
        clampBubbleToScreenBounds()
    }

    private fun getScreenDimensions(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            Pair(b.width().coerceAtLeast(360), b.height().coerceAtLeast(360))
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Pair(dm.widthPixels.coerceAtLeast(360), dm.heightPixels.coerceAtLeast(360))
        }
    }

    private fun clampBubbleToScreenBounds() {
        val root = controlRootLayout ?: return
        val params = bubbleLayoutParams ?: return
        val (screenW, screenH) = getScreenDimensions()
        val bw = root.width.coerceAtLeast((110 * resources.displayMetrics.density).toInt())
        val bh = root.height.coerceAtLeast((48 * resources.displayMetrics.density).toInt())
        val maxX = (screenW - bw).coerceAtLeast(0)
        val maxY = (screenH - bh).coerceAtLeast(0)
        val clampedX = params.x.coerceIn(0, maxX)
        val clampedY = params.y.coerceIn(0, maxY)
        if (clampedX != params.x || clampedY != params.y) {
            params.x = clampedX
            params.y = clampedY
            runCatching { wm.updateViewLayout(root, params) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SERVICE) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Android 12+ (API 31): сервис, запущенный через startForegroundService(), ОБЯЗАН
        // вызвать startForeground() в течение 5 секунд — даже если он сразу же завершается.
        // Раньше ветки ошибок уходили в stopSelf() без startForeground(), и система
        // завершала процесс с ForegroundServiceDidNotStartInTimeException.
        try {
            startForegroundNotif()
        } catch (e: Exception) {
            OverlaySettingsRepository.recordError(
                "Не удалось запустить foreground-сервис: ${e.javaClass.simpleName}"
            )
            stopSelf()
            return START_NOT_STICKY
        }

        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_DATA_INTENT)
        }

        if (code != Activity.RESULT_OK || data == null) {
            OverlaySettingsRepository.recordError(
                "Захват экрана не был подтвержден (код $code). Повторите запуск."
            )
            stopSelf()
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            OverlaySettingsRepository.recordError(
                "Отсутствует разрешение «Поверх других окон» (SYSTEM_ALERT_WINDOW)."
            )
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            if (!isOverlayAdded) {
                setupOverlayViews()
                isOverlayAdded = true
            }

            val renderView = overlayView
            if (renderView == null) {
                OverlaySettingsRepository.recordError("Не удалось создать слой оверлея.")
                stopSelf()
                return START_NOT_STICKY
            }

            if (captureManager == null) {
                val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val projection = mpManager.getMediaProjection(code, data)
                if (projection == null) {
                    OverlaySettingsRepository.recordError("Не удалось получить токен MediaProjection.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                captureManager = ScreenCaptureManager(this, projection) {
                    scope.launch(Dispatchers.Main) {
                        stopSelf()
                    }
                }
                autoController = AutoTranslationController(
                    ocrEngine = ocrEngine,
                    translationRepo = translationRepo,
                    overlayView = renderView,
                    capturePassiveNewFrame = {
                        // Mark whether overlay is currently visible so passive frame checks never overwrite clean cache
                        captureManager?.isOverlayCurrentlyHidden = !renderView.hasActiveTranslations()
                        captureManager?.acquireNewFrameOnly(allowCacheUpdate = false)
                    },
                    captureCleanFrame = {
                        captureManager?.updateDisplayMetricsIfNeeded(this@FloatingOverlayService)
                        captureFrameSafelyWithTemporaryHide(
                            renderView = renderView,
                            controlView = controlRootLayout,
                            delayMs = 50L,
                            onHiddenStateChanged = { hidden ->
                                captureManager?.isOverlayCurrentlyHidden = hidden
                            },
                            acquireBitmap = {
                                captureManager?.captureCurrentFrame()
                            }
                        )
                    },
                    onDrainOverlayFrames = {
                        captureManager?.isOverlayCurrentlyHidden = !renderView.hasActiveTranslations()
                        captureManager?.drainPendingFrames()
                    },
                    getBubbleRectOnScreen = {
                        val root = controlRootLayout ?: return@AutoTranslationController null
                        val loc = IntArray(2)
                        root.getLocationOnScreen(loc)
                        Rect(loc[0], loc[1], loc[0] + root.width, loc[1] + root.height)
                    }
                )
            }

            OverlaySettingsRepository.updateDiagnostics {
                it.copy(
                    isServiceRunning = true,
                    isAutoCapturing = false,
                    lastStatusMessage = "Переводчик готов (v1.5.6 — QA-защита и приватность)",
                    lastErrorLog = null
                )
            }
        } catch (e: Exception) {
            OverlaySettingsRepository.recordError(
                "Ошибка старта сервиса: ${e.javaClass.simpleName}: ${e.localizedMessage}"
            )
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun setupOverlayViews() {
        val overlayParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val renderView = OverlayRenderView(this).apply {
            updateSettings(OverlaySettingsRepository.settings.value)
        }
        overlayView = renderView
        wm.addView(renderView, overlayParams)

        setupFloatingController()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupFloatingController() {
        val density = resources.displayMetrics.density
        val padSm = (10 * density).toInt()
        val padMd = (14 * density).toInt()

        val bubbleParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * density).toInt()
            y = (280 * density).toInt()
        }
        bubbleLayoutParams = bubbleParams

        val root = object : LinearLayout(this) {
            override fun onTouchEvent(event: MotionEvent?): Boolean {
                if (event?.action == MotionEvent.ACTION_OUTSIDE) {
                    autoController?.notifyUserTouchedScreen()
                }
                return super.onTouchEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_OUTSIDE) {
                    autoController?.notifyUserTouchedScreen()
                }
                false
            }
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val logoIconView = ImageView(this).apply {
            setImageResource(R.drawable.ic_app_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val sizePx = (38 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                marginEnd = (6 * density).toInt()
            }
        }

        val mainBtn = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(padMd, padSm, padMd, padSm)
            background = createRoundedDrawable(Color.parseColor("#F2000000"), 14f * density, Color.WHITE)
        }
        mainBubbleBtn = mainBtn

        val gearBtn = TextView(this).apply {
            text = "⚙"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(padSm, padSm, padSm, padSm)
            background = createRoundedDrawable(Color.parseColor("#F2000000"), 14f * density, Color.WHITE)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            ).apply {
                marginStart = (6 * density).toInt()
            }
            layoutParams = lp
            setOnClickListener {
                isQuickPanelExpanded = !isQuickPanelExpanded
                quickPanelLayout?.visibility = if (isQuickPanelExpanded) View.VISIBLE else View.GONE
                root.post { clampBubbleToScreenBounds() }
            }
        }

        topRow.addView(logoIconView)
        topRow.addView(mainBtn)
        topRow.addView(gearBtn)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(padSm, padSm, padSm, padSm)
            background = createRoundedDrawable(Color.parseColor("#F5000000"), 14f * density, Color.WHITE)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (6 * density).toInt()
            }
            layoutParams = lp
        }
        quickPanelLayout = panel

        val refreshNowBtn = createQuickActionBtn(">_ Перевести экран сейчас", Color.WHITE, density, textColor = Color.BLACK) {
            autoController?.translateOnce(scope)
        }

        val langBtn = createQuickActionBtn("Язык: EN <-> RU", Color.parseColor("#FF0A0A0A"), density) {
            OverlaySettingsRepository.swapLanguages()
            if (isAutoRunning) {
                autoController?.translateOnce(scope)
            }
        }
        langPairBtn = langBtn

        val nextTargetBtn = createQuickActionBtn("Сменить язык перевода ▸", Color.parseColor("#FF0A0A0A"), density) {
            OverlaySettingsRepository.cycleTargetLanguage()
            if (isAutoRunning) {
                autoController?.translateOnce(scope)
            }
        }

        val modeBtn = createQuickActionBtn("Режим: АВТО", Color.parseColor("#FF0A0A0A"), density) {
            val current = OverlaySettingsRepository.settings.value.translationMode
            val next = if (current == TranslationMode.AUTO_REALTIME) {
                TranslationMode.SINGLE_TAP
            } else {
                TranslationMode.AUTO_REALTIME
            }
            if (next == TranslationMode.SINGLE_TAP && isAutoRunning) {
                isAutoRunning = false
                autoController?.stopAutoMode()
            }
            OverlaySettingsRepository.updateSettings { it.copy(translationMode = next) }
        }
        modeSwitchBtn = modeBtn

        val clearBtn = createQuickActionBtn("Показать оригинал", Color.parseColor("#FF0A0A0A"), density) {
            overlayView?.clear()
        }

        val stopBtn = createQuickActionBtn("[✕] Закрыть переводчик", Color.parseColor("#FF0A0A0A"), density) {
            stopSelf()
        }

        panel.addView(refreshNowBtn)
        panel.addView(langBtn)
        panel.addView(nextTargetBtn)
        panel.addView(modeBtn)
        panel.addView(clearBtn)
        panel.addView(stopBtn)

        root.addView(topRow)
        root.addView(panel)
        controlRootLayout = root

        var initX = 0
        var initY = 0
        var tx = 0f
        var ty = 0f
        var click = false

        mainBtn.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_OUTSIDE -> {
                    autoController?.notifyUserTouchedScreen()
                    false
                }
                MotionEvent.ACTION_DOWN -> {
                    initX = bubbleParams.x
                    initY = bubbleParams.y
                    tx = ev.rawX
                    ty = ev.rawY
                    click = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - tx).toInt()
                    val dy = (ev.rawY - ty).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        click = false
                        // Bug #6 fix: clamp dragged coordinates inside current visible screen bounds
                        val (screenW, screenH) = getScreenDimensions()
                        val bw = root.width.coerceAtLeast((110 * density).toInt())
                        val bh = root.height.coerceAtLeast((48 * density).toInt())
                        val maxX = (screenW - bw).coerceAtLeast(0)
                        val maxY = (screenH - bh).coerceAtLeast(0)
                        bubbleParams.x = (initX + dx).coerceIn(0, maxX)
                        bubbleParams.y = (initY + dy).coerceIn(0, maxY)
                        runCatching { wm.updateViewLayout(root, bubbleParams) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (click) onPrimaryBubbleTap()
                    true
                }
                else -> false
            }
        }

        updateControlText()
        wm.addView(root, bubbleParams)
    }

    private fun createQuickActionBtn(
        label: String,
        bgColor: Int,
        density: Float,
        textColor: Int = Color.WHITE,
        onClick: () -> Unit
    ): TextView {
        val padH = (12 * density).toInt()
        val padV = (8 * density).toInt()
        return TextView(this).apply {
            text = label
            setTextColor(textColor)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            background = createRoundedDrawable(bgColor, 8f * density, Color.WHITE)
            setPadding(padH, padV, padH, padV)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (5 * density).toInt()
            }
            layoutParams = lp
            setOnClickListener { onClick() }
        }
    }

    private fun onPrimaryBubbleTap() {
        val settings = OverlaySettingsRepository.settings.value
        if (settings.translationMode == TranslationMode.SINGLE_TAP) {
            if (overlayView?.hasActiveTranslations() == true) {
                overlayView?.clear()
            } else {
                autoController?.translateOnce(scope)
            }
        } else {
            isAutoRunning = !isAutoRunning
            if (isAutoRunning) {
                autoController?.startAutoMode(scope)
            } else {
                autoController?.stopAutoMode()
                overlayView?.clear()
            }
            OverlaySettingsRepository.updateDiagnostics {
                it.copy(
                    isAutoCapturing = isAutoRunning,
                    lastStatusMessage = if (isAutoRunning) "Перевод активен (v1.5.6)" else "Перевод выключен"
                )
            }
            updateControlText()
        }
    }

    private fun updateControlText() {
        val density = resources.displayMetrics.density
        val settings = OverlaySettingsRepository.settings.value
        val src = SupportedLanguages.byCode(settings.sourceLang).shortCode
        val tgt = SupportedLanguages.byCode(settings.targetLang).shortCode

        mainBubbleBtn?.let { btn ->
            if (settings.translationMode == TranslationMode.SINGLE_TAP) {
                btn.text = ">_ ПЕРЕВЕСТИ\n$src → $tgt"
                btn.setTextColor(Color.WHITE)
                btn.background = createRoundedDrawable(
                    Color.parseColor("#F2000000"),
                    14f * density,
                    Color.WHITE
                )
            } else if (isAutoRunning) {
                btn.text = ">_ АВТО: ВКЛ\n$src → $tgt"
                btn.setTextColor(Color.BLACK)
                btn.background = createRoundedDrawable(
                    Color.WHITE,
                    14f * density,
                    Color.WHITE
                )
            } else {
                btn.text = "АВТО: ВЫКЛ\n$src → $tgt"
                btn.setTextColor(Color.WHITE)
                btn.background = createRoundedDrawable(
                    Color.parseColor("#F2000000"),
                    14f * density,
                    Color.WHITE
                )
            }
        }

        langPairBtn?.text = "Язык: $src <-> $tgt"
        modeSwitchBtn?.text = "Режим: ${settings.translationMode.shortBadge}"
    }

    private fun createRoundedDrawable(fillColor: Int, radiusPx: Float, strokeColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fillColor)
            setStroke(2, strokeColor)
        }
    }

    private fun startForegroundNotif() {
        val chId = "screen_translator_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                chId,
                "Экранный переводчик",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingOverlayService::class.java).apply { action = ACTION_STOP_SERVICE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val logoBitmap = runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.ic_app_logo)
        }.getOrNull()

        val notif = NotificationCompat.Builder(this, chId)
            .setContentTitle("ScreenTranslator v1.5.6 активен")
            .setContentText("Прямая замена текста в приложениях и браузере")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setLargeIcon(logoBitmap)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Остановить", stopIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(101, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(101, notif)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Уведомление foreground-сервиса было ongoing: без stopForeground() оно «залипало»
        // в шторке после остановки переводчика.
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        // Настройки пишутся с задержкой (debounce) — перед уходом сохраняем сразу,
        // иначе последнее изменение может потеряться при убийстве процесса.
        OverlaySettingsRepository.persistNow()
        autoController?.stopAutoMode()
        captureManager?.release()
        captureManager = null
        ocrEngine.close()
        overlayView?.let { runCatching { wm.removeView(it) } }
        controlRootLayout?.let { runCatching { wm.removeView(it) } }
        overlayView = null
        controlRootLayout = null
        bubbleLayoutParams = null
        isOverlayAdded = false
        OverlaySettingsRepository.updateDiagnostics {
            it.copy(
                isServiceRunning = false,
                isAutoCapturing = false,
                lastStatusMessage = "Сервис остановлен"
            )
        }
        scope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
