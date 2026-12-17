package com.echoloci.spatial.model

import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.FsrsCardState
import com.echoloci.fsrs.SessionConfig
import com.echoloci.fsrs.WordIndexMeta
import com.echoloci.spatial.audio.VoicePackInfo

/**
 * Target learning language (English-focused).
 */
enum class Language {
    EN,
}

/**
 * Primary spatial screens in EchoLoci.
 */
enum class AppScreen {
    WELCOME_FIRST,
    WELCOME_BACK,
    BOOK_SELECT,
    HOME,
    WORD_LIST,
    QUIZ,
    SESSION_SETUP,
    SHADOWING_STUDY,
    OPEN_BOOK,
    MEMORY_PALACE,
    OBJECT_VISION,
    VOICE_CANNON,
    VOICE_DEFENSE,
}

/**
 * Mutually-exclusive 4-state lifecycle for every word in a book:
 * - [UNLEARNED]: Not yet studied.
 * - [LEARNED]: Studied in 3D Study or demoted from Vocab/Mastered.
 * - [VOCAB]: Collected in My Vocab (mutually exclusive with [MASTERED]).
 * - [MASTERED]: Thoroughly mastered (mutually exclusive with [VOCAB] and Memory Palace).
 */
enum class WordLearningStatus(val label: String) {
    UNLEARNED("未学习"),
    LEARNED("已学习"),
    VOCAB("生词"),
    MASTERED("已掌握"),
}

/**
 * Computes the canonical mutually-exclusive [WordLearningStatus] for a word card.
 */
fun resolveWordStatus(
    card: FsrsCardState?,
    isAnchoredInPalace: Boolean = false,
): WordLearningStatus = when {
    card?.state == CardState.MASTERED -> WordLearningStatus.MASTERED
    card?.isKeyWord == true || card?.inMemoryPalace == true || isAnchoredInPalace -> WordLearningStatus.VOCAB
    card != null && (card.state != CardState.NEW || card.reps > 0 || card.lastReviewEpochMs > 0L) -> WordLearningStatus.LEARNED
    else -> WordLearningStatus.UNLEARNED
}

val STUDY_GROUP_SIZE_OPTIONS: List<Int> = listOf(5, 10, 15, 20, 30)
val REVIEW_GROUP_SIZE_OPTIONS: List<Int> = listOf(10, 20, 30, 50)

fun normalizeStudyGroupSize(value: Int): Int =
    STUDY_GROUP_SIZE_OPTIONS.minByOrNull { kotlin.math.abs(it - value) } ?: 20

fun normalizeReviewGroupSize(value: Int): Int =
    REVIEW_GROUP_SIZE_OPTIONS.minByOrNull { kotlin.math.abs(it - value) } ?: 20

/**
 * Computes 0..6 mastery segments displayed as a 6-segment green bar in `已背记录`.
 */
fun computeMasterySegments(card: FsrsCardState?): Int {
    if (card == null) return 0
    if (card.state == CardState.MASTERED) return 6
    if (card.state == CardState.NEW && card.reps <= 0 && card.lastReviewEpochMs <= 0L) return 0
    val stabBonus = when {
        card.stability >= 21.0 -> 3
        card.stability >= 7.0 -> 2
        card.stability >= 2.0 -> 1
        else -> 0
    }
    val repScore = (card.reps.coerceAtLeast(1) - card.lapses).coerceAtLeast(1)
    return (repScore + stabBonus).coerceIn(1, 5)
}

/**
 * Vocabulary browser modes available from the Foldable Duo Book / library surfaces.
 */
enum class BookBrowseMode {
    BOOK_3D,
    LIST_2D,
}

/**
 * Distinct vocabulary sections rendered in-place inside the primary spatial container.
 */
enum class WordListSection(
    val title: String,
    val badgeIcon: String,
) {
    ACTIVE_BOOK("待学单词", ""),
    TODAY_STUDY("今日学习", ""),
    MY_VOCAB("收藏词库", ""),
    LEARNED_HISTORY("已学单词", ""),
}

data class WordListGroupPreview(
    val title: String,
    val wordIds: List<String>,
)

/**
 * Dual presentation modes for "我的生词": traditional 2D list or 3D Memory Palace.
 */
enum class MyVocabMode {
    LIST,
    MEMORY_PALACE,
}

/**
 * Bookmark tabs along the open book edges.
 */
enum class BookBookmarkTab {
    UNIT,
    ALPHA,
    KEY_WORDS,
    MEMORY_PALACE
}

/**
 * Sub-phases of the bilingual pure-shadowing audio playback loop.
 */
enum class ShadowingPhase {
    IDLE,
    PREPARING,
    PLAYING_FOREIGN_1,
    PAUSE_1,
    PLAYING_ZH_1,
    PLAYING_FOREIGN_2,
    PAUSE_2,
    PLAYING_ZH_2,
    PLAYING_EXAMPLE,
    STAYING,
    COMPLETED
}

/**
 * Extracts only the first concise Chinese meaning for compact list display.
 */
fun firstChineseMeaning(rawMeaning: String): String {
    val trimmed = rawMeaning.trim()
    if (trimmed.isEmpty()) return "—"
    val parts = trimmed.split('；', ';', '\n', '\r')
    val first = parts.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    return first.ifEmpty { trimmed }
}

/**
 * Post-speech auto-advance delay modes cycled from the shadowing bottom bar.
 */
enum class AutoAdvanceMode(
    val delayMs: Long?,
    val displayLabel: String,
) {
    IMMEDIATE_1S(1_000L, "读完即切 (1秒)"),
    DELAY_5S(5_000L, "5秒后切换"),
    DELAY_10S(10_000L, "10秒后切换"),
    MANUAL(null, "完全手动切换");

    fun next(): AutoAdvanceMode = when (this) {
        IMMEDIATE_1S -> DELAY_5S
        DELAY_5S -> DELAY_10S
        DELAY_10S -> MANUAL
        MANUAL -> IMMEDIATE_1S
    }
}

/**
 * Spatial typography rendering modes for the active word in Shadowing Study.
 */
enum class ShadowingTextDisplayMode(
    val badgeIcon: String,
    val shortLabel: String,
) {
    EXTRUDED_3D("🧊", "立体字"),
    EXTRUDED_3D_BACKDROP("🪟", "立体底板"),
    FLAT_CARD("📄", "平面字"),
    LAYERED_3_PLANE("📚", "三层立体");

    fun next(): ShadowingTextDisplayMode = when (this) {
        EXTRUDED_3D -> EXTRUDED_3D_BACKDROP
        EXTRUDED_3D_BACKDROP -> FLAT_CARD
        FLAT_CARD -> LAYERED_3_PLANE
        LAYERED_3_PLANE -> EXTRUDED_3D
    }
}

/**
 * Free commercial-use (Apache 2.0 / SIL OFL 1.1) English-learning typeface styles.
 */
enum class ShadowingFontStyle(val label: String) {
    SANS_BOLD("黑体 · Roboto"),
    NUNITO_ROUNDED("圆体 · Nunito"),
    LEXEND_STUDY("教材体 · Lexend"),
    MAGIC_SERIF("衬线 · Garamond"),
    PATRICK_HAND("手写 · Patrick");

    fun next(): ShadowingFontStyle = entries[(ordinal + 1) % entries.size]
}

/**
 * Pure vivid color presets for 3D study words.
 * [RANDOM_COLORFUL] automatically picks a distinct color for every word.
 */
enum class ShadowingTextColor(
    val label: String,
    val swatchHex: Long,
    val isRandom: Boolean = false,
) {
    PURE_GOLD("金色", 0xFFFFD000),
    PURE_WHITE("白色", 0xFFFFFFFF),
    PURE_RED("红色", 0xFFFF2424),
    PURE_ORANGE("橙色", 0xFFFF7A00),
    PURE_GREEN("绿色", 0xFF18E65B),
    PURE_CYAN("青色", 0xFF00E5FF),
    PURE_BLUE("蓝色", 0xFF2979FF),
    PURE_PURPLE("紫色", 0xFFA855F7),
    PURE_BLACK("黑色", 0xFF1E222B),
    PLATINUM_SILVER("银色", 0xFFD2DAE6),
    PURE_PINK("粉色", 0xFFFF4DA6),
    RANDOM_COLORFUL("随机彩色", 0xFFFFB800, isRandom = true);

    companion object {
        val FIXED_PALETTE: List<ShadowingTextColor> = entries.filter { !it.isRandom }
    }
}

/**
 * Full-immersion indoor virtual study environments switchable during Shadowing Study.
 */
enum class StudyEnvironment(
    val badgeIcon: String,
    val displayName: String,
    val isImmersiveVirtual: Boolean,
) {
    MR_PASSTHROUGH("🪞", "实景透视", false),
    ANIME_CLASSROOM("🏫", "二次元教室", true);

    fun next(): StudyEnvironment = entries[(ordinal + 1) % entries.size]

    fun toPalaceRoom(): PalaceRoom = PalaceRoom.HOME_MR
}

enum class PalaceViewMode {
    HUB,
    ROOM,
    ORGANIZER,
}

/**
 * Isolated Memory Palace spatial rooms separating real-room anchors from themed virtual rooms.
 */
enum class PalaceRoom(
    val roomId: String,
    val badgeIcon: String,
    val displayName: String,
    val maxAnchorsPerBook: Int,
    val isVirtualRoom: Boolean,
) {
    HOME_MR("home_mr", "🏠", "我的现实家", 100, false);

    fun toStudyEnvironment(): StudyEnvironment = StudyEnvironment.MR_PASSTHROUGH

    companion object {
        const val DEFAULT_ROOM_ID = "home_mr"
        val TOTAL_MAX_PER_BOOK: Int = entries.sumOf { it.maxAnchorsPerBook }

        fun fromId(id: String?): PalaceRoom =
            entries.firstOrNull { it.roomId.equals(id?.trim(), ignoreCase = true) } ?: HOME_MR
    }
}

/**
 * Source context for the unified floating spatial word detail panel.
 */
enum class WordDetailSource(val badgeIcon: String, val badgeLabel: String) {
    MEMORY_PALACE("🏛️", "记忆宫殿便签"),
    OBJECT_VISION("📷", "识物学词 · 实景识别"),
    VOICE_CANNON("🎯", "词咒特工"),
}

/**
 * Unified word-meaning detail state shared across Memory Palace, Object Vision, and Voice Cannon.
 */
data class ActiveWordDetail(
    val entry: WordEntry,
    val source: WordDetailSource,
    val roomLabel: String? = null,
    val anchorLabel: String? = null,
)

/**
 * Quiz challenge modes rendered inside the spatial quiz window.
 */
enum class QuizMode {
    MEANING_CHOICE,
    WORD_CHOICE,
}

/**
 * Word source scopes selectable in Vocabulary Quiz ("词汇测试").
 */
enum class QuizScope(val label: String) {
    TODAY_STUDY("今日学习"),
    TODAY_REVIEW("今日复习"),
    MY_VOCAB("收藏词库"),
    LEARNED_WORDS("已学单词"),
    DUE_REVIEW("等待复习"),
}

/**
 * Question count options selectable in Vocabulary Quiz ("词汇测试").
 */
enum class QuizCountOption(val limit: Int?, val label: String) {
    C20(20, "20"),
    C30(30, "30"),
    C50(50, "50"),
    C100(100, "100"),
    C200(200, "200"),
    ALL(null, "全部"),
}

/**
 * Interleaved classic-mode 4-choice check triggered every 3-4 words during study.
 */
data class ClassicCheckState(
    val question: QuizQuestion,
    val revealAnswer: Boolean = false,
)

/**
 * Stable container IDs registered with the PICO Spatial UI window and stage system.
 */
object EchoWindows {
    const val MAIN_VOLUME = "EchoLociMainVolume"
    const val MAIN_VOLUME_REOPEN = "echo_main_volume_reopen"
    const val WORD_BOOK_VOLUME = "echo_wordbook_duo_volume"
    const val IMMERSIVE_STAGE = "echo_immersive_stage"
    const val CONTEXT = "echo_context_window"
    const val WORD_LIST_2D = "echo_wordlist_window"
    const val QUIZ = "echo_quiz_window"
    const val STATS = "echo_stats_window"
    const val COMPANION_MENTOR = "echo_companion_mentor_window"
    const val OBJECT_VISION_WORD_DETAIL = "echo_object_vision_word_detail_window"
    const val OBJECT_VISION_CONSOLE = "echo_object_vision_console_window"
    const val PALACE_GRIMOIRE = "echo_palace_grimoire_window"
}

/**
 * Metadata describing a vocabulary book / wordpack.
 */
data class WordPackMeta(
    val bookId: String,
    val language: Language,
    val title: String,
    val subtitle: String,
    val accentHex: String,
    val totalUnits: Int,
    val wordsPerUnit: Int,
    val fileName: String,
    val totalWords: Int = totalUnits * wordsPerUnit
)

/**
 * Single vocabulary word entry loaded from wordpacks.
 */
data class WordEntry(
    val id: String,
    val bookId: String = "",
    val language: Language = Language.EN,
    val unit: Int = 1,
    val orderInUnit: Int = 0,
    val word: String,
    val reading: String = "",
    val romajiOrSyllables: String = "",
    val pitchPattern: List<Int> = emptyList(),
    val pitchType: String = "",
    val pos: String = "",
    val meaningZh: String,
    val exampleForeign: String = "",
    val exampleZh: String = "",
    val etymology: String = "",
    val memoryCue: String = "",
    val confusables: List<String> = emptyList(),
    val initialKeyWord: Boolean = false,
) {
    /**
     * Computes the canonical alphabetical (`A..Z`) bucket.
     */
    fun computeAlphaGroup(): String {
        val first = word.trim().firstOrNull()?.uppercaseChar()
        return if (first != null && first in 'A'..'Z') first.toString() else "#"
    }

    /**
     * Converts this word entry into lightweight [WordIndexMeta] for FSRS queue/spread calculations.
     */
    fun toWordIndexMeta(card: FsrsCardState?): WordIndexMeta {
        return WordIndexMeta(
            wordId = id,
            unitIndex = unit,
            orderInUnit = orderInUnit,
            alphaGroup = computeAlphaGroup(),
            isKeyWord = card?.isKeyWord ?: initialKeyWord,
            inMemoryPalace = card?.inMemoryPalace ?: false
        )
    }
}

/**
 * Bilingual vocabulary mapping for a COCO-80 spatial object recognition label.
 */
data class CocoObjectMapping(
    val classId: Int,
    val cocoLabel: String,
    val meaningZh: String,
    val enWord: String,
    val enIpa: String,
    val enExtensions: List<String>,
    val jpWord: String,
    val jpReading: String,
    val jpPitchPattern: List<Int>,
    val jpExtensions: List<String>,
    val exampleEn: String,
    val exampleJp: String
)

/**
 * Visual presentation preset for a Memory Palace 3D word anchor.
 */
enum class PalaceNoteStyle(val id: String, val label: String) {
    FLOATING_CAPSULE("floating_capsule", "平面词卡"),
    FROSTED_PLAQUE("frosted_plaque", "平面词卡"),
    PURE_WORD("pure_word", "3D词卡");

    companion object {
        fun fromId(raw: String?): PalaceNoteStyle {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull { it.id == clean } ?: PURE_WORD
        }
    }
}

/**
 * 3D word material and capsule glow color theme for a Memory Palace word anchor.
 */
enum class PalaceNoteColor(val id: String, val label: String, val swatchHex: Long) {
    PORCELAIN_GOLD("porcelain_gold", "霜白", 0xFFF1F5F9L),
    ICE_BLUE("ice_blue", "冰蓝", 0xFF3B8CEBL),
    MINT_JADE("mint_jade", "薄荷", 0xFF14B88AL),
    ROSE_QUARTZ("rose_quartz", "玫瑰", 0xFFD95B7AL),
    AMBER_GOLD("amber_gold", "琥珀", 0xFFE29A1CL),
    OBSIDIAN_SILVER("obsidian_silver", "铂银", 0xFF64748BL);

    companion object {
        fun fromId(raw: String?): PalaceNoteColor {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull { it.id == clean } ?: PORCELAIN_GOLD
        }
    }
}

/**
 * Persistent 3D spatial anchor record for placing a word inside the user's real-room memory palace.
 */
data class MemoryAnchorRecord(
    val wordId: String,
    val anchorUuid: String,
    val label: String,
    val x: Float,
    val y: Float,
    val z: Float,
    val placedAtMs: Long,
    val bookId: String = "",
    val roomId: String = PalaceRoom.DEFAULT_ROOM_ID,
    val noteStyle: PalaceNoteStyle = PalaceNoteStyle.PURE_WORD,
    val noteColor: PalaceNoteColor = PalaceNoteColor.PORCELAIN_GOLD,
    val isWallPinned: Boolean = true,
) {
    /**
     * Resolves the owning vocabulary book ID, inferring it from legacy [wordId] prefixes when blank.
     */
    fun resolvedBookId(): String = bookId.ifBlank { inferBookId(wordId) }

    /**
     * Resolves the canonical Memory Palace room ID (defaulting legacy records to [PalaceRoom.HOME_MR]).
     */
    fun resolvedRoomId(): String = PalaceRoom.fromId(roomId).roomId

    /**
     * Resolves the strongly-typed [PalaceRoom] holding this anchor.
     */
    fun resolvedRoom(): PalaceRoom = PalaceRoom.fromId(roomId)

    companion object {
        const val MAX_ANCHORS_PER_BOOK = 100

        private val KNOWN_BOOK_IDS = listOf(
            "en_cet4",
            "en_cet6",
            "en_kaoyan",
        )

        fun inferBookId(wordId: String): String {
            val clean = wordId.trim()
            for (known in KNOWN_BOOK_IDS) {
                if (clean.startsWith("${known}_") || clean.startsWith("coco_${known}_")) {
                    return known
                }
            }
            return ""
        }
    }
}

/**
 * User preferences and daily learning counters persisted across sessions.
 */
data class UserSettings(
    val dailyGoal: Int = 20,
    val wordsPerSession: Int = 20,
    val reviewGroupSize: Int = 20,
    val classicStudyMode: Boolean = false,
    val shuffleStudyOrder: Boolean = true,
    val prioritizeMyVocab: Boolean = false,
    val enableChineseReading: Boolean = true,
    val wordRepeatCount: Int = 2,
    val enableExampleReading: Boolean = true,
    val exampleRepeatCount: Int = 1,
    val pauseSeconds: Float = 1.0f,
    val playbackSpeed: Float = 1.0f,
    val enableSpatialChimes: Boolean = true,
    val enableSpatialSpeech: Boolean = true,
    val enableAutoNext: Boolean = true,
    val autoAdvanceMode: AutoAdvanceMode = AutoAdvanceMode.IMMEDIATE_1S,
    val shadowingTextMode: ShadowingTextDisplayMode = ShadowingTextDisplayMode.EXTRUDED_3D,
    val shadowingFontStyle: ShadowingFontStyle = ShadowingFontStyle.SANS_BOLD,
    val shadowingTextColor: ShadowingTextColor = ShadowingTextColor.PURE_GOLD,
    val showPalaceNotesAlways: Boolean = false,
    val shadowingEnvironment: StudyEnvironment = StudyEnvironment.MR_PASSTHROUGH,
    val activePalaceRoom: PalaceRoom = PalaceRoom.HOME_MR,
    val selectedBookId: String = "en_cet4",
    val selectedLanguage: Language = Language.EN,
    val hasCompletedOnboarding: Boolean = false,
    val streakDays: Int = 1,
    val lastStudyDate: String = "",
    val todayRememberedCount: Int = 0,
    val todayReviewedCount: Int = 0,
    val lastCheckInDate: String = "",
    val todayNewCount: Int = 0,
    val dailyReviewGoal: Int = 20,
    val dailyDurationGoalMinutes: Int = 15,
    val todayStudySeconds: Int = 0,
    val preferredMyVocabMode: MyVocabMode = MyVocabMode.LIST,
    val dailyStudyHistory: Map<String, Int> = emptyMap(),
    val selectedEnVoiceId: String = "",
    val selectedZhVoiceId: String = "",
    val enableDualVoiceAlternation: Boolean = true,
    val voiceCannonWordByWord: Boolean = false,
    val voiceCannonLaunchMode: VoiceCannonLaunchMode = VoiceCannonLaunchMode.PHRASE,
    val voiceDefenseTheme: VoiceDefenseTheme = VoiceDefenseTheme.WESTERN_TOY,
    val voiceDefenseDifficulty: VoiceDefenseDifficulty = VoiceDefenseDifficulty.STANDARD,
    val voiceDefenseBestScore: Int = 0,
    val voiceDefenseBestWave: Int = 0,
    val voiceDefenseHardBestScore: Int = 0,
    val voiceDefenseHardBestWave: Int = 0,
    val voiceAgentBestScore: Int = 0,
    val selectedCompanionId: String = "lina",
    val unlockedCompanionIds: Set<String> = setOf(
        "lina", "yukino", "momona", "claudie", "vivian", "serena", "deepia",
        "aurelia", "kaede", "remi", "freya", "qingyi", "lunaria",
    ),
    val classroomMentorLocalX: Float = -1.15f,
    val classroomMentorLocalZ: Float = -2.39f,
) {
    val todayStudiedCount: Int
        get() = (todayNewCount + todayReviewedCount).coerceAtLeast(todayRememberedCount)

    /**
     * Returns whether the user has already signed in for [todayIsoDate] (`YYYY-MM-DD`).
     */
    fun isCheckedInToday(todayIsoDate: String): Boolean =
        lastCheckInDate.trim() == todayIsoDate.trim() && todayIsoDate.isNotBlank()

    fun voiceDefenseBestScoreFor(difficulty: VoiceDefenseDifficulty): Int =
        if (difficulty == VoiceDefenseDifficulty.CHALLENGE) voiceDefenseHardBestScore else voiceDefenseBestScore

    fun voiceDefenseBestWaveFor(difficulty: VoiceDefenseDifficulty): Int =
        if (difficulty == VoiceDefenseDifficulty.CHALLENGE) voiceDefenseHardBestWave else voiceDefenseBestWave

    val voiceDefenseOverallBestScore: Int
        get() = maxOf(voiceDefenseBestScore, voiceDefenseHardBestScore)
}

/**
 * Ephemeral event signaling that a word was remembered and should animate into the user's spatial mind orb.
 */
data class MindAbsorbEvent(
    val id: Long,
    val wordEntry: WordEntry,
    val originHint: String = "global"
)

/**
 * Single multiple-choice quiz item.
 */
data class QuizQuestion(
    val wordEntry: WordEntry,
    val mode: QuizMode,
    val options: List<String>,
    val correctIndex: Int,
    val selectedIndex: Int? = null
)

/**
 * Reactive state for an active quiz session inside the Quiz window.
 */
data class QuizSessionState(
    val mode: QuizMode = QuizMode.MEANING_CHOICE,
    val scope: QuizScope = QuizScope.TODAY_STUDY,
    val countOption: QuizCountOption = QuizCountOption.C20,
    val targetWordIds: List<String>? = null,
    val questions: List<QuizQuestion> = emptyList(),
    val currentIndex: Int = 0,
    val correctCount: Int = 0,
    val revealedAnswer: Boolean = false,
    val completed: Boolean = false
)

/**
 * Launch splitting mode for the Voice Cannon (`言灵弹射`) MR sandbox.
 */
enum class VoiceCannonLaunchMode(
    val id: String,
    val label: String,
) {
    PHRASE("phrase", "📝 整句弹射"),
    WORD_BY_WORD("word", "✨ 逐词连射"),
    SOUND_RAPID_LETTERS("rapid_letters", "🌈 声控连射"),
    WORD_SHATTER("word_shatter", "🎆 爆裂拼词");

    companion object {
        fun fromId(raw: String?): VoiceCannonLaunchMode {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull { it.id.equals(clean, ignoreCase = true) } ?: PHRASE
        }
    }
}

/**
 * Route 66 dual-theme presets for the Voice Defense MR mini-game.
 */
enum class VoiceDefenseTheme(
    val id: String,
    val label: String,
    val shortLabel: String,
) {
    WESTERN_TOY("western_toy", "霓虹字母防线 · 标准", "🔤 标准防线"),
    RETRO_DINER("retro_diner", "霓虹字母防线 · 狂暴", "⚡ 进阶狂暴");

    fun next(): VoiceDefenseTheme = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromId(raw: String?): VoiceDefenseTheme {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull { it.id.equals(clean, ignoreCase = true) } ?: WESTERN_TOY
        }
    }
}

/**
 * Two gameplay difficulties for Voice Defense, paired with Alphabet Universe scenes.
 */
enum class VoiceDefenseDifficulty(
    val id: String,
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val modelSummary: String,
    val theme: VoiceDefenseTheme,
    val speedMultiplier: Float,
    val spawnIntervalMultiplier: Float,
    val dangerHintDistM: Float,
    val criticalHintDistM: Float,
    val maxActiveEnemies: Int,
    val scoreMultiplier: Float,
) {
    STANDARD(
        id = "standard",
        label = "标准模式",
        shortLabel = "🔤 标准 · 字母宇宙",
        subtitle = "移速 1.0x · 见词速读 · 得分 1.0x",
        modelSummary = "霓虹三车道防线 · 见词直读触发脉冲弹/激光/导弹 + 5 种战术道具",
        theme = VoiceDefenseTheme.WESTERN_TOY,
        speedMultiplier = 1.0f,
        spawnIntervalMultiplier = 1.0f,
        dangerHintDistM = 3.80f,
        criticalHintDistM = 2.00f,
        maxActiveEnemies = 10,
        scoreMultiplier = 1.0f,
    ),
    CHALLENGE(
        id = "challenge",
        label = "进阶模式",
        shortLabel = "⚡ 进阶 · 狂暴突袭",
        subtitle = "移速 1.25x · 狂暴速读 · 得分 1.5x",
        modelSummary = "全息红紫警戒防线 · 狂暴字母军团突袭 + 声控重火力拦截",
        theme = VoiceDefenseTheme.RETRO_DINER,
        speedMultiplier = 1.25f,
        spawnIntervalMultiplier = 0.80f,
        dangerHintDistM = 3.00f,
        criticalHintDistM = 1.60f,
        maxActiveEnemies = 12,
        scoreMultiplier = 1.5f,
    );

    companion object {
        fun fromId(raw: String?): VoiceDefenseDifficulty {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull { it.id.equals(clean, ignoreCase = true) } ?: STANDARD
        }
    }
}

enum class WordGameKind {
    DEFENSE,
    DUEL,
}

enum class MagicPlayKind {
    HUB,
    AGENT,
}

data class AgentBossBar(
    val letter: Char,
    val hp: Int,
    val maxHp: Int,
)

data class AgentWordCardUi(
    val word: String,
    val meaningZh: String,
    val initialLetter: Char,
    val remainingRotateFraction: Float = 1f,
    val matchesActiveEnemy: Boolean = false,
)

data class VoiceAgentHudState(
    val hp: Int = 5,
    val maxHp: Int = 5,
    val score: Int = 0,
    val bestScore: Int = 0,
    val isNewRecord: Boolean = false,
    val dodges: Int = 0,
    val blocks: Int = 0,
    val kills: Int = 0,
    val stage: Int = 1,
    val stageThemeTitle: String = "空间初袭",
    val stagePhaseLabel: String = "第 1 关 · 空间初袭 · 00:00",
    val combo: Int = 0,
    val maxCombo: Int = 0,
    val bulletDamage: Int = 1,
    val scoreMultiplier: Float = 1.0f,
    val uniqueWordsUsed: Int = 0,
    val paused: Boolean = false,
    val isCountingDown: Boolean = false,
    val countdownNumber: Int = 0,
    val invulnerable: Boolean = false,
    val aimTargetLetter: Char? = null,
    val leftThreatCount: Int = 0,
    val rightThreatCount: Int = 0,
    val behindThreatCount: Int = 0,
    val activeBossBars: List<AgentBossBar> = emptyList(),
    val rank: String = "B",
    val spokenWordsSummary: List<String> = emptyList(),
    val activeHandMode: String = "IDLE",
    val handModeLabel: String = "👆 比枪发声连射 · 🖐️ 右掌词卡重炮 · ✊ 右拳引力 · 🙌 双掌大招",
    val wordCards: List<AgentWordCardUi> = emptyList(),
    val nextCardRefillSec: Float = 0f,
    val floatingAmmoCount: Int = 0,
    val leftWeaponName: String = "🔫手枪",
    val leftAmmo: Int = 12,
    val leftAmmoMax: Int = 12,
    val leftReloading: Boolean = false,
    val rightWeaponName: String = "🔫手枪",
    val rightAmmo: Int = 12,
    val rightAmmoMax: Int = 12,
    val rightReloading: Boolean = false,
    val kamehamehaPhrase: String = "",
    val kamehamehaPhraseMeaning: String = "",
    val kamehamehaCooldownSec: Float = 0f,
    val kamehamehaEnergy: Int = 12,
    val kamehamehaEnergyMax: Int = 12,
    val kamehamehaFiringSec: Float = 0f,
    val powerWord: String = "THUNDER",
    val powerWordMeaning: String = "雷鸣",
    val statusBanner: String = "🌀 传送门即将开启！比枪说话连射 · 右手张掌念词卡 · 双掌合拢放龟派气功",
    val gameOver: Boolean = false,
    val damagedWords: List<WordEntry> = emptyList(),
)

/**
 * Lifecycle phases of a Voice Defense run.
 */
enum class VoiceDefensePhase {
    READY,
    PLAYING,
    WAVE_CLEAR,
    GAME_OVER,
}

/**
 * Live reactive HUD telemetry for the Voice Defense 3-lane MR mini-game.
 */
data class VoiceDefenseHudState(
    val phase: VoiceDefensePhase = VoiceDefensePhase.READY,
    val difficulty: VoiceDefenseDifficulty = VoiceDefenseDifficulty.STANDARD,
    val theme: VoiceDefenseTheme = VoiceDefenseTheme.WESTERN_TOY,
    val lives: Int = 3,
    val maxLives: Int = 3,
    val wave: Int = 1,
    val score: Int = 0,
    val bestScore: Int = 0,
    val bestWave: Int = 0,
    val isNewRecord: Boolean = false,
    val combo: Int = 0,
    val maxCombo: Int = 0,
    val defeatedCount: Int = 0,
    val activeEnemyCount: Int = 0,
    val lockedEnemyWord: String = "",
    val lockedEnemyMeaningZh: String = "",
    val lockedEnemyHint: String = "",
    val lockedEnemyLaneLabel: String = "",
    val micActive: Boolean = false,
    val eyeAimActive: Boolean = false,
    val liveRms: Float = 0f,
    val liveScale: Float = 1.0f,
    val lastSpokenText: String = "",
    val lastSpokenScale: Float = 1.0f,
    val statusBanner: String = "大声读出使魔下方的英文单词，口吐 3D 单词将其凌空击碎",
    val damagedWords: List<WordEntry> = emptyList(),
    val isCountingDown: Boolean = false,
    val countdownNumber: Int = 0,
    val gameKind: WordGameKind = WordGameKind.DEFENSE,
    val duelEnemyId: String = "",
    val duelEnemyName: String = "",
    val duelEnemyHp: Int = 0,
    val duelEnemyMaxHp: Int = 0,
    val duelIsBoss: Boolean = false,
    val duelPromptZh: String = "",
    val duelHintText: String = "",
    val duelTurnTimeLeftSec: Float = 0f,
    val duelTurnDurationSec: Float = 10f,
    val duelPlayerHp: Int = 100,
    val duelPlayerMaxHp: Int = 100,
    val duelOrbsCleared: Int = 0,
    val duelOrbsTotal: Int = 5,
    val duelAllClearStreak: Int = 0,
    val duelCharacterTitle: String = "",
    val duelPhaseTag: String = "",
    val duelSubtitleText: String = "",
)

/**
 * Single immutable reactive UI state shared by the Spatial Stage and all 2D Windows.
 */
data class EchoLociUiState(
    val isLoaded: Boolean = false,
    val screen: AppScreen = AppScreen.WELCOME_FIRST,
    val returnScreenForBook: AppScreen = AppScreen.HOME,
    val books: List<WordPackMeta> = emptyList(),
    val allWordsById: Map<String, WordEntry> = emptyMap(),
    val wordsByBook: Map<String, List<WordEntry>> = emptyMap(),
    val cocoObjects: List<CocoObjectMapping> = emptyList(),
    val cardsById: Map<String, FsrsCardState> = emptyMap(),
    val memoryAnchors: List<MemoryAnchorRecord> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val bookSelectLanguage: Language = Language.EN,
    val focusedBookIdInSelector: String = "en_cet4",
    val sessionConfig: SessionConfig = SessionConfig(),
    val sessionQueueIds: List<String> = emptyList(),
    val sessionCursor: Int = 0,
    val shadowingPhase: ShadowingPhase = ShadowingPhase.IDLE,
    val isShadowingPaused: Boolean = false,
    val isStayingOnWord: Boolean = false,
    val autoAdvanceCountdownSec: Int? = null,
    val shadowingTransitionDirection: Int = 0,
    val shadowingTransitionSeq: Long = 0L,
    val pendingPinWordId: String? = null,
    val pendingPinResumesShadowing: Boolean = false,
    val pendingPinRoom: PalaceRoom = PalaceRoom.HOME_MR,
    val activeWordDetail: ActiveWordDetail? = null,
    val palaceActionBarWordId: String? = null,
    val openBookPageIndex: Int = 0,
    val openBookBrowseMode: BookBrowseMode = BookBrowseMode.BOOK_3D,
    val openBookBookmarkTab: BookBookmarkTab = BookBookmarkTab.UNIT,
    val openBookSelectedGroup: String = "Unit 1",
    val selectedBookRowWordId: String? = null,
    val wordBookOpenRequestSeq: Long = 0L,
    val activeDetectedCocoLabel: String? = null,
    val visionWordDetailOpenSeq: Long = 0L,
    val visionUseLiveCamera: Boolean = true,
    val visionPipelineReady: Boolean = false,
    val visionBackendStatus: String = "正在初始化空间视觉与识别模型…",
    val visionLiveDetectionsCount: Int = 0,
    val visionDetectedLabels: List<String> = emptyList(),
    val voiceCannonStatus: String = "点击下方体验或开口说话",
    val voiceCannonMicActive: Boolean = false,
    val voiceCannonLiveRms: Float = 0f,
    val voiceCannonLiveScale: Float = 1.0f,
    val voiceCannonLastText: String = "",
    val voiceCannonLastScale: Float = 1.0f,
    val voiceCannonLaunchedCount: Int = 0,
    val voiceCannonEyeAimActive: Boolean = false,
    val voiceCannonRoomSurfaceCount: Int = 0,
    val voiceCannonRoomMeshCount: Int = 0,
    val voiceCannonFireRequestSeq: Long = 0L,
    val voiceCannonFireRequestScale: Float = 1.5f,
    val voiceCannonClearRequestSeq: Long = 0L,
    val voiceDefenseHud: VoiceDefenseHudState = VoiceDefenseHudState(),
    val voiceDefenseStartSeq: Long = 0L,
    val voiceDefenseSampleFireSeq: Long = 0L,
    val voiceDefenseSampleFireScale: Float = 1.25f,
    val voiceDefenseHintSeq: Long = 0L,
    val voiceDefenseRecenterSeq: Long = 0L,
    val voiceDefenseReturnReadySeq: Long = 0L,
    val latestMindAbsorbEvent: MindAbsorbEvent? = null,
    val studySessionCompletedSeq: Long = 0L,
    val toastMessage: String? = null,
    val quizState: QuizSessionState = QuizSessionState(),
    val activeWindowContextOpen: Boolean = false,
    val activeWordListSection: WordListSection = WordListSection.ACTIVE_BOOK,
    val activeWordListSubTab: Int = 0,
    val inspectedListWordId: String? = null,
    val wordListGroupPickerActive: Boolean = false,
    val previewedWordListGroup: WordListGroupPreview? = null,
    val studyShowLeftList: Boolean = false,
    val isSlowPlayback: Boolean = false,
    val wrongWordIds: Set<String> = emptySet(),
    val classicCheckState: ClassicCheckState? = null,
    val classicWordsSinceCheck: Int = 0,
    val brainwashLoopRemaining: Int = 0,
    val availableVoices: List<VoicePackInfo> = emptyList(),
    val immersiveReturnScreen: AppScreen = AppScreen.HOME,
    val palaceViewMode: PalaceViewMode = PalaceViewMode.HUB,
    val objectVisionInPlay: Boolean = false,
    val voiceCannonInPlay: Boolean = false,
    val voiceDefenseInPlay: Boolean = false,
    val voiceDefenseStagePickerOpen: Boolean = false,
    val selectedWordGameKind: WordGameKind = WordGameKind.DUEL,
    val selectedDuelStartStage: Int = 1,
    val magicPlayKind: MagicPlayKind = MagicPlayKind.HUB,
    val voiceCannonBuoyancyEnabled: Boolean = false,
    val voiceCannonShowSpatialMesh: Boolean = true,
    val voiceCannonBalloonRequestSeq: Long = 0L,
    val voiceCannonToyRequestSeq: Long = 0L,
    val voiceAgentHud: VoiceAgentHudState = VoiceAgentHudState(),
    val voiceAgentRestartSeq: Long = 0L,
    val voiceAgentRecenterSeq: Long = 0L,
    val voiceAgentPauseToggleSeq: Long = 0L,
) {
    /**
     * Metadata for the currently selected vocabulary book.
     */
    val currentBookMeta: WordPackMeta?
        get() = books.firstOrNull { it.bookId == settings.selectedBookId } ?: books.firstOrNull()

    /**
     * Ordered vocabulary list for the currently selected book.
     */
    val currentBookWords: List<WordEntry>
        get() = wordsByBook[settings.selectedBookId].orEmpty()

    /**
     * Memory palace anchors strictly belonging to the currently selected vocabulary book.
     */
    val currentBookMemoryAnchors: List<MemoryAnchorRecord>
        get() = memoryAnchors.filter { it.resolvedBookId() == settings.selectedBookId }

    /**
     * Memory palace anchors belonging to both the active book and the currently selected room.
     */
    val currentRoomMemoryAnchors: List<MemoryAnchorRecord>
        get() = anchorsForCurrentBookInRoom(settings.activePalaceRoom)

    /**
     * Returns anchors in the currently selected vocabulary book placed inside [room].
     */
    fun anchorsForCurrentBookInRoom(room: PalaceRoom): List<MemoryAnchorRecord> =
        currentBookMemoryAnchors.filter { it.resolvedRoomId() == room.roomId }

    /**
     * Currently active word entry in the shadowing study session, or `null` if none.
     */
    val currentShadowingWord: WordEntry?
        get() = sessionQueueIds.getOrNull(sessionCursor)?.let { allWordsById[it] }

    /**
     * Returns `true` strictly for the modes that run in Full Immersive Stage:
     * 1. Memory Palace ([AppScreen.MEMORY_PALACE])
     * 2. Object Vision ([AppScreen.OBJECT_VISION])
     * 3. Immersive virtual-room Shadowing Study ([AppScreen.SHADOWING_STUDY] with a virtual room theme)
     * 4. Voice Cannon mini-game ([AppScreen.VOICE_CANNON])
     * 5. Voice Defense mini-game ([AppScreen.VOICE_DEFENSE])
     *
     * All other states run in Shared Space inside Volumetric / Planar WindowContainers.
     */
    fun requiresFullImmersionStage(): Boolean = when (screen) {
        AppScreen.MEMORY_PALACE -> palaceViewMode != PalaceViewMode.HUB
        AppScreen.OBJECT_VISION -> objectVisionInPlay
        AppScreen.VOICE_CANNON -> voiceCannonInPlay
        AppScreen.VOICE_DEFENSE -> voiceDefenseInPlay || voiceDefenseHud.phase != VoiceDefensePhase.READY || voiceDefenseHud.isCountingDown
        AppScreen.SHADOWING_STUDY -> settings.shadowingEnvironment.isImmersiveVirtual
        else -> false
    }
}
