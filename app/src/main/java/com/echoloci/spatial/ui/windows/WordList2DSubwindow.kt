package com.echoloci.spatial.ui.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.FsrsCardState
import com.echoloci.spatial.model.AppScreen
import com.echoloci.spatial.model.BookBrowseMode
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.MyVocabMode
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.model.WordListSection
import com.echoloci.spatial.model.computeMasterySegments
import com.echoloci.spatial.model.resolveWordStatus
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoBadgeChip
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoGlassCard
import com.echoloci.spatial.ui.theme.EchoPlanarContainerSurface
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.SearchFieldDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

private enum class WordStatusFilter(val label: String) {
    ALL("全部"),
    UNLEARNED("未学"),
    DUE("待复习"),
    KEY_WORDS("⭐ 重点"),
    PALACE("🏛️ 宫殿"),
    MASTERED("✓ 已记住")
}

private enum class WordGroupMode(val label: String) {
    ORDER("连续词序 (无单元)"),
    ALPHA("A–Z 字母")
}

/**
 * Floating 2D dictionary index window with live SearchField, status filters,
 * Unit / Alphabet-Gojuon grouping, and quick shadowing / FSRS actions.
 */
@Composable
fun WordList2DSubwindow() {
    val context = LocalContext.current
    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val state by store.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf(WordStatusFilter.ALL) }
    var groupMode by remember { mutableStateOf(WordGroupMode.ORDER) }
    var selectedGroupKey by remember { mutableStateOf<String?>(null) }

    val activeSection = state.activeWordListSection

    DisposableEffect(store) {
        onDispose {
            val cur = store.state.value
            if (cur.screen == AppScreen.OPEN_BOOK &&
                cur.openBookBrowseMode == BookBrowseMode.LIST_2D
            ) {
                store.switchBookBrowseMode(BookBrowseMode.BOOK_3D)
            }
        }
    }

    LaunchedEffect(state.settings.selectedBookId, activeSection, groupMode) {
        selectedGroupKey = null
        listState.scrollToItem(0)
    }

    val activeBookMeta = state.currentBookMeta
    val accent = EchoColors.accentFor(false)
    val softAccent = EchoColors.softAccentFor(false)

    val bookWords = state.currentBookWords
    val alphaGroups = remember(state.settings.selectedBookId, bookWords) {
        store.getAlphaGroupsForCurrentBook()
    }
    val groupJumpKeys = remember(groupMode, alphaGroups) {
        when (groupMode) {
            WordGroupMode.ORDER -> emptyList()
            WordGroupMode.ALPHA -> alphaGroups.keys.toList()
        }
    }

    val anchoredIds = remember(state.currentBookMemoryAnchors) {
        state.currentBookMemoryAnchors.map { it.wordId }.toSet()
    }
    val nowMs = remember(state.cardsById, statusFilter, activeSection) { System.currentTimeMillis() }
    val startOfTodayMs = remember(state.cardsById, activeSection) {
        LocalDate.now()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }

    val sectionBaseWords = remember(
        activeSection,
        bookWords,
        state.cardsById,
        anchoredIds,
        state.wrongWordIds,
        startOfTodayMs,
    ) {
        when (activeSection) {
            WordListSection.ACTIVE_BOOK -> bookWords
            WordListSection.TODAY_STUDY -> {
                bookWords
                    .filter { (state.cardsById[it.id]?.lastReviewEpochMs ?: 0L) >= startOfTodayMs }
                    .sortedByDescending { state.cardsById[it.id]?.lastReviewEpochMs ?: 0L }
            }
            WordListSection.MY_VOCAB -> {
                bookWords.filter { entry ->
                    val card = state.cardsById[entry.id]
                    card?.isKeyWord == true || card?.inMemoryPalace == true || entry.id in anchoredIds
                }
            }
            WordListSection.LEARNED_HISTORY -> {
                bookWords
                    .filter { entry ->
                        val card = state.cardsById[entry.id]
                        card != null && (card.state != CardState.NEW || card.reps > 0)
                    }
                    .sortedByDescending { state.cardsById[it.id]?.lastReviewEpochMs ?: 0L }
            }
        }
    }

    val orderedBaseWords = remember(
        activeSection,
        sectionBaseWords,
        groupMode,
        selectedGroupKey,
        alphaGroups,
    ) {
        if (activeSection != WordListSection.ACTIVE_BOOK) {
            sectionBaseWords
        } else {
            when (groupMode) {
                WordGroupMode.ORDER -> sectionBaseWords
                WordGroupMode.ALPHA -> {
                    if (selectedGroupKey != null && alphaGroups.containsKey(selectedGroupKey)) {
                        alphaGroups[selectedGroupKey].orEmpty()
                    } else {
                        alphaGroups.values.flatten()
                    }
                }
            }
        }
    }

    val statusCounts = remember(orderedBaseWords, state.cardsById, anchoredIds) {
        val counts = HashMap<WordStatusFilter, Int>(WordStatusFilter.entries.size)
        counts[WordStatusFilter.ALL] = orderedBaseWords.size
        var unlearned = 0
        var due = 0
        var key = 0
        var palace = 0
        var mastered = 0
        for (entry in orderedBaseWords) {
            val card = state.cardsById[entry.id]
            val st = card?.state ?: CardState.NEW
            if (st == CardState.NEW) unlearned++
            if (st != CardState.NEW && st != CardState.MASTERED) due++
            if (card?.isKeyWord == true) key++
            if ((card?.inMemoryPalace == true) || entry.id in anchoredIds) palace++
            if (st == CardState.MASTERED) mastered++
        }
        counts[WordStatusFilter.UNLEARNED] = unlearned
        counts[WordStatusFilter.DUE] = due
        counts[WordStatusFilter.KEY_WORDS] = key
        counts[WordStatusFilter.PALACE] = palace
        counts[WordStatusFilter.MASTERED] = mastered
        counts
    }

    val filteredWords = remember(
        orderedBaseWords,
        searchQuery,
        statusFilter,
        state.cardsById,
        anchoredIds,
    ) {
        val query = searchQuery.trim().lowercase()
        orderedBaseWords.filter { entry ->
            val card = state.cardsById[entry.id]
            val matchesStatus = when (statusFilter) {
                WordStatusFilter.ALL -> true
                WordStatusFilter.UNLEARNED -> (card == null || card.state == CardState.NEW)
                WordStatusFilter.DUE -> (card != null && card.state != CardState.NEW && card.state != CardState.MASTERED)
                WordStatusFilter.KEY_WORDS -> (card?.isKeyWord == true)
                WordStatusFilter.PALACE -> ((card?.inMemoryPalace == true) || entry.id in anchoredIds)
                WordStatusFilter.MASTERED -> (card?.state == CardState.MASTERED)
            }
            if (!matchesStatus) return@filter false
            if (query.isEmpty()) return@filter true

            entry.word.lowercase().contains(query) ||
                entry.reading.lowercase().contains(query) ||
                entry.romajiOrSyllables.lowercase().contains(query) ||
                entry.meaningZh.lowercase().contains(query)
        }
    }

    EchoPlanarContainerSurface {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top bar: Section Title + Mode Switch + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "${activeSection.badgeIcon} ${activeSection.title}",
                        color = EchoColors.InkPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    EchoBadgeChip(
                        text = "${filteredWords.size} / ${sectionBaseWords.size} 词",
                        color = accent,
                        backgroundColor = softAccent,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (activeSection == WordListSection.MY_VOCAB) {
                        EchoSecondaryPill(
                            text = if (state.settings.prioritizeMyVocab) "⭐ 生词优先背: 开" else "⭐ 生词优先背",
                            active = state.settings.prioritizeMyVocab,
                            accentColor = EchoColors.GoldAccent,
                            onClick = {
                                store.updateSettings(prioritizeMyVocab = !state.settings.prioritizeMyVocab)
                            },
                        )
                        EchoSecondaryPill(
                            text = "🏛️ 记忆宫殿",
                            accentColor = EchoColors.IceDecay,
                            onClick = {
                                store.setPreferredMyVocabMode(MyVocabMode.MEMORY_PALACE)
                                store.navigateTo(AppScreen.MEMORY_PALACE)
                                closeWordListWindow(navigator)
                            },
                        )
                    }
                    EchoSecondaryPill(
                        text = "✕ 关闭",
                        onClick = {
                            if (state.screen == AppScreen.OPEN_BOOK) {
                                store.switchBookBrowseMode(BookBrowseMode.BOOK_3D)
                            }
                            closeWordListWindow(navigator)
                        },
                    )
                }
            }

            // Section switcher tabs
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(WordListSection.entries) { section ->
                    EchoSecondaryPill(
                        text = "${section.badgeIcon} ${section.title}",
                        active = activeSection == section,
                        accentColor = accent,
                        onClick = {
                            store.openWordListSection(section)
                            statusFilter = WordStatusFilter.ALL
                            coroutineScope.launch { listState.scrollToItem(0) }
                        },
                    )
                }
            }

            // Book selector chips (CET-4 / CET-6 / 考研)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.books, key = { it.bookId }) { book ->
                    val selected = book.bookId == state.settings.selectedBookId
                    val bookAccent = EchoColors.accentFor(false)
                    EchoSecondaryPill(
                        text = shortBookLabel(book.bookId, book.title),
                        active = selected,
                        accentColor = bookAccent,
                        onClick = { store.quickSwitchBook(book.bookId) },
                    )
                }
            }

            // Live SearchField
            SearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                onSearch = {},
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = "搜索英语单词、音标、词缀音节或中文释义…",
                        color = Color(0xFFD0DCF2),
                        fontSize = 14.sp,
                    )
                },
                colors = SearchFieldDefaults.searchFieldColors(
                    textColor = Color(0xFFFDF8EB),
                    backgroundColor = Color(0x99111B33),
                    focusedColor = Color(0xCC182747),
                    placeholderColor = Color(0xFFD0DCF2),
                ),
            )

            // Status filter chips
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(WordStatusFilter.entries) { filter ->
                    val count = statusCounts[filter] ?: 0
                    val filterAccent = when (filter) {
                        WordStatusFilter.MASTERED -> EchoColors.MintSuccess
                        WordStatusFilter.KEY_WORDS -> EchoColors.GoldAccent
                        WordStatusFilter.PALACE -> EchoColors.IceDecay
                        else -> accent
                    }
                    EchoSecondaryPill(
                        text = "${filter.label} ($count)",
                        active = statusFilter == filter,
                        accentColor = filterAccent,
                        onClick = {
                            statusFilter = filter
                            coroutineScope.launch { listState.scrollToItem(0) }
                        },
                    )
                }
            }

            // Group mode chips + Quick jump pills (Active Book only)
            if (activeSection == WordListSection.ACTIVE_BOOK) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WordGroupMode.entries.forEach { mode ->
                        EchoSecondaryPill(
                            text = mode.label,
                            active = groupMode == mode,
                            accentColor = accent,
                            onClick = { groupMode = mode },
                        )
                    }
                }

                if (groupJumpKeys.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item {
                            EchoSecondaryPill(
                                text = "全部",
                                active = selectedGroupKey == null,
                                accentColor = accent,
                                onClick = {
                                    selectedGroupKey = null
                                    coroutineScope.launch { listState.scrollToItem(0) }
                                },
                            )
                        }
                        items(groupJumpKeys) { groupKey ->
                            EchoSecondaryPill(
                                text = groupKey,
                                active = selectedGroupKey == groupKey,
                                accentColor = accent,
                                onClick = {
                                    selectedGroupKey = if (selectedGroupKey == groupKey) null else groupKey
                                    coroutineScope.launch { listState.scrollToItem(0) }
                                },
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = EchoColors.GlassDivider)

            // Word rows
            if (filteredWords.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "没有找到符合当前筛选条件的词汇",
                            color = EchoColors.InkSecondary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        EchoSecondaryPill(
                            text = "重置搜索与筛选",
                            accentColor = accent,
                            onClick = {
                                searchQuery = ""
                                statusFilter = WordStatusFilter.ALL
                                selectedGroupKey = null
                            },
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filteredWords, key = { it.id }) { entry ->
                        val card = state.cardsById[entry.id]
                        val isSelected = state.selectedBookRowWordId == entry.id
                        val isKeyWord = card?.isKeyWord == true
                        val inPalace = (card?.inMemoryPalace == true) || entry.id in anchoredIds
                        val isMastered = card?.state == CardState.MASTERED
                        WordListRowCard(
                            entry = entry,
                            card = card,
                            nowMs = nowMs,
                            accent = accent,
                            softAccent = softAccent,
                            selected = isSelected,
                            isKeyWord = isKeyWord,
                            inPalace = inPalace,
                            isMastered = isMastered,
                            showMasterySegments = activeSection == WordListSection.LEARNED_HISTORY,
                            onRowClick = { store.selectBookRowWord(entry.id) },
                            onSpeak = { store.audioEngine.speakWordQuick(entry) },
                            onRemembered = { store.markRemembered(entry.id, "wordlist_2d") },
                            onToggleKey = { store.toggleKeyWord(entry.id) },
                            onTogglePalace = { store.toggleMemoryPalace(entry.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WordListRowCard(
    entry: WordEntry,
    card: FsrsCardState?,
    nowMs: Long,
    accent: Color,
    softAccent: Color,
    selected: Boolean,
    isKeyWord: Boolean,
    inPalace: Boolean,
    isMastered: Boolean,
    showMasterySegments: Boolean = false,
    onRowClick: () -> Unit,
    onSpeak: () -> Unit,
    onRemembered: () -> Unit,
    onToggleKey: () -> Unit,
    onTogglePalace: () -> Unit,
) {
    EchoGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        selected = selected,
        accentColor = accent,
        onClick = onRowClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = entry.word,
                        color = EchoColors.InkPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val readingDisplay = entry.reading.ifBlank { entry.romajiOrSyllables }
                    if (readingDisplay.isNotBlank()) {
                        Text(
                            text = readingDisplay,
                            color = EchoColors.InkSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (entry.pos.isNotBlank()) {
                        EchoBadgeChip(
                            text = entry.pos,
                            color = accent,
                            backgroundColor = softAccent,
                        )
                    }
                    val (badgeText, badgeColor, badgeBg) = wordRowFsrsBadge(
                        card = card,
                        nowMs = nowMs,
                        accent = accent,
                        softAccent = softAccent,
                    )
                    EchoBadgeChip(
                        text = badgeText,
                        color = badgeColor,
                        backgroundColor = badgeBg,
                    )
                    if (showMasterySegments) {
                        val segments = computeMasterySegments(card)
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            for (segIdx in 1..6) {
                                Box(
                                    modifier = Modifier
                                        .width(10.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (segIdx <= segments) EchoColors.MintSuccess else EchoColors.GlassDivider
                                        )
                                )
                            }
                        }
                    }
                }

                Text(
                    text = entry.meaningZh,
                    color = EchoColors.InkSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EchoSecondaryPill(
                    text = "🔊",
                    accentColor = accent,
                    onClick = onSpeak,
                )
                EchoSecondaryPill(
                    text = "✓",
                    active = isMastered,
                    accentColor = EchoColors.MintSuccess,
                    onClick = onRemembered,
                )
                EchoSecondaryPill(
                    text = if (isKeyWord) "⭐" else "☆",
                    active = isKeyWord,
                    accentColor = EchoColors.GoldAccent,
                    onClick = onToggleKey,
                )
                EchoSecondaryPill(
                    text = "🏛️",
                    active = inPalace,
                    accentColor = EchoColors.IceDecay,
                    onClick = onTogglePalace,
                )
            }
        }
    }
}

private fun wordRowFsrsBadge(
    card: FsrsCardState?,
    nowMs: Long,
    accent: Color,
    softAccent: Color,
): Triple<String, Color, Color> {
    return when (card?.state) {
        null, CardState.NEW -> Triple("新词", EchoColors.InkMuted, EchoColors.GlassPillLight)
        CardState.MASTERED -> Triple("✓ 已记住", EchoColors.MintSuccess, EchoColors.MintSoftBg)
        CardState.LEARNING, CardState.RELEARNING -> Triple("学习中", accent, softAccent)
        CardState.REVIEW -> {
            if (card.dueEpochMs <= nowMs) {
                Triple("到期复习", EchoColors.IceDecay, EchoColors.IceSoftBg)
            } else {
                Triple("${card.scheduledDays.coerceAtLeast(1)}d后", EchoColors.IceDecay, EchoColors.IceSoftBg)
            }
        }
    }
}

private fun shortBookLabel(bookId: String, fullTitle: String): String {
    return when (bookId) {
        "en_cet4" -> "CET-4"
        "en_cet6" -> "CET-6"
        "en_kaoyan" -> "考研"
        else -> fullTitle
    }
}

private fun closeWordListWindow(navigator: SpatialNavigator) {
    runCatching { navigator.closeWindowContainer(EchoWindows.WORD_LIST_2D, "single") }
    runCatching { navigator.closeWindowContainer(EchoWindows.WORD_LIST_2D) }
    runCatching { navigator.closeWindowContainer() }
}
