package com.echoloci.spatial.game

import com.echoloci.spatial.model.VoiceDefenseDifficulty
import com.echoloci.spatial.model.VoiceDefensePhase
import com.echoloci.spatial.model.WordEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DuelOrbEngineTest {

    private fun sampleDeck(count: Int = 18): List<WordEntry> {
        val pairs = listOf(
            "courage" to "勇气",
            "victory" to "胜利",
            "thunder" to "雷霆",
            "wisdom" to "智慧",
            "harmony" to "和谐",
            "fortune" to "幸运",
            "horizon" to "地平线",
            "lantern" to "灯笼",
            "phoenix" to "凤凰",
            "whisper" to "低语",
            "miracle" to "奇迹",
            "crystal" to "水晶",
            "cascade" to "瀑布",
            "meadow" to "草地",
            "journey" to "旅程",
            "shield" to "盾牌",
            "anchor" to "锚",
            "summit" to "巅峰",
        )
        return pairs.take(count).mapIndexed { i, (w, zh) ->
            WordEntry(id = "w_$i", word = w, meaningZh = zh)
        }
    }

    @Test
    fun startNewGame_progressesOrbCountByStageDifficulty() {
        val engine = DuelOrbEngine()
        // Stage 1 (Lina, maxOrbs=4): 1 -> 2 -> 3 -> 4 -> 4
        engine.startNewGame(sampleDeck(), VoiceDefenseDifficulty.STANDARD, Random(1), startStageIndex = 1)
        assertEquals(VoiceDefensePhase.PLAYING, engine.phase)
        assertEquals("lina", engine.currentCharacter.id)
        assertEquals(100, engine.playerHp)
        assertEquals(90, engine.enemyHp)
        assertEquals(1, engine.orbs.size)
        assertEquals(1, engine.activeOrbitingWords().size)
        assertEquals(1, engine.totalOrbCount())

        engine.spawnNextWave()
        assertEquals(2, engine.orbs.size)
        engine.spawnNextWave()
        assertEquals(3, engine.orbs.size)
        engine.spawnNextWave()
        assertEquals(4, engine.orbs.size)
        engine.spawnNextWave()
        assertEquals(4, engine.orbs.size)

        // Stage 4 (Claude, maxOrbs=5): starts at 3 -> 4 -> 5
        engine.startNewGame(sampleDeck(), VoiceDefenseDifficulty.STANDARD, Random(1), startStageIndex = 4)
        assertEquals("claudie", engine.currentCharacter.id)
        assertEquals(3, engine.orbs.size)
        engine.spawnNextWave()
        assertEquals(4, engine.orbs.size)
        engine.spawnNextWave()
        assertEquals(5, engine.orbs.size)
        engine.spawnNextWave()
        assertEquals(5, engine.orbs.size)

        // Stage 8 (Aurelia Boss, maxOrbs=6): starts at 4 -> 5 -> 6
        engine.startNewGame(sampleDeck(), VoiceDefenseDifficulty.STANDARD, Random(1), startStageIndex = 8)
        assertEquals("aurelia", engine.currentCharacter.id)
        assertEquals(150, engine.enemyHp)
        assertEquals(4, engine.orbs.size)
        engine.spawnNextWave()
        assertEquals(5, engine.orbs.size)
        engine.spawnNextWave()
        assertEquals(6, engine.orbs.size)
        engine.spawnNextWave()
        assertEquals(6, engine.orbs.size)
    }

    @Test
    fun tryMatchSpoken_matchesAnyOrderAndPreventsDoubleMatch() {
        val engine = DuelOrbEngine()
        engine.startNewGame(sampleDeck(), VoiceDefenseDifficulty.STANDARD, Random(1), startStageIndex = 1)
        engine.spawnNextWave()
        engine.spawnNextWave()
        engine.spawnNextWave() // 4 orbs in stage 1 wave 4

        // Match the 4th orb out of order
        val targetOrb = engine.orbs[3]
        val firstMatch = engine.tryMatchSpoken(targetOrb.wordEntry.word, targetScale = 1.1f)
        assertNotNull(firstMatch)
        assertEquals(targetOrb.orbId, firstMatch!!.orbId)
        assertFalse(firstMatch.isCrit)
        assertEquals(DuelOrbEngine.BASE_ORB_DAMAGE, firstMatch.damageToApply)
        assertEquals(DuelOrbStatus.INCOMING_SHOT, targetOrb.status)

        // Speaking the same word again while in flight must not double-match
        val duplicateMatch = engine.tryMatchSpoken(targetOrb.wordEntry.word, targetScale = 1.6f)
        assertNull(duplicateMatch)

        // Loudness >= crit threshold deals CRIT_ORB_DAMAGE
        val critOrb = engine.orbs[0]
        val critMatch = engine.tryMatchSpoken(
            critOrb.wordEntry.word,
            targetScale = VoiceDefenseEngine.CRIT_SCALE_THRESHOLD + 0.1f,
        )
        assertNotNull(critMatch)
        assertTrue(critMatch!!.isCrit)
        assertEquals(DuelOrbEngine.CRIT_ORB_DAMAGE, critMatch.damageToApply)
    }

    @Test
    fun clearingAllOrbs_triggersAllClearBonusDamageAndStreak() {
        val engine = DuelOrbEngine()
        engine.startNewGame(sampleDeck(), VoiceDefenseDifficulty.STANDARD, Random(3))
        engine.spawnNextWave()
        engine.spawnNextWave() // 3 orbs
        val initialEnemyHp = engine.enemyHp

        var lastImpact: DuelOrbEngine.ImpactResult? = null
        val snapshot = engine.orbs.toList()
        for ((idx, orb) in snapshot.withIndex()) {
            val match = engine.tryMatchSpoken(orb.wordEntry.word, targetScale = 1.0f)
            assertNotNull(match)
            assertEquals(idx == snapshot.lastIndex, match!!.triggersAllClear)
            engine.markOrbStrikeReturning(orb.orbId)
            lastImpact = engine.applyTransformedOrbImpact(orb.orbId)
        }

        assertNotNull(lastImpact)
        assertTrue(lastImpact!!.allClearTriggered)
        assertEquals(1, engine.allClearStreak)
        val expectedHp = (initialEnemyHp - (snapshot.size * DuelOrbEngine.BASE_ORB_DAMAGE + DuelOrbEngine.ALL_CLEAR_BONUS_DAMAGE))
            .coerceAtLeast(0)
        assertEquals(expectedHp, engine.enemyHp)
    }

    @Test
    fun timerStep_revealsAutoHintsInStandardAndFiresEnemyCountersOnTimeout() {
        val engine = DuelOrbEngine()
        engine.startNewGame(sampleDeck(), VoiceDefenseDifficulty.STANDARD, Random(4))
        engine.spawnNextWave()
        engine.spawnNextWave() // 3 orbs in Stage 1 Wave 3 (STANDARD)

        // Match 1 orb first
        val m1 = engine.tryMatchSpoken(engine.orbs[1].wordEntry.word, 1.0f)!!
        engine.markOrbStrikeReturning(m1.orbId)
        engine.applyTransformedOrbImpact(m1.orbId)

        // Advance timer down to <= 4.0s -> auto-hints reveal on remaining 2 orbiting orbs
        val hintStep = engine.stepTimer(engine.turnDurationSec - 3.5f)
        assertEquals(2, hintStep.autoHintRevealedOrbIds.size)
        assertTrue(hintStep.counterOrbIds.isEmpty())

        // Advance past 0 -> 2 remaining orbs become ENEMY_COUNTER
        val timeoutStep = engine.stepTimer(4.0f)
        assertEquals(2, timeoutStep.counterOrbIds.size)
        assertEquals(DuelRoundState.RESOLVING_COUNTER, engine.roundState)
        assertEquals(0, engine.combo)

        // Apply both counter hits -> player loses 2 * 12 = 24 HP and records damagedWords
        var lastCounter: DuelOrbEngine.CounterHitResult? = null
        for (cid in timeoutStep.counterOrbIds) {
            lastCounter = engine.applyEnemyCounterHit(cid)
        }
        assertNotNull(lastCounter)
        assertTrue(lastCounter!!.allCountersResolved)
        assertFalse(lastCounter.isGameOver)
        assertEquals(100 - 2 * DuelOrbEngine.ENEMY_COUNTER_DAMAGE, engine.playerHp)
        assertEquals(2, engine.damagedWords.size)
    }

    @Test
    fun defeatingOpponent_advancesStageAndHealsPlayer() {
        val engine = DuelOrbEngine()
        engine.startNewGame(sampleDeck(), VoiceDefenseDifficulty.STANDARD, Random(5))

        // Take 1 counter hit first so player HP < 100
        val timeoutStep = engine.stepTimer(engine.turnDurationSec + 0.5f)
        for (cid in timeoutStep.counterOrbIds) {
            engine.applyEnemyCounterHit(cid)
        }
        val damagedHp = engine.playerHp
        assertTrue(damagedHp < 100)

        // Spawn waves and deal lethal crit hits until Lina (90 HP) is defeated
        engine.spawnNextWave()
        var defeated = false
        var safety = 0
        while (!defeated && safety < 6) {
            safety++
            for (orb in engine.orbs.toList()) {
                val match = engine.tryMatchSpoken(
                    orb.wordEntry.word,
                    targetScale = VoiceDefenseEngine.CRIT_SCALE_THRESHOLD + 0.3f,
                ) ?: continue
                engine.markOrbStrikeReturning(match.orbId)
                val impact = engine.applyTransformedOrbImpact(match.orbId)
                if (impact?.enemyDefeated == true) {
                    defeated = true
                    break
                }
            }
            if (!defeated) {
                engine.spawnNextWave()
            }
        }

        assertTrue(defeated)
        assertEquals(DuelRoundState.OPPONENT_DEFEATED, engine.roundState)
        assertEquals(1, engine.defeatedCount)

        engine.advanceToNextStage()
        assertEquals(2, engine.stageIndex)
        assertEquals("yukino", engine.currentCharacter.id)
        assertEquals(DuelRoundState.ACTIVE_WAVE, engine.roundState)
        assertFalse(engine.isArmorBroken)
        assertEquals((damagedHp + DuelOrbEngine.STAGE_WIN_HEAL_HP).coerceAtMost(100), engine.playerHp)
        assertEquals(2, engine.orbs.size)
    }

    @Test
    fun introPhase_pausesTimerAndBlocksMatchingUntilFinished() {
        val engine = DuelOrbEngine()
        engine.startNewGame(sampleDeck(), VoiceDefenseDifficulty.STANDARD, Random(6))
        engine.enterIntroPhase()
        assertEquals(DuelRoundState.INTRO, engine.roundState)
        assertTrue(engine.activeOrbitingWords().isEmpty())

        val initialTime = engine.turnTimeLeftSec
        engine.stepTimer(2.0f)
        assertEquals(initialTime, engine.turnTimeLeftSec, 0.001f)
        assertNull(engine.tryMatchSpoken(engine.orbs[0].wordEntry.word, 1.5f))

        engine.finishIntroPhase()
        assertEquals(DuelRoundState.ACTIVE_WAVE, engine.roundState)
        assertEquals(1, engine.activeOrbitingWords().size)
        assertNotNull(engine.tryMatchSpoken(engine.orbs[0].wordEntry.word, 1.5f))
    }

    @Test
    fun armorBreak_triggersOnceAtLowHpAndResetsOnNextStage() {
        val engine = DuelOrbEngine()
        engine.startNewGame(sampleDeck(), VoiceDefenseDifficulty.STANDARD, Random(7))
        // Lina has 90 HP; 45% threshold is 40.5 HP.
        var triggeredCount = 0
        var waves = 0
        while (!engine.isArmorBroken && waves < 4) {
            waves++
            for (orb in engine.orbs.toList()) {
                val match = engine.tryMatchSpoken(
                    orb.wordEntry.word,
                    VoiceDefenseEngine.CRIT_SCALE_THRESHOLD + 0.2f,
                ) ?: continue
                engine.markOrbStrikeReturning(match.orbId)
                val impact = engine.applyTransformedOrbImpact(match.orbId)!!
                if (impact.armorBreakTriggered) triggeredCount++
            }
            if (!engine.isArmorBroken && engine.roundState != DuelRoundState.OPPONENT_DEFEATED) {
                engine.spawnNextWave()
            }
        }
        assertTrue(engine.isArmorBroken)
        assertEquals(1, triggeredCount)

        engine.advanceToNextStage()
        assertFalse(engine.isArmorBroken)
    }

    @Test
    fun stripChinesePosPrefix_stripsPartOfSpeechTagsAndKeepsFallback() {
        assertEquals("勇气", stripChinesePosPrefix("n. 勇气"))
        assertEquals("适应；改编", stripChinesePosPrefix("vt.&vi. 适应；改编"))
        assertEquals("快速的", stripChinesePosPrefix("adj./adv. 快速的"))
        assertEquals("没有词性", stripChinesePosPrefix("没有词性"))
        assertEquals("n.", stripChinesePosPrefix("n."))
    }

    @Test
    fun tryMatchSpoken_prefersExactOrbOverFuzzyAndSupportsForgivingMatchWhenAbsent() {
        val engine = DuelOrbEngine()
        val confusableDeck = listOf(
            WordEntry(id = "w_light", word = "light", meaningZh = "光"),
            WordEntry(id = "w_right", word = "right", meaningZh = "右"),
            WordEntry(id = "w_velvet", word = "velvet", meaningZh = "天鹅绒"),
        )
        engine.startNewGame(confusableDeck, VoiceDefenseDifficulty.CHALLENGE, Random(1))
        // Challenge stage 1 wave 1 has 2 orbs: ensure we test with both "light" and "right" orbiting
        engine.orbs.clear()
        engine.orbs.add(DuelOrbSlot(slotIndex = 0, orbId = 1L, wordEntry = confusableDeck[0]))
        engine.orbs.add(DuelOrbSlot(slotIndex = 1, orbId = 2L, wordEntry = confusableDeck[1]))

        // Speaking "right" hits orbId=2 ("right") rather than earlier fuzzy orbId=1 ("light")
        val exactHit = engine.tryMatchSpoken("right", targetScale = 1.0f)
        assertNotNull(exactHit)
        assertEquals(2L, exactHit!!.orbId)

        // Now only "light" (orbId=1) remains orbiting -> saying "right" falls back to forgiving match on "light"
        val fuzzyFallbackHit = engine.tryMatchSpoken("right", targetScale = 1.0f)
        assertNotNull(fuzzyFallbackHit)
        assertEquals(1L, fuzzyFallbackHit!!.orbId)
    }
}
