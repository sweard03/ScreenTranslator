package com.example.core.settings

import android.content.Context
import android.content.SharedPreferences
import com.example.core.model.OverlaySettings
import com.example.core.model.OverlayThemePreset
import com.example.core.model.ServiceDiagnosticsState
import com.example.core.model.SupportedLanguages
import com.example.core.model.TranslationMode
import com.example.core.translation.OfflinePrivacyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

object OverlaySettingsRepository {
    private const val PREFS_NAME = "screen_translator_settings"
    private const val PREFS_V15_MIGRATED = "migrated_v15_bright_large"
    private const val PERSIST_DEBOUNCE_MS = 400L
    private var prefs: SharedPreferences? = null

    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var persistJob: Job? = null

    private val _settings = MutableStateFlow(OverlaySettings())
    val settings: StateFlow<OverlaySettings> = _settings.asStateFlow()

    private val _diagnostics = MutableStateFlow(ServiceDiagnosticsState())
    val diagnostics: StateFlow<ServiceDiagnosticsState> = _diagnostics.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp

        val migrated = sp.getBoolean(PREFS_V15_MIGRATED, false)
        val savedFontScale = sp.getFloat("fontScale", 1.22f)
        val savedInterval = sp.getLong("scanIntervalMs", 1800L)

        val effectiveFontScale = if (!migrated && savedFontScale <= 1.05f) 1.22f else savedFontScale.coerceIn(0.85f, 1.8f)
        val effectiveInterval = if (!migrated && savedInterval < 1500L) 1800L else savedInterval.coerceIn(1000L, 4000L)

        if (!migrated) {
            sp.edit()
                .putBoolean(PREFS_V15_MIGRATED, true)
                .putFloat("fontScale", effectiveFontScale)
                .putLong("scanIntervalMs", effectiveInterval)
                .apply()
        }

        _settings.value = OverlaySettings(
            sourceLang = sp.getString("sourceLang", "en") ?: "en",
            targetLang = sp.getString("targetLang", "ru") ?: "ru",
            translationMode = runCatching {
                TranslationMode.valueOf(
                    sp.getString("translationMode", TranslationMode.AUTO_REALTIME.name)
                        ?: TranslationMode.AUTO_REALTIME.name
                )
            }.getOrDefault(TranslationMode.AUTO_REALTIME),
            // Дефолт для НОВЫХ установок — приватный режим. Для уже установленных приложений
            // ключ присутствует в prefs, поэтому их выбор не меняется.
            offlineOnlyMode = sp.getBoolean("offlineOnlyMode", true),
            networkConsentAccepted = sp.getBoolean("networkConsentAccepted", false),
            seamlessMatchOriginal = sp.getBoolean("seamlessMatchOriginal", true),
            skipHeadersAndTitles = sp.getBoolean("skipHeadersAndTitles", true),
            skipAuthorsAndMeta = sp.getBoolean("skipAuthorsAndMeta", true),
            themePreset = OverlayThemePreset.fromId(sp.getString("themePreset", "graphite") ?: "graphite"),
            backgroundAlpha = sp.getFloat("backgroundAlpha", 1.0f).coerceIn(0.75f, 1.0f),
            fontScale = effectiveFontScale,
            cornerRadiusDp = sp.getFloat("cornerRadiusDp", 2f).coerceIn(0f, 16f),
            scanIntervalMs = effectiveInterval,
            hideOnScroll = sp.getBoolean("hideOnScroll", true),
            saveToHistory = sp.getBoolean("saveToHistory", true)
        )

        // Запрет сети ставится здесь, а не только в сервисе оверлея: перевод может
        // выполняться и без запущенного сервиса (например, в песочнице).
        OfflinePrivacyGuard.setNetworkForbidden(_settings.value.offlineOnlyMode)
    }

    fun updateSettings(transform: (OverlaySettings) -> OverlaySettings) {
        // Раньше saveToPrefs вызывался ВНУТРИ лямбды MutableStateFlow.update.
        // update использует CAS-цикл и при конкурентной записи перезапускает лямбду —
        // то есть запись на диск могла выполниться несколько раз за одно изменение.
        val updated = _settings.updateAndGet(transform)
        // Запрет сети синхронизируется с настройкой в единственном месте.
        OfflinePrivacyGuard.setNetworkForbidden(updated.offlineOnlyMode)
        schedulePersist()
    }

    /**
     * Отложенная запись в SharedPreferences. Перетаскивание слайдера шлёт десятки
     * обновлений в секунду — писать на диск на каждый кадр не нужно.
     */
    private fun schedulePersist() {
        persistJob?.cancel()
        persistJob = persistScope.launch {
            delay(PERSIST_DEBOUNCE_MS)
            saveToPrefs(_settings.value)
        }
    }

    /** Немедленная запись — когда процесс может быть убит сразу после изменения. */
    fun persistNow() {
        persistJob?.cancel()
        persistJob = null
        saveToPrefs(_settings.value)
    }

    fun swapLanguages() {
        updateSettings { s ->
            val targetObj = SupportedLanguages.byCode(s.targetLang)
            if (targetObj.supportsSourceOcr) {
                s.copy(sourceLang = s.targetLang, targetLang = s.sourceLang)
            } else {
                // If current target does not support direct screen OCR (e.g. Arabic), cycle to next supported source
                val srcList = SupportedLanguages.SOURCE_LANGUAGES
                val idx = srcList.indexOfFirst { it.code == s.sourceLang }
                val nextSrc = srcList[(idx + 1) % srcList.size]
                s.copy(sourceLang = nextSrc.code)
            }
        }
    }

    fun cycleSourceLanguage() {
        val srcList = SupportedLanguages.SOURCE_LANGUAGES
        updateSettings { s ->
            val idx = srcList.indexOfFirst { it.code == s.sourceLang }.coerceAtLeast(0)
            val next = srcList[(idx + 1) % srcList.size]
            val newTarget = if (next.code == s.targetLang) s.sourceLang else s.targetLang
            s.copy(sourceLang = next.code, targetLang = newTarget)
        }
    }

    fun cycleTargetLanguage() {
        val all = SupportedLanguages.TARGET_LANGUAGES
        updateSettings { s ->
            val idx = all.indexOfFirst { it.code == s.targetLang }.coerceAtLeast(0)
            val next = all[(idx + 1) % all.size]
            val newSource = if (next.code == s.sourceLang) {
                if (SupportedLanguages.byCode(s.targetLang).supportsSourceOcr) s.targetLang else "en"
            } else {
                s.sourceLang
            }
            s.copy(sourceLang = newSource, targetLang = next.code)
        }
    }

    fun updateDiagnostics(transform: (ServiceDiagnosticsState) -> ServiceDiagnosticsState) {
        _diagnostics.update(transform)
    }

    fun recordError(message: String) {
        _diagnostics.update {
            it.copy(
                lastStatusMessage = "Внимание: проверьте диагностику",
                lastErrorLog = message
            )
        }
    }

    fun clearError() {
        _diagnostics.update { it.copy(lastErrorLog = null) }
    }

    private fun saveToPrefs(s: OverlaySettings) {
        prefs?.edit()?.apply {
            putString("sourceLang", s.sourceLang)
            putString("targetLang", s.targetLang)
            putString("translationMode", s.translationMode.name)
            putBoolean("offlineOnlyMode", s.offlineOnlyMode)
            putBoolean("networkConsentAccepted", s.networkConsentAccepted)
            putBoolean("seamlessMatchOriginal", s.seamlessMatchOriginal)
            putBoolean("skipHeadersAndTitles", s.skipHeadersAndTitles)
            putBoolean("skipAuthorsAndMeta", s.skipAuthorsAndMeta)
            putString("themePreset", s.themePreset.id)
            putFloat("backgroundAlpha", s.backgroundAlpha)
            putFloat("fontScale", s.fontScale)
            putFloat("cornerRadiusDp", s.cornerRadiusDp)
            putLong("scanIntervalMs", s.scanIntervalMs)
            putBoolean("hideOnScroll", s.hideOnScroll)
            putBoolean("saveToHistory", s.saveToHistory)
            apply()
        }
    }
}
