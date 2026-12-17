package com.echoloci.spatial.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying that the 3D book selector keeps horizontal positions fixed across
 * selection changes while elevating, advancing slightly, and scaling up only the active book.
 */
class BookSelectorLayoutTest {

    @Test
    fun threeBooks_keepFixedHorizontalSlotsAndElevateFocusedBookOnly() {
        val books = listOf("en_cet4", "en_cet6", "en_kaoyan")

        for (focusIndex in books.indices) {
            val targets = SpatialSceneController.computeSelectorSlotTargets(books, books[focusIndex])
            assertEquals(3, targets.size)

            // Fixed horizontal x and yaw positions never swap
            assertEquals(-0.39f, targets[0].x, 1e-4f)
            assertEquals(16f, targets[0].yaw, 1e-4f)
            assertEquals(0f, targets[1].x, 1e-4f)
            assertEquals(0f, targets[1].yaw, 1e-4f)
            assertEquals(0.39f, targets[2].x, 1e-4f)
            assertEquals(-16f, targets[2].yaw, 1e-4f)

            for (i in targets.indices) {
                if (i == focusIndex) {
                    assertEquals(1.395f, targets[i].y, 1e-4f)
                    assertEquals(-1.175f, targets[i].z, 1e-4f)
                    assertEquals(1.02f, targets[i].scale, 1e-4f)
                } else {
                    assertEquals(1.32f, targets[i].y, 1e-4f)
                    assertEquals(-1.205f, targets[i].z, 1e-4f)
                    assertEquals(0.85f, targets[i].scale, 1e-4f)
                }
            }
        }
    }

    @Test
    fun twoBooksSingleBookAndUnknownFocusFallback_preserveFixedOrder() {
        val twoBooks = listOf("en_cet4", "en_cet6")
        val twoTargetsFocusedSecond = SpatialSceneController.computeSelectorSlotTargets(twoBooks, "en_cet6")
        assertEquals(2, twoTargetsFocusedSecond.size)
        assertEquals(-0.24f, twoTargetsFocusedSecond[0].x, 1e-4f)
        assertEquals(10f, twoTargetsFocusedSecond[0].yaw, 1e-4f)
        assertEquals(0.85f, twoTargetsFocusedSecond[0].scale, 1e-4f)
        assertEquals(0.24f, twoTargetsFocusedSecond[1].x, 1e-4f)
        assertEquals(-10f, twoTargetsFocusedSecond[1].yaw, 1e-4f)
        assertEquals(1.02f, twoTargetsFocusedSecond[1].scale, 1e-4f)

        val fallbackTargets = SpatialSceneController.computeSelectorSlotTargets(twoBooks, "non_existent")
        assertEquals(1.02f, fallbackTargets[0].scale, 1e-4f)
        assertEquals(0.85f, fallbackTargets[1].scale, 1e-4f)

        val singleTargets = SpatialSceneController.computeSelectorSlotTargets(listOf("en_cet4"), "en_cet4")
        assertEquals(1, singleTargets.size)
        assertEquals(0f, singleTargets[0].x, 1e-4f)
        assertEquals(1.395f, singleTargets[0].y, 1e-4f)
        assertEquals(1.02f, singleTargets[0].scale, 1e-4f)

        assertTrue(SpatialSceneController.computeSelectorSlotTargets(emptyList(), "any").isEmpty())
    }
}
