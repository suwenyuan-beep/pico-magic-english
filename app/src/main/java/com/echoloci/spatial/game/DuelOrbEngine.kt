package com.echoloci.spatial.game

import com.echoloci.spatial.model.VoiceDefenseDifficulty
import com.echoloci.spatial.model.VoiceDefensePhase
import com.echoloci.spatial.model.WordEntry
import kotlin.random.Random

private val CHINESE_POS_PREFIX_REGEX = Regex(
    "^\\s*(?:(?:vt|vi|adj|adv|prep|conj|pron|num|int|art|aux|abbr|pl|phr|n|v|a|ad)\\.(?:\\s*[&/]\\s*(?:vt|vi|adj|adv|prep|conj|pron|num|int|art|aux|abbr|pl|phr|n|v|a|ad)\\.)*\\s*)+",
    RegexOption.IGNORE_CASE,
)

/**
 * Strips leading part-of-speech tags such as `n.`, `vt.&vi.`, `adj./adv.` from a Chinese meaning string.
 */
fun stripChinesePosPrefix(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val stripped = CHINESE_POS_PREFIX_REGEX.replace(trimmed, "").trim()
    return stripped.ifEmpty { trimmed }
}

/**
 * Pose states for life-size 2D anime opponent standees in 词咒 1V1.
 */
enum class DuelCharacterPose(val assetSuffix: String) {
    IDLE("idle"),
    ATTACK("attack"),
    HIT("hit"),
    TAUNT("taunt"),
    DEFEAT("defeat"),
}

/**
 * Pre-wired voice event slots for future per-character battle voiceovers (`assets/duel_voices/<charId>/<event>.mp3`).
 */
enum class DuelVoiceEvent(val fileStem: String) {
    INTRO("intro"),
    ATTACK("attack"),
    ATTACK_DAMAGED("attack_damaged"),
    HIT("hit"),
    HIT_DAMAGED("hit_damaged"),
    SFX_ATTACK("sfx_attack"),
    SFX_ATTACK_DAMAGED("sfx_attack_damaged"),
    SFX_HIT("sfx_hit"),
    SFX_HIT_DAMAGED("sfx_hit_damaged"),
    ARMOR_BREAK("armor_break"),
    TAUNT("taunt"),
    VICTORY("victory"),
    DEFEAT("defeat"),
}

data class DuelCharacterProfile(
    val id: String,
    val nameZh: String,
    val titleZh: String,
    val maxHp: Int,
    val isBoss: Boolean,
    val baseTurnSec: Float,
    val maxOrbs: Int = DuelOrbEngine.MAX_ORB_COUNT,
)

/**
 * Ordered 13-stage anime mage roster backed by transparent WebP assets in `assets/duel_sprites/`.
 * All stages share a single 6-word orb cap; each stage defines its own HP, turn time limit,
 * per-wave orb ramp, EN/ZH card mix ratio, and tiered counter-attack damage.
 */
object DuelCharacterRoster {
    val characters: List<DuelCharacterProfile> = listOf(
        DuelCharacterProfile(
            id = "lina",
            nameZh = "莉娜",
            titleZh = "元气星语学妹",
            maxHp = 60,
            isBoss = false,
            baseTurnSec = 14.0f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "yukino",
            nameZh = "雪乃",
            titleZh = "傲娇黑长直大小姐",
            maxHp = 75,
            isBoss = false,
            baseTurnSec = 14.0f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "momona",
            nameZh = "桃奈",
            titleZh = "甜酷电音星光歌姬",
            maxHp = 90,
            isBoss = false,
            baseTurnSec = 13.5f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "claudie",
            nameZh = "Claude",
            titleZh = "暖橘知性学术娘",
            maxHp = 105,
            isBoss = false,
            baseTurnSec = 13.5f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "vivian",
            nameZh = "薇薇安",
            titleZh = "魅惑绯红魔女",
            maxHp = 120,
            isBoss = false,
            baseTurnSec = 13.0f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "serena",
            nameZh = "塞蕾娜",
            titleZh = "冷艳银发剑姬",
            maxHp = 135,
            isBoss = false,
            baseTurnSec = 13.0f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "deepia",
            nameZh = "DeepSeek",
            titleZh = "冷静深海科技娘",
            maxHp = 150,
            isBoss = false,
            baseTurnSec = 12.5f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "aurelia",
            nameZh = "奥蕾莉亚",
            titleZh = "黄金圣辉女皇",
            maxHp = 175,
            isBoss = true,
            baseTurnSec = 13.0f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "kaede",
            nameZh = "枫",
            titleZh = "绯樱狐巫女",
            maxHp = 165,
            isBoss = false,
            baseTurnSec = 12.5f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "remi",
            nameZh = "蕾米",
            titleZh = "暗夜哥特女仆",
            maxHp = 180,
            isBoss = false,
            baseTurnSec = 12.0f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "freya",
            nameZh = "芙蕾雅",
            titleZh = "极寒冰霜女帝",
            maxHp = 200,
            isBoss = true,
            baseTurnSec = 12.5f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "qingyi",
            nameZh = "清漪",
            titleZh = "水墨霓裳仙子",
            maxHp = 220,
            isBoss = true,
            baseTurnSec = 13.0f,
            maxOrbs = 6,
        ),
        DuelCharacterProfile(
            id = "lunaria",
            nameZh = "露娜莉亚",
            titleZh = "神秘月神祭司",
            maxHp = 245,
            isBoss = true,
            baseTurnSec = 13.5f,
            maxOrbs = 6,
        ),
    )

    fun profileForStage(stageIndex: Int, difficulty: VoiceDefenseDifficulty = VoiceDefenseDifficulty.STANDARD): DuelCharacterProfile {
        val safeStage = stageIndex.coerceAtLeast(1)
        val idx = (safeStage - 1) % characters.size
        val loopCount = (safeStage - 1) / characters.size
        val base = characters[idx]
        return base.copy(
            maxHp = base.maxHp + loopCount * 25,
            baseTurnSec = (base.baseTurnSec - loopCount * 0.5f).coerceAtLeast(9.5f),
            maxOrbs = DuelOrbEngine.MAX_ORB_COUNT,
        )
    }
}

enum class DuelOrbStatus {
    ORBITING,
    INCOMING_SHOT,
    STRIKE_RETURNING,
    ENEMY_COUNTER,
    RESOLVED,
}

enum class DuelRoundState {
    INTRO,
    ACTIVE_WAVE,
    RESOLVING_COUNTER,
    OPPONENT_DEFEATED,
    GAME_OVER,
}

data class DuelOrbSlot(
    val slotIndex: Int,
    val orbId: Long,
    val wordEntry: WordEntry,
    var status: DuelOrbStatus = DuelOrbStatus.ORBITING,
    var hintRevealed: Boolean = false,
    var isCrit: Boolean = false,
    var damageToApply: Int = 0,
    val showEnglishCard: Boolean = false,
)

/**
 * Pure Kotlin state machine for 词咒 1V1 (5–6 Floating Chinese-Word Orb Conversion Duel).
 */
class DuelOrbEngine {
    companion object {
        const val PLAYER_MAX_HP = 100
        const val BASE_ORB_DAMAGE = 16
        const val CRIT_ORB_DAMAGE = 16
        const val ALL_CLEAR_BONUS_DAMAGE = 14
        const val ALL_CLEAR_BONUS_SCORE = 250
        const val ENEMY_COUNTER_DAMAGE = 12
        const val STAGE_WIN_HEAL_HP = PLAYER_MAX_HP
        const val MAX_ORB_COUNT = 6
        const val CHALLENGE_ORB_COUNT = MAX_ORB_COUNT
        const val AUTO_HINT_THRESHOLD_SEC = 4.0f
        const val ARMOR_BREAK_HP_RATIO = 0.45f
    }

    data class MatchResult(
        val orbId: Long,
        val slotIndex: Int,
        val wordEntry: WordEntry,
        val isCrit: Boolean,
        val damageToApply: Int,
        val triggersAllClear: Boolean,
    )

    data class ImpactResult(
        val orbId: Long,
        val wordEntry: WordEntry,
        val damageApplied: Int,
        val scoreDelta: Int,
        val isCrit: Boolean,
        val allClearTriggered: Boolean,
        val enemyDefeated: Boolean,
        val armorBreakTriggered: Boolean = false,
    )

    data class CurseImpactResult(
        val damageApplied: Int,
        val scoreDelta: Int,
        val enemyDefeated: Boolean,
        val armorBreakTriggered: Boolean,
    )

    data class TimerStepResult(
        val autoHintRevealedOrbIds: List<Long> = emptyList(),
        val counterOrbIds: List<Long> = emptyList(),
    )

    data class CounterHitResult(
        val wordEntry: WordEntry,
        val remainingPlayerHp: Int,
        val isGameOver: Boolean,
        val allCountersResolved: Boolean,
    )

    var phase: VoiceDefensePhase = VoiceDefensePhase.READY
        private set
    var roundState: DuelRoundState = DuelRoundState.ACTIVE_WAVE
        private set

    fun holdPlayingForEndBanner() {
        phase = VoiceDefensePhase.PLAYING
    }

    fun finishToSettlement() {
        phase = VoiceDefensePhase.GAME_OVER
        roundState = DuelRoundState.GAME_OVER
    }
    var difficulty: VoiceDefenseDifficulty = VoiceDefenseDifficulty.STANDARD
        private set
    var stageIndex: Int = 1
        private set
    var waveIndexInStage: Int = 0
        private set
    var currentCharacter: DuelCharacterProfile = DuelCharacterRoster.characters.first()
        private set

    var playerHp: Int = PLAYER_MAX_HP
        private set
    val playerMaxHp: Int = PLAYER_MAX_HP
    var enemyHp: Int = currentCharacter.maxHp
        private set
    var enemyMaxHp: Int = currentCharacter.maxHp
        private set

    var score: Int = 0
        private set
    var combo: Int = 0
        private set
    var maxCombo: Int = 0
        private set
    var allClearStreak: Int = 0
        private set
    var defeatedCount: Int = 0
        private set

    var turnTimeLeftSec: Float = currentCharacter.baseTurnSec
        private set
    var turnDurationSec: Float = currentCharacter.baseTurnSec
        private set

    val orbs: MutableList<DuelOrbSlot> = ArrayList()
    val damagedWords: MutableList<WordEntry> = ArrayList()

    var powerCritNext: Boolean = false
    var freezeSec: Float = 0f
    var pendingAllClearBonus: Boolean = false
        private set
    var isArmorBroken: Boolean = false
        private set

    private var deck: List<WordEntry> = emptyList()
    private var deckCursor: Int = 0
    private var nextOrbId: Long = 60_000L

    fun startNewGame(
        wordDeck: List<WordEntry>,
        difficulty: VoiceDefenseDifficulty,
        random: Random = Random.Default,
        startStageIndex: Int = 1,
    ) {
        this.difficulty = difficulty
        this.deck = prepareDeck(wordDeck, random)
        this.deckCursor = 0
        this.nextOrbId = 60_000L
        this.stageIndex = startStageIndex.coerceAtLeast(1)
        this.waveIndexInStage = 0
        this.currentCharacter = DuelCharacterRoster.profileForStage(stageIndex, difficulty)
        this.playerHp = PLAYER_MAX_HP
        this.enemyMaxHp = currentCharacter.maxHp
        this.enemyHp = enemyMaxHp
        this.score = 0
        this.combo = 0
        this.maxCombo = 0
        this.allClearStreak = 0
        this.defeatedCount = 0
        this.damagedWords.clear()
        this.powerCritNext = false
        this.freezeSec = 0f
        this.pendingAllClearBonus = false
        this.isArmorBroken = false
        this.phase = VoiceDefensePhase.PLAYING
        spawnNextWave()
    }

    fun enterIntroPhase() {
        if (phase == VoiceDefensePhase.PLAYING) {
            roundState = DuelRoundState.INTRO
        }
    }

    fun finishIntroPhase() {
        if (phase == VoiceDefensePhase.PLAYING && roundState == DuelRoundState.INTRO) {
            roundState = DuelRoundState.ACTIVE_WAVE
        }
    }

    fun englishCardRatioForStage(stage: Int = stageIndex): Float = when (stage) {
        1, 2 -> 1.00f
        3 -> 0.80f
        4 -> 0.65f
        5 -> 0.50f
        6 -> 0.45f
        7 -> 0.35f
        8 -> 0.30f
        9 -> 0.25f
        10 -> 0.15f
        11 -> 0.10f
        else -> 0.00f
    }

    fun enemyCounterDamageForStage(stage: Int = stageIndex): Int = when {
        stage <= 3 -> 12
        stage <= 7 -> 15
        stage <= 10 -> 18
        else -> 20
    }

    fun orbCountForCurrentWave(): Int {
        val wave = waveIndexInStage.coerceAtLeast(1)
        val target = when {
            stageIndex <= 1 -> 2
            stageIndex <= 3 -> if (wave <= 1) 2 else 3
            stageIndex == 4 -> 3
            stageIndex <= 7 -> if (wave <= 1) 3 else 4
            stageIndex <= 11 -> if (wave <= 1) 4 else 5
            else -> if (wave <= 1) 5 else 6
        }
        return target.coerceIn(1, MAX_ORB_COUNT)
    }

    fun turnDurationForCurrentWave(@Suppress("UNUSED_PARAMETER") targetCount: Int): Float =
        currentCharacter.baseTurnSec

    fun spawnNextWave() {
        if (phase != VoiceDefensePhase.PLAYING) return
        waveIndexInStage++
        orbs.clear()
        pendingAllClearBonus = false
        roundState = DuelRoundState.ACTIVE_WAVE
        val targetCount = orbCountForCurrentWave()
        turnDurationSec = turnDurationForCurrentWave(targetCount)
        turnTimeLeftSec = turnDurationSec
        val selected = ArrayList<WordEntry>(targetCount)
        val usedKeys = HashSet<String>()
        var attempts = 0
        val maxAttempts = (deck.size * 2).coerceAtLeast(targetCount * 3)
        while (selected.size < targetCount && attempts < maxAttempts) {
            val candidate = deck[deckCursor % deck.size]
            deckCursor++
            attempts++
            val key = candidate.word.trim().lowercase()
            if (key.isNotEmpty() && usedKeys.add(key)) {
                selected.add(candidate)
            }
        }
        // Pad if a tiny custom deck had fewer than targetCount unique words
        var padIdx = 0
        while (selected.size < targetCount) {
            val candidate = deck[padIdx % deck.size]
            selected.add(candidate)
            padIdx++
        }

        val enRatio = englishCardRatioForStage(stageIndex)
        val enCount = kotlin.math.round(selected.size * enRatio).toInt().coerceIn(0, selected.size)
        val englishSlotIndices = (0 until selected.size).shuffled().take(enCount).toSet()

        selected.forEachIndexed { slotIdx, entry ->
            orbs.add(
                DuelOrbSlot(
                    slotIndex = slotIdx,
                    orbId = nextOrbId++,
                    wordEntry = entry,
                    status = DuelOrbStatus.ORBITING,
                    hintRevealed = false,
                    showEnglishCard = slotIdx in englishSlotIndices,
                )
            )
        }
    }

    fun applyDirectCurseDamage(damage: Int, instantKill: Boolean = false): CurseImpactResult {
        if (phase != VoiceDefensePhase.PLAYING) {
            return CurseImpactResult(0, 0, false, false)
        }
        val prevHp = enemyHp
        val actualDamage = if (instantKill) prevHp else damage.coerceAtLeast(1).coerceAtMost(prevHp)
        enemyHp = (enemyHp - actualDamage).coerceAtLeast(0)
        val scoreDelta = if (instantKill) 500 else actualDamage * 5
        score += scoreDelta
        val armorThreshold = (enemyMaxHp * ARMOR_BREAK_HP_RATIO).toInt().coerceAtLeast(1)
        val armorBreakTriggered = !isArmorBroken && (instantKill || enemyHp <= armorThreshold)
        if (armorBreakTriggered) {
            isArmorBroken = true
        }
        val enemyDefeated = enemyHp <= 0
        if (enemyDefeated) {
            defeatedCount++
            roundState = DuelRoundState.OPPONENT_DEFEATED
            orbs.clear()
        }
        return CurseImpactResult(
            damageApplied = actualDamage,
            scoreDelta = scoreDelta,
            enemyDefeated = enemyDefeated,
            armorBreakTriggered = armorBreakTriggered,
        )
    }

    fun advanceToNextStage() {
        if (phase != VoiceDefensePhase.PLAYING) return
        stageIndex++
        waveIndexInStage = 0
        currentCharacter = DuelCharacterRoster.profileForStage(stageIndex, difficulty)
        enemyMaxHp = currentCharacter.maxHp
        enemyHp = enemyMaxHp
        playerHp = PLAYER_MAX_HP
        freezeSec = 0f
        powerCritNext = false
        isArmorBroken = false
        spawnNextWave()
    }

    fun activeOrbitingWords(): Set<String> {
        if (roundState != DuelRoundState.ACTIVE_WAVE) return emptySet()
        return orbs.asSequence()
            .filter { it.status == DuelOrbStatus.ORBITING }
            .map { it.wordEntry.word.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun clearedOrbCount(): Int =
        orbs.count {
            it.status == DuelOrbStatus.INCOMING_SHOT ||
                it.status == DuelOrbStatus.STRIKE_RETURNING ||
                (it.status == DuelOrbStatus.RESOLVED && it.damageToApply > 0)
        }

    fun totalOrbCount(): Int = orbs.size.coerceAtLeast(1)

    fun tryMatchSpoken(rawText: String, targetScale: Float): MatchResult? {
        if (phase != VoiceDefensePhase.PLAYING || roundState != DuelRoundState.ACTIVE_WAVE) return null
        var matched: DuelOrbSlot? = null
        var bestScore = 0
        for (orb in orbs) {
            if (orb.status != DuelOrbStatus.ORBITING) continue
            val score = VoiceDefenseWordMatcher.scoreWordMatch(rawText, orb.wordEntry.word)
            if (score <= 0) continue
            if (score > bestScore || (score == bestScore && matched != null && orb.slotIndex < matched.slotIndex)) {
                bestScore = score
                matched = orb
            }
        }
        if (matched == null) return null

        powerCritNext = false
        val isCrit = false
        val dmg = BASE_ORB_DAMAGE

        matched.status = DuelOrbStatus.INCOMING_SHOT
        matched.isCrit = isCrit
        matched.damageToApply = dmg
        combo++
        maxCombo = maxOf(maxCombo, combo)

        val anyOrbitingLeft = orbs.any { it.status == DuelOrbStatus.ORBITING }
        if (!anyOrbitingLeft) {
            pendingAllClearBonus = true
            allClearStreak++
        }

        return MatchResult(
            orbId = matched.orbId,
            slotIndex = matched.slotIndex,
            wordEntry = matched.wordEntry,
            isCrit = isCrit,
            damageToApply = dmg,
            triggersAllClear = !anyOrbitingLeft,
        )
    }

    fun markOrbStrikeReturning(orbId: Long): DuelOrbSlot? {
        val orb = orbs.firstOrNull { it.orbId == orbId } ?: return null
        if (orb.status == DuelOrbStatus.INCOMING_SHOT) {
            orb.status = DuelOrbStatus.STRIKE_RETURNING
        }
        return orb
    }

    fun applyTransformedOrbImpact(orbId: Long): ImpactResult? {
        val orb = orbs.firstOrNull { it.orbId == orbId } ?: return null
        if (orb.status == DuelOrbStatus.RESOLVED) return null
        orb.status = DuelOrbStatus.RESOLVED
        if (phase != VoiceDefensePhase.PLAYING) return null

        val dmg = orb.damageToApply.coerceAtLeast(BASE_ORB_DAMAGE)
        enemyHp = (enemyHp - dmg).coerceAtLeast(0)
        var scoreDelta = ((120 + combo * 15) * difficulty.scoreMultiplier).toInt()
        if (orb.isCrit) scoreDelta += (60 * difficulty.scoreMultiplier).toInt()

        var allClearTriggered = false
        var totalDmg = dmg
        val allPlayerShotsDone = orbs.none {
            it.status == DuelOrbStatus.ORBITING ||
                it.status == DuelOrbStatus.INCOMING_SHOT ||
                it.status == DuelOrbStatus.STRIKE_RETURNING
        }

        if (enemyHp > 0 && pendingAllClearBonus && allPlayerShotsDone) {
            pendingAllClearBonus = false
            allClearTriggered = true
            enemyHp = (enemyHp - ALL_CLEAR_BONUS_DAMAGE).coerceAtLeast(0)
            totalDmg += ALL_CLEAR_BONUS_DAMAGE
            scoreDelta += (ALL_CLEAR_BONUS_SCORE * difficulty.scoreMultiplier).toInt()
        }

        var enemyDefeated = false
        if (enemyHp <= 0 && roundState != DuelRoundState.OPPONENT_DEFEATED) {
            enemyDefeated = true
            pendingAllClearBonus = false
            roundState = DuelRoundState.OPPONENT_DEFEATED
            defeatedCount++
            val stageClearBonus = if (currentCharacter.isBoss) 900 else 500
            scoreDelta += (stageClearBonus * difficulty.scoreMultiplier).toInt()
            // Cancel any unlaunched orbiting orbs once opponent is K.O.'d
            for (other in orbs) {
                if (other.status == DuelOrbStatus.ORBITING) {
                    other.status = DuelOrbStatus.RESOLVED
                }
            }
        }
        var armorBreakTriggered = false
        if (!isArmorBroken && enemyHp > 0 && enemyHp.toFloat() <= enemyMaxHp.toFloat() * ARMOR_BREAK_HP_RATIO) {
            isArmorBroken = true
            armorBreakTriggered = true
        }
        score += scoreDelta

        return ImpactResult(
            orbId = orb.orbId,
            wordEntry = orb.wordEntry,
            damageApplied = totalDmg,
            scoreDelta = scoreDelta,
            isCrit = orb.isCrit,
            allClearTriggered = allClearTriggered,
            enemyDefeated = enemyDefeated,
            armorBreakTriggered = armorBreakTriggered,
        )
    }

    fun stepTimer(dt: Float): TimerStepResult {
        if (phase != VoiceDefensePhase.PLAYING) return TimerStepResult()
        if (freezeSec > 0f) {
            freezeSec = (freezeSec - dt).coerceAtLeast(0f)
        }
        if (roundState != DuelRoundState.ACTIVE_WAVE) return TimerStepResult()

        val timeMult = if (freezeSec > 0f) 0.35f else 1.0f
        turnTimeLeftSec = (turnTimeLeftSec - dt * timeMult).coerceAtLeast(0f)

        val newlyHinted = ArrayList<Long>()
        if (difficulty == VoiceDefenseDifficulty.STANDARD && turnTimeLeftSec <= AUTO_HINT_THRESHOLD_SEC) {
            for (orb in orbs) {
                if (orb.status == DuelOrbStatus.ORBITING && !orb.hintRevealed) {
                    orb.hintRevealed = true
                    newlyHinted.add(orb.orbId)
                }
            }
        }

        if (turnTimeLeftSec <= 0f) {
            val remainingOrbiting = orbs.filter { it.status == DuelOrbStatus.ORBITING }
            if (remainingOrbiting.isNotEmpty()) {
                combo = 0
                allClearStreak = 0
                pendingAllClearBonus = false
                roundState = DuelRoundState.RESOLVING_COUNTER
                val counterIds = ArrayList<Long>(remainingOrbiting.size)
                for (orb in remainingOrbiting) {
                    orb.status = DuelOrbStatus.ENEMY_COUNTER
                    orb.damageToApply = 0
                    counterIds.add(orb.orbId)
                }
                return TimerStepResult(
                    autoHintRevealedOrbIds = newlyHinted,
                    counterOrbIds = counterIds,
                )
            }
        }

        return TimerStepResult(autoHintRevealedOrbIds = newlyHinted)
    }

    fun applyEnemyCounterHit(orbId: Long): CounterHitResult? {
        val orb = orbs.firstOrNull { it.orbId == orbId } ?: return null
        if (orb.status == DuelOrbStatus.RESOLVED) return null
        orb.status = DuelOrbStatus.RESOLVED

        if (phase != VoiceDefensePhase.PLAYING) {
            return CounterHitResult(
                wordEntry = orb.wordEntry,
                remainingPlayerHp = playerHp,
                isGameOver = phase == VoiceDefensePhase.GAME_OVER,
                allCountersResolved = true,
            )
        }

        playerHp = (playerHp - enemyCounterDamageForStage(stageIndex)).coerceAtLeast(0)
        damagedWords.add(orb.wordEntry)
        val isOver = playerHp <= 0
        if (isOver) {
            phase = VoiceDefensePhase.GAME_OVER
            roundState = DuelRoundState.GAME_OVER
            for (other in orbs) {
                if (other.status == DuelOrbStatus.ENEMY_COUNTER || other.status == DuelOrbStatus.ORBITING) {
                    other.status = DuelOrbStatus.RESOLVED
                }
            }
        }
        val allResolved = orbs.none { it.status == DuelOrbStatus.ENEMY_COUNTER }
        return CounterHitResult(
            wordEntry = orb.wordEntry,
            remainingPlayerHp = playerHp,
            isGameOver = isOver,
            allCountersResolved = allResolved,
        )
    }

    fun revealOneHint(): DuelOrbSlot? {
        if (phase != VoiceDefensePhase.PLAYING || roundState != DuelRoundState.ACTIVE_WAVE) return null
        val unhinted = orbs.firstOrNull { it.status == DuelOrbStatus.ORBITING && !it.hintRevealed }
        if (unhinted != null) {
            unhinted.hintRevealed = true
            return unhinted
        }
        return orbs.firstOrNull { it.status == DuelOrbStatus.ORBITING }
    }

    fun healPlayer(amount: Int): Int {
        val before = playerHp
        playerHp = (playerHp + amount).coerceAtMost(PLAYER_MAX_HP)
        return playerHp - before
    }

    fun extendTurnTime(extraSec: Float) {
        if (phase == VoiceDefensePhase.PLAYING && roundState == DuelRoundState.ACTIVE_WAVE) {
            turnTimeLeftSec = (turnTimeLeftSec + extraSec).coerceAtMost(turnDurationSec + 2.0f)
        }
    }

    fun addBonusScore(points: Int) {
        score += points
    }

    fun resetToReady(diff: VoiceDefenseDifficulty) {
        difficulty = diff
        phase = VoiceDefensePhase.READY
        roundState = DuelRoundState.ACTIVE_WAVE
        stageIndex = 1
        waveIndexInStage = 0
        currentCharacter = DuelCharacterRoster.profileForStage(stageIndex, diff)
        playerHp = PLAYER_MAX_HP
        enemyMaxHp = currentCharacter.maxHp
        enemyHp = enemyMaxHp
        turnDurationSec = currentCharacter.baseTurnSec
        turnTimeLeftSec = turnDurationSec
        orbs.clear()
        damagedWords.clear()
        combo = 0
        maxCombo = 0
        allClearStreak = 0
        defeatedCount = 0
        score = 0
        powerCritNext = false
        freezeSec = 0f
        pendingAllClearBonus = false
        isArmorBroken = false
    }

    private fun prepareDeck(wordDeck: List<WordEntry>, random: Random): List<WordEntry> {
        val clean = wordDeck.filter { it.word.isNotBlank() && it.meaningZh.isNotBlank() }
        if (clean.isNotEmpty()) return clean.toList()
        return listOf(
            WordEntry(id = "fb_duel_1", word = "courage", meaningZh = "勇气"),
            WordEntry(id = "fb_duel_2", word = "victory", meaningZh = "胜利"),
            WordEntry(id = "fb_duel_3", word = "thunder", meaningZh = "雷霆"),
            WordEntry(id = "fb_duel_4", word = "wisdom", meaningZh = "智慧"),
            WordEntry(id = "fb_duel_5", word = "harmony", meaningZh = "和谐"),
            WordEntry(id = "fb_duel_6", word = "fortune", meaningZh = "幸运"),
        ).shuffled(random)
    }
}
