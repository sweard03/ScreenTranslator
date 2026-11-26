package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.OverlaySettings
import com.example.core.model.RecognizedBlock
import com.example.core.model.ServiceDiagnosticsState
import com.example.core.model.TranslatedBlock
import com.example.core.ocr.OcrEngine
import com.example.core.settings.OverlaySettingsRepository
import com.example.core.translation.TranslationRepository
import com.example.data.local.AppDatabase
import com.example.data.local.HistoryRepository
import com.example.data.local.TranslationHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DemoScenario(
    val id: String,
    val titleRu: String,
    val blocks: List<RecognizedBlock>,
    val bgTopHex: Int,
    val bgBottomHex: Int,
    val cardHex: Int,
    val accentHex: Int
)

data class SandboxUiState(
    val selectedScenarioIndex: Int = 0,
    val customBitmap: Bitmap? = null,
    val isTranslating: Boolean = false,
    val showTranslatedOverlay: Boolean = false,
    val recognizedBlocks: List<RecognizedBlock> = emptyList(),
    val translatedBlocks: List<TranslatedBlock> = emptyList(),
    val statusMessage: String = "Выберите пример текста или загрузите скриншот из галереи"
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class ScreenTranslatorViewModel(application: Application) : AndroidViewModel(application) {
    private val historyRepository: HistoryRepository
    private val translationRepository: TranslationRepository
    private val ocrEngine = OcrEngine()

    val settings: StateFlow<OverlaySettings> = OverlaySettingsRepository.settings
    val diagnostics: StateFlow<ServiceDiagnosticsState> = OverlaySettingsRepository.diagnostics

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _onlyFavorites = MutableStateFlow(false)
    val onlyFavorites: StateFlow<Boolean> = _onlyFavorites.asStateFlow()

    val filteredHistory: StateFlow<List<TranslationHistoryEntity>>

    /** Общее число записей в истории — не то же самое, что число отфильтрованных строк. */
    val totalHistoryCount: StateFlow<Int>

    val demoScenarios = listOf(
        DemoScenario(
            id = "reddit_feed",
            titleRu = "Лента Reddit",
            blocks = listOf(
                RecognizedBlock(
                    text = "r/AskReddit • Posted by u/CognitiveExplorer • 4h ago",
                    boundingBox = Rect(48, 30, 752, 65),
                    sampledBgColor = 0xFF0E1113.toInt(),
                    sampledTextColor = 0xFF8E959B.toInt(),
                    estimatedTextSizePx = 22f,
                    lineCount = 1,
                    isBold = false,
                    isHeaderBlock = false,
                    isAuthorOrMetaBlock = true
                ),
                RecognizedBlock(
                    text = "What is a subtle sign that someone is genuinely intelligent?",
                    boundingBox = Rect(48, 75, 752, 160),
                    sampledBgColor = 0xFF0E1113.toInt(),
                    sampledTextColor = 0xFFF2F4F5.toInt(),
                    estimatedTextSizePx = 40f,
                    lineCount = 2,
                    isBold = true,
                    isHeaderBlock = true,
                    isAuthorOrMetaBlock = false
                ),
                RecognizedBlock(
                    text = "u/NordicScholar_99 • 3h ago",
                    boundingBox = Rect(48, 175, 752, 205),
                    sampledBgColor = 0xFF0E1113.toInt(),
                    sampledTextColor = 0xFF8E959B.toInt(),
                    estimatedTextSizePx = 22f,
                    lineCount = 1,
                    isBold = true,
                    isHeaderBlock = false,
                    isAuthorOrMetaBlock = true
                ),
                RecognizedBlock(
                    text = "They can explain complex ideas in simple terms without making you feel stupid, and they readily admit when they don't know something.",
                    boundingBox = Rect(48, 215, 752, 330),
                    sampledBgColor = 0xFF0E1113.toInt(),
                    sampledTextColor = 0xFFFFFFFF.toInt(),
                    estimatedTextSizePx = 32f,
                    lineCount = 3,
                    isBold = false,
                    isHeaderBlock = false,
                    isAuthorOrMetaBlock = false
                ),
                RecognizedBlock(
                    text = "u/QuietObserver • 2h ago",
                    boundingBox = Rect(48, 345, 752, 375),
                    sampledBgColor = 0xFF0E1113.toInt(),
                    sampledTextColor = 0xFF8E959B.toInt(),
                    estimatedTextSizePx = 22f,
                    lineCount = 1,
                    isBold = true,
                    isHeaderBlock = false,
                    isAuthorOrMetaBlock = true
                ),
                RecognizedBlock(
                    text = "Asking thoughtful follow-up questions instead of just waiting for their turn to speak.",
                    boundingBox = Rect(48, 385, 752, 465),
                    sampledBgColor = 0xFF0E1113.toInt(),
                    sampledTextColor = 0xFFFFFFFF.toInt(),
                    estimatedTextSizePx = 32f,
                    lineCount = 2,
                    isBold = false,
                    isHeaderBlock = false,
                    isAuthorOrMetaBlock = false
                )
            ),
            bgTopHex = 0xFF0E1113.toInt(),
            bgBottomHex = 0xFF0E1113.toInt(),
            cardHex = 0xFF0E1113.toInt(),
            accentHex = 0xFFFF4500.toInt()
        ),
        DemoScenario(
            id = "tech_news",
            titleRu = "Английская статья",
            blocks = listOf(
                RecognizedBlock(
                    text = "By Sarah Jenkins • Senior Tech Editor",
                    boundingBox = Rect(48, 35, 752, 70),
                    sampledBgColor = 0xFF111726.toInt(),
                    sampledTextColor = 0xFF94A3B8.toInt(),
                    estimatedTextSizePx = 22f,
                    lineCount = 1,
                    isBold = false,
                    isHeaderBlock = false,
                    isAuthorOrMetaBlock = true
                ),
                RecognizedBlock(
                    text = "Breaking News: Neural Interface Chip Achieves 99% Accuracy",
                    boundingBox = Rect(48, 80, 752, 165),
                    sampledBgColor = 0xFF111726.toInt(),
                    sampledTextColor = 0xFFF8FAFC.toInt(),
                    estimatedTextSizePx = 42f,
                    lineCount = 2,
                    isBold = true,
                    isHeaderBlock = true,
                    isAuthorOrMetaBlock = false
                ),
                RecognizedBlock(
                    text = "Researchers demonstrated real-time translation directly on mobile screens without latency.",
                    boundingBox = Rect(48, 185, 752, 305),
                    sampledBgColor = 0xFF111726.toInt(),
                    sampledTextColor = 0xFFFFFFFF.toInt(),
                    estimatedTextSizePx = 32f,
                    lineCount = 3,
                    isBold = false,
                    isHeaderBlock = false,
                    isAuthorOrMetaBlock = false
                ),
                RecognizedBlock(
                    text = "Tap the floating button to translate any application or web page.",
                    boundingBox = Rect(48, 330, 752, 420),
                    sampledBgColor = 0xFF111726.toInt(),
                    sampledTextColor = 0xFFFFFFFF.toInt(),
                    estimatedTextSizePx = 30f,
                    lineCount = 2,
                    isBold = false,
                    isHeaderBlock = false,
                    isAuthorOrMetaBlock = false
                )
            ),
            bgTopHex = 0xFF111726.toInt(),
            bgBottomHex = 0xFF111726.toInt(),
            cardHex = 0xFF111726.toInt(),
            accentHex = 0xFF4F46E5.toInt()
        ),
        DemoScenario(
            id = "ecommerce",
            titleRu = "Магазин / Карточка",
            blocks = listOf(
                RecognizedBlock(
                    text = "Wireless Noise-Canceling Studio Headphones Pro",
                    boundingBox = Rect(48, 65, 752, 165),
                    sampledBgColor = 0xFFF8FAFC.toInt(),
                    sampledTextColor = 0xFF0F172A.toInt(),
                    estimatedTextSizePx = 40f,
                    lineCount = 2,
                    isBold = true,
                    isHeaderBlock = true,
                    isAuthorOrMetaBlock = false
                ),
                RecognizedBlock(
                    text = "In Stock - Free express shipping worldwide within 48 hours.",
                    boundingBox = Rect(48, 195, 752, 295),
                    sampledBgColor = 0xFFF8FAFC.toInt(),
                    sampledTextColor = 0xFF050811.toInt(),
                    estimatedTextSizePx = 32f,
                    lineCount = 2,
                    isBold = false,
                    isHeaderBlock = false,
                    isAuthorOrMetaBlock = false
                )
            ),
            bgTopHex = 0xFFF8FAFC.toInt(),
            bgBottomHex = 0xFFF1F5F9.toInt(),
            cardHex = 0xFFF8FAFC.toInt(),
            accentHex = 0xFF0D9488.toInt()
        )
    )

    private val _sandboxState = MutableStateFlow(SandboxUiState())
    val sandboxState: StateFlow<SandboxUiState> = _sandboxState.asStateFlow()

    /** Текущая задача перевода песочницы — нужна для отмены устаревшей работы. */
    private var sandboxJob: Job? = null

    init {
        OverlaySettingsRepository.init(application)
        val db = AppDatabase.getInstance(application)
        historyRepository = HistoryRepository(db.historyDao())
        translationRepository = TranslationRepository.getInstance(application)

        // UX-02 Fix: Query the entire SQLite database for search and favorites instead of filtering a 250-item slice
        // Дебаунс: без него каждый введённый символ порождал новый SELECT ... LIKE '%q%' по всей таблице.
        filteredHistory = combine(
            _searchQuery.debounce(300),
            _onlyFavorites
        ) { query, favOnly ->
            Pair(query, favOnly)
        }.flatMapLatest { (query, favOnly) ->
            historyRepository.observeFiltered(query = query, onlyFavorites = favOnly)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        totalHistoryCount = historyRepository.totalCount
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

        viewModelScope.launch(Dispatchers.IO) {
            selectDemoScenario(0)
        }
    }

    fun updateSettings(transform: (OverlaySettings) -> OverlaySettings) {
        OverlaySettingsRepository.updateSettings(transform)
    }

    fun swapLanguages() {
        OverlaySettingsRepository.swapLanguages()
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleOnlyFavorites() {
        _onlyFavorites.value = !_onlyFavorites.value
    }

    fun toggleFavoriteItem(item: TranslationHistoryEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            historyRepository.toggleFavorite(item)
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            historyRepository.deleteItem(id)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            historyRepository.clearAll()
        }
    }

    fun selectDemoScenario(index: Int) {
        // Отменяем перевод предыдущего сценария, иначе он перезапишет состояние нового.
        sandboxJob?.cancel()
        sandboxJob = null
        val safeIdx = index.coerceIn(0, demoScenarios.lastIndex)
        val scenario = demoScenarios[safeIdx]
        _sandboxState.value = SandboxUiState(
            selectedScenarioIndex = safeIdx,
            customBitmap = null,
            isTranslating = false,
            showTranslatedOverlay = false,
            recognizedBlocks = scenario.blocks,
            translatedBlocks = emptyList(),
            statusMessage = "Пример «${scenario.titleRu}» готов: заголовки и авторы будут пропущены"
        )
    }

    fun setCustomSandboxBitmap(bitmap: Bitmap) {
        _sandboxState.value = _sandboxState.value.copy(
            customBitmap = bitmap,
            showTranslatedOverlay = false,
            recognizedBlocks = emptyList(),
            translatedBlocks = emptyList(),
            statusMessage = "Изображение загружено — выполняется анализ текста…"
        )
        translateCurrentSandbox()
    }

    fun toggleSandboxOverlayVisibility() {
        val current = _sandboxState.value
        if (current.translatedBlocks.isNotEmpty()) {
            _sandboxState.value = current.copy(
                showTranslatedOverlay = !current.showTranslatedOverlay
            )
        } else {
            translateCurrentSandbox()
        }
    }

    companion object {
        /**
         * UX-01 Fix: Evaluates skipHeadersAndTitles and skipAuthorsAndMeta independently
         * so toggling one filter never suppresses blocks belonging to the other category.
         */
        fun shouldSkipDemoBlock(
            block: RecognizedBlock,
            skipHeaders: Boolean,
            skipAuthors: Boolean
        ): Boolean {
            val skipAsHeader = skipHeaders && block.isHeaderBlock
            val skipAsAuthor = skipAuthors && block.isAuthorOrMetaBlock
            return skipAsHeader || skipAsAuthor
        }
    }

    fun translateCurrentSandbox() {
        // Отменяем предыдущий перевод. Раньше завершившийся старый job перезаписывал
        // recognizedBlocks/translatedBlocks снимком ДРУГОГО сценария, и на экране
        // показывался текст, не относящийся к выбранному примеру.
        sandboxJob?.cancel()
        val state = _sandboxState.value
        _sandboxState.value = state.copy(
            isTranslating = true,
            statusMessage = "Анализ текста (пропуск заголовков/авторов) и перевод…"
        )

        sandboxJob = viewModelScope.launch {
            val currentSettings = settings.value
            val customBmp = state.customBitmap
            val allBlocks: List<RecognizedBlock> = if (customBmp != null) {
                withContext(Dispatchers.Default) {
                    ocrEngine.recognizeScreen(customBmp)
                }
            } else {
                demoScenarios[state.selectedScenarioIndex].blocks
            }

            if (allBlocks.isEmpty()) {
                _sandboxState.value = _sandboxState.value.copy(
                    isTranslating = false,
                    showTranslatedOverlay = false,
                    statusMessage = "На изображении не удалось распознать текст для перевода"
                )
                return@launch
            }

            // UX-01 Fix: Apply skipHeadersAndTitles and skipAuthorsAndMeta independently per block category
            val translatedResult = allBlocks.map { block ->
                val shouldSkipBlock = shouldSkipDemoBlock(
                    block = block,
                    skipHeaders = currentSettings.skipHeadersAndTitles,
                    skipAuthors = currentSettings.skipAuthorsAndMeta
                )
                if (shouldSkipBlock) {
                    // Keep original text untouched for skipped headers or author names
                    TranslatedBlock(
                        original = block.text,
                        translated = block.text,
                        boundingBox = block.boundingBox,
                        lineBoxes = block.lineBoxes,
                        sampledBgColor = block.sampledBgColor,
                        sampledTextColor = block.sampledTextColor,
                        estimatedTextSizePx = block.estimatedTextSizePx,
                        lineCount = block.lineCount,
                        isBold = block.isBold
                    )
                } else {
                    val trans = translationRepository.translateText(
                        text = block.text,
                        sourceLang = currentSettings.sourceLang,
                        targetLang = currentSettings.targetLang,
                        saveToHistory = currentSettings.saveToHistory,
                        sourceType = if (customBmp != null) "Фото" else "Демо-экран",
                        offlineOnly = currentSettings.offlineOnlyMode
                    )
                    TranslatedBlock(
                        original = block.text,
                        translated = trans,
                        boundingBox = block.boundingBox,
                        lineBoxes = block.lineBoxes,
                        sampledBgColor = block.sampledBgColor,
                        sampledTextColor = block.sampledTextColor,
                        estimatedTextSizePx = block.estimatedTextSizePx,
                        lineCount = block.lineCount,
                        isBold = block.isBold
                    )
                }
            }

            val translatedCount = allBlocks.count { block ->
                !shouldSkipDemoBlock(
                    block = block,
                    skipHeaders = currentSettings.skipHeadersAndTitles,
                    skipAuthors = currentSettings.skipAuthorsAndMeta
                )
            }
            val skippedCount = allBlocks.size - translatedCount

            OverlaySettingsRepository.updateDiagnostics { diag ->
                diag.copy(
                    // framesCapturedCount НЕ трогаем: в песочнице кадр экрана не захватывался,
                    // счётчик показывал ложные данные.
                    blocksTranslatedCount = diag.blocksTranslatedCount + translatedCount,
                    lastStatusMessage = "Переведено: $translatedCount, пропущено заголовков/авторов: $skippedCount"
                )
            }

            // Проверяем отмену перед записью состояния: между последней точкой приостановки
            // и присваиванием нет suspension, и отменённый job мог бы записать устаревшие данные.
            coroutineContext.ensureActive()

            _sandboxState.value = _sandboxState.value.copy(
                isTranslating = false,
                showTranslatedOverlay = true,
                recognizedBlocks = allBlocks,
                translatedBlocks = translatedResult,
                statusMessage = "Переведено абзацев: $translatedCount • Пропущено заголовков и имен авторов: $skippedCount"
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        ocrEngine.close()
    }
}
