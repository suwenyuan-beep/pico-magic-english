package com.echoloci.spatial.ui.windows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.model.WordDetailSource
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.echoloci.spatial.ui.theme.EchoAccentButton
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoPlanarContainerSurface
import com.echoloci.spatial.ui.theme.EchoSecondaryPill
import com.echoloci.spatial.ui.theme.WordDetailPanelContent
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Freely draggable native PICO Planar 2D window showing the word detail card when the user taps
 * a recognized 3D word or chip in Object Vision (`AppScreen.OBJECT_VISION`).
 */
@Composable
fun ObjectVisionWordDetailSubwindow() {
    val context = LocalContext.current
    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val state by store.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(store) {
        onDispose {
            val src = store.state.value.activeWordDetail?.source
            if (src == WordDetailSource.OBJECT_VISION || src == WordDetailSource.MEMORY_PALACE) {
                store.dismissWordDetail()
            }
        }
    }

    val closeSelf = {
        store.dismissWordDetail()
        closeObjectVisionWordDetailWindow(navigator)
    }

    val detail = state.activeWordDetail
    val entry = detail?.entry

    if (entry == null) {
        EchoPlanarContainerSurface {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "点击空间中的识别单词即可查看释义",
                        color = EchoColors.InkSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    EchoSecondaryPill(text = "✕ 关闭", onClick = closeSelf)
                }
            }
        }
        return
    }

    val bookTitle = state.books.firstOrNull { it.bookId == entry.bookId }?.title
        ?: state.currentBookMeta?.title
        ?: "见物识词"

    val activeSource = detail.source
    val cardState = state.cardsById[entry.id]
    EchoPlanarContainerSurface {
        WordDetailPanelContent(
            entry = entry,
            bookTitle = bookTitle,
            card = cardState,
            source = activeSource,
            roomLabel = detail.roomLabel,
            anchorLabel = detail.anchorLabel,
            isStaying = false,
            isKeyWord = cardState?.isKeyWord == true,
            inPalace = state.currentBookMemoryAnchors.any { it.wordId == entry.id },
            fillContainer = true,
            closeLabel = "✕ 关闭",
            onSpeakWord = {
                if (activeSource == WordDetailSource.OBJECT_VISION) {
                    store.audioEngine.speakObjectWordQuick(
                        text = entry.word,
                        language = entry.language,
                        reading = entry.reading,
                    )
                } else {
                    store.audioEngine.speakWordQuick(entry, includeMeaning = false)
                }
            },
            onSpeakExample = {
                val ex = entry.exampleForeign
                if (ex.isNotBlank()) {
                    coroutineScope.launch {
                        store.audioEngine.stopSpeech()
                        store.audioEngine.speakTextAndWait(ex, Locale.US, state.settings.playbackSpeed)
                    }
                }
            },
            onClose = closeSelf,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "可拖动底部横条自由移动 · 见物识词仅供识记朗读",
                    color = EchoColors.InkMuted,
                    fontSize = 12.sp,
                )
                Spacer(modifier = Modifier.weight(1f))
                EchoAccentButton(
                    text = "✓ 我记住了",
                    accentColor = EchoColors.MintSuccess,
                    compact = true,
                    onClick = {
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
        }
    }
}

private fun closeObjectVisionWordDetailWindow(navigator: SpatialNavigator) {
    runCatching { navigator.closeWindowContainer(EchoWindows.OBJECT_VISION_WORD_DETAIL, "single") }
    runCatching { navigator.closeWindowContainer(EchoWindows.OBJECT_VISION_WORD_DETAIL) }
    runCatching { navigator.closeWindowContainer() }
}
