package com.echoloci.spatial.scene

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared fixed head-relative Dock & Top Status HUD pose calculator used across all 4 spatial
 * mini-games (Voice Defense, 1v1 Duel, Voice Cannon / Practice, Voice Agent) and Memory Palace.
 *
 * Rigidly locks the Dock at a constant horizontal distance and vertical offset below the HMD
 * (tracking head position + horizontal yaw only, ignoring head pitch so looking up never lifts
 * the Dock into the user's field of view).
 */
internal object SpatialGameDockPose {
    const val FORWARD_DIST_M = 0.30f
    const val HEAD_Y_OFFSET_M = -0.40f
    const val PITCH_DEG = -45f
    const val MIN_FLOOR_CLEARANCE_M = 0.25f
    const val TOAST_FORWARD_DIST_M = 1.10f
    const val TOP_HUD_FORWARD_DIST_M = 1.05f
    const val TOP_HUD_HEAD_Y_OFFSET_M = 0.24f
    const val TOP_HUD_PITCH_DEG = 8f

    val DEFAULT_POS = Vector3(0f, 1.55f + HEAD_Y_OFFSET_M, -FORWARD_DIST_M)
    val DEFAULT_ROT = EulerAngles(PITCH_DEG, 0f, 0f)

    fun compute(
        headPos: Vector3,
        rawForwardX: Float,
        rawForwardZ: Float,
        fallbackYawDeg: Float = 0f,
        floorY: Float = 0f,
    ): Pair<Vector3, EulerAngles> {
        val flatLen = sqrt(rawForwardX * rawForwardX + rawForwardZ * rawForwardZ)
        val fx: Float
        val fz: Float
        val yawDeg: Float
        if (flatLen >= 1e-3f) {
            fx = rawForwardX / flatLen
            fz = rawForwardZ / flatLen
            yawDeg = (atan2((-fx).toDouble(), (-fz).toDouble()) * 180.0 / PI).toFloat()
        } else {
            val yawRad = fallbackYawDeg.toDouble() * PI / 180.0
            fx = (-sin(yawRad)).toFloat()
            fz = (-cos(yawRad)).toFloat()
            yawDeg = fallbackYawDeg
        }
        val pos = Vector3(
            x = headPos.x + fx * FORWARD_DIST_M,
            y = (headPos.y + HEAD_Y_OFFSET_M).coerceAtLeast(floorY + MIN_FLOOR_CLEARANCE_M),
            z = headPos.z + fz * FORWARD_DIST_M,
        )
        return pos to EulerAngles(PITCH_DEG, yawDeg, 0f)
    }

    /**
     * Derives the upper-front Toast pose along the same horizontal yaw at [TOAST_FORWARD_DIST_M]
     * from the head, preventing the Toast from sitting too close when the Dock is placed near the user.
     */
    fun computeToastPoseFromDock(
        dockPos: Vector3,
        dockYawDeg: Float,
        headY: Float,
    ): Pair<Vector3, EulerAngles> {
        val yawRad = dockYawDeg.toDouble() * PI / 180.0
        val fx = (-sin(yawRad)).toFloat()
        val fz = (-cos(yawRad)).toFloat()
        val extraForward = TOAST_FORWARD_DIST_M - FORWARD_DIST_M
        return Vector3(
            x = dockPos.x + fx * extraForward,
            y = (headY + 0.14f).coerceIn(1.45f, 1.95f),
            z = dockPos.z + fz * extraForward,
        ) to EulerAngles(0f, dockYawDeg, 0f)
    }

    /**
     * Derives the fixed upper-front Status HUD pose (Score, Multiplier, HP, Mic) along the same
     * horizontal yaw at [TOP_HUD_FORWARD_DIST_M] forward and [TOP_HUD_HEAD_Y_OFFSET_M] above eye
     * level, keeping live combat telemetry glanceable without blocking center aim.
     */
    fun computeTopHudPoseFromDock(
        dockPos: Vector3,
        dockYawDeg: Float,
    ): Pair<Vector3, EulerAngles> {
        val yawRad = dockYawDeg.toDouble() * PI / 180.0
        val fx = (-sin(yawRad)).toFloat()
        val fz = (-cos(yawRad)).toFloat()
        val extraForward = TOP_HUD_FORWARD_DIST_M - FORWARD_DIST_M
        val headY = dockPos.y - HEAD_Y_OFFSET_M
        return Vector3(
            x = dockPos.x + fx * extraForward,
            y = headY + TOP_HUD_HEAD_Y_OFFSET_M,
            z = dockPos.z + fz * extraForward,
        ) to EulerAngles(TOP_HUD_PITCH_DEG, dockYawDeg, 0f)
    }

    /**
     * Derives the centered eye-level Settlement panel pose directly in front of the player
     * when a 1v1 Duel or Voice Agent match finishes.
     */
    fun computeCenterSettlementPoseFromDock(
        dockPos: Vector3,
        dockYawDeg: Float,
    ): Pair<Vector3, EulerAngles> {
        val yawRad = dockYawDeg.toDouble() * PI / 180.0
        val fx = (-sin(yawRad)).toFloat()
        val fz = (-cos(yawRad)).toFloat()
        val extraForward = TOP_HUD_FORWARD_DIST_M - FORWARD_DIST_M
        val headY = dockPos.y - HEAD_Y_OFFSET_M
        return Vector3(
            x = dockPos.x + fx * extraForward,
            y = (headY - 0.02f).coerceIn(1.05f, 1.95f),
            z = dockPos.z + fz * extraForward,
        ) to EulerAngles(0f, dockYawDeg, 0f)
    }
}
