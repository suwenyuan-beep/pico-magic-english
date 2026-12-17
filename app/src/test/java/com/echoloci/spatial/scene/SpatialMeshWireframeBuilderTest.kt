package com.echoloci.spatial.scene

import com.pico.spatial.sense.base.SemanticLabelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialMeshWireframeBuilderTest {

    @Test
    fun classifySemanticLabelMapsKnownCategoriesAndReturnsNullForUnknown() {
        assertEquals(
            SpatialMeshSemanticBucket.WALL,
            SpatialMeshWireframeBuilder.classifySemanticLabel(SemanticLabelType.WALL),
        )
        assertEquals(
            SpatialMeshSemanticBucket.FLOOR,
            SpatialMeshWireframeBuilder.classifySemanticLabel(SemanticLabelType.FLOOR),
        )
        assertEquals(
            SpatialMeshSemanticBucket.CEILING,
            SpatialMeshWireframeBuilder.classifySemanticLabel(SemanticLabelType.CEILING),
        )
        assertEquals(
            SpatialMeshSemanticBucket.FURNITURE,
            SpatialMeshWireframeBuilder.classifySemanticLabel(SemanticLabelType.TABLE),
        )
        assertEquals(
            SpatialMeshSemanticBucket.PORTAL,
            SpatialMeshWireframeBuilder.classifySemanticLabel(SemanticLabelType.DOOR),
        )
        assertEquals(
            SpatialMeshSemanticBucket.OBJECT,
            SpatialMeshWireframeBuilder.classifySemanticLabel(SemanticLabelType.SCREEN),
        )
        assertNull(
            SpatialMeshWireframeBuilder.classifySemanticLabel(SemanticLabelType.UNKNOWN),
        )
    }

    @Test
    fun buildSemanticBucketsSplitsPerTriangleSemanticsAndGeneratesWorldSquareUvs() {
        val verts = listOf(
            // Triangle 0: floor triangle in XZ plane (0..1m)
            AimVec3(0f, 0f, 0f),
            AimVec3(0f, 0f, 1f),
            AimVec3(1f, 0f, 0f),
            // Triangle 1: Z-facing wall triangle in XY plane (0..1m x 0..2m)
            AimVec3(0f, 0f, 0f),
            AimVec3(1f, 0f, 0f),
            AimVec3(0f, 2f, 0f),
        )
        val indices = listOf(0, 1, 2, 3, 4, 5)
        val semantics = listOf(SemanticLabelType.FLOOR, SemanticLabelType.WALL)

        val buckets = SpatialMeshWireframeBuilder.buildSemanticBuckets(
            localVerts = verts,
            indices = indices,
            semanticLabels = semantics,
            headY = 1.6f,
            gridCellMeters = 0.20f,
            minSubBucketTriangles = 0,
        )

        assertEquals(2, buckets.size)
        val floor = buckets[SpatialMeshSemanticBucket.FLOOR]
        val wall = buckets[SpatialMeshSemanticBucket.WALL]
        assertNotNull(floor)
        assertNotNull(wall)
        assertEquals(3, floor!!.positions.size)
        assertEquals(3, floor.uvs.size)
        assertEquals(listOf(0, 1, 2), floor.indices)
        // Floor projects (x, z) / 0.20 -> (1m, 0m) becomes (5.0, 0.0)
        assertEquals(5.0f, floor.uvs[2].u, 1e-4f)
        assertEquals(0.0f, floor.uvs[2].v, 1e-4f)

        // Wall projects (x, y) / 0.20 -> (0m, 2m) becomes (0.0, 10.0)
        assertEquals(3, wall!!.uvs.size)
        assertEquals(0.0f, wall.uvs[2].u, 1e-4f)
        assertEquals(10.0f, wall.uvs[2].v, 1e-4f)
    }

    @Test
    fun buildSemanticBucketsMergesTinySubBucketsIntoDominantBucket() {
        val verts = ArrayList<AimVec3>()
        val indices = ArrayList<Int>()
        val semantics = ArrayList<SemanticLabelType>()

        // 10 wall triangles (dominant)
        for (i in 0 until 10) {
            val base = verts.size
            val x = i * 0.5f
            verts.add(AimVec3(x, 0f, 0f))
            verts.add(AimVec3(x + 0.4f, 0f, 0f))
            verts.add(AimVec3(x, 1f, 0f))
            indices.add(base)
            indices.add(base + 1)
            indices.add(base + 2)
            semantics.add(SemanticLabelType.WALL)
        }
        // 2 stray door triangles (< MIN_SUB_BUCKET_TRIANGLES)
        for (i in 0 until 2) {
            val base = verts.size
            val x = i * 0.5f
            verts.add(AimVec3(x, 1f, 0f))
            verts.add(AimVec3(x + 0.4f, 1f, 0f))
            verts.add(AimVec3(x, 2f, 0f))
            indices.add(base)
            indices.add(base + 1)
            indices.add(base + 2)
            semantics.add(SemanticLabelType.DOOR)
        }

        val buckets = SpatialMeshWireframeBuilder.buildSemanticBuckets(
            localVerts = verts,
            indices = indices,
            semanticLabels = semantics,
            headY = 1.6f,
        )

        assertEquals(1, buckets.size)
        val wall = buckets[SpatialMeshSemanticBucket.WALL]
        assertNotNull(wall)
        assertEquals(12 * 3, wall!!.indices.size)
    }

    @Test
    fun buildSemanticBucketsFallsBackToGeometryWhenSemanticsEmptyOrUnknown() {
        val verts = listOf(
            // Upward-facing low triangle -> FLOOR (normal +Y, y=0.0, headY=1.6)
            AimVec3(0f, 0f, 0f),
            AimVec3(0f, 0f, 1f),
            AimVec3(1f, 0f, 0f),
            // Upward-facing waist-height triangle -> FURNITURE (normal +Y, y=0.95, headY=1.6)
            AimVec3(0f, 0.95f, 0f),
            AimVec3(0f, 0.95f, 1f),
            AimVec3(1f, 0.95f, 0f),
            // Downward-facing high triangle -> CEILING (normal -Y, y=2.6, headY=1.6)
            AimVec3(0f, 2.6f, 0f),
            AimVec3(1f, 2.6f, 0f),
            AimVec3(0f, 2.6f, 1f),
            // Vertical triangle -> WALL (normal +Z)
            AimVec3(0f, 0f, 0f),
            AimVec3(1f, 0f, 0f),
            AimVec3(0f, 2f, 0f),
        )
        val indices = listOf(
            0, 1, 2,
            3, 4, 5,
            6, 7, 8,
            9, 10, 11,
        )

        val buckets = SpatialMeshWireframeBuilder.buildSemanticBuckets(
            localVerts = verts,
            indices = indices,
            semanticLabels = emptyList(),
            headY = 1.6f,
            minSubBucketTriangles = 0,
        )

        assertTrue(SpatialMeshSemanticBucket.FLOOR in buckets)
        assertTrue(SpatialMeshSemanticBucket.FURNITURE in buckets)
        assertTrue(SpatialMeshSemanticBucket.CEILING in buckets)
        assertTrue(SpatialMeshSemanticBucket.WALL in buckets)
    }

    @Test
    fun buildSemanticBucketsFiltersOutOfBoundsAndDegenerateTriangles() {
        val verts = listOf(
            AimVec3(0f, 0f, 0f),
            AimVec3(1f, 0f, 0f),
            AimVec3(0f, 1f, 0f),
            // Tiny sliver vertices (< MIN_DOUBLE_AREA_M2)
            AimVec3(0f, 0f, 0f),
            AimVec3(0.01f, 0f, 0f),
            AimVec3(0f, 0.01f, 0f),
        )
        val indices = listOf(
            0, 0, 1,   // degenerate repeated vertex
            0, 1, 99,  // out-of-bounds index
            -1, 1, 2,  // negative index
            3, 4, 5,   // tiny noisy sliver
            0, 1, 2,   // valid wall triangle
        )

        val buckets = SpatialMeshWireframeBuilder.buildSemanticBuckets(
            localVerts = verts,
            indices = indices,
            semanticLabels = listOf(SemanticLabelType.WALL),
            headY = 1.6f,
        )

        assertEquals(1, buckets.size)
        val wall = buckets[SpatialMeshSemanticBucket.WALL]
        assertNotNull(wall)
        assertEquals(3, wall!!.indices.size)
    }
}
