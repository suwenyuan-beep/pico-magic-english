package com.echoloci.spatial.ui.stage

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.echoloci.spatial.game.VoiceDefenseEngine
import com.echoloci.spatial.model.AppScreen
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.MagicPlayKind
import com.echoloci.spatial.model.VoiceDefensePhase
import com.echoloci.spatial.model.WordGameKind
import com.echoloci.spatial.state.EchoLociStore
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoBadgeChip
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.flow.StateFlow

/**
 * Compact spatial tactical HUD for 1v1 Duel (`VOICE_DEFENSE`, fixed on the arena left flank so
 * the opponent mage, enemy HP bar, and incoming bullets are 100% unobstructed) and Voice Agent
 * (`VOICE_CANNON`, anchored smoothly to the outer-left side of the player's left hand/wrist).
 */
@Composable
fun SpatialGameTopStatusBar(
    state: EchoLociUiState,
    liveTelemetryFlow: StateFlow<EchoLociStore.VoiceCannonLiveTelemetry>,
    onDefenseHint: () -> Unit = {},
    onDefenseRecenter: () -> Unit = {},
    onDefenseReturnReady: () -> Unit = {},
    onAgentTogglePause: () -> Unit = {},
    onAgentRestart: () -> Unit = {},
    onExitHome: () -> Unit = {},
) {
    val liveTelemetry by liveTelemetryFlow.collectAsState()
    val shape = RoundedCornerShape(22.dp)
    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0x58142240),
            Color(0x680B1326),
        ),
    )

    val panelWidth = if (state.screen == AppScreen.VOICE_DEFENSE) 276.dp else 232.dp
    Column(
        modifier = Modifier
            .width(panelWidth)
            .clip(shape)
            .background(bgBrush)
            .border(1.2.dp, Color(0x78E8CA82), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (state.screen) {
            AppScreen.VOICE_DEFENSE -> {
                val hud = state.voiceDefenseHud
                val isDuel = hud.gameKind == WordGameKind.DUEL
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isDuel) "⚡ 我方状态" else "⚔️ W${hud.wave}",
                        color = EchoColors.GoldAccent,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val meter = maxOf((liveTelemetry.rms * 3.8f).coerceIn(0f, 1f), (hud.liveRms * 3.8f).coerceIn(0f, 1f)).coerceIn(0.05f, 1f)
                    HudMicMeter(active = hud.micActive, level = meter)
                }

                if (isDuel) {
                    // Symmetrical SAO Player ("Pico") HP panel on the left flank
                    SaoDuelCombatantBar(
                        name = "Pico",
                        hp = hud.duelPlayerHp,
                        maxHp = hud.duelPlayerMaxHp,
                        isPlayer = true,
                        portrait = null,
                        large = true,
                    )
                } else {
                    val hearts = buildString {
                        repeat(hud.lives.coerceAtLeast(0)) { append("❤️") }
                        repeat((hud.maxLives - hud.lives).coerceAtLeast(0)) { append("🤍") }
                    }
                    Text(
                        text = hearts,
                        color = Color(0xFFFB7185),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x38111E38))
                        .border(0.8.dp, Color(0x38E8CA82), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HudMetricChip(label = "积分", value = "${hud.score}", accent = EchoColors.GoldAccent)
                    val mult = hud.combo.coerceIn(1, VoiceDefenseEngine.MAX_COMBO_MULTIPLIER)
                    HudMetricChip(label = "倍率", value = "×$mult", accent = Color(0xFFF472B6))
                }

                // Full-width Hint button on left panel (Exit moved symmetrically to right opponent panel)
                HudCompactActionChip(
                    text = "💡 提示",
                    accent = EchoColors.GoldAccent,
                    onClick = onDefenseHint,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            AppScreen.VOICE_CANNON -> {
                val agent = state.voiceAgentHud
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "🎯 第${agent.stage}关",
                        color = Color(0xFF38BDF8),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val stageShortProgress = agent.stagePhaseLabel.substringAfterLast("·").trim()
                    if (stageShortProgress.isNotBlank()) {
                        Text(
                            text = stageShortProgress,
                            color = EchoColors.GoldAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    val meter = com.echoloci.spatial.audio.VoiceLoudnessMapper
                        .rmsToNormalized(liveTelemetry.rms)
                        .coerceIn(0.06f, 1f)
                    HudMicMeter(active = state.voiceCannonMicActive, level = meter)
                }

                if (state.magicPlayKind == MagicPlayKind.AGENT) {
                    val hearts = buildString {
                        repeat(agent.hp.coerceAtLeast(0)) { append("❤️") }
                        repeat((agent.maxHp - agent.hp).coerceAtLeast(0)) { append("🤍") }
                    }
                    val handModeLabel = when (agent.activeHandMode) {
                        "RIGHT_CARD_PALM" -> "🖐 词卡手掌"
                        "LEFT_SHIELD_PALM" -> "🛡️ 左掌护盾"
                        "KAMEHAMEHA" -> "🙌 双掌冲击波"
                        else -> "🔫 指枪连射"
                    }
                    val handModeColor = when (agent.activeHandMode) {
                        "RIGHT_CARD_PALM" -> EchoColors.GoldAccent
                        "LEFT_SHIELD_PALM" -> Color(0xFF34D399)
                        "KAMEHAMEHA" -> Color(0xFF38BDF8)
                        else -> Color(0xFFCBD5E1)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (agent.invulnerable) Color(0x55E11D48) else Color.Transparent)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = hearts,
                            color = Color(0xFFFB7185),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = handModeLabel,
                            color = handModeColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x38111E38))
                            .border(0.8.dp, Color(0x38E8CA82), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HudMetricChip(label = "积分", value = "${agent.score}", accent = EchoColors.GoldAccent)
                        HudMetricChip(
                            label = "倍率",
                            value = "×${"%.1f".format(agent.scoreMultiplier)}",
                            accent = Color(0xFFF472B6),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(Color(0x420C1528))
                            .border(0.8.dp, Color(0x3893C5FD), RoundedCornerShape(11.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val leftCol = if (agent.leftWeaponName.contains("散弹")) Color(0xFFFB923C) else Color(0xFF93C5FD)
                        val rightCol = if (agent.rightWeaponName.contains("冲锋")) Color(0xFF38BDF8) else Color(0xFF93C5FD)
                        Text(
                            text = "左 ${agent.leftWeaponName} ${agent.leftAmmo}/${agent.leftAmmoMax}",
                            color = leftCol,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            text = "右 ${agent.rightWeaponName} ${agent.rightAmmo}/${agent.rightAmmoMax}",
                            color = rightCol,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HudCompactActionChip(
                            text = if (agent.paused) "▶ 继续" else "⏸ 暂停",
                            accent = Color(0xFF38BDF8),
                            onClick = onAgentTogglePause,
                            modifier = Modifier.weight(1f),
                        )
                        HudCompactActionChip(
                            text = "🔄 重开",
                            accent = EchoColors.GoldAccent,
                            onClick = onAgentRestart,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HudCompactActionChip(
                        text = "↩ 返回主页",
                        accent = Color(0xFFFB7185),
                        onClick = onExitHome,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            else -> Unit
        }
    }
}

/**
 * Giant world-fixed RIGHT-flank SAO Opponent Mage HP panel for 1v1 Duel (replaces overhead HP bar).
 */
@Composable
fun SpatialDuelRightOpponentHud(
    state: EchoLociUiState,
    onExitHome: () -> Unit = {},
) {
    val hud = state.voiceDefenseHud
    val ctx = LocalContext.current
    val enemyPortrait by produceState<ImageBitmap?>(initialValue = null, key1 = hud.duelEnemyId) {
        value = if (hud.duelEnemyId.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    ctx.assets.open("duel_sprites/${hud.duelEnemyId}_idle.webp").use { stream ->
                        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                        val full = BitmapFactory.decodeStream(stream, null, opts) ?: return@use null
                        val cropSize = minOf(full.width, (full.height * 0.36f).toInt()).coerceAtLeast(32)
                        val cropX = ((full.width - cropSize) / 2).coerceAtLeast(0)
                        val cropY = (full.height * 0.04f).toInt().coerceIn(0, (full.height - cropSize).coerceAtLeast(0))
                        val headBmp = android.graphics.Bitmap.createBitmap(full, cropX, cropY, cropSize, cropSize)
                        if (headBmp !== full) full.recycle()
                        headBmp.asImageBitmap()
                    }
                }.getOrNull()
            }
        }
    }
    val shape = RoundedCornerShape(22.dp)
    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0x581F1530),
            Color(0x680E0B1D),
        ),
    )
    Column(
        modifier = Modifier
            .width(276.dp)
            .clip(shape)
            .background(bgBrush)
            .border(1.2.dp, Color(0x88F472B6), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (hud.duelIsBoss) "👑 BOSS 对手" else "⚔️ 对决对手",
                color = Color(0xFFFDA4AF),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "第 ${hud.wave} 关",
                color = EchoColors.GoldAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        SaoDuelCombatantBar(
            name = hud.duelEnemyName.ifBlank { "对手" },
            hp = hud.duelEnemyHp,
            maxHp = hud.duelEnemyMaxHp,
            isPlayer = false,
            portrait = enemyPortrait,
            large = true,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x38221330))
                .border(0.8.dp, Color(0x38F472B6), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HudMetricChip(
                label = "词咒",
                value = "${hud.duelOrbsCleared}/${hud.duelOrbsTotal.coerceAtLeast(1)}",
                accent = Color(0xFF7DD3FC),
            )
            HudMetricChip(
                label = "倒计时",
                value = "${hud.duelTurnTimeLeftSec.coerceAtLeast(0f).toInt()}s",
                accent = if (hud.duelTurnTimeLeftSec <= 4.0f) Color(0xFFFB7185) else EchoColors.GoldAccent,
            )
        }
        HudCompactActionChip(
            text = "↩ 退出",
            accent = Color(0xFFFB7185),
            onClick = onExitHome,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Tilted front-lower playing-card hand dock for Voice Agent (`VOICE_CANNON`):
 * displays the 3 Word-Card Cannon cards like fanned playing cards + the Kamehameha ultimate phrase bar.
 */
@Composable
fun SpatialAgentPlayingCardDock(
    state: EchoLociUiState,
    liveTelemetryFlow: StateFlow<EchoLociStore.VoiceCannonLiveTelemetry>,
    onSpeakWord: (String) -> Unit = {},
    onAgentTogglePause: () -> Unit = {},
    onAgentRestart: () -> Unit = {},
    onExitHome: () -> Unit = {},
) {
    val agent = state.voiceAgentHud
    if (agent.isCountingDown) return
    val liveTelemetry by liveTelemetryFlow.collectAsState()

    val suits = listOf("♠", "♥", "♦")
    val angles = listOf(-6f, 0f, 6f)

    Column(
        modifier = Modifier
            .width(588.dp)
            .padding(top = 20.dp, start = 16.dp, end = 16.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (agent.wordCards.isNotEmpty()) {
            val palmActive = agent.activeHandMode == "RIGHT_CARD_PALM"
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Bottom,
            ) {
                agent.wordCards.take(3).forEachIndexed { idx, card ->
                    val highlight = palmActive
                    val cardShape = RoundedCornerShape(16.dp)
                    val cardBg = if (highlight) {
                        Brush.verticalGradient(listOf(Color(0xE04A3410), Color(0xEB221936)))
                    } else {
                        Brush.verticalGradient(listOf(Color(0x8812213C), Color(0x9E091224)))
                    }
                    val borderCol = if (highlight) Color(0xFFFDE047) else Color(0x5560A5FA)
                    val activeScale = if (highlight) 1.045f else 1.0f
                    Column(
                        modifier = Modifier
                            .width(156.dp)
                            .height(114.dp)
                            .graphicsLayer {
                                rotationZ = angles.getOrElse(idx) { 0f }
                                scaleX = activeScale
                                scaleY = activeScale
                            }
                            .clip(cardShape)
                            .background(cardBg)
                            .border(if (highlight) 2.4.dp else 1.1.dp, borderCol, cardShape)
                            .clickable { onSpeakWord(card.word) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = suits.getOrElse(idx) { "✦" },
                                color = if (highlight) Color(0xFFFDE047) else Color(0xFF60A5FA),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = if (highlight) "🔥 念出开炮" else "未激活",
                                color = if (highlight) Color(0xFFFEF08A) else Color(0xFF93C5FD),
                                fontSize = 10.5.sp,
                                fontWeight = if (highlight) FontWeight.ExtraBold else FontWeight.SemiBold,
                            )
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = card.word.uppercase(),
                                color = if (highlight) Color(0xFFFFFBEB) else Color(0xFFDCEAFE),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (card.meaningZh.isNotBlank()) {
                                Text(
                                    text = card.meaningZh,
                                    color = if (highlight) Color(0xFFFDE68A) else EchoColors.InkSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (highlight) 3.dp else 2.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (highlight) Color(0xFFFDE047) else Color(0x4460A5FA)),
                        )
                    }
                }
            }
        }

        if (agent.kamehamehaPhrase.isNotBlank()) {
            val energyMax = agent.kamehamehaEnergyMax.coerceAtLeast(1)
            val energyNow = agent.kamehamehaEnergy.coerceIn(0, energyMax)
            val kameReady = energyNow >= energyMax
            val isDualPalm = agent.activeHandMode == "KAMEHAMEHA"
            val isFiring = agent.kamehamehaFiringSec > 0f
            val kameActive = (isDualPalm && kameReady) || isFiring
            val pillShape = RoundedCornerShape(16.dp)
            val pillBg = if (kameActive) {
                Brush.horizontalGradient(listOf(Color(0xE04A3410), Color(0xEB221936)))
            } else {
                Brush.horizontalGradient(listOf(Color(0x8812213C), Color(0x9E091224)))
            }
            val pillBorder = if (kameActive) Color(0xFFFDE047) else Color(0x5560A5FA)
            val pillScale = if (kameActive) 1.04f else 1.0f
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = pillScale
                        scaleY = pillScale
                    }
                    .clip(pillShape)
                    .background(pillBg)
                    .border(
                        width = if (kameActive) 2.4.dp else 1.1.dp,
                        color = pillBorder,
                        shape = pillShape,
                    )
                    .clickable {
                        if (kameReady || isFiring) onSpeakWord(agent.kamehamehaPhrase)
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = when {
                            isFiring -> "🌊 释放中"
                            kameActive -> "🔥 念出开炮"
                            kameReady -> "🙌 未激活"
                            else -> "⚡ $energyNow/$energyMax · 未激活"
                        },
                        color = if (kameActive) Color(0xFFFEF08A) else Color(0xFF93C5FD),
                        fontSize = 11.5.sp,
                        fontWeight = if (kameActive) FontWeight.ExtraBold else FontWeight.Bold,
                        maxLines = 1,
                    )
                    if (!kameReady && !isFiring) {
                        Box(
                            modifier = Modifier
                                .width(52.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0x33FFFFFF)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(energyNow.toFloat() / energyMax.toFloat())
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xFF60A5FA)),
                            )
                        }
                    }
                }
                if (kameReady || isFiring) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = agent.kamehamehaPhrase,
                        color = if (kameActive) Color(0xFFFFFBEB) else Color(0xFFDCEAFE),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (agent.kamehamehaPhraseMeaning.isNotBlank()) {
                        Text(
                            text = agent.kamehamehaPhraseMeaning,
                            color = if (kameActive) Color(0xFFFDE68A) else EchoColors.InkSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = "击败敌人恢复能量",
                        color = EchoColors.InkMuted,
                        fontSize = 11.5.sp,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                    )
                }
            }
        }

        // Unified centered tactical HUD bar (moved from left wrist to bottom of playing-card dock)
        val hudShape = RoundedCornerShape(16.dp)
        val hearts = buildString {
            repeat(agent.hp.coerceAtLeast(0)) { append("❤️") }
            repeat((agent.maxHp - agent.hp).coerceAtLeast(0)) { append("🤍") }
        }
        val handModeLabel = when (agent.activeHandMode) {
            "RIGHT_CARD_PALM" -> "🖐 词卡手掌"
            "LEFT_SHIELD_PALM" -> "🛡️ 左掌护盾"
            "KAMEHAMEHA" -> "🙌 双掌冲击波"
            else -> "🔫 指枪连射"
        }
        val handModeColor = when (agent.activeHandMode) {
            "RIGHT_CARD_PALM" -> EchoColors.GoldAccent
            "LEFT_SHIELD_PALM" -> Color(0xFF34D399)
            "KAMEHAMEHA" -> Color(0xFF38BDF8)
            else -> Color(0xFFCBD5E1)
        }
        val stageShortProgress = agent.stagePhaseLabel.substringAfterLast("·").trim()
        val meter = com.echoloci.spatial.audio.VoiceLoudnessMapper
            .rmsToNormalized(liveTelemetry.rms)
            .coerceIn(0.06f, 1f)

        // Single-row compact tactical bar (ammo is already shown on the hands)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(hudShape)
                .background(
                    if (agent.invulnerable) {
                        Brush.verticalGradient(colors = listOf(Color(0x88E11D48), Color(0x889F1239)))
                    } else {
                        Brush.verticalGradient(colors = listOf(Color(0x6E13203D), Color(0x80091124)))
                    },
                )
                .border(1.dp, Color(0x5593C5FD), hudShape)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "🎯 第${agent.stage}关",
                    color = Color(0xFF38BDF8),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (stageShortProgress.isNotBlank()) {
                    Text(
                        text = stageShortProgress,
                        color = EchoColors.GoldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = hearts,
                color = Color(0xFFFB7185),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = handModeLabel,
                color = handModeColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "积分 ${agent.score}",
                    color = EchoColors.GoldAccent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "×${"%.1f".format(agent.scoreMultiplier)}",
                    color = Color(0xFFF472B6),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                HudMicMeter(active = state.voiceCannonMicActive, level = meter)
                HudCompactActionChip(
                    text = if (agent.paused) "▶ 继续" else "⏸ 暂停",
                    accent = Color(0xFF38BDF8),
                    onClick = onAgentTogglePause,
                )
            }
        }
    }
}

/**
 * Centered eye-level translucent glass pause menu displayed when Voice Agent is paused.
 */
@Composable
fun SpatialAgentPausePanel(
    stage: Int,
    score: Int,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onExitHome: () -> Unit,
) {
    val panelShape = RoundedCornerShape(28.dp)
    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0x66121F3B),
            Color(0x78091022),
        ),
    )
    Column(
        modifier = Modifier
            .width(420.dp)
            .clip(panelShape)
            .background(bgBrush)
            .border(1.4.dp, Color(0x88E8CA82), panelShape)
            .padding(horizontal = 26.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EchoBadgeChip(
            text = "⏸ 词咒特工 · 已暂停",
            color = Color(0xFF38BDF8),
            backgroundColor = Color(0x2838BDF8),
        )
        Text(
            text = "第 $stage 关 · 当前积分 $score",
            color = EchoColors.InkPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoAccentButton(
                text = "▶ 继续战斗",
                accentColor = Color(0xFF38BDF8),
                onClick = onResume,
            )
            EchoSecondaryPill(
                text = "🔄 重玩",
                accentColor = EchoColors.GoldAccent,
                onClick = onRestart,
            )
            EchoSecondaryPill(
                text = "↩ 退出",
                accentColor = EchoColors.InkSecondary,
                onClick = onExitHome,
            )
        }
    }
}

/**
 * Centered eye-level exit confirmation modal for 1v1 Duel. Appears directly in front of the
 * player without pausing the live duel, letting them either resume or confirm exit to Home.
 */
@Composable
fun SpatialDuelExitConfirmModal(
    onContinue: () -> Unit,
    onConfirmExit: () -> Unit,
) {
    val panelShape = RoundedCornerShape(28.dp)
    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xD8121F3B),
            Color(0xE8091022),
        ),
    )
    Column(
        modifier = Modifier
            .width(420.dp)
            .clip(panelShape)
            .background(bgBrush)
            .border(1.4.dp, Color(0xAAFB7185), panelShape)
            .padding(horizontal = 26.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EchoBadgeChip(
            text = "⚔ 词咒对决",
            color = Color(0xFFFB7185),
            backgroundColor = Color(0x28FB7185),
        )
        Text(
            text = "退出本局对决？",
            color = EchoColors.InkPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "对决仍在进行中，确定要返回主页吗？",
            color = EchoColors.InkSecondary,
            fontSize = 14.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoAccentButton(
                text = "▶ 继续游戏",
                accentColor = Color(0xFF38BDF8),
                onClick = onContinue,
            )
            EchoSecondaryPill(
                text = "↩ 确认退出",
                accentColor = Color(0xFFFB7185),
                onClick = onConfirmExit,
            )
        }
    }
}

/**
 * Centered eye-level settlement panel displayed directly in front of the player when a 1v1 Duel
 * or Voice Agent match finishes (Victory or Game Over).
 */
@Composable
fun SpatialGameSettlementPanel(
    state: EchoLociUiState,
    onRestartDefense: () -> Unit = {},
    onNextDefenseStage: () -> Unit = onRestartDefense,
    onDefenseReturnReady: () -> Unit = {},
    onRestartAgent: () -> Unit = {},
    onExitHome: () -> Unit = {},
) {
    val panelShape = RoundedCornerShape(28.dp)
    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0x66121F3B),
            Color(0x7A091022),
        ),
    )

    Column(
        modifier = Modifier
            .width(520.dp)
            .clip(panelShape)
            .background(bgBrush)
            .border(1.5.dp, Color(0x88E6BE65), panelShape)
            .padding(horizontal = 28.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (state.screen) {
            AppScreen.VOICE_DEFENSE -> {
                val hud = state.voiceDefenseHud
                val totalStages = com.echoloci.spatial.game.DuelCharacterRoster.characters.size
                val isVictory = hud.phase == VoiceDefensePhase.GAME_OVER &&
                    hud.duelPlayerHp > 0 &&
                    hud.duelEnemyHp <= 0
                val isFinalStage = hud.wave >= totalStages
                val isNewRecord = hud.score > 0 && hud.score >= state.settings.voiceDefenseOverallBestScore
                val titleAccent = if (isVictory) EchoColors.GoldAccent else Color(0xFFFB7185)

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EchoBadgeChip(
                        text = if (isVictory) "🏆 1V1 词咒对决 · 胜利结算" else "💥 1V1 词咒对决 · 战败结算",
                        color = titleAccent,
                        backgroundColor = titleAccent.copy(alpha = 0.16f),
                    )
                    if (isNewRecord) {
                        EchoBadgeChip(
                            text = "🎉 新纪录",
                            color = Color(0xFFFDE68A),
                            backgroundColor = Color(0x38F59E0B),
                        )
                    }
                }
                Text(
                    text = if (isVictory) "恭喜击败 ${hud.duelEnemyName.ifBlank { "女魔导师" }}！" else "惜败于 ${hud.duelEnemyName.ifBlank { "女魔导师" }}",
                    color = EchoColors.InkPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x46121F3B))
                        .border(1.dp, Color(0x4DE8CA82), RoundedCornerShape(18.dp))
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SettlementStatItem("本局积分", "${hud.score}", EchoColors.GoldAccent)
                    SettlementStatItem("历史最高", "${maxOf(hud.score, state.settings.voiceDefenseOverallBestScore)}", Color(0xFF38BDF8))
                    SettlementStatItem("挑战关卡", "第 ${hud.wave} 关", Color(0xFFA78BFA))
                    SettlementStatItem("最高连击", "${hud.maxCombo} 连", Color(0xFF34D399))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EchoAccentButton(
                        text = when {
                            isVictory && !isFinalStage -> "⚔️ 继续下一战"
                            isVictory -> "🏆 再战第${totalStages}关"
                            else -> "🔁 重新挑战"
                        },
                        accentColor = titleAccent,
                        onClick = if (isVictory && !isFinalStage) onNextDefenseStage else onRestartDefense,
                    )
                    EchoSecondaryPill(
                        text = "📋 返回选关",
                        accentColor = Color(0xFF93C5FD),
                        onClick = onDefenseReturnReady,
                    )
                    EchoSecondaryPill(
                        text = "↩ 返回主页",
                        accentColor = EchoColors.InkSecondary,
                        onClick = onExitHome,
                    )
                }
            }

            AppScreen.VOICE_CANNON -> {
                val agent = state.voiceAgentHud
                val isNewRecord = agent.score > 0 && agent.score >= state.settings.voiceAgentBestScore
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EchoBadgeChip(
                        text = "🎯 词咒特工 · 行动结算",
                        color = EchoColors.GoldAccent,
                        backgroundColor = EchoColors.GoldSoftBg,
                    )
                    if (isNewRecord) {
                        EchoBadgeChip(
                            text = "🎉 新纪录",
                            color = Color(0xFFFDE68A),
                            backgroundColor = Color(0x38F59E0B),
                        )
                    }
                }
                Text(
                    text = if (isNewRecord) "特工任务完成 · 刷新纪录！" else "特工任务结束",
                    color = EchoColors.InkPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x46121F3B))
                        .border(1.dp, Color(0x4DE8CA82), RoundedCornerShape(18.dp))
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SettlementStatItem("本局积分", "${agent.score}", EchoColors.GoldAccent)
                    SettlementStatItem("历史最高", "${maxOf(agent.score, state.settings.voiceAgentBestScore)}", Color(0xFF38BDF8))
                    SettlementStatItem("抵达关卡", "第 ${agent.stage} 关", Color(0xFFA78BFA))
                    SettlementStatItem("最高连击", "${agent.maxCombo} 连", Color(0xFF34D399))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EchoAccentButton(
                        text = "🔄 重玩",
                        accentColor = EchoColors.GoldAccent,
                        onClick = onRestartAgent,
                    )
                    EchoSecondaryPill(
                        text = "↩ 退出",
                        accentColor = EchoColors.InkSecondary,
                        onClick = onExitHome,
                    )
                }
            }

            else -> Unit
        }
    }
}

@Composable
private fun SaoDuelCombatantBar(
    name: String,
    hp: Int,
    maxHp: Int,
    isPlayer: Boolean,
    portrait: ImageBitmap?,
    large: Boolean = false,
) {
    val hpFrac = if (maxHp > 0) (hp.toFloat() / maxHp.toFloat()).coerceIn(0f, 1f) else 0f
    val barColor = if (isPlayer) {
        when {
            hpFrac <= 0.28f -> Color(0xFFFB7185)
            hpFrac <= 0.55f -> Color(0xFFFBBF24)
            else -> Color(0xFF34D399)
        }
    } else {
        when {
            hpFrac <= 0.30f -> Color(0xFFEF4444)
            hpFrac <= 0.60f -> Color(0xFFF97316)
            else -> Color(0xFFF43F5E)
        }
    }
    val rimColor = if (isPlayer) Color(0xCC38BDF8) else Color(0xCCF472B6)
    val avatarSize = if (large) 50.dp else 34.dp
    val barHeight = if (large) 16.dp else 8.dp
    val nameFont = if (large) 18.sp else 12.5.sp
    val hpFont = if (large) 16.sp else 11.5.sp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x46101C36))
            .border(1.1.dp, rimColor.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            .padding(horizontal = if (large) 11.dp else 8.dp, vertical = if (large) 10.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(avatarSize)
                .clip(CircleShape)
                .background(if (isPlayer) Color(0xFF0EA5E9) else Color(0xFF1E293B))
                .border(1.8.dp, rimColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (portrait != null) {
                Image(
                    bitmap = portrait,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = if (isPlayer) "P" else "M",
                    color = Color.White,
                    fontSize = if (large) 22.sp else 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(if (large) 7.dp else 4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = name,
                    color = EchoColors.InkPrimary,
                    fontSize = nameFont,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$hp/$maxHp",
                    color = barColor,
                    fontSize = hpFont,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0x42FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(hpFrac.coerceAtLeast(if (hp > 0) 0.03f else 0f))
                        .height(barHeight)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(barColor.copy(alpha = 0.85f), barColor)
                            )
                        ),
                )
            }
        }
    }
}

@Composable
private fun SettlementStatItem(
    label: String,
    value: String,
    accent: Color,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = value,
            color = accent,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            color = EchoColors.InkSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun HudCompactActionChip(
    text: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chipShape = RoundedCornerShape(13.dp)
    Box(
        modifier = modifier
            .clip(chipShape)
            .background(accent.copy(alpha = 0.20f))
            .border(1.dp, accent.copy(alpha = 0.62f), chipShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color(0xFFFDF8EB),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun HudMetricChip(
    label: String,
    value: String,
    accent: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            color = EchoColors.InkSecondary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = value,
            color = accent,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun HudMicMeter(
    active: Boolean,
    level: Float,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = if (active) "🎙️" else "🔇",
            color = if (active) Color(0xFF34D399) else Color(0xFF94A3B8),
            fontSize = 12.sp,
        )
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(7.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x36FFFFFF)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (active) level else 0.05f)
                    .height(7.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (active) Color(0xFF34D399) else Color(0xFF64748B)),
            )
        }
    }
}
