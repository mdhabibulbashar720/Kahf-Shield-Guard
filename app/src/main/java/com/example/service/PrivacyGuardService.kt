package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.VeilShieldApp
import com.example.ai.FemaleVoiceDetector
import com.example.ai.OnDeviceAiEngine
import com.example.model.DetectedTarget
import com.example.model.EventSource
import com.example.model.LiveTelemetry
import com.example.model.ShieldSettings
import com.example.model.ShieldStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Shared in-process state bus for live telemetry from PrivacyGuardService.
 */
object ShieldRuntimeState {
    private val _telemetry = MutableStateFlow(LiveTelemetry())
    val telemetry: StateFlow<LiveTelemetry> = _telemetry.asStateFlow()

    fun update(transform: (LiveTelemetry) -> LiveTelemetry) {
        _telemetry.update(transform)
    }

    fun reset() {
        _telemetry.value = LiveTelemetry()
    }
}

/**
 * Real-time offline screen capture and blur overlay Foreground Service.
 * Uses MediaProjection + VirtualDisplay + ImageReader + ML Kit Face Detection / LiteRT.
 * Compliant with Android 14/15/16+ foregroundServiceType="mediaProjection".
 */
class PrivacyGuardService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var aiEngine: OnDeviceAiEngine
    private lateinit var overlayController: BlurOverlayController

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private val voiceDetector = FemaleVoiceDetector(VOICE_SAMPLE_RATE)
    private var voiceGuardJob: Job? = null
    private val volumeLock = Any()
    @Volatile
    private var savedStreamVolume: Int? = null
    @Volatile
    private var isVoiceMuted = false
    private var lastVoiceLoggedMs = 0L

    private var currentSettings = ShieldSettings()
    private var settingsJob: Job? = null
    private var isPaused = false
    private var isProcessingFrame = false
    private var lastProcessedMs = 0L
    private var lastLoggedMs = 0L
    private var totalLatencyAccum = 0L
    private var lastActiveTargets: List<DetectedTarget> = emptyList()
    private var lastDetectionTimestampMs = 0L
    private var lastScreenSignature: IntArray? = null
    private var lastNsfwScoreCached = 0f
    private var lastNsfwActive = false
    private var lastNsfwCheckMs = 0L
    private var lastNsfwBottomSig: IntArray? = null
    private var frameCounter = 0L
    private var captureWidth = 0
    private var captureHeight = 0
    private var captureDensityDpi = 0
    private var wakeLock: PowerManager.WakeLock? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopGuardAndSelf()
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!currentSettings.pauseOnLockScreen) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (!isPaused) {
                        isPaused = true
                        overlayController.clearTargets()
                        restoreMediaVolume()
                        ShieldRuntimeState.update {
                            it.copy(
                                status = ShieldStatus.PAUSED,
                                activeBlurredTargets = 0,
                                femaleVoiceMuted = false
                            )
                        }
                        refreshNotification()
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    if (isPaused) {
                        isPaused = false
                        ShieldRuntimeState.update { it.copy(status = ShieldStatus.ACTIVE) }
                        refreshNotification()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        aiEngine = OnDeviceAiEngine(applicationContext)
        overlayController = BlurOverlayController(
            context = this,
            onTogglePause = { togglePause() },
            onStopRequested = { stopGuardAndSelf() },
            onForceRescan = { forceRescanNow() }
        )

        val app = application as VeilShieldApp
        settingsJob = serviceScope.launch {
            app.repository.settings.collectLatest { settings ->
                currentSettings = settings
                overlayController.setFloatingPillVisible(settings.showFloatingPill)
                if (settings.customModelPath != null) {
                    aiEngine.loadCustomModel(settings.customModelPath)
                }
                ShieldRuntimeState.update {
                    it.copy(engineModeLabel = buildString {
                        when {
                            settings.targetGender.key == "all" || settings.detectionMode.key == "all_faces" -> append("All")
                            settings.targetGender.key == "male" -> append("Male")
                            else -> append("Female")
                        }
                        if (settings.fullBodyBlurEnabled) append(" + Body")
                        if (settings.nsfwBlurEnabled) append(" + NSFW")
                        if (settings.femaleVoiceGuardEnabled) append(" + Voice")
                    })
                }
                syncVoiceGuardState()
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Reinforce foreground priority when user clears app from Recents.
        super.onTaskRemoved(rootIntent)
        if (mediaProjection != null) {
            try {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    buildNotification(),
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    } else 0
                )
            } catch (_: Throwable) {
                refreshNotification()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            // Android 14+ cannot cold-restart mediaProjection without a fresh permission token.
            if (mediaProjection == null) {
                stopSelf()
                return START_NOT_STICKY
            }
            refreshNotification()
            return START_STICKY
        }
        when (intent.action) {
            ACTION_STOP -> {
                stopGuardAndSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                togglePause()
                return START_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode != Activity.RESULT_OK || data == null) {
                    ShieldRuntimeState.update {
                        it.copy(status = ShieldStatus.ERROR, errorMessage = "Screen capture permission denied")
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                acquireGuardWakeLock()
                startProjectionForeground(resultCode, data)
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun acquireGuardWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KahfBlurShield::GuardLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(12 * 60 * 60 * 1000L) // up to 12 hours while guarding
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseGuardWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) {
        }
        wakeLock = null
    }

    private fun forceRescanNow() {
        lastNsfwActive = false
        lastNsfwCheckMs = 0L
        lastNsfwBottomSig = null
        lastActiveTargets = emptyList()
        lastScreenSignature = null
        overlayController.setTemporarilyHidden(true)
        overlayController.clearTargets()
        serviceScope.launch {
            delay(80L)
            overlayController.setTemporarilyHidden(false)
        }
    }

    private fun startProjectionForeground(resultCode: Int, data: Intent) {
        val notification = buildNotification()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                } else 0
            )
        } catch (t: Throwable) {
            Log.e(TAG, "startForeground failed", t)
            ShieldRuntimeState.update {
                it.copy(status = ShieldStatus.ERROR, errorMessage = t.message ?: "Cannot start foreground service")
            }
            stopSelf()
            return
        }

        val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mpManager.getMediaProjection(resultCode, data)
        if (projection == null) {
            ShieldRuntimeState.update {
                it.copy(status = ShieldStatus.ERROR, errorMessage = "MediaProjection unavailable")
            }
            stopGuardAndSelf()
            return
        }

        mediaProjection = projection
        projection.registerCallback(projectionCallback, null)

        val metrics = getCaptureMetrics()
        // Downscale capture resolution for ultra-fast offline ML inference while keeping accurate normalized coords
        val scale = 0.45f
        captureWidth = (metrics.widthPixels * scale).toInt().coerceAtLeast(360)
        captureHeight = (metrics.heightPixels * scale).toInt().coerceAtLeast(540)
        captureDensityDpi = metrics.densityDpi

        captureThread = HandlerThread("VeilShieldCapture").apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        imageReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ reader ->
                handleIncomingFrame(reader)
            }, captureHandler)
        }

        virtualDisplay = projection.createVirtualDisplay(
            "VeilShieldVirtualDisplay",
            captureWidth,
            captureHeight,
            captureDensityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            captureHandler
        )

        overlayController.show(currentSettings.showFloatingPill)
        isPaused = false
        totalLatencyAccum = 0L
        frameCounter = 0L
        lastScreenSignature = null
        lastNsfwActive = false
        lastNsfwScoreCached = 0f
        ShieldRuntimeState.update {
            LiveTelemetry(
                status = ShieldStatus.ACTIVE,
                sessionStartedAtMs = System.currentTimeMillis(),
                engineModeLabel = it.engineModeLabel
            )
        }
        syncVoiceGuardState()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        resizeVirtualDisplayIfNeeded()
    }

    private fun resizeVirtualDisplayIfNeeded() {
        val display = virtualDisplay ?: return
        val metrics = getCaptureMetrics()
        val scale = 0.45f
        val newW = (metrics.widthPixels * scale).toInt().coerceAtLeast(360)
        val newH = (metrics.heightPixels * scale).toInt().coerceAtLeast(540)
        if (newW == captureWidth && newH == captureHeight) return
        try {
            captureWidth = newW
            captureHeight = newH
            captureDensityDpi = metrics.densityDpi
            val oldReader = imageReader
            val newReader = ImageReader.newInstance(newW, newH, PixelFormat.RGBA_8888, 2).apply {
                setOnImageAvailableListener({ reader ->
                    handleIncomingFrame(reader)
                }, captureHandler)
            }
            imageReader = newReader
            display.resize(newW, newH, captureDensityDpi)
            display.surface = newReader.surface
            oldReader?.close()
            lastActiveTargets = emptyList()
            lastScreenSignature = null
            overlayController.clearTargets()
        } catch (t: Throwable) {
            Log.w(TAG, "resizeVirtualDisplay failed: ${t.message}")
        }
    }

    private fun syncVoiceGuardState() {
        val shouldRun = mediaProjection != null &&
            currentSettings.femaleVoiceGuardEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        if (shouldRun && voiceGuardJob?.isActive != true) {
            startVoiceGuardLoop()
        } else if (!shouldRun && voiceGuardJob != null) {
            stopVoiceGuardLoop()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startVoiceGuardLoop() {
        val projection = mediaProjection ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        voiceGuardJob?.cancel()
        voiceDetector.reset()
        voiceGuardJob = serviceScope.launch(Dispatchers.IO) {
            var audioRecord: AudioRecord? = null
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    VOICE_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(VOICE_FRAME_SIZE * 4)

                val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .excludeUid(Process.myUid())
                    .build()

                val audioFormat = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(VOICE_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()

                audioRecord = AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(captureConfig)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(minBuf)
                    .build()

                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    Log.w(TAG, "AudioRecord playback capture failed to initialize")
                    return@launch
                }

                audioRecord.startRecording()
                ShieldRuntimeState.update { it.copy(voiceGuardRunning = true) }

                val pcmBuffer = ShortArray(VOICE_FRAME_SIZE)
                var consecutiveFemaleFrames = 0
                var consecutiveMaleFrames = 0
                var lastFemaleDetectedMs = 0L
                var mutedAtMs = 0L
                var sawNonZeroWhileMuted = false
                var captureZeroedByMute = false

                while (isActive && mediaProjection != null && currentSettings.femaleVoiceGuardEnabled) {
                    if (isPaused) {
                        if (isVoiceMuted) {
                            restoreMediaVolume()
                            ShieldRuntimeState.update { it.copy(femaleVoiceMuted = false, lastVoiceIsMale = false) }
                            refreshNotification()
                        }
                        consecutiveFemaleFrames = 0
                        consecutiveMaleFrames = 0
                        delay(150L)
                        continue
                    }

                    val read = audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                    if (read <= 0) {
                        delay(20L)
                        continue
                    }

                    val result = voiceDetector.analyze(
                        pcm = pcmBuffer,
                        length = read,
                        sensitivityThreshold = currentSettings.voiceSensitivity
                    )

                    val now = System.currentTimeMillis()
                    if (isVoiceMuted && result.peakAmplitude > 2) {
                        sawNonZeroWhileMuted = true
                        captureZeroedByMute = false
                    }

                    if (result.isFemaleVoice) {
                        consecutiveFemaleFrames++
                        consecutiveMaleFrames = 0
                        lastFemaleDetectedMs = now
                    } else if (result.isMaleVoice) {
                        consecutiveMaleFrames++
                        consecutiveFemaleFrames = 0
                    } else {
                        consecutiveFemaleFrames = 0
                        consecutiveMaleFrames = 0
                    }

                    // Fast-path silence (~64ms) when strong female pitch is unmistakable, else 2 frames (~128ms)
                    val strongFemaleNow = result.isFemaleVoice &&
                        result.pitchHz in 176..302 &&
                        result.confidence >= (currentSettings.voiceSensitivity + 0.13f).coerceAtMost(0.92f)

                    val triggerMute = strongFemaleNow || consecutiveFemaleFrames >= 2

                    // Never stay silent during male speech or clearly non-female audio
                    val immediateMaleRelease = isVoiceMuted && consecutiveMaleFrames >= 1
                    val nonFemaleSoundPlaying = result.rmsDb > -38f && !result.isFemaleVoice

                    // On some OEMs setting STREAM_MUSIC=0 zeroes AudioPlaybackCapture PCM.
                    // Wait slightly longer (1100ms) before probing if zeroed so speech doesn't chop-chop stutter.
                    val oemZeroedWhileMuted = isVoiceMuted &&
                        currentSettings.voiceFullMute &&
                        !sawNonZeroWhileMuted &&
                        (now - mutedAtMs) >= 180L

                    val releaseHoldMs = when {
                        oemZeroedWhileMuted -> VOICE_ZERO_CAPTURE_PROBE_MS
                        nonFemaleSoundPlaying -> VOICE_NON_FEMALE_RELEASE_MS
                        else -> VOICE_RELEASE_HOLD_MS
                    }

                    if (oemZeroedWhileMuted && (now - mutedAtMs) >= 600L) {
                        captureZeroedByMute = true
                    }

                    val shouldMuteNow = when {
                        immediateMaleRelease -> false
                        triggerMute -> true
                        isVoiceMuted && (now - lastFemaleDetectedMs) < releaseHoldMs -> true
                        else -> false
                    }

                    if (shouldMuteNow && !isVoiceMuted) {
                        applyMediaMute(currentSettings.voiceFullMute)
                        mutedAtMs = now
                        sawNonZeroWhileMuted = false
                        refreshNotification()
                        if ((now - lastVoiceLoggedMs) >= 3000L) {
                            lastVoiceLoggedMs = now
                            val app = application as VeilShieldApp
                            app.repository.logEvent(
                                source = EventSource.VOICE_GUARD,
                                sourceLabel = if (currentSettings.voiceFullMute) {
                                    "Female Voice Silenced (${result.pitchHz} Hz)"
                                } else {
                                    "Female Voice Ducked (${result.pitchHz} Hz)"
                                },
                                facesDetected = 1,
                                facesBlurred = 1,
                                latencyMs = 64L,
                                blurStyle = currentSettings.blurStyle,
                                engineLabel = "DSP Female-Only"
                            )
                        }
                    } else if (!shouldMuteNow && isVoiceMuted) {
                        restoreMediaVolume()
                        refreshNotification()
                    }

                    ShieldRuntimeState.update { prev ->
                        prev.copy(
                            voiceGuardRunning = true,
                            femaleVoiceMuted = isVoiceMuted,
                            lastVoiceIsMale = !isVoiceMuted && result.isMaleVoice,
                            voiceCaptureBlockedByMute = captureZeroedByMute,
                            lastDetectedPitchHz = result.pitchHz,
                            lastVoiceConfidence = result.confidence
                        )
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Voice guard loop stopped: ${t.message}")
            } finally {
                try {
                    audioRecord?.stop()
                } catch (_: Throwable) {
                }
                try {
                    audioRecord?.release()
                } catch (_: Throwable) {
                }
                restoreMediaVolume()
                voiceDetector.reset()
                ShieldRuntimeState.update {
                    it.copy(
                        voiceGuardRunning = false,
                        femaleVoiceMuted = false,
                        lastVoiceIsMale = false,
                        voiceCaptureBlockedByMute = false,
                        lastDetectedPitchHz = 0,
                        lastVoiceConfidence = 0f
                    )
                }
            }
        }
    }

    private fun stopVoiceGuardLoop() {
        voiceGuardJob?.cancel()
        voiceGuardJob = null
        restoreMediaVolume()
        voiceDetector.reset()
        ShieldRuntimeState.update {
            it.copy(
                voiceGuardRunning = false,
                femaleVoiceMuted = false,
                lastVoiceIsMale = false,
                voiceCaptureBlockedByMute = false,
                lastDetectedPitchHz = 0,
                lastVoiceConfidence = 0f
            )
        }
    }

    private fun applyMediaMute(fullMute: Boolean) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        synchronized(volumeLock) {
            try {
                val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (savedStreamVolume == null) {
                    savedStreamVolume = current
                }
                val orig = savedStreamVolume ?: current
                val target = if (fullMute) {
                    0
                } else {
                    (orig * 0.15f).toInt().coerceIn(0, orig)
                }
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                isVoiceMuted = true
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to adjust media volume: ${t.message}")
            }
        }
    }

    private fun restoreMediaVolume() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        synchronized(volumeLock) {
            val saved = savedStreamVolume
            if (saved != null) {
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, saved, 0)
                } catch (t: Throwable) {
                    Log.w(TAG, "Unable to restore media volume: ${t.message}")
                }
                savedStreamVolume = null
            }
            isVoiceMuted = false
        }
    }

    private fun handleIncomingFrame(reader: ImageReader) {
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Throwable) {
            null
        } ?: return

        val now = System.currentTimeMillis()
        if (isPaused || isProcessingFrame || (now - lastProcessedMs) < currentSettings.scanIntervalMs) {
            image.close()
            // NEVER drop active blur masks just because a frame was throttled!
            return
        }

        isProcessingFrame = true
        lastProcessedMs = now

        val bitmap = try {
            imageToBitmap(image)
        } catch (_: Throwable) {
            null
        } finally {
            image.close()
        }

        if (bitmap == null) {
            isProcessingFrame = false
            return
        }

        val snapshotSettings = currentSettings
        frameCounter++
        val shouldCheckNsfw = snapshotSettings.nsfwBlurEnabled &&
            !lastNsfwActive &&
            ((now - lastNsfwCheckMs) >= 650L || (frameCounter % 2L == 1L))

        serviceScope.launch {
            try {
                // Keep NSFW Full Shield locked continuously while user stays on the nude photo/video.
                // Detect scrolling via the translucent bottom strip (no flashing every second!).
                if (lastNsfwActive) {
                    val bottomSig = sampleBottomStripSignature(bitmap)
                    val bottomScrolled = isScreenChanged(bottomSig, lastNsfwBottomSig, threshold = 10f)
                    if (!bottomScrolled) {
                        lastNsfwBottomSig = bottomSig
                        return@launch
                    }
                    // User scrolled past the NSFW screen -> briefly hide to scan fresh screen underneath
                    overlayController.setTemporarilyHidden(true)
                    delay(70L)
                    lastNsfwActive = false
                    lastNsfwCheckMs = 0L
                    lastNsfwBottomSig = null
                    lastScreenSignature = null
                    return@launch
                }

                val sig = sampleBorderSignature(bitmap, lastActiveTargets)
                val screenMoved = isScreenChanged(sig, lastScreenSignature, threshold = 14f)
                if (screenMoved && lastActiveTargets.isNotEmpty()) {
                    // User scrolled or switched app -> clear stale boxes and scan fresh screen right away
                    lastActiveTargets = emptyList()
                    overlayController.clearTargets()
                } else if (!screenMoved && lastActiveTargets.isNotEmpty()) {
                    // Keep female/body blur LOCKED continuously as long as user stays on this screen!
                    return@launch
                }
                lastScreenSignature = sig

                val result = aiEngine.analyzeBitmap(
                    bitmap = bitmap,
                    settings = snapshotSettings,
                    normalizedCoords = true,
                    runNsfw = shouldCheckNsfw,
                    previousNsfwScore = lastNsfwScoreCached
                )
                overlayController.setTemporarilyHidden(false)
                if (shouldCheckNsfw) {
                    lastNsfwScoreCached = result.nsfwScore
                    lastNsfwCheckMs = System.currentTimeMillis()
                }

                val blurredTargets = result.targets.filter { it.shouldBlur }
                lastNsfwActive = result.nsfwTriggered

                if (result.nsfwTriggered || blurredTargets.isNotEmpty()) {
                    lastActiveTargets = blurredTargets
                    lastDetectionTimestampMs = System.currentTimeMillis()
                    if (result.nsfwTriggered) {
                        lastNsfwBottomSig = sampleBottomStripSignature(bitmap)
                    } else {
                        lastNsfwBottomSig = null
                    }
                    overlayController.updateTargets(
                        targets = blurredTargets,
                        style = snapshotSettings.blurStyle,
                        maskTint = snapshotSettings.maskTint,
                        intensity = snapshotSettings.blurIntensity,
                        showIndicatorDot = snapshotSettings.showIndicatorDot,
                        isPaused = isPaused,
                        nsfwShieldActive = result.nsfwTriggered,
                        nsfwScore = result.nsfwScore
                    )
                } else if (screenMoved) {
                    lastActiveTargets = emptyList()
                    overlayController.clearTargets()
                }

                totalLatencyAccum += result.inferenceLatencyMs
                ShieldRuntimeState.update { prev ->
                    val frames = prev.framesProcessed + 1
                    prev.copy(
                        status = if (isPaused) ShieldStatus.PAUSED else ShieldStatus.ACTIVE,
                        lastLatencyMs = result.inferenceLatencyMs,
                        avgLatencyMs = totalLatencyAccum / frames,
                        framesProcessed = frames,
                        activeBlurredTargets = blurredTargets.size,
                        totalBlurredSession = prev.totalBlurredSession + blurredTargets.size + if (result.nsfwTriggered) 1 else 0,
                        lastNsfwScore = result.nsfwScore,
                        nsfwShieldActive = result.nsfwTriggered
                    )
                }

                // Log real detection events to Room (throttled to 1 event per 2.5s)
                val logNow = System.currentTimeMillis()
                if ((result.nsfwTriggered || blurredTargets.isNotEmpty()) && (logNow - lastLoggedMs) >= 2500L) {
                    lastLoggedMs = logNow
                    val app = application as VeilShieldApp
                    val source = when {
                        result.nsfwTriggered -> EventSource.NSFW_SHIELD
                        snapshotSettings.customModelPath != null &&
                            snapshotSettings.detectionMode.key == "custom_model" -> EventSource.CUSTOM_MODEL
                        else -> EventSource.SCREEN_GUARD
                    }
                    app.repository.logEvent(
                        source = source,
                        sourceLabel = if (result.nsfwTriggered) "NSFW Nudity Shield (${(result.nsfwScore * 100).toInt()}%)"
                        else if (snapshotSettings.fullBodyBlurEnabled) "Full Body Shield"
                        else "Screen Guard Overlay",
                        facesDetected = result.totalFaces,
                        facesBlurred = if (result.nsfwTriggered) maxOf(result.blurredCount, 1) else result.blurredCount,
                        latencyMs = result.inferenceLatencyMs,
                        blurStyle = snapshotSettings.blurStyle,
                        engineLabel = result.engineLabel
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Frame processing failed", t)
                overlayController.setTemporarilyHidden(false)
            } finally {
                bitmap.recycle()
                isProcessingFrame = false
            }
        }
    }

    /**
     * Samples luminance points outside blurred target rectangles to detect real scrolling / app switches
     * without being fooled by our own drawn blur overlay!
     */
    private fun sampleBorderSignature(bitmap: Bitmap, masks: List<DetectedTarget>): IntArray {
        val cols = 6
        val rows = 8
        val out = IntArray(cols * rows) { -1 }
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 4 || h <= 4) return out
        var idx = 0
        for (r in 0 until rows) {
            val ny = (r + 0.5f) / rows
            val py = (ny * h).toInt().coerceIn(0, h - 1)
            for (c in 0 until cols) {
                val nx = (c + 0.5f) / cols
                val covered = masks.any {
                    it.normalized &&
                        nx >= it.shieldBounds.left && nx <= it.shieldBounds.right &&
                        ny >= it.shieldBounds.top && ny <= it.shieldBounds.bottom
                }
                if (!covered) {
                    val px = (nx * w).toInt().coerceIn(0, w - 1)
                    val color = bitmap.getPixel(px, py)
                    out[idx] = ((color shr 16 and 0xFF) * 3 + (color shr 8 and 0xFF) * 6 + (color and 0xFF)) / 10
                }
                idx++
            }
        }
        return out
    }

    private fun sampleBottomStripSignature(bitmap: Bitmap): IntArray {
        val cols = 6
        val rows = 2
        val out = IntArray(cols * rows)
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 4 || h <= 4) return out
        var idx = 0
        for (r in 0 until rows) {
            val py = ((0.88f + r * 0.06f) * h).toInt().coerceIn(0, h - 1)
            for (c in 0 until cols) {
                val px = (((c + 0.5f) / cols) * w).toInt().coerceIn(0, w - 1)
                val color = bitmap.getPixel(px, py)
                out[idx++] = ((color shr 16 and 0xFF) * 3 + (color shr 8 and 0xFF) * 6 + (color and 0xFF)) / 10
            }
        }
        return out
    }

    private fun isScreenChanged(current: IntArray, previous: IntArray?, threshold: Float = 14f): Boolean {
        if (previous == null || previous.size != current.size) return false
        var comparable = 0
        var totalDiff = 0
        for (i in current.indices) {
            if (current[i] >= 0 && previous[i] >= 0) {
                totalDiff += kotlin.math.abs(current[i] - previous[i])
                comparable++
            }
        }
        if (comparable < 4) return false
        return (totalDiff.toFloat() / comparable.toFloat()) > threshold
    }

    private fun imageToBitmap(image: android.media.Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        buffer.rewind()
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val padded = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        padded.copyPixelsFromBuffer(buffer)
        return if (rowPadding == 0) {
            padded
        } else {
            val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            padded.recycle()
            cropped
        }
    }

    private fun togglePause() {
        isPaused = !isPaused
        if (isPaused) {
            overlayController.clearTargets()
            overlayController.updateTargets(
                emptyList(),
                currentSettings.blurStyle,
                currentSettings.maskTint,
                currentSettings.blurIntensity,
                currentSettings.showIndicatorDot,
                true
            )
            restoreMediaVolume()
            ShieldRuntimeState.update {
                it.copy(
                    status = ShieldStatus.PAUSED,
                    activeBlurredTargets = 0,
                    femaleVoiceMuted = false
                )
            }
        } else {
            ShieldRuntimeState.update { it.copy(status = ShieldStatus.ACTIVE) }
        }
        refreshNotification()
    }

    private fun stopGuardAndSelf() {
        releaseGuardWakeLock()
        stopVoiceGuardLoop()
        try {
            overlayController.hideAll()
        } catch (_: Throwable) {
        }
        try {
            virtualDisplay?.release()
            virtualDisplay = null
        } catch (_: Throwable) {
        }
        try {
            imageReader?.close()
            imageReader = null
        } catch (_: Throwable) {
        }
        try {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
            mediaProjection = null
        } catch (_: Throwable) {
        }
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        ShieldRuntimeState.reset()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun getCaptureMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        val displayManager = getSystemService(DisplayManager::class.java)
        val defaultDisplay = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(WindowManager::class.java)
            val bounds = wm.maximumWindowMetrics.bounds
            metrics.widthPixels = bounds.width()
            metrics.heightPixels = bounds.height()
            metrics.densityDpi = resources.configuration.densityDpi
        } else {
            @Suppress("DEPRECATION")
            defaultDisplay?.getRealMetrics(metrics)
        }
        return metrics
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Kahf Blur Shield Protection",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Persistent offline real-time privacy blur shield"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun refreshNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, PrivacyGuardService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, PrivacyGuardService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(if (isPaused) "Kahf Blur Shield Paused" else "Kahf Blur Shield Active (Offline)")
            .setContentText(
                when {
                    isPaused -> "Tap Resume to continue real-time blur protection."
                    isVoiceMuted -> "Female voice detected — media audio silenced."
                    else -> "On-device AI protecting screen continuously."
                }
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, if (isPaused) "Resume" else "Pause", pauseIntent)
            .addAction(0, "Stop", stopIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }

    override fun onDestroy() {
        releaseGuardWakeLock()
        stopVoiceGuardLoop()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Throwable) {
        }
        settingsJob?.cancel()
        aiEngine.close()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "PrivacyGuardService"
        private const val CHANNEL_ID = "veilshield_guard_channel_v2"
        private const val NOTIFICATION_ID = 4201
        private const val VOICE_SAMPLE_RATE = 16000
        private const val VOICE_FRAME_SIZE = 1024
        private const val VOICE_RELEASE_HOLD_MS = 380L
        private const val VOICE_NON_FEMALE_RELEASE_MS = 240L
        private const val VOICE_ZERO_CAPTURE_PROBE_MS = 1150L
        const val ACTION_START = "com.example.veilshield.ACTION_START"
        const val ACTION_STOP = "com.example.veilshield.ACTION_STOP"
        const val ACTION_TOGGLE_PAUSE = "com.example.veilshield.ACTION_TOGGLE_PAUSE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
    }
}
