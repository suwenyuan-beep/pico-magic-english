package com.echoloci.spatial.scene

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import com.echoloci.spatial.audio.SherpaOnnxAsrEngine
import com.echoloci.spatial.audio.VoiceLoudnessMapper
import com.echoloci.spatial.audio.VoiceSoundTriggerGate
import com.echoloci.spatial.game.AgentEnemyRole
import com.echoloci.spatial.game.AgentFormationKind
import com.echoloci.spatial.game.AgentHeightTier
import com.echoloci.spatial.game.AgentMovementPattern
import com.echoloci.spatial.game.AgentProjectileType
import com.echoloci.spatial.game.AgentStageScheduler
import com.echoloci.spatial.game.AgentUltimatePhrase
import com.echoloci.spatial.game.AgentWordCard
import com.echoloci.spatial.game.AgentWordCardManager
import com.echoloci.spatial.game.FormationSlot
import com.echoloci.spatial.game.StageEventKind
import com.echoloci.spatial.game.VoiceAgentGameLogic
import com.echoloci.spatial.game.VoiceDefenseWordMatcher
import com.echoloci.spatial.game.WordHitResult
import com.echoloci.spatial.model.AgentBossBar
import com.echoloci.spatial.model.AgentWordCardUi
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.MagicPlayKind
import com.echoloci.spatial.model.ShadowingFontStyle
import com.echoloci.spatial.model.ShadowingTextDisplayMode
import com.echoloci.spatial.model.VoiceCannonLaunchMode
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.state.EchoLociStore
import com.echoloci.spatial.text3d.BuiltTextMesh
import com.echoloci.spatial.text3d.PreparedText3D
import com.echoloci.spatial.text3d.SpatialText3DMeshFactory
import com.echoloci.spatial.text3d.Text3DStyle
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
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
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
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
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Doraemon Kotodama-style offline Voice Cannon controller (`🧪 言灵弹射`).
 *
 * Streams live mic loudness + SenseVoice/Silero-VAD transcripts via [SherpaOnnxAsrEngine] only
 * while `AppScreen.VOICE_CANNON` is active, fires straight forward along [HMDTrackingProvider] head
 * gaze from the mouth, prepares lightweight extruded 3D text geometry off the main thread, scales
 * launched words dramatically (`0.58x..2.95x`) proportionally to vocal loudness, floats them in
 * 360° ISS-style 6-DOF weightless zero-G physics with real-time `dt`, and supports direct
 * hand/controller/gaze-flick swatting inside the room.
 */
class VoiceCannonController private constructor(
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
        setName("echoloci_voice_cannon_root")
    }

    private data class RoomBounds(
        val minY: Float = 0.02f,
        val maxY: Float? = null,
        val halfSpanXZ: Float = 3.20f,
    )

    private data class LaunchedWordBody(
        val displayText: String,
        val matchedWord: WordEntry?,
        val entity: Entity,
        val ownedResources: MutableList<Resource>,
        val halfW: Float,
        val halfH: Float,
        val halfD: Float,
        var x: Float,
        var y: Float,
        var z: Float,
        var vx: Float,
        var vy: Float,
        var vz: Float,
        var ageSec: Float,
        val growDurationSec: Float = GROW_DURATION_SEC,
        val startScale: Float = LAUNCH_START_SCALE,
        val targetScale: Float,
        var currentScale: Float,
        var pitchDeg: Float = 0f,
        var yawDeg: Float,
        var rollDeg: Float = 0f,
        var angVelPitch: Float = 0f,
        var angVelYaw: Float = 0f,
        var angVelRoll: Float = 0f,
        var bobPhase: Float,
        var tapPulseSec: Float = 0f,
        var lastBounceMs: Long = 0L,
        var lastSwatMs: Long = 0L,
        val isRapidLetter: Boolean = false,
        val isToyOrBalloon: Boolean = false,
        val isAgentBullet: Boolean = false,
        val isAgentCardCannon: Boolean = false,
        var isAgentFloatingIdle: Boolean = false,
        var isGravityCaptured: Boolean = false,
        var isGravityBlasted: Boolean = false,
        var floatingAgeSec: Float = 0f,
        val agentDamage: Int = 1,
        val spokenWords: List<String> = emptyList(),
        var shatterAfterSec: Float = -1f,
        var shatterLetters: String = "",
        val transform: TransformComponent? = entity.components.get<TransformComponent>(),
        var alive: Boolean = true,
    )

    private data class TrackedSwatter(
        val id: String,
        val radiusM: Float,
        var lastPos: Vector3? = null,
        var smoothVel: Vector3 = Vector3.ZERO,
        var validFrames: Int = 0,
    )

    private data class ShockwaveRing(
        val entity: Entity,
        val material: UnlitMaterial,
        var elapsedSec: Float = 0f,
        val durationSec: Float = SHOCKWAVE_DURATION_SEC,
    )

    private sealed class PreparedWordVisual(
        val matched: WordEntry?,
        val isMatchedEn: Boolean,
    ) {
        class Extruded(
            matched: WordEntry?,
            isMatchedEn: Boolean,
            val prepared: PreparedText3D?,
            val withBackdrop: Boolean,
        ) : PreparedWordVisual(matched, isMatchedEn)

        class FlatCard(
            matched: WordEntry?,
            isMatchedEn: Boolean,
            val bitmap: Bitmap,
            val widthM: Float,
            val heightM: Float,
        ) : PreparedWordVisual(matched, isMatchedEn)

        class LayeredPlanes(
            matched: WordEntry?,
            isMatchedEn: Boolean,
            val bitmaps: List<Bitmap>,
            val widthM: Float,
            val heightM: Float,
        ) : PreparedWordVisual(matched, isMatchedEn)
    }

    private val alphabetLib = VoiceDefenseModelLibrary(context)
    private var alphabetLibPreloaded = false

    @Volatile
    private var activeAgentWords: Set<String> = emptySet()

    @Volatile
    private var activeAgentLetters: Set<Char> = emptySet()

    private var hmdProvider: HMDTrackingProvider? = null
    private var hmdStarted = false
    private var handProvider: HandTrackingProvider? = null
    private var handStarted = false
    private var handTrackingRetryAccumSec = 0f
    private var handNoDataAccumSec = 0f
    private var controllerProvider: ControllerTrackingProvider? = null
    private var controllerStarted = false
    private var startedPlaneTracking = false

    private var sharedRippleMesh: MeshResource? = null
    private var sharedRapidLetterCollider: ShapeResource? = null
    private var sharedRapidPhysicsMat: PhysicsMaterialResource? = null

    private data class MouthLaunchFrame(
        val headPos: Vector3,
        val nozzlePos: Vector3,
        val forward: Vector3,
        val right: Vector3,
        val up: Vector3,
    )

    private val launchedBodies = ArrayList<LaunchedWordBody>()
    private val entityIdToBody = HashMap<Long, LaunchedWordBody>()
    private val activeRipples = ArrayList<ShockwaveRing>()
    private val burstJobs = ArrayList<Job>()

    private data class RapidColorPair(
        val baseColor: Color4,
        val capMat: PhysicallyBasedMaterial,
        val sideMat: PhysicallyBasedMaterial,
    )

    private val rapidSoundGate = VoiceSoundTriggerGate()
    private val rapidLetterMeshes = HashMap<String, BuiltTextMesh>(52)
    private var rapidMeshFontStyle: ShadowingFontStyle? = null
    private var rapidPrewarmJob: Job? = null
    private val rapidRainbowPool = ArrayList<RapidColorPair>()
    private var rapidColorCursor = 0
    private var lastRandomLetterIdx = -1
    private var lastRapidShotMs = 0L
    private var lastRapidHudUpdateMs = 0L
    private var handGravityGathering = false
    private var activeGravityHandSide = 0
    private var lastBlastMs = 0L
    private var fistHoldFrames = 0
    private var pointHoldFrames = 0
    private var openHoldFrames = 0
    private var lastGravityHandSeenMs = 0L
    private var lastValidGravityPalmPos: Vector3? = null
    private var rightHandSample: HandGravityGestureMath.HandJointSample? = null
    private var leftHandSample: HandGravityGestureMath.HandJointSample? = null
    private var wristHudPos: Vector3 = Vector3(-0.36f, 1.30f, -0.72f)
    private var wristHudYawDeg: Float = 20f
    private var wristHudScale: Float = 0.60f
    private var wristHudInitialized: Boolean = false
    var onAgentWristHudPoseUpdated: ((Vector3, EulerAngles, Float) -> Unit)? = null
    private var lastGatherPulseMs = 0L
    var onHudPoseUpdated: ((Vector3, EulerAngles) -> Unit)? = null
    private var hudFollowInitialized = false
    private var hudFollowPos = SpatialGameDockPose.DEFAULT_POS
    private var hudFollowYawDeg = 0f
    private var hudFollowHeadY = 1.55f
    @Volatile
    private var lastLiveVolumeStoreMs = 0L

    private data class AgentEnemy(
        val id: Long,
        val rootEntity: Entity,
        val modelInstance: VoiceDefenseModelLibrary.InstantiatedModel,
        val letter: Char,
        val isBoss: Boolean,
        val isElite: Boolean = false,
        val role: AgentEnemyRole = AgentEnemyRole.STRIKER,
        val baseScale: Float,
        val moveSpeedMps: Float,
        val azimuthDeg: Float,
        val orbitRadiusM: Float,
        val baseHeightM: Float,
        val heightTier: AgentHeightTier = AgentHeightTier.MID,
        val movementPattern: AgentMovementPattern = AgentMovementPattern.STATIONARY_TURRET,
        val patternPhaseOffset: Float = 0f,
        var patternAgeSec: Float = 0f,
        var portalPos: Vector3,
        var hoverAnchorPos: Vector3,
        var x: Float,
        var y: Float,
        var z: Float,
        var hp: Int,
        var maxHp: Int,
        var fireCooldownSec: Float,
        var burstRemaining: Int = 0,
        var burstCooldownSec: Float = 0f,
        var telegraphAnimPlayed: Boolean = false,
        var hitFlashSec: Float = 0f,
        var emergeSec: Float = 0f,
        var knockFlying: Boolean = false,
        var vel: Vector3 = Vector3.ZERO,
        var flySec: Float = 0f,
        var bossAuraEntity: Entity? = null,
        var bossAuraMat: UnlitMaterial? = null,
        var enraged: Boolean = false,
        val bossAuraResources: MutableList<Resource> = ArrayList(),
        var hpBarRoot: Entity? = null,
        var hpBarFillEntity: Entity? = null,
        var hpBarFillMat: UnlitMaterial? = null,
        val hpBarWidth: Float = 0.42f,
        var alive: Boolean = true,
    )

    private data class AgentPortal(
        val rootEntity: Entity,
        val outerSpinEntity: Entity,
        val innerSpinEntity: Entity,
        val ownedResources: MutableList<Resource>,
        val baseScale: Float,
        var ageSec: Float = 0f,
        val durationSec: Float = 1.65f,
    )

    private data class AgentOrb(
        val entity: Entity,
        val modelInstance: VoiceDefenseModelLibrary.InstantiatedModel,
        val letter: Char,
        val sourceEnemyId: Long,
        val isBossShot: Boolean,
        val projectileType: AgentProjectileType = AgentProjectileType.LASER_BOLT,
        val startPos: Vector3,
        val distToStartHead: Float,
        var x: Float,
        var y: Float,
        var z: Float,
        var vx: Float,
        var vy: Float,
        var vz: Float,
        var spinPitchDeg: Float = 0f,
        var spinYawDeg: Float = 0f,
        var deflected: Boolean = false,
        var deflectAgeSec: Float = 0f,
        var ageSec: Float = 0f,
        var checkedDodge: Boolean = false,
        var alive: Boolean = true,
    )

    private data class AgentFloatingLetter(
        val entity: Entity,
        val letter: Char,
        var x: Float,
        var y: Float,
        var z: Float,
        var vx: Float,
        var vy: Float,
        var vz: Float,
        var pitchDeg: Float,
        var yawDeg: Float,
        var rollDeg: Float,
        val angVelPitch: Float,
        val angVelYaw: Float,
        val angVelRoll: Float,
        val scale: Float,
        var damage: Int = 1,
        val isKamehameha: Boolean = false,
        var flightAgeSec: Float = 0f,
        var floatingAgeSec: Float = 0f,
        var isFloatingIdle: Boolean = false,
        var isGravityCaptured: Boolean = false,
        var isGravityBlasted: Boolean = false,
        var alive: Boolean = true,
    )

    private data class AgentSparkParticle(
        val entity: Entity,
        var x: Float,
        var y: Float,
        var z: Float,
        var vx: Float,
        var vy: Float,
        var vz: Float,
        val spinSpeed: Float,
        var ageSec: Float = 0f,
        val durationSec: Float = 0.52f,
    )

    private data class PendingFormationSpawn(
        val slot: FormationSlot,
        var delayRemainingSec: Float,
    )

    private val agentEnemies = ArrayList<AgentEnemy>()
    private val agentPortals = ArrayList<AgentPortal>()
    private val agentOrbs = ArrayList<AgentOrb>()
    private val agentSparks = ArrayList<AgentSparkParticle>()
    private val agentFloatingLetters = ArrayList<AgentFloatingLetter>(160)
    private val pendingFormationSpawns = ArrayList<PendingFormationSpawn>()
    private val agentWordCardManager = AgentWordCardManager(
        maxCards = 3,
        refillIntervalSec = 12.0f,
        autoRotateSec = 28.0f,
    )
    private enum class AgentPickupKind {
        LEFT_SHOTGUN,
        RIGHT_SMG,
    }

    private data class AgentWeaponPickup(
        val id: Long,
        val kind: AgentPickupKind,
        val rootEntity: Entity,
        val coreEntity: Entity,
        val ringEntity: Entity? = null,
        val ownedResources: MutableList<Resource>,
        var x: Float,
        var y: Float,
        var z: Float,
        val anchorX: Float = x,
        val anchorZ: Float = z,
        var patrolDir: Float = 1f,
        var patrolOffset: Float = 0f,
        var ageSec: Float = 0f,
        var alive: Boolean = true,
    )

    private var agentLastRightGunShotMs = 0L
    private var agentLastLeftGunShotMs = 0L
    // Left hand: default 12-round Pistol -> pickup Left Shotgun (8 cap, +4 per extra pickup, 6-pellet cone)
    private var leftPistolAmmo = AGENT_PISTOL_MAG_SIZE
    private var leftShotgunAmmo = 0
    private var leftShotgunCap = 0
    private var leftShotgunMagRemaining = 0
    private var leftReloadSec = 0f
    // Right hand: default 12-round Pistol -> pickup Right SMG (40 cap, +20 per extra pickup, rapid 85ms)
    private var rightPistolAmmo = AGENT_PISTOL_MAG_SIZE
    private var rightSmgAmmo = 0
    private var rightSmgCap = 0
    private var rightSmgMagRemaining = 0
    private var rightReloadSec = 0f

    private val agentWeaponPickups = ArrayList<AgentWeaponPickup>()
    private var nextAgentPickupId = 1L
    private var nextPickupKindToggle = false
    private var agentPickupTimerSec = 0f

    private var agentHandEval = HandGravityGestureMath.AgentDualHandEvaluation(
        mode = HandGravityGestureMath.AgentHandCombatMode.IDLE,
    )
    private var lastRightCardPalmMs: Long = 0L
    private var lastRightCardPalmOrigin: Vector3? = null
    private var lastRightCardPalmDir: Vector3? = null
    private var lastKamehamehaMs: Long = 0L
    private var agentRightGravityActive = false
    private var agentRightGravityHoldFrames = 0
    private var agentRightBlastHoldFrames = 0
    private var agentLastGunShotMs = 0L
    private var agentGunAlternator = 0
    private var agentCurrentUltimatePhrase: AgentUltimatePhrase = VoiceAgentGameLogic.DEFAULT_ULTIMATE_PHRASES.first()
    private var agentKamehamehaCooldownSec = 0f
    private var agentKamehamehaEnergy = AGENT_KAMEHAMEHA_ENERGY_MAX
    private var agentKamehamehaFiringSec = 0f
    private var agentKamehamehaSpawnAccum = 0f
    private var agentKamehamehaSpawnedCount = 0
    private var agentKamehamehaOrigin = Vector3.ZERO
    private var agentKamehamehaDir = Vector3(0f, 0f, -1f)
    private var sharedHandBadgeMesh: MeshResource? = null
    private var leftHandBadgeEntity: Entity? = null
    private var leftHandBadgeMat: UnlitMaterial? = null
    private var leftHandBadgeTex: TextureResource? = null
    private var leftHandBadgeKey: String = ""
    private var rightHandBadgeEntity: Entity? = null
    private var rightHandBadgeMat: UnlitMaterial? = null
    private var rightHandBadgeTex: TextureResource? = null
    private var rightHandBadgeKey: String = ""
    private var agentKamehamehaBeamTickAccum = 0f
    private var agentLastCardHudTickMs = 0L
    private var agentStageBreatherSec = 0f
    private var agentOrbTrailAccum = 0f
    private var agentHandVfxRingEntity: Entity? = null
    private var agentHandVfxRingMat: UnlitMaterial? = null
    private var agentKameSphereEntity: Entity? = null
    private var agentKameBeamEntity: Entity? = null
    private var agentLeftGunDotEntity: Entity? = null
    private var agentRightGunDotEntity: Entity? = null
    private val agentHandVfxResources = ArrayList<Resource>()
    private var sharedPortalOuterMesh: MeshResource? = null
    private var sharedPortalInnerMesh: MeshResource? = null
    private var sharedPortalCoreMesh: MeshResource? = null
    private var sharedPortalQuadMesh: MeshResource? = null
    private var sharedPortalRuneMesh: MeshResource? = null
    private var portalNormalTex: TextureResource? = null
    private var portalBossTex: TextureResource? = null
    private var sharedBossAuraMesh: MeshResource? = null
    private var sharedSparkMesh: MeshResource? = null
    private var sparkCyanMat: PhysicallyBasedMaterial? = null
    private var sparkGoldMat: PhysicallyBasedMaterial? = null
    private var sparkCrimsonMat: PhysicallyBasedMaterial? = null
    private var sparkMintMat: PhysicallyBasedMaterial? = null
    private val agentLetterBag = ArrayList<Char>()
    private val agentShuffledDeck = ArrayList<WordEntry>()
    private val agentUsedWords = HashSet<String>()
    private val agentUsedWordOrder = ArrayList<String>()
    private val agentStageScheduler = AgentStageScheduler()
    private var agentWaveCounter = 0
    private var lastAgentFormationKind: AgentFormationKind? = null
    private var agentCombo = 0
    private var agentMaxCombo = 0
    private var agentBlocks = 0
    private var agentPaused = false
    private var agentInvulnSec = 0f
    private var agentIsCountingDown = false
    private var agentCountdownNumber = 0
    private var agentCountdownJob: Job? = null
    private val agentCountdownEntities = ArrayList<Entity>()
    private val agentCountdownResources = ArrayList<Resource>()
    private var agentEventBannerJob: Job? = null
    private var agentEventBannerEntity: Entity? = null
    private val agentEventBannerResources = ArrayList<Resource>()
    private var agentBgmPlayer: android.media.MediaPlayer? = null
    private var agentBgmTrackPath: String? = null
    private var agentAimTargetLetter: Char? = null
    private var agentLeftThreats = 0
    private var agentRightThreats = 0
    private var agentBehindThreats = 0
    private var agentRunInitialBestScore = 0
    private var agentBrokeRecord = false
    private var sharedBalloonMesh: MeshResource? = null
    private var sharedToyTorusMesh: MeshResource? = null
    private var sharedToyBoxMesh: MeshResource? = null
    private var lastPlayKind: MagicPlayKind = MagicPlayKind.HUB
    private var agentOrigin = Vector3(0f, 1.45f, 0f)
    private var agentFwd = Vector3(0f, 0f, -1f)
    private var agentRight = Vector3(1f, 0f, 0f)
    private var agentYawDeg = 0f
    private var agentHp = 5
    private val agentMaxHp = 5
    private var agentScore = 0
    private var agentDodges = 0
    private var agentKills = 0
    private var agentGameOver = false
    private var nextAgentEnemyId = 1L
    private var lastAgentHudTickMs = 0L
    private var lastAgentRadarTickMs = 0L

    private val swatters = listOf(
        TrackedSwatter("left_palm", 0.095f),
        TrackedSwatter("left_thumb", 0.055f),
        TrackedSwatter("left_index", 0.055f),
        TrackedSwatter("left_middle", 0.055f),
        TrackedSwatter("left_ring", 0.055f),
        TrackedSwatter("right_palm", 0.095f),
        TrackedSwatter("right_thumb", 0.055f),
        TrackedSwatter("right_index", 0.055f),
        TrackedSwatter("right_middle", 0.055f),
        TrackedSwatter("right_ring", 0.055f),
        TrackedSwatter("left_ctrl", 0.085f),
        TrackedSwatter("right_ctrl", 0.085f),
    )

    private var draggedBody: LaunchedWordBody? = null
    private var dragEmaVx = 0f
    private var dragEmaVy = 0f
    private var dragEmaVz = 0f
    private var lastDragEventMs = 0L

    private var physicsJob: Job? = null
    private var planeProbeJob: Job? = null
    private var roomRebuildJob: Job? = null
    private var meshWireframeSyncJob: Job? = null
    private var startedMeshTracking = false
    private val detectedRoomPlanes = ConcurrentHashMap<UUID, PlaneAnchor>()
    private val detectedRoomMeshes = ConcurrentHashMap<UUID, MeshAnchor>()
    private val dirtyMeshAnchorIds = ConcurrentHashMap.newKeySet<UUID>()
    private val removedMeshAnchorIds = ConcurrentHashMap.newKeySet<UUID>()
    private val spatialMeshWireframeRenderer = SpatialMeshWireframeRenderer(rootEntity)
    @Volatile
    private var activeRoomCollider: SpatialRoomCollider? = null
    private var active = false
    private var disposed = false
    @Volatile
    private var latestState: EchoLociUiState = store.state.value
    private var sampleCursor = 0
    private var lastGlobalChimeMs = 0L
    private var roomBounds = RoomBounds()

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
        val prevMode = latestState.settings.voiceCannonLaunchMode
        val prevFont = latestState.settings.shadowingFontStyle
        val prevPlayKind = lastPlayKind
        val prevShowMesh = latestState.voiceCannonShowSpatialMesh
        latestState = state

        val playKind = state.magicPlayKind
        val isAgent = playKind == MagicPlayKind.AGENT
        val mode = state.settings.voiceCannonLaunchMode
        val isRapid = !isAgent && mode == VoiceCannonLaunchMode.SOUND_RAPID_LETTERS
        val needsRapidMeshes = isAgent || isRapid || mode == VoiceCannonLaunchMode.WORD_SHATTER

        if (!active) {
            if (this.active) {
                deactivateInternal()
            }
            return
        }
        asrEngine.setRapidVolumeOnly(isRapid)
        if (this.active) {
            if (prevPlayKind != playKind) {
                lastPlayKind = playKind
                clearBodiesAndRipples()
                clearAgentEntities()
                rapidSoundGate.reset()
                if (isAgent) {
                    clearSpatialMeshWireframeVisuals()
                    startAgentMode()
                } else {
                    syncAgentAsrHotwords()
                    if (needsRapidMeshes) {
                        ensureRapidRainbowPool()
                        prewarmRapidLetterMeshesAsync(state.settings.shadowingFontStyle)
                    }
                    if (shouldRenderSpatialMeshWireframe(state)) {
                        if (detectedRoomMeshes.isNotEmpty()) {
                            markAllMeshesDirtyForWireframe()
                        }
                    } else {
                        clearSpatialMeshWireframeVisuals()
                    }
                }
                return
            }
            if (prevShowMesh != state.voiceCannonShowSpatialMesh) {
                if (shouldRenderSpatialMeshWireframe(state)) {
                    if (detectedRoomMeshes.isNotEmpty()) {
                        markAllMeshesDirtyForWireframe()
                    }
                } else {
                    clearSpatialMeshWireframeVisuals()
                }
            }
            if (!isAgent && prevMode != mode) {
                rapidSoundGate.reset()
                if (needsRapidMeshes) {
                    ensureRapidRainbowPool()
                    prewarmRapidLetterMeshesAsync(state.settings.shadowingFontStyle)
                }
                if (isRapid && !state.voiceCannonMicActive) {
                    asrEngine.stopListening()
                    startAsrListening()
                }
                store.updateVoiceCannonHud(
                    status = when {
                        isRapid && state.voiceCannonMicActive ->
                            "🌈 声控连射已就绪 · 发出声音即从嘴部连射随机五彩字母"
                        isRapid ->
                            "🌈 声控连射 · 可点击下方试射按钮体验连射"
                        mode == VoiceCannonLaunchMode.WORD_SHATTER && state.voiceCannonMicActive ->
                            "🎆 爆裂拼词已就绪 · 说出单词先发射再炸裂成彩色字母"
                        mode == VoiceCannonLaunchMode.WORD_SHATTER ->
                            "🎆 爆裂拼词 · 可点击下方试射按钮体验拼词炸裂"
                        state.voiceCannonMicActive ->
                            "🎙️ 请开口说单词或句子（声音越大词越大）"
                        else ->
                            "🎙️ 待命 · 可点击下方试射按钮体验"
                    },
                )
            } else if (needsRapidMeshes && prevFont != state.settings.shadowingFontStyle) {
                prewarmRapidLetterMeshesAsync(state.settings.shadowingFontStyle)
            }
            return
        }

        this.active = true
        lastPlayKind = playKind
        if (needsRapidMeshes) {
            ensureRapidRainbowPool()
            prewarmRapidLetterMeshesAsync(state.settings.shadowingFontStyle)
        }
        startTrackingProvidersSafely()
        updateHudFollowPose(dt = 0.016f, snapImmediate = true)
        probeRoomBoundsAsync()
        if (isAgent) {
            startAgentMode()
        }
        startPhysicsLoop()
        startAsrListening()
    }

    @MainThread
    fun restartListeningIfActive() {
        if (disposed || !active) return
        startAsrListening()
    }

    @MainThread
    fun fireQuickSample(targetScale: Float) {
        if (disposed || !active) return
        val clampedScale = targetScale.coerceIn(VoiceLoudnessMapper.MIN_SCALE, VoiceLoudnessMapper.MAX_SCALE)
        if (latestState.magicPlayKind == MagicPlayKind.AGENT) {
            if (agentGameOver) {
                startAgentMode()
                return
            }
            val headNow = resolveHeadCenter()
            val frame = resolveFixedMouthFrame()
            val targetEnemy = agentEnemies
                .filter { it.alive && !it.knockFlying }
                .minByOrNull { e ->
                    val dx = e.x - headNow.x
                    val dy = e.y - headNow.y
                    val dz = e.z - headNow.z
                    val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.1f)
                    val dot = (dx * frame.forward.x + dy * frame.forward.y + dz * frame.forward.z) / len
                    // Prefer enemy currently closest to player's gaze direction
                    -dot
                }
            val activeCardWord = agentWordCardManager.activeCards().firstOrNull()?.word
            val shotText = activeCardWord ?: if (targetEnemy != null) {
                val letter = targetEnemy.letter
                val fromDeck = agentShuffledDeck.firstOrNull { entry ->
                    VoiceAgentGameLogic.matchesMonsterInitial(entry.word, letter) &&
                        entry.word.trim().lowercase() !in agentUsedWords
                }?.word
                fromDeck ?: VoiceAgentGameLogic.fallbackWordForLetter(letter)
            } else {
                listOf("astral", "beacon", "comet", "dragon")[sampleCursor++ % 4]
            }
            launchUtterance(rawText = shotText, targetScale = clampedScale)
            return
        }
        val mode = latestState.settings.voiceCannonLaunchMode
        if (mode == VoiceCannonLaunchMode.SOUND_RAPID_LETTERS) {
            val norm = ((clampedScale - VoiceLoudnessMapper.MIN_SCALE) /
                (VoiceLoudnessMapper.MAX_SCALE - VoiceLoudnessMapper.MIN_SCALE)).coerceIn(0f, 1f)
            val job = scope.launch(Dispatchers.Main.immediate) {
                repeat(SAMPLE_RAPID_BURST_COUNT) { idx ->
                    if (idx > 0) delay(RAPID_FIRE_INTERVAL_MS)
                    if (!isActive || disposed || !active) return@launch
                    if (latestState.settings.voiceCannonLaunchMode != VoiceCannonLaunchMode.SOUND_RAPID_LETTERS) {
                        return@launch
                    }
                    fireSingleRapidColorLetter(rms = 0f, overrideNormLoudness = norm)
                }
            }
            trackMainJob(job)
            return
        }

        val bookWords = latestState.currentBookWords
        val pickedWord: WordEntry? = if (bookWords.isNotEmpty()) {
            val entry = bookWords[sampleCursor % bookWords.size]
            sampleCursor++
            entry
        } else {
            null
        }

        val text = when (mode) {
            VoiceCannonLaunchMode.WORD_BY_WORD -> {
                val multiWordSample = pickedWord?.exampleForeign
                    ?.takeIf { it.contains(' ') }
                    ?.split(Regex("\\s+"))
                    ?.filter { it.isNotBlank() }
                    ?.take(6)
                    ?.joinToString(" ")
                multiWordSample ?: SAMPLE_PHRASES[sampleCursor++ % SAMPLE_PHRASES.size]
            }
            VoiceCannonLaunchMode.PHRASE,
            VoiceCannonLaunchMode.WORD_SHATTER,
            VoiceCannonLaunchMode.SOUND_RAPID_LETTERS -> {
                pickedWord?.word?.takeIf { it.isNotBlank() }
                    ?: SAMPLE_FALLBACK_WORDS[sampleCursor++ % SAMPLE_FALLBACK_WORDS.size]
            }
        }

        launchUtterance(
            rawText = text,
            targetScale = clampedScale,
            explicitMatch = if (mode == VoiceCannonLaunchMode.PHRASE || mode == VoiceCannonLaunchMode.WORD_SHATTER) {
                pickedWord
            } else {
                null
            },
        )
    }

    @MainThread
    fun spawnBalloonsBurst() {
        if (disposed || !active || !rootEntity.valid) return
        val mesh = sharedBalloonMesh?.takeIf { it.valid } ?: MeshResource.createSphere(0.125f).apply {
            toGlobal()
            sharedBalloonMesh = this
        }
        val frame = resolveFixedMouthFrame()
        repeat(12) { idx ->
            val angle = ((idx / 12f) - 0.5f) * 2.1f
            val dist = 0.75f + Random.nextFloat() * 0.85f
            val startPos = Vector3(
                x = frame.nozzlePos.x + frame.forward.x * 0.25f + frame.right.x * (Random.nextFloat() - 0.5f) * 0.35f,
                y = frame.nozzlePos.y + (Random.nextFloat() - 0.3f) * 0.22f,
                z = frame.nozzlePos.z + frame.forward.z * 0.25f + frame.right.z * (Random.nextFloat() - 0.5f) * 0.35f,
            )
            val spd = 1.25f + Random.nextFloat() * 1.15f
            val vel = Vector3(
                x = frame.forward.x * spd + frame.right.x * sin(angle) * 0.85f,
                y = 0.45f + Random.nextFloat() * 0.65f,
                z = frame.forward.z * spd + frame.right.z * sin(angle) * 0.85f,
            )
            spawnInteractiveToyBody(
                label = "🎈",
                mesh = mesh,
                halfExtent = 0.125f,
                startPos = startPos,
                vel = vel,
                scale = 0.88f + Random.nextFloat() * 0.38f,
                headPos = frame.headPos,
            )
        }
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playZeroGBounceChime(intensity = 0.85f)
        }
        store.updateVoiceCannonHud(
            launchedCount = launchedBodies.size,
            status = "🎈 喷出 12 个彩色 3D 气球！握拳吸拢 · 伸食指指向射出 · 张手炸散",
        )
    }

    @MainThread
    fun spawnFloatingToys() {
        if (disposed || !active || !rootEntity.valid) return
        val torusMesh = sharedToyTorusMesh?.takeIf { it.valid } ?: MeshResource.createTorus(0.11f, 0.042f).apply {
            toGlobal()
            sharedToyTorusMesh = this
        }
        val boxMesh = sharedToyBoxMesh?.takeIf { it.valid } ?: MeshResource.createBox(
            BoxOption(Vector3(0.16f, 0.16f, 0.16f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setCornerRadius(0.025f)
                .setName("voice_cannon_toy_box"),
        ).apply {
            toGlobal()
            sharedToyBoxMesh = this
        }
        val frame = resolveFixedMouthFrame()
        repeat(8) { idx ->
            val useTorus = idx % 2 == 0
            val mesh = if (useTorus) torusMesh else boxMesh
            val yawOffset = ((idx - 3.5f) / 4f) * 1.15f
            val dist = 0.95f + Random.nextFloat() * 0.85f
            val startPos = Vector3(
                x = frame.headPos.x + (frame.forward.x * cos(yawOffset) - frame.forward.z * sin(yawOffset)) * dist,
                y = frame.headPos.y + (Random.nextFloat() - 0.45f) * 0.55f,
                z = frame.headPos.z + (frame.forward.x * sin(yawOffset) + frame.forward.z * cos(yawOffset)) * dist,
            )
            val vel = Vector3(
                x = (Random.nextFloat() - 0.5f) * 0.35f,
                y = (Random.nextFloat() - 0.4f) * 0.25f,
                z = (Random.nextFloat() - 0.5f) * 0.35f,
            )
            spawnInteractiveToyBody(
                label = if (useTorus) "🪐" else "🧊",
                mesh = mesh,
                halfExtent = 0.11f,
                startPos = startPos,
                vel = vel,
                scale = 0.95f + Random.nextFloat() * 0.30f,
                headPos = frame.headPos,
            )
        }
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playZeroGBounceChime(intensity = 0.75f)
        }
        store.updateVoiceCannonHud(
            launchedCount = launchedBodies.size,
            status = "🪐 空间投放出 8 个 3D 玩具！拍打或握拳引力随便玩",
        )
    }

    private fun spawnInteractiveToyBody(
        label: String,
        mesh: MeshResource,
        halfExtent: Float,
        startPos: Vector3,
        vel: Vector3,
        scale: Float,
        headPos: Vector3,
    ) {
        while (launchedBodies.size >= MAX_LAUNCHED_RAPID_LETTERS) {
            removeOldestBody()
        }
        val pool = ensureRapidRainbowPool()
        rapidColorCursor = (rapidColorCursor + 1 + Random.nextInt(3)) % pool.size
        val colorPair = pool[rapidColorCursor]
        val collider = sharedRapidLetterCollider?.takeIf { it.valid } ?: ShapeResource.createBox(
            Vector3(halfExtent * 2f, halfExtent * 2f, halfExtent * 2f),
        ).apply {
            toGlobal()
            sharedRapidLetterCollider = this
        }
        val physMat = sharedRapidPhysicsMat?.takeIf { it.valid } ?: PhysicsMaterialResource().apply {
            toGlobal()
            sharedRapidPhysicsMat = this
        }
        val group = Entity().apply {
            setName("voice_cannon_toy_${System.nanoTime()}")
        }
        val modelEnt = ModelEntity(mesh, colorPair.capMat).apply {
            setName("voice_cannon_toy_mesh_${System.nanoTime()}")
            components.set(CollisionComponent(listOf(collider), physMat))
            components.set(InteractableComponent())
        }
        group.addChild(modelEnt)
        val yaw = (atan2((headPos.x - startPos.x).toDouble(), (headPos.z - startPos.z).toDouble()) * 180.0 / PI).toFloat()
        val body = LaunchedWordBody(
            displayText = label,
            matchedWord = null,
            entity = group,
            ownedResources = ArrayList(0),
            halfW = halfExtent,
            halfH = halfExtent,
            halfD = halfExtent,
            x = startPos.x,
            y = startPos.y,
            z = startPos.z,
            vx = vel.x,
            vy = vel.y,
            vz = vel.z,
            ageSec = 0f,
            growDurationSec = 0.25f,
            startScale = 0.28f,
            targetScale = scale,
            currentScale = 0.28f,
            pitchDeg = Random.nextFloat() * 20f - 10f,
            yawDeg = yaw,
            rollDeg = Random.nextFloat() * 20f - 10f,
            angVelPitch = (Random.nextFloat() - 0.5f) * 90f,
            angVelYaw = (Random.nextFloat() - 0.5f) * 110f,
            angVelRoll = (Random.nextFloat() - 0.5f) * 90f,
            bobPhase = launchedBodies.size * 0.65f,
            isRapidLetter = true,
            isToyOrBalloon = true,
        )
        rootEntity.addChild(group)
        applyBodyTransform(body)
        launchedBodies.add(body)
        registerEntityHierarchy(group, body)
    }

    @MainThread
    fun restartAgentMode() {
        if (disposed || !active) return
        clearBodiesAndRipples()
        startTrackingProvidersSafely()
        startAgentMode()
    }

    @MainThread
    fun toggleAgentPause() {
        if (disposed || !active || latestState.magicPlayKind != MagicPlayKind.AGENT) return
        if (agentGameOver || agentIsCountingDown) return
        agentPaused = !agentPaused
        if (agentPaused) {
            asrEngine.stopListening()
            pauseAgentBgm()
            syncAgentHudAndRecord(banner = "⏸️ 游戏已暂停 · 点击「继续」恢复战斗")
        } else {
            startAsrListening()
            resumeAgentBgm()
            syncAgentHudAndRecord(banner = "▶ 战斗继续！保持连击节奏")
        }
    }

    @MainThread
    fun recenterAgentArena() {
        if (disposed || !active || latestState.magicPlayKind != MagicPlayKind.AGENT) return
        updateAgentArenaBasisFromMouth()
        val headY = resolveHeadCenter().y
        for (enemy in agentEnemies) {
            if (!enemy.alive || enemy.knockFlying || !enemy.rootEntity.valid) continue
            val rad = Math.toRadians(enemy.azimuthDeg.toDouble())
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            val dirX = agentFwd.x * c + agentRight.x * s
            val dirZ = agentFwd.z * c + agentRight.z * s
            val hoverY = (headY + enemy.baseHeightM).coerceIn(headY - 0.85f, headY + 0.45f)
            val newAnchor = Vector3(
                x = agentOrigin.x + dirX * enemy.orbitRadiusM,
                y = hoverY,
                z = agentOrigin.z + dirZ * enemy.orbitRadiusM,
            )
            val newPortal = Vector3(
                x = agentOrigin.x + dirX * (enemy.orbitRadiusM + 0.55f),
                y = hoverY,
                z = agentOrigin.z + dirZ * (enemy.orbitRadiusM + 0.55f),
            )
            enemy.portalPos = newPortal
            enemy.hoverAnchorPos = newAnchor
            enemy.x = newAnchor.x
            enemy.y = newAnchor.y
            enemy.z = newAnchor.z
            val faceYaw = (atan2((agentOrigin.x - enemy.x).toDouble(), (agentOrigin.z - enemy.z).toDouble()) * 180.0 / PI).toFloat()
            enemy.rootEntity.components.get<TransformComponent>()?.apply {
                setPosition(newAnchor)
                setEulerAngles(EulerAngles(0f, faceYaw, 0f))
            }
        }
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playDefenseHint()
        }
        syncAgentHudAndRecord(banner = "🧭 四周空中传送门坐标已重新居中校准")
    }

    @MainThread
    fun clearAllWords() {
        clearBodiesAndRipples()
        val isRapid = latestState.settings.voiceCannonLaunchMode == VoiceCannonLaunchMode.SOUND_RAPID_LETTERS
        store.updateVoiceCannonHud(
            launchedCount = 0,
            status = when {
                isRapid && latestState.voiceCannonMicActive -> "已清空弹幕 · 发出声音即从嘴部连射五彩字母"
                isRapid -> "已清空 · 点击下方试射按钮体验连射"
                latestState.voiceCannonMicActive -> "已清空弹幕 · 开口说话即可从嘴部发射"
                else -> "已清空 · 可点击控制面板按钮试射体验"
            },
        )
    }

    @MainThread
    fun handleEntityTap(entity: Entity): Boolean {
        if (disposed || !active || !entity.valid) return false
        val body = resolveBody(entity) ?: return false
        body.tapPulseSec = 0.28f
        body.angVelYaw += 26f
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playZeroGBounceChime(0.80f, body.entity)
        }

        val matched = body.matchedWord
        if (matched != null) {
            store.audioEngine.speakWordFromEntity(matched, body.entity, includeMeaning = true)
            store.openVoiceCannonWordDetail(matched.id)
        } else {
            val text = body.displayText
            val locale = detectLocaleForText(text)
            scope.launch {
                store.audioEngine.stopSpeech()
                store.audioEngine.setSpatialSpeechTargetEntity(body.entity)
                store.audioEngine.speakTextAndWait(text, locale, 1.0f)
            }
        }
        return true
    }

    @MainThread
    fun handleBodyDragStart(entity: Entity): Boolean {
        if (disposed || !active || !entity.valid) return false
        val body = resolveBody(entity) ?: return false
        draggedBody = body
        dragEmaVx = 0f
        dragEmaVy = 0f
        dragEmaVz = 0f
        lastDragEventMs = System.currentTimeMillis()
        body.tapPulseSec = 0.22f
        return true
    }

    @MainThread
    fun handleBodyDrag(
        entity: Entity,
        dx: Float,
        dy: Float,
        dz: Float,
    ): Boolean {
        if (disposed || !active) return false
        val body = draggedBody ?: resolveBody(entity) ?: return false
        draggedBody = body

        val nowMs = System.currentTimeMillis()
        val dtSec = ((nowMs - lastDragEventMs).coerceIn(8L, 80L)) / 1000f
        lastDragEventMs = nowMs

        val instVx = (dx / dtSec).coerceIn(-4.2f, 4.2f)
        val instVy = (dy / dtSec).coerceIn(-4.2f, 4.2f)
        val instVz = (dz / dtSec).coerceIn(-4.2f, 4.2f)
        dragEmaVx = dragEmaVx * 0.55f + instVx * 0.45f
        dragEmaVy = dragEmaVy * 0.55f + instVy * 0.45f
        dragEmaVz = dragEmaVz * 0.55f + instVz * 0.45f

        body.x += dx
        body.y += dy
        body.z += dz
        body.vx = dragEmaVx * 0.4f
        body.vy = dragEmaVy * 0.4f
        body.vz = dragEmaVz * 0.4f
        body.angVelYaw += dx * 320f
        body.angVelRoll -= dx * 220f
        enforceHeadSafeZone(body)
        applyBodyTransform(body)
        return true
    }

    @MainThread
    fun handleBodyDragEnd(canceled: Boolean) {
        val body = draggedBody ?: return
        draggedBody = null
        if (canceled || !body.entity.valid) return

        val flickSpeed = sqrt(dragEmaVx * dragEmaVx + dragEmaVy * dragEmaVy + dragEmaVz * dragEmaVz)
        if (flickSpeed > 0.12f) {
            body.vx = (dragEmaVx * 1.25f).coerceIn(-3.6f, 3.6f)
            body.vy = (dragEmaVy * 1.25f).coerceIn(-3.6f, 3.6f)
            body.vz = (dragEmaVz * 1.25f).coerceIn(-3.6f, 3.6f)
            body.angVelPitch += (-dragEmaVy * 36f).coerceIn(-90f, 90f)
            body.angVelYaw += (dragEmaVx * 58f).coerceIn(-140f, 140f)
            body.angVelRoll += (-dragEmaVx * 40f).coerceIn(-100f, 100f)
            body.tapPulseSec = 0.28f
            spawnShockwaveRing(
                position = Vector3(body.x, body.y, body.z),
                normal = Vector3(0f, 0f, 1f),
                accentCyan = body.matchedWord == null,
                scaleMult = (0.75f + flickSpeed * 0.25f).coerceIn(0.65f, 1.4f),
            )
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playZeroGBounceChime(
                    intensity = (flickSpeed / 2.2f).coerceIn(0.35f, 0.95f),
                    entity = body.entity,
                )
            }
        }
        dragEmaVx = 0f
        dragEmaVy = 0f
        dragEmaVz = 0f
    }

    @MainThread
    fun dispose() {
        if (disposed) return
        disposed = true
        deactivateInternal()
        if (ownsAsrEngine) {
            asrEngine.release()
        }
        alphabetLib.releaseTemplates()
        alphabetLibPreloaded = false
        spatialMeshWireframeRenderer.dispose()

        runCatching {
            if (rootEntity.valid) {
                rootContent.removeEntity(rootEntity)
                rootEntity.destroy(true)
            }
        }
        runCatching { sharedRippleMesh?.takeIf { it.valid }?.close() }
        runCatching { sharedRapidLetterCollider?.takeIf { it.valid }?.close() }
        sharedRapidLetterCollider = null
        runCatching { sharedRapidPhysicsMat?.takeIf { it.valid }?.close() }
        sharedRapidPhysicsMat = null
        for (pair in rapidRainbowPool) {
            runCatching { if (pair.capMat.valid) pair.capMat.close() }
            runCatching { if (pair.sideMat.valid) pair.sideMat.close() }
        }
        rapidRainbowPool.clear()
        sharedRippleMesh = null
        runCatching { sharedBalloonMesh?.takeIf { it.valid }?.close() }
        sharedBalloonMesh = null
        runCatching { sharedToyTorusMesh?.takeIf { it.valid }?.close() }
        sharedToyTorusMesh = null
        runCatching { sharedToyBoxMesh?.takeIf { it.valid }?.close() }
        sharedToyBoxMesh = null
        runCatching { sharedPortalOuterMesh?.takeIf { it.valid }?.close() }
        sharedPortalOuterMesh = null
        runCatching { sharedPortalInnerMesh?.takeIf { it.valid }?.close() }
        sharedPortalInnerMesh = null
        runCatching { sharedPortalCoreMesh?.takeIf { it.valid }?.close() }
        sharedPortalCoreMesh = null
        runCatching { sharedPortalQuadMesh?.takeIf { it.valid }?.close() }
        sharedPortalQuadMesh = null
        runCatching { sharedPortalRuneMesh?.takeIf { it.valid }?.close() }
        sharedPortalRuneMesh = null
        runCatching { portalNormalTex?.takeIf { it.valid }?.close() }
        portalNormalTex = null
        runCatching { portalBossTex?.takeIf { it.valid }?.close() }
        portalBossTex = null
        runCatching { sharedBossAuraMesh?.takeIf { it.valid }?.close() }
        sharedBossAuraMesh = null
        runCatching { sharedSparkMesh?.takeIf { it.valid }?.close() }
        sharedSparkMesh = null
        runCatching { sparkCyanMat?.takeIf { it.valid }?.close() }
        sparkCyanMat = null
        runCatching { sparkGoldMat?.takeIf { it.valid }?.close() }
        sparkGoldMat = null
        runCatching { sparkCrimsonMat?.takeIf { it.valid }?.close() }
        sparkCrimsonMat = null
        runCatching { sparkMintMat?.takeIf { it.valid }?.close() }
        sparkMintMat = null
    }

    private fun deactivateInternal() {
        active = false
        lastPlayKind = MagicPlayKind.HUB
        draggedBody = null
        rapidPrewarmJob?.cancel()
        rapidPrewarmJob = null
        rapidSoundGate.reset()
        rapidLetterMeshes.clear()
        rapidMeshFontStyle = null
        lastRapidShotMs = 0L
        lastRapidHudUpdateMs = 0L
        asrEngine.setRapidVolumeOnly(false)
        activeAgentWords = emptySet()
        activeAgentLetters = emptySet()
        asrEngine.setActiveHotwords(emptyList())
        asrEngine.stopListening()
        physicsJob?.cancel()
        physicsJob = null
        planeProbeJob?.cancel()
        planeProbeJob = null
        roomRebuildJob?.cancel()
        roomRebuildJob = null
        cancelBurstJobs()
        stopTrackingProvidersSafely()
        stopPlaneTrackingIfOwned()
        detectedRoomPlanes.clear()
        detectedRoomMeshes.clear()
        clearSpatialMeshWireframeVisuals()
        activeRoomCollider = null
        store.updateVoiceCannonHud(roomSurfaceCount = 0, roomMeshCount = 0)
        clearBodiesAndRipples()
        clearAgentEntities()
        hudFollowInitialized = false
        roomBounds = RoomBounds()
    }

    private fun syncAgentAsrHotwords() {
        val isAgentActive = !disposed && active && latestState.magicPlayKind == MagicPlayKind.AGENT && !agentGameOver
        activeAgentLetters = if (isAgentActive) {
            agentEnemies.asSequence()
                .filter { it.alive && !it.knockFlying }
                .map { it.letter.lowercaseChar() }
                .toSet()
        } else {
            emptySet()
        }
        if (isAgentActive) {
            val hotwords = ArrayList<String>(12)
            when (agentHandEval.mode) {
                HandGravityGestureMath.AgentHandCombatMode.RIGHT_CARD_PALM -> {
                    for (card in agentWordCardManager.activeCards()) {
                        hotwords.add(card.word)
                    }
                }
                HandGravityGestureMath.AgentHandCombatMode.KAMEHAMEHA -> {
                    if (agentKamehamehaEnergy >= AGENT_KAMEHAMEHA_ENERGY_MAX && agentKamehamehaFiringSec <= 0f) {
                        hotwords.add(agentCurrentUltimatePhrase.phrase)
                        hotwords.addAll(VoiceAgentGameLogic.extractPhraseWords(agentCurrentUltimatePhrase.phrase))
                    }
                }
                else -> {
                    // No ASR hotwords needed in FINGER_GUN / RIGHT_GRAVITY_FIST / IDLE
                }
            }
            activeAgentWords = hotwords.map { it.lowercase(Locale.ROOT) }.toSet()
            asrEngine.setActiveHotwords(hotwords)
        } else {
            if (activeAgentWords.isNotEmpty()) {
                activeAgentWords = emptySet()
            }
            asrEngine.setActiveHotwords(emptyList())
        }
    }

    private fun startAsrListening() {
        val isRapid = latestState.magicPlayKind != MagicPlayKind.AGENT &&
            latestState.settings.voiceCannonLaunchMode == VoiceCannonLaunchMode.SOUND_RAPID_LETTERS
        asrEngine.setRapidVolumeOnly(isRapid)
        syncAgentAsrHotwords()
        asrEngine.startListening(
            onStatusChanged = { msg ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (!disposed && active) {
                        store.updateVoiceCannonHud(status = msg)
                        if (latestState.magicPlayKind == MagicPlayKind.AGENT &&
                            (msg.startsWith("🎙️") || msg.startsWith("⚠️") || msg.contains("PICO"))
                        ) {
                            store.updateVoiceAgentHud { it.copy(statusBanner = msg) }
                        }
                    }
                }
            },
            onMicStateChanged = { micActive ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (!disposed && active) {
                        store.updateVoiceCannonHud(micActive = micActive)
                    }
                }
            },
            onLiveVolume = { rms, liveScale ->
                val nowMs = System.currentTimeMillis()
                if (latestState.magicPlayKind == MagicPlayKind.AGENT ||
                    latestState.settings.voiceCannonLaunchMode == VoiceCannonLaunchMode.SOUND_RAPID_LETTERS
                ) {
                    rapidSoundGate.onAudioFrame(rms, nowMs)
                }
                if (nowMs - lastLiveVolumeStoreMs >= 64L) {
                    lastLiveVolumeStoreMs = nowMs
                    store.updateVoiceCannonLiveVolume(rms = rms, scale = liveScale)
                    if (rms > 0.0005f && !latestState.voiceCannonMicActive) {
                        store.updateVoiceCannonHud(micActive = true)
                    }
                }
            },
            onUtteranceRecognized = { text, _, targetScale ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (!disposed &&
                        active &&
                        (latestState.magicPlayKind == MagicPlayKind.AGENT ||
                            latestState.settings.voiceCannonLaunchMode != VoiceCannonLaunchMode.SOUND_RAPID_LETTERS)
                    ) {
                        launchUtterance(rawText = text, targetScale = targetScale)
                    }
                }
            },
            onPartialRecognized = { _, _, _ -> false },
        )
    }

    private fun launchUtterance(
        rawText: String,
        targetScale: Float,
        explicitMatch: WordEntry? = null,
    ) {
        if (disposed || !active || !rootEntity.valid) return
        if (latestState.magicPlayKind == MagicPlayKind.AGENT) {
            if (agentGameOver || agentPaused || agentIsCountingDown) return
            val cleaned = VoiceLoudnessMapper.cleanSenseVoiceText(rawText)
            if (cleaned.isBlank()) return

            val mode = agentHandEval.mode
            val nowMs = System.currentTimeMillis()
            val inKamehameha = mode == HandGravityGestureMath.AgentHandCombatMode.KAMEHAMEHA ||
                (nowMs - lastKamehamehaMs <= 650L)
            val inRightCardPalm = mode == HandGravityGestureMath.AgentHandCombatMode.RIGHT_CARD_PALM ||
                (nowMs - lastRightCardPalmMs <= 650L)

            // Priority 1: Kamehameha dual-palm ultimate phrase
            if (inKamehameha) {
                if (agentKamehamehaFiringSec > 0f) return
                if (agentKamehamehaEnergy < AGENT_KAMEHAMEHA_ENERGY_MAX) {
                    syncAgentHudAndRecord(
                        banner = "⚡ 冲击波能量不足（$agentKamehamehaEnergy/$AGENT_KAMEHAMEHA_ENERGY_MAX），击败敌人充能！",
                    )
                    return
                }
                if (VoiceAgentGameLogic.evaluateUltimatePhraseMatch(cleaned, agentCurrentUltimatePhrase.phrase)) {
                    triggerAgentKamehameha()
                } else {
                    syncAgentHudAndRecord(
                        banner = "🙌 请完整念出短句：「${agentCurrentUltimatePhrase.phrase}」",
                    )
                }
                return
            }

            // Priority 2: Right-hand open palm (any direction) -> strict Word-Card Heavy Cannon
            if (inRightCardPalm) {
                val matchedCard = agentWordCardManager.consumeMatchedCard(cleaned)
                if (matchedCard == null) {
                    val cardList = agentWordCardManager.activeCards().joinToString(" / ") { it.word.uppercase(Locale.ROOT) }
                    if (cardList.isNotEmpty()) {
                        syncAgentHudAndRecord(banner = "🖐️ 请念出当前词卡单词：$cardList")
                    } else {
                        syncAgentHudAndRecord(banner = "⏳ 词卡充能中，请稍候或比枪连射！")
                    }
                    return
                }
                val frame = resolveFixedMouthFrame()
                val livePalmSample = rightHandSample.takeIf { agentHandEval.rightCardPalmActive }
                val palmOrigin = livePalmSample?.palm?.let { Vector3(it.x, it.y, it.z) }
                    ?: lastRightCardPalmOrigin
                    ?: agentHandEval.rightPalmOrigin?.let { Vector3(it.x, it.y, it.z) }
                    ?: Vector3(
                        frame.headPos.x + frame.right.x * 0.18f + frame.forward.x * 0.32f,
                        frame.headPos.y - 0.14f,
                        frame.headPos.z + frame.right.z * 0.18f + frame.forward.z * 0.32f,
                    )
                val aimDir = if (livePalmSample != null) {
                    resolvePalmNormalDir(livePalmSample, frame.forward)
                } else {
                    lastRightCardPalmDir ?: resolvePalmNormalDir(rightHandSample, frame.forward)
                }
                val heavyDamage = 8 + VoiceAgentGameLogic.computeComboDamage(agentCombo) * 2
                val shotText = matchedCard.word.uppercase(Locale.ROOT)
                val comboScale = maxOf(targetScale, 1.85f)
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playDefenseLaunch(true)
                }
                spawnShockwaveRing(
                    position = palmOrigin,
                    normal = aimDir,
                    accentCyan = false,
                    scaleMult = 1.25f,
                )
                spawnAgentSparkBurst(pos = palmOrigin, count = 8, colorKind = 1, speedScale = 1.15f)
                launchSingleWordAsync(
                    rawText = shotText,
                    targetScale = comboScale,
                    explicitMatch = explicitMatch,
                    burstIndex = 0,
                    burstCount = 1,
                    isAgentBullet = true,
                    isAgentCardCannon = true,
                    agentDamage = heavyDamage,
                    spokenWords = listOf(matchedCard.word.lowercase(Locale.ROOT)),
                    overrideOrigin = palmOrigin,
                    overrideDir = aimDir,
                )
                syncAgentAsrHotwords()
                syncAgentHudAndRecord(banner = "🖐️ 掌心词卡重炮「$shotText」轰出！（威力 $heavyDamage）")
                return
            }
            return
        }

        val mode = latestState.settings.voiceCannonLaunchMode
        val chunks = VoiceLoudnessMapper.splitUtteranceForMode(
            rawText = rawText,
            mode = mode,
            maxWords = MAX_BURST_WORDS,
        )
        if (chunks.isEmpty()) return

        if (chunks.size == 1) {
            launchSingleWordAsync(
                rawText = chunks[0],
                targetScale = targetScale,
                explicitMatch = explicitMatch,
                burstIndex = 0,
                burstCount = 1,
            )
            return
        }

        val job = scope.launch(Dispatchers.Main.immediate) {
            for (idx in chunks.indices) {
                if (idx > 0) delay(WORD_BURST_STAGGER_MS)
                if (!isActive || disposed || !active) break
                launchSingleWordAsync(
                    rawText = chunks[idx],
                    targetScale = targetScale,
                    explicitMatch = null,
                    burstIndex = idx,
                    burstCount = chunks.size,
                )
            }
        }
        trackMainJob(job)
    }

    @MainThread
    private fun launchSingleWordAsync(
        rawText: String,
        targetScale: Float,
        explicitMatch: WordEntry?,
        burstIndex: Int,
        burstCount: Int,
        isAgentBullet: Boolean = false,
        isAgentCardCannon: Boolean = false,
        agentDamage: Int = 1,
        spokenWords: List<String> = emptyList(),
        overrideOrigin: Vector3? = null,
        overrideDir: Vector3? = null,
    ) {
        val displayText = formatDisplayPhrase(rawText)
        if (displayText.isEmpty() || disposed || !active || !rootEntity.valid) return

        val fontStyle = latestState.settings.shadowingFontStyle
        val displayMode = latestState.settings.shadowingTextMode
        val bookWords = latestState.currentBookWords

        val job = scope.launch(Dispatchers.Main.immediate) {
            val prepared = withContext(Dispatchers.Default) {
                prepareWordVisualOffMain(
                    displayText = displayText,
                    explicitMatch = explicitMatch,
                    bookWords = bookWords,
                    fontStyle = fontStyle,
                    displayMode = displayMode,
                )
            }
            if (!isActive || disposed || !active || !rootEntity.valid) return@launch
            spawnPreparedWordBody(
                displayText = displayText,
                prepared = prepared,
                targetScale = targetScale,
                burstIndex = burstIndex,
                burstCount = burstCount,
                isAgentBullet = isAgentBullet,
                isAgentCardCannon = isAgentCardCannon,
                agentDamage = agentDamage,
                spokenWords = spokenWords,
                overrideOrigin = overrideOrigin,
                overrideDir = overrideDir,
            )
        }
        trackMainJob(job)
    }

    private fun prepareWordVisualOffMain(
        displayText: String,
        explicitMatch: WordEntry?,
        bookWords: List<WordEntry>,
        fontStyle: ShadowingFontStyle,
        displayMode: ShadowingTextDisplayMode,
    ): PreparedWordVisual {
        val matched = explicitMatch ?: findMatchingBookWord(displayText, bookWords)
        val isMatchedEn = matched != null
        return when (displayMode) {
            ShadowingTextDisplayMode.EXTRUDED_3D,
            ShadowingTextDisplayMode.EXTRUDED_3D_BACKDROP -> {
                val style = buildExtrudedStyle(displayText, isMatchedEn)
                val preparedText = textFactory.prepareWordGeometry(
                    text = displayText,
                    style = style,
                    typeface = resolveShadowingTypeface(fontStyle),
                )
                PreparedWordVisual.Extruded(
                    matched = matched,
                    isMatchedEn = isMatchedEn,
                    prepared = preparedText,
                    withBackdrop = displayMode == ShadowingTextDisplayMode.EXTRUDED_3D_BACKDROP,
                )
            }
            ShadowingTextDisplayMode.FLAT_CARD -> {
                val widthM = adaptivePlaneWidth(displayText)
                val heightM = widthM * (ShadowingWordPlaneRenderer.TEX_H.toFloat() / ShadowingWordPlaneRenderer.TEX_W.toFloat())
                val bmp = ShadowingWordPlaneRenderer.renderFlatCardBitmap(
                    word = displayText,
                    reading = matched?.reading.orEmpty(),
                    isJapanese = false,
                )
                PreparedWordVisual.FlatCard(
                    matched = matched,
                    isMatchedEn = isMatchedEn,
                    bitmap = bmp,
                    widthM = widthM,
                    heightM = heightM,
                )
            }
            ShadowingTextDisplayMode.LAYERED_3_PLANE -> {
                val widthM = adaptivePlaneWidth(displayText)
                val heightM = widthM * (ShadowingWordPlaneRenderer.TEX_H.toFloat() / ShadowingWordPlaneRenderer.TEX_W.toFloat())
                val bitmaps = List(3) { layerIdx ->
                    ShadowingWordPlaneRenderer.renderLayeredPlaneBitmap(
                        word = displayText,
                        reading = matched?.reading.orEmpty(),
                        isJapanese = false,
                        layerIndex = layerIdx,
                    )
                }
                PreparedWordVisual.LayeredPlanes(
                    matched = matched,
                    isMatchedEn = isMatchedEn,
                    bitmaps = bitmaps,
                    widthM = widthM,
                    heightM = heightM,
                )
            }
        }
    }

    @MainThread
    private fun spawnPreparedWordBody(
        displayText: String,
        prepared: PreparedWordVisual,
        targetScale: Float,
        burstIndex: Int,
        burstCount: Int,
        isAgentBullet: Boolean = false,
        isAgentCardCannon: Boolean = false,
        agentDamage: Int = 1,
        spokenWords: List<String> = emptyList(),
        overrideOrigin: Vector3? = null,
        overrideDir: Vector3? = null,
    ) {
        if (disposed || !active || !rootEntity.valid) return

        while (launchedBodies.size >= MAX_LAUNCHED_WORDS) {
            removeOldestBody()
        }

        val clampedTarget = targetScale.coerceIn(
            VoiceLoudnessMapper.MIN_SCALE,
            VoiceLoudnessMapper.MAX_SCALE,
        )
        val normLoudness = ((clampedTarget - VoiceLoudnessMapper.MIN_SCALE) /
            (VoiceLoudnessMapper.MAX_SCALE - VoiceLoudnessMapper.MIN_SCALE)).coerceIn(0f, 1f)

        val ownedResources = ArrayList<Resource>()
        val builtVisual = instantiatePreparedVisual(
            displayText = displayText,
            prepared = prepared,
            ownedResources = ownedResources,
        ) ?: run {
            closeResourcesSafely(ownedResources)
            return
        }
        val (entity, halfW, halfH, halfD) = builtVisual

        val frame = resolveFixedMouthFrame()
        val headPos = frame.headPos
        val launchDir = overrideDir ?: frame.forward

        val startX = overrideOrigin?.x ?: frame.nozzlePos.x
        val startY = overrideOrigin?.y ?: frame.nozzlePos.y
        val startZ = overrideOrigin?.z ?: frame.nozzlePos.z

        val burstFanRight = if (burstCount > 1) {
            (burstIndex - (burstCount - 1) * 0.5f) * 0.06f
        } else {
            0f
        }
        val speedForward = when {
            isAgentCardCannon -> 8.5f
            isAgentBullet -> 4.95f
            else -> 1.55f + 0.85f * normLoudness
        }
        val vx = launchDir.x * speedForward + frame.right.x * burstFanRight
        val vy = launchDir.y * speedForward + frame.right.y * burstFanRight
        val vz = launchDir.z * speedForward + frame.right.z * burstFanRight
        val yaw = (atan2((headPos.x - startX).toDouble(), (headPos.z - startZ).toDouble()) * 180.0 / PI).toFloat()

        val matched = prepared.matched
        val shatterLetters = if (!isAgentBullet && latestState.settings.voiceCannonLaunchMode == VoiceCannonLaunchMode.WORD_SHATTER) {
            displayText.filter { it in 'a'..'z' || it in 'A'..'Z' }
                .uppercase(Locale.ROOT)
                .take(10)
        } else {
            ""
        }
        val body = LaunchedWordBody(
            displayText = displayText,
            matchedWord = matched,
            entity = entity,
            ownedResources = ownedResources,
            halfW = halfW,
            halfH = halfH,
            halfD = halfD,
            x = startX,
            y = startY,
            z = startZ,
            vx = vx,
            vy = vy,
            vz = vz,
            ageSec = 0f,
            growDurationSec = if (isAgentBullet) 0.14f else GROW_DURATION_SEC,
            targetScale = clampedTarget,
            currentScale = LAUNCH_START_SCALE,
            pitchDeg = if (isAgentBullet) 0f else ((burstIndex % 3) - 1) * 3f,
            yawDeg = yaw,
            rollDeg = if (isAgentBullet) 0f else ((launchedBodies.size % 3) - 1) * 4f,
            angVelPitch = if (isAgentBullet) 0f else ((launchedBodies.size % 3) - 1) * 5.5f,
            angVelYaw = if (isAgentBullet) 0f else ((launchedBodies.size % 2) * 2 - 1) * 7.0f,
            angVelRoll = if (isAgentBullet) 0f else ((launchedBodies.size % 5) - 2) * 4.5f,
            bobPhase = launchedBodies.size * 0.85f,
            isAgentBullet = isAgentBullet,
            isAgentCardCannon = isAgentCardCannon,
            agentDamage = agentDamage,
            spokenWords = spokenWords,
            shatterAfterSec = if (shatterLetters.isNotEmpty()) 0.55f else -1f,
            shatterLetters = shatterLetters,
        )

        rootEntity.addChild(entity)
        applyBodyTransform(body)
        launchedBodies.add(body)
        registerEntityHierarchy(entity, body)

        if (isAgentBullet) {
            val statusMsg = if (agentDamage >= 3) {
                "🔥 满层 3 伤言灵弹！「$displayText」"
            } else if (agentDamage == 2) {
                "⚡ 2 伤强化言灵弹！「$displayText」"
            } else {
                "🔫 射出言灵弹「$displayText」"
            }
            store.updateVoiceCannonHud(
                lastText = displayText,
                lastScale = clampedTarget,
                launchedCount = launchedBodies.size,
                status = statusMsg,
            )
            store.updateVoiceAgentHud { it.copy(statusBanner = statusMsg) }
        } else {
            val matchLabel = matched?.let {
            val concise = MagicWordPlaque3D.formatConciseChineseMeaning(it.meaningZh)
            if (concise.isNotEmpty()) "（$concise）" else ""
        }.orEmpty()
            val burstTag = if (burstCount > 1) " [${burstIndex + 1}/$burstCount]" else ""
            store.updateVoiceCannonHud(
                lastText = displayText,
                lastScale = clampedTarget,
                launchedCount = launchedBodies.size,
                status = "👄 射出「$displayText」$burstTag · 倍率 ${"%.2f".format(clampedTarget)}x$matchLabel",
            )
        }
    }

    private data class WordVisualBuild(
        val entity: Entity,
        val halfW: Float,
        val halfH: Float,
        val halfD: Float,
    )

    @MainThread
    private fun instantiatePreparedVisual(
        displayText: String,
        prepared: PreparedWordVisual,
        ownedResources: MutableList<Resource>,
    ): WordVisualBuild? {
        val group = Entity().apply {
            setName("voice_cannon_word_${System.nanoTime()}")
        }
        return when (prepared) {
            is PreparedWordVisual.Extruded -> {
                val created = if (prepared.prepared != null) {
                    textFactory.createWordEntityFromPrepared(
                        prepared = prepared.prepared,
                        interactable = true,
                    )
                } else {
                    val style = buildExtrudedStyle(displayText, prepared.isMatchedEn)
                    textFactory.createPlaqueFallbackEntity(
                        widthMeters = maxOf(0.18f, displayText.length * 0.045f),
                        heightMeters = 0.075f,
                        depthMeters = style.depthMeters,
                        style = style,
                        interactable = true,
                    )
                } ?: return null

                val (wordEntity, built) = created
                wordEntity.setName("voice_cannon_extruded_${System.nanoTime()}")
                group.addChild(wordEntity)

                if (!prepared.withBackdrop) {
                    WordVisualBuild(
                        entity = group,
                        halfW = (built.widthMeters * 0.5f).coerceIn(0.05f, 0.30f),
                        halfH = (built.heightMeters * 0.5f).coerceIn(0.035f, 0.14f),
                        halfD = (built.depthMeters * 0.5f).coerceIn(0.018f, 0.055f),
                    )
                } else {
                    val boardW = (built.widthMeters + 0.14f).coerceIn(0.28f, 0.72f)
                    val boardH = (built.heightMeters + 0.09f).coerceIn(0.13f, 0.22f)
                    val boardMesh = MeshResource.createBox(
                        BoxOption(Vector3(boardW, boardH, 0.012f))
                            .setTopology(PrimitiveBoxTopology.STANDARD)
                            .setCornerRadius(0.005f)
                            .setName("voice_cannon_backdrop_${System.nanoTime()}"),
                    ).also { ownedResources.add(it) }
                    val tint = if (prepared.isMatchedEn) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW
                    val boardMat = PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
                        setBaseColor(Color4(0.92f, 0.96f, 1.0f, 1f))
                        setEmissiveColor(tint * 0.12f)
                        setOpacity(0.60f)
                        setMetallic(0.08f)
                        setRoughness(0.16f)
                        setDepthWrite(false)
                    }.also { ownedResources.add(it) }
                    val boardEntity = ModelEntity(boardMesh, boardMat).apply {
                        setName("voice_cannon_backdrop_ent_${System.nanoTime()}")
                        components.get<TransformComponent>()?.setPosition(Vector3(0f, 0f, -0.026f))
                        val collider = ShapeResource.createBox(Vector3(boardW, boardH, 0.024f)).also {
                            ownedResources.add(it)
                        }
                        components.set(CollisionComponent(listOf(collider), PhysicsMaterialResource()))
                        components.set(InteractableComponent())
                    }
                    group.addChild(boardEntity)
                    WordVisualBuild(
                        entity = group,
                        halfW = (boardW * 0.5f).coerceIn(0.08f, 0.36f),
                        halfH = (boardH * 0.5f).coerceIn(0.06f, 0.14f),
                        halfD = 0.03f,
                    )
                }
            }
            is PreparedWordVisual.FlatCard -> {
                addTexturedWordPlane(
                    group = group,
                    name = "voice_cannon_flat_${System.nanoTime()}",
                    bitmap = prepared.bitmap,
                    widthM = prepared.widthM,
                    heightM = prepared.heightM,
                    zOffset = 0f,
                    depthWrite = true,
                    withCollider = true,
                    ownedResources = ownedResources,
                )
                WordVisualBuild(
                    entity = group,
                    halfW = prepared.widthM * 0.5f,
                    halfH = prepared.heightM * 0.5f,
                    halfD = 0.024f,
                )
            }
            is PreparedWordVisual.LayeredPlanes -> {
                val zOffsets = floatArrayOf(-0.018f, 0f, 0.018f)
                val scales = floatArrayOf(1.030f, 1.015f, 1.0f)
                for (layerIdx in 0..2) {
                    val plane = addTexturedWordPlane(
                        group = group,
                        name = "voice_cannon_layer${layerIdx}_${System.nanoTime()}",
                        bitmap = prepared.bitmaps[layerIdx],
                        widthM = prepared.widthM,
                        heightM = prepared.heightM,
                        zOffset = zOffsets[layerIdx],
                        depthWrite = layerIdx == 2,
                        withCollider = layerIdx == 1,
                        ownedResources = ownedResources,
                    )
                    val s = scales[layerIdx]
                    plane.components.get<TransformComponent>()?.setScaleVector(Vector3(s, s, 1f))
                }
                WordVisualBuild(
                    entity = group,
                    halfW = prepared.widthM * 0.52f,
                    halfH = prepared.heightM * 0.52f,
                    halfD = 0.030f,
                )
            }
        }
    }

    private fun buildExtrudedStyle(
        displayText: String,
        isMatchedEn: Boolean,
    ): Text3DStyle {
        val face = if (isMatchedEn) {
            Color4(0.98f, 0.84f, 0.24f, 1f)
        } else {
            Color4(0.32f, 0.88f, 1.0f, 1f)
        }
        val side = if (isMatchedEn) {
            Color4(0.46f, 0.30f, 0.06f, 1f)
        } else {
            Color4(0.10f, 0.34f, 0.48f, 1f)
        }
        return Text3DStyle(
            textSizePx = 88f,
            depthMeters = 0.026f,
            scaleMeters = adaptiveScaleForPhrase(displayText),
            faceColor = face,
            faceEmissiveColor = face,
            faceEmissiveIntensity = 0.28f,
            sideColor = side,
            sideEmissiveColor = side,
            sideEmissiveIntensity = 0.06f,
            accentGlowColor = if (isMatchedEn) COLOR_GOLD_GLOW else COLOR_CYAN_GLOW,
            metallic = 0.08f,
            roughness = 0.50f,
            sideMetallic = 0.12f,
            sideRoughness = 0.56f,
            lowPolyFlatSides = true,
        )
    }

    private fun resolveShadowingTypeface(@Suppress("UNUSED_PARAMETER") style: ShadowingFontStyle): Typeface =
        Typeface.DEFAULT_BOLD

    private fun addTexturedWordPlane(
        group: Entity,
        name: String,
        bitmap: Bitmap,
        widthM: Float,
        heightM: Float,
        zOffset: Float,
        depthWrite: Boolean,
        withCollider: Boolean,
        ownedResources: MutableList<Resource>,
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
            .also { ownedResources.add(it) }
        val tex = TextureResource(
            bitmap,
            TextureCreateOption().apply {
                this.name = "${name}_tex_${System.nanoTime()}"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.NONE
            },
        ).also { ownedResources.add(it) }
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(depthWrite)
            setApplyToneMapping(false)
        }.also { ownedResources.add(it) }

        return ModelEntity(mesh, mat).apply {
            setName(name)
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 0f, zOffset))
            if (withCollider) {
                val collider = ShapeResource.createBox(Vector3(widthM, heightM, 0.032f)).also {
                    ownedResources.add(it)
                }
                components.set(CollisionComponent(listOf(collider), PhysicsMaterialResource()))
                components.set(InteractableComponent())
            }
            group.addChild(this)
        }
    }

    private fun startPhysicsLoop() {
        physicsJob?.cancel()
        physicsJob = scope.launch(Dispatchers.Main.immediate) {
            var prevFrameNs = System.nanoTime()
            var elapsedSec = 0f
            while (isActive && active && !disposed) {
                val nowNs = System.nanoTime()
                val dt = ((nowNs - prevFrameNs) / 1_000_000_000f).coerceIn(0.004f, 0.050f)
                prevFrameNs = nowNs
                elapsedSec += dt
                if (latestState.magicPlayKind != MagicPlayKind.AGENT &&
                    latestState.settings.voiceCannonLaunchMode == VoiceCannonLaunchMode.SOUND_RAPID_LETTERS
                ) {
                    val nowMs = System.currentTimeMillis()
                    if (rapidSoundGate.isFiring(nowMs) && nowMs - lastRapidShotMs >= RAPID_FIRE_INTERVAL_MS) {
                        lastRapidShotMs = nowMs
                        fireSingleRapidColorLetter(rms = rapidSoundGate.currentRms())
                    }
                }
                updateTrackedSwatters(dt)
                updateHudFollowPose(dt)
                stepWordBodies(dt, elapsedSec)
                if (latestState.magicPlayKind == MagicPlayKind.AGENT) {
                    stepAgentSimulation(dt, elapsedSec)
                }
                stepShockwaveRings(dt)
                delay(16L)
            }
        }
    }

    private fun updateAgentArenaBasisFromMouth() {
        val frame = resolveFixedMouthFrame()
        agentOrigin = frame.headPos
        val flatLen = sqrt(frame.forward.x * frame.forward.x + frame.forward.z * frame.forward.z).coerceAtLeast(1e-3f)
        agentFwd = Vector3(frame.forward.x / flatLen, 0f, frame.forward.z / flatLen)
        agentRight = Vector3(-agentFwd.z, 0f, agentFwd.x)
        agentYawDeg = (atan2((-agentFwd.x).toDouble(), (-agentFwd.z).toDouble()) * 180.0 / PI).toFloat()
    }

    private fun formatStagePhaseLabel(): String {
        val s = agentStageScheduler.stage
        val theme = VoiceAgentGameLogic.stageThemeTitle(s)
        return when {
            agentStageScheduler.timelinePausedForBoss && agentStageScheduler.activeBossPhase == StageEventKind.FINAL_BOSS ->
                "第 $s 关 · $theme · 👑 关底 Boss 战"
            agentStageScheduler.timelinePausedForBoss && agentStageScheduler.activeBossPhase == StageEventKind.MID_BOSS ->
                "第 $s 关 · $theme · ⚔️ 中场 Boss 战"
            else -> {
                val totalSec = agentStageScheduler.stageElapsedSec.toInt().coerceAtLeast(0)
                val mm = totalSec / 60
                val ss = totalSec % 60
                "第 $s 关 · $theme · %02d:%02d".format(Locale.ROOT, mm, ss)
            }
        }
    }

    private fun syncAgentHudAndRecord(banner: String? = null) {
        val newlyBrokeRecord = !agentBrokeRecord && agentScore > agentRunInitialBestScore && agentScore > 0
        if (newlyBrokeRecord) {
            agentBrokeRecord = true
            if (agentRunInitialBestScore > 0 && latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseNewRecord()
            }
        }
        store.recordVoiceAgentBest(agentScore)
        val bestNow = maxOf(store.state.value.settings.voiceAgentBestScore, agentScore)
        val dmg = VoiceAgentGameLogic.computeComboDamage(agentCombo)
        val mult = VoiceAgentGameLogic.computeScoreMultiplier(agentCombo)
        val bossBars = agentEnemies
            .filter { it.isBoss && it.alive && !it.knockFlying }
            .map { AgentBossBar(letter = it.letter.uppercaseChar(), hp = it.hp, maxHp = it.maxHp) }
        val rank = VoiceAgentGameLogic.computeAgentRank(
            score = agentScore,
            maxCombo = agentMaxCombo,
            uniqueWords = agentUsedWords.size,
            stage = agentStageScheduler.stage,
        )
        val activeEnemyUpper = agentEnemies.asSequence()
            .filter { it.alive && !it.knockFlying }
            .map { it.letter.uppercaseChar() }
            .toSet()
        val hasBoss = bossBars.isNotEmpty()
        val cardsUi = agentWordCardManager.activeCardSnapshots().map { snap ->
            AgentWordCardUi(
                word = snap.card.word,
                meaningZh = snap.card.meaningZh,
                initialLetter = snap.card.initialLetter,
                remainingRotateFraction = snap.remainingRotateFraction,
                matchesActiveEnemy = snap.card.initialLetter.uppercaseChar() in activeEnemyUpper,
            )
        }
        val floatingCount = agentFloatingLetters.count { it.alive && (it.isFloatingIdle || it.isGravityCaptured) } +
            launchedBodies.count { it.alive && it.isAgentBullet && (it.isAgentFloatingIdle || it.isGravityCaptured) }
        val handModeName = agentHandEval.mode.name
        val handModeLabel = when (agentHandEval.mode) {
            HandGravityGestureMath.AgentHandCombatMode.KAMEHAMEHA ->
                "🙌 双掌合拢 · 念出短句释放字母灵魂迸流！"
            HandGravityGestureMath.AgentHandCombatMode.RIGHT_GRAVITY_FIST ->
                "✊ 右手引力吸拢中（空间残留 $floatingCount）· 张掌轰出！"
            HandGravityGestureMath.AgentHandCombatMode.RIGHT_GRAVITY_BLAST ->
                "💥 右手张掌引力爆射！"
            HandGravityGestureMath.AgentHandCombatMode.RIGHT_CARD_PALM ->
                "🖐️ 右手张掌词卡就绪 · 念出上方词卡发射重炮"
            HandGravityGestureMath.AgentHandCombatMode.FINGER_GUN ->
                if (agentHandEval.guns.size >= 2) "👆👆 双枪连射就绪 · 发声即沿食指扫射！"
                else "👆 单枪连射就绪 · 发声即沿食指发射随机字母！"
            HandGravityGestureMath.AgentHandCombatMode.IDLE ->
                "👆 比枪连射 · 🖐️ 右掌词卡 · ✊ 右拳引力 · 🙌 双掌大招"
        }
        store.updateVoiceAgentHud { prev ->
            prev.copy(
                hp = agentHp,
                score = agentScore,
                bestScore = bestNow,
                isNewRecord = agentBrokeRecord,
                dodges = agentDodges,
                blocks = agentBlocks,
                kills = agentKills,
                stage = agentStageScheduler.stage,
                stageThemeTitle = VoiceAgentGameLogic.stageThemeTitle(agentStageScheduler.stage),
                stagePhaseLabel = formatStagePhaseLabel(),
                combo = agentCombo,
                maxCombo = agentMaxCombo,
                bulletDamage = dmg,
                scoreMultiplier = mult,
                uniqueWordsUsed = agentUsedWords.size,
                paused = agentPaused,
                isCountingDown = agentIsCountingDown,
                countdownNumber = agentCountdownNumber,
                invulnerable = agentInvulnSec > 0f,
                aimTargetLetter = agentAimTargetLetter,
                leftThreatCount = agentLeftThreats,
                rightThreatCount = agentRightThreats,
                behindThreatCount = agentBehindThreats,
                activeBossBars = bossBars,
                rank = rank,
                spokenWordsSummary = agentUsedWordOrder.toList(),
                activeHandMode = handModeName,
                handModeLabel = handModeLabel,
                wordCards = cardsUi,
                nextCardRefillSec = agentWordCardManager.nextRefillRemainingSec(if (hasBoss) 9.0f else 12.0f),
                floatingAmmoCount = floatingCount,
                leftWeaponName = if (leftShotgunAmmo > 0) "💥散弹" else "🔫手枪",
                leftAmmo = if (leftShotgunAmmo > 0) leftShotgunAmmo else leftPistolAmmo,
                leftAmmoMax = if (leftShotgunAmmo > 0) leftShotgunCap else AGENT_PISTOL_MAG_SIZE,
                leftReloading = leftReloadSec > 0f,
                rightWeaponName = if (rightSmgAmmo > 0) "⚡冲锋" else "🔫手枪",
                rightAmmo = if (rightSmgAmmo > 0) rightSmgAmmo else rightPistolAmmo,
                rightAmmoMax = if (rightSmgAmmo > 0) rightSmgCap else AGENT_PISTOL_MAG_SIZE,
                rightReloading = rightReloadSec > 0f,
                kamehamehaPhrase = agentCurrentUltimatePhrase.phrase,
                kamehamehaPhraseMeaning = agentCurrentUltimatePhrase.meaningZh,
                kamehamehaCooldownSec = 0f,
                kamehamehaEnergy = agentKamehamehaEnergy,
                kamehamehaEnergyMax = AGENT_KAMEHAMEHA_ENERGY_MAX,
                kamehamehaFiringSec = agentKamehamehaFiringSec,
                gameOver = agentGameOver,
                damagedWords = emptyList(),
                statusBanner = banner ?: prev.statusBanner,
            )
        }
    }

    private fun startAgentBgm(isBoss: Boolean, forceNext: Boolean = false) {
        if (disposed || !active || !latestState.settings.enableSpatialChimes) {
            stopAgentBgm()
            return
        }
        if (!forceNext && agentBgmPlayer != null && agentBgmTrackPath != null) {
            runCatching { if (agentBgmPlayer?.isPlaying == false && !agentPaused) agentBgmPlayer?.start() }
            return
        }
        val prevPath = agentBgmTrackPath
        stopAgentBgm()
        val candidates = RETRO_BGM_TRACKS.filter { it != prevPath }.ifEmpty { RETRO_BGM_TRACKS }
        val targetPath = candidates[Random.nextInt(candidates.size)]
        val afd = runCatching { context.assets.openFd(targetPath) }.getOrNull() ?: return
        runCatching {
            val mp = android.media.MediaPlayer()
            mp.setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_GAME)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.isLooping = false
            mp.setVolume(AGENT_BGM_VOLUME, AGENT_BGM_VOLUME)
            mp.setOnCompletionListener { completed ->
                if (agentBgmPlayer === completed && !disposed && active && !agentGameOver) {
                    startAgentBgm(isBoss = agentStageScheduler.timelinePausedForBoss, forceNext = true)
                }
            }
            mp.setOnErrorListener { failed, _, _ ->
                if (agentBgmPlayer === failed) {
                    stopAgentBgm()
                }
                true
            }
            mp.prepare()
            if (!agentPaused && !agentGameOver && active && !disposed) {
                mp.start()
            }
            agentBgmPlayer = mp
            agentBgmTrackPath = targetPath
        }.onFailure {
            runCatching { afd.close() }
        }
    }

    private fun pauseAgentBgm() {
        runCatching {
            if (agentBgmPlayer?.isPlaying == true) agentBgmPlayer?.pause()
        }
    }

    private fun resumeAgentBgm() {
        if (!latestState.settings.enableSpatialChimes || agentGameOver || !active || disposed) return
        if (agentBgmPlayer != null) {
            runCatching { if (agentBgmPlayer?.isPlaying == false) agentBgmPlayer?.start() }
        } else {
            startAgentBgm(isBoss = agentStageScheduler.timelinePausedForBoss)
        }
    }

    private fun stopAgentBgm() {
        agentBgmPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        agentBgmPlayer = null
        agentBgmTrackPath = null
    }

    private fun clearAgentEventBanner() {
        agentEventBannerJob?.cancel()
        agentEventBannerJob = null
        agentEventBannerEntity?.let { destroyEntitySafely(it) }
        agentEventBannerEntity = null
        agentEventBannerResources.asReversed().forEach { runCatching { if (it.valid) it.close() } }
        agentEventBannerResources.clear()
    }

    private fun showAgentEventBanner(
        headline: String,
        subtitle: String,
        accentColorInt: Int,
        durationMs: Long = 1600L,
        persistent: Boolean = false,
    ) {
        if (disposed || !active || !rootEntity.valid) return
        clearAgentEventBanner()
        val headPos = resolveHeadCenter()
        val yawRad = Math.toRadians(hudFollowYawDeg.toDouble())
        val fx = (-sin(yawRad)).toFloat()
        val fz = (-cos(yawRad)).toFloat()
        val bannerPos = Vector3(
            x = headPos.x + fx * 1.85f,
            y = headPos.y + 0.14f,
            z = headPos.z + fz * 1.85f,
        )
        val (ent, res) = VoiceDefenseVisualFactory.createSaoDuelBannerQuad(
            headline = headline,
            subtitle = subtitle,
            accentColorInt = accentColorInt,
            isNumeral = false,
        )
        ent.components.get<TransformComponent>()?.apply {
            setPosition(bannerPos)
            setEulerAngles(EulerAngles(0f, hudFollowYawDeg, 0f))
            setScaleVector(Vector3(0.66f, 0.66f, 0.66f))
        }
        rootEntity.addChild(ent)
        agentEventBannerEntity = ent
        agentEventBannerResources.addAll(res)
        agentEventBannerJob = scope.launch(Dispatchers.Main.immediate) {
            val animSteps = 10
            for (step in 1..animSteps) {
                if (!isActive || disposed || !ent.valid) return@launch
                val u = step.toFloat() / animSteps.toFloat()
                val s = 0.66f + (1.02f - 0.66f) * u
                ent.components.get<TransformComponent>()?.setScaleVector(Vector3(s, s, s))
                delay(20L)
            }
            if (!persistent) {
                delay((durationMs - 200L).coerceAtLeast(200L))
                clearAgentEventBanner()
            }
        }
    }

    private fun clearAgentCountdownVisuals() {
        agentCountdownJob?.cancel()
        agentCountdownJob = null
        for (ent in agentCountdownEntities) {
            destroyEntitySafely(ent)
        }
        agentCountdownEntities.clear()
        agentCountdownResources.asReversed().forEach { runCatching { if (it.valid) it.close() } }
        agentCountdownResources.clear()
        clearAgentEventBanner()
        stopAgentBgm()
        agentIsCountingDown = false
        agentCountdownNumber = 0
    }

    private fun startAgentMode() {
        clearAgentEntities()
        if (!alphabetLibPreloaded) {
            alphabetLib.preloadAll()
            alphabetLibPreloaded = true
        }
        ensureRapidRainbowPool()
        prewarmRapidLetterMeshesAsync(latestState.settings.shadowingFontStyle)
        updateAgentArenaBasisFromMouth()

        agentHp = agentMaxHp
        agentScore = 0
        agentDodges = 0
        agentBlocks = 0
        agentKills = 0
        agentCombo = 0
        agentMaxCombo = 0
        agentPaused = false
        agentInvulnSec = 0f
        agentAimTargetLetter = null
        agentLeftThreats = 0
        agentRightThreats = 0
        agentBehindThreats = 0
        agentGameOver = false
        agentLetterBag.clear()
        agentUsedWords.clear()
        agentUsedWordOrder.clear()
        agentStageScheduler.reset(startStage = 1)
        agentWaveCounter = 0
        lastAgentFormationKind = null
        pendingFormationSpawns.clear()
        lastAgentHudTickMs = 0L
        lastAgentRadarTickMs = 0L
        agentShuffledDeck.clear()
        agentShuffledDeck.addAll(VoiceAgentGameLogic.buildShuffledWordDeck(latestState.currentBookWords))
        agentWordCardManager.reset(
            deck = agentShuffledDeck,
            activeEnemyLetters = emptySet(),
            usedWords = agentUsedWords,
        )
        agentCurrentUltimatePhrase = VoiceAgentGameLogic.pickUltimatePhrase(agentShuffledDeck)
        agentHandEval = HandGravityGestureMath.AgentDualHandEvaluation(
            mode = HandGravityGestureMath.AgentHandCombatMode.IDLE,
        )
        agentRightGravityActive = false
        agentRightGravityHoldFrames = 0
        agentRightBlastHoldFrames = 0
        agentLastGunShotMs = 0L
        agentLastLeftGunShotMs = 0L
        agentLastRightGunShotMs = 0L
        leftPistolAmmo = AGENT_PISTOL_MAG_SIZE
        leftShotgunAmmo = 0
        leftShotgunCap = 0
        leftShotgunMagRemaining = 0
        leftReloadSec = 0f
        rightPistolAmmo = AGENT_PISTOL_MAG_SIZE
        rightSmgAmmo = 0
        rightSmgCap = 0
        rightSmgMagRemaining = 0
        rightReloadSec = 0f
        agentPickupTimerSec = 0f
        nextPickupKindToggle = false
        agentKamehamehaCooldownSec = 0f
        agentKamehamehaEnergy = AGENT_KAMEHAMEHA_ENERGY_MAX
        agentKamehamehaFiringSec = 0f
        agentKamehamehaSpawnAccum = 0f
        agentKamehamehaSpawnedCount = 0
        agentKamehamehaBeamTickAccum = 0f
        agentLastCardHudTickMs = 0L
        agentStageBreatherSec = 0f
        agentOrbTrailAccum = 0f
        agentRunInitialBestScore = store.state.value.settings.voiceAgentBestScore
        agentBrokeRecord = false

        agentIsCountingDown = true
        agentCountdownNumber = 3
        syncAgentHudAndRecord(
            banner = "⏱ 准备开始 3… 看准大写字母喊出对应首字母新词发射！",
        )
        store.updateVoiceCannonHud(
            launchedCount = 0,
            status = "⏱ 言灵特工倒计时中… 准备迎战空中传送门！",
        )
        syncAgentAsrHotwords()

        agentCountdownJob = scope.launch(Dispatchers.Main.immediate) {
            for (n in 3 downTo 1) {
                if (!isActive || !active || disposed || latestState.magicPlayKind != MagicPlayKind.AGENT) return@launch
                agentCountdownNumber = n
                syncAgentHudAndRecord(banner = "⏱ READY... $n")
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playDefenseHint()
                }
                for (ent in agentCountdownEntities) destroyEntitySafely(ent)
                agentCountdownEntities.clear()
                agentCountdownResources.asReversed().forEach { runCatching { if (it.valid) it.close() } }
                agentCountdownResources.clear()
                if (rootEntity.valid) {
                    val frame = resolveFixedMouthFrame()
                    val flatLen = sqrt(frame.forward.x * frame.forward.x + frame.forward.z * frame.forward.z).coerceAtLeast(1e-3f)
                    val fx = frame.forward.x / flatLen
                    val fz = frame.forward.z / flatLen
                    val bannerPos = Vector3(frame.headPos.x + fx * 1.85f, frame.headPos.y + 0.04f, frame.headPos.z + fz * 1.85f)
                    val bannerYaw = (atan2((-fx).toDouble(), (-fz).toDouble()) * 180.0 / PI).toFloat()
                    val (ent, res) = VoiceDefenseVisualFactory.createSaoDuelBannerQuad(
                        headline = n.toString(),
                        subtitle = "READY",
                        accentColorInt = if (n == 1) 0xFFF59E0B.toInt() else 0xFF38BDF8.toInt(),
                        isNumeral = true,
                    )
                    ent.components.get<TransformComponent>()?.apply {
                        setPosition(bannerPos)
                        setEulerAngles(EulerAngles(0f, bannerYaw, 0f))
                        setScaleVector(Vector3(0.55f, 0.55f, 0.55f))
                    }
                    rootEntity.addChild(ent)
                    agentCountdownEntities.add(ent)
                    agentCountdownResources.addAll(res)
                }
                val totalSteps = 24
                for (step in 0..totalSteps) {
                    if (!isActive || !active || disposed || latestState.magicPlayKind != MagicPlayKind.AGENT) return@launch
                    val t = step.toFloat() / totalSteps.toFloat()
                    val s = if (t < 0.30f) {
                        0.55f + (1.14f - 0.55f) * (t / 0.30f)
                    } else {
                        1.14f + (0.98f - 1.14f) * ((t - 0.30f) / 0.70f)
                    }
                    for (ent in agentCountdownEntities) {
                        if (ent.valid) ent.components.get<TransformComponent>()?.setScaleVector(Vector3(s, s, s))
                    }
                    delay(30L)
                }
                for (ent in agentCountdownEntities) destroyEntitySafely(ent)
                agentCountdownEntities.clear()
                agentCountdownResources.asReversed().forEach { runCatching { if (it.valid) it.close() } }
                agentCountdownResources.clear()
                delay(75L)
            }
            if (!isActive || !active || disposed || latestState.magicPlayKind != MagicPlayKind.AGENT) return@launch
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseGameStart(false)
            }
            if (rootEntity.valid) {
                val frame = resolveFixedMouthFrame()
                val flatLen = sqrt(frame.forward.x * frame.forward.x + frame.forward.z * frame.forward.z).coerceAtLeast(1e-3f)
                val fx = frame.forward.x / flatLen
                val fz = frame.forward.z / flatLen
                val bannerPos = Vector3(frame.headPos.x + fx * 1.85f, frame.headPos.y + 0.04f, frame.headPos.z + fz * 1.85f)
                val bannerYaw = (atan2((-fx).toDouble(), (-fz).toDouble()) * 180.0 / PI).toFloat()
                val (ent, res) = VoiceDefenseVisualFactory.createSaoDuelBannerQuad(
                    headline = "GO!",
                    subtitle = "🗣️ 大声说英语发射攻击！",
                    accentColorInt = 0xFFF3CE74.toInt(),
                    isNumeral = false,
                )
                ent.components.get<TransformComponent>()?.apply {
                    setPosition(bannerPos)
                    setEulerAngles(EulerAngles(0f, bannerYaw, 0f))
                    setScaleVector(Vector3(0.68f, 0.68f, 0.68f))
                }
                rootEntity.addChild(ent)
                agentCountdownEntities.add(ent)
                agentCountdownResources.addAll(res)
                val goSteps = 42
                for (step in 0..goSteps) {
                    if (!isActive || !active || disposed || latestState.magicPlayKind != MagicPlayKind.AGENT) return@launch
                    val t = step.toFloat() / goSteps.toFloat()
                    val s = if (t < 0.20f) {
                        0.68f + (1.12f - 0.68f) * (t / 0.20f)
                    } else {
                        1.12f + (1.0f - 1.12f) * ((t - 0.20f) / 0.80f)
                    }
                    if (ent.valid) ent.components.get<TransformComponent>()?.setScaleVector(Vector3(s, s, s))
                    delay(30L)
                }
                for (e in agentCountdownEntities) destroyEntitySafely(e)
                agentCountdownEntities.clear()
                agentCountdownResources.asReversed().forEach { runCatching { if (it.valid) it.close() } }
                agentCountdownResources.clear()
            }
            if (!isActive || !active || disposed || latestState.magicPlayKind != MagicPlayKind.AGENT) return@launch
            agentIsCountingDown = false
            agentCountdownNumber = 0
            if (!latestState.voiceCannonMicActive) {
                startAsrListening()
            }
            updateAgentArenaBasisFromMouth()
            startAgentBgm(isBoss = false)
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseGameStart(false)
            }
            syncAgentHudAndRecord(
                banner = "🌀 第 1 关开启！说出怪物首字母开头的英文词发射攻击 · 换新词叠加 Combo！",
            )
            store.updateVoiceCannonHud(
                launchedCount = 0,
                status = "🌀 言灵特工已就绪！面向大写字母喊出对应首字母英文词发射击退",
            )
        }
    }

    private fun ensurePortalQuadMesh(): MeshResource {
        sharedPortalQuadMesh?.takeIf { it.valid }?.let { return it }
        val topV = CurvedPageMeshBuilder.detectBitmapTopV()
        val botV = 1f - topV
        val h = 0.56f
        val n = Vector3(0f, 0f, 1f)
        val model = MeshModel(
            positions = listOf(
                Vector3(-h, -h, 0f),
                Vector3(h, -h, 0f),
                Vector3(h, h, 0f),
                Vector3(-h, h, 0f),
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
        return MeshResource.createWithMeshModel(model = model, bounds = null, name = "agent_portal_vortex_quad").apply {
            toGlobal()
            sharedPortalQuadMesh = this
        }
    }

    private fun ensurePortalVortexTexture(isBoss: Boolean): TextureResource {
        val existing = if (isBoss) portalBossTex else portalNormalTex
        existing?.takeIf { it.valid }?.let { return it }

        val size = 512
        val cx = size * 0.5f
        val cy = size * 0.5f
        val radius = size * 0.48f
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // 1. Deep cosmic core with smooth radial alpha falloff to 0 at edge (zero hard plastic border!)
        val bgColors = if (isBoss) {
            intArrayOf(
                android.graphics.Color.argb(245, 22, 4, 8),
                android.graphics.Color.argb(235, 130, 18, 18),
                android.graphics.Color.argb(210, 245, 158, 11),
                android.graphics.Color.argb(120, 253, 224, 71),
                android.graphics.Color.argb(0, 253, 224, 71),
            )
        } else {
            intArrayOf(
                android.graphics.Color.argb(245, 6, 10, 28),
                android.graphics.Color.argb(230, 46, 20, 110),
                android.graphics.Color.argb(210, 14, 165, 233),
                android.graphics.Color.argb(120, 56, 239, 255),
                android.graphics.Color.argb(0, 56, 239, 255),
            )
        }
        val bgStops = floatArrayOf(0f, 0.36f, 0.68f, 0.86f, 1.0f)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy, radius, bgColors, bgStops, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(cx, cy, radius, bgPaint)

        // 2. Six vivid spiral vortex energy arms so Z-rotation is unmistakably dynamic
        val armPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val armCount = 6
        for (arm in 0 until armCount) {
            val baseAngle = arm * (2.0 * PI / armCount)
            val path = Path()
            val steps = 28
            for (s in 0..steps) {
                val u = s.toFloat() / steps.toFloat()
                val r = radius * (0.12f + 0.78f * u)
                val theta = baseAngle + u * 2.45
                val px = cx + (cos(theta) * r).toFloat()
                val py = cy + (sin(theta) * r).toFloat()
                if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            armPaint.strokeWidth = 14f
            armPaint.color = if (isBoss) {
                if (arm % 2 == 0) android.graphics.Color.argb(220, 254, 240, 138)
                else android.graphics.Color.argb(210, 248, 113, 113)
            } else {
                if (arm % 2 == 0) android.graphics.Color.argb(225, 103, 232, 249)
                else android.graphics.Color.argb(210, 192, 132, 252)
            }
            canvas.drawPath(path, armPaint)

            armPaint.strokeWidth = 5f
            armPaint.color = android.graphics.Color.argb(240, 255, 255, 255)
            canvas.drawPath(path, armPaint)
        }

        // 3. Bright glowing rim ring + starlight speckles
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 10f
            color = if (isBoss) android.graphics.Color.argb(245, 253, 224, 71)
            else android.graphics.Color.argb(245, 56, 239, 255)
        }
        canvas.drawCircle(cx, cy, radius * 0.80f, rimPaint)

        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.argb(235, 255, 255, 255)
        }
        val rng = Random(if (isBoss) 991 else 773)
        repeat(28) {
            val a = rng.nextDouble() * 2.0 * PI
            val r = radius * (0.20f + rng.nextFloat() * 0.68f)
            val sx = cx + (cos(a) * r).toFloat()
            val sy = cy + (sin(a) * r).toFloat()
            canvas.drawCircle(sx, sy, 2.5f + rng.nextFloat() * 4.5f, starPaint)
        }

        val tex = TextureResource(
            bmp,
            TextureCreateOption().apply {
                this.name = if (isBoss) "agent_portal_boss_tex" else "agent_portal_normal_tex"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.NONE
            },
        ).apply { toGlobal() }
        bmp.recycle()
        if (isBoss) portalBossTex = tex else portalNormalTex = tex
        return tex
    }

    private fun spawnAgentSparkBurst(
        pos: Vector3,
        count: Int,
        colorKind: Int, // 0=cyan, 1=gold, 2=crimson, 3=mint
        speedScale: Float = 1.0f,
    ) {
        if (!rootEntity.valid || disposed || !active) return
        val mesh = sharedSparkMesh?.takeIf { it.valid } ?: MeshResource.createBox(Vector3(0.036f, 0.036f, 0.036f), 0.006f).apply {
            toGlobal()
            sharedSparkMesh = this
        }
        val mat = when (colorKind) {
            1 -> sparkGoldMat?.takeIf { it.valid } ?: PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(1.0f, 0.85f, 0.22f, 1f))
                setEmissiveColor(Color4(1.0f, 0.70f, 0.10f, 1f) * 1.4f)
                setRoughness(0.2f)
                toGlobal()
                sparkGoldMat = this
            }
            2 -> sparkCrimsonMat?.takeIf { it.valid } ?: PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(1.0f, 0.28f, 0.30f, 1f))
                setEmissiveColor(Color4(1.0f, 0.16f, 0.18f, 1f) * 1.4f)
                setRoughness(0.2f)
                toGlobal()
                sparkCrimsonMat = this
            }
            3 -> sparkMintMat?.takeIf { it.valid } ?: PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.22f, 0.96f, 0.68f, 1f))
                setEmissiveColor(Color4(0.16f, 0.90f, 0.56f, 1f) * 1.3f)
                setRoughness(0.2f)
                toGlobal()
                sparkMintMat = this
            }
            else -> sparkCyanMat?.takeIf { it.valid } ?: PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.24f, 0.90f, 1.0f, 1f))
                setEmissiveColor(Color4(0.18f, 0.80f, 1.0f, 1f) * 1.35f)
                setRoughness(0.2f)
                toGlobal()
                sparkCyanMat = this
            }
        }
        repeat(count) {
            while (agentSparks.size >= 36) {
                val oldest = agentSparks.removeAt(0)
                destroyEntitySafely(oldest.entity)
            }
            val theta = Random.nextFloat() * (2f * PI.toFloat())
            val elev = (Random.nextFloat() - 0.35f) * 1.4f
            val spd = (1.1f + Random.nextFloat() * 1.8f) * speedScale
            val ent = ModelEntity(mesh, mat).apply {
                setName("agent_spark_${System.nanoTime()}")
                components.get<TransformComponent>()?.setPosition(pos)
            }
            rootEntity.addChild(ent)
            agentSparks.add(
                AgentSparkParticle(
                    entity = ent,
                    x = pos.x,
                    y = pos.y,
                    z = pos.z,
                    vx = cos(theta) * spd,
                    vy = elev * spd + 0.5f,
                    vz = sin(theta) * spd,
                    spinSpeed = (Random.nextFloat() - 0.5f) * 480f,
                    durationSec = 0.42f + Random.nextFloat() * 0.24f,
                ),
            )
        }
    }

    private fun stepAgentSparks(dt: Float) {
        if (agentSparks.isEmpty()) return
        val iter = agentSparks.iterator()
        while (iter.hasNext()) {
            val sp = iter.next()
            sp.ageSec += dt
            if (sp.ageSec >= sp.durationSec || !sp.entity.valid) {
                destroyEntitySafely(sp.entity)
                iter.remove()
                continue
            }
            sp.vy -= 4.2f * dt
            sp.x += sp.vx * dt
            sp.y += sp.vy * dt
            sp.z += sp.vz * dt
            val remain = (1f - sp.ageSec / sp.durationSec).coerceIn(0.05f, 1f)
            sp.entity.components.get<TransformComponent>()?.apply {
                setPosition(Vector3(sp.x, sp.y, sp.z))
                setEulerAngles(EulerAngles(sp.ageSec * sp.spinSpeed, sp.ageSec * sp.spinSpeed * 0.7f, 0f))
                setScaleVector(Vector3(remain, remain, remain))
            }
        }
    }

    private fun spawnAgentPortal(
        pos: Vector3,
        yawDeg: Float,
        isBoss: Boolean,
    ) {
        if (!rootEntity.valid || disposed || !active) return
        val owned = ArrayList<Resource>()
        val quadMesh = ensurePortalQuadMesh()
        val vortexTex = ensurePortalVortexTexture(isBoss)
        val runeMesh = sharedPortalRuneMesh?.takeIf { it.valid } ?: MeshResource.createBox(
            Vector3(0.11f, 0.036f, 0.036f),
            0.008f,
        ).apply {
            toGlobal()
            sharedPortalRuneMesh = this
        }

        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val vortexMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(vortexTex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { owned.add(it) }

        val runeMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            if (isBoss) {
                setBaseColor(Color4(1.0f, 0.82f, 0.20f, 1f))
                setEmissiveColor(Color4(1.0f, 0.54f, 0.08f, 1f) * 1.25f)
            } else {
                setBaseColor(Color4(0.24f, 0.90f, 1.0f, 1f))
                setEmissiveColor(Color4(0.45f, 0.65f, 1.0f, 1f) * 1.20f)
            }
            setMetallic(0.65f)
            setRoughness(0.18f)
        }.also { owned.add(it) }

        val targetScale = if (isBoss) 1.95f else 1.35f
        val portalRoot = Entity().apply {
            setName("agent_portal_${System.nanoTime()}")
            components.get<TransformComponent>()?.apply {
                setPosition(pos)
                setEulerAngles(EulerAngles(0f, yawDeg, 0f))
                setScaleVector(Vector3(0.08f, 0.08f, 0.08f))
            }
        }

        // 8 discrete opaque glowing rune segments orbiting in outer ring (clearly visible rotation!)
        val outerSpin = Entity().apply { setName("agent_portal_outer_spin") }
        val runeCount = 8
        val ringR = 0.48f
        for (i in 0 until runeCount) {
            val angleDeg = i * (360f / runeCount)
            val rad = Math.toRadians(angleDeg.toDouble())
            val rx = (cos(rad) * ringR).toFloat()
            val ry = (sin(rad) * ringR).toFloat()
            val runeEnt = ModelEntity(runeMesh, runeMat).apply {
                setName("agent_portal_rune_$i")
                components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(rx, ry, 0.02f))
                    setEulerAngles(EulerAngles(0f, 0f, angleDeg + 90f))
                }
            }
            outerSpin.addChild(runeEnt)
        }
        portalRoot.addChild(outerSpin)

        // Procedural textured swirling vortex disc spinning in the opposite direction
        val innerSpin = Entity().apply { setName("agent_portal_inner_spin") }
        val vortexQuad = ModelEntity(quadMesh, vortexMat).apply {
            setName("agent_portal_vortex_quad")
        }
        innerSpin.addChild(vortexQuad)
        portalRoot.addChild(innerSpin)

        rootEntity.addChild(portalRoot)

        agentPortals.add(
            AgentPortal(
                rootEntity = portalRoot,
                outerSpinEntity = outerSpin,
                innerSpinEntity = innerSpin,
                ownedResources = owned,
                baseScale = targetScale,
            ),
        )

        val headNow = resolveHeadCenter()
        spawnShockwaveRing(
            position = pos,
            normal = normalizeVector(Vector3(headNow.x - pos.x, headNow.y - pos.y, headNow.z - pos.z)),
            accentCyan = !isBoss,
            scaleMult = if (isBoss) 1.75f else 1.25f,
        )
        spawnAgentSparkBurst(pos = pos, count = if (isBoss) 12 else 7, colorKind = if (isBoss) 1 else 0, speedScale = 1.15f)
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playAgentPortalOpen(isBoss = isBoss, entity = portalRoot)
        }
    }

    private fun stepAgentPortals(dt: Float) {
        if (agentPortals.isEmpty()) return
        val iter = agentPortals.iterator()
        while (iter.hasNext()) {
            val portal = iter.next()
            portal.ageSec += dt
            val t = portal.ageSec
            val dur = portal.durationSec
            if (t >= dur || !portal.rootEntity.valid) {
                destroyEntitySafely(portal.rootEntity)
                closeResourcesSafely(portal.ownedResources)
                iter.remove()
                continue
            }
            val openFraction = when {
                t < 0.35f -> {
                    val u = (t / 0.35f).coerceIn(0f, 1f)
                    val inv = 1f - u
                    1f - inv * inv * inv
                }
                t > dur - 0.50f -> {
                    ((dur - t) / 0.50f).coerceIn(0.02f, 1f)
                }
                else -> 1f
            }
            val s = portal.baseScale * openFraction
            portal.rootEntity.components.get<TransformComponent>()?.setScaleVector(Vector3(s, s, s))
            portal.outerSpinEntity.components.get<TransformComponent>()?.setEulerAngles(
                EulerAngles(0f, 0f, normalizeDegrees(t * 165f)),
            )
            portal.innerSpinEntity.components.get<TransformComponent>()?.setEulerAngles(
                EulerAngles(0f, 0f, normalizeDegrees(-t * 270f)),
            )
        }
    }

    private fun releaseAgentEnemy(enemy: AgentEnemy) {
        enemy.bossAuraEntity?.let { destroyEntitySafely(it) }
        enemy.bossAuraEntity = null
        closeResourcesSafely(enemy.bossAuraResources)
        enemy.modelInstance.release()
        destroyEntitySafely(enemy.rootEntity)
    }

    private fun clearAgentEntities() {
        clearAgentCountdownVisuals()
        pendingFormationSpawns.clear()
        for (enemy in agentEnemies) {
            releaseAgentEnemy(enemy)
        }
        agentEnemies.clear()
        for (portal in agentPortals) {
            destroyEntitySafely(portal.rootEntity)
            closeResourcesSafely(portal.ownedResources)
        }
        agentPortals.clear()
        for (orb in agentOrbs) {
            orb.modelInstance.release()
            destroyEntitySafely(orb.entity)
        }
        agentOrbs.clear()
        for (sp in agentSparks) {
            destroyEntitySafely(sp.entity)
        }
        agentSparks.clear()
        for (fl in agentFloatingLetters) {
            destroyEntitySafely(fl.entity)
        }
        agentFloatingLetters.clear()
        for (pk in agentWeaponPickups) {
            destroyEntitySafely(pk.rootEntity)
            closeResourcesSafely(pk.ownedResources)
        }
        agentWeaponPickups.clear()
        destroyEntitySafely(agentHandVfxRingEntity)
        agentHandVfxRingEntity = null
        agentHandVfxRingMat = null
        destroyEntitySafely(agentKameSphereEntity)
        agentKameSphereEntity = null
        destroyEntitySafely(agentKameBeamEntity)
        agentKameBeamEntity = null
        destroyEntitySafely(agentLeftGunDotEntity)
        agentLeftGunDotEntity = null
        destroyEntitySafely(agentRightGunDotEntity)
        agentRightGunDotEntity = null
        clearAgentHandBadges()
        closeResourcesSafely(agentHandVfxResources)
        agentRightGravityActive = false
        agentKamehamehaFiringSec = 0f
        agentKamehamehaSpawnedCount = 0
        agentStageBreatherSec = 0f
        syncAgentAsrHotwords()
    }

    private fun spawnAgentEnemy(
        isBoss: Boolean,
        isDoubleBoss: Boolean = false,
        formationSlot: FormationSlot? = null,
    ) {
        if (!rootEntity.valid) return
        val headNow = resolveHeadCenter()
        val azimuthDeg: Float
        val distanceM: Float
        val heightOffsetM: Float
        val heightTier: AgentHeightTier
        val movementPattern: AgentMovementPattern
        val patternPhaseOffset: Float

        if (formationSlot != null) {
            azimuthDeg = formationSlot.azimuthDeg
            distanceM = formationSlot.distanceM
            heightOffsetM = formationSlot.heightOffsetM
            heightTier = formationSlot.tier
            movementPattern = formationSlot.movementPattern
            patternPhaseOffset = formationSlot.patternPhaseOffset
        } else {
            val spawn = VoiceAgentGameLogic.pickAerialPortalSpawn(
                existingAzimuthsDeg = agentEnemies.map { it.azimuthDeg },
                minDistanceM = if (isBoss) 3.05f else 2.80f,
                distanceSpanM = 0.65f,
            )
            val heightPick = VoiceAgentGameLogic.pickBalancedHeightOffset(
                existingTiers = agentEnemies.filter { it.alive && !it.knockFlying && !it.isBoss }.map { it.heightTier },
                isBoss = isBoss,
            )
            azimuthDeg = spawn.azimuthDeg
            distanceM = spawn.distanceM
            heightOffsetM = heightPick.heightOffsetM
            heightTier = heightPick.tier
            movementPattern = AgentMovementPattern.ARC_STRAFE
            patternPhaseOffset = Random.nextFloat() * 6.28f
        }

        val rad = Math.toRadians(azimuthDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dirX = agentFwd.x * c + agentRight.x * s
        val dirZ = agentFwd.z * c + agentRight.z * s
        val hoverY = (headNow.y + heightOffsetM).coerceIn(headNow.y - 0.85f, headNow.y + 0.45f)
        val portalPos = Vector3(
            x = agentOrigin.x + dirX * (distanceM + 0.45f),
            y = hoverY,
            z = agentOrigin.z + dirZ * (distanceM + 0.45f),
        )
        val hoverAnchorPos = Vector3(
            x = agentOrigin.x + dirX * distanceM,
            y = hoverY,
            z = agentOrigin.z + dirZ * distanceM,
        )
        val facingYaw = (atan2((headNow.x - portalPos.x).toDouble(), (headNow.z - portalPos.z).toDouble()) * 180.0 / PI).toFloat()

        val activeLetters = agentEnemies.map { it.letter }.toSet()
        val pickedLetter = VoiceAgentGameLogic.pickNextRandomLetter(activeLetters, agentLetterBag)
        val stage = agentStageScheduler.stage
        val modelInst: VoiceDefenseModelLibrary.InstantiatedModel
        val baseScale: Float
        val hp: Int
        val moveSpeedMps: Float

        val isElite = !isBoss && Random.nextFloat() < VoiceAgentGameLogic.eliteChanceForStage(stage)
        if (isBoss) {
            modelInst = alphabetLib.instantiateAlphabetBoss(pickedLetter)
            baseScale = 2.30f
            hp = VoiceAgentGameLogic.bossHpForStage(stage, isDoubleBoss)
            moveSpeedMps = VoiceAgentGameLogic.bossSpeedForStage(stage)
        } else if (isElite) {
            modelInst = alphabetLib.instantiateAlphabetCharacter(pickedLetter, uppercase = true)
            baseScale = 1.26f
            hp = VoiceAgentGameLogic.eliteHpForStage(stage)
            moveSpeedMps = VoiceAgentGameLogic.mobSpeedForStage(stage) * 1.08f
        } else {
            modelInst = alphabetLib.instantiateAlphabetCharacter(pickedLetter, uppercase = true)
            baseScale = 1.04f
            hp = VoiceAgentGameLogic.mobHpForStage(stage)
            moveSpeedMps = VoiceAgentGameLogic.mobSpeedForStage(stage)
        }

        spawnAgentPortal(pos = portalPos, yawDeg = facingYaw, isBoss = isBoss)

        val group = Entity().apply {
            setName("agent_enemy_${nextAgentEnemyId}")
            components.get<TransformComponent>()?.apply {
                setPosition(portalPos)
                setEulerAngles(EulerAngles(0f, facingYaw, 0f))
                val initS = baseScale * 0.15f
                setScaleVector(Vector3(initS, initS, initS))
            }
        }
        if (modelInst.entity.valid) {
            group.addChild(modelInst.entity)
        }

        val enemyRole = if (isBoss) {
            AgentEnemyRole.BARRAGER
        } else {
            VoiceAgentGameLogic.pickEnemyRole(
                stage = agentStageScheduler.stage,
                movementPattern = movementPattern,
            )
        }

        val bossAuraRes = ArrayList<Resource>()
        val auraMat: UnlitMaterial? = null
        // Pure-color yellow torus aura ring around Boss/Elite enemies removed per UX polish.
        val bossAuraEnt: Entity? = null

        // Overhead 3D HP bar mounted directly above the enemy head (scales cleanly with enemy)
        val barWidth = if (isBoss) 0.46f else 0.42f
        val barHeight = if (isBoss) 0.052f else 0.044f
        val barDepth = 0.012f
        val trackMesh = MeshResource.createBox(
            BoxOption(Vector3(barWidth + 0.024f, barHeight + 0.018f, barDepth))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setCornerRadius(0.008f)
                .setName("agent_hp_track_${nextAgentEnemyId}")
        ).also { bossAuraRes.add(it) }
        val trackMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.05f, 0.08f, 0.16f, 1f))
            setOpacity(0.78f)
            setApplyToneMapping(false)
        }.also { bossAuraRes.add(it) }
        val fillMesh = MeshResource.createBox(
            BoxOption(Vector3(barWidth, barHeight, barDepth + 0.004f))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setCornerRadius(0.006f)
                .setName("agent_hp_fill_${nextAgentEnemyId}")
        ).also { bossAuraRes.add(it) }
        val fillMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.20f, 0.88f, 0.58f, 1f))
            setApplyToneMapping(false)
        }.also { bossAuraRes.add(it) }
        val hpBarRootEnt = Entity().apply {
            setName("agent_hp_root_${nextAgentEnemyId}")
            components.get<TransformComponent>()?.setPosition(
                Vector3(0f, if (isBoss) 0.56f else 0.52f, 0f)
            )
        }
        val trackEnt = ModelEntity(trackMesh, trackMat).apply {
            setName("agent_hp_track_ent_${nextAgentEnemyId}")
        }
        val fillEnt = ModelEntity(fillMesh, fillMat).apply {
            setName("agent_hp_fill_ent_${nextAgentEnemyId}")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 0f, 0.003f))
        }
        hpBarRootEnt.addChild(trackEnt)
        hpBarRootEnt.addChild(fillEnt)
        group.addChild(hpBarRootEnt)

        rootEntity.addChild(group)
        agentEnemies.add(
            AgentEnemy(
                id = nextAgentEnemyId++,
                rootEntity = group,
                modelInstance = modelInst,
                letter = pickedLetter,
                isBoss = isBoss,
                isElite = isElite,
                role = enemyRole,
                baseScale = baseScale,
                moveSpeedMps = moveSpeedMps,
                azimuthDeg = azimuthDeg,
                orbitRadiusM = distanceM,
                baseHeightM = heightOffsetM,
                heightTier = heightTier,
                movementPattern = movementPattern,
                patternPhaseOffset = patternPhaseOffset,
                portalPos = portalPos,
                hoverAnchorPos = hoverAnchorPos,
                x = portalPos.x,
                y = portalPos.y,
                z = portalPos.z,
                hp = hp,
                maxHp = hp,
                fireCooldownSec = if (isBoss) {
                    1.9f + Random.nextFloat() * 0.8f
                } else {
                    3.0f + Random.nextFloat() * 1.8f
                },
                bossAuraEntity = bossAuraEnt,
                bossAuraMat = auraMat,
                bossAuraResources = bossAuraRes,
                hpBarRoot = hpBarRootEnt,
                hpBarFillEntity = fillEnt,
                hpBarFillMat = fillMat,
                hpBarWidth = barWidth,
            ),
        )
        syncAgentAsrHotwords()
    }

    private fun spawnAgentEnemyScatterOrbs(
        enemy: AgentEnemy,
        targetHead: Vector3,
        count: Int,
        maxYawSpreadDeg: Float,
        maxPitchSpreadDeg: Float,
        projectileType: AgentProjectileType = AgentProjectileType.LASER_BOLT,
    ) {
        if (disposed || !active || agentGameOver || !rootEntity.valid) return
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playAgentEnemyFire(isBoss = enemy.isBoss, entity = enemy.rootEntity)
        }
        val start = Vector3(enemy.x, enemy.y, enemy.z)
        val dx = targetHead.x - start.x
        val dy = targetHead.y - start.y
        val dz = targetHead.z - start.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.25f)
        val baseDir = Vector3(dx / dist, dy / dist, dz / dist)
        val baseRight = normalizeVector(Vector3(-baseDir.z, 0f, baseDir.x))
        val baseUp = normalizeVector(
            Vector3(
                baseRight.y * baseDir.z - baseRight.z * baseDir.y,
                baseRight.z * baseDir.x - baseRight.x * baseDir.z,
                baseRight.x * baseDir.y - baseRight.y * baseDir.x,
            ),
        )

        val stage = agentStageScheduler.stage
        val baseSpeed = if (enemy.isBoss) {
            (1.68f + (stage - 1) * 0.08f).coerceAtMost(2.15f)
        } else {
            (1.42f + (stage - 1) * 0.06f).coerceAtMost(1.85f)
        }
        val speed = when (projectileType) {
            AgentProjectileType.LASER_BOLT -> baseSpeed * 1.28f
            AgentProjectileType.SPREAD_FAN -> baseSpeed * 0.96f
            AgentProjectileType.HOMING_MISSILE -> baseSpeed * 0.80f
        }
        val offsets = VoiceAgentGameLogic.computeScatterOffsetsDeg(
            count = count,
            maxYawSpreadDeg = maxYawSpreadDeg,
            maxPitchSpreadDeg = maxPitchSpreadDeg,
        )
        val bulletScale = if (enemy.isBoss) 0.34f else 0.28f

        for ((yawDegOff, pitchDegOff) in offsets) {
            val yawRad = Math.toRadians(yawDegOff.toDouble())
            val pitchRad = Math.toRadians(pitchDegOff.toDouble())
            val shotDir = normalizeVector(
                Vector3(
                    x = baseDir.x * cos(yawRad).toFloat() + baseRight.x * sin(yawRad).toFloat() + baseUp.x * sin(pitchRad).toFloat(),
                    y = baseDir.y + baseUp.y * sin(pitchRad).toFloat(),
                    z = baseDir.z * cos(yawRad).toFloat() + baseRight.z * sin(yawRad).toFloat() + baseUp.z * sin(pitchRad).toFloat(),
                ),
            )
            val modelInst = alphabetLib.instantiateLowercaseBullet(enemy.letter)
            val orbEnt = Entity().apply {
                setName("agent_lower_orb_${enemy.letter}_${System.nanoTime()}")
                components.get<TransformComponent>()?.apply {
                    setPosition(start)
                    setScaleVector(Vector3(bulletScale, bulletScale, bulletScale))
                }
            }
            if (modelInst.entity.valid) {
                orbEnt.addChild(modelInst.entity)
            }
            rootEntity.addChild(orbEnt)
            agentOrbs.add(
                AgentOrb(
                    entity = orbEnt,
                    modelInstance = modelInst,
                    letter = enemy.letter,
                    sourceEnemyId = enemy.id,
                    isBossShot = enemy.isBoss,
                    projectileType = projectileType,
                    startPos = start,
                    distToStartHead = dist,
                    x = start.x,
                    y = start.y,
                    z = start.z,
                    vx = shotDir.x * speed,
                    vy = shotDir.y * speed,
                    vz = shotDir.z * speed,
                    spinPitchDeg = (Random.nextFloat() - 0.5f) * 30f,
                    spinYawDeg = Random.nextFloat() * 360f,
                ),
            )
        }
    }

    private fun triggerAgentKamehameha() {
        val frame = resolveFixedMouthFrame()
        agentKamehamehaOrigin = agentHandEval.kamehamehaOrigin?.let { Vector3(it.x, it.y, it.z) }
            ?: Vector3(
                frame.headPos.x + frame.forward.x * 0.38f,
                frame.headPos.y - 0.16f,
                frame.headPos.z + frame.forward.z * 0.38f,
            )
        agentKamehamehaDir = agentHandEval.kamehamehaDir?.let { Vector3(it.x, it.y, it.z) } ?: frame.forward
        agentKamehamehaFiringSec = AGENT_KAMEHAMEHA_DURATION_SEC
        agentKamehamehaCooldownSec = 0f
        agentKamehamehaEnergy = 0
        agentKamehamehaSpawnAccum = 0f
        agentKamehamehaSpawnedCount = 0
        agentKamehamehaBeamTickAccum = 0f
        val spokenPhrase = agentCurrentUltimatePhrase.phrase
        agentCurrentUltimatePhrase = VoiceAgentGameLogic.pickUltimatePhrase(
            deck = agentShuffledDeck,
            excludePhrase = spokenPhrase,
        )
        syncAgentAsrHotwords()
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playAgentComboTierUp(3)
            store.audioEngine.playDefenseLaunch(true)
        }
        spawnShockwaveRing(
            position = agentKamehamehaOrigin,
            normal = agentKamehamehaDir,
            accentCyan = true,
            scaleMult = 2.4f,
        )
        spawnAgentSparkBurst(pos = agentKamehamehaOrigin, count = 18, colorKind = 1, speedScale = 1.6f)
        syncAgentHudAndRecord(
            banner = "🌊🙌 超级字母灵魂迸流爆发！300 个 3D 字母持续 5 秒倾泻！",
        )
    }

    private fun spawnAgentLightweightLetter(
        startPos: Vector3,
        velocity: Vector3,
        scale: Float,
        damage: Int,
        isKamehameha: Boolean,
    ) {
        if (disposed || !active || !rootEntity.valid) return

        // Enforce smooth performance cap by recycling oldest idle floating letter first
        while (agentFloatingLetters.size >= MAX_AGENT_FLOATING_LETTERS) {
            val idleIdx = agentFloatingLetters.indexOfFirst { it.isFloatingIdle && !it.isGravityCaptured }
            val removeIdx = if (idleIdx >= 0) idleIdx else 0
            val removed = agentFloatingLetters.removeAt(removeIdx)
            removed.alive = false
            destroyEntitySafely(removed.entity)
        }

        val fontStyle = latestState.settings.shadowingFontStyle
        if (rapidMeshFontStyle != fontStyle) {
            rapidLetterMeshes.clear()
            rapidMeshFontStyle = fontStyle
        }

        var idx = Random.nextInt(ALPHABET_LETTERS.size)
        if (idx == lastRandomLetterIdx) {
            idx = (idx + 1 + Random.nextInt(ALPHABET_LETTERS.size - 1)) % ALPHABET_LETTERS.size
        }
        lastRandomLetterIdx = idx
        var letterStr = ALPHABET_LETTERS[idx]
        var built = rapidLetterMeshes[letterStr]?.takeIf { it.mesh.valid }
        if (built == null && rapidLetterMeshes.isNotEmpty()) {
            val cachedKeys = rapidLetterMeshes.keys.toList()
            val pickKey = cachedKeys[Random.nextInt(cachedKeys.size)]
            val candidate = rapidLetterMeshes[pickKey]?.takeIf { it.mesh.valid }
            if (candidate != null) {
                letterStr = pickKey
                built = candidate
            }
        }
        if (built == null) {
            built = textFactory.getOrCreateWordMesh(
                text = letterStr,
                style = RAPID_LETTER_GEOM_STYLE,
                typeface = resolveShadowingTypeface(fontStyle),
            ) ?: return
            rapidLetterMeshes[letterStr] = built
        }

        val pool = ensureRapidRainbowPool()
        rapidColorCursor = (rapidColorCursor + 1 + Random.nextInt(3)) % pool.size
        val colorPair = pool[rapidColorCursor]

        // True 3D extruded letter (front cap + sideMesh depth) for Kamehameha torrent
        val ent = Entity().apply {
            setName("agent_fl_${letterStr}_${System.nanoTime()}")
            components.get<TransformComponent>()?.apply {
                setPosition(startPos)
                setScaleVector(Vector3(scale, scale, scale))
            }
        }
        val capEnt = ModelEntity(built.mesh, colorPair.capMat).apply {
            setName("agent_fl_cap_${letterStr}_${System.nanoTime()}")
        }
        ent.addChild(capEnt)
        val sideMesh = built.sideMesh
        if (sideMesh != null && sideMesh.valid) {
            val sideEnt = ModelEntity(sideMesh, colorPair.sideMat).apply {
                setName("agent_fl_side_${letterStr}_${System.nanoTime()}")
            }
            ent.addChild(sideEnt)
        }
        rootEntity.addChild(ent)
        agentFloatingLetters.add(
            AgentFloatingLetter(
                entity = ent,
                letter = letterStr.first(),
                x = startPos.x,
                y = startPos.y,
                z = startPos.z,
                vx = velocity.x,
                vy = velocity.y,
                vz = velocity.z,
                pitchDeg = Random.nextFloat() * 360f,
                yawDeg = Random.nextFloat() * 360f,
                rollDeg = Random.nextFloat() * 360f,
                angVelPitch = (Random.nextFloat() - 0.5f) * if (isKamehameha) 420f else 220f,
                angVelYaw = (Random.nextFloat() - 0.5f) * if (isKamehameha) 480f else 260f,
                angVelRoll = (Random.nextFloat() - 0.5f) * if (isKamehameha) 360f else 180f,
                scale = scale,
                damage = damage,
                isKamehameha = isKamehameha,
            ),
        )
    }

    private fun updateAgentEnemyHpBar(enemy: AgentEnemy) {
        val barRoot = enemy.hpBarRoot
        val fillEnt = enemy.hpBarFillEntity
        val fillMat = enemy.hpBarFillMat
        if (barRoot == null || !barRoot.valid || fillEnt == null || !fillEnt.valid) return
        if (enemy.hp <= 0) {
            barRoot.components.get<TransformComponent>()?.setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
            return
        }
        val frac = (enemy.hp.toFloat() / enemy.maxHp.coerceAtLeast(1).toFloat()).coerceIn(0.02f, 1f)
        fillEnt.components.get<TransformComponent>()?.apply {
            setScaleVector(Vector3(frac, 1f, 1f))
            setPosition(Vector3(-(enemy.hpBarWidth * (1f - frac) * 0.5f), 0f, 0.003f))
        }
        if (fillMat != null && fillMat.valid) {
            val barColor = when {
                frac > 0.60f -> Color4(0.20f, 0.88f, 0.58f, 1f)
                frac > 0.30f -> Color4(0.98f, 0.78f, 0.18f, 1f)
                else -> Color4(0.98f, 0.28f, 0.38f, 1f)
            }
            fillMat.setBaseColor(barColor)
        }
    }

    private fun applyAgentDirectEnemyDamage(
        enemy: AgentEnemy,
        dmg: Int,
        headPos: Vector3,
        sourceLabel: String,
        colorKind: Int,
        playSfx: Boolean = true,
    ) {
        if (!enemy.alive || enemy.knockFlying) return
        enemy.hp = (enemy.hp - dmg).coerceAtLeast(0)
        updateAgentEnemyHpBar(enemy)
        enemy.hitFlashSec = 0.24f
        enemy.modelInstance.playOneShot("Hit")
        val mult = VoiceAgentGameLogic.computeScoreMultiplier(agentCombo)
        val hitPts = (45 * dmg * mult).toInt()
        agentScore += hitPts
        spawnShockwaveRing(
            position = Vector3(enemy.x, enemy.y, enemy.z),
            normal = normalizeVector(Vector3(headPos.x - enemy.x, headPos.y - enemy.y, headPos.z - enemy.z)),
            accentCyan = colorKind == 0,
            scaleMult = if (dmg >= 3) 1.55f else 0.95f,
        )
        spawnAgentSparkBurst(
            pos = Vector3(enemy.x, enemy.y, enemy.z),
            count = if (enemy.hp <= 0) 11 else 5,
            colorKind = colorKind,
            speedScale = if (enemy.hp <= 0) 1.30f else 0.90f,
        )
        if (playSfx && latestState.settings.enableSpatialChimes) {
            store.audioEngine.playDefenseHit(dmg >= 2, enemy.rootEntity, agentCombo.coerceAtLeast(1))
        }
        if (enemy.hp <= 0) {
            enemy.knockFlying = true
            val away = normalizeVector(Vector3(enemy.x - headPos.x, enemy.y - headPos.y, enemy.z - headPos.z))
            enemy.vel = Vector3(away.x * 5.2f, 3.8f, away.z * 5.2f)
            enemy.flySec = 0f
            agentKills++
            if (agentKamehamehaFiringSec <= 0f && agentKamehamehaEnergy < AGENT_KAMEHAMEHA_ENERGY_MAX) {
                agentKamehamehaEnergy = (agentKamehamehaEnergy + 1).coerceAtMost(AGENT_KAMEHAMEHA_ENERGY_MAX)
            }
            if ((enemy.isElite || enemy.isBoss) && agentWeaponPickups.size < 2) {
                spawnAgentWeaponPickup(
                    pos = Vector3(enemy.x, enemy.y.coerceIn(0.95f, 1.95f), enemy.z),
                )
            }
            val koBase = if (enemy.isBoss) 500 else 150
            val koPts = (koBase * mult).toInt()
            agentScore += koPts
            val healTag = if (enemy.isBoss && agentHp < agentMaxHp) {
                agentHp = (agentHp + 1).coerceAtMost(agentMaxHp)
                " · +1 ❤️"
            } else {
                ""
            }
            syncAgentHudAndRecord(
                banner = "💥 $sourceLabel 击飞「${enemy.letter.uppercaseChar()}」+$koPts 分$healTag",
            )
        } else {
            syncAgentHudAndRecord(
                banner = "🎯 $sourceLabel 命中「${enemy.letter.uppercaseChar()}」-${dmg} HP (${enemy.hp}/${enemy.maxHp})",
            )
        }
    }

    private fun stepAgentHandCombat(dt: Float, elapsedSec: Float, headPos: Vector3) {
        val frame = resolveFixedMouthFrame()
        val prevMode = agentHandEval.mode
        val eval = HandGravityGestureMath.evaluateAgentHands(
            left = leftHandSample,
            right = rightHandSample,
            headPos = AimVec3(headPos.x, headPos.y, headPos.z),
            headForward = AimVec3(frame.forward.x, frame.forward.y, frame.forward.z),
            isRightGathering = agentRightGravityActive,
        )
        agentHandEval = eval
        val modeNowMs = System.currentTimeMillis()
        if (eval.rightCardPalmActive) {
            lastRightCardPalmMs = modeNowMs
            rightHandSample?.let { rSample ->
                lastRightCardPalmOrigin = Vector3(rSample.palm.x, rSample.palm.y, rSample.palm.z)
                lastRightCardPalmDir = resolvePalmNormalDir(rSample, frame.forward)
            }
        }
        if (eval.mode == HandGravityGestureMath.AgentHandCombatMode.KAMEHAMEHA) {
            lastKamehamehaMs = modeNowMs
        }
        if (eval.mode != prevMode) {
            syncAgentAsrHotwords()
        }

        // Cooldowns & gradual word-card refill / 18s auto-rotation
        if (agentKamehamehaCooldownSec > 0f) {
            agentKamehamehaCooldownSec = (agentKamehamehaCooldownSec - dt).coerceAtLeast(0f)
        }
        val activeUpperLetters = agentEnemies.asSequence()
            .filter { it.alive && !it.knockFlying }
            .map { it.letter.uppercaseChar() }
            .toSet()
        val hasActiveBoss = agentEnemies.any { it.alive && !it.knockFlying && it.isBoss }
        val cardsChanged = agentWordCardManager.step(
            dtSec = dt,
            deck = agentShuffledDeck,
            activeEnemyLetters = activeUpperLetters,
            usedWords = agentUsedWords,
            activeRefillIntervalSec = if (hasActiveBoss) 9.0f else 12.0f,
        )
        if (cardsChanged) {
            syncAgentAsrHotwords()
            syncAgentHudAndRecord()
        }
        updateAgentHandVfx(elapsedSec)
        updateAgentHandBadges(headPos)

        // Priority 1: Live Kamehameha 5.0-second / 300-letter torrent
        if (eval.mode == HandGravityGestureMath.AgentHandCombatMode.KAMEHAMEHA) {
            eval.kamehamehaOrigin?.let { agentKamehamehaOrigin = Vector3(it.x, it.y, it.z) }
            eval.kamehamehaDir?.let { agentKamehamehaDir = normalizeVector(Vector3(it.x, it.y, it.z)) }
        } else if (agentKamehamehaFiringSec > 0f) {
            // Keep firing along head forward if hands drift slightly during the 5s blast
            agentKamehamehaOrigin = Vector3(
                headPos.x + frame.forward.x * 0.38f,
                headPos.y - 0.16f,
                headPos.z + frame.forward.z * 0.38f,
            )
            agentKamehamehaDir = frame.forward
        }

        if (agentKamehamehaFiringSec > 0f) {
            agentKamehamehaFiringSec = (agentKamehamehaFiringSec - dt).coerceAtLeast(0f)
            val ratePerSec = AGENT_KAMEHAMEHA_TOTAL_LETTERS.toFloat() / AGENT_KAMEHAMEHA_DURATION_SEC
            agentKamehamehaSpawnAccum += dt * ratePerSec
            val dir = normalizeVector(agentKamehamehaDir)
            val beamRight = normalizeVector(Vector3(-dir.z, 0f, dir.x))
            val beamUp = normalizeVector(
                Vector3(
                    beamRight.y * dir.z - beamRight.z * dir.y,
                    beamRight.z * dir.x - beamRight.x * dir.z,
                    beamRight.x * dir.y - beamRight.y * dir.x,
                ),
            )
            var spawnedThisFrame = 0
            while (agentKamehamehaSpawnAccum >= 1f &&
                agentKamehamehaSpawnedCount < AGENT_KAMEHAMEHA_TOTAL_LETTERS &&
                spawnedThisFrame < 5
            ) {
                agentKamehamehaSpawnAccum -= 1f
                agentKamehamehaSpawnedCount++
                spawnedThisFrame++
                val spiralAngle = agentKamehamehaSpawnedCount * 0.62f + elapsedSec * 7.5f
                val radial = 0.06f + Random.nextFloat() * 0.24f
                val offR = cos(spiralAngle) * radial
                val offU = sin(spiralAngle) * radial
                val startPos = Vector3(
                    agentKamehamehaOrigin.x + beamRight.x * offR + beamUp.x * offU,
                    agentKamehamehaOrigin.y + beamRight.y * offR + beamUp.y * offU,
                    agentKamehamehaOrigin.z + beamRight.z * offR + beamUp.z * offU,
                )
                val spd = 4.6f + Random.nextFloat() * 1.9f
                val spreadR = offR * 1.55f + (Random.nextFloat() - 0.5f) * 0.35f
                val spreadU = offU * 1.55f + (Random.nextFloat() - 0.5f) * 0.35f
                val vel = Vector3(
                    dir.x * spd + beamRight.x * spreadR + beamUp.x * spreadU,
                    dir.y * spd + beamRight.y * spreadR + beamUp.y * spreadU,
                    dir.z * spd + beamRight.z * spreadR + beamUp.z * spreadU,
                )
                val letterScale = 0.72f + Random.nextFloat() * 0.65f
                spawnAgentLightweightLetter(
                    startPos = startPos,
                    velocity = vel,
                    scale = letterScale,
                    damage = 2,
                    isKamehameha = true,
                )
            }

            // Periodic volumetric beam sweep for heavy sustained damage & clearing incoming enemy orbs
            agentKamehamehaBeamTickAccum += dt
            if (agentKamehamehaBeamTickAccum >= 0.22f) {
                agentKamehamehaBeamTickAccum = 0f
                for (orb in agentOrbs) {
                    if (!orb.alive || orb.deflected) continue
                    val rx = orb.x - agentKamehamehaOrigin.x
                    val ry = orb.y - agentKamehamehaOrigin.y
                    val rz = orb.z - agentKamehamehaOrigin.z
                    val proj = rx * dir.x + ry * dir.y + rz * dir.z
                    if (proj in 0f..5.6f) {
                        val px = rx - dir.x * proj
                        val py = ry - dir.y * proj
                        val pz = rz - dir.z * proj
                        if (px * px + py * py + pz * pz <= 0.62f * 0.62f) {
                            orb.alive = false
                            spawnAgentSparkBurst(pos = Vector3(orb.x, orb.y, orb.z), count = 3, colorKind = 0)
                        }
                    }
                }
                for (enemy in agentEnemies) {
                    if (!enemy.alive || enemy.knockFlying) continue
                    val rx = enemy.x - agentKamehamehaOrigin.x
                    val ry = enemy.y - agentKamehamehaOrigin.y
                    val rz = enemy.z - agentKamehamehaOrigin.z
                    val proj = rx * dir.x + ry * dir.y + rz * dir.z
                    if (proj in 0f..5.8f) {
                        val px = rx - dir.x * proj
                        val py = ry - dir.y * proj
                        val pz = rz - dir.z * proj
                        val rad = if (enemy.isBoss) 0.92f else 0.68f
                        if (px * px + py * py + pz * pz <= rad * rad) {
                            applyAgentDirectEnemyDamage(
                                enemy = enemy,
                                dmg = 1,
                                headPos = headPos,
                                sourceLabel = "🌊 灵魂迸流",
                                colorKind = 0,
                                playSfx = false,
                            )
                        }
                    }
                }
            }
        }

        // Priority 2: Sync right-hand zero-G gravity active flag from stepWordBodies() physics engine
        agentRightGravityActive = handGravityGathering

        // Step weapon reload timers (independent per hand)
        var reloadStateChanged = false
        if (leftReloadSec > 0f) {
            leftReloadSec = (leftReloadSec - dt).coerceAtLeast(0f)
            if (leftReloadSec <= 0f) {
                if (leftShotgunAmmo > 0) {
                    leftShotgunMagRemaining = minOf(AGENT_SHOTGUN_MAG_SIZE, leftShotgunAmmo)
                } else {
                    leftPistolAmmo = AGENT_PISTOL_MAG_SIZE
                }
                reloadStateChanged = true
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playAgentReloadComplete()
                }
            }
        }
        if (rightReloadSec > 0f) {
            rightReloadSec = (rightReloadSec - dt).coerceAtLeast(0f)
            if (rightReloadSec <= 0f) {
                if (rightSmgAmmo > 0) {
                    rightSmgMagRemaining = minOf(AGENT_SMG_MAG_SIZE, rightSmgAmmo)
                } else {
                    rightPistolAmmo = AGENT_PISTOL_MAG_SIZE
                }
                reloadStateChanged = true
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playAgentReloadComplete()
                }
            }
        }

        // Infrequent timed airborne weapon crate (primary source is killing Golden Elite enemies)
        agentPickupTimerSec += dt
        val airdropInterval = VoiceAgentGameLogic.airdropIntervalSecForStage(agentStageScheduler.stage)
        if (agentPickupTimerSec >= airdropInterval && agentWeaponPickups.isEmpty()) {
            agentPickupTimerSec = 0f
            val spawnPos = Vector3(
                headPos.x + agentFwd.x * 2.15f + agentRight.x * (Random.nextFloat() * 1.1f - 0.55f),
                (headPos.y + (Random.nextFloat() * 0.35f - 0.15f)).coerceIn(0.95f, 1.85f),
                headPos.z + agentFwd.z * 2.15f + agentRight.z * (Random.nextFloat() * 1.1f - 0.55f),
            )
            spawnAgentWeaponPickup(pos = spawnPos)
        }
        stepAgentWeaponPickups(dt, elapsedSec, headPos)

        // Priority 3: Arcade Light-Gun Fire (per-hand independent Pistol / Left Shotgun / Right SMG + RELOADING)
        if (eval.guns.isNotEmpty() && eval.mode != HandGravityGestureMath.AgentHandCombatMode.KAMEHAMEHA) {
            val nowMs = System.currentTimeMillis()
            if (rapidSoundGate.isFiring(nowMs)) {
                val normLoud = VoiceLoudnessMapper.rmsToNormalized(rapidSoundGate.currentRms()).coerceIn(0f, 1f)
                var ammoHudDirty = false
                for (gun in eval.guns) {
                    val startPos = Vector3(gun.origin.x, gun.origin.y, gun.origin.z)
                    val gDir = normalizeVector(Vector3(gun.dir.x, gun.dir.y, gun.dir.z))
                    if (gun.isRightHand) {
                        if (rightReloadSec > 0f) continue
                        val usingSmg = rightSmgAmmo > 0
                        val intervalMs = if (usingSmg) AGENT_SMG_FIRE_INTERVAL_MS else AGENT_PISTOL_FIRE_INTERVAL_MS
                        if (nowMs - agentLastRightGunShotMs < intervalMs) continue
                        agentLastRightGunShotMs = nowMs

                        val spd = (if (usingSmg) 5.4f else 4.8f) + normLoud * 1.2f
                        val letterScale = (if (usingSmg) 0.78f else 0.66f) + normLoud * 0.26f
                        val spread = if (usingSmg) 0.22f else 0.10f
                        val vel = Vector3(
                            gDir.x * spd + (Random.nextFloat() - 0.5f) * spread,
                            gDir.y * spd + (Random.nextFloat() - 0.5f) * spread,
                            gDir.z * spd + (Random.nextFloat() - 0.5f) * spread,
                        )
                        spawnNextArcadeLetter(
                            startPos = startPos,
                            vel = vel,
                            headPos = headPos,
                            letterScale = letterScale,
                            damage = 1,
                            uppercase = usingSmg,
                        )
                        spawnFingertipMuzzleFlash(
                            origin = startPos,
                            dir = gDir,
                            color = if (usingSmg) Color4(0.22f, 0.74f, 0.97f, 1f) else Color4(0.58f, 0.77f, 0.99f, 1f),
                            scaleMult = if (usingSmg) 1.05f else 0.85f,
                        )
                        ammoHudDirty = true
                        if (usingSmg) {
                            rightSmgAmmo = (rightSmgAmmo - 1).coerceAtLeast(0)
                            rightSmgMagRemaining = (rightSmgMagRemaining - 1).coerceAtLeast(0)
                            if (rightSmgAmmo == 0) {
                                rightPistolAmmo = AGENT_PISTOL_MAG_SIZE
                                syncAgentHudAndRecord(banner = "👉 冲锋枪弹药耗尽，切换回默认手枪！")
                            } else if (rightSmgMagRemaining == 0) {
                                rightReloadSec = AGENT_RELOAD_DURATION_SEC
                                reloadStateChanged = true
                                syncAgentHudAndRecord(banner = "👉 🔄 冲锋枪换弹中 (RELOADING)…")
                            }
                        } else {
                            rightPistolAmmo = (rightPistolAmmo - 1).coerceAtLeast(0)
                            if (rightPistolAmmo == 0) {
                                rightReloadSec = AGENT_RELOAD_DURATION_SEC
                                reloadStateChanged = true
                                syncAgentHudAndRecord(banner = "👉 🔄 右手手枪换弹中 (RELOADING)…")
                            }
                        }
                    } else {
                        if (leftReloadSec > 0f) continue
                        val usingShotgun = leftShotgunAmmo > 0
                        val intervalMs = if (usingShotgun) AGENT_SHOTGUN_FIRE_INTERVAL_MS else AGENT_PISTOL_FIRE_INTERVAL_MS
                        if (nowMs - agentLastLeftGunShotMs < intervalMs) continue
                        agentLastLeftGunShotMs = nowMs

                        if (usingShotgun) {
                            // Arcade Shotgun: 6-pellet cone volley of 3D extruded letters!
                            val refUp = if (abs(gDir.y) < 0.85f) Vector3.UP else Vector3.RIGHT
                            val perpA = normalizeVector(
                                Vector3(
                                    gDir.y * refUp.z - gDir.z * refUp.y,
                                    gDir.z * refUp.x - gDir.x * refUp.z,
                                    gDir.x * refUp.y - gDir.y * refUp.x,
                                ),
                            )
                            val perpB = normalizeVector(
                                Vector3(
                                    perpA.y * gDir.z - perpA.z * gDir.y,
                                    perpA.z * gDir.x - perpA.x * gDir.z,
                                    perpA.x * gDir.y - perpA.y * gDir.x,
                                ),
                            )
                            val pellets = AGENT_SHOTGUN_PELLET_COUNT
                            for (p in 0 until pellets) {
                                val angle = (p.toFloat() / pellets.toFloat()) * (2.0 * PI) + Random.nextFloat() * 0.35
                                val coneR = 0.08f + Random.nextFloat() * 0.14f
                                val shotDir = normalizeVector(
                                    Vector3(
                                        gDir.x + perpA.x * cos(angle).toFloat() * coneR + perpB.x * sin(angle).toFloat() * coneR,
                                        gDir.y + perpA.y * cos(angle).toFloat() * coneR + perpB.y * sin(angle).toFloat() * coneR,
                                        gDir.z + perpA.z * cos(angle).toFloat() * coneR + perpB.z * sin(angle).toFloat() * coneR,
                                    ),
                                )
                                val spd = 5.0f + Random.nextFloat() * 1.1f + normLoud * 0.8f
                                val vel = Vector3(shotDir.x * spd, shotDir.y * spd, shotDir.z * spd)
                                spawnNextArcadeLetter(
                                    startPos = startPos,
                                    vel = vel,
                                    headPos = headPos,
                                    letterScale = 0.80f + normLoud * 0.26f,
                                    damage = 2,
                                    uppercase = true,
                                )
                            }
                            spawnFingertipMuzzleFlash(
                                origin = startPos,
                                dir = gDir,
                                color = Color4(0.98f, 0.57f, 0.24f, 1f),
                                scaleMult = 1.45f,
                            )
                            spawnShockwaveRing(
                                position = startPos,
                                normal = gDir,
                                accentCyan = false,
                                scaleMult = 1.15f,
                            )
                            if (latestState.settings.enableSpatialChimes) {
                                store.audioEngine.playDefenseLaunch(true)
                            }
                            ammoHudDirty = true
                            leftShotgunAmmo = (leftShotgunAmmo - 1).coerceAtLeast(0)
                            leftShotgunMagRemaining = (leftShotgunMagRemaining - 1).coerceAtLeast(0)
                            if (leftShotgunAmmo == 0) {
                                leftPistolAmmo = AGENT_PISTOL_MAG_SIZE
                                syncAgentHudAndRecord(banner = "👈 散弹枪弹药耗尽，切换回默认手枪！")
                            } else if (leftShotgunMagRemaining == 0) {
                                leftReloadSec = AGENT_RELOAD_DURATION_SEC
                                reloadStateChanged = true
                                syncAgentHudAndRecord(banner = "👈 🔄 散弹枪换弹中 (RELOADING)…")
                            }
                        } else {
                            val spd = 4.8f + normLoud * 1.2f
                            val letterScale = 0.66f + normLoud * 0.26f
                            val vel = Vector3(
                                gDir.x * spd + (Random.nextFloat() - 0.5f) * 0.10f,
                                gDir.y * spd + (Random.nextFloat() - 0.5f) * 0.10f,
                                gDir.z * spd + (Random.nextFloat() - 0.5f) * 0.10f,
                            )
                            spawnNextArcadeLetter(
                                startPos = startPos,
                                vel = vel,
                                headPos = headPos,
                                letterScale = letterScale,
                                damage = 1,
                                uppercase = false,
                            )
                            spawnFingertipMuzzleFlash(
                                origin = startPos,
                                dir = gDir,
                                color = Color4(0.58f, 0.77f, 0.99f, 1f),
                                scaleMult = 0.85f,
                            )
                            ammoHudDirty = true
                            leftPistolAmmo = (leftPistolAmmo - 1).coerceAtLeast(0)
                            if (leftPistolAmmo == 0) {
                                leftReloadSec = AGENT_RELOAD_DURATION_SEC
                                reloadStateChanged = true
                                syncAgentHudAndRecord(banner = "👈 🔄 左手手枪换弹中 (RELOADING)…")
                            }
                        }
                    }
                }
                if (ammoHudDirty && nowMs - agentLastCardHudTickMs >= 160L) {
                    agentLastCardHudTickMs = nowMs
                    syncAgentHudAndRecord()
                }
            }
        }

        val nowMs = System.currentTimeMillis()
        if (prevMode != eval.mode || reloadStateChanged ||
            ((agentWordCardManager.activeCards().size < 3 || agentKamehamehaFiringSec > 0f || agentKamehamehaCooldownSec > 0f) &&
                nowMs - agentLastCardHudTickMs >= 260L)
        ) {
            agentLastCardHudTickMs = nowMs
            syncAgentHudAndRecord()
        }
    }

    private fun spawnNextArcadeLetter(
        startPos: Vector3,
        vel: Vector3,
        headPos: Vector3,
        letterScale: Float,
        damage: Int,
        uppercase: Boolean = true,
    ) {
        var letterIdx = Random.nextInt(ALPHABET_LETTERS.size)
        if (letterIdx == lastRandomLetterIdx) {
            letterIdx = (letterIdx + 1 + Random.nextInt(ALPHABET_LETTERS.size - 1)) % ALPHABET_LETTERS.size
        }
        lastRandomLetterIdx = letterIdx
        val baseLetter = ALPHABET_LETTERS[letterIdx]
        val letterStr = if (uppercase) baseLetter else baseLetter.lowercase(Locale.ROOT)
        spawnRapidColorLetterAt(
            requestedLetter = letterStr,
            startPos = startPos,
            velocity = vel,
            headPos = headPos,
            targetScale = letterScale,
            allowCachedFallback = true,
            isAgentBullet = true,
            agentDamage = damage,
        )
    }

    /**
     * Snappy fingertip muzzle flash starburst whose color matches the active weapon badge
     * (Pistol = silver-blue, Left Shotgun = blazing orange, Right SMG = electric cyan).
     */
    private fun spawnFingertipMuzzleFlash(
        origin: Vector3,
        dir: Vector3,
        color: Color4,
        scaleMult: Float = 1.0f,
    ) {
        if (disposed || !active || !rootEntity.valid) return
        val flashPos = Vector3(
            origin.x + dir.x * 0.045f,
            origin.y + dir.y * 0.045f,
            origin.z + dir.z * 0.045f,
        )
        val yawDeg = (atan2(dir.x.toDouble(), dir.z.toDouble()) * 180.0 / PI).toFloat()
        val pitchDeg = (-asin(dir.y.coerceIn(-0.99f, 0.99f).toDouble()) * 180.0 / PI).toFloat()
        val owned = ArrayList<Resource>(3)
        val crossMesh = MeshResource.createBox(
            BoxOption(Vector3(0.085f * scaleMult, 0.016f * scaleMult, 0.016f * scaleMult))
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setCornerRadius(0.006f)
        ).also { owned.add(it) }
        val flameMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(color)
            setOpacity(0.95f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { owned.add(it) }
        val coreMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(1f, 0.99f, 0.94f, 1f))
            setOpacity(0.95f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { owned.add(it) }
        val flashRoot = Entity().apply {
            setName("agent_muzzle_flash_${System.nanoTime()}")
            components.get<TransformComponent>()?.apply {
                setPosition(flashPos)
                setEulerAngles(EulerAngles(pitchDeg, yawDeg, Random.nextFloat() * 90f))
                setScaleVector(Vector3(0.65f, 0.65f, 0.65f))
            }
        }
        val rayA = ModelEntity(crossMesh, flameMat).apply {
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(0f, 0f, 0f))
        }
        val rayB = ModelEntity(crossMesh, flameMat).apply {
            components.get<TransformComponent>()?.setEulerAngles(EulerAngles(0f, 0f, 60f))
        }
        val rayC = ModelEntity(crossMesh, coreMat).apply {
            components.get<TransformComponent>()?.apply {
                setEulerAngles(EulerAngles(0f, 0f, 120f))
                setScaleVector(Vector3(0.75f, 0.75f, 0.75f))
            }
        }
        flashRoot.addChild(rayA)
        flashRoot.addChild(rayB)
        flashRoot.addChild(rayC)
        rootEntity.addChild(flashRoot)
        scope.launch(Dispatchers.Main.immediate) {
            try {
                for (step in 1..4) {
                    if (!flashRoot.valid || disposed) break
                    val u = step / 4f
                    val s = 0.65f + u * 0.75f
                    flashRoot.components.get<TransformComponent>()?.setScaleVector(Vector3(s, s, s))
                    flameMat.setOpacity((1f - u * 0.82f).coerceAtLeast(0.05f))
                    coreMat.setOpacity((1f - u * 0.88f).coerceAtLeast(0.05f))
                    delay(20L)
                }
            } finally {
                destroyEntitySafely(flashRoot)
                closeResourcesSafely(owned)
            }
        }
    }

    private fun spawnAgentWeaponPickup(pos: Vector3) {
        if (disposed || !active || !rootEntity.valid) return
        val kind = if (nextPickupKindToggle) AgentPickupKind.RIGHT_SMG else AgentPickupKind.LEFT_SHOTGUN
        nextPickupKindToggle = !nextPickupKindToggle
        val res = ArrayList<Resource>()
        val isShotgun = kind == AgentPickupKind.LEFT_SHOTGUN
        val badgeTitle = if (isShotgun) "💥 散弹枪弹药" else "⚡ 冲锋枪弹药"
        val badgeAccent = if (isShotgun) 0xFFFB923C.toInt() else 0xFF38BDF8.toInt()

        // Real 3D textured ammo crate model (prop_ammo.glb) + compact floating weapon title above it
        val ammoModel = alphabetLib.instantiateProp(AlphabetPropKind.AMMO)
        res.addAll(ammoModel.ownedResources)
        val modelHolder = Entity().apply {
            setName("agent_pickup_crate_${nextAgentPickupId}")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(0f, -0.05f, 0f))
                setScaleVector(Vector3(0.624f, 0.624f, 0.624f))
            }
        }
        if (ammoModel.entity.valid) {
            modelHolder.addChild(ammoModel.entity)
        }

        val (coreEnt, labelRes) = VoiceDefenseVisualFactory.createSaoDuelBannerQuad(
            headline = badgeTitle,
            subtitle = "",
            accentColorInt = badgeAccent,
            isNumeral = false,
        )
        res.addAll(labelRes)
        coreEnt.components.get<TransformComponent>()?.apply {
            setPosition(Vector3(0f, 0.27f, 0f))
            setScaleVector(Vector3(0.30f, 0.30f, 0.30f))
        }

        val root = Entity().apply {
            setName("agent_pickup_root_${nextAgentPickupId}")
            components.get<TransformComponent>()?.setPosition(pos)
        }
        root.addChild(modelHolder)
        root.addChild(coreEnt)
        rootEntity.addChild(root)

        agentWeaponPickups.add(
            AgentWeaponPickup(
                id = nextAgentPickupId++,
                kind = kind,
                rootEntity = root,
                coreEntity = coreEnt,
                ringEntity = modelHolder,
                ownedResources = res,
                x = pos.x,
                y = pos.y,
                z = pos.z,
                anchorX = pos.x,
                anchorZ = pos.z,
                patrolDir = if (Random.nextBoolean()) 1f else -1f,
            ),
        )
    }

    private fun spawnHandPickupToast(
        isRightHand: Boolean,
        headline: String,
        accentColorInt: Int,
    ) {
        if (disposed || !active || !rootEntity.valid) return
        val (ent, res) = VoiceDefenseVisualFactory.createSaoDuelBannerQuad(
            headline = headline,
            subtitle = "",
            accentColorInt = accentColorInt,
            isNumeral = false,
        )
        val frame = resolveFixedMouthFrame()
        val headPos = frame.headPos
        val palm = if (isRightHand) rightHandSample?.palm else leftHandSample?.palm
        val startPos = if (palm != null) {
            Vector3(palm.x, palm.y + 0.13f, palm.z)
        } else {
            val side = if (isRightHand) 0.24f else -0.24f
            Vector3(
                headPos.x + frame.forward.x * 0.55f + agentRight.x * side,
                headPos.y - 0.12f,
                headPos.z + frame.forward.z * 0.55f + agentRight.z * side,
            )
        }
        val initYaw = (atan2((headPos.x - startPos.x).toDouble(), (headPos.z - startPos.z).toDouble()) * 180.0 / PI).toFloat()
        ent.components.get<TransformComponent>()?.apply {
            setPosition(startPos)
            setEulerAngles(EulerAngles(0f, initYaw, 0f))
            setScaleVector(Vector3(0.14f, 0.14f, 0.14f))
        }
        rootEntity.addChild(ent)
        scope.launch(Dispatchers.Main.immediate) {
            try {
                val steps = 36
                for (i in 1..steps) {
                    if (!isActive || disposed || !ent.valid) break
                    val u = i.toFloat() / steps.toFloat()
                    val curHead = resolveHeadCenter()
                    val livePalm = if (isRightHand) rightHandSample?.palm else leftHandSample?.palm
                    val bx = livePalm?.x ?: startPos.x
                    val by = (livePalm?.y?.plus(0.13f) ?: startPos.y) + u * 0.075f
                    val bz = livePalm?.z ?: startPos.z
                    val yaw = (atan2((curHead.x - bx).toDouble(), (curHead.z - bz).toDouble()) * 180.0 / PI).toFloat()
                    val s = if (u < 0.18f) {
                        0.10f + (0.15f - 0.10f) * (u / 0.18f)
                    } else if (u > 0.78f) {
                        0.15f * (1f - ((u - 0.78f) / 0.22f) * 0.55f)
                    } else {
                        0.15f
                    }
                    ent.components.get<TransformComponent>()?.apply {
                        setPosition(Vector3(bx, by, bz))
                        setEulerAngles(EulerAngles(0f, yaw, 0f))
                        setScaleVector(Vector3(s, s, s))
                    }
                    delay(32L)
                }
            } finally {
                destroyEntitySafely(ent)
                closeResourcesSafely(res.toMutableList())
            }
        }
    }

    private fun collectAgentWeaponPickup(pk: AgentWeaponPickup, headPos: Vector3) {
        pk.alive = false
        spawnShockwaveRing(
            position = Vector3(pk.x, pk.y, pk.z),
            normal = normalizeVector(Vector3(headPos.x - pk.x, headPos.y - pk.y, headPos.z - pk.z)),
            accentCyan = pk.kind == AgentPickupKind.RIGHT_SMG,
            scaleMult = 1.45f,
        )
        spawnAgentSparkBurst(
            pos = Vector3(pk.x, pk.y, pk.z),
            count = 14,
            colorKind = if (pk.kind == AgentPickupKind.RIGHT_SMG) 0 else 1,
            speedScale = 1.3f,
        )
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playDefenseNewRecord()
        }
        when (pk.kind) {
            AgentPickupKind.LEFT_SHOTGUN -> {
                leftShotgunCap = if (leftShotgunCap == 0) AGENT_SHOTGUN_BASE_CAP else leftShotgunCap + AGENT_SHOTGUN_CAP_STEP
                leftShotgunAmmo = leftShotgunCap
                leftShotgunMagRemaining = minOf(AGENT_SHOTGUN_MAG_SIZE, leftShotgunAmmo)
                leftReloadSec = 0f
                spawnHandPickupToast(
                    isRightHand = false,
                    headline = "💥 散弹 $leftShotgunAmmo/$leftShotgunCap",
                    accentColorInt = 0xFFFB923C.toInt(),
                )
                syncAgentHudAndRecord(banner = "👈💥 拾取左手散弹枪！弹药补满 $leftShotgunAmmo/$leftShotgunCap")
            }
            AgentPickupKind.RIGHT_SMG -> {
                rightSmgCap = if (rightSmgCap == 0) AGENT_SMG_BASE_CAP else rightSmgCap + AGENT_SMG_CAP_STEP
                rightSmgAmmo = rightSmgCap
                rightSmgMagRemaining = minOf(AGENT_SMG_MAG_SIZE, rightSmgAmmo)
                rightReloadSec = 0f
                spawnHandPickupToast(
                    isRightHand = true,
                    headline = "⚡ 冲锋 $rightSmgAmmo/$rightSmgCap",
                    accentColorInt = 0xFF38BDF8.toInt(),
                )
                syncAgentHudAndRecord(banner = "👉⚡ 拾取右手冲锋枪！弹药补满 $rightSmgAmmo/$rightSmgCap")
            }
        }
    }

    private fun stepAgentWeaponPickups(dt: Float, elapsedSec: Float, headPos: Vector3) {
        if (agentWeaponPickups.isEmpty()) return
        val rPalm = rightHandSample?.palm?.let { Vector3(it.x, it.y, it.z) }
        val lPalm = leftHandSample?.palm?.let { Vector3(it.x, it.y, it.z) }
        val iter = agentWeaponPickups.iterator()
        while (iter.hasNext()) {
            val pk = iter.next()
            pk.ageSec += dt
            if (!pk.alive || !pk.rootEntity.valid || pk.ageSec >= 14.0f) {
                destroyEntitySafely(pk.rootEntity)
                closeResourcesSafely(pk.ownedResources)
                iter.remove()
                continue
            }

            // Right-hand fist gravity also pulls weapon pickups right into your hand!
            if (handGravityGathering && rPalm != null) {
                val gx = rPalm.x - pk.x
                val gy = rPalm.y - pk.y
                val gz = rPalm.z - pk.z
                val gd = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(0.05f)
                val pull = 3.2f * dt
                pk.x += (gx / gd) * pull
                pk.y += (gy / gd) * pull
                pk.z += (gz / gd) * pull
            } else {
                // Patrol horizontally left-to-right in the arena (never flies into the player's face)
                val patrolSpeed = 0.58f
                val patrolHalfSpan = 1.15f
                pk.patrolOffset += pk.patrolDir * patrolSpeed * dt
                if (pk.patrolOffset >= patrolHalfSpan) {
                    pk.patrolOffset = patrolHalfSpan
                    pk.patrolDir = -1f
                } else if (pk.patrolOffset <= -patrolHalfSpan) {
                    pk.patrolOffset = -patrolHalfSpan
                    pk.patrolDir = 1f
                }
                pk.x = pk.anchorX + agentRight.x * pk.patrolOffset
                pk.z = pk.anchorZ + agentRight.z * pk.patrolOffset
            }

            // 1. Hand touch pickup
            var collected = false
            if (rPalm != null) {
                val dx = rPalm.x - pk.x; val dy = rPalm.y - pk.y; val dz = rPalm.z - pk.z
                if (dx * dx + dy * dy + dz * dz <= 0.30f * 0.30f) collected = true
            }
            if (!collected && lPalm != null) {
                val dx = lPalm.x - pk.x; val dy = lPalm.y - pk.y; val dz = lPalm.z - pk.z
                if (dx * dx + dy * dy + dz * dz <= 0.30f * 0.30f) collected = true
            }
            // 2. Shoot pickup with any launched 3D letter/word bullet
            if (!collected) {
                for (b in launchedBodies) {
                    if (!b.alive || !b.isAgentBullet) continue
                    val dx = b.x - pk.x; val dy = b.y - pk.y; val dz = b.z - pk.z
                    if (dx * dx + dy * dy + dz * dz <= 0.36f * 0.36f) {
                        collected = true
                        break
                    }
                }
            }

            if (collected) {
                collectAgentWeaponPickup(pk, headPos)
                destroyEntitySafely(pk.rootEntity)
                closeResourcesSafely(pk.ownedResources)
                iter.remove()
                continue
            }

            val bob = sin(elapsedSec * 3.4f + pk.id) * 0.045f
            pk.rootEntity.components.get<TransformComponent>()?.setPosition(Vector3(pk.x, pk.y + bob, pk.z))
            val faceYaw = (atan2((headPos.x - pk.x).toDouble(), (headPos.z - pk.z).toDouble()) * 180.0 / PI).toFloat()
            pk.coreEntity.components.get<TransformComponent>()?.setEulerAngles(EulerAngles(0f, faceYaw, 0f))
            pk.ringEntity?.components?.get<TransformComponent>()?.setEulerAngles(
                EulerAngles(10f, normalizeDegrees(elapsedSec * 72f + pk.id * 45f), 0f)
            )
        }
    }

    private fun stepAgentFloatingLetters(dt: Float, elapsedSec: Float, headPos: Vector3) {
        if (agentFloatingLetters.isEmpty()) return
        val iter = agentFloatingLetters.iterator()
        while (iter.hasNext()) {
            val fl = iter.next()
            if (!fl.alive || !fl.entity.valid) {
                destroyEntitySafely(fl.entity)
                iter.remove()
                continue
            }
            if (fl.isGravityCaptured) {
                fl.pitchDeg = normalizeDegrees(fl.pitchDeg + fl.angVelPitch * dt)
                fl.yawDeg = normalizeDegrees(fl.yawDeg + fl.angVelYaw * dt)
                fl.entity.components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(fl.x, fl.y, fl.z))
                    setEulerAngles(EulerAngles(fl.pitchDeg, fl.yawDeg, fl.rollDeg))
                }
                continue
            }

            if (fl.isFloatingIdle) {
                fl.floatingAgeSec += dt
                val idleTtl = if (fl.isKamehameha) {
                    (3.0f - fl.flightAgeSec).coerceAtLeast(0f)
                } else {
                    AGENT_FLOATING_AMMO_TTL_SEC
                }
                if (fl.floatingAgeSec >= idleTtl) {
                    destroyEntitySafely(fl.entity)
                    iter.remove()
                    continue
                }
                val drag = exp(-2.4f * dt)
                fl.vx *= drag
                fl.vy *= drag
                fl.vz *= drag
                fl.x += fl.vx * dt
                fl.y += (fl.vy + sin(elapsedSec * 1.5f + fl.yawDeg * 0.02f) * 0.03f) * dt
                fl.z += fl.vz * dt
                fl.yawDeg = normalizeDegrees(fl.yawDeg + 28f * dt)
                fl.entity.components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(fl.x, fl.y, fl.z))
                    setEulerAngles(EulerAngles(fl.pitchDeg, fl.yawDeg, fl.rollDeg))
                }
                continue
            }

            // Active flight (finger-gun bullet, Kamehameha torrent letter, or gravity-blasted ammo)
            fl.flightAgeSec += dt
            if (fl.isKamehameha && fl.flightAgeSec >= 3.0f) {
                destroyEntitySafely(fl.entity)
                iter.remove()
                continue
            }
            fl.x += fl.vx * dt
            fl.y += fl.vy * dt
            fl.z += fl.vz * dt
            fl.pitchDeg = normalizeDegrees(fl.pitchDeg + fl.angVelPitch * dt)
            fl.yawDeg = normalizeDegrees(fl.yawDeg + fl.angVelYaw * dt)
            fl.rollDeg = normalizeDegrees(fl.rollDeg + fl.angVelRoll * dt)

            // Check enemy lowercase orb interception
            var hitSomething = false
            for (orb in agentOrbs) {
                if (!orb.alive || orb.deflected) continue
                val odx = fl.x - orb.x
                val ody = fl.y - orb.y
                val odz = fl.z - orb.z
                if (odx * odx + ody * ody + odz * odz <= 0.34f * 0.34f) {
                    orb.alive = false
                    fl.alive = false
                    hitSomething = true
                    agentScore += 35
                    spawnAgentSparkBurst(pos = Vector3(orb.x, orb.y, orb.z), count = 4, colorKind = 0)
                    break
                }
            }

            // Check enemy hit
            if (!hitSomething) {
                for (enemy in agentEnemies) {
                    if (!enemy.alive || enemy.knockFlying) continue
                    val dx = fl.x - enemy.x
                    val dy = fl.y - enemy.y
                    val dz = fl.z - enemy.z
                    val hitR = if (enemy.isBoss) 0.68f else 0.42f
                    if (dx * dx + dy * dy + dz * dz <= hitR * hitR) {
                        fl.alive = false
                        hitSomething = true
                        val matchingBonus = if (fl.letter.equals(enemy.letter, ignoreCase = true)) 1 else 0
                        val totalDmg = fl.damage + matchingBonus
                        val label = when {
                            fl.isKamehameha -> "🌊 灵魂迸流「${fl.letter}」"
                            fl.isGravityBlasted -> "✊ 引力回收「${fl.letter}」"
                            matchingBonus > 0 -> "⚡ 同字母暴击「${fl.letter}」"
                            else -> "👆 字母弹「${fl.letter}」"
                        }
                        applyAgentDirectEnemyDamage(
                            enemy = enemy,
                            dmg = totalDmg,
                            headPos = headPos,
                            sourceLabel = label,
                            colorKind = if (fl.isKamehameha || fl.isGravityBlasted) 1 else 0,
                            playSfx = !fl.isKamehameha,
                        )
                        break
                    }
                }
            }

            if (hitSomething || !fl.alive) {
                destroyEntitySafely(fl.entity)
                iter.remove()
                continue
            }

            // Missed finger-gun letters smoothly transition into 30s zero-G floating space debris
            // (available for right-hand fist gravity). Kamehameha letters fly straight through like
            // Word Cannon projectiles without hovering at 4.2m or being pulled by gravity.
            if (!fl.isKamehameha) {
                val distFromHeadSq = (fl.x - headPos.x) * (fl.x - headPos.x) +
                    (fl.y - headPos.y) * (fl.y - headPos.y) +
                    (fl.z - headPos.z) * (fl.z - headPos.z)
                if (fl.flightAgeSec >= 0.95f || distFromHeadSq >= 4.2f * 4.2f) {
                    fl.isFloatingIdle = true
                    fl.isGravityBlasted = false
                    fl.floatingAgeSec = 0f
                    fl.vx *= 0.10f
                    fl.vy *= 0.10f
                    fl.vz *= 0.10f
                }
            }

            fl.entity.components.get<TransformComponent>()?.apply {
                setPosition(Vector3(fl.x, fl.y, fl.z))
                setEulerAngles(EulerAngles(fl.pitchDeg, fl.yawDeg, fl.rollDeg))
            }
        }
    }

    private fun clearAgentHandBadges() {
        destroyEntitySafely(leftHandBadgeEntity)
        leftHandBadgeEntity = null
        closeResourcesSafely(mutableListOf<Resource>().apply {
            leftHandBadgeMat?.let { add(it) }
            leftHandBadgeTex?.let { add(it) }
        })
        leftHandBadgeMat = null
        leftHandBadgeTex = null
        leftHandBadgeKey = ""

        destroyEntitySafely(rightHandBadgeEntity)
        rightHandBadgeEntity = null
        closeResourcesSafely(mutableListOf<Resource>().apply {
            rightHandBadgeMat?.let { add(it) }
            rightHandBadgeTex?.let { add(it) }
        })
        rightHandBadgeMat = null
        rightHandBadgeTex = null
        rightHandBadgeKey = ""
    }

    private fun ensureHandBadgeQuadMesh(): MeshResource {
        sharedHandBadgeMesh?.takeIf { it.valid }?.let { return it }
        val hw = 0.072f
        val hh = 0.022f
        val topV = CurvedPageMeshBuilder.detectBitmapTopV()
        val botV = 1f - topV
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
        return MeshResource.createWithMeshModel(model = model, bounds = null, name = "agent_hand_badge_quad").apply {
            toGlobal()
            sharedHandBadgeMesh = this
        }
    }

    private fun renderHandBadgeBitmap(label: String, accentArgb: Int): Bitmap {
        val w = 384
        val h = 116
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val rect = android.graphics.RectF(4f, 4f, w - 4f, h - 4f)
        val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(205, 11, 18, 36)
            style = android.graphics.Paint.Style.FILL
        }
        canvas.drawRoundRect(rect, 34f, 34f, bgPaint)

        val borderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = accentArgb
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 5f
        }
        canvas.drawRoundRect(rect, 34f, 34f, borderPaint)

        val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = accentArgb
            textSize = 44f
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val fm = textPaint.fontMetrics
        val baseline = h * 0.5f - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(label, w * 0.5f, baseline, textPaint)
        return bmp
    }

    private fun updateSingleHandBadge(
        isRight: Boolean,
        anchor: AimVec3?,
        label: String?,
        accentArgb: Int,
        headPos: Vector3,
    ) {
        if (anchor == null || label.isNullOrBlank()) {
            if (isRight) {
                rightHandBadgeEntity?.let { if (it.valid) it.enabled = false }
            } else {
                leftHandBadgeEntity?.let { if (it.valid) it.enabled = false }
            }
            return
        }
        val key = "$label|$accentArgb"
        val prevKey = if (isRight) rightHandBadgeKey else leftHandBadgeKey
        val existingEnt = if (isRight) rightHandBadgeEntity else leftHandBadgeEntity
        if (existingEnt == null || !existingEnt.valid || prevKey != key) {
            val bmp = renderHandBadgeBitmap(label, accentArgb)
            val tex = TextureResource(
                bmp,
                TextureCreateOption().apply {
                    name = "agent_hand_badge_tex_${if (isRight) "r" else "l"}_${System.nanoTime()}"
                    textureEncoding = TextureEncoding.SRGB
                    colorSpace = TextureColorSpace.SRGB
                    mipmapMode = TextureMipmapMode.NONE
                },
            )
            val sampler = MaterialTextureSampler().apply {
                sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
                tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            }
            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(Color4.WHITE)
                setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
                setCullingMode(MaterialCullingMode.NONE)
                setOpacity(0.96f)
                setDepthWrite(false)
                setApplyToneMapping(false)
            }
            val mesh = ensureHandBadgeQuadMesh()
            val ent = ModelEntity(mesh, mat).apply {
                setName("agent_hand_badge_${if (isRight) "right" else "left"}")
            }
            rootEntity.addChild(ent)
            if (isRight) {
                destroyEntitySafely(rightHandBadgeEntity)
                closeResourcesSafely(mutableListOf<Resource>().apply {
                    rightHandBadgeMat?.let { add(it) }
                    rightHandBadgeTex?.let { add(it) }
                })
                rightHandBadgeEntity = ent
                rightHandBadgeMat = mat
                rightHandBadgeTex = tex
                rightHandBadgeKey = key
            } else {
                destroyEntitySafely(leftHandBadgeEntity)
                closeResourcesSafely(mutableListOf<Resource>().apply {
                    leftHandBadgeMat?.let { add(it) }
                    leftHandBadgeTex?.let { add(it) }
                })
                leftHandBadgeEntity = ent
                leftHandBadgeMat = mat
                leftHandBadgeTex = tex
                leftHandBadgeKey = key
            }
        }
        val ent = (if (isRight) rightHandBadgeEntity else leftHandBadgeEntity) ?: return
        if (!ent.valid) return
        ent.enabled = true
        val sideSign = if (isRight) 1f else -1f
        val bx = anchor.x + agentRight.x * (0.055f * sideSign)
        val by = anchor.y + 0.088f
        val bz = anchor.z + agentRight.z * (0.055f * sideSign)
        val yawDeg = (atan2((headPos.x - bx).toDouble(), (headPos.z - bz).toDouble()) * 180.0 / PI).toFloat()
        ent.components.get<TransformComponent>()?.apply {
            setPosition(Vector3(bx, by, bz))
            setEulerAngles(EulerAngles(0f, yawDeg, 0f))
            setScaleVector(Vector3(1f, 1f, 1f))
        }
    }

    private fun updateAgentHandBadges(headPos: Vector3) {
        if (!rootEntity.valid) return
        val eval = agentHandEval
        val rightGun = eval.guns.firstOrNull { it.isRightHand }
        val leftGun = eval.guns.firstOrNull { !it.isRightHand }

        val kameMode = eval.mode == HandGravityGestureMath.AgentHandCombatMode.KAMEHAMEHA || agentKamehamehaFiringSec > 0f
        val kameReady = agentKamehamehaEnergy >= AGENT_KAMEHAMEHA_ENERGY_MAX

        // Right-hand badge: Kamehameha / Gravity / Word-Card Cannon / Right Weapon + Ammo / Reloading
        val (rightLabel, rightColor) = when {
            agentKamehamehaFiringSec > 0f ->
                "🌊 冲击波释放" to android.graphics.Color.parseColor("#38BDF8")
            kameMode && kameReady ->
                "🙌 冲击波就绪" to android.graphics.Color.parseColor("#38BDF8")
            kameMode ->
                "⚡ 充能 $agentKamehamehaEnergy/$AGENT_KAMEHAMEHA_ENERGY_MAX" to android.graphics.Color.parseColor("#FBBF24")
            eval.rightGravityFistActive || eval.rightGravityBlastActive ->
                "🌀 引力场" to android.graphics.Color.parseColor("#C084FC")
            eval.rightCardPalmActive ->
                "🖐️ 词咒大炮" to android.graphics.Color.parseColor("#34D399")
            rightGun != null && rightReloadSec > 0f ->
                "🔄 换弹中" to android.graphics.Color.parseColor("#FBBF24")
            rightGun != null && rightSmgAmmo > 0 ->
                "⚡ 冲锋枪 $rightSmgAmmo/$rightSmgCap" to android.graphics.Color.parseColor("#38BDF8")
            rightGun != null ->
                "🔫 手枪 $rightPistolAmmo/$AGENT_PISTOL_MAG_SIZE" to android.graphics.Color.parseColor("#93C5FD")
            else -> null to 0
        }
        updateSingleHandBadge(
            isRight = true,
            anchor = if (kameMode) {
                eval.kamehamehaOrigin ?: rightHandSample?.palm
            } else {
                rightHandSample?.palm
            },
            label = rightLabel,
            accentArgb = rightColor,
            headPos = headPos,
        )

        // Left-hand badge: Left Weapon + Ammo / Reloading (hidden during Kamehameha so single centered badge shows)
        val (leftLabel, leftColor) = when {
            kameMode -> null to 0
            leftGun != null && leftReloadSec > 0f ->
                "🔄 换弹中" to android.graphics.Color.parseColor("#FBBF24")
            leftGun != null && leftShotgunAmmo > 0 ->
                "💥 散弹枪 $leftShotgunAmmo/$leftShotgunCap" to android.graphics.Color.parseColor("#FB923C")
            leftGun != null ->
                "🔫 手枪 $leftPistolAmmo/$AGENT_PISTOL_MAG_SIZE" to android.graphics.Color.parseColor("#93C5FD")
            else -> null to 0
        }
        updateSingleHandBadge(
            isRight = false,
            anchor = leftHandSample?.palm,
            label = leftLabel,
            accentArgb = leftColor,
            headPos = headPos,
        )
    }

    private fun updateAgentHandVfx(elapsedSec: Float) {
        // Pure-color hand geometry (palm torus ring, dual-palm sphere, box beam) removed per UX polish.
        if (agentHandVfxRingEntity != null) {
            destroyEntitySafely(agentHandVfxRingEntity)
            agentHandVfxRingEntity = null
            agentHandVfxRingMat = null
        }
        if (agentKameSphereEntity != null) {
            destroyEntitySafely(agentKameSphereEntity)
            agentKameSphereEntity = null
        }
        if (agentKameBeamEntity != null) {
            destroyEntitySafely(agentKameBeamEntity)
            agentKameBeamEntity = null
        }

        // Pure-color fingertip debug dots removed; weapon shots now emit matching-color fingertip muzzle flashes
        if (agentRightGunDotEntity != null) {
            destroyEntitySafely(agentRightGunDotEntity)
            agentRightGunDotEntity = null
        }
        if (agentLeftGunDotEntity != null) {
            destroyEntitySafely(agentLeftGunDotEntity)
            agentLeftGunDotEntity = null
        }
    }

    private fun stepAgentSimulation(dt: Float, elapsedSec: Float) {
        if (agentGameOver) {
            stepAgentSparks(dt)
            return
        }
        if (agentPaused) {
            return
        }
        if (agentIsCountingDown) {
            stepAgentSparks(dt)
            return
        }
        val headPos = resolveHeadCenter()
        if (agentInvulnSec > 0f) {
            val prevInvuln = agentInvulnSec > 0f
            agentInvulnSec = (agentInvulnSec - dt).coerceAtLeast(0f)
            if (prevInvuln && agentInvulnSec <= 0f) {
                syncAgentHudAndRecord()
            }
        }

        stepAgentPortals(dt)
        stepAgentSparks(dt)
        stepAgentHandCombat(dt, elapsedSec, headPos)
        stepAgentFloatingLetters(dt, elapsedSec, headPos)

        // Drain staggered formation spawn queue (respects pause & countdown automatically)
        if (pendingFormationSpawns.isNotEmpty()) {
            val pendingIter = pendingFormationSpawns.iterator()
            while (pendingIter.hasNext()) {
                val p = pendingIter.next()
                p.delayRemainingSec -= dt
                if (p.delayRemainingSec <= 0f) {
                    spawnAgentEnemy(isBoss = false, formationSlot = p.slot)
                    pendingIter.remove()
                }
            }
        }

        // 0. Step timed stage timeline (pauses during stage-clear breather or Boss phases)
        val activeMobs = agentEnemies.count { it.alive && !it.knockFlying && !it.isBoss } + pendingFormationSpawns.size
        val activeBosses = agentEnemies.count { it.alive && !it.knockFlying && it.isBoss }
        val wasPaused = agentStageScheduler.timelinePausedForBoss
        val stageStep = if (agentStageBreatherSec > 0f) {
            agentStageBreatherSec = (agentStageBreatherSec - dt).coerceAtLeast(0f)
            com.echoloci.spatial.game.StageStepResult()
        } else {
            agentStageScheduler.step(dt, activeMobs, activeBosses)
        }

        if (stageStep.stageCleared != null) {
            val stageBonus = 500 * stageStep.stageCleared
            agentScore += stageBonus
            if (agentHp < agentMaxHp) {
                agentHp = (agentHp + 1).coerceAtMost(agentMaxHp)
            }
            agentKamehamehaCooldownSec = 0f
            agentStageBreatherSec = 2.5f
            startAgentBgm(isBoss = false)
            showAgentEventBanner(
                headline = "STAGE ${stageStep.stageCleared} CLEAR!",
                subtitle = "+$stageBonus PTS · +1 ❤️ · NEXT STAGE",
                accentColorInt = 0xFFF3CE74.toInt(),
                durationMs = 1950L,
            )
            agentWordCardManager.refillAllToMax(
                deck = agentShuffledDeck,
                activeEnemyLetters = emptySet(),
                usedWords = agentUsedWords,
            )
            syncAgentAsrHotwords()
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playDefenseWaveClear()
            }
            val nextTheme = VoiceAgentGameLogic.stageThemeTitle(agentStageScheduler.stage)
            syncAgentHudAndRecord(
                banner = "🏆 第 ${stageStep.stageCleared} 关突破！+$stageBonus 分 · +1 ❤️ · 词卡补满 & 龟派气功就绪 · 即将进入「$nextTheme」",
            )
        } else if (wasPaused && !stageStep.timelinePausedForBoss) {
            syncAgentHudAndRecord(banner = "⚡ 中场 Boss 击破！关卡计时恢复，继续迎战后续波次")
        }

        if (stageStep.mobsToSpawn > 0) {
            val plan = VoiceAgentGameLogic.buildWaveFormationPlan(
                count = stageStep.mobsToSpawn,
                waveIndex = agentWaveCounter++,
                stage = agentStageScheduler.stage,
                previousKind = lastAgentFormationKind,
            )
            lastAgentFormationKind = plan.kind
            for (slot in plan.slots) {
                if (slot.spawnDelaySec <= 0.01f) {
                    spawnAgentEnemy(isBoss = false, formationSlot = slot)
                } else {
                    pendingFormationSpawns.add(PendingFormationSpawn(slot = slot, delayRemainingSec = slot.spawnDelaySec))
                }
            }
            syncAgentHudAndRecord(
                banner = "🌀 第 ${agentStageScheduler.stage} 关 ·「${plan.kind.labelZh}」来袭（${plan.slots.size} 敌）！",
            )
        }
        if (stageStep.bossesToSpawn > 0) {
            val isDouble = stageStep.bossesToSpawn >= 2
            for (bIdx in 0 until stageStep.bossesToSpawn) {
                val bossAz = if (isDouble) {
                    if (bIdx == 0) -26f else 26f
                } else {
                    0f
                }
                val bossSlot = FormationSlot(
                    azimuthDeg = bossAz,
                    distanceM = 3.05f,
                    heightOffsetM = -0.05f,
                    tier = AgentHeightTier.MID,
                    movementPattern = AgentMovementPattern.ARC_STRAFE,
                    patternPhaseOffset = bIdx * 1.6f,
                )
                spawnAgentEnemy(isBoss = true, isDoubleBoss = isDouble, formationSlot = bossSlot)
            }
            if (latestState.settings.enableSpatialChimes) {
                store.audioEngine.playAgentBossAlert()
            }
            val bossLetters = agentEnemies.filter { it.isBoss && it.alive && !it.knockFlying }
                .joinToString(" & ") { it.letter.uppercaseChar().toString() }
            startAgentBgm(isBoss = true)
            showAgentEventBanner(
                headline = "BOSS INCOMING!",
                subtitle = if (bossLetters.isNotBlank()) "TARGET LETTER: $bossLetters" else "PREPARE FOR BOSS BATTLE",
                accentColorInt = 0xFFFB7185.toInt(),
                durationMs = 1550L,
            )
            val bossBanner = when {
                stageStep.bossKind == StageEventKind.FINAL_BOSS && isDouble ->
                    "👑👑 关底双 Boss「$bossLetters」降临！计时暂停，请用对应首字母英文击破"
                stageStep.bossKind == StageEventKind.FINAL_BOSS ->
                    "👑 关底巨型 Boss「$bossLetters」降临！计时暂停，喊「$bossLetters」开头单词攻击"
                isDouble ->
                    "⚔️⚔️ 中场双 Boss「$bossLetters」登场！击破后恢复关卡计时"
                else ->
                    "⚔️ 中场巨型 Boss「$bossLetters」登场！计时暂停，击破后继续本关"
            }
            syncAgentHudAndRecord(banner = bossBanner)
        }

        val nowMs = System.currentTimeMillis()
        if (nowMs - lastAgentRadarTickMs >= 160L) {
            lastAgentRadarTickMs = nowMs
            val frame = resolveFixedMouthFrame()
            val flatLen = sqrt(frame.forward.x * frame.forward.x + frame.forward.z * frame.forward.z).coerceAtLeast(1e-3f)
            val fx = frame.forward.x / flatLen
            val fz = frame.forward.z / flatLen
            val rx = -fz
            val rz = fx
            val relYaws = ArrayList<Float>()
            for (e in agentEnemies) {
                if (!e.alive || e.knockFlying) continue
                val vx = e.x - headPos.x
                val vz = e.z - headPos.z
                val forwardDot = vx * fx + vz * fz
                val rightDot = vx * rx + vz * rz
                val relYaw = (atan2(rightDot.toDouble(), forwardDot.toDouble()) * 180.0 / PI).toFloat()
                relYaws.add(relYaw)
            }
            val radar = VoiceAgentGameLogic.computeOffscreenRadar(relYaws)
            val radarChanged = radar.leftCount != agentLeftThreats ||
                radar.rightCount != agentRightThreats ||
                radar.behindCount != agentBehindThreats
            if (radarChanged) {
                agentAimTargetLetter = null
                agentLeftThreats = radar.leftCount
                agentRightThreats = radar.rightCount
                agentBehindThreats = radar.behindCount
                store.updateVoiceAgentHud {
                    it.copy(
                        aimTargetLetter = null,
                        leftThreatCount = agentLeftThreats,
                        rightThreatCount = agentRightThreats,
                        behindThreatCount = agentBehindThreats,
                    )
                }
            }
        }
        if (nowMs - lastAgentHudTickMs >= 450L) {
            lastAgentHudTickMs = nowMs
            val labelNow = formatStagePhaseLabel()
            if (store.state.value.voiceAgentHud.stagePhaseLabel != labelNow) {
                store.updateVoiceAgentHud { it.copy(stagePhaseLabel = labelNow) }
            }
        }

        // 1. Check active word-card / gravity-blasted 3D word bullets vs incoming lowercase orbs and enemies
        for (bullet in launchedBodies) {
            if (!bullet.alive || !bullet.isAgentBullet) continue
            if (bullet.isAgentFloatingIdle || bullet.isGravityCaptured) continue

            // 1a. Word bullet intercepts and shatters incoming lowercase letter bullets while piercing through
            for (orb in agentOrbs) {
                if (!orb.alive || orb.deflected) continue
                val odx = bullet.x - orb.x
                val ody = bullet.y - orb.y
                val odz = bullet.z - orb.z
                if (odx * odx + ody * ody + odz * odz <= 0.44f * 0.44f) {
                    orb.alive = false
                    val orbPos = Vector3(orb.x, orb.y, orb.z)
                    val mult = VoiceAgentGameLogic.computeScoreMultiplier(agentCombo)
                    val pts = (60 * mult).toInt()
                    agentScore += pts
                    spawnShockwaveRing(
                        position = orbPos,
                        normal = normalizeVector(Vector3(orbPos.x - headPos.x, orbPos.y - headPos.y, orbPos.z - headPos.z)),
                        accentCyan = true,
                        scaleMult = 1.25f,
                    )
                    spawnAgentSparkBurst(pos = orbPos, count = 6, colorKind = 0, speedScale = 1.0f)
                    if (latestState.settings.enableSpatialChimes) {
                        store.audioEngine.playAgentHandBlock()
                    }
                    syncAgentHudAndRecord(
                        banner = "💥 词炮击碎「${orb.letter}」字母弹并继续穿透！+$pts 分",
                    )
                }
            }

            // 1b. Word-card heavy cannon or gravity-blasted word vs uppercase monsters / giant Bosses
            for (enemy in agentEnemies) {
                if (!enemy.alive || enemy.knockFlying) continue
                val dx = bullet.x - enemy.x
                val dy = bullet.y - enemy.y
                val dz = bullet.z - enemy.z
                val hitRadius = if (enemy.isBoss) 0.78f else 0.50f
                if (dx * dx + dy * dy + dz * dz <= hitRadius * hitRadius) {
                    bullet.alive = false
                    val spokenWord = bullet.spokenWords.firstOrNull()
                        ?: bullet.displayText.trim().lowercase(Locale.ROOT)
                    val isNewWord = spokenWord.isNotBlank() && agentUsedWords.add(spokenWord)
                    if (isNewWord) {
                        agentCombo++
                        if (agentCombo > agentMaxCombo) agentMaxCombo = agentCombo
                        agentUsedWordOrder.add(spokenWord.uppercase(Locale.ROOT))
                    }
                    val letterBonus = if (VoiceAgentGameLogic.matchesMonsterInitial(spokenWord, enemy.letter)) 1 else 0
                    val totalDmg = (bullet.agentDamage + letterBonus).coerceAtLeast(1)
                    val label = if (bullet.isGravityBlasted) {
                        "✊ 引力重炮「${bullet.displayText}」"
                    } else if (letterBonus > 0) {
                        "🌟 首字母暴击词炮「${bullet.displayText}」"
                    } else {
                        "🖐️ 词卡重炮「${bullet.displayText}」"
                    }
                    applyAgentDirectEnemyDamage(
                        enemy = enemy,
                        dmg = totalDmg,
                        headPos = headPos,
                        sourceLabel = label,
                        colorKind = 1,
                    )
                    break
                }
            }
        }
        if (launchedBodies.any { !it.alive }) {
            for (b in launchedBodies) {
                if (!b.alive) {
                    unregisterEntityHierarchy(b.entity)
                    destroyEntitySafely(b.entity)
                    closeResourcesSafely(b.ownedResources)
                }
            }
            launchedBodies.removeAll { !it.alive }
        }

        // 2. Step 360° uppercase monsters & giant Bosses: emerge -> slowly move toward player -> scatter/burst fire -> body-slam
        var activeEnemyListChanged = false
        val enemyIter = agentEnemies.iterator()
        while (enemyIter.hasNext()) {
            val e = enemyIter.next()
            if (e.knockFlying) {
                e.flySec += dt
                e.x += e.vel.x * dt
                e.y += e.vel.y * dt
                e.z += e.vel.z * dt
                e.vel = Vector3(e.vel.x, e.vel.y - 9.0f * dt, e.vel.z)
                val shrink = (1f - e.flySec * 0.9f).coerceAtLeast(0.15f)
                val flyYaw = (atan2((headPos.x - e.x).toDouble(), (headPos.z - e.z).toDouble()) * 180.0 / PI).toFloat()
                e.rootEntity.components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(e.x, e.y, e.z))
                    setEulerAngles(EulerAngles(e.flySec * 280f, flyYaw + e.flySec * 460f, 0f))
                    setScaleVector(Vector3(e.baseScale * shrink, e.baseScale * shrink, e.baseScale * shrink))
                }
                if (e.flySec >= 0.72f) {
                    releaseAgentEnemy(e)
                    enemyIter.remove()
                    activeEnemyListChanged = true
                }
                continue
            }

            if (e.hitFlashSec > 0f) e.hitFlashSec = (e.hitFlashSec - dt).coerceAtLeast(0f)
            e.modelInstance.setPlaybackSpeed(1.0f)
            e.modelInstance.ensureLoopPlaying()

            // Boss Phase 2 enrage below 35% HP
            if (e.isBoss && !e.enraged && e.hp > 0 && e.hp * 100 <= e.maxHp * 35) {
                e.enraged = true
                e.bossAuraMat?.setBaseColor(Color4(1.0f, 0.18f, 0.24f, 1f))
                spawnAgentSparkBurst(pos = Vector3(e.x, e.y, e.z), count = 14, colorKind = 2, speedScale = 1.4f)
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playAgentBossAlert()
                }
                syncAgentHudAndRecord(banner = "🔥 巨型 Boss「${e.letter.uppercaseChar()}」进入狂暴阶段！弹幕加速！")
            }

            e.bossAuraEntity?.components?.get<TransformComponent>()?.setEulerAngles(
                EulerAngles(0f, normalizeDegrees(elapsedSec * if (e.enraged) 185f else 95f), 0f),
            )

            e.emergeSec += dt
            val emergeFraction: Float
            if (e.emergeSec < 0.55f) {
                val u = (e.emergeSec / 0.55f).coerceIn(0f, 1f)
                val inv = 1f - u
                val ease = 1f - inv * inv * inv
                emergeFraction = 0.15f + 0.85f * ease
                e.x = e.portalPos.x + (e.hoverAnchorPos.x - e.portalPos.x) * ease
                e.y = e.portalPos.y + (e.hoverAnchorPos.y - e.portalPos.y) * ease
                e.z = e.portalPos.z + (e.hoverAnchorPos.z - e.portalPos.z) * ease
            } else {
                emergeFraction = 1.0f
                e.patternAgeSec += dt
                val pAge = e.patternAgeSec
                val baseY = (headPos.y + e.baseHeightM).coerceIn(headPos.y - 0.85f, headPos.y + 0.45f)

                when (e.movementPattern) {
                    AgentMovementPattern.STATIONARY_TURRET -> {
                        // Hold formation slot with gentle synchronized breathing hover (never charges player)
                        val breathY = sin(pAge * 2.0f + e.patternPhaseOffset) * 0.045f
                        e.x = e.hoverAnchorPos.x
                        e.y = (baseY + breathY).coerceIn(headPos.y - 0.90f, headPos.y + 0.50f)
                        e.z = e.hoverAnchorPos.z
                    }
                    AgentMovementPattern.ARC_STRAFE -> {
                        // Smooth Gundam-funnel circular arc strafe starting seamlessly from portal anchor (zero snap)
                        val patrolRamp = (pAge / 0.65f).coerceIn(0f, 1f)
                        val dirSign = if (e.patternPhaseOffset < PI.toFloat()) 1f else -1f
                        val angularFreq = if (e.isBoss) 0.68f else 1.02f
                        val swingDeg = if (e.isBoss) 20f else 18f
                        val curAzDeg = e.azimuthDeg + sin(pAge * angularFreq) * swingDeg * dirSign * patrolRamp
                        val azRad = Math.toRadians(curAzDeg.toDouble())
                        val cAz = cos(azRad).toFloat()
                        val sAz = sin(azRad).toFloat()
                        val dirX = agentFwd.x * cAz + agentRight.x * sAz
                        val dirZ = agentFwd.z * cAz + agentRight.z * sAz
                        e.x = agentOrigin.x + dirX * e.orbitRadiusM
                        e.z = agentOrigin.z + dirZ * e.orbitRadiusM
                        val bobY = sin(pAge * 1.8f) * 0.055f * patrolRamp
                        e.y = (baseY + bobY).coerceIn(headPos.y - 0.90f, headPos.y + 0.50f)
                    }
                    AgentMovementPattern.FIGURE_EIGHT_PATROL -> {
                        // Smooth Lissajous figure-8 patrol starting seamlessly from formation anchor (zero snap)
                        val patrolRamp = (pAge / 0.65f).coerceIn(0f, 1f)
                        val dirSign = if (e.patternPhaseOffset < PI.toFloat()) 1f else -1f
                        val rad = Math.toRadians(e.azimuthDeg.toDouble())
                        val dirX = agentFwd.x * cos(rad).toFloat() + agentRight.x * sin(rad).toFloat()
                        val dirZ = agentFwd.z * cos(rad).toFloat() + agentRight.z * sin(rad).toFloat()
                        val tanX = -dirZ
                        val tanZ = dirX
                        val lateral = sin(pAge * 1.05f) * 0.45f * dirSign * patrolRamp
                        val vertical = sin(pAge * 2.10f) * 0.18f * patrolRamp
                        e.x = e.hoverAnchorPos.x + tanX * lateral
                        e.z = e.hoverAnchorPos.z + tanZ * lateral
                        e.y = (baseY + vertical).coerceIn(headPos.y - 0.90f, headPos.y + 0.50f)
                    }
                    AgentMovementPattern.STEADY_ADVANCE -> {
                        // Tactical advance that halts at 1.85m hover ring for ranged combat (no close-range body slam!)
                        val toPlayerX = headPos.x - e.x
                        val toPlayerZ = headPos.z - e.z
                        val horizDist = sqrt(toPlayerX * toPlayerX + toPlayerZ * toPlayerZ).coerceAtLeast(1e-3f)
                        val desiredY = (baseY + sin(pAge * 2.0f + e.patternPhaseOffset) * 0.055f)
                            .coerceIn(headPos.y - 0.90f, headPos.y + 0.50f)
                        e.y += (desiredY - e.y) * (dt * 2.4f).coerceAtMost(1f)
                        if (horizDist > 1.85f) {
                            val stepDist = minOf(e.moveSpeedMps * dt, horizDist - 1.85f)
                            e.x += (toPlayerX / horizDist) * stepDist
                            e.z += (toPlayerZ / horizDist) * stepDist
                        } else {
                            // Gentle lateral tactical hover strafe at 1.85m
                            val tanX = -toPlayerZ / horizDist
                            val tanZ = toPlayerX / horizDist
                            val strafe = cos(pAge * 1.1f + e.patternPhaseOffset) * 0.22f * dt
                            e.x += tanX * strafe
                            e.z += tanZ * strafe
                        }
                    }
                }

                // Clean aimed single/burst shots for mobs; symmetric odd-numbered fan or 3-shot burst for Boss
                val stage = agentStageScheduler.stage
                if (e.burstRemaining > 0) {
                    e.burstCooldownSec -= dt
                    if (e.burstCooldownSec <= 0f) {
                        e.burstRemaining--
                        e.burstCooldownSec = if (e.isBoss) 0.22f else 0.28f
                        spawnAgentEnemyScatterOrbs(
                            enemy = e,
                            targetHead = headPos,
                            count = 1,
                            maxYawSpreadDeg = 2.0f,
                            maxPitchSpreadDeg = 2.0f,
                        )
                    }
                } else {
                    e.fireCooldownSec -= dt
                    if (!e.telegraphAnimPlayed && e.fireCooldownSec in 0.05f..0.85f) {
                        e.telegraphAnimPlayed = true
                        e.modelInstance.playOneShot("Attack")
                    }
                    if (e.fireCooldownSec <= 0f) {
                        e.telegraphAnimPlayed = false
                        val projType = if (e.isBoss) {
                            VoiceAgentGameLogic.pickEnemyProjectileType(isBoss = true, stage = stage)
                        } else if (Random.nextFloat() < 0.72f) {
                            e.role.preferredProjectile
                        } else {
                            VoiceAgentGameLogic.pickEnemyProjectileType(isBoss = false, stage = stage)
                        }
                        if (e.isBoss) {
                            val enrageFactor = if (e.enraged) 0.74f else 1.0f
                            e.fireCooldownSec = ((2.5f - (stage - 1) * 0.16f).coerceAtLeast(1.45f) + Random.nextFloat() * 0.85f) * enrageFactor
                            when (projType) {
                                AgentProjectileType.SPREAD_FAN -> {
                                    spawnAgentEnemyScatterOrbs(
                                        enemy = e,
                                        targetHead = headPos,
                                        count = 3,
                                        maxYawSpreadDeg = 11f,
                                        maxPitchSpreadDeg = 4f,
                                        projectileType = AgentProjectileType.SPREAD_FAN,
                                    )
                                }
                                AgentProjectileType.HOMING_MISSILE -> {
                                    spawnAgentEnemyScatterOrbs(
                                        enemy = e,
                                        targetHead = headPos,
                                        count = 1,
                                        maxYawSpreadDeg = 4f,
                                        maxPitchSpreadDeg = 3f,
                                        projectileType = AgentProjectileType.HOMING_MISSILE,
                                    )
                                }
                                AgentProjectileType.LASER_BOLT -> {
                                    spawnAgentEnemyScatterOrbs(
                                        enemy = e,
                                        targetHead = headPos,
                                        count = 1,
                                        maxYawSpreadDeg = 1.5f,
                                        maxPitchSpreadDeg = 1.5f,
                                        projectileType = AgentProjectileType.LASER_BOLT,
                                    )
                                    e.burstRemaining = 2
                                    e.burstCooldownSec = 0.20f
                                }
                            }
                        } else {
                            e.fireCooldownSec = (4.2f - (stage - 1) * 0.24f).coerceAtLeast(2.5f) + Random.nextFloat() * 1.6f
                            when (projType) {
                                AgentProjectileType.SPREAD_FAN -> {
                                    spawnAgentEnemyScatterOrbs(
                                        enemy = e,
                                        targetHead = headPos,
                                        count = 3,
                                        maxYawSpreadDeg = 9.5f,
                                        maxPitchSpreadDeg = 3.5f,
                                        projectileType = AgentProjectileType.SPREAD_FAN,
                                    )
                                }
                                AgentProjectileType.HOMING_MISSILE -> {
                                    spawnAgentEnemyScatterOrbs(
                                        enemy = e,
                                        targetHead = headPos,
                                        count = 1,
                                        maxYawSpreadDeg = 4f,
                                        maxPitchSpreadDeg = 3f,
                                        projectileType = AgentProjectileType.HOMING_MISSILE,
                                    )
                                }
                                AgentProjectileType.LASER_BOLT -> {
                                    spawnAgentEnemyScatterOrbs(
                                        enemy = e,
                                        targetHead = headPos,
                                        count = 1,
                                        maxYawSpreadDeg = 1.5f,
                                        maxPitchSpreadDeg = 1.5f,
                                        projectileType = AgentProjectileType.LASER_BOLT,
                                    )
                                    if (Random.nextFloat() < 0.35f) {
                                        e.burstRemaining = 1
                                        e.burstCooldownSec = 0.26f
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val pulse = when {
                e.hitFlashSec > 0f -> 1.12f
                e.fireCooldownSec <= 0.85f && e.emergeSec >= 0.55f -> 1.07f
                else -> 1.0f
            }
            val s = e.baseScale * emergeFraction * pulse
            val faceYaw = (atan2((headPos.x - e.x).toDouble(), (headPos.z - e.z).toDouble()) * 180.0 / PI).toFloat()
            e.rootEntity.components.get<TransformComponent>()?.apply {
                setPosition(Vector3(e.x, e.y, e.z))
                setEulerAngles(EulerAngles(0f, faceYaw, 0f))
                setScaleVector(Vector3(s, s, s))
            }
        }
        // Pairwise soft-separation so live 3D enemies never clip/overlap each other
        val enemyCount = agentEnemies.size
        if (enemyCount >= 2) {
            for (i in 0 until enemyCount) {
                val a = agentEnemies[i]
                if (!a.alive || a.knockFlying || a.emergeSec < 0.60f) continue
                val rA = if (a.isBoss) 0.44f else if (a.isElite) 0.30f else 0.24f
                for (j in (i + 1) until enemyCount) {
                    val b = agentEnemies[j]
                    if (!b.alive || b.knockFlying || b.emergeSec < 0.60f) continue
                    val rB = if (b.isBoss) 0.44f else if (b.isElite) 0.30f else 0.24f
                    val minDist = rA + rB + 0.16f
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val dz = b.z - a.z
                    val dSq = dx * dx + dy * dy + dz * dz
                    if (dSq < minDist * minDist) {
                        val d = sqrt(dSq).coerceAtLeast(0.01f)
                        val push = ((minDist - d) * 0.5f).coerceAtMost(0.18f)
                        val nx = if (d > 0.015f) dx / d else 1f
                        val ny = if (d > 0.015f) dy / d else 0f
                        val nz = if (d > 0.015f) dz / d else 0f
                        a.x -= nx * push
                        a.y = (a.y - ny * push * 0.5f).coerceIn(0.88f, 2.38f)
                        a.z -= nz * push
                        b.x += nx * push
                        b.y = (b.y + ny * push * 0.5f).coerceIn(0.88f, 2.38f)
                        b.z += nz * push
                        a.rootEntity.components.get<TransformComponent>()?.setPosition(Vector3(a.x, a.y, a.z))
                        b.rootEntity.components.get<TransformComponent>()?.setPosition(Vector3(b.x, b.y, b.z))
                    }
                }
            }
        }
        if (activeEnemyListChanged) {
            syncAgentAsrHotwords()
        }

        // 3. Step lowercase letter bullets: hand/controller swat-block, deflected-orb counter-hit, head hit, and physical dodge
        agentOrbTrailAccum += dt
        val emitHomingTrail = agentOrbTrailAccum >= 0.15f
        if (emitHomingTrail) agentOrbTrailAccum = 0f
        val orbIter = agentOrbs.iterator()
        while (orbIter.hasNext()) {
            val orb = orbIter.next()
            if (!orb.alive) {
                orb.modelInstance.release()
                destroyEntitySafely(orb.entity)
                orbIter.remove()
                continue
            }
            orb.ageSec += dt
            if (!orb.deflected && orb.projectileType == AgentProjectileType.HOMING_MISSILE && orb.ageSec <= 2.4f) {
                if (emitHomingTrail) {
                    spawnAgentSparkBurst(pos = Vector3(orb.x, orb.y, orb.z), count = 1, colorKind = 1, speedScale = 0.25f)
                }
                val tx = headPos.x - orb.x
                val ty = headPos.y - orb.y
                val tz = headPos.z - orb.z
                val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(0.05f)
                if (tLen > 0.55f) {
                    val spd = sqrt(orb.vx * orb.vx + orb.vy * orb.vy + orb.vz * orb.vz).coerceAtLeast(0.6f)
                    val steer = (1.35f * dt).coerceAtMost(0.18f)
                    val desiredVx = (tx / tLen) * spd
                    val desiredVy = (ty / tLen) * spd
                    val desiredVz = (tz / tLen) * spd
                    orb.vx += (desiredVx - orb.vx) * steer
                    orb.vy += (desiredVy - orb.vy) * steer
                    orb.vz += (desiredVz - orb.vz) * steer
                }
            }
            orb.x += orb.vx * dt
            orb.y += orb.vy * dt
            orb.z += orb.vz * dt
            orb.spinPitchDeg = normalizeDegrees(orb.spinPitchDeg + if (orb.deflected) 420f * dt else 130f * dt)
            orb.spinYawDeg = normalizeDegrees(orb.spinYawDeg + if (orb.deflected) 540f * dt else 190f * dt)

            val orbScale = if (orb.deflected) {
                (0.32f * (1f - orb.deflectAgeSec * 0.7f)).coerceAtLeast(0.12f)
            } else if (orb.isBossShot) {
                0.34f
            } else {
                0.28f
            }
            orb.entity.components.get<TransformComponent>()?.apply {
                setPosition(Vector3(orb.x, orb.y, orb.z))
                setEulerAngles(EulerAngles(orb.spinPitchDeg, orb.spinYawDeg, 0f))
                setScaleVector(Vector3(orbScale, orbScale, orbScale))
            }

            if (orb.deflected) {
                orb.deflectAgeSec += dt
                var hitEnemy = false
                for (enemy in agentEnemies) {
                    if (!enemy.alive || enemy.knockFlying) continue
                    val edx = orb.x - enemy.x
                    val edy = orb.y - enemy.y
                    val edz = orb.z - enemy.z
                    val hitR = if (enemy.isBoss) 0.65f else 0.42f
                    if (edx * edx + edy * edy + edz * edz <= hitR * hitR) {
                        enemy.hp = (enemy.hp - 1).coerceAtLeast(0)
                        enemy.hitFlashSec = 0.22f
                        enemy.modelInstance.playOneShot("Hit")
                        spawnShockwaveRing(
                            position = Vector3(orb.x, orb.y, orb.z),
                            normal = normalizeVector(Vector3(headPos.x - orb.x, headPos.y - orb.y, headPos.z - orb.z)),
                            accentCyan = true,
                            scaleMult = 1.0f,
                        )
                        if (enemy.hp <= 0) {
                            enemy.knockFlying = true
                            val away = normalizeVector(Vector3(enemy.x - headPos.x, enemy.y - headPos.y, enemy.z - headPos.z))
                            enemy.vel = Vector3(away.x * 5.0f, 3.6f, away.z * 5.0f)
                            enemy.flySec = 0f
                            agentKills++
                            if (agentKamehamehaFiringSec <= 0f && agentKamehamehaEnergy < AGENT_KAMEHAMEHA_ENERGY_MAX) {
                                agentKamehamehaEnergy = (agentKamehamehaEnergy + 1).coerceAtMost(AGENT_KAMEHAMEHA_ENERGY_MAX)
                            }
            if ((enemy.isElite || enemy.isBoss) && agentWeaponPickups.size < 2) {
                spawnAgentWeaponPickup(
                    pos = Vector3(enemy.x, enemy.y.coerceIn(0.95f, 1.95f), enemy.z),
                )
            }
                            agentScore += if (enemy.isBoss) 500 else 150
                            if (enemy.isBoss && agentHp < agentMaxHp) {
                                agentHp = (agentHp + 1).coerceAtMost(agentMaxHp)
                            }
                        }
                        syncAgentHudAndRecord(banner = "🖐️ 拍飞「${orb.letter}」反砸命中「${enemy.letter.uppercaseChar()}」-1 HP！")
                        hitEnemy = true
                        break
                    }
                }
                if (hitEnemy || orb.deflectAgeSec >= 0.85f) {
                    orb.modelInstance.release()
                    destroyEntitySafely(orb.entity)
                    orbIter.remove()
                }
                continue
            }

            // 3a. Hand / controller swat & block check
            var blockedByHand = false
            for (swatter in swatters) {
                val spos = swatter.lastPos ?: continue
                if (swatter.validFrames < 1) continue
                val sdx = orb.x - spos.x
                val sdy = orb.y - spos.y
                val sdz = orb.z - spos.z
                val blockR = swatter.radiusM + 0.16f
                if (sdx * sdx + sdy * sdy + sdz * sdz <= blockR * blockR) {
                    val sv = swatter.smoothVel
                    val svLen = sqrt(sv.x * sv.x + sv.y * sv.y + sv.z * sv.z)
                    val outDir = if (svLen >= 0.35f) {
                        normalizeVector(Vector3(sv.x, sv.y + 0.25f, sv.z))
                    } else {
                        normalizeVector(Vector3(orb.x - headPos.x, orb.y - headPos.y + 0.15f, orb.z - headPos.z))
                    }
                    val deflectSpeed = 4.8f + svLen.coerceAtMost(2.5f)
                    orb.deflected = true
                    orb.deflectAgeSec = 0f
                    orb.vx = outDir.x * deflectSpeed
                    orb.vy = outDir.y * deflectSpeed
                    orb.vz = outDir.z * deflectSpeed
                    agentBlocks++
                    val pts = (80 * VoiceAgentGameLogic.computeScoreMultiplier(agentCombo)).toInt()
                    agentScore += pts
                    spawnShockwaveRing(
                        position = Vector3(orb.x, orb.y, orb.z),
                        normal = outDir,
                        accentCyan = true,
                        scaleMult = 1.2f,
                    )
                    spawnAgentSparkBurst(pos = Vector3(orb.x, orb.y, orb.z), count = 7, colorKind = 0, speedScale = 1.1f)
                    if (latestState.settings.enableSpatialChimes) {
                        store.audioEngine.playAgentHandBlock()
                    }
                    syncAgentHudAndRecord(banner = "🖐️ 格挡拍飞「${orb.letter}」！+$pts 分")
                    blockedByHand = true
                    break
                }
            }
            if (blockedByHand) continue

            // 3b. Head hit check
            val dxHead = orb.x - headPos.x
            val dyHead = orb.y - headPos.y
            val dzHead = orb.z - headPos.z
            val distHead = sqrt(dxHead * dxHead + dyHead * dyHead + dzHead * dzHead)

            if (distHead <= 0.28f) {
                val hitLetter = orb.letter
                val hitDir = normalizeVector(Vector3(orb.x - headPos.x, orb.y - headPos.y, orb.z - headPos.z))
                orb.modelInstance.release()
                destroyEntitySafely(orb.entity)
                orbIter.remove()
                if (agentInvulnSec > 0f) {
                    continue
                }
                agentHp = (agentHp - 1).coerceAtLeast(0)
                agentInvulnSec = 1.2f
                agentCombo = 0
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playDefenseDamageHit()
                }
                spawnShockwaveRing(
                    position = Vector3(
                        headPos.x + hitDir.x * 0.45f,
                        headPos.y + hitDir.y * 0.45f,
                        headPos.z + hitDir.z * 0.45f,
                    ),
                    normal = hitDir,
                    accentCyan = false,
                    scaleMult = 1.55f,
                )
                if (agentHp <= 0) {
                    agentGameOver = true
                    stopAgentBgm()
                    // Keep remaining live enemies frozen in mid-air (like paused); only clear active enemy projectiles
                    for (remOrb in agentOrbs) {
                        remOrb.alive = false
                        remOrb.modelInstance.release()
                        destroyEntitySafely(remOrb.entity)
                    }
                    agentOrbs.clear()
                    if (latestState.settings.enableSpatialChimes) {
                        store.audioEngine.playDefenseGameOver()
                    }
                    showAgentEventBanner(
                        headline = "GAME OVER",
                        subtitle = "STAGE ${agentStageScheduler.stage} · SCORE $agentScore",
                        accentColorInt = 0xFFFB7185.toInt(),
                        durationMs = 1400L,
                        persistent = true,
                    )
                    syncAgentHudAndRecord(
                        banner = "💔 特工倒地！第 ${agentStageScheduler.stage} 关 · 击倒 $agentKills 敌 · 格挡 $agentBlocks · 闪避 $agentDodges · 总分 $agentScore",
                    )
                    return
                } else {
                    showAgentEventBanner(
                        headline = "-1 ❤️ HIT!",
                        subtitle = "HP $agentHp / $agentMaxHp",
                        accentColorInt = 0xFFFB7185.toInt(),
                        durationMs = 780L,
                    )
                    syncAgentHudAndRecord(
                        banner = "💥 被小写字母「$hitLetter」击中 -1 ❤️！连击中断 · 可伸手拍飞/嘴炮击碎/侧身闪避",
                    )
                }
                continue
            }

            // 3c. Physical dodge check
            val traveled = sqrt(
                (orb.x - orb.startPos.x) * (orb.x - orb.startPos.x) +
                    (orb.y - orb.startPos.y) * (orb.y - orb.startPos.y) +
                    (orb.z - orb.startPos.z) * (orb.z - orb.startPos.z),
            )
            if (!orb.checkedDodge && traveled >= orb.distToStartHead + 0.22f) {
                orb.checkedDodge = true
                agentDodges++
                agentScore += 50
                if (latestState.settings.enableSpatialChimes) {
                    store.audioEngine.playZeroGBounceChime(intensity = 0.7f)
                }
                syncAgentHudAndRecord(
                    banner = "🕶️ 侧身完美闪避「${orb.letter}」！+50 分",
                )
            }
            if (orb.ageSec >= 4.2f) {
                orb.modelInstance.release()
                destroyEntitySafely(orb.entity)
                orbIter.remove()
            }
        }
    }

    /**
     * Low-angle 3D cockpit Dock pose rigidly locked at a fixed horizontal distance and vertical
     * offset below the HMD (ignoring pitch so looking up never lifts the Dock into view).
     */
    fun getAgentPlayingCardDockPose(): Pair<Vector3, EulerAngles> {
        val headPos = resolveHeadCenter()
        val yawDeg = if (hudFollowInitialized) {
            hudFollowYawDeg
        } else {
            val frame = resolveFixedMouthFrame()
            val flatLen = sqrt(frame.forward.x * frame.forward.x + frame.forward.z * frame.forward.z).coerceAtLeast(1e-3f)
            (atan2((-frame.forward.x / flatLen).toDouble(), (-frame.forward.z / flatLen).toDouble()) * 180.0 / PI).toFloat()
        }
        val yawRad = Math.toRadians(yawDeg.toDouble())
        val fx = (-sin(yawRad)).toFloat()
        val fz = (-cos(yawRad)).toFloat()
        val pos = Vector3(
            x = headPos.x + fx * 0.45f,
            y = headPos.y - 0.36f,
            z = headPos.z + fz * 0.45f,
        )
        return pos to EulerAngles(-28f, yawDeg, 0f)
    }

    fun getAgentWristHudPose(): Triple<Vector3, EulerAngles, Float> {
        return Triple(wristHudPos, EulerAngles(0f, wristHudYawDeg, 0f), wristHudScale)
    }

    fun getSpatialHudPose(): Pair<Vector3, EulerAngles> {
        if (hudFollowInitialized) {
            return hudFollowPos to EulerAngles(SpatialGameDockPose.PITCH_DEG, hudFollowYawDeg, 0f)
        }
        val frame = resolveFixedMouthFrame()
        return SpatialGameDockPose.compute(
            headPos = frame.headPos,
            rawForwardX = frame.forward.x,
            rawForwardZ = frame.forward.z,
            fallbackYawDeg = hudFollowYawDeg,
        )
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
        )
        hudFollowHeadY = localHead.y
        hudFollowPos = pos
        hudFollowYawDeg = rot.yaw
        hudFollowInitialized = true
        onHudPoseUpdated?.invoke(pos, rot)
    }

    private fun ensureRapidRainbowPool(): List<RapidColorPair> {
        if (rapidRainbowPool.isNotEmpty() && rapidRainbowPool.all { it.capMat.valid && it.sideMat.valid }) {
            return rapidRainbowPool
        }
        for (pair in rapidRainbowPool) {
            runCatching { if (pair.capMat.valid) pair.capMat.close() }
            runCatching { if (pair.sideMat.valid) pair.sideMat.close() }
        }
        rapidRainbowPool.clear()

        for ((r, g, b) in RAINBOW_RGB_PALETTE) {
            val baseColor = Color4(r, g, b, 1f)
            val sideColor = Color4(r * 0.42f, g * 0.42f, b * 0.42f, 1f)
            val capMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(baseColor)
                setEmissiveColor(Color4(r * 0.24f, g * 0.24f, b * 0.24f, 1f))
                setMetallic(0.08f)
                setRoughness(0.50f)
            }.also { it.toGlobal() }
            val sideMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(sideColor)
                setEmissiveColor(Color4(r * 0.06f, g * 0.06f, b * 0.06f, 1f))
                setMetallic(0.12f)
                setRoughness(0.56f)
            }.also { it.toGlobal() }
            rapidRainbowPool.add(RapidColorPair(baseColor, capMat, sideMat))
        }
        return rapidRainbowPool
    }

    @MainThread
    private fun prewarmRapidLetterMeshesAsync(fontStyle: ShadowingFontStyle) {
        if (disposed || !active) return
        val effectiveStyle = ShadowingFontStyle.SANS_BOLD
        if (rapidMeshFontStyle == effectiveStyle &&
            rapidLetterMeshes.size == 52 &&
            rapidLetterMeshes.values.all { it.mesh.valid && (it.sideMesh == null || it.sideMesh?.valid == true) }
        ) {
            return
        }
        rapidPrewarmJob?.cancel()
        if (rapidMeshFontStyle != effectiveStyle) {
            rapidLetterMeshes.clear()
            rapidMeshFontStyle = effectiveStyle
        }
        val typeface = resolveShadowingTypeface(effectiveStyle)
        rapidPrewarmJob = scope.launch(Dispatchers.Main.immediate) {
            val letters = ('a'..'z').map { it.toString() } + ('A'..'Z').map { it.toString() }
            val preparedList = withContext(Dispatchers.Default) {
                letters.map { ch ->
                    ch to textFactory.prepareWordGeometry(
                        text = ch,
                        style = RAPID_LETTER_GEOM_STYLE,
                        typeface = typeface,
                    )
                }
            }
            for ((index, pair) in preparedList.withIndex()) {
                if (!isActive || disposed || !active) break
                val (ch, prepared) = pair
                val built = if (prepared != null) {
                    textFactory.uploadPreparedMesh(prepared)
                } else {
                    textFactory.getOrCreateWordMesh(ch, RAPID_LETTER_GEOM_STYLE, typeface)
                }
                if (built != null) {
                    rapidLetterMeshes[ch] = built
                }
                if ((index + 1) % 8 == 0) {
                    delay(4L)
                }
            }
        }
    }

    @MainThread
    private fun fireSingleRapidColorLetter(
        rms: Float,
        overrideNormLoudness: Float? = null,
    ) {
        if (disposed || !active || !rootEntity.valid) return

        var idx = Random.nextInt(ALPHABET_LETTERS.size)
        if (idx == lastRandomLetterIdx) {
            idx = (idx + 1 + Random.nextInt(ALPHABET_LETTERS.size - 1)) % ALPHABET_LETTERS.size
        }
        lastRandomLetterIdx = idx
        val requestedLetter = ALPHABET_LETTERS[idx]

        val normLoudness = (overrideNormLoudness ?: VoiceLoudnessMapper.rmsToNormalized(rms)).coerceIn(0f, 1f)
        val frame = resolveFixedMouthFrame()
        val spreadRight = Random.nextFloat() * 0.06f - 0.03f
        val spreadUp = Random.nextFloat() * 0.06f - 0.03f
        val speedForward = 2.65f + 1.55f * normLoudness
        val vx = frame.forward.x * speedForward + frame.right.x * spreadRight + frame.up.x * spreadUp
        val vy = frame.forward.y * speedForward + frame.right.y * spreadRight + frame.up.y * spreadUp
        val vz = frame.forward.z * speedForward + frame.right.z * spreadRight + frame.up.z * spreadUp
        val targetScale = (0.78f + 0.92f * normLoudness).coerceIn(
            VoiceLoudnessMapper.MIN_SCALE,
            VoiceLoudnessMapper.MAX_SCALE,
        )

        val spawnedLetter = spawnRapidColorLetterAt(
            requestedLetter = requestedLetter,
            startPos = frame.nozzlePos,
            velocity = Vector3(vx, vy, vz),
            headPos = frame.headPos,
            targetScale = targetScale,
            allowCachedFallback = true,
        ) ?: return

        val nowMs = System.currentTimeMillis()
        if (nowMs - lastRapidHudUpdateMs >= RAPID_HUD_UPDATE_MS) {
            lastRapidHudUpdateMs = nowMs
            store.updateVoiceCannonRapidShotTelemetry(
                launchedCount = launchedBodies.size,
                letter = spawnedLetter,
                scale = targetScale,
            )
        }
    }

    @MainThread
    private fun shatterWordIntoLetters(
        parent: LaunchedWordBody,
        headPos: Vector3,
    ) {
        if (disposed || !active || !rootEntity.valid) return
        val origin = Vector3(parent.x, parent.y, parent.z)
        spawnShockwaveRing(
            position = origin,
            normal = Vector3(0f, 0f, 1f),
            accentCyan = true,
            scaleMult = 1.35f,
        )
        if (latestState.settings.enableSpatialChimes) {
            store.audioEngine.playZeroGBounceChime(intensity = 0.92f)
        }

        val letters = parent.shatterLetters
        val count = letters.length.coerceAtLeast(1)
        val shardScale = (parent.targetScale * 0.85f).coerceIn(0.68f, 1.55f)
        for (i in letters.indices) {
            val ch = letters[i].toString()
            val angleRad = (2.0 * PI * i / count) + (Random.nextFloat() - 0.5f) * 0.35
            val radialSpeed = 1.65f + Random.nextFloat() * 0.95f
            val vx = cos(angleRad).toFloat() * radialSpeed + parent.vx * 0.25f
            val vy = (0.45f + (Random.nextFloat() - 0.35f) * 1.15f) + parent.vy * 0.25f
            val vz = sin(angleRad).toFloat() * radialSpeed + parent.vz * 0.25f
            val offsetX = origin.x + cos(angleRad).toFloat() * 0.05f
            val offsetZ = origin.z + sin(angleRad).toFloat() * 0.05f
            spawnRapidColorLetterAt(
                requestedLetter = ch,
                startPos = Vector3(offsetX, origin.y, offsetZ),
                velocity = Vector3(vx, vy, vz),
                headPos = headPos,
                targetScale = shardScale,
                allowCachedFallback = false,
            )
        }
        store.updateVoiceCannonHud(
            launchedCount = launchedBodies.size,
            status = "🎆 「${parent.displayText}」炸裂成 $count 个彩色字母 · 握拳吸拢 · 伸食指指向射出！",
        )
    }

    @MainThread
    private fun spawnRapidColorLetterAt(
        requestedLetter: String,
        startPos: Vector3,
        velocity: Vector3,
        headPos: Vector3,
        targetScale: Float,
        allowCachedFallback: Boolean,
        isAgentBullet: Boolean = false,
        agentDamage: Int = 1,
    ): String? {
        if (disposed || !active || !rootEntity.valid) return null

        while (launchedBodies.size >= MAX_LAUNCHED_RAPID_LETTERS) {
            removeOldestBody()
        }

        val fontStyle = ShadowingFontStyle.SANS_BOLD
        if (rapidMeshFontStyle != fontStyle) {
            rapidLetterMeshes.clear()
            rapidMeshFontStyle = fontStyle
        }

        var letter = requestedLetter
        var built = rapidLetterMeshes[letter]?.takeIf {
            it.mesh.valid && (it.sideMesh == null || it.sideMesh?.valid == true)
        }
        if (built == null && allowCachedFallback && rapidLetterMeshes.isNotEmpty()) {
            val wantUpper = letter.firstOrNull()?.isUpperCase() == true
            val cachedKeys = rapidLetterMeshes.keys.filter { k ->
                k.firstOrNull()?.isUpperCase() == wantUpper
            }
            if (cachedKeys.isNotEmpty()) {
                val pickKey = cachedKeys[Random.nextInt(cachedKeys.size)]
                val candidate = rapidLetterMeshes[pickKey]?.takeIf {
                    it.mesh.valid && (it.sideMesh == null || it.sideMesh?.valid == true)
                }
                if (candidate != null) {
                    letter = pickKey
                    built = candidate
                }
            }
        }
        if (built == null) {
            built = textFactory.getOrCreateWordMesh(
                text = letter,
                style = RAPID_LETTER_GEOM_STYLE,
                typeface = resolveShadowingTypeface(fontStyle),
            )?.also {
                rapidLetterMeshes[letter] = it
            } ?: return null
        }

        val pool = ensureRapidRainbowPool()
        rapidColorCursor = (rapidColorCursor + 1 + Random.nextInt(3)) % pool.size
        val colorPair = pool[rapidColorCursor]

        val collider = sharedRapidLetterCollider?.takeIf { it.valid } ?: ShapeResource.createBox(
            Vector3(0.18f, 0.20f, 0.08f),
        ).apply {
            toGlobal()
            sharedRapidLetterCollider = this
        }
        val physMat = sharedRapidPhysicsMat?.takeIf { it.valid } ?: PhysicsMaterialResource().apply {
            toGlobal()
            sharedRapidPhysicsMat = this
        }

        val group = Entity().apply {
            setName("voice_cannon_rapid_${letter}_${System.nanoTime()}")
        }
        val capEntity = ModelEntity(built.mesh, colorPair.capMat).apply {
            setName("voice_cannon_rapid_cap_${letter}_${System.nanoTime()}")
            components.set(CollisionComponent(listOf(collider), physMat))
            components.set(InteractableComponent())
        }
        group.addChild(capEntity)
        val sideMesh = built.sideMesh
        if (sideMesh != null && sideMesh.valid) {
            val sideEntity = ModelEntity(sideMesh, colorPair.sideMat).apply {
                setName("voice_cannon_rapid_side_${letter}_${System.nanoTime()}")
            }
            group.addChild(sideEntity)
        }

        val yaw = (atan2((headPos.x - startPos.x).toDouble(), (headPos.z - startPos.z).toDouble()) * 180.0 / PI).toFloat()
        val spinSignP = if (Random.nextBoolean()) 1f else -1f
        val spinSignY = if (Random.nextBoolean()) 1f else -1f
        val spinSignR = if (Random.nextBoolean()) 1f else -1f

        val body = LaunchedWordBody(
            displayText = letter,
            matchedWord = null,
            entity = group,
            ownedResources = ArrayList(0),
            halfW = (built.widthMeters * 0.5f).coerceIn(0.04f, 0.16f),
            halfH = (built.heightMeters * 0.5f).coerceIn(0.04f, 0.16f),
            halfD = (built.depthMeters * 0.5f).coerceIn(0.018f, 0.055f),
            x = startPos.x,
            y = startPos.y,
            z = startPos.z,
            vx = velocity.x,
            vy = velocity.y,
            vz = velocity.z,
            ageSec = 0f,
            growDurationSec = RAPID_GROW_DURATION_SEC,
            startScale = RAPID_LAUNCH_START_SCALE,
            targetScale = targetScale,
            currentScale = RAPID_LAUNCH_START_SCALE,
            pitchDeg = (Random.nextFloat() * 14f - 7f),
            yawDeg = yaw,
            rollDeg = (Random.nextFloat() * 18f - 9f),
            angVelPitch = spinSignP * (40f + Random.nextFloat() * 95f),
            angVelYaw = spinSignY * (45f + Random.nextFloat() * 90f),
            angVelRoll = spinSignR * (40f + Random.nextFloat() * 95f),
            bobPhase = launchedBodies.size * 0.72f,
            isRapidLetter = true,
            isAgentBullet = isAgentBullet,
            agentDamage = agentDamage,
        )

        rootEntity.addChild(group)
        applyBodyTransform(body)
        launchedBodies.add(body)
        registerEntityHierarchy(group, body)
        return letter
    }

    private fun updateTrackedSwatters(dt: Float) {
        if (!handStarted) {
            handTrackingRetryAccumSec += dt
            if (handTrackingRetryAccumSec >= 0.60f) {
                handTrackingRetryAccumSec = 0f
                startTrackingProvidersSafely()
            }
        }
        val hands = runCatching {
            if (handStarted) handProvider?.latestData else null
        }.getOrNull()
        if (handStarted) {
            if (hands?.left == null && hands?.right == null) {
                handNoDataAccumSec += dt
                if (handNoDataAccumSec >= 2.2f) {
                    handNoDataAccumSec = 0f
                    handStarted = false
                    runCatching { handProvider?.stop() }
                    handProvider = null
                    startTrackingProvidersSafely()
                }
            } else {
                handNoDataAccumSec = 0f
            }
        }
        val ctrls = runCatching {
            if (controllerStarted) controllerProvider?.latestData else null
        }.getOrNull()

        val leftHand = hands?.left
        val rightHand = hands?.right
        leftHandSample = extractHandJointSample(leftHand)
        rightHandSample = extractHandJointSample(rightHand)
        updateAgentWristHudPose()
        updateSwatterPose(
            swatters[0],
            leftHand?.joint(HandJoint.Index.PALM)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[1],
            leftHand?.joint(HandJoint.Index.THUMB_TIP)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[2],
            leftHand?.joint(HandJoint.Index.INDEX_TIP)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[3],
            leftHand?.joint(HandJoint.Index.MIDDLE_TIP)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[4],
            leftHand?.joint(HandJoint.Index.RING_TIP)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[5],
            rightHand?.joint(HandJoint.Index.PALM)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[6],
            rightHand?.joint(HandJoint.Index.THUMB_TIP)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[7],
            rightHand?.joint(HandJoint.Index.INDEX_TIP)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[8],
            rightHand?.joint(HandJoint.Index.MIDDLE_TIP)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[9],
            rightHand?.joint(HandJoint.Index.RING_TIP)?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[10],
            ctrls?.left?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
        updateSwatterPose(
            swatters[11],
            ctrls?.right?.position?.takeIf { isValidTrackingPos(it) }?.let { worldToRootLocal(it) },
            dt,
        )
    }

    private fun updateAgentWristHudPose() {
        if (disposed || !active || latestState.magicPlayKind != MagicPlayKind.AGENT) return
        val frame = resolveFixedMouthFrame()
        val head = frame.headPos
        val flatLen = sqrt(frame.forward.x * frame.forward.x + frame.forward.z * frame.forward.z).coerceAtLeast(1e-3f)
        val fx = frame.forward.x / flatLen
        val fz = frame.forward.z / flatLen
        val rx = -fz
        val rz = fx

        val palm = leftHandSample?.palm
        val targetPos: Vector3
        val targetScale: Float
        if (palm != null && palm.x.isFinite() && palm.y.isFinite() && palm.z.isFinite()) {
            // Shifted further outer-left (-27cm) so it never overlaps the left-hand weapon/ammo UI
            targetPos = Vector3(
                x = palm.x - rx * 0.27f + fx * 0.03f,
                y = (palm.y + 0.055f).coerceIn(0.65f, 2.15f),
                z = palm.z - rz * 0.27f + fz * 0.03f,
            )
            targetScale = 0.56f
        } else {
            // Smooth left-front fallback when the left hand is temporarily lowered out of camera FOV
            targetPos = Vector3(
                x = head.x + fx * 0.72f - rx * 0.36f,
                y = (head.y - 0.14f).coerceIn(0.85f, 1.90f),
                z = head.z + fz * 0.72f - rz * 0.36f,
            )
            targetScale = 0.64f
        }
        val dx = head.x - targetPos.x
        val dz = head.z - targetPos.z
        val targetYaw = (atan2(dx.toDouble(), dz.toDouble()) * 180.0 / PI).toFloat()

        if (!wristHudInitialized) {
            wristHudPos = targetPos
            wristHudYawDeg = targetYaw
            wristHudScale = targetScale
            wristHudInitialized = true
        } else {
            val alpha = 0.24f
            wristHudPos = Vector3(
                x = wristHudPos.x + (targetPos.x - wristHudPos.x) * alpha,
                y = wristHudPos.y + (targetPos.y - wristHudPos.y) * alpha,
                z = wristHudPos.z + (targetPos.z - wristHudPos.z) * alpha,
            )
            var dYaw = (targetYaw - wristHudYawDeg) % 360f
            if (dYaw > 180f) dYaw -= 360f
            if (dYaw < -180f) dYaw += 360f
            wristHudYawDeg += dYaw * alpha
            wristHudScale += (targetScale - wristHudScale) * alpha
        }
        onAgentWristHudPoseUpdated?.invoke(wristHudPos, EulerAngles(0f, wristHudYawDeg, 0f), wristHudScale)
    }

    private fun updateSwatterPose(swatter: TrackedSwatter, newPos: Vector3?, dt: Float) {
        if (newPos == null || !newPos.x.isFinite() || !newPos.y.isFinite() || !newPos.z.isFinite()) {
            swatter.lastPos = null
            swatter.smoothVel = Vector3.ZERO
            swatter.validFrames = 0
            return
        }
        val prev = swatter.lastPos
        if (prev == null) {
            swatter.lastPos = newPos
            swatter.smoothVel = Vector3.ZERO
            swatter.validFrames = 1
            return
        }
        val dx = newPos.x - prev.x
        val dy = newPos.y - prev.y
        val dz = newPos.z - prev.z
        val stepDistSq = dx * dx + dy * dy + dz * dz
        if (stepDistSq > 0.35f * 0.35f) {
            swatter.lastPos = newPos
            swatter.smoothVel = Vector3.ZERO
            swatter.validFrames = 1
            return
        }
        val instVx = dx / dt
        val instVy = dy / dt
        val instVz = dz / dt
        swatter.smoothVel = Vector3(
            x = swatter.smoothVel.x * 0.50f + instVx * 0.50f,
            y = swatter.smoothVel.y * 0.50f + instVy * 0.50f,
            z = swatter.smoothVel.z * 0.50f + instVz * 0.50f,
        )
        swatter.lastPos = newPos
        swatter.validFrames = (swatter.validFrames + 1).coerceAtMost(100)
    }

    private fun stepWordBodies(dt: Float, elapsedSec: Float) {
        val nowMs = System.currentTimeMillis()
        val fastAirDrag = exp(-1.55f * dt)
        val rapidAirDrag = exp(-0.72f * dt)
        val driftAirDrag = exp(-0.22f * dt)
        val bounds = roomBounds
        val headPos = resolveHeadCenter()

        val minX = headPos.x - bounds.halfSpanXZ
        val maxX = headPos.x + bounds.halfSpanXZ
        val minY = bounds.minY
        val maxY = bounds.maxY
        val minZ = headPos.z - bounds.halfSpanXZ
        val maxZ = headPos.z + bounds.halfSpanXZ

        // Hand Gravity Field (Zero-G physics):
        // Right-hand fist gathers all floating 3D words/letters with smooth zero-G swirl;
        // releasing/opening the fist volleys them straight along the palm's direction!
        var gatherCenter: Vector3? = null
        var blastCenter: Vector3? = null
        var pointFireDir: Vector3? = null
        var pointFireOrigin: Vector3? = null
        var pointFirePerpA = Vector3.RIGHT
        var pointFirePerpB = Vector3.UP
        if (!agentPaused && !agentGameOver && !agentIsCountingDown) {
            if (!handGravityGathering) {
                val rSample = rightHandSample
                val rCls = rSample?.let { HandGravityGestureMath.classify(it, isGathering = false) }
                val pickedSide: Int
                val pickedPalm: Vector3?
                if (rCls?.action == HandGravityGestureMath.HandPoseAction.FIST) {
                    pickedSide = 1
                    pickedPalm = Vector3(rSample.palm.x, rSample.palm.y, rSample.palm.z)
                } else {
                    pickedSide = 0
                    pickedPalm = null
                }
                if (pickedSide != 0 && pickedPalm != null) {
                    fistHoldFrames++
                    if (fistHoldFrames >= 2) {
                        handGravityGathering = true
                        activeGravityHandSide = pickedSide
                        pointHoldFrames = 0
                        openHoldFrames = 0
                        lastGravityHandSeenMs = nowMs
                        lastValidGravityPalmPos = pickedPalm
                        gatherCenter = pickedPalm
                        lastGatherPulseMs = nowMs
                        spawnShockwaveRing(
                            position = pickedPalm,
                            normal = Vector3(0f, 0f, 1f),
                            accentCyan = false,
                            scaleMult = 0.72f,
                        )
                    }
                } else {
                    fistHoldFrames = 0
                }
            } else {
                val activeSample = if (activeGravityHandSide == 2) leftHandSample else rightHandSample
                if (activeSample != null) {
                    val activePalm = Vector3(activeSample.palm.x, activeSample.palm.y, activeSample.palm.z)
                    lastGravityHandSeenMs = nowMs
                    lastValidGravityPalmPos = activePalm
                    val res = HandGravityGestureMath.classify(activeSample, isGathering = true)
                    when (res.action) {
                        HandGravityGestureMath.HandPoseAction.POINT_FIRE -> {
                            pointHoldFrames++
                            openHoldFrames = 0
                            val pDir = res.pointDir
                            if (pointHoldFrames >= 2 && pDir != null && nowMs - lastBlastMs > 420L) {
                                handGravityGathering = false
                                activeGravityHandSide = 0
                                fistHoldFrames = 0
                                pointHoldFrames = 0
                                openHoldFrames = 0
                                lastBlastMs = nowMs

                                val dirVec = normalizeVector(Vector3(pDir.x, pDir.y, pDir.z))
                                pointFireDir = dirVec
                                pointFireOrigin = activePalm
                                val refUp = if (abs(dirVec.y) < 0.85f) Vector3.UP else Vector3.RIGHT
                                pointFirePerpA = normalizeVector(
                                    Vector3(
                                        dirVec.y * refUp.z - dirVec.z * refUp.y,
                                        dirVec.z * refUp.x - dirVec.x * refUp.z,
                                        dirVec.x * refUp.y - dirVec.y * refUp.x,
                                    ),
                                )
                                pointFirePerpB = normalizeVector(
                                    Vector3(
                                        pointFirePerpA.y * dirVec.z - pointFirePerpA.z * dirVec.y,
                                        pointFirePerpA.z * dirVec.x - pointFirePerpA.x * dirVec.z,
                                        pointFirePerpA.x * dirVec.y - pointFirePerpA.y * dirVec.x,
                                    ),
                                )
                                val originVec = res.pointOrigin?.let { Vector3(it.x, it.y, it.z) } ?: activePalm
                                spawnShockwaveRing(
                                    position = originVec,
                                    normal = dirVec,
                                    accentCyan = true,
                                    scaleMult = 1.35f,
                                )
                                if (latestState.settings.enableSpatialChimes) {
                                    store.audioEngine.playDefenseLaunch(true)
                                }
                                store.updateVoiceCannonHud(
                                    status = "👉 食指指向齐射！3D 单词与字母朝手指方向高速射出",
                                )
                            } else {
                                gatherCenter = activePalm
                            }
                        }
                        HandGravityGestureMath.HandPoseAction.OPEN_BLAST -> {
                            openHoldFrames++
                            pointHoldFrames = 0
                            if (openHoldFrames >= 2) {
                                handGravityGathering = false
                                activeGravityHandSide = 0
                                fistHoldFrames = 0
                                pointHoldFrames = 0
                                openHoldFrames = 0
                                if (nowMs - lastBlastMs > 380L) {
                                    lastBlastMs = nowMs
                                    // Volley all gathered zero-G 3D letters/words strictly along the palm's facing normal!
                                    val dirVec = resolvePalmNormalDir(activeSample, resolveFixedMouthFrame().forward)
                                    pointFireDir = dirVec
                                    pointFireOrigin = activePalm
                                    val refUp = if (abs(dirVec.y) < 0.85f) Vector3.UP else Vector3.RIGHT
                                    pointFirePerpA = normalizeVector(
                                        Vector3(
                                            dirVec.y * refUp.z - dirVec.z * refUp.y,
                                            dirVec.z * refUp.x - dirVec.x * refUp.z,
                                            dirVec.x * refUp.y - dirVec.y * refUp.x,
                                        ),
                                    )
                                    pointFirePerpB = normalizeVector(
                                        Vector3(
                                            pointFirePerpA.y * dirVec.z - pointFirePerpA.z * dirVec.y,
                                            pointFirePerpA.z * dirVec.x - pointFirePerpA.x * dirVec.z,
                                            pointFirePerpA.x * dirVec.y - pointFirePerpA.y * dirVec.x,
                                        ),
                                    )
                                    spawnShockwaveRing(
                                        position = activePalm,
                                        normal = dirVec,
                                        accentCyan = true,
                                        scaleMult = 1.45f,
                                    )
                                    if (latestState.settings.enableSpatialChimes) {
                                        store.audioEngine.playDefenseLaunch(true)
                                    }
                                }
                            } else {
                                gatherCenter = activePalm
                            }
                        }
                        HandGravityGestureMath.HandPoseAction.FIST,
                        HandGravityGestureMath.HandPoseAction.NONE -> {
                            pointHoldFrames = 0
                            openHoldFrames = 0
                            gatherCenter = activePalm
                            if (nowMs - lastGatherPulseMs >= 650L) {
                                lastGatherPulseMs = nowMs
                                spawnShockwaveRing(
                                    position = activePalm,
                                    normal = Vector3(0f, 0f, 1f),
                                    accentCyan = false,
                                    scaleMult = 0.65f,
                                )
                            }
                        }
                    }
                } else if (nowMs - lastGravityHandSeenMs <= 250L) {
                    gatherCenter = lastValidGravityPalmPos
                } else {
                    handGravityGathering = false
                    activeGravityHandSide = 0
                    fistHoldFrames = 0
                    pointHoldFrames = 0
                    openHoldFrames = 0
                    lastValidGravityPalmPos = null
                }
            }
        } else {
            handGravityGathering = false
            activeGravityHandSide = 0
            fistHoldFrames = 0
            pointHoldFrames = 0
            openHoldFrames = 0
            lastValidGravityPalmPos = null
        }

        var pendingShatters: ArrayList<LaunchedWordBody>? = null
        for (body in launchedBodies) {
            if (!body.alive) continue
            body.ageSec += dt
            if (body.shatterAfterSec > 0f && body.ageSec >= body.shatterAfterSec && body !== draggedBody) {
                body.alive = false
                if (pendingShatters == null) pendingShatters = ArrayList(2)
                pendingShatters.add(body)
                continue
            }
            body.bobPhase += dt * 1.1f
            if (body.tapPulseSec > 0f) {
                body.tapPulseSec = (body.tapPulseSec - dt).coerceAtLeast(0f)
            }

            val baseScale = if (body.ageSec < body.growDurationSec) {
                val u = (body.ageSec / body.growDurationSec).coerceIn(0f, 1f)
                val inv = 1f - u
                val easeOut = 1f - inv * inv * inv
                val overshoot = 1f + 0.09f * sin(PI * u).toFloat()
                (body.startScale + (body.targetScale - body.startScale) * easeOut) * overshoot
            } else {
                body.targetScale
            }
            val tapBoost = if (body.tapPulseSec > 0f) {
                1f + 0.18f * sin(PI * (body.tapPulseSec / 0.28f)).toFloat()
            } else {
                1f
            }
            body.currentScale = baseScale * tapBoost

            if (body === draggedBody) {
                applyBodyTransform(body)
                continue
            }

            if (body.isAgentBullet && agentPaused) {
                applyBodyTransform(body)
                continue
            }
            if ((body.isGravityBlasted || body.isAgentCardCannon) && body.ageSec >= 3.0f) {
                body.alive = false
                continue
            }
            if (body.isAgentBullet && body.ageSec >= AGENT_FLOATING_AMMO_TTL_SEC && !handGravityGathering) {
                body.alive = false
                continue
            }

            val speed = sqrt(body.vx * body.vx + body.vy * body.vy + body.vz * body.vz)
            val drag = when {
                body.isAgentCardCannon -> 0.996f
                body.isRapidLetter -> if (speed > RAPID_CRUISE_SPEED_MPS) rapidAirDrag else driftAirDrag
                else -> if (speed > ZERO_G_CRUISE_SPEED_MPS) fastAirDrag else driftAirDrag
            }
            body.vx *= drag
            body.vy *= drag
            body.vz *= drag

            body.vx += 0.020f * cos(elapsedSec * 0.48f + body.bobPhase) * dt
            body.vy += 0.022f * sin(elapsedSec * 0.61f + body.bobPhase * 1.3f) * dt
            body.vz += 0.016f * sin(elapsedSec * 0.39f + body.bobPhase * 0.7f) * dt
            if (latestState.voiceCannonBuoyancyEnabled) {
                body.vy = (body.vy + 0.42f * dt).coerceAtMost(1.35f)
            }

            if (pointFireDir != null && !body.isGravityBlasted && !body.isAgentCardCannon) {
                val origin = pointFireOrigin
                val nearHand = if (origin != null) {
                    val ddx = body.x - origin.x
                    val ddy = body.y - origin.y
                    val ddz = body.z - origin.z
                    (ddx * ddx + ddy * ddy + ddz * ddz) <= 0.55f * 0.55f
                } else {
                    true
                }
                if (nearHand) {
                    val jitterA = (Random.nextFloat() - 0.5f) * 0.24f
                    val jitterB = (Random.nextFloat() - 0.5f) * 0.24f
                    val shotDir = normalizeVector(
                        Vector3(
                            x = pointFireDir.x + pointFirePerpA.x * jitterA + pointFirePerpB.x * jitterB,
                            y = pointFireDir.y + pointFirePerpA.y * jitterA + pointFirePerpB.y * jitterB,
                            z = pointFireDir.z + pointFirePerpA.z * jitterA + pointFirePerpB.z * jitterB,
                        ),
                    )
                    val fireSpeed = 4.6f + Random.nextFloat() * 1.6f
                    body.vx = shotDir.x * fireSpeed
                    body.vy = shotDir.y * fireSpeed
                    body.vz = shotDir.z * fireSpeed
                    body.isGravityBlasted = true
                    body.isAgentFloatingIdle = false
                    body.ageSec = 0f
                    body.angVelPitch = (Random.nextFloat() - 0.5f) * 220f
                    body.angVelYaw = (Random.nextFloat() - 0.5f) * 260f
                    body.angVelRoll = (Random.nextFloat() - 0.5f) * 200f
                    body.tapPulseSec = 0.28f
                }
            } else if (gatherCenter != null && !body.isGravityBlasted && !body.isAgentCardCannon) {
                val rx = gatherCenter.x - body.x
                val ry = gatherCenter.y - body.y
                val rz = gatherCenter.z - body.z
                val rDist = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(0.05f)
                // 2x faster zero-G gravity pull acceleration toward the fist
                val pullAccel = if (rDist > 0.16f) 13.5f else 4.8f
                body.vx = body.vx * 0.90f + (rx / rDist) * pullAccel * dt + (-rz / rDist) * 2.8f * dt
                body.vy = body.vy * 0.90f + (ry / rDist) * pullAccel * dt
                body.vz = body.vz * 0.90f + (rz / rDist) * pullAccel * dt + (rx / rDist) * 2.8f * dt
                body.angVelYaw = (body.angVelYaw + 180f * dt).coerceIn(-260f, 260f)
            } else if (blastCenter != null && !body.isAgentCardCannon) {
                val bx = body.x - blastCenter.x
                val by = body.y - blastCenter.y
                val bz = body.z - blastCenter.z
                val bDistSq = bx * bx + by * by + bz * bz
                val bDir = if (bDistSq > 1e-5f) {
                    normalizeVector(Vector3(bx, by, bz))
                } else {
                    normalizeVector(Vector3(Random.nextFloat() - 0.5f, Random.nextFloat() - 0.3f, Random.nextFloat() - 0.5f))
                }
                val blastSpeed = 2.45f + Random.nextFloat() * 1.15f
                body.vx = bDir.x * blastSpeed
                body.vy = bDir.y * blastSpeed
                body.vz = bDir.z * blastSpeed
                body.angVelPitch = (Random.nextFloat() - 0.5f) * 260f
                body.angVelYaw = (Random.nextFloat() - 0.5f) * 320f
                body.tapPulseSec = 0.28f
            }

            body.x += body.vx * dt
            body.y += body.vy * dt
            body.z += body.vz * dt

            if (gatherCenter == null && blastCenter == null && pointFireDir == null) {
                applySwatterCollisions(body, nowMs)
            }

            if (body.ageSec > 0.35f) {
                enforceHeadSafeZone(body, headPos)
            }

            val padX = body.halfW * body.currentScale
            val padY = body.halfH * body.currentScale
            val padZ = body.halfD * body.currentScale

            var bounced = false
            var impactSpeed = 0f
            var bounceNormal = Vector3.FORWARD
            var contactPos = Vector3(body.x, body.y, body.z)

            val bounceRestitutionX = if (body.isRapidLetter) 0.84f else 0.76f
            val bounceRestitutionYZ = if (body.isRapidLetter) 0.84f else 0.74f

            val isAgentMode = latestState.magicPlayKind == MagicPlayKind.AGENT
            if (!isAgentMode) {
                val roomCollider = activeRoomCollider
                if (roomCollider != null) {
                    val bodyRadius = maxOf(padX, maxOf(padY, padZ)).coerceIn(0.055f, 0.24f)
                    val hit = roomCollider.resolveBounce(
                        pos = AimVec3(body.x, body.y, body.z),
                        vel = AimVec3(body.vx, body.vy, body.vz),
                        radius = bodyRadius,
                        restitution = bounceRestitutionYZ,
                    )
                    if (hit != null) {
                        body.x = hit.newPos.x
                        body.y = hit.newPos.y
                        body.z = hit.newPos.z
                        body.vx = hit.newVel.x
                        body.vy = hit.newVel.y
                        body.vz = hit.newVel.z
                        body.angVelPitch += (body.vz * hit.normal.y - body.vy * hit.normal.z) * 22f
                        body.angVelYaw += (body.vx * hit.normal.z - body.vz * hit.normal.x) * 24f
                        body.angVelRoll += (body.vy * hit.normal.x - body.vx * hit.normal.y) * 20f
                        bounced = true
                        impactSpeed = maxOf(impactSpeed, hit.impactSpeed)
                        bounceNormal = Vector3(hit.normal.x, hit.normal.y, hit.normal.z)
                        contactPos = Vector3(hit.contactPos.x, hit.contactPos.y, hit.contactPos.z)
                    }
                }

                if (body.x - padX < minX) {
                    body.x = minX + padX
                    impactSpeed = maxOf(impactSpeed, abs(body.vx))
                    body.vx = abs(body.vx) * bounceRestitutionX
                    body.angVelYaw += body.vz * 18f
                    bounced = true
                    bounceNormal = Vector3.RIGHT
                    contactPos = Vector3(minX, body.y, body.z)
                } else if (body.x + padX > maxX) {
                    body.x = maxX - padX
                    impactSpeed = maxOf(impactSpeed, abs(body.vx))
                    body.vx = -abs(body.vx) * bounceRestitutionX
                    body.angVelYaw -= body.vz * 18f
                    bounced = true
                    bounceNormal = Vector3.LEFT
                    contactPos = Vector3(maxX, body.y, body.z)
                }
            }

            if (body.y - padY < minY) {
                body.y = minY + padY
                impactSpeed = maxOf(impactSpeed, abs(body.vy))
                body.vy = abs(body.vy) * bounceRestitutionYZ
                body.angVelPitch += body.vz * 15f
                bounced = true
                bounceNormal = Vector3.UP
                contactPos = Vector3(body.x, minY, body.z)
            }

            if (!isAgentMode) {
                if (body.z - padZ < minZ) {
                    body.z = minZ + padZ
                    impactSpeed = maxOf(impactSpeed, abs(body.vz))
                    body.vz = abs(body.vz) * bounceRestitutionYZ
                    body.angVelRoll += body.vx * 16f
                    bounced = true
                    bounceNormal = Vector3.FORWARD
                    contactPos = Vector3(body.x, body.y, minZ)
                } else if (body.z + padZ > maxZ) {
                    body.z = maxZ - padZ
                    impactSpeed = maxOf(impactSpeed, abs(body.vz))
                    body.vz = -abs(body.vz) * bounceRestitutionYZ
                    body.angVelRoll -= body.vx * 16f
                    bounced = true
                    bounceNormal = Vector3.BACK
                    contactPos = Vector3(body.x, body.y, maxZ)
                }
            }

            if (bounced && impactSpeed > 0.24f && nowMs - body.lastBounceMs >= BODY_BOUNCE_COOLDOWN_MS) {
                body.lastBounceMs = nowMs
                spawnShockwaveRing(
                    position = contactPos,
                    normal = bounceNormal,
                    accentCyan = true,
                    scaleMult = 0.65f + 0.35f * (impactSpeed / 2.0f).coerceIn(0f, 1f),
                )
                if (latestState.magicPlayKind != MagicPlayKind.AGENT &&
                    latestState.settings.enableSpatialChimes &&
                    nowMs - lastGlobalChimeMs >= GLOBAL_CHIME_COOLDOWN_MS
                ) {
                    lastGlobalChimeMs = nowMs
                    store.audioEngine.playZeroGBounceChime(
                        intensity = (impactSpeed / 2.2f).coerceIn(0.30f, 0.95f),
                        entity = body.entity,
                    )
                }
            }

            val angDragPitchRoll = exp(-0.92f * dt)
            val angDragYaw = exp(-1.12f * dt)
            body.angVelPitch *= angDragPitchRoll
            body.angVelRoll *= angDragPitchRoll
            body.angVelYaw *= angDragYaw

            body.pitchDeg = normalizeDegrees(body.pitchDeg + body.angVelPitch * dt)
            body.yawDeg = normalizeDegrees(body.yawDeg + body.angVelYaw * dt)
            body.rollDeg = normalizeDegrees(body.rollDeg + body.angVelRoll * dt)

            val spinSpeed = abs(body.angVelPitch) + abs(body.angVelRoll) + abs(body.angVelYaw)
            if (spinSpeed < 45f) {
                val targetPitch = 2.2f * sin(elapsedSec * 0.7f + body.bobPhase)
                val targetRoll = 2.6f * cos(elapsedSec * 0.55f + body.bobPhase * 0.8f)
                body.pitchDeg += normalizeDegrees(targetPitch - body.pitchDeg) * (0.65f * dt)
                body.rollDeg += normalizeDegrees(targetRoll - body.rollDeg) * (0.65f * dt)

                val viewerYaw = (atan2((headPos.x - body.x).toDouble(), (headPos.z - body.z).toDouble()) * 180.0 / PI).toFloat()
                body.yawDeg = normalizeDegrees(
                    body.yawDeg + normalizeDegrees(viewerYaw - body.yawDeg) * (0.65f * dt),
                )
            }
        }

        val expiredBullets = launchedBodies.filter { !it.alive && it.isAgentBullet }
        if (expiredBullets.isNotEmpty()) {
            for (b in expiredBullets) {
                unregisterEntityHierarchy(b.entity)
                destroyEntitySafely(b.entity)
                closeResourcesSafely(b.ownedResources)
            }
        }
        val shatters = pendingShatters
        if ((shatters != null && shatters.isNotEmpty()) || expiredBullets.isNotEmpty()) {
            launchedBodies.removeAll { !it.alive }
        }
        if (shatters != null && shatters.isNotEmpty()) {
            for (parent in shatters) {
                unregisterEntityHierarchy(parent.entity)
                destroyEntitySafely(parent.entity)
                closeResourcesSafely(parent.ownedResources)
                shatterWordIntoLetters(parent, headPos)
            }
        }

        resolveWordPairwiseCollisions(nowMs)

        for (body in launchedBodies) {
            if (body.alive && body !== draggedBody) {
                applyBodyTransform(body)
            }
        }
    }

    private fun applySwatterCollisions(body: LaunchedWordBody, nowMs: Long) {
        val radYaw = body.yawDeg * (PI / 180.0).toFloat()
        val cY = cos(radYaw)
        val sY = sin(radYaw)
        val scaledHalfW = body.halfW * body.currentScale
        val scaledHalfH = body.halfH * body.currentScale
        val scaledHalfD = body.halfD * body.currentScale

        for (swatter in swatters) {
            val pos = swatter.lastPos ?: continue
            if (swatter.validFrames < 1) continue

            val extW = scaledHalfW + swatter.radiusM
            val extH = scaledHalfH + swatter.radiusM
            val extD = maxOf(scaledHalfD + swatter.radiusM, 0.065f)

            val relX = pos.x - body.x
            val relY = pos.y - body.y
            val relZ = pos.z - body.z
            val localX = relX * cY - relZ * sY
            val localZ = relX * sY + relZ * cY

            val penX = extW - abs(localX)
            val penY = extH - abs(relY)
            val penZ = extD - abs(localZ)
            if (penX <= 0f || penY <= 0f || penZ <= 0f) continue

            val dx = body.x - pos.x
            val dy = body.y - pos.y
            val dz = body.z - pos.z
            val distSq = dx * dx + dy * dy + dz * dz
            val awayDir = if (distSq > 1e-6f) {
                normalizeVector(Vector3(dx, dy, dz))
            } else {
                Vector3(0f, 0f, -1f)
            }

            val sep = minOf(penX, penY, penZ).coerceIn(0.012f, 0.085f)
            body.x += awayDir.x * sep
            body.y += awayDir.y * sep
            body.z += awayDir.z * sep

            val sv = swatter.smoothVel
            val swatterSpeed = sqrt(sv.x * sv.x + sv.y * sv.y + sv.z * sv.z)

            if (swatterSpeed >= 0.18f && nowMs - body.lastSwatMs >= SWATTER_COOLDOWN_MS) {
                body.lastSwatMs = nowMs
                body.tapPulseSec = 0.24f

                val boost = (0.30f + swatterSpeed * 0.35f).coerceAtMost(1.1f)
                body.vx = (sv.x * 1.40f + awayDir.x * boost).coerceIn(-MAX_SWAT_SPEED_MPS, MAX_SWAT_SPEED_MPS)
                body.vy = (sv.y * 1.40f + awayDir.y * boost).coerceIn(-MAX_SWAT_SPEED_MPS, MAX_SWAT_SPEED_MPS)
                body.vz = (sv.z * 1.40f + awayDir.z * boost).coerceIn(-MAX_SWAT_SPEED_MPS, MAX_SWAT_SPEED_MPS)

                body.angVelYaw = (body.angVelYaw + (localX * sv.z - localZ * sv.x) * 420f).coerceIn(-220f, 220f)
                body.angVelPitch = (body.angVelPitch + (relY * sv.z - localZ * sv.y) * 320f).coerceIn(-180f, 180f)
                body.angVelRoll = (body.angVelRoll + (localX * sv.y - relY * sv.x) * 340f).coerceIn(-180f, 180f)

                spawnShockwaveRing(
                    position = pos,
                    normal = awayDir,
                    accentCyan = body.matchedWord == null,
                    scaleMult = (0.65f + swatterSpeed * 0.35f).coerceIn(0.6f, 1.45f),
                )
                if (latestState.magicPlayKind != MagicPlayKind.AGENT &&
                    latestState.settings.enableSpatialChimes &&
                    nowMs - lastGlobalChimeMs >= GLOBAL_CHIME_COOLDOWN_MS
                ) {
                    lastGlobalChimeMs = nowMs
                    store.audioEngine.playZeroGBounceChime(
                        intensity = (0.35f + swatterSpeed * 0.35f).coerceIn(0.35f, 1.0f),
                        entity = body.entity,
                    )
                }
            } else {
                val pushVx = sv.x * 1.15f + awayDir.x * 0.18f
                val pushVy = sv.y * 1.15f + awayDir.y * 0.18f
                val pushVz = sv.z * 1.15f + awayDir.z * 0.18f
                body.vx = (body.vx * 0.45f + pushVx * 0.55f).coerceIn(-MAX_SWAT_SPEED_MPS, MAX_SWAT_SPEED_MPS)
                body.vy = (body.vy * 0.45f + pushVy * 0.55f).coerceIn(-MAX_SWAT_SPEED_MPS, MAX_SWAT_SPEED_MPS)
                body.vz = (body.vz * 0.45f + pushVz * 0.55f).coerceIn(-MAX_SWAT_SPEED_MPS, MAX_SWAT_SPEED_MPS)

                body.angVelYaw = (body.angVelYaw + (localX * sv.z - localZ * sv.x) * 90f).coerceIn(-120f, 120f)
                body.angVelPitch = (body.angVelPitch + (relY * sv.z - localZ * sv.y) * 90f).coerceIn(-120f, 120f)
                body.angVelRoll = (body.angVelRoll + (localX * sv.y - relY * sv.x) * 90f).coerceIn(-120f, 120f)
            }
            break
        }
    }

    private fun resolveWordPairwiseCollisions(nowMs: Long) {
        val count = launchedBodies.size
        if (count < 2) return
        for (i in 0 until count - 1) {
            val a = launchedBodies[i]
            if (!a.alive || a === draggedBody) continue
            val ax = a.halfW * a.currentScale
            val ay = a.halfH * a.currentScale
            val az = maxOf(a.halfD * a.currentScale, 0.05f)
            for (j in i + 1 until count) {
                val b = launchedBodies[j]
                if (!b.alive || b === draggedBody) continue
                val bx = b.halfW * b.currentScale
                val by = b.halfH * b.currentScale
                val bz = maxOf(b.halfD * b.currentScale, 0.05f)

                val dx = b.x - a.x
                val minDx = (ax + bx) * 0.78f
                val ox = minDx - abs(dx)
                if (ox <= 0f) continue

                val dy = b.y - a.y
                val minDy = (ay + by) * 0.85f
                val oy = minDy - abs(dy)
                if (oy <= 0f) continue

                val dz = b.z - a.z
                val minDz = az + bz + 0.04f
                val oz = minDz - abs(dz)
                if (oz <= 0f) continue

                var nx = 0f
                var ny = 0f
                var nz = 0f
                var pen = ox
                if (ox <= oy && ox <= oz) {
                    nx = if (dx >= 0f) 1f else -1f
                    pen = ox
                } else if (oy <= ox && oy <= oz) {
                    ny = if (dy >= 0f) 1f else -1f
                    pen = oy
                } else {
                    nz = if (dz >= 0f) 1f else -1f
                    pen = oz
                }

                val push = pen * 0.50f
                a.x -= nx * push
                a.y -= ny * push
                a.z -= nz * push
                b.x += nx * push
                b.y += ny * push
                b.z += nz * push

                val rvx = b.vx - a.vx
                val rvy = b.vy - a.vy
                val rvz = b.vz - a.vz
                val velAlongNormal = rvx * nx + rvy * ny + rvz * nz
                if (velAlongNormal < 0f) {
                    val jImpulse = -(1f + 0.82f) * velAlongNormal * 0.5f
                    a.vx -= jImpulse * nx
                    a.vy -= jImpulse * ny
                    a.vz -= jImpulse * nz
                    b.vx += jImpulse * nx
                    b.vy += jImpulse * ny
                    b.vz += jImpulse * nz

                    val impact = -velAlongNormal
                    a.angVelYaw = (a.angVelYaw - rvx * 22f).coerceIn(-150f, 150f)
                    b.angVelYaw = (b.angVelYaw + rvx * 22f).coerceIn(-150f, 150f)
                    if (impact > 0.38f &&
                        nowMs - a.lastBounceMs >= BODY_BOUNCE_COOLDOWN_MS &&
                        nowMs - lastGlobalChimeMs >= GLOBAL_CHIME_COOLDOWN_MS
                    ) {
                        a.lastBounceMs = nowMs
                        b.lastBounceMs = nowMs
                        lastGlobalChimeMs = nowMs
                        spawnShockwaveRing(
                            position = Vector3((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f, (a.z + b.z) * 0.5f),
                            normal = Vector3(nx, ny, nz),
                            accentCyan = true,
                            scaleMult = (0.55f + impact * 0.25f).coerceIn(0.5f, 1.1f),
                        )
                        if (latestState.magicPlayKind != MagicPlayKind.AGENT && latestState.settings.enableSpatialChimes) {
                            store.audioEngine.playZeroGBounceChime(
                                intensity = (impact / 2.2f).coerceIn(0.28f, 0.82f),
                                entity = b.entity,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun enforceHeadSafeZone(
        body: LaunchedWordBody,
        headPos: Vector3 = resolveHeadCenter(),
    ) {
        val dx = body.x - headPos.x
        val dy = body.y - headPos.y
        val dz = body.z - headPos.z
        val distSq = dx * dx + dy * dy + dz * dz
        if (distSq < HEAD_SAFE_RADIUS_M * HEAD_SAFE_RADIUS_M && distSq > 1e-6f) {
            val dist = sqrt(distSq)
            val nx = dx / dist
            val ny = dy / dist
            val nz = dz / dist
            body.x = headPos.x + nx * (HEAD_SAFE_RADIUS_M + 0.01f)
            body.y = headPos.y + ny * (HEAD_SAFE_RADIUS_M + 0.01f)
            body.z = headPos.z + nz * (HEAD_SAFE_RADIUS_M + 0.01f)
            val vn = body.vx * nx + body.vy * ny + body.vz * nz
            if (vn < 0f) {
                body.vx -= 1.55f * vn * nx
                body.vy -= 1.55f * vn * ny
                body.vz -= 1.55f * vn * nz
            }
        }
    }

    private fun applyBodyTransform(body: LaunchedWordBody) {
        if (!body.alive) return
        body.transform?.apply {
            setPosition(Vector3(body.x, body.y, body.z))
            setEulerAngles(EulerAngles(body.pitchDeg, body.yawDeg, body.rollDeg))
            setScaleVector(Vector3(body.currentScale, body.currentScale, body.currentScale))
        }
    }

    private fun spawnShockwaveRing(
        position: Vector3,
        normal: Vector3,
        accentCyan: Boolean,
        scaleMult: Float,
    ) {
        if (!rootEntity.valid || activeRipples.size >= MAX_ACTIVE_RIPPLES) return
        val mesh = sharedRippleMesh ?: MeshResource.createTorus(0.105f, 0.090f).apply {
            toGlobal()
            sharedRippleMesh = this
        }
        val color = if (accentCyan) {
            Color4(0.34f, 0.88f, 1.0f, 1f)
        } else {
            Color4(0.98f, 0.80f, 0.34f, 1f)
        }
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(color)
            setOpacity(0.88f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }
        val orientation = when {
            abs(normal.y) > 0.65f -> EulerAngles(0f, 0f, 0f)
            abs(normal.x) < 0.05f && abs(normal.z) < 0.05f -> EulerAngles(0f, 0f, 0f)
            else -> {
                val yawDeg = (atan2(normal.x.toDouble(), normal.z.toDouble()) * 180.0 / PI).toFloat()
                EulerAngles(90f, yawDeg, 0f)
            }
        }
        val rippleEnt = ModelEntity(mesh, mat).apply {
            setName("voice_cannon_shockwave_${System.nanoTime()}")
            components.get<TransformComponent>()?.apply {
                setPosition(position)
                setEulerAngles(orientation)
                val initS = 0.35f * scaleMult
                setScaleVector(Vector3(initS, initS, initS))
            }
        }
        rootEntity.addChild(rippleEnt)
        activeRipples.add(
            ShockwaveRing(
                entity = rippleEnt,
                material = mat,
                durationSec = SHOCKWAVE_DURATION_SEC,
            )
        )
    }

    private fun stepShockwaveRings(dt: Float) {
        if (activeRipples.isEmpty()) return
        val iter = activeRipples.iterator()
        while (iter.hasNext()) {
            val ring = iter.next()
            ring.elapsedSec += dt
            val t = (ring.elapsedSec / ring.durationSec).coerceIn(0f, 1f)
            if (t >= 1f || !ring.entity.valid) {
                destroyEntitySafely(ring.entity)
                runCatching { if (ring.material.valid) ring.material.close() }
                iter.remove()
            } else {
                val s = 0.38f + 2.10f * t
                val opacity = (1f - t) * (1f - t) * 0.88f
                runCatching {
                    if (ring.material.valid) ring.material.setOpacity(opacity)
                    ring.entity.components.get<TransformComponent>()?.setScaleVector(Vector3(s, s, s))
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

    private fun resolveHeadCenter(): Vector3 {
        val hmdPos = runCatching {
            if (hmdStarted) hmdProvider?.latestData?.hmdPose?.position else null
        }.getOrNull()
        return if (hmdPos != null && isValidTrackingPos(hmdPos)) {
            worldToRootLocal(hmdPos)
        } else {
            HEAD_CENTER
        }
    }

    private fun resolveFixedMouthFrame(): MouthLaunchFrame {
        val hmdPose = runCatching {
            if (hmdStarted) hmdProvider?.latestData?.hmdPose else null
        }.getOrNull()
        if (hmdPose != null && isValidTrackingPos(hmdPose.position)) {
            val worldHead = hmdPose.position
            val worldFwd = normalizeVector(hmdPose.rotation.rotateVector(Vector3(0f, 0f, -1f)))
            val worldRight = normalizeVector(hmdPose.rotation.rotateVector(Vector3(1f, 0f, 0f)))
            val worldUp = normalizeVector(hmdPose.rotation.rotateVector(Vector3(0f, 1f, 0f)))
            val worldNozzle = Vector3(
                x = worldHead.x - worldUp.x * MOUTH_DOWN_OFFSET_M + worldFwd.x * MOUTH_FORWARD_OFFSET_M,
                y = worldHead.y - worldUp.y * MOUTH_DOWN_OFFSET_M + worldFwd.y * MOUTH_FORWARD_OFFSET_M,
                z = worldHead.z - worldUp.z * MOUTH_DOWN_OFFSET_M + worldFwd.z * MOUTH_FORWARD_OFFSET_M,
            )

            val localHead = worldToRootLocal(worldHead)
            val localNozzle = worldToRootLocal(worldNozzle)
            val localAhead = worldToRootLocal(
                Vector3(worldNozzle.x + worldFwd.x, worldNozzle.y + worldFwd.y, worldNozzle.z + worldFwd.z),
            )
            val localRightPt = worldToRootLocal(
                Vector3(worldNozzle.x + worldRight.x, worldNozzle.y + worldRight.y, worldNozzle.z + worldRight.z),
            )
            val localUpPt = worldToRootLocal(
                Vector3(worldNozzle.x + worldUp.x, worldNozzle.y + worldUp.y, worldNozzle.z + worldUp.z),
            )

            val localFwd = normalizeVector(
                Vector3(localAhead.x - localNozzle.x, localAhead.y - localNozzle.y, localAhead.z - localNozzle.z),
            )
            val localRight = normalizeVector(
                Vector3(localRightPt.x - localNozzle.x, localRightPt.y - localNozzle.y, localRightPt.z - localNozzle.z),
            )
            val localUp = normalizeVector(
                Vector3(localUpPt.x - localNozzle.x, localUpPt.y - localNozzle.y, localUpPt.z - localNozzle.z),
            )

            return MouthLaunchFrame(
                headPos = localHead,
                nozzlePos = localNozzle,
                forward = localFwd,
                right = localRight,
                up = localUp,
            )
        }

        return MouthLaunchFrame(
            headPos = HEAD_CENTER,
            nozzlePos = Vector3(HEAD_CENTER.x, HEAD_CENTER.y - MOUTH_DOWN_OFFSET_M, HEAD_CENTER.z - MOUTH_FORWARD_OFFSET_M),
            forward = Vector3(0f, 0f, -1f),
            right = Vector3(1f, 0f, 0f),
            up = Vector3(0f, 1f, 0f),
        )
    }

    private fun startTrackingProvidersSafely() {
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
        runCatching {
            if (controllerProvider == null) {
                controllerProvider = ControllerTrackingProvider()
            }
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
        rightHandSample = null
        leftHandSample = null
        for (swatter in swatters) {
            swatter.lastPos = null
            swatter.smoothVel = Vector3.ZERO
            swatter.validFrames = 0
        }
    }

    private fun resolvePalmNormalDir(
        sample: HandGravityGestureMath.HandJointSample?,
        fallbackForward: Vector3,
    ): Vector3 {
        val adjusted = sample?.let { HandGravityGestureMath.computeAdjustedPalmAimDir(it) }
        return if (adjusted != null && (adjusted.x * adjusted.x + adjusted.y * adjusted.y + adjusted.z * adjusted.z) > 0.01f) {
            normalizeVector(Vector3(adjusted.x, adjusted.y, adjusted.z))
        } else {
            fallbackForward
        }
    }

    private fun extractHandJointSample(hand: HandPose?): HandGravityGestureMath.HandJointSample? {
        if (hand == null) return null
        val palmJoint = hand.joint(HandJoint.Index.PALM)
        val palmPos = palmJoint?.position
            ?.takeIf { isValidTrackingPos(it) }
            ?.let { worldToRootLocal(it) }
            ?: return null
        val palmNormalVec = runCatching {
            val n = palmJoint.rotation.rotateVector(Vector3(0f, -1f, 0f))
            if (n.x.isFinite() && n.y.isFinite() && n.z.isFinite() && (n.x * n.x + n.y * n.y + n.z * n.z) > 0.01f) {
                val nn = normalizeVector(n)
                AimVec3(nn.x, nn.y, nn.z)
            } else {
                null
            }
        }.getOrNull()
        fun jointAim(idx: HandJoint.Index): AimVec3? {
            val v = hand.joint(idx)?.position
                ?.takeIf { isValidTrackingPos(it) }
                ?.let { worldToRootLocal(it) }
                ?: return null
            return AimVec3(v.x, v.y, v.z)
        }
        return HandGravityGestureMath.HandJointSample(
            palm = AimVec3(palmPos.x, palmPos.y, palmPos.z),
            palmNormal = palmNormalVec,
            indexProximal = jointAim(HandJoint.Index.INDEX_PROXIMAL),
            indexTip = jointAim(HandJoint.Index.INDEX_TIP),
            middleTip = jointAim(HandJoint.Index.MIDDLE_TIP),
            ringTip = jointAim(HandJoint.Index.RING_TIP),
            littleTip = jointAim(HandJoint.Index.LITTLE_TIP),
        )
    }

    private fun probeRoomBoundsAsync() {
        if (ContextCompat.checkSelfPermission(context, SPATIAL_DATA_PERMISSION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        planeProbeJob?.cancel()
        roomRebuildJob?.cancel()
        planeProbeJob = scope.launch(Dispatchers.Default) {
            val planeCollectorJob = launch {
                try {
                    val sub = launch {
                        PlaneTrackingManager.anchorUpdates().collect { update ->
                            val anchor = update.anchor
                            val relevant = anchor.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD ||
                                anchor.planeOrientation == PlaneOrientation.HORIZONTAL_DOWNWARD ||
                                anchor.planeOrientation == PlaneOrientation.VERTICAL ||
                                anchor.planeOrientation == PlaneOrientation.ARBITRARY
                            when (update.event) {
                                AnchorUpdate.Event.ADDED,
                                AnchorUpdate.Event.UPDATED,
                                AnchorUpdate.Event.LOADED -> {
                                    if (relevant) {
                                        detectedRoomPlanes[anchor.anchorUUID] = anchor
                                        scheduleRoomColliderRebuild()
                                    }
                                }
                                AnchorUpdate.Event.REMOVED -> {
                                    if (detectedRoomPlanes.remove(anchor.anchorUUID) != null) {
                                        scheduleRoomColliderRebuild()
                                    }
                                }
                                AnchorUpdate.Event.UNKNOWN -> Unit
                            }
                        }
                    }
                    if (PlaneTrackingManager.state != TrackingState.RUNNING) {
                        PlaneTrackingManager.start()
                        startedPlaneTracking = true
                        delay(200L)
                    }
                    if (PlaneTrackingManager.state == TrackingState.RUNNING && isActive && active && !disposed) {
                        val initial = PlaneTrackingManager.loadAllAnchors()
                        var changed = false
                        for (plane in initial) {
                            val relevant = plane.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD ||
                                plane.planeOrientation == PlaneOrientation.HORIZONTAL_DOWNWARD ||
                                plane.planeOrientation == PlaneOrientation.VERTICAL ||
                                plane.planeOrientation == PlaneOrientation.ARBITRARY
                            if (relevant) {
                                detectedRoomPlanes[plane.anchorUUID] = plane
                                changed = true
                            }
                        }
                        if (changed) scheduleRoomColliderRebuild()
                    }
                    sub.join()
                } catch (_: Throwable) {
                    // Fallback to virtual RoomBounds if PlaneTracking is unsupported
                }
            }

            val meshCollectorJob = launch {
                try {
                    val sub = launch {
                        MeshTrackingManager.anchorUpdates().collect { update ->
                            val anchor = update.anchor
                            when (update.event) {
                                AnchorUpdate.Event.ADDED,
                                AnchorUpdate.Event.UPDATED,
                                AnchorUpdate.Event.LOADED -> {
                                    detectedRoomMeshes[anchor.anchorUUID] = anchor
                                    markMeshAnchorDirty(anchor.anchorUUID)
                                    scheduleRoomColliderRebuild()
                                }
                                AnchorUpdate.Event.REMOVED -> {
                                    if (detectedRoomMeshes.remove(anchor.anchorUUID) != null) {
                                        markMeshAnchorRemoved(anchor.anchorUUID)
                                        scheduleRoomColliderRebuild()
                                    }
                                }
                                AnchorUpdate.Event.UNKNOWN -> Unit
                            }
                        }
                    }
                    if (MeshTrackingManager.state != TrackingState.RUNNING) {
                        MeshTrackingManager.start()
                        startedMeshTracking = true
                        delay(200L)
                    }
                    if (MeshTrackingManager.state == TrackingState.RUNNING && isActive && active && !disposed) {
                        val initial = MeshTrackingManager.loadAllAnchors()
                        if (initial.isNotEmpty()) {
                            for (m in initial) {
                                detectedRoomMeshes[m.anchorUUID] = m
                                dirtyMeshAnchorIds.add(m.anchorUUID)
                            }
                            scheduleMeshWireframeSync()
                            scheduleRoomColliderRebuild()
                        }
                    }
                    sub.join()
                } catch (_: Throwable) {
                    // Scene mesh is optional; PlaneTrackingManager still provides floor/wall/table surfaces
                }
            }

            planeCollectorJob.join()
            meshCollectorJob.join()
        }
    }

    private fun shouldRenderSpatialMeshWireframe(state: EchoLociUiState = latestState): Boolean = false

    private fun markMeshAnchorDirty(id: UUID) {
        removedMeshAnchorIds.remove(id)
        dirtyMeshAnchorIds.add(id)
        scheduleMeshWireframeSync()
    }

    private fun markMeshAnchorRemoved(id: UUID) {
        dirtyMeshAnchorIds.remove(id)
        removedMeshAnchorIds.add(id)
        scheduleMeshWireframeSync()
    }

    private fun markAllMeshesDirtyForWireframe() {
        removedMeshAnchorIds.clear()
        dirtyMeshAnchorIds.addAll(detectedRoomMeshes.keys)
        scheduleMeshWireframeSync()
    }

    private fun clearSpatialMeshWireframeVisuals() {
        meshWireframeSyncJob?.cancel()
        meshWireframeSyncJob = null
        dirtyMeshAnchorIds.clear()
        removedMeshAnchorIds.clear()
        spatialMeshWireframeRenderer.clearAll()
    }

    private fun scheduleMeshWireframeSync() {
        if (!shouldRenderSpatialMeshWireframe()) return
        if (meshWireframeSyncJob?.isActive == true) return
        meshWireframeSyncJob = scope.launch(Dispatchers.Main.immediate) {
            try {
                while (isActive && shouldRenderSpatialMeshWireframe() &&
                    (dirtyMeshAnchorIds.isNotEmpty() || removedMeshAnchorIds.isNotEmpty())
                ) {
                    delay(MESH_WIREFRAME_BATCH_DELAY_MS)
                    if (!isActive || !shouldRenderSpatialMeshWireframe()) break

                    val removedBatch = HashSet<UUID>()
                    val remIter = removedMeshAnchorIds.iterator()
                    while (remIter.hasNext()) {
                        val id = remIter.next()
                        remIter.remove()
                        removedBatch.add(id)
                    }

                    val dirtyAnchors = ArrayList<MeshAnchor>(MAX_WIREFRAME_CHUNKS_PER_BATCH)
                    val dirtyIter = dirtyMeshAnchorIds.iterator()
                    while (dirtyIter.hasNext() && dirtyAnchors.size < MAX_WIREFRAME_CHUNKS_PER_BATCH) {
                        val id = dirtyIter.next()
                        dirtyIter.remove()
                        detectedRoomMeshes[id]?.let { dirtyAnchors.add(it) }
                    }

                    if (dirtyAnchors.isEmpty() && removedBatch.isEmpty()) continue

                    val preparedDelta = if (dirtyAnchors.isNotEmpty()) {
                        val o = worldToRootLocal(Vector3(0f, 0f, 0f))
                        val px = worldToRootLocal(Vector3(1f, 0f, 0f))
                        val py = worldToRootLocal(Vector3(0f, 1f, 0f))
                        val pz = worldToRootLocal(Vector3(0f, 0f, 1f))
                        val ex = Vector3(px.x - o.x, px.y - o.y, px.z - o.z)
                        val ey = Vector3(py.x - o.x, py.y - o.y, py.z - o.z)
                        val ez = Vector3(pz.x - o.x, pz.y - o.y, pz.z - o.z)
                        val headLocal = resolveHeadCenter()

                        withContext(Dispatchers.Default) {
                            spatialMeshWireframeRenderer.prepareAnchors(
                                anchors = dirtyAnchors,
                                originOffset = o,
                                ex = ex,
                                ey = ey,
                                ez = ez,
                                headLocalY = headLocal.y,
                            )
                        }
                    } else {
                        emptyMap()
                    }

                    if (!isActive || !shouldRenderSpatialMeshWireframe()) break
                    spatialMeshWireframeRenderer.applyDelta(
                        updated = preparedDelta,
                        removedIds = removedBatch,
                    )
                }
            } finally {
                meshWireframeSyncJob = null
            }
        }
    }

    private fun scheduleRoomColliderRebuild() {
        if (!active || disposed) return
        roomRebuildJob?.cancel()
        roomRebuildJob = scope.launch(Dispatchers.Main.immediate) {
            delay(220L)
            if (!isActive || !active || disposed) return@launch
            val o = worldToRootLocal(Vector3(0f, 0f, 0f))
            val px = worldToRootLocal(Vector3(1f, 0f, 0f))
            val py = worldToRootLocal(Vector3(0f, 1f, 0f))
            val pz = worldToRootLocal(Vector3(0f, 0f, 1f))
            val ex = Vector3(px.x - o.x, px.y - o.y, px.z - o.z)
            val ey = Vector3(py.x - o.x, py.y - o.y, py.z - o.z)
            val ez = Vector3(pz.x - o.x, pz.y - o.y, pz.z - o.z)
            val headLocal = resolveHeadCenter()

            val planesSnapshot = detectedRoomPlanes.values.toList()
            val meshesSnapshot = detectedRoomMeshes.values.toList()

            val (collider, updatedBounds) = withContext(Dispatchers.Default) {
                buildRoomColliderSnapshot(
                    planes = planesSnapshot,
                    meshes = meshesSnapshot,
                    originOffset = o,
                    ex = ex,
                    ey = ey,
                    ez = ez,
                    headLocal = headLocal,
                )
            }
            if (!isActive || !active || disposed) return@launch
            activeRoomCollider = collider
            roomBounds = updatedBounds
            store.updateVoiceCannonHud(
                roomSurfaceCount = collider?.surfaceCount ?: 0,
                roomMeshCount = meshesSnapshot.size,
            )
        }
    }

    private fun buildRoomColliderSnapshot(
        planes: List<PlaneAnchor>,
        meshes: List<MeshAnchor>,
        originOffset: Vector3,
        ex: Vector3,
        ey: Vector3,
        ez: Vector3,
        headLocal: Vector3,
    ): Pair<SpatialRoomCollider?, RoomBounds> {
        fun worldPointToLocal(w: Vector3): AimVec3 = AimVec3(
            x = originOffset.x + ex.x * w.x + ey.x * w.y + ez.x * w.z,
            y = originOffset.y + ex.y * w.x + ey.y * w.y + ez.y * w.z,
            z = originOffset.z + ex.z * w.x + ey.z * w.y + ez.z * w.z,
        )

        fun worldDirToLocal(d: Vector3): AimVec3 = AimVec3(
            x = ex.x * d.x + ey.x * d.y + ez.x * d.z,
            y = ex.y * d.x + ey.y * d.y + ez.y * d.z,
            z = ex.z * d.x + ey.z * d.y + ez.z * d.z,
        ).normalized()

        val patches = ArrayList<RoomSurfacePatch>(planes.size)
        var detectedFloorY: Float? = null
        var detectedCeilingY: Float? = null
        var hasWallOrMesh = false

        for (anchor in planes) {
            val tf = anchor.transform
            val centerLocal = worldPointToLocal(tf.position)
            val rotY = tf.quaternion.rotateVector(Vector3(0f, 1f, 0f))
            val rotZ = tf.quaternion.rotateVector(Vector3(0f, 0f, 1f))
            val rotX = tf.quaternion.rotateVector(Vector3(1f, 0f, 0f))

            val verts = anchor.vertices
            val useXZBasis = if (verts.isNotEmpty()) {
                var maxAbsY = 0f
                var maxAbsZ = 0f
                for (v in verts) {
                    maxAbsY = maxOf(maxAbsY, abs(v.y))
                    maxAbsZ = maxOf(maxAbsZ, abs(v.z))
                }
                maxAbsY <= 0.03f && maxAbsZ > 0.03f
            } else {
                when (anchor.planeOrientation) {
                    PlaneOrientation.HORIZONTAL_UPWARD,
                    PlaneOrientation.HORIZONTAL_DOWNWARD -> abs(rotY.y) >= abs(rotZ.y)
                    PlaneOrientation.VERTICAL -> abs(rotZ.y) > abs(rotY.y)
                    else -> abs(rotZ.y) >= abs(rotY.y)
                }
            }

            val localNormW: Vector3
            val localUW: Vector3
            val localVW: Vector3
            var halfU: Float
            var halfV: Float
            if (useXZBasis) {
                localNormW = rotY
                localUW = rotX
                localVW = rotZ
                var hu = (anchor.boundingBoxSize.x * 0.5f).coerceAtLeast(0.12f)
                var hv = (anchor.boundingBoxSize.y * 0.5f).coerceAtLeast(0.12f)
                if (verts.isNotEmpty()) {
                    var mx = 0f
                    var mz = 0f
                    for (v in verts) {
                        mx = maxOf(mx, abs(v.x))
                        mz = maxOf(mz, abs(v.z))
                    }
                    if (mx > 0.08f) hu = mx
                    if (mz > 0.08f) hv = mz
                }
                halfU = hu
                halfV = hv
            } else {
                localNormW = rotZ
                localUW = rotX
                localVW = rotY
                var hu = (anchor.boundingBoxSize.x * 0.5f).coerceAtLeast(0.12f)
                var hv = (anchor.boundingBoxSize.y * 0.5f).coerceAtLeast(0.12f)
                if (verts.isNotEmpty()) {
                    var mx = 0f
                    var my = 0f
                    for (v in verts) {
                        mx = maxOf(mx, abs(v.x))
                        my = maxOf(my, abs(v.y))
                    }
                    if (mx > 0.08f) hu = mx
                    if (my > 0.08f) hv = my
                }
                halfU = hu
                halfV = hv
            }

            val sem = anchor.semantics
            val kind = when {
                sem == SemanticLabelType.FLOOR -> RoomSurfaceKind.FLOOR
                sem == SemanticLabelType.CEILING ||
                    (anchor.planeOrientation == PlaneOrientation.HORIZONTAL_DOWNWARD &&
                        centerLocal.y >= headLocal.y + 0.50f) -> RoomSurfaceKind.CEILING
                sem == SemanticLabelType.WALL ||
                    sem == SemanticLabelType.DOOR ||
                    sem == SemanticLabelType.WINDOW ||
                    sem == SemanticLabelType.VIRTUAL_WALL ||
                    anchor.planeOrientation == PlaneOrientation.VERTICAL -> RoomSurfaceKind.WALL
                else -> RoomSurfaceKind.FURNITURE
            }

            if (kind == RoomSurfaceKind.FLOOR) {
                detectedFloorY = if (detectedFloorY == null) centerLocal.y else minOf(detectedFloorY, centerLocal.y)
            } else if (kind == RoomSurfaceKind.CEILING) {
                detectedCeilingY = if (detectedCeilingY == null) centerLocal.y else maxOf(detectedCeilingY, centerLocal.y)
            } else if (kind == RoomSurfaceKind.WALL) {
                hasWallOrMesh = true
            }

            patches.add(
                RoomSurfacePatch.fromBasis(
                    center = centerLocal,
                    normal = worldDirToLocal(localNormW),
                    uAxis = worldDirToLocal(localUW),
                    vAxis = worldDirToLocal(localVW),
                    halfU = halfU.coerceAtMost(8.0f),
                    halfV = halfV.coerceAtMost(8.0f),
                    kind = kind,
                ),
            )
        }

        val sortedMeshes = meshes.sortedBy { m ->
            val p = worldPointToLocal(m.transform.position)
            val dx = p.x - headLocal.x
            val dy = p.y - headLocal.y
            val dz = p.z - headLocal.z
            dx * dx + dy * dy + dz * dz
        }.take(24)

        val meshChunks = ArrayList<RoomMeshChunk>(sortedMeshes.size)
        for (mesh in sortedMeshes) {
            val verts = mesh.vertices
            val idx = mesh.indices
            if (verts.isEmpty() || idx.size < 3) continue

            val mPos = mesh.transform.position
            val mQuat = mesh.transform.quaternion
            val mScale = mesh.transform.scale
            val worldVerts = ArrayList<AimVec3>(verts.size)
            for (v in verts) {
                val scaled = Vector3(v.x * mScale.x, v.y * mScale.y, v.z * mScale.z)
                val rot = mQuat.rotateVector(scaled)
                worldVerts.add(
                    worldPointToLocal(
                        Vector3(mPos.x + rot.x, mPos.y + rot.y, mPos.z + rot.z),
                    ),
                )
            }

            val triCount = idx.size / 3
            val maxKeep = 160
            val step = ((triCount + maxKeep - 1) / maxKeep).coerceAtLeast(1)
            val tris = ArrayList<RoomMeshTriangle>(minOf(triCount, maxKeep))
            var t = 0
            while (t < triCount) {
                val i0 = idx[t * 3]
                val i1 = idx[t * 3 + 1]
                val i2 = idx[t * 3 + 2]
                t += step
                if (i0 !in worldVerts.indices || i1 !in worldVerts.indices || i2 !in worldVerts.indices) continue
                val a = worldVerts[i0]
                val b = worldVerts[i1]
                val c = worldVerts[i2]
                val ux = b.x - a.x
                val uy = b.y - a.y
                val uz = b.z - a.z
                val vx = c.x - a.x
                val vy = c.y - a.y
                val vz = c.z - a.z
                val cx = uy * vz - uz * vy
                val cy = uz * vx - ux * vz
                val cz = ux * vy - uy * vx
                val doubleArea = sqrt(cx * cx + cy * cy + cz * cz)
                if (doubleArea < 0.03f) continue
                tris.add(
                    RoomMeshTriangle(
                        v0 = a,
                        v1 = b,
                        v2 = c,
                        normal = AimVec3(cx / doubleArea, cy / doubleArea, cz / doubleArea),
                    ),
                )
            }
            if (tris.isNotEmpty()) {
                meshChunks.add(RoomMeshChunk.fromTriangles(tris))
                hasWallOrMesh = true
            }
        }

        val minY = (detectedFloorY ?: 0.02f).coerceIn(0.0f, 0.35f)
        val maxY: Float? = null
        val spanXZ = if (hasWallOrMesh) 5.20f else 3.20f
        val collider = if (patches.isNotEmpty() || meshChunks.isNotEmpty()) {
            SpatialRoomCollider(patches = patches, meshChunks = meshChunks)
        } else {
            null
        }
        return collider to RoomBounds(minY = minY, maxY = maxY, halfSpanXZ = spanXZ)
    }

    private fun stopPlaneTrackingIfOwned() {
        if (startedPlaneTracking) {
            startedPlaneTracking = false
            runCatching { PlaneTrackingManager.stop() }
        }
        if (startedMeshTracking) {
            startedMeshTracking = false
            runCatching { MeshTrackingManager.stop() }
        }
    }

    private fun formatDisplayPhrase(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        return if (words.size > 15) words.take(15).joinToString(" ") else clean
    }

    private fun adaptiveScaleForPhrase(text: String): Float {
        val len = text.length.coerceAtLeast(1)
        return when {
            len == 1 -> 0.00145f
            len <= 8 -> 0.00112f
            else -> (0.00112f * (8f / len)).coerceAtLeast(0.00046f)
        }
    }

    private fun adaptivePlaneWidth(text: String): Float {
        val len = text.length.coerceIn(1, 52)
        return (0.28f + len * 0.020f).coerceIn(0.32f, 1.35f)
    }

    private fun findMatchingBookWord(
        spoken: String,
        words: List<WordEntry>,
    ): WordEntry? {
        val norm = spoken.trim().lowercase(Locale.ROOT)
        if (norm.isEmpty()) return null
        words.firstOrNull {
            it.word.trim().lowercase(Locale.ROOT) == norm ||
                it.reading.trim().lowercase(Locale.ROOT) == norm
        }?.let { return it }

        val tokens = norm.split(Regex("[\\s\\-]+")).filter { it.length >= 2 }
        for (token in tokens) {
            words.firstOrNull {
                it.word.trim().lowercase(Locale.ROOT) == token ||
                    it.reading.trim().lowercase(Locale.ROOT) == token
            }?.let { return it }
        }
        return null
    }

    private fun detectLocaleForText(text: String): Locale {
        val hasCjk = text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        if (hasCjk) return Locale.SIMPLIFIED_CHINESE
        return Locale.US
    }

    private fun registerEntityHierarchy(entity: Entity, body: LaunchedWordBody) {
        entityIdToBody[entity.id] = body
        runCatching {
            if (entity.valid) {
                for (child in entity.getChildren()) {
                    registerEntityHierarchy(child, body)
                }
            }
        }
    }

    private fun unregisterEntityHierarchy(entity: Entity) {
        entityIdToBody.remove(entity.id)
        runCatching {
            if (entity.valid) {
                for (child in entity.getChildren()) {
                    unregisterEntityHierarchy(child)
                }
            }
        }
    }

    private fun resolveBody(entity: Entity): LaunchedWordBody? {
        var current: Entity? = entity
        var depth = 0
        while (current != null && depth < 10) {
            val found = entityIdToBody[current.id]
            if (found != null) return found
            current = runCatching {
                if (current!!.valid) current!!.getParent() else null
            }.getOrNull()
            depth++
        }
        return null
    }

    private fun removeOldestBody() {
        if (launchedBodies.isEmpty()) return
        val oldest = launchedBodies.removeAt(0)
        oldest.alive = false
        if (draggedBody === oldest) {
            draggedBody = null
        }
        unregisterEntityHierarchy(oldest.entity)
        destroyEntitySafely(oldest.entity)
        closeResourcesSafely(oldest.ownedResources)
    }

    @MainThread
    private fun trackMainJob(job: Job) {
        burstJobs.add(job)
        job.invokeOnCompletion {
            scope.launch(Dispatchers.Main.immediate) {
                burstJobs.remove(job)
            }
        }
    }

    private fun cancelBurstJobs() {
        for (job in burstJobs) {
            job.cancel()
        }
        burstJobs.clear()
    }

    private fun clearBodiesAndRipples() {
        cancelBurstJobs()
        draggedBody = null
        for (body in launchedBodies) {
            body.alive = false
            destroyEntitySafely(body.entity)
            closeResourcesSafely(body.ownedResources)
        }
        launchedBodies.clear()
        entityIdToBody.clear()

        for (ripple in activeRipples) {
            destroyEntitySafely(ripple.entity)
            runCatching { if (ripple.material.valid) ripple.material.close() }
        }
        activeRipples.clear()
    }

    private fun closeResourcesSafely(resources: MutableList<Resource>) {
        for (res in resources) {
            runCatching {
                if (res.valid) res.close()
            }
        }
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

    private fun normalizeDegrees(deg: Float): Float {
        var result = deg % 360f
        if (result > 180f) result -= 360f
        if (result < -180f) result += 360f
        return result
    }

    companion object {
        private const val SPATIAL_DATA_PERMISSION = "com.picovr.permission.SPATIAL_DATA"
        private const val MESH_WIREFRAME_BATCH_DELAY_MS = 300L
        private const val MAX_WIREFRAME_CHUNKS_PER_BATCH = 3
        private const val MAX_LAUNCHED_WORDS = 36
        private const val MAX_LAUNCHED_RAPID_LETTERS = 300
        private const val MAX_AGENT_FLOATING_LETTERS = 140
        private const val AGENT_FLOATING_AMMO_TTL_SEC = 30.0f
        private const val AGENT_GUN_FIRE_INTERVAL_MS = 190L
        private const val AGENT_PISTOL_FIRE_INTERVAL_MS = 260L
        private const val AGENT_PISTOL_MAG_SIZE = 12
        private const val AGENT_SHOTGUN_FIRE_INTERVAL_MS = 620L
        private const val AGENT_SHOTGUN_PELLET_COUNT = 6
        private const val AGENT_SHOTGUN_BASE_CAP = 8
        private const val AGENT_SHOTGUN_CAP_STEP = 4
        private const val AGENT_SHOTGUN_MAG_SIZE = 8
        private const val AGENT_SMG_FIRE_INTERVAL_MS = 85L
        private const val AGENT_SMG_BASE_CAP = 40
        private const val AGENT_SMG_CAP_STEP = 20
        private const val AGENT_SMG_MAG_SIZE = 30
        private const val AGENT_RELOAD_DURATION_SEC = 1.20f
        private const val AGENT_KAMEHAMEHA_TOTAL_LETTERS = 300
        private const val AGENT_KAMEHAMEHA_DURATION_SEC = 5.0f
        private const val AGENT_KAMEHAMEHA_COOLDOWN_SEC = 22.0f
        private const val AGENT_KAMEHAMEHA_ENERGY_MAX = 12
        private const val AGENT_BGM_VOLUME = 0.36f
        private val RETRO_BGM_TRACKS = listOf(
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
        private const val RAPID_FIRE_INTERVAL_MS = 68L
        private const val RAPID_HUD_UPDATE_MS = 120L
        private const val SAMPLE_RAPID_BURST_COUNT = 12
        private const val MAX_BURST_WORDS = 15
        private const val WORD_BURST_STAGGER_MS = 115L
        private const val MAX_ACTIVE_RIPPLES = 8
        private const val GROW_DURATION_SEC = 0.45f
        private const val LAUNCH_START_SCALE = 0.18f
        private const val RAPID_GROW_DURATION_SEC = 0.14f
        private const val RAPID_LAUNCH_START_SCALE = 0.32f
        private const val SHOCKWAVE_DURATION_SEC = 0.38f
        private const val ZERO_G_CRUISE_SPEED_MPS = 0.22f
        private const val RAPID_CRUISE_SPEED_MPS = 0.42f
        private const val SWATTER_RADIUS_M = 0.085f
        private const val SWATTER_COOLDOWN_MS = 135L
        private const val MAX_SWAT_SPEED_MPS = 4.0f
        private const val HEAD_SAFE_RADIUS_M = 0.46f
        private val HEAD_CENTER = Vector3(0f, 1.50f, 0f)
        private const val MOUTH_DOWN_OFFSET_M = 0.20f
        private const val MOUTH_FORWARD_OFFSET_M = 0.32f
        private const val BODY_BOUNCE_COOLDOWN_MS = 260L
        private const val GLOBAL_CHIME_COOLDOWN_MS = 150L

        private val ALPHABET_LETTERS = ('A'..'Z').map { it.toString() }

        private val COLOR_GOLD_GLOW = Color4(0.88f, 0.64f, 0.22f, 1f)
        private val COLOR_MINT_GLOW = Color4(0.30f, 0.92f, 0.68f, 1f)
        private val COLOR_CYAN_GLOW = Color4(0.28f, 0.84f, 0.98f, 1f)

        private val RAPID_LETTER_GEOM_STYLE = Text3DStyle(
            textSizePx = 88f,
            depthMeters = 0.032f,
            scaleMeters = 0.00145f,
            lowPolyFlatSides = true,
        )

        private val RAINBOW_RGB_PALETTE = listOf(
            Triple(0.90f, 0.06f, 0.08f), // Ruby Red
            Triple(0.96f, 0.32f, 0.02f), // Blaze Orange
            Triple(0.98f, 0.78f, 0.06f), // Imperial Gold
            Triple(0.04f, 0.76f, 0.18f), // Emerald Green
            Triple(0.02f, 0.74f, 0.56f), // Jade Mint
            Triple(0.00f, 0.68f, 0.88f), // Deep Cyan
            Triple(0.06f, 0.28f, 0.94f), // Royal Azure
            Triple(0.56f, 0.16f, 0.94f), // Deep Violet
            Triple(0.92f, 0.10f, 0.62f), // Neon Magenta
            Triple(0.94f, 0.22f, 0.54f), // Rose Ruby
        )

        private val SAMPLE_FALLBACK_WORDS = listOf("Apple", "spark", "luminous", "orbit", "gravity")
        private val SAMPLE_PHRASES = listOf(
            "float in zero gravity",
            "catch the glowing word",
            "speak fast and swat",
            "space station drift",
        )
    }
}
