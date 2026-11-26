package com.example.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import com.example.core.model.OverlaySettings
import com.example.core.model.TranslatedBlock

class OverlayRenderView(context: Context) : View(context) {
    private var blocks: List<TranslatedBlock> = emptyList()
    private var currentSettings: OverlaySettings = OverlaySettings()
    private val viewScreenOffset = IntArray(2)
    private val cardRectF = RectF()

    private val density = context.resources.displayMetrics.density

    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        isSubpixelText = true
    }

    fun updateSettings(settings: OverlaySettings) {
        currentSettings = settings
        invalidate()
    }

    fun setTranslations(newBlocks: List<TranslatedBlock>) {
        blocks = newBlocks
        invalidate()
    }

    fun hasActiveTranslations(): Boolean = blocks.isNotEmpty() && visibility == VISIBLE

    fun clear() {
        blocks = emptyList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (blocks.isEmpty()) return

        getLocationOnScreen(viewScreenOffset)
        canvas.save()
        canvas.translate(-viewScreenOffset[0].toFloat(), -viewScreenOffset[1].toFloat())

        val scale = currentSettings.fontScale.coerceIn(0.85f, 1.8f)
        val isSeamless = currentSettings.seamlessMatchOriginal
        val alphaInt = if (isSeamless) {
            255
        } else {
            (currentSettings.backgroundAlpha.coerceIn(0.75f, 1.0f) * 255).toInt()
        }
        val padPx = if (isSeamless) 3f * density else 6f * density
        val radiusPx = currentSettings.cornerRadiusDp.coerceIn(0f, 24f) * density

        for (block in blocks) {
            if (block.translated.isBlank()) continue
            val origRect = block.boundingBox
            val maxAvailableWidth = (width - origRect.left - (10 * density).toInt()).coerceAtLeast(origRect.width())
            val boxW = (origRect.width() + (18 * density).toInt())
                .coerceAtMost(maxAvailableWidth)
                .coerceAtLeast(48)
            val boxH = origRect.height().coerceAtLeast(24)

            val baseBgColor = if (isSeamless) {
                block.sampledBgColor
            } else {
                currentSettings.themePreset.bgColorInt
            }

            val bgLuma = 0.299f * Color.red(baseBgColor) +
                0.587f * Color.green(baseBgColor) +
                0.114f * Color.blue(baseBgColor)

            val fgTextColor = if (isSeamless) {
                if (bgLuma < 155f) Color.WHITE else Color.rgb(5, 8, 17)
            } else {
                currentSettings.themePreset.textColorInt
            }

            maskPaint.color = Color.argb(
                alphaInt,
                Color.red(baseBgColor),
                Color.green(baseBgColor),
                Color.blue(baseBgColor)
            )

            textPaint.color = fgTextColor
            textPaint.typeface = if (block.isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            textPaint.isFakeBoldText = block.isBold || bgLuma < 155f

            var targetTextSizePx = (block.estimatedTextSizePx * scale).coerceIn(22f, 120f)
            val minTextSizePx = (block.estimatedTextSizePx * 0.78f * scale).coerceAtLeast(22f)
            var layout: StaticLayout

            do {
                textPaint.textSize = targetTextSizePx
                layout = StaticLayout.Builder
                    .obtain(block.translated, 0, block.translated.length, textPaint, boxW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false)
                    .setLineSpacing(0f, 0.98f)
                    .build()
                targetTextSizePx -= 1.5f
            } while (layout.height > (boxH * 1.35f) && targetTextSizePx >= minTextSizePx)

            val coverRight = maxOf(origRect.right.toFloat(), origRect.left + boxW.toFloat())
            val coverBottom = maxOf(origRect.bottom.toFloat(), origRect.top + layout.height.toFloat())

            if (isSeamless) {
                // 1. Seamless mode: erase each original line and cover text bounds with flat surface color
                for (lineRect in block.lineBoxes) {
                    canvas.drawRect(
                        lineRect.left - padPx,
                        lineRect.top - padPx * 0.5f,
                        lineRect.right + padPx,
                        lineRect.bottom + padPx * 0.5f,
                        maskPaint
                    )
                }
                canvas.drawRect(
                    origRect.left - padPx,
                    origRect.top - padPx * 0.5f,
                    coverRight + padPx,
                    coverBottom + padPx * 0.5f,
                    maskPaint
                )
            } else {
                // 2. Custom Theme Preset mode (Bug #5 fix): draw rounded card with theme accent border
                cardRectF.set(
                    origRect.left - padPx,
                    origRect.top - padPx * 0.65f,
                    coverRight + padPx,
                    coverBottom + padPx * 0.65f
                )
                canvas.drawRoundRect(cardRectF, radiusPx, radiusPx, maskPaint)
                borderPaint.color = currentSettings.themePreset.borderColorInt
                canvas.drawRoundRect(cardRectF, radiusPx, radiusPx, borderPaint)
            }

            // 3. Draw the translated text in-place
            canvas.save()
            val verticalOffset = ((boxH - layout.height) / 2f).coerceAtLeast(0f)
            canvas.translate(origRect.left.toFloat(), origRect.top + verticalOffset)
            layout.draw(canvas)
            canvas.restore()
        }

        canvas.restore()
    }
}
