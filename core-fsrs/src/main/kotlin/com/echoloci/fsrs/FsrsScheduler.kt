package com.echoloci.fsrs

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin FSRS-5 spaced repetition scheduler implementing EchoLoci memory dynamics.
 */
class FsrsScheduler(
    val params: FsrsParameters = FsrsParameters()
) {

    /**
     * Computes recall probability `R(t, S)` in `(0.0, 1.0]` for [elapsedDays] and [stability].
     */
    fun retrievability(elapsedDays: Double, stability: Double): Double {
        if (stability <= 0.0 || elapsedDays <= 0.0) {
            return 1.0
        }
        val raw = (1.0 + FSRS_FACTOR * (elapsedDays / stability)).pow(FSRS_DECAY)
        return raw.coerceIn(Double.MIN_VALUE, 1.0)
    }

    /**
     * Computes the current estimated retrievability of [card] at [nowMs].
     */
    fun currentRetrievability(card: FsrsCardState, nowMs: Long): Double {
        return when (card.state) {
            CardState.NEW -> 1.0
            CardState.MASTERED -> 0.98
            else -> {
                if (card.lastReviewEpochMs <= 0L || nowMs <= card.lastReviewEpochMs) {
                    1.0
                } else {
                    val elapsedDays = (nowMs - card.lastReviewEpochMs).toDouble() / DAY_MS.toDouble()
                    retrievability(elapsedDays, card.stability)
                }
            }
        }
    }

    /**
     * Computes the next scheduled interval in whole days (`>= 1`, `<= maxIntervalDays`)
     * for [stability] at [desiredRetention].
     */
    fun nextInterval(
        stability: Double,
        desiredRetention: Double = params.desiredRetention,
        maxIntervalDays: Int = params.maxIntervalDays
    ): Int {
        val safeMax = maxOf(1, maxIntervalDays)
        if (stability <= 0.0) {
            return 1
        }
        val safeRetention = desiredRetention.coerceIn(0.01, 0.999)
        val rawDays = (stability / FSRS_FACTOR) * (safeRetention.pow(1.0 / FSRS_DECAY) - 1.0)
        return rawDays.roundToInt().coerceIn(1, safeMax)
    }

    /**
     * Advances [card] according to FSRS-5 given user [rating] at timestamp [nowMs].
     */
    fun schedule(card: FsrsCardState, rating: Rating, nowMs: Long): FsrsCardState {
        val elapsedInt = computeElapsedDaysInt(card, nowMs)

        if (rating == Rating.REMEMBERED) {
            val boostedStability = (maxOf(card.stability, 30.0) * 1.5)
                .coerceAtMost(params.maxIntervalDays.toDouble())
            val masteredDays = maxOf(30, nextInterval(boostedStability))
                .coerceAtMost(params.maxIntervalDays)
            val newDifficulty = if (card.state == CardState.NEW) {
                initialDifficulty(4)
            } else {
                updateDifficulty(card.difficulty, 4)
            }
            return card.copy(
                stability = boostedStability,
                difficulty = newDifficulty,
                elapsedDays = elapsedInt,
                scheduledDays = masteredDays,
                reps = card.reps + 1,
                state = CardState.MASTERED,
                lastReviewEpochMs = nowMs,
                dueEpochMs = nowMs + masteredDays.toLong() * DAY_MS
            )
        }

        val grade = ratingToGrade(rating)
        val candidateStabilities = if (card.state == CardState.NEW) {
            DoubleArray(4) { index -> initialStability(index + 1) }
        } else {
            val safeStability = maxOf(MIN_STABILITY, card.stability)
            val elapsedDouble = computeElapsedDaysDouble(card, nowMs)
            if (elapsedDouble < 1.0) {
                DoubleArray(4) { index -> shortTermStability(safeStability, index + 1) }
            } else {
                val r = retrievability(elapsedDouble, safeStability)
                doubleArrayOf(
                    forgetStability(card.difficulty, safeStability, r),
                    recallStability(card.difficulty, safeStability, r, Rating.HARD),
                    recallStability(card.difficulty, safeStability, r, Rating.GOOD),
                    recallStability(card.difficulty, safeStability, r, Rating.EASY)
                )
            }
        }

        val newDifficulty = if (card.state == CardState.NEW) {
            initialDifficulty(grade)
        } else {
            updateDifficulty(card.difficulty, grade)
        }

        val newStability = candidateStabilities[grade - 1]
            .coerceIn(MIN_STABILITY, params.maxIntervalDays.toDouble())

        val intervals = computeMonotonicIntervals(
            againStability = candidateStabilities[0],
            hardStability = candidateStabilities[1],
            goodStability = candidateStabilities[2],
            easyStability = candidateStabilities[3]
        )

        var newScheduledDays = intervals[grade - 1]
        val isReviewOrMastered = card.state == CardState.REVIEW || card.state == CardState.MASTERED
        if (rating == Rating.AGAIN && isReviewOrMastered && card.scheduledDays > 1) {
            newScheduledDays = minOf(newScheduledDays, card.scheduledDays - 1).coerceAtLeast(1)
        }

        val newLapses = if (rating == Rating.AGAIN && isReviewOrMastered) {
            card.lapses + 1
        } else {
            card.lapses
        }

        val newState = nextCardState(card.state, rating)

        return card.copy(
            stability = newStability,
            difficulty = newDifficulty,
            elapsedDays = elapsedInt,
            scheduledDays = newScheduledDays,
            reps = card.reps + 1,
            lapses = newLapses,
            state = newState,
            lastReviewEpochMs = nowMs,
            dueEpochMs = nowMs + newScheduledDays.toLong() * DAY_MS
        )
    }

    /**
     * Produces a 7-day due review forecast (`dayOffset = 0..6`), counting overdue cards in day 0
     * and excluding `NEW` and `MASTERED` cards.
     */
    fun forecast7Days(cards: Collection<FsrsCardState>, nowMs: Long): List<ForecastDay> {
        val counts = IntArray(7)
        for (card in cards) {
            if (card.state == CardState.NEW || card.state == CardState.MASTERED) {
                continue
            }
            val diffMs = card.dueEpochMs - nowMs
            val offset = if (diffMs <= 0L) 0 else (diffMs / DAY_MS).toInt()
            if (offset in 0..6) {
                counts[offset]++
            }
        }
        return (0..6).map { day -> ForecastDay(dayOffset = day, dueCount = counts[day]) }
    }

    private fun initialStability(grade: Int): Double {
        return maxOf(MIN_STABILITY, params.weights[grade - 1])
    }

    private fun initialDifficulty(grade: Int): Double {
        val w = params.weights
        val d0 = w[4] - exp(w[5] * (grade - 1).toDouble()) + 1.0
        return d0.coerceIn(MIN_DIFFICULTY, MAX_DIFFICULTY)
    }

    private fun updateDifficulty(currentDifficulty: Double, grade: Int): Double {
        val w = params.weights
        val d = currentDifficulty.coerceIn(MIN_DIFFICULTY, MAX_DIFFICULTY)
        val deltaD = -w[6] * (grade - 3).toDouble()
        val damped = d + deltaD * (10.0 - d) / 9.0
        val reverted = w[7] * initialDifficulty(4) + (1.0 - w[7]) * damped
        return reverted.coerceIn(MIN_DIFFICULTY, MAX_DIFFICULTY)
    }

    private fun recallStability(
        difficulty: Double,
        stability: Double,
        retrievability: Double,
        rating: Rating
    ): Double {
        val w = params.weights
        val d = difficulty.coerceIn(MIN_DIFFICULTY, MAX_DIFFICULTY)
        val hardPenalty = if (rating == Rating.HARD) w[15] else 1.0
        val easyBonus = if (rating == Rating.EASY) w[16] else 1.0
        val growth = exp(w[8]) *
            (11.0 - d) *
            stability.pow(-w[9]) *
            (exp(w[10] * (1.0 - retrievability)) - 1.0) *
            hardPenalty *
            easyBonus + 1.0
        return maxOf(MIN_STABILITY, stability * growth)
    }

    private fun forgetStability(
        difficulty: Double,
        stability: Double,
        retrievability: Double
    ): Double {
        val w = params.weights
        val d = difficulty.coerceIn(MIN_DIFFICULTY, MAX_DIFFICULTY)
        val raw = w[11] *
            d.pow(-w[12]) *
            ((stability + 1.0).pow(w[13]) - 1.0) *
            exp(w[14] * (1.0 - retrievability))
        return minOf(raw, stability).coerceAtLeast(MIN_STABILITY)
    }

    private fun shortTermStability(stability: Double, grade: Int): Double {
        val w = params.weights
        val updated = stability * exp(w[17] * (grade - 3 + w[18]))
        return maxOf(MIN_STABILITY, updated)
    }

    private fun computeMonotonicIntervals(
        againStability: Double,
        hardStability: Double,
        goodStability: Double,
        easyStability: Double
    ): IntArray {
        val maxIvl = params.maxIntervalDays
        val rawAgain = nextInterval(againStability)
        val rawHard = nextInterval(hardStability)
        val rawGood = nextInterval(goodStability)
        val rawEasy = nextInterval(easyStability)

        if (maxIvl < 3) {
            val hard = rawHard.coerceIn(1, maxIvl)
            val again = rawAgain.coerceIn(1, hard)
            val good = maxOf(rawGood, hard).coerceIn(1, maxIvl)
            val easy = maxOf(rawEasy, good).coerceIn(1, maxIvl)
            return intArrayOf(again, hard, good, easy)
        }

        val hard = rawHard.coerceIn(1, maxIvl - 2)
        val again = rawAgain.coerceIn(1, hard)
        val good = maxOf(rawGood, hard + 1).coerceAtMost(maxIvl - 1)
        val easy = maxOf(rawEasy, good + 1).coerceAtMost(maxIvl)
        return intArrayOf(again, hard, good, easy)
    }

    private fun nextCardState(currentState: CardState, rating: Rating): CardState {
        return when (currentState) {
            CardState.NEW -> when (rating) {
                Rating.AGAIN, Rating.HARD -> CardState.LEARNING
                Rating.GOOD, Rating.EASY -> CardState.REVIEW
                Rating.REMEMBERED -> CardState.MASTERED
            }
            CardState.LEARNING -> when (rating) {
                Rating.AGAIN, Rating.HARD -> CardState.LEARNING
                Rating.GOOD, Rating.EASY -> CardState.REVIEW
                Rating.REMEMBERED -> CardState.MASTERED
            }
            CardState.RELEARNING -> when (rating) {
                Rating.AGAIN, Rating.HARD -> CardState.RELEARNING
                Rating.GOOD, Rating.EASY -> CardState.REVIEW
                Rating.REMEMBERED -> CardState.MASTERED
            }
            CardState.REVIEW -> when (rating) {
                Rating.AGAIN -> CardState.RELEARNING
                Rating.HARD, Rating.GOOD, Rating.EASY -> CardState.REVIEW
                Rating.REMEMBERED -> CardState.MASTERED
            }
            CardState.MASTERED -> when (rating) {
                Rating.AGAIN -> CardState.RELEARNING
                Rating.HARD -> CardState.REVIEW
                Rating.GOOD, Rating.EASY, Rating.REMEMBERED -> CardState.MASTERED
            }
        }
    }

    private fun computeElapsedDaysDouble(card: FsrsCardState, nowMs: Long): Double {
        if (card.lastReviewEpochMs <= 0L || nowMs <= card.lastReviewEpochMs) {
            return 0.0
        }
        return (nowMs - card.lastReviewEpochMs).toDouble() / DAY_MS.toDouble()
    }

    private fun computeElapsedDaysInt(card: FsrsCardState, nowMs: Long): Int {
        if (card.state == CardState.NEW || card.lastReviewEpochMs <= 0L || nowMs <= card.lastReviewEpochMs) {
            return 0
        }
        return ((nowMs - card.lastReviewEpochMs) / DAY_MS).toInt()
    }

    private fun ratingToGrade(rating: Rating): Int = when (rating) {
        Rating.AGAIN -> 1
        Rating.HARD -> 2
        Rating.GOOD -> 3
        Rating.EASY -> 4
        Rating.REMEMBERED -> 4
    }

    companion object {
        const val DAY_MS: Long = 86_400_000L
        const val FSRS_DECAY: Double = -0.5
        const val FSRS_FACTOR: Double = 19.0 / 81.0
        private const val MIN_STABILITY: Double = 0.1
        private const val MIN_DIFFICULTY: Double = 1.0
        private const val MAX_DIFFICULTY: Double = 10.0
    }
}
