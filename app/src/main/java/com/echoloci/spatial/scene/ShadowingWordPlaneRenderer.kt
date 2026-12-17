package com.echoloci.spatial.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.Color as AndroidColor
import com.echoloci.spatial.model.ShadowingTextColor

/**
 * High-DPI Canvas bitmap renderer for dark-glass backdrop, flat card, and 3-layer planar parallax
 * text modes displayed during `AppScreen.SHADOWING_STUDY`.
 */
object ShadowingWordPlaneRenderer {

    const val TEX_W = 1280
    const val TEX_H = 420

    private data class ColorTriplet(
        val face: Int,
        val mid: Int,
        val shadow: Int,
    )

    private fun resolvePalette(color: ShadowingTextColor): ColorTriplet = when (color) {
        ShadowingTextColor.PURE_GOLD,
        ShadowingTextColor.RANDOM_COLORFUL -> ColorTriplet(
            face = AndroidColor.parseColor("#FFD000"),
            mid = AndroidColor.parseColor("#C89600"),
            shadow = AndroidColor.parseColor("#543A00"),
        )
        ShadowingTextColor.PURE_WHITE -> ColorTriplet(
            face = AndroidColor.parseColor("#FFFFFF"),
            mid = AndroidColor.parseColor("#CBD5E1"),
            shadow = AndroidColor.parseColor("#475569"),
        )
        ShadowingTextColor.PURE_RED -> ColorTriplet(
            face = AndroidColor.parseColor("#FF2424"),
            mid = AndroidColor.parseColor("#C21414"),
            shadow = AndroidColor.parseColor("#590808"),
        )
        ShadowingTextColor.PURE_ORANGE -> ColorTriplet(
            face = AndroidColor.parseColor("#FF7A00"),
            mid = AndroidColor.parseColor("#CC5800"),
            shadow = AndroidColor.parseColor("#5C2500"),
        )
        ShadowingTextColor.PURE_GREEN -> ColorTriplet(
            face = AndroidColor.parseColor("#18E65B"),
            mid = AndroidColor.parseColor("#0EA842"),
            shadow = AndroidColor.parseColor("#064D1E"),
        )
        ShadowingTextColor.PURE_CYAN -> ColorTriplet(
            face = AndroidColor.parseColor("#00E5FF"),
            mid = AndroidColor.parseColor("#00A3BD"),
            shadow = AndroidColor.parseColor("#004A57"),
        )
        ShadowingTextColor.PURE_BLUE -> ColorTriplet(
            face = AndroidColor.parseColor("#2979FF"),
            mid = AndroidColor.parseColor("#1652C4"),
            shadow = AndroidColor.parseColor("#0A255E"),
        )
        ShadowingTextColor.PURE_PURPLE -> ColorTriplet(
            face = AndroidColor.parseColor("#A855F7"),
            mid = AndroidColor.parseColor("#7E22CE"),
            shadow = AndroidColor.parseColor("#3B0764"),
        )
        ShadowingTextColor.PURE_BLACK -> ColorTriplet(
            face = AndroidColor.parseColor("#14171F"),
            mid = AndroidColor.parseColor("#374151"),
            shadow = AndroidColor.parseColor("#64748B"),
        )
        ShadowingTextColor.PLATINUM_SILVER -> ColorTriplet(
            face = AndroidColor.parseColor("#D8E0EC"),
            mid = AndroidColor.parseColor("#94A3B8"),
            shadow = AndroidColor.parseColor("#334155"),
        )
        ShadowingTextColor.PURE_PINK -> ColorTriplet(
            face = AndroidColor.parseColor("#FF4DA6"),
            mid = AndroidColor.parseColor("#C72477"),
            shadow = AndroidColor.parseColor("#5E0E38"),
        )
    }

    private fun drawGlassPanelSurface(canvas: Canvas, w: Float, h: Float) {
        val pad = 16f
        val rect = RectF(pad, pad, w - pad, h - pad)
        val corner = 54f

        // Deep nocturnal translucent navy glass matching the lower Chinese meaning panel
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, pad, 0f, h - pad,
                intArrayOf(
                    AndroidColor.argb(152, 14, 24, 46),
                    AndroidColor.argb(168, 9, 15, 30),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, corner, corner, bgPaint)

        // Subtle top glass sheen
        val highlightRect = RectF(pad + 18f, pad + 6f, w - pad - 18f, pad + 42f)
        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, highlightRect.top, 0f, highlightRect.bottom,
                intArrayOf(AndroidColor.argb(46, 255, 255, 255), AndroidColor.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(highlightRect, 20f, 20f, highlightPaint)

        // Crisp warm-gold glass rim matching EchoGlassPanel
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            color = AndroidColor.argb(138, 232, 202, 130)
        }
        canvas.drawRoundRect(rect, corner, corner, rimPaint)
    }

    /**
     * Renders a standalone dark-glass backing panel for `EXTRUDED_3D_BACKDROP` so it visually
     * matches the lower Chinese meaning panel identically.
     */
    fun renderBackdropPanelBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_W, TEX_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawGlassPanelSurface(canvas, TEX_W.toFloat(), TEX_H.toFloat())
        return bmp
    }

    /**
     * Renders crisp floating planar word text on a transparent canvas (no backdrop board),
     * honoring the user's selected [typeface], [textColor], and unified [targetTextSizePx].
     */
    fun renderFlatCardBitmap(
        word: String,
        reading: String,
        isJapanese: Boolean,
        typeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
        textColor: ShadowingTextColor = ShadowingTextColor.PURE_GOLD,
        targetTextSizePx: Float? = null,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_W, TEX_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(AndroidColor.TRANSPARENT)

        val palette = resolvePalette(textColor)
        drawWordAndFurigana(
            canvas = canvas,
            word = word,
            reading = reading,
            isJapanese = isJapanese,
            typeface = typeface,
            mainColor = palette.face,
            readingColor = palette.mid,
            strokeWidth = 3f,
            strokeColor = withAlpha(palette.shadow, 170),
            targetTextSizePx = targetTextSizePx,
        )
        return bmp
    }

    /**
     * Renders one parallax depth layer (`0` = back echo, `1` = mid accent halo, `2` = crisp foreground)
     * on a transparent canvas so 3 stacked planar quads form a sculpted floating hologram
     * honoring the user's selected [typeface], [textColor], and unified [targetTextSizePx].
     */
    fun renderLayeredPlaneBitmap(
        word: String,
        reading: String,
        isJapanese: Boolean,
        layerIndex: Int,
        typeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
        textColor: ShadowingTextColor = ShadowingTextColor.PURE_GOLD,
        targetTextSizePx: Float? = null,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_W, TEX_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(AndroidColor.TRANSPARENT)

        val palette = resolvePalette(textColor)

        when (layerIndex) {
            0 -> {
                // Back depth plate (deep tinted shadow echo)
                val backInk = withAlpha(palette.shadow, 165)
                drawWordAndFurigana(
                    canvas = canvas,
                    word = word,
                    reading = reading,
                    isJapanese = isJapanese,
                    typeface = typeface,
                    mainColor = backInk,
                    readingColor = backInk,
                    strokeWidth = 10f,
                    strokeColor = backInk,
                    targetTextSizePx = targetTextSizePx,
                )
            }
            1 -> {
                // Mid metallic extrusion plane
                val midMain = withAlpha(palette.mid, 210)
                drawWordAndFurigana(
                    canvas = canvas,
                    word = word,
                    reading = reading,
                    isJapanese = isJapanese,
                    typeface = typeface,
                    mainColor = midMain,
                    readingColor = midMain,
                    strokeWidth = 5f,
                    strokeColor = midMain,
                    targetTextSizePx = targetTextSizePx,
                )
            }
            else -> {
                // Front razor-sharp main face + accent contrast outline
                drawWordAndFurigana(
                    canvas = canvas,
                    word = word,
                    reading = reading,
                    isJapanese = isJapanese,
                    typeface = typeface,
                    mainColor = palette.face,
                    readingColor = palette.face,
                    strokeWidth = 3.5f,
                    strokeColor = withAlpha(palette.mid, 220),
                    targetTextSizePx = targetTextSizePx,
                )
            }
        }
        return bmp
    }

    private fun drawWordAndFurigana(
        canvas: Canvas,
        word: String,
        reading: String,
        isJapanese: Boolean,
        typeface: Typeface,
        mainColor: Int,
        readingColor: Int,
        strokeWidth: Float,
        strokeColor: Int,
        targetTextSizePx: Float? = null,
    ) {
        val cleanWord = word.trim().ifEmpty { "Word" }
        val cleanReading = reading.trim()
        val hasFuri = false && isJapanese && cleanReading.isNotEmpty() && cleanReading != cleanWord

        val mainSize = targetTextSizePx ?: adaptiveMainSizePx(cleanWord)
        val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
            textSize = mainSize
            this.typeface = typeface
        }
        val maxMainW = TEX_W - 100f
        val measuredMainW = mainPaint.measureText(cleanWord)
        if (measuredMainW > maxMainW && measuredMainW > 0f) {
            mainPaint.textSize = (mainSize * (maxMainW / measuredMainW)).coerceAtLeast(72f)
        }
        val textBounds = Rect()
        mainPaint.getTextBounds(cleanWord, 0, cleanWord.length, textBounds)
        val maxMainH = TEX_H - 64f
        if (textBounds.height() > maxMainH && textBounds.height() > 0) {
            mainPaint.textSize = (mainPaint.textSize * (maxMainH / textBounds.height().toFloat())).coerceAtLeast(72f)
            mainPaint.getTextBounds(cleanWord, 0, cleanWord.length, textBounds)
        }

        // Exact visual ink-bounds centering horizontally and vertically
        val drawX = TEX_W * 0.5f - textBounds.exactCenterX()
        val baselineY = TEX_H * 0.5f - textBounds.exactCenterY()

        if (hasFuri) {
            val furiSize = (mainPaint.textSize * 0.36f).coerceIn(32f, 52f)
            val furiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                textSize = furiSize
                this.typeface = typeface
            }
            val furiW = furiPaint.measureText(cleanReading)
            if (furiW > maxMainW && furiW > 0f) {
                furiPaint.textSize = (furiSize * (maxMainW / furiW)).coerceAtLeast(24f)
            }
            val fm = mainPaint.fontMetrics
            val furiY = (baselineY + fm.ascent - 24f).coerceAtLeast(78f)
            if (strokeWidth > 0f) {
                furiPaint.style = Paint.Style.STROKE
                furiPaint.strokeWidth = strokeWidth * 0.7f
                furiPaint.color = strokeColor
                canvas.drawText(cleanReading, TEX_W * 0.5f, furiY, furiPaint)
            }
            furiPaint.style = Paint.Style.FILL
            furiPaint.color = readingColor
            canvas.drawText(cleanReading, TEX_W * 0.5f, furiY, furiPaint)
        }

        if (strokeWidth > 0f) {
            mainPaint.style = Paint.Style.STROKE
            mainPaint.strokeWidth = strokeWidth
            mainPaint.color = strokeColor
            canvas.drawText(cleanWord, drawX, baselineY, mainPaint)
        }
        mainPaint.style = Paint.Style.FILL
        mainPaint.color = mainColor
        canvas.drawText(cleanWord, drawX, baselineY, mainPaint)
    }

    private fun adaptiveMainSizePx(word: String): Float {
        // Matches SpatialSceneController's 96f * adaptiveScaleForWord(0.00137f, 0.00085f) at 0.0005 m/px
        val len = word.length.coerceAtLeast(1)
        val scale = if (len <= 9) {
            0.00137f
        } else {
            (0.00137f * (9f / len.toFloat())).coerceAtLeast(0.00085f)
        }
        return (96f * scale) / 0.0005f
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return AndroidColor.argb(
            alpha.coerceIn(0, 255),
            AndroidColor.red(color),
            AndroidColor.green(color),
            AndroidColor.blue(color),
        )
    }
}
