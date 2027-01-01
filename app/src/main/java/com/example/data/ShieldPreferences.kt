package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppLanguage
import com.example.model.BlurStyle
import com.example.model.BlurTargetGender
import com.example.model.DetectionMode
import com.example.model.MaskTintColor
import com.example.model.ShieldSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.shieldDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "veilshield_preferences"
)

class ShieldPreferences(private val context: Context) {

    private object Keys {
        val DETECTION_MODE = stringPreferencesKey("detection_mode")
        val TARGET_GENDER = stringPreferencesKey("target_gender")
        val MASK_TINT = stringPreferencesKey("mask_tint")
        val BLUR_STYLE = stringPreferencesKey("blur_style")
        val BLUR_INTENSITY = floatPreferencesKey("blur_intensity")
        val COVERAGE_EXPANSION = floatPreferencesKey("coverage_expansion")
        val FULL_BODY_BLUR = booleanPreferencesKey("full_body_blur")
        val NSFW_BLUR = booleanPreferencesKey("nsfw_blur")
        val NSFW_THRESHOLD = floatPreferencesKey("nsfw_threshold")
        val FEMALE_VOICE_GUARD = booleanPreferencesKey("female_voice_guard")
        val VOICE_SENSITIVITY = floatPreferencesKey("voice_sensitivity")
        val VOICE_FULL_MUTE = booleanPreferencesKey("voice_full_mute")
        val SCAN_INTERVAL_MS = intPreferencesKey("scan_interval_ms")
        val CONFIDENCE_THRESHOLD = floatPreferencesKey("confidence_threshold")
        val SHOW_INDICATOR_DOT = booleanPreferencesKey("show_indicator_dot")
        val SHOW_FLOATING_PILL = booleanPreferencesKey("show_floating_pill")
        val PAUSE_ON_LOCK = booleanPreferencesKey("pause_on_lock")
        val LANGUAGE = stringPreferencesKey("language")
        val CUSTOM_MODEL_PATH = stringPreferencesKey("custom_model_path")
        val CUSTOM_MODEL_NAME = stringPreferencesKey("custom_model_name")
        val CUSTOM_MODEL_INPUT_SIZE = intPreferencesKey("custom_model_input_size")
        val CUSTOM_MODEL_FEMALE_INDEX = intPreferencesKey("custom_model_female_index")
    }

    val settings: Flow<ShieldSettings> = context.shieldDataStore.data.map { prefs ->
        ShieldSettings(
            detectionMode = DetectionMode.fromKey(prefs[Keys.DETECTION_MODE] ?: DetectionMode.FEMALE_FOCUS.key),
            targetGender = BlurTargetGender.fromKey(prefs[Keys.TARGET_GENDER] ?: BlurTargetGender.FEMALE.key),
            maskTint = MaskTintColor.fromKey(prefs[Keys.MASK_TINT] ?: MaskTintColor.FROST_MIST.key),
            blurStyle = BlurStyle.fromKey(prefs[Keys.BLUR_STYLE] ?: BlurStyle.FROSTED.key),
            blurIntensity = prefs[Keys.BLUR_INTENSITY] ?: 0.85f,
            coverageExpansion = prefs[Keys.COVERAGE_EXPANSION] ?: 0.65f,
            fullBodyBlurEnabled = prefs[Keys.FULL_BODY_BLUR] ?: true,
            nsfwBlurEnabled = prefs[Keys.NSFW_BLUR] ?: true,
            nsfwThreshold = (prefs[Keys.NSFW_THRESHOLD] ?: 0.58f).coerceIn(0.35f, 0.90f),
            femaleVoiceGuardEnabled = prefs[Keys.FEMALE_VOICE_GUARD] ?: false,
            voiceSensitivity = (prefs[Keys.VOICE_SENSITIVITY] ?: 0.58f).coerceIn(0.30f, 0.90f),
            voiceFullMute = prefs[Keys.VOICE_FULL_MUTE] ?: true,
            scanIntervalMs = (prefs[Keys.SCAN_INTERVAL_MS] ?: 320).coerceIn(200, 750),
            confidenceThreshold = (prefs[Keys.CONFIDENCE_THRESHOLD] ?: 0.50f).coerceIn(0.30f, 0.90f),
            showIndicatorDot = prefs[Keys.SHOW_INDICATOR_DOT] ?: true,
            showFloatingPill = prefs[Keys.SHOW_FLOATING_PILL] ?: true,
            pauseOnLockScreen = prefs[Keys.PAUSE_ON_LOCK] ?: true,
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE] ?: AppLanguage.ENGLISH.code),
            customModelPath = prefs[Keys.CUSTOM_MODEL_PATH],
            customModelName = prefs[Keys.CUSTOM_MODEL_NAME],
            customModelInputSize = prefs[Keys.CUSTOM_MODEL_INPUT_SIZE] ?: 128,
            customModelFemaleIndex = prefs[Keys.CUSTOM_MODEL_FEMALE_INDEX] ?: 1
        )
    }

    suspend fun updateDetectionMode(mode: DetectionMode) {
        context.shieldDataStore.edit { it[Keys.DETECTION_MODE] = mode.key }
    }

    suspend fun updateTargetGender(gender: BlurTargetGender) {
        context.shieldDataStore.edit {
            it[Keys.TARGET_GENDER] = gender.key
            if (gender == BlurTargetGender.ALL) {
                it[Keys.DETECTION_MODE] = DetectionMode.ALL_FACES.key
            } else if (it[Keys.DETECTION_MODE] == DetectionMode.ALL_FACES.key) {
                it[Keys.DETECTION_MODE] = DetectionMode.FEMALE_FOCUS.key
            }
        }
    }

    suspend fun updateMaskTint(tint: MaskTintColor) {
        context.shieldDataStore.edit { it[Keys.MASK_TINT] = tint.key }
    }

    suspend fun updateBlurStyle(style: BlurStyle) {
        context.shieldDataStore.edit { it[Keys.BLUR_STYLE] = style.key }
    }

    suspend fun updateBlurIntensity(value: Float) {
        context.shieldDataStore.edit { it[Keys.BLUR_INTENSITY] = value.coerceIn(0.25f, 1f) }
    }

    suspend fun updateCoverageExpansion(value: Float) {
        context.shieldDataStore.edit { it[Keys.COVERAGE_EXPANSION] = value.coerceIn(0.1f, 1f) }
    }

    suspend fun updateFullBodyBlur(enabled: Boolean) {
        context.shieldDataStore.edit { it[Keys.FULL_BODY_BLUR] = enabled }
    }

    suspend fun updateNsfwBlur(enabled: Boolean) {
        context.shieldDataStore.edit { it[Keys.NSFW_BLUR] = enabled }
    }

    suspend fun updateNsfwThreshold(value: Float) {
        context.shieldDataStore.edit { it[Keys.NSFW_THRESHOLD] = value.coerceIn(0.35f, 0.90f) }
    }

    suspend fun updateFemaleVoiceGuard(enabled: Boolean) {
        context.shieldDataStore.edit { it[Keys.FEMALE_VOICE_GUARD] = enabled }
    }

    suspend fun updateVoiceSensitivity(value: Float) {
        context.shieldDataStore.edit { it[Keys.VOICE_SENSITIVITY] = value.coerceIn(0.30f, 0.90f) }
    }

    suspend fun updateVoiceFullMute(fullMute: Boolean) {
        context.shieldDataStore.edit { it[Keys.VOICE_FULL_MUTE] = fullMute }
    }

    suspend fun updateScanIntervalMs(ms: Int) {
        context.shieldDataStore.edit { it[Keys.SCAN_INTERVAL_MS] = ms.coerceIn(200, 750) }
    }

    suspend fun updateConfidenceThreshold(value: Float) {
        context.shieldDataStore.edit { it[Keys.CONFIDENCE_THRESHOLD] = value.coerceIn(0.30f, 0.90f) }
    }

    suspend fun updateShowIndicatorDot(show: Boolean) {
        context.shieldDataStore.edit { it[Keys.SHOW_INDICATOR_DOT] = show }
    }

    suspend fun updateShowFloatingPill(show: Boolean) {
        context.shieldDataStore.edit { it[Keys.SHOW_FLOATING_PILL] = show }
    }

    suspend fun updatePauseOnLockScreen(enabled: Boolean) {
        context.shieldDataStore.edit { it[Keys.PAUSE_ON_LOCK] = enabled }
    }

    suspend fun updateLanguage(language: AppLanguage) {
        context.shieldDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setCustomModel(path: String?, name: String?, inputSize: Int = 128) {
        context.shieldDataStore.edit {
            if (path == null || name == null) {
                it.remove(Keys.CUSTOM_MODEL_PATH)
                it.remove(Keys.CUSTOM_MODEL_NAME)
            } else {
                it[Keys.CUSTOM_MODEL_PATH] = path
                it[Keys.CUSTOM_MODEL_NAME] = name
                it[Keys.CUSTOM_MODEL_INPUT_SIZE] = inputSize
                it[Keys.DETECTION_MODE] = DetectionMode.CUSTOM_MODEL.key
            }
        }
    }

    suspend fun updateCustomModelFemaleIndex(index: Int) {
        context.shieldDataStore.edit { it[Keys.CUSTOM_MODEL_FEMALE_INDEX] = index.coerceIn(0, 1) }
    }
}
