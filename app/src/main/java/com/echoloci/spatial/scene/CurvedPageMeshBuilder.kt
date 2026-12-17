package com.echoloci.spatial.scene

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Pure-JVM geometry container for one side of the curved page sheet.
 */
data class CurvedPageSheetGeometry(
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray,
    val indices: IntArray,
)

/**
 * Pair of front (right-page-facing) and back (left-page-facing) curved sheet geometries.
 */
data class CurvedPageDoubleSheet(
    val front: CurvedPageSheetGeometry,
    val back: CurvedPageSheetGeometry,
)

/**
 * Arc-length-preserving procedural mesh builder for realistic curved book page turns.
 *
 * Uses cumulative geodesic integration (`ds = paperWidth / cols`, `x += ds * cos(phi)`,
 * `z += ds * sin(phi)`) so printed word textures bound to both faces never stretch or compress,
 * while exhibiting bottom-corner peel lead, aerodynamic S/C curl, and spine lift clearance.
 */
object CurvedPageMeshBuilder {

    const val DEFAULT_COLS = 14
    const val DEFAULT_ROWS = 8
    private const val BACK_SHEET_OFFSET_M = 0.0008f

    @Volatile
    private var cachedTopV: Float? = null

    /**
     * Inspects a PICO SDK primitive box's `+Z` front face UVs once to determine whether
     * Bitmap image top maps to `v = 0.0f` or `v = 1.0f`.
     */
    fun detectBitmapTopV(): Float {
        cachedTopV?.let { return it }
        val resolved = runCatching {
            val box = MeshResource.createBox(Vector3(1f, 1f, 0.1f), 0f)
            try {
                val positions = box.getPositions()
                val normals = box.getNormals() ?: FloatArray(0)
                val uvs = box.getUv0() ?: FloatArray(0)
                val vCount = minOf(positions.size / 3, normals.size / 3, uvs.size / 2)
                var bestScore = Float.NEGATIVE_INFINITY
                var topV = 0f
                for (i in 0 until vCount) {
                    val nz = normals[i * 3 + 2]
                    val py = positions[i * 3 + 1]
                    if (nz > 0.5f && py > bestScore) {
                        bestScore = py
                        topV = uvs[i * 2 + 1]
                    }
                }
                if (topV > 0.5f) 1f else 0f
            } finally {
                runCatching { if (box.valid) box.close() }
            }
        }.getOrDefault(0f)
        cachedTopV = resolved
        return resolved
    }

    /**
     * Builds paired front/back curved mesh data in pure Kotlin (safe for JVM unit tests).
     *
     * @param progress normalized sheet sweep in `[0f, 1f]` where `0f` lies flush on the right
     *        page wing and `1f` lies flush on the left page wing.
     * @param topV UV v-coordinate matching the top edge of an Android [android.graphics.Bitmap].
     */
    fun buildCurvedPageGeometry(
        paperWidthM: Float,
        paperHeightM: Float,
        cradleAngleDeg: Float = 6f,
        spineHalfGapM: Float = 0.012f,
        zSpineM: Float = 0.025f,
        progress: Float,
        topV: Float = 0f,
        cols: Int = DEFAULT_COLS,
        rows: Int = DEFAULT_ROWS,
    ): CurvedPageDoubleSheet {
        val safeCols = cols.coerceAtLeast(4)
        val safeRows = rows.coerceAtLeast(2)
        val p = progress.coerceIn(0f, 1f)
        val cradleRad = Math.toRadians(cradleAngleDeg.toDouble()).toFloat()
        val bottomV = 1f - topV

        val vertCount = (safeCols + 1) * (safeRows + 1)
        val gridX = FloatArray(vertCount)
        val gridY = FloatArray(vertCount)
        val gridZ = FloatArray(vertCount)

        val phiStart = cradleRad
        val phiEnd = (PI.toFloat() - cradleRad)
        val midSin = sin(PI * p).toFloat()
        val smoothT = p * p * (3f - 2f * p)
        val ds = paperWidthM / safeCols.toFloat()

        // Slight inward spine pull when mid-air prevents spine box clipping
        val spineZLift = zSpineM + 0.0045f * midSin

        for (r in 0..safeRows) {
            val vFrac = r.toFloat() / safeRows.toFloat() // 0 = bottom, 1 = top
            val yVal = (vFrac - 0.5f) * paperHeightM

            // Lower edge leads slightly during turn for realistic corner-peel silhouette
            val rowLag = (vFrac - 0.5f) * 0.09f * midSin
            val pRow = (p - rowLag).coerceIn(0f, 1f)
            val easedRow = pRow * pRow * (3f - 2f * pRow)
            val rowSin = sin(PI * easedRow).toFloat()

            // Base spine hinge angle sweeps smoothly while outer strip curls aerodynamically
            val baseAngle = phiStart + (phiEnd - phiStart) * easedRow
            val rootX = spineHalfGapM * (1f - 2f * smoothT)

            var curX = rootX
            var curZ = spineZLift

            val firstIdx = r * (safeCols + 1)
            gridX[firstIdx] = curX
            gridY[firstIdx] = yVal
            gridZ[firstIdx] = curZ

            // Determine local tangent along each geodesic segment using arc-length step ds
            for (c in 1..safeCols) {
                val sMid = (c - 0.5f) / safeCols.toFloat()
                // Flexible curl: spine stays taut; outer edge lags slightly on takeoff then whips smoothly
                val curl = rowSin * (0.48f * sin(PI * sMid).toFloat() - 0.34f * (sMid - 0.35f) * (1f - 2f * easedRow))
                val phi = baseAngle + curl
                curX += ds * cos(phi)
                curZ += ds * sin(phi)

                val idx = r * (safeCols + 1) + c
                gridX[idx] = curX
                gridY[idx] = yVal
                gridZ[idx] = curZ
            }
        }

        // Compute analytical normals via central differences along grid u (s) and v (y)
        val normX = FloatArray(vertCount)
        val normY = FloatArray(vertCount)
        val normZ = FloatArray(vertCount)

        for (r in 0..safeRows) {
            val rPrev = (r - 1).coerceAtLeast(0)
            val rNext = (r + 1).coerceAtMost(safeRows)
            for (c in 0..safeCols) {
                val cPrev = (c - 1).coerceAtLeast(0)
                val cNext = (c + 1).coerceAtMost(safeCols)

                val idxL = r * (safeCols + 1) + cPrev
                val idxR = r * (safeCols + 1) + cNext
                val idxD = rPrev * (safeCols + 1) + c
                val idxU = rNext * (safeCols + 1) + c

                val tsx = gridX[idxR] - gridX[idxL]
                val tsy = gridY[idxR] - gridY[idxL]
                val tsz = gridZ[idxR] - gridZ[idxL]

                val tvy = gridY[idxU] - gridY[idxD]
                val tvx = gridX[idxU] - gridX[idxD]
                val tvz = gridZ[idxU] - gridZ[idxD]

                // n = Ts x Tv
                var nx = tsy * tvz - tsz * tvy
                var ny = tsz * tvx - tsx * tvz
                var nz = tsx * tvy - tsy * tvx
                val len = hypot(hypot(nx.toDouble(), ny.toDouble()), nz.toDouble()).toFloat()
                val idx = r * (safeCols + 1) + c
                if (len > 1e-6f) {
                    normX[idx] = nx / len
                    normY[idx] = ny / len
                    normZ[idx] = nz / len
                } else {
                    normX[idx] = 0f
                    normY[idx] = 0f
                    normZ[idx] = 1f
                }
            }
        }

        val frontPos = FloatArray(vertCount * 3)
        val frontNorm = FloatArray(vertCount * 3)
        val frontUv = FloatArray(vertCount * 2)

        val backPos = FloatArray(vertCount * 3)
        val backNorm = FloatArray(vertCount * 3)
        val backUv = FloatArray(vertCount * 2)

        for (r in 0..safeRows) {
            val vFrac = r.toFloat() / safeRows.toFloat()
            val texV = bottomV + (topV - bottomV) * vFrac
            for (c in 0..safeCols) {
                val sFrac = c.toFloat() / safeCols.toFloat()
                val idx = r * (safeCols + 1) + c
                val p3 = idx * 3
                val u2 = idx * 2

                val x = gridX[idx]
                val y = gridY[idx]
                val z = gridZ[idx]
                val nx = normX[idx]
                val ny = normY[idx]
                val nz = normZ[idx]

                frontPos[p3] = x
                frontPos[p3 + 1] = y
                frontPos[p3 + 2] = z
                frontNorm[p3] = nx
                frontNorm[p3 + 1] = ny
                frontNorm[p3 + 2] = nz
                frontUv[u2] = sFrac
                frontUv[u2 + 1] = texV

                // Back sheet sits -0.8mm behind front along normal, flipped normals & left-to-right UV
                backPos[p3] = x - nx * BACK_SHEET_OFFSET_M
                backPos[p3 + 1] = y - ny * BACK_SHEET_OFFSET_M
                backPos[p3 + 2] = z - nz * BACK_SHEET_OFFSET_M
                backNorm[p3] = -nx
                backNorm[p3 + 1] = -ny
                backNorm[p3 + 2] = -nz
                backUv[u2] = 1f - sFrac
                backUv[u2 + 1] = texV
            }
        }

        val triCount = safeCols * safeRows * 2
        val frontIndices = IntArray(triCount * 3)
        val backIndices = IntArray(triCount * 3)
        var k = 0
        for (r in 0 until safeRows) {
            for (c in 0 until safeCols) {
                val i0 = r * (safeCols + 1) + c
                val i1 = i0 + 1
                val i3 = (r + 1) * (safeCols + 1) + c
                val i2 = i3 + 1

                frontIndices[k] = i0
                frontIndices[k + 1] = i1
                frontIndices[k + 2] = i2
                frontIndices[k + 3] = i0
                frontIndices[k + 4] = i2
                frontIndices[k + 5] = i3

                backIndices[k] = i0
                backIndices[k + 1] = i2
                backIndices[k + 2] = i1
                backIndices[k + 3] = i0
                backIndices[k + 4] = i3
                backIndices[k + 5] = i2
                k += 6
            }
        }

        return CurvedPageDoubleSheet(
            front = CurvedPageSheetGeometry(frontPos, frontNorm, frontUv, frontIndices),
            back = CurvedPageSheetGeometry(backPos, backNorm, backUv, backIndices),
        )
    }

    /**
     * Builds a hinged curved paper sheet in local pivot space (`x` in `0..paperWidthM`, arch along
     * `+Z`) whose GPU mesh is created once and rotated/scaled smoothly via `TransformComponent`.
     */
    fun buildHingedArchedSheet(
        paperWidthM: Float,
        paperHeightM: Float,
        archHeightM: Float = 0.034f,
        topV: Float = 0f,
        cols: Int = 12,
        rows: Int = 4,
    ): CurvedPageDoubleSheet {
        val safeCols = cols.coerceAtLeast(4)
        val safeRows = rows.coerceAtLeast(2)
        val bottomV = 1f - topV
        val vertCount = (safeCols + 1) * (safeRows + 1)

        val frontPos = FloatArray(vertCount * 3)
        val frontNorm = FloatArray(vertCount * 3)
        val frontUv = FloatArray(vertCount * 2)

        val backPos = FloatArray(vertCount * 3)
        val backNorm = FloatArray(vertCount * 3)
        val backUv = FloatArray(vertCount * 2)

        for (r in 0..safeRows) {
            val vFrac = r.toFloat() / safeRows.toFloat()
            val yVal = (vFrac - 0.5f) * paperHeightM
            val texV = bottomV + (topV - bottomV) * vFrac

            for (c in 0..safeCols) {
                val sFrac = c.toFloat() / safeCols.toFloat()
                val xVal = sFrac * paperWidthM
                val zVal = archHeightM * sin(PI * sFrac).toFloat()

                val tx = paperWidthM
                val tz = (PI * archHeightM * cos(PI * sFrac)).toFloat()
                val nLen = hypot(tx.toDouble(), tz.toDouble()).toFloat().coerceAtLeast(1e-6f)
                val nx = -tz / nLen
                val ny = 0f
                val nz = tx / nLen

                val idx = r * (safeCols + 1) + c
                val p3 = idx * 3
                val u2 = idx * 2

                frontPos[p3] = xVal
                frontPos[p3 + 1] = yVal
                frontPos[p3 + 2] = zVal
                frontNorm[p3] = nx
                frontNorm[p3 + 1] = ny
                frontNorm[p3 + 2] = nz
                frontUv[u2] = sFrac
                frontUv[u2 + 1] = texV

                backPos[p3] = xVal - nx * BACK_SHEET_OFFSET_M
                backPos[p3 + 1] = yVal
                backPos[p3 + 2] = zVal - nz * BACK_SHEET_OFFSET_M
                backNorm[p3] = -nx
                backNorm[p3 + 1] = 0f
                backNorm[p3 + 2] = -nz
                backUv[u2] = 1f - sFrac
                backUv[u2 + 1] = texV
            }
        }

        val triCount = safeCols * safeRows * 2
        val frontIndices = IntArray(triCount * 3)
        val backIndices = IntArray(triCount * 3)
        var k = 0
        for (r in 0 until safeRows) {
            for (c in 0 until safeCols) {
                val i0 = r * (safeCols + 1) + c
                val i1 = i0 + 1
                val i3 = (r + 1) * (safeCols + 1) + c
                val i2 = i3 + 1

                frontIndices[k] = i0
                frontIndices[k + 1] = i1
                frontIndices[k + 2] = i2
                frontIndices[k + 3] = i0
                frontIndices[k + 4] = i2
                frontIndices[k + 5] = i3

                backIndices[k] = i0
                backIndices[k + 1] = i2
                backIndices[k + 2] = i1
                backIndices[k + 3] = i0
                backIndices[k + 4] = i3
                backIndices[k + 5] = i2
                k += 6
            }
        }

        return CurvedPageDoubleSheet(
            front = CurvedPageSheetGeometry(frontPos, frontNorm, frontUv, frontIndices),
            back = CurvedPageSheetGeometry(backPos, backNorm, backUv, backIndices),
        )
    }

    /**
     * Converts pure-Kotlin [CurvedPageSheetGeometry] into a PICO Spatial SDK [MeshModel].
     */
    fun toMeshModel(sheet: CurvedPageSheetGeometry): MeshModel {
        val count = sheet.positions.size / 3
        val posList = ArrayList<Vector3>(count)
        val normList = ArrayList<Vector3>(count)
        val uvList = ArrayList<Vector2>(count)
        for (i in 0 until count) {
            val p3 = i * 3
            val u2 = i * 2
            posList.add(Vector3(sheet.positions[p3], sheet.positions[p3 + 1], sheet.positions[p3 + 2]))
            normList.add(Vector3(sheet.normals[p3], sheet.normals[p3 + 1], sheet.normals[p3 + 2]))
            uvList.add(Vector2(sheet.uvs[u2], sheet.uvs[u2 + 1]))
        }
        val idxList = ArrayList<Int>(sheet.indices.size)
        for (idx in sheet.indices) {
            idxList.add(idx)
        }
        return MeshModel(
            positions = posList,
            triangleIndices = idxList,
            normals = normList,
            uv0 = uvList,
        )
    }
}
