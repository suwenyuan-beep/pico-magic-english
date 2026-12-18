package com.echoloci.spatial.text3d

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM geometry container representing an extruded 3D text/polygon mesh in right-handed
 * Y-up meter coordinates (`positions` and `normals` are flat XYZ triples; `uvs` are flat UV pairs).
 */
data class ExtrudedGeometry(
    val positions: List<Float>,
    val normals: List<Float>,
    val uvs: List<Float>,
    val indices: List<Int>,
    val widthMeters: Float,
    val heightMeters: Float,
    val depthMeters: Float,
)

/**
 * Dual-mesh extrusion geometry separating front/back caps from extruded side walls so each
 * surface can receive a distinct PBR material (e.g. porcelain-white face + sky-blue side walls).
 */
data class SplitExtrudedGeometry(
    val caps: ExtrudedGeometry,
    val sides: ExtrudedGeometry,
    val widthMeters: Float,
    val heightMeters: Float,
    val depthMeters: Float,
)

/**
 * Pure Kotlin 3D extrusion builder converting 2D polygons with holes into front, back, and
 * outward-normal beveled/flat side-wall geometry ready for PICO Spatial SDK [MeshModel].
 */
object ExtrudedMeshBuilder {

    /**
     * Convenience delegate to [com.echoloci.spatial.text3d.buildExtrudedGeometry].
     */
    fun buildExtrudedGeometry(
        polygons: List<PolygonWithHoles>,
        depthMeters: Float = 0.042f,
        scaleMeters: Float = 0.0018f,
        centerXY: Boolean = true,
        invertY: Boolean = true,
    ): ExtrudedGeometry = com.echoloci.spatial.text3d.buildExtrudedGeometry(
        polygons = polygons,
        depthMeters = depthMeters,
        scaleMeters = scaleMeters,
        centerXY = centerXY,
        invertY = invertY,
    )

    /**
     * Convenience delegate to [com.echoloci.spatial.text3d.buildSplitExtrudedGeometry].
     */
    fun buildSplitExtrudedGeometry(
        polygons: List<PolygonWithHoles>,
        depthMeters: Float = 0.020f,
        scaleMeters: Float = 0.0018f,
        centerXY: Boolean = true,
        invertY: Boolean = true,
    ): SplitExtrudedGeometry = com.echoloci.spatial.text3d.buildSplitExtrudedGeometry(
        polygons = polygons,
        depthMeters = depthMeters,
        scaleMeters = scaleMeters,
        centerXY = centerXY,
        invertY = invertY,
    )
}

/**
 * Builds extruded 3D triangle mesh geometry from [polygons].
 *
 * When [invertY] is `true`, Android Y-down 2D coordinates are flipped to 3D Y-up coordinates
 * before winding normalization and triangulation, guaranteeing outward CCW front faces (`+Z`),
 * outward back faces (`-Z`), and outward side quads along both outer contours and interior holes.
 */
fun buildExtrudedGeometry(
    polygons: List<PolygonWithHoles>,
    depthMeters: Float = 0.042f,
    scaleMeters: Float = 0.0018f,
    centerXY: Boolean = true,
    invertY: Boolean = true,
): ExtrudedGeometry {
    return buildExtrudedGeometryInternal(
        polygons = polygons,
        depthMeters = depthMeters,
        scaleMeters = scaleMeters,
        centerXY = centerXY,
        invertY = invertY,
        split = false,
    ).combined
}

/**
 * Builds dual-mesh extruded geometry separating front/back glyph caps (`caps`) from extruded
 * side walls (`sides`) with identical bounds and centering.
 */
fun buildSplitExtrudedGeometry(
    polygons: List<PolygonWithHoles>,
    depthMeters: Float = 0.020f,
    scaleMeters: Float = 0.0018f,
    centerXY: Boolean = true,
    invertY: Boolean = true,
    bevelSides: Boolean = true,
): SplitExtrudedGeometry {
    val built = buildExtrudedGeometryInternal(
        polygons = polygons,
        depthMeters = depthMeters,
        scaleMeters = scaleMeters,
        centerXY = centerXY,
        invertY = invertY,
        split = true,
        bevelSides = bevelSides,
    )
    return built.splitResult
}

private class GeometryStream {
    val positions = ArrayList<Float>(256)
    val normals = ArrayList<Float>(256)
    val uvs = ArrayList<Float>(192)
    val indices = ArrayList<Int>(256)

    fun addVertex(
        x: Float,
        y: Float,
        z: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        u: Float,
        v: Float,
    ): Int {
        val index = positions.size / 3
        positions.add(x)
        positions.add(y)
        positions.add(z)
        normals.add(nx)
        normals.add(ny)
        normals.add(nz)
        uvs.add(u)
        uvs.add(v)
        return index
    }

    fun toGeometry(widthMeters: Float, heightMeters: Float, depthMeters: Float): ExtrudedGeometry {
        if (indices.isEmpty() || positions.isEmpty()) return emptyGeometry()
        return ExtrudedGeometry(
            positions = positions,
            normals = normals,
            uvs = uvs,
            indices = indices,
            widthMeters = widthMeters,
            heightMeters = heightMeters,
            depthMeters = depthMeters,
        )
    }
}

private data class InternalExtrusionOutput(
    val combined: ExtrudedGeometry,
    val splitResult: SplitExtrudedGeometry,
)

private fun buildExtrudedGeometryInternal(
    polygons: List<PolygonWithHoles>,
    depthMeters: Float,
    scaleMeters: Float,
    centerXY: Boolean,
    invertY: Boolean,
    split: Boolean,
    bevelSides: Boolean = true,
): InternalExtrusionOutput {
    if (polygons.isEmpty() || !depthMeters.isFinite() || !scaleMeters.isFinite() ||
        depthMeters <= 0f || scaleMeters <= 0f
    ) {
        val empty = emptyGeometry()
        return InternalExtrusionOutput(empty, SplitExtrudedGeometry(empty, empty, 0f, 0f, 0f))
    }

    var minX = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var hasPoints = false

    fun mapPoint(p: Point2D): Point2D {
        val sx = p.x * scaleMeters
        val sy = (if (invertY) -p.y else p.y) * scaleMeters
        return Point2D(sx, sy)
    }

    for (poly in polygons) {
        for (p in poly.outer) {
            if (!p.x.isFinite() || !p.y.isFinite()) continue
            val m = mapPoint(p)
            minX = min(minX, m.x)
            maxX = max(maxX, m.x)
            minY = min(minY, m.y)
            maxY = max(maxY, m.y)
            hasPoints = true
        }
        for (hole in poly.holes) {
            for (p in hole) {
                if (!p.x.isFinite() || !p.y.isFinite()) continue
                val m = mapPoint(p)
                minX = min(minX, m.x)
                maxX = max(maxX, m.x)
                minY = min(minY, m.y)
                maxY = max(maxY, m.y)
                hasPoints = true
            }
        }
    }

    if (!hasPoints || !minX.isFinite() || !maxX.isFinite() || !minY.isFinite() || !maxY.isFinite()) {
        val empty = emptyGeometry()
        return InternalExtrusionOutput(empty, SplitExtrudedGeometry(empty, empty, 0f, 0f, 0f))
    }

    val widthMeters = max(0f, maxX - minX)
    val heightMeters = max(0f, maxY - minY)
    val offsetX = if (centerXY) (minX + maxX) * 0.5f else 0f
    val offsetY = if (centerXY) (minY + maxY) * 0.5f else 0f
    val halfDepth = depthMeters * 0.5f

    val capStream = GeometryStream()
    val sideStream = if (split) GeometryStream() else capStream

    fun computeFaceUv(x3d: Float, y3d: Float): Pair<Float, Float> {
        val sx = x3d + offsetX
        val sy = y3d + offsetY
        val u = if (widthMeters > 1e-6f) ((sx - minX) / widthMeters).coerceIn(0f, 1f) else 0.5f
        val v = if (heightMeters > 1e-6f) ((sy - minY) / heightMeters).coerceIn(0f, 1f) else 0.5f
        return u to v
    }

    for (rawPoly in polygons) {
        val mappedOuter = rawPoly.outer.mapNotNull { pt ->
            if (pt.x.isFinite() && pt.y.isFinite()) {
                val m = mapPoint(pt)
                Point2D(m.x - offsetX, m.y - offsetY)
            } else {
                null
            }
        }
        val mappedHoles = rawPoly.holes.map { hole ->
            hole.mapNotNull { pt ->
                if (pt.x.isFinite() && pt.y.isFinite()) {
                    val m = mapPoint(pt)
                    Point2D(m.x - offsetX, m.y - offsetY)
                } else {
                    null
                }
            }
        }

        // Normalize outer to CCW and holes to CW in the 3D XY plane before triangulation & walls.
        val sanitized = EarcutTriangulator.sanitizePolygon(
            PolygonWithHoles(outer = mappedOuter, holes = mappedHoles),
        )
        if (sanitized.outer.size < 3 || abs(EarcutTriangulator.signedArea(sanitized.outer)) <= 1e-12f) {
            continue
        }

        val triIndices = EarcutTriangulator.triangulate(sanitized)
        if (triIndices.size < 3) continue

        val ringVertices = ArrayList<Point2D>(
            sanitized.outer.size + sanitized.holes.sumOf { it.size },
        ).apply {
            addAll(sanitized.outer)
            for (hole in sanitized.holes) {
                addAll(hole)
            }
        }

        // Front face (+Z, CCW outward).
        val frontBase = capStream.positions.size / 3
        for (pt in ringVertices) {
            val (u, v) = computeFaceUv(pt.x, pt.y)
            capStream.addVertex(pt.x, pt.y, +halfDepth, 0f, 0f, 1f, u, v)
        }
        for (k in triIndices.indices step 3) {
            if (k + 2 >= triIndices.size) break
            capStream.indices.add(frontBase + triIndices[k])
            capStream.indices.add(frontBase + triIndices[k + 1])
            capStream.indices.add(frontBase + triIndices[k + 2])
        }

        // Back face (-Z, reversed winding so cross product points -Z).
        val backBase = capStream.positions.size / 3
        for (pt in ringVertices) {
            val (u, v) = computeFaceUv(pt.x, pt.y)
            capStream.addVertex(pt.x, pt.y, -halfDepth, 0f, 0f, -1f, 1f - u, v)
        }
        for (k in triIndices.indices step 3) {
            if (k + 2 >= triIndices.size) break
            capStream.indices.add(backBase + triIndices[k])
            capStream.indices.add(backBase + triIndices[k + 2])
            capStream.indices.add(backBase + triIndices[k + 1])
        }

        // Side walls + machined 45° front/back bevel rims with Auto-Smooth normals (42° threshold)
        // for continuous SPACE 1UP-style metallic edge reflections without faceted breaks.
        val allRings = ArrayList<List<Point2D>>(1 + sanitized.holes.size).apply {
            add(sanitized.outer)
            addAll(sanitized.holes)
        }
        val uvScale = max(widthMeters, heightMeters).coerceAtLeast(1e-4f)
        val bevelZ = min(depthMeters * 0.14f, 0.0032f)
        val frontMidZ = halfDepth - bevelZ
        val backMidZ = -halfDepth + bevelZ
        val autoSmoothCos = 0.743f // cos(42°)

        for (ring in allRings) {
            val m = ring.size
            if (m < 3) continue
            val edgeNx = FloatArray(m)
            val edgeNy = FloatArray(m)
            val edgeLenArr = FloatArray(m)
            for (i in 0 until m) {
                val a = ring[i]
                val b = ring[(i + 1) % m]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                edgeLenArr[i] = len
                if (len > 1e-7f) {
                    edgeNx[i] = dy / len
                    edgeNy[i] = -dx / len
                }
            }

            fun vertexNormalForEdge(vertexIdx: Int, edgeIdx: Int): Pair<Float, Float> {
                val nx = edgeNx[edgeIdx]
                val ny = edgeNy[edgeIdx]
                val otherEdge = if (vertexIdx == edgeIdx) (edgeIdx - 1 + m) % m else (edgeIdx + 1) % m
                if (edgeLenArr[otherEdge] <= 1e-7f) return nx to ny
                val onx = edgeNx[otherEdge]
                val ony = edgeNy[otherEdge]
                val dot = nx * onx + ny * ony
                if (dot < autoSmoothCos) return nx to ny
                val sx = nx + onx
                val sy = ny + ony
                val slen = hypot(sx.toDouble(), sy.toDouble()).toFloat()
                return if (slen > 1e-6f) (sx / slen) to (sy / slen) else (nx to ny)
            }

            var accumU = 0f
            for (i in 0 until m) {
                val edgeLen = edgeLenArr[i]
                if (edgeLen <= 1e-7f) continue
                val a = ring[i]
                val b = ring[(i + 1) % m]
                val (anx, any) = vertexNormalForEdge(i, i)
                val (bnx, bny) = vertexNormalForEdge((i + 1) % m, i)

                val u0 = accumU / uvScale
                accumU += edgeLen
                val u1 = accumU / uvScale

                if (!bevelSides) {
                    // Lightweight single-band flat side quad (67% fewer side triangles for real-time mini-games)
                    val nx = edgeNx[i]
                    val ny = edgeNy[i]
                    val s0 = sideStream.addVertex(a.x, a.y, +halfDepth, nx, ny, 0f, u0, 1.0f)
                    val s1 = sideStream.addVertex(b.x, b.y, +halfDepth, nx, ny, 0f, u1, 1.0f)
                    val s2 = sideStream.addVertex(a.x, a.y, -halfDepth, nx, ny, 0f, u0, 0.0f)
                    val s3 = sideStream.addVertex(b.x, b.y, -halfDepth, nx, ny, 0f, u1, 0.0f)
                    sideStream.indices.add(s0); sideStream.indices.add(s2); sideStream.indices.add(s3)
                    sideStream.indices.add(s0); sideStream.indices.add(s3); sideStream.indices.add(s1)
                } else {
                    // 45°-tilted smooth rim normals catch crisp continuous metallic edge highlights
                    val abNx = anx * 0.68f
                    val abNy = any * 0.68f
                    val bbNx = bnx * 0.68f
                    val bbNy = bny * 0.68f

                    // Band 1: Front 45° beveled metallic rim (+halfDepth -> +frontMidZ)
                    val f0 = sideStream.addVertex(a.x, a.y, +halfDepth, abNx, abNy, +0.733f, u0, 1.0f)
                    val f1 = sideStream.addVertex(b.x, b.y, +halfDepth, bbNx, bbNy, +0.733f, u1, 1.0f)
                    val fm0 = sideStream.addVertex(a.x, a.y, frontMidZ, anx, any, 0f, u0, 0.86f)
                    val fm1 = sideStream.addVertex(b.x, b.y, frontMidZ, bnx, bny, 0f, u1, 0.86f)
                    sideStream.indices.add(f0); sideStream.indices.add(fm0); sideStream.indices.add(fm1)
                    sideStream.indices.add(f0); sideStream.indices.add(fm1); sideStream.indices.add(f1)

                    // Band 2: Main extruded side wall (+frontMidZ -> -backMidZ)
                    val bm0 = sideStream.addVertex(a.x, a.y, backMidZ, anx, any, 0f, u0, 0.14f)
                    val bm1 = sideStream.addVertex(b.x, b.y, backMidZ, bnx, bny, 0f, u1, 0.14f)
                    sideStream.indices.add(fm0); sideStream.indices.add(bm0); sideStream.indices.add(bm1)
                    sideStream.indices.add(fm0); sideStream.indices.add(bm1); sideStream.indices.add(fm1)

                    // Band 3: Back 45° beveled metallic rim (-backMidZ -> -halfDepth)
                    val bk0 = sideStream.addVertex(a.x, a.y, -halfDepth, abNx, abNy, -0.733f, u0, 0.0f)
                    val bk1 = sideStream.addVertex(b.x, b.y, -halfDepth, bbNx, bbNy, -0.733f, u1, 0.0f)
                    sideStream.indices.add(bm0); sideStream.indices.add(bk0); sideStream.indices.add(bk1)
                    sideStream.indices.add(bm0); sideStream.indices.add(bk1); sideStream.indices.add(bm1)
                }
            }
        }
    }

    val capGeom = capStream.toGeometry(widthMeters, heightMeters, depthMeters)
    if (!split) {
        return InternalExtrusionOutput(capGeom, SplitExtrudedGeometry(capGeom, emptyGeometry(), widthMeters, heightMeters, depthMeters))
    }
    val sideGeom = sideStream.toGeometry(widthMeters, heightMeters, depthMeters)
    val empty = emptyGeometry()
    return InternalExtrusionOutput(
        combined = empty,
        splitResult = SplitExtrudedGeometry(
            caps = capGeom,
            sides = sideGeom,
            widthMeters = widthMeters,
            heightMeters = heightMeters,
            depthMeters = depthMeters,
        ),
    )
}

private fun emptyGeometry(): ExtrudedGeometry = ExtrudedGeometry(
    positions = emptyList(),
    normals = emptyList(),
    uvs = emptyList(),
    indices = emptyList(),
    widthMeters = 0f,
    heightMeters = 0f,
    depthMeters = 0f,
)
