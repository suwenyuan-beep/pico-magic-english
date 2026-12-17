package com.echoloci.spatial.scene

import android.graphics.Bitmap
import android.graphics.Color
import androidx.annotation.MainThread
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PolygonFillMode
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
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.mesh.MeshAnchor
import java.util.EnumMap
import java.util.UUID
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Vision Pro Magic Room + PICO MR official–inspired semantic color buckets for live spatial grids.
 */
enum class SpatialMeshSemanticBucket(
    val r: Float,
    val g: Float,
    val b: Float,
    val alpha: Float,
) {
    /** Walls, beams, columns, stairways — Airy Neon Cyan. */
    WALL(r = 0.28f, g = 0.90f, b = 0.96f, alpha = 0.56f),

    /** Floors — Warm Mint / Lime. */
    FLOOR(r = 0.56f, g = 0.92f, b = 0.52f, alpha = 0.52f),

    /** Ceilings — Soft Electric Violet. */
    CEILING(r = 0.70f, g = 0.62f, b = 0.98f, alpha = 0.48f),

    /** Tables, chairs, sofas, beds, cabinets — Warm Amber Gold. */
    FURNITURE(r = 0.99f, g = 0.80f, b = 0.28f, alpha = 0.62f),

    /** Doors, windows, openings, curtains — Neon Sakura Pink. */
    PORTAL(r = 0.98f, g = 0.54f, b = 0.76f, alpha = 0.60f),

    /** Plants, screens, lamps, appliances, wall art, humans — Crisp Coral-White. */
    OBJECT(r = 0.98f, g = 0.92f, b = 0.84f, alpha = 0.68f),

    /** Unclassified / tilted surfaces — Ice Sky. */
    OTHER(r = 0.60f, g = 0.88f, b = 0.99f, alpha = 0.50f),
}

/**
 * Pure-Kotlin 2D UV pair (kept independent of PICO SDK types for JVM unit tests).
 */
data class GridUv(
    val u: Float,
    val v: Float,
)

/**
 * Pure-Kotlin compacted triangle geometry with world-space box-mapped square-grid UVs
 * for one semantic color bucket of a spatial mesh chunk.
 */
data class WireframeBucketGeometry(
    val bucket: SpatialMeshSemanticBucket,
    val positions: List<AimVec3>,
    val uvs: List<GridUv>,
    val indices: List<Int>,
)

/**
 * Pure-Kotlin geometry builder, world-space triplanar UV projector, and semantic classifier
 * for live PICO spatial square-grid meshes.
 */
object SpatialMeshWireframeBuilder {

    /** Side length of each world-space square grid cell in meters (20cm × 20cm). */
    const val DEFAULT_GRID_CELL_METERS = 0.20f

    /** Secondary semantic buckets smaller than this triangle count are merged into the dominant bucket. */
    const val MIN_SUB_BUCKET_TRIANGLES = 8

    /** Minimum double-area (`2 * triangleArea` in m²) below which noisy sliver triangles are dropped. */
    const val MIN_DOUBLE_AREA_M2 = 0.0008f

    /**
     * Maps a PICO [SemanticLabelType] to its color bucket, or returns `null` for `UNKNOWN`
     * so callers can fall back to normal/height geometric classification.
     */
    fun classifySemanticLabel(label: SemanticLabelType): SpatialMeshSemanticBucket? = when (label) {
        SemanticLabelType.FLOOR -> SpatialMeshSemanticBucket.FLOOR
        SemanticLabelType.CEILING -> SpatialMeshSemanticBucket.CEILING
        SemanticLabelType.WALL,
        SemanticLabelType.VIRTUAL_WALL,
        SemanticLabelType.BEAM,
        SemanticLabelType.COLUMN,
        SemanticLabelType.STAIRWAY -> SpatialMeshSemanticBucket.WALL
        SemanticLabelType.DOOR,
        SemanticLabelType.WINDOW,
        SemanticLabelType.OPENING,
        SemanticLabelType.CURTAIN -> SpatialMeshSemanticBucket.PORTAL
        SemanticLabelType.TABLE,
        SemanticLabelType.SOFA,
        SemanticLabelType.CHAIR,
        SemanticLabelType.BED,
        SemanticLabelType.CABINET -> SpatialMeshSemanticBucket.FURNITURE
        SemanticLabelType.SCREEN,
        SemanticLabelType.LAMP,
        SemanticLabelType.PLANT,
        SemanticLabelType.WALL_ART,
        SemanticLabelType.REFRIGERATOR,
        SemanticLabelType.WASHING_MACHINE,
        SemanticLabelType.AIR_CONDITIONER,
        SemanticLabelType.HUMAN -> SpatialMeshSemanticBucket.OBJECT
        SemanticLabelType.UNKNOWN -> null
    }

    /**
     * Geometric fallback when a triangle has no semantic label or `UNKNOWN`:
     * classifies by unit normal Y component and centroid height relative to the user's head.
     */
    fun classifyByGeometry(
        normalY: Float,
        centroidY: Float,
        headY: Float,
    ): SpatialMeshSemanticBucket = when {
        normalY >= 0.65f -> {
            if (centroidY <= headY - 0.85f) {
                SpatialMeshSemanticBucket.FLOOR
            } else {
                SpatialMeshSemanticBucket.FURNITURE
            }
        }
        normalY <= -0.65f -> {
            if (centroidY >= headY + 0.35f) {
                SpatialMeshSemanticBucket.CEILING
            } else {
                SpatialMeshSemanticBucket.FURNITURE
            }
        }
        abs(normalY) <= 0.35f -> SpatialMeshSemanticBucket.WALL
        else -> SpatialMeshSemanticBucket.OTHER
    }

    /**
     * Selects the dominant box-projection axis for a triangle normal:
     * `0` = X-facing wall (project Z, Y), `1` = Y-facing floor/ceiling (project X, Z),
     * `2` = Z-facing wall (project X, Y).
     */
    fun dominantProjectionAxis(nx: Float, ny: Float, nz: Float): Int {
        val ax = abs(nx)
        val ay = abs(ny)
        val az = abs(nz)
        return when {
            ay >= ax && ay >= az -> 1
            ax >= az -> 0
            else -> 2
        }
    }

    /**
     * Projects a 3D point in meters onto a uniform world-space square-grid UV coordinate.
     */
    fun projectWorldUv(
        pos: AimVec3,
        axis: Int,
        gridCellMeters: Float = DEFAULT_GRID_CELL_METERS,
    ): GridUv {
        val invCell = 1f / gridCellMeters.coerceAtLeast(0.04f)
        return when (axis) {
            0 -> GridUv(pos.z * invCell, pos.y * invCell)
            1 -> GridUv(pos.x * invCell, pos.z * invCell)
            else -> GridUv(pos.x * invCell, pos.y * invCell)
        }
    }

    /**
     * Splits a chunk's already-transformed vertices and triangle indices into compacted per-bucket
     * [WireframeBucketGeometry] meshes with world-space triplanar square-grid UVs.
     *
     * Filters out-of-bounds/degenerate/sliver triangles and merges tiny sub-buckets into the chunk's
     * dominant semantic bucket to keep GPU draw calls minimal.
     */
    fun buildSemanticBuckets(
        localVerts: List<AimVec3>,
        indices: List<Int>,
        semanticLabels: List<SemanticLabelType>,
        headY: Float,
        gridCellMeters: Float = DEFAULT_GRID_CELL_METERS,
        minSubBucketTriangles: Int = MIN_SUB_BUCKET_TRIANGLES,
    ): Map<SpatialMeshSemanticBucket, WireframeBucketGeometry> {
        if (localVerts.isEmpty() || indices.size < 3) return emptyMap()
        val triCount = indices.size / 3
        val vertCount = localVerts.size

        val perTriangleSemantics = semanticLabels.size >= triCount
        val perVertexSemantics = !perTriangleSemantics && semanticLabels.size >= vertCount
        val singleSemantic = if (semanticLabels.size == 1) {
            classifySemanticLabel(semanticLabels[0])
        } else {
            null
        }

        // Pass 1: classify valid triangles & compute projection axis
        val triI0 = IntArray(triCount)
        val triI1 = IntArray(triCount)
        val triI2 = IntArray(triCount)
        val triAxis = IntArray(triCount)
        val triBucketOrdinal = IntArray(triCount)
        val bucketCounts = IntArray(SpatialMeshSemanticBucket.entries.size)
        var validTris = 0

        for (t in 0 until triCount) {
            val base = t * 3
            val i0 = indices[base]
            val i1 = indices[base + 1]
            val i2 = indices[base + 2]
            if (i0 !in 0 until vertCount || i1 !in 0 until vertCount || i2 !in 0 until vertCount) {
                continue
            }
            if (i0 == i1 || i1 == i2 || i2 == i0) continue

            val a = localVerts[i0]
            val b = localVerts[i1]
            val c = localVerts[i2]
            val ux = b.x - a.x
            val uy = b.y - a.y
            val uz = b.z - a.z
            val vx = c.x - a.x
            val vy = c.y - a.y
            val vz = c.z - a.z
            val cx = uy * vz - uz * vy
            val cy = uz * vx - ux * vz
            val cz = ux * vy - uy * vx
            val doubleArea = sqrt(cx * cx + cy * cy + cz * cz)
            if (doubleArea < MIN_DOUBLE_AREA_M2) continue

            val invArea = 1f / doubleArea
            val nx = cx * invArea
            val ny = cy * invArea
            val nz = cz * invArea

            val semanticBucket = when {
                perTriangleSemantics -> classifySemanticLabel(semanticLabels[t])
                perVertexSemantics -> classifySemanticLabel(semanticLabels[i0])
                    ?: classifySemanticLabel(semanticLabels[i1])
                    ?: classifySemanticLabel(semanticLabels[i2])
                else -> singleSemantic
            }

            val bucket = semanticBucket ?: classifyByGeometry(
                normalY = ny,
                centroidY = (a.y + b.y + c.y) / 3f,
                headY = headY,
            )

            triI0[validTris] = i0
            triI1[validTris] = i1
            triI2[validTris] = i2
            triAxis[validTris] = dominantProjectionAxis(nx, ny, nz)
            triBucketOrdinal[validTris] = bucket.ordinal
            bucketCounts[bucket.ordinal]++
            validTris++
        }

        if (validTris == 0) return emptyMap()

        // Find dominant bucket so tiny semantic slivers don't spawn extra draw calls
        var dominantOrdinal = 0
        var dominantCount = 0
        for (ord in bucketCounts.indices) {
            if (bucketCounts[ord] > dominantCount) {
                dominantCount = bucketCounts[ord]
                dominantOrdinal = ord
            }
        }
        val shouldMergeSmall = minSubBucketTriangles > 0 && dominantCount >= minSubBucketTriangles

        class BucketAccumulator {
            // Key = (origVertexIndex shl 2) or axis (0..2) so flat regions share vertices cleanly
            // while 90-degree corners split UVs with zero stretching.
            val remap = HashMap<Long, Int>()
            val positions = ArrayList<AimVec3>()
            val uvs = ArrayList<GridUv>()
            val outIndices = ArrayList<Int>()

            fun addTriangle(i0: Int, i1: Int, i2: Int, axis: Int) {
                outIndices.add(mapVert(i0, axis))
                outIndices.add(mapVert(i1, axis))
                outIndices.add(mapVert(i2, axis))
            }

            private fun mapVert(origIdx: Int, axis: Int): Int {
                val key = (origIdx.toLong() shl 2) or axis.toLong()
                val existing = remap[key]
                if (existing != null) return existing
                val next = positions.size
                val pos = localVerts[origIdx]
                positions.add(pos)
                uvs.add(projectWorldUv(pos, axis, gridCellMeters))
                remap[key] = next
                return next
            }
        }

        val allBuckets = SpatialMeshSemanticBucket.entries
        val accumulators = EnumMap<SpatialMeshSemanticBucket, BucketAccumulator>(
            SpatialMeshSemanticBucket::class.java,
        )

        for (k in 0 until validTris) {
            val rawOrd = triBucketOrdinal[k]
            val finalOrd = if (shouldMergeSmall && bucketCounts[rawOrd] < minSubBucketTriangles) {
                dominantOrdinal
            } else {
                rawOrd
            }
            val bucket = allBuckets[finalOrd]
            val acc = accumulators.getOrPut(bucket) { BucketAccumulator() }
            acc.addTriangle(triI0[k], triI1[k], triI2[k], triAxis[k])
        }

        val result = EnumMap<SpatialMeshSemanticBucket, WireframeBucketGeometry>(
            SpatialMeshSemanticBucket::class.java,
        )
        for ((bucket, acc) in accumulators) {
            if (acc.positions.size >= 3 && acc.outIndices.size >= 3) {
                result[bucket] = WireframeBucketGeometry(
                    bucket = bucket,
                    positions = acc.positions,
                    uvs = acc.uvs,
                    indices = acc.outIndices,
                )
            }
        }
        return result
    }
}

/**
 * High-performance real-time PICO spatial square-grid renderer with Magic Room–style semantic
 * coloring and see-through-walls X-Ray rendering.
 *
 * Uses hardware `PolygonFillMode.FILL` + a single shared mipmapped procedural square-grid texture
 * (`SamplerWrapMode.REPEAT`) with world-space triplanar UVs, and applies **dirty-only incremental
 * updates** so unchanged room chunks incur zero CPU or GPU upload cost.
 */
class SpatialMeshWireframeRenderer(
    private val parentRoot: Entity,
) {
    private data class BucketVisual(
        val entity: ModelEntity,
        val mesh: MeshResource,
    )

    private val wireframeRoot = Entity().apply {
        setName("voice_cannon_spatial_mesh_wireframe_root")
    }
    private var sharedGridTexture: TextureResource? = null
    private val materials = EnumMap<SpatialMeshSemanticBucket, UnlitMaterial>(
        SpatialMeshSemanticBucket::class.java,
    )
    private val anchorVisuals = HashMap<UUID, EnumMap<SpatialMeshSemanticBucket, BucketVisual>>()
    private var attached = false
    private var disposed = false

    /**
     * Thread-safe background preparation for ONLY the specified dirty [anchors].
     */
    fun prepareAnchors(
        anchors: List<MeshAnchor>,
        originOffset: Vector3,
        ex: Vector3,
        ey: Vector3,
        ez: Vector3,
        headLocalY: Float,
    ): Map<UUID, Map<SpatialMeshSemanticBucket, WireframeBucketGeometry>> {
        if (anchors.isEmpty()) return emptyMap()

        fun worldPointToLocal(wx: Float, wy: Float, wz: Float): AimVec3 = AimVec3(
            x = originOffset.x + ex.x * wx + ey.x * wy + ez.x * wz,
            y = originOffset.y + ex.y * wx + ey.y * wy + ez.y * wz,
            z = originOffset.z + ex.z * wx + ey.z * wy + ez.z * wz,
        )

        val prepared = HashMap<UUID, Map<SpatialMeshSemanticBucket, WireframeBucketGeometry>>(anchors.size)
        for (anchor in anchors) {
            val verts = anchor.vertices
            val idx = anchor.indices
            if (verts.isEmpty() || idx.size < 3) {
                prepared[anchor.anchorUUID] = emptyMap()
                continue
            }

            val tf = anchor.transform
            val mPos = tf.position
            val mQuat = tf.quaternion
            val mScale = tf.scale

            val localVerts = ArrayList<AimVec3>(verts.size)
            for (v in verts) {
                val scaled = Vector3(v.x * mScale.x, v.y * mScale.y, v.z * mScale.z)
                val rot = mQuat.rotateVector(scaled)
                localVerts.add(
                    worldPointToLocal(
                        mPos.x + rot.x,
                        mPos.y + rot.y,
                        mPos.z + rot.z,
                    ),
                )
            }

            prepared[anchor.anchorUUID] = SpatialMeshWireframeBuilder.buildSemanticBuckets(
                localVerts = localVerts,
                indices = idx,
                semanticLabels = anchor.semantics,
                headY = headLocalY,
            )
        }
        return prepared
    }

    /**
     * Applies ONLY dirty/removed anchor changes on the main thread, leaving all unchanged anchors
     * completely untouched on both CPU and GPU.
     */
    @MainThread
    fun applyDelta(
        updated: Map<UUID, Map<SpatialMeshSemanticBucket, WireframeBucketGeometry>>,
        removedIds: Set<UUID>,
    ) {
        if (disposed || !parentRoot.valid || !wireframeRoot.valid) return

        for (id in removedIds) {
            anchorVisuals.remove(id)?.values?.forEach { releaseVisual(it) }
        }
        if (updated.isEmpty()) return

        ensureAttached()
        ensureMaterials()

        for ((uuid, bucketMap) in updated) {
            if (bucketMap.isEmpty()) {
                anchorVisuals.remove(uuid)?.values?.forEach { releaseVisual(it) }
                continue
            }
            val existingBuckets = anchorVisuals.getOrPut(uuid) {
                EnumMap(SpatialMeshSemanticBucket::class.java)
            }

            val removedBuckets = existingBuckets.keys.filter { it !in bucketMap }
            for (b in removedBuckets) {
                existingBuckets.remove(b)?.let { releaseVisual(it) }
            }

            for ((bucket, geom) in bucketMap) {
                val mat = materials[bucket] ?: continue
                val meshModel = toMeshModel(geom) ?: continue
                val existing = existingBuckets[bucket]
                if (existing != null && existing.entity.valid && existing.mesh.valid) {
                    val replaced = runCatching {
                        existing.mesh.replaceWithMeshModel(meshModel, null)
                    }.getOrDefault(false)
                    if (replaced) continue
                    releaseVisual(existing)
                    existingBuckets.remove(bucket)
                }

                val newVisual = createVisual(uuid, bucket, meshModel, mat)
                if (newVisual != null) {
                    existingBuckets[bucket] = newVisual
                }
            }

            if (existingBuckets.isEmpty()) {
                anchorVisuals.remove(uuid)
            }
        }
    }

    /**
     * Destroys all live grid entities & meshes (zero GPU cost while toggled off or inactive)
     * while keeping the shared texture & materials warm for instant re-enable.
     */
    @MainThread
    fun clearAll() {
        for (bucketMap in anchorVisuals.values) {
            for (visual in bucketMap.values) {
                releaseVisual(visual)
            }
        }
        anchorVisuals.clear()
    }

    /**
     * Permanently releases all entities, meshes, shared materials, texture, and root container.
     */
    @MainThread
    fun dispose() {
        if (disposed) return
        disposed = true
        clearAll()
        for (mat in materials.values) {
            runCatching { if (mat.valid) mat.close() }
        }
        materials.clear()
        runCatching { sharedGridTexture?.takeIf { it.valid }?.close() }
        sharedGridTexture = null
        runCatching {
            if (attached && parentRoot.valid && wireframeRoot.valid) {
                parentRoot.removeChild(wireframeRoot)
            }
            if (wireframeRoot.valid) {
                wireframeRoot.destroy(true)
            }
        }
        attached = false
    }

    private fun ensureAttached() {
        if (attached) return
        runCatching {
            if (parentRoot.valid && wireframeRoot.valid) {
                parentRoot.addChild(wireframeRoot)
                attached = true
            }
        }
    }

    private fun ensureMaterials() {
        if (materials.size == SpatialMeshSemanticBucket.entries.size &&
            sharedGridTexture?.valid == true
        ) {
            return
        }
        val gridTex = sharedGridTexture?.takeIf { it.valid } ?: createSquareGridTexture()?.also {
            sharedGridTexture = it
        } ?: return

        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.REPEAT
            tWrapMode = SamplerWrapMode.REPEAT
        }

        for (bucket in SpatialMeshSemanticBucket.entries) {
            if (materials[bucket]?.valid == true) continue
            runCatching {
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(Color4(bucket.r, bucket.g, bucket.b, 1f))
                    setBaseColorTextureParameter(MaterialTextureParameter(gridTex, sampler))
                    setOpacity(bucket.alpha)
                    setPolygonFillMode(PolygonFillMode.FILL)
                    setCullingMode(MaterialCullingMode.BACK)
                    setDepthTest(true)
                    setDepthWrite(false)
                    setApplyToneMapping(false)
                }
            }.getOrNull()?.let { mat ->
                materials[bucket] = mat
            }
        }
    }

    /**
     * Builds a crisp, airy 256×256 procedural square-grid texture with delicate translucent lines
     * and subtle glowing corner intersection dots (matching PICO MR's official spatial mesh style).
     */
    private fun createSquareGridTexture(): TextureResource? {
        val size = 256
        val pixels = IntArray(size * size)
        val halfLine = 2.6f
        val dotRadius = 6.5f

        for (y in 0 until size) {
            val dy = min(y, size - 1 - y).toFloat()
            for (x in 0 until size) {
                val dx = min(x, size - 1 - x).toFloat()
                val edgeDist = min(dx, dy)
                val lineAlpha = when {
                    edgeDist <= 1.2f -> 0.88f
                    edgeDist < halfLine -> 0.88f * (1f - (edgeDist - 1.2f) / (halfLine - 1.2f))
                    else -> 0f
                }

                // Subtle bright node dot at each square intersection (corners of the tile)
                val cornerDist = sqrt(dx * dx + dy * dy)
                val dotAlpha = if (cornerDist < dotRadius) {
                    val t = 1f - cornerDist / dotRadius
                    0.96f * t * t
                } else {
                    0f
                }

                val finalAlpha = maxOf(lineAlpha, dotAlpha).coerceIn(0f, 1f)
                val aByte = (finalAlpha * 255f + 0.5f).toInt().coerceIn(0, 255)
                pixels[y * size + x] = if (aByte > 0) Color.argb(aByte, 255, 255, 255) else 0
            }
        }

        val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        return try {
            runCatching {
                TextureResource(
                    bitmap,
                    TextureCreateOption().apply {
                        this.name = "spatial_square_grid_tex_${System.nanoTime()}"
                        textureEncoding = TextureEncoding.SRGB
                        colorSpace = TextureColorSpace.SRGB
                        mipmapMode = TextureMipmapMode.GENERATE_ALL
                    },
                )
            }.getOrNull()
        } finally {
            bitmap.recycle()
        }
    }

    private fun toMeshModel(geom: WireframeBucketGeometry): MeshModel? {
        if (geom.positions.size < 3 || geom.indices.size < 3 || geom.uvs.size != geom.positions.size) {
            return null
        }
        val posList = ArrayList<Vector3>(geom.positions.size)
        val uvList = ArrayList<Vector2>(geom.uvs.size)
        for (i in geom.positions.indices) {
            val p = geom.positions[i]
            val uv = geom.uvs[i]
            posList.add(Vector3(p.x, p.y, p.z))
            uvList.add(Vector2(uv.u, uv.v))
        }
        return MeshModel(
            positions = posList,
            triangleIndices = geom.indices,
            uv0 = uvList,
        )
    }

    private fun createVisual(
        uuid: UUID,
        bucket: SpatialMeshSemanticBucket,
        model: MeshModel,
        material: UnlitMaterial,
    ): BucketVisual? {
        val mesh = runCatching {
            MeshResource.createWithMeshModel(
                model = model,
                bounds = null,
                name = "spatial_grid_${uuid.mostSignificantBits.toString(16)}_${bucket.name}",
            )
        }.getOrNull() ?: return null

        val entity = runCatching {
            ModelEntity(mesh, material).apply {
                setName("spatial_grid_ent_${uuid.mostSignificantBits.toString(16)}_${bucket.name}")
            }
        }.getOrNull()

        if (entity == null) {
            runCatching { if (mesh.valid) mesh.close() }
            return null
        }

        val added = runCatching {
            if (wireframeRoot.valid && entity.valid) {
                wireframeRoot.addChild(entity)
                true
            } else {
                false
            }
        }.getOrDefault(false)

        if (!added) {
            runCatching { if (entity.valid) entity.destroy(true) }
            runCatching { if (mesh.valid) mesh.close() }
            return null
        }

        return BucketVisual(entity = entity, mesh = mesh)
    }

    private fun releaseVisual(visual: BucketVisual) {
        runCatching {
            if (wireframeRoot.valid && visual.entity.valid) {
                wireframeRoot.removeChild(visual.entity)
            }
            if (visual.entity.valid) {
                visual.entity.destroy(true)
            }
        }
        runCatching {
            if (visual.mesh.valid) {
                visual.mesh.close()
            }
        }
    }
}
