package com.echoloci.spatial.scene

import android.content.Context
import android.graphics.Typeface
import com.echoloci.spatial.model.ShadowingFontStyle
import com.echoloci.spatial.model.ShadowingTextColor
import com.echoloci.spatial.text3d.Text3DStyle
import com.pico.spatial.core.math.Color4

/**
 * Shared 3D metallic PBR palette and Cinzel classical Roman serif resolver used across
 * Study, Spell Defense, 1v1 Spell Duel, Spell Casting Arena, and Spell Practice Sanctuary.
 */
object Text3DMetallicPalette {
    @Volatile
    private var cachedMagicSerif: Typeface? = null
    @Volatile
    private var cachedNunito: Typeface? = null
    @Volatile
    private var cachedLexend: Typeface? = null
    @Volatile
    private var cachedPatrick: Typeface? = null

    @Volatile
    private var lastRandomColor: ShadowingTextColor = ShadowingTextColor.PURE_GOLD

    fun cachedMagicSerifOrDefault(): Typeface =
        cachedMagicSerif ?: Typeface.create(Typeface.SERIF, Typeface.BOLD)

    private fun loadAssetTypeface(
        context: Context,
        assetPath: String,
        fallback: Typeface,
    ): Typeface = runCatching {
        Typeface.createFromAsset(context.assets, assetPath)
    }.getOrElse { fallback }

    fun resolveTypeface(context: Context, style: ShadowingFontStyle): Typeface {
        return when (style) {
            ShadowingFontStyle.SANS_BOLD -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            ShadowingFontStyle.NUNITO_ROUNDED -> {
                cachedNunito ?: Typeface.create(
                    loadAssetTypeface(context, "fonts/nunito_bold.ttf", Typeface.SANS_SERIF),
                    Typeface.BOLD,
                ).also { cachedNunito = it }
            }
            ShadowingFontStyle.LEXEND_STUDY -> {
                cachedLexend ?: Typeface.create(
                    loadAssetTypeface(context, "fonts/lexend_bold.ttf", Typeface.SANS_SERIF),
                    Typeface.BOLD,
                ).also { cachedLexend = it }
            }
            ShadowingFontStyle.MAGIC_SERIF -> {
                cachedMagicSerif ?: loadAssetTypeface(
                    context,
                    "fonts/magic_roman_serif_bold.ttf",
                    Typeface.create(Typeface.SERIF, Typeface.BOLD),
                ).also { cachedMagicSerif = it }
            }
            ShadowingFontStyle.PATRICK_HAND -> {
                cachedPatrick ?: loadAssetTypeface(
                    context,
                    "fonts/patrick_hand.ttf",
                    Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                ).also { cachedPatrick = it }
            }
        }
    }

    fun pickColor(requested: ShadowingTextColor): ShadowingTextColor {
        if (!requested.isRandom) return requested
        val candidates = ShadowingTextColor.FIXED_PALETTE.filter { it != lastRandomColor }
        val picked = candidates.random()
        lastRandomColor = picked
        return picked
    }

    fun buildStyle(
        textSizePx: Float,
        depthMeters: Float,
        scaleMeters: Float,
        requestedColor: ShadowingTextColor = ShadowingTextColor.PURE_GOLD,
        emissiveBoost: Float = 1.0f,
    ): Text3DStyle {
        val resolved = pickColor(requestedColor)
        fun pureStyle(
            r: Float, g: Float, b: Float,
            sr: Float = r * 0.26f, sg: Float = g * 0.26f, sb: Float = b * 0.26f,
            faceEmissive: Float = 0.18f,
            sideEmissive: Float = 0.0f,
            metallic: Float = 0.34f,
            roughness: Float = 0.38f,
            sideMetallic: Float = 0.85f,
            sideRoughness: Float = 0.34f,
        ) = Text3DStyle(
            textSizePx = textSizePx,
            depthMeters = depthMeters,
            scaleMeters = scaleMeters,
            faceColor = Color4(r, g, b, 1f),
            faceEmissiveColor = Color4(r, g, b, 1f),
            faceEmissiveIntensity = faceEmissive * emissiveBoost,
            sideColor = Color4(sr, sg, sb, 1f),
            sideEmissiveColor = Color4(sr, sg, sb, 1f),
            sideEmissiveIntensity = sideEmissive * emissiveBoost,
            accentGlowColor = Color4(r, g, b, 1f),
            metallic = metallic,
            roughness = roughness,
            sideMetallic = sideMetallic,
            sideRoughness = sideRoughness,
        )
        return when (resolved) {
            ShadowingTextColor.PURE_GOLD,
            ShadowingTextColor.RANDOM_COLORFUL -> pureStyle(1.00f, 0.80f, 0.06f, 0.26f, 0.16f, 0.03f, faceEmissive = 0.22f)
            ShadowingTextColor.PURE_WHITE -> pureStyle(1.00f, 1.00f, 1.00f, 0.28f, 0.30f, 0.34f, faceEmissive = 0.24f)
            ShadowingTextColor.PURE_RED -> pureStyle(0.88f, 0.04f, 0.05f, 0.26f, 0.02f, 0.02f)
            ShadowingTextColor.PURE_ORANGE -> pureStyle(0.96f, 0.30f, 0.01f, 0.28f, 0.08f, 0.01f)
            ShadowingTextColor.PURE_GREEN -> pureStyle(0.02f, 0.72f, 0.16f, 0.01f, 0.22f, 0.05f)
            ShadowingTextColor.PURE_CYAN -> pureStyle(0.00f, 0.68f, 0.86f, 0.00f, 0.20f, 0.26f)
            ShadowingTextColor.PURE_BLUE -> pureStyle(0.04f, 0.26f, 0.94f, 0.02f, 0.08f, 0.28f)
            ShadowingTextColor.PURE_PURPLE -> pureStyle(0.56f, 0.16f, 0.94f, 0.16f, 0.05f, 0.28f)
            ShadowingTextColor.PURE_BLACK -> pureStyle(0.08f, 0.09f, 0.12f, 0.04f, 0.05f, 0.07f, faceEmissive = 0.03f)
            ShadowingTextColor.PLATINUM_SILVER -> pureStyle(0.84f, 0.88f, 0.94f, 0.24f, 0.26f, 0.30f, faceEmissive = 0.22f)
            ShadowingTextColor.PURE_PINK -> pureStyle(0.94f, 0.16f, 0.54f, 0.26f, 0.05f, 0.16f)
        }
    }
}
