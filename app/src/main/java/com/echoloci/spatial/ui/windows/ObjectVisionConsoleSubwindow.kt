package com.echoloci.spatial.ui.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.echoloci.spatial.model.CocoObjectMapping
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.scene.MagicWordPlaque3D
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.echoloci.spatial.ui.stage.WordListRightDetailWing
import com.echoloci.spatial.ui.theme.EchoColors
import com.echoloci.spatial.ui.theme.EchoIcon
import com.echoloci.spatial.ui.theme.EchoPlanarContainerSurface
import com.echoloci.spatial.ui.theme.EchoVectorIcon
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Lightweight visibility bridge for the Object Vision Planar console window so 3D card taps
 * and empty-air double-pinch gestures know when to restore/reopen the closed or minimized panel.
 */
object ObjectVisionConsoleBridge {
    var isWindowVisible by mutableStateOf(false)
}

/**
 * Native PICO `Form.Planar` freely-draggable console for Object Vision (「识物词盘」).
 * Shows only real-time detected objects for clean vocabulary learning + quick Return Home.
 * Clicking a word expands a compact right-side detail wing without compressing the console.
 */
@Composable
fun ObjectVisionConsoleSubwindow() {
    val context = LocalContext.current
    val store = remember(context) { EchoLociAppRuntime.getOrCreate(context) }
    val state by store.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(lifecycleOwner) {
        ObjectVisionConsoleBridge.isWindowVisible = true
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> ObjectVisionConsoleBridge.isWindowVisible = true
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> ObjectVisionConsoleBridge.isWindowVisible = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ObjectVisionConsoleBridge.isWindowVisible = false
        }
    }

    val detectedMappings = remember(state.visionDetectedLabels, state.cocoObjects) {
        if (state.visionDetectedLabels.isEmpty()) {
            emptyList()
        } else {
            val byLabel = state.cocoObjects.associateBy { it.cocoLabel.lowercase(Locale.US) }
            state.visionDetectedLabels.mapNotNull { raw ->
                byLabel[raw.lowercase(Locale.US)]
            }.distinctBy { it.cocoLabel.lowercase(Locale.US) }
        }
    }

    var inspectedLabel by remember { mutableStateOf<String?>(null) }
    val inspectedMapping = remember(inspectedLabel, detectedMappings, state.cocoObjects) {
        val lbl = inspectedLabel ?: return@remember null
        detectedMappings.firstOrNull { it.cocoLabel.equals(lbl, ignoreCase = true) }
            ?: state.cocoObjects.firstOrNull { it.cocoLabel.equals(lbl, ignoreCase = true) }
    }
    val inspectedEntry = remember(inspectedMapping) {
        inspectedMapping?.toVisionWordEntry()
    }

    Row(
        modifier = Modifier
            .wrapContentWidth()
            .fillMaxHeight(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EchoPlanarContainerSurface(
            modifier = Modifier
                .width(680.dp)
                .fillMaxHeight(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header: Title + live scanning badge | Return Home
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "✦ 识物词盘",
                            color = EchoColors.InkPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        val badgeColor = if (detectedMappings.isNotEmpty()) Color(0xFF38BDF8) else EchoColors.GoldAccent
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .border(0.9.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(50))
                                .padding(horizontal = 11.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (detectedMappings.isNotEmpty()) {
                                    "● 实时扫描中 · 已识别 ${detectedMappings.size} 个物体"
                                } else {
                                    "● 实时扫描中 · 环顾周围物体"
                                },
                                color = if (detectedMappings.isNotEmpty()) Color(0xFFBAE6FD) else Color(0xFFFEF3C7),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    val exitShape = RoundedCornerShape(50)
                    Box(
                        modifier = Modifier
                            .clip(exitShape)
                            .background(Color(0x381E293B))
                            .border(1.dp, Color(0x44CBD5E1), exitShape)
                            .clickable {
                                inspectedLabel = null
                                closeObjectVisionConsoleWindow(navigator)
                                store.returnFromImmersive()
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "↩ 返回主页",
                            color = Color(0xFFE2E8F0),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                // Subtle divider
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color(0x22FFFFFF)),
                )

                // Body: Live detected objects only
                if (detectedMappings.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "缓缓环顾周围环境，正在实时识别眼前物体…",
                                color = EchoColors.InkPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "识别到的物体将自动出现在这里，点击单词即可跟读并查看详情",
                                color = EchoColors.InkMuted,
                                fontSize = 12.sp,
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(detectedMappings, key = { it.cocoLabel }) { item ->
                            val isSelected = inspectedLabel.equals(item.cocoLabel, ignoreCase = true)
                            VisionDetectedWordRow(
                                mapping = item,
                                isSelected = isSelected,
                                onInspect = {
                                    inspectedLabel = if (isSelected) null else item.cocoLabel
                                    store.audioEngine.speakObjectWordQuick(
                                        text = item.enWord,
                                        language = Language.EN,
                                        reading = item.enIpa,
                                    )
                                },
                                onSpeak = {
                                    store.audioEngine.speakObjectWordQuick(
                                        text = item.enWord,
                                        language = Language.EN,
                                        reading = item.enIpa,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        if (inspectedEntry != null) {
            Box(
                modifier = Modifier
                    .width(310.dp)
                    .fillMaxHeight(),
            ) {
                WordListRightDetailWing(
                    state = state,
                    overrideEntry = inspectedEntry,
                    showFooterActions = false,
                    showRelatedWords = false,
                    fillContainer = true,
                    onClose = { inspectedLabel = null },
                    onSpeakNormal = {
                        store.audioEngine.speakObjectWordQuick(
                            text = inspectedEntry.word,
                            language = Language.EN,
                            reading = inspectedEntry.reading,
                        )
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

@Composable
private fun VisionDetectedWordRow(
    mapping: CocoObjectMapping,
    isSelected: Boolean,
    onInspect: () -> Unit,
    onSpeak: () -> Unit,
) {
    val conciseZh = remember(mapping.meaningZh) {
        MagicWordPlaque3D.formatConciseChineseMeaning(mapping.meaningZh, maxTotalChars = 10)
    }
    val rowShape = RoundedCornerShape(14.dp)
    val rowBg = if (isSelected) Color(0x34F3CE74) else Color(0x1E38BDF8)
    val rowBorder = if (isSelected) EchoColors.GoldAccent.copy(alpha = 0.85f) else Color(0x5538BDF8)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
            .clip(rowShape)
            .background(rowBg)
            .border(1.1.dp, rowBorder, rowShape)
            .clickable(onClick = onInspect)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(if (isSelected) EchoColors.GoldAccent else Color(0xFF38BDF8)),
        )
        Column(
            modifier = Modifier.weight(1.15f),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = mapping.enWord,
                color = if (isSelected) Color(0xFFFEF3C7) else EchoColors.InkPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (mapping.enIpa.isNotBlank()) {
                Text(
                    text = mapping.enIpa,
                    color = EchoColors.InkMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = conciseZh,
            color = EchoColors.InkSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.95f),
        )
        val chipShape = RoundedCornerShape(8.dp)
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(chipShape)
                .background(Color(0x381E2E4E))
                .border(0.8.dp, Color(0x30FFFFFF), chipShape)
                .clickable(onClick = onSpeak),
            contentAlignment = Alignment.Center,
        ) {
            EchoVectorIcon(
                icon = EchoIcon.AudioSpeaker,
                tint = Color(0xFFD6E4F5),
                size = 14.dp,
            )
        }
    }
}

private fun CocoObjectMapping.toVisionWordEntry(): WordEntry = WordEntry(
    id = "vision_${cocoLabel.lowercase(Locale.US).replace(' ', '_')}",
    bookId = "object_vision",
    language = Language.EN,
    word = enWord,
    reading = enIpa,
    meaningZh = meaningZh,
    exampleForeign = exampleEn,
    exampleZh = "",
    pitchPattern = emptyList(),
)

internal fun closeObjectVisionConsoleWindow(navigator: SpatialNavigator) {
    runCatching { navigator.closeWindowContainer(EchoWindows.OBJECT_VISION_CONSOLE, "single") }
    runCatching { navigator.closeWindowContainer(EchoWindows.OBJECT_VISION_CONSOLE) }
}
