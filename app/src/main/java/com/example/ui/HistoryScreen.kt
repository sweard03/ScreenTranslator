package com.example.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.TranslationHistoryEntity
import com.example.ui.components.TerminalDotMatrixBox

@Composable
fun HistoryScreen(
    items: List<TranslationHistoryEntity>,
    searchQuery: String,
    onlyFavorites: Boolean,
    totalCount: Int = 0,
    onSearchQueryChange: (String) -> Unit,
    onToggleOnlyFavorites: () -> Unit,
    onToggleFavoriteItem: (TranslationHistoryEntity) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onClearAll: () -> Unit
) {
    val context = LocalContext.current

    TerminalDotMatrixBox(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = ">_ История переводов",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                    Text(
                        text = "Полный поиск по БД • Локальное хранение (без облачного бэкапа)",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFA1A1AA)
                    )
                }
                if (items.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black)
                            .border(1.4.dp, Color.White, RoundedCornerShape(10.dp))
                            .clickable { onClearAll() }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("clear_history_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "[ Очистить ]",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("history_search_input"),
                placeholder = {
                    Text(
                        text = "Поиск по оригиналу или переводу…",
                        color = Color(0xFFA1A1AA)
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Поиск",
                        tint = Color.White
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = Color.White,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = Color.White,
                    focusedContainerColor = Color.Black,
                    unfocusedContainerColor = Color.Black
                ),
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (!onlyFavorites) Color.White else Color.Black)
                        .border(1.4.dp, Color.White, RoundedCornerShape(10.dp))
                        .clickable { if (onlyFavorites) onToggleOnlyFavorites() }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("filter_all_history")
                ) {
                    Text(
                        // items — уже отфильтрованная выборка, поэтому счётчик «Все записи»
                        // должен браться из общего счётчика БД, иначе при активном фильтре
                        // показывалось число избранных.
                        text = "Все записи ($totalCount)",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (!onlyFavorites) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = if (!onlyFavorites) Color.Black else Color.White
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (onlyFavorites) Color.White else Color.Black)
                        .border(1.4.dp, Color.White, RoundedCornerShape(10.dp))
                        .clickable { onToggleOnlyFavorites() }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("filter_fav_history")
                ) {
                    Text(
                        text = "★ Избранные",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (onlyFavorites) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = if (onlyFavorites) Color.Black else Color.White
                    )
                }
            }

            if (items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color.Black)
                            .border(1.6.dp, Color.White, RoundedCornerShape(22.dp))
                            .padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = "История пуста",
                            tint = Color.White,
                            modifier = Modifier.size(42.dp)
                        )
                        Text(
                            text = "Журнал переводов пуст",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Все распознанные и переведенные фразы с экрана или из вкладки «Фото и Тест» появятся здесь автоматически.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFD4D4D8),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("history_list"),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(items, key = { it.id }) { item ->
                        HistoryItemCard(
                            item = item,
                            onCopy = {
                                copyToClipboard(context, item.translatedText)
                            },
                            onToggleFavorite = { onToggleFavoriteItem(item) },
                            onDelete = { onDeleteItem(item.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryItemCard(
    item: TranslationHistoryEntity,
    onCopy: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black)
            .border(1.6.dp, Color.White, RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("history_card_${item.id}")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "${item.sourceLang.uppercase()} → ${item.targetLang.uppercase()}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.Black
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.2.dp, Color.White, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = item.sourceType,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }

                Row {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (item.isFavorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                            contentDescription = "В избранное",
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Скопировать перевод",
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Удалить запись",
                            tint = Color.White
                        )
                    }
                }
            }

            Text(
                text = item.translatedText,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White
            )

            Text(
                text = item.originalText,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFD4D4D8)
            )
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    // Текст пришёл с чужого экрана — помечаем буфер как чувствительный, иначе он
    // виден в системном превью буфера и достаётся следующему сфокусированному приложению.
    val clip = ClipData.newPlainText("ScreenTranslator", text).apply {
        description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    cm.setPrimaryClip(clip)
    Toast.makeText(context.applicationContext, "Перевод скопирован (чувствительные данные)", Toast.LENGTH_SHORT).show()
}
