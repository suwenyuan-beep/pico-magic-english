package com.echoloci.fsrs

/**
 * Learning lifecycle state of a vocabulary flashcard in FSRS-5.
 */
enum class CardState {
    NEW,
    LEARNING,
    REVIEW,
    RELEARNING,
    MASTERED
}

/**
 * User self-assessment rating for a vocabulary card review.
 */
enum class Rating {
    AGAIN,
    HARD,
    GOOD,
    EASY,
    REMEMBERED
}

/**
 * Configuration parameters for the FSRS-5 spaced repetition scheduler.
 */
data class FsrsParameters(
    val weights: DoubleArray = DEFAULT_WEIGHTS,
    val desiredRetention: Double = 0.90,
    val maxIntervalDays: Int = 3650
) {
    init {
        require(weights.size >= 19) {
            "FSRS-5 requires at least 19 weights, got ${weights.size}"
        }
        require(desiredRetention > 0.0 && desiredRetention < 1.0) {
            "desiredRetention must be in (0.0, 1.0), got $desiredRetention"
        }
        require(maxIntervalDays >= 1) {
            "maxIntervalDays must be >= 1, got $maxIntervalDays"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as FsrsParameters

        if (!weights.contentEquals(other.weights)) return false
        if (desiredRetention != other.desiredRetention) return false
        if (maxIntervalDays != other.maxIntervalDays) return false

        return true
    }

    override fun hashCode(): Int {
        var result = weights.contentHashCode()
        result = 31 * result + desiredRetention.hashCode()
        result = 31 * result + maxIntervalDays
        return result
    }

    companion object {
        /**
         * Standard 19 FSRS-5 default parameter weights.
         */
        val DEFAULT_WEIGHTS: DoubleArray = doubleArrayOf(
            0.4072, 1.1829, 3.1262, 15.4722,
            7.2102, 0.5316, 1.0651, 0.0234,
            1.616, 0.1544, 1.0824, 1.9813,
            0.0953, 0.2975, 2.2042, 0.2407,
            2.9466, 0.5034, 0.6567
        )
    }
}

/**
 * Persistent FSRS scheduling state for a single vocabulary word.
 */
data class FsrsCardState(
    val wordId: String,
    val stability: Double = 0.0,
    val difficulty: Double = 5.0,
    val elapsedDays: Int = 0,
    val scheduledDays: Int = 0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val state: CardState = CardState.NEW,
    val lastReviewEpochMs: Long = 0L,
    val dueEpochMs: Long = 0L,
    val isKeyWord: Boolean = false,
    val inMemoryPalace: Boolean = false
)

/**
 * Scope modes for assembling a study session queue.
 */
enum class StudyScope {
    SMART_MIX,
    BY_UNIT,
    DUE_REVIEW_ONLY,
    HARD_WORDS_FOCUS
}

/**
 * Configuration describing which cards and how many to include in a study session.
 */
data class SessionConfig(
    val scope: StudyScope = StudyScope.SMART_MIX,
    val targetCount: Int = 20,
    val unitIndex: Int = 1,
    val shuffleOrder: Boolean = false
)

/**
 * Lightweight word indexing metadata used for queue building, book spreads, and alpha grouping.
 */
data class WordIndexMeta(
    val wordId: String,
    val unitIndex: Int,
    val orderInUnit: Int,
    val alphaGroup: String,
    val isKeyWord: Boolean = false,
    val inMemoryPalace: Boolean = false
)

/**
 * Forecast count of scheduled reviews falling on a relative day offset (`0` = today / overdue).
 */
data class ForecastDay(
    val dayOffset: Int,
    val dueCount: Int
)

/**
 * Two-page open-book spread slice for spatial vocabulary browsing.
 */
data class SpreadPage<T>(
    val pageIndex: Int,
    val totalPages: Int,
    val leftItems: List<T>,
    val rightItems: List<T>
)
