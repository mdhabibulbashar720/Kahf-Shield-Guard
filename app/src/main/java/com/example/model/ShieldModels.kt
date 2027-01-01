package com.example.model

import android.graphics.RectF

enum class BlurTargetGender(val key: String) {
    FEMALE("female"),
    MALE("male"),
    ALL("all");

    companion object {
        fun fromKey(key: String): BlurTargetGender =
            entries.firstOrNull { it.key == key } ?: FEMALE
    }
}

enum class MaskTintColor(val key: String, val argbHex: Long) {
    OBSIDIAN("obsidian", 0xFF0E1620),
    FROST_MIST("frost_mist", 0xFFD2E4EB),
    DEEP_TEAL("deep_teal", 0xFF0B3B38),
    MIDNIGHT_SLATE("slate", 0xFF1E293B),
    WARM_CHARCOAL("charcoal", 0xFF282321),
    SOFT_PLUM("plum", 0xFF2A1C32);

    companion object {
        fun fromKey(key: String): MaskTintColor =
            entries.firstOrNull { it.key == key } ?: FROST_MIST
    }
}

enum class DetectionMode(val key: String) {
    FEMALE_FOCUS("female_focus"),
    ALL_FACES("all_faces"),
    CUSTOM_MODEL("custom_model");

    companion object {
        fun fromKey(key: String): DetectionMode =
            entries.firstOrNull { it.key == key } ?: FEMALE_FOCUS
    }
}

enum class BlurStyle(val key: String) {
    FROSTED("frosted"),
    MOSAIC("mosaic"),
    SOLID("solid"),
    DARK_VEIL("dark_veil");

    companion object {
        fun fromKey(key: String): BlurStyle =
            entries.firstOrNull { it.key == key } ?: FROSTED
    }
}

enum class AppLanguage(val code: String) {
    ENGLISH("en"),
    BANGLA("bn");

    companion object {
        fun fromCode(code: String): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

enum class EventSource(val key: String) {
    SCREEN_GUARD("screen_guard"),
    TEST_LAB("test_lab"),
    CUSTOM_MODEL("custom_model"),
    NSFW_SHIELD("nsfw_shield"),
    VOICE_GUARD("voice_guard");

    companion object {
        fun fromKey(key: String): EventSource =
            entries.firstOrNull { it.key == key } ?: SCREEN_GUARD
    }
}

enum class ShieldStatus {
    STOPPED,
    STARTING,
    ACTIVE,
    PAUSED,
    ERROR
}

data class ShieldSettings(
    val detectionMode: DetectionMode = DetectionMode.FEMALE_FOCUS,
    val targetGender: BlurTargetGender = BlurTargetGender.FEMALE,
    val maskTint: MaskTintColor = MaskTintColor.FROST_MIST,
    val blurStyle: BlurStyle = BlurStyle.FROSTED,
    val blurIntensity: Float = 0.85f,        // 0.25f .. 1.0f
    val coverageExpansion: Float = 0.65f,    // 0.1f (face) .. 1.0f (full head + torso)
    val fullBodyBlurEnabled: Boolean = true, // Blur full body (face + body) via Pose + torso mask
    val nsfwBlurEnabled: Boolean = true,     // Detect & blur nude/explicit photos & videos full frame
    val nsfwThreshold: Float = 0.58f,        // 0.35f .. 0.90f
    val femaleVoiceGuardEnabled: Boolean = false, // Detect & mute female voice via offline audio analysis
    val voiceSensitivity: Float = 0.58f,     // 0.30f .. 0.90f
    val voiceFullMute: Boolean = true,       // true = mute (0%), false = duck (15%)
    val scanIntervalMs: Int = 320,           // 200ms .. 750ms (always < 1000ms)
    val confidenceThreshold: Float = 0.50f,  // 0.30f .. 0.90f
    val showIndicatorDot: Boolean = true,
    val showFloatingPill: Boolean = true,
    val pauseOnLockScreen: Boolean = true,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val customModelPath: String? = null,
    val customModelName: String? = null,
    val customModelInputSize: Int = 128,
    val customModelFemaleIndex: Int = 1
)

data class DetectedTarget(
    val trackingId: Int,
    val rawFaceBounds: RectF,
    val shieldBounds: RectF,
    val femaleConfidence: Float,
    val matchConfidence: Float = femaleConfidence,
    val matchedGenderLabel: String = "FEMALE",
    val shouldBlur: Boolean,
    val isFullBodyMask: Boolean = false,
    val classifierTag: String,
    val smilingProb: Float? = null,
    val normalized: Boolean = false
)

data class FrameAnalysisResult(
    val targets: List<DetectedTarget>,
    val totalFaces: Int,
    val blurredCount: Int,
    val nsfwScore: Float = 0f,
    val nsfwTriggered: Boolean = false,
    val bodyPoseDetected: Boolean = false,
    val genderModelLoaded: Boolean = false,
    val nsfwModelLoaded: Boolean = false,
    val inferenceLatencyMs: Long,
    val engineLabel: String,
    val imageWidth: Int,
    val imageHeight: Int
)

data class LiveTelemetry(
    val status: ShieldStatus = ShieldStatus.STOPPED,
    val lastLatencyMs: Long = 0L,
    val avgLatencyMs: Long = 0L,
    val framesProcessed: Long = 0L,
    val activeBlurredTargets: Int = 0,
    val totalBlurredSession: Int = 0,
    val lastNsfwScore: Float = 0f,
    val nsfwShieldActive: Boolean = false,
    val femaleVoiceMuted: Boolean = false,
    val lastVoiceIsMale: Boolean = false,
    val voiceCaptureBlockedByMute: Boolean = false,
    val lastDetectedPitchHz: Int = 0,
    val lastVoiceConfidence: Float = 0f,
    val voiceGuardRunning: Boolean = false,
    val sessionStartedAtMs: Long = 0L,
    val errorMessage: String? = null,
    val engineModeLabel: String = "UTKFace CNN + Pose + NSFW"
)
