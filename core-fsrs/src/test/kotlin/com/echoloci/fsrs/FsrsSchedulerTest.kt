package com.echoloci.fsrs

import com.echoloci.fsrs.FsrsScheduler.Companion.DAY_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

class FsrsSchedulerTest {

    private val baseTimeMs = 1_700_000_000_000L

    @Test
    fun newCardInitialStabilityAndDifficultyForEachRating() {
        val scheduler = FsrsScheduler()
        val w = FsrsParameters.DEFAULT_WEIGHTS
        val newCard = FsrsCardState(wordId = "word_1")

        val expectedByRating = listOf(
            Rating.AGAIN to Pair(1, CardState.LEARNING),
            Rating.HARD to Pair(2, CardState.LEARNING),
            Rating.GOOD to Pair(3, CardState.REVIEW),
            Rating.EASY to Pair(4, CardState.REVIEW)
        )

        for ((rating, meta) in expectedByRating) {
            val (grade, expectedState) = meta
            val scheduled = scheduler.schedule(newCard, rating, baseTimeMs)
            val expectedStability = w[grade - 1]
            val expectedDifficulty = (w[4] - exp(w[5] * (grade - 1)) + 1.0).coerceIn(1.0, 10.0)

            assertEquals("stability for $rating", expectedStability, scheduled.stability, 1e-6)
            assertEquals("difficulty for $rating", expectedDifficulty, scheduled.difficulty, 1e-6)
            assertEquals("state for $rating", expectedState, scheduled.state)
            assertEquals(1, scheduled.reps)
            assertEquals(0, scheduled.lapses)
            assertEquals(baseTimeMs, scheduled.lastReviewEpochMs)
            assertEquals(baseTimeMs + scheduled.scheduledDays * DAY_MS, scheduled.dueEpochMs)
        }
    }

    @Test
    fun monotonicIntervalOrderingAcrossStates() {
        val defaultScheduler = FsrsScheduler()
        val highRetentionScheduler = FsrsScheduler(FsrsParameters(desiredRetention = 0.95))

        val testCardsAndTimes = listOf(
            FsrsCardState(wordId = "new") to baseTimeMs,
            FsrsCardState(
                wordId = "learning",
                stability = 0.4072,
                difficulty = 7.2102,
                scheduledDays = 1,
                reps = 1,
                state = CardState.LEARNING,
                lastReviewEpochMs = baseTimeMs
            ) to (baseTimeMs + DAY_MS),
            FsrsCardState(
                wordId = "review",
                stability = 12.0,
                difficulty = 5.0,
                scheduledDays = 12,
                reps = 3,
                state = CardState.REVIEW,
                lastReviewEpochMs = baseTimeMs
            ) to (baseTimeMs + 12L * DAY_MS),
            FsrsCardState(
                wordId = "same_day",
                stability = 3.1262,
                difficulty = 5.3146,
                scheduledDays = 3,
                reps = 1,
                state = CardState.REVIEW,
                lastReviewEpochMs = baseTimeMs
            ) to baseTimeMs
        )

        for (scheduler in listOf(defaultScheduler, highRetentionScheduler)) {
            for ((card, now) in testCardsAndTimes) {
                val again = scheduler.schedule(card, Rating.AGAIN, now).scheduledDays
                val hard = scheduler.schedule(card, Rating.HARD, now).scheduledDays
                val good = scheduler.schedule(card, Rating.GOOD, now).scheduledDays
                val easy = scheduler.schedule(card, Rating.EASY, now).scheduledDays

                assertTrue(
                    "Expected AGAIN($again) <= HARD($hard) for ${card.wordId}",
                    again <= hard
                )
                assertTrue(
                    "Expected HARD($hard) < GOOD($good) for ${card.wordId}",
                    hard < good
                )
                assertTrue(
                    "Expected GOOD($good) < EASY($easy) for ${card.wordId}",
                    good < easy
                )
            }
        }
    }

    @Test
    fun rememberedRatingTransitionsDirectlyToMasteredWithMinimum30Days() {
        val scheduler = FsrsScheduler()

        val fromNew = scheduler.schedule(
            FsrsCardState(wordId = "new_mastered"),
            Rating.REMEMBERED,
            baseTimeMs
        )
        assertEquals(CardState.MASTERED, fromNew.state)
        assertEquals(45.0, fromNew.stability, 1e-6)
        assertTrue(fromNew.scheduledDays >= 30)
        assertEquals(1, fromNew.reps)
        assertEquals(baseTimeMs + fromNew.scheduledDays * DAY_MS, fromNew.dueEpochMs)

        val highRetentionScheduler = FsrsScheduler(FsrsParameters(desiredRetention = 0.96))
        val masteredHighRetention = highRetentionScheduler.schedule(
            FsrsCardState(wordId = "mastered_hr"),
            Rating.REMEMBERED,
            baseTimeMs
        )
        assertEquals(CardState.MASTERED, masteredHighRetention.state)
        assertTrue(masteredHighRetention.scheduledDays >= 30)

        val nearCap = scheduler.schedule(
            FsrsCardState(
                wordId = "near_cap",
                stability = 3000.0,
                difficulty = 2.0,
                scheduledDays = 3000,
                reps = 10,
                state = CardState.REVIEW,
                lastReviewEpochMs = baseTimeMs - 100L * DAY_MS
            ),
            Rating.REMEMBERED,
            baseTimeMs
        )
        assertEquals(CardState.MASTERED, nearCap.state)
        assertEquals(3650.0, nearCap.stability, 1e-6)
        assertTrue(nearCap.scheduledDays <= 3650)
        assertTrue(nearCap.scheduledDays >= 30)
    }

    @Test
    fun retrievabilityDecayMonotonicAndBounded() {
        val scheduler = FsrsScheduler()
        val stability = 10.0

        assertEquals(1.0, scheduler.retrievability(0.0, stability), 1e-9)
        assertEquals(0.9, scheduler.retrievability(stability, stability), 1e-6)

        val sampleDays = listOf(0.5, 1.0, 5.0, 10.0, 30.0, 365.0, 10000.0)
        var previous = 1.0
        for (days in sampleDays) {
            val r = scheduler.retrievability(days, stability)
            assertTrue("Retrievability must be > 0.0 at $days days, was $r", r > 0.0)
            assertTrue("Retrievability must be <= 1.0 at $days days, was $r", r <= 1.0)
            assertTrue("Retrievability must decay monotonically at $days days", r < previous)
            previous = r
        }

        val newCard = FsrsCardState(wordId = "new_r", state = CardState.NEW)
        val masteredCard = FsrsCardState(wordId = "mastered_r", state = CardState.MASTERED, stability = 45.0)
        assertEquals(1.0, scheduler.currentRetrievability(newCard, baseTimeMs), 1e-9)
        assertEquals(0.98, scheduler.currentRetrievability(masteredCard, baseTimeMs), 1e-9)
    }

    @Test
    fun reviewLapseIncrementsLapsesAndResetsIntervalShorterThanPrevious() {
        val scheduler = FsrsScheduler()

        val afterGood = scheduler.schedule(FsrsCardState(wordId = "w1"), Rating.GOOD, baseTimeMs)
        assertEquals(CardState.REVIEW, afterGood.state)
        assertEquals(0, afterGood.lapses)

        val secondReviewTime = baseTimeMs + afterGood.scheduledDays * DAY_MS
        val afterSecondGood = scheduler.schedule(afterGood, Rating.GOOD, secondReviewTime)
        assertEquals(CardState.REVIEW, afterSecondGood.state)
        assertTrue(afterSecondGood.scheduledDays > afterGood.scheduledDays)

        val lapseTime = secondReviewTime + afterSecondGood.scheduledDays * DAY_MS
        val lapsed = scheduler.schedule(afterSecondGood, Rating.AGAIN, lapseTime)
        assertEquals(CardState.RELEARNING, lapsed.state)
        assertEquals(1, lapsed.lapses)
        assertTrue(
            "Expected lapsed interval (${lapsed.scheduledDays}) < previous (${afterSecondGood.scheduledDays})",
            lapsed.scheduledDays < afterSecondGood.scheduledDays
        )

        val newAgain = scheduler.schedule(FsrsCardState(wordId = "w2"), Rating.AGAIN, baseTimeMs)
        assertEquals(CardState.LEARNING, newAgain.state)
        assertEquals(0, newAgain.lapses)

        val learningAgain = scheduler.schedule(newAgain, Rating.AGAIN, baseTimeMs + DAY_MS)
        assertEquals(CardState.LEARNING, learningAgain.state)
        assertEquals(0, learningAgain.lapses)

        val relearningAgain = scheduler.schedule(lapsed, Rating.AGAIN, lapseTime + DAY_MS)
        assertEquals(CardState.RELEARNING, relearningAgain.state)
        assertEquals(1, relearningAgain.lapses)

        val masteredLapse = scheduler.schedule(
            FsrsCardState(wordId = "w3", state = CardState.MASTERED, stability = 45.0, scheduledDays = 45, lastReviewEpochMs = baseTimeMs),
            Rating.AGAIN,
            baseTimeMs + 30L * DAY_MS
        )
        assertEquals(CardState.RELEARNING, masteredLapse.state)
        assertEquals(1, masteredLapse.lapses)
    }

    @Test
    fun byUnitRespectsUnitIsolationAndTargetCount() {
        val words = listOf(
            WordIndexMeta("u1_a", unitIndex = 1, orderInUnit = 1, alphaGroup = "A"),
            WordIndexMeta("u2_a", unitIndex = 2, orderInUnit = 1, alphaGroup = "B"),
            WordIndexMeta("u2_b", unitIndex = 2, orderInUnit = 2, alphaGroup = "B"),
            WordIndexMeta("u2_c", unitIndex = 2, orderInUnit = 3, alphaGroup = "B"),
            WordIndexMeta("u2_d", unitIndex = 2, orderInUnit = 4, alphaGroup = "B"),
            WordIndexMeta("u3_a", unitIndex = 3, orderInUnit = 1, alphaGroup = "C")
        )
        val cards = mapOf(
            "u2_a" to FsrsCardState(
                wordId = "u2_a",
                stability = 5.0,
                state = CardState.REVIEW,
                lastReviewEpochMs = baseTimeMs - 3 * DAY_MS,
                dueEpochMs = baseTimeMs + 2 * DAY_MS
            ),
            "u2_c" to FsrsCardState(
                wordId = "u2_c",
                stability = 3.0,
                state = CardState.REVIEW,
                lastReviewEpochMs = baseTimeMs - 5 * DAY_MS,
                dueEpochMs = baseTimeMs - 2 * DAY_MS
            )
        )

        val queue = StudyQueueBuilder.buildSessionQueue(
            words = words,
            cardsById = cards,
            config = SessionConfig(scope = StudyScope.BY_UNIT, targetCount = 3, unitIndex = 2),
            nowMs = baseTimeMs
        )

        assertEquals(3, queue.size)
        assertTrue(queue.all { it.startsWith("u2_") })
        assertEquals("u2_c", queue.first())
        assertTrue(queue.containsAll(listOf("u2_c", "u2_b", "u2_d")))
        assertFalse(queue.contains("u1_a"))
        assertFalse(queue.contains("u3_a"))

        val fullUnitQueue = StudyQueueBuilder.buildSessionQueue(
            words = words,
            cardsById = cards,
            config = SessionConfig(scope = StudyScope.BY_UNIT, targetCount = 10, unitIndex = 2),
            nowMs = baseTimeMs
        )
        assertEquals(listOf("u2_c", "u2_b", "u2_d", "u2_a"), fullUnitQueue)
    }

    @Test
    fun dueReviewOnlyExcludesNewAndMasteredCards() {
        val words = listOf(
            WordIndexMeta("new_1", 1, 1, "A"),
            WordIndexMeta("mastered_1", 1, 2, "A"),
            WordIndexMeta("future_1", 1, 3, "A"),
            WordIndexMeta("due_higher_r", 1, 4, "A"),
            WordIndexMeta("due_lowest_r", 1, 5, "A"),
            WordIndexMeta("due_relearning", 1, 6, "A")
        )
        val cards = mapOf(
            "new_1" to FsrsCardState("new_1", state = CardState.NEW, dueEpochMs = 0L),
            "mastered_1" to FsrsCardState(
                "mastered_1",
                stability = 45.0,
                state = CardState.MASTERED,
                lastReviewEpochMs = baseTimeMs - 60 * DAY_MS,
                dueEpochMs = baseTimeMs - DAY_MS
            ),
            "future_1" to FsrsCardState(
                "future_1",
                stability = 10.0,
                state = CardState.REVIEW,
                lastReviewEpochMs = baseTimeMs - 2 * DAY_MS,
                dueEpochMs = baseTimeMs + 8 * DAY_MS
            ),
            "due_higher_r" to FsrsCardState(
                "due_higher_r",
                stability = 10.0,
                state = CardState.REVIEW,
                lastReviewEpochMs = baseTimeMs - 10 * DAY_MS,
                dueEpochMs = baseTimeMs
            ),
            "due_lowest_r" to FsrsCardState(
                "due_lowest_r",
                stability = 2.0,
                state = CardState.REVIEW,
                lastReviewEpochMs = baseTimeMs - 12 * DAY_MS,
                dueEpochMs = baseTimeMs - 10 * DAY_MS
            ),
            "due_relearning" to FsrsCardState(
                "due_relearning",
                stability = 1.5,
                state = CardState.RELEARNING,
                lastReviewEpochMs = baseTimeMs - 3 * DAY_MS,
                dueEpochMs = baseTimeMs - DAY_MS
            )
        )

        val queue = StudyQueueBuilder.buildSessionQueue(
            words = words,
            cardsById = cards,
            config = SessionConfig(scope = StudyScope.DUE_REVIEW_ONLY, targetCount = 10),
            nowMs = baseTimeMs
        )

        assertEquals(listOf("due_lowest_r", "due_relearning", "due_higher_r"), queue)

        val cappedQueue = StudyQueueBuilder.buildSessionQueue(
            words = words,
            cardsById = cards,
            config = SessionConfig(scope = StudyScope.DUE_REVIEW_ONLY, targetCount = 2),
            nowMs = baseTimeMs
        )
        assertEquals(listOf("due_lowest_r", "due_relearning"), cappedQueue)
    }

    @Test
    fun hardWordsFocusSurfacesHighLapseAndKeywordCardsFirst() {
        val words = listOf(
            WordIndexMeta("normal_1", 1, 1, "A", isKeyWord = false),
            WordIndexMeta("keyword_new", 1, 2, "A", isKeyWord = true),
            WordIndexMeta("high_diff", 1, 3, "A", isKeyWord = false),
            WordIndexMeta("high_lapse", 1, 4, "A", isKeyWord = false),
            WordIndexMeta("normal_2", 1, 5, "A", isKeyWord = false)
        )
        val cards = mapOf(
            "normal_1" to FsrsCardState("normal_1", difficulty = 4.5, lapses = 0, state = CardState.REVIEW),
            "high_diff" to FsrsCardState("high_diff", difficulty = 8.2, lapses = 0, state = CardState.REVIEW),
            "high_lapse" to FsrsCardState("high_lapse", difficulty = 7.5, lapses = 3, state = CardState.RELEARNING)
        )

        val topThree = StudyQueueBuilder.buildSessionQueue(
            words = words,
            cardsById = cards,
            config = SessionConfig(scope = StudyScope.HARD_WORDS_FOCUS, targetCount = 3),
            nowMs = baseTimeMs
        )

        assertEquals(listOf("high_lapse", "high_diff", "keyword_new"), topThree)

        val filledFive = StudyQueueBuilder.buildSessionQueue(
            words = words,
            cardsById = cards,
            config = SessionConfig(scope = StudyScope.HARD_WORDS_FOCUS, targetCount = 5),
            nowMs = baseTimeMs
        )
        assertEquals(5, filledFive.size)
        assertEquals(listOf("high_lapse", "high_diff", "keyword_new"), filledFive.take(3))
    }

    @Test
    fun backlogCapReturnsTwoPointFiveXDailyGoalAndSmartMixBalancesQueue() {
        assertEquals(50, StudyQueueBuilder.computeEffectiveBacklogCap(20))
        assertEquals(25, StudyQueueBuilder.computeEffectiveBacklogCap(10))
        assertEquals(0, StudyQueueBuilder.computeEffectiveBacklogCap(0))

        val dueWords = (1..12).map { i ->
            WordIndexMeta("due_$i", unitIndex = 1, orderInUnit = i, alphaGroup = "A")
        }
        val newWords = (1..10).map { i ->
            WordIndexMeta("new_$i", unitIndex = 2, orderInUnit = i, alphaGroup = "B")
        }
        val cards = dueWords.associate { meta ->
            meta.wordId to FsrsCardState(
                wordId = meta.wordId,
                stability = 3.0,
                state = CardState.REVIEW,
                lastReviewEpochMs = baseTimeMs - (meta.orderInUnit + 3) * DAY_MS,
                dueEpochMs = baseTimeMs - meta.orderInUnit * DAY_MS
            )
        }

        val queue = StudyQueueBuilder.buildSessionQueue(
            words = dueWords + newWords,
            cardsById = cards,
            config = SessionConfig(scope = StudyScope.SMART_MIX, targetCount = 10),
            nowMs = baseTimeMs
        )
        assertEquals(10, queue.size)
        val reviewCount = queue.count { it.startsWith("due_") }
        val newCount = queue.count { it.startsWith("new_") }
        assertEquals(7, reviewCount)
        assertEquals(3, newCount)

        val fewNewQueue = StudyQueueBuilder.buildSessionQueue(
            words = dueWords + newWords.take(1),
            cardsById = cards,
            config = SessionConfig(scope = StudyScope.SMART_MIX, targetCount = 10),
            nowMs = baseTimeMs
        )
        assertEquals(10, fewNewQueue.size)
        assertEquals(9, fewNewQueue.count { it.startsWith("due_") })
        assertEquals(1, fewNewQueue.count { it.startsWith("new_") })
    }

    @Test
    fun unitSpreadSplitsTwentyIntoTenAndTenAndForecast7DaysCountsAccurately() {
        val unitWords = (1..20).map { i ->
            WordIndexMeta("w_$i", unitIndex = 1, orderInUnit = i, alphaGroup = "A")
        }
        val spread = StudyQueueBuilder.getUnitSpread(unitWords, pageIndex = 0)
        assertEquals(0, spread.pageIndex)
        assertEquals(1, spread.totalPages)
        assertEquals(10, spread.leftItems.size)
        assertEquals(10, spread.rightItems.size)
        assertEquals("w_1", spread.leftItems.first().wordId)
        assertEquals("w_10", spread.leftItems.last().wordId)
        assertEquals("w_11", spread.rightItems.first().wordId)
        assertEquals("w_20", spread.rightItems.last().wordId)

        val fortyFiveWords = (1..45).map { i ->
            WordIndexMeta("w_$i", unitIndex = 1, orderInUnit = i, alphaGroup = "A")
        }
        val clampedSpread = StudyQueueBuilder.getUnitSpread(fortyFiveWords, pageIndex = 99)
        assertEquals(2, clampedSpread.pageIndex)
        assertEquals(3, clampedSpread.totalPages)
        assertEquals(5, clampedSpread.leftItems.size)
        assertEquals(0, clampedSpread.rightItems.size)

        val scheduler = FsrsScheduler()
        val cards = listOf(
            FsrsCardState("new", state = CardState.NEW, dueEpochMs = 0L),
            FsrsCardState("mastered", state = CardState.MASTERED, dueEpochMs = baseTimeMs + DAY_MS),
            FsrsCardState("overdue", state = CardState.REVIEW, dueEpochMs = baseTimeMs - 2 * DAY_MS),
            FsrsCardState("today", state = CardState.LEARNING, dueEpochMs = baseTimeMs + 3_600_000L),
            FsrsCardState("day1", state = CardState.REVIEW, dueEpochMs = baseTimeMs + 1 * DAY_MS),
            FsrsCardState("day3_a", state = CardState.REVIEW, dueEpochMs = baseTimeMs + 3 * DAY_MS),
            FsrsCardState("day3_b", state = CardState.RELEARNING, dueEpochMs = baseTimeMs + 3 * DAY_MS + 1_000L),
            FsrsCardState("day6", state = CardState.REVIEW, dueEpochMs = baseTimeMs + 6 * DAY_MS),
            FsrsCardState("day7", state = CardState.REVIEW, dueEpochMs = baseTimeMs + 7 * DAY_MS)
        )

        val forecast = scheduler.forecast7Days(cards, baseTimeMs)
        assertEquals(7, forecast.size)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), forecast.map { it.dayOffset })
        assertEquals(listOf(2, 1, 0, 2, 0, 0, 1), forecast.map { it.dueCount })
    }

    @Test
    fun groupByAlphaOrGojuonPreservesSortedKeys() {
        val alphaWords = listOf(
            WordIndexMeta("z1", 1, 1, "Z"),
            WordIndexMeta("a2", 1, 2, "A"),
            WordIndexMeta("m1", 1, 1, "M"),
            WordIndexMeta("a1", 1, 1, "A")
        )
        val alphaGrouped = StudyQueueBuilder.groupByAlphaOrGojuon(alphaWords)
        assertEquals(listOf("A", "M", "Z"), alphaGrouped.keys.toList())
        assertEquals(listOf("a1", "a2"), alphaGrouped.getValue("A").map { it.wordId })

        val gojuonWords = listOf(
            WordIndexMeta("wa", 1, 1, "わ"),
            WordIndexMeta("ka", 1, 1, "か"),
            WordIndexMeta("a", 1, 1, "あ"),
            WordIndexMeta("na", 1, 1, "な"),
            WordIndexMeta("ra", 1, 1, "ら"),
            WordIndexMeta("sa", 1, 1, "さ"),
            WordIndexMeta("ha", 1, 1, "は"),
            WordIndexMeta("ya", 1, 1, "や"),
            WordIndexMeta("ta", 1, 1, "た"),
            WordIndexMeta("ma", 1, 1, "ま")
        )
        val gojuonGrouped = StudyQueueBuilder.groupByAlphaOrGojuon(gojuonWords)
        assertEquals(
            listOf("あ", "か", "さ", "た", "な", "は", "ま", "や", "ら", "わ"),
            gojuonGrouped.keys.toList()
        )
    }

    @Test
    fun fsrsParametersEqualityAndHashCodeRespectAllFields() {
        val p1 = FsrsParameters()
        val p2 = FsrsParameters(weights = FsrsParameters.DEFAULT_WEIGHTS.copyOf())
        val p3 = FsrsParameters(desiredRetention = 0.85)
        val modifiedWeights = FsrsParameters.DEFAULT_WEIGHTS.copyOf().apply { this[0] = 0.99 }
        val p4 = FsrsParameters(weights = modifiedWeights)

        assertEquals(p1, p2)
        assertEquals(p1.hashCode(), p2.hashCode())
        assertNotEquals(p1, p3)
        assertNotEquals(p1, p4)
    }

    @Test
    fun fixedShuffleOrderIsDeterministicAndBreaksSequentialOrder() {
        val letters = listOf("A", "B", "C", "D", "E", "F")
        val sequentialBook = (1..30).map { idx ->
            val unit = ((idx - 1) / 5) + 1
            val orderInUnit = ((idx - 1) % 5) + 1
            val letter = letters[(unit - 1).coerceIn(0, letters.lastIndex)]
            WordIndexMeta(
                wordId = "en_cet4_%03d".format(idx),
                unitIndex = unit,
                orderInUnit = orderInUnit,
                alphaGroup = letter,
            )
        }

        val sequentialQueue = StudyQueueBuilder.buildSessionQueue(
            words = sequentialBook,
            cardsById = emptyMap(),
            config = SessionConfig(scope = StudyScope.SMART_MIX, targetCount = 15, shuffleOrder = false),
            nowMs = baseTimeMs,
        )
        val shuffledRun1 = StudyQueueBuilder.buildSessionQueue(
            words = sequentialBook,
            cardsById = emptyMap(),
            config = SessionConfig(scope = StudyScope.SMART_MIX, targetCount = 15, shuffleOrder = true),
            nowMs = baseTimeMs,
        )
        val shuffledRun2 = StudyQueueBuilder.buildSessionQueue(
            words = sequentialBook,
            cardsById = emptyMap(),
            config = SessionConfig(scope = StudyScope.SMART_MIX, targetCount = 15, shuffleOrder = true),
            nowMs = baseTimeMs + 999_999L,
        )

        assertEquals(15, shuffledRun1.size)
        assertEquals("Fixed shuffle order must stay identical across calls/times", shuffledRun1, shuffledRun2)
        assertNotEquals("Fixed shuffle order must differ from sequential A..Z order", sequentialQueue, shuffledRun1)
        val unitSpread = shuffledRun1.map { id -> sequentialBook.first { it.wordId == id }.alphaGroup }.distinct()
        assertTrue("Fixed shuffle should mix multiple letters rather than only starting letters", unitSpread.size >= 3)
    }
}
