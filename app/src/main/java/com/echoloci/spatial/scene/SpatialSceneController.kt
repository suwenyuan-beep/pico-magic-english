package com.echoloci.spatial.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import androidx.annotation.MainThread
import com.echoloci.spatial.model.AppScreen
import com.echoloci.spatial.model.CompanionMentorCatalog
import com.echoloci.spatial.model.CompanionMood
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.ShadowingFontStyle
import com.echoloci.spatial.model.ShadowingPhase
import com.echoloci.spatial.model.ShadowingTextColor
import com.echoloci.spatial.model.ShadowingTextDisplayMode
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.state.EchoLociStore
import com.echoloci.spatial.text3d.BuiltTextMesh
import com.echoloci.spatial.text3d.SpatialText3DMeshFactory
import com.echoloci.spatial.text3d.Text3DStyle
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.BoxOption
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PrimitiveBoxTopology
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Primary 3D stage & volumetric scene controller for EchoLoci.
 *
 * Manages:
 * - Light setup and screen-specific 3D extruded typography + closed 3D vocabulary books
 * - Fixed-position book focus & halo animation in [AppScreen.BOOK_SELECT]
 * - Global `triggerMindAbsorb` flight-to-forehead orb animations
 */
class SpatialSceneController(
    private val rootContent: SpatialViewContent,
    private val textFactory: SpatialText3DMeshFactory,
    private val scope: CoroutineScope,
    private val store: EchoLociStore,
    private val context: Context,
    coordinateOffset: Vector3 = Vector3.ZERO,
    private val isPlanarMode: Boolean = false,
    private val planarHomeBookPos: Vector3? = null,
    private val planarMasteredOrbY: Float? = null,
    private val onMasteredOrbHoverChanged: (Boolean) -> Unit = {},
    private val onHomeBookSummonCompanion: () -> Unit = {},
) {
    private val masteredOrbPos: Vector3
        get() = if (latestState.screen == AppScreen.SHADOWING_STUDY &&
            latestState.settings.shadowingEnvironment.isImmersiveVirtual
        ) {
            classroomLocalToWorld(0.08f, 2.81f, -2.90f)
        } else {
            Vector3(
                MASTERED_ORB_POS.x,
                planarMasteredOrbY ?: MASTERED_ORB_POS.y,
                MASTERED_ORB_POS.z,
            )
        }
    private val selectorHaloYOffset: Float
        get() = if (isPlanarMode) -0.112f else SELECTOR_HALO_Y_OFFSET
    private val rootEntity = Entity().apply {
        setName("echoloci_spatial_scene_root")
        val transform = components.get<TransformComponent>()
            ?: TransformComponent().also { components.set(it) }
        transform.setPosition(coordinateOffset)
    }
    private val stageLayerEntity = Entity().apply {
        setName("echoloci_stage_layer")
    }
    private val effectsLayerEntity = Entity().apply {
        setName("echoloci_effects_layer")
    }

    private val tapHandlers = HashMap<Long, () -> Unit>()
    private val stageOwnedEntities = ArrayList<Entity>()
    private val activeBookHandles = ArrayList<BookEntityHandle>()
    private val selectorSlots = ArrayList<SelectorBookSlot>()
    private var selectorHaloRoot: Entity? = null
    private var selectorInnerHaloEntity: Entity? = null
    private var selectorOuterHaloEntity: Entity? = null
    private var selectorInnerHaloMat: UnlitMaterial? = null
    private var selectorOuterHaloMat: UnlitMaterial? = null
    private var selectorHaloCurrentPos: Vector3 = Vector3(0f, 1.17f, -1.19f)
    private val selectorOwnedResources = ArrayList<Resource>()
    private val activeAbsorbJobs = HashSet<Job>()
    private val activeAbsorbEntities = HashSet<Entity>()

    private var animationJob: Job? = null
    private var latestState: EchoLociUiState = EchoLociUiState()
    private var currentSceneKey: SceneRenderKey? = null
    private var disposed = false

    private var lastClosedWorldPos: Vector3 = Vector3(-0.46f, 1.32f, -1.20f)
    private var lastClosedYawDeg: Float = 16f
    private var lastClosedScale: Float = 1.0f

    // Animated splash stage handles (opening 3D magic grimoire + 3D hero words burst)
    private var welcomeBookHandle: MagicSplashBookHandle? = null
    private var welcomeBookBasePos: Vector3 = Vector3(0f, 1.245f, -1.115f)
    private var welcomeRingOuterEntity: Entity? = null
    private var welcomeRingInnerEntity: Entity? = null
    private var welcomePrepJob: Job? = null
    private val welcomeBurstWords = ArrayList<WelcomeBurstWord>()
    private val welcomeMotes = ArrayList<WelcomeMote>()
    private val welcomeOwnedResources = ArrayList<Resource>()

    private data class WelcomeBurstWord(
        val entity: Entity,
        val startPos: Vector3,
        val targetPos: Vector3,
        val targetPitch: Float,
        val targetYaw: Float,
        val targetRoll: Float,
        val launchSec: Float,
        val flightDurSec: Float,
        val arcHeight: Float,
        val spinYawDeg: Float,
        val hoverPhase: Float,
    )

    private data class WelcomeMote(
        val entity: Entity,
        val startPos: Vector3,
        val targetPos: Vector3,
        val launchSec: Float,
        val phase: Float,
        val speed: Float,
        val ampY: Float,
        val baseScale: Float = 1f,
    )

    private var activeSingleBookEntity: Entity? = null
    private var activeSingleBookBasePos: Vector3 = Vector3(-0.46f, 1.32f, -1.20f)
    private var activeSingleBookBaseYaw: Float = HOME_BOOK_DEFAULT_YAW_DEG
    private var activeSingleBookHasPedestal: Boolean = false
    private var homeBookDragYawOffset: Float = 0f
    private var homeBookDragPitchOffset: Float = 0f
    private var homeBookDragActive: Boolean = false
    private var homeBookDragVelocityYaw: Float = 0f
    private var lastHomeBookDragEndMs: Long = 0L
    private var activeSelectorDragBookId: String? = null
    private var lastSelectorDragEndMs: Long = 0L
    private val pedestalOwnedResources = ArrayList<Resource>()

    private var shadowingWordGroupEntity: Entity? = null
    private val shadowingOwnedResources = ArrayList<Resource>()
    private val activeOutgoingWordJobs = HashSet<Job>()
    private val activeOutgoingWordEntities = HashSet<Entity>()
    private var shadowingSlideInJob: Job? = null
    private var shadowingSlideOffsetX: Float = 0f
    private var shadowingSlideScale: Float = 1f
    private var shadowingDragActive: Boolean = false
    private var shadowingDragOffsetX: Float = 0f
    private var shadowingDragTriggered: Boolean = false
    private var lastShadowingDragEndMs: Long = 0L
    private var shadowingWordBasePos: Vector3 = Vector3(0f, 1.40f, -1.200f)
    private var shadowingWordScaleMul: Float = 1f
    private var classroomAnchorX: Float = 0f
    private var classroomAnchorY: Float = 0f
    private var classroomAnchorZ: Float = 0f
    private var classroomYawDeg: Float = 0f
    private var isShadowingForeignSpeaking: Boolean = false

    fun setClassroomPose(anchorX: Float, anchorY: Float, anchorZ: Float, yawDeg: Float) {
        classroomAnchorX = anchorX
        classroomAnchorY = anchorY
        classroomAnchorZ = anchorZ
        classroomYawDeg = yawDeg
    }

    private fun classroomLocalToWorld(lx: Float, ly: Float, lz: Float): Vector3 {
        val rad = classroomYawDeg.toDouble() * Math.PI / 180.0
        val c = kotlin.math.cos(rad).toFloat()
        val s = kotlin.math.sin(rad).toFloat()
        return Vector3(
            x = classroomAnchorX + lx * c + lz * s,
            y = ly + classroomAnchorY,
            z = classroomAnchorZ - lx * s + lz * c,
        )
    }

    private var masteredOrbRoot: Entity? = null
    private var masteredOrbCoreEntity: Entity? = null
    private var masteredOrbRingEntity: Entity? = null
    private var masteredOrbCheckEntity: Entity? = null
    private val masteredOrbOwnedResources = ArrayList<Resource>()
    private val activeOrbRippleJobs = HashSet<Job>()
    private val activeOrbRippleEntities = HashSet<Entity>()
    private var isMasteredOrbHovered: Boolean = false
    private var masteredOrbHoverBoost: Float = 1f
    private var masteredOrbPulseBoost: Float = 1f
    private var nextOutgoingWordAbsorbsToOrb: Boolean = false

    private data class SelectorBookSlot(
        val bookId: String,
        val entity: Entity,
        var currentX: Float,
        var currentY: Float,
        var currentZ: Float,
        var currentYaw: Float,
        var currentScale: Float,
        var dragYawOffset: Float = 0f,
        var dragVelocityYaw: Float = 0f,
    )

    private data class SceneRenderKey(
        val screen: AppScreen,
        val bookSelectLanguage: Language,
        val selectorBookIds: List<String>,
        val selectedBookId: String?,
        val selectedBookTitle: String?,
        val selectedBookSubtitle: String?,
        val selectedBookLanguage: Language?,
        val shadowingWordId: String?,
        val shadowingWordText: String?,
        val shadowingReading: String?,
        val shadowingTextMode: ShadowingTextDisplayMode,
        val shadowingFontStyle: ShadowingFontStyle,
        val shadowingTextColor: ShadowingTextColor,
        val shadowingTransitionSeq: Long,
        val selectedCompanionId: String,
    )

    private var roamingCompanionRoot: Entity? = null
    private val roamingCompanionMoodEntities = HashMap<CompanionMood, ModelEntity>()
    private val roamingCompanionOwnedResources = ArrayList<Resource>()
    private var roamingCompanionX: Float = -1.24f
    private var roamingCompanionZ: Float = -1.76f
    private var roamingCompanionYawDeg: Float = 32f
    private var roamingCompanionWaypointIdx: Int = 0
    private var roamingCompanionPauseSec: Float = 2.8f
    private var roamingCompanionTapCount: Int = 0
    private var roamingCompanionActiveMood: CompanionMood = CompanionMood.IDLE

    private val magicRomanSerifBold: Typeface by lazy {
        runCatching {
            Typeface.createFromAsset(context.assets, "fonts/magic_roman_serif_bold.ttf")
        }.getOrElse { Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    }
    private var lastRandomColorWordId: String? = null
    private var lastRandomResolvedColor: ShadowingTextColor = ShadowingTextColor.PURE_GOLD
    private var lastRenderedShadowingWordId: String? = null

    init {
        MagicWordPlaque3D.init(context)
        setupLightingAndLayers()
        runCatching {
            if (rootEntity.valid) {
                rootContent.addEntity(rootEntity)
            }
        }
    }

    private fun setupLightingAndLayers() {
        val keyLight = Entity().apply {
            setName("echoloci_key_light")
            components.set(DirectionalLightComponent(Color4(1.0f, 0.97f, 0.90f, 1f), 420f))
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(-24f, 18f, 0f))
        }
        val frontFillLight = Entity().apply {
            setName("echoloci_front_fill_light")
            components.set(DirectionalLightComponent(Color4(1.0f, 0.96f, 0.88f, 1f), 340f))
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(-10f, 0f, 0f))
        }
        val fillLight = Entity().apply {
            setName("echoloci_fill_light")
            components.set(DirectionalLightComponent(Color4(0.86f, 0.92f, 1.0f, 1f), 220f))
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(20f, -26f, 0f))
        }
        val goldRimLight = Entity().apply {
            setName("echoloci_gold_rim_light")
            components.set(DirectionalLightComponent(Color4(1.0f, 0.88f, 0.62f, 1f), 260f))
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(14f, 148f, 0f))
        }

        rootEntity.addChild(keyLight)
        rootEntity.addChild(frontFillLight)
        rootEntity.addChild(fillLight)
        rootEntity.addChild(goldRimLight)
        rootEntity.addChild(stageLayerEntity)
        rootEntity.addChild(effectsLayerEntity)
    }

    /**
     * Synchronizes the 3D spatial scene with [state].
     */
    @MainThread
    fun renderState(state: EchoLociUiState) {
        if (disposed || !rootEntity.valid) return
        latestState = state
        isShadowingForeignSpeaking = state.screen == AppScreen.SHADOWING_STUDY &&
            (state.shadowingPhase == ShadowingPhase.PLAYING_FOREIGN_1 ||
                state.shadowingPhase == ShadowingPhase.PLAYING_FOREIGN_2)

        val currentBook = state.currentBookMeta
        val selectorBooks = if (state.screen == AppScreen.BOOK_SELECT) {
            state.books.filter { it.language == state.bookSelectLanguage }.take(3).map { it.bookId }
        } else {
            emptyList()
        }
        val shadowWord = if (state.screen == AppScreen.SHADOWING_STUDY) {
            state.currentShadowingWord
        } else {
            null
        }

        val nextKey = SceneRenderKey(
            screen = state.screen,
            bookSelectLanguage = state.bookSelectLanguage,
            selectorBookIds = selectorBooks,
            selectedBookId = currentBook?.bookId,
            selectedBookTitle = currentBook?.title,
            selectedBookSubtitle = currentBook?.subtitle,
            selectedBookLanguage = currentBook?.language,
            shadowingWordId = shadowWord?.id,
            shadowingWordText = shadowWord?.word,
            shadowingReading = shadowWord?.reading,
            shadowingTextMode = state.settings.shadowingTextMode,
            shadowingFontStyle = state.settings.shadowingFontStyle,
            shadowingTextColor = state.settings.shadowingTextColor,
            shadowingTransitionSeq = state.shadowingTransitionSeq,
            selectedCompanionId = state.settings.selectedCompanionId,
        )

        if (nextKey != currentSceneKey) {
            rebuildStageForState(state, nextKey)
        }
    }

    /**
     * Toggles visibility of the foreground stage 3D entities (e.g. hiding them cleanly while
     * modal overlays like the illustrated environment picker are open in Planar mode).
     */
    @MainThread
    fun setStageLayerVisible(visible: Boolean) {
        if (disposed || !stageLayerEntity.valid) return
        if (stageLayerEntity.enabled != visible) {
            stageLayerEntity.enabled = visible
        }
    }

    /**
     * Spawns a luminous 3D extruded copy of [word] and launches it along a smooth arc toward
     * the user's forehead (`(0, 1.58, -0.55)`), dissolving strictly before crossing `z = -0.55f`.
     */
    @MainThread
    fun triggerMindAbsorb(@Suppress("UNUSED_PARAMETER") word: WordEntry) {
        // Mastered-word absorption flight animation intentionally disabled so marking mastered
        // transitions smoothly to the next word without flying 3D text into the top orb.
    }

    /**
     * Dispatches a spatial tap on [entity] (or one of its descendants) to the active stage handler.
     */
    fun handleEntityTap(entity: Entity): Boolean {
        if (disposed || !entity.valid) return false
        var current: Entity? = entity
        var depth = 0
        while (current != null && depth < 10) {
            val handler = tapHandlers[current.id]
            if (handler != null) {
                handler.invoke()
                return true
            }
            current = runCatching {
                if (current!!.valid) current!!.getParent() else null
            }.getOrNull()
            depth++
        }
        return false
    }

    /**
     * Begins an interactive drag-to-rotate gesture on the Home showcase 3D vocabulary book.
     * Pass `entity = null` when dragging anywhere within the 2D showcase alcove behind the book.
     */
    @MainThread
    fun handleHomeBookDragStart(entity: Entity? = null): Boolean {
        if (disposed || latestState.screen != AppScreen.HOME) return false
        val bookRoot = activeSingleBookEntity ?: return false
        if (!bookRoot.valid) return false
        if (entity != null && !isDescendantOf(entity, bookRoot)) return false
        homeBookDragActive = true
        homeBookDragVelocityYaw = 0f
        return true
    }

    /**
     * Rotates the Home 3D book horizontally around Y (yaw) during a pointer or spatial drag,
     * keeping pitch locked to prevent clipping into the 2D panel while preserving release inertia.
     */
    @MainThread
    fun handleHomeBookDrag(deltaX: Float, @Suppress("UNUSED_PARAMETER") deltaY: Float = 0f, isPointerPx: Boolean = true): Boolean {
        if (disposed || !homeBookDragActive || latestState.screen != AppScreen.HOME) return false
        val yawDelta = if (isPointerPx) deltaX * 0.45f else deltaX * 320f
        homeBookDragYawOffset = (homeBookDragYawOffset + yawDelta) % 360f
        homeBookDragPitchOffset = 0f
        homeBookDragVelocityYaw = yawDelta.coerceIn(-18f, 18f)
        activeSingleBookEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()
            ?.setEulerAngles(
                EulerAngles(
                    HOME_BOOK_DEFAULT_PITCH_DEG,
                    activeSingleBookBaseYaw + homeBookDragYawOffset,
                    HOME_BOOK_DEFAULT_ROLL_DEG,
                )
            )
        return true
    }

    /**
     * Finalizes the Home 3D book drag gesture, allowing smooth inertial spin decay.
     */
    @MainThread
    fun handleHomeBookDragEnd() {
        if (!homeBookDragActive) return
        homeBookDragActive = false
        lastHomeBookDragEndMs = System.currentTimeMillis()
    }

    /**
     * Begins horizontal yaw drag rotation on one of the 3D books in [AppScreen.BOOK_SELECT].
     */
    @MainThread
    fun handleSelectorBookDragStart(entity: Entity? = null): Boolean {
        if (disposed || latestState.screen != AppScreen.BOOK_SELECT) return false
        val slot = if (entity != null) {
            selectorSlots.firstOrNull { it.entity.valid && isDescendantOf(entity, it.entity) }
        } else {
            val focusedId = latestState.focusedBookIdInSelector
            selectorSlots.firstOrNull { it.bookId == focusedId } ?: selectorSlots.firstOrNull()
        } ?: return false
        activeSelectorDragBookId = slot.bookId
        slot.dragVelocityYaw = 0f
        return true
    }

    /**
     * Rotates the active 3D book horizontally around Y (yaw-only) in [AppScreen.BOOK_SELECT].
     */
    @MainThread
    fun handleSelectorBookDrag(deltaX: Float, isPointerPx: Boolean = false): Boolean {
        val targetId = activeSelectorDragBookId ?: return false
        if (disposed || latestState.screen != AppScreen.BOOK_SELECT) return false
        val slot = selectorSlots.firstOrNull { it.bookId == targetId && it.entity.valid } ?: return false
        val yawDelta = if (isPointerPx) deltaX * 0.45f else deltaX * 320f
        slot.dragYawOffset = (slot.dragYawOffset + yawDelta) % 360f
        slot.dragVelocityYaw = yawDelta.coerceIn(-18f, 18f)
        slot.entity.components.get<TransformComponent>()
            ?.setEulerAngles(EulerAngles(-4f, slot.currentYaw + slot.dragYawOffset, 0f))
        return true
    }

    /**
     * Ends horizontal drag rotation on a book selector slot, retaining smooth angular inertia.
     */
    @MainThread
    fun handleSelectorBookDragEnd() {
        if (activeSelectorDragBookId == null) return
        activeSelectorDragBookId = null
        lastSelectorDragEndMs = System.currentTimeMillis()
    }

    /**
     * Begins a gaze-pinch horizontal swipe drag if [entity] belongs to the active shadowing word.
     */
    @MainThread
    fun handleShadowingDragStart(entity: Entity): Boolean {
        if (disposed || !entity.valid || latestState.screen != AppScreen.SHADOWING_STUDY) return false
        if (!isDescendantOf(entity, shadowingWordGroupEntity)) return false
        shadowingDragActive = true
        shadowingDragTriggered = false
        shadowingDragOffsetX = 0f
        return true
    }

    /**
     * Tracks horizontal pinch-swipe offset on the shadowing word; reaching the swipe threshold
     * immediately interrupts speech and slides to the next (left swipe) or previous (right swipe) word.
     */
    @MainThread
    fun handleShadowingDrag(entity: Entity, deltaX: Float): Boolean {
        if (disposed || latestState.screen != AppScreen.SHADOWING_STUDY) return false
        if (!shadowingDragActive && !isDescendantOf(entity, shadowingWordGroupEntity)) return false
        if (!shadowingDragActive) {
            shadowingDragActive = true
            shadowingDragTriggered = false
            shadowingDragOffsetX = 0f
        }
        shadowingDragOffsetX = (shadowingDragOffsetX + deltaX).coerceIn(-0.42f, 0.42f)

        if (!shadowingDragTriggered && abs(shadowingDragOffsetX) >= SWIPE_COMMIT_THRESHOLD_M) {
            shadowingDragTriggered = true
            lastShadowingDragEndMs = System.currentTimeMillis()
            val swipedLeft = shadowingDragOffsetX < 0f
            shadowingDragActive = false
            shadowingDragOffsetX = 0f
            if (swipedLeft) {
                store.shadowNext()
            } else {
                store.shadowPrev()
            }
        }
        return true
    }

    /**
     * Finalizes a shadowing swipe drag, committing moderate flicks or springing back smoothly.
     */
    @MainThread
    fun handleShadowingDragEnd(canceled: Boolean) {
        if (!shadowingDragActive && !shadowingDragTriggered) return
        val finalOffset = shadowingDragOffsetX
        val wasTriggered = shadowingDragTriggered
        shadowingDragActive = false
        shadowingDragTriggered = false
        if (abs(finalOffset) > 0.015f) {
            lastShadowingDragEndMs = System.currentTimeMillis()
        }
        if (!canceled && !wasTriggered && abs(finalOffset) >= SWIPE_RELEASE_THRESHOLD_M) {
            lastShadowingDragEndMs = System.currentTimeMillis()
            shadowingDragOffsetX = 0f
            if (finalOffset < 0f) {
                store.shadowNext()
            } else {
                store.shadowPrev()
            }
        }
    }

    @MainThread
    fun onPointerHoverEntity(hitEntity: Entity?) {
        if (disposed || latestState.screen != AppScreen.SHADOWING_STUDY) {
            setMasteredOrbHoveredState(false)
            return
        }
        val orb = masteredOrbRoot
        val hovered = hitEntity != null && orb != null && orb.valid && isDescendantOf(hitEntity, orb)
        setMasteredOrbHoveredState(hovered)
    }

    private fun setMasteredOrbHoveredState(hovered: Boolean) {
        if (isMasteredOrbHovered != hovered) {
            isMasteredOrbHovered = hovered
            onMasteredOrbHoverChanged(hovered)
        }
    }

    /**
     * Triggers the 3D Crystal Checkmark Orb ("已学会") pulse + upward absorb arc, marks the
     * current study word mastered, and advances to the next word.
     */
    @MainThread
    fun triggerMasteredOrbAbsorbAndMark() {
        if (disposed || latestState.screen != AppScreen.SHADOWING_STUDY) return
        if (latestState.currentShadowingWord == null) return
        nextOutgoingWordAbsorbsToOrb = false
        masteredOrbPulseBoost = 1.12f
        store.markCurrentShadowingMasteredAndAdvance(masteredOrbRoot)
    }

    /**
     * Cancels stage animations and destroys procedural 3D entities safely.
     */
    @MainThread
    fun dispose() {
        if (disposed) return
        disposed = true

        animationJob?.cancel()
        animationJob = null
        shadowingSlideInJob?.cancel()
        shadowingSlideInJob = null

        activeAbsorbJobs.toList().forEach { it.cancel() }
        activeAbsorbJobs.clear()
        activeAbsorbEntities.toList().forEach { destroyEntitySafely(it) }
        activeAbsorbEntities.clear()

        activeOrbRippleJobs.toList().forEach { it.cancel() }
        activeOrbRippleJobs.clear()
        activeOrbRippleEntities.toList().forEach { destroyEntitySafely(it) }
        activeOrbRippleEntities.clear()

        activeOutgoingWordJobs.toList().forEach { it.cancel() }
        activeOutgoingWordJobs.clear()
        activeOutgoingWordEntities.toList().forEach { destroyEntitySafely(it) }
        activeOutgoingWordEntities.clear()

        clearStageEntities()
        store.setSpatialSpeechAnchor(null)

        runCatching {
            if (rootEntity.valid) {
                rootContent.removeEntity(rootEntity)
                rootEntity.destroy(true)
            }
        }
    }

    private fun rebuildStageForState(state: EchoLociUiState, nextKey: SceneRenderKey) {
        val prevKey = currentSceneKey
        val previousScreen = prevKey?.screen
        if (previousScreen == AppScreen.SHADOWING_STUDY &&
            state.screen == AppScreen.SHADOWING_STUDY &&
            prevKey.selectedBookId == nextKey.selectedBookId
        ) {
            currentSceneKey = nextKey
            replaceShadowingWordAnimated(state)
            return
        }

        clearStageEntities()
        currentSceneKey = nextKey

        when (state.screen) {
            AppScreen.WELCOME_FIRST, AppScreen.WELCOME_BACK -> {
                val splashBookId = if (state.screen == AppScreen.WELCOME_BACK) {
                    state.currentBookMeta?.bookId ?: state.settings.selectedBookId.ifBlank { "en_cet4" }
                } else {
                    "en_cet4"
                }
                buildWelcomeStage(
                    centerPos = Vector3(0f, 1.355f, -1.125f),
                    selectedBookId = splashBookId,
                )
                store.setSpatialSpeechAnchor(null)
            }
            AppScreen.BOOK_SELECT -> {
                store.setSpatialSpeechAnchor(null)
                buildBookSelectStage(state)
            }
            AppScreen.HOME -> {
                lastClosedWorldPos = planarHomeBookPos ?: Vector3(-0.185f, 1.335f, -1.185f)
                lastClosedYawDeg = HOME_BOOK_DEFAULT_YAW_DEG
                lastClosedScale = if (isPlanarMode) 0.54f else 0.48f
                buildSingleBookStage(
                    state = state,
                    pos = lastClosedWorldPos,
                    yawDeg = lastClosedYawDeg,
                    scale = lastClosedScale,
                    includePedestal = true,
                )
                if (!isPlanarMode) {
                    buildImmersiveRoamingCompanion(state)
                }
                store.setSpatialSpeechAnchor(null)
            }
            AppScreen.WORD_LIST, AppScreen.QUIZ -> {
                store.setSpatialSpeechAnchor(null)
            }
            AppScreen.SESSION_SETUP, AppScreen.OPEN_BOOK -> {
                lastClosedWorldPos = Vector3(-0.46f, 1.32f, -1.185f)
                lastClosedYawDeg = 16f
                lastClosedScale = 1.0f
                buildSingleBookStage(
                    state = state,
                    pos = lastClosedWorldPos,
                    yawDeg = lastClosedYawDeg,
                    scale = lastClosedScale,
                )
                store.setSpatialSpeechAnchor(activeSingleBookEntity)
            }
            AppScreen.SHADOWING_STUDY -> {
                buildShadowingStage(state)
                store.setSpatialSpeechAnchor(shadowingWordGroupEntity)
            }
            AppScreen.MEMORY_PALACE,
            AppScreen.OBJECT_VISION,
            AppScreen.VOICE_CANNON,
            AppScreen.VOICE_DEFENSE -> Unit
        }

        startStageAnimationLoopIfNeeded(state.screen)
    }

    private fun buildWelcomeStage(
        centerPos: Vector3,
        selectedBookId: String? = null,
    ) {
        welcomeBookBasePos = centerPos

        // 1. Articulated 3D Magic Grimoire (uses selected book's front/back cover after onboarding)
        val bookHandle = MagicSplashBookFactory.createOpeningGrimoire(
            scale = if (isPlanarMode) 0.82f else 0.90f,
            bookId = selectedBookId,
            context = context,
        )
        bookHandle.root.components.get<TransformComponent>()?.apply {
            setPosition(
                Vector3(
                    centerPos.x - bookHandle.closedCenterOffsetX,
                    centerPos.y - 0.045f,
                    centerPos.z - 0.03f,
                )
            )
            setEulerAngles(EulerAngles(-12f, 12f, 0f))
            setScaleVector(Vector3(0.72f, 0.72f, 0.72f))
        }
        stageLayerEntity.addChild(bookHandle.root)
        welcomeBookHandle = bookHandle

        // 2. Horizontal 24K Gold Arcane Sanctuary Seal beneath the Grimoire (shifted forward so it never clips the back panel)
        val sealPos = Vector3(centerPos.x, centerPos.y - 0.088f, centerPos.z + 0.015f)
        val goldRingMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.98f, 0.82f, 0.40f, 1f))
            setEmissiveColor(Color4(0.98f, 0.78f, 0.32f, 1f) * 0.48f)
            setMetallic(0.64f)
            setRoughness(0.22f)
        }.also { welcomeOwnedResources.add(it) }

        val outerSealRoot = Entity().apply {
            setName("welcome_sanctuary_seal_outer")
            components.get<TransformComponent>()?.apply {
                setPosition(sealPos)
                setEulerAngles(EulerAngles(18f, 0f, 0f))
                setScaleVector(Vector3(0.5f, 0.5f, 0.5f))
            }
        }
        val outerSealRingMesh = MeshResource.createTorus(0.112f, 0.107f)
            .also { welcomeOwnedResources.add(it) }
        outerSealRoot.addChild(ModelEntity(outerSealRingMesh, goldRingMat).apply {
            setName("welcome_seal_outer_torus")
        })
        val starPointMesh = MeshResource.createBox(
            BoxOption(Vector3(0.010f, 0.004f, 0.010f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setName("welcome_seal_star_pt")
        ).also { welcomeOwnedResources.add(it) }
        for (k in 0 until 4) {
            val angleRad = k * (PI.toFloat() * 0.5f)
            outerSealRoot.addChild(ModelEntity(starPointMesh, goldRingMat).apply {
                setName("welcome_seal_cardinal_$k")
                components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(cos(angleRad) * 0.110f, 0.002f, sin(angleRad) * 0.110f))
                    setEulerAngles(EulerAngles(0f, 45f, 0f))
                }
            })
        }
        stageLayerEntity.addChild(outerSealRoot)
        stageOwnedEntities.add(outerSealRoot)
        welcomeRingOuterEntity = outerSealRoot

        val innerSealRingMesh = MeshResource.createTorus(0.080f, 0.077f)
            .also { welcomeOwnedResources.add(it) }
        val innerSealMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(1.00f, 0.90f, 0.62f, 1f))
            setOpacity(0.58f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { welcomeOwnedResources.add(it) }
        val innerSealEntity = ModelEntity(innerSealRingMesh, innerSealMat).apply {
            setName("welcome_sanctuary_seal_inner")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(sealPos.x, sealPos.y + 0.005f, sealPos.z))
                setEulerAngles(EulerAngles(18f, 0f, 0f))
                setScaleVector(Vector3(0.5f, 0.5f, 0.5f))
            }
        }
        stageLayerEntity.addChild(innerSealEntity)
        stageOwnedEntities.add(innerSealEntity)
        welcomeRingInnerEntity = innerSealEntity

        // 3. Golden & Champagne Starlight Sparks erupting from the book spine
        val sparkMesh = MeshResource.createBox(
            BoxOption(Vector3(0.0062f, 0.0062f, 0.0062f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setName("welcome_starlight_spark")
        ).also { welcomeOwnedResources.add(it) }
        val goldSparkMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(1.00f, 0.86f, 0.44f, 1f))
            setOpacity(0.92f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { welcomeOwnedResources.add(it) }
        val champagneSparkMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(1.00f, 0.97f, 0.88f, 1f))
            setOpacity(0.86f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { welcomeOwnedResources.add(it) }

        val spineOrigin = Vector3(centerPos.x, centerPos.y + 0.010f, centerPos.z + 0.015f)
        val sparkSpecs = listOf(
            // dx, dy, dz, launchSec, phase, speed, ampY, scale, isChampagne
            floatArrayOf(-0.22f, 0.13f, 0.055f, 0.88f, 0.3f, 1.45f, 0.014f, 1.15f, 0f),
            floatArrayOf(0.22f, 0.12f, 0.050f, 0.92f, 1.4f, 1.55f, 0.015f, 1.05f, 1f),
            floatArrayOf(-0.15f, 0.25f, 0.085f, 1.00f, 2.2f, 1.35f, 0.012f, 0.92f, 1f),
            floatArrayOf(0.16f, 0.24f, 0.080f, 1.05f, 3.1f, 1.48f, 0.014f, 1.08f, 0f),
            floatArrayOf(-0.07f, 0.30f, 0.115f, 1.14f, 4.0f, 1.25f, 0.013f, 0.95f, 0f),
            floatArrayOf(0.08f, 0.29f, 0.110f, 1.18f, 4.9f, 1.38f, 0.014f, 1.00f, 1f),
            floatArrayOf(-0.26f, 0.21f, 0.030f, 1.22f, 0.9f, 1.52f, 0.015f, 0.85f, 1f),
            floatArrayOf(0.26f, 0.20f, 0.035f, 1.26f, 2.6f, 1.30f, 0.014f, 0.90f, 0f),
            floatArrayOf(0.00f, 0.17f, 0.095f, 0.96f, 3.8f, 1.28f, 0.012f, 0.92f, 1f),
            floatArrayOf(-0.11f, 0.08f, 0.070f, 0.90f, 5.4f, 1.42f, 0.013f, 0.80f, 0f),
            floatArrayOf(0.12f, 0.09f, 0.072f, 0.94f, 1.9f, 1.36f, 0.013f, 0.84f, 1f),
            floatArrayOf(-0.04f, 0.21f, 0.060f, 1.10f, 4.4f, 1.32f, 0.012f, 0.78f, 0f),
            floatArrayOf(0.05f, 0.32f, 0.075f, 1.30f, 0.6f, 1.40f, 0.015f, 0.86f, 1f),
            floatArrayOf(-0.19f, 0.04f, 0.040f, 1.02f, 2.9f, 1.26f, 0.012f, 0.76f, 0f),
        )
        sparkSpecs.forEachIndexed { idx, spec ->
            val targetPos = Vector3(centerPos.x + spec[0], centerPos.y + spec[1], centerPos.z + spec[2])
            val mat = if (spec[8] > 0.5f) champagneSparkMat else goldSparkMat
            val sparkEntity = ModelEntity(sparkMesh, mat).apply {
                setName("welcome_starlight_spark_$idx")
                components.get<TransformComponent>()?.apply {
                    setPosition(spineOrigin)
                    setEulerAngles(EulerAngles(45f, 45f, 0f))
                    setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
                }
            }
            stageLayerEntity.addChild(sparkEntity)
            stageOwnedEntities.add(sparkEntity)
            welcomeMotes.add(
                WelcomeMote(
                    entity = sparkEntity,
                    startPos = spineOrigin,
                    targetPos = targetPos,
                    launchSec = spec[3],
                    phase = spec[4],
                    speed = spec[5],
                    ampY = spec[6],
                    baseScale = spec[7],
                )
            )
        }

        // 4. Prepare the 3 Hero 3D Words ("Magic", "English", "Wordspell") off the main thread
        //    in 24K Pure Gold + Champagne Platinum Silver, then mount hidden at the book spine.
        data class HeroWordSpec(
            val text: String,
            val color: ShadowingTextColor,
            val textSizePx: Float,
            val depthMeters: Float,
            val scaleMeters: Float,
            val emissiveBoost: Float,
            val targetPos: Vector3,
            val targetPitch: Float,
            val targetYaw: Float,
            val targetRoll: Float,
            val launchSec: Float,
            val flightDurSec: Float,
            val arcHeight: Float,
            val spinYawDeg: Float,
            val hoverPhase: Float,
        )

        val heroWordSpecs = listOf(
            HeroWordSpec(
                text = "Magic",
                color = ShadowingTextColor.PLATINUM_SILVER,
                textSizePx = 108f,
                depthMeters = 0.015f,
                scaleMeters = 0.00052f,
                emissiveBoost = 1.15f,
                targetPos = Vector3(centerPos.x - 0.182f, centerPos.y + 0.072f, centerPos.z + 0.082f),
                targetPitch = -5f,
                targetYaw = 15f,
                targetRoll = 4f,
                launchSec = 1.00f,
                flightDurSec = 0.78f,
                arcHeight = 0.044f,
                spinYawDeg = -34f,
                hoverPhase = 0.0f,
            ),
            HeroWordSpec(
                text = "English",
                color = ShadowingTextColor.PLATINUM_SILVER,
                textSizePx = 108f,
                depthMeters = 0.014f,
                scaleMeters = 0.00048f,
                emissiveBoost = 1.15f,
                targetPos = Vector3(centerPos.x + 0.182f, centerPos.y + 0.072f, centerPos.z + 0.082f),
                targetPitch = -5f,
                targetYaw = -15f,
                targetRoll = -4f,
                launchSec = 1.20f,
                flightDurSec = 0.78f,
                arcHeight = 0.044f,
                spinYawDeg = 34f,
                hoverPhase = 2.1f,
            ),
            HeroWordSpec(
                text = "Wordspell",
                color = ShadowingTextColor.PURE_GOLD,
                textSizePx = 112f,
                depthMeters = 0.018f,
                scaleMeters = 0.00052f,
                emissiveBoost = 1.28f,
                targetPos = Vector3(centerPos.x, centerPos.y + 0.136f, centerPos.z + 0.122f),
                targetPitch = -6f,
                targetYaw = 0f,
                targetRoll = 0f,
                launchSec = 1.38f,
                flightDurSec = 0.76f,
                arcHeight = 0.042f,
                spinYawDeg = 22f,
                hoverPhase = 4.2f,
            ),
        )

        welcomePrepJob?.cancel()
        welcomePrepJob = scope.launch {
            val magicTypeface = Text3DMetallicPalette.resolveTypeface(context, ShadowingFontStyle.SANS_BOLD)
            val preparedPairs = withContext(Dispatchers.Default) {
                heroWordSpecs.mapNotNull { spec ->
                    val style = Text3DMetallicPalette.buildStyle(
                        textSizePx = spec.textSizePx,
                        depthMeters = spec.depthMeters,
                        scaleMeters = spec.scaleMeters,
                        requestedColor = spec.color,
                        emissiveBoost = spec.emissiveBoost,
                    )
                    val prepared = textFactory.prepareWordGeometry(
                        text = spec.text,
                        style = style,
                        typeface = magicTypeface,
                    )
                    prepared?.let { spec to it }
                }
            }
            if (disposed || welcomeBookHandle != bookHandle) return@launch

            preparedPairs.forEach { (spec, prepared) ->
                val created = textFactory.createWordEntityFromPrepared(
                    prepared = prepared,
                    interactable = false,
                ) ?: return@forEach
                val wordEntity = created.first.apply {
                    setName("welcome_burst_word_${spec.text.lowercase()}")
                    components.get<TransformComponent>()?.apply {
                        setPosition(spineOrigin)
                        setEulerAngles(EulerAngles(28f, spec.spinYawDeg, 0f))
                        setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
                    }
                }
                stageLayerEntity.addChild(wordEntity)
                stageOwnedEntities.add(wordEntity)
                welcomeBurstWords.add(
                    WelcomeBurstWord(
                        entity = wordEntity,
                        startPos = spineOrigin,
                        targetPos = spec.targetPos,
                        targetPitch = spec.targetPitch,
                        targetYaw = spec.targetYaw,
                        targetRoll = spec.targetRoll,
                        launchSec = spec.launchSec,
                        flightDurSec = spec.flightDurSec,
                        arcHeight = spec.arcHeight,
                        spinYawDeg = spec.spinYawDeg,
                        hoverPhase = spec.hoverPhase,
                    )
                )
            }
        }
    }

    private fun selectorSlotTargetsForStage(
        bookIds: List<String>,
        focusedId: String,
    ): List<SelectorSlotTarget> {
        val baseTargets = computeSelectorSlotTargets(bookIds, focusedId)
        if (!isPlanarMode) return baseTargets
        return baseTargets.map { target ->
            val isFocused = target.scale >= SELECTOR_FOCUSED_SCALE - 0.01f
            target.copy(
                x = target.x * 0.62f,
                y = if (isFocused) 1.385f else 1.365f,
                z = target.z + 0.055f,
                scale = target.scale * 0.54f,
            )
        }
    }

    private fun buildBookSelectStage(state: EchoLociUiState) {
        val booksForLang = state.books.filter { it.language == state.bookSelectLanguage }.take(3)
        if (booksForLang.isEmpty()) return

        val targets = selectorSlotTargetsForStage(booksForLang.map { it.bookId }, state.focusedBookIdInSelector)
        val initialFocusIndex = booksForLang.indexOfFirst { it.bookId == state.focusedBookIdInSelector }
            .let { if (it >= 0) it else 0 }

        booksForLang.forEachIndexed { index, meta ->
            val target = targets[index]
            if (index == initialFocusIndex) {
                lastClosedWorldPos = Vector3(target.x, target.y, target.z)
                lastClosedYawDeg = target.yaw
                lastClosedScale = target.scale * 0.55f
            }

            val handle = Book3DEntityFactory.createClosedBookEntity(
                bookId = meta.bookId,
                title = meta.title,
                subtitle = meta.subtitle,
                isJapanese = false,
                scale = 1.0f,
                interactable = true,
                context = context,
            )
            handle.root.components.get<TransformComponent>()?.apply {
                setPosition(Vector3(target.x, target.y, target.z))
                setEulerAngles(EulerAngles(-4f, target.yaw, 0f))
                setScaleVector(Vector3(target.scale, target.scale, target.scale))
            }

            stageLayerEntity.addChild(handle.root)
            activeBookHandles.add(handle)
            selectorSlots.add(
                SelectorBookSlot(
                    bookId = meta.bookId,
                    entity = handle.root,
                    currentX = target.x,
                    currentY = target.y,
                    currentZ = target.z,
                    currentYaw = target.yaw,
                    currentScale = target.scale,
                )
            )
            registerTapRecursive(handle.root) {
                if (System.currentTimeMillis() - lastSelectorDragEndMs < PINCH_AFTER_DRAG_COOLDOWN_MS) {
                    return@registerTapRecursive
                }
                val cur = latestState
                if (cur.focusedBookIdInSelector == meta.bookId) {
                    val slot = selectorSlots.firstOrNull { it.bookId == meta.bookId }
                    lastClosedWorldPos = slot?.let { Vector3(it.currentX, it.currentY, it.currentZ) }
                        ?: Vector3(target.x, target.y, target.z)
                    lastClosedYawDeg = slot?.currentYaw ?: target.yaw
                    lastClosedScale = 0.65f
                    store.confirmBookSelection(meta.bookId)
                } else {
                    store.focusBookInSelector(meta.bookId)
                }
            }
        }

        buildSelectorFocusHalo(
            initialTarget = targets[initialFocusIndex],
            isJapanese = false,
        )
    }

    private fun buildSelectorFocusHalo(
        initialTarget: SelectorSlotTarget,
        isJapanese: Boolean,
    ) {
        val innerColor = if (isJapanese) {
            Color4(0.92f, 0.42f, 0.56f, 1f)
        } else {
            Color4(0.32f, 0.84f, 0.98f, 1f)
        }
        val outerColor = if (isJapanese) {
            Color4(0.96f, 0.58f, 0.70f, 1f)
        } else {
            Color4(0.55f, 0.90f, 1.0f, 1f)
        }

        val innerOuterR = if (isPlanarMode) 0.072f else 0.120f
        val innerInnerR = if (isPlanarMode) 0.066f else 0.111f
        val outerOuterR = if (isPlanarMode) 0.095f else 0.165f
        val outerInnerR = if (isPlanarMode) 0.084f else 0.146f

        val innerMesh = MeshResource.createTorus(innerOuterR, innerInnerR).also { selectorOwnedResources.add(it) }
        val outerMesh = MeshResource.createTorus(outerOuterR, outerInnerR).also { selectorOwnedResources.add(it) }
        val innerMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(innerColor)
            setOpacity(0.86f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { selectorOwnedResources.add(it) }
        val outerMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(outerColor)
            setOpacity(0.36f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { selectorOwnedResources.add(it) }

        selectorHaloCurrentPos = Vector3(
            initialTarget.x,
            initialTarget.y + selectorHaloYOffset,
            initialTarget.z,
        )
        val haloRoot = Entity().apply {
            setName("book_select_focus_halo")
            components.get<TransformComponent>()?.apply {
                setPosition(selectorHaloCurrentPos)
                setEulerAngles(EulerAngles(0f, initialTarget.yaw, 0f))
            }
        }
        val innerEntity = ModelEntity(innerMesh, innerMat).apply {
            setName("book_select_halo_inner")
        }
        val outerEntity = ModelEntity(outerMesh, outerMat).apply {
            setName("book_select_halo_outer")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, -0.004f, 0f))
        }
        haloRoot.addChild(innerEntity)
        haloRoot.addChild(outerEntity)
        stageLayerEntity.addChild(haloRoot)
        stageOwnedEntities.add(haloRoot)

        selectorHaloRoot = haloRoot
        selectorInnerHaloEntity = innerEntity
        selectorOuterHaloEntity = outerEntity
        selectorInnerHaloMat = innerMat
        selectorOuterHaloMat = outerMat
    }

    private fun buildSingleBookStage(
        state: EchoLociUiState,
        pos: Vector3,
        yawDeg: Float,
        scale: Float,
        includePedestal: Boolean = false,
    ) {
        val meta = state.currentBookMeta ?: return
        activeSingleBookBasePos = pos
        activeSingleBookBaseYaw = yawDeg
        activeSingleBookHasPedestal = includePedestal
        homeBookDragYawOffset = 0f
        homeBookDragPitchOffset = 0f
        homeBookDragActive = false
        homeBookDragVelocityYaw = 0f

        val handle = Book3DEntityFactory.createClosedBookEntity(
            bookId = meta.bookId,
            title = meta.title,
            subtitle = meta.subtitle,
            isJapanese = false,
            scale = scale,
            interactable = true,
            enableHoverEffect = !includePedestal,
            context = context,
        )
        handle.root.components.get<TransformComponent>()?.apply {
            setPosition(pos)
            setEulerAngles(
                if (includePedestal) {
                    EulerAngles(
                        HOME_BOOK_DEFAULT_PITCH_DEG,
                        yawDeg,
                        HOME_BOOK_DEFAULT_ROLL_DEG,
                    )
                } else {
                    EulerAngles(0f, yawDeg, 0f)
                }
            )
        }
        stageLayerEntity.addChild(handle.root)
        activeBookHandles.add(handle)
        activeSingleBookEntity = handle.root

        if (includePedestal) {
            buildHomeBookPedestal(
                anchorPos = Vector3(pos.x, pos.y - 0.122f, pos.z),
            )
        }

        registerTapRecursive(handle.root) {
            if (System.currentTimeMillis() - lastHomeBookDragEndMs < PINCH_AFTER_DRAG_COOLDOWN_MS) {
                return@registerTapRecursive
            }
            lastClosedWorldPos = activeSingleBookBasePos
            lastClosedYawDeg = activeSingleBookBaseYaw
            lastClosedScale = 0.56f
            store.openBookFrom(latestState.screen)
        }
    }

    private fun buildHomeBookPedestal(anchorPos: Vector3) {
        fun <T : Resource> own(res: T): T {
            pedestalOwnedResources.add(res)
            return res
        }

        val pedestalRoot = Entity().apply {
            setName("home_book_pedestal_root")
            components.get<TransformComponent>()?.apply {
                setPosition(anchorPos)
                setEulerAngles(EulerAngles(10f, 0f, 0f))
            }
        }

        // Tier 1: Deep Nocturnal Obsidian plinth base
        val baseMesh = own(MeshResource.createCylinder(0.011f, 0.094f))
        val baseMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4(0.045f, 0.075f, 0.155f, 1f))
            setEmissiveColor(Color4(0.03f, 0.055f, 0.12f, 1f) * 0.35f)
            setMetallic(0.32f)
            setRoughness(0.24f)
        }
        val baseDisc = ModelEntity(baseMesh, baseMat).apply {
            setName("home_book_pedestal_obsidian_base")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, -0.008f, 0f))
        }

        // Tier 2: Raised 24K Antique Gold trim collar
        val goldTrimMesh = own(MeshResource.createTorus(0.094f, 0.089f))
        val goldTrimMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4(0.95f, 0.78f, 0.36f, 1f))
            setEmissiveColor(Color4(0.95f, 0.76f, 0.30f, 1f) * 0.46f)
            setMetallic(0.58f)
            setRoughness(0.22f)
        }
        val goldTrim = ModelEntity(goldTrimMesh, goldTrimMat).apply {
            setName("home_book_pedestal_gold_trim")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, -0.002f, 0f))
        }

        // Tier 3: Inner Royal Midnight Velvet altar pad
        val topMesh = own(MeshResource.createCylinder(0.011f, 0.072f))
        val topMat = own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4(0.075f, 0.125f, 0.245f, 1f))
            setEmissiveColor(Color4(0.08f, 0.14f, 0.28f, 1f) * 0.30f)
            setMetallic(0.08f)
            setRoughness(0.68f)
        }
        val topDisc = ModelEntity(topMesh, topMat).apply {
            setName("home_book_pedestal_velvet_top")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 0.003f, 0f))
        }

        // Tier 4: Inner delicate 24K gold inlay ring
        val innerGoldMesh = own(MeshResource.createTorus(0.072f, 0.0695f))
        val innerGoldRing = ModelEntity(innerGoldMesh, goldTrimMat).apply {
            setName("home_book_pedestal_inner_gold")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 0.009f, 0f))
        }

        // Tier 5: Subtle warm starlight arcane halo ring hovering outside the plinth
        val glowRingMesh = own(MeshResource.createTorus(0.108f, 0.1055f))
        val glowRingMat = own(UnlitMaterial.create(BlendingMode.TRANSPARENT)).apply {
            setBaseColor(Color4(0.98f, 0.85f, 0.50f, 1f))
            setOpacity(0.46f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }
        val glowRing = ModelEntity(glowRingMesh, glowRingMat).apply {
            setName("home_book_pedestal_starlight_halo")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, -0.004f, 0f))
        }

        pedestalRoot.addChild(baseDisc)
        pedestalRoot.addChild(goldTrim)
        pedestalRoot.addChild(topDisc)
        pedestalRoot.addChild(innerGoldRing)
        pedestalRoot.addChild(glowRing)
        stageLayerEntity.addChild(pedestalRoot)
        stageOwnedEntities.add(pedestalRoot)
    }

    private fun buildShadowingStage(state: EchoLociUiState) {
        shadowingSlideOffsetX = 0f
        shadowingSlideScale = 1f
        shadowingDragActive = false
        shadowingDragOffsetX = 0f
        shadowingDragTriggered = false
        setMasteredOrbHoveredState(false)
        masteredOrbHoverBoost = 1f
        masteredOrbPulseBoost = 1f
        nextOutgoingWordAbsorbsToOrb = false
        buildMasteredCrystalOrb()
        buildShadowingWordGroup(state)
    }

    private fun buildMasteredCrystalOrb() {
        val orbRoot = Entity().apply {
            setName("shadowing_mastered_orb_root")
            components.get<TransformComponent>()?.apply {
                setPosition(masteredOrbPos)
                setScaleVector(Vector3(MASTERED_ORB_BASE_SCALE, MASTERED_ORB_BASE_SCALE, MASTERED_ORB_BASE_SCALE))
            }
            val hitboxShape = ShapeResource.createBox(Vector3(0.11f, 0.11f, 0.11f))
                .also { masteredOrbOwnedResources.add(it) }
            components.set(CollisionComponent(listOf(hitboxShape), PhysicsMaterialResource()))
            components.set(InteractableComponent())
            components.set(HoverEffectComponent())
        }
        stageLayerEntity.addChild(orbRoot)
        stageOwnedEntities.add(orbRoot)
        masteredOrbRoot = orbRoot

        // Outer translucent faceted crystal bezel ring facing the user
        val outerRingMesh = MeshResource.createTorus(0.056f, 0.049f)
            .also { masteredOrbOwnedResources.add(it) }
        val outerRingMat = PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.88f, 0.96f, 1.0f, 1f))
            setEmissiveColor(COLOR_ICE_BLUE_GLOW * 0.24f)
            setOpacity(0.60f)
            setMetallic(0.16f)
            setRoughness(0.08f)
            setDepthWrite(false)
        }.also { masteredOrbOwnedResources.add(it) }
        val outerFrame = ModelEntity(outerRingMesh, outerRingMat).apply {
            setName("mastered_orb_bezel")
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(90f, 0f, 0f))
        }
        orbRoot.addChild(outerFrame)

        // Central translucent glass core sphere
        val coreMesh = MeshResource.createSphere(0.036f)
            .also { masteredOrbOwnedResources.add(it) }
        val coreMat = PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.84f, 0.96f, 0.99f, 1f))
            setEmissiveColor(COLOR_MASTERED_EMERALD * 0.16f)
            setOpacity(0.46f)
            setMetallic(0.10f)
            setRoughness(0.06f)
            setDepthWrite(false)
        }.also { masteredOrbOwnedResources.add(it) }
        val coreEntity = ModelEntity(coreMesh, coreMat).apply {
            setName("mastered_orb_core")
        }
        orbRoot.addChild(coreEntity)
        masteredOrbCoreEntity = coreEntity

        // Luminous emerald-cyan orbital ring tilted around the glass core
        val orbitalMesh = MeshResource.createTorus(0.065f, 0.0605f)
            .also { masteredOrbOwnedResources.add(it) }
        val orbitalMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(COLOR_MASTERED_EMERALD)
            setOpacity(0.92f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { masteredOrbOwnedResources.add(it) }
        val ringEntity = ModelEntity(orbitalMesh, orbitalMat).apply {
            setName("mastered_orb_orbital_ring")
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(68f, 0f, -18f))
        }
        orbRoot.addChild(ringEntity)
        masteredOrbRingEntity = ringEntity

        // Sculpted 3D mint-white checkmark centered inside the crystal orb
        val checkGroup = Entity().apply {
            setName("mastered_orb_checkmark_group")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 0f, 0.008f))
        }
        val checkMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.95f, 1.0f, 0.98f, 1f))
            setEmissiveColor(COLOR_MASTERED_EMERALD * 0.55f)
            setMetallic(0.14f)
            setRoughness(0.18f)
        }.also { masteredOrbOwnedResources.add(it) }
        val shortMesh = MeshResource.createBox(
            BoxOption(Vector3(0.0175f, 0.0072f, 0.0085f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setCornerRadius(0.0022f)
                .setName("mastered_check_short")
        ).also { masteredOrbOwnedResources.add(it) }
        val longMesh = MeshResource.createBox(
            BoxOption(Vector3(0.0315f, 0.0072f, 0.0085f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setCornerRadius(0.0022f)
                .setName("mastered_check_long")
        ).also { masteredOrbOwnedResources.add(it) }

        val shortEntity = ModelEntity(shortMesh, checkMat).apply {
            setName("mastered_check_short_bar")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(-0.0082f, -0.0038f, 0f))
                setEulerAngles(EulerAngles(0f, 0f, -44f))
            }
        }
        val longEntity = ModelEntity(longMesh, checkMat).apply {
            setName("mastered_check_long_bar")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(0.0062f, 0.0028f, 0f))
                setEulerAngles(EulerAngles(0f, 0f, 46f))
            }
        }
        checkGroup.addChild(shortEntity)
        checkGroup.addChild(longEntity)
        orbRoot.addChild(checkGroup)
        masteredOrbCheckEntity = checkGroup

        registerTapRecursive(orbRoot) {
            triggerMasteredOrbAbsorbAndMark()
        }
    }

    private fun spawnMasteredOrbConfirmationRipple() {
        if (disposed || !effectsLayerEntity.valid) return
        val rippleResources = ArrayList<Resource>()
        val mesh = MeshResource.createTorus(0.030f, 0.0255f).also { rippleResources.add(it) }
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(COLOR_MASTERED_EMERALD)
            setOpacity(0.95f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { rippleResources.add(it) }
        val ripple = ModelEntity(mesh, mat).apply {
            setName("mastered_orb_ripple_${System.nanoTime()}")
            components.get<TransformComponent>()?.apply {
                setPosition(masteredOrbPos)
                setEulerAngles(EulerAngles(90f, 0f, 0f))
            }
        }
        effectsLayerEntity.addChild(ripple)
        activeOrbRippleEntities.add(ripple)

        var jobRef: Job? = null
        val job = scope.launch(Dispatchers.Main.immediate) {
            try {
                val steps = 24
                for (step in 1..steps) {
                    if (!isActive || disposed || !ripple.valid) break
                    val t = step.toFloat() / steps.toFloat()
                    val easeOut = 1f - (1f - t) * (1f - t)
                    val s = 1.0f + 1.05f * easeOut
                    ripple.components.get<TransformComponent>()?.setScaleVector(Vector3(s, 1f, s))
                    if (mat.valid) {
                        mat.setOpacity((1f - easeOut) * 0.90f)
                    }
                    delay(16L)
                }
            } finally {
                activeOrbRippleEntities.remove(ripple)
                destroyEntitySafely(ripple)
                rippleResources.asReversed().forEach { res -> runCatching { res.close() } }
                jobRef?.let { activeOrbRippleJobs.remove(it) }
            }
        }
        jobRef = job
        activeOrbRippleJobs.add(job)
    }

    private fun replaceShadowingWordAnimated(state: EchoLociUiState) {
        shadowingSlideInJob?.cancel()
        shadowingSlideInJob = null
        shadowingDragActive = false
        shadowingDragTriggered = false

        nextOutgoingWordAbsorbsToOrb = false
        val nextWordId = state.currentShadowingWord?.id
        val wordChanged = nextWordId != null && lastRenderedShadowingWordId != null && nextWordId != lastRenderedShadowingWordId
        val slideDir = if (wordChanged) state.shadowingTransitionDirection.coerceIn(-1, 1) else 0
        val oldGroup = shadowingWordGroupEntity
        val oldResources = shadowingOwnedResources.toList()
        shadowingOwnedResources.clear()
        shadowingWordGroupEntity = null

        val inClassroom = state.settings.shadowingEnvironment.isImmersiveVirtual
        val oldStartSlideX = shadowingSlideOffsetX + shadowingDragOffsetX
        shadowingDragOffsetX = 0f

        if (oldGroup != null) {
            stageOwnedEntities.remove(oldGroup)
            unregisterTapRecursive(oldGroup)
        }

        if (slideDir != 0 && oldGroup != null && oldGroup.valid) {
            // Strict 2-phase sequential slide:
            // Phase 1 (112ms): Old word slides out cleanly to the left (-slideDir) and is destroyed.
            // Phase 2 (144ms): New word enters from the right (+slideDir) and eases to center.
            // Zero overlap between outgoing and incoming words!
            val outSpan = if (inClassroom) 0.85f else 0.48f
            val inSpan = if (inClassroom) 0.85f else 0.56f
            val outTargetSlideX = oldStartSlideX - slideDir * outSpan
            val baseYaw = if (inClassroom) classroomYawDeg else 0f
            val outScaleBase = shadowingWordScaleMul
            activeOutgoingWordEntities.add(oldGroup)

            shadowingSlideInJob = scope.launch(Dispatchers.Main.immediate) {
                try {
                    val outSteps = 7
                    for (step in 1..outSteps) {
                        if (!isActive || disposed || !oldGroup.valid) break
                        val t = step.toFloat() / outSteps.toFloat()
                        val ease = t * t
                        val sx = oldStartSlideX + (outTargetSlideX - oldStartSlideX) * ease
                        val pos = if (inClassroom) {
                            classroomLocalToWorld(sx, 2.11f, -2.96f)
                        } else {
                            Vector3(shadowingWordBasePos.x + sx, shadowingWordBasePos.y, shadowingWordBasePos.z)
                        }
                        oldGroup.components.get<TransformComponent>()?.apply {
                            setPosition(pos)
                            setEulerAngles(EulerAngles(0f, baseYaw, 0f))
                            setScaleVector(Vector3(outScaleBase, outScaleBase, outScaleBase))
                        }
                        delay(16L)
                    }
                } finally {
                    activeOutgoingWordEntities.remove(oldGroup)
                    destroyEntitySafely(oldGroup)
                    oldResources.asReversed().forEach { res -> runCatching { res.close() } }
                }

                if (!isActive || disposed) return@launch

                // Phase 2: Spawn incoming word on the opposite side (+slideDir) and slide horizontally to center
                val enterStartX = slideDir * inSpan
                shadowingSlideOffsetX = enterStartX
                shadowingSlideScale = 1f
                buildShadowingWordGroup(state)
                store.setSpatialSpeechAnchor(shadowingWordGroupEntity)

                val inSteps = 9
                for (step in 1..inSteps) {
                    if (!isActive || disposed) return@launch
                    val t = step.toFloat() / inSteps.toFloat()
                    val inv = 1f - t
                    val easeOut = 1f - inv * inv * inv
                    shadowingSlideOffsetX = enterStartX * (1f - easeOut)
                    shadowingSlideScale = 1f
                    delay(16L)
                }
                shadowingSlideOffsetX = 0f
                shadowingSlideScale = 1f
            }
            return
        }

        if (oldGroup != null) {
            destroyEntitySafely(oldGroup)
        }
        oldResources.asReversed().forEach { res -> runCatching { res.close() } }

        shadowingSlideOffsetX = 0f
        shadowingSlideScale = 1f
        buildShadowingWordGroup(state)
        store.setSpatialSpeechAnchor(shadowingWordGroupEntity)
    }

    private fun animateWordAbsorbToMasteredOrb(
        oldGroup: Entity,
        oldResources: List<Resource>,
        startX: Float,
    ) {
        val startPos = Vector3(startX, shadowingWordBasePos.y, shadowingWordBasePos.z)
        runCatching {
            oldGroup.removeFromParent()
            effectsLayerEntity.addChild(oldGroup)
        }
        activeOutgoingWordEntities.add(oldGroup)
        var jobRef: Job? = null
        val job = scope.launch(Dispatchers.Main.immediate) {
            try {
                val steps = 22
                for (step in 1..steps) {
                    if (!isActive || disposed || !oldGroup.valid) break
                    val t = step.toFloat() / steps.toFloat()
                    val easeInOut = t * t * (3f - 2f * t)
                    val x = startPos.x + (masteredOrbPos.x - startPos.x) * easeInOut
                    val y = startPos.y + (masteredOrbPos.y - startPos.y) * easeInOut
                    val z = startPos.z + (masteredOrbPos.z - startPos.z) * easeInOut
                    val scale = (1f - 0.92f * easeInOut).coerceAtLeast(0.06f)
                    oldGroup.components.get<TransformComponent>()?.apply {
                        setPosition(Vector3(x, y, z))
                        setEulerAngles(EulerAngles(10f * easeInOut, 120f * easeInOut, 0f))
                        setScaleVector(Vector3(scale, scale, scale))
                    }
                    delay(16L)
                }
            } finally {
                activeOutgoingWordEntities.remove(oldGroup)
                destroyEntitySafely(oldGroup)
                oldResources.asReversed().forEach { res -> runCatching { res.close() } }
                jobRef?.let { activeOutgoingWordJobs.remove(it) }
            }
        }
        jobRef = job
        activeOutgoingWordJobs.add(job)
    }

    private fun animateOutgoingShadowingWord(
        oldGroup: Entity,
        oldResources: List<Resource>,
        startX: Float,
        slideDir: Int,
    ) {
        val targetX = startX - slideDir * 0.58f
        runCatching {
            oldGroup.removeFromParent()
            effectsLayerEntity.addChild(oldGroup)
        }
        activeOutgoingWordEntities.add(oldGroup)
        var jobRef: Job? = null
        val job = scope.launch(Dispatchers.Main.immediate) {
            try {
                val steps = 12
                for (step in 1..steps) {
                    if (!isActive || disposed || !oldGroup.valid) break
                    val t = step.toFloat() / steps.toFloat()
                    val ease = t * t
                    val x = startX + (targetX - startX) * ease
                    val scale = (1f - 0.28f * ease) * shadowingWordScaleMul
                    oldGroup.components.get<TransformComponent>()?.apply {
                        setPosition(Vector3(x, shadowingWordBasePos.y, shadowingWordBasePos.z))
                        setEulerAngles(EulerAngles(0f, -slideDir * 14f * ease, 0f))
                        setScaleVector(Vector3(scale, scale, scale))
                    }
                    delay(16L)
                }
            } finally {
                activeOutgoingWordEntities.remove(oldGroup)
                destroyEntitySafely(oldGroup)
                oldResources.asReversed().forEach { res -> runCatching { res.close() } }
                jobRef?.let { activeOutgoingWordJobs.remove(it) }
            }
        }
        jobRef = job
        activeOutgoingWordJobs.add(job)
    }

    private fun buildShadowingWordGroup(state: EchoLociUiState) {
        val wordEntry = state.currentShadowingWord ?: return
        lastRenderedShadowingWordId = wordEntry.id
        val inClassroom = state.settings.shadowingEnvironment.isImmersiveVirtual
        shadowingWordBasePos = if (inClassroom) {
            classroomLocalToWorld(0f, 2.11f, -2.96f)
        } else {
            Vector3(0f, 1.40f, -1.200f)
        }
        shadowingWordScaleMul = if (inClassroom) 2.55f else 1f
        val baseYaw = if (inClassroom) classroomYawDeg else 0f
        val initialPos = if (inClassroom) {
            classroomLocalToWorld(shadowingSlideOffsetX, 2.11f, -2.96f)
        } else {
            Vector3(
                shadowingWordBasePos.x + shadowingSlideOffsetX,
                shadowingWordBasePos.y,
                shadowingWordBasePos.z,
            )
        }

        val group = Entity().apply {
            setName("shadowing_word_group_${wordEntry.id}")
            components.get<TransformComponent>()?.apply {
                setPosition(initialPos)
                setEulerAngles(EulerAngles(0f, baseYaw, 0f))
                setScaleVector(Vector3(shadowingWordScaleMul, shadowingWordScaleMul, shadowingWordScaleMul))
            }
        }
        stageLayerEntity.addChild(group)
        stageOwnedEntities.add(group)
        shadowingWordGroupEntity = group

        // Tight invisible pinch & swipe collider kept strictly around 3D letters so it never blocks lower UI cards
        val colliderHit = Entity().apply {
            setName("shadowing_word_hitbox_${wordEntry.id}")
            val colliderShape = ShapeResource.createBox(Vector3(0.67f, 0.105f, 0.06f))
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 0.018f, 0f))
            components.set(CollisionComponent(listOf(colliderShape), PhysicsMaterialResource()))
            components.set(InteractableComponent())
            components.set(HoverEffectComponent())
        }
        group.addChild(colliderHit)

        val onPinchNext: () -> Unit = {
            if (System.currentTimeMillis() - lastShadowingDragEndMs > PINCH_AFTER_DRAG_COOLDOWN_MS) {
                store.shadowNext()
            }
        }
        registerTapRecursive(colliderHit, onPinchNext)

        val isJp = false
        val displayMode = state.settings.shadowingTextMode
        val fontStyle = state.settings.shadowingFontStyle
        val textColor = state.settings.shadowingTextColor
        when (displayMode) {
            ShadowingTextDisplayMode.EXTRUDED_3D -> {
                addExtrudedShadowingText(group, wordEntry, isJp, fontStyle, textColor, onPinchNext)
            }
            ShadowingTextDisplayMode.EXTRUDED_3D_BACKDROP -> {
                val built = addExtrudedShadowingText(group, wordEntry, isJp, fontStyle, textColor, onPinchNext)
                addFrostedBackdropBoard(group, wordEntry, built, isJp, onPinchNext)
            }
            ShadowingTextDisplayMode.FLAT_CARD -> {
                val resolvedColor = resolveConcreteTextColor(textColor, wordEntry.id)
                val emMeters = 96f * adaptiveScaleForWord(wordEntry.word, baseScale = 0.00137f, minScale = 0.00085f)
                val planeH = 0.210f
                val planeW = 0.640f
                val metersPerPx = planeH / ShadowingWordPlaneRenderer.TEX_H.toFloat()
                val bmp = ShadowingWordPlaneRenderer.renderFlatCardBitmap(
                    word = wordEntry.word,
                    reading = wordEntry.reading,
                    isJapanese = isJp,
                    typeface = resolveShadowingTypeface(fontStyle),
                    textColor = resolvedColor,
                    targetTextSizePx = emMeters / metersPerPx,
                )
                addTexturedWordPlane(
                    group = group,
                    name = "shadowing_flat_${wordEntry.id}",
                    bitmap = bmp,
                    widthM = planeW,
                    heightM = planeH,
                    zOffset = 0.0f,
                    depthWrite = false,
                    onTap = onPinchNext,
                )
            }
            ShadowingTextDisplayMode.LAYERED_3_PLANE -> {
                val resolvedColor = resolveConcreteTextColor(textColor, wordEntry.id)
                val resolvedTypeface = resolveShadowingTypeface(fontStyle)
                val emMeters = 96f * adaptiveScaleForWord(wordEntry.word, baseScale = 0.00137f, minScale = 0.00085f)
                val planeH = 0.210f
                val planeW = 0.640f
                val metersPerPx = planeH / ShadowingWordPlaneRenderer.TEX_H.toFloat()
                val targetPx = emMeters / metersPerPx
                val zOffsets = floatArrayOf(-0.022f, 0.0f, 0.022f)
                val scales = floatArrayOf(1.032f, 1.016f, 1.0f)
                for (layerIdx in 0..2) {
                    val bmp = ShadowingWordPlaneRenderer.renderLayeredPlaneBitmap(
                        word = wordEntry.word,
                        reading = wordEntry.reading,
                        isJapanese = isJp,
                        layerIndex = layerIdx,
                        typeface = resolvedTypeface,
                        textColor = resolvedColor,
                        targetTextSizePx = targetPx,
                    )
                    val plane = addTexturedWordPlane(
                        group = group,
                        name = "shadowing_layer${layerIdx}_${wordEntry.id}",
                        bitmap = bmp,
                        widthM = planeW,
                        heightM = planeH,
                        zOffset = zOffsets[layerIdx],
                        depthWrite = (layerIdx == 2),
                        onTap = onPinchNext,
                    )
                    val s = scales[layerIdx]
                    plane.components.get<TransformComponent>()?.setScaleVector(Vector3(s, s, 1f))
                }
            }
        }
    }

    private fun resolveConcreteTextColor(
        requested: ShadowingTextColor,
        wordKey: String,
    ): ShadowingTextColor {
        if (!requested.isRandom) return requested
        val palette = ShadowingTextColor.FIXED_PALETTE
        if (wordKey.isNotEmpty() && wordKey == lastRandomColorWordId) {
            return lastRandomResolvedColor
        }
        val candidates = palette.filter { it != lastRandomResolvedColor }
        val picked = candidates.random()
        lastRandomColorWordId = wordKey
        lastRandomResolvedColor = picked
        return picked
    }

    private fun buildUnifiedText3DStyle(
        textSizePx: Float = 96f,
        depthMeters: Float = 0.024f,
        scaleMeters: Float,
        textColor: ShadowingTextColor = ShadowingTextColor.PURE_GOLD,
        wordKey: String = "",
    ): Text3DStyle {
        val resolved = resolveConcreteTextColor(textColor, wordKey)
        return Text3DMetallicPalette.buildStyle(
            textSizePx = textSizePx,
            depthMeters = depthMeters,
            scaleMeters = scaleMeters,
            requestedColor = resolved,
            emissiveBoost = 1.0f,
        )
    }

    private fun addExtrudedShadowingText(
        group: Entity,
        wordEntry: WordEntry,
        @Suppress("UNUSED_PARAMETER") isJp: Boolean,
        fontStyle: ShadowingFontStyle,
        textColor: ShadowingTextColor,
        onTap: () -> Unit,
    ): BuiltTextMesh? {
        val mainScale = adaptiveScaleForWord(wordEntry.word, baseScale = 0.00137f, minScale = 0.00085f)
        val mainStyle = buildUnifiedText3DStyle(
            textSizePx = 96f,
            depthMeters = 0.022f,
            scaleMeters = mainScale,
            textColor = textColor,
            wordKey = wordEntry.id,
        )
        val mainResult = textFactory.createWordEntity(
            text = wordEntry.word,
            style = mainStyle,
            interactable = true,
            typeface = resolveShadowingTypeface(fontStyle),
        ) ?: return null

        val (wordEntity, built) = mainResult
        wordEntity.setName("shadowing_main_word_${wordEntry.id}")
        group.addChild(wordEntity)
        registerTapRecursive(wordEntity, onTap)
        return built
    }

    private fun resolveShadowingTypeface(style: ShadowingFontStyle): Typeface =
        Text3DMetallicPalette.resolveTypeface(context, style)

    private fun addFrostedBackdropBoard(
        group: Entity,
        wordEntry: WordEntry,
        built: BuiltTextMesh?,
        isJp: Boolean,
        onTap: () -> Unit,
    ) {
        val boardW = ((built?.widthMeters ?: 0.44f) + 0.18f).coerceIn(0.46f, 0.88f)
        val hasFuri = isJp && wordEntry.reading.isNotBlank() && wordEntry.reading != wordEntry.word
        val boardH = if (hasFuri) 0.230f else 0.210f
        val boardY = if (hasFuri) 0.045f else 0.0f

        val bmp = ShadowingWordPlaneRenderer.renderBackdropPanelBitmap()
        addTexturedWordPlane(
            group = group,
            name = "shadowing_backdrop_${wordEntry.id}",
            bitmap = bmp,
            widthM = boardW,
            heightM = boardH,
            zOffset = -0.024f,
            yOffset = boardY,
            depthWrite = false,
            onTap = onTap,
        )
    }

    private fun addTexturedWordPlane(
        group: Entity,
        name: String,
        bitmap: Bitmap,
        widthM: Float,
        heightM: Float,
        zOffset: Float,
        yOffset: Float = 0.0f,
        depthWrite: Boolean,
        onTap: () -> Unit,
    ): Entity {
        val topV = CurvedPageMeshBuilder.detectBitmapTopV()
        val botV = 1f - topV
        val hw = widthM * 0.5f
        val hh = heightM * 0.5f
        val n = Vector3(0f, 0f, 1f)
        val model = MeshModel(
            positions = listOf(
                Vector3(-hw, -hh, 0f),
                Vector3(hw, -hh, 0f),
                Vector3(hw, hh, 0f),
                Vector3(-hw, hh, 0f),
            ),
            triangleIndices = listOf(0, 1, 2, 0, 2, 3),
            normals = listOf(n, n, n, n),
            uv0 = listOf(
                Vector2(0f, botV),
                Vector2(1f, botV),
                Vector2(1f, topV),
                Vector2(0f, topV),
            ),
        )
        val mesh = MeshResource.createWithMeshModel(model = model, bounds = null, name = "${name}_mesh")
            .also { shadowingOwnedResources.add(it) }
        val tex = TextureResource(
            bitmap,
            TextureCreateOption().apply {
                this.name = "${name}_tex_${System.nanoTime()}"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.NONE
            },
        ).also { shadowingOwnedResources.add(it) }
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
            setCullingMode(MaterialCullingMode.BACK)
            setDepthWrite(depthWrite)
            setApplyToneMapping(false)
        }.also { shadowingOwnedResources.add(it) }

        val entity = ModelEntity(mesh, mat).apply {
            setName(name)
            components.get<TransformComponent>()?.setPosition(Vector3(0f, yOffset, zOffset))
        }
        group.addChild(entity)
        registerTapRecursive(entity, onTap)
        return entity
    }

    private fun startStageAnimationLoopIfNeeded(screen: AppScreen) {
        animationJob?.cancel()
        animationJob = null

        val needsLoop = screen == AppScreen.WELCOME_FIRST ||
            screen == AppScreen.WELCOME_BACK ||
            screen == AppScreen.BOOK_SELECT ||
            screen == AppScreen.HOME ||
            screen == AppScreen.SESSION_SETUP ||
            screen == AppScreen.SHADOWING_STUDY ||
            screen == AppScreen.OPEN_BOOK
        if (!needsLoop) return

        animationJob = scope.launch(Dispatchers.Main.immediate) {
            var elapsedSec = 0f
            var playedSplashPageSfx = false
            var playedSplashVoice = false
            val stepMs = 16L
            while (isActive && !disposed) {
                elapsedSec += stepMs / 1000f
                when (screen) {
                    AppScreen.WELCOME_FIRST, AppScreen.WELCOME_BACK -> {
                        if (!playedSplashPageSfx && elapsedSec >= 0.62f) {
                            playedSplashPageSfx = true
                            runCatching { store.audioEngine.playPageTurnSound() }
                        }
                        if (!playedSplashVoice && elapsedSec >= 0.85f) {
                            playedSplashVoice = true
                            val mentor = com.echoloci.spatial.model.CompanionMentorCatalog.byId(
                                store.state.value.settings.selectedCompanionId,
                            )
                            val introVoice = com.echoloci.spatial.model.CompanionMentorCatalog.splashIntroVoiceLine(mentor)
                            store.speakCompanionLine(
                                text = introVoice.text,
                                assetPath = introVoice.assetPath,
                                pauseStudyWhileSpeaking = false,
                                playChime = false,
                            )
                        }
                        // Phase 1 (0.00s - 0.55s): Closed grimoire rises & scales into view
                        val enterT = (elapsedSec / 0.55f).coerceIn(0f, 1f)
                        val enterInv = 1f - enterT
                        val enterEase = 1f - enterInv * enterInv * enterInv

                        // Phase 2 (0.55s - 1.40s): Grimoire turns squarely toward viewer & swings wide open
                        val openT = ((elapsedSec - 0.55f) / 0.85f).coerceIn(0f, 1f)
                        val openEase = if (openT < 0.5f) {
                            4f * openT * openT * openT
                        } else {
                            1f - (-2f * openT + 2f).let { it * it * it } * 0.5f
                        }

                        val book = welcomeBookHandle
                        if (book != null && book.root.valid) {
                            val hoverY = 0.007f * sin(elapsedSec * 1.85f)
                            val bookScale = 0.72f + 0.28f * enterEase
                            // Negative X pitch tilts the open pages (+Z) UPWARD (+Y) toward the user
                            val bookPitch = -12f - 26f * openEase + 1.5f * cos(elapsedSec * 1.1f)
                            // Closed book shows spine on left with a slight 12° angle, then centers cleanly
                            val bookYaw = 12f * (1f - openEase) + 2.6f * sin(elapsedSec * 0.85f) * openEase
                            // Shift X from -closedCenterOffsetX (closed centered) -> 0 (open spread centered)
                            val centerShiftX = -book.closedCenterOffsetX * (1f - openEase)

                            book.root.components.get<TransformComponent>()?.apply {
                                setPosition(
                                    Vector3(
                                        welcomeBookBasePos.x + centerShiftX,
                                        welcomeBookBasePos.y + hoverY - 0.045f * (1f - enterEase),
                                        welcomeBookBasePos.z - 0.030f * (1f - enterEase) + 0.015f * openEase,
                                    )
                                )
                                setEulerAngles(EulerAngles(bookPitch, bookYaw, 0f))
                                setScaleVector(Vector3(bookScale, bookScale, bookScale))
                            }

                            // Natural flat hardcover book opening (tucks spine behind pages & aligns left/right spreads)
                            book.applyOpenProgress(openEase)

                            // Cascading inner parchment pages flip forward (right -16° -> left -164°)
                            // right behind the opening front cover.
                            book.flipPages.forEachIndexed { idx, pageHinge ->
                                if (!pageHinge.valid) return@forEachIndexed
                                val pageStart = 0.84f + idx * 0.10f
                                val pageDur = 0.38f
                                val p = ((elapsedSec - pageStart) / pageDur).coerceIn(0f, 1f)
                                pageHinge.components.get<TransformComponent>()?.apply {
                                    if (p <= 0.001f || p >= 0.999f) {
                                        setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
                                    } else {
                                        val smoothP = p * p * (3f - 2f * p)
                                        val pageYaw = -16f - 148f * smoothP
                                        val visScale = sin(p * PI.toFloat()).coerceIn(0.2f, 1f)
                                        setEulerAngles(EulerAngles(0f, pageYaw, 0f))
                                        setScaleVector(Vector3(1f, 1f, visScale))
                                    }
                                }
                            }
                        }

                        // Horizontal 24K Gold Sanctuary Seal beneath the Grimoire
                        val sealScale = 0.55f + 0.45f * enterEase + 0.06f * openEase
                        welcomeRingOuterEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                            setEulerAngles(EulerAngles(18f, elapsedSec * 22f, 0f))
                            setScaleVector(Vector3(sealScale, sealScale, sealScale))
                        }
                        welcomeRingInnerEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                            setEulerAngles(EulerAngles(18f, -elapsedSec * 32f, 0f))
                            setScaleVector(Vector3(sealScale, sealScale, sealScale))
                        }

                        // Phase 3 (1.00s+): 3 Hero 3D Words ("Magic", "English", "Wordspell") burst out of the book
                        welcomeBurstWords.forEach { w ->
                            if (!w.entity.valid) return@forEach
                            val rawT = (elapsedSec - w.launchSec) / w.flightDurSec
                            w.entity.components.get<TransformComponent>()?.apply {
                                if (rawT <= 0f) {
                                    setPosition(w.startPos)
                                    setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
                                } else if (rawT < 1f) {
                                    val p = rawT.coerceIn(0f, 1f)
                                    val inv = 1f - p
                                    val posEase = 1f - inv * inv * inv
                                    // Overshoot spring (easeOutBack) for lively pop-out punch
                                    val c1 = 1.70158f
                                    val c3 = c1 + 1f
                                    val backP = p - 1f
                                    val scaleEase = (1f + c3 * backP * backP * backP + c1 * backP * backP)
                                        .coerceAtLeast(0.05f)

                                    val arcY = w.arcHeight * sin(p * PI.toFloat())
                                    val px = w.startPos.x + (w.targetPos.x - w.startPos.x) * posEase
                                    val py = w.startPos.y + (w.targetPos.y - w.startPos.y) * posEase + arcY
                                    val pz = w.startPos.z + (w.targetPos.z - w.startPos.z) * posEase
                                    setPosition(Vector3(px, py, pz))

                                    val pitch = 28f * (1f - posEase) + w.targetPitch * posEase
                                    val yaw = w.spinYawDeg * (1f - posEase) + w.targetYaw * posEase
                                    val roll = w.targetRoll * posEase
                                    setEulerAngles(EulerAngles(pitch, yaw, roll))
                                    setScaleVector(Vector3(scaleEase, scaleEase, scaleEase))
                                } else {
                                    // Settled weightless levitation above the open magic book
                                    val floatT = (elapsedSec - (w.launchSec + w.flightDurSec)) * 2.1f + w.hoverPhase
                                    val bobY = 0.0065f * sin(floatT)
                                    val swayYaw = 2.4f * sin(floatT * 0.65f)
                                    setPosition(Vector3(w.targetPos.x, w.targetPos.y + bobY, w.targetPos.z))
                                    setEulerAngles(
                                        EulerAngles(
                                            w.targetPitch + 1.2f * cos(floatT * 0.8f),
                                            w.targetYaw + swayYaw,
                                            w.targetRoll,
                                        )
                                    )
                                    setScaleVector(Vector3(1f, 1f, 1f))
                                }
                            }
                        }

                        // Starlight diamond sparks erupting radially & twinkling around the words
                        welcomeMotes.forEach { mote ->
                            if (!mote.entity.valid) return@forEach
                            val p = ((elapsedSec - mote.launchSec) / 0.85f).coerceIn(0f, 1f)
                            mote.entity.components.get<TransformComponent>()?.apply {
                                if (p <= 0.001f) {
                                    setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
                                } else {
                                    val inv = 1f - p
                                    val ease = 1f - inv * inv * inv
                                    val t = elapsedSec * mote.speed + mote.phase
                                    val swayX = 0.006f * cos(t * 0.75f) * ease
                                    val riseY = mote.ampY * sin(t) * ease
                                    val x = mote.startPos.x + (mote.targetPos.x - mote.startPos.x) * ease + swayX
                                    val y = mote.startPos.y + (mote.targetPos.y - mote.startPos.y) * ease + riseY
                                    val z = mote.startPos.z + (mote.targetPos.z - mote.startPos.z) * ease
                                    val s = mote.baseScale * ease * (0.82f + 0.18f * sin(t * 1.7f))
                                    setPosition(Vector3(x, y, z))
                                    setEulerAngles(EulerAngles(45f + elapsedSec * 48f, 45f + elapsedSec * 36f, 0f))
                                    setScaleVector(Vector3(s, s, s))
                                }
                            }
                        }
                    }

                    AppScreen.BOOK_SELECT -> {
                        val focusedId = latestState.focusedBookIdInSelector
                        val targets = selectorSlotTargetsForStage(selectorSlots.map { it.bookId }, focusedId)
                        selectorSlots.forEachIndexed { idx, slot ->
                            if (!slot.entity.valid) return@forEachIndexed
                            val target = targets[idx]
                            val isFocused = slot.bookId == focusedId
                            slot.currentX += (target.x - slot.currentX) * 0.16f
                            slot.currentY += (target.y - slot.currentY) * 0.16f
                            slot.currentZ += (target.z - slot.currentZ) * 0.16f
                            slot.currentYaw += (target.yaw - slot.currentYaw) * 0.16f
                            slot.currentScale += (target.scale - slot.currentScale) * 0.16f

                            val bob = (if (isFocused) 0.010f else 0.005f) *
                                sin(elapsedSec * 1.7f + idx * 1.2f)
                            if (slot.bookId != activeSelectorDragBookId && abs(slot.dragVelocityYaw) > 0.05f) {
                                slot.dragYawOffset = (slot.dragYawOffset + slot.dragVelocityYaw) % 360f
                                slot.dragVelocityYaw *= 0.90f
                                if (abs(slot.dragVelocityYaw) <= 0.05f) {
                                    slot.dragVelocityYaw = 0f
                                }
                            }
                            slot.entity.components.get<TransformComponent>()?.apply {
                                setPosition(Vector3(slot.currentX, slot.currentY + bob, slot.currentZ))
                                setEulerAngles(EulerAngles(-4f, slot.currentYaw + slot.dragYawOffset, 0f))
                                setScaleVector(Vector3(slot.currentScale, slot.currentScale, slot.currentScale))
                            }
                            if (isFocused) {
                                lastClosedWorldPos = Vector3(slot.currentX, slot.currentY, slot.currentZ)
                                lastClosedYawDeg = slot.currentYaw + slot.dragYawOffset
                                lastClosedScale = 0.62f

                                val targetHaloPos = Vector3(
                                    slot.currentX,
                                    slot.currentY + selectorHaloYOffset,
                                    slot.currentZ,
                                )
                                selectorHaloCurrentPos = Vector3(
                                    selectorHaloCurrentPos.x + (targetHaloPos.x - selectorHaloCurrentPos.x) * 0.22f,
                                    selectorHaloCurrentPos.y + (targetHaloPos.y - selectorHaloCurrentPos.y) * 0.22f,
                                    selectorHaloCurrentPos.z + (targetHaloPos.z - selectorHaloCurrentPos.z) * 0.22f,
                                )
                                selectorHaloRoot?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                                    setPosition(selectorHaloCurrentPos)
                                    setEulerAngles(EulerAngles(0f, slot.currentYaw, 0f))
                                }
                            }
                        }

                        val pulseWave = sin(elapsedSec * 2.4f)
                        val innerPulse = 1.0f + 0.03f * pulseWave
                        val outerPulse = 1.0f + 0.08f * pulseWave
                        selectorInnerHaloEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()
                            ?.setScaleVector(Vector3(innerPulse, 1.0f, innerPulse))
                        selectorOuterHaloEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()
                            ?.setScaleVector(Vector3(outerPulse, 1.0f, outerPulse))
                        selectorOuterHaloMat?.takeIf { it.valid }
                            ?.setOpacity(0.28f + 0.14f * (0.5f + 0.5f * pulseWave))
                    }

                    AppScreen.HOME, AppScreen.SESSION_SETUP, AppScreen.OPEN_BOOK -> {
                        if (!homeBookDragActive && abs(homeBookDragVelocityYaw) > 0.05f) {
                            homeBookDragYawOffset = (homeBookDragYawOffset + homeBookDragVelocityYaw) % 360f
                            homeBookDragVelocityYaw *= 0.90f
                            if (abs(homeBookDragVelocityYaw) <= 0.05f) {
                                homeBookDragVelocityYaw = 0f
                            }
                        }
                        val bob = 0.008f * sin(elapsedSec * 1.5f)
                        val sway = if (homeBookDragActive) 0f else 1.8f * sin(elapsedSec * 0.8f)
                        activeSingleBookEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                            setPosition(
                                Vector3(
                                    activeSingleBookBasePos.x,
                                    activeSingleBookBasePos.y + bob,
                                    activeSingleBookBasePos.z,
                                )
                            )
                            setEulerAngles(
                                if (activeSingleBookHasPedestal) {
                                    EulerAngles(
                                        HOME_BOOK_DEFAULT_PITCH_DEG + homeBookDragPitchOffset,
                                        activeSingleBookBaseYaw + homeBookDragYawOffset + sway,
                                        HOME_BOOK_DEFAULT_ROLL_DEG,
                                    )
                                } else {
                                    EulerAngles(0f, activeSingleBookBaseYaw + sway, 0f)
                                }
                            )
                        }
                        if (!isPlanarMode && screen == AppScreen.HOME) {
                            updateImmersiveRoamingCompanion(
                                dtSec = stepMs / 1000f,
                                elapsedSec = elapsedSec,
                            )
                        }
                    }

                    AppScreen.SHADOWING_STUDY -> {
                        val inClassroomStudy = latestState.settings.shadowingEnvironment.isImmersiveVirtual
                        val targetHover = if (isMasteredOrbHovered) 1.15f else 1.0f
                        masteredOrbHoverBoost += (targetHover - masteredOrbHoverBoost) * 0.22f
                        masteredOrbPulseBoost += (1.0f - masteredOrbPulseBoost) * 0.14f
                        val orbBob = 0.006f * sin(elapsedSec * 2.2f)
                        val orbScaleMul = if (inClassroomStudy) 4.80f else 1f
                        val orbScale = MASTERED_ORB_BASE_SCALE * orbScaleMul * masteredOrbHoverBoost * masteredOrbPulseBoost
                        masteredOrbRoot?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                            setPosition(
                                Vector3(
                                    masteredOrbPos.x,
                                    masteredOrbPos.y + orbBob,
                                    masteredOrbPos.z,
                                )
                            )
                            setEulerAngles(EulerAngles(0f, if (inClassroomStudy) classroomYawDeg else 0f, 0f))
                            setScaleVector(Vector3(orbScale, orbScale, orbScale))
                        }
                        masteredOrbCoreEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()
                            ?.setEulerAngles(EulerAngles(0f, elapsedSec * 18f, 0f))
                        masteredOrbRingEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()
                            ?.setEulerAngles(
                                EulerAngles(
                                    68f,
                                    elapsedSec * (if (isMasteredOrbHovered) 90f else 36f),
                                    -18f,
                                )
                            )

                        val bookBob = 0.007f * sin(elapsedSec * 1.4f)
                        activeSingleBookEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                            setPosition(
                                Vector3(
                                    activeSingleBookBasePos.x,
                                    activeSingleBookBasePos.y + bookBob,
                                    activeSingleBookBasePos.z,
                                )
                            )
                        }
                        if (!shadowingDragActive && abs(shadowingDragOffsetX) > 0.001f) {
                            shadowingDragOffsetX *= 0.80f
                            if (abs(shadowingDragOffsetX) <= 0.002f) shadowingDragOffsetX = 0f
                        }
                        val combinedScale = shadowingSlideScale * shadowingWordScaleMul
                        val inClassroom = latestState.settings.shadowingEnvironment.isImmersiveVirtual
                        val slideX = shadowingSlideOffsetX + shadowingDragOffsetX
                        val wordPos = if (inClassroom) {
                            classroomLocalToWorld(slideX, 2.11f, -2.96f)
                        } else {
                            Vector3(
                                shadowingWordBasePos.x + slideX,
                                shadowingWordBasePos.y,
                                shadowingWordBasePos.z,
                            )
                        }
                        val baseYaw = if (inClassroom) classroomYawDeg else 0f
                        val dragTiltYaw = if (shadowingDragActive) (shadowingDragOffsetX * 28f).coerceIn(-18f, 18f) else 0f
                        shadowingWordGroupEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                            setPosition(wordPos)
                            setEulerAngles(EulerAngles(0f, baseYaw + dragTiltYaw, 0f))
                            setScaleVector(Vector3(combinedScale, combinedScale, combinedScale))
                        }
                    }

                    else -> Unit
                }
                delay(stepMs)
            }
        }
    }

    private fun registerTapRecursive(entity: Entity, action: () -> Unit) {
        tapHandlers[entity.id] = action
        runCatching {
            if (entity.valid) {
                for (child in entity.getChildren()) {
                    registerTapRecursive(child, action)
                }
            }
        }
    }

    private fun unregisterTapRecursive(entity: Entity) {
        tapHandlers.remove(entity.id)
        runCatching {
            if (entity.valid) {
                for (child in entity.getChildren()) {
                    unregisterTapRecursive(child)
                }
            }
        }
    }

    private fun isDescendantOf(entity: Entity, ancestor: Entity?): Boolean {
        if (ancestor == null || !ancestor.valid || !entity.valid) return false
        var current: Entity? = entity
        var depth = 0
        while (current != null && depth < 12) {
            if (current.id == ancestor.id) return true
            current = runCatching {
                if (current!!.valid) current!!.getParent() else null
            }.getOrNull()
            depth++
        }
        return false
    }

    private fun buildImmersiveRoamingCompanion(state: EchoLociUiState) {
        val mentor = CompanionMentorCatalog.byId(state.settings.selectedCompanionId)
        val (initialMood, initialLine) = CompanionMentorCatalog.resolveMoodAndLine(mentor, state)
        val moodsToLoad = listOf(
            CompanionMood.IDLE,
            CompanionMood.HAPPY,
            CompanionMood.PROUD,
            CompanionMood.ANGRY,
        )

        val quadW = 1.16f
        val quadH = 1.56f
        val hw = quadW * 0.5f
        val hh = quadH * 0.5f
        val topV = CurvedPageMeshBuilder.detectBitmapTopV()
        val botV = 1f - topV
        val n = Vector3(0f, 0f, 1f)
        val mesh = MeshResource.createWithMeshModel(
            model = MeshModel(
                positions = listOf(
                    Vector3(-hw, -hh, 0f),
                    Vector3(hw, -hh, 0f),
                    Vector3(hw, hh, 0f),
                    Vector3(-hw, hh, 0f),
                ),
                triangleIndices = listOf(0, 1, 2, 0, 2, 3),
                normals = listOf(n, n, n, n),
                uv0 = listOf(
                    Vector2(0f, botV),
                    Vector2(1f, botV),
                    Vector2(1f, topV),
                    Vector2(0f, topV),
                ),
            ),
            bounds = null,
            name = "roaming_companion_quad_${mentor.id}",
        ).also { roamingCompanionOwnedResources.add(it) }

        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }

        val root = Entity().apply {
            setName("roaming_companion_root_${mentor.id}")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(roamingCompanionX, 0f, roamingCompanionZ))
                setEulerAngles(EulerAngles(0f, roamingCompanionYawDeg, 0f))
            }
        }

        roamingCompanionMoodEntities.clear()
        for (mood in moodsToLoad) {
            val bmp = runCatching {
                context.assets.open(mentor.spriteAssetPath(mood)).use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull() ?: continue
            val tex = TextureResource(
                bmp,
                TextureCreateOption().apply {
                    name = "roaming_companion_${mentor.id}_${mood.spriteSuffix}_${System.nanoTime()}"
                    textureEncoding = TextureEncoding.SRGB
                    colorSpace = TextureColorSpace.SRGB
                    mipmapMode = TextureMipmapMode.NONE
                },
            ).also { roamingCompanionOwnedResources.add(it) }
            bmp.recycle()

            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(Color4.WHITE)
                setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setApplyToneMapping(false)
            }.also { roamingCompanionOwnedResources.add(it) }

            val moodEntity = ModelEntity(mesh, mat).apply {
                setName("roaming_companion_${mentor.id}_${mood.spriteSuffix}")
                components.get<TransformComponent>()?.setPosition(Vector3(0f, quadH * 0.5f, 0f))
                enabled = false
            }
            root.addChild(moodEntity)
            roamingCompanionMoodEntities[mood] = moodEntity
        }

        if (roamingCompanionMoodEntities.isEmpty()) {
            destroyEntitySafely(root)
            return
        }

        // Hit box for tapping the roaming companion in 3D space
        val hitShape = ShapeResource.createBox(Vector3(0.64f, 1.48f, 0.14f))
            .also { roamingCompanionOwnedResources.add(it) }
        val hitEntity = Entity().apply {
            setName("roaming_companion_hitbox_${mentor.id}")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, quadH * 0.5f, 0f))
            components.set(CollisionComponent(listOf(hitShape), PhysicsMaterialResource()))
            components.set(InteractableComponent())
            components.set(HoverEffectComponent())
        }
        root.addChild(hitEntity)
        registerTapRecursive(hitEntity) {
            roamingCompanionTapCount += 1
            roamingCompanionPauseSec = 4.2f
            val nextMood = when (roamingCompanionTapCount % 3) {
                1 -> CompanionMood.HAPPY
                2 -> CompanionMood.PROUD
                else -> CompanionMood.IDLE
            }
            setRoamingCompanionMood(nextMood)
            val line = if (mentor.tapLines.isNotEmpty()) {
                mentor.tapLines[(roamingCompanionTapCount - 1) % mentor.tapLines.size]
            } else {
                initialLine
            }
            store.speakCompanionLine(line)
        }

        setRoamingCompanionMood(initialMood)
        roamingCompanionRoot = root
        stageLayerEntity.addChild(root)
        stageOwnedEntities.add(root)
    }

    private fun setRoamingCompanionMood(mood: CompanionMood) {
        val resolved = if (roamingCompanionMoodEntities.containsKey(mood)) {
            mood
        } else {
            CompanionMood.IDLE
        }
        roamingCompanionActiveMood = resolved
        for ((m, entity) in roamingCompanionMoodEntities) {
            if (entity.valid) {
                entity.enabled = (m == resolved)
            }
        }
    }

    private fun updateImmersiveRoamingCompanion(dtSec: Float, elapsedSec: Float) {
        val root = roamingCompanionRoot?.takeIf { it.valid } ?: return
        val waypoints = ROAMING_COMPANION_WAYPOINTS
        val target = waypoints[roamingCompanionWaypointIdx % waypoints.size]

        var bobY: Float
        var tiltZ = 0f
        if (roamingCompanionPauseSec > 0f) {
            roamingCompanionPauseSec = (roamingCompanionPauseSec - dtSec).coerceAtLeast(0f)
            // Turn smoothly toward the viewer at origin (0, 0) while breathing gently
            val faceViewerYaw = Math.toDegrees(
                atan2((-roamingCompanionX).toDouble(), (-roamingCompanionZ).toDouble())
            ).toFloat()
            roamingCompanionYawDeg = lerpAngleDeg(roamingCompanionYawDeg, faceViewerYaw, 0.08f)
            bobY = 0.010f * sin(elapsedSec * 1.9f)
        } else {
            val dx = target.first - roamingCompanionX
            val dz = target.second - roamingCompanionZ
            val dist = hypot(dx, dz)
            if (dist < 0.06f) {
                roamingCompanionWaypointIdx = (roamingCompanionWaypointIdx + 1) % waypoints.size
                roamingCompanionPauseSec = 3.6f
                bobY = 0.010f * sin(elapsedSec * 1.9f)
            } else {
                val speedMps = 0.34f
                val step = minOf(dist, speedMps * dtSec)
                roamingCompanionX += (dx / dist) * step
                roamingCompanionZ += (dz / dist) * step
                // Keep slightly angled toward the viewer while strolling across the room
                val faceViewerYaw = Math.toDegrees(
                    atan2((-roamingCompanionX).toDouble(), (-roamingCompanionZ).toDouble())
                ).toFloat()
                val strideBias = (dx / dist) * 14f
                roamingCompanionYawDeg = lerpAngleDeg(roamingCompanionYawDeg, faceViewerYaw + strideBias, 0.06f)
                bobY = abs(sin(elapsedSec * 5.0f)) * 0.024f
                tiltZ = 2.0f * sin(elapsedSec * 5.0f)
            }
        }

        root.components.get<TransformComponent>()?.apply {
            setPosition(Vector3(roamingCompanionX, bobY, roamingCompanionZ))
            setEulerAngles(EulerAngles(0f, roamingCompanionYawDeg, tiltZ))
        }
    }

    private fun lerpAngleDeg(current: Float, target: Float, alpha: Float): Float {
        var delta = (target - current) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return current + delta * alpha
    }

    private fun clearStageEntities() {
        animationJob?.cancel()
        animationJob = null
        shadowingSlideInJob?.cancel()
        shadowingSlideInJob = null
        shadowingDragActive = false
        shadowingDragOffsetX = 0f
        shadowingDragTriggered = false

        tapHandlers.clear()
        selectorSlots.clear()
        selectorHaloRoot = null
        selectorInnerHaloEntity = null
        selectorOuterHaloEntity = null
        selectorInnerHaloMat = null
        selectorOuterHaloMat = null
        welcomePrepJob?.cancel()
        welcomePrepJob = null
        welcomeBookHandle?.let { handle -> runCatching { handle.dispose() } }
        welcomeBookHandle = null
        welcomeBurstWords.clear()
        welcomeRingOuterEntity = null
        welcomeRingInnerEntity = null
        welcomeMotes.clear()
        activeSingleBookEntity = null
        activeSingleBookHasPedestal = false
        homeBookDragYawOffset = 0f
        homeBookDragPitchOffset = 0f
        homeBookDragActive = false
        homeBookDragVelocityYaw = 0f
        activeSelectorDragBookId = null
        shadowingWordGroupEntity = null
        masteredOrbRoot = null
        masteredOrbCoreEntity = null
        masteredOrbRingEntity = null
        masteredOrbCheckEntity = null
        setMasteredOrbHoveredState(false)

        activeBookHandles.forEach { handle ->
            runCatching { handle.dispose() }
        }
        activeBookHandles.clear()

        stageOwnedEntities.forEach { destroyEntitySafely(it) }
        stageOwnedEntities.clear()
        welcomeOwnedResources.asReversed().forEach { res -> runCatching { res.close() } }
        welcomeOwnedResources.clear()
        pedestalOwnedResources.asReversed().forEach { res -> runCatching { res.close() } }
        pedestalOwnedResources.clear()
        selectorOwnedResources.asReversed().forEach { res -> runCatching { res.close() } }
        selectorOwnedResources.clear()
        masteredOrbOwnedResources.asReversed().forEach { res -> runCatching { res.close() } }
        masteredOrbOwnedResources.clear()
        shadowingOwnedResources.asReversed().forEach { res -> runCatching { res.close() } }
        shadowingOwnedResources.clear()
        roamingCompanionRoot = null
        roamingCompanionMoodEntities.clear()
        roamingCompanionOwnedResources.asReversed().forEach { res -> runCatching { res.close() } }
        roamingCompanionOwnedResources.clear()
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

    private fun adaptiveScaleForWord(word: String, baseScale: Float, minScale: Float): Float {
        val len = word.trim().length.coerceAtLeast(1)
        return if (len <= 9) {
            baseScale
        } else {
            (baseScale * (9f / len.toFloat())).coerceAtLeast(minScale)
        }
    }

    internal data class SelectorSlotTarget(
        val x: Float,
        val y: Float,
        val z: Float,
        val yaw: Float,
        val scale: Float,
    )

    companion object {
        private const val SELECTOR_BASE_Y = 1.32f
        private const val SELECTOR_FOCUSED_Y = 1.395f
        private const val SELECTOR_BASE_Z = -1.205f
        private const val SELECTOR_FOCUSED_Z = -1.175f
        private const val SELECTOR_IDLE_SCALE = 0.85f
        private const val SELECTOR_FOCUSED_SCALE = 1.02f
        private const val SELECTOR_HALO_Y_OFFSET = -0.225f

        /**
         * Computes fixed spatial slots for vocabulary books in [AppScreen.BOOK_SELECT].
         * Switching selection never swaps horizontal [x]/[yaw] positions; only the focused book
         * scales up, elevates vertically, and steps forward slightly.
         */
        internal fun computeSelectorSlotTargets(
            bookIds: List<String>,
            focusedId: String,
        ): List<SelectorSlotTarget> {
            if (bookIds.isEmpty()) return emptyList()
            val fixedSlots: List<Pair<Float, Float>> = when (bookIds.size) {
                1 -> listOf(0f to 0f)
                2 -> listOf(-0.24f to 10f, 0.24f to -10f)
                else -> listOf(-0.39f to 16f, 0f to 0f, 0.39f to -16f)
            }
            val focusIdx = bookIds.indexOf(focusedId).let { if (it >= 0) it else 0 }
            return bookIds.indices.map { idx ->
                val (x, yaw) = fixedSlots.getOrElse(idx) { 0f to 0f }
                val isFocused = idx == focusIdx
                SelectorSlotTarget(
                    x = x,
                    y = if (isFocused) SELECTOR_FOCUSED_Y else SELECTOR_BASE_Y,
                    z = if (isFocused) SELECTOR_FOCUSED_Z else SELECTOR_BASE_Z,
                    yaw = yaw,
                    scale = if (isFocused) SELECTOR_FOCUSED_SCALE else SELECTOR_IDLE_SCALE,
                )
            }
        }

        private val COLOR_PEARL_IVORY = Color4(0.98f, 0.96f, 0.91f, 1f)
        private val COLOR_CELADON_FACE = Color4(0.96f, 0.99f, 0.98f, 1f)
        private val COLOR_PINE_TEAL_GLOW = Color4(0.055f, 0.435f, 0.392f, 1f)
        private val COLOR_GOLD_GLOW = Color4(0.78f, 0.54f, 0.16f, 1f)
        private val COLOR_SAKURA_GLOW = Color4(0.79f, 0.31f, 0.43f, 1f)
        private val COLOR_ICE_BLUE_GLOW = Color4(0.28f, 0.62f, 0.96f, 1f)
        private val COLOR_MASTERED_EMERALD = Color4(0.08f, 0.85f, 0.66f, 1f)
        private val MASTERED_ORB_POS = Vector3(0f, 1.65f, -1.195f)
        private const val MASTERED_ORB_BASE_SCALE = 0.50f

        private val OPEN_BOOK_ANCHOR_POS = Vector3(0f, 1.30f, -1.185f)
        private const val OPEN_BOOK_TILT_DEG = -5f

        private val DEFAULT_ABSORB_ORIGIN = Vector3(0f, 1.40f, -1.20f)
        private val FOREHEAD_TARGET_POS = Vector3(0f, 1.58f, -0.82f)
        private const val EYE_SAFETY_Z_LIMIT = -0.82f

        private const val SWIPE_COMMIT_THRESHOLD_M = 0.085f
        private const val SWIPE_RELEASE_THRESHOLD_M = 0.045f
        private const val PINCH_AFTER_DRAG_COOLDOWN_MS = 320L

        private const val HOME_BOOK_DEFAULT_PITCH_DEG = -8f
        private const val HOME_BOOK_DEFAULT_YAW_DEG = 24f
        private const val HOME_BOOK_DEFAULT_ROLL_DEG = 15f

        private val ROAMING_COMPANION_WAYPOINTS: List<Pair<Float, Float>> = listOf(
            -1.24f to -1.76f,
            1.14f to -1.88f,
            0.84f to -2.28f,
            -0.96f to -2.18f,
            -1.36f to -1.48f,
        )
    }
}
