package com.example.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.OverlaySettings
import com.example.ui.components.TerminalDotMatrixBox
import com.example.ui.components.TerminalFieldsetCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SandboxScreen(
    sandboxState: SandboxUiState,
    scenarios: List<DemoScenario>,
    settings: OverlaySettings,
    onSelectScenario: (Int) -> Unit,
    onPickBitmap: (android.graphics.Bitmap) -> Unit,
    onTranslateNow: () -> Unit,
    onToggleOverlay: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Декодирование в UI-потоке — это ANR на больших фото (4000×3000 ARGB_8888 ≈ 48 МБ
        // и единичный кадр дольше 500 мс) плюс риск OOM. Читаем и уменьшаем в фоне.
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val src = BitmapFactory.decodeStream(stream) ?: return@use null
                        val maxWidthPx = 1600
                        val ratio = min(1f, maxWidthPx.toFloat() / src.width.toFloat())
                        if (ratio >= 1f) {
                            src
                        } else {
                            Bitmap.createScaledBitmap(
                                src,
                                (src.width * ratio).toInt().coerceAtLeast(1),
                                (src.height * ratio).toInt().coerceAtLeast(1),
                                true
                            ).also { scaled -> if (scaled !== src) src.recycle() }
                        }
                    }
                }.getOrNull()
            }
            if (bmp != null) {
                onPickBitmap(bmp)
            }
        }
    }

    val currentScenario = scenarios.getOrElse(sandboxState.selectedScenarioIndex) { scenarios.first() }
    val scale = settings.fontScale.coerceIn(0.75f, 1.4f)

    TerminalDotMatrixBox(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .testTag("sandbox_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                TerminalFieldsetCard(
                    title = "Фото и проверка перевода"
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "Перевод подставляется прямо на место оригинального текста без рамок и всплывающих окошек, пропуская заголовки и имена авторов.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFD4D4D8)
                        )

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            scenarios.forEachIndexed { idx, item ->
                                val isSelected = sandboxState.customBitmap == null && sandboxState.selectedScenarioIndex == idx
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) Color.White else Color.Black)
                                        .border(1.4.dp, Color.White, RoundedCornerShape(10.dp))
                                        .clickable { onSelectScenario(idx) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("scenario_chip_$idx")
                                ) {
                                    Text(
                                        text = item.titleRu,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        ),
                                        color = if (isSelected) Color.Black else Color.White
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black)
                                .border(1.6.dp, Color.White, RoundedCornerShape(16.dp))
                                .clickable {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .padding(horizontal = 16.dp, vertical = 13.dp)
                                .testTag("pick_gallery_image_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "[+] Загрузить скриншот из галереи",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                    }
                }
            }

            item {
                val isLightPage = currentScenario.id == "ecommerce" && sandboxState.customBitmap == null
                val headerTextColor = if (isLightPage) Color(0xFF0F172A) else Color.White

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .border(1.8.dp, Color.White, RoundedCornerShape(26.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(currentScenario.bgTopHex),
                                    Color(currentScenario.bgBottomHex)
                                )
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (sandboxState.customBitmap != null) {
                                    "Загруженное изображение"
                                } else {
                                    currentScenario.titleRu
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = headerTextColor
                            )

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sandboxState.showTranslatedOverlay) Color.White else Color.Black)
                                    .border(1.4.dp, Color.White, RoundedCornerShape(8.dp))
                                    .clickable { onToggleOverlay() }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                    .testTag("toggle_sandbox_overlay_badge")
                            ) {
                                Text(
                                    text = if (sandboxState.showTranslatedOverlay) {
                                        "[ ПЕРЕВОД НА МЕСТЕ ]"
                                    } else {
                                        "[ ОРИГИНАЛ ]"
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (sandboxState.showTranslatedOverlay) Color.Black else Color.White
                                )
                            }
                        }

                        HorizontalDivider(color = headerTextColor.copy(alpha = 0.25f))

                        if (sandboxState.customBitmap != null) {
                            // asImageBitmap() создаёт новую обёртку на каждой рекомпозиции —
                            // из-за этого теряется remember-состояние Image и картинка мерцает.
                            val customImage = remember(sandboxState.customBitmap) {
                                sandboxState.customBitmap?.asImageBitmap()
                            }
                            if (customImage != null) {
                                Image(
                                    bitmap = customImage,
                                    contentDescription = "Выбранный скриншот",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, Color.White, RoundedCornerShape(14.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }

                        // Ограничиваем число блоков: они рисуются в обычной Column (не ленивой),
                        // и 100+ блоков означают такую же композицию и просадку кадров.
                        val blocksCount = maxOf(
                            sandboxState.recognizedBlocks.size,
                            sandboxState.translatedBlocks.size
                        ).coerceAtMost(60)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            for (i in 0 until blocksCount) {
                                val recBlock = sandboxState.recognizedBlocks.getOrNull(i)
                                val transBlock = sandboxState.translatedBlocks.getOrNull(i)

                                val displayText = if (sandboxState.showTranslatedOverlay && !transBlock?.translated.isNullOrBlank()) {
                                    transBlock?.translated.orEmpty()
                                } else {
                                    recBlock?.text.orEmpty()
                                }

                                val rawPx = transBlock?.estimatedTextSizePx ?: recBlock?.estimatedTextSizePx ?: 30f
                                val isBold = transBlock?.isBold ?: recBlock?.isBold ?: false
                                val textColorInt = if (settings.seamlessMatchOriginal) {
                                    transBlock?.sampledTextColor ?: recBlock?.sampledTextColor ?: currentScenario.accentHex
                                } else {
                                    settings.themePreset.textColorInt
                                }
                                val bgColorInt = if (settings.seamlessMatchOriginal) {
                                    transBlock?.sampledBgColor ?: recBlock?.sampledBgColor ?: currentScenario.bgTopHex
                                } else {
                                    settings.themePreset.bgColorInt
                                }

                                val fontSp = ((rawPx * 0.48f) * scale).coerceIn(13f, 26f)

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            Color(bgColorInt).copy(alpha = settings.backgroundAlpha),
                                            RoundedCornerShape(2.dp)
                                        )
                                        .padding(vertical = 2.dp)
                                ) {
                                    Text(
                                        text = displayText,
                                        color = Color(textColorInt),
                                        fontSize = fontSp.sp,
                                        lineHeight = (fontSp * 1.28f).sp,
                                        fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = headerTextColor.copy(alpha = 0.25f))

                        Text(
                            text = sandboxState.statusMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = headerTextColor
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White)
                                .clickable(enabled = !sandboxState.isTranslating) { onTranslateNow() }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .testTag("sandbox_translate_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (sandboxState.isTranslating) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = Color.Black,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "Подстановка перевода…",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color.Black
                                    )
                                }
                            } else {
                                Text(
                                    text = ">_ Заменить текст переводом (${settings.sourceLang.uppercase()} → ${settings.targetLang.uppercase()})",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.Black
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
