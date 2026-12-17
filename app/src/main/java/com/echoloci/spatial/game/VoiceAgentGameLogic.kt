package com.echoloci.spatial.game

import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.scene.AlphabetRosterMeta
import kotlin.math.abs
import kotlin.random.Random

data class AerialPortalSpawn(
    val azimuthDeg: Float,
    val distanceM: Float,
    val heightOffsetM: Float,
)

enum class AgentHeightTier {
    LOW,
    MID,
    HIGH,
}

data class BalancedHeightSpawn(
    val tier: AgentHeightTier,
    val heightOffsetM: Float,
)

data class OffscreenRadarSummary(
    val leftCount: Int,
    val rightCount: Int,
    val behindCount: Int,
)

enum class AgentFormationKind(val labelZh: String) {
    HORIZONTAL_LINE("水平一字阵"),
    FLANK_PINCER("左右包抄翼"),
    V_SPEARHEAD("V 字先锋队"),
    VERTICAL_COLUMN("三层阶梯塔"),
    DIAGONAL_CASCADE("斜线梯队"),
    SEMICIRCLE_RING("半圆包围环"),
    ZIGZAG_WAVE("波浪交错阵"),
    TWIN_PORTAL_STREAM("双门连出纵队"),
    HIGH_DIVE_SQUAD("高空俯冲队"),
    CROWN_ARC("天穹拱形阵"),
}

enum class AgentMovementPattern {
    STATIONARY_TURRET,
    ARC_STRAFE,
    FIGURE_EIGHT_PATROL,
    STEADY_ADVANCE,
}

enum class AgentProjectileType {
    LASER_BOLT,
    SPREAD_FAN,
    HOMING_MISSILE,
}

enum class AgentEnemyRole(val labelZh: String, val preferredProjectile: AgentProjectileType) {
    STRIKER("突击使魔", AgentProjectileType.LASER_BOLT),
    BARRAGER("炮台使魔", AgentProjectileType.SPREAD_FAN),
    SEEKER("追踪使魔", AgentProjectileType.HOMING_MISSILE),
}

data class AgentWordCard(
    val word: String,
    val meaningZh: String,
    val initialLetter: Char,
)

data class AgentWordCardSnapshot(
    val card: AgentWordCard,
    val remainingRotateFraction: Float,
)

data class AgentUltimatePhrase(
    val phrase: String,
    val meaningZh: String,
)

data class FormationSlot(
    val azimuthDeg: Float,
    val distanceM: Float,
    val heightOffsetM: Float,
    val tier: AgentHeightTier,
    val movementPattern: AgentMovementPattern,
    val patternPhaseOffset: Float,
    val spawnDelaySec: Float = 0f,
)

data class WaveFormationPlan(
    val kind: AgentFormationKind,
    val slots: List<FormationSlot>,
)

enum class StageEventKind {
    MOB_WAVE,
    MID_BOSS,
    FINAL_BOSS,
}

data class StageTimelineEvent(
    val triggerTimeSec: Float,
    val kind: StageEventKind,
    val count: Int,
)

data class StageStepResult(
    val mobsToSpawn: Int = 0,
    val bossesToSpawn: Int = 0,
    val bossKind: StageEventKind? = null,
    val stageCleared: Int? = null,
    val timelinePausedForBoss: Boolean = false,
)

sealed class WordHitResult {
    data class Immune(val expectedLetter: Char) : WordHitResult()

    data class Hit(
        val matchedWord: String,
        val isNewWord: Boolean,
        val newCombo: Int,
        val damage: Int,
        val scoreMultiplier: Float,
    ) : WordHitResult()
}

/**
 * Timed stage timeline controller with Mid-Boss pause/resume and Final-Boss / Double-Boss progression.
 */
class AgentStageScheduler(startStage: Int = 1) {
    var stage: Int = startStage.coerceAtLeast(1)
        private set
    var stageElapsedSec: Float = 0f
        private set
    var timelinePausedForBoss: Boolean = false
        private set
    var activeBossPhase: StageEventKind? = null
        private set
    var finalBossSpawned: Boolean = false
        private set

    private var timeline: List<StageTimelineEvent> = emptyList()
    private var nextEventIdx: Int = 0

    init {
        reset(startStage)
    }

    fun reset(startStage: Int = 1) {
        stage = startStage.coerceAtLeast(1)
        stageElapsedSec = 0f
        timelinePausedForBoss = false
        activeBossPhase = null
        finalBossSpawned = false
        timeline = VoiceAgentGameLogic.buildStageTimeline(stage)
        nextEventIdx = 0
    }

    fun step(
        dtSec: Float,
        activeMobCount: Int,
        activeBossCount: Int,
    ): StageStepResult {
        val dt = dtSec.coerceIn(0f, 0.25f)

        if (timelinePausedForBoss) {
            if (activeBossCount <= 0) {
                if (finalBossSpawned) {
                    if (activeMobCount <= 0) {
                        val cleared = stage
                        reset(stage + 1)
                        return StageStepResult(stageCleared = cleared)
                    }
                } else {
                    timelinePausedForBoss = false
                    activeBossPhase = null
                }
            }
            return StageStepResult(timelinePausedForBoss = timelinePausedForBoss)
        }

        stageElapsedSec += dt

        var mobsToSpawn = 0
        var bossesToSpawn = 0
        var triggeredBossKind: StageEventKind? = null

        while (nextEventIdx < timeline.size && timeline[nextEventIdx].triggerTimeSec <= stageElapsedSec) {
            val ev = timeline[nextEventIdx++]
            when (ev.kind) {
                StageEventKind.MOB_WAVE -> {
                    mobsToSpawn += ev.count
                }
                StageEventKind.MID_BOSS,
                StageEventKind.FINAL_BOSS -> {
                    bossesToSpawn = ev.count
                    triggeredBossKind = ev.kind
                    timelinePausedForBoss = true
                    activeBossPhase = ev.kind
                    if (ev.kind == StageEventKind.FINAL_BOSS) {
                        finalBossSpawned = true
                    }
                    break
                }
            }
        }

        val maxMobs = VoiceAgentGameLogic.maxConcurrentMobsForStage(stage)
        val allowedMobs = (maxMobs - activeMobCount).coerceAtLeast(0)
        val clampedMobs = mobsToSpawn.coerceAtMost(allowedMobs)

        return StageStepResult(
            mobsToSpawn = clampedMobs,
            bossesToSpawn = bossesToSpawn,
            bossKind = triggeredBossKind,
            timelinePausedForBoss = timelinePausedForBoss,
        )
    }
}

/**
 * Pure-Kotlin rules for redesigned 言灵特工 (`MagicPlayKind.AGENT`):
 * - 26 uppercase letter monsters spawning on a timed stage schedule
 * - Mid-Boss (~60s) pauses the stage timer until defeated; Final-Boss (~120s) unlocks Double-Bosses in Stage 2+
 * - Mouth-aimed word bullets must start with the target monster's letter
 * - Unique new words build Combo: +1 damage every 20 Combo up to 3 damage at 40 Combo; 40+ boosts score multiplier only
 */
object VoiceAgentGameLogic {

    private val TAG_REGEX = Regex("""<\|[^|>]*\|>""")
    private val WORD_TOKEN_REGEX = Regex("""[a-z]{2,}""")
    private val POS_PREFIX_REGEX =
        Regex("""(?i)\b(?:adj|adv|prep|conj|pron|interj|aux|abbr|num|art|int|vt|vi|pl|ad|n|v|a)\s*\.\s*""")
    private val BRACKET_NOTE_REGEX = Regex("""[〔（(\[【][^〕）)\]】]*[〕）)\]】]""")
    private val MEANING_SPLIT_REGEX = Regex("""[；;，,、/|]+""")
    private const val CLEAN_EDGE_PUNCT = ".,!?;:'\"…·。，、！？：；"

    private val FALLBACK_WORDS_AZ: Map<Char, String> = mapOf(
        'a' to "astral", 'b' to "beacon", 'c' to "comet", 'd' to "dragon",
        'e' to "eclipse", 'f' to "falcon", 'g' to "galaxy", 'h' to "horizon",
        'i' to "ignite", 'j' to "javelin", 'k' to "knight", 'l' to "laser",
        'm' to "meteor", 'n' to "nebula", 'o' to "orbit", 'p' to "photon",
        'q' to "quasar", 'r' to "rocket", 's' to "spark", 't' to "thunder",
        'u' to "utopia", 'v' to "vortex", 'w' to "warden", 'x' to "xenon",
        'y' to "yield", 'z' to "zenith",
    )

    fun extractCandidateWords(rawText: String): List<String> {
        val stripped = TAG_REGEX.replace(rawText, " ").lowercase()
        val seen = LinkedHashSet<String>()
        for (match in WORD_TOKEN_REGEX.findAll(stripped)) {
            seen.add(match.value)
        }
        return seen.toList()
    }

    fun matchesMonsterInitial(word: String, monsterLetter: Char): Boolean {
        val first = word.trim().firstOrNull { it.isLetter() }?.lowercaseChar() ?: return false
        return first == monsterLetter.lowercaseChar()
    }

    /**
     * +1 damage every 20 Combo, capped at 3 damage when Combo >= 40.
     * 0..19 -> 1, 20..39 -> 2, 40+ -> 3.
     */
    fun computeComboDamage(combo: Int): Int =
        1 + (combo.coerceAtLeast(0) / 20).coerceAtMost(2)

    /**
     * Score multiplier keeps scaling past 40 Combo even after damage caps at 3.
     */
    fun computeScoreMultiplier(combo: Int): Float =
        1.0f + combo.coerceAtLeast(0) * 0.1f

    fun evaluateWordHit(
        spokenWords: List<String>,
        monsterLetter: Char,
        usedWords: MutableSet<String>,
        currentCombo: Int,
    ): WordHitResult {
        val matching = spokenWords.filter { matchesMonsterInitial(it, monsterLetter) }
        if (matching.isEmpty()) {
            return WordHitResult.Immune(monsterLetter.uppercaseChar())
        }
        val unusedWord = matching.firstOrNull { it !in usedWords }
        if (unusedWord != null) {
            usedWords.add(unusedWord)
            val nextCombo = currentCombo.coerceAtLeast(0) + 1
            return WordHitResult.Hit(
                matchedWord = unusedWord,
                isNewWord = true,
                newCombo = nextCombo,
                damage = computeComboDamage(nextCombo),
                scoreMultiplier = computeScoreMultiplier(nextCombo),
            )
        }
        return WordHitResult.Hit(
            matchedWord = matching.first(),
            isNewWord = false,
            newCombo = 0,
            damage = 1,
            scoreMultiplier = 1.0f,
        )
    }

    fun maxConcurrentMobsForStage(stage: Int): Int =
        (4 + (stage.coerceAtLeast(1) - 1)).coerceAtMost(10)

    fun mobHpForStage(stage: Int): Int =
        (8 + (stage.coerceAtLeast(1) - 1) * 3).coerceAtMost(28)

    fun eliteHpForStage(stage: Int): Int =
        (14 + (stage.coerceAtLeast(1) - 1) * 5).coerceAtMost(44)

    fun eliteChanceForStage(stage: Int): Float = when (stage.coerceAtLeast(1)) {
        1 -> 0.22f
        2 -> 0.26f
        3 -> 0.30f
        4 -> 0.35f
        else -> 0.40f
    }

    /** Infrequent timed airborne ammo crate interval (seconds); primary ammo source is killing Golden Elites. */
    fun airdropIntervalSecForStage(stage: Int): Float =
        (48.0f - (stage.coerceAtLeast(1) - 1) * 2.5f).coerceAtLeast(34.0f)

    fun bossHpForStage(stage: Int, isDoubleBoss: Boolean): Int {
        val s = stage.coerceAtLeast(1)
        return if (isDoubleBoss) {
            (26 + (s - 1) * 6).coerceAtMost(64)
        } else {
            (36 + (s - 1) * 8).coerceAtMost(88)
        }
    }

    fun mobSpeedForStage(stage: Int): Float =
        (0.11f + (stage.coerceAtLeast(1) - 1) * 0.018f).coerceAtMost(0.24f)

    fun bossSpeedForStage(stage: Int): Float =
        (0.07f + (stage.coerceAtLeast(1) - 1) * 0.012f).coerceAtMost(0.14f)

    /**
     * Picks one of 10 choreographed Gundam-MR-style spawn formations (avoiding back-to-back repeats)
     * and generates ordered [FormationSlot]s with optional staggered portal opening delays.
     */
    fun buildWaveFormationPlan(
        count: Int,
        waveIndex: Int,
        stage: Int = 1,
        previousKind: AgentFormationKind? = null,
        random: Random = Random.Default,
    ): WaveFormationPlan {
        val s = stage.coerceAtLeast(1)
        val n = count.coerceIn(1, 5)
        val pool = if (s <= 1) {
            listOf(
                AgentFormationKind.HORIZONTAL_LINE,
                AgentFormationKind.FLANK_PINCER,
                AgentFormationKind.V_SPEARHEAD,
                AgentFormationKind.VERTICAL_COLUMN,
                AgentFormationKind.DIAGONAL_CASCADE,
            )
        } else {
            AgentFormationKind.entries
        }
        val candidates = pool.filter { it != previousKind }.ifEmpty { pool }
        val kind = if (waveIndex == 0 && s == 1) {
            AgentFormationKind.HORIZONTAL_LINE
        } else {
            candidates[random.nextInt(candidates.size)]
        }

        val centerAzimuth = if (waveIndex == 0) {
            0f
        } else {
            val sectorOffsets = floatArrayOf(-24f, 0f, 24f, -14f, 14f)
            sectorOffsets[random.nextInt(sectorOffsets.size)]
        }
        val baseDist = 3.20f + (s % 2) * 0.28f
        val sharedPhase = waveIndex * 1.15f
        val mirror = if (random.nextBoolean()) 1f else -1f

        val out = ArrayList<FormationSlot>(n)
        when (kind) {
            AgentFormationKind.HORIZONTAL_LINE -> {
                val tier = AgentHeightTier.entries[waveIndex % AgentHeightTier.entries.size]
                val yOff = when (tier) {
                    AgentHeightTier.LOW -> -0.36f
                    AgentHeightTier.MID -> 0.02f
                    AgentHeightTier.HIGH -> 0.30f
                }
                val pattern = if (random.nextBoolean()) {
                    AgentMovementPattern.STATIONARY_TURRET
                } else {
                    AgentMovementPattern.ARC_STRAFE
                }
                val stepDeg = if (n >= 3) 24f else 28f
                for (i in 0 until n) {
                    val idxShift = i - (n - 1) * 0.5f
                    out.add(
                        FormationSlot(
                            azimuthDeg = (centerAzimuth + idxShift * stepDeg).coerceIn(-75f, 75f),
                            distanceM = baseDist,
                            heightOffsetM = yOff,
                            tier = tier,
                            movementPattern = pattern,
                            patternPhaseOffset = sharedPhase,
                            spawnDelaySec = 0f,
                        ),
                    )
                }
            }
            AgentFormationKind.FLANK_PINCER -> {
                for (i in 0 until n) {
                    val side = if (i % 2 == 0) -1f else 1f
                    val ring = i / 2
                    val az = (centerAzimuth * 0.25f + side * (42f + ring * 12f)).coerceIn(-78f, 78f)
                    val tier = if (i % 2 == 0) AgentHeightTier.MID else AgentHeightTier.LOW
                    val yOff = if (i % 2 == 0) 0.08f else -0.34f
                    out.add(
                        FormationSlot(
                            azimuthDeg = az,
                            distanceM = baseDist + ring * 0.25f,
                            heightOffsetM = yOff,
                            tier = tier,
                            movementPattern = AgentMovementPattern.ARC_STRAFE,
                            patternPhaseOffset = sharedPhase + ring * 0.4f,
                            spawnDelaySec = ring * 0.35f,
                        ),
                    )
                }
            }
            AgentFormationKind.V_SPEARHEAD -> {
                for (i in 0 until n) {
                    val idxShift = i - (n - 1) * 0.5f
                    val absShift = abs(idxShift)
                    val az = (centerAzimuth + idxShift * 22f).coerceIn(-75f, 75f)
                    val dist = baseDist - 0.15f + absShift * 0.36f
                    val yOff = (-0.24f + absShift * 0.24f).coerceIn(-0.45f, 0.36f)
                    val tier = when {
                        yOff < -0.20f -> AgentHeightTier.LOW
                        yOff > 0.15f -> AgentHeightTier.HIGH
                        else -> AgentHeightTier.MID
                    }
                    out.add(
                        FormationSlot(
                            azimuthDeg = az,
                            distanceM = dist,
                            heightOffsetM = yOff,
                            tier = tier,
                            movementPattern = AgentMovementPattern.STEADY_ADVANCE,
                            patternPhaseOffset = sharedPhase,
                            spawnDelaySec = absShift * 0.18f,
                        ),
                    )
                }
            }
            AgentFormationKind.VERTICAL_COLUMN -> {
                val tiers = listOf(AgentHeightTier.LOW, AgentHeightTier.MID, AgentHeightTier.HIGH)
                val yOffsets = floatArrayOf(-0.42f, 0.0f, 0.34f)
                for (i in 0 until n) {
                    val tIdx = i % 3
                    val azJitter = (i - (n - 1) * 0.5f) * 6f
                    out.add(
                        FormationSlot(
                            azimuthDeg = (centerAzimuth + azJitter).coerceIn(-70f, 70f),
                            distanceM = baseDist + (i / 3) * 0.28f,
                            heightOffsetM = yOffsets[tIdx],
                            tier = tiers[tIdx],
                            movementPattern = AgentMovementPattern.STATIONARY_TURRET,
                            patternPhaseOffset = sharedPhase + tIdx * 0.35f,
                            spawnDelaySec = i * 0.35f,
                        ),
                    )
                }
            }
            AgentFormationKind.DIAGONAL_CASCADE -> {
                for (i in 0 until n) {
                    val frac = if (n == 1) 0f else (i.toFloat() / (n - 1).toFloat()) * 2f - 1f
                    val az = (centerAzimuth + frac * 34f * mirror).coerceIn(-75f, 75f)
                    val yOff = (0.34f - (i.toFloat() / maxOf(1, n - 1).toFloat()) * 0.72f).coerceIn(-0.44f, 0.36f)
                    val tier = when {
                        yOff < -0.20f -> AgentHeightTier.LOW
                        yOff > 0.15f -> AgentHeightTier.HIGH
                        else -> AgentHeightTier.MID
                    }
                    out.add(
                        FormationSlot(
                            azimuthDeg = az,
                            distanceM = baseDist,
                            heightOffsetM = yOff,
                            tier = tier,
                            movementPattern = AgentMovementPattern.FIGURE_EIGHT_PATROL,
                            patternPhaseOffset = sharedPhase + i * 0.25f,
                            spawnDelaySec = i * 0.30f,
                        ),
                    )
                }
            }
            AgentFormationKind.SEMICIRCLE_RING -> {
                for (i in 0 until n) {
                    val frac = if (n == 1) 0f else (i.toFloat() / (n - 1).toFloat()) * 2f - 1f
                    val az = (frac * 62f).coerceIn(-72f, 72f)
                    out.add(
                        FormationSlot(
                            azimuthDeg = az,
                            distanceM = baseDist + 0.15f,
                            heightOffsetM = 0.02f,
                            tier = AgentHeightTier.MID,
                            movementPattern = AgentMovementPattern.ARC_STRAFE,
                            patternPhaseOffset = sharedPhase,
                            spawnDelaySec = i * 0.12f,
                        ),
                    )
                }
            }
            AgentFormationKind.ZIGZAG_WAVE -> {
                val stepDeg = if (n >= 4) 24f else 28f
                for (i in 0 until n) {
                    val idxShift = i - (n - 1) * 0.5f
                    val isHigh = i % 2 == 0
                    out.add(
                        FormationSlot(
                            azimuthDeg = (centerAzimuth + idxShift * stepDeg).coerceIn(-75f, 75f),
                            distanceM = baseDist,
                            heightOffsetM = if (isHigh) 0.30f else -0.36f,
                            tier = if (isHigh) AgentHeightTier.HIGH else AgentHeightTier.LOW,
                            movementPattern = AgentMovementPattern.FIGURE_EIGHT_PATROL,
                            patternPhaseOffset = sharedPhase + (if (isHigh) 0f else 1.57f),
                            spawnDelaySec = i * 0.16f,
                        ),
                    )
                }
            }
            AgentFormationKind.TWIN_PORTAL_STREAM -> {
                val leftAz = (centerAzimuth * 0.2f - 34f).coerceIn(-70f, -16f)
                val rightAz = (centerAzimuth * 0.2f + 34f).coerceIn(16f, 70f)
                for (i in 0 until n) {
                    val isLeft = i % 2 == 0
                    val wavePair = i / 2
                    out.add(
                        FormationSlot(
                            azimuthDeg = if (isLeft) leftAz else rightAz,
                            distanceM = baseDist + 0.10f,
                            heightOffsetM = if (isLeft) -0.10f else 0.14f,
                            tier = AgentHeightTier.MID,
                            movementPattern = AgentMovementPattern.STEADY_ADVANCE,
                            patternPhaseOffset = sharedPhase + wavePair * 0.5f,
                            spawnDelaySec = wavePair * 0.65f,
                        ),
                    )
                }
            }
            AgentFormationKind.HIGH_DIVE_SQUAD -> {
                val stepDeg = 26f
                for (i in 0 until n) {
                    val idxShift = i - (n - 1) * 0.5f
                    out.add(
                        FormationSlot(
                            azimuthDeg = (centerAzimuth + idxShift * stepDeg).coerceIn(-72f, 72f),
                            distanceM = baseDist + 0.20f,
                            heightOffsetM = 0.34f,
                            tier = AgentHeightTier.HIGH,
                            movementPattern = AgentMovementPattern.STEADY_ADVANCE,
                            patternPhaseOffset = sharedPhase,
                            spawnDelaySec = 0f,
                        ),
                    )
                }
            }
            AgentFormationKind.CROWN_ARC -> {
                val pattern = if (random.nextBoolean()) {
                    AgentMovementPattern.STATIONARY_TURRET
                } else {
                    AgentMovementPattern.ARC_STRAFE
                }
                for (i in 0 until n) {
                    val frac = if (n == 1) 0f else (i.toFloat() / (n - 1).toFloat()) * 2f - 1f // -1..1
                    val az = (centerAzimuth + frac * 46f).coerceIn(-75f, 75f)
                    val archY = (0.34f - (frac * frac) * 0.64f).coerceIn(-0.42f, 0.36f)
                    val tier = when {
                        archY < -0.18f -> AgentHeightTier.LOW
                        archY > 0.16f -> AgentHeightTier.HIGH
                        else -> AgentHeightTier.MID
                    }
                    out.add(
                        FormationSlot(
                            azimuthDeg = az,
                            distanceM = baseDist,
                            heightOffsetM = archY,
                            tier = tier,
                            movementPattern = pattern,
                            patternPhaseOffset = sharedPhase,
                            spawnDelaySec = abs(frac) * 0.22f,
                        ),
                    )
                }
            }
        }
        return WaveFormationPlan(kind = kind, slots = out)
    }

    fun buildWaveFormation(
        count: Int,
        waveIndex: Int,
        stage: Int = 1,
        random: Random = Random.Default,
    ): List<FormationSlot> = buildWaveFormationPlan(
        count = count,
        waveIndex = waveIndex,
        stage = stage,
        previousKind = null,
        random = random,
    ).slots

    fun buildStageTimeline(stage: Int): List<StageTimelineEvent> {
        val s = stage.coerceAtLeast(1)
        val intervalScale = (1.0f - (s - 1) * 0.12f).coerceAtLeast(0.50f)
        val extraPerWave = if (s >= 3) 1 else 0
        val events = ArrayList<StageTimelineEvent>()

        // First half (0s .. 60s): spawns speed up as stage increases
        val baseFirstHalfStep = 10.5f * intervalScale
        events.add(StageTimelineEvent(0.8f, StageEventKind.MOB_WAVE, 1 + extraPerWave))
        var t = 0.8f + baseFirstHalfStep
        var waveIdx = 1
        while (t < 56.5f) {
            val count = (if (waveIdx % 3 == 0) 3 else 2) + extraPerWave
            events.add(StageTimelineEvent(t, StageEventKind.MOB_WAVE, count))
            t += baseFirstHalfStep * (if (waveIdx % 2 == 0) 0.92f else 1.04f)
            waveIdx++
        }

        // Mid-Boss around 60s (pauses stage timer until defeated)
        val midBossCount = if (s >= 3) 2 else 1
        events.add(StageTimelineEvent(60.0f, StageEventKind.MID_BOSS, midBossCount))

        // Second half (60s .. 120s, runs only after Mid-Boss is defeated)
        val baseSecondHalfStep = 9.0f * intervalScale
        var t2 = 63.0f
        var waveIdx2 = 0
        while (t2 < 116.5f) {
            val count = (if (waveIdx2 % 2 == 1) 3 else 2) + extraPerWave
            events.add(StageTimelineEvent(t2, StageEventKind.MOB_WAVE, count))
            t2 += baseSecondHalfStep
            waveIdx2++
        }

        // Final-Boss around 120s (Stage 1: single Boss; Stage 2+: Double Boss!)
        val finalBossCount = if (s >= 2) 2 else 1
        events.add(StageTimelineEvent(120.0f, StageEventKind.FINAL_BOSS, finalBossCount))
        return events
    }

    fun computeScatterOffsetsDeg(
        count: Int,
        maxYawSpreadDeg: Float,
        maxPitchSpreadDeg: Float,
        random: Random = Random.Default,
    ): List<Pair<Float, Float>> {
        val n = count.coerceAtLeast(1)
        if (n == 1) {
            val yawJitter = (random.nextFloat() - 0.5f) * maxYawSpreadDeg * 0.6f
            val pitchJitter = (random.nextFloat() - 0.5f) * maxPitchSpreadDeg * 0.6f
            return listOf(yawJitter to pitchJitter)
        }
        val out = ArrayList<Pair<Float, Float>>(n)
        for (i in 0 until n) {
            val frac = (i.toFloat() / (n - 1).toFloat()) * 2f - 1f // -1..+1
            val yaw = frac * maxYawSpreadDeg + (random.nextFloat() - 0.5f) * (maxYawSpreadDeg * 0.25f)
            val pitch = (random.nextFloat() - 0.5f) * 2f * maxPitchSpreadDeg
            out.add(yaw to pitch)
        }
        return out
    }

    fun fallbackWordForLetter(letter: Char): String =
        FALLBACK_WORDS_AZ[letter.lowercaseChar()] ?: "spark"

    fun buildShuffledWordDeck(
        bookWords: List<WordEntry>,
        random: Random = Random.Default,
    ): MutableList<WordEntry> =
        VoiceDefenseWordSelector.buildRandomizedDefenseDeck(bookWords, random).toMutableList()

    fun pickNextRandomLetter(
        activeLetters: Set<Char>,
        letterBag: MutableList<Char>,
        random: Random = Random.Default,
    ): Char {
        if (letterBag.isEmpty()) {
            letterBag.addAll(('a'..'z').shuffled(random))
        }
        var idx = letterBag.indexOfFirst { it !in activeLetters }
        if (idx < 0) {
            letterBag.clear()
            letterBag.addAll(('a'..'z').shuffled(random))
            idx = letterBag.indexOfFirst { it !in activeLetters }
        }
        val removeAt = if (idx >= 0) idx else 0
        return letterBag.removeAt(removeAt)
    }

    fun pickAttackWordForLetter(
        letter: Char?,
        deck: List<WordEntry>,
        usedWordIds: MutableSet<String>,
        random: Random = Random.Default,
    ): WordEntry? {
        val valid = deck.filter { it.word.isNotBlank() && it.meaningZh.isNotBlank() }
        if (valid.isEmpty()) return null

        val normalizedLetter = letter?.lowercaseChar()
        val pool = if (normalizedLetter != null && normalizedLetter in 'a'..'z') {
            val matching = valid.filter { AlphabetRosterMeta.extractInitialLetter(it.word) == normalizedLetter }
            matching.ifEmpty { valid }
        } else {
            valid
        }

        val unused = pool.filter { it.id !in usedWordIds }
        val candidates = if (unused.isNotEmpty()) {
            unused
        } else {
            for (entry in pool) {
                usedWordIds.remove(entry.id)
            }
            pool
        }
        val chosen = candidates[random.nextInt(candidates.size)]
        usedWordIds.add(chosen.id)
        return chosen
    }

    fun shouldSpawnBoss(
        kills: Int,
        nextBossKillThreshold: Int,
        hasActiveBoss: Boolean,
    ): Boolean = !hasActiveBoss && kills >= nextBossKillThreshold

    fun advanceBossKillThreshold(
        currentThreshold: Int,
        kills: Int,
        interval: Int = 5,
    ): Int = maxOf(currentThreshold + interval, ((kills / interval) + 1) * interval)

    fun cleanWordMeaningFor3D(
        meaningZh: String,
        maxChars: Int = 5,
    ): String {
        val noBrackets = BRACKET_NOTE_REGEX.replace(meaningZh, " ")
        val noPos = POS_PREFIX_REGEX.replace(noBrackets, " ")
        val parts = noPos.split(MEANING_SPLIT_REGEX)
        for (raw in parts) {
            val cleaned = raw.trim { ch -> ch.isWhitespace() || ch in CLEAN_EDGE_PUNCT }
            if (cleaned.isNotEmpty()) {
                return cleaned.take(maxChars.coerceAtLeast(1))
            }
        }
        return ""
    }

    fun resolveAgentEnemyDisplayText(entry: WordEntry): String {
        val cleanMeaning = cleanWordMeaningFor3D(entry.meaningZh)
        if (cleanMeaning.isNotEmpty()) return cleanMeaning
        return entry.word.trim().ifEmpty { "FIRE" }
    }

    fun pickAerialPortalSpawn(
        existingAzimuthsDeg: List<Float>,
        random: Random = Random.Default,
        minDistanceM: Float = 2.25f,
        distanceSpanM: Float = 1.00f,
    ): AerialPortalSpawn {
        val azimuthDeg = if (existingAzimuthsDeg.isEmpty()) {
            (random.nextFloat() - 0.5f) * 90f // First portal opens in front arc [-45°, +45°]
        } else {
            var bestAzimuth = (random.nextFloat() - 0.5f) * 360f
            var bestMinSep = -1f
            for (attempt in 0 until 16) {
                val cand = (random.nextFloat() - 0.5f) * 360f
                var minSep = 180f
                for (existing in existingAzimuthsDeg) {
                    val d = angularDistanceDeg(cand, existing)
                    if (d < minSep) minSep = d
                }
                if (minSep >= 55f) {
                    bestAzimuth = cand
                    break
                }
                if (minSep > bestMinSep) {
                    bestMinSep = minSep
                    bestAzimuth = cand
                }
            }
            bestAzimuth
        }
        val distanceM = minDistanceM + random.nextFloat() * distanceSpanM
        val heightOffsetM = 0.18f + random.nextFloat() * 0.72f
        return AerialPortalSpawn(
            azimuthDeg = azimuthDeg,
            distanceM = distanceM,
            heightOffsetM = heightOffsetM,
        )
    }

    fun angularDistanceDeg(a: Float, b: Float): Float {
        var diff = abs((a - b) % 360f)
        if (diff > 180f) diff = 360f - diff
        return diff
    }

    fun pickBalancedHeightOffset(
        existingTiers: List<AgentHeightTier>,
        isBoss: Boolean,
        random: Random = Random.Default,
    ): BalancedHeightSpawn {
        if (isBoss) {
            return BalancedHeightSpawn(
                tier = AgentHeightTier.MID,
                heightOffsetM = -0.22f + random.nextFloat() * 0.27f,
            )
        }
        val counts = AgentHeightTier.entries.associateWith { tier ->
            existingTiers.count { it == tier }
        }
        val minCount = counts.values.minOrNull() ?: 0
        val leastPopulated = AgentHeightTier.entries.filter { (counts[it] ?: 0) == minCount }
        val chosenTier = leastPopulated[random.nextInt(leastPopulated.size)]
        val offset = when (chosenTier) {
            AgentHeightTier.LOW -> -0.55f + random.nextFloat() * 0.25f
            AgentHeightTier.MID -> -0.12f + random.nextFloat() * 0.24f
            AgentHeightTier.HIGH -> 0.22f + random.nextFloat() * 0.18f
        }
        return BalancedHeightSpawn(tier = chosenTier, heightOffsetM = offset)
    }

    fun computeAgentRank(
        score: Int,
        maxCombo: Int,
        uniqueWords: Int,
        stage: Int,
    ): String = when {
        score >= 8000 || (stage >= 3 && maxCombo >= 30) || uniqueWords >= 45 -> "S"
        score >= 4000 || stage >= 2 || maxCombo >= 20 || uniqueWords >= 25 -> "A"
        score >= 1500 || maxCombo >= 8 || uniqueWords >= 10 -> "B"
        else -> "C"
    }

    /**
     * Classifies enemies outside the front FOV into left, right, and behind threat counts.
     * [relativeYawDegs] uses signed angles in [-180, +180]: negative = left, positive = right.
     */
    fun computeOffscreenRadar(
        relativeYawDegs: List<Float>,
        frontHalfFovDeg: Float = 42f,
        behindThresholdDeg: Float = 125f,
    ): OffscreenRadarSummary {
        var left = 0
        var right = 0
        var behind = 0
        for (yaw in relativeYawDegs) {
            val a = abs(yaw)
            when {
                a >= behindThresholdDeg -> behind++
                yaw < -frontHalfFovDeg -> left++
                yaw > frontHalfFovDeg -> right++
            }
        }
        return OffscreenRadarSummary(leftCount = left, rightCount = right, behindCount = behind)
    }

    val DEFAULT_ULTIMATE_PHRASES: List<AgentUltimatePhrase> = listOf(
        AgentUltimatePhrase("light breaks the dark", "光明冲破黑暗"),
        AgentUltimatePhrase("rise with blazing fire", "炽焰升腾"),
        AgentUltimatePhrase("let the storm begin", "让风暴降临"),
        AgentUltimatePhrase("strike like thunder now", "如雷霆般一击"),
        AgentUltimatePhrase("shine beyond the stars", "闪耀于星辰之上"),
        AgentUltimatePhrase("open the magic gate", "开启魔法之门"),
        AgentUltimatePhrase("wind carry my voice", "清风载我言灵"),
        AgentUltimatePhrase("power of the words", "言灵之力"),
    )

    fun stageThemeTitle(stage: Int): String = when (stage.coerceAtLeast(1)) {
        1 -> "空间初袭"
        2 -> "弹幕协奏"
        3 -> "幻影围攻"
        else -> "无尽星海"
    }

    fun pickEnemyRole(
        stage: Int,
        movementPattern: AgentMovementPattern,
        random: Random = Random.Default,
    ): AgentEnemyRole {
        val s = stage.coerceAtLeast(1)
        return when (movementPattern) {
            AgentMovementPattern.STATIONARY_TURRET ->
                if (random.nextFloat() < 0.72f) AgentEnemyRole.BARRAGER else AgentEnemyRole.STRIKER
            AgentMovementPattern.FIGURE_EIGHT_PATROL ->
                if (s >= 2 || random.nextFloat() < 0.45f) AgentEnemyRole.SEEKER else AgentEnemyRole.STRIKER
            AgentMovementPattern.ARC_STRAFE ->
                when {
                    s >= 2 && random.nextFloat() < 0.38f -> AgentEnemyRole.SEEKER
                    random.nextFloat() < 0.45f -> AgentEnemyRole.BARRAGER
                    else -> AgentEnemyRole.STRIKER
                }
            AgentMovementPattern.STEADY_ADVANCE -> AgentEnemyRole.STRIKER
        }
    }

    fun pickEnemyProjectileType(
        isBoss: Boolean,
        stage: Int,
        random: Random = Random.Default,
    ): AgentProjectileType {
        val roll = random.nextFloat()
        return if (isBoss) {
            when {
                roll < 0.35f -> AgentProjectileType.SPREAD_FAN
                roll < 0.72f -> AgentProjectileType.HOMING_MISSILE
                else -> AgentProjectileType.LASER_BOLT
            }
        } else {
            val homingChance = (0.18f + (stage.coerceAtLeast(1) - 1) * 0.06f).coerceAtMost(0.38f)
            val spreadChance = (0.24f + (stage.coerceAtLeast(1) - 1) * 0.04f).coerceAtMost(0.36f)
            when {
                roll < homingChance -> AgentProjectileType.HOMING_MISSILE
                roll < homingChance + spreadChance -> AgentProjectileType.SPREAD_FAN
                else -> AgentProjectileType.LASER_BOLT
            }
        }
    }

    /**
     * Strictly matches a spoken transcript against the currently displayed fixed word cards.
     * Only words present on the active cards can fire the right-palm Word-Card Heavy Cannon.
     */
    fun matchSpokenWordCard(
        rawTranscript: String,
        activeCards: List<AgentWordCard>,
    ): AgentWordCard? {
        if (activeCards.isEmpty()) return null
        val spokenTokens = extractCandidateWords(rawTranscript)
        if (spokenTokens.isEmpty()) return null

        // Exact token match first (prefer latest spoken word if player self-corrected)
        for (token in spokenTokens.asReversed()) {
            val exact = activeCards.firstOrNull { card ->
                card.word.trim().lowercase() == token
            }
            if (exact != null) return exact
        }

        // Mild plural / inflection tolerance (e.g. "dragons" -> "dragon", "running" -> "run")
        for (token in spokenTokens.asReversed()) {
            val fuzzy = activeCards.firstOrNull { card ->
                val target = card.word.trim().lowercase()
                target.length >= 3 && (
                    token == "${target}s" ||
                        token == "${target}es" ||
                        token == "${target}ed" ||
                        target == "${token}s"
                    )
            }
            if (fuzzy != null) return fuzzy
        }
        return null
    }

    private val PHRASE_WORD_REGEX = Regex("""[A-Za-z]+(?:'[A-Za-z]+)?""")
    private val PHRASE_EDGE_PUNCT = " \t\r\n.,!?;:\"“”‘’()[]{}—–-…·"

    /**
     * Extracts all spoken words from an English phrase in order, preserving 1-letter words ("I", "a"),
     * contractions ("don't", "it's"), and repeated words.
     */
    fun extractPhraseWords(rawText: String): List<String> {
        val stripped = TAG_REGEX.replace(rawText, " ")
        return PHRASE_WORD_REGEX.findAll(stripped).map { it.value.lowercase() }.toList()
    }

    /**
     * Checks whether the player spoke the designated Kamehameha ultimate phrase accurately.
     * Requires at least 65% of phrase words (minimum 2 words) to appear in the transcript.
     */
    fun evaluateUltimatePhraseMatch(
        rawTranscript: String,
        targetPhrase: String,
    ): Boolean {
        val targetTokens = extractPhraseWords(targetPhrase)
        if (targetTokens.isEmpty()) return false
        val spokenTokens = extractPhraseWords(rawTranscript).toSet()
        if (spokenTokens.isEmpty()) return false

        var matched = 0
        for (t in targetTokens) {
            val baseT = t.substringBefore('\'')
            if (t in spokenTokens || (baseT.length >= 2 && baseT in spokenTokens) || spokenTokens.any { s ->
                    t.length >= 3 && (s == "${t}s" || s == "${t}ed" || t == "${s}s")
                }
            ) {
                matched++
            }
        }
        val minRequired = if (targetTokens.size <= 2) targetTokens.size else maxOf(2, ((targetTokens.size * 0.65f) + 0.5f).toInt())
        return matched >= minRequired
    }

    /**
     * Picks a complete, grammatically intact English short phrase (3..6 words) with a real sentence
     * Chinese translation from the user's deck examples when available, falling back to curated
     * spell incantations. Never drops 1-letter words/contractions and never substitutes single-word
     * dictionary definitions for sentence translations.
     */
    fun pickUltimatePhrase(
        deck: List<WordEntry>,
        excludePhrase: String? = null,
        random: Random = Random.Default,
    ): AgentUltimatePhrase {
        val fromDeck = deck.mapNotNull { entry ->
            val rawForeign = TAG_REGEX.replace(entry.exampleForeign, " ")
                .replace(Regex("""\s+"""), " ")
                .trim { it in PHRASE_EDGE_PUNCT }
            val rawZh = BRACKET_NOTE_REGEX.replace(entry.exampleZh, "")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (rawForeign.isBlank() || rawZh.isBlank()) return@mapNotNull null
            if (rawForeign.length > 40 || rawZh.length > 26) return@mapNotNull null
            // Reject fragments containing digits, slashes, blanks ("___"), or weird symbols
            if (rawForeign.any { it.isDigit() || it == '_' || it == '/' || it == '(' || it == ')' }) {
                return@mapNotNull null
            }
            val words = extractPhraseWords(rawForeign)
            if (words.size in 3..6) {
                AgentUltimatePhrase(
                    phrase = rawForeign,
                    meaningZh = rawZh,
                )
            } else {
                null
            }
        }
        val pool = (fromDeck + DEFAULT_ULTIMATE_PHRASES).filterNot {
            excludePhrase != null && it.phrase.equals(excludePhrase, ignoreCase = true)
        }.ifEmpty { DEFAULT_ULTIMATE_PHRASES }
        return pool[random.nextInt(pool.size)]
    }

    /**
     * Draws a replacement word card from the deck, preferring words whose initial matches one of
     * the currently active enemy letters on the field and avoiding duplicates on the card bar.
     */
    fun drawNextWordCard(
        deck: List<WordEntry>,
        activeCards: List<AgentWordCard>,
        activeEnemyLetters: Set<Char>,
        usedWords: Set<String>,
        random: Random = Random.Default,
    ): AgentWordCard {
        val existingWords = activeCards.map { it.word.lowercase() }.toSet()
        val eligible = deck.filter { entry ->
            val w = entry.word.trim().lowercase()
            w.length >= 3 && w.all { it in 'a'..'z' } && w !in existingWords
        }
        val unusedMatch = eligible.filter { entry ->
            val w = entry.word.trim().lowercase()
            w !in usedWords && w[0].uppercaseChar() in activeEnemyLetters
        }
        val unusedAny = eligible.filter { it.word.trim().lowercase() !in usedWords }
        val chosen = when {
            unusedMatch.isNotEmpty() -> unusedMatch[random.nextInt(unusedMatch.size)]
            unusedAny.isNotEmpty() -> unusedAny[random.nextInt(unusedAny.size)]
            eligible.isNotEmpty() -> eligible[random.nextInt(eligible.size)]
            else -> null
        }
        if (chosen != null) {
            val cleanW = chosen.word.trim().lowercase()
            return AgentWordCard(
                word = cleanW,
                meaningZh = cleanWordMeaningFor3D(chosen.meaningZh, maxChars = 6),
                initialLetter = cleanW.first().uppercaseChar(),
            )
        }
        val targetLetter = activeEnemyLetters.firstOrNull { ch ->
            activeCards.none { it.initialLetter == ch }
        } ?: ('A' + random.nextInt(26))
        val fallback = fallbackWordForLetter(targetLetter)
        return AgentWordCard(
            word = fallback,
            meaningZh = "言灵词",
            initialLetter = targetLetter,
        )
    }
}

/**
 * Manages up to 3 fixed word cards on screen with gradual refill after consumption
 * and automatic rotation when a card sits unused for too long.
 */
class AgentWordCardManager(
    val maxCards: Int = 3,
    val refillIntervalSec: Float = 12.0f,
    val autoRotateSec: Float = 28.0f,
) {
    private data class CardSlot(
        var card: AgentWordCard,
        var ageSec: Float = 0f,
    )

    private val slots = ArrayList<CardSlot>(maxCards)
    private var refillElapsedSec: Float = 0f

    fun activeCards(): List<AgentWordCard> = slots.map { it.card }

    fun activeCardSnapshots(): List<AgentWordCardSnapshot> = slots.map { slot ->
        AgentWordCardSnapshot(
            card = slot.card,
            remainingRotateFraction = (1f - (slot.ageSec / autoRotateSec)).coerceIn(0f, 1f),
        )
    }

    fun nextRefillRemainingSec(activeRefillIntervalSec: Float = refillIntervalSec): Float =
        if (slots.size >= maxCards) 0f else (activeRefillIntervalSec - refillElapsedSec).coerceAtLeast(0f)

    fun refillAllToMax(
        deck: List<WordEntry>,
        activeEnemyLetters: Set<Char>,
        usedWords: Set<String> = emptySet(),
        random: Random = Random.Default,
    ) {
        while (slots.size < maxCards) {
            val next = VoiceAgentGameLogic.drawNextWordCard(
                deck = deck,
                activeCards = activeCards(),
                activeEnemyLetters = activeEnemyLetters,
                usedWords = usedWords,
                random = random,
            )
            slots.add(CardSlot(card = next, ageSec = 0f))
        }
        refillElapsedSec = 0f
    }

    fun reset(
        deck: List<WordEntry>,
        activeEnemyLetters: Set<Char>,
        usedWords: Set<String> = emptySet(),
        random: Random = Random.Default,
    ) {
        slots.clear()
        refillElapsedSec = 0f
        repeat(maxCards) {
            val next = VoiceAgentGameLogic.drawNextWordCard(
                deck = deck,
                activeCards = activeCards(),
                activeEnemyLetters = activeEnemyLetters,
                usedWords = usedWords,
                random = random,
            )
            slots.add(CardSlot(card = next, ageSec = 0f))
        }
    }

    fun consumeMatchedCard(rawTranscript: String): AgentWordCard? {
        val matched = VoiceAgentGameLogic.matchSpokenWordCard(rawTranscript, activeCards()) ?: return null
        val idx = slots.indexOfFirst { it.card.word.equals(matched.word, ignoreCase = true) }
        if (idx >= 0) {
            val wasFull = slots.size >= maxCards
            slots.removeAt(idx)
            if (wasFull) {
                refillElapsedSec = 0f
            }
        }
        return matched
    }

    /**
     * Advances card lifetimes and gradual refill timer. Returns true when cards changed.
     */
    fun step(
        dtSec: Float,
        deck: List<WordEntry>,
        activeEnemyLetters: Set<Char>,
        usedWords: Set<String>,
        activeRefillIntervalSec: Float = refillIntervalSec,
        random: Random = Random.Default,
    ): Boolean {
        val dt = dtSec.coerceIn(0f, 0.25f)
        if (dt <= 0f) return false
        var changed = false

        // 1. Auto-rotate stale cards unused for autoRotateSec
        for (slot in slots) {
            slot.ageSec += dt
            if (slot.ageSec >= autoRotateSec) {
                val otherCards = slots.filter { it !== slot }.map { it.card }
                slot.card = VoiceAgentGameLogic.drawNextWordCard(
                    deck = deck,
                    activeCards = otherCards + slot.card,
                    activeEnemyLetters = activeEnemyLetters,
                    usedWords = usedWords,
                    random = random,
                )
                slot.ageSec = 0f
                changed = true
            }
        }

        // 2. Gradually refill missing card slots
        if (slots.size < maxCards) {
            refillElapsedSec += dt
            if (refillElapsedSec >= activeRefillIntervalSec) {
                refillElapsedSec = 0f
                val next = VoiceAgentGameLogic.drawNextWordCard(
                    deck = deck,
                    activeCards = activeCards(),
                    activeEnemyLetters = activeEnemyLetters,
                    usedWords = usedWords,
                    random = random,
                )
                slots.add(CardSlot(card = next, ageSec = 0f))
                changed = true
            }
        } else {
            refillElapsedSec = 0f
        }
        return changed
    }
}
