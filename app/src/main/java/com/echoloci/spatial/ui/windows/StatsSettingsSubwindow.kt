package com.echoloci.spatial.ui.windows

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.ForecastDay
import com.echoloci.spatial.audio.SpeechLang
import com.echoloci.spatial.audio.VoicePackInfo
import com.echoloci.spatial.model.AutoAdvanceMode
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.REVIEW_GROUP_SIZE_OPTIONS
import com.echoloci.spatial.model.STUDY_GROUP_SIZE_OPTIONS
import com.echoloci.spatial.model.ShadowingFontStyle
import com.echoloci.spatial.model.ShadowingTextColor
import com.echoloci.spatial.model.ShadowingTextDisplayMode
import com.echoloci.spatial.model.StudyEnvironment
import com.echoloci.spatial.model.WordPackMeta
import com.echoloci.spatial.model.normalizeReviewGroupSize
import com.echoloci.spatial.model.normalizeStudyGroupSize
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoBadgeChip
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoGlassCard
import com.echoloci.spatial.ui.theme.EchoPlanarContainerSurface
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.SwitchDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/**
 * Display mode for [StatsSettingsSubwindow], allowing Learning Statistics and App Settings
 * to render as two dedicated full-panel screens inside the Home frame.
 */
enum class StatsSettingsMode {
    STATS_ONLY,
    SETTINGS_ONLY,
    COMBINED,
}

/**
 * Floating 2D spatial subwindow showing FSRS 7-day forecast, per-book mastery progress,
 * shadowing & audio preferences, and a quick onboarding demo reset button.
 */
@Composable
fun StatsSettingsSubwindow(
    mode: StatsSettingsMode = StatsSettingsMode.COMBINED,
    onClose: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val state by store.state.collectAsState()
    val navigator = LocalSpatialNavigator.current

    val settings = state.settings
    val accent = EchoColors.accentFor(false)
    val softAccent = EchoColors.softAccentFor(false)

    val totalWords = state.books.sumOf { it.totalWords }.coerceAtLeast(state.allWordsById.size).coerceAtLeast(1)
    val totalMastered = remember(state.cardsById) {
        state.cardsById.values.count { it.state == CardState.MASTERED }
    }
    val forecastDays = remember(state.cardsById) {
        store.getForecast7Days()
    }

    EchoPlanarContainerSurface {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val headerTitle = when (mode) {
                        StatsSettingsMode.STATS_ONLY -> "📊 学习统计"
                        StatsSettingsMode.SETTINGS_ONLY -> "⚙️ 学习与空间偏好设置"
                        StatsSettingsMode.COMBINED -> "📊 学习统计与空间偏好设置"
                    }
                    Text(
                        text = headerTitle,
                        color = EchoColors.InkPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (mode != StatsSettingsMode.SETTINGS_ONLY) {
                        EchoBadgeChip(
                            text = "FSRS-5 记忆引擎",
                            color = accent,
                            backgroundColor = softAccent,
                        )
                    }
                }

                if (mode == StatsSettingsMode.COMBINED) {
                    EchoSecondaryPill(
                        text = "✕ 关闭",
                        onClick = {
                            if (onClose != null) {
                                onClose()
                            } else {
                                closeStatsWindow(navigator)
                            }
                        },
                    )
                }
            }

            HorizontalDivider(color = EchoColors.GlassDivider)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (mode != StatsSettingsMode.SETTINGS_ONLY) {
                    // Top Summary Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SummaryMetricCard(
                            label = "连续打卡",
                            value = "${settings.streakDays} 天",
                            accent = EchoColors.GoldAccent,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryMetricCard(
                            label = "今日记住",
                            value = "${settings.todayRememberedCount} / ${settings.dailyGoal}",
                            accent = EchoColors.MintSuccess,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryMetricCard(
                            label = "今日复习",
                            value = "${settings.todayReviewedCount} 次",
                            accent = EchoColors.IceDecay,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryMetricCard(
                            label = "全库已掌握",
                            value = "$totalMastered / $totalWords",
                            accent = EchoColors.SakuraAccent,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // 30-Day Learning Trend + Check-in Calendar Heatmap
                    TrendAndHeatmapCard(
                        history = settings.dailyStudyHistory,
                        lastCheckInDate = settings.lastCheckInDate,
                        todayNewCount = settings.todayNewCount,
                        todayReviewedCount = settings.todayReviewedCount,
                        accent = accent,
                        softAccent = softAccent,
                    )

                    // 7-Day FSRS Review Forecast
                    Forecast7DaysCard(
                        forecast = forecastDays,
                        accent = accent,
                        softAccent = softAccent,
                    )

                    // Per-Book Mastery Progress across all 3 books
                    PerBookProgressCard(
                        books = state.books,
                        wordsByBook = state.wordsByBook,
                        cardsById = state.cardsById,
                        activeBookId = settings.selectedBookId,
                        totalWordsFallback = totalWords,
                    )
                }

                if (mode != StatsSettingsMode.STATS_ONLY) {
                    // Settings Section
                    SettingsPanelCard(
                        dailyGoal = settings.dailyGoal,
                        wordsPerSession = normalizeStudyGroupSize(settings.wordsPerSession),
                        reviewGroupSize = normalizeReviewGroupSize(settings.reviewGroupSize),
                        classicStudyMode = settings.classicStudyMode,
                        shuffleStudyOrder = settings.shuffleStudyOrder,
                        prioritizeMyVocab = settings.prioritizeMyVocab,
                        pauseSeconds = settings.pauseSeconds,
                        playbackSpeed = settings.playbackSpeed,
                        autoAdvanceMode = settings.autoAdvanceMode,
                        shadowingTextMode = settings.shadowingTextMode,
                        shadowingFontStyle = settings.shadowingFontStyle,
                        shadowingTextColor = settings.shadowingTextColor,
                        shadowingEnvironment = settings.shadowingEnvironment,
                        enableSpatialSpeech = settings.enableSpatialSpeech,
                        enableSpatialChimes = settings.enableSpatialChimes,
                        showPalaceNotesAlways = settings.showPalaceNotesAlways,
                        availableVoices = state.availableVoices,
                        selectedEnVoiceId = settings.selectedEnVoiceId,
                        selectedZhVoiceId = settings.selectedZhVoiceId,
                        enableDualVoiceAlternation = settings.enableDualVoiceAlternation,
                        accent = accent,
                        onDailyGoalChange = { store.updateSettings(dailyGoal = it) },
                        onWordsPerSessionChange = { store.updateSettings(wordsPerSession = it) },
                        onReviewGroupSizeChange = { store.updateSettings(reviewGroupSize = it) },
                        onClassicStudyModeChange = { store.updateSettings(classicStudyMode = it) },
                        onShuffleStudyOrderChange = { store.updateSettings(shuffleStudyOrder = it) },
                        onPrioritizeMyVocabChange = { store.updateSettings(prioritizeMyVocab = it) },
                        onPauseSecondsChange = { store.updateSettings(pauseSeconds = it) },
                        onPlaybackSpeedChange = { store.updateSettings(playbackSpeed = it) },
                        onAutoAdvanceModeChange = { store.updateSettings(autoAdvanceMode = it) },
                        onShadowingTextModeChange = { store.updateSettings(shadowingTextMode = it) },
                        onShadowingFontStyleChange = { store.updateSettings(shadowingFontStyle = it) },
                        onShadowingTextColorChange = { store.updateSettings(shadowingTextColor = it) },
                        onStudyEnvironmentChange = { store.selectStudyEnvironment(it) },
                        onSpatialSpeechChange = { store.updateSettings(enableSpatialSpeech = it) },
                        onSpatialChimesChange = { store.updateSettings(enableSpatialChimes = it) },
                        onShowPalaceNotesAlwaysChange = { store.updateSettings(showPalaceNotesAlways = it) },
                        onSelectEnVoice = { store.setSelectedEnVoice(it) },
                        onSelectZhVoice = { store.setSelectedZhVoice(it) },
                        onDualVoiceAlternationChange = {
                            store.updateSettings(enableDualVoiceAlternation = it)
                        },
                        onRestartOnboarding = {
                            store.restartOnboardingWelcome()
                            onClose?.invoke() ?: closeStatsWindow(navigator)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryMetricCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    EchoGlassCard(
        modifier = modifier,
        cornerRadius = 16.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                color = EchoColors.InkMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = value,
                color = accent,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TrendAndHeatmapCard(
    history: Map<String, Int>,
    lastCheckInDate: String,
    todayNewCount: Int,
    todayReviewedCount: Int,
    accent: Color,
    softAccent: Color,
) {
    val today = remember { LocalDate.now() }
    val todayKey = today.toString()
    val mergedHistory = remember(history, todayKey, todayNewCount, todayReviewedCount) {
        val m = HashMap(history)
        val liveToday = maxOf(m[todayKey] ?: 0, todayNewCount + todayReviewedCount)
        if (liveToday > 0) m[todayKey] = liveToday
        m
    }
    val days30 = remember(today, mergedHistory) {
        (29 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            d to (mergedHistory[d.toString()] ?: 0)
        }
    }
    val total30Days = remember(days30) { days30.sumOf { it.second } }
    val maxDayCount = remember(days30) { maxOf(1, days30.maxOfOrNull { it.second } ?: 1) }

    val yearMonth = remember(today) { YearMonth.from(today) }
    val daysInMonth = yearMonth.lengthOfMonth()
    val firstDayOffset = remember(yearMonth) { yearMonth.atDay(1).dayOfWeek.value - 1 } // Mon=0

    EchoGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "📈 近 30 天学习趋势 & 本月打卡热力图",
                    color = EchoColors.InkPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                EchoBadgeChip(
                    text = "30日累计 $total30Days 次巩固",
                    color = accent,
                    backgroundColor = softAccent,
                )
            }

            // 30-day vertical trend bars
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp),
            ) {
                val n = days30.size.coerceAtLeast(1)
                val gap = 4.dp.toPx()
                val barW = ((size.width - gap * (n - 1)) / n.toFloat()).coerceAtLeast(3.dp.toPx())
                val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                days30.forEachIndexed { idx, (_, count) ->
                    val x = idx * (barW + gap)
                    drawRoundRect(
                        color = Color(0x1418212F),
                        topLeft = Offset(x, 0f),
                        size = Size(barW, size.height),
                        cornerRadius = radius,
                    )
                    if (count > 0) {
                        val ratio = count.toFloat() / maxDayCount.toFloat()
                        val h = (size.height * ratio).coerceIn(6.dp.toPx(), size.height)
                        val c = if (idx == n - 1) EchoColors.MintSuccess else accent
                        drawRoundRect(
                            color = c,
                            topLeft = Offset(x, size.height - h),
                            size = Size(barW, h),
                            cornerRadius = radius,
                        )
                    }
                }
            }

            HorizontalDivider(color = EchoColors.GlassDivider)

            // Calendar check-in heatmap for current month
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = "${yearMonth.year}年${yearMonth.monthValue}月 · 打卡日历",
                    color = EchoColors.InkSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                val cells = buildList<Int?> {
                    repeat(firstDayOffset) { add(null) }
                    for (d in 1..daysInMonth) add(d)
                    while (size % 7 != 0) add(null)
                }
                cells.chunked(7).forEach { week ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        week.forEach { dayNum ->
                            if (dayNum == null) {
                                Spacer(modifier = Modifier.weight(1f).height(22.dp))
                            } else {
                                val dateStr = yearMonth.atDay(dayNum).toString()
                                val count = mergedHistory[dateStr] ?: 0
                                val isChecked = dateStr == lastCheckInDate || count > 0
                                val bg = when {
                                    count >= 25 -> EchoColors.MintSuccess
                                    count >= 10 -> EchoColors.MintSuccess.copy(alpha = 0.65f)
                                    isChecked -> EchoColors.MintSuccess.copy(alpha = 0.35f)
                                    else -> Color(0x1418212F)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(bg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "$dayNum",
                                        color = if (count >= 10) Color.White else EchoColors.InkPrimary,
                                        fontSize = 10.sp,
                                        fontWeight = if (dateStr == todayKey) FontWeight.Bold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Forecast7DaysCard(
    forecast: List<ForecastDay>,
    accent: Color,
    softAccent: Color,
) {
    val totalForecast = remember(forecast) { forecast.sumOf { it.dueCount } }
    val maxDue = remember(forecast) { maxOf(1, forecast.maxOfOrNull { it.dueCount } ?: 1) }

    EchoGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "📅 未来 7 日 FSRS 复习负荷预测",
                    color = EchoColors.InkPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                EchoBadgeChip(
                    text = "共 $totalForecast 词到期",
                    color = accent,
                    backgroundColor = softAccent,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().height(124.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                forecast.forEach { day ->
                    val fraction = day.dueCount.toFloat() / maxDue.toFloat()
                    val barColor = if (day.dayOffset == 0) accent else EchoColors.IceDecay
                    val dayLabel = when (day.dayOffset) {
                        0 -> "今天"
                        1 -> "明天"
                        else -> "+${day.dayOffset}日"
                    }
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        Text(
                            text = "${day.dueCount}",
                            color = if (day.dueCount > 0) EchoColors.InkPrimary else EchoColors.InkMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth(0.56f)
                                .weight(1f),
                        ) {
                            val radius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                            drawRoundRect(
                                color = Color(0x1618212F),
                                topLeft = Offset.Zero,
                                size = size,
                                cornerRadius = radius,
                            )
                            val minHeight = if (day.dueCount > 0) 10.dp.toPx() else 4.dp.toPx()
                            val barHeight = (size.height * fraction).coerceIn(minHeight, size.height)
                            val activeColor = if (day.dueCount > 0) {
                                barColor
                            } else {
                                barColor.copy(alpha = 0.25f)
                            }
                            drawRoundRect(
                                color = activeColor,
                                topLeft = Offset(0f, size.height - barHeight),
                                size = Size(size.width, barHeight),
                                cornerRadius = radius,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = dayLabel,
                            color = if (day.dayOffset == 0) EchoColors.InkPrimary else EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (day.dayOffset == 0) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PerBookProgressCard(
    books: List<WordPackMeta>,
    wordsByBook: Map<String, List<com.echoloci.spatial.model.WordEntry>>,
    cardsById: Map<String, com.echoloci.fsrs.FsrsCardState>,
    activeBookId: String,
    totalWordsFallback: Int,
) {
    EchoGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "📚 全书库掌握进度（${books.size} 本核心词书）",
                    color = EchoColors.InkPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "共 $totalWordsFallback 词",
                    color = EchoColors.InkMuted,
                    fontSize = 12.sp,
                )
            }

            books.forEach { book ->
                val bookWords = wordsByBook[book.bookId].orEmpty()
                val displayTotal = if (bookWords.isNotEmpty()) bookWords.size else book.totalWords
                val total = displayTotal.coerceAtLeast(1)
                val prefix = "${book.bookId}_"
                val mastered = if (bookWords.isNotEmpty()) {
                    bookWords.count { cardsById[it.id]?.state == CardState.MASTERED }
                } else {
                    cardsById.entries.count { (id, c) ->
                        id.startsWith(prefix) && c.state == CardState.MASTERED
                    }
                }
                val inProgress = if (bookWords.isNotEmpty()) {
                    bookWords.count {
                        val s = cardsById[it.id]?.state
                        s != null && s != CardState.NEW && s != CardState.MASTERED
                    }
                } else {
                    cardsById.entries.count { (id, c) ->
                        id.startsWith(prefix) && c.state != CardState.NEW && c.state != CardState.MASTERED
                    }
                }
                val fraction = (mastered.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                val bookColor = parseBookAccent(book.accentHex)
                val isCurrent = book.bookId == activeBookId

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = book.title,
                                color = EchoColors.InkPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            )
                            if (isCurrent) {
                                EchoBadgeChip(
                                    text = "当前在学",
                                    color = bookColor,
                                    backgroundColor = bookColor.copy(alpha = 0.14f),
                                )
                            }
                        }
                        Text(
                            text = if (inProgress > 0) {
                                "$mastered / $displayTotal · 学习中 $inProgress"
                            } else {
                                "$mastered / $displayTotal"
                            },
                            color = EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x1818212F)),
                    ) {
                        if (fraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction)
                                    .clip(RoundedCornerShape(50))
                                    .background(bookColor),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPanelCard(
    dailyGoal: Int,
    wordsPerSession: Int,
    reviewGroupSize: Int,
    classicStudyMode: Boolean,
    shuffleStudyOrder: Boolean,
    prioritizeMyVocab: Boolean,
    pauseSeconds: Float,
    playbackSpeed: Float,
    autoAdvanceMode: AutoAdvanceMode,
    shadowingTextMode: ShadowingTextDisplayMode,
    shadowingFontStyle: ShadowingFontStyle,
    shadowingTextColor: ShadowingTextColor,
    shadowingEnvironment: StudyEnvironment,
    enableSpatialSpeech: Boolean,
    enableSpatialChimes: Boolean,
    showPalaceNotesAlways: Boolean,
    availableVoices: List<VoicePackInfo>,
    selectedEnVoiceId: String,
    selectedZhVoiceId: String,
    enableDualVoiceAlternation: Boolean,
    accent: Color,
    onDailyGoalChange: (Int) -> Unit,
    onWordsPerSessionChange: (Int) -> Unit,
    onReviewGroupSizeChange: (Int) -> Unit,
    onClassicStudyModeChange: (Boolean) -> Unit,
    onShuffleStudyOrderChange: (Boolean) -> Unit,
    onPrioritizeMyVocabChange: (Boolean) -> Unit,
    onPauseSecondsChange: (Float) -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onAutoAdvanceModeChange: (AutoAdvanceMode) -> Unit,
    onShadowingTextModeChange: (ShadowingTextDisplayMode) -> Unit,
    onShadowingFontStyleChange: (ShadowingFontStyle) -> Unit,
    onShadowingTextColorChange: (ShadowingTextColor) -> Unit,
    onStudyEnvironmentChange: (StudyEnvironment) -> Unit,
    onSpatialSpeechChange: (Boolean) -> Unit,
    onSpatialChimesChange: (Boolean) -> Unit,
    onShowPalaceNotesAlwaysChange: (Boolean) -> Unit,
    onSelectEnVoice: (String) -> Unit,
    onSelectZhVoice: (String) -> Unit,
    onDualVoiceAlternationChange: (Boolean) -> Unit,
    onRestartOnboarding: () -> Unit,
) {
    EchoGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "⚙️ 学习组量与空间偏好设置",
                color = EchoColors.InkPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )

            // Daily Goal
            SettingPillRow(
                label = "每日学习目标",
                options = listOf(10, 20, 30, 50),
                isSelected = { dailyGoal == it },
                formatLabel = { "$it 词/日" },
                accent = accent,
                onSelect = onDailyGoalChange,
            )

            // Study Group Size: 5, 10, 15, 20, 30
            SettingPillRow(
                label = "每组学习词量",
                options = STUDY_GROUP_SIZE_OPTIONS,
                isSelected = { wordsPerSession == it },
                formatLabel = { "$it 词" },
                accent = accent,
                onSelect = onWordsPerSessionChange,
            )

            // Review Group Size: 10, 20, 30, 50
            SettingPillRow(
                label = "每组复习词数",
                options = REVIEW_GROUP_SIZE_OPTIONS,
                isSelected = { reviewGroupSize == it },
                formatLabel = { "$it 词" },
                accent = EchoColors.IceDecay,
                onSelect = onReviewGroupSizeChange,
            )

            // Classic vs Normal Mode
            SettingPillRow(
                label = "背词强化模式",
                options = listOf(true, false),
                isSelected = { classicStudyMode == it },
                formatLabel = { if (it) "经典模式 (穿插抽测)" else "普通模式" },
                accent = accent,
                onSelect = onClassicStudyModeChange,
            )

            // Fixed Shuffled vs Sequential Word Order
            SettingPillRow(
                label = "出词顺序",
                options = listOf(true, false),
                isSelected = { shuffleStudyOrder == it },
                formatLabel = { if (it) "乱序学习 (固定乱序)" else "顺序学习 (A-Z)" },
                accent = accent,
                onSelect = onShuffleStudyOrderChange,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "我的生词优先背",
                        color = EchoColors.InkPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "开启后，开始学习时将生词本中的词汇置顶优先排入队列",
                        color = EchoColors.InkMuted,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = prioritizeMyVocab,
                    onCheckedChange = onPrioritizeMyVocabChange,
                    colors = SwitchDefaults.switchColors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = EchoColors.GoldAccent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0x3618212F),
                    ),
                )
            }

            // Shadowing Pause Duration
            SettingPillRow(
                label = "跟读留白间隔",
                options = listOf(0.8f, 1.0f, 1.5f, 2.0f),
                isSelected = { abs(pauseSeconds - it) < 0.05f },
                formatLabel = { "${it}s" },
                accent = accent,
                onSelect = onPauseSecondsChange,
            )

            // Speech Speed
            SettingPillRow(
                label = "外语朗读语速",
                options = listOf(0.8f, 1.0f, 1.2f),
                isSelected = { abs(playbackSpeed - it) < 0.05f },
                formatLabel = { "${it}x" },
                accent = accent,
                onSelect = onPlaybackSpeedChange,
            )

            // Pre-rendered multi-voice packs
            val enVoices = remember(availableVoices) {
                availableVoices.filter { it.lang == SpeechLang.EN }
            }
            val zhVoices = remember(availableVoices) {
                availableVoices.filter { it.lang == SpeechLang.ZH }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "🎙️ 语音音色",
                    color = EchoColors.InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (enVoices.isNotEmpty()) {
                    val activeEnId = selectedEnVoiceId.ifBlank { enVoices.first().id }
                    SettingPillRow(
                        label = "英文音色",
                        options = enVoices,
                        isSelected = { it.id == activeEnId },
                        formatLabel = { it.displayName },
                        accent = accent,
                        onSelect = { onSelectEnVoice(it.id) },
                    )
                }
                if (zhVoices.size > 1) {
                    val activeZhId = selectedZhVoiceId.ifBlank { zhVoices.first().id }
                    SettingPillRow(
                        label = "中文音色",
                        options = zhVoices,
                        isSelected = { it.id == activeZhId },
                        formatLabel = { it.displayName },
                        accent = accent,
                        onSelect = { onSelectZhVoice(it.id) },
                    )
                } else if (zhVoices.size == 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "中文音色",
                            color = EchoColors.InkMuted,
                            fontSize = 13.sp,
                        )
                        EchoBadgeChip(
                            text = zhVoices.first().displayName,
                            color = accent,
                            backgroundColor = Color(0x162B6CB0),
                        )
                    }
                }
                if (enVoices.isEmpty() && zhVoices.isEmpty()) {
                    Text(
                        text = "未检测到 .elap 音色包（放入 audio_packs 目录后自动启用）",
                        color = EchoColors.InkMuted,
                        fontSize = 12.sp,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "🔀 双声交替记忆（HVPT）",
                            color = EchoColors.InkPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "跟读多遍单词或例句时自动轮换多套英文音色，强化不同声线下的听力辨识与长期记忆",
                            color = EchoColors.InkMuted,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = enableDualVoiceAlternation,
                        onCheckedChange = onDualVoiceAlternationChange,
                        colors = SwitchDefaults.switchColors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = accent,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color(0x3618212F),
                        ),
                    )
                }
            }

            // Auto-advance cycle
            SettingPillRow(
                label = "读完自动切换",
                options = AutoAdvanceMode.entries,
                isSelected = { autoAdvanceMode == it },
                formatLabel = { mode ->
                    when (mode) {
                        AutoAdvanceMode.IMMEDIATE_1S -> "⏭ 1秒"
                        AutoAdvanceMode.DELAY_5S -> "5秒"
                        AutoAdvanceMode.DELAY_10S -> "10秒"
                        AutoAdvanceMode.MANUAL -> "✋ 手动"
                    }
                },
                accent = accent,
                onSelect = onAutoAdvanceModeChange,
            )

            // 3D Word display style
            SettingPillRow(
                label = "单词显示样式",
                options = ShadowingTextDisplayMode.entries,
                isSelected = { shadowingTextMode == it },
                formatLabel = { "${it.badgeIcon} ${it.shortLabel}" },
                accent = accent,
                onSelect = onShadowingTextModeChange,
            )

            // 3D Word typeface style
            SettingPillRow(
                label = "学习 3D 字体",
                options = ShadowingFontStyle.entries,
                isSelected = { shadowingFontStyle == it },
                formatLabel = { it.label },
                accent = accent,
                onSelect = onShadowingFontStyleChange,
            )

            // 3D Word metallic PBR color presets
            SettingPillRow(
                label = "学习 3D 金属配色",
                options = ShadowingTextColor.entries,
                isSelected = { shadowingTextColor == it },
                formatLabel = { if (it.isRandom) "🌈 ${it.label}" else it.label },
                accent = accent,
                onSelect = onShadowingTextColorChange,
            )

            HorizontalDivider(color = EchoColors.GlassDivider)

            // Switches
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "🔊 空间音频（3D 词体 & 记忆宫殿锚点定向发声）",
                        color = EchoColors.InkPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "开启后，跟读立体字、空中弹幕与记忆宫殿固定便签都将通过 PICO 对象声场从其所在 3D 方位发声",
                        color = EchoColors.InkMuted,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = enableSpatialSpeech,
                    onCheckedChange = onSpatialSpeechChange,
                    colors = SwitchDefaults.switchColors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = accent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0x3618212F),
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "空间音效与吸收/毕业和弦",
                        color = EchoColors.InkPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "记住词汇、记忆宫殿消融毕业及无重力碰撞时播放 3D 提示音",
                        color = EchoColors.InkMuted,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = enableSpatialChimes,
                    onCheckedChange = onSpatialChimesChange,
                    colors = SwitchDefaults.switchColors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = EchoColors.MintSuccess,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0x3618212F),
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "在主界面/跟读常驻显示现实房间便签",
                        color = EchoColors.InkPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "开启后，在主界面与跟读模式下也能环顾浏览现实家房间中固定的便签；虚拟房间便签仍仅在记忆宫殿中按房间展示",
                        color = EchoColors.InkMuted,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = showPalaceNotesAlways,
                    onCheckedChange = onShowPalaceNotesAlwaysChange,
                    colors = SwitchDefaults.switchColors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = EchoColors.GoldAccent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0x3618212F),
                    ),
                )
            }
        }
    }
}

@Composable
private fun <T> SettingPillRow(
    label: String,
    options: List<T>,
    isSelected: (T) -> Boolean,
    formatLabel: (T) -> String,
    accent: Color,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = EchoColors.InkPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { option ->
                EchoSecondaryPill(
                    text = formatLabel(option),
                    active = isSelected(option),
                    accentColor = accent,
                    onClick = { onSelect(option) },
                )
            }
        }
    }
}

private fun parseBookAccent(hex: String): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrElse {
        EchoColors.accentFor(false)
    }
}

private fun closeStatsWindow(navigator: SpatialNavigator) {
    runCatching { navigator.closeWindowContainer(EchoWindows.STATS, "single") }
    runCatching { navigator.closeWindowContainer(EchoWindows.STATS) }
    runCatching { navigator.closeWindowContainer() }
}
