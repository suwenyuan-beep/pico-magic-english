package com.echoloci.spatial.ui.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.MemoryAnchorRecord
import com.echoloci.spatial.model.PalaceNoteColor
import com.echoloci.spatial.model.PalaceNoteStyle
import com.echoloci.spatial.model.PalaceRoom
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.scene.MagicWordPlaque3D
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoGlassPanel
import com.echoloci.spatial.ui.theme.EchoIcon
import com.echoloci.spatial.ui.theme.EchoVectorIcon
import com.pico.spatial.ui.design.Text

private enum class GrimoireWordFilter(val label: String) {
    FAVORITES("★ 收藏词库"),
    PLACED("✦ 已召唤"),
}

private const val WORDS_PER_SPREAD = 10

/**
 * Interactive dual-page spellbook spread mounted directly onto the open 3D Magic Grimoire
 * inside Memory Palace (`AppScreen.MEMORY_PALACE`).
 * - Shows current room word capacity (`X / 100`) + progress bar right inside the book header.
 * - Supports horizontal swipe gesture AND prev/next buttons to trigger 3D page flip.
 * - Lets users continuously summon words out of the book into space, retract placed words,
 *   or mark words mastered in 1 tap.
 */
@Composable
fun PalaceGrimoirePageOverlay(
    state: EchoLociUiState,
    inspectedWordId: String? = null,
    onSummonWord: (String) -> Unit,
    onRetractWord: (String) -> Unit,
    onMarkMasteredAndRetract: (String) -> Unit,
    onInspectWord: (WordEntry) -> Unit = {},
    onSpeakWord: (WordEntry) -> Unit = onInspectWord,
    onToggleVocab: (String) -> Unit = {},
    onPageFlip: (forward: Boolean) -> Unit,
    onRecenterConsole: () -> Unit = {},
    onExitPalace: () -> Unit,
) {
    var activeFilter by remember { mutableStateOf(GrimoireWordFilter.FAVORITES) }
    var pageIndex by remember(activeFilter, state.settings.selectedBookId) { mutableIntStateOf(0) }
    var swipeAccum by remember { mutableFloatStateOf(0f) }
    // Keep toggled words visible on the current page so users can undo Mastered / Favorite immediately
    val sessionKeptWordIds = remember(activeFilter, state.settings.selectedBookId) {
        androidx.compose.runtime.mutableStateListOf<String>()
    }

    val placedWordIds = remember(state.currentBookMemoryAnchors) {
        state.currentBookMemoryAnchors.mapTo(HashSet()) { it.wordId }
    }
    val placedCount = placedWordIds.size
    val maxCapacity = PalaceRoom.HOME_MR.maxAnchorsPerBook

    val filteredWords = remember(
        state.currentBookWords,
        state.cardsById,
        placedWordIds,
        activeFilter,
        sessionKeptWordIds.size,
    ) {
        val keptSet = sessionKeptWordIds.toHashSet()
        when (activeFilter) {
            GrimoireWordFilter.FAVORITES -> state.currentBookWords.filter {
                state.cardsById[it.id]?.isKeyWord == true || it.id in placedWordIds || it.id in keptSet
            }
            GrimoireWordFilter.PLACED -> state.currentBookWords.filter {
                it.id in placedWordIds || it.id in keptSet
            }
        }.sortedWith(
            compareByDescending<WordEntry> { state.cardsById[it.id]?.isKeyWord == true || it.id in keptSet }
                .thenBy { it.id in placedWordIds }
        )
    }

    val totalPages = ((filteredWords.size + WORDS_PER_SPREAD - 1) / WORDS_PER_SPREAD).coerceAtLeast(1)
    val safePage = pageIndex.coerceIn(0, totalPages - 1)
    val pageWords = remember(filteredWords, safePage) {
        val from = safePage * WORDS_PER_SPREAD
        filteredWords.subList(from.coerceAtMost(filteredWords.size), (from + WORDS_PER_SPREAD).coerceAtMost(filteredWords.size))
    }
    val leftWords = pageWords.take(5)
    val rightWords = pageWords.drop(5).take(5)

    fun goPrevPage() {
        if (safePage > 0) {
            pageIndex = safePage - 1
            onPageFlip(false)
        }
    }

    fun goNextPage() {
        if (safePage < totalPages - 1) {
            pageIndex = safePage + 1
            onPageFlip(true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(safePage, totalPages) {
                detectHorizontalDragGestures(
                    onDragStart = { swipeAccum = 0f },
                    onHorizontalDrag = { _, dragAmount -> swipeAccum += dragAmount },
                    onDragEnd = {
                        if (swipeAccum <= -55f) {
                            goNextPage()
                        } else if (swipeAccum >= 55f) {
                            goPrevPage()
                        }
                        swipeAccum = 0f
                    },
                    onDragCancel = { swipeAccum = 0f },
                )
            }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        // Header: Title + Capacity badge | Filter tabs + Return Home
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
                    text = "✦ 星光词盘",
                    color = EchoColors.InkPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x2238BDF8))
                        .border(0.9.dp, Color(0x5538BDF8), RoundedCornerShape(50))
                        .padding(horizontal = 11.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "空间词卡 $placedCount / $maxCapacity",
                        color = Color(0xFFBAE6FD),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GrimoireWordFilter.entries.forEach { tab ->
                    val selected = tab == activeFilter
                    val pillShape = RoundedCornerShape(50)
                    Box(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(if (selected) Color(0x2EF3CE74) else EchoColors.GlassCardLight)
                            .border(
                                1.dp,
                                if (selected) EchoColors.GoldAccent.copy(alpha = 0.78f) else Color(0x33FFFFFF),
                                pillShape,
                            )
                            .clickable { activeFilter = tab }
                            .padding(horizontal = 13.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = tab.label,
                            color = if (selected) Color(0xFFFEF3C7) else EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                val exitShape = RoundedCornerShape(50)
                Box(
                    modifier = Modifier
                        .clip(exitShape)
                        .background(Color(0x381E293B))
                        .border(1.dp, Color(0x44CBD5E1), exitShape)
                        .clickable(onClick = onExitPalace)
                        .padding(horizontal = 13.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "↩ 返回主页",
                        color = Color(0xFFE2E8F0),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Sleek starlight-cyan to champagne-gold capacity bar
        val progress = (placedCount.toFloat() / maxCapacity.toFloat()).coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x24FFFFFF)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFF38BDF8), EchoColors.GoldAccent)
                        )
                    ),
            )
        }

        // 2-Column 10-Word Grid (Left 5 | Center Divider | Right 5)
        if (filteredWords.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = when (activeFilter) {
                        GrimoireWordFilter.FAVORITES -> "暂无收藏词库单词，可在词单中点击星标加入收藏"
                        GrimoireWordFilter.PLACED -> "当前空间还没有召唤词卡，点「✨ 召唤」放入空间吧"
                    },
                    color = EchoColors.InkSecondary,
                    fontSize = 14.sp,
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    leftWords.forEach { word ->
                        val cardState = state.cardsById[word.id]
                        GrimoireSpreadWordRow(
                            word = word,
                            isPlaced = word.id in placedWordIds,
                            isInspected = word.id == inspectedWordId,
                            isKeyWord = cardState?.isKeyWord == true,
                            isMastered = cardState?.state == com.echoloci.fsrs.CardState.MASTERED,
                            canSummonMore = placedCount < maxCapacity,
                            onInspect = { onInspectWord(word) },
                            onSpeak = { onSpeakWord(word) },
                            onToggleVocab = {
                                if (word.id !in sessionKeptWordIds) sessionKeptWordIds.add(word.id)
                                onToggleVocab(word.id)
                            },
                            onSummon = { onSummonWord(word.id) },
                            onRetract = {
                                if (word.id !in sessionKeptWordIds) sessionKeptWordIds.add(word.id)
                                onRetractWord(word.id)
                            },
                            onMastered = {
                                if (word.id !in sessionKeptWordIds) sessionKeptWordIds.add(word.id)
                                onMarkMasteredAndRetract(word.id)
                            },
                        )
                    }
                }

                // Subtle center divider
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(EchoColors.GlassDivider),
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rightWords.forEach { word ->
                        val cardState = state.cardsById[word.id]
                        GrimoireSpreadWordRow(
                            word = word,
                            isPlaced = word.id in placedWordIds,
                            isInspected = word.id == inspectedWordId,
                            isKeyWord = cardState?.isKeyWord == true,
                            isMastered = cardState?.state == com.echoloci.fsrs.CardState.MASTERED,
                            canSummonMore = placedCount < maxCapacity,
                            onInspect = { onInspectWord(word) },
                            onSpeak = { onSpeakWord(word) },
                            onToggleVocab = {
                                if (word.id !in sessionKeptWordIds) sessionKeptWordIds.add(word.id)
                                onToggleVocab(word.id)
                            },
                            onSummon = { onSummonWord(word.id) },
                            onRetract = {
                                if (word.id !in sessionKeptWordIds) sessionKeptWordIds.add(word.id)
                                onRetractWord(word.id)
                            },
                            onMastered = {
                                if (word.id !in sessionKeptWordIds) sessionKeptWordIds.add(word.id)
                                onMarkMasteredAndRetract(word.id)
                            },
                        )
                    }
                }
            }
        }

        // Clean bottom pagination bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val btnShape = RoundedCornerShape(50)
            Box(
                modifier = Modifier
                    .clip(btnShape)
                    .background(if (safePage > 0) EchoColors.GlassCardLight.copy(alpha = 0.85f) else EchoColors.GlassCardLight.copy(alpha = 0.35f))
                    .border(0.9.dp, EchoColors.GlassRimWhite, btnShape)
                    .clickable(enabled = safePage > 0) { goPrevPage() }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "◀ 上一页",
                    color = if (safePage > 0) EchoColors.InkPrimary else EchoColors.InkMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Text(
                text = "第 ${safePage + 1} / $totalPages 页",
                color = EchoColors.InkSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Box(
                modifier = Modifier
                    .clip(btnShape)
                    .background(if (safePage < totalPages - 1) EchoColors.GlassCardLight.copy(alpha = 0.85f) else EchoColors.GlassCardLight.copy(alpha = 0.35f))
                    .border(0.9.dp, EchoColors.GlassRimWhite, btnShape)
                    .clickable(enabled = safePage < totalPages - 1) { goNextPage() }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "下一页 ▶",
                    color = if (safePage < totalPages - 1) EchoColors.InkPrimary else EchoColors.InkMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun GrimoireSpreadWordRow(
    word: WordEntry,
    isPlaced: Boolean,
    isInspected: Boolean = false,
    isKeyWord: Boolean,
    isMastered: Boolean,
    canSummonMore: Boolean,
    onInspect: () -> Unit,
    onSpeak: () -> Unit,
    onToggleVocab: () -> Unit,
    onSummon: () -> Unit,
    onRetract: () -> Unit,
    onMastered: () -> Unit,
) {
    val conciseZh = remember(word.meaningZh) {
        MagicWordPlaque3D.formatConciseChineseMeaning(word.meaningZh, maxTotalChars = 10)
    }
    val rowShape = RoundedCornerShape(14.dp)
    val rowBg = when {
        isInspected -> Color(0x34F3CE74)
        isPlaced -> Color(0x1E38BDF8)
        else -> Color(0x4413203A)
    }
    val rowBorder = when {
        isInspected -> EchoColors.GoldAccent.copy(alpha = 0.85f)
        isPlaced -> Color(0x6638BDF8)
        else -> Color(0x26FFFFFF)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(rowShape)
            .background(rowBg)
            .border(
                width = if (isInspected || isPlaced) 1.15.dp else 0.85.dp,
                color = rowBorder,
                shape = rowShape,
            )
            .clickable(onClick = onInspect)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Subtle cyan status dot for summoned words
        if (isPlaced) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF38BDF8)),
            )
        }

        // Left: English word + IPA reading below
        Column(
            modifier = Modifier.width(if (isPlaced) 98.dp else 106.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = word.word,
                color = if (isInspected) Color(0xFFFEF3C7) else EchoColors.InkPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (word.reading.isNotBlank()) {
                Text(
                    text = word.reading,
                    color = EchoColors.InkMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Middle: Chinese meaning
        Text(
            text = conciseZh,
            color = EchoColors.InkSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        // Right: Harmonized Summon/Retract pill + 3D-book style icon chips (Speaker | ✓ | ★/☆)
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val pillShape = RoundedCornerShape(9.dp)
            if (isPlaced) {
                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(Color(0x2838BDF8))
                        .border(0.9.dp, Color(0x8838BDF8), pillShape)
                        .clickable(onClick = onRetract)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "收回",
                        color = Color(0xFFBAE6FD),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(if (canSummonMore) Color(0x2CF3CE74) else Color(0x22FFFFFF))
                        .border(
                            0.9.dp,
                            if (canSummonMore) Color(0x99F3CE74) else Color(0x2EFFFFFF),
                            pillShape,
                        )
                        .clickable(enabled = canSummonMore, onClick = onSummon)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "召唤",
                        color = if (canSummonMore) Color(0xFFFEF3C7) else EchoColors.InkMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            val chipShape = RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(chipShape)
                    .background(Color(0x381E2E4E))
                    .border(0.8.dp, Color(0x30FFFFFF), chipShape)
                    .clickable(onClick = onSpeak),
                contentAlignment = Alignment.Center,
            ) {
                EchoVectorIcon(
                    icon = EchoIcon.AudioSpeaker,
                    tint = Color(0xFFD6E4F5),
                    size = 13.dp,
                )
            }
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(chipShape)
                    .background(if (isMastered) Color(0x2E34D399) else Color(0x381E2E4E))
                    .border(
                        0.8.dp,
                        if (isMastered) Color(0x9934D399) else Color(0x30FFFFFF),
                        chipShape,
                    )
                    .clickable(onClick = onMastered),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "✓",
                    color = if (isMastered) Color(0xFF6EE7B7) else EchoColors.InkMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(chipShape)
                    .background(if (isKeyWord) Color(0x30F3CE74) else Color(0x381E2E4E))
                    .border(
                        0.8.dp,
                        if (isKeyWord) Color(0x99F3CE74) else Color(0x30FFFFFF),
                        chipShape,
                    )
                    .clickable(onClick = onToggleVocab),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isKeyWord) "★" else "☆",
                    color = if (isKeyWord) Color(0xFFFDE68A) else EchoColors.InkMuted,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * Ultra-clean 4-button compact spatial action bar anchored directly beneath a double-tapped
 * 2D spatial word card in Memory Palace:
 * `📖 详情` | `🎨 样式` | `✓ 已学会` | `↩ 收回` (+ subtle `✕` close).
 */
@Composable
fun PalaceSpatialCardActionBar(
    anchor: MemoryAnchorRecord,
    @Suppress("UNUSED_PARAMETER") onOpenPlanarDetail: () -> Unit = {},
    onSetStyle: (PalaceNoteStyle) -> Unit,
    onSetColor: (PalaceNoteColor) -> Unit,
    onMarkMasteredAndRetract: () -> Unit,
    onRetract: () -> Unit,
    showOpenGrimoireButton: Boolean = false,
    onOpenGrimoire: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onClose: () -> Unit = {},
) {
    var expanded by remember(anchor.wordId) { mutableStateOf(false) }

    // Exact same frosted glass tint + border formula as WordListRightDetailWing so the capsule matches the right panel 1:1
    val cardTintOverlay = when (anchor.noteColor) {
        PalaceNoteColor.PORCELAIN_GOLD -> Color(0x30F1F5F9)
        PalaceNoteColor.ICE_BLUE -> Color(0x323B8CEB)
        PalaceNoteColor.MINT_JADE -> Color(0x3214B88A)
        PalaceNoteColor.ROSE_QUARTZ -> Color(0x32D95B7A)
        PalaceNoteColor.AMBER_GOLD -> Color(0x32E29A1C)
        PalaceNoteColor.OBSIDIAN_SILVER -> Color(0x3664748B)
    }
    val cardRimOverride = when (anchor.noteColor) {
        PalaceNoteColor.PORCELAIN_GOLD -> Color(0xCCFFFFFF)
        PalaceNoteColor.ICE_BLUE -> Color(0xBB60A5FA)
        PalaceNoteColor.MINT_JADE -> Color(0xBB34D399)
        PalaceNoteColor.ROSE_QUARTZ -> Color(0xBBF472B6)
        PalaceNoteColor.AMBER_GOLD -> Color(0xBBFBBF24)
        PalaceNoteColor.OBSIDIAN_SILVER -> Color(0xBB94A3B8)
    }
    val iconTint = when (anchor.noteColor) {
        PalaceNoteColor.PORCELAIN_GOLD -> EchoColors.InkPrimary
        PalaceNoteColor.ICE_BLUE -> Color(0xFF0F2A4D)
        PalaceNoteColor.MINT_JADE -> Color(0xFF0D3B2E)
        PalaceNoteColor.ROSE_QUARTZ -> Color(0xFF5A1632)
        PalaceNoteColor.AMBER_GOLD -> Color(0xFF543406)
        PalaceNoteColor.OBSIDIAN_SILVER -> Color(0xFF1E293B)
    }

    if (!expanded) {
        // Generous invisible 76x54dp pinch hit-target wrapping the unchanged 30dp visual dot
        Box(
            modifier = Modifier
                .size(width = 76.dp, height = 54.dp)
                .clickable { expanded = true },
            contentAlignment = Alignment.TopCenter,
        ) {
            EchoGlassPanel(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(30.dp),
                cornerRadius = 15.dp,
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(cardTintOverlay, CircleShape)
                        .border(1.4.dp, cardRimOverride, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "•••",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        return
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Row 1: Style toggle (3D词卡 | 平面词卡) + 6 color swatches
        val pillRadius = 22.dp
        val pillShape = RoundedCornerShape(pillRadius)
        EchoGlassPanel(
            cornerRadius = pillRadius,
        ) {
            Row(
                modifier = Modifier
                    .background(cardTintOverlay, pillShape)
                    .border(1.4.dp, cardRimOverride, pillShape)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ActionBarChip(
                    text = "3D词卡",
                    bg = if (anchor.noteStyle == PalaceNoteStyle.PURE_WORD) Color(0xDDE8C468) else Color(0x661E293B),
                    border = Color(0x66E8C468),
                    fg = if (anchor.noteStyle == PalaceNoteStyle.PURE_WORD) Color(0xFF0A1120) else Color(0xFFE2E8F0),
                    onClick = { onSetStyle(PalaceNoteStyle.PURE_WORD) },
                )
                ActionBarChip(
                    text = "平面词卡",
                    bg = if (anchor.noteStyle != PalaceNoteStyle.PURE_WORD) Color(0xDDE8C468) else Color(0x661E293B),
                    border = Color(0x66E8C468),
                    fg = if (anchor.noteStyle != PalaceNoteStyle.PURE_WORD) Color(0xFF0A1120) else Color(0xFFE2E8F0),
                    onClick = { onSetStyle(PalaceNoteStyle.FLOATING_CAPSULE) },
                )
                Spacer(modifier = Modifier.width(2.dp))
                PalaceNoteColor.entries.forEach { c ->
                    val isCur = anchor.noteColor == c
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(c.swatchHex))
                            .border(
                                width = if (isCur) 2.dp else 0.8.dp,
                                color = if (isCur) Color.White else Color(0x66FFFFFF),
                                shape = CircleShape,
                            )
                            .clickable { onSetColor(c) },
                    )
                }
            }
        }

        // Row 2: Mastered | Retract | Collapse back to tiny icon
        EchoGlassPanel(
            cornerRadius = pillRadius,
        ) {
            Row(
                modifier = Modifier
                    .background(cardTintOverlay, pillShape)
                    .border(1.4.dp, cardRimOverride, pillShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ActionBarChip(
                    text = "✓ 已学会",
                    bg = Color(0xCC113B2E),
                    border = Color(0x8834D399),
                    fg = Color(0xFFA7F3D0),
                    onClick = onMarkMasteredAndRetract,
                )
                ActionBarChip(
                    text = "↩ 收回",
                    bg = Color(0xCC3B2340),
                    border = Color(0x88F472B6),
                    fg = Color(0xFFFCE7F3),
                    onClick = onRetract,
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(0x55FFFFFF))
                        .clickable { expanded = false },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "✕",
                        color = iconTint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Row 3: Shown when Starlight Word Console Planar window is closed or minimized
        if (showOpenGrimoireButton) {
            EchoGlassPanel(
                cornerRadius = pillRadius,
            ) {
                Row(
                    modifier = Modifier
                        .background(cardTintOverlay, pillShape)
                        .border(1.4.dp, cardRimOverride, pillShape)
                        .clickable(onClick = onOpenGrimoire)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "✦ 唤出星光词盘",
                        color = Color(0xFFFEF3C7),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionBarChip(
    text: String,
    bg: Color,
    border: Color,
    fg: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(0.8.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
