package com.echoloci.spatial.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bespoke luxury minimalist spatial vector icon set for EchoLoci.
 * Rendered via precision geometric vector strokes and soft duotone glass fills —
 * crisp at any spatial viewing distance with zero pixel-art or system emoji artifacts.
 */
enum class EchoIcon {
    Back,
    Close,
    ChevronRight,
    Settings,
    Search,
    SwitchBook,
    CheckIn,
    NewWords,
    ReviewCycle,
    StudyTimer,
    TodayPlan,
    VocabStar,
    StatsChart,
    WordBook,
    QuizBolt,
    HistoryCheck,
    WrongNotes,
    ObjectVision,
    VoiceCannon,
    VoiceDefense,
    PalaceColumns,
    ListDrawer,
    AudioSpeaker,
    SlowPace,
    LoopRepeat,
    AutoTimer,
    SceneRoom,
    MasteredCheck,
    RelatedNodes,
    BrushCards,
    PinSpatial,
    Pause,
    Play,
    Home,
}

/**
 * Draws a crisp duotone spatial vector glyph scaled to [size].
 */
@Composable
fun EchoVectorIcon(
    icon: EchoIcon,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    filled: Boolean = false,
    duotoneFill: Color = tint.copy(alpha = 0.16f),
) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val stroke = Stroke(
            width = 1.85f * u,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val thinStroke = Stroke(
            width = 1.45f * u,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        when (icon) {
            EchoIcon.Back -> drawBack(u, tint, stroke)
            EchoIcon.Close -> drawClose(u, tint, stroke)
            EchoIcon.ChevronRight -> drawChevronRight(u, tint, stroke)
            EchoIcon.Settings -> drawSettings(u, tint, duotoneFill, stroke, thinStroke)
            EchoIcon.Search -> drawSearch(u, tint, duotoneFill, stroke)
            EchoIcon.SwitchBook -> drawSwitchBook(u, tint, stroke)
            EchoIcon.CheckIn -> drawCheckIn(u, tint, duotoneFill, stroke)
            EchoIcon.NewWords -> drawNewWords(u, tint, duotoneFill, stroke)
            EchoIcon.ReviewCycle -> drawReviewCycle(u, tint, stroke)
            EchoIcon.StudyTimer -> drawStudyTimer(u, tint, duotoneFill, stroke)
            EchoIcon.TodayPlan -> drawTodayPlan(u, tint, duotoneFill, stroke)
            EchoIcon.VocabStar -> drawVocabStar(u, tint, if (filled) tint.copy(alpha = 0.28f) else duotoneFill, stroke, filled)
            EchoIcon.StatsChart -> drawStatsChart(u, tint, duotoneFill, stroke)
            EchoIcon.WordBook -> drawWordBook(u, tint, duotoneFill, stroke)
            EchoIcon.QuizBolt -> drawQuizBolt(u, tint, duotoneFill, stroke)
            EchoIcon.HistoryCheck -> drawHistoryCheck(u, tint, duotoneFill, stroke)
            EchoIcon.WrongNotes -> drawWrongNotes(u, tint, duotoneFill, stroke)
            EchoIcon.ObjectVision -> drawObjectVision(u, tint, duotoneFill, stroke)
            EchoIcon.VoiceCannon -> drawVoiceCannon(u, tint, duotoneFill, stroke)
            EchoIcon.VoiceDefense -> drawVoiceDefense(u, tint, duotoneFill, stroke)
            EchoIcon.PalaceColumns -> drawPalaceColumns(u, tint, duotoneFill, stroke)
            EchoIcon.ListDrawer -> drawListDrawer(u, tint, stroke)
            EchoIcon.AudioSpeaker -> drawAudioSpeaker(u, tint, duotoneFill, stroke)
            EchoIcon.SlowPace -> drawSlowPace(u, tint, duotoneFill, stroke)
            EchoIcon.LoopRepeat -> drawLoopRepeat(u, tint, stroke)
            EchoIcon.AutoTimer -> drawAutoTimer(u, tint, duotoneFill, stroke)
            EchoIcon.SceneRoom -> drawSceneRoom(u, tint, duotoneFill, stroke)
            EchoIcon.MasteredCheck -> drawMasteredCheck(u, tint, if (filled) tint.copy(alpha = 0.24f) else duotoneFill, stroke, filled)
            EchoIcon.RelatedNodes -> drawRelatedNodes(u, tint, duotoneFill, stroke)
            EchoIcon.BrushCards -> drawBrushCards(u, tint, duotoneFill, stroke)
            EchoIcon.PinSpatial -> drawPinSpatial(u, tint, duotoneFill, stroke)
            EchoIcon.Pause -> drawPause(u, tint, stroke)
            EchoIcon.Play -> drawPlay(u, tint, duotoneFill, stroke)
            EchoIcon.Home -> drawHome(u, tint, if (filled) tint.copy(alpha = 0.24f) else duotoneFill, stroke)
        }
    }
}

/**
 * Translucent glassmorphic squircle emblem housing a luminous duotone [EchoVectorIcon].
 */
@Composable
fun EchoGlassIconBadge(
    icon: EchoIcon,
    accentColor: Color = EchoColors.PineTealAccent,
    modifier: Modifier = Modifier,
    containerSize: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    cornerRadius: Dp = 11.dp,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(containerSize)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.16f),
                        accentColor.copy(alpha = 0.06f),
                    ),
                )
            )
            .border(
                width = 0.9.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.85f),
                        accentColor.copy(alpha = 0.20f),
                    ),
                ),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        EchoVectorIcon(
            icon = icon,
            tint = accentColor,
            size = iconSize,
            duotoneFill = accentColor.copy(alpha = 0.20f),
        )
    }
}

private fun DrawScope.drawBack(u: Float, c: Color, s: Stroke) {
    val p = Path().apply {
        moveTo(14.5f * u, 6.2f * u)
        lineTo(8.7f * u, 12f * u)
        lineTo(14.5f * u, 17.8f * u)
    }
    drawPath(p, c, style = s)
}

private fun DrawScope.drawClose(u: Float, c: Color, s: Stroke) {
    drawLine(c, Offset(7f * u, 7f * u), Offset(17f * u, 17f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(17f * u, 7f * u), Offset(7f * u, 17f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawChevronRight(u: Float, c: Color, s: Stroke) {
    val p = Path().apply {
        moveTo(9.5f * u, 6.5f * u)
        lineTo(15f * u, 12f * u)
        lineTo(9.5f * u, 17.5f * u)
    }
    drawPath(p, c, style = s)
}

private fun DrawScope.drawSettings(u: Float, c: Color, fill: Color, s: Stroke, thin: Stroke) {
    val cx = 12f * u
    val cy = 12f * u
    val path = Path()
    val teeth = 6
    val outerR = 8.4f * u
    val innerR = 6.4f * u
    for (i in 0 until teeth * 2) {
        val r = if (i % 2 == 0) outerR else innerR
        val angle = (i * PI / teeth).toFloat()
        val x = cx + r * cos(angle)
        val y = cy + r * sin(angle)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, fill)
    drawPath(path, c, style = thin)
    drawCircle(c, radius = 2.6f * u, center = Offset(cx, cy), style = s)
}

private fun DrawScope.drawSearch(u: Float, c: Color, fill: Color, s: Stroke) {
    drawCircle(fill, radius = 6.2f * u, center = Offset(10.6f * u, 10.6f * u))
    drawCircle(c, radius = 6.2f * u, center = Offset(10.6f * u, 10.6f * u), style = s)
    drawLine(c, Offset(15.2f * u, 15.2f * u), Offset(19.6f * u, 19.6f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawSwitchBook(u: Float, c: Color, s: Stroke) {
    val top = Path().apply {
        moveTo(5.2f * u, 8.5f * u)
        lineTo(18.2f * u, 8.5f * u)
        moveTo(15.2f * u, 5.5f * u)
        lineTo(18.5f * u, 8.5f * u)
        lineTo(15.2f * u, 11.5f * u)
    }
    val bot = Path().apply {
        moveTo(18.8f * u, 15.5f * u)
        lineTo(5.8f * u, 15.5f * u)
        moveTo(8.8f * u, 12.5f * u)
        lineTo(5.5f * u, 15.5f * u)
        lineTo(8.8f * u, 18.5f * u)
    }
    drawPath(top, c, style = s)
    drawPath(bot, c, style = s)
}

private fun DrawScope.drawCheckIn(u: Float, c: Color, fill: Color, s: Stroke) {
    drawRoundRect(fill, Offset(4f * u, 5.5f * u), Size(16f * u, 14.2f * u), CornerRadius(3.5f * u))
    drawRoundRect(c, Offset(4f * u, 5.5f * u), Size(16f * u, 14.2f * u), CornerRadius(3.5f * u), style = s)
    drawLine(c, Offset(8.5f * u, 3.6f * u), Offset(8.5f * u, 6.8f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(15.5f * u, 3.6f * u), Offset(15.5f * u, 6.8f * u), s.width, StrokeCap.Round)
    val check = Path().apply {
        moveTo(8.6f * u, 13.2f * u)
        lineTo(11f * u, 15.6f * u)
        lineTo(15.6f * u, 10.6f * u)
    }
    drawPath(check, c, style = s)
}

private fun DrawScope.drawNewWords(u: Float, c: Color, fill: Color, s: Stroke) {
    val leaf = Path().apply {
        moveTo(12f * u, 19.5f * u)
        cubicTo(12f * u, 19.5f * u, 19f * u, 15.5f * u, 19f * u, 8.2f * u)
        cubicTo(19f * u, 6f * u, 16.5f * u, 4.5f * u, 12f * u, 5.2f * u)
        cubicTo(7.5f * u, 4.5f * u, 5f * u, 6f * u, 5f * u, 8.2f * u)
        cubicTo(5f * u, 15.5f * u, 12f * u, 19.5f * u, 12f * u, 19.5f * u)
        close()
    }
    drawPath(leaf, fill)
    drawPath(leaf, c, style = s)
    drawLine(c, Offset(12f * u, 9f * u), Offset(12f * u, 19.5f * u), s.width, StrokeCap.Round)
    val spark = Path().apply {
        moveTo(12f * u, 8.8f * u)
        lineTo(15f * u, 11.4f * u)
    }
    drawPath(spark, c, style = s)
}

private fun DrawScope.drawReviewCycle(u: Float, c: Color, s: Stroke) {
    drawArc(
        color = c,
        startAngle = -40f,
        sweepAngle = 250f,
        useCenter = false,
        topLeft = Offset(4.8f * u, 4.8f * u),
        size = Size(14.4f * u, 14.4f * u),
        style = s,
    )
    val arrow = Path().apply {
        moveTo(15.2f * u, 4.4f * u)
        lineTo(17.8f * u, 7.2f * u)
        lineTo(14.2f * u, 8.5f * u)
    }
    drawPath(arrow, c, style = s)
}

private fun DrawScope.drawStudyTimer(u: Float, c: Color, fill: Color, s: Stroke) {
    drawCircle(fill, radius = 7.4f * u, center = Offset(12f * u, 13f * u))
    drawCircle(c, radius = 7.4f * u, center = Offset(12f * u, 13f * u), style = s)
    drawLine(c, Offset(9.5f * u, 3.6f * u), Offset(14.5f * u, 3.6f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(12f * u, 13f * u), Offset(12f * u, 9.2f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(12f * u, 13f * u), Offset(15.2f * u, 14.6f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawTodayPlan(u: Float, c: Color, fill: Color, s: Stroke) {
    drawRoundRect(fill, Offset(4.5f * u, 4.8f * u), Size(15f * u, 14.8f * u), CornerRadius(3.5f * u))
    drawRoundRect(c, Offset(4.5f * u, 4.8f * u), Size(15f * u, 14.8f * u), CornerRadius(3.5f * u), style = s)
    drawLine(c, Offset(4.5f * u, 9.4f * u), Offset(19.5f * u, 9.4f * u), s.width)
    drawCircle(c, radius = 1.6f * u, center = Offset(9f * u, 14.2f * u))
    drawLine(c, Offset(12.5f * u, 14.2f * u), Offset(16.2f * u, 14.2f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawVocabStar(u: Float, c: Color, fill: Color, s: Stroke, filled: Boolean) {
    val p = Path()
    val cx = 12f * u
    val cy = 12.2f * u
    val outer = 8.4f * u
    val inner = 3.8f * u
    for (i in 0 until 10) {
        val r = if (i % 2 == 0) outer else inner
        val angle = (-PI / 2 + i * PI / 5).toFloat()
        val x = cx + r * cos(angle)
        val y = cy + r * sin(angle)
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    drawPath(p, if (filled) c.copy(alpha = 0.30f) else fill)
    drawPath(p, c, style = s)
}

private fun DrawScope.drawStatsChart(u: Float, c: Color, fill: Color, s: Stroke) {
    drawRoundRect(fill, Offset(5f * u, 12.5f * u), Size(3.2f * u, 6.5f * u), CornerRadius(1.2f * u))
    drawRoundRect(fill, Offset(10.4f * u, 6.5f * u), Size(3.2f * u, 12.5f * u), CornerRadius(1.2f * u))
    drawRoundRect(fill, Offset(15.8f * u, 9.5f * u), Size(3.2f * u, 9.5f * u), CornerRadius(1.2f * u))
    drawLine(c, Offset(6.6f * u, 18.5f * u), Offset(6.6f * u, 12.5f * u), s.width * 1.15f, StrokeCap.Round)
    drawLine(c, Offset(12f * u, 18.5f * u), Offset(12f * u, 6.5f * u), s.width * 1.15f, StrokeCap.Round)
    drawLine(c, Offset(17.4f * u, 18.5f * u), Offset(17.4f * u, 9.5f * u), s.width * 1.15f, StrokeCap.Round)
}

private fun DrawScope.drawWordBook(u: Float, c: Color, fill: Color, s: Stroke) {
    val spine = Path().apply {
        moveTo(12f * u, 6.5f * u)
        cubicTo(9.5f * u, 4.8f * u, 5.8f * u, 4.8f * u, 3.8f * u, 5.8f * u)
        lineTo(3.8f * u, 18f * u)
        cubicTo(5.8f * u, 17f * u, 9.5f * u, 17f * u, 12f * u, 18.8f * u)
        cubicTo(14.5f * u, 17f * u, 18.2f * u, 17f * u, 20.2f * u, 18f * u)
        lineTo(20.2f * u, 5.8f * u)
        cubicTo(18.2f * u, 4.8f * u, 14.5f * u, 4.8f * u, 12f * u, 6.5f * u)
        close()
    }
    drawPath(spine, fill)
    drawPath(spine, c, style = s)
    drawLine(c, Offset(12f * u, 6.5f * u), Offset(12f * u, 18.8f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawQuizBolt(u: Float, c: Color, fill: Color, s: Stroke) {
    val p = Path().apply {
        moveTo(13.4f * u, 3.8f * u)
        lineTo(6.2f * u, 13.2f * u)
        lineTo(11.6f * u, 13.2f * u)
        lineTo(10.6f * u, 20.2f * u)
        lineTo(17.8f * u, 10.8f * u)
        lineTo(12.4f * u, 10.8f * u)
        close()
    }
    drawPath(p, fill)
    drawPath(p, c, style = s)
}

private fun DrawScope.drawHistoryCheck(u: Float, c: Color, fill: Color, s: Stroke) {
    drawRoundRect(fill, Offset(4.8f * u, 4.2f * u), Size(14.4f * u, 15.6f * u), CornerRadius(3.5f * u))
    drawRoundRect(c, Offset(4.8f * u, 4.2f * u), Size(14.4f * u, 15.6f * u), CornerRadius(3.5f * u), style = s)
    val check = Path().apply {
        moveTo(8.4f * u, 12f * u)
        lineTo(11f * u, 14.6f * u)
        lineTo(15.8f * u, 9.4f * u)
    }
    drawPath(check, c, style = s)
}

private fun DrawScope.drawWrongNotes(u: Float, c: Color, fill: Color, s: Stroke) {
    drawRoundRect(fill, Offset(5f * u, 4f * u), Size(14f * u, 16f * u), CornerRadius(3.2f * u))
    drawRoundRect(c, Offset(5f * u, 4f * u), Size(14f * u, 16f * u), CornerRadius(3.2f * u), style = s)
    drawLine(c, Offset(9f * u, 9.2f * u), Offset(15f * u, 9.2f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(9f * u, 13f * u), Offset(13.5f * u, 13f * u), s.width, StrokeCap.Round)
    drawCircle(c, radius = 1.2f * u, center = Offset(15.2f * u, 16f * u))
}

private fun DrawScope.drawObjectVision(u: Float, c: Color, fill: Color, s: Stroke) {
    // Minimalist spatial AR viewfinder + aperture circle
    val tl = Path().apply {
        moveTo(4.2f * u, 8.6f * u)
        lineTo(4.2f * u, 5.2f * u)
        lineTo(7.6f * u, 5.2f * u)
    }
    val tr = Path().apply {
        moveTo(16.4f * u, 5.2f * u)
        lineTo(19.8f * u, 5.2f * u)
        lineTo(19.8f * u, 8.6f * u)
    }
    val bl = Path().apply {
        moveTo(4.2f * u, 15.4f * u)
        lineTo(4.2f * u, 18.8f * u)
        lineTo(7.6f * u, 18.8f * u)
    }
    val br = Path().apply {
        moveTo(16.4f * u, 18.8f * u)
        lineTo(19.8f * u, 18.8f * u)
        lineTo(19.8f * u, 15.4f * u)
    }
    drawPath(tl, c, style = s)
    drawPath(tr, c, style = s)
    drawPath(bl, c, style = s)
    drawPath(br, c, style = s)
    drawCircle(fill, radius = 3.8f * u, center = Offset(12f * u, 12f * u))
    drawCircle(c, radius = 3.8f * u, center = Offset(12f * u, 12f * u), style = s)
}

private fun DrawScope.drawVoiceCannon(u: Float, c: Color, fill: Color, s: Stroke) {
    drawRoundRect(fill, Offset(9.2f * u, 4.2f * u), Size(5.6f * u, 9.6f * u), CornerRadius(2.8f * u))
    drawRoundRect(c, Offset(9.2f * u, 4.2f * u), Size(5.6f * u, 9.6f * u), CornerRadius(2.8f * u), style = s)
    drawArc(
        color = c,
        startAngle = 20f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(6.2f * u, 7f * u),
        size = Size(11.6f * u, 9.6f * u),
        style = s,
    )
    drawLine(c, Offset(12f * u, 16.6f * u), Offset(12f * u, 19.6f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawVoiceDefense(u: Float, c: Color, fill: Color, s: Stroke) {
    val shield = Path().apply {
        moveTo(12f * u, 3.8f * u)
        lineTo(18.6f * u, 6.4f * u)
        lineTo(18.6f * u, 12.2f * u)
        cubicTo(18.6f * u, 16.4f * u, 15.6f * u, 19.0f * u, 12f * u, 20.4f * u)
        cubicTo(8.4f * u, 19.0f * u, 5.4f * u, 16.4f * u, 5.4f * u, 12.2f * u)
        lineTo(5.4f * u, 6.4f * u)
        close()
    }
    drawPath(shield, fill)
    drawPath(shield, c, style = s)
    drawCircle(c, radius = 2.8f * u, center = Offset(12f * u, 11.8f * u), style = s)
    drawLine(c, Offset(12f * u, 7.6f * u), Offset(12f * u, 9.2f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(12f * u, 14.4f * u), Offset(12f * u, 16.0f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(7.8f * u, 11.8f * u), Offset(9.4f * u, 11.8f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(14.6f * u, 11.8f * u), Offset(16.2f * u, 11.8f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawPalaceColumns(u: Float, c: Color, fill: Color, s: Stroke) {
    val roof = Path().apply {
        moveTo(4f * u, 9.2f * u)
        lineTo(12f * u, 4.2f * u)
        lineTo(20f * u, 9.2f * u)
        close()
    }
    drawPath(roof, fill)
    drawPath(roof, c, style = s)
    drawLine(c, Offset(6.6f * u, 9.4f * u), Offset(6.6f * u, 18.2f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(12f * u, 9.4f * u), Offset(12f * u, 18.2f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(17.4f * u, 9.4f * u), Offset(17.4f * u, 18.2f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(4f * u, 19f * u), Offset(20f * u, 19f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawListDrawer(u: Float, c: Color, s: Stroke) {
    drawLine(c, Offset(5f * u, 7f * u), Offset(19f * u, 7f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(5f * u, 12f * u), Offset(19f * u, 12f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(5f * u, 17f * u), Offset(15.5f * u, 17f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawAudioSpeaker(u: Float, c: Color, fill: Color, s: Stroke) {
    val body = Path().apply {
        moveTo(4.5f * u, 9.8f * u)
        lineTo(8.4f * u, 9.8f * u)
        lineTo(13.2f * u, 5.8f * u)
        lineTo(13.2f * u, 18.2f * u)
        lineTo(8.4f * u, 14.2f * u)
        lineTo(4.5f * u, 14.2f * u)
        close()
    }
    drawPath(body, fill)
    drawPath(body, c, style = s)
    drawArc(
        color = c,
        startAngle = -45f,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(11.6f * u, 8.2f * u),
        size = Size(5.6f * u, 7.6f * u),
        style = s,
    )
    drawArc(
        color = c,
        startAngle = -52f,
        sweepAngle = 104f,
        useCenter = false,
        topLeft = Offset(12.2f * u, 5.6f * u),
        size = Size(8.4f * u, 12.8f * u),
        style = s,
    )
}

private fun DrawScope.drawSlowPace(u: Float, c: Color, fill: Color, s: Stroke) {
    // Sleek spatial ripple + slow-tempo half-speed wave glyph
    drawCircle(fill, radius = 7.5f * u, center = Offset(12f * u, 12f * u))
    drawArc(
        color = c,
        startAngle = 160f,
        sweepAngle = 220f,
        useCenter = false,
        topLeft = Offset(4.5f * u, 4.5f * u),
        size = Size(15f * u, 15f * u),
        style = s,
    )
    val gauge = Path().apply {
        moveTo(12f * u, 12.8f * u)
        lineTo(8.4f * u, 9.2f * u)
    }
    drawPath(gauge, c, style = s)
    drawCircle(c, radius = 1.5f * u, center = Offset(12f * u, 12.8f * u))
    drawLine(c, Offset(8f * u, 17.5f * u), Offset(16f * u, 17.5f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawLoopRepeat(u: Float, c: Color, s: Stroke) {
    val path = Path().apply {
        moveTo(17.5f * u, 7.5f * u)
        lineTo(7.5f * u, 7.5f * u)
        cubicTo(5.2f * u, 7.5f * u, 4.5f * u, 9.5f * u, 4.5f * u, 11f * u)
        moveTo(6.5f * u, 16.5f * u)
        lineTo(16.5f * u, 16.5f * u)
        cubicTo(18.8f * u, 16.5f * u, 19.5f * u, 14.5f * u, 19.5f * u, 13f * u)
    }
    drawPath(path, c, style = s)
    val a1 = Path().apply {
        moveTo(15.2f * u, 5f * u)
        lineTo(18f * u, 7.5f * u)
        lineTo(15.2f * u, 10f * u)
    }
    val a2 = Path().apply {
        moveTo(8.8f * u, 14f * u)
        lineTo(6f * u, 16.5f * u)
        lineTo(8.8f * u, 19f * u)
    }
    drawPath(a1, c, style = s)
    drawPath(a2, c, style = s)
}

private fun DrawScope.drawAutoTimer(u: Float, c: Color, fill: Color, s: Stroke) {
    drawCircle(fill, radius = 6.8f * u, center = Offset(12f * u, 12.5f * u))
    drawArc(
        color = c,
        startAngle = -60f,
        sweepAngle = 290f,
        useCenter = false,
        topLeft = Offset(5.2f * u, 5.7f * u),
        size = Size(13.6f * u, 13.6f * u),
        style = s,
    )
    val play = Path().apply {
        moveTo(10.6f * u, 9.8f * u)
        lineTo(15f * u, 12.5f * u)
        lineTo(10.6f * u, 15.2f * u)
        close()
    }
    drawPath(play, c)
}

private fun DrawScope.drawSceneRoom(u: Float, c: Color, fill: Color, s: Stroke) {
    // Isometric spatial cube room
    val hex = Path().apply {
        moveTo(12f * u, 3.8f * u)
        lineTo(19f * u, 7.8f * u)
        lineTo(19f * u, 16.2f * u)
        lineTo(12f * u, 20.2f * u)
        lineTo(5f * u, 16.2f * u)
        lineTo(5f * u, 7.8f * u)
        close()
    }
    drawPath(hex, fill)
    drawPath(hex, c, style = s)
    drawLine(c, Offset(5f * u, 7.8f * u), Offset(12f * u, 12f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(19f * u, 7.8f * u), Offset(12f * u, 12f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(12f * u, 12f * u), Offset(12f * u, 20.2f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawMasteredCheck(u: Float, c: Color, fill: Color, s: Stroke, filled: Boolean) {
    drawCircle(if (filled) c.copy(alpha = 0.25f) else fill, radius = 8f * u, center = Offset(12f * u, 12f * u))
    drawCircle(c, radius = 8f * u, center = Offset(12f * u, 12f * u), style = s)
    val check = Path().apply {
        moveTo(8.6f * u, 12.2f * u)
        lineTo(11f * u, 14.6f * u)
        lineTo(15.6f * u, 9.6f * u)
    }
    drawPath(check, c, style = s)
}

private fun DrawScope.drawRelatedNodes(u: Float, c: Color, fill: Color, s: Stroke) {
    drawLine(c, Offset(8.2f * u, 10.6f * u), Offset(15.2f * u, 7.4f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(8.2f * u, 13.4f * u), Offset(15.2f * u, 16.6f * u), s.width, StrokeCap.Round)
    drawCircle(fill, radius = 2.6f * u, center = Offset(6.2f * u, 12f * u))
    drawCircle(c, radius = 2.6f * u, center = Offset(6.2f * u, 12f * u), style = s)
    drawCircle(fill, radius = 2.4f * u, center = Offset(17.4f * u, 6.6f * u))
    drawCircle(c, radius = 2.4f * u, center = Offset(17.4f * u, 6.6f * u), style = s)
    drawCircle(fill, radius = 2.4f * u, center = Offset(17.4f * u, 17.4f * u))
    drawCircle(c, radius = 2.4f * u, center = Offset(17.4f * u, 17.4f * u), style = s)
}

private fun DrawScope.drawBrushCards(u: Float, c: Color, fill: Color, s: Stroke) {
    // Layered flashcard deck glyph for 刷词
    val back = Path().apply {
        moveTo(8.5f * u, 4.6f * u)
        lineTo(18.5f * u, 4.6f * u)
        lineTo(18.5f * u, 15.8f * u)
    }
    drawPath(back, c, style = s)
    drawRoundRect(fill, Offset(5f * u, 7.6f * u), Size(10.8f * u, 12.2f * u), CornerRadius(2.4f * u))
    drawRoundRect(c, Offset(5f * u, 7.6f * u), Size(10.8f * u, 12.2f * u), CornerRadius(2.4f * u), style = s)
    drawLine(c, Offset(8f * u, 12f * u), Offset(12.8f * u, 12f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(8f * u, 15.4f * u), Offset(11.4f * u, 15.4f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawPinSpatial(u: Float, c: Color, fill: Color, s: Stroke) {
    val body = Path().apply {
        moveTo(8.2f * u, 5.2f * u)
        lineTo(15.8f * u, 5.2f * u)
        lineTo(14.5f * u, 10.6f * u)
        lineTo(16.8f * u, 13.4f * u)
        lineTo(7.2f * u, 13.4f * u)
        lineTo(9.5f * u, 10.6f * u)
        close()
    }
    drawPath(body, fill)
    drawPath(body, c, style = s)
    drawLine(c, Offset(12f * u, 13.4f * u), Offset(12f * u, 19.6f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawPause(u: Float, c: Color, s: Stroke) {
    drawLine(c, Offset(9.2f * u, 6.2f * u), Offset(9.2f * u, 17.8f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(14.8f * u, 6.2f * u), Offset(14.8f * u, 17.8f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawPlay(u: Float, c: Color, fill: Color, s: Stroke) {
    val tri = Path().apply {
        moveTo(8.2f * u, 5.8f * u)
        lineTo(17.8f * u, 12f * u)
        lineTo(8.2f * u, 18.2f * u)
        close()
    }
    drawPath(tri, fill)
    drawPath(tri, c, style = s)
}

private fun DrawScope.drawHome(u: Float, c: Color, fill: Color, s: Stroke) {
    val house = Path().apply {
        moveTo(4.5f * u, 10.6f * u)
        lineTo(12f * u, 4.4f * u)
        lineTo(19.5f * u, 10.6f * u)
        lineTo(19.5f * u, 19.2f * u)
        lineTo(4.5f * u, 19.2f * u)
        close()
    }
    drawPath(house, fill)
    val roof = Path().apply {
        moveTo(3.6f * u, 11.2f * u)
        lineTo(12f * u, 4.2f * u)
        lineTo(20.4f * u, 11.2f * u)
    }
    drawPath(roof, c, style = s)
    val walls = Path().apply {
        moveTo(6f * u, 9.8f * u)
        lineTo(6f * u, 19.2f * u)
        lineTo(18f * u, 19.2f * u)
        lineTo(18f * u, 9.8f * u)
    }
    drawPath(walls, c, style = s)
    drawLine(c, Offset(12f * u, 19.2f * u), Offset(12f * u, 14.5f * u), s.width, StrokeCap.Round)
}
