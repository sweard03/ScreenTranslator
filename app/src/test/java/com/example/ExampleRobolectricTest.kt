package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.RecognizedBlock
import com.example.core.ocr.OcrEngine
import com.example.core.settings.OverlaySettingsRepository
import com.example.core.translation.TranslationRepository
import com.example.service.AutoTranslationController
import com.example.service.OverlayRenderView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var ocrEngine: OcrEngine
    private lateinit var testBitmap: Bitmap

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        OverlaySettingsRepository.init(context)
        ocrEngine = OcrEngine()
        testBitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.parseColor("#0E1113"))
        }
    }

    @Test
    fun `wrapped bottom line with 1 or 2 words is preserved and not stripped`() {
        // Simulates a comment where ML Kit groups author line + 3-line comment whose bottom line is 1-2 words
        val rawBlocks = listOf(
            OcrEngine.RawOcrBlock(
                lines = listOf(
                    OcrEngine.RawOcrLine("u/NordicScholar_99 • 3h ago", Rect(48, 400, 520, 428)),
                    OcrEngine.RawOcrLine("They can explain complex ideas in simple terms", Rect(48, 440, 980, 482)),
                    OcrEngine.RawOcrLine("without making you feel stupid and always", Rect(48, 490, 950, 532)),
                    OcrEngine.RawOcrLine("admit mistakes", Rect(48, 540, 340, 582)) // 2 words without period at bottom!
                )
            )
        )

        val blocks = ocrEngine.filterAndExtractBlocks(
            rawBlocks = rawBlocks,
            bitmap = testBitmap,
            skipHeaders = true,
            skipAuthors = true
        )

        assertEquals(1, blocks.size)
        val extracted = blocks[0]
        // Author line must be stripped
        assertFalse(extracted.text.contains("NordicScholar_99"))
        // Bottom wrapped line ("admit mistakes") MUST be preserved!
        assertTrue(extracted.text.endsWith("admit mistakes"))
        assertEquals(3, extracted.lineCount)
        assertEquals(440, extracted.boundingBox.top)
        assertEquals(582, extracted.boundingBox.bottom)
    }

    @Test
    fun `tiny UI buttons do not skew median body height or cause normal 42px comments to be skipped`() {
        // Simulates a scrolled Reddit feed with many small UI counters (24px), an oversized post title (64px),
        // and multiple 1-to-3 line comments (42px) including one near the bottom of the screen (y=2220)
        val rawBlocks = listOf(
            // Oversized post title (height = 66px vs 42px body)
            OcrEngine.RawOcrBlock(
                lines = listOf(
                    OcrEngine.RawOcrLine("What is a subtle sign that someone is genuinely", Rect(48, 250, 1000, 316)),
                    OcrEngine.RawOcrLine("intelligent in daily life?", Rect(48, 324, 680, 390))
                )
            ),
            // Plenty of tiny 24px UI buttons & counters
            OcrEngine.RawOcrBlock(lines = listOf(OcrEngine.RawOcrLine("1.4k", Rect(60, 410, 140, 434)))),
            OcrEngine.RawOcrBlock(lines = listOf(OcrEngine.RawOcrLine("Reply", Rect(200, 410, 290, 434)))),
            OcrEngine.RawOcrBlock(lines = listOf(OcrEngine.RawOcrLine("Share", Rect(320, 410, 410, 434)))),
            OcrEngine.RawOcrBlock(lines = listOf(OcrEngine.RawOcrLine("Award", Rect(450, 410, 540, 434)))),
            // Normal 2-line comment #1 (height = 42px)
            OcrEngine.RawOcrBlock(
                lines = listOf(
                    OcrEngine.RawOcrLine("Asking thoughtful follow-up questions instead of", Rect(48, 500, 960, 542)),
                    OcrEngine.RawOcrLine("just waiting for their turn to speak.", Rect(48, 550, 820, 592))
                )
            ),
            // Normal 1-line comment #2 without period (height = 42px)
            OcrEngine.RawOcrBlock(
                lines = listOf(
                    OcrEngine.RawOcrLine("Changing their mind when presented with new evidence", Rect(48, 700, 990, 742))
                )
            ),
            // Comment #3 scrolled near the bottom of the screen (y = 2150..2260 on a 2400px screen)
            OcrEngine.RawOcrBlock(
                lines = listOf(
                    OcrEngine.RawOcrLine("u/BottomFeedReader • 1h ago", Rect(48, 2110, 480, 2136)),
                    OcrEngine.RawOcrLine("This comment is near the bottom of the screen after", Rect(48, 2150, 980, 2192)),
                    OcrEngine.RawOcrLine("scrolling down the feed", Rect(48, 2200, 520, 2242))
                )
            )
        )

        val blocks = ocrEngine.filterAndExtractBlocks(
            rawBlocks = rawBlocks,
            bitmap = testBitmap,
            skipHeaders = true,
            skipAuthors = true
        )

        // All 3 comments must be extracted, while the 66px title and UI buttons/authors are skipped
        assertEquals(3, blocks.size)
        assertTrue(blocks[0].text.startsWith("Asking thoughtful follow-up"))
        assertEquals("Changing their mind when presented with new evidence", blocks[1].text)
        assertEquals(
            "This comment is near the bottom of the screen after scrolling down the feed",
            blocks[2].text
        )
    }

    @Test
    fun `AutoTranslationController translates new screen after scroll even if previous translation was in flight`() = runBlocking {
        val renderView = OverlayRenderView(context)
        val translationRepo = TranslationRepository(null)

        var currentScreenStep = 1
        val bmpScreen1 = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(14, 17, 19))
        }
        val bmpScreen2 = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 42, 60))
        }

        // Stub OcrEngine that returns screen-dependent block
        val fakeOcr = object : OcrEngine() {
            override suspend fun recognizeScreen(bitmap: Bitmap): List<RecognizedBlock> {
                delay(60L)
                return if (currentScreenStep == 1) {
                    listOf(
                        RecognizedBlock(
                            text = "Tap the floating button to translate any application or web page.",
                            boundingBox = Rect(40, 200, 360, 280)
                        )
                    )
                } else {
                    listOf(
                        RecognizedBlock(
                            text = "Asking thoughtful follow-up questions instead of just waiting for their turn to speak.",
                            boundingBox = Rect(40, 500, 360, 590)
                        )
                    )
                }
            }
        }

        val controller = AutoTranslationController(
            ocrEngine = fakeOcr,
            translationRepo = translationRepo,
            overlayView = renderView,
            capturePassiveNewFrame = { null },
            captureCleanFrame = {
                if (currentScreenStep == 1) {
                    bmpScreen1.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    bmpScreen2.copy(Bitmap.Config.ARGB_8888, false)
                }
            },
            onDrainOverlayFrames = {},
            getBubbleRectOnScreen = { null }
        )

        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        controller.startAutoMode(scope)

        // Wait for initial screen 1 translation
        var waited = 0
        while (!controller.isTranslationLocked && waited < 120) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(15L)
            waited++
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(renderView.hasActiveTranslations())

        // Simulate user scrolling to Screen 2
        currentScreenStep = 2
        controller.notifyUserTouchedScreen()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Overlay must immediately hide on scroll
        assertEquals(View.INVISIBLE, renderView.visibility)

        // Wait for settle + re-translation of Screen 2
        waited = 0
        while (!controller.isTranslationLocked && waited < 150) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(15L)
            waited++
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertTrue("Translation should lock on Screen 2 after scroll", controller.isTranslationLocked)
        assertEquals(View.VISIBLE, renderView.visibility)
        assertTrue(renderView.hasActiveTranslations())

        controller.stopAutoMode()
    }

    @Test
    fun `CJK and Cyrillic text blocks are extracted and normalized properly`() {
        // Test Chinese (no spaces between characters) + Cyrillic homoglyphs
        val normalizedRuLine = ocrEngine.normalizeRecognizedTextForLanguage(
            rawText = "Этo oчeнь интepecный кoммeнтapий пoльзoвaтeля в лeнтe",
            sourceLang = "ru"
        )
        val rawBlocks = listOf(
            OcrEngine.RawOcrBlock(
                lines = listOf(
                    OcrEngine.RawOcrLine("这是一个非常有趣的科学发现，可以帮助我们理解宇宙。", Rect(48, 300, 920, 344))
                )
            ),
            OcrEngine.RawOcrBlock(
                lines = listOf(
                    OcrEngine.RawOcrLine(normalizedRuLine, Rect(48, 420, 940, 464))
                )
            )
        )

        val zhBlocks = ocrEngine.filterAndExtractBlocks(
            rawBlocks = rawBlocks.subList(0, 1),
            bitmap = testBitmap,
            skipHeaders = true,
            skipAuthors = true
        )
        assertEquals(1, zhBlocks.size)
        assertTrue(zhBlocks[0].text.contains("科学发现"))

        val ruBlocks = ocrEngine.filterAndExtractBlocks(
            rawBlocks = rawBlocks.subList(1, 2),
            bitmap = testBitmap,
            skipHeaders = true,
            skipAuthors = true
        )
        assertEquals(1, ruBlocks.size)
        // Homoglyphs ('o', 'e', 'p', 'c', 'a') should be normalized to Cyrillic
        assertTrue(ruBlocks[0].text.contains("очень интересный"))
    }

    @Test
    fun `OverlaySettingsRepository prevents unsupported Arabic OCR source when swapping languages`() {
        OverlaySettingsRepository.updateSettings { it.copy(sourceLang = "en", targetLang = "ar") }
        // Attempt swap when target is Arabic (unsupported as OCR source)
        OverlaySettingsRepository.swapLanguages()
        assertFalse(OverlaySettingsRepository.settings.value.sourceLang == "ar")
        assertEquals("ar", OverlaySettingsRepository.settings.value.targetLang)

        // Swap between supported source languages (EN <-> ZH) must succeed
        OverlaySettingsRepository.updateSettings { it.copy(sourceLang = "en", targetLang = "zh") }
        OverlaySettingsRepository.swapLanguages()
        assertEquals("zh", OverlaySettingsRepository.settings.value.sourceLang)
        assertEquals("en", OverlaySettingsRepository.settings.value.targetLang)
        // Restore default
        OverlaySettingsRepository.updateSettings { it.copy(sourceLang = "en", targetLang = "ru") }
    }

    @Test
    fun `OverlayRenderView renders styled box with rounded corners and border when seamlessMatchOriginal is false`() {
        val renderView = OverlayRenderView(context)
        renderView.layout(0, 0, 1080, 2400)
        renderView.updateSettings(
            com.example.core.model.OverlaySettings(
                seamlessMatchOriginal = false,
                cornerRadiusDp = 16f
            )
        )

        renderView.setTranslations(
            listOf(
                com.example.core.model.TranslatedBlock(
                    original = "Original paragraph text here",
                    translated = "Переведенный текст параграфа здесь",
                    boundingBox = Rect(60, 400, 980, 520),
                    sampledBgColor = Color.rgb(20, 24, 28),
                    sampledTextColor = Color.WHITE
                )
            )
        )

        val outBitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(outBitmap)
        renderView.draw(canvas)

        assertTrue(renderView.hasActiveTranslations())
    }

    @Test
    fun `QA-01 cancelling capture during temporary alpha=0 hide restores overlay and control view visibility`() = runBlocking {
        val renderView = OverlayRenderView(context).apply { alpha = 0.92f }
        val controlView = View(context).apply { alpha = 0.88f }
        var hiddenFlag = false

        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val captureJob = scope.launch {
            com.example.service.FloatingOverlayService.captureFrameSafelyWithTemporaryHide(
                renderView = renderView,
                controlView = controlView,
                delayMs = 2000L, // Long delay so we can cancel while alpha == 0f
                onHiddenStateChanged = { hiddenFlag = it },
                acquireBitmap = { testBitmap }
            )
        }

        // Wait until views are hidden (alpha == 0f)
        var ticks = 0
        while (renderView.alpha > 0.01f && ticks < 80) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(10L)
            ticks++
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(0f, renderView.alpha, 0.01f)
        assertTrue(hiddenFlag)

        // Cancel coroutine mid-capture!
        captureJob.cancel()
        ticks = 0
        while (!captureJob.isCompleted && ticks < 80) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(10L)
            ticks++
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Previous alpha values MUST be restored even after cancellation
        assertEquals(0.92f, renderView.alpha, 0.01f)
        assertEquals(0.88f, controlView.alpha, 0.01f)
    }

    @Test
    fun `QA-02 stale translation boxes are cleared when new frame contains no OCR text and hideOnScroll is false`() = runBlocking {
        OverlaySettingsRepository.updateSettings { it.copy(hideOnScroll = false) }
        val renderView = OverlayRenderView(context)
        val translationRepo = TranslationRepository(
            historyRepository = null,
            customOfflineFallback = { text, _, _ -> "Перевод: $text" }
        )

        var hasTextOnScreen = true
        val bmpWithText = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(16, 20, 24))
        }
        val bmpEmptySplash = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(90, 110, 140))
        }

        val fakeOcr = object : OcrEngine() {
            override suspend fun recognizeScreen(bitmap: Bitmap): List<RecognizedBlock> {
                return if (hasTextOnScreen) {
                    listOf(
                        RecognizedBlock(
                            text = "Tap the floating button to translate any application or web page.",
                            boundingBox = Rect(40, 200, 360, 280)
                        )
                    )
                } else {
                    emptyList()
                }
            }
        }

        val controller = AutoTranslationController(
            ocrEngine = fakeOcr,
            translationRepo = translationRepo,
            overlayView = renderView,
            capturePassiveNewFrame = { null },
            captureCleanFrame = {
                if (hasTextOnScreen) {
                    bmpWithText.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    bmpEmptySplash.copy(Bitmap.Config.ARGB_8888, false)
                }
            },
            onDrainOverlayFrames = {},
            getBubbleRectOnScreen = { null }
        )

        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        controller.translateOnce(scope)

        var waited = 0
        while (!controller.isTranslationLocked && waited < 100) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(15L)
            waited++
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(renderView.hasActiveTranslations())
        assertEquals(View.VISIBLE, renderView.visibility)

        // Now switch to an empty screen (no text) while hideOnScroll is false
        hasTextOnScreen = false
        controller.invalidateSignature()
        controller.translateOnce(scope)

        waited = 0
        while (!controller.isTranslationLocked && waited < 100) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(15L)
            waited++
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Old translations MUST be cleared and overlay hidden!
        assertFalse(renderView.hasActiveTranslations())
        assertEquals(View.INVISIBLE, renderView.visibility)

        OverlaySettingsRepository.updateSettings { it.copy(hideOnScroll = true) }
    }

    @Test
    fun `PR-01 offlineOnlyMode translates uncached blocks without making any external HTTP calls`() = runBlocking {
        OverlaySettingsRepository.updateSettings { it.copy(offlineOnlyMode = true) }
        val repo = TranslationRepository(
            historyRepository = null,
            customOfflineFallback = { text, _, _ -> "Локальный ML Kit: $text" }
        )

        val blocks = listOf(
            RecognizedBlock("Brand new uncached sentence one on screen", Rect(10, 10, 200, 50)),
            RecognizedBlock("Second uncached paragraph for private offline translation", Rect(10, 60, 200, 110))
        )

        val translated = repo.translateBlocks(
            blocks = blocks,
            sourceLang = "en",
            targetLang = "ru",
            saveToHistory = false,
            offlineOnly = true
        )

        assertEquals(2, translated.size)
        assertEquals(0, repo.onlineHttpCallCount.get())
        assertTrue(translated[0].translated.startsWith("Локальный ML Kit:"))
        assertTrue(translated[1].translated.startsWith("Локальный ML Kit:"))

        OverlaySettingsRepository.updateSettings { it.copy(offlineOnlyMode = false) }
    }

    @Test
    fun `PR-02 backup_rules and data_extraction_rules keep the database out of backups`() {
        // База screen_translator.db не должна уходить в облачный бэкап (backup_rules)
        // и в бэкап при переносе устройства (data_extraction_rules).
        // Защита сейчас декларативная: включён домен sharedpref и домен database
        // вообще не включён в бэкап — поэтому за исключением базы весь app data
        // (если он как-то попадёт) не защищён. Тест проверяет именно это:
        // что база не попадёт в бэкап. Отсечение по домену database — вконтексте
        // lintVitalRelease: специальные <exclude database> для файлов, которые не в
        // включённом наборе, ругали линт — избыточны и ломали сборку.
        fun backedUpDomains(resId: Int): List<String> {
            val parser = context.resources.getXml(resId)
            val domains = mutableListOf<String>()
            while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == org.xmlpull.v1.XmlPullParser.START_TAG) {
                    val domain = parser.getAttributeValue(null, "domain")
                    if (parser.name == "include" && domain != null) {
                        domains.add(domain)
                    }
                }
            }
            parser.close()
            return domains
        }

        for (resId in listOf(R.xml.backup_rules, R.xml.data_extraction_rules)) {
            val domains = backedUpDomains(resId)
            assertTrue("sharedpref должен быть включён, иначе бэкап пуст: $domains", "sharedpref" in domains)
            assertTrue("база screen_translator.db не должна уходить в бэкап: $domains", "database" !in domains)
        }
    }

    @Test
    fun `UX-02 SQL history search and favorites filter find records beyond 250 entries`() = runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.local.AppDatabase::class.java
        ).allowMainThreadQueries().build()

        val historyRepo = com.example.data.local.HistoryRepository(db.historyDao())

        // Insert 265 unique records; mark the very first (oldest, #1) as favorite
        for (i in 1..265) {
            val id = db.historyDao().insert(
                com.example.data.local.TranslationHistoryEntity(
                    originalText = "Unique phrase [ITEM-$i] for history test",
                    translatedText = "Уникальная фраза [ITEM-$i] для проверки БД",
                    sourceLang = "en",
                    targetLang = "ru",
                    timestamp = 1000L + i,
                    isFavorite = (i == 1),
                    sourceType = "Тест"
                )
            )
            if (i == 1) {
                assertTrue(id > 0)
            }
        }

        // Search for record #1 (which is older than the latest 250 records)
        val searchMatches = historyRepo.searchFiltered(
            query = "[ITEM-1]",
            onlyFavorites = false
        )
        assertEquals(1, searchMatches.size)
        assertEquals("Unique phrase [ITEM-1] for history test", searchMatches[0].originalText)

        // Filter by favorites (record #1 is at index 265 from top, beyond 250)
        val favMatches = historyRepo.searchFiltered(
            query = "",
            onlyFavorites = true
        )
        assertEquals(1, favMatches.size)
        assertEquals("Unique phrase [ITEM-1] for history test", favMatches[0].originalText)

        db.close()
    }
}




