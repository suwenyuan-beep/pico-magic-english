package com.echoloci.spatial.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Log
import com.echoloci.spatial.model.ShadowingFontStyle
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.BoxOption
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PrimitiveBoxTopology
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3

/**
 * Unified P1「星穹黑曜鎏金玉牌」3D Spatial Word Plaque factory & shared concise Chinese meaning formatter.
 *
 * Uses the real sculpted Blender 5.2 GLB (`models/plaque/magic_word_plaque_p1.glb`, ~1,022 polys):
 *  - True 3D 45-degree cut dark obsidian-sapphire glass prism
 *  - 100% symmetrical 4 open-work 24K gold filigree corners + double outer gold rail
 *  - Symmetrical left/right 3D diamond star clasps
 *  - Top-center royal gold bezel inlaid with a dynamic 3D deep-saturated faceted gemstone:
 *      * SAPPHIRE (Deep Royal Blue)  = Learning / Default word
 *      * EMERALD  (Deep Emerald)     = Mastered / 熟词
 *      * RUBY     (Deep Pigeon Ruby) = New / Due / 生词
 *  - Optional 3D glowing rune slot ring (`models/plaque/magic_word_slot_ring.glb`):
 *      * Enabled for Object Vision (识物学词)
 *      * Disabled for Memory Palace & 4 Spell Games
 *  - Front face overlays ONLY a 100% transparent-background dynamic text layer (actual-case English,
 *    IPA phonetic + vector golden speaker icon, and concise Chinese with zero POS & <=2 meanings).
 */
object MagicWordPlaque3D {

    private const val TAG = "MagicWordPlaque3D"
    private const val PLAQUE_GLB_PATH = "models/plaque/magic_word_plaque_p1.glb"
    private const val SLOT_GLB_PATH = "models/plaque/magic_word_slot_ring.glb"

    const val PLAQUE_TEX_W = 1024
    const val PLAQUE_TEX_H = 480

    enum class PlaqueVisualStyle {
        DEFAULT_DARK,
        PALACE_FROSTED,
        VISION_HOLO_PILL,
    }

    @Volatile
    private var appContext: Context? = null

    /** Global English font style synced from the user's Study display setting for all 3D word cards. */
    @Volatile
    var preferredFontStyle: ShadowingFontStyle = ShadowingFontStyle.SANS_BOLD

    private val cachedTypefaces = java.util.concurrent.ConcurrentHashMap<ShadowingFontStyle, Typeface>()

    fun resolvePreferredEnglishTypeface(ctx: Context? = null): Typeface {
        val resolvedCtx = resolveContext(ctx)
        val style = preferredFontStyle
        cachedTypefaces[style]?.let { return it }
        val resolved = when (style) {
            ShadowingFontStyle.SANS_BOLD -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            ShadowingFontStyle.NUNITO_ROUNDED -> loadAssetTypeface(resolvedCtx, "fonts/nunito_bold.ttf")
                ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            ShadowingFontStyle.LEXEND_STUDY -> loadAssetTypeface(resolvedCtx, "fonts/lexend_bold.ttf")
                ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            ShadowingFontStyle.MAGIC_SERIF -> loadAssetTypeface(resolvedCtx, "fonts/magic_roman_serif.ttf")
                ?: Typeface.create(Typeface.SERIF, Typeface.BOLD)
            ShadowingFontStyle.PATRICK_HAND -> loadAssetTypeface(resolvedCtx, "fonts/patrick_hand.ttf")
                ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        if (resolvedCtx != null || style == ShadowingFontStyle.SANS_BOLD) {
            cachedTypefaces[style] = resolved
        }
        return resolved
    }

    private fun loadAssetTypeface(ctx: Context?, assetPath: String): Typeface? {
        if (ctx == null) return null
        return runCatching { Typeface.createFromAsset(ctx.assets, assetPath) }.getOrNull()
    }

    @Volatile
    private var cachedPlaqueTemplate: Entity? = null

    @Volatile
    private var cachedSlotTemplate: Entity? = null

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    private fun resolveContext(explicit: Context?): Context? {
        if (explicit != null && appContext == null) {
            appContext = explicit.applicationContext
        }
        return explicit ?: appContext
    }

    private val POS_TOKEN_RE = Regex(
        """(?:^|(?<=[\s;；,，。/、()（）\[\]【】]))\s*(?:interjection|interj|conj|prep|pron|abbr|adj|adv|aux|num|art|int|det|vt|vi|pl|ad|n|v|a)(?:\s*[.．]?\s*(?:[&/]|and)\s*(?:interjection|interj|conj|prep|pron|abbr|adj|adv|aux|num|art|int|det|vt|vi|pl|ad|n|v|a))*\s*[.．]?\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val GLUED_POS_RE = Regex(
        """(?<=[\u4e00-\u9fff;；,，。)\]】）])(?:interjection|interj|conj|prep|pron|abbr|adj|adv|aux|num|art|int|det|vt|vi|pl|ad|n|v|a)(?:\s*[.．])?(?=[\u4e00-\u9fff(（\[])""",
        RegexOption.IGNORE_CASE,
    )
    private val BRACKET_POS_RE = Regex(
        """[\[【(（]\s*(?:名|动|形|副|介|连|代|冠|数|感|助|及物|不及物|复|简|缩写|n\.?|v\.?|vt\.?|vi\.?|adj\.?|adv\.?)\s*[\]】)）]""",
        RegexOption.IGNORE_CASE,
    )
    private val MEANING_SPLIT_RE = Regex("""[;；、,，/\n]+""")

    /**
     * Unified Chinese meaning formatter for ALL 3D spatial word plaques & cards:
     * 1. Strips ALL part-of-speech annotations (`n.`, `v.`, `vt.`, `adj.`, `[名]`, etc.).
     * 2. Shows at most the 1st and 2nd meanings joined by ` · `.
     * 3. Enforces [maxTotalChars] (default 10 chars excluding separator): if 1st + 2nd exceeds the cap,
     *    falls back to showing ONLY the 1st meaning (clipped cleanly if the 1st alone exceeds the cap).
     */
    fun formatConciseChineseMeaning(
        rawMeaning: String,
        maxTotalChars: Int = 14,
    ): String {
        val trimmed = rawMeaning.trim()
        if (trimmed.isEmpty()) return ""

        var cleaned = BRACKET_POS_RE.replace(trimmed, " ")
        cleaned = GLUED_POS_RE.replace(cleaned, "；")
        cleaned = POS_TOKEN_RE.replace(cleaned, " ")
        cleaned = cleaned.replace(Regex("""\s+"""), " ").trim()

        val items = MEANING_SPLIT_RE.split(cleaned)
            .map { part ->
                var s = part.trim()
                s = POS_TOKEN_RE.replace(s, "").trim()
                s = s.trim('·', '.', '．', ':', '：', '-', '—', ' ')
                s
            }
            .filter { it.isNotEmpty() }
            .distinct()

        if (items.isEmpty()) return ""
        val first = items[0]
        val second = items.getOrNull(1)

        if (second != null && (first.length + second.length) <= maxTotalChars) {
            return "$first · $second"
        }
        return if (first.length > maxTotalChars) {
            first.take((maxTotalChars - 1).coerceAtLeast(1)) + "…"
        } else {
            first
        }
    }

    /**
     * Deep, saturated jewel-cut gemstone colors for the top-center 3D bezel:
     * - SAPPHIRE: Deep Royal Sapphire Blue (Learning / Default)
     * - EMERALD:  Deep Emerald Green (Mastered / 熟词)
     * - RUBY:     Deep Pigeon-Blood Ruby Red (New / Due / 生词)
     * - GOLD:     Rich Imperial Gold (Special / Crit highlight)
     */
    enum class GemAccent(
        val baseColor: Color4,
        val emissiveColor: Color4,
    ) {
        SAPPHIRE(Color4(0.02f, 0.14f, 0.62f, 1f), Color4(0.05f, 0.28f, 0.96f, 1f)),
        EMERALD(Color4(0.01f, 0.36f, 0.20f, 1f), Color4(0.04f, 0.68f, 0.38f, 1f)),
        RUBY(Color4(0.56f, 0.03f, 0.12f, 1f), Color4(0.88f, 0.08f, 0.22f, 1f)),
        GOLD(Color4(0.84f, 0.60f, 0.12f, 1f), Color4(1.00f, 0.78f, 0.22f, 1f)),
    }

    data class ThickPlaqueHandle(
        val root: Entity,
        val frontEntity: ModelEntity,
        val frontMat: UnlitMaterial,
        val sampler: MaterialTextureSampler,
        var frontTex: TextureResource,
    )

    /**
     * Renders a crisp, self-contained **2D rounded-glass spatial word card** (`1024 x 480`) with
     * zero 3D frame occlusion:
     * - Deep midnight-sapphire frosted card background + golden hairline border + top status gem dot.
     * - Preserves actual word case (`abandon`, `Monday`, etc.) — NEVER forces ALL-CAPS.
     * - Generous vertical safe zones guarantee English, IPA phonetic + speaker icon, and concise
     *   Chinese are 100% legible and never clipped or Z-fighting.
     */
    fun renderP1PlaqueBitmap(
        context: Context? = null,
        englishWord: String = "",
        chineseMeaning: String = "",
        phoneticOrHint: String = "",
        showSpeaker: Boolean = false,
        gemAccent: GemAccent = GemAccent.SAPPHIRE,
        dangerHighlight: Boolean = false,
        goldWordAccent: Boolean = true,
        visualStyle: PlaqueVisualStyle = PlaqueVisualStyle.DEFAULT_DARK,
        showPinnedStar: Boolean = false,
        frostedTintTop: Int? = null,
        frostedTintBot: Int? = null,
        omitEnglishText: Boolean = false,
        widthPx: Int = PLAQUE_TEX_W,
        heightPx: Int = PLAQUE_TEX_H,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.TRANSPARENT)

        val w = widthPx.toFloat()
        val h = heightPx.toFloat()
        val cx = w * 0.5f
        val s = minOf(w / PLAQUE_TEX_W.toFloat(), h / PLAQUE_TEX_H.toFloat()).coerceAtLeast(0.25f)

        val pad = when (visualStyle) {
            PlaqueVisualStyle.PALACE_FROSTED -> 34f * s
            PlaqueVisualStyle.VISION_HOLO_PILL -> 18f * s
            PlaqueVisualStyle.DEFAULT_DARK -> 14f * s
        }
        val cardRect = RectF(pad, pad, w - pad, h - pad)
        val corner = when (visualStyle) {
            PlaqueVisualStyle.VISION_HOLO_PILL -> cardRect.height() * 0.5f
            PlaqueVisualStyle.PALACE_FROSTED -> 40f * s
            PlaqueVisualStyle.DEFAULT_DARK -> 44f * s
        }

        when (visualStyle) {
            PlaqueVisualStyle.PALACE_FROSTED -> {
                val bgTop = when {
                    dangerHighlight -> Color.argb(186, 255, 198, 206)
                    frostedTintTop != null -> frostedTintTop
                    else -> Color.argb(176, 232, 236, 245)
                }
                val bgBot = when {
                    dangerHighlight -> Color.argb(166, 224, 148, 162)
                    frostedTintBot != null -> frostedTintBot
                    else -> Color.argb(156, 176, 184, 200)
                }
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, cardRect.top, 0f, cardRect.bottom,
                        intArrayOf(bgTop, bgBot),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                c.drawRoundRect(cardRect, corner, corner, bgPaint)

                val sheenRect = RectF(cardRect.left + 24f * s, cardRect.top + 8f * s, cardRect.right - 24f * s, cardRect.top + 46f * s)
                val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, sheenRect.top, 0f, sheenRect.bottom,
                        intArrayOf(Color.argb(72, 255, 255, 255), Color.TRANSPARENT),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                c.drawRoundRect(sheenRect, 20f * s, 20f * s, sheenPaint)

                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3.8f * s
                    color = Color.argb(215, 255, 255, 255)
                }
                c.drawRoundRect(cardRect, corner, corner, borderPaint)
            }
            PlaqueVisualStyle.VISION_HOLO_PILL -> {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, cardRect.top, 0f, cardRect.bottom,
                        intArrayOf(Color.argb(198, 28, 44, 66), Color.argb(210, 16, 28, 44)),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                c.drawRoundRect(cardRect, corner, corner, bgPaint)

                val outerGoldRect = RectF(cardRect.left - 5f * s, cardRect.top - 5f * s, cardRect.right + 5f * s, cardRect.bottom + 5f * s)
                val outerGoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 4.2f * s
                    color = Color.argb(195, 255, 214, 102)
                }
                c.drawRoundRect(outerGoldRect, outerGoldRect.height() * 0.5f, outerGoldRect.height() * 0.5f, outerGoldPaint)

                val innerCyanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3.4f * s
                    color = Color.argb(238, 92, 238, 255)
                }
                c.drawRoundRect(cardRect, corner, corner, innerCyanPaint)
            }
            PlaqueVisualStyle.DEFAULT_DARK -> {
                val bgTop = if (dangerHighlight) Color.argb(242, 42, 12, 24) else Color.argb(240, 12, 22, 46)
                val bgBot = if (dangerHighlight) Color.argb(246, 22, 7, 15) else Color.argb(246, 7, 13, 30)
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, cardRect.top, 0f, cardRect.bottom,
                        intArrayOf(bgTop, bgBot),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                c.drawRoundRect(cardRect, corner, corner, bgPaint)

                val sheenRect = RectF(cardRect.left + 26f * s, cardRect.top + 8f * s, cardRect.right - 26f * s, cardRect.top + 38f * s)
                val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, sheenRect.top, 0f, sheenRect.bottom,
                        intArrayOf(Color.argb(46, 255, 255, 255), Color.TRANSPARENT),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                c.drawRoundRect(sheenRect, 18f * s, 18f * s, sheenPaint)

                val borderColor = when {
                    dangerHighlight -> Color.argb(230, 251, 113, 133)
                    gemAccent == GemAccent.EMERALD -> Color.argb(215, 52, 211, 153)
                    gemAccent == GemAccent.RUBY -> Color.argb(220, 244, 63, 94)
                    gemAccent == GemAccent.GOLD -> Color.argb(230, 245, 200, 96)
                    else -> Color.argb(205, 232, 196, 104)
                }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 4.5f * s
                    color = borderColor
                }
                c.drawRoundRect(cardRect, corner, corner, borderPaint)

                val innerRect = RectF(cardRect.left + 10f * s, cardRect.top + 10f * s, cardRect.right - 10f * s, cardRect.bottom - 10f * s)
                val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.6f * s
                    color = Color.argb(72, 255, 240, 200)
                }
                c.drawRoundRect(innerRect, (corner - 8f * s).coerceAtLeast(8f), (corner - 8f * s).coerceAtLeast(8f), innerPaint)

                val gemColor = when (gemAccent) {
                    GemAccent.SAPPHIRE -> Color.parseColor("#60A5FA")
                    GemAccent.EMERALD -> Color.parseColor("#34D399")
                    GemAccent.RUBY -> Color.parseColor("#FB7185")
                    GemAccent.GOLD -> Color.parseColor("#FBBF24")
                }
                val gemY = cardRect.top + 28f * s
                val gemGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(75, Color.red(gemColor), Color.green(gemColor), Color.blue(gemColor))
                }
                c.drawCircle(cx, gemY, 15f * s, gemGlowPaint)
                val gemCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = gemColor
                }
                c.drawCircle(cx, gemY, 7.5f * s, gemCorePaint)
            }
        }

        val maxContentW = w * 0.84f
        val maxPillW = w * 0.80f

        val ctx = resolveContext(context)
        val enTypeface = resolvePreferredEnglishTypeface(ctx)
        val zhTypeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        val cleanEn = englishWord.trim()
        val cleanZh = formatConciseChineseMeaning(chineseMeaning)
        val cleanHint = phoneticOrHint.trim()

        val hasEn = cleanEn.isNotEmpty()
        val hasZh = cleanZh.isNotEmpty()
        val hasHint = cleanHint.isNotEmpty()

        if (hasEn && hasZh) {
            // Mode A: Actual-case English (or blank upper zone for 3D extruded word overlay) + concise Chinese
            val enY = if (hasHint || showSpeaker) h * 0.40f else h * 0.48f
            if (!omitEnglishText) {
                drawLuminousEnglish(
                    c = c,
                    text = cleanEn,
                    cx = cx,
                    baselineY = enY,
                    maxW = maxContentW,
                    startSize = (if (hasHint || showSpeaker) 82f else 116f) * s,
                    minSize = 28f * s,
                    scale = s,
                    typeface = enTypeface,
                    goldAccent = goldWordAccent,
                    danger = dangerHighlight,
                )
            }
            if (hasHint || showSpeaker) {
                drawPhoneticWithSpeaker(c, cleanHint, showSpeaker, cx, h * 0.60f, maxContentW, s)
            }
            val zhY = if (hasHint || showSpeaker) h * 0.83f else h * 0.81f
            drawCrispChinese(
                c = c,
                text = cleanZh,
                cx = cx,
                baselineY = zhY,
                maxW = maxContentW,
                startSize = (if (hasHint || showSpeaker) 48f else 60f) * s,
                minSize = 22f * s,
                scale = s,
                typeface = zhTypeface,
            )
        } else if (hasEn) {
            // Mode B: English Read-Aloud (Spell Defense) + optional phonetic pill
            val enY = if (hasHint) h * 0.47f else h * 0.59f
            drawLuminousEnglish(
                c = c,
                text = cleanEn,
                cx = cx,
                baselineY = enY,
                maxW = maxContentW,
                startSize = (if (hasHint) 92f else 108f) * s,
                minSize = 28f * s,
                scale = s,
                typeface = enTypeface,
                goldAccent = goldWordAccent,
                danger = dangerHighlight,
            )
            if (hasHint) {
                drawHintPill(c, cleanHint, cx, h * 0.78f, maxPillW, s, dangerHighlight)
            }
        } else if (hasZh) {
            // Mode C: Chinese Recall (1v1 Spell Duel) + optional hint pill
            val zhY = if (hasHint) h * 0.47f else h * 0.59f
            drawCrispChinese(
                c = c,
                text = cleanZh,
                cx = cx,
                baselineY = zhY,
                maxW = maxContentW,
                startSize = (if (hasHint) 82f else 94f) * s,
                minSize = 26f * s,
                scale = s,
                typeface = zhTypeface,
            )
            if (hasHint) {
                drawHintPill(c, cleanHint, cx, h * 0.78f, maxPillW, s, dangerHighlight)
            }
        }

        if (showPinnedStar) {
            drawPinnedGoldenStar(
                c = c,
                starCx = cardRect.left + 32f * s,
                starCy = cardRect.top + 30f * s,
                outerR = 54f * s,
                innerR = 24.5f * s,
                scale = s,
            )
        }

        return bmp
    }

    private fun drawPinnedGoldenStar(
        c: Canvas,
        starCx: Float,
        starCy: Float,
        outerR: Float,
        innerR: Float,
        scale: Float,
    ) {
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(105, 255, 214, 70)
        }
        c.drawCircle(starCx, starCy, outerR * 1.18f, glowPaint)

        val path = android.graphics.Path()
        for (i in 0 until 10) {
            val angleRad = Math.toRadians((-90.0 + i * 36.0))
            val r = if (i % 2 == 0) outerR else innerR
            val px = starCx + (r * kotlin.math.cos(angleRad)).toFloat()
            val py = starCy + (r * kotlin.math.sin(angleRad)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                starCx, starCy - outerR, starCx, starCy + outerR,
                intArrayOf(Color.parseColor("#FFF4A3"), Color.parseColor("#FFD23F"), Color.parseColor("#F59E0B")),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawPath(path, fillPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.4f * scale
            color = Color.argb(235, 255, 250, 220)
        }
        c.drawPath(path, strokePaint)
    }

    /**
     * Mounts the crisp 2D rounded-glass spatial word card onto a single lightweight flat quad
     * (replacing the heavy protruding 3D GLB bezel that previously occluded long English words
     * and phonetic/Chinese rows). Optionally attaches the 3D rune slot ring below for Object Vision.
     */
    fun createThickPlaqueEntity(
        namePrefix: String,
        widthM: Float,
        heightM: Float,
        @Suppress("UNUSED_PARAMETER") depthM: Float = 0.015f,
        frontBitmap: Bitmap,
        @Suppress("UNUSED_PARAMETER") gemAccent: GemAccent = GemAccent.SAPPHIRE,
        includeSlotRing: Boolean = false,
        @Suppress("UNUSED_PARAMETER") slotDropM: Float = 0.048f,
        context: Context? = null,
        own: (Resource) -> Unit,
    ): ThickPlaqueHandle {
        val ctx = resolveContext(context)
        val root = Entity().apply { setName("${namePrefix}_plaque_root") }

        val scaleX = widthM / 1.03f
        val scaleY = heightM / 0.464f
        val scaleZ = (scaleX + scaleY) * 0.5f

        // Optional 3D glowing rune slot ring + vertical golden tether (Object Vision only)
        if (includeSlotRing) {
            val slotInstance = cloneGlb(ctx, SLOT_GLB_PATH, isSlot = true)
            if (slotInstance != null && slotInstance.valid) {
                slotInstance.setName("${namePrefix}_slot_ring_glb")
                slotInstance.components.get<TransformComponent>()?.setScaleVector(Vector3(scaleZ, scaleZ, scaleZ))
                root.addChild(slotInstance)
            }
        }

        val frontTex = TextureResource(
            frontBitmap,
            TextureCreateOption().apply {
                name = "${namePrefix}_card_tex_${System.nanoTime()}"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.NONE
            },
        ).also(own)

        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }

        val frontMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(frontTex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also(own)

        val quadMesh = createTextQuadMesh(widthM, heightM, "${namePrefix}_card_quad").also(own)
        val frontEntity = ModelEntity(quadMesh, frontMat).apply {
            setName("${namePrefix}_card_face")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 0f, 0f))
        }
        root.addChild(frontEntity)

        return ThickPlaqueHandle(
            root = root,
            frontEntity = frontEntity,
            frontMat = frontMat,
            sampler = sampler,
            frontTex = frontTex,
        )
    }

    private fun cloneGlb(ctx: Context?, assetPath: String, isSlot: Boolean): Entity? {
        if (ctx == null) return null
        val cached = if (isSlot) cachedSlotTemplate else cachedPlaqueTemplate
        val template = if (cached != null && cached.valid) {
            cached
        } else {
            runCatching {
                ctx.assets.open(assetPath).use { stream ->
                    Entity.load(stream, ModelFormat.GLTF).also { loaded ->
                        if (isSlot) cachedSlotTemplate = loaded else cachedPlaqueTemplate = loaded
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed loading plaque GLB $assetPath", err)
            }.getOrNull()
        } ?: return null
        return runCatching {
            val cloned = template.clone(
                Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true)
            )
            if (cloned != null && cloned.valid) {
                cloned.enabled = true
                cloned
            } else {
                null
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed cloning plaque GLB $assetPath", err)
        }.getOrNull()
    }

    private fun createTextQuadMesh(width: Float, height: Float, name: String): MeshResource {
        val topV = CurvedPageMeshBuilder.detectBitmapTopV()
        val botV = 1f - topV
        val hw = width * 0.5f
        val hh = height * 0.5f
        val n = Vector3(0f, 0f, 1f)
        val model = MeshModel(
            positions = listOf(
                Vector3(-hw, -hh, 0f),
                Vector3(hw, -hh, 0f),
                Vector3(hw, hh, 0f),
                Vector3(-hw, hh, 0f),
            ),
            triangleIndices = listOf(0, 1, 2, 0, 2, 3),
            normals = listOf(n, n, n, n),
            uv0 = listOf(
                Vector2(0f, botV),
                Vector2(1f, botV),
                Vector2(1f, topV),
                Vector2(0f, topV),
            ),
        )
        return MeshResource.createWithMeshModel(model = model, bounds = null, name = "${name}_mesh")
    }

    private fun fitTextSize(
        paint: Paint,
        text: String,
        startSize: Float,
        minSize: Float,
        maxWidth: Float,
        scale: Float,
    ): Float {
        var size = startSize
        paint.textSize = size
        if (text.isEmpty() || maxWidth <= 1f) return size
        val step = (2.5f * scale).coerceAtLeast(1f)
        while (size > minSize && paint.measureText(text) > maxWidth) {
            size -= step
            paint.textSize = size
        }
        val measured = paint.measureText(text)
        if (measured > maxWidth && measured > 1f) {
            size = (size * (maxWidth / measured) * 0.98f).coerceAtLeast(10f * scale)
            paint.textSize = size
        }
        return size
    }

    private fun drawLuminousEnglish(
        c: Canvas,
        text: String,
        cx: Float,
        baselineY: Float,
        maxW: Float,
        startSize: Float,
        minSize: Float,
        scale: Float,
        typeface: Typeface,
        goldAccent: Boolean,
        danger: Boolean,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.04f
        }
        val size = fitTextSize(paint, text, startSize, minSize, maxW, scale)

        val shadowPaint = Paint(paint).apply {
            color = Color.argb(160, 3, 6, 14)
        }
        c.drawText(text, cx, baselineY + 4f * scale, shadowPaint)

        val topC = when {
            danger -> Color.parseColor("#FFE4E6")
            goldAccent -> Color.parseColor("#FFFCEB")
            else -> Color.parseColor("#F8FAFC")
        }
        val midC = when {
            danger -> Color.parseColor("#FDA4AF")
            goldAccent -> Color.parseColor("#F6D884")
            else -> Color.parseColor("#E0F2FE")
        }
        val botC = when {
            danger -> Color.parseColor("#FB7185")
            goldAccent -> Color.parseColor("#D4A346")
            else -> Color.parseColor("#93C5FD")
        }
        paint.shader = LinearGradient(
            cx, baselineY - size * 0.85f, cx, baselineY + size * 0.15f,
            intArrayOf(topC, midC, botC),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        c.drawText(text, cx, baselineY, paint)
    }

    private fun drawPhoneticWithSpeaker(
        c: Canvas,
        phonetic: String,
        showSpeaker: Boolean,
        cx: Float,
        baselineY: Float,
        maxW: Float,
        scale: Float,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C2D4EC")
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.LEFT
        }
        val speakerIconW = if (showSpeaker) 34f * scale else 0f
        val gap = if (phonetic.isNotEmpty() && showSpeaker) 12f * scale else 0f
        val availTextW = (maxW - speakerIconW - gap).coerceAtLeast(maxW * 0.5f)
        val size = fitTextSize(paint, phonetic, 36f * scale, 18f * scale, availTextW, scale)
        val textW = if (phonetic.isNotEmpty()) paint.measureText(phonetic) else 0f
        val totalW = textW + gap + speakerIconW
        val startX = cx - totalW * 0.5f

        if (phonetic.isNotEmpty()) {
            c.drawText(phonetic, startX, baselineY, paint)
        }
        if (showSpeaker) {
            val spkX = startX + textW + gap + 13f * scale
            val spkY = baselineY - size * 0.34f
            drawGoldenSpeakerIcon(c, spkX, spkY, 14f * scale, scale)
        }
    }

    private fun drawGoldenSpeakerIcon(c: Canvas, cx: Float, cy: Float, r: Float, scale: Float) {
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5D682")
            style = Paint.Style.FILL
        }
        val cone = Path().apply {
            moveTo(cx - r * 0.72f, cy - r * 0.36f)
            lineTo(cx - r * 0.28f, cy - r * 0.36f)
            lineTo(cx + r * 0.24f, cy - r * 0.82f)
            lineTo(cx + r * 0.24f, cy + r * 0.82f)
            lineTo(cx - r * 0.28f, cy + r * 0.36f)
            lineTo(cx - r * 0.72f, cy + r * 0.36f)
            close()
        }
        c.drawPath(cone, goldPaint)

        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FCE7A4")
            style = Paint.Style.STROKE
            strokeWidth = (3.0f * scale).coerceAtLeast(1.4f)
            strokeCap = Paint.Cap.ROUND
        }
        val arc1 = RectF(cx + r * 0.10f, cy - r * 0.48f, cx + r * 0.72f, cy + r * 0.48f)
        val arc2 = RectF(cx + r * 0.22f, cy - r * 0.82f, cx + r * 1.08f, cy + r * 0.82f)
        c.drawArc(arc1, -46f, 92f, false, wavePaint)
        c.drawArc(arc2, -48f, 96f, false, wavePaint)
    }

    private fun drawCrispChinese(
        c: Canvas,
        text: String,
        cx: Float,
        baselineY: Float,
        maxW: Float,
        startSize: Float,
        minSize: Float,
        scale: Float,
        typeface: Typeface,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            this.typeface = typeface
            textAlign = Paint.Align.CENTER
        }
        fitTextSize(paint, text, startSize, minSize, maxW, scale)
        val shadow = Paint(paint).apply { color = Color.argb(150, 3, 6, 14) }
        c.drawText(text, cx, baselineY + 3f * scale, shadow)
        c.drawText(text, cx, baselineY, paint)
    }

    private fun drawHintPill(
        c: Canvas,
        text: String,
        cx: Float,
        baselineY: Float,
        maxPillW: Float,
        scale: Float,
        danger: Boolean,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FDE68A")
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val padX = 44f * scale
        val size = fitTextSize(
            paint = paint,
            text = text,
            startSize = 36f * scale,
            minSize = 18f * scale,
            maxWidth = (maxPillW - padX).coerceAtLeast(maxPillW * 0.5f),
            scale = scale,
        )
        val pillW = (paint.measureText(text) + padX).coerceAtMost(maxPillW)
        val pillH = size + 22f * scale
        val rectTop = baselineY - size * 0.84f - 9f * scale
        val rect = RectF(
            cx - pillW * 0.5f,
            rectTop,
            cx + pillW * 0.5f,
            rectTop + pillH,
        )
        val cornerR = 18f * scale
        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (danger) Color.argb(195, 127, 29, 29) else Color.argb(185, 22, 38, 72)
        }
        c.drawRoundRect(rect, cornerR, cornerR, pillBg)
        val pillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (2.4f * scale).coerceAtLeast(1.2f)
            color = Color.argb(195, 232, 196, 104)
        }
        c.drawRoundRect(rect, cornerR, cornerR, pillBorder)
        c.drawText(text, cx, baselineY, paint)
    }
}
