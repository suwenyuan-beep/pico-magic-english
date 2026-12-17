package com.echoloci.spatial.ui.windows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.echoloci.spatial.ui.stage.PalaceGrimoirePageOverlay
import com.echoloci.spatial.ui.stage.WordListRightDetailWing
import com.echoloci.spatial.ui.theme.EchoPlanarContainerSurface
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Lightweight action bridge connecting the native Planar [PalaceGrimoireSubwindow]
 * to the active [com.echoloci.spatial.scene.MemoryPalaceController] inside the immersive stage.
 */
object PalaceGrimoireBridge {
    var isWindowVisible by mutableStateOf(false)

    @Volatile
    var onSummonWord: ((String) -> Unit)? = null

    @Volatile
    var onRetractWord: ((String, Boolean) -> Unit)? = null

    @Volatile
    var onPageFlip: ((Boolean) -> Unit)? = null

    @Volatile
    var onRecenterConsole: (() -> Unit)? = null

    @Volatile
    var onExitPalace: (() -> Unit)? = null

    fun clear() {
        isWindowVisible = false
        onSummonWord = null
        onRetractWord = null
        onPageFlip = null
        onRecenterConsole = null
        onExitPalace = null
    }
}

/**
 * Native PICO `Form.Planar` window hosting the Memory Palace 「星光词盘」 console.
 * Clicking a word row inside the console opens the word detail panel inline on the right side
 * of this same Planar window (never spawning a separate floating panel in room space).
 */
@Composable
fun PalaceGrimoireSubwindow() {
    val context = LocalContext.current
    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val state by store.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    var inspectedWord by remember(state.settings.selectedBookId) { mutableStateOf<WordEntry?>(null) }

    DisposableEffect(lifecycleOwner) {
        PalaceGrimoireBridge.isWindowVisible = true
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> PalaceGrimoireBridge.isWindowVisible = true
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> PalaceGrimoireBridge.isWindowVisible = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            PalaceGrimoireBridge.isWindowVisible = false
        }
    }

    Row(
        modifier = Modifier
            .wrapContentWidth()
            .fillMaxHeight(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EchoPlanarContainerSurface(
            modifier = Modifier
                .width(820.dp)
                .fillMaxHeight(),
        ) {
            PalaceGrimoirePageOverlay(
                state = state,
                inspectedWordId = inspectedWord?.id,
                onSummonWord = { wid ->
                    PalaceGrimoireBridge.onSummonWord?.invoke(wid)
                },
                onRetractWord = { wid ->
                    PalaceGrimoireBridge.onRetractWord?.invoke(wid, false)
                },
                onMarkMasteredAndRetract = { wid ->
                    // Undoable mastered toggle in Grimoire (stays visible on current page so user can undo)
                    store.toggleMasteredStatus(wid, "palace_grimoire")
                },
                onInspectWord = { word ->
                    inspectedWord = if (inspectedWord?.id == word.id) null else word
                    store.audioEngine.speakObjectWordQuick(
                        text = word.word,
                        language = word.language,
                        reading = word.reading,
                    )
                },
                onSpeakWord = { word ->
                    store.audioEngine.speakObjectWordQuick(
                        text = word.word,
                        language = word.language,
                        reading = word.reading,
                    )
                },
                onToggleVocab = { wid ->
                    store.toggleVocabStatus(wid)
                },
                onPageFlip = { forward ->
                    PalaceGrimoireBridge.onPageFlip?.invoke(forward)
                },
                onRecenterConsole = {
                    PalaceGrimoireBridge.onRecenterConsole?.invoke()
                },
                onExitPalace = {
                    inspectedWord = null
                    closePalaceGrimoireWindow(navigator)
                    val exitHandler = PalaceGrimoireBridge.onExitPalace
                    if (exitHandler != null) {
                        exitHandler.invoke()
                    } else {
                        store.returnFromImmersive()
                    }
                },
            )
        }

        val activeWord = inspectedWord
        if (activeWord != null) {
            Box(
                modifier = Modifier
                    .width(340.dp)
                    .fillMaxHeight(),
            ) {
                WordListRightDetailWing(
                    state = state,
                    overrideEntry = activeWord,
                    showFooterActions = false,
                    fillContainer = true,
                    onClose = { inspectedWord = null },
                    onSpeakNormal = {
                        store.audioEngine.speakWordQuick(activeWord)
                    },
                    onSpeakSlow = { w ->
                        coroutineScope.launch {
                            store.audioEngine.stopSpeech()
                            store.audioEngine.speakForeignAndWait(w, speed = 0.72f)
                        }
                    },
                    onSpeakExample = { w ->
                        val ex = w.exampleForeign
                        if (ex.isNotBlank()) {
                            coroutineScope.launch {
                                store.audioEngine.stopSpeech()
                                store.audioEngine.speakTextAndWait(ex, Locale.US, state.settings.playbackSpeed)
                            }
                        }
                    },
                    onToggleVocab = {},
                    onToggleMastered = {},
                    onPinInPalace = {},
                    onStudyFromWord = {},
                )
            }
        }
    }
}

internal fun closePalaceGrimoireWindow(navigator: SpatialNavigator) {
    runCatching { navigator.closeWindowContainer(EchoWindows.PALACE_GRIMOIRE, "single") }
    runCatching { navigator.closeWindowContainer(EchoWindows.PALACE_GRIMOIRE) }
}
