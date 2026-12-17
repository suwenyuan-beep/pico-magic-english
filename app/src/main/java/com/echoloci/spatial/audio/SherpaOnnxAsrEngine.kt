package com.echoloci.spatial.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import com.echoloci.spatial.model.VoiceCannonLaunchMode
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * First-order RC high-pass front-end filter that strips DC offset, HMD breath pops, and
 * low-frequency rumble before RMS metering and ASR feature extraction.
 */
class AudioFrontEndFilter(
    cutoffHz: Float = 80f,
    sampleRate: Int = 16_000,
) {
    private val alpha: Float
    private var prevX = 0f
    private var prevY = 0f

    init {
        val safeCutoff = cutoffHz.coerceIn(1f, (sampleRate / 2f).coerceAtLeast(2f))
        val rc = 1.0 / (2.0 * PI * safeCutoff.toDouble())
        val dt = 1.0 / sampleRate.coerceAtLeast(1).toDouble()
        alpha = (rc / (rc + dt)).toFloat()
    }

    fun processInPlace(samples: FloatArray, length: Int = samples.size) {
        val count = length.coerceIn(0, samples.size)
        for (i in 0 until count) {
            val x = samples[i]
            if (!x.isFinite()) {
                samples[i] = 0f
                prevX = 0f
                prevY = 0f
                continue
            }
            val y = alpha * (prevY + x - prevX)
            prevX = x
            prevY = y
            samples[i] = y
        }
    }

    fun reset() {
        prevX = 0f
        prevY = 0f
    }
}

/**
 * Pure-Kotlin loudness, ASR conditioning, hotword formatting, and transcript helpers (JVM unit-testable).
 */
object VoiceLoudnessMapper {
    const val MIN_SCALE = 0.58f
    const val MAX_SCALE = 2.95f
    private const val RMS_FLOOR = 0.008f
    private const val RMS_SHOUT = 0.22f

    private val SENSEVOICE_TAG_REGEX = Regex("<\\|[^|]*\\|>")
    private val BRACKET_TAG_REGEX = Regex("\\[[^\\]]*]|\\([^)]*\\)")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val ONLY_PUNCT_REGEX = Regex("[\\p{P}\\p{S}\\s]+")
    private val ASCII_WORD_REGEX = Regex("[A-Za-z]+")
    private val ENGLISH_TOKEN_REGEX = Regex("[A-Za-z]+(?:['\\-][A-Za-z]+)*")
    private const val EDGE_PUNCTUATION = ".,!?;:'\"`~。．，、！？；：「」『』（）()【】《》—"
    private val QUIET_HALLUCINATIONS = setOf(
        "you", "thank you", "thanks", "thanks for watching",
        "bye", "goodbye", "okay", "ok", "um", "uh", "hmm",
        "a", "the", "oh", "ah",
    )

    fun computeRms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sumSq = 0.0
        for (sample in samples) {
            sumSq += sample.toDouble() * sample.toDouble()
        }
        return sqrt(sumSq / samples.size.toDouble()).toFloat()
    }

    fun rmsToNormalized(rms: Float): Float {
        if (rms <= RMS_FLOOR) return 0f
        val linear = ((rms - RMS_FLOOR) / (RMS_SHOUT - RMS_FLOOR)).coerceIn(0f, 1f)
        return sqrt(linear)
    }

    fun normalizedToScale(norm: Float): Float {
        return MIN_SCALE + (MAX_SCALE - MIN_SCALE) * norm.coerceIn(0f, 1f)
    }

    fun computeScale(peakRms: Float): Float = normalizedToScale(rmsToNormalized(peakRms))

    fun cleanSenseVoiceText(raw: String): String {
        val noTags = SENSEVOICE_TAG_REGEX.replace(raw, " ")
        val noBrackets = BRACKET_TAG_REGEX.replace(noTags, " ")
        val collapsed = MULTI_SPACE_REGEX.replace(noBrackets, " ").trim()
        val trimmed = collapsed.trim { ch -> ch.isWhitespace() || ch in EDGE_PUNCTUATION }
        if (trimmed.isEmpty() || ONLY_PUNCT_REGEX.matches(trimmed)) {
            return ""
        }
        return trimmed
    }

    /**
     * Cleans ASR output and converts ALL-CAPS Zipformer transcripts into natural lowercase
     * while preserving mixed-case text.
     */
    fun normalizeAsrTranscript(raw: String): String {
        val cleaned = cleanSenseVoiceText(raw)
        if (cleaned.isEmpty()) return ""
        var hasAsciiLetter = false
        var hasLowercase = false
        for (ch in cleaned) {
            if (ch in 'A'..'Z') {
                hasAsciiLetter = true
            } else if (ch in 'a'..'z') {
                hasAsciiLetter = true
                hasLowercase = true
                break
            }
        }
        return if (hasAsciiLetter && !hasLowercase) {
            cleaned.lowercase(Locale.ROOT)
        } else {
            cleaned
        }
    }

    /**
     * Extracts English-only tokens (stripping Chinese/CJK and other non-ASCII scripts),
     * then normalizes ALL-CAPS words to lowercase.
     */
    fun extractEnglishOnly(raw: String): String {
        val cleaned = cleanSenseVoiceText(raw)
        if (cleaned.isEmpty()) return ""
        val tokens = ENGLISH_TOKEN_REGEX.findAll(cleaned)
            .map { it.value }
            .toList()
        if (tokens.isEmpty()) return ""
        return normalizeAsrTranscript(tokens.joinToString(" "))
    }

    /**
     * Formats active target words for `sherpa-onnx` BPE Zipformer dynamic per-stream hotwords.
     */
    fun formatHotwordsForZipformer(words: Collection<String>, maxCount: Int = 24): String {
        val limit = maxCount.coerceAtLeast(0)
        if (limit == 0 || words.isEmpty()) return ""
        val unique = LinkedHashSet<String>()
        for (entry in words) {
            for (match in ASCII_WORD_REGEX.findAll(entry)) {
                val upper = match.value.uppercase(Locale.ROOT)
                if (upper.isNotEmpty()) {
                    unique.add(upper)
                    if (unique.size >= limit) {
                        return unique.joinToString("\n")
                    }
                }
            }
        }
        return unique.joinToString("\n")
    }

    /**
     * Filters common short silence/noise hallucinations and single-char blips when peak RMS is near floor.
     */
    fun isLikelyQuietHallucination(cleaned: String, segPeakRms: Float): Boolean {
        if (cleaned.isEmpty()) return true
        if (segPeakRms >= 0.015f) return false
        val normalized = cleaned.trim().lowercase(Locale.ROOT)
        if (normalized.length == 1) return true
        return normalized in QUIET_HALLUCINATIONS
    }

    /**
     * Prepends pre-roll audio, peak-normalizes quiet segments for ASR stability, and pads leading
     * and trailing silence so offline decoders do not clip isolated words at segment boundaries.
     */
    fun prepareAudioForWhisper(
        rawSegment: FloatArray,
        preRoll: FloatArray = FloatArray(0),
        padSamples: Int = 3520,
    ): FloatArray {
        val safePad = padSamples.coerceAtLeast(0)
        val bodyLen = preRoll.size + rawSegment.size
        val out = FloatArray(safePad + bodyLen + safePad)
        if (bodyLen == 0) return out

        var peak = 0f
        for (s in preRoll) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        for (s in rawSegment) {
            val a = abs(s)
            if (a > peak) peak = a
        }

        val gain = if (peak in 0.008f..0.84f) {
            (0.85f / peak).coerceAtMost(8.0f)
        } else {
            1.0f
        }

        var writeIdx = safePad
        for (s in preRoll) {
            out[writeIdx++] = (s * gain).coerceIn(-0.98f, 0.98f)
        }
        for (s in rawSegment) {
            out[writeIdx++] = (s * gain).coerceIn(-0.98f, 0.98f)
        }
        return out
    }

    /**
     * Prepares a cleaned transcript or sample phrase for Voice Cannon launch.
     *
     * When [wordByWord] is true, splits space-separated words into individual launches
     * while preserving internal apostrophes/hyphens and stripping edge punctuation.
     */
    fun splitUtteranceForLaunch(rawText: String, wordByWord: Boolean): List<String> {
        val cleaned = cleanSenseVoiceText(rawText)
        if (cleaned.isEmpty()) return emptyList()
        if (!wordByWord) return listOf(cleaned)

        val tokens = cleaned.split(MULTI_SPACE_REGEX).mapNotNull { token ->
            val word = token.trim { ch -> ch.isWhitespace() || ch in EDGE_PUNCTUATION }
            if (word.isEmpty() || ONLY_PUNCT_REGEX.matches(word)) null else word
        }
        return if (tokens.isEmpty()) listOf(cleaned) else tokens
    }

    /**
     * Splits cleaned speech according to [VoiceCannonLaunchMode]:
     * - [VoiceCannonLaunchMode.PHRASE]: up to [maxWords] words kept together as one launch (no char limit).
     * - [VoiceCannonLaunchMode.WORD_BY_WORD]: up to [maxWords] individual 3D words.
     */
    fun splitUtteranceForMode(
        rawText: String,
        mode: VoiceCannonLaunchMode,
        maxWords: Int = 15,
    ): List<String> {
        val cleaned = cleanSenseVoiceText(rawText)
        if (cleaned.isEmpty()) return emptyList()
        val words = cleaned.split(MULTI_SPACE_REGEX).mapNotNull { token ->
            val word = token.trim { ch -> ch.isWhitespace() || ch in EDGE_PUNCTUATION }
            if (word.isEmpty() || ONLY_PUNCT_REGEX.matches(word)) null else word
        }.take(maxWords.coerceAtLeast(1))

        if (words.isEmpty()) {
            return listOf(cleaned)
        }

        return when (mode) {
            VoiceCannonLaunchMode.PHRASE -> listOf(words.joinToString(" "))
            VoiceCannonLaunchMode.WORD_BY_WORD -> words
            VoiceCannonLaunchMode.SOUND_RAPID_LETTERS -> {
                cleaned.uppercase(Locale.ROOT)
                    .filter { it in 'A'..'Z' }
                    .map { it.toString() }
                    .take(maxWords.coerceAtLeast(1))
            }
            VoiceCannonLaunchMode.WORD_SHATTER -> words.take(1)
        }
    }
}

/**
 * Single rapid-fire 3D letter emission paired with its source word from the active wordbook.
 */
data class RapidLetterShot(
    val letter: String,
    val sourceWord: String,
)

/**
 * Circular, thread-safe stream of uppercase ASCII letters flattened strictly in wordbook spelling order.
 */
class WordbookLetterStream(
    private val fallbackWords: List<String> = DEFAULT_FALLBACK_WORDS,
) {
    private val stream = ArrayList<RapidLetterShot>()
    private var cursor = 0
    private var lastSourceKey: String? = null

    init {
        rebuildLocked(fallbackWords)
    }

    @Synchronized
    fun updateWords(words: List<String>, sourceKey: String) {
        if (sourceKey == lastSourceKey && stream.isNotEmpty()) return
        lastSourceKey = sourceKey
        rebuildLocked(words)
        cursor = 0
    }

    @Synchronized
    fun nextLetter(): RapidLetterShot {
        if (stream.isEmpty()) {
            rebuildLocked(fallbackWords)
        }
        val shot = stream[cursor % stream.size]
        cursor = (cursor + 1) % stream.size
        return shot
    }

    private fun rebuildLocked(words: List<String>) {
        stream.clear()
        appendWords(words)
        if (stream.isEmpty()) {
            appendWords(fallbackWords)
        }
        if (stream.isEmpty()) {
            appendWords(DEFAULT_FALLBACK_WORDS)
        }
    }

    private fun appendWords(words: List<String>) {
        for (word in words) {
            val cleanWord = word.trim()
            if (cleanWord.isEmpty()) continue
            for (ch in cleanWord) {
                if (ch in 'A'..'Z' || ch in 'a'..'z') {
                    stream.add(RapidLetterShot(ch.uppercaseChar().toString(), cleanWord))
                }
            }
        }
    }

    companion object {
        val DEFAULT_FALLBACK_WORDS = listOf("SPARK", "LUMINOUS", "ORBIT", "GRAVITY", "EUPHORIA")
    }
}

/**
 * Adaptive-noise-floor hysteresis gate for zero-latency sound-triggered rapid fire.
 */
class VoiceSoundTriggerGate {
    private var noiseFloorRms = INITIAL_NOISE_FLOOR
    private var active = false
    private var latestRms = 0f
    private var lastAboveOffMs = 0L
    private var lastAudioFrameMs = 0L

    @Synchronized
    fun onAudioFrame(rms: Float, nowMs: Long): Boolean {
        val cleanRms = if (rms.isFinite() && rms > 0f) rms else 0f
        latestRms = cleanRms
        lastAudioFrameMs = nowMs

        val triggerOn = maxOf(MIN_TRIGGER_ON_RMS, noiseFloorRms * 1.75f)
        val triggerOff = maxOf(MIN_TRIGGER_OFF_RMS, noiseFloorRms * 1.35f)

        if (!active) {
            if (cleanRms >= triggerOn) {
                active = true
                lastAboveOffMs = nowMs
            } else {
                val alpha = when {
                    cleanRms < noiseFloorRms -> 0.14f
                    cleanRms < MIN_TRIGGER_ON_RMS -> 0.015f
                    else -> 0f
                }
                if (alpha > 0f) {
                    noiseFloorRms = (noiseFloorRms * (1f - alpha) + cleanRms * alpha)
                        .coerceIn(MIN_NOISE_FLOOR, MAX_NOISE_FLOOR)
                }
            }
        } else {
            if (cleanRms >= triggerOff) {
                lastAboveOffMs = nowMs
            } else if (nowMs - lastAboveOffMs >= HOLD_TAIL_MS) {
                active = false
            }
        }
        return active
    }

    @Synchronized
    fun isFiring(nowMs: Long): Boolean =
        active && (nowMs - lastAudioFrameMs <= FRAME_STALE_MS)

    @Synchronized
    fun currentRms(): Float = latestRms

    @Synchronized
    fun reset() {
        noiseFloorRms = INITIAL_NOISE_FLOOR
        active = false
        latestRms = 0f
        lastAboveOffMs = 0L
        lastAudioFrameMs = 0L
    }

    companion object {
        private const val INITIAL_NOISE_FLOOR = 0.0055f
        private const val MIN_NOISE_FLOOR = 0.0025f
        private const val MAX_NOISE_FLOOR = 0.014f
        private const val MIN_TRIGGER_ON_RMS = 0.0115f
        private const val MIN_TRIGGER_OFF_RMS = 0.0082f
        private const val HOLD_TAIL_MS = 95L
        private const val FRAME_STALE_MS = 240L
    }
}

/**
 * Offline multi-accent English ASR + VAD engine powered by `sherpa-onnx`
 * (`Zipformer-GigaSpeech Int8` + `Silero VAD`) with an async decode queue, 80 Hz front-end filter,
 * 200 ms pre-roll, quiet-speech peak normalization, and per-segment dynamic hotwords.
 */
class SherpaOnnxAsrEngine(context: Context) {

    private data class SpeechSegmentJob(
        val samples: FloatArray,
        val segDurationMs: Int,
        val peakRms: Float,
        val hotwords: String,
    )

    private data class ListenCallbacks(
        val onStatusChanged: (String) -> Unit,
        val onMicStateChanged: (Boolean) -> Unit,
        val onLiveVolume: (rms: Float, scale: Float) -> Unit,
        val onUtteranceRecognized: (text: String, peakRms: Float, scale: Float) -> Unit,
        val onPartialRecognized: ((partialText: String, peakRms: Float, scale: Float) -> Boolean)?,
    )

    private val appContext: Context = context.applicationContext
    private val modelRootDir = File(appContext.filesDir, "asr")
    private val readyStampFile = File(modelRootDir, READY_STAMP_FILE)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()
    private val released = AtomicBoolean(false)
    private val sessionGen = java.util.concurrent.atomic.AtomicLong(0L)

    @Volatile
    private var listeningDesired = false

    @Volatile
    private var vad: Vad? = null

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    private var activeCallbacks: ListenCallbacks? = null

    @Volatile
    private var micCapturingNow: Boolean = false

    @Volatile
    private var rapidVolumeOnly: Boolean = false
    private val bgInitializing = AtomicBoolean(false)

    @Volatile
    private var activeHotwords: String = ""

    private var listenJob: Job? = null

    fun setRapidVolumeOnly(enabled: Boolean) {
        val changed = (rapidVolumeOnly != enabled)
        rapidVolumeOnly = enabled
        if (changed && listeningDesired && !released.get()) {
            val cb = activeCallbacks
            if (cb != null) {
                listenJob?.cancel()
                listenJob = null
                startListeningInternal(cb)
            }
        }
    }

    fun setActiveHotwords(words: Collection<String>) {
        activeHotwords = VoiceLoudnessMapper.formatHotwordsForZipformer(words)
    }

    fun startListening(
        onStatusChanged: (String) -> Unit,
        onMicStateChanged: (Boolean) -> Unit,
        onLiveVolume: (rms: Float, scale: Float) -> Unit,
        onUtteranceRecognized: (text: String, peakRms: Float, scale: Float) -> Unit,
        onPartialRecognized: ((partialText: String, peakRms: Float, scale: Float) -> Boolean)? = null,
    ) {
        if (released.get()) return
        val cb = ListenCallbacks(
            onStatusChanged = onStatusChanged,
            onMicStateChanged = onMicStateChanged,
            onLiveVolume = onLiveVolume,
            onUtteranceRecognized = onUtteranceRecognized,
            onPartialRecognized = onPartialRecognized,
        )
        activeCallbacks = cb
        if (listeningDesired && listenJob?.isActive == true) {
            cb.onMicStateChanged(micCapturingNow)
            if (micCapturingNow) {
                cb.onStatusChanged("🎙️ 本地纯英语语音已就绪")
            }
            return
        }
        listeningDesired = true
        startListeningInternal(cb)
    }

    private fun startListeningInternal(cb: ListenCallbacks) {
        val myGen = sessionGen.incrementAndGet()
        val prevJob = listenJob
        listenJob = scope.launch {
            if (prevJob != null && prevJob.isActive) {
                prevJob.cancel()
                runCatching { prevJob.join() }
            }
            if (!isActive || !listeningDesired || released.get() || sessionGen.get() != myGen) return@launch
            val notifyStatus: (String) -> Unit = { msg ->
                if (sessionGen.get() == myGen) activeCallbacks?.onStatusChanged?.invoke(msg)
            }
            val notifyMic: (Boolean) -> Unit = { on ->
                if (sessionGen.get() == myGen) activeCallbacks?.onMicStateChanged?.invoke(on)
            }
            val notifyVol: (Float, Float) -> Unit = { rms, scale ->
                if (sessionGen.get() == myGen) activeCallbacks?.onLiveVolume?.invoke(rms, scale)
            }
            val notifyUtt: (String, Float, Float) -> Unit = { text, peak, scale ->
                if (sessionGen.get() == myGen) activeCallbacks?.onUtteranceRecognized?.invoke(text, peak, scale)
            }

            if (ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.RECORD_AUDIO,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notifyStatus("⚠️ 需授予麦克风权限（可用下方试射按钮）")
                notifyMic(false)
                return@launch
            }

            if (rapidVolumeOnly) {
                // Zero-latency local AudioRecord RMS mode for sound-triggered rapid fire
                notifyStatus("🌈 正在开启声控麦克风…")
                runCaptureLoop(
                    parentScope = this,
                    onStatusChanged = notifyStatus,
                    onMicStateChanged = notifyMic,
                    onLiveVolume = notifyVol,
                    onUtteranceRecognized = notifyUtt,
                )
                return@launch
            }

            // Local offline Zipformer-GigaSpeech Int8 + Silero VAD (pure English + real-time RMS)
            notifyStatus("正在准备本地纯英语语音模型…")
            notifyMic(false)
            val ready = ensureInitialized()
            if (!ready || !isActive || !listeningDesired || released.get()) {
                if (listeningDesired && !released.get()) {
                    notifyStatus("⚠️ 语音识别准备失败，可使用下方试射按钮")
                }
                notifyMic(false)
                return@launch
            }

            runCaptureLoop(
                parentScope = this,
                onStatusChanged = notifyStatus,
                onMicStateChanged = notifyMic,
                onLiveVolume = notifyVol,
                onUtteranceRecognized = notifyUtt,
            )
        }
    }

    fun stopListening() {
        listeningDesired = false
        listenJob?.cancel()
        listenJob = null
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        stopListening()
        scope.cancel()
        runCatching { vad?.release() }
        runCatching { recognizer?.release() }
        vad = null
        recognizer = null
    }

    private suspend fun ensureInitialized(): Boolean = initMutex.withLock {
        if (released.get()) return@withLock false
        if (vad != null && recognizer != null) return@withLock true

        val sileroDest = File(modelRootDir, "silero_vad.onnx")
        val gigaDir = File(modelRootDir, "zipformer_gigaspeech")
        val encoderDest = File(gigaDir, "encoder.int8.onnx")
        val decoderDest = File(gigaDir, "decoder.onnx")
        val joinerDest = File(gigaDir, "joiner.onnx")
        val tokensDest = File(gigaDir, "tokens.txt")
        val bpeVocabDest = File(gigaDir, "bpe.vocab")

        val extractedOk = runCatching {
            val alreadyValid = readyStampFile.exists() &&
                sileroDest.length() > 100_000L &&
                encoderDest.length() > 30_000_000L &&
                decoderDest.length() > 1_000_000L &&
                joinerDest.length() > 100_000L &&
                tokensDest.length() > 1_000L &&
                bpeVocabDest.length() > 5_000L
            if (!alreadyValid) {
                if (modelRootDir.exists()) modelRootDir.deleteRecursively()
                gigaDir.mkdirs()
                copyAssetFile("asr/silero_vad.onnx", sileroDest)
                copyAssetFile("asr/zipformer_gigaspeech/encoder.int8.onnx", encoderDest)
                copyAssetFile("asr/zipformer_gigaspeech/decoder.onnx", decoderDest)
                copyAssetFile("asr/zipformer_gigaspeech/joiner.onnx", joinerDest)
                copyAssetFile("asr/zipformer_gigaspeech/tokens.txt", tokensDest)
                copyAssetFile("asr/zipformer_gigaspeech/bpe.vocab", bpeVocabDest)
                readyStampFile.writeText("ok_zipformer_gigaspeech_v1")
            }
            true
        }.onFailure { t ->
            Log.e(TAG, "Failed extracting Zipformer-GigaSpeech / Silero VAD models", t)
        }.getOrDefault(false)

        if (!extractedOk || released.get()) return@withLock false

        return@withLock runCatching {
            val sileroCfg = SileroVadModelConfig().apply {
                model = sileroDest.absolutePath
                threshold = 0.52f
                minSilenceDuration = 0.18f
                minSpeechDuration = 0.08f
                windowSize = WINDOW_SIZE
                maxSpeechDuration = 10.0f
            }
            val vadCfg = VadModelConfig().apply {
                sileroVadModelConfig = sileroCfg
                sampleRate = SAMPLE_RATE
                numThreads = 1
                provider = "cpu"
                debug = false
            }
            val newVad = Vad(assetManager = null, config = vadCfg)

            val transducerCfg = OfflineTransducerModelConfig().apply {
                encoder = encoderDest.absolutePath
                decoder = decoderDest.absolutePath
                joiner = joinerDest.absolutePath
            }
            val modelCfg = OfflineModelConfig().apply {
                transducer = transducerCfg
                tokens = tokensDest.absolutePath
                numThreads = 4
                provider = "cpu"
                debug = false
                modelingUnit = "bpe"
                bpeVocab = bpeVocabDest.absolutePath
            }
            val recCfg = OfflineRecognizerConfig().apply {
                featConfig = FeatureConfig().apply {
                    sampleRate = SAMPLE_RATE
                    featureDim = 80
                }
                modelConfig = modelCfg
                decodingMethod = "modified_beam_search"
                maxActivePaths = 4
                hotwordsScore = 2.2f
            }
            val newRec = OfflineRecognizer(assetManager = null, config = recCfg)

            vad = newVad
            recognizer = newRec
            Log.i(TAG, "Zipformer-GigaSpeech Int8 + Silero VAD initialized cleanly")
            true
        }.onFailure { t ->
            Log.e(TAG, "Failed initializing Zipformer-GigaSpeech / Silero VAD", t)
            runCatching { vad?.release() }
            runCatching { recognizer?.release() }
            vad = null
            recognizer = null
        }.getOrDefault(false)
    }

    private fun runCaptureLoop(
        parentScope: CoroutineScope,
        onStatusChanged: (String) -> Unit,
        onMicStateChanged: (Boolean) -> Unit,
        onLiveVolume: (rms: Float, scale: Float) -> Unit,
        onUtteranceRecognized: (text: String, peakRms: Float, scale: Float) -> Unit,
    ) {
        var vadResetDone = false
        vad?.let {
            runCatching { it.reset() }
            vadResetDone = true
        }

        val minBuf = runCatching {
            AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        }.getOrDefault(WINDOW_SIZE * 4).coerceAtLeast(WINDOW_SIZE * 4)
        val bufferBytes = maxOf(minBuf, WINDOW_SIZE * 8)

        val record = createAudioRecordSafely(bufferBytes)
        if (record == null) {
            onStatusChanged("⚠️ 模拟器无可用麦克风，可用下方试射按钮体验")
            onMicStateChanged(false)
            return
        }

        val pcmShorts = ShortArray(WINDOW_SIZE)
        val floatFrame = FloatArray(WINDOW_SIZE)
        val vadFrame = FloatArray(WINDOW_SIZE)
        val frontEndFilter = AudioFrontEndFilter(cutoffHz = 80f, sampleRate = SAMPLE_RATE)
        var speechPeakRms = 0f
        val rollingRms = FloatArray(3)
        var rollingIdx = 0

        val segmentChannel = Channel<SpeechSegmentJob>(
            capacity = 8,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        val decodeJob = parentScope.launch(Dispatchers.Default) {
            runDecodeLoop(
                segmentChannel = segmentChannel,
                onStatusChanged = onStatusChanged,
                onUtteranceRecognized = onUtteranceRecognized,
            )
        }

        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                onStatusChanged("⚠️ 麦克风启动受限，可用下方试射按钮体验")
                onMicStateChanged(false)
                return
            }

            micCapturingNow = true
            onMicStateChanged(true)
            onStatusChanged(
                if (rapidVolumeOnly) {
                    "🌈 声控连射已就绪 · 发出声音即从嘴部连射五彩字母"
                } else {
                    "🎙️ 本地纯英语语音已就绪 · 请开口说单词或句子"
                },
            )
            var wasRapidVolumeOnly = rapidVolumeOnly

            while (listeningDesired && !released.get()) {
                val readCount = record.read(pcmShorts, 0, WINDOW_SIZE)
                if (readCount <= 0) {
                    if (readCount < 0) break
                    continue
                }

                for (i in 0 until readCount) {
                    floatFrame[i] = pcmShorts[i] / 32768f
                }
                frontEndFilter.processInPlace(floatFrame, readCount)

                val activeSlice = if (readCount == WINDOW_SIZE) {
                    floatFrame
                } else {
                    floatFrame.copyOf(readCount)
                }

                val rms = VoiceLoudnessMapper.computeRms(activeSlice)
                val rapidNow = rapidVolumeOnly
                if (rapidNow != wasRapidVolumeOnly) {
                    wasRapidVolumeOnly = rapidNow
                    vad?.let { runCatching { it.reset() } }
                    frontEndFilter.reset()
                    speechPeakRms = 0f
                }

                if (rapidNow) {
                    onLiveVolume(rms, VoiceLoudnessMapper.computeScale(rms))
                    continue
                }

                rollingRms[rollingIdx % rollingRms.size] = rms
                rollingIdx++
                val recentMax = maxOf(rollingRms[0], maxOf(rollingRms[1], rollingRms[2]))

                // Always emit every 32ms audio frame so gesture-triggered rapid voice fire
                // works with zero latency alongside full ASR without restarting AudioRecord.
                onLiveVolume(rms, VoiceLoudnessMapper.computeScale(rms))

                val localVad = vad
                val localRec = recognizer
                if (localVad == null || localRec == null) {
                    if (bgInitializing.compareAndSet(false, true)) {
                        scope.launch {
                            try {
                                ensureInitialized()
                            } finally {
                                bgInitializing.set(false)
                            }
                        }
                    }
                    continue
                }
                if (!vadResetDone) {
                    runCatching { localVad.reset() }
                    vadResetDone = true
                }

                for (i in 0 until readCount) {
                    vadFrame[i] = (floatFrame[i] * VAD_PRE_GAIN).coerceIn(-0.98f, 0.98f)
                }
                if (readCount == WINDOW_SIZE) {
                    localVad.acceptWaveform(vadFrame)
                } else {
                    localVad.acceptWaveform(vadFrame.copyOf(readCount))
                }

                val speechNow = localVad.isSpeechDetected()
                if (speechNow) {
                    speechPeakRms = maxOf(speechPeakRms, recentMax)
                } else if (localVad.empty() && rms < 0.008f) {
                    speechPeakRms = 0f
                }

                while (!localVad.empty() && listeningDesired && !released.get()) {
                    val segment = runCatching { localVad.front() }.getOrNull()
                    runCatching { localVad.pop() }
                    val segSamples = segment?.samples ?: continue
                    if (segSamples.isEmpty()) {
                        speechPeakRms = 0f
                        continue
                    }

                    val segPeakRms = maxOf(speechPeakRms, computePeakFrameRms(segSamples))
                    speechPeakRms = 0f

                    // Silero VAD already includes its own pre-speech buffer (~112 ms);
                    // do NOT prepend an extra pre-roll ring buffer or the first syllable stutters.
                    val conditionedSamples = VoiceLoudnessMapper.prepareAudioForWhisper(
                        rawSegment = segSamples,
                        padSamples = SEGMENT_PAD_SAMPLES,
                    )

                    segmentChannel.trySend(
                        SpeechSegmentJob(
                            samples = conditionedSamples,
                            segDurationMs = (segSamples.size * 1000) / SAMPLE_RATE,
                            peakRms = segPeakRms,
                            hotwords = activeHotwords,
                        ),
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "AudioRecord capture loop ended with error", t)
            if (!released.get()) {
                onStatusChanged("⚠️ 录音采集异常，可用下方试射按钮体验")
            }
        } finally {
            micCapturingNow = false
            onMicStateChanged(false)
            segmentChannel.close()
            decodeJob.cancel()
            runCatching { record.stop() }
            runCatching { record.release() }
        }
    }

    private suspend fun runDecodeLoop(
        segmentChannel: Channel<SpeechSegmentJob>,
        onStatusChanged: (String) -> Unit,
        onUtteranceRecognized: (text: String, peakRms: Float, scale: Float) -> Unit,
    ) {
        for (job in segmentChannel) {
            if (!listeningDesired || released.get()) break
            val localRec = recognizer ?: continue
            val stream = runCatching {
                if (job.hotwords.isNotEmpty()) {
                    localRec.createStream(job.hotwords)
                } else {
                    localRec.createStream()
                }
            }.getOrNull() ?: continue

            val decodeStartMs = System.currentTimeMillis()
            val rawText = try {
                stream.acceptWaveform(job.samples, SAMPLE_RATE)
                localRec.decode(stream)
                localRec.getResult(stream).text
            } finally {
                runCatching { stream.release() }
            }
            val decodeMs = System.currentTimeMillis() - decodeStartMs

            val cleaned = VoiceLoudnessMapper.normalizeAsrTranscript(rawText)
            val hwCount = if (job.hotwords.isEmpty()) 0 else job.hotwords.count { it == '\n' } + 1
            Log.i(
                TAG,
                "LOCAL ASR seg=${job.segDurationMs}ms peakRms=${String.format(Locale.US, "%.4f", job.peakRms)} hw=$hwCount decode=${decodeMs}ms raw=\"$rawText\" -> \"$cleaned\"",
            )
            if (cleaned.isNotEmpty() &&
                (matchesActiveHotword(cleaned, job.hotwords) ||
                    !VoiceLoudnessMapper.isLikelyQuietHallucination(cleaned, job.peakRms))
            ) {
                onStatusChanged("🎙️ 已识别：$cleaned")
                val targetScale = VoiceLoudnessMapper.computeScale(job.peakRms)
                onUtteranceRecognized(cleaned, job.peakRms, targetScale)
            }
        }
    }

    private fun matchesActiveHotword(cleaned: String, hotwordsBlock: String): Boolean {
        if (hotwordsBlock.isEmpty()) return false
        val spokenTokens = cleaned.uppercase(Locale.ROOT)
            .split(Regex("[^A-Z]+"))
            .filter { it.isNotEmpty() }
            .toSet()
        if (spokenTokens.isEmpty()) return false
        return hotwordsBlock.lineSequence().any { line ->
            val hw = line.trim()
            hw.isNotEmpty() && hw in spokenTokens
        }
    }

    private fun computePeakFrameRms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var maxRms = 0f
        var idx = 0
        while (idx < samples.size) {
            val end = minOf(idx + WINDOW_SIZE, samples.size)
            var sumSq = 0.0
            for (j in idx until end) {
                val s = samples[j].toDouble()
                sumSq += s * s
            }
            val rms = sqrt(sumSq / (end - idx).coerceAtLeast(1).toDouble()).toFloat()
            if (rms > maxRms) maxRms = rms
            idx = end
        }
        return maxRms
    }

    @Suppress("MissingPermission")
    private fun createAudioRecordSafely(bufferBytes: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        for (source in sources) {
            val rec = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                )
            }.getOrNull()
            if (rec != null) {
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    return rec
                }
                runCatching { rec.release() }
            }
        }
        return null
    }

    private fun copyAssetFile(assetPath: String, destFile: File) {
        val buf = ByteArray(64 * 1024)
        appContext.assets.open(assetPath).use { input ->
            FileOutputStream(destFile).use { output ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
            }
        }
    }

    companion object {
        private const val TAG = "SherpaOnnxAsrEngine"
        private const val READY_STAMP_FILE = ".ready_zipformer_gigaspeech_v1"
        private const val SAMPLE_RATE = 16_000
        private const val WINDOW_SIZE = 512
        private const val SEGMENT_PAD_SAMPLES = 1280
        private const val VAD_PRE_GAIN = 3.5f

        @Volatile
        private var sharedInstance: SherpaOnnxAsrEngine? = null

        fun getShared(context: Context): SherpaOnnxAsrEngine {
            val existing = sharedInstance
            if (existing != null && !existing.released.get()) return existing
            return synchronized(this) {
                val cur = sharedInstance
                if (cur != null && !cur.released.get()) {
                    cur
                } else {
                    SherpaOnnxAsrEngine(context.applicationContext).also { sharedInstance = it }
                }
            }
        }
    }
}
