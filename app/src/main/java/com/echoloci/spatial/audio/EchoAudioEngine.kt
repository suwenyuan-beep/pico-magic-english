package com.echoloci.spatial.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.WordEntry
import com.pico.spatial.audio.SpatialAudioTrackExtension
import com.pico.spatial.core.ecs.Entity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Spatial and bilingual audio engine for EchoLoci.
 *
 * Speech playback resolves pre-rendered `.elap` audio packs via [AudioPackManager] (with
 * OGG/Opus decoding and optional 3D spatial positioning through [SpatialAudioTrackExtension]).
 * UI chimes are synthesized in-memory at 44.1 kHz 16-bit PCM via [AudioTrack].
 */
class EchoAudioEngine(context: Context) {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val released = AtomicBoolean(false)

    private val speechMutex = Mutex()

    @Volatile
    private var quickSpeakJob: Job? = null

    @Volatile
    private var spatialSpeechEnabled: Boolean = true
    @Volatile
    private var spatialSpeechEntity: Entity? = null

    private val speechTrackLock = Any()
    @Volatile
    private var activeSpeechTrackHandle: ActiveSfxHandle? = null

    private data class DecodedPcm(
        val pcm16Mono: ByteArray,
        val sampleRate: Int
    )

    private val audioPackManager = AudioPackManager(appContext)

    private class ActiveSfxHandle(
        val track: AudioTrack,
        val extension: SpatialAudioTrackExtension?,
        @Volatile var cancelled: Boolean = false,
    )

    private val activeSfxHandles: MutableSet<ActiveSfxHandle> =
        Collections.synchronizedSet(HashSet())

    init {
        engineScope.launch(Dispatchers.IO) {
            listOf("tts", "tts_pcm_cache").forEach { legacyDirName ->
                runCatching {
                    val dir = File(appContext.filesDir, legacyDirName)
                    if (dir.exists()) {
                        dir.deleteRecursively()
                    }
                }
            }
        }
    }

    /**
     * Returns all available bundled and hot-plugged voice packs.
     */
    fun getAvailableVoices(): List<VoicePackInfo> = audioPackManager.getAvailableVoices()

    /**
     * Selects the active English and Chinese pre-rendered voice packs.
     */
    fun setSelectedVoiceIds(enVoiceId: String, zhVoiceId: String) {
        audioPackManager.setSelectedVoiceIds(enVoiceId, zhVoiceId)
    }

    /**
     * Speaks the English example sentence of [word] at [speed], awaiting completion.
     */
    suspend fun speakExampleAndWait(
        word: WordEntry,
        speed: Float = 1.0f,
        voiceSlotOffset: Int = 0,
    ) {
        if (released.get()) return
        val example = word.exampleForeign.trim()
        if (example.isBlank()) return
        val userSpeed = speed.coerceIn(0.5f, 2.0f)
        speechMutex.withLock {
            if (released.get()) return
            if (playPackClipAndWait(
                    normalizedKey = AudioPackManager.exampleKey(example),
                    lang = SpeechLang.EN,
                    speed = userSpeed,
                    voiceSlotOffset = voiceSlotOffset,
                )
            ) {
                return
            }
            Log.w(TAG, "Missing EN example pack clip for key=${AudioPackManager.exampleKey(example)}")
            delay(fallbackDurationMs(example, userSpeed))
        }
    }

    /**
     * Speaks the foreign word [word] at [speed] via pre-rendered `.elap` voice packs, awaiting completion.
     */
    suspend fun speakForeignAndWait(
        word: WordEntry,
        speed: Float = 1.0f,
        voiceSlotOffset: Int = 0,
    ) {
        if (released.get()) return
        val spokenWord = word.word.ifBlank { word.reading }.trim()
        if (spokenWord.isBlank()) return
        val userSpeed = speed.coerceIn(0.5f, 2.0f)

        speechMutex.withLock {
            if (released.get()) return
            if (playPackClipAndWait(
                    normalizedKey = AudioPackManager.wordKey(spokenWord),
                    lang = SpeechLang.EN,
                    speed = userSpeed,
                    voiceSlotOffset = voiceSlotOffset,
                )
            ) {
                return
            }
            Log.w(TAG, "Missing EN word pack clip for key=${AudioPackManager.wordKey(spokenWord)}")
            delay(fallbackDurationMs(spokenWord, userSpeed))
        }
    }

    /**
     * Speaks Chinese translation/prompt [text] at [speed] via pre-rendered `.elap` voice packs.
     */
    suspend fun speakChineseAndWait(text: String, speed: Float = 1.0f) {
        if (released.get() || text.isBlank()) return
        val userSpeed = speed.coerceIn(0.5f, 2.0f)

        speechMutex.withLock {
            if (released.get()) return
            if (playPackClipAndWait(AudioPackManager.zhKey(text), SpeechLang.ZH, userSpeed)) {
                return
            }
            Log.w(TAG, "Missing ZH pack clip for key=${AudioPackManager.zhKey(text)}")
            delay(fallbackDurationMs(text, userSpeed))
        }
    }

    /**
     * Speaks arbitrary [text] in [locale] at [speed] via pre-rendered `.elap` voice packs, awaiting completion.
     */
    suspend fun speakTextAndWait(
        text: String,
        locale: Locale,
        speed: Float = 1.0f,
        boostVolume: Boolean = false,
    ) {
        if (released.get() || text.isBlank()) return
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)

        speechMutex.withLock {
            if (released.get()) return
            val speechLang = when (locale.language.lowercase(Locale.ROOT)) {
                "zh" -> SpeechLang.ZH
                else -> SpeechLang.EN
            }
            val packPlayed = when (speechLang) {
                SpeechLang.ZH -> playPackClipAndWait(AudioPackManager.zhKey(text), SpeechLang.ZH, safeSpeed, boostVolume = boostVolume)
                SpeechLang.EN -> playPackClipAndWait(AudioPackManager.wordKey(text), SpeechLang.EN, safeSpeed, boostVolume = boostVolume) ||
                    playPackClipAndWait(AudioPackManager.exampleKey(text), SpeechLang.EN, safeSpeed, boostVolume = boostVolume)
            }
            if (packPlayed) return
            Log.w(TAG, "Missing $speechLang pack clip for text=${text.take(40)}")
            delay(fallbackDurationMs(text, safeSpeed))
        }
    }

    /**
     * Interrupts any in-flight speech and pronounces a single-language object label ([text]/[reading])
     * anchored at the active 3D object entity when spatial audio is enabled.
     */
    fun speakObjectWordQuick(
        text: String,
        @Suppress("UNUSED_PARAMETER") language: Language,
        @Suppress("UNUSED_PARAMETER") reading: String = "",
        boostVolume: Boolean = false,
    ) {
        if (released.get()) return
        val spoken = text.trim()
        if (spoken.isEmpty()) return
        stopSpeech()
        quickSpeakJob = engineScope.launch {
            speakTextAndWait(spoken, Locale.US, 1.0f, boostVolume = boostVolume)
        }
    }

    /**
     * Enables or disables 3D positional spatialization for spoken vocabulary audio.
     */
    fun setSpatialSpeechEnabled(enabled: Boolean) {
        spatialSpeechEnabled = enabled
    }

    /**
     * Sets the target 3D [entity] from whose spatial position spoken words should emanate.
     */
    fun setSpatialSpeechTargetEntity(entity: Entity?) {
        spatialSpeechEntity = entity
    }

    /**
     * Interrupts any in-flight speech, binds [entity] as the 3D sound source, and pronounces [entry].
     */
    fun speakWordFromEntity(entry: WordEntry, entity: Entity?, includeMeaning: Boolean = false) {
        if (entity != null) {
            spatialSpeechEntity = entity
        }
        speakWordQuick(entry, includeMeaning)
    }

    /**
     * Interrupts any in-flight speech, binds [entity] as the 3D sound source, and plays the HVPT
     * dual-voice sequence: English voice 1 -> Chinese meaning -> English voice 2.
     */
    fun speakWordDualVoiceWithMeaning(
        entry: WordEntry,
        entity: Entity? = null,
        speed: Float = 1.0f,
    ) {
        if (released.get()) return
        if (entity != null) {
            spatialSpeechEntity = entity
        }
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        stopSpeech()
        quickSpeakJob = engineScope.launch {
            speakForeignAndWait(entry, safeSpeed, voiceSlotOffset = 0)
            if (entry.meaningZh.isNotBlank()) {
                delay(150L)
                speakChineseAndWait(entry.meaningZh, safeSpeed)
            }
            delay(170L)
            speakForeignAndWait(entry, safeSpeed, voiceSlotOffset = 1)
        }
    }

    /**
     * Interrupts any in-flight speech and quickly pronounces [entry] (and optionally its Chinese meaning).
     */
    fun isQuickWordSpeaking(): Boolean = quickSpeakJob?.isActive == true

    fun speakWordQuick(entry: WordEntry, includeMeaning: Boolean = false) {
        if (released.get()) return
        stopSpeech()
        quickSpeakJob = engineScope.launch {
            speakForeignAndWait(entry, 1.0f)
            if (includeMeaning && entry.meaningZh.isNotBlank()) {
                delay(120L)
                speakChineseAndWait(entry.meaningZh, 1.0f)
            }
        }
    }

    /**
     * Interrupts any in-flight speech and speaks the English name for a recognized object.
     */
    fun speakBilingualObjectQuick(enWord: String, @Suppress("UNUSED_PARAMETER") jpWord: String = "") {
        if (released.get()) return
        stopSpeech()
        quickSpeakJob = engineScope.launch {
            if (enWord.isNotBlank()) {
                speakTextAndWait(enWord, Locale.US, 1.0f)
            }
        }
    }

    /**
     * Immediately halts any playing speech track and cancels pending quick-speak playback.
     */
    fun stopSpeech() {
        quickSpeakJob?.cancel()
        quickSpeakJob = null

        val inFlightSpeechTrack = synchronized(speechTrackLock) {
            activeSpeechTrackHandle.also { activeSpeechTrackHandle = null }
        }
        if (inFlightSpeechTrack != null) {
            interruptSpeechTrack(inFlightSpeechTrack)
        }
    }

    /**
     * Plays a gentle ascending pentatonic bell chord (`C5-E5-G5-C6` with smooth exponential decay),
     * optionally localized at [spatialTargetEntity].
     */
    fun playMindAbsorbChord(spatialTargetEntity: Entity? = null) {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 740, entity = spatialTargetEntity) {
            synthesizeMindAbsorbChordPcm(740)
        }
    }

    /**
     * Plays a ceremonial 1050 ms ascending crystalline graduation arpeggio (`C5-E5-G5-B5-C6-E6`)
     * when a pinned Memory Palace sticky note is mastered and uncollected, localized at [spatialTargetEntity].
     */
    fun playPalaceGraduationChord(spatialTargetEntity: Entity? = null) {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 1050, entity = spatialTargetEntity) {
            synthesizePalaceGraduationPcm(1050)
        }
    }

    /**
     * Classic FC/NES 8-bit mechanical double-click "Ka-Chik!" when weapon reload finishes.
     */
    fun playAgentReloadComplete(entity: Entity? = null) {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 140, entity = entity) {
            synthesizeAgentReloadCompletePcm(140)
        }
    }

    /**
     * Plays a crisp retro 8-bit bounce blip scaled by [intensity], optionally localized at [entity].
     */
    fun playZeroGBounceChime(intensity: Float = 0.8f, entity: Entity? = null) {
        if (released.get()) return
        val clamped = intensity.coerceIn(0.2f, 1.0f)
        playSynthesizedSfx(durationMs = 110, entity = entity) {
            synthesizeZeroGMarimbaPcm(110, clamped)
        }
    }

    /**
     * Plays a soft filtered warm paper-rustle sound (140 ms) for 3D page turns.
     */
    fun playPageTurnSound() {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 140, entity = null) {
            synthesizePageTurnPcm(140)
        }
    }

    /**
     * Plays the classic Japanese school Westminster 4-note dismissal chime (`F5-A5-G5-C5`,
     * `F5-G5-A5-F5`) with warm metallic bell harmonics and natural acoustic decay.
     */
    fun playSchoolDismissalBell() {
        if (released.get()) return
        val durationMs = 2600
        playSynthesizedSfx(durationMs = durationMs, entity = null) {
            synthesizeSchoolDismissalBellPcm(durationMs)
        }
    }

    private fun synthesizeSchoolDismissalBellPcm(durationMs: Int): ByteArray {
        val totalSamples = (SAMPLE_RATE * durationMs) / 1000
        val mix = FloatArray(totalSamples)
        // Classic 4-note Westminster school chime: F5 (698.46), A5 (880.0), G5 (783.99), C5 (523.25)
        val notes = listOf(
            Pair(0.00f, 698.46f),
            Pair(0.50f, 880.00f),
            Pair(1.00f, 783.99f),
            Pair(1.50f, 523.25f),
        )
        for ((startSec, freq) in notes) {
            val startIdx = (startSec * SAMPLE_RATE).toInt().coerceIn(0, totalSamples - 1)
            val noteLen = ((1.05f) * SAMPLE_RATE).toInt()
            val endIdx = (startIdx + noteLen).coerceAtMost(totalSamples)
            for (i in startIdx until endIdx) {
                val t = (i - startIdx).toFloat() / SAMPLE_RATE.toFloat()
                val attack = (t / 0.012f).coerceIn(0f, 1f)
                val decay1 = kotlin.math.exp(-3.2f * t)
                val decay2 = kotlin.math.exp(-6.5f * t)
                val decay3 = kotlin.math.exp(-11.0f * t)
                val f1 = kotlin.math.sin(2.0 * kotlin.math.PI * freq * t).toFloat() * decay1
                val f2 = kotlin.math.sin(2.0 * kotlin.math.PI * (freq * 2.0f) * t).toFloat() * 0.38f * decay2
                val f3 = kotlin.math.sin(2.0 * kotlin.math.PI * (freq * 3.01f) * t).toFloat() * 0.16f * decay3
                mix[i] += attack * (f1 + f2 + f3) * 0.34f
            }
        }
        val out = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val s = (mix[i].coerceIn(-0.95f, 0.95f) * Short.MAX_VALUE).toInt()
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return out
    }

    /**
     * Plays quiz answer feedback: a bright ascending fifth when [correct] is true,
     * or a muted low warm tap when false.
     */
    fun playQuizFeedback(correct: Boolean) {
        if (released.get()) return
        val durationMs = if (correct) 340 else 180
        playSynthesizedSfx(durationMs = durationMs, entity = null) {
            synthesizeQuizFeedbackPcm(durationMs, correct)
        }
    }

    /**
     * Plays a crisp arcade hit or loud-shout crit boom for Voice Defense, pitching up smoothly
     * with [combo] and optionally localized at [entity].
     */
    fun playDefenseHit(isCrit: Boolean, entity: Entity? = null, combo: Int = 1) {
        if (released.get()) return
        val durationMs = if (isCrit) 420 else 220
        playSynthesizedSfx(durationMs = durationMs, entity = entity) {
            synthesizeDefenseHitPcm(durationMs, isCrit, combo)
        }
    }

    /**
     * Plays an energetic launch whoosh + pop when a spoken 3D word bullet fires from the player.
     */
    fun playDefenseLaunch(isCrit: Boolean) {
        if (released.get()) return
        val durationMs = if (isCrit) 240 else 170
        playSynthesizedSfx(durationMs = durationMs, entity = null) {
            synthesizeDefenseLaunchPcm(durationMs, isCrit)
        }
    }

    /**
     * Plays a soft muted puff when a spoken word misses all active enemies.
     */
    fun playDefenseMiss() {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 150, entity = null) {
            synthesizeDefenseMissPcm(150)
        }
    }

    /**
     * Plays a crisp sparkle ding when revealing an English hint on a word signboard.
     */
    fun playDefenseHint() {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 190, entity = null) {
            synthesizeDefenseHintPcm(190)
        }
    }

    /**
     * Plays an upbeat 3-note start fanfare tailored to Western (standard) or Arcade Diner (challenge).
     */
    fun playDefenseGameStart(isChallenge: Boolean) {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 380, entity = null) {
            synthesizeDefenseGameStartPcm(380, isChallenge)
        }
    }

    /**
     * Plays a subtle double-pulse warning ping when an enemy enters the danger zone.
     */
    fun playDefenseDangerAlert() {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 220, entity = null) {
            synthesizeDefenseDangerAlertPcm(220)
        }
    }

    /**
     * Plays a bright 4-note celebratory chord fanfare upon breaking a personal best score.
     */
    fun playDefenseNewRecord() {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 580, entity = null) {
            synthesizeDefenseNewRecordPcm(580)
        }
    }

    /**
     * Plays a low percussive thud + warning descending buzz when an enemy damages the player.
     */
    fun playDefenseDamageHit() {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 340, entity = null) {
            synthesizeDefenseDamagePcm(340)
        }
    }

    /**
     * Plays an upbeat ascending 3-note Route 66 wave-clear arpeggio.
     */
    fun playDefenseWaveClear() {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 520, entity = null) {
            synthesizeDefenseWaveClearPcm(520)
        }
    }

    /**
     * Plays a descending 3-note game-over sting.
     */
    fun playDefenseGameOver() {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 620, entity = null) {
            synthesizeDefenseGameOverPcm(620)
        }
    }

    /**
     * Plays a dramatic armor-shatter + crisp fabric-rip impact burst when a Duel opponent enters armor-break.
     */
    fun playDuelArmorBreak(entity: Entity? = null) {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 540, entity = entity) {
            synthesizeDuelArmorBreakPcm(540)
        }
    }

    /**
     * Spatial sci-fi portal tear whoosh + harmonic shimmer (deeper ominous rumble for Boss portals).
     */
    fun playAgentPortalOpen(isBoss: Boolean, entity: Entity? = null) {
        if (released.get()) return
        val durationMs = if (isBoss) 360 else 210
        playSynthesizedSfx(durationMs = durationMs, entity = entity) {
            synthesizeAgentPortalOpenPcm(durationMs, isBoss)
        }
    }

    /**
     * Classic FC/NES 8-bit downward pulse-wave laser "Biu~" when an enemy fires a projectile.
     */
    fun playAgentEnemyFire(isBoss: Boolean = false, entity: Entity? = null) {
        if (released.get()) return
        val durationMs = if (isBoss) 165 else 130
        playSynthesizedSfx(durationMs = durationMs, entity = entity) {
            synthesizeAgentEnemyFirePcm(durationMs, isBoss)
        }
    }

    /**
     * Crisp metallic shield-deflect clank when a spoken word's initial letter does not match the monster.
     */
    fun playAgentShieldImmune(entity: Entity? = null) {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 210, entity = entity) {
            synthesizeAgentShieldImmunePcm(210)
        }
    }

    /**
     * Energetic plasma-parry ping when swatting/blocking a lowercase letter bullet with hand or controller.
     */
    fun playAgentHandBlock(entity: Entity? = null) {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 175, entity = entity) {
            synthesizeAgentHandBlockPcm(175)
        }
    }

    /**
     * Ascending power-up chord when crossing 20 Combo (2 dmg) or 40 Combo (3 dmg).
     */
    fun playAgentComboTierUp(tier: Int) {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 480, entity = null) {
            synthesizeAgentComboTierUpPcm(480, tier)
        }
    }

    /**
     * Dramatic 2-pulse low-brass Boss arrival alert siren.
     */
    fun playAgentBossAlert() {
        if (released.get()) return
        playSynthesizedSfx(durationMs = 640, entity = null) {
            synthesizeAgentBossAlertPcm(640)
        }
    }

    /**
     * Releases all audio playback resources, active spatial extensions, and coroutines.
     */
    fun release() {
        if (!released.compareAndSet(false, true)) return
        stopSpeech()

        val handlesSnapshot = synchronized(activeSfxHandles) {
            activeSfxHandles.toList().also { activeSfxHandles.clear() }
        }
        for (handle in handlesSnapshot) {
            releaseSfxHandle(handle)
        }

        engineScope.cancel()
    }

    private fun resolveSpatialSpeechTarget(): Entity? {
        if (!spatialSpeechEnabled || released.get()) return null
        val target = spatialSpeechEntity ?: return null
        val isValid = runCatching { target.valid }.getOrDefault(false)
        return if (isValid) target else null
    }

    private suspend fun playSpeechPcmAndWait(
        pcmMono: ByteArray,
        sampleRate: Int,
        speed: Float,
        entity: Entity?
    ): Boolean {
        if (pcmMono.size < 2 || sampleRate <= 0 || released.get()) return false
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)

        val minBuffer = runCatching {
            AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
        }.getOrDefault(4096).coerceAtLeast(4096)

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val builder = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(minBuffer * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)

        var spatialExt: SpatialAudioTrackExtension? = null
        val track = if (entity != null && runCatching { entity.valid }.getOrDefault(false)) {
            withContext(Dispatchers.Main.immediate) {
                if (released.get() || !runCatching { entity.valid }.getOrDefault(false)) {
                    return@withContext null
                }
                try {
                    val ext = SpatialAudioTrackExtension()
                    ext.spatialAudioTrackExtensionConfig(
                        mode = SpatialAudioTrackExtension.SpatialAudioMode.OBJECT,
                        isAmbisonic = false,
                        builder = builder
                    )
                    val built = builder.build()
                    ext.attachToEntityWithAudioTrack(entity, built)
                    ext.enableSpatialAudio(true, built)
                    spatialExt = ext
                    built
                } catch (_: Throwable) {
                    spatialExt?.let { runCatching { it.release() } }
                    spatialExt = null
                    runCatching { builder.build() }.getOrNull()
                }
            }
        } else {
            runCatching { builder.build() }.getOrNull()
        } ?: return false

        val handle = ActiveSfxHandle(track = track, extension = spatialExt)
        val previous = synchronized(speechTrackLock) {
            activeSpeechTrackHandle.also { activeSpeechTrackHandle = handle }
        }
        if (previous != null) {
            interruptSpeechTrack(previous)
        }

        return try {
            withContext(Dispatchers.IO) {
                if (handle.cancelled || released.get()) return@withContext
                if (safeSpeed != 1.0f) {
                    runCatching {
                        track.playbackParams = PlaybackParams().setSpeed(safeSpeed)
                    }
                }
                track.play()
                var offset = 0
                val chunkBytes = minBuffer
                while (offset < pcmMono.size && !released.get() && !handle.cancelled) {
                    val toWrite = min(chunkBytes, pcmMono.size - offset)
                    val written = runCatching { track.write(pcmMono, offset, toWrite) }.getOrDefault(-1)
                    if (written <= 0 || handle.cancelled) break
                    offset += written
                }
                if (!handle.cancelled && !released.get()) {
                    // Wait briefly for tail frames to drain from speaker hardware
                    val durationTailMs = ((chunkBytes / 2.0 / sampleRate) * 1000.0 / safeSpeed).toLong()
                        .coerceIn(60L, 260L)
                    delay(durationTailMs)
                }
            }
            !handle.cancelled
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Spatial AudioTrack playback error", t)
            false
        } finally {
            withContext(NonCancellable) {
                synchronized(speechTrackLock) {
                    if (activeSpeechTrackHandle === handle) {
                        activeSpeechTrackHandle = null
                    }
                }
                releaseSfxHandle(handle)
            }
        }
    }

    private suspend fun playPackClipAndWait(
        normalizedKey: String,
        lang: SpeechLang,
        speed: Float,
        voiceSlotOffset: Int = 0,
        boostVolume: Boolean = false,
    ): Boolean {
        val decoded = withContext(Dispatchers.IO) {
            audioPackManager.openClipSource(normalizedKey, lang, voiceSlotOffset)?.use { source ->
                decodeFdRangeToMonoPcm16(
                    fd = source.fileDescriptor,
                    offset = source.offset,
                    length = source.length,
                )
            }
        } ?: return false
        val pcmData = if (boostVolume) {
            val boosted = ByteArray(decoded.pcm16Mono.size)
            var i = 0
            while (i + 1 < decoded.pcm16Mono.size) {
                val lo = decoded.pcm16Mono[i].toInt() and 0xFF
                val hi = decoded.pcm16Mono[i + 1].toInt() shl 8
                val sample = (hi or lo).toShort().toInt()
                val amplified = (kotlin.math.tanh((sample / 32768.0) * 2.45) * 32200.0)
                    .toInt()
                    .coerceIn(-32768, 32767)
                boosted[i] = (amplified and 0xFF).toByte()
                boosted[i + 1] = ((amplified shr 8) and 0xFF).toByte()
                i += 2
            }
            boosted
        } else {
            decoded.pcm16Mono
        }
        val targetEntity = if (boostVolume) null else resolveSpatialSpeechTarget()
        return playSpeechPcmAndWait(
            pcmMono = pcmData,
            sampleRate = decoded.sampleRate,
            speed = speed.coerceIn(0.5f, 2.0f),
            entity = targetEntity,
        )
    }

    private fun decodeFdRangeToMonoPcm16(
        fd: FileDescriptor,
        offset: Long,
        length: Long,
    ): DecodedPcm? {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        return try {
            extractor = MediaExtractor().apply {
                setDataSource(fd, offset, length)
            }
            var audioTrackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || trackFormat == null) return null

            extractor.selectTrack(audioTrackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return null
            var sampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                1
            }

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(trackFormat, null, null, 0)
                start()
            }

            val pcmOut = ByteArrayOutputStream(32 * 1024)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone && !released.get()) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val read = extractor.readSampleData(inBuf, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val chunk = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.get(chunk)
                            pcmOut.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            val raw = pcmOut.toByteArray()
            if (raw.size < 2) return null
            val mono = if (channels <= 1) raw else downmixPcm16ToMono(raw, channels)
            DecodedPcm(mono, sampleRate)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to decode compressed audio for spatial playback", t)
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor?.release() }
        }
    }

    private fun downmixPcm16ToMono(raw: ByteArray, channels: Int): ByteArray {
        val safeChannels = channels.coerceAtLeast(1)
        val frameBytes = safeChannels * 2
        val frameCount = raw.size / frameBytes
        if (frameCount <= 0) return ByteArray(0)
        val src = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val dst = ByteBuffer.allocate(frameCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frameCount) {
            var sum = 0L
            for (c in 0 until safeChannels) {
                sum += src.getShort((f * safeChannels + c) * 2).toLong()
            }
            val avg = (sum / safeChannels).coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong()).toShort()
            dst.putShort(avg)
        }
        return dst.array()
    }

    private fun playSynthesizedSfx(
        durationMs: Int,
        entity: Entity?,
        pcmBuilder: () -> ByteArray
    ) {
        engineScope.launch {
            if (released.get()) return@launch
            val rawPcm = withContext(Dispatchers.Default) { pcmBuilder() }
            if (rawPcm.isEmpty() || released.get()) return@launch

            val minBuffer = runCatching {
                AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            }.getOrDefault(0).coerceAtLeast(0)

            val bufferBytes = if (rawPcm.size >= minBuffer) {
                rawPcm
            } else {
                val alignedMin = if (minBuffer % 2 == 0) minBuffer else minBuffer + 1
                ByteArray(alignedMin).also { padded ->
                    System.arraycopy(rawPcm, 0, padded, 0, rawPcm.size)
                }
            }

            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val builder = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes.size)
                .setTransferMode(AudioTrack.MODE_STATIC)

            var spatialExt: SpatialAudioTrackExtension? = null
            val attachSpatial = spatialSpeechEnabled &&
                entity != null &&
                runCatching { entity.valid }.getOrDefault(false)
            val track: AudioTrack? = if (attachSpatial) {
                withContext(Dispatchers.Main.immediate) {
                    if (released.get() || !runCatching { entity.valid }.getOrDefault(false)) {
                        return@withContext null
                    }
                    try {
                        val ext = SpatialAudioTrackExtension()
                        ext.spatialAudioTrackExtensionConfig(
                            mode = SpatialAudioTrackExtension.SpatialAudioMode.OBJECT,
                            isAmbisonic = false,
                            builder = builder
                        )
                        val built = builder.build()
                        ext.attachToEntityWithAudioTrack(entity, built)
                        ext.enableSpatialAudio(true, built)
                        spatialExt = ext
                        built
                    } catch (_: Throwable) {
                        spatialExt?.let { runCatching { it.release() } }
                        spatialExt = null
                        runCatching { builder.build() }.getOrNull()
                    }
                }
            } else {
                runCatching { builder.build() }.getOrNull()
            }

            if (track == null || released.get()) {
                track?.let { runCatching { it.release() } }
                spatialExt?.let { releaseExtensionOnMain(it) }
                return@launch
            }

            val handle = ActiveSfxHandle(track = track, extension = spatialExt)
            activeSfxHandles.add(handle)
            try {
                val written = runCatching { track.write(bufferBytes, 0, bufferBytes.size) }.getOrDefault(-1)
                if (written > 0) {
                    runCatching { track.play() }
                    delay(durationMs + 50L)
                }
            } finally {
                withContext(NonCancellable) {
                    activeSfxHandles.remove(handle)
                    releaseSfxHandle(handle)
                }
            }
        }
    }

    private fun interruptSpeechTrack(handle: ActiveSfxHandle) {
        handle.cancelled = true
        runCatching { handle.track.pause() }
        runCatching { handle.track.flush() }
        runCatching { handle.track.stop() }
    }

    private fun releaseSfxHandle(handle: ActiveSfxHandle) {
        runCatching { handle.track.pause() }
        runCatching { handle.track.flush() }
        runCatching { handle.track.stop() }
        runCatching { handle.track.release() }
        handle.extension?.let { releaseExtensionOnMain(it) }
    }

    private fun releaseExtensionOnMain(extension: SpatialAudioTrackExtension) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { extension.release() }
        } else {
            mainHandler.post { runCatching { extension.release() } }
        }
    }

    private fun synthesizeMindAbsorbChordPcm(durationMs: Int): ByteArray {
        val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50) // C5, E5, G5, C6
        val onsetSec = doubleArrayOf(0.0, 0.055, 0.110, 0.170)
        return renderPcm(durationMs, masterGain = 0.28) { _, totalSamples, tSec ->
            var sum = 0.0
            for (i in notes.indices) {
                val localT = tSec - onsetSec[i]
                if (localT >= 0.0) {
                    val attack = min(1.0, localT / 0.008)
                    val decay = exp(-4.4 * localT)
                    val freq = notes[i]
                    val tone = 0.82 * sin(2.0 * PI * freq * localT) +
                        0.18 * sin(2.0 * PI * (freq * 2.0) * localT) * exp(-8.0 * localT)
                    sum += tone * attack * decay
                }
            }
            val tailFade = tailFadeOut(tSec, totalSamples / SAMPLE_RATE.toDouble(), 0.045)
            (sum / 2.2) * tailFade
        }
    }

    private fun synthesizePalaceGraduationPcm(durationMs: Int): ByteArray {
        // Ceremonial ascending arpeggio: C5, E5, G5, B5, C6, E6 with soft shimmer
        val notes = doubleArrayOf(523.25, 659.25, 783.99, 987.77, 1046.50, 1318.51)
        val onsets = doubleArrayOf(0.0, 0.075, 0.150, 0.235, 0.320, 0.420)
        return renderPcm(durationMs, masterGain = 0.30) { _, totalSamples, tSec ->
            var sum = 0.0
            for (i in notes.indices) {
                val localT = tSec - onsets[i]
                if (localT >= 0.0) {
                    val attack = min(1.0, localT / 0.009)
                    val decayRate = if (i >= 4) 2.9 else 3.8
                    val decay = exp(-decayRate * localT)
                    val f = notes[i]
                    val voice = 0.72 * sin(2.0 * PI * f * localT) +
                        0.20 * sin(2.0 * PI * (f * 2.0) * localT) * exp(-5.5 * localT) +
                        0.08 * sin(2.0 * PI * (f * 3.0) * localT) * exp(-9.0 * localT)
                    sum += voice * attack * decay
                }
            }
            val tailFade = tailFadeOut(tSec, totalSamples / SAMPLE_RATE.toDouble(), 0.08)
            (sum / 2.5) * tailFade
        }
    }

    private fun synthesizeAgentReloadCompletePcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.085) { _, _, tSec ->
            // Classic FC 8-bit 2-step mechanical reload "Ka-Chik!"
            val freq = if (tSec < 0.045) 523.25 else 880.0
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val pulse = if (phase < 0.25) 0.85 else -0.85
            val localT = if (tSec < 0.045) tSec else (tSec - 0.045)
            val env = min(1.0, localT / 0.002) * exp(-22.0 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.015)
            pulse * env * tailFade
        }
    }

    private fun synthesizeZeroGMarimbaPcm(durationMs: Int, intensity: Float): ByteArray {
        val totalSec = durationMs / 1000.0
        val fStart = 380.0 + 180.0 * intensity
        val fEnd = fStart * 1.45
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.075 * intensity) { _, _, tSec ->
            val p = (tSec / totalSec).coerceIn(0.0, 1.0)
            val freq = fStart + (fEnd - fStart) * p
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.25) 0.85 else -0.85
            val env = min(1.0, tSec / 0.002) * exp(-18.0 * tSec)
            val tailFade = tailFadeOut(tSec, totalSec, 0.015)
            sq * env * tailFade
        }
    }

    private fun synthesizePageTurnPcm(durationMs: Int): ByteArray {
        val rng = Random(42)
        var lowpass = 0.0
        var prevLowpass = 0.0
        val alpha = 0.14
        return renderPcm(durationMs, masterGain = 0.22) { sampleIdx, totalSamples, _ ->
            val u = sampleIdx.toDouble() / totalSamples.toDouble()
            val white = rng.nextDouble(-1.0, 1.0)
            lowpass += alpha * (white - lowpass)
            val warmFiltered = lowpass - 0.35 * prevLowpass
            prevLowpass = lowpass
            val envelope = sin(PI * u).pow(1.35)
            warmFiltered * envelope
        }
    }

    private fun synthesizeQuizFeedbackPcm(durationMs: Int, correct: Boolean): ByteArray {
        return if (correct) {
            // Bright ascending fifth: G5 -> D6
            renderPcm(durationMs, masterGain = 0.26) { _, totalSamples, tSec ->
                var sum = 0.0
                val attack1 = min(1.0, tSec / 0.005)
                sum += (0.85 * sin(2.0 * PI * 783.99 * tSec) + 0.15 * sin(2.0 * PI * 1567.98 * tSec)) *
                    attack1 * exp(-7.5 * tSec)
                val t2 = tSec - 0.085
                if (t2 >= 0.0) {
                    val attack2 = min(1.0, t2 / 0.005)
                    sum += (0.85 * sin(2.0 * PI * 1174.66 * t2) + 0.15 * sin(2.0 * PI * 2349.32 * t2)) *
                        attack2 * exp(-6.8 * t2)
                }
                val tailFade = tailFadeOut(tSec, totalSamples / SAMPLE_RATE.toDouble(), 0.03)
                (sum / 1.5) * tailFade
            }
        } else {
            // Muted low warm tap
            renderPcm(durationMs, masterGain = 0.22) { _, totalSamples, tSec ->
                val attack = min(1.0, tSec / 0.004)
                val freq = 220.0 - 35.0 * min(1.0, tSec / 0.15)
                val tone = 0.85 * sin(2.0 * PI * freq * tSec) + 0.15 * sin(2.0 * PI * (freq * 1.5) * tSec)
                val decay = exp(-17.0 * tSec)
                val tailFade = tailFadeOut(tSec, totalSamples / SAMPLE_RATE.toDouble(), 0.02)
                tone * attack * decay * tailFade
            }
        }
    }

    private fun synthesizeDuelArmorBreakPcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        val rng = Random(777)
        val notes = doubleArrayOf(987.77, 783.99, 659.25, 523.25, 392.00, 261.63)
        var phase = 0.0
        var noiseHold = 0.0
        return renderPcm(durationMs, masterGain = 0.13) { i, _, tSec ->
            val p = (tSec / totalSec).coerceIn(0.0, 1.0)
            val idx = (p * notes.size).toInt().coerceIn(0, notes.lastIndex)
            phase = (phase + notes[idx] / SAMPLE_RATE) % 1.0
            val pulse = if (phase < 0.25) 0.85 else -0.85
            if (i % 6 == 0) noiseHold = if (rng.nextBoolean()) 0.75 else -0.75
            val noiseEnv = if (tSec < 0.22) exp(-11.0 * tSec) else 0.0
            val env = min(1.0, tSec / 0.003) * exp(-4.8 * tSec)
            val tailFade = tailFadeOut(tSec, totalSec, 0.035)
            (pulse * 0.62 * env + noiseHold * 0.42 * noiseEnv).coerceIn(-1.0, 1.0) * tailFade
        }
    }

    private fun synthesizeDefenseHitPcm(durationMs: Int, isCrit: Boolean, combo: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        val pitchMult = java.lang.Math.pow(2.0, ((combo - 1).coerceIn(0, 8)) / 12.0)
        val rng = Random(if (isCrit) 613 else 617)
        var phase = 0.0
        var noiseHold = 0.0
        return if (isCrit) {
            renderPcm(durationMs, masterGain = 0.115) { i, _, tSec ->
                val freq = if (tSec < 0.05) 523.25 * pitchMult else if (tSec < 0.11) 783.99 * pitchMult else 1046.50 * pitchMult
                phase = (phase + freq / SAMPLE_RATE) % 1.0
                val sq = if (phase < 0.25) 0.85 else -0.85
                if (i % 5 == 0) noiseHold = if (rng.nextBoolean()) 0.7 else -0.7
                val punch = if (tSec < 0.065) noiseHold * exp(-28.0 * tSec) else 0.0
                val env = min(1.0, tSec / 0.002) * exp(-8.5 * tSec)
                val tailFade = tailFadeOut(tSec, totalSec, 0.025)
                (sq * 0.72 * env + punch * 0.35).coerceIn(-1.0, 1.0) * tailFade
            }
        } else {
            renderPcm(durationMs, masterGain = 0.095) { i, _, tSec ->
                val p = (tSec / totalSec).coerceIn(0.0, 1.0)
                val freq = (440.0 * pitchMult) * java.lang.Math.pow(2.1, p)
                phase = (phase + freq / SAMPLE_RATE) % 1.0
                val sq = if (phase < 0.25) 0.85 else -0.85
                if (i % 7 == 0) noiseHold = if (rng.nextBoolean()) 0.6 else -0.6
                val snap = if (tSec < 0.03) noiseHold * exp(-42.0 * tSec) else 0.0
                val env = min(1.0, tSec / 0.002) * exp(-14.0 * tSec)
                val tailFade = tailFadeOut(tSec, totalSec, 0.02)
                (sq * 0.75 * env + snap * 0.28).coerceIn(-1.0, 1.0) * tailFade
            }
        }
    }

    private fun synthesizeDefenseLaunchPcm(durationMs: Int, isCrit: Boolean): ByteArray {
        val totalSec = durationMs / 1000.0
        val fStart = if (isCrit) 520.0 else 720.0
        val fEnd = if (isCrit) 1480.0 else 1180.0
        var phase = 0.0
        return renderPcm(durationMs, masterGain = if (isCrit) 0.095 else 0.068) { _, _, tSec ->
            val p = (tSec / totalSec).coerceIn(0.0, 1.0)
            val freq = fStart * java.lang.Math.pow(fEnd / fStart, p)
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.25) 0.85 else -0.85
            val env = min(1.0, tSec / 0.002) * exp(-11.0 * tSec)
            val tailFade = tailFadeOut(tSec, totalSec, 0.018)
            sq * env * tailFade
        }
    }

    private fun synthesizeDefenseMissPcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.08) { _, _, tSec ->
            val freq = if (tSec < 0.065) 196.0 else 146.83
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.50) 0.80 else -0.80
            val env = min(1.0, tSec / 0.003) * exp(-14.0 * tSec)
            val tailFade = tailFadeOut(tSec, totalSec, 0.02)
            sq * env * tailFade
        }
    }

    private fun synthesizeDefenseHintPcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.09) { _, _, tSec ->
            val freq = if (tSec < 0.055) 880.0 else 1318.51
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.25) 0.85 else -0.85
            val localT = if (tSec < 0.055) tSec else (tSec - 0.055)
            val env = min(1.0, localT / 0.002) * exp(-12.5 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.02)
            sq * env * tailFade
        }
    }

    private fun synthesizeDefenseGameStartPcm(durationMs: Int, isChallenge: Boolean): ByteArray {
        val totalSec = durationMs / 1000.0
        val notes = if (isChallenge) {
            doubleArrayOf(587.33, 739.99, 880.00, 1174.66)
        } else {
            doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        }
        val stepSec = 0.072
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.11) { _, _, tSec ->
            val idx = (tSec / stepSec).toInt().coerceIn(0, notes.lastIndex)
            val localT = tSec - idx * stepSec
            phase = (phase + notes[idx] / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.25) 0.88 else -0.88
            val env = min(1.0, localT / 0.002) * exp(-7.5 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.03)
            sq * env * tailFade
        }
    }

    private fun synthesizeDefenseDangerAlertPcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.075) { _, _, tSec ->
            val slot = (tSec / 0.095).toInt()
            val localT = tSec - slot * 0.095
            if (slot > 1 || localT > 0.075) return@renderPcm 0.0
            val freq = if (localT < 0.035) 783.99 else 587.33
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.50) 0.80 else -0.80
            val env = min(1.0, localT / 0.002) * exp(-15.0 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.015)
            sq * env * tailFade
        }
    }

    private fun synthesizeDefenseNewRecordPcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50, 1318.51, 1567.98)
        val stepSec = totalSec / notes.size
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.115) { _, _, tSec ->
            val idx = (tSec / stepSec).toInt().coerceIn(0, notes.lastIndex)
            val localT = tSec - idx * stepSec
            phase = (phase + notes[idx] / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.25) 0.88 else -0.88
            val env = min(1.0, localT / 0.002) * exp(-5.8 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.035)
            sq * env * tailFade
        }
    }

    private fun synthesizeDefenseDamagePcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        val rng = Random(409)
        var phase = 0.0
        var noiseHold = 0.0
        return renderPcm(durationMs, masterGain = 0.12) { i, _, tSec ->
            val p = (tSec / totalSec).coerceIn(0.0, 1.0)
            val freq = 260.0 * java.lang.Math.pow(72.0 / 260.0, p)
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.50) 0.85 else -0.85
            if (i % 8 == 0) noiseHold = if (rng.nextBoolean()) 0.8 else -0.8
            val env = min(1.0, tSec / 0.002) * exp(-9.5 * tSec)
            val tailFade = tailFadeOut(tSec, totalSec, 0.025)
            (sq * 0.65 + noiseHold * 0.35) * env * tailFade
        }
    }

    private fun synthesizeDefenseWaveClearPcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        val stepSec = 0.095
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.11) { _, _, tSec ->
            val idx = (tSec / stepSec).toInt().coerceIn(0, notes.lastIndex)
            val localT = tSec - idx * stepSec
            phase = (phase + notes[idx] / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.25) 0.86 else -0.86
            val env = min(1.0, localT / 0.002) * exp(-6.8 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.035)
            sq * env * tailFade
        }
    }

    private fun synthesizeDefenseGameOverPcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        val notes = doubleArrayOf(493.88, 440.00, 392.00, 329.63)
        val stepSec = totalSec / notes.size
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.11) { _, _, tSec ->
            val idx = (tSec / stepSec).toInt().coerceIn(0, notes.lastIndex)
            val localT = tSec - idx * stepSec
            phase = (phase + notes[idx] / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.50) 0.82 else -0.82
            val env = min(1.0, localT / 0.004) * exp(-5.0 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.04)
            sq * env * tailFade
        }
    }

    private fun synthesizeAgentPortalOpenPcm(durationMs: Int, isBoss: Boolean): ByteArray {
        val totalSec = durationMs / 1000.0
        val notes = if (isBoss) {
            doubleArrayOf(130.81, 196.00, 261.63, 329.63, 392.00, 523.25)
        } else {
            doubleArrayOf(329.63, 440.00, 587.33, 783.99, 1046.50)
        }
        val stepSec = totalSec / notes.size
        var phase = 0.0
        var subPhase = 0.0
        return renderPcm(durationMs, masterGain = if (isBoss) 0.095 else 0.065) { _, _, tSec ->
            val idx = (tSec / stepSec).toInt().coerceIn(0, notes.lastIndex)
            val freq = notes[idx]
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val pulse = if (phase < 0.25) 0.85 else -0.85
            val wave = if (isBoss) {
                subPhase = (subPhase + (freq * 0.5) / SAMPLE_RATE) % 1.0
                val tri = 1.0 - 4.0 * kotlin.math.abs(subPhase - 0.5)
                pulse * 0.65 + tri * 0.35
            } else {
                pulse
            }
            val localT = tSec - idx * stepSec
            val env = min(1.0, localT / 0.003) * exp(-5.5 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.025)
            wave * env * tailFade
        }
    }

    private fun synthesizeAgentEnemyFirePcm(durationMs: Int, isBoss: Boolean): ByteArray {
        val totalSec = durationMs / 1000.0
        val fStart = if (isBoss) 680.0 else 980.0
        val fEnd = if (isBoss) 165.0 else 240.0
        var phase = 0.0
        return renderPcm(durationMs, masterGain = if (isBoss) 0.068 else 0.048) { _, _, tSec ->
            val p = (tSec / totalSec).coerceIn(0.0, 1.0)
            // Classic NES stepped-exponential downward laser sweep (gentle volume)
            val freq = fStart * java.lang.Math.pow(fEnd / fStart, p)
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val duty = if (isBoss) 0.50 else 0.25
            val square = if (phase < duty) 0.85 else -0.85
            val env = min(1.0, tSec / 0.002) * exp(-10.5 * tSec)
            val tailFade = tailFadeOut(tSec, totalSec, 0.018)
            square * env * tailFade
        }
    }

    private fun synthesizeAgentShieldImmunePcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.09) { _, _, tSec ->
            val freq = if (tSec < 0.04) 370.0 else 277.18
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.50) 0.82 else -0.82
            val env = min(1.0, tSec / 0.002) * exp(-16.0 * tSec)
            val tailFade = tailFadeOut(tSec, totalSec, 0.02)
            sq * env * tailFade
        }
    }

    private fun synthesizeAgentHandBlockPcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.10) { _, _, tSec ->
            // Classic FC 2-note crisp parry/coin deflect ("Ding-Ching!")
            val freq = if (tSec < 0.048) 987.77 else 1318.51
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val pulse = if (phase < 0.25) 0.90 else -0.90
            val localT = if (tSec < 0.048) tSec else (tSec - 0.048)
            val env = min(1.0, localT / 0.002) * exp(-13.5 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.02)
            pulse * env * tailFade
        }
    }

    private fun synthesizeAgentComboTierUpPcm(durationMs: Int, tier: Int): ByteArray {
        val notes = if (tier >= 3) {
            doubleArrayOf(587.33, 739.99, 880.00, 1174.66, 1479.98)
        } else {
            doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        }
        val totalSec = durationMs / 1000.0
        val stepSec = 0.072
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.11) { _, _, tSec ->
            val idx = (tSec / stepSec).toInt().coerceIn(0, notes.lastIndex)
            val localT = tSec - idx * stepSec
            phase = (phase + notes[idx] / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.25) 0.88 else -0.88
            val env = min(1.0, localT / 0.002) * exp(-7.2 * localT)
            val tailFade = tailFadeOut(tSec, totalSec, 0.035)
            sq * env * tailFade
        }
    }

    private fun synthesizeAgentBossAlertPcm(durationMs: Int): ByteArray {
        val totalSec = durationMs / 1000.0
        var phase = 0.0
        return renderPcm(durationMs, masterGain = 0.11) { _, _, tSec ->
            val pulseIdx = (tSec / 0.28).toInt()
            val nt = tSec - pulseIdx * 0.28
            if (pulseIdx > 1 || nt > 0.22) return@renderPcm 0.0
            val freq = if (nt < 0.11) 220.0 else 311.13
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            val sq = if (phase < 0.50) 0.85 else -0.85
            val env = min(1.0, nt / 0.004) * min(1.0, (0.22 - nt) / 0.025)
            val tailFade = tailFadeOut(tSec, totalSec, 0.03)
            sq * env * tailFade
        }
    }

    private inline fun renderPcm(
        durationMs: Int,
        masterGain: Double,
        sampleFn: (sampleIndex: Int, totalSamples: Int, tSec: Double) -> Double
    ): ByteArray {
        val totalSamples = ((SAMPLE_RATE * durationMs) / 1000).coerceAtLeast(1)
        val buffer = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until totalSamples) {
            val tSec = i.toDouble() / SAMPLE_RATE.toDouble()
            val normalized = (sampleFn(i, totalSamples, tSec) * masterGain).coerceIn(-0.98, 0.98)
            val pcm16 = (normalized * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            buffer.putShort(pcm16)
        }
        return buffer.array()
    }

    private fun tailFadeOut(tSec: Double, totalSec: Double, fadeWindowSec: Double): Double {
        val remaining = totalSec - tSec
        return if (remaining >= fadeWindowSec) 1.0 else (remaining / fadeWindowSec).coerceIn(0.0, 1.0)
    }

    private fun fallbackDurationMs(text: String, speed: Float): Long {
        val base = (text.length * 42L).coerceIn(320L, 950L)
        return (base / speed).toLong().coerceIn(220L, 1_100L)
    }

    companion object {
        private const val TAG = "EchoAudioEngine"
        private const val SAMPLE_RATE = 44_100
    }
}
