package com.echoloci.spatial.data

import android.content.Context
import android.util.Log
import com.echoloci.fsrs.CardState
import com.echoloci.fsrs.FsrsCardState
import com.echoloci.spatial.model.AutoAdvanceMode
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.MemoryAnchorRecord
import com.echoloci.spatial.model.MyVocabMode
import com.echoloci.spatial.model.PalaceNoteColor
import com.echoloci.spatial.model.PalaceNoteStyle
import com.echoloci.spatial.model.PalaceRoom
import com.echoloci.spatial.model.ShadowingFontStyle
import com.echoloci.spatial.model.ShadowingTextColor
import com.echoloci.spatial.model.ShadowingTextDisplayMode
import com.echoloci.spatial.model.StudyEnvironment
import com.echoloci.spatial.model.UserSettings
import com.echoloci.spatial.model.normalizeReviewGroupSize
import com.echoloci.spatial.model.normalizeStudyGroupSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Snapshot of persisted EchoLoci user state stored in internal app storage.
 */
data class PersistedAppState(
    val settings: UserSettings = UserSettings(),
    val cardsById: Map<String, FsrsCardState> = emptyMap(),
    val memoryAnchors: List<MemoryAnchorRecord> = emptyList(),
    val wrongWordIds: Set<String> = emptySet(),
)

/**
 * Persists [UserSettings], FSRS card states, and spatial memory palace anchors atomically to
 * `echoloci_state.json` inside [Context.getFilesDir] using `org.json`.
 */
class LocalStateStore(context: Context) {

    private val stateFile: File = File(context.applicationContext.filesDir, STATE_FILE_NAME)
    private val ioMutex = Mutex()

    /**
     * Loads persisted state from disk on [Dispatchers.IO]. Returns defaults if missing or unreadable.
     */
    suspend fun load(): PersistedAppState = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!stateFile.exists() || !stateFile.isFile) {
                return@withContext PersistedAppState()
            }
            return@withContext try {
                val raw = stateFile.readText(Charsets.UTF_8)
                if (raw.isBlank()) {
                    PersistedAppState()
                } else {
                    decode(JSONObject(raw))
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to read $STATE_FILE_NAME; resetting to defaults.", t)
                PersistedAppState()
            }
        }
    }

    /**
     * Atomically writes [snapshot] to disk via a temporary sibling file followed by `renameTo`.
     */
    suspend fun save(snapshot: PersistedAppState) = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val parent = stateFile.parentFile
                if (parent != null && !parent.exists()) {
                    parent.mkdirs()
                }
                val encoded = encode(snapshot).toString()
                val tmp = File(stateFile.parentFile, "$STATE_FILE_NAME.tmp")
                tmp.writeText(encoded, Charsets.UTF_8)
                if (!tmp.renameTo(stateFile)) {
                    tmp.copyTo(stateFile, overwrite = true)
                    tmp.delete()
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to persist $STATE_FILE_NAME", t)
            }
        }
    }

    private fun encode(snapshot: PersistedAppState): JSONObject {
        val root = JSONObject()
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("settings", encodeSettings(snapshot.settings))

        val cardsArray = JSONArray()
        for (card in snapshot.cardsById.values) {
            val isUntouched = card.state == CardState.NEW &&
                card.reps == 0 &&
                card.lapses == 0 &&
                card.lastReviewEpochMs == 0L &&
                !card.inMemoryPalace &&
                !card.isKeyWord
            if (!isUntouched) {
                cardsArray.put(encodeCard(card))
            }
        }
        root.put("cards", cardsArray)

        val anchorsArray = JSONArray()
        for (anchor in snapshot.memoryAnchors) {
            anchorsArray.put(encodeAnchor(anchor))
        }
        root.put("memoryAnchors", anchorsArray)

        val wrongArray = JSONArray()
        for (wid in snapshot.wrongWordIds) {
            wrongArray.put(wid)
        }
        root.put("wrongWordIds", wrongArray)
        return root
    }

    private fun encodeSettings(s: UserSettings): JSONObject {
        return JSONObject().apply {
            put("dailyGoal", s.dailyGoal)
            put("wordsPerSession", normalizeStudyGroupSize(s.wordsPerSession))
            put("reviewGroupSize", normalizeReviewGroupSize(s.reviewGroupSize))
            put("classicStudyMode", s.classicStudyMode)
            put("shuffleStudyOrder", s.shuffleStudyOrder)
            put("prioritizeMyVocab", s.prioritizeMyVocab)
            put("enableChineseReading", s.enableChineseReading)
            put("wordRepeatCount", s.wordRepeatCount.coerceIn(1, 3))
            put("enableExampleReading", s.enableExampleReading)
            put("exampleRepeatCount", s.exampleRepeatCount.coerceIn(1, 3))
            put("pauseSeconds", sanitizeDouble(s.pauseSeconds.toDouble(), 1.0))
            put("playbackSpeed", sanitizeDouble(s.playbackSpeed.toDouble(), 1.0))
            put("enableSpatialChimes", s.enableSpatialChimes)
            put("enableSpatialSpeech", s.enableSpatialSpeech)
            put("enableAutoNext", s.autoAdvanceMode != AutoAdvanceMode.MANUAL)
            put("autoAdvanceMode", s.autoAdvanceMode.name)
            put("shadowingTextMode", s.shadowingTextMode.name)
            put("shadowingFontStyle", s.shadowingFontStyle.name)
            put("shadowingTextColor", s.shadowingTextColor.name)
            put("magicVisualV2Migrated", true)
            put("sansBoldDefaultV3Migrated", true)
            put("showPalaceNotesAlways", s.showPalaceNotesAlways)
            put("shadowingEnvironment", s.shadowingEnvironment.name)
            put("activePalaceRoom", s.activePalaceRoom.roomId)
            put("selectedBookId", s.selectedBookId)
            put("selectedLanguage", s.selectedLanguage.name)
            put("hasCompletedOnboarding", s.hasCompletedOnboarding)
            put("streakDays", s.streakDays)
            put("lastStudyDate", s.lastStudyDate)
            put("todayRememberedCount", s.todayRememberedCount)
            put("todayReviewedCount", s.todayReviewedCount)
            put("lastCheckInDate", s.lastCheckInDate)
            put("todayNewCount", s.todayNewCount)
            put("dailyReviewGoal", s.dailyReviewGoal)
            put("dailyDurationGoalMinutes", s.dailyDurationGoalMinutes)
            put("todayStudySeconds", s.todayStudySeconds)
            put("preferredMyVocabMode", s.preferredMyVocabMode.name)
            put("selectedEnVoiceId", s.selectedEnVoiceId)
            put("selectedZhVoiceId", s.selectedZhVoiceId)
            put("enableDualVoiceAlternation", s.enableDualVoiceAlternation)
            put("voiceCannonWordByWord", s.voiceCannonWordByWord)
            put("voiceCannonLaunchMode", s.voiceCannonLaunchMode.id)
            put("voiceDefenseTheme", s.voiceDefenseTheme.id)
            put("voiceDefenseDifficulty", s.voiceDefenseDifficulty.id)
            put("voiceDefenseBestScore", s.voiceDefenseBestScore.coerceAtLeast(0))
            put("voiceDefenseBestWave", s.voiceDefenseBestWave.coerceAtLeast(0))
            put("voiceDefenseHardBestScore", s.voiceDefenseHardBestScore.coerceAtLeast(0))
            put("voiceDefenseHardBestWave", s.voiceDefenseHardBestWave.coerceAtLeast(0))
            put("voiceAgentBestScore", s.voiceAgentBestScore.coerceAtLeast(0))
            put("selectedCompanionId", s.selectedCompanionId.ifBlank { "lina" })
            put("classroomMentorLocalX", s.classroomMentorLocalX.toDouble())
            put("classroomMentorLocalZ", s.classroomMentorLocalZ.toDouble())
            val unlockedArr = JSONArray()
            for (cid in s.unlockedCompanionIds) {
                if (cid.isNotBlank()) unlockedArr.put(cid)
            }
            put("unlockedCompanionIds", unlockedArr)
            val historyObj = JSONObject()
            val sortedDates = s.dailyStudyHistory.keys.sorted().takeLast(90)
            for (d in sortedDates) {
                val c = s.dailyStudyHistory[d] ?: 0
                if (c > 0) historyObj.put(d, c)
            }
            put("dailyStudyHistory", historyObj)
        }
    }

    private fun encodeCard(card: FsrsCardState): JSONObject {
        return JSONObject().apply {
            put("wordId", card.wordId)
            put("stability", sanitizeDouble(card.stability, 0.0))
            put("difficulty", sanitizeDouble(card.difficulty, 5.0))
            put("elapsedDays", card.elapsedDays)
            put("scheduledDays", card.scheduledDays)
            put("reps", card.reps)
            put("lapses", card.lapses)
            put("state", card.state.name)
            put("lastReviewEpochMs", card.lastReviewEpochMs)
            put("dueEpochMs", card.dueEpochMs)
            put("isKeyWord", card.isKeyWord)
            put("inMemoryPalace", card.inMemoryPalace)
        }
    }

    private fun encodeAnchor(anchor: MemoryAnchorRecord): JSONObject {
        return JSONObject().apply {
            put("wordId", anchor.wordId)
            put("anchorUuid", anchor.anchorUuid)
            put("label", anchor.label)
            put("x", sanitizeDouble(anchor.x.toDouble(), 0.0))
            put("y", sanitizeDouble(anchor.y.toDouble(), 1.15))
            put("z", sanitizeDouble(anchor.z.toDouble(), -1.45))
            put("placedAtMs", anchor.placedAtMs)
            put("bookId", anchor.resolvedBookId())
            put("roomId", anchor.resolvedRoomId())
            put("noteStyle", anchor.noteStyle.id)
            put("noteColor", anchor.noteColor.id)
            put("isWallPinned", anchor.isWallPinned)
        }
    }

    private fun decode(root: JSONObject): PersistedAppState {
        val settingsObj = root.optJSONObject("settings")
        val settings = if (settingsObj != null) decodeSettings(settingsObj) else UserSettings()

        val cardsById = LinkedHashMap<String, FsrsCardState>()
        val cardsArray = root.optJSONArray("cards")
        if (cardsArray != null) {
            for (i in 0 until cardsArray.length()) {
                val obj = cardsArray.optJSONObject(i) ?: continue
                val wordId = obj.optString("wordId").trim()
                if (wordId.isEmpty()) continue
                cardsById[wordId] = decodeCard(obj, wordId)
            }
        }

        val anchors = ArrayList<MemoryAnchorRecord>()
        val anchorsArray = root.optJSONArray("memoryAnchors")
        if (anchorsArray != null) {
            for (i in 0 until anchorsArray.length()) {
                val obj = anchorsArray.optJSONObject(i) ?: continue
                val wordId = obj.optString("wordId").trim()
                if (wordId.isEmpty()) continue
                anchors.add(decodeAnchor(obj, wordId))
            }
        }

        val wrongIds = LinkedHashSet<String>()
        val wrongArr = root.optJSONArray("wrongWordIds")
        if (wrongArr != null) {
            for (i in 0 until wrongArr.length()) {
                val id = wrongArr.optString(i).trim()
                if (id.isNotEmpty()) wrongIds.add(id)
            }
        }

        return PersistedAppState(
            settings = settings,
            cardsById = cardsById,
            memoryAnchors = anchors,
            wrongWordIds = wrongIds,
        )
    }

    private fun decodeSettings(obj: JSONObject): UserSettings {
        val defaults = UserSettings()
        val lang = Language.EN
        val rawSelectedBook = obj.optString("selectedBookId").trim()
        val migratedBookId = if (rawSelectedBook.isBlank() || rawSelectedBook.startsWith("jp_", ignoreCase = true)) {
            defaults.selectedBookId
        } else {
            rawSelectedBook
        }
        val legacyAutoNext = obj.optBoolean("enableAutoNext", defaults.enableAutoNext)
        val rawAutoAdvance = obj.optString("autoAdvanceMode", "").trim()
        val autoAdvanceMode = if (rawAutoAdvance.isEmpty()) {
            if (legacyAutoNext) defaults.autoAdvanceMode else AutoAdvanceMode.MANUAL
        } else {
            runCatching { AutoAdvanceMode.valueOf(rawAutoAdvance.uppercase()) }
                .getOrDefault(defaults.autoAdvanceMode)
        }
        val rawTextMode = obj.optString("shadowingTextMode", "").trim()
        val shadowingTextMode = if (rawTextMode.isEmpty()) {
            defaults.shadowingTextMode
        } else {
            runCatching { ShadowingTextDisplayMode.valueOf(rawTextMode.uppercase()) }
                .getOrDefault(defaults.shadowingTextMode)
        }
        val magicVisualV2Migrated = obj.optBoolean("magicVisualV2Migrated", false)
        val sansBoldDefaultV3Migrated = obj.optBoolean("sansBoldDefaultV3Migrated", false)
        val rawFontStyle = obj.optString("shadowingFontStyle", "").trim()
        val shadowingFontStyle = if (!sansBoldDefaultV3Migrated || rawFontStyle.isEmpty()) {
            ShadowingFontStyle.SANS_BOLD
        } else {
            runCatching { ShadowingFontStyle.valueOf(rawFontStyle.uppercase()) }
                .getOrDefault(defaults.shadowingFontStyle)
        }
        val rawTextColor = obj.optString("shadowingTextColor", "").trim()
        val shadowingTextColor = if (!magicVisualV2Migrated || rawTextColor.isEmpty()) {
            ShadowingTextColor.PURE_GOLD
        } else {
            runCatching { ShadowingTextColor.valueOf(rawTextColor.uppercase()) }
                .getOrDefault(defaults.shadowingTextColor)
        }
        val rawEnv = obj.optString("shadowingEnvironment", "").trim()
        val shadowingEnv = if (rawEnv.isEmpty()) {
            StudyEnvironment.MR_PASSTHROUGH
        } else {
            runCatching { StudyEnvironment.valueOf(rawEnv.uppercase()) }
                .getOrDefault(StudyEnvironment.MR_PASSTHROUGH)
        }
        val activePalaceRoom = PalaceRoom.fromId(
            obj.optString("activePalaceRoom", defaults.activePalaceRoom.roomId)
        )
        val rawMyVocabMode = obj.optString("preferredMyVocabMode", "").trim()
        val preferredMyVocabMode = if (rawMyVocabMode.isEmpty()) {
            defaults.preferredMyVocabMode
        } else {
            runCatching { MyVocabMode.valueOf(rawMyVocabMode.uppercase()) }
                .getOrDefault(defaults.preferredMyVocabMode)
        }
        val historyMap = LinkedHashMap<String, Int>()
        val historyObj = obj.optJSONObject("dailyStudyHistory")
        if (historyObj != null) {
            val keys = historyObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = historyObj.optInt(k, 0)
                if (k.isNotBlank() && v > 0) {
                    historyMap[k] = v
                }
            }
        }
        return UserSettings(
            dailyGoal = obj.optInt("dailyGoal", defaults.dailyGoal).coerceIn(5, 200),
            wordsPerSession = normalizeStudyGroupSize(obj.optInt("wordsPerSession", defaults.wordsPerSession)),
            reviewGroupSize = normalizeReviewGroupSize(obj.optInt("reviewGroupSize", defaults.reviewGroupSize)),
            classicStudyMode = obj.optBoolean("classicStudyMode", defaults.classicStudyMode),
            shuffleStudyOrder = obj.optBoolean("shuffleStudyOrder", defaults.shuffleStudyOrder),
            prioritizeMyVocab = obj.optBoolean("prioritizeMyVocab", defaults.prioritizeMyVocab),
            enableChineseReading = obj.optBoolean("enableChineseReading", defaults.enableChineseReading),
            wordRepeatCount = obj.optInt("wordRepeatCount", defaults.wordRepeatCount).coerceIn(1, 3),
            enableExampleReading = obj.optBoolean("enableExampleReading", defaults.enableExampleReading),
            exampleRepeatCount = obj.optInt("exampleRepeatCount", defaults.exampleRepeatCount).coerceIn(1, 3),
            pauseSeconds = obj.optDouble("pauseSeconds", defaults.pauseSeconds.toDouble())
                .toFloat()
                .coerceIn(0.2f, 5.0f),
            playbackSpeed = obj.optDouble("playbackSpeed", defaults.playbackSpeed.toDouble())
                .toFloat()
                .coerceIn(0.5f, 2.0f),
            enableSpatialChimes = obj.optBoolean("enableSpatialChimes", defaults.enableSpatialChimes),
            enableSpatialSpeech = obj.optBoolean("enableSpatialSpeech", defaults.enableSpatialSpeech),
            enableAutoNext = autoAdvanceMode != AutoAdvanceMode.MANUAL,
            autoAdvanceMode = autoAdvanceMode,
            shadowingTextMode = shadowingTextMode,
            shadowingFontStyle = shadowingFontStyle,
            shadowingTextColor = shadowingTextColor,
            showPalaceNotesAlways = obj.optBoolean("showPalaceNotesAlways", defaults.showPalaceNotesAlways),
            shadowingEnvironment = shadowingEnv,
            activePalaceRoom = activePalaceRoom,
            selectedBookId = migratedBookId,
            selectedLanguage = lang,
            hasCompletedOnboarding = obj.optBoolean("hasCompletedOnboarding", defaults.hasCompletedOnboarding),
            streakDays = obj.optInt("streakDays", defaults.streakDays).coerceAtLeast(0),
            lastStudyDate = obj.optString("lastStudyDate", defaults.lastStudyDate),
            todayRememberedCount = obj.optInt("todayRememberedCount", defaults.todayRememberedCount)
                .coerceAtLeast(0),
            todayReviewedCount = obj.optInt("todayReviewedCount", defaults.todayReviewedCount)
                .coerceAtLeast(0),
            lastCheckInDate = obj.optString("lastCheckInDate", defaults.lastCheckInDate),
            todayNewCount = obj.optInt("todayNewCount", defaults.todayNewCount).coerceAtLeast(0),
            dailyReviewGoal = obj.optInt("dailyReviewGoal", defaults.dailyReviewGoal).coerceIn(5, 200),
            dailyDurationGoalMinutes = obj.optInt(
                "dailyDurationGoalMinutes",
                defaults.dailyDurationGoalMinutes
            ).coerceIn(5, 120),
            todayStudySeconds = obj.optInt("todayStudySeconds", defaults.todayStudySeconds)
                .coerceAtLeast(0),
            preferredMyVocabMode = preferredMyVocabMode,
            dailyStudyHistory = historyMap,
            selectedEnVoiceId = obj.optString("selectedEnVoiceId", defaults.selectedEnVoiceId).trim(),
            selectedZhVoiceId = obj.optString("selectedZhVoiceId", defaults.selectedZhVoiceId).trim(),
            enableDualVoiceAlternation = obj.optBoolean(
                "enableDualVoiceAlternation",
                defaults.enableDualVoiceAlternation,
            ),
            voiceCannonWordByWord = obj.optBoolean(
                "voiceCannonWordByWord",
                defaults.voiceCannonWordByWord,
            ),
            voiceCannonLaunchMode = if (obj.has("voiceCannonLaunchMode")) {
                com.echoloci.spatial.model.VoiceCannonLaunchMode.fromId(
                    obj.optString("voiceCannonLaunchMode", defaults.voiceCannonLaunchMode.id),
                )
            } else if (obj.optBoolean("voiceCannonWordByWord", defaults.voiceCannonWordByWord)) {
                com.echoloci.spatial.model.VoiceCannonLaunchMode.WORD_BY_WORD
            } else {
                defaults.voiceCannonLaunchMode
            },
            voiceDefenseTheme = com.echoloci.spatial.model.VoiceDefenseTheme.fromId(
                obj.optString("voiceDefenseTheme", defaults.voiceDefenseTheme.id),
            ),
            voiceDefenseDifficulty = com.echoloci.spatial.model.VoiceDefenseDifficulty.fromId(
                obj.optString("voiceDefenseDifficulty", defaults.voiceDefenseDifficulty.id),
            ),
            voiceDefenseBestScore = obj.optInt(
                "voiceDefenseBestScore",
                defaults.voiceDefenseBestScore,
            ).coerceAtLeast(0),
            voiceDefenseBestWave = obj.optInt(
                "voiceDefenseBestWave",
                defaults.voiceDefenseBestWave,
            ).coerceAtLeast(0),
            voiceDefenseHardBestScore = obj.optInt(
                "voiceDefenseHardBestScore",
                defaults.voiceDefenseHardBestScore,
            ).coerceAtLeast(0),
            voiceDefenseHardBestWave = obj.optInt(
                "voiceDefenseHardBestWave",
                defaults.voiceDefenseHardBestWave,
            ).coerceAtLeast(0),
            voiceAgentBestScore = obj.optInt(
                "voiceAgentBestScore",
                defaults.voiceAgentBestScore,
            ).coerceAtLeast(0),
            selectedCompanionId = obj.optString(
                "selectedCompanionId",
                defaults.selectedCompanionId,
            ).trim().ifBlank { defaults.selectedCompanionId },
            classroomMentorLocalX = obj.optDouble(
                "classroomMentorLocalX",
                defaults.classroomMentorLocalX.toDouble(),
            ).toFloat().coerceIn(-3.65f, 3.85f),
            classroomMentorLocalZ = obj.optDouble(
                "classroomMentorLocalZ",
                defaults.classroomMentorLocalZ.toDouble(),
            ).toFloat().coerceIn(-2.85f, 7.20f),
            unlockedCompanionIds = run {
                val arr = obj.optJSONArray("unlockedCompanionIds")
                if (arr == null || arr.length() == 0) {
                    defaults.unlockedCompanionIds
                } else {
                    val out = LinkedHashSet<String>(defaults.unlockedCompanionIds)
                    for (i in 0 until arr.length()) {
                        val cid = arr.optString(i).trim()
                        if (cid.isNotEmpty()) out.add(cid)
                    }
                    out
                }
            },
        )
    }

    private fun decodeCard(obj: JSONObject, wordId: String): FsrsCardState {
        val stateRaw = obj.optString("state", CardState.NEW.name)
        val cardState = try {
            CardState.valueOf(stateRaw.trim().uppercase())
        } catch (_: IllegalArgumentException) {
            CardState.NEW
        }
        return FsrsCardState(
            wordId = wordId,
            stability = sanitizeDouble(obj.optDouble("stability", 0.0), 0.0).coerceAtLeast(0.0),
            difficulty = sanitizeDouble(obj.optDouble("difficulty", 5.0), 5.0).coerceIn(1.0, 10.0),
            elapsedDays = obj.optInt("elapsedDays", 0).coerceAtLeast(0),
            scheduledDays = obj.optInt("scheduledDays", 0).coerceAtLeast(0),
            reps = obj.optInt("reps", 0).coerceAtLeast(0),
            lapses = obj.optInt("lapses", 0).coerceAtLeast(0),
            state = cardState,
            lastReviewEpochMs = obj.optLong("lastReviewEpochMs", 0L).coerceAtLeast(0L),
            dueEpochMs = obj.optLong("dueEpochMs", 0L).coerceAtLeast(0L),
            isKeyWord = obj.optBoolean("isKeyWord", false),
            inMemoryPalace = obj.optBoolean("inMemoryPalace", false)
        )
    }

    private fun decodeAnchor(obj: JSONObject, wordId: String): MemoryAnchorRecord {
        val rawBookId = obj.optString("bookId").trim()
        val resolvedRoomId = PalaceRoom.fromId(
            obj.optString("roomId", PalaceRoom.DEFAULT_ROOM_ID)
        ).roomId
        return MemoryAnchorRecord(
            wordId = wordId,
            anchorUuid = obj.optString("anchorUuid"),
            label = obj.optString("label"),
            x = sanitizeDouble(obj.optDouble("x", 0.0), 0.0).toFloat(),
            y = sanitizeDouble(obj.optDouble("y", 1.15), 1.15).toFloat(),
            z = sanitizeDouble(obj.optDouble("z", -1.45), -1.45).toFloat(),
            placedAtMs = obj.optLong("placedAtMs", 0L).coerceAtLeast(0L),
            bookId = rawBookId.ifBlank { MemoryAnchorRecord.inferBookId(wordId) },
            roomId = resolvedRoomId,
            noteStyle = PalaceNoteStyle.fromId(obj.optString("noteStyle")),
            noteColor = PalaceNoteColor.fromId(obj.optString("noteColor")),
            isWallPinned = obj.optBoolean("isWallPinned", true),
        )
    }

    private fun sanitizeDouble(value: Double, fallback: Double): Double {
        return if (value.isNaN() || value.isInfinite()) fallback else value
    }

    companion object {
        private const val TAG = "LocalStateStore"
        private const val STATE_FILE_NAME = "echoloci_state.json"
        private const val SCHEMA_VERSION = 1
    }
}
