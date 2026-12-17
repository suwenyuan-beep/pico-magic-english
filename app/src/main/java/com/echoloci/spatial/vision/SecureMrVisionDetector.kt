package com.echoloci.spatial.vision

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ml.readback.TensorContent
import com.pico.spatial.ml.readback.readbackContent
import com.pico.spatial.ml.securemr.GlobalTensor
import com.pico.spatial.ml.securemr.Pipeline
import com.pico.spatial.ml.securemr.PipelineTensorPlaceholder
import com.pico.spatial.ml.securemr.SpatialMLInstance
import com.pico.spatial.ml.securemr.SpatialMLSession
import com.pico.spatial.ml.securemr.Tensor
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.gpu.GpuDelegateFactory
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Snapshot of HMD head pose & basis vectors captured synchronously with a SecureMR VST frame.
 */
data class HmdPoseSnapshot(
    val position: Vector3,
    val forward: Vector3,
    val right: Vector3,
    val up: Vector3,
)

/**
 * Single real-time COCO-80 object detection projected from SecureMR VST pixels + hardware depth into 3D space.
 */
data class YoloDetection3D(
    val classId: Int,
    val cocoLabel: String,
    val score: Float,
    val normCenterX: Float,
    val normCenterY: Float,
    val worldPos: Vector3,
    val boxNormW: Float = 0.25f,
    val boxNormH: Float = 0.25f,
    val worldBoxW: Float = 0f,
    val worldBoxH: Float = 0f,
    val worldBoxD: Float = 0f,
    val estimatedDepthM: Float = 1.18f,
    val isEdgeClipped: Boolean = false,
    val hasHardwareDepth: Boolean = false,
    val rayOrigin: Vector3? = null,
    val rayDir: Vector3? = null,
)

/**
 * Per-frame telemetry and detection list emitted by [SecureMrVisionDetector].
 */
data class VisionFrameResult(
    val detections: List<YoloDetection3D>,
    val backendName: String,
    val inferenceMs: Long,
    val cameraOpen: Boolean,
    val errorReason: String? = null,
    val fps: Float = 0f,
    val backendTag: String = "",
    val prepMs: Long = 0L,
    val inferOnlyMs: Long = 0L,
    val inputResolutionText: String = "640×640",
)

/**
 * PICO Space Pro `SecureMR` (`SpatialMLSession` + `rectifiedVSTAccess` + `getDepthMap` + `readback`)
 * powered YOLO detector.
 *
 * Acquires lens-distortion-rectified `640x640` RGB VST images, exact 3x3 camera intrinsic matrices,
 * and real hardware depth maps directly from PICO OS 6 SpatialML, runs `yolov8n_float16.tflite`
 * on TFLite [GpuDelegate], and back-projects every detection using exact intrinsics + hardware depth.
 */
class SecureMrVisionDetector(
    context: Context,
    private val hmdPoseProvider: () -> HmdPoseSnapshot? = { null },
    private val onUnavailable: (String) -> Unit,
    private val onResult: (VisionFrameResult) -> Unit,
) {
    private val appContext: Context = context.applicationContext
    private val running = AtomicBoolean(false)

    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null

    private var mlInstance: SpatialMLInstance? = null
    private var mlSession: SpatialMLSession? = null
    private var pipeline: Pipeline? = null
    private var leftImageGlobal: GlobalTensor? = null
    private var camMatrixGlobal: GlobalTensor? = null
    private var depthMapGlobal: GlobalTensor? = null
    private var placeholderBindings: Map<PipelineTensorPlaceholder, GlobalTensor> = emptyMap()
    private var leftImageContent: TensorContent? = null
    private var camMatrixContent: TensorContent? = null
    private var depthMapContent: TensorContent? = null
    private var depthEnabled = false
    private var lastRunTask: Pipeline.RunTask? = null

    private var interpreter: Interpreter? = null
    private var gpuDelegate: GpuDelegate? = null
    private var backendName: String = "未初始化"
    private var activeLabels: List<String> = emptyList()
    private var inputWidth: Int = INPUT_SIZE
    private var inputHeight: Int = INPUT_SIZE
    private var inputDataType: DataType = DataType.FLOAT32
    private var outputShape: IntArray = intArrayOf(1, 605, 8400)
    private var outputDataType: DataType = DataType.FLOAT32
    private var inputBuffer: ByteBuffer? = null
    private var outputFloatArray: Array<Array<FloatArray>>? = null

    private val floatLut = FloatArray(256) { it / 255f }
    private var inputFloatScratch = FloatArray(INPUT_SIZE * INPUT_SIZE * 3)
    private var rgbBytesScratch = ByteArray(INPUT_SIZE * INPUT_SIZE * 3)

    private var fxPx: Float = INPUT_SIZE * 0.54f
    private var fyPx: Float = INPUT_SIZE * 0.54f
    private var cxPx: Float = INPUT_SIZE * 0.5f
    private var cyPx: Float = INPUT_SIZE * 0.5f
    private var loggedIntrinsics = false

    private var fpsWindowStartMs: Long = 0L
    private var fpsFrameCount: Int = 0
    private var lastDebugLogMs: Long = 0L
    private var currentFps: Float = 0f

    private data class RawCandidate(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val score: Float,
        val classId: Int,
    )

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val bgHandler = ensureBackgroundHandler()
        bgHandler.post {
            if (!running.get()) return@post
            if (appContext.checkSelfPermission(Manifest.permission.CAMERA) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                running.set(false)
                onUnavailable("CAMERA permission missing")
                return@post
            }
            if (!ensureInterpreterInitialized()) {
                running.set(false)
                onUnavailable("YOLO model load failed")
                return@post
            }
            if (!initSecureMrPipeline()) {
                running.set(false)
                releaseSecureMrResources()
                onUnavailable("SecureMR unavailable on this device/runtime")
                return@post
            }
            fpsWindowStartMs = 0L
            fpsFrameCount = 0
            lastDebugLogMs = 0L
            currentFps = 0f
            scheduleNextFrame(bgHandler)
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        val bgHandler = synchronized(this) { handler }
        if (bgHandler != null && bgHandler.looper.thread.isAlive &&
            bgHandler.looper.thread !== Thread.currentThread()
        ) {
            bgHandler.removeCallbacksAndMessages(null)
            bgHandler.post { releaseSecureMrResources() }
        } else {
            releaseSecureMrResources()
        }
    }

    fun release() {
        stop()
        val bgHandler = synchronized(this) { handler }
        val cleanupAction = {
            releaseSecureMrResources()
            mlInstance = null
            releaseInterpreterResources()
        }
        if (bgHandler != null && bgHandler.looper.thread.isAlive &&
            bgHandler.looper.thread !== Thread.currentThread()
        ) {
            val latch = CountDownLatch(1)
            val posted = bgHandler.post {
                try {
                    cleanupAction()
                } finally {
                    latch.countDown()
                }
            }
            if (posted) {
                runCatching { latch.await(800, TimeUnit.MILLISECONDS) }
            } else {
                cleanupAction()
            }
        } else {
            cleanupAction()
        }
        synchronized(this) {
            runCatching { handlerThread?.quitSafely() }
            handlerThread = null
            handler = null
        }
    }

    @Synchronized
    private fun ensureBackgroundHandler(): Handler {
        val existingHandler = handler
        val existingThread = handlerThread
        if (existingHandler != null && existingThread != null && existingThread.isAlive) {
            return existingHandler
        }
        val thread = HandlerThread("EchoLociSecureMrYolo").apply { start() }
        handlerThread = thread
        return Handler(thread.looper).also { handler = it }
    }

    private fun initSecureMrPipeline(): Boolean {
        if (pipeline != null && leftImageContent != null) return true
        return try {
            val instance = mlInstance ?: SpatialMLInstance.create(appContext).also { mlInstance = it }
            if (!instance.ready) {
                val waitStartMs = System.currentTimeMillis()
                while (running.get() && !instance.ready &&
                    System.currentTimeMillis() - waitStartMs < SSMR_CONNECT_TIMEOUT_MS
                ) {
                    try {
                        Thread.sleep(25L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
                val waitedMs = System.currentTimeMillis() - waitStartMs
                if (instance.ready) {
                    Log.i(TAG, "SpatialMLInstance connected & ready after ${waitedMs}ms.")
                } else {
                    Log.w(TAG, "SpatialMLInstance still not ready after ${waitedMs}ms.")
                    return false
                }
            }
            val initInfo = SpatialMLSession.InitInfo(
                imageWidth = INPUT_SIZE,
                imageHeight = INPUT_SIZE,
                containerWidth = 0,
                containerHeight = 0,
                containerDepth = 0,
                containerType = SpatialMLSession.ContainerType.DISABLED,
            )
            val session = instance.createSession(initInfo) ?: run {
                Log.w(TAG, "SpatialMLInstance.createSession returned null even though ready=${instance.ready}.")
                return false
            }
            val leftGlobal = session.newGlobalTensor(
                Tensor.MultiDimensionalInitInfo(
                    Tensor.DataType.Image.R8G8B8_U,
                    intArrayOf(INPUT_SIZE, INPUT_SIZE),
                )
            )
            val camGlobal = session.newGlobalTensor(
                Tensor.MultiDimensionalInitInfo(
                    Tensor.DataType.FLOAT32,
                    intArrayOf(3, 3),
                )
            )

            var depthGlobal: GlobalTensor? = null
            var builtPipeline: Pipeline? = null
            var bindings: Map<PipelineTensorPlaceholder, GlobalTensor> = emptyMap()
            var hasDepth = false

            // Try building combined rectifiedVSTAccess + getDepthMap pipeline first
            try {
                val dg = session.newGlobalTensor(
                    Tensor.MultiDimensionalInitInfo(
                        Tensor.DataType.FLOAT32,
                        intArrayOf(DEPTH_HEIGHT, DEPTH_WIDTH),
                    )
                )
                val p = session.newPipeline()
                val leftPh = p.newPlaceholderLike(leftGlobal)
                val camPh = p.newPlaceholderLike(camGlobal)
                val depthPh = p.newPlaceholderLike(dg)
                p.rectifiedVSTAccess(null, leftPh, null, camPh)
                p.getDepthMap(depthPh)
                depthGlobal = dg
                builtPipeline = p
                bindings = mapOf(
                    leftPh to leftGlobal,
                    camPh to camGlobal,
                    depthPh to dg,
                )
                hasDepth = true
            } catch (t: Throwable) {
                Log.w(TAG, "SecureMR getDepthMap pipeline init failed; trying VST-only pipeline.", t)
                val p = session.newPipeline()
                val leftPh = p.newPlaceholderLike(leftGlobal)
                val camPh = p.newPlaceholderLike(camGlobal)
                p.rectifiedVSTAccess(null, leftPh, null, camPh)
                builtPipeline = p
                bindings = mapOf(
                    leftPh to leftGlobal,
                    camPh to camGlobal,
                )
                hasDepth = false
            }

            val leftContent = leftGlobal.readbackContent()
            val camContent = camGlobal.readbackContent()
            val depthContent = depthGlobal?.readbackContent()

            mlInstance = instance
            mlSession = session
            pipeline = builtPipeline
            leftImageGlobal = leftGlobal
            camMatrixGlobal = camGlobal
            depthMapGlobal = depthGlobal
            placeholderBindings = bindings
            leftImageContent = leftContent
            camMatrixContent = camContent
            depthMapContent = depthContent
            depthEnabled = hasDepth
            lastRunTask = null
            loggedIntrinsics = false

            Log.i(
                TAG,
                "SecureMR pipeline ready: vst=${INPUT_SIZE}x${INPUT_SIZE} " +
                    "depth=${if (hasDepth) "${DEPTH_WIDTH}x${DEPTH_HEIGHT}" else "disabled"} " +
                    "backend=$backendName"
            )
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed initializing SecureMR session/pipeline.", t)
            false
        }
    }

    private fun scheduleNextFrame(bgHandler: Handler) {
        if (!running.get()) return
        bgHandler.post {
            if (!running.get()) return@post
            try {
                processSingleFrame()
            } catch (t: Throwable) {
                Log.w(TAG, "SecureMR frame execution failed; falling back to Camera2.", t)
                running.set(false)
                releaseSecureMrResources()
                onUnavailable(t.message ?: "SecureMR frame failed")
                return@post
            }
            if (running.get()) {
                scheduleNextFrame(bgHandler)
            }
        }
    }

    private fun processSingleFrame() {
        val p = pipeline ?: return
        val leftContent = leftImageContent ?: return
        val camContent = camMatrixContent ?: return
        val interp = interpreter ?: return
        val inBuf = inputBuffer ?: return
        val outArr = outputFloatArray ?: return

        val startMs = System.currentTimeMillis()

        lastRunTask = p.submit(placeholderBindings, null, lastRunTask)
        leftContent.update()
        camContent.update()
        depthMapContent?.update()
        // Capture HMD pose right when the SecureMR frame lands to minimize rotational lag
        val framePose = hmdPoseProvider()

        // 1. Read exact 3x3 camera intrinsic matrix
        parseCameraMatrix(camContent.buffer)

        // 2. Unpack 640x640 rectified RGB into TFLite FloatBuffer + preview Bitmap
        val imgBuf = leftContent.buffer
        val expectedRgb = INPUT_SIZE * INPUT_SIZE * 3
        if (imgBuf.capacity() < expectedRgb) {
            return
        }
        imgBuf.rewind()
        imgBuf.get(rgbBytesScratch, 0, expectedRgb)

        val lut = floatLut
        val scratch = inputFloatScratch
        for (i in 0 until expectedRgb) {
            scratch[i] = lut[rgbBytesScratch[i].toInt() and 0xFF]
        }
        inBuf.rewind()
        inBuf.asFloatBuffer().put(scratch)

        val afterPrepMs = System.currentTimeMillis()
        val prepMs = (afterPrepMs - startMs).coerceAtLeast(0L)

        // 3. Run GPU YOLO inference
        inBuf.rewind()
        interp.run(inBuf, outArr)

        val depthBuf = if (depthEnabled) depthMapContent?.buffer else null
        val detections = parseYoloDetections(outArr[0], framePose, depthBuf)

        val endMs = System.currentTimeMillis()
        val inferMs = (endMs - afterPrepMs).coerceAtLeast(1L)
        val elapsed = (endMs - startMs).coerceAtLeast(1L)

        if (fpsWindowStartMs == 0L) {
            fpsWindowStartMs = endMs
            fpsFrameCount = 0
            currentFps = 1000f / elapsed.toFloat()
        } else {
            fpsFrameCount++
            val windowElapsedMs = endMs - fpsWindowStartMs
            if (windowElapsedMs >= FPS_WINDOW_MS) {
                currentFps = (fpsFrameCount * 1000f) / windowElapsedMs.toFloat()
                fpsWindowStartMs = endMs
                fpsFrameCount = 0
            }
        }

        if (lastDebugLogMs == 0L || endMs - lastDebugLogMs >= DEBUG_LOG_INTERVAL_MS) {
            lastDebugLogMs = endMs
            val labelsSummary = if (detections.isEmpty()) {
                "none"
            } else {
                detections.joinToString(",") {
                    val dTag = if (it.hasHardwareDepth) "hw" else "est"
                    "${it.cocoLabel}(${"%.2f".format(it.score)}/${"%.2f".format(it.estimatedDepthM)}m:$dTag)"
                }
            }
            Log.i(
                TAG,
                "SecureMR frame: backend=$backendName vst=${INPUT_SIZE}x${INPUT_SIZE} " +
                    "depth=$depthEnabled prepMs=$prepMs inferMs=$inferMs totalMs=$elapsed " +
                    "fps=${"%.1f".format(currentFps)} detections=${detections.size} [$labelsSummary]"
            )
        }

        onResult(
            VisionFrameResult(
                detections = detections,
                backendName = "OIv7 $backendName · ${"%.1f".format(currentFps)}fps",
                inferenceMs = elapsed,
                cameraOpen = true,
                fps = currentFps,
                backendTag = "OIv7-$backendName",
                prepMs = prepMs,
                inferOnlyMs = inferMs,
                inputResolutionText = "${INPUT_SIZE}×${INPUT_SIZE}",
            )
        )
    }

    private fun parseCameraMatrix(buf: ByteBuffer) {
        if (buf.capacity() < 9 * 4) return
        buf.order(ByteOrder.LITTLE_ENDIAN)
        buf.rewind()
        val k0 = buf.float // fx
        buf.float
        val k2 = buf.float // cx
        buf.float
        val k4 = buf.float // fy
        val k5 = buf.float // cy
        if (k0.isFinite() && k4.isFinite() && k0 in 120f..2000f && k4 in 120f..2000f) {
            fxPx = k0
            fyPx = k4
            cxPx = if (k2.isFinite() && k2 in 50f..(INPUT_SIZE - 50f)) k2 else INPUT_SIZE * 0.5f
            cyPx = if (k5.isFinite() && k5 in 50f..(INPUT_SIZE - 50f)) k5 else INPUT_SIZE * 0.5f
            if (!loggedIntrinsics) {
                loggedIntrinsics = true
                Log.i(
                    TAG,
                    "SecureMR calibrated intrinsics: fx=${"%.1f".format(fxPx)} fy=${"%.1f".format(fyPx)} " +
                        "cx=${"%.1f".format(cxPx)} cy=${"%.1f".format(cyPx)}"
                )
            }
        }
    }

    private data class DepthProfile(
        val frontDepthM: Float,
        val spreadDepthM: Float,
    )

    private fun sampleSingleDepthAtSlope(
        depthBuf: ByteBuffer,
        slopeX: Float,
        slopeY: Float,
    ): Float? {
        // PICO SecureMR getDepthMap FOV: 109 deg horizontal x 90 deg vertical (origin at HMD center)
        val depthU = 0.5f + slopeX / (2f * DEPTH_TAN_HALF_HFOV)
        val depthV = 0.5f - slopeY / (2f * DEPTH_TAN_HALF_VFOV)
        if (depthU !in 0.02f..0.98f || depthV !in 0.02f..0.98f) return null
        val col = (depthU * (DEPTH_WIDTH - 1)).toInt().coerceIn(0, DEPTH_WIDTH - 1)
        val row = (depthV * (DEPTH_HEIGHT - 1)).toInt().coerceIn(0, DEPTH_HEIGHT - 1)
        val raw = depthBuf.getFloat((row * DEPTH_WIDTH + col) shl 2)
        return if (raw.isFinite() && raw in 0.25f..4.50f) raw else null
    }

    private fun sampleObjectDepthProfile(
        depthBuf: ByteBuffer?,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        centerSlopeX: Float,
        centerSlopeY: Float,
    ): DepthProfile? {
        if (depthBuf == null || depthBuf.capacity() < DEPTH_WIDTH * DEPTH_HEIGHT * 4) return null
        depthBuf.order(ByteOrder.LITTLE_ENDIAN)

        // 1-step left-camera -> HMD-center parallax compensation for getDepthMap() lookup
        val roughDepth = sampleSingleDepthAtSlope(depthBuf, centerSlopeX, centerSlopeY) ?: 1.0f
        val parallaxShiftX = LEFT_CAM_OFFSET_X_M / roughDepth.coerceIn(0.32f, 4.0f)

        // Sample 5x5 grid inside the inner 55% of the YOLO bbox (avoids background edge leakage)
        val insetX = (x2 - x1) * 0.225f
        val insetY = (y2 - y1) * 0.225f
        val innerX1 = (x1 + insetX).coerceIn(0.02f, 0.98f)
        val innerX2 = (x2 - insetX).coerceIn(innerX1, 0.98f)
        val innerY1 = (y1 + insetY).coerceIn(0.02f, 0.98f)
        val innerY2 = (y2 - insetY).coerceIn(innerY1, 0.98f)

        val samples = FloatArray(25)
        var count = 0
        for (gy in 0..4) {
            val fy = gy / 4f
            val vPx = (innerY1 + (innerY2 - innerY1) * fy) * INPUT_SIZE
            val sY = -(vPx - cyPx) / fyPx
            for (gx in 0..4) {
                val fx = gx / 4f
                val uPx = (innerX1 + (innerX2 - innerX1) * fx) * INPUT_SIZE
                val sX = (uPx - cxPx) / fxPx + parallaxShiftX
                val d = sampleSingleDepthAtSlope(depthBuf, sX, sY)
                if (d != null) {
                    samples[count++] = d
                }
            }
        }
        if (count < 3) return null
        samples.sort(0, count)
        val frontIdx = (count * 0.25f).toInt().coerceIn(0, count - 1)
        val backIdx = (count * 0.75f).toInt().coerceIn(frontIdx, count - 1)
        val frontDepth = samples[frontIdx]
        val spreadDepth = (samples[backIdx] - samples[frontIdx]).coerceIn(0f, 0.85f)
        return DepthProfile(frontDepthM = frontDepth, spreadDepthM = spreadDepth)
    }

    private fun estimatePhysicalDepthMeters(
        cocoLabel: String,
        physW: Float,
        physH: Float,
        measuredSpreadD: Float?,
    ): Float {
        val key = cocoLabel.trim().lowercase()
        val minWH = minOf(physW, physH)
        val (priorD, minD, maxD) = when {
            key in THIN_FLAT_LABELS -> Triple(minWH * 0.16f, 0.04f, 0.14f)
            key in SEMI_FLAT_LABELS -> Triple(minWH * 0.45f, 0.10f, 0.28f)
            key in CYLINDRICAL_LABELS -> Triple(physW * 0.92f, 0.06f, 0.28f)
            key in BULKY_FURNITURE_LABELS -> Triple(max(physW, physH) * 0.62f, 0.30f, 0.85f)
            else -> Triple(minWH * 0.55f, 0.08f, 0.45f)
        }
        val clampedPrior = priorD.coerceIn(minD, maxD)
        if (measuredSpreadD != null && measuredSpreadD > 0.025f) {
            val measuredClamped = (measuredSpreadD * 1.35f).coerceIn(minD, maxD)
            return (clampedPrior * 0.55f + measuredClamped * 0.45f).coerceIn(minD, maxD)
        }
        return clampedPrior
    }

    private fun parseYoloDetections(
        rows: Array<FloatArray>,
        framePose: HmdPoseSnapshot?,
        depthBuf: ByteBuffer?,
    ): List<YoloDetection3D> {
        if (rows.isEmpty()) return emptyList()
        val labels = activeLabels
        val rowLen = rows[0].size
        val rawCandidates = ArrayList<RawCandidate>(16)

        if (rows.size >= 84 && rows.size == 4 + labels.size && rowLen > 100) {
            val numClasses = labels.size
            for (anchor in 0 until rowLen) {
                var bestScore = 0f
                var bestCid = -1
                for (c in 0 until numClasses) {
                    val s = rows[4 + c][anchor]
                    if (s > bestScore) {
                        bestScore = s
                        bestCid = c
                    }
                }
                if (bestCid >= 0 && bestScore >= CONFIDENCE_THRESHOLD) {
                    val cx = rows[0][anchor]
                    val cy = rows[1][anchor]
                    val bw = rows[2][anchor]
                    val bh = rows[3][anchor]
                    rawCandidates.add(
                        RawCandidate(
                            cx - bw * 0.5f,
                            cy - bh * 0.5f,
                            cx + bw * 0.5f,
                            cy + bh * 0.5f,
                            bestScore,
                            bestCid,
                        )
                    )
                }
            }
        } else if (rowLen >= 84 && rowLen == 4 + labels.size && rows.size > 100) {
            val numClasses = labels.size
            for (row in rows) {
                var bestScore = 0f
                var bestCid = -1
                for (c in 0 until numClasses) {
                    val s = row[4 + c]
                    if (s > bestScore) {
                        bestScore = s
                        bestCid = c
                    }
                }
                if (bestCid >= 0 && bestScore >= CONFIDENCE_THRESHOLD) {
                    val cx = row[0]
                    val cy = row[1]
                    val bw = row[2]
                    val bh = row[3]
                    rawCandidates.add(
                        RawCandidate(
                            cx - bw * 0.5f,
                            cy - bh * 0.5f,
                            cx + bw * 0.5f,
                            cy + bh * 0.5f,
                            bestScore,
                            bestCid,
                        )
                    )
                }
            }
        } else if (rowLen == 6) {
            for (row in rows) {
                val score = row[4]
                if (!score.isFinite() || score < CONFIDENCE_THRESHOLD) continue
                val cid = row[5].toInt()
                if (cid !in labels.indices) continue
                rawCandidates.add(RawCandidate(row[0], row[1], row[2], row[3], score, cid))
            }
        }

        val nmsKept = applyClassNms(rawCandidates)
        val results = ArrayList<YoloDetection3D>(nmsKept.size)
        for (c in nmsKept) {
            if (c.classId !in labels.indices) continue
            val cocoLabel = labels[c.classId]
            if (cocoLabel.lowercase() in IGNORED_LABELS_LOWER) continue
            val maxCoord = max(max(c.x1, c.x2), max(c.y1, c.y2))
            val normDiv = if (maxCoord > 2.0f) INPUT_SIZE.toFloat() else 1.0f
            val x1 = (c.x1 / normDiv).coerceIn(0f, 1f)
            val y1 = (c.y1 / normDiv).coerceIn(0f, 1f)
            val x2 = (c.x2 / normDiv).coerceIn(0f, 1f)
            val y2 = (c.y2 / normDiv).coerceIn(0f, 1f)

            val camX = ((x1 + x2) * 0.5f).coerceIn(0.02f, 0.98f)
            val camY = ((y1 + y2) * 0.5f).coerceIn(0.02f, 0.98f)
            val boxW = (x2 - x1).coerceIn(0.04f, 0.95f)
            val boxH = (y2 - y1).coerceIn(0.04f, 0.95f)
            val edgeClipped = camX < 0.10f || camX > 0.90f || camY < 0.08f || camY > 0.92f

            val uPx = camX * INPUT_SIZE
            val vPx = camY * INPUT_SIZE
            val dirCamX = (uPx - cxPx) / fxPx
            val dirCamY = -(vPx - cyPx) / fyPx
            val dirCamZ = -1f
            val dirLen = sqrt(dirCamX * dirCamX + dirCamY * dirCamY + dirCamZ * dirCamZ).coerceAtLeast(1e-4f)
            val unitCam = Vector3(dirCamX / dirLen, dirCamY / dirLen, dirCamZ / dirLen)

            val depthProfile = sampleObjectDepthProfile(depthBuf, x1, y1, x2, y2, dirCamX, dirCamY)
            val fallbackDepth = (0.35f / max(boxW, boxH).coerceIn(0.14f, 0.75f)).coerceIn(0.45f, 2.60f)
            val depthM = depthProfile?.frontDepthM ?: fallbackDepth

            // Calibrated physical dimensions from exact SecureMR VST intrinsics (fxPx, fyPx) + per-object depth
            val physW = ((boxW * INPUT_SIZE / fxPx.coerceAtLeast(120f)) * depthM).coerceIn(0.06f, 1.35f)
            val physH = ((boxH * INPUT_SIZE / fyPx.coerceAtLeast(120f)) * depthM).coerceIn(0.06f, 1.35f)
            val physD = estimatePhysicalDepthMeters(cocoLabel, physW, physH, depthProfile?.spreadDepthM)

            val rayOrigin: Vector3?
            val rayDir: Vector3?
            val worldPos: Vector3
            if (framePose != null) {
                val rx = framePose.right.x * unitCam.x + framePose.up.x * unitCam.y + framePose.forward.x * (-unitCam.z)
                val ry = framePose.right.y * unitCam.x + framePose.up.y * unitCam.y + framePose.forward.y * (-unitCam.z)
                val rz = framePose.right.z * unitCam.x + framePose.up.z * unitCam.y + framePose.forward.z * (-unitCam.z)
                val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-4f)
                val unitWorld = Vector3(rx / rLen, ry / rLen, rz / rLen)

                // rectifiedVSTAccess(leftImageResult) originates from the left VST camera (-3.2cm X from HMD center)
                rayOrigin = Vector3(
                    framePose.position.x + framePose.right.x * LEFT_CAM_OFFSET_X_M + framePose.forward.x * CAM_OFFSET_Z_M,
                    framePose.position.y + framePose.right.y * LEFT_CAM_OFFSET_X_M + framePose.forward.y * CAM_OFFSET_Z_M,
                    framePose.position.z + framePose.right.z * LEFT_CAM_OFFSET_X_M + framePose.forward.z * CAM_OFFSET_Z_M,
                )
                rayDir = unitWorld
                // Place front face flush on measured front surface depth, so box center sits at front + 0.5 * physD
                val surfaceRayDist = (depthM / (-unitCam.z).coerceAtLeast(0.35f)).coerceIn(0.28f, 4.50f)
                val centerRayDist = (surfaceRayDist + physD * 0.50f).coerceIn(0.30f, 4.85f)
                worldPos = Vector3(
                    rayOrigin.x + unitWorld.x * centerRayDist,
                    rayOrigin.y + unitWorld.y * centerRayDist,
                    rayOrigin.z + unitWorld.z * centerRayDist,
                )
            } else {
                rayOrigin = null
                rayDir = null
                worldPos = Vector3(dirCamX * depthM, 1.32f + dirCamY * depthM, -(depthM + physD * 0.50f))
            }

            results.add(
                YoloDetection3D(
                    classId = c.classId,
                    cocoLabel = cocoLabel,
                    score = c.score,
                    normCenterX = camX,
                    normCenterY = camY,
                    worldPos = worldPos,
                    boxNormW = boxW,
                    boxNormH = boxH,
                    worldBoxW = physW,
                    worldBoxH = physH,
                    worldBoxD = physD,
                    estimatedDepthM = depthM,
                    isEdgeClipped = edgeClipped,
                    hasHardwareDepth = depthProfile != null,
                    rayOrigin = rayOrigin,
                    rayDir = rayDir,
                )
            )
        }

        val bestByLabel = LinkedHashMap<String, YoloDetection3D>()
        for (item in results.sortedByDescending { it.score }) {
            bestByLabel.putIfAbsent(item.cocoLabel, item)
            if (bestByLabel.size >= MAX_DISPLAY_DETECTIONS) break
        }
        return bestByLabel.values.toList()
    }

    private fun applyClassNms(candidates: List<RawCandidate>): List<RawCandidate> {
        if (candidates.size <= 1) return candidates
        val sorted = candidates.sortedByDescending { it.score }
        val kept = ArrayList<RawCandidate>(sorted.size.coerceAtMost(12))
        for (cand in sorted) {
            var suppressed = false
            for (prev in kept) {
                if (prev.classId == cand.classId && computeIou(prev, cand) > NMS_IOU_THRESHOLD) {
                    suppressed = true
                    break
                }
            }
            if (!suppressed) {
                kept.add(cand)
                if (kept.size >= MAX_NMS_CANDIDATES) break
            }
        }
        return kept
    }

    private fun computeIou(a: RawCandidate, b: RawCandidate): Float {
        val ix1 = max(a.x1, b.x1)
        val iy1 = max(a.y1, b.y1)
        val ix2 = min(a.x2, b.x2)
        val iy2 = min(a.y2, b.y2)
        val inter = (ix2 - ix1).coerceAtLeast(0f) * (iy2 - iy1).coerceAtLeast(0f)
        if (inter <= 0f) return 0f
        val areaA = ((a.x2 - a.x1) * (a.y2 - a.y1)).coerceAtLeast(1e-6f)
        val areaB = ((b.x2 - b.x1) * (b.y2 - b.y1)).coerceAtLeast(1e-6f)
        return inter / (areaA + areaB - inter).coerceAtLeast(1e-6f)
    }

    private fun ensureInterpreterInitialized(): Boolean {
        if (interpreter != null) return true

        val modelBuffer = loadMappedModel(MODEL_ASSET_OIV7) ?: return false
        activeLabels = loadOiv7Labels()
        if (activeLabels.isEmpty()) {
            Log.e(TAG, "Failed loading Open Images V7 labels from $LABELS_ASSET_OIV7")
            return false
        }

        var created: Interpreter? = null
        var delegate: GpuDelegate? = null
        var chosenBackend = "CPU"

        try {
            val compatList = CompatibilityList()
            val gpuOpts = if (compatList.isDelegateSupportedOnThisDevice) {
                compatList.bestOptionsForThisDevice.apply {
                    setPrecisionLossAllowed(true)
                    setQuantizedModelsAllowed(true)
                    setInferencePreference(
                        GpuDelegateFactory.Options.INFERENCE_PREFERENCE_FAST_SINGLE_ANSWER
                    )
                }
            } else {
                GpuDelegateFactory.Options().apply {
                    setPrecisionLossAllowed(true)
                    setQuantizedModelsAllowed(true)
                    setInferencePreference(
                        GpuDelegateFactory.Options.INFERENCE_PREFERENCE_FAST_SINGLE_ANSWER
                    )
                }
            }
            delegate = GpuDelegate(gpuOpts)
            val interpOpts = Interpreter.Options().apply {
                addDelegate(delegate)
                setNumThreads(4)
            }
            modelBuffer.rewind()
            created = Interpreter(modelBuffer, interpOpts)
            chosenBackend = "GPU"
        } catch (t: Throwable) {
            Log.w(TAG, "GPU delegate unavailable ($t); falling back to XNNPACK CPU.")
            runCatching { created?.close() }
            runCatching { delegate?.close() }
            created = null
            delegate = null
        }

        if (created == null) {
            try {
                val cpuOpts = Interpreter.Options().apply {
                    setNumThreads(4)
                    setUseXNNPACK(true)
                }
                modelBuffer.rewind()
                created = Interpreter(modelBuffer, cpuOpts)
                chosenBackend = "CPU"
            } catch (t: Throwable) {
                Log.e(TAG, "Failed initializing TFLite interpreter.", t)
                return false
            }
        }

        val inTensor = created.getInputTensor(0)
        val inShape = inTensor.shape()
        if (inShape.size >= 4) {
            inputHeight = inShape[1]
            inputWidth = inShape[2]
        }
        inputDataType = inTensor.dataType()
        val outTensor = created.getOutputTensor(0)
        outputShape = outTensor.shape()
        outputDataType = outTensor.dataType()

        inputBuffer = ByteBuffer.allocateDirect(inputWidth * inputHeight * 3 * 4)
            .order(ByteOrder.nativeOrder())
        if (outputShape.size == 3 && outputDataType == DataType.FLOAT32) {
            outputFloatArray = Array(1) { Array(outputShape[1]) { FloatArray(outputShape[2]) } }
        }

        interpreter = created
        gpuDelegate = delegate
        backendName = chosenBackend
        Log.i(
            TAG,
            "Loaded YOLO OIv7 ($MODEL_ASSET_OIV7) on $chosenBackend: " +
                "labels=${activeLabels.size} in=${inShape.contentToString()} out=${outputShape.contentToString()}"
        )
        return true
    }

    private fun loadOiv7Labels(): List<String> {
        return runCatching {
            appContext.assets.open(LABELS_ASSET_OIV7).bufferedReader().useLines { lines ->
                lines.map { it.trim() }.filter { it.isNotEmpty() }.toList()
            }
        }.getOrDefault(emptyList())
    }

    private fun loadMappedModel(assetPath: String): MappedByteBuffer? {
        return try {
            appContext.assets.openFd(assetPath).use { afd ->
                FileInputStream(afd.fileDescriptor).use { fis ->
                    fis.channel.map(
                        FileChannel.MapMode.READ_ONLY,
                        afd.startOffset,
                        afd.declaredLength,
                    )
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to mmap $assetPath", t)
            null
        }
    }

    private fun releaseSecureMrResources() {
        runCatching { leftImageContent?.close() }
        leftImageContent = null
        runCatching { camMatrixContent?.close() }
        camMatrixContent = null
        runCatching { depthMapContent?.close() }
        depthMapContent = null
        placeholderBindings = emptyMap()
        lastRunTask = null
        pipeline = null
        leftImageGlobal = null
        camMatrixGlobal = null
        depthMapGlobal = null
        mlSession = null
        depthEnabled = false
        // Keep mlInstance bound across stop()/start() so SSMRService doesn't have to re-bind.
    }

    private fun releaseInterpreterResources() {
        runCatching { interpreter?.close() }
        interpreter = null
        runCatching { gpuDelegate?.close() }
        gpuDelegate = null
        inputBuffer = null
        outputFloatArray = null
    }

    companion object {
        private const val TAG = "SecureMrVisionDetector"
        private const val MODEL_ASSET_OIV7 = "models/yolov8n_oiv7_float16.tflite"
        private const val LABELS_ASSET_OIV7 = "models/oiv7_labels.txt"
        private const val INPUT_SIZE = 640
        private const val DEPTH_WIDTH = 320
        private const val DEPTH_HEIGHT = 240
        private val DEPTH_TAN_HALF_HFOV = tan(Math.toRadians(109.0 * 0.5)).toFloat()
        private val DEPTH_TAN_HALF_VFOV = tan(Math.toRadians(90.0 * 0.5)).toFloat()
        private const val LEFT_CAM_OFFSET_X_M = -0.032f
        private const val CAM_OFFSET_Z_M = 0.02f
        private const val CONFIDENCE_THRESHOLD = 0.35f
        private const val NMS_IOU_THRESHOLD = 0.45f
        private const val MAX_NMS_CANDIDATES = 24
        private const val MAX_DISPLAY_DETECTIONS = 16
        private const val FPS_WINDOW_MS = 500L
        private const val DEBUG_LOG_INTERVAL_MS = 2000L
        private const val SSMR_CONNECT_TIMEOUT_MS = 5000L

        /**
         * Whole-scene architectural/background classes in Open Images V7 that trigger indoors.
         */
        private val IGNORED_LABELS_LOWER: Set<String> = setOf(
            "office building", "building", "house", "skyscraper", "convenience store",
            "castle", "tower", "porch", "tree house", "lighthouse", "swimming pool",
            "billboard",
        )

        private val THIN_FLAT_LABELS: Set<String> = setOf(
            "computer monitor", "television", "tv", "book", "mobile phone", "cell phone",
            "tablet computer", "picture frame", "whiteboard", "clock", "wall clock",
            "computer keyboard", "keyboard", "poster", "mirror", "window", "door", "remote",
        )

        private val SEMI_FLAT_LABELS: Set<String> = setOf(
            "laptop", "computer mouse", "mouse", "pillow", "handbag", "cutting board",
            "plate", "platter", "scissors", "pen", "pencil", "headphones", "glasses",
        )

        private val CYLINDRICAL_LABELS: Set<String> = setOf(
            "coffee cup", "cup", "mug", "bottle", "wine glass", "bowl", "vase",
            "flowerpot", "potted plant", "tin can", "apple", "orange", "banana", "lamp", "table lamp",
        )

        private val BULKY_FURNITURE_LABELS: Set<String> = setOf(
            "chair", "desk", "table", "dining table", "coffee table", "couch", "sofa",
            "bed", "bookcase", "shelf", "cabinetry", "wardrobe", "refrigerator",
            "microwave oven", "microwave", "oven", "backpack", "suitcase", "box", "waste container",
        )
    }
}
