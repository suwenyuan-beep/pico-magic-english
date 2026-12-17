package com.echoloci.spatial.ui.stage

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.fsrs.CardState
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.PalaceNoteColor
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.model.WordLearningStatus
import com.echoloci.spatial.model.WordListGroupPreview
import com.echoloci.spatial.model.WordListSection
import com.echoloci.spatial.model.computeMasterySegments
import com.echoloci.spatial.model.normalizeStudyGroupSize
import com.echoloci.spatial.model.resolveWordStatus
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoAdaptiveSurface
import com.echoloci.spatial.ui.theme.EchoBadgeChip
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoGlassCard
import com.echoloci.spatial.ui.theme.EchoGlassPanel
import com.echoloci.spatial.ui.theme.EchoIcon
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.echoloci.spatial.ui.theme.EchoSpatialIconButton
import com.echoloci.spatial.ui.theme.EchoSpatialToggleIconButton
import com.echoloci.spatial.ui.theme.EchoVectorIcon
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.ListItem
import com.pico.spatial.ui.design.ListItemDefaults
import com.pico.spatial.ui.design.ScrollIndicator
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.SearchFieldDefaults
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TitleBar
import com.pico.spatial.ui.design.TitleBarDefaults
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

private data class WordListTabSpec(
    val index: Int,
    val label: String,
    val icon: EchoIcon,
    val count: Int,
)

private data class WordListComputed(
    val tabs: List<WordListTabSpec>,
    val activeWords: List<WordEntry>,
)

/**
 * Computes the ordered word list for [state]'s active [WordListSection] and [EchoLociUiState.activeWordListSubTab].
 */
fun computeActiveWordListEntries(state: EchoLociUiState): List<WordEntry> {
    val section = state.activeWordListSection
    val maxSubTab = if (section == WordListSection.LEARNED_HISTORY) 2 else 1
    val subTab = state.activeWordListSubTab.coerceIn(0, maxSubTab)
    val bookWords = state.currentBookWords
    val cardsById = state.cardsById
    val anchoredIds = state.currentBookMemoryAnchors.map { it.wordId }.toSet()
    val wrongIds = state.wrongWordIds
    val nowMs = System.currentTimeMillis()
    val startOfTodayMs = LocalDate.now()
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

    return when (section) {
        WordListSection.MY_VOCAB -> {
            bookWords.filter { resolveWordStatus(cardsById[it.id], it.id in anchoredIds) == WordLearningStatus.VOCAB }
        }
        WordListSection.ACTIVE_BOOK -> {
            bookWords.filter { resolveWordStatus(cardsById[it.id], it.id in anchoredIds) == WordLearningStatus.UNLEARNED }
        }
        WordListSection.TODAY_STUDY -> {
            if (subTab == 0) {
                bookWords
                    .filter { (cardsById[it.id]?.lastReviewEpochMs ?: 0L) >= startOfTodayMs }
                    .sortedByDescending { cardsById[it.id]?.lastReviewEpochMs ?: 0L }
            } else {
                bookWords.filter { entry ->
                    val card = cardsById[entry.id]
                    val status = resolveWordStatus(card, entry.id in anchoredIds)
                    status != WordLearningStatus.UNLEARNED &&
                        status != WordLearningStatus.MASTERED &&
                        card != null &&
                        card.dueEpochMs <= nowMs
                }
            }
        }
        WordListSection.LEARNED_HISTORY -> {
            val allLearned = bookWords
                .filter { resolveWordStatus(cardsById[it.id], it.id in anchoredIds) != WordLearningStatus.UNLEARNED }
                .sortedByDescending { cardsById[it.id]?.lastReviewEpochMs ?: 0L }
            when (subTab) {
                1 -> allLearned.filter {
                    resolveWordStatus(cardsById[it.id], it.id in anchoredIds) != WordLearningStatus.MASTERED
                }
                2 -> allLearned.filter {
                    resolveWordStatus(cardsById[it.id], it.id in anchoredIds) == WordLearningStatus.MASTERED
                }
                else -> allLearned
            }
        }
    }
}

@Composable
private fun rememberWordListComputed(state: EchoLociUiState): WordListComputed {
    val section = state.activeWordListSection
    val maxSubTab = if (section == WordListSection.LEARNED_HISTORY) 2 else 1
    val subTab = state.activeWordListSubTab.coerceIn(0, maxSubTab)
    val bookWords = state.currentBookWords
    val cardsById = state.cardsById
    val anchoredIds = remember(state.currentBookMemoryAnchors) {
        state.currentBookMemoryAnchors.map { it.wordId }.toSet()
    }
    val wrongIds = state.wrongWordIds

    return remember(section, subTab, bookWords, cardsById, anchoredIds, wrongIds) {
        val nowMs = System.currentTimeMillis()
        val startOfTodayMs = LocalDate.now()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

        when (section) {
            WordListSection.MY_VOCAB -> {
                val vocabList = bookWords.filter { entry ->
                    resolveWordStatus(cardsById[entry.id], entry.id in anchoredIds) == WordLearningStatus.VOCAB
                }
                WordListComputed(
                    tabs = listOf(
                        WordListTabSpec(0, "已收藏", EchoIcon.VocabStar, vocabList.size),
                    ),
                    activeWords = vocabList,
                )
            }
            WordListSection.ACTIVE_BOOK -> {
                val unlearnedList = bookWords.filter { entry ->
                    resolveWordStatus(cardsById[entry.id], entry.id in anchoredIds) == WordLearningStatus.UNLEARNED
                }
                WordListComputed(
                    tabs = listOf(
                        WordListTabSpec(0, "待学习", EchoIcon.TodayPlan, unlearnedList.size),
                    ),
                    activeWords = unlearnedList,
                )
            }
            WordListSection.TODAY_STUDY -> {
                val todayList = bookWords
                    .filter { (cardsById[it.id]?.lastReviewEpochMs ?: 0L) >= startOfTodayMs }
                    .sortedByDescending { cardsById[it.id]?.lastReviewEpochMs ?: 0L }
                val dueList = bookWords.filter { entry ->
                    val card = cardsById[entry.id]
                    val status = resolveWordStatus(card, entry.id in anchoredIds)
                    status != WordLearningStatus.UNLEARNED &&
                        status != WordLearningStatus.MASTERED &&
                        card != null &&
                        card.dueEpochMs <= nowMs
                }
                WordListComputed(
                    tabs = listOf(
                        WordListTabSpec(0, "今日学", EchoIcon.TodayPlan, todayList.size),
                        WordListTabSpec(1, "待复习", EchoIcon.ReviewCycle, dueList.size),
                    ),
                    activeWords = if (subTab == 0) todayList else dueList,
                )
            }
            WordListSection.LEARNED_HISTORY -> {
                val allLearned = bookWords
                    .filter { entry ->
                        resolveWordStatus(cardsById[entry.id], entry.id in anchoredIds) != WordLearningStatus.UNLEARNED
                    }
                    .sortedByDescending { cardsById[it.id]?.lastReviewEpochMs ?: 0L }
                val unmasteredList = allLearned.filter { entry ->
                    resolveWordStatus(cardsById[entry.id], entry.id in anchoredIds) != WordLearningStatus.MASTERED
                }
                val masteredList = allLearned.filter { entry ->
                    resolveWordStatus(cardsById[entry.id], entry.id in anchoredIds) == WordLearningStatus.MASTERED
                }
                WordListComputed(
                    tabs = listOf(
                        WordListTabSpec(0, "全部", EchoIcon.HistoryCheck, allLearned.size),
                        WordListTabSpec(1, "未掌握", EchoIcon.ReviewCycle, unmasteredList.size),
                        WordListTabSpec(2, "已掌握", EchoIcon.MasteredCheck, masteredList.size),
                    ),
                    activeWords = when (subTab) {
                        1 -> unmasteredList
                        2 -> masteredList
                        else -> allLearned
                    },
                )
            }
        }
    }
}

/**
 * In-place PICO native paginated Word List main window sharing the exact center anchor of
 * Home Center. Uses PICO [TitleBar], [SearchField], top [SegmentControl] capsule switcher,
 * [ListItem], [ScrollIndicator], and a top-bar `刷词` CTA opening an on-demand vertical
 * scrollable group picker popover.
 */
@Composable
fun WordListMainPanel(
    state: EchoLociUiState,
    fillContainer: Boolean = false,
    onBackHome: () -> Unit,
    onSelectSubTab: (Int) -> Unit = {},
    onInspectWord: (String) -> Unit,
    onSpeakWord: (String) -> Unit,
    onToggleVocab: (String) -> Unit,
    onToggleMastered: (String) -> Unit,
    onBatchMarkMastered: (List<String>) -> Unit = {},
    onTogglePrioritizeVocab: () -> Unit = {},
    onOpenMemoryPalace: () -> Unit = {},
    onToggleGroupPicker: (Boolean) -> Unit = {},
    onPreviewStudyGroup: (String, List<String>) -> Unit = { _, _ -> },
    onStartGroupStudy: (List<String>, String) -> Unit = { _, _ -> },
) {
    val computed = rememberWordListComputed(state)
    val section = state.activeWordListSection
    val maxSubTab = if (section == WordListSection.LEARNED_HISTORY) 2 else 1
    val subTab = state.activeWordListSubTab.coerceIn(0, maxSubTab)
    val accent = EchoColors.PineTealAccent
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var searchQuery by remember(section, state.activeWordListSubTab) { mutableStateOf("") }
    var sortAlphaMode by remember(section, state.activeWordListSubTab, state.settings.selectedBookId) {
        mutableStateOf(false)
    }
    var selectedJumpLetter by remember(section, state.activeWordListSubTab, state.settings.selectedBookId) {
        mutableStateOf<Char?>(null)
    }

    LaunchedEffect(section, state.activeWordListSubTab, state.settings.selectedBookId) {
        listState.scrollToItem(0)
    }

    val anchoredIds = remember(state.currentBookMemoryAnchors) {
        state.currentBookMemoryAnchors.map { it.wordId }.toSet()
    }

    // Keep the initial word list pinned in-place during the current visit to ANY word list
    // section / sub-tab (待学单词 / 已学单词 / 收藏词库) so toggling ✓ (已掌握) or ☆/★ (收藏)
    // updates the badge immediately without vanishing, allowing instant one-tap undo;
    // leaving, switching tabs, or changing books refreshes the list cleanly.
    val sessionPinnedWordIds = remember(section, subTab, state.settings.selectedBookId) {
        computed.activeWords.map { it.id }
    }
    val effectiveActiveWords = remember(sessionPinnedWordIds, state.allWordsById) {
        sessionPinnedWordIds.mapNotNull { state.allWordsById[it] }
    }

    val filteredWords = remember(effectiveActiveWords, searchQuery, sortAlphaMode) {
        val q = searchQuery.trim().lowercase()
        val base = if (q.isEmpty()) {
            effectiveActiveWords
        } else {
            effectiveActiveWords.filter { entry ->
                entry.word.lowercase().contains(q) ||
                    entry.reading.lowercase().contains(q) ||
                    entry.romajiOrSyllables.lowercase().contains(q) ||
                    entry.meaningZh.lowercase().contains(q)
            }
        }
        if (sortAlphaMode) {
            base.sortedBy { it.word.trim().lowercase() }
        } else {
            base
        }
    }

    val alphaIndexMap = remember(effectiveActiveWords, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val base = if (q.isEmpty()) {
            effectiveActiveWords
        } else {
            effectiveActiveWords.filter { entry ->
                entry.word.lowercase().contains(q) ||
                    entry.reading.lowercase().contains(q) ||
                    entry.romajiOrSyllables.lowercase().contains(q) ||
                    entry.meaningZh.lowercase().contains(q)
            }
        }
        val sorted = base.sortedBy { it.word.trim().lowercase() }
        val map = HashMap<Char, Int>(26)
        sorted.forEachIndexed { idx, entry ->
            val ch = entry.word.trim().firstOrNull()?.uppercaseChar()
            if (ch != null && ch in 'A'..'Z' && ch !in map) {
                map[ch] = idx
            }
        }
        map
    }

    val groupSize = normalizeStudyGroupSize(state.settings.wordsPerSession)
    val groupPickerActive = state.wordListGroupPickerActive
    val groupChunks = remember(filteredWords, groupSize) { filteredWords.chunked(groupSize) }

    EchoAdaptiveSurface(
        fillContainer = fillContainer,
        modifier = Modifier
            .width(860.dp)
            .height(540.dp),
        cornerRadius = 32.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (fillContainer) 24.dp else 20.dp,
                    vertical = if (fillContainer) 14.dp else 12.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Compact unified single-row header: `Title + Count` | `[收藏优先背]` + `SearchField` + `刷词`
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (groupPickerActive) "${section.title} · 刷词分组" else section.title,
                        color = EchoColors.InkPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    if (!groupPickerActive) {
                        val badgeColor = if (section == WordListSection.MY_VOCAB) EchoColors.GoldAccent else accent
                        val badgeBg = if (section == WordListSection.MY_VOCAB) EchoColors.GoldSoftBg else EchoColors.PineTealSoftBg
                        EchoBadgeChip(
                            text = "${filteredWords.size} 词",
                            color = badgeColor,
                            backgroundColor = badgeBg,
                        )
                    }
                }

                if (groupPickerActive) {
                    EchoBadgeChip(
                        text = "每组 $groupSize 词",
                        color = accent,
                        backgroundColor = EchoColors.PineTealSoftBg,
                    )
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (section == WordListSection.MY_VOCAB) {
                            EchoSecondaryPill(
                                text = if (state.settings.prioritizeMyVocab) "⭐ 优先背:开" else "⭐ 优先背:关",
                                active = state.settings.prioritizeMyVocab,
                                accentColor = EchoColors.GoldAccent,
                                onClick = onTogglePrioritizeVocab,
                            )
                        }
                        SearchField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                coroutineScope.launch { listState.scrollToItem(0) }
                            },
                            onSearch = {},
                            modifier = Modifier.width(if (section == WordListSection.MY_VOCAB) 200.dp else 230.dp),
                            placeholder = {
                                Text(
                                    text = "搜索词汇 / 释义",
                                    color = Color(0xFFD0DCF2),
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                )
                            },
                            leadingContent = {
                                EchoVectorIcon(
                                    icon = EchoIcon.Search,
                                    tint = Color(0xFFD0DCF2),
                                    size = 15.dp,
                                )
                            },
                            colors = SearchFieldDefaults.searchFieldColors(
                                textColor = Color(0xFFFDF8EB),
                                backgroundColor = Color(0x99111B33),
                                focusedColor = Color(0xCC182747),
                                placeholderColor = Color(0xFFD0DCF2),
                            ),
                        )
                        EchoAccentButton(
                            text = "刷词",
                            accentColor = accent,
                            compact = true,
                            enabled = filteredWords.isNotEmpty(),
                            leadingIcon = {
                                EchoVectorIcon(
                                    icon = EchoIcon.BrushCards,
                                    tint = Color.White,
                                    size = 15.dp,
                                )
                            },
                            onClick = { onToggleGroupPicker(true) },
                        )
                    }
                }
            }

            HorizontalDivider(color = EchoColors.GlassDivider)

            if (groupPickerActive) {
                val groupListState = rememberLazyListState()
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    if (groupChunks.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "当前列表暂无可分组词汇",
                                color = EchoColors.InkSecondary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    } else {
                        LazyColumn(
                            state = groupListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (groupChunks.size > 1) {
                                val allTitle = "${section.title} · 全部"
                                val isAllSelected = state.previewedWordListGroup?.title == allTitle
                                item(key = "all_words_group") {
                                    val rowShape = RoundedCornerShape(16.dp)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(rowShape)
                                            .background(
                                                if (isAllSelected) EchoColors.PineTealSoftBg else EchoColors.GlassCardLight.copy(alpha = 0.85f)
                                            )
                                            .border(
                                                width = if (isAllSelected) 1.5.dp else 1.dp,
                                                color = if (isAllSelected) accent.copy(alpha = 0.65f) else EchoColors.GlassRimWhite,
                                                shape = rowShape,
                                            )
                                            .clickable {
                                                onPreviewStudyGroup(allTitle, filteredWords.map { it.id })
                                            }
                                            .padding(horizontal = 18.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            EchoBadgeChip(
                                                text = "全部",
                                                color = accent,
                                                backgroundColor = Color.White,
                                            )
                                            Text(
                                                text = "全部词条",
                                                color = EchoColors.InkPrimary,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        Text(
                                            text = "共 ${filteredWords.size} 词 · 点击预览",
                                            color = accent,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }

                            itemsIndexed(groupChunks) { groupIdx, chunk ->
                                val startIdx = groupIdx * groupSize + 1
                                val endIdx = startIdx + chunk.size - 1
                                val groupTitle = "${section.title} · 第 ${groupIdx + 1} 组"
                                val isSelected = state.previewedWordListGroup?.title == groupTitle
                                val rowShape = RoundedCornerShape(16.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(rowShape)
                                        .background(
                                            if (isSelected) EchoColors.PineTealSoftBg else EchoColors.GlassCardLight.copy(alpha = 0.78f)
                                        )
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) accent.copy(alpha = 0.65f) else EchoColors.GlassRimWhite,
                                            shape = rowShape,
                                        )
                                        .clickable {
                                            onPreviewStudyGroup(groupTitle, chunk.map { it.id })
                                        }
                                        .padding(horizontal = 18.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "第 ${groupIdx + 1} 组",
                                        color = if (isSelected) accent else EchoColors.InkPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "第 $startIdx – $endIdx 词（${chunk.size} 词）",
                                        color = if (isSelected) accent else EchoColors.InkSecondary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                        ScrollIndicator(
                            state = groupListState,
                            alignment = Alignment.CenterEnd,
                        )
                    }
                }
            } else {
            // A–Z alphabetical sort & quick-jump strip across all word list sections
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "alpha_default") {
                    val isDefault = !sortAlphaMode
                    val pillShape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(if (isDefault) accent.copy(alpha = 0.24f) else Color(0x40121D35))
                            .border(
                                width = if (isDefault) 1.2.dp else 0.8.dp,
                                color = if (isDefault) accent else EchoColors.GlassDivider,
                                shape = pillShape,
                            )
                            .clickable {
                                sortAlphaMode = false
                                selectedJumpLetter = null
                                coroutineScope.launch { listState.scrollToItem(0) }
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "全部",
                            color = if (isDefault) Color.White else EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (isDefault) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
                items(('A'..'Z').toList(), key = { "alpha_$it" }) { ch ->
                    val targetIdx = alphaIndexMap[ch]
                    val enabled = targetIdx != null
                    val isSelected = sortAlphaMode && selectedJumpLetter == ch
                    val chipShape = RoundedCornerShape(9.dp)
                    Box(
                        modifier = Modifier
                            .width(28.dp)
                            .height(26.dp)
                            .clip(chipShape)
                            .background(
                                when {
                                    isSelected -> accent.copy(alpha = 0.28f)
                                    enabled -> Color(0x40121D35)
                                    else -> Color(0x1E0D1426)
                                }
                            )
                            .border(
                                width = if (isSelected) 1.2.dp else 0.7.dp,
                                color = when {
                                    isSelected -> accent
                                    enabled -> EchoColors.GlassDivider
                                    else -> Color(0x1FFFFFFF)
                                },
                                shape = chipShape,
                            )
                            .then(
                                if (enabled) {
                                    Modifier.clickable {
                                        sortAlphaMode = true
                                        selectedJumpLetter = ch
                                        coroutineScope.launch {
                                            listState.scrollToItem(targetIdx!!)
                                        }
                                    }
                                } else {
                                    Modifier
                                }
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = ch.toString(),
                            color = when {
                                isSelected -> Color.White
                                enabled -> EchoColors.InkPrimary
                                else -> EchoColors.InkMuted.copy(alpha = 0.35f)
                            },
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Main content area: PICO ListItem rows + ScrollIndicator
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (filteredWords.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (searchQuery.isNotBlank()) "未找到匹配的词汇" else "当前分页暂无词汇",
                                color = EchoColors.InkSecondary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            if (searchQuery.isNotBlank()) {
                                EchoSecondaryPill(
                                    text = "清除搜索",
                                    accentColor = accent,
                                    onClick = { searchQuery = "" },
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        itemsIndexed(filteredWords, key = { _, item -> item.id }) { idx, entry ->
                            val card = state.cardsById[entry.id]
                            val status = resolveWordStatus(card, entry.id in anchoredIds)
                            val isInspected = state.inspectedListWordId == entry.id
                            val wordText = entry.word
                            val phoneticText = entry.reading
                            val meaningText = buildString {
                                if (entry.pos.isNotBlank()) {
                                    append("[")
                                    append(entry.pos.trim())
                                    append("] ")
                                }
                                append(entry.meaningZh)
                            }
                            val itemShape = RoundedCornerShape(14.dp)

                            ListItem(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(itemShape)
                                    .border(
                                        width = if (isInspected) 1.3.dp else 0.8.dp,
                                        color = if (isInspected) EchoColors.GoldAccent.copy(alpha = 0.78f) else Color(0x33E8CA82),
                                        shape = itemShape,
                                    )
                                    .clickable {
                                        onInspectWord(entry.id)
                                    },
                                shape = itemShape,
                                colors = ListItemDefaults.listItemColors(
                                    backgroundColor = if (isInspected) {
                                        Color(0x661C315E)
                                    } else {
                                        Color(0x46101B34)
                                    },
                                    leadingColor = if (isInspected) accent else EchoColors.InkMuted,
                                    headlineColor = EchoColors.InkPrimary,
                                    supportingColor = EchoColors.InkSecondary,
                                    trailingColor = EchoColors.InkSecondary,
                                ),
                                padding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                                leadingContent = {
                                    Text(
                                        text = "%02d".format(idx + 1),
                                        color = if (isInspected) accent else EchoColors.InkMuted,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.width(32.dp),
                                    )
                                },
                                headlineContent = {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = wordText,
                                            color = if (isInspected) accent else EchoColors.InkPrimary,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(0.28f),
                                        )
                                        Text(
                                            text = phoneticText,
                                            color = EchoColors.InkSecondary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(0.24f),
                                        )
                                        Text(
                                            text = meaningText,
                                            color = EchoColors.InkSecondary,
                                            fontSize = 14.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(0.48f),
                                        )
                                    }
                                },
                                trailingContent = {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (section == WordListSection.LEARNED_HISTORY) {
                                            val segs = computeMasterySegments(card)
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(end = 4.dp),
                                            ) {
                                                for (segIdx in 1..6) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(8.dp)
                                                            .height(6.dp)
                                                            .clip(RoundedCornerShape(50))
                                                            .background(
                                                                if (segIdx <= segs) EchoColors.MintSuccess else EchoColors.GlassDivider
                                                            ),
                                                    )
                                                }
                                            }
                                        }
                                        EchoSpatialIconButton(
                                            icon = EchoIcon.AudioSpeaker,
                                            size = 34.dp,
                                            iconSize = 17.dp,
                                            tint = accent,
                                            onClick = { onSpeakWord(entry.id) },
                                        )
                                        WordListUnifiedToggleChip(
                                            label = "✓",
                                            active = status == WordLearningStatus.MASTERED,
                                            activeColor = EchoColors.MintSuccess,
                                            activeBg = EchoColors.MintSoftBg,
                                            onClick = { onToggleMastered(entry.id) },
                                        )
                                        WordListUnifiedToggleChip(
                                            label = if (status == WordLearningStatus.VOCAB) "★" else "☆",
                                            active = status == WordLearningStatus.VOCAB,
                                            activeColor = Color(0xFFFACC15),
                                            activeBg = Color(0x38FACC15),
                                            onClick = { onToggleVocab(entry.id) },
                                        )
                                    }
                                },
                            )
                        }
                    }

                    ScrollIndicator(
                        state = listState,
                        alignment = Alignment.CenterEnd,
                    )
                }
            }
            }
        }
    }
}

@Composable
fun WordListGroupPreviewWing(
    state: EchoLociUiState,
    preview: WordListGroupPreview,
    fillContainer: Boolean = false,
    onSpeakWord: (WordEntry) -> Unit,
    onStartStudy: (List<String>, String) -> Unit,
    onClose: () -> Unit,
) {
    val entries = remember(preview.wordIds, state.allWordsById) {
        preview.wordIds.mapNotNull { state.allWordsById[it] }
    }
    val accent = EchoColors.PineTealAccent
    val listState = rememberLazyListState()

    EchoAdaptiveSurface(
        fillContainer = fillContainer,
        modifier = Modifier
            .width(360.dp)
            .height(660.dp),
        cornerRadius = 32.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 20.dp, vertical = if (fillContainer) 20.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = preview.title,
                        color = EchoColors.InkPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    EchoBadgeChip(
                        text = "${entries.size} 词",
                        color = accent,
                        backgroundColor = EchoColors.PineTealSoftBg,
                    )
                }
                EchoSpatialIconButton(
                    icon = EchoIcon.Close,
                    size = 34.dp,
                    iconSize = 16.dp,
                    onClick = onClose,
                )
            }

            HorizontalDivider(color = EchoColors.GlassDivider)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(entries, key = { idx, item -> "${idx}_${item.id}" }) { idx, entry ->
                        val rowShape = RoundedCornerShape(13.dp)
                        val meaning = buildString {
                            if (entry.pos.isNotBlank()) {
                                append("[${entry.pos.trim()}] ")
                            }
                            append(entry.meaningZh)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(rowShape)
                                .background(EchoColors.GlassCardLight.copy(alpha = 0.78f))
                                .border(0.75.dp, EchoColors.GlassRimWhite, rowShape)
                                .clickable { onSpeakWord(entry) }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "%02d".format(idx + 1),
                                color = EchoColors.InkMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = entry.word,
                                color = EchoColors.InkPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = meaning,
                                color = EchoColors.InkSecondary,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                ScrollIndicator(
                    state = listState,
                    alignment = Alignment.CenterEnd,
                )
            }

            EchoAccentButton(
                text = "开始刷这一组 (${entries.size} 词)",
                accentColor = accent,
                enabled = entries.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = {
                    EchoVectorIcon(
                        icon = EchoIcon.BrushCards,
                        tint = Color.White,
                        size = 16.dp,
                    )
                },
                onClick = { onStartStudy(preview.wordIds, preview.title) },
            )
        }
    }
}

/**
 * Lightweight Right Detail Wing popped smoothly to the right of the paginated Word List
 * when tapping any row (方案 2). Features per-kanji furigana, normal/slow audio, reference
 * example, related words, mutually-exclusive 4-state toggles, Memory Palace pinning, and
 * 1-tap launch into 4-Part 3D Study anchored on that word.
 */
/**
 * PICO-style top floating capsule ornament anchored above the main window for
 * `WordListSection.LEARNED_HISTORY`, keeping `全部 / 未掌握 / 已掌握` filters outside
 * the main content area to maximize vertical word list space.
 */
@Composable
fun LearnedHistoryTopCapsuleBar(
    state: EchoLociUiState,
    onSelectSubTab: (Int) -> Unit,
) {
    val computed = rememberWordListComputed(state)
    val selectedIdx = state.activeWordListSubTab.coerceIn(0, 2)
    val accent = EchoColors.PineTealAccent
    val capsuleShape = RoundedCornerShape(42.dp)

    Row(
        modifier = Modifier
            .clip(capsuleShape)
            .background(
                androidx.compose.ui.graphics.Brush.horizontalGradient(
                    colors = listOf(
                        Color(0x8C0E182E),
                        Color(0x9C111E38),
                        Color(0x8C0E182E),
                    )
                )
            )
            .border(1.1.dp, Color(0x66E6BE65), capsuleShape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        computed.tabs.forEach { spec ->
            val isSelected = selectedIdx == spec.index
            val pillShape = RoundedCornerShape(32.dp)
            Row(
                modifier = Modifier
                    .clip(pillShape)
                    .background(if (isSelected) accent.copy(alpha = 0.88f) else Color.Transparent)
                    .border(
                        width = if (isSelected) 1.dp else 0.dp,
                        color = if (isSelected) Color(0x88FFFFFF) else Color.Transparent,
                        shape = pillShape,
                    )
                    .clickable { onSelectSubTab(spec.index) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoVectorIcon(
                    icon = spec.icon,
                    tint = if (isSelected) Color.White else EchoColors.InkSecondary,
                    size = 15.dp,
                    filled = isSelected,
                )
                Text(
                    text = "${spec.label} ${spec.count}",
                    color = if (isSelected) Color.White else EchoColors.InkPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun WordListUnifiedToggleChip(
    label: String,
    active: Boolean,
    activeColor: Color,
    activeBg: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(shape)
            .background(if (active) activeBg else Color(0x38121D35))
            .border(
                width = if (active) 1.25.dp else 0.8.dp,
                color = if (active) activeColor else EchoColors.GlassDivider,
                shape = shape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) activeColor else EchoColors.InkMuted,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordListRightDetailWing(
    state: EchoLociUiState,
    overrideWordId: String? = null,
    overrideEntry: WordEntry? = null,
    palaceNoteColor: PalaceNoteColor? = null,
    showFooterActions: Boolean = true,
    showRelatedWords: Boolean = true,
    fillContainer: Boolean = false,
    onClose: () -> Unit,
    onSpeakNormal: (String) -> Unit,
    onSpeakSlow: (WordEntry) -> Unit,
    onSpeakExample: (WordEntry) -> Unit,
    onToggleVocab: (String) -> Unit,
    onToggleMastered: (String) -> Unit,
    onPinInPalace: (String) -> Unit,
    onStudyFromWord: (WordEntry) -> Unit,
) {
    val entry = overrideEntry
        ?: (overrideWordId ?: state.inspectedListWordId)?.let { state.allWordsById[it] }
        ?: return
    val card = state.cardsById[entry.id]
    val isAnchored = state.currentBookMemoryAnchors.any { it.wordId == entry.id }
    val status = resolveWordStatus(card, isAnchored)
    val accent = EchoColors.PineTealAccent

    val statusColor = when (status) {
        WordLearningStatus.MASTERED -> EchoColors.MintSuccess
        WordLearningStatus.VOCAB -> EchoColors.GoldAccent
        WordLearningStatus.LEARNED -> accent
        WordLearningStatus.UNLEARNED -> EchoColors.InkMuted
    }
    val statusBg = when (status) {
        WordLearningStatus.MASTERED -> EchoColors.MintSoftBg
        WordLearningStatus.VOCAB -> EchoColors.GoldSoftBg
        WordLearningStatus.LEARNED -> EchoColors.PineTealSoftBg
        WordLearningStatus.UNLEARNED -> EchoColors.GlassPillLight
    }

    val cardTintOverlay = when (palaceNoteColor) {
        null -> Color.Transparent
        PalaceNoteColor.PORCELAIN_GOLD -> Color(0x30F1F5F9)
        PalaceNoteColor.ICE_BLUE -> Color(0x323B8CEB)
        PalaceNoteColor.MINT_JADE -> Color(0x3214B88A)
        PalaceNoteColor.ROSE_QUARTZ -> Color(0x32D95B7A)
        PalaceNoteColor.AMBER_GOLD -> Color(0x32E29A1C)
        PalaceNoteColor.OBSIDIAN_SILVER -> Color(0x3664748B)
    }
    val cardRimOverride = when (palaceNoteColor) {
        null -> null
        PalaceNoteColor.PORCELAIN_GOLD -> Color(0xCCFFFFFF)
        PalaceNoteColor.ICE_BLUE -> Color(0xBB60A5FA)
        PalaceNoteColor.MINT_JADE -> Color(0xBB34D399)
        PalaceNoteColor.ROSE_QUARTZ -> Color(0xBBF472B6)
        PalaceNoteColor.AMBER_GOLD -> Color(0xBBFBBF24)
        PalaceNoteColor.OBSIDIAN_SILVER -> Color(0xBB94A3B8)
    }

    EchoAdaptiveSurface(
        fillContainer = fillContainer,
        modifier = Modifier
            .width(360.dp)
            .height(660.dp),
        cornerRadius = 32.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(cardTintOverlay)
                .then(
                    if (cardRimOverride != null) {
                        Modifier.border(1.4.dp, cardRimOverride, RoundedCornerShape(32.dp))
                    } else {
                        Modifier
                    }
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 22.dp, vertical = if (fillContainer) 24.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            // Top bar: 4-state badge + close
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoBadgeChip(
                    text = status.label,
                    color = statusColor,
                    backgroundColor = statusBg,
                )
                EchoSpatialIconButton(
                    icon = EchoIcon.Close,
                    size = 34.dp,
                    iconSize = 16.dp,
                    onClick = onClose,
                )
            }

            // Scrollable word head, per-kanji furigana, meaning, example, related words
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = entry.word,
                        color = EchoColors.InkPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (entry.reading.isNotBlank()) {
                        Text(
                            text = entry.reading,
                            color = accent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Text(
                    text = buildString {
                        if (entry.pos.isNotBlank()) {
                            append("[${entry.pos.trim()}] ")
                        }
                        append(entry.meaningZh)
                    },
                    color = EchoColors.InkPrimary,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )

                // Audio row: 正常 + 慢速
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EchoSecondaryPill(
                        text = "标准发音",
                        accentColor = accent,
                        leadingIcon = {
                            EchoVectorIcon(icon = EchoIcon.AudioSpeaker, tint = accent, size = 14.dp)
                        },
                        modifier = Modifier.weight(1f),
                        onClick = { onSpeakNormal(entry.id) },
                    )
                    EchoSecondaryPill(
                        text = "慢速",
                        accentColor = EchoColors.InkPrimary,
                        leadingIcon = {
                            EchoVectorIcon(icon = EchoIcon.SlowPace, tint = EchoColors.InkPrimary, size = 14.dp)
                        },
                        modifier = Modifier.weight(0.75f),
                        onClick = { onSpeakSlow(entry) },
                    )
                }

                // Reference example card
                if (entry.exampleForeign.isNotBlank()) {
                    EchoGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 14.dp,
                        onClick = { onSpeakExample(entry) },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(11.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "参考例句",
                                    color = accent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                EchoVectorIcon(icon = EchoIcon.AudioSpeaker, tint = accent, size = 13.dp)
                            }
                            Text(
                                text = entry.exampleForeign,
                                color = EchoColors.InkPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            if (entry.exampleZh.isNotBlank()) {
                                Text(
                                    text = entry.exampleZh,
                                    color = EchoColors.InkSecondary,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }
                    }
                }

                // Confusables / related chips
                if (showRelatedWords && entry.confusables.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = "关联词",
                            color = EchoColors.InkSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            entry.confusables.take(6).forEach { rel ->
                                EchoBadgeChip(
                                    text = rel,
                                    color = EchoColors.InkPrimary,
                                    backgroundColor = EchoColors.GlassPillLight,
                                )
                            }
                        }
                    }
                }
            }

            if (showFooterActions) {
                HorizontalDivider(color = EchoColors.GlassDivider)

                // Mutually-exclusive 生词本 / 已学会 + 记忆宫殿 + 3D 精学
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EchoSecondaryPill(
                            text = "生词本",
                            active = status == WordLearningStatus.VOCAB,
                            accentColor = EchoColors.GoldAccent,
                            leadingIcon = {
                                EchoVectorIcon(
                                    icon = EchoIcon.VocabStar,
                                    tint = if (status == WordLearningStatus.VOCAB) EchoColors.GoldAccent else EchoColors.InkSecondary,
                                    size = 14.dp,
                                    filled = status == WordLearningStatus.VOCAB,
                                )
                            },
                            modifier = Modifier.weight(1f),
                            onClick = { onToggleVocab(entry.id) },
                        )
                        EchoSecondaryPill(
                            text = "已掌握",
                            active = status == WordLearningStatus.MASTERED,
                            accentColor = EchoColors.MintSuccess,
                            leadingIcon = {
                                EchoVectorIcon(
                                    icon = EchoIcon.MasteredCheck,
                                    tint = if (status == WordLearningStatus.MASTERED) EchoColors.MintSuccess else EchoColors.InkSecondary,
                                    size = 14.dp,
                                    filled = status == WordLearningStatus.MASTERED,
                                )
                            },
                            modifier = Modifier.weight(1f),
                            onClick = { onToggleMastered(entry.id) },
                        )
                    }

                    EchoAccentButton(
                        text = "从该词进 3D 精学 →",
                        accentColor = accent,
                        compact = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onStudyFromWord(entry) },
                    )
                }
            }
        }
        }
    }
}
