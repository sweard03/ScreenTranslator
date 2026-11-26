package com.example.core.model

import android.graphics.Color
import android.graphics.Rect
import com.google.mlkit.nl.translate.TranslateLanguage

enum class TranslationMode(val titleRu: String, val subtitleRu: String, val shortBadge: String) {
    AUTO_REALTIME(
        titleRu = "Как в браузере (Авто-замена при чтении)",
        subtitleRu = "Заменяет текст на экране и держит его неподвижно; плавно обновляет после остановки прокрутки",
        shortBadge = "АВТО"
    ),
    SINGLE_TAP(
        titleRu = "Замена текста по нажатию",
        subtitleRu = "Заменяет весь текст на экране только по нажатию на кнопку и фиксирует перевод",
        shortBadge = "ТАП"
    )
}

enum class OverlayThemePreset(
    val id: String,
    val titleRu: String,
    val bgColorInt: Int,
    val textColorInt: Int,
    val borderColorInt: Int
) {
    GRAPHITE_DARK(
        id = "graphite",
        titleRu = "Яркий белый на темном",
        bgColorInt = 0xFF10141D.toInt(),
        textColorInt = 0xFFFFFFFF.toInt(),
        borderColorInt = 0xFF3B82F6.toInt()
    ),
    COBALT_NIGHT(
        id = "cobalt",
        titleRu = "Глубокий кобальт",
        bgColorInt = 0xFF172554.toInt(),
        textColorInt = 0xFFFFFFFF.toInt(),
        borderColorInt = 0xFF60A5FA.toInt()
    ),
    EMERALD_HUD(
        id = "emerald",
        titleRu = "Яркий изумруд",
        bgColorInt = 0xFF052E16.toInt(),
        textColorInt = 0xFFFFFFFF.toInt(),
        borderColorInt = 0xFF10B981.toInt()
    ),
    HIGH_CONTRAST_LIGHT(
        id = "light",
        titleRu = "Контрастный светлый",
        bgColorInt = 0xFFFFFFFF.toInt(),
        textColorInt = 0xFF050811.toInt(),
        borderColorInt = 0xFF2563EB.toInt()
    ),
    CYBER_AMBER(
        id = "amber",
        titleRu = "Яркий янтарь",
        bgColorInt = 0xFF141210.toInt(),
        textColorInt = 0xFFFFFBEB.toInt(),
        borderColorInt = 0xFFF59E0B.toInt()
    );

    companion object {
        fun fromId(id: String): OverlayThemePreset =
            entries.find { it.id == id } ?: GRAPHITE_DARK
    }
}

enum class OcrScriptType(val badge: String) {
    LATIN("LATIN OCR"),
    CHINESE("HANZI OCR"),
    JAPANESE("KANA/KANJI OCR"),
    KOREAN("HANGUL OCR"),
    CYRILLIC("CYRILLIC OCR"),
    ARABIC("ARABIC")
}

data class SupportedLanguage(
    val code: String,
    val nameRu: String,
    val shortCode: String,
    val mlKitCode: String,
    val ocrScript: OcrScriptType = OcrScriptType.LATIN,
    val supportsSourceOcr: Boolean = true
)

object SupportedLanguages {
    val ALL = listOf(
        SupportedLanguage("en", "Английский", "EN", TranslateLanguage.ENGLISH, OcrScriptType.LATIN, supportsSourceOcr = true),
        SupportedLanguage("ru", "Русский", "RU", TranslateLanguage.RUSSIAN, OcrScriptType.CYRILLIC, supportsSourceOcr = true),
        SupportedLanguage("zh", "Китайский", "ZH", TranslateLanguage.CHINESE, OcrScriptType.CHINESE, supportsSourceOcr = true),
        SupportedLanguage("ja", "Японский", "JA", TranslateLanguage.JAPANESE, OcrScriptType.JAPANESE, supportsSourceOcr = true),
        SupportedLanguage("ko", "Корейский", "KO", TranslateLanguage.KOREAN, OcrScriptType.KOREAN, supportsSourceOcr = true),
        SupportedLanguage("de", "Немецкий", "DE", TranslateLanguage.GERMAN, OcrScriptType.LATIN, supportsSourceOcr = true),
        SupportedLanguage("es", "Испанский", "ES", TranslateLanguage.SPANISH, OcrScriptType.LATIN, supportsSourceOcr = true),
        SupportedLanguage("fr", "Французский", "FR", TranslateLanguage.FRENCH, OcrScriptType.LATIN, supportsSourceOcr = true),
        SupportedLanguage("it", "Итальянский", "IT", TranslateLanguage.ITALIAN, OcrScriptType.LATIN, supportsSourceOcr = true),
        SupportedLanguage("pt", "Португальский", "PT", TranslateLanguage.PORTUGUESE, OcrScriptType.LATIN, supportsSourceOcr = true),
        SupportedLanguage("tr", "Турецкий", "TR", TranslateLanguage.TURKISH, OcrScriptType.LATIN, supportsSourceOcr = true),
        SupportedLanguage("ar", "Арабский", "AR", TranslateLanguage.ARABIC, OcrScriptType.ARABIC, supportsSourceOcr = false)
    )

    /**
     * Source languages supported for screen OCR recognition (Latin, Chinese, Japanese, Korean, and Cyrillic).
     */
    val SOURCE_LANGUAGES: List<SupportedLanguage> = ALL.filter { it.supportsSourceOcr }

    /**
     * All 12 languages available as translation targets.
     */
    val TARGET_LANGUAGES: List<SupportedLanguage> = ALL

    fun byCode(code: String): SupportedLanguage =
        ALL.find { it.code == code } ?: ALL.first()
}

data class OverlaySettings(
    val sourceLang: String = "en",
    val targetLang: String = "ru",
    val translationMode: TranslationMode = TranslationMode.AUTO_REALTIME,
    /**
     * Приватный режим. По умолчанию ВКЛЮЧЁН: текст экрана не покидает устройство,
     * пока пользователь явно не согласится на отправку в онлайн-переводчик.
     */
    val offlineOnlyMode: Boolean = true,
    /** Согласие пользователя на передачу распознанного текста экрана внешнему переводчику. */
    val networkConsentAccepted: Boolean = false,
    val seamlessMatchOriginal: Boolean = true,
    val skipHeadersAndTitles: Boolean = true,
    val skipAuthorsAndMeta: Boolean = true,
    val themePreset: OverlayThemePreset = OverlayThemePreset.GRAPHITE_DARK,
    val backgroundAlpha: Float = 1.0f,
    val fontScale: Float = 1.22f,
    val cornerRadiusDp: Float = 8f,
    val scanIntervalMs: Long = 1800L,
    val hideOnScroll: Boolean = true,
    val saveToHistory: Boolean = true
)

data class RecognizedBlock(
    val text: String,
    val boundingBox: Rect,
    val lineBoxes: List<Rect> = listOf(boundingBox),
    val sampledBgColor: Int = 0xFF0E1113.toInt(),
    val sampledTextColor: Int = Color.WHITE,
    val estimatedTextSizePx: Float = 44f,
    val lineCount: Int = 1,
    val isBold: Boolean = false,
    val isHeaderBlock: Boolean = false,
    val isAuthorOrMetaBlock: Boolean = false,
    val isSkippedHeaderOrAuthor: Boolean = isHeaderBlock || isAuthorOrMetaBlock
)

/**
 * Итог перевода одного блока. Ошибки больше не кодируются строкой-маркером вроде "[Ошибка]",
 * потому что такой маркер невозможно отличить от легитимного перевода и он протекал
 * исходный текст экрана в оверлей.
 */
enum class TranslationStatus {
    OK,
    NETWORK_UNAVAILABLE,
    MODEL_UNAVAILABLE,
    UNSUPPORTED_LANGUAGE,
    EMPTY_SOURCE
}

data class TranslatedBlock(
    val original: String,
    val translated: String,
    val boundingBox: Rect,
    val lineBoxes: List<Rect> = listOf(boundingBox),
    val sampledBgColor: Int = 0xFF0E1113.toInt(),
    val sampledTextColor: Int = Color.WHITE,
    val estimatedTextSizePx: Float = 44f,
    val lineCount: Int = 1,
    val isBold: Boolean = false,
    val status: TranslationStatus = TranslationStatus.OK
) {
    /** Успешный перевод — только его безопасно рисовать поверх экрана. */
    val isSuccessful: Boolean get() = status == TranslationStatus.OK && translated.isNotBlank()
}

data class ServiceDiagnosticsState(
    val isServiceRunning: Boolean = false,
    val isAutoCapturing: Boolean = false,
    val framesCapturedCount: Int = 0,
    val blocksTranslatedCount: Int = 0,
    val lastStatusMessage: String = "Готов (v1.5.6 — QA-защита и приватность)",
    val lastErrorLog: String? = null
)
