package com.example.core.ocr

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.example.core.model.OcrScriptType
import com.example.core.model.RecognizedBlock
import com.example.core.model.SupportedLanguages
import com.example.core.settings.OverlaySettingsRepository
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

open class OcrEngine {
    // lazy-инициализация: создаём распознаватель только для того скрипта, который реально нужен.
    // Отдельные Lazy нужны, чтобы close() не создавал новый распознаватель только ради того, чтобы его закрыть.
    private val latinRecognizerLazy = lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val chineseRecognizerLazy = lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private val japaneseRecognizerLazy = lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val koreanRecognizerLazy = lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    private val latinRecognizer: TextRecognizer get() = latinRecognizerLazy.value
    private val chineseRecognizer: TextRecognizer get() = chineseRecognizerLazy.value
    private val japaneseRecognizer: TextRecognizer get() = japaneseRecognizerLazy.value
    private val koreanRecognizer: TextRecognizer get() = koreanRecognizerLazy.value

    data class RawOcrLine(
        val text: String,
        val boundingBox: Rect,
        /** BCP47-код языка, определённый ML Kit для этой строки ("ru", "en", "und" и т.п.). */
        val recognizedLanguage: String? = null
    )

    data class RawOcrBlock(
        val lines: List<RawOcrLine>
    )

    // Matches standalone UI buttons, Reddit counters, navigation items
    private val uiActionOrCounterRegex = Regex(
        "^([ru]/[A-Za-z0-9_\\-]+|@[A-Za-z0-9_.\\-]+|\\d+[.,]?\\d*[kKmM]?|•|\\+\\d+|vote|votes|upvote|downvote|share|reply|award|report|save|hide|promoted|sponsored|join|joined|follow|following|subscribe|comments?|\\d+\\s+comments?|best|hot|new|top|rising|controversial|sort by.*|view all.*|more replies.*|add a comment.*|search.*|home|popular|watch|latest|op|mod|admin|automoderator|\\[deleted\\]|edited)$",
        RegexOption.IGNORE_CASE
    )

    // Matches author/timestamp metadata lines such as:
    // "u/Alex_99 • 4h", "WinterWolf • 12m ago", "Posted by u/John 3d", "By Sarah Jenkins"
    private val authorMetadataLineRegex = Regex(
        "^([ru]/[A-Za-z0-9_\\-]+(\\s+.*)?|@[A-Za-z0-9_.\\-]+(\\s+.*)?|posted by\\s+\\S+.*|by\\s+[A-Z][a-z]+(\\s+[A-Z][a-z]+)?(\\s*[•·|\\-].*)?|[A-Za-z0-9_\\-]{2,26}\\s*(•|·|\\|)\\s*\\d+\\s*(s|m|h|d|w|mo|y|yr|min|hr|sec|ago).*|[A-Za-z0-9_\\-]{3,24}\\s+\\d+(m|h|d|w|y)\\s*(ago)?)$",
        RegexOption.IGNORE_CASE
    )

    // Matches a single-token username/handle that contains digits, underscores, or camelCase/handle markers
    private val explicitNicknameTokenRegex = Regex(
        "^([ru]/[A-Za-z0-9_\\-]+|@[A-Za-z0-9_.\\-]+|[A-Za-z0-9_\\-]*[_\\d][A-Za-z0-9_\\-]*|[A-Z][a-z]+[A-Z][A-Za-z0-9_]*)$"
    )

    /**
     * Только буквы. Цифры сюда намеренно НЕ входят: «0» и «O», «3» и «з» не являются
     * омоглифами, и их подмена ломала цены, даты и количества на экране.
     */
    private val latinToCyrillicHomoglyphs = mapOf(
        'A' to 'А', 'a' to 'а',
        'B' to 'В', 'b' to 'в',
        'C' to 'С', 'c' to 'с',
        'E' to 'Е', 'e' to 'е',
        'H' to 'Н', 'h' to 'н',
        'K' to 'К', 'k' to 'к',
        'M' to 'М', 'm' to 'м',
        'O' to 'О', 'o' to 'о',
        'P' to 'Р', 'p' to 'р',
        'T' to 'Т', 't' to 'т',
        'X' to 'Х', 'x' to 'х',
        'Y' to 'У', 'y' to 'у'
    )

    /** Разбивка на слова-буквы; цифры и знаки остаются отдельными токенами и не меняются. */
    private val letterTokenRegex = Regex("\\p{L}+")

    fun selectScriptForLanguage(sourceLang: String): OcrScriptType {
        return SupportedLanguages.byCode(sourceLang).ocrScript
    }

    private fun getRecognizerForScript(script: OcrScriptType): TextRecognizer {
        return when (script) {
            OcrScriptType.CHINESE -> chineseRecognizer
            OcrScriptType.JAPANESE -> japaneseRecognizer
            OcrScriptType.KOREAN -> koreanRecognizer
            // Отдельной кириллической модели у ML Kit нет. Многоязычная (Chinese) модель —
            // единственная, чей выходной алфавит включает кириллицу, поэтому она используется
            // для русского; омоглифы, которые она отдаёт латиницей, чинит normalizeRecognizedTextForLanguage.
            OcrScriptType.CYRILLIC -> chineseRecognizer
            OcrScriptType.LATIN, OcrScriptType.ARABIC -> latinRecognizer
        }
    }

    /**
     * Нормализация кириллических омоглифов.
     *
     * ML Kit не имеет отдельной кириллической модели, поэтому часть кириллических букв
     * распознаётся как латинские «двойники» (А→A, е→e, о→o …). Прежде здесь подмена
     * применялась ко всему тексту целиком, из-за чего ЛЮБЫЕ английские слова на русской
     * странице превращались в псевдокириллицу («The» → «Тне»), а цифры «0»/«3» — в «О»/«з».
     * На экране это давало неверный перевод поверх чужих элементов интерфейса.
     *
     * Теперь правило узкое и проверяемое:
     *  1. Если ML Kit уверенно определил для строки ДРУГОЙ язык — строку не трогаем вообще.
     *  2. Подменяем омоглифы только внутри слов, где уже есть настоящая кириллица —
     *     это и есть признак того, что символы распознались «латиницей вместо кириллицы».
     *  3. Чисто латинские слова (английский на русской странице) и все цифры не меняются.
     *
     * @param recognizedLanguage BCP47-код языка строки от ML Kit ("ru", "en", "und" …).
     */
    fun normalizeRecognizedTextForLanguage(
        rawText: String,
        sourceLang: String,
        recognizedLanguage: String? = null
    ): String {
        if (sourceLang != "ru") return rawText

        // 1. ML Kit уверенно назвал другой язык — это точно не «русский, прочитанный латиницей».
        val detected = recognizedLanguage?.lowercase()?.take(2)
        if (detected != null && detected != "ru" && detected != "und") return rawText

        val builder = StringBuilder(rawText.length)
        var last = 0
        for (match in letterTokenRegex.findAll(rawText)) {
            builder.append(rawText, last, match.range.first)
            builder.append(normalizeMixedWord(match.value))
            last = match.range.last + 1
        }
        builder.append(rawText, last, rawText.length)
        return builder.toString()
    }

    /**
     * Подменяет омоглифы только в словах, содержащих настоящую кириллицу.
     * Слово целиком из латиницы (английский текст) остаётся нетронутым.
     */
    private fun normalizeMixedWord(word: String): String {
        val containsCyrillic = word.any { it in '\u0400'..'\u04FF' }
        if (!containsCyrillic) return word
        return buildString(word.length) {
            for (ch in word) {
                if (ch in '\u0400'..'\u04FF') {
                    append(ch)
                } else {
                    append(latinToCyrillicHomoglyphs[ch] ?: ch)
                }
            }
        }
    }

    open suspend fun recognizeScreen(bitmap: Bitmap): List<RecognizedBlock> {
        return try {
            val settings = OverlaySettingsRepository.settings.value
            val script = selectScriptForLanguage(settings.sourceLang)
            val activeRecognizer = getRecognizerForScript(script)

            val image = InputImage.fromBitmap(bitmap, 0)
            val result = activeRecognizer.process(image).await()

            val rawBlocks = result.textBlocks.map { block ->
                RawOcrBlock(
                    lines = block.lines.mapNotNull { line ->
                        val box = line.boundingBox ?: return@mapNotNull null
                        val detectedLang = runCatching { line.recognizedLanguage }.getOrNull()
                        val normalizedLineText = normalizeRecognizedTextForLanguage(
                            rawText = line.text,
                            sourceLang = settings.sourceLang,
                            recognizedLanguage = detectedLang
                        )
                        RawOcrLine(
                            text = normalizedLineText,
                            boundingBox = box,
                            recognizedLanguage = detectedLang
                        )
                    }
                )
            }

            filterAndExtractBlocks(
                rawBlocks = rawBlocks,
                bitmap = bitmap,
                skipHeaders = settings.skipHeadersAndTitles,
                skipAuthors = settings.skipAuthorsAndMeta
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            OverlaySettingsRepository.recordError(
                "Ошибка OCR (${e.javaClass.simpleName}): ${e.localizedMessage ?: "сбой распознавания"}"
            )
            emptyList()
        }
    }

    /**
     * Pure, deterministic analyzer that processes OCR blocks and filters out headers, author names,
     * and UI buttons while preserving multi-line body paragraphs (including short wrapped bottom lines
     * and CJK/Cyrillic scripts).
     */
    fun filterAndExtractBlocks(
        rawBlocks: List<RawOcrBlock>,
        bitmap: Bitmap,
        skipHeaders: Boolean,
        skipAuthors: Boolean
    ): List<RecognizedBlock> {
        val bmpH = bitmap.height.coerceAtLeast(640)
        val minTopY = if (skipHeaders) (bmpH * 0.082f).toInt() else (bmpH * 0.042f).toInt()
        val maxBottomY = (bmpH * 0.965f).toInt()

        // Compute median body line height ONLY from genuine prose lines (>= 4 effective words, not metadata/UI)
        val proseLineHeights = rawBlocks
            .flatMap { it.lines }
            .filter { line ->
                val text = line.text.trim()
                val effWords = effectiveWordCount(text)
                effWords >= 4 &&
                    !uiActionOrCounterRegex.matches(text) &&
                    !authorMetadataLineRegex.matches(text) &&
                    line.boundingBox.height() in 18..140
            }
            .map { it.boundingBox.height().toFloat() }
            .sorted()

        val hasReliableProseBaseline = proseLineHeights.size >= 2
        val medianBodyLineHeight = if (proseLineHeights.isNotEmpty()) {
            proseLineHeights[proseLineHeights.size / 2]
        } else {
            42f
        }

        val extracted = ArrayList<RecognizedBlock>()

        for (block in rawBlocks) {
            val inBoundsLines = block.lines.filter { line ->
                val lr = line.boundingBox
                val trimmed = line.text.trim()
                lr.top >= minTopY && lr.bottom <= maxBottomY &&
                    trimmed.isNotEmpty() &&
                    hasReadableCharacters(trimmed)
            }
            if (inBoundsLines.isEmpty()) continue

            val isProseContinuationBlock = inBoundsLines.count { l ->
                val t = l.text.trim()
                val w = effectiveWordCount(t)
                w >= 3 && !authorMetadataLineRegex.matches(t) && !uiActionOrCounterRegex.matches(t)
            } >= 1

            val validLines = ArrayList<RawOcrLine>(inBoundsLines.size)
            for (idx in inBoundsLines.indices) {
                val line = inBoundsLines[idx]
                val isFirstOrLastLine = (idx == 0 || idx == inBoundsLines.lastIndex)
                val prevLineIsProse = idx > 0 && validLines.isNotEmpty()

                if (shouldTranslateLine(
                        line = line,
                        isFirstOrLastInBlock = isFirstOrLastLine,
                        prevLineIsProse = prevLineIsProse,
                        isProseContinuationBlock = isProseContinuationBlock,
                        hasReliableProseBaseline = hasReliableProseBaseline,
                        medianBodyLineHeight = medianBodyLineHeight,
                        skipHeaders = skipHeaders,
                        skipAuthors = skipAuthors
                    )
                ) {
                    validLines.add(line)
                }
            }

            if (validLines.isEmpty()) continue

            var left = Int.MAX_VALUE
            var top = Int.MAX_VALUE
            var right = Int.MIN_VALUE
            var bottom = Int.MIN_VALUE
            val lineBoxes = ArrayList<Rect>(validLines.size)

            for (line in validLines) {
                val lr = line.boundingBox
                lineBoxes.add(lr)
                if (lr.left < left) left = lr.left
                if (lr.top < top) top = lr.top
                if (lr.right > right) right = lr.right
                if (lr.bottom > bottom) bottom = lr.bottom
            }

            if (left >= right || top >= bottom) continue
            val tightRect = Rect(left, top, right, bottom)

            val cleanText = validLines.joinToString(" ") { it.text.trim() }
                .replace(Regex("\\s+"), " ")
                .trim()

            if (cleanText.length < 2 && effectiveWordCount(cleanText) < 2) continue

            val lineCount = lineBoxes.size.coerceAtLeast(1)
            val avgLineHeightPx = lineBoxes.map { it.height().toFloat() }.average().toFloat()
            val styleSample = sampleDominantSurfaceAndBrightInk(
                bitmap = bitmap,
                rect = tightRect,
                avgLineHeightPx = avgLineHeightPx,
                medianBodyLineHeight = medianBodyLineHeight
            )

            if (skipHeaders && isHeaderOrTitleBlock(
                    cleanText = cleanText,
                    lineCount = lineCount,
                    avgLineHeightPx = avgLineHeightPx,
                    medianBodyLineHeight = medianBodyLineHeight,
                    hasReliableProseBaseline = hasReliableProseBaseline
                )
            ) {
                continue
            }

            val estimatedTextSizePx = (avgLineHeightPx * 0.95f).coerceIn(28f, 108f)

            extracted.add(
                RecognizedBlock(
                    text = cleanText,
                    boundingBox = tightRect,
                    lineBoxes = lineBoxes,
                    sampledBgColor = styleSample.bgColor,
                    sampledTextColor = styleSample.textColor,
                    estimatedTextSizePx = estimatedTextSizePx,
                    lineCount = lineCount,
                    isBold = styleSample.isBold
                )
            )
        }

        return extracted
    }

    private fun hasReadableCharacters(text: String): Boolean {
        return text.any { ch ->
            ch.isLetter() || Character.UnicodeBlock.of(ch) in setOf(
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
                Character.UnicodeBlock.HIRAGANA,
                Character.UnicodeBlock.KATAKANA,
                Character.UnicodeBlock.HANGUL_SYLLABLES
            )
        }
    }

    private fun effectiveWordCount(text: String): Int {
        val cjkChars = text.count { ch ->
            Character.UnicodeBlock.of(ch) in setOf(
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
                Character.UnicodeBlock.HIRAGANA,
                Character.UnicodeBlock.KATAKANA,
                Character.UnicodeBlock.HANGUL_SYLLABLES
            )
        }
        val spaceWords = text.split(Regex("\\s+")).count { it.isNotBlank() }
        return max(spaceWords, (cjkChars + 1) / 2)
    }

    private fun shouldTranslateLine(
        line: RawOcrLine,
        isFirstOrLastInBlock: Boolean,
        prevLineIsProse: Boolean,
        isProseContinuationBlock: Boolean,
        hasReliableProseBaseline: Boolean,
        medianBodyLineHeight: Float,
        skipHeaders: Boolean,
        skipAuthors: Boolean
    ): Boolean {
        val text = line.text.trim()
        if (!hasReadableCharacters(text)) return false
        if (text.length < 2 && effectiveWordCount(text) < 1) return false

        if (uiActionOrCounterRegex.matches(text)) return false

        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        val effWordCount = effectiveWordCount(text)
        val lineHeight = line.boundingBox.height().toFloat()

        if (skipAuthors) {
            if (authorMetadataLineRegex.matches(text)) return false

            if ((text.contains("•") || text.contains("·")) && effWordCount <= 7) {
                return false
            }

            if (words.size == 1 && effWordCount == 1 && !prevLineIsProse) {
                val token = words[0]
                if (explicitNicknameTokenRegex.matches(token)) return false
            }
        }

        if (skipHeaders) {
            if (hasReliableProseBaseline &&
                lineHeight > medianBodyLineHeight * 1.32f &&
                lineHeight >= (medianBodyLineHeight + 10f)
            ) {
                return false
            }

            val letters = text.filter { it.isLetter() }
            if (letters.length >= 4 && letters.all { it.isUpperCase() } && effWordCount <= 6) {
                return false
            }

            val endsWithSentencePunct = text.endsWith(".") || text.endsWith("!") || text.endsWith("?") ||
                text.endsWith("。") || text.endsWith("！") || text.endsWith("？")
            if (!isProseContinuationBlock && !prevLineIsProse && isFirstOrLastInBlock &&
                effWordCount <= 2 && !endsWithSentencePunct
            ) {
                return false
            }
        }

        return true
    }

    private fun isHeaderOrTitleBlock(
        cleanText: String,
        lineCount: Int,
        avgLineHeightPx: Float,
        medianBodyLineHeight: Float,
        hasReliableProseBaseline: Boolean
    ): Boolean {
        val effWords = effectiveWordCount(cleanText)
        val endsWithPeriod = cleanText.endsWith(".") || cleanText.endsWith("。")

        if (hasReliableProseBaseline &&
            avgLineHeightPx > medianBodyLineHeight * 1.30f &&
            avgLineHeightPx >= (medianBodyLineHeight + 9f) &&
            lineCount <= 4
        ) {
            return true
        }

        val letters = cleanText.filter { it.isLetter() }
        if (letters.length >= 4 && letters.all { it.isUpperCase() } && effWords <= 8) {
            return true
        }

        if (lineCount == 1 && effWords <= 2 && !endsWithPeriod) {
            return true
        }

        return false
    }

    private data class StyleSample(
        val bgColor: Int,
        val textColor: Int,
        val isBold: Boolean
    )

    private fun sampleDominantSurfaceAndBrightInk(
        bitmap: Bitmap,
        rect: Rect,
        avgLineHeightPx: Float,
        medianBodyLineHeight: Float
    ): StyleSample {
        val bmpW = bitmap.width
        val bmpH = bitmap.height
        if (bmpW <= 4 || bmpH <= 4) {
            return StyleSample(Color.parseColor("#0E1113"), Color.WHITE, false)
        }

        val left = max(0, rect.left - 2)
        val top = max(0, rect.top - 2)
        val right = min(bmpW - 1, rect.right + 2)
        val bottom = min(bmpH - 1, rect.bottom + 2)

        val binCounts = IntArray(512)
        val binSumR = LongArray(512)
        val binSumG = LongArray(512)
        val binSumB = LongArray(512)

        val stepX = max(1, (right - left) / 24)
        val stepY = max(1, (bottom - top) / 14)

        var bestBin = 0
        var bestBinCount = -1

        var y = top
        while (y <= bottom) {
            var x = left
            while (x <= right) {
                val px = bitmap.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                val bin = ((r shr 5) shl 6) or ((g shr 5) shl 3) or (b shr 5)
                val c = binCounts[bin] + 1
                binCounts[bin] = c
                binSumR[bin] += r
                binSumG[bin] += g
                binSumB[bin] += b
                if (c > bestBinCount) {
                    bestBinCount = c
                    bestBin = bin
                }
                x += stepX
            }
            y += stepY
        }

        val bgR = if (bestBinCount > 0) (binSumR[bestBin] / bestBinCount).toInt() else 14
        val bgG = if (bestBinCount > 0) (binSumG[bestBin] / bestBinCount).toInt() else 17
        val bgB = if (bestBinCount > 0) (binSumB[bestBin] / bestBinCount).toInt() else 19
        val bgColor = Color.rgb(bgR, bgG, bgB)
        val bgLuma = 0.299f * bgR + 0.587f * bgG + 0.114f * bgB

        var fgCount = 0
        var totalSampled = 0

        y = top
        while (y <= bottom) {
            var x = left
            while (x <= right) {
                totalSampled++
                val px = bitmap.getPixel(x, y)
                val dist = abs(Color.red(px) - bgR) + abs(Color.green(px) - bgG) + abs(Color.blue(px) - bgB)
                if (dist > 70) {
                    fgCount++
                }
                x += stepX
            }
            y += stepY
        }

        val brightTextColor = if (bgLuma < 155f) {
            Color.WHITE
        } else {
            Color.rgb(5, 8, 17)
        }

        val inkRatio = if (totalSampled > 0) fgCount.toFloat() / totalSampled.toFloat() else 0f
        val isBold = avgLineHeightPx > (medianBodyLineHeight * 1.22f) || inkRatio >= 0.28f

        return StyleSample(
            bgColor = bgColor,
            textColor = brightTextColor,
            isBold = isBold
        )
    }

    fun close() {
        if (latinRecognizerLazy.isInitialized()) runCatching { latinRecognizerLazy.value.close() }
        if (chineseRecognizerLazy.isInitialized()) runCatching { chineseRecognizerLazy.value.close() }
        if (japaneseRecognizerLazy.isInitialized()) runCatching { japaneseRecognizerLazy.value.close() }
        if (koreanRecognizerLazy.isInitialized()) runCatching { koreanRecognizerLazy.value.close() }
    }
}
