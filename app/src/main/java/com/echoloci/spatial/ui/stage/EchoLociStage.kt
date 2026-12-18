package com.echoloci.spatial.ui.stage

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.echoloci.fsrs.CardState
import com.echoloci.spatial.audio.SherpaOnnxAsrEngine
import com.echoloci.spatial.model.AppScreen
import com.echoloci.spatial.model.CocoObjectMapping
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.MyVocabMode
import com.echoloci.spatial.model.PalaceNoteColor
import com.echoloci.spatial.model.PalaceNoteStyle
import com.echoloci.spatial.model.PalaceRoom
import com.echoloci.spatial.model.PalaceViewMode
import com.echoloci.spatial.model.StudyEnvironment
import com.echoloci.spatial.model.WordDetailSource
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.model.WordListSection
import com.echoloci.spatial.scene.MemoryPalaceController
import com.echoloci.spatial.scene.ObjectVisionController
import com.echoloci.spatial.scene.SpatialEnvironmentController
import com.echoloci.spatial.scene.SpatialSceneController
import com.echoloci.spatial.scene.VirtualRoomTheme
import com.echoloci.spatial.scene.VoiceCannonController
import com.echoloci.spatial.scene.VoiceDefenseController
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.echoloci.spatial.state.EchoLociStore
import com.echoloci.spatial.text3d.SpatialText3DMeshFactory
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoGlassPanel
import com.echoloci.spatial.ui.theme.EchoIcon
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.echoloci.spatial.ui.theme.EchoVectorIcon
import com.echoloci.spatial.ui.theme.WordDetailPanelContent
import com.echoloci.spatial.ui.windows.PalaceGrimoireBridge
import com.echoloci.spatial.ui.windows.QuizSubwindow
import com.echoloci.spatial.ui.windows.StatsSettingsMode
import com.echoloci.spatial.ui.windows.StatsSettingsSubwindow
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AnchorEntity
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.Subwindow
import com.pico.spatial.ui.design.windows.SubwindowPlacement
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.SpatialViewAttachments
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.foundation.window.WindowSizeBehaviors
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Locale

private const val PANEL_CENTER = "panel_center"
private const val PANEL_BOOK_SELECT_TOP = "panel_book_select_top"
private const val PANEL_BOOK_SELECT_BOTTOM = "panel_book_select_bottom"
private const val PANEL_HOME_LEFT = "panel_home_left"
private const val PANEL_HOME_CENTER = "panel_home_center"
private const val PANEL_HOME_RIGHT = "panel_home_right"
private const val PANEL_STUDY_RIGHT = "panel_study_right"
private const val PANEL_MASTERED_HINT = "panel_mastered_hint"
private const val PANEL_WORDLIST_MAIN = "panel_wordlist_main"
private const val PANEL_WORDLIST_DETAIL = "panel_wordlist_detail"
private const val PANEL_CAPTION_PILL = "panel_caption_pill"
private const val PANEL_BOTTOM_DOCK = "panel_bottom_dock"
private const val PANEL_VISION_HUD = "panel_vision_hud"
private const val PANEL_GAME_TOP_HUD = "panel_game_top_hud"
private const val PANEL_DUEL_RIGHT_HUD = "panel_duel_right_hud"
private const val PANEL_WORD_DETAIL = "panel_word_detail"
private const val PANEL_PALACE_ACTION_BAR = "panel_palace_action_bar"
private const val PANEL_PALACE_BOOK = "panel_palace_book"
private const val PANEL_TOAST = "panel_toast"

private val ALL_PANEL_IDS = listOf(
    PANEL_CENTER,
    PANEL_BOOK_SELECT_TOP,
    PANEL_BOOK_SELECT_BOTTOM,
    PANEL_HOME_LEFT,
    PANEL_HOME_CENTER,
    PANEL_HOME_RIGHT,
    PANEL_STUDY_RIGHT,
    PANEL_MASTERED_HINT,
    PANEL_WORDLIST_MAIN,
    PANEL_WORDLIST_DETAIL,
    PANEL_CAPTION_PILL,
    PANEL_BOTTOM_DOCK,
    PANEL_VISION_HUD,
    PANEL_GAME_TOP_HUD,
    PANEL_DUEL_RIGHT_HUD,
    PANEL_WORD_DETAIL,
    PANEL_PALACE_ACTION_BAR,
    PANEL_PALACE_BOOK,
    PANEL_TOAST,
)

private const val PERMISSION_SPATIAL_DATA = "com.picovr.permission.SPATIAL_DATA"
private const val PERMISSION_HAND_TRACKING = "com.picovr.permission.HAND_TRACKING"

// Tactile +3.5 cm relief in front of the Planar 2D back plane (Stage z = -1.20f)
private const val PLANAR_BACKPLANE_RELIEF_M = 0.035f

private val mainPlanarClosedForDefense = java.util.concurrent.atomic.AtomicBoolean(false)
private val POS_VOICE_DEFENSE_READY = Vector3(0f, 1.32f, -1.20f)

private val POS_CENTER_WELCOME = Vector3(0f, 1.18f, -1.20f)
private val POS_CENTER_DEFAULT = Vector3(0f, 1.32f, -1.20f)
private val POS_BOOK_SELECT_TOP = Vector3(0f, 1.62f, -1.16f)
private val POS_BOOK_SELECT_BOTTOM = Vector3(0f, 0.98f, -1.14f)
private val POS_HOME_LEFT = Vector3(-0.50f, 1.32f, -1.172f)
private val ROT_HOME_LEFT = EulerAngles(0f, 12f, 0f)
private val POS_HOME_CENTER = Vector3(0.0f, 1.32f, -1.20f)
private val ROT_HOME_CENTER = EulerAngles(0f, 0f, 0f)
private val POS_HOME_RIGHT = Vector3(0.475f, 1.32f, -1.172f)
private val ROT_HOME_RIGHT = EulerAngles(0f, -22f, 0f)
private val POS_STUDY_RIGHT = Vector3(0.49f, 1.32f, -1.11f)
private val ROT_STUDY_RIGHT = EulerAngles(0f, -22f, 0f)
private val POS_MASTERED_HINT = Vector3(0f, 1.70f, -1.14f)
private val POS_WORDLIST_MAIN = Vector3(0.0f, 1.32f, -1.20f)
private val POS_WORDLIST_DETAIL = Vector3(0.475f, 1.32f, -1.172f)
private val POS_CAPTION_PILL = Vector3(0f, 1.13f, -1.10f)
private val POS_BOTTOM_DOCK = Vector3(0f, 0.97f, -1.12f)
private val POS_VOICE_DEFENSE_HUD = Vector3(0f, 1.15f, -0.30f)
private val ROT_VOICE_DEFENSE_HUD = EulerAngles(-45f, 0f, 0f)
private val POS_WORD_DETAIL_CENTER = Vector3(0f, 1.14f, -1.12f)
private val POS_WORD_DETAIL_SIDE = Vector3(0.49f, 1.38f, -1.14f)
private val POS_TOAST = Vector3(0f, 1.74f, -1.12f)

private val CENTER_SCREENS = setOf(
    AppScreen.WELCOME_FIRST,
    AppScreen.WELCOME_BACK,
    AppScreen.SESSION_SETUP,
)

private val BOTTOM_DOCK_SCREENS = setOf(
    AppScreen.SHADOWING_STUDY,
    AppScreen.MEMORY_PALACE,
    AppScreen.OBJECT_VISION,
    AppScreen.VOICE_CANNON,
    AppScreen.VOICE_DEFENSE,
)

private enum class HomeMainTab {
    HOME,
    STATS,
    ENVIRONMENT,
    SETTINGS,
}

/**
 * Spatial scene composable shared between:
 * - **Shared-Space Native Planar Window (`960 × 660 × 640 dp`)** ([isFullImmersionStage] = `false`):
 *   Renders center UI + embedded 3D entities (`SpatialView`) inside the Planar container, with
 *   native Left [Augment] capsule nav rail and Right [Subwindow] pages for Home, Word List, and Study.
 * - **Full-Space Immersive Stage** ([isFullImmersionStage] = `true`):
 *   Activated strictly for Memory Palace ([AppScreen.MEMORY_PALACE]), Object Vision ([AppScreen.OBJECT_VISION]),
 *   Virtual-Room Immersive Shadowing ([AppScreen.SHADOWING_STUDY] with virtual room), Voice Cannon
 *   ([AppScreen.VOICE_CANNON]), and Voice Defense ([AppScreen.VOICE_DEFENSE]).
 */
@Composable
fun EchoLociStage(
    isFullImmersionStage: Boolean = false,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val converter = LocalPhysicalLengthConverter.current
    val navigator = LocalSpatialNavigator.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val stageScope = rememberCoroutineScope()

    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val stateHolder = store.state.collectAsState()
    val state = stateHolder.value
    val latestState by rememberUpdatedState(state)

    // In PICO Form.Planar (960x660x640dp), 2D Compose UI sits on the back plane at z = -320dp,
    // while SpatialView local origin (0,0,0) sits at the center of the volume.
    val uiBackPlaneZ = remember(converter) {
        -converter.dpToLength(320.dp, LengthUnit.Meters)
    }
    val coordinateOffset = remember(isFullImmersionStage, uiBackPlaneZ) {
        if (isFullImmersionStage) {
            Vector3.ZERO
        } else {
            Vector3(0f, -1.32f, 1.20f + uiBackPlaneZ + PLANAR_BACKPLANE_RELIEF_M)
        }
    }
    // Exact dp-derived Planar 3D anchors matching the 960x660dp Home showcase bay & Study top zone
    val planarHomeBookPos = remember(isFullImmersionStage, converter) {
        if (isFullImmersionStage) {
            null
        } else {
            Vector3(
                -converter.dpToLength(294.dp, LengthUnit.Meters),
                1.32f + converter.dpToLength(148.dp, LengthUnit.Meters),
                -1.129f,
            )
        }
    }
    val planarMasteredOrbY = remember(isFullImmersionStage, converter) {
        if (isFullImmersionStage) {
            null
        } else {
            1.32f + converter.dpToLength(262.dp, LengthUnit.Meters)
        }
    }

    val textFactory = remember { SpatialText3DMeshFactory(maxCacheEntries = 64) }
    val controllers = remember { StageControllersHolder() }
    var lastConsumedAbsorbId by remember { mutableLongStateOf(-1L) }
    var lastOpenedBookSeq by remember { mutableLongStateOf(state.wordBookOpenRequestSeq) }
    var hasAutoOpenedCompanion by remember { mutableStateOf(false) }
    var lastVoiceFireSeq by remember { mutableLongStateOf(state.voiceCannonFireRequestSeq) }
    var lastVoiceClearSeq by remember { mutableLongStateOf(state.voiceCannonClearRequestSeq) }
    var lastVoiceBalloonSeq by remember { mutableLongStateOf(state.voiceCannonBalloonRequestSeq) }
    var lastVoiceToySeq by remember { mutableLongStateOf(state.voiceCannonToyRequestSeq) }
    var lastAgentRestartSeq by remember { mutableLongStateOf(state.voiceAgentRestartSeq) }
    var lastAgentRecenterSeq by remember { mutableLongStateOf(state.voiceAgentRecenterSeq) }
    var lastAgentPauseSeq by remember { mutableLongStateOf(state.voiceAgentPauseToggleSeq) }
    var lastDefenseStartSeq by remember {
        mutableLongStateOf(
            if (isFullImmersionStage &&
                state.screen == AppScreen.VOICE_DEFENSE &&
                (state.voiceDefenseHud.isCountingDown ||
                    state.voiceDefenseHud.phase != com.echoloci.spatial.model.VoiceDefensePhase.READY)
            ) {
                0L
            } else {
                state.voiceDefenseStartSeq
            }
        )
    }
    var lastDefenseHintSeq by remember { mutableLongStateOf(state.voiceDefenseHintSeq) }
    var lastDefenseRecenterSeq by remember { mutableLongStateOf(state.voiceDefenseRecenterSeq) }
    var lastDefenseReturnReadySeq by remember { mutableLongStateOf(state.voiceDefenseReturnReadySeq) }
    var readingSettingsOpen by remember(state.screen) { mutableStateOf(false) }
    var environmentPickerOpen by remember(state.screen) { mutableStateOf(false) }
    var textStylePickerOpen by remember(state.screen) { mutableStateOf(false) }
    val latestTextStylePickerOpen by rememberUpdatedState(textStylePickerOpen)
    var textStylePausedShadowing by remember(state.screen) { mutableStateOf(false) }
    var duelExitConfirmOpen by remember(state.screen) { mutableStateOf(false) }
    val latestDuelExitConfirmOpen by rememberUpdatedState(duelExitConfirmOpen)
    LaunchedEffect(state.screen, state.voiceDefenseHud.phase) {
        if (state.screen != AppScreen.VOICE_DEFENSE ||
            state.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.GAME_OVER ||
            state.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.READY
        ) {
            duelExitConfirmOpen = false
        }
    }
    var masteredOrbHovered by remember(state.screen) { mutableStateOf(false) }
    var activeHomeTab by remember { mutableStateOf(HomeMainTab.HOME) }

    val setTextStylePickerOpen: (Boolean) -> Unit = { open ->
        if (open) {
            if (!textStylePickerOpen) {
                textStylePausedShadowing = store.pauseShadowingForOverlay()
                textStylePickerOpen = true
            }
        } else {
            if (textStylePickerOpen) {
                textStylePickerOpen = false
                if (textStylePausedShadowing) {
                    textStylePausedShadowing = false
                    store.resumeShadowingAfterOverlay()
                }
            } else {
                textStylePausedShadowing = false
            }
        }
    }

    val needsFullStage = state.requiresFullImmersionStage()
    val voiceDefenseInActivePlay = state.screen == AppScreen.VOICE_DEFENSE &&
        (state.voiceDefenseInPlay ||
            state.voiceDefenseHud.phase != com.echoloci.spatial.model.VoiceDefensePhase.READY ||
            state.voiceDefenseHud.isCountingDown)
    val voiceCannonInActivePlay = state.screen == AppScreen.VOICE_CANNON && state.voiceCannonInPlay
    val memoryPalaceInActivePlay = state.screen == AppScreen.MEMORY_PALACE &&
        state.palaceViewMode != com.echoloci.spatial.model.PalaceViewMode.HUB
    val objectVisionInActivePlay = state.screen == AppScreen.OBJECT_VISION && state.objectVisionInPlay
    val shadowingInVirtualRoom = state.screen == AppScreen.SHADOWING_STUDY &&
        state.settings.shadowingEnvironment.isImmersiveVirtual
    val stageOwnsForegroundUi = voiceDefenseInActivePlay ||
        voiceCannonInActivePlay ||
        memoryPalaceInActivePlay ||
        objectVisionInActivePlay ||
        shadowingInVirtualRoom
    val foregroundActive = if (isFullImmersionStage) stageOwnsForegroundUi else !stageOwnsForegroundUi
    val isHomeScreen = state.screen == AppScreen.HOME || state.screen == AppScreen.OPEN_BOOK
    val show3DStage = foregroundActive &&
        (!environmentPickerOpen || state.screen == AppScreen.SHADOWING_STUDY) &&
        state.classicCheckState == null &&
        (!isHomeScreen || activeHomeTab == HomeMainTab.HOME)
    val latestShow3DStage by rememberUpdatedState(show3DStage)

    LaunchedEffect(environmentPickerOpen, textStylePickerOpen, readingSettingsOpen, duelExitConfirmOpen, activeHomeTab, foregroundActive, state, controllers.initialized) {
        if (controllers.initialized) {
            controllers.sceneController?.setStageLayerVisible(show3DStage)
            controllers.attachmentsRef?.let { atts ->
                syncStageState(
                    state = state,
                    isFullImmersionStage = isFullImmersionStage,
                    environmentPickerOpen = environmentPickerOpen,
                    textStylePickerOpen = textStylePickerOpen,
                    readingSettingsOpen = readingSettingsOpen,
                    duelExitConfirmOpen = duelExitConfirmOpen,
                    coordinateOffset = coordinateOffset,
                    controllers = controllers,
                    attachments = atts,
                    store = store,
                    lastConsumedAbsorbId = lastConsumedAbsorbId,
                    onConsumeAbsorbId = { lastConsumedAbsorbId = it },
                )
            }
        }
    }

    SpatialPermissionsEffect(context = context)

    val openWindowSafe: (String) -> Unit = remember(navigator) {
        { windowId ->
            runCatching {
                navigator.openWindowContainer(windowId, tag = windowId)
            }
        }
    }

    // Track whether the primary Planar window is alive so the standalone Companion Mentor
    // panel can display a "唤起主界面" button when the user closes the main window.
    if (!isFullImmersionStage) {
        DisposableEffect(store) {
            store.setMainWindowOpen(true)
            onDispose {
                store.setMainWindowOpen(false)
            }
        }
    }

    // Open the independent Foldable Duo Book Planar WindowContainer whenever requested
    LaunchedEffect(state.wordBookOpenRequestSeq, isFullImmersionStage) {
        if (!isFullImmersionStage && state.wordBookOpenRequestSeq > lastOpenedBookSeq) {
            lastOpenedBookSeq = state.wordBookOpenRequestSeq
            openWindowSafe(EchoWindows.WORD_BOOK_VOLUME)
        }
    }

    // Auto-open the independent Companion Mentor window once on first arrival at Home
    LaunchedEffect(state.isLoaded, state.screen, isFullImmersionStage) {
        if (!isFullImmersionStage &&
            !hasAutoOpenedCompanion &&
            state.isLoaded &&
            state.screen == AppScreen.HOME
        ) {
            hasAutoOpenedCompanion = true
            if (!store.companionWindowOpen.value) {
                openWindowSafe(EchoWindows.COMPANION_MENTOR)
            }
        }
    }

    // Hide the Companion Mentor window strictly while inside an active Full-Space Immersive scene
    // (1v1/Agent gameplay, Memory Palace room, Object Vision live scan, or Anime Classroom) and restore upon exiting
    LaunchedEffect(
        state.screen,
        state.settings.shadowingEnvironment,
        state.voiceCannonInPlay,
        state.voiceDefenseInPlay,
        state.objectVisionInPlay,
        state.palaceViewMode,
        state.voiceDefenseHud.phase,
        state.voiceDefenseHud.isCountingDown,
        isFullImmersionStage,
    ) {
        if (isFullImmersionStage) return@LaunchedEffect
        val inImmersiveScene = state.requiresFullImmersionStage()
        if (inImmersiveScene) {
            if (store.companionWindowOpen.value) {
                store.setCompanionHiddenForMiniGame(true)
                store.requestCloseCompanionWindow()
            }
            runCatching { navigator.closeWindowContainer(EchoWindows.COMPANION_MENTOR) }
        } else if (store.consumeCompanionHiddenForMiniGame()) {
            if (!store.companionWindowOpen.value) {
                openWindowSafe(EchoWindows.COMPANION_MENTOR)
            }
        }
    }

    // Forward Voice Cannon sample-fire & clear button actions from the Planar panel to the full Stage
    LaunchedEffect(state.voiceCannonFireRequestSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage &&
            controllers.initialized &&
            state.voiceCannonFireRequestSeq > lastVoiceFireSeq
        ) {
            lastVoiceFireSeq = state.voiceCannonFireRequestSeq
            controllers.voiceCannonController?.fireQuickSample(state.voiceCannonFireRequestScale)
        }
    }

    LaunchedEffect(state.voiceCannonClearRequestSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage &&
            controllers.initialized &&
            state.voiceCannonClearRequestSeq > lastVoiceClearSeq
        ) {
            lastVoiceClearSeq = state.voiceCannonClearRequestSeq
            controllers.voiceCannonController?.clearAllWords()
        }
    }

    LaunchedEffect(state.voiceCannonBalloonRequestSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage &&
            controllers.initialized &&
            state.voiceCannonBalloonRequestSeq > lastVoiceBalloonSeq
        ) {
            lastVoiceBalloonSeq = state.voiceCannonBalloonRequestSeq
            controllers.voiceCannonController?.spawnBalloonsBurst()
        }
    }

    LaunchedEffect(state.voiceCannonToyRequestSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage &&
            controllers.initialized &&
            state.voiceCannonToyRequestSeq > lastVoiceToySeq
        ) {
            lastVoiceToySeq = state.voiceCannonToyRequestSeq
            controllers.voiceCannonController?.spawnFloatingToys()
        }
    }

    LaunchedEffect(state.voiceAgentRestartSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage &&
            controllers.initialized &&
            state.voiceAgentRestartSeq > lastAgentRestartSeq
        ) {
            lastAgentRestartSeq = state.voiceAgentRestartSeq
            controllers.voiceCannonController?.restartAgentMode()
        }
    }

    LaunchedEffect(state.voiceAgentRecenterSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage &&
            controllers.initialized &&
            state.voiceAgentRecenterSeq > lastAgentRecenterSeq
        ) {
            lastAgentRecenterSeq = state.voiceAgentRecenterSeq
            controllers.voiceCannonController?.recenterAgentArena()
        }
    }

    LaunchedEffect(state.voiceAgentPauseToggleSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage &&
            controllers.initialized &&
            state.voiceAgentPauseToggleSeq > lastAgentPauseSeq
        ) {
            lastAgentPauseSeq = state.voiceAgentPauseToggleSeq
            controllers.voiceCannonController?.toggleAgentPause()
        }
    }

    LaunchedEffect(state.voiceDefenseStartSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage && controllers.initialized && state.voiceDefenseStartSeq > lastDefenseStartSeq) {
            lastDefenseStartSeq = state.voiceDefenseStartSeq
            controllers.voiceDefenseController?.startNewGame()
        }
    }

    LaunchedEffect(state.voiceDefenseHintSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage && controllers.initialized && state.voiceDefenseHintSeq > lastDefenseHintSeq) {
            lastDefenseHintSeq = state.voiceDefenseHintSeq
            controllers.voiceDefenseController?.triggerHint()
        }
    }

    LaunchedEffect(state.voiceDefenseRecenterSeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage && controllers.initialized && state.voiceDefenseRecenterSeq > lastDefenseRecenterSeq) {
            lastDefenseRecenterSeq = state.voiceDefenseRecenterSeq
            controllers.voiceDefenseController?.recenterArena()
        }
    }

    LaunchedEffect(state.voiceDefenseReturnReadySeq, isFullImmersionStage, controllers.initialized) {
        if (isFullImmersionStage && controllers.initialized && state.voiceDefenseReturnReadySeq > lastDefenseReturnReadySeq) {
            lastDefenseReturnReadySeq = state.voiceDefenseReturnReadySeq
            controllers.voiceDefenseController?.enterReadySelection()
        }
    }

    // Open Immersive Stage for all 4 immersive modes (keeping the Planar control panel active
    // Keep the shared-space 2D Planar WindowContainer open during HUB/ready screens,
    // and switch to the head-following bottom Dock when active play takes over.
    LaunchedEffect(needsFullStage, isFullImmersionStage, stageOwnsForegroundUi) {
        if (!isFullImmersionStage && needsFullStage) {
            val targetStyle = if (
                latestState.screen == AppScreen.SHADOWING_STUDY &&
                latestState.settings.shadowingEnvironment.isImmersiveVirtual
            ) {
                StageStyle.Full
            } else {
                StageStyle.Mixed
            }
            val openResult = runCatching {
                navigator.openStage(
                    EchoWindows.IMMERSIVE_STAGE,
                    targetStyle,
                )
            }.getOrNull()
            if (stageOwnsForegroundUi &&
                openResult !is com.pico.spatial.ui.platform.containers.OpenStageResult.NotAllowed &&
                openResult !is com.pico.spatial.ui.platform.containers.OpenStageResult.Error
            ) {
                delay(150L)
                val cur = latestState
                val stillActiveDefense = cur.screen == AppScreen.VOICE_DEFENSE &&
                    (cur.voiceDefenseInPlay ||
                        cur.voiceDefenseHud.phase != com.echoloci.spatial.model.VoiceDefensePhase.READY ||
                        cur.voiceDefenseHud.isCountingDown)
                val stillActiveCannon = cur.screen == AppScreen.VOICE_CANNON && cur.voiceCannonInPlay
                val stillActivePalace = cur.screen == AppScreen.MEMORY_PALACE &&
                    cur.palaceViewMode != com.echoloci.spatial.model.PalaceViewMode.HUB
                val stillActiveVision = cur.screen == AppScreen.OBJECT_VISION && cur.objectVisionInPlay
                val stillActiveVirtualStudy = cur.screen == AppScreen.SHADOWING_STUDY &&
                    cur.settings.shadowingEnvironment.isImmersiveVirtual
                if (stillActiveDefense || stillActiveCannon || stillActivePalace || stillActiveVision || stillActiveVirtualStudy) {
                    mainPlanarClosedForDefense.set(true)
                    runCatching { navigator.closeWindowContainer() }
                }
            }
        } else if (isFullImmersionStage && !needsFullStage) {
            if (mainPlanarClosedForDefense.getAndSet(false)) {
                runCatching { navigator.openWindowContainer(EchoWindows.MAIN_VOLUME) }
                delay(180L)
            }
            runCatching { navigator.closeStage() }
        } else if (isFullImmersionStage &&
            (latestState.screen == AppScreen.VOICE_DEFENSE ||
                latestState.screen == AppScreen.VOICE_CANNON ||
                latestState.screen == AppScreen.MEMORY_PALACE ||
                latestState.screen == AppScreen.OBJECT_VISION ||
                latestState.screen == AppScreen.SHADOWING_STUDY) &&
            !stageOwnsForegroundUi &&
            mainPlanarClosedForDefense.getAndSet(false)
        ) {
            runCatching { navigator.openWindowContainer(EchoWindows.MAIN_VOLUME) }
        }
    }

    // Word details in Memory Palace & Object Vision now open spatially right next to the 3D word card (not as a detached Planar window)
    LaunchedEffect(
        isFullImmersionStage,
        state.screen,
        state.activeWordDetail != null,
    ) {
        if (!isFullImmersionStage) return@LaunchedEffect
        runCatching {
            navigator.closeWindowContainer(EchoWindows.OBJECT_VISION_WORD_DETAIL, "single")
        }
        runCatching {
            navigator.closeWindowContainer(EchoWindows.OBJECT_VISION_WORD_DETAIL)
        }
    }

    // Open/close native PICO Planar 「星光词盘」 window while inside Memory Palace full-space stage
    LaunchedEffect(
        isFullImmersionStage,
        state.screen,
    ) {
        if (!isFullImmersionStage) return@LaunchedEffect
        val shouldOpenGrimoire = state.screen == AppScreen.MEMORY_PALACE
        if (shouldOpenGrimoire) {
            PalaceGrimoireBridge.onSummonWord = { wid ->
                controllers.palaceController?.summonWordFromBook(wid)
            }
            PalaceGrimoireBridge.onRetractWord = { wid, markMastered ->
                controllers.palaceController?.retractWordToBook(wid, markMastered = markMastered)
            }
            PalaceGrimoireBridge.onPageFlip = { forward ->
                controllers.palaceController?.triggerGrimoirePageFlip(forward)
            }
            PalaceGrimoireBridge.onRecenterConsole = {
                controllers.palaceController?.recenterConsole()
            }
            PalaceGrimoireBridge.onExitPalace = {
                val palace = controllers.palaceController
                if (palace != null) {
                    palace.beginExitRitual { store.returnFromImmersive() }
                } else {
                    store.returnFromImmersive()
                }
            }
            runCatching {
                navigator.openWindowContainer(EchoWindows.PALACE_GRIMOIRE, tag = "single")
            }
        } else {
            PalaceGrimoireBridge.clear()
            runCatching { navigator.closeWindowContainer(EchoWindows.PALACE_GRIMOIRE, "single") }
            runCatching { navigator.closeWindowContainer(EchoWindows.PALACE_GRIMOIRE) }
        }
    }

    // Open/close native PICO Planar 「识物词盘」 window while inside Object Vision full-space stage
    LaunchedEffect(
        isFullImmersionStage,
        state.screen,
        state.objectVisionInPlay,
    ) {
        if (!isFullImmersionStage) return@LaunchedEffect
        val shouldOpenVisionConsole = state.screen == AppScreen.OBJECT_VISION && state.objectVisionInPlay
        if (shouldOpenVisionConsole) {
            runCatching {
                navigator.openWindowContainer(EchoWindows.OBJECT_VISION_CONSOLE, tag = "single")
            }
        } else {
            runCatching { navigator.closeWindowContainer(EchoWindows.OBJECT_VISION_CONSOLE, "single") }
            runCatching { navigator.closeWindowContainer(EchoWindows.OBJECT_VISION_CONSOLE) }
        }
    }

    // Auto-clear transient toast banner after 2.2s
    LaunchedEffect(state.toastMessage) {
        if (state.toastMessage != null) {
            delay(2200L)
            store.clearToast()
        }
    }

    // Accumulate active study duration every 15s while the active foreground container is studying
    LaunchedEffect(state.screen, foregroundActive) {
        val isStudyScreen = state.screen == AppScreen.SHADOWING_STUDY ||
            state.screen == AppScreen.MEMORY_PALACE ||
            state.screen == AppScreen.OBJECT_VISION ||
            state.screen == AppScreen.VOICE_CANNON ||
            state.screen == AppScreen.VOICE_DEFENSE
        if (foregroundActive && isStudyScreen) {
            while (true) {
                delay(15_000L)
                store.addStudyDurationSeconds(15)
            }
        }
    }

    // Request microphone + hand-tracking permissions on entry into Voice Cannon / Voice Defense mode
    LaunchedEffect(state.screen) {
        if (state.screen == AppScreen.VOICE_CANNON || state.screen == AppScreen.VOICE_DEFENSE) {
            val needed = listOf(Manifest.permission.RECORD_AUDIO, PERMISSION_HAND_TRACKING).filter { perm ->
                ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
            }
            if (needed.isNotEmpty()) {
                val activity = context.findActivity()
                if (activity != null) {
                    runCatching {
                        ActivityCompat.requestPermissions(
                            activity,
                            needed.toTypedArray(),
                            1002,
                        )
                    }
                }
            }
        }
    }

    // Lifecycle guard: deactivate live camera YOLO & transient 3D anchors when container stops
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    controllers.envController?.setTheme(VirtualRoomTheme.NONE)
                    controllers.visionController?.setActive(false, latestState)
                    controllers.voiceCannonController?.setActive(false, latestState)
                    controllers.voiceDefenseController?.setActive(false, latestState)
                    controllers.palaceController?.setActive(
                        showPalaceNotes = false,
                        state = latestState,
                        interactivePalace = false,
                    )
                }
                Lifecycle.Event.ON_RESUME -> {
                    val cur = latestState
                    if (controllers.initialized) {
                        val atts = controllers.attachmentsRef
                        if (atts != null) {
                            syncStageState(
                                state = cur,
                                isFullImmersionStage = isFullImmersionStage,
                                environmentPickerOpen = environmentPickerOpen,
                                textStylePickerOpen = textStylePickerOpen,
                                readingSettingsOpen = readingSettingsOpen,
                                duelExitConfirmOpen = duelExitConfirmOpen,
                                coordinateOffset = coordinateOffset,
                                controllers = controllers,
                                attachments = atts,
                                store = store,
                                lastConsumedAbsorbId = lastConsumedAbsorbId,
                                onConsumeAbsorbId = { lastConsumedAbsorbId = it },
                            )
                        }
                        if (isFullImmersionStage && cur.screen == AppScreen.VOICE_CANNON) {
                            controllers.voiceCannonController?.restartListeningIfActive()
                        } else if (isFullImmersionStage && cur.screen == AppScreen.VOICE_DEFENSE) {
                            controllers.voiceDefenseController?.restartListeningIfActive()
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val inImmersiveFour = latestState.requiresFullImmersionStage()
            if (!isFullImmersionStage && inImmersiveFour && !mainPlanarClosedForDefense.get()) {
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch {
                    runCatching { navigator.closeStage() }
                }
                runCatching {
                    context.findActivity()?.let { act ->
                        act.finishAndRemoveTask()
                        act.finishAffinity()
                    }
                }
            }
            controllers.dispose(stopSharedAsr = isFullImmersionStage)
            textFactory.release()
        }
    }

    val spatialInputModifier = Modifier
        .fillMaxSize()
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val hitEntity = resolveHoveredEntitySafely(context, event)
                    controllers.sceneController?.onPointerHoverEntity(hitEntity)
                }
            }
        }
        .pointerInput(Unit) {
            detectSpatialTapGesture(context, TargetEntity.any()) { tapValue ->
                val target = tapValue.targetEntity ?: return@detectSpatialTapGesture
                if (controllers.envController?.handleMentorTap(target) == true) {
                    return@detectSpatialTapGesture
                }
                if (controllers.palaceController?.handleEntityTap(target) == true) {
                    return@detectSpatialTapGesture
                }
                if (controllers.visionController?.handleEntityTap(target) == true) {
                    return@detectSpatialTapGesture
                }
                if (controllers.voiceCannonController?.handleEntityTap(target) == true) {
                    return@detectSpatialTapGesture
                }
                if (controllers.voiceDefenseController?.handleEntityTap(target) == true) {
                    return@detectSpatialTapGesture
                }
                if (controllers.sceneController?.handleEntityTap(target) == true) {
                    return@detectSpatialTapGesture
                }
            }
        }
        .pointerInput(Unit) {
            detectSpatialDragGesture(
                context = context,
                targetedToEntity = TargetEntity.any(),
                onDragStart = { _, dragStart ->
                    val target = dragStart.targetEntity ?: return@detectSpatialDragGesture
                    if (controllers.envController?.handleMentorDragStart(target) == true) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.sceneController?.handleHomeBookDragStart(target) == true) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.sceneController?.handleSelectorBookDragStart(target) == true) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.palaceController?.handlePinPreviewDragStart(target) == true) {
                        return@detectSpatialDragGesture
                    }
                    if (!latestTextStylePickerOpen &&
                        controllers.sceneController?.handleShadowingDragStart(target) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.voiceCannonController?.handleBodyDragStart(target) == true) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.palaceController?.handleGrimoireDragStart(target) == true) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.envController?.handleClassroomRotateDragStart(target) == true) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.voiceDefenseController?.handleArenaRotateDragStart(target) == true) {
                        return@detectSpatialDragGesture
                    }
                    controllers.palaceController?.handleAnchorDragStart(target)
                },
                onDragEnd = {
                    controllers.envController?.handleMentorDragEnd()
                    controllers.envController?.handleClassroomRotateDragEnd()
                    controllers.voiceDefenseController?.handleArenaRotateDragEnd()
                    controllers.sceneController?.handleHomeBookDragEnd()
                    controllers.sceneController?.handleSelectorBookDragEnd()
                    controllers.palaceController?.handlePinPreviewDragEnd()
                    controllers.palaceController?.handleGrimoireDragEnd()
                    if (!latestTextStylePickerOpen) {
                        controllers.sceneController?.handleShadowingDragEnd(canceled = false)
                    } else {
                        controllers.sceneController?.handleShadowingDragEnd(canceled = true)
                    }
                    controllers.voiceCannonController?.handleBodyDragEnd(canceled = false)
                    controllers.palaceController?.handleAnchorDragEnd()
                },
                onDragCancel = {
                    controllers.envController?.handleMentorDragEnd()
                    controllers.envController?.handleClassroomRotateDragEnd()
                    controllers.voiceDefenseController?.handleArenaRotateDragEnd()
                    controllers.sceneController?.handleHomeBookDragEnd()
                    controllers.sceneController?.handleSelectorBookDragEnd()
                    controllers.palaceController?.handlePinPreviewDragEnd()
                    controllers.palaceController?.handleGrimoireDragEnd()
                    controllers.sceneController?.handleShadowingDragEnd(canceled = true)
                    controllers.voiceCannonController?.handleBodyDragEnd(canceled = true)
                    controllers.palaceController?.handleAnchorDragEnd()
                },
                onDrag = { dragValue ->
                    val target = dragValue.targetEntity ?: return@detectSpatialDragGesture
                    val dx = with(density) {
                        converter.dpToLength(dragValue.dragAmount.x.toDp(), LengthUnit.Meters)
                    }
                    val dy = with(density) {
                        converter.dpToLength(dragValue.dragAmount.y.toDp(), LengthUnit.Meters)
                    }
                    val dz = with(density) {
                        converter.dpToLength(dragValue.dragAmount.z.toDp(), LengthUnit.Meters)
                    }
                    if (controllers.envController?.handleMentorDrag(
                            entity = target,
                            dx = dx,
                            dz = dz,
                        ) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.sceneController?.handleHomeBookDrag(
                            deltaX = dx,
                            deltaY = dy,
                            isPointerPx = false,
                        ) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.sceneController?.handleSelectorBookDrag(
                            deltaX = dx,
                            isPointerPx = false,
                        ) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.palaceController?.handlePinPreviewDrag(
                            entity = target,
                            dx = dx,
                            dy = -dy,
                            dz = dz,
                        ) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    if (!latestTextStylePickerOpen &&
                        controllers.sceneController?.handleShadowingDrag(
                            entity = target,
                            deltaX = dx,
                        ) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.voiceCannonController?.handleBodyDrag(
                            entity = target,
                            dx = dx,
                            dy = -dy,
                            dz = dz,
                        ) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.palaceController?.handleGrimoireDrag(
                            entity = target,
                            dx = dx,
                            dy = -dy,
                            dz = dz,
                        ) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.envController?.handleClassroomRotateDrag(
                            entity = target,
                            dx = dx,
                            dz = dz,
                        ) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    if (controllers.voiceDefenseController?.handleArenaRotateDrag(
                            entity = target,
                            dx = dx,
                            dz = dz,
                        ) == true
                    ) {
                        return@detectSpatialDragGesture
                    }
                    controllers.palaceController?.handleAnchorDrag(
                        entity = target,
                        dx = dx,
                        dy = -dy,
                        dz = dz,
                    )
                },
            )
        }

    val onSpatialInitial: (SpatialViewContent, SpatialViewAttachments) -> Unit = { content, attachments ->
        controllers.dispose(stopSharedAsr = isFullImmersionStage)
        sweepOrphanedControllerRoots(content, attachments)

        val envCtrl = SpatialEnvironmentController(
            rootContent = content,
            context = context,
            store = store,
            scope = stageScope,
        )
        envCtrl.prewarmFloorCalibration()
        val sceneCtrl = SpatialSceneController(
            rootContent = content,
            textFactory = textFactory,
            scope = stageScope,
            store = store,
            context = context,
            coordinateOffset = coordinateOffset,
            isPlanarMode = !isFullImmersionStage,
            planarHomeBookPos = planarHomeBookPos,
            planarMasteredOrbY = planarMasteredOrbY,
            onMasteredOrbHoverChanged = { hovered ->
                masteredOrbHovered = hovered
            },
            onHomeBookSummonCompanion = {
                openWindowSafe(EchoWindows.COMPANION_MENTOR)
            },
        )
        envCtrl.onClassroomPoseUpdated = { anchor, yawDeg ->
            sceneCtrl.setClassroomPose(anchor.x, anchor.y, anchor.z, yawDeg)
            if (isFullImmersionStage &&
                latestState.screen == AppScreen.SHADOWING_STUDY &&
                latestState.settings.shadowingEnvironment.isImmersiveVirtual
            ) {
                controllers.attachmentsRef?.let { atts ->
                    val bRot = EulerAngles(0f, yawDeg, 0f)
                    fun bPos(lx: Float, ly: Float, lz: Float): Vector3 =
                        envCtrl.classroomLocalToWorld(lx, ly, lz)
                    val popupOpen = environmentPickerOpen || textStylePickerOpen || readingSettingsOpen
                    val centerIsPopup = latestState.classicCheckState == null && popupOpen
                    if (atts.entity(PANEL_CENTER)?.enabled == true) {
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_CENTER,
                            visible = true,
                            position = if (centerIsPopup) bPos(0f, 1.38f, -0.82f) else bPos(0f, 1.97f, -2.94f),
                            eulerAngles = if (centerIsPopup) EulerAngles(-20f, yawDeg, 0f) else bRot,
                            scale = if (centerIsPopup) 0.78f else 1.65f,
                        )
                    }
                    if (atts.entity(PANEL_HOME_LEFT)?.enabled == true) {
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_HOME_LEFT,
                            visible = true,
                            position = bPos(0f, 1.04f, -2.80f),
                            eulerAngles = bRot,
                            scale = 2.35f,
                        )
                    }
                    if (atts.entity(PANEL_STUDY_RIGHT)?.enabled == true) {
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_STUDY_RIGHT,
                            visible = true,
                            position = bPos(0.46f, 1.38f, -0.78f),
                            eulerAngles = EulerAngles(-22f, yawDeg - 18f, 0f),
                            scale = 0.72f,
                        )
                    }
                    if (atts.entity(PANEL_MASTERED_HINT)?.enabled == true) {
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_MASTERED_HINT,
                            visible = true,
                            position = bPos(0.08f, 3.14f, -2.90f),
                            eulerAngles = bRot,
                            scale = 2.65f,
                        )
                    }
                    if (atts.entity(PANEL_CAPTION_PILL)?.enabled == true) {
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_CAPTION_PILL,
                            visible = true,
                            position = bPos(0f, 1.66f, -2.92f),
                            eulerAngles = bRot,
                            scale = 2.95f,
                        )
                    }
                    if (atts.entity(PANEL_BOTTOM_DOCK)?.enabled == true) {
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_BOTTOM_DOCK,
                            visible = true,
                            position = bPos(0f, 1.18f, -0.62f),
                            eulerAngles = EulerAngles(-32f, yawDeg, 0f),
                            scale = 0.80f,
                        )
                    }
                }
            }
        }
        val palaceCtrl = MemoryPalaceController(
            content,
            textFactory,
            stageScope,
            store,
            context,
            coordinateOffset = coordinateOffset,
        )
        palaceCtrl.onHudPoseUpdated = { _, _ ->
            if (isFullImmersionStage && latestState.screen == AppScreen.MEMORY_PALACE) {
                controllers.attachmentsRef?.let { atts ->
                    if (latestState.toastMessage != null) {
                        val (toastPos, toastRot) = palaceCtrl.getSpatialToastPose()
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_TOAST,
                            visible = true,
                            position = toastPos,
                            eulerAngles = toastRot,
                        )
                    }
                }
            }
        }
        palaceCtrl.onGrimoirePoseUpdated = { _, _, _ ->
            // Grimoire console is now hosted in native Planar WindowContainer (EchoWindows.PALACE_GRIMOIRE)
        }
        val visionCtrl = ObjectVisionController(
            content,
            textFactory,
            stageScope,
            store,
            context,
            coordinateOffset = coordinateOffset,
        )
        visionCtrl.onWordDetailPoseUpdated = { pos, rot, scale ->
            if (latestState.screen == AppScreen.OBJECT_VISION && latestState.activeWordDetail != null) {
                val detailEntity = attachments.entity(PANEL_WORD_DETAIL)
                if (detailEntity != null && detailEntity.valid && detailEntity.enabled) {
                    detailEntity.components.get<TransformComponent>()?.apply {
                        setPosition(pos)
                        setEulerAngles(rot)
                        setScaleVector(Vector3(scale, scale, scale))
                    }
                }
            }
        }
        visionCtrl.onRequestReopenConsole = {
            if (latestState.screen == AppScreen.OBJECT_VISION && latestState.objectVisionInPlay) {
                runCatching {
                    navigator.restoreWindowContainer(EchoWindows.OBJECT_VISION_CONSOLE, "single")
                }
                runCatching {
                    navigator.openWindowContainer(EchoWindows.OBJECT_VISION_CONSOLE, tag = "single")
                }
            }
        }
        val sharedAsrEngine = SherpaOnnxAsrEngine.getShared(context)
        val voiceCannonCtrl = VoiceCannonController(
            content,
            textFactory,
            stageScope,
            store,
            context,
            asrEngine = sharedAsrEngine,
        )
        voiceCannonCtrl.onAgentWristHudPoseUpdated = { _, _, _ ->
            // Agent tactical HUD is now consolidated at the bottom of the centered playing-card dock (PANEL_BOTTOM_DOCK)
            if (isFullImmersionStage && latestState.screen == AppScreen.VOICE_CANNON) {
                controllers.attachmentsRef?.let { atts ->
                    syncPanelVisibility(
                        attachments = atts,
                        id = PANEL_GAME_TOP_HUD,
                        visible = false,
                    )
                }
            }
        }
        voiceCannonCtrl.onHudPoseUpdated = { hudPos, hudRot ->
            if (isFullImmersionStage && latestState.screen == AppScreen.VOICE_CANNON && latestState.voiceCannonInPlay) {
                controllers.attachmentsRef?.let { atts ->
                    val ended = latestState.voiceAgentHud.gameOver
                    val paused = latestState.voiceAgentHud.paused && !ended
                    if (ended || paused) {
                        val (settlePos, settleRot) = com.echoloci.spatial.scene.SpatialGameDockPose.computeCenterSettlementPoseFromDock(
                            dockPos = hudPos,
                            dockYawDeg = hudRot.yaw,
                        )
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_BOTTOM_DOCK,
                            visible = true,
                            position = settlePos,
                            eulerAngles = settleRot,
                        )
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_GAME_TOP_HUD,
                            visible = false,
                        )
                    } else {
                        val showCards = !latestState.voiceAgentHud.isCountingDown
                        if (showCards) {
                            val (cardDockPos, cardDockRot) = voiceCannonCtrl.getAgentPlayingCardDockPose()
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_BOTTOM_DOCK,
                                visible = true,
                                position = cardDockPos,
                                eulerAngles = cardDockRot,
                                scale = 0.78f,
                            )
                        } else {
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_BOTTOM_DOCK,
                                visible = false,
                            )
                        }
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_GAME_TOP_HUD,
                            visible = false,
                        )
                    }
                    if (latestState.toastMessage != null) {
                        val (toastPos, toastRot) = voiceCannonCtrl.getSpatialToastPose()
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_TOAST,
                            visible = true,
                            position = toastPos,
                            eulerAngles = toastRot,
                        )
                    }
                }
            }
        }
        val voiceDefenseCtrl = VoiceDefenseController(
            content,
            textFactory,
            stageScope,
            store,
            context,
            asrEngine = sharedAsrEngine,
        )
        voiceDefenseCtrl.onArenaFrameUpdated = {
            if (isFullImmersionStage && latestState.screen == AppScreen.VOICE_DEFENSE) {
                controllers.attachmentsRef?.let { atts ->
                    val phase = latestState.voiceDefenseHud.phase
                    val inActivePlay = phase != com.echoloci.spatial.model.VoiceDefensePhase.READY ||
                        latestState.voiceDefenseHud.isCountingDown
                    val ended = phase == com.echoloci.spatial.model.VoiceDefensePhase.GAME_OVER
                    if (inActivePlay) {
                        val (hudPos, hudRot) = voiceDefenseCtrl.getSpatialHudPose()
                        if (ended) {
                            val (settlePos, settleRot) = com.echoloci.spatial.scene.SpatialGameDockPose.computeCenterSettlementPoseFromDock(
                                dockPos = hudPos,
                                dockYawDeg = hudRot.yaw,
                            )
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_BOTTOM_DOCK,
                                visible = true,
                                position = settlePos,
                                eulerAngles = settleRot,
                            )
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_GAME_TOP_HUD,
                                visible = false,
                            )
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_DUEL_RIGHT_HUD,
                                visible = false,
                            )
                        } else {
                            if (latestDuelExitConfirmOpen) {
                                val (confirmPos, confirmRot) = com.echoloci.spatial.scene.SpatialGameDockPose.computeCenterSettlementPoseFromDock(
                                    dockPos = hudPos,
                                    dockYawDeg = hudRot.yaw,
                                )
                                syncPanelVisibility(
                                    attachments = atts,
                                    id = PANEL_BOTTOM_DOCK,
                                    visible = true,
                                    position = confirmPos,
                                    eulerAngles = confirmRot,
                                )
                            } else {
                                syncPanelVisibility(
                                    attachments = atts,
                                    id = PANEL_BOTTOM_DOCK,
                                    visible = false,
                                )
                            }
                            val (leftPos, leftRot) = voiceDefenseCtrl.getArenaSideHudPose()
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_GAME_TOP_HUD,
                                visible = true,
                                position = leftPos,
                                eulerAngles = leftRot,
                                scale = 1.28f,
                            )
                            val (rightPos, rightRot) = voiceDefenseCtrl.getArenaRightHudPose()
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_DUEL_RIGHT_HUD,
                                visible = true,
                                position = rightPos,
                                eulerAngles = rightRot,
                                scale = 1.28f,
                            )
                        }
                    }
                    if (latestState.toastMessage != null) {
                        val (toastPos, toastRot) = voiceDefenseCtrl.getSpatialToastPose()
                        syncPanelVisibility(
                            attachments = atts,
                            id = PANEL_TOAST,
                            visible = true,
                            position = toastPos,
                            eulerAngles = toastRot,
                        )
                    }
                }
            }
        }
        voiceDefenseCtrl.onHudPoseUpdated = { hudPos, hudRot ->
            if (isFullImmersionStage && latestState.screen == AppScreen.VOICE_DEFENSE) {
                controllers.attachmentsRef?.let { atts ->
                    val phase = latestState.voiceDefenseHud.phase
                    val inActivePlay = phase != com.echoloci.spatial.model.VoiceDefensePhase.READY ||
                        latestState.voiceDefenseHud.isCountingDown
                    val ended = phase == com.echoloci.spatial.model.VoiceDefensePhase.GAME_OVER
                    if (inActivePlay) {
                        if (ended) {
                            val (settlePos, settleRot) = com.echoloci.spatial.scene.SpatialGameDockPose.computeCenterSettlementPoseFromDock(
                                dockPos = hudPos,
                                dockYawDeg = hudRot.yaw,
                            )
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_BOTTOM_DOCK,
                                visible = true,
                                position = settlePos,
                                eulerAngles = settleRot,
                            )
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_GAME_TOP_HUD,
                                visible = false,
                            )
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_DUEL_RIGHT_HUD,
                                visible = false,
                            )
                        } else {
                            if (latestDuelExitConfirmOpen) {
                                val (confirmPos, confirmRot) = com.echoloci.spatial.scene.SpatialGameDockPose.computeCenterSettlementPoseFromDock(
                                    dockPos = hudPos,
                                    dockYawDeg = hudRot.yaw,
                                )
                                syncPanelVisibility(
                                    attachments = atts,
                                    id = PANEL_BOTTOM_DOCK,
                                    visible = true,
                                    position = confirmPos,
                                    eulerAngles = confirmRot,
                                )
                            } else {
                                syncPanelVisibility(
                                    attachments = atts,
                                    id = PANEL_BOTTOM_DOCK,
                                    visible = false,
                                )
                            }
                            val (arenaHudPos, arenaHudRot) = voiceDefenseCtrl.getArenaSideHudPose()
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_GAME_TOP_HUD,
                                visible = true,
                                position = arenaHudPos,
                                eulerAngles = arenaHudRot,
                                scale = 1.28f,
                            )
                            val (rightHudPos, rightHudRot) = voiceDefenseCtrl.getArenaRightHudPose()
                            syncPanelVisibility(
                                attachments = atts,
                                id = PANEL_DUEL_RIGHT_HUD,
                                visible = true,
                                position = rightHudPos,
                                eulerAngles = rightHudRot,
                                scale = 1.28f,
                            )
                        }
                    }
                }
            }
        }
        controllers.envController = envCtrl
        controllers.sceneController = sceneCtrl
        controllers.palaceController = palaceCtrl
        controllers.visionController = visionCtrl
        controllers.voiceCannonController = voiceCannonCtrl
        controllers.voiceDefenseController = voiceDefenseCtrl
        controllers.sharedAsrEngine = sharedAsrEngine
        controllers.attachmentsRef = attachments
        controllers.initialized = true

        val initialState = latestState
        if (isFullImmersionStage) {
            val centerPos = if (initialState.screen == AppScreen.WELCOME_FIRST) {
                POS_CENTER_WELCOME
            } else {
                POS_CENTER_DEFAULT
            }

            attachPanelEntity(content, attachments, PANEL_CENTER, offsetPos(centerPos, coordinateOffset))
            attachPanelEntity(content, attachments, PANEL_BOOK_SELECT_TOP, offsetPos(POS_BOOK_SELECT_TOP, coordinateOffset))
            attachPanelEntity(content, attachments, PANEL_BOOK_SELECT_BOTTOM, offsetPos(POS_BOOK_SELECT_BOTTOM, coordinateOffset))
            attachPanelEntity(content, attachments, PANEL_HOME_LEFT, offsetPos(POS_HOME_LEFT, coordinateOffset), ROT_HOME_LEFT)
            attachPanelEntity(content, attachments, PANEL_HOME_CENTER, offsetPos(POS_HOME_CENTER, coordinateOffset), ROT_HOME_CENTER)
            attachPanelEntity(content, attachments, PANEL_HOME_RIGHT, offsetPos(POS_HOME_RIGHT, coordinateOffset), ROT_HOME_RIGHT)
            attachPanelEntity(content, attachments, PANEL_STUDY_RIGHT, offsetPos(POS_STUDY_RIGHT, coordinateOffset), ROT_STUDY_RIGHT)
            attachPanelEntity(content, attachments, PANEL_MASTERED_HINT, offsetPos(POS_MASTERED_HINT, coordinateOffset))
            attachPanelEntity(content, attachments, PANEL_WORDLIST_MAIN, offsetPos(POS_WORDLIST_MAIN, coordinateOffset), ROT_HOME_CENTER)
            attachPanelEntity(content, attachments, PANEL_WORDLIST_DETAIL, offsetPos(POS_WORDLIST_DETAIL, coordinateOffset), ROT_STUDY_RIGHT)
            attachPanelEntity(content, attachments, PANEL_CAPTION_PILL, offsetPos(POS_CAPTION_PILL, coordinateOffset))
            attachPanelEntity(content, attachments, PANEL_BOTTOM_DOCK, offsetPos(POS_BOTTOM_DOCK, coordinateOffset))
            // Native PICO camera-locked HUD for Object Vision (glued directly to HMD screen, zero manual math)
            val cameraHudAnchor = AnchorEntity(AnchorTarget.createCameraTarget()).apply {
                setName("echoloci_camera_hud_anchor")
            }
            content.addEntity(cameraHudAnchor)
            attachments.entity(PANEL_VISION_HUD)?.let { visionHudEnt ->
                visionHudEnt.ensureTransform().apply {
                    setPosition(Vector3(0f, 0.21f, -0.78f))
                    setEulerAngles(EulerAngles(0f, 0f, 0f))
                }
                visionHudEnt.enabled = false
                cameraHudAnchor.addChild(visionHudEnt)
            }
            attachPanelEntity(content, attachments, PANEL_GAME_TOP_HUD, Vector3(0f, 1.79f, -1.05f))
            attachPanelEntity(content, attachments, PANEL_DUEL_RIGHT_HUD, Vector3(0.96f, 1.40f, -1.52f))
            attachPanelEntity(content, attachments, PANEL_WORD_DETAIL, offsetPos(POS_WORD_DETAIL_CENTER, coordinateOffset))
            attachPanelEntity(content, attachments, PANEL_PALACE_ACTION_BAR, offsetPos(POS_WORD_DETAIL_CENTER, coordinateOffset))
            attachPanelEntity(content, attachments, PANEL_PALACE_BOOK, Vector3(0f, 1.24f, -0.62f))
            attachPanelEntity(content, attachments, PANEL_TOAST, offsetPos(POS_TOAST, coordinateOffset))
        }

        syncStageState(
            state = initialState,
            isFullImmersionStage = isFullImmersionStage,
            environmentPickerOpen = environmentPickerOpen,
            textStylePickerOpen = textStylePickerOpen,
            readingSettingsOpen = readingSettingsOpen,
            duelExitConfirmOpen = duelExitConfirmOpen,
            coordinateOffset = coordinateOffset,
            controllers = controllers,
            attachments = attachments,
            store = store,
            lastConsumedAbsorbId = lastConsumedAbsorbId,
            onConsumeAbsorbId = { lastConsumedAbsorbId = it },
        )
        controllers.sceneController?.setStageLayerVisible(latestShow3DStage)
    }

    val onSpatialUpdate: (SpatialViewContent, SpatialViewAttachments) -> Unit = { _, attachments ->
        if (controllers.initialized) {
            controllers.attachmentsRef = attachments
            syncStageState(
                state = state,
                isFullImmersionStage = isFullImmersionStage,
                environmentPickerOpen = environmentPickerOpen,
                textStylePickerOpen = textStylePickerOpen,
                readingSettingsOpen = readingSettingsOpen,
                duelExitConfirmOpen = duelExitConfirmOpen,
                coordinateOffset = coordinateOffset,
                controllers = controllers,
                attachments = attachments,
                store = store,
                lastConsumedAbsorbId = lastConsumedAbsorbId,
                onConsumeAbsorbId = { lastConsumedAbsorbId = it },
            )
            controllers.sceneController?.setStageLayerVisible(latestShow3DStage)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!isFullImmersionStage) {
            SpatialView(
                modifier = spatialInputModifier,
                attachments = {},
                initial = onSpatialInitial,
                update = onSpatialUpdate,
            )

            if (!stageOwnsForegroundUi) {
                PlanarCenterContent(
                    state = state,
                    controllers = controllers,
                    store = store,
                    activeHomeTab = activeHomeTab,
                    onSelectHomeTab = { tab ->
                        readingSettingsOpen = false
                        environmentPickerOpen = false
                        setTextStylePickerOpen(false)
                        activeHomeTab = tab
                    },
                    readingSettingsOpen = readingSettingsOpen,
                    environmentPickerOpen = environmentPickerOpen,
                    textStylePickerOpen = textStylePickerOpen,
                    onToggleReadingSettings = {
                        environmentPickerOpen = false
                        setTextStylePickerOpen(false)
                        readingSettingsOpen = !readingSettingsOpen
                    },
                    onCloseReadingSettings = { readingSettingsOpen = false },
                    onCloseEnvironmentPicker = { environmentPickerOpen = false },
                    onCloseTextStylePicker = { setTextStylePickerOpen(false) },
                    openWindowSafe = openWindowSafe,
                )

                PlanarSideWindows(
                    state = state,
                    activeHomeTab = activeHomeTab,
                    onSelectHomeTab = { tab ->
                        readingSettingsOpen = false
                        environmentPickerOpen = false
                        setTextStylePickerOpen(false)
                        activeHomeTab = tab
                    },
                    readingSettingsOpen = readingSettingsOpen,
                    environmentPickerOpen = environmentPickerOpen,
                    textStylePickerOpen = textStylePickerOpen,
                    onToggleEnvironmentPicker = {
                        readingSettingsOpen = false
                        setTextStylePickerOpen(false)
                        environmentPickerOpen = !environmentPickerOpen
                    },
                    onToggleTextStylePicker = {
                        readingSettingsOpen = false
                        environmentPickerOpen = false
                        setTextStylePickerOpen(!textStylePickerOpen)
                    },
                    onCloseReadingSettings = { readingSettingsOpen = false },
                    onCloseEnvironmentPicker = { environmentPickerOpen = false },
                    onCloseTextStylePicker = { setTextStylePickerOpen(false) },
                    controllers = controllers,
                    store = store,
                    stageScope = stageScope,
                    openWindowSafe = openWindowSafe,
                )

                if (masteredOrbHovered &&
                    state.toastMessage == null &&
                    state.screen == AppScreen.SHADOWING_STUDY &&
                    !environmentPickerOpen &&
                    state.pendingPinWordId == null &&
                    state.classicCheckState == null &&
                    state.currentShadowingWord != null
                ) {
                    Augment(
                        anchor = NormalizedPoint3D.TopBack,
                        alignment = AugmentContentAlignment.BottomCenter,
                        offset = DpOffset3D(x = 0.dp, y = (-8).dp, z = 56.dp),
                        cornerRadius = 50.dp,
                        enableMaterialBackground = false,
                        focusable = true,
                    ) {
                        PicoTheme {
                            MasteredOrbHintPill(
                                onClick = { controllers.sceneController?.triggerMasteredOrbAbsorbAndMark() },
                            )
                        }
                    }
                }

                state.toastMessage?.let { msg ->
                    val hasTopCapsule = state.screen == AppScreen.WORD_LIST &&
                        state.activeWordListSection == WordListSection.LEARNED_HISTORY &&
                        !state.wordListGroupPickerActive
                    Augment(
                        anchor = NormalizedPoint3D.TopBack,
                        alignment = AugmentContentAlignment.BottomCenter,
                        offset = DpOffset3D(x = 0.dp, y = if (hasTopCapsule) (-74).dp else (-18).dp, z = 64.dp),
                        cornerRadius = 999.dp,
                        enableMaterialBackground = false,
                        focusable = false,
                    ) {
                        PicoTheme {
                            EchoToastPill(message = msg)
                        }
                    }
                }
            }
        } else {
            SpatialView(
                modifier = spatialInputModifier,
                attachments = {
                    AttachmentPanel(id = PANEL_CENTER) {
                        PicoTheme {
                            val s = stateHolder.value
                            if (!s.isLoaded) {
                                WelcomeBackOverlay(onContinue = {})
                            } else {
                                when (s.screen) {
                                    AppScreen.WELCOME_FIRST -> {
                                        WelcomeFirstOverlay(
                                            onStartClick = { store.completeWelcomeStart() },
                                        )
                                    }
                                    AppScreen.WELCOME_BACK -> {
                                        WelcomeBackOverlay(
                                            onContinue = { store.finishWelcomeBack() },
                                        )
                                    }
                                    AppScreen.SESSION_SETUP -> {
                                        SessionSetupOverlay(
                                            state = s,
                                            onStartSession = store::startShadowingSession,
                                            onBack = { store.navigateTo(AppScreen.HOME) },
                                            onSetClassicMode = { classic ->
                                                store.updateSettings(classicStudyMode = classic)
                                            },
                                            onSelectStudyGroupSize = { count ->
                                                store.updateSettings(wordsPerSession = count)
                                            },
                                            onSelectReviewGroupSize = { count ->
                                                store.updateSettings(reviewGroupSize = count)
                                            },
                                        )
                                    }
                                    AppScreen.VOICE_DEFENSE -> {
                                        if (s.voiceDefenseInPlay &&
                                            s.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.READY &&
                                            !s.voiceDefenseHud.isCountingDown
                                        ) {
                                            VoiceDefenseReadyOverlay(
                                                state = s,
                                                fillContainer = false,
                                                showExitButton = true,
                                                onSelectGameKind = { kind -> store.selectWordGameKind(kind) },
                                                onSelectDuelStartStage = { stage -> store.selectDuelStartStage(stage) },
                                                onSelectDifficulty = { diff -> store.selectVoiceDefenseDifficulty(diff) },
                                                onStartGame = { store.requestVoiceDefenseStart() },
                                                onExitHome = { store.returnFromImmersive() },
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.size(1.dp))
                                        }
                                    }
                                    AppScreen.SHADOWING_STUDY -> {
                                        when {
                                            s.classicCheckState != null -> {
                                                ClassicCheckOverlayCard(
                                                    checkState = s.classicCheckState,
                                                    onSelectOption = store::answerClassicCheck,
                                                    onRevealAnswer = store::revealClassicCheckAnswer,
                                                    onSpeakWord = {
                                                        store.audioEngine.speakWordQuick(s.classicCheckState.question.wordEntry)
                                                    },
                                                    onContinue = store::dismissClassicCheckAndAdvance,
                                                )
                                            }
                                            environmentPickerOpen -> {
                                                EnvironmentPickerOverlay(
                                                    activeEnvironment = s.settings.shadowingEnvironment,
                                                    onSelectEnvironment = { env ->
                                                        store.selectStudyEnvironment(env)
                                                        environmentPickerOpen = false
                                                    },
                                                    onClose = { environmentPickerOpen = false },
                                                )
                                            }
                                            textStylePickerOpen -> {
                                                Text3DStyleOverlay(
                                                    activeFontStyle = s.settings.shadowingFontStyle,
                                                    activeTextMode = s.settings.shadowingTextMode,
                                                    activeTextColor = s.settings.shadowingTextColor,
                                                    onSelectFontStyle = { fontStyle ->
                                                        store.updateSettings(shadowingFontStyle = fontStyle)
                                                    },
                                                    onSelectTextMode = { textMode ->
                                                        store.updateSettings(shadowingTextMode = textMode)
                                                    },
                                                    onSelectTextColor = { textColor ->
                                                        store.updateSettings(shadowingTextColor = textColor)
                                                    },
                                                    onClose = { setTextStylePickerOpen(false) },
                                                )
                                            }
                                            readingSettingsOpen -> {
                                                ReadingSettingsPopover(
                                                    state = s,
                                                    onToggleChineseReading = { enabled ->
                                                        store.updateSettings(enableChineseReading = enabled)
                                                    },
                                                    onSelectWordRepeat = { count ->
                                                        store.updateSettings(wordRepeatCount = count)
                                                    },
                                                    onToggleExampleReading = { enabled ->
                                                        store.updateSettings(enableExampleReading = enabled)
                                                    },
                                                    onSelectExampleRepeat = { count ->
                                                        store.updateSettings(exampleRepeatCount = count)
                                                    },
                                                    onToggleSlowPlayback = { store.toggleSlowPlayback() },
                                                    onCycleAutoAdvance = { store.cycleAutoAdvanceMode() },
                                                    onClose = { readingSettingsOpen = false },
                                                )
                                            }
                                            else -> Spacer(modifier = Modifier.size(1.dp))
                                        }
                                    }
                                    else -> Spacer(modifier = Modifier.size(1.dp))
                                }
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_BOOK_SELECT_TOP) {
                        PicoTheme {
                            val s = stateHolder.value
                            if (s.screen == AppScreen.BOOK_SELECT) {
                                BookSelectTopBar(
                                    activeLang = s.bookSelectLanguage,
                                    onSwitchLanguage = store::switchBookSelectorLanguage,
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_BOOK_SELECT_BOTTOM) {
                        PicoTheme {
                            val s = stateHolder.value
                            if (s.screen == AppScreen.BOOK_SELECT) {
                                BookSelectBottomBar(
                                    state = s,
                                    onFocusBook = store::focusBookInSelector,
                                    onConfirmBook = store::confirmBookSelection,
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_HOME_LEFT) {
                        PicoTheme {
                            val s = stateHolder.value
                            if (s.pendingPinWordId == null &&
                                (s.screen == AppScreen.HOME ||
                                    s.screen == AppScreen.OPEN_BOOK ||
                                    s.screen == AppScreen.WORD_LIST ||
                                    s.screen == AppScreen.QUIZ)
                            ) {
                                HomeLeftFloatingNavRail(
                                    selectedTabIndex = if (s.screen == AppScreen.WORD_LIST || s.screen == AppScreen.QUIZ) 0 else activeHomeTab.ordinal,
                                    showBackInsteadOfHome = s.screen == AppScreen.WORD_LIST || s.screen == AppScreen.QUIZ,
                                    onSelectHome = {
                                        if (s.screen == AppScreen.WORD_LIST && s.wordListGroupPickerActive) {
                                            store.setWordListGroupPickerActive(false)
                                        } else {
                                            activeHomeTab = HomeMainTab.HOME
                                            if (s.screen == AppScreen.WORD_LIST || s.screen == AppScreen.QUIZ) {
                                                store.navigateTo(AppScreen.HOME)
                                            }
                                        }
                                    },
                                    onSelectEnvironment = {
                                        activeHomeTab = HomeMainTab.ENVIRONMENT
                                        if (s.screen == AppScreen.WORD_LIST || s.screen == AppScreen.QUIZ) {
                                            store.navigateTo(AppScreen.HOME)
                                        }
                                    },
                                    onSelectSettings = {
                                        activeHomeTab = HomeMainTab.SETTINGS
                                        if (s.screen == AppScreen.WORD_LIST || s.screen == AppScreen.QUIZ) {
                                            store.navigateTo(AppScreen.HOME)
                                        }
                                    },
                                )
                            } else if (s.pendingPinWordId == null && s.screen == AppScreen.SHADOWING_STUDY) {
                                StudyLeftFloatingNavRail(
                                    environmentPickerOpen = environmentPickerOpen,
                                    textStylePickerOpen = textStylePickerOpen,
                                    horizontalChalkTray = isFullImmersionStage &&
                                        s.settings.shadowingEnvironment.isImmersiveVirtual,
                                    onBackHome = {
                                        environmentPickerOpen = false
                                        setTextStylePickerOpen(false)
                                        store.navigateTo(AppScreen.HOME)
                                    },
                                    onToggleEnvironmentPicker = {
                                        readingSettingsOpen = false
                                        setTextStylePickerOpen(false)
                                        environmentPickerOpen = !environmentPickerOpen
                                    },
                                    onToggleTextStylePicker = {
                                        readingSettingsOpen = false
                                        environmentPickerOpen = false
                                        setTextStylePickerOpen(!textStylePickerOpen)
                                    },
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_HOME_CENTER) {
                        PicoTheme {
                            val s = stateHolder.value
                            if ((s.screen == AppScreen.HOME || s.screen == AppScreen.OPEN_BOOK) &&
                                s.pendingPinWordId == null
                            ) {
                                SpatialWingTransitionBox(key = s.screen) {
                                    ActiveHomeCenterPanel(
                                        state = s,
                                        store = store,
                                        openWindowSafe = openWindowSafe,
                                        fillContainer = false,
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_HOME_RIGHT) {
                        PicoTheme {
                            val s = stateHolder.value
                            if ((s.screen == AppScreen.HOME || s.screen == AppScreen.OPEN_BOOK) &&
                                s.pendingPinWordId == null
                            ) {
                                SpatialWingTransitionBox(key = s.screen) {
                                    ActiveHomeRightPanel(
                                        state = s,
                                        store = store,
                                        openWindowSafe = openWindowSafe,
                                        fillContainer = false,
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_STUDY_RIGHT) {
                        PicoTheme {
                            val s = stateHolder.value
                            if (s.screen == AppScreen.SHADOWING_STUDY &&
                                s.studyShowLeftList &&
                                s.pendingPinWordId == null
                            ) {
                                SpatialWingTransitionBox(key = "study_right_list_${s.studyShowLeftList}") {
                                    StudyRightListPanel(
                                        state = s,
                                        onSelectIndex = { idx -> store.jumpToShadowingIndex(idx) },
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_MASTERED_HINT) {
                        PicoTheme {
                            val s = stateHolder.value
                            if (masteredOrbHovered &&
                                s.toastMessage == null &&
                                s.screen == AppScreen.SHADOWING_STUDY &&
                                s.pendingPinWordId == null &&
                                s.classicCheckState == null &&
                                s.currentShadowingWord != null
                            ) {
                                MasteredOrbHintPill(
                                    onClick = { controllers.sceneController?.triggerMasteredOrbAbsorbAndMark() },
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_WORDLIST_MAIN) {
                        PicoTheme {
                            val s = stateHolder.value
                            if (s.screen == AppScreen.WORD_LIST && s.pendingPinWordId == null) {
                                SpatialWingTransitionBox(key = "wordlist_${s.activeWordListSection}_${s.wordListGroupPickerActive}") {
                                    ActiveWordListMainPanel(
                                        state = s,
                                        store = store,
                                        openWindowSafe = openWindowSafe,
                                        fillContainer = false,
                                    )
                                }
                            } else if (s.screen == AppScreen.QUIZ && s.pendingPinWordId == null) {
                                SpatialWingTransitionBox(key = "quiz_inplace") {
                                    QuizSubwindow(
                                        inPlace = true,
                                        fillContainer = false,
                                        onBackHome = { store.navigateTo(AppScreen.HOME) },
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_WORDLIST_DETAIL) {
                        PicoTheme {
                            val s = stateHolder.value
                            val previewGroup = s.previewedWordListGroup
                            if (s.screen == AppScreen.WORD_LIST &&
                                s.pendingPinWordId == null &&
                                (previewGroup != null || s.inspectedListWordId != null)
                            ) {
                                SpatialWingTransitionBox(key = previewGroup?.title ?: s.inspectedListWordId ?: "") {
                                    if (previewGroup != null) {
                                        WordListGroupPreviewWing(
                                            state = s,
                                            preview = previewGroup,
                                            fillContainer = false,
                                            onSpeakWord = { entry -> store.audioEngine.speakWordQuick(entry) },
                                            onStartStudy = { ids, label -> store.startOrderedGroupStudy(ids, label) },
                                            onClose = { store.clearWordListGroupPreview() },
                                        )
                                    } else {
                                        ActiveWordListRightDetailWing(
                                            state = s,
                                            store = store,
                                            stageScope = stageScope,
                                            fillContainer = false,
                                        )
                                    }
                                }
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_CAPTION_PILL) {
                        PicoTheme {
                            val s = stateHolder.value
                            val currentWord = s.currentShadowingWord
                            if (s.screen == AppScreen.SHADOWING_STUDY && currentWord != null) {
                                ActiveShadowingLowerCards(
                                    state = s,
                                    currentWord = currentWord,
                                    readingSettingsOpen = false,
                                    textStylePickerOpen = false,
                                    renderReadingSettingsInline = false,
                                    renderTextStyleOverlayInline = false,
                                    onCloseReadingSettings = { readingSettingsOpen = false },
                                    onCloseTextStylePicker = { setTextStylePickerOpen(false) },
                                    store = store,
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_VISION_HUD) {
                        PicoTheme {
                            val s = stateHolder.value
                            if (s.screen == AppScreen.OBJECT_VISION && s.objectVisionInPlay) {
                                ActiveObjectVisionControl(
                                    state = s,
                                    controllers = controllers,
                                    store = store,
                                    fillContainer = false,
                                    showExitButton = true,
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_BOTTOM_DOCK) {
                        PicoTheme {
                            val s = stateHolder.value
                            val defenseEnded = s.screen == AppScreen.VOICE_DEFENSE &&
                                s.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.GAME_OVER
                            val agentEnded = s.screen == AppScreen.VOICE_CANNON &&
                                s.voiceCannonInPlay &&
                                s.voiceAgentHud.gameOver
                            val agentPaused = s.screen == AppScreen.VOICE_CANNON &&
                                s.voiceCannonInPlay &&
                                s.voiceAgentHud.paused &&
                                !s.voiceAgentHud.gameOver
                            if (defenseEnded || agentEnded) {
                                SpatialGameSettlementPanel(
                                    state = s,
                                    onRestartDefense = { store.requestVoiceDefenseStart() },
                                    onNextDefenseStage = { store.advanceVoiceDefenseNextStageAndStart() },
                                    onDefenseReturnReady = { store.requestVoiceDefenseReturnReady() },
                                    onRestartAgent = { store.requestVoiceAgentRestart() },
                                    onExitHome = { store.returnFromImmersive() },
                                )
                            } else if (s.screen == AppScreen.VOICE_DEFENSE && duelExitConfirmOpen) {
                                SpatialDuelExitConfirmModal(
                                    onContinue = { duelExitConfirmOpen = false },
                                    onConfirmExit = {
                                        duelExitConfirmOpen = false
                                        store.returnFromImmersive()
                                    },
                                )
                            } else if (agentPaused) {
                                SpatialAgentPausePanel(
                                    stage = s.voiceAgentHud.stage,
                                    score = s.voiceAgentHud.score,
                                    onResume = { store.requestVoiceAgentTogglePause() },
                                    onRestart = { store.requestVoiceAgentRestart() },
                                    onExitHome = { store.returnFromImmersive() },
                                )
                            } else if (s.screen == AppScreen.VOICE_CANNON &&
                                s.voiceCannonInPlay &&
                                !s.voiceAgentHud.gameOver &&
                                !s.voiceAgentHud.paused &&
                                !s.voiceAgentHud.isCountingDown
                            ) {
                                SpatialAgentPlayingCardDock(
                                    state = s,
                                    liveTelemetryFlow = store.voiceCannonTelemetry,
                                    onSpeakWord = { wordText ->
                                        store.audioEngine.speakObjectWordQuick(
                                            text = wordText,
                                            language = com.echoloci.spatial.model.Language.EN,
                                            reading = "",
                                        )
                                    },
                                    onAgentTogglePause = { store.requestVoiceAgentTogglePause() },
                                    onAgentRestart = { store.requestVoiceAgentRestart() },
                                    onExitHome = { store.returnFromImmersive() },
                                )
                            } else if (s.pendingPinWordId != null || s.screen in BOTTOM_DOCK_SCREENS) {
                                ActiveBottomDockContent(
                                    state = s,
                                    controllers = controllers,
                                    store = store,
                                    readingSettingsOpen = readingSettingsOpen,
                                    onToggleReadingSettings = {
                                        setTextStylePickerOpen(false)
                                        readingSettingsOpen = !readingSettingsOpen
                                    },
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_PALACE_ACTION_BAR) {
                        PicoTheme {
                            val s = stateHolder.value
                            val actionWordId = s.palaceActionBarWordId
                            val palaceAnchor = if (s.screen == AppScreen.MEMORY_PALACE && actionWordId != null) {
                                s.currentBookMemoryAnchors.firstOrNull { it.wordId == actionWordId }
                            } else {
                                null
                            }
                            if (palaceAnchor != null) {
                                Box(
                                    modifier = Modifier.size(width = 480.dp, height = 155.dp),
                                    contentAlignment = Alignment.TopCenter,
                                ) {
                                    PalaceSpatialCardActionBar(
                                        anchor = palaceAnchor,
                                        onOpenPlanarDetail = {
                                            store.openPalaceWordDetail(palaceAnchor.wordId)
                                        },
                                        onSetStyle = { style ->
                                            store.updatePalaceAnchorAppearance(
                                                wordId = palaceAnchor.wordId,
                                                noteStyle = style,
                                                noteColor = palaceAnchor.noteColor,
                                            )
                                        },
                                        onSetColor = { color ->
                                            store.updatePalaceAnchorAppearance(
                                                wordId = palaceAnchor.wordId,
                                                noteStyle = palaceAnchor.noteStyle,
                                                noteColor = color,
                                            )
                                        },
                                        onMarkMasteredAndRetract = {
                                            controllers.palaceController?.retractWordToBook(
                                                wordId = palaceAnchor.wordId,
                                                markMastered = true,
                                            )
                                        },
                                        onRetract = {
                                            controllers.palaceController?.retractWordToBook(
                                                wordId = palaceAnchor.wordId,
                                                markMastered = false,
                                            )
                                        },
                                        showOpenGrimoireButton = !PalaceGrimoireBridge.isWindowVisible,
                                        onOpenGrimoire = {
                                            runCatching {
                                                navigator.restoreWindowContainer(EchoWindows.PALACE_GRIMOIRE, "single")
                                            }
                                            runCatching {
                                                navigator.openWindowContainer(EchoWindows.PALACE_GRIMOIRE, tag = "single")
                                            }
                                        },
                                        onClose = { store.dismissPalaceActionBar() },
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_WORD_DETAIL) {
                        PicoTheme {
                            val s = stateHolder.value
                            val detail = s.activeWordDetail
                            val isPalaceDetail = s.screen == AppScreen.MEMORY_PALACE
                            val isVisionDetail = s.screen == AppScreen.OBJECT_VISION
                            val panelW = when {
                                isVisionDetail -> 300.dp
                                isPalaceDetail -> 310.dp
                                else -> 360.dp
                            }
                            val panelH = when {
                                isVisionDetail -> 350.dp
                                isPalaceDetail -> 360.dp
                                else -> 560.dp
                            }
                            Box(modifier = Modifier.size(width = panelW, height = panelH)) {
                                if (detail != null && s.pendingPinWordId == null) {
                                    val entry = detail.entry
                                    val matchingPalaceColor = if (isPalaceDetail) {
                                        s.currentBookMemoryAnchors.firstOrNull { it.wordId == entry.id }?.noteColor
                                    } else {
                                        null
                                    }
                                    WordListRightDetailWing(
                                        state = s,
                                        overrideEntry = entry,
                                        palaceNoteColor = matchingPalaceColor,
                                        showFooterActions = !isPalaceDetail && !isVisionDetail,
                                        showRelatedWords = !isPalaceDetail && !isVisionDetail,
                                        fillContainer = true,
                                        onClose = { store.dismissWordDetail() },
                                        onSpeakNormal = {
                                            if (detail.source == WordDetailSource.OBJECT_VISION || store.isObjectVisionWord(entry.id)) {
                                                store.audioEngine.speakObjectWordQuick(
                                                    text = entry.word,
                                                    language = entry.language,
                                                    reading = entry.reading,
                                                )
                                            } else {
                                                store.audioEngine.speakWordQuick(entry)
                                            }
                                        },
                                        onSpeakSlow = { w ->
                                            stageScope.launch {
                                                store.audioEngine.stopSpeech()
                                                store.audioEngine.speakForeignAndWait(w, speed = 0.72f)
                                            }
                                        },
                                        onSpeakExample = { w ->
                                            val ex = w.exampleForeign
                                            if (ex.isNotBlank()) {
                                                stageScope.launch {
                                                    store.audioEngine.stopSpeech()
                                                    store.audioEngine.speakTextAndWait(ex, Locale.US, s.settings.playbackSpeed)
                                                }
                                            }
                                        },
                                        onToggleVocab = { wid ->
                                            if (!store.isObjectVisionWord(wid)) {
                                                store.toggleVocabStatus(wid)
                                            }
                                        },
                                        onToggleMastered = { wid ->
                                            if (!store.isObjectVisionWord(wid)) {
                                                store.toggleMasteredStatus(wid, "spatial_detail")
                                            }
                                        },
                                        onPinInPalace = { wid ->
                                            if (!store.isObjectVisionWord(wid)) {
                                                store.requestToggleFavoriteOrPin(wid)
                                            }
                                        },
                                        onStudyFromWord = { w ->
                                            if (!store.isObjectVisionWord(w.id)) {
                                                store.dismissWordDetail()
                                                store.startOrderedGroupStudy(listOf(w.id), w.word)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_GAME_TOP_HUD) {
                        PicoTheme {
                            val s = stateHolder.value
                            val defensePlaying = s.screen == AppScreen.VOICE_DEFENSE &&
                                (s.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.PLAYING ||
                                    s.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.WAVE_CLEAR ||
                                    s.voiceDefenseHud.isCountingDown)
                            if (defensePlaying) {
                                SpatialGameTopStatusBar(
                                    state = s,
                                    liveTelemetryFlow = store.voiceCannonTelemetry,
                                    onDefenseHint = { store.requestVoiceDefenseHint() },
                                    onDefenseRecenter = { store.requestVoiceDefenseRecenter() },
                                    onDefenseReturnReady = { store.requestVoiceDefenseReturnReady() },
                                    onAgentTogglePause = { store.requestVoiceAgentTogglePause() },
                                    onAgentRestart = { store.requestVoiceAgentRestart() },
                                    onExitHome = { store.returnFromImmersive() },
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_DUEL_RIGHT_HUD) {
                        PicoTheme {
                            val s = stateHolder.value
                            val defensePlaying = s.screen == AppScreen.VOICE_DEFENSE &&
                                (s.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.PLAYING ||
                                    s.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.WAVE_CLEAR ||
                                    s.voiceDefenseHud.isCountingDown)
                            if (defensePlaying) {
                                SpatialDuelRightOpponentHud(
                                    state = s,
                                    onExitHome = { duelExitConfirmOpen = true },
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_PALACE_BOOK) {
                        PicoTheme {
                            val s = stateHolder.value
                            if (s.screen == AppScreen.MEMORY_PALACE) {
                                PalaceGrimoirePageOverlay(
                                    state = s,
                                    onSummonWord = { wid ->
                                        controllers.palaceController?.summonWordFromBook(wid)
                                    },
                                    onRetractWord = { wid ->
                                        controllers.palaceController?.retractWordToBook(wid, markMastered = false)
                                    },
                                    onMarkMasteredAndRetract = { wid ->
                                        controllers.palaceController?.retractWordToBook(wid, markMastered = true)
                                    },
                                    onInspectWord = { word ->
                                        store.openPalaceWordDetail(word.id)
                                        store.audioEngine.speakObjectWordQuick(
                                            text = word.word,
                                            language = word.language,
                                            reading = word.reading,
                                        )
                                    },
                                    onPageFlip = { forward ->
                                        controllers.palaceController?.triggerGrimoirePageFlip(forward)
                                    },
                                    onRecenterConsole = {
                                        controllers.palaceController?.recenterConsole()
                                    },
                                    onExitPalace = {
                                        val palace = controllers.palaceController
                                        if (palace != null) {
                                            palace.beginExitRitual {
                                                store.returnFromImmersive()
                                            }
                                        } else {
                                            store.returnFromImmersive()
                                        }
                                    },
                                )
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }

                    AttachmentPanel(id = PANEL_TOAST) {
                        PicoTheme {
                            val msg = stateHolder.value.toastMessage
                            if (msg != null) {
                                EchoToastPill(message = msg)
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }
                        }
                    }
                },
                initial = onSpatialInitial,
                update = onSpatialUpdate,
            )
        }
    }
}

@Composable
private fun PlanarCenterContent(
    state: EchoLociUiState,
    controllers: StageControllersHolder,
    store: EchoLociStore,
    activeHomeTab: HomeMainTab,
    onSelectHomeTab: (HomeMainTab) -> Unit,
    readingSettingsOpen: Boolean,
    environmentPickerOpen: Boolean,
    textStylePickerOpen: Boolean,
    onToggleReadingSettings: () -> Unit,
    onCloseReadingSettings: () -> Unit,
    onCloseEnvironmentPicker: () -> Unit,
    onCloseTextStylePicker: () -> Unit,
    openWindowSafe: (String) -> Unit,
) {
    val isHomeScreen = state.screen == AppScreen.HOME || state.screen == AppScreen.OPEN_BOOK
    Box(modifier = Modifier.fillMaxSize()) {
        if (!state.isLoaded) {
            WelcomeBackOverlay(onContinue = {})
        } else {
            when (state.screen) {
                AppScreen.WELCOME_FIRST -> {
                    WelcomeFirstOverlay(
                        onStartClick = { store.completeWelcomeStart() },
                    )
                }
                AppScreen.WELCOME_BACK -> {
                    WelcomeBackOverlay(
                        onContinue = { store.finishWelcomeBack() },
                    )
                }
                AppScreen.BOOK_SELECT -> {
                    BookSelectStageOverlay(
                        state = state,
                        onFocusBook = store::focusBookInSelector,
                        onConfirmBook = store::confirmBookSelection,
                        onBookDragStart = { controllers.sceneController?.handleSelectorBookDragStart() },
                        onBookDrag = { dx -> controllers.sceneController?.handleSelectorBookDrag(dx, isPointerPx = true) },
                        onBookDragEnd = { controllers.sceneController?.handleSelectorBookDragEnd() },
                    )
                }
                AppScreen.HOME, AppScreen.OPEN_BOOK -> {
                    SpatialWingTransitionBox(key = "${state.screen}_${activeHomeTab.name}") {
                        when (activeHomeTab) {
                            HomeMainTab.HOME -> {
                                ActiveHomeCenterPanel(
                                    state = state,
                                    store = store,
                                    openWindowSafe = openWindowSafe,
                                    onOpenStats = { onSelectHomeTab(HomeMainTab.STATS) },
                                    onBookDragStart = { controllers.sceneController?.handleHomeBookDragStart() },
                                    onBookDrag = { dx, dy ->
                                        controllers.sceneController?.handleHomeBookDrag(dx, dy, isPointerPx = true)
                                    },
                                    onBookDragEnd = { controllers.sceneController?.handleHomeBookDragEnd() },
                                    fillContainer = true,
                                )
                            }
                            HomeMainTab.STATS -> {
                                StatsSettingsSubwindow(
                                    mode = StatsSettingsMode.STATS_ONLY,
                                    onClose = { onSelectHomeTab(HomeMainTab.HOME) },
                                )
                            }
                            HomeMainTab.ENVIRONMENT -> {
                                EnvironmentPickerOverlay(
                                    activeEnvironment = state.settings.shadowingEnvironment,
                                    onSelectEnvironment = { env -> store.selectStudyEnvironment(env) },
                                    onClose = { onSelectHomeTab(HomeMainTab.HOME) },
                                    fillContainer = true,
                                )
                            }
                            HomeMainTab.SETTINGS -> {
                                StatsSettingsSubwindow(
                                    mode = StatsSettingsMode.SETTINGS_ONLY,
                                    onClose = { onSelectHomeTab(HomeMainTab.HOME) },
                                )
                            }
                        }
                    }
                }
                AppScreen.WORD_LIST -> {
                    SpatialWingTransitionBox(key = "wordlist_${state.activeWordListSection}_${state.wordListGroupPickerActive}") {
                        ActiveWordListMainPanel(
                            state = state,
                            store = store,
                            openWindowSafe = openWindowSafe,
                            fillContainer = true,
                        )
                    }
                }
                AppScreen.QUIZ -> {
                    SpatialWingTransitionBox(key = "quiz_inplace") {
                        QuizSubwindow(
                            inPlace = true,
                            fillContainer = true,
                            onBackHome = { store.navigateTo(AppScreen.HOME) },
                        )
                    }
                }
                AppScreen.SESSION_SETUP -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        SessionSetupOverlay(
                            state = state,
                            onStartSession = store::startShadowingSession,
                            onBack = { store.navigateTo(AppScreen.HOME) },
                            onSetClassicMode = { classic ->
                                store.updateSettings(classicStudyMode = classic)
                            },
                            onSelectStudyGroupSize = { count ->
                                store.updateSettings(wordsPerSession = count)
                            },
                            onSelectReviewGroupSize = { count ->
                                store.updateSettings(reviewGroupSize = count)
                            },
                        )
                    }
                }
                AppScreen.SHADOWING_STUDY -> {
                    val currentWord = state.currentShadowingWord
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (state.pendingPinWordId == null) {
                                when {
                                    state.classicCheckState != null -> {
                                        Spacer(modifier = Modifier.size(1.dp))
                                    }
                                    currentWord != null -> {
                                        ActiveShadowingLowerCards(
                                            state = state,
                                            currentWord = currentWord,
                                            readingSettingsOpen = readingSettingsOpen,
                                            textStylePickerOpen = textStylePickerOpen,
                                            renderReadingSettingsInline = false,
                                            renderTextStyleOverlayInline = false,
                                            onCloseReadingSettings = onCloseReadingSettings,
                                            onCloseTextStylePicker = onCloseTextStylePicker,
                                            store = store,
                                        )
                                    }
                                }
                            }
                            ActiveBottomDockContent(
                                state = state,
                                controllers = controllers,
                                store = store,
                                readingSettingsOpen = readingSettingsOpen,
                                onToggleReadingSettings = onToggleReadingSettings,
                            )
                        }
                    }
                }
                AppScreen.VOICE_CANNON -> {
                    SpatialWingTransitionBox(key = "voice_cannon_inplace") {
                        ActiveVoiceCannonControl(
                            state = state,
                            store = store,
                            fillContainer = true,
                            showExitButton = false,
                        )
                    }
                }
                AppScreen.OBJECT_VISION -> {
                    SpatialWingTransitionBox(key = "object_vision_inplace") {
                        ActiveObjectVisionControl(
                            state = state,
                            controllers = controllers,
                            store = store,
                            fillContainer = true,
                            showExitButton = false,
                        )
                    }
                }
                AppScreen.VOICE_DEFENSE -> {
                    if (state.voiceDefenseStagePickerOpen) {
                        SpatialWingTransitionBox(key = "voice_defense_stage_picker_inplace") {
                            VoiceDefenseReadyOverlay(
                                state = state,
                                fillContainer = true,
                                showExitButton = true,
                                onSelectGameKind = { kind -> store.selectWordGameKind(kind) },
                                onSelectDuelStartStage = { stage -> store.selectDuelStartStage(stage) },
                                onSelectDifficulty = { diff -> store.selectVoiceDefenseDifficulty(diff) },
                                onStartGame = { store.startVoiceDefenseFromStagePicker() },
                                onExitHome = { store.returnFromImmersive() },
                            )
                        }
                    } else {
                        SpatialWingTransitionBox(key = "voice_defense_intro_inplace") {
                            VoiceDefenseIntroHubOverlay(
                                state = state,
                                fillContainer = true,
                                onEnterDuel = { store.startVoiceDefenseSession() },
                            )
                        }
                    }
                }
                AppScreen.MEMORY_PALACE -> {
                    SpatialWingTransitionBox(key = "memory_palace_inplace") {
                        ActiveMemoryPalaceControl(
                            state = state,
                            controllers = controllers,
                            store = store,
                            fillContainer = true,
                            showExitButton = false,
                        )
                    }
                }
            }

            if (state.pendingPinWordId != null &&
                state.screen != AppScreen.SHADOWING_STUDY &&
                state.screen != AppScreen.OBJECT_VISION &&
                state.screen != AppScreen.VOICE_CANNON &&
                state.screen != AppScreen.VOICE_DEFENSE
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 20.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    ActiveBottomDockContent(
                        state = state,
                        controllers = controllers,
                        store = store,
                    )
                }
            }

            if (environmentPickerOpen && !isHomeScreen && state.screen != AppScreen.SHADOWING_STUDY) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x28141E2B))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onCloseEnvironmentPicker,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    ) {
                        EnvironmentPickerOverlay(
                            activeEnvironment = state.settings.shadowingEnvironment,
                            onSelectEnvironment = { env ->
                                store.selectStudyEnvironment(env)
                                onCloseEnvironmentPicker()
                            },
                            onClose = onCloseEnvironmentPicker,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ForwardStudyModalAugment(
    content: @Composable () -> Unit,
) {
    Augment(
        anchor = NormalizedPoint3D(0.5f, 1f, 0f),
        alignment = AugmentContentAlignment.BottomCenter,
        offset = DpOffset3D(x = 0.dp, y = (-20).dp, z = 64.dp),
        cornerRadius = 28.dp,
        enableMaterialBackground = false,
        focusable = true,
    ) {
        PicoTheme {
            content()
        }
    }
}

@Composable
private fun LowerStudySettingsAugment(
    content: @Composable () -> Unit,
) {
    // Anchor in front & cleanly below the floating 3D English word (passthrough mode only;
    // classroom virtual room uses PANEL_CENTER and keeps blackboard meaning visible).
    Augment(
        anchor = NormalizedPoint3D(0.5f, 0.58f, 0f),
        alignment = AugmentContentAlignment.TopCenter,
        offset = DpOffset3D(x = 0.dp, y = 14.dp, z = 72.dp),
        cornerRadius = 28.dp,
        enableMaterialBackground = false,
        focusable = true,
    ) {
        PicoTheme {
            content()
        }
    }
}

@Composable
private fun PlanarSideWindows(
    state: EchoLociUiState,
    activeHomeTab: HomeMainTab,
    onSelectHomeTab: (HomeMainTab) -> Unit,
    readingSettingsOpen: Boolean,
    environmentPickerOpen: Boolean,
    textStylePickerOpen: Boolean,
    onToggleEnvironmentPicker: () -> Unit,
    onToggleTextStylePicker: () -> Unit,
    onCloseReadingSettings: () -> Unit,
    onCloseEnvironmentPicker: () -> Unit,
    onCloseTextStylePicker: () -> Unit,
    controllers: StageControllersHolder,
    store: EchoLociStore,
    stageScope: CoroutineScope,
    openWindowSafe: (String) -> Unit,
) {
    if (!state.isLoaded || state.pendingPinWordId != null) return

    val rightWingRot = remember { Rotation3D(-22f, RotationAxis3D.Y, NormalizedPoint3D.Left) }
    val wordListRightWingRot = remember { Rotation3D(-22f, RotationAxis3D.Y, NormalizedPoint3D.Left) }
    val studyRightWingRot = remember { Rotation3D(-22f, RotationAxis3D.Y, NormalizedPoint3D.Left) }

    val isImmersiveFour = state.screen == AppScreen.OBJECT_VISION ||
        state.screen == AppScreen.VOICE_CANNON ||
        state.screen == AppScreen.VOICE_DEFENSE ||
        state.screen == AppScreen.MEMORY_PALACE

    if (state.screen == AppScreen.HOME ||
        state.screen == AppScreen.OPEN_BOOK ||
        state.screen == AppScreen.WORD_LIST ||
        state.screen == AppScreen.QUIZ ||
        isImmersiveFour
    ) {
        val isSecondaryScreen = state.screen != AppScreen.HOME && state.screen != AppScreen.OPEN_BOOK
        val showBackInRail = isSecondaryScreen || activeHomeTab == HomeMainTab.STATS
        val railSelectedIdx = if (showBackInRail) {
            0
        } else {
            when (activeHomeTab) {
                HomeMainTab.HOME -> 0
                HomeMainTab.ENVIRONMENT -> 1
                HomeMainTab.SETTINGS -> 2
                HomeMainTab.STATS -> 0
            }
        }
        Augment(
            anchor = NormalizedPoint3D(0f, 0.5f, 0f),
            alignment = AugmentContentAlignment.CenterRight,
            offset = DpOffset3D(x = (-24).dp, y = 0.dp, z = 16.dp),
            cornerRadius = 42.dp,
            enableMaterialBackground = false,
            focusable = true,
        ) {
            PicoTheme {
                HomeLeftFloatingNavRail(
                    selectedTabIndex = railSelectedIdx,
                    showBackInsteadOfHome = showBackInRail,
                    onSelectHome = {
                        if (state.screen == AppScreen.WORD_LIST && state.wordListGroupPickerActive) {
                            store.setWordListGroupPickerActive(false)
                        } else if (state.screen == AppScreen.MEMORY_PALACE && state.palaceViewMode != PalaceViewMode.HUB) {
                            store.setPalaceViewMode(PalaceViewMode.HUB)
                        } else if (isImmersiveFour) {
                            onSelectHomeTab(HomeMainTab.HOME)
                            store.returnFromImmersive()
                        } else {
                            onSelectHomeTab(HomeMainTab.HOME)
                            if (isSecondaryScreen) store.navigateTo(AppScreen.HOME)
                        }
                    },
                    onSelectEnvironment = {
                        onSelectHomeTab(HomeMainTab.ENVIRONMENT)
                        if (isSecondaryScreen) store.navigateTo(AppScreen.HOME)
                    },
                    onSelectSettings = {
                        onSelectHomeTab(HomeMainTab.SETTINGS)
                        if (isSecondaryScreen) store.navigateTo(AppScreen.HOME)
                    },
                )
            }
        }
    }

    // Top floating PICO capsule filter ornament for Learned History (`全部 / 未掌握 / 已掌握`)
    if (state.screen == AppScreen.WORD_LIST &&
        state.activeWordListSection == WordListSection.LEARNED_HISTORY &&
        !state.wordListGroupPickerActive
    ) {
        Augment(
            anchor = NormalizedPoint3D(0.5f, 0f, 0f),
            alignment = AugmentContentAlignment.BottomCenter,
            offset = DpOffset3D(x = 0.dp, y = (-18).dp, z = 16.dp),
            cornerRadius = 42.dp,
            enableMaterialBackground = false,
            focusable = true,
        ) {
            PicoTheme {
                LearnedHistoryTopCapsuleBar(
                    state = state,
                    onSelectSubTab = { idx -> store.selectWordListSubTab(idx) },
                )
            }
        }
    }

    // Study-only left nav rail & popovers
    if (state.screen == AppScreen.SHADOWING_STUDY) {
        Augment(
            anchor = NormalizedPoint3D(0f, 0.5f, 0f),
            alignment = AugmentContentAlignment.CenterRight,
            offset = DpOffset3D(x = (-24).dp, y = 0.dp, z = 16.dp),
            cornerRadius = 42.dp,
            enableMaterialBackground = false,
            focusable = true,
        ) {
            PicoTheme {
                StudyLeftFloatingNavRail(
                    environmentPickerOpen = environmentPickerOpen,
                    textStylePickerOpen = textStylePickerOpen,
                    onBackHome = {
                        onCloseEnvironmentPicker()
                        onCloseTextStylePicker()
                        store.navigateTo(AppScreen.HOME)
                    },
                    onToggleEnvironmentPicker = onToggleEnvironmentPicker,
                    onToggleTextStylePicker = onToggleTextStylePicker,
                )
            }
        }

        val classicCheck = state.classicCheckState
        when {
            !environmentPickerOpen && classicCheck != null -> {
                ForwardStudyModalAugment {
                    ClassicCheckOverlayCard(
                        checkState = classicCheck,
                        onSelectOption = store::answerClassicCheck,
                        onRevealAnswer = store::revealClassicCheckAnswer,
                        onSpeakWord = {
                            store.audioEngine.speakWordQuick(classicCheck.question.wordEntry)
                        },
                        onContinue = store::dismissClassicCheckAndAdvance,
                    )
                }
            }
            environmentPickerOpen -> {
                LowerStudySettingsAugment {
                    EnvironmentPickerOverlay(
                        activeEnvironment = state.settings.shadowingEnvironment,
                        onSelectEnvironment = { env ->
                            store.selectStudyEnvironment(env)
                            onCloseEnvironmentPicker()
                        },
                        onClose = onCloseEnvironmentPicker,
                    )
                }
            }
            !environmentPickerOpen && textStylePickerOpen -> {
                LowerStudySettingsAugment {
                    Text3DStyleOverlay(
                        activeFontStyle = state.settings.shadowingFontStyle,
                        activeTextMode = state.settings.shadowingTextMode,
                        activeTextColor = state.settings.shadowingTextColor,
                        onSelectFontStyle = { fontStyle ->
                            store.updateSettings(shadowingFontStyle = fontStyle)
                        },
                        onSelectTextMode = { textMode ->
                            store.updateSettings(shadowingTextMode = textMode)
                        },
                        onSelectTextColor = { textColor ->
                            store.updateSettings(shadowingTextColor = textColor)
                        },
                        onClose = onCloseTextStylePicker,
                    )
                }
            }
            !environmentPickerOpen && readingSettingsOpen -> {
                LowerStudySettingsAugment {
                    ReadingSettingsPopover(
                        state = state,
                        onToggleChineseReading = { enabled ->
                            store.updateSettings(enableChineseReading = enabled)
                        },
                        onSelectWordRepeat = { count ->
                            store.updateSettings(wordRepeatCount = count)
                        },
                        onToggleExampleReading = { enabled ->
                            store.updateSettings(enableExampleReading = enabled)
                        },
                        onSelectExampleRepeat = { count ->
                            store.updateSettings(exampleRepeatCount = count)
                        },
                        onToggleSlowPlayback = { store.toggleSlowPlayback() },
                        onCycleAutoAdvance = { store.cycleAutoAdvanceMode() },
                        onClose = onCloseReadingSettings,
                    )
                }
            }
        }
    }

    // Single persistent right wing Augment shared across Home and all secondary screens
    // so switching between Home and secondary pages never destroys/recreates the right panel.
    val showRightWing = when (state.screen) {
        AppScreen.WELCOME_FIRST, AppScreen.WELCOME_BACK, AppScreen.BOOK_SELECT -> false
        AppScreen.SHADOWING_STUDY -> state.studyShowLeftList && !environmentPickerOpen
        else -> true
    }
    if (showRightWing) {
        val activeRightRot = when (state.screen) {
            AppScreen.SHADOWING_STUDY -> studyRightWingRot
            AppScreen.WORD_LIST -> if (state.previewedWordListGroup != null || state.inspectedListWordId != null) {
                wordListRightWingRot
            } else {
                rightWingRot
            }
            else -> rightWingRot
        }
        TransparentRightSubwindow(
            rotation3D = activeRightRot,
            focusable = true,
        ) {
            PicoTheme {
                when (state.screen) {
                    AppScreen.SHADOWING_STUDY -> {
                        StudyRightListPanel(
                            state = state,
                            fillContainer = false,
                            onSelectIndex = { idx -> store.jumpToShadowingIndex(idx) },
                        )
                    }
                    AppScreen.WORD_LIST -> {
                        val previewGroup = state.previewedWordListGroup
                        if (previewGroup != null) {
                            WordListGroupPreviewWing(
                                state = state,
                                preview = previewGroup,
                                fillContainer = false,
                                onSpeakWord = { entry -> store.audioEngine.speakWordQuick(entry) },
                                onStartStudy = { ids, label -> store.startOrderedGroupStudy(ids, label) },
                                onClose = { store.clearWordListGroupPreview() },
                            )
                        } else if (state.inspectedListWordId != null) {
                            ActiveWordListRightDetailWing(
                                state = state,
                                store = store,
                                stageScope = stageScope,
                                fillContainer = false,
                            )
                        } else {
                            ActiveHomeRightPanel(
                                state = state,
                                store = store,
                                openWindowSafe = openWindowSafe,
                                fillContainer = false,
                            )
                        }
                    }
                    AppScreen.VOICE_CANNON, AppScreen.OBJECT_VISION, AppScreen.MEMORY_PALACE -> {
                        if (state.activeWordDetail != null) {
                            ActiveWordDetailContent(
                                state = state,
                                controllers = controllers,
                                store = store,
                                stageScope = stageScope,
                                fillContainer = false,
                            )
                        } else {
                            ActiveHomeRightPanel(
                                state = state,
                                store = store,
                                openWindowSafe = openWindowSafe,
                                fillContainer = false,
                            )
                        }
                    }
                    else -> {
                        ActiveHomeRightPanel(
                            state = state,
                            store = store,
                            openWindowSafe = openWindowSafe,
                            fillContainer = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransparentRightSubwindow(
    rotation3D: Rotation3D,
    focusable: Boolean = true,
    content: @Composable () -> Unit,
) {
    Augment(
        anchor = NormalizedPoint3D.TopRightFront,
        alignment = AugmentContentAlignment.TopLeft,
        offset = DpOffset3D(x = 20.dp, y = 0.dp, z = 0.dp),
        rotation3D = rotation3D,
        cornerRadius = 32.dp,
        enableMaterialBackground = false,
        focusable = focusable,
    ) {
        Box(modifier = Modifier.size(width = 360.dp, height = 660.dp)) {
            content()
        }
    }
}

@Composable
private fun ActiveHomeCenterPanel(
    state: EchoLociUiState,
    store: EchoLociStore,
    openWindowSafe: (String) -> Unit,
    onOpenStats: () -> Unit = { openWindowSafe(EchoWindows.STATS) },
    onBookDragStart: () -> Unit = {},
    onBookDrag: (Float, Float) -> Unit = { _, _ -> },
    onBookDragEnd: () -> Unit = {},
    fillContainer: Boolean,
) {
    val stats = rememberHomeBookStats(state)
    val companionOpen by store.companionWindowOpen.collectAsState()
    HomeCenterMainPanel(
        state = state,
        stats = stats,
        fillContainer = fillContainer,
        onOpenBookSelect = { store.navigateTo(AppScreen.BOOK_SELECT) },
        onQuickSwitchBook = store::quickSwitchBook,
        onCheckIn = { store.performDailyCheckIn() },
        onStartStudy = { store.startStudyFromHome(dueOnly = false) },
        onStartDueReview = { store.startStudyFromHome(dueOnly = true) },
        onOpenTodayStudy = {
            store.openWordListSection(WordListSection.TODAY_STUDY)
        },
        onOpenMyVocab = {
            if (state.settings.preferredMyVocabMode == MyVocabMode.MEMORY_PALACE) {
                store.navigateTo(AppScreen.MEMORY_PALACE)
            } else {
                store.openWordListSection(WordListSection.MY_VOCAB)
            }
        },
        onOpenStats = onOpenStats,
        isCompanionOpen = companionOpen,
        onToggleCompanion = {
            if (companionOpen) {
                store.requestCloseCompanionWindow()
            } else {
                openWindowSafe(EchoWindows.COMPANION_MENTOR)
            }
        },
        onBookDragStart = onBookDragStart,
        onBookDrag = onBookDrag,
        onBookDragEnd = onBookDragEnd,
    )
}

@Composable
private fun ActiveHomeRightPanel(
    state: EchoLociUiState,
    store: EchoLociStore,
    openWindowSafe: (String) -> Unit,
    fillContainer: Boolean,
) {
    val stats = rememberHomeBookStats(state)
    HomeRightFeaturesPanel(
        state = state,
        stats = stats,
        fillContainer = fillContainer,
        onOpenActiveWordList = {
            store.openWordListSection(WordListSection.ACTIVE_BOOK)
        },
        onOpenMyVocab = {
            store.openWordListSection(WordListSection.MY_VOCAB)
        },
        onOpenMemoryPalace = {
            store.navigateTo(AppScreen.MEMORY_PALACE)
        },
        onOpenQuiz = { store.navigateTo(AppScreen.QUIZ) },
        onOpenLearnedHistory = {
            store.openWordListSection(WordListSection.LEARNED_HISTORY)
        },
        onOpenVision = { store.navigateTo(AppScreen.OBJECT_VISION) },
        onOpenVoiceCannon = { store.navigateTo(AppScreen.VOICE_CANNON) },
        onOpenVoiceDefense = { store.navigateTo(AppScreen.VOICE_DEFENSE) },
    )
}

@Composable
private fun ActiveWordListMainPanel(
    state: EchoLociUiState,
    store: EchoLociStore,
    openWindowSafe: (String) -> Unit,
    fillContainer: Boolean,
) {
    WordListMainPanel(
        state = state,
        fillContainer = fillContainer,
        onBackHome = { store.navigateTo(AppScreen.HOME) },
        onSelectSubTab = { idx -> store.selectWordListSubTab(idx) },
        onInspectWord = { wordId -> store.inspectWordListItem(wordId) },
        onSpeakWord = { wordId ->
            state.allWordsById[wordId]?.let { store.audioEngine.speakWordQuick(it) }
        },
        onToggleVocab = { wordId -> store.toggleVocabStatus(wordId) },
        onToggleMastered = { wordId -> store.toggleMasteredStatus(wordId, "wordlist") },
        onBatchMarkMastered = { ids -> store.batchMarkMastered(ids) },
        onTogglePrioritizeVocab = {
            store.updateSettings(prioritizeMyVocab = !state.settings.prioritizeMyVocab)
        },
        onOpenMemoryPalace = {
            store.setPreferredMyVocabMode(MyVocabMode.MEMORY_PALACE)
            store.navigateTo(AppScreen.MEMORY_PALACE)
        },
        onToggleGroupPicker = store::setWordListGroupPickerActive,
        onPreviewStudyGroup = store::previewWordListGroup,
        onStartGroupStudy = { ids, label ->
            store.startOrderedGroupStudy(ids, label)
        },
    )
}

@Composable
private fun ActiveWordListRightDetailWing(
    state: EchoLociUiState,
    store: EchoLociStore,
    stageScope: CoroutineScope,
    fillContainer: Boolean,
) {
    WordListRightDetailWing(
        state = state,
        fillContainer = fillContainer,
        onClose = { store.inspectWordListItem(null) },
        onSpeakNormal = { wordId ->
            state.allWordsById[wordId]?.let { store.audioEngine.speakWordQuick(it) }
        },
        onSpeakSlow = { word ->
            stageScope.launch {
                store.audioEngine.stopSpeech()
                store.audioEngine.speakForeignAndWait(word, speed = 0.72f)
            }
        },
        onSpeakExample = { word ->
            val ex = word.exampleForeign
            if (ex.isNotBlank()) {
                stageScope.launch {
                    store.audioEngine.stopSpeech()
                    store.audioEngine.speakTextAndWait(ex, Locale.US, state.settings.playbackSpeed)
                }
            }
        },
        onToggleVocab = { wordId -> store.toggleVocabStatus(wordId) },
        onToggleMastered = { wordId -> store.toggleMasteredStatus(wordId, "wordlist_detail") },
        onPinInPalace = { wordId -> store.requestToggleFavoriteOrPin(wordId) },
        onStudyFromWord = { word ->
            val ids = computeActiveWordListEntries(state).map { it.id }
            store.startOrderedGroupStudy(
                wordIds = if (word.id in ids) ids else listOf(word.id),
                sourceLabel = state.activeWordListSection.title,
                startWordId = word.id,
            )
        },
    )
}

@Composable
private fun ActiveShadowingLowerCards(
    state: EchoLociUiState,
    currentWord: WordEntry,
    readingSettingsOpen: Boolean,
    textStylePickerOpen: Boolean = false,
    renderReadingSettingsInline: Boolean = true,
    renderTextStyleOverlayInline: Boolean = true,
    onCloseReadingSettings: () -> Unit,
    onCloseTextStylePicker: () -> Unit = {},
    store: EchoLociStore,
) {
    when {
        textStylePickerOpen && renderTextStyleOverlayInline -> {
            Text3DStyleOverlay(
                activeFontStyle = state.settings.shadowingFontStyle,
                activeTextMode = state.settings.shadowingTextMode,
                activeTextColor = state.settings.shadowingTextColor,
                onSelectFontStyle = { fontStyle ->
                    store.updateSettings(shadowingFontStyle = fontStyle)
                },
                onSelectTextMode = { textMode ->
                    store.updateSettings(shadowingTextMode = textMode)
                },
                onSelectTextColor = { textColor ->
                    store.updateSettings(shadowingTextColor = textColor)
                },
                onClose = onCloseTextStylePicker,
            )
        }
        readingSettingsOpen && renderReadingSettingsInline -> {
            ReadingSettingsPopover(
                state = state,
                onToggleChineseReading = { enabled ->
                    store.updateSettings(enableChineseReading = enabled)
                },
                onSelectWordRepeat = { count ->
                    store.updateSettings(wordRepeatCount = count)
                },
                onToggleExampleReading = { enabled ->
                    store.updateSettings(enableExampleReading = enabled)
                },
                onSelectExampleRepeat = { count ->
                    store.updateSettings(exampleRepeatCount = count)
                },
                onToggleSlowPlayback = { store.toggleSlowPlayback() },
                onCycleAutoAdvance = { store.cycleAutoAdvanceMode() },
                onClose = onCloseReadingSettings,
            )
        }
        else -> {
            ShadowingStudyLowerCards(
                entry = currentWord,
                shadowingPhase = state.shadowingPhase,
                brainwashRemaining = state.brainwashLoopRemaining,
                chalkboardNoBackplate = state.settings.shadowingEnvironment.isImmersiveVirtual,
                onSpeakWordOnce = { store.speakCurrentWordOnceAndStay() },
                onSpeakExampleOnce = { store.speakCurrentExampleOnceAndStay() },
            )
        }
    }
}

@Composable
private fun ActiveMemoryPalaceControl(
    state: EchoLociUiState,
    controllers: StageControllersHolder,
    store: EchoLociStore,
    fillContainer: Boolean,
    showExitButton: Boolean,
) {
    MemoryPalaceOverlay(
        state = state,
        fillContainer = fillContainer,
        showExitButton = showExitButton,
        onSelectPalaceRoom = { room -> store.selectPalaceRoom(room) },
        onEnterPalaceRoom = store::enterPalaceRoom,
        onSetPalaceViewMode = store::setPalaceViewMode,
        onSpawnUnassignedWord = store::spawnUnassignedWordIntoActiveRoom,
        onSelectWord = { word ->
            store.selectBookRowWord(word.id, speak = false)
            controllers.palaceController?.focusAndSpeakPinnedWord(
                wordId = word.id,
                includeMeaning = false,
            )
        },
        onOpenWordDetail = { wordId ->
            store.openPalaceWordDetail(wordId)
        },
        onPinNewWord = { word ->
            store.requestToggleFavoriteOrPin(word.id)
        },
        onGraduateAnchor = { wordId ->
            controllers.palaceController?.triggerRememberedGraduationRitual(wordId)
        },
        onReviewAnchor = { wordId, remembered ->
            val ent = controllers.palaceController?.getAnchorEntity(wordId)
            store.setSpatialSpeechAnchor(ent)
            store.reviewPalaceWord(wordId, remembered)
        },
        onRemoveAnchor = { wordId ->
            store.removePalaceAnchor(wordId)
        },
        onSwitchToVocabList = {
            store.setPreferredMyVocabMode(MyVocabMode.LIST)
            store.openWordListSection(WordListSection.MY_VOCAB)
        },
        onRecenterConsole = {
            controllers.palaceController?.recenterConsole()
        },
        onExitHome = {
            val palace = controllers.palaceController
            if (palace != null) {
                palace.beginExitRitual {
                    store.returnFromImmersive()
                }
            } else {
                store.returnFromImmersive()
            }
        },
    )
}

@Composable
private fun ActiveObjectVisionControl(
    state: EchoLociUiState,
    controllers: StageControllersHolder,
    store: EchoLociStore,
    fillContainer: Boolean,
    showExitButton: Boolean,
) {
    ObjectVisionOverlay(
        state = state,
        fillContainer = fillContainer,
        showExitButton = showExitButton,
        onStartVision = { store.startObjectVisionSession() },
        onToggleLiveCamera = {
            store.setVisionUseLiveCamera(!state.visionUseLiveCamera)
        },
        onSelectCocoObject = { cocoLabel ->
            store.selectDetectedCocoObject(cocoLabel, speakAloud = true)
            controllers.visionController?.triggerSimulatedDetection(cocoLabel)
        },
        onSpeakObject = { mapping, _ ->
            store.audioEngine.speakObjectWordQuick(
                mapping.enWord,
                Language.EN,
            )
        },
        onOpenWordDetail = { mapping ->
            store.openObjectVisionWordDetail(mapping)
        },
        onMarkRemembered = { mapping ->
            val activeLang = state.currentBookMeta?.language ?: state.settings.selectedLanguage
            val activeBookId = state.settings.selectedBookId
            val synthetic = buildSyntheticCocoWord(
                mapping = mapping,
                language = activeLang,
                bookId = activeBookId,
            )
            controllers.sceneController?.triggerMindAbsorb(synthetic)
            if (state.settings.enableSpatialChimes) {
                store.audioEngine.playMindAbsorbChord()
            }
            store.audioEngine.speakObjectWordQuick(
                text = synthetic.word,
                language = activeLang,
                reading = synthetic.reading,
            )
        },
        onExitHome = { store.returnFromImmersive() },
    )
}

@Composable
private fun ActiveVoiceCannonControl(
    state: EchoLociUiState,
    store: EchoLociStore,
    fillContainer: Boolean,
    showExitButton: Boolean,
) {
    VoiceCannonBottomOverlay(
        state = state,
        liveTelemetryFlow = store.voiceCannonTelemetry,
        fillContainer = fillContainer,
        showExitButton = showExitButton,
        onEnterMagicPlay = { kind, mode -> store.enterMagicPlay(kind, mode) },
        onExitPlayToHub = { store.exitMagicPlayToHub() },
        onSelectLaunchMode = { mode ->
            store.updateSettings(voiceCannonLaunchMode = mode)
        },
        onCycleTextStyle = {
            store.updateSettings(
                shadowingFontStyle = state.settings.shadowingFontStyle.next(),
            )
        },
        onCycleDisplayMode = {
            store.updateSettings(
                shadowingTextMode = state.settings.shadowingTextMode.next(),
            )
        },
        onFireQuickSample = { scale ->
            store.requestVoiceCannonSampleFire(scale)
        },
        onSpawnBalloons = {
            store.requestVoiceCannonSpawnBalloons()
        },
        onSpawnToys = {
            store.requestVoiceCannonSpawnToys()
        },
        onToggleBuoyancy = {
            store.toggleVoiceCannonBuoyancy()
        },
        onToggleSpatialMesh = {
            store.toggleVoiceCannonSpatialMesh()
        },
        onRestartAgent = {
            store.requestVoiceAgentRestart()
        },
        onRecenterAgent = {
            store.requestVoiceAgentRecenter()
        },
        onTogglePauseAgent = {
            store.requestVoiceAgentTogglePause()
        },
        onClearAll = {
            store.requestVoiceCannonClear()
        },
        onExitHome = { store.returnFromImmersive() },
    )
}

@Composable
private fun ActiveBottomDockContent(
    state: EchoLociUiState,
    controllers: StageControllersHolder,
    store: EchoLociStore,
    readingSettingsOpen: Boolean = false,
    onToggleReadingSettings: () -> Unit = {},
) {
    if (state.pendingPinWordId != null) {
        StickyNotePinningOverlay(
            state = state,
            onSelectPinRoom = { room -> store.selectPendingPinRoom(room) },
            onSnapPreset = { slotIdx ->
                controllers.palaceController?.snapPinPreviewToPreset(slotIdx)
            },
            onConfirmAtPreview = {
                controllers.palaceController?.confirmPendingPin(directInSpace = false)
            },
            onConfirmDirectInSpace = {
                controllers.palaceController?.confirmPendingPin(directInSpace = true)
            },
            onCancel = { store.cancelPinWordInSpace() },
        )
    } else {
        when (state.screen) {
            AppScreen.SHADOWING_STUDY -> {
                val currentWord = state.currentShadowingWord
                val currentCard = currentWord?.let { state.cardsById[it.id] }
                ShadowingBottomDock(
                    state = state,
                    currentCard = currentCard,
                    readingSettingsOpen = readingSettingsOpen,
                    onTogglePause = { store.toggleShadowPause() },
                    onToggleReadingSettings = onToggleReadingSettings,
                    onToggleBrainwash = { store.triggerSingleWordBrainwash() },
                    onToggleVocab = {
                        currentWord?.let { word ->
                            store.toggleVocabStatus(word.id)
                        }
                    },
                    onToggleRightList = { store.toggleStudyLeftList() },
                )
            }
            AppScreen.MEMORY_PALACE -> {
                ActiveMemoryPalaceControl(
                    state = state,
                    controllers = controllers,
                    store = store,
                    fillContainer = false,
                    showExitButton = true,
                )
            }
            AppScreen.OBJECT_VISION -> {
                ActiveObjectVisionControl(
                    state = state,
                    controllers = controllers,
                    store = store,
                    fillContainer = false,
                    showExitButton = true,
                )
            }
            AppScreen.VOICE_CANNON -> {
                ActiveVoiceCannonControl(
                    state = state,
                    store = store,
                    fillContainer = false,
                    showExitButton = true,
                )
            }
            AppScreen.VOICE_DEFENSE -> {
                VoiceDefenseBottomOverlay(
                    state = state,
                    onStartOrRestart = { store.requestVoiceDefenseStart() },
                    onChangeDifficulty = { store.requestVoiceDefenseReturnReady() },
                    onRequestHint = { store.requestVoiceDefenseHint() },
                    onRecenterArena = { store.requestVoiceDefenseRecenter() },
                    onExitHome = { store.returnFromImmersive() },
                )
            }
            else -> Spacer(modifier = Modifier.size(1.dp))
        }
    }
}

@Composable
private fun ActiveWordDetailContent(
    state: EchoLociUiState,
    controllers: StageControllersHolder,
    store: EchoLociStore,
    stageScope: CoroutineScope,
    fillContainer: Boolean,
) {
    val detail = state.activeWordDetail ?: return
    val entry = detail.entry
    val isObj = detail.source == WordDetailSource.OBJECT_VISION ||
        store.isObjectVisionWord(entry.id)
    val bookTitle = state.books.firstOrNull { it.bookId == entry.bookId }?.title
        ?: state.currentBookMeta?.title
        ?: entry.bookId
    val card = if (isObj) null else state.cardsById[entry.id]
    val isKeyWord = !isObj && (card?.isKeyWord == true)
    val inPalace = !isObj && (
        (card?.inMemoryPalace == true) ||
            state.currentBookMemoryAnchors.any { it.wordId == entry.id }
        )
    val isMastered = card?.state == CardState.MASTERED

    WordDetailPanelContent(
        entry = entry,
        bookTitle = bookTitle,
        card = card,
        source = detail.source,
        roomLabel = detail.roomLabel,
        anchorLabel = detail.anchorLabel,
        isStaying = state.isStayingOnWord,
        isKeyWord = isKeyWord,
        inPalace = inPalace,
        fillContainer = fillContainer,
        closeLabel = "✕ 关闭",
        onSpeakWord = {
            when (detail.source) {
                WordDetailSource.MEMORY_PALACE -> {
                    controllers.palaceController?.focusAndSpeakPinnedWord(
                        wordId = entry.id,
                        includeMeaning = true,
                    )
                }
                WordDetailSource.OBJECT_VISION -> {
                    store.audioEngine.speakObjectWordQuick(
                        text = entry.word,
                        language = entry.language,
                        reading = entry.reading,
                    )
                }
                WordDetailSource.VOICE_CANNON -> {
                    store.audioEngine.speakWordQuick(entry, includeMeaning = true)
                }
            }
        },
        onSpeakExample = {
            val ex = entry.exampleForeign
            if (ex.isNotBlank()) {
                stageScope.launch {
                    store.audioEngine.stopSpeech()
                    store.audioEngine.speakTextAndWait(ex, Locale.US, state.settings.playbackSpeed)
                }
            }
        },
        onClose = { store.dismissWordDetail() },
    ) {
        val activeAnchor = state.currentBookMemoryAnchors.firstOrNull { it.wordId == entry.id }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (detail.source == WordDetailSource.MEMORY_PALACE && inPalace && activeAnchor != null) {
                val activeStyle = activeAnchor.noteStyle
                val activeColor = activeAnchor.noteColor
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0x1218212F))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "🎨 样式",
                            color = EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        PalaceNoteStyle.entries.forEach { style ->
                            val selected = style == activeStyle
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) EchoColors.SkyBlueAccent else Color(0x20FFFFFF))
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) EchoColors.SkyBlueAccent else EchoColors.GlassDivider,
                                        shape = RoundedCornerShape(50),
                                    )
                                    .clickable {
                                        store.updatePalaceAnchorAppearance(entry.id, noteStyle = style)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = style.label,
                                    color = if (selected) Color.White else EchoColors.InkPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "🌈 配色",
                            color = EchoColors.InkSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        PalaceNoteColor.entries.forEach { colorTheme ->
                            val selected = colorTheme == activeColor
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(colorTheme.swatchHex))
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) EchoColors.InkPrimary else Color(0x55FFFFFF),
                                        shape = CircleShape,
                                    )
                                    .clickable {
                                        store.updatePalaceAnchorAppearance(entry.id, noteColor = colorTheme)
                                    },
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = activeColor.label,
                            color = EchoColors.InkSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (detail.source) {
                    WordDetailSource.MEMORY_PALACE -> {
                        if (inPalace) {
                            EchoSecondaryPill(
                                text = "🤔 还没记牢",
                                accentColor = EchoColors.IceDecay,
                                onClick = {
                                    val ent = controllers.palaceController?.getAnchorEntity(entry.id)
                                    store.setSpatialSpeechAnchor(ent)
                                    store.reviewPalaceWord(entry.id, false)
                                },
                            )
                            EchoSecondaryPill(
                                text = "🗑️ 取消收藏",
                                onClick = {
                                    store.removePalaceAnchor(entry.id)
                                    store.dismissWordDetail()
                                },
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            EchoAccentButton(
                                text = "✨ 已记住 · 毕业收起",
                                accentColor = EchoColors.MintSuccess,
                                compact = true,
                                onClick = {
                                    controllers.palaceController?.triggerRememberedGraduationRitual(entry.id)
                                },
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                            EchoAccentButton(
                                text = "📌 贴为空间便签",
                                accentColor = EchoColors.GoldAccent,
                                compact = true,
                                onClick = { store.requestToggleFavoriteOrPin(entry.id) },
                            )
                        }
                    }
                    WordDetailSource.OBJECT_VISION -> {
                        Text(
                            text = "识物学词仅供识记朗读，不入收藏",
                            color = EchoColors.InkMuted,
                            fontSize = 12.sp,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        EchoAccentButton(
                            text = "✓ 我记住了",
                            accentColor = EchoColors.MintSuccess,
                            compact = true,
                            onClick = {
                                controllers.sceneController?.triggerMindAbsorb(entry)
                                if (state.settings.enableSpatialChimes) {
                                    store.audioEngine.playMindAbsorbChord()
                                }
                                store.audioEngine.speakObjectWordQuick(
                                    text = entry.word,
                                    language = entry.language,
                                    reading = entry.reading,
                                )
                            },
                        )
                    }
                    WordDetailSource.VOICE_CANNON -> {
                        EchoSecondaryPill(
                            text = if (inPalace || isKeyWord) "★ 已收藏" else "⭐ 加入收藏",
                            active = inPalace || isKeyWord,
                            accentColor = EchoColors.GoldAccent,
                            onClick = { store.requestToggleFavoriteOrPin(entry.id) },
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        EchoAccentButton(
                            text = if (isMastered) "✓ 巩固掌握" else "✓ 我记住了",
                            accentColor = EchoColors.MintSuccess,
                            compact = true,
                            onClick = {
                                store.markRemembered(entry.id, "voice_cannon")
                                store.dismissWordDetail()
                            },
                        )
                    }
                }
            }
        }
    }
}

private class StageControllersHolder {
    var envController: SpatialEnvironmentController? = null
    var sceneController: SpatialSceneController? = null
    var palaceController: MemoryPalaceController? = null
    var visionController: ObjectVisionController? = null
    var voiceCannonController: VoiceCannonController? = null
    var voiceDefenseController: VoiceDefenseController? = null
    var sharedAsrEngine: SherpaOnnxAsrEngine? = null
    var attachmentsRef: SpatialViewAttachments? = null
    var initialized by mutableStateOf(false)

    fun dispose(stopSharedAsr: Boolean = false) {
        envController?.dispose()
        sceneController?.dispose()
        palaceController?.dispose()
        visionController?.dispose()
        voiceCannonController?.dispose()
        voiceDefenseController?.dispose()
        if (stopSharedAsr) {
            sharedAsrEngine?.stopListening()
        }
        envController = null
        sceneController = null
        palaceController = null
        visionController = null
        voiceCannonController = null
        voiceDefenseController = null
        sharedAsrEngine = null
        attachmentsRef = null
        initialized = false
    }
}

private fun offsetPos(base: Vector3, offset: Vector3): Vector3 =
    Vector3(base.x + offset.x, base.y + offset.y, base.z + offset.z)

private fun sweepOrphanedControllerRoots(
    content: SpatialViewContent,
    attachments: SpatialViewAttachments,
) {
    val panelIds = ALL_PANEL_IDS.mapNotNull { id ->
        runCatching { attachments.entity(id)?.id }.getOrNull()
    }.toSet()

    val existing = content.entities.toList()
    for (entity in existing) {
        val name = runCatching { entity.getName() }.getOrNull().orEmpty()
        if (entity.id !in panelIds && name.startsWith("echoloci_")) {
            detachPanelDescendants(entity, panelIds)
            runCatching { content.removeEntity(entity) }
            runCatching { if (entity.valid) entity.destroy(true) }
        }
    }
}

private fun detachPanelDescendants(entity: Entity, panelIds: Set<Long>) {
    val children = runCatching {
        if (entity.valid) entity.getChildren().toList() else emptyList()
    }.getOrDefault(emptyList())
    for (child in children) {
        if (child.id in panelIds) {
            runCatching { child.removeFromParent() }
        } else {
            detachPanelDescendants(child, panelIds)
        }
    }
}

private fun attachPanelEntity(
    content: SpatialViewContent,
    attachments: SpatialViewAttachments,
    panelId: String,
    initialPosition: Vector3,
    initialRotation: EulerAngles? = null,
) {
    val entity = attachments.entity(panelId) ?: return
    entity.ensureTransform().apply {
        setPosition(initialPosition)
        if (initialRotation != null) {
            setEulerAngles(initialRotation)
        }
    }
    entity.enabled = false
    content.addEntity(entity)
}

private fun syncStageState(
    state: EchoLociUiState,
    isFullImmersionStage: Boolean,
    environmentPickerOpen: Boolean,
    textStylePickerOpen: Boolean = false,
    readingSettingsOpen: Boolean = false,
    duelExitConfirmOpen: Boolean = false,
    coordinateOffset: Vector3,
    controllers: StageControllersHolder,
    attachments: SpatialViewAttachments,
    store: EchoLociStore,
    lastConsumedAbsorbId: Long,
    onConsumeAbsorbId: (Long) -> Unit,
) {
    com.echoloci.spatial.scene.MagicWordPlaque3D.preferredFontStyle = state.settings.shadowingFontStyle
    val voiceDefenseInActivePlay = state.screen == AppScreen.VOICE_DEFENSE &&
        (state.voiceDefenseInPlay ||
            state.voiceDefenseHud.phase != com.echoloci.spatial.model.VoiceDefensePhase.READY ||
            state.voiceDefenseHud.isCountingDown)
    val voiceCannonInActivePlay = state.screen == AppScreen.VOICE_CANNON && state.voiceCannonInPlay
    val memoryPalaceInActivePlay = state.screen == AppScreen.MEMORY_PALACE &&
        state.palaceViewMode != com.echoloci.spatial.model.PalaceViewMode.HUB
    val objectVisionInActivePlay = state.screen == AppScreen.OBJECT_VISION && state.objectVisionInPlay
    val shadowingInVirtualRoom = state.screen == AppScreen.SHADOWING_STUDY &&
        state.settings.shadowingEnvironment.isImmersiveVirtual
    val stageOwnsForegroundUi = voiceDefenseInActivePlay ||
        voiceCannonInActivePlay ||
        memoryPalaceInActivePlay ||
        objectVisionInActivePlay ||
        shadowingInVirtualRoom
    val foregroundActive = if (isFullImmersionStage) stageOwnsForegroundUi else !stageOwnsForegroundUi

    controllers.envController?.setTheme(
        theme = if (isFullImmersionStage && state.requiresFullImmersionStage()) {
            resolveVirtualRoomTheme(state)
        } else {
            VirtualRoomTheme.NONE
        },
        selectedMentorId = state.settings.selectedCompanionId,
        latestMasteredEventId = state.latestMindAbsorbEvent?.id ?: 0L,
        masteredWordText = state.latestMindAbsorbEvent?.wordEntry?.word.orEmpty(),
        studySessionCompletedSeq = state.studySessionCompletedSeq,
    )
    val classroomAnchor = controllers.envController?.getClassroomAnchor() ?: Vector3(0f, 0f, 0f)
    val classroomYawDeg = controllers.envController?.getClassroomYawDeg() ?: 0f
    controllers.sceneController?.setClassroomPose(classroomAnchor.x, classroomAnchor.y, classroomAnchor.z, classroomYawDeg)
    if (foregroundActive) {
        controllers.sceneController?.renderState(state)
    } else if (isFullImmersionStage) {
        controllers.sceneController?.setStageLayerVisible(false)
    }
    val palaceModeActive = isFullImmersionStage && memoryPalaceInActivePlay
    controllers.palaceController?.setActive(
        showPalaceNotes = palaceModeActive,
        state = state,
        interactivePalace = palaceModeActive,
    )
    controllers.visionController?.setActive(
        active = isFullImmersionStage && objectVisionInActivePlay,
        state = state,
    )
    val cannonActive = isFullImmersionStage && voiceCannonInActivePlay
    val defenseActive = isFullImmersionStage && voiceDefenseInActivePlay
    if (!cannonActive) {
        controllers.voiceCannonController?.setActive(false, state)
    }
    if (!defenseActive) {
        controllers.voiceDefenseController?.setActive(false, state)
    }
    if (cannonActive) {
        controllers.voiceCannonController?.setActive(true, state)
    }
    if (defenseActive) {
        controllers.voiceDefenseController?.setActive(true, state)
    }

    val absorbEvent = state.latestMindAbsorbEvent
    if (foregroundActive && absorbEvent != null && absorbEvent.id != lastConsumedAbsorbId) {
        onConsumeAbsorbId(absorbEvent.id)
        if (absorbEvent.originHint != "study_orb") {
            controllers.sceneController?.triggerMindAbsorb(absorbEvent.wordEntry)
        }
        store.consumeMindAbsorbEvent(absorbEvent.id)
    }

    if (!isFullImmersionStage) {
        return
    }

    val defenseReadyInImmersive = voiceDefenseInActivePlay &&
        state.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.READY &&
        !state.voiceDefenseHud.isCountingDown
    val centerDefault = when (state.screen) {
        AppScreen.WELCOME_FIRST -> POS_CENTER_WELCOME
        AppScreen.VOICE_DEFENSE -> POS_VOICE_DEFENSE_READY
        else -> POS_CENTER_DEFAULT
    }
    val centerVisible = foregroundActive && (
        state.screen in CENTER_SCREENS ||
            defenseReadyInImmersive ||
            (state.screen == AppScreen.SHADOWING_STUDY && (
                environmentPickerOpen ||
                    textStylePickerOpen ||
                    readingSettingsOpen ||
                    state.classicCheckState != null
                ))
        )
    val selectVisible = foregroundActive && state.screen == AppScreen.BOOK_SELECT
    val homePanelsVisible = foregroundActive &&
        (state.screen == AppScreen.HOME || state.screen == AppScreen.OPEN_BOOK) &&
        state.pendingPinWordId == null
    val leftNavVisible = foregroundActive &&
        (state.screen == AppScreen.HOME ||
            state.screen == AppScreen.OPEN_BOOK ||
            state.screen == AppScreen.WORD_LIST ||
            state.screen == AppScreen.QUIZ ||
            state.screen == AppScreen.SHADOWING_STUDY) &&
        state.pendingPinWordId == null
    val studyRightListVisible = foregroundActive &&
        state.screen == AppScreen.SHADOWING_STUDY &&
        state.studyShowLeftList &&
        state.pendingPinWordId == null &&
        !environmentPickerOpen
    val masteredHintVisible = foregroundActive &&
        state.screen == AppScreen.SHADOWING_STUDY &&
        state.pendingPinWordId == null &&
        state.classicCheckState == null &&
        state.currentShadowingWord != null &&
        !environmentPickerOpen
    val wordListMainVisible = foregroundActive &&
        (state.screen == AppScreen.WORD_LIST || state.screen == AppScreen.QUIZ) &&
        state.pendingPinWordId == null
    val wordListDetailVisible = foregroundActive &&
        state.screen == AppScreen.WORD_LIST &&
        state.pendingPinWordId == null &&
        (state.inspectedListWordId != null || state.previewedWordListGroup != null)
    val captionVisible = foregroundActive &&
        state.screen == AppScreen.SHADOWING_STUDY &&
        state.currentShadowingWord != null &&
        state.pendingPinWordId == null &&
        state.classicCheckState == null
    val voiceDefenseEnded = voiceDefenseInActivePlay &&
        state.voiceDefenseHud.phase == com.echoloci.spatial.model.VoiceDefensePhase.GAME_OVER
    val voiceCannonEnded = voiceCannonInActivePlay && state.voiceAgentHud.gameOver
    val voiceCannonPaused = voiceCannonInActivePlay && state.voiceAgentHud.paused && !state.voiceAgentHud.gameOver
    val voiceCannonPlaying = voiceCannonInActivePlay &&
        !voiceCannonEnded &&
        !voiceCannonPaused &&
        !state.voiceAgentHud.isCountingDown
    val voiceDefenseExitConfirm = voiceDefenseInActivePlay && !voiceDefenseEnded && duelExitConfirmOpen
    val bottomDockVisible = foregroundActive &&
        (state.screen == AppScreen.SHADOWING_STUDY ||
            voiceDefenseEnded ||
            voiceDefenseExitConfirm ||
            voiceCannonEnded ||
            voiceCannonPaused ||
            voiceCannonPlaying ||
            state.pendingPinWordId != null) &&
        (!environmentPickerOpen || state.screen == AppScreen.SHADOWING_STUDY)
    val visionHudVisible = foregroundActive &&
        objectVisionInActivePlay &&
        !environmentPickerOpen
    // Object Vision & Memory Palace full details use the freely draggable Planar WindowContainer;
    // Memory Palace double-tapped card uses PANEL_WORD_DETAIL as the compact spatial action bar beneath the card.
    val palaceActionBarVisible = foregroundActive &&
        state.screen == AppScreen.MEMORY_PALACE &&
        state.palaceActionBarWordId != null &&
        state.pendingPinWordId == null
    val detailVisible = foregroundActive &&
        state.activeWordDetail != null &&
        state.pendingPinWordId == null
    val detailBasePos = POS_WORD_DETAIL_SIDE

    val centerPos = offsetPos(centerDefault, coordinateOffset)
    val centerRot = EulerAngles(0f, 0f, 0f)
    val inClassroomStudy = isFullImmersionStage && shadowingInVirtualRoom
    val envCtrl = controllers.envController
    val boardRot = EulerAngles(0f, classroomYawDeg, 0f)
    fun boardPos(lx: Float, ly: Float, lz: Float): Vector3 =
        envCtrl?.classroomLocalToWorld(lx, ly, lz) ?: Vector3(lx, ly, lz)

    val classroomCenterPopup = inClassroomStudy &&
        state.classicCheckState == null &&
        (environmentPickerOpen || textStylePickerOpen || readingSettingsOpen)
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_CENTER,
        visible = centerVisible,
        position = when {
            classroomCenterPopup -> boardPos(0f, 1.38f, -0.82f)
            inClassroomStudy -> boardPos(0f, 1.97f, -2.94f)
            else -> centerPos
        },
        eulerAngles = when {
            classroomCenterPopup -> EulerAngles(-20f, classroomYawDeg, 0f)
            inClassroomStudy -> boardRot
            else -> centerRot
        },
        scale = when {
            classroomCenterPopup -> 0.78f
            inClassroomStudy -> 1.65f
            else -> 1f
        },
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_BOOK_SELECT_TOP,
        visible = selectVisible,
        position = offsetPos(POS_BOOK_SELECT_TOP, coordinateOffset),
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_BOOK_SELECT_BOTTOM,
        visible = selectVisible,
        position = offsetPos(POS_BOOK_SELECT_BOTTOM, coordinateOffset),
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_HOME_LEFT,
        visible = leftNavVisible,
        position = if (inClassroomStudy) {
            boardPos(0f, 1.04f, -2.80f)
        } else {
            offsetPos(POS_HOME_LEFT, coordinateOffset)
        },
        eulerAngles = if (inClassroomStudy) boardRot else ROT_HOME_LEFT,
        scale = if (inClassroomStudy) 2.35f else 1f,
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_HOME_CENTER,
        visible = homePanelsVisible,
        position = offsetPos(POS_HOME_CENTER, coordinateOffset),
        eulerAngles = ROT_HOME_CENTER,
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_HOME_RIGHT,
        visible = homePanelsVisible,
        position = offsetPos(POS_HOME_RIGHT, coordinateOffset),
        eulerAngles = ROT_HOME_RIGHT,
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_STUDY_RIGHT,
        visible = studyRightListVisible,
        position = if (inClassroomStudy) {
            boardPos(0.46f, 1.38f, -0.78f)
        } else {
            offsetPos(POS_STUDY_RIGHT, coordinateOffset)
        },
        eulerAngles = if (inClassroomStudy) {
            EulerAngles(-22f, classroomYawDeg - 18f, 0f)
        } else {
            ROT_STUDY_RIGHT
        },
        scale = if (inClassroomStudy) 0.72f else 1f,
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_MASTERED_HINT,
        visible = masteredHintVisible,
        position = if (inClassroomStudy) {
            boardPos(0.08f, 3.14f, -2.90f)
        } else {
            offsetPos(POS_MASTERED_HINT, coordinateOffset)
        },
        eulerAngles = if (inClassroomStudy) boardRot else EulerAngles(0f, 0f, 0f),
        scale = if (inClassroomStudy) 2.65f else 1f,
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_WORDLIST_MAIN,
        visible = wordListMainVisible,
        position = offsetPos(POS_WORDLIST_MAIN, coordinateOffset),
        eulerAngles = ROT_HOME_CENTER,
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_WORDLIST_DETAIL,
        visible = wordListDetailVisible,
        position = offsetPos(POS_WORDLIST_DETAIL, coordinateOffset),
        eulerAngles = ROT_STUDY_RIGHT,
    )
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_CAPTION_PILL,
        visible = captionVisible,
        position = if (inClassroomStudy) boardPos(0f, 1.66f, -2.92f) else offsetPos(POS_CAPTION_PILL, coordinateOffset),
        eulerAngles = if (inClassroomStudy) boardRot else EulerAngles(0f, 0f, 0f),
        scale = if (inClassroomStudy) 2.95f else 1f,
    )
    val (rawGameDockPos, rawGameDockRot) = when {
        state.screen == AppScreen.VOICE_DEFENSE -> controllers.voiceDefenseController?.getSpatialHudPose()
            ?: (offsetPos(POS_VOICE_DEFENSE_HUD, coordinateOffset) to ROT_VOICE_DEFENSE_HUD)
        state.screen == AppScreen.VOICE_CANNON -> controllers.voiceCannonController?.getSpatialHudPose()
            ?: (offsetPos(POS_VOICE_DEFENSE_HUD, coordinateOffset) to ROT_VOICE_DEFENSE_HUD)
        else -> offsetPos(POS_BOTTOM_DOCK, coordinateOffset) to EulerAngles(0f, 0f, 0f)
    }
    val agentCardDockPose: Pair<Vector3, EulerAngles>? = if (voiceCannonPlaying) {
        controllers.voiceCannonController?.getAgentPlayingCardDockPose()
            ?: (Vector3(0f, 1.12f, -0.78f) to EulerAngles(-28f, 0f, 0f))
    } else {
        null
    }
    val (bottomDockPos, bottomDockRot) = when {
        inClassroomStudy -> boardPos(0f, 1.18f, -0.62f) to EulerAngles(-32f, classroomYawDeg, 0f)
        agentCardDockPose != null -> agentCardDockPose
        voiceDefenseEnded || voiceDefenseExitConfirm || voiceCannonEnded || voiceCannonPaused -> com.echoloci.spatial.scene.SpatialGameDockPose.computeCenterSettlementPoseFromDock(
            dockPos = rawGameDockPos,
            dockYawDeg = rawGameDockRot.yaw,
        )
        state.screen == AppScreen.MEMORY_PALACE -> controllers.palaceController?.getSpatialHudPose()
            ?: (offsetPos(POS_VOICE_DEFENSE_HUD, coordinateOffset) to ROT_VOICE_DEFENSE_HUD)
        else -> offsetPos(POS_BOTTOM_DOCK, coordinateOffset) to EulerAngles(0f, 0f, 0f)
    }
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_BOTTOM_DOCK,
        visible = bottomDockVisible,
        position = bottomDockPos,
        eulerAngles = bottomDockRot,
        scale = when {
            inClassroomStudy -> 0.80f
            agentCardDockPose != null -> 0.78f
            else -> 1f
        },
    )
    // Object Vision HUD is now hosted in native freely-draggable Planar window (EchoWindows.OBJECT_VISION_CONSOLE)
    attachments.entity(PANEL_VISION_HUD)?.enabled = false
    val gameTopHudVisible = foregroundActive &&
        (voiceDefenseInActivePlay && !defenseReadyInImmersive && !voiceDefenseEnded) &&
        !environmentPickerOpen
    val (topHudPos, topHudRot, topHudScale) = if (gameTopHudVisible) {
        when (state.screen) {
            // World-fixed giant left-flank Pico HP arena HUD anchored relative to the duel stage
            AppScreen.VOICE_DEFENSE -> {
                val (p, r) = controllers.voiceDefenseController?.getArenaSideHudPose()
                    ?: (Vector3(-0.96f, 1.40f, -1.52f) to EulerAngles(0f, 26f, 0f))
                Triple(p, r, 1.28f)
            }
            // Outer-left wrist tactical HUD tracked at 60fps in VoiceCannonController
            AppScreen.VOICE_CANNON -> {
                controllers.voiceCannonController?.getAgentWristHudPose()
                    ?: Triple(Vector3(-0.36f, 1.30f, -0.72f), EulerAngles(0f, 20f, 0f), 0.60f)
            }
            else -> Triple(Vector3(0f, 1.79f, -1.05f), EulerAngles(8f, 0f, 0f), 1.0f)
        }
    } else {
        Triple(Vector3(0f, 1.79f, -1.05f), EulerAngles(8f, 0f, 0f), 1.0f)
    }
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_GAME_TOP_HUD,
        visible = gameTopHudVisible,
        position = topHudPos,
        eulerAngles = topHudRot,
        scale = topHudScale,
    )
    val duelRightHudVisible = foregroundActive &&
        voiceDefenseInActivePlay &&
        !defenseReadyInImmersive &&
        !voiceDefenseEnded &&
        !environmentPickerOpen
    val (duelRightPos, duelRightRot) = if (duelRightHudVisible) {
        controllers.voiceDefenseController?.getArenaRightHudPose()
            ?: (Vector3(0.96f, 1.40f, -1.52f) to EulerAngles(0f, -26f, 0f))
    } else {
        Vector3(0.96f, 1.40f, -1.52f) to EulerAngles(0f, -26f, 0f)
    }
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_DUEL_RIGHT_HUD,
        visible = duelRightHudVisible,
        position = duelRightPos,
        eulerAngles = duelRightRot,
        scale = 1.28f,
    )
    val detailEntity = attachments.entity(PANEL_WORD_DETAIL)
    val detailWasVisible = detailEntity?.enabled == true
    if (state.screen == AppScreen.MEMORY_PALACE) {
        val actionWordId = state.palaceActionBarWordId
        val actionPose = if (palaceActionBarVisible) {
            controllers.palaceController?.getPalaceActionBarPose(actionWordId!!)
        } else {
            null
        }
        syncPanelVisibility(
            attachments = attachments,
            id = PANEL_PALACE_ACTION_BAR,
            visible = palaceActionBarVisible && actionPose != null,
            position = actionPose?.first,
            eulerAngles = actionPose?.second,
        )
        val detailWordId = state.activeWordDetail?.entry?.id
        val detailPose = if (detailVisible && detailWordId != null) {
            controllers.palaceController?.getPalaceWordDetailPose(detailWordId)
                ?: (offsetPos(detailBasePos, coordinateOffset) to EulerAngles(0f, 0f, 0f))
        } else {
            null
        }
        syncPanelVisibility(
            attachments = attachments,
            id = PANEL_WORD_DETAIL,
            visible = detailVisible && detailPose != null,
            position = detailPose?.first,
            eulerAngles = detailPose?.second,
        )
        syncPanelVisibility(
            attachments = attachments,
            id = PANEL_PALACE_BOOK,
            visible = false,
        )
    } else {
        syncPanelVisibility(
            attachments = attachments,
            id = PANEL_PALACE_ACTION_BAR,
            visible = false,
        )
        syncPanelVisibility(
            attachments = attachments,
            id = PANEL_PALACE_BOOK,
            visible = false,
        )
        if (state.screen == AppScreen.OBJECT_VISION) {
            if (detailVisible) {
                val (detailPos, detailRot, detailScale) = controllers.visionController?.getSpatialWordDetailPose(
                    cocoLabel = state.activeDetectedCocoLabel,
                ) ?: Triple(offsetPos(detailBasePos, coordinateOffset), EulerAngles(0f, 0f, 0f), 1.0f)
                syncPanelVisibility(
                    attachments = attachments,
                    id = PANEL_WORD_DETAIL,
                    visible = true,
                    position = detailPos,
                    eulerAngles = detailRot,
                    scale = detailScale,
                )
            } else {
                syncPanelVisibility(
                    attachments = attachments,
                    id = PANEL_WORD_DETAIL,
                    visible = false,
                )
            }
        } else {
            syncPanelVisibility(
                attachments = attachments,
                id = PANEL_WORD_DETAIL,
                visible = detailVisible,
                position = offsetPos(detailBasePos, coordinateOffset),
                eulerAngles = EulerAngles(0f, 0f, 0f),
            )
        }
    }
    val (toastPos, toastRot) = when (state.screen) {
        AppScreen.VOICE_DEFENSE -> controllers.voiceDefenseController?.getSpatialToastPose()
            ?: (offsetPos(POS_TOAST, coordinateOffset) to EulerAngles(0f, 0f, 0f))
        AppScreen.VOICE_CANNON -> controllers.voiceCannonController?.getSpatialToastPose()
            ?: (offsetPos(POS_TOAST, coordinateOffset) to EulerAngles(0f, 0f, 0f))
        AppScreen.MEMORY_PALACE -> controllers.palaceController?.getSpatialToastPose()
            ?: (offsetPos(POS_TOAST, coordinateOffset) to EulerAngles(0f, 0f, 0f))
        else -> offsetPos(POS_TOAST, coordinateOffset) to EulerAngles(0f, 0f, 0f)
    }
    syncPanelVisibility(
        attachments = attachments,
        id = PANEL_TOAST,
        visible = foregroundActive && state.toastMessage != null,
        position = toastPos,
        eulerAngles = toastRot,
    )
}

private fun syncPanelVisibility(
    attachments: SpatialViewAttachments,
    id: String,
    visible: Boolean,
    position: Vector3? = null,
    eulerAngles: EulerAngles? = null,
    scale: Float = 1f,
) {
    val entity = attachments.entity(id) ?: return
    if (entity.enabled != visible) {
        entity.enabled = visible
    }
    if (position != null || eulerAngles != null || scale != 1f) {
        val transform = entity.ensureTransform()
        if (position != null) {
            val cur = transform.position
            if (cur.x != position.x || cur.y != position.y || cur.z != position.z) {
                transform.setPosition(position)
            }
        }
        if (eulerAngles != null) {
            transform.setEulerAngles(eulerAngles)
        }
        transform.setScaleVector(Vector3(scale, scale, scale))
    }
}

private fun Entity.ensureTransform(): TransformComponent {
    return components.get<TransformComponent>()
        ?: TransformComponent().also { components.set(it) }
}

@Composable
private fun StageLoadingPill() {
    EchoGlassPanel(
        modifier = Modifier.width(340.dp),
        cornerRadius = 999.dp,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "正在唤醒魔法英语…",
                color = EchoColors.InkSecondary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun EchoToastPill(message: String) {
    EchoGlassPanel(
        cornerRadius = 999.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoVectorIcon(
                icon = EchoIcon.MasteredCheck,
                tint = EchoColors.PineTealAccent,
                size = 16.dp,
                filled = true,
            )
            Text(
                text = message,
                color = EchoColors.InkPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun SpatialPermissionsEffect(context: Context) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(context, lifecycleOwner) {
        val activity = context.findActivity() ?: return@LaunchedEffect
        delay(900L)
        val initialMissing = missingSpatialPermissions(context)
        if (initialMissing.isNotEmpty()) {
            runCatching {
                ActivityCompat.requestPermissions(activity, initialMissing.toTypedArray(), 1001)
            }
        }
        // Keep re-prompting for any missing required runtime permission whenever foregrounded until all are granted
        while (missingSpatialPermissions(context).isNotEmpty()) {
            delay(2200L)
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                continue
            }
            val stillMissing = missingSpatialPermissions(context)
            if (stillMissing.isNotEmpty()) {
                runCatching {
                    ActivityCompat.requestPermissions(
                        activity,
                        stillMissing.toTypedArray(),
                        1003,
                    )
                }
            }
        }
    }
}

private fun missingSpatialPermissions(context: Context): List<String> {
    val required = listOf(
        PERMISSION_SPATIAL_DATA,
        PERMISSION_HAND_TRACKING,
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
    )
    return required.filter { permission ->
        ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
    }
}

private fun resolveVirtualRoomTheme(state: EchoLociUiState): VirtualRoomTheme {
    if (state.screen != AppScreen.SHADOWING_STUDY) return VirtualRoomTheme.NONE
    return when (state.settings.shadowingEnvironment) {
        StudyEnvironment.ANIME_CLASSROOM -> VirtualRoomTheme.ANIME_CLASSROOM
        StudyEnvironment.MR_PASSTHROUGH -> VirtualRoomTheme.NONE
    }
}

private fun mapPalaceRoomToTheme(@Suppress("UNUSED_PARAMETER") room: PalaceRoom): VirtualRoomTheme =
    VirtualRoomTheme.NONE

private object SpaceHoverReflector {
    private var initialized = false
    private var getSpacePointerInfoMethod: Method? = null
    private var infoClass: Class<*>? = null
    private var entityUuidField: Field? = null
    private var findEntityByUuidMethod: Method? = null

    fun resolveHoveredEntity(context: Context, event: PointerEvent): Entity? {
        val motionEvent = event.motionEvent ?: return null
        ensureInit()
        val method = getSpacePointerInfoMethod ?: return null
        val cls = infoClass ?: return null
        val field = entityUuidField ?: return null
        val findMethod = findEntityByUuidMethod ?: return null

        val actionIdx = motionEvent.actionIndex.coerceIn(0, (motionEvent.pointerCount - 1).coerceAtLeast(0))
        return runCatching {
            val infoObj = cls.getDeclaredConstructor().newInstance()
            method.invoke(null, motionEvent, actionIdx, infoObj)
            val uuid = field.getLong(infoObj)
            if (uuid != 0L && uuid != -1L) findMethod.invoke(null, context, uuid) as? Entity else null
        }.getOrNull()
    }

    private fun ensureInit() {
        if (initialized) return
        initialized = true
        runCatching {
            val evtUtils = Class.forName("android.view.SpaceEventUtils")
            val ptrInfoCls = Class.forName("android.view.SpacePointerInfo")
            val method = evtUtils.getMethod(
                "getSpacePointerInfo",
                android.view.MotionEvent::class.java,
                Int::class.javaPrimitiveType,
                ptrInfoCls,
            )
            val field = ptrInfoCls.getField("entityUUID")
            val ctxExtCls = Class.forName("com.pico.spatial.core.container.ContextExtKt")
            val findMethod = ctxExtCls.getMethod(
                "findEntityByUuid",
                Context::class.java,
                Long::class.javaPrimitiveType,
            )
            infoClass = ptrInfoCls
            getSpacePointerInfoMethod = method
            entityUuidField = field
            findEntityByUuidMethod = findMethod
        }
    }
}

private fun resolveHoveredEntitySafely(context: Context, event: PointerEvent): Entity? =
    SpaceHoverReflector.resolveHoveredEntity(context, event)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun buildSyntheticCocoWord(
    mapping: CocoObjectMapping,
    language: Language,
    bookId: String,
): WordEntry {
    return WordEntry(
        id = "coco_${bookId}_${mapping.cocoLabel.replace(' ', '_')}",
        bookId = bookId,
        language = language,
        unit = 1,
        orderInUnit = mapping.classId + 1,
        word = mapping.enWord,
        reading = mapping.enIpa,
        romajiOrSyllables = mapping.cocoLabel,
        pitchPattern = emptyList(),
        pitchType = "",
        pos = "n.",
        meaningZh = mapping.meaningZh,
        exampleForeign = mapping.exampleEn,
        exampleZh = mapping.meaningZh,
        etymology = "",
        memoryCue = "眼前实景物体「${mapping.meaningZh}」",
        confusables = mapping.enExtensions,
        initialKeyWord = false,
    )
}
