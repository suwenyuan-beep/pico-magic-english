package com.echoloci.spatial.game

import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.FsrsCardState
import com.echoloci.spatial.audio.VoiceLoudnessMapper
import com.echoloci.spatial.model.VoiceDefenseDifficulty
import com.echoloci.spatial.model.VoiceDefensePhase
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.scene.AimVec3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Three floor-level lanes extending straight ahead of the player.
 */
enum class DefenseLane(
    val index: Int,
    val lateralOffsetM: Float,
    val label: String,
) {
    LEFT(0, -1.32f, "左道"),
    CENTER(1, 0.0f, "中道"),
    RIGHT(2, 1.32f, "右道"),
}

/**
 * Four distinct enemy archetypes shared across Route 66 Western Toy & Retro Diner themes.
 * All enemies have 1 HP for instant 1-shot voice kills.
 */
enum class EnemyArchetype(
    val baseSpeedMps: Float,
    val maxHp: Int,
    val groundYOffsetM: Float,
    val signboardHeightM: Float,
    val modelScale: Float,
) {
    RUNNER(baseSpeedMps = 0.78f, maxHp = 1, groundYOffsetM = 0.88f, signboardHeightM = 0.82f, modelScale = 1.95f),
    TROOPER(baseSpeedMps = 0.48f, maxHp = 1, groundYOffsetM = 1.05f, signboardHeightM = 0.95f, modelScale = 1.95f),
    AERIAL(baseSpeedMps = 0.58f, maxHp = 1, groundYOffsetM = 1.32f, signboardHeightM = 0.88f, modelScale = 1.85f),
    HEAVY(baseSpeedMps = 0.29f, maxHp = 1, groundYOffsetM = 1.15f, signboardHeightM = 1.05f, modelScale = 1.85f),
}

enum class EnemyLifeState {
    MARCHING,
    ATTACKING,
    DYING,
}

data class DefenseEnemyState(
    val id: Long,
    val lane: DefenseLane,
    val archetype: EnemyArchetype,
    val wordEntry: WordEntry,
    var distFromPlayerM: Float,
    var lateralPassOffsetM: Float = 0f,
    val elevationTier: Int = 0,
    val elevationYOffsetM: Float = VoiceDefenseEngine.ELEVATION_TIERS_M[0],
    val speedMps: Float,
    var hp: Int,
    val maxHp: Int,
    var hintLevel: Int = 0,
    var state: EnemyLifeState = EnemyLifeState.MARCHING,
    var attackAnimSec: Float = 0f,
    var dyingAnimSec: Float = 0f,
    var knockbackVelMps: Float = 0f,
    var hitFlashSec: Float = 0f,
    var animPhase: Float = 0f,
) {
    val inDangerZone: Boolean
        get() = distFromPlayerM <= VoiceDefenseEngine.DANGER_HINT_DIST_M
}

data class DefenseDamageEvent(
    val enemyId: Long,
    val wordEntry: WordEntry,
    val remainingLives: Int,
    val isGameOver: Boolean,
)

data class StepEvents(
    val spawnedEnemies: List<DefenseEnemyState> = emptyList(),
    val damageEvents: List<DefenseDamageEvent> = emptyList(),
    val removedEnemyIds: List<Long> = emptyList(),
    val waveCleared: Int? = null,
    val gameOver: Boolean = false,
    val unlockedMageLane: DefenseLane? = null,
    val summonedByLanes: List<DefenseLane> = emptyList(),
)

sealed class VoiceShotOutcome {
    data class Hit(
        val primaryEnemyId: Long,
        val matchedWord: WordEntry,
        val cleanedSpoken: String,
        val targetScale: Float,
        val isCrit: Boolean,
        val killed: Boolean,
        val aoeEnemyIds: List<Long>,
        val scoreDelta: Int,
    ) : VoiceShotOutcome()

    data class Miss(
        val cleanedSpoken: String,
        val targetScale: Float,
    ) : VoiceShotOutcome()
}

/**
 * Selects vocabulary words prioritized by recent study, FSRS review urgency, and My Vocab status.
 */
object VoiceDefenseWordSelector {
    private val CLEAN_WORD_REGEX = Regex("^[A-Za-z][A-Za-z\\-']{1,18}$")
    private const val RECENT_STUDY_WINDOW_MS = 7L * 24L * 60L * 60L * 1000L

    fun buildPriorityDeck(
        bookWords: List<WordEntry>,
        cardsById: Map<String, FsrsCardState>,
        anchoredIds: Set<String>,
        nowMs: Long = System.currentTimeMillis(),
        random: Random = Random.Default,
    ): List<WordEntry> {
        val eligible = bookWords.filter { entry ->
            entry.word.isNotBlank() &&
                entry.meaningZh.isNotBlank() &&
                CLEAN_WORD_REGEX.matches(entry.word.trim())
        }
        val source = if (eligible.isNotEmpty()) {
            eligible
        } else {
            bookWords.filter { it.word.isNotBlank() && it.meaningZh.isNotBlank() }
        }
        if (source.isEmpty()) return emptyList()

        val tier1RecentOrUrgent = ArrayList<WordEntry>()
        val tier1OlderStudied = ArrayList<WordEntry>()
        val tier2New = ArrayList<WordEntry>()
        val tier3Mastered = ArrayList<WordEntry>()

        for (entry in source) {
            val card = cardsById[entry.id]
            val isVocab = card?.isKeyWord == true
            val isDue = card != null && card.dueEpochMs > 0L && card.dueEpochMs <= nowMs
            val isLearning = card?.state == CardState.LEARNING || card?.state == CardState.RELEARNING
            val isStudied = card != null &&
                (card.reps > 0 || card.lastReviewEpochMs > 0L || card.state != CardState.NEW)
            val isRecentlyStudied = card != null &&
                card.lastReviewEpochMs > 0L &&
                (nowMs - card.lastReviewEpochMs) in 0L..RECENT_STUDY_WINDOW_MS
            val isMastered = !isVocab && entry.id !in anchoredIds && card?.state == CardState.MASTERED

            when {
                isVocab || isDue || isLearning || (isRecentlyStudied && !isMastered) -> {
                    tier1RecentOrUrgent.add(entry)
                }
                isStudied && !isMastered -> tier1OlderStudied.add(entry)
                isMastered -> tier3Mastered.add(entry)
                else -> tier2New.add(entry)
            }
        }

        tier1RecentOrUrgent.shuffle(random)
        tier1OlderStudied.shuffle(random)
        tier2New.shuffle(random)
        tier3Mastered.shuffle(random)
        return tier1RecentOrUrgent + tier1OlderStudied + tier2New + tier3Mastered
    }

    /**
     * Builds a uniformly shuffled word deck across the whole book for Defense mode
     * and avoids back-to-back words starting with the same letter.
     */
    fun buildRandomizedDefenseDeck(
        bookWords: List<WordEntry>,
        random: Random = Random.Default,
    ): List<WordEntry> {
        val eligible = bookWords.filter { entry ->
            entry.word.isNotBlank() &&
                entry.meaningZh.isNotBlank() &&
                CLEAN_WORD_REGEX.matches(entry.word.trim())
        }
        val source = if (eligible.isNotEmpty()) {
            eligible
        } else {
            bookWords.filter { it.word.isNotBlank() && it.meaningZh.isNotBlank() }
        }
        if (source.isEmpty()) return emptyList()

        val result = source.toMutableList()
        result.shuffle(random)
        spreadConsecutiveInitialLetters(result)
        return result
    }

    internal fun spreadConsecutiveInitialLetters(list: MutableList<WordEntry>) {
        if (list.size <= 2) return
        for (i in 1..list.lastIndex) {
            val prevLetter = initialLetterOf(list[i - 1].word)
            if (initialLetterOf(list[i].word) == prevLetter) {
                val limit = minOf(list.lastIndex, i + 24)
                for (j in (i + 1)..limit) {
                    if (initialLetterOf(list[j].word) != prevLetter) {
                        val tmp = list[i]
                        list[i] = list[j]
                        list[j] = tmp
                        break
                    }
                }
            }
        }
    }

    private fun initialLetterOf(word: String): Char =
        word.trim().firstOrNull { it.isLetter() }?.lowercaseChar() ?: 'a'
}

/**
 * Eye-gaze target selection with cone check and anti-jitter hysteresis.
 */
object VoiceDefenseAimHelper {
    const val LOCK_CONE_DEG = 16.0f
    const val HYSTERESIS_BONUS_DEG = 1.5f

    fun pickEyeLockedEnemy(
        gazeOrigin: AimVec3,
        gazeDir: AimVec3,
        enemyWorldPositions: Map<Long, AimVec3>,
        currentLockedId: Long?,
    ): Long? {
        if (!gazeOrigin.isFinite() || !gazeDir.isFinite() || gazeDir.length() <= 1e-4f) return null
        if (enemyWorldPositions.isEmpty()) return null
        val dir = gazeDir.normalized()

        var bestId: Long? = null
        var bestEffectiveDeg = Float.MAX_VALUE

        for ((enemyId, pos) in enemyWorldPositions) {
            if (!pos.isFinite()) continue
            val toEnemy = AimVec3(pos.x - gazeOrigin.x, pos.y - gazeOrigin.y, pos.z - gazeOrigin.z)
            val dist = toEnemy.length()
            if (dist < 0.25f) continue
            val dot = (toEnemy.x * dir.x + toEnemy.y * dir.y + toEnemy.z * dir.z) / dist
            val clampedDot = dot.coerceIn(-1f, 1f)
            val angleDeg = Math.toDegrees(acos(clampedDot.toDouble())).toFloat()
            val maxAngle = if (enemyId == currentLockedId) {
                LOCK_CONE_DEG + HYSTERESIS_BONUS_DEG
            } else {
                LOCK_CONE_DEG
            }
            if (angleDeg <= maxAngle) {
                val effective = if (enemyId == currentLockedId) {
                    (angleDeg - HYSTERESIS_BONUS_DEG).coerceAtLeast(0f)
                } else {
                    angleDeg
                }
                if (effective < bestEffectiveDeg) {
                    bestEffectiveDeg = effective
                    bestId = enemyId
                }
            }
        }
        return bestId
    }
}

/**
 * Matches offline ASR English transcripts against active enemy words (prioritizing eye-locked target).
 */
object VoiceDefenseWordMatcher {
    private val TOKEN_REGEX = Regex("[a-z]+")

    private val HOMOPHONE_GROUPS: List<Set<String>> = listOf(
        setOf("knight", "night"),
        setOf("know", "no"),
        setOf("write", "right", "rite"),
        setOf("see", "sea"),
        setOf("sun", "son"),
        setOf("flour", "flower"),
        setOf("piece", "peace"),
        setOf("two", "to", "too"),
        setOf("bare", "bear"),
        setOf("brake", "break"),
        setOf("heal", "heel"),
        setOf("mail", "male"),
        setOf("sail", "sale"),
        setOf("steal", "steel"),
        setOf("tail", "tale"),
        setOf("wait", "weight"),
        setOf("weak", "week"),
        setOf("wear", "where"),
        setOf("wood", "would"),
        setOf("plain", "plane"),
        setOf("pair", "pear"),
        setOf("fair", "fare"),
        setOf("dear", "deer"),
        setOf("hear", "here"),
        setOf("meat", "meet"),
        setOf("blew", "blue"),
        setOf("knew", "new"),
        setOf("threw", "through"),
        setOf("ate", "eight"),
        setOf("one", "won"),
        setOf("four", "for"),
        setOf("hour", "our"),
        setOf("buy", "by", "bye"),
        setOf("eye", "i"),
        setOf("die", "dye"),
        setOf("hi", "high"),
        setOf("hole", "whole"),
        setOf("role", "roll"),
        setOf("soul", "sole"),
        setOf("toe", "tow"),
        setOf("way", "weigh"),
        setOf("weather", "whether"),
        setOf("which", "witch"),
        setOf("scene", "seen"),
        setOf("sent", "cent", "scent"),
        setOf("sight", "site", "cite"),
        setOf("stair", "stare"),
        setOf("their", "there"),
        setOf("waist", "waste"),
        setOf("allowed", "aloud"),
        setOf("board", "bored"),
        setOf("coarse", "course"),
        setOf("desert", "dessert"),
        setOf("principal", "principle"),
        setOf("cell", "sell"),
        setOf("cereal", "serial"),
        setOf("dual", "duel"),
        setOf("idle", "idol"),
        setOf("miner", "minor"),
        setOf("morning", "mourning"),
        setOf("muscle", "mussel"),
        setOf("oar", "or", "ore"),
        setOf("pail", "pale"),
        setOf("pain", "pane"),
        setOf("pause", "paws"),
        setOf("peak", "peek"),
        setOf("pedal", "peddle"),
        setOf("pray", "prey"),
        setOf("profit", "prophet"),
        setOf("rain", "reign", "rein"),
        setOf("raise", "rays"),
        setOf("read", "red"),
        setOf("real", "reel"),
        setOf("ring", "wring"),
        setOf("road", "rode"),
        setOf("root", "route"),
        setOf("rose", "rows"),
        setOf("sew", "so", "sow"),
        setOf("shoe", "shoo"),
        setOf("some", "sum"),
        setOf("suite", "sweet"),
        setOf("team", "teem"),
        setOf("throne", "thrown"),
        setOf("tide", "tied"),
        setOf("vain", "vein", "vane"),
    )

    private val HOMOPHONE_MAP: Map<String, Set<String>> = buildMap {
        for (group in HOMOPHONE_GROUPS) {
            for (word in group) {
                val existing = get(word)
                put(word, if (existing == null) group else existing + group)
            }
        }
    }

    private fun expandAdjacentTokens(tokens: List<String>): List<String> {
        if (tokens.size <= 1) return tokens
        val expanded = LinkedHashSet<String>(tokens.size * 3)
        expanded.addAll(tokens)
        for (i in 0 until tokens.size - 1) {
            expanded.add(tokens[i] + tokens[i + 1])
        }
        for (i in 0 until tokens.size - 2) {
            expanded.add(tokens[i] + tokens[i + 1] + tokens[i + 2])
        }
        if (tokens.size in 2..4) {
            expanded.add(tokens.joinToString(""))
        }
        return expanded.toList()
    }

    fun matchSpokenText(
        rawText: String,
        enemies: List<DefenseEnemyState>,
        lockedEnemyId: Long?,
    ): DefenseEnemyState? {
        val cleaned = VoiceLoudnessMapper.cleanSenseVoiceText(rawText).lowercase()
        if (cleaned.isEmpty()) return null
        val spokenTokens = TOKEN_REGEX.findAll(cleaned).map { it.value }.toList()
        if (spokenTokens.isEmpty()) return null

        val active = enemies.filter { it.state == EnemyLifeState.MARCHING }
        if (active.isEmpty()) return null

        var bestEnemy: DefenseEnemyState? = null
        var bestScore = 0
        for (enemy in active) {
            val score = scoreTokens(spokenTokens, enemy.wordEntry.word)
            if (score <= 0) continue
            if (score > bestScore) {
                bestScore = score
                bestEnemy = enemy
            } else if (score == bestScore && bestEnemy != null) {
                val enemyIsLocked = lockedEnemyId != null && enemy.id == lockedEnemyId
                val bestIsLocked = lockedEnemyId != null && bestEnemy.id == lockedEnemyId
                if (enemyIsLocked && !bestIsLocked) {
                    bestEnemy = enemy
                } else if (enemyIsLocked == bestIsLocked && enemy.distFromPlayerM < bestEnemy.distFromPlayerM) {
                    bestEnemy = enemy
                }
            }
        }
        return bestEnemy
    }

    fun scoreWordMatch(rawText: String, targetWord: String): Int {
        val cleaned = VoiceLoudnessMapper.cleanSenseVoiceText(rawText).lowercase()
        if (cleaned.isEmpty()) return 0
        val spokenTokens = TOKEN_REGEX.findAll(cleaned).map { it.value }.toList()
        if (spokenTokens.isEmpty()) return 0
        return scoreTokens(spokenTokens, targetWord)
    }

    fun isWordSpokenMatch(rawText: String, targetWord: String): Boolean =
        scoreWordMatch(rawText, targetWord) > 0

    internal fun scoreTokens(spokenTokens: List<String>, targetRaw: String): Int {
        val target = targetRaw.trim().lowercase().replace(Regex("[^a-z]"), "")
        if (target.isEmpty()) return 0
        val targetStem = stripSimpleInflection(target)
        val targetSkel = phoneticSkeleton(target)
        val targetBroad = broadAcousticSkeleton(target)
        val candidates = expandAdjacentTokens(spokenTokens)

        var bestScore = 0
        for (tok in candidates) {
            // Tier 1: Exact / Homophone / Stem / Tight 1-edit
            if (tok == target) return 100
            if (HOMOPHONE_MAP[tok]?.contains(target) == true) {
                bestScore = maxOf(bestScore, 96)
                continue
            }
            val tokStem = stripSimpleInflection(tok)
            if (tokStem.length >= 3 && tokStem == targetStem) {
                bestScore = maxOf(bestScore, 92)
                continue
            }
            if (target.length >= 5 && abs(tok.length - target.length) <= 1 && levenshtein(tok, target) <= 1) {
                bestScore = maxOf(bestScore, 90)
                continue
            }

            // Tier 2: Standard Phonetic / Tight Fuzzy
            if (target.length == 3) {
                if (targetSkel.length >= 2 && tok.length in 2..4 && phoneticSkeleton(tok) == targetSkel) {
                    bestScore = maxOf(bestScore, 82)
                    continue
                }
                if (targetBroad.length >= 2 && tok.length in 2..4 && broadAcousticSkeleton(tok) == targetBroad) {
                    bestScore = maxOf(bestScore, 62)
                }
                continue
            }

            if (target.length >= 4 && tok.length >= 3) {
                val tokSkel = if (targetSkel.length >= 2) phoneticSkeleton(tok) else ""
                if (targetSkel.length >= 2 && tokSkel == targetSkel) {
                    bestScore = maxOf(bestScore, 82)
                    continue
                }
                val charDist = levenshtein(tok, target)
                if (abs(tok.length - target.length) <= 1 && charDist <= 1) {
                    bestScore = maxOf(bestScore, 78)
                    continue
                }
                if (target.length >= 7 && abs(tok.length - target.length) <= 2 && charDist <= 2) {
                    bestScore = maxOf(bestScore, 75)
                    continue
                }
                if (targetSkel.length >= 4 && levenshtein(tokSkel, targetSkel) <= 1 && abs(tok.length - target.length) <= 2) {
                    bestScore = maxOf(bestScore, 72)
                    continue
                }

                // Tier 3: Accent-Forgiving Broad Acoustic / Clipped-Ending / Normalized Similarity
                val tokBroad = broadAcousticSkeleton(tok)
                if (targetBroad.length >= 2 && abs(tok.length - target.length) <= 3 && tokBroad == targetBroad) {
                    bestScore = maxOf(bestScore, 66)
                    continue
                }
                if (targetBroad.length >= 3 && abs(tok.length - target.length) <= 3 && levenshtein(tokBroad, targetBroad) <= 1) {
                    bestScore = maxOf(bestScore, 58)
                    continue
                }
                if (target.length >= 5 && tok.length >= 4 && (target.startsWith(tok) || tok.startsWith(target))) {
                    val ratio = minOf(tok.length, target.length).toFloat() / maxOf(tok.length, target.length).toFloat()
                    if (ratio >= 0.68f) {
                        bestScore = maxOf(bestScore, 56)
                        continue
                    }
                }
                if (target.length >= 7 && tok.length >= 4 && targetBroad.length >= 5 &&
                    abs(tok.length - target.length) <= 4 && levenshtein(tokBroad, targetBroad) <= 2
                ) {
                    bestScore = maxOf(bestScore, 52)
                    continue
                }
                if (target.length >= 5 && tok.length >= 4) {
                    val maxLen = maxOf(tok.length, target.length).toFloat()
                    if (charDist.toFloat() / maxLen <= 0.34f) {
                        bestScore = maxOf(bestScore, 50)
                    }
                }
            }
        }
        return bestScore
    }

    internal fun matchesTokens(spokenTokens: List<String>, targetRaw: String): Boolean {
        val target = targetRaw.trim().lowercase().replace(Regex("[^a-z]"), "")
        if (target.isEmpty()) return false
        val targetStem = stripSimpleInflection(target)
        val candidates = expandAdjacentTokens(spokenTokens)

        for (tok in candidates) {
            if (tok == target) return true
            if (HOMOPHONE_MAP[tok]?.contains(target) == true) return true
            val tokStem = stripSimpleInflection(tok)
            if (tokStem.length >= 3 && tokStem == targetStem) return true
            if (target.length >= 5 && abs(tok.length - target.length) <= 1 && levenshtein(tok, target) <= 1) {
                return true
            }
        }
        return false
    }

    internal fun matchesPhoneticOrFuzzy(spokenTokens: List<String>, targetRaw: String): Boolean {
        val target = targetRaw.trim().lowercase().replace(Regex("[^a-z]"), "")
        if (target.length < 3) return false
        val targetSkel = phoneticSkeleton(target)
        val candidates = expandAdjacentTokens(spokenTokens)

        if (target.length == 3) {
            if (targetSkel.length < 2) return false
            for (tok in candidates) {
                if (tok.length !in 2..4) continue
                if (phoneticSkeleton(tok) == targetSkel) return true
            }
            return false
        }

        for (tok in candidates) {
            if (tok.length < 3) continue
            if (abs(tok.length - target.length) <= 1 && levenshtein(tok, target) <= 1) {
                return true
            }
            if (target.length >= 7 && abs(tok.length - target.length) <= 2 && levenshtein(tok, target) <= 2) {
                return true
            }
            if (targetSkel.length >= 2) {
                val tokSkel = phoneticSkeleton(tok)
                if (tokSkel == targetSkel) return true
                if (targetSkel.length >= 4 && levenshtein(tokSkel, targetSkel) <= 1 && abs(tok.length - target.length) <= 2) {
                    return true
                }
            }
        }
        return false
    }

    internal fun broadAcousticSkeleton(raw: String): String {
        var w = raw.trim().lowercase().replace(Regex("[^a-z]"), "")
        if (w.isEmpty()) return ""
        if (w.startsWith("kn") || w.startsWith("gn") || w.startsWith("wr") || w.startsWith("ps")) {
            w = w.drop(1)
        }
        w = w.replace("tion", "S")
            .replace("sion", "S")
            .replace("tch", "S")
            .replace("ch", "S")
            .replace("sh", "S")
            .replace("th", "S")
            .replace("ph", "F")
            .replace("wh", "F")
            .replace("qu", "K")
            .replace("ck", "K")
            .replace(Regex("([aeiou])gh"), "$1")
            .replace("gh", "K")

        val mapped = StringBuilder(w.length)
        for (i in w.indices) {
            val ch = w[i]
            val out: Char? = when (ch) {
                'S', 'F', 'K' -> ch
                'p', 'b' -> 'P'
                't', 'd' -> 'T'
                'k', 'q' -> 'K'
                'c' -> {
                    val next = w.getOrNull(i + 1)
                    if (next == 'e' || next == 'i' || next == 'y') 'S' else 'K'
                }
                'g' -> {
                    val next = w.getOrNull(i + 1)
                    if (next == 'e' || next == 'i' || next == 'y') 'J' else 'K'
                }
                'j' -> 'J'
                'f', 'v', 'w' -> 'F'
                's', 'z', 'x' -> 'S'
                'l', 'r' -> 'L'
                'm', 'n' -> 'N'
                'h' -> if (mapped.isEmpty()) 'H' else null
                'a', 'e', 'i', 'o', 'u', 'y' -> ch
                else -> null
            }
            if (out != null) {
                mapped.append(out)
            }
        }
        var s = mapped.toString()
        if (s.length > 3 && s.endsWith('e')) {
            s = s.dropLast(1)
        }
        val sb = StringBuilder(s.length)
        for (i in s.indices) {
            val ch = s[i]
            val isVowel = ch in "aeiouy"
            val emitted = when {
                i == 0 && isVowel -> 'A'
                isVowel -> null
                else -> ch
            }
            if (emitted != null && (sb.isEmpty() || sb.last() != emitted)) {
                sb.append(emitted)
            }
        }
        return sb.toString()
    }

    internal fun phoneticSkeleton(raw: String): String {
        var w = raw.trim().lowercase().replace(Regex("[^a-z]"), "")
        if (w.isEmpty()) return ""
        if (w.startsWith("kn") || w.startsWith("gn") || w.startsWith("wr")) {
            w = w.drop(1)
        }
        w = w.replace("ph", "f")
            .replace("ck", "k")
            .replace("qu", "kw")
            .replace("sh", "S")
            .replace("ch", "C")
            .replace("th", "T")
            .replace("gh", "g")
            .replace("wh", "w")
            .replace('x', 's')
            .replace('z', 's')

        val mapped = StringBuilder(w.length)
        for (i in w.indices) {
            val ch = w[i]
            val out = when (ch) {
                'c' -> {
                    val next = w.getOrNull(i + 1)
                    if (next == 'e' || next == 'i' || next == 'y') 's' else 'k'
                }
                'j' -> 'g'
                else -> ch
            }
            if (mapped.isEmpty() || mapped.last() != out) {
                mapped.append(out)
            }
        }
        var s = mapped.toString()
        if (s.length > 3 && s.endsWith('e')) {
            s = s.dropLast(1)
        }
        val sb = StringBuilder(s.length)
        for (i in s.indices) {
            val ch = s[i]
            val isVowel = ch in "aeiouy"
            if (i == 0 || !isVowel) {
                if (sb.isEmpty() || sb.last() != ch) {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    private fun stripSimpleInflection(w: String): String = when {
        w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 4 && w.endsWith("es") -> w.dropLast(2)
        w.length > 4 && w.endsWith("ed") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> w
    }

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in a.indices) {
            curr[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                curr[j + 1] = minOf(curr[j] + 1, prev[j + 1] + 1, prev[j] + cost)
            }
            curr.copyInto(prev)
        }
        return prev[b.length]
    }
}

/**
 * Pure-Kotlin 3-lane Wagotabi-inspired Magic Familiar Defense simulation engine.
 *
 * - 1 -> 2 -> 3 enemy mages stand along the far frontline and steadily advance toward the player.
 * - Mages summon 3D alphabet familiars carrying English word cards at constant flight speed,
 *   staggered across 3 non-overlapping elevation tiers per lane, with summon rate increasing over time.
 * - Score = 1 x comboMultiplier (x1..x10); spoken misses do NOT reset combo (only close-range hits do).
 */
class VoiceDefenseEngine(
    private val random: Random = Random.Default,
) {
    var phase: VoiceDefensePhase = VoiceDefensePhase.READY
        private set
    var difficulty: VoiceDefenseDifficulty = VoiceDefenseDifficulty.STANDARD
        private set
    var lives: Int = MAX_LIVES
        private set
    var wave: Int = 1
        private set
    var score: Int = 0
        private set
    var combo: Int = 0
        private set
    var maxCombo: Int = 0
        private set
    var defeatedCount: Int = 0
        private set
    var mageFrontlineDistM: Float = INITIAL_MAGE_DIST_M
        private set
    var playerInvulnSec: Float = 0f
        private set

    val comboMultiplier: Int
        get() = combo.coerceIn(1, MAX_COMBO_MULTIPLIER)

    val activeMageLanes: List<DefenseLane>
        get() = when {
            defeatedCount >= THIRD_MAGE_UNLOCK_DEFEATS -> listOf(DefenseLane.CENTER, DefenseLane.LEFT, DefenseLane.RIGHT)
            defeatedCount >= SECOND_MAGE_UNLOCK_DEFEATS -> listOf(DefenseLane.CENTER, DefenseLane.LEFT)
            else -> listOf(DefenseLane.CENTER)
        }

    val activeMageCount: Int
        get() = activeMageLanes.size

    private val _enemies = ArrayList<DefenseEnemyState>()
    val enemies: List<DefenseEnemyState> get() = _enemies

    private val _damagedWords = ArrayList<WordEntry>()
    val damagedWords: List<WordEntry> get() = _damagedWords

    private var deck: MutableList<WordEntry> = mutableListOf()
    private var deckCursor = 0
    private var nextEnemyId = 1L

    private var spawnCooldownSec = 0f
    private var laneRoundRobin = 0
    private var lastKnownMageCount = 1
    private val laneElevationCursor = IntArray(3) { it }

    fun resetToReady(difficulty: VoiceDefenseDifficulty = VoiceDefenseDifficulty.STANDARD) {
        this.difficulty = difficulty
        _enemies.clear()
        _damagedWords.clear()
        lives = MAX_LIVES
        wave = 1
        score = 0
        combo = 0
        maxCombo = 0
        defeatedCount = 0
        mageFrontlineDistM = INITIAL_MAGE_DIST_M
        playerInvulnSec = 0f
        spawnCooldownSec = 0f
        laneRoundRobin = 0
        lastKnownMageCount = 1
        for (i in laneElevationCursor.indices) laneElevationCursor[i] = i
        phase = VoiceDefensePhase.READY
    }

    fun startNewGame(
        wordDeck: List<WordEntry>,
        difficulty: VoiceDefenseDifficulty = VoiceDefenseDifficulty.STANDARD,
        shuffleDeck: Boolean = true,
    ) {
        this.difficulty = difficulty
        val base = if (wordDeck.isNotEmpty()) wordDeck else FALLBACK_DECK
        deck = base.toMutableList()
        if (shuffleDeck && deck.size > 1) {
            deck.shuffle(random)
            VoiceDefenseWordSelector.spreadConsecutiveInitialLetters(deck)
        }
        deckCursor = 0
        _enemies.clear()
        _damagedWords.clear()
        lives = MAX_LIVES
        wave = 1
        score = 0
        combo = 0
        maxCombo = 0
        defeatedCount = 0
        mageFrontlineDistM = INITIAL_MAGE_DIST_M
        playerInvulnSec = 0f
        spawnCooldownSec = 0.25f
        laneRoundRobin = 0
        lastKnownMageCount = 1
        for (i in laneElevationCursor.indices) laneElevationCursor[i] = i
        phase = VoiceDefensePhase.PLAYING
    }

    fun currentSummonIntervalSec(): Float =
        (BASE_SUMMON_INTERVAL_SEC - defeatedCount * SUMMON_INTERVAL_DECAY_PER_DEFEAT)
            .coerceIn(MIN_SUMMON_INTERVAL_SEC, BASE_SUMMON_INTERVAL_SEC)

    fun step(
        dtSec: Float,
        enemySpeedMultiplier: Float = 1.0f,
        pauseSummoning: Boolean = false,
    ): StepEvents {
        val dt = dtSec.coerceIn(0f, 0.1f)
        val effSpeedMult = enemySpeedMultiplier.coerceIn(0f, 2.0f)
        if (phase == VoiceDefensePhase.READY || phase == VoiceDefensePhase.GAME_OVER) {
            return StepEvents()
        }

        val spawned = ArrayList<DefenseEnemyState>()
        val summonedLanes = ArrayList<DefenseLane>()
        val damageEvents = ArrayList<DefenseDamageEvent>()
        val removed = ArrayList<Long>()
        var unlockedLane: DefenseLane? = null
        var triggeredGameOver = false

        if (playerInvulnSec > 0f) {
            playerInvulnSec = (playerInvulnSec - dt).coerceAtLeast(0f)
        }

        val currentMageCount = activeMageCount
        if (currentMageCount > lastKnownMageCount) {
            unlockedLane = activeMageLanes.last()
            lastKnownMageCount = currentMageCount
            spawnCooldownSec = minOf(spawnCooldownSec, 0.35f)
        }

        if (phase == VoiceDefensePhase.PLAYING && !pauseSummoning && effSpeedMult > 0f) {
            mageFrontlineDistM = (mageFrontlineDistM - MAGE_ADVANCE_MPS * dt)
                .coerceAtLeast(MIN_MAGE_DIST_M)
        }

        if (phase == VoiceDefensePhase.PLAYING && !pauseSummoning) {
            spawnCooldownSec -= dt
            if (spawnCooldownSec <= 0f &&
                _enemies.count { it.state == EnemyLifeState.MARCHING } < MAX_ACTIVE_ENEMIES
            ) {
                val created = trySpawnEnemy()
                if (created != null) {
                    spawned.add(created)
                    summonedLanes.add(created.lane)
                    val baseInterval = currentSummonIntervalSec()
                    spawnCooldownSec = baseInterval * (0.88f + random.nextFloat() * 0.24f)
                } else {
                    spawnCooldownSec = 0.40f
                }
            }
        }

        val iter = _enemies.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            e.animPhase += dt
            if (e.hitFlashSec > 0f) {
                e.hitFlashSec = (e.hitFlashSec - dt).coerceAtLeast(0f)
            }

            when (e.state) {
                EnemyLifeState.MARCHING -> {
                    if (e.knockbackVelMps > 0.01f) {
                        e.distFromPlayerM = (e.distFromPlayerM + e.knockbackVelMps * dt)
                            .coerceAtMost(mageFrontlineDistM - 0.35f)
                        e.knockbackVelMps *= (1f - (dt * 6.5f).coerceIn(0f, 0.9f))
                    } else {
                        e.knockbackVelMps = 0f
                        e.distFromPlayerM -= e.speedMps * effSpeedMult * dt
                    }

                    // Reveal IPA phonetic hint as the familiar approaches the player
                    if (e.distFromPlayerM <= DANGER_HINT_DIST_M && e.hintLevel < 1) {
                        e.hintLevel = 1
                    }

                    if (e.distFromPlayerM <= ATTACK_DIST_M) {
                        e.distFromPlayerM = ATTACK_DIST_M
                        if (playerInvulnSec > 0f) {
                            removed.add(e.id)
                            iter.remove()
                        } else {
                            lives = (lives - 1).coerceAtLeast(0)
                            playerInvulnSec = HIT_INVULN_SEC
                            combo = 0
                            _damagedWords.add(e.wordEntry)
                            val isOver = lives <= 0
                            damageEvents.add(
                                DefenseDamageEvent(
                                    enemyId = e.id,
                                    wordEntry = e.wordEntry,
                                    remainingLives = lives,
                                    isGameOver = isOver,
                                )
                            )
                            if (isOver) {
                                phase = VoiceDefensePhase.GAME_OVER
                                triggeredGameOver = true
                                removed.add(e.id)
                                iter.remove()
                            } else {
                                e.state = EnemyLifeState.ATTACKING
                                e.attackAnimSec = 0f
                                e.hitFlashSec = 0.36f
                            }
                        }
                    }
                }
                EnemyLifeState.ATTACKING -> {
                    e.attackAnimSec += dt
                    if (e.attackAnimSec >= ATTACK_LUNGE_DURATION_SEC) {
                        removed.add(e.id)
                        iter.remove()
                    }
                }
                EnemyLifeState.DYING -> {
                    e.dyingAnimSec += dt
                    if (e.dyingAnimSec >= DYING_DURATION_SEC) {
                        removed.add(e.id)
                        iter.remove()
                    }
                }
            }
        }

        return StepEvents(
            spawnedEnemies = spawned,
            damageEvents = damageEvents,
            removedEnemyIds = removed,
            waveCleared = null,
            gameOver = triggeredGameOver,
            unlockedMageLane = unlockedLane,
            summonedByLanes = summonedLanes,
        )
    }

    fun applyVoiceShot(
        rawText: String,
        targetScale: Float = 1.0f,
        lockedEnemyId: Long? = null,
    ): VoiceShotOutcome {
        val cleaned = VoiceLoudnessMapper.cleanSenseVoiceText(rawText)
        if (phase != VoiceDefensePhase.PLAYING || cleaned.isEmpty()) {
            return VoiceShotOutcome.Miss(cleaned, 1.0f)
        }

        // Wrong spoken word does NOT reset combo (offline ASR tolerance)
        val target = VoiceDefenseWordMatcher.matchSpokenText(cleaned, _enemies, lockedEnemyId)
            ?: return VoiceShotOutcome.Miss(cleaned, 1.0f)

        target.hp = 0
        target.hitFlashSec = 0.28f
        target.state = EnemyLifeState.DYING
        target.dyingAnimSec = 0f
        defeatedCount += 1
        combo += 1
        if (combo > maxCombo) maxCombo = combo
        wave = 1 + defeatedCount / 10

        val delta = comboMultiplier
        score += delta

        return VoiceShotOutcome.Hit(
            primaryEnemyId = target.id,
            matchedWord = target.wordEntry,
            cleanedSpoken = cleaned,
            targetScale = 1.0f,
            isCrit = false,
            killed = true,
            aoeEnemyIds = emptyList(),
            scoreDelta = delta,
        )
    }

    fun revealHint(preferredEnemyId: Long?): DefenseEnemyState? {
        val active = _enemies.filter { it.state == EnemyLifeState.MARCHING }
        if (active.isEmpty()) return null
        val target = preferredEnemyId?.let { id -> active.firstOrNull { it.id == id } }
            ?: active.minByOrNull { it.distFromPlayerM }
            ?: return null
        target.hintLevel = (target.hintLevel + 1).coerceAtMost(2)
        return target
    }

    fun nearestMarchingEnemy(): DefenseEnemyState? =
        _enemies.filter { it.state == EnemyLifeState.MARCHING }.minByOrNull { it.distFromPlayerM }

    fun healOneLife(): Boolean {
        if (phase == VoiceDefensePhase.GAME_OVER || lives >= MAX_LIVES) return false
        lives = (lives + 1).coerceAtMost(MAX_LIVES)
        return true
    }

    fun grantBonusScore(points: Int) {
        if (phase != VoiceDefensePhase.GAME_OVER && points > 0) {
            score += points
        }
    }

    fun triggerEmpStun(): List<Long> {
        if (phase != VoiceDefensePhase.PLAYING) return emptyList()
        val affected = ArrayList<Long>()
        for (e in _enemies) {
            if (e.state == EnemyLifeState.MARCHING) {
                e.hitFlashSec = 0.40f
                e.knockbackVelMps = maxOf(e.knockbackVelMps, 1.1f)
                affected.add(e.id)
            }
        }
        return affected
    }

    private fun trySpawnEnemy(): DefenseEnemyState? {
        val unlockedLanes = activeMageLanes
        val spawnDist = (mageFrontlineDistM - MAGE_SUMMON_FORWARD_OFFSET_M).coerceAtLeast(MIN_MAGE_DIST_M - 0.35f)
        val candidates = ArrayList<DefenseLane>(unlockedLanes.size)
        for (i in unlockedLanes.indices) {
            val lane = unlockedLanes[(laneRoundRobin + i) % unlockedLanes.size]
            val blockedAtGate = _enemies.any {
                it.lane == lane &&
                    it.state == EnemyLifeState.MARCHING &&
                    it.distFromPlayerM > spawnDist - MIN_SPAWN_GAP_M
            }
            if (!blockedAtGate) {
                candidates.add(lane)
            }
        }
        if (candidates.isEmpty()) return null
        val minCount = candidates.minOf { lane -> _enemies.count { it.lane == lane && it.state == EnemyLifeState.MARCHING } }
        val leastPopulated = candidates.filter { lane ->
            _enemies.count { it.lane == lane && it.state == EnemyLifeState.MARCHING } == minCount
        }
        val chosenLane = leastPopulated[random.nextInt(leastPopulated.size)]
        laneRoundRobin = (laneRoundRobin + 1) % unlockedLanes.size

        val tier = laneElevationCursor[chosenLane.index] % ELEVATION_TIERS_M.size
        laneElevationCursor[chosenLane.index] = (tier + 1) % ELEVATION_TIERS_M.size
        val elevY = ELEVATION_TIERS_M[tier]

        val word = nextWordFromDeck()
        val enemy = DefenseEnemyState(
            id = nextEnemyId++,
            lane = chosenLane,
            archetype = EnemyArchetype.AERIAL,
            wordEntry = word,
            distFromPlayerM = spawnDist,
            elevationTier = tier,
            elevationYOffsetM = elevY,
            speedMps = FAMILIAR_SPEED_MPS,
            hp = 1,
            maxHp = 1,
            hintLevel = 0,
        )
        _enemies.add(enemy)
        return enemy
    }

    private fun nextWordFromDeck(): WordEntry {
        if (deck.isEmpty()) {
            deck = FALLBACK_DECK.toMutableList()
            deck.shuffle(random)
        }
        if (deckCursor >= deck.size) {
            deckCursor = 0
            if (deck.size > 1) {
                deck.shuffle(random)
                VoiceDefenseWordSelector.spreadConsecutiveInitialLetters(deck)
            }
        }
        return deck[deckCursor++]
    }

    companion object {
        const val MAX_LIVES = 3
        const val INITIAL_MAGE_DIST_M = 9.20f
        const val MIN_MAGE_DIST_M = 4.20f
        const val MAGE_ADVANCE_MPS = 0.10f
        const val MAGE_SUMMON_FORWARD_OFFSET_M = 0.45f
        const val SPAWN_DIST_M = INITIAL_MAGE_DIST_M
        const val ATTACK_DIST_M = 0.65f
        const val DANGER_HINT_DIST_M = 3.40f
        const val CRITICAL_HINT_DIST_M = 1.90f
        const val FAMILIAR_SPEED_MPS = 0.92f
        const val BASE_SUMMON_INTERVAL_SEC = 2.65f
        const val MIN_SUMMON_INTERVAL_SEC = 0.95f
        const val SUMMON_INTERVAL_DECAY_PER_DEFEAT = 0.055f
        const val SECOND_MAGE_UNLOCK_DEFEATS = 6
        const val THIRD_MAGE_UNLOCK_DEFEATS = 15
        const val MAX_COMBO_MULTIPLIER = 10
        const val HIT_INVULN_SEC = 1.20f
        const val MIN_SPAWN_GAP_M = 1.25f
        const val MAX_ACTIVE_ENEMIES = 10
        const val ATTACK_LUNGE_DURATION_SEC = 0.28f
        const val DYING_DURATION_SEC = 0.30f
        const val CRIT_SCALE_THRESHOLD = 999f // Loud-shout crit disabled

        /**
         * Three staggered hover elevations per lane so familiars and their under-slung word cards
         * never clip the floor and never occlude rear words in the same lane.
         */
        val ELEVATION_TIERS_M = floatArrayOf(0.56f, 1.02f, 1.48f)

        /**
         * Randomly draws 3 distinct anime mages from [DuelCharacterRoster.characters] for a Defense run
         * (assigned to CENTER -> LEFT -> RIGHT), avoiding repeating [previousCenterId] as the starter.
         */
        fun pickRandomDefenseMageLineup(
            previousCenterId: String? = null,
            random: Random = Random.Default,
        ): Map<DefenseLane, DuelCharacterProfile> {
            val roster = DuelCharacterRoster.characters
            if (roster.isEmpty()) return emptyMap()
            val shuffled = roster.shuffled(random).toMutableList()
            if (previousCenterId != null && shuffled.size > 1 && shuffled[0].id == previousCenterId) {
                val swapIdx = shuffled.indexOfFirst { it.id != previousCenterId }
                if (swapIdx > 0) {
                    val tmp = shuffled[0]
                    shuffled[0] = shuffled[swapIdx]
                    shuffled[swapIdx] = tmp
                }
            }
            val lanes = listOf(DefenseLane.CENTER, DefenseLane.LEFT, DefenseLane.RIGHT)
            return buildMap {
                for (i in lanes.indices) {
                    put(lanes[i], shuffled[i % shuffled.size])
                }
            }
        }

        /**
         * Formats English hint text only once an enemy reaches danger range ([hintLevel] >= 1).
         * Returns empty string while [hintLevel] == 0 so distant enemies display Chinese only.
         */
        fun formatHintText(word: String, hintLevel: Int): String {
            if (hintLevel <= 0) return ""
            val clean = word.trim()
            if (clean.isEmpty()) return ""
            val chars = clean.toCharArray()
            return buildString {
                for (i in chars.indices) {
                    if (i > 0) append(' ')
                    val c = chars[i]
                    val reveal = when {
                        !c.isLetter() -> true
                        hintLevel == 1 -> i == 0
                        else -> i <= 1 || (clean.length >= 4 && i == chars.lastIndex)
                    }
                    append(if (reveal) c else '_')
                }
            }
        }

        private val FALLBACK_DECK = listOf(
            WordEntry(id = "fb_courage", word = "courage", meaningZh = "勇气"),
            WordEntry(id = "fb_sprint", word = "sprint", meaningZh = "冲刺"),
            WordEntry(id = "fb_energy", word = "energy", meaningZh = "活力"),
            WordEntry(id = "fb_giant", word = "giant", meaningZh = "巨大"),
            WordEntry(id = "fb_balloon", word = "balloon", meaningZh = "气球"),
            WordEntry(id = "fb_rocket", word = "rocket", meaningZh = "火箭"),
            WordEntry(id = "fb_burger", word = "burger", meaningZh = "汉堡"),
            WordEntry(id = "fb_power", word = "power", meaningZh = "动力"),
        )
    }
}
