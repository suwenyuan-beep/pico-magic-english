package com.echoloci.spatial.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class CurvedPageMeshBuilderTest {

    @Test
    fun `arc length is strictly conserved across full page turn progress`() {
        val targetWidth = 0.41f
        val height = 0.50f
        val progresses = listOf(0.0f, 0.25f, 0.5f, 0.75f, 1.0f)

        for (p in progresses) {
            val sheet = CurvedPageMeshBuilder.buildCurvedPageGeometry(
                paperWidthM = targetWidth,
                paperHeightM = height,
                cradleAngleDeg = 6f,
                progress = p,
                cols = 14,
                rows = 8,
            )

            // Check horizontal strip geodesic length at bottom, middle, and top rows
            for (r in listOf(0, 4, 8)) {
                var arcLen = 0.0
                for (c in 0 until 14) {
                    val i0 = (r * 15 + c) * 3
                    val i1 = (r * 15 + c + 1) * 3
                    val dx = (sheet.front.positions[i1] - sheet.front.positions[i0]).toDouble()
                    val dy = (sheet.front.positions[i1 + 1] - sheet.front.positions[i0 + 1]).toDouble()
                    val dz = (sheet.front.positions[i1 + 2] - sheet.front.positions[i0 + 2]).toDouble()
                    arcLen += hypot(hypot(dx, dy), dz)
                }
                assertEquals(
                    "Arc length must stay equal to paperWidthM at p=$p row=$r",
                    targetWidth.toDouble(),
                    arcLen,
                    0.0005,
                )
            }
        }
    }

    @Test
    fun `back sheet UVs read left to right and normals remain unit length`() {
        val sheet = CurvedPageMeshBuilder.buildCurvedPageGeometry(
            paperWidthM = 0.40f,
            paperHeightM = 0.48f,
            progress = 1.0f,
            topV = 0f,
            cols = 14,
            rows = 8,
        )

        // When landed on the left (p=1), outer left edge (col=14) has smallest X -> must map to back u=0
        val row = 4
        val idxSpine = row * 15 + 0
        val idxOuter = row * 15 + 14
        assertTrue(sheet.back.positions[idxOuter * 3] < sheet.back.positions[idxSpine * 3])
        assertEquals(0f, sheet.back.uvs[idxOuter * 2], 1e-4f)
        assertEquals(1f, sheet.back.uvs[idxSpine * 2], 1e-4f)

        // Back normals point toward +Z when p = 1.0
        assertTrue(sheet.back.normals[idxSpine * 3 + 2] > 0.9f)
        assertTrue(sheet.front.normals[idxSpine * 3 + 2] < -0.9f)

        val vertexCount = sheet.front.normals.size / 3
        for (i in 0 until vertexCount) {
            val nx = sheet.front.normals[i * 3]
            val ny = sheet.front.normals[i * 3 + 1]
            val nz = sheet.front.normals[i * 3 + 2]
            val mag = hypot(hypot(nx.toDouble(), ny.toDouble()), nz.toDouble())
            assertTrue("Normal must be unit length, was $mag", abs(mag - 1.0) < 0.01)
        }
    }
}
