package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-screen pure black container with subtle halftone dot-matrix background texture
 * matching the reference terminal aesthetic.
 */
@Composable
fun TerminalDotMatrixBox(
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopCenter,
    content: @Composable BoxScope.() -> Unit
) {
    // Фон рисуется одним drawRect с повторяющейся текстурой.
    // Раньше здесь был вложенный цикл примерно на 8000 drawCircle на экран —
    // при каждой инвалидации (скролл, анимация) список команд переигрывался заново.
    val density = LocalDensity.current
    val dotBrush = remember(density) {
        val stepPx = with(density) { 6.dp.roundToPx() }.coerceAtLeast(1)
        val radiusPx = with(density) { 0.85.dp.roundToPx() }.toFloat().coerceAtLeast(1f)
        val tile = android.graphics.Bitmap.createBitmap(stepPx, stepPx, android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(tile).apply {
            drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            drawCircle(
                stepPx / 2f,
                stepPx / 2f,
                radiusPx,
                android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb(255, 0x16, 0x16, 0x16)
                }
            )
        }
        ShaderBrush(
            android.graphics.BitmapShader(
                tile,
                android.graphics.Shader.TileMode.REPEAT,
                android.graphics.Shader.TileMode.REPEAT
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .drawBehind {
                drawRect(brush = dotBrush)
            },
        contentAlignment = contentAlignment,
        content = content
    )
}

/**
 * Retro-terminal card with outer rounded top/bottom arches and an inner fieldset-style
 * legend header where the [title] sits inside the top border cutout.
 */
@Composable
fun TerminalFieldsetCard(
    title: String,
    modifier: Modifier = Modifier,
    showGearCursorIcon: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val strokePx = 1.6.dp.toPx()
                val cornerPx = 24.dp.toPx()
                val topInset = 18.dp.toPx()

                // 1. Outer rounded rectangle border (creates the top arch and bottom rounded frame)
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(strokePx / 2f, strokePx / 2f),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Stroke(width = strokePx)
                )

                // 2. Inner horizontal fieldset bar at topInset with side vertical legs
                val sideInset = 6.dp.toPx()
                val bottomStop = size.height - cornerPx * 0.85f
                drawLine(
                    color = Color.White,
                    start = Offset(sideInset, topInset),
                    end = Offset(size.width - sideInset, topInset),
                    strokeWidth = strokePx
                )
                drawLine(
                    color = Color.White,
                    start = Offset(sideInset, topInset),
                    end = Offset(sideInset, bottomStop),
                    strokeWidth = strokePx
                )
                drawLine(
                    color = Color.White,
                    start = Offset(size.width - sideInset, topInset),
                    end = Offset(size.width - sideInset, bottomStop),
                    strokeWidth = strokePx
                )
            }
            .padding(top = 6.dp, start = 14.dp, end = 14.dp, bottom = 18.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Legend Title Row sitting across the inner fieldset line (y = 18.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .background(Color.Black)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (showGearCursorIcon) {
                    Box(
                        modifier = Modifier
                            .background(Color.Black)
                            .padding(horizontal = 6.dp)
                    ) {
                        TerminalGearCursorIcon(modifier = Modifier.size(28.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                content = content
            )
        }
    }
}

/**
 * Right square bracket `]` drawn in crisp white stroke next to the hero title.
 */
@Composable
fun TerminalRightBracket(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = 12.dp, height = 46.dp)) {
        val stroke = 2.dp.toPx()
        val path = Path().apply {
            moveTo(0f, stroke / 2f)
            lineTo(size.width - stroke / 2f, stroke / 2f)
            lineTo(size.width - stroke / 2f, size.height - stroke / 2f)
            lineTo(0f, size.height - stroke / 2f)
        }
        drawPath(
            path = path,
            color = Color.White,
            style = Stroke(width = stroke, cap = StrokeCap.Square, join = StrokeJoin.Miter)
        )
    }
}

/**
 * Monitor with `>_` prompt inside (`[>_]`) used on the secondary hero button.
 */
@Composable
fun TerminalPromptMonitorIcon(
    modifier: Modifier = Modifier,
    tint: Color = Color.White
) {
    Canvas(modifier = modifier.size(26.dp)) {
        val stroke = 1.8.dp.toPx()
        val w = size.width
        val h = size.height

        // Monitor screen rectangle
        val screenH = h * 0.68f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.08f, h * 0.08f),
            size = Size(w * 0.84f, screenH),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = stroke)
        )

        // Stand neck and base
        drawLine(
            color = tint,
            start = Offset(w * 0.5f, h * 0.08f + screenH),
            end = Offset(w * 0.5f, h * 0.90f),
            strokeWidth = stroke
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.28f, h * 0.90f),
            end = Offset(w * 0.72f, h * 0.90f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )

        // `>` chevron inside monitor
        val chevron = Path().apply {
            moveTo(w * 0.26f, h * 0.28f)
            lineTo(w * 0.42f, h * 0.42f)
            lineTo(w * 0.26f, h * 0.56f)
        }
        drawPath(
            path = chevron,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // `_` underscore inside monitor
        drawLine(
            color = tint,
            start = Offset(w * 0.48f, h * 0.56f),
            end = Offset(w * 0.70f, h * 0.56f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Retro gear + mouse pointer icon from the "Режим работы плавающей кнопки" header.
 */
@Composable
fun TerminalGearCursorIcon(
    modifier: Modifier = Modifier,
    tint: Color = Color.White
) {
    Canvas(modifier = modifier.size(28.dp)) {
        val stroke = 1.6.dp.toPx()
        val cx = size.width * 0.44f
        val cy = size.height * 0.44f
        val outerR = size.width * 0.30f
        val innerR = size.width * 0.14f

        // Gear circle + 8 teeth
        drawCircle(
            color = tint,
            radius = outerR * 0.78f,
            center = Offset(cx, cy),
            style = Stroke(width = stroke)
        )
        drawCircle(
            color = tint,
            radius = innerR,
            center = Offset(cx, cy),
            style = Stroke(width = stroke)
        )
        for (i in 0 until 8) {
            val angle = Math.toRadians((i * 45).toDouble())
            val sx = cx + (outerR * 0.72f * cos(angle)).toFloat()
            val sy = cy + (outerR * 0.72f * sin(angle)).toFloat()
            val ex = cx + (outerR * 1.05f * cos(angle)).toFloat()
            val ey = cy + (outerR * 1.05f * sin(angle)).toFloat()
            drawLine(
                color = tint,
                start = Offset(sx, sy),
                end = Offset(ex, ey),
                strokeWidth = stroke * 1.2f,
                cap = StrokeCap.Square
            )
        }

        // Retro cursor arrow overlapping bottom-right
        val cursorPath = Path().apply {
            moveTo(size.width * 0.52f, size.height * 0.52f)
            lineTo(size.width * 0.52f, size.height * 0.92f)
            lineTo(size.width * 0.66f, size.height * 0.80f)
            lineTo(size.width * 0.80f, size.height * 0.95f)
            lineTo(size.width * 0.90f, size.height * 0.86f)
            lineTo(size.width * 0.75f, size.height * 0.71f)
            lineTo(size.width * 0.92f, size.height * 0.68f)
            close()
        }
        drawPath(path = cursorPath, color = Color.Black)
        drawPath(
            path = cursorPath,
            color = tint,
            style = Stroke(width = stroke, join = StrokeJoin.Miter)
        )
    }
}

/**
 * Stippled horizontal bar (`::::::::::::::::`) inside terminal cards.
 */
@Composable
fun TerminalStippledDivider(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
    ) {
        val stepX = 5.dp.toPx()
        val r = 1.dp.toPx()
        var x = r * 2
        while (x < size.width - r * 2) {
            drawCircle(
                color = Color.White.copy(alpha = 0.75f),
                radius = r,
                center = Offset(x, size.height * 0.3f)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.75f),
                radius = r,
                center = Offset(x + stepX * 0.5f, size.height * 0.7f)
            )
            x += stepX
        }
    }
}

/**
 * Custom 4-column Monochrome Retro-Terminal Bottom Navigation Bar with vertical white dividers
 * matching the reference screenshot (`Экран` | `Стиль` | `Фото и Тест` | `История`).
 */
@Composable
fun TerminalBottomNavigationBar(
    currentTab: Int,
    onSelectTab: (Int) -> Unit
) {
    val items = listOf(
        Triple("Экран", "nav_tab_dashboard", 0),
        Triple("Стиль", "nav_tab_style", 1),
        Triple("Фото и Тест", "nav_tab_sandbox", 2),
        Triple("История", "nav_tab_history", 3)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Black)
    ) {
        // Top crisp white horizontal line
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.5.dp)
                .background(Color.White)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { idx, (label, tag, tabIndex) ->
                val selected = currentTab == tabIndex
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectTab(tabIndex) }
                        .padding(vertical = 6.dp, horizontal = 2.dp)
                        .testTag(tag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .then(
                                if (selected) {
                                    Modifier
                                        .border(1.dp, Color.White, RoundedCornerShape(6.dp))
                                        .background(Color(0xFF1A1A1A), RoundedCornerShape(6.dp))
                                } else {
                                    Modifier
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        when (tabIndex) {
                            0 -> NavIconMonitor(modifier = Modifier.size(26.dp))
                            1 -> NavIconPalette(modifier = Modifier.size(26.dp))
                            2 -> NavIconCamera(modifier = Modifier.size(26.dp))
                            else -> NavIconClock(modifier = Modifier.size(26.dp))
                        }
                    }

                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = if (selected) Color.White else Color(0xFFD4D4D8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Vertical white divider line between tabs (matching reference image)
                if (idx < items.lastIndex) {
                    Box(
                        modifier = Modifier
                            .width(1.3.dp)
                            .fillMaxHeight()
                            .padding(vertical = 6.dp)
                            .background(Color.White.copy(alpha = 0.85f))
                    )
                }
            }
        }
    }
}

@Composable
private fun NavIconMonitor(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.6.dp.toPx()
        val w = size.width
        val h = size.height
        val screenH = h * 0.66f

        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.08f, h * 0.06f),
            size = Size(w * 0.84f, screenH),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = stroke)
        )

        // Halftone dots inside screen matching the reference "Экран" icon
        val step = 3.2.dp.toPx()
        var py = h * 0.16f
        while (py < h * 0.06f + screenH - 2.dp.toPx()) {
            var px = w * 0.18f
            while (px < w * 0.82f) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.75f),
                    radius = 0.8.dp.toPx(),
                    center = Offset(px, py)
                )
                px += step
            }
            py += step
        }

        // Stand
        drawLine(
            color = Color.White,
            start = Offset(w * 0.42f, h * 0.06f + screenH),
            end = Offset(w * 0.36f, h * 0.90f),
            strokeWidth = stroke
        )
        drawLine(
            color = Color.White,
            start = Offset(w * 0.58f, h * 0.06f + screenH),
            end = Offset(w * 0.64f, h * 0.90f),
            strokeWidth = stroke
        )
        drawLine(
            color = Color.White,
            start = Offset(w * 0.24f, h * 0.90f),
            end = Offset(w * 0.76f, h * 0.90f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun NavIconPalette(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.6.dp.toPx()
        val r = size.minDimension * 0.42f
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        drawCircle(
            color = Color.White,
            radius = r,
            center = center,
            style = Stroke(width = stroke)
        )
        val dotR = 1.8.dp.toPx()
        drawCircle(Color.White, dotR, Offset(size.width * 0.34f, size.height * 0.38f))
        drawCircle(Color.White, dotR, Offset(size.width * 0.50f, size.height * 0.28f))
        drawCircle(Color.White, dotR, Offset(size.width * 0.66f, size.height * 0.38f))
        drawCircle(Color.White, dotR * 1.15f, Offset(size.width * 0.36f, size.height * 0.60f))
    }
}

@Composable
private fun NavIconCamera(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.6.dp.toPx()
        val w = size.width
        val h = size.height

        // Top viewfinder bump
        val bump = Path().apply {
            moveTo(w * 0.32f, h * 0.26f)
            lineTo(w * 0.38f, h * 0.14f)
            lineTo(w * 0.62f, h * 0.14f)
            lineTo(w * 0.68f, h * 0.26f)
        }
        drawPath(bump, Color.White, style = Stroke(width = stroke, join = StrokeJoin.Round))

        // Camera body
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.10f, h * 0.26f),
            size = Size(w * 0.80f, h * 0.58f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(width = stroke)
        )

        // Lens circle
        drawCircle(
            color = Color.White,
            radius = w * 0.17f,
            center = Offset(w * 0.50f, h * 0.55f),
            style = Stroke(width = stroke)
        )
    }
}

@Composable
private fun NavIconClock(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.6.dp.toPx()
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val r = size.minDimension * 0.42f

        drawCircle(
            color = Color.White,
            radius = r,
            center = center,
            style = Stroke(width = stroke)
        )
        // Hour hand (pointing up)
        drawLine(
            color = Color.White,
            start = center,
            end = Offset(center.x, center.y - r * 0.58f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        // Minute hand (pointing down-right like 4 o'clock in screenshot)
        drawLine(
            color = Color.White,
            start = center,
            end = Offset(center.x + r * 0.42f, center.y + r * 0.36f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}
