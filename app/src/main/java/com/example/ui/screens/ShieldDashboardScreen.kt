package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.AppLanguage
import com.example.model.BlurStyle
import com.example.model.BlurTargetGender
import com.example.model.DetectionMode
import com.example.model.LiveTelemetry
import com.example.model.MaskTintColor
import com.example.model.ShieldSettings
import com.example.model.ShieldStatus
import com.example.ui.components.BlurStyleSelectorRow
import com.example.ui.components.LanguageToggleChip
import com.example.ui.components.MaskTintColorRow
import com.example.ui.components.OfflineBadgePill
import com.example.ui.components.SectionHeader
import com.example.ui.components.ShieldPowerOrb
import com.example.ui.components.TargetGenderSelectorRow
import com.example.ui.components.TelemetryTile
import com.example.ui.strings.AppStrings

@Composable
fun ShieldDashboardScreen(
    settings: ShieldSettings,
    telemetry: LiveTelemetry,
    totalBlurredAllTime: Int,
    avgLatencyAllTimeMs: Double,
    overlayPermissionGranted: Boolean,
    batteryOptimizationIgnored: Boolean,
    notificationPermissionGranted: Boolean,
    audioPermissionGranted: Boolean,
    strings: AppStrings,
    onPrimaryOrbClick: () -> Unit,
    onPauseResumeClick: () -> Unit,
    onStopClick: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onSelectTargetGender: (BlurTargetGender) -> Unit,
    onSelectMaskTint: (MaskTintColor) -> Unit,
    onSelectBlurStyle: (BlurStyle) -> Unit,
    onToggleLanguage: (AppLanguage) -> Unit,
    onOpenTestLab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActive = telemetry.status == ShieldStatus.ACTIVE
    val isPaused = telemetry.status == ShieldStatus.PAUSED
    val isRunning = isActive || isPaused

    val latencyDisplay = when {
        telemetry.avgLatencyMs > 0L -> "${telemetry.avgLatencyMs} ms"
        avgLatencyAllTimeMs > 0.0 -> "${avgLatencyAllTimeMs.toInt()} ms"
        else -> "—"
    }

    val blurredDisplay = (totalBlurredAllTime + if (isRunning) telemetry.totalBlurredSession else 0).toString()

    val modeLabel = when (settings.targetGender) {
        BlurTargetGender.FEMALE -> strings.genderFemale
        BlurTargetGender.MALE -> strings.genderMale
        BlurTargetGender.ALL -> strings.genderAll
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Brand Top Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = strings.appName,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = strings.tagline,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OfflineBadgePill(label = strings.offlineBadge)
                    }
                    LanguageToggleChip(
                        current = settings.language,
                        onToggle = onToggleLanguage
                    )
                }
            }

            // Atmospheric Hero Shield Card
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .border(
                            width = 1.dp,
                            color = when {
                                isActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                isPaused -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                                else -> MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = RoundedCornerShape(28.dp)
                        ),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        val previewPainter = if (LocalInspectionMode.current) {
                            painterResource(R.drawable.img_shield_hero)
                        } else null

                        AsyncImage(
                            model = R.drawable.img_shield_hero,
                            contentDescription = "Optical privacy shield background",
                            placeholder = previewPainter,
                            error = previewPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .matchParentSize()
                                .alpha(if (isActive) 0.45f else 0.24f)
                        )

                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.background.copy(alpha = 0.35f),
                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                        )
                                    )
                                )
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ShieldPowerOrb(
                                status = telemetry.status,
                                overlayGranted = overlayPermissionGranted,
                                onClick = onPrimaryOrbClick
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = when {
                                    isActive -> strings.statusProtected
                                    isPaused -> strings.statusPaused
                                    !overlayPermissionGranted -> strings.statusSetupNeeded
                                    else -> strings.statusReady
                                },
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = when {
                                    isActive -> MaterialTheme.colorScheme.primary
                                    isPaused || !overlayPermissionGranted -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                textAlign = TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = when {
                                    isActive -> strings.heroSubtitleActive
                                    !overlayPermissionGranted -> strings.heroSubtitleSetup
                                    else -> strings.heroSubtitleReady
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = when {
                                    isActive -> strings.tapToStop
                                    isPaused -> strings.tapToResume
                                    else -> strings.tapToStart
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )

                            AnimatedVisibility(visible = isRunning) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onPauseResumeClick,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("shield_pause_resume_button"),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                            contentDescription = if (isPaused) strings.resumeAction else strings.pauseAction,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (isPaused) strings.resumeAction else strings.pauseAction)
                                    }

                                    Button(
                                        onClick = onStopClick,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.error
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("shield_stop_button"),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Stop,
                                            contentDescription = strings.stopAction,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(strings.stopAction)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Telemetry Metrics Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryTile(
                        label = strings.metricLatency,
                        value = latencyDisplay,
                        accent = MaterialTheme.colorScheme.primary,
                        subBadge = strings.underOneSecBadge,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryTile(
                        label = strings.metricBlurred,
                        value = blurredDisplay,
                        accent = MaterialTheme.colorScheme.secondary,
                        subBadge = "${settings.scanIntervalMs} ms loop",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryTile(
                        label = if (isRunning && settings.nsfwBlurEnabled) strings.nsfwRiskLabel else strings.metricMode,
                        value = when {
                            isRunning && telemetry.nsfwShieldActive -> "BLOCK"
                            isRunning && settings.nsfwBlurEnabled -> "${(telemetry.lastNsfwScore * 100).toInt()}%"
                            settings.detectionMode == DetectionMode.ALL_FACES -> "STRICT"
                            else -> "CNN AI"
                        },
                        accent = if (telemetry.nsfwShieldActive) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface,
                        subBadge = if (settings.fullBodyBlurEnabled) "$modeLabel • Body" else modeLabel,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Live Female Voice AI Guard Status Banner
            if (settings.femaleVoiceGuardEnabled) {
                item {
                    val muted = telemetry.femaleVoiceMuted
                    val maleSafe = !muted && telemetry.lastVoiceIsMale
                    val listening = telemetry.voiceGuardRunning
                    val accent = when {
                        muted -> MaterialTheme.colorScheme.error
                        maleSafe -> MaterialTheme.colorScheme.secondary
                        listening -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.tertiary
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = accent.copy(alpha = 0.10f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.GraphicEq,
                                        contentDescription = strings.voiceGuardTitle,
                                        tint = accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = strings.voiceGuardTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (listening) {
                                            val pitchText = if (telemetry.lastDetectedPitchHz > 0) "${telemetry.lastDetectedPitchHz} Hz" else "—"
                                            val modeText = if (settings.voiceFullMute) strings.voiceMuteModeLabel else strings.voiceDuckModeLabel
                                            "Pitch: $pitchText • $modeText"
                                        } else {
                                            strings.voiceGuardDesc
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = accent.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = when {
                                            muted -> strings.voiceStatusMuted
                                            maleSafe -> strings.voiceStatusMaleSafe
                                            listening -> strings.voiceStatusSafe
                                            else -> strings.voiceStatusOff
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = accent,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                            if (telemetry.voiceCaptureBlockedByMute && settings.voiceFullMute) {
                                Text(
                                    text = strings.voiceOemProbeHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                }
            }

            // AI Blur Target Selector (Female / Male / Both — Face + Body)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = strings.targetGenderTitle)
                    TargetGenderSelectorRow(
                        selected = settings.targetGender,
                        strings = strings,
                        onSelect = onSelectTargetGender
                    )
                }
            }

            // Quick Blur Style & Color Tint Selector
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = strings.blurStyleTitle)
                    BlurStyleSelectorRow(
                        selected = settings.blurStyle,
                        strings = strings,
                        onSelect = onSelectBlurStyle
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    SectionHeader(title = strings.maskColorTitle)
                    MaskTintColorRow(
                        selected = settings.maskTint,
                        onSelect = onSelectMaskTint
                    )
                }
            }

            // Direct Permission Setup Checklist (Opens exact Android system screens)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = strings.checklistTitle)
                    PermissionRowCard(
                        icon = Icons.Rounded.Layers,
                        title = strings.permOverlayTitle,
                        description = strings.permOverlayDesc,
                        granted = overlayPermissionGranted,
                        grantedLabel = strings.permReady,
                        actionLabel = strings.permGrant,
                        testTag = "grant_overlay_button",
                        onAction = onRequestOverlayPermission
                    )
                    PermissionRowCard(
                        icon = Icons.Rounded.VerifiedUser,
                        title = strings.permScreenCaptureTitle,
                        description = strings.permScreenCaptureDesc,
                        granted = isRunning,
                        grantedLabel = strings.permReady,
                        actionLabel = strings.permStartAction,
                        testTag = "grant_screen_capture_button",
                        onAction = onRequestScreenCapture
                    )
                    PermissionRowCard(
                        icon = Icons.Rounded.VerifiedUser,
                        title = strings.permBatteryTitle,
                        description = strings.permBatteryDesc,
                        granted = batteryOptimizationIgnored,
                        grantedLabel = strings.permReady,
                        actionLabel = strings.permGrant,
                        testTag = "grant_battery_button",
                        onAction = onRequestBatteryOptimization
                    )
                    PermissionRowCard(
                        icon = Icons.Rounded.NotificationsActive,
                        title = strings.permNotifTitle,
                        description = strings.permNotifDesc,
                        granted = notificationPermissionGranted,
                        grantedLabel = strings.permReady,
                        actionLabel = strings.permGrant,
                        testTag = "grant_notification_button",
                        onAction = onRequestNotificationPermission
                    )
                    PermissionRowCard(
                        icon = Icons.Rounded.GraphicEq,
                        title = strings.permAudioTitle,
                        description = strings.permAudioDesc,
                        granted = audioPermissionGranted,
                        grantedLabel = strings.permReady,
                        actionLabel = strings.permGrant,
                        testTag = "grant_audio_button",
                        onAction = onRequestAudioPermission
                    )
                    PermissionRowCard(
                        icon = Icons.Rounded.Layers,
                        title = strings.backgroundKeepAliveTitle,
                        description = strings.backgroundKeepAliveDesc,
                        granted = false,
                        grantedLabel = strings.permReady,
                        actionLabel = strings.openAppInfoAction,
                        testTag = "open_app_info_button",
                        onAction = onOpenAppInfo
                    )
                }
            }

            // Quick Test Lab CTA Banner
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clickable(onClick = onOpenTestLab)
                        .testTag("open_test_lab_card"),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Science,
                                contentDescription = strings.openLabCta,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = strings.tryLabCardTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = strings.tryLabCardDesc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = strings.openLabCta,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            // Offline guarantee & attribution footnote
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.shieldEngineHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "${strings.developedBy} • ${strings.tagline}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun PermissionRowCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    grantedLabel: String,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (granted) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f),
                shape = RoundedCornerShape(18.dp)
            ),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (granted) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.tertiaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                    contentDescription = title,
                    tint = if (granted) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (granted) {
                Text(
                    text = grantedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            } else {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(testTag)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}
