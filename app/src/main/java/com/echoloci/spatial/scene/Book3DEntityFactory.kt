package com.echoloci.spatial.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BoxOption
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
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
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.sin
import android.graphics.Color as AndroidColor

/**
 * Handle to a closed 3D hardcover vocabulary book entity and its disposable resources.
 */
data class BookEntityHandle(
    val root: Entity,
    val bookId: String,
    val colliderEntity: Entity,
    val dispose: () -> Unit,
)

private enum class EmblemKind {
    ICOSAHEDRON,
    ORBITAL_RINGS,
    TEMPLE_COLONNADE,
    SEIGAIHA_MOON,
    SAKURA_RING,
    TORII_GATE,
}

private data class BookCoverTheme(
    val coverTopHex: String,
    val coverMidHex: String,
    val coverBotHex: String,
    val spineHex: String,
    val foilMainHex: String,
    val foilLightHex: String,
    val displayTitle: String,
    val displaySub: String,
    val emblem: EmblemKind,
    val boardColor: Color4,
    val spineColor: Color4,
)

/**
 * Procedural 3D book factory producing 6 distinct minimalist luxury hardcover closed books
 * for the book selector and Home screen display.
 */
object Book3DEntityFactory {
    private const val COVER_WIDTH_PX = 512
    private const val COVER_HEIGHT_PX = 720

    private val CLOSED_BOOK_W = 0.23f
    private val CLOSED_BOOK_H = 0.315f
    private val CLOSED_BOOK_D = 0.042f

    fun createClosedBookEntity(
        bookId: String,
        title: String,
        subtitle: String,
        isJapanese: Boolean,
        scale: Float = 1.0f,
        interactable: Boolean = true,
        @Suppress("UNUSED_PARAMETER") enableHoverEffect: Boolean = false,
        context: Context? = null,
    ): BookEntityHandle {
        val ownedResources = mutableListOf<Resource>()
        fun <T : Resource> own(res: T): T {
            res.toGlobal()
            ownedResources.add(res)
            return res
        }

        val theme = coverThemeFor(bookId, title, subtitle, isJapanese)
        val s = scale.coerceAtLeast(0.1f)
        val w = CLOSED_BOOK_W * s
        val h = CLOSED_BOOK_H * s
        val d = CLOSED_BOOK_D * s
        val halfW = w * 0.5f
        val halfH = h * 0.5f
        val halfD = d * 0.5f
        val boardThick = 0.0045f * s
        val spineWidth = 0.013f * s
        val safeId = sanitizeEntityName(bookId)

        val root = Entity().apply {
            setName("book_$safeId")
        }

        val boardMaterial = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(theme.boardColor)
            setMetallic(0.02f)
            setRoughness(0.86f)
        }
        val spineMaterial = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(theme.spineColor)
            setMetallic(0.06f)
            setRoughness(0.78f)
        }
        val goldTrimMaterial = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4(0.94f, 0.79f, 0.38f, 1f))
            setMetallic(0.22f)
            setRoughness(0.68f)
        }
        val pageBlockMaterial = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4(0.95f, 0.88f, 0.68f, 1f))
            setMetallic(0.06f)
            setRoughness(0.80f)
        }

        val coverTexture = own(createCoverTexture(bookId, safeId, theme, context, isBack = false))
        val backCoverTexture = own(createCoverTexture(bookId, "${safeId}_back", theme, context, isBack = true))
        val coverSampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val frontArtMaterial = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(coverTexture, coverSampler))
            setMetallic(0.0f)
            setRoughness(0.88f)
        }
        val backArtMaterial = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(backCoverTexture, coverSampler))
            setMetallic(0.0f)
            setRoughness(0.88f)
        }

        // Back cover board (-Z face index 5 receives bespoke ornate back-cover texture)
        val backCoverMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(w, h, boardThick))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.0018f * s)
                    .setSplitFaces(true)
                    .setName("back_cover_$safeId")
            )
        )
        val backFaceMaterials: Array<Material> = arrayOf(
            boardMaterial,
            spineMaterial,
            boardMaterial,
            boardMaterial,
            boardMaterial,
            backArtMaterial,
        )
        root.addChild(
            ModelEntity(backCoverMesh, backFaceMaterials).apply {
                setName("back_cover_entity_$safeId")
                components.get<TransformComponent>()
                    ?.setPosition(Vector3(0f, 0f, -halfD + boardThick * 0.5f))
            }
        )

        // Recessed ivory page block
        val pageBlockW = w - 0.012f * s
        val pageBlockH = h - 0.012f * s
        val pageBlockD = (d - boardThick * 2f).coerceAtLeast(0.006f * s)
        val pageBlockMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(pageBlockW, pageBlockH, pageBlockD))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setName("pages_$safeId")
            )
        )
        root.addChild(
            ModelEntity(pageBlockMesh, pageBlockMaterial).apply {
                setName("pages_entity_$safeId")
                components.get<TransformComponent>()?.setPosition(Vector3(0.002f * s, 0f, 0f))
            }
        )

        // Accent rounded spine strip along left edge
        val spineMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(spineWidth, h + 0.001f * s, d + 0.001f * s))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.0030f * s)
                    .setName("spine_$safeId")
            )
        )
        root.addChild(
            ModelEntity(spineMesh, spineMaterial).apply {
                setName("spine_entity_$safeId")
                components.get<TransformComponent>()
                    ?.setPosition(Vector3(-halfW + spineWidth * 0.36f, 0f, 0f))
            }
        )

        // Front cover board (+Z face receives bespoke cover texture)
        val frontCoverMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(w, h, boardThick))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.0018f * s)
                    .setSplitFaces(true)
                    .setName("front_cover_$safeId")
            )
        )
        val frontFaceMaterials: Array<Material> = arrayOf(
            boardMaterial,
            spineMaterial,
            boardMaterial,
            boardMaterial,
            frontArtMaterial,
            boardMaterial,
        )
        root.addChild(
            ModelEntity(frontCoverMesh, frontFaceMaterials).apply {
                setName("front_cover_entity_$safeId")
                components.get<TransformComponent>()
                    ?.setPosition(Vector3(0f, 0f, halfD - boardThick * 0.5f))
            }
        )

        // Raised 3D 24K gold spine ribs (4 decorative horizontal gold bands along spine)
        val spineRibMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(spineWidth + 0.0024f * s, 0.0042f * s, d + 0.0032f * s))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.0012f * s)
                    .setName("spine_rib_$safeId")
            )
        )
        val ribOffsets = floatArrayOf(-0.36f, -0.14f, 0.14f, 0.36f)
        ribOffsets.forEachIndexed { idx, frac ->
            root.addChild(
                ModelEntity(spineRibMesh, goldTrimMaterial).apply {
                    setName("spine_rib_entity_${safeId}_$idx")
                    components.get<TransformComponent>()
                        ?.setPosition(Vector3(-halfW + spineWidth * 0.36f, h * frac, 0f))
                }
            )
        }

        // Raised 3D 24K gold corner clasps on outer right corners (top-right & bottom-right)
        val claspMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(0.014f * s, 0.014f * s, boardThick + 0.0028f * s))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.0020f * s)
                    .setName("gold_clasp_$safeId")
            )
        )
        val claspX = halfW - 0.0055f * s
        val claspZ = halfD - boardThick * 0.5f + 0.0006f * s
        listOf(halfH - 0.0055f * s, -halfH + 0.0055f * s).forEachIndexed { idx, cy ->
            root.addChild(
                ModelEntity(claspMesh, goldTrimMaterial).apply {
                    setName("gold_clasp_entity_${safeId}_$idx")
                    components.get<TransformComponent>()
                        ?.setPosition(Vector3(claspX, cy, claspZ))
                }
            )
        }

        if (interactable) {
            val colliderShape = own(ShapeResource.createBox(Vector3(w + 0.012f * s, h + 0.012f * s, d + 0.012f * s)))
            val physicsMat = own(PhysicsMaterialResource())
            root.components.set(CollisionComponent(listOf(colliderShape), physicsMat))
            root.components.set(InteractableComponent())
        }

        var disposed = false
        val dispose = {
            if (!disposed) {
                disposed = true
                runCatching { if (root.valid) root.destroy(true) }
                ownedResources.asReversed().forEach { res -> runCatching { res.close() } }
                ownedResources.clear()
            }
        }

        return BookEntityHandle(
            root = root,
            bookId = bookId,
            colliderEntity = root,
            dispose = dispose,
        )
    }

    private fun coverThemeFor(
        bookId: String,
        fallbackTitle: String,
        fallbackSub: String,
        @Suppress("UNUSED_PARAMETER") isJapanese: Boolean,
    ): BookCoverTheme {
        return when (bookId) {
            "en_cet4" -> BookCoverTheme(
                coverTopHex = "#101E3A",
                coverMidHex = "#14274A",
                coverBotHex = "#0B162D",
                spineHex = "#0C1832",
                foilMainHex = "#E8C36A",
                foilLightHex = "#FFF1C1",
                displayTitle = "CET-4",
                displaySub = "大学英语四级 · 星语魔典",
                emblem = EmblemKind.ICOSAHEDRON,
                boardColor = Color4(0.08f, 0.14f, 0.28f, 1f),
                spineColor = Color4(0.06f, 0.11f, 0.23f, 1f),
            )
            "en_cet6" -> BookCoverTheme(
                coverTopHex = "#F7F1E2",
                coverMidHex = "#ECE2CC",
                coverBotHex = "#DFD1B5",
                spineHex = "#CBB78F",
                foilMainHex = "#C9963A",
                foilLightHex = "#F3D48B",
                displayTitle = "CET-6",
                displaySub = "大学英语六级 · 圣辉魔典",
                emblem = EmblemKind.ORBITAL_RINGS,
                boardColor = Color4(0.92f, 0.87f, 0.76f, 1f),
                spineColor = Color4(0.80f, 0.71f, 0.53f, 1f),
            )
            "en_kaoyan" -> BookCoverTheme(
                coverTopHex = "#33143F",
                coverMidHex = "#290F36",
                coverBotHex = "#1E0A29",
                spineHex = "#240C2E",
                foilMainHex = "#E4BC62",
                foilLightHex = "#FCE6A6",
                displayTitle = "考研 5500",
                displaySub = "核心词汇 · 绯月魔典",
                emblem = EmblemKind.TEMPLE_COLONNADE,
                boardColor = Color4(0.20f, 0.08f, 0.25f, 1f),
                spineColor = Color4(0.15f, 0.05f, 0.20f, 1f),
            )
            else -> BookCoverTheme(
                coverTopHex = "#F7F3EA",
                coverMidHex = "#EAE2D3",
                coverBotHex = "#DCD2BF",
                spineHex = "#CBBFA9",
                foilMainHex = "#C2923E",
                foilLightHex = "#DFB76C",
                displayTitle = fallbackTitle.take(10),
                displaySub = fallbackSub.take(16),
                emblem = EmblemKind.ORBITAL_RINGS,
                boardColor = Color4(0.92f, 0.89f, 0.84f, 1f),
                spineColor = Color4(0.75f, 0.68f, 0.58f, 1f),
            )
        }
    }

    private fun createCoverTexture(
        bookId: String,
        safeId: String,
        theme: BookCoverTheme,
        context: Context?,
        isBack: Boolean = false,
    ): TextureResource {
        val assetFileName = if (isBack) "${bookId}_back.jpg" else "$bookId.jpg"
        val assetBitmap = context?.let { ctx ->
            runCatching {
                ctx.assets.open("book_covers/$assetFileName").use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
        }
        val bitmap = assetBitmap ?: Bitmap.createBitmap(COVER_WIDTH_PX, COVER_HEIGHT_PX, Bitmap.Config.ARGB_8888).also {
            drawCoverArtwork(it, theme)
        }
        return try {
            TextureResource(
                bitmap,
                TextureCreateOption().apply {
                    name = "book_cover_$safeId"
                    textureEncoding = TextureEncoding.SRGB
                    colorSpace = TextureColorSpace.SRGB
                    mipmapMode = TextureMipmapMode.GENERATE_ALL
                },
            )
        } finally {
            bitmap.recycle()
        }
    }

    private fun drawCoverArtwork(bitmap: Bitmap, theme: BookCoverTheme) {
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()

        val cTop = AndroidColor.parseColor(theme.coverTopHex)
        val cMid = AndroidColor.parseColor(theme.coverMidHex)
        val cBot = AndroidColor.parseColor(theme.coverBotHex)
        val cSpine = AndroidColor.parseColor(theme.spineHex)
        val foilMain = AndroidColor.parseColor(theme.foilMainHex)
        val foilLight = AndroidColor.parseColor(theme.foilLightHex)

        // 1. Luxury matte linen gradient surface
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(cTop, cMid, cBot),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Subtle fine woven cloth cross-hatch
        val weaveDark = Paint().apply {
            color = AndroidColor.argb(12, 20, 24, 32)
            strokeWidth = 1f
        }
        val weaveLight = Paint().apply {
            color = AndroidColor.argb(10, 255, 255, 255)
            strokeWidth = 1f
        }
        var yLine = 4f
        while (yLine < h) {
            canvas.drawLine(0f, yLine, w, yLine, weaveDark)
            canvas.drawLine(0f, yLine + 2f, w, yLine + 2f, weaveLight)
            yLine += 5f
        }
        var xLine = 4f
        while (xLine < w) {
            canvas.drawLine(xLine, 0f, xLine, h, weaveDark)
            xLine += 6f
        }

        // Subtle soft studio corner sheen
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.34f, h * 0.24f, w * 0.85f,
                intArrayOf(AndroidColor.argb(38, 255, 255, 255), AndroidColor.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, sheenPaint)

        // 2. Refined spine band + crisp debossed vertical hinge crease
        val spineBandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 34f, 0f,
                intArrayOf(cSpine, cMid, cSpine),
                floatArrayOf(0f, 0.7f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, 34f, h, spineBandPaint)

        val grooveShadow = Paint().apply {
            color = AndroidColor.argb(65, 16, 20, 28)
            strokeWidth = 3f
        }
        canvas.drawLine(40f, 0f, 40f, h, grooveShadow)

        val grooveHighlight = Paint().apply {
            color = AndroidColor.argb(110, 255, 255, 255)
            strokeWidth = 2f
        }
        canvas.drawLine(43f, 0f, 43f, h, grooveHighlight)

        // Balanced optical center slightly right of the spine hinge
        val centerX = (44f + w) * 0.5f
        val maxTextW = w - 104f

        // 3. Large centered metallic foil title (with subtle emboss drop highlight)
        val titleShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(45, 20, 22, 28)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.04f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val titleFoilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                centerX - 140f, 180f, centerX + 140f, 270f,
                intArrayOf(foilLight, foilMain, foilLight),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.04f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        var titleSize = 78f
        titleFoilPaint.textSize = titleSize
        while (titleSize > 38f && titleFoilPaint.measureText(theme.displayTitle) > maxTextW) {
            titleSize -= 2f
            titleFoilPaint.textSize = titleSize
        }
        titleShadowPaint.textSize = titleSize
        canvas.drawText(theme.displayTitle, centerX, 244f, titleShadowPaint)
        canvas.drawText(theme.displayTitle, centerX, 241f, titleFoilPaint)

        // 4. Clean serif subtitle right beneath title
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = foilMain
            alpha = 232
            textSize = 29f
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.06f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        var subSize = 29f
        while (subSize > 20f && subPaint.measureText(theme.displaySub) > maxTextW) {
            subSize -= 1f
            subPaint.textSize = subSize
        }
        canvas.drawText(theme.displaySub, centerX, 296f, subPaint)

        // 5. Minimalist foil geometric centerpiece in lower-middle
        drawMinimalistEmblem(
            canvas = canvas,
            cx = centerX,
            cy = 486f,
            radius = 74f,
            kind = theme.emblem,
            foilMain = foilMain,
            foilLight = foilLight,
        )
    }

    private fun drawMinimalistEmblem(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        kind: EmblemKind,
        foilMain: Int,
        foilLight: Int,
    ) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = foilMain
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = foilLight
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            strokeCap = Paint.Cap.ROUND
        }

        when (kind) {
            EmblemKind.ICOSAHEDRON -> {
                // Hexagon outer + inner inverted triangle vertices matching CET-4 blue book reference
                val outerPts = ArrayList<Pair<Float, Float>>(6)
                for (i in 0 until 6) {
                    val a = Math.toRadians((i * 60 - 90).toDouble())
                    outerPts.add((cx + radius * cos(a)).toFloat() to (cy + radius * sin(a)).toFloat())
                }
                val outerPath = Path()
                outerPts.forEachIndexed { idx, (px, py) ->
                    if (idx == 0) outerPath.moveTo(px, py) else outerPath.lineTo(px, py)
                }
                outerPath.close()
                canvas.drawPath(outerPath, stroke)

                val innerR = radius * 0.50f
                val innerPts = ArrayList<Pair<Float, Float>>(3)
                for (i in 0 until 3) {
                    val a = Math.toRadians((i * 120 + 90).toDouble())
                    innerPts.add((cx + innerR * cos(a)).toFloat() to (cy + innerR * sin(a)).toFloat())
                }
                val innerPath = Path()
                innerPts.forEachIndexed { idx, (px, py) ->
                    if (idx == 0) innerPath.moveTo(px, py) else innerPath.lineTo(px, py)
                }
                innerPath.close()
                canvas.drawPath(innerPath, stroke)

                for (i in 0 until 6) {
                    val (ox, oy) = outerPts[i]
                    val (ix, iy) = innerPts[((i + 2) / 2) % 3]
                    canvas.drawLine(ox, oy, ix, iy, fine)
                }
                canvas.drawLine(outerPts[0].first, outerPts[0].second, innerPts[1].first, innerPts[1].second, fine)
                canvas.drawLine(outerPts[0].first, outerPts[0].second, innerPts[2].first, innerPts[2].second, fine)
            }

            EmblemKind.ORBITAL_RINGS -> {
                // Concentric overlapping orbital rings matching CET-6 pearl ivory reference
                val offsets = listOf(0f to 0f, -6f to -4f, 6f to 3f, 2f to -6f)
                offsets.forEachIndexed { idx, (ox, oy) ->
                    canvas.drawCircle(cx + ox, cy + oy, radius - idx * 4.5f, if (idx % 2 == 0) stroke else fine)
                }
            }

            EmblemKind.TEMPLE_COLONNADE -> {
                // Minimalist classical academy temple crest matching Kaoyan sand book reference
                val rArch = radius * 0.92f
                canvas.drawCircle(cx, cy, rArch, fine)
                val roof = Path().apply {
                    moveTo(cx, cy - radius * 0.56f)
                    lineTo(cx - radius * 0.58f, cy - radius * 0.22f)
                    lineTo(cx + radius * 0.58f, cy - radius * 0.22f)
                    close()
                }
                canvas.drawPath(roof, stroke)
                canvas.drawLine(cx - radius * 0.62f, cy + radius * 0.44f, cx + radius * 0.62f, cy + radius * 0.44f, stroke)
                for (colOffset in listOf(-0.40f, -0.14f, 0.14f, 0.40f)) {
                    val x = cx + radius * colOffset
                    canvas.drawLine(x, cy - radius * 0.20f, x, cy + radius * 0.42f, stroke)
                }
            }

            EmblemKind.SEIGAIHA_MOON -> {
                canvas.drawCircle(cx, cy, radius * 0.90f, stroke)
                canvas.drawCircle(cx + radius * 0.16f, cy - radius * 0.12f, radius * 0.36f, fine)
                for (row in listOf(0.24f, 0.48f)) {
                    val arcRect = RectF(cx - radius * 0.68f, cy + radius * row - 28f, cx + radius * 0.68f, cy + radius * row + 28f)
                    canvas.drawArc(arcRect, 200f, 140f, false, stroke)
                }
            }

            EmblemKind.SAKURA_RING -> {
                canvas.drawCircle(cx, cy, radius * 0.92f, fine)
                for (i in 0 until 5) {
                    canvas.save()
                    canvas.rotate(i * 72f, cx, cy)
                    val p = Path().apply {
                        moveTo(cx, cy - radius * 0.16f)
                        cubicTo(
                            cx - radius * 0.34f, cy - radius * 0.40f,
                            cx - radius * 0.24f, cy - radius * 0.78f,
                            cx, cy - radius * 0.68f,
                        )
                        cubicTo(
                            cx + radius * 0.24f, cy - radius * 0.78f,
                            cx + radius * 0.34f, cy - radius * 0.40f,
                            cx, cy - radius * 0.16f,
                        )
                    }
                    canvas.drawPath(p, stroke)
                    canvas.restore()
                }
                canvas.drawCircle(cx, cy, 5f, stroke)
            }

            EmblemKind.TORII_GATE -> {
                canvas.drawCircle(cx, cy, radius * 0.92f, fine)
                // Curved kasagi top beam + nuki + two pillars
                val kasagi = Path().apply {
                    moveTo(cx - radius * 0.66f, cy - radius * 0.36f)
                    quadTo(cx, cy - radius * 0.22f, cx + radius * 0.66f, cy - radius * 0.36f)
                }
                canvas.drawPath(kasagi, stroke)
                canvas.drawLine(cx - radius * 0.48f, cy - radius * 0.12f, cx + radius * 0.48f, cy - radius * 0.12f, fine)
                canvas.drawLine(cx - radius * 0.34f, cy - radius * 0.28f, cx - radius * 0.38f, cy + radius * 0.46f, stroke)
                canvas.drawLine(cx + radius * 0.34f, cy - radius * 0.28f, cx + radius * 0.38f, cy + radius * 0.46f, stroke)
            }
        }
    }

    private fun sanitizeEntityName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_]"), "_").ifBlank { "book" }
}
