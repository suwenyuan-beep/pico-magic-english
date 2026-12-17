package com.echoloci.spatial.ui.windows

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.spatial.model.AppScreen
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.QuizCountOption
import com.echoloci.spatial.model.QuizMode
import com.echoloci.spatial.model.QuizQuestion
import com.echoloci.spatial.model.QuizScope
import com.echoloci.spatial.model.QuizSessionState
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.echoloci.spatial.ui.theme.CircularProgressRing
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoAdaptiveSurface
import com.echoloci.spatial.ui.theme.EchoBadgeChip
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoGlassCard
import com.echoloci.spatial.ui.theme.EchoPlanarContainerSurface
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlin.math.roundToInt

/**
 * Floating 2D spatial quiz window supporting Meaning Choice (English to Chinese)
 * and Word Choice (Chinese to English) challenges backed by strict FSRS-5 scheduling.
 */
@Composable
fun QuizSubwindow(
    inPlace: Boolean = false,
    fillContainer: Boolean = false,
    onBackHome: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val state by store.state.collectAsState()
    val navigator = LocalSpatialNavigator.current

    val quizState = state.quizState
    val bookMeta = state.currentBookMeta
    val accent = EchoColors.accentFor(false)
    val softAccent = EchoColors.softAccentFor(false)

    LaunchedEffect(state.isLoaded) {
        if (state.isLoaded && quizState.questions.isEmpty() && !quizState.completed) {
            val defaultScope = if (quizState.targetWordIds != null) quizState.scope else QuizScope.LEARNED_WORDS
            store.startQuiz(
                mode = quizState.mode,
                scope = defaultScope,
                countOption = quizState.countOption,
                targetWordIds = quizState.targetWordIds,
            )
        }
    }

    val quizContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "⚡ 词汇测试",
                        color = EchoColors.InkPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (bookMeta != null) {
                        EchoBadgeChip(
                            text = bookMeta.title,
                            color = accent,
                            backgroundColor = softAccent,
                        )
                    }
                    if (!quizState.targetWordIds.isNullOrEmpty()) {
                        EchoBadgeChip(
                            text = "指定词单 ${quizState.targetWordIds.size} 词",
                            color = EchoColors.GoldAccent,
                            backgroundColor = EchoColors.GoldSoftBg,
                        )
                    }
                }

                if (!inPlace) {
                    EchoSecondaryPill(
                        text = "✕ 关闭",
                        onClick = { closeQuizWindow(navigator) },
                    )
                }
            }

            // Row 1: 6 Test Scopes
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(QuizScope.entries) { scopeOption ->
                    EchoSecondaryPill(
                        text = scopeOption.label,
                        active = quizState.targetWordIds == null && quizState.scope == scopeOption,
                        accentColor = EchoColors.GoldAccent,
                        onClick = {
                            store.startQuiz(
                                mode = quizState.mode,
                                scope = scopeOption,
                                countOption = quizState.countOption,
                                targetWordIds = null,
                            )
                        },
                    )
                }
            }

            // Row 2: Mode Tabs + 6 Question Counts
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuizModeTab(
                        label = "英选汉",
                        mode = QuizMode.MEANING_CHOICE,
                        activeMode = quizState.mode,
                        accent = accent,
                        onSelect = {
                            store.startQuiz(
                                mode = QuizMode.MEANING_CHOICE,
                                scope = quizState.scope,
                                countOption = quizState.countOption,
                                targetWordIds = quizState.targetWordIds,
                            )
                        },
                    )
                    QuizModeTab(
                        label = "汉选英",
                        mode = QuizMode.WORD_CHOICE,
                        activeMode = quizState.mode,
                        accent = accent,
                        onSelect = {
                            store.startQuiz(
                                mode = QuizMode.WORD_CHOICE,
                                scope = quizState.scope,
                                countOption = quizState.countOption,
                                targetWordIds = quizState.targetWordIds,
                            )
                        },
                    )
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(QuizCountOption.entries) { countOpt ->
                        EchoSecondaryPill(
                            text = countOpt.label,
                            active = quizState.countOption == countOpt,
                            accentColor = accent,
                            onClick = {
                                store.startQuiz(
                                    mode = quizState.mode,
                                    scope = quizState.scope,
                                    countOption = countOpt,
                                    targetWordIds = quizState.targetWordIds,
                                )
                            },
                        )
                    }
                }
            }

            HorizontalDivider(color = EchoColors.GlassDivider)

            val currentQuestion = quizState.questions.getOrNull(quizState.currentIndex)
            when {
                quizState.completed -> {
                    QuizCompletionView(
                        quizState = quizState,
                        todayReviewed = state.settings.todayReviewedCount,
                        cardsById = state.cardsById,
                        accent = accent,
                        softAccent = softAccent,
                        onSpeakWord = { store.audioEngine.speakWordQuick(it) },
                        onToggleKeyWord = { store.toggleKeyWord(it) },
                        onRestart = {
                            store.startQuiz(
                                mode = quizState.mode,
                                scope = quizState.scope,
                                countOption = quizState.countOption,
                                targetWordIds = quizState.targetWordIds,
                            )
                        },
                        onBackHome = {
                            if (onBackHome != null) {
                                onBackHome()
                            } else {
                                store.navigateTo(AppScreen.HOME)
                                closeQuizWindow(navigator)
                            }
                        },
                    )
                }
                currentQuestion != null -> {
                    QuizQuestionBody(
                        quizState = quizState,
                        question = currentQuestion,
                        isKeyWord = state.cardsById[currentQuestion.wordEntry.id]?.isKeyWord
                            ?: currentQuestion.wordEntry.initialKeyWord,
                        accent = accent,
                        softAccent = softAccent,
                        onSpeakPrompt = { store.audioEngine.speakWordQuick(currentQuestion.wordEntry) },
                        onSelectOption = { idx -> store.answerQuizQuestion(idx) },
                        onRevealAnswer = { store.revealQuizAnswer() },
                        onToggleKeyWord = { store.toggleKeyWord(currentQuestion.wordEntry.id) },
                        onNextQuestion = { store.nextQuizQuestion() },
                    )
                }
                else -> {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "当前「${quizState.scope.label}」暂无可抽测单词",
                                color = EchoColors.InkSecondary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                EchoSecondaryPill(
                                    text = "切换为等待复习",
                                    accentColor = accent,
                                    onClick = {
                                        store.startQuiz(
                                            mode = quizState.mode,
                                            scope = QuizScope.DUE_REVIEW,
                                            countOption = quizState.countOption,
                                        )
                                    },
                                )
                                EchoAccentButton(
                                    text = "从本词书全库抽测",
                                    accentColor = accent,
                                    onClick = {
                                        val fullBookIds = state.currentBookWords.map { it.id }
                                        store.startQuiz(
                                            mode = quizState.mode,
                                            scope = quizState.scope,
                                            countOption = quizState.countOption,
                                            targetWordIds = fullBookIds,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (inPlace) {
        EchoAdaptiveSurface(
            fillContainer = fillContainer,
            modifier = Modifier
                .width(860.dp)
                .height(540.dp),
            cornerRadius = 32.dp,
        ) {
            quizContent()
        }
    } else {
        EchoPlanarContainerSurface {
            quizContent()
        }
    }
}

@Composable
private fun QuizModeTab(
    label: String,
    mode: QuizMode,
    activeMode: QuizMode,
    accent: Color,
    onSelect: () -> Unit,
) {
    EchoSecondaryPill(
        text = label,
        active = activeMode == mode,
        accentColor = accent,
        onClick = onSelect,
    )
}

@Composable
private fun QuizQuestionBody(
    quizState: QuizSessionState,
    question: QuizQuestion,
    isKeyWord: Boolean,
    accent: Color,
    softAccent: Color,
    onSpeakPrompt: () -> Unit,
    onSelectOption: (Int) -> Unit,
    onRevealAnswer: () -> Unit,
    onToggleKeyWord: () -> Unit,
    onNextQuestion: () -> Unit,
) {
    val totalCount = quizState.questions.size.coerceAtLeast(1)
    val answered = question.selectedIndex != null
    val answeredSoFar = quizState.questions.count { it.selectedIndex != null }
    val wrongCount = (answeredSoFar - quizState.correctCount).coerceAtLeast(0)
    val progressTarget = (quizState.currentIndex + if (answered) 1 else 0).toFloat() / totalCount.toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = progressTarget.coerceIn(0f, 1f),
        label = "QuizProgress",
    )
    val entry = question.wordEntry

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Progress + Live Right/Wrong Counters
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "第 ${quizState.currentIndex + 1} / $totalCount 题",
                color = EchoColors.InkSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(EchoColors.GlassDivider),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(animatedProgress)
                        .clip(RoundedCornerShape(50))
                        .background(accent),
                )
            }
            EchoBadgeChip(
                text = "🟢 正确 ${quizState.correctCount}",
                color = EchoColors.MintSuccess,
                backgroundColor = EchoColors.MintSoftBg,
            )
            EchoBadgeChip(
                text = "🔴 错误 $wrongCount",
                color = EchoColors.SakuraAccent,
                backgroundColor = Color(0x1FD94862),
            )
        }

        // Question Prompt Card
        EchoGlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 18.dp,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (question.mode) {
                    QuizMode.MEANING_CHOICE -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "请选择该词汇对应的中文释义",
                                    color = EchoColors.InkMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = entry.word,
                                        color = EchoColors.InkPrimary,
                                        fontSize = 28.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (entry.pos.isNotBlank()) {
                                        EchoBadgeChip(
                                            text = entry.pos,
                                            color = accent,
                                            backgroundColor = softAccent,
                                        )
                                    }
                                }
                                val readingHint = entry.reading.ifBlank { entry.romajiOrSyllables }
                                if (readingHint.isNotBlank()) {
                                    Text(
                                        text = readingHint,
                                        color = EchoColors.InkSecondary,
                                        fontSize = 14.sp,
                                    )
                                }
                            }
                            EchoSecondaryPill(
                                text = "🔊 朗读",
                                accentColor = accent,
                                onClick = onSpeakPrompt,
                            )
                        }
                    }

                    QuizMode.WORD_CHOICE -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "请选择该中文释义对应的英文单词",
                                    color = EchoColors.InkMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = entry.meaningZh.ifBlank { "—" },
                                        color = EchoColors.InkPrimary,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (entry.pos.isNotBlank()) {
                                        EchoBadgeChip(
                                            text = entry.pos,
                                            color = accent,
                                            backgroundColor = softAccent,
                                        )
                                    }
                                }
                                if (answered || quizState.revealedAnswer) {
                                    val phonetic = entry.reading.ifBlank { entry.romajiOrSyllables }
                                    Text(
                                        text = if (phonetic.isNotBlank()) {
                                            "${entry.word}  $phonetic"
                                        } else {
                                            entry.word
                                        },
                                        color = accent,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            if (answered || quizState.revealedAnswer) {
                                EchoSecondaryPill(
                                    text = "🔊 朗读",
                                    accentColor = accent,
                                    onClick = onSpeakPrompt,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4 Option Cards (2x2 Grid)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val labels = listOf("A", "B", "C", "D")
            for (rowIndex in 0 until 2) {
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (colIndex in 0 until 2) {
                        val optionIdx = rowIndex * 2 + colIndex
                        val optionText = question.options.getOrNull(optionIdx)
                        if (optionText != null) {
                            QuizOptionCard(
                                label = labels.getOrElse(optionIdx) { "${optionIdx + 1}" },
                                text = optionText,
                                isSelected = question.selectedIndex == optionIdx,
                                isCorrect = optionIdx == question.correctIndex,
                                hasAnswered = answered,
                                accent = accent,
                                onClick = {
                                    if (!answered) {
                                        onSelectOption(optionIdx)
                                    }
                                },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Bottom Feedback + Action Row
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (answered) {
                val isCorrect = question.selectedIndex == question.correctIndex
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (isCorrect) {
                            "✓ 回答正确！${entry.word}"
                        } else {
                            "正确答案：${question.options.getOrNull(question.correctIndex).orEmpty()}"
                        },
                        color = if (isCorrect) EchoColors.MintSuccess else EchoColors.SakuraAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!isCorrect) {
                        EchoSecondaryPill(
                            text = if (isKeyWord) "⭐ 已标重点" else "⭐ 标为重点",
                            active = isKeyWord,
                            accentColor = EchoColors.GoldAccent,
                            onClick = onToggleKeyWord,
                        )
                    }
                }

                EchoAccentButton(
                    text = if (quizState.currentIndex + 1 < totalCount) "下一题 →" else "完成本轮",
                    accentColor = accent,
                    onClick = onNextQuestion,
                )
            } else {
                Text(
                    text = if (quizState.revealedAnswer) {
                        "👁 参考答案：${entry.word} · ${entry.meaningZh}"
                    } else {
                        "点击选项作答（答题结果将按 FSRS 记忆曲线更新复习进度）"
                    },
                    color = if (quizState.revealedAnswer) EchoColors.GoldAccent else EchoColors.InkMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                EchoSecondaryPill(
                    text = if (quizState.revealedAnswer) "已显示答案" else "👁 看答案",
                    active = quizState.revealedAnswer,
                    accentColor = EchoColors.GoldAccent,
                    onClick = onRevealAnswer,
                )
            }
        }
    }
}

@Composable
private fun QuizOptionCard(
    label: String,
    text: String,
    isSelected: Boolean,
    isCorrect: Boolean,
    hasAnswered: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    val interactionSource = remember { MutableInteractionSource() }

    val highlightColor: Color? = when {
        !hasAnswered -> null
        isCorrect -> EchoColors.MintSuccess
        isSelected -> EchoColors.SakuraAccent
        else -> null
    }

    val cardAlpha = if (hasAnswered && highlightColor == null) 0.62f else 1f
    val borderBrush = if (highlightColor != null) {
        Brush.linearGradient(listOf(highlightColor, highlightColor.copy(alpha = 0.72f)))
    } else {
        Brush.verticalGradient(listOf(EchoColors.GlassRimWhite, EchoColors.GlassRimWhite.copy(alpha = 0.50f)))
    }

    val statusPrefix = when {
        !hasAnswered -> label
        isCorrect -> "✓"
        isSelected -> "✕"
        else -> label
    }

    Box(
        modifier = modifier
            .alpha(cardAlpha)
            .spatialHoverEffect { ctx ->
                scale(if (!hasAnswered && ctx.isActive) 1.02f else 1.0f)
            }
            .clip(shape)
            .background(EchoColors.GlassCardLight)
            .then(
                if (highlightColor != null) {
                    Modifier.background(
                        Brush.verticalGradient(
                            listOf(
                                highlightColor.copy(alpha = 0.16f),
                                highlightColor.copy(alpha = 0.06f),
                            )
                        )
                    )
                } else {
                    Modifier
                }
            )
            .border(
                width = if (highlightColor != null) 2.dp else 1.dp,
                brush = borderBrush,
                shape = shape,
            )
            .clickable(
                enabled = !hasAnswered,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            EchoBadgeChip(
                text = statusPrefix,
                color = highlightColor ?: accent,
                backgroundColor = if (highlightColor != null) {
                    highlightColor.copy(alpha = 0.16f)
                } else {
                    EchoColors.GlassPillLight
                },
            )
            Text(
                text = text,
                color = EchoColors.InkPrimary,
                fontSize = 16.sp,
                fontWeight = if (highlightColor != null) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QuizCompletionView(
    quizState: QuizSessionState,
    todayReviewed: Int,
    cardsById: Map<String, com.echoloci.fsrs.FsrsCardState>,
    accent: Color,
    softAccent: Color,
    onSpeakWord: (WordEntry) -> Unit,
    onToggleKeyWord: (String) -> Unit,
    onRestart: () -> Unit,
    onBackHome: () -> Unit,
) {
    val total = quizState.questions.size.coerceAtLeast(1)
    val accuracy = quizState.correctCount.toFloat() / total.toFloat()
    val accuracyPct = (accuracy * 100f).roundToInt()
    val ringColor = if (accuracy >= 0.7f) EchoColors.MintSuccess else accent
    val missedQuestions = remember(quizState.questions) {
        quizState.questions.filter { it.selectedIndex != null && it.selectedIndex != it.correctIndex }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EchoGlassCard(
            modifier = Modifier.fillMaxWidth().weight(1f),
            cornerRadius = 20.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    CircularProgressRing(
                        progress = accuracy,
                        accentColor = ringColor,
                        centerLabel = "${accuracyPct}%",
                        subLabel = "本轮正确率",
                        size = 132.dp,
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = when {
                                accuracyPct >= 90 -> "太棒了！记忆提取非常稳固 ✨"
                                accuracyPct >= 70 -> "表现出色，FSRS 已自动拉长掌握间隔"
                                else -> "错词已缩短 FSRS 间隔，建议标星巩固"
                            },
                            color = EchoColors.InkPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EchoBadgeChip(
                                text = "答对 ${quizState.correctCount} / ${quizState.questions.size}",
                                color = EchoColors.MintSuccess,
                                backgroundColor = EchoColors.MintSoftBg,
                            )
                            EchoBadgeChip(
                                text = quizModeLabel(quizState.mode),
                                color = accent,
                                backgroundColor = softAccent,
                            )
                            EchoBadgeChip(
                                text = "今日巩固 $todayReviewed 次",
                                color = EchoColors.IceDecay,
                                backgroundColor = EchoColors.IceSoftBg,
                            )
                        }
                    }
                }

                if (missedQuestions.isNotEmpty()) {
                    HorizontalDivider(color = EchoColors.GlassDivider)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "本轮错词速览 (${missedQuestions.size})",
                            color = EchoColors.InkSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(missedQuestions, key = { it.wordEntry.id }) { missed ->
                                val w = missed.wordEntry
                                val isKey = cardsById[w.id]?.isKeyWord ?: w.initialKeyWord
                                EchoGlassCard(cornerRadius = 14.dp) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column {
                                            Text(
                                                text = w.word,
                                                color = EchoColors.InkPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = w.meaningZh,
                                                color = EchoColors.InkSecondary,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        EchoSecondaryPill(
                                            text = "🔊",
                                            accentColor = accent,
                                            onClick = { onSpeakWord(w) },
                                        )
                                        EchoSecondaryPill(
                                            text = if (isKey) "⭐" else "☆",
                                            active = isKey,
                                            accentColor = EchoColors.GoldAccent,
                                            onClick = { onToggleKeyWord(w.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoSecondaryPill(
                text = "返回主页",
                onClick = onBackHome,
            )
            EchoAccentButton(
                text = "⚡ 再来一轮",
                accentColor = accent,
                onClick = onRestart,
            )
        }
    }
}

private fun quizModeLabel(mode: QuizMode): String = when (mode) {
    QuizMode.MEANING_CHOICE -> "英选汉"
    QuizMode.WORD_CHOICE -> "汉选英"
}

private fun closeQuizWindow(navigator: SpatialNavigator) {
    runCatching { navigator.closeWindowContainer(EchoWindows.QUIZ, "single") }
    runCatching { navigator.closeWindowContainer(EchoWindows.QUIZ) }
    runCatching { navigator.closeWindowContainer() }
}
