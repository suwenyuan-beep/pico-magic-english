package com.echoloci.spatial.audio

import com.echoloci.spatial.model.ShadowingPhase
import com.echoloci.spatial.model.WordEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Coroutine-driven bilingual pure-shadowing playback engine.
 *
 * Drives a configurable immersion cycle per word (`wordRepeatCount` passes of English pronunciation +
 * shadowing pause + optional Chinese meaning, followed by `exampleRepeatCount` passes of the English
 * example sentence when enabled), looping through `STAYING` when pinned, or emitting `COMPLETED`
 * and notifying [onWordCycleCompleted] when finished.
 */
class ShadowingEngine(
    private val audioEngine: EchoAudioEngine,
    private val scope: CoroutineScope,
    private val wordProvider: () -> WordEntry?,
    private val nextWordProvider: () -> WordEntry? = { null },
    private val pauseSecondsProvider: () -> Float,
    private val playbackSpeedProvider: () -> Float,
    private val isStayingProvider: () -> Boolean,
    private val enableChineseReadingProvider: () -> Boolean = { true },
    private val wordRepeatCountProvider: () -> Int = { 2 },
    private val enableExampleReadingProvider: () -> Boolean = { true },
    private val exampleRepeatCountProvider: () -> Int = { 1 },
    private val enableDualVoiceAlternationProvider: () -> Boolean = { true },
    private val onPhaseChanged: (ShadowingPhase) -> Unit,
    private val onWordCycleCompleted: (WordEntry) -> Unit
) {

    private val runSequence = AtomicLong(0L)
    private val paused = AtomicBoolean(false)

    @Volatile
    private var loopJob: Job? = null

    val isPaused: Boolean
        get() = paused.get()

    val isRunning: Boolean
        get() = loopJob?.isActive == true

    /**
     * Cancels any prior playback job and begins (or restarts) the shadowing cycle for the active word.
     *
     * Unless [skipInitialLead] is true (e.g. manual instant replay), waits [INITIAL_VISUAL_LEAD_MS]
     * after the word appears before beginning spoken playback.
     */
    fun startOrRestart(skipInitialLead: Boolean = false) {
        val runId = runSequence.incrementAndGet()
        paused.set(false)
        loopJob?.cancel()
        audioEngine.stopSpeech()

        loopJob = scope.launch {
            try {
                var needsVisualLead = !skipInitialLead
                while (isActive && runSequence.get() == runId) {
                    val word = wordProvider()
                    if (word == null) {
                        emitPhaseIfCurrent(runId, ShadowingPhase.IDLE)
                        return@launch
                    }

                    val speed = playbackSpeedProvider().coerceIn(0.5f, 2.0f)
                    val pauseMs = (pauseSecondsProvider().coerceIn(0.2f, 5.0f) * 1000f).toLong()
                    val wordRepeats = wordRepeatCountProvider().coerceIn(1, 3)
                    val readZh = enableChineseReadingProvider()
                    val readExample = enableExampleReadingProvider()
                    val exampleRepeats = exampleRepeatCountProvider().coerceIn(1, 3)
                    val alternateVoices = enableDualVoiceAlternationProvider()

                    if (needsVisualLead) {
                        emitPhaseIfCurrent(runId, ShadowingPhase.PREPARING)
                        delay(INITIAL_VISUAL_LEAD_MS)
                        if (!isStillActive(runId)) return@launch
                        needsVisualLead = false
                    }

                    for (pass in 1..wordRepeats) {
                        emitPhaseIfCurrent(
                            runId,
                            if (pass == 1) ShadowingPhase.PLAYING_FOREIGN_1 else ShadowingPhase.PLAYING_FOREIGN_2,
                        )
                        val wordSlotOffset = if (alternateVoices) (pass - 1) else 0
                        audioEngine.speakForeignAndWait(word, speed, wordSlotOffset)
                        if (!isStillActive(runId)) return@launch

                        emitPhaseIfCurrent(
                            runId,
                            if (pass == 1) ShadowingPhase.PAUSE_1 else ShadowingPhase.PAUSE_2,
                        )
                        delay(pauseMs)
                        if (!isStillActive(runId)) return@launch

                        if (readZh && word.meaningZh.isNotBlank()) {
                            emitPhaseIfCurrent(
                                runId,
                                if (pass == 1) ShadowingPhase.PLAYING_ZH_1 else ShadowingPhase.PLAYING_ZH_2,
                            )
                            audioEngine.speakChineseAndWait(word.meaningZh, speed)
                            if (!isStillActive(runId)) return@launch
                        }
                    }

                    if (readExample && word.exampleForeign.isNotBlank()) {
                        for (exPass in 1..exampleRepeats) {
                            emitPhaseIfCurrent(runId, ShadowingPhase.PLAYING_EXAMPLE)
                            val exSlotOffset = if (alternateVoices) {
                                if (wordRepeats == 1 && exPass == 1) 1 else (exPass - 1)
                            } else {
                                0
                            }
                            audioEngine.speakExampleAndWait(word, speed, exSlotOffset)
                            if (!isStillActive(runId)) return@launch
                            if (exPass < exampleRepeats) {
                                delay(EXAMPLE_REPEAT_GAP_MS)
                                if (!isStillActive(runId)) return@launch
                            }
                        }
                    }

                    if (isStayingProvider()) {
                        emitPhaseIfCurrent(runId, ShadowingPhase.STAYING)
                        delay(STAY_LOOP_GAP_MS)
                    } else {
                        emitPhaseIfCurrent(runId, ShadowingPhase.COMPLETED)
                        if (runSequence.get() == runId) {
                            onWordCycleCompleted(word)
                        }
                        return@launch
                    }
                }
            } catch (_: CancellationException) {
                // Clean cancellation via stop()/pause()/startOrRestart().
            }
        }
    }

    /**
     * Immediately interrupts any running cycle, pronounces a single pass via [speakBlock],
     * emits [phase] while speaking, and then rests paused in [ShadowingPhase.IDLE] on the
     * current word without advancing.
     */
    fun speakSingleShotAndStay(
        phase: ShadowingPhase,
        speakBlock: suspend (WordEntry, Float) -> Unit,
    ) {
        val runId = runSequence.incrementAndGet()
        paused.set(true)
        loopJob?.cancel()
        audioEngine.stopSpeech()

        loopJob = scope.launch {
            try {
                val word = wordProvider()
                if (word == null || runSequence.get() != runId) {
                    emitPhaseIfCurrent(runId, ShadowingPhase.IDLE)
                    return@launch
                }
                val speed = playbackSpeedProvider().coerceIn(0.5f, 2.0f)
                emitPhaseIfCurrent(runId, phase)
                speakBlock(word, speed)
                if (isActive && runSequence.get() == runId) {
                    emitPhaseIfCurrent(runId, ShadowingPhase.IDLE)
                }
            } catch (_: CancellationException) {
                // Clean cancellation when interrupted by another action.
            }
        }
    }

    /**
     * Pauses active playback and halts speech without advancing the study cursor.
     */
    fun pause() {
        runSequence.incrementAndGet()
        paused.set(true)
        loopJob?.cancel()
        loopJob = null
        audioEngine.stopSpeech()
    }

    /**
     * Resumes playback cleanly from the start of the active word cycle if paused.
     */
    fun resume() {
        if (paused.compareAndSet(true, false) || !isRunning) {
            startOrRestart()
        }
    }

    /**
     * Stops the shadowing loop, silences audio, and resets the phase to [ShadowingPhase.IDLE].
     */
    fun stop() {
        runSequence.incrementAndGet()
        paused.set(false)
        loopJob?.cancel()
        loopJob = null
        audioEngine.stopSpeech()
        onPhaseChanged(ShadowingPhase.IDLE)
    }

    private fun CoroutineScope.isStillActive(runId: Long): Boolean {
        return isActive && runSequence.get() == runId && !paused.get()
    }

    private fun CoroutineScope.emitPhaseIfCurrent(runId: Long, phase: ShadowingPhase) {
        if (isActive && runSequence.get() == runId) {
            onPhaseChanged(phase)
        }
    }

    companion object {
        private const val INITIAL_VISUAL_LEAD_MS = 250L
        private const val EXAMPLE_REPEAT_GAP_MS = 450L
        private const val STAY_LOOP_GAP_MS = 650L
    }
}
