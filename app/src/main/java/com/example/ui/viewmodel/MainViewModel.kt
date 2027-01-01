package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.VeilShieldApp
import com.example.ai.BitmapBlurProcessor
import com.example.ai.OnDeviceAiEngine
import com.example.data.AppProfileEntity
import com.example.data.ShieldEventEntity
import com.example.model.AppLanguage
import com.example.model.BlurStyle
import com.example.model.BlurTargetGender
import com.example.model.DetectionMode
import com.example.model.EventSource
import com.example.model.FrameAnalysisResult
import com.example.model.LiveTelemetry
import com.example.model.MaskTintColor
import com.example.model.ShieldSettings
import com.example.service.ShieldRuntimeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SampleAsset(val id: String, val drawableRes: Int) {
    WOMAN_PORTRAIT("woman", R.drawable.img_sample_woman),
    PAIR_OUTDOOR("group", R.drawable.img_sample_group)
}

data class TestLabState(
    val selectedSample: SampleAsset? = SampleAsset.PAIR_OUTDOOR,
    val sourceUri: Uri? = null,
    val sourceBitmap: Bitmap? = null,
    val renderedBitmap: Bitmap? = null,
    val analysis: FrameAnalysisResult? = null,
    val shieldEnabled: Boolean = true,
    val showTrackingBoxes: Boolean = true,
    val isAnalyzing: Boolean = false,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as VeilShieldApp).repository
    private val aiEngine = OnDeviceAiEngine(application.applicationContext)

    val settings: StateFlow<ShieldSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ShieldSettings()
    )

    val liveTelemetry: StateFlow<LiveTelemetry> = ShieldRuntimeState.telemetry

    val recentEvents: StateFlow<List<ShieldEventEntity>> = repository.recentEvents.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val totalBlurredCount: StateFlow<Int> = repository.totalBlurredCount.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0
    )

    val averageLatencyMs: StateFlow<Double> = repository.averageLatencyMs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0.0
    )

    val fastestLatencyMs: StateFlow<Long> = repository.fastestLatencyMs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0L
    )

    val appProfiles: StateFlow<List<AppProfileEntity>> = repository.appProfiles.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _labState = MutableStateFlow(TestLabState())
    val labState: StateFlow<TestLabState> = _labState.asStateFlow()

    private val _modelImportMessage = MutableStateFlow<String?>(null)
    val modelImportMessage: StateFlow<String?> = _modelImportMessage.asStateFlow()

    init {
        selectSample(SampleAsset.PAIR_OUTDOOR, logToDb = false)
    }

    fun selectSample(sample: SampleAsset, logToDb: Boolean = true) {
        viewModelScope.launch {
            _labState.update { it.copy(selectedSample = sample, sourceUri = null, isAnalyzing = true, errorMessage = null) }
            val bitmap = withContext(Dispatchers.IO) {
                val opts = BitmapFactory.Options().apply { inScaled = false }
                val raw = BitmapFactory.decodeResource(getApplication<Application>().resources, sample.drawableRes, opts)
                downscaleIfNeeded(raw, maxDim = 960)
            }
            if (bitmap != null) {
                runLabAnalysis(bitmap, label = "Lab: ${sample.name}", logToDb = logToDb)
            } else {
                _labState.update { it.copy(isAnalyzing = false, errorMessage = "Unable to decode sample image") }
            }
        }
    }

    fun loadPickedPhoto(uri: Uri) {
        viewModelScope.launch {
            _labState.update { it.copy(selectedSample = null, sourceUri = uri, isAnalyzing = true, errorMessage = null) }
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val src = ImageDecoder.createSource(getApplication<Application>().contentResolver, uri)
                        ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            decoder.isMutableRequired = true
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        MediaStore.Images.Media.getBitmap(getApplication<Application>().contentResolver, uri)
                    }
                    downscaleIfNeeded(decoded, maxDim = 1024)
                } catch (_: Throwable) {
                    null
                }
            }
            if (bitmap != null) {
                runLabAnalysis(bitmap, label = "Photo Picker Scan", logToDb = true)
            } else {
                _labState.update { it.copy(isAnalyzing = false, errorMessage = "Could not load selected photo") }
            }
        }
    }

    fun reRunCurrentLabScan() {
        val currentBitmap = _labState.value.sourceBitmap ?: return
        viewModelScope.launch {
            runLabAnalysis(currentBitmap, label = "Lab Re-scan", logToDb = true)
        }
    }

    private suspend fun runLabAnalysis(bitmap: Bitmap, label: String, logToDb: Boolean) {
        val activeSettings = repository.settings.first()
        _labState.update { it.copy(isAnalyzing = true, sourceBitmap = bitmap, errorMessage = null) }
        val result = aiEngine.analyzeBitmap(bitmap, activeSettings, normalizedCoords = false)
        val stateSnap = _labState.value
        val rendered = withContext(Dispatchers.Default) {
            BitmapBlurProcessor.renderProtectedBitmap(
                source = bitmap,
                targets = result.targets,
                blurStyle = activeSettings.blurStyle,
                maskTint = activeSettings.maskTint,
                intensity = activeSettings.blurIntensity,
                shieldEnabled = stateSnap.shieldEnabled,
                showTrackingBoxes = stateSnap.showTrackingBoxes,
                showIndicatorDot = activeSettings.showIndicatorDot,
                nsfwTriggered = result.nsfwTriggered,
                nsfwScore = result.nsfwScore
            )
        }
        _labState.update {
            it.copy(
                sourceBitmap = bitmap,
                renderedBitmap = rendered,
                analysis = result,
                isAnalyzing = false
            )
        }
        if (logToDb && (result.totalFaces > 0 || result.nsfwTriggered)) {
            val source = when {
                result.nsfwTriggered -> EventSource.NSFW_SHIELD
                activeSettings.detectionMode == DetectionMode.CUSTOM_MODEL &&
                    activeSettings.customModelPath != null -> EventSource.CUSTOM_MODEL
                else -> EventSource.TEST_LAB
            }
            repository.logEvent(
                source = source,
                sourceLabel = if (result.nsfwTriggered) "Lab NSFW Trigger (${(result.nsfwScore * 100).toInt()}%)" else label,
                facesDetected = result.totalFaces,
                facesBlurred = if (result.nsfwTriggered) maxOf(result.blurredCount, 1) else result.blurredCount,
                latencyMs = result.inferenceLatencyMs,
                blurStyle = activeSettings.blurStyle,
                engineLabel = result.engineLabel
            )
        }
    }

    fun toggleLabShield(enabled: Boolean) {
        _labState.update { it.copy(shieldEnabled = enabled) }
        rerenderLabPreview()
    }

    fun toggleLabBoxes(show: Boolean) {
        _labState.update { it.copy(showTrackingBoxes = show) }
        rerenderLabPreview()
    }

    private fun rerenderLabPreview() {
        val snap = _labState.value
        val bitmap = snap.sourceBitmap ?: return
        val analysis = snap.analysis ?: return
        val activeSettings = settings.value
        viewModelScope.launch {
            val rendered = withContext(Dispatchers.Default) {
                BitmapBlurProcessor.renderProtectedBitmap(
                    source = bitmap,
                    targets = analysis.targets,
                    blurStyle = activeSettings.blurStyle,
                    maskTint = activeSettings.maskTint,
                    intensity = activeSettings.blurIntensity,
                    shieldEnabled = snap.shieldEnabled,
                    showTrackingBoxes = snap.showTrackingBoxes,
                    showIndicatorDot = activeSettings.showIndicatorDot,
                    nsfwTriggered = analysis.nsfwTriggered,
                    nsfwScore = analysis.nsfwScore
                )
            }
            _labState.update { it.copy(renderedBitmap = rendered) }
        }
    }

    fun setDetectionMode(mode: DetectionMode) {
        viewModelScope.launch {
            repository.setDetectionMode(mode)
            _labState.value.sourceBitmap?.let { runLabAnalysis(it, label = "Mode Switch", logToDb = false) }
        }
    }

    fun setTargetGender(gender: BlurTargetGender) {
        viewModelScope.launch {
            repository.setTargetGender(gender)
            _labState.value.sourceBitmap?.let { runLabAnalysis(it, label = "Target: ${gender.name}", logToDb = false) }
        }
    }

    fun setMaskTint(tint: MaskTintColor) {
        viewModelScope.launch {
            repository.setMaskTint(tint)
            rerenderLabPreviewWith(tint = tint)
        }
    }

    fun setBlurStyle(style: BlurStyle) {
        viewModelScope.launch {
            repository.setBlurStyle(style)
            rerenderLabPreviewWith(style = style)
        }
    }

    fun setBlurIntensity(value: Float) {
        viewModelScope.launch {
            repository.setBlurIntensity(value)
            rerenderLabPreviewWith(intensity = value)
        }
    }

    fun setCoverageExpansion(value: Float) {
        viewModelScope.launch {
            repository.setCoverageExpansion(value)
            _labState.value.sourceBitmap?.let { runLabAnalysis(it, label = "Coverage Update", logToDb = false) }
        }
    }

    fun setFullBodyBlur(enabled: Boolean) {
        viewModelScope.launch {
            repository.setFullBodyBlur(enabled)
            _labState.value.sourceBitmap?.let { runLabAnalysis(it, label = "Full Body Update", logToDb = false) }
        }
    }

    fun setNsfwBlur(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNsfwBlur(enabled)
            _labState.value.sourceBitmap?.let { runLabAnalysis(it, label = "NSFW Shield Update", logToDb = false) }
        }
    }

    fun setNsfwThreshold(value: Float) {
        viewModelScope.launch {
            repository.setNsfwThreshold(value)
            _labState.value.sourceBitmap?.let { runLabAnalysis(it, label = "NSFW Sensitivity", logToDb = false) }
        }
    }

    fun setScanIntervalMs(ms: Int) {
        viewModelScope.launch { repository.setScanIntervalMs(ms) }
    }

    fun setConfidenceThreshold(value: Float) {
        viewModelScope.launch {
            repository.setConfidenceThreshold(value)
            _labState.value.sourceBitmap?.let { runLabAnalysis(it, label = "Threshold Update", logToDb = false) }
        }
    }

    fun setShowIndicatorDot(show: Boolean) {
        viewModelScope.launch {
            repository.setShowIndicatorDot(show)
            rerenderLabPreviewWith(showDot = show)
        }
    }

    fun setShowFloatingPill(show: Boolean) {
        viewModelScope.launch { repository.setShowFloatingPill(show) }
    }

    fun setPauseOnLockScreen(enabled: Boolean) {
        viewModelScope.launch { repository.setPauseOnLockScreen(enabled) }
    }

    fun setFemaleVoiceGuard(enabled: Boolean) {
        viewModelScope.launch { repository.setFemaleVoiceGuard(enabled) }
    }

    fun setVoiceSensitivity(value: Float) {
        viewModelScope.launch { repository.setVoiceSensitivity(value) }
    }

    fun setVoiceFullMute(fullMute: Boolean) {
        viewModelScope.launch { repository.setVoiceFullMute(fullMute) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { repository.setLanguage(language) }
    }

    fun setProfileEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { repository.setProfileEnabled(id, enabled) }
    }

    fun setProfileStrict(id: String, strict: Boolean) {
        viewModelScope.launch { repository.setProfileStrict(id, strict) }
    }

    fun clearAllEvents() {
        viewModelScope.launch { repository.clearEvents() }
    }

    fun importCustomModel(uri: Uri) {
        viewModelScope.launch {
            val displayName = resolveDisplayName(uri) ?: "custom_model.tflite"
            val (path, result) = aiEngine.importModelFromUri(uri, displayName)
            when (result) {
                is OnDeviceAiEngine.ModelLoadResult.Success -> {
                    repository.setCustomModel(path, result.modelName, result.inputSize)
                    _modelImportMessage.value = "Loaded ${result.modelName} (${result.inputSize}x${result.inputSize}, ${result.outputClasses} classes)"
                    _labState.value.sourceBitmap?.let { runLabAnalysis(it, label = "LiteRT Test", logToDb = true) }
                }
                is OnDeviceAiEngine.ModelLoadResult.Error -> {
                    _modelImportMessage.value = "Import failed: ${result.message}"
                }
                OnDeviceAiEngine.ModelLoadResult.Cleared -> Unit
            }
        }
    }

    fun removeCustomModel() {
        viewModelScope.launch {
            aiEngine.loadCustomModel(null)
            repository.setCustomModel(null, null)
            repository.setDetectionMode(DetectionMode.FEMALE_FOCUS)
            _modelImportMessage.value = "Custom model removed"
        }
    }

    fun clearImportMessage() {
        _modelImportMessage.value = null
    }

    private fun rerenderLabPreviewWith(
        style: BlurStyle = settings.value.blurStyle,
        tint: MaskTintColor = settings.value.maskTint,
        intensity: Float = settings.value.blurIntensity,
        showDot: Boolean = settings.value.showIndicatorDot
    ) {
        val snap = _labState.value
        val bitmap = snap.sourceBitmap ?: return
        val analysis = snap.analysis ?: return
        viewModelScope.launch {
            val rendered = withContext(Dispatchers.Default) {
                BitmapBlurProcessor.renderProtectedBitmap(
                    source = bitmap,
                    targets = analysis.targets,
                    blurStyle = style,
                    maskTint = tint,
                    intensity = intensity,
                    shieldEnabled = snap.shieldEnabled,
                    showTrackingBoxes = snap.showTrackingBoxes,
                    showIndicatorDot = showDot,
                    nsfwTriggered = analysis.nsfwTriggered,
                    nsfwScore = analysis.nsfwScore
                )
            }
            _labState.update { it.copy(renderedBitmap = rendered) }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun downscaleIfNeeded(src: Bitmap?, maxDim: Int): Bitmap? {
        if (src == null) return null
        val largest = maxOf(src.width, src.height)
        if (largest <= maxDim) {
            return if (src.config == Bitmap.Config.ARGB_8888) src
            else src.copy(Bitmap.Config.ARGB_8888, false)
        }
        val ratio = maxDim.toFloat() / largest.toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        if (scaled !== src) src.recycle()
        return scaled
    }

    override fun onCleared() {
        aiEngine.close()
        super.onCleared()
    }
}
