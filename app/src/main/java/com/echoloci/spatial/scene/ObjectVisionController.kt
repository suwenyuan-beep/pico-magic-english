package com.echoloci.spatial.scene

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import com.echoloci.spatial.model.CocoObjectMapping
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.state.EchoLociStore
import com.echoloci.spatial.text3d.SpatialText3DMeshFactory
import com.echoloci.spatial.text3d.Text3DStyle
import com.echoloci.spatial.ui.windows.ObjectVisionConsoleBridge
import com.echoloci.spatial.vision.HmdPoseSnapshot
import com.echoloci.spatial.vision.SecureMrVisionDetector
import com.echoloci.spatial.vision.VisionFrameResult
import com.echoloci.spatial.vision.YoloDetection3D
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.BoxOption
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
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.keyboard.PICOKeyboardAnchor
import com.pico.spatial.sense.keyboard.PICOKeyboardTrackingManager
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spatial Object Vision controller powered by PICO Space Pro `SecureMR` (`rectifiedVSTAccess` +
 * `getDepthMap` + TFLite `GpuDelegate` YOLOv8n-FP16) and synchronous [HMDTrackingProvider] head pose.
 *
 * Recognized 3D English words are pinned in world space next to each detected object with
 * confirmation debouncing, deadzone+EMA stabilization, distance-based scaling, and out-of-FOV
 * persistence so labels never flicker or vanish on brief misses.
 */
class ObjectVisionController(
    private val rootContent: SpatialViewContent,
    private val textFactory: SpatialText3DMeshFactory,
    private val scope: CoroutineScope,
    private val store: EchoLociStore,
    private val context: Context,
    coordinateOffset: Vector3 = Vector3.ZERO,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val rootEntity = Entity().apply {
        setName("echoloci_object_vision_root")
        val transform = components.get<TransformComponent>()
            ?: TransformComponent().also { components.set(it) }
        transform.setPosition(coordinateOffset)
    }

    private data class HotspotSpec(
        val cocoLabel: String,
        val pos: Vector3,
    )

    private data class HotspotVisualSlot(
        val cocoLabel: String,
        val root: Entity,
        val tagsContainer: Entity,
        val arBoxRoot: Entity,
        val arBoxEdgeEntities: List<Entity>,
        val arBoxEdgeMaterial: UnlitMaterial,
        var basePos: Vector3,
        var fixedBoxYawDeg: Float,
        var boxW: Float,
        var boxH: Float,
        var boxD: Float,
        val isLivePin: Boolean,
        val isNativeAnchor: Boolean = false,
        val nativeAnchorUuid: UUID? = null,
        var lastSeenMs: Long,
        var inFovUnseenMs: Long = 0L,
        var currentScale: Float = 1.0f,
        val ownedResources: MutableList<Resource> = ArrayList(),
    )

    private data class PendingDetection(
        val cocoLabel: String,
        var pos: Vector3,
        var boxW: Float,
        var boxH: Float,
        var boxD: Float,
        var hitCount: Int,
        var firstSeenMs: Long,
        var lastSeenMs: Long,
    )

    private data class VisionRenderKey(
        val language: Language,
        val cocoCount: Int,
        val useLiveCamera: Boolean,
        val customSimLabel: String?,
    )

    private data class NativeAnchorCandidate(
        val uuid: UUID,
        val cocoLabel: String,
        val localPos: Vector3,
        val boxW: Float,
        val boxH: Float,
        val boxD: Float,
        val anchorYawDeg: Float,
    )

    private val hotspotSlots = ArrayList<HotspotVisualSlot>()
    private val pendingCandidates = ArrayList<PendingDetection>()
    private val pendingNativeAnchors = LinkedHashMap<UUID, NativeAnchorCandidate>()
    private val entityIdToCocoLabel = HashMap<Long, String>()

    private var sharedDiamondMesh: MeshResource? = null
    private var sharedHaloMesh: MeshResource? = null
    private var sharedUnitBoxMesh: MeshResource? = null

    private var hmdProvider: HMDTrackingProvider? = null
    private var hmdStarted = false
    private var handProvider: HandTrackingProvider? = null
    private var handStarted = false
    private var leftPinchDown = false
    private var rightPinchDown = false
    private var lastLeftPinchMs = 0L
    private var lastRightPinchMs = 0L
    private var lastCardTapMs = 0L
    private var lastConsoleReopenMs = 0L

    private var lastHeadFwdForTurn: Vector3? = null
    private var lastHeadTurnCheckMs: Long = 0L
    private var lastHeadMovingMs: Long = 0L
    private var headAngularSpeedDegPerSec: Float = 0f

    private var nativeSenseJob: Job? = null
    private var startedMeshTracking = false
    private var startedKeyboardTracking = false

    private var animationJob: Job? = null
    private var active = false
    private var disposed = false
    private var latestState: EchoLociUiState? = null
    private var currentKey: VisionRenderKey? = null
    private var focusedCocoLabel: String? = null
    private var detectorRunning = false
    private var pipelineReadyNotified = false
    private var lastStaleSweepMs: Long = 0L
    private var lastTelemetryUpdateMs: Long = 0L
    private var lastTelemetryCount: Int = -1

    /**
     * 60fps real-time pose callback for the spatial right-side word detail panel (`PANEL_WORD_DETAIL`)
     * so it smoothly tracks the tapped 3D word card's position, rotation, and distance scale every frame.
     */
    var onWordDetailPoseUpdated: ((Vector3, EulerAngles, Float) -> Unit)? = null

    /**
     * Triggered when the Object Vision Planar console is closed or minimized and the user either
     * taps any 3D object word card or performs an empty-air double-pinch gesture.
     */
    var onRequestReopenConsole: (() -> Unit)? = null

    private fun handleVisionFrame(frame: VisionFrameResult) {
        mainHandler.post {
            if (disposed || !active) return@post
            val st = latestState
            if (st != null && st.visionUseLiveCamera) {
                ingestLiveDetections(frame.detections, st)
            }
            val displayCount = if (st?.visionUseLiveCamera == true) {
                hotspotSlots.count { it.isLivePin }.coerceAtLeast(frame.detections.size)
            } else {
                frame.detections.size
            }
            val liveLabels = hotspotSlots.map { it.cocoLabel }.distinct()
            val nowMs = System.currentTimeMillis()
            val firstReadyFrame = !pipelineReadyNotified
            if (firstReadyFrame || displayCount != lastTelemetryCount || nowMs - lastTelemetryUpdateMs >= 400L) {
                pipelineReadyNotified = true
                lastTelemetryCount = displayCount
                lastTelemetryUpdateMs = nowMs
                store.updateVisionTelemetry(
                    backendStatus = frame.backendName,
                    detectedCount = displayCount,
                    detectedLabels = liveLabels,
                    pipelineReady = true,
                )
            }
        }
    }

    private val secureMrDetector = SecureMrVisionDetector(
        context = context,
        hmdPoseProvider = { currentHmdPoseSnapshot() },
        onUnavailable = { reason ->
            mainHandler.post {
                if (disposed || !active) return@post
                detectorRunning = false
                Log.w(TAG, "SecureMR unavailable: $reason")
                store.updateVisionTelemetry("SecureMR 不可用: $reason", 0, pipelineReady = false)
            }
        },
        onResult = ::handleVisionFrame,
    )

    init {
        runCatching {
            if (rootEntity.valid) {
                rootContent.addEntity(rootEntity)
            }
        }
    }

    /**
     * Activates or updates Object Vision (`Camera2` + GPU YOLO + world-anchored 3D labels).
     */
    @MainThread
    fun setActive(active: Boolean, state: EchoLociUiState) {
        if (disposed || !rootEntity.valid) return
        latestState = state
        focusedCocoLabel = state.activeDetectedCocoLabel

        if (!active) {
            if (this.active) {
                deactivateInternal()
            }
            return
        }

        val wasInactive = !this.active
        this.active = true
        if (wasInactive) {
            ensureTrackingStarted()
            updateHeadTurnSpeed()
            startAnimationLoop()
        }

        if (state.visionUseLiveCamera) {
            if (!detectorRunning) {
                detectorRunning = true
                pipelineReadyNotified = false
                lastTelemetryCount = -1
                lastTelemetryUpdateMs = 0L
                lastStaleSweepMs = System.currentTimeMillis()
                // Clear simulated desk presets when switching into live SecureMR pinning mode
                if (hotspotSlots.any { !it.isLivePin }) {
                    clearHotspots()
                }
                store.updateVisionTelemetry(
                    backendStatus = "正在初始化空间视觉与识别模型…",
                    detectedCount = 0,
                    detectedLabels = emptyList(),
                    pipelineReady = false,
                )
                secureMrDetector.start()
            }
        } else {
            if (detectorRunning) {
                detectorRunning = false
                pipelineReadyNotified = false
                secureMrDetector.stop()
                pendingCandidates.clear()
                clearHotspots()
            }
            store.updateVisionTelemetry(
                backendStatus = "模拟桌面模式",
                detectedCount = DESK_PRESETS.size,
                detectedLabels = DESK_PRESETS.map { it.cocoLabel }.distinct(),
            )
            syncSimHotspotsIfNeeded(state, forceRebuild = wasInactive || hotspotSlots.isEmpty())
        }

        refreshFocusedMaterials()
    }

    /**
     * Focuses a COCO object label from bottom scan chips (selects an existing pinned object if
     * present in space, otherwise spawns a temporary pin right ahead of the user's gaze).
     */
    @MainThread
    fun triggerSimulatedDetection(cocoLabel: String) {
        if (disposed) return
        val clean = cocoLabel.trim()
        if (clean.isEmpty()) return

        focusedCocoLabel = clean
        val st = latestState?.copy(activeDetectedCocoLabel = clean)?.also { latestState = it }

        if (active && st != null) {
            if (st.visionUseLiveCamera) {
                val existing = hotspotSlots.firstOrNull { it.cocoLabel.equals(clean, ignoreCase = true) }
                if (existing == null) {
                    val pose = currentHmdPoseSnapshot()
                    val spawnPos = if (pose != null) {
                        val localPos = worldToRootLocal(pose.position)
                        val localFwd = worldDirToRootLocal(pose.forward)
                        Vector3(
                            localPos.x + localFwd.x * 1.12f,
                            (localPos.y + localFwd.y * 1.12f - 0.08f).coerceIn(0.65f, 1.90f),
                            localPos.z + localFwd.z * 1.12f,
                        )
                    } else {
                        Vector3(0.0f, 1.28f, -1.08f)
                    }
                    spawnPinEntity(
                        cocoLabel = clean,
                        worldPos = spawnPos,
                        state = st,
                        isLivePin = true,
                        nowMs = System.currentTimeMillis(),
                    )
                } else {
                    existing.lastSeenMs = System.currentTimeMillis()
                    existing.inFovUnseenMs = 0L
                }
            } else {
                syncSimHotspotsIfNeeded(st, forceRebuild = true)
            }
        }

        val slotRoot = hotspotSlots.firstOrNull { it.cocoLabel.equals(clean, ignoreCase = true) }?.root
        store.setSpatialSpeechAnchor(slotRoot)
        store.selectDetectedCocoObject(clean, speakAloud = true)
        refreshFocusedMaterials()
    }

    /**
     * Handles a spatial tap on a 3D object hotspot or its floating 3D vocabulary tag.
     */
    fun handleEntityTap(entity: Entity): Boolean {
        if (disposed || !active || !entity.valid) return false
        val label = resolveCocoLabel(entity) ?: return false
        lastCardTapMs = System.currentTimeMillis()
        focusedCocoLabel = label
        val slotRoot = hotspotSlots.firstOrNull { it.cocoLabel.equals(label, ignoreCase = true) }?.root ?: entity
        store.setSpatialSpeechAnchor(slotRoot)
        store.selectDetectedCocoObject(label, speakAloud = true)
        refreshFocusedMaterials()
        if (!ObjectVisionConsoleBridge.isWindowVisible) {
            triggerReopenConsole()
        }
        return true
    }

    private fun triggerReopenConsole() {
        val now = System.currentTimeMillis()
        if (now - lastConsoleReopenMs < 650L) return
        lastConsoleReopenMs = now
        onRequestReopenConsole?.invoke()
    }

    /**
     * Stops Camera2 capture, tracking providers, destroys all hotspot entities and shared meshes,
     * and closes YOLO.
     */
    @MainThread
    fun dispose() {
        if (disposed) return
        disposed = true

        deactivateInternal()
        secureMrDetector.release()

        runCatching {
            if (rootEntity.valid) {
                rootContent.removeEntity(rootEntity)
                rootEntity.destroy(true)
            }
        }
        runCatching { sharedDiamondMesh?.takeIf { it.valid }?.close() }
        runCatching { sharedHaloMesh?.takeIf { it.valid }?.close() }
        sharedDiamondMesh = null
        sharedHaloMesh = null
    }

    private fun deactivateInternal() {
        active = false
        currentKey = null
        pipelineReadyNotified = false
        if (detectorRunning) {
            detectorRunning = false
            secureMrDetector.stop()
        }
        stopTrackingProvidersSafely()
        lastHeadFwdForTurn = null
        lastHeadTurnCheckMs = 0L
        lastHeadMovingMs = 0L
        headAngularSpeedDegPerSec = 0f
        animationJob?.cancel()
        animationJob = null
        pendingCandidates.clear()
        pendingNativeAnchors.clear()
        clearHotspots()
        store.setSpatialSpeechAnchor(null)
    }

    private fun updateHeadTurnSpeed() {
        val hmdPose = runCatching {
            if (hmdStarted) hmdProvider?.latestData?.hmdPose else null
        }.getOrNull() ?: return
        val fwd = normalizeVec3(hmdPose.rotation.rotateVector(Vector3(0f, 0f, -1f)))
        val nowMs = System.currentTimeMillis()
        val prevFwd = lastHeadFwdForTurn
        if (prevFwd != null && lastHeadTurnCheckMs > 0L) {
            val elSec = ((nowMs - lastHeadTurnCheckMs).coerceIn(4L, 200L)) / 1000f
            val dot = (prevFwd.x * fwd.x + prevFwd.y * fwd.y + prevFwd.z * fwd.z).coerceIn(-1f, 1f)
            val angleDeg = Math.toDegrees(kotlin.math.acos(dot.toDouble())).toFloat()
            headAngularSpeedDegPerSec = headAngularSpeedDegPerSec * 0.5f + (angleDeg / elSec) * 0.5f
            if (headAngularSpeedDegPerSec >= 10f) {
                lastHeadMovingMs = nowMs
            }
        }
        lastHeadFwdForTurn = fwd
        lastHeadTurnCheckMs = nowMs
    }

    private fun startNativeSenseTracking() {
        nativeSenseJob?.cancel()
        nativeSenseJob = scope.launch(Dispatchers.Default) {
            val meshJob = launch {
                try {
                    val sub = launch {
                        MeshTrackingManager.anchorUpdates().collect { update ->
                            val anchor = update.anchor
                            mainHandler.post {
                                if (disposed || !active) return@post
                                when (update.event) {
                                    AnchorUpdate.Event.ADDED,
                                    AnchorUpdate.Event.UPDATED,
                                    AnchorUpdate.Event.LOADED -> upsertNativeMeshAnchor(anchor)
                                    AnchorUpdate.Event.REMOVED -> removeNativeAnchor(anchor.anchorUUID)
                                    AnchorUpdate.Event.UNKNOWN -> Unit
                                }
                            }
                        }
                    }
                    if (MeshTrackingManager.state != TrackingState.RUNNING) {
                        MeshTrackingManager.start()
                        startedMeshTracking = true
                        delay(180L)
                    }
                    if (MeshTrackingManager.state == TrackingState.RUNNING && isActive && active && !disposed) {
                        val initial = MeshTrackingManager.loadAllAnchors()
                        if (initial.isNotEmpty()) {
                            mainHandler.post {
                                if (disposed || !active) return@post
                                for (m in initial) {
                                    upsertNativeMeshAnchor(m)
                                }
                            }
                        }
                    }
                    sub.join()
                } catch (t: Throwable) {
                    Log.w(TAG, "Native MeshTrackingManager unavailable in ObjectVision: ${t.message}")
                }
            }

            val keyboardJob = launch {
                try {
                    val sub = launch {
                        PICOKeyboardTrackingManager.anchorUpdates().collect { update ->
                            val anchor = update.anchor
                            mainHandler.post {
                                if (disposed || !active) return@post
                                when (update.event) {
                                    AnchorUpdate.Event.ADDED,
                                    AnchorUpdate.Event.UPDATED,
                                    AnchorUpdate.Event.LOADED -> upsertNativeKeyboardAnchor(anchor)
                                    AnchorUpdate.Event.REMOVED -> removeNativeAnchor(anchor.anchorUUID)
                                    AnchorUpdate.Event.UNKNOWN -> Unit
                                }
                            }
                        }
                    }
                    if (PICOKeyboardTrackingManager.state != TrackingState.RUNNING) {
                        PICOKeyboardTrackingManager.start()
                        startedKeyboardTracking = true
                        delay(180L)
                    }
                    if (PICOKeyboardTrackingManager.state == TrackingState.RUNNING && isActive && active && !disposed) {
                        val initial = PICOKeyboardTrackingManager.loadAllAnchors()
                        if (initial.isNotEmpty()) {
                            mainHandler.post {
                                if (disposed || !active) return@post
                                for (kb in initial) {
                                    upsertNativeKeyboardAnchor(kb)
                                }
                            }
                        }
                    }
                    sub.join()
                } catch (t: Throwable) {
                    Log.w(TAG, "Native PICOKeyboardTrackingManager unavailable: ${t.message}")
                }
            }

            meshJob.join()
            keyboardJob.join()
        }
    }

    private fun stopNativeSenseTracking() {
        nativeSenseJob?.cancel()
        nativeSenseJob = null
        if (startedMeshTracking) {
            startedMeshTracking = false
            runCatching { MeshTrackingManager.stop() }
        }
        if (startedKeyboardTracking) {
            startedKeyboardTracking = false
            runCatching { PICOKeyboardTrackingManager.stop() }
        }
    }

    private fun mapNativeSemanticToLabel(semantics: List<SemanticLabelType>): String? {
        for (sem in semantics) {
            when (sem) {
                SemanticLabelType.TABLE -> return "Dining table"
                SemanticLabelType.CHAIR -> return "Chair"
                SemanticLabelType.SOFA -> return "Couch"
                SemanticLabelType.CABINET -> return "Bookcase"
                SemanticLabelType.BED -> return "Bed"
                SemanticLabelType.SCREEN -> return "Computer monitor"
                SemanticLabelType.LAMP -> return "Lamp"
                SemanticLabelType.PLANT -> return "Houseplant"
                SemanticLabelType.REFRIGERATOR -> return "Refrigerator"
                SemanticLabelType.WASHING_MACHINE -> return "Washing machine"
                SemanticLabelType.AIR_CONDITIONER -> return "Air conditioner"
                SemanticLabelType.WALL_ART -> return "Picture frame"
                SemanticLabelType.DOOR -> return "Door"
                SemanticLabelType.WINDOW -> return "Window"
                SemanticLabelType.CURTAIN -> return "Curtain"
                else -> Unit
            }
        }
        return null
    }

    private fun upsertNativeMeshAnchor(anchor: MeshAnchor) {
        val st = latestState ?: return
        val label = mapNativeSemanticToLabel(anchor.semantics) ?: return
        val mPos = anchor.transform.position
        if (!mPos.x.isFinite() || !mPos.y.isFinite() || !mPos.z.isFinite()) return
        val mQuat = anchor.transform.quaternion
        val mScale = anchor.transform.scale

        // Compute true geometric center & height from mesh vertices in OpenXR global world space
        var worldCenter = mPos
        var vertBoxH: Float? = null
        val verts = anchor.vertices
        if (verts.isNotEmpty()) {
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            for (v in verts) {
                val scaled = Vector3(v.x * mScale.x, v.y * mScale.y, v.z * mScale.z)
                val rot = mQuat.rotateVector(scaled)
                val wx = mPos.x + rot.x
                val wy = mPos.y + rot.y
                val wz = mPos.z + rot.z
                if (wx.isFinite() && wy.isFinite() && wz.isFinite()) {
                    if (wx < minX) minX = wx
                    if (wx > maxX) maxX = wx
                    if (wy < minY) minY = wy
                    if (wy > maxY) maxY = wy
                    if (wz < minZ) minZ = wz
                    if (wz > maxZ) maxZ = wz
                }
            }
            if (minX.isFinite() && maxX >= minX && minY.isFinite() && maxY >= minY && minZ.isFinite() && maxZ >= minZ) {
                worldCenter = Vector3(
                    (minX + maxX) * 0.5f,
                    (minY + maxY) * 0.5f,
                    (minZ + maxZ) * 0.5f,
                )
                vertBoxH = (maxY - minY).coerceIn(0.08f, 2.8f)
            }
        }

        val bSize = anchor.boundingBoxSize
        val boxW = bSize.x.takeIf { it.isFinite() && it > 0.05f }?.coerceIn(0.08f, 3.2f) ?: 0.50f
        val boxH = vertBoxH ?: bSize.y.takeIf { it.isFinite() && it > 0.05f }?.coerceIn(0.08f, 2.8f) ?: 0.50f
        val boxD = bSize.z.takeIf { it.isFinite() && it > 0.04f }?.coerceIn(0.04f, 2.8f) ?: 0.35f

        val localPos = worldToRootLocal(worldCenter)
        val localZAxis = worldDirToRootLocal(mQuat.rotateVector(Vector3(0f, 0f, 1f)))
        val anchorYawDeg = (atan2(localZAxis.x.toDouble(), localZAxis.z.toDouble()) * 180.0 / PI).toFloat()
        upsertNativeAnchorInternal(
            uuid = anchor.anchorUUID,
            cocoLabel = label,
            worldPos = localPos,
            boxW = boxW,
            boxH = boxH,
            boxD = boxD,
            anchorYawDeg = anchorYawDeg,
            state = st,
        )
    }

    private fun upsertNativeKeyboardAnchor(anchor: PICOKeyboardAnchor) {
        val st = latestState ?: return
        if (!anchor.isReady) return
        val pos = anchor.transform.position
        if (!pos.x.isFinite() || !pos.y.isFinite() || !pos.z.isFinite()) return
        val localPos = worldToRootLocal(pos)
        val localZAxis = worldDirToRootLocal(anchor.transform.quaternion.rotateVector(Vector3(0f, 0f, 1f)))
        val anchorYawDeg = (atan2(localZAxis.x.toDouble(), localZAxis.z.toDouble()) * 180.0 / PI).toFloat()
        upsertNativeAnchorInternal(
            uuid = anchor.anchorUUID,
            cocoLabel = "Computer keyboard",
            worldPos = localPos,
            boxW = 0.36f,
            boxH = 0.04f,
            boxD = 0.14f,
            anchorYawDeg = anchorYawDeg,
            state = st,
        )
    }

    private fun upsertNativeAnchorInternal(
        uuid: UUID,
        cocoLabel: String,
        worldPos: Vector3,
        boxW: Float,
        boxH: Float,
        boxD: Float,
        anchorYawDeg: Float,
        state: EchoLociUiState,
    ) {
        val nowMs = System.currentTimeMillis()
        val existing = hotspotSlots.firstOrNull { it.nativeAnchorUuid == uuid }
        if (existing != null) {
            existing.basePos = worldPos
            existing.fixedBoxYawDeg = anchorYawDeg
            existing.boxW = boxW
            existing.boxH = boxH
            existing.boxD = boxD
            existing.lastSeenMs = nowMs
            existing.inFovUnseenMs = 0L
            return
        }

        // Cache silently until the user actually scans/looks at this object (no pre-populated room clutter on entry)
        pendingNativeAnchors[uuid] = NativeAnchorCandidate(
            uuid = uuid,
            cocoLabel = cocoLabel,
            localPos = worldPos,
            boxW = boxW,
            boxH = boxH,
            boxD = boxD,
            anchorYawDeg = anchorYawDeg,
        )
    }

    private fun syncNativeAnchorsVisibility(headLocalPos: Vector3, headLocalFwd: Vector3) {
        val st = latestState ?: return
        if (!st.visionUseLiveCamera) return
        val nowMs = System.currentTimeMillis()
        val hasOpenDetail = st.activeWordDetail != null

        // 1. Auto-hide revealed PICO native cards once user looks away for >= 2.0s (re-caches for fresh future scan)
        val toHide = ArrayList<HotspotVisualSlot>()
        for (slot in hotspotSlots) {
            if (!slot.isNativeAnchor) continue
            val uuid = slot.nativeAnchorUuid ?: continue
            val dist = distanceVec3(headLocalPos, slot.basePos)
            val toSlot = normalizeVec3(
                Vector3(
                    slot.basePos.x - headLocalPos.x,
                    slot.basePos.y - headLocalPos.y,
                    slot.basePos.z - headLocalPos.z,
                )
            )
            val dot = toSlot.x * headLocalFwd.x + toSlot.y * headLocalFwd.y + toSlot.z * headLocalFwd.z
            if (dist <= 4.0f && dot >= 0.65f) {
                slot.lastSeenMs = nowMs
            } else {
                val isDetailOpenOnThis = hasOpenDetail &&
                    focusedCocoLabel != null &&
                    slot.cocoLabel.equals(focusedCocoLabel, ignoreCase = true)
                if (!isDetailOpenOnThis && nowMs - slot.lastSeenMs >= 2000L) {
                    pendingNativeAnchors[uuid] = NativeAnchorCandidate(
                        uuid = uuid,
                        cocoLabel = slot.cocoLabel,
                        localPos = slot.basePos,
                        boxW = slot.boxW,
                        boxH = slot.boxH,
                        boxD = slot.boxD,
                        anchorYawDeg = slot.fixedBoxYawDeg,
                    )
                    toHide.add(slot)
                }
            }
        }
        for (slot in toHide) {
            removeSlot(slot)
        }

        // 2. Reveal cached PICO native objects freshly when user actively scans toward them
        if (pendingNativeAnchors.isEmpty()) return
        val revealedUuids = ArrayList<UUID>()

        for ((uuid, cand) in pendingNativeAnchors) {
            val dist = distanceVec3(headLocalPos, cand.localPos)
            if (dist > 3.80f) continue
            val toObj = normalizeVec3(
                Vector3(
                    cand.localPos.x - headLocalPos.x,
                    cand.localPos.y - headLocalPos.y,
                    cand.localPos.z - headLocalPos.z,
                )
            )
            val dot = toObj.x * headLocalFwd.x + toObj.y * headLocalFwd.y + toObj.z * headLocalFwd.z
            if (dot < 0.82f) continue

            // User actively looked at this PICO native object — reveal its word card now
            revealedUuids.add(uuid)
            val group = semanticGroupForLabel(cand.cocoLabel)
            val duplicateYolo = hotspotSlots.filter { slot ->
                !slot.isNativeAnchor &&
                    slot.isLivePin &&
                    semanticGroupForLabel(slot.cocoLabel) == group &&
                    distanceVec3(slot.basePos, cand.localPos) <= 0.60f
            }
            for (dup in duplicateYolo) {
                removeSlot(dup)
            }

            spawnPinEntity(
                cocoLabel = cand.cocoLabel,
                worldPos = cand.localPos,
                state = st,
                isLivePin = true,
                nowMs = nowMs,
                boxW = cand.boxW,
                boxH = cand.boxH,
                boxD = cand.boxD,
                fixedYawDegOverride = cand.anchorYawDeg,
                isNativeAnchor = true,
                nativeAnchorUuid = cand.uuid,
            )
        }
        if (revealedUuids.isNotEmpty()) {
            for (u in revealedUuids) {
                pendingNativeAnchors.remove(u)
            }
            refreshFocusedMaterials()
        }
    }

    private fun removeNativeAnchor(uuid: UUID) {
        pendingNativeAnchors.remove(uuid)
        val slot = hotspotSlots.firstOrNull { it.nativeAnchorUuid == uuid } ?: return
        removeSlot(slot)
    }

    private fun semanticGroupForLabel(label: String): String {
        val k = label.trim().lowercase()
        return when {
            k in setOf("table", "desk", "dining table", "coffee table") -> "table"
            k in setOf("chair", "stool", "office chair") -> "chair"
            k in setOf("couch", "sofa", "loveseat") -> "sofa"
            k in setOf("bookcase", "cabinetry", "shelf", "cupboard", "wardrobe") -> "cabinet"
            k in setOf("computer monitor", "monitor", "television", "tv", "screen") -> "screen"
            k in setOf("computer keyboard", "keyboard") -> "keyboard"
            k in setOf("plant", "houseplant", "potted plant", "flowerpot") -> "plant"
            k in setOf("lamp", "table lamp", "floor lamp") -> "lamp"
            k in setOf("picture frame", "poster", "wall art") -> "wall_art"
            else -> k
        }
    }

    /**
     * Unified pose computation for the right-side word detail panel (`PANEL_WORD_DETAIL`), shared by
     * both `getSpatialWordDetailPose` and the 60fps animation loop:
     * - Zero vertical clamp (no `.coerceIn(0.82f, 1.95f)` getting stuck)
     * - Bottom edge stays cleanly above the wireframe box top so it never intersects or gets clipped by any box
     * - Flush to the right of the 3D word card with gentle +2cm forward relief toward viewer
     */
    private fun computeDetailPoseForSlot(
        slot: HotspotVisualSlot,
        localHeadPos: Vector3,
        bob: Float = 0f,
    ): Triple<Vector3, EulerAngles, Float> {
        val rawTopWorldOffset = slot.boxH * 0.5f
        val detailScale = slot.currentScale.coerceIn(0.55f, 1.45f)
        val detailY = slot.basePos.y + bob + rawTopWorldOffset +
            maxOf(0.116f * slot.currentScale, 0.155f * detailScale + 0.02f)
        val yawDeg = computeYawTowardViewer(slot.basePos, localHeadPos)
        val yawRad = yawDeg.toDouble() * PI / 180.0
        val rightX = kotlin.math.cos(yawRad).toFloat()
        val rightZ = -sin(yawRad).toFloat()
        val towardX = sin(yawRad).toFloat()
        val towardZ = kotlin.math.cos(yawRad).toFloat()
        val rightOffset = (0.145f * slot.currentScale) + (0.145f * detailScale) + 0.02f
        val pos = Vector3(
            x = slot.basePos.x + rightX * rightOffset + towardX * 0.02f,
            y = detailY,
            z = slot.basePos.z + rightZ * rightOffset + towardZ * 0.02f,
        )
        return Triple(pos, EulerAngles(0f, yawDeg, 0f), detailScale)
    }

    /**
     * Positions the right-side word detail panel tightly adjacent to the right edge of the tapped
     * Object Vision 3D word card and returns `(pos, rot, scale)` matching the card's distance scale.
     */
    fun getSpatialWordDetailPose(cocoLabel: String? = focusedCocoLabel): Triple<Vector3, EulerAngles, Float> {
        val pose = currentHmdPoseSnapshot()
            ?: return Triple(Vector3(0.0f, 1.38f, -0.88f), EulerAngles(0f, 0f, 0f), 1.0f)
        val localHeadPos = worldToRootLocal(pose.position)
        val targetLabel = cocoLabel?.takeIf { it.isNotBlank() } ?: focusedCocoLabel
        val matchedSlot = targetLabel?.let { lbl ->
            hotspotSlots.firstOrNull { it.cocoLabel.equals(lbl, ignoreCase = true) }
        }
        if (matchedSlot != null) {
            return computeDetailPoseForSlot(matchedSlot, localHeadPos, bob = 0f)
        }

        val localHeadFwd = worldDirToRootLocal(pose.forward)
        val fwdX = localHeadFwd.x
        val fwdZ = localHeadFwd.z
        val horizLen = sqrt(fwdX * fwdX + fwdZ * fwdZ).coerceAtLeast(1e-4f)
        val flatFwdX = fwdX / horizLen
        val flatFwdZ = fwdZ / horizLen
        val pos = Vector3(
            localHeadPos.x + flatFwdX * 0.88f,
            (localHeadPos.y - 0.04f).coerceIn(0.85f, 1.95f),
            localHeadPos.z + flatFwdZ * 0.88f,
        )
        val yawDeg = computeYawTowardViewer(pos, localHeadPos)
        return Triple(pos, EulerAngles(0f, yawDeg, 0f), 1.0f)
    }

    private fun ensureTrackingStarted() {
        runCatching {
            if (hmdProvider == null) {
                hmdProvider = HMDTrackingProvider()
            }
            if (!hmdStarted && hmdProvider?.supportState == DataProvider.SupportState.SUPPORTED) {
                hmdProvider?.start()
                hmdStarted = true
            }
        }
        runCatching {
            if (handProvider == null) {
                handProvider = HandTrackingProvider()
            }
            if (!handStarted && handProvider?.supportState == DataProvider.SupportState.SUPPORTED) {
                handProvider?.start()
                handStarted = true
            }
        }
    }

    private fun stopTrackingProvidersSafely() {
        if (hmdStarted) {
            runCatching { hmdProvider?.stop() }
            hmdStarted = false
        }
        if (handStarted) {
            runCatching { handProvider?.stop() }
            handStarted = false
        }
        leftPinchDown = false
        rightPinchDown = false
    }

    private fun pollAirDoublePinchToReopenConsole() {
        if (!handStarted || ObjectVisionConsoleBridge.isWindowVisible) {
            leftPinchDown = false
            rightPinchDown = false
            return
        }
        val handData = runCatching { handProvider?.latestData }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        // Ignore pinch transitions right after tapping a 3D card
        if (now - lastCardTapMs < 280L) return

        fun checkHand(
            thumb: Vector3?,
            index: Vector3?,
            wasDown: Boolean,
            lastPinchMs: Long,
        ): Triple<Boolean, Long, Boolean> {
            if (thumb == null || index == null || !thumb.x.isFinite() || !index.x.isFinite()) {
                return Triple(false, lastPinchMs, false)
            }
            val dist = distanceVec3(thumb, index)
            return if (!wasDown) {
                if (dist < 0.024f) {
                    val isDouble = (lastPinchMs > 0L && (now - lastPinchMs) in 90L..520L)
                    Triple(true, if (isDouble) 0L else now, isDouble)
                } else {
                    Triple(false, lastPinchMs, false)
                }
            } else {
                if (dist > 0.038f) {
                    Triple(false, lastPinchMs, false)
                } else {
                    Triple(true, lastPinchMs, false)
                }
            }
        }

        val leftThumb = handData.left?.joint(HandJoint.Index.THUMB_TIP)?.position
        val leftIndex = handData.left?.joint(HandJoint.Index.INDEX_TIP)?.position
        val (nextLeftDown, nextLeftMs, leftDouble) = checkHand(leftThumb, leftIndex, leftPinchDown, lastLeftPinchMs)
        leftPinchDown = nextLeftDown
        lastLeftPinchMs = nextLeftMs

        val rightThumb = handData.right?.joint(HandJoint.Index.THUMB_TIP)?.position
        val rightIndex = handData.right?.joint(HandJoint.Index.INDEX_TIP)?.position
        val (nextRightDown, nextRightMs, rightDouble) = checkHand(rightThumb, rightIndex, rightPinchDown, lastRightPinchMs)
        rightPinchDown = nextRightDown
        lastRightPinchMs = nextRightMs

        if (leftDouble || rightDouble) {
            triggerReopenConsole()
        }
    }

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
        return normalizeVec3(Vector3(p.x - o.x, p.y - o.y, p.z - o.z))
    }

    private fun currentHmdLocalPos(): Vector3 {
        val worldP = currentHmdPoseSnapshot()?.position ?: return Vector3(0f, 1.45f, 0f)
        return worldToRootLocal(worldP)
    }

    private fun currentHmdPoseSnapshot(): HmdPoseSnapshot? {
        if (!hmdStarted) return null
        val pose = runCatching { hmdProvider?.latestData?.hmdPose }.getOrNull() ?: return null
        val p = pose.position
        if (!p.x.isFinite() || !p.y.isFinite() || !p.z.isFinite()) return null
        val fwd = normalizeVec3(pose.rotation.rotateVector(Vector3(0f, 0f, -1f)))
        val right = normalizeVec3(pose.rotation.rotateVector(Vector3(1f, 0f, 0f)))
        val up = normalizeVec3(pose.rotation.rotateVector(Vector3(0f, 1f, 0f)))
        return HmdPoseSnapshot(
            position = p,
            forward = fwd,
            right = right,
            up = up,
        )
    }

    private fun ingestLiveDetections(
        detections: List<YoloDetection3D>,
        state: EchoLociUiState,
    ) {
        val nowMs = System.currentTimeMillis()
        val dtMs = if (lastStaleSweepMs > 0L) (nowMs - lastStaleSweepMs).coerceIn(0L, 1500L) else 0L
        lastStaleSweepMs = nowMs

        // Expire stale unconfirmed debounce candidates
        pendingCandidates.removeAll { nowMs - it.lastSeenMs > PENDING_EXPIRE_MS }

        val headSettled = headAngularSpeedDegPerSec < 10f && (nowMs - lastHeadMovingMs) >= 250L

        for (det in detections) {
            // Convert OpenXR global world position into SpatialView rootEntity Stage-local space
            val snappedPos = worldToRootLocal(det.worldPos)
            val detGroup = semanticGroupForLabel(det.cocoLabel)
            // Prefer exact PICO native MeshAnchor / KeyboardAnchor when one already covers this object
            val coveredByNative = hotspotSlots.any { slot ->
                slot.isNativeAnchor &&
                    semanticGroupForLabel(slot.cocoLabel) == detGroup &&
                    distanceVec3(slot.basePos, snappedPos) <= 0.60f
            }
            if (coveredByNative) continue

            val existingSlot = hotspotSlots
                .filter { !it.isNativeAnchor && it.isLivePin && it.cocoLabel.equals(det.cocoLabel, ignoreCase = true) }
                .minByOrNull { distanceVec3(it.basePos, snappedPos) }
                ?.takeIf { distanceVec3(it.basePos, snappedPos) <= MERGE_RADIUS_M }

            val detBoxW = det.worldBoxW.takeIf { it > 0.01f }
                ?: (det.estimatedDepthM * 1.65f * det.boxNormW).coerceIn(0.06f, 1.35f)
            val detBoxH = det.worldBoxH.takeIf { it > 0.01f }
                ?: (det.estimatedDepthM * 1.25f * det.boxNormH).coerceIn(0.06f, 1.35f)
            val detBoxD = det.worldBoxD.takeIf { it > 0.01f }
                ?: (minOf(detBoxW, detBoxH) * 0.55f).coerceIn(0.04f, 0.85f)

            if (existingSlot != null) {
                existingSlot.lastSeenMs = nowMs
                existingSlot.inFovUnseenMs = 0L
                // Freeze while turning head (+250ms settle cooldown), then smoothly re-calibrate when holding still
                if (!det.isEdgeClipped && headSettled) {
                    val shift = distanceVec3(existingSlot.basePos, snappedPos)
                    if (shift >= 0.025f) {
                        val alpha = if (shift > 0.35f) 0.45f else 0.24f
                        existingSlot.basePos = lerpVec3(existingSlot.basePos, snappedPos, alpha)
                    }
                    existingSlot.boxW += (detBoxW - existingSlot.boxW) * 0.22f
                    existingSlot.boxH += (detBoxH - existingSlot.boxH) * 0.22f
                    existingSlot.boxD += (detBoxD - existingSlot.boxD) * 0.22f
                }
                continue
            }

            // Do not spawn brand-new YOLO pins while rapidly turning head or from half-cut-off edge detections
            if (det.isEdgeClipped || !headSettled) continue

            // Confirmation debounce: require 2 hits within 1.6s, or immediate confirmation at high confidence
            if (det.score >= IMMEDIATE_CONFIRM_SCORE) {
                pendingCandidates.removeAll {
                    it.cocoLabel.equals(det.cocoLabel, ignoreCase = true) &&
                        distanceVec3(it.pos, snappedPos) <= PENDING_RADIUS_M
                }
                logPinSpawn(det, snappedPos)
                promoteDetectionToPin(det.cocoLabel, snappedPos, detBoxW, detBoxH, detBoxD, state, nowMs)
            } else {
                val pending = pendingCandidates.firstOrNull {
                    it.cocoLabel.equals(det.cocoLabel, ignoreCase = true) &&
                        distanceVec3(it.pos, snappedPos) <= PENDING_RADIUS_M
                }
                if (pending == null) {
                    pendingCandidates.add(
                        PendingDetection(
                            cocoLabel = det.cocoLabel,
                            pos = snappedPos,
                            boxW = detBoxW,
                            boxH = detBoxH,
                            boxD = detBoxD,
                            hitCount = 1,
                            firstSeenMs = nowMs,
                            lastSeenMs = nowMs,
                        )
                    )
                } else {
                    pending.hitCount += 1
                    pending.lastSeenMs = nowMs
                    pending.pos = lerpVec3(pending.pos, snappedPos, 0.35f)
                    pending.boxW += (detBoxW - pending.boxW) * 0.35f
                    pending.boxH += (detBoxH - pending.boxH) * 0.35f
                    pending.boxD += (detBoxD - pending.boxD) * 0.35f
                    if (pending.hitCount >= CONFIRM_HITS_REQUIRED) {
                        val confirmedPos = pending.pos
                        val cw = pending.boxW
                        val ch = pending.boxH
                        val cd = pending.boxD
                        pendingCandidates.remove(pending)
                        logPinSpawn(det, confirmedPos)
                        promoteDetectionToPin(det.cocoLabel, confirmedPos, cw, ch, cd, state, nowMs)
                    }
                }
            }
        }

        // Anti-flicker hysteresis: never remove a pin when looking away; only retire after long in-FOV absence
        val pose = currentHmdPoseSnapshot()
        val localHeadPos = pose?.let { worldToRootLocal(it.position) }
        val localHeadFwd = pose?.let { worldDirToRootLocal(it.forward) }
        val toRemove = ArrayList<HotspotVisualSlot>()
        for (slot in hotspotSlots) {
            if (!slot.isLivePin || slot.isNativeAnchor) continue
            val unseenTotal = nowMs - slot.lastSeenMs
            if (unseenTotal <= GRACE_BEFORE_FOV_COUNT_MS) {
                slot.inFovUnseenMs = 0L
                continue
            }
            if (localHeadPos != null && localHeadFwd != null) {
                val toSlot = normalizeVec3(
                    Vector3(
                        slot.basePos.x - localHeadPos.x,
                        slot.basePos.y - localHeadPos.y,
                        slot.basePos.z - localHeadPos.z,
                    )
                )
                val dot = toSlot.x * localHeadFwd.x + toSlot.y * localHeadFwd.y + toSlot.z * localHeadFwd.z
                if (dot > IN_FOV_DOT_THRESHOLD) {
                    slot.inFovUnseenMs += dtMs
                }
            }
            val isFocused = focusedCocoLabel != null &&
                slot.cocoLabel.equals(focusedCocoLabel, ignoreCase = true)
            if (!isFocused && slot.inFovUnseenMs >= IN_FOV_RETIRE_MS) {
                toRemove.add(slot)
            }
        }
        for (slot in toRemove) {
            removeSlot(slot)
        }
    }

    private fun logPinSpawn(
        det: YoloDetection3D,
        finalPos: Vector3,
    ) {
        val head = currentHmdPoseSnapshot()?.position
        val headStr = if (head != null) {
            "(${"%.2f".format(head.x)},${"%.2f".format(head.y)},${"%.2f".format(head.z)})"
        } else {
            "null"
        }
        val depthTag = if (det.hasHardwareDepth) "HW_DEPTH" else "EST"
        Log.i(
            TAG,
            "Pinning '${det.cocoLabel}' score=${"%.2f".format(det.score)} " +
                "cam=(${"%.2f".format(det.normCenterX)},${"%.2f".format(det.normCenterY)}) " +
                "box=(${"%.2f".format(det.boxNormW)},${"%.2f".format(det.boxNormH)}) " +
                "head=$headStr depth=${"%.2f".format(det.estimatedDepthM)}m($depthTag) " +
                "pos=(${"%.2f".format(finalPos.x)},${"%.2f".format(finalPos.y)},${"%.2f".format(finalPos.z)})"
        )
    }

    private fun promoteDetectionToPin(
        cocoLabel: String,
        worldPos: Vector3,
        boxW: Float,
        boxH: Float,
        boxD: Float,
        state: EchoLociUiState,
        nowMs: Long,
    ) {
        val liveSlots = hotspotSlots.filter { it.isLivePin && !it.isNativeAnchor }
        if (liveSlots.size >= MAX_PINNED_OBJECTS) {
            val evict = liveSlots
                .filterNot { focusedCocoLabel != null && it.cocoLabel.equals(focusedCocoLabel, ignoreCase = true) }
                .minByOrNull { it.lastSeenMs }
                ?: liveSlots.minByOrNull { it.lastSeenMs }
            if (evict != null) {
                removeSlot(evict)
            }
        }
        spawnPinEntity(
            cocoLabel = cocoLabel,
            worldPos = worldPos,
            state = state,
            isLivePin = true,
            nowMs = nowMs,
            boxW = boxW,
            boxH = boxH,
            boxD = boxD,
        )
        refreshFocusedMaterials()
    }

    private fun syncSimHotspotsIfNeeded(state: EchoLociUiState, forceRebuild: Boolean = false) {
        val activeLang = state.currentBookMeta?.language ?: state.settings.selectedLanguage
        val activeLabel = state.activeDetectedCocoLabel?.trim()?.takeIf { it.isNotEmpty() }
        val customSimLabel = activeLabel?.takeIf { label ->
            DESK_PRESETS.none { it.cocoLabel.equals(label, ignoreCase = true) }
        }

        val nextKey = VisionRenderKey(
            language = activeLang,
            cocoCount = state.cocoObjects.size,
            useLiveCamera = false,
            customSimLabel = customSimLabel?.lowercase(),
        )
        if (forceRebuild || nextKey != currentKey) {
            currentKey = nextKey
            clearHotspots()
            val spotsToRender = ArrayList<HotspotSpec>(DESK_PRESETS.size + 1)
            spotsToRender.addAll(DESK_PRESETS)
            if (!customSimLabel.isNullOrBlank()) {
                val mapped = findMapping(state.cocoObjects, customSimLabel)
                spotsToRender.add(
                    HotspotSpec(
                        cocoLabel = mapped?.cocoLabel ?: customSimLabel,
                        pos = Vector3(0.0f, 1.32f, -1.02f),
                    )
                )
            }
            val nowMs = System.currentTimeMillis()
            for (spot in spotsToRender) {
                spawnPinEntity(
                    cocoLabel = spot.cocoLabel,
                    worldPos = spot.pos,
                    state = state,
                    isLivePin = false,
                    nowMs = nowMs,
                )
            }
            refreshFocusedMaterials()
        }
    }

    private fun ensureSharedMeshes(): Pair<MeshResource, MeshResource> {
        val diamondMesh = sharedDiamondMesh ?: MeshResource.createBox(
            BoxOption(Vector3(0.022f, 0.022f, 0.022f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setCornerRadius(0.004f)
                .setName("vision_diamond_beacon")
        ).apply {
            toGlobal()
            sharedDiamondMesh = this
        }

        val haloMesh = sharedHaloMesh ?: MeshResource.createTorus(0.030f, 0.025f).apply {
            toGlobal()
            sharedHaloMesh = this
        }
        return diamondMesh to haloMesh
    }

    private fun ensureSharedUnitBoxMesh(): MeshResource {
        return sharedUnitBoxMesh?.takeIf { it.valid } ?: MeshResource.createBox(
            BoxOption(Vector3(1f, 1f, 1f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setName("vision_ar_unit_box")
        ).apply {
            toGlobal()
            sharedUnitBoxMesh = this
        }
    }

    private fun layoutArBoxEdges(edges: List<Entity>, w: Float, h: Float, d: Float) {
        if (edges.size < 12) return
        val hw = w * 0.5f
        val hh = h * 0.5f
        val hd = d * 0.5f
        val t = 0.0026f
        // 4 X-aligned edges (top/bottom x front/back)
        edges[0].components.get<TransformComponent>()?.apply { setPosition(Vector3(0f, hh, hd)); setScaleVector(Vector3(w + t, t, t)) }
        edges[1].components.get<TransformComponent>()?.apply { setPosition(Vector3(0f, -hh, hd)); setScaleVector(Vector3(w + t, t, t)) }
        edges[2].components.get<TransformComponent>()?.apply { setPosition(Vector3(0f, hh, -hd)); setScaleVector(Vector3(w + t, t, t)) }
        edges[3].components.get<TransformComponent>()?.apply { setPosition(Vector3(0f, -hh, -hd)); setScaleVector(Vector3(w + t, t, t)) }
        // 4 Y-aligned vertical edges
        edges[4].components.get<TransformComponent>()?.apply { setPosition(Vector3(-hw, 0f, hd)); setScaleVector(Vector3(t, h + t, t)) }
        edges[5].components.get<TransformComponent>()?.apply { setPosition(Vector3(hw, 0f, hd)); setScaleVector(Vector3(t, h + t, t)) }
        edges[6].components.get<TransformComponent>()?.apply { setPosition(Vector3(-hw, 0f, -hd)); setScaleVector(Vector3(t, h + t, t)) }
        edges[7].components.get<TransformComponent>()?.apply { setPosition(Vector3(hw, 0f, -hd)); setScaleVector(Vector3(t, h + t, t)) }
        // 4 Z-aligned depth edges
        edges[8].components.get<TransformComponent>()?.apply { setPosition(Vector3(-hw, hh, 0f)); setScaleVector(Vector3(t, t, d + t)) }
        edges[9].components.get<TransformComponent>()?.apply { setPosition(Vector3(hw, hh, 0f)); setScaleVector(Vector3(t, t, d + t)) }
        edges[10].components.get<TransformComponent>()?.apply { setPosition(Vector3(-hw, -hh, 0f)); setScaleVector(Vector3(t, t, d + t)) }
        edges[11].components.get<TransformComponent>()?.apply { setPosition(Vector3(hw, -hh, 0f)); setScaleVector(Vector3(t, t, d + t)) }
    }

    private fun spawnPinEntity(
        cocoLabel: String,
        worldPos: Vector3,
        state: EchoLociUiState,
        isLivePin: Boolean,
        nowMs: Long,
        boxW: Float = 0.24f,
        boxH: Float = 0.24f,
        boxD: Float = 0.18f,
        fixedYawDegOverride: Float? = null,
        isNativeAnchor: Boolean = false,
        nativeAnchorUuid: UUID? = null,
    ) {
        if (!rootEntity.valid) return
        val unitBoxMesh = ensureSharedUnitBoxMesh()
        val mapping = findMapping(state.cocoObjects, cocoLabel)
        val canonicalLabel = mapping?.cocoLabel ?: cocoLabel

        val headPos = currentHmdLocalPos()
        val yawToViewer = computeYawTowardViewer(worldPos, headPos)
        val initialScale = computeDistanceScale(distanceVec3(headPos, worldPos))
        val invScale = (1f / initialScale).coerceIn(0.4f, 2.5f)
        val slotRoot = Entity().apply {
            setName("vision_hotspot_${sanitizeName(canonicalLabel)}")
            components.get<TransformComponent>()?.apply {
                setPosition(worldPos)
                setEulerAngles(EulerAngles(0f, yawToViewer, 0f))
                setScaleVector(Vector3(initialScale, initialScale, initialScale))
            }
            // No collider on slotRoot or wireframe box — only the floating word plaque above is clickable!
        }

        val slotOwnedResources = ArrayList<Resource>(12)

        // Pure wireframe 3D AR bounding box (YOLO objects only; PICO native anchors keep word card without giant box)
        val arBoxRoot = Entity().apply {
            setName("vision_arbox_${sanitizeName(canonicalLabel)}")
            components.get<TransformComponent>()?.setScaleVector(Vector3(invScale, invScale, invScale))
            enabled = !isNativeAnchor
        }
        val arBoxEdgeMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.32f, 0.95f, 1.00f, 1f))
            setOpacity(0.90f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { slotOwnedResources.add(it) }
        val arBoxEdgeEntities = ArrayList<Entity>(if (isNativeAnchor) 0 else 12)
        if (!isNativeAnchor) {
            for (eIdx in 0 until 12) {
                val edgeEnt = ModelEntity(unitBoxMesh, arBoxEdgeMaterial).apply {
                    setName("vision_arbox_edge_${sanitizeName(canonicalLabel)}_$eIdx")
                }
                arBoxRoot.addChild(edgeEnt)
                arBoxEdgeEntities.add(edgeEnt)
            }
            layoutArBoxEdges(arBoxEdgeEntities, boxW, boxH, boxD)
        }
        slotRoot.addChild(arBoxRoot)

        val topY = (boxH * 0.5f * invScale) + 0.048f
        val tagsContainer = Entity().apply {
            setName("vision_tags_${sanitizeName(canonicalLabel)}")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, topY, 0f))
        }
        slotRoot.addChild(tagsContainer)

        val enText = (mapping?.enWord ?: canonicalLabel).ifBlank { canonicalLabel }
        val zhMeaning = MagicWordPlaque3D.formatConciseChineseMeaning(
            mapping?.meaningZh.orEmpty(),
        )
        val plaqueBmp = MagicWordPlaque3D.renderP1PlaqueBitmap(
            context = context,
            englishWord = enText,
            chineseMeaning = zhMeaning,
            phoneticOrHint = "",
            showSpeaker = false,
            gemAccent = MagicWordPlaque3D.GemAccent.SAPPHIRE,
            goldWordAccent = false,
            visualStyle = MagicWordPlaque3D.PlaqueVisualStyle.VISION_HOLO_PILL,
        )
        val thickPlaque = MagicWordPlaque3D.createThickPlaqueEntity(
            namePrefix = "vision_p1_${sanitizeName(canonicalLabel)}",
            widthM = 0.285f,
            heightM = 0.118f,
            depthM = 0.010f,
            frontBitmap = plaqueBmp,
            gemAccent = MagicWordPlaque3D.GemAccent.SAPPHIRE,
            includeSlotRing = false,
            slotDropM = 0.0f,
            context = context,
            own = { slotOwnedResources.add(it) },
        )
        plaqueBmp.recycle()
        thickPlaque.root.components.get<TransformComponent>()?.setPosition(Vector3(0f, 0.068f, 0f))
        // Attach clickable collider strictly to the floating word plaque above the wireframe box (box has zero collider)
        val plaqueCollider = ShapeResource.createBox(Vector3(0.285f, 0.118f, 0.024f)).also { slotOwnedResources.add(it) }
        val plaquePhysMat = PhysicsMaterialResource().also { slotOwnedResources.add(it) }
        thickPlaque.root.components.set(CollisionComponent(listOf(plaqueCollider), plaquePhysMat))
        thickPlaque.root.components.set(InteractableComponent())
        thickPlaque.root.components.set(HoverEffectComponent())
        tagsContainer.addChild(thickPlaque.root)
        entityIdToCocoLabel[thickPlaque.root.id] = canonicalLabel
        entityIdToCocoLabel[thickPlaque.frontEntity.id] = canonicalLabel

        rootEntity.addChild(slotRoot)

        hotspotSlots.add(
            HotspotVisualSlot(
                cocoLabel = canonicalLabel,
                root = slotRoot,
                tagsContainer = tagsContainer,
                arBoxRoot = arBoxRoot,
                arBoxEdgeEntities = arBoxEdgeEntities,
                arBoxEdgeMaterial = arBoxEdgeMaterial,
                basePos = worldPos,
                fixedBoxYawDeg = fixedYawDegOverride ?: yawToViewer,
                boxW = boxW,
                boxH = boxH,
                boxD = boxD,
                isLivePin = isLivePin,
                isNativeAnchor = isNativeAnchor,
                nativeAnchorUuid = nativeAnchorUuid,
                lastSeenMs = nowMs,
                currentScale = initialScale,
                ownedResources = slotOwnedResources,
            )
        )
    }

    private fun removeSlot(slot: HotspotVisualSlot) {
        entityIdToCocoLabel.entries.removeIf { entry ->
            entry.key == slot.root.id ||
                entry.key == slot.tagsContainer.id
        }
        destroyEntitySafely(slot.root)
        slot.ownedResources.asReversed().forEach { res -> runCatching { res.close() } }
        slot.ownedResources.clear()
        hotspotSlots.remove(slot)
    }

    private fun refreshFocusedMaterials() {
        val activeLabel = focusedCocoLabel
        for (slot in hotspotSlots) {
            val isFocused = activeLabel != null && slot.cocoLabel.equals(activeLabel, ignoreCase = true)
            if (isFocused) {
                slot.arBoxEdgeMaterial.setBaseColor(Color4(1.00f, 0.88f, 0.36f, 1f))
                slot.arBoxEdgeMaterial.setOpacity(0.96f)
            } else {
                slot.arBoxEdgeMaterial.setBaseColor(Color4(0.32f, 0.95f, 1.00f, 1f))
                slot.arBoxEdgeMaterial.setOpacity(0.90f)
            }
        }
    }

    private fun startAnimationLoop() {
        animationJob?.cancel()
        animationJob = scope.launch(Dispatchers.Main.immediate) {
            var elapsedSec = 0f
            val stepMs = 16L
            while (isActive && active && !disposed) {
                val dt = stepMs / 1000f
                elapsedSec += dt
                updateHeadTurnSpeed()
                pollAirDoublePinchToReopenConsole()
                val activeLabel = focusedCocoLabel
                val hmdSnap = currentHmdPoseSnapshot()
                val headPos = hmdSnap?.let { worldToRootLocal(it.position) } ?: Vector3(0f, 1.45f, 0f)

                hotspotSlots.forEachIndexed { idx, slot ->
                    if (!slot.root.valid) return@forEachIndexed
                    val isFocused = activeLabel != null &&
                        slot.cocoLabel.equals(activeLabel, ignoreCase = true)
                    val distM = distanceVec3(headPos, slot.basePos)
                    val distScale = computeDistanceScale(distM)
                    val targetScale = distScale * (if (isFocused) 1.18f else 1.0f)
                    slot.currentScale += (targetScale - slot.currentScale) * 0.16f

                    // Keep live-pinned words rock-steady on the physical object with only subtle breathing
                    val bobAmp = if (slot.isLivePin) 0.0025f else 0.006f
                    val bob = bobAmp * sin(elapsedSec * 2.0f + idx * 1.1f)
                    val yawToViewer = computeYawTowardViewer(slot.basePos, headPos)
                    slot.root.components.get<TransformComponent>()?.apply {
                        setPosition(
                            Vector3(
                                slot.basePos.x,
                                slot.basePos.y + bob,
                                slot.basePos.z,
                            )
                        )
                        setEulerAngles(EulerAngles(0f, yawToViewer, 0f))
                        setScaleVector(Vector3(slot.currentScale, slot.currentScale, slot.currentScale))
                    }
                    // Keep wireframe AR bounding box completely stationary in world space (fixed orientation & true meters)
                    val invScale = (1f / slot.currentScale).coerceIn(0.4f, 2.5f)
                    if (slot.arBoxRoot.valid) {
                        slot.arBoxRoot.components.get<TransformComponent>()?.apply {
                            setScaleVector(Vector3(invScale, invScale, invScale))
                            setEulerAngles(EulerAngles(0f, slot.fixedBoxYawDeg - yawToViewer, 0f))
                        }
                    }
                    layoutArBoxEdges(slot.arBoxEdgeEntities, slot.boxW, slot.boxH, slot.boxD)
                    if (slot.tagsContainer.valid) {
                        val rawTopWorldOffset = if (slot.isNativeAnchor) {
                            val maxComfortableOffset = ((headPos.y + 0.35f) - slot.basePos.y).coerceAtLeast(0.06f)
                            minOf(slot.boxH * 0.5f, maxComfortableOffset).coerceAtLeast(0.06f)
                        } else {
                            slot.boxH * 0.5f
                        }
                        slot.tagsContainer.components.get<TransformComponent>()?.setPosition(
                            Vector3(0f, (rawTopWorldOffset * invScale) + 0.048f, 0f)
                        )
                        if (isFocused) {
                            val detailCallback = onWordDetailPoseUpdated
                            if (detailCallback != null) {
                                val (detailPos, detailRot, detailScale) = computeDetailPoseForSlot(slot, headPos, bob)
                                detailCallback.invoke(detailPos, detailRot, detailScale)
                            }
                        }
                    }
                }
                delay(stepMs)
            }
        }
    }

    private fun computeDistanceScale(distMeters: Float): Float =
        (0.20f + 0.66f * distMeters).coerceIn(0.45f, 1.90f)

    private fun computeYawTowardViewer(anchorPos: Vector3, headPos: Vector3): Float {
        val dx = headPos.x - anchorPos.x
        val dz = headPos.z - anchorPos.z
        return (atan2(dx.toDouble(), dz.toDouble()) * 180.0 / PI).toFloat()
    }

    private fun distanceVec3(a: Vector3, b: Vector3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun lerpVec3(a: Vector3, b: Vector3, t: Float): Vector3 =
        Vector3(
            a.x + (b.x - a.x) * t,
            a.y + (b.y - a.y) * t,
            a.z + (b.z - a.z) * t,
        )

    private fun normalizeVec3(v: Vector3): Vector3 {
        val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(1e-4f)
        return Vector3(v.x / len, v.y / len, v.z / len)
    }

    private fun findMapping(
        mappings: List<CocoObjectMapping>,
        cocoLabel: String,
    ): CocoObjectMapping? {
        return mappings.firstOrNull { it.cocoLabel.equals(cocoLabel, ignoreCase = true) }
    }

    private fun resolveCocoLabel(entity: Entity): String? {
        var current: Entity? = entity
        var depth = 0
        while (current != null && depth < 10) {
            val label = entityIdToCocoLabel[current.id]
            if (label != null) return label
            current = runCatching {
                if (current!!.valid) current!!.getParent() else null
            }.getOrNull()
            depth++
        }
        return null
    }

    private fun clearHotspots() {
        for (slot in hotspotSlots) {
            destroyEntitySafely(slot.root)
            slot.ownedResources.asReversed().forEach { res -> runCatching { res.close() } }
            slot.ownedResources.clear()
        }
        hotspotSlots.clear()
        entityIdToCocoLabel.clear()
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

    private fun adaptiveTagScale(text: String): Float {
        val len = text.trim().length.coerceAtLeast(1)
        return if (len <= 8) 0.00105f else (0.00105f * (8f / len.toFloat())).coerceAtLeast(0.00068f)
    }

    private fun sanitizeName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_]"), "_").ifBlank { "obj" }

    companion object {
        private const val TAG = "ObjectVisionController"
        private const val VISION_TOP_DOCK_FORWARD_M = 1.05f
        private const val VISION_TOP_DOCK_Y_OFFSET_M = 0.28f
        private const val VISION_TOP_DOCK_PITCH_DEG = 10f
        private val VISION_TOP_DOCK_DEFAULT_POS = Vector3(0f, 1.55f + VISION_TOP_DOCK_Y_OFFSET_M, -VISION_TOP_DOCK_FORWARD_M)
        private val VISION_TOP_DOCK_DEFAULT_ROT = EulerAngles(VISION_TOP_DOCK_PITCH_DEG, 0f, 0f)

        private const val MERGE_RADIUS_M = 1.05f
        private const val PENDING_RADIUS_M = 0.55f
        private const val POSITION_DEADZONE_M = 0.06f
        private const val POSITION_EMA_ALPHA = 0.18f
        private const val CONFIRM_HITS_REQUIRED = 2
        private const val IMMEDIATE_CONFIRM_SCORE = 0.58f
        private const val PENDING_EXPIRE_MS = 1600L
        private const val GRACE_BEFORE_FOV_COUNT_MS = 2500L
        private const val IN_FOV_DOT_THRESHOLD = 0.65f
        private const val IN_FOV_RETIRE_MS = 18_000L
        private const val MAX_PINNED_OBJECTS = 30

        private val COLOR_GOLD_GLOW = Color4(0.78f, 0.54f, 0.16f, 1f)
        private val COLOR_BEACON_BASE = Color4(0.84f, 0.94f, 1.0f, 0.85f)
        private val COLOR_BEACON_FOCUSED = Color4(0.99f, 0.88f, 0.58f, 0.94f)
        private val COLOR_BEACON_IDLE_GLOW = Color4(0.28f, 0.62f, 0.85f, 1f)
        private val COLOR_HALO_IDLE = Color4(0.35f, 0.76f, 0.98f, 1f)
        private val COLOR_HALO_FOCUSED = Color4(0.88f, 0.62f, 0.20f, 1f)

        private val DESK_PRESETS = listOf(
            HotspotSpec("cup", Vector3(-0.28f, 1.10f, -1.14f)),
            HotspotSpec("laptop", Vector3(0.0f, 1.12f, -1.16f)),
            HotspotSpec("book", Vector3(0.30f, 1.10f, -1.12f)),
            HotspotSpec("potted plant", Vector3(0.50f, 1.24f, -1.19f)),
        )
    }
}
