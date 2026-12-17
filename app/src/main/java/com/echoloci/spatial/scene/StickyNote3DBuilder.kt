package com.echoloci.spatial.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.echoloci.spatial.model.PalaceNoteColor
import com.echoloci.spatial.model.PalaceNoteStyle
import com.echoloci.spatial.model.ShadowingTextColor
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.text3d.BuiltTextMesh
import com.echoloci.spatial.text3d.SpatialText3DMeshFactory
import com.echoloci.spatial.text3d.Text3DStyle
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.BoxOption
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PrimitiveBoxTopology
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.max
import android.graphics.Color as AndroidColor

/**
 * Result bundle holding a procedural 3D Memory Palace word anchor and separated hit zones
 * ([wordHitEntityIds] for dual-voice audio playback vs [panelHitEntityIds] for opening the
 * study & appearance panel).
 */
data class BuiltStickyNote3D(
    val root: Entity,
    val wordEntity: Entity?,
    val panelEntity: Entity?,
    val wordHitEntityIds: List<Long>,
    val panelHitEntityIds: List<Long>,
    val hitEntityIds: List<Long>,
    val ownedResources: List<Resource>,
)

/**
 * Procedural 3D spatial word-anchor builder for EchoLoci's Memory Palace.
 *
 * Defaults to Scheme 2 (`FLOATING_CAPSULE`): a borderless floating extruded 3D English word over a
 * minimal translucent frosted-glass Chinese meaning capsule (with no IPA phonetic or speaker icon)
 * and a subtle vertical spatial tether. Supports per-word styles (`FLOATING_CAPSULE`,
 * `FROSTED_PLAQUE`, `PURE_WORD`) and 6 customizable color themes plus FSRS review glow indicators.
 */
object StickyNote3DBuilder {

    const val NOTE_WIDTH_M = 0.31f
    const val NOTE_HEIGHT_M = 0.185f

    private const val CAPSULE_W_M = 0.31f
    private const val CAPSULE_H_M = 0.060f
    private const val CAPSULE_TEX_W = 768
    private const val CAPSULE_TEX_H = 152

    private const val HANDLE_W_M = 0.082f
    private const val HANDLE_H_M = 0.034f
    private const val HANDLE_TEX_W = 256
    private const val HANDLE_TEX_H = 104

    private data class NotePalette(
        val faceColor: Color4,
        val sideColor: Color4,
        val emissiveColor: Color4,
        val emissiveIntensity: Float,
        val metallic: Float,
        val roughness: Float,
        val dotColorInt: Int,
        val borderColorInt: Int,
        val glassTintTopInt: Int,
        val glassTintBotInt: Int,
        val plaqueBoxTint: Color4,
    )

    private val POS_PREFIX_RE = Regex(
        """(?:^|(?<=[\s;；,，。)\]}）]))\s*(?:interjection|interj|adj|adv|prep|conj|pron|abbr|aux|num|art|int|det|vt|vi|pl|ad|n|v|a)(?:\s*[.．]?\s*(?:[&/]|and)\s*(?:interjection|interj|adj|adv|prep|conj|pron|abbr|aux|num|art|int|det|vt|vi|pl|ad|n|v|a))*\s*[.．]?\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val GLUED_POS_RE = Regex(
        """(?<=[\u4e00-\u9fff;；,，。)\]】）])(?:interjection|interj|adj|adv|prep|conj|pron|abbr|aux|num|art|int|det|vt|vi|pl|ad|n|v|a)(?:\s*[.．])?(?=[\u4e00-\u9fff(（\[])"""
    )

    fun buildStickyNoteEntity(
        textFactory: SpatialText3DMeshFactory,
        wordId: String,
        wordEntry: WordEntry?,
        fallbackLabel: String,
        @Suppress("UNUSED_PARAMETER") locationLabel: String,
        noteStyle: PalaceNoteStyle = PalaceNoteStyle.PURE_WORD,
        noteColor: PalaceNoteColor = PalaceNoteColor.PORCELAIN_GOLD,
        isDueForReview: Boolean,
        isPreview: Boolean,
        isSelected: Boolean,
    ): BuiltStickyNote3D {
        val owned = ArrayList<Resource>(12)
        fun <T : Resource> own(r: T): T {
            owned.add(r)
            return r
        }

        val wordText = wordEntry?.word?.ifBlank { fallbackLabel } ?: fallbackLabel
        val rawMeaning = wordEntry?.meaningZh.orEmpty().trim()
        val cleanMeaning = MagicWordPlaque3D.formatConciseChineseMeaning(rawMeaning)
        val effectiveStyle = noteStyle
        val palette = resolvePalette(noteColor, isDueForReview = isDueForReview && !isPreview)

        val root = Entity().apply {
            setName(if (isPreview) "palace_preview_note_$wordId" else "palace_note_$wordId")
        }

        val wordHitIds = ArrayList<Long>(6)
        val panelHitIds = ArrayList<Long>(6)
        var wordEntity: Entity? = null
        var panelEntity: Entity? = null

        val gemAccent = when {
            isDueForReview && !isPreview -> MagicWordPlaque3D.GemAccent.RUBY
            noteColor == PalaceNoteColor.MINT_JADE -> MagicWordPlaque3D.GemAccent.EMERALD
            else -> MagicWordPlaque3D.GemAccent.SAPPHIRE
        }

        when (effectiveStyle) {
            PalaceNoteStyle.FLOATING_CAPSULE,
            PalaceNoteStyle.FROSTED_PLAQUE -> {
                // Real 3D cut-glass & open-work 24K gold GLB plaque (no floor ring in Memory Palace)
                val plaqueW = 0.34f
                val plaqueH = 0.152f
                val plaqueD = 0.015f
                val (tintTop, tintBot) = when (noteColor) {
                    PalaceNoteColor.PORCELAIN_GOLD -> null to null
                    PalaceNoteColor.ICE_BLUE -> android.graphics.Color.argb(188, 148, 206, 255) to android.graphics.Color.argb(168, 86, 152, 228)
                    PalaceNoteColor.MINT_JADE -> android.graphics.Color.argb(188, 134, 236, 204) to android.graphics.Color.argb(168, 62, 182, 148)
                    PalaceNoteColor.ROSE_QUARTZ -> android.graphics.Color.argb(190, 255, 176, 204) to android.graphics.Color.argb(170, 218, 110, 148)
                    PalaceNoteColor.AMBER_GOLD -> android.graphics.Color.argb(190, 255, 224, 142) to android.graphics.Color.argb(170, 224, 166, 72)
                    PalaceNoteColor.OBSIDIAN_SILVER -> android.graphics.Color.argb(202, 74, 88, 114) to android.graphics.Color.argb(188, 42, 52, 74)
                }
                val plaqueBmp = MagicWordPlaque3D.renderP1PlaqueBitmap(
                    englishWord = wordText,
                    chineseMeaning = cleanMeaning,
                    phoneticOrHint = "",
                    showSpeaker = false,
                    gemAccent = gemAccent,
                    dangerHighlight = isDueForReview && !isPreview,
                    goldWordAccent = false,
                    visualStyle = MagicWordPlaque3D.PlaqueVisualStyle.PALACE_FROSTED,
                    showPinnedStar = false,
                    frostedTintTop = tintTop,
                    frostedTintBot = tintBot,
                )
                val thickPlaque = MagicWordPlaque3D.createThickPlaqueEntity(
                    namePrefix = "palace_p1_$wordId",
                    widthM = plaqueW,
                    heightM = plaqueH,
                    depthM = plaqueD,
                    frontBitmap = plaqueBmp,
                    gemAccent = gemAccent,
                    includeSlotRing = false,
                    own = { own(it) },
                )
                plaqueBmp.recycle()
                root.addChild(thickPlaque.root)
                panelEntity = thickPlaque.root
                if (!isPreview) {
                    attachPinned3DStar(
                        textFactory = textFactory,
                        root = root,
                        wordId = wordId,
                        plaqueW = plaqueW,
                        plaqueH = plaqueH,
                    )
                }

                val wordHitbox = createHitboxEntity(
                    name = "palace_word_hitbox_$wordId",
                    size = Vector3(plaqueW + 0.03f, plaqueH * 0.56f, 0.085f),
                    position = Vector3(0f, plaqueH * 0.22f, 0.008f),
                    own = ::own,
                )
                root.addChild(wordHitbox)
                wordHitIds.add(wordHitbox.id)

                val panelHitbox = createHitboxEntity(
                    name = "palace_panel_hitbox_$wordId",
                    size = Vector3(plaqueW + 0.03f, plaqueH * 0.52f, 0.085f),
                    position = Vector3(0f, -plaqueH * 0.24f, 0.008f),
                    own = ::own,
                )
                root.addChild(panelHitbox)
                panelHitIds.add(panelHitbox.id)
                collectEntitySubtreeIds(thickPlaque.root, panelHitIds)
            }

            PalaceNoteStyle.PURE_WORD -> {
                // 3D词卡: same frosted glass planar backing (6-color tint + top-left golden star + bottom Chinese)
                // with real extruded 3D English letters mounted directly in front of the upper half!
                val plaqueW = 0.34f
                val plaqueH = 0.152f
                val plaqueD = 0.015f
                val (tintTop, tintBot) = when (noteColor) {
                    PalaceNoteColor.PORCELAIN_GOLD -> null to null
                    PalaceNoteColor.ICE_BLUE -> android.graphics.Color.argb(188, 148, 206, 255) to android.graphics.Color.argb(168, 86, 152, 228)
                    PalaceNoteColor.MINT_JADE -> android.graphics.Color.argb(188, 134, 236, 204) to android.graphics.Color.argb(168, 62, 182, 148)
                    PalaceNoteColor.ROSE_QUARTZ -> android.graphics.Color.argb(190, 255, 176, 204) to android.graphics.Color.argb(170, 218, 110, 148)
                    PalaceNoteColor.AMBER_GOLD -> android.graphics.Color.argb(190, 255, 224, 142) to android.graphics.Color.argb(170, 224, 166, 72)
                    PalaceNoteColor.OBSIDIAN_SILVER -> android.graphics.Color.argb(202, 74, 88, 114) to android.graphics.Color.argb(188, 42, 52, 74)
                }
                val plaqueBmp = MagicWordPlaque3D.renderP1PlaqueBitmap(
                    englishWord = wordText,
                    chineseMeaning = cleanMeaning,
                    phoneticOrHint = "",
                    showSpeaker = false,
                    gemAccent = gemAccent,
                    dangerHighlight = isDueForReview && !isPreview,
                    goldWordAccent = false,
                    visualStyle = MagicWordPlaque3D.PlaqueVisualStyle.PALACE_FROSTED,
                    showPinnedStar = false,
                    frostedTintTop = tintTop,
                    frostedTintBot = tintBot,
                    omitEnglishText = true,
                )
                val thickPlaque = MagicWordPlaque3D.createThickPlaqueEntity(
                    namePrefix = "palace_p3d_$wordId",
                    widthM = plaqueW,
                    heightM = plaqueH,
                    depthM = plaqueD,
                    frontBitmap = plaqueBmp,
                    gemAccent = gemAccent,
                    includeSlotRing = false,
                    own = { own(it) },
                )
                plaqueBmp.recycle()
                root.addChild(thickPlaque.root)
                panelEntity = thickPlaque.root
                if (!isPreview) {
                    attachPinned3DStar(
                        textFactory = textFactory,
                        root = root,
                        wordId = wordId,
                        plaqueW = plaqueW,
                        plaqueH = plaqueH,
                    )
                }

                // Pure bright white extruded 3D English word (matching 2D planar card text color) with chunky 2.4cm depth
                val wordStyle = Text3DMetallicPalette.buildStyle(
                    textSizePx = 76f,
                    depthMeters = 0.024f,
                    scaleMeters = adaptiveWordScale(wordText) * 0.85f,
                    requestedColor = ShadowingTextColor.PURE_WHITE,
                    emissiveBoost = 1.15f,
                )
                val createdWord = textFactory.createWordEntity(
                    text = wordText,
                    style = wordStyle,
                    interactable = false,
                    typeface = MagicWordPlaque3D.resolvePreferredEnglishTypeface(),
                )
                val rawW = (createdWord?.second?.widthMeters ?: 0.20f).coerceAtLeast(0.01f)
                val rawH = (createdWord?.second?.heightMeters ?: 0.045f).coerceAtLeast(0.01f)
                val fitScale = minOf(1.0f, 0.26f / rawW, 0.056f / rawH).coerceIn(0.20f, 1.0f)
                val createdWordEnt = createdWord?.first?.apply {
                    setName("palace_word_3d_$wordId")
                    components.get<TransformComponent>()?.apply {
                        setPosition(Vector3(0f, 0.020f, 0.018f))
                        if (fitScale < 0.999f) {
                            setScaleVector(Vector3(fitScale, fitScale, fitScale))
                        }
                    }
                }
                wordEntity = createdWordEnt
                if (createdWordEnt != null) {
                    root.addChild(createdWordEnt)
                    collectEntitySubtreeIds(createdWordEnt, wordHitIds)
                }

                val wordHitbox = createHitboxEntity(
                    name = "palace_word_hitbox_$wordId",
                    size = Vector3(plaqueW + 0.03f, plaqueH * 0.56f, 0.085f),
                    position = Vector3(0f, plaqueH * 0.22f, 0.012f),
                    own = ::own,
                )
                root.addChild(wordHitbox)
                wordHitIds.add(wordHitbox.id)

                val panelHitbox = createHitboxEntity(
                    name = "palace_panel_hitbox_$wordId",
                    size = Vector3(plaqueW + 0.03f, plaqueH * 0.52f, 0.085f),
                    position = Vector3(0f, -plaqueH * 0.24f, 0.008f),
                    own = ::own,
                )
                root.addChild(panelHitbox)
                panelHitIds.add(panelHitbox.id)
                collectEntitySubtreeIds(thickPlaque.root, panelHitIds)
            }
        }

        val allHits = (wordHitIds + panelHitIds).distinct()
        return BuiltStickyNote3D(
            root = root,
            wordEntity = wordEntity,
            panelEntity = panelEntity,
            wordHitEntityIds = wordHitIds.distinct(),
            panelHitEntityIds = panelHitIds.distinct(),
            hitEntityIds = allHits,
            ownedResources = owned,
        )
    }

    private fun resolvePalette(color: PalaceNoteColor, isDueForReview: Boolean): NotePalette {
        val effectiveColor = if (isDueForReview && color == PalaceNoteColor.PORCELAIN_GOLD) {
            PalaceNoteColor.ICE_BLUE
        } else {
            color
        }
        val base = when (effectiveColor) {
            PalaceNoteColor.PORCELAIN_GOLD -> NotePalette(
                faceColor = Color4(0.98f, 0.96f, 0.91f, 1f),
                sideColor = Color4(0.84f, 0.64f, 0.28f, 1f),
                emissiveColor = Color4(0.88f, 0.68f, 0.28f, 1f),
                emissiveIntensity = 0.14f,
                metallic = 0.34f,
                roughness = 0.20f,
                dotColorInt = AndroidColor.parseColor("#E5A32E"),
                borderColorInt = AndroidColor.parseColor("#D4952A"),
                glassTintTopInt = AndroidColor.argb(212, 252, 250, 245),
                glassTintBotInt = AndroidColor.argb(200, 244, 237, 224),
                plaqueBoxTint = Color4(0.97f, 0.95f, 0.90f, 1f),
            )
            PalaceNoteColor.ICE_BLUE -> NotePalette(
                faceColor = Color4(0.91f, 0.96f, 1.0f, 1f),
                sideColor = Color4(0.28f, 0.58f, 0.92f, 1f),
                emissiveColor = Color4(0.28f, 0.62f, 0.96f, 1f),
                emissiveIntensity = 0.20f,
                metallic = 0.36f,
                roughness = 0.18f,
                dotColorInt = AndroidColor.parseColor("#3B8CEB"),
                borderColorInt = AndroidColor.parseColor("#3B8CEB"),
                glassTintTopInt = AndroidColor.argb(212, 240, 248, 255),
                glassTintBotInt = AndroidColor.argb(200, 218, 236, 255),
                plaqueBoxTint = Color4(0.86f, 0.94f, 1.0f, 1f),
            )
            PalaceNoteColor.MINT_JADE -> NotePalette(
                faceColor = Color4(0.92f, 0.99f, 0.96f, 1f),
                sideColor = Color4(0.14f, 0.68f, 0.54f, 1f),
                emissiveColor = Color4(0.14f, 0.75f, 0.58f, 1f),
                emissiveIntensity = 0.16f,
                metallic = 0.30f,
                roughness = 0.20f,
                dotColorInt = AndroidColor.parseColor("#14B88A"),
                borderColorInt = AndroidColor.parseColor("#14B88A"),
                glassTintTopInt = AndroidColor.argb(212, 241, 253, 249),
                glassTintBotInt = AndroidColor.argb(200, 218, 245, 236),
                plaqueBoxTint = Color4(0.87f, 0.97f, 0.94f, 1f),
            )
            PalaceNoteColor.ROSE_QUARTZ -> NotePalette(
                faceColor = Color4(0.99f, 0.93f, 0.95f, 1f),
                sideColor = Color4(0.82f, 0.34f, 0.48f, 1f),
                emissiveColor = Color4(0.88f, 0.40f, 0.54f, 1f),
                emissiveIntensity = 0.15f,
                metallic = 0.32f,
                roughness = 0.21f,
                dotColorInt = AndroidColor.parseColor("#D95B7A"),
                borderColorInt = AndroidColor.parseColor("#D95B7A"),
                glassTintTopInt = AndroidColor.argb(212, 255, 243, 246),
                glassTintBotInt = AndroidColor.argb(200, 249, 224, 232),
                plaqueBoxTint = Color4(0.98f, 0.90f, 0.93f, 1f),
            )
            PalaceNoteColor.AMBER_GOLD -> NotePalette(
                faceColor = Color4(0.99f, 0.94f, 0.80f, 1f),
                sideColor = Color4(0.88f, 0.58f, 0.14f, 1f),
                emissiveColor = Color4(0.92f, 0.64f, 0.16f, 1f),
                emissiveIntensity = 0.17f,
                metallic = 0.52f,
                roughness = 0.18f,
                dotColorInt = AndroidColor.parseColor("#E29A1C"),
                borderColorInt = AndroidColor.parseColor("#E29A1C"),
                glassTintTopInt = AndroidColor.argb(214, 255, 248, 234),
                glassTintBotInt = AndroidColor.argb(202, 250, 234, 200),
                plaqueBoxTint = Color4(0.98f, 0.93f, 0.82f, 1f),
            )
            PalaceNoteColor.OBSIDIAN_SILVER -> NotePalette(
                faceColor = Color4(0.92f, 0.94f, 0.97f, 1f),
                sideColor = Color4(0.36f, 0.42f, 0.52f, 1f),
                emissiveColor = Color4(0.55f, 0.64f, 0.78f, 1f),
                emissiveIntensity = 0.12f,
                metallic = 0.68f,
                roughness = 0.16f,
                dotColorInt = AndroidColor.parseColor("#64748B"),
                borderColorInt = AndroidColor.parseColor("#64748B"),
                glassTintTopInt = AndroidColor.argb(212, 242, 245, 250),
                glassTintBotInt = AndroidColor.argb(200, 224, 230, 240),
                plaqueBoxTint = Color4(0.89f, 0.92f, 0.96f, 1f),
            )
        }
        return if (isDueForReview) {
            base.copy(
                dotColorInt = AndroidColor.parseColor("#3B8CEB"),
                borderColorInt = AndroidColor.parseColor("#3B8CEB"),
            )
        } else {
            base
        }
    }

    private fun renderCapsuleBitmap(
        text: String,
        palette: NotePalette,
        isSelected: Boolean,
        compactDotsOnly: Boolean,
    ): Bitmap {
        val wPx = if (compactDotsOnly) HANDLE_TEX_W else CAPSULE_TEX_W
        val hPx = if (compactDotsOnly) HANDLE_TEX_H else CAPSULE_TEX_H
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = wPx.toFloat()
        val h = hPx.toFloat()
        val pad = 8f
        val rect = RectF(pad, pad, w - pad, h - pad)
        val radius = (h - pad * 2f) * 0.5f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, pad, 0f, h - pad,
                intArrayOf(palette.glassTintTopInt, palette.glassTintBotInt),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val borderAlpha = if (isSelected) 225 else 135
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = if (isSelected) 5.5f else 3f
            color = AndroidColor.argb(
                borderAlpha,
                AndroidColor.red(palette.borderColorInt),
                AndroidColor.green(palette.borderColorInt),
                AndroidColor.blue(palette.borderColorInt),
            )
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        // Glowing status dot (amber / custom theme / ice-blue review dot)
        val dotCenterX = if (compactDotsOnly) 52f else 52f
        val dotCenterY = h * 0.5f
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(
                75,
                AndroidColor.red(palette.dotColorInt),
                AndroidColor.green(palette.dotColorInt),
                AndroidColor.blue(palette.dotColorInt),
            )
        }
        canvas.drawCircle(dotCenterX, dotCenterY, 20f, glowPaint)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.dotColorInt
        }
        canvas.drawCircle(dotCenterX, dotCenterY, 10.5f, dotPaint)

        // Subtle `···` settings/detail indicator on the right
        val dotsX = if (compactDotsOnly) floatArrayOf(132f, 160f, 188f) else floatArrayOf(w - 68f, w - 50f, w - 32f)
        val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(175, 42, 54, 72)
        }
        for (dx in dotsX) {
            canvas.drawCircle(dx, dotCenterY, 4.5f, indicatorPaint)
        }

        if (!compactDotsOnly && text.isNotBlank()) {
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#1A2433")
                textSize = 42f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val startX = 88f
            val maxTextW = (w - 94f) - startX
            val fitted = fitEllipsis(text, textPaint, maxTextW)
            val fm = textPaint.fontMetrics
            val baselineY = h * 0.5f - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(fitted, startX, baselineY, textPaint)
        }
        return bmp
    }

    private fun createTexturedQuadEntity(
        name: String,
        widthM: Float,
        heightM: Float,
        bitmap: Bitmap,
        own: (Resource) -> Resource,
    ): Entity {
        val topV = CurvedPageMeshBuilder.detectBitmapTopV()
        val botV = 1f - topV
        val hw = widthM * 0.5f
        val hh = heightM * 0.5f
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
        val mesh = MeshResource.createWithMeshModel(model, null, "${name}_mesh")
        own(mesh)
        val tex = TextureResource(
            bitmap,
            TextureCreateOption().apply {
                this.name = "${name}_tex_${System.nanoTime()}"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.NONE
            },
        )
        own(tex)
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
            setCullingMode(MaterialCullingMode.BACK)
            setApplyToneMapping(false)
        }
        own(mat)
        return ModelEntity(mesh, mat).apply {
            setName(name)
        }
    }

    private fun createHitboxEntity(
        name: String,
        size: Vector3,
        position: Vector3,
        own: (Resource) -> Resource,
    ): Entity {
        val shape = ShapeResource.createBox(size)
        own(shape)
        return Entity().apply {
            setName(name)
            components.set(CollisionComponent(listOf(shape), PhysicsMaterialResource()))
            components.set(InteractableComponent())
            components.set(HoverEffectComponent())
            components.get<TransformComponent>()?.setPosition(position)
        }
    }

    private fun addSpatialTether(
        root: Entity,
        wordId: String,
        palette: NotePalette,
        topY: Float,
        own: (Resource) -> Resource,
    ) {
        val lineH = 0.048f
        val lineMesh = MeshResource.createBox(
            BoxOption(Vector3(0.0018f, lineH, 0.0018f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setName("palace_tether_line_$wordId")
        )
        own(lineMesh)
        val lineMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setOpacity(0.55f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }
        own(lineMat)
        val lineEntity = ModelEntity(lineMesh, lineMat).apply {
            setName("palace_tether_$wordId")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, topY - lineH * 0.5f, 0f))
        }
        root.addChild(lineEntity)

        val beadMesh = MeshResource.createSphere(0.0042f)
        own(beadMesh)
        val beadMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(palette.emissiveColor)
            setOpacity(0.85f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }
        own(beadMat)
        val beadEntity = ModelEntity(beadMesh, beadMat).apply {
            setName("palace_tether_bead_$wordId")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, topY - lineH - 0.003f, 0f))
        }
        root.addChild(beadEntity)
    }

    private fun collectEntitySubtreeIds(entity: Entity, out: MutableList<Long>) {
        out.add(entity.id)
        val children = runCatching { entity.getChildren() }.getOrNull() ?: return
        for (child in children) {
            collectEntitySubtreeIds(child, out)
        }
    }

    private fun attachPinned3DStar(
        textFactory: SpatialText3DMeshFactory,
        root: Entity,
        wordId: String,
        plaqueW: Float,
        plaqueH: Float,
    ) {
        val starStyle = Text3DMetallicPalette.buildStyle(
            textSizePx = 72f,
            depthMeters = 0.014f,
            scaleMeters = 0.00062f,
            requestedColor = ShadowingTextColor.PURE_GOLD,
            emissiveBoost = 1.25f,
        )
        val starResult = textFactory.createWordEntity(
            text = "★",
            style = starStyle,
            interactable = false,
            typeface = Typeface.DEFAULT_BOLD,
        )
        val starEnt = starResult?.first ?: return
        starEnt.setName("palace_pinned_star_3d_$wordId")
        val rawSize = max(starResult.second.widthMeters, starResult.second.heightMeters).coerceAtLeast(0.005f)
        val starFit = (0.044f / rawSize).coerceIn(0.25f, 1.6f)
        starEnt.components.get<TransformComponent>()?.apply {
            setPosition(Vector3(-plaqueW * 0.43f, plaqueH * 0.40f, 0.015f))
            setScaleVector(Vector3(starFit, starFit, starFit))
        }
        root.addChild(starEnt)
    }

    private fun adaptiveWordScale(word: String): Float {
        val len = word.trim().length.coerceAtLeast(1)
        return if (len <= 9) 0.00118f else (0.00118f * (9f / len.toFloat())).coerceAtLeast(0.00072f)
    }

    private fun cleanChineseForCapsule(raw: String): String {
        if (raw.isBlank()) return ""
        var s = raw.trim()
        s = s.replace(Regex("""[;；,，\s]*(?:n\.\s*)?[（(][A-Za-z][^）)]*[）)]\s*人名.*$"""), "")
        s = s.replace(Regex("""\[反\]\s*[A-Za-z\-]+"""), "")
        s = s.replace(Regex("""\[[^\]]*\]"""), "")
        val noAsciiParen = s.replace(Regex("""[（(][^）)]*[A-Za-z][^）)]*[）)]"""), "")
        if (Regex("""[\u4e00-\u9fff]""").containsMatchIn(noAsciiParen)) {
            s = noAsciiParen
        }
        repeat(3) {
            val next = POS_PREFIX_RE.replace(GLUED_POS_RE.replace(s, " · "), " · ")
            if (next == s) return@repeat
            s = next
        }
        s = s.replace('；', '·').replace(';', '·').replace('，', '·').replace(',', '·')
        val parts = s.split('·').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return if (parts.isNotEmpty()) parts.joinToString(" · ") else raw.replace("；", " · ").trim()
    }

    private fun fitEllipsis(text: String, paint: Paint, maxW: Float): String {
        val clean = text.trim()
        if (paint.measureText(clean) <= maxW) return clean
        val count = paint.breakText(clean, true, maxW - paint.measureText("…"), null).coerceAtLeast(1)
        return clean.substring(0, count).trimEnd('·', ' ', '，') + "…"
    }
}
