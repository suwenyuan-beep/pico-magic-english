package com.echoloci.spatial.ui.stage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.SessionConfig
import com.echoloci.fsrs.StudyScope
import com.echoloci.spatial.R
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.REVIEW_GROUP_SIZE_OPTIONS
import com.echoloci.spatial.model.STUDY_GROUP_SIZE_OPTIONS
import com.echoloci.spatial.model.WordPackMeta
import com.echoloci.spatial.model.normalizeReviewGroupSize
import com.echoloci.spatial.model.normalizeStudyGroupSize
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoBadgeChip
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoGlassCard
import com.echoloci.spatial.ui.theme.EchoGlassPanel
import com.echoloci.spatial.ui.theme.EchoPlanarContainerSurface
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

/**
 * Non-skippable 3D magic grimoire opening splash screen for first launch.
 * Plays the full ~3.4s book-opening & 3D word-burst ritual before advancing.
 */
@Composable
fun WelcomeFirstOverlay(
    onStartClick: () -> Unit,
) {
    EchoSpatialSplashScreen(
        isReturning = false,
        onFinish = onStartClick,
    )
}

/**
 * Non-skippable 3D magic grimoire opening splash screen for returning learners.
 * Plays the full ~3.4s book-opening & 3D word-burst ritual before advancing.
 */
@Composable
fun WelcomeBackOverlay(
    onContinue: () -> Unit,
) {
    EchoSpatialSplashScreen(
        isReturning = true,
        onFinish = onContinue,
    )
}

@Composable
private fun EchoSpatialSplashScreen(
    isReturning: Boolean,
    onFinish: () -> Unit,
) {
    val latestOnFinish by rememberUpdatedState(onFinish)
    val enterAlpha = remember { Animatable(0f) }
    val bloomIntensity = remember { Animatable(0f) }
    val loadProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            enterAlpha.animateTo(1f, tween(durationMillis = 480, easing = FastOutSlowInEasing))
        }
        launch {
            delay(620L)
            bloomIntensity.animateTo(1f, tween(durationMillis = 680, easing = FastOutSlowInEasing))
            bloomIntensity.animateTo(0.55f, tween(durationMillis = 900, easing = FastOutSlowInEasing))
        }
        loadProgress.animateTo(1f, tween(durationMillis = 4100, easing = LinearEasing))
        delay(100L)
        latestOnFinish()
    }

    val containerShape = RoundedCornerShape(28.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(containerShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF050916),
                        Color(0xFF0B1328),
                        Color(0xFF060A18),
                    ),
                ),
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0x55F5D993),
                        Color(0x2293C5FD),
                        Color(0x44D4A548),
                    ),
                ),
                shape = containerShape,
            ),
    ) {
        // Bespoke arcane library backdrop framing the floating 3D magic grimoire in the center
        Image(
            painter = painterResource(id = R.drawable.bg_magic_splash_library),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (0.86f * enterAlpha.value).coerceIn(0f, 0.88f) },
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x55040814),
                            Color(0x28081024),
                            Color(0xB8050916),
                        ),
                    ),
                ),
        )

        // Minimalist nocturnal starfield & soft synchronized golden aura behind the 3D grimoire
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val bookCenter = Offset(w * 0.5f, h * 0.42f)
            val bloom = bloomIntensity.value

            // Deep sapphire-gold radial aura behind the 3D book & bursting words
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFF6D780).copy(alpha = 0.08f + 0.16f * bloom),
                        Color(0xFF4F7AD8).copy(alpha = 0.08f + 0.06f * bloom),
                        Color.Transparent,
                    ),
                    center = bookCenter,
                    radius = w * (0.36f + 0.10f * bloom),
                ),
                radius = w * (0.36f + 0.10f * bloom),
                center = bookCenter,
            )

            // Delicate concentric arcane astrolabe rings in the deep background
            val ringAlpha = (0.08f + 0.08f * bloom) * enterAlpha.value
            drawCircle(
                color = Color(0xFFF3D58D).copy(alpha = ringAlpha),
                radius = h * 0.34f,
                center = bookCenter,
                style = Stroke(width = 1.2f),
            )
            drawCircle(
                color = Color(0xFFC8DCFF).copy(alpha = ringAlpha * 0.65f),
                radius = h * 0.44f,
                center = bookCenter,
                style = Stroke(width = 0.9f),
            )

            // Crisp deterministic starlight specks
            val starCoords = arrayOf(
                0.08f to 0.14f, 0.15f to 0.31f, 0.22f to 0.11f, 0.31f to 0.22f,
                0.71f to 0.15f, 0.82f to 0.24f, 0.90f to 0.12f, 0.87f to 0.38f,
                0.11f to 0.68f, 0.18f to 0.82f, 0.29f to 0.74f, 0.76f to 0.79f,
                0.86f to 0.66f, 0.92f to 0.81f, 0.42f to 0.09f, 0.59f to 0.08f,
                0.06f to 0.48f, 0.94f to 0.51f, 0.37f to 0.86f, 0.64f to 0.88f,
            )
            starCoords.forEachIndexed { idx, (fx, fy) ->
                val radius = if (idx % 3 == 0) 2.2f else 1.4f
                val alpha = (if (idx % 2 == 0) 0.45f else 0.28f) * enterAlpha.value
                val color = if (idx % 3 == 0) Color(0xFFFFF1C1) else Color(0xFFDCE8FF)
                drawCircle(
                    color = color.copy(alpha = alpha),
                    radius = radius,
                    center = Offset(w * fx, h * fy),
                )
            }
        }

        // Clean centered bottom brand dock leaving the entire upper & middle stage to the 3D scene
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .graphicsLayer { alpha = enterAlpha.value }
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "魔法英语",
                color = Color(0xFFFFF3CC),
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 6.sp,
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = if (isReturning) {
                    "MAGIC ENGLISH · 正在唤醒词咒典籍"
                } else {
                    "MAGIC ENGLISH · 轻声咏唱，词咒绽放"
                },
                color = Color(0xCCDFC586),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 2.6.sp,
            )

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .width(196.dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x28F8FAFC)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = loadProgress.value.coerceIn(0.04f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color(0xFFE8C46A), Color(0xFFFFF4CC)),
                            ),
                        ),
                )
            }
        }
    }
}

/**
 * Full-bleed Light Glacial Glass Bento vocabulary-book selector overlay designed for the
 * `960 × 660 dp` Planar stage. Frames the 3 physical 3D books (`CET-4`, `CET-6`, `考研英语`) with
 * horizontal drag-to-rotate interaction, selectable Bento tabs, and a crisp detail dock.
 */
@Composable
fun BookSelectStageOverlay(
    state: EchoLociUiState,
    onFocusBook: (String) -> Unit,
    onConfirmBook: (String) -> Unit,
    onBookDragStart: () -> Unit = {},
    onBookDrag: (Float) -> Unit = {},
    onBookDragEnd: () -> Unit = {},
) {
    val activeLang = state.bookSelectLanguage
    val langBooks = remember(state.books, activeLang) {
        state.books.filter { it.language == activeLang }.take(3)
    }
    val focusedIndex = remember(langBooks, state.focusedBookIdInSelector) {
        val idx = langBooks.indexOfFirst { it.bookId == state.focusedBookIdInSelector }
        if (idx >= 0) idx else 0
    }
    val focusedBook = langBooks.getOrNull(focusedIndex) ?: state.currentBookMeta
    val stats = rememberSelectorBookStats(focusedBook, state)

    val intFmt = remember { NumberFormat.getIntegerInstance() }
    val formattedTotal = remember(stats.totalWords) { intFmt.format(stats.totalWords) }
    val formattedLearned = remember(stats.learnedCount) { intFmt.format(stats.learnedCount) }
    val progressRatio = if (stats.totalWords > 0) {
        (stats.learnedCount.toFloat() / stats.totalWords.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val pctLabel = remember(progressRatio) {
        val pct = progressRatio * 100f
        if (pct == 0f || pct >= 10f) "${pct.toInt()}%" else String.format(Locale.US, "%.1f%%", pct)
    }

    EchoPlanarContainerSurface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top Clean Header (no top-right Return button per design spec)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "选择在学词书",
                    color = EchoColors.InkPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "轻触或左右拖拽空中 3D 词书预览，点击下方确认",
                    color = Color(0xFF64748B),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            // Middle 3D Exhibition Bay showcasing the 3 physical 3D books
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { onBookDragStart() },
                            onDragEnd = { onBookDragEnd() },
                            onDragCancel = { onBookDragEnd() },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                onBookDrag(dragAmount)
                            },
                        )
                    },
            )

            // Row of 3 Equal-Width Bento Selector Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                langBooks.forEach { book ->
                    val isFocused = book.bookId == focusedBook?.bookId
                    val pillShape = RoundedCornerShape(18.dp)
                    val bookTotalText = intFmt.format(book.totalWords)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.025f else 1f) }
                            .clip(pillShape)
                            .background(
                                if (isFocused) {
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xD81B2C52), Color(0xCC111D38))
                                    )
                                } else {
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xA0101B32), Color(0x880B1324))
                                    )
                                }
                            )
                            .border(
                                width = if (isFocused) 2.dp else 1.dp,
                                color = if (isFocused) EchoColors.GoldAccent else Color(0x48E8CA82),
                                shape = pillShape,
                            )
                            .clickable { onFocusBook(book.bookId) }
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${selectorPillLabel(book)} · $bookTotalText 词",
                            color = if (isFocused) EchoColors.GoldAccent else EchoColors.InkSecondary,
                            fontSize = 15.sp,
                            fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Bottom Elevated White Bento Detail Card + Right Gradient CTA
            if (focusedBook != null) {
                val detailShape = RoundedCornerShape(24.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(detailShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xCC121E38), Color(0xCC0B1326))
                            )
                        )
                        .border(1.dp, Color(0x66E8CA82), detailShape)
                        .padding(horizontal = 22.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Left: Book title, subtitle, progress bar
                    Column(
                        modifier = Modifier.weight(1.3f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = focusedBook.title,
                            color = EchoColors.InkPrimary,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = focusedBook.subtitle,
                            color = EchoColors.InkSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0x3694A3B8)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progressRatio.coerceAtLeast(0.02f))
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(EchoColors.GoldAccent),
                            )
                        }
                        Text(
                            text = "已学 $formattedLearned / $formattedTotal 词 · $pctLabel",
                            color = EchoColors.InkPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }

                    // Middle: 3 crisp high-contrast nocturnal metric chips
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SelectorDetailMetricChip(
                            label = "总词数",
                            value = formattedTotal,
                            bgColor = Color(0xCC162442),
                            valueColor = Color(0xFFFFF4D2),
                        )
                        SelectorDetailMetricChip(
                            label = "牢记",
                            value = stats.masteredCount.toString(),
                            bgColor = Color(0xCC112A2A),
                            valueColor = Color(0xFF34D399),
                        )
                        SelectorDetailMetricChip(
                            label = "待复习",
                            value = stats.dueCount.toString(),
                            bgColor = Color(0xCC142544),
                            valueColor = Color(0xFF38BDF8),
                        )
                    }

                    // Right: Gradient Sky-Blue CTA
                    val ctaShape = RoundedCornerShape(27.dp)
                    Box(
                        modifier = Modifier
                            .height(54.dp)
                            .spatialHoverEffect { ctx -> scale(if (ctx.isActive) 1.03f else 1f) }
                            .clip(ctaShape)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(Color(0xFF2FA4FF), Color(0xFF1677FF))
                                )
                            )
                            .border(1.dp, Color(0x80FFFFFF), ctaShape)
                            .clickable { onConfirmBook(focusedBook.bookId) }
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "确认并进入学习 →",
                            color = Color.White,
                            fontSize = 17.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectorDetailMetricChip(
    label: String,
    value: String,
    bgColor: Color,
    valueColor: Color,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .width(80.dp)
            .height(74.dp)
            .clip(shape)
            .background(bgColor)
            .border(1.dp, Color(0x52E8CA82), shape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            color = EchoColors.InkSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

private fun selectorPillLabel(meta: WordPackMeta): String = when (meta.bookId) {
    "en_cet4" -> "CET-4"
    "en_cet6" -> "CET-6"
    "en_kaoyan" -> "考研英语"
    else -> shortBookLabel(meta)
}

@Composable
private fun rememberSelectorBookStats(
    focusedBook: WordPackMeta?,
    state: EchoLociUiState,
): SelectorBookStats {
    return remember(focusedBook, state.wordsByBook, state.cardsById) {
        val bookId = focusedBook?.bookId.orEmpty()
        val loadedWords = state.wordsByBook[bookId]
        val total = loadedWords?.size ?: (focusedBook?.totalWords ?: 0)
        val nowMs = System.currentTimeMillis()
        var learned = 0
        var mastered = 0
        var due = 0
        if (loadedWords != null) {
            for (entry in loadedWords) {
                val card = state.cardsById[entry.id] ?: continue
                if (card.state != CardState.NEW) {
                    learned++
                    if (card.state == CardState.MASTERED) {
                        mastered++
                    } else if (card.dueEpochMs <= nowMs) {
                        due++
                    }
                }
            }
        } else if (bookId.isNotEmpty()) {
            val prefix = "${bookId}_"
            for (card in state.cardsById.values) {
                if (card.wordId.startsWith(prefix) && card.state != CardState.NEW) {
                    learned++
                    if (card.state == CardState.MASTERED) {
                        mastered++
                    } else if (card.dueEpochMs <= nowMs) {
                        due++
                    }
                }
            }
        }
        SelectorBookStats(
            totalWords = total,
            learnedCount = learned,
            masteredCount = mastered,
            dueCount = due,
        )
    }
}

/**
 * Top floating header capsule positioned cleanly above the 3D vocabulary books
 * in the English-only selector stage (Volumetric fallback).
 */
@Composable
fun BookSelectTopBar(
    @Suppress("UNUSED_PARAMETER") activeLang: Language,
    onSwitchLanguage: (Language) -> Unit,
) {
    EchoGlassPanel(
        modifier = Modifier.width(340.dp),
        cornerRadius = 999.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoSecondaryPill(
                text = "选择英语核心词本 · 共 3 本",
                onClick = { onSwitchLanguage(Language.EN) },
                accentColor = EchoColors.GoldAccent,
                active = true,
            )
        }
    }
}

private data class SelectorBookStats(
    val totalWords: Int,
    val learnedCount: Int,
    val masteredCount: Int,
    val dueCount: Int,
)

/**
 * Two-tier bottom frosted overlay for [AppScreen.BOOK_SELECT] (Volumetric fallback).
 */
@Composable
fun BookSelectBottomBar(
    state: EchoLociUiState,
    onFocusBook: (String) -> Unit,
    onConfirmBook: (String) -> Unit,
) {
    val activeLang = state.bookSelectLanguage
    val langBooks = remember(state.books, activeLang) {
        state.books.filter { it.language == activeLang }
    }
    val focusedIndex = remember(langBooks, state.focusedBookIdInSelector) {
        val idx = langBooks.indexOfFirst { it.bookId == state.focusedBookIdInSelector }
        if (idx >= 0) idx else 0
    }
    val focusedBook = langBooks.getOrNull(focusedIndex) ?: state.currentBookMeta
    val accent = EchoColors.accentFor(false)
    val softAccent = EchoColors.softAccentFor(false)

    val stats = rememberSelectorBookStats(focusedBook, state)

    val intFmt = remember { NumberFormat.getIntegerInstance() }
    val formattedTotal = remember(stats.totalWords) { intFmt.format(stats.totalWords) }
    val formattedLearned = remember(stats.learnedCount) { intFmt.format(stats.learnedCount) }
    val progressRatio = if (stats.totalWords > 0) {
        (stats.learnedCount.toFloat() / stats.totalWords.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val pctLabel = remember(progressRatio) {
        val pct = progressRatio * 100f
        if (pct == 0f || pct >= 10f) "${pct.toInt()}%" else String.format(Locale.US, "%.1f%%", pct)
    }

    Column(
        modifier = Modifier.width(620.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (focusedBook != null) {
            EchoGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = focusedBook.title,
                                color = EchoColors.InkPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = focusedBook.subtitle,
                                color = EchoColors.InkMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EchoBadgeChip(
                                text = "已学 $formattedLearned / $formattedTotal 词",
                                color = accent,
                                backgroundColor = softAccent,
                            )
                            EchoBadgeChip(
                                text = pctLabel,
                                color = EchoColors.InkPrimary,
                                backgroundColor = EchoColors.GlassPillLight,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(EchoColors.GlassDivider),
                    ) {
                        if (progressRatio > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progressRatio.coerceAtLeast(0.02f))
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(accent),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EchoBadgeChip(
                            text = "总词数 $formattedTotal",
                            color = EchoColors.InkSecondary,
                            backgroundColor = EchoColors.GlassPillLight,
                        )
                        EchoBadgeChip(
                            text = "牢记 ${stats.masteredCount}",
                            color = EchoColors.MintSuccess,
                            backgroundColor = EchoColors.MintSoftBg,
                        )
                        EchoBadgeChip(
                            text = "待复习 ${stats.dueCount}",
                            color = accent,
                            backgroundColor = softAccent,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "每日目标 ${state.settings.dailyGoal} 词",
                            color = EchoColors.InkMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        EchoGlassPanel(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 999.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoSecondaryPill(
                    text = "‹",
                    onClick = {
                        if (langBooks.isNotEmpty()) {
                            val prevIdx = (focusedIndex - 1 + langBooks.size) % langBooks.size
                            onFocusBook(langBooks[prevIdx].bookId)
                        }
                    },
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = focusedBook?.let {
                            "${shortBookLabel(it)} · $formattedTotal 词"
                        } ?: "选择词书",
                        color = EchoColors.InkPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    EchoAccentButton(
                        text = "进入主界面 →",
                        accentColor = accent,
                        compact = true,
                        enabled = focusedBook != null,
                        onClick = {
                            focusedBook?.let { onConfirmBook(it.bookId) }
                        },
                    )
                }

                EchoSecondaryPill(
                    text = "›",
                    onClick = {
                        if (langBooks.isNotEmpty()) {
                            val nextIdx = (focusedIndex + 1) % langBooks.size
                            onFocusBook(langBooks[nextIdx].bookId)
                        }
                    },
                )
            }
        }
    }
}

/**
 * Light-glass session configuration card allowing study mode (经典/普通), scope,
 * study group size (5/10/15/20/30), and review group size (10/20/30/50) without Units.
 */
@Composable
fun SessionSetupOverlay(
    state: EchoLociUiState,
    onStartSession: (SessionConfig) -> Unit,
    onBack: () -> Unit,
    onSetClassicMode: (Boolean) -> Unit = {},
    onSelectStudyGroupSize: (Int) -> Unit = {},
    onSelectReviewGroupSize: (Int) -> Unit = {},
) {
    val bookMeta = state.currentBookMeta
    val accent = EchoColors.accentFor(false)
    val softAccent = EchoColors.softAccentFor(false)

    var selectedScope by remember(state.sessionConfig.scope) {
        val initial = if (state.sessionConfig.scope == StudyScope.BY_UNIT) {
            StudyScope.SMART_MIX
        } else {
            state.sessionConfig.scope
        }
        mutableStateOf(initial)
    }
    var classicMode by remember(state.settings.classicStudyMode) {
        mutableStateOf(state.settings.classicStudyMode)
    }
    var studyGroupSize by remember(state.settings.wordsPerSession) {
        mutableIntStateOf(normalizeStudyGroupSize(state.settings.wordsPerSession))
    }
    var reviewGroupSize by remember(state.settings.reviewGroupSize) {
        mutableIntStateOf(normalizeReviewGroupSize(state.settings.reviewGroupSize))
    }

    val dueCount = remember(state.currentBookWords, state.cardsById) {
        val nowMs = System.currentTimeMillis()
        state.currentBookWords.count { word ->
            val card = state.cardsById[word.id]
            card != null &&
                card.state != CardState.NEW &&
                card.state != CardState.MASTERED &&
                card.dueEpochMs <= nowMs
        }
    }

    val scopeOptions = remember(dueCount) {
        listOf(
            ScopeOption(
                scope = StudyScope.SMART_MIX,
                title = "智能新学 + 复习",
                subtitle = "到期复习 + 连续新词推进",
            ),
            ScopeOption(
                scope = StudyScope.DUE_REVIEW_ONLY,
                title = "专注等待复习",
                subtitle = "当前待复习 $dueCount 词",
            ),
            ScopeOption(
                scope = StudyScope.HARD_WORDS_FOCUS,
                title = "生词与易错攻坚",
                subtitle = "优先生词本与多次遗忘词",
            ),
        )
    }

    EchoGlassPanel(
        modifier = Modifier.width(610.dp),
        cornerRadius = 26.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "本次背词设置",
                    color = EchoColors.InkPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (bookMeta != null) {
                    EchoBadgeChip(
                        text = bookMeta.title,
                        color = accent,
                        backgroundColor = softAccent,
                    )
                }
            }

            // Mode switch: 经典模式 vs 普通模式
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                EchoGlassCard(
                    modifier = Modifier.weight(1f),
                    cornerRadius = 15.dp,
                    selected = classicMode,
                    accentColor = accent,
                    onClick = {
                        classicMode = true
                        onSetClassicMode(true)
                    },
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "经典模式",
                            color = if (classicMode) accent else EchoColors.InkPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "每3词穿插四选一强化测试",
                            color = EchoColors.InkSecondary,
                            fontSize = 11.sp,
                        )
                    }
                }
                EchoGlassCard(
                    modifier = Modifier.weight(1f),
                    cornerRadius = 15.dp,
                    selected = !classicMode,
                    accentColor = accent,
                    onClick = {
                        classicMode = false
                        onSetClassicMode(false)
                    },
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "普通模式",
                            color = if (!classicMode) accent else EchoColors.InkPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "沉浸连续听说与3D记忆",
                            color = EchoColors.InkSecondary,
                            fontSize = 11.sp,
                        )
                    }
                }
            }

            // Study scope row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                scopeOptions.forEach { option ->
                    val isSelected = selectedScope == option.scope
                    EchoGlassCard(
                        modifier = Modifier.weight(1f),
                        cornerRadius = 15.dp,
                        selected = isSelected,
                        accentColor = accent,
                        onClick = { selectedScope = option.scope },
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = option.title,
                                color = if (isSelected) accent else EchoColors.InkPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = option.subtitle,
                                color = EchoColors.InkSecondary,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 每组学习词量 (5, 10, 15, 20, 30)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "每组学习词量",
                    color = EchoColors.InkSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    STUDY_GROUP_SIZE_OPTIONS.forEach { count ->
                        val isSelected = studyGroupSize == count
                        EchoSecondaryPill(
                            text = "$count 词",
                            active = isSelected,
                            accentColor = accent,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                studyGroupSize = count
                                onSelectStudyGroupSize(count)
                            },
                        )
                    }
                }
            }

            // 每组复习词数 (10, 20, 30, 50)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "每组复习词数",
                    color = EchoColors.InkSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    REVIEW_GROUP_SIZE_OPTIONS.forEach { count ->
                        val isSelected = reviewGroupSize == count
                        EchoSecondaryPill(
                            text = "$count 词",
                            active = isSelected,
                            accentColor = EchoColors.IceDecay,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                reviewGroupSize = count
                                onSelectReviewGroupSize(count)
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoSecondaryPill(
                    text = "返回主页",
                    onClick = onBack,
                )

                val effectiveCount = if (selectedScope == StudyScope.DUE_REVIEW_ONLY) {
                    reviewGroupSize
                } else {
                    studyGroupSize
                }
                EchoAccentButton(
                    text = "▶ 开始背词 ($effectiveCount 词)",
                    accentColor = accent,
                    onClick = {
                        onStartSession(
                            SessionConfig(
                                scope = selectedScope,
                                targetCount = effectiveCount,
                                unitIndex = 1,
                            )
                        )
                    },
                )
            }
        }
    }
}

private data class ScopeOption(
    val scope: StudyScope,
    val title: String,
    val subtitle: String,
)

internal fun shortBookLabel(meta: WordPackMeta): String {
    return when (meta.bookId) {
        "en_cet4" -> "CET-4"
        "en_cet6" -> "CET-6"
        "en_kaoyan" -> "考研"
        else -> meta.title.substringAfter('·').trim().ifEmpty { meta.title }
    }
}
