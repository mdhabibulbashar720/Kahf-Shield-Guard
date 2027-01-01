package com.example.data

import com.example.model.AppLanguage
import com.example.model.BlurStyle
import com.example.model.BlurTargetGender
import com.example.model.DetectionMode
import com.example.model.EventSource
import com.example.model.MaskTintColor
import com.example.model.ShieldSettings
import kotlinx.coroutines.flow.Flow

class ShieldRepository(
    private val dao: ShieldDao,
    private val preferences: ShieldPreferences
) {
    val settings: Flow<ShieldSettings> = preferences.settings
    val recentEvents: Flow<List<ShieldEventEntity>> = dao.observeRecentEvents()
    val totalBlurredCount: Flow<Int> = dao.observeTotalBlurred()
    val averageLatencyMs: Flow<Double> = dao.observeAverageLatency()
    val fastestLatencyMs: Flow<Long> = dao.observeFastestLatency()
    val appProfiles: Flow<List<AppProfileEntity>> = dao.observeAppProfiles()

    suspend fun seedDefaultAppProfiles() {
        val defaults = listOf(
            AppProfileEntity("social", "Social Feeds", "Images & Reels", "public", enabled = true, strictAllFaces = false),
            AppProfileEntity("video", "Short Video Apps", "Streaming", "play", enabled = true, strictAllFaces = false),
            AppProfileEntity("browser", "Web Browsers", "Web Media", "language", enabled = true, strictAllFaces = false),
            AppProfileEntity("messaging", "Chat & Messaging", "Media Previews", "chat", enabled = true, strictAllFaces = false),
            AppProfileEntity("gallery", "Photo Galleries", "Local Photos", "photo", enabled = false, strictAllFaces = false)
        )
        dao.insertProfilesIfAbsent(defaults)
    }

    suspend fun logEvent(
        source: EventSource,
        sourceLabel: String,
        facesDetected: Int,
        facesBlurred: Int,
        latencyMs: Long,
        blurStyle: BlurStyle,
        engineLabel: String
    ) {
        dao.insertEvent(
            ShieldEventEntity(
                timestampMs = System.currentTimeMillis(),
                source = source.key,
                sourceLabel = sourceLabel,
                facesDetected = facesDetected,
                facesBlurred = facesBlurred,
                latencyMs = latencyMs,
                blurStyle = blurStyle.key,
                engineLabel = engineLabel
            )
        )
    }

    suspend fun clearEvents() = dao.clearAllEvents()

    suspend fun setProfileEnabled(id: String, enabled: Boolean) = dao.setProfileEnabled(id, enabled)
    suspend fun setProfileStrict(id: String, strict: Boolean) = dao.setProfileStrict(id, strict)

    suspend fun setDetectionMode(mode: DetectionMode) = preferences.updateDetectionMode(mode)
    suspend fun setTargetGender(gender: BlurTargetGender) = preferences.updateTargetGender(gender)
    suspend fun setMaskTint(tint: MaskTintColor) = preferences.updateMaskTint(tint)
    suspend fun setBlurStyle(style: BlurStyle) = preferences.updateBlurStyle(style)
    suspend fun setBlurIntensity(value: Float) = preferences.updateBlurIntensity(value)
    suspend fun setCoverageExpansion(value: Float) = preferences.updateCoverageExpansion(value)
    suspend fun setFullBodyBlur(enabled: Boolean) = preferences.updateFullBodyBlur(enabled)
    suspend fun setNsfwBlur(enabled: Boolean) = preferences.updateNsfwBlur(enabled)
    suspend fun setNsfwThreshold(value: Float) = preferences.updateNsfwThreshold(value)
    suspend fun setFemaleVoiceGuard(enabled: Boolean) = preferences.updateFemaleVoiceGuard(enabled)
    suspend fun setVoiceSensitivity(value: Float) = preferences.updateVoiceSensitivity(value)
    suspend fun setVoiceFullMute(fullMute: Boolean) = preferences.updateVoiceFullMute(fullMute)
    suspend fun setScanIntervalMs(ms: Int) = preferences.updateScanIntervalMs(ms)
    suspend fun setConfidenceThreshold(value: Float) = preferences.updateConfidenceThreshold(value)
    suspend fun setShowIndicatorDot(show: Boolean) = preferences.updateShowIndicatorDot(show)
    suspend fun setShowFloatingPill(show: Boolean) = preferences.updateShowFloatingPill(show)
    suspend fun setPauseOnLockScreen(enabled: Boolean) = preferences.updatePauseOnLockScreen(enabled)
    suspend fun setLanguage(language: AppLanguage) = preferences.updateLanguage(language)
    suspend fun setCustomModel(path: String?, name: String?, inputSize: Int = 128) =
        preferences.setCustomModel(path, name, inputSize)
    suspend fun setCustomModelFemaleIndex(index: Int) =
        preferences.updateCustomModelFemaleIndex(index)
}
