package com.echoloci.spatial.scene

import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.MainThread
import com.echoloci.fsrs.FsrsScheduler
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.MemoryAnchorRecord
import com.echoloci.spatial.model.PalaceNoteColor
import com.echoloci.spatial.model.PalaceNoteStyle
import com.echoloci.spatial.model.PalaceRoom
import com.echoloci.spatial.model.PalaceViewMode
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.state.EchoLociStore
import com.echoloci.spatial.text3d.SpatialText3DMeshFactory
import com.echoloci.spatial.text3d.Text3DStyle
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.BoxOption
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PrimitiveBoxTopology
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.sense.world.WorldTrackingManager
import com.pico.spatial.sense.world.WorldTrackingResult
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Spatial Memory Palace controller for EchoLoci.
 *
 * Manages per-book isolated 3D Sticky-Note anchors (up to 70 per book), interactive Sticky-Note
 * pinning previews & free 3D drag placement, FSRS decay visual cues, and a ceremonial 3D
 * graduation ritual when a pinned sticky note is mastered & uncollected.
 */
class MemoryPalaceController(
    private val rootContent: SpatialViewContent,
    private val textFactory: SpatialText3DMeshFactory,
    private val scope: CoroutineScope,
    private val store: EchoLociStore,
    private val context: Context,
    coordinateOffset: Vector3 = Vector3.ZERO,
) {
    private val rootEntity = Entity().apply {
        setName("echoloci_memory_palace_root")
        val transform = components.get<TransformComponent>()
            ?: TransformComponent().also { components.set(it) }
        transform.setPosition(coordinateOffset)
    }
    private val scheduler = FsrsScheduler()

    data class VirtualPedestalPreset(
        val label: String,
        val pos: Vector3,
    )

    private data class AnchorVisualSlot(
        var record: MemoryAnchorRecord,
        val wordEntry: WordEntry?,
        val built: BuiltStickyNote3D,
        val isDueForReview: Boolean,
        var currentPos: Vector3,
        var cardYawDeg: Float = 0f,
        var currentScale: Float = 1.0f,
        var tapPulseBoost: Float = 1.0f,
        var revealFactor: Float = 1.0f,
    )

    private data class AnchorRenderSnapshot(
        val bookId: String,
        val roomId: String,
        val wordId: String,
        val x: Float,
        val y: Float,
        val z: Float,
        val isLowRetention: Boolean,
        val noteStyle: PalaceNoteStyle,
        val noteColor: PalaceNoteColor,
        val isWallPinned: Boolean,
    )

    private data class OrganizerRoomBox(
        val room: PalaceRoom,
        val center: Vector3,
        val halfSize: Vector3,
        val boxEntity: Entity,
        val highlightMat: UnlitMaterial,
        val labelEntity: Entity?,
        val ownedResources: MutableList<Resource>,
    )

    private data class OrganizerWordBody(
        val wordId: String,
        val wordText: String,
        var room: PalaceRoom,
        val entity: Entity,
        val ownedResources: MutableList<Resource>,
        var pos: Vector3,
        var vel: Vector3,
        var yawDeg: Float,
        var bobPhase: Float,
    )

    private val detectedPlanes = ConcurrentHashMap<UUID, PlaneAnchor>()
    private val anchorSlots = ArrayList<AnchorVisualSlot>()
    private val ghostEntities = ArrayList<Entity>()
    private val dragSnapGhostEntities = ArrayList<Entity>()
    private val dragSnapGhostResources = ArrayList<Resource>()
    private val organizerBoxes = ArrayList<OrganizerRoomBox>()
    private val organizerWords = ArrayList<OrganizerWordBody>()
    private val organizerEntityIdToWordId = HashMap<Long, String>()
    private val entityIdToWordId = HashMap<Long, String>()
    private val wordHitEntityToWordId = HashMap<Long, String>()
    private val panelHitEntityToWordId = HashMap<Long, String>()

    // Interactive Sticky-Note pinning preview state
    private var pendingPinWordId: String? = null
    private var pendingPinRoom: PalaceRoom = PalaceRoom.HOME_MR
    private var pendingPinBuilt: BuiltStickyNote3D? = null
    private var pendingPinPos: Vector3 = DEFAULT_PREVIEW_POS
    private var pendingPinLabel: String = "眼前空间固定点"
    private var pendingPinDragging: Boolean = false

    // Interactive drag-reposition state inside MEMORY_PALACE
    private var draggingSlotWordId: String? = null
    private var draggingSlotMoved: Boolean = false
    private var draggingOrganizerWordId: String? = null
    private var draggingOrganizerMoved: Boolean = false

    // Shared landmark & ritual primitive meshes
    private var sharedGhostRingMesh: MeshResource? = null
    private val ritualResources = HashSet<Resource>()
    private val activeRitualEntities = HashSet<Entity>()
    private val activeRitualJobs = HashSet<Job>()

    private var planeSubscriptionJob: Job? = null
    private var animationJob: Job? = null
    private var showingPalaceNotes = false
    private var interactivePalace = false
    private var disposed = false
    private var startedPlaneTracking = false

    private var latestState: EchoLociUiState? = null
    private var renderedBookId: String? = null
    private var renderedRoomId: String? = null
    private var renderedViewMode: PalaceViewMode? = null
    private var renderedSnapshot: List<AnchorRenderSnapshot>? = null
    private var renderedOrganizerSnapshot: List<AnchorRenderSnapshot>? = null
    var selectedWordId: String? = null
        private set
    private var reopenDetailWordIdAfterDrag: String? = null
    private var reopenActionBarWordIdAfterDrag: String? = null

    var onHudPoseUpdated: ((Vector3, EulerAngles) -> Unit)? = null
    var onGrimoirePoseUpdated: ((Vector3, EulerAngles, Boolean) -> Unit)? = null
    private var hmdProvider: HMDTrackingProvider? = null
    private var hmdStarted = false
    private var hudFollowInitialized = false
    private var hudFollowPos = SpatialGameDockPose.DEFAULT_POS
    private var hudFollowYawDeg = 0f
    private var hudFollowHeadY = 1.55f

    // --- Interactive Floating Starlight Word Console in Memory Palace ---
    private var palaceConsoleRoot: Entity? = null
    private var grimoireBookId: String? = null
    private val grimoireGrabEntityIds = HashSet<Long>()
    private val grimoireExtraResources = ArrayList<Resource>()
    private var grimoirePos = Vector3(0f, 1.36f, -0.85f)
    private var grimoireYawDeg = 0f
    private var grimoireOpenEase = 0f
    private var grimoireUiVisible = false
    private var draggingGrimoire = false
    private var grimoireEnterJob: Job? = null
    private var grimoireExitJob: Job? = null
    private var isExitingPalace = false
    private var summonCounter = 0

    // Single-tap (pronounce with playback lock) vs Double-tap (open compact spatial action bar)
    private var lastCardTapWordId: String? = null
    private var lastCardTapEpochMs: Long = 0L

    private fun currentValidHeadPose(): Pair<Vector3, Pair<Float, Float>>? {
        val hmd = runCatching { if (hmdStarted) hmdProvider?.latestData?.hmdPose else null }.getOrNull()
            ?: return null
        val pWorld = hmd.position
        if (!pWorld.x.isFinite() || !pWorld.y.isFinite() || !pWorld.z.isFinite()) return null
        // Reject uninitialized zero-origin HMD pose before the first valid tracking sample arrives
        if ((abs(pWorld.x) < 1e-4f && abs(pWorld.y) < 1e-4f && abs(pWorld.z) < 1e-4f) || pWorld.y < 0.25f) return null
        val pLocal = worldToRootLocal(pWorld)
        val fwdWorld = hmd.rotation.rotateVector(Vector3(0f, 0f, -1f))
        val fwdLocal = worldDirToRootLocal(fwdWorld)
        val flatFwd = if (fwdLocal.x.isFinite() && fwdLocal.z.isFinite()) {
            val len = sqrt(fwdLocal.x * fwdLocal.x + fwdLocal.z * fwdLocal.z)
            if (len > 1e-3f) (fwdLocal.x / len) to (fwdLocal.z / len) else (0f to -1f)
        } else {
            0f to -1f
        }
        return pLocal to flatFwd
    }

    private fun currentHeadPos(): Vector3 {
        return currentValidHeadPose()?.first ?: Vector3(0f, 1.50f, 0f)
    }

    private fun currentHeadFlatForward(): Pair<Float, Float> {
        return currentValidHeadPose()?.second ?: (0f to -1f)
    }

    private fun yawFromPosToHead(pos: Vector3): Float {
        val head = currentHeadPos()
        val dx = head.x - pos.x
        val dz = head.z - pos.z
        if (dx * dx + dz * dz < 1e-4f) return grimoireYawDeg
        return (atan2(dx.toDouble(), dz.toDouble()) * 180.0 / PI).toFloat()
    }

    fun getGrimoirePagePanelPose(): Triple<Vector3, EulerAngles, Boolean> {
        return Triple(grimoirePos, EulerAngles(GRIMOIRE_PITCH_DEG, grimoireYawDeg, 0f), grimoireUiVisible)
    }

    fun getPalaceActionBarPose(wordId: String): Pair<Vector3, EulerAngles>? {
        val slot = anchorSlots.firstOrNull { it.record.wordId == wordId } ?: return null
        val yaw = slot.cardYawDeg
        // Strictly coplanar with the 3D card (0m forward Z offset) and seated cleanly below the card's
        // lowest bobbing bottom edge so the transparent panel quad never depth-clips the word card
        val pos = Vector3(
            x = slot.currentPos.x,
            y = (slot.currentPos.y - (0.115f * slot.currentScale + 0.068f)).coerceAtLeast(0.45f),
            z = slot.currentPos.z,
        )
        return pos to EulerAngles(0f, yaw, 0f)
    }

    /**
     * Positions the right-side word detail panel tightly adjacent to the right edge of the tapped
     * Memory Palace 3D word card, strictly coplanar with the card's exact [AnchorVisualSlot.cardYawDeg].
     */
    fun getPalaceWordDetailPose(wordId: String): Pair<Vector3, EulerAngles>? {
        val slot = anchorSlots.firstOrNull { it.record.wordId == wordId } ?: return null
        val yaw = slot.cardYawDeg
        val yawRad = yaw.toDouble() * PI / 180.0
        val towardX = sin(yawRad).toFloat()
        val towardZ = cos(yawRad).toFloat()
        val rightX = cos(yawRad).toFloat()
        val rightZ = -sin(yawRad).toFloat()
        // Tight flush adjacency: card half-width (~0.17m * scale) + compact 310dp panel half-width (~0.118m) + 1.7cm gap
        val rightOffset = (0.17f * slot.currentScale) + 0.135f
        val pos = Vector3(
            x = slot.currentPos.x + rightX * rightOffset,
            y = slot.currentPos.y.coerceIn(0.82f, 1.95f),
            z = slot.currentPos.z + rightZ * rightOffset,
        )
        return pos to EulerAngles(0f, yaw, 0f)
    }

    private fun ensurePalaceGrimoire(bookId: String) {
        if (palaceConsoleRoot != null && palaceConsoleRoot?.valid == true && grimoireBookId == bookId) {
            return
        }
        destroyPalaceGrimoire()

        // Lightweight invisible 3D root for summon/exit comet animations (UI console is now a native Planar window)
        val consoleRoot = Entity().apply {
            setName("palace_console_root")
            if (components.get<TransformComponent>() == null) {
                components.set(TransformComponent())
            }
        }
        rootEntity.addChild(consoleRoot)
        palaceConsoleRoot = consoleRoot
        grimoireBookId = bookId
        isExitingPalace = false
        grimoireOpenEase = 0f
        grimoireUiVisible = false

        // Hide existing spatial cards cleanly (scale + enabled=false) until their comets fly out from the console
        anchorSlots.forEach { slot ->
            slot.revealFactor = 0.001f
            slot.currentScale = 0.001f
            slot.built.root.takeIf { it.valid }?.apply {
                enabled = false
                components.get<TransformComponent>()
                    ?.setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
            }
        }

        grimoireEnterJob?.cancel()
        grimoireEnterJob = scope.launch(Dispatchers.Main.immediate) {
            // Wait up to 600ms for a genuine non-zero HMD pose so the console NEVER spawns underground at world origin
            var waitMs = 0L
            while (currentValidHeadPose() == null && waitMs < 600L && !disposed && palaceConsoleRoot === consoleRoot) {
                delay(16L)
                waitMs += 16L
            }
            if (disposed || palaceConsoleRoot !== consoleRoot) return@launch

            val head = currentHeadPos()
            val (fx, fz) = currentHeadFlatForward()
            val targetY = (head.y - 0.14f).coerceIn(0.85f, 1.95f)
            val startPos = Vector3(head.x + fx * 1.05f, targetY - 0.04f, head.z + fz * 1.05f)
            val targetPos = Vector3(head.x + fx * 0.85f, targetY, head.z + fz * 0.85f)
            grimoirePos = startPos
            grimoireYawDeg = yawFromPosToHead(targetPos)
            grimoireUiVisible = true
            applyGrimoireTransform()

            val flyDurMs = 300L
            val stepMs = 16L
            var tMs = 0L
            while (tMs < flyDurMs && !disposed && palaceConsoleRoot === consoleRoot) {
                val u = (tMs.toFloat() / flyDurMs).coerceIn(0f, 1f)
                val ease = 1f - (1f - u) * (1f - u) * (1f - u)
                grimoireOpenEase = ease
                grimoirePos = Vector3(
                    startPos.x + (targetPos.x - startPos.x) * ease,
                    startPos.y + (targetPos.y - startPos.y) * ease,
                    startPos.z + (targetPos.z - startPos.z) * ease,
                )
                grimoireYawDeg = yawFromPosToHead(grimoirePos)
                applyGrimoireTransform()
                delay(stepMs)
                tMs += stepMs
            }
            grimoirePos = targetPos
            grimoireYawDeg = yawFromPosToHead(grimoirePos)
            grimoireOpenEase = 1f
            grimoireUiVisible = true
            applyGrimoireTransform()

            val slotsSnapshot = anchorSlots.toList()
            for (slot in slotsSnapshot) {
                if (disposed || palaceConsoleRoot !== consoleRoot || isExitingPalace) break
                val origin = mindOriginPos()
                launchWordComet(from = origin, to = slot.currentPos, durationMs = 420L) {
                    slot.built.root.takeIf { it.valid }?.enabled = true
                    slot.revealFactor = 1f
                    slot.currentScale = 0.25f
                }
                delay(45L)
            }
        }
    }

    @MainThread
    fun recenterConsole() {
        if (disposed || isExitingPalace || palaceConsoleRoot == null) return
        val head = currentHeadPos()
        val (fx, fz) = currentHeadFlatForward()
        val targetY = (head.y - 0.14f).coerceIn(0.85f, 1.95f)
        grimoirePos = Vector3(head.x + fx * 0.85f, targetY, head.z + fz * 0.85f)
        grimoireYawDeg = yawFromPosToHead(grimoirePos)
        grimoireOpenEase = 1f
        grimoireUiVisible = true
        applyGrimoireTransform()
    }

    private fun destroyPalaceGrimoire() {
        grimoireEnterJob?.cancel()
        grimoireEnterJob = null
        grimoireExitJob?.cancel()
        grimoireExitJob = null
        palaceConsoleRoot?.let { destroyEntitySafely(it) }
        palaceConsoleRoot = null
        grimoireBookId = null
        grimoireGrabEntityIds.clear()
        grimoireExtraResources.asReversed().forEach { runCatching { it.close() } }
        grimoireExtraResources.clear()
        grimoireUiVisible = false
        draggingGrimoire = false
        isExitingPalace = false
        onGrimoirePoseUpdated?.invoke(grimoirePos, EulerAngles(GRIMOIRE_PITCH_DEG, grimoireYawDeg, 0f), false)
    }

    private fun applyGrimoireTransform() {
        val root = palaceConsoleRoot ?: return
        if (!root.valid) return
        root.components.get<TransformComponent>()?.apply {
            setPosition(grimoirePos)
            setEulerAngles(EulerAngles(GRIMOIRE_PITCH_DEG, grimoireYawDeg, 0f))
        }
        val (panelPos, panelRot, panelVis) = getGrimoirePagePanelPose()
        onGrimoirePoseUpdated?.invoke(panelPos, panelRot, panelVis)
    }

    private fun isGrimoireGrabEntity(entity: Entity): Boolean {
        var cur: Entity? = entity
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.id in grimoireGrabEntityIds) return true
            cur = if (cur.valid) cur.getParent() else null
            depth += 1
        }
        return false
    }

    @MainThread
    fun handleGrimoireDragStart(entity: Entity): Boolean {
        if (!interactivePalace || palaceConsoleRoot == null || isExitingPalace) return false
        if (!isGrimoireGrabEntity(entity)) return false
        draggingGrimoire = true
        return true
    }

    @MainThread
    fun handleGrimoireDrag(entity: Entity, dx: Float, dy: Float, dz: Float): Boolean {
        if (!interactivePalace || palaceConsoleRoot == null || isExitingPalace) return false
        if (!draggingGrimoire && !isGrimoireGrabEntity(entity)) return false
        draggingGrimoire = true
        val head = currentHeadPos()
        grimoirePos = Vector3(
            x = grimoirePos.x + dx,
            y = (grimoirePos.y + dy).coerceIn(0.35f, head.y + 0.80f),
            z = grimoirePos.z + dz,
        )
        grimoireYawDeg = yawFromPosToHead(grimoirePos)
        applyGrimoireTransform()
        return true
    }

    @MainThread
    fun handleGrimoireDragEnd() {
        draggingGrimoire = false
    }

    @MainThread
    fun triggerGrimoirePageFlip(forward: Boolean) {
        if (isExitingPalace) return
        if (latestState?.settings?.enableSpatialChimes != false) {
            runCatching { store.audioEngine.playPageTurnSound() }
        }
    }

    @MainThread
    fun summonWordFromBook(wordId: String) {
        if (disposed || isExitingPalace) return
        val head = currentHeadPos()
        val (fx, fz) = currentHeadFlatForward()
        val rx = -fz
        val rz = fx
        val spreadIdx = summonCounter++
        val lateral = ((spreadIdx % 5) - 2) * 0.24f
        val vertical = (((spreadIdx / 5) % 3) - 1) * 0.16f
        val targetPos = Vector3(
            x = head.x + fx * 0.92f + rx * lateral,
            y = (head.y - 0.02f + vertical).coerceIn(0.85f, 1.85f),
            z = head.z + fz * 0.92f + rz * lateral,
        )
        val origin = mindOriginPos()
        launchWordComet(from = origin, to = targetPos, durationMs = 420L) {
            store.registerPlacedPalaceAnchor(
                MemoryAnchorRecord(
                    anchorUuid = UUID.randomUUID().toString(),
                    wordId = wordId,
                    bookId = latestState?.settings?.selectedBookId.orEmpty(),
                    roomId = PalaceRoom.HOME_MR.roomId,
                    label = "魔法书召唤点",
                    x = targetPos.x,
                    y = targetPos.y,
                    z = targetPos.z,
                    placedAtMs = System.currentTimeMillis(),
                    isWallPinned = false,
                )
            )
        }
    }

    @MainThread
    fun retractWordToBook(wordId: String, markMastered: Boolean = false) {
        if (disposed) return
        val slot = anchorSlots.firstOrNull { it.record.wordId == wordId }
        val startPos = slot?.currentPos
        // Immediately hide the retracted card & close its floating action bar / detail panel
        if (slot != null) {
            slot.revealFactor = 0.001f
            slot.currentScale = 0.001f
            slot.built.root.takeIf { it.valid }?.enabled = false
        }
        store.dismissPalaceActionBar()
        store.dismissWordDetail()

        val commitRemoval = {
            if (markMastered) {
                store.markPalaceWordMasteredAndRetract(wordId)
            } else {
                store.removePalaceAnchor(wordId)
            }
        }

        if (startPos != null) {
            // Fly retracted word card straight back into the player's mind (forehead)
            val dst = mindOriginPos()
            launchWordComet(
                from = startPos,
                to = dst,
                durationMs = 420L,
                isRetract = true,
                onArrive = commitRemoval,
            )
        } else {
            commitRemoval()
        }
    }

    /**
     * Returns the player's mind / forehead origin point in stage-local coordinates so summoned
     * Memory Palace words burst out from the player's mind and retracted words fly back into it.
     */
    private fun mindOriginPos(): Vector3 {
        val head = currentHeadPos()
        val (fx, fz) = currentHeadFlatForward()
        return Vector3(
            x = head.x + fx * 0.24f,
            y = (head.y + 0.03f).coerceIn(0.60f, 2.30f),
            z = head.z + fz * 0.24f,
        )
    }

    @MainThread
    fun beginExitRitual(onFinished: () -> Unit) {
        if (disposed || isExitingPalace) return
        isExitingPalace = true
        grimoireEnterJob?.cancel()
        grimoireExitJob?.cancel()
        grimoireUiVisible = false
        grimoireOpenEase = 0f
        store.dismissPalaceActionBar()
        store.dismissWordDetail()
        applyGrimoireTransform()
        clearAnchorEntities()
        isExitingPalace = false
        onFinished()
    }

    private fun launchWordComet(
        from: Vector3,
        to: Vector3,
        durationMs: Long = 440L,
        isRetract: Boolean = false,
        onArrive: (() -> Unit)? = null,
    ) {
        if (disposed || !rootEntity.valid) {
            onArrive?.invoke()
            return
        }
        val localRes = ArrayList<Resource>(14)
        val trailSizes = if (isRetract) {
            floatArrayOf(0.025f, 0.019f, 0.015f, 0.011f, 0.008f, 0.0055f)
        } else {
            floatArrayOf(0.021f, 0.016f, 0.012f, 0.0085f, 0.006f)
        }
        val trailAlphas = if (isRetract) {
            floatArrayOf(1.0f, 0.85f, 0.65f, 0.45f, 0.28f, 0.15f)
        } else {
            floatArrayOf(0.98f, 0.76f, 0.52f, 0.30f, 0.16f)
        }
        val headColor = if (isRetract) Color4(0.82f, 0.98f, 1.0f, 1f) else Color4(1.0f, 0.97f, 0.82f, 1f)
        val tailColor = if (isRetract) Color4(0.28f, 0.82f, 1.0f, 1f) else Color4(1.0f, 0.84f, 0.38f, 1f)
        val trailNodes = ArrayList<Entity>(trailSizes.size)
        for (i in trailSizes.indices) {
            val mesh = MeshResource.createSphere(trailSizes[i]).also { localRes.add(it); ritualResources.add(it) }
            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(if (i == 0) headColor else tailColor)
                setOpacity(trailAlphas[i])
                setDepthWrite(false)
                setApplyToneMapping(false)
            }.also { localRes.add(it); ritualResources.add(it) }
            val ent = ModelEntity(mesh, mat).apply {
                setName("palace_comet_${System.nanoTime()}_$i")
                components.get<TransformComponent>()?.setPosition(from)
            }
            rootEntity.addChild(ent)
            activeRitualEntities.add(ent)
            trailNodes.add(ent)
        }

        val midY = maxOf(from.y, to.y) + 0.16f
        val ctrl = Vector3((from.x + to.x) * 0.5f, midY, (from.z + to.z) * 0.5f)
        fun evalArc(t: Float): Vector3 {
            val c = t.coerceIn(0f, 1f)
            val e = c * c * (3f - 2f * c)
            val inv = 1f - e
            return Vector3(
                x = inv * inv * from.x + 2f * inv * e * ctrl.x + e * e * to.x,
                y = inv * inv * from.y + 2f * inv * e * ctrl.y + e * e * to.y,
                z = inv * inv * from.z + 2f * inv * e * ctrl.z + e * e * to.z,
            )
        }

        var jobRef: Job? = null
        val job = scope.launch(Dispatchers.Main.immediate) {
            val stepMs = 16L
            var elapsed = 0L
            try {
                while (elapsed <= durationMs && !disposed) {
                    val baseT = (elapsed.toFloat() / durationMs).coerceIn(0f, 1f)
                    for (i in trailNodes.indices) {
                        val nodeT = (baseT - i * 0.055f).coerceIn(0f, 1f)
                        trailNodes[i].takeIf { it.valid }?.components?.get<TransformComponent>()
                            ?.setPosition(evalArc(nodeT))
                    }
                    delay(stepMs)
                    elapsed += stepMs
                }
                onArrive?.invoke()
            } finally {
                for (ent in trailNodes) {
                    activeRitualEntities.remove(ent)
                    destroyEntitySafely(ent)
                }
                for (r in localRes) {
                    ritualResources.remove(r)
                    runCatching { if (r.valid) r.close() }
                }
                jobRef?.let { activeRitualJobs.remove(it) }
            }
        }
        jobRef = job
        activeRitualJobs.add(job)
    }

    init {
        runCatching {
            if (rootEntity.valid) {
                rootContent.addEntity(rootEntity)
            }
        }
    }

    /**
     * Synchronizes visibility of pinned Sticky Notes (strictly for the active book) and any
     * active Sticky-Note pinning preview.
     */
    @MainThread
    fun setActive(
        showPalaceNotes: Boolean,
        state: EchoLociUiState,
        interactivePalace: Boolean = showPalaceNotes,
    ) {
        if (disposed || !rootEntity.valid) return
        latestState = state
        this.interactivePalace = interactivePalace

        val hasPendingPin = !state.pendingPinWordId.isNullOrBlank()
        val needsLoop = showPalaceNotes || hasPendingPin

        if (!needsLoop) {
            if (showingPalaceNotes || pendingPinBuilt != null) {
                deactivateAll()
            }
            return
        }

        val activeBookId = state.settings.selectedBookId
        val activeRoom = if (interactivePalace) state.settings.activePalaceRoom else PalaceRoom.HOME_MR
        val activeRoomAnchors = state.anchorsForCurrentBookInRoom(activeRoom)
        val pinRoom = state.pendingPinRoom
        val pinRoomAnchors = state.anchorsForCurrentBookInRoom(pinRoom)

        val needsPlaneTracking = (interactivePalace && activeRoom == PalaceRoom.HOME_MR) ||
            (hasPendingPin && pinRoom == PalaceRoom.HOME_MR)
        if (needsPlaneTracking) {
            startPlaneTrackingIfPermitted()
            restorePersistedWorldAnchorsIfNeeded(activeRoomAnchors)
        } else {
            stopPlaneTrackingIfOwned()
        }

        if (interactivePalace) {
            if (!hmdStarted) {
                startHmdTrackingSafely()
                updateHudFollowPose(dt = 0.016f, snapImmediate = true)
            }
        } else {
            stopHmdTrackingSafely()
            hudFollowInitialized = false
        }

        ensureAnimationLoopRunning()

        // 1. Sync Organizer 5-room volumetric containers OR active room sticky notes
        val inOrganizer = interactivePalace && state.palaceViewMode == PalaceViewMode.ORGANIZER
        val inRoomView = !inOrganizer && (!interactivePalace || state.palaceViewMode == PalaceViewMode.ROOM)

        if (showPalaceNotes && inOrganizer) {
            showingPalaceNotes = true
            if (anchorSlots.isNotEmpty()) {
                renderedBookId = null
                renderedRoomId = null
                renderedSnapshot = null
                clearAnchorEntities()
            }
            val nowMs = System.currentTimeMillis()
            val allBookAnchors = state.currentBookMemoryAnchors
            val nextOrgSnapshot = allBookAnchors.map { rec ->
                AnchorRenderSnapshot(
                    bookId = activeBookId,
                    roomId = rec.resolvedRoomId(),
                    wordId = rec.wordId,
                    x = rec.x,
                    y = rec.y,
                    z = rec.z,
                    isLowRetention = false,
                    noteStyle = rec.noteStyle,
                    noteColor = rec.noteColor,
                    isWallPinned = rec.isWallPinned,
                )
            }
            if (renderedViewMode != PalaceViewMode.ORGANIZER ||
                renderedBookId != activeBookId ||
                nextOrgSnapshot != renderedOrganizerSnapshot
            ) {
                renderedViewMode = PalaceViewMode.ORGANIZER
                renderedBookId = activeBookId
                renderedOrganizerSnapshot = nextOrgSnapshot
                rebuildOrganizerContainers(state, allBookAnchors)
            }
        } else {
            if (organizerBoxes.isNotEmpty() || organizerWords.isNotEmpty()) {
                clearOrganizerEntities()
            }
            renderedOrganizerSnapshot = null

            if (showPalaceNotes && inRoomView) {
                val wasHidden = !showingPalaceNotes || renderedViewMode != PalaceViewMode.ROOM
                showingPalaceNotes = true
                val nowMs = System.currentTimeMillis()
                val nextSnapshot = activeRoomAnchors.map { rec ->
                    val card = state.cardsById[rec.wordId]
                    val retrievability = if (card != null) {
                        scheduler.currentRetrievability(card, nowMs)
                    } else {
                        1.0
                    }
                    AnchorRenderSnapshot(
                        bookId = activeBookId,
                        roomId = activeRoom.roomId,
                        wordId = rec.wordId,
                        x = rec.x,
                        y = rec.y,
                        z = rec.z,
                        isLowRetention = retrievability < LOW_RETENTION_THRESHOLD,
                        noteStyle = rec.noteStyle,
                        noteColor = rec.noteColor,
                        isWallPinned = rec.isWallPinned,
                    )
                }
                if (wasHidden ||
                    renderedBookId != activeBookId ||
                    renderedRoomId != activeRoom.roomId ||
                    nextSnapshot != renderedSnapshot
                ) {
                    renderedViewMode = PalaceViewMode.ROOM
                    renderedBookId = activeBookId
                    renderedRoomId = activeRoom.roomId
                    renderedSnapshot = nextSnapshot
                    val willPlayEntrance = interactivePalace &&
                        (palaceConsoleRoot == null || palaceConsoleRoot?.valid != true || grimoireBookId != activeBookId)
                    rebuildPalaceAnchors(
                        state = state,
                        activeRoom = activeRoom,
                        anchors = activeRoomAnchors,
                        showGhostStations = interactivePalace,
                        nowMs = nowMs,
                        startHiddenForEntrance = willPlayEntrance,
                    )
                }
            } else if (showingPalaceNotes) {
                showingPalaceNotes = false
                renderedViewMode = state.palaceViewMode
                renderedBookId = null
                renderedRoomId = null
                renderedSnapshot = null
                clearAnchorEntities()
            }
        }

        if (interactivePalace && showPalaceNotes) {
            ensurePalaceGrimoire(activeBookId)
        } else {
            destroyPalaceGrimoire()
        }

        // 2. Sync interactive 3D Sticky-Note preview when user just clicked Star/Favorite
        syncPinPreview(state, pinRoom, pinRoomAnchors)
    }

    /**
     * Moves the live 3D Sticky-Note preview to preset or room landmark [slotHintIndex].
     */
    @MainThread
    fun snapPinPreviewToPreset(slotHintIndex: Int) {
        if (disposed || pendingPinWordId == null) return
        val room = latestState?.pendingPinRoom ?: pendingPinRoom
        val anchors = latestState?.anchorsForCurrentBookInRoom(room).orEmpty()
        val (label, pos) = resolvePlacementTarget(room, anchors, slotHintIndex)
        pendingPinPos = pos
        pendingPinLabel = label
        applyTransformFacingViewer(pendingPinBuilt?.root, pos)
    }

    /**
     * Commits the pending Sticky-Note pinning either at the user's dragged preview location
     * (`directInSpace = false`) or at an automatically spaced spatial spot (`directInSpace = true`).
     */
    @MainThread
    fun confirmPendingPin(directInSpace: Boolean) {
        if (disposed) return
        val wordId = pendingPinWordId ?: latestState?.pendingPinWordId ?: return
        val word = latestState?.allWordsById?.get(wordId) ?: return
        val targetRoom = latestState?.pendingPinRoom ?: pendingPinRoom
        val anchors = latestState?.anchorsForCurrentBookInRoom(targetRoom).orEmpty()
        val activeBookId = word.bookId.ifBlank { latestState?.settings?.selectedBookId.orEmpty() }

        val (targetLabel, targetPos) = if (directInSpace) {
            resolvePlacementTarget(targetRoom, anchors, slotHintIndex = -1)
        } else {
            pendingPinLabel to pendingPinPos
        }

        clearPinPreview()
        persistAndCompleteAnchor(
            word = word,
            bookId = activeBookId,
            room = targetRoom,
            label = targetLabel,
            targetPos = targetPos,
            forPendingPinFlow = true,
        )
    }

    /**
     * Places a spatial anchor for [word] directly in the active book's & room's Memory Palace.
     */
    @MainThread
    fun placeAnchorForWord(
        word: WordEntry,
        slotHintIndex: Int = -1,
        room: PalaceRoom = latestState?.settings?.activePalaceRoom ?: PalaceRoom.HOME_MR,
    ) {
        if (disposed || store.isObjectVisionWord(word.id)) return
        if (store.isCurrentBookPalaceFullFor(word.id, room)) {
            store.notifyPalaceFull(room)
            return
        }
        val existingAnchors = latestState?.anchorsForCurrentBookInRoom(room).orEmpty()
        val (targetLabel, targetPos) = resolvePlacementTarget(room, existingAnchors, slotHintIndex)
        val activeBookId = word.bookId.ifBlank { latestState?.settings?.selectedBookId.orEmpty() }
        selectedWordId = word.id
        persistAndCompleteAnchor(
            word = word,
            bookId = activeBookId,
            room = room,
            label = targetLabel,
            targetPos = targetPos,
            forPendingPinFlow = false,
        )
    }

    /**
     * Returns the placed 3D Sticky-Note root `Entity` for [wordId] in the currently rendered room,
     * allowing positional spatial speech to emanate directly from its pinned 3D coordinates.
     */
    @MainThread
    fun getAnchorEntity(wordId: String): Entity? {
        return anchorSlots.firstOrNull { it.record.wordId == wordId }?.built?.root
            ?.takeIf { it.valid }
    }

    /**
     * Highlights [wordId] inside the active Memory Palace room and pronounces it from that word's
     * pinned 3D spatial coordinates whenever Spatial Audio is enabled in Settings.
     */
    @MainThread
    fun focusAndSpeakPinnedWord(wordId: String, @Suppress("UNUSED_PARAMETER") includeMeaning: Boolean = false) {
        if (disposed) return
        selectedWordId = wordId
        val word = latestState?.allWordsById?.get(wordId) ?: return
        val slot = anchorSlots.firstOrNull { it.record.wordId == wordId }
        slot?.tapPulseBoost = 1.15f
        val slotRoot = slot?.built?.root?.takeIf { it.valid }
        val speed = latestState?.settings?.playbackSpeed ?: 1.0f
        store.audioEngine.speakWordDualVoiceWithMeaning(word, slotRoot, speed)
    }

    /**
     * Triggers the ceremonial 3D graduation ritual when a user marks a Memory Palace Sticky Note
     * as remembered & uncollected: ascending crystalline arpeggio, expanding twin halos, crystal
     * helix burst, and luminous 3D word ascending toward the user's mind before cleanly removing
     * the anchor.
     */
    @MainThread
    fun triggerRememberedGraduationRitual(wordId: String) {
        if (disposed || !rootEntity.valid) return
        val state = latestState
        val word = state?.allWordsById?.get(wordId)
        val matchingSlot = anchorSlots.firstOrNull { it.record.wordId == wordId }
        val anchorRecord = matchingSlot?.record
            ?: state?.currentBookMemoryAnchors?.firstOrNull { it.wordId == wordId }
        val startPos = anchorRecord?.let { Vector3(it.x, it.y, it.z) }
            ?: Vector3(0f, 1.35f, -1.25f)

        if (state?.settings?.enableSpatialChimes != false) {
            store.audioEngine.playPalaceGraduationChord(matchingSlot?.built?.root)
        }
        store.graduatePalaceWord(wordId)

        if (word != null) {
            launchGraduationRitualEffects(word, startPos)
        }
    }

    /**
     * Handles a spatial tap on an interactive 2D word card in `MEMORY_PALACE`:
     * - Single-tap: plays word audio once (locked while currently speaking to prevent rapid overlap).
     * - Double-tap (<= 420ms): toggles the compact spatial action bar beneath the card.
     */
    fun handleEntityTap(entity: Entity): Boolean {
        if (disposed || !interactivePalace || !entity.valid || isExitingPalace) return false
        val hit = resolveHitZone(entity) ?: return false
        val wordId = hit.first
        val word = latestState?.allWordsById?.get(wordId) ?: return false

        selectedWordId = wordId
        val slot = anchorSlots.firstOrNull { it.record.wordId == wordId }
        slot?.tapPulseBoost = 1.15f
        store.setSpatialSpeechAnchor(slot?.built?.root ?: entity)
        // Always ensure the tiny collapsed action icon is anchored beneath this card
        store.showPalaceActionBarFor(wordId)
        val curDetailId = latestState?.activeWordDetail?.entry?.id
        if (curDetailId == wordId) {
            // Re-tapping the same card keeps its detail panel open and replays pronunciation
            store.audioEngine.speakWordQuick(word, includeMeaning = false)
        } else {
            store.audioEngine.speakWordQuick(word, includeMeaning = false)
            store.openPalaceWordDetail(wordId)
        }
        return true
    }

    // --- Interactive Drag Handlers for Sticky-Note Pinning Preview ---

    @MainThread
    fun handlePinPreviewDragStart(entity: Entity): Boolean {
        val preview = pendingPinBuilt ?: return false
        if (!isEntityInBuiltNote(entity, preview)) return false
        pendingPinDragging = true
        return true
    }

    @MainThread
    fun handlePinPreviewDrag(entity: Entity, dx: Float, dy: Float, dz: Float): Boolean {
        val preview = pendingPinBuilt ?: return false
        if (!pendingPinDragging && !isEntityInBuiltNote(entity, preview)) return false
        pendingPinDragging = true
        pendingPinPos = clampSpatialPosition(
            Vector3(pendingPinPos.x + dx, pendingPinPos.y + dy, pendingPinPos.z + dz)
        )
        pendingPinLabel = "空间自由固定"
        applyTransformFacingViewer(preview.root, pendingPinPos)
        return true
    }

    @MainThread
    fun handlePinPreviewDragEnd() {
        pendingPinDragging = false
    }

    // --- Interactive Drag Handlers for Repositioning Existing Sticky Notes in Palace ---

    @MainThread
    fun handleAnchorDragStart(entity: Entity): Boolean {
        if (!interactivePalace || !entity.valid) return false
        if (latestState?.palaceViewMode == PalaceViewMode.ORGANIZER) {
            val orgWordId = resolveOrganizerWordId(entity) ?: return false
            draggingOrganizerWordId = orgWordId
            draggingOrganizerMoved = false
            selectedWordId = orgWordId
            return true
        }
        val wordId = resolveWordId(entity) ?: return false
        draggingSlotWordId = wordId
        draggingSlotMoved = false
        selectedWordId = wordId
        reopenDetailWordIdAfterDrag = if (latestState?.activeWordDetail?.entry?.id == wordId) {
            store.dismissWordDetail()
            wordId
        } else {
            null
        }
        reopenActionBarWordIdAfterDrag = if (latestState?.palaceActionBarWordId == wordId) {
            store.dismissPalaceActionBar()
            wordId
        } else {
            null
        }
        val activeRoom = latestState?.settings?.activePalaceRoom
        if (activeRoom != null && activeRoom.isVirtualRoom) {
            showDragSnapRings(activeRoom)
        }
        return true
    }

    @MainThread
    fun handleAnchorDrag(entity: Entity, dx: Float, dy: Float, dz: Float): Boolean {
        if (!interactivePalace) return false
        val orgId = draggingOrganizerWordId ?: if (latestState?.palaceViewMode == PalaceViewMode.ORGANIZER) {
            resolveOrganizerWordId(entity)
        } else {
            null
        }
        if (orgId != null) {
            val body = organizerWords.firstOrNull { it.wordId == orgId } ?: return false
            draggingOrganizerWordId = orgId
            if (abs(dx) + abs(dy) + abs(dz) > 0.002f) {
                draggingOrganizerMoved = true
            }
            body.pos = Vector3(
                x = (body.pos.x + dx).coerceIn(-1.75f, 1.75f),
                y = (body.pos.y + dy).coerceIn(0.72f, 1.92f),
                z = (body.pos.z + dz).coerceIn(-2.10f, -0.65f),
            )
            body.yawDeg = yawTowardViewer(body.pos)
            applyTransformFacingViewer(body.entity, body.pos)
            updateOrganizerDropHighlights(body.pos)
            return true
        }

        val wordId = draggingSlotWordId ?: resolveWordId(entity) ?: return false
        val slot = anchorSlots.firstOrNull { it.record.wordId == wordId } ?: return false
        draggingSlotWordId = wordId
        if (abs(dx) + abs(dy) + abs(dz) > 0.002f) {
            draggingSlotMoved = true
        }
        slot.currentPos = clampSpatialPosition(
            Vector3(slot.currentPos.x + dx, slot.currentPos.y + dy, slot.currentPos.z + dz)
        )
        slot.cardYawDeg = yawTowardViewer(slot.currentPos)
        applyTransformFacingViewer(slot.built.root, slot.currentPos)
        return true
    }

    @MainThread
    fun handleAnchorDragEnd() {
        val orgWordId = draggingOrganizerWordId
        if (orgWordId != null) {
            val moved = draggingOrganizerMoved
            draggingOrganizerWordId = null
            draggingOrganizerMoved = false
            resetOrganizerHighlights()
            if (!moved) return
            val body = organizerWords.firstOrNull { it.wordId == orgWordId } ?: return
            val targetBox = findContainingOrganizerBox(body.pos, margin = 0.12f)
            if (targetBox != null && targetBox.room != body.room) {
                val accepted = store.movePalaceAnchorToRoom(body.wordId, targetBox.room)
                if (accepted) {
                    body.room = targetBox.room
                    body.pos = clampIntoOrganizerBox(body.pos, targetBox)
                    applyTransformFacingViewer(body.entity, body.pos)
                    if (latestState?.settings?.enableSpatialChimes != false) {
                        store.audioEngine.playZeroGBounceChime(intensity = 0.85f, entity = body.entity)
                    }
                    return
                }
            }
            val homeBox = organizerBoxes.firstOrNull { it.room == body.room }
            if (homeBox != null) {
                body.pos = clampIntoOrganizerBox(body.pos, homeBox)
                applyTransformFacingViewer(body.entity, body.pos)
            }
            return
        }

        val wordId = draggingSlotWordId ?: return
        val didMove = draggingSlotMoved
        draggingSlotWordId = null
        draggingSlotMoved = false
        clearDragSnapRings()
        if (!didMove) return
        val slot = anchorSlots.firstOrNull { it.record.wordId == wordId } ?: return
        val activeRoom = latestState?.settings?.activePalaceRoom ?: PalaceRoom.HOME_MR
        var finalPos = slot.currentPos
        var pinLabel = if (activeRoom.isVirtualRoom) "${activeRoom.displayName}自由贴点" else "实景自由贴点"

        if (activeRoom.isVirtualRoom) {
            val snap = VIRTUAL_ROOM_20_SNAP_SLOTS.minByOrNull { distanceSq(it.pos, finalPos) }
            if (snap != null && distanceSq(snap.pos, finalPos) <= 0.28f * 0.28f) {
                finalPos = snap.pos
                pinLabel = snap.label
            }
        } else {
            val nearestPlane = detectedPlanes.values.minByOrNull {
                distanceSq(it.transform.position, finalPos)
            }
            if (nearestPlane != null && distanceSq(nearestPlane.transform.position, finalPos) <= 0.32f * 0.32f) {
                val p = nearestPlane.transform.position
                finalPos = if (nearestPlane.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD) {
                    Vector3(finalPos.x, (p.y + 0.14f).coerceIn(0.25f, 3.50f), finalPos.z)
                } else {
                    // Gently pull 4cm off the detected real-room wall toward the user without any world-box clamp
                    val head = currentHeadPos()
                    val tx = head.x - p.x
                    val tz = head.z - p.z
                    val tLen = sqrt(tx * tx + tz * tz).coerceAtLeast(1e-3f)
                    Vector3(finalPos.x + (tx / tLen) * 0.04f, finalPos.y, finalPos.z + (tz / tLen) * 0.04f)
                }
                pinLabel = if (nearestPlane.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD) {
                    "实景桌面 (${nearestPlane.semantics.name.lowercase()})"
                } else {
                    "实景墙面 (${nearestPlane.semantics.name.lowercase()})"
                }
            }
        }

        slot.currentPos = finalPos
        slot.cardYawDeg = yawTowardViewer(finalPos)
        applyTransformFacingViewer(slot.built.root, finalPos)
        // Do NOT mutate slot.record.isWallPinned = true here; let rebuildPalaceAnchors detect
        // isWallPinned false -> true and hot-swap the 3D card mesh to immediately display the 3D golden star!
        store.pinPalaceAnchorToWall(wordId, finalPos.x, finalPos.y, finalPos.z, pinLabel)

        val restoreActionId = reopenActionBarWordIdAfterDrag
        val restoreDetailId = reopenDetailWordIdAfterDrag
        reopenActionBarWordIdAfterDrag = null
        reopenDetailWordIdAfterDrag = null
        if (restoreActionId == wordId) {
            store.showPalaceActionBarFor(wordId)
        }
        if (restoreDetailId == wordId) {
            store.openPalaceWordDetail(wordId)
        }
    }

    /**
     * Releases all plane tracking subscriptions, entities, rituals, and primitive meshes.
     */
    @MainThread
    fun dispose() {
        if (disposed) return
        disposed = true

        deactivateAll()
        activeRitualJobs.toList().forEach { it.cancel() }
        activeRitualJobs.clear()
        activeRitualEntities.toList().forEach { destroyEntitySafely(it) }
        activeRitualEntities.clear()
        ritualResources.toList().forEach { runCatching { if (it.valid) it.close() } }
        ritualResources.clear()

        runCatching {
            if (rootEntity.valid) {
                rootContent.removeEntity(rootEntity)
                rootEntity.destroy(true)
            }
        }
        runCatching { sharedGhostRingMesh?.takeIf { it.valid }?.close() }
        sharedGhostRingMesh = null
    }

    private fun deactivateAll() {
        showingPalaceNotes = false
        interactivePalace = false
        renderedBookId = null
        renderedRoomId = null
        renderedViewMode = null
        renderedSnapshot = null
        renderedOrganizerSnapshot = null
        draggingSlotWordId = null
        draggingSlotMoved = false
        draggingOrganizerWordId = null
        draggingOrganizerMoved = false
        animationJob?.cancel()
        animationJob = null
        planeSubscriptionJob?.cancel()
        planeSubscriptionJob = null
        stopPlaneTrackingIfOwned()
        stopHmdTrackingSafely()
        hudFollowInitialized = false
        clearAnchorEntities()
        clearOrganizerEntities()
        clearDragSnapRings()
        clearPinPreview()
        isExitingPalace = false
        grimoireUiVisible = false
        destroyPalaceGrimoire()
        store.setSpatialSpeechAnchor(null)
        detectedPlanes.clear()
    }

    private fun startHmdTrackingSafely() {
        runCatching {
            if (hmdProvider == null) hmdProvider = HMDTrackingProvider()
            if (!hmdStarted && hmdProvider?.supportState == DataProvider.SupportState.SUPPORTED) {
                hmdProvider?.start()
                hmdStarted = true
            }
        }
    }

    private fun stopHmdTrackingSafely() {
        if (hmdStarted) {
            hmdStarted = false
            runCatching { hmdProvider?.stop() }
        }
    }

    fun getSpatialHudPose(): Pair<Vector3, EulerAngles> {
        if (hudFollowInitialized) {
            return hudFollowPos to EulerAngles(SpatialGameDockPose.PITCH_DEG, hudFollowYawDeg, 0f)
        }
        return SpatialGameDockPose.DEFAULT_POS to SpatialGameDockPose.DEFAULT_ROT
    }

    fun getSpatialToastPose(): Pair<Vector3, EulerAngles> {
        val (hudPos, hudRot) = getSpatialHudPose()
        return SpatialGameDockPose.computeToastPoseFromDock(
            dockPos = hudPos,
            dockYawDeg = hudRot.yaw,
            headY = hudFollowHeadY,
        )
    }

    private fun updateHudFollowPose(dt: Float, snapImmediate: Boolean = false) {
        val (p, flatFwd) = currentValidHeadPose() ?: return
        val (pos, rot) = SpatialGameDockPose.compute(
            headPos = p,
            rawForwardX = flatFwd.first,
            rawForwardZ = flatFwd.second,
            fallbackYawDeg = hudFollowYawDeg,
        )
        hudFollowHeadY = p.y
        hudFollowPos = pos
        hudFollowYawDeg = rot.yaw
        hudFollowInitialized = true
        onHudPoseUpdated?.invoke(pos, rot)
    }

    private fun syncPinPreview(
        state: EchoLociUiState,
        pinRoom: PalaceRoom,
        activeAnchors: List<MemoryAnchorRecord>,
    ) {
        val requestedId = state.pendingPinWordId
        if (requestedId.isNullOrBlank()) {
            if (pendingPinBuilt != null || pendingPinWordId != null) {
                clearPinPreview()
            }
            return
        }
        val roomChanged = pendingPinRoom != pinRoom
        if (requestedId == pendingPinWordId && !roomChanged && pendingPinBuilt?.root?.valid == true) {
            return
        }

        clearPinPreview()
        val entry = state.allWordsById[requestedId] ?: return
        val basePos = avoidOverlap(DEFAULT_PREVIEW_POS, activeAnchors)
        val built = StickyNote3DBuilder.buildStickyNoteEntity(
            textFactory = textFactory,
            wordId = entry.id,
            wordEntry = entry,
            fallbackLabel = entry.word,
            locationLabel = "${pinRoom.badgeIcon} ${pinRoom.displayName}",
            noteStyle = PalaceNoteStyle.FLOATING_CAPSULE,
            noteColor = PalaceNoteColor.PORCELAIN_GOLD,
            isDueForReview = false,
            isPreview = true,
            isSelected = true,
        )
        applyTransformFacingViewer(built.root, basePos)
        rootEntity.addChild(built.root)

        pendingPinWordId = entry.id
        pendingPinRoom = pinRoom
        pendingPinBuilt = built
        pendingPinPos = basePos
        pendingPinLabel = "${pinRoom.displayName}固定点"
        pendingPinDragging = false
    }

    private fun clearPinPreview() {
        val old = pendingPinBuilt
        pendingPinBuilt = null
        pendingPinWordId = null
        pendingPinDragging = false
        if (old != null) {
            destroyEntitySafely(old.root)
            old.ownedResources.asReversed().forEach { res -> runCatching { if (res.valid) res.close() } }
        }
    }

    private var worldAnchorsRestoredForBook: String? = null

    private fun worldToRootLocal(worldPos: Vector3): Vector3 {
        if (!rootEntity.valid) return worldPos
        val converted = runCatching {
            rootEntity.convertPositionFrom(worldPos, null)
        }.getOrNull()
        return if (converted != null &&
            converted.x.isFinite() && converted.y.isFinite() && converted.z.isFinite()
        ) {
            converted
        } else {
            worldPos
        }
    }

    private fun worldDirToRootLocal(worldDir: Vector3): Vector3 {
        val o = worldToRootLocal(Vector3(0f, 0f, 0f))
        val p = worldToRootLocal(worldDir)
        val dx = p.x - o.x
        val dy = p.y - o.y
        val dz = p.z - o.z
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
        return Vector3(dx / len, dy / len, dz / len)
    }

    private fun rootLocalToWorld(localPos: Vector3): Vector3 {
        if (!rootEntity.valid) return localPos
        val converted = runCatching {
            rootEntity.convertPositionTo(localPos, null)
        }.getOrNull()
        return if (converted != null &&
            converted.x.isFinite() && converted.y.isFinite() && converted.z.isFinite()
        ) {
            converted
        } else {
            localPos
        }
    }

    private fun restorePersistedWorldAnchorsIfNeeded(anchors: List<MemoryAnchorRecord>) {
        if (!hasSpatialDataPermission() || anchors.isEmpty()) return
        val bookKey = anchors.firstOrNull()?.bookId ?: return
        if (worldAnchorsRestoredForBook == bookKey) return
        worldAnchorsRestoredForBook = bookKey

        val uuids = anchors.mapNotNull { rec ->
            runCatching { UUID.fromString(rec.anchorUuid) }.getOrNull()
        }.toTypedArray()
        if (uuids.isEmpty()) return

        scope.launch(Dispatchers.Default) {
            try {
                val res = WorldTrackingManager.loadAnchor(uuids)
                if (res is WorldTrackingResult.Success && res.data != null) {
                    val loaded = res.data!!
                    if (loaded.isNotEmpty()) {
                        val poseByUuid = HashMap<String, Vector3>(loaded.size)
                        for (wa in loaded) {
                            val wp = wa.transform.position
                            if (wp.x.isFinite() && wp.y.isFinite() && wp.z.isFinite()) {
                                poseByUuid[wa.anchorUUID.toString()] = wp
                            }
                        }
                        if (poseByUuid.isNotEmpty()) {
                            kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                                if (disposed) return@withContext
                                for (slot in anchorSlots) {
                                    val worldP = poseByUuid[slot.record.anchorUuid] ?: continue
                                    val localP = worldToRootLocal(worldP)
                                    slot.currentPos = localP
                                    slot.record = slot.record.copy(x = localP.x, y = localP.y, z = localP.z)
                                }
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // No matching scanned room data yet: keep saved local fallback coordinates gracefully
            }
        }
    }

    private fun persistAndCompleteAnchor(
        word: WordEntry,
        bookId: String,
        room: PalaceRoom,
        label: String,
        targetPos: Vector3,
        forPendingPinFlow: Boolean,
    ) {
        scope.launch(Dispatchers.Default) {
            var resolvedUuid = UUID.randomUUID().toString()
            val resolvedLocalPos = targetPos

            if (room == PalaceRoom.HOME_MR && hasSpatialDataPermission()) {
                try {
                    val worldTargetPos = rootLocalToWorld(targetPos)
                    val result = WorldTrackingManager.createAnchor(
                        position = worldTargetPos,
                        rotation = EulerAngles(0f, 0f, 0f),
                        name = "echoloci_${bookId}_${word.id}",
                    )
                    if (result is WorldTrackingResult.Success && result.data != null) {
                        val anchor = result.data!!
                        resolvedUuid = anchor.anchorUUID.toString()
                    }
                } catch (_: Throwable) {
                    // Emulator / unpermitted fallback keeps chosen spatial coordinates persistently
                }
            }

            val record = MemoryAnchorRecord(
                wordId = word.id,
                anchorUuid = resolvedUuid,
                label = label,
                x = resolvedLocalPos.x,
                y = resolvedLocalPos.y,
                z = resolvedLocalPos.z,
                placedAtMs = System.currentTimeMillis(),
                bookId = bookId,
                roomId = room.roomId,
            )
            if (forPendingPinFlow) {
                store.completePinWordInSpace(record)
            } else {
                store.registerPlacedPalaceAnchor(record)
            }
        }
    }

    private fun startPlaneTrackingIfPermitted() {
        if (!hasSpatialDataPermission() || planeSubscriptionJob?.isActive == true) return
        planeSubscriptionJob = scope.launch(Dispatchers.Default) {
            try {
                val collectorJob = launch {
                    PlaneTrackingManager.anchorUpdates().collect { update ->
                        val anchor = update.anchor
                        val relevant = anchor.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD ||
                            anchor.planeOrientation == PlaneOrientation.VERTICAL
                        when (update.event) {
                            AnchorUpdate.Event.ADDED,
                            AnchorUpdate.Event.UPDATED,
                            AnchorUpdate.Event.LOADED -> {
                                if (relevant) {
                                    detectedPlanes[anchor.anchorUUID] = anchor
                                }
                            }
                            AnchorUpdate.Event.REMOVED -> detectedPlanes.remove(anchor.anchorUUID)
                            AnchorUpdate.Event.UNKNOWN -> Unit
                        }
                    }
                }

                if (PlaneTrackingManager.state != TrackingState.RUNNING) {
                    PlaneTrackingManager.start()
                    startedPlaneTracking = true
                }
                if (PlaneTrackingManager.state == TrackingState.RUNNING) {
                    val initial = PlaneTrackingManager.loadAllAnchors()
                    for (plane in initial) {
                        if (plane.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD ||
                            plane.planeOrientation == PlaneOrientation.VERTICAL
                        ) {
                            detectedPlanes[plane.anchorUUID] = plane
                        }
                    }
                }
                collectorJob.join()
            } catch (_: Throwable) {
                // Emulator fallback uses 70-slot arc presets cleanly
            }
        }
    }

    private fun rebuildPalaceAnchors(
        state: EchoLociUiState,
        activeRoom: PalaceRoom,
        anchors: List<MemoryAnchorRecord>,
        @Suppress("UNUSED_PARAMETER") showGhostStations: Boolean,
        nowMs: Long,
        startHiddenForEntrance: Boolean = false,
    ) {
        val cappedAnchors = anchors.take(activeRoom.maxAnchorsPerBook)

        // Fast zero-flash in-place hot-swap when only color/style/pin-state changed on existing cards
        if (anchorSlots.size == cappedAnchors.size &&
            anchorSlots.indices.all { i -> anchorSlots[i].record.wordId == cappedAnchors[i].wordId }
        ) {
            cappedAnchors.forEachIndexed { idx, record ->
                val oldSlot = anchorSlots[idx]
                val card = state.cardsById[record.wordId]
                val retrievability = if (card != null) scheduler.currentRetrievability(card, nowMs) else 1.0
                val isDue = retrievability < LOW_RETENTION_THRESHOLD
                val visualChanged = oldSlot.record.noteStyle != record.noteStyle ||
                    oldSlot.record.noteColor != record.noteColor ||
                    oldSlot.record.isWallPinned != record.isWallPinned ||
                    oldSlot.isDueForReview != isDue
                if (!visualChanged) {
                    oldSlot.record = record
                    return@forEachIndexed
                }
                val wordEntry = state.allWordsById[record.wordId]
                val newBuilt = StickyNote3DBuilder.buildStickyNoteEntity(
                    textFactory = textFactory,
                    wordId = record.wordId,
                    wordEntry = wordEntry,
                    fallbackLabel = record.label,
                    locationLabel = if (!record.isWallPinned) "✨ 待贴墙（捏合拖到墙面）" else record.label,
                    noteStyle = record.noteStyle,
                    noteColor = record.noteColor,
                    isDueForReview = isDue || !record.isWallPinned,
                    isPreview = !record.isWallPinned,
                    isSelected = record.wordId == selectedWordId,
                )
                val keepScale = (oldSlot.currentScale * oldSlot.tapPulseBoost).coerceAtLeast(0.01f)
                newBuilt.root.components.get<TransformComponent>()?.apply {
                    setPosition(oldSlot.currentPos)
                    setEulerAngles(EulerAngles(0f, oldSlot.cardYawDeg, 0f))
                    setScaleVector(Vector3(keepScale, keepScale, keepScale))
                }
                // Mount new entity BEFORE destroying old one so there is zero blank frame flash
                rootEntity.addChild(newBuilt.root)
                for (eid in oldSlot.built.hitEntityIds) entityIdToWordId.remove(eid)
                for (eid in oldSlot.built.wordHitEntityIds) wordHitEntityToWordId.remove(eid)
                for (eid in oldSlot.built.panelHitEntityIds) panelHitEntityToWordId.remove(eid)
                for (eid in newBuilt.hitEntityIds) entityIdToWordId[eid] = record.wordId
                for (eid in newBuilt.wordHitEntityIds) wordHitEntityToWordId[eid] = record.wordId
                for (eid in newBuilt.panelHitEntityIds) panelHitEntityToWordId[eid] = record.wordId

                anchorSlots[idx] = oldSlot.copy(
                    record = record,
                    wordEntry = wordEntry,
                    built = newBuilt,
                    isDueForReview = isDue,
                )
                destroyEntitySafely(oldSlot.built.root)
                oldSlot.built.ownedResources.asReversed().forEach { res -> runCatching { res.close() } }
            }
            return
        }

        clearAnchorEntities()
        clearDragSnapRings()

        cappedAnchors.forEachIndexed { idx, record ->
            val wordEntry = state.allWordsById[record.wordId]
            val card = state.cardsById[record.wordId]
            val retrievability = if (card != null) {
                scheduler.currentRetrievability(card, nowMs)
            } else {
                1.0
            }
            val isDue = retrievability < LOW_RETENTION_THRESHOLD
            val hasSavedCoords = record.x.isFinite() && record.y.isFinite() && record.z.isFinite() &&
                (abs(record.x) > 1e-4f || abs(record.y) > 1e-4f || abs(record.z) > 1e-4f)
            val pos = if (hasSavedCoords) {
                // Always preserve the exact summoned or previously saved real-room 3D coordinates
                Vector3(record.x, record.y, record.z)
            } else {
                val head = currentHeadPos()
                val (fx, fz) = currentHeadFlatForward()
                val rx = -fz
                val rz = fx
                val lateral = ((idx % 5) - 2) * 0.28f
                val vertical = (((idx / 5) % 3) - 1) * 0.18f
                Vector3(
                    x = head.x + fx * 1.12f + rx * lateral,
                    y = (head.y - 0.04f + vertical).coerceIn(0.65f, 2.20f),
                    z = head.z + fz * 1.12f + rz * lateral,
                )
            }

            val built = StickyNote3DBuilder.buildStickyNoteEntity(
                textFactory = textFactory,
                wordId = record.wordId,
                wordEntry = wordEntry,
                fallbackLabel = record.label,
                locationLabel = if (!record.isWallPinned) "✨ 待贴墙（捏合拖到墙面）" else record.label,
                noteStyle = record.noteStyle,
                noteColor = record.noteColor,
                isDueForReview = isDue || !record.isWallPinned,
                isPreview = !record.isWallPinned,
                isSelected = record.wordId == selectedWordId,
            )
            applyTransformFacingViewer(built.root, pos)
            if (startHiddenForEntrance) {
                built.root.enabled = false
                built.root.components.get<TransformComponent>()
                    ?.setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
            }
            rootEntity.addChild(built.root)

            for (eid in built.hitEntityIds) {
                entityIdToWordId[eid] = record.wordId
            }
            for (eid in built.wordHitEntityIds) {
                wordHitEntityToWordId[eid] = record.wordId
            }
            for (eid in built.panelHitEntityIds) {
                panelHitEntityToWordId[eid] = record.wordId
            }

            anchorSlots.add(
                AnchorVisualSlot(
                    record = record,
                    wordEntry = wordEntry,
                    built = built,
                    isDueForReview = isDue,
                    currentPos = pos,
                    cardYawDeg = yawTowardViewer(pos),
                    currentScale = if (startHiddenForEntrance) 0.001f else 1.0f,
                    revealFactor = if (startHiddenForEntrance) 0.001f else 1.0f,
                )
            )
        }
    }

    private fun showDragSnapRings(room: PalaceRoom) {
        clearDragSnapRings()
        if (!room.isVirtualRoom || !rootEntity.valid) return
        val ghostMesh = sharedGhostRingMesh ?: MeshResource.createTorus(0.068f, 0.060f).apply {
            toGlobal()
            sharedGhostRingMesh = this
        }
        val ghostMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.45f, 0.88f, 1.0f, 1f))
            setOpacity(0.38f)
            setDepthWrite(false)
        }
        dragSnapGhostResources.add(ghostMat)

        for (slot in VIRTUAL_ROOM_20_SNAP_SLOTS) {
            val ring = ModelEntity(ghostMesh, ghostMat).apply {
                setName("palace_drag_snap_${slot.label}")
                applyTransformFacingViewer(this, slot.pos)
            }
            rootEntity.addChild(ring)
            dragSnapGhostEntities.add(ring)
        }
    }

    private fun clearDragSnapRings() {
        for (ent in dragSnapGhostEntities) {
            destroyEntitySafely(ent)
        }
        dragSnapGhostEntities.clear()
        for (res in dragSnapGhostResources) {
            runCatching { if (res.valid) res.close() }
        }
        dragSnapGhostResources.clear()
    }

    private fun rebuildOrganizerContainers(
        state: EchoLociUiState,
        allBookAnchors: List<MemoryAnchorRecord>,
    ) {
        clearOrganizerEntities()
        if (!rootEntity.valid) return

        val rooms = PalaceRoom.entries
        val radiusM = 1.48f
        val halfSize = Vector3(0.24f, 0.26f, 0.18f)
        val boxMesh = MeshResource.createBox(
            BoxOption(Vector3(halfSize.x * 2f, halfSize.y * 2f, halfSize.z * 2f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setCornerRadius(0.028f)
        )
        val boxResources = ArrayList<Resource>()
        boxResources.add(boxMesh)

        val labelStyle = Text3DStyle(
            textSizePx = 76f,
            depthMeters = 0.018f,
            scaleMeters = 0.00105f,
            faceColor = Color4(0.96f, 0.98f, 1.0f, 1f),
            faceEmissiveColor = Color4(0.55f, 0.82f, 1.0f, 1f),
            faceEmissiveIntensity = 0.25f,
            sideColor = Color4(0.28f, 0.42f, 0.65f, 1f),
            accentGlowColor = COLOR_GOLD_GLOW,
        )

        rooms.forEachIndexed { idx, room ->
            val deg = -54f + idx * 27f
            val rad = Math.toRadians(deg.toDouble())
            val center = Vector3(
                x = (radiusM * sin(rad)).toFloat(),
                y = 1.32f,
                z = (-radiusM * cos(rad)).toFloat(),
            )
            val count = allBookAnchors.count { it.resolvedRoomId() == room.roomId }
            val tint = ORGANIZER_ROOM_COLORS[idx % ORGANIZER_ROOM_COLORS.size]
            val glassMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(tint)
                setOpacity(0.16f)
                setDepthWrite(false)
                setCullingMode(MaterialCullingMode.BACK)
            }
            boxResources.add(glassMat)

            val boxEntity = ModelEntity(boxMesh, glassMat).apply {
                setName("organizer_room_box_${room.roomId}")
                applyTransformFacingViewer(this, center)
            }
            rootEntity.addChild(boxEntity)

            val labelCreated = textFactory.createWordEntity(
                text = "${room.badgeIcon} ${room.displayName} ($count/20)",
                style = labelStyle,
                interactable = false,
            )
            val labelEntity = labelCreated?.first?.also { ent ->
                val labelPos = Vector3(center.x, center.y + halfSize.y + 0.09f, center.z)
                applyTransformFacingViewer(ent, labelPos)
                rootEntity.addChild(ent)
            }

            organizerBoxes.add(
                OrganizerRoomBox(
                    room = room,
                    center = center,
                    halfSize = halfSize,
                    boxEntity = boxEntity,
                    highlightMat = glassMat,
                    labelEntity = labelEntity,
                    ownedResources = if (idx == 0) boxResources else mutableListOf(),
                )
            )
        }

        // Instantiate zero-G 3D English words inside their respective room volumetric containers
        for (box in organizerBoxes) {
            val roomRecords = allBookAnchors
                .filter { it.resolvedRoomId() == box.room.roomId }
                .take(box.room.maxAnchorsPerBook)
            roomRecords.forEachIndexed { wIdx, rec ->
                val entry = state.allWordsById[rec.wordId]
                val wordText = entry?.word ?: rec.label
                val len = wordText.length.coerceAtLeast(1)
                val wordScale = if (len <= 7) 0.00105f else (0.00105f * 7f / len).coerceAtLeast(0.00056f)
                val wordStyle = Text3DStyle(
                    textSizePx = 74f,
                    depthMeters = 0.024f,
                    scaleMeters = wordScale,
                    faceColor = Color4(1.0f, 0.96f, 0.84f, 1f),
                    faceEmissiveColor = Color4(0.95f, 0.78f, 0.35f, 1f),
                    faceEmissiveIntensity = 0.24f,
                    sideColor = Color4(0.32f, 0.42f, 0.68f, 1f),
                    accentGlowColor = COLOR_GOLD_GLOW,
                )
                val created = textFactory.createWordEntity(
                    text = wordText,
                    style = wordStyle,
                    interactable = true,
                ) ?: return@forEachIndexed
                val ent = created.first
                val rx = (Random.nextFloat() * 2f - 1f) * (box.halfSize.x - 0.07f)
                val ry = (Random.nextFloat() * 2f - 1f) * (box.halfSize.y - 0.07f)
                val rz = (Random.nextFloat() * 2f - 1f) * (box.halfSize.z - 0.06f)
                val initPos = Vector3(box.center.x + rx, box.center.y + ry, box.center.z + rz)
                applyTransformFacingViewer(ent, initPos)
                rootEntity.addChild(ent)
                registerOrganizerHierarchy(ent, rec.wordId)

                organizerWords.add(
                    OrganizerWordBody(
                        wordId = rec.wordId,
                        wordText = wordText,
                        room = box.room,
                        entity = ent,
                        ownedResources = ArrayList(0),
                        pos = initPos,
                        vel = Vector3(
                            x = (Random.nextFloat() - 0.5f) * 0.14f,
                            y = (Random.nextFloat() - 0.5f) * 0.14f,
                            z = (Random.nextFloat() - 0.5f) * 0.10f,
                        ),
                        yawDeg = yawTowardViewer(initPos),
                        bobPhase = wIdx * 0.65f,
                    )
                )
            }
        }
    }

    private fun clearOrganizerEntities() {
        for (w in organizerWords) {
            destroyEntitySafely(w.entity)
            w.ownedResources.forEach { res -> runCatching { if (res.valid) res.close() } }
        }
        organizerWords.clear()
        organizerEntityIdToWordId.clear()

        for (box in organizerBoxes) {
            destroyEntitySafely(box.boxEntity)
            destroyEntitySafely(box.labelEntity)
            box.ownedResources.forEach { res -> runCatching { if (res.valid) res.close() } }
        }
        organizerBoxes.clear()
    }

    private fun registerOrganizerHierarchy(entity: Entity, wordId: String) {
        organizerEntityIdToWordId[entity.id] = wordId
        runCatching {
            if (entity.valid) {
                for (child in entity.getChildren()) {
                    registerOrganizerHierarchy(child, wordId)
                }
            }
        }
    }

    private fun resolveOrganizerWordId(entity: Entity): String? {
        var current: Entity? = entity
        var depth = 0
        while (current != null && depth < 10) {
            val id = organizerEntityIdToWordId[current.id]
            if (id != null) return id
            current = runCatching {
                if (current!!.valid) current!!.getParent() else null
            }.getOrNull()
            depth++
        }
        return null
    }

    private fun findContainingOrganizerBox(pos: Vector3, margin: Float): OrganizerRoomBox? {
        return organizerBoxes.firstOrNull { box ->
            abs(pos.x - box.center.x) <= box.halfSize.x + margin &&
                abs(pos.y - box.center.y) <= box.halfSize.y + margin &&
                abs(pos.z - box.center.z) <= box.halfSize.z + margin
        }
    }

    private fun clampIntoOrganizerBox(pos: Vector3, box: OrganizerRoomBox): Vector3 = Vector3(
        x = pos.x.coerceIn(box.center.x - box.halfSize.x + 0.06f, box.center.x + box.halfSize.x - 0.06f),
        y = pos.y.coerceIn(box.center.y - box.halfSize.y + 0.06f, box.center.y + box.halfSize.y - 0.06f),
        z = pos.z.coerceIn(box.center.z - box.halfSize.z + 0.05f, box.center.z + box.halfSize.z - 0.05f),
    )

    private fun updateOrganizerDropHighlights(pos: Vector3) {
        val target = findContainingOrganizerBox(pos, margin = 0.12f)
        for (box in organizerBoxes) {
            runCatching {
                if (box.highlightMat.valid) {
                    box.highlightMat.setOpacity(if (box === target) 0.42f else 0.16f)
                }
            }
        }
    }

    private fun resetOrganizerHighlights() {
        for (box in organizerBoxes) {
            runCatching {
                if (box.highlightMat.valid) {
                    box.highlightMat.setOpacity(0.16f)
                }
            }
        }
    }

    private fun launchGraduationRitualEffects(word: WordEntry, originPos: Vector3) {
        val ritualRoot = Entity().apply {
            setName("palace_graduation_ritual_${word.id}")
            components.get<TransformComponent>()?.setPosition(originPos)
        }
        rootEntity.addChild(ritualRoot)
        activeRitualEntities.add(ritualRoot)

        val localResources = ArrayList<Resource>()
        fun <T : Resource> ownLocal(r: T): T {
            localResources.add(r)
            ritualResources.add(r)
            return r
        }

        // Expanding twin golden/mint ceremony halos
        val ringMesh = ownLocal(MeshResource.createTorus(0.16f, 0.145f))
        val ringGoldMat = ownLocal(UnlitMaterial.create(BlendingMode.TRANSPARENT)).apply {
            setBaseColor(Color4(1.0f, 0.84f, 0.36f, 1f))
            setOpacity(0.92f)
            setDepthWrite(false)
        }
        val ringMintMat = ownLocal(UnlitMaterial.create(BlendingMode.TRANSPARENT)).apply {
            setBaseColor(Color4(0.32f, 0.92f, 0.72f, 1f))
            setOpacity(0.85f)
            setDepthWrite(false)
        }
        val ringOuter = ModelEntity(ringMesh, ringGoldMat).apply {
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(28f, 0f, 0f))
        }
        val ringInner = ModelEntity(ringMesh, ringMintMat).apply {
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(-42f, 20f, 0f))
        }
        ritualRoot.addChild(ringOuter)
        ritualRoot.addChild(ringInner)

        // 10 ascending spiral crystal motes
        val moteMesh = ownLocal(
            MeshResource.createBox(
                BoxOption(Vector3(0.018f, 0.018f, 0.018f))
                    .setTopology(PrimitiveBoxTopology.STANDARD)
                    .setCornerRadius(0.003f)
            )
        )
        val moteMat = ownLocal(PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT)).apply {
            setBaseColor(Color4(1.0f, 0.92f, 0.56f, 1f))
            setEmissiveColor(Color4(0.95f, 0.72f, 0.22f, 1f))
            setOpacity(0.92f)
            setDepthWrite(false)
        }
        val motes = (0 until 10).map { idx ->
            ModelEntity(moteMesh, moteMat).also { m ->
                m.components.get<TransformComponent>()?.setEulerAngles(EulerAngles(45f, idx * 36f, 0f))
                ritualRoot.addChild(m)
            }
        }

        // Luminous extruded 3D word ascending out of the sticky note toward the user's mind
        val wordStyle = Text3DStyle(
            depthMeters = 0.032f,
            scaleMeters = adaptiveCeremonyScale(word.word),
            faceColor = Color4(1.0f, 0.98f, 0.92f, 1f),
            faceEmissiveColor = Color4(1.0f, 0.94f, 0.78f, 1f),
            faceEmissiveIntensity = 0.24f,
            sideColor = Color4(0.28f, 0.24f, 0.18f, 1f),
            sideEmissiveIntensity = 0.0f,
            accentGlowColor = COLOR_GOLD_GLOW,
            metallic = 0.58f,
            roughness = 0.22f,
            sideMetallic = 0.88f,
            sideRoughness = 0.30f,
        )
        val risingWord = textFactory.createWordEntity(
            text = word.word,
            style = wordStyle,
            interactable = false,
        )?.first?.also { wEntity ->
            wEntity.components.get<TransformComponent>()?.setPosition(Vector3(0f, 0.04f, 0.03f))
            ritualRoot.addChild(wEntity)
        }

        var jobRef: Job? = null
        val job = scope.launch(Dispatchers.Main.immediate) {
            try {
                val steps = 76 // ~1.22 seconds at 60Hz
                val ctrlLocal = Vector3(
                    x = -originPos.x * 0.45f,
                    y = 0.36f,
                    z = (FOREHEAD_TARGET_POS.z - originPos.z) * 0.45f,
                )
                val targetLocal = Vector3(
                    x = FOREHEAD_TARGET_POS.x - originPos.x,
                    y = FOREHEAD_TARGET_POS.y - originPos.y,
                    z = FOREHEAD_TARGET_POS.z - originPos.z,
                )

                for (step in 1..steps) {
                    if (!isActive || disposed || !ritualRoot.valid) break
                    val u = step.toFloat() / steps.toFloat()
                    val ringScale = 0.32f + 2.15f * (1f - (1f - u) * (1f - u))
                    val ringOpacity = ((1f - u) * 1.15f).coerceIn(0f, 1f)

                    ringOuter.components.get<TransformComponent>()?.apply {
                        setScaleVector(Vector3(ringScale, ringScale, ringScale))
                        setEulerAngles(EulerAngles(28f, u * 280f, u * 60f))
                    }
                    ringGoldMat.setOpacity(ringOpacity * 0.9f)

                    val innerScale = ringScale * 0.78f
                    ringInner.components.get<TransformComponent>()?.apply {
                        setScaleVector(Vector3(innerScale, innerScale, innerScale))
                        setEulerAngles(EulerAngles(-42f, -u * 340f, 0f))
                    }
                    ringMintMat.setOpacity(ringOpacity * 0.8f)

                    motes.forEachIndexed { idx, mote ->
                        val angle = idx * (2.0 * PI / motes.size) + u * 4.8
                        val radius = 0.08f + 0.26f * sin(u * PI).toFloat()
                        val yLift = 0.48f * u + idx * 0.015f
                        mote.components.get<TransformComponent>()?.apply {
                            setPosition(
                                Vector3(
                                    x = (radius * cos(angle)).toFloat(),
                                    y = yLift,
                                    z = (radius * sin(angle)).toFloat(),
                                )
                            )
                            val ms = ((1f - u) * 1.25f).coerceAtLeast(0.05f)
                            setScaleVector(Vector3(ms, ms, ms))
                        }
                    }
                    moteMat.setOpacity(((1f - u) * 1.2f).coerceIn(0f, 1f))

                    if (risingWord != null && risingWord.valid) {
                        if (u < 0.28f) {
                            // Phase 1: Detach upward & bloom joyfully above the sticky note
                            val liftU = u / 0.28f
                            val scaleW = 0.85f + 0.35f * sin(liftU * PI * 0.5).toFloat()
                            risingWord.components.get<TransformComponent>()?.apply {
                                setPosition(Vector3(0f, 0.04f + 0.14f * liftU, 0.03f))
                                setEulerAngles(EulerAngles(0f, 18f * liftU, 0f))
                                setScaleVector(Vector3(scaleW, scaleW, scaleW))
                            }
                        } else {
                            // Phase 2: Arc smoothly into forehead mind orb while respecting z >= -0.55f
                            val flightU = ((u - 0.28f) / 0.72f).coerceIn(0f, 0.96f)
                            val eased = flightU * flightU * (3f - 2f * flightU)
                            val startFly = Vector3(0f, 0.18f, 0.03f)
                            val inv = 1f - eased
                            val pos = Vector3(
                                x = inv * inv * startFly.x + 2f * inv * eased * ctrlLocal.x + eased * eased * targetLocal.x,
                                y = inv * inv * startFly.y + 2f * inv * eased * ctrlLocal.y + eased * eased * targetLocal.y,
                                z = inv * inv * startFly.z + 2f * inv * eased * ctrlLocal.z + eased * eased * targetLocal.z,
                            )
                            if (originPos.z + pos.z >= EYE_SAFETY_Z_LIMIT) {
                                risingWord.enabled = false
                            } else {
                                val ws = 1.20f * (1f - 0.78f * eased)
                                risingWord.components.get<TransformComponent>()?.apply {
                                    setPosition(pos)
                                    setEulerAngles(EulerAngles(10f * sin(PI * eased).toFloat(), 18f + 220f * eased, 0f))
                                    setScaleVector(Vector3(ws, ws, ws))
                                }
                            }
                        }
                    }

                    delay(16L)
                }
            } finally {
                activeRitualEntities.remove(ritualRoot)
                destroyEntitySafely(ritualRoot)
                localResources.asReversed().forEach { res ->
                    ritualResources.remove(res)
                    runCatching { if (res.valid) res.close() }
                }
                jobRef?.let { activeRitualJobs.remove(it) }
            }
        }
        jobRef = job
        activeRitualJobs.add(job)
    }

    private fun ensureAnimationLoopRunning() {
        if (animationJob?.isActive == true) return
        animationJob = scope.launch(Dispatchers.Main.immediate) {
            var elapsedSec = 0f
            val stepMs = 16L
            while (isActive && !disposed && (showingPalaceNotes || pendingPinWordId != null)) {
                elapsedSec += stepMs / 1000f

                // Animate pinning preview gently unless user is actively dragging it
                val preview = pendingPinBuilt
                if (preview != null && preview.root.valid && !pendingPinDragging) {
                    val bob = 0.008f * sin(elapsedSec * 2.4f)
                    val yawToViewer = yawTowardViewer(pendingPinPos)
                    val sway = 2.2f * sin(elapsedSec * 1.1f)
                    preview.root.components.get<TransformComponent>()?.apply {
                        setPosition(Vector3(pendingPinPos.x, pendingPinPos.y + bob, pendingPinPos.z))
                        setEulerAngles(EulerAngles(0f, yawToViewer + sway, 0f))
                    }
                }

                // Animate Organizer zero-G words gently inside each volumetric room container
                val dt = stepMs / 1000f
                if (interactivePalace) {
                    updateHudFollowPose(dt)
                }
                for (w in organizerWords) {
                    if (!w.entity.valid || w.wordId == draggingOrganizerWordId) continue
                    val box = organizerBoxes.firstOrNull { it.room == w.room } ?: continue
                    val minX = box.center.x - box.halfSize.x + 0.06f
                    val maxX = box.center.x + box.halfSize.x - 0.06f
                    val minY = box.center.y - box.halfSize.y + 0.06f
                    val maxY = box.center.y + box.halfSize.y - 0.06f
                    val minZ = box.center.z - box.halfSize.z + 0.05f
                    val maxZ = box.center.z + box.halfSize.z - 0.05f

                    var nx = w.pos.x + w.vel.x * dt
                    var ny = w.pos.y + w.vel.y * dt
                    var nz = w.pos.z + w.vel.z * dt
                    var vx = w.vel.x
                    var vy = w.vel.y
                    var vz = w.vel.z

                    if (nx < minX) { nx = minX; vx = abs(vx) } else if (nx > maxX) { nx = maxX; vx = -abs(vx) }
                    if (ny < minY) { ny = minY; vy = abs(vy) } else if (ny > maxY) { ny = maxY; vy = -abs(vy) }
                    if (nz < minZ) { nz = minZ; vz = abs(vz) } else if (nz > maxZ) { nz = maxZ; vz = -abs(vz) }

                    w.pos = Vector3(nx, ny, nz)
                    w.vel = Vector3(vx, vy, vz)
                    w.yawDeg = yawTowardViewer(w.pos) + 4f * sin(elapsedSec * 1.1f + w.bobPhase)
                    w.entity.components.get<TransformComponent>()?.apply {
                        setPosition(w.pos)
                        setEulerAngles(EulerAngles(0f, w.yawDeg, 0f))
                    }
                }

                // Keep floating Starlight Word Console horizontally facing the user even when walking around
                if (palaceConsoleRoot != null && !draggingGrimoire && !isExitingPalace && grimoireOpenEase >= 0.99f) {
                    val targetYaw = yawFromPosToHead(grimoirePos)
                    var deltaYaw = (targetYaw - grimoireYawDeg) % 360f
                    if (deltaYaw > 180f) deltaYaw -= 360f
                    if (deltaYaw < -180f) deltaYaw += 360f
                    if (abs(deltaYaw) > 0.4f) {
                        grimoireYawDeg += deltaYaw * 0.22f
                        applyGrimoireTransform()
                    }
                }

                // Animate persistent Memory Palace sticky notes gently
                anchorSlots.forEachIndexed { idx, slot ->
                    if (!slot.built.root.valid) return@forEachIndexed
                    val isDraggingThis = (slot.record.wordId == draggingSlotWordId)
                    val isSelected = slot.record.wordId == selectedWordId
                    val isUnpinned = !slot.record.isWallPinned
                    val breathe = if (isUnpinned) (1f + 0.05f * sin(elapsedSec * 2.8f + idx)).toFloat() else 1.0f
                    val targetScale = (if (isSelected) 1.08f else 1.0f) * breathe * slot.revealFactor
                    slot.currentScale += (targetScale - slot.currentScale) * 0.20f
                    slot.tapPulseBoost += (1.0f - slot.tapPulseBoost) * 0.18f
                    val finalScale = (slot.currentScale * slot.tapPulseBoost).coerceAtLeast(0.001f)

                    if (!isDraggingThis) {
                        val bobAmp = if (isUnpinned) 0.018f else if (slot.isDueForReview) 0.011f else 0.005f
                        val bobFreq = if (isUnpinned) 2.2f else if (slot.isDueForReview) 2.5f else 1.35f
                        val bobOffset = bobAmp * sin(elapsedSec * bobFreq + idx * 0.85f)
                        val driftX = if (isUnpinned) 0.012f * cos(elapsedSec * 1.1f + idx) else 0f
                        slot.built.root.components.get<TransformComponent>()?.apply {
                            setPosition(
                                Vector3(
                                    slot.currentPos.x + driftX,
                                    slot.currentPos.y + bobOffset,
                                    slot.currentPos.z,
                                )
                            )
                            setScaleVector(Vector3(finalScale, finalScale, finalScale))
                        }
                    } else {
                        slot.built.root.components.get<TransformComponent>()?.setScaleVector(
                            Vector3(1.08f, 1.08f, 1.08f)
                        )
                    }
                }
                delay(stepMs)
            }
        }
    }

    private fun resolvePlacementTarget(
        room: PalaceRoom,
        existingAnchors: List<MemoryAnchorRecord>,
        slotHintIndex: Int,
    ): Pair<String, Vector3> {
        val roomPresets = ROOM_PEDESTALS[room] ?: VIRTUAL_PEDESTALS
        if (slotHintIndex >= 0) {
            val preset = roomPresets[slotHintIndex % roomPresets.size]
            val offsetPos = avoidOverlap(preset.pos, existingAnchors)
            return preset.label to offsetPos
        }

        // 1. Real detected MR surfaces strictly when pinning inside physical MR HOME_MR
        if (room == PalaceRoom.HOME_MR) {
            val usablePlanes = detectedPlanes.values
                .filter { plane ->
                    val p = plane.transform.position
                    p.z in -2.35f..-0.68f && abs(p.x) <= 1.25f && p.y in 0.55f..1.88f
                }
                .sortedWith(
                    compareBy<PlaneAnchor>(
                        { it.planeOrientation != PlaneOrientation.HORIZONTAL_UPWARD },
                        { abs(it.transform.position.x) + abs(it.transform.position.z + 1.35f) },
                    )
                )

            for (plane in usablePlanes) {
                val base = plane.transform.position
                val candidate = if (plane.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD) {
                    Vector3(base.x, (base.y + 0.14f).coerceIn(0.75f, 1.72f), base.z)
                } else {
                    Vector3(base.x, base.y.coerceIn(0.95f, 1.75f), base.z + 0.06f)
                }
                val occupied = existingAnchors.any {
                    distanceSq(Vector3(it.x, it.y, it.z), candidate) < 0.055f
                }
                if (!occupied) {
                    val label = if (plane.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD) {
                        "实景桌面 (${plane.semantics.name.lowercase()})"
                    } else {
                        "实景墙面 (${plane.semantics.name.lowercase()})"
                    }
                    return label to candidate
                }
            }
        }

        // 2. Named landmarks for this room first
        for (preset in roomPresets) {
            val occupied = existingAnchors.any {
                distanceSq(Vector3(it.x, it.y, it.z), preset.pos) < 0.055f
            }
            if (!occupied) {
                return preset.label to preset.pos
            }
        }

        // 3. Panoramic semi-circular arc accommodating room capacity cleanly without crowding
        val tierHeights = floatArrayOf(1.34f, 1.66f, 1.02f)
        val radii = floatArrayOf(1.36f, 1.72f)
        val azSteps = 10
        var slotCounter = 1
        for (radius in radii) {
            for (tierY in tierHeights) {
                for (step in 0 until azSteps) {
                    val deg = -66f + step * (132f / (azSteps - 1))
                    val rad = Math.toRadians(deg.toDouble())
                    val candidate = Vector3(
                        x = (radius * sin(rad)).toFloat().coerceIn(-1.45f, 1.45f),
                        y = tierY,
                        z = (-radius * cos(rad)).toFloat().coerceIn(-2.05f, -0.78f),
                    )
                    val occupied = existingAnchors.any {
                        distanceSq(Vector3(it.x, it.y, it.z), candidate) < 0.048f
                    }
                    if (!occupied) {
                        return "${room.displayName}区位 #$slotCounter" to candidate
                    }
                    slotCounter++
                }
            }
        }

        val fallback = roomPresets[existingAnchors.size % roomPresets.size]
        return fallback.label to avoidOverlap(fallback.pos, existingAnchors)
    }

    private fun avoidOverlap(base: Vector3, existing: List<MemoryAnchorRecord>): Vector3 {
        if (existing.none { distanceSq(Vector3(it.x, it.y, it.z), base) < 0.048f }) {
            return base
        }
        val rings = floatArrayOf(0.32f, 0.52f)
        for (r in rings) {
            for (attempt in 0 until 12) {
                val angle = attempt * (2.0 * PI / 12.0)
                val candidate = Vector3(
                    x = (base.x + r * cos(angle).toFloat()).coerceIn(-1.35f, 1.35f),
                    y = (base.y + (attempt % 3 - 1) * 0.22f).coerceIn(0.85f, 1.78f),
                    z = (base.z + 0.18f * sin(angle).toFloat()).coerceIn(-1.95f, -0.75f),
                )
                if (existing.none { distanceSq(Vector3(it.x, it.y, it.z), candidate) < 0.048f }) {
                    return candidate
                }
            }
        }
        return base
    }

    private fun applyTransformFacingViewer(entity: Entity?, pos: Vector3) {
        if (entity == null || !entity.valid) return
        val yaw = yawTowardViewer(pos)
        entity.components.get<TransformComponent>()?.apply {
            setPosition(pos)
            setEulerAngles(EulerAngles(0f, yaw, 0f))
        }
    }

    private fun yawTowardViewer(pos: Vector3): Float {
        val head = currentHeadPos()
        val dx = head.x - pos.x
        val dz = head.z - pos.z
        if (dx * dx + dz * dz < 1e-4f) return 0f
        return (atan2(dx.toDouble(), dz.toDouble()) * 180.0 / PI).toFloat()
    }

    /**
     * Unrestricted 360° real-room placement: no horizontal X/Z radius limits at all so users can
     * drag and pin words anywhere in their real room. Only guards against NaN/floor-clipping.
     */
    private fun clampSpatialPosition(pos: Vector3): Vector3 = Vector3(
        x = if (pos.x.isFinite()) pos.x else 0f,
        y = if (pos.y.isFinite()) pos.y.coerceIn(0.10f, 4.50f) else 1.35f,
        z = if (pos.z.isFinite()) pos.z else -1.0f,
    )

    private fun isEntityInBuiltNote(entity: Entity, built: BuiltStickyNote3D): Boolean {
        if (entity.id in built.hitEntityIds) return true
        var current: Entity? = entity
        var depth = 0
        while (current != null && depth < 10) {
            if (current.id == built.root.id) return true
            current = runCatching {
                if (current!!.valid) current!!.getParent() else null
            }.getOrNull()
            depth++
        }
        return false
    }

    private fun resolveHitZone(entity: Entity): Pair<String, Boolean>? {
        var current: Entity? = entity
        var depth = 0
        while (current != null && depth < 10) {
            val id = current.id
            panelHitEntityToWordId[id]?.let { return it to false }
            wordHitEntityToWordId[id]?.let { return it to true }
            current = runCatching {
                if (current!!.valid) current!!.getParent() else null
            }.getOrNull()
            depth++
        }
        return null
    }

    private fun resolveWordId(entity: Entity): String? {
        var current: Entity? = entity
        var depth = 0
        while (current != null && depth < 10) {
            val id = entityIdToWordId[current.id]
            if (id != null) return id
            current = runCatching {
                if (current!!.valid) current!!.getParent() else null
            }.getOrNull()
            depth++
        }
        return null
    }

    private fun clearAnchorEntities() {
        for (slot in anchorSlots) {
            destroyEntitySafely(slot.built.root)
            slot.built.ownedResources.asReversed().forEach { res ->
                runCatching { if (res.valid) res.close() }
            }
        }
        anchorSlots.clear()
        for (ghost in ghostEntities) {
            destroyEntitySafely(ghost)
        }
        ghostEntities.clear()
        entityIdToWordId.clear()
        wordHitEntityToWordId.clear()
        panelHitEntityToWordId.clear()
    }

    private fun stopPlaneTrackingIfOwned() {
        if (startedPlaneTracking) {
            startedPlaneTracking = false
            runCatching { PlaneTrackingManager.stop() }
        }
    }

    private fun hasSpatialDataPermission(): Boolean {
        return runCatching {
            context.checkSelfPermission(SPATIAL_DATA_PERMISSION) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    private fun destroyEntitySafely(entity: Entity?) {
        if (entity == null) return
        runCatching {
            if (entity.valid) {
                entity.removeFromParent()
                entity.destroy(true)
            }
        }
    }

    private fun distanceSq(a: Vector3, b: Vector3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return dx * dx + dy * dy + dz * dz
    }

    private fun adaptiveCeremonyScale(word: String): Float {
        val len = word.trim().length.coerceAtLeast(1)
        return if (len <= 8) 0.0013f else (0.0013f * (8f / len.toFloat())).coerceAtLeast(0.00082f)
    }

    companion object {
        private const val GRIMOIRE_PITCH_DEG = 0f
        private const val SPATIAL_DATA_PERMISSION = "com.picovr.permission.SPATIAL_DATA"
        private const val LOW_RETENTION_THRESHOLD = 0.70
        private const val EYE_SAFETY_Z_LIMIT = -0.55f

        private val DEFAULT_PREVIEW_POS = Vector3(0.05f, 1.38f, -1.04f)
        private val FOREHEAD_TARGET_POS = Vector3(0f, 1.58f, -0.55f)
        private val COLOR_GOLD_GLOW = Color4(0.86f, 0.62f, 0.18f, 1f)
        private val COLOR_SAKURA_GLOW = Color4(0.84f, 0.34f, 0.46f, 1f)

        private val ORGANIZER_ROOM_COLORS = listOf(
            Color4(0.32f, 0.78f, 0.96f, 1f),
            Color4(0.96f, 0.74f, 0.28f, 1f),
            Color4(0.34f, 0.86f, 0.64f, 1f),
            Color4(0.72f, 0.54f, 0.96f, 1f),
            Color4(0.96f, 0.48f, 0.64f, 1f),
        )

        val VIRTUAL_ROOM_20_SNAP_SLOTS: List<VirtualPedestalPreset> = buildList {
            val ys = floatArrayOf(1.56f, 1.12f)
            val r = 1.78f
            var slotNo = 1
            for (y in ys) {
                for (col in 0 until 10) {
                    val deg = -68f + col * (136f / 9f)
                    val rad = Math.toRadians(deg.toDouble())
                    add(
                        VirtualPedestalPreset(
                            label = "墙面贴位 #$slotNo",
                            pos = Vector3(
                                x = (r * sin(rad)).toFloat(),
                                y = y,
                                z = (-r * cos(rad)).toFloat(),
                            ),
                        )
                    )
                    slotNo++
                }
            }
        }

        val VIRTUAL_PEDESTALS = listOf(
            VirtualPedestalPreset("实景桌面", Vector3(-0.42f, 0.98f, -1.25f)),
            VirtualPedestalPreset("书架旁侧", Vector3(0.48f, 1.52f, -1.45f)),
            VirtualPedestalPreset("窗边位", Vector3(0.0f, 1.18f, -1.65f)),
            VirtualPedestalPreset("墙面画框", Vector3(-0.55f, 1.58f, -1.50f)),
            VirtualPedestalPreset("边几角落", Vector3(0.45f, 0.96f, -1.20f)),
        )

        val ROOM_PEDESTALS: Map<PalaceRoom, List<VirtualPedestalPreset>> = mapOf(
            PalaceRoom.HOME_MR to VIRTUAL_PEDESTALS,
        )
    }
}
