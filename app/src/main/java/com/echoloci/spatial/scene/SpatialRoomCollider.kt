package com.echoloci.spatial.scene

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class RoomSurfaceKind {
    FLOOR,
    CEILING,
    WALL,
    FURNITURE,
    MESH,
}

data class RoomSurfacePatch(
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val nx: Float,
    val ny: Float,
    val nz: Float,
    val ux: Float,
    val uy: Float,
    val uz: Float,
    val vx: Float,
    val vy: Float,
    val vz: Float,
    val halfU: Float,
    val halfV: Float,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val minZ: Float,
    val maxZ: Float,
    val kind: RoomSurfaceKind,
) {
    companion object {
        fun fromBasis(
            center: AimVec3,
            normal: AimVec3,
            uAxis: AimVec3,
            vAxis: AimVec3,
            halfU: Float,
            halfV: Float,
            kind: RoomSurfaceKind,
        ): RoomSurfacePatch {
            val n = normal.normalized()
            val u = uAxis.normalized()
            val v = vAxis.normalized()
            val hu = halfU.coerceAtLeast(0.08f)
            val hv = halfV.coerceAtLeast(0.08f)
            val extX = abs(u.x) * hu + abs(v.x) * hv + 0.08f
            val extY = abs(u.y) * hu + abs(v.y) * hv + 0.08f
            val extZ = abs(u.z) * hu + abs(v.z) * hv + 0.08f
            return RoomSurfacePatch(
                cx = center.x,
                cy = center.y,
                cz = center.z,
                nx = n.x,
                ny = n.y,
                nz = n.z,
                ux = u.x,
                uy = u.y,
                uz = u.z,
                vx = v.x,
                vy = v.y,
                vz = v.z,
                halfU = hu,
                halfV = hv,
                minX = center.x - extX,
                maxX = center.x + extX,
                minY = center.y - extY,
                maxY = center.y + extY,
                minZ = center.z - extZ,
                maxZ = center.z + extZ,
                kind = kind,
            )
        }
    }
}

data class RoomMeshTriangle(
    val v0: AimVec3,
    val v1: AimVec3,
    val v2: AimVec3,
    val normal: AimVec3,
)

data class RoomMeshChunk(
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val minZ: Float,
    val maxZ: Float,
    val triangles: List<RoomMeshTriangle>,
) {
    companion object {
        fun fromTriangles(triangles: List<RoomMeshTriangle>): RoomMeshChunk {
            if (triangles.isEmpty()) {
                return RoomMeshChunk(0f, 0f, 0f, 0f, 0f, 0f, emptyList())
            }
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            for (t in triangles) {
                minX = min(minX, min(t.v0.x, min(t.v1.x, t.v2.x)))
                maxX = max(maxX, max(t.v0.x, max(t.v1.x, t.v2.x)))
                minY = min(minY, min(t.v0.y, min(t.v1.y, t.v2.y)))
                maxY = max(maxY, max(t.v0.y, max(t.v1.y, t.v2.y)))
                minZ = min(minZ, min(t.v0.z, min(t.v1.z, t.v2.z)))
                maxZ = max(maxZ, max(t.v0.z, max(t.v1.z, t.v2.z)))
            }
            return RoomMeshChunk(
                minX = minX - 0.04f,
                maxX = maxX + 0.04f,
                minY = minY - 0.04f,
                maxY = maxY + 0.04f,
                minZ = minZ - 0.04f,
                maxZ = maxZ + 0.04f,
                triangles = triangles,
            )
        }
    }
}

data class RoomCollisionHit(
    val newPos: AimVec3,
    val newVel: AimVec3,
    val normal: AimVec3,
    val contactPos: AimVec3,
    val impactSpeed: Float,
    val surfaceKind: RoomSurfaceKind,
)

/**
 * Spatial collision solver against live PICO PlaneAnchors and MeshAnchors in rootEntity local space.
 */
class SpatialRoomCollider(
    val patches: List<RoomSurfacePatch>,
    val meshChunks: List<RoomMeshChunk>,
) {
    val surfaceCount: Int get() = patches.size
    val meshChunkCount: Int get() = meshChunks.size
    val meshTriangleCount: Int = meshChunks.sumOf { it.triangles.size }

    fun resolveBounce(
        pos: AimVec3,
        vel: AimVec3,
        radius: Float,
        restitution: Float,
    ): RoomCollisionHit? {
        if (patches.isEmpty() && meshChunks.isEmpty()) return null
        val r = radius.coerceIn(0.03f, 0.45f)
        var px = pos.x
        var py = pos.y
        var pz = pos.z
        var vx = vel.x
        var vy = vel.y
        var vz = vel.z

        var anyHit = false
        var bestImpact = -1f
        var bestNormal = AimVec3(0f, 1f, 0f)
        var bestContact = pos
        var bestKind = RoomSurfaceKind.WALL

        repeat(2) {
            var passHit = false
            for (patch in patches) {
                if (px + r < patch.minX || px - r > patch.maxX ||
                    py + r < patch.minY || py - r > patch.maxY ||
                    pz + r < patch.minZ || pz - r > patch.maxZ
                ) {
                    continue
                }
                val rx = px - patch.cx
                val ry = py - patch.cy
                val rz = pz - patch.cz
                val du = rx * patch.ux + ry * patch.uy + rz * patch.uz
                val dv = rx * patch.vx + ry * patch.vy + rz * patch.vz
                if (abs(du) > patch.halfU + r * 0.65f || abs(dv) > patch.halfV + r * 0.65f) {
                    continue
                }
                val dn = rx * patch.nx + ry * patch.ny + rz * patch.nz
                if (abs(dn) >= r) continue

                val vnRaw = vx * patch.nx + vy * patch.ny + vz * patch.nz
                val side = when {
                    abs(dn) >= 1e-4f -> if (dn > 0f) 1f else -1f
                    abs(vnRaw) >= 1e-4f -> if (vnRaw < 0f) 1f else -1f
                    else -> 1f
                }
                val enx = patch.nx * side
                val eny = patch.ny * side
                val enz = patch.nz * side
                val push = (r + 0.004f) - (dn * side)
                if (push > 0f) {
                    px += enx * push
                    py += eny * push
                    pz += enz * push
                }

                val vn = vx * enx + vy * eny + vz * enz
                val impact = if (vn < 0f) {
                    val j = -(1f + restitution) * vn
                    vx += j * enx
                    vy += j * eny
                    vz += j * enz
                    -vn
                } else {
                    0f
                }
                passHit = true
                anyHit = true
                if (impact > bestImpact) {
                    bestImpact = impact
                    bestNormal = AimVec3(enx, eny, enz)
                    bestContact = AimVec3(px - enx * r, py - eny * r, pz - enz * r)
                    bestKind = patch.kind
                }
            }

            val rSq = r * r
            for (chunk in meshChunks) {
                if (px + r < chunk.minX || px - r > chunk.maxX ||
                    py + r < chunk.minY || py - r > chunk.maxY ||
                    pz + r < chunk.minZ || pz - r > chunk.maxZ
                ) {
                    continue
                }
                for (tri in chunk.triangles) {
                    val closest = closestPointOnTriangle(px, py, pz, tri.v0, tri.v1, tri.v2)
                    val dx = px - closest.x
                    val dy = py - closest.y
                    val dz = pz - closest.z
                    val distSq = dx * dx + dy * dy + dz * dz
                    if (distSq >= rSq) continue

                    var enx: Float
                    var eny: Float
                    var enz: Float
                    val dist = sqrt(distSq)
                    if (dist >= 1e-4f) {
                        enx = dx / dist
                        eny = dy / dist
                        enz = dz / dist
                    } else {
                        val vnTri = vx * tri.normal.x + vy * tri.normal.y + vz * tri.normal.z
                        val side = if (vnTri <= 0f) 1f else -1f
                        enx = tri.normal.x * side
                        eny = tri.normal.y * side
                        enz = tri.normal.z * side
                    }
                    val push = (r + 0.004f) - dist
                    if (push > 0f) {
                        px += enx * push
                        py += eny * push
                        pz += enz * push
                    }

                    val vn = vx * enx + vy * eny + vz * enz
                    val impact = if (vn < 0f) {
                        val j = -(1f + restitution) * vn
                        vx += j * enx
                        vy += j * eny
                        vz += j * enz
                        -vn
                    } else {
                        0f
                    }
                    passHit = true
                    anyHit = true
                    if (impact > bestImpact) {
                        bestImpact = impact
                        bestNormal = AimVec3(enx, eny, enz)
                        bestContact = closest
                        bestKind = RoomSurfaceKind.MESH
                    }
                }
            }
            if (!passHit) return@repeat
        }

        return if (anyHit) {
            RoomCollisionHit(
                newPos = AimVec3(px, py, pz),
                newVel = AimVec3(vx, vy, vz),
                normal = bestNormal,
                contactPos = bestContact,
                impactSpeed = bestImpact.coerceAtLeast(0f),
                surfaceKind = bestKind,
            )
        } else {
            null
        }
    }

    private fun closestPointOnTriangle(
        px: Float,
        py: Float,
        pz: Float,
        a: AimVec3,
        b: AimVec3,
        c: AimVec3,
    ): AimVec3 {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val abz = b.z - a.z
        val acx = c.x - a.x
        val acy = c.y - a.y
        val acz = c.z - a.z
        val apx = px - a.x
        val apy = py - a.y
        val apz = pz - a.z

        val d1 = abx * apx + aby * apy + abz * apz
        val d2 = acx * apx + acy * apy + acz * apz
        if (d1 <= 0f && d2 <= 0f) return a

        val bpx = px - b.x
        val bpy = py - b.y
        val bpz = pz - b.z
        val d3 = abx * bpx + aby * bpy + abz * bpz
        val d4 = acx * bpx + acy * bpy + acz * bpz
        if (d3 >= 0f && d4 <= d3) return b

        val vc = d1 * d4 - d3 * d2
        if (vc <= 0f && d1 >= 0f && d3 <= 0f) {
            val denom = (d1 - d3).coerceAtLeast(1e-6f)
            val v = d1 / denom
            return AimVec3(a.x + v * abx, a.y + v * aby, a.z + v * abz)
        }

        val cpx = px - c.x
        val cpy = py - c.y
        val cpz = pz - c.z
        val d5 = abx * cpx + aby * cpy + abz * cpz
        val d6 = acx * cpx + acy * cpy + acz * cpz
        if (d6 >= 0f && d5 <= d6) return c

        val vb = d5 * d2 - d1 * d6
        if (vb <= 0f && d2 >= 0f && d6 <= 0f) {
            val denom = (d2 - d6).coerceAtLeast(1e-6f)
            val w = d2 / denom
            return AimVec3(a.x + w * acx, a.y + w * acy, a.z + w * acz)
        }

        val va = d3 * d6 - d5 * d4
        if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) {
            val denom = ((d4 - d3) + (d5 - d6)).coerceAtLeast(1e-6f)
            val w = (d4 - d3) / denom
            return AimVec3(b.x + w * (c.x - b.x), b.y + w * (c.y - b.y), b.z + w * (c.z - b.z))
        }

        val denom = (va + vb + vc).coerceAtLeast(1e-6f)
        val v = vb / denom
        val w = vc / denom
        return AimVec3(
            x = a.x + abx * v + acx * w,
            y = a.y + aby * v + acy * w,
            z = a.z + abz * v + acz * w,
        )
    }
}

/**
 * Classifies tracked hand joint poses into Fist Gather, Index-Point Directional Fire, or Open-Palm Blast.
 */
object HandGravityGestureMath {

    enum class HandPoseAction {
        NONE,
        FIST,
        POINT_FIRE,
        OPEN_BLAST,
    }

    enum class AgentHandCombatMode {
        IDLE,
        KAMEHAMEHA,
        RIGHT_GRAVITY_FIST,
        RIGHT_GRAVITY_BLAST,
        RIGHT_CARD_PALM,
        FINGER_GUN,
    }

    data class FingerGunAim(
        val isRightHand: Boolean,
        val origin: AimVec3,
        val dir: AimVec3,
    )

    data class AgentDualHandEvaluation(
        val mode: AgentHandCombatMode,
        val guns: List<FingerGunAim> = emptyList(),
        val rightCardPalmActive: Boolean = false,
        val rightGravityFistActive: Boolean = false,
        val rightGravityBlastActive: Boolean = false,
        val rightPalmOrigin: AimVec3? = null,
        val rightPalmDir: AimVec3? = null,
        val kamehamehaOrigin: AimVec3? = null,
        val kamehamehaDir: AimVec3? = null,
    )

    data class HandJointSample(
        val palm: AimVec3,
        val palmNormal: AimVec3? = null,
        val indexProximal: AimVec3? = null,
        val indexTip: AimVec3? = null,
        val middleTip: AimVec3? = null,
        val ringTip: AimVec3? = null,
        val littleTip: AimVec3? = null,
        val thumbTip: AimVec3? = null,
    )

    data class HandGestureResult(
        val action: HandPoseAction,
        val pointDir: AimVec3? = null,
        val pointOrigin: AimVec3? = null,
    )

    fun classify(
        sample: HandJointSample,
        isGathering: Boolean,
    ): HandGestureResult {
        val idxTip = sample.indexTip ?: return HandGestureResult(HandPoseAction.NONE)
        val midTip = sample.middleTip ?: return HandGestureResult(HandPoseAction.NONE)
        val rngTip = sample.ringTip ?: return HandGestureResult(HandPoseAction.NONE)

        val idxDist = dist(sample.palm, idxTip)
        val midDist = dist(sample.palm, midTip)
        val rngDist = dist(sample.palm, rngTip)
        val litDist = sample.littleTip?.let { dist(sample.palm, it) }
        val avg3 = (idxDist + midDist + rngDist) / 3f

        val isFist = (idxDist < 0.068f && midDist < 0.068f && rngDist < 0.068f &&
            (litDist == null || litDist < 0.072f)) ||
            (avg3 < 0.062f && maxOf(idxDist, maxOf(midDist, rngDist)) < 0.078f)
        if (isFist) {
            return HandGestureResult(HandPoseAction.FIST)
        }

        if (isGathering) {
            val maxCurled = maxOf(midDist, rngDist)
            val littleCurled = litDist == null || litDist < 0.076f
            if (idxDist >= 0.082f &&
                midDist < 0.074f &&
                rngDist < 0.074f &&
                littleCurled &&
                (idxDist - maxCurled) >= 0.020f
            ) {
                val base = sample.indexProximal ?: sample.palm
                val rawDir = AimVec3(idxTip.x - base.x, idxTip.y - base.y, idxTip.z - base.z)
                if (rawDir.length() > 0.015f) {
                    return HandGestureResult(
                        action = HandPoseAction.POINT_FIRE,
                        pointDir = rawDir.normalized(),
                        pointOrigin = idxTip,
                    )
                }
            }

            val isOpen = (midDist > 0.080f && rngDist > 0.078f) ||
                (avg3 > 0.088f && (midDist > 0.076f || rngDist > 0.076f))
            if (isOpen) {
                return HandGestureResult(HandPoseAction.OPEN_BLAST)
            }
        }

        return HandGestureResult(HandPoseAction.NONE)
    }

    /**
     * Strict 4-tier priority evaluator for Agent mode dual-hand spellcasting.
     * Works regardless of where the hands are in 3D space (no front/chest zone restriction).
     * 1. Both palms close together -> KAMEHAMEHA (phrase ultimate).
     * 2. Right-hand fist -> RIGHT_GRAVITY_FIST (or RIGHT_GRAVITY_BLAST when opening after gather);
     *    left finger-gun is disabled while right hand is in gravity mode.
     * 3. Right-hand open palm -> RIGHT_CARD_PALM (word-card heavy cannon);
     *    left finger-gun is disabled while right hand is in card-palm mode.
     * 4. Finger-gun on left, right, or both hands -> FINGER_GUN strictly along each index direction.
     */
    fun evaluateAgentHands(
        left: HandJointSample?,
        right: HandJointSample?,
        headPos: AimVec3,
        headForward: AimVec3,
        isRightGathering: Boolean,
    ): AgentDualHandEvaluation {
        val fwd = headForward.normalized()

        // Priority 1: Both palms close together anywhere -> Kamehameha
        if (left != null && right != null) {
            val palmGap = dist(left.palm, right.palm)
            if (palmGap <= 0.24f && !isFistPose(left) && !isFistPose(right)) {
                val mid = AimVec3(
                    x = (left.palm.x + right.palm.x) * 0.5f,
                    y = (left.palm.y + right.palm.y) * 0.5f,
                    z = (left.palm.z + right.palm.z) * 0.5f,
                )
                val lDir = computeAdjustedPalmAimDir(left)
                val rDir = computeAdjustedPalmAimDir(right)
                val combinedDir = when {
                    lDir != null && rDir != null -> AimVec3(
                        lDir.x + rDir.x,
                        lDir.y + rDir.y,
                        lDir.z + rDir.z,
                    ).takeIf { it.length() > 0.05f }?.normalized() ?: fwd
                    rDir != null -> rDir
                    lDir != null -> lDir
                    else -> fwd
                }
                return AgentDualHandEvaluation(
                    mode = AgentHandCombatMode.KAMEHAMEHA,
                    kamehamehaOrigin = mid,
                    kamehamehaDir = combinedDir,
                )
            }
        }

        // Independent per-hand evaluation: right-hand gestures NEVER require left hand to be
        // present or idle, and left-hand finger-gun NEVER blocks right-hand palm/gravity.
        val rightFist = right != null && isFistPose(right)
        val rightBlast = right != null && !rightFist && isRightGathering && isOpenPalmPose(right)
        val rightGun = if (right != null && !rightFist && !rightBlast) {
            detectFingerGun(right, isRightHand = true)
        } else {
            null
        }
        val rightCardPalm = right != null && !rightFist && !rightBlast && rightGun == null && isOpenPalmPose(right)
        // Left hand only acts as a finger-gun when the right hand is also in finger-gun pose;
        // right open-palm (word-card cannon) or gravity fist/blast disables the left finger-gun.
        val leftGun = if (rightGun != null && !rightFist && !rightBlast && !rightCardPalm) {
            left?.let { detectFingerGun(it, isRightHand = false) }
        } else {
            null
        }

        val guns = ArrayList<FingerGunAim>(2)
        if (rightGun != null) guns.add(rightGun)
        if (leftGun != null) guns.add(leftGun)

        val primaryMode = when {
            rightFist -> AgentHandCombatMode.RIGHT_GRAVITY_FIST
            rightBlast -> AgentHandCombatMode.RIGHT_GRAVITY_BLAST
            rightCardPalm -> AgentHandCombatMode.RIGHT_CARD_PALM
            guns.isNotEmpty() -> AgentHandCombatMode.FINGER_GUN
            else -> AgentHandCombatMode.IDLE
        }

        return AgentDualHandEvaluation(
            mode = primaryMode,
            guns = guns,
            rightCardPalmActive = rightCardPalm,
            rightGravityFistActive = rightFist,
            rightGravityBlastActive = rightBlast,
            rightPalmOrigin = right?.palm,
            rightPalmDir = right?.let { computeAdjustedPalmAimDir(it) } ?: fwd,
        )
    }

    /**
     * Computes the palm launch direction by tilting the outward palm normal [tiltTowardFingerDeg]
     * degrees toward the hand's finger direction (orthogonalized in the palm plane). Shared by
     * both single-hand open-palm word blasts and dual-palm Kamehameha so aim matches 100%.
     */
    fun computeAdjustedPalmAimDir(
        sample: HandJointSample,
        tiltTowardFingerDeg: Float = 10f,
    ): AimVec3? {
        val rawNorm = sample.palmNormal ?: return null
        if (rawNorm.length() <= 0.01f) return null
        val n = rawNorm.normalized()
        val tip = sample.middleTip ?: sample.indexTip ?: return n
        val rawFinger = AimVec3(tip.x - sample.palm.x, tip.y - sample.palm.y, tip.z - sample.palm.z)
        val dot = rawFinger.dot(n)
        val tangent = AimVec3(
            rawFinger.x - n.x * dot,
            rawFinger.y - n.y * dot,
            rawFinger.z - n.z * dot,
        )
        if (tangent.length() <= 0.01f) return n
        val t = tangent.normalized()
        val rad = Math.toRadians(tiltTowardFingerDeg.toDouble())
        val c = kotlin.math.cos(rad).toFloat()
        val s = kotlin.math.sin(rad).toFloat()
        val tilted = AimVec3(
            n.x * c + t.x * s,
            n.y * c + t.y * s,
            n.z * c + t.z * s,
        )
        return if (tilted.length() > 0.01f) tilted.normalized() else n
    }

    private fun computePalmPointDir(sample: HandJointSample): AimVec3? {
        val tip = sample.middleTip ?: sample.indexTip ?: return null
        val raw = AimVec3(tip.x - sample.palm.x, tip.y - sample.palm.y, tip.z - sample.palm.z)
        return if (raw.length() > 0.015f) raw.normalized() else null
    }

    private fun isFistPose(sample: HandJointSample): Boolean {
        val idxTip = sample.indexTip ?: return false
        val midTip = sample.middleTip ?: return false
        val rngTip = sample.ringTip ?: return false
        val idxDist = dist(sample.palm, idxTip)
        val midDist = dist(sample.palm, midTip)
        val rngDist = dist(sample.palm, rngTip)
        val litDist = sample.littleTip?.let { dist(sample.palm, it) }
        val avg3 = (idxDist + midDist + rngDist) / 3f
        return (idxDist < 0.068f && midDist < 0.068f && rngDist < 0.068f &&
            (litDist == null || litDist < 0.072f)) ||
            (avg3 < 0.062f && maxOf(idxDist, maxOf(midDist, rngDist)) < 0.078f)
    }

    private fun isOpenPalmPose(sample: HandJointSample): Boolean {
        val idxTip = sample.indexTip ?: return false
        val midTip = sample.middleTip ?: return false
        val rngTip = sample.ringTip ?: return false
        val idxDist = dist(sample.palm, idxTip)
        val midDist = dist(sample.palm, midTip)
        val rngDist = dist(sample.palm, rngTip)
        val litDist = sample.littleTip?.let { dist(sample.palm, it) }
        return idxDist >= 0.068f &&
            midDist >= 0.070f &&
            rngDist >= 0.066f &&
            (litDist == null || litDist >= 0.058f) &&
            (idxDist - rngDist) < 0.028f
    }

    private fun detectFingerGun(sample: HandJointSample, isRightHand: Boolean): FingerGunAim? {
        val idxTip = sample.indexTip ?: return null
        val midTip = sample.middleTip ?: return null
        val rngTip = sample.ringTip ?: return null
        val idxDist = dist(sample.palm, idxTip)
        val midDist = dist(sample.palm, midTip)
        val rngDist = dist(sample.palm, rngTip)
        val litDist = sample.littleTip?.let { dist(sample.palm, it) }

        // Forgiving relative-extension check for both 1-finger and 2-finger childhood gun poses
        val indexExtended = idxDist >= 0.062f && (idxDist - rngDist) >= 0.012f
        val ringMoreCurled = rngDist < 0.086f && (litDist == null || litDist < 0.088f)
        val midOk = midDist < 0.086f || (midDist >= 0.062f && (midDist - rngDist) >= 0.010f)
        if (!indexExtended || !ringMoreCurled || !midOk) return null

        val base = sample.indexProximal ?: sample.palm
        val rawDir = AimVec3(idxTip.x - base.x, idxTip.y - base.y, idxTip.z - base.z)
        if (rawDir.length() <= 0.012f) return null
        val normDir = rawDir.normalized()
        // Calibrate finger-gun yaw: left hand +15 deg (to the left), right hand -15 deg (to the right)
        val yawOffsetRad = Math.toRadians(if (isRightHand) -15.0 else 15.0)
        val cosA = kotlin.math.cos(yawOffsetRad).toFloat()
        val sinA = kotlin.math.sin(yawOffsetRad).toFloat()
        val calibratedDir = AimVec3(
            x = normDir.x * cosA + normDir.z * sinA,
            y = normDir.y,
            z = -normDir.x * sinA + normDir.z * cosA,
        ).normalized()
        return FingerGunAim(
            isRightHand = isRightHand,
            origin = idxTip,
            dir = calibratedDir,
        )
    }

    private fun dist(a: AimVec3, b: AimVec3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}
