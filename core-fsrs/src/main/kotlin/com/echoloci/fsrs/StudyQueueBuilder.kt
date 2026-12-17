package com.echoloci.fsrs

import kotlin.math.ceil

/**
 * Pure-Kotlin builder for study session queues, book spread pages, and alphabet/gojuon indexes.
 */
object StudyQueueBuilder {

    private val defaultScheduler = FsrsScheduler()

    private val GOJUON_ROWS = listOf("あ", "か", "さ", "た", "な", "は", "ま", "や", "ら", "わ")
    private val GOJUON_ROW_INDEX = GOJUON_ROWS.withIndex().associate { it.value to it.index }

    private val KANA_TO_GOJUON_ROW_INDEX: Map<Char, Int> = buildMap {
        val rows = listOf(
            "あいうえおぁぃぅぇぉアイウエオァィゥェォ",
            "かきくけこがぎぐげごカキクケコガギグゲゴ",
            "さしすせそざじずぜぞサシスセソザジズゼゾ",
            "たちつてとだぢづでどっタチツテトダヂヅデドッ",
            "なにぬねのナニヌネノ",
            "はひふへほばびぶべぼぱぴぷぺぽハヒフヘホバビブベボパピプペポ",
            "まみむめもマミムメモ",
            "やゆよゃゅょヤユヨャュョ",
            "らりるれろラリルレロ",
            "わをんゎワヲンヮ"
        )
        rows.forEachIndexed { rowIdx, chars ->
            chars.forEach { ch -> put(ch, rowIdx) }
        }
    }

    /**
     * Builds an ordered list of `wordId`s for the requested [config] at [nowMs].
     */
    fun buildSessionQueue(
        words: List<WordIndexMeta>,
        cardsById: Map<String, FsrsCardState>,
        config: SessionConfig,
        nowMs: Long
    ): List<String> = buildSessionQueue(words, cardsById, config, nowMs, defaultScheduler)

    /**
     * Builds an ordered list of `wordId`s for the requested [config] at [nowMs] using [scheduler].
     */
    fun buildSessionQueue(
        words: List<WordIndexMeta>,
        cardsById: Map<String, FsrsCardState>,
        config: SessionConfig,
        nowMs: Long,
        scheduler: FsrsScheduler
    ): List<String> {
        if (config.targetCount <= 0 || words.isEmpty()) {
            return emptyList()
        }
        val uniqueWords = words.distinctBy { it.wordId }
        return when (config.scope) {
            StudyScope.SMART_MIX -> buildSmartMixQueue(uniqueWords, cardsById, config.targetCount, nowMs, scheduler, config.shuffleOrder)
            StudyScope.BY_UNIT -> buildByUnitQueue(uniqueWords, cardsById, config, nowMs, scheduler)
            StudyScope.DUE_REVIEW_ONLY -> buildDueReviewOnlyQueue(uniqueWords, cardsById, config.targetCount, nowMs, scheduler)
            StudyScope.HARD_WORDS_FOCUS -> buildHardWordsFocusQueue(uniqueWords, cardsById, config.targetCount)
        }
    }

    /**
     * Computes a deterministic 64-bit sort key for [wordId] using FNV-1a followed by a SplitMix64
     * finalizer so "fixed shuffled" vocabulary ordering never changes across sessions or devices.
     */
    fun stableShuffleKey(wordId: String): Long {
        var hash = -3750763034362895579L // 0xcbf29ce484222325UL
        for (i in 0 until wordId.length) {
            hash = hash xor wordId[i].code.toLong()
            hash *= 1099511628211L
        }
        hash = (hash xor (hash ushr 30)) * -4658895280553007687L
        hash = (hash xor (hash ushr 27)) * -7723592293110705685L
        return hash xor (hash ushr 31)
    }

    /**
     * Computes the maximum active overdue backlog considered for a given [dailyGoal].
     */
    fun computeEffectiveBacklogCap(dailyGoal: Int): Int {
        if (dailyGoal <= 0) return 0
        return (dailyGoal * 2.5).toInt()
    }

    /**
     * Slices [words] into a two-page open-book spread (`leftItems` + `rightItems`), clamping [pageIndex].
     */
    fun getUnitSpread(
        words: List<WordIndexMeta>,
        pageIndex: Int,
        itemsPerSpread: Int = 20
    ): SpreadPage<WordIndexMeta> {
        if (words.isEmpty()) {
            return SpreadPage(
                pageIndex = 0,
                totalPages = 0,
                leftItems = emptyList(),
                rightItems = emptyList()
            )
        }
        val safePerSpread = maxOf(1, itemsPerSpread)
        val totalPages = (words.size + safePerSpread - 1) / safePerSpread
        val clampedPage = pageIndex.coerceIn(0, totalPages - 1)
        val start = clampedPage * safePerSpread
        val end = minOf(start + safePerSpread, words.size)
        val slice = words.subList(start, end)
        val leftCap = (safePerSpread + 1) / 2
        return SpreadPage(
            pageIndex = clampedPage,
            totalPages = totalPages,
            leftItems = slice.take(leftCap),
            rightItems = slice.drop(leftCap)
        )
    }

    /**
     * Groups [words] by `alphaGroup` while preserving canonical `A..Z` or Japanese gojuon row key ordering.
     */
    fun groupByAlphaOrGojuon(words: List<WordIndexMeta>): Map<String, List<WordIndexMeta>> {
        if (words.isEmpty()) return emptyMap()
        val grouped = words.groupBy { it.alphaGroup.trim().ifEmpty { "#" } }
        val sortedKeys = grouped.keys.sortedWith(alphaGroupKeyComparator)
        val result = LinkedHashMap<String, List<WordIndexMeta>>(sortedKeys.size)
        for (key in sortedKeys) {
            val items = grouped.getValue(key)
                .sortedWith(compareBy<WordIndexMeta>({ it.unitIndex }, { it.orderInUnit }))
            result[key] = items
        }
        return result
    }

    private fun buildSmartMixQueue(
        words: List<WordIndexMeta>,
        cardsById: Map<String, FsrsCardState>,
        targetCount: Int,
        nowMs: Long,
        scheduler: FsrsScheduler,
        shuffleOrder: Boolean
    ): List<String> {
        val backlogCap = ceil(targetCount * 2.5).toInt()
        val reviewCap = minOf(targetCount, ceil(targetCount * 0.7).toInt())

        val dueReviews = sortDueReviews(words, cardsById, nowMs, scheduler)
        val activeOverdue = dueReviews.take(backlogCap)
        val newWords = sortNewWords(words, cardsById, shuffleOrder)

        val selectedReviews = activeOverdue.take(reviewCap)
        val remainingSlots = targetCount - selectedReviews.size
        val selectedNew = newWords.take(remainingSlots)

        val result = ArrayList<String>(targetCount)
        selectedReviews.forEach { result.add(it.wordId) }
        selectedNew.forEach { result.add(it.wordId) }

        if (result.size < targetCount && activeOverdue.size > selectedReviews.size) {
            val overflowReviews = activeOverdue
                .drop(selectedReviews.size)
                .take(targetCount - result.size)
            overflowReviews.forEach { result.add(it.wordId) }
        }
        return result
    }

    private fun buildByUnitQueue(
        words: List<WordIndexMeta>,
        cardsById: Map<String, FsrsCardState>,
        config: SessionConfig,
        nowMs: Long,
        scheduler: FsrsScheduler
    ): List<String> {
        val unitWords = words.filter { it.unitIndex == config.unitIndex }
        if (unitWords.isEmpty()) return emptyList()

        val dueReviews = sortDueReviews(unitWords, cardsById, nowMs, scheduler)
        val newWords = sortNewWords(unitWords, cardsById, config.shuffleOrder)
        val prioritizedIds = HashSet<String>(dueReviews.size + newWords.size)
        dueReviews.forEach { prioritizedIds.add(it.wordId) }
        newWords.forEach { prioritizedIds.add(it.wordId) }

        val remaining = unitWords
            .filter { it.wordId !in prioritizedIds }
            .sortedWith(
                compareBy<WordIndexMeta>(
                    { cardsById[it.wordId]?.state == CardState.MASTERED },
                    { it.orderInUnit },
                    { !isKeyWord(it, cardsById[it.wordId]) }
                )
            )

        return (dueReviews + newWords + remaining)
            .take(config.targetCount)
            .map { it.wordId }
    }

    private fun buildDueReviewOnlyQueue(
        words: List<WordIndexMeta>,
        cardsById: Map<String, FsrsCardState>,
        targetCount: Int,
        nowMs: Long,
        scheduler: FsrsScheduler
    ): List<String> {
        return sortDueReviews(words, cardsById, nowMs, scheduler)
            .take(targetCount)
            .map { it.wordId }
    }

    private fun buildHardWordsFocusQueue(
        words: List<WordIndexMeta>,
        cardsById: Map<String, FsrsCardState>,
        targetCount: Int
    ): List<String> {
        return words
            .sortedWith { a, b ->
                val cardA = cardsById[a.wordId]
                val cardB = cardsById[b.wordId]

                val masteredA = cardA?.state == CardState.MASTERED
                val masteredB = cardB?.state == CardState.MASTERED
                if (masteredA != masteredB) {
                    return@sortedWith if (masteredA) 1 else -1
                }

                val lapsesA = cardA?.lapses ?: 0
                val lapsesB = cardB?.lapses ?: 0
                val diffA = cardA?.difficulty ?: 5.0
                val diffB = cardB?.difficulty ?: 5.0
                val keyA = isKeyWord(a, cardA)
                val keyB = isKeyWord(b, cardB)

                val hardA = lapsesA > 0 || diffA >= 6.5 || keyA
                val hardB = lapsesB > 0 || diffB >= 6.5 || keyB
                if (hardA != hardB) {
                    return@sortedWith if (hardA) -1 else 1
                }

                if (lapsesA != lapsesB) {
                    return@sortedWith lapsesB.compareTo(lapsesA)
                }
                val diffCmp = diffB.compareTo(diffA)
                if (diffCmp != 0) {
                    return@sortedWith diffCmp
                }
                if (keyA != keyB) {
                    return@sortedWith if (keyA) -1 else 1
                }
                val unitCmp = a.unitIndex.compareTo(b.unitIndex)
                if (unitCmp != 0) unitCmp else a.orderInUnit.compareTo(b.orderInUnit)
            }
            .take(targetCount)
            .map { it.wordId }
    }

    private fun sortDueReviews(
        words: List<WordIndexMeta>,
        cardsById: Map<String, FsrsCardState>,
        nowMs: Long,
        scheduler: FsrsScheduler
    ): List<WordIndexMeta> {
        return words
            .filter { word ->
                val card = cardsById[word.wordId]
                card != null &&
                    card.state != CardState.NEW &&
                    card.state != CardState.MASTERED &&
                    card.dueEpochMs <= nowMs
            }
            .sortedWith { a, b ->
                val cardA = cardsById.getValue(a.wordId)
                val cardB = cardsById.getValue(b.wordId)
                val rCmp = scheduler.currentRetrievability(cardA, nowMs)
                    .compareTo(scheduler.currentRetrievability(cardB, nowMs))
                if (rCmp != 0) return@sortedWith rCmp

                val dueCmp = cardA.dueEpochMs.compareTo(cardB.dueEpochMs)
                if (dueCmp != 0) return@sortedWith dueCmp

                val keyA = isKeyWord(a, cardA)
                val keyB = isKeyWord(b, cardB)
                if (keyA != keyB) return@sortedWith if (keyA) -1 else 1

                val unitCmp = a.unitIndex.compareTo(b.unitIndex)
                if (unitCmp != 0) unitCmp else a.orderInUnit.compareTo(b.orderInUnit)
            }
    }

    private fun sortNewWords(
        words: List<WordIndexMeta>,
        cardsById: Map<String, FsrsCardState>,
        shuffleOrder: Boolean = false
    ): List<WordIndexMeta> {
        val newWords = words.filter { word ->
            val card = cardsById[word.wordId]
            card == null || card.state == CardState.NEW
        }
        return if (shuffleOrder) {
            newWords.sortedWith(
                compareBy<WordIndexMeta>(
                    { stableShuffleKey(it.wordId) },
                    { it.wordId }
                )
            )
        } else {
            newWords.sortedWith(
                compareBy<WordIndexMeta>(
                    { it.unitIndex },
                    { it.orderInUnit },
                    { !isKeyWord(it, cardsById[it.wordId]) }
                )
            )
        }
    }

    private fun isKeyWord(word: WordIndexMeta, card: FsrsCardState?): Boolean {
        return word.isKeyWord || (card?.isKeyWord == true)
    }

    private val alphaGroupKeyComparator = Comparator<String> { a, b ->
        val rankA = alphaKeyRank(a)
        val rankB = alphaKeyRank(b)
        if (rankA.tier != rankB.tier) return@Comparator rankA.tier.compareTo(rankB.tier)
        if (rankA.primary != rankB.primary) return@Comparator rankA.primary.compareTo(rankB.primary)
        a.compareTo(b)
    }

    private data class KeyRank(val tier: Int, val primary: Int)

    private fun alphaKeyRank(key: String): KeyRank {
        val trimmed = key.trim()
        val exactGojuon = GOJUON_ROW_INDEX[trimmed]
        if (exactGojuon != null) {
            return KeyRank(tier = 1, primary = exactGojuon)
        }
        val firstChar = trimmed.firstOrNull()
        if (firstChar != null) {
            val upper = firstChar.uppercaseChar()
            if (upper in 'A'..'Z') {
                return KeyRank(tier = 0, primary = upper - 'A')
            }
            val kanaRow = KANA_TO_GOJUON_ROW_INDEX[firstChar]
            if (kanaRow != null) {
                return KeyRank(tier = 1, primary = kanaRow)
            }
        }
        return KeyRank(tier = 2, primary = 0)
    }
}
