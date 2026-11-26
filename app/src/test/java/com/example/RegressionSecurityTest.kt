package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.OverlaySettings
import com.example.core.ocr.OcrEngine
import com.example.core.settings.OverlaySettingsRepository
import com.example.core.translation.OfflinePrivacyGuard
import com.example.core.translation.TranslationOutcome
import com.example.core.translation.TranslationRepository
import com.example.data.local.AppDatabase
import com.example.data.local.TranslationHistoryEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Регресс-тесты на баги, найденные при аудите ScreenTranslator.
 * Каждый тест падал бы на исходной версии кода.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RegressionSecurityTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        OfflinePrivacyGuard.setNetworkForbidden(false)
    }

    @After
    fun tearDown() {
        OfflinePrivacyGuard.setNetworkForbidden(false)
    }

    // ---------------------------------------------------------------------
    // OCR: нормализация кириллических омоглифов
    // ---------------------------------------------------------------------

    /**
     * Раньше подмена омоглифов применялась ко всему тексту целиком, и ЛЮБЫЕ английские
     * слова на русской странице превращались в псевдокириллицу («The» → «Тне»),
     * а цифры «0»/«3» — в «О»/«з». Из-за этого перевод поверх экрана был неверным.
     */
    @Test
    fun `latin words on a russian screen are not mangled into pseudo-cyrillic`() {
        val engine = OcrEngine()
        val raw = "The Mobile app is ready"

        assertEquals(raw, engine.normalizeRecognizedTextForLanguage(raw, sourceLang = "ru"))
    }

    @Test
    fun `digits are never converted to cyrillic lookalikes`() {
        val engine = OcrEngine()
        // "Привет 2024, руб 300" — цифры в кириллицу превращаться не должны.
        val raw = "Привет 2024, руб 300"

        val result = engine.normalizeRecognizedTextForLanguage(raw, sourceLang = "ru")

        assertTrue(result.contains("2024"))
        assertTrue(result.contains("300"))
        assertFalse(result.contains("О"))
        assertFalse(result.contains("з"))
    }

    /** Слово, где часть букв пришла латинскими омоглифами, — чинится. */
    @Test
    fun `mixed cyrillic word with latin lookalikes is repaired`() {
        val engine = OcrEngine()
        // "Пpивet": П — кириллица, p/e/t — латинские омоглифы кириллических р/е/т.
        val raw = "Пpивet мир"

        val result = engine.normalizeRecognizedTextForLanguage(raw, sourceLang = "ru")

        assertEquals("Привет мир", result)
    }

    /** Строчная «m» — омоглиф кириллической «м», а не «т». */
    @Test
    fun `latin m is mapped to cyrillic m and not to t`() {
        val engine = OcrEngine()
        val raw = "Пpивem"

        val result = engine.normalizeRecognizedTextForLanguage(raw, sourceLang = "ru")

        assertEquals("Привем", result)
    }

    /** Если ML Kit уверенно назвал другой язык — строку не трогаем вовсе. */
    @Test
    fun `line recognized as another language is left alone`() {
        val engine = OcrEngine()
        val raw = "Пpивem"

        assertEquals(
            raw,
            engine.normalizeRecognizedTextForLanguage(raw, sourceLang = "ru", recognizedLanguage = "en")
        )
    }

    /** Для нерусского исходного языка нормализация вообще не применяется. */
    @Test
    fun `non russian source language is never rewritten`() {
        val engine = OcrEngine()
        val raw = "The Mobile app"

        assertEquals(raw, engine.normalizeRecognizedTextForLanguage(raw, sourceLang = "en"))
    }

    // ---------------------------------------------------------------------
    // Приватность: текст экрана не должен уходить в сеть
    // ---------------------------------------------------------------------

    @Test
    fun `private mode performs no http request`() = runBlocking {
        val repo = TranslationRepository()
        OfflinePrivacyGuard.setNetworkForbidden(true)

        val outcome = runCatching {
            repo.translateTextDetailed(
                text = "Hello world",
                sourceLang = "en",
                targetLang = "ru",
                saveToHistory = false,
                offlineOnly = true
            )
        }.getOrNull()

        assertEquals(0, repo.onlineHttpCallCount.get())
        assertTrue(outcome !is TranslationOutcome.Success)
    }

    /**
     * Глобальный запрет сети должен действовать даже если вызывающий код
     * забудет передать offlineOnly = true.
     */
    @Test
    fun `global privacy guard blocks the network even when the caller forgets the flag`() = runBlocking {
        val repo = TranslationRepository()
        OfflinePrivacyGuard.setNetworkForbidden(true)

        runCatching {
            repo.translateTextDetailed(
                text = "Hello world",
                sourceLang = "en",
                targetLang = "ru",
                saveToHistory = false,
                offlineOnly = false
            )
        }

        assertEquals(0, repo.onlineHttpCallCount.get())
    }

    /**
     * Раньше ошибка офлайна возвращалась строкой "[Ожидание сети: <исходный текст>]",
     * и этот исходный текст экрана попадал в оверлей как будто это перевод.
     */
    @Test
    fun `translation failure does not leak the original screen text`() = runBlocking {
        val repo = TranslationRepository()
        OfflinePrivacyGuard.setNetworkForbidden(true)
        val secret = "Секретный текст переписки"

        val outcome = runCatching {
            repo.translateTextDetailed(
                text = secret,
                sourceLang = "en",
                targetLang = "ru",
                saveToHistory = false,
                offlineOnly = true
            )
        }.getOrNull()

        val text = (outcome as? TranslationOutcome.Success)?.text ?: ""
        assertFalse(text.contains(secret))
        assertFalse(text.startsWith("["))
    }

    // ---------------------------------------------------------------------
    // Пакетный перевод: соответствие «перевод ↔ блок» должно быть доказано
    // ---------------------------------------------------------------------

    @Test
    fun `batch alignment is accepted only when the server echoes the same lines`() {
        val repo = TranslationRepository()
        val sent = listOf("First line", "Second line")

        assertTrue(repo.isBatchAlignmentValid(listOf("First line", "Second line"), sent))
        // Сервер склеил две строки в одну — соответствие больше не доказуемо.
        assertFalse(repo.isBatchAlignmentValid(listOf("First line\nSecond line"), sent))
        // Сервер вернул строки в другом порядке.
        assertFalse(repo.isBatchAlignmentValid(listOf("Second line", "First line"), sent))
        // Количество строк разошлось.
        assertFalse(repo.isBatchAlignmentValid(listOf("First line"), sent))
    }

    // ---------------------------------------------------------------------
    // Длинные тексты
    // ---------------------------------------------------------------------

    @Test
    fun `long text is split on sentence boundaries and never cut mid word`() {
        val repo = TranslationRepository()

        assertEquals(
            listOf("Alpha one.", "Beta two.", "Gamma three."),
            repo.splitBySentence("Alpha one. Beta two. Gamma three.")
        )
    }

    @Test
    fun `text without sentence boundaries is still split into bounded pieces`() {
        val repo = TranslationRepository()
        val huge = "word ".repeat(3000)

        val pieces = repo.splitBySentence(huge)

        assertTrue(pieces.size > 1)
        assertTrue(pieces.all { it.length <= 4000 })
    }

    // ---------------------------------------------------------------------
    // Хранение истории
    // ---------------------------------------------------------------------

    @Test
    fun `history retention removes old entries but keeps favourites`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.historyDao()
            dao.insert(
                TranslationHistoryEntity(
                    originalText = "old one",
                    translatedText = "старый",
                    sourceLang = "en",
                    targetLang = "ru",
                    timestamp = 1_000L
                )
            )
            dao.insert(
                TranslationHistoryEntity(
                    originalText = "favourite",
                    translatedText = "избранное",
                    sourceLang = "en",
                    targetLang = "ru",
                    isFavorite = true,
                    timestamp = 1_000L
                )
            )

            val deleted = dao.deleteOlderThan(System.currentTimeMillis())

            assertEquals(1, deleted)
            val remaining = dao.searchFiltered("", false)
            assertEquals(1, remaining.size)
            assertEquals("favourite", remaining.first().originalText)
        } finally {
            db.close()
        }
    }

    // ---------------------------------------------------------------------
    // Настройки по умолчанию
    // ---------------------------------------------------------------------

    /** Новые установки стартуют в приватном режиме, согласие не выдано по умолчанию. */
    @Test
    fun `new installs default to private mode without network consent`() {
        val defaults = OverlaySettings()

        assertTrue(defaults.offlineOnlyMode)
        assertFalse(defaults.networkConsentAccepted)
    }

    @Test
    fun `settings repository keeps the consent flag`() {
        OverlaySettingsRepository.init(context)

        OverlaySettingsRepository.updateSettings {
            it.copy(networkConsentAccepted = true, offlineOnlyMode = false)
        }
        OverlaySettingsRepository.persistNow()

        assertTrue(OverlaySettingsRepository.settings.value.networkConsentAccepted)
        assertFalse(OverlaySettingsRepository.settings.value.offlineOnlyMode)
    }
}
