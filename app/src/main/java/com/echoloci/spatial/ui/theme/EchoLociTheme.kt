package com.echoloci.spatial.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.IconButton
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.LocalContentColor
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.design.ToggleButtonDefaults
import com.pico.spatial.ui.design.ToggleIconButton
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Unified Nocturnal Starlight & Champagne-Gold spatial glass palette for 魔法英语 (Magic English).
 * Pairs deep midnight-sapphire frosted acrylic washes with delicate 1.dp champagne-gold rims
 * so 24K gold 3D words, luxury grimoires, and anime-magic key art pop cleanly in MR passthrough.
 */
object EchoColors {
    val GlassSurfaceLight = Color(0x880D162B)
    val GlassCardLight = Color(0x4814213D)
    val GlassPillLight = Color(0x521A2948)
    val GlassPaperLight = Color(0x8A101B32)
    val GlassRimWhite = Color(0x66E8CA82)
    val GlassDivider = Color(0x2EE8CA82)

    val InkPrimary = Color(0xFFF8FAFC)
    val InkSecondary = Color(0xFFC2D1E6)
    val InkMuted = Color(0xFF8FA4C2)

    val SkyBlueAccent = Color(0xFFE6BE65)
    val SkyBlueSoftBg = Color(0x2CE6BE65)
    val ExampleGlowBorder = Color(0xFFF3CE74)

    val PineTealAccent = SkyBlueAccent
    val PineTealSoftBg = SkyBlueSoftBg
    val TaskLeafGreen = Color(0xFF34D399)
    val TaskLeafTrack = Color(0x3894A3B8)

    val GoldAccent = Color(0xFFF3CE74)
    val GoldSoftBg = Color(0x2EF3CE74)

    val SakuraAccent = Color(0xFFF472B6)
    val SakuraSoftBg = Color(0x2CF472B6)

    val MintSuccess = Color(0xFF34D399)
    val MintSoftBg = Color(0x2834D399)

    val IceDecay = Color(0xFF60A5FA)
    val IceSoftBg = Color(0x2860A5FA)

    fun accentFor(@Suppress("UNUSED_PARAMETER") isJapanese: Boolean): Color = SkyBlueAccent

    fun softAccentFor(@Suppress("UNUSED_PARAMETER") isJapanese: Boolean): Color = SkyBlueSoftBg
}

private val TopGleamBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0x24F3D58D),
        Color(0x0A93C5FD),
        Color.Transparent,
    )
)

private val PlanarTintBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0x880B1326),
        Color(0x78080F20),
    )
)

private val PlanarTopHighlightBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0x22F5D88E),
        Color(0x0C60A5FA),
        Color.Transparent,
    )
)

/**
 * Full-bleed optical frosted glass chrome for Planar & Subwindow containers
 * (`32.dp` PICO OS 6 corner radius + hardware `Material.Thin` blur + `1.dp` specular rim).
 */
@Composable
fun EchoPlanarContainerSurface(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(32.dp)
    val rimBrush = Brush.verticalGradient(
        colors = listOf(
            EchoColors.GlassRimWhite,
            EchoColors.GlassRimWhite.copy(alpha = 0.42f),
        )
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(shape)
            .background(PlanarTintBrush)
            .border(width = 1.dp, brush = rimBrush, shape = shape),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .background(PlanarTopHighlightBrush),
        )
        CompositionLocalProvider(LocalContentColor provides EchoColors.InkPrimary) {
            content()
        }
    }
}

/**
 * Switches cleanly between native PICO Planar/Subwindow full-bleed frosted chrome ([fillContainer] = true)
 * and standalone SpatialView attachment card chrome ([fillContainer] = false).
 */
@Composable
fun EchoAdaptiveSurface(
    fillContainer: Boolean,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 30.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    if (fillContainer) {
        EchoPlanarContainerSurface(
            modifier = Modifier.fillMaxSize(),
            content = content,
        )
    } else {
        EchoGlassPanel(
            modifier = modifier,
            cornerRadius = cornerRadius,
            content = content,
        )
    }
}

/**
 * Optical frosted light-glass container powered by native PICO [Material.Thin] blur with a crisp
 * `1.dp` specular white rim and subtle top gleam.
 */
@Composable
fun EchoGlassPanel(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    containerColor: Color = EchoColors.GlassSurfaceLight,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val rimBrush = Brush.verticalGradient(
        colors = listOf(
            EchoColors.GlassRimWhite,
            EchoColors.GlassRimWhite.copy(alpha = 0.45f),
        )
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .background(TopGleamBrush)
            .border(width = 1.dp, brush = rimBrush, shape = shape),
        contentAlignment = contentAlignment,
    ) {
        CompositionLocalProvider(LocalContentColor provides EchoColors.InkPrimary) {
            content()
        }
    }
}

/**
 * Soft frosted light-glass card with optional selection glow border and spatial hover lift.
 */
@Composable
fun EchoGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    selected: Boolean = false,
    accentColor: Color = EchoColors.GoldAccent,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val borderBrush = if (selected) {
        Brush.linearGradient(
            colors = listOf(
                accentColor,
                accentColor.copy(alpha = 0.68f),
                Color.White.copy(alpha = 0.90f),
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                EchoColors.GlassRimWhite,
                EchoColors.GlassRimWhite.copy(alpha = 0.50f),
            )
        )
    }

    val hoverModifier = if (onClick != null) {
        Modifier.spatialHoverEffect { ctx ->
            scale(if (ctx.isActive) 1.018f else 1.0f)
        }
    } else {
        Modifier
    }

    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(hoverModifier)
            .clip(shape)
            .background(EchoColors.GlassCardLight)
            .then(
                if (selected) {
                    Modifier.background(
                        Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.14f),
                                accentColor.copy(alpha = 0.05f),
                            )
                        )
                    )
                } else {
                    Modifier.background(TopGleamBrush)
                }
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                brush = borderBrush,
                shape = shape,
            )
            .then(clickModifier)
    ) {
        CompositionLocalProvider(LocalContentColor provides EchoColors.InkPrimary) {
            content()
        }
    }
}

/**
 * Primary spatial call-to-action pill button with luminous white text and native PICO ripple/hover.
 */
@Composable
fun EchoAccentButton(
    text: String,
    accentColor: Color = EchoColors.PineTealAccent,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(percent = 50)
    val buttonSize = if (compact) {
        ButtonDefaults.buttonSize(minWidth = 72.dp, minHeight = 36.dp)
    } else {
        ButtonDefaults.buttonSize(minWidth = 108.dp, minHeight = 44.dp)
    }
    val padding = if (compact) {
        PaddingValues(horizontal = 16.dp, vertical = 8.dp)
    } else {
        PaddingValues(horizontal = 24.dp, vertical = 12.dp)
    }
    val labelColor = if (accentColor.luminance() > 0.48f) Color(0xFF0A1222) else Color.White
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = buttonSize,
        colors = ButtonDefaults.buttonColors(
            containerColor = accentColor,
            contentColor = labelColor,
        ),
        leadingIcon = leadingIcon,
        contentPadding = padding,
        shape = shape,
        gap = 6.dp,
    ) {
        Text(
            text = text,
            color = labelColor,
            fontSize = if (compact) 13.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Secondary frosted light-glass pill button powered directly by PICO Spatial UI [ToggleButton]
 * so all hover highlights, gaze feedback, ripple, and system sounds follow PICO OS 6 natively.
 */
@Composable
fun EchoSecondaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = EchoColors.InkPrimary,
    active: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(percent = 50)
    val inactiveLabelColor = if (accentColor != EchoColors.InkPrimary) {
        accentColor
    } else {
        EchoColors.InkPrimary
    }
    val checkedBg = if (accentColor != EchoColors.InkPrimary) {
        accentColor.copy(alpha = 0.16f)
    } else {
        EchoColors.PineTealSoftBg
    }
    val checkedText = if (accentColor != EchoColors.InkPrimary) {
        accentColor
    } else {
        EchoColors.PineTealAccent
    }
    val borderColor = if (active) {
        checkedText.copy(alpha = 0.65f)
    } else {
        EchoColors.GlassDivider
    }

    ToggleButton(
        checked = active,
        onCheckedChange = { onClick() },
        modifier = modifier.border(
            width = if (active) 1.25.dp else 0.9.dp,
            color = borderColor,
            shape = shape,
        ),
        colors = ToggleButtonDefaults.toggleButtonColors(
            checkedContainerColor = checkedBg,
            checkedContentColor = checkedText,
            uncheckedContainerColor = EchoColors.GlassPillLight,
            uncheckedContentColor = inactiveLabelColor,
        ),
        size = ToggleButtonDefaults.toggleButtonSize(minWidth = 54.dp, minHeight = 36.dp),
        leadingIcon = leadingIcon,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
        shape = shape,
        gap = 6.dp,
    ) {
        Text(
            text = text,
            color = if (active) checkedText else inactiveLabelColor,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Circular frosted spatial icon button wrapping native PICO [IconButton].
 */
@Composable
fun EchoSpatialIconButton(
    icon: EchoIcon,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 18.dp,
    tint: Color = EchoColors.InkPrimary,
    containerColor: Color = EchoColors.GlassPillLight,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.border(0.9.dp, EchoColors.GlassDivider, CircleShape),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = containerColor,
            contentColor = tint,
        ),
        size = IconButtonDefaults.iconButtonSize(width = size, height = size),
        shape = CircleShape,
        enabled = enabled,
    ) {
        EchoVectorIcon(
            icon = icon,
            tint = tint,
            size = iconSize,
        )
    }
}

/**
 * Toggleable circular frosted spatial icon button wrapping native PICO [ToggleIconButton].
 */
@Composable
fun EchoSpatialToggleIconButton(
    icon: EchoIcon,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    activeTint: Color = EchoColors.PineTealAccent,
    inactiveTint: Color = EchoColors.InkSecondary,
) {
    val activeBg = activeTint.copy(alpha = 0.16f)
    ToggleIconButton(
        checked = checked,
        onCheckedChange = { onClick() },
        modifier = modifier.border(
            width = if (checked) 1.2.dp else 0.9.dp,
            color = if (checked) activeTint.copy(alpha = 0.55f) else EchoColors.GlassDivider,
            shape = CircleShape,
        ),
        colors = ToggleButtonDefaults.toggleButtonColors(
            checkedContainerColor = activeBg,
            checkedContentColor = activeTint,
            uncheckedContainerColor = EchoColors.GlassPillLight,
            uncheckedContentColor = inactiveTint,
        ),
        size = IconButtonDefaults.iconButtonSize(width = size, height = size),
        shape = CircleShape,
    ) {
        EchoVectorIcon(
            icon = icon,
            tint = if (checked) activeTint else inactiveTint,
            size = iconSize,
            filled = checked,
        )
    }
}

/**
 * Compact badge chip for deck tags, FSRS states, and part-of-speech pills.
 */
@Composable
fun EchoBadgeChip(
    text: String,
    color: Color = EchoColors.InkSecondary,
    backgroundColor: Color = EchoColors.GlassPillLight,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(percent = 50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor)
            .border(
                width = 0.75.dp,
                color = color.copy(alpha = 0.22f),
                shape = shape,
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Spatial circular progress ring with soft frosted track, luminous progress arc,
 * and centered primary/secondary metrics.
 */
@Composable
fun CircularProgressRing(
    progress: Float,
    accentColor: Color,
    centerLabel: String,
    subLabel: String = "",
    size: Dp = 128.dp,
    modifier: Modifier = Modifier,
) {
    val clampedProgress = progress.coerceIn(0f, 1f)
    val isCompactRing = size < 100.dp

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = (size.toPx() * 0.095f).coerceIn(6.dp.toPx(), 14.dp.toPx())
            val inset = strokePx * 0.7f
            val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
            val topLeft = Offset(inset, inset)

            // Frosted ice-mist track
            drawArc(
                color = Color(0x1E18212F),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )

            if (clampedProgress > 0.001f) {
                val sweep = 360f * clampedProgress
                // Subtle luminous halo under the progress arc
                drawArc(
                    color = accentColor.copy(alpha = 0.20f),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx * 1.45f, cap = StrokeCap.Round),
                )
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            Text(
                text = centerLabel,
                color = EchoColors.InkPrimary,
                fontSize = if (isCompactRing) 18.sp else 24.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            if (subLabel.isNotBlank()) {
                Text(
                    text = subLabel,
                    color = EchoColors.InkSecondary,
                    fontSize = if (isCompactRing) 10.sp else 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
