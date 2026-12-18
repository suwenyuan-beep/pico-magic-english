package com.echoloci.spatial.state

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.ForecastDay
import com.echoloci.fsrs.FsrsCardState
import com.echoloci.fsrs.FsrsScheduler
import com.echoloci.fsrs.Rating
import com.echoloci.fsrs.SessionConfig
import com.echoloci.fsrs.SpreadPage
import com.echoloci.fsrs.StudyQueueBuilder
import com.echoloci.fsrs.StudyScope
import com.echoloci.spatial.audio.EchoAudioEngine
import com.echoloci.spatial.audio.ShadowingEngine
import com.echoloci.spatial.data.LocalStateStore
import com.echoloci.spatial.data.PersistedAppState
import com.echoloci.spatial.data.VocabRepository
import com.echoloci.spatial.model.ActiveWordDetail
import com.echoloci.spatial.model.AppScreen
import com.echoloci.spatial.model.AutoAdvanceMode
import com.echoloci.spatial.model.BookBookmarkTab
import com.echoloci.spatial.model.BookBrowseMode
import com.echoloci.spatial.model.ClassicCheckState
import com.echoloci.spatial.model.CocoObjectMapping
import com.echoloci.spatial.model.EchoLociUiState
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.MemoryAnchorRecord
import com.echoloci.spatial.model.MindAbsorbEvent
import com.echoloci.spatial.model.MyVocabMode
import com.echoloci.spatial.model.PalaceNoteColor
import com.echoloci.spatial.model.PalaceNoteStyle
import com.echoloci.spatial.model.PalaceRoom
import com.echoloci.spatial.model.PalaceViewMode
import com.echoloci.spatial.model.QuizCountOption
import com.echoloci.spatial.model.QuizMode
import com.echoloci.spatial.model.QuizQuestion
import com.echoloci.spatial.model.QuizScope
import com.echoloci.spatial.model.QuizSessionState
import com.echoloci.spatial.model.ShadowingFontStyle
import com.echoloci.spatial.model.ShadowingPhase
import com.echoloci.spatial.model.ShadowingTextColor
import com.echoloci.spatial.model.ShadowingTextDisplayMode
import com.echoloci.spatial.model.StudyEnvironment
import com.echoloci.spatial.model.MagicPlayKind
import com.echoloci.spatial.model.UserSettings
import com.echoloci.spatial.model.VoiceAgentHudState
import com.echoloci.spatial.model.VoiceCannonLaunchMode
import com.echoloci.spatial.model.VoiceDefenseHudState
import com.echoloci.spatial.model.VoiceDefenseDifficulty
import com.echoloci.spatial.model.VoiceDefenseTheme
import com.echoloci.spatial.model.WordGameKind
import com.echoloci.spatial.model.WordDetailSource
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.model.WordLearningStatus
import com.echoloci.spatial.model.WordListGroupPreview
import com.echoloci.spatial.model.WordListSection
import com.echoloci.spatial.model.WordPackMeta
import com.echoloci.spatial.model.normalizeReviewGroupSize
import com.echoloci.spatial.model.normalizeStudyGroupSize
import com.echoloci.spatial.model.resolveWordStatus
import com.pico.spatial.core.ecs.Entity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Process-wide singleton holder ensuring the Spatial Stage and all 2D Windows share
 * a single reactive [EchoLociStore] instance.
 */
object EchoLociAppRuntime {

    @Volatile
    private var instance: EchoLociStore? = null

    /**
     * Returns the shared [EchoLociStore], creating it safely using [context]'s application context.
     */
    fun getOrCreate(context: Context): EchoLociStore {
        val existing = instance
        if (existing != null) return existing
        return synchronized(this) {
            instance ?: EchoLociStore(context.applicationContext).also { created ->
                instance = created
            }
        }
    }
}

/**
 * Central reactive state, FSRS scheduling, quiz, memory palace, and shadowing controller for EchoLoci.
 */
class EchoLociStore(private val appContext: Context) {

    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateLock = Any()

    private val vocabRepository = VocabRepository(appContext)
    private val localStateStore = LocalStateStore(appContext)
    private val scheduler = FsrsScheduler()

    val audioEngine: EchoAudioEngine = EchoAudioEngine(appContext)

    private val _state = MutableStateFlow(EchoLociUiState())
    val state: StateFlow<EchoLociUiState> = _state.asStateFlow()

    /**
     * High-frequency mic loudness stream isolated from [state] so 15Hz waveform updates never
     * trigger full-window Compose recomposition during Voice Cannon 3D physics.
     */
    data class VoiceCannonLiveTelemetry(
        val rms: Float = 0f,
        val scale: Float = 1.0f,
        val launchedCount: Int = 0,
        val lastRapidLetter: String = "",
        val lastRapidScale: Float = 1.0f,
    )

    private val _voiceCannonTelemetry = MutableStateFlow(VoiceCannonLiveTelemetry())
    val voiceCannonTelemetry: StateFlow<VoiceCannonLiveTelemetry> = _voiceCannonTelemetry.asStateFlow()

    private val _mainWindowOpen = MutableStateFlow(true)
    val mainWindowOpen: StateFlow<Boolean> = _mainWindowOpen.asStateFlow()

    fun setMainWindowOpen(open: Boolean) {
        _mainWindowOpen.value = open
    }

    private val _companionWindowOpen = MutableStateFlow(false)
    val companionWindowOpen: StateFlow<Boolean> = _companionWindowOpen.asStateFlow()

    private val _companionWindowCloseSeq = MutableStateFlow(0L)
    val companionWindowCloseSeq: StateFlow<Long> = _companionWindowCloseSeq.asStateFlow()

    @Volatile
    private var companionHiddenForMiniGame: Boolean = false

    fun setCompanionHiddenForMiniGame(hidden: Boolean) {
        companionHiddenForMiniGame = hidden
    }

    fun consumeCompanionHiddenForMiniGame(): Boolean {
        val wasHidden = companionHiddenForMiniGame
        companionHiddenForMiniGame = false
        return wasHidden
    }

    fun setCompanionWindowOpen(open: Boolean) {
        _companionWindowOpen.value = open
        if (!open) {
            stopCompanionSpeechAndResumeStudy()
        }
    }

    fun requestCloseCompanionWindow() {
        _companionWindowCloseSeq.value += 1L
        _companionWindowOpen.value = false
        stopCompanionSpeechAndResumeStudy()
    }

    private val mindAbsorbSeq = AtomicLong(0L)
    private val shadowingTransitionCounter = AtomicLong(0L)
    private val quizMissCounts = ConcurrentHashMap<String, Int>()
    private val persistChannel = Channel<PersistedAppState>(Channel.CONFLATED)

    @Volatile
    private var autoAdvanceJob: Job? = null

    @Volatile
    private var brainwashJob: Job? = null

    private val companionTtsLock = Any()
    @Volatile
    private var companionTts: TextToSpeech? = null
    @Volatile
    private var companionMediaPlayer: MediaPlayer? = null
    @Volatile
    private var companionTtsReady: Boolean = false
    @Volatile
    private var pendingCompanionSpeech: String? = null
    @Volatile
    private var companionPausedStudy: Boolean = false
    @Volatile
    private var companionResumeJob: Job? = null

    private val shadowingEngine: ShadowingEngine = ShadowingEngine(
        audioEngine = audioEngine,
        scope = storeScope,
        wordProvider = { _state.value.currentShadowingWord },
        nextWordProvider = {
            val s = _state.value
            s.sessionQueueIds.getOrNull(s.sessionCursor + 1)?.let { s.allWordsById[it] }
        },
        pauseSecondsProvider = { _state.value.settings.pauseSeconds },
        playbackSpeedProvider = {
            val s = _state.value
            val factor = if (s.isSlowPlayback) 0.72f else 1.0f
            (s.settings.playbackSpeed * factor).coerceIn(0.5f, 2.0f)
        },
        isStayingProvider = { _state.value.isStayingOnWord },
        enableChineseReadingProvider = { _state.value.settings.enableChineseReading },
        wordRepeatCountProvider = { _state.value.settings.wordRepeatCount },
        enableExampleReadingProvider = { _state.value.settings.enableExampleReading },
        exampleRepeatCountProvider = { _state.value.settings.exampleRepeatCount },
        enableDualVoiceAlternationProvider = { _state.value.settings.enableDualVoiceAlternation },
        onPhaseChanged = { phase ->
            _state.update { current ->
                current.copy(shadowingPhase = phase)
            }
        },
        onWordCycleCompleted = { completedWord ->
            handleShadowingCycleCompleted(completedWord)
        }
    )

    init {
        startPersistenceLoop()
        loadInitialData()
    }

    private fun startPersistenceLoop() {
        storeScope.launch(Dispatchers.IO) {
            for (snapshot in persistChannel) {
                localStateStore.save(snapshot)
            }
        }
    }

    private fun loadInitialData() {
        storeScope.launch {
            val metasDeferred = async(Dispatchers.IO) { vocabRepository.loadBookMetas() }
            val cocoDeferred = async(Dispatchers.IO) { vocabRepository.loadCocoObjects() }
            val persistedDeferred = async(Dispatchers.IO) { localStateStore.load() }

            val metas = metasDeferred.await()
            val cocoObjects = cocoDeferred.await()
            val persisted = persistedDeferred.await()

            val resolvedBook = metas.firstOrNull { it.bookId == persisted.settings.selectedBookId }
                ?: metas.firstOrNull { it.bookId == "en_cet4" }
                ?: metas.firstOrNull()

            val initialWordsByBook = LinkedHashMap<String, List<WordEntry>>(metas.size)
            val initialAllWordsById = LinkedHashMap<String, WordEntry>(8192)
            val finalMetas = ArrayList<WordPackMeta>(metas)

            if (resolvedBook != null) {
                val (loadedMeta, loadedWords) = withContext(Dispatchers.IO) {
                    vocabRepository.loadBook(resolvedBook)
                }
                val idx = finalMetas.indexOfFirst { it.bookId == loadedMeta.bookId }
                if (idx >= 0) finalMetas[idx] = loadedMeta
                initialWordsByBook[loadedMeta.bookId] = loadedWords
                for (entry in loadedWords) {
                    initialAllWordsById[entry.id] = entry
                }
            }

            val mergedCards = LinkedHashMap<String, FsrsCardState>(
                persisted.cardsById.size + initialAllWordsById.size
            )
            mergedCards.putAll(persisted.cardsById)
            for (entry in initialAllWordsById.values) {
                if (!mergedCards.containsKey(entry.id)) {
                    mergedCards[entry.id] = FsrsCardState(
                        wordId = entry.id,
                        isKeyWord = false
                    )
                }
            }

            val fallbackBookId = resolvedBook?.bookId ?: persisted.settings.selectedBookId
            val validAnchors = persisted.memoryAnchors
                .filterNot { isObjectVisionWord(it.wordId) }
                .map { anchor ->
                    val resolved = anchor.resolvedBookId().ifBlank { fallbackBookId }
                    if (anchor.bookId == resolved) anchor else anchor.copy(bookId = resolved)
                }
                .toMutableList()
            for (anchor in validAnchors) {
                val card = mergedCards[anchor.wordId]
                if (card != null && (!card.inMemoryPalace || !card.isKeyWord)) {
                    mergedCards[anchor.wordId] = card.copy(
                        inMemoryPalace = true,
                        isKeyWord = true,
                    )
                }
            }

            // Fresh-install demo preset: deterministically favorite 50 fixed words per book and
            // pre-summon 20 varied (color + 2D/3D) Memory Palace cards for immediate showcase.
            val isFreshNewUser = validAnchors.isEmpty() && persisted.cardsById.values.none { it.isKeyWord }
            shouldSeedDemoBooksOnFreshInstall = isFreshNewUser
            var seededInitialBook = false
            if (isFreshNewUser && resolvedBook != null) {
                val initialWords = initialWordsByBook[resolvedBook.bookId].orEmpty()
                if (initialWords.isNotEmpty()) {
                    applyDemoPalaceSeedForBook(
                        bookId = resolvedBook.bookId,
                        words = initialWords,
                        cardsMap = mergedCards,
                        anchorsList = validAnchors,
                    )
                    seededInitialBook = true
                }
            }

            val rolloverSettings = normalizeSettingsForToday(
                settings = persisted.settings.copy(
                    selectedBookId = resolvedBook?.bookId ?: persisted.settings.selectedBookId,
                    selectedLanguage = resolvedBook?.language ?: persisted.settings.selectedLanguage
                )
            )

            val initialScreen = if (rolloverSettings.hasCompletedOnboarding) {
                AppScreen.WELCOME_BACK
            } else {
                AppScreen.WELCOME_FIRST
            }

            audioEngine.setSpatialSpeechEnabled(rolloverSettings.enableSpatialSpeech)
            audioEngine.setSelectedVoiceIds(
                enVoiceId = rolloverSettings.selectedEnVoiceId,
                zhVoiceId = rolloverSettings.selectedZhVoiceId,
            )
            val discoveredVoices = audioEngine.getAvailableVoices()

            val initialSnapshot = synchronized(stateLock) {
                val cur = _state.value
                val resolvedScreen = if (cur.screen == AppScreen.WELCOME_FIRST) {
                    initialScreen
                } else {
                    cur.screen
                }
                _state.value = cur.copy(
                    isLoaded = true,
                    screen = resolvedScreen,
                    returnScreenForBook = AppScreen.HOME,
                    books = finalMetas,
                    allWordsById = initialAllWordsById,
                    wordsByBook = initialWordsByBook,
                    cocoObjects = cocoObjects,
                    cardsById = mergedCards,
                    memoryAnchors = validAnchors,
                    wrongWordIds = persisted.wrongWordIds,
                    settings = rolloverSettings,
                    bookSelectLanguage = rolloverSettings.selectedLanguage,
                    focusedBookIdInSelector = rolloverSettings.selectedBookId,
                    availableVoices = discoveredVoices,
                )
                if (seededInitialBook) snapshotOf(_state.value) else null
            }
            if (initialSnapshot != null) {
                enqueuePersist(initialSnapshot)
            }

            // Preload remaining 5 vocabulary books smoothly in background without blocking startup.
            for (meta in finalMetas) {
                if (meta.bookId != resolvedBook?.bookId) {
                    preloadSingleBook(meta)
                }
            }
        }
    }

    @Volatile
    private var shouldSeedDemoBooksOnFreshInstall: Boolean = false

    private fun applyDemoPalaceSeedForBook(
        bookId: String,
        words: List<WordEntry>,
        cardsMap: MutableMap<String, FsrsCardState>,
        anchorsList: MutableList<MemoryAnchorRecord>,
    ) {
        if (words.isEmpty()) return
        val hasExistingAnchors = anchorsList.any { it.resolvedBookId() == bookId }
        if (hasExistingAnchors) return

        val rng = kotlin.random.Random(bookId.hashCode().toLong() * 31L + 20260618L)
        val picked50 = words.shuffled(rng).take(50)
        val nowMs = System.currentTimeMillis()
        for (entry in picked50) {
            val prev = cardsMap[entry.id] ?: FsrsCardState(wordId = entry.id)
            cardsMap[entry.id] = prev.copy(isKeyWord = true)
        }

        val allColors = PalaceNoteColor.entries
        val colorOffset = (bookId.hashCode() and 0x7FFFFFFF) % allColors.size
        val summoned20 = picked50.take(20)
        summoned20.forEachIndexed { idx, entry ->
            val prev = cardsMap[entry.id] ?: FsrsCardState(wordId = entry.id)
            cardsMap[entry.id] = prev.copy(isKeyWord = true, inMemoryPalace = true)

            val isUpperRow = idx < 10
            val col = if (isUpperRow) idx else idx - 10
            val azDeg = if (isUpperRow) {
                -72f + col * 16f
            } else {
                -64f + col * 14.2f
            }
            val azRad = Math.toRadians(azDeg.toDouble())
            val radius = if (isUpperRow) {
                if (col % 2 == 0) 1.84f else 1.96f
            } else {
                if (col % 2 == 0) 1.70f else 1.82f
            }
            val x = (kotlin.math.sin(azRad) * radius).toFloat()
            val z = (-kotlin.math.cos(azRad) * radius).toFloat()
            val y = if (isUpperRow) 1.66f else 1.16f

            // Interleave 3D word cards and 2D flat cards with varied theme colors
            val noteStyle = if (idx % 2 == 0) {
                PalaceNoteStyle.PURE_WORD
            } else {
                PalaceNoteStyle.FLOATING_CAPSULE
            }
            val noteColor = allColors[(idx + (idx / allColors.size) + colorOffset) % allColors.size]

            anchorsList.add(
                MemoryAnchorRecord(
                    wordId = entry.id,
                    anchorUuid = "demo_${bookId}_${entry.id}",
                    label = "灵感墙面",
                    x = x,
                    y = y,
                    z = z,
                    placedAtMs = nowMs + idx,
                    bookId = bookId,
                    roomId = PalaceRoom.HOME_MR.roomId,
                    noteStyle = noteStyle,
                    noteColor = noteColor,
                    isWallPinned = true,
                ),
            )
        }
    }

    private suspend fun preloadSingleBook(meta: WordPackMeta) {
        val alreadyLoaded = synchronized(stateLock) {
            _state.value.wordsByBook.containsKey(meta.bookId)
        }
        if (alreadyLoaded) return
        val (loadedMeta, loadedWords) = withContext(Dispatchers.IO) {
            vocabRepository.loadBook(meta)
        }
        val persistSnapshot = synchronized(stateLock) {
            val cur = _state.value
            if (cur.wordsByBook.containsKey(loadedMeta.bookId)) return@synchronized null
            val nextBooks = cur.books.map { if (it.bookId == loadedMeta.bookId) loadedMeta else it }
            val nextWordsByBook = LinkedHashMap<String, List<WordEntry>>(cur.wordsByBook.size + 1).apply {
                putAll(cur.wordsByBook)
                put(loadedMeta.bookId, loadedWords)
            }
            val nextAllById = LinkedHashMap<String, WordEntry>(cur.allWordsById.size + loadedWords.size).apply {
                putAll(cur.allWordsById)
                for (entry in loadedWords) {
                    put(entry.id, entry)
                }
            }
            val nextCards = LinkedHashMap<String, FsrsCardState>(cur.cardsById.size + loadedWords.size).apply {
                putAll(cur.cardsById)
                for (entry in loadedWords) {
                    if (!containsKey(entry.id)) {
                        put(entry.id, FsrsCardState(wordId = entry.id, isKeyWord = false))
                    }
                }
            }
            val nextAnchors = cur.memoryAnchors.toMutableList()
            var seeded = false
            if (shouldSeedDemoBooksOnFreshInstall) {
                val beforeCount = nextAnchors.size
                applyDemoPalaceSeedForBook(
                    bookId = loadedMeta.bookId,
                    words = loadedWords,
                    cardsMap = nextCards,
                    anchorsList = nextAnchors,
                )
                seeded = nextAnchors.size > beforeCount
            }
            _state.value = cur.copy(
                books = nextBooks,
                wordsByBook = nextWordsByBook,
                allWordsById = nextAllById,
                cardsById = nextCards,
                memoryAnchors = nextAnchors,
            )
            if (seeded) snapshotOf(_state.value) else null
        }
        if (persistSnapshot != null) {
            enqueuePersist(persistSnapshot)
        }
    }

    fun ensureBookLoadedAsync(bookId: String) {
        val targetMeta = synchronized(stateLock) {
            val cur = _state.value
            if (cur.wordsByBook.containsKey(bookId)) null
            else cur.books.firstOrNull { it.bookId == bookId }
        } ?: return
        storeScope.launch {
            preloadSingleBook(targetMeta)
        }
    }

    /**
     * Advances from first-launch welcome into the 3D book selector.
     */
    fun completeWelcomeStart() {
        synchronized(stateLock) {
            _state.update { cur ->
                cur.copy(
                    screen = AppScreen.BOOK_SELECT,
                    bookSelectLanguage = cur.settings.selectedLanguage,
                    focusedBookIdInSelector = cur.settings.selectedBookId
                )
            }
        }
    }

    /**
     * Enters the Home dashboard after the welcome-back greeting.
     */
    fun finishWelcomeBack() {
        synchronized(stateLock) {
            _state.update { it.copy(screen = AppScreen.HOME) }
        }
    }

    /**
     * Returns to the first-time onboarding flow.
     */
    fun restartOnboardingWelcome() {
        stopShadowingInternal()
        synchronized(stateLock) {
            _state.update { it.copy(screen = AppScreen.WELCOME_FIRST) }
        }
    }

    /**
     * Focuses a specific book pedestal inside the 3D book selector.
     */
    fun focusBookInSelector(bookId: String) {
        synchronized(stateLock) {
            _state.update { cur ->
                val book = cur.books.firstOrNull { it.bookId == bookId } ?: return@update cur
                cur.copy(
                    focusedBookIdInSelector = book.bookId,
                    bookSelectLanguage = book.language
                )
            }
        }
    }

    /**
     * Switches the language tab in the 3D book selector and aligns the focused book.
     */
    fun switchBookSelectorLanguage(lang: Language) {
        synchronized(stateLock) {
            _state.update { cur ->
                val currentFocused = cur.books.firstOrNull { it.bookId == cur.focusedBookIdInSelector }
                val nextFocused = if (currentFocused?.language == lang) {
                    currentFocused.bookId
                } else {
                    cur.books.firstOrNull { it.language == lang }?.bookId ?: cur.focusedBookIdInSelector
                }
                cur.copy(
                    bookSelectLanguage = lang,
                    focusedBookIdInSelector = nextFocused
                )
            }
        }
    }

    /**
     * Confirms book selection, marks onboarding complete, persists settings, and directly opens
     * the Home dashboard ([AppScreen.HOME]) so the user sees the main spatial hub and 3D book.
     */
    fun confirmBookSelection(bookId: String) {
        val (snapshot, chosenId) = synchronized(stateLock) {
            val cur = _state.value
            val chosen = cur.books.firstOrNull { it.bookId == bookId }
                ?: cur.books.firstOrNull { it.bookId == cur.focusedBookIdInSelector }
                ?: cur.books.firstOrNull()
                ?: return

            val updatedSettings = cur.settings.copy(
                selectedBookId = chosen.bookId,
                selectedLanguage = chosen.language,
                hasCompletedOnboarding = true
            )
            _state.value = cur.copy(
                settings = updatedSettings,
                bookSelectLanguage = chosen.language,
                focusedBookIdInSelector = chosen.bookId,
                returnScreenForBook = AppScreen.HOME,
                screen = AppScreen.HOME,
                openBookBrowseMode = BookBrowseMode.BOOK_3D,
                openBookBookmarkTab = BookBookmarkTab.UNIT,
                openBookPageIndex = 0,
                openBookSelectedGroup = "Unit 1",
                selectedBookRowWordId = null,
                pendingPinWordId = null,
                pendingPinResumesShadowing = false,
                activeWordDetail = null,
            )
            snapshotOf(_state.value) to chosen.bookId
        }
        ensureBookLoadedAsync(chosenId)
        enqueuePersist(snapshot)
    }

    /**
     * Switches the active vocabulary book directly from the Home screen.
     */
    fun quickSwitchBook(bookId: String) {
        stopShadowingInternal()
        val (snapshot, chosenId) = synchronized(stateLock) {
            val cur = _state.value
            val chosen = cur.books.firstOrNull { it.bookId == bookId } ?: return
            val updatedSettings = cur.settings.copy(
                selectedBookId = chosen.bookId,
                selectedLanguage = chosen.language
            )
            _state.value = cur.copy(
                settings = updatedSettings,
                bookSelectLanguage = chosen.language,
                focusedBookIdInSelector = chosen.bookId,
                openBookPageIndex = 0,
                openBookSelectedGroup = "Unit 1",
                selectedBookRowWordId = null,
                pendingPinWordId = null,
                pendingPinResumesShadowing = false,
                activeWordDetail = null,
            )
            snapshotOf(_state.value) to chosen.bookId
        }
        ensureBookLoadedAsync(chosenId)
        enqueuePersist(snapshot)
    }

    /**
     * Opens the study session configuration screen.
     */
    fun openSessionSetup() {
        stopShadowingInternal()
        synchronized(stateLock) {
            _state.update {
                it.copy(
                    screen = AppScreen.SESSION_SETUP,
                    activeWordDetail = null,
                )
            }
        }
    }

    private fun isImmersiveFourScreen(s: AppScreen): Boolean =
        s == AppScreen.OBJECT_VISION ||
            s == AppScreen.VOICE_CANNON ||
            s == AppScreen.VOICE_DEFENSE ||
            s == AppScreen.MEMORY_PALACE

    /**
     * Returns from any of the 4 immersive modes directly back to the Home screen (`AppScreen.HOME`).
     */
    fun returnFromImmersive() {
        _state.update {
            it.copy(
                voiceCannonInPlay = false,
                voiceDefenseInPlay = false,
                voiceDefenseStagePickerOpen = false,
                magicPlayKind = MagicPlayKind.HUB,
                objectVisionInPlay = false,
                palaceViewMode = PalaceViewMode.HUB,
            )
        }
        navigateTo(AppScreen.HOME)
    }

    /**
     * Enters full-space MR 1V1 Voice Defense mode (opening its stage-select overlay inside immersive space).
     */
    fun startVoiceDefenseSession() {
        _state.update { cur ->
            if (cur.screen == AppScreen.VOICE_DEFENSE) {
                // Open the 13-stage selector directly inside the Main Planar window before entering full-space stage
                cur.copy(
                    voiceDefenseStagePickerOpen = true,
                    voiceDefenseInPlay = false,
                )
            } else {
                cur
            }
        }
    }

    /**
     * Launches directly from the Main Planar 13-stage selector into Full-Space MR 1v1 Duel
     * and immediately starts the 2D SAO `3 -> 2 -> 1 -> DUEL!` countdown.
     */
    fun startVoiceDefenseFromStagePicker() {
        _state.update { cur ->
            cur.copy(
                voiceDefenseStagePickerOpen = false,
                voiceDefenseInPlay = true,
                voiceDefenseStartSeq = cur.voiceDefenseStartSeq + 1L,
                voiceDefenseHud = cur.voiceDefenseHud.copy(
                    isCountingDown = true,
                    countdownNumber = 3,
                ),
            )
        }
    }

    /**
     * Enters full-space MR Object Vision mode from its 2nd-level preparation page.
     */
    fun startObjectVisionSession() {
        _state.update { cur ->
            if (cur.screen == AppScreen.OBJECT_VISION) {
                cur.copy(objectVisionInPlay = true)
            } else {
                cur
            }
        }
    }

    /**
     * Navigates directly to [screen], stopping any active shadowing playback if leaving study mode.
     */
    fun navigateTo(screen: AppScreen) {
        if (screen != AppScreen.SHADOWING_STUDY) {
            stopShadowingInternal()
        }
        val snapshotToPersist = synchronized(stateLock) {
            val cur = _state.value
            val nextReturnScreen = if (isImmersiveFourScreen(screen) && !isImmersiveFourScreen(cur.screen)) {
                cur.screen
            } else {
                cur.immersiveReturnScreen
            }
            val nextSettings = if (screen == AppScreen.VOICE_DEFENSE) {
                val selectedDiff = cur.settings.voiceDefenseDifficulty
                cur.settings.copy(
                    voiceDefenseDifficulty = selectedDiff,
                    voiceDefenseTheme = selectedDiff.theme,
                )
            } else {
                cur.settings
            }
            val nextDefenseHud = if (screen == AppScreen.VOICE_DEFENSE) {
                val diff = nextSettings.voiceDefenseDifficulty
                VoiceDefenseHudState(
                    phase = com.echoloci.spatial.model.VoiceDefensePhase.READY,
                    difficulty = diff,
                    theme = diff.theme,
                    lives = if (cur.selectedWordGameKind == WordGameKind.DUEL) {
                        if (diff == VoiceDefenseDifficulty.CHALLENGE) 3 else 5
                    } else {
                        3
                    },
                    maxLives = if (cur.selectedWordGameKind == WordGameKind.DUEL) {
                        if (diff == VoiceDefenseDifficulty.CHALLENGE) 3 else 5
                    } else {
                        3
                    },
                    wave = 1,
                    score = 0,
                    bestScore = nextSettings.voiceDefenseBestScoreFor(diff),
                    bestWave = nextSettings.voiceDefenseBestWaveFor(diff),
                    isNewRecord = false,
                    gameKind = cur.selectedWordGameKind,
                )
            } else {
                cur.voiceDefenseHud.copy(
                    micActive = false,
                    eyeAimActive = false,
                    liveRms = 0f,
                    liveScale = 1.0f,
                )
            }
            _state.value = cur.copy(
                screen = screen,
                immersiveReturnScreen = nextReturnScreen,
                settings = nextSettings,
                shadowingPhase = if (screen == AppScreen.SHADOWING_STUDY) cur.shadowingPhase else ShadowingPhase.IDLE,
                isShadowingPaused = if (screen == AppScreen.SHADOWING_STUDY) cur.isShadowingPaused else false,
                isStayingOnWord = if (screen == AppScreen.SHADOWING_STUDY) cur.isStayingOnWord else false,
                autoAdvanceCountdownSec = if (screen == AppScreen.SHADOWING_STUDY) cur.autoAdvanceCountdownSec else null,
                studyShowLeftList = if (screen == AppScreen.SHADOWING_STUDY) cur.studyShowLeftList else false,
                isSlowPlayback = if (screen == AppScreen.SHADOWING_STUDY) cur.isSlowPlayback else false,
                inspectedListWordId = if (screen == AppScreen.WORD_LIST) cur.inspectedListWordId else null,
                wordListGroupPickerActive = if (screen == AppScreen.WORD_LIST) cur.wordListGroupPickerActive else false,
                previewedWordListGroup = if (screen == AppScreen.WORD_LIST) cur.previewedWordListGroup else null,
                pendingPinWordId = null,
                pendingPinResumesShadowing = false,
                activeWordDetail = null,
                palaceViewMode = if (screen == AppScreen.MEMORY_PALACE) PalaceViewMode.HUB else cur.palaceViewMode,
                palaceActionBarWordId = null,
                objectVisionInPlay = false,
                voiceCannonInPlay = false,
                voiceDefenseInPlay = false,
                voiceDefenseStagePickerOpen = false,
                magicPlayKind = MagicPlayKind.HUB,
                voiceCannonMicActive = if (screen == AppScreen.VOICE_CANNON) cur.voiceCannonMicActive else false,
                voiceCannonLiveRms = if (screen == AppScreen.VOICE_CANNON) cur.voiceCannonLiveRms else 0f,
                voiceCannonLiveScale = if (screen == AppScreen.VOICE_CANNON) cur.voiceCannonLiveScale else 1.0f,
                voiceCannonLaunchedCount = if (screen == AppScreen.VOICE_CANNON) cur.voiceCannonLaunchedCount else 0,
                voiceDefenseHud = nextDefenseHud,
            )
            if (screen == AppScreen.VOICE_DEFENSE) snapshotOf(_state.value) else null
        }
        if (screen != AppScreen.VOICE_CANNON) {
            _voiceCannonTelemetry.value = VoiceCannonLiveTelemetry()
        }
        if (screen != AppScreen.SHADOWING_STUDY) {
            delayedStudyStartJob?.cancel()
            delayedStudyStartJob = null
        }
        if (screen != AppScreen.HOME &&
            screen != AppScreen.WELCOME_FIRST &&
            screen != AppScreen.WELCOME_BACK
        ) {
            stopCompanionSpeechAndResumeStudy()
        }
        if (snapshotToPersist != null) {
            enqueuePersist(snapshotToPersist)
        }
    }

    /**
     * Updates whether the 2D Context window is currently open.
     */
    fun setContextWindowOpen(open: Boolean) {
        _state.update { it.copy(activeWindowContextOpen = open) }
    }

    /**
     * Builds an FSRS-prioritized study queue according to [config] and begins pure shadowing playback.
     */
    fun startShadowingSession(config: SessionConfig) {
        stopShadowingInternal()
        val shouldStart = synchronized(stateLock) {
            val cur = _state.value
            val bookWords = cur.currentBookWords
            if (bookWords.isEmpty()) {
                _state.value = cur.copy(toastMessage = "当前词书暂无词汇")
                return@synchronized false
            }

            val metas = bookWords.map { it.toWordIndexMeta(cur.cardsById[it.id]) }
            val nowMs = System.currentTimeMillis()
            val sanitizedConfig = config.copy(
                scope = if (config.scope == StudyScope.BY_UNIT) StudyScope.SMART_MIX else config.scope,
                shuffleOrder = cur.settings.shuffleStudyOrder,
            )
            var effectiveConfig = sanitizedConfig
            var queue = StudyQueueBuilder.buildSessionQueue(
                words = metas,
                cardsById = cur.cardsById,
                config = sanitizedConfig,
                nowMs = nowMs,
                scheduler = scheduler
            )
            var toast: String? = null

            if (cur.settings.prioritizeMyVocab &&
                (sanitizedConfig.scope == StudyScope.SMART_MIX || sanitizedConfig.scope == StudyScope.HARD_WORDS_FOCUS)
            ) {
                val anchoredIds = cur.currentBookMemoryAnchors.map { it.wordId }.toSet()
                val vocabCandidates = if (cur.settings.shuffleStudyOrder) {
                    bookWords.sortedWith(compareBy({ StudyQueueBuilder.stableShuffleKey(it.id) }, { it.id }))
                } else {
                    bookWords
                }
                val vocabPriorityIds = vocabCandidates
                    .filter { resolveWordStatus(cur.cardsById[it.id], it.id in anchoredIds) == WordLearningStatus.VOCAB }
                    .map { it.id }
                    .take(sanitizedConfig.targetCount)
                if (vocabPriorityIds.isNotEmpty()) {
                    queue = (vocabPriorityIds + queue).distinct().take(sanitizedConfig.targetCount)
                }
            }

            if (queue.isEmpty() && sanitizedConfig.scope == StudyScope.DUE_REVIEW_ONLY) {
                effectiveConfig = sanitizedConfig.copy(scope = StudyScope.SMART_MIX)
                queue = StudyQueueBuilder.buildSessionQueue(
                    words = metas,
                    cardsById = cur.cardsById,
                    config = effectiveConfig,
                    nowMs = nowMs,
                    scheduler = scheduler
                )
                toast = "暂无到期复习词，已切换为智能混合学习"
            }

            if (queue.isEmpty()) {
                _state.value = cur.copy(toastMessage = "未找到符合条件的词汇")
                return@synchronized false
            }

            _state.value = cur.copy(
                screen = AppScreen.SHADOWING_STUDY,
                sessionConfig = effectiveConfig,
                sessionQueueIds = queue,
                sessionCursor = 0,
                shadowingPhase = ShadowingPhase.IDLE,
                isShadowingPaused = false,
                isStayingOnWord = false,
                isSlowPlayback = false,
                studyShowLeftList = false,
                inspectedListWordId = null,
                activeWordDetail = null,
                autoAdvanceCountdownSec = null,
                classicCheckState = null,
                classicWordsSinceCheck = 0,
                brainwashLoopRemaining = 0,
                shadowingTransitionDirection = 0,
                shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
                toastMessage = toast ?: cur.toastMessage
            )
            true
        }
        if (shouldStart) {
            scheduleDelayedStudyStart()
        }
    }

    private var delayedStudyStartJob: Job? = null
    @Volatile
    private var pendingClassroomStudyDelayMs: Long = 0L

    /**
     * Waits [delayMs] before starting the first English word aloud.
     * In immersive Anime Classroom mode, holds playback silent until
     * [onClassroomStudySceneReady] signals that the 4K GLB has finished loading
     * and rendered on screen, then starts the [delayMs] countdown from that moment.
     */
    private fun scheduleDelayedStudyStart(delayMs: Long = 1000L) {
        delayedStudyStartJob?.cancel()
        shadowingEngine.stop()
        val isVirtualRoom = _state.value.settings.shadowingEnvironment.isImmersiveVirtual
        if (isVirtualRoom) {
            pendingClassroomStudyDelayMs = delayMs
            // Safety fallback only if the 3D scene fails to report ready within 15s
            delayedStudyStartJob = storeScope.launch {
                delay(15000L)
                if (pendingClassroomStudyDelayMs > 0L) {
                    pendingClassroomStudyDelayMs = 0L
                    startShadowingIfStillReady()
                }
            }
        } else {
            pendingClassroomStudyDelayMs = 0L
            delayedStudyStartJob = storeScope.launch {
                delay(delayMs)
                startShadowingIfStillReady()
            }
        }
    }

    /**
     * Invoked by [SpatialEnvironmentController] on the Main thread right after the
     * 4K classroom model finishes loading and becomes visible, starting the clean
     * 5-second preparation delay before reading the first word.
     */
    fun onClassroomStudySceneReady() {
        val waitMs = pendingClassroomStudyDelayMs
        if (waitMs <= 0L) return
        pendingClassroomStudyDelayMs = 0L
        delayedStudyStartJob?.cancel()
        delayedStudyStartJob = storeScope.launch {
            delay(waitMs)
            startShadowingIfStillReady()
        }
    }

    private fun startShadowingIfStillReady() {
        val cur = _state.value
        if (cur.screen == AppScreen.SHADOWING_STUDY &&
            !cur.isShadowingPaused &&
            cur.currentShadowingWord != null
        ) {
            shadowingEngine.startOrRestart()
        }
    }

    /**
     * Launches a shadowing session anchored at [wordId], optionally scoped to [unitFilter].
     */
    fun startShadowingFromWord(wordId: String, unitFilter: Int? = null) {
        stopShadowingInternal()
        var bookChangedSnapshot: PersistedAppState? = null
        val shouldStart = synchronized(stateLock) {
            val cur = _state.value
            val targetWord = cur.allWordsById[wordId] ?: return@synchronized false
            val bookWords = cur.wordsByBook[targetWord.bookId].orEmpty()
            val pool = if (unitFilter != null) {
                bookWords.filter { it.unit == unitFilter }
            } else {
                bookWords
            }
            if (pool.isEmpty()) return@synchronized false

            val startIdx = pool.indexOfFirst { it.id == wordId }.coerceAtLeast(0)
            val ordered = if (cur.settings.shuffleStudyOrder) {
                val anchor = pool[startIdx]
                val rest = pool.filter { it.id != anchor.id }
                    .sortedWith(compareBy({ StudyQueueBuilder.stableShuffleKey(it.id) }, { it.id }))
                listOf(anchor) + rest
            } else {
                pool.drop(startIdx) + pool.take(startIdx)
            }
            val cap = maxOf(cur.settings.dailyGoal, 20).coerceAtMost(ordered.size)
            val queue = ordered.take(cap).map { it.id }

            val bookChanged = cur.settings.selectedBookId != targetWord.bookId
            val updatedSettings = if (bookChanged) {
                cur.settings.copy(
                    selectedBookId = targetWord.bookId,
                    selectedLanguage = targetWord.language
                )
            } else {
                cur.settings
            }

            _state.value = cur.copy(
                settings = updatedSettings,
                bookSelectLanguage = updatedSettings.selectedLanguage,
                focusedBookIdInSelector = updatedSettings.selectedBookId,
                screen = AppScreen.SHADOWING_STUDY,
                sessionQueueIds = queue,
                sessionCursor = 0,
                shadowingPhase = ShadowingPhase.IDLE,
                isShadowingPaused = false,
                isStayingOnWord = false,
                isSlowPlayback = false,
                studyShowLeftList = false,
                inspectedListWordId = null,
                activeWordDetail = null,
                autoAdvanceCountdownSec = null,
                shadowingTransitionDirection = 0,
                shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
            )
            if (bookChanged) {
                bookChangedSnapshot = snapshotOf(_state.value)
            }
            true
        }
        bookChangedSnapshot?.let { enqueuePersist(it) }
        if (shouldStart) {
            scheduleDelayedStudyStart()
        }
    }

    /**
     * Launches Shadowing ("随身听") strictly on an explicit list of learned/collected [wordIds].
     */
    fun startShadowingForWordIds(wordIds: List<String>, sourceLabel: String) {
        stopShadowingInternal()
        val shouldStart = synchronized(stateLock) {
            val cur = _state.value
            val validIds = wordIds.distinct().filter { cur.allWordsById.containsKey(it) }
            if (validIds.isEmpty()) {
                _state.value = cur.copy(toastMessage = "${sourceLabel}暂无可听的已学单词")
                return@synchronized false
            }
            _state.value = cur.copy(
                screen = AppScreen.SHADOWING_STUDY,
                sessionQueueIds = validIds,
                sessionCursor = 0,
                shadowingPhase = ShadowingPhase.IDLE,
                isShadowingPaused = false,
                isStayingOnWord = false,
                autoAdvanceCountdownSec = null,
                activeWordDetail = null,
                classicCheckState = null,
                classicWordsSinceCheck = 0,
                brainwashLoopRemaining = 0,
                shadowingTransitionDirection = 0,
                shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
            )
            true
        }
        if (shouldStart) {
            scheduleDelayedStudyStart()
        }
    }

    /**
     * Advances to the next word in the shadowing queue with a leftward slide transition,
     * immediately interrupting any in-flight speech, auto-promoting any [WordLearningStatus.UNLEARNED]
     * current word to [WordLearningStatus.LEARNED], or marking the session completed at the end.
     */
    fun shadowNext() {
        autoAdvanceJob?.cancel()
        brainwashJob?.cancel()
        brainwashJob = null
        var learnedSnapshot: PersistedAppState? = null
        var pausedForClassicCheck = false
        val restart = synchronized(stateLock) {
            val cur = _state.value
            if (cur.sessionQueueIds.isEmpty()) return@synchronized false

            if (cur.classicCheckState != null) {
                return@synchronized false
            }

            val currentWord = cur.currentShadowingWord
            var nextCards = cur.cardsById
            var nextSettings = cur.settings
            if (currentWord != null) {
                val (c, s) = promoteUnlearnedWordIfNeeded(cur, currentWord.id)
                nextCards = c
                nextSettings = s
            }

            if (cur.sessionCursor + 1 < cur.sessionQueueIds.size) {
                val nextWordsSinceCheck = cur.classicWordsSinceCheck + 1
                if (cur.settings.classicStudyMode && nextWordsSinceCheck >= 3 && currentWord != null) {
                    val sameLangPool = cur.currentBookWords.ifEmpty { cur.allWordsById.values.toList() }
                    val q = buildQuizQuestion(
                        target = currentWord,
                        mode = QuizMode.MEANING_CHOICE,
                        primaryPool = sameLangPool,
                        fallbackPool = cur.allWordsById.values.toList(),
                    )
                    _state.value = cur.copy(
                        cardsById = nextCards,
                        settings = nextSettings,
                        classicCheckState = ClassicCheckState(question = q),
                        classicWordsSinceCheck = 0,
                        isShadowingPaused = true,
                        isStayingOnWord = false,
                        brainwashLoopRemaining = 0,
                        autoAdvanceCountdownSec = null,
                    )
                    if (nextCards !== cur.cardsById) {
                        learnedSnapshot = snapshotOf(_state.value)
                    }
                    pausedForClassicCheck = true
                    return@synchronized false
                }

                _state.value = cur.copy(
                    cardsById = nextCards,
                    settings = nextSettings,
                    sessionCursor = cur.sessionCursor + 1,
                    shadowingPhase = ShadowingPhase.IDLE,
                    isShadowingPaused = false,
                    isStayingOnWord = false,
                    classicWordsSinceCheck = nextWordsSinceCheck,
                    brainwashLoopRemaining = 0,
                    autoAdvanceCountdownSec = null,
                    shadowingTransitionDirection = 1,
                    shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
                )
                if (nextCards !== cur.cardsById) {
                    learnedSnapshot = snapshotOf(_state.value)
                }
                true
            } else {
                _state.value = cur.copy(
                    cardsById = nextCards,
                    settings = nextSettings,
                    shadowingPhase = ShadowingPhase.COMPLETED,
                    studySessionCompletedSeq = cur.studySessionCompletedSeq + 1L,
                    isShadowingPaused = false,
                    isStayingOnWord = false,
                    brainwashLoopRemaining = 0,
                    autoAdvanceCountdownSec = null,
                    toastMessage = "本组学习已完成"
                )
                if (nextCards !== cur.cardsById) {
                    learnedSnapshot = snapshotOf(_state.value)
                }
                false
            }
        }
        learnedSnapshot?.let { enqueuePersist(it) }
        if (restart) {
            shadowingEngine.startOrRestart()
        } else if (pausedForClassicCheck) {
            shadowingEngine.pause()
        } else {
            shadowingEngine.stop()
        }
    }

    /**
     * Reveals the answer inside the Classic Mode interleaved 4-choice check (`看答案`).
     */
    fun revealClassicCheckAnswer() {
        val wordToSpeak: WordEntry? = synchronized(stateLock) {
            val cur = _state.value
            val check = cur.classicCheckState ?: return
            _state.value = cur.copy(
                classicCheckState = check.copy(revealAnswer = true)
            )
            check.question.wordEntry
        }
        if (wordToSpeak != null) {
            audioEngine.speakWordQuick(wordToSpeak)
        }
    }

    /**
     * Handles an option pick inside the Classic Mode 4-choice check. Missed words are recorded into
     * `错题集` and re-queued 2 slots ahead so the learner sees them again before finishing.
     */
    fun answerClassicCheck(selectedIndex: Int) {
        var isCorrect = false
        var playSfx = false
        var restartShadowing = false
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val check = cur.classicCheckState ?: return
            val q = check.question
            if (q.selectedIndex != null) return

            isCorrect = selectedIndex == q.correctIndex
            val entry = q.wordEntry
            val wordId = entry.id
            val nowMs = System.currentTimeMillis()
            val prevCard = cur.cardsById[wordId] ?: FsrsCardState(wordId = wordId, isKeyWord = false)
            val updatedCard = scheduler.schedule(
                prevCard,
                if (isCorrect) Rating.GOOD else Rating.AGAIN,
                nowMs
            )
            val nextCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1).apply {
                putAll(cur.cardsById)
                put(wordId, updatedCard)
            }
            val nextSettings = bumpDailyStats(
                settings = cur.settings,
                rememberedDelta = if (isCorrect) 1 else 0,
                reviewedDelta = 1,
            )
            playSfx = nextSettings.enableSpatialChimes

            if (isCorrect) {
                val nextCursor = (cur.sessionCursor + 1).coerceAtMost((cur.sessionQueueIds.size - 1).coerceAtLeast(0))
                val finished = cur.sessionCursor + 1 >= cur.sessionQueueIds.size
                restartShadowing = !finished
                _state.value = cur.copy(
                    cardsById = nextCards,
                    settings = nextSettings,
                    wrongWordIds = cur.wrongWordIds - wordId,
                    classicCheckState = null,
                    classicWordsSinceCheck = 0,
                    sessionCursor = nextCursor,
                    shadowingPhase = if (finished) ShadowingPhase.COMPLETED else ShadowingPhase.IDLE,
                    isShadowingPaused = false,
                    shadowingTransitionDirection = 1,
                    shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
                    toastMessage = if (finished) "本组学习已完成" else cur.toastMessage,
                )
            } else {
                // Re-insert missed word up to 3 positions later so the user practices it again
                val queue = cur.sessionQueueIds.toMutableList()
                val insertPos = minOf(queue.size, cur.sessionCursor + 3)
                queue.add(insertPos, wordId)
                _state.value = cur.copy(
                    cardsById = nextCards,
                    settings = nextSettings,
                    sessionQueueIds = queue,
                    wrongWordIds = cur.wrongWordIds + wordId,
                    classicCheckState = check.copy(
                        question = q.copy(selectedIndex = selectedIndex),
                        revealAnswer = true,
                    ),
                )
            }
            snapshotOf(_state.value)
        }
        if (playSfx) {
            audioEngine.playQuizFeedback(isCorrect)
        }
        enqueuePersist(snapshot)
        if (restartShadowing) {
            shadowingEngine.startOrRestart()
        }
    }

    /**
     * Dismisses a reviewed/answered Classic Mode card (after wrong pick or `看答案`) and continues.
     */
    fun dismissClassicCheckAndAdvance() {
        val restart = synchronized(stateLock) {
            val cur = _state.value
            if (cur.classicCheckState == null) return
            val nextCursor = (cur.sessionCursor + 1).coerceAtMost((cur.sessionQueueIds.size - 1).coerceAtLeast(0))
            val finished = cur.sessionCursor + 1 >= cur.sessionQueueIds.size
            _state.value = cur.copy(
                classicCheckState = null,
                classicWordsSinceCheck = 0,
                sessionCursor = nextCursor,
                shadowingPhase = if (finished) ShadowingPhase.COMPLETED else ShadowingPhase.IDLE,
                isShadowingPaused = false,
                shadowingTransitionDirection = 1,
                shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
                toastMessage = if (finished) "本组学习已完成" else cur.toastMessage,
            )
            !finished
        }
        if (restart) {
            shadowingEngine.startOrRestart()
        } else {
            shadowingEngine.stop()
        }
    }

    /**
     * Triggers a 5-pass rapid pronunciation loop (`单字洗脑`) on the active word, or cancels if active.
     */
    fun triggerSingleWordBrainwash() {
        val currentlyRunning = brainwashJob?.isActive == true
        if (currentlyRunning || _state.value.brainwashLoopRemaining > 0) {
            stopBrainwashInternal()
            shadowingEngine.startOrRestart(skipInitialLead = true)
            return
        }
        val targetWord = _state.value.currentShadowingWord ?: return
        autoAdvanceJob?.cancel()
        shadowingEngine.stop()
        _state.update {
            it.copy(
                brainwashLoopRemaining = 5,
                isShadowingPaused = false,
                autoAdvanceCountdownSec = null,
                toastMessage = "已开启单字洗脑 · 5 遍循环精听",
            )
        }
        brainwashJob = storeScope.launch {
            try {
                for (remaining in 5 downTo 1) {
                    val stillValid = synchronized(stateLock) {
                        val cur = _state.value
                        val ok = cur.screen == AppScreen.SHADOWING_STUDY &&
                            cur.currentShadowingWord?.id == targetWord.id &&
                            cur.brainwashLoopRemaining > 0
                        if (ok) {
                            _state.value = cur.copy(brainwashLoopRemaining = remaining)
                        }
                        ok
                    }
                    if (!stillValid) return@launch
                    val speed = (_state.value.settings.playbackSpeed *
                        if (_state.value.isSlowPlayback) 0.72f else 1.0f).coerceIn(0.5f, 2.0f)
                    audioEngine.speakForeignAndWait(targetWord, speed)
                    delay(420L)
                }
                _state.update { it.copy(brainwashLoopRemaining = 0) }
                val cur = _state.value
                if (cur.screen == AppScreen.SHADOWING_STUDY && cur.currentShadowingWord?.id == targetWord.id) {
                    shadowingEngine.startOrRestart(skipInitialLead = true)
                }
            } finally {
                if (_state.value.brainwashLoopRemaining > 0) {
                    _state.update { it.copy(brainwashLoopRemaining = 0) }
                }
            }
        }
    }

    private fun stopBrainwashInternal() {
        brainwashJob?.cancel()
        brainwashJob = null
        audioEngine.stopSpeech()
        _state.update { it.copy(brainwashLoopRemaining = 0) }
    }

    /**
     * Returns to the previous word in the shadowing queue with a rightward slide transition,
     * immediately interrupting any in-flight speech.
     */
    fun shadowPrev() {
        autoAdvanceJob?.cancel()
        stopBrainwashInternal()
        val hasQueue = synchronized(stateLock) {
            val cur = _state.value
            if (cur.sessionQueueIds.isEmpty()) return@synchronized false
            val prevCursor = (cur.sessionCursor - 1).coerceAtLeast(0)
            val slideDir = if (prevCursor < cur.sessionCursor) -1 else 0
            _state.value = cur.copy(
                sessionCursor = prevCursor,
                shadowingPhase = ShadowingPhase.IDLE,
                isShadowingPaused = false,
                isStayingOnWord = false,
                classicCheckState = null,
                autoAdvanceCountdownSec = null,
                shadowingTransitionDirection = slideDir,
                shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
            )
            true
        }
        if (hasQueue) {
            shadowingEngine.startOrRestart()
        }
    }

    /**
     * Toggles pause/resume on the active shadowing cycle.
     */
    fun toggleShadowPause() {
        autoAdvanceJob?.cancel()
        val nowPaused = synchronized(stateLock) {
            val cur = _state.value
            val nextPaused = !cur.isShadowingPaused
            _state.value = cur.copy(
                isShadowingPaused = nextPaused,
                autoAdvanceCountdownSec = null,
            )
            nextPaused
        }
        if (nowPaused) {
            shadowingEngine.pause()
        } else {
            shadowingEngine.resume()
        }
    }

    /**
     * Pauses an active shadowing cycle when a foreground overlay (e.g. font style picker) opens.
     * Returns `true` if shadowing was running and got paused so callers can resume on close.
     */
    fun pauseShadowingForOverlay(): Boolean {
        val pausedHere = synchronized(stateLock) {
            val cur = _state.value
            if (cur.screen != AppScreen.SHADOWING_STUDY || cur.isShadowingPaused) {
                return@synchronized false
            }
            autoAdvanceJob?.cancel()
            _state.value = cur.copy(
                isShadowingPaused = true,
                autoAdvanceCountdownSec = null,
            )
            true
        }
        if (pausedHere) {
            shadowingEngine.pause()
        }
        return pausedHere
    }

    /**
     * Resumes the shadowing cycle after an overlay closes when it had been paused on open.
     */
    fun resumeShadowingAfterOverlay() {
        val shouldResume = synchronized(stateLock) {
            val cur = _state.value
            if (cur.screen != AppScreen.SHADOWING_STUDY || !cur.isShadowingPaused) {
                return@synchronized false
            }
            _state.value = cur.copy(isShadowingPaused = false)
            true
        }
        val awaitingInitialDelay = pendingClassroomStudyDelayMs > 0L || delayedStudyStartJob?.isActive == true
        if (shouldResume && !awaitingInitialDelay) {
            shadowingEngine.resume()
        }
    }

    /**
     * Pins or unpins the current word for looping stay-mode, optionally invoking [openContextCallback]
     * to pop open the 2D Context window when pinning.
     */
    fun toggleStayOnWord(openContextCallback: (() -> Unit)? = null) {
        val shouldOpenAndRestart = synchronized(stateLock) {
            val cur = _state.value
            val nextStaying = !cur.isStayingOnWord
            val shouldRestart = nextStaying && cur.shadowingPhase == ShadowingPhase.COMPLETED
            _state.value = cur.copy(
                isStayingOnWord = nextStaying,
                autoAdvanceCountdownSec = if (nextStaying) null else cur.autoAdvanceCountdownSec,
                activeWindowContextOpen = if (nextStaying) true else cur.activeWindowContextOpen
            )
            Pair(nextStaying, shouldRestart)
        }
        if (shouldOpenAndRestart.first) {
            autoAdvanceJob?.cancel()
            openContextCallback?.invoke()
            if (shouldOpenAndRestart.second) {
                shadowingEngine.startOrRestart(skipInitialLead = true)
            }
        }
    }

    /**
     * Immediately replays the current shadowing word from Beat 1 without adding another 1-second delay.
     */
    fun replayCurrentWord() {
        autoAdvanceJob?.cancel()
        stopBrainwashInternal()
        val valid = synchronized(stateLock) {
            val cur = _state.value
            if (cur.currentShadowingWord == null) return@synchronized false
            _state.value = cur.copy(
                isShadowingPaused = false,
                shadowingPhase = ShadowingPhase.IDLE,
                autoAdvanceCountdownSec = null,
            )
            true
        }
        if (valid) {
            shadowingEngine.startOrRestart(skipInitialLead = true)
        }
    }

    /**
     * Immediately interrupts any ongoing cycle/countdown, speaks the current word once,
     * and stays paused on the current word without auto-advancing.
     */
    fun speakCurrentWordOnceAndStay() {
        autoAdvanceJob?.cancel()
        stopBrainwashInternal()
        val valid = synchronized(stateLock) {
            val cur = _state.value
            if (cur.currentShadowingWord == null) return@synchronized false
            _state.value = cur.copy(
                isShadowingPaused = true,
                autoAdvanceCountdownSec = null,
            )
            true
        }
        if (valid) {
            shadowingEngine.speakSingleShotAndStay(ShadowingPhase.PLAYING_FOREIGN_1) { word, speed ->
                audioEngine.speakForeignAndWait(word, speed)
            }
        }
    }

    /**
     * Immediately interrupts any ongoing cycle/countdown, speaks the current word's example
     * sentence once (enlarging the example card via [ShadowingPhase.PLAYING_EXAMPLE]), and
     * stays paused on the current word without auto-advancing.
     */
    fun speakCurrentExampleOnceAndStay() {
        autoAdvanceJob?.cancel()
        stopBrainwashInternal()
        val valid = synchronized(stateLock) {
            val cur = _state.value
            val entry = cur.currentShadowingWord ?: return@synchronized false
            if (entry.exampleForeign.isBlank()) return@synchronized false
            _state.value = cur.copy(
                isShadowingPaused = true,
                autoAdvanceCountdownSec = null,
            )
            true
        }
        if (valid) {
            shadowingEngine.speakSingleShotAndStay(ShadowingPhase.PLAYING_EXAMPLE) { word, speed ->
                audioEngine.speakExampleAndWait(word, speed)
            }
        }
    }

    /**
     * Marks [wordId] as remembered via FSRS `Rating.REMEMBERED`, updates daily stats & streak,
     * emits a [MindAbsorbEvent], and plays the spatial chime if enabled (staying on the active
     * shadowing word without forcing an automatic jump).
     */
    fun markRemembered(wordId: String, originHint: String = "stage") {
        markRememberedInternal(wordId, originHint, spatialTargetEntity = null)
    }

    /**
     * Overload of [markRemembered] attaching the absorption bell chord to [spatialTargetEntity].
     */
    fun markRemembered(wordId: String, originHint: String, spatialTargetEntity: Entity?) {
        markRememberedInternal(wordId, originHint, spatialTargetEntity)
    }

    private fun markRememberedInternal(
        wordId: String,
        originHint: String,
        spatialTargetEntity: Entity?
    ) {
        var shouldPlayChime = false

        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.allWordsById[wordId] ?: return
            val nowMs = System.currentTimeMillis()
            val prevCard = cur.cardsById[wordId]
                ?: FsrsCardState(wordId = wordId, isKeyWord = false)
            val isNewCard = prevCard.state == CardState.NEW
            val scheduled = scheduler.schedule(prevCard, Rating.REMEMBERED, nowMs)
            val updatedCard = if (scheduled.state == CardState.MASTERED) {
                scheduled.copy(isKeyWord = false, inMemoryPalace = false)
            } else {
                scheduled
            }

            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1)
            updatedCards.putAll(cur.cardsById)
            updatedCards[wordId] = updatedCard
            val bookId = wordEntry.bookId.ifBlank { cur.settings.selectedBookId }
            val updatedAnchors = if (updatedCard.state == CardState.MASTERED) {
                cur.memoryAnchors.filterNot {
                    it.wordId == wordId && (it.resolvedBookId() == bookId || it.resolvedBookId().isBlank())
                }
            } else {
                cur.memoryAnchors
            }

            val updatedSettings = bumpDailyStats(
                settings = cur.settings,
                rememberedDelta = 1,
                reviewedDelta = 1,
                newWordDelta = if (isNewCard) 1 else 0,
            )
            shouldPlayChime = updatedSettings.enableSpatialChimes

            val event = MindAbsorbEvent(
                id = mindAbsorbSeq.incrementAndGet(),
                wordEntry = wordEntry,
                originHint = originHint
            )

            _state.value = cur.copy(
                cardsById = updatedCards,
                memoryAnchors = updatedAnchors,
                settings = updatedSettings,
                latestMindAbsorbEvent = event,
                toastMessage = "+1 已记住 · 已收入脑海"
            )
            snapshotOf(_state.value)
        }

        if (shouldPlayChime) {
            audioEngine.playMindAbsorbChord(spatialTargetEntity)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Returns whether [wordId] originates from Object Vision (`coco_*`) and therefore cannot
     * be starred/collected or added into any Memory Palace.
     */
    fun isObjectVisionWord(wordId: String): Boolean =
        wordId.trim().startsWith("coco_", ignoreCase = true)

    /**
     * Initiates or cancels collection + Sticky-Note pinning for [wordId].
     * - Rejects `coco_*` Object Vision words.
     * - If already pinned in the owning book's palace, unpins & uncollects immediately.
     * - Otherwise validates the 70-anchor cap, pauses active shadowing if needed, and displays
     *   the interactive 3D Sticky-Note spatial pinning flow.
     */
    fun requestToggleFavoriteOrPin(wordId: String) {
        if (isObjectVisionWord(wordId)) {
            _state.update { it.copy(toastMessage = "识物学词词汇仅供识别朗读，不可加入收藏") }
            return
        }
        val snapshot: PersistedAppState? = synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.allWordsById[wordId] ?: return
            val bookId = wordEntry.bookId.ifBlank { cur.settings.selectedBookId }
            val existingForBook = cur.memoryAnchors.filter { it.resolvedBookId() == bookId }
            val prevCard = cur.cardsById[wordId] ?: FsrsCardState(wordId = wordId)
            val isAnchored = existingForBook.any { it.wordId == wordId }
            val isFavorited = prevCard.isKeyWord || prevCard.inMemoryPalace || isAnchored

            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1)
            updatedCards.putAll(cur.cardsById)
            if (isFavorited) {
                updatedCards[wordId] = prevCard.copy(inMemoryPalace = false, isKeyWord = false)
                val updatedAnchors = cur.memoryAnchors.filterNot {
                    it.wordId == wordId && it.resolvedBookId() == bookId
                }
                _state.value = cur.copy(
                    cardsById = updatedCards,
                    memoryAnchors = updatedAnchors,
                    pendingPinWordId = if (cur.pendingPinWordId == wordId) null else cur.pendingPinWordId,
                    toastMessage = if (isAnchored) "已取消收藏并移出记忆宫殿" else "已取消收藏",
                )
            } else {
                updatedCards[wordId] = prevCard.copy(
                    state = if (prevCard.state == CardState.MASTERED) CardState.LEARNING else prevCard.state,
                    isKeyWord = true,
                    inMemoryPalace = false,
                )
                _state.value = cur.copy(
                    cardsById = updatedCards,
                    toastMessage = "★ 已加入收藏词库",
                )
            }
            snapshotOf(_state.value)
        }
        snapshot?.let { enqueuePersist(it) }
    }

    /**
     * Switches the destination Memory Palace room during interactive Sticky-Note spatial pinning.
     */
    fun selectPendingPinRoom(room: PalaceRoom) {
        synchronized(stateLock) {
            val cur = _state.value
            val wordId = cur.pendingPinWordId ?: return
            val bookId = cur.allWordsById[wordId]?.bookId?.ifBlank { cur.settings.selectedBookId }
                ?: cur.settings.selectedBookId
            val existingInRoom = cur.memoryAnchors.filter {
                it.resolvedBookId() == bookId && it.resolvedRoomId() == room.roomId
            }
            val alreadyThere = existingInRoom.any { it.wordId == wordId }
            if (!alreadyThere && existingInRoom.size >= room.maxAnchorsPerBook) {
                _state.value = cur.copy(
                    toastMessage = "「${room.displayName}」已满 (${room.maxAnchorsPerBook}/${room.maxAnchorsPerBook})，请选择其他虚拟房间"
                )
                return
            }
            _state.value = cur.copy(
                pendingPinRoom = room,
                toastMessage = "固定目标房间：${room.badgeIcon} ${room.displayName}",
            )
        }
    }

    /**
     * Cancels the active Sticky-Note pinning prompt and resumes shadowing if it was paused for pinning.
     */
    fun cancelPinWordInSpace() {
        val shouldResume = synchronized(stateLock) {
            val cur = _state.value
            val resume = cur.pendingPinResumesShadowing && cur.screen == AppScreen.SHADOWING_STUDY
            _state.value = cur.copy(
                pendingPinWordId = null,
                pendingPinResumesShadowing = false,
                isShadowingPaused = if (resume) false else cur.isShadowingPaused,
            )
            resume
        }
        if (shouldResume) {
            shadowingEngine.resume()
        }
    }

    /**
     * Commits a spatial Sticky-Note placement [record], marking the word both starred and anchored
     * persistently inside its owning book's & room's Memory Palace.
     */
    fun completePinWordInSpace(record: MemoryAnchorRecord) {
        if (isObjectVisionWord(record.wordId)) {
            cancelPinWordInSpace()
            _state.update { it.copy(toastMessage = "识物学词词汇仅供识别朗读，不可加入收藏") }
            return
        }
        var shouldResume = false
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.allWordsById[record.wordId]
            val bookId = record.bookId.ifBlank {
                wordEntry?.bookId?.ifBlank { cur.settings.selectedBookId } ?: cur.settings.selectedBookId
            }
            val room = record.resolvedRoom()
            val normalized = record.copy(bookId = bookId, roomId = room.roomId)
            val existingForBook = cur.memoryAnchors.filter { it.resolvedBookId() == bookId }
            val isNewInBook = existingForBook.none { it.wordId == normalized.wordId }
            val existingInRoom = existingForBook.filter { it.resolvedRoomId() == room.roomId }
            val isNewInRoom = existingInRoom.none { it.wordId == normalized.wordId }
            val resume = cur.pendingPinResumesShadowing && cur.screen == AppScreen.SHADOWING_STUDY
            shouldResume = resume

            if (isNewInBook && existingForBook.size >= MAX_PALACE_ANCHORS_PER_BOOK) {
                _state.value = cur.copy(
                    pendingPinWordId = null,
                    pendingPinResumesShadowing = false,
                    isShadowingPaused = if (resume) false else cur.isShadowingPaused,
                    toastMessage = "当前词本记忆宫殿总容量已满（${MAX_PALACE_ANCHORS_PER_BOOK}/${MAX_PALACE_ANCHORS_PER_BOOK}），请先移除部分旧锚点",
                )
                return@synchronized null
            }
            if (isNewInRoom && existingInRoom.size >= room.maxAnchorsPerBook) {
                _state.value = cur.copy(
                    pendingPinWordId = null,
                    pendingPinResumesShadowing = false,
                    isShadowingPaused = if (resume) false else cur.isShadowingPaused,
                    toastMessage = "「${room.displayName}」已满 (${room.maxAnchorsPerBook}/${room.maxAnchorsPerBook})，请先切换房间或移除旧便签",
                )
                return@synchronized null
            }

            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1)
            updatedCards.putAll(cur.cardsById)
            val prevCard = cur.cardsById[normalized.wordId]
                ?: FsrsCardState(wordId = normalized.wordId)
            updatedCards[normalized.wordId] = prevCard.copy(
                state = if (prevCard.state == CardState.MASTERED) CardState.LEARNING else prevCard.state,
                inMemoryPalace = true,
                isKeyWord = true,
            )
            val updatedAnchors = cur.memoryAnchors.filterNot {
                it.wordId == normalized.wordId && it.resolvedBookId() == bookId
            } + normalized
            val roomCount = updatedAnchors.count {
                it.resolvedBookId() == bookId && it.resolvedRoomId() == room.roomId
            }

            val nextSettings = if (cur.screen == AppScreen.MEMORY_PALACE) {
                cur.settings.copy(activePalaceRoom = room)
            } else {
                cur.settings
            }
            _state.value = cur.copy(
                settings = nextSettings,
                cardsById = updatedCards,
                memoryAnchors = updatedAnchors,
                pendingPinWordId = null,
                pendingPinResumesShadowing = false,
                isShadowingPaused = if (resume) false else cur.isShadowingPaused,
                toastMessage = "📌 已固定至「${room.displayName}」($roomCount/${room.maxAnchorsPerBook})",
            )
            snapshotOf(_state.value)
        }
        snapshot?.let { enqueuePersist(it) }
        if (shouldResume) {
            shadowingEngine.resume()
        }
    }

    /**
     * Marks a pinned Memory Palace sticky note [wordId] as remembered/mastered and cancels its
     * favorite + palace anchor (paired with a 3D graduation ceremony in `MemoryPalaceController`).
     */
    fun graduatePalaceWord(wordId: String) {
        if (isObjectVisionWord(wordId)) return
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.allWordsById[wordId] ?: return
            val bookId = wordEntry.bookId.ifBlank { cur.settings.selectedBookId }
            val nowMs = System.currentTimeMillis()
            val prevCard = cur.cardsById[wordId] ?: FsrsCardState(wordId = wordId)
            val scheduled = scheduler.schedule(prevCard, Rating.REMEMBERED, nowMs).copy(
                isKeyWord = false,
                inMemoryPalace = false,
            )

            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1)
            updatedCards.putAll(cur.cardsById)
            updatedCards[wordId] = scheduled

            val updatedSettings = bumpDailyStats(
                settings = cur.settings,
                rememberedDelta = 1,
                reviewedDelta = 1,
            )
            val updatedAnchors = cur.memoryAnchors.filterNot {
                it.wordId == wordId && (it.resolvedBookId() == bookId || it.resolvedBookId().isBlank())
            }
            val nextDetail = if (cur.activeWordDetail?.entry?.id == wordId) null else cur.activeWordDetail
            _state.value = cur.copy(
                cardsById = updatedCards,
                settings = updatedSettings,
                memoryAnchors = updatedAnchors,
                activeWordDetail = nextDetail,
                toastMessage = "✨ 「${wordEntry.word}」已铭记入心 · 取消收藏",
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Collects / uncollects [wordId] across any screen by delegating to Sticky-Note pinning flow.
     */
    fun toggleKeyWord(wordId: String) {
        requestToggleFavoriteOrPin(wordId)
    }

    /**
     * Returns whether placing a new anchor for [wordId] in [room] (or the active book total)
     * would exceed capacity limits.
     */
    fun isCurrentBookPalaceFullFor(
        wordId: String,
        room: PalaceRoom = _state.value.settings.activePalaceRoom,
    ): Boolean {
        if (isObjectVisionWord(wordId)) return true
        val cur = _state.value
        val activeBookId = cur.allWordsById[wordId]?.bookId?.ifBlank { cur.settings.selectedBookId }
            ?: cur.settings.selectedBookId
        val bookAnchors = cur.memoryAnchors.filter { it.resolvedBookId() == activeBookId }
        val alreadyExists = bookAnchors.any { it.wordId == wordId }
        if (!alreadyExists && bookAnchors.size >= MAX_PALACE_ANCHORS_PER_BOOK) return true
        val inTargetRoom = bookAnchors.filter { it.resolvedRoomId() == room.roomId }
        val alreadyInRoom = inTargetRoom.any { it.wordId == wordId }
        return !alreadyInRoom && inTargetRoom.size >= room.maxAnchorsPerBook
    }

    /**
     * Emits a user-facing toast indicating the current book's/room's Memory Palace reached capacity.
     */
    fun notifyPalaceFull(room: PalaceRoom = _state.value.settings.activePalaceRoom) {
        _state.update {
            it.copy(
                toastMessage = "「${room.displayName}」已满 (${room.maxAnchorsPerBook}/${room.maxAnchorsPerBook})，请先切换其他房间或移除旧便签"
            )
        }
    }

    /**
     * Pins or unpins [wordId] inside the active book's 3D spatial memory palace.
     */
    fun toggleMemoryPalace(wordId: String, x: Float = 0f, y: Float = 1.15f, z: Float = -1.45f) {
        requestToggleFavoriteOrPin(wordId)
    }

    /**
     * Registers or updates a physically placed spatial anchor [record] in the owning book's palace room.
     */
    fun registerPlacedPalaceAnchor(record: MemoryAnchorRecord, silent: Boolean = false) {
        if (isObjectVisionWord(record.wordId)) {
            _state.update { it.copy(toastMessage = "识物学词词汇仅供识别朗读，不可加入收藏") }
            return
        }
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.allWordsById[record.wordId]
            val bookId = record.bookId.ifBlank {
                wordEntry?.bookId?.ifBlank { cur.settings.selectedBookId } ?: cur.settings.selectedBookId
            }
            val room = record.resolvedRoom()
            val normalized = record.copy(bookId = bookId, roomId = room.roomId)
            val existingForBook = cur.memoryAnchors.filter { it.resolvedBookId() == bookId }
            val isNewInBook = existingForBook.none { it.wordId == normalized.wordId }
            val existingInRoom = existingForBook.filter { it.resolvedRoomId() == room.roomId }
            val isNewInRoom = existingInRoom.none { it.wordId == normalized.wordId }
            if (isNewInBook && existingForBook.size >= MAX_PALACE_ANCHORS_PER_BOOK) {
                _state.value = cur.copy(
                    toastMessage = "当前词本记忆宫殿总容量已满（${MAX_PALACE_ANCHORS_PER_BOOK}/${MAX_PALACE_ANCHORS_PER_BOOK}），请先移除部分旧锚点"
                )
                return
            }
            if (isNewInRoom && existingInRoom.size >= room.maxAnchorsPerBook) {
                _state.value = cur.copy(
                    toastMessage = "「${room.displayName}」已满 (${room.maxAnchorsPerBook}/${room.maxAnchorsPerBook})，请先切换房间"
                )
                return
            }

            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1)
            updatedCards.putAll(cur.cardsById)
            if (wordEntry != null) {
                val prevCard = cur.cardsById[normalized.wordId]
                    ?: FsrsCardState(wordId = normalized.wordId)
                updatedCards[normalized.wordId] = prevCard.copy(
                    state = if (prevCard.state == CardState.MASTERED) CardState.LEARNING else prevCard.state,
                    inMemoryPalace = true,
                    isKeyWord = true,
                )
            }
            val updatedAnchors = cur.memoryAnchors.filterNot {
                it.wordId == normalized.wordId && it.resolvedBookId() == bookId
            } + normalized
            val roomCount = updatedAnchors.count {
                it.resolvedBookId() == bookId && it.resolvedRoomId() == room.roomId
            }
            _state.value = cur.copy(
                cardsById = updatedCards,
                memoryAnchors = updatedAnchors,
                toastMessage = if (silent) {
                    cur.toastMessage
                } else {
                    "已更新「${room.displayName}」便签位置 ($roomCount/${room.maxAnchorsPerBook})"
                }
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Updates the per-word 3D visual style and/or color theme for a placed Memory Palace anchor
     * and persists the change immediately.
     */
    fun updatePalaceAnchorAppearance(
        wordId: String,
        noteStyle: PalaceNoteStyle? = null,
        noteColor: PalaceNoteColor? = null,
    ) {
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val activeBookId = cur.settings.selectedBookId
            val targetIdx = cur.memoryAnchors.indexOfFirst {
                it.wordId == wordId && it.resolvedBookId() == activeBookId
            }.let { idx ->
                if (idx >= 0) idx else cur.memoryAnchors.indexOfFirst { it.wordId == wordId }
            }
            if (targetIdx < 0) return
            val existing = cur.memoryAnchors[targetIdx]
            val updated = existing.copy(
                noteStyle = noteStyle ?: existing.noteStyle,
                noteColor = noteColor ?: existing.noteColor,
            )
            if (updated == existing) return
            val nextAnchors = cur.memoryAnchors.toMutableList().apply {
                set(targetIdx, updated)
            }
            _state.value = cur.copy(memoryAnchors = nextAnchors)
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Removes a placed memory palace anchor for [wordId] from the active book's palace.
     */
    fun removePalaceAnchor(wordId: String) {
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val activeBookId = cur.settings.selectedBookId
            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size)
            updatedCards.putAll(cur.cardsById)
            updatedCards[wordId]?.let { prev ->
                updatedCards[wordId] = prev.copy(
                    inMemoryPalace = false,
                )
            }
            val updatedAnchors = cur.memoryAnchors.filterNot {
                it.wordId == wordId && (it.resolvedBookId() == activeBookId || it.resolvedBookId().isBlank())
            }
            _state.value = cur.copy(
                cardsById = updatedCards,
                memoryAnchors = updatedAnchors,
                toastMessage = "已移出记忆宫殿（仍保留在我的收藏中）"
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    fun setPalaceViewMode(mode: PalaceViewMode) {
        _state.update { it.copy(palaceViewMode = mode) }
    }

    fun openPalaceActionBar(wordId: String) {
        _state.update { cur ->
            if (cur.screen != AppScreen.MEMORY_PALACE) cur
            else cur.copy(palaceActionBarWordId = wordId)
        }
    }

    fun togglePalaceActionBar(wordId: String) {
        _state.update { cur ->
            if (cur.screen != AppScreen.MEMORY_PALACE) cur
            else {
                val next = if (cur.palaceActionBarWordId == wordId) null else wordId
                cur.copy(palaceActionBarWordId = next)
            }
        }
    }

    fun showPalaceActionBarFor(wordId: String) {
        _state.update { cur ->
            if (cur.screen != AppScreen.MEMORY_PALACE) cur
            else if (cur.palaceActionBarWordId == wordId) cur
            else cur.copy(palaceActionBarWordId = wordId)
        }
    }

    fun dismissPalaceActionBar() {
        _state.update { cur ->
            if (cur.palaceActionBarWordId == null) cur else cur.copy(palaceActionBarWordId = null)
        }
    }

    /**
     * Marks a Memory Palace word as mastered in FSRS AND retracts its spatial card from the room
     * in one quick tap, freeing up its room slot.
     */
    fun markPalaceWordMasteredAndRetract(wordId: String) {
        val word = _state.value.allWordsById[wordId] ?: return
        markRemembered(wordId, "memory_palace")
        if (_state.value.currentBookMemoryAnchors.any { it.wordId == wordId }) {
            removePalaceAnchor(wordId)
        }
        _state.update { cur ->
            cur.copy(
                palaceActionBarWordId = if (cur.palaceActionBarWordId == wordId) null else cur.palaceActionBarWordId,
                activeWordDetail = if (cur.activeWordDetail?.entry?.id == wordId) null else cur.activeWordDetail,
                toastMessage = "已掌握「${word.word}」并收回词书",
            )
        }
    }

    fun enterPalaceRoom(room: PalaceRoom) {
        selectPalaceRoom(room)
        _state.update { it.copy(palaceViewMode = PalaceViewMode.ROOM) }
    }

    fun movePalaceAnchorToRoom(wordId: String, targetRoom: PalaceRoom): Boolean {
        var moved = false
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val activeBookId = cur.settings.selectedBookId
            val targetCount = cur.memoryAnchors.count {
                it.resolvedBookId() == activeBookId &&
                    it.resolvedRoomId() == targetRoom.roomId &&
                    it.wordId != wordId
            }
            if (targetCount >= targetRoom.maxAnchorsPerBook) {
                _state.value = cur.copy(
                    toastMessage = "${targetRoom.badgeIcon} ${targetRoom.displayName} 已满 ${targetRoom.maxAnchorsPerBook} 词"
                )
                return@synchronized null
            }
            val targetIdx = cur.memoryAnchors.indexOfFirst {
                it.wordId == wordId && it.resolvedBookId() == activeBookId
            }.let { idx -> if (idx >= 0) idx else cur.memoryAnchors.indexOfFirst { it.wordId == wordId } }
            if (targetIdx < 0) return@synchronized null

            val existing = cur.memoryAnchors[targetIdx]
            if (existing.resolvedRoomId() == targetRoom.roomId) return@synchronized null
            val updated = existing.copy(
                roomId = targetRoom.roomId,
                isWallPinned = false,
                label = "待贴墙",
            )
            val nextAnchors = cur.memoryAnchors.toMutableList().apply { set(targetIdx, updated) }
            moved = true
            _state.value = cur.copy(
                memoryAnchors = nextAnchors,
                toastMessage = "已将单词移入 ${targetRoom.badgeIcon} ${targetRoom.displayName}",
            )
            snapshotOf(_state.value)
        }
        if (snapshot != null) {
            enqueuePersist(snapshot)
        }
        return moved
    }

    fun pinPalaceAnchorToWall(wordId: String, x: Float, y: Float, z: Float, label: String) {
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val activeBookId = cur.settings.selectedBookId
            val targetIdx = cur.memoryAnchors.indexOfFirst {
                it.wordId == wordId && it.resolvedBookId() == activeBookId
            }.let { idx -> if (idx >= 0) idx else cur.memoryAnchors.indexOfFirst { it.wordId == wordId } }
            if (targetIdx < 0) return
            val existing = cur.memoryAnchors[targetIdx]
            val updated = existing.copy(
                x = x,
                y = y,
                z = z,
                label = label,
                isWallPinned = true,
            )
            val nextAnchors = cur.memoryAnchors.toMutableList().apply { set(targetIdx, updated) }
            _state.value = cur.copy(
                memoryAnchors = nextAnchors,
                toastMessage = "📌 已贴合到：$label",
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    fun spawnUnassignedWordIntoActiveRoom(wordId: String) {
        val word = _state.value.allWordsById[wordId] ?: return
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val room = cur.settings.activePalaceRoom
            val activeBookId = word.bookId.ifBlank { cur.settings.selectedBookId }
            val alreadyIdx = cur.memoryAnchors.indexOfFirst {
                it.wordId == wordId && it.resolvedBookId() == activeBookId
            }
            val existingForBookCount = cur.memoryAnchors.count {
                it.resolvedBookId() == activeBookId
            }
            if (alreadyIdx < 0 && existingForBookCount >= MAX_PALACE_ANCHORS_PER_BOOK) {
                _state.value = cur.copy(
                    toastMessage = "记忆宫殿总容量已满（${MAX_PALACE_ANCHORS_PER_BOOK}/${MAX_PALACE_ANCHORS_PER_BOOK}），请先移出部分单词再放入"
                )
                return@synchronized null
            }
            val alreadyInThisRoom = alreadyIdx >= 0 && cur.memoryAnchors[alreadyIdx].resolvedRoomId() == room.roomId
            val existingCount = cur.memoryAnchors.count {
                it.resolvedBookId() == activeBookId && it.resolvedRoomId() == room.roomId
            }
            if (!alreadyInThisRoom && existingCount >= room.maxAnchorsPerBook) {
                _state.value = cur.copy(
                    toastMessage = "${room.badgeIcon} ${room.displayName} 已满 ${room.maxAnchorsPerBook} 词，请切换或整理房间"
                )
                return@synchronized null
            }
            val nextAnchors = cur.memoryAnchors.toMutableList()
            if (alreadyIdx >= 0) {
                nextAnchors[alreadyIdx] = nextAnchors[alreadyIdx].copy(
                    roomId = room.roomId,
                    isWallPinned = false,
                    label = "待贴墙",
                )
            } else {
                nextAnchors.add(
                    MemoryAnchorRecord(
                        wordId = wordId,
                        anchorUuid = java.util.UUID.randomUUID().toString(),
                        label = "待贴墙",
                        x = 0f,
                        y = 1.32f,
                        z = -1.10f,
                        placedAtMs = System.currentTimeMillis(),
                        bookId = activeBookId,
                        roomId = room.roomId,
                        isWallPinned = false,
                    )
                )
            }
            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1).apply {
                putAll(cur.cardsById)
            }
            val existingCard = updatedCards[wordId] ?: FsrsCardState(wordId = wordId)
            updatedCards[wordId] = existingCard.copy(isKeyWord = true, inMemoryPalace = true)

            val nextMode = if (cur.palaceViewMode == PalaceViewMode.HUB) PalaceViewMode.ROOM else cur.palaceViewMode
            _state.value = cur.copy(
                cardsById = updatedCards,
                memoryAnchors = nextAnchors,
                palaceViewMode = nextMode,
                selectedBookRowWordId = wordId,
                toastMessage = "✨ 已生成 3D 单词「${word.word}」，捏合拖动贴到墙上",
            )
            snapshotOf(_state.value)
        }
        if (snapshot != null) {
            enqueuePersist(snapshot)
            audioEngine.speakWordQuick(word)
        }
    }

    /**
     * Submits a memory palace spatial recall review (`GOOD` when [remembered] is true, `AGAIN` otherwise).
     */
    fun reviewPalaceWord(wordId: String, remembered: Boolean) {
        var playChime = false
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.allWordsById[wordId] ?: return
            val nowMs = System.currentTimeMillis()
            val prevCard = cur.cardsById[wordId]
                ?: FsrsCardState(wordId = wordId, isKeyWord = false)
            val isNewCard = prevCard.state == CardState.NEW
            val rating = if (remembered) Rating.GOOD else Rating.AGAIN
            val scheduled = scheduler.schedule(prevCard, rating, nowMs)
            val finalCard = if (!remembered && scheduled.lapses >= 2) {
                scheduled.copy(isKeyWord = true)
            } else {
                scheduled
            }

            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1)
            updatedCards.putAll(cur.cardsById)
            updatedCards[wordId] = finalCard

            val updatedSettings = bumpDailyStats(
                settings = cur.settings,
                rememberedDelta = 0,
                reviewedDelta = 1,
                newWordDelta = if (isNewCard) 1 else 0,
            )
            playChime = updatedSettings.enableSpatialChimes

            _state.value = cur.copy(
                cardsById = updatedCards,
                settings = updatedSettings,
                toastMessage = if (remembered) {
                    "空间回忆成功 · ${finalCard.scheduledDays}天后复习"
                } else {
                    "已缩短间隔 · 建议再驻足巩固"
                }
            )
            snapshotOf(_state.value)
        }
        if (playChime) {
            audioEngine.playQuizFeedback(remembered)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Opens the independent Foldable Duo Book volumetric window from [returnScreen], jumping
     * optionally to zero-based spread [unitIndex] (`0..5`) while keeping the main volumetric
     * UI (Home + Sky Danmaku) active in Shared Space.
     */
    fun openBookFrom(returnScreen: AppScreen, unitIndex: Int? = null) {
        if (returnScreen == AppScreen.SHADOWING_STUDY) {
            shadowingEngine.pause()
        }

        synchronized(stateLock) {
            val cur = _state.value
            val defaultPage = cur.currentShadowingWord?.let { (it.unit - 1).coerceAtLeast(0) } ?: 0
            val maxSpread = maxOf(0, (cur.currentBookWords.size - 1) / ITEMS_PER_SPREAD)
            val targetPage = (unitIndex ?: defaultPage).coerceIn(0, maxSpread)
            val effectiveScreen = if (returnScreen == AppScreen.OPEN_BOOK) AppScreen.HOME else returnScreen
            _state.value = cur.copy(
                returnScreenForBook = effectiveScreen,
                screen = effectiveScreen,
                openBookBrowseMode = BookBrowseMode.BOOK_3D,
                openBookBookmarkTab = BookBookmarkTab.UNIT,
                openBookPageIndex = targetPage,
                openBookSelectedGroup = "Unit ${targetPage + 1}",
                wordBookOpenRequestSeq = cur.wordBookOpenRequestSeq + 1L,
                isShadowingPaused = if (returnScreen == AppScreen.SHADOWING_STUDY) true else cur.isShadowingPaused,
                activeWordDetail = null,
            )
        }
    }

    /**
     * Turns the dual-screen Foldable Duo Book spread by [delta] pages instantly and triggers a subtle chime.
     */
    fun turnBookPage(delta: Int) {
        val changed = synchronized(stateLock) {
            val cur = _state.value
            val filtered = filteredWordsForBookmark(cur)
            val totalPages = maxOf(1, (filtered.size + ITEMS_PER_SPREAD - 1) / ITEMS_PER_SPREAD)
            val nextPage = (cur.openBookPageIndex + delta).coerceIn(0, totalPages - 1)
            val nextGroup = if (cur.openBookBookmarkTab == BookBookmarkTab.UNIT) {
                "Unit ${nextPage + 1}"
            } else {
                cur.openBookSelectedGroup
            }
            _state.value = cur.copy(
                openBookPageIndex = nextPage,
                openBookSelectedGroup = nextGroup
            )
            nextPage != cur.openBookPageIndex
        }
        if (changed && _state.value.settings.enableSpatialChimes) {
            audioEngine.playPageTurnSound()
        }
    }

    /**
     * Jumps to a specific bookmark [tab] and optional [groupLabel] inside the Foldable Duo Book.
     */
    fun jumpBookBookmark(tab: BookBookmarkTab, groupLabel: String? = null) {
        synchronized(stateLock) {
            val cur = _state.value
            var nextPage = 0
            val resolvedGroup = when (tab) {
                BookBookmarkTab.UNIT -> {
                    val parsedUnit = groupLabel?.let { UNIT_NUMBER_REGEX.find(it)?.value?.toIntOrNull() }
                    val maxSpread = maxOf(0, (cur.currentBookWords.size - 1) / ITEMS_PER_SPREAD)
                    nextPage = ((parsedUnit ?: 1) - 1).coerceIn(0, maxSpread)
                    "Unit ${nextPage + 1}"
                }
                BookBookmarkTab.ALPHA -> {
                    val groups = getAlphaGroupsForCurrentBookInternal(cur)
                    if (groupLabel != null && groups.containsKey(groupLabel)) {
                        groupLabel
                    } else {
                        groups.keys.firstOrNull() ?: "A"
                    }
                }
                BookBookmarkTab.KEY_WORDS -> groupLabel ?: "重点词"
                BookBookmarkTab.MEMORY_PALACE -> groupLabel ?: "记忆宫殿"
            }

            _state.value = cur.copy(
                openBookBookmarkTab = tab,
                openBookSelectedGroup = resolvedGroup,
                openBookPageIndex = nextPage
            )
        }
        if (_state.value.settings.enableSpatialChimes) {
            audioEngine.playPageTurnSound()
        }
    }

    /**
     * Highlights [wordId] inside the book / 2D list and optionally speaks its pronunciation.
     */
    fun selectBookRowWord(wordId: String, speak: Boolean = true) {
        val word = _state.value.allWordsById[wordId] ?: return
        _state.update { it.copy(selectedBookRowWordId = wordId) }
        if (speak) {
            audioEngine.speakWordQuick(word)
        }
    }

    /**
     * Switches between the Foldable Duo Book volumetric window and the 2D List window.
     */
    fun switchBookBrowseMode(mode: BookBrowseMode) {
        synchronized(stateLock) {
            _state.update { cur ->
                cur.copy(
                    openBookBrowseMode = mode,
                    wordBookOpenRequestSeq = if (mode == BookBrowseMode.BOOK_3D) {
                        cur.wordBookOpenRequestSeq + 1L
                    } else {
                        cur.wordBookOpenRequestSeq
                    },
                )
            }
        }
    }

    /**
     * Generates quiz questions scoped by [scope] and [countOption] (or explicit [targetWordIds]
     * from word list).
     */
    fun startQuiz(
        mode: QuizMode,
        scope: QuizScope = _state.value.quizState.scope,
        countOption: QuizCountOption = _state.value.quizState.countOption,
        targetWordIds: List<String>? = null,
    ) {
        synchronized(stateLock) {
            val cur = _state.value
            val bookWords = cur.currentBookWords
            if (bookWords.isEmpty()) {
                _state.value = cur.copy(
                    quizState = QuizSessionState(
                        mode = mode,
                        scope = scope,
                        countOption = countOption,
                        targetWordIds = targetWordIds,
                        completed = true,
                    )
                )
                return
            }

            val nowMs = System.currentTimeMillis()
            val startOfTodayMs = LocalDate.now()
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
            val anchoredIds = cur.currentBookMemoryAnchors.map { it.wordId }.toSet()

            val pool = if (!targetWordIds.isNullOrEmpty()) {
                targetWordIds.distinct().mapNotNull { cur.allWordsById[it] }
            } else {
                when (scope) {
                    QuizScope.TODAY_STUDY -> bookWords.filter {
                        (cur.cardsById[it.id]?.lastReviewEpochMs ?: 0L) >= startOfTodayMs
                    }
                    QuizScope.TODAY_REVIEW -> bookWords.filter {
                        val c = cur.cardsById[it.id]
                        c != null && c.lastReviewEpochMs >= startOfTodayMs && c.reps >= 2
                    }
                    QuizScope.MY_VOCAB -> bookWords.filter {
                        resolveWordStatus(cur.cardsById[it.id], it.id in anchoredIds) == WordLearningStatus.VOCAB
                    }
                    QuizScope.LEARNED_WORDS -> bookWords.filter {
                        resolveWordStatus(cur.cardsById[it.id], it.id in anchoredIds) != WordLearningStatus.UNLEARNED
                    }
                    QuizScope.DUE_REVIEW -> bookWords.filter {
                        val c = cur.cardsById[it.id]
                        val st = resolveWordStatus(c, it.id in anchoredIds)
                        st != WordLearningStatus.UNLEARNED && st != WordLearningStatus.MASTERED && c != null && c.dueEpochMs <= nowMs
                    }
                }
            }

            if (pool.isEmpty()) {
                _state.value = cur.copy(
                    quizState = QuizSessionState(
                        mode = mode,
                        scope = scope,
                        countOption = countOption,
                        targetWordIds = targetWordIds,
                        questions = emptyList(),
                        currentIndex = 0,
                        correctCount = 0,
                        revealedAnswer = false,
                        completed = false,
                    )
                )
                return
            }

            val shuffled = pool.shuffled(Random(nowMs))
            val selectedTargets = countOption.limit?.let { shuffled.take(it) } ?: shuffled
            val fallbackPool = cur.allWordsById.values.toList()

            val questions = selectedTargets.map { target ->
                buildQuizQuestion(
                    target = target,
                    mode = mode,
                    primaryPool = bookWords,
                    fallbackPool = fallbackPool
                )
            }

            _state.value = cur.copy(
                quizState = QuizSessionState(
                    mode = mode,
                    scope = scope,
                    countOption = countOption,
                    targetWordIds = targetWordIds,
                    questions = questions,
                    currentIndex = 0,
                    correctCount = 0,
                    revealedAnswer = false,
                    completed = questions.isEmpty()
                )
            )
        }
    }

    /**
     * Reveals the answer for the current question in [QuizSubwindow] (`看答案`) without counting it right.
     */
    fun revealQuizAnswer() {
        val wordToSpeak: WordEntry? = synchronized(stateLock) {
            val cur = _state.value
            val qState = cur.quizState
            val q = qState.questions.getOrNull(qState.currentIndex) ?: return
            _state.value = cur.copy(
                quizState = qState.copy(revealedAnswer = true)
            )
            q.wordEntry
        }
        if (wordToSpeak != null) {
            audioEngine.speakWordQuick(wordToSpeak)
        }
    }

    /**
     * Records the user's answer for the active quiz question, updates FSRS-5 strictly
     * without shortcutting straight to [CardState.MASTERED], and plays feedback chimes.
     */
    fun answerQuizQuestion(selectedIndex: Int) {
        var isCorrect = false
        var playSfx = false
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val qState = cur.quizState
            if (qState.completed) return
            val question = qState.questions.getOrNull(qState.currentIndex) ?: return
            if (question.selectedIndex != null) return

            isCorrect = selectedIndex == question.correctIndex
            val wordEntry = question.wordEntry
            val wordId = wordEntry.id
            val nowMs = System.currentTimeMillis()

            val prevCard = cur.cardsById[wordId]
                ?: FsrsCardState(wordId = wordId, isKeyWord = false)
            val isNewCard = prevCard.state == CardState.NEW

            var absorbedEvent = cur.latestMindAbsorbEvent
            val updatedCard = if (isCorrect) {
                val scheduled = scheduler.schedule(prevCard, Rating.GOOD, nowMs)
                val isCleanRecall = prevCard.reps >= 1 &&
                    prevCard.state != CardState.LEARNING &&
                    prevCard.state != CardState.RELEARNING
                if (isCleanRecall) {
                    absorbedEvent = MindAbsorbEvent(
                        id = mindAbsorbSeq.incrementAndGet(),
                        wordEntry = wordEntry,
                        originHint = "quiz"
                    )
                }
                scheduled
            } else {
                val missCount = (quizMissCounts[wordId] ?: 0) + 1
                quizMissCounts[wordId] = missCount
                val scheduled = scheduler.schedule(prevCard, Rating.AGAIN, nowMs)
                if (missCount >= 2 || scheduled.lapses >= 2) {
                    scheduled.copy(isKeyWord = true)
                } else {
                    scheduled
                }
            }

            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1)
            updatedCards.putAll(cur.cardsById)
            updatedCards[wordId] = updatedCard

            val updatedSettings = bumpDailyStats(
                settings = cur.settings,
                rememberedDelta = if (isCorrect && prevCard.state != CardState.MASTERED && updatedCard.state == CardState.MASTERED) 1 else 0,
                reviewedDelta = 1,
                newWordDelta = if (isNewCard) 1 else 0,
            )
            playSfx = updatedSettings.enableSpatialChimes

            val updatedQuestions = qState.questions.toMutableList()
            updatedQuestions[qState.currentIndex] = question.copy(selectedIndex = selectedIndex)

            _state.value = cur.copy(
                cardsById = updatedCards,
                settings = updatedSettings,
                latestMindAbsorbEvent = absorbedEvent,
                wrongWordIds = if (isCorrect) cur.wrongWordIds - wordId else cur.wrongWordIds + wordId,
                quizState = qState.copy(
                    questions = updatedQuestions,
                    correctCount = qState.correctCount + if (isCorrect) 1 else 0,
                    revealedAnswer = false,
                )
            )
            snapshotOf(_state.value)
        }

        if (playSfx) {
            audioEngine.playQuizFeedback(isCorrect)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Advances to the next quiz question or completes the quiz session.
     */
    fun nextQuizQuestion() {
        synchronized(stateLock) {
            val cur = _state.value
            val qState = cur.quizState
            val nextIdx = qState.currentIndex + 1
            if (nextIdx < qState.questions.size) {
                _state.value = cur.copy(
                    quizState = qState.copy(
                        currentIndex = nextIdx,
                        revealedAnswer = false,
                    )
                )
            } else {
                _state.value = cur.copy(
                    quizState = qState.copy(
                        completed = true,
                        revealedAnswer = false,
                    )
                )
            }
        }
    }

    /**
     * Focuses a detected real-world object, opens/updates its unified read-only word
     * detail card, and speaks its English pronunciation.
     */
    fun selectDetectedCocoObject(cocoLabel: String, speakAloud: Boolean = true) {
        val clean = cocoLabel.trim()
        if (clean.isEmpty()) return
        val curState = _state.value
        val activeLang = curState.currentBookMeta?.language ?: curState.settings.selectedLanguage
        val activeBookId = curState.settings.selectedBookId
        val resolvedMapping = curState.cocoObjects.firstOrNull {
            it.cocoLabel.equals(clean, ignoreCase = true)
        } ?: CocoObjectMapping(
            classId = -1,
            cocoLabel = clean,
            meaningZh = "",
            enWord = clean.replace(Regex("\\s*\\([^)]*\\)\\s*"), "").trim().lowercase(),
            enIpa = "",
            enExtensions = emptyList(),
            jpWord = "",
            jpReading = "",
            jpPitchPattern = emptyList(),
            jpExtensions = emptyList(),
            exampleEn = "",
            exampleJp = "",
        )
        val nextDetail = buildObjectVisionDetail(resolvedMapping, activeLang, activeBookId)
        _state.update { cur ->
            cur.copy(
                activeDetectedCocoLabel = resolvedMapping.cocoLabel,
                activeWordDetail = if (cur.screen == AppScreen.OBJECT_VISION) {
                    nextDetail
                } else {
                    cur.activeWordDetail
                },
                visionWordDetailOpenSeq = if (cur.screen == AppScreen.OBJECT_VISION) {
                    cur.visionWordDetailOpenSeq + 1L
                } else {
                    cur.visionWordDetailOpenSeq
                },
            )
        }
        if (!speakAloud) return
        val spoken = resolvedMapping.enWord.ifBlank { clean }
        if (spoken.isNotEmpty()) {
            audioEngine.speakObjectWordQuick(spoken, Language.EN)
        }
    }

    /**
     * Opens the unified word-meaning detail panel for a pinned/selected Memory Palace word.
     */
    fun openPalaceWordDetail(wordId: String) {
        _state.update { cur ->
            val word = cur.allWordsById[wordId] ?: return@update cur
            val anchor = cur.currentBookMemoryAnchors.firstOrNull { it.wordId == wordId }
            cur.copy(
                selectedBookRowWordId = wordId,
                activeWordDetail = ActiveWordDetail(
                    entry = word,
                    source = WordDetailSource.MEMORY_PALACE,
                    roomLabel = anchor?.resolvedRoom()?.let { "${it.badgeIcon} ${it.displayName}" },
                    anchorLabel = anchor?.label,
                ),
            )
        }
    }

    /**
     * Opens the unified read-only word-meaning detail panel for an Object Vision recognition item.
     */
    fun openObjectVisionWordDetail(mapping: CocoObjectMapping) {
        _state.update { cur ->
            val activeLang = cur.currentBookMeta?.language ?: cur.settings.selectedLanguage
            val detail = buildObjectVisionDetail(mapping, activeLang, cur.settings.selectedBookId)
            cur.copy(
                activeDetectedCocoLabel = mapping.cocoLabel,
                activeWordDetail = detail,
                visionWordDetailOpenSeq = cur.visionWordDetailOpenSeq + 1L,
            )
        }
    }

    /**
     * Opens the unified word-meaning detail panel for a tapped matched word launched in Voice Cannon.
     */
    fun openVoiceCannonWordDetail(wordId: String) {
        _state.update { cur ->
            val word = cur.allWordsById[wordId] ?: return@update cur
            cur.copy(
                selectedBookRowWordId = wordId,
                activeWordDetail = ActiveWordDetail(
                    entry = word,
                    source = WordDetailSource.VOICE_CANNON,
                ),
            )
        }
    }

    /**
     * Updates live high-frequency mic loudness telemetry without mutating global [EchoLociUiState].
     */
    fun updateVoiceCannonLiveVolume(rms: Float, scale: Float) {
        _voiceCannonTelemetry.update { it.copy(rms = rms, scale = scale) }
    }

    /**
     * Updates rapid-fire counter and last launched letter on the isolated telemetry flow
     * so 15Hz bursts never trigger full-stage Compose recomposition.
     */
    fun updateVoiceCannonRapidShotTelemetry(
        launchedCount: Int,
        letter: String,
        scale: Float,
    ) {
        _voiceCannonTelemetry.update {
            it.copy(
                launchedCount = launchedCount,
                lastRapidLetter = letter,
                lastRapidScale = scale,
            )
        }
    }

    /**
     * Updates live telemetry and status for the Voice Cannon sandbox HUD.
     */
    fun updateVoiceCannonHud(
        status: String? = null,
        micActive: Boolean? = null,
        liveRms: Float? = null,
        liveScale: Float? = null,
        lastText: String? = null,
        lastScale: Float? = null,
        launchedCount: Int? = null,
        eyeAimActive: Boolean? = null,
        roomSurfaceCount: Int? = null,
        roomMeshCount: Int? = null,
    ) {
        if (launchedCount != null) {
            _voiceCannonTelemetry.update {
                it.copy(
                    launchedCount = launchedCount,
                    lastRapidLetter = if (launchedCount == 0) "" else it.lastRapidLetter,
                )
            }
        }
        _state.update { cur ->
            val nextStatus = status ?: cur.voiceCannonStatus
            val nextMic = micActive ?: cur.voiceCannonMicActive
            val nextRms = liveRms ?: cur.voiceCannonLiveRms
            val nextLiveScale = liveScale ?: cur.voiceCannonLiveScale
            val nextLastText = lastText ?: cur.voiceCannonLastText
            val nextLastScale = lastScale ?: cur.voiceCannonLastScale
            val nextCount = launchedCount ?: cur.voiceCannonLaunchedCount
            val nextEyeAim = eyeAimActive ?: cur.voiceCannonEyeAimActive
            val nextRoomSurfaces = roomSurfaceCount ?: cur.voiceCannonRoomSurfaceCount
            val nextRoomMeshes = roomMeshCount ?: cur.voiceCannonRoomMeshCount
            if (cur.voiceCannonStatus == nextStatus &&
                cur.voiceCannonMicActive == nextMic &&
                cur.voiceCannonLiveRms == nextRms &&
                cur.voiceCannonLiveScale == nextLiveScale &&
                cur.voiceCannonLastText == nextLastText &&
                cur.voiceCannonLastScale == nextLastScale &&
                cur.voiceCannonLaunchedCount == nextCount &&
                cur.voiceCannonEyeAimActive == nextEyeAim &&
                cur.voiceCannonRoomSurfaceCount == nextRoomSurfaces &&
                cur.voiceCannonRoomMeshCount == nextRoomMeshes
            ) {
                cur
            } else {
                cur.copy(
                    voiceCannonStatus = nextStatus,
                    voiceCannonMicActive = nextMic,
                    voiceCannonLiveRms = nextRms,
                    voiceCannonLiveScale = nextLiveScale,
                    voiceCannonLastText = nextLastText,
                    voiceCannonLastScale = nextLastScale,
                    voiceCannonLaunchedCount = nextCount,
                    voiceCannonEyeAimActive = nextEyeAim,
                    voiceCannonRoomSurfaceCount = nextRoomSurfaces,
                    voiceCannonRoomMeshCount = nextRoomMeshes,
                )
            }
        }
    }

    /**
     * Dispatches a cross-window sample fire request from the Planar control panel to the Stage controller.
     */
    fun requestVoiceCannonSampleFire(scale: Float) {
        _state.update { cur ->
            cur.copy(
                voiceCannonFireRequestSeq = cur.voiceCannonFireRequestSeq + 1L,
                voiceCannonFireRequestScale = scale,
            )
        }
    }

    /**
     * Dispatches a cross-window clear request from the Planar control panel to the Stage controller.
     */
    fun requestVoiceCannonClear() {
        _state.update { cur ->
            cur.copy(voiceCannonClearRequestSeq = cur.voiceCannonClearRequestSeq + 1L)
        }
    }

    /**
     * Enters active 3D play in Voice Cannon with [mode] selected and switches the panel to the
     * head-following tilted Dock.
     */
    fun enterVoiceCannonPlay(mode: VoiceCannonLaunchMode) {
        updateSettings(voiceCannonLaunchMode = mode)
        _state.update { cur ->
            cur.copy(
                voiceCannonInPlay = true,
                magicPlayKind = MagicPlayKind.AGENT,
                voiceAgentHud = cur.voiceAgentHud.copy(bestScore = cur.settings.voiceAgentBestScore),
            )
        }
    }

    /**
     * Exits Voice Cannon / Magic Play active 3D play back to the illustrated hub.
     */
    fun exitVoiceCannonPlay() {
        _state.update { cur ->
            cur.copy(voiceCannonInPlay = false, magicPlayKind = MagicPlayKind.HUB)
        }
    }

    fun selectWordGameKind(kind: WordGameKind) {
        _state.update { cur ->
            cur.copy(
                selectedWordGameKind = kind,
                voiceDefenseHud = cur.voiceDefenseHud.copy(
                    gameKind = kind,
                    lives = if (kind == WordGameKind.DUEL) {
                        if (cur.settings.voiceDefenseDifficulty == VoiceDefenseDifficulty.CHALLENGE) 3 else 5
                    } else {
                        3
                    },
                    maxLives = if (kind == WordGameKind.DUEL) {
                        if (cur.settings.voiceDefenseDifficulty == VoiceDefenseDifficulty.CHALLENGE) 3 else 5
                    } else {
                        3
                    },
                ),
            )
        }
    }

    fun selectDuelStartStage(stageIndex: Int) {
        val clamped = stageIndex.coerceIn(1, com.echoloci.spatial.game.DuelCharacterRoster.characters.size)
        _state.update { cur ->
            cur.copy(selectedDuelStartStage = clamped)
        }
    }

    fun enterMagicPlay(kind: MagicPlayKind, mode: VoiceCannonLaunchMode? = null) {
        if (mode != null) {
            updateSettings(voiceCannonLaunchMode = mode)
        }
        _state.update { cur ->
            cur.copy(
                magicPlayKind = kind,
                voiceCannonInPlay = kind != MagicPlayKind.HUB,
                voiceAgentHud = if (kind == MagicPlayKind.AGENT) {
                    cur.voiceAgentHud.copy(bestScore = cur.settings.voiceAgentBestScore)
                } else {
                    cur.voiceAgentHud
                },
            )
        }
    }

    fun exitMagicPlayToHub() {
        _state.update { cur ->
            cur.copy(magicPlayKind = MagicPlayKind.HUB, voiceCannonInPlay = false)
        }
    }

    fun requestVoiceCannonSpawnBalloons() {
        _state.update { cur ->
            cur.copy(voiceCannonBalloonRequestSeq = cur.voiceCannonBalloonRequestSeq + 1L)
        }
    }

    fun requestVoiceCannonSpawnToys() {
        _state.update { cur ->
            cur.copy(voiceCannonToyRequestSeq = cur.voiceCannonToyRequestSeq + 1L)
        }
    }

    fun toggleVoiceCannonBuoyancy() {
        _state.update { cur ->
            cur.copy(voiceCannonBuoyancyEnabled = !cur.voiceCannonBuoyancyEnabled)
        }
    }

    fun toggleVoiceCannonSpatialMesh() {
        _state.update { cur ->
            cur.copy(voiceCannonShowSpatialMesh = !cur.voiceCannonShowSpatialMesh)
        }
    }

    fun updateVoiceAgentHud(transform: (VoiceAgentHudState) -> VoiceAgentHudState) {
        _state.update { cur ->
            val next = transform(cur.voiceAgentHud)
            if (next == cur.voiceAgentHud) cur else cur.copy(voiceAgentHud = next)
        }
    }

    fun requestVoiceAgentRestart() {
        _state.update { cur ->
            cur.copy(voiceAgentRestartSeq = cur.voiceAgentRestartSeq + 1L)
        }
    }

    fun requestVoiceAgentRecenter() {
        _state.update { cur ->
            cur.copy(voiceAgentRecenterSeq = cur.voiceAgentRecenterSeq + 1L)
        }
    }

    fun requestVoiceAgentTogglePause() {
        _state.update { cur ->
            cur.copy(voiceAgentPauseToggleSeq = cur.voiceAgentPauseToggleSeq + 1L)
        }
    }

    /**
     * Persists a new personal high score for Agent Arcade if exceeded.
     */
    fun recordVoiceAgentBest(score: Int): Boolean {
        val safeScore = score.coerceAtLeast(0)
        val (snapshot, beatScore) = synchronized(stateLock) {
            val cur = _state.value
            val prev = cur.settings
            if (safeScore <= prev.voiceAgentBestScore) {
                return@synchronized null to false
            }
            val updated = prev.copy(voiceAgentBestScore = safeScore)
            _state.value = cur.copy(
                settings = updated,
                voiceAgentHud = cur.voiceAgentHud.copy(
                    bestScore = safeScore,
                    isNewRecord = true,
                ),
            )
            snapshotOf(_state.value) to true
        }
        if (snapshot != null) {
            enqueuePersist(snapshot)
        }
        return beatScore
    }

    /**
     * Updates the reactive Voice Defense HUD state if any field changed.
     */
    fun updateVoiceDefenseHud(transform: (VoiceDefenseHudState) -> VoiceDefenseHudState) {
        _state.update { cur ->
            val next = transform(cur.voiceDefenseHud)
            if (next == cur.voiceDefenseHud) cur else cur.copy(voiceDefenseHud = next)
        }
    }

    /**
     * Persists a new personal high score / highest wave cleared for [difficulty] if exceeded.
     */
    fun recordVoiceDefenseBest(
        difficulty: VoiceDefenseDifficulty,
        score: Int,
        wave: Int,
    ): Boolean {
        val safeScore = score.coerceAtLeast(0)
        val safeWave = wave.coerceAtLeast(0)
        val (snapshot, beatScore) = synchronized(stateLock) {
            val cur = _state.value
            val prev = cur.settings
            val prevBestScore = prev.voiceDefenseBestScoreFor(difficulty)
            val prevBestWave = prev.voiceDefenseBestWaveFor(difficulty)
            val improvedScore = safeScore > prevBestScore
            val improvedWave = safeWave > prevBestWave
            if (!improvedScore && !improvedWave) {
                return@synchronized null to false
            }
            val updated = if (difficulty == VoiceDefenseDifficulty.CHALLENGE) {
                prev.copy(
                    voiceDefenseHardBestScore = maxOf(prev.voiceDefenseHardBestScore, safeScore),
                    voiceDefenseHardBestWave = maxOf(prev.voiceDefenseHardBestWave, safeWave),
                )
            } else {
                prev.copy(
                    voiceDefenseBestScore = maxOf(prev.voiceDefenseBestScore, safeScore),
                    voiceDefenseBestWave = maxOf(prev.voiceDefenseBestWave, safeWave),
                )
            }
            _state.value = cur.copy(
                settings = updated,
                voiceDefenseHud = if (cur.voiceDefenseHud.difficulty == difficulty) {
                    cur.voiceDefenseHud.copy(
                        bestScore = updated.voiceDefenseBestScoreFor(difficulty),
                        bestWave = updated.voiceDefenseBestWaveFor(difficulty),
                    )
                } else {
                    cur.voiceDefenseHud
                },
            )
            snapshotOf(_state.value) to improvedScore
        }
        if (snapshot != null) {
            enqueuePersist(snapshot)
        }
        return beatScore
    }

    /**
     * Selects a Voice Defense difficulty and its paired 3D theme before starting a run.
     */
    fun selectVoiceDefenseDifficulty(difficulty: VoiceDefenseDifficulty) {
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val updated = cur.settings.copy(
                voiceDefenseDifficulty = difficulty,
                voiceDefenseTheme = difficulty.theme,
            )
            _state.value = cur.copy(
                settings = updated,
                voiceDefenseHud = cur.voiceDefenseHud.copy(
                    difficulty = difficulty,
                    theme = difficulty.theme,
                    bestScore = updated.voiceDefenseBestScoreFor(difficulty),
                    bestWave = updated.voiceDefenseBestWaveFor(difficulty),
                    isNewRecord = false,
                ),
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    fun requestVoiceDefenseStart() {
        _state.update { cur ->
            cur.copy(
                voiceDefenseStartSeq = cur.voiceDefenseStartSeq + 1L,
                voiceDefenseHud = cur.voiceDefenseHud.copy(
                    isCountingDown = true,
                    countdownNumber = 3,
                ),
            )
        }
    }

    /**
     * Advances to the next 1v1 Duel stage (clamped to stage 13) after a victory and immediately
     * launches the countdown for the next battle.
     */
    fun advanceVoiceDefenseNextStageAndStart() {
        val totalStages = com.echoloci.spatial.game.DuelCharacterRoster.characters.size
        _state.update { cur ->
            val nextStage = (cur.voiceDefenseHud.wave + 1).coerceIn(1, totalStages)
            cur.copy(
                selectedDuelStartStage = nextStage,
                voiceDefenseStartSeq = cur.voiceDefenseStartSeq + 1L,
                voiceDefenseHud = cur.voiceDefenseHud.copy(
                    isCountingDown = true,
                    countdownNumber = 3,
                ),
            )
        }
    }

    fun requestVoiceDefenseReturnReady() {
        _state.update { cur ->
            cur.copy(
                voiceDefenseInPlay = false,
                voiceDefenseStagePickerOpen = true,
                voiceDefenseReturnReadySeq = cur.voiceDefenseReturnReadySeq + 1L,
                voiceDefenseHud = cur.voiceDefenseHud.copy(
                    phase = com.echoloci.spatial.model.VoiceDefensePhase.READY,
                    isCountingDown = false,
                    countdownNumber = 0,
                ),
            )
        }
    }

    fun requestVoiceDefenseSampleFire(scale: Float) {
        _state.update { cur ->
            cur.copy(
                voiceDefenseSampleFireSeq = cur.voiceDefenseSampleFireSeq + 1L,
                voiceDefenseSampleFireScale = scale,
            )
        }
    }

    fun requestVoiceDefenseHint() {
        _state.update { cur ->
            cur.copy(voiceDefenseHintSeq = cur.voiceDefenseHintSeq + 1L)
        }
    }

    fun requestVoiceDefenseRecenter() {
        _state.update { cur ->
            cur.copy(voiceDefenseRecenterSeq = cur.voiceDefenseRecenterSeq + 1L)
        }
    }

    /**
     * Idempotently ensures [wordId] is in [WordLearningStatus.VOCAB] ("生词本").
     * Unlike [toggleVocabStatus], this NEVER removes a word that is already in My Vocab.
     */
    fun ensureWordInVocab(wordId: String): Boolean {
        if (isObjectVisionWord(wordId)) return false
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.allWordsById[wordId] ?: return false
            val bookId = wordEntry.bookId.ifBlank { cur.settings.selectedBookId }
            val nowMs = System.currentTimeMillis()
            val prevCard = cur.cardsById[wordId] ?: FsrsCardState(wordId = wordId, isKeyWord = false)
            val isAnchored = cur.memoryAnchors.any {
                it.wordId == wordId && (it.resolvedBookId() == bookId || it.resolvedBookId().isBlank())
            }
            val currentStatus = resolveWordStatus(prevCard, isAnchored)
            if (currentStatus == WordLearningStatus.VOCAB) {
                _state.value = cur.copy(
                    toastMessage = "💔 「${wordEntry.word}」已在生词本中",
                )
                return false
            }

            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1).apply {
                putAll(cur.cardsById)
            }
            val safeState = if (prevCard.state == CardState.NEW || prevCard.state == CardState.MASTERED) {
                CardState.LEARNING
            } else {
                prevCard.state
            }
            updatedCards[wordId] = prevCard.copy(
                state = safeState,
                isKeyWord = true,
                inMemoryPalace = false,
                lastReviewEpochMs = maxOf(prevCard.lastReviewEpochMs, nowMs),
            )
            val updatedSettings = if (currentStatus == WordLearningStatus.UNLEARNED) {
                bumpDailyStats(
                    settings = cur.settings,
                    rememberedDelta = 0,
                    reviewedDelta = 1,
                    newWordDelta = 1,
                )
            } else {
                cur.settings
            }
            _state.value = cur.copy(
                cardsById = updatedCards,
                settings = updatedSettings,
                toastMessage = "💔 「${wordEntry.word}」已自动加入生词本",
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
        return true
    }

    /**
     * Dismisses the currently open unified spatial word-meaning detail panel.
     */
    fun dismissWordDetail() {
        _state.update { cur ->
            cur.copy(
                activeWordDetail = null,
                activeDetectedCocoLabel = if (cur.activeWordDetail?.source == WordDetailSource.OBJECT_VISION) {
                    null
                } else {
                    cur.activeDetectedCocoLabel
                },
            )
        }
    }

    private fun buildObjectVisionDetail(
        mapping: CocoObjectMapping,
        language: Language,
        bookId: String,
    ): ActiveWordDetail {
        val synthetic = WordEntry(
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
            exampleZh = "眼前实景物体「${mapping.meaningZh}」（识物学词）",
            etymology = "",
            memoryCue = "眼前实景物体「${mapping.meaningZh}」 · 仅供识别朗读，不加入收藏与记忆宫殿",
            confusables = mapping.enExtensions,
            initialKeyWord = false,
        )
        return ActiveWordDetail(
            entry = synthetic,
            source = WordDetailSource.OBJECT_VISION,
        )
    }

    /**
     * Switches Object Vision between live SecureMR YOLO inference and simulated desk exploration.
     */
    fun setVisionUseLiveCamera(useLiveCamera: Boolean) {
        _state.update {
            it.copy(
                visionUseLiveCamera = useLiveCamera,
                visionPipelineReady = !useLiveCamera,
                visionBackendStatus = if (useLiveCamera) "正在初始化空间视觉与识别模型…" else "模拟桌面模式",
            )
        }
    }

    /**
     * Updates live camera YOLO inference backend status and detected object count.
     */
    fun updateVisionTelemetry(
        backendStatus: String,
        detectedCount: Int,
        detectedLabels: List<String> = emptyList(),
        pipelineReady: Boolean = true,
    ) {
        _state.update { cur ->
            if (cur.visionBackendStatus == backendStatus &&
                cur.visionLiveDetectionsCount == detectedCount &&
                cur.visionDetectedLabels == detectedLabels &&
                cur.visionPipelineReady == pipelineReady
            ) {
                cur
            } else {
                cur.copy(
                    visionBackendStatus = backendStatus,
                    visionLiveDetectionsCount = detectedCount,
                    visionDetectedLabels = detectedLabels,
                    visionPipelineReady = pipelineReady,
                )
            }
        }
    }

    /**
     * Cycles through the 4 post-speech auto-advance modes: `1s -> 5s -> 10s -> manual -> 1s`.
     */
    fun cycleAutoAdvanceMode() {
        val nextMode = _state.value.settings.autoAdvanceMode.next()
        if (nextMode == AutoAdvanceMode.MANUAL) {
            autoAdvanceJob?.cancel()
        }
        updateSettings(autoAdvanceMode = nextMode)
        _state.update {
            it.copy(
                autoAdvanceCountdownSec = if (nextMode == AutoAdvanceMode.MANUAL) null else it.autoAdvanceCountdownSec,
                toastMessage = "切词节奏：${nextMode.displayLabel}",
            )
        }
    }

    /**
     * Cycles through the 4 shadowing 3D text display styles.
     */
    fun cycleShadowingTextMode() {
        val nextMode = _state.value.settings.shadowingTextMode.next()
        updateSettings(shadowingTextMode = nextMode)
        _state.update {
            it.copy(toastMessage = "词体样式：${nextMode.badgeIcon} ${nextMode.shortLabel}")
        }
    }

    /**
     * Cycles through the 5 full-immersion study environments during Shadowing Study.
     */
    fun cycleStudyEnvironment() {
        val nextEnv = _state.value.settings.shadowingEnvironment.next()
        updateSettings(
            shadowingEnvironment = nextEnv,
            activePalaceRoom = nextEnv.toPalaceRoom(),
        )
        _state.update {
            it.copy(toastMessage = "沉浸场景：${nextEnv.badgeIcon} ${nextEnv.displayName}")
        }
    }

    /**
     * Switches the active full-immersion study environment.
     */
    fun selectStudyEnvironment(environment: StudyEnvironment) {
        updateSettings(
            shadowingEnvironment = environment,
            activePalaceRoom = environment.toPalaceRoom(),
        )
        _state.update {
            it.copy(toastMessage = "沉浸场景：${environment.badgeIcon} ${environment.displayName}")
        }
    }

    /**
     * Persists the user's chosen classroom-local `(x, z)` standing position for the 1:1 mentor
     * so future entries into Anime Classroom restore her to the exact same spot.
     */
    fun saveClassroomMentorPosition(localX: Float, localZ: Float) {
        val cx = localX.coerceIn(-3.65f, 3.85f)
        val cz = localZ.coerceIn(-2.85f, 7.20f)
        val snap = synchronized(stateLock) {
            val cur = _state.value
            val next = cur.copy(
                settings = cur.settings.copy(
                    classroomMentorLocalX = cx,
                    classroomMentorLocalZ = cz,
                )
            )
            _state.value = next
            snapshotOf(next)
        }
        enqueuePersist(snap)
    }

    /**
     * Switches the active Memory Palace room (isolated from other rooms and real MR Home).
     */
    fun selectPalaceRoom(room: PalaceRoom) {
        updateSettings(
            activePalaceRoom = room,
            shadowingEnvironment = room.toStudyEnvironment(),
        )
        _state.update { cur ->
            val count = cur.anchorsForCurrentBookInRoom(room).size
            cur.copy(
                pendingPinRoom = room,
                activeWordDetail = if (cur.activeWordDetail?.source == WordDetailSource.MEMORY_PALACE) {
                    null
                } else {
                    cur.activeWordDetail
                },
                toastMessage = "记忆宫殿房间：${room.badgeIcon} ${room.displayName} ($count/${room.maxAnchorsPerBook})",
            )
        }
    }

    /**
     * Performs daily check-in for the Left Today's Tasks panel, updating streak & persistence.
     */
    fun performDailyCheckIn() {
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val today = LocalDate.now()
            val todayStr = today.toString()
            if (cur.settings.isCheckedInToday(todayStr)) {
                _state.value = cur.copy(toastMessage = "今日已完成签到 ✓")
                return
            }
            val lastStr = cur.settings.lastStudyDate.trim()
            val isSameStudyDay = lastStr == todayStr
            val isYesterday = if (lastStr.isNotEmpty() && !isSameStudyDay) {
                runCatching { LocalDate.parse(lastStr).plusDays(1) == today }.getOrDefault(false)
            } else {
                false
            }
            val nextStreak = when {
                isSameStudyDay -> maxOf(1, cur.settings.streakDays)
                lastStr.isEmpty() -> maxOf(1, cur.settings.streakDays)
                isYesterday -> cur.settings.streakDays + 1
                else -> 1
            }
            val updatedSettings = cur.settings.copy(
                lastCheckInDate = todayStr,
                lastStudyDate = todayStr,
                streakDays = nextStreak,
                todayRememberedCount = if (isSameStudyDay) cur.settings.todayRememberedCount else 0,
                todayReviewedCount = if (isSameStudyDay) cur.settings.todayReviewedCount else 0,
                todayNewCount = if (isSameStudyDay) cur.settings.todayNewCount else 0,
                todayStudySeconds = if (isSameStudyDay) cur.settings.todayStudySeconds else 0,
            )
            _state.value = cur.copy(
                settings = updatedSettings,
                toastMessage = "✓ 今日签到成功！已连续打卡 $nextStreak 天",
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Accumulates active study duration in seconds for today's duration task.
     */
    fun addStudyDurationSeconds(deltaSeconds: Int) {
        if (deltaSeconds <= 0) return
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val updatedSettings = bumpDailyStats(
                settings = cur.settings,
                rememberedDelta = 0,
                reviewedDelta = 0,
                studySecondsDelta = deltaSeconds,
            )
            _state.value = cur.copy(settings = updatedSettings)
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Toggles [WordLearningStatus.VOCAB] ("生词本") on [wordId] with strict mutual exclusivity
     * against [WordLearningStatus.MASTERED] ("熟词").
     */
    fun toggleVocabStatus(wordId: String) {
        if (isObjectVisionWord(wordId)) {
            _state.update { it.copy(toastMessage = "识物学词词汇仅供识别朗读，不可加入收藏") }
            return
        }
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.allWordsById[wordId] ?: return
            val bookId = wordEntry.bookId.ifBlank { cur.settings.selectedBookId }
            val nowMs = System.currentTimeMillis()
            val prevCard = cur.cardsById[wordId] ?: FsrsCardState(wordId = wordId, isKeyWord = false)
            val isAnchored = cur.memoryAnchors.any {
                it.wordId == wordId && (it.resolvedBookId() == bookId || it.resolvedBookId().isBlank())
            }
            val currentStatus = resolveWordStatus(prevCard, isAnchored)
            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1).apply {
                putAll(cur.cardsById)
            }
            var updatedAnchors = cur.memoryAnchors
            var updatedSettings = cur.settings
            val toast: String
            if (currentStatus == WordLearningStatus.VOCAB) {
                val safeState = if (prevCard.state == CardState.NEW || prevCard.state == CardState.MASTERED) {
                    CardState.LEARNING
                } else {
                    prevCard.state
                }
                updatedCards[wordId] = prevCard.copy(
                    state = safeState,
                    isKeyWord = false,
                    inMemoryPalace = false,
                    lastReviewEpochMs = maxOf(prevCard.lastReviewEpochMs, nowMs),
                )
                updatedAnchors = cur.memoryAnchors.filterNot {
                    it.wordId == wordId && (it.resolvedBookId() == bookId || it.resolvedBookId().isBlank())
                }
                toast = "已移出生词本"
            } else {
                val safeState = if (prevCard.state == CardState.NEW || prevCard.state == CardState.MASTERED) {
                    CardState.LEARNING
                } else {
                    prevCard.state
                }
                updatedCards[wordId] = prevCard.copy(
                    state = safeState,
                    isKeyWord = true,
                    inMemoryPalace = false,
                    lastReviewEpochMs = maxOf(prevCard.lastReviewEpochMs, nowMs),
                )
                if (currentStatus == WordLearningStatus.UNLEARNED) {
                    updatedSettings = bumpDailyStats(
                        settings = cur.settings,
                        rememberedDelta = 0,
                        reviewedDelta = 1,
                        newWordDelta = 1,
                    )
                }
                toast = "已加入生词本"
            }
            _state.value = cur.copy(
                cardsById = updatedCards,
                memoryAnchors = updatedAnchors,
                settings = updatedSettings,
                toastMessage = toast,
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Toggles [WordLearningStatus.MASTERED] ("熟词 / 已学会") on [wordId] with strict mutual
     * exclusivity against [WordLearningStatus.VOCAB] and removes any Memory Palace anchor.
     */
    fun toggleMasteredStatus(
        wordId: String,
        originHint: String = "study",
        spatialTargetEntity: Entity? = null,
    ) {
        var shouldPlayChime = false
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.allWordsById[wordId] ?: return
            val bookId = wordEntry.bookId.ifBlank { cur.settings.selectedBookId }
            val nowMs = System.currentTimeMillis()
            val prevCard = cur.cardsById[wordId] ?: FsrsCardState(wordId = wordId, isKeyWord = false)
            val isAnchored = cur.memoryAnchors.any {
                it.wordId == wordId && (it.resolvedBookId() == bookId || it.resolvedBookId().isBlank())
            }
            val currentStatus = resolveWordStatus(prevCard, isAnchored)
            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1).apply {
                putAll(cur.cardsById)
            }
            var updatedAnchors = cur.memoryAnchors
            var updatedSettings = cur.settings
            var absorbEvent = cur.latestMindAbsorbEvent
            val toast: String

            if (currentStatus == WordLearningStatus.MASTERED) {
                updatedCards[wordId] = prevCard.copy(
                    state = CardState.REVIEW,
                    isKeyWord = false,
                    inMemoryPalace = false,
                    lastReviewEpochMs = maxOf(prevCard.lastReviewEpochMs, nowMs),
                )
                toast = "已取消已掌握标记"
            } else {
                val scheduled = scheduler.schedule(prevCard, Rating.REMEMBERED, nowMs)
                updatedCards[wordId] = scheduled.copy(
                    state = CardState.MASTERED,
                    isKeyWord = false,
                    inMemoryPalace = false,
                    lastReviewEpochMs = nowMs,
                )
                updatedAnchors = cur.memoryAnchors.filterNot {
                    it.wordId == wordId && (it.resolvedBookId() == bookId || it.resolvedBookId().isBlank())
                }
                updatedSettings = bumpDailyStats(
                    settings = cur.settings,
                    rememberedDelta = 1,
                    reviewedDelta = 1,
                    newWordDelta = if (currentStatus == WordLearningStatus.UNLEARNED) 1 else 0,
                )
                shouldPlayChime = updatedSettings.enableSpatialChimes
                absorbEvent = MindAbsorbEvent(
                    id = mindAbsorbSeq.incrementAndGet(),
                    wordEntry = wordEntry,
                    originHint = originHint,
                )
                toast = "✓ 已标记为已掌握"
            }

            _state.value = cur.copy(
                cardsById = updatedCards,
                memoryAnchors = updatedAnchors,
                settings = updatedSettings,
                latestMindAbsorbEvent = absorbEvent,
                toastMessage = toast,
            )
            snapshotOf(_state.value)
        }
        if (shouldPlayChime) {
            audioEngine.playMindAbsorbChord(spatialTargetEntity)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Marks the active study word as [CardState.MASTERED] when triggered from the top 3D
     * Crystal Checkmark Orb ("注视捏合 · 已学会"), emits the mind-absorb event, plays the
     * confirmation chime, and smoothly advances to the next word (or finishes the group).
     */
    fun markCurrentShadowingMasteredAndAdvance(spatialTargetEntity: Entity? = null) {
        autoAdvanceJob?.cancel()
        stopBrainwashInternal()
        var shouldPlayChime = false
        var shouldRestart = false
        var snapshotToSave: PersistedAppState? = null
        synchronized(stateLock) {
            val cur = _state.value
            val wordEntry = cur.currentShadowingWord ?: return
            val wordId = wordEntry.id
            val bookId = wordEntry.bookId.ifBlank { cur.settings.selectedBookId }
            val nowMs = System.currentTimeMillis()
            val prevCard = cur.cardsById[wordId] ?: FsrsCardState(wordId = wordId, isKeyWord = false)
            val isAnchored = cur.memoryAnchors.any {
                it.wordId == wordId && (it.resolvedBookId() == bookId || it.resolvedBookId().isBlank())
            }
            val currentStatus = resolveWordStatus(prevCard, isAnchored)
            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1).apply {
                putAll(cur.cardsById)
            }
            var updatedAnchors = cur.memoryAnchors
            var updatedSettings = cur.settings
            var absorbEvent = cur.latestMindAbsorbEvent

            if (currentStatus != WordLearningStatus.MASTERED) {
                val scheduled = scheduler.schedule(prevCard, Rating.REMEMBERED, nowMs)
                updatedCards[wordId] = scheduled.copy(
                    state = CardState.MASTERED,
                    isKeyWord = false,
                    inMemoryPalace = false,
                    lastReviewEpochMs = nowMs,
                )
                updatedAnchors = cur.memoryAnchors.filterNot {
                    it.wordId == wordId && (it.resolvedBookId() == bookId || it.resolvedBookId().isBlank())
                }
                updatedSettings = bumpDailyStats(
                    settings = cur.settings,
                    rememberedDelta = 1,
                    reviewedDelta = 1,
                    newWordDelta = if (currentStatus == WordLearningStatus.UNLEARNED) 1 else 0,
                )
                absorbEvent = MindAbsorbEvent(
                    id = mindAbsorbSeq.incrementAndGet(),
                    wordEntry = wordEntry,
                    originHint = "study_orb",
                )
            }
            shouldPlayChime = updatedSettings.enableSpatialChimes

            val hasNext = cur.sessionCursor + 1 < cur.sessionQueueIds.size
            if (hasNext) {
                shouldRestart = true
                _state.value = cur.copy(
                    cardsById = updatedCards,
                    memoryAnchors = updatedAnchors,
                    settings = updatedSettings,
                    latestMindAbsorbEvent = absorbEvent,
                    sessionCursor = cur.sessionCursor + 1,
                    shadowingPhase = ShadowingPhase.IDLE,
                    isShadowingPaused = false,
                    isStayingOnWord = false,
                    classicCheckState = null,
                    autoAdvanceCountdownSec = null,
                    shadowingTransitionDirection = 1,
                    shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
                    toastMessage = "已学会 ✓",
                )
            } else {
                shouldRestart = false
                _state.value = cur.copy(
                    cardsById = updatedCards,
                    memoryAnchors = updatedAnchors,
                    settings = updatedSettings,
                    latestMindAbsorbEvent = absorbEvent,
                    shadowingPhase = ShadowingPhase.COMPLETED,
                    studySessionCompletedSeq = cur.studySessionCompletedSeq + 1L,
                    isShadowingPaused = false,
                    isStayingOnWord = false,
                    classicCheckState = null,
                    autoAdvanceCountdownSec = null,
                    toastMessage = "已学会 ✓ · 本组学习已完成",
                )
            }
            snapshotToSave = snapshotOf(_state.value)
        }
        if (shouldPlayChime) {
            audioEngine.playMindAbsorbChord(spatialTargetEntity)
        }
        snapshotToSave?.let { enqueuePersist(it) }
        if (shouldRestart) {
            shadowingEngine.startOrRestart()
        } else {
            shadowingEngine.stop()
        }
    }

    /**
     * Opens the in-place PICO native paginated Word List screen ([AppScreen.WORD_LIST]) for [section].
     */
    fun openWordListSection(section: WordListSection, initialSubTab: Int = 0) {
        stopShadowingInternal()
        synchronized(stateLock) {
            _state.update { cur ->
                cur.copy(
                    screen = AppScreen.WORD_LIST,
                    activeWordListSection = section,
                    activeWordListSubTab = initialSubTab,
                    inspectedListWordId = null,
                    wordListGroupPickerActive = false,
                    previewedWordListGroup = null,
                    activeWordDetail = null,
                    studyShowLeftList = false,
                )
            }
        }
    }

    /**
     * Switches the active pagination tab inside [AppScreen.WORD_LIST] and closes any side detail wing.
     */
    fun selectWordListSubTab(tabIndex: Int) {
        _state.update { cur ->
            cur.copy(
                activeWordListSubTab = tabIndex,
                inspectedListWordId = null,
                wordListGroupPickerActive = false,
                previewedWordListGroup = null,
            )
        }
    }

    /**
     * Opens or closes the lightweight Right Detail Wing (方案 2) inside [AppScreen.WORD_LIST].
     */
    fun inspectWordListItem(wordId: String?) {
        val word = wordId?.let { _state.value.allWordsById[it] }
        _state.update { cur ->
            cur.copy(
                inspectedListWordId = wordId,
                previewedWordListGroup = null,
                selectedBookRowWordId = wordId ?: cur.selectedBookRowWordId,
            )
        }
        if (word != null) {
            audioEngine.speakWordQuick(word)
        }
    }

    fun setWordListGroupPickerActive(active: Boolean) {
        _state.update { cur ->
            cur.copy(
                wordListGroupPickerActive = active,
                inspectedListWordId = null,
                previewedWordListGroup = if (active) cur.previewedWordListGroup else null,
            )
        }
    }

    fun previewWordListGroup(title: String, wordIds: List<String>) {
        _state.update { cur ->
            cur.copy(
                inspectedListWordId = null,
                previewedWordListGroup = WordListGroupPreview(title = title, wordIds = wordIds),
            )
        }
    }

    fun clearWordListGroupPreview() {
        _state.update { it.copy(previewedWordListGroup = null) }
    }

    /**
     * Toggles visibility of the Left Study Queue drawer panel in [AppScreen.SHADOWING_STUDY].
     */
    fun toggleStudyLeftList() {
        _state.update { it.copy(studyShowLeftList = !it.studyShowLeftList) }
    }

    /**
     * Toggles gentle slow-speed pronunciation in [AppScreen.SHADOWING_STUDY].
     */
    fun toggleSlowPlayback() {
        val isStudying = synchronized(stateLock) {
            val cur = _state.value
            _state.value = cur.copy(
                isSlowPlayback = !cur.isSlowPlayback,
                toastMessage = if (!cur.isSlowPlayback) "已切换慢速发音" else "已恢复标准语速",
            )
            cur.screen == AppScreen.SHADOWING_STUDY && cur.currentShadowingWord != null
        }
        if (isStudying) {
            shadowingEngine.startOrRestart(skipInitialLead = true)
        }
    }

    /**
     * Batch-marks up to [wordIds] as [CardState.MASTERED] from `在学词单`.
     */
    fun batchMarkMastered(wordIds: List<String>) {
        if (wordIds.isEmpty()) return
        var shouldPlayChime = false
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val nowMs = System.currentTimeMillis()
            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size + wordIds.size).apply {
                putAll(cur.cardsById)
            }
            val targetSet = wordIds.toSet()
            var markedCount = 0
            for (wid in targetSet) {
                val entry = cur.allWordsById[wid] ?: continue
                val prev = updatedCards[wid] ?: FsrsCardState(wordId = wid, isKeyWord = false)
                if (prev.state == CardState.MASTERED) continue
                val scheduled = scheduler.schedule(prev, Rating.REMEMBERED, nowMs)
                updatedCards[wid] = scheduled.copy(
                    state = CardState.MASTERED,
                    isKeyWord = false,
                    inMemoryPalace = false,
                    lastReviewEpochMs = nowMs,
                )
                markedCount++
            }
            if (markedCount == 0) return
            val updatedAnchors = cur.memoryAnchors.filterNot { it.wordId in targetSet }
            val updatedSettings = bumpDailyStats(
                settings = cur.settings,
                rememberedDelta = markedCount,
                reviewedDelta = markedCount,
            )
            shouldPlayChime = updatedSettings.enableSpatialChimes
            _state.value = cur.copy(
                cardsById = updatedCards,
                memoryAnchors = updatedAnchors,
                settings = updatedSettings,
                toastMessage = "已批量标记 $markedCount 个单词为已掌握 ✓",
            )
            snapshotOf(_state.value)
        }
        if (shouldPlayChime) {
            audioEngine.playMindAbsorbChord(null)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Clears historical wrong-word markers in the active book.
     */
    fun clearWrongWords() {
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val bookWordIds = cur.currentBookWords.map { it.id }.toSet()
            val updatedCards = HashMap<String, FsrsCardState>(cur.cardsById.size).apply {
                putAll(cur.cardsById)
            }
            for (wid in bookWordIds) {
                val c = updatedCards[wid] ?: continue
                if (c.lapses > 0 || c.state == CardState.RELEARNING) {
                    updatedCards[wid] = c.copy(
                        lapses = 0,
                        state = if (c.state == CardState.RELEARNING) CardState.REVIEW else c.state,
                    )
                }
            }
            _state.value = cur.copy(
                cardsById = updatedCards,
                wrongWordIds = cur.wrongWordIds - bookWordIds,
                toastMessage = "已清空本词本记录 ✓",
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Jumps directly to word at [index] inside the active study queue.
     */
    fun jumpToShadowingIndex(index: Int) {
        autoAdvanceJob?.cancel()
        stopBrainwashInternal()
        val restart = synchronized(stateLock) {
            val cur = _state.value
            if (cur.sessionQueueIds.isEmpty()) return@synchronized false
            val target = index.coerceIn(0, cur.sessionQueueIds.lastIndex)
            val dir = when {
                target > cur.sessionCursor -> 1
                target < cur.sessionCursor -> -1
                else -> 0
            }
            _state.value = cur.copy(
                sessionCursor = target,
                shadowingPhase = ShadowingPhase.IDLE,
                isShadowingPaused = false,
                isStayingOnWord = false,
                classicCheckState = null,
                autoAdvanceCountdownSec = null,
                shadowingTransitionDirection = dir,
                shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
            )
            true
        }
        if (restart) {
            shadowingEngine.startOrRestart(skipInitialLead = true)
        }
    }

    /**
     * Launches the 4-Part 3D Study screen on an ordered group of [wordIds] ("刷词" mode),
     * optionally starting directly on [startWordId].
     */
    fun startOrderedGroupStudy(
        wordIds: List<String>,
        sourceLabel: String,
        startWordId: String? = null,
    ) {
        stopShadowingInternal()
        val shouldStart = synchronized(stateLock) {
            val cur = _state.value
            val validIds = wordIds.distinct().filter { cur.allWordsById.containsKey(it) }
            if (validIds.isEmpty()) {
                _state.value = cur.copy(toastMessage = "${sourceLabel}暂无可刷单词")
                return@synchronized false
            }
            val startIdx = if (startWordId != null) {
                validIds.indexOf(startWordId).coerceAtLeast(0)
            } else {
                0
            }
            _state.value = cur.copy(
                screen = AppScreen.SHADOWING_STUDY,
                sessionQueueIds = validIds,
                sessionCursor = startIdx,
                shadowingPhase = ShadowingPhase.IDLE,
                isShadowingPaused = false,
                isStayingOnWord = false,
                isSlowPlayback = false,
                studyShowLeftList = false,
                inspectedListWordId = null,
                autoAdvanceCountdownSec = null,
                activeWordDetail = null,
                classicCheckState = null,
                classicWordsSinceCheck = 0,
                brainwashLoopRemaining = 0,
                shadowingTransitionDirection = 0,
                shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
            )
            true
        }
        if (shouldStart) {
            scheduleDelayedStudyStart()
        }
    }

    /**
     * Immediately starts Study from Home using [UserSettings.wordsPerSession] (`5/10/15/20/30`)
     * or [UserSettings.reviewGroupSize] (`10/20/30/50`) when [dueOnly] is true.
     */
    fun startStudyFromHome(dueOnly: Boolean = false) {
        val curSettings = _state.value.settings
        val count = if (dueOnly) {
            normalizeReviewGroupSize(curSettings.reviewGroupSize)
        } else {
            normalizeStudyGroupSize(curSettings.wordsPerSession)
        }
        startShadowingSession(
            SessionConfig(
                scope = if (dueOnly) StudyScope.DUE_REVIEW_ONLY else StudyScope.SMART_MIX,
                targetCount = count,
            )
        )
    }

    /**
     * Updates the user's preferred presentation mode ("我的生词": list vs 3D Memory Palace).
     */
    fun setPreferredMyVocabMode(mode: MyVocabMode) {
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            if (cur.settings.preferredMyVocabMode == mode) return
            val updatedSettings = cur.settings.copy(preferredMyVocabMode = mode)
            _state.value = cur.copy(settings = updatedSettings)
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Emits a transient toast banner message on stage.
     */
    fun showTransientToast(message: String) {
        _state.update { it.copy(toastMessage = message) }
    }

    /**
     * Updates user study & audio preferences and persists them cleanly.
     */
    fun updateSettings(
        dailyGoal: Int? = null,
        wordsPerSession: Int? = null,
        reviewGroupSize: Int? = null,
        classicStudyMode: Boolean? = null,
        shuffleStudyOrder: Boolean? = null,
        prioritizeMyVocab: Boolean? = null,
        enableChineseReading: Boolean? = null,
        wordRepeatCount: Int? = null,
        enableExampleReading: Boolean? = null,
        exampleRepeatCount: Int? = null,
        pauseSeconds: Float? = null,
        playbackSpeed: Float? = null,
        enableSpatialChimes: Boolean? = null,
        enableSpatialSpeech: Boolean? = null,
        enableAutoNext: Boolean? = null,
        autoAdvanceMode: AutoAdvanceMode? = null,
        shadowingTextMode: ShadowingTextDisplayMode? = null,
        shadowingFontStyle: ShadowingFontStyle? = null,
        shadowingTextColor: ShadowingTextColor? = null,
        showPalaceNotesAlways: Boolean? = null,
        shadowingEnvironment: StudyEnvironment? = null,
        activePalaceRoom: PalaceRoom? = null,
        enableDualVoiceAlternation: Boolean? = null,
        voiceCannonWordByWord: Boolean? = null,
        voiceCannonLaunchMode: VoiceCannonLaunchMode? = null,
        voiceDefenseTheme: VoiceDefenseTheme? = null,
    ) {
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            val prev = cur.settings
            val resolvedAutoMode = when {
                autoAdvanceMode != null -> autoAdvanceMode
                enableAutoNext != null -> if (enableAutoNext) {
                    if (prev.autoAdvanceMode == AutoAdvanceMode.MANUAL) AutoAdvanceMode.IMMEDIATE_1S
                    else prev.autoAdvanceMode
                } else {
                    AutoAdvanceMode.MANUAL
                }
                else -> prev.autoAdvanceMode
            }
            val resolvedLaunchMode = when {
                voiceCannonLaunchMode != null -> voiceCannonLaunchMode
                voiceCannonWordByWord != null -> if (voiceCannonWordByWord) {
                    VoiceCannonLaunchMode.WORD_BY_WORD
                } else {
                    VoiceCannonLaunchMode.PHRASE
                }
                else -> prev.voiceCannonLaunchMode
            }
            val resolvedWordByWord = voiceCannonWordByWord
                ?: if (voiceCannonLaunchMode != null) {
                    resolvedLaunchMode == VoiceCannonLaunchMode.WORD_BY_WORD
                } else {
                    prev.voiceCannonWordByWord
                }
            val updated = prev.copy(
                dailyGoal = (dailyGoal ?: prev.dailyGoal).coerceIn(5, 200),
                wordsPerSession = normalizeStudyGroupSize(wordsPerSession ?: prev.wordsPerSession),
                reviewGroupSize = normalizeReviewGroupSize(reviewGroupSize ?: prev.reviewGroupSize),
                classicStudyMode = classicStudyMode ?: prev.classicStudyMode,
                shuffleStudyOrder = shuffleStudyOrder ?: prev.shuffleStudyOrder,
                prioritizeMyVocab = prioritizeMyVocab ?: prev.prioritizeMyVocab,
                enableChineseReading = enableChineseReading ?: prev.enableChineseReading,
                wordRepeatCount = (wordRepeatCount ?: prev.wordRepeatCount).coerceIn(1, 3),
                enableExampleReading = enableExampleReading ?: prev.enableExampleReading,
                exampleRepeatCount = (exampleRepeatCount ?: prev.exampleRepeatCount).coerceIn(1, 3),
                pauseSeconds = (pauseSeconds ?: prev.pauseSeconds).coerceIn(0.3f, 5.0f),
                playbackSpeed = (playbackSpeed ?: prev.playbackSpeed).coerceIn(0.6f, 1.8f),
                enableSpatialChimes = enableSpatialChimes ?: prev.enableSpatialChimes,
                enableSpatialSpeech = enableSpatialSpeech ?: prev.enableSpatialSpeech,
                enableAutoNext = resolvedAutoMode != AutoAdvanceMode.MANUAL,
                autoAdvanceMode = resolvedAutoMode,
                shadowingTextMode = shadowingTextMode ?: prev.shadowingTextMode,
                shadowingFontStyle = shadowingFontStyle ?: prev.shadowingFontStyle,
                shadowingTextColor = shadowingTextColor ?: prev.shadowingTextColor,
                showPalaceNotesAlways = showPalaceNotesAlways ?: prev.showPalaceNotesAlways,
                shadowingEnvironment = shadowingEnvironment ?: prev.shadowingEnvironment,
                activePalaceRoom = activePalaceRoom ?: prev.activePalaceRoom,
                enableDualVoiceAlternation = enableDualVoiceAlternation ?: prev.enableDualVoiceAlternation,
                voiceCannonWordByWord = resolvedWordByWord,
                voiceCannonLaunchMode = resolvedLaunchMode,
                voiceDefenseTheme = voiceDefenseTheme ?: prev.voiceDefenseTheme,
            )
            _state.value = cur.copy(
                settings = updated,
                voiceDefenseHud = if (voiceDefenseTheme != null) {
                    cur.voiceDefenseHud.copy(theme = updated.voiceDefenseTheme)
                } else {
                    cur.voiceDefenseHud
                },
            )
            audioEngine.setSpatialSpeechEnabled(updated.enableSpatialSpeech)
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)
    }

    /**
     * Switches the active pre-rendered English voice pack, persists the selection, and plays a short preview.
     */
    fun setSelectedEnVoice(voiceId: String) {
        val clean = voiceId.trim()
        val (snapshot, displayLabel, speed) = synchronized(stateLock) {
            val cur = _state.value
            val updated = cur.settings.copy(selectedEnVoiceId = clean)
            val label = cur.availableVoices.firstOrNull { it.id == clean }?.displayName ?: clean
            _state.value = cur.copy(
                settings = updated,
                toastMessage = "🎙️ 已切换英文音色：$label",
            )
            audioEngine.setSelectedVoiceIds(updated.selectedEnVoiceId, updated.selectedZhVoiceId)
            Triple(snapshotOf(_state.value), label, updated.playbackSpeed)
        }
        enqueuePersist(snapshot)
        if (displayLabel.isNotBlank()) {
            storeScope.launch {
                audioEngine.stopSpeech()
                audioEngine.speakTextAndWait("academic", Locale.US, speed)
            }
        }
    }

    /**
     * Switches the active pre-rendered Chinese voice pack, persists the selection, and plays a short preview.
     */
    fun setSelectedZhVoice(voiceId: String) {
        val clean = voiceId.trim()
        val (snapshot, displayLabel, speed) = synchronized(stateLock) {
            val cur = _state.value
            val updated = cur.settings.copy(selectedZhVoiceId = clean)
            val label = cur.availableVoices.firstOrNull { it.id == clean }?.displayName ?: clean
            _state.value = cur.copy(
                settings = updated,
                toastMessage = "🎙️ 已切换中文音色：$label",
            )
            audioEngine.setSelectedVoiceIds(updated.selectedEnVoiceId, updated.selectedZhVoiceId)
            Triple(snapshotOf(_state.value), label, updated.playbackSpeed)
        }
        enqueuePersist(snapshot)
        if (displayLabel.isNotBlank()) {
            storeScope.launch {
                audioEngine.stopSpeech()
                audioEngine.speakChineseAndWait("学术的，学院的，教学的", speed)
            }
        }
    }

    /**
     * Toggles word-anchored 3D positional spatial speech audio on or off and shows a toast.
     */
    fun toggleSpatialSpeech() {
        val nextEnabled = !_state.value.settings.enableSpatialSpeech
        updateSettings(enableSpatialSpeech = nextEnabled)
        val msg = if (nextEnabled) {
            "🔊 朗读空间音频已开启（声随词动）"
        } else {
            "🔇 朗读空间音频已关闭（平面朗读）"
        }
        _state.update { it.copy(toastMessage = msg) }
    }

    /**
     * Anchors positional word speech audio to the supplied 3D word [entity] (or clears when null).
     */
    fun setSpatialSpeechAnchor(entity: Entity?) {
        audioEngine.setSpatialSpeechTargetEntity(entity)
    }

    /**
     * Marks a [MindAbsorbEvent] as consumed by the 3D absorption orb animation.
     */
    fun consumeMindAbsorbEvent(id: Long) {
        _state.update { cur ->
            if (cur.latestMindAbsorbEvent?.id == id) {
                cur.copy(latestMindAbsorbEvent = null)
            } else {
                cur
            }
        }
    }

    /**
     * Clears any transient toast banner message.
     */
    fun clearToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    /**
     * Returns the 7-day FSRS review load forecast (`dayOffset = 0..6`).
     */
    fun getForecast7Days(): List<ForecastDay> {
        return scheduler.forecast7Days(_state.value.cardsById.values, System.currentTimeMillis())
    }

    /**
     * Slices the currently active Open Book tab & group into a two-page [SpreadPage] of [WordEntry].
     */
    fun getCurrentSpreadWords(): SpreadPage<WordEntry> {
        val cur = _state.value
        val filtered = filteredWordsForBookmark(cur)
        val metas = filtered.map { it.toWordIndexMeta(cur.cardsById[it.id]) }
        val metaSpread = StudyQueueBuilder.getUnitSpread(
            words = metas,
            pageIndex = cur.openBookPageIndex,
            itemsPerSpread = ITEMS_PER_SPREAD
        )
        val byId = cur.allWordsById
        return SpreadPage(
            pageIndex = metaSpread.pageIndex,
            totalPages = metaSpread.totalPages,
            leftItems = metaSpread.leftItems.mapNotNull { byId[it.wordId] },
            rightItems = metaSpread.rightItems.mapNotNull { byId[it.wordId] }
        )
    }

    /**
     * Groups the current book's words by canonical `A..Z` or Japanese gojuon row (`あ..わ`).
     */
    fun getAlphaGroupsForCurrentBook(): Map<String, List<WordEntry>> {
        return getAlphaGroupsForCurrentBookInternal(_state.value)
    }

    /**
     * Releases audio, shadowing, persistence, and coroutine resources.
     */
    fun dispose() {
        autoAdvanceJob?.cancel()
        shadowingEngine.stop()
        audioEngine.release()
        persistChannel.close()
        storeScope.cancel()
    }

    private fun handleShadowingCycleCompleted(completedWord: WordEntry) {
        var delayMsToWait: Long? = null
        val snapshot = synchronized(stateLock) {
            val cur = _state.value
            if (cur.screen != AppScreen.SHADOWING_STUDY || cur.currentShadowingWord?.id != completedWord.id) {
                return
            }
            val updatedSettings = bumpDailyStats(
                settings = cur.settings,
                rememberedDelta = 0,
                reviewedDelta = 1
            )
            val hasNext = cur.sessionCursor + 1 < cur.sessionQueueIds.size
            delayMsToWait = if (hasNext) updatedSettings.autoAdvanceMode.delayMs else null

            val toast = if (!hasNext) "本组跟读队列已完成" else cur.toastMessage
            _state.value = cur.copy(
                settings = updatedSettings,
                autoAdvanceCountdownSec = null,
                toastMessage = toast
            )
            snapshotOf(_state.value)
        }
        enqueuePersist(snapshot)

        val waitMs = delayMsToWait ?: return
        autoAdvanceJob?.cancel()
        autoAdvanceJob = storeScope.launch {
            val totalSeconds = (waitMs / 1000L).toInt().coerceAtLeast(1)
            for (remaining in totalSeconds downTo 1) {
                val stillValid = synchronized(stateLock) {
                    val cur = _state.value
                    val ok = cur.screen == AppScreen.SHADOWING_STUDY &&
                        !cur.isStayingOnWord &&
                        !cur.isShadowingPaused &&
                        cur.currentShadowingWord?.id == completedWord.id &&
                        cur.settings.autoAdvanceMode.delayMs != null &&
                        cur.sessionCursor + 1 < cur.sessionQueueIds.size
                    if (ok) {
                        _state.value = cur.copy(autoAdvanceCountdownSec = remaining)
                    } else {
                        _state.value = cur.copy(autoAdvanceCountdownSec = null)
                    }
                    ok
                }
                if (!stillValid) return@launch
                delay(1000L)
            }

            var autoSnapshot: PersistedAppState? = null
            val moved = synchronized(stateLock) {
                val cur = _state.value
                if (cur.screen != AppScreen.SHADOWING_STUDY ||
                    cur.isStayingOnWord ||
                    cur.isShadowingPaused ||
                    cur.currentShadowingWord?.id != completedWord.id ||
                    cur.settings.autoAdvanceMode.delayMs == null ||
                    cur.sessionCursor + 1 >= cur.sessionQueueIds.size
                ) {
                    _state.value = cur.copy(autoAdvanceCountdownSec = null)
                    false
                } else {
                    val (nextCards, nextSettings) = promoteUnlearnedWordIfNeeded(cur, completedWord.id)
                    _state.value = cur.copy(
                        cardsById = nextCards,
                        settings = nextSettings,
                        sessionCursor = cur.sessionCursor + 1,
                        shadowingPhase = ShadowingPhase.IDLE,
                        autoAdvanceCountdownSec = null,
                        shadowingTransitionDirection = 1,
                        shadowingTransitionSeq = shadowingTransitionCounter.incrementAndGet(),
                    )
                    if (nextCards !== cur.cardsById) {
                        autoSnapshot = snapshotOf(_state.value)
                    }
                    true
                }
            }
            autoSnapshot?.let { enqueuePersist(it) }
            if (moved) {
                shadowingEngine.startOrRestart()
            }
        }
    }

    private fun promoteUnlearnedWordIfNeeded(
        cur: EchoLociUiState,
        wordId: String,
    ): Pair<Map<String, FsrsCardState>, UserSettings> {
        val nowMs = System.currentTimeMillis()
        val prevCard = cur.cardsById[wordId] ?: FsrsCardState(wordId = wordId, isKeyWord = false)
        val isAnchored = cur.currentBookMemoryAnchors.any { it.wordId == wordId }
        if (resolveWordStatus(prevCard, isAnchored) != WordLearningStatus.UNLEARNED) {
            return cur.cardsById to cur.settings
        }
        val scheduled = scheduler.schedule(prevCard, Rating.GOOD, nowMs)
        val learnedCard = scheduled.copy(
            state = if (scheduled.state == CardState.NEW || scheduled.state == CardState.MASTERED) {
                CardState.LEARNING
            } else {
                scheduled.state
            },
            isKeyWord = false,
            inMemoryPalace = false,
            lastReviewEpochMs = nowMs,
        )
        val nextCards = HashMap<String, FsrsCardState>(cur.cardsById.size + 1).apply {
            putAll(cur.cardsById)
            put(wordId, learnedCard)
        }
        val nextSettings = bumpDailyStats(
            settings = cur.settings,
            rememberedDelta = 0,
            reviewedDelta = 1,
            newWordDelta = 1,
        )
        return nextCards to nextSettings
    }

    private fun stopShadowingInternal() {
        delayedStudyStartJob?.cancel()
        delayedStudyStartJob = null
        pendingClassroomStudyDelayMs = 0L
        autoAdvanceJob?.cancel()
        autoAdvanceJob = null
        brainwashJob?.cancel()
        brainwashJob = null
        _state.update { it.copy(autoAdvanceCountdownSec = null, brainwashLoopRemaining = 0) }
        shadowingEngine.stop()
    }

    private fun getAlphaGroupsForCurrentBookInternal(cur: EchoLociUiState): Map<String, List<WordEntry>> {
        val metas = cur.currentBookWords.map { it.toWordIndexMeta(cur.cardsById[it.id]) }
        val groupedMetas = StudyQueueBuilder.groupByAlphaOrGojuon(metas)
        val byId = cur.allWordsById
        val result = LinkedHashMap<String, List<WordEntry>>(groupedMetas.size)
        for ((key, items) in groupedMetas) {
            result[key] = items.mapNotNull { byId[it.wordId] }
        }
        return result
    }

    private fun filteredWordsForBookmark(cur: EchoLociUiState): List<WordEntry> {
        val bookWords = cur.currentBookWords
        return when (cur.openBookBookmarkTab) {
            BookBookmarkTab.UNIT -> {
                bookWords.sortedWith(compareBy<WordEntry>({ it.unit }, { it.orderInUnit }))
            }
            BookBookmarkTab.ALPHA -> {
                val groups = getAlphaGroupsForCurrentBookInternal(cur)
                groups[cur.openBookSelectedGroup] ?: groups.values.firstOrNull().orEmpty()
            }
            BookBookmarkTab.KEY_WORDS -> {
                bookWords.filter { cur.cardsById[it.id]?.isKeyWord ?: false }
            }
            BookBookmarkTab.MEMORY_PALACE -> {
                val anchoredIds = cur.currentBookMemoryAnchors.map { it.wordId }.toSet()
                bookWords.filter {
                    (cur.cardsById[it.id]?.inMemoryPalace == true) || it.id in anchoredIds
                }
            }
        }
    }

    private fun buildQuizQuestion(
        target: WordEntry,
        mode: QuizMode,
        primaryPool: List<WordEntry>,
        fallbackPool: List<WordEntry>
    ): QuizQuestion {
        val rng = Random(System.nanoTime())
        val distractorCandidates = (primaryPool.shuffled(rng) + fallbackPool.shuffled(rng))
            .filter { it.id != target.id }

        val (correctValue, distractors) = when (mode) {
            QuizMode.MEANING_CHOICE -> {
                val correct = target.meaningZh.ifBlank { target.word }
                val picks = distractorCandidates
                    .map { it.meaningZh }
                    .filter { it.isNotBlank() && it != correct }
                    .distinct()
                    .take(3)
                correct to picks
            }
            QuizMode.WORD_CHOICE -> {
                val correct = target.word
                val picks = distractorCandidates
                    .map { it.word }
                    .filter { it.isNotBlank() && !it.equals(correct, ignoreCase = true) }
                    .distinct()
                    .take(3)
                correct to picks
            }
        }

        val options = (listOf(correctValue) + distractors).distinct().shuffled(rng)
        val correctIdx = options.indexOf(correctValue).coerceAtLeast(0)
        return QuizQuestion(
            wordEntry = target,
            mode = mode,
            options = options,
            correctIndex = correctIdx
        )
    }

    /**
     * Switches the active 2D/3D Magical Girl companion mentor if unlocked by default, persisted
     * state, or current learning achievements, and persists any newly earned unlocks.
     */
    fun selectCompanionMentor(mentorId: String): Boolean {
        val spec = com.echoloci.spatial.model.CompanionMentorCatalog.byId(mentorId)
        val snapshotToSave = synchronized(stateLock) {
            val cur = _state.value
            val unlocked = com.echoloci.spatial.model.CompanionMentorCatalog.isUnlocked(spec, cur)
            if (!unlocked) {
                return@synchronized null
            }
            val nextUnlocked = LinkedHashSet<String>(cur.settings.unlockedCompanionIds).apply {
                add(spec.id)
                for (candidate in com.echoloci.spatial.model.CompanionMentorCatalog.ALL) {
                    if (com.echoloci.spatial.model.CompanionMentorCatalog.isUnlocked(candidate, cur)) {
                        add(candidate.id)
                    }
                }
            }
            val nextSettings = cur.settings.copy(
                selectedCompanionId = spec.id,
                unlockedCompanionIds = nextUnlocked,
            )
            val next = cur.copy(settings = nextSettings)
            _state.value = next
            snapshotOf(next)
        } ?: return false
        enqueuePersist(snapshotToSave)
        return true
    }

    private fun stopCompanionMediaPlayerLocked() {
        val player = companionMediaPlayer
        companionMediaPlayer = null
        if (player != null) {
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.release() }
        }
    }

    /**
     * Stops any in-flight companion audio/TTS and immediately resumes shadowing study if it was
     * paused for the mentor's utterance.
     */
    fun stopCompanionSpeechAndResumeStudy() {
        companionResumeJob?.cancel()
        companionResumeJob = null
        synchronized(companionTtsLock) {
            pendingCompanionSpeech = null
            stopCompanionMediaPlayerLocked()
            runCatching { companionTts?.stop() }
        }
        finishCompanionSpeechResume()
    }

    private fun finishCompanionSpeechResume() {
        companionResumeJob?.cancel()
        companionResumeJob = null
        val shouldResume = synchronized(companionTtsLock) {
            val wasPaused = companionPausedStudy
            companionPausedStudy = false
            wasPaused
        }
        if (shouldResume) {
            resumeShadowingAfterOverlay()
        }
    }

    /**
     * Speaks a companion mentor Chinese line, preferring the pre-generated Qwen3-TTS MP3 asset
     * at [assetPath] (`assets/companion_voices/{id}/...mp3`) and falling back to Android system
     * TTS if the asset is unavailable.
     * When [pauseStudyWhileSpeaking] is true and study audio is active, pauses the study speech
     * flow while the mentor speaks and automatically resumes once she finishes.
     */
    fun speakCompanionLine(
        text: String,
        assetPath: String? = null,
        pauseStudyWhileSpeaking: Boolean = false,
        playBurstSfx: Boolean = false,
        playChime: Boolean = true,
    ) {
        val clean = text.trim()
        if (clean.isEmpty() && assetPath.isNullOrBlank()) return

        if (playBurstSfx && _state.value.settings.enableSpatialChimes) {
            audioEngine.playDuelArmorBreak()
        }

        val awaitingInitialDelay = pendingClassroomStudyDelayMs > 0L || delayedStudyStartJob?.isActive == true
        if (pauseStudyWhileSpeaking &&
            _state.value.screen == AppScreen.SHADOWING_STUDY &&
            !awaitingInitialDelay &&
            shadowingEngine.isRunning
        ) {
            val pausedNow = pauseShadowingForOverlay()
            if (pausedNow) {
                synchronized(companionTtsLock) {
                    companionPausedStudy = true
                }
            }
            audioEngine.stopSpeech()
            companionResumeJob?.cancel()
            val fallbackMs = (clean.length * 240L + 1100L).coerceIn(1600L, 4800L)
            companionResumeJob = storeScope.launch {
                delay(fallbackMs)
                finishCompanionSpeechResume()
            }
        }

        val normalizedAsset = assetPath?.trim().orEmpty()
        if (normalizedAsset.isNotEmpty()) {
            val afd = runCatching { appContext.assets.openFd(normalizedAsset) }.getOrNull()
            if (afd != null) {
                val started = runCatching {
                    val mp = MediaPlayer()
                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                    mp.setOnCompletionListener { player ->
                        synchronized(companionTtsLock) {
                            if (companionMediaPlayer === player) {
                                companionMediaPlayer = null
                            }
                        }
                        runCatching { player.release() }
                        finishCompanionSpeechResume()
                    }
                    mp.setOnErrorListener { player, _, _ ->
                        synchronized(companionTtsLock) {
                            if (companionMediaPlayer === player) {
                                companionMediaPlayer = null
                            }
                        }
                        runCatching { player.release() }
                        finishCompanionSpeechResume()
                        true
                    }
                    mp.prepare()
                    synchronized(companionTtsLock) {
                        pendingCompanionSpeech = null
                        stopCompanionMediaPlayerLocked()
                        runCatching { companionTts?.stop() }
                        companionMediaPlayer = mp
                    }
                    mp.start()
                    true
                }.getOrElse {
                    runCatching { afd.close() }
                    false
                }
                if (started) return
            }
        }

        if (clean.isEmpty()) {
            finishCompanionSpeechResume()
            return
        }

        val uttId = "companion_${System.currentTimeMillis()}"
        synchronized(companionTtsLock) {
            stopCompanionMediaPlayerLocked()
            val existing = companionTts
            if (existing != null && companionTtsReady) {
                runCatching {
                    existing.speak(clean, TextToSpeech.QUEUE_FLUSH, null, uttId)
                }.onFailure {
                    finishCompanionSpeechResume()
                }
                return
            }
            pendingCompanionSpeech = clean
            if (existing == null) {
                runCatching {
                    lateinit var created: TextToSpeech
                    created = TextToSpeech(appContext) { status ->
                        synchronized(companionTtsLock) {
                            if (status == TextToSpeech.SUCCESS) {
                                runCatching {
                                    created.language = Locale.SIMPLIFIED_CHINESE
                                    created.setSpeechRate(1.10f)
                                    created.setPitch(1.06f)
                                    created.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                        override fun onStart(utteranceId: String?) = Unit
                                        override fun onDone(utteranceId: String?) {
                                            finishCompanionSpeechResume()
                                        }
                                        @Deprecated("Deprecated in Java")
                                        override fun onError(utteranceId: String?) {
                                            finishCompanionSpeechResume()
                                        }
                                    })
                                }
                                companionTtsReady = true
                                val queued = pendingCompanionSpeech
                                pendingCompanionSpeech = null
                                if (!queued.isNullOrBlank()) {
                                    runCatching {
                                        created.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "companion_init")
                                    }.onFailure {
                                        finishCompanionSpeechResume()
                                    }
                                }
                            } else {
                                finishCompanionSpeechResume()
                            }
                        }
                    }
                    companionTts = created
                }.onFailure {
                    finishCompanionSpeechResume()
                }
            }
        }
    }

    private fun normalizeSettingsForToday(settings: UserSettings): UserSettings {
        val today = LocalDate.now()
        val todayStr = today.toString()
        val lastStr = settings.lastStudyDate.trim()
        if (lastStr.isEmpty() || lastStr == todayStr) {
            return settings
        }
        val isYesterday = runCatching {
            LocalDate.parse(lastStr).plusDays(1) == today
        }.getOrDefault(false)

        return settings.copy(
            todayRememberedCount = 0,
            todayReviewedCount = 0,
            todayNewCount = 0,
            todayStudySeconds = 0,
            streakDays = if (isYesterday) settings.streakDays else 0
        )
    }

    private fun bumpDailyStats(
        settings: UserSettings,
        rememberedDelta: Int,
        reviewedDelta: Int,
        newWordDelta: Int = 0,
        studySecondsDelta: Int = 0,
    ): UserSettings {
        val today = LocalDate.now()
        val todayStr = today.toString()
        val lastStr = settings.lastStudyDate.trim()
        val activityIncrement = maxOf(0, rememberedDelta + reviewedDelta + newWordDelta)
        val nextHistory = if (activityIncrement > 0) {
            LinkedHashMap(settings.dailyStudyHistory).apply {
                put(todayStr, (this[todayStr] ?: 0) + activityIncrement)
                val overflow = size - 90
                if (overflow > 0) {
                    keys.sorted().take(overflow).forEach { remove(it) }
                }
            }
        } else {
            settings.dailyStudyHistory
        }

        if (lastStr == todayStr) {
            return settings.copy(
                streakDays = maxOf(1, settings.streakDays),
                todayRememberedCount = settings.todayRememberedCount + rememberedDelta,
                todayReviewedCount = settings.todayReviewedCount + reviewedDelta,
                todayNewCount = settings.todayNewCount + newWordDelta,
                todayStudySeconds = settings.todayStudySeconds + studySecondsDelta,
                dailyStudyHistory = nextHistory,
            )
        }

        val isYesterday = if (lastStr.isNotEmpty()) {
            runCatching { LocalDate.parse(lastStr).plusDays(1) == today }.getOrDefault(false)
        } else {
            false
        }
        val nextStreak = when {
            lastStr.isEmpty() -> maxOf(1, settings.streakDays)
            isYesterday -> settings.streakDays + 1
            else -> 1
        }
        return settings.copy(
            lastStudyDate = todayStr,
            streakDays = nextStreak,
            todayRememberedCount = rememberedDelta,
            todayReviewedCount = reviewedDelta,
            todayNewCount = newWordDelta,
            todayStudySeconds = studySecondsDelta,
            dailyStudyHistory = nextHistory,
        )
    }

    private fun snapshotOf(cur: EchoLociUiState): PersistedAppState {
        return PersistedAppState(
            settings = cur.settings,
            cardsById = cur.cardsById,
            memoryAnchors = cur.memoryAnchors,
            wrongWordIds = cur.wrongWordIds,
        )
    }

    private fun enqueuePersist(snapshot: PersistedAppState) {
        persistChannel.trySend(snapshot)
    }

    companion object {
        const val MAX_PALACE_ANCHORS_PER_BOOK = MemoryAnchorRecord.MAX_ANCHORS_PER_BOOK
        private const val ITEMS_PER_SPREAD = 20
        private const val MAX_QUIZ_QUESTIONS = 10
        private val UNIT_NUMBER_REGEX = Regex("\\d+")
    }
}
