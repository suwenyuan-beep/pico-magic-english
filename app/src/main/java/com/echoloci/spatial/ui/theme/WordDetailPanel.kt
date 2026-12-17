package com.echoloci.spatial.ui.theme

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.FsrsCardState
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.WordDetailSource
import com.echoloci.spatial.model.WordEntry
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.Text

/**
 * Reusable rich light-glass word detail & context panel shared by `ContextSubwindow`,
 * Home Sky Danmaku inspection, Memory Palace Sticky Notes, and Object Vision labels.
 */
@Composable
fun WordDetailPanelContent(
    entry: WordEntry,
    bookTitle: String,
    card: FsrsCardState?,
    source: WordDetailSource? = null,
    roomLabel: String? = null,
    anchorLabel: String? = null,
    isStaying: Boolean = false,
    isKeyWord: Boolean = false,
    inPalace: Boolean = false,
    fillContainer: Boolean = false,
    onSpeakWord: () -> Unit,
    onSpeakExample: () -> Unit,
    onClose: () -> Unit,
    closeLabel: String = "✕ 关闭",
    bottomActions: @Composable () -> Unit,
) {
    val accent = EchoColors.accentFor(false)
    val softAccent = EchoColors.softAccentFor(false)

    EchoAdaptiveSurface(
        fillContainer = fillContainer,
        modifier = if (fillContainer) Modifier.fillMaxSize() else Modifier.width(360.dp).height(660.dp),
        cornerRadius = 32.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(18.dp),
        ) {
            WordDetailHeader(
                entry = entry,
                bookTitle = bookTitle,
                source = source,
                roomLabel = roomLabel,
                anchorLabel = anchorLabel,
                accent = accent,
                softAccent = softAccent,
                isStaying = isStaying,
                card = card,
                inPalace = inPalace,
                isKeyWord = isKeyWord,
                closeLabel = closeLabel,
                onSpeakWord = onSpeakWord,
                onClose = onClose,
            )

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = EchoColors.GlassDivider)
            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                WordPronunciationAndMeaningCard(
                    entry = entry,
                    accent = accent,
                    softAccent = softAccent,
                )

                if (entry.exampleForeign.isNotBlank() || entry.exampleZh.isNotBlank()) {
                    WordExampleSentenceCard(
                        entry = entry,
                        accent = accent,
                        onSpeakExample = onSpeakExample,
                    )
                }

                if (entry.etymology.isNotBlank()) {
                    WordInsightCard(
                        title = "词根词源拆解",
                        badgeText = "词源",
                        body = entry.etymology,
                        accent = accent,
                        softAccent = softAccent,
                    )
                }

                if (entry.memoryCue.isNotBlank()) {
                    WordInsightCard(
                        title = if (source == WordDetailSource.OBJECT_VISION) "实景识别说明" else "空间记忆联想",
                        badgeText = if (source == WordDetailSource.OBJECT_VISION) "仅识记" else "意象锚点",
                        body = entry.memoryCue,
                        accent = EchoColors.IceDecay,
                        softAccent = EchoColors.IceSoftBg,
                    )
                }

                if (entry.confusables.isNotEmpty()) {
                    WordConfusablesCard(
                        title = if (source == WordDetailSource.OBJECT_VISION) "关联考纲拓展" else "近义 / 易混词辨析",
                        confusables = entry.confusables,
                        accent = accent,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = EchoColors.GlassDivider)
            Spacer(modifier = Modifier.height(12.dp))

            bottomActions()
        }
    }
}

@Composable
private fun WordDetailHeader(
    entry: WordEntry,
    bookTitle: String,
    source: WordDetailSource?,
    roomLabel: String?,
    anchorLabel: String?,
    accent: Color,
    softAccent: Color,
    isStaying: Boolean,
    card: FsrsCardState?,
    inPalace: Boolean,
    isKeyWord: Boolean,
    closeLabel: String,
    onSpeakWord: () -> Unit,
    onClose: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = entry.word,
                        color = EchoColors.InkPrimary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.pos.isNotBlank()) {
                        EchoBadgeChip(
                            text = entry.pos,
                            color = accent,
                            backgroundColor = softAccent,
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoSecondaryPill(
                    text = "🔊 朗读",
                    accentColor = accent,
                    onClick = onSpeakWord,
                )
                EchoSecondaryPill(
                    text = closeLabel,
                    onClick = onClose,
                )
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (source != null) {
                item {
                    EchoBadgeChip(
                        text = "${source.badgeIcon} ${source.badgeLabel}",
                        color = accent,
                        backgroundColor = softAccent,
                    )
                }
            }
            if (!roomLabel.isNullOrBlank()) {
                item {
                    EchoBadgeChip(
                        text = if (!anchorLabel.isNullOrBlank()) "$roomLabel · $anchorLabel" else roomLabel,
                        color = EchoColors.GoldAccent,
                        backgroundColor = EchoColors.GoldSoftBg,
                    )
                }
            }
            if (source != WordDetailSource.OBJECT_VISION) {
                item {
                    EchoBadgeChip(
                        text = "$bookTitle · Unit ${entry.unit}",
                        color = EchoColors.InkSecondary,
                        backgroundColor = EchoColors.GlassPillLight,
                    )
                }
                if (isStaying) {
                    item {
                        EchoBadgeChip(
                            text = "📌 驻留精读中",
                            color = accent,
                            backgroundColor = softAccent,
                        )
                    }
                }
                if (inPalace || isKeyWord) {
                    item {
                        EchoBadgeChip(
                            text = if (inPalace) "★ 已固便签" else "⭐ 已收藏",
                            color = EchoColors.GoldAccent,
                            backgroundColor = EchoColors.GoldSoftBg,
                        )
                    }
                }
                item {
                    val (statusLabel, statusColor, statusBg) = fsrsBadgeStyle(card, accent, softAccent)
                    EchoBadgeChip(
                        text = statusLabel,
                        color = statusColor,
                        backgroundColor = statusBg,
                    )
                }
            }
        }
    }
}

@Composable
private fun WordPronunciationAndMeaningCard(
    entry: WordEntry,
    accent: Color,
    softAccent: Color,
) {
    EchoGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (entry.reading.isNotBlank()) {
                    Text(
                        text = entry.reading,
                        color = accent,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (entry.romajiOrSyllables.isNotBlank()) {
                    EchoBadgeChip(
                        text = entry.romajiOrSyllables,
                        color = EchoColors.InkSecondary,
                        backgroundColor = EchoColors.GlassPillLight,
                    )
                }
            }

            HorizontalDivider(color = EchoColors.GlassDivider)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "核心释义",
                    color = EchoColors.InkMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = entry.meaningZh.ifBlank { "暂无中文释义" },
                    color = EchoColors.InkPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 25.sp,
                )
            }
        }
    }
}

@Composable
private fun WordExampleSentenceCard(
    entry: WordEntry,
    accent: Color,
    onSpeakExample: () -> Unit,
) {
    EchoGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        accentColor = accent,
        onClick = onSpeakExample,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "语境例句",
                    color = EchoColors.InkMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                EchoSecondaryPill(
                    text = "🔊 朗读例句",
                    accentColor = accent,
                    onClick = onSpeakExample,
                )
            }
            if (entry.exampleForeign.isNotBlank()) {
                Text(
                    text = entry.exampleForeign,
                    color = EchoColors.InkPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 22.sp,
                )
            }
            if (entry.exampleZh.isNotBlank()) {
                Text(
                    text = entry.exampleZh,
                    color = EchoColors.InkSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            }
        }
    }
}

@Composable
private fun WordInsightCard(
    title: String,
    badgeText: String,
    body: String,
    accent: Color,
    softAccent: Color,
) {
    EchoGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accent)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = title,
                        color = EchoColors.InkPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    EchoBadgeChip(
                        text = badgeText,
                        color = accent,
                        backgroundColor = softAccent,
                    )
                }
                Text(
                    text = body,
                    color = EchoColors.InkSecondary,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                )
            }
        }
    }
}

@Composable
private fun WordConfusablesCard(
    title: String,
    confusables: List<String>,
    accent: Color,
) {
    EchoGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                color = EchoColors.InkMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(confusables) { item ->
                    EchoBadgeChip(
                        text = item,
                        color = accent,
                        backgroundColor = EchoColors.GlassPillLight,
                    )
                }
            }
        }
    }
}

private fun fsrsBadgeStyle(
    card: FsrsCardState?,
    accent: Color,
    softAccent: Color,
): Triple<String, Color, Color> {
    return when (card?.state) {
        null, CardState.NEW -> Triple("新词未学", EchoColors.InkSecondary, EchoColors.GlassPillLight)
        CardState.MASTERED -> Triple("✓ 已记住", EchoColors.MintSuccess, EchoColors.MintSoftBg)
        CardState.LEARNING, CardState.RELEARNING -> Triple("巩固学习中", accent, softAccent)
        CardState.REVIEW -> {
            val label = if (card.scheduledDays > 0) "间隔 ${card.scheduledDays} 天" else "待复习"
            Triple(label, EchoColors.IceDecay, EchoColors.IceSoftBg)
        }
    }
}
