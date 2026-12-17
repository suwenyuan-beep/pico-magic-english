package com.echoloci.spatial.ui.stage

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.FsrsCardState
import com.echoloci.spatial.R
import com.echoloci.spatial.audio.VoiceLoudnessMapper
import com.echoloci.spatial.game.VoiceDefenseEngine
import com.echoloci.spatial.model.AutoAdvanceMode
import com.echoloci.spatial.model.ClassicCheckState
import com.echoloci.spatial.model.CocoObjectMapping
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.MagicPlayKind
import com.echoloci.spatial.model.PalaceRoom
import com.echoloci.spatial.model.PalaceViewMode
import com.echoloci.spatial.model.ShadowingFontStyle
import com.echoloci.spatial.model.ShadowingPhase
import com.echoloci.spatial.model.ShadowingTextColor
import com.echoloci.spatial.model.ShadowingTextDisplayMode
import com.echoloci.spatial.model.StudyEnvironment
import com.echoloci.spatial.model.VoiceCannonLaunchMode
import com.echoloci.spatial.model.VoiceDefenseDifficulty
import com.echoloci.spatial.model.VoiceDefensePhase
import com.echoloci.spatial.model.VoiceDefenseTheme
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.model.WordGameKind
import com.echoloci.spatial.model.WordLearningStatus
import com.echoloci.spatial.model.WordPackMeta
import com.echoloci.spatial.model.firstChineseMeaning
import com.echoloci.spatial.model.normalizeReviewGroupSize
import com.echoloci.spatial.model.normalizeStudyGroupSize
import com.echoloci.spatial.model.resolveWordStatus
import com.echoloci.spatial.state.EchoLociStore
import kotlinx.coroutines.flow.StateFlow
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoAdaptiveSurface
import com.echoloci.spatial.ui.theme.EchoBadgeChip
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoGlassCard
import com.echoloci.spatial.ui.theme.EchoGlassIconBadge
import com.echoloci.spatial.ui.theme.EchoGlassPanel
import com.echoloci.spatial.ui.theme.EchoIcon
import com.echoloci.spatial.ui.theme.EchoPlanarContainerSurface
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.echoloci.spatial.ui.theme.EchoSpatialIconButton
import com.echoloci.spatial.ui.theme.EchoVectorIcon
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.LinearProgressDefaults
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.pico.spatial.ui.design.ProgressIndicatorEdgeStyle
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.SwitchDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.design.ToggleButtonDefaults
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Aggregated per-book learning & collection statistics shared across the Home and Word List panels.
 */
data class HomeBookProgressStats(
    val total: Int,
    val learned: Int,
    val mastered: Int,
    val due: Int,
    val newCount: Int,
    val todayStudiedCount: Int,
    val myVocabCount: Int,
    val wrongCount: Int,
)

/**
 * Computes [HomeBookProgressStats] for the currently active vocabulary book using mutually-exclusive
 * 4-state semantics ([WordLearningStatus]).
 */
@Composable
fun rememberHomeBookStats(state: EchoLociUiState): HomeBookProgressStats {
    val bookWords = state.currentBookWords
    val cardsById = state.cardsById
    val anchoredIds = remember(state.currentBookMemoryAnchors) {
        state.currentBookMemoryAnchors.map { it.wordId }.toSet()
    }
    val wrongWordIds = state.wrongWordIds
    return remember(bookWords, cardsById, anchoredIds, wrongWordIds) {
        val nowMs = System.currentTimeMillis()
        val startOfTodayMs = LocalDate.now()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        var learned = 0
        var mastered = 0
        var due = 0
        var fresh = 0
        var todayStudied = 0
        var myVocab = 0
        var wrong = 0
        for (entry in bookWords) {
            val card = cardsById[entry.id]
            val isAnchored = entry.id in anchoredIds
            val status = resolveWordStatus(card, isAnchored)
            when (status) {
                WordLearningStatus.UNLEARNED -> fresh++
                WordLearningStatus.LEARNED -> learned++
                WordLearningStatus.VOCAB -> {
                    learned++
                    myVocab++
                }
                WordLearningStatus.MASTERED -> {
                    learned++
                    mastered++
                }
            }
            if (status != WordLearningStatus.UNLEARNED &&
                status != WordLearningStatus.MASTERED &&
                card != null &&
                card.dueEpochMs <= nowMs
            ) {
                due++
            }
            if ((card?.lastReviewEpochMs ?: 0L) >= startOfTodayMs) {
                todayStudied++
            }
            if ((card != null && (card.lapses > 0 || card.state == CardState.RELEARNING)) ||
                entry.id in wrongWordIds
            ) {
                wrong++
            }
        }
        HomeBookProgressStats(
            total = bookWords.size,
            learned = learned,
            mastered = mastered,
            due = due,
            newCount = fresh,
            todayStudiedCount = todayStudied,
            myVocabCount = myVocab,
            wrongCount = wrong,
        )
    }
}

/**
 * Shared 280ms gentle spatial scale-and-fade entrance wrapper for Home wings and In-Place transitions.
 */
@Composable
fun SpatialWingTransitionBox(
    key: Any,
    content: @Composable () -> Unit,
) {
    var visible by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        visible = true
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(260)) + scaleIn(
            initialScale = 0.96f,
            animationSpec = tween(260),
        ),
    ) {
        content()
    }
}

/**
 * Left Home panel ("今日任务"): borderless single frosted glass container inspired by Shiri,
 * featuring 4 spacious task rows with bespoke spatial vector icons and plump rounded progress bars.
 */
@Composable
fun HomeLeftTasksPanel(
    state: EchoLociUiState,
    stats: HomeBookProgressStats,
    fillContainer: Boolean = false,
    onCheckIn: () -> Unit,
    onStartStudy: () -> Unit,
) {
    val settings = state.settings
    val todayStr = remember(settings.lastCheckInDate, settings.lastStudyDate) {
        LocalDate.now().toString()
    }

    val checkedIn = settings.isCheckedInToday(todayStr)
    val newGoal = settings.dailyGoal.coerceAtLeast(1)
    val newDone = settings.todayNewCount >= newGoal
    val reviewTarget = if (stats.due > 0) {
        maxOf(settings.dailyReviewGoal, settings.todayReviewedCount + stats.due)
    } else {
        settings.dailyReviewGoal
    }.coerceAtLeast(1)
    val reviewDone = settings.todayReviewedCount >= reviewTarget
    val studyMinutes = settings.todayStudySeconds / 60
    val durationGoal = settings.dailyDurationGoalMinutes.coerceAtLeast(1)
    val durationDone = studyMinutes >= durationGoal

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
                .padding(horizontal = 24.dp, vertical = if (fillContainer) 28.dp else 24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "今日任务",
                    color = EchoColors.InkPrimary,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                )
                EchoBadgeChip(
                    text = "连续 ${settings.streakDays} 天",
                    color = EchoColors.PineTealAccent,
                    backgroundColor = EchoColors.PineTealSoftBg,
                )
            }

            // 1. 每日签到 (Borderless task row)
            TaskCleanRow(
                icon = EchoIcon.CheckIn,
                iconAccent = EchoColors.PineTealAccent,
                title = "每日签到",
                progress = if (checkedIn) 1f else 0f,
                done = checkedIn,
                rightLabel = if (checkedIn) "" else "0 / 1",
                actionText = if (checkedIn) null else "签到",
                onClick = if (checkedIn) null else onCheckIn,
            )

            // 2. 新背单词
            TaskCleanRow(
                icon = EchoIcon.NewWords,
                iconAccent = EchoColors.TaskLeafGreen,
                title = "新背单词",
                progress = settings.todayNewCount.toFloat() / newGoal.toFloat(),
                done = newDone,
                rightLabel = "${settings.todayNewCount} / ${settings.dailyGoal}",
                actionText = null,
                onClick = onStartStudy,
            )

            // 3. 复习单词
            TaskCleanRow(
                icon = EchoIcon.ReviewCycle,
                iconAccent = EchoColors.PineTealAccent,
                title = "复习单词",
                progress = settings.todayReviewedCount.toFloat() / reviewTarget.toFloat(),
                done = reviewDone,
                rightLabel = "${settings.todayReviewedCount} / $reviewTarget",
                actionText = null,
                onClick = onStartStudy,
            )

            // 4. 学习时长
            TaskCleanRow(
                icon = EchoIcon.StudyTimer,
                iconAccent = EchoColors.GoldAccent,
                title = "学习时长",
                progress = settings.todayStudySeconds.toFloat() / (durationGoal * 60f),
                done = durationDone,
                rightLabel = "${studyMinutes}m / ${settings.dailyDurationGoalMinutes}m",
                actionText = null,
                onClick = null,
            )
        }
    }
}

@Composable
private fun TaskCleanRow(
    icon: EchoIcon,
    iconAccent: Color,
    title: String,
    progress: Float,
    done: Boolean,
    rightLabel: String,
    actionText: String?,
    onClick: (() -> Unit)?,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val rowShape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .then(
                if (onClick != null) {
                    Modifier
                        .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.02f else 1f) }
                        .clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EchoGlassIconBadge(
            icon = icon,
            accentColor = iconAccent,
            containerSize = 44.dp,
            iconSize = 22.dp,
            cornerRadius = 13.dp,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    color = EchoColors.InkPrimary,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                when {
                    done -> {
                        EchoVectorIcon(
                            icon = EchoIcon.MasteredCheck,
                            tint = EchoColors.TaskLeafGreen,
                            size = 20.dp,
                            filled = true,
                        )
                    }
                    actionText != null && onClick != null -> {
                        Text(
                            text = actionText,
                            color = EchoColors.PineTealAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    else -> {
                        Text(
                            text = rightLabel,
                            color = EchoColors.InkMuted,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { clamped },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp),
                colors = LinearProgressDefaults.linearProgressColors(
                    indicatorColor = EchoColors.TaskLeafGreen,
                    backgroundColor = EchoColors.TaskLeafTrack,
                ),
                edgeStyle = ProgressIndicatorEdgeStyle.RoundCorner,
            )
        }
    }
}

data class LeftNavRailItem(
    val icon: EchoIcon,
    val label: String,
    val selected: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Unified floating frosted-glass vertical capsule navigation rail attached cleanly to the left
 * edge of both Home and Shadowing Study windows (matching AuraDeck's floating nav capsule).
 */
@Composable
fun LeftFloatingNavRail(
    items: List<LeftNavRailItem>,
    modifier: Modifier = Modifier,
) {
    EchoGlassPanel(
        modifier = modifier.width(90.dp),
        cornerRadius = 42.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items.forEach { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.05f else 1f) }
                        .clickable(onClick = item.onClick)
                        .semantics { contentDescription = item.label }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(
                                if (item.selected) EchoColors.SkyBlueAccent
                                else EchoColors.GlassPillLight,
                            )
                            .border(
                                width = 1.dp,
                                color = if (item.selected) {
                                    Color.White.copy(alpha = 0.85f)
                                } else {
                                    EchoColors.GlassRimWhite.copy(alpha = 0.65f)
                                },
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        EchoVectorIcon(
                            icon = item.icon,
                            tint = if (item.selected) Color.White else EchoColors.InkPrimary,
                            size = 25.dp,
                            filled = item.selected,
                        )
                    }
                    Text(
                        text = item.label,
                        color = if (item.selected) EchoColors.SkyBlueAccent else EchoColors.InkSecondary,
                        fontSize = 14.sp,
                        fontWeight = if (item.selected) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * Home-mode left capsule rail: `主页`, `环境`, and `设置`.
 */
@Composable
fun HomeLeftFloatingNavRail(
    selectedTabIndex: Int,
    showBackInsteadOfHome: Boolean = false,
    onSelectHome: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onSelectEnvironment: () -> Unit = {},
    onSelectSettings: () -> Unit,
) {
    LeftFloatingNavRail(
        items = listOf(
            LeftNavRailItem(
                icon = if (showBackInsteadOfHome) EchoIcon.Back else EchoIcon.Home,
                label = if (showBackInsteadOfHome) "返回" else "主页",
                selected = !showBackInsteadOfHome && selectedTabIndex == 0,
                onClick = onSelectHome,
            ),
            LeftNavRailItem(
                icon = EchoIcon.Settings,
                label = "设置",
                selected = selectedTabIndex == 2,
                onClick = onSelectSettings,
            ),
        ),
    )
}

/**
 * Study-mode left capsule rail: `返回` (exits to Home) and `立体字` (3D typography controls).
 */
@Composable
fun StudyLeftFloatingNavRail(
    environmentPickerOpen: Boolean = false,
    textStylePickerOpen: Boolean = false,
    horizontalChalkTray: Boolean = false,
    onBackHome: () -> Unit,
    onToggleEnvironmentPicker: () -> Unit = {},
    onToggleTextStylePicker: () -> Unit = {},
) {
    val items = listOf(
        LeftNavRailItem(
            icon = EchoIcon.Back,
            label = "返回",
            selected = false,
            onClick = onBackHome,
        ),
        LeftNavRailItem(
            icon = EchoIcon.SceneRoom,
            label = "环境",
            selected = environmentPickerOpen,
            onClick = onToggleEnvironmentPicker,
        ),
        LeftNavRailItem(
            icon = EchoIcon.BrushCards,
            label = "单词显示",
            selected = textStylePickerOpen,
            onClick = onToggleTextStylePicker,
        ),
    )
    if (horizontalChalkTray) {
        EchoGlassPanel(
            cornerRadius = 999.dp,
            containerColor = EchoColors.GlassSurfaceLight,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    val pillShape = RoundedCornerShape(999.dp)
                    val bgColor = if (item.selected) EchoColors.GoldSoftBg else Color(0x33182848)
                    val borderColor = if (item.selected) EchoColors.GoldAccent else EchoColors.GlassRimWhite.copy(alpha = 0.45f)
                    Row(
                        modifier = Modifier
                            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.05f else 1f) }
                            .clip(pillShape)
                            .background(bgColor)
                            .border(1.dp, borderColor, pillShape)
                            .clickable(onClick = item.onClick)
                            .padding(horizontal = 22.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EchoVectorIcon(
                            icon = item.icon,
                            tint = if (item.selected) EchoColors.GoldAccent else Color(0xFFF8FAFC),
                            size = 20.dp,
                        )
                        Text(
                            text = item.label,
                            color = if (item.selected) EchoColors.GoldAccent else Color(0xFFF8FAFC),
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    } else {
        LeftFloatingNavRail(items = items)
    }
}

/**
 * Floating frosted-glass popover opened from the Study left capsule (`立体字`) directly below
 * `环境`, allowing instant switching of 3D font and extrusion display modes while watching the
 * 3D vocabulary word update live above.
 */
@Composable
fun Text3DStyleOverlay(
    activeFontStyle: ShadowingFontStyle,
    activeTextMode: ShadowingTextDisplayMode,
    activeTextColor: ShadowingTextColor = ShadowingTextColor.PURE_GOLD,
    onSelectFontStyle: (ShadowingFontStyle) -> Unit,
    onSelectTextMode: (ShadowingTextDisplayMode) -> Unit,
    onSelectTextColor: (ShadowingTextColor) -> Unit = {},
    onClose: () -> Unit,
) {
    val accent = EchoColors.SkyBlueAccent
    EchoGlassPanel(
        modifier = Modifier.width(640.dp),
        cornerRadius = 26.dp,
        containerColor = Color(0xEB0B1224),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "单词显示设置",
                    color = EchoColors.InkPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                EchoSecondaryPill(
                    text = "收起",
                    onClick = onClose,
                )
            }

            HorizontalDivider(color = EchoColors.GlassDivider)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "文字颜色",
                    color = EchoColors.InkSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                ShadowingTextColor.entries.chunked(4).forEach { rowColors ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowColors.forEach { colorOption ->
                            val selected = activeTextColor == colorOption
                            val isBlack = colorOption == ShadowingTextColor.PURE_BLACK
                            val swatchColor = if (colorOption.isRandom) {
                                Color(0xFFD97706)
                            } else {
                                Color(colorOption.swatchHex)
                            }
                            val borderAccent = when {
                                isBlack -> Color(0xFFDCE4F2)
                                colorOption.isRandom -> Color(0xFFD97706)
                                else -> swatchColor
                            }
                            val bgColor = if (selected) {
                                borderAccent.copy(alpha = if (isBlack) 0.24f else 0.22f)
                            } else {
                                Color(0x28FFFFFF)
                            }
                            val borderColor = if (selected) {
                                borderAccent.copy(alpha = 0.92f)
                            } else {
                                Color(0x38FFFFFF)
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(bgColor)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = borderColor,
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                    .clickable { onSelectTextColor(colorOption) }
                                    .padding(horizontal = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (colorOption.isRandom) {
                                    Text(
                                        text = "🌈",
                                        fontSize = 12.sp,
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(swatchColor)
                                            .border(
                                                width = if (isBlack) 1.4.dp else 0.8.dp,
                                                color = if (isBlack) Color(0xFFF1F5F9) else Color(0x66FFFFFF),
                                                shape = CircleShape,
                                            ),
                                    )
                                }
                                Text(
                                    text = colorOption.label,
                                    color = EchoColors.InkPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "英文字体",
                    color = EchoColors.InkSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                ShadowingFontStyle.entries.chunked(3).forEach { rowFonts ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowFonts.forEach { fontOption ->
                            EchoSecondaryPill(
                                text = fontOption.label,
                                active = activeFontStyle == fontOption,
                                accentColor = accent,
                                modifier = Modifier.weight(1f),
                                onClick = { onSelectFontStyle(fontOption) },
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "显示样式",
                    color = EchoColors.InkSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ShadowingTextDisplayMode.entries.forEach { modeOption ->
                        EchoSecondaryPill(
                            text = "${modeOption.badgeIcon} ${modeOption.shortLabel}",
                            active = activeTextMode == modeOption,
                            accentColor = accent,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectTextMode(modeOption) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Illustrated spatial environment picker displaying custom preview cards for all 5 learning
 * environments, rendered either full-bleed inside the unified `960 × 660` Home frame or as a
 * Study overlay modal.
 */
@Composable
fun EnvironmentPickerOverlay(
    activeEnvironment: StudyEnvironment,
    onSelectEnvironment: (StudyEnvironment) -> Unit,
    onClose: () -> Unit,
    fillContainer: Boolean = false,
) {
    if (fillContainer) {
        EchoPlanarContainerSurface(modifier = Modifier.fillMaxSize()) {
            EnvironmentPickerContent(
                activeEnvironment = activeEnvironment,
                onSelectEnvironment = onSelectEnvironment,
                onClose = onClose,
                fillContainer = true,
            )
        }
    } else {
        EchoGlassPanel(
            modifier = Modifier.width(640.dp),
            cornerRadius = 26.dp,
            containerColor = EchoColors.GlassSurfaceLight,
        ) {
            EnvironmentPickerContent(
                activeEnvironment = activeEnvironment,
                onSelectEnvironment = onSelectEnvironment,
                onClose = onClose,
                fillContainer = false,
            )
        }
    }
}

@Composable
private fun EnvironmentPickerContent(
    activeEnvironment: StudyEnvironment,
    onSelectEnvironment: (StudyEnvironment) -> Unit,
    onClose: () -> Unit,
    fillContainer: Boolean,
) {
    val allEnvs = StudyEnvironment.entries

    Column(
        modifier = if (fillContainer) {
            Modifier
                .fillMaxSize()
                .padding(horizontal = 26.dp, vertical = 22.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        },
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val rowModifier = if (fillContainer) {
            Modifier
                .fillMaxWidth()
                .weight(1f)
        } else {
            Modifier.fillMaxWidth()
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "选择学习环境",
                    color = EchoColors.InkPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                EchoBadgeChip(
                    text = "当前：${activeEnvironment.displayName}",
                    color = EchoColors.GoldAccent,
                    backgroundColor = EchoColors.GoldSoftBg,
                )
            }

            EchoSpatialIconButton(
                icon = EchoIcon.Close,
                onClick = onClose,
                size = 38.dp,
                iconSize = 17.dp,
            )
        }

        // 2-card side-by-side environment switcher: MR Passthrough vs Anime Classroom
        Row(
            modifier = rowModifier,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            allEnvs.forEach { env ->
                EnvironmentPreviewCard(
                    env = env,
                    selected = env == activeEnvironment,
                    onClick = { onSelectEnvironment(env) },
                    fillHeight = fillContainer,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun EnvironmentPreviewCard(
    env: StudyEnvironment,
    selected: Boolean,
    onClick: () -> Unit,
    fillHeight: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val drawableRes = when (env) {
        StudyEnvironment.MR_PASSTHROUGH -> R.drawable.env_mr_passthrough
        StudyEnvironment.ANIME_CLASSROOM -> R.drawable.env_anime_classroom
    }
    val subtitle = when (env) {
        StudyEnvironment.MR_PASSTHROUGH -> "混合现实 · 纯净透视空间"
        StudyEnvironment.ANIME_CLASSROOM -> "第一排正中 · 纯净黑板二次元教室"
    }

    EchoGlassCard(
        modifier = modifier.then(if (fillHeight) Modifier.fillMaxHeight() else Modifier.height(242.dp)),
        cornerRadius = 18.dp,
        selected = selected,
        accentColor = EchoColors.GoldAccent,
        onClick = onClick,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (fillHeight) Modifier.weight(1f) else Modifier.height(172.dp))
                    .padding(start = 7.dp, end = 7.dp, top = 7.dp)
                    .clip(RoundedCornerShape(12.dp)),
            ) {
                Image(
                    painter = painterResource(id = drawableRes),
                    contentDescription = env.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(EchoColors.GoldAccent)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "使用中",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = env.displayName,
                    color = if (selected) EchoColors.SkyBlueAccent else EchoColors.InkPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    color = EchoColors.InkSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Center Home panel unified inside the `960 × 660` primary Planar frame following Proposal A:
 * airy glacial glass base, recessed 3D book showcase with radial pedestal glow, crisp white
 * elevated Bento dashboard cards, right-aligned gradient CTA, and 3-card `今日目标 & 打卡` row.
 */
@Composable
fun HomeCenterMainPanel(
    state: EchoLociUiState,
    stats: HomeBookProgressStats,
    fillContainer: Boolean = false,
    onOpenBookSelect: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onQuickSwitchBook: (String) -> Unit,
    onCheckIn: () -> Unit,
    onStartStudy: () -> Unit,
    onStartDueReview: () -> Unit,
    onOpenTodayStudy: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenMyVocab: () -> Unit,
    onOpenStats: () -> Unit,
    isCompanionOpen: Boolean = false,
    onToggleCompanion: () -> Unit = {},
    onBookDragStart: () -> Unit = {},
    onBookDrag: (Float, Float) -> Unit = { _, _ -> },
    onBookDragEnd: () -> Unit = {},
) {
    val bookMeta = state.currentBookMeta
    val settings = state.settings

    val progressRatio = if (stats.total > 0) {
        (stats.mastered.toFloat() / stats.total.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val todayStr = remember(settings.lastCheckInDate, settings.lastStudyDate) {
        LocalDate.now().toString()
    }
    val checkedIn = settings.isCheckedInToday(todayStr)
    val newGoal = settings.dailyGoal.coerceAtLeast(1)
    val reviewTarget = if (stats.due > 0) {
        maxOf(settings.dailyReviewGoal, settings.todayReviewedCount + stats.due)
    } else {
        settings.dailyReviewGoal
    }.coerceAtLeast(1)
    val studyMinutes = settings.todayStudySeconds / 60
    val durationGoal = settings.dailyDurationGoalMinutes.coerceAtLeast(1)

    EchoAdaptiveSurface(
        fillContainer = fillContainer,
        modifier = Modifier
            .width(860.dp)
            .height(600.dp),
        cornerRadius = 32.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(
                    horizontal = if (fillContainer) 26.dp else 24.dp,
                    vertical = if (fillContainer) 24.dp else 20.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Upper Hero Area: Left Studio Niche for 3D Book + Sculpted 3D Pedestal, Right Bento Dashboard
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val alcoveShape = RoundedCornerShape(26.dp)
                Box(
                    modifier = Modifier
                        .width(320.dp)
                        .fillMaxHeight()
                        .clip(alcoveShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0x340B1326),
                                    Color(0x1813203B),
                                    Color(0x340B1326),
                                )
                            )
                        )
                        .border(
                            width = 1.dp,
                            color = Color(0x52E8CA82),
                            shape = alcoveShape,
                        )
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { onBookDragStart() },
                                onDragEnd = { onBookDragEnd() },
                                onDragCancel = { onBookDragEnd() },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    onBookDrag(dragAmount.x, dragAmount.y)
                                },
                            )
                        },
                ) {
                    val hintShape = RoundedCornerShape(999.dp)
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .clip(hintShape)
                            .background(Color(0x99101C36))
                            .border(1.dp, Color(0x88F4C84A), hintShape)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "👆 点击 3D 词书翻阅单词",
                            color = EchoColors.GoldAccent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                // Right Core Dashboard: fills alcove height evenly with zero dead vertical voids
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    // Header group: Title + `切换` pill, Mastery pill + Progress Bar
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = bookMeta?.title ?: "魔法英语词库",
                                color = EchoColors.InkPrimary,
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            val switchShape = RoundedCornerShape(50)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.04f else 1f) }
                                        .clip(switchShape)
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    Color(0x4C1B2D52),
                                                    Color(0x3A0E1930),
                                                )
                                            )
                                        )
                                        .border(width = 1.dp, color = Color(0x66E8CA82), shape = switchShape)
                                        .clickable(onClick = onOpenBookSelect)
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    EchoVectorIcon(
                                        icon = EchoIcon.SwitchBook,
                                        tint = EchoColors.GoldAccent,
                                        size = 18.dp,
                                    )
                                    Text(
                                        text = "切换",
                                        color = EchoColors.InkPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.04f else 1f) }
                                        .clip(switchShape)
                                        .background(
                                            Brush.verticalGradient(
                                                colors = if (isCompanionOpen) {
                                                    listOf(Color(0x4C2C2342), Color(0x3A171329))
                                                } else {
                                                    listOf(Color(0x52283A66), Color(0x3C121F3B))
                                                }
                                            )
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isCompanionOpen) Color(0xAA94A3B8) else Color(0x88E8CA82),
                                            shape = switchShape,
                                        )
                                        .clickable(onClick = onToggleCompanion)
                                        .padding(horizontal = 15.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (isCompanionOpen) "✦ 隐藏导师" else "✦ 召唤导师",
                                        color = if (isCompanionOpen) EchoColors.InkPrimary else EchoColors.GoldAccent,
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        // Mastery Progress badge pill + 12.dp cyan-teal bar
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(Color(0x42162442))
                                    .border(1.dp, Color(0x52E8CA82), RoundedCornerShape(11.dp))
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "已掌握 ${stats.mastered} / ${formatCount(stats.total)}",
                                    color = EchoColors.InkSecondary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progressRatio.coerceAtLeast(0.015f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(12.dp),
                                colors = LinearProgressDefaults.linearProgressColors(
                                    indicatorColor = EchoColors.GoldAccent,
                                    backgroundColor = Color(0x3894A3B8),
                                ),
                                edgeStyle = ProgressIndicatorEdgeStyle.RoundCorner,
                            )
                        }
                    }

                    // Centered Big-Numeral Elevated White Bento Metric Cards
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        HomeHeroBentoMetricCard(
                            label = "待复习",
                            value = stats.due.toString(),
                            valueColor = Color(0xFF38BDF8),
                            onClick = onStartDueReview,
                            modifier = Modifier
                                .weight(1f)
                                .height(164.dp),
                        )
                        HomeHeroBentoMetricCard(
                            label = "今日已学",
                            value = stats.todayStudiedCount.toString(),
                            valueColor = EchoColors.InkPrimary,
                            onClick = onOpenTodayStudy,
                            modifier = Modifier
                                .weight(1f)
                                .height(164.dp),
                        )
                    }

                    // Dual Action Row: Left Elevated `学习统计` Pill + Right Gradient `开始背词` CTA
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val statsBtnShape = RoundedCornerShape(32.dp)
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(64.dp)
                                .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.03f else 1f) }
                                .clip(statsBtnShape)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color(0x4A182747),
                                            Color(0x380E182E),
                                        )
                                    )
                                )
                                .border(
                                    width = 1.dp,
                                    color = Color(0x66E8CA82),
                                    shape = statsBtnShape,
                                )
                                .clickable(onClick = onOpenStats),
                            horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EchoVectorIcon(
                                icon = EchoIcon.StatsChart,
                                tint = Color(0xFF60A5FA),
                                size = 22.dp,
                            )
                            Text(
                                text = "学习统计",
                                color = EchoColors.InkPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                        val ctaShape = RoundedCornerShape(32.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(64.dp)
                                .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.03f else 1f) }
                                .clip(ctaShape)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            Color(0xD82FA4FF),
                                            Color(0xCC1677FF),
                                        )
                                    )
                                )
                                .border(
                                    width = 1.dp,
                                    color = Color(0x80FFFFFF),
                                    shape = ctaShape,
                                )
                                .clickable(onClick = onStartStudy),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "开始背词",
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Lower Section: `今日目标 & 打卡` 3-Card Bento Row
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "今日目标 & 打卡",
                    color = EchoColors.InkPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )

                val cardShape = RoundedCornerShape(22.dp)
                val darkBentoCardBrush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0x42162442),
                        Color(0x380D162B),
                    )
                )
                val cardBorderColor = Color(0x52E8CA82)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(152.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Card 1: Streak + Emerald Check-in Pill
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(cardShape)
                            .background(darkBentoCardBrush)
                            .border(1.dp, cardBorderColor, cardShape)
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFF97316)),
                                )
                                Text(
                                    text = "连续",
                                    color = EchoColors.InkSecondary,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${settings.streakDays}",
                                    color = EchoColors.InkPrimary,
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "天",
                                    color = EchoColors.InkSecondary,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            val checkShape = RoundedCornerShape(24.dp)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp)
                                    .height(48.dp)
                                    .then(
                                        if (!checkedIn) {
                                            Modifier.spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.03f else 1f) }
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clip(checkShape)
                                    .background(
                                        if (checkedIn) {
                                            Brush.horizontalGradient(
                                                colors = listOf(Color(0x2810B981), Color(0x1E059669))
                                            )
                                        } else {
                                            Brush.horizontalGradient(
                                                colors = listOf(Color(0xD810B981), Color(0xCC059669))
                                            )
                                        }
                                    )
                                    .then(
                                        if (!checkedIn) {
                                            Modifier.clickable(onClick = onCheckIn)
                                        } else {
                                            Modifier
                                        }
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (checkedIn) "✓ 已签到" else "每日签到",
                                    color = if (checkedIn) Color(0xFF34D399) else Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }

                    // Card 2: New & Review Dual Colored Progress Bars
                    Box(
                        modifier = Modifier
                            .weight(1.22f)
                            .fillMaxHeight()
                            .clip(cardShape)
                            .background(darkBentoCardBrush)
                            .border(1.dp, cardBorderColor, cardShape)
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            HomeBentoGoalProgressRow(
                                label = "新背",
                                valueText = "${settings.todayNewCount}/$newGoal",
                                progress = settings.todayNewCount.toFloat() / newGoal.toFloat(),
                                barColor = Color(0xFF38BDF8),
                                valueColor = Color(0xFF38BDF8),
                            )
                            HomeBentoGoalProgressRow(
                                label = "复习",
                                valueText = "${settings.todayReviewedCount}/$reviewTarget",
                                progress = settings.todayReviewedCount.toFloat() / reviewTarget.toFloat(),
                                barColor = Color(0xFFA78BFA),
                                valueColor = Color(0xFFA78BFA),
                            )
                        }
                    }

                    // Card 3: Warm Obsidian-Gold Focus Duration Card (opens Stats/Settings inline)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.022f else 1f) }
                            .clip(cardShape)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0x48221E3A),
                                        Color(0x3811162A),
                                    )
                                )
                            )
                            .border(1.dp, Color(0x7AE8CA82), cardShape)
                            .clickable(onClick = onOpenStats)
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "专注时长",
                                    color = EchoColors.InkSecondary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                EchoVectorIcon(
                                    icon = EchoIcon.ChevronRight,
                                    tint = EchoColors.GoldAccent,
                                    size = 18.dp,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = "${studyMinutes}m",
                                    color = EchoColors.GoldAccent,
                                    fontSize = 36.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                Text(
                                    text = "/${durationGoal}m",
                                    color = EchoColors.InkMuted,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(bottom = 3.dp),
                                    maxLines = 1,
                                )
                            }
                            LinearProgressIndicator(
                                progress = {
                                    (settings.todayStudySeconds.toFloat() / (durationGoal * 60f))
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(12.dp),
                                colors = LinearProgressDefaults.linearProgressColors(
                                    indicatorColor = Color(0xFFF59E0B),
                                    backgroundColor = Color(0x3694A3B8),
                                ),
                                edgeStyle = ProgressIndicatorEdgeStyle.RoundCorner,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeBentoGoalProgressRow(
    label: String,
    valueText: String,
    progress: Float,
    barColor: Color,
    valueColor: Color = barColor,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = EchoColors.InkSecondary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = valueText,
                color = valueColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        LinearProgressIndicator(
            progress = { clamped },
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp),
            colors = LinearProgressDefaults.linearProgressColors(
                indicatorColor = barColor,
                backgroundColor = Color(0x3694A3B8),
            ),
            edgeStyle = ProgressIndicatorEdgeStyle.RoundCorner,
        )
    }
}

@Composable
private fun HomeHeroBentoMetricCard(
    label: String,
    value: String,
    valueColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.022f else 1f) }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0x42162442),
                        Color(0x380D162B),
                    )
                )
            )
            .border(width = 1.dp, color = Color(0x52E8CA82), shape = shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                color = EchoColors.InkSecondary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = value,
                color = valueColor,
                fontSize = 56.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/**
 * Right Home Bento wing ("词库与工具"): fills the native `360 × 660 dp` `Subwindow` edge-to-edge
 * with zero double-layer rim overhang, 48dp colorful 2×2 live-count tiles, featured Quiz bar,
 * and cyan-sky `空间互动` showcase.
 */
@Composable
fun HomeRightFeaturesPanel(
    state: EchoLociUiState,
    stats: HomeBookProgressStats,
    fillContainer: Boolean = false,
    onOpenActiveWordList: () -> Unit,
    onOpenMyVocab: () -> Unit,
    onOpenMemoryPalace: () -> Unit,
    onOpenQuiz: () -> Unit,
    onOpenLearnedHistory: () -> Unit,
    onOpenVision: () -> Unit,
    onOpenVoiceCannon: () -> Unit,
    onOpenVoiceDefense: () -> Unit,
) {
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
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            // Top Row: 3 compact vocab stat cards (no subtitles)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                RightVocabStatMiniCard(
                    icon = EchoIcon.WordBook,
                    title = "待学单词",
                    metricText = formatCount((stats.total - stats.learned).coerceAtLeast(0)),
                    accentColor = Color(0xFF3B82F6),
                    onClick = onOpenActiveWordList,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                RightVocabStatMiniCard(
                    icon = EchoIcon.HistoryCheck,
                    title = "已学单词",
                    metricText = formatCount(stats.learned),
                    accentColor = Color(0xFF10B981),
                    onClick = onOpenLearnedHistory,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                RightVocabStatMiniCard(
                    icon = EchoIcon.VocabStar,
                    title = "收藏词库",
                    metricText = formatCount(stats.myVocabCount),
                    accentColor = Color(0xFFE6BE65),
                    onClick = onOpenMyVocab,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            // Middle Bar: Slim full-width Quick Quiz shortcut (no subtitle)
            RightQuizActionBar(
                onClick = onOpenQuiz,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
            )

            // Bottom Section: 2x2 Spatial MR/VR Key-Art Cover Cards (dedicated 3:4 portrait covers, no subtitles)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                RightSpatialModeCoverCard(
                    title = "词咒对决",
                    coverDrawableRes = R.drawable.home_cover_duel,
                    badgeText = state.settings.voiceDefenseOverallBestScore
                        .takeIf { it > 0 }
                        ?.let { "${formatCount(it)}分" },
                    accentColor = Color(0xFFA855F7),
                    onClick = onOpenVoiceDefense,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                RightSpatialModeCoverCard(
                    title = "词咒特工",
                    coverDrawableRes = R.drawable.home_cover_agent,
                    badgeText = state.settings.voiceAgentBestScore
                        .takeIf { it > 0 }
                        ?.let { "${formatCount(it)}分" },
                    accentColor = Color(0xFFF59E0B),
                    onClick = onOpenVoiceCannon,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                RightSpatialModeCoverCard(
                    title = "记忆宫殿",
                    coverDrawableRes = R.drawable.home_cover_palace,
                    badgeText = "${state.currentBookMemoryAnchors.size}/100",
                    accentColor = Color(0xFF60A5FA),
                    onClick = onOpenMemoryPalace,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                RightSpatialModeCoverCard(
                    title = "识物学词",
                    coverDrawableRes = R.drawable.home_cover_vision,
                    badgeText = null,
                    accentColor = Color(0xFF34D399),
                    onClick = onOpenVision,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun RightVocabStatMiniCard(
    icon: EchoIcon,
    title: String,
    metricText: String,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    val badgeShape = RoundedCornerShape(10.dp)
    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0x46172646),
            Color(0x3A0D162B),
        )
    )
    Column(
        modifier = modifier
            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.032f else 1f) }
            .clip(shape)
            .background(bgBrush)
            .border(1.dp, Color(0x52E8CA82), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(badgeShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.94f),
                            accentColor.copy(alpha = 0.60f),
                        )
                    )
                )
                .border(0.9.dp, Color(0x70FFF4D6), badgeShape),
            contentAlignment = Alignment.Center,
        ) {
            EchoVectorIcon(
                icon = icon,
                tint = Color.White,
                size = 15.dp,
            )
        }
        Text(
            text = metricText,
            color = EchoColors.InkPrimary,
            fontSize = if (metricText.length >= 5) 16.sp else 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = title,
            color = EchoColors.InkSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RightQuizActionBar(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    val badgeShape = RoundedCornerShape(11.dp)
    val accentColor = Color(0xFF38BDF8)
    Row(
        modifier = modifier
            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.024f else 1f) }
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color(0x4C162B4D),
                        Color(0x3C0E1B36),
                    )
                )
            )
            .border(1.dp, Color(0x62E8CA82), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(badgeShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.94f),
                                accentColor.copy(alpha = 0.62f),
                            )
                        )
                    )
                    .border(0.9.dp, Color(0x70FFF4D6), badgeShape),
                contentAlignment = Alignment.Center,
            ) {
                EchoVectorIcon(
                    icon = EchoIcon.QuizBolt,
                    tint = Color.White,
                    size = 18.dp,
                )
            }
            Text(
                text = "词汇测试",
                color = EchoColors.InkPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        Text(
            text = "›",
            color = EchoColors.GoldAccent,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun RightSpatialModeCoverCard(
    title: String,
    @androidx.annotation.DrawableRes coverDrawableRes: Int,
    badgeText: String?,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.03f else 1f) }
            .clip(shape)
            .border(1.15.dp, Color(0x88E8CA82), shape)
            .clickable(onClick = onClick),
    ) {
        // Full-bleed high-res key art background
        Image(
            painter = painterResource(id = coverDrawableRes),
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Smooth midnight-sapphire bottom scrim so the bold white title always pops cleanly
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x14081022),
                        0.45f to Color(0x28081022),
                        0.76f to Color(0xAA081022),
                        1.0f to Color(0xE8060C1A),
                    )
                ),
        )
        // Optional subtle frosted metric pill at top-right (only real stats: score or X/100)
        if (!badgeText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xA80A1224))
                    .border(0.9.dp, accentColor.copy(alpha = 0.72f), RoundedCornerShape(50))
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                Text(
                    text = badgeText,
                    color = Color(0xFFF8FAFC),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        // Clean bottom-left bold title (no subtitle)
        Text(
            text = title,
            color = Color(0xFFF8FAFC),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 13.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun SpatialActionMiniTile(
    icon: EchoIcon,
    title: String,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val shape = RoundedCornerShape(18.dp)
    val iconBadgeShape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.03f else 1f) }
            .clip(shape)
            .background(Color(0xB814213D))
            .border(1.dp, Color(0x52E8CA82), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(iconBadgeShape)
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            EchoVectorIcon(
                icon = icon,
                tint = iconTint,
                size = 22.dp,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = title,
            color = EchoColors.InkPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = iconTint,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Subtle floating frosted hint pill directly underneath the top 3D Mastered Crystal Checkmark Orb.
 */
@Composable
fun MasteredOrbHintPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EchoGlassPanel(
        modifier = modifier
            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.05f else 1.0f) }
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        cornerRadius = 50.dp,
        containerColor = EchoColors.GlassPillLight,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(EchoColors.MintSuccess),
            )
            Text(
                text = "注视捏合 · 已学会",
                color = EchoColors.InkSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * Compact lower frosted-glass study stack below the center floating 3D word:
 * 1. IPA phonetic + `[🔊]` button, POS pill badge + Chinese meaning (scales up `1.09x` with
 *    cyan-blue glow when [shadowingPhase] is [ShadowingPhase.PLAYING_ZH_1]/[ShadowingPhase.PLAYING_ZH_2]).
 * 2. Example sentence card + `[🔊]` button, smoothly scaling up (`1.09x`) with cyan-blue glow
 *    when [shadowingPhase] is [ShadowingPhase.PLAYING_EXAMPLE].
 */
@Composable
fun ShadowingStudyLowerCards(
    entry: WordEntry?,
    shadowingPhase: ShadowingPhase,
    brainwashRemaining: Int = 0,
    chalkboardNoBackplate: Boolean = false,
    onSpeakWordOnce: () -> Unit = {},
    onSpeakExampleOnce: () -> Unit = {},
) {
    if (entry == null) {
        Spacer(modifier = Modifier.size(1.dp))
        return
    }

    val isReadingExample = shadowingPhase == ShadowingPhase.PLAYING_EXAMPLE
    val isReadingZh = shadowingPhase == ShadowingPhase.PLAYING_ZH_1 ||
        shadowingPhase == ShadowingPhase.PLAYING_ZH_2
    val isReadingWord = shadowingPhase == ShadowingPhase.PLAYING_FOREIGN_1 ||
        shadowingPhase == ShadowingPhase.PLAYING_FOREIGN_2
    val isMeaningCardActive = isReadingZh ||
        isReadingWord ||
        shadowingPhase == ShadowingPhase.PAUSE_1 ||
        shadowingPhase == ShadowingPhase.PAUSE_2
    val meaningScale by animateFloatAsState(
        targetValue = if (isMeaningCardActive) (if (chalkboardNoBackplate) 1.045f else 1.09f) else 1.0f,
        animationSpec = tween(durationMillis = 240),
        label = "meaningCardScale",
    )
    val exampleScale by animateFloatAsState(
        targetValue = if (isReadingExample) (if (chalkboardNoBackplate) 1.045f else 1.09f) else 1.0f,
        animationSpec = tween(durationMillis = 240),
        label = "exampleCardScale",
    )

    if (chalkboardNoBackplate) {
        Column(
            modifier = Modifier
                .width(640.dp)
                .padding(horizontal = 36.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (brainwashRemaining > 0) {
                Text(
                    text = "✦ 单字洗脑 · 剩余 $brainwashRemaining 遍",
                    color = Color(0xFFFDE68A),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Chalkboard Meaning block (entire word entry clickable to speak word)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = meaningScale
                        scaleY = meaningScale
                    }
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onSpeakWordOnce)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.reading.ifBlank { entry.word },
                        color = Color(0xFFD6E4DB),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    EchoSpatialIconButton(
                        icon = EchoIcon.AudioSpeaker,
                        onClick = onSpeakWordOnce,
                        size = 38.dp,
                        iconSize = 17.dp,
                        tint = if (isReadingWord) Color(0xFF0A1120) else Color(0xFFFDE68A),
                        containerColor = if (isReadingWord) Color(0xFFFDE68A) else Color(0x33FFFFFF),
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (entry.pos.isNotBlank()) {
                        Text(
                            text = entry.pos.trim(),
                            color = Color(0xFFFDE68A),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = entry.meaningZh.ifBlank { "—" },
                        color = if (isReadingZh) Color(0xFFFDE68A) else Color(0xFFF8FAFC),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(240.dp)
                    .height(1.dp)
                    .background(Color(0x44E2E8F0)),
            )

            // Chalkboard Example block (zero backplate, comfortably inside blackboard bounds)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = exampleScale
                        scaleY = exampleScale
                    }
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onSpeakExampleOnce)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f, fill = false),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = entry.exampleForeign.ifBlank { "—" },
                        color = if (isReadingExample) Color(0xFFFDE68A) else Color(0xFFF1F5F9),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.exampleZh.isNotBlank()) {
                        Text(
                            text = entry.exampleZh,
                            color = Color(0xFFD6E4DB),
                            fontSize = 16.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                EchoSpatialIconButton(
                    icon = EchoIcon.AudioSpeaker,
                    onClick = onSpeakExampleOnce,
                    size = 34.dp,
                    iconSize = 17.dp,
                    tint = if (isReadingExample) Color(0xFF0A1120) else Color(0xFFFDE68A),
                    containerColor = if (isReadingExample) Color(0xFFFDE68A) else Color(0x33FFFFFF),
                )
            }
        }
        return
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (brainwashRemaining > 0) {
            EchoBadgeChip(
                text = "单字洗脑 · 剩余 $brainwashRemaining 遍",
                color = EchoColors.GoldAccent,
                backgroundColor = EchoColors.GoldSoftBg,
            )
        }

        // Card 1: Centered IPA + [🔊] and POS badge + Chinese meaning (entire card clickable to speak word)
        val meaningShape = RoundedCornerShape(24.dp)
        EchoGlassPanel(
            modifier = Modifier
                .width(520.dp)
                .graphicsLayer {
                    scaleX = meaningScale
                    scaleY = meaningScale
                }
                .clip(meaningShape)
                .clickable(onClick = onSpeakWordOnce)
                .then(
                    if (isMeaningCardActive) {
                        Modifier.border(
                            width = 2.dp,
                            color = EchoColors.ExampleGlowBorder,
                            shape = meaningShape,
                        )
                    } else {
                        Modifier
                    }
                ),
            cornerRadius = 24.dp,
            containerColor = if (isMeaningCardActive) Color(0xCC1B345E) else EchoColors.GlassSurfaceLight,
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onSpeakWordOnce)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        modifier = Modifier.weight(1f, fill = false),
                        text = entry.reading.ifBlank { entry.word },
                        color = EchoColors.InkSecondary,
                        fontSize = 17.5.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    EchoSpatialIconButton(
                        icon = EchoIcon.AudioSpeaker,
                        onClick = onSpeakWordOnce,
                        size = 38.dp,
                        iconSize = 17.dp,
                        tint = if (isReadingWord) Color.White else EchoColors.SkyBlueAccent,
                        containerColor = if (isReadingWord) EchoColors.SkyBlueAccent else EchoColors.GlassPillLight,
                    )
                }

                Box(
                    modifier = Modifier
                        .width(140.dp)
                        .height(0.75.dp)
                        .background(EchoColors.GlassDivider),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (entry.pos.isNotBlank()) {
                        EchoBadgeChip(
                            text = entry.pos.trim(),
                            color = EchoColors.SkyBlueAccent,
                            backgroundColor = EchoColors.SkyBlueSoftBg,
                        )
                    }
                    Text(
                        modifier = Modifier.weight(1f, fill = false),
                        text = entry.meaningZh.ifBlank { "—" },
                        color = EchoColors.InkPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Card 2: Example sentence card (auto-enlarges & glows cyan-blue during example reading)
        val exShape = RoundedCornerShape(22.dp)
        EchoGlassPanel(
            modifier = Modifier
                .width(660.dp)
                .graphicsLayer {
                    scaleX = exampleScale
                    scaleY = exampleScale
                }
                .clip(exShape)
                .clickable(onClick = onSpeakExampleOnce)
                .then(
                    if (isReadingExample) {
                        Modifier.border(
                            width = 2.dp,
                            color = EchoColors.ExampleGlowBorder,
                            shape = exShape,
                        )
                    } else {
                        Modifier
                    }
                ),
            cornerRadius = 22.dp,
            containerColor = if (isReadingExample) Color(0xCC1B345E) else EchoColors.GlassSurfaceLight,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onSpeakExampleOnce)
                    .padding(horizontal = 20.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = entry.exampleForeign.ifBlank { "—" },
                        color = EchoColors.InkPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.exampleZh.isNotBlank()) {
                        Text(
                            text = entry.exampleZh,
                            color = EchoColors.InkSecondary,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                EchoSpatialIconButton(
                    icon = EchoIcon.AudioSpeaker,
                    onClick = onSpeakExampleOnce,
                    size = 38.dp,
                    iconSize = 18.dp,
                    tint = if (isReadingExample) Color.White else EchoColors.SkyBlueAccent,
                    containerColor = if (isReadingExample) EchoColors.SkyBlueAccent else EchoColors.GlassPillLight,
                )
            }
        }
    }
}

/**
 * Floating translucent frosted-glass popover opened by tapping `朗读设置` in the bottom dock.
 */
@Composable
fun ReadingSettingsPopover(
    state: EchoLociUiState,
    onToggleChineseReading: (Boolean) -> Unit,
    onSelectWordRepeat: (Int) -> Unit,
    onToggleExampleReading: (Boolean) -> Unit,
    onSelectExampleRepeat: (Int) -> Unit,
    onToggleSlowPlayback: () -> Unit,
    onCycleAutoAdvance: () -> Unit,
    onClose: () -> Unit,
) {
    val settings = state.settings
    val accent = EchoColors.SkyBlueAccent
    val autoLabel = when (settings.autoAdvanceMode) {
        AutoAdvanceMode.IMMEDIATE_1S -> "自动 1s"
        AutoAdvanceMode.DELAY_5S -> "自动 5s"
        AutoAdvanceMode.DELAY_10S -> "自动 10s"
        AutoAdvanceMode.MANUAL -> "手动切换"
    }

    EchoGlassPanel(
        modifier = Modifier.width(420.dp),
        cornerRadius = 24.dp,
        containerColor = Color(0xE80F1B33),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "朗读设置",
                    color = EchoColors.InkPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                EchoSecondaryPill(
                    text = "收起",
                    onClick = onClose,
                )
            }

            HorizontalDivider(color = EchoColors.GlassDivider)

            // 1. 中文朗读开/关
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "中文朗读",
                    color = EchoColors.InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Switch(
                    checked = settings.enableChineseReading,
                    onCheckedChange = onToggleChineseReading,
                    colors = SwitchDefaults.switchColors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = accent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0x36182230),
                    ),
                )
            }

            // 2. 单词次数 1/2/3
            RepeatCountSegmentRow(
                label = "单词次数",
                selectedCount = settings.wordRepeatCount,
                accent = accent,
                onSelect = onSelectWordRepeat,
            )

            // 3. 例句朗读开/关
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "例句朗读",
                    color = EchoColors.InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Switch(
                    checked = settings.enableExampleReading,
                    onCheckedChange = onToggleExampleReading,
                    colors = SwitchDefaults.switchColors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = accent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0x36182230),
                    ),
                )
            }

            // 4. 例句次数 1/2/3
            RepeatCountSegmentRow(
                label = "例句次数",
                selectedCount = settings.exampleRepeatCount,
                accent = accent,
                onSelect = onSelectExampleRepeat,
            )

            HorizontalDivider(color = EchoColors.GlassDivider)

            // 5. 慢速发音 + 自动切词
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "慢速",
                        color = EchoColors.InkPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Switch(
                        checked = state.isSlowPlayback,
                        onCheckedChange = { onToggleSlowPlayback() },
                        colors = SwitchDefaults.switchColors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = accent,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color(0x36182230),
                        ),
                    )
                }
                EchoSecondaryPill(
                    text = autoLabel,
                    active = settings.autoAdvanceMode != AutoAdvanceMode.MANUAL,
                    accentColor = accent,
                    onClick = onCycleAutoAdvance,
                )
            }
        }
    }
}

@Composable
private fun RepeatCountSegmentRow(
    label: String,
    selectedCount: Int,
    accent: Color,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = EchoColors.InkPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        SegmentControl(
            modifier = Modifier.width(204.dp),
            backgroundColor = EchoColors.GlassPillLight,
        ) {
            val colors = SegmentControlDefaults.colors(
                itemBackgroundColor = Color.Transparent,
                itemContentColor = EchoColors.InkSecondary,
                selectedItemBackgroundColor = accent,
                selectedItemContentColor = Color.White,
            )
            listOf(1, 2, 3).forEach { count ->
                SegmentItem(
                    selected = selectedCount == count,
                    onClick = { onSelect(count) },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    title = {
                        Text(
                            text = "${count}次",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                )
            }
        }
    }
}

/**
 * Streamlined 5-button PICO translucent frosted-glass bottom toolbar:
 * `自动轮播` ⇄ `手动学习`, `朗读设置`, `洗脑`, `生词本`, and `学习列表` at the far right.
 * (Environment switching moved cleanly into the Left Floating Nav Rail.)
 */
@Composable
fun ShadowingBottomDock(
    state: EchoLociUiState,
    currentCard: FsrsCardState?,
    readingSettingsOpen: Boolean,
    onTogglePause: () -> Unit,
    onToggleReadingSettings: () -> Unit,
    onToggleBrainwash: () -> Unit,
    onToggleVocab: () -> Unit,
    onToggleRightList: () -> Unit,
) {
    val activeWord = state.currentShadowingWord
    val isBrainwash = state.brainwashLoopRemaining > 0
    val isAnchored = activeWord != null &&
        state.currentBookMemoryAnchors.any { it.wordId == activeWord.id }
    val status = resolveWordStatus(currentCard, isAnchored)
    val isAutoCycle = !state.isShadowingPaused

    val brainwashLabel = if (state.brainwashLoopRemaining > 0) {
        "洗脑 ${state.brainwashLoopRemaining}"
    } else {
        "洗脑"
    }

    EchoGlassPanel(
        modifier = Modifier.widthIn(min = 470.dp, max = 560.dp),
        cornerRadius = 28.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudyDockActionButton(
                icon = if (isAutoCycle) EchoIcon.LoopRepeat else EchoIcon.Pause,
                label = if (isAutoCycle) "自动轮播" else "手动学习",
                active = isAutoCycle,
                activeColor = EchoColors.SkyBlueAccent,
                onClick = onTogglePause,
            )
            StudyDockActionButton(
                icon = EchoIcon.AudioSpeaker,
                label = "朗读设置",
                active = readingSettingsOpen,
                activeColor = EchoColors.SkyBlueAccent,
                onClick = onToggleReadingSettings,
            )
            StudyDockActionButton(
                icon = EchoIcon.LoopRepeat,
                label = brainwashLabel,
                active = isBrainwash,
                activeColor = EchoColors.GoldAccent,
                onClick = onToggleBrainwash,
            )
            StudyDockActionButton(
                icon = EchoIcon.VocabStar,
                label = "生词本",
                active = status == WordLearningStatus.VOCAB,
                activeColor = EchoColors.GoldAccent,
                onClick = onToggleVocab,
            )
            StudyDockActionButton(
                icon = EchoIcon.ListDrawer,
                label = "学习列表",
                active = state.studyShowLeftList,
                activeColor = EchoColors.SkyBlueAccent,
                onClick = onToggleRightList,
            )
        }
    }
}

@Composable
private fun StudyDockActionButton(
    icon: EchoIcon,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    activeColor: Color = EchoColors.SkyBlueAccent,
) {
    val shape = RoundedCornerShape(16.dp)
    val contentTint = if (active) Color.White else EchoColors.InkPrimary
    ToggleButton(
        checked = active,
        onCheckedChange = { onClick() },
        colors = ToggleButtonDefaults.toggleButtonColors(
            checkedContainerColor = activeColor,
            checkedContentColor = Color.White,
            uncheckedContainerColor = Color.Transparent,
            uncheckedContentColor = EchoColors.InkPrimary,
        ),
        size = ToggleButtonDefaults.toggleButtonSize(minWidth = 82.dp, minHeight = 54.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
        shape = shape,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            EchoVectorIcon(
                icon = icon,
                tint = contentTint,
                size = 19.dp,
                filled = active,
            )
            Text(
                text = label,
                color = contentTint,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Right wing drawer in 3D Study (`学习列表`): clean `学习列表` header (back navigation moved to the
 * unified Left Floating Nav Rail), single thin current-session task progress bar line, and
 * single-line rows formatted as `序号 · 英文单词 · 第一条中文释义`.
 */
@Composable
fun StudyRightListPanel(
    state: EchoLociUiState,
    fillContainer: Boolean = false,
    onSelectIndex: (Int) -> Unit,
) {
    val queueEntries = remember(state.sessionQueueIds, state.allWordsById) {
        state.sessionQueueIds.mapNotNull { state.allWordsById[it] }
    }
    val progress = if (queueEntries.isNotEmpty()) {
        (state.sessionCursor + 1).toFloat() / queueEntries.size.toFloat()
    } else {
        0f
    }
    val listState = rememberLazyListState()

    LaunchedEffect(state.sessionCursor) {
        if (queueEntries.isNotEmpty()) {
            val target = state.sessionCursor.coerceIn(0, queueEntries.lastIndex)
            listState.animateScrollToItem((target - 2).coerceAtLeast(0))
        }
    }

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
                .padding(horizontal = 22.dp, vertical = if (fillContainer) 24.dp else 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "学习列表",
                color = EchoColors.InkPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
            )

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp),
                colors = LinearProgressDefaults.linearProgressColors(
                    indicatorColor = EchoColors.SkyBlueAccent,
                    backgroundColor = EchoColors.TaskLeafTrack,
                ),
                edgeStyle = ProgressIndicatorEdgeStyle.RoundCorner,
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(queueEntries, key = { idx, item -> "${idx}_${item.id}" }) { idx, entry ->
                    val isCurrent = idx == state.sessionCursor
                    val shortZh = firstChineseMeaning(entry.meaningZh)
                    val rowShape = RoundedCornerShape(12.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(if (isCurrent) EchoColors.SkyBlueAccent else Color.Transparent)
                            .clickable { onSelectIndex(idx) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "%02d".format(idx + 1),
                            color = if (isCurrent) Color.White.copy(alpha = 0.85f) else EchoColors.InkMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.width(26.dp),
                        )
                        Text(
                            text = entry.word,
                            color = if (isCurrent) Color.White else EchoColors.InkPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(0.54f),
                        )
                        Text(
                            text = shortZh,
                            color = if (isCurrent) Color.White.copy(alpha = 0.94f) else EchoColors.InkSecondary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.46f),
                        )
                    }
                }
            }
        }
    }
}

private fun formatCount(n: Int): String = NumberFormat.getIntegerInstance(Locale.US).format(n)

/**
 * Interactive Sticky-Note spatial pinning bar displayed immediately when a user collects a word
 * from any screen, supporting both multi-room destination selection and direct 3D drag pinning.
 */
@Composable
fun StickyNotePinningOverlay(
    state: EchoLociUiState,
    onSelectPinRoom: (PalaceRoom) -> Unit,
    onSnapPreset: (Int) -> Unit,
    onConfirmAtPreview: () -> Unit,
    onConfirmDirectInSpace: () -> Unit,
    onCancel: () -> Unit,
) {
    val word = state.pendingPinWordId?.let { state.allWordsById[it] } ?: return
    val accent = EchoColors.accentFor(false)
    val selectedRoom = state.pendingPinRoom
    val roomCount = state.anchorsForCurrentBookInRoom(selectedRoom).size
    val presetNames = listOf("书桌", "书架旁", "窗边位", "墙画框", "边几角")

    EchoGlassPanel(
        modifier = Modifier.widthIn(min = 840.dp, max = 980.dp),
        cornerRadius = 24.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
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
                    EchoBadgeChip(
                        text = "📌 固定至${selectedRoom.displayName} · $roomCount/${selectedRoom.maxAnchorsPerBook}",
                        color = accent,
                        backgroundColor = EchoColors.softAccentFor(false),
                    )
                    Text(
                        text = word.word,
                        color = EchoColors.InkPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    if (word.reading.isNotBlank()) {
                        Text(
                            text = word.reading,
                            color = accent,
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = word.meaningZh,
                        color = EchoColors.InkSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                EchoSecondaryPill(
                    text = "✕ 取消",
                    onClick = onCancel,
                )
            }

            // Room selector separating cluttered MR home from spacious themed virtual rooms
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(PalaceRoom.entries) { room ->
                    val count = state.anchorsForCurrentBookInRoom(room).size
                    EchoSecondaryPill(
                        text = "${room.badgeIcon} ${room.displayName} ($count/${room.maxAnchorsPerBook})",
                        onClick = { onSelectPinRoom(room) },
                        accentColor = if (room.isVirtualRoom) EchoColors.IceDecay else EchoColors.GoldAccent,
                        active = selectedRoom == room,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    presetNames.forEachIndexed { idx, label ->
                        EchoSecondaryPill(
                            text = label,
                            onClick = { onSnapPreset(idx) },
                            accentColor = EchoColors.IceDecay,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EchoSecondaryPill(
                        text = "✨ 直接固定在空间",
                        onClick = onConfirmDirectInSpace,
                        accentColor = EchoColors.GoldAccent,
                        active = true,
                    )
                    EchoAccentButton(
                        text = "📌 固定在此处",
                        accentColor = accent,
                        compact = true,
                        onClick = onConfirmAtPreview,
                    )
                }
            }
        }
    }
}

/**
 * Unified tilted head-following bottom spatial dock shell shared across all 4 spatial games
 * and Memory Palace immersive modes.
 */
@Composable
private fun SpatialFollowDockShell(
    content: @Composable ColumnScope.() -> Unit,
) {
    EchoGlassPanel(
        modifier = Modifier.width(620.dp),
        cornerRadius = 20.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            content = content,
        )
    }
}

/**
 * Unified 2nd-level preparation & tutorial hub card shared across all 4 MR/AR immersive modes
 * (1V1 Word Duel, Word Spell Agent, Memory Palace, Object Vision).
 * Displays a 16:9 promo/tutorial illustration, concise gameplay instructions, and a bottom-right
 * primary CTA button that transitions into Full-Space Immersive mode.
 */
@Composable
fun ModeIntroHubCard(
    title: String,
    subtitle: String,
    badgeText: String,
    @androidx.annotation.DrawableRes promoDrawableRes: Int,
    tips: List<String>,
    footerChipText: String,
    ctaText: String,
    fillContainer: Boolean = true,
    secondaryAction: (@Composable () -> Unit)? = null,
    guideStrip: (@Composable () -> Unit)? = null,
    onEnter: () -> Unit,
) {
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        color = EchoColors.InkPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = subtitle,
                        color = EchoColors.InkSecondary,
                        fontSize = 12.5.sp,
                    )
                }
                EchoBadgeChip(
                    text = badgeText,
                    color = EchoColors.GoldAccent,
                    backgroundColor = EchoColors.GoldSoftBg,
                )
            }

            // 16:9 Promo / Tutorial Hero Artwork
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.2.dp, Color(0x66E8CA82), RoundedCornerShape(18.dp)),
            ) {
                Image(
                    painter = painterResource(id = promoDrawableRes),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.65f to Color.Transparent,
                                1.0f to Color(0xB8080F20),
                            ),
                        ),
                )
            }

            // Concise gameplay guide (custom illustrated strip if provided, else bullet tips)
            if (guideStrip != null) {
                guideStrip()
            } else {
                val guideShape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(guideShape)
                        .background(Color(0x460F1A32))
                        .border(1.dp, Color(0x55E8CA82), guideShape)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tips.forEach { tip ->
                        Text(
                            text = "• $tip",
                            color = EchoColors.InkPrimary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoBadgeChip(
                    text = footerChipText,
                    color = EchoColors.PineTealAccent,
                    backgroundColor = EchoColors.PineTealSoftBg,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    secondaryAction?.invoke()
                    EchoAccentButton(
                        text = ctaText,
                        accentColor = EchoColors.GoldAccent,
                        onClick = onEnter,
                    )
                }
            }
        }
    }

    EchoAdaptiveSurface(
        fillContainer = fillContainer,
        modifier = Modifier
            .width(780.dp)
            .height(520.dp),
        cornerRadius = 28.dp,
    ) {
        content()
    }
}

@Composable
fun VoiceDefenseIntroHubOverlay(
    state: EchoLociUiState,
    fillContainer: Boolean = true,
    onEnterDuel: () -> Unit,
) {
    ModeIntroHubCard(
        title = "⚔️ 词咒对决 · 1V1 魔法竞技",
        subtitle = "与魔导少女面对面念词对决，用精准发音轰碎对手护盾",
        badgeText = "MR 沉浸对战",
        promoDrawableRes = R.drawable.promo_duel_1v1,
        tips = listOf(
            "进入沉浸空间后可自由选择对战关卡与难度，随时开启 1V1 魔导对决。",
            "大声念出空中浮现的英文单词，发射金色 3D 词咒弹拦截对手攻势并削减其血量。",
            "连续精准发音触发连击暴击，击败对手后弹出战绩结算与快捷重开面板。",
        ),
        footerChipText = "当前词本：${state.currentBookMeta?.title ?: "默认词本"} · 支持语音实时判定",
        ctaText = "🚀 进入词咒对决",
        fillContainer = fillContainer,
        onEnter = onEnterDuel,
    )
}

/**
 * Multi-room light-glass spatial Memory Palace dock isolating each vocabulary book and dividing
 * Sticky Notes cleanly between real MR home and virtual themed rooms.
 */
@Composable
fun MemoryPalaceOverlay(
    state: EchoLociUiState,
    fillContainer: Boolean = false,
    showExitButton: Boolean = true,
    onSelectPalaceRoom: (PalaceRoom) -> Unit,
    onEnterPalaceRoom: (PalaceRoom) -> Unit = onSelectPalaceRoom,
    onSetPalaceViewMode: (PalaceViewMode) -> Unit = {},
    onSpawnUnassignedWord: (String) -> Unit = {},
    onSelectWord: (WordEntry) -> Unit,
    onOpenWordDetail: (String) -> Unit,
    onPinNewWord: (WordEntry) -> Unit,
    onGraduateAnchor: (String) -> Unit,
    onReviewAnchor: (String, Boolean) -> Unit,
    onRemoveAnchor: (String) -> Unit,
    onSwitchToVocabList: () -> Unit,
    onRecenterConsole: () -> Unit = {},
    onExitHome: () -> Unit,
) {
    val bookWords = state.currentBookWords
    val activeRoom = state.settings.activePalaceRoom
    val viewMode = state.palaceViewMode
    val bookAnchors = state.currentBookMemoryAnchors
    val roomAnchors = state.currentRoomMemoryAnchors
    val roomAnchoredIds = remember(roomAnchors) {
        roomAnchors.map { it.wordId }.toSet()
    }
    val allAnchoredMap = remember(bookAnchors) {
        bookAnchors.associateBy { it.wordId }
    }
    val unassignedWords = remember(bookWords, allAnchoredMap, state.cardsById) {
        bookWords
            .filterNot { it.id in allAnchoredMap }
            .sortedWith(
                compareByDescending<WordEntry> { state.cardsById[it.id]?.isKeyWord == true }
                    .thenBy { it.unit }
                    .thenBy { it.orderInUnit }
            )
    }
    val favUnassignedCount = remember(unassignedWords, state.cardsById) {
        unassignedWords.count { state.cardsById[it.id]?.isKeyWord == true }
    }
    val candidateWords = remember(bookWords, roomAnchoredIds, allAnchoredMap) {
        val currentRoomFirst = bookWords
            .filter { it.id in roomAnchoredIds }
            .sortedWith(compareBy<WordEntry>({ it.unit }, { it.orderInUnit }))
        val otherRooms = bookWords
            .filter { it.id !in roomAnchoredIds && it.id in allAnchoredMap }
            .sortedWith(compareBy<WordEntry>({ it.unit }, { it.orderInUnit }))
        val unanchoredExtra = bookWords
            .filterNot { it.id in allAnchoredMap }
            .sortedWith(compareBy<WordEntry>({ it.unit }, { it.orderInUnit }))
            .take(18)
        currentRoomFirst + otherRooms + unanchoredExtra
    }

    var activeWordId by remember(state.settings.selectedBookId, activeRoom) {
        mutableStateOf(
            state.selectedBookRowWordId?.takeIf { id -> bookWords.any { it.id == id } }
                ?: roomAnchors.lastOrNull()?.wordId
                ?: candidateWords.firstOrNull()?.id
        )
    }

    LaunchedEffect(state.selectedBookRowWordId, roomAnchors.size, activeRoom) {
        val rowId = state.selectedBookRowWordId
        if (rowId != null && bookWords.any { it.id == rowId }) {
            activeWordId = rowId
        }
    }

    val activeWord = remember(activeWordId, state.allWordsById, candidateWords) {
        activeWordId?.let { state.allWordsById[it] } ?: candidateWords.firstOrNull()
    }
    val activeAnchorRecord = activeWord?.let { allAnchoredMap[it.id] }
    val isAnchoredHere = activeWord != null && activeWord.id in roomAnchoredIds
    val otherRoomForWord = if (!isAnchoredHere) activeAnchorRecord?.resolvedRoom() else null
    val isRoomAtCap = roomAnchors.size >= activeRoom.maxAnchorsPerBook
    val unpinnedHereCount = remember(roomAnchors) { roomAnchors.count { !it.isWallPinned } }

    val palaceBody: @Composable () -> Unit = {
        when (viewMode) {
            PalaceViewMode.HUB -> {
                ModeIntroHubCard(
                    title = "🏛️ 记忆宫殿 · 空间词牌",
                    subtitle = "将收藏的英文单词化作 3D 魔法便签，贴在现实房间墙面与家具旁",
                    badgeText = "MR 实景记忆",
                    promoDrawableRes = R.drawable.promo_memory_palace,
                    tips = listOf(
                        "进入沉浸模式后，从星光词盘召唤 3D 词卡并拖拽贴合房间墙面，固定后左上角会亮起金色星星。",
                        "所有摆放在室内环境里的词卡位置与状态都会自动保存在房间信息中，下次进入自动原位还原。",
                        "若当前尚未扫描房间，词卡依然可在空间中自由悬停摆放并保存相对位置，点击词卡随时听读复习。",
                    ),
                    footerChipText = "已贴放 ${bookAnchors.size}/${PalaceRoom.TOTAL_MAX_PER_BOOK} 词 · 收藏待放 $favUnassignedCount 词",
                    ctaText = "🚀 进入记忆宫殿",
                    fillContainer = true,
                    onEnter = { onEnterPalaceRoom(activeRoom) },
                )
            }
            PalaceViewMode.ORGANIZER -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "🧊 整理房间 · 5 个 3D 体积容器",
                                color = EchoColors.InkPrimary,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            EchoBadgeChip(
                                text = "总存放 ${bookAnchors.size}/${PalaceRoom.TOTAL_MAX_PER_BOOK}",
                                color = EchoColors.IceDecay,
                                backgroundColor = EchoColors.GlassPillLight,
                            )
                        }
                        EchoSecondaryPill(
                            text = "↩ 返回房间列表",
                            accentColor = EchoColors.PineTealAccent,
                            onClick = { onSetPalaceViewMode(PalaceViewMode.HUB) },
                        )
                    }

                    EchoGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 18.dp,
                        accentColor = EchoColors.IceDecay,
                    ) {
                        Text(
                            text = "✋ 前方 5 个半透明 3D 房间容器已展开（各自上限 20 词，词条在容器内无重力漂浮）。用射线/手势原力捏合任意房间里的 3D 单词，即可直接拖出并塞入另一个房间！",
                            color = EchoColors.InkPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }

                    // 5 room live status pills
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(PalaceRoom.entries) { room ->
                            val count = state.anchorsForCurrentBookInRoom(room).size
                            EchoSecondaryPill(
                                text = "${room.badgeIcon} ${room.displayName}  $count/${room.maxAnchorsPerBook}",
                                active = activeRoom == room,
                                accentColor = if (room.isVirtualRoom) EchoColors.IceDecay else EchoColors.GoldAccent,
                                onClick = { onEnterPalaceRoom(room) },
                            )
                        }
                    }

                    // Quick unassigned strip to drop words directly into activeRoom box
                    Text(
                        text = "✨ 快速把未分配词塞入当前选中房间「${activeRoom.badgeIcon} ${activeRoom.displayName}」：",
                        color = EchoColors.InkSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val orgUnassignedState = rememberLazyListState()
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0x420D1426))
                            .border(1.dp, EchoColors.GlassRimWhite, RoundedCornerShape(18.dp))
                            .padding(10.dp),
                    ) {
                        if (unassignedWords.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "没有未分配词汇 · 可直接拖放上方 3D 容器间的单词跨房搬运",
                                    color = EchoColors.InkMuted,
                                    fontSize = 13.sp,
                                )
                            }
                        } else {
                            LazyColumn(
                                state = orgUnassignedState,
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(unassignedWords.take(80), key = { it.id }) { word ->
                                    val prefix = if (state.cardsById[word.id]?.isKeyWord == true) "⭐ " else ""
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xCC121E38))
                                            .clickable { onSpawnUnassignedWord(word.id) }
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "$prefix${word.word} · ${word.meaningZh}",
                                            color = EchoColors.InkPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        EchoBadgeChip(
                                            text = "+ 放入容器",
                                            color = EchoColors.IceDecay,
                                            backgroundColor = EchoColors.GlassPillLight,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            PalaceViewMode.ROOM -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (fillContainer) 28.dp else 20.dp, vertical = if (fillContainer) 22.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(if (fillContainer) 14.dp else 9.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EchoBadgeChip(
                                text = "${activeRoom.badgeIcon} ${activeRoom.displayName} ${roomAnchors.size}/${activeRoom.maxAnchorsPerBook} · 全词本 ${bookAnchors.size}/${PalaceRoom.TOTAL_MAX_PER_BOOK}",
                                color = if (isRoomAtCap) EchoColors.SakuraAccent else EchoColors.GoldAccent,
                                backgroundColor = if (isRoomAtCap) EchoColors.SakuraSoftBg else EchoColors.GoldSoftBg,
                            )
                            EchoBadgeChip(
                                text = if (unpinnedHereCount > 0) {
                                    "✨ ${unpinnedHereCount} 个待贴墙（捏合拖到墙面吸附）"
                                } else if (!activeRoom.isVirtualRoom) {
                                    "🏠 离开原房间时自动半圆环绕展示 · 回房归位"
                                } else {
                                    "✋ 捏住便签拖向墙面可磁吸贴合"
                                },
                                color = EchoColors.MintSuccess,
                                backgroundColor = EchoColors.MintSoftBg,
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EchoSecondaryPill(
                                text = "🧊 整理房间",
                                accentColor = EchoColors.IceDecay,
                                onClick = { onSetPalaceViewMode(PalaceViewMode.ORGANIZER) },
                            )
                            EchoSecondaryPill(
                                text = "生词列表",
                                accentColor = EchoColors.PineTealAccent,
                                leadingIcon = {
                                    EchoVectorIcon(
                                        icon = EchoIcon.ListDrawer,
                                        tint = EchoColors.PineTealAccent,
                                        size = 15.dp,
                                    )
                                },
                                onClick = onSwitchToVocabList,
                            )
                            if (showExitButton) {
                                EchoSecondaryPill(
                                    text = "主界面",
                                    leadingIcon = {
                                        EchoVectorIcon(
                                            icon = EchoIcon.Back,
                                            tint = EchoColors.InkPrimary,
                                            size = 14.dp,
                                        )
                                    },
                                    onClick = onExitHome,
                                )
                            }
                        }
                    }

                    // Room Switcher Row (Real MR Home + 4 themed virtual rooms, linked to Left Env picker)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(PalaceRoom.entries) { room ->
                            val count = state.anchorsForCurrentBookInRoom(room).size
                            EchoSecondaryPill(
                                text = "${room.badgeIcon} ${room.displayName} $count/${room.maxAnchorsPerBook}",
                                onClick = { onSelectPalaceRoom(room) },
                                accentColor = if (room.isVirtualRoom) EchoColors.IceDecay else EchoColors.GoldAccent,
                                active = activeRoom == room,
                            )
                        }
                    }

                    if (candidateWords.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(candidateWords, key = { it.id }) { word ->
                                val selected = activeWord?.id == word.id
                                val placedHere = word.id in roomAnchoredIds
                                val placedElsewhere = !placedHere && word.id in allAnchoredMap
                                val chipAccent = when {
                                    placedHere -> EchoColors.IceDecay
                                    placedElsewhere -> EchoColors.MintSuccess
                                    else -> EchoColors.GoldAccent
                                }
                                val prefix = when {
                                    placedHere -> "📌 "
                                    placedElsewhere -> "🚪 "
                                    else -> ""
                                }
                                EchoSecondaryPill(
                                    text = "$prefix${word.word}",
                                    onClick = {
                                        activeWordId = word.id
                                        onSelectWord(word)
                                    },
                                    accentColor = chipAccent,
                                    active = selected,
                                )
                            }
                        }
                    }

                    if (activeWord != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = activeWord.word,
                                        color = EchoColors.InkPrimary,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (activeWord.reading.isNotBlank()) {
                                        Text(
                                            text = activeWord.reading,
                                            color = EchoColors.InkSecondary,
                                            fontSize = 12.sp,
                                        )
                                    }
                                    Text(
                                        text = activeWord.meaningZh,
                                        color = EchoColors.InkPrimary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (activeWord.memoryCue.isNotBlank()) {
                                    Text(
                                        text = "联想画面：${activeWord.memoryCue}",
                                        color = EchoColors.InkSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                EchoSecondaryPill(
                                    text = "📖 词意",
                                    onClick = { onOpenWordDetail(activeWord.id) },
                                    accentColor = EchoColors.IceDecay,
                                )
                                if (isAnchoredHere) {
                                    EchoAccentButton(
                                        text = "✨ 记住并取消收藏",
                                        accentColor = EchoColors.MintSuccess,
                                        compact = true,
                                        onClick = { onGraduateAnchor(activeWord.id) },
                                    )
                                    EchoSecondaryPill(
                                        text = "✓ 巩固",
                                        onClick = { onReviewAnchor(activeWord.id, true) },
                                        accentColor = EchoColors.IceDecay,
                                    )
                                    EchoSecondaryPill(
                                        text = "✕ 忘了",
                                        onClick = { onReviewAnchor(activeWord.id, false) },
                                        accentColor = EchoColors.SakuraAccent,
                                    )
                                    EchoSecondaryPill(
                                        text = "移出房间",
                                        onClick = { onRemoveAnchor(activeWord.id) },
                                    )
                                } else if (otherRoomForWord != null) {
                                    EchoSecondaryPill(
                                        text = "🚪 位于${otherRoomForWord.displayName}",
                                        onClick = { onSelectPalaceRoom(otherRoomForWord) },
                                        accentColor = EchoColors.MintSuccess,
                                        active = true,
                                    )
                                } else {
                                    EchoAccentButton(
                                        text = "✨ 生成 3D 单词",
                                        accentColor = EchoColors.GoldAccent,
                                        compact = true,
                                        onClick = { onSpawnUnassignedWord(activeWord.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (fillContainer) {
        EchoAdaptiveSurface(
            fillContainer = true,
            modifier = Modifier
                .width(860.dp)
                .height(540.dp),
            cornerRadius = 32.dp,
        ) {
            palaceBody()
        }
    } else {
        SpatialFollowDockShell {
            val isOrg = viewMode == PalaceViewMode.ORGANIZER
            val modeAccent = if (isOrg) EchoColors.IceDecay else EchoColors.GoldAccent
            // Row 1: Title + room/organizer badge + capacity + status hint
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    EchoVectorIcon(
                        icon = EchoIcon.PalaceColumns,
                        tint = modeAccent,
                        size = 18.dp,
                    )
                    Text(
                        text = "记忆宫殿",
                        color = EchoColors.InkPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    EchoBadgeChip(
                        text = if (isOrg) "🧊 3D 整理容器" else "${activeRoom.badgeIcon} ${activeRoom.displayName}",
                        color = modeAccent,
                        backgroundColor = if (isOrg) EchoColors.GlassPillLight else EchoColors.GoldSoftBg,
                    )
                    EchoBadgeChip(
                        text = if (isOrg) {
                            "总存放 ${bookAnchors.size}/${PalaceRoom.TOTAL_MAX_PER_BOOK}"
                        } else {
                            "本房 ${roomAnchors.size}/${activeRoom.maxAnchorsPerBook}"
                        },
                        color = EchoColors.PineTealAccent,
                        backgroundColor = EchoColors.PineTealSoftBg,
                    )
                }
                Text(
                    text = if (isOrg) {
                        "✋ 捏住 3D 单词拖入另一容器跨房搬运"
                    } else if (activeWord != null && isAnchoredHere) {
                        "选中「${activeWord.word}」· 抓词贴墙亮起 20 吸附环"
                    } else {
                        "✋ 抓词贴墙（拖拽时自动亮起 20 推荐吸附环）"
                    },
                    color = EchoColors.InkSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 10.dp),
                    textAlign = TextAlign.End,
                )
            }

            // Row 2: Compact 5-room switcher pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (room in PalaceRoom.entries) {
                    val count = state.anchorsForCurrentBookInRoom(room).size
                    EchoSecondaryPill(
                        text = "${room.badgeIcon} ${room.displayName} $count/${room.maxAnchorsPerBook}",
                        active = activeRoom == room,
                        accentColor = if (room.isVirtualRoom) EchoColors.IceDecay else EchoColors.GoldAccent,
                        onClick = { onEnterPalaceRoom(room) },
                    )
                }
            }

            // Row 3: Quick actions + unified hub/exit navigation
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isOrg) {
                        EchoAccentButton(
                            text = "🚪 进入${activeRoom.displayName}",
                            accentColor = EchoColors.PineTealAccent,
                            compact = true,
                            onClick = { onSetPalaceViewMode(PalaceViewMode.ROOM) },
                        )
                    } else {
                        EchoAccentButton(
                            text = "🧊 整理房间",
                            accentColor = EchoColors.IceDecay,
                            compact = true,
                            onClick = { onSetPalaceViewMode(PalaceViewMode.ORGANIZER) },
                        )
                        if (activeWord != null) {
                            EchoSecondaryPill(
                                text = "📖 词意",
                                accentColor = EchoColors.IceDecay,
                                onClick = { onOpenWordDetail(activeWord.id) },
                            )
                            if (isAnchoredHere) {
                                EchoSecondaryPill(
                                    text = "✨ 记住取消",
                                    accentColor = EchoColors.MintSuccess,
                                    onClick = { onGraduateAnchor(activeWord.id) },
                                )
                                EchoSecondaryPill(
                                    text = "移出房间",
                                    onClick = { onRemoveAnchor(activeWord.id) },
                                )
                            }
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EchoSecondaryPill(
                        text = "🎯 归位词盘",
                        accentColor = EchoColors.IceDecay,
                        onClick = onRecenterConsole,
                    )
                    EchoSecondaryPill(
                        text = "🎛️ 返回大厅",
                        accentColor = EchoColors.PineTealAccent,
                        onClick = { onSetPalaceViewMode(PalaceViewMode.HUB) },
                    )
                    if (showExitButton) {
                        EchoSecondaryPill(
                            text = "↩ 返回主页",
                            onClick = onExitHome,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PalaceRoomHubButton(
    room: PalaceRoom,
    count: Int,
    isLinkedActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    val accent = if (room.isVirtualRoom) EchoColors.IceDecay else EchoColors.GoldAccent
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                if (isLinkedActive) accent.copy(alpha = 0.14f) else EchoColors.GlassCardLight.copy(alpha = 0.85f)
            )
            .border(
                width = if (isLinkedActive) 1.5.dp else 1.dp,
                color = if (isLinkedActive) accent else EchoColors.GlassRimWhite,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${room.badgeIcon} ${room.displayName}",
                color = EchoColors.InkPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            EchoBadgeChip(
                text = "$count/${room.maxAnchorsPerBook}",
                color = accent,
                backgroundColor = Color.White.copy(alpha = 0.78f),
            )
        }
        Text(
            text = if (room.isVirtualRoom) "对应空间：${room.toStudyEnvironment().displayName}" else "实景房间 · 离开时自动环绕展示",
            color = EchoColors.InkSecondary,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ObjectVisionRecognizableWordListPanel(
    cocoObjects: List<CocoObjectMapping>,
    fillContainer: Boolean,
    onSpeakObject: (CocoObjectMapping) -> Unit,
    onBack: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedLetter by remember { mutableStateOf<Char?>(null) }
    val sortedAll = remember(cocoObjects) {
        cocoObjects.sortedBy { it.enWord.lowercase(Locale.ROOT) }
    }
    val availableLetters = remember(sortedAll) {
        sortedAll.mapNotNull { it.enWord.firstOrNull()?.uppercaseChar()?.takeIf { ch -> ch in 'A'..'Z' } }
            .distinct()
            .sorted()
    }
    val filtered = remember(sortedAll, query, selectedLetter) {
        val q = query.trim().lowercase(Locale.ROOT)
        sortedAll.filter { item ->
            val letterOk = selectedLetter == null ||
                item.enWord.firstOrNull()?.uppercaseChar() == selectedLetter
            val queryOk = q.isEmpty() ||
                item.enWord.lowercase(Locale.ROOT).contains(q) ||
                item.meaningZh.lowercase(Locale.ROOT).contains(q)
            letterOk && queryOk
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(selectedLetter, query) {
        listState.scrollToItem(0)
    }

    EchoAdaptiveSurface(
        fillContainer = fillContainer,
        modifier = Modifier
            .width(780.dp)
            .height(520.dp),
        cornerRadius = 28.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Compact header matching Learned Words style
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EchoSecondaryPill(
                        text = "← 返回",
                        accentColor = EchoColors.InkPrimary,
                        onClick = onBack,
                    )
                    Text(
                        text = "📋 可识别物体词库",
                        color = EchoColors.InkPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    EchoBadgeChip(
                        text = "${filtered.size}/${sortedAll.size} 词",
                        color = EchoColors.GoldAccent,
                        backgroundColor = EchoColors.GoldSoftBg,
                    )
                }
                Box(modifier = Modifier.width(220.dp)) {
                    com.pico.spatial.ui.design.SearchField(
                        value = query,
                        onValueChange = { query = it },
                        onSearch = {},
                        placeholder = {
                            Text(
                                text = "搜索英文或中文…",
                                color = Color(0xFFD0DCF2),
                                fontSize = 13.sp,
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
                        modifier = Modifier.fillMaxWidth(),
                        colors = com.pico.spatial.ui.design.SearchFieldDefaults.searchFieldColors(
                            textColor = Color(0xFFFDF8EB),
                            backgroundColor = Color(0x99111B33),
                            focusedColor = Color(0xCC182747),
                            placeholderColor = Color(0xFFD0DCF2),
                        ),
                    )
                }
            }

            // Slim 全部 + A-Z jump bar matching Learned Words
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "all_letters") {
                    val active = selectedLetter == null
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) EchoColors.GoldSoftBg else Color(0x44121E38))
                            .border(
                                1.dp,
                                if (active) EchoColors.GoldAccent else Color(0x44CBD5E1),
                                RoundedCornerShape(999.dp),
                            )
                            .clickable { selectedLetter = null }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "全部",
                            color = if (active) EchoColors.GoldAccent else EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                items(availableLetters, key = { it }) { letter ->
                    val active = selectedLetter == letter
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) EchoColors.GoldSoftBg else Color(0x44121E38))
                            .border(
                                1.dp,
                                if (active) EchoColors.GoldAccent else Color(0x44CBD5E1),
                                RoundedCornerShape(999.dp),
                            )
                            .clickable { selectedLetter = if (active) null else letter }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = letter.toString(),
                            color = if (active) EchoColors.GoldAccent else EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Vertical recognizable word list matching Learned Words rows
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                items(filtered, key = { it.cocoLabel }) { item ->
                    val rowShape = RoundedCornerShape(14.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(Color(0x52121E38))
                            .border(0.8.dp, EchoColors.GlassRimWhite.copy(alpha = 0.55f), rowShape)
                            .clickable { onSpeakObject(item) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.enWord,
                                color = EchoColors.InkPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (item.enIpa.isNotBlank()) {
                                Text(
                                    text = item.enIpa,
                                    color = EchoColors.InkMuted,
                                    fontSize = 12.5.sp,
                                )
                            }
                            Text(
                                text = item.meaningZh,
                                color = EchoColors.InkSecondary,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        EchoSpatialIconButton(
                            icon = EchoIcon.AudioSpeaker,
                            onClick = { onSpeakObject(item) },
                            size = 34.dp,
                            iconSize = 16.dp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Light-glass Object Vision dock displaying live Camera2 YOLO status, COCO-80 chips,
 * and single-language recognition labels (strictly read-only; not collectible into favorites).
 */
@Composable
fun ObjectVisionOverlay(
    state: EchoLociUiState,
    fillContainer: Boolean = false,
    showExitButton: Boolean = true,
    onStartVision: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onToggleLiveCamera: () -> Unit,
    onSelectCocoObject: (String) -> Unit,
    onSpeakObject: (CocoObjectMapping, Language) -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenWordDetail: (CocoObjectMapping) -> Unit,
    @Suppress("UNUSED_PARAMETER") onMarkRemembered: (CocoObjectMapping) -> Unit,
    onExitHome: () -> Unit,
) {
    if (!state.objectVisionInPlay) {
        var showRecognizableList by remember { mutableStateOf(false) }
        if (showRecognizableList) {
            ObjectVisionRecognizableWordListPanel(
                cocoObjects = state.cocoObjects,
                fillContainer = fillContainer,
                onSpeakObject = { obj -> onSpeakObject(obj, Language.EN) },
                onBack = { showRecognizableList = false },
            )
            return
        }
        ModeIntroHubCard(
            title = "📷 识物学词 · 实景识别",
            subtitle = "环顾现实空间，实时识别身边物体并浮现 3D 英文标签",
            badgeText = "MR 实景识别",
            promoDrawableRes = R.drawable.promo_object_vision,
            tips = listOf(
                "进入透视实景模式后，自动识别现实房间中的 ${state.cocoObjects.size.coerceAtLeast(80)} 类日常常见物品。",
                "屏幕正上方实时展示 2 排识别到的物体单词条，点击即可听读标准发音并查看释义。",
                "随时点击上方词条右侧的「退出」按钮即可返回主界面。",
            ),
            footerChipText = "支持手势点选 · 语音朗读",
            ctaText = "🚀 进入识物学词",
            fillContainer = fillContainer,
            secondaryAction = {
                EchoSecondaryPill(
                    text = "📋 单词列表",
                    accentColor = EchoColors.SkyBlueAccent,
                    onClick = { showRecognizableList = true },
                )
            },
            onEnter = onStartVision,
        )
        return
    }

    val byLabel = remember(state.cocoObjects) {
        state.cocoObjects.associateBy { it.cocoLabel.lowercase() }
    }
    val detectedItems = remember(state.visionDetectedLabels, state.activeDetectedCocoLabel, byLabel) {
        val rawLabels = LinkedHashSet<String>()
        state.visionDetectedLabels.forEach { lbl ->
            if (lbl.isNotBlank()) rawLabels.add(lbl.trim())
        }
        state.activeDetectedCocoLabel?.trim()?.takeIf { it.isNotEmpty() }?.let { rawLabels.add(it) }
        rawLabels.map { lbl ->
            val mapped = byLabel[lbl.lowercase()]
            val word = mapped?.enWord?.ifBlank { lbl } ?: lbl
            val zh = com.echoloci.spatial.scene.MagicWordPlaque3D.formatConciseChineseMeaning(
                mapped?.meaningZh.orEmpty()
            )
            Triple(lbl, word, zh) to mapped
        }
    }
    val row1Items = remember(detectedItems) {
        detectedItems.filterIndexed { index, _ -> index % 2 == 0 }
    }
    val row2Items = remember(detectedItems) {
        detectedItems.filterIndexed { index, _ -> index % 2 == 1 }
    }

    val dockShape = RoundedCornerShape(24.dp)
    Row(
        modifier = Modifier
            .widthIn(min = 560.dp, max = 860.dp)
            .clip(dockShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0x78101B34),
                        Color(0x88080E1E),
                    )
                )
            )
            .border(1.2.dp, Color(0x66E6BE65), dockShape)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Compact mode badge
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0x33E6BE65))
                .border(0.9.dp, Color(0x66E6BE65), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "识物学词",
                color = EchoColors.GoldAccent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            if (detectedItems.isNotEmpty()) {
                Text(
                    text = "${detectedItems.size}",
                    color = EchoColors.InkPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Center: initializing prompt or 2 rows of detected words
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (state.visionUseLiveCamera && !state.visionPipelineReady) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(EchoColors.GoldAccent),
                    )
                    Text(
                        text = state.visionBackendStatus.ifBlank { "正在初始化空间视觉与识别模型，请稍候…" },
                        color = Color(0xFFFFF4D2),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (detectedItems.isEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "环顾现实空间，识别到的物体单词将按两排显示于此…",
                        color = EchoColors.InkSecondary,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "点击任意词条即可朗读英语发音",
                        color = EchoColors.InkMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    @Composable
                    fun WordStripRow(itemsList: List<Pair<Triple<String, String, String>, CocoObjectMapping?>>) {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items(itemsList, key = { it.first.first }) { (info, mapping) ->
                                val (cocoLabel, enWord, zhMeaning) = info
                                val selected = state.activeDetectedCocoLabel?.equals(cocoLabel, ignoreCase = true) == true
                                val chipShape = RoundedCornerShape(16.dp)
                                Row(
                                    modifier = Modifier
                                        .clip(chipShape)
                                        .background(
                                            if (selected) Color(0xAA243B6B) else Color(0x7A121E38)
                                        )
                                        .border(
                                            width = if (selected) 1.4.dp else 1.dp,
                                            color = if (selected) EchoColors.GoldAccent else Color(0x52E8CA82),
                                            shape = chipShape,
                                        )
                                        .clickable {
                                            onSelectCocoObject(cocoLabel)
                                            if (mapping != null) {
                                                onSpeakObject(mapping, Language.EN)
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = enWord,
                                        color = Color(0xFFFFF4D2),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                    if (zhMeaning.isNotEmpty()) {
                                        Text(
                                            text = zhMeaning,
                                            color = EchoColors.InkSecondary,
                                            fontSize = 12.5.sp,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    WordStripRow(row1Items)
                    WordStripRow(row2Items)
                }
            }
        }

        if (showExitButton) {
            EchoSecondaryPill(
                text = "退出",
                onClick = onExitHome,
                accentColor = EchoColors.GoldAccent,
            )
        }
    }
}

/**
 * Bottom floating control bar for the offline Voice Cannon prototype mode.
 */
@Composable
fun VoiceCannonBottomOverlay(
    state: EchoLociUiState,
    liveTelemetryFlow: StateFlow<EchoLociStore.VoiceCannonLiveTelemetry>,
    fillContainer: Boolean = false,
    showExitButton: Boolean = true,
    onEnterMagicPlay: (MagicPlayKind, VoiceCannonLaunchMode?) -> Unit = { _, _ -> },
    onExitPlayToHub: () -> Unit = {},
    onSelectLaunchMode: (VoiceCannonLaunchMode) -> Unit,
    onCycleTextStyle: () -> Unit,
    onCycleDisplayMode: () -> Unit,
    onFireQuickSample: (Float) -> Unit,
    onSpawnBalloons: () -> Unit = {},
    onSpawnToys: () -> Unit = {},
    onToggleBuoyancy: () -> Unit = {},
    onToggleSpatialMesh: () -> Unit = {},
    onRestartAgent: () -> Unit = {},
    onRecenterAgent: () -> Unit = {},
    onTogglePauseAgent: () -> Unit = {},
    onClearAll: () -> Unit,
    onExitHome: () -> Unit,
) {
    val agentHud = state.voiceAgentHud

    val hubBody: @Composable () -> Unit = {
        ModeIntroHubCard(
            title = "🎯 词咒特工 · 空间手势射击",
            subtitle = "双手光枪连射、掌心念词重炮、引力回收齐射与双掌终极技",
            badgeText = "MR 空间动作",
            promoDrawableRes = R.drawable.promo_voice_agent,
            tips = emptyList(),
            guideStrip = {
                data class AgentGestureCardSpec(
                    val drawableRes: Int,
                    val title: String,
                    val desc: String,
                    val accent: Color,
                )
                val cards = listOf(
                    AgentGestureCardSpec(
                        drawableRes = R.drawable.gesture_agent_gun,
                        title = "比枪连射",
                        desc = "声控开火 · 疾风连射",
                        accent = Color(0xFF38BDF8),
                    ),
                    AgentGestureCardSpec(
                        drawableRes = R.drawable.gesture_agent_palm,
                        title = "右手张掌",
                        desc = "激活词卡 · 念词重炮",
                        accent = Color(0xFFFBBF24),
                    ),
                    AgentGestureCardSpec(
                        drawableRes = R.drawable.gesture_agent_fist,
                        title = "握拳引力",
                        desc = "引力聚词 · 松掌齐射",
                        accent = Color(0xFFC084FC),
                    ),
                    AgentGestureCardSpec(
                        drawableRes = R.drawable.gesture_agent_kame,
                        title = "双掌并拢",
                        desc = "满能念句，终极冲击",
                        accent = Color(0xFF67E8F9),
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    cards.forEach { item ->
                        val shape = RoundedCornerShape(14.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(Color(0x5E0D172E))
                                .border(1.1.dp, item.accent.copy(alpha = 0.58f), shape)
                                .padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(78.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0B1326)),
                            ) {
                                Image(
                                    painter = painterResource(id = item.drawableRes),
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Text(
                                text = item.title,
                                color = item.accent,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.desc,
                                color = EchoColors.InkPrimary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            footerChipText = "历史最高分：${maxOf(agentHud.bestScore, state.settings.voiceAgentBestScore)}",
            ctaText = "🚀 进入词咒特工",
            fillContainer = true,
            onEnter = { onEnterMagicPlay(MagicPlayKind.AGENT, null) },
        )
    }

    val agentDockBody: @Composable ColumnScope.() -> Unit = {
        val displayBestScore = maxOf(
            agentHud.bestScore,
            state.settings.voiceAgentBestScore,
            agentHud.score,
        )
        if (agentHud.gameOver) {
            val rankColor = when (agentHud.rank) {
                "S" -> EchoColors.GoldAccent
                "A" -> EchoColors.MintSuccess
                "B" -> Color(0xFF38BDF8)
                else -> EchoColors.InkSecondary
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x28EF4444))
                    .border(1.2.dp, Color(0x55EF4444), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(rankColor.copy(alpha = 0.22f))
                                .border(1.2.dp, rankColor, RoundedCornerShape(8.dp))
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "评级 ${agentHud.rank}",
                                color = rankColor,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        Text(
                            text = "${agentHud.score} 分 · 第 ${agentHud.stage} 关 (${agentHud.stageThemeTitle})",
                            color = EchoColors.InkPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = if (agentHud.isNewRecord) "🏆 新纪录！" else "最高 $displayBestScore",
                        color = if (agentHud.isNewRecord) EchoColors.GoldAccent else EchoColors.InkSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = "💥 击倒 ${agentHud.kills} · 🔥 最高连击 ${agentHud.maxCombo} · 🖐️ 拍飞 ${agentHud.blocks} · 词卡掌握 ${agentHud.uniqueWordsUsed} 词",
                    color = EchoColors.InkSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (agentHud.spokenWordsSummary.isNotEmpty()) {
                    val wordsRecap = agentHud.spokenWordsSummary.takeLast(8).joinToString(" · ")
                    Text(
                        text = "📖 本局咏唱词卡：$wordsRecap",
                        color = EchoColors.GoldAccent,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else if (agentHud.isCountingDown) {
            Text(
                text = "⏱ 倒计时 ${agentHud.countdownNumber} · 👆比枪发声连射 · 🖐️右掌念词卡 · ✊右拳引力 · 🙌双掌大招",
                color = EchoColors.GoldAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            if (agentHud.activeBossBars.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x22F59E0B))
                        .border(1.dp, Color(0x66F59E0B), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (boss in agentHud.activeBossBars) {
                        val frac = (boss.hp.toFloat() / boss.maxHp.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "👑 ${boss.letter}",
                                color = EchoColors.GoldAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0x33FFFFFF)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(frac)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xFFF59E0B)),
                                )
                            }
                            Text(
                                text = "${boss.hp}/${boss.maxHp}",
                                color = EchoColors.InkPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            if (agentHud.kamehamehaFiringSec > 0f || agentHud.activeHandMode == "KAMEHAMEHA") {
                val isFiring = agentHud.kamehamehaFiringSec > 0f
                val onCd = !isFiring && agentHud.kamehamehaCooldownSec > 0.1f
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isFiring) Color(0x3806B6D4) else Color(0x33F59E0B))
                        .border(
                            width = 1.5.dp,
                            color = if (isFiring) Color(0xFF22D3EE) else EchoColors.GoldAccent,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = when {
                            isFiring ->
                                "🌊 超级字母灵魂迸流释放中！剩余 ${String.format("%.1f", agentHud.kamehamehaFiringSec)}s"
                            onCd ->
                                "🙌 龟派气功充能冷却中 (${String.format("%.0f", agentHud.kamehamehaCooldownSec)}s)"
                            else ->
                                "🙌 念出短句释放灵魂迸流：\"${agentHud.kamehamehaPhrase}\" (${agentHud.kamehamehaPhraseMeaning})"
                        },
                        color = if (isFiring) Color(0xFF67E8F9) else EchoColors.GoldAccent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Live 4-gesture status pills + floating ammo + Kamehameha ready badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val gunActive = agentHud.activeHandMode == "FINGER_GUN"
                val palmActive = agentHud.activeHandMode == "RIGHT_CARD_PALM"
                val gravActive = agentHud.activeHandMode == "RIGHT_GRAVITY_FIST" || agentHud.activeHandMode == "RIGHT_GRAVITY_BLAST"
                val kameActive = agentHud.activeHandMode == "KAMEHAMEHA" || agentHud.kamehamehaFiringSec > 0f
                val kameReady = agentHud.kamehamehaFiringSec <= 0f && agentHud.kamehamehaCooldownSec <= 0.1f

                @Composable
                fun GesturePill(label: String, active: Boolean, color: Color) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) color.copy(alpha = 0.28f) else Color(0x14FFFFFF))
                            .border(
                                width = if (active) 1.2.dp else 0.75.dp,
                                color = if (active) color else Color(0x28FFFFFF),
                                shape = RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (active) color else EchoColors.InkMuted,
                            fontSize = 10.5.sp,
                            fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }

                GesturePill(
                    label = if (agentHud.leftReloading) {
                        "👈 🔄换弹中"
                    } else {
                        "👈 ${agentHud.leftWeaponName} ${agentHud.leftAmmo}/${agentHud.leftAmmoMax}"
                    },
                    active = gunActive || agentHud.leftReloading || agentHud.leftWeaponName.contains("散弹"),
                    color = when {
                        agentHud.leftReloading -> Color(0xFFFB7185)
                        agentHud.leftWeaponName.contains("散弹") -> Color(0xFFF97316)
                        else -> Color(0xFF38BDF8)
                    },
                )
                GesturePill(
                    label = if (agentHud.rightReloading) {
                        "👉 🔄换弹中"
                    } else {
                        "👉 ${agentHud.rightWeaponName} ${agentHud.rightAmmo}/${agentHud.rightAmmoMax}"
                    },
                    active = gunActive || agentHud.rightReloading || agentHud.rightWeaponName.contains("冲锋"),
                    color = when {
                        agentHud.rightReloading -> Color(0xFFFB7185)
                        agentHud.rightWeaponName.contains("冲锋") -> Color(0xFF22D3EE)
                        else -> Color(0xFF38BDF8)
                    },
                )
                GesturePill("🖐️ 右掌词卡", palmActive, EchoColors.MintSuccess)
                GesturePill(
                    label = if (agentHud.floatingAmmoCount > 0) "✊ 引力(${agentHud.floatingAmmoCount})" else "✊ 右拳引力",
                    active = gravActive,
                    color = Color(0xFFC084FC),
                )
                GesturePill(
                    label = when {
                        agentHud.kamehamehaFiringSec > 0f -> "🌊 迸流 ${String.format("%.1f", agentHud.kamehamehaFiringSec)}s"
                        kameReady -> "🙌 大招就绪"
                        else -> "🙌 充能 ${String.format("%.0f", agentHud.kamehamehaCooldownSec)}s"
                    },
                    active = kameActive || kameReady,
                    color = if (agentHud.kamehamehaFiringSec > 0f) Color(0xFF22D3EE) else EchoColors.GoldAccent,
                )
            }

            if (agentHud.wordCards.isNotEmpty() || agentHud.nextCardRefillSec > 0.05f) {
                val palmReady = agentHud.activeHandMode == "RIGHT_CARD_PALM"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (card in agentHud.wordCards) {
                        val critMatch = card.matchesActiveEnemy
                        val borderColor = when {
                            palmReady && critMatch -> EchoColors.GoldAccent
                            palmReady -> EchoColors.MintSuccess
                            critMatch -> Color(0x88F59E0B)
                            else -> Color(0x38FFFFFF)
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (palmReady) Color(0x3010B981) else Color(0x1EFFFFFF))
                                .border(
                                    width = if (palmReady || critMatch) 1.5.dp else 1.dp,
                                    color = borderColor,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (critMatch) "⚡${card.word.uppercase()}" else card.word.uppercase(),
                                    color = when {
                                        critMatch -> EchoColors.GoldAccent
                                        palmReady -> Color(0xFF6EE7B7)
                                        else -> EchoColors.InkPrimary
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (card.meaningZh.isNotBlank()) {
                                    Text(
                                        text = card.meaningZh,
                                        color = EchoColors.InkSecondary,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            // Slim 18s auto-rotation progress indicator
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color(0x26FFFFFF)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(card.remainingRotateFraction.coerceIn(0.02f, 1f))
                                        .background(if (critMatch) EchoColors.GoldAccent else Color(0xAA38BDF8)),
                                )
                            }
                        }
                    }
                    if (agentHud.wordCards.size < 3 && agentHud.nextCardRefillSec > 0.05f) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x14FFFFFF))
                                .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "⏳ 新词卡 ${String.format("%.1f", agentHud.nextCardRefillSec)}s",
                                color = EchoColors.InkSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Sleek single-row action bar (HP, Score, Multiplier, Stage & Mic live in the fixed Top HUD)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = agentHud.statusBanner.ifBlank { "喊对应首字母新词连击" },
                color = EchoColors.InkSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!agentHud.gameOver && !agentHud.isCountingDown) {
                    EchoSecondaryPill(
                        text = if (agentHud.paused) "▶ 继续" else "⏸ 暂停",
                        active = agentHud.paused,
                        accentColor = Color(0xFF7C3AED),
                        onClick = onTogglePauseAgent,
                    )
                }
                EchoSecondaryPill(
                    text = if (agentHud.gameOver) "🔄 再来一局" else "🔄 重开",
                    active = agentHud.gameOver,
                    accentColor = EchoColors.MintSuccess,
                    onClick = onRestartAgent,
                )
                EchoSecondaryPill(
                    text = "↩ 退出",
                    onClick = if (showExitButton) onExitHome else onExitPlayToHub,
                )
            }
        }
    }

    if (fillContainer) {
        EchoAdaptiveSurface(
            fillContainer = true,
            modifier = Modifier
                .width(860.dp)
                .height(540.dp),
            cornerRadius = 32.dp,
        ) {
            hubBody()
        }
    } else {
        SpatialFollowDockShell {
            agentDockBody()
        }
    }
}

private fun voiceCannonModeAccent(mode: VoiceCannonLaunchMode): Color = when (mode) {
    VoiceCannonLaunchMode.PHRASE -> EchoColors.PineTealAccent
    VoiceCannonLaunchMode.WORD_BY_WORD -> EchoColors.GoldAccent
    VoiceCannonLaunchMode.SOUND_RAPID_LETTERS -> EchoColors.SakuraAccent
    VoiceCannonLaunchMode.WORD_SHATTER -> Color(0xFF0EA5E9)
}

@Composable
private fun VoiceCannonCountChip(
    liveTelemetryFlow: StateFlow<EchoLociStore.VoiceCannonLiveTelemetry>,
    maxBodies: Int,
) {
    val telemetry by liveTelemetryFlow.collectAsState()
    EchoBadgeChip(
        text = "🛸 无重力 ${telemetry.launchedCount}/$maxBodies",
        color = EchoColors.InkSecondary,
        backgroundColor = EchoColors.GlassPillLight,
    )
}

@Composable
private fun VoiceCannonLiveGaugeRow(
    liveTelemetryFlow: StateFlow<EchoLociStore.VoiceCannonLiveTelemetry>,
    isRapidMode: Boolean,
    lastText: String,
    lastScale: Float,
) {
    val telemetry by liveTelemetryFlow.collectAsState()
    val liveNorm = ((telemetry.scale - VoiceLoudnessMapper.MIN_SCALE) /
        (VoiceLoudnessMapper.MAX_SCALE - VoiceLoudnessMapper.MIN_SCALE)).coerceIn(0f, 1f)
    val gaugeColor = when {
        telemetry.scale >= 2.2f -> EchoColors.GoldAccent
        telemetry.scale >= 1.3f -> EchoColors.IceDecay
        else -> EchoColors.MintSuccess
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "🔊 音量大小",
            color = EchoColors.InkMuted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(10.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(EchoColors.GlassPillLight)
                .border(0.75.dp, EchoColors.GlassDivider, RoundedCornerShape(999.dp)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = liveNorm.coerceAtLeast(0.04f))
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(gaugeColor),
            )
        }
        EchoBadgeChip(
            text = "倍率 ${"%.2f".format(telemetry.scale)}x",
            color = gaugeColor,
            backgroundColor = EchoColors.GlassPillLight,
        )
        val badgeText = if (isRapidMode && telemetry.lastRapidLetter.isNotBlank()) {
            telemetry.lastRapidLetter
        } else {
            lastText
        }
        val badgeScale = if (isRapidMode && telemetry.lastRapidLetter.isNotBlank()) {
            telemetry.lastRapidScale
        } else {
            lastScale
        }
        if (badgeText.isNotBlank()) {
            EchoBadgeChip(
                text = "最近: $badgeText (${"%.2f".format(badgeScale)}x)",
                color = EchoColors.GoldAccent,
                backgroundColor = EchoColors.GoldSoftBg,
            )
        }
    }
}

/**
 * Pre-game 3D spatial difficulty selection panel for EchoLoci「单词游戏」.
 * No 3D track or enemy models are spawned until the player chooses a mode and clicks Start.
 */
@Composable
fun VoiceDefenseReadyOverlay(
    state: EchoLociUiState,
    fillContainer: Boolean = false,
    showExitButton: Boolean = true,
    onSelectGameKind: (WordGameKind) -> Unit = {},
    onSelectDuelStartStage: (Int) -> Unit = {},
    onSelectDifficulty: (VoiceDefenseDifficulty) -> Unit,
    onStartGame: () -> Unit,
    onExitHome: () -> Unit,
) {
    val bookTitle = state.currentBookMeta?.title ?: "当前词书"
    val roster = com.echoloci.spatial.game.DuelCharacterRoster.characters
    val selectedStage = state.selectedDuelStartStage.coerceIn(1, roster.size)
    val selectedStageProfile = roster[selectedStage - 1]
    val startAccent = if (selectedStageProfile.isBoss) Color(0xFFE11D48) else EchoColors.PineTealAccent

    fun stageModeLabel(stageNum: Int): String = when {
        stageNum <= 2 -> "纯英文"
        stageNum <= 11 -> "中英混合"
        else -> "全中文"
    }

    val readyBody: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (fillContainer) 24.dp else 20.dp, vertical = if (fillContainer) 16.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    EchoVectorIcon(
                        icon = EchoIcon.VoiceDefense,
                        tint = startAccent,
                        size = 24.dp,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "⚔️ 词咒对决 · 13 关魔导轮战",
                            color = EchoColors.InkPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "1~2 关纯英文入门 → 3~11 关中英进阶 → 12~13 关全中文终极试炼，上下滑动选择对手",
                            color = EchoColors.InkMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                EchoBadgeChip(
                    text = "第${selectedStage}关 · ${stageModeLabel(selectedStage)}",
                    color = startAccent,
                    backgroundColor = startAccent.copy(alpha = 0.16f),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0x420D1426))
                    .border(1.2.dp, EchoColors.GlassDivider, RoundedCornerShape(18.dp))
                    .padding(10.dp),
            ) {
                val ctx = LocalContext.current
                val poseSuffixes = remember {
                    listOf(
                        "idle",
                        "attack",
                        "taunt",
                        "hit",
                        "idle_damaged",
                        "attack_damaged",
                        "hit_damaged",
                        "defeat",
                    )
                }
                val poseIndexById = remember { androidx.compose.runtime.mutableStateMapOf<String, Int>() }
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(4),
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(roster.size, key = { idx -> roster[idx].id }) { idx ->
                        val profile = roster[idx]
                        val stageNum = idx + 1
                        val isSelected = stageNum == selectedStage
                        val accent = if (profile.isBoss) Color(0xFFE11D48) else EchoColors.PineTealAccent
                        val poseIdx = poseIndexById[profile.id] ?: 0
                        val poseSuffix = poseSuffixes[poseIdx % poseSuffixes.size]
                        val portrait by produceState<ImageBitmap?>(
                            initialValue = null,
                            key1 = profile.id,
                            key2 = poseSuffix,
                        ) {
                            value = withContext(Dispatchers.IO) {
                                runCatching {
                                    ctx.assets.open("duel_sprites/${profile.id}_${poseSuffix}.webp").use { stream ->
                                        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                                        BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap()
                                    }
                                }.getOrElse {
                                    runCatching {
                                        ctx.assets.open("duel_sprites/${profile.id}_idle.webp").use { stream ->
                                            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                                            BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap()
                                        }
                                    }.getOrNull()
                                }
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(228.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isSelected) accent.copy(alpha = 0.22f) else Color(0x52141B2D))
                                .border(
                                    width = if (isSelected) 2.2.dp else 1.dp,
                                    color = if (isSelected) accent else EchoColors.GlassDivider,
                                    shape = RoundedCornerShape(16.dp),
                                )
                                .clickable {
                                    if (isSelected) {
                                        poseIndexById[profile.id] = (poseIdx + 1) % poseSuffixes.size
                                    } else {
                                        onSelectDuelStartStage(stageNum)
                                    }
                                }
                                .padding(6.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color(0xFF141E36), Color(0xFF0A0F1D)),
                                        ),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (portrait != null) {
                                    Image(
                                        bitmap = portrait!!,
                                        contentDescription = profile.nameZh,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Text(
                                        text = profile.nameZh,
                                        color = Color(0xFF94A3B8),
                                        fontSize = 13.sp,
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (profile.isBoss) Color(0xDCE11D48) else Color(0xCC1E293B))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = if (profile.isBoss) "👑 第${stageNum}关" else "第${stageNum}关",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(5.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color(0xCC0F172A))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = stageModeLabel(stageNum),
                                        color = Color(0xFF7DD3FC),
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(5.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(accent)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = "✓",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                        )
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier.padding(top = 6.dp, start = 3.dp, end = 3.dp, bottom = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = profile.nameZh,
                                    color = Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = profile.titleZh,
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                EchoBadgeChip(
                    text = "📖 $bookTitle",
                    color = EchoColors.PineTealAccent,
                    backgroundColor = EchoColors.GlassPillLight,
                )
                EchoAccentButton(
                    text = "⚔️ 挑战第${selectedStage}关 · ${selectedStageProfile.nameZh}",
                    accentColor = startAccent,
                    onClick = onStartGame,
                )
            }
        }
    }

    if (fillContainer) {
        EchoAdaptiveSurface(
            fillContainer = true,
            modifier = Modifier
                .width(860.dp)
                .height(540.dp),
            cornerRadius = 32.dp,
        ) {
            readyBody()
        }
    } else {
        EchoGlassPanel(
            modifier = Modifier.width(780.dp),
            cornerRadius = 26.dp,
        ) {
            readyBody()
        }
    }
}

/**
 * Compact 3D Spatial combat HUD & controls for EchoLoci「单词游戏」 (Route 66 3-lane Voice Defense).
 */
@Composable
fun VoiceDefenseBottomOverlay(
    state: EchoLociUiState,
    onStartOrRestart: () -> Unit,
    onChangeDifficulty: () -> Unit,
    onRequestHint: () -> Unit,
    onRecenterArena: () -> Unit,
    onExitHome: () -> Unit,
) {
    val hud = state.voiceDefenseHud
    val activeDiff = hud.difficulty
    val activeTheme = activeDiff.theme
    val liveNorm = ((hud.liveScale - VoiceLoudnessMapper.MIN_SCALE) /
        (VoiceLoudnessMapper.MAX_SCALE - VoiceLoudnessMapper.MIN_SCALE)).coerceIn(0f, 1f)
    val gaugeColor = when {
        hud.liveScale >= VoiceDefenseEngine.CRIT_SCALE_THRESHOLD -> EchoColors.GoldAccent
        hud.liveScale >= 1.25f -> EchoColors.IceDecay
        else -> EchoColors.MintSuccess
    }
    val heartsDisplay = buildString {
        repeat(hud.lives.coerceAtLeast(0)) { append("❤️") }
        repeat((hud.maxLives - hud.lives).coerceAtLeast(0)) { append("🤍") }
    }
    val displayBestScore = maxOf(
        hud.bestScore,
        state.settings.voiceDefenseBestScoreFor(activeDiff),
        hud.score,
    )
    val displayBestWave = maxOf(
        hud.bestWave,
        state.settings.voiceDefenseBestWaveFor(activeDiff),
        hud.wave,
    )
    val highlightNewRecord = hud.isNewRecord && hud.score > 0

    SpatialFollowDockShell {
            // Game Over summary (compact)
            if (hud.phase == VoiceDefensePhase.GAME_OVER) {
                val vocabNames = hud.damagedWords.distinctBy { it.id }
                    .take(4)
                    .joinToString(" · ") { it.word }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x22EF4444))
                        .border(1.dp, Color(0x44EF4444), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (vocabNames.isNotBlank()) {
                            "本局 ${hud.score} 分 · 最高 $displayBestScore · 已收生词：$vocabNames"
                        } else {
                            "本局 ${hud.score} 分 · 最高连击 ${hud.maxCombo} · 历史最高 $displayBestScore"
                        },
                        color = EchoColors.InkPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Sleek single-row action bar (HP, Score, Multiplier, Wave & Mic live in the fixed Top HUD)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hud.isCountingDown) {
                        EchoBadgeChip(
                            text = "⏱ 倒计时 ${hud.countdownNumber}...",
                            color = EchoColors.GoldAccent,
                            backgroundColor = EchoColors.GoldSoftBg,
                        )
                    } else if (hud.gameKind == WordGameKind.DUEL && hud.phase == VoiceDefensePhase.PLAYING) {
                        val timeFrac = if (hud.duelTurnDurationSec > 0f) {
                            (hud.duelTurnTimeLeftSec / hud.duelTurnDurationSec).coerceIn(0f, 1f)
                        } else 0f
                        val urgent = hud.duelTurnTimeLeftSec <= 4.0f
                        val barColor = if (urgent) Color(0xFFEF4444) else EchoColors.PineTealAccent
                        Box(
                            modifier = Modifier
                                .width(110.dp)
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(EchoColors.GlassPillLight),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction = timeFrac.coerceAtLeast(0.02f))
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(barColor),
                            )
                        }
                        Text(
                            text = "⏱ ${"%.1f".format(hud.duelTurnTimeLeftSec)}s",
                            color = if (urgent) Color(0xFFFB7185) else EchoColors.InkPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        Text(
                            text = hud.statusBanner.ifBlank { "开口念出词咒即可攻击" },
                            color = EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EchoSecondaryPill(
                        text = if (hud.phase == VoiceDefensePhase.PLAYING) "🔄 重开" else "▶ 开始",
                        active = hud.phase != VoiceDefensePhase.PLAYING,
                        accentColor = EchoColors.PineTealAccent,
                        onClick = onStartOrRestart,
                    )
                    EchoSecondaryPill(
                        text = "💡 提示",
                        accentColor = EchoColors.MintSuccess,
                        onClick = onRequestHint,
                    )
                    EchoSecondaryPill(
                        text = "↩ 退出",
                        onClick = onExitHome,
                    )
                }
            }
    }
}

/**
 * Classic-mode interleaved 4-choice check modal rendered cleanly during study every 3 words,
 * featuring `看答案` and auto re-queue for missed words.
 */
@Composable
fun ClassicCheckOverlayCard(
    checkState: ClassicCheckState,
    onSelectOption: (Int) -> Unit,
    onRevealAnswer: () -> Unit,
    onSpeakWord: () -> Unit,
    onContinue: () -> Unit,
) {
    val q = checkState.question
    val entry = q.wordEntry
    val answered = q.selectedIndex != null
    val accent = EchoColors.PineTealAccent

    EchoGlassPanel(
        modifier = Modifier.widthIn(min = 520.dp, max = 660.dp),
        cornerRadius = 24.dp,
        containerColor = Color(0xE8101C36),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoBadgeChip(
                    text = "经典模式 · 巩固抽测",
                    color = accent,
                    backgroundColor = EchoColors.PineTealSoftBg,
                )
                EchoSecondaryPill(
                    text = "🔊 听发音",
                    accentColor = accent,
                    onClick = onSpeakWord,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = entry.word,
                    color = EchoColors.InkPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (entry.reading.isNotBlank()) {
                    Text(
                        text = entry.reading,
                        color = accent,
                        fontSize = 14.sp,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                q.options.forEachIndexed { idx, opt ->
                    val isSelected = q.selectedIndex == idx
                    val isCorrect = idx == q.correctIndex
                    val showRight = (answered || checkState.revealAnswer) && isCorrect
                    val showWrong = answered && isSelected && !isCorrect
                    val optColor = when {
                        showRight -> EchoColors.MintSuccess
                        showWrong -> EchoColors.SakuraAccent
                        else -> EchoColors.InkPrimary
                    }
                    EchoGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 14.dp,
                        selected = showRight || showWrong,
                        accentColor = if (showRight) EchoColors.MintSuccess else if (showWrong) EchoColors.SakuraAccent else accent,
                        onClick = { if (!answered) onSelectOption(idx) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${listOf("A", "B", "C", "D").getOrElse(idx) { "${idx + 1}" }}. $opt",
                                color = optColor,
                                fontSize = 14.sp,
                                fontWeight = if (showRight || showWrong) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (showRight) {
                                Text("✓", color = EchoColors.MintSuccess, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            } else if (showWrong) {
                                Text("✕ 稍后再练", color = EchoColors.SakuraAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoSecondaryPill(
                    text = if (checkState.revealAnswer) "答案已标出" else "👁 看答案",
                    active = checkState.revealAnswer,
                    accentColor = EchoColors.GoldAccent,
                    onClick = onRevealAnswer,
                )
                if (answered || checkState.revealAnswer) {
                    EchoAccentButton(
                        text = "继续学习 →",
                        accentColor = accent,
                        compact = true,
                        onClick = onContinue,
                    )
                }
            }
        }
    }
}
