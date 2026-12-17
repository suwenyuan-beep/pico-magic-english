package com.echoloci.spatial.text3d

import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EarcutAndExtrusionTest {

    @Test
    fun convexSquareTriangulatesToTwoCcwTriangles() {
        val square = listOf(
            Point2D(0f, 0f),
            Point2D(10f, 0f),
            Point2D(10f, 10f),
            Point2D(0f, 10f),
        )
        val indices = EarcutTriangulator.triangulate(PolygonWithHoles(outer = square))

        assertEquals(6, indices.size)
        assertAllIndicesInRange(indices, square.size)

        val totalArea = sumTriangleSignedAreas(square, indices)
        assertEquals(100f, totalArea, 1e-3f)
        assertEveryTrianglePositiveArea(square, indices)
    }

    @Test
    fun squareWithCenteredSquareHoleProducesEightTrianglesExcludingCenter() {
        val outer = listOf(
            Point2D(0f, 0f),
            Point2D(10f, 0f),
            Point2D(10f, 10f),
            Point2D(0f, 10f),
        )
        val hole = listOf(
            Point2D(3f, 3f),
            Point2D(3f, 7f),
            Point2D(7f, 7f),
            Point2D(7f, 3f),
        )
        val polygon = PolygonWithHoles(outer = outer, holes = listOf(hole))
        val combined = outer + hole
        val indices = EarcutTriangulator.triangulate(polygon)

        assertEquals(24, indices.size)
        assertAllIndicesInRange(indices, combined.size)
        assertEveryTrianglePositiveArea(combined, indices)

        val totalArea = sumTriangleSignedAreas(combined, indices)
        assertEquals(100f - 16f, totalArea, 1e-2f)

        val holeCenter = Point2D(5f, 5f)
        assertFalse(
            "No triangulated face may cover the interior hole center",
            isPointInsideAnyTriangle(holeCenter, combined, indices),
        )
    }

    @Test
    fun concaveCShapedPolygonTriangulatesCleanlyWithoutCrossingNotch() {
        val cShape = listOf(
            Point2D(0f, 0f),
            Point2D(10f, 0f),
            Point2D(10f, 2f),
            Point2D(3f, 2f),
            Point2D(3f, 8f),
            Point2D(10f, 8f),
            Point2D(10f, 10f),
            Point2D(0f, 10f),
        )
        val indices = EarcutTriangulator.triangulate(PolygonWithHoles(outer = cShape))

        assertEquals((cShape.size - 2) * 3, indices.size)
        assertAllIndicesInRange(indices, cShape.size)
        assertEveryTrianglePositiveArea(cShape, indices)

        val expectedArea = EarcutTriangulator.signedArea(cShape)
        val totalArea = sumTriangleSignedAreas(cShape, indices)
        assertEquals(expectedArea, totalArea, 1e-2f)

        val notchPoint = Point2D(6f, 5f)
        assertFalse(
            "Concave mouth of C-shape must not be covered by any triangle",
            isPointInsideAnyTriangle(notchPoint, cShape, indices),
        )
    }

    @Test
    fun outerSquareWithTwoHolesProducesFourteenTriangles() {
        val outer = listOf(
            Point2D(0f, 0f),
            Point2D(10f, 0f),
            Point2D(10f, 12f),
            Point2D(0f, 12f),
        )
        val topHole = listOf(
            Point2D(2f, 7f),
            Point2D(8f, 7f),
            Point2D(8f, 10f),
            Point2D(2f, 10f),
        )
        val bottomHole = listOf(
            Point2D(2f, 2f),
            Point2D(8f, 2f),
            Point2D(8f, 5f),
            Point2D(2f, 5f),
        )
        val polygon = PolygonWithHoles(outer = outer, holes = listOf(topHole, bottomHole))
        val combined = outer + topHole + bottomHole
        val indices = EarcutTriangulator.triangulate(polygon)

        // n_outer (4) + n_holes (8) + 2 * num_holes (4) - 2 = 14 triangles = 42 indices
        assertEquals(42, indices.size)
        assertAllIndicesInRange(indices, combined.size)
        assertEveryTrianglePositiveArea(combined, indices)

        val expectedArea = 120f - 18f - 18f
        assertEquals(expectedArea, sumTriangleSignedAreas(combined, indices), 1e-2f)

        assertFalse(isPointInsideAnyTriangle(Point2D(5f, 8.5f), combined, indices))
        assertFalse(isPointInsideAnyTriangle(Point2D(5f, 3.5f), combined, indices))
    }

    @Test
    fun buildExtrudedGeometryProducesSymmetricZUnitNormalsAndValidIndices() {
        val outer = listOf(
            Point2D(0f, 0f),
            Point2D(40f, 0f),
            Point2D(40f, 60f),
            Point2D(0f, 60f),
        )
        val hole = listOf(
            Point2D(12f, 15f),
            Point2D(28f, 15f),
            Point2D(28f, 45f),
            Point2D(12f, 45f),
        )
        val depth = 0.04f
        val scale = 0.002f
        val geometry = buildExtrudedGeometry(
            polygons = listOf(PolygonWithHoles(outer = outer, holes = listOf(hole))),
            depthMeters = depth,
            scaleMeters = scale,
            centerXY = true,
            invertY = true,
        )

        assertTrue(geometry.positions.isNotEmpty())
        assertEquals(geometry.positions.size, geometry.normals.size)
        assertEquals(0, geometry.positions.size % 3)
        assertEquals(0, geometry.uvs.size % 2)
        assertEquals(geometry.positions.size / 3, geometry.uvs.size / 2)
        assertTrue(geometry.indices.isNotEmpty())
        assertEquals(0, geometry.indices.size % 3)

        assertEquals(40f * scale, geometry.widthMeters, 1e-5f)
        assertEquals(60f * scale, geometry.heightMeters, 1e-5f)
        assertEquals(depth, geometry.depthMeters, 1e-5f)

        val positionCount = geometry.positions.size / 3
        val halfDepth = depth * 0.5f
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY

        for (i in 0 until positionCount) {
            val px = geometry.positions[i * 3]
            val py = geometry.positions[i * 3 + 1]
            val pz = geometry.positions[i * 3 + 2]
            assertTrue(px.isFinite() && py.isFinite() && pz.isFinite())
            assertTrue("z=$pz must lie in [-$halfDepth, +$halfDepth]", pz >= -halfDepth - 1e-5f && pz <= halfDepth + 1e-5f)
            if (pz < minZ) minZ = pz
            if (pz > maxZ) maxZ = pz
            if (px < minX) minX = px
            if (px > maxX) maxX = px
            if (py < minY) minY = py
            if (py > maxY) maxY = py

            val nx = geometry.normals[i * 3]
            val ny = geometry.normals[i * 3 + 1]
            val nz = geometry.normals[i * 3 + 2]
            val len = sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
            assertEquals("Normal at vertex $i must be unit length", 1.0f, len, 1e-4f)
        }

        assertEquals(-halfDepth, minZ, 1e-5f)
        assertEquals(+halfDepth, maxZ, 1e-5f)
        assertEquals(0f, (minX + maxX) * 0.5f, 1e-5f)
        assertEquals(0f, (minY + maxY) * 0.5f, 1e-5f)

        for (idx in geometry.indices) {
            assertTrue("Index $idx out of bounds [0, $positionCount)", idx in 0 until positionCount)
        }

        // Verify every triangle's geometric face normal matches its vertex normals (outward CCW winding).
        for (k in geometry.indices.indices step 3) {
            val i0 = geometry.indices[k]
            val i1 = geometry.indices[k + 1]
            val i2 = geometry.indices[k + 2]
            val ax = geometry.positions[i0 * 3]
            val ay = geometry.positions[i0 * 3 + 1]
            val az = geometry.positions[i0 * 3 + 2]
            val bx = geometry.positions[i1 * 3]
            val by = geometry.positions[i1 * 3 + 1]
            val bz = geometry.positions[i1 * 3 + 2]
            val cx = geometry.positions[i2 * 3]
            val cy = geometry.positions[i2 * 3 + 1]
            val cz = geometry.positions[i2 * 3 + 2]

            val ux = bx - ax
            val uy = by - ay
            val uz = bz - az
            val vx = cx - ax
            val vy = cy - ay
            val vz = cz - az

            val crX = uy * vz - uz * vy
            val crY = uz * vx - ux * vz
            val crZ = ux * vy - uy * vx
            val dot = crX * geometry.normals[i0 * 3] +
                crY * geometry.normals[i0 * 3 + 1] +
                crZ * geometry.normals[i0 * 3 + 2]
            assertTrue("Triangle $k winding must face outward along vertex normal (dot=$dot)", dot > 0f)
        }
    }

    @Test
    fun malformedAndDuplicateContoursNeverThrowOrLoop() {
        val duplicateAndCollinear = listOf(
            Point2D(0f, 0f),
            Point2D(5f, 0f),
            Point2D(10f, 0f),
            Point2D(10f, 0f),
            Point2D(10f, 10f),
            Point2D(0f, 10f),
            Point2D(0f, 0f),
        )
        val indices = EarcutTriangulator.triangulate(PolygonWithHoles(duplicateAndCollinear))
        assertEquals(6, indices.size)
        assertAllIndicesInRange(indices, duplicateAndCollinear.size)

        val degenerate = EarcutTriangulator.triangulate(
            PolygonWithHoles(listOf(Point2D(0f, 0f), Point2D(1f, 0f), Point2D(2f, 0f))),
        )
        assertTrue(degenerate.isEmpty())

        val emptyExtrusion = buildExtrudedGeometry(emptyList())
        assertTrue(emptyExtrusion.positions.isEmpty())
        assertTrue(emptyExtrusion.indices.isEmpty())
    }

    @Test
    fun buildSplitExtrudedGeometrySeparatesCapsAndSideWallsWithMatchingBounds() {
        val outer = listOf(
            Point2D(0f, 0f),
            Point2D(30f, 0f),
            Point2D(30f, 50f),
            Point2D(0f, 50f),
        )
        val split = buildSplitExtrudedGeometry(
            polygons = listOf(PolygonWithHoles(outer = outer)),
            depthMeters = 0.020f,
            scaleMeters = 0.002f,
            centerXY = true,
            invertY = true,
        )

        assertEquals(60f * 0.001f, split.widthMeters, 1e-5f)
        assertEquals(100f * 0.001f, split.heightMeters, 1e-5f)
        assertEquals(0.020f, split.depthMeters, 1e-5f)

        assertTrue(split.caps.indices.isNotEmpty())
        assertTrue(split.sides.indices.isNotEmpty())

        val capCount = split.caps.positions.size / 3
        for (i in 0 until capCount) {
            val nx = split.caps.normals[i * 3]
            val ny = split.caps.normals[i * 3 + 1]
            val nz = split.caps.normals[i * 3 + 2]
            assertEquals(0f, nx, 1e-5f)
            assertEquals(0f, ny, 1e-5f)
            assertEquals(1f, abs(nz), 1e-5f)
        }

        val sideCount = split.sides.positions.size / 3
        for (i in 0 until sideCount) {
            val nx = split.sides.normals[i * 3]
            val ny = split.sides.normals[i * 3 + 1]
            val nz = split.sides.normals[i * 3 + 2]
            assertEquals(0f, nz, 1e-5f)
            val planarLen = sqrt((nx * nx + ny * ny).toDouble()).toFloat()
            assertEquals(1f, planarLen, 1e-4f)
        }
    }

    private fun assertAllIndicesInRange(indices: List<Int>, vertexCount: Int) {
        for (idx in indices) {
            assertTrue("Index $idx must be in [0, $vertexCount)", idx in 0 until vertexCount)
        }
    }

    private fun assertEveryTrianglePositiveArea(vertices: List<Point2D>, indices: List<Int>) {
        for (k in indices.indices step 3) {
            val a = vertices[indices[k]]
            val b = vertices[indices[k + 1]]
            val c = vertices[indices[k + 2]]
            val triArea = triangleArea2(a, b, c)
            assertTrue("Triangle ${k / 3} must have positive CCW area (got $triArea)", triArea > 1e-6f)
        }
    }

    private fun sumTriangleSignedAreas(vertices: List<Point2D>, indices: List<Int>): Float {
        var total = 0f
        for (k in indices.indices step 3) {
            val a = vertices[indices[k]]
            val b = vertices[indices[k + 1]]
            val c = vertices[indices[k + 2]]
            total += triangleArea2(a, b, c) * 0.5f
        }
        return total
    }

    private fun triangleArea2(a: Point2D, b: Point2D, c: Point2D): Float {
        return (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
    }

    private fun isPointInsideAnyTriangle(
        p: Point2D,
        vertices: List<Point2D>,
        indices: List<Int>,
    ): Boolean {
        for (k in indices.indices step 3) {
            val a = vertices[indices[k]]
            val b = vertices[indices[k + 1]]
            val c = vertices[indices[k + 2]]
            val c1 = triangleArea2(a, b, p)
            val c2 = triangleArea2(b, c, p)
            val c3 = triangleArea2(c, a, p)
            if (c1 >= -1e-5f && c2 >= -1e-5f && c3 >= -1e-5f) {
                return true
            }
        }
        return false
    }
}
