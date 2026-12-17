package com.echoloci.spatial.ui.stage

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.spatial.model.AppScreen
import com.echoloci.spatial.model.CompanionMentorCatalog
import com.echoloci.spatial.model.CompanionMentorSpec
import com.echoloci.spatial.model.CompanionMood
import com.echoloci.spatial.model.CompanionVoiceLine
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.platform.LaunchActivity
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.echoloci.spatial.ui.theme.EchoColors
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap

private object CompanionSpriteBitmapCache {
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    fun load(context: android.content.Context, assetPath: String): ImageBitmap? {
        cache[assetPath]?.let { return it }
        return runCatching {
            context.assets.open(assetPath).use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        }.getOrNull()?.also { bmp ->
            if (cache.size > 40) {
                cache.clear()
            }
            cache[assetPath] = bmp
        }
    }
}

/**
 * Standalone, detached 2nd Planar `WindowContainer` for the Magical Girl Companion Mentor.
 * Freely movable anywhere in MR space, summoned by pinch-tapping the Home 3D Grimoire.
 */
private var lastWelcomedMentorId: String? = null

@Composable
fun CompanionMentorWindow() {
    val context = LocalContext.current
    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val state by store.state.collectAsState()
    val isMainWindowOpen by store.mainWindowOpen.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val closeSeq by store.companionWindowCloseSeq.collectAsState()
    val initialCloseSeq = remember { store.companionWindowCloseSeq.value }

    DisposableEffect(store) {
        store.setCompanionWindowOpen(true)
        onDispose {
            store.setCompanionWindowOpen(false)
        }
    }

    LaunchedEffect(closeSeq) {
        if (closeSeq > initialCloseSeq) {
            runCatching { navigator.closeWindowContainer() }
        }
    }

    HomeCompanionMentorPanel(
        state = state,
        isMainWindowOpen = isMainWindowOpen,
        onReopenMainWindow = {
            val opened = runCatching {
                navigator.openWindowContainer(
                    EchoWindows.MAIN_VOLUME_REOPEN,
                    tag = EchoWindows.MAIN_VOLUME_REOPEN,
                )
                true
            }.getOrDefault(false)
            if (!opened) {
                runCatching {
                    val intent = Intent(context, LaunchActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    context.startActivity(intent)
                }
            }
        },
        onSelectMentor = { mentorId -> store.selectCompanionMentor(mentorId) },
        onSpeakLine = { text, assetPath, pauseStudy, playBurstSfx ->
            store.speakCompanionLine(
                text = text,
                assetPath = assetPath,
                pauseStudyWhileSpeaking = pauseStudy,
                playBurstSfx = playBurstSfx,
            )
        },
        modifier = Modifier.fillMaxSize(),
    )
}

private const val RAPID_BURST_TAP_COUNT = 8
private const val RAPID_BURST_WINDOW_MS = 8000L

/**
 * Frameless full-body Magical Girl companion panel:
 * - Dialogue bubble floats ABOVE the character's head and auto-hides cleanly when silent.
 * - Zero speaker/replay button: tap the character directly to interact & hear a new line.
 * - Speaks persona-specific Qwen3-TTS lines on Home welcome, taps, and SHADOWING_STUDY praise.
 * - Hidden Easter egg on Home: rapid 10 taps within 4 seconds triggers outfit burst + shy voice,
 *   and switching to another mentor restores the intact state.
 */
@Composable
fun HomeCompanionMentorPanel(
    state: EchoLociUiState,
    isMainWindowOpen: Boolean = true,
    onReopenMainWindow: () -> Unit = {},
    onSelectMentor: (String) -> Unit,
    onSpeakLine: (String, String?, Boolean, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activeMentor = remember(state.settings.selectedCompanionId) {
        CompanionMentorCatalog.byId(state.settings.selectedCompanionId)
    }
    var wardrobeOpen by remember { mutableStateOf(false) }
    var tapIndex by remember(activeMentor.id) { mutableIntStateOf(-1) }
    var isOutfitBursted by remember(activeMentor.id) { mutableStateOf(false) }
    var burstShakeSeq by remember(activeMentor.id) { mutableIntStateOf(0) }
    val recentTapTimestamps = remember(activeMentor.id) { ArrayDeque<Long>() }
    val burstShakeX = remember(activeMentor.id) { Animatable(0f) }
    var speechSeq by remember { mutableLongStateOf(0L) }
    var speechVisible by remember { mutableStateOf(false) }
    var activeSpokenLine by remember { mutableStateOf("") }
    var activeSpokenMood by remember { mutableStateOf(CompanionMood.IDLE) }
    var studyMasteredInSession by remember { mutableIntStateOf(0) }
    var lastAbsorbEventId by remember { mutableLongStateOf(state.latestMindAbsorbEvent?.id ?: 0L) }
    var lastScreen by remember { mutableStateOf(state.screen) }

    fun triggerVoiceLine(
        voice: CompanionVoiceLine,
        pauseStudy: Boolean,
        playBurstSfx: Boolean = false,
    ) {
        activeSpokenLine = voice.text
        activeSpokenMood = voice.mood
        speechSeq += 1L
        onSpeakLine(voice.text, voice.assetPath, pauseStudy, playBurstSfx)
    }

    // Tactile shake feedback when the hidden 10-tap outfit burst triggers
    LaunchedEffect(burstShakeSeq) {
        if (burstShakeSeq > 0) {
            val offsets = listOf(-14f, 14f, -10f, 10f, -6f, 6f, 0f)
            for (target in offsets) {
                burstShakeX.animateTo(target, animationSpec = tween(durationMillis = 38))
            }
        }
    }

    // Auto-hide head-top speech bubble cleanly after speaking
    LaunchedEffect(speechSeq, wardrobeOpen) {
        if (wardrobeOpen) {
            speechVisible = false
            return@LaunchedEffect
        }
        if (speechSeq > 0L) {
            speechVisible = true
            val hideDelayMs = (activeSpokenLine.length * 165L + 1600L).coerceIn(3000L, 5400L)
            delay(hideDelayMs)
            speechVisible = false
        }
    }

    // Persona welcome greeting only on first launch or when switching to a different mentor;
    // returning from immersive mode restores the panel silently.
    LaunchedEffect(activeMentor.id) {
        tapIndex = -1
        if (lastWelcomedMentorId != activeMentor.id) {
            lastWelcomedMentorId = activeMentor.id
            val voice = CompanionMentorCatalog.welcomeVoiceLine(activeMentor, state)
            triggerVoiceLine(
                voice = voice,
                pauseStudy = state.screen == AppScreen.SHADOWING_STUDY,
            )
        }
    }

    // Gentle random ambient chatter on Home (45–90s interval, resets after every tap/speech)
    LaunchedEffect(activeMentor.id, state.screen, wardrobeOpen, speechSeq) {
        if (state.screen != AppScreen.HOME || wardrobeOpen) return@LaunchedEffect
        val waitMs = kotlin.random.Random.nextLong(45_000L, 90_000L)
        delay(waitMs)
        if (!speechVisible && !wardrobeOpen && state.screen == AppScreen.HOME) {
            val nextIdx = tapIndex + 1
            tapIndex = nextIdx
            val voice = if (isOutfitBursted) {
                CompanionMentorCatalog.burstTapVoiceLine(activeMentor, nextIdx)
            } else {
                CompanionMentorCatalog.tapVoiceLine(activeMentor, nextIdx)
            }
            triggerVoiceLine(
                voice = voice,
                pauseStudy = false,
            )
        }
    }

    // React when entering Study mode
    LaunchedEffect(state.screen) {
        val prev = lastScreen
        lastScreen = state.screen
        if (state.screen != AppScreen.SHADOWING_STUDY) {
            studyMasteredInSession = 0
        } else if (prev != AppScreen.SHADOWING_STUDY) {
            studyMasteredInSession = 0
            if (!state.settings.shadowingEnvironment.isImmersiveVirtual) {
                triggerVoiceLine(
                    voice = CompanionMentorCatalog.studyStartVoiceLine(activeMentor),
                    pauseStudy = false,
                )
            }
        }
    }

    // React only on exact single-session milestones (5, 10, 15, 20 mastered words)
    LaunchedEffect(state.latestMindAbsorbEvent?.id) {
        val evt = state.latestMindAbsorbEvent ?: return@LaunchedEffect
        if (evt.id == lastAbsorbEventId) return@LaunchedEffect
        lastAbsorbEventId = evt.id
        if (state.screen != AppScreen.SHADOWING_STUDY) return@LaunchedEffect
        studyMasteredInSession += 1
        val milestone = CompanionMentorCatalog.studyMilestoneVoiceLine(
            spec = activeMentor,
            milestoneCount = studyMasteredInSession,
        ) ?: return@LaunchedEffect
        triggerVoiceLine(
            voice = milestone,
            pauseStudy = false,
        )
    }

    val currentMood = if (speechVisible) activeSpokenMood else CompanionMood.IDLE
    val currentLine = activeSpokenLine.ifBlank { CompanionMentorCatalog.shortWelcomeLine(activeMentor, state) }

    val spriteBitmap = remember(activeMentor.id, currentMood, isOutfitBursted) {
        CompanionSpriteBitmapCache.load(context, activeMentor.spriteAssetPath(currentMood, damaged = isOutfitBursted))
            ?: CompanionSpriteBitmapCache.load(context, activeMentor.spriteAssetPath(CompanionMood.IDLE, damaged = isOutfitBursted))
            ?: CompanionSpriteBitmapCache.load(context, activeMentor.spriteAssetPath(CompanionMood.IDLE, damaged = false))
    }

    val accentColor = remember(activeMentor.accentHex) { Color(activeMentor.accentHex) }

    val infiniteTransition = rememberInfiniteTransition(label = "companion_breathe")
    val floatOffsetDp by infiniteTransition.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "float_y",
    )

    val unlockedCount = remember(
        state.settings.unlockedCompanionIds,
        state.cardsById,
        state.currentBookMemoryAnchors.size,
        state.settings.streakDays,
        state.settings.voiceDefenseOverallBestScore,
    ) {
        CompanionMentorCatalog.ALL.count { CompanionMentorCatalog.isUnlocked(it, state) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        if (wardrobeOpen) {
            CompanionWardrobeCard(
                state = state,
                activeMentorId = activeMentor.id,
                unlockedCount = unlockedCount,
                onSelectMentor = { mentor ->
                    onSelectMentor(mentor.id)
                    wardrobeOpen = false
                },
                onClose = { wardrobeOpen = false },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            // Subtle nocturnal starlight aura behind the standing full-body character
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 52.dp)
                    .size(270.dp)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.22f),
                                Color(0x1614213D),
                                Color.Transparent,
                            )
                        ),
                        shape = CircleShape,
                    ),
            )

            // Full-body standing portrait (tap character to speak & switch expression; rapid 10 taps on Home bursts outfit)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(top = 92.dp, bottom = 14.dp)
                    .offset(x = burstShakeX.value.dp, y = floatOffsetDp.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (!isOutfitBursted &&
                            (state.screen == AppScreen.HOME || state.screen == AppScreen.OPEN_BOOK)
                        ) {
                            val nowMs = System.currentTimeMillis()
                            recentTapTimestamps.addLast(nowMs)
                            while (recentTapTimestamps.isNotEmpty() &&
                                nowMs - recentTapTimestamps.first() > RAPID_BURST_WINDOW_MS
                            ) {
                                recentTapTimestamps.removeFirst()
                            }
                            if (recentTapTimestamps.size >= RAPID_BURST_TAP_COUNT) {
                                recentTapTimestamps.clear()
                                isOutfitBursted = true
                                tapIndex = -1
                                burstShakeSeq += 1
                                triggerVoiceLine(
                                    voice = CompanionMentorCatalog.burstShyVoiceLine(activeMentor),
                                    pauseStudy = false,
                                    playBurstSfx = true,
                                )
                                return@clickable
                            }
                        }

                        val nextIdx = tapIndex + 1
                        tapIndex = nextIdx
                        val voice = if (isOutfitBursted) {
                            CompanionMentorCatalog.burstTapVoiceLine(activeMentor, nextIdx)
                        } else {
                            CompanionMentorCatalog.tapVoiceLine(activeMentor, nextIdx)
                        }
                        triggerVoiceLine(
                            voice = voice,
                            pauseStudy = state.screen == AppScreen.SHADOWING_STUDY,
                        )
                    },
                contentAlignment = Alignment.BottomCenter,
            ) {
                AnimatedContent(
                    targetState = spriteBitmap,
                    transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
                    label = "companion_sprite_fade",
                ) { bmp ->
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = activeMentor.nameZh,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // Head-top floating dialogue bubble: visible ONLY while speaking, zero speaker/replay button
            AnimatedVisibility(
                visible = speechVisible,
                enter = fadeIn(tween(260)),
                exit = fadeOut(tween(420)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(top = 6.dp, start = 6.dp, end = 6.dp),
            ) {
                val bubbleShape = RoundedCornerShape(20.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(bubbleShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xEB101B34),
                                    Color(0xF2091022),
                                )
                            )
                        )
                        .border(1.2.dp, accentColor.copy(alpha = 0.62f), bubbleShape)
                        .padding(horizontal = 15.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = activeMentor.nameZh,
                            color = EchoColors.GoldAccent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            text = activeMentor.titleZh,
                            color = EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = currentLine,
                        color = Color(0xFFF6EFE0),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Bottom-left "Reopen Main Window" pill: shown ONLY when the primary window is closed
            val pillShape = RoundedCornerShape(50)
            AnimatedVisibility(
                visible = !isMainWindowOpen,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(180)),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 12.dp, start = 8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xEB1B2D52),
                                    Color(0xEB101B34),
                                )
                            )
                        )
                        .border(1.1.dp, EchoColors.GoldAccent.copy(alpha = 0.80f), pillShape)
                        .clickable { onReopenMainWindow() }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = "✦ 唤起主界面",
                        color = Color(0xFFFFE6A8),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Subtle bottom-right wardrobe switcher pill
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 12.dp, end = 8.dp)
                    .clip(pillShape)
                    .background(Color(0xCC0D162B))
                    .border(1.dp, accentColor.copy(alpha = 0.60f), pillShape)
                    .clickable { wardrobeOpen = true }
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "✦ 更换导师",
                    color = EchoColors.GoldAccent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "$unlockedCount/13",
                    color = EchoColors.InkSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun CompanionWardrobeCard(
    state: EchoLociUiState,
    activeMentorId: String,
    unlockedCount: Int,
    onSelectMentor: (CompanionMentorSpec) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val panelShape = RoundedCornerShape(26.dp)
    Column(
        modifier = modifier
            .clip(panelShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xF00E1830),
                        Color(0xF5080E1E),
                    )
                )
            )
            .border(1.2.dp, Color(0x66E6BE65), panelShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "魔法导师殿堂",
                    color = EchoColors.InkPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "已解锁 $unlockedCount / ${CompanionMentorCatalog.ALL.size} 位伴学导师",
                    color = EchoColors.GoldAccent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x33FFFFFF))
                    .border(1.dp, Color(0x55E6BE65), RoundedCornerShape(50))
                    .clickable(onClick = onClose)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    text = "返回",
                    color = EchoColors.InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 6.dp),
        ) {
            items(CompanionMentorCatalog.ALL, key = { it.id }) { mentor ->
                val unlocked = CompanionMentorCatalog.isUnlocked(mentor, state)
                val selected = mentor.id == activeMentorId
                val accent = Color(mentor.accentHex)
                val cardShape = RoundedCornerShape(16.dp)
                val thumb = remember(mentor.id) {
                    CompanionSpriteBitmapCache.load(context, mentor.spriteAssetPath(CompanionMood.IDLE))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(
                            if (selected) Color(0xCC1B2B4F) else Color(0xB80E172C)
                        )
                        .border(
                            width = if (selected) 1.6.dp else 1.dp,
                            color = when {
                                selected -> EchoColors.GoldAccent
                                unlocked -> accent.copy(alpha = 0.45f)
                                else -> Color(0x3394A3B8)
                            },
                            shape = cardShape,
                        )
                        .clickable(enabled = unlocked) { onSelectMentor(mentor) }
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        accent.copy(alpha = if (unlocked) 0.18f else 0.05f),
                                        Color(0x66070C18),
                                    )
                                )
                            ),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb,
                                contentDescription = mentor.nameZh,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(if (unlocked) 1f else 0.34f),
                            )
                        }
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(5.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(EchoColors.GoldAccent)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "陪伴中",
                                    color = Color(0xFF0A1224),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        } else if (!unlocked) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xCC091022))
                                    .border(0.8.dp, Color(0x55E6BE65), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = "未解锁",
                                    color = EchoColors.GoldAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    Text(
                        text = mentor.nameZh,
                        color = if (unlocked) EchoColors.InkPrimary else EchoColors.InkSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (unlocked) mentor.titleZh else mentor.unlockHint,
                        color = if (unlocked) accent else Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
