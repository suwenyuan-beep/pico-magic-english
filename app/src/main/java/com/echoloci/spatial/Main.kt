package com.echoloci.spatial

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.echoloci.spatial.model.EchoWindows
import com.echoloci.spatial.ui.stage.CompanionMentorWindow
import com.echoloci.spatial.ui.stage.EchoLociStage
import com.echoloci.spatial.ui.stage.FoldableDuoBookVolume
import com.echoloci.spatial.ui.windows.ContextSubwindow
import com.echoloci.spatial.ui.windows.ObjectVisionConsoleSubwindow
import com.echoloci.spatial.ui.windows.ObjectVisionWordDetailSubwindow
import com.echoloci.spatial.ui.windows.PalaceGrimoireSubwindow
import com.echoloci.spatial.ui.windows.QuizSubwindow
import com.echoloci.spatial.ui.windows.StatsSettingsSubwindow
import com.echoloci.spatial.ui.windows.WordList2DSubwindow
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.platform.resize.ContainerResizeType

/**
 * Spatial entry point for 「词境 · LexiSpace」:
 * 1. [DefaultWindowContainer] (`EchoLociMainVolume` · Shared-Space Planar `960 × 660 × 640 dp`):
 *    Hosts the main UI, embedded Home 3D book, 3D book selector, and non-immersive MR Passthrough
 *    Shadowing Study (3D extruded word + Mastered Orb).
 * 2. [WindowContainer] ([EchoWindows.WORD_BOOK_VOLUME] · Independent Planar `960 × 660 dp` window):
 *    Hosts the foldable dual-screen vocabulary book (`FoldableDuoBookVolume`).
 * 3. [Stage] ([EchoWindows.IMMERSIVE_STAGE] · Full-Space Exclusive Stage):
 *    Activated strictly for Memory Palace, Object Vision (`StageStyle.Mixed`), Virtual-Room Immersive
 *    Shadowing Study, Voice Cannon, and Voice Defense.
 * 4. Four auxiliary Planar 2D WindowContainers (Context, 2D Full Word List, Quiz, Stats & Settings)
 *    unified at `660.dp` height to match the primary Planar window.
 */
fun mainApp(scope: SpatialAppScope) = with(scope) {
    // 1. Main Shared-Space Planar Window (Home + Book Select + MR Study)
    DefaultWindowContainer {
        Box(
            modifier = Modifier
                .windowConstraints(
                    minWidth = 960.dp,
                    maxWidth = 960.dp,
                    minHeight = 660.dp,
                    maxHeight = 660.dp,
                )
                .fillMaxSize()
        ) {
            PicoTheme {
                EchoLociStage(isFullImmersionStage = false)
            }
        }
    }

    // 1b. Re-summoned Main Planar Window (placed to the right of Companion Mentor when reopened)
    WindowContainer(
        id = EchoWindows.MAIN_VOLUME_REOPEN,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 960.dp, height = 660.dp),
        enableMaterialBackground = false,
        placement = {
            val mentor = containers.firstOrNull { it.id == EchoWindows.COMPANION_MENTOR }
            if (mentor != null) {
                Placement.right(anchorContainer = mentor, offset = 104.dp)
            } else {
                Placement.none()
            }
        },
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(
                    minWidth = 960.dp,
                    maxWidth = 960.dp,
                    minHeight = 660.dp,
                    maxHeight = 660.dp,
                )
                .fillMaxSize()
        ) {
            PicoTheme {
                EchoLociStage(isFullImmersionStage = false)
            }
        }
    }

    // 2. Independent Planar Window for the Foldable Duo Dual-Screen Word Book
    WindowContainer(
        id = EchoWindows.WORD_BOOK_VOLUME,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 960.dp, height = 660.dp),
        enableMaterialBackground = false,
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(minWidth = 760.dp, minHeight = 540.dp)
                .fillMaxSize()
        ) {
            PicoTheme {
                FoldableDuoBookVolume()
            }
        }
    }

    // 3. Full-Space Immersive Stage (Memory Palace, Virtual Room Study, Voice Cannon only)
    Stage(
        id = EchoWindows.IMMERSIVE_STAGE,
        immersion = Immersion(100, 0, 100),
    ) {
        PicoTheme {
            EchoLociStage(isFullImmersionStage = true)
        }
    }

    // 4. Auxiliary Planar WindowContainers (unified 660.dp height anchored to 960x660 main window)
    WindowContainer(
        id = EchoWindows.CONTEXT,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 560.dp, height = 660.dp),
        enableMaterialBackground = false,
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(minWidth = 460.dp, minHeight = 540.dp)
                .fillMaxSize()
        ) {
            PicoTheme {
                ContextSubwindow()
            }
        }
    }

    WindowContainer(
        id = EchoWindows.WORD_LIST_2D,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 960.dp, height = 660.dp),
        enableMaterialBackground = false,
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(minWidth = 660.dp, minHeight = 540.dp)
                .fillMaxSize()
        ) {
            PicoTheme {
                WordList2DSubwindow()
            }
        }
    }

    WindowContainer(
        id = EchoWindows.QUIZ,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 960.dp, height = 660.dp),
        enableMaterialBackground = false,
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(minWidth = 540.dp, minHeight = 540.dp)
                .fillMaxSize()
        ) {
            PicoTheme {
                QuizSubwindow()
            }
        }
    }

    WindowContainer(
        id = EchoWindows.STATS,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 960.dp, height = 660.dp),
        enableMaterialBackground = false,
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(minWidth = 580.dp, minHeight = 540.dp)
                .fillMaxSize()
        ) {
            PicoTheme {
                StatsSettingsSubwindow()
            }
        }
    }

    // 5. Independent Detached Planar Window for the Magical Girl Companion Mentor
    WindowContainer(
        id = EchoWindows.COMPANION_MENTOR,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 380.dp, height = 660.dp),
        enableMaterialBackground = false,
        placement = {
            val anchor = containers.firstOrNull {
                it.id != EchoWindows.COMPANION_MENTOR &&
                    it.id != EchoWindows.IMMERSIVE_STAGE &&
                    it.id != EchoWindows.WORD_BOOK_VOLUME &&
                    it.id != EchoWindows.OBJECT_VISION_WORD_DETAIL
            } ?: containers.firstOrNull { it.id != EchoWindows.COMPANION_MENTOR }
            if (anchor != null) {
                Placement.left(anchorContainer = anchor, offset = 16.dp)
            } else {
                Placement.none()
            }
        },
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(
                    minWidth = 340.dp,
                    maxWidth = 420.dp,
                    minHeight = 600.dp,
                    maxHeight = 680.dp,
                )
                .fillMaxSize()
        ) {
            PicoTheme {
                CompanionMentorWindow()
            }
        }
    }

    // 6. Freely Draggable Planar Window for Object Vision Word Detail Card
    WindowContainer(
        id = EchoWindows.OBJECT_VISION_WORD_DETAIL,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 620.dp, height = 660.dp),
        enableMaterialBackground = false,
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(
                    minWidth = 520.dp,
                    minHeight = 600.dp,
                )
                .fillMaxSize()
        ) {
            PicoTheme {
                ObjectVisionWordDetailSubwindow()
            }
        }
    }

    // 7. Native Planar Window for Memory Palace 「星光词盘」 Console (fixed 820dp console + expandable 340dp right detail)
    WindowContainer(
        id = EchoWindows.PALACE_GRIMOIRE,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 820.dp, height = 492.dp),
        enableMaterialBackground = false,
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(
                    minWidth = 820.dp,
                    minHeight = 492.dp,
                )
                .wrapContentWidth()
                .fillMaxHeight()
        ) {
            PicoTheme {
                PalaceGrimoireSubwindow()
            }
        }
    }

    // 8. Native Planar Window for Object Vision 「识物词盘」 Console (fixed 680dp live list + expandable 340dp right detail)
    WindowContainer(
        id = EchoWindows.OBJECT_VISION_CONSOLE,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentMinSize,
        defaultSize = WindowContainerSize(width = 680.dp, height = 440.dp),
        enableMaterialBackground = false,
    ) {
        Box(
            modifier = Modifier
                .windowConstraints(
                    minWidth = 680.dp,
                    minHeight = 440.dp,
                )
                .wrapContentWidth()
                .fillMaxHeight()
        ) {
            PicoTheme {
                ObjectVisionConsoleSubwindow()
            }
        }
    }
}
