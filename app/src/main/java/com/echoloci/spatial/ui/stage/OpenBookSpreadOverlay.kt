package com.echoloci.spatial.ui.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.SpreadPage
import com.echoloci.spatial.model.BookBookmarkTab
import com.echoloci.spatial.model.BookBrowseMode
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoBadgeChip
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoIcon
import com.echoloci.spatial.ui.theme.EchoPlanarContainerSurface
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.echoloci.spatial.ui.theme.EchoVectorIcon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Independent Planar WindowContainer (`EchoWindows.WORD_BOOK_VOLUME`) rendering the vocabulary
 * book as an iPhone Duo / Surface Duo style large foldable dual-screen device.
 */
@Composable
fun FoldableDuoBookVolume() {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val state by store.state.collectAsState()
    val duoScope = rememberCoroutineScope()
    var inspectedDuoWordId by remember(state.settings.selectedBookId) { mutableStateOf<String?>(null) }
    val rightWingRot = remember { Rotation3D(-22f, RotationAxis3D.Y, NormalizedPoint3D.Left) }

    EchoPlanarContainerSurface(modifier = Modifier.fillMaxSize()) {
        val spread = remember(
            state.settings.selectedBookId,
            state.openBookBookmarkTab,
            state.openBookSelectedGroup,
            state.openBookPageIndex,
            state.cardsById,
            state.currentBookMemoryAnchors,
            state.currentBookWords,
        ) {
            store.getCurrentSpreadWords()
        }
        val alphaGroups = remember(state.settings.selectedBookId, state.currentBookWords) {
            store.getAlphaGroupsForCurrentBook()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
        ) {
            FoldableDuoDeviceSurface(
                state = state,
                spread = spread,
                alphaGroups = alphaGroups,
                onSelectRow = { word ->
                    store.selectBookRowWord(word.id)
                    inspectedDuoWordId = word.id
                },
                onSpeakWord = { word ->
                    store.audioEngine.speakWordQuick(word)
                },
                onMarkRemembered = { word -> store.toggleMasteredStatus(word.id, "open_book") },
                onToggleKeyWord = { word -> store.toggleKeyWord(word.id) },
                onToggleMemoryPalace = { word -> store.toggleMemoryPalace(word.id) },
                onJumpBookmark = store::jumpBookBookmark,
                onTurnPage = store::turnBookPage,
                onOpen2DList = {
                    store.switchBookBrowseMode(BookBrowseMode.LIST_2D)
                    runCatching {
                        navigator.openWindowContainer(
                            EchoWindows.WORD_LIST_2D,
                            tag = EchoWindows.WORD_LIST_2D,
                        )
                    }
                },
                onStartShadowingFromPage = { wordId, unitFilter ->
                    store.startShadowingFromWord(wordId, unitFilter)
                    closeDuoBookVolume(navigator)
                },
                onCloseDuoBook = {
                    closeDuoBookVolume(navigator)
                },
            )
        }
    }

    state.toastMessage?.let { msg ->
        Augment(
            anchor = NormalizedPoint3D(0.5f, 0f, 0f),
            alignment = AugmentContentAlignment.BottomCenter,
            offset = DpOffset3D(x = 0.dp, y = (-18).dp, z = 40.dp),
            cornerRadius = 999.dp,
            enableMaterialBackground = false,
            focusable = false,
        ) {
            PicoTheme {
                EchoToastPill(message = msg)
            }
        }
    }

    val activeDetailWordId = inspectedDuoWordId
    if (activeDetailWordId != null && state.allWordsById[activeDetailWordId] != null) {
        Augment(
            anchor = NormalizedPoint3D.TopRightFront,
            alignment = AugmentContentAlignment.TopLeft,
            offset = DpOffset3D(x = 20.dp, y = 0.dp, z = 0.dp),
            rotation3D = rightWingRot,
            cornerRadius = 32.dp,
            enableMaterialBackground = false,
            focusable = true,
        ) {
            Box(modifier = Modifier.size(width = 360.dp, height = 660.dp)) {
                PicoTheme {
                    WordListRightDetailWing(
                        state = state,
                        overrideWordId = activeDetailWordId,
                        fillContainer = false,
                        onClose = { inspectedDuoWordId = null },
                        onSpeakNormal = { wordId ->
                            state.allWordsById[wordId]?.let { store.audioEngine.speakWordQuick(it) }
                        },
                        onSpeakSlow = { word ->
                            duoScope.launch {
                                store.audioEngine.stopSpeech()
                                store.audioEngine.speakForeignAndWait(word, speed = 0.72f)
                            }
                        },
                        onSpeakExample = { word ->
                            val ex = word.exampleForeign
                            if (ex.isNotBlank()) {
                                duoScope.launch {
                                    store.audioEngine.stopSpeech()
                                    store.audioEngine.speakTextAndWait(ex, Locale.US, state.settings.playbackSpeed)
                                }
                            }
                        },
                        onToggleVocab = { wordId -> store.toggleKeyWord(wordId) },
                        onToggleMastered = { wordId -> store.toggleMasteredStatus(wordId, "open_book_detail") },
                        onPinInPalace = { wordId -> store.requestToggleFavoriteOrPin(wordId) },
                        onStudyFromWord = { word ->
                            store.startShadowingFromWord(word.id, null)
                            closeDuoBookVolume(navigator)
                        },
                    )
                }
            }
        }
    }
}

/**
 * Dual-screen foldable device UI surface (left display 10 words + central titanium hinge + right
 * display 10 words) with instant zero-animation page & unit switching.
 */
@Composable
fun FoldableDuoDeviceSurface(
    state: EchoLociUiState,
    spread: SpreadPage<WordEntry>,
    alphaGroups: Map<String, List<WordEntry>>,
    onSelectRow: (WordEntry) -> Unit,
    onSpeakWord: (WordEntry) -> Unit = {},
    onMarkRemembered: (WordEntry) -> Unit,
    onToggleKeyWord: (WordEntry) -> Unit,
    onToggleMemoryPalace: (WordEntry) -> Unit,
    onJumpBookmark: (BookBookmarkTab, String?) -> Unit,
    onTurnPage: (Int) -> Unit,
    onOpen2DList: () -> Unit,
    onStartShadowingFromPage: (String, Int?) -> Unit,
    onCloseDuoBook: () -> Unit,
) {
    val bookMeta = state.currentBookMeta
    val isJapanese = false
    val accent = EchoColors.accentFor(false)
    val totalUnits = (bookMeta?.totalUnits ?: 6).coerceAtLeast(1)
    val totalPages = maxOf(1, spread.totalPages)
    val currentPageNum = spread.pageIndex + 1

    val visibleIds = remember(spread) {
        (spread.leftItems + spread.rightItems).map { it.id }.toSet()
    }
    val startWordId = remember(state.selectedBookRowWordId, visibleIds, spread) {
        val selected = state.selectedBookRowWordId
        if (selected != null && selected in visibleIds) {
            selected
        } else {
            spread.leftItems.firstOrNull()?.id ?: spread.rightItems.firstOrNull()?.id
        }
    }

    val leftCaption = when (state.openBookBookmarkTab) {
        BookBookmarkTab.UNIT -> "左页 · 第 $currentPageNum 页"
        BookBookmarkTab.ALPHA -> "左页 · ${state.openBookSelectedGroup} 组"
        BookBookmarkTab.KEY_WORDS -> "左页 · ★ 收藏词"
        BookBookmarkTab.MEMORY_PALACE -> "左页 · 🏛️ 记忆宫殿"
    }
    val rightCaption = "右页 · 第 $currentPageNum / $totalPages 页"

    val outerBezelShape = RoundedCornerShape(26.dp)

    // Outer translucent arcane glass frame
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(outerBezelShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0x5A0E172B),
                        Color(0x66091020),
                        Color(0x5A111C33),
                    )
                )
            )
            .border(width = 1.4.dp, color = Color(0x66E6BE65), shape = outerBezelShape)
            .padding(10.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 1. Top Foldable Device Status & Bookmark Navigation Bar
            DuoTopNavigationBar(
                state = state,
                bookTitle = bookMeta?.title ?: "魔法英语词本",
                currentPageNum = currentPageNum,
                totalUnits = totalUnits,
                isJapanese = isJapanese,
                accent = accent,
                alphaGroups = alphaGroups,
                onJumpBookmark = onJumpBookmark,
                onOpen2DList = onOpen2DList,
                onCloseDuoBook = onCloseDuoBook,
            )

            // 2. Dual Foldable Displays (Left Display + Central Titanium Hinge + Right Display)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left Foldable OLED/Paper Screen
                DuoSingleScreenPane(
                    words = spread.leftItems,
                    state = state,
                    screenCaption = leftCaption,
                    isLeftScreen = true,
                    accent = accent,
                    onSelectRow = onSelectRow,
                    onSpeakWord = onSpeakWord,
                    onMarkRemembered = onMarkRemembered,
                    onToggleKeyWord = onToggleKeyWord,
                    onToggleMemoryPalace = onToggleMemoryPalace,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )

                // Central iPhone Duo Brushed-Titanium Hinge Spine
                DuoCentralHingeDivider()

                // Right Foldable OLED/Paper Screen
                DuoSingleScreenPane(
                    words = spread.rightItems,
                    state = state,
                    screenCaption = rightCaption,
                    isLeftScreen = false,
                    accent = accent,
                    onSelectRow = onSelectRow,
                    onSpeakWord = onSpeakWord,
                    onMarkRemembered = onMarkRemembered,
                    onToggleKeyWord = onToggleKeyWord,
                    onToggleMemoryPalace = onToggleMemoryPalace,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            // 3. Bottom Instant Page Switch & Shadowing Launch Bar
            DuoBottomControlBar(
                state = state,
                currentPageNum = currentPageNum,
                totalPages = totalPages,
                accent = accent,
                startWordId = startWordId,
                onTurnPage = onTurnPage,
                onStartShadowingFromPage = {
                    val wordId = startWordId ?: return@DuoBottomControlBar
                    val unitFilter = if (state.openBookBookmarkTab == BookBookmarkTab.UNIT) {
                        currentPageNum
                    } else {
                        null
                    }
                    onStartShadowingFromPage(wordId, unitFilter)
                },
            )
        }
    }
}

@Composable
private fun DuoTopNavigationBar(
    state: EchoLociUiState,
    bookTitle: String,
    currentPageNum: Int,
    totalUnits: Int,
    isJapanese: Boolean,
    accent: Color,
    alphaGroups: Map<String, List<WordEntry>>,
    onJumpBookmark: (BookBookmarkTab, String?) -> Unit,
    onOpen2DList: () -> Unit,
    onCloseDuoBook: () -> Unit,
) {
    val barShape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(barShape)
            .background(Color(0x5C0E182D))
            .border(1.dp, Color(0x4DE6BE65), barShape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: Book badge + title
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoBadgeChip(
                    text = "📖 双页词书",
                    color = EchoColors.GoldAccent,
                    backgroundColor = EchoColors.GoldSoftBg,
                )
                Text(
                    text = bookTitle,
                    color = EchoColors.InkPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Center: 4 bookmark category tabs (Pages / A-Z / ⭐ 重点 / 🏛️ 宫殿)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoSecondaryPill(
                    text = "词序浏览",
                    active = state.openBookBookmarkTab == BookBookmarkTab.UNIT,
                    accentColor = accent,
                    onClick = { onJumpBookmark(BookBookmarkTab.UNIT, null) },
                )
                EchoSecondaryPill(
                    text = "A–Z 字母",
                    active = state.openBookBookmarkTab == BookBookmarkTab.ALPHA,
                    accentColor = accent,
                    onClick = { onJumpBookmark(BookBookmarkTab.ALPHA, null) },
                )
                EchoSecondaryPill(
                    text = "★ 收藏词",
                    active = state.openBookBookmarkTab == BookBookmarkTab.KEY_WORDS,
                    accentColor = EchoColors.GoldAccent,
                    onClick = { onJumpBookmark(BookBookmarkTab.KEY_WORDS, null) },
                )
                EchoSecondaryPill(
                    text = "🏛️ 记忆宫殿",
                    active = state.openBookBookmarkTab == BookBookmarkTab.MEMORY_PALACE,
                    accentColor = EchoColors.SakuraAccent,
                    onClick = { onJumpBookmark(BookBookmarkTab.MEMORY_PALACE, null) },
                )
            }

            // Right: close button only
            EchoSecondaryPill(
                text = "✕ 收起",
                accentColor = EchoColors.GoldAccent,
                onClick = onCloseDuoBook,
            )
        }

        // Sub-navigation chips for Unit 1..N or Alphabet/Gojuon groups
        if (state.openBookBookmarkTab == BookBookmarkTab.UNIT ||
            state.openBookBookmarkTab == BookBookmarkTab.ALPHA
        ) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.openBookBookmarkTab == BookBookmarkTab.UNIT) {
                    items((1..totalUnits).toList()) { unitNum ->
                        val isActive = currentPageNum == unitNum
                        BookSubChip(
                            label = "第 $unitNum 页",
                            active = isActive,
                            accentColor = accent,
                            onClick = { onJumpBookmark(BookBookmarkTab.UNIT, "Unit $unitNum") },
                        )
                    }
                } else {
                    val groupKeys = alphaGroups.keys.toList()
                    items(groupKeys) { groupKey ->
                        val isActive = state.openBookSelectedGroup == groupKey
                        val count = alphaGroups[groupKey]?.size ?: 0
                        BookSubChip(
                            label = "$groupKey ($count)",
                            active = isActive,
                            accentColor = accent,
                            onClick = { onJumpBookmark(BookBookmarkTab.ALPHA, groupKey) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DuoCentralHingeDivider() {
    Column(
        modifier = Modifier
            .width(14.dp)
            .fillMaxHeight()
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0x88E6BE65))
        )
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .weight(1f)
                .padding(vertical = 6.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x55E6BE65),
                            Color(0x22E6BE65),
                            Color(0x55E6BE65),
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0x88E6BE65))
        )
    }
}

@Composable
private fun DuoSingleScreenPane(
    words: List<WordEntry>,
    state: EchoLociUiState,
    screenCaption: String,
    isLeftScreen: Boolean,
    accent: Color,
    onSelectRow: (WordEntry) -> Unit,
    onSpeakWord: (WordEntry) -> Unit,
    onMarkRemembered: (WordEntry) -> Unit,
    onToggleKeyWord: (WordEntry) -> Unit,
    onToggleMemoryPalace: (WordEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val anchoredIds = remember(state.currentBookMemoryAnchors) {
        state.currentBookMemoryAnchors.map { it.wordId }.toSet()
    }
    val screenShape = RoundedCornerShape(
        topStart = if (isLeftScreen) 20.dp else 10.dp,
        bottomStart = if (isLeftScreen) 20.dp else 10.dp,
        topEnd = if (isLeftScreen) 10.dp else 20.dp,
        bottomEnd = if (isLeftScreen) 10.dp else 20.dp,
    )

    Box(
        modifier = modifier
            .clip(screenShape)
            .background(Color(0x4A0B1324))
            .border(1.dp, Color(0x3DE8CA82), screenShape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Clean Chinese page header caption
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = screenCaption,
                    color = EchoColors.GoldAccent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${words.size} 词",
                    color = EchoColors.InkMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            if (words.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (state.openBookBookmarkTab == BookBookmarkTab.KEY_WORDS ||
                            state.openBookBookmarkTab == BookBookmarkTab.MEMORY_PALACE
                        ) {
                            "当前分类暂无词汇"
                        } else {
                            "本屏无更多词条"
                        },
                        color = EchoColors.InkMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                words.take(10).forEach { entry ->
                    val card = state.cardsById[entry.id]
                    val isSelected = state.selectedBookRowWordId == entry.id
                    val isRemembered = card?.state == CardState.MASTERED
                    val isKey = card?.isKeyWord ?: false
                    val isPalace = (card?.inMemoryPalace == true) || entry.id in anchoredIds

                    CompactBookWordRow(
                        entry = entry,
                        selected = isSelected,
                        isRemembered = isRemembered,
                        isKeyWord = isKey,
                        inPalace = isPalace,
                        accentColor = accent,
                        onClick = { onSelectRow(entry) },
                        onSpeak = { onSpeakWord(entry) },
                        onRemembered = { onMarkRemembered(entry) },
                        onToggleKey = { onToggleKeyWord(entry) },
                        onTogglePalace = { onToggleMemoryPalace(entry) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DuoBottomControlBar(
    state: EchoLociUiState,
    currentPageNum: Int,
    totalPages: Int,
    accent: Color,
    startWordId: String?,
    onTurnPage: (Int) -> Unit,
    onStartShadowingFromPage: () -> Unit,
) {
    val barShape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(barShape)
            .background(Color(0x5C0E182D))
            .border(1.dp, Color(0x4DE6BE65), barShape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoSecondaryPill(
                text = "◀ 上一页",
                onClick = { if (currentPageNum > 1) onTurnPage(-1) },
                accentColor = if (currentPageNum > 1) EchoColors.InkPrimary else EchoColors.InkMuted,
            )

            Text(
                text = if (state.openBookBookmarkTab == BookBookmarkTab.UNIT) {
                    "Unit $currentPageNum / $totalPages · 双屏共 20 词"
                } else {
                    "${state.openBookSelectedGroup} · 第 $currentPageNum / $totalPages 页"
                },
                color = EchoColors.InkPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )

            EchoSecondaryPill(
                text = "下一页 ▶",
                onClick = { if (currentPageNum < totalPages) onTurnPage(+1) },
                accentColor = if (currentPageNum < totalPages) EchoColors.InkPrimary else EchoColors.InkMuted,
            )
        }

        EchoAccentButton(
            text = "🎧 从本页词开始跟读",
            accentColor = accent,
            compact = true,
            enabled = startWordId != null,
            onClick = onStartShadowingFromPage,
        )
    }
}

@Composable
private fun CompactBookWordRow(
    entry: WordEntry,
    selected: Boolean,
    isRemembered: Boolean,
    isKeyWord: Boolean,
    inPalace: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    onSpeak: () -> Unit,
    onRemembered: () -> Unit,
    onToggleKey: () -> Unit,
    onTogglePalace: () -> Unit,
) {
    val rowShape = RoundedCornerShape(10.dp)
    val bgColor = when {
        selected -> Color(0x66213B6E)
        isRemembered -> Color(0x3310B981)
        else -> Color(0x4D131E36)
    }
    val borderColor = when {
        selected -> EchoColors.GoldAccent
        isRemembered -> Color(0x6610B981)
        else -> Color(0x2EE8CA82)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(41.dp)
            .clip(rowShape)
            .background(bgColor)
            .border(width = if (selected) 1.3.dp else 0.75.dp, color = borderColor, shape = rowShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.width(132.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = entry.word,
                color = if (selected) accentColor else EchoColors.InkPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.reading.isNotBlank()) {
                Text(
                    text = entry.reading,
                    color = EchoColors.InkMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Text(
            text = entry.meaningZh,
            color = EchoColors.InkSecondary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val speakerShape = RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .width(26.dp)
                    .height(25.dp)
                    .clip(speakerShape)
                    .background(EchoColors.GlassPillLight)
                    .border(
                        width = 0.75.dp,
                        color = EchoColors.GlassDivider,
                        shape = speakerShape,
                    )
                    .clickable(onClick = onSpeak),
                contentAlignment = Alignment.Center,
            ) {
                EchoVectorIcon(
                    icon = EchoIcon.AudioSpeaker,
                    tint = accentColor,
                    size = 13.dp,
                )
            }
            InlineSpreadChip(
                label = "✓",
                active = isRemembered,
                activeColor = EchoColors.MintSuccess,
                activeBg = EchoColors.MintSoftBg,
                onClick = onRemembered,
            )
            InlineSpreadChip(
                label = if (isKeyWord) "★" else "☆",
                active = isKeyWord,
                activeColor = Color(0xFFFACC15),
                activeBg = Color(0x38FACC15),
                onClick = onToggleKey,
            )
        }
    }
}

@Composable
private fun InlineSpreadChip(
    label: String,
    active: Boolean,
    activeColor: Color,
    activeBg: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .width(26.dp)
            .height(25.dp)
            .clip(shape)
            .background(if (active) activeBg else EchoColors.GlassPillLight)
            .border(
                width = if (active) 1.2.dp else 0.75.dp,
                color = if (active) activeColor else EchoColors.GlassDivider,
                shape = shape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) activeColor else EchoColors.InkMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BookSubChip(
    label: String,
    active: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(percent = 50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (active) accentColor.copy(alpha = 0.16f) else EchoColors.GlassPillLight)
            .border(
                width = if (active) 1.3.dp else 0.8.dp,
                color = if (active) accentColor else EchoColors.GlassDivider,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) accentColor else EchoColors.InkPrimary,
            fontSize = 11.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

private fun closeDuoBookVolume(navigator: SpatialNavigator) {
    runCatching { navigator.closeWindowContainer(EchoWindows.WORD_BOOK_VOLUME, EchoWindows.WORD_BOOK_VOLUME) }
    runCatching { navigator.closeWindowContainer(EchoWindows.WORD_BOOK_VOLUME) }
    runCatching { navigator.closeWindowContainer() }
}
