package com.echoloci.spatial.model

import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.FsrsCardState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying shadowing timing/style cycles, immersive study environments,
 * multi-room per-book isolated Memory Palaces, and unified word-detail state modeling.
 */
class ShadowingAndPalaceModelTest {

    @Test
    fun autoAdvanceMode_cyclesThroughExpectedDelaysAndManual() {
        assertEquals(1_000L, AutoAdvanceMode.IMMEDIATE_1S.delayMs)
        assertEquals(5_000L, AutoAdvanceMode.DELAY_5S.delayMs)
        assertEquals(10_000L, AutoAdvanceMode.DELAY_10S.delayMs)
        assertNull(AutoAdvanceMode.MANUAL.delayMs)

        var mode = AutoAdvanceMode.IMMEDIATE_1S
        mode = mode.next()
        assertEquals(AutoAdvanceMode.DELAY_5S, mode)
        mode = mode.next()
        assertEquals(AutoAdvanceMode.DELAY_10S, mode)
        mode = mode.next()
        assertEquals(AutoAdvanceMode.MANUAL, mode)
        mode = mode.next()
        assertEquals(AutoAdvanceMode.IMMEDIATE_1S, mode)
    }

    @Test
    fun shadowingTextDisplayMode_cyclesAllFourStylesCleanly() {
        var mode = ShadowingTextDisplayMode.EXTRUDED_3D
        mode = mode.next()
        assertEquals(ShadowingTextDisplayMode.EXTRUDED_3D_BACKDROP, mode)
        mode = mode.next()
        assertEquals(ShadowingTextDisplayMode.FLAT_CARD, mode)
        mode = mode.next()
        assertEquals(ShadowingTextDisplayMode.LAYERED_3_PLANE, mode)
        mode = mode.next()
        assertEquals(ShadowingTextDisplayMode.EXTRUDED_3D, mode)
    }

    @Test
    fun studyEnvironment_usesMrPassthroughSafely() {
        assertFalse(StudyEnvironment.MR_PASSTHROUGH.isImmersiveVirtual)
        assertEquals(StudyEnvironment.MR_PASSTHROUGH, StudyEnvironment.MR_PASSTHROUGH.next())
    }

    @Test
    fun palaceRoom_hasBalancedCapacitiesAndSafeFromIdFallback() {
        assertEquals(100, PalaceRoom.HOME_MR.maxAnchorsPerBook)
        assertEquals(100, PalaceRoom.TOTAL_MAX_PER_BOOK)
        assertEquals(PalaceRoom.TOTAL_MAX_PER_BOOK, MemoryAnchorRecord.MAX_ANCHORS_PER_BOOK)

        assertFalse(PalaceRoom.HOME_MR.isVirtualRoom)
        assertEquals(PalaceRoom.HOME_MR, PalaceRoom.fromId("home_mr"))
        assertEquals(PalaceRoom.HOME_MR, PalaceRoom.fromId("unknown_room"))
        assertEquals(PalaceRoom.HOME_MR, PalaceRoom.fromId(null))
    }

    @Test
    fun memoryAnchorRecord_isolatesByBookAndRoomAndInfersLegacyFields() {
        val legacyCet6 = MemoryAnchorRecord(
            wordId = "en_cet6_001",
            anchorUuid = "u1",
            label = "Desk",
            x = -0.3f,
            y = 1.1f,
            z = -1.2f,
            placedAtMs = 1L,
        )
        assertEquals("en_cet6", legacyCet6.resolvedBookId())
        assertEquals(PalaceRoom.HOME_MR.roomId, legacyCet6.resolvedRoomId())

        val kaoyanHome = MemoryAnchorRecord(
            wordId = "en_kaoyan_007",
            anchorUuid = "u2",
            label = "Tea Table",
            x = 0.2f,
            y = 0.9f,
            z = -1.4f,
            placedAtMs = 2L,
            bookId = "en_kaoyan",
            roomId = PalaceRoom.HOME_MR.roomId,
        )
        val cet6Home2 = MemoryAnchorRecord(
            wordId = "en_cet6_012",
            anchorUuid = "u3",
            label = "Bookshelf",
            x = 0.5f,
            y = 1.5f,
            z = -1.4f,
            placedAtMs = 3L,
            bookId = "en_cet6",
            roomId = PalaceRoom.HOME_MR.roomId,
        )

        val stateCet6Home = EchoLociUiState(
            memoryAnchors = listOf(legacyCet6, kaoyanHome, cet6Home2),
            settings = UserSettings(
                selectedBookId = "en_cet6",
                activePalaceRoom = PalaceRoom.HOME_MR,
            ),
        )
        assertEquals(listOf(legacyCet6, cet6Home2), stateCet6Home.currentBookMemoryAnchors)
        assertEquals(listOf(legacyCet6, cet6Home2), stateCet6Home.currentRoomMemoryAnchors)
        assertEquals(listOf(legacyCet6, cet6Home2), stateCet6Home.anchorsForCurrentBookInRoom(PalaceRoom.HOME_MR))

        val stateKaoyanHome = stateCet6Home.copy(
            settings = UserSettings(
                selectedBookId = "en_kaoyan",
                activePalaceRoom = PalaceRoom.HOME_MR,
            )
        )
        assertEquals(listOf(kaoyanHome), stateKaoyanHome.currentBookMemoryAnchors)
        assertEquals(listOf(kaoyanHome), stateKaoyanHome.currentRoomMemoryAnchors)
    }

    @Test
    fun wordDetailState_tracksSourceAndPalaceInspectionMetadata() {
        val sampleWord = WordEntry(
            id = "en_cet6_001",
            bookId = "en_cet6",
            language = Language.EN,
            unit = 1,
            orderInUnit = 1,
            word = "resilient",
            reading = "/rɪˈzɪliənt/",
            romajiOrSyllables = "re·sil·ient",
            pitchPattern = emptyList(),
            pitchType = "",
            pos = "adj.",
            meaningZh = "有弹性的；能迅速恢复的",
            exampleForeign = "Communities proved remarkably resilient.",
            exampleZh = "社区表现出了惊人的恢复力。",
            etymology = "re- + salire",
            memoryCue = "弹簧回弹",
            confusables = listOf("flexible"),
            initialKeyWord = false,
        )

        val palaceState = EchoLociUiState(
            activeWordDetail = ActiveWordDetail(
                entry = sampleWord,
                source = WordDetailSource.MEMORY_PALACE,
                roomLabel = "📚 静谧书房",
                anchorLabel = "左侧书架",
            )
        )
        assertEquals(WordDetailSource.MEMORY_PALACE, palaceState.activeWordDetail?.source)
        assertEquals("en_cet6_001", palaceState.activeWordDetail?.entry?.id)

        val visionState = EchoLociUiState(
            activeWordDetail = ActiveWordDetail(
                entry = sampleWord,
                source = WordDetailSource.OBJECT_VISION,
            )
        )
        assertEquals(WordDetailSource.OBJECT_VISION, visionState.activeWordDetail?.source)

        val defaultSettings = UserSettings()
        assertTrue(defaultSettings.enableSpatialSpeech)
        assertFalse(defaultSettings.showPalaceNotesAlways)
        assertEquals(StudyEnvironment.MR_PASSTHROUGH, defaultSettings.shadowingEnvironment)
        assertEquals(PalaceRoom.HOME_MR, defaultSettings.activePalaceRoom)
    }

    @Test
    fun requiresFullImmersionStage_trueOnlyForPalaceVirtualShadowingAndVoiceCannon() {
        val base = EchoLociUiState()
        // Shared-space Volumetric modes
        assertFalse(base.copy(screen = AppScreen.WELCOME_FIRST).requiresFullImmersionStage())
        assertFalse(base.copy(screen = AppScreen.WELCOME_BACK).requiresFullImmersionStage())
        assertFalse(base.copy(screen = AppScreen.BOOK_SELECT).requiresFullImmersionStage())
        assertFalse(base.copy(screen = AppScreen.HOME).requiresFullImmersionStage())
        assertFalse(base.copy(screen = AppScreen.WORD_LIST).requiresFullImmersionStage())
        assertFalse(base.copy(screen = AppScreen.SESSION_SETUP).requiresFullImmersionStage())
        assertFalse(base.copy(screen = AppScreen.OPEN_BOOK).requiresFullImmersionStage())
        assertFalse(base.copy(screen = AppScreen.OBJECT_VISION).requiresFullImmersionStage())
        assertFalse(
            base.copy(
                screen = AppScreen.SHADOWING_STUDY,
                settings = UserSettings(shadowingEnvironment = StudyEnvironment.MR_PASSTHROUGH),
            ).requiresFullImmersionStage()
        )

        // Full-space Immersive Stage modes
        assertTrue(base.copy(screen = AppScreen.MEMORY_PALACE).requiresFullImmersionStage())
        assertTrue(base.copy(screen = AppScreen.VOICE_CANNON).requiresFullImmersionStage())
    }

    @Test
    fun resolveWordStatus_enforcesMutuallyExclusiveFourStateLifecycle() {
        // 1. Null / untouched card -> UNLEARNED
        assertEquals(WordLearningStatus.UNLEARNED, resolveWordStatus(null, isAnchoredInPalace = false))
        assertEquals(
            WordLearningStatus.UNLEARNED,
            resolveWordStatus(FsrsCardState(wordId = "w1", state = CardState.NEW), isAnchoredInPalace = false),
        )

        // 2. Studied card without vocab/mastered flags -> LEARNED
        assertEquals(
            WordLearningStatus.LEARNED,
            resolveWordStatus(
                FsrsCardState(wordId = "w1", state = CardState.LEARNING, reps = 1, lastReviewEpochMs = 10L),
                isAnchoredInPalace = false,
            ),
        )

        // 3. Collect in vocab / palace -> VOCAB
        assertEquals(
            WordLearningStatus.VOCAB,
            resolveWordStatus(
                FsrsCardState(wordId = "w1", state = CardState.LEARNING, isKeyWord = true),
                isAnchoredInPalace = false,
            ),
        )
        assertEquals(
            WordLearningStatus.VOCAB,
            resolveWordStatus(
                FsrsCardState(wordId = "w1", state = CardState.NEW),
                isAnchoredInPalace = true,
            ),
        )

        // 4. MASTERED takes canonical precedence & enforces exclusion from VOCAB
        assertEquals(
            WordLearningStatus.MASTERED,
            resolveWordStatus(
                FsrsCardState(wordId = "w1", state = CardState.MASTERED, isKeyWord = false),
                isAnchoredInPalace = false,
            ),
        )
    }

    @Test
    fun userSettings_dailyTaskAndGroupSizeDefaultsAndCheckInMatching() {
        val defaults = UserSettings()
        assertEquals(20, defaults.wordsPerSession)
        assertEquals(20, defaults.dailyReviewGoal)
        assertEquals(15, defaults.dailyDurationGoalMinutes)
        assertEquals(0, defaults.todayNewCount)
        assertEquals(0, defaults.todayStudySeconds)
        assertEquals(MyVocabMode.LIST, defaults.preferredMyVocabMode)
        assertFalse(defaults.isCheckedInToday("2026-11-21"))
        assertFalse(defaults.isCheckedInToday(""))

        val checkedIn = defaults.copy(lastCheckInDate = "2026-11-21")
        assertTrue(checkedIn.isCheckedInToday("2026-11-21"))
        assertFalse(checkedIn.isCheckedInToday("2026-11-22"))
        assertEquals(setOf(MyVocabMode.LIST, MyVocabMode.MEMORY_PALACE), MyVocabMode.entries.toSet())
    }

    @Test
    fun lexispaceGroupSizesMasterySegmentsAndQuizPracticeOptions() {
        assertEquals(listOf(5, 10, 15, 20, 30), STUDY_GROUP_SIZE_OPTIONS)
        assertEquals(listOf(10, 20, 30, 50), REVIEW_GROUP_SIZE_OPTIONS)

        assertEquals(5, normalizeStudyGroupSize(5))
        assertEquals(15, normalizeStudyGroupSize(16))
        assertEquals(30, normalizeStudyGroupSize(50))

        assertEquals(10, normalizeReviewGroupSize(8))
        assertEquals(20, normalizeReviewGroupSize(22))
        assertEquals(50, normalizeReviewGroupSize(60))

        assertEquals(0, computeMasterySegments(null))
        assertEquals(0, computeMasterySegments(FsrsCardState(wordId = "w1", state = CardState.NEW)))
        val learningSegments = computeMasterySegments(
            FsrsCardState(wordId = "w2", state = CardState.LEARNING, reps = 2, stability = 3.0, lastReviewEpochMs = 100L),
        )
        assertTrue("Expected LEARNING segments in 1..5, got $learningSegments", learningSegments in 1..5)
        assertEquals(6, computeMasterySegments(FsrsCardState(wordId = "w3", state = CardState.MASTERED)))

        assertEquals(5, QuizScope.entries.size)
        assertEquals(6, QuizCountOption.entries.size)
        assertEquals("已掌握", WordLearningStatus.MASTERED.label)
        assertEquals("已学记录", WordListSection.LEARNED_HISTORY.title)
    }

    @Test
    fun readingSettingsDefaultsAndFirstChineseMeaningExtraction() {
        val defaults = UserSettings()
        assertTrue(defaults.enableChineseReading)
        assertEquals(2, defaults.wordRepeatCount)
        assertTrue(defaults.enableExampleReading)
        assertEquals(1, defaults.exampleRepeatCount)
        assertTrue(ShadowingPhase.PLAYING_EXAMPLE in ShadowingPhase.entries)

        assertEquals("学术的", firstChineseMeaning("学术的；学院的；教学的"))
        assertEquals("适应", firstChineseMeaning("适应;使适合;改编"))
        assertEquals("有声誉的", firstChineseMeaning("  有声誉的  "))
        assertEquals("—", firstChineseMeaning("   "))
    }

    @Test
    fun palaceNoteAppearance_defaultsAndFallbacksWorkCleanly() {
        val anchor = MemoryAnchorRecord(
            wordId = "en_cet4_001",
            anchorUuid = "u-style",
            label = "Desk",
            x = 0f,
            y = 1.2f,
            z = -1.2f,
            placedAtMs = 1L,
        )
        assertEquals(PalaceNoteStyle.FLOATING_CAPSULE, anchor.noteStyle)
        assertEquals(PalaceNoteColor.PORCELAIN_GOLD, anchor.noteColor)

        assertEquals(PalaceNoteStyle.FROSTED_PLAQUE, PalaceNoteStyle.fromId("frosted_plaque"))
        assertEquals(PalaceNoteStyle.PURE_WORD, PalaceNoteStyle.fromId("pure_word"))
        assertEquals(PalaceNoteStyle.FLOATING_CAPSULE, PalaceNoteStyle.fromId("unknown"))

        assertEquals(PalaceNoteColor.ICE_BLUE, PalaceNoteColor.fromId("ice_blue"))
        assertEquals(PalaceNoteColor.ROSE_QUARTZ, PalaceNoteColor.fromId("rose_quartz"))
        assertEquals(PalaceNoteColor.PORCELAIN_GOLD, PalaceNoteColor.fromId(null))
    }
}
