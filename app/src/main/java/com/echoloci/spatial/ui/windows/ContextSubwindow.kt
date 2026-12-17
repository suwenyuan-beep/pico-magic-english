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
import com.echoloci.fsrs.CardState
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.WordDetailSource
import com.echoloci.spatial.model.WordEntry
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
 * Floating 2D spatial subwindow reusing [WordDetailPanelContent] to show deep context, pitch or
 * syllables, dual-language examples, etymology, spatial memory cues, and instant study actions.
 */
@Composable
fun ContextSubwindow() {
    val context = LocalContext.current
    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val state by store.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(store) {
        store.setContextWindowOpen(true)
        onDispose { store.setContextWindowOpen(false) }
    }

    val closeSelf = {
        store.setContextWindowOpen(false)
        closeContextWindow(navigator)
    }

    val detail = state.activeWordDetail
    val entry: WordEntry? = detail?.entry
        ?: state.currentShadowingWord
        ?: state.selectedBookRowWordId?.let { state.allWordsById[it] }
        ?: state.currentBookWords.firstOrNull()

    if (entry == null) {
        EchoPlanarContainerSurface {
            ContextEmptyView(onClose = closeSelf)
        }
        return
    }

    val isObjectWord = store.isObjectVisionWord(entry.id) ||
        detail?.source == WordDetailSource.OBJECT_VISION
    val bookTitle = state.books.firstOrNull { it.bookId == entry.bookId }?.title
        ?: state.currentBookMeta?.title
        ?: entry.bookId
    val card = if (isObjectWord) null else state.cardsById[entry.id]
    val isKeyWord = !isObjectWord && (card?.isKeyWord == true)
    val inPalace = !isObjectWord && (
        (card?.inMemoryPalace == true) ||
            state.currentBookMemoryAnchors.any { it.wordId == entry.id }
        )
    val isMastered = card?.state == CardState.MASTERED

    WordDetailPanelContent(
        entry = entry,
        bookTitle = bookTitle,
        card = card,
        source = detail?.source,
        roomLabel = detail?.roomLabel,
        anchorLabel = detail?.anchorLabel,
        isStaying = state.isStayingOnWord,
        isKeyWord = isKeyWord,
        inPalace = inPalace,
        fillContainer = true,
        onSpeakWord = {
            if (isObjectWord) {
                store.audioEngine.speakObjectWordQuick(entry.word, entry.language, entry.reading)
            } else {
                store.audioEngine.speakWordQuick(entry)
            }
        },
        onSpeakExample = {
            val text = entry.exampleForeign
            if (text.isNotBlank()) {
                coroutineScope.launch {
                    store.audioEngine.stopSpeech()
                    store.audioEngine.speakTextAndWait(
                        text = text,
                        locale = Locale.US,
                        speed = state.settings.playbackSpeed,
                    )
                }
            }
        },
        onClose = closeSelf,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!isObjectWord) {
                EchoSecondaryPill(
                    text = if (isKeyWord || inPalace) "★ 已藏便签" else "⭐ 收藏固定",
                    active = isKeyWord || inPalace,
                    accentColor = EchoColors.GoldAccent,
                    onClick = { store.requestToggleFavoriteOrPin(entry.id) },
                )
            } else {
                Text(
                    text = "识物学词词汇仅供识别朗读，不可加入收藏",
                    color = EchoColors.InkMuted,
                    fontSize = 12.sp,
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            EchoAccentButton(
                text = if (isMastered) "✓ 巩固掌握" else "✓ 我记住了",
                accentColor = EchoColors.MintSuccess,
                onClick = {
                    if (isObjectWord) {
                        store.audioEngine.speakObjectWordQuick(entry.word, entry.language, entry.reading)
                    } else {
                        store.markRemembered(entry.id, "context_window")
                    }
                },
            )
        }
    }
}

@Composable
private fun ContextEmptyView(onClose: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "暂未选中学习词汇",
                color = EchoColors.InkPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "在跟读、弹幕、记忆宫殿或词典中点击任意单词，即可查看音调、词源与空间记忆线索。",
                color = EchoColors.InkSecondary,
                fontSize = 14.sp,
            )
            EchoSecondaryPill(text = "✕ 关闭", onClick = onClose)
        }
    }
}

private fun closeContextWindow(navigator: SpatialNavigator) {
    runCatching { navigator.closeWindowContainer(EchoWindows.CONTEXT, "single") }
    runCatching { navigator.closeWindowContainer(EchoWindows.CONTEXT) }
    runCatching { navigator.closeWindowContainer() }
}
