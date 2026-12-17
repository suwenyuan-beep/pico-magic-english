package com.echoloci.spatial.scene

import kotlin.math.sqrt

/**
 * Pure-Kotlin 3D vector helper for JVM-testable Voice Cannon eye-gaze aiming math.
 */
data class AimVec3(
    val x: Float,
    val y: Float,
    val z: Float,
) {
    fun length(): Float = sqrt(x * x + y * y + z * z)

    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

    fun normalized(): AimVec3 {
        val len = length().coerceAtLeast(1e-5f)
        return AimVec3(x / len, y / len, z / len)
    }

    fun dot(other: AimVec3): Float = x * other.x + y * other.y + z * other.z

    fun distTo(other: AimVec3): Float {
        val dx = x - other.x
        val dy = y - other.y
        val dz = z - other.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}

/**
 * Pure-Kotlin ray resolution and mouth-to-gaze convergence helpers for Eye-Tracked Voice Cannon.
 */
object VoiceCannonAimMath {

    /**
     * Resolves the world-space gaze origin and unit direction from PICO `EyePose` + `HMDPose`.
     *
     * Supports both world/stage-space `EyePose` (where `eyePos` sits near `hmdPos`) and
     * head-local `EyePose` (where `eyePos` sits near origin), rejecting invalid/out-of-cone
     * tracking samples so callers fall back smoothly to head forward.
     */
    fun resolveGazeWorldRay(
        eyePos: AimVec3,
        eyeFwdWorld: AimVec3,
        hmdPos: AimVec3,
        hmdFwd: AimVec3,
        hmdRotatedEyePos: AimVec3,
        hmdRotatedEyeFwd: AimVec3,
    ): Pair<AimVec3, AimVec3>? {
        if (!eyePos.isFinite() || !eyeFwdWorld.isFinite() || !hmdPos.isFinite() || !hmdFwd.isFinite()) {
            return null
        }
        val hmdDir = if (hmdFwd.length() > 1e-4f) hmdFwd.normalized() else return null

        val candidateOrigin: AimVec3
        val candidateDirRaw: AimVec3
        if (eyePos.distTo(hmdPos) <= 0.35f && eyeFwdWorld.length() > 1e-4f) {
            candidateOrigin = eyePos
            candidateDirRaw = eyeFwdWorld
        } else if (eyePos.length() <= 0.20f &&
            hmdPos.length() > 0.30f &&
            hmdRotatedEyePos.isFinite() &&
            hmdRotatedEyeFwd.isFinite() &&
            hmdRotatedEyeFwd.length() > 1e-4f
        ) {
            candidateOrigin = AimVec3(
                x = hmdPos.x + hmdRotatedEyePos.x,
                y = hmdPos.y + hmdRotatedEyePos.y,
                z = hmdPos.z + hmdRotatedEyePos.z,
            )
            candidateDirRaw = hmdRotatedEyeFwd
        } else if (eyeFwdWorld.length() > 1e-4f) {
            candidateOrigin = hmdPos
            candidateDirRaw = eyeFwdWorld
        } else {
            return null
        }

        if (candidateDirRaw.length() <= 1e-4f) return null
        val resolvedDir = candidateDirRaw.normalized()
        // Reject erratic readings outside ~72.5 deg of head forward
        if (resolvedDir.dot(hmdDir) < 0.30f) return null
        return candidateOrigin to resolvedDir
    }

    /**
     * Aims a projectile launched from [mouthPos] so its trajectory converges onto the point
     * the user's eyes are looking at along [gazeOrigin] + [gazeDir] * [convergenceDistM].
     */
    fun computeConvergedLaunchDir(
        mouthPos: AimVec3,
        gazeOrigin: AimVec3,
        gazeDir: AimVec3,
        convergenceDistM: Float = 1.85f,
    ): AimVec3 {
        val dir = gazeDir.normalized()
        val dist = convergenceDistM.coerceAtLeast(0.5f)
        val aimPoint = AimVec3(
            x = gazeOrigin.x + dir.x * dist,
            y = gazeOrigin.y + dir.y * dist,
            z = gazeOrigin.z + dir.z * dist,
        )
        val delta = AimVec3(
            x = aimPoint.x - mouthPos.x,
            y = aimPoint.y - mouthPos.y,
            z = aimPoint.z - mouthPos.z,
        )
        return if (delta.length() > 1e-4f) delta.normalized() else dir
    }
}
