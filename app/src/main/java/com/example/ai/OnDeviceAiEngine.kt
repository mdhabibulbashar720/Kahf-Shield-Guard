package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import com.example.model.BlurTargetGender
import com.example.model.DetectedTarget
import com.example.model.DetectionMode
import com.example.model.FrameAnalysisResult
import com.example.model.ShieldSettings
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 100% offline 4-layer AI Privacy Engine:
 * 1. Google ML Kit bundled Face Detection (real-time tracking IDs & landmarks)
 * 2. Bundled UTKFace CNN Gender Classifier (assets/gender_utkface.tflite, 128x128 RGB [0..1], out[0]=Male, out[1]=Female)
 * 3. Google ML Kit Pose Detection (33 body landmarks for full female body blur expansion)
 * 4. Bundled Yahoo Open NSFW model (assets/nsfw_open.tflite, 224x224 BGR VGG-mean, out[0]=SFW, out[1]=NSFW)
 *
 * Also supports replacing the gender classifier with any user-imported LiteRT (.tflite) model via SAF.
 * All frames are processed strictly in RAM and immediately discarded.
 */
class OnDeviceAiEngine(private val context: Context) {

    private val detectorOptions = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
        .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
        .setMinFaceSize(0.05f)
        .enableTracking()
        .build()

    private val faceDetector: FaceDetector = FaceDetection.getClient(detectorOptions)

    private val poseOptions = PoseDetectorOptions.Builder()
        .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
        .build()

    private val poseDetector: PoseDetector = PoseDetection.getClient(poseOptions)

    // Bundled UTKFace Gender CNN
    private var bundledGenderInterpreter: Interpreter? = null
    // Bundled Yahoo Open NSFW Model
    private var nsfwInterpreter: Interpreter? = null
    // Optional user-imported custom Gender Model
    private var customInterpreter: Interpreter? = null
    private var loadedCustomModelPath: String? = null
    private var customInputSize: Int = 128
    private var customChannels: Int = 3
    private var customOutputClasses: Int = 2

    // Reusable tensor buffers to eliminate GC churn during real-time tracking
    private val genderBuffer: ByteBuffer = ByteBuffer.allocateDirect(4 * UTK_INPUT_SIZE * UTK_INPUT_SIZE * 3)
        .order(ByteOrder.nativeOrder())
    private val genderPixels = IntArray(UTK_INPUT_SIZE * UTK_INPUT_SIZE)
    private val nsfwBuffer: ByteBuffer = ByteBuffer.allocateDirect(4 * NSFW_INPUT_SIZE * NSFW_INPUT_SIZE * 3)
        .order(ByteOrder.nativeOrder())
    private val nsfwPixels = IntArray(NSFW_INPUT_SIZE * NSFW_INPUT_SIZE)

    private val modelLock = Any()

    init {
        initBundledModels()
    }

    private fun initBundledModels() {
        synchronized(modelLock) {
            if (bundledGenderInterpreter == null) {
                bundledGenderInterpreter = loadAssetInterpreter(GENDER_ASSET_NAME)
            }
            if (nsfwInterpreter == null) {
                nsfwInterpreter = loadAssetInterpreter(NSFW_ASSET_NAME)
            }
        }
    }

    private fun loadAssetInterpreter(assetName: String): Interpreter? {
        return try {
            val afd = context.assets.openFd(assetName)
            val buffer: MappedByteBuffer = FileInputStream(afd.fileDescriptor).use { fis ->
                fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
            }
            afd.close()
            Interpreter(buffer, Interpreter.Options().apply { numThreads = 2 })
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to load bundled asset model: $assetName", t)
            null
        }
    }

    fun isBundledGenderLoaded(): Boolean = synchronized(modelLock) { bundledGenderInterpreter != null }
    fun isNsfwModelLoaded(): Boolean = synchronized(modelLock) { nsfwInterpreter != null }
    fun isCustomModelLoaded(): Boolean = synchronized(modelLock) { customInterpreter != null }

    fun loadCustomModel(path: String?): ModelLoadResult {
        synchronized(modelLock) {
            if (path.isNullOrBlank()) {
                releaseCustomInterpreter()
                return ModelLoadResult.Cleared
            }
            val file = File(path)
            if (!file.exists() || file.length() < 1024L) {
                releaseCustomInterpreter()
                return ModelLoadResult.Error("Model file missing or invalid")
            }
            return try {
                releaseCustomInterpreter()
                val mapped: MappedByteBuffer = FileInputStream(file).use { fis ->
                    fis.channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
                }
                val interpreter = Interpreter(mapped, Interpreter.Options().apply { numThreads = 2 })
                val inputShape = interpreter.getInputTensor(0).shape()
                val outputShape = interpreter.getOutputTensor(0).shape()

                customInputSize = if (inputShape.size >= 4) inputShape[1].coerceIn(32, 320) else 128
                customChannels = if (inputShape.size >= 4) inputShape[3].coerceIn(1, 3) else 3
                customOutputClasses = if (outputShape.size >= 2) outputShape[1].coerceAtLeast(1) else 2
                customInterpreter = interpreter
                loadedCustomModelPath = path
                ModelLoadResult.Success(customInputSize, customOutputClasses, file.name)
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to load custom LiteRT model", t)
                releaseCustomInterpreter()
                ModelLoadResult.Error(t.message ?: "Unsupported .tflite tensor layout")
            }
        }
    }

    suspend fun importModelFromUri(uri: Uri, displayName: String): Pair<String, ModelLoadResult> =
        withContext(Dispatchers.IO) {
            val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .let { if (it.endsWith(".tflite", ignoreCase = true)) it else "$it.tflite" }
            val targetFile = File(modelsDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                targetFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext targetFile.absolutePath to ModelLoadResult.Error("Cannot read selected file")

            val result = loadCustomModel(targetFile.absolutePath)
            if (result is ModelLoadResult.Error) targetFile.delete()
            targetFile.absolutePath to result
        }

    suspend fun analyzeBitmap(
        bitmap: Bitmap,
        settings: ShieldSettings,
        normalizedCoords: Boolean = false,
        runNsfw: Boolean = true,
        previousNsfwScore: Float = 0f
    ): FrameAnalysisResult = withContext(Dispatchers.Default) {
        val startNs = System.nanoTime()
        initBundledModels()

        if (settings.customModelPath != loadedCustomModelPath) {
            loadCustomModel(settings.customModelPath)
        }

        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val imgW = bitmap.width.coerceAtLeast(1)
        val imgH = bitmap.height.coerceAtLeast(1)

        // 1. Real-time Face Detection
        val faces = try {
            faceDetector.process(inputImage).awaitTask()
        } catch (t: Throwable) {
            Log.e(TAG, "ML Kit face detection failed", t)
            emptyList()
        }

        // 2. Full-Body Pose Detection (fast STREAM_MODE, only when full-body blur is enabled and a face is present)
        val detectedPose: Pose? = if (settings.fullBodyBlurEnabled && faces.isNotEmpty()) {
            try {
                poseDetector.process(inputImage).awaitTask()
            } catch (t: Throwable) {
                Log.w(TAG, "ML Kit pose detection skipped", t)
                null
            }
        } else null

        val poseBodyRect = detectedPose?.let { computePoseBodyRect(it, imgW, imgH) }

        // 3. Real-time Nudity / NSFW Neural Detection (throttled when requested for ultra-low latency)
        val nsfwScore = when {
            !settings.nsfwBlurEnabled -> 0f
            runNsfw -> runOpenNsfwModel(bitmap) ?: 0f
            else -> previousNsfwScore
        }
        val nsfwTriggered = settings.nsfwBlurEnabled && nsfwScore >= settings.nsfwThreshold

        val useCustom = settings.detectionMode == DetectionMode.CUSTOM_MODEL && isCustomModelLoaded()

        val targets = faces.mapIndexed { idx, face ->
            val rawBox = RectF(
                face.boundingBox.left.toFloat().coerceIn(0f, imgW.toFloat()),
                face.boundingBox.top.toFloat().coerceIn(0f, imgH.toFloat()),
                face.boundingBox.right.toFloat().coerceIn(0f, imgW.toFloat()),
                face.boundingBox.bottom.toFloat().coerceIn(0f, imgH.toFloat())
            )

            val (femaleProb, tag) = when {
                settings.targetGender == BlurTargetGender.ALL || settings.detectionMode == DetectionMode.ALL_FACES -> {
                    1.0f to "Strict Face/Body"
                }
                useCustom -> {
                    val score = runCustomGenderModel(bitmap, rawBox, settings.customModelFemaleIndex)
                    if (score != null) score to "Custom LiteRT"
                    else {
                        val bundled = runBundledUtkFaceGenderModel(bitmap, rawBox)
                        (bundled ?: 0.5f) to if (bundled != null) "UTKFace CNN" else "Fallback"
                    }
                }
                else -> {
                    val bundled = runBundledUtkFaceGenderModel(bitmap, rawBox)
                    if (bundled != null) bundled to "UTKFace CNN"
                    else 0.5f to "Fallback"
                }
            }

            val maleProb = (1f - femaleProb).coerceIn(0f, 1f)
            val matchConfidence = when (settings.targetGender) {
                BlurTargetGender.FEMALE -> femaleProb
                BlurTargetGender.MALE -> maleProb
                BlurTargetGender.ALL -> 1.0f
            }
            val matchedLabel = when (settings.targetGender) {
                BlurTargetGender.FEMALE -> "FEMALE"
                BlurTargetGender.MALE -> "MALE"
                BlurTargetGender.ALL -> "PERSON"
            }

            val shouldBlur = when (settings.targetGender) {
                BlurTargetGender.ALL -> true
                BlurTargetGender.FEMALE -> femaleProb >= settings.confidenceThreshold
                BlurTargetGender.MALE -> maleProb >= settings.confidenceThreshold
            } || settings.detectionMode == DetectionMode.ALL_FACES

            val matchesPose = settings.fullBodyBlurEnabled &&
                detectedPose != null &&
                poseBodyRect != null &&
                doesPoseMatchFace(detectedPose, rawBox)

            val expandedBox = when {
                matchesPose && poseBodyRect != null -> {
                    unionRects(poseBodyRect, computeHeadAndHairRect(rawBox, imgW, imgH))
                }
                settings.fullBodyBlurEnabled -> {
                    computeFullBodyFallbackRect(rawBox, imgW, imgH, settings.coverageExpansion)
                }
                else -> {
                    computeFaceAndHairRect(rawBox, imgW, imgH, settings.coverageExpansion)
                }
            }

            val finalRaw = if (normalizedCoords) normalizeRect(rawBox, imgW, imgH) else rawBox
            val finalShield = if (normalizedCoords) normalizeRect(expandedBox, imgW, imgH) else expandedBox

            DetectedTarget(
                trackingId = face.trackingId ?: (idx + 1),
                rawFaceBounds = finalRaw,
                shieldBounds = finalShield,
                femaleConfidence = femaleProb.coerceIn(0f, 1f),
                matchConfidence = matchConfidence.coerceIn(0f, 1f),
                matchedGenderLabel = matchedLabel,
                shouldBlur = shouldBlur,
                isFullBodyMask = settings.fullBodyBlurEnabled,
                classifierTag = tag,
                smilingProb = face.smilingProbability,
                normalized = normalizedCoords
            )
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        val engineLabel = buildString {
            when {
                settings.detectionMode == DetectionMode.ALL_FACES -> append("ML Kit Strict")
                useCustom -> append("LiteRT Custom")
                isBundledGenderLoaded() -> append("UTKFace CNN")
                else -> append("ML Kit Offline")
            }
            if (settings.fullBodyBlurEnabled) append(" + Pose Body")
            if (settings.nsfwBlurEnabled && isNsfwModelLoaded()) append(" + OpenNSFW")
        }

        FrameAnalysisResult(
            targets = targets,
            totalFaces = targets.size,
            blurredCount = targets.count { it.shouldBlur },
            nsfwScore = nsfwScore,
            nsfwTriggered = nsfwTriggered,
            bodyPoseDetected = poseBodyRect != null,
            genderModelLoaded = isBundledGenderLoaded() || isCustomModelLoaded(),
            nsfwModelLoaded = isNsfwModelLoaded(),
            inferenceLatencyMs = elapsedMs,
            engineLabel = engineLabel,
            imageWidth = imgW,
            imageHeight = imgH
        )
    }

    /**
     * Runs bundled UTKFace Gender CNN (model_gender_nonq.tflite):
     * Input: [1, 128, 128, 3] RGB normalized [0..1]
     * Output: [1, 2] where index 0 = Male, index 1 = Female
     */
    private fun runBundledUtkFaceGenderModel(bitmap: Bitmap, rawBox: RectF): Float? =
        synchronized(modelLock) {
            val interpreter = bundledGenderInterpreter ?: return null
            return try {
                val crop = cropFaceBitmap(bitmap, rawBox, marginRatio = 0.22f) ?: return null
                val scaled = Bitmap.createScaledBitmap(crop, UTK_INPUT_SIZE, UTK_INPUT_SIZE, true)
                if (crop !== bitmap) crop.recycle()

                genderBuffer.rewind()
                scaled.getPixels(genderPixels, 0, UTK_INPUT_SIZE, 0, 0, UTK_INPUT_SIZE, UTK_INPUT_SIZE)
                scaled.recycle()

                for (px in genderPixels) {
                    genderBuffer.putFloat(((px shr 16) and 0xFF) / 255.0f)
                    genderBuffer.putFloat(((px shr 8) and 0xFF) / 255.0f)
                    genderBuffer.putFloat((px and 0xFF) / 255.0f)
                }
                genderBuffer.rewind()

                val output = Array(1) { FloatArray(2) }
                interpreter.run(genderBuffer, output)
                extractClassProbability(output[0], targetIndex = 1)
            } catch (t: Throwable) {
                Log.e(TAG, "Bundled gender model inference error", t)
                null
            }
        }

    /**
     * Runs bundled Yahoo Open NSFW model (nsfw_open.tflite):
     * Scales to 256x256, center-crops 224x224, converts RGB -> BGR with VGG mean subtraction:
     * B - 103.939f, G - 116.779f, R - 123.68f
     * Output: [1, 2] where index 0 = SFW, index 1 = NSFW (nudity/explicit)
     */
    private fun runOpenNsfwModel(bitmap: Bitmap): Float? = synchronized(modelLock) {
        val interpreter = nsfwInterpreter ?: return null
        return try {
            val scaled256 = Bitmap.createScaledBitmap(bitmap, 256, 256, true)
            nsfwBuffer.rewind()
            val offset = (256 - NSFW_INPUT_SIZE) / 2
            scaled256.getPixels(nsfwPixels, 0, NSFW_INPUT_SIZE, offset, offset, NSFW_INPUT_SIZE, NSFW_INPUT_SIZE)
            if (scaled256 !== bitmap) scaled256.recycle()

            for (px in nsfwPixels) {
                nsfwBuffer.putFloat(Color.blue(px) - VGG_MEAN_B)
                nsfwBuffer.putFloat(Color.green(px) - VGG_MEAN_G)
                nsfwBuffer.putFloat(Color.red(px) - VGG_MEAN_R)
            }
            nsfwBuffer.rewind()

            val output = Array(1) { FloatArray(2) }
            interpreter.run(nsfwBuffer, output)
            extractClassProbability(output[0], targetIndex = 1)
        } catch (t: Throwable) {
            Log.e(TAG, "Open NSFW inference error", t)
            null
        }
    }

    private fun extractClassProbability(scores: FloatArray, targetIndex: Int): Float {
        if (scores.isEmpty()) return 0.5f
        val idx = targetIndex.coerceIn(0, scores.lastIndex)
        if (scores.size == 1) return scores[0].coerceIn(0f, 1f)
        val hasNegative = scores.any { it < 0f }
        val sum = scores.sum()
        return if (hasNegative || sum > 1.05f || sum < 0.95f) {
            val maxVal = scores.maxOrNull() ?: 0f
            var expSum = 0.0
            for (v in scores) expSum += kotlin.math.exp((v - maxVal).toDouble())
            (kotlin.math.exp((scores[idx] - maxVal).toDouble()) / expSum.coerceAtLeast(1e-9)).toFloat().coerceIn(0f, 1f)
        } else {
            (scores[idx] / sum.coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
        }
    }

    private fun runCustomGenderModel(bitmap: Bitmap, rawBox: RectF, femaleIndex: Int): Float? =
        synchronized(modelLock) {
            val interpreter = customInterpreter ?: return null
            return try {
                val crop = cropFaceBitmap(bitmap, rawBox, marginRatio = 0.22f) ?: return null
                val scaled = Bitmap.createScaledBitmap(crop, customInputSize, customInputSize, true)
                if (crop !== bitmap) crop.recycle()

                val buffer = ByteBuffer.allocateDirect(4 * customInputSize * customInputSize * customChannels)
                    .order(ByteOrder.nativeOrder())
                val pixels = IntArray(customInputSize * customInputSize)
                scaled.getPixels(pixels, 0, customInputSize, 0, 0, customInputSize, customInputSize)
                scaled.recycle()

                for (px in pixels) {
                    val r = ((px shr 16) and 0xFF) / 255.0f
                    val g = ((px shr 8) and 0xFF) / 255.0f
                    val b = (px and 0xFF) / 255.0f
                    if (customChannels == 1) {
                        buffer.putFloat(0.299f * r + 0.587f * g + 0.114f * b)
                    } else {
                        buffer.putFloat(r)
                        buffer.putFloat(g)
                        buffer.putFloat(b)
                    }
                }
                buffer.rewind()

                val output = Array(1) { FloatArray(customOutputClasses) }
                interpreter.run(buffer, output)
                val scores = output[0]
                if (customOutputClasses == 1) scores[0].coerceIn(0f, 1f)
                else {
                    val idx = femaleIndex.coerceIn(0, scores.lastIndex)
                    val sum = scores.sum().takeIf { it > 0.0001f } ?: 1f
                    (scores[idx] / sum).coerceIn(0f, 1f)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Custom LiteRT inference error", t)
                null
            }
        }

    private fun doesPoseMatchFace(pose: Pose, faceBox: RectF): Boolean {
        val nose = pose.getPoseLandmark(PoseLandmark.NOSE) ?: return false
        if (nose.inFrameLikelihood < 0.35f) return false
        val dist = hypot(
            (nose.position.x - faceBox.centerX()).toDouble(),
            (nose.position.y - faceBox.centerY()).toDouble()
        )
        return dist <= max(faceBox.width(), faceBox.height()) * 0.85f
    }

    private fun computePoseBodyRect(pose: Pose, imgW: Int, imgH: Int): RectF? {
        val bodyLandmarkTypes = intArrayOf(
            PoseLandmark.NOSE,
            PoseLandmark.LEFT_EAR, PoseLandmark.RIGHT_EAR,
            PoseLandmark.LEFT_SHOULDER, PoseLandmark.RIGHT_SHOULDER,
            PoseLandmark.LEFT_ELBOW, PoseLandmark.RIGHT_ELBOW,
            PoseLandmark.LEFT_WRIST, PoseLandmark.RIGHT_WRIST,
            PoseLandmark.LEFT_HIP, PoseLandmark.RIGHT_HIP,
            PoseLandmark.LEFT_KNEE, PoseLandmark.RIGHT_KNEE,
            PoseLandmark.LEFT_ANKLE, PoseLandmark.RIGHT_ANKLE
        )

        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = Float.MIN_VALUE
        var maxY = Float.MIN_VALUE
        var count = 0

        for (type in bodyLandmarkTypes) {
            val lm = pose.getPoseLandmark(type) ?: continue
            if (lm.inFrameLikelihood >= 0.38f) {
                minX = min(minX, lm.position.x)
                minY = min(minY, lm.position.y)
                maxX = max(maxX, lm.position.x)
                maxY = max(maxY, lm.position.y)
                count++
            }
        }
        if (count < 4 || maxX <= minX || maxY <= minY) return null

        val bw = maxX - minX
        val bh = maxY - minY
        // Generous silhouette padding around shoulders, arms, waist, hips
        val padX = bw * 0.28f
        val padTop = bh * 0.14f
        val padBottom = bh * 0.12f
        return RectF(
            (minX - padX).coerceAtLeast(0f),
            (minY - padTop).coerceAtLeast(0f),
            (maxX + padX).coerceAtMost(imgW.toFloat()),
            (maxY + padBottom).coerceAtMost(imgH.toFloat())
        )
    }

    private fun computeFullBodyFallbackRect(
        raw: RectF,
        imgW: Int,
        imgH: Int,
        expansion: Float
    ): RectF {
        val w = raw.width()
        val h = raw.height()
        val e = expansion.coerceIn(0.25f, 1.0f)
        // Covers head + hair + shoulders + chest/torso + upper waist proportionally
        val padSide = w * (0.72f + e * 0.65f)
        val padTop = h * 0.42f
        val padBottom = h * (1.85f + e * 2.15f)
        return RectF(
            (raw.left - padSide).coerceAtLeast(0f),
            (raw.top - padTop).coerceAtLeast(0f),
            (raw.right + padSide).coerceAtMost(imgW.toFloat()),
            (raw.bottom + padBottom).coerceAtMost(imgH.toFloat())
        )
    }

    private fun computeFaceAndHairRect(raw: RectF, imgW: Int, imgH: Int, expansion: Float): RectF {
        val w = raw.width()
        val h = raw.height()
        val e = expansion.coerceIn(0.08f, 1.0f)
        val padSide = w * (0.16f + e * 0.40f)
        val padTop = h * (0.28f + e * 0.22f)
        val padBottom = h * (0.16f + e * 0.45f)
        return RectF(
            (raw.left - padSide).coerceAtLeast(0f),
            (raw.top - padTop).coerceAtLeast(0f),
            (raw.right + padSide).coerceAtMost(imgW.toFloat()),
            (raw.bottom + padBottom).coerceAtMost(imgH.toFloat())
        )
    }

    private fun computeHeadAndHairRect(raw: RectF, imgW: Int, imgH: Int): RectF {
        val w = raw.width()
        val h = raw.height()
        return RectF(
            (raw.left - w * 0.35f).coerceAtLeast(0f),
            (raw.top - h * 0.45f).coerceAtLeast(0f),
            (raw.right + w * 0.35f).coerceAtMost(imgW.toFloat()),
            (raw.bottom + h * 0.25f).coerceAtMost(imgH.toFloat())
        )
    }

    private fun unionRects(a: RectF, b: RectF): RectF = RectF(
        min(a.left, b.left),
        min(a.top, b.top),
        max(a.right, b.right),
        max(a.bottom, b.bottom)
    )

    private fun normalizeRect(rect: RectF, w: Int, h: Int): RectF = RectF(
        (rect.left / w).coerceIn(0f, 1f),
        (rect.top / h).coerceIn(0f, 1f),
        (rect.right / w).coerceIn(0f, 1f),
        (rect.bottom / h).coerceIn(0f, 1f)
    )

    private fun cropFaceBitmap(src: Bitmap, box: RectF, marginRatio: Float): Bitmap? {
        val mx = box.width() * marginRatio
        val my = box.height() * marginRatio
        val left = (box.left - mx).toInt().coerceIn(0, src.width - 1)
        val top = (box.top - my).toInt().coerceIn(0, src.height - 1)
        val right = (box.right + mx).toInt().coerceIn(left + 1, src.width)
        val bottom = (box.bottom + my).toInt().coerceIn(top + 1, src.height)
        return try {
            Bitmap.createBitmap(src, left, top, right - left, bottom - top)
        } catch (_: Throwable) {
            null
        }
    }

    private fun releaseCustomInterpreter() {
        try {
            customInterpreter?.close()
        } catch (_: Throwable) {
        }
        customInterpreter = null
        loadedCustomModelPath = null
    }

    fun close() {
        synchronized(modelLock) {
            releaseCustomInterpreter()
            try { bundledGenderInterpreter?.close() } catch (_: Throwable) {}
            try { nsfwInterpreter?.close() } catch (_: Throwable) {}
            bundledGenderInterpreter = null
            nsfwInterpreter = null
        }
        try { faceDetector.close() } catch (_: Throwable) {}
        try { poseDetector.close() } catch (_: Throwable) {}
    }

    sealed class ModelLoadResult {
        data class Success(val inputSize: Int, val outputClasses: Int, val modelName: String) : ModelLoadResult()
        data class Error(val message: String) : ModelLoadResult()
        data object Cleared : ModelLoadResult()
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { error ->
            if (cont.isActive) cont.resumeWithException(error)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    companion object {
        private const val TAG = "OnDeviceAiEngine"
        private const val GENDER_ASSET_NAME = "gender_utkface.tflite"
        private const val NSFW_ASSET_NAME = "nsfw_open.tflite"
        private const val UTK_INPUT_SIZE = 128
        private const val NSFW_INPUT_SIZE = 224
        private const val VGG_MEAN_B = 103.939f
        private const val VGG_MEAN_G = 116.779f
        private const val VGG_MEAN_R = 123.68f
    }
}
