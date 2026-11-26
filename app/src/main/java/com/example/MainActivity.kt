package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.settings.OverlaySettingsRepository
import com.example.service.FloatingOverlayService
import com.example.ui.DashboardScreen
import com.example.ui.HistoryScreen
import com.example.ui.SandboxScreen
import com.example.ui.ScreenTranslatorViewModel
import com.example.ui.StyleSettingsScreen
import com.example.ui.components.TerminalBottomNavigationBar
import com.example.ui.theme.ScreenTranslatorTheme

class MainActivity : ComponentActivity() {
    private val viewModel: ScreenTranslatorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // FLAG_SECURE: история переводов содержит распознанный текст чужих экранов
        // (переписки, почта, банкинг). Без этого флага её снимают скриншотами и
        // MediaProjection-приложениями.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        OverlaySettingsRepository.init(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
        )

        setContent {
            ScreenTranslatorTheme {
                ScreenTranslatorApp(
                    viewModel = viewModel,
                    onMoveTaskToBack = { moveTaskToBack(true) }
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Настройки пишутся с задержкой (debounce) — перед уходом с activity сохраняем сразу.
        OverlaySettingsRepository.persistNow()
    }
}

@Composable
fun ScreenTranslatorApp(
    viewModel: ScreenTranslatorViewModel,
    onMoveTaskToBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val sandboxState by viewModel.sandboxState.collectAsStateWithLifecycle()
    val historyItems by viewModel.filteredHistory.collectAsStateWithLifecycle()
    val totalHistoryCount by viewModel.totalHistoryCount.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val onlyFavorites by viewModel.onlyFavorites.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableIntStateOf(0) }

    var hasOverlayPermission by remember {
        mutableStateOf(Settings.canDrawOverlays(context))
    }
    var hasNotificationPermission by remember {
        mutableStateOf(checkNotificationPermission(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
                hasNotificationPermission = checkNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(context, FloatingOverlayService::class.java).apply {
                putExtra(FloatingOverlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(FloatingOverlayService.EXTRA_DATA_INTENT, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
            onMoveTaskToBack()
        } else {
            OverlaySettingsRepository.recordError(
                "Разрешение на запись/захват экрана не было предоставлено."
            )
        }
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        hasOverlayPermission = Settings.canDrawOverlays(context)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    val requestOverlayFlow = {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            overlayPermissionLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(
                context,
                "Откройте Настройки -> Приложения -> Поверх других окон",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val requestStartTranslator = {
        hasOverlayPermission = Settings.canDrawOverlays(context)
        if (!hasOverlayPermission) {
            Toast.makeText(
                context,
                "Сначала включите разрешение «Поверх других окон»",
                Toast.LENGTH_LONG
            ).show()
            requestOverlayFlow()
        } else {
            try {
                val mpManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                mediaProjectionLauncher.launch(mpManager.createScreenCaptureIntent())
            } catch (e: Exception) {
                OverlaySettingsRepository.recordError(
                    "Не удалось открыть системное окно MediaProjection: ${e.localizedMessage}"
                )
            }
        }
    }

    val requestStopTranslator = {
        val stopIntent = Intent(context, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_STOP_SERVICE
        }
        context.stopService(stopIntent)
        OverlaySettingsRepository.updateDiagnostics {
            it.copy(
                isServiceRunning = false,
                isAutoCapturing = false,
                lastStatusMessage = "Сервис остановлен пользователем"
            )
        }
    }

    if (currentTab != 0) {
        BackHandler {
            currentTab = 0
        }
    }

    // PR-01: явное согласие на передачу текста экрана внешнему переводчику.
    // Раньше приложение отправляло распознанный текст в translate.googleapis.com
    // сразу после первого запуска, без какого-либо согласия пользователя.
    if (!settings.networkConsentAccepted) {
        AlertDialog(
            onDismissRequest = { /* Выбор обязателен: без согласия работаем в приватном режиме */ },
            title = { Text("Текст экрана и приватность") },
            text = {
                Text(
                    "Приложение распознаёт текст на экране и переводит его.\n\n" +
                        "Приватный режим: перевод целиком на устройстве, текст экрана " +
                        "никуда не отправляется.\n\n" +
                        "Онлайн-режим: распознанный текст — включая содержимое переписок, " +
                        "почты и других приложений — отправляется в сервис перевода Google."
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateSettings {
                        it.copy(networkConsentAccepted = true, offlineOnlyMode = false)
                    }
                }) { Text("Разрешить онлайн-перевод") }
            },
            dismissButton = {
                Button(onClick = {
                    viewModel.updateSettings {
                        it.copy(networkConsentAccepted = true, offlineOnlyMode = true)
                    }
                }) { Text("Оставить приватный режим") }
            }
        )
    }

    Scaffold(
        containerColor = Color.Black,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            TerminalBottomNavigationBar(
                currentTab = currentTab,
                onSelectTab = { currentTab = it }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(innerPadding)
        ) {
            when (currentTab) {
                0 -> DashboardScreen(
                    settings = settings,
                    diagnostics = diagnostics,
                    hasOverlayPermission = hasOverlayPermission,
                    hasNotificationPermission = hasNotificationPermission,
                    onRequestOverlayPermission = requestOverlayFlow,
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onStartTranslatorService = requestStartTranslator,
                    onStopTranslatorService = requestStopTranslator,
                    onSwapLanguages = { viewModel.swapLanguages() },
                    onSelectSourceLang = { code ->
                        viewModel.updateSettings { it.copy(sourceLang = code) }
                    },
                    onSelectTargetLang = { code ->
                        viewModel.updateSettings { it.copy(targetLang = code) }
                    },
                    onSelectTranslationMode = { mode ->
                        viewModel.updateSettings { it.copy(translationMode = mode) }
                    },
                    onToggleOfflineOnlyMode = {
                        viewModel.updateSettings { it.copy(offlineOnlyMode = !it.offlineOnlyMode) }
                    },
                    onDismissError = { OverlaySettingsRepository.clearError() },
                    onOpenSandboxTab = { currentTab = 2 }
                )

                1 -> StyleSettingsScreen(
                    settings = settings,
                    onUpdateSettings = { transform -> viewModel.updateSettings(transform) }
                )

                2 -> SandboxScreen(
                    sandboxState = sandboxState,
                    scenarios = viewModel.demoScenarios,
                    settings = settings,
                    onSelectScenario = { idx -> viewModel.selectDemoScenario(idx) },
                    onPickBitmap = { bmp -> viewModel.setCustomSandboxBitmap(bmp) },
                    onTranslateNow = { viewModel.translateCurrentSandbox() },
                    onToggleOverlay = { viewModel.toggleSandboxOverlayVisibility() }
                )

                3 -> HistoryScreen(
                    items = historyItems,
                    searchQuery = searchQuery,
                    onlyFavorites = onlyFavorites,
                    totalCount = totalHistoryCount,
                    onSearchQueryChange = { q -> viewModel.setSearchQuery(q) },
                    onToggleOnlyFavorites = { viewModel.toggleOnlyFavorites() },
                    onToggleFavoriteItem = { item -> viewModel.toggleFavoriteItem(item) },
                    onDeleteItem = { id -> viewModel.deleteHistoryItem(id) },
                    onClearAll = { viewModel.clearAllHistory() }
                )
            }
        }
    }
}

private fun checkNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}
