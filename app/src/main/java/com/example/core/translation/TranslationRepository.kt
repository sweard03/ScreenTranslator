package com.example.core.translation

import android.content.Context
import android.util.LruCache
import com.example.core.model.RecognizedBlock
import com.example.core.model.SupportedLanguages
import com.example.core.model.TranslatedBlock
import com.example.core.model.TranslationStatus
import com.example.core.settings.OverlaySettingsRepository
import com.example.data.local.AppDatabase
import com.example.data.local.HistoryRepository
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Результат одной попытки перевода. Ошибка — это данные, а не строка-маркер.
 */
sealed interface TranslationOutcome {
    data class Success(val text: String) : TranslationOutcome
    data class Failure(val status: TranslationStatus) : TranslationOutcome
}

class TranslationRepository(
    private val historyRepository: HistoryRepository? = null,
    private val customOfflineFallback: (suspend (String, String, String) -> String)? = null
) {
    companion object {
        /** Максимальный размер одного HTTP-запроса к переводчику. */
        private const val MAX_REQUEST_CHARS = 4000

        /** Сколько запросов к переводчику допустимо выполнять одновременно. */
        private const val MAX_PARALLEL_REQUESTS = 4

        @Volatile
        private var INSTANCE: TranslationRepository? = null

        /**
         * Shared singleton instance so FloatingOverlayService and ScreenTranslatorViewModel (Sandbox)
         * share the exact same translation cache, OkHttpClient pool, and offline ML Kit translator.
         */
        fun getInstance(context: Context): TranslationRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val db = AppDatabase.getInstance(context.applicationContext)
                    TranslationRepository(HistoryRepository(db.historyDao())).also {
                        INSTANCE = it
                    }
                }
            }
        }
    }

    val onlineHttpCallCount = AtomicInteger(0)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val translationCache = LruCache<String, String>(1200)

    private val offlineTranslatorMutex = Mutex()
    private var activeTranslatorPairKey: String? = null
    private var activeOfflineTranslator: Translator? = null

    /** Пары языков, для которых модель ML Kit уже скачана — чтобы не дёргать сеть на каждом блоке. */
    private val downloadedModelPairs = HashSet<String>()

    private val builtinDictionaryEnRu = mapOf(
        "what is a subtle sign that someone is genuinely intelligent?" to "Какой незаметный признак выдает по-настоящему умного человека?",
        "they can explain complex ideas in simple terms without making you feel stupid, and they readily admit when they don't know something." to "Они умеют объяснять сложные вещи простыми словами, не заставляя вас чувствовать себя глупо, и легко признают, когда чего-то не знают.",
        "asking thoughtful follow-up questions instead of just waiting for their turn to speak." to "Умение задавать вдумчивые уточняющие вопросы, а не просто ждать своей очереди высказаться.",
        "breaking news: neural interface chip achieves 99% accuracy" to "Срочные новости: нейроинтерфейсный чип достиг точности 99%",
        "researchers demonstrated real-time translation directly on mobile screens without latency." to "Исследователи продемонстрировали перевод в реальном времени прямо на экранах смартфонов без задержек.",
        "tap the floating button to translate any application or web page." to "Нажмите плавающую кнопку, чтобы перевести любое приложение или веб-страницу.",
        "wireless noise-canceling studio headphones pro" to "Беспроводные студийные наушники с шумоподавлением Pro",
        "in stock - free express shipping worldwide within 48 hours." to "В наличии — бесплатная экспресс-доставка по всему миру за 48 часов.",
        "add to cart - $249.00" to "Добавить в корзину — 249,00 $"
    )

    /**
     * Fast Batch Translation with Offline Cascade Protection & Strict Offline Privacy Mode (PR-01):
     * 1. Immediately resolves cached items without re-saving duplicates to Room history.
     * 2. If offlineOnlyMode is active, strictly bypasses all HTTP calls so recognized screen text never leaves the device.
     * 3. Otherwise attempts a single HTTP batch request for uncached blocks and falls back to shared ML Kit offline translator.
     * 4. Records ALL newly translated blocks to history (no 6-block truncation).
     *
     * @param offlineOnly true — запрещены любые сетевые запросы, включая скачивание моделей ML Kit.
     */
    suspend fun translateBlocks(
        blocks: List<RecognizedBlock>,
        sourceLang: String,
        targetLang: String,
        saveToHistory: Boolean = true,
        sourceType: String = "Экран",
        offlineOnly: Boolean = OverlaySettingsRepository.settings.value.offlineOnlyMode
    ): List<TranslatedBlock> = withContext(Dispatchers.IO) {
        if (blocks.isEmpty()) return@withContext emptyList()

        val results = arrayOfNulls<TranslationOutcome>(blocks.size)
        val uncachedIndices = ArrayList<Int>()
        val newlyTranslatedIndices = LinkedHashSet<Int>()

        for (i in blocks.indices) {
            val clean = blocks[i].text.trim()
            if (clean.isEmpty()) {
                results[i] = TranslationOutcome.Failure(TranslationStatus.EMPTY_SOURCE)
                continue
            }
            if (sourceLang == targetLang) {
                results[i] = TranslationOutcome.Success(clean)
                continue
            }
            val key = cacheKey(sourceLang, targetLang, clean)
            val cached = synchronized(translationCache) { translationCache.get(key) }
            if (cached != null) {
                results[i] = TranslationOutcome.Success(cached)
                continue
            }
            if (sourceLang == "en" && targetLang == "ru") {
                val dict = builtinDictionaryEnRu[clean.lowercase()]
                if (dict != null) {
                    synchronized(translationCache) { translationCache.put(key, dict) }
                    results[i] = TranslationOutcome.Success(dict)
                    newlyTranslatedIndices.add(i)
                    continue
                }
            }
            uncachedIndices.add(i)
        }

        if (uncachedIndices.isNotEmpty()) {
            if (offlineOnly) {
                // PR-01: Strict on-device mode — zero external HTTP calls AND no model downloads.
                for (blockIdx in uncachedIndices) {
                    val orig = blocks[blockIdx].text.trim()
                    val outcome = translateOffline(orig, sourceLang, targetLang, allowModelDownload = false)
                    results[blockIdx] = outcome
                    if (outcome is TranslationOutcome.Success) {
                        synchronized(translationCache) {
                            translationCache.put(cacheKey(sourceLang, targetLang, orig), outcome.text)
                        }
                        newlyTranslatedIndices.add(blockIdx)
                    }
                }
            } else {
                translateUncachedOnline(
                    blocks = blocks,
                    uncachedIndices = uncachedIndices,
                    results = results,
                    newlyTranslatedIndices = newlyTranslatedIndices,
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    offlineOnly = offlineOnly
                )
            }
        }

        buildFinalBlocks(blocks, results, newlyTranslatedIndices, sourceLang, targetLang, saveToHistory, sourceType)
    }

    /**
     * Онлайн-ветка. Сначала пробуем один пакетный запрос; результат принимается только если
     * сервер вернул эхо исходных строк 1:1 — тогда соответствие «перевод ↔ блок» доказано,
     * а не угадано по количеству строк. Иначе каждый блок переводится отдельно.
     */
    private suspend fun translateUncachedOnline(
        blocks: List<RecognizedBlock>,
        uncachedIndices: List<Int>,
        results: Array<TranslationOutcome?>,
        newlyTranslatedIndices: MutableSet<Int>,
        sourceLang: String,
        targetLang: String,
        offlineOnly: Boolean
    ) {
        val texts = uncachedIndices.map { blocks[it].text.trim() }

        val batchOutcome = translateBatchOnline(texts, sourceLang, targetLang, offlineOnly)
        if (batchOutcome != null) {
            val (translated, echoed) = batchOutcome
            if (isBatchAlignmentValid(echoed, texts)) {
                uncachedIndices.forEachIndexed { k, blockIdx ->
                    val text = translated[k].trim()
                    if (text.isNotEmpty()) {
                        results[blockIdx] = TranslationOutcome.Success(text)
                        synchronized(translationCache) {
                            translationCache.put(cacheKey(sourceLang, targetLang, texts[k]), text)
                        }
                        newlyTranslatedIndices.add(blockIdx)
                    } else {
                        results[blockIdx] = TranslationOutcome.Failure(TranslationStatus.NETWORK_UNAVAILABLE)
                    }
                }
                return
            }
        }

        // Выравнивание не доказано — переводим по одному блоку.
        // Одновременных запросов не больше MAX_PARALLEL_REQUESTS: иначе на экране
        // с 50 блоками уйдёт 50 параллельных запросов и переводчик начнёт их отклонять.
        val outcomes = coroutineScope {
            val gate = Semaphore(MAX_PARALLEL_REQUESTS)
            texts.map { text ->
                async {
                    gate.withPermit {
                        translateOnlineChunked(text, sourceLang, targetLang, offlineOnly)
                    }
                }
            }.awaitAll()
        }

        uncachedIndices.forEachIndexed { k, blockIdx ->
            val outcome = outcomes[k]
            results[blockIdx] = outcome
            if (outcome is TranslationOutcome.Success) {
                synchronized(translationCache) {
                    translationCache.put(cacheKey(sourceLang, targetLang, texts[k]), outcome.text)
                }
                newlyTranslatedIndices.add(blockIdx)
            }
        }
    }

    /**
     * Проверка соответствия «перевод ↔ блок» по эху оригинала.
     *
     * Google возвращает в ответе исходный текст каждой строки. Если эхо совпадает с тем,
     * что мы отправляли, построчное соответствие доказано и пакетный ответ можно
     * использовать. Если строк склеились или разъехались — берём перевод по одному блоку,
     * иначе перевод может лечь на чужой элемент экрана.
     */
    internal fun isBatchAlignmentValid(echoed: List<String>, sent: List<String>): Boolean {
        if (echoed.size != sent.size) return false
        if (sent.isEmpty()) return false
        return sent.indices.all { i -> echoed[i].trim() == sent[i].trim() }
    }

    /**
     * Пакетный запрос: склеиваем строки переводом строки, одним запросом.
     * Google возвращает по одному элементу на строку и эхо оригинала — по эху мы проверяем выравнивание.
     * Несколько параметров q использовать нельзя: эндпоинт обрабатывает только первый.
     */
    private fun translateBatchOnline(
        texts: List<String>,
        source: String,
        target: String,
        offlineOnly: Boolean
    ): Pair<List<String>, List<String>>? {
        if (texts.isEmpty()) return null
        val payload = texts.joinToString("\n")
        if (payload.length > MAX_REQUEST_CHARS) return null

        val parsed = requestTranslation(payload, source, target, offlineOnly) ?: return null
        return parsed.map { it.first } to parsed.map { it.second }
    }

    /**
     * Перевод одиночного текста. Длинные тексты режутся по границам предложений, а не обрезаются.
     */
    private suspend fun translateOnlineChunked(
        text: String,
        source: String,
        target: String,
        offlineOnly: Boolean
    ): TranslationOutcome {
        val clean = text.trim()
        if (clean.isEmpty()) return TranslationOutcome.Failure(TranslationStatus.EMPTY_SOURCE)
        if (clean.length <= MAX_REQUEST_CHARS) {
            return translateOnlineHttpOnly(clean, source, target, offlineOnly)
                ?: translateOffline(clean, source, target, allowModelDownload = true)
        }

        val pieces = splitBySentence(clean)
        val translatedPieces = coroutineScope {
            pieces.map { piece ->
                async { translateOnlineHttpOnly(piece, source, target, offlineOnly) }
            }.awaitAll()
        }

        if (translatedPieces.any { it == null }) {
            // Хотя бы один кусок не перевёлся — не собираем «половинчатый» перевод,
            // уходим в офлайн целиком, чтобы не показать пользователю обрывки.
            return translateOffline(clean, source, target, allowModelDownload = true)
        }

        val joined = translatedPieces.filterNotNull().joinToString(" ").trim()
        if (joined.isEmpty()) {
            return TranslationOutcome.Failure(TranslationStatus.NETWORK_UNAVAILABLE)
        }
        return TranslationOutcome.Success(joined)
    }

    suspend fun translateText(
        text: String,
        sourceLang: String,
        targetLang: String,
        saveToHistory: Boolean = true,
        sourceType: String = "Экран",
        offlineOnly: Boolean = OverlaySettingsRepository.settings.value.offlineOnlyMode
    ): String {
        val outcome = translateTextDetailed(
            text = text,
            sourceLang = sourceLang,
            targetLang = targetLang,
            saveToHistory = saveToHistory,
            sourceType = sourceType,
            offlineOnly = offlineOnly
        )
        return (outcome as? TranslationOutcome.Success)?.text ?: ""
    }

    /** Перевод одного текста с явным статусом — для UI, которому нужно отличать «нет сети» от пустого результата. */
    suspend fun translateTextDetailed(
        text: String,
        sourceLang: String,
        targetLang: String,
        saveToHistory: Boolean = true,
        sourceType: String = "Экран",
        offlineOnly: Boolean = OverlaySettingsRepository.settings.value.offlineOnlyMode
    ): TranslationOutcome = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) return@withContext TranslationOutcome.Failure(TranslationStatus.EMPTY_SOURCE)
        if (sourceLang == targetLang) return@withContext TranslationOutcome.Success(clean)

        val key = cacheKey(sourceLang, targetLang, clean)
        synchronized(translationCache) { translationCache.get(key) }?.let { cached ->
            return@withContext TranslationOutcome.Success(cached)
        }

        if (sourceLang == "en" && targetLang == "ru") {
            builtinDictionaryEnRu[clean.lowercase()]?.let { dictMatch ->
                synchronized(translationCache) { translationCache.put(key, dictMatch) }
                if (saveToHistory) {
                    historyRepository?.recordTranslation(clean, dictMatch, sourceLang, targetLang, sourceType)
                }
                return@withContext TranslationOutcome.Success(dictMatch)
            }
        }

        val outcome = if (offlineOnly) {
            translateOffline(clean, sourceLang, targetLang, allowModelDownload = false)
        } else {
            translateOnlineChunked(clean, sourceLang, targetLang, offlineOnly)
        }

        if (outcome is TranslationOutcome.Success) {
            synchronized(translationCache) { translationCache.put(key, outcome.text) }
            if (saveToHistory) {
                historyRepository?.recordTranslation(clean, outcome.text, sourceLang, targetLang, sourceType)
            }
        }
        outcome
    }

    private suspend fun buildFinalBlocks(
        blocks: List<RecognizedBlock>,
        results: Array<TranslationOutcome?>,
        newlyTranslatedIndices: Set<Int>,
        sourceLang: String,
        targetLang: String,
        saveToHistory: Boolean,
        sourceType: String
    ): List<TranslatedBlock> {
        val finalBlocks = blocks.mapIndexed { i, block ->
            val outcome = results[i]
            TranslatedBlock(
                original = block.text,
                translated = (outcome as? TranslationOutcome.Success)?.text ?: "",
                boundingBox = block.boundingBox,
                lineBoxes = block.lineBoxes,
                sampledBgColor = block.sampledBgColor,
                sampledTextColor = block.sampledTextColor,
                estimatedTextSizePx = block.estimatedTextSizePx,
                lineCount = block.lineCount,
                isBold = block.isBold,
                status = when (outcome) {
                    is TranslationOutcome.Success -> TranslationStatus.OK
                    is TranslationOutcome.Failure -> outcome.status
                    null -> TranslationStatus.EMPTY_SOURCE
                }
            )
        }

        // Save ALL newly translated blocks to history (no 6-block limit, no duplicate cached re-writes)
        if (saveToHistory && historyRepository != null) {
            for (idx in newlyTranslatedIndices) {
                val tb = finalBlocks.getOrNull(idx) ?: continue
                if (tb.isSuccessful) {
                    historyRepository.recordTranslation(
                        original = tb.original,
                        translated = tb.translated,
                        sourceLang = sourceLang,
                        targetLang = targetLang,
                        sourceType = sourceType
                    )
                }
            }
        }

        return finalBlocks
    }

    /**
     * Performs online HTTP translation only. Returns null on network failure.
     *
     * The `offlineOnly` flag is threaded explicitly. Previously this method re-read the global
     * setting, so an explicit `offlineOnly = true` call could still reach the network —
     * exactly what the privacy switch promises never to do.
     */
    private fun translateOnlineHttpOnly(
        text: String,
        source: String,
        target: String,
        offlineOnly: Boolean
    ): TranslationOutcome? {
        if (offlineOnly || OfflinePrivacyGuard.isNetworkForbidden()) return null
        return requestTranslation(text, source, target, offlineOnly)?.let { parsed ->
            val sb = StringBuilder()
            for ((translated, _) in parsed) {
                sb.append(translated)
            }
            val result = sb.toString().trim()
            if (result.isEmpty()) null else TranslationOutcome.Success(result)
        }
    }

    /** Единственная точка, где приложение ходит в сеть. Любой вызов блокируется приватным режимом. */
    private fun requestTranslation(
        text: String,
        source: String,
        target: String,
        offlineOnly: Boolean
    ): List<Pair<String, String>>? {
        if (offlineOnly || OfflinePrivacyGuard.isNetworkForbidden()) return null
        onlineHttpCallCount.incrementAndGet()
        return try {
            // Текст экрана уходит в ТЕЛО POST-запроса, а не в query-параметры URL.
            // URL попадают в access-логи сервера, в прокси и в историю браузера;
            // тело запроса — нет. Для приложения, читающего чужие экраны, это существенно.
            val form = FormBody.Builder()
                .add("client", "gtx")
                .add("sl", source)
                .add("tl", target)
                .add("dt", "t")
                .add("q", text)
                .build()
            val request = Request.Builder()
                .url("https://translate.googleapis.com/translate_a/single")
                .post(form)
                .header("User-Agent", "Mozilla/5.0")
                .build()

            val responseText = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string() ?: return null
            }

            val parsed = parseTranslationResponse(responseText)
            if (parsed.isEmpty()) null else parsed
        } catch (e: Exception) {
            null
        }
    }

    /** Разбор ответа Google: массив пар [перевод, эхо оригинала]. */
    private fun parseTranslationResponse(responseText: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val rootArray = JSONArray(responseText)
        val sentences = rootArray.optJSONArray(0) ?: return out
        for (i in 0 until sentences.length()) {
            val sentenceArr = sentences.optJSONArray(i) ?: continue
            if (sentenceArr.length() < 1 || sentenceArr.isNull(0)) continue
            val translated = sentenceArr.optString(0, "")
            val echoed = if (sentenceArr.length() > 1 && !sentenceArr.isNull(1)) {
                sentenceArr.optString(1, "")
            } else {
                ""
            }
            out.add(translated to echoed)
        }
        return out
    }

    /**
     * Reuses a single centralized ML Kit Translator instance per language pair under a Mutex,
     * preventing parallel translator creation spikes in offline mode.
     *
     * @param allowModelDownload false в строгом приватном режиме: сеть не трогаем вообще,
     *        даже если модель не скачана — пользователь получит честный статус, а не тихий запрос в сеть.
     */
    private suspend fun translateOffline(
        text: String,
        source: String,
        target: String,
        allowModelDownload: Boolean
    ): TranslationOutcome {
        customOfflineFallback?.let { fallback ->
            val value = runCatching { fallback(text, source, target) }.getOrNull()
            return if (!value.isNullOrBlank() && !value.startsWith("[")) {
                TranslationOutcome.Success(value)
            } else {
                TranslationOutcome.Failure(TranslationStatus.MODEL_UNAVAILABLE)
            }
        }

        return offlineTranslatorMutex.withLock {
            try {
                val src = SupportedLanguages.byCode(source).mlKitCode
                val tgt = SupportedLanguages.byCode(target).mlKitCode
                val pairKey = "${src}_$tgt"

                val translator = if (activeTranslatorPairKey == pairKey && activeOfflineTranslator != null) {
                    activeOfflineTranslator!!
                } else {
                    runCatching { activeOfflineTranslator?.close() }
                    val options = TranslatorOptions.Builder()
                        .setSourceLanguage(src)
                        .setTargetLanguage(tgt)
                        .build()
                    val newClient = Translation.getClient(options)
                    activeTranslatorPairKey = pairKey
                    activeOfflineTranslator = newClient
                    newClient
                }

                // Модель скачивается один раз на пару языков, а не на каждый блок.
                // В строгом приватном режиме downloadModelIfNeeded() НЕ вызывается вообще:
                // ни одного сетевого запроса. Если модели на устройстве нет — перевод вернёт
                // ошибку, и пользователь увидит честный статус вместо тихой отправки текста.
                if (allowModelDownload) {
                    val modelAlreadyReady = synchronized(downloadedModelPairs) { pairKey in downloadedModelPairs }
                    if (!modelAlreadyReady) {
                        translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                        synchronized(downloadedModelPairs) { downloadedModelPairs.add(pairKey) }
                    }
                }

                TranslationOutcome.Success(translator.translate(text).await())
            } catch (e: Exception) {
                TranslationOutcome.Failure(TranslationStatus.MODEL_UNAVAILABLE)
            }
        }
    }

    private fun cacheKey(source: String, target: String, text: String): String = "${source}_${target}_$text"

    /**
     * Делит длинный текст по границам предложений, чтобы куски не рвались посреди слова.
     * Если предложений нет — режем жёстко по длине.
     */
    internal fun splitBySentence(text: String): List<String> {
        val pieces = ArrayList<String>()
        val builder = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            builder.append(ch)
            if (ch == '.' || ch == '!' || ch == '?' || ch == '\n' || ch == '。' || ch == '！' || ch == '？') {
                val next = text.getOrNull(i + 1)
                if (next == null || next.isWhitespace() || ch == '\n') {
                    pieces.add(builder.toString().trim())
                    builder.setLength(0)
                }
            }
            i++
        }
        if (builder.isNotEmpty()) {
            pieces.add(builder.toString().trim())
        }

        val result = ArrayList<String>()
        for (piece in pieces) {
            if (piece.isEmpty()) continue
            if (piece.length <= MAX_REQUEST_CHARS) {
                result.add(piece)
            } else {
                var rest = piece
                while (rest.length > MAX_REQUEST_CHARS) {
                    var cut = MAX_REQUEST_CHARS
                    while (cut > 0 && !rest[cut - 1].isWhitespace()) cut--
                    if (cut < MAX_REQUEST_CHARS / 2) cut = MAX_REQUEST_CHARS
                    result.add(rest.substring(0, cut).trim())
                    rest = rest.substring(cut).trim()
                }
                if (rest.isNotEmpty()) result.add(rest)
            }
        }
        return result.ifEmpty { listOf(text) }
    }

    fun close() {
        runCatching { activeOfflineTranslator?.close() }
        activeOfflineTranslator = null
        activeTranslatorPairKey = null
        synchronized(downloadedModelPairs) { downloadedModelPairs.clear() }
        runCatching {
            httpClient.dispatcher.executorService.shutdown()
            httpClient.connectionPool.evictAll()
            httpClient.cache?.close()
        }
    }
}

/**
 * Глобальный «запрет сети». Ставится приложением, когда пользователь включил приватный режим.
 * Держим его отдельно от настроек, чтобы ни один путь в коде не мог случайно сделать сетевой запрос.
 */
object OfflinePrivacyGuard {
    @Volatile
    private var networkForbidden: Boolean = false

    fun setNetworkForbidden(forbidden: Boolean) {
        networkForbidden = forbidden
    }

    fun isNetworkForbidden(): Boolean = networkForbidden
}
