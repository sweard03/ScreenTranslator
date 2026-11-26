package com.example

import android.graphics.Rect
import com.example.core.model.OcrScriptType
import com.example.core.model.RecognizedBlock
import com.example.core.model.SupportedLanguages
import com.example.core.ocr.OcrEngine
import com.example.ui.ScreenTranslatorViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `UX-01 demo header and author filters operate independently across all 4 toggle combinations`() {
        val headerBlock = RecognizedBlock(
            text = "What is a subtle sign that someone is genuinely intelligent?",
            boundingBox = Rect(),
            isHeaderBlock = true,
            isAuthorOrMetaBlock = false
        )
        val authorBlock = RecognizedBlock(
            text = "u/NordicScholar_99 • 3h ago",
            boundingBox = Rect(),
            isHeaderBlock = false,
            isAuthorOrMetaBlock = true
        )
        val bodyBlock = RecognizedBlock(
            text = "They can explain complex ideas in simple terms without making you feel stupid.",
            boundingBox = Rect(),
            isHeaderBlock = false,
            isAuthorOrMetaBlock = false
        )

        // Combination 1: (skipHeaders = false, skipAuthors = false) -> nothing skipped
        assertFalse(ScreenTranslatorViewModel.shouldSkipDemoBlock(headerBlock, skipHeaders = false, skipAuthors = false))
        assertFalse(ScreenTranslatorViewModel.shouldSkipDemoBlock(authorBlock, skipHeaders = false, skipAuthors = false))
        assertFalse(ScreenTranslatorViewModel.shouldSkipDemoBlock(bodyBlock, skipHeaders = false, skipAuthors = false))

        // Combination 2: (skipHeaders = true, skipAuthors = false) -> ONLY header skipped
        assertTrue(ScreenTranslatorViewModel.shouldSkipDemoBlock(headerBlock, skipHeaders = true, skipAuthors = false))
        assertFalse(ScreenTranslatorViewModel.shouldSkipDemoBlock(authorBlock, skipHeaders = true, skipAuthors = false))
        assertFalse(ScreenTranslatorViewModel.shouldSkipDemoBlock(bodyBlock, skipHeaders = true, skipAuthors = false))

        // Combination 3: (skipHeaders = false, skipAuthors = true) -> ONLY author skipped (header MUST be translated!)
        assertFalse(ScreenTranslatorViewModel.shouldSkipDemoBlock(headerBlock, skipHeaders = false, skipAuthors = true))
        assertTrue(ScreenTranslatorViewModel.shouldSkipDemoBlock(authorBlock, skipHeaders = false, skipAuthors = true))
        assertFalse(ScreenTranslatorViewModel.shouldSkipDemoBlock(bodyBlock, skipHeaders = false, skipAuthors = true))

        // Combination 4: (skipHeaders = true, skipAuthors = true) -> both header and author skipped, body translated
        assertTrue(ScreenTranslatorViewModel.shouldSkipDemoBlock(headerBlock, skipHeaders = true, skipAuthors = true))
        assertTrue(ScreenTranslatorViewModel.shouldSkipDemoBlock(authorBlock, skipHeaders = true, skipAuthors = true))
        assertFalse(ScreenTranslatorViewModel.shouldSkipDemoBlock(bodyBlock, skipHeaders = true, skipAuthors = true))
    }

    @Test
    fun `SupportedLanguages separates OCR-capable source languages from target-only Arabic`() {
        val ocrEngine = OcrEngine()
        assertEquals(OcrScriptType.CHINESE, ocrEngine.selectScriptForLanguage("zh"))
        assertEquals(OcrScriptType.JAPANESE, ocrEngine.selectScriptForLanguage("ja"))
        assertEquals(OcrScriptType.KOREAN, ocrEngine.selectScriptForLanguage("ko"))
        assertEquals(OcrScriptType.CYRILLIC, ocrEngine.selectScriptForLanguage("ru"))
        assertFalse(SupportedLanguages.SOURCE_LANGUAGES.any { it.code == "ar" })
        assertTrue(SupportedLanguages.TARGET_LANGUAGES.any { it.code == "ar" })
    }
}
