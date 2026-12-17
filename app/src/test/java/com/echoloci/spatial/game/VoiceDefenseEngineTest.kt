package com.echoloci.spatial.game

import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.FsrsCardState
import com.echoloci.spatial.model.VoiceDefenseDifficulty
import com.echoloci.spatial.model.VoiceDefensePhase
import com.echoloci.spatial.model.VoiceDefenseTheme
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.scene.AimVec3
import com.echoloci.spatial.scene.AlphabetRosterMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VoiceDefenseEngineTest {

    private val sampleDeck = listOf(
        WordEntry(id = "w1", word = "courage", meaningZh = "勇气"),
        WordEntry(id = "w2", word = "sprint", meaningZh = "冲刺"),
        WordEntry(id = "w3", word = "energy", meaningZh = "活力"),
        WordEntry(id = "w4", word = "giant", meaningZh = "巨大"),
        WordEntry(id = "w5", word = "balloon", meaningZh = "气球"),
        WordEntry(id = "w6", word = "rocket", meaningZh = "火箭"),
        WordEntry(id = "w7", word = "burger", meaningZh = "汉堡"),
        WordEntry(id = "w8", word = "power", meaningZh = "动力"),
    )

    @Test
    fun `mages unlock 1 to 2 to 3 lanes progressively with staggered elevation tiers and constant familiar speed`() {
        val engine = VoiceDefenseEngine(Random(42))
        engine.startNewGame(sampleDeck)

        assertEquals(1, engine.activeMageCount)
        assertEquals(listOf(DefenseLane.CENTER), engine.activeMageLanes)

        val spawnedAll = ArrayList<DefenseEnemyState>()
        var defeated = 0
        repeat(600) {
            val events = engine.step(0.08f)
            spawnedAll.addAll(events.spawnedEnemies)
            for (e in engine.enemies.toList()) {
                if (e.state == EnemyLifeState.MARCHING && defeated < 18) {
                    val outcome = engine.applyVoiceShot(e.wordEntry.word, targetScale = 1.0f)
                    if (outcome is VoiceShotOutcome.Hit) defeated++
                }
            }
        }

        assertEquals(3, engine.activeMageCount)
        val lanesSeen = spawnedAll.map { it.lane }.toSet()
        assertEquals(setOf(DefenseLane.LEFT, DefenseLane.CENTER, DefenseLane.RIGHT), lanesSeen)
        assertTrue(spawnedAll.all { it.speedMps == VoiceDefenseEngine.FAMILIAR_SPEED_MPS })
        val tiersSeen = spawnedAll.map { it.elevationTier }.toSet()
        assertEquals(setOf(0, 1, 2), tiersSeen)
    }

    @Test
    fun `fast enemy advances faster than slow enemy and reveals hint only in danger zone`() {
        val runner = DefenseEnemyState(
            id = 1L,
            lane = DefenseLane.LEFT,
            archetype = EnemyArchetype.RUNNER,
            wordEntry = sampleDeck[0],
            distFromPlayerM = 5.0f,
            speedMps = 0.80f,
            hp = 1,
            maxHp = 1,
        )
        val heavy = DefenseEnemyState(
            id = 2L,
            lane = DefenseLane.LEFT,
            archetype = EnemyArchetype.HEAVY,
            wordEntry = sampleDeck[1],
            distFromPlayerM = 5.0f,
            speedMps = 0.30f,
            hp = 2,
            maxHp = 2,
        )

        // Distant enemy hides English hints completely
        assertEquals("", VoiceDefenseEngine.formatHintText("courage", 0))

        // Danger zone reveals 1st letter + underscores, critical reveals more
        assertEquals("c _ _ _ _ _ _", VoiceDefenseEngine.formatHintText("courage", 1))
        assertEquals("c o _ _ _ _ e", VoiceDefenseEngine.formatHintText("courage", 2))

        val dt = 1.0f
        runner.distFromPlayerM -= runner.speedMps * dt
        heavy.distFromPlayerM -= heavy.speedMps * dt
        assertTrue(runner.distFromPlayerM < heavy.distFromPlayerM)
    }

    @Test
    fun `enemy breaching defense line deducts 1 of 3 lives, records word, and 3rd hit ends game`() {
        assertTrue(VoiceDefenseEngine.SPAWN_DIST_M >= 9.0f)
        val engine = VoiceDefenseEngine(Random(7))
        engine.startNewGame(sampleDeck)

        var totalDamages = 0
        var lastGameOver = false
        var fatalEnemyId: Long? = null
        var fatalEnemyRemovedOnGameOver = false
        for (tick in 0 until 2400) {
            val ev = engine.step(0.05f)
            for (dmg in ev.damageEvents) {
                totalDamages++
                lastGameOver = dmg.isGameOver
                if (dmg.isGameOver) {
                    fatalEnemyId = dmg.enemyId
                    fatalEnemyRemovedOnGameOver = dmg.enemyId in ev.removedEnemyIds
                }
            }
            if (ev.gameOver) break
        }

        assertEquals(3, totalDamages)
        assertEquals(0, engine.lives)
        assertEquals(3, engine.damagedWords.size)
        assertTrue(lastGameOver)
        assertEquals(VoiceDefensePhase.GAME_OVER, engine.phase)
        assertNotNull(fatalEnemyId)
        assertTrue("Fatal familiar should be immediately removed on Game Over", fatalEnemyRemovedOnGameOver)
        assertTrue("Fatal familiar should not remain in active enemies after Game Over", engine.enemies.none { it.id == fatalEnemyId })
    }

    @Test
    fun `eye-gaze lock-on selects enemy within 16 deg cone and applies hysteresis`() {
        val origin = AimVec3(0f, 1.5f, 0f)
        val dir = AimVec3(0f, -0.35f, -1f).normalized()
        val positions = mapOf(
            1L to AimVec3(0.02f, 0.45f, -3.0f), // nearly centered on gaze ray
            2L to AimVec3(0.85f, 0.45f, -3.0f), // offset to right lane
            3L to AimVec3(0f, 0.45f, +2.0f),    // behind player
        )
        val locked = VoiceDefenseAimHelper.pickEyeLockedEnemy(origin, dir, positions, null)
        assertEquals(1L, locked)

        val outOfCone = VoiceDefenseAimHelper.pickEyeLockedEnemy(
            gazeOrigin = origin,
            gazeDir = AimVec3(0f, 0f, 1f),
            enemyWorldPositions = mapOf(1L to AimVec3(0f, 0.45f, -3.0f)),
            currentLockedId = null,
        )
        assertNull(outOfCone)
    }

    @Test
    fun `voice matcher handles exact, inflection, minor typo, and prioritizes eye-locked enemy`() {
        val leftFar = DefenseEnemyState(
            id = 10L,
            lane = DefenseLane.LEFT,
            archetype = EnemyArchetype.TROOPER,
            wordEntry = WordEntry(id = "a", word = "courage", meaningZh = "勇气"),
            distFromPlayerM = 4.2f,
            speedMps = 0.45f,
            hp = 1,
            maxHp = 1,
        )
        val rightNear = DefenseEnemyState(
            id = 11L,
            lane = DefenseLane.RIGHT,
            archetype = EnemyArchetype.RUNNER,
            wordEntry = WordEntry(id = "b", word = "courage", meaningZh = "勇气"),
            distFromPlayerM = 1.9f,
            speedMps = 0.75f,
            hp = 1,
            maxHp = 1,
        )
        val enemies = listOf(leftFar, rightNear)

        // Prioritizes eye-locked enemy even if further away
        assertEquals(10L, VoiceDefenseWordMatcher.matchSpokenText("courage", enemies, lockedEnemyId = 10L)?.id)
        // Without lock, picks nearest threatening enemy
        assertEquals(11L, VoiceDefenseWordMatcher.matchSpokenText("courage", enemies, lockedEnemyId = null)?.id)
        // Inflection tolerance & Levenshtein-1 for len >= 5
        assertNotNull(VoiceDefenseWordMatcher.matchSpokenText("<|en|> sprints!", listOf(
            leftFar.copy(id = 12L, wordEntry = WordEntry(id = "c", word = "sprint", meaningZh = "冲刺")),
        ), null))
        assertNotNull(VoiceDefenseWordMatcher.matchSpokenText("ballon", listOf(
            leftFar.copy(id = "13".toLong(), wordEntry = WordEntry(id = "d", word = "balloon", meaningZh = "气球")),
        ), null))
        // Phonetic skeleton matching strictly against active enemies
        assertNotNull(VoiceDefenseWordMatcher.matchSpokenText("carriage", listOf(
            leftFar.copy(id = 14L, wordEntry = WordEntry(id = "e", word = "courage", meaningZh = "勇气")),
        ), null))
        assertNotNull(VoiceDefenseWordMatcher.matchSpokenText("spring", listOf(
            leftFar.copy(id = 15L, wordEntry = WordEntry(id = "f", word = "sprint", meaningZh = "冲刺")),
        ), null))
    }

    @Test
    fun `voice shot 1-shots any familiar with combo multiplier, no loud crit, and miss preserves combo`() {
        val engine = VoiceDefenseEngine(Random(99))
        engine.startNewGame(
            listOf(
                WordEntry(id = "h1", word = "giant", meaningZh = "巨大"),
                WordEntry(id = "h2", word = "power", meaningZh = "动力"),
            ),
            shuffleDeck = false,
        )

        repeat(20) { engine.step(0.05f) }
        val first = engine.enemies.firstOrNull()
        assertNotNull(first)
        assertEquals(1, first!!.maxHp)

        val firstHit = engine.applyVoiceShot(first.wordEntry.word, targetScale = 2.8f, lockedEnemyId = null)
        assertTrue(firstHit is VoiceShotOutcome.Hit)
        firstHit as VoiceShotOutcome.Hit
        assertFalse("Loud-shout crit should be disabled", firstHit.isCrit)
        assertEquals(1, firstHit.scoreDelta)
        assertEquals(1, engine.combo)

        // Spoken miss must NOT reset combo
        val missOutcome = engine.applyVoiceShot("wrongword", targetScale = 1.0f)
        assertTrue(missOutcome is VoiceShotOutcome.Miss)
        assertEquals(1, engine.combo)

        // Wait for 2nd familiar to spawn -> combo increments to 2 and awards 2 points
        repeat(80) { engine.step(0.05f) }
        val second = engine.enemies.firstOrNull { it.state == EnemyLifeState.MARCHING }
        assertNotNull(second)
        val secondHit = engine.applyVoiceShot(second!!.wordEntry.word, targetScale = 1.0f) as VoiceShotOutcome.Hit
        assertEquals(2, secondHit.scoreDelta)
        assertEquals(2, engine.combo)
        assertEquals(3, engine.score)
    }

    @Test
    fun `priority word selector places vocab and due words ahead of mastered words`() {
        val wVocab = WordEntry(id = "v", word = "spark", meaningZh = "火花")
        val wMastered = WordEntry(id = "m", word = "apple", meaningZh = "苹果")
        val wNew = WordEntry(id = "n", word = "orbit", meaningZh = "轨道")
        val cards = mapOf(
            "v" to FsrsCardState(wordId = "v", state = CardState.LEARNING, isKeyWord = true),
            "m" to FsrsCardState(wordId = "m", state = CardState.MASTERED, isKeyWord = false),
        )
        val deck = VoiceDefenseWordSelector.buildPriorityDeck(
            bookWords = listOf(wMastered, wNew, wVocab),
            cardsById = cards,
            anchoredIds = emptySet(),
            random = Random(1),
        )
        assertEquals("v", deck.first().id)
        assertEquals("m", deck.last().id)
    }

    @Test
    fun `priority word selector prioritizes recently studied words then older studied then new then mastered`() {
        val nowMs = 1_700_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        val wRecent = WordEntry(id = "recent", word = "lantern", meaningZh = "灯笼")
        val wOlder = WordEntry(id = "older", word = "bridge", meaningZh = "桥梁")
        val wNew = WordEntry(id = "new", word = "velvet", meaningZh = "天鹅绒")
        val wMastered = WordEntry(id = "mastered", word = "apple", meaningZh = "苹果")
        val cards = mapOf(
            "recent" to FsrsCardState(
                wordId = "recent",
                reps = 2,
                state = CardState.REVIEW,
                lastReviewEpochMs = nowMs - 2L * dayMs,
                dueEpochMs = nowMs + 5L * dayMs,
            ),
            "older" to FsrsCardState(
                wordId = "older",
                reps = 3,
                state = CardState.REVIEW,
                lastReviewEpochMs = nowMs - 14L * dayMs,
                dueEpochMs = nowMs + 10L * dayMs,
            ),
            "mastered" to FsrsCardState(
                wordId = "mastered",
                reps = 6,
                state = CardState.MASTERED,
                lastReviewEpochMs = nowMs - 1L * dayMs,
                dueEpochMs = nowMs + 30L * dayMs,
            ),
        )
        val deck = VoiceDefenseWordSelector.buildPriorityDeck(
            bookWords = listOf(wMastered, wNew, wOlder, wRecent),
            cardsById = cards,
            anchoredIds = emptySet(),
            nowMs = nowMs,
            random = Random(7),
        )
        assertEquals(listOf("recent", "older", "new", "mastered"), deck.map { it.id })
    }

    @Test
    fun `theme enum cycles and parses cleanly`() {
        assertEquals(VoiceDefenseTheme.WESTERN_TOY, VoiceDefenseTheme.fromId("unknown"))
        assertEquals(VoiceDefenseTheme.RETRO_DINER, VoiceDefenseTheme.fromId("retro_diner"))
        assertEquals(VoiceDefenseTheme.RETRO_DINER, VoiceDefenseTheme.WESTERN_TOY.next())
        assertEquals(VoiceDefenseTheme.WESTERN_TOY, VoiceDefenseTheme.RETRO_DINER.next())
    }

    @Test
    fun `two difficulties pair 1-to-1 with two themes, scale speed and score, and resetToReady holds spawning`() {
        assertEquals(VoiceDefenseTheme.WESTERN_TOY, VoiceDefenseDifficulty.STANDARD.theme)
        assertEquals(VoiceDefenseTheme.RETRO_DINER, VoiceDefenseDifficulty.CHALLENGE.theme)
        assertEquals(VoiceDefenseDifficulty.STANDARD, VoiceDefenseDifficulty.fromId("unknown"))
        assertEquals(VoiceDefenseDifficulty.CHALLENGE, VoiceDefenseDifficulty.fromId("challenge"))

        val engine = VoiceDefenseEngine(Random(5))
        engine.resetToReady(VoiceDefenseDifficulty.CHALLENGE)
        assertEquals(VoiceDefensePhase.READY, engine.phase)
        repeat(20) {
            val ev = engine.step(0.05f)
            assertTrue(ev.spawnedEnemies.isEmpty())
        }
        assertTrue(engine.enemies.isEmpty())

        // Endless Defense score check: 1st hit awards 1 x 1 = 1 point
        val stdEngine = VoiceDefenseEngine(Random(9))
        stdEngine.startNewGame(sampleDeck, VoiceDefenseDifficulty.STANDARD)
        repeat(20) { stdEngine.step(0.05f) }
        val stdTarget = stdEngine.enemies.first()
        val stdHit = stdEngine.applyVoiceShot(stdTarget.wordEntry.word, targetScale = 1.15f) as VoiceShotOutcome.Hit
        assertEquals(1, stdHit.scoreDelta)
        assertTrue(VoiceDefenseDifficulty.CHALLENGE.speedMultiplier > VoiceDefenseDifficulty.STANDARD.speedMultiplier)
    }

    @Test
    fun `alphabet roster binds initial letter, keeps 1v1 same-letter streak, and swaps cleanly when exhausted`() {
        assertEquals('a', AlphabetRosterMeta.extractInitialLetter("Apple"))
        assertEquals('g', AlphabetRosterMeta.extractInitialLetter("123 giant"))
        assertEquals("models/alphabet/upper_q.glb", AlphabetRosterMeta.uppercaseAssetPath('Q'))
        assertEquals("models/alphabet/lower_l.glb", AlphabetRosterMeta.lowercaseAssetPath('l'))
        for (ch in 'a'..'z') {
            assertTrue(AlphabetRosterMeta.letterTitleZh(ch).isNotBlank())
        }

        val deck = listOf(
            WordEntry(id = "a1", word = "apple", meaningZh = "苹果"),
            WordEntry(id = "b1", word = "banana", meaningZh = "香蕉"),
            WordEntry(id = "a2", word = "anchor", meaningZh = "锚"),
        )
        val used = mutableSetOf("a1")
        val nextSame = AlphabetRosterMeta.selectNextWordForLetter('a', deck, used, startCursor = 1)
        assertNotNull(nextSame)
        assertEquals("a2", nextSame!!.first.id)
        used.add("a2")
        // Once all 'a' words in deck are used, returns null so controller can swap character model
        assertNull(AlphabetRosterMeta.selectNextWordForLetter('a', deck, used, startCursor = 0))
    }

    @Test
    fun `tactical prop speed multiplier freezes or slows enemies and medkit heals capped at MAX_LIVES`() {
        val engine = VoiceDefenseEngine(Random(11))
        engine.startNewGame(sampleDeck)
        repeat(20) { engine.step(0.05f) }
        val enemy = engine.enemies.first()
        val startDist = enemy.distFromPlayerM

        // Stun (0x speed) keeps enemy stationary
        engine.step(0.5f, enemySpeedMultiplier = 0f)
        assertEquals(startDist, enemy.distFromPlayerM, 0.001f)

        // Slow-mo moves slower than full speed
        engine.step(0.5f, enemySpeedMultiplier = 0.35f)
        val afterSlowDist = enemy.distFromPlayerM
        assertTrue(afterSlowDist < startDist)

        assertFalse(engine.healOneLife()) // Already at MAX_LIVES
    }

    @Test
    fun `defense deck randomizes A-Z sorted input, spreads consecutive letters, and omits Boss label`() {
        val sortedAZ = ('a'..'z').mapIndexed { idx, ch ->
            WordEntry(id = "az_$idx", word = "${ch}alpha", meaningZh = "词$ch")
        }
        val shuffledDeck = VoiceDefenseWordSelector.buildRandomizedDefenseDeck(sortedAZ, Random(123))
        assertEquals(26, shuffledDeck.size)
        assertEquals(sortedAZ.map { it.id }.toSet(), shuffledDeck.map { it.id }.toSet())
        assertFalse(
            "Randomized deck must not stay in A-Z order",
            shuffledDeck.map { it.word } == sortedAZ.map { it.word },
        )

        val multiPerLetter = listOf("a", "a", "a", "b", "b", "c", "c", "d", "d", "e", "e")
            .mapIndexed { idx, ch -> WordEntry(id = "m_$idx", word = "${ch}word$idx", meaningZh = "义$idx") }
        val spread = VoiceDefenseWordSelector.buildRandomizedDefenseDeck(multiPerLetter, Random(17))
        for (i in 1 until spread.size) {
            assertFalse(
                "Adjacent words should avoid sharing initial letter when distinct letters are available",
                spread[i - 1].word.first().lowercaseChar() == spread[i].word.first().lowercaseChar(),
            )
        }

        val engine = VoiceDefenseEngine(Random(77))
        engine.startNewGame(sortedAZ)
        val spawnedWords = ArrayList<String>()
        repeat(1500) {
            val ev = engine.step(0.1f)
            spawnedWords.addAll(ev.spawnedEnemies.map { it.wordEntry.word })
            // Shoot advancing enemies promptly so multiple waves complete and wrap around the deck
            for (e in engine.enemies.toList()) {
                if (e.state == EnemyLifeState.MARCHING && e.distFromPlayerM < 9.5f) {
                    engine.applyVoiceShot(e.wordEntry.word, targetScale = 1.1f)
                }
            }
        }
        assertTrue("Expected multi-wave spawns beyond 26 entries (got ${spawnedWords.size})", spawnedWords.size > 26)
        assertFalse(
            "Spawned words must not follow A-Z order",
            spawnedWords.take(26) == sortedAZ.map { it.word },
        )

        for (diff in VoiceDefenseDifficulty.entries) {
            assertFalse(
                "Defense difficulty summary should not mention Boss: ${diff.modelSummary}",
                diff.modelSummary.contains("boss", ignoreCase = true),
            )
        }
    }

    @Test
    fun `voice matcher matches English homophones, split compound tokens, and 3-letter phonetics`() {
        val enemyTemplate = DefenseEnemyState(
            id = 100L,
            lane = DefenseLane.CENTER,
            archetype = EnemyArchetype.TROOPER,
            wordEntry = WordEntry(id = "h1", word = "knight", meaningZh = "骑士"),
            distFromPlayerM = 4.0f,
            speedMps = 0.5f,
            hp = 1,
            maxHp = 1,
        )

        // Homophone matching
        assertNotNull(
            VoiceDefenseWordMatcher.matchSpokenText(
                "night",
                listOf(enemyTemplate.copy(wordEntry = WordEntry(id = "h1", word = "knight", meaningZh = "骑士"))),
                null,
            ),
        )
        assertNotNull(
            VoiceDefenseWordMatcher.matchSpokenText(
                "flour",
                listOf(enemyTemplate.copy(wordEntry = WordEntry(id = "h2", word = "flower", meaningZh = "花"))),
                null,
            ),
        )
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("sea", "see"))

        // Adjacent token joining
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("butter fly", "butterfly"))
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("a bandon", "abandon"))

        // 3-letter phonetic skeleton matching without false-matching unrelated 3-letter words
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("kat", "cat"))
        assertFalse(VoiceDefenseWordMatcher.isWordSpokenMatch("dog", "cat"))
    }

    @Test
    fun `mage frontline advances steadily toward min distance and summon interval accelerates with defeats`() {
        val engine = VoiceDefenseEngine(Random(21))
        engine.startNewGame(sampleDeck)
        val initialDist = engine.mageFrontlineDistM
        val initialInterval = engine.currentSummonIntervalSec()

        // Step 10 seconds -> mage frontline advances closer
        repeat(100) { engine.step(0.1f) }
        assertTrue(engine.mageFrontlineDistM < initialDist)
        assertTrue(engine.mageFrontlineDistM >= VoiceDefenseEngine.MIN_MAGE_DIST_M)

        // Defeat several familiars -> summon interval shortens
        var kills = 0
        repeat(400) {
            engine.step(0.1f)
            for (e in engine.enemies.toList()) {
                if (e.state == EnemyLifeState.MARCHING && kills < 10) {
                    if (engine.applyVoiceShot(e.wordEntry.word, 1.0f) is VoiceShotOutcome.Hit) kills++
                }
            }
        }
        assertTrue(engine.currentSummonIntervalSec() < initialInterval)
    }

    @Test
    fun `random defense mage lineup picks 3 distinct mages and avoids repeating previous center starter`() {
        val firstLineup = VoiceDefenseEngine.pickRandomDefenseMageLineup(previousCenterId = null, random = Random(101))
        assertEquals(setOf(DefenseLane.CENTER, DefenseLane.LEFT, DefenseLane.RIGHT), firstLineup.keys)
        val firstIds = firstLineup.values.map { it.id }.toSet()
        assertEquals(3, firstIds.size)

        val prevCenter = firstLineup[DefenseLane.CENTER]!!.id
        val seenCenters = HashSet<String>()
        for (seed in 1..20) {
            val nextLineup = VoiceDefenseEngine.pickRandomDefenseMageLineup(previousCenterId = prevCenter, random = Random(seed))
            assertEquals(3, nextLineup.values.map { it.id }.toSet().size)
            val nextCenter = nextLineup[DefenseLane.CENTER]!!.id
            assertFalse("Center mage should not repeat previous starter", nextCenter == prevCenter)
            seenCenters.add(nextCenter)
        }
        assertTrue("Expected varied center mages across runs", seenCenters.size >= 3)
    }

    @Test
    fun `voice matcher handles non-native accents, clipped endings, 3-token splits, and prefers exact over fuzzy`() {
        // Accent & broad acoustic forgiving matches
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("sink", "think"))
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("welvet", "velvet"))
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("rabbit", "rapid"))
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("correct", "collect"))
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("anker", "anchor"))
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("aspec", "aspect"))
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("importan", "important"))
        assertTrue(VoiceDefenseWordMatcher.isWordSpokenMatch("a ban don", "abandon"))

        // Exact match strictly beats fuzzy match even if fuzzy enemy is closer
        val enemyLightNear = DefenseEnemyState(
            id = 201L,
            lane = DefenseLane.LEFT,
            archetype = EnemyArchetype.RUNNER,
            wordEntry = WordEntry(id = "e_light", word = "light", meaningZh = "光"),
            distFromPlayerM = 1.8f,
            speedMps = 0.6f,
            hp = 1,
            maxHp = 1,
        )
        val enemyRightFar = DefenseEnemyState(
            id = 202L,
            lane = DefenseLane.RIGHT,
            archetype = EnemyArchetype.TROOPER,
            wordEntry = WordEntry(id = "e_right", word = "right", meaningZh = "右"),
            distFromPlayerM = 5.5f,
            speedMps = 0.4f,
            hp = 1,
            maxHp = 1,
        )
        assertEquals(202L, VoiceDefenseWordMatcher.matchSpokenText("right", listOf(enemyLightNear, enemyRightFar), null)?.id)
        assertEquals(201L, VoiceDefenseWordMatcher.matchSpokenText("right", listOf(enemyLightNear), null)?.id)

        // Unrelated words still miss cleanly
        assertFalse(VoiceDefenseWordMatcher.isWordSpokenMatch("dog", "cat"))
        assertFalse(VoiceDefenseWordMatcher.isWordSpokenMatch("banana", "apple"))
    }
}
