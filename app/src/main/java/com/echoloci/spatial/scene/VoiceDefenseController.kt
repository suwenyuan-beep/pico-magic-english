package com.echoloci.spatial.scene

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaPlayer
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import com.echoloci.spatial.audio.SherpaOnnxAsrEngine
import com.echoloci.spatial.audio.VoiceLoudnessMapper
import com.echoloci.spatial.game.DefenseEnemyState
import com.echoloci.spatial.game.DefenseLane
import com.echoloci.spatial.game.DuelCharacterProfile
import com.echoloci.spatial.game.DuelCharacterPose
import com.echoloci.spatial.game.DuelCharacterRoster
import com.echoloci.spatial.game.DuelOrbEngine
import com.echoloci.spatial.game.DuelOrbStatus
import com.echoloci.spatial.game.DuelRoundState
import com.echoloci.spatial.game.DuelVoiceEvent
import com.echoloci.spatial.game.EnemyArchetype
import com.echoloci.spatial.game.EnemyLifeState
import com.echoloci.spatial.game.VoiceDefenseEngine
import com.echoloci.spatial.game.VoiceDefenseWordMatcher
import com.echoloci.spatial.game.VoiceDefenseWordSelector
import com.echoloci.spatial.game.VoiceShotOutcome
import com.echoloci.spatial.game.stripChinesePosPrefix
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.ShadowingFontStyle
import com.echoloci.spatial.model.VoiceDefenseDifficulty
import com.echoloci.spatial.model.VoiceDefensePhase
import com.echoloci.spatial.model.VoiceDefenseTheme
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.model.WordGameKind
import com.echoloci.spatial.model.firstChineseMeaning
import com.echoloci.spatial.state.EchoLociStore
import com.echoloci.spatial.text3d.SpatialText3DMeshFactory
import com.echoloci.spatial.text3d.Text3DStyle
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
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
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Spatial controller for **EchoLoci「单词游戏」** (Standing-scale floor-level 3-lane Voice Defense).
 *
 * - Floor-anchored 3-lane Route 66 corridor (`LEFT`, `CENTER`, `RIGHT`) directly ahead of player
 * - Random dual-theme selection on entry (Western Toy Cowboys / 50s Retro Diner) + live swap
 * - Standing-scale Blender/Tripo `.glb` rigged enemy models with looping skeletal animations
 * - Danger-zone-only English letter hints on Chinese word signboards
 * - Pure voice auto-targeting (no eye-aiming required): speaking a word shoots & 1-shots the
 *   closest matching enemy; loud shouts trigger giant-text CRIT bonus + AOE knockback
 * - 3 lives with automatic addition of damaging enemies' words into `WordLearningStatus.VOCAB`
 */
class VoiceDefenseController private constructor(
    private val rootContent: SpatialViewContent,
    private val textFactory: SpatialText3DMeshFactory,
    private val scope: CoroutineScope,
    private val store: EchoLociStore,
    private val context: Context,
    private val asrEngine: SherpaOnnxAsrEngine,
    private val ownsAsrEngine: Boolean,
) {
    constructor(
        rootContent: SpatialViewContent,
        textFactory: SpatialText3DMeshFactory,
        scope: CoroutineScope,
        store: EchoLociStore,
        context: Context,
        asrEngine: SherpaOnnxAsrEngine? = null,
    ) : this(
        rootContent = rootContent,
        textFactory = textFactory,
        scope = scope,
        store = store,
        context = context,
        asrEngine = asrEngine ?: SherpaOnnxAsrEngine(context),
        ownsAsrEngine = asrEngine == null,
    )
    private val rootEntity = Entity().apply {
        setName("echoloci_voice_defense_root")
    }

    private data class WordBullet(
        val entity: Entity,
        val ownedResources: MutableList<Resource>,
        val startPos: Vector3,
        val targetPos: Vector3,
        val targetScale: Float,
        val isCrit: Boolean,
        val isHit: Boolean,
        val scoreDelta: Int = 0,
        val comboCount: Int = 0,
        val aoePositions: List<Vector3> = emptyList(),
        var elapsedSec: Float = 0f,
        val durationSec: Float = 0.28f,
        var trailTimerSec: Float = 0f,
        var impactSpawned: Boolean = false,
        val onImpact: (() -> Unit)? = null,
        val useGravityMiss: Boolean = false,
        var curPos: Vector3 = startPos,
        var vel: Vector3 = Vector3(0f, 0f, 0f),
        var landedSec: Float = 0f,
        var yawDeg: Float = 0f,
    )

    private data class ShockwaveRing(
        val entity: Entity,
        val material: UnlitMaterial,
        var elapsedSec: Float = 0f,
        val durationSec: Float = 0.44f,
        val maxScale: Float = 2.8f,
    )

    private data class VfxParticle(
        val entity: Entity,
        val material: UnlitMaterial,
        var pos: Vector3,
        var vel: Vector3,
        val gravity: Float,
        val spinSpeed: Float,
        val baseScale: Float,
        var elapsedSec: Float = 0f,
        val durationSec: Float = 0.55f,
    )

    private data class FloatingPopup(
        val entity: Entity,
        val ownedResources: MutableList<Resource>,
        val startPos: Vector3,
        val baseScale: Float,
        var elapsedSec: Float = 0f,
        val durationSec: Float = 0.85f,
    )

    private val modelLib = VoiceDefenseModelLibrary(context)
    private val engine = VoiceDefenseEngine()

    @Volatile
    private var activeMatchWords: Set<String> = emptySet()

    private var hmdProvider: HMDTrackingProvider? = null
    private var hmdStarted = false
    private var handProvider: HandTrackingProvider? = null
    private var handStarted = false
    private var controllerProvider: ControllerTrackingProvider? = null
    private var controllerStarted = false
    private var startedPlaneTracking = false

    private var sharedRippleMesh: MeshResource? = null
    private var sharedSparkMesh: MeshResource? = null
    private var sharedShardMesh: MeshResource? = null

    private var arenaEntity: VoiceDefenseModelLibrary.InstantiatedModel? = null
    private val arenaCovers = ArrayList<VoiceDefenseModelLibrary.InstantiatedModel>()
    private val heartGems = ArrayList<VoiceDefenseModelLibrary.InstantiatedModel>()
    private val defenseMages = HashMap<DefenseLane, VoiceDefenseVisualFactory.DefenseMageHandle>()
    private var defenseMageLineup: Map<DefenseLane, DuelCharacterProfile> = emptyMap()
    private var lastDefenseCenterMageId: String? = null
    private val enemyVisuals = HashMap<Long, VoiceDefenseVisualFactory.EnemyVisualHandle>()
    private val entityIdToEnemyId = HashMap<Long, Long>()
    private val entityIdToPropId = HashMap<Long, Long>()

    private data class ActiveFieldProp(
        val id: Long,
        val kind: AlphabetPropKind,
        val handle: VoiceDefenseVisualFactory.PropVisualHandle,
        val lateralM: Float,
        val distM: Float,
    )

    private var activeFieldProp: ActiveFieldProp? = null
    private var nextFieldPropId = 90_000L
    private var propSpawnCooldownSec = 3.5f
    private var propCycleIndex = 0
    private var defenseSlowMoSec = 0f
    private var defenseStunSec = 0f
    private var defenseMageSubtitleSpeaker = ""
    private var defenseMageSubtitleText = ""
    private var defenseMageSubtitleTimerSec = 0f
    private var defenseIdleTauntCooldownSec = 13.0f
    private val activeBullets = ArrayList<WordBullet>()
    private val activeRipples = ArrayList<ShockwaveRing>()
    private val activeParticles = ArrayList<VfxParticle>()
    private val activePopups = ArrayList<FloatingPopup>()
    private val alertedDangerEnemyIds = HashSet<Long>()
    private var lastDangerAlertMs = 0L

    // Arena world-space frame (anchored on room floor directly ahead of user)
    private var arenaOrigin = Vector3(0f, 0f, 0f)
    private var arenaForward = Vector3(0f, 0f, -1f)
    private var arenaRight = Vector3(1f, 0f, 0f)
    private var arenaYawDeg = 0f
    private var arenaRotateCollider: Entity? = null
    private var arenaRotateColliderShape: ShapeResource? = null
    private var draggingArenaRotate = false
    private var arenaRotateDragAccum = 0f
    private var floorY = SpatialEnvironmentController.cachedRealFloorY ?: 0.0f
    private var hudHeadY = 1.55f
    private var arenaInitialized = false

    var onArenaFrameUpdated: (() -> Unit)? = null
    var onHudPoseUpdated: ((Vector3, EulerAngles) -> Unit)? = null

    private var countdownJob: Job? = null
    private val countdownEntities = ArrayList<Entity>()
    private val countdownResources = ArrayList<Resource>()
    private var isCountingDown = false
    private var countdownNumber = 0
    private var hudFollowPos = SpatialGameDockPose.DEFAULT_POS
    private var hudFollowYawDeg = 0f
    private var hudFollowInitialized = false

    private var currentTheme: VoiceDefenseTheme = VoiceDefenseTheme.WESTERN_TOY
    private var active = false
    private var disposed = false
    private var latestState: EchoLociUiState = store.state.value
    private var loopJob: Job? = null
    private var planeProbeJob: Job? = null
    private var lastHudSyncMs = 0L
    private var runInitialBestScore = 0
    private var brokeRecordThisRun = false

    // 1v1 Duel Floating-Orb Conversion Mode state
    private enum class DuelOrbAnimPhase {
        INTRO_FAN_OUT,
        ORBITING,
        INCOMING_SHOT,
        HOLD_TRANSFORM,
        FLY_TO_OPPONENT,
        COUNTER_WAIT,
        COUNTER_HOLD_TRANSFORM,
        COUNTER_FLYING,
    }

    private data class ActiveDuelOrbVisual(
        val orbId: Long,
        val slotIndex: Int,
        val handle: VoiceDefenseVisualFactory.DuelOrbVisualHandle,
        var animPhase: DuelOrbAnimPhase,
        var phaseTimerSec: Float = 0f,
        var launchDelaySec: Float = 0f,
        var startPos: Vector3 = Vector3(0f, 0f, 0f),
        var targetPos: Vector3 = Vector3(0f, 0f, 0f),
        var baseOrbPos: Vector3 = Vector3(0f, 0f, 0f),
    )

    private var isDuelRun = false
    private val duelEngine = DuelOrbEngine()
    private var duelStandee: VoiceDefenseVisualFactory.DuelStandeeHandle? = null
    private val duelOrbVisuals = LinkedHashMap<Long, ActiveDuelOrbVisual>()
    private var duelPoseOverride: DuelCharacterPose? = null
    private var duelPoseOverrideSec = 0f
    private var duelHitFlashSec = 0f
    private var duelKnockbackOffsetM = 0f
    private var duelPendingNextWaveSec = -1f
    private var duelPendingNextStageSec = -1f
    private var duelPendingDefeatSettlementSec = -1f
    private var saoBannerEntity: Entity? = null
    private val saoBannerResources = ArrayList<Resource>()
    private var duelIntroElapsedSec = -1f
    private var duelIntroPostSpawnSec = 0f
    private var duelIntroOrbsSpawned = false
    private var duelArmorBreakPauseSec = 0f
    private val duelLastVoiceVariantByKey = HashMap<String, String>()
    private val duelVoiceAssetCache = HashMap<String, List<String>>()
    private var duelPhaseTag = ""
    private var duelMediaPlayer: MediaPlayer? = null
    private var duelSfxMediaPlayer: MediaPlayer? = null
    private var duelLastLineTimestampMs = 0L
    private var duelVoiceGeneration = 0L
    private var duelStarlightArena: VoiceDefenseVisualFactory.DuelStarlightArenaHandle? = null
    private var duelBgmPlayer: MediaPlayer? = null
    private var duelBgmTrackPath = ""
    private var duelBgmCurrentVol = 0.15f
    private var duelStingerPlayer: MediaPlayer? = null
    private var duelSubtitleText = ""
    private var duelSubtitleTimerSec = 0f

    private fun activePhase(): VoiceDefensePhase = if (isDuelRun) duelEngine.phase else engine.phase

    init {
        runCatching {
            if (rootEntity.valid) {
                rootContent.addEntity(rootEntity)
            }
        }
    }

    @MainThread
    fun setActive(active: Boolean, state: EchoLociUiState) {
        if (disposed) return
        latestState = state
        if (!active) {
            if (this.active) deactivateInternal()
            return
        }
        if (this.active) {
            onStateUpdated(state)
            return
        }

        this.active = true
        val diff = state.settings.voiceDefenseDifficulty
        currentTheme = diff.theme
        modelLib.preloadAll()
        ensureSharedMeshes()
        startTrackingProvidersSafely()
        captureArenaFrameFromHmd()
        probeFloorPlaneAsync()
        if (state.voiceDefenseHud.isCountingDown || state.voiceDefenseHud.phase != VoiceDefensePhase.READY) {
            startNewGame()
        } else {
            enterReadySelection()
        }
        startGameLoop()
    }

    @MainThread
    fun onStateUpdated(state: EchoLociUiState) {
        latestState = state
        if (!active || disposed) return
        val desiredTheme = state.settings.voiceDefenseDifficulty.theme
        if (desiredTheme != currentTheme) {
            currentTheme = desiredTheme
            if (activePhase() != VoiceDefensePhase.READY) {
                for (enemy in engine.enemies) {
                    val handle = enemyVisuals[enemy.id] ?: continue
                    VoiceDefenseVisualFactory.refreshSignboardIfNeeded(
                        handle = handle,
                        enemy = enemy,
                        theme = currentTheme,
                        isBossStyle = false,
                        displayMode = VoiceDefenseVisualFactory.SignboardDisplayMode.ENGLISH_READ_ALOUD,
                    )
                }
                syncHud(force = true, bannerOverride = "⚡ 已切换挑战模式：${currentTheme.label}")
            } else {
                syncHud(force = true)
            }
        }
    }

    @MainThread
    fun restartListeningIfActive() {
        if (disposed || !active) return
        if (activePhase() != VoiceDefensePhase.READY) {
            startAsrListening()
        }
    }

    @MainThread
    fun enterReadySelection() {
        if (disposed || !active) return
        clearCountdownVisuals()
        activeMatchWords = emptySet()
        asrEngine.setActiveHotwords(emptyList())
        asrEngine.stopListening()
        clearEnemiesAndProjectiles()
        clearArenaVisuals()
        val diff = VoiceDefenseDifficulty.STANDARD
        isDuelRun = true
        duelEngine.resetToReady(diff)
        currentTheme = diff.theme
        brokeRecordThisRun = false
        engine.resetToReady(diff)
        syncHud(
            force = true,
            bannerOverride = if (isDuelRun) {
                "准备开始词咒对决，迎战 13 位魔法导师"
            } else {
                "请选择难度模式，开始后将召唤对应主题的 3D 赛道与敌人"
            },
        )
    }

    @MainThread
    fun startNewGame() {
        if (disposed || !active) return
        clearCountdownVisuals()
        clearEnemiesAndProjectiles()
        asrEngine.stopListening()
        val diff = VoiceDefenseDifficulty.STANDARD
        isDuelRun = true
        duelEngine.resetToReady(diff)
        currentTheme = diff.theme
        runInitialBestScore = store.state.value.settings.voiceDefenseBestScoreFor(diff)
        brokeRecordThisRun = false
        captureArenaFrameFromHmd()
        rebuildArenaVisuals()
        probeFloorPlaneAsync()
        val anchoredIds = latestState.currentBookMemoryAnchors.map { it.wordId }.toSet()
        val deck = if (isDuelRun) {
            VoiceDefenseWordSelector.buildPriorityDeck(
                bookWords = latestState.currentBookWords,
                cardsById = latestState.cardsById,
                anchoredIds = anchoredIds,
            )
        } else {
            VoiceDefenseWordSelector.buildRandomizedDefenseDeck(
                bookWords = latestState.currentBookWords,
            )
        }
        engine.resetToReady(diff)
        isCountingDown = true
        countdownNumber = 3
        onHudPoseUpdated?.invoke(hudFollowPos, EulerAngles(-24f, hudFollowYawDeg, 0f))
        syncHud(force = true, bannerOverride = "⏱ 准备开始... 3")

        countdownJob = scope.launch(Dispatchers.Main.immediate) {
            val roster = com.echoloci.spatial.game.DuelCharacterRoster.characters
            val stageIdx = latestState.selectedDuelStartStage.coerceIn(1, roster.size)
            val opponentName = roster[stageIdx - 1].nameZh
            for (n in 3 downTo 1) {
                if (!isActive || !active || disposed) return@launch
                countdownNumber = n
                syncHud(force = true, bannerOverride = "⏱ READY... $n")
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playDefenseHint()
                }
                showSaoBanner(
                    headline = n.toString(),
                    subtitle = "READY",
                    accentColorInt = if (n == 1) 0xFFF59E0B.toInt() else 0xFF38BDF8.toInt(),
                    isNumeral = true,
                    initialScale = 0.55f,
                )
                val stepMs = 30L
                val totalSteps = 26
                for (step in 0..totalSteps) {
                    if (!isActive || !active || disposed) break
                    val t = step.toFloat() / totalSteps.toFloat()
                    val s = if (t < 0.30f) {
                        val u = t / 0.30f
                        0.55f + (1.14f - 0.55f) * u
                    } else {
                        val u = (t - 0.30f) / 0.70f
                        1.14f + (0.98f - 1.14f) * u
                    }
                    saoBannerEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()
                        ?.setScaleVector(Vector3(s, s, s))
                    delay(stepMs)
                }
                clearSaoBanner()
                delay(80L)
            }
            if (!isActive || !active || disposed) return@launch
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseGameStart(diff == VoiceDefenseDifficulty.CHALLENGE)
            }
            // Crisp 2D SAO "DUEL!" banner flash right before combat begins
            showSaoBanner(
                headline = "DUEL!",
                subtitle = if (isDuelRun) "PICO  VS  $opponentName" else "READY TO FIGHT",
                accentColorInt = 0xFFF3CE74.toInt(),
                isNumeral = false,
                initialScale = 0.68f,
            )
            val duelSteps = 18
            for (step in 0..duelSteps) {
                if (!isActive || !active || disposed) break
                val t = step.toFloat() / duelSteps.toFloat()
                val s = if (t < 0.35f) {
                    0.68f + (1.12f - 0.68f) * (t / 0.35f)
                } else {
                    1.12f + (1.0f - 1.12f) * ((t - 0.35f) / 0.65f)
                }
                saoBannerEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()
                    ?.setScaleVector(Vector3(s, s, s))
                delay(30L)
            }
            clearSaoBanner()
            if (!isActive || !active || disposed) return@launch
            isCountingDown = false
            countdownNumber = 0
            if (isDuelRun) {
                startDuelRun(deck, diff)
            } else {
                engine.startNewGame(deck, VoiceDefenseDifficulty.STANDARD)
                alertedDangerEnemyIds.clear()
                lastDangerAlertMs = 0L
                defenseSlowMoSec = 0f
                defenseStunSec = 0f
                defenseMageSubtitleSpeaker = ""
                defenseMageSubtitleText = ""
                defenseMageSubtitleTimerSec = 0f
                defenseIdleTauntCooldownSec = 13.0f
                propSpawnCooldownSec = 5.5f
                defenseMageLineup = VoiceDefenseEngine.pickRandomDefenseMageLineup(lastDefenseCenterMageId)
                lastDefenseCenterMageId = defenseMageLineup[DefenseLane.CENTER]?.id
                ensureDefenseMagesSynced(0f, 0f)
                triggerDefenseMageIntro(DefenseLane.CENTER)
                refreshHeartGemsVisibility()
                val leadName = mageDisplayNameForLane(DefenseLane.CENTER)
                syncHud(force = true, bannerOverride = "🛡️ $leadName 率领使魔阵线现身！大声读出使魔下方英文将其击碎")
            }
            startAsrListening()
        }
    }

    private fun spawnCountdownDigitsAcrossLanes(
        digitText: String,
        style: Text3DStyle,
        typeface: Typeface,
    ) {
        clearCountdownEntitiesOnly()
        if (!rootEntity.valid) return
        val created = textFactory.createWordEntity(
            text = digitText,
            style = style,
            interactable = false,
            typeface = typeface,
        ) ?: return
        val digitEnt = created.first
        val pos = laneWorldFloorPos(0f, 3.1f, 1.15f)
        digitEnt.components.get<TransformComponent>()?.apply {
            setPosition(pos)
            setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
            setScaleVector(Vector3(0.45f, 0.45f, 0.45f))
        }
        rootEntity.addChild(digitEnt)
        countdownEntities.add(digitEnt)
    }

    private fun clearCountdownEntitiesOnly() {
        for (ent in countdownEntities) {
            destroyEntitySafely(ent)
        }
        countdownEntities.clear()
        for (res in countdownResources) {
            runCatching { if (res.valid) res.close() }
        }
        countdownResources.clear()
    }

    private fun showSaoBanner(
        headline: String,
        subtitle: String,
        accentColorInt: Int,
        isNumeral: Boolean = false,
        initialScale: Float = 1.0f,
    ) {
        clearSaoBanner()
        if (!rootEntity.valid) return
        val (ent, res) = VoiceDefenseVisualFactory.createSaoDuelBannerQuad(
            headline = headline,
            subtitle = subtitle,
            accentColorInt = accentColorInt,
            isNumeral = isNumeral,
        )
        val bannerPos = laneWorldFloorPos(0f, 1.85f, (hudHeadY - floorY + 0.04f).coerceIn(1.25f, 1.72f))
        ent.components.get<TransformComponent>()?.apply {
            setPosition(bannerPos)
            setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
            setScaleVector(Vector3(initialScale, initialScale, initialScale))
        }
        rootEntity.addChild(ent)
        saoBannerEntity = ent
        saoBannerResources.addAll(res)
    }

    private fun clearSaoBanner() {
        saoBannerEntity?.let { destroyEntitySafely(it) }
        saoBannerEntity = null
        saoBannerResources.asReversed().forEach { runCatching { if (it.valid) it.close() } }
        saoBannerResources.clear()
    }

    private fun clearCountdownVisuals() {
        countdownJob?.cancel()
        countdownJob = null
        clearCountdownEntitiesOnly()
        clearSaoBanner()
        isCountingDown = false
        countdownNumber = 0
    }

    private fun resolveCountdownTypeface(fontStyle: ShadowingFontStyle): Typeface =
        Text3DMetallicPalette.resolveTypeface(context, fontStyle)

    @MainThread
    fun recenterArena() {
        if (disposed || !active) return
        arenaInitialized = false
        floorY = SpatialEnvironmentController.cachedRealFloorY ?: 0.0f
        captureArenaFrameFromHmd()
        if (activePhase() != VoiceDefensePhase.READY) {
            rebuildArenaVisuals()
        }
        probeFloorPlaneAsync()
        syncHud(force = true, bannerOverride = "🧭 已重新校准正前方空间朝向与地面")
    }

    @MainThread
    fun fireSampleAtLocked(targetScale: Float) {
        if (disposed || !active) return
        if (activePhase() == VoiceDefensePhase.READY || activePhase() == VoiceDefensePhase.GAME_OVER) {
            startNewGame()
            return
        }
        if (isDuelRun) {
            val targetOrb = duelEngine.orbs.firstOrNull { it.status == DuelOrbStatus.ORBITING } ?: return
            handleRecognizedSpeech(targetOrb.wordEntry.word, targetScale)
            return
        }
        val target = engine.nearestMarchingEnemy() ?: return
        handleRecognizedSpeech(target.wordEntry.word, targetScale)
    }

    @MainThread
    fun triggerHint() {
        if (disposed || !active) return
        if (isDuelRun) {
            val hinted = duelEngine.revealOneHint() ?: return
            duelOrbVisuals[hinted.orbId]?.handle?.showChineseOrb(hinted.wordEntry, hintRevealed = true)
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseHint()
            }
            if (latestState.settings.enableSpatialSpeech) {
                store.audioEngine.speakObjectWordQuick(
                    text = hinted.wordEntry.word,
                    language = hinted.wordEntry.language,
                    reading = hinted.wordEntry.reading,
                    boostVolume = true,
                )
            }
            duelOrbVisuals[hinted.orbId]?.baseOrbPos?.let { pos ->
                spawnShockwaveRing(position = pos, color = COLOR_GOLD_GLOW, maxScale = 1.9f)
            }
            val firstChar = hinted.wordEntry.word.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
            val rawZh = firstChineseMeaning(hinted.wordEntry.meaningZh).trim()
            val cleanZh = stripChinesePosPrefix(rawZh).ifEmpty { rawZh }
            val phonetic = hinted.wordEntry.reading.trim().ifEmpty { hinted.wordEntry.romajiOrSyllables.trim() }
            val phoneticNote = if (phonetic.isNotEmpty()) " $phonetic" else ""
            syncHud(
                force = true,
                bannerOverride = "💡 提示「$cleanZh」: 首字母 [$firstChar]$phoneticNote · ${hinted.wordEntry.word.trim().length} 字母",
            )
            return
        }
        val updated = engine.revealHint(null) ?: return
        enemyVisuals[updated.id]?.let { handle ->
            VoiceDefenseVisualFactory.refreshSignboardIfNeeded(
                handle = handle,
                enemy = updated,
                theme = currentTheme,
                displayMode = VoiceDefenseVisualFactory.SignboardDisplayMode.ENGLISH_READ_ALOUD,
            )
        }
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playDefenseHint()
        }
        if (latestState.settings.enableSpatialSpeech) {
            store.audioEngine.speakObjectWordQuick(
                text = updated.wordEntry.word,
                language = updated.wordEntry.language,
                reading = updated.wordEntry.reading,
            )
        }
        spawnShockwaveRing(
            position = enemyWorldCenter(updated),
            color = COLOR_GOLD_GLOW,
            maxScale = 1.9f,
        )
        val readingNote = updated.wordEntry.reading.trim().takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()
        syncHud(force = true, bannerOverride = "🔊 发音提示「${updated.wordEntry.word}」$readingNote · ${updated.wordEntry.meaningZh}")
    }

    @MainThread
    fun handleEntityTap(entity: Entity): Boolean {
        if (disposed || !active || !entity.valid) return false
        val propId = resolvePropId(entity)
        if (propId != null && activeFieldProp?.id == propId) {
            activateFieldProp(spokenScale = VoiceDefenseEngine.CRIT_SCALE_THRESHOLD + 0.25f)
            return true
        }
        val enemyId = resolveEnemyId(entity) ?: return false
        val target = engine.enemies.firstOrNull { it.id == enemyId } ?: return false
        target.hintLevel = (target.hintLevel + 1).coerceAtMost(2)
        target.hitFlashSec = 0.20f
        enemyVisuals[enemyId]?.let { handle ->
            VoiceDefenseVisualFactory.refreshSignboardIfNeeded(
                handle = handle,
                enemy = target,
                theme = currentTheme,
                displayMode = VoiceDefenseVisualFactory.SignboardDisplayMode.ENGLISH_READ_ALOUD,
            )
        }
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playDefenseHint()
        }
        if (latestState.settings.enableSpatialSpeech) {
            store.audioEngine.speakObjectWordQuick(
                text = target.wordEntry.word,
                language = target.wordEntry.language,
                reading = target.wordEntry.reading,
            )
        }
        spawnShockwaveRing(
            position = enemyWorldCenter(target),
            color = COLOR_GOLD_GLOW,
            maxScale = 1.9f,
        )
        val readingNote = target.wordEntry.reading.trim().takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()
        syncHud(force = true, bannerOverride = "🔊 发音提示「${target.wordEntry.word}」$readingNote · ${target.wordEntry.meaningZh}")
        return true
    }

    @MainThread
    fun dispose() {
        if (disposed) return
        disposed = true
        deactivateInternal()
        if (ownsAsrEngine) {
            asrEngine.release()
        }
        modelLib.releaseTemplates()

        runCatching {
            if (rootEntity.valid) {
                rootContent.removeEntity(rootEntity)
                rootEntity.destroy(true)
            }
        }
        runCatching { sharedRippleMesh?.takeIf { it.valid }?.close() }
        runCatching { sharedSparkMesh?.takeIf { it.valid }?.close() }
        runCatching { sharedShardMesh?.takeIf { it.valid }?.close() }
        sharedRippleMesh = null
        sharedSparkMesh = null
        sharedShardMesh = null
    }

    private fun deactivateInternal() {
        active = false
        arenaInitialized = false
        hudFollowInitialized = false
        clearCountdownVisuals()
        activeMatchWords = emptySet()
        asrEngine.setActiveHotwords(emptyList())
        asrEngine.stopListening()
        loopJob?.cancel()
        loopJob = null
        planeProbeJob?.cancel()
        planeProbeJob = null
        stopTrackingProvidersSafely()
        stopPlaneTrackingIfOwned()
        clearEnemiesAndProjectiles()
        clearArenaVisuals()
    }

    private fun syncAsrHotwords() {
        val nextWords = if (!disposed && active && activePhase() == VoiceDefensePhase.PLAYING) {
            buildSet {
                activeFieldProp?.kind?.triggerWord?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                if (isDuelRun) {
                    addAll(duelEngine.activeOrbitingWords())
                    addAll(HIDDEN_CURSE_HOTWORDS)
                } else {
                    for (enemy in engine.enemies) {
                        if (enemy.state == EnemyLifeState.MARCHING) {
                            val w = enemy.wordEntry.word.trim()
                            if (w.isNotEmpty()) add(w)
                        }
                    }
                }
            }
        } else {
            emptySet()
        }
        if (nextWords != activeMatchWords) {
            activeMatchWords = nextWords
            asrEngine.setActiveHotwords(nextWords)
        }
    }

    private fun startAsrListening() {
        asrEngine.setRapidVolumeOnly(false)
        syncAsrHotwords()
        asrEngine.startListening(
            onStatusChanged = { msg ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (!disposed && active) {
                        store.updateVoiceDefenseHud { it.copy(statusBanner = msg) }
                    }
                }
            },
            onMicStateChanged = { micActive ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (!disposed && active) {
                        store.updateVoiceDefenseHud { it.copy(micActive = micActive) }
                    }
                }
            },
            onLiveVolume = { rms, liveScale ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (!disposed && active) {
                        store.updateVoiceDefenseHud { it.copy(liveRms = rms, liveScale = liveScale) }
                    }
                }
            },
            onUtteranceRecognized = { text, _, targetScale ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (!disposed && active) {
                        handleRecognizedSpeech(text, targetScale)
                    }
                }
            },
            onPartialRecognized = { partialText, _, targetScale ->
                val targets = activeMatchWords
                if (!disposed && active && targets.isNotEmpty() &&
                    targets.any { VoiceDefenseWordMatcher.isWordSpokenMatch(partialText, it) }
                ) {
                    scope.launch(Dispatchers.Main.immediate) {
                        if (!disposed && active) {
                            handleRecognizedSpeech(partialText, targetScale)
                        }
                    }
                    true
                } else {
                    false
                }
            },
        )
    }

    private fun handleRecognizedSpeech(rawText: String, targetScale: Float) {
        if (activePhase() == VoiceDefensePhase.PLAYING) {
            val activeProp = activeFieldProp
            if (activeProp != null && VoiceDefenseWordMatcher.isWordSpokenMatch(rawText, activeProp.kind.triggerWord)) {
                val (mouthPos, _) = resolveMouthOriginAndForward()
                val propPos = laneWorldFloorPos(activeProp.lateralM, activeProp.distM, 0.35f)
                spawnWordBullet(
                    text = activeProp.kind.triggerWord,
                    startPos = mouthPos,
                    targetPos = propPos,
                    targetScale = 1.25f,
                    isCrit = false,
                    isHit = true,
                )
                activateFieldProp(targetScale)
                return
            }
        }
        if (isDuelRun) {
            handleDuelSpokenSpeech(rawText, targetScale)
            return
        }
        if (engine.phase != VoiceDefensePhase.PLAYING) return
        val outcome = engine.applyVoiceShot(rawText, 1.0f, lockedEnemyId = null)
        val (mouthPos, hmdFwd) = resolveMouthOriginAndForward()

        when (outcome) {
            is VoiceShotOutcome.Hit -> {
                val enemy = engine.enemies.firstOrNull { it.id == outcome.primaryEnemyId }
                enemyVisuals[outcome.primaryEnemyId]?.modelInstance?.playOneShot("Hit")
                val hitLane = enemy?.lane ?: DefenseLane.CENTER
                defenseMages[hitLane]?.triggerHit()
                val isComboMilestone = engine.combo > 0 && engine.combo % 5 == 0
                triggerDefenseMageReaction(
                    lane = hitLane,
                    sfxEvent = DuelVoiceEvent.SFX_HIT,
                    followUpEvent = DuelVoiceEvent.HIT,
                    fallbackLines = listOf(
                        "唔！我的使魔怎么瞬间被念碎了！",
                        "可恶……你的发音居然这么准！",
                        "呀！这一只可是我精心召唤的使魔！",
                    ),
                    forceFollowUp = isComboMilestone,
                )
                val targetWorldPos = if (enemy != null) {
                    enemyWorldCenter(enemy)
                } else {
                    Vector3(
                        mouthPos.x + hmdFwd.x * 4.0f,
                        mouthPos.y + hmdFwd.y * 4.0f,
                        mouthPos.z + hmdFwd.z * 4.0f,
                    )
                }
                spawnWordBullet(
                    text = outcome.matchedWord.word,
                    startPos = mouthPos,
                    targetPos = targetWorldPos,
                    targetScale = 1.05f,
                    isCrit = false,
                    isHit = true,
                    scoreDelta = outcome.scoreDelta,
                    comboCount = engine.combo,
                )
                val targetEntity = enemyVisuals[outcome.primaryEnemyId]?.rootEntity
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playDefenseLaunch(false)
                    store.audioEngine.playDefenseHit(false, targetEntity, engine.combo)
                }
                store.recordVoiceDefenseBest(VoiceDefenseDifficulty.STANDARD, engine.score, engine.wave)
                var recordNote = ""
                if (!brokeRecordThisRun && engine.score > runInitialBestScore && engine.score > 0) {
                    val announceBreak = runInitialBestScore > 0
                    brokeRecordThisRun = true
                    if (announceBreak) {
                        recordNote = " · 🏆 刷新个人最高分！"
                        if (latestState.settings.enableSpatialChimes) {
                            store.audioEngine.playDefenseNewRecord()
                        }
                        spawnFireworkBurst(
                            center = laneWorldFloorPos(0f, 4.6f, 2.5f),
                            goldOnly = true,
                        )
                    }
                }
                store.updateVoiceDefenseHud {
                    it.copy(
                        lastSpokenText = outcome.matchedWord.word,
                        lastSpokenScale = 1.0f,
                        isNewRecord = brokeRecordThisRun,
                        statusBanner = "✨ 击碎「${outcome.matchedWord.word}」+${outcome.scoreDelta}分 (${engine.comboMultiplier}x)$recordNote",
                    )
                }
                syncHud(force = true)
            }
            is VoiceShotOutcome.Miss -> {
                if (outcome.cleanedSpoken.isBlank()) return
                val missTarget = Vector3(
                    mouthPos.x + hmdFwd.x * 1.4f,
                    mouthPos.y + hmdFwd.y * 1.4f,
                    mouthPos.z + hmdFwd.z * 1.4f,
                )
                spawnWordBullet(
                    text = outcome.cleanedSpoken.take(18),
                    startPos = mouthPos,
                    targetPos = missTarget,
                    targetScale = 0.95f,
                    isCrit = false,
                    isHit = false,
                    useGravityMiss = true,
                    initialVel = Vector3(
                        hmdFwd.x * 2.4f,
                        hmdFwd.y * 2.4f + 0.85f,
                        hmdFwd.z * 2.4f,
                    ),
                )
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playDefenseMiss()
                }
                store.updateVoiceDefenseHud {
                    it.copy(
                        lastSpokenText = outcome.cleanedSpoken,
                        lastSpokenScale = 1.0f,
                        statusBanner = "💨 识别到「${outcome.cleanedSpoken}」未命中，连击保留 (${engine.comboMultiplier}x)",
                    )
                }
            }
        }
    }

    private fun startGameLoop() {
        loopJob?.cancel()
        loopJob = scope.launch(Dispatchers.Main.immediate) {
            val stepMs = 16L
            val dt = stepMs / 1000f
            var elapsedSec = 0f
            while (isActive && active && !disposed) {
                elapsedSec += dt
                stepDefenseSimulation(dt, elapsedSec)
                stepWordBullets(dt)
                stepShockwaveRings(dt)
                stepParticles(dt)
                stepFloatingPopups(dt)
                updateHeadFollowingHud(dt)
                updateWandTipTracking(dt)
                if (System.currentTimeMillis() - lastHudSyncMs >= 95L) {
                    syncHud(force = false)
                }
                delay(stepMs)
            }
        }
    }

    private fun updateHeadFollowingHud(dt: Float) {
        if (!active || (!isCountingDown && activePhase() == VoiceDefensePhase.READY)) return
        val hmdPose = runCatching {
            if (hmdStarted) hmdProvider?.latestData?.hmdPose else null
        }.getOrNull() ?: return
        if (!isValidTrackingPos(hmdPose.position)) return

        val localHead = worldToRootLocal(hmdPose.position)
        val rawWorldFwd = hmdPose.rotation.rotateVector(Vector3(0f, 0f, -1f))
        val localAhead = worldToRootLocal(
            Vector3(
                hmdPose.position.x + rawWorldFwd.x,
                hmdPose.position.y + rawWorldFwd.y,
                hmdPose.position.z + rawWorldFwd.z,
            ),
        )
        val dfx = localAhead.x - localHead.x
        val dfz = localAhead.z - localHead.z

        val (pos, rot) = SpatialGameDockPose.compute(
            headPos = localHead,
            rawForwardX = dfx,
            rawForwardZ = dfz,
            fallbackYawDeg = hudFollowYawDeg,
            floorY = floorY,
        )
        hudHeadY = localHead.y
        hudFollowPos = pos
        hudFollowYawDeg = rot.yaw
        hudFollowInitialized = true
        onHudPoseUpdated?.invoke(pos, rot)
    }

    private fun clearDuelOrbsOnly() {
        for (orb in duelOrbVisuals.values) {
            orb.handle.release()
        }
        duelOrbVisuals.clear()
    }

    private fun clearDuelVisual() {
        stopDuelCharacterVoice()
        clearDuelOrbsOnly()
        duelStandee?.release()
        duelStandee = null
    }

    private fun stopDuelBgm() {
        val bgm = duelBgmPlayer
        duelBgmPlayer = null
        duelBgmTrackPath = ""
        if (bgm != null) {
            runCatching { if (bgm.isPlaying) bgm.stop() }
            runCatching { bgm.release() }
        }
    }

    private fun stopDuelStinger() {
        val st = duelStingerPlayer ?: return
        duelStingerPlayer = null
        runCatching { if (st.isPlaying) st.stop() }
        runCatching { st.release() }
    }

    private fun ensureDuelBgmPlaying(isBoss: Boolean, forceNext: Boolean = false) {
        if (!latestState.settings.enableSpatialChimes && !latestState.settings.enableSpatialSpeech) {
            stopDuelBgm()
            return
        }
        if (!forceNext && duelBgmPlayer != null && duelBgmTrackPath.isNotBlank()) {
            runCatching { if (duelBgmPlayer?.isPlaying == false) duelBgmPlayer?.start() }
            return
        }
        val prevPath = duelBgmTrackPath
        stopDuelBgm()
        val retroTracks = listOf(
            "retro_bgm/bgm_01_action_stage1.ogg",
            "retro_bgm/bgm_02_action_stage2.ogg",
            "retro_bgm/bgm_03_action_stage3.ogg",
            "retro_bgm/bgm_04_action_title.ogg",
            "retro_bgm/bgm_05_action_ending.ogg",
            "retro_bgm/bgm_06_nes_mercury.ogg",
            "retro_bgm/bgm_07_nes_venus.ogg",
            "retro_bgm/bgm_08_nes_mars.ogg",
            "retro_bgm/bgm_09_nes_boss.ogg",
            "retro_bgm/bgm_10_nes_map.ogg",
        )
        val candidates = retroTracks.filter { it != prevPath }.ifEmpty { retroTracks }
        val targetPath = candidates[kotlin.random.Random.nextInt(candidates.size)]
        val afd = runCatching { context.assets.openFd(targetPath) }.getOrNull() ?: return
        runCatching {
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_GAME)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.isLooping = false
            duelBgmCurrentVol = 0.30f
            mp.setVolume(duelBgmCurrentVol, duelBgmCurrentVol)
            mp.setOnCompletionListener { completed ->
                if (duelBgmPlayer === completed && active && !disposed) {
                    ensureDuelBgmPlaying(isBoss = isBoss, forceNext = true)
                }
            }
            mp.setOnErrorListener { failed, _, _ ->
                if (duelBgmPlayer === failed) {
                    stopDuelBgm()
                }
                true
            }
            mp.prepare()
            mp.start()
            duelBgmPlayer = mp
            duelBgmTrackPath = targetPath
        }.onFailure {
            runCatching { afd.close() }
        }
    }

    private fun playDuelStinger(assetPath: String) {
        if (!latestState.settings.enableSpatialChimes) return
        stopDuelStinger()
        val afd = runCatching { context.assets.openFd(assetPath) }.getOrNull() ?: return
        runCatching {
            val mp = MediaPlayer()
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.setVolume(0.55f, 0.55f)
            mp.setOnCompletionListener { player ->
                if (duelStingerPlayer === player) duelStingerPlayer = null
                runCatching { player.release() }
            }
            mp.setOnErrorListener { player, _, _ ->
                if (duelStingerPlayer === player) duelStingerPlayer = null
                runCatching { player.release() }
                true
            }
            mp.prepare()
            mp.start()
            duelStingerPlayer = mp
        }.onFailure {
            runCatching { afd.close() }
        }
    }

    private fun updateDuelBgmDucking(dt: Float) {
        val bgm = duelBgmPlayer ?: return
        val shouldDuck = duelMediaPlayer != null || duelSfxMediaPlayer != null || duelStingerPlayer != null
        val targetVol = if (shouldDuck) 0.10f else 0.30f
        val rate = if (shouldDuck) 12f else 3.5f
        duelBgmCurrentVol += (targetVol - duelBgmCurrentVol) * (dt * rate).coerceIn(0f, 1f)
        runCatching { bgm.setVolume(duelBgmCurrentVol, duelBgmCurrentVol) }
    }

    private fun stopDuelSfxVoice() {
        val sfx = duelSfxMediaPlayer ?: return
        duelSfxMediaPlayer = null
        runCatching { if (sfx.isPlaying) sfx.stop() }
        runCatching { sfx.release() }
    }

    private fun stopDuelLineVoice() {
        val mp = duelMediaPlayer ?: return
        duelMediaPlayer = null
        runCatching { if (mp.isPlaying) mp.stop() }
        runCatching { mp.release() }
    }

    private fun stopDuelCharacterVoice() {
        duelVoiceGeneration += 1L
        stopDuelSfxVoice()
        stopDuelLineVoice()
        stopDuelStinger()
        duelSubtitleText = ""
        duelSubtitleTimerSec = 0f
    }

    private fun resolveDuelVoicePaths(characterId: String, event: DuelVoiceEvent): List<String> {
        val cacheKey = "$characterId/${event.fileStem}"
        duelVoiceAssetCache[cacheKey]?.let { return it }
        val dir = "duel_voices/$characterId"
        val files = runCatching { context.assets.list(dir)?.toList().orEmpty() }.getOrDefault(emptyList())
        val prefix = "${event.fileStem}_"
        val exact = "${event.fileStem}.mp3"
        val matched = files
            .filter { name ->
                name == exact || (name.startsWith(prefix) && name.endsWith(".mp3"))
            }
            .sorted()
            .map { "$dir/$it" }
        duelVoiceAssetCache[cacheKey] = matched
        return matched
    }

    private fun pickDuelVoiceAssetPath(characterId: String, event: DuelVoiceEvent): String? {
        var candidates = resolveDuelVoicePaths(characterId, event)
        if (candidates.isEmpty()) {
            val fallback = when (event) {
                DuelVoiceEvent.ARMOR_BREAK, DuelVoiceEvent.HIT_DAMAGED -> DuelVoiceEvent.HIT
                DuelVoiceEvent.ATTACK_DAMAGED -> DuelVoiceEvent.ATTACK
                DuelVoiceEvent.SFX_HIT_DAMAGED -> DuelVoiceEvent.SFX_HIT
                DuelVoiceEvent.SFX_ATTACK_DAMAGED -> DuelVoiceEvent.SFX_ATTACK
                else -> null
            }
            if (fallback != null) {
                candidates = resolveDuelVoicePaths(characterId, fallback)
            }
        }
        if (candidates.isEmpty()) return null
        val historyKey = "$characterId/${event.fileStem}"
        val lastPlayed = duelLastVoiceVariantByKey[historyKey]
        val pool = if (candidates.size > 1 && lastPlayed != null) {
            candidates.filter { it != lastPlayed }.ifEmpty { candidates }
        } else {
            candidates
        }
        val chosen = pool[kotlin.random.Random.nextInt(pool.size)]
        duelLastVoiceVariantByKey[historyKey] = chosen
        return chosen
    }

    private fun playDuelCharacterVoice(characterId: String, event: DuelVoiceEvent) {
        if (!latestState.settings.enableSpatialSpeech && !latestState.settings.enableSpatialChimes) return
        val assetPath = pickDuelVoiceAssetPath(characterId, event) ?: return
        val afd = runCatching { context.assets.openFd(assetPath) }.getOrNull() ?: return
        stopDuelLineVoice()
        duelLastLineTimestampMs = System.currentTimeMillis()
        val sub = com.echoloci.spatial.game.DuelVoiceSubtitles.subtitleFor(assetPath)
        if (sub.isNotEmpty()) {
            duelSubtitleText = sub
            duelSubtitleTimerSec = 3.2f
            syncHud(force = true)
        }
        runCatching {
            val mp = MediaPlayer()
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.setOnCompletionListener { player ->
                if (duelMediaPlayer === player) duelMediaPlayer = null
                runCatching { player.release() }
            }
            mp.setOnErrorListener { player, _, _ ->
                if (duelMediaPlayer === player) duelMediaPlayer = null
                runCatching { player.release() }
                true
            }
            mp.prepare()
            mp.start()
            duelMediaPlayer = mp
        }.onFailure {
            runCatching { afd.close() }
        }
    }

    /**
     * Two-layer anime combat vocal playback:
     * 1) Always plays a snappy short vocal cry/shout ([sfxEvent]) immediately on a dedicated channel.
     * 2) Optionally chains a full character voice line ([followUpEvent]) right after the cry finishes
     *    when [forceFollowUp] is true or the line cooldown (>= 3.5s) has elapsed without overlapping an active line.
     */
    private fun playDuelVocalReaction(
        characterId: String,
        sfxEvent: DuelVoiceEvent,
        followUpEvent: DuelVoiceEvent? = null,
        forceFollowUp: Boolean = false,
    ) {
        if (!latestState.settings.enableSpatialSpeech && !latestState.settings.enableSpatialChimes) return
        val nowMs = System.currentTimeMillis()
        val linePlaying = duelMediaPlayer != null
        val shouldChainLine = followUpEvent != null && (
            forceFollowUp || (!linePlaying && (nowMs - duelLastLineTimestampMs) >= 3500L)
        )
        if (forceFollowUp) {
            stopDuelLineVoice()
        }
        val sfxPath = pickDuelVoiceAssetPath(characterId, sfxEvent)
        if (sfxPath == null) {
            if (shouldChainLine) {
                playDuelCharacterVoice(characterId, followUpEvent)
            }
            return
        }
        val afd = runCatching { context.assets.openFd(sfxPath) }.getOrNull()
        if (afd == null) {
            if (shouldChainLine) {
                playDuelCharacterVoice(characterId, followUpEvent)
            }
            return
        }
        stopDuelSfxVoice()
        val gen = duelVoiceGeneration
        runCatching {
            val sfx = MediaPlayer()
            sfx.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            sfx.setOnCompletionListener { player ->
                if (duelSfxMediaPlayer === player) duelSfxMediaPlayer = null
                runCatching { player.release() }
                if (shouldChainLine && !disposed && active && duelVoiceGeneration == gen) {
                    playDuelCharacterVoice(characterId, followUpEvent)
                }
            }
            sfx.setOnErrorListener { player, _, _ ->
                if (duelSfxMediaPlayer === player) duelSfxMediaPlayer = null
                runCatching { player.release() }
                true
            }
            sfx.prepare()
            sfx.start()
            duelSfxMediaPlayer = sfx
        }.onFailure {
            runCatching { afd.close() }
            if (shouldChainLine) {
                playDuelCharacterVoice(characterId, followUpEvent)
            }
        }
    }

    private fun startDuelRun(wordDeck: List<WordEntry>, diff: VoiceDefenseDifficulty) {
        clearDuelVisual()
        duelEngine.startNewGame(
            wordDeck = wordDeck,
            difficulty = diff,
            startStageIndex = latestState.selectedDuelStartStage,
        )
        duelPoseOverride = null
        duelPoseOverrideSec = 0f
        duelHitFlashSec = 0f
        duelKnockbackOffsetM = 0f
        duelPendingNextWaveSec = -1f
        duelPendingNextStageSec = -1f
        duelIntroElapsedSec = -1f
        duelIntroPostSpawnSec = 0f
        duelIntroOrbsSpawned = false
        duelArmorBreakPauseSec = 0f
        spawnCurrentDuelStandeeAndWave(playIntroVoice = true)
    }

    private fun spawnCurrentDuelStandeeAndWave(playIntroVoice: Boolean) {
        clearDuelVisual()
        val profile = duelEngine.currentCharacter
        duelStarlightArena?.setThemeColor(
            accentColor = VoiceDefenseVisualFactory.duelThemeColorForCharacter(profile.id, profile.isBoss),
            isBoss = profile.isBoss,
        )
        ensureDuelBgmPlaying(profile.isBoss)
        if (profile.isBoss && playIntroVoice) {
            playDuelStinger("duel_bgm/stinger_boss_intro.mp3")
        }
        val standee = VoiceDefenseVisualFactory.createDuelStandeeVisual(
            context = context,
            characterId = profile.id,
            isBoss = profile.isBoss,
        )
        if (standee != null && standee.rootEntity.valid && rootEntity.valid) {
            rootEntity.addChild(standee.rootEntity)
            duelStandee = standee
            standee.setDamaged(false)
            standee.updateOverheadHp(
                nameZh = profile.nameZh,
                hp = duelEngine.enemyHp,
                maxHp = duelEngine.enemyMaxHp,
                isBoss = profile.isBoss,
                isArmorBroken = duelEngine.isArmorBroken,
            )
            standee.rootEntity.components.get<TransformComponent>()?.apply {
                setPosition(laneWorldFloorPos(0f, DUEL_STANDEE_DIST_M, DUEL_PEDESTAL_HEIGHT_M))
                setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
            }
            spawnShockwaveRing(
                position = laneWorldFloorPos(0f, DUEL_STANDEE_DIST_M, DUEL_PEDESTAL_HEIGHT_M + 0.04f),
                color = if (profile.isBoss) COLOR_RED_ALERT else COLOR_GOLD_GLOW,
                maxScale = if (profile.isBoss) 4.2f else 2.8f,
            )
        } else {
            standee?.release()
        }

        duelEngine.enterIntroPhase()
        clearDuelOrbsOnly()
        duelArmorBreakPauseSec = 0f
        duelIntroElapsedSec = 0f
        duelIntroPostSpawnSec = 0f
        duelIntroOrbsSpawned = false
        if (playIntroVoice) {
            playDuelCharacterVoice(profile.id, DuelVoiceEvent.INTRO)
        }
        duelPoseOverride = DuelCharacterPose.TAUNT
        duelPoseOverrideSec = 1.60f
        duelStandee?.setPose(DuelCharacterPose.TAUNT)
        duelPhaseTag = "✨ 对手登场挑衅！"

        if (profile.isBoss || duelEngine.stageIndex % 2 == 0) {
            val duelPropPool = listOf(
                AlphabetPropKind.MEDKIT,
                AlphabetPropKind.HOURGLASS,
                AlphabetPropKind.EMP,
            )
            val chosen = duelPropPool[duelEngine.stageIndex % duelPropPool.size]
            spawnFieldProp(
                kind = chosen,
                lateralM = if (duelEngine.stageIndex % 2 == 0) 1.62f else -1.62f,
                distM = 2.40f,
            )
        } else {
            clearFieldProp()
        }

        val roleTitle = if (profile.isBoss) {
            "👑 第${duelEngine.stageIndex}战 Boss · ${profile.nameZh}（${profile.titleZh}）登场挑衅！"
        } else {
            "⚔️ 第${duelEngine.stageIndex}战 · ${profile.nameZh}（${profile.titleZh}）登场挑衅！"
        }
        syncHud(force = true, bannerOverride = roleTitle)
    }

    private fun duelOrbSlotCoordinates(totalCount: Int, slotIndex: Int): Pair<Float, Float> {
        val slots1 = listOf(
            0.00f to 1.96f,
        )
        val slots2 = listOf(
            -0.66f to 1.56f,
            0.66f to 1.56f,
        )
        val slots3 = listOf(
            -0.72f to 1.38f,
            0.00f to 1.96f,
            0.72f to 1.38f,
        )
        val slots4 = listOf(
            -0.76f to 1.08f,
            -0.62f to 1.68f,
            0.62f to 1.68f,
            0.76f to 1.08f,
        )
        val slots5 = listOf(
            -0.76f to 1.04f,
            -0.64f to 1.58f,
            0.00f to 1.94f,
            0.64f to 1.58f,
            0.76f to 1.04f,
        )
        val slots6 = listOf(
            -0.78f to 0.98f,
            -0.70f to 1.52f,
            -0.36f to 1.92f,
            0.36f to 1.92f,
            0.70f to 1.52f,
            0.78f to 0.98f,
        )
        val table = when {
            totalCount <= 1 -> slots1
            totalCount == 2 -> slots2
            totalCount == 3 -> slots3
            totalCount == 4 -> slots4
            totalCount == 5 -> slots5
            else -> slots6
        }
        return table[slotIndex.coerceIn(0, table.lastIndex)]
    }

    private fun spawnDuelWaveOrbVisuals(fanOutFromStandee: Boolean = false) {
        clearDuelOrbsOnly()
        if (!rootEntity.valid) return
        val total = duelEngine.orbs.size
        val standeeOrigin = laneWorldFloorPos(0f, DUEL_STANDEE_DIST_M, DUEL_PEDESTAL_HEIGHT_M + 1.06f)
        for (slot in duelEngine.orbs) {
            val (latM, heightM) = duelOrbSlotCoordinates(total, slot.slotIndex)
            val basePos = laneWorldFloorPos(latM, DUEL_ORB_RING_DIST_M, heightM)
            val orbHandle = VoiceDefenseVisualFactory.createDuelOrbVisual(
                orbId = slot.orbId,
                word = slot.wordEntry,
                hintRevealed = slot.hintRevealed,
                showEnglishCard = slot.showEnglishCard,
            )
            if (orbHandle.rootEntity.valid) {
                val initPos = if (fanOutFromStandee) standeeOrigin else basePos
                val initScale = if (fanOutFromStandee) 0.25f else 1f
                orbHandle.rootEntity.components.get<TransformComponent>()?.apply {
                    setPosition(initPos)
                    setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
                    setScaleVector(Vector3(initScale, initScale, initScale))
                }
                rootEntity.addChild(orbHandle.rootEntity)
                duelOrbVisuals[slot.orbId] = ActiveDuelOrbVisual(
                    orbId = slot.orbId,
                    slotIndex = slot.slotIndex,
                    handle = orbHandle,
                    animPhase = if (fanOutFromStandee) DuelOrbAnimPhase.INTRO_FAN_OUT else DuelOrbAnimPhase.ORBITING,
                    phaseTimerSec = 0f,
                    launchDelaySec = if (fanOutFromStandee) slot.slotIndex * 0.05f else 0f,
                    startPos = standeeOrigin,
                    baseOrbPos = basePos,
                )
            } else {
                orbHandle.release()
            }
        }
        syncAsrHotwords()
    }

    private fun handleDuelSpokenSpeech(rawText: String, targetScale: Float) {
        if (duelEngine.phase != VoiceDefensePhase.PLAYING || duelEngine.roundState != DuelRoundState.ACTIVE_WAVE) return
        if (activeCurseJob?.isActive == true) return
        val hiddenCurse = detectHiddenHarryPotterCurse(rawText)
        if (hiddenCurse != null) {
            armOrCastHiddenCurse(hiddenCurse)
            return
        }
        val (mouthPos, hmdFwd) = resolveMouthOriginAndForward()
        val match = duelEngine.tryMatchSpoken(rawText, targetScale)
        if (match != null) {
            // 1. Immediately shatter & destroy the floating 2D word card in mid-air
            val orbVisual = duelOrbVisuals.remove(match.orbId)
            val orbPos = orbVisual?.baseOrbPos ?: laneWorldFloorPos(0f, DUEL_ORB_RING_DIST_M, 1.45f)
            orbVisual?.handle?.release()
            duelEngine.markOrbStrikeReturning(match.orbId)
            spawnShockwaveRing(
                position = orbPos,
                color = if (match.isCrit) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW,
                maxScale = if (match.isCrit) 2.8f else 2.0f,
            )
            spawnParticleBurst(
                center = orbPos,
                count = if (match.isCrit) 20 else 14,
                palette = listOf(COLOR_GOLD_GLOW, COLOR_CYAN_GLOW, Color4(1f, 0.98f, 0.92f, 1f)),
                useShards = true,
                speedMin = 1.2f,
                speedMax = 3.4f,
                upwardBias = 1.0f,
                gravity = 3.6f,
                durationSec = 0.48f,
                baseScale = 0.95f,
            )

            // 2. Blast a HUGE 3D extruded English word directly from the player's mouth into the opponent
            val opponentChest = laneWorldFloorPos(
                lateralM = 0f,
                distM = DUEL_STANDEE_DIST_M + duelKnockbackOffsetM,
                heightAboveFloorM = DUEL_PEDESTAL_HEIGHT_M + 1.06f,
            )
            val giantWordScale = if (match.isCrit) {
                maxOf(targetScale * 1.55f, 2.45f)
            } else {
                maxOf(targetScale * 1.35f, 1.95f)
            }
            spawnWordBullet(
                text = match.wordEntry.word,
                startPos = mouthPos,
                targetPos = opponentChest,
                targetScale = giantWordScale,
                isCrit = match.isCrit,
                isHit = true,
                onImpact = {
                    if (!disposed && active && isDuelRun) {
                        applyDirectPlayerWordHitOpponent(match.orbId)
                    }
                },
            )
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseLaunch(match.isCrit)
            }
            syncAsrHotwords()
            val cleared = duelEngine.clearedOrbCount()
            val total = duelEngine.totalOrbCount()
            syncHud(
                force = true,
                bannerOverride = "${if (match.isCrit) "💥 巨型词咒暴击" else "⚡ 巨型词咒直击"}「${match.wordEntry.word}」($cleared/$total)",
            )
        } else {
            val cleaned = VoiceLoudnessMapper.cleanSenseVoiceText(rawText)
            if (cleaned.isBlank()) return
            val missTarget = Vector3(
                mouthPos.x + hmdFwd.x * 1.0f,
                mouthPos.y + hmdFwd.y * 1.0f,
                mouthPos.z + hmdFwd.z * 1.0f,
            )
            spawnWordBullet(
                text = cleaned.take(18),
                startPos = mouthPos,
                targetPos = missTarget,
                targetScale = targetScale,
                isCrit = false,
                isHit = false,
            )
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseMiss()
            }
            if (duelPoseOverride != DuelCharacterPose.HIT && duelEngine.roundState == DuelRoundState.ACTIVE_WAVE) {
                duelPoseOverride = DuelCharacterPose.TAUNT
                duelPoseOverrideSec = 0.85f
                duelStandee?.setPose(DuelCharacterPose.TAUNT)
                playDuelCharacterVoice(duelEngine.currentCharacter.id, DuelVoiceEvent.TAUNT)
            }
            syncHud(
                force = true,
                bannerOverride = "💨 喊出「$cleaned」未命中浮空词，请说对应英文",
            )
        }
    }

    private fun onBulletHitDuelOrb(orbId: Long, isCrit: Boolean) {
        val slot = duelEngine.markOrbStrikeReturning(orbId) ?: return
        val orbVisual = duelOrbVisuals[orbId] ?: return
        if (orbVisual.animPhase == DuelOrbAnimPhase.COUNTER_WAIT ||
            orbVisual.animPhase == DuelOrbAnimPhase.COUNTER_HOLD_TRANSFORM ||
            orbVisual.animPhase == DuelOrbAnimPhase.COUNTER_FLYING
        ) {
            return
        }
        orbVisual.handle.showEnglishOrb(slot.wordEntry, isPlayerStrike = true, isCrit = isCrit)
        orbVisual.animPhase = DuelOrbAnimPhase.HOLD_TRANSFORM
        orbVisual.phaseTimerSec = 0f
        orbVisual.startPos = orbVisual.baseOrbPos
        orbVisual.targetPos = laneWorldFloorPos(
            lateralM = 0f,
            distM = DUEL_STANDEE_DIST_M + duelKnockbackOffsetM,
            heightAboveFloorM = DUEL_PEDESTAL_HEIGHT_M + 1.06f,
        )
        spawnShockwaveRing(
            position = orbVisual.baseOrbPos,
            color = if (isCrit) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW,
            maxScale = if (isCrit) 2.6f else 1.8f,
        )
    }

    private fun onTransformedOrbHitOpponent(orbVisual: ActiveDuelOrbVisual) {
        orbVisual.handle.release()
        duelOrbVisuals.remove(orbVisual.orbId)
        applyDirectPlayerWordHitOpponent(orbVisual.orbId)
    }

    private fun applyDirectPlayerWordHitOpponent(orbId: Long) {
        val impact = duelEngine.applyTransformedOrbImpact(orbId) ?: return
        val profile = duelEngine.currentCharacter
        val hitCenter = laneWorldFloorPos(0f, DUEL_STANDEE_DIST_M, DUEL_PEDESTAL_HEIGHT_M + 1.06f)

        duelHitFlashSec = 0.24f
        duelKnockbackOffsetM = if (impact.isCrit || impact.allClearTriggered) 0.34f else 0.20f
        spawnShockwaveRing(
            position = hitCenter,
            color = if (impact.isCrit || impact.allClearTriggered) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW,
            maxScale = if (impact.allClearTriggered) 4.4f else if (impact.isCrit) 3.4f else 2.2f,
        )
        spawnParticleBurst(
            center = hitCenter,
            count = if (impact.isCrit || impact.allClearTriggered) 18 else 10,
            palette = listOf(COLOR_GOLD_GLOW, COLOR_CYAN_GLOW),
            useShards = true,
            speedMin = 1.4f,
            speedMax = 3.8f,
            upwardBias = 1.6f,
            gravity = 4.2f,
            durationSec = 0.55f,
            baseScale = if (impact.isCrit) 1.15f else 0.85f,
        )
        spawnFloatingPopup(
            text = if (impact.allClearTriggered) "ALL CLEAR -${impact.damageApplied}!" else "-${impact.damageApplied} HP",
            startPos = Vector3(hitCenter.x, hitCenter.y + 0.45f, hitCenter.z),
            isCrit = impact.isCrit || impact.allClearTriggered,
        )

        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playDefenseHit(impact.isCrit || impact.enemyDefeated, duelStandee?.rootEntity, duelEngine.combo)
        }

        val diff = duelEngine.difficulty
        if (duelEngine.score > runInitialBestScore) {
            brokeRecordThisRun = true
        }
        store.recordVoiceDefenseBest(diff, duelEngine.score, duelEngine.stageIndex)

        if (impact.enemyDefeated) {
            duelPendingNextWaveSec = -1f
            duelPendingDefeatSettlementSec = -1f
            duelPendingNextStageSec = 1.85f
            duelPoseOverride = DuelCharacterPose.DEFEAT
            duelPoseOverrideSec = 2.5f
            duelStandee?.setPose(DuelCharacterPose.DEFEAT)
            playDuelVocalReaction(
                characterId = profile.id,
                sfxEvent = DuelVoiceEvent.SFX_HIT_DAMAGED,
                followUpEvent = DuelVoiceEvent.DEFEAT,
                forceFollowUp = true,
            )
            duelPhaseTag = "🏆 K.O.！战败退场"
            clearDuelOrbsOnly()
            showSaoBanner(
                headline = "K.O.!",
                subtitle = "WINNER · PICO",
                accentColorInt = 0xFFF3CE74.toInt(),
                isNumeral = false,
                initialScale = 1.04f,
            )
            spawnFireworkBurst(center = laneWorldFloorPos(0f, 3.3f, 2.2f), goldOnly = !profile.isBoss)
            if (latestState.settings.enableSpatialChimes) {
                playDuelStinger("duel_bgm/stinger_ko_victory.mp3")
            }
            syncHud(
                force = true,
                bannerOverride = "🏆 K.O.！词咒「${impact.wordEntry.word}」彻底击溃了 ${profile.nameZh}！",
            )
            return
        }

        if (impact.armorBreakTriggered) {
            duelStandee?.setDamaged(true)
            duelArmorBreakPauseSec = 0.85f
            duelPoseOverride = DuelCharacterPose.HIT
            duelPoseOverrideSec = 0.85f
            duelStandee?.setPose(DuelCharacterPose.HIT)
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDuelArmorBreak(duelStandee?.rootEntity)
            }
            playDuelVocalReaction(
                characterId = profile.id,
                sfxEvent = DuelVoiceEvent.SFX_HIT_DAMAGED,
                followUpEvent = DuelVoiceEvent.ARMOR_BREAK,
                forceFollowUp = true,
            )
            spawnShockwaveRing(position = hitCenter, color = COLOR_NEON_PINK, maxScale = 4.6f)
            spawnShockwaveRing(
                position = Vector3(hitCenter.x, hitCenter.y + 0.08f, hitCenter.z),
                color = COLOR_GOLD_GLOW,
                maxScale = 3.8f,
            )
            spawnParticleBurst(
                center = hitCenter,
                count = 24,
                palette = listOf(COLOR_NEON_PINK, COLOR_GOLD_GLOW, Color4(1f, 0.94f, 0.98f, 1f)),
                useShards = true,
                speedMin = 1.8f,
                speedMax = 4.5f,
                upwardBias = 1.9f,
                gravity = 3.8f,
                durationSec = 0.72f,
                baseScale = 1.25f,
            )
            spawnFloatingPopup(
                text = "ARMOR BREAK!!",
                startPos = Vector3(hitCenter.x, hitCenter.y + 0.72f, hitCenter.z),
                isCrit = true,
            )
            if (impact.allClearTriggered) {
                duelPendingNextWaveSec = 1.15f
                duelPhaseTag = "💥 破防战损 + 全清！"
                syncHud(
                    force = true,
                    bannerOverride = "💥 护甲击破！${profile.nameZh} 进入战损形态 + 全清重击！",
                )
            } else {
                duelPhaseTag = "💥 护甲击破！战损形态"
                syncHud(
                    force = true,
                    bannerOverride = "💥 护甲击破！${profile.nameZh} 进入战损形态，还剩 ${duelEngine.enemyHp}/${duelEngine.enemyMaxHp}",
                )
            }
            return
        }

        duelPoseOverride = DuelCharacterPose.HIT
        duelPoseOverrideSec = 0.55f
        duelStandee?.setPose(DuelCharacterPose.HIT)
        val isDamagedHit = duelEngine.isArmorBroken
        playDuelVocalReaction(
            characterId = profile.id,
            sfxEvent = if (isDamagedHit) DuelVoiceEvent.SFX_HIT_DAMAGED else DuelVoiceEvent.SFX_HIT,
            followUpEvent = if (isDamagedHit) DuelVoiceEvent.HIT_DAMAGED else DuelVoiceEvent.HIT,
            forceFollowUp = impact.isCrit || impact.allClearTriggered || (duelEngine.combo > 0 && duelEngine.combo % 3 == 0),
        )

        if (impact.allClearTriggered) {
            duelPendingNextWaveSec = 0.72f
            duelPhaseTag = "🌟 全清追击！"
            syncHud(
                force = true,
                bannerOverride = "🌟 完美全清！额外重击 -${DuelOrbEngine.ALL_CLEAR_BONUS_DAMAGE} HP · 即将召唤下一波词阵",
            )
        } else {
            syncHud(
                force = true,
                bannerOverride = "💥 「${impact.wordEntry.word}」反噬命中 -${impact.damageApplied} HP！${profile.nameZh} 还剩 ${duelEngine.enemyHp}/${duelEngine.enemyMaxHp}",
            )
        }
    }

    private fun onEnemyCounterReachedPlayer(orbVisual: ActiveDuelOrbVisual) {
        orbVisual.handle.release()
        duelOrbVisuals.remove(orbVisual.orbId)

        val hitPos = laneWorldFloorPos(0f, 0.95f, 1.15f)
        spawnShockwaveRing(position = hitPos, color = COLOR_RED_ALERT, maxScale = 2.6f)
        spawnParticleBurst(
            center = hitPos,
            count = 10,
            palette = listOf(COLOR_RED_ALERT, COLOR_GOLD_GLOW),
            useShards = true,
            speedMin = 1.0f,
            speedMax = 2.4f,
            upwardBias = 0.8f,
            gravity = 3.2f,
            durationSec = 0.42f,
            baseScale = 0.85f,
        )
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playDefenseDamageHit()
        }

        val res = duelEngine.applyEnemyCounterHit(orbVisual.orbId) ?: return
        store.ensureWordInVocab(res.wordEntry.id)
        val profile = duelEngine.currentCharacter

        if (res.isGameOver) {
            clearDuelOrbsOnly()
            clearFieldProp()
            duelPendingNextWaveSec = -1f
            duelPendingNextStageSec = -1f
            duelPendingDefeatSettlementSec = 1.15f
            // Hold briefly in PLAYING while the 2D SAO "DEFEAT" banner plays before popping settlement
            duelEngine.holdPlayingForEndBanner()
            duelPoseOverride = DuelCharacterPose.TAUNT
            duelPoseOverrideSec = 999f
            duelStandee?.setPose(DuelCharacterPose.TAUNT)
            showSaoBanner(
                headline = "DEFEAT",
                subtitle = "PICO WAS DEFEATED",
                accentColorInt = 0xFFFB7185.toInt(),
                isNumeral = false,
                initialScale = 1.02f,
            )
            playDuelCharacterVoice(profile.id, DuelVoiceEvent.VICTORY)
            duelPhaseTag = "💔 战败结算"
            stopDuelBgm()
            if (latestState.settings.enableSpatialChimes) {
                playDuelStinger("duel_bgm/stinger_defeat.mp3")
            }
            syncHud(
                force = true,
                bannerOverride = "💔 不敌 ${profile.nameZh}！共击败 ${duelEngine.defeatedCount} 位对手 · 漏词已收进生词本",
            )
            return
        }

        val rawCounterZh = firstChineseMeaning(res.wordEntry.meaningZh).trim()
        val cleanCounterZh = stripChinesePosPrefix(rawCounterZh).ifEmpty { rawCounterZh }
        if (res.allCountersResolved) {
            duelPoseOverride = DuelCharacterPose.TAUNT
            duelPoseOverrideSec = 1.10f
            duelStandee?.setPose(DuelCharacterPose.TAUNT)
            playDuelCharacterVoice(profile.id, DuelVoiceEvent.TAUNT)
            duelPendingNextWaveSec = 1.15f
            duelPhaseTag = "😏 对手嘲讽中..."
            syncHud(
                force = true,
                bannerOverride = "💢 被「${res.wordEntry.word} ($cleanCounterZh)」击中！${profile.nameZh} 得意嘲讽中",
            )
        } else {
            syncHud(
                force = true,
                bannerOverride = "🔥 漏词反攻：「${res.wordEntry.word}」= $cleanCounterZh (-${DuelOrbEngine.ENEMY_COUNTER_DAMAGE} HP)",
            )
        }
    }

    private fun stepDuelSimulation(dt: Float, elapsedSec: Float) {
        duelStarlightArena?.animate(elapsedSec)
        updateDuelBgmDucking(dt)
        if (duelSubtitleTimerSec > 0f) {
            duelSubtitleTimerSec = (duelSubtitleTimerSec - dt).coerceAtLeast(0f)
            if (duelSubtitleTimerSec <= 0f && duelSubtitleText.isNotEmpty()) {
                duelSubtitleText = ""
                syncHud(force = true)
            }
        }
        if (duelEngine.phase != VoiceDefensePhase.PLAYING) return
        stepActiveFieldProp(elapsedSec)

        if (duelKnockbackOffsetM > 0f) {
            duelKnockbackOffsetM = (duelKnockbackOffsetM * kotlin.math.exp(-6.5f * dt)).coerceAtLeast(0f)
        }
        if (duelHitFlashSec > 0f) {
            duelHitFlashSec = (duelHitFlashSec - dt).coerceAtLeast(0f)
        }
        if (duelPoseOverrideSec > 0f) {
            duelPoseOverrideSec = (duelPoseOverrideSec - dt).coerceAtLeast(0f)
            if (duelPoseOverrideSec <= 0f) {
                duelPoseOverride = null
            }
        }

        // Intro presentation flow: TAUNT (0..0.90s) -> ATTACK fan-out orbs (0.90..1.65s) -> IDLE active combat
        // Arena rotation now uses PICO OS native pinch-drag gesture (handleArenaRotateDrag)
        if (duelIntroElapsedSec >= 0f) {
            duelIntroElapsedSec += dt
            val profile = duelEngine.currentCharacter
            val introVoicePlaying = runCatching { duelMediaPlayer?.isPlaying == true }.getOrDefault(false)
            val introFinished = (duelIntroElapsedSec >= 0.90f && !introVoicePlaying) || duelIntroElapsedSec >= 7.0f
            if (!duelIntroOrbsSpawned && introFinished) {
                duelIntroOrbsSpawned = true
                duelIntroPostSpawnSec = 0f
                duelPoseOverride = DuelCharacterPose.ATTACK
                duelPoseOverrideSec = 0.75f
                duelStandee?.setPose(DuelCharacterPose.ATTACK)
                playDuelVocalReaction(
                    characterId = profile.id,
                    sfxEvent = if (duelEngine.isArmorBroken) DuelVoiceEvent.SFX_ATTACK_DAMAGED else DuelVoiceEvent.SFX_ATTACK,
                    followUpEvent = null,
                    forceFollowUp = false,
                )
                spawnDuelWaveOrbVisuals(fanOutFromStandee = true)
                duelPhaseTag = "⚡ 召唤浮空词咒！"
                syncHud(
                    force = true,
                    bannerOverride = "⚡ ${profile.nameZh} 召唤了 ${duelEngine.orbs.size} 个词咒！准备策反！",
                )
            }
            if (duelIntroOrbsSpawned) {
                duelIntroPostSpawnSec += dt
                if (duelIntroPostSpawnSec >= 0.75f) {
                    duelIntroElapsedSec = -1f
                    duelIntroPostSpawnSec = 0f
                    duelPoseOverride = null
                    duelPoseOverrideSec = 0f
                    duelEngine.finishIntroPhase()
                    duelStandee?.setPose(DuelCharacterPose.IDLE)
                    duelPhaseTag = "⚡ 不限顺序念出英文策反！"
                    syncAsrHotwords()
                    syncHud(
                        force = true,
                        bannerOverride = "🔥 战斗开始！不限顺序大声说出对应英文策反！",
                    )
                }
            }
        }

        if (duelArmorBreakPauseSec > 0f) {
            duelArmorBreakPauseSec = (duelArmorBreakPauseSec - dt).coerceAtLeast(0f)
        }

        // Show Victory settlement cleanly after the 1.85s 2D SAO K.O.! banner + fireworks
        if (duelPendingNextStageSec > 0f) {
            duelPendingNextStageSec -= dt
            if (duelPendingNextStageSec <= 0f) {
                duelPendingNextStageSec = -1f
                clearSaoBanner()
                stopDuelBgm()
                duelEngine.finishToSettlement()
                syncHud(force = true)
                return
            }
        }

        // Show Defeat settlement cleanly after the 1.15s 2D SAO DEFEAT banner
        if (duelPendingDefeatSettlementSec > 0f) {
            duelPendingDefeatSettlementSec -= dt
            if (duelPendingDefeatSettlementSec <= 0f) {
                duelPendingDefeatSettlementSec = -1f
                clearSaoBanner()
                duelEngine.finishToSettlement()
                syncHud(force = true)
                return
            }
            return
        }

        // Advance next wave after ALL_CLEAR or TAUNT showcase
        if (duelPendingNextWaveSec > 0f && duelEngine.roundState != DuelRoundState.OPPONENT_DEFEATED) {
            duelPendingNextWaveSec -= dt
            if (duelPendingNextWaveSec <= 0f) {
                duelPendingNextWaveSec = -1f
                duelEngine.spawnNextWave()
                spawnDuelWaveOrbVisuals(fanOutFromStandee = true)
                val profile = duelEngine.currentCharacter
                duelPoseOverride = DuelCharacterPose.ATTACK
                duelPoseOverrideSec = 0.75f
                duelStandee?.setPose(DuelCharacterPose.ATTACK)
                val isDamagedWave = duelEngine.isArmorBroken
                playDuelVocalReaction(
                    characterId = profile.id,
                    sfxEvent = if (isDamagedWave) DuelVoiceEvent.SFX_ATTACK_DAMAGED else DuelVoiceEvent.SFX_ATTACK,
                    followUpEvent = if (isDamagedWave) DuelVoiceEvent.ATTACK_DAMAGED else DuelVoiceEvent.ATTACK,
                    forceFollowUp = false,
                )
                duelPhaseTag = "⚡ 不限顺序念出英文策反！"
                syncHud(
                    force = true,
                    bannerOverride = "⚔️ ${profile.nameZh} 再次召唤 ${duelEngine.orbs.size} 个中文词！",
                )
            }
        }

        // Step active turn timer & check auto-hint / counter-attack trigger (paused during armor break showcase)
        val timerStep = if (duelArmorBreakPauseSec <= 0f) {
            duelEngine.stepTimer(dt)
        } else {
            DuelOrbEngine.TimerStepResult()
        }
        for (orbId in timerStep.autoHintRevealedOrbIds) {
            val slot = duelEngine.orbs.firstOrNull { it.orbId == orbId } ?: continue
            duelOrbVisuals[orbId]?.handle?.showChineseOrb(slot.wordEntry, hintRevealed = true)
        }
        if (timerStep.counterOrbIds.isNotEmpty()) {
            val profile = duelEngine.currentCharacter
            duelPoseOverride = DuelCharacterPose.ATTACK
            duelPoseOverrideSec = 0.95f
            duelStandee?.setPose(DuelCharacterPose.ATTACK)
            // Keep opponent silent during counter-attack so the incoming 3D word's English pronunciation is 100% clear
            stopDuelLineVoice()
            stopDuelSfxVoice()
            duelPhaseTag = "🔥 漏词反攻！看清正确英文"

            val playerFaceTarget = laneWorldFloorPos(
                lateralM = 0f,
                distM = 0.62f,
                heightAboveFloorM = (hudHeadY - floorY - 0.14f).coerceIn(0.88f, 1.48f),
            )
            timerStep.counterOrbIds.forEachIndexed { idx, orbId ->
                val orbVis = duelOrbVisuals[orbId] ?: return@forEachIndexed
                orbVis.animPhase = DuelOrbAnimPhase.COUNTER_WAIT
                orbVis.launchDelaySec = idx * 1.40f
                orbVis.phaseTimerSec = 0f
                orbVis.startPos = orbVis.baseOrbPos
                orbVis.targetPos = playerFaceTarget
            }
            syncAsrHotwords()
            syncHud(
                force = true,
                bannerOverride = "⏰ 进度条结束！剩余 ${timerStep.counterOrbIds.size} 个词化作红色英文反攻过来！",
            )
        }

        // Animate all active orbs
        val standeeChest = laneWorldFloorPos(
            lateralM = 0f,
            distM = DUEL_STANDEE_DIST_M + duelKnockbackOffsetM,
            heightAboveFloorM = DUEL_PEDESTAL_HEIGHT_M + 1.06f,
        )
        val orbSnapshot = duelOrbVisuals.values.toList()
        for (orb in orbSnapshot) {
            if (!orb.handle.rootEntity.valid) {
                orb.handle.release()
                duelOrbVisuals.remove(orb.orbId)
                continue
            }
            when (orb.animPhase) {
                DuelOrbAnimPhase.INTRO_FAN_OUT -> {
                    if (orb.launchDelaySec > 0f) {
                        orb.launchDelaySec -= dt
                    } else {
                        orb.phaseTimerSec += dt
                        val u = (orb.phaseTimerSec / 0.55f).coerceIn(0f, 1f)
                        val eased = 1f - (1f - u) * (1f - u)
                        val px = orb.startPos.x + (orb.baseOrbPos.x - orb.startPos.x) * eased
                        val py = orb.startPos.y + (orb.baseOrbPos.y - orb.startPos.y) * eased + sin(u * PI).toFloat() * 0.10f
                        val pz = orb.startPos.z + (orb.baseOrbPos.z - orb.startPos.z) * eased
                        val sc = 0.25f + 0.75f * eased
                        orb.handle.rootEntity.components.get<TransformComponent>()?.apply {
                            setPosition(Vector3(px, py, pz))
                            setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
                            setScaleVector(Vector3(sc, sc, sc))
                        }
                        if (u >= 1f) {
                            orb.animPhase = DuelOrbAnimPhase.ORBITING
                            orb.phaseTimerSec = 0f
                        }
                    }
                }
                DuelOrbAnimPhase.ORBITING, DuelOrbAnimPhase.INCOMING_SHOT -> {
                    val bob = 0.045f * sin(elapsedSec * 2.2f + orb.slotIndex * 1.15f)
                    orb.handle.rootEntity.components.get<TransformComponent>()?.apply {
                        setPosition(Vector3(orb.baseOrbPos.x, orb.baseOrbPos.y + bob, orb.baseOrbPos.z))
                        setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
                        setScaleVector(Vector3(1f, 1f, 1f))
                    }
                }
                DuelOrbAnimPhase.HOLD_TRANSFORM -> {
                    orb.phaseTimerSec += dt
                    val pop = 1.24f - 0.10f * (orb.phaseTimerSec / 0.65f).coerceIn(0f, 1f)
                    orb.handle.rootEntity.components.get<TransformComponent>()?.apply {
                        setPosition(orb.baseOrbPos)
                        setScaleVector(Vector3(pop, pop, pop))
                    }
                    if (orb.phaseTimerSec >= 0.65f) {
                        orb.animPhase = DuelOrbAnimPhase.FLY_TO_OPPONENT
                        orb.phaseTimerSec = 0f
                    }
                }
                DuelOrbAnimPhase.FLY_TO_OPPONENT -> {
                    orb.phaseTimerSec += dt
                    val u = (orb.phaseTimerSec / 0.26f).coerceIn(0f, 1f)
                    val eased = u * u
                    val px = orb.startPos.x + (standeeChest.x - orb.startPos.x) * eased
                    val py = orb.startPos.y + (standeeChest.y - orb.startPos.y) * eased
                    val pz = orb.startPos.z + (standeeChest.z - orb.startPos.z) * eased
                    val sc = 1.14f - 0.18f * u
                    orb.handle.rootEntity.components.get<TransformComponent>()?.apply {
                        setPosition(Vector3(px, py, pz))
                        setScaleVector(Vector3(sc, sc, sc))
                    }
                    if (u >= 1f) {
                        onTransformedOrbHitOpponent(orb)
                    }
                }
                DuelOrbAnimPhase.COUNTER_WAIT -> {
                    orb.launchDelaySec -= dt
                    if (orb.launchDelaySec <= 0f) {
                        val slot = duelEngine.orbs.firstOrNull { it.orbId == orb.orbId }
                        if (slot != null) {
                            // Shatter 2D card into a huge glowing 3D English word that hurtles at the player
                            orb.handle.transformTo3DAttackWord(textFactory, slot.wordEntry)
                            spawnParticleBurst(
                                center = orb.baseOrbPos,
                                count = 14,
                                palette = listOf(COLOR_RED_ALERT, COLOR_GOLD_GLOW),
                                useShards = true,
                                speedMin = 1.0f,
                                speedMax = 2.6f,
                                upwardBias = 0.8f,
                                gravity = 3.4f,
                                durationSec = 0.42f,
                                baseScale = 0.85f,
                            )
                            if (latestState.settings.enableSpatialSpeech || latestState.settings.enableSpatialChimes) {
                                store.audioEngine.speakObjectWordQuick(
                                    text = slot.wordEntry.word,
                                    language = slot.wordEntry.language,
                                    reading = slot.wordEntry.reading,
                                    boostVolume = true,
                                )
                            }
                            val rawZh = firstChineseMeaning(slot.wordEntry.meaningZh).trim()
                            val cleanZh = stripChinesePosPrefix(rawZh).ifEmpty { rawZh }
                            val readingNote = slot.wordEntry.reading.trim()
                                .ifEmpty { slot.wordEntry.romajiOrSyllables.trim() }
                                .takeIf { it.isNotEmpty() }
                                ?.let { " $it" }
                                .orEmpty()
                            syncHud(
                                force = true,
                                bannerOverride = "🔊 反攻词「${slot.wordEntry.word}」$readingNote = $cleanZh",
                            )
                        }
                        orb.animPhase = DuelOrbAnimPhase.COUNTER_HOLD_TRANSFORM
                        orb.phaseTimerSec = 0f
                        spawnShockwaveRing(position = orb.baseOrbPos, color = COLOR_RED_ALERT, maxScale = 2.4f)
                    }
                }
                DuelOrbAnimPhase.COUNTER_HOLD_TRANSFORM -> {
                    orb.phaseTimerSec += dt
                    val pop = 1.26f - 0.10f * (orb.phaseTimerSec / 0.85f).coerceIn(0f, 1f)
                    orb.handle.rootEntity.components.get<TransformComponent>()?.apply {
                        setPosition(orb.baseOrbPos)
                        setScaleVector(Vector3(pop, pop, pop))
                    }
                    if (orb.phaseTimerSec >= 0.85f) {
                        orb.animPhase = DuelOrbAnimPhase.COUNTER_FLYING
                        orb.phaseTimerSec = 0f
                        if (latestState.settings.enableSpatialChimes) {
                            store.audioEngine.playDefenseLaunch(false)
                        }
                    }
                }
                DuelOrbAnimPhase.COUNTER_FLYING -> {
                    orb.phaseTimerSec += dt
                    val u = (orb.phaseTimerSec / 0.65f).coerceIn(0f, 1f)
                    val px = orb.startPos.x + (orb.targetPos.x - orb.startPos.x) * u
                    val py = orb.startPos.y + (orb.targetPos.y - orb.startPos.y) * u + sin(u * PI).toFloat() * 0.16f
                    val pz = orb.startPos.z + (orb.targetPos.z - orb.startPos.z) * u
                    val sc = 1.0f + 0.34f * u
                    orb.handle.rootEntity.components.get<TransformComponent>()?.apply {
                        setPosition(Vector3(px, py, pz))
                        setScaleVector(Vector3(sc, sc, sc))
                    }
                    if (u >= 1f) {
                        onEnemyCounterReachedPlayer(orb)
                    }
                }
            }
        }

        // Update 1.72m standee pose, breathing, attack lean, and hit shake
        val standee = duelStandee
        if (standee != null && standee.rootEntity.valid) {
            val targetPose = when {
                duelEngine.roundState == DuelRoundState.OPPONENT_DEFEATED -> DuelCharacterPose.DEFEAT
                duelPoseOverride != null && duelPoseOverrideSec > 0f -> duelPoseOverride!!
                else -> DuelCharacterPose.IDLE
            }
            standee.setDamaged(duelEngine.isArmorBroken)
            standee.setPose(targetPose)
            val hudProfile = duelEngine.currentCharacter
            standee.updateOverheadHp(
                nameZh = hudProfile.nameZh,
                hp = duelEngine.enemyHp,
                maxHp = duelEngine.enemyMaxHp,
                isBoss = hudProfile.isBoss,
                isArmorBroken = duelEngine.isArmorBroken,
            )
            standee.setTint(
                if (duelHitFlashSec > 0f) Color4(1.0f, 0.58f, 0.58f, 1.0f) else Color4.WHITE
            )
            val shakeX = if (duelHitFlashSec > 0f) sin(elapsedSec * 52f) * 0.048f else 0f
            val leanDist = when (targetPose) {
                DuelCharacterPose.ATTACK -> -0.14f
                DuelCharacterPose.DEFEAT -> 0.18f
                else -> 0f
            }
            val breathScale = 1.0f + 0.012f * sin(elapsedSec * 2.0f)
            val hitScaleBump = if (duelHitFlashSec > 0f) 1.04f else 1.0f
            val introPop = if (duelIntroElapsedSec in 0f..0.30f) {
                0.55f + 0.45f * (duelIntroElapsedSec / 0.30f)
            } else {
                1.0f
            }
            val s = breathScale * hitScaleBump * introPop
            standee.rootEntity.components.get<TransformComponent>()?.apply {
                setPosition(
                    laneWorldFloorPos(
                        lateralM = shakeX,
                        distM = DUEL_STANDEE_DIST_M + duelKnockbackOffsetM + leanDist,
                        heightAboveFloorM = DUEL_PEDESTAL_HEIGHT_M,
                    )
                )
                setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
                setScaleVector(Vector3(s, s, s))
            }
        }
    }

    private fun mageProfileForLane(lane: DefenseLane): DuelCharacterProfile {
        defenseMageLineup[lane]?.let { return it }
        val fallback = VoiceDefenseEngine.pickRandomDefenseMageLineup(lastDefenseCenterMageId)
        defenseMageLineup = fallback
        return fallback[lane] ?: DuelCharacterRoster.characters.first()
    }

    private fun mageCharacterIdForLane(lane: DefenseLane): String = mageProfileForLane(lane).id

    private fun mageDisplayNameForLane(lane: DefenseLane): String = "✨ ${mageProfileForLane(lane).nameZh}"

    private fun triggerDefenseMageReaction(
        lane: DefenseLane,
        sfxEvent: DuelVoiceEvent?,
        followUpEvent: DuelVoiceEvent?,
        fallbackLines: List<String>,
        forceFollowUp: Boolean = false,
    ) {
        // Defense mages stay silent (no spoken voice lines or dialogue subtitles) to avoid audio clutter.
        if (defenseMageSubtitleText.isNotEmpty() || defenseMageSubtitleSpeaker.isNotEmpty()) {
            defenseMageSubtitleSpeaker = ""
            defenseMageSubtitleText = ""
            defenseMageSubtitleTimerSec = 0f
        }
    }

    private fun triggerDefenseMageIntro(lane: DefenseLane) {
        val mage = defenseMages[lane]
        mage?.triggerIntro()
        val magePos = laneWorldFloorPos(lane.lateralOffsetM, engine.mageFrontlineDistM, 0.35f)
        spawnShockwaveRing(position = magePos, color = COLOR_GOLD_GLOW, maxScale = 3.6f)
        spawnParticleBurst(
            center = magePos,
            count = 14,
            palette = listOf(COLOR_GOLD_GLOW, COLOR_CYAN_GLOW),
            useShards = false,
            speedMin = 0.8f,
            speedMax = 2.2f,
            upwardBias = 2.6f,
            gravity = 2.2f,
            durationSec = 0.72f,
            baseScale = 0.85f,
        )
        val introLines = when (lane) {
            DefenseLane.CENTER -> listOf("星辉魔阵展开！准备好迎接我的字母使魔了吗？")
            DefenseLane.LEFT -> listOf("左道冰星结界就绪，双路召唤你可跟得上？")
            DefenseLane.RIGHT -> listOf("三位魔法师齐聚——尝尝星海使魔的齐射吧！")
        }
        triggerDefenseMageReaction(
            lane = lane,
            sfxEvent = null,
            followUpEvent = DuelVoiceEvent.INTRO,
            fallbackLines = introLines,
            forceFollowUp = true,
        )
    }

    private fun ensureDefenseMagesSynced(dt: Float, elapsedSec: Float) {
        if (isDuelRun || !rootEntity.valid) return
        if (engine.phase != VoiceDefensePhase.PLAYING && engine.phase != VoiceDefensePhase.GAME_OVER) return
        val desiredLanes = engine.activeMageLanes
        for (lane in desiredLanes) {
            var handle = defenseMages[lane]
            if (handle == null) {
                handle = VoiceDefenseVisualFactory.createDefenseMageVisual(
                    context = context,
                    lane = lane,
                    characterId = mageCharacterIdForLane(lane),
                    displayNameZh = mageDisplayNameForLane(lane),
                )
                if (handle.rootEntity.valid) {
                    rootEntity.addChild(handle.rootEntity)
                    defenseMages[lane] = handle
                } else {
                    handle.release()
                    continue
                }
            }
            if (handle.rootEntity.valid) {
                val pos = laneWorldFloorPos(lane.lateralOffsetM, engine.mageFrontlineDistM, 0f)
                handle.rootEntity.components.get<TransformComponent>()?.apply {
                    setPosition(pos)
                    setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
                }
                handle.update(dt, elapsedSec)
            }
        }
    }

    private fun stepDefenseSimulation(dt: Float, elapsedSec: Float) {
        if (isDuelRun) {
            stepDuelSimulation(dt, elapsedSec)
            return
        }
        if (defenseSlowMoSec > 0f) defenseSlowMoSec = (defenseSlowMoSec - dt).coerceAtLeast(0f)
        if (defenseStunSec > 0f) defenseStunSec = (defenseStunSec - dt).coerceAtLeast(0f)
        if (defenseMageSubtitleTimerSec > 0f) {
            defenseMageSubtitleTimerSec = (defenseMageSubtitleTimerSec - dt).coerceAtLeast(0f)
            if (defenseMageSubtitleTimerSec <= 0f && defenseMageSubtitleText.isNotEmpty()) {
                defenseMageSubtitleText = ""
                defenseMageSubtitleSpeaker = ""
                syncHud(force = true)
            }
        }
        if (engine.phase == VoiceDefensePhase.PLAYING) {
            defenseIdleTauntCooldownSec -= dt
            if (defenseIdleTauntCooldownSec <= 0f) {
                defenseIdleTauntCooldownSec = 12.5f + Random.nextFloat() * 4.5f
                val activeLanes = engine.activeMageLanes
                if (activeLanes.isNotEmpty()) {
                    val tauntLane = activeLanes[Random.nextInt(activeLanes.size)]
                    defenseMages[tauntLane]?.triggerTaunt(1.25f)
                    triggerDefenseMageReaction(
                        lane = tauntLane,
                        sfxEvent = null,
                        followUpEvent = DuelVoiceEvent.TAUNT,
                        fallbackLines = listOf(
                            "发呆可不行哦，下一个使魔马上就到！",
                            "我们的阵线越来越近咯，加快语速吧！",
                            "哼哼，这些单词你都能准确读出来吗？",
                        ),
                        forceFollowUp = false,
                    )
                }
            }
        }

        val speedMult = when {
            defenseStunSec > 0f -> 0f
            defenseSlowMoSec > 0f -> 0.35f
            else -> 1.0f
        }
        val animSpeed = when {
            defenseStunSec > 0f -> 0.20f
            defenseSlowMoSec > 0f -> 0.38f
            else -> 1.0f
        }

        if (engine.phase == VoiceDefensePhase.PLAYING) {
            stepActiveFieldProp(elapsedSec)
            if (activeFieldProp == null) {
                propSpawnCooldownSec -= dt
                if (propSpawnCooldownSec <= 0f) {
                    val kind = if (engine.lives < VoiceDefenseEngine.MAX_LIVES && propCycleIndex % 2 == 0) {
                        propCycleIndex++
                        AlphabetPropKind.MEDKIT
                    } else {
                        val curated = listOf(
                            AlphabetPropKind.HOURGLASS,
                            AlphabetPropKind.EMP,
                            AlphabetPropKind.MEDKIT,
                        )
                        curated[propCycleIndex++ % curated.size]
                    }
                    val lat = if (propCycleIndex % 2 == 0) 1.88f else -1.88f
                    val dist = 3.55f + (propCycleIndex % 3) * 0.70f
                    spawnFieldProp(kind, lat, dist)
                    propSpawnCooldownSec = 13.0f
                }
            }
        }

        val events = engine.step(
            dtSec = dt,
            enemySpeedMultiplier = speedMult,
            pauseSummoning = defenseSlowMoSec > 0f || defenseStunSec > 0f,
        )

        ensureDefenseMagesSynced(dt, elapsedSec)

        events.unlockedMageLane?.let { newLane ->
            triggerDefenseMageIntro(newLane)
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseWaveClear()
            }
            val newMageName = mageDisplayNameForLane(newLane)
            syncHud(
                force = true,
                bannerOverride = "✨ $newMageName 降临「${newLane.label}」！场上共 ${engine.activeMageCount} 位魔法师同时召唤",
            )
        }

        for (lane in events.summonedByLanes) {
            defenseMages[lane]?.triggerCast()
            val castOrigin = laneWorldFloorPos(lane.lateralOffsetM, engine.mageFrontlineDistM - 0.15f, 1.05f)
            spawnShockwaveRing(position = castOrigin, color = COLOR_CYAN_GLOW, maxScale = 2.4f)
            spawnParticleBurst(
                center = castOrigin,
                count = 8,
                palette = listOf(COLOR_CYAN_GLOW, COLOR_GOLD_GLOW),
                useShards = false,
                speedMin = 0.6f,
                speedMax = 1.9f,
                upwardBias = 1.8f,
                gravity = 1.8f,
                durationSec = 0.48f,
                baseScale = 0.72f,
            )
            triggerDefenseMageReaction(
                lane = lane,
                sfxEvent = DuelVoiceEvent.SFX_ATTACK,
                followUpEvent = DuelVoiceEvent.ATTACK,
                fallbackLines = listOf(
                    "去吧，字母使魔！",
                    "星辉召唤——接招吧！",
                    "看你能不能读出这个词！",
                ),
                forceFollowUp = false,
            )
        }

        for (spawned in events.spawnedEnemies) {
            val handle = VoiceDefenseVisualFactory.createEnemyVisual(
                enemy = spawned,
                theme = currentTheme,
                modelLib = modelLib,
                isBossStyle = false,
                displayMode = VoiceDefenseVisualFactory.SignboardDisplayMode.ENGLISH_READ_ALOUD,
            )
            if (handle.rootEntity.valid && rootEntity.valid) {
                rootEntity.addChild(handle.rootEntity)
                registerEnemyHierarchy(handle.rootEntity, spawned.id)
                enemyVisuals[spawned.id] = handle
                applyEnemyTransform(spawned, handle, elapsedSec)
                val portalPos = laneWorldFloorPos(
                    spawned.lane.lateralOffsetM,
                    spawned.distFromPlayerM,
                    spawned.elevationYOffsetM,
                )
                spawnShockwaveRing(position = portalPos, color = COLOR_CYAN_GLOW, maxScale = 2.0f)
                spawnParticleBurst(
                    center = portalPos,
                    count = 4,
                    palette = listOf(COLOR_GOLD_GLOW, COLOR_CYAN_GLOW),
                    useShards = false,
                    speedMin = 0.7f,
                    speedMax = 1.6f,
                    upwardBias = 1.4f,
                    gravity = 2.6f,
                    durationSec = 0.42f,
                    baseScale = 0.7f,
                )
            } else {
                handle.release()
            }
        }

        for (dmg in events.damageEvents) {
            val hitEnemy = engine.enemies.firstOrNull { it.id == dmg.enemyId }
            val hitLane = hitEnemy?.lane ?: DefenseLane.CENTER
            if (!dmg.isGameOver) {
                enemyVisuals[dmg.enemyId]?.modelInstance?.playOneShot("Attack")
                defenseMages[hitLane]?.triggerTaunt(1.45f)
                triggerDefenseMageReaction(
                    lane = hitLane,
                    sfxEvent = null,
                    followUpEvent = DuelVoiceEvent.TAUNT,
                    fallbackLines = listOf(
                        "哼哼，漏掉了一个哦～要跟紧我的节奏呀！",
                        "命中！这个单词记住怎么读了吗？",
                        "哈哈，我的使魔突破防线啦！",
                    ),
                    forceFollowUp = true,
                )
            }
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseDamageHit()
            }
            store.ensureWordInVocab(dmg.wordEntry.id)
            if (latestState.settings.enableSpatialSpeech) {
                store.audioEngine.speakObjectWordQuick(
                    text = dmg.wordEntry.word,
                    language = dmg.wordEntry.language,
                    reading = dmg.wordEntry.reading,
                )
            }
            // Close-range slam feedback matching 言灵特工 (red shockwave + red spark burst in front of head)
            val slamPos = laneWorldFloorPos(
                lateralM = 0f,
                distM = 0.55f,
                heightAboveFloorM = (hudHeadY - floorY - 0.08f).coerceIn(0.85f, 1.55f),
            )
            spawnShockwaveRing(
                position = slamPos,
                color = COLOR_RED_ALERT,
                maxScale = 3.2f,
            )
            spawnParticleBurst(
                center = slamPos,
                count = 10,
                palette = listOf(COLOR_RED_ALERT, COLOR_GOLD_GLOW),
                useShards = false,
                speedMin = 1.1f,
                speedMax = 2.8f,
                upwardBias = 0.8f,
                gravity = 3.2f,
                durationSec = 0.45f,
                baseScale = 0.85f,
            )
            refreshHeartGemsVisibility()
            syncHud(
                force = true,
                bannerOverride = "💢 使魔「${dmg.wordEntry.word}」贴身撞击 -1 ❤️！连击归零 · 已收入生词本",
            )
        }

        if (events.gameOver) {
            store.recordVoiceDefenseBest(VoiceDefenseDifficulty.STANDARD, engine.score, engine.wave)
            for (mage in defenseMages.values) {
                mage.triggerVictory()
            }
            spawnFireworkBurst(
                center = laneWorldFloorPos(0f, engine.mageFrontlineDistM, 2.0f),
                goldOnly = true,
            )
            triggerDefenseMageReaction(
                lane = DefenseLane.CENTER,
                sfxEvent = null,
                followUpEvent = DuelVoiceEvent.VICTORY,
                fallbackLines = listOf(
                    "防线告破！这次是我们魔法师的胜利，下次再来挑战吧～",
                    "哼哼，我们的使魔大军势不可挡呢！",
                ),
                forceFollowUp = true,
            )
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseGameOver()
            }
            syncHud(force = true, bannerOverride = "🛡️ 防线失守！总分 ${engine.score} · 拦截 ${engine.defeatedCount} 只使魔 · 漏词已入生词本")
        }

        for (removedId in events.removedEnemyIds) {
            enemyVisuals.remove(removedId)?.let { handle ->
                unregisterEnemyHierarchy(handle.rootEntity)
                handle.release()
            }
        }
        if (events.spawnedEnemies.isNotEmpty() ||
            events.removedEnemyIds.isNotEmpty() ||
            events.damageEvents.isNotEmpty()
        ) {
            syncAsrHotwords()
        }

        val nowMs = System.currentTimeMillis()
        for (enemy in engine.enemies) {
            if (enemy.state == EnemyLifeState.MARCHING &&
                enemy.hintLevel >= 1 &&
                alertedDangerEnemyIds.add(enemy.id) &&
                nowMs - lastDangerAlertMs >= 2500L
            ) {
                lastDangerAlertMs = nowMs
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playDefenseDangerAlert()
                }
            }
            val handle = enemyVisuals[enemy.id] ?: continue
            handle.modelInstance.setPlaybackSpeed(animSpeed)
            handle.modelInstance.ensureLoopPlaying()
            applyEnemyTransform(enemy, handle, elapsedSec)
            VoiceDefenseVisualFactory.refreshSignboardIfNeeded(
                handle = handle,
                enemy = enemy,
                theme = currentTheme,
                isBossStyle = false,
                displayMode = VoiceDefenseVisualFactory.SignboardDisplayMode.ENGLISH_READ_ALOUD,
            )
        }
    }

    private fun applyEnemyTransform(
        enemy: DefenseEnemyState,
        handle: VoiceDefenseVisualFactory.EnemyVisualHandle,
        elapsedSec: Float,
    ) {
        if (!handle.rootEntity.valid) return
        val lateral = enemy.lane.lateralOffsetM + enemy.lateralPassOffsetM
        var dist = enemy.distFromPlayerM
        var yExtra = enemy.elevationYOffsetM
        var scale = 1.0f

        when (enemy.state) {
            EnemyLifeState.MARCHING -> {
                yExtra += 0.06f * sin(elapsedSec * 2.6f + enemy.id)
                if (enemy.hitFlashSec > 0f) {
                    scale = 1.08f
                }
            }
            EnemyLifeState.ATTACKING -> {
                val t = (enemy.attackAnimSec / VoiceDefenseEngine.ATTACK_LUNGE_DURATION_SEC).coerceIn(0f, 1f)
                dist -= sin(t * PI).toFloat() * 0.25f
                yExtra += sin(t * PI).toFloat() * 0.16f
                scale = 1.0f + 0.24f * sin(t * PI).toFloat()
            }
            EnemyLifeState.DYING -> {
                val t = (enemy.dyingAnimSec / VoiceDefenseEngine.DYING_DURATION_SEC).coerceIn(0f, 1f)
                scale = (1f - t * 0.85f).coerceAtLeast(0.05f)
                yExtra += t * 0.45f
            }
        }

        val worldPos = laneWorldFloorPos(lateral, dist, yExtra)
        val spinYaw = if (enemy.state == EnemyLifeState.DYING) {
            (enemy.dyingAnimSec / VoiceDefenseEngine.DYING_DURATION_SEC) * 540f
        } else {
            0f
        }
        handle.rootEntity.components.get<TransformComponent>()?.apply {
            setPosition(worldPos)
            setEulerAngles(EulerAngles(0f, arenaYawDeg + spinYaw, 0f))
            setScaleVector(Vector3(scale, scale, scale))
        }

        if (handle.signboardEntity.valid) {
            handle.signboardEntity.components.get<TransformComponent>()?.apply {
                setEulerAngles(EulerAngles(-6f, 0f, 0f))
            }
        }
    }

    private fun spawnWordBullet(
        text: String,
        startPos: Vector3,
        targetPos: Vector3,
        targetScale: Float,
        isCrit: Boolean,
        isHit: Boolean,
        scoreDelta: Int = 0,
        comboCount: Int = 0,
        aoePositions: List<Vector3> = emptyList(),
        onImpact: (() -> Unit)? = null,
        useGravityMiss: Boolean = false,
        initialVel: Vector3 = Vector3(0f, 0f, 0f),
    ) {
        if (!rootEntity.valid) return
        val owned = ArrayList<Resource>()
        val fontStyle = latestState.settings.shadowingFontStyle
        val group = Entity().apply {
            setName("defense_bullet_${System.nanoTime()}")
        }
        val baseScale = if (text.length <= 8) 0.00145f else (0.00145f * (8f / text.length)).coerceAtLeast(0.00088f)
        val typeface = Typeface.DEFAULT_BOLD
        val style = if (!isHit) {
            Text3DStyle(
                textSizePx = 84f,
                depthMeters = 0.028f,
                scaleMeters = baseScale,
                faceColor = Color4(0.98f, 0.24f, 0.30f, 1f),
                faceEmissiveColor = Color4(0.95f, 0.16f, 0.22f, 1f),
                faceEmissiveIntensity = 0.28f,
                sideColor = Color4(0.42f, 0.08f, 0.12f, 1f),
                sideEmissiveIntensity = 0.04f,
                accentGlowColor = COLOR_RED_ALERT,
                metallic = 0.08f,
                roughness = 0.50f,
                sideMetallic = 0.12f,
                sideRoughness = 0.56f,
                lowPolyFlatSides = true,
            )
        } else {
            val hitFace = if (isCrit) Color4(1.0f, 0.86f, 0.26f, 1f) else Color4(0.32f, 0.90f, 1.0f, 1f)
            val hitSide = if (isCrit) Color4(0.46f, 0.32f, 0.08f, 1f) else Color4(0.10f, 0.36f, 0.52f, 1f)
            Text3DStyle(
                textSizePx = 84f,
                depthMeters = 0.028f,
                scaleMeters = baseScale,
                faceColor = hitFace,
                faceEmissiveColor = hitFace,
                faceEmissiveIntensity = if (isCrit) 0.34f else 0.28f,
                sideColor = hitSide,
                sideEmissiveColor = hitSide,
                sideEmissiveIntensity = 0.05f,
                accentGlowColor = if (isCrit) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW,
                metallic = 0.08f,
                roughness = 0.50f,
                sideMetallic = 0.12f,
                sideRoughness = 0.56f,
                lowPolyFlatSides = true,
            )
        }
        val created = textFactory.createWordEntity(
            text = text,
            style = style,
            interactable = false,
            typeface = typeface,
        )
        if (created == null) {
            destroyEntitySafely(group)
            return
        }
        group.addChild(created.first)

        val yaw = (atan2((startPos.x - targetPos.x).toDouble(), (startPos.z - targetPos.z).toDouble()) * 180.0 / PI).toFloat()
        group.components.get<TransformComponent>()?.apply {
            setPosition(startPos)
            setEulerAngles(EulerAngles(0f, yaw, 0f))
            setScaleVector(Vector3(0.45f, 0.45f, 0.45f))
        }
        rootEntity.addChild(group)
        val dx = targetPos.x - startPos.x
        val dy = targetPos.y - startPos.y
        val dz = targetPos.z - startPos.z
        val flightDist = sqrt(dx * dx + dy * dy + dz * dz)
        val flightDuration = if (useGravityMiss) 1.45f else if (!isHit) 0.42f else (flightDist / 16.0f).coerceIn(0.22f, 0.55f)
        activeBullets.add(
            WordBullet(
                entity = group,
                ownedResources = owned,
                startPos = startPos,
                targetPos = targetPos,
                targetScale = targetScale,
                isCrit = isCrit,
                isHit = isHit,
                scoreDelta = scoreDelta,
                comboCount = comboCount,
                aoePositions = aoePositions,
                durationSec = flightDuration,
                onImpact = onImpact,
                useGravityMiss = useGravityMiss,
                curPos = startPos,
                vel = initialVel,
                yawDeg = yaw,
            )
        )
    }

    private fun stepWordBullets(dt: Float) {
        if (activeBullets.isEmpty()) return
        val iter = activeBullets.iterator()
        while (iter.hasNext()) {
            val b = iter.next()
            b.elapsedSec += dt
            b.trailTimerSec += dt

            if (b.useGravityMiss) {
                val floorRestY = floorY + 0.08f
                val done = !b.entity.valid || b.elapsedSec >= b.durationSec || b.landedSec >= 0.36f
                if (done) {
                    spawnParticleBurst(
                        center = b.curPos,
                        count = 6,
                        palette = listOf(COLOR_RED_ALERT),
                        useShards = false,
                        speedMin = 0.35f,
                        speedMax = 1.0f,
                        upwardBias = 0.45f,
                        gravity = 2.4f,
                        durationSec = 0.32f,
                        baseScale = 0.55f,
                    )
                    destroyEntitySafely(b.entity)
                    closeResourcesSafely(b.ownedResources)
                    iter.remove()
                    continue
                }
                if (b.curPos.y > floorRestY || b.vel.y > 0.05f) {
                    b.vel = Vector3(b.vel.x, b.vel.y - 9.8f * dt, b.vel.z)
                    var nextY = b.curPos.y + b.vel.y * dt
                    val nextX = b.curPos.x + b.vel.x * dt
                    val nextZ = b.curPos.z + b.vel.z * dt
                    if (nextY <= floorRestY) {
                        nextY = floorRestY
                        if (b.vel.y < -1.4f) {
                            b.vel = Vector3(b.vel.x * 0.45f, -b.vel.y * 0.28f, b.vel.z * 0.45f)
                        } else {
                            b.vel = Vector3(b.vel.x * 0.25f, 0f, b.vel.z * 0.25f)
                        }
                    }
                    b.curPos = Vector3(nextX, nextY, nextZ)
                } else {
                    b.landedSec += dt
                    b.curPos = Vector3(
                        b.curPos.x + b.vel.x * dt,
                        floorRestY,
                        b.curPos.z + b.vel.z * dt,
                    )
                    b.vel = Vector3(b.vel.x * (1f - (dt * 6f).coerceAtMost(0.9f)), 0f, b.vel.z * (1f - (dt * 6f).coerceAtMost(0.9f)))
                }
                val shrink = if (b.landedSec > 0f) {
                    (1f - b.landedSec / 0.36f).coerceIn(0.15f, 1f)
                } else {
                    0.82f
                }
                val pitchTilt = if (b.landedSec > 0f) -65f else (b.vel.y * 8f).coerceIn(-45f, 20f)
                b.entity.components.get<TransformComponent>()?.apply {
                    setPosition(b.curPos)
                    setEulerAngles(EulerAngles(pitchTilt, b.yawDeg, 0f))
                    setScaleVector(Vector3(shrink, shrink, shrink))
                }
                continue
            }

            val t = (b.elapsedSec / b.durationSec).coerceIn(0f, 1f)
            if (!b.entity.valid || t >= 1f) {
                if (!b.impactSpawned) {
                    b.impactSpawned = true
                    b.onImpact?.invoke()
                    if (b.isHit) {
                        val primaryColor = if (b.isCrit) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW
                        spawnShockwaveRing(
                            position = b.targetPos,
                            color = primaryColor,
                            maxScale = if (b.isCrit) 4.4f else 2.6f,
                        )
                        if (b.isCrit) {
                            spawnShockwaveRing(
                                position = Vector3(b.targetPos.x, b.targetPos.y + 0.05f, b.targetPos.z),
                                color = Color4(1.0f, 0.92f, 0.45f, 1f),
                                maxScale = 6.0f,
                            )
                        }
                        spawnParticleBurst(
                            center = b.targetPos,
                            count = if (b.isCrit) 20 else 12,
                            palette = if (b.isCrit) {
                                listOf(COLOR_GOLD_GLOW, Color4(1.0f, 0.50f, 0.16f, 1f), Color4(1.0f, 0.96f, 0.65f, 1f))
                            } else {
                                listOf(COLOR_CYAN_GLOW, Color4(0.55f, 0.98f, 0.82f, 1f), Color4(0.92f, 0.98f, 1.0f, 1f))
                            },
                            useShards = b.isCrit,
                            speedMin = if (b.isCrit) 1.8f else 1.2f,
                            speedMax = if (b.isCrit) 4.4f else 3.0f,
                            upwardBias = if (b.isCrit) 2.2f else 1.5f,
                            gravity = 4.8f,
                            durationSec = if (b.isCrit) 0.72f else 0.54f,
                            baseScale = if (b.isCrit) 1.25f else 0.92f,
                        )
                        for (aoePos in b.aoePositions) {
                            spawnShockwaveRing(
                                position = aoePos,
                                color = COLOR_GOLD_GLOW,
                                maxScale = 2.4f,
                            )
                        }
                        if (b.scoreDelta > 0) {
                            val comboSuffix = if (b.comboCount >= 2) " · ${b.comboCount}连击" else ""
                            val label = if (b.isCrit) "CRIT +${b.scoreDelta}!$comboSuffix" else "+${b.scoreDelta}$comboSuffix"
                            spawnFloatingPopup(
                                text = label,
                                startPos = Vector3(b.targetPos.x, b.targetPos.y + 0.52f, b.targetPos.z),
                                isCrit = b.isCrit,
                            )
                        }
                    } else {
                        spawnParticleBurst(
                            center = b.targetPos,
                            count = 5,
                            palette = listOf(COLOR_RED_ALERT),
                            useShards = false,
                            speedMin = 0.4f,
                            speedMax = 1.1f,
                            upwardBias = 0.5f,
                            gravity = 2.2f,
                            durationSec = 0.36f,
                            baseScale = 0.65f,
                        )
                    }
                }
                destroyEntitySafely(b.entity)
                closeResourcesSafely(b.ownedResources)
                iter.remove()
                continue
            }
            val eased = 1f - (1f - t) * (1f - t)
            val x = b.startPos.x + (b.targetPos.x - b.startPos.x) * eased
            val y = b.startPos.y + (b.targetPos.y - b.startPos.y) * eased + sin(t * PI).toFloat() * 0.18f
            val z = b.startPos.z + (b.targetPos.z - b.startPos.z) * eased
            val s = 0.45f + (b.targetScale - 0.45f) * eased
            b.entity.components.get<TransformComponent>()?.apply {
                setPosition(Vector3(x, y, z))
                setScaleVector(Vector3(s, s, s))
            }
            if (b.trailTimerSec >= 0.035f) {
                b.trailTimerSec = 0f
                val trailColor = when {
                    !b.isHit -> COLOR_RED_ALERT
                    b.isCrit -> COLOR_GOLD_GLOW
                    else -> COLOR_CYAN_GLOW
                }
                spawnParticleBurst(
                    center = Vector3(x, y, z),
                    count = 1,
                    palette = listOf(trailColor),
                    useShards = false,
                    speedMin = 0.15f,
                    speedMax = 0.45f,
                    upwardBias = 0.3f,
                    gravity = 0.8f,
                    durationSec = if (b.isHit) 0.28f else 0.18f,
                    baseScale = if (b.isCrit) 0.85f else if (b.isHit) 0.58f else 0.42f,
                )
            }
        }
    }

    private fun spawnShockwaveRing(position: Vector3, color: Color4, maxScale: Float) {
        val mesh = sharedRippleMesh ?: return
        if (!rootEntity.valid || activeRipples.size >= 10) return
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(color)
            setOpacity(0.90f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }
        val ent = ModelEntity(mesh, mat).apply {
            setName("defense_ripple_${System.nanoTime()}")
            components.get<TransformComponent>()?.apply {
                setPosition(position)
                setEulerAngles(EulerAngles(90f, arenaYawDeg, 0f))
                setScaleVector(Vector3(0.45f, 0.45f, 0.45f))
            }
        }
        rootEntity.addChild(ent)
        activeRipples.add(ShockwaveRing(ent, mat, maxScale = maxScale))
    }

    private fun stepShockwaveRings(dt: Float) {
        if (activeRipples.isEmpty()) return
        val iter = activeRipples.iterator()
        while (iter.hasNext()) {
            val r = iter.next()
            r.elapsedSec += dt
            val t = (r.elapsedSec / r.durationSec).coerceIn(0f, 1f)
            if (t >= 1f || !r.entity.valid) {
                destroyEntitySafely(r.entity)
                runCatching { if (r.material.valid) r.material.close() }
                iter.remove()
            } else {
                val s = 0.45f + (r.maxScale - 0.45f) * t
                val op = (1f - t) * (1f - t) * 0.88f
                runCatching {
                    if (r.material.valid) r.material.setOpacity(op)
                    r.entity.components.get<TransformComponent>()?.setScaleVector(Vector3(s, s, s))
                }
            }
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

    private fun normalizeDegrees(deg: Float): Float {
        var d = deg % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    private fun captureArenaFrameFromHmd() {
        val hmdPose = runCatching {
            if (hmdStarted) hmdProvider?.latestData?.hmdPose else null
        }.getOrNull()
        val hasValidPose = hmdPose != null && isValidTrackingPos(hmdPose.position)
        val headPos = if (hasValidPose) {
            worldToRootLocal(hmdPose!!.position)
        } else {
            Vector3(0f, 1.55f, 0f)
        }
        val rawFwd = if (hasValidPose) {
            val worldFwd = hmdPose!!.rotation.rotateVector(Vector3(0f, 0f, -1f))
            val localAhead = worldToRootLocal(
                Vector3(
                    hmdPose.position.x + worldFwd.x,
                    hmdPose.position.y + worldFwd.y,
                    hmdPose.position.z + worldFwd.z,
                ),
            )
            Vector3(
                localAhead.x - headPos.x,
                localAhead.y - headPos.y,
                localAhead.z - headPos.z,
            )
        } else {
            Vector3(0f, 0f, -1f)
        }
        val flatFwdLen = sqrt(rawFwd.x * rawFwd.x + rawFwd.z * rawFwd.z)
        arenaForward = if (flatFwdLen > 1e-3f) {
            Vector3(rawFwd.x / flatFwdLen, 0f, rawFwd.z / flatFwdLen)
        } else {
            Vector3(0f, 0f, -1f)
        }
        arenaRight = Vector3(-arenaForward.z, 0f, arenaForward.x)
        arenaYawDeg = (atan2((-arenaForward.x).toDouble(), (-arenaForward.z).toDouble()) * 180.0 / PI).toFloat()
        hudHeadY = headPos.y
        if (!arenaInitialized) {
            // In PICO Full-Space Stage, local y = 0.0 is normally the floor; if headPos.y is
            // unusually high (>1.85m), estimate floor relative to standing head until PlaneTracking resolves.
            floorY = SpatialEnvironmentController.cachedRealFloorY
                ?: if (headPos.y > 1.85f) (headPos.y - 1.55f) else 0.0f
            arenaInitialized = true
        }
        Log.i("VoiceDefenseFloor", "captureArena: valid=$hasValidPose hmdWorld=${hmdPose?.position} localHead=$headPos floorY=$floorY")
        arenaOrigin = Vector3(headPos.x, floorY, headPos.z)
        val (dockPos, dockRot) = SpatialGameDockPose.compute(
            headPos = headPos,
            rawForwardX = arenaForward.x,
            rawForwardZ = arenaForward.z,
            fallbackYawDeg = arenaYawDeg,
            floorY = floorY,
        )
        hudFollowPos = dockPos
        hudFollowYawDeg = dockRot.yaw
        hudFollowInitialized = true
        onArenaFrameUpdated?.invoke()
    }

    /**
     * Low-angle 3D cockpit HUD pose rigidly locked at a fixed horizontal distance and vertical
     * offset below the HMD (ignoring pitch so looking up never lifts the Dock into view).
     */
    fun getSpatialHudPose(): Pair<Vector3, EulerAngles> {
        if (hudFollowInitialized) {
            return hudFollowPos to EulerAngles(SpatialGameDockPose.PITCH_DEG, hudFollowYawDeg, 0f)
        }
        return SpatialGameDockPose.compute(
            headPos = Vector3(arenaOrigin.x, hudHeadY, arenaOrigin.z),
            rawForwardX = arenaForward.x,
            rawForwardZ = arenaForward.z,
            fallbackYawDeg = arenaYawDeg,
            floorY = floorY,
        )
    }

    /**
     * Upper-front 3D toast pose aligned with the arena forward axis.
     */
    fun getSpatialToastPose(): Pair<Vector3, EulerAngles> {
        val distM = 1.22f
        val y = (hudHeadY + 0.14f).coerceIn(floorY + 1.45f, floorY + 1.95f)
        val pos = Vector3(
            x = arenaOrigin.x + arenaForward.x * distM,
            y = y,
            z = arenaOrigin.z + arenaForward.z * distM,
        )
        return pos to EulerAngles(0f, arenaYawDeg, 0f)
    }

    private fun ensureArenaRotateColliderReady() {
        if (arenaRotateCollider?.valid == true) {
            updateArenaRotateColliderPose()
            return
        }
        destroyArenaRotateCollider()
        val shape = ShapeResource.createBox(Vector3(10.0f, 5.4f, 0.22f))
        val collider = Entity().apply {
            setName("duel_arena_rotate_collider")
            components.set(CollisionComponent(listOf(shape), PhysicsMaterialResource()))
            components.set(InteractableComponent())
        }
        rootEntity.addChild(collider)
        arenaRotateColliderShape = shape
        arenaRotateCollider = collider
        updateArenaRotateColliderPose()
    }

    private fun updateArenaRotateColliderPose() {
        arenaRotateCollider?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
            setPosition(laneWorldFloorPos(0f, DUEL_STANDEE_DIST_M + 1.15f, 1.85f))
            setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
        }
    }

    private fun destroyArenaRotateCollider() {
        arenaRotateCollider?.let { runCatching { if (it.valid) it.destroy() } }
        arenaRotateCollider = null
        arenaRotateColliderShape?.let { runCatching { if (it.valid) it.close() } }
        arenaRotateColliderShape = null
        draggingArenaRotate = false
        arenaRotateDragAccum = 0f
    }

    private fun isArenaRotateCollider(entity: Entity): Boolean {
        val c = arenaRotateCollider ?: return false
        var cur: Entity? = entity
        var guard = 0
        while (cur != null && guard++ < 4) {
            if (cur.id == c.id) return true
            cur = runCatching { cur.getParent() }.getOrNull()
        }
        return false
    }

    @MainThread
    fun handleArenaRotateDragStart(entity: Entity): Boolean {
        if (!active || isCountingDown || duelEngine.phase != VoiceDefensePhase.PLAYING) return false
        if (!isArenaRotateCollider(entity)) return false
        draggingArenaRotate = true
        arenaRotateDragAccum = 0f
        return true
    }

    /**
     * PICO OS native pinch-drag horizontal rotation for 1v1 Duel arena:
     * only fires when the system confirms an actual pinch & drag past the 1.4 cm deadzone.
     */
    @MainThread
    fun handleArenaRotateDrag(entity: Entity, dx: Float, dz: Float): Boolean {
        if (!active || isCountingDown || duelEngine.phase != VoiceDefensePhase.PLAYING) return false
        if (!draggingArenaRotate && !isArenaRotateCollider(entity)) return false
        if (!dx.isFinite() || !dz.isFinite()) return true
        draggingArenaRotate = true
        arenaRotateDragAccum += kotlin.math.hypot(dx.toDouble(), dz.toDouble()).toFloat()
        if (arenaRotateDragAccum < 0.014f) return true

        val lateralDelta = dx * arenaRight.x + dz * arenaRight.z
        if (kotlin.math.abs(lateralDelta) > 0.0004f && kotlin.math.abs(lateralDelta) < 0.35f) {
            arenaYawDeg = (arenaYawDeg + lateralDelta * 36f) % 360f
            val rad = arenaYawDeg.toDouble() * PI / 180.0
            arenaForward = Vector3((-sin(rad)).toFloat(), 0f, (-cos(rad)).toFloat())
            arenaRight = Vector3(-arenaForward.z, 0f, arenaForward.x)
            duelStarlightArena?.rootEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                setPosition(laneWorldFloorPos(0f, DUEL_STANDEE_DIST_M, DUEL_PEDESTAL_HEIGHT_M))
                setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
            }
            duelStandee?.rootEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                setPosition(laneWorldFloorPos(0f, DUEL_STANDEE_DIST_M + duelKnockbackOffsetM, DUEL_PEDESTAL_HEIGHT_M))
                setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
            }
            updateArenaRotateColliderPose()
            val totalOrbs = duelEngine.orbs.size.coerceAtLeast(1)
            for (orb in duelOrbVisuals.values) {
                val (latM, heightM) = duelOrbSlotCoordinates(totalOrbs, orb.slotIndex)
                orb.baseOrbPos = laneWorldFloorPos(latM, DUEL_ORB_RING_DIST_M, heightM)
            }
            onHudPoseUpdated?.invoke(hudFollowPos, EulerAngles(SpatialGameDockPose.PITCH_DEG, hudFollowYawDeg, 0f))
        }
        return true
    }

    @MainThread
    fun handleArenaRotateDragEnd() {
        draggingArenaRotate = false
        arenaRotateDragAccum = 0f
    }

    /**
     * World-fixed LEFT-flank giant Pico HP panel anchored to the duel arena.
     */
    fun getArenaSideHudPose(): Pair<Vector3, EulerAngles> {
        val rightX = -arenaForward.z
        val rightZ = arenaForward.x
        val forwardDist = 1.62f
        val leftOffset = -1.06f
        val y = (hudHeadY - 0.02f).coerceIn(floorY + 1.18f, floorY + 1.58f)
        val pos = Vector3(
            x = arenaOrigin.x + arenaForward.x * forwardDist + rightX * leftOffset,
            y = y,
            z = arenaOrigin.z + arenaForward.z * forwardDist + rightZ * leftOffset,
        )
        return pos to EulerAngles(0f, arenaYawDeg + 24f, 0f)
    }

    /**
     * World-fixed RIGHT-flank giant Opponent Mage HP panel anchored to the duel arena.
     */
    fun getArenaRightHudPose(): Pair<Vector3, EulerAngles> {
        val rightX = -arenaForward.z
        val rightZ = arenaForward.x
        val forwardDist = 1.62f
        val rightOffset = 1.06f
        val y = (hudHeadY - 0.02f).coerceIn(floorY + 1.18f, floorY + 1.58f)
        val pos = Vector3(
            x = arenaOrigin.x + arenaForward.x * forwardDist + rightX * rightOffset,
            y = y,
            z = arenaOrigin.z + arenaForward.z * forwardDist + rightZ * rightOffset,
        )
        return pos to EulerAngles(0f, arenaYawDeg - 24f, 0f)
    }

    /**
     * Eye-level 3D pre-game selection panel pose aligned with the Home main panel distance & height.
     */
    fun getSpatialReadyPose(): Pair<Vector3, EulerAngles> {
        val distM = 1.20f
        val y = (hudHeadY - 0.04f).coerceIn(floorY + 1.22f, floorY + 1.55f)
        val pos = Vector3(
            x = arenaOrigin.x + arenaForward.x * distM,
            y = y,
            z = arenaOrigin.z + arenaForward.z * distM,
        )
        return pos to EulerAngles(0f, arenaYawDeg, 0f)
    }

    private fun clearArenaVisuals() {
        stopDuelBgm()
        destroyArenaRotateCollider()
        duelStarlightArena?.release()
        duelStarlightArena = null
        for (cov in arenaCovers) {
            cov.release()
        }
        arenaCovers.clear()
        arenaEntity?.release()
        arenaEntity = null
        heartGems.forEach { it.release() }
        heartGems.clear()
    }

    private fun rebuildArenaVisuals() {
        clearArenaVisuals()
        if (!rootEntity.valid) return
        if (isDuelRun) {
            val profile = duelEngine.currentCharacter
            val starlight = VoiceDefenseVisualFactory.createDuelStarlightArena(
                initialAccent = VoiceDefenseVisualFactory.duelThemeColorForCharacter(profile.id, profile.isBoss),
                isBoss = profile.isBoss,
            )
            if (starlight.rootEntity.valid) {
                starlight.rootEntity.components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(arenaOrigin.x, floorY, arenaOrigin.z))
                    setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
                }
                rootEntity.addChild(starlight.rootEntity)
                duelStarlightArena = starlight
                ensureArenaRotateColliderReady()
            } else {
                starlight.release()
            }
        }
        refreshHeartGemsVisibility()
    }

    private fun refreshHeartGemsVisibility() {
        for (i in heartGems.indices) {
            val gem = heartGems[i]
            if (gem.entity.valid) {
                gem.entity.enabled = i < engine.lives
            }
        }
    }

    private fun probeFloorPlaneAsync() {
        if (ContextCompat.checkSelfPermission(context, SPATIAL_DATA_PERMISSION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w("VoiceDefenseFloor", "probeFloorPlaneAsync: SPATIAL_DATA permission NOT granted")
            return
        }
        planeProbeJob?.cancel()
        planeProbeJob = scope.launch(Dispatchers.Default) {
            val knownPlanes = java.util.concurrent.ConcurrentHashMap<java.util.UUID, PlaneAnchor>()
            suspend fun evaluateAndApplyFloor() {
                withContext(Dispatchers.Main.immediate) {
                    if (!isActive || !active || disposed || !rootEntity.valid) return@withContext
                    val hmdPose = runCatching { hmdProvider?.latestData?.hmdPose }.getOrNull()
                    val localHead = hmdPose?.position?.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
                        ?.let { worldToRootLocal(it) }
                    val headY = localHead?.y ?: hudHeadY
                    var semanticFloor: Float? = null
                    var upwardFloor: Float? = null
                    for (anchor in knownPlanes.values) {
                        val localPos = worldToRootLocal(anchor.transform.position)
                        val py = localPos.y
                        if (!py.isFinite()) continue
                        if (anchor.semantics == SemanticLabelType.FLOOR) {
                            if (py in (headY - 2.35f)..(headY - 0.45f)) {
                                semanticFloor = if (semanticFloor == null) py else minOf(semanticFloor, py)
                            }
                        } else if (anchor.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD) {
                            if (py in (headY - 2.20f)..(headY - 0.70f)) {
                                upwardFloor = if (upwardFloor == null) py else minOf(upwardFloor, py)
                            }
                        }
                    }
                    val detectedFloor = semanticFloor ?: upwardFloor
                    Log.i(
                        "VoiceDefenseFloor",
                        "evaluateFloor: planes=${knownPlanes.size} headY=$headY semanticFloor=$semanticFloor upwardFloor=$upwardFloor detectedFloor=$detectedFloor curFloorY=$floorY",
                    )
                    if (detectedFloor != null && kotlin.math.abs(detectedFloor - floorY) > 0.015f) {
                        floorY = detectedFloor
                        SpatialEnvironmentController.cachedRealFloorY = detectedFloor
                        arenaOrigin = Vector3(arenaOrigin.x, floorY, arenaOrigin.z)
                        arenaEntity?.entity?.takeIf { it.valid }
                            ?.components?.get<TransformComponent>()
                            ?.setPosition(Vector3(arenaOrigin.x, floorY + if (isDuelRun) 0f else 0.008f, arenaOrigin.z))
                        duelStarlightArena?.rootEntity?.takeIf { it.valid }
                            ?.components?.get<TransformComponent>()
                            ?.setPosition(Vector3(arenaOrigin.x, floorY, arenaOrigin.z))
                        duelStandee?.rootEntity?.takeIf { it.valid }
                            ?.components?.get<TransformComponent>()
                            ?.setPosition(laneWorldFloorPos(0f, DUEL_STANDEE_DIST_M, DUEL_PEDESTAL_HEIGHT_M))
                        for ((lane, mage) in defenseMages) {
                            mage.rootEntity.takeIf { it.valid }
                                ?.components?.get<TransformComponent>()
                                ?.setPosition(laneWorldFloorPos(lane.lateralOffsetM, engine.mageFrontlineDistM, 0f))
                        }
                        onArenaFrameUpdated?.invoke()
                    }
                }
            }
            try {
                val collectorJob = launch {
                    try {
                        PlaneTrackingManager.anchorUpdates().collect { update ->
                            val anchor = update.anchor
                            val relevant = anchor.semantics == SemanticLabelType.FLOOR ||
                                anchor.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD
                            when (update.event) {
                                AnchorUpdate.Event.ADDED,
                                AnchorUpdate.Event.UPDATED,
                                AnchorUpdate.Event.LOADED -> {
                                    if (relevant) {
                                        knownPlanes[anchor.anchorUUID] = anchor
                                        evaluateAndApplyFloor()
                                    }
                                }
                                AnchorUpdate.Event.REMOVED -> {
                                    if (knownPlanes.remove(anchor.anchorUUID) != null) {
                                        evaluateAndApplyFloor()
                                    }
                                }
                                AnchorUpdate.Event.UNKNOWN -> Unit
                            }
                        }
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Log.w("VoiceDefenseFloor", "plane collector error", t)
                    }
                }
                if (PlaneTrackingManager.state != TrackingState.RUNNING) {
                    PlaneTrackingManager.start()
                    startedPlaneTracking = true
                    delay(220L)
                }
                if (PlaneTrackingManager.state == TrackingState.RUNNING && isActive && active && !disposed) {
                    val initial = PlaneTrackingManager.loadAllAnchors()
                    for (anchor in initial) {
                        if (anchor.semantics == SemanticLabelType.FLOOR ||
                            anchor.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD
                        ) {
                            knownPlanes[anchor.anchorUUID] = anchor
                        }
                    }
                    evaluateAndApplyFloor()
                }
                collectorJob.join()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w("VoiceDefenseFloor", "probeFloorPlaneAsync error", t)
            }
        }
    }

    private fun laneWorldFloorPos(lateralM: Float, distM: Float, heightAboveFloorM: Float): Vector3 =
        Vector3(
            x = arenaOrigin.x + arenaForward.x * distM + arenaRight.x * lateralM,
            y = floorY + heightAboveFloorM,
            z = arenaOrigin.z + arenaForward.z * distM + arenaRight.z * lateralM,
        )

    private fun enemyWorldCenter(enemy: DefenseEnemyState): Vector3 =
        laneWorldFloorPos(
            lateralM = enemy.lane.lateralOffsetM + enemy.lateralPassOffsetM,
            distM = enemy.distFromPlayerM,
            heightAboveFloorM = enemy.elevationYOffsetM + 0.45f,
        )

    private fun syncHud(force: Boolean, bannerOverride: String? = null) {
        syncAsrHotwords()
        lastHudSyncMs = System.currentTimeMillis()
        val savedSettings = store.state.value.settings
        if (isDuelRun) {
            val diff = duelEngine.difficulty
            val roster = com.echoloci.spatial.game.DuelCharacterRoster.characters
            val profile = if (isCountingDown) {
                val selectedStage = latestState.selectedDuelStartStage.coerceIn(1, roster.size)
                roster[selectedStage - 1]
            } else {
                duelEngine.currentCharacter
            }
            val damagedCopy = duelEngine.damagedWords.toList()
            val prefix = if (profile.isBoss) "👑 BOSS · " else ""
            store.updateVoiceDefenseHud { prev ->
                prev.copy(
                    phase = duelEngine.phase,
                    difficulty = diff,
                    theme = currentTheme,
                    lives = duelEngine.playerHp,
                    maxLives = duelEngine.playerMaxHp,
                    wave = if (isCountingDown) latestState.selectedDuelStartStage.coerceIn(1, roster.size) else duelEngine.stageIndex,
                    score = duelEngine.score,
                    bestScore = maxOf(savedSettings.voiceDefenseBestScoreFor(diff), duelEngine.score),
                    bestWave = maxOf(savedSettings.voiceDefenseBestWaveFor(diff), duelEngine.stageIndex),
                    isNewRecord = brokeRecordThisRun,
                    combo = duelEngine.combo,
                    maxCombo = duelEngine.maxCombo,
                    defeatedCount = duelEngine.defeatedCount,
                    activeEnemyCount = duelEngine.orbs.count { it.status == DuelOrbStatus.ORBITING },
                    lockedEnemyMeaningZh = "",
                    lockedEnemyHint = "",
                    lockedEnemyLaneLabel = if (profile.isBoss) "👑 BOSS" else "⚔️ 对决",
                    eyeAimActive = false,
                    statusBanner = bannerOverride ?: prev.statusBanner,
                    damagedWords = if (force || damagedCopy.size != prev.damagedWords.size) damagedCopy else prev.damagedWords,
                    isCountingDown = isCountingDown,
                    countdownNumber = countdownNumber,
                    gameKind = WordGameKind.DUEL,
                    duelEnemyId = profile.id,
                    duelEnemyName = profile.nameZh,
                    duelEnemyHp = if (isCountingDown) profile.maxHp else duelEngine.enemyHp,
                    duelEnemyMaxHp = if (isCountingDown) profile.maxHp else duelEngine.enemyMaxHp,
                    duelIsBoss = profile.isBoss,
                    duelPromptZh = "",
                    duelHintText = "",
                    duelTurnTimeLeftSec = duelEngine.turnTimeLeftSec,
                    duelTurnDurationSec = duelEngine.turnDurationSec,
                    duelPlayerHp = duelEngine.playerHp,
                    duelPlayerMaxHp = duelEngine.playerMaxHp,
                    duelOrbsCleared = duelEngine.clearedOrbCount(),
                    duelOrbsTotal = duelEngine.totalOrbCount(),
                    duelAllClearStreak = duelEngine.allClearStreak,
                    duelCharacterTitle = profile.titleZh,
                    duelPhaseTag = duelPhaseTag,
                    duelSubtitleText = duelSubtitleText,
                )
            }
            return
        }

        val nearest = engine.nearestMarchingEnemy()
        val hintText = if (nearest != null && nearest.hintLevel >= 1) {
            nearest.wordEntry.reading.trim()
        } else {
            ""
        }
        val damagedCopy = engine.damagedWords.toList()
        store.updateVoiceDefenseHud { prev ->
            prev.copy(
                phase = engine.phase,
                difficulty = engine.difficulty,
                theme = engine.difficulty.theme,
                lives = engine.lives,
                maxLives = VoiceDefenseEngine.MAX_LIVES,
                wave = engine.wave,
                score = engine.score,
                bestScore = maxOf(savedSettings.voiceDefenseBestScoreFor(engine.difficulty), engine.score),
                bestWave = maxOf(savedSettings.voiceDefenseBestWaveFor(engine.difficulty), engine.wave),
                isNewRecord = brokeRecordThisRun,
                combo = engine.combo,
                maxCombo = engine.maxCombo,
                defeatedCount = engine.defeatedCount,
                activeEnemyCount = engine.enemies.count { it.state == EnemyLifeState.MARCHING },
                lockedEnemyWord = nearest?.wordEntry?.word.orEmpty(),
                lockedEnemyMeaningZh = "",
                lockedEnemyHint = hintText,
                lockedEnemyLaneLabel = nearest?.lane?.label.orEmpty(),
                eyeAimActive = false,
                statusBanner = bannerOverride ?: prev.statusBanner,
                damagedWords = if (force || damagedCopy.size != prev.damagedWords.size) damagedCopy else prev.damagedWords,
                isCountingDown = isCountingDown,
                countdownNumber = countdownNumber,
                gameKind = WordGameKind.DEFENSE,
                duelEnemyName = defenseMageSubtitleSpeaker,
                duelSubtitleText = defenseMageSubtitleText,
            )
        }
    }

    private fun ensureSharedMeshes() {
        if (sharedRippleMesh == null) {
            sharedRippleMesh = MeshResource.createTorus(0.14f, 0.115f).apply { toGlobal() }
        }
        if (sharedSparkMesh == null) {
            sharedSparkMesh = MeshResource.createSphere(0.052f).apply { toGlobal() }
        }
        if (sharedShardMesh == null) {
            sharedShardMesh = MeshResource.createBox(Vector3(0.072f, 0.072f, 0.072f), 0f).apply { toGlobal() }
        }
    }

    private fun spawnParticleBurst(
        center: Vector3,
        count: Int,
        palette: List<Color4>,
        useShards: Boolean,
        speedMin: Float,
        speedMax: Float,
        upwardBias: Float,
        gravity: Float,
        durationSec: Float,
        baseScale: Float,
    ) {
        val mesh = (if (useShards) sharedShardMesh else sharedSparkMesh) ?: return
        if (!rootEntity.valid || count <= 0 || palette.isEmpty()) return
        for (i in 0 until count) {
            if (activeParticles.size >= MAX_ACTIVE_PARTICLES) {
                val oldest = activeParticles.removeAt(0)
                destroyEntitySafely(oldest.entity)
                runCatching { if (oldest.material.valid) oldest.material.close() }
            }
            val color = palette[i % palette.size]
            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(color)
                setOpacity(0.95f)
                setDepthWrite(false)
                setApplyToneMapping(false)
            }
            val angle = (Random.nextFloat() * 2f * PI.toFloat())
            val elev = (Random.nextFloat() * 0.7f - 0.1f)
            val spd = speedMin + Random.nextFloat() * (speedMax - speedMin).coerceAtLeast(0.05f)
            val vx = cos(angle) * cos(elev) * spd
            val vy = (sin(elev) * spd) + upwardBias * (0.65f + Random.nextFloat() * 0.65f)
            val vz = sin(angle) * cos(elev) * spd
            val ent = ModelEntity(mesh, mat).apply {
                setName("defense_particle_${System.nanoTime()}")
                components.get<TransformComponent>()?.apply {
                    setPosition(center)
                    setScaleVector(Vector3(baseScale, baseScale, baseScale))
                }
            }
            rootEntity.addChild(ent)
            activeParticles.add(
                VfxParticle(
                    entity = ent,
                    material = mat,
                    pos = center,
                    vel = Vector3(vx, vy, vz),
                    gravity = gravity,
                    spinSpeed = if (useShards) (Random.nextFloat() - 0.5f) * 520f else 0f,
                    baseScale = baseScale,
                    durationSec = durationSec * (0.82f + Random.nextFloat() * 0.36f),
                )
            )
        }
    }

    private fun spawnFireworkBurst(center: Vector3, goldOnly: Boolean) {
        val palette = if (goldOnly) {
            listOf(COLOR_GOLD_GLOW, Color4(1.0f, 0.94f, 0.52f, 1f), Color4(1.0f, 0.62f, 0.18f, 1f))
        } else {
            listOf(COLOR_GOLD_GLOW, COLOR_CYAN_GLOW, COLOR_NEON_PINK, Color4(0.45f, 0.96f, 0.65f, 1f))
        }
        spawnShockwaveRing(
            position = center,
            color = if (goldOnly) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW,
            maxScale = 5.2f,
        )
        spawnParticleBurst(
            center = center,
            count = 20,
            palette = palette,
            useShards = false,
            speedMin = 2.0f,
            speedMax = 4.6f,
            upwardBias = 2.0f,
            gravity = 3.8f,
            durationSec = 0.95f,
            baseScale = 1.35f,
        )
    }

    private fun stepParticles(dt: Float) {
        if (activeParticles.isEmpty()) return
        val iter = activeParticles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            p.elapsedSec += dt
            val t = (p.elapsedSec / p.durationSec).coerceIn(0f, 1f)
            if (t >= 1f || !p.entity.valid) {
                destroyEntitySafely(p.entity)
                runCatching { if (p.material.valid) p.material.close() }
                iter.remove()
            } else {
                p.vel = Vector3(p.vel.x, p.vel.y - p.gravity * dt, p.vel.z)
                p.pos = Vector3(
                    p.pos.x + p.vel.x * dt,
                    p.pos.y + p.vel.y * dt,
                    p.pos.z + p.vel.z * dt,
                )
                val s = (p.baseScale * (1f - t * 0.72f)).coerceAtLeast(0.08f)
                val op = (1f - t) * 0.95f
                runCatching {
                    if (p.material.valid) p.material.setOpacity(op)
                    p.entity.components.get<TransformComponent>()?.apply {
                        setPosition(p.pos)
                        if (p.spinSpeed != 0f) {
                            setEulerAngles(EulerAngles(p.spinSpeed * p.elapsedSec, p.spinSpeed * 0.7f * p.elapsedSec, 0f))
                        }
                        setScaleVector(Vector3(s, s, s))
                    }
                }
            }
        }
    }

    private fun spawnFloatingPopup(text: String, startPos: Vector3, isCrit: Boolean) {
        if (!rootEntity.valid || text.isBlank()) return
        if (activePopups.size >= MAX_ACTIVE_POPUPS) {
            val oldest = activePopups.removeAt(0)
            destroyEntitySafely(oldest.entity)
            closeResourcesSafely(oldest.ownedResources)
        }
        val owned = ArrayList<Resource>()
        val style = Text3DStyle(
            textSizePx = 76f,
            depthMeters = 0.018f,
            scaleMeters = if (isCrit) 0.0020f else 0.00155f,
            faceColor = if (isCrit) Color4(1.0f, 0.92f, 0.48f, 1f) else Color4(0.84f, 0.99f, 1.0f, 1f),
            faceEmissiveColor = if (isCrit) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW,
            faceEmissiveIntensity = 0.28f,
            sideColor = if (isCrit) Color4(0.42f, 0.30f, 0.10f, 1f) else Color4(0.14f, 0.34f, 0.44f, 1f),
            sideEmissiveIntensity = 0.04f,
            accentGlowColor = if (isCrit) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW,
            metallic = 0.08f,
            roughness = 0.50f,
            sideMetallic = 0.12f,
            sideRoughness = 0.56f,
            lowPolyFlatSides = true,
        )
        val created = textFactory.createWordEntity(
            text = text,
            style = style,
            interactable = false,
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
        ) ?: return
        val group = Entity().apply { setName("defense_popup_${System.nanoTime()}") }
        group.addChild(created.first)
        group.components.get<TransformComponent>()?.apply {
            setPosition(startPos)
            setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
            setScaleVector(Vector3(0.65f, 0.65f, 0.65f))
        }
        rootEntity.addChild(group)
        activePopups.add(
            FloatingPopup(
                entity = group,
                ownedResources = owned,
                startPos = startPos,
                baseScale = if (isCrit) 1.25f else 1.0f,
            )
        )
    }

    private fun stepFloatingPopups(dt: Float) {
        if (activePopups.isEmpty()) return
        val iter = activePopups.iterator()
        while (iter.hasNext()) {
            val f = iter.next()
            f.elapsedSec += dt
            val t = (f.elapsedSec / f.durationSec).coerceIn(0f, 1f)
            if (t >= 1f || !f.entity.valid) {
                destroyEntitySafely(f.entity)
                closeResourcesSafely(f.ownedResources)
                iter.remove()
            } else {
                val popCurve = if (t < 0.2f) 0.65f + (t / 0.2f) * 0.45f else 1.10f - ((t - 0.2f) / 0.8f) * 0.35f
                val s = f.baseScale * popCurve
                val y = f.startPos.y + t * 0.72f
                f.entity.components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(f.startPos.x, y, f.startPos.z))
                    setScaleVector(Vector3(s, s, s))
                }
            }
        }
    }

    private fun resolveMouthOriginAndForward(): Pair<Vector3, Vector3> {
        val hmdPose = runCatching { if (hmdStarted) hmdProvider?.latestData?.hmdPose else null }.getOrNull()
        if (hmdPose != null && isValidTrackingPos(hmdPose.position)) {
            val localHead = worldToRootLocal(hmdPose.position)
            val worldFwd = hmdPose.rotation.rotateVector(Vector3(0f, 0f, -1f))
            val worldDown = hmdPose.rotation.rotateVector(Vector3(0f, -1f, 0f))
            val localAhead = worldToRootLocal(
                Vector3(
                    hmdPose.position.x + worldFwd.x,
                    hmdPose.position.y + worldFwd.y,
                    hmdPose.position.z + worldFwd.z,
                ),
            )
            val localBelow = worldToRootLocal(
                Vector3(
                    hmdPose.position.x + worldDown.x,
                    hmdPose.position.y + worldDown.y,
                    hmdPose.position.z + worldDown.z,
                ),
            )
            val fwd = normalizeVector(
                Vector3(localAhead.x - localHead.x, localAhead.y - localHead.y, localAhead.z - localHead.z),
            )
            val down = normalizeVector(
                Vector3(localBelow.x - localHead.x, localBelow.y - localHead.y, localBelow.z - localHead.z),
            )
            val mouth = Vector3(
                localHead.x + down.x * MOUTH_DOWN_OFFSET_M + fwd.x * MOUTH_FORWARD_OFFSET_M,
                localHead.y + down.y * MOUTH_DOWN_OFFSET_M + fwd.y * MOUTH_FORWARD_OFFSET_M,
                localHead.z + down.z * MOUTH_DOWN_OFFSET_M + fwd.z * MOUTH_FORWARD_OFFSET_M,
            )
            return mouth to fwd
        }
        return Vector3(0f, 1.35f, -MOUTH_FORWARD_OFFSET_M) to Vector3(0f, 0f, -1f)
    }

    private fun startTrackingProvidersSafely() {
        runCatching {
            if (hmdProvider == null) hmdProvider = HMDTrackingProvider()
            if (!hmdStarted && hmdProvider?.supportState == DataProvider.SupportState.SUPPORTED) {
                hmdProvider?.start()
                hmdStarted = true
            }
        }
        runCatching {
            if (handProvider == null) handProvider = HandTrackingProvider()
            if (!handStarted && handProvider?.supportState == DataProvider.SupportState.SUPPORTED) {
                handProvider?.start()
                handStarted = true
            }
        }
        runCatching {
            if (controllerProvider == null) controllerProvider = ControllerTrackingProvider()
            if (!controllerStarted && controllerProvider?.supportState == DataProvider.SupportState.SUPPORTED) {
                controllerProvider?.start()
                controllerStarted = true
            }
        }
    }

    private fun stopTrackingProvidersSafely() {
        if (hmdStarted) {
            hmdStarted = false
            runCatching { hmdProvider?.stop() }
        }
        if (handStarted) {
            handStarted = false
            runCatching { handProvider?.stop() }
        }
        if (controllerStarted) {
            controllerStarted = false
            runCatching { controllerProvider?.stop() }
        }
        lastRightWandTipPos = null
        lastLeftWandTipPos = null
        trackedWandTipPos = null
    }

    private fun stopPlaneTrackingIfOwned() {
        if (startedPlaneTracking) {
            startedPlaneTracking = false
            runCatching { PlaneTrackingManager.stop() }
        }
    }

    private fun registerEnemyHierarchy(entity: Entity, enemyId: Long) {
        entityIdToEnemyId[entity.id] = enemyId
        runCatching {
            if (entity.valid) {
                for (child in entity.getChildren()) registerEnemyHierarchy(child, enemyId)
            }
        }
    }

    private fun unregisterEnemyHierarchy(entity: Entity) {
        entityIdToEnemyId.remove(entity.id)
        runCatching {
            if (entity.valid) {
                for (child in entity.getChildren()) unregisterEnemyHierarchy(child)
            }
        }
    }

    private fun resolveEnemyId(entity: Entity): Long? {
        var cur: Entity? = entity
        var depth = 0
        while (cur != null && depth < 12) {
            entityIdToEnemyId[cur.id]?.let { return it }
            cur = runCatching { if (cur!!.valid) cur!!.getParent() else null }.getOrNull()
            depth++
        }
        return null
    }

    private fun spawnFieldProp(kind: AlphabetPropKind, lateralM: Float, distM: Float) {
        clearFieldProp()
        if (!rootEntity.valid) return
        val propId = nextFieldPropId++
        val handle = VoiceDefenseVisualFactory.createPropVisual(
            propId = propId,
            kind = kind,
            modelLib = modelLib,
        )
        if (handle.rootEntity.valid) {
            handle.rootEntity.components.get<TransformComponent>()?.apply {
                setPosition(laneWorldFloorPos(lateralM, distM, 0.04f))
                setEulerAngles(EulerAngles(0f, arenaYawDeg, 0f))
            }
            rootEntity.addChild(handle.rootEntity)
            registerPropHierarchy(handle.rootEntity, propId)
            activeFieldProp = ActiveFieldProp(
                id = propId,
                kind = kind,
                handle = handle,
                lateralM = lateralM,
                distM = distM,
            )
            spawnShockwaveRing(
                position = laneWorldFloorPos(lateralM, distM, 0.10f),
                color = COLOR_CYAN_GLOW,
                maxScale = 1.9f,
            )
            syncAsrHotwords()
        } else {
            handle.release()
        }
    }

    private fun stepActiveFieldProp(elapsedSec: Float) {
        val prop = activeFieldProp ?: return
        if (!prop.handle.rootEntity.valid) return
        val bobY = 0.06f + 0.035f * sin(elapsedSec * 3.2f)
        val yaw = arenaYawDeg + sin(elapsedSec * 1.8f) * 16f
        prop.handle.rootEntity.components.get<TransformComponent>()?.apply {
            setPosition(laneWorldFloorPos(prop.lateralM, prop.distM, bobY))
            setEulerAngles(EulerAngles(0f, yaw, 0f))
        }
    }

    private fun clearFieldProp() {
        activeFieldProp?.let { prop ->
            unregisterPropHierarchy(prop.handle.rootEntity)
            prop.handle.release()
        }
        activeFieldProp = null
        entityIdToPropId.clear()
        syncAsrHotwords()
    }

    private fun activateFieldProp(spokenScale: Float) {
        val prop = activeFieldProp ?: return
        val center = laneWorldFloorPos(prop.lateralM, prop.distM, 0.35f)
        clearFieldProp()
        propSpawnCooldownSec = 11.5f

        val isCritVfx = spokenScale >= VoiceDefenseEngine.CRIT_SCALE_THRESHOLD
        spawnShockwaveRing(position = center, color = COLOR_GOLD_GLOW, maxScale = if (isCritVfx) 5.2f else 3.8f)
        spawnParticleBurst(
            center = center,
            count = 16,
            palette = listOf(COLOR_GOLD_GLOW, COLOR_CYAN_GLOW, COLOR_NEON_PINK),
            useShards = true,
            speedMin = 1.6f,
            speedMax = 4.0f,
            upwardBias = 2.1f,
            gravity = 4.2f,
            durationSec = 0.65f,
            baseScale = 1.15f,
        )
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playDefenseLaunch(true)
        }

        if (isDuelRun) {
            val profile = duelEngine.currentCharacter
            val statusMsg = when (prop.kind) {
                AlphabetPropKind.BARREL -> {
                    "💥 油桶爆裂！"
                }
                AlphabetPropKind.HOURGLASS -> {
                    duelEngine.freezeSec = 5.0f
                    "⏳ 时停沙漏触发！进度条流速减缓 5 秒"
                }
                AlphabetPropKind.MEDKIT -> {
                    val healed = duelEngine.healPlayer(25)
                    if (healed > 0) {
                        "🩹 急救医疗箱！我方 HP +$healed（${duelEngine.playerHp}/${duelEngine.playerMaxHp}）"
                    } else {
                        duelEngine.addBonusScore(150)
                        "🩹 满血拾取医疗箱，奖励 +150 分！"
                    }
                }
                AlphabetPropKind.EMP -> {
                    duelEngine.extendTurnTime(3.0f)
                    duelPoseOverride = DuelCharacterPose.HIT
                    duelPoseOverrideSec = 0.65f
                    duelStandee?.setPose(DuelCharacterPose.HIT)
                    val isDamagedEmp = duelEngine.isArmorBroken
                    playDuelVocalReaction(
                        characterId = profile.id,
                        sfxEvent = if (isDamagedEmp) DuelVoiceEvent.SFX_HIT_DAMAGED else DuelVoiceEvent.SFX_HIT,
                        followUpEvent = if (isDamagedEmp) DuelVoiceEvent.HIT_DAMAGED else DuelVoiceEvent.HIT,
                        forceFollowUp = false,
                    )
                    "⚡ 电磁脉冲！震慑 ${profile.nameZh}，倒计时 +3.0 秒"
                }
                AlphabetPropKind.AMMO -> {
                    duelEngine.powerCritNext = true
                    "🔋 能量弹药装填！下次词咒策反必定暴击 (-${DuelOrbEngine.CRIT_ORB_DAMAGE} HP)"
                }
            }
            syncHud(force = true, bannerOverride = statusMsg)
            return
        }

        val statusMsg = when (prop.kind) {
            AlphabetPropKind.HOURGLASS -> {
                defenseSlowMoSec = 5.0f
                "⏳ 时停沙漏！使魔减速且魔法师暂停召唤 5 秒"
            }
            AlphabetPropKind.MEDKIT -> {
                if (engine.healOneLife()) {
                    refreshHeartGemsVisibility()
                    "🩹 治愈圣箱！恢复 1 颗红心防线生命"
                } else {
                    engine.grantBonusScore(10)
                    "🩹 满血拾取治愈圣箱，额外奖励 +10 分！"
                }
            }
            AlphabetPropKind.EMP -> {
                defenseStunSec = 2.5f
                val stunned = engine.triggerEmpStun()
                for (id in stunned) {
                    enemyVisuals[id]?.modelInstance?.playOneShot("Hit")
                }
                "⚡ 魔力脉冲！全场使魔定身震晕 2.5 秒"
            }
            else -> "✨ 魔法道具已触发！"
        }
        syncHud(force = true, bannerOverride = statusMsg)
    }

    private fun registerPropHierarchy(entity: Entity, propId: Long) {
        entityIdToPropId[entity.id] = propId
        runCatching {
            if (entity.valid) {
                for (child in entity.getChildren()) registerPropHierarchy(child, propId)
            }
        }
    }

    private fun unregisterPropHierarchy(entity: Entity) {
        entityIdToPropId.remove(entity.id)
        runCatching {
            if (entity.valid) {
                for (child in entity.getChildren()) unregisterPropHierarchy(child)
            }
        }
    }

    private fun resolvePropId(entity: Entity): Long? {
        var cur: Entity? = entity
        var depth = 0
        while (cur != null && depth < 12) {
            entityIdToPropId[cur.id]?.let { return it }
            cur = runCatching { if (cur!!.valid) cur!!.getParent() else null }.getOrNull()
            depth++
        }
        return null
    }

    private enum class HiddenCurseType(
        val labelZh: String,
        val durationSec: Float,
        val damage: Int,
        val instantKill: Boolean,
        val outerColor: Color4,
        val coreColor: Color4,
    ) {
        AVADA_KEDAVRA(
            labelZh = "⚡ 阿瓦达索命！",
            durationSec = 3.0f,
            damage = 9999,
            instantKill = true,
            outerColor = Color4(0.08f, 1.00f, 0.30f, 1f),
            coreColor = Color4(0.82f, 1.00f, 0.86f, 1f),
        ),
        CRUCIO(
            labelZh = "⚡ 钻心剜骨！",
            durationSec = 0.95f,
            damage = 65,
            instantKill = false,
            outerColor = Color4(1.00f, 0.14f, 0.24f, 1f),
            coreColor = Color4(1.00f, 0.80f, 0.82f, 1f),
        ),
        STUPEFY(
            labelZh = "⚡ 昏昏倒地！",
            durationSec = 0.65f,
            damage = 45,
            instantKill = false,
            outerColor = Color4(1.00f, 0.42f, 0.18f, 1f),
            coreColor = Color4(1.00f, 0.94f, 0.72f, 1f),
        ),
        EXPELLIARMUS(
            labelZh = "⚡ 除你武器！",
            durationSec = 0.55f,
            damage = 35,
            instantKill = false,
            outerColor = Color4(1.00f, 0.24f, 0.42f, 1f),
            coreColor = Color4(1.00f, 0.90f, 0.92f, 1f),
        ),
    }

    private var activeCurseJob: Job? = null
    private val curseBoltEntities = ArrayList<Entity>()
    private val curseBoltResources = ArrayList<Resource>()

    // Real-time physical wand-tip tracking (stick axis: littleProximal -> indexProximal, +30cm) + test orb
    private var trackedWandTipPos: Vector3? = null
    private var lastRightWandTipPos: Vector3? = null
    private var lastLeftWandTipPos: Vector3? = null
    private var activeWandHandSide: Int = 1 // 1 = right, -1 = left
    private var lastWandFlickWallMs: Long = 0L
    private var pendingArmedCurse: HiddenCurseType? = null
    private var pendingArmedCurseExpireMs: Long = 0L
    private var wandTipDebugEntity: Entity? = null
    private var wandTipDebugMat: UnlitMaterial? = null
    private val wandTipDebugResources = ArrayList<Resource>()

    private fun computeHandWandTipLocal(hand: HandPose?): Vector3? {
        if (hand == null) return null
        val palmWorld = hand.joint(HandJoint.Index.PALM)?.position?.takeIf { isValidTrackingPos(it) } ?: return null
        val indexWorld = hand.joint(HandJoint.Index.INDEX_PROXIMAL)?.position?.takeIf { isValidTrackingPos(it) }
            ?: hand.joint(HandJoint.Index.INDEX_METACARPAL)?.position?.takeIf { isValidTrackingPos(it) }
            ?: return null
        val littleWorld = hand.joint(HandJoint.Index.LITTLE_PROXIMAL)?.position?.takeIf { isValidTrackingPos(it) }
            ?: hand.joint(HandJoint.Index.LITTLE_METACARPAL)?.position?.takeIf { isValidTrackingPos(it) }
            ?: return null

        val palm = worldToRootLocal(palmWorld)
        val indexP = worldToRootLocal(indexWorld)
        val littleP = worldToRootLocal(littleWorld)
        // Real wand held in fist runs from pinky-side palm (littleP) out through thumb/index web (indexP)
        val axis = normalizeVector(
            Vector3(indexP.x - littleP.x, indexP.y - littleP.y, indexP.z - littleP.z),
        )
        val gripOrigin = Vector3(
            palm.x + (indexP.x - palm.x) * 0.45f,
            palm.y + (indexP.y - palm.y) * 0.45f,
            palm.z + (indexP.z - palm.z) * 0.45f,
        )
        return Vector3(
            gripOrigin.x + axis.x * WAND_TIP_EXTENSION_M,
            gripOrigin.y + axis.y * WAND_TIP_EXTENSION_M,
            gripOrigin.z + axis.z * WAND_TIP_EXTENSION_M,
        )
    }

    private fun computeControllerWandTipLocal(rightPreferred: Boolean): Pair<Vector3, Int>? {
        val ctrls = runCatching { if (controllerStarted) controllerProvider?.latestData else null }.getOrNull() ?: return null
        val ordered = listOf(ctrls.right to 1)
        for ((ctrl, side) in ordered) {
            val pos = ctrl?.position ?: continue
            if (!isValidTrackingPos(pos)) continue
            val fwd = ctrl.rotation.rotateVector(Vector3(0f, 0f, -1f))
            val tipWorld = Vector3(
                pos.x + fwd.x * 0.28f,
                pos.y + fwd.y * 0.28f,
                pos.z + fwd.z * 0.28f,
            )
            return worldToRootLocal(tipWorld) to side
        }
        return null
    }

    private fun ensureWandTipDebugOrb() {
        // Pure-color wand tip debug orb removed for production; trackedWandTipPos math remains active.
    }

    private fun destroyWandTipDebugOrb() {
        wandTipDebugEntity?.let { ent ->
            runCatching {
                if (ent.valid) {
                    ent.removeFromParent()
                    ent.destroy(true)
                }
            }
        }
        wandTipDebugEntity = null
        wandTipDebugMat = null
        wandTipDebugResources.asReversed().forEach { res -> runCatching { if (res.valid) res.close() } }
        wandTipDebugResources.clear()
    }

    private fun updateWandTipTracking(dt: Float) {
        if (!active || !isDuelRun || duelEngine.phase != VoiceDefensePhase.PLAYING) {
            wandTipDebugEntity?.takeIf { it.valid }?.enabled = false
            pendingArmedCurse = null
            return
        }
        val nowMs = SystemClock.elapsedRealtime()
        val safeDt = dt.coerceIn(0.008f, 0.08f)

        val hands = runCatching { if (handStarted) handProvider?.latestData else null }.getOrNull()
        val rightTip = computeHandWandTipLocal(hands?.right)
        val leftTip = computeHandWandTipLocal(hands?.left)

        var flickDetectedSide = 0
        if (rightTip != null) {
            val prev = lastRightWandTipPos
            if (prev != null) {
                val dx = rightTip.x - prev.x
                val dy = rightTip.y - prev.y
                val dz = rightTip.z - prev.z
                val speed = sqrt(dx * dx + dy * dy + dz * dz) / safeDt
                if (speed >= WAND_FLICK_SPEED_MPS) {
                    flickDetectedSide = 1
                }
            }
            lastRightWandTipPos = rightTip
        } else {
            lastRightWandTipPos = null
        }

        lastLeftWandTipPos = null
        activeWandHandSide = 1

        val resolvedTip: Vector3? = if (rightTip != null) {
            rightTip
        } else {
            val ctrlRes = computeControllerWandTipLocal(rightPreferred = true)
            if (ctrlRes != null) {
                val (cTip, _) = ctrlRes
                val prev = lastRightWandTipPos
                if (prev != null) {
                    val dx = cTip.x - prev.x
                    val dy = cTip.y - prev.y
                    val dz = cTip.z - prev.z
                    val speed = sqrt(dx * dx + dy * dy + dz * dz) / safeDt
                    if (speed >= WAND_FLICK_SPEED_MPS) {
                        flickDetectedSide = 1
                    }
                }
                lastRightWandTipPos = cTip
                cTip
            } else {
                null
            }
        }

        if (resolvedTip != null) {
            trackedWandTipPos = resolvedTip
        }
        if (flickDetectedSide != 0) {
            lastWandFlickWallMs = nowMs
        }

        // Render live 3D debug sphere at the computed wand tip for user calibration & testing
        ensureWandTipDebugOrb()
        val debugOrb = wandTipDebugEntity?.takeIf { it.valid }
        if (debugOrb != null) {
            if (resolvedTip != null) {
                debugOrb.enabled = true
                val armed = pendingArmedCurse != null
                val s = if (armed) 1.55f + 0.25f * sin(nowMs * 0.018).toFloat() else 1.0f
                debugOrb.components.get<TransformComponent>()?.apply {
                    setPosition(resolvedTip)
                    setScaleVector(Vector3(s, s, s))
                }
                wandTipDebugMat?.takeIf { it.valid }?.setBaseColor(
                    if (armed) Color4(0.10f, 1.00f, 0.28f, 1f) else Color4(0.22f, 0.96f, 0.72f, 1f),
                )
            } else {
                debugOrb.enabled = false
            }
        }

        // Trigger armed hidden curse the moment a hand flick is detected
        val armedCurse = pendingArmedCurse
        if (armedCurse != null) {
            if (nowMs > pendingArmedCurseExpireMs) {
                pendingArmedCurse = null
            } else if (flickDetectedSide != 0 && activeCurseJob?.isActive != true) {
                pendingArmedCurse = null
                castHiddenHarryPotterCurse(armedCurse)
            }
        }
    }

    private fun armOrCastHiddenCurse(curse: HiddenCurseType) {
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastWandFlickWallMs <= 500L) {
            pendingArmedCurse = null
            castHiddenHarryPotterCurse(curse)
        } else {
            pendingArmedCurse = curse
            pendingArmedCurseExpireMs = nowMs + 3500L
            syncHud(
                force = true,
                bannerOverride = "✨ ${curse.labelZh} 蓄势完毕！甩动手腕立即释放！",
            )
        }
    }

    private fun detectHiddenHarryPotterCurse(rawText: String): HiddenCurseType? {
        val norm = rawText.trim().lowercase(java.util.Locale.ROOT)
        if (norm.isEmpty()) return null
        val compact = norm.replace(Regex("[^a-z\\u4e00-\\u9fa5]"), "")
        return when {
            compact.contains("avadakedavra") ||
                compact.contains("avada") ||
                compact.contains("kedavra") ||
                compact.contains("awada") ||
                compact.contains("阿瓦达") ||
                compact.contains("索命") -> HiddenCurseType.AVADA_KEDAVRA

            compact.contains("crucio") ||
                compact.contains("钻心") ||
                compact.contains("腕骨") ||
                compact.contains("剜骨") -> HiddenCurseType.CRUCIO

            compact.contains("stupefy") ||
                compact.contains("昏昏倒地") ||
                compact.contains("昏倒") -> HiddenCurseType.STUPEFY

            compact.contains("expelliarmus") ||
                compact.contains("除你武器") ||
                compact.contains("除武器") -> HiddenCurseType.EXPELLIARMUS

            else -> null
        }
    }

    private fun resolveWandOriginPos(): Vector3 {
        trackedWandTipPos?.let { return it }
        val hmdPose = runCatching { if (hmdStarted) hmdProvider?.latestData?.hmdPose else null }.getOrNull()
        if (hmdPose != null && isValidTrackingPos(hmdPose.position)) {
            val worldFwd = hmdPose.rotation.rotateVector(Vector3(0f, 0f, -1f))
            val worldRight = hmdPose.rotation.rotateVector(Vector3(1f, 0f, 0f))
            val worldDown = hmdPose.rotation.rotateVector(Vector3(0f, -1f, 0f))
            val wandWorld = Vector3(
                hmdPose.position.x + worldRight.x * 0.24f + worldDown.x * 0.14f + worldFwd.x * 0.34f,
                hmdPose.position.y + worldRight.y * 0.24f + worldDown.y * 0.14f + worldFwd.y * 0.34f,
                hmdPose.position.z + worldRight.z * 0.24f + worldDown.z * 0.14f + worldFwd.z * 0.34f,
            )
            return worldToRootLocal(wandWorld)
        }
        return Vector3(0.24f, 1.38f, -0.34f)
    }

    private fun clearCurseLightning() {
        pendingArmedCurse = null
        activeCurseJob?.cancel()
        activeCurseJob = null
        for (ent in curseBoltEntities) {
            runCatching {
                if (ent.valid) {
                    ent.removeFromParent()
                    ent.destroy(true)
                }
            }
        }
        curseBoltEntities.clear()
        curseBoltResources.asReversed().forEach { res -> runCatching { if (res.valid) res.close() } }
        curseBoltResources.clear()
    }

    private fun color4ToArgb(c: Color4, alpha: Int): Int {
        val r = (c.red.coerceIn(0f, 1f) * 255f).toInt()
        val g = (c.green.coerceIn(0f, 1f) * 255f).toInt()
        val b = (c.blue.coerceIn(0f, 1f) * 255f).toInt()
        return android.graphics.Color.argb(alpha.coerceIn(0, 255), r, g, b)
    }

    private fun createCurseCrossBeamMesh(): MeshResource {
        val positions = listOf(
            // Plane 1: vertical YZ quad along Z [-0.5, +0.5], width Y [-0.5, +0.5]
            Vector3(0f, -0.5f, -0.5f),
            Vector3(0f, +0.5f, -0.5f),
            Vector3(0f, +0.5f, +0.5f),
            Vector3(0f, -0.5f, +0.5f),
            // Plane 2: horizontal XZ quad along Z [-0.5, +0.5], width X [-0.5, +0.5]
            Vector3(-0.5f, 0f, -0.5f),
            Vector3(+0.5f, 0f, -0.5f),
            Vector3(+0.5f, 0f, +0.5f),
            Vector3(-0.5f, 0f, +0.5f),
        )
        val normals = listOf(
            Vector3(1f, 0f, 0f), Vector3(1f, 0f, 0f), Vector3(1f, 0f, 0f), Vector3(1f, 0f, 0f),
            Vector3(0f, 1f, 0f), Vector3(0f, 1f, 0f), Vector3(0f, 1f, 0f), Vector3(0f, 1f, 0f),
        )
        val uvs = listOf(
            Vector2(0f, 0f), Vector2(1f, 0f), Vector2(1f, 1f), Vector2(0f, 1f),
            Vector2(0f, 0f), Vector2(1f, 0f), Vector2(1f, 1f), Vector2(0f, 1f),
        )
        val indices = listOf(
            0, 1, 2, 0, 2, 3,
            4, 5, 6, 4, 6, 7,
        )
        val model = MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            uv0 = uvs,
        )
        return MeshResource.createWithMeshModel(model = model, bounds = null, name = "curse_cross_beam_mesh")
    }

    private fun createCurseUnitQuadMesh(): MeshResource {
        val positions = listOf(
            Vector3(-0.5f, -0.5f, 0f),
            Vector3(+0.5f, -0.5f, 0f),
            Vector3(+0.5f, +0.5f, 0f),
            Vector3(-0.5f, +0.5f, 0f),
        )
        val normals = List(4) { Vector3(0f, 0f, 1f) }
        val uvs = listOf(
            Vector2(0f, 1f),
            Vector2(1f, 1f),
            Vector2(1f, 0f),
            Vector2(0f, 0f),
        )
        val indices = listOf(0, 1, 2, 0, 2, 3)
        val model = MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            uv0 = uvs,
        )
        return MeshResource.createWithMeshModel(model = model, bounds = null, name = "curse_unit_quad_mesh")
    }

    private fun createCurseBeamTexture(outerColor: Color4, coreColor: Color4): TextureResource {
        val w = 128
        val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(
                    color4ToArgb(outerColor, 0),
                    color4ToArgb(outerColor, 72),
                    color4ToArgb(outerColor, 205),
                    color4ToArgb(coreColor, 255),
                    android.graphics.Color.argb(255, 255, 255, 255),
                    color4ToArgb(coreColor, 255),
                    color4ToArgb(outerColor, 205),
                    color4ToArgb(outerColor, 72),
                    color4ToArgb(outerColor, 0),
                ),
                floatArrayOf(0f, 0.16f, 0.34f, 0.45f, 0.50f, 0.55f, 0.66f, 0.84f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        val tex = TextureResource(
            bmp,
            TextureCreateOption().apply {
                this.name = "curse_soft_beam_tex"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.NONE
            },
        )
        bmp.recycle()
        return tex
    }

    private fun createCurseMagicCircleTexture(outerColor: Color4, coreColor: Color4): TextureResource {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size * 0.5f
        val cy = size * 0.5f
        val maxR = size * 0.48f

        // Soft outer radial bloom
        val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, maxR,
                intArrayOf(
                    color4ToArgb(coreColor, 95),
                    color4ToArgb(outerColor, 75),
                    color4ToArgb(outerColor, 0),
                ),
                floatArrayOf(0.0f, 0.58f, 1.0f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, maxR, bloomPaint)

        // Concentric glowing rings
        val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f
            color = color4ToArgb(outerColor, 235)
        }
        canvas.drawCircle(cx, cy, maxR * 0.86f, outerRingPaint)
        outerRingPaint.strokeWidth = 3.5f
        outerRingPaint.color = color4ToArgb(coreColor, 245)
        canvas.drawCircle(cx, cy, maxR * 0.86f, outerRingPaint)
        canvas.drawCircle(cx, cy, maxR * 0.64f, outerRingPaint)

        // Arcane hexagram (two opposing equilateral triangles)
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            color = color4ToArgb(coreColor, 235)
        }
        val starR = maxR * 0.78f
        for (tri in 0 until 2) {
            val baseAngle = tri * 60.0
            val path = android.graphics.Path()
            for (v in 0 until 3) {
                val a = Math.toRadians(baseAngle + v * 120.0)
                val px = cx + (cos(a) * starR).toFloat()
                val py = cy + (sin(a) * starR).toFloat()
                if (v == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            canvas.drawPath(path, starPaint)
        }

        // 12 radial rune tick marks between outer and inner ring
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = android.graphics.Color.argb(240, 255, 255, 255)
        }
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val x0 = cx + (cos(a) * maxR * 0.66f).toFloat()
            val y0 = cy + (sin(a) * maxR * 0.66f).toFloat()
            val x1 = cx + (cos(a) * maxR * 0.84f).toFloat()
            val y1 = cy + (sin(a) * maxR * 0.84f).toFloat()
            canvas.drawLine(x0, y0, x1, y1, tickPaint)
        }

        val tex = TextureResource(
            bmp,
            TextureCreateOption().apply {
                this.name = "curse_magic_circle_tex"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.NONE
            },
        )
        bmp.recycle()
        return tex
    }

    private fun createCurseRadialHaloTexture(outerColor: Color4, coreColor: Color4): TextureResource {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size * 0.5f
        val cy = size * 0.5f
        val maxR = size * 0.49f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, maxR,
                intArrayOf(
                    android.graphics.Color.argb(255, 255, 255, 255),
                    color4ToArgb(coreColor, 235),
                    color4ToArgb(outerColor, 145),
                    color4ToArgb(outerColor, 0),
                ),
                floatArrayOf(0.0f, 0.24f, 0.58f, 1.0f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, maxR, paint)
        val tex = TextureResource(
            bmp,
            TextureCreateOption().apply {
                this.name = "curse_radial_halo_tex"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.NONE
            },
        )
        bmp.recycle()
        return tex
    }

    private fun castHiddenHarryPotterCurse(curse: HiddenCurseType) {
        clearCurseLightning()
        if (!rootEntity.valid || duelEngine.phase != VoiceDefensePhase.PLAYING) return
        val profile = duelEngine.currentCharacter
        val hitCenter = laneWorldFloorPos(0f, DUEL_STANDEE_DIST_M - 0.12f, DUEL_PEDESTAL_HEIGHT_M + 1.05f)
        val initialHp = duelEngine.enemyHp
        val maxHp = duelEngine.enemyMaxHp.coerceAtLeast(1)

        if (curse.instantKill) {
            duelEngine.freezeSec = curse.durationSec + 1.0f
            clearDuelOrbsOnly()
            syncAsrHotwords()
        } else {
            duelEngine.extendTurnTime(2.5f)
        }

        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playDefenseLaunch(true)
            store.audioEngine.playDefenseHit(true, duelStandee?.rootEntity, 10)
        }

        // Multi-layer volumetric magic spell VFX:
        // 1) Cross-quad feathered Gaussian beam (white-hot core -> spell aura -> soft alpha fade)
        // 2) Rotating arcane rune circle + soft radial flare at wand muzzle & opponent impact
        // 3) 3 energy pulse rings surging forward along the beam
        // 4) 2 smooth phase-driven helical plasma arcs wrapping the main beam
        val crossBeamMesh = createCurseCrossBeamMesh().also { curseBoltResources.add(it) }
        val unitQuadMesh = createCurseUnitQuadMesh().also { curseBoltResources.add(it) }
        val beamTex = createCurseBeamTexture(curse.outerColor, curse.coreColor).also { curseBoltResources.add(it) }
        val haloTex = createCurseRadialHaloTexture(curse.outerColor, curse.coreColor).also { curseBoltResources.add(it) }

        val clampSampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        fun makeAdditiveUnlit(tex: TextureResource): UnlitMaterial =
            UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(Color4.WHITE)
                setBaseColorTextureParameter(MaterialTextureParameter(tex, clampSampler))
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setApplyToneMapping(false)
            }.also { curseBoltResources.add(it) }

        val beamMat = makeAdditiveUnlit(beamTex)
        val haloMat = makeAdditiveUnlit(haloTex)

        val mainBeamOuter = ModelEntity(crossBeamMesh, beamMat).apply { setName("curse_main_beam_outer") }
        val mainBeamCore = ModelEntity(crossBeamMesh, beamMat).apply { setName("curse_main_beam_core") }
        val muzzleHalo = ModelEntity(unitQuadMesh, haloMat).apply { setName("curse_muzzle_halo") }
        val impactHalo = ModelEntity(unitQuadMesh, haloMat).apply { setName("curse_impact_halo") }
        listOf(mainBeamOuter, mainBeamCore, muzzleHalo, impactHalo).forEach {
            rootEntity.addChild(it)
            curseBoltEntities.add(it)
        }

        val helixSegsPerStrand = 9
        val helixStrands = 2
        val helixSegEntities = ArrayList<Entity>(helixSegsPerStrand * helixStrands)
        for (i in 0 until helixSegsPerStrand * helixStrands) {
            val segEnt = ModelEntity(crossBeamMesh, beamMat).apply { setName("curse_helix_seg_$i") }
            rootEntity.addChild(segEnt)
            curseBoltEntities.add(segEnt)
            helixSegEntities.add(segEnt)
        }

        val outerBeamWidth = if (curse.instantKill) 0.34f else 0.22f
        val coreBeamWidth = if (curse.instantKill) 0.14f else 0.095f
        val helixWidth = if (curse.instantKill) 0.072f else 0.052f
        val helixRadius = if (curse.instantKill) 0.14f else 0.095f

        duelPoseOverride = DuelCharacterPose.HIT
        duelPoseOverrideSec = curse.durationSec + 0.4f
        duelStandee?.setPose(DuelCharacterPose.HIT)
        playDuelVocalReaction(
            characterId = profile.id,
            sfxEvent = DuelVoiceEvent.SFX_HIT_DAMAGED,
            followUpEvent = DuelVoiceEvent.HIT_DAMAGED,
            forceFollowUp = true,
        )
        syncHud(
            force = true,
            bannerOverride = "${curse.labelZh} 禁咒魔光直击 ${profile.nameZh}！",
        )

        activeCurseJob = scope.launch(Dispatchers.Main.immediate) {
            val totalMs = (curse.durationSec * 1000f).toLong().coerceAtLeast(300L)
            val startWallMs = SystemClock.elapsedRealtime()
            val stepMs = 16L
            var lastSparkWallMs = startWallMs
            var lastHpUiWallMs = 0L
            var armorBrokenMidCurse = false

            while (!disposed && active && isDuelRun) {
                val nowWallMs = SystemClock.elapsedRealtime()
                val elapsedMs = nowWallMs - startWallMs
                if (elapsedMs >= totalMs) break
                val elapsedSec = elapsedMs / 1000f
                val frac = (elapsedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                // Smooth ramp-in (first 12%) and fade-out (last 18%) so beam swells & dissolves gracefully
                val envScale = when {
                    frac < 0.12f -> (frac / 0.12f).coerceIn(0.15f, 1f)
                    frac > 0.82f -> ((1f - frac) / 0.18f).coerceIn(0.05f, 1f)
                    else -> 1f
                }

                val startPos = resolveWandOriginPos()
                val dirX = hitCenter.x - startPos.x
                val dirY = hitCenter.y - startPos.y
                val dirZ = hitCenter.z - startPos.z
                val totalLen = sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ).coerceAtLeast(0.05f)
                val fx = dirX / totalLen
                val fy = dirY / totalLen
                val fz = dirZ / totalLen

                // Orthonormal basis (right, up) perpendicular to beam direction
                val rxRaw = -fz
                val rzRaw = fx
                val rLen = sqrt(rxRaw * rxRaw + rzRaw * rzRaw).coerceAtLeast(1e-4f)
                val rx = rxRaw / rLen
                val rz = rzRaw / rLen
                val ux = fy * rz
                val uy = fz * rx - fx * rz
                val uz = -fy * rx

                val horizLen = sqrt(dirX * dirX + dirZ * dirZ).coerceAtLeast(1e-4f)
                val beamYaw = (atan2(dirX.toDouble(), dirZ.toDouble()) * 180.0 / PI).toFloat()
                val beamPitch = (-atan2(dirY.toDouble(), horizLen.toDouble()) * 180.0 / PI).toFloat()
                val beamMid = Vector3(
                    (startPos.x + hitCenter.x) * 0.5f,
                    (startPos.y + hitCenter.y) * 0.5f,
                    (startPos.z + hitCenter.z) * 0.5f,
                )
                val breath = 0.92f + 0.12f * sin(elapsedSec * 22f)
                val spinDeg = (elapsedSec * 220f) % 360f

                // 1) Main feathered volumetric cross-quad beam (outer aura + inner white-hot core)
                mainBeamOuter.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                    setPosition(beamMid)
                    setEulerAngles(EulerAngles(beamPitch, beamYaw, spinDeg * 0.35f))
                    setScaleVector(Vector3(outerBeamWidth * envScale * breath, outerBeamWidth * envScale * breath, totalLen))
                }
                mainBeamCore.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                    setPosition(beamMid)
                    setEulerAngles(EulerAngles(beamPitch, beamYaw, -spinDeg * 0.5f + 45f))
                    setScaleVector(Vector3(coreBeamWidth * envScale, coreBeamWidth * envScale, totalLen))
                }

                // 2) Soft radial flare at right-hand wand muzzle & opponent impact
                val muzzleHaloS = (if (curse.instantKill) 0.44f else 0.32f) * envScale * breath
                muzzleHalo.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                    setPosition(startPos)
                    setEulerAngles(EulerAngles(beamPitch, beamYaw, 0f))
                    setScaleVector(Vector3(muzzleHaloS, muzzleHaloS, 1f))
                }
                val impactHaloS = (if (curse.instantKill) 0.92f else 0.64f) * envScale * (0.90f + 0.16f * sin(elapsedSec * 26f))
                impactHalo.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                    setPosition(hitCenter)
                    setEulerAngles(EulerAngles(beamPitch, beamYaw, 0f))
                    setScaleVector(Vector3(impactHaloS, impactHaloS, 1f))
                }

                // 3) 2 smooth phase-driven helical plasma strands wrapping around the beam
                var segIdx = 0
                for (strand in 0 until helixStrands) {
                    val phaseBase = strand * PI.toFloat() - elapsedSec * 15f
                    var prevPt: Vector3? = null
                    for (s in 0..helixSegsPerStrand) {
                        val t = s.toFloat() / helixSegsPerStrand.toFloat()
                        val env = sin(t * PI).toFloat()
                        val ang = t * (4.0 * PI).toFloat() + phaseBase
                        val rad = helixRadius * env * envScale
                        val cx = cos(ang) * rad
                        val sy = sin(ang) * rad
                        val curPt = Vector3(
                            startPos.x + dirX * t + rx * cx + ux * sy,
                            startPos.y + dirY * t + uy * sy,
                            startPos.z + dirZ * t + rz * cx + uz * sy,
                        )
                        val p0 = prevPt
                        if (p0 != null && segIdx < helixSegEntities.size) {
                            val sdx = curPt.x - p0.x
                            val sdy = curPt.y - p0.y
                            val sdz = curPt.z - p0.z
                            val sLen = sqrt(sdx * sdx + sdy * sdy + sdz * sdz).coerceAtLeast(0.01f)
                            val sHoriz = sqrt(sdx * sdx + sdz * sdz).coerceAtLeast(1e-4f)
                            val sYaw = (atan2(sdx.toDouble(), sdz.toDouble()) * 180.0 / PI).toFloat()
                            val sPitch = (-atan2(sdy.toDouble(), sHoriz.toDouble()) * 180.0 / PI).toFloat()
                            val sMid = Vector3((p0.x + curPt.x) * 0.5f, (p0.y + curPt.y) * 0.5f, (p0.z + curPt.z) * 0.5f)
                            helixSegEntities[segIdx].takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                                setPosition(sMid)
                                setEulerAngles(EulerAngles(sPitch, sYaw, 0f))
                                setScaleVector(Vector3(helixWidth * envScale, helixWidth * envScale, sLen + 0.025f))
                            }
                            segIdx++
                        }
                        prevPt = curPt
                    }
                }

                if (curse.instantKill) {
                    if (nowWallMs - lastHpUiWallMs >= 120L) {
                        lastHpUiWallMs = nowWallMs
                        val visualHp = ((1f - frac) * initialHp).toInt().coerceAtLeast(0)
                        duelStandee?.updateOverheadHp(profile.nameZh, visualHp, maxHp, profile.isBoss, armorBrokenMidCurse)
                    }
                    if (!armorBrokenMidCurse && elapsedMs >= 1150L) {
                        armorBrokenMidCurse = true
                        duelStandee?.setDamaged(true)
                        duelStandee?.setPose(DuelCharacterPose.HIT)
                        if (latestState.settings.enableSpatialChimes) {
                            store.audioEngine.playDuelArmorBreak(duelStandee?.rootEntity)
                        }
                        playDuelVocalReaction(
                            characterId = profile.id,
                            sfxEvent = DuelVoiceEvent.SFX_HIT_DAMAGED,
                            followUpEvent = DuelVoiceEvent.ARMOR_BREAK,
                            forceFollowUp = true,
                        )
                        spawnShockwaveRing(position = hitCenter, color = curse.outerColor, maxScale = 5.2f)
                        spawnParticleBurst(
                            center = hitCenter,
                            count = 28,
                            palette = listOf(curse.outerColor, curse.coreColor, COLOR_NEON_PINK),
                            useShards = true,
                            speedMin = 2.0f,
                            speedMax = 4.8f,
                            upwardBias = 1.8f,
                            gravity = 3.5f,
                            durationSec = 0.80f,
                            baseScale = 1.35f,
                        )
                        spawnFloatingPopup(
                            text = "AVADA KEDAVRA!!",
                            startPos = Vector3(hitCenter.x, hitCenter.y + 0.72f, hitCenter.z),
                            isCrit = true,
                        )
                    }
                }

                if (nowWallMs - lastSparkWallMs >= 220L) {
                    lastSparkWallMs = nowWallMs
                    spawnShockwaveRing(position = hitCenter, color = curse.outerColor, maxScale = if (curse.instantKill) 4.0f else 2.6f)
                    spawnParticleBurst(
                        center = hitCenter,
                        count = if (curse.instantKill) 12 else 8,
                        palette = listOf(curse.outerColor, curse.coreColor),
                        useShards = true,
                        speedMin = 1.2f,
                        speedMax = 3.4f,
                        upwardBias = 1.2f,
                        gravity = 3.2f,
                        durationSec = 0.45f,
                        baseScale = 1.0f,
                    )
                    if (curse.instantKill && latestState.settings.enableSpatialChimes) {
                        store.audioEngine.playDefenseHit(true, duelStandee?.rootEntity, 8)
                    }
                }

                delay(stepMs)
            }

            for (ent in curseBoltEntities) {
                runCatching {
                    if (ent.valid) {
                        ent.removeFromParent()
                        ent.destroy(true)
                    }
                }
            }
            curseBoltEntities.clear()
            curseBoltResources.asReversed().forEach { res -> runCatching { if (res.valid) res.close() } }
            curseBoltResources.clear()
            activeCurseJob = null

            if (disposed || !active || !isDuelRun || duelEngine.phase != VoiceDefensePhase.PLAYING) return@launch

            val impact = duelEngine.applyDirectCurseDamage(
                damage = curse.damage,
                instantKill = curse.instantKill,
            )
            duelStandee?.updateOverheadHp(profile.nameZh, duelEngine.enemyHp, duelEngine.enemyMaxHp, profile.isBoss, duelEngine.isArmorBroken)
            if (duelEngine.score > runInitialBestScore) {
                brokeRecordThisRun = true
            }
            store.recordVoiceDefenseBest(duelEngine.difficulty, duelEngine.score, duelEngine.stageIndex)

            if (impact.armorBreakTriggered) {
                duelStandee?.setDamaged(true)
            }

            if (impact.enemyDefeated) {
                duelStandee?.setDamaged(true)
                duelPendingNextWaveSec = -1f
                duelPendingNextStageSec = 1.85f
                duelPoseOverride = DuelCharacterPose.DEFEAT
                duelPoseOverrideSec = 2.0f
                duelStandee?.setPose(DuelCharacterPose.DEFEAT)
                playDuelVocalReaction(
                    characterId = profile.id,
                    sfxEvent = DuelVoiceEvent.SFX_HIT_DAMAGED,
                    followUpEvent = DuelVoiceEvent.DEFEAT,
                    forceFollowUp = true,
                )
                duelPhaseTag = "🏆 K.O.！禁咒一击必杀"
                clearDuelOrbsOnly()
                spawnFireworkBurst(center = laneWorldFloorPos(0f, 3.3f, 2.2f), goldOnly = false)
                if (latestState.settings.enableSpatialChimes) {
                    playDuelStinger("duel_bgm/stinger_ko_victory.mp3")
                }
                syncHud(
                    force = true,
                    bannerOverride = "🏆 ${curse.labelZh} 一击必杀！${profile.nameZh} 已被彻底击溃！",
                )
            } else {
                if (curse == HiddenCurseType.EXPELLIARMUS) {
                    clearDuelOrbsOnly()
                    duelPendingNextWaveSec = 0.55f
                }
                syncHud(
                    force = true,
                    bannerOverride = "${curse.labelZh} 强行扣除 -${impact.damageApplied} HP！${profile.nameZh} 还剩 ${duelEngine.enemyHp}/${duelEngine.enemyMaxHp}",
                )
            }
        }
    }

    private fun clearEnemiesAndProjectiles() {
        clearCurseLightning()
        destroyWandTipDebugOrb()
        clearDuelVisual()
        clearFieldProp()
        for (mage in defenseMages.values) {
            mage.release()
        }
        defenseMages.clear()
        for (handle in enemyVisuals.values) {
            handle.release()
        }
        enemyVisuals.clear()
        entityIdToEnemyId.clear()

        for (b in activeBullets) {
            destroyEntitySafely(b.entity)
            closeResourcesSafely(b.ownedResources)
        }
        activeBullets.clear()

        for (r in activeRipples) {
            destroyEntitySafely(r.entity)
            runCatching { if (r.material.valid) r.material.close() }
        }
        activeRipples.clear()

        for (p in activeParticles) {
            destroyEntitySafely(p.entity)
            runCatching { if (p.material.valid) p.material.close() }
        }
        activeParticles.clear()

        for (f in activePopups) {
            destroyEntitySafely(f.entity)
            closeResourcesSafely(f.ownedResources)
        }
        activePopups.clear()
        alertedDangerEnemyIds.clear()
        lastDangerAlertMs = 0L
    }

    private fun closeResourcesSafely(resources: MutableList<Resource>) {
        for (res in resources) runCatching { if (res.valid) res.close() }
        resources.clear()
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

    private fun isValidTrackingPos(v: Vector3): Boolean =
        v.x.isFinite() && v.y.isFinite() && v.z.isFinite() && (v.x * v.x + v.y * v.y + v.z * v.z > 1e-4f)

    private fun normalizeVector(v: Vector3): Vector3 {
        val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(1e-5f)
        return Vector3(v.x / len, v.y / len, v.z / len)
    }

    companion object {
        private const val SPATIAL_DATA_PERMISSION = "com.picovr.permission.SPATIAL_DATA"
        private const val MOUTH_DOWN_OFFSET_M = 0.20f
        private const val MOUTH_FORWARD_OFFSET_M = 0.32f
        private const val DUEL_PEDESTAL_HEIGHT_M = 0.145f
        private const val DUEL_STANDEE_DIST_M = 3.30f
        private const val DUEL_ORB_RING_DIST_M = 2.48f
        private const val MAX_ACTIVE_PARTICLES = 64
        private const val MAX_ACTIVE_POPUPS = 6
        private val COLOR_GOLD_GLOW = Color4(0.95f, 0.72f, 0.22f, 1f)
        private val COLOR_CYAN_GLOW = Color4(0.28f, 0.84f, 0.98f, 1f)
        private val COLOR_NEON_PINK = Color4(0.98f, 0.26f, 0.56f, 1f)
        private val COLOR_RED_ALERT = Color4(1.0f, 0.22f, 0.22f, 1f)
        private val COLOR_SLATE_MOTE = Color4(0.68f, 0.74f, 0.84f, 1f)
        private const val WAND_TIP_EXTENSION_M = 0.30f
        private const val WAND_FLICK_SPEED_MPS = 0.85f
        private val HIDDEN_CURSE_HOTWORDS = listOf(
            "AVADA KEDAVRA",
            "AVADA",
            "STUPEFY",
            "CRUCIO",
            "EXPELLIARMUS",
        )
    }
}
