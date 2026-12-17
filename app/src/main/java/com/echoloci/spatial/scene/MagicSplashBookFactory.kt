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
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.BoxOption
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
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
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import android.graphics.Color as AndroidColor

/**
 * Animated 3D magic grimoire handle for the splash screen.
 *
 * Local coordinate convention (right-handed, +X right, +Y up, +Z toward viewer):
 * - Spine sits at x = 0 (left edge when closed).
 * - Both [frontHinge] (front cover + left page block) and [backHinge] (back cover + right page block)
 *   extend along +X from the spine when closed (`yaw = 0°`), with the ornate front cover facing +Z.
 * - Opening rotates [frontHinge] from `0°` -> `-166°` (right-to-left across +Z) and [backHinge]
 *   from `0°` -> `-14°` (forming a natural open V-spread facing the user).
 */
data class MagicSplashBookHandle(
    val root: Entity,
    val spineRoot: Entity,
    val frontHinge: Entity,
    val backHinge: Entity,
    val closedCenterOffsetX: Float,
    val flipPages: List<Entity>,
    val spineWidth: Float,
    val pageStackThick: Float,
    val boardThick: Float,
    val coverW: Float,
    val coverH: Float,
    val dispose: () -> Unit,
) {
    /**
     * Smoothly articulates the 3D hardcover grimoire between closed (`openEase = 0f`) and
     * naturally flat-open (`openEase = 1f`):
     * - Front cover + left page block swing `0° -> -172°` while sliding down to `z = 0` so both
     *   left and right spreads sit coplanar with zero vertical step.
     * - Back cover + right page block open gently `0° -> -8°`.
     * - The spine bar + 4 gold ribs rotate `0° -> -90°` and tuck cleanly BEHIND the open pages
     *   so the center crease never sticks up as a vertical wall between the pages.
     */
    fun applyOpenProgress(openEase: Float) {
        val e = openEase.coerceIn(0f, 1f)
        val frontYaw = -172f * e
        val backYaw = -8f * e
        val halfSpreadGap = spineWidth * 0.35f * e
        frontHinge.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
            setPosition(Vector3(-halfSpreadGap, 0f, pageStackThick * (1f - e)))
            setEulerAngles(EulerAngles(0f, frontYaw, 0f))
        }
        backHinge.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
            setPosition(Vector3(halfSpreadGap, 0f, 0f))
            setEulerAngles(EulerAngles(0f, backYaw, 0f))
        }
        val closedSpineZ = pageStackThick * 0.5f
        val openSpineZ = -(boardThick * 1.15f + spineWidth * 0.55f)
        spineRoot.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
            setPosition(
                Vector3(
                    -spineWidth * 0.35f * (1f - e),
                    0f,
                    closedSpineZ + (openSpineZ - closedSpineZ) * e,
                )
            )
            setEulerAngles(EulerAngles(0f, -90f * e, 0f))
        }
    }
}

/**
 * Builds a physically accurate 3D hardcover magic grimoire that starts closed with its gilded
 * spine on the left and ornate front cover facing the viewer, then opens naturally from right
 * to left with cascading parchment pages and a glowing golden spine core.
 */
object MagicSplashBookFactory {
    private const val TEX_W = 512
    private const val TEX_H = 720
    private const val FLIP_PAGE_COUNT = 5

    fun createOpeningGrimoire(
        scale: Float = 0.90f,
        bookId: String? = null,
        context: Context? = null,
    ): MagicSplashBookHandle {
        val ownedResources = mutableListOf<Resource>()
        fun <T : Resource> own(res: T): T {
            res.toGlobal()
            ownedResources.add(res)
            return res
        }

        val s = scale.coerceAtLeast(0.2f)
        val coverW = 0.148f * s
        val coverH = 0.204f * s
        val boardThick = 0.0046f * s
        val pageBlockW = coverW - 0.008f * s
        val pageBlockH = coverH - 0.010f * s
        val pageBlockThick = 0.010f * s
        val pageStackThick = pageBlockThick * 2f
        val spineW = 0.012f * s
        val spineDepth = pageStackThick + boardThick * 2f

        val root = Entity().apply {
            setName("splash_magic_book_root")
        }

        // Materials matched to the selected vocabulary book (or default midnight-sapphire grimoire)
        val (leatherColor, spineColor) = when (bookId) {
            "en_cet4" -> Color4(0.08f, 0.14f, 0.28f, 1f) to Color4(0.05f, 0.10f, 0.22f, 1f)
            "en_cet6" -> Color4(0.84f, 0.77f, 0.62f, 1f) to Color4(0.70f, 0.61f, 0.45f, 1f)
            "en_kaoyan" -> Color4(0.20f, 0.08f, 0.25f, 1f) to Color4(0.14f, 0.05f, 0.19f, 1f)
            else -> Color4(0.07f, 0.10f, 0.22f, 1f) to Color4(0.05f, 0.08f, 0.18f, 1f)
        }
        val leatherMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(leatherColor)
            setMetallic(0.02f)
            setRoughness(0.88f)
        }
        val spineLeatherMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(spineColor)
            setMetallic(0.02f)
            setRoughness(0.86f)
        }
        val goldMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4(0.94f, 0.79f, 0.38f, 1f))
            setMetallic(0.22f)
            setRoughness(0.68f)
        }
        val pageEdgeMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4(0.96f, 0.90f, 0.72f, 1f))
            setMetallic(0.02f)
            setRoughness(0.88f)
        }

        val clampSampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val frontCoverTex = own(loadBookCoverOrDefault(bookId, context, isBack = false))
        val backCoverTex = own(loadBookCoverOrDefault(bookId, context, isBack = true))
        val frontCoverArtMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(frontCoverTex, clampSampler))
            setMetallic(0.0f)
            setRoughness(0.88f)
        }
        val backCoverArtMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(backCoverTex, clampSampler))
            setMetallic(0.0f)
            setRoughness(0.88f)
        }
        val parchmentTex = own(createParchmentPageTexture())
        val parchmentFaceMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(parchmentTex, clampSampler))
            setMetallic(0.0f)
            setRoughness(0.90f)
        }

        // Spine bar + 4 gold ribs grouped under spineRoot so they rotate cleanly behind the pages when opened
        val spineCenterZ = pageBlockThick
        val spineRoot = Entity().apply {
            setName("splash_book_spine_root")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(-spineW * 0.35f, 0f, spineCenterZ))
                setEulerAngles(EulerAngles(0f, 0f, 0f))
            }
        }
        val spineMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(spineW, coverH + 0.002f * s, spineDepth))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.0024f * s)
                    .setName("splash_book_spine")
            )
        )
        spineRoot.addChild(
            ModelEntity(spineMesh, spineLeatherMat).apply {
                setName("splash_book_spine_entity")
            }
        )

        // 4 raised 24K gold spine ribs
        val ribMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(spineW + 0.0028f * s, 0.0044f * s, spineDepth + 0.0026f * s))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.0014f * s)
                    .setName("splash_book_spine_rib")
            )
        )
        val ribFractions = floatArrayOf(-0.34f, -0.12f, 0.12f, 0.34f)
        ribFractions.forEachIndexed { idx, frac ->
            spineRoot.addChild(
                ModelEntity(ribMesh, goldMat).apply {
                    setName("splash_book_spine_rib_$idx")
                    components.get<TransformComponent>()
                        ?.setPosition(Vector3(0f, coverH * frac, 0f))
                }
            )
        }
        root.addChild(spineRoot)

        // Shared cover board mesh (split faces: 0=+X, 1=-X, 2=+Y, 3=-Y, 4=+Z, 5=-Z)
        val coverBoardMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(coverW, coverH, boardThick))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.0018f * s)
                    .setSplitFaces(true)
                    .setName("splash_book_cover_board")
            )
        )
        // Front cover: +Z (index 4) is the ornate front cover facing the user when closed!
        val frontCoverMaterials: Array<Material> = arrayOf(
            goldMat,
            leatherMat,
            goldMat,
            goldMat,
            frontCoverArtMat,
            leatherMat,
        )
        // Back cover: -Z (index 5) is the outer back cover art, +Z (index 4) is inner lining.
        val backCoverMaterials: Array<Material> = arrayOf(
            goldMat,
            leatherMat,
            goldMat,
            goldMat,
            leatherMat,
            backCoverArtMat,
        )

        val pageBlockMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(pageBlockW, pageBlockH, pageBlockThick))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setSplitFaces(true)
                    .setName("splash_book_page_block")
            )
        )
        // Right page block sits on backHinge: its readable parchment face is +Z (index 4).
        val rightPageBlockMaterials: Array<Material> = arrayOf(
            pageEdgeMat,
            pageEdgeMat,
            pageEdgeMat,
            pageEdgeMat,
            parchmentFaceMat,
            pageEdgeMat,
        )
        // Left page block sits on inside (-Z) of frontHinge: when frontHinge rotates -166° open,
        // its -Z face (index 5) swings forward to face the user!
        val leftPageBlockMaterials: Array<Material> = arrayOf(
            pageEdgeMat,
            pageEdgeMat,
            pageEdgeMat,
            pageEdgeMat,
            pageEdgeMat,
            parchmentFaceMat,
        )

        val cornerCapMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(0.015f * s, 0.015f * s, boardThick + 0.0022f * s))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.0012f * s)
                    .setName("splash_book_gold_corner")
            )
        )

        // BACK HINGE (bottom/right half: stays on +X, opens gently 0° -> -14°)
        val backHinge = Entity().apply {
            setName("splash_book_back_hinge")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(0f, 0f, 0f))
                setEulerAngles(EulerAngles(0f, 0f, 0f))
            }
        }
        backHinge.addChild(
            ModelEntity(coverBoardMesh, backCoverMaterials).apply {
                setName("splash_book_back_cover")
                components.get<TransformComponent>()
                    ?.setPosition(Vector3(coverW * 0.5f, 0f, -boardThick * 0.5f))
            }
        )
        backHinge.addChild(
            ModelEntity(pageBlockMesh, rightPageBlockMaterials).apply {
                setName("splash_book_right_pages")
                components.get<TransformComponent>()
                    ?.setPosition(Vector3(pageBlockW * 0.5f + 0.002f * s, 0f, pageBlockThick * 0.5f))
            }
        )
        for (signY in floatArrayOf(1f, -1f)) {
            backHinge.addChild(
                ModelEntity(cornerCapMesh, goldMat).apply {
                    setName("splash_book_back_corner_${if (signY > 0f) "top" else "bot"}")
                    components.get<TransformComponent>()?.setPosition(
                        Vector3(
                            coverW - 0.0075f * s,
                            signY * (coverH * 0.5f - 0.0075f * s),
                            -boardThick * 0.5f,
                        )
                    )
                }
            )
        }
        root.addChild(backHinge)

        // FRONT HINGE (top/left half: starts closed at yaw = 0° facing user, swings 0° -> -166° left)
        val frontHinge = Entity().apply {
            setName("splash_book_front_hinge")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(0f, 0f, pageStackThick))
                setEulerAngles(EulerAngles(0f, 0f, 0f))
            }
        }
        frontHinge.addChild(
            ModelEntity(coverBoardMesh, frontCoverMaterials).apply {
                setName("splash_book_front_cover")
                components.get<TransformComponent>()
                    ?.setPosition(Vector3(coverW * 0.5f, 0f, boardThick * 0.5f))
            }
        )
        frontHinge.addChild(
            ModelEntity(pageBlockMesh, leftPageBlockMaterials).apply {
                setName("splash_book_left_pages")
                components.get<TransformComponent>()
                    ?.setPosition(Vector3(pageBlockW * 0.5f + 0.002f * s, 0f, -pageBlockThick * 0.5f))
            }
        )
        for (signY in floatArrayOf(1f, -1f)) {
            frontHinge.addChild(
                ModelEntity(cornerCapMesh, goldMat).apply {
                    setName("splash_book_front_corner_${if (signY > 0f) "top" else "bot"}")
                    components.get<TransformComponent>()?.setPosition(
                        Vector3(
                            coverW - 0.0075f * s,
                            signY * (coverH * 0.5f - 0.0075f * s),
                            boardThick * 0.5f,
                        )
                    )
                }
            )
        }
        root.addChild(frontHinge)

        // 5 CASCADING INNER FLIP PAGES (hinged along spine, flip forward right -> left: -16° -> -164°)
        val singlePageThick = 0.0014f * s
        val singlePageMesh = own(
            MeshResource.createBox(
                BoxOption(Vector3(pageBlockW - 0.002f * s, pageBlockH - 0.002f * s, singlePageThick))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setSplitFaces(true)
                    .setName("splash_book_flip_page")
            )
        )
        val flipPageMaterials: Array<Material> = arrayOf(
            goldMat,
            pageEdgeMat,
            pageEdgeMat,
            pageEdgeMat,
            parchmentFaceMat,
            parchmentFaceMat,
        )
        val flipPages = ArrayList<Entity>(FLIP_PAGE_COUNT)
        for (i in 0 until FLIP_PAGE_COUNT) {
            val pageHinge = Entity().apply {
                setName("splash_book_flip_page_hinge_$i")
                components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(0f, 0f, pageBlockThick + (0.001f + i * 0.0005f) * s))
                    setEulerAngles(EulerAngles(0f, -16f, 0f))
                    setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
                }
            }
            pageHinge.addChild(
                ModelEntity(singlePageMesh, flipPageMaterials).apply {
                    setName("splash_book_flip_page_leaf_$i")
                    components.get<TransformComponent>()
                        ?.setPosition(Vector3((pageBlockW - 0.002f * s) * 0.5f + 0.002f * s, 0f, 0f))
                }
            )
            root.addChild(pageHinge)
            flipPages.add(pageHinge)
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

        return MagicSplashBookHandle(
            root = root,
            spineRoot = spineRoot,
            frontHinge = frontHinge,
            backHinge = backHinge,
            closedCenterOffsetX = coverW * 0.5f,
            flipPages = flipPages,
            spineWidth = spineW,
            pageStackThick = pageStackThick,
            boardThick = boardThick,
            coverW = coverW,
            coverH = coverH,
            dispose = dispose,
        )
    }

    private fun loadBookCoverOrDefault(
        bookId: String?,
        context: Context?,
        isBack: Boolean,
    ): TextureResource {
        val safeId = bookId?.trim()?.takeIf { it.isNotEmpty() }
        if (safeId != null && context != null) {
            val fileName = if (isBack) "${safeId}_back.jpg" else "$safeId.jpg"
            val assetBitmap = runCatching {
                context.assets.open("book_covers/$fileName").use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
            if (assetBitmap != null) {
                return try {
                    TextureResource(
                        assetBitmap,
                        TextureCreateOption().apply {
                            name = "splash_book_${safeId}_${if (isBack) "back" else "front"}_tex"
                            textureEncoding = TextureEncoding.SRGB
                            colorSpace = TextureColorSpace.SRGB
                            mipmapMode = TextureMipmapMode.GENERATE_ALL
                        },
                    )
                } finally {
                    assetBitmap.recycle()
                }
            }
        }
        return createGrimoireCoverTexture()
    }

    private fun createGrimoireCoverTexture(): TextureResource {
        val bmp = Bitmap.createBitmap(TEX_W, TEX_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = TEX_W.toFloat()
        val h = TEX_H.toFloat()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    AndroidColor.parseColor("#0B132B"),
                    AndroidColor.parseColor("#162347"),
                    AndroidColor.parseColor("#0A1024"),
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.5f, h * 0.48f, w * 0.46f,
                intArrayOf(
                    AndroidColor.parseColor("#44F5D37B"),
                    AndroidColor.parseColor("#14D4A74A"),
                    AndroidColor.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(w * 0.5f, h * 0.48f, w * 0.46f, auraPaint)

        val goldStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = AndroidColor.parseColor("#F5D684")
            strokeWidth = 5f
        }
        val thinGoldStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = AndroidColor.parseColor("#B8984C")
            strokeWidth = 2.4f
        }

        canvas.drawRoundRect(RectF(26f, 26f, w - 26f, h - 26f), 14f, 14f, goldStroke)
        canvas.drawRoundRect(RectF(42f, 42f, w - 42f, h - 42f), 8f, 8f, thinGoldStroke)

        val cx = w * 0.5f
        val cy = h * 0.48f
        val outerR = w * 0.27f
        val innerR = w * 0.19f
        canvas.drawCircle(cx, cy, outerR, goldStroke)
        canvas.drawCircle(cx, cy, innerR, thinGoldStroke)

        val starPath = Path()
        val points = 8
        for (i in 0 until points * 2) {
            val r = if (i % 2 == 0) outerR * 0.92f else innerR * 0.42f
            val angle = (i * PI / points - PI / 2.0)
            val px = cx + (cos(angle) * r).toFloat()
            val py = cy + (sin(angle) * r).toFloat()
            if (i == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
        }
        starPath.close()
        val starFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = AndroidColor.parseColor("#38F6D888")
        }
        canvas.drawPath(starPath, starFill)
        canvas.drawPath(starPath, goldStroke)

        val diamondPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = AndroidColor.parseColor("#F8DF98")
        }
        for (dy in floatArrayOf(112f, h - 112f)) {
            val dp = Path().apply {
                moveTo(cx, dy - 16f)
                lineTo(cx + 12f, dy)
                lineTo(cx, dy + 16f)
                lineTo(cx - 12f, dy)
                close()
            }
            canvas.drawPath(dp, diamondPaint)
            canvas.drawLine(cx - 120f, dy, cx - 26f, dy, thinGoldStroke)
            canvas.drawLine(cx + 26f, dy, cx + 120f, dy, thinGoldStroke)
        }

        val tex = TextureResource(
            bmp,
            TextureCreateOption().apply {
                name = "splash_grimoire_cover_tex"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.GENERATE_ALL
            },
        )
        bmp.recycle()
        return tex
    }

    private fun createParchmentPageTexture(): TextureResource {
        val bmp = Bitmap.createBitmap(TEX_W, TEX_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = TEX_W.toFloat()
        val h = TEX_H.toFloat()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    AndroidColor.parseColor("#FBF3DC"),
                    AndroidColor.parseColor("#F3E3BD"),
                    AndroidColor.parseColor("#EAD39F"),
                ),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = AndroidColor.parseColor("#B58E44")
            strokeWidth = 3f
        }
        canvas.drawRect(36f, 44f, w - 36f, h - 44f, borderPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#448B6B32")
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawCircle(w * 0.5f, 118f, 26f, borderPaint)
        var y = 188f
        while (y < h - 88f) {
            val inset = if (((y / 32f).toInt() % 3) == 0) 86f else 68f
            canvas.drawLine(inset, y, w - inset, y, linePaint)
            y += 34f
        }

        val tex = TextureResource(
            bmp,
            TextureCreateOption().apply {
                name = "splash_grimoire_parchment_tex"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.GENERATE_ALL
            },
        )
        bmp.recycle()
        return tex
    }
}
