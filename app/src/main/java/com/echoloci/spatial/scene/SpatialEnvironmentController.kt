package com.echoloci.spatial.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import androidx.annotation.MainThread
import com.echoloci.spatial.model.CompanionMentorCatalog
import com.echoloci.spatial.model.CompanionMood
import com.echoloci.spatial.state.EchoLociStore
import java.time.LocalTime
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Study environment themes switchable during Shadowing Study:
 * - [NONE]: Clean MR passthrough (zero 3D room overhead).
 * - [ANIME_CLASSROOM]: Optimized stylized anime classroom GLB with clean chalkboard,
 *   pre-baked in meters so floor aligns with real-world floor (`Y = 0.40 m`) and `(0, 0)`
 *   is the first-row center chair. Includes a 1:1 floor-standing, pinch-draggable anime mentor.
 */
enum class VirtualRoomTheme {
    NONE,
    ANIME_CLASSROOM,
}

/**
 * Manages the optional 3D virtual study room entity + 1:1 standing classroom mentor in Full Immersion Stage.
 * - Loads `models/env/anime_classroom.glb` lazily on first switch to [VirtualRoomTheme.ANIME_CLASSROOM].
 * - Anchors the classroom horizontally to the user's current HMD position so the first-row chair lands
 *   directly underneath them.
 * - Spawns a 1:1 physical anime mentor (`1.65 m` tall) standing upright on the classroom floor (`Y = 0.40 m`)
 *   beside the blackboard. Supports left/right-hand pinch horizontal dragging (`X/Z` only, locked upright
 *   on the floor with zero tilt/scale) and continuous horizontal yaw facing the user.
 */
class SpatialEnvironmentController(
    private val rootContent: SpatialViewContent,
    private val context: Context,
    private val store: EchoLociStore,
    private val scope: CoroutineScope,
) {
    private var activeTheme: VirtualRoomTheme = VirtualRoomTheme.NONE
    private var classroomEntity: Entity? = null
    private var classroomLoadFailed: Boolean = false
    private var classroomAnchor: Vector3 = Vector3(0f, 0f, 0f)
    private var classroomYawDeg: Float = 0f

    private var hmdProvider: HMDTrackingProvider? = null
    private var hmdStarted: Boolean = false
    private var classroomRotateRoot: Entity? = null
    private val classroomRotateWalls = ArrayList<Entity>()
    private val classroomRotateResources = ArrayList<Resource>()
    private var draggingClassroomRotate: Boolean = false
    private var classroomRotateDragAccum: Float = 0f
    private var facingLoopJob: Job? = null

    /** Notifies EchoLociStage & SpatialSceneController whenever classroom anchor/yaw updates (floor probe or right-hand pinch rotation). */
    var onClassroomPoseUpdated: ((Vector3, Float) -> Unit)? = null

    // 1:1 Floor-Standing Classroom Mentor Standee + Overhead 3D Speech Bubble
    private var mentorRoot: Entity? = null
    private var mentorQuadEntity: Entity? = null
    private var mentorHitboxEntity: Entity? = null
    private var mentorMaterial: UnlitMaterial? = null
    private var mentorTexture: TextureResource? = null
    private var mentorQuadMesh: MeshResource? = null
    private val mentorOwnedResources = ArrayList<Resource>()

    private var mentorBubbleEntity: Entity? = null
    private var mentorBubbleMat: UnlitMaterial? = null
    private var mentorBubbleTex: TextureResource? = null
    private var mentorBubbleHideJob: Job? = null

    // Live 3D Classroom Wall Clock Hands synced to real-world LocalTime.now()
    private var clockRoot: Entity? = null
    private var clockHourPivot: Entity? = null
    private var clockMinutePivot: Entity? = null
    private var clockSecondPivot: Entity? = null
    private val clockOwnedResources = ArrayList<Resource>()

    private var mentorCharId: String = "lina"
    private var mentorMood: CompanionMood = CompanionMood.IDLE
    private var mentorDamaged: Boolean = false
    private var mentorLoadedAssetPath: String? = null
    private var mentorPos: Vector3 = Vector3(-1.55f, CLASSROOM_FLOOR_Y, -2.65f)
    private var mentorYawDeg: Float = 28f
    private var draggingMentor: Boolean = false
    private var mentorTapCount: Int = 0
    private val mentorRapidTapTimestamps = ArrayDeque<Long>()
    private var mentorPoseResetJob: Job? = null
    private var dismissalBellJob: Job? = null
    private var lastHandledMasteredEventId: Long = -1L
    private var lastHandledSessionCompletedSeq: Long = -1L
    private var sessionMasteredCount: Int = 0
    private var realFloorY: Float = cachedRealFloorY ?: 0.0f
    private var floorProbeJob: Job? = null
    private var floorPrewarmJob: Job? = null
    private var classroomRevealJob: Job? = null
    private var startedPlaneTracking: Boolean = false

    /**
     * Pre-warms real floor Y calibration in the background while on the Home screen so entering
     * Anime Classroom or 1v1 Duel immediately spawns grounded on the real floor with zero jump.
     */
    @MainThread
    fun prewarmFloorCalibration() {
        if (cachedRealFloorY != null) {
            realFloorY = cachedRealFloorY!!
            return
        }
        if (floorPrewarmJob?.isActive == true) return
        floorPrewarmJob = scope.launch(Dispatchers.Main.immediate) {
            var startedHere = false
            try {
                startHmdTrackingSafely()
                if (PlaneTrackingManager.state != TrackingState.RUNNING) {
                    startedHere = runCatching { PlaneTrackingManager.start() }.isSuccess
                }
                val headY = currentHeadPos().y
                fun pickFloorY(anchors: Collection<PlaneAnchor>): Float? {
                    val candidate = anchors
                        .filter { it.semantics == SemanticLabelType.FLOOR }
                        .minByOrNull { it.transform.position.y }
                        ?: anchors
                            .filter {
                                it.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD &&
                                    it.transform.position.y < headY - 0.75f
                            }
                            .minByOrNull { it.transform.position.y }
                    return candidate?.transform?.position?.y
                        ?.takeIf { it.isFinite() && it > headY - 2.6f && it < headY - 0.65f }
                }
                if (PlaneTrackingManager.state == TrackingState.RUNNING) {
                    val immediate = pickFloorY(PlaneTrackingManager.loadAllAnchors().toList())
                    if (immediate != null) {
                        realFloorY = immediate
                        cachedRealFloorY = immediate
                        return@launch
                    }
                    // Brief listen up to 3.5s for the first floor anchor while user is on Home
                    val known = LinkedHashMap<java.util.UUID, PlaneAnchor>()
                    val listenJob = scope.launch(Dispatchers.Main.immediate) {
                        PlaneTrackingManager.anchorUpdates().collect { update ->
                            val a = update.anchor
                            if (a.semantics == SemanticLabelType.FLOOR ||
                                a.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD
                            ) {
                                known[a.anchorUUID] = a
                                pickFloorY(known.values)?.let { detected ->
                                    realFloorY = detected
                                    cachedRealFloorY = detected
                                }
                            }
                        }
                    }
                    var waited = 0L
                    while (waited < 3500L && cachedRealFloorY == null && isActive) {
                        delay(150L)
                        waited += 150L
                    }
                    listenJob.cancel()
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Throwable) {
            } finally {
                if (startedHere && activeTheme != VirtualRoomTheme.ANIME_CLASSROOM && !startedPlaneTracking) {
                    runCatching { PlaneTrackingManager.stop() }
                }
            }
        }
    }

    fun getClassroomAnchor(): Vector3 = classroomAnchor

    fun getClassroomYawDeg(): Float = classroomYawDeg

    /**
     * Converts a classroom-local coordinate `(lx, ly, lz)` (where `(0, 0.40, 0)` is the
     * first-row chair on the floor and `lz = -3.14` is the blackboard directly ahead)
     * into Stage world space using the captured `(classroomAnchor, classroomYawDeg)`.
     */
    fun classroomLocalToWorld(lx: Float, ly: Float, lz: Float): Vector3 {
        val rad = classroomYawDeg.toDouble() * PI / 180.0
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return Vector3(
            x = classroomAnchor.x + lx * c + lz * s,
            y = ly + classroomAnchor.y,
            z = classroomAnchor.z - lx * s + lz * c,
        )
    }

    private fun worldToClassroomLocalXZ(wx: Float, wz: Float): Pair<Float, Float> {
        val dx = wx - classroomAnchor.x
        val dz = wz - classroomAnchor.z
        val rad = classroomYawDeg.toDouble() * PI / 180.0
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val lx = dx * c - dz * s
        val lz = dx * s + dz * c
        return lx to lz
    }

    @MainThread
    fun setTheme(
        theme: VirtualRoomTheme,
        selectedMentorId: String = mentorCharId,
        latestMasteredEventId: Long = 0L,
        masteredWordText: String = "",
        studySessionCompletedSeq: Long = 0L,
    ) {
        val enteringClassroom = theme == VirtualRoomTheme.ANIME_CLASSROOM && activeTheme != VirtualRoomTheme.ANIME_CLASSROOM
        val mentorChanged = selectedMentorId != mentorCharId
        if (mentorChanged) {
            mentorCharId = selectedMentorId
            mentorDamaged = false
            mentorMood = CompanionMood.IDLE
            mentorRapidTapTimestamps.clear()
        }

        if (theme != activeTheme || (theme == VirtualRoomTheme.ANIME_CLASSROOM && classroomEntity?.valid != true)) {
            activeTheme = theme
            when (theme) {
                VirtualRoomTheme.NONE -> {
                    classroomRevealJob?.cancel()
                    classroomRevealJob = null
                    classroomEntity?.takeIf { it.valid }?.enabled = false
                    mentorRoot?.takeIf { it.valid }?.enabled = false
                    clockRoot?.takeIf { it.valid }?.enabled = false
                    hideMentorSpeechBubble()
                    draggingMentor = false
                    draggingClassroomRotate = false
                    classroomRotateDragAccum = 0f
                    classroomRotateRoot?.takeIf { it.valid }?.enabled = false
                    sessionMasteredCount = 0
                    stopFacingLoopAndHmd()
                }
                VirtualRoomTheme.ANIME_CLASSROOM -> {
                    classroomRevealJob?.cancel()
                    classroomRevealJob = null
                    startHmdTrackingSafely()
                    cachedRealFloorY?.let { realFloorY = it }
                    val needsFirstFloorSync = enteringClassroom && cachedRealFloorY == null
                    val ent = ensureClassroomEntityLoaded()
                    if (ent != null && ent.valid) {
                        if (enteringClassroom) {
                            val (anchor, yawDeg) = sampleHmdAnchorAndYaw()
                            classroomAnchor = anchor
                            classroomYawDeg = yawDeg
                            ent.components.get<TransformComponent>()?.apply {
                                setPosition(classroomAnchor)
                                setEulerAngles(EulerAngles(0f, classroomYawDeg, 0f))
                            }
                            // Restore user's last saved classroom-local mentor position
                            val savedSettings = store.state.value.settings
                            mentorPos = classroomLocalToWorld(
                                savedSettings.classroomMentorLocalX,
                                CLASSROOM_FLOOR_Y,
                                savedSettings.classroomMentorLocalZ,
                            )
                            lastHandledMasteredEventId = latestMasteredEventId
                            lastHandledSessionCompletedSeq = studySessionCompletedSeq
                            sessionMasteredCount = 0
                        }
                        ensureClassroomRotateColliderReady(ent)
                        ent.enabled = !needsFirstFloorSync
                        classroomRotateRoot?.takeIf { it.valid }?.enabled = !needsFirstFloorSync
                    }
                    ensureClockEntityReady()
                    updateClockRootAndHands()
                    clockRoot?.takeIf { it.valid }?.enabled = !needsFirstFloorSync
                    ensureMentorEntityReady()
                    mentorRoot?.takeIf { it.valid }?.enabled = !needsFirstFloorSync
                    updateMentorFacingToHead()
                    ensureFacingLoopRunning()
                    probeFloorPlaneAsync()
                    if (needsFirstFloorSync) {
                        // Hold visibility briefly (<=450ms) until PlaneTrackingManager delivers the first real floor Y,
                        // then reveal grounded on the real floor in a single frame with zero visual jump.
                        classroomRevealJob = scope.launch(Dispatchers.Main.immediate) {
                            var waitedMs = 0L
                            while (waitedMs < 450L && cachedRealFloorY == null && activeTheme == VirtualRoomTheme.ANIME_CLASSROOM) {
                                delay(25L)
                                waitedMs += 25L
                            }
                            if (activeTheme != VirtualRoomTheme.ANIME_CLASSROOM) return@launch
                            cachedRealFloorY?.let { fy ->
                                realFloorY = fy
                                classroomAnchor = Vector3(classroomAnchor.x, realFloorY - CLASSROOM_FLOOR_Y, classroomAnchor.z)
                                classroomEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                                    setPosition(classroomAnchor)
                                    setEulerAngles(EulerAngles(0f, classroomYawDeg, 0f))
                                }
                                mentorPos = Vector3(mentorPos.x, realFloorY, mentorPos.z)
                                updateMentorFacingToHead()
                                updateClockRootAndHands()
                                onClassroomPoseUpdated?.invoke(classroomAnchor, classroomYawDeg)
                            }
                            classroomEntity?.takeIf { it.valid }?.enabled = true
                            classroomRotateRoot?.takeIf { it.valid }?.enabled = true
                            clockRoot?.takeIf { it.valid }?.enabled = true
                            mentorRoot?.takeIf { it.valid }?.enabled = true
                            store.onClassroomStudySceneReady()
                        }
                    } else if (enteringClassroom) {
                        scope.launch(Dispatchers.Main) {
                            store.onClassroomStudySceneReady()
                        }
                    }
                }
            }
        }

        if (activeTheme == VirtualRoomTheme.ANIME_CLASSROOM) {
            if (mentorChanged) {
                refreshMentorSprite()
            }
            val sessionJustCompleted = studySessionCompletedSeq > 0L &&
                lastHandledSessionCompletedSeq >= 0L &&
                studySessionCompletedSeq != lastHandledSessionCompletedSeq
            if (sessionJustCompleted) {
                lastHandledSessionCompletedSeq = studySessionCompletedSeq
                lastHandledMasteredEventId = latestMasteredEventId
                triggerClassroomDismissalBellAndOvertime()
            } else {
                if (lastHandledSessionCompletedSeq < 0L) {
                    lastHandledSessionCompletedSeq = studySessionCompletedSeq
                }
                if (latestMasteredEventId > 0L &&
                    lastHandledMasteredEventId >= 0L &&
                    latestMasteredEventId != lastHandledMasteredEventId
                ) {
                    lastHandledMasteredEventId = latestMasteredEventId
                    triggerStudyPraiseReaction(masteredWordText)
                } else if (lastHandledMasteredEventId < 0L) {
                    lastHandledMasteredEventId = latestMasteredEventId
                }
            }
        } else {
            lastHandledSessionCompletedSeq = studySessionCompletedSeq
        }
    }

    @MainThread
    private fun triggerClassroomDismissalBellAndOvertime() {
        dismissalBellJob?.cancel()
        if (store.state.value.settings.enableSpatialChimes) {
            runCatching { store.audioEngine.playSchoolDismissalBell() }
        }
        dismissalBellJob = scope.launch(Dispatchers.Main.immediate) {
            delay(1700L)
            if (activeTheme != VirtualRoomTheme.ANIME_CLASSROOM || mentorRoot?.valid != true) return@launch
            val spec = CompanionMentorCatalog.byId(mentorCharId)
            val overtime = CompanionMentorCatalog.classroomOvertimeVoiceLine(spec)
            mentorMood = overtime.mood
            refreshMentorSprite()
            showMentorSpeechBubble(spec.nameZh, overtime.text, durationMs = 5200L)
            store.speakCompanionLine(
                text = overtime.text,
                assetPath = overtime.assetPath,
                pauseStudyWhileSpeaking = false,
                playChime = false,
            )
            scheduleMentorPoseReturnToIdle(4500L)
        }
    }

    private fun isMentorEntity(entity: Entity): Boolean {
        val q = mentorQuadEntity
        val h = mentorHitboxEntity
        val r = mentorRoot
        var cur: Entity? = entity
        var guard = 0
        while (cur != null && guard++ < 6) {
            if ((q != null && cur.id == q.id) ||
                (h != null && cur.id == h.id) ||
                (r != null && cur.id == r.id)
            ) {
                return true
            }
            cur = runCatching { cur.getParent() }.getOrNull()
        }
        return false
    }

    @MainThread
    fun handleMentorDragStart(entity: Entity): Boolean {
        if (activeTheme != VirtualRoomTheme.ANIME_CLASSROOM || mentorRoot?.valid != true) return false
        if (!isMentorEntity(entity)) return false
        draggingMentor = true
        return true
    }

    /**
     * Single-hand pinch drag matching the 3D Gaussian photo movement style:
     * translates horizontally `(X, Z)` across the classroom floor only (ignores `dy`),
     * strictly locked upright on the floor (`Y = CLASSROOM_FLOOR_Y`, `pitch = 0°`, `roll = 0°`, `scale = 1.0`),
     * and continuously rotates `yaw` to always face the user.
     */
    @MainThread
    fun handleMentorDrag(entity: Entity, dx: Float, dz: Float): Boolean {
        if (activeTheme != VirtualRoomTheme.ANIME_CLASSROOM || mentorRoot?.valid != true) return false
        if (!draggingMentor && !isMentorEntity(entity)) return false
        draggingMentor = true
        val nextWx = mentorPos.x + dx
        val nextWz = mentorPos.z + dz
        val (lx, lz) = worldToClassroomLocalXZ(nextWx, nextWz)
        val clampedLx = lx.coerceIn(-3.65f, 3.85f)
        val clampedLz = lz.coerceIn(-2.85f, 7.20f)
        mentorPos = classroomLocalToWorld(clampedLx, CLASSROOM_FLOOR_Y, clampedLz)
        updateMentorFacingToHead()
        return true
    }

    @MainThread
    fun handleMentorDragEnd() {
        if (draggingMentor && activeTheme == VirtualRoomTheme.ANIME_CLASSROOM) {
            val (lx, lz) = worldToClassroomLocalXZ(mentorPos.x, mentorPos.z)
            store.saveClassroomMentorPosition(lx, lz)
        }
        draggingMentor = false
    }

    @MainThread
    fun handleMentorTap(entity: Entity): Boolean {
        if (activeTheme != VirtualRoomTheme.ANIME_CLASSROOM || mentorRoot?.valid != true) return false
        if (!isMentorEntity(entity)) return false
        if (draggingMentor) return true

        val spec = CompanionMentorCatalog.byId(mentorCharId)
        val now = System.currentTimeMillis()
        mentorRapidTapTimestamps.addLast(now)
        while (mentorRapidTapTimestamps.isNotEmpty() && now - mentorRapidTapTimestamps.first() > 4000L) {
            mentorRapidTapTimestamps.removeFirst()
        }

        if (!mentorDamaged && mentorRapidTapTimestamps.size >= 10) {
            mentorRapidTapTimestamps.clear()
            mentorDamaged = true
            mentorMood = CompanionMood.SHY_DEFEAT
            refreshMentorSprite()
            val burstLine = CompanionMentorCatalog.burstShyVoiceLine(spec)
            showMentorSpeechBubble(spec.nameZh, burstLine.text, durationMs = 4500L)
            store.speakCompanionLine(
                text = burstLine.text,
                assetPath = burstLine.assetPath,
                pauseStudyWhileSpeaking = true,
                playBurstSfx = true,
            )
            scheduleMentorPoseReturnToIdle(4200L)
            return true
        }

        mentorTapCount++
        val moods = listOf(CompanionMood.HAPPY, CompanionMood.PROUD, CompanionMood.HURT)
        mentorMood = moods[mentorTapCount % moods.size]
        refreshMentorSprite()
        val line = if (mentorDamaged) {
            CompanionMentorCatalog.burstTapVoiceLine(spec, mentorTapCount)
        } else {
            CompanionMentorCatalog.tapVoiceLine(spec, mentorTapCount)
        }
        showMentorSpeechBubble(spec.nameZh, line.text, durationMs = 4000L)
        store.speakCompanionLine(
            text = line.text,
            assetPath = line.assetPath,
            pauseStudyWhileSpeaking = true,
            playChime = false,
        )
        scheduleMentorPoseReturnToIdle(2800L)
        return true
    }

    @MainThread
    private fun triggerStudyPraiseReaction(@Suppress("UNUSED_PARAMETER") wordText: String) {
        sessionMasteredCount += 1
        val spec = CompanionMentorCatalog.byId(mentorCharId)
        val milestone = CompanionMentorCatalog.studyMilestoneVoiceLine(spec, sessionMasteredCount) ?: return
        mentorMood = milestone.mood
        refreshMentorSprite()
        showMentorSpeechBubble(spec.nameZh, milestone.text, durationMs = 4200L)
        store.speakCompanionLine(
            text = milestone.text,
            assetPath = milestone.assetPath,
            pauseStudyWhileSpeaking = false,
            playChime = false,
        )
        scheduleMentorPoseReturnToIdle(3200L)
    }

    private fun scheduleMentorPoseReturnToIdle(delayMs: Long) {
        mentorPoseResetJob?.cancel()
        mentorPoseResetJob = scope.launch(Dispatchers.Main.immediate) {
            delay(delayMs)
            if (activeTheme == VirtualRoomTheme.ANIME_CLASSROOM && mentorRoot?.valid == true) {
                mentorMood = CompanionMood.IDLE
                refreshMentorSprite()
            }
        }
    }

    @MainThread
    private fun ensureMentorEntityReady() {
        if (mentorRoot?.valid == true && mentorQuadEntity?.valid == true) {
            refreshMentorSprite()
            return
        }
        destroyMentorEntity()

        val root = Entity().apply {
            setName("classroom_mentor_root")
            components.get<TransformComponent>()?.apply {
                setPosition(mentorPos)
                setEulerAngles(EulerAngles(0f, mentorYawDeg, 0f))
                setScaleVector(Vector3(1f, 1f, 1f))
            }
        }
        rootContent.addEntity(root)
        mentorRoot = root

        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setOpacity(1f)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { mentorOwnedResources.add(it) }
        mentorMaterial = mat

        refreshMentorSprite()
    }

    @MainThread
    private fun refreshMentorSprite() {
        val root = mentorRoot?.takeIf { it.valid } ?: return
        val mat = mentorMaterial ?: return
        val spec = CompanionMentorCatalog.byId(mentorCharId)
        val assetPath = spec.spriteAssetPath(mentorMood, damaged = mentorDamaged)
        if (assetPath == mentorLoadedAssetPath && mentorQuadEntity?.valid == true) {
            return
        }

        val bmp = runCatching {
            context.assets.open(assetPath).use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed decoding classroom mentor sprite: $assetPath", err)
        }.getOrNull() ?: return

        val aspect = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 1.25f)
        val heightM = MENTOR_HEIGHT_M
        val widthM = heightM * aspect

        val newTex = runCatching {
            TextureResource(
                bmp,
                TextureCreateOption().apply {
                    name = "classroom_mentor_tex_${System.nanoTime()}"
                    textureEncoding = TextureEncoding.SRGB
                    colorSpace = TextureColorSpace.SRGB
                    mipmapMode = TextureMipmapMode.NONE
                },
            )
        }.onFailure { err ->
            Log.w(TAG, "Failed creating classroom mentor texture: $assetPath", err)
        }.getOrNull()
        bmp.recycle()
        if (newTex == null) return

        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        runCatching {
            mat.setBaseColorTextureParameter(MaterialTextureParameter(newTex, sampler))
        }
        mentorTexture?.let { old ->
            mentorOwnedResources.remove(old)
            runCatching { if (old.valid) old.close() }
        }
        mentorTexture = newTex
        mentorOwnedResources.add(newTex)
        mentorLoadedAssetPath = assetPath

        if (mentorQuadEntity?.valid != true) {
            val mesh = createFloorStandingQuadMesh(widthM, heightM, "classroom_mentor_quad")
                .also { mentorOwnedResources.add(it) }
            mentorQuadMesh = mesh

            val quad = ModelEntity(mesh, mat).apply {
                setName("classroom_mentor_standee")
                components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(0f, 0f, 0f))
                    setEulerAngles(EulerAngles(0f, 0f, 0f))
                    setScaleVector(Vector3(1f, 1f, 1f))
                }
            }
            root.addChild(quad)
            mentorQuadEntity = quad

            // Dedicated full-body upright hitbox so pinch-drag & tap work anywhere on her silhouette
            val hitShape = ShapeResource.createBox(Vector3(widthM * 0.72f, heightM, 0.14f))
                .also { mentorOwnedResources.add(it) }
            val hitbox = Entity().apply {
                setName("classroom_mentor_hitbox")
                components.get<TransformComponent>()?.setPosition(Vector3(0f, heightM * 0.5f, 0f))
                components.set(CollisionComponent(listOf(hitShape), PhysicsMaterialResource()))
                components.set(InteractableComponent())
                components.set(HoverEffectComponent())
            }
            root.addChild(hitbox)
            mentorHitboxEntity = hitbox
        }
    }

    private fun createFloorStandingQuadMesh(width: Float, height: Float, name: String): MeshResource {
        val topV = CurvedPageMeshBuilder.detectBitmapTopV()
        val botV = 1f - topV
        val hw = width * 0.5f
        val n = Vector3(0f, 0f, 1f)
        // Bottom edge sits exactly at y = 0f (feet on floor), top edge at y = height
        val positions = listOf(
            Vector3(-hw, 0f, 0f),
            Vector3(hw, 0f, 0f),
            Vector3(hw, height, 0f),
            Vector3(-hw, height, 0f),
        )
        val normals = listOf(n, n, n, n)
        val uvs = listOf(
            Vector2(0f, botV),
            Vector2(1f, botV),
            Vector2(1f, topV),
            Vector2(0f, topV),
        )
        val indices = listOf(0, 1, 2, 0, 2, 3)
        val model = MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            uv0 = uvs,
        )
        return MeshResource.createWithMeshModel(model = model, bounds = null, name = "${name}_mesh")
    }

    @MainThread
    private fun updateMentorFacingToHead() {
        val root = mentorRoot?.takeIf { it.valid } ?: return
        val head = currentHeadPos()
        val dx = head.x - mentorPos.x
        val dz = head.z - mentorPos.z
        if (dx * dx + dz * dz > 1e-4f) {
            mentorYawDeg = (atan2(dx.toDouble(), dz.toDouble()) * 180.0 / PI).toFloat()
        }
        // Strictly upright on real room floor: Y locked to realFloorY, pitch=0, roll=0, scale=1
        root.components.get<TransformComponent>()?.apply {
            setPosition(Vector3(mentorPos.x, realFloorY, mentorPos.z))
            setEulerAngles(EulerAngles(0f, mentorYawDeg, 0f))
            setScaleVector(Vector3(1f, 1f, 1f))
        }
    }

    private fun ensureFacingLoopRunning() {
        if (facingLoopJob?.isActive == true) return
        facingLoopJob = scope.launch(Dispatchers.Main.immediate) {
            while (isActive && activeTheme == VirtualRoomTheme.ANIME_CLASSROOM) {
                updateMentorFacingToHead()
                updateClockHands()
                delay(33L)
            }
        }
    }

    private fun ensureClassroomRotateColliderReady(parentClassroom: Entity) {
        if (classroomRotateRoot?.valid == true) return
        destroyClassroomRotateCollider()
        val rotRoot = Entity().apply {
            setName("classroom_rotate_collider_root")
        }
        val wallSpecs = listOf(
            Triple("classroom_rot_front", Vector3(0f, 1.9f, -3.45f), Vector3(9.6f, 4.4f, 0.18f)),
            Triple("classroom_rot_left", Vector3(-4.45f, 1.9f, 1.2f), Vector3(0.18f, 4.4f, 10.5f)),
            Triple("classroom_rot_right", Vector3(4.45f, 1.9f, 1.2f), Vector3(0.18f, 4.4f, 10.5f)),
            Triple("classroom_rot_back", Vector3(0f, 1.9f, 6.2f), Vector3(9.6f, 4.4f, 0.18f)),
        )
        for ((wName, wPos, wSize) in wallSpecs) {
            val shape = ShapeResource.createBox(wSize).also { classroomRotateResources.add(it) }
            val wall = Entity().apply {
                setName(wName)
                components.get<TransformComponent>()?.setPosition(wPos)
                components.set(CollisionComponent(listOf(shape), PhysicsMaterialResource()))
                components.set(InteractableComponent())
            }
            rotRoot.addChild(wall)
            classroomRotateWalls.add(wall)
        }
        parentClassroom.addChild(rotRoot)
        classroomRotateRoot = rotRoot
    }

    private fun destroyClassroomRotateCollider() {
        classroomRotateWalls.forEach { w -> runCatching { if (w.valid) w.destroy() } }
        classroomRotateWalls.clear()
        classroomRotateRoot?.let { r -> runCatching { if (r.valid) r.destroy() } }
        classroomRotateRoot = null
        classroomRotateResources.asReversed().forEach { res -> runCatching { if (res.valid) res.close() } }
        classroomRotateResources.clear()
    }

    private fun isClassroomRotateCollider(entity: Entity): Boolean {
        val rotRoot = classroomRotateRoot ?: return false
        var cur: Entity? = entity
        var guard = 0
        while (cur != null && guard++ < 4) {
            if (cur.id == rotRoot.id || classroomRotateWalls.any { it.valid && it.id == cur.id }) {
                return true
            }
            cur = runCatching { cur.getParent() }.getOrNull()
        }
        return false
    }

    @MainThread
    fun handleClassroomRotateDragStart(entity: Entity): Boolean {
        if (activeTheme != VirtualRoomTheme.ANIME_CLASSROOM || draggingMentor) return false
        if (!isClassroomRotateCollider(entity)) return false
        draggingClassroomRotate = true
        classroomRotateDragAccum = 0f
        return true
    }

    /**
     * PICO OS native pinch-drag horizontal rotation (same gesture pipeline as music player):
     * only fires when the system confirms an actual pinch & drag past the 1.4 cm deadzone.
     */
    @MainThread
    fun handleClassroomRotateDrag(entity: Entity, dx: Float, dz: Float): Boolean {
        if (activeTheme != VirtualRoomTheme.ANIME_CLASSROOM || draggingMentor) return false
        if (!draggingClassroomRotate && !isClassroomRotateCollider(entity)) return false
        if (!dx.isFinite() || !dz.isFinite()) return true
        draggingClassroomRotate = true
        val stepDist = kotlin.math.hypot(dx.toDouble(), dz.toDouble()).toFloat()
        classroomRotateDragAccum += stepDist
        if (classroomRotateDragAccum < 0.014f) return true

        val rad = classroomYawDeg.toDouble() * PI / 180.0
        val rightX = cos(rad).toFloat()
        val rightZ = (-sin(rad)).toFloat()
        val lateralDelta = dx * rightX + dz * rightZ
        if (kotlin.math.abs(lateralDelta) < 0.0004f || kotlin.math.abs(lateralDelta) > 0.35f) return true

        val (mentorLx, mentorLz) = worldToClassroomLocalXZ(mentorPos.x, mentorPos.z)
        classroomYawDeg = (classroomYawDeg + lateralDelta * 36f) % 360f
        classroomEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
            setPosition(classroomAnchor)
            setEulerAngles(EulerAngles(0f, classroomYawDeg, 0f))
        }
        mentorPos = classroomLocalToWorld(mentorLx, realFloorY, mentorLz)
        updateMentorFacingToHead()
        updateClockRootAndHands()
        onClassroomPoseUpdated?.invoke(classroomAnchor, classroomYawDeg)
        return true
    }

    @MainThread
    fun handleClassroomRotateDragEnd() {
        draggingClassroomRotate = false
        classroomRotateDragAccum = 0f
    }

    @MainThread
    private fun showMentorSpeechBubble(speakerName: String, text: String, durationMs: Long = 4000L) {
        val root = mentorRoot?.takeIf { it.valid } ?: return
        val clean = text.trim()
        if (clean.isEmpty()) return

        val bmp = renderMentorBubbleBitmap(speakerName, clean)
        val newTex = runCatching {
            TextureResource(
                bmp,
                TextureCreateOption().apply {
                    name = "classroom_mentor_bubble_tex_${System.nanoTime()}"
                    textureEncoding = TextureEncoding.SRGB
                    colorSpace = TextureColorSpace.SRGB
                    mipmapMode = TextureMipmapMode.NONE
                },
            )
        }.getOrNull()
        bmp.recycle()
        if (newTex == null) return

        val mat = mentorBubbleMat ?: UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setOpacity(1f)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also {
            mentorBubbleMat = it
            mentorOwnedResources.add(it)
        }

        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        runCatching { mat.setBaseColorTextureParameter(MaterialTextureParameter(newTex, sampler)) }
        mentorBubbleTex?.let { old ->
            mentorOwnedResources.remove(old)
            runCatching { if (old.valid) old.close() }
        }
        mentorBubbleTex = newTex
        mentorOwnedResources.add(newTex)

        if (mentorBubbleEntity?.valid != true) {
            val mesh = createFloorStandingQuadMesh(width = 0.88f, height = 0.24f, name = "classroom_mentor_bubble")
                .also { mentorOwnedResources.add(it) }
            val ent = ModelEntity(mesh, mat).apply {
                setName("classroom_mentor_bubble")
                components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(0f, MENTOR_HEIGHT_M + 0.08f, 0.04f))
                    setEulerAngles(EulerAngles(0f, 0f, 0f))
                    setScaleVector(Vector3(1f, 1f, 1f))
                }
            }
            root.addChild(ent)
            mentorBubbleEntity = ent
        }
        mentorBubbleEntity?.takeIf { it.valid }?.enabled = true

        mentorBubbleHideJob?.cancel()
        mentorBubbleHideJob = scope.launch(Dispatchers.Main.immediate) {
            delay(durationMs)
            hideMentorSpeechBubble()
        }
    }

    @MainThread
    private fun hideMentorSpeechBubble() {
        mentorBubbleHideJob?.cancel()
        mentorBubbleHideJob = null
        mentorBubbleEntity?.takeIf { it.valid }?.enabled = false
    }

    private fun renderMentorBubbleBitmap(speakerName: String, text: String): Bitmap {
        val w = 920
        val h = 250
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)

        val rect = RectF(16f, 12f, w - 16f, h - 36f)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(232, 13, 22, 44)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 232, 202, 130)
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
        }
        canvas.drawRoundRect(rect, 34f, 34f, bgPaint)
        canvas.drawRoundRect(rect, 34f, 34f, borderPaint)

        // Downward speech pointer triangle
        val tri = Path().apply {
            moveTo(w * 0.5f - 18f, h - 38f)
            lineTo(w * 0.5f + 18f, h - 38f)
            lineTo(w * 0.5f, h - 10f)
            close()
        }
        canvas.drawPath(tri, bgPaint)

        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(245, 212, 132)
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("✦ $speakerName", w * 0.5f, 64f, namePaint)

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(248, 250, 252)
            textSize = 36f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val maxW = w - 88f
        val lines = ArrayList<String>(2)
        var rem = text
        while (rem.isNotEmpty() && lines.size < 2) {
            val count = bodyPaint.breakText(rem, true, maxW, null)
            if (count <= 0) break
            if (lines.size == 1 && count < rem.length) {
                lines.add(rem.substring(0, (count - 1).coerceAtLeast(1)) + "…")
                break
            }
            lines.add(rem.substring(0, count))
            rem = rem.substring(count)
        }
        if (lines.size == 1) {
            canvas.drawText(lines[0], w * 0.5f, 146f, bodyPaint)
        } else if (lines.size >= 2) {
            canvas.drawText(lines[0], w * 0.5f, 126f, bodyPaint)
            canvas.drawText(lines[1], w * 0.5f, 174f, bodyPaint)
        }
        return bmp
    }

    @MainThread
    private fun ensureClockEntityReady() {
        if (clockRoot?.valid == true) return
        destroyClockEntity()

        val root = Entity().apply {
            setName("classroom_live_clock_root")
        }
        rootContent.addEntity(root)
        clockRoot = root

        val darkHandMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.11f, 0.10f, 0.09f, 1f))
            setApplyToneMapping(false)
        }.also { clockOwnedResources.add(it) }

        val redHandMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.84f, 0.16f, 0.14f, 1f))
            setApplyToneMapping(false)
        }.also { clockOwnedResources.add(it) }

        fun makeHandPivot(name: String, widthM: Float, lengthM: Float, zOff: Float, mat: UnlitMaterial): Entity {
            val pivot = Entity().apply {
                setName("${name}_pivot")
                components.get<TransformComponent>()?.setPosition(Vector3(0f, 0f, zOff))
            }
            val mesh = MeshResource.createBox(Vector3(widthM, lengthM, 0.002f), 0f)
                .also { clockOwnedResources.add(it) }
            val bar = ModelEntity(mesh, mat).apply {
                setName("${name}_bar")
                components.get<TransformComponent>()?.setPosition(Vector3(0f, lengthM * 0.42f, 0f))
            }
            pivot.addChild(bar)
            root.addChild(pivot)
            return pivot
        }

        clockHourPivot = makeHandPivot("clock_hour", 0.011f, 0.088f, 0.002f, darkHandMat)
        clockMinutePivot = makeHandPivot("clock_minute", 0.008f, 0.148f, 0.005f, darkHandMat)
        clockSecondPivot = makeHandPivot("clock_second", 0.004f, 0.154f, 0.008f, redHandMat)
    }

    @MainThread
    private fun updateClockRootAndHands() {
        val root = clockRoot?.takeIf { it.valid } ?: return
        val worldPos = classroomLocalToWorld(CLOCK_LOCAL_X, CLOCK_LOCAL_Y, CLOCK_LOCAL_Z)
        root.components.get<TransformComponent>()?.apply {
            setPosition(worldPos)
            setEulerAngles(EulerAngles(0f, classroomYawDeg, 0f))
            setScaleVector(Vector3(1f, 1f, 1f))
        }
        updateClockHands()
    }

    @MainThread
    private fun updateClockHands() {
        if (clockRoot?.valid != true) return
        val now = LocalTime.now()
        val secDeg = -(now.second * 6f)
        val minDeg = -(now.minute * 6f + now.second * 0.1f)
        val hourDeg = -((now.hour % 12) * 30f + now.minute * 0.5f)
        clockHourPivot?.takeIf { it.valid }?.components?.get<TransformComponent>()
            ?.setEulerAngles(EulerAngles(0f, 0f, hourDeg))
        clockMinutePivot?.takeIf { it.valid }?.components?.get<TransformComponent>()
            ?.setEulerAngles(EulerAngles(0f, 0f, minDeg))
        clockSecondPivot?.takeIf { it.valid }?.components?.get<TransformComponent>()
            ?.setEulerAngles(EulerAngles(0f, 0f, secDeg))
    }

    private fun destroyClockEntity() {
        clockSecondPivot?.let { runCatching { if (it.valid) it.destroy() } }
        clockMinutePivot?.let { runCatching { if (it.valid) it.destroy() } }
        clockHourPivot?.let { runCatching { if (it.valid) it.destroy() } }
        clockRoot?.let { runCatching { if (it.valid) it.destroy() } }
        clockSecondPivot = null
        clockMinutePivot = null
        clockHourPivot = null
        clockRoot = null
        clockOwnedResources.asReversed().forEach { res -> runCatching { if (res.valid) res.close() } }
        clockOwnedResources.clear()
    }

    private fun stopFacingLoopAndHmd() {
        facingLoopJob?.cancel()
        facingLoopJob = null
        mentorPoseResetJob?.cancel()
        mentorPoseResetJob = null
        dismissalBellJob?.cancel()
        dismissalBellJob = null
        floorProbeJob?.cancel()
        floorProbeJob = null
        if (startedPlaneTracking) {
            startedPlaneTracking = false
            runCatching { PlaneTrackingManager.stop() }
        }
        if (hmdStarted) {
            hmdStarted = false
            runCatching { hmdProvider?.stop() }
        }
    }

    private fun startHmdTrackingSafely() {
        runCatching {
            val provider = hmdProvider ?: HMDTrackingProvider().also { hmdProvider = it }
            if (!hmdStarted && provider.supportState == DataProvider.SupportState.SUPPORTED) {
                provider.start()
                hmdStarted = true
            }
        }
    }

    private fun currentHeadPos(): Vector3 {
        val pose = runCatching { if (hmdStarted) hmdProvider?.latestData?.hmdPose else null }.getOrNull()
        val p = pose?.position
        return if (p != null && p.x.isFinite() && p.y.isFinite() && p.z.isFinite()) {
            p
        } else {
            Vector3(classroomAnchor.x, 1.55f, classroomAnchor.z)
        }
    }

    @MainThread
    private fun sampleHmdAnchorAndYaw(): Pair<Vector3, Float> {
        val pose = runCatching { if (hmdStarted) hmdProvider?.latestData?.hmdPose else null }.getOrNull()
        val p = pose?.position
        val floorOffsetY = realFloorY - CLASSROOM_FLOOR_Y
        val anchor = if (p != null && p.x.isFinite() && p.z.isFinite()) {
            Vector3(p.x, floorOffsetY, p.z)
        } else {
            Vector3(0f, floorOffsetY, 0f)
        }
        val fwd = pose?.rotation?.rotateVector(Vector3(0f, 0f, -1f))
        val yawDeg = if (fwd != null && fwd.x.isFinite() && fwd.z.isFinite() &&
            (fwd.x * fwd.x + fwd.z * fwd.z) > 1e-4f
        ) {
            (atan2((-fwd.x).toDouble(), (-fwd.z).toDouble()) * 180.0 / PI).toFloat()
        } else {
            0f
        }
        return anchor to yawDeg
    }

    private fun probeFloorPlaneAsync() {
        if (floorProbeJob?.isActive == true) return
        floorProbeJob = scope.launch(Dispatchers.Main.immediate) {
            try {
                if (PlaneTrackingManager.state != TrackingState.RUNNING) {
                    val started = runCatching { PlaneTrackingManager.start() }.isSuccess
                    if (started) {
                        startedPlaneTracking = true
                    }
                }
                val knownPlanes = LinkedHashMap<java.util.UUID, PlaneAnchor>()

                fun applyDetectedFloor() {
                    if (activeTheme != VirtualRoomTheme.ANIME_CLASSROOM) return
                    val headY = currentHeadPos().y
                    val floorCandidate = knownPlanes.values
                        .filter { it.semantics == SemanticLabelType.FLOOR }
                        .minByOrNull { it.transform.position.y }
                        ?: knownPlanes.values
                            .filter {
                                it.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD &&
                                    it.transform.position.y < headY - 0.75f
                            }
                            .minByOrNull { it.transform.position.y }
                    val detectedY = floorCandidate?.transform?.position?.y
                        ?.takeIf { it.isFinite() && it > headY - 2.6f && it < headY - 0.65f }
                        ?: return
                    if (kotlin.math.abs(detectedY - realFloorY) >= 0.015f) {
                        realFloorY = detectedY
                        cachedRealFloorY = detectedY
                        classroomAnchor = Vector3(classroomAnchor.x, realFloorY - CLASSROOM_FLOOR_Y, classroomAnchor.z)
                        classroomEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                            setPosition(classroomAnchor)
                            setEulerAngles(EulerAngles(0f, classroomYawDeg, 0f))
                        }
                        mentorPos = Vector3(mentorPos.x, realFloorY, mentorPos.z)
                        updateMentorFacingToHead()
                        updateClockRootAndHands()
                        onClassroomPoseUpdated?.invoke(classroomAnchor, classroomYawDeg)
                    }
                }

                val collectorJob = scope.launch(Dispatchers.Main.immediate) {
                    try {
                        PlaneTrackingManager.anchorUpdates().collect { update ->
                            if (activeTheme != VirtualRoomTheme.ANIME_CLASSROOM) return@collect
                            val anchor = update.anchor
                            val relevant = anchor.semantics == SemanticLabelType.FLOOR ||
                                anchor.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD
                            when (update.event) {
                                AnchorUpdate.Event.ADDED,
                                AnchorUpdate.Event.UPDATED,
                                AnchorUpdate.Event.LOADED -> {
                                    if (relevant) {
                                        knownPlanes[anchor.anchorUUID] = anchor
                                        applyDetectedFloor()
                                    }
                                }
                                AnchorUpdate.Event.REMOVED -> {
                                    if (knownPlanes.remove(anchor.anchorUUID) != null) {
                                        applyDetectedFloor()
                                    }
                                }
                                AnchorUpdate.Event.UNKNOWN -> Unit
                            }
                        }
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Log.w(TAG, "Classroom plane collector error", t)
                    }
                }
                if (PlaneTrackingManager.state == TrackingState.RUNNING && isActive && activeTheme == VirtualRoomTheme.ANIME_CLASSROOM) {
                    val initial = PlaneTrackingManager.loadAllAnchors()
                    for (anchor in initial) {
                        if (anchor.semantics == SemanticLabelType.FLOOR ||
                            anchor.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD
                        ) {
                            knownPlanes[anchor.anchorUUID] = anchor
                        }
                    }
                    applyDetectedFloor()
                }
                collectorJob.join()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Classroom floor plane probe error", t)
            }
        }
    }

    @MainThread
    private fun ensureClassroomEntityLoaded(): Entity? {
        classroomEntity?.takeIf { it.valid }?.let { return it }
        if (classroomLoadFailed) return null
        val loaded = runCatching {
            context.assets.open(CLASSROOM_GLB_ASSET).use { stream ->
                Entity.load(stream, ModelFormat.GLTF)
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed loading anime classroom GLB: $CLASSROOM_GLB_ASSET", err)
            classroomLoadFailed = true
        }.getOrNull() ?: return null

        runCatching {
            loaded.setName("env_anime_classroom")
            loaded.enabled = false
            rootContent.addEntity(loaded)
        }.onFailure { err ->
            Log.e(TAG, "Failed attaching anime classroom entity to SpatialViewContent", err)
            runCatching { if (loaded.valid) loaded.destroy() }
            classroomLoadFailed = true
            return null
        }

        classroomEntity = loaded
        return loaded
    }

    private fun destroyMentorEntity() {
        mentorBubbleHideJob?.cancel()
        mentorBubbleHideJob = null
        mentorBubbleEntity?.let { ent -> runCatching { if (ent.valid) ent.destroy() } }
        mentorHitboxEntity?.let { ent -> runCatching { if (ent.valid) ent.destroy() } }
        mentorQuadEntity?.let { ent -> runCatching { if (ent.valid) ent.destroy() } }
        mentorRoot?.let { ent -> runCatching { if (ent.valid) ent.destroy() } }
        mentorBubbleEntity = null
        mentorBubbleMat = null
        mentorBubbleTex = null
        mentorHitboxEntity = null
        mentorQuadEntity = null
        mentorRoot = null
        mentorMaterial = null
        mentorTexture = null
        mentorQuadMesh = null
        mentorLoadedAssetPath = null
        mentorOwnedResources.asReversed().forEach { res ->
            runCatching { if (res.valid) res.close() }
        }
        mentorOwnedResources.clear()
    }

    @MainThread
    fun dispose() {
        activeTheme = VirtualRoomTheme.NONE
        draggingMentor = false
        draggingClassroomRotate = false
        stopFacingLoopAndHmd()
        destroyClassroomRotateCollider()
        destroyMentorEntity()
        destroyClockEntity()
        classroomEntity?.let { ent ->
            runCatching {
                if (ent.valid) {
                    ent.enabled = false
                    ent.destroy()
                }
            }
        }
        classroomEntity = null
        classroomLoadFailed = false
        hmdProvider = null
        onClassroomPoseUpdated = null
    }

    companion object {
        private const val TAG = "SpatialEnvCtrl"
        private const val CLASSROOM_GLB_ASSET = "models/env/anime_classroom.glb"
        /** Exact classroom floor Y in Stage space (baked +0.40m to align with real-world floor). */
        private const val CLASSROOM_FLOOR_Y = 0.40f
        /** 1:1 true anime mentor standing height in meters. */
        private const val MENTOR_HEIGHT_M = 1.65f
        /** Measured 3D wall clock dial center in classroom-local meters. */
        private const val CLOCK_LOCAL_X = 2.635f
        private const val CLOCK_LOCAL_Y = 2.611f
        private const val CLOCK_LOCAL_Z = -3.140f

        /** Shared real-world floor Y pre-warmed on Home and synced across Classroom & 1v1 Duel. */
        @Volatile
        var cachedRealFloorY: Float? = null
    }
}
