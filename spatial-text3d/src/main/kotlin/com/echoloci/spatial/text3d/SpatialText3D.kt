package com.echoloci.spatial.text3d

import android.graphics.Typeface
import android.util.Log
import androidx.annotation.MainThread
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.max

/**
 * Visual and geometric styling parameters for extruded 3D vocabulary text entities.
 * Defaults pair a satin cool pearl-silver front face with brushed graphite-slate extruded sides
 * for refined metallic contrast without bright blow-out, pure black, or cartoon saturation.
 */
data class Text3DStyle(
    val textSizePx: Float = 96f,
    val depthMeters: Float = 0.024f,
    val scaleMeters: Float = 0.0014f,
    val faceColor: Color4 = Color4(0.84f, 0.88f, 0.93f, 1f),
    val faceEmissiveColor: Color4 = Color4(0.76f, 0.82f, 0.90f, 1f),
    val faceEmissiveIntensity: Float = 0.28f,
    val sideColor: Color4 = Color4(0.22f, 0.24f, 0.28f, 1f),
    val sideEmissiveColor: Color4 = Color4(0.18f, 0.24f, 0.34f, 1f),
    val sideEmissiveIntensity: Float = 0.0f,
    val accentGlowColor: Color4 = Color4(0.45f, 0.58f, 0.74f, 1f),
    val metallic: Float = 0.28f,
    val roughness: Float = 0.44f,
    val sideMetallic: Float = 0.85f,
    val sideRoughness: Float = 0.34f,
    val lowPolyFlatSides: Boolean = false,
)

/**
 * Built PICO Spatial SDK [MeshResource] pair (front/back caps + extruded side walls) with physical dimensions in meters.
 */
data class BuiltTextMesh(
    val mesh: MeshResource,
    val sideMesh: MeshResource? = null,
    val widthMeters: Float,
    val heightMeters: Float,
    val depthMeters: Float,
)

/**
 * Background-thread extruded 3D text geometry ready for fast main-thread GPU mesh upload.
 */
class PreparedText3D internal constructor(
    internal val text: String,
    internal val style: Text3DStyle,
    internal val typefaceHash: Int,
    internal val split: SplitExtrudedGeometry?,
)

/**
 * Thread-safe LRU factory and entity builder for extruded 3D text meshes in PICO Spatial SDK.
 */
class SpatialText3DMeshFactory(
    maxCacheEntries: Int = 48,
) {
    private val capacity = maxCacheEntries.coerceAtLeast(1)
    private val cacheLock = Any()
    private val cache = LinkedHashMap<MeshCacheKey, BuiltTextMesh>(16, 0.75f, true)

    private data class MeshCacheKey(
        val text: String,
        val textSizePx: Float,
        val depthMeters: Float,
        val scaleMeters: Float,
        val typefaceHash: Int,
        val lowPolyFlatSides: Boolean = false,
    )

    /**
     * Thread-safe CPU preparation step: checks the LRU cache first and, on a cache miss, extracts
     * glyph outlines and builds split extruded triangle geometry off the main thread.
     */
    fun prepareWordGeometry(
        text: String,
        style: Text3DStyle = Text3DStyle(),
        typeface: Typeface = Typeface.DEFAULT_BOLD,
    ): PreparedText3D? {
        if (text.isBlank()) return null
        val key = MeshCacheKey(
            text = text,
            textSizePx = style.textSizePx,
            depthMeters = style.depthMeters,
            scaleMeters = style.scaleMeters,
            typefaceHash = typeface.hashCode(),
            lowPolyFlatSides = style.lowPolyFlatSides,
        )
        findCachedMesh(key)?.let {
            return PreparedText3D(
                text = text,
                style = style,
                typefaceHash = key.typefaceHash,
                split = null,
            )
        }
        val polygons = GlyphOutlineExtractor.extractPolygons(
            text = text,
            textSizePx = style.textSizePx,
            typeface = typeface,
            flatnessPx = if (style.lowPolyFlatSides) 2.8f else 1.6f,
        )
        if (polygons.isEmpty()) return null

        val split = buildSplitExtrudedGeometry(
            polygons = polygons,
            depthMeters = style.depthMeters,
            scaleMeters = style.scaleMeters,
            centerXY = true,
            invertY = true,
            bevelSides = !style.lowPolyFlatSides,
        )
        val capGeom = split.caps
        if (capGeom.positions.size < 9 || capGeom.indices.size < 3 ||
            capGeom.normals.size != capGeom.positions.size ||
            capGeom.uvs.size * 3 != capGeom.positions.size * 2
        ) {
            return null
        }
        return PreparedText3D(
            text = text,
            style = style,
            typefaceHash = key.typefaceHash,
            split = split,
        )
    }

    /**
     * Uploads any prepared geometry to GPU on the main thread and returns a renderable ECS [Entity].
     */
    @MainThread
    fun createWordEntityFromPrepared(
        prepared: PreparedText3D,
        interactable: Boolean = false,
    ): Pair<Entity, BuiltTextMesh>? {
        val style = prepared.style
        val key = MeshCacheKey(
            text = prepared.text,
            textSizePx = style.textSizePx,
            depthMeters = style.depthMeters,
            scaleMeters = style.scaleMeters,
            typefaceHash = prepared.typefaceHash,
            lowPolyFlatSides = style.lowPolyFlatSides,
        )
        val built = findCachedMesh(key)
            ?: prepared.split?.let { uploadAndCacheMesh(key, it) }
            ?: return createPlaqueFallbackEntity(
                widthMeters = max(0.18f, prepared.text.length * 0.045f),
                heightMeters = 0.075f,
                depthMeters = style.depthMeters,
                style = style,
                interactable = interactable,
            )
        return buildEntityFromBuiltMesh(prepared.text, built, style, interactable) to built
    }

    /**
     * Uploads [prepared] geometry directly to the GPU cache on the main thread without creating an Entity.
     */
    @MainThread
    fun uploadPreparedMesh(prepared: PreparedText3D): BuiltTextMesh? {
        val style = prepared.style
        val key = MeshCacheKey(
            text = prepared.text,
            textSizePx = style.textSizePx,
            depthMeters = style.depthMeters,
            scaleMeters = style.scaleMeters,
            typefaceHash = prepared.typefaceHash,
            lowPolyFlatSides = style.lowPolyFlatSides,
        )
        return findCachedMesh(key) ?: prepared.split?.let { uploadAndCacheMesh(key, it) }
    }

    /**
     * Returns a cached or newly built [BuiltTextMesh] for [text] and [style], or `null` when
     * [text] is blank or yields no valid glyph outline geometry.
     */
    @MainThread
    fun getOrCreateWordMesh(
        text: String,
        style: Text3DStyle = Text3DStyle(),
        typeface: Typeface = Typeface.DEFAULT_BOLD,
    ): BuiltTextMesh? {
        if (text.isBlank()) return null

        val key = MeshCacheKey(
            text = text,
            textSizePx = style.textSizePx,
            depthMeters = style.depthMeters,
            scaleMeters = style.scaleMeters,
            typefaceHash = typeface.hashCode(),
            lowPolyFlatSides = style.lowPolyFlatSides,
        )
        findCachedMesh(key)?.let { return it }

        val prepared = prepareWordGeometry(text, style, typeface) ?: return null
        val split = prepared.split ?: return findCachedMesh(key)
        return uploadAndCacheMesh(key, split)
    }

    private fun findCachedMesh(key: MeshCacheKey): BuiltTextMesh? {
        synchronized(cacheLock) {
            val existing = cache[key]
            if (existing != null) {
                val sideValid = existing.sideMesh == null || existing.sideMesh.valid
                if (existing.mesh.valid && sideValid) {
                    return existing
                }
                cache.remove(key)
            }
        }
        return null
    }

    @MainThread
    private fun uploadAndCacheMesh(
        key: MeshCacheKey,
        split: SplitExtrudedGeometry,
    ): BuiltTextMesh? {
        val capGeom = split.caps
        if (capGeom.positions.size < 9 || capGeom.indices.size < 3 ||
            capGeom.normals.size != capGeom.positions.size ||
            capGeom.uvs.size * 3 != capGeom.positions.size * 2
        ) {
            return null
        }

        val hashHex = key.hashCode().toUInt().toString(16)
        val capMesh = createMeshResource(capGeom, "text3d_cap_$hashHex") ?: return null
        capMesh.toGlobal()

        val sideGeom = split.sides
        val sideMesh = if (
            sideGeom.positions.size >= 9 &&
            sideGeom.indices.size >= 3 &&
            sideGeom.normals.size == sideGeom.positions.size &&
            sideGeom.uvs.size * 3 == sideGeom.positions.size * 2
        ) {
            createMeshResource(sideGeom, "text3d_side_$hashHex")?.also { it.toGlobal() }
        } else {
            null
        }

        val built = BuiltTextMesh(
            mesh = capMesh,
            sideMesh = sideMesh,
            widthMeters = split.widthMeters,
            heightMeters = split.heightMeters,
            depthMeters = split.depthMeters,
        )

        val evictedToClose = ArrayList<BuiltTextMesh>(1)
        synchronized(cacheLock) {
            cache[key] = built
            while (cache.size > capacity) {
                val eldestKey = cache.entries.firstOrNull()?.key ?: break
                cache.remove(eldestKey)?.let { evictedToClose.add(it) }
            }
        }
        for (evicted in evictedToClose) {
            closeSafely(evicted.mesh)
            evicted.sideMesh?.let { closeSafely(it) }
        }
        return built
    }

    private fun createMeshResource(
        geometry: ExtrudedGeometry,
        name: String,
    ): MeshResource? {
        val vertexCount = geometry.positions.size / 3
        val positionVectors = ArrayList<Vector3>(vertexCount)
        val normalVectors = ArrayList<Vector3>(vertexCount)
        val uvVectors = ArrayList<Vector2>(vertexCount)

        for (i in 0 until vertexCount) {
            val pIdx = i * 3
            val uIdx = i * 2
            positionVectors.add(
                Vector3(
                    geometry.positions[pIdx],
                    geometry.positions[pIdx + 1],
                    geometry.positions[pIdx + 2],
                ),
            )
            normalVectors.add(
                Vector3(
                    geometry.normals[pIdx],
                    geometry.normals[pIdx + 1],
                    geometry.normals[pIdx + 2],
                ),
            )
            uvVectors.add(
                Vector2(
                    geometry.uvs[uIdx],
                    geometry.uvs[uIdx + 1],
                ),
            )
        }

        return try {
            val model = MeshModel(
                positions = positionVectors,
                triangleIndices = geometry.indices,
                normals = normalVectors,
                uv0 = uvVectors,
            )
            MeshResource.createWithMeshModel(
                model = model,
                bounds = null,
                name = name,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to create 3D text mesh '$name'", t)
            null
        }
    }

    /**
     * Creates a renderable ECS [Entity] with [ModelComponent] and PBR material for [text].
     * When [interactable] is `true`, attaches padded [CollisionComponent], [InteractableComponent],
     * and [HoverEffectComponent] so hand rays and pinch gestures target the word cleanly.
     * Returns `null` for blank text; falls back to [createPlaqueFallbackEntity] if a non-blank
     * glyph lacks outline contours.
     */
    @MainThread
    fun createWordEntity(
        text: String,
        style: Text3DStyle = Text3DStyle(),
        interactable: Boolean = false,
        typeface: Typeface = Typeface.DEFAULT_BOLD,
    ): Pair<Entity, BuiltTextMesh>? {
        if (text.isBlank()) return null

        val built = getOrCreateWordMesh(text, style, typeface)
            ?: return createPlaqueFallbackEntity(
                widthMeters = max(0.18f, text.length * 0.045f),
                heightMeters = 0.075f,
                depthMeters = style.depthMeters,
                style = style,
                interactable = interactable,
            )

        return buildEntityFromBuiltMesh(text, built, style, interactable) to built
    }

    private fun buildEntityFromBuiltMesh(
        text: String,
        built: BuiltTextMesh,
        style: Text3DStyle,
        interactable: Boolean,
    ): Entity {
        val capMaterial = createCapMaterial(style)
        val sideMesh = built.sideMesh
        val hashName = text.hashCode().toUInt().toString(16)
        return Entity().apply {
            setName("word_$hashName")
            if (sideMesh != null && sideMesh.valid) {
                val capChild = Entity().apply {
                    setName("word_caps_$hashName")
                    components.set(ModelComponent(built.mesh, capMaterial))
                }
                val sideChild = Entity().apply {
                    setName("word_sides_$hashName")
                    components.set(ModelComponent(sideMesh, createSideMaterial(style)))
                }
                addChild(capChild)
                addChild(sideChild)
            } else {
                components.set(ModelComponent(built.mesh, capMaterial))
            }
            if (interactable) {
                attachInteractionComponents(
                    entity = this,
                    widthMeters = built.widthMeters,
                    heightMeters = built.heightMeters,
                    depthMeters = built.depthMeters,
                )
            }
        }
    }

    /**
     * Creates a thin rounded pill plaque fallback entity for edge-case strings whose font
     * provides no closed outline contours.
     */
    @MainThread
    fun createPlaqueFallbackEntity(
        widthMeters: Float = 0.22f,
        heightMeters: Float = 0.075f,
        depthMeters: Float = 0.024f,
        style: Text3DStyle = Text3DStyle(),
        interactable: Boolean = false,
    ): Pair<Entity, BuiltTextMesh> {
        val safeW = max(widthMeters, 0.08f)
        val safeH = max(heightMeters, 0.04f)
        val safeD = max(depthMeters, 0.01f)
        val cornerRadius = minOf(safeW, safeH, safeD) * 0.35f

        val plaqueMesh = MeshResource.createBox(
            size = Vector3(safeW, safeH, safeD),
            cornerRadius = cornerRadius,
        )
        val built = BuiltTextMesh(
            mesh = plaqueMesh,
            widthMeters = safeW,
            heightMeters = safeH,
            depthMeters = safeD,
        )
        val material = createCapMaterial(style)
        val entity = Entity().apply {
            setName("word_plaque_fallback")
            components.set(ModelComponent(plaqueMesh, material))
            if (interactable) {
                attachInteractionComponents(
                    entity = this,
                    widthMeters = safeW,
                    heightMeters = safeH,
                    depthMeters = safeD,
                )
            }
        }
        return entity to built
    }

    /**
     * Clears the mesh cache and releases global persistence on cached [MeshResource] instances.
     * Active entities still referencing those meshes continue working until destroyed.
     */
    @MainThread
    fun release() {
        val snapshot: List<BuiltTextMesh>
        synchronized(cacheLock) {
            snapshot = cache.values.toList()
            cache.clear()
        }
        for (entry in snapshot) {
            closeSafely(entry.mesh)
            entry.sideMesh?.let { closeSafely(it) }
        }
    }

    private fun createCapMaterial(style: Text3DStyle): PhysicallyBasedMaterial {
        return PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(style.faceColor)
            setEmissiveColor(style.faceEmissiveColor * style.faceEmissiveIntensity)
            setMetallic(style.metallic.coerceIn(0f, 1f))
            setRoughness(style.roughness.coerceIn(0.08f, 1f))
        }
    }

    private fun createSideMaterial(style: Text3DStyle): PhysicallyBasedMaterial {
        return PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(style.sideColor)
            setEmissiveColor(style.sideEmissiveColor * style.sideEmissiveIntensity)
            setMetallic(style.sideMetallic.coerceIn(0f, 1f))
            setRoughness(style.sideRoughness.coerceIn(0.08f, 1f))
        }
    }

    private fun attachInteractionComponents(
        entity: Entity,
        widthMeters: Float,
        heightMeters: Float,
        depthMeters: Float,
    ) {
        val colliderSize = Vector3(
            max(widthMeters, 0.18f),
            max(heightMeters, 0.08f),
            max(depthMeters, 0.05f),
        )
        val collision = CollisionComponent(
            collisionShape = listOf(ShapeResource.createBox(colliderSize)),
            physicsMaterial = PhysicsMaterialResource(),
        )
        entity.components.set(collision)
        entity.components.set(InteractableComponent())
        entity.components.set(HoverEffectComponent())
    }

    private fun closeSafely(mesh: MeshResource) {
        try {
            if (mesh.valid) {
                mesh.close()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Ignoring error while closing MeshResource", t)
        }
    }

    companion object {
        private const val TAG = "SpatialText3D"
    }
}
