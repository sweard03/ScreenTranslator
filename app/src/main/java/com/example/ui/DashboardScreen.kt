package com.example.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.OverlaySettings
import com.example.core.model.ServiceDiagnosticsState
import com.example.core.model.SupportedLanguages
import com.example.core.model.TranslationMode
import com.example.ui.components.TerminalDotMatrixBox
import com.example.ui.components.TerminalFieldsetCard
import com.example.ui.components.TerminalPromptMonitorIcon
import com.example.ui.components.TerminalRightBracket
import com.example.ui.components.TerminalStippledDivider

@Composable
fun DashboardScreen(
    settings: OverlaySettings,
    diagnostics: ServiceDiagnosticsState,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onStartTranslatorService: () -> Unit,
    onStopTranslatorService: () -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectSourceLang: (String) -> Unit,
    onSelectTargetLang: (String) -> Unit,
    onSelectTranslationMode: (TranslationMode) -> Unit,
    onToggleOfflineOnlyMode: () -> Unit = {},
    onDismissError: () -> Unit,
    onOpenSandboxTab: () -> Unit
) {
    TerminalDotMatrixBox(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .testTag("dashboard_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                HeroLauncherCard(
                    diagnostics = diagnostics,
                    hasOverlayPermission = hasOverlayPermission,
                    settings = settings,
                    onStartTranslatorService = onStartTranslatorService,
                    onStopTranslatorService = onStopTranslatorService,
                    onOpenSandboxTab = onOpenSandboxTab
                )
            }

            item {
                AnimatedVisibility(visible = diagnostics.lastErrorLog != null) {
                    diagnostics.lastErrorLog?.let { errorMsg ->
                        ErrorDiagnosticBanner(
                            errorMessage = errorMsg,
                            onDismiss = onDismissError
                        )
                    }
                }
            }

            item {
                LanguagePairSection(
                    sourceLangCode = settings.sourceLang,
                    targetLangCode = settings.targetLang,
                    onSwapLanguages = onSwapLanguages,
                    onSelectSourceLang = onSelectSourceLang,
                    onSelectTargetLang = onSelectTargetLang
                )
            }

            item {
                TranslationModeSelectorCard(
                    selectedMode = settings.translationMode,
                    offlineOnlyMode = settings.offlineOnlyMode,
                    hasOverlayPermission = hasOverlayPermission,
                    hasNotificationPermission = hasNotificationPermission,
                    onSelectMode = onSelectTranslationMode,
                    onToggleOfflineOnlyMode = onToggleOfflineOnlyMode,
                    onRequestOverlayPermission = onRequestOverlayPermission,
                    onRequestNotificationPermission = onRequestNotificationPermission
                )
            }
        }
    }
}

@Composable
private fun HeroLauncherCard(
    diagnostics: ServiceDiagnosticsState,
    hasOverlayPermission: Boolean,
    settings: OverlaySettings,
    onStartTranslatorService: () -> Unit,
    onStopTranslatorService: () -> Unit,
    onOpenSandboxTab: () -> Unit
) {
    val isActive = diagnostics.isServiceRunning
    val srcLang = SupportedLanguages.byCode(settings.sourceLang)
    val tgtLang = SupportedLanguages.byCode(settings.targetLang)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Color.Black)
            .border(1.8.dp, Color.White, RoundedCornerShape(28.dp))
            .padding(horizontal = 20.dp, vertical = 22.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Top Header Row: [Icon] ScreenTranslator v1.5.4 + ] bracket
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_app_logo),
                        contentDescription = "Экранный переводчик",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("dashboard_app_logo")
                    )

                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "ScreenTranslator v1.5.6",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = Color.White
                        )
                        Text(
                            text = "${srcLang.shortCode} → ${tgtLang.shortCode} • ${settings.translationMode.shortBadge} • ${if (settings.offlineOnlyMode) "ОФЛАЙН" else "СЕТЬ+ОФЛАЙН"}",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = Color.White
                        )
                    }
                }

                TerminalRightBracket()
            }

            // Status Message Line
            Text(
                text = diagnostics.lastStatusMessage,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    lineHeight = 22.sp
                ),
                color = Color.White
            )

            // Two Rectangular Stat Counters: [Кадров OCR: 0] [Переведено: 0]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TerminalStatBox(
                    label = "Кадров OCR:",
                    value = "${diagnostics.framesCapturedCount}",
                    modifier = Modifier.weight(1f)
                )
                TerminalStatBox(
                    label = "Переведено:",
                    value = "${diagnostics.blocksTranslatedCount}",
                    modifier = Modifier.weight(1f)
                )
            }

            // Primary Solid White Terminal CTA Button
            if (!isActive) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White)
                        .clickable { onStartTranslatorService() }
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .testTag("start_translator_button")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = ">_",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.Black
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = if (hasOverlayPermission) {
                                    "Запустить перевод экрана"
                                } else {
                                    "Выдать доступ и запустить"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = Color.Black
                            )
                            Text(
                                text = "(${srcLang.shortCode} → ${tgtLang.shortCode})",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = Color.Black
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White)
                        .clickable { onStopTranslatorService() }
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .testTag("stop_translator_button")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "[■]",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.Black
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Остановить перевод экрана",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.Black
                            )
                            Text(
                                text = "(АКТИВЕН: ${srcLang.shortCode} → ${tgtLang.shortCode})",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.Black
                            )
                        }
                    }
                }
            }

            // Secondary Outlined Terminal Button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black)
                    .border(1.6.dp, Color.White, RoundedCornerShape(20.dp))
                    .clickable { onOpenSandboxTab() }
                    .padding(horizontal = 18.dp, vertical = 12.dp)
                    .testTag("open_sandbox_from_hero_button")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    TerminalPromptMonitorIcon()
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Протестировать перевод прямо",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 19.sp
                            ),
                            color = Color.White
                        )
                        Text(
                            text = "внутри приложения",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 19.sp
                            ),
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalStatBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black)
            .border(1.5.dp, Color.White, RoundedCornerShape(4.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
            color = Color.White
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = Color.White
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguagePairSection(
    sourceLangCode: String,
    targetLangCode: String,
    onSwapLanguages: () -> Unit,
    onSelectSourceLang: (String) -> Unit,
    onSelectTargetLang: (String) -> Unit
) {
    val src = SupportedLanguages.byCode(sourceLangCode)
    val tgt = SupportedLanguages.byCode(targetLangCode)
    var pickingMode by remember { mutableStateOf<String?>(null) } // "source", "target", or null

    TerminalFieldsetCard(
        title = "Языковая пара перевода"
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Left Box: С языка
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (pickingMode == "source") Color(0xFF1A1A1A) else Color.Black
                    )
                    .border(
                        width = if (pickingMode == "source") 2.2.dp else 1.6.dp,
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable {
                        pickingMode = if (pickingMode == "source") null else "source"
                    }
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .testTag("source_lang_card")
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "С языка:",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = Color.White
                    )
                    Text(
                        text = "${src.shortCode} •",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White
                    )
                    Text(
                        text = src.nameRu,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = Color.White
                    )
                }
            }

            // Center Circular Swap Button (<->)
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(Color.Black)
                    .border(1.6.dp, Color.White, CircleShape)
                    .clickable { onSwapLanguages() }
                    .testTag("swap_languages_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "<->",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White
                )
            }

            // Right Box: На язык
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (pickingMode == "target") Color(0xFF1A1A1A) else Color.Black
                    )
                    .border(
                        width = if (pickingMode == "target") 2.2.dp else 1.6.dp,
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable {
                        pickingMode = if (pickingMode == "target") null else "target"
                    }
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .testTag("target_lang_card")
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "На язык:",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = Color.White
                    )
                    Text(
                        text = "${tgt.shortCode} •",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White
                    )
                    Text(
                        text = tgt.nameRu,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = Color.White
                    )
                }
            }
        }

        // Expandable 12-language terminal selector grid
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    pickingMode = if (pickingMode == null) "target" else null
                }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (pickingMode == "source") {
                    "[ Выберите исходный язык (12 языков) ▲ ]"
                } else if (pickingMode == "target") {
                    "[ Выберите язык перевода (12 языков) ▲ ]"
                } else {
                    "[ Нажмите на карточку языка для смены (12 языков) ▼ ]"
                },
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFD4D4D8)
            )
        }

        AnimatedVisibility(visible = pickingMode != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isSrcMode = pickingMode == "source"
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSrcMode) Color.White else Color.Black)
                            .border(1.2.dp, Color.White, RoundedCornerShape(8.dp))
                            .clickable { pickingMode = "source" }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "С языка (${src.shortCode})",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isSrcMode) Color.Black else Color.White
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (!isSrcMode) Color.White else Color.Black)
                            .border(1.2.dp, Color.White, RoundedCornerShape(8.dp))
                            .clickable { pickingMode = "target" }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "На язык (${tgt.shortCode})",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (!isSrcMode) Color.Black else Color.White
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val availableLanguages = if (pickingMode == "source") {
                        SupportedLanguages.SOURCE_LANGUAGES
                    } else {
                        SupportedLanguages.TARGET_LANGUAGES
                    }
                    availableLanguages.forEach { lang ->
                        val isSelected = if (pickingMode == "source") {
                            lang.code == sourceLangCode
                        } else {
                            lang.code == targetLangCode
                        }
                        val tagPrefix = if (pickingMode == "source") "src_lang" else "tgt_lang"
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) Color.White else Color.Black)
                                .border(1.2.dp, Color.White, RoundedCornerShape(8.dp))
                                .clickable {
                                    if (pickingMode == "source") {
                                        if (lang.code == targetLangCode) onSwapLanguages()
                                        else onSelectSourceLang(lang.code)
                                    } else {
                                        if (lang.code == sourceLangCode) onSwapLanguages()
                                        else onSelectTargetLang(lang.code)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                .testTag("${tagPrefix}_${lang.code}")
                        ) {
                            Text(
                                text = "${lang.shortCode} • ${lang.nameRu}",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (isSelected) Color.Black else Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranslationModeSelectorCard(
    selectedMode: TranslationMode,
    offlineOnlyMode: Boolean,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    onSelectMode: (TranslationMode) -> Unit,
    onToggleOfflineOnlyMode: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    TerminalFieldsetCard(
        title = "Режим работы плавающей кнопки",
        showGearCursorIcon = true
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TerminalStippledDivider()

            TranslationMode.entries.forEach { mode ->
                val isSelected = mode == selectedMode
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) Color.White else Color.Black)
                        .border(1.5.dp, Color.White, RoundedCornerShape(14.dp))
                        .clickable { onSelectMode(mode) }
                        .padding(14.dp)
                        .testTag("mode_option_${mode.name}")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = mode.titleRu,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (isSelected) Color.Black else Color.White,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .border(
                                        1.2.dp,
                                        if (isSelected) Color.Black else Color.White,
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = mode.shortBadge,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (isSelected) Color.Black else Color.White
                                )
                            }
                        }
                        Text(
                            text = mode.subtitleRu,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isSelected) Color(0xFF18181B) else Color(0xFFD4D4D8)
                        )
                    }
                }
            }

            // PR-01 Fix: Explicit Network / Offline Privacy Mode Selector before launching capture
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (offlineOnlyMode) Color.White else Color.Black)
                    .border(1.4.dp, Color.White, RoundedCornerShape(12.dp))
                    .clickable { onToggleOfflineOnlyMode() }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("dashboard_offline_mode_toggle")
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Провайдер перевода:",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (offlineOnlyMode) Color.Black else Color.White
                        )
                        Text(
                            text = if (offlineOnlyMode) "[ ТОЛЬКО ОФЛАЙН (ML Kit) ]" else "[ ОНЛАЙН + ОФЛАЙН ]",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = if (offlineOnlyMode) Color.Black else Color.White
                        )
                    }
                    Text(
                        text = if (offlineOnlyMode) {
                            "Приватный режим: распознанный текст не покидает устройство и переводится локальной моделью ML Kit."
                        } else {
                            "Онлайн-режим: распознанный текст с экрана отправляется в сервис перевода Google (translate.googleapis.com), включая содержимое переписок и почты. Нажмите, чтобы вернуться в «Только офлайн»."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (offlineOnlyMode) Color(0xFF18181B) else Color(0xFFD4D4D8)
                    )
                }
            }

            // Compact Permissions Status inside the terminal card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
                    .border(1.2.dp, Color.White, RoundedCornerShape(12.dp))
                    .clickable {
                        if (!hasOverlayPermission) onRequestOverlayPermission()
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("grant_overlay_permission_button")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Поверх других окон:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                    Text(
                        text = if (hasOverlayPermission) "[ ОК ]" else "[ ВЫДАТЬ → ]",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black)
                        .border(1.2.dp, Color.White, RoundedCornerShape(12.dp))
                        .clickable { onRequestNotificationPermission() }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("grant_notification_permission_button")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Уведомление сервиса:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                        Text(
                            text = "[ РАЗРЕШИТЬ → ]",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorDiagnosticBanner(
    errorMessage: String,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black)
            .border(1.8.dp, Color.White, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "[!] ДИАГНОСТИКА СИСТЕМЫ",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
                Text(
                    text = "[ ЗАКРЫТЬ ✕ ]",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier
                        .clickable { onDismiss() }
                        .testTag("dismiss_error_button")
                )
            }
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White
            )
        }
    }
}
