package com.echoloci.spatial.game

import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.scene.AimVec3
import com.echoloci.spatial.scene.HandGravityGestureMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VoiceAgentGameLogicTest {

    @Test
    fun `combo damage scales at 20 and 40 and caps at 3 while multiplier keeps growing`() {
        assertEquals(1, VoiceAgentGameLogic.computeComboDamage(0))
        assertEquals(1, VoiceAgentGameLogic.computeComboDamage(19))
        assertEquals(2, VoiceAgentGameLogic.computeComboDamage(20))
        assertEquals(2, VoiceAgentGameLogic.computeComboDamage(39))
        assertEquals(3, VoiceAgentGameLogic.computeComboDamage(40))
        assertEquals(3, VoiceAgentGameLogic.computeComboDamage(60))
        assertEquals(3, VoiceAgentGameLogic.computeComboDamage(120))

        assertEquals(1.0f, VoiceAgentGameLogic.computeScoreMultiplier(0), 1e-4f)
        assertEquals(3.0f, VoiceAgentGameLogic.computeScoreMultiplier(20), 1e-4f)
        assertEquals(5.0f, VoiceAgentGameLogic.computeScoreMultiplier(40), 1e-4f)
        assertTrue(VoiceAgentGameLogic.computeScoreMultiplier(65) > VoiceAgentGameLogic.computeScoreMultiplier(40))
    }

    @Test
    fun `evaluateWordHit enforces initial letter, increments combo on new words, and resets on duplicate word`() {
        val used = mutableSetOf<String>()

        // Wrong initial letter -> Immune
        val immune = VoiceAgentGameLogic.evaluateWordHit(
            spokenWords = listOf("banana", "berry"),
            monsterLetter = 'A',
            usedWords = used,
            currentCombo = 25,
        )
        assertTrue(immune is WordHitResult.Immune)
        assertEquals('A', (immune as WordHitResult.Immune).expectedLetter)
        assertTrue(used.isEmpty())

        // Matching new word at combo 19 -> combo 20 -> 2 damage
        val hitNew = VoiceAgentGameLogic.evaluateWordHit(
            spokenWords = listOf("apple"),
            monsterLetter = 'A',
            usedWords = used,
            currentCombo = 19,
        ) as WordHitResult.Hit
        assertTrue(hitNew.isNewWord)
        assertEquals("apple", hitNew.matchedWord)
        assertEquals(20, hitNew.newCombo)
        assertEquals(2, hitNew.damage)
        assertTrue("apple" in used)

        // Matching new word at combo 39 -> combo 40 -> 3 damage
        val hit40 = VoiceAgentGameLogic.evaluateWordHit(
            spokenWords = listOf("astronaut"),
            monsterLetter = 'a',
            usedWords = used,
            currentCombo = 39,
        ) as WordHitResult.Hit
        assertTrue(hit40.isNewWord)
        assertEquals(40, hit40.newCombo)
        assertEquals(3, hit40.damage)

        // Reusing already-used word -> 1 damage, combo resets to 0
        val hitDup = VoiceAgentGameLogic.evaluateWordHit(
            spokenWords = listOf("apple"),
            monsterLetter = 'A',
            usedWords = used,
            currentCombo = 40,
        ) as WordHitResult.Hit
        assertFalse(hitDup.isNewWord)
        assertEquals(0, hitDup.newCombo)
        assertEquals(1, hitDup.damage)
        assertEquals(1.0f, hitDup.scoreMultiplier, 1e-4f)
    }

    @Test
    fun `stage scheduler spawns timed waves, pauses at Mid-Boss, resumes after Mid-Boss, and spawns Double Final-Boss in Stage 2`() {
        val scheduler = AgentStageScheduler(startStage = 1)
        assertEquals(1, scheduler.stage)

        // Advance past first wave trigger (~0.8s) using valid frame steps (clamped at 0.25s/step)
        var firstWave = StageStepResult()
        for (i in 0 until 4) {
            val res = scheduler.step(dtSec = 0.25f, activeMobCount = 0, activeBossCount = 0)
            if (res.mobsToSpawn > 0) {
                firstWave = res
                break
            }
        }
        assertTrue(firstWave.mobsToSpawn >= 1)
        assertFalse(firstWave.timelinePausedForBoss)

        // Step in small increments until Mid-Boss (~60s) triggers
        var midBossStep: StageStepResult? = null
        for (i in 0 until 400) {
            val res = scheduler.step(dtSec = 0.2f, activeMobCount = 1, activeBossCount = 0)
            if (res.bossKind == StageEventKind.MID_BOSS) {
                midBossStep = res
                break
            }
        }
        assertNotNull("Mid-Boss should trigger around 60s", midBossStep)
        assertEquals(1, midBossStep!!.bossesToSpawn)
        assertTrue(scheduler.timelinePausedForBoss)

        val pausedElapsed = scheduler.stageElapsedSec
        // While Mid-Boss is alive (activeBossCount = 1), timer stays paused and no spawns occur
        val whileBossAlive = scheduler.step(dtSec = 0.25f, activeMobCount = 1, activeBossCount = 1)
        assertEquals(0, whileBossAlive.mobsToSpawn)
        assertEquals(0, whileBossAlive.bossesToSpawn)
        assertTrue(whileBossAlive.timelinePausedForBoss)
        assertEquals(pausedElapsed, scheduler.stageElapsedSec, 1e-4f)

        // Defeat Mid-Boss -> timeline resumes
        val resumed = scheduler.step(dtSec = 0.2f, activeMobCount = 1, activeBossCount = 0)
        assertFalse(resumed.timelinePausedForBoss)
        assertFalse(scheduler.timelinePausedForBoss)

        // Continue until Final-Boss (~120s)
        var finalBossStep: StageStepResult? = null
        for (i in 0 until 400) {
            val res = scheduler.step(dtSec = 0.2f, activeMobCount = 0, activeBossCount = 0)
            if (res.bossKind == StageEventKind.FINAL_BOSS) {
                finalBossStep = res
                break
            }
        }
        assertNotNull("Final-Boss should trigger around 120s", finalBossStep)
        assertEquals(1, finalBossStep!!.bossesToSpawn)
        assertTrue(scheduler.timelinePausedForBoss)

        // Defeating Final-Boss with remaining mobs waits until mobs are 0, then clears Stage 1 -> Stage 2
        val waitMobs = scheduler.step(dtSec = 0.2f, activeMobCount = 1, activeBossCount = 0)
        assertNull(waitMobs.stageCleared)
        val stageClear = scheduler.step(dtSec = 0.2f, activeMobCount = 0, activeBossCount = 0)
        assertEquals(1, stageClear.stageCleared)
        assertEquals(2, scheduler.stage)

        // Stage 2 Final-Boss should spawn 2 Bosses (Double Boss)
        val stage2Timeline = VoiceAgentGameLogic.buildStageTimeline(2)
        val stage2Final = stage2Timeline.last()
        assertEquals(StageEventKind.FINAL_BOSS, stage2Final.kind)
        assertEquals(2, stage2Final.count)
    }

    @Test
    fun `scatter offsets spread multiple bullets and extractCandidateWords cleans SenseVoice tags`() {
        val offsets = VoiceAgentGameLogic.computeScatterOffsetsDeg(
            count = 5,
            maxYawSpreadDeg = 20f,
            maxPitchSpreadDeg = 8f,
            random = Random(7),
        )
        assertEquals(5, offsets.size)
        assertTrue(offsets.first().first < offsets.last().first)

        val words = VoiceAgentGameLogic.extractCandidateWords("<|en|><|EMO_HAPPY|> Apple, apricot! Apple?")
        assertEquals(listOf("apple", "apricot"), words)
    }

    @Test
    fun `balanced height selector spreads concurrent mobs across LOW, MID, HIGH and keeps Boss centered`() {
        val rng = Random(123)
        val pickedTiers = mutableListOf<AgentHeightTier>()
        repeat(3) {
            val pick = VoiceAgentGameLogic.pickBalancedHeightOffset(
                existingTiers = pickedTiers,
                isBoss = false,
                random = rng,
            )
            pickedTiers.add(pick.tier)
            when (pick.tier) {
                AgentHeightTier.LOW -> assertTrue(pick.heightOffsetM in -0.55f..-0.30f)
                AgentHeightTier.MID -> assertTrue(pick.heightOffsetM in -0.12f..0.12f)
                AgentHeightTier.HIGH -> assertTrue(pick.heightOffsetM in 0.22f..0.40f)
            }
        }
        assertEquals(
            setOf(AgentHeightTier.LOW, AgentHeightTier.MID, AgentHeightTier.HIGH),
            pickedTiers.toSet(),
        )

        val bossPick = VoiceAgentGameLogic.pickBalancedHeightOffset(
            existingTiers = pickedTiers,
            isBoss = true,
            random = rng,
        )
        assertEquals(AgentHeightTier.MID, bossPick.tier)
        assertTrue(bossPick.heightOffsetM in -0.22f..0.05f)
    }

    @Test
    fun `agent rank grading and 360 offscreen radar classify threats accurately`() {
        assertEquals("C", VoiceAgentGameLogic.computeAgentRank(score = 400, maxCombo = 3, uniqueWords = 4, stage = 1))
        assertEquals("B", VoiceAgentGameLogic.computeAgentRank(score = 1800, maxCombo = 10, uniqueWords = 12, stage = 1))
        assertEquals("A", VoiceAgentGameLogic.computeAgentRank(score = 4500, maxCombo = 22, uniqueWords = 26, stage = 2))
        assertEquals("S", VoiceAgentGameLogic.computeAgentRank(score = 9200, maxCombo = 42, uniqueWords = 48, stage = 3))

        val radar = VoiceAgentGameLogic.computeOffscreenRadar(
            relativeYawDegs = listOf(0f, 25f, -60f, -95f, 80f, 150f, -170f),
        )
        assertEquals(2, radar.leftCount)
        assertEquals(1, radar.rightCount)
        assertEquals(2, radar.behindCount)
    }

    @Test
    fun `wave formations cover 10 choreographed patterns, avoid consecutive repeats, and support staggered spawns`() {
        assertTrue(VoiceAgentGameLogic.mobSpeedForStage(1) in 0.08f..0.14f)
        assertTrue(VoiceAgentGameLogic.bossSpeedForStage(1) in 0.05f..0.10f)
        assertEquals(10, AgentFormationKind.entries.size)

        val rng = Random(2027)
        val stage1Kinds = mutableSetOf<AgentFormationKind>()
        var prevKind: AgentFormationKind? = null
        for (waveIdx in 0 until 20) {
            val plan = VoiceAgentGameLogic.buildWaveFormationPlan(
                count = 3,
                waveIndex = waveIdx,
                stage = 1,
                previousKind = prevKind,
                random = rng,
            )
            assertEquals(3, plan.slots.size)
            assertTrue(plan.slots.all { it.azimuthDeg in -80f..80f })
            assertTrue(plan.slots.all { it.distanceM >= 2.5f })
            if (prevKind != null) {
                assertTrue("Should not repeat same formation back-to-back", plan.kind != prevKind)
            }
            prevKind = plan.kind
            stage1Kinds.add(plan.kind)
        }
        assertTrue("Stage 1 should use starter pool of <=5 formations", stage1Kinds.size <= 5)

        val stage2Kinds = mutableSetOf<AgentFormationKind>()
        val patternsSeen = mutableSetOf<AgentMovementPattern>()
        var sawStaggered = false
        for (waveIdx in 1 until 80) {
            val plan = VoiceAgentGameLogic.buildWaveFormationPlan(
                count = 4,
                waveIndex = waveIdx,
                stage = 2,
                previousKind = prevKind,
                random = rng,
            )
            assertEquals(4, plan.slots.size)
            if (prevKind != null) {
                assertTrue(plan.kind != prevKind)
            }
            prevKind = plan.kind
            stage2Kinds.add(plan.kind)
            patternsSeen.addAll(plan.slots.map { it.movementPattern })
            if (plan.slots.any { it.spawnDelaySec > 0.25f }) {
                sawStaggered = true
            }
        }
        assertEquals("Stage 2+ should unlock all 10 formations", 10, stage2Kinds.size)
        assertTrue(sawStaggered)
        assertTrue(AgentMovementPattern.STATIONARY_TURRET in patternsSeen)
        assertTrue(AgentMovementPattern.ARC_STRAFE in patternsSeen)
        assertTrue(AgentMovementPattern.FIGURE_EIGHT_PATROL in patternsSeen)
        assertTrue(AgentMovementPattern.STEADY_ADVANCE in patternsSeen)
    }

    @Test
    fun `dual-hand gesture priority enforces Kamehameha, right gravity, right card palm, and dual finger guns`() {
        val head = AimVec3(0f, 1.50f, 0f)
        val fwd = AimVec3(0f, 0f, -1f)

        fun openPalm(p: AimVec3) = HandGravityGestureMath.HandJointSample(
            palm = p,
            indexProximal = AimVec3(p.x, p.y, p.z - 0.04f),
            indexTip = AimVec3(p.x, p.y, p.z - 0.11f),
            middleTip = AimVec3(p.x, p.y + 0.02f, p.z - 0.11f),
            ringTip = AimVec3(p.x, p.y, p.z - 0.10f),
            littleTip = AimVec3(p.x, p.y - 0.02f, p.z - 0.09f),
        )

        fun fist(p: AimVec3) = HandGravityGestureMath.HandJointSample(
            palm = p,
            indexProximal = AimVec3(p.x, p.y, p.z - 0.03f),
            indexTip = AimVec3(p.x, p.y, p.z - 0.04f),
            middleTip = AimVec3(p.x, p.y, p.z - 0.04f),
            ringTip = AimVec3(p.x, p.y, p.z - 0.04f),
            littleTip = AimVec3(p.x, p.y, p.z - 0.04f),
        )

        fun fingerGun(p: AimVec3) = HandGravityGestureMath.HandJointSample(
            palm = p,
            indexProximal = AimVec3(p.x, p.y, p.z - 0.03f),
            indexTip = AimVec3(p.x, p.y, p.z - 0.12f),
            middleTip = AimVec3(p.x, p.y, p.z - 0.05f),
            ringTip = AimVec3(p.x, p.y, p.z - 0.045f),
            littleTip = AimVec3(p.x, p.y, p.z - 0.045f),
        )

        // 1. Both palms close together -> KAMEHAMEHA
        val kame = HandGravityGestureMath.evaluateAgentHands(
            left = openPalm(AimVec3(-0.06f, 1.35f, -0.42f)),
            right = openPalm(AimVec3(0.06f, 1.35f, -0.42f)),
            headPos = head,
            headForward = fwd,
            isRightGathering = false,
        )
        assertEquals(HandGravityGestureMath.AgentHandCombatMode.KAMEHAMEHA, kame.mode)

        // 2. Right fist + left finger gun -> RIGHT_GRAVITY_FIST (left gun blocked!)
        val rightFist = HandGravityGestureMath.evaluateAgentHands(
            left = fingerGun(AimVec3(-0.22f, 1.35f, -0.42f)),
            right = fist(AimVec3(0.22f, 1.35f, -0.42f)),
            headPos = head,
            headForward = fwd,
            isRightGathering = false,
        )
        assertEquals(HandGravityGestureMath.AgentHandCombatMode.RIGHT_GRAVITY_FIST, rightFist.mode)
        assertTrue(rightFist.guns.isEmpty())

        // 3. Right open palm + left finger gun -> RIGHT_CARD_PALM (left gun blocked!)
        val rightPalm = HandGravityGestureMath.evaluateAgentHands(
            left = fingerGun(AimVec3(-0.22f, 1.35f, -0.42f)),
            right = openPalm(AimVec3(0.22f, 1.35f, -0.42f)),
            headPos = head,
            headForward = fwd,
            isRightGathering = false,
        )
        assertEquals(HandGravityGestureMath.AgentHandCombatMode.RIGHT_CARD_PALM, rightPalm.mode)
        assertTrue(rightPalm.guns.isEmpty())

        // 4. Right open palm while already gathering -> RIGHT_GRAVITY_BLAST
        val blast = HandGravityGestureMath.evaluateAgentHands(
            left = null,
            right = openPalm(AimVec3(0.22f, 1.35f, -0.42f)),
            headPos = head,
            headForward = fwd,
            isRightGathering = true,
        )
        assertEquals(HandGravityGestureMath.AgentHandCombatMode.RIGHT_GRAVITY_BLAST, blast.mode)

        // 5. Dual finger guns -> FINGER_GUN with 2 guns aiming along index
        val dualGuns = HandGravityGestureMath.evaluateAgentHands(
            left = fingerGun(AimVec3(-0.22f, 1.35f, -0.42f)),
            right = fingerGun(AimVec3(0.22f, 1.35f, -0.42f)),
            headPos = head,
            headForward = fwd,
            isRightGathering = false,
        )
        assertEquals(HandGravityGestureMath.AgentHandCombatMode.FINGER_GUN, dualGuns.mode)
        assertEquals(2, dualGuns.guns.size)
        assertTrue(dualGuns.guns.all { it.dir.z < -0.95f })

        // 6. Finger gun works ANYWHERE in 3D space (e.g. far side / below hip / behind head gaze)
        val anywhereGun = HandGravityGestureMath.evaluateAgentHands(
            left = null,
            right = fingerGun(AimVec3(0.65f, 0.55f, 0.40f)),
            headPos = head,
            headForward = fwd,
            isRightGathering = false,
        )
        assertEquals(HandGravityGestureMath.AgentHandCombatMode.FINGER_GUN, anywhereGun.mode)
        assertEquals(1, anywhereGun.guns.size)
    }

    @Test
    fun `word card manager enforces max 3 cards, strict matching, gradual refill, and auto-rotation`() {
        val deck = listOf(
            WordEntry(id = "1", word = "apple", meaningZh = "苹果"),
            WordEntry(id = "2", word = "beacon", meaningZh = "灯塔"),
            WordEntry(id = "3", word = "crystal", meaningZh = "水晶"),
            WordEntry(id = "4", word = "dragon", meaningZh = "巨龙"),
            WordEntry(id = "5", word = "eclipse", meaningZh = "日食"),
        )
        val mgr = AgentWordCardManager(maxCards = 3, refillIntervalSec = 4.0f, autoRotateSec = 10.0f)
        mgr.reset(deck = deck, activeEnemyLetters = setOf('A', 'B', 'C'), random = Random(7))
        assertEquals(3, mgr.activeCards().size)
        assertEquals(0f, mgr.nextRefillRemainingSec(), 1e-4f)

        // Unlisted word does NOT match any card
        assertNull(mgr.consumeMatchedCard("zebra"))
        assertEquals(3, mgr.activeCards().size)

        // Consuming an active card reduces count to 2 and starts refill countdown
        val firstWord = mgr.activeCards().first().word
        val consumed = mgr.consumeMatchedCard(firstWord)
        assertNotNull(consumed)
        assertEquals(2, mgr.activeCards().size)
        assertTrue(mgr.nextRefillRemainingSec() > 3.5f)

        // Stepping 2.0s is not enough to refill yet
        repeat(10) {
            mgr.step(dtSec = 0.2f, deck = deck, activeEnemyLetters = setOf('D'), usedWords = setOf(firstWord), random = Random(9))
        }
        assertEquals(2, mgr.activeCards().size)

        // Stepping another 2.2s refills the 3rd slot
        var refilled = false
        repeat(12) {
            if (mgr.step(dtSec = 0.2f, deck = deck, activeEnemyLetters = setOf('D'), usedWords = setOf(firstWord), random = Random(9))) {
                refilled = true
            }
        }
        assertTrue(refilled)
        assertEquals(3, mgr.activeCards().size)

        // Auto-rotation after 10s replaces stale unused cards
        val beforeRotate = mgr.activeCards().map { it.word }.toSet()
        var rotated = false
        repeat(55) {
            if (mgr.step(dtSec = 0.2f, deck = deck, activeEnemyLetters = setOf('E'), usedWords = emptySet(), random = Random(13))) {
                rotated = true
            }
        }
        assertTrue(rotated)
        assertTrue(mgr.activeCards().map { it.word }.toSet() != beforeRotate)
    }

    @Test
    fun `ultimate phrase matcher validates designated phrase and rejects unrelated speech`() {
        assertTrue(VoiceAgentGameLogic.evaluateUltimatePhraseMatch("light breaks the dark", "light breaks the dark"))
        assertTrue(VoiceAgentGameLogic.evaluateUltimatePhraseMatch("light break the dark!", "light breaks the dark"))
        assertFalse(VoiceAgentGameLogic.evaluateUltimatePhraseMatch("hello random gibberish words", "light breaks the dark"))
        assertFalse(VoiceAgentGameLogic.evaluateUltimatePhraseMatch("light", "light breaks the dark"))
    }

    @Test
    fun `stage themes, enemy roles, and Boss-accelerated card refill behave as designed`() {
        assertEquals("空间初袭", VoiceAgentGameLogic.stageThemeTitle(1))
        assertEquals("弹幕协奏", VoiceAgentGameLogic.stageThemeTitle(2))
        assertEquals("幻影围攻", VoiceAgentGameLogic.stageThemeTitle(3))
        assertEquals("无尽星海", VoiceAgentGameLogic.stageThemeTitle(6))

        assertEquals(
            AgentEnemyRole.STRIKER,
            VoiceAgentGameLogic.pickEnemyRole(stage = 1, movementPattern = AgentMovementPattern.STEADY_ADVANCE, random = Random(1)),
        )
        val deck = listOf(
            WordEntry(id = "1", word = "apple", meaningZh = "苹果"),
            WordEntry(id = "2", word = "beacon", meaningZh = "灯塔"),
            WordEntry(id = "3", word = "crystal", meaningZh = "水晶"),
            WordEntry(id = "4", word = "dragon", meaningZh = "巨龙"),
        )
        val mgr = AgentWordCardManager(maxCards = 3, refillIntervalSec = 4.5f, autoRotateSec = 18.0f)
        mgr.reset(deck, activeEnemyLetters = setOf('A', 'B'), random = Random(3))
        mgr.consumeMatchedCard(mgr.activeCards().first().word)
        assertEquals(2, mgr.activeCards().size)

        // Boss fight accelerated refill (3.2s) refills in 17 steps of 0.2s (= 3.4s)
        var refilledDuringBoss = false
        repeat(17) {
            if (mgr.step(0.2f, deck, setOf('C'), emptySet(), activeRefillIntervalSec = 3.2f, random = Random(5))) {
                refilledDuringBoss = true
            }
        }
        assertTrue(refilledDuringBoss)
        assertEquals(3, mgr.activeCards().size)

        // Stage clear instant refillAllToMax
        mgr.consumeMatchedCard(mgr.activeCards().first().word)
        mgr.consumeMatchedCard(mgr.activeCards().first().word)
        assertEquals(1, mgr.activeCards().size)
        mgr.refillAllToMax(deck, setOf('D'), random = Random(7))
        assertEquals(3, mgr.activeCards().size)
    }
}
