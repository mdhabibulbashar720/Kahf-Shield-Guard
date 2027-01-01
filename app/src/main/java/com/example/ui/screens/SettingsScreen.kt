package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.AppProfileEntity
import com.example.model.AppLanguage
import com.example.model.BlurTargetGender
import com.example.model.DetectionMode
import com.example.model.MaskTintColor
import com.example.model.ShieldSettings
import com.example.ui.components.LanguageToggleChip
import com.example.ui.components.MaskTintColorRow
import com.example.ui.components.SectionHeader
import com.example.ui.components.TargetGenderSelectorRow
import com.example.ui.strings.AppStrings

@Composable
fun SettingsScreen(
    settings: ShieldSettings,
    appProfiles: List<AppProfileEntity>,
    importMessage: String?,
    strings: AppStrings,
    onSelectMode: (DetectionMode) -> Unit,
    onSelectTargetGender: (BlurTargetGender) -> Unit,
    onSelectMaskTint: (MaskTintColor) -> Unit,
    onImportModelUri: (android.net.Uri) -> Unit,
    onRemoveCustomModel: () -> Unit,
    onDismissImportMessage: () -> Unit,
    onBlurIntensityChange: (Float) -> Unit,
    onCoverageChange: (Float) -> Unit,
    onFullBodyBlurChange: (Boolean) -> Unit,
    onNsfwBlurChange: (Boolean) -> Unit,
    onNsfwThresholdChange: (Float) -> Unit,
    onScanIntervalChange: (Int) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onIndicatorDotChange: (Boolean) -> Unit,
    onFloatingPillChange: (Boolean) -> Unit,
    onPauseOnLockChange: (Boolean) -> Unit,
    audioPermissionGranted: Boolean,
    onRequestAudioPermission: () -> Unit,
    onFemaleVoiceGuardChange: (Boolean) -> Unit,
    onVoiceSensitivityChange: (Float) -> Unit,
    onVoiceFullMuteChange: (Boolean) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onToggleProfileEnabled: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportModelUri(uri)
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = strings.settingsTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = strings.settingsSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LanguageToggleChip(
                        current = settings.language,
                        onToggle = onLanguageChange
                    )
                }
            }

            // AI Target Gender Selector (Female / Male / Both)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = strings.targetGenderTitle)
                    TargetGenderSelectorRow(
                        selected = settings.targetGender,
                        strings = strings,
                        onSelect = onSelectTargetGender
                    )
                    SectionHeader(title = strings.maskColorTitle)
                    MaskTintColorRow(
                        selected = settings.maskTint,
                        onSelect = onSelectMaskTint
                    )
                }
            }

            // AI Engine Mode Selector
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = strings.engineSectionTitle)
                    ModeRadioCard(
                        selected = settings.detectionMode == DetectionMode.FEMALE_FOCUS,
                        icon = Icons.Rounded.AutoAwesome,
                        title = strings.modeFemaleFocus,
                        description = strings.femaleFocusDesc,
                        testTag = "mode_female_focus_card",
                        onClick = { onSelectMode(DetectionMode.FEMALE_FOCUS) }
                    )
                    ModeRadioCard(
                        selected = settings.detectionMode == DetectionMode.ALL_FACES,
                        icon = Icons.Rounded.Face,
                        title = strings.modeAllFaces,
                        description = strings.allFacesDesc,
                        testTag = "mode_all_faces_card",
                        onClick = { onSelectMode(DetectionMode.ALL_FACES) }
                    )
                    ModeRadioCard(
                        selected = settings.detectionMode == DetectionMode.CUSTOM_MODEL,
                        icon = Icons.Rounded.Memory,
                        title = strings.modeCustomModel,
                        description = strings.customModelDesc,
                        testTag = "mode_custom_model_card",
                        onClick = { onSelectMode(DetectionMode.CUSTOM_MODEL) }
                    )

                    // Bundled Offline Neural Models Card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = strings.bundledModelsTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            BundledModelRow(label = strings.bundledGenderLabel, badge = strings.activeTag)
                            BundledModelRow(label = strings.bundledNsfwLabel, badge = strings.activeTag)
                            BundledModelRow(label = strings.bundledPoseLabel, badge = strings.activeTag)
                        }
                    }

                    // Local LiteRT .tflite model swap card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (settings.customModelName != null) {
                                    "${strings.modelLoadedPrefix} ${settings.customModelName}"
                                } else {
                                    strings.noModelLoaded
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (settings.customModelName != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (importMessage != null) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onDismissImportMessage() }
                                ) {
                                    Text(
                                        text = importMessage,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("import_tflite_button")
                                ) {
                                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.importModelBtn, maxLines = 1)
                                }
                                if (settings.customModelName != null) {
                                    OutlinedButton(
                                        onClick = onRemoveCustomModel,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("remove_tflite_button")
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.removeModelBtn, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Female Voice AI Guard Card
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = strings.voiceGuardTitle)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (settings.femaleVoiceGuardEnabled) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = RoundedCornerShape(20.dp)
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SwitchSettingRow(
                                title = strings.voiceGuardTitle,
                                description = strings.voiceGuardDesc,
                                checked = settings.femaleVoiceGuardEnabled,
                                testTag = "switch_female_voice_guard",
                                onCheckedChange = { enabled ->
                                    if (enabled && !audioPermissionGranted) {
                                        onRequestAudioPermission()
                                    }
                                    onFemaleVoiceGuardChange(enabled)
                                }
                            )

                            if (settings.femaleVoiceGuardEnabled && !audioPermissionGranted) {
                                Button(
                                    onClick = onRequestAudioPermission,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("settings_grant_audio_button")
                                ) {
                                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.permAudioTitle, maxLines = 1)
                                }
                            }

                            if (settings.femaleVoiceGuardEnabled) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val muteSelected = settings.voiceFullMute
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (muteSelected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .border(
                                                width = 1.dp,
                                                color = if (muteSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outlineVariant,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .clickable { onVoiceFullMuteChange(true) }
                                            .testTag("voice_mode_full_mute")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(horizontal = 8.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.VolumeOff,
                                                contentDescription = null,
                                                tint = if (muteSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                strings.voiceMuteModeLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (muteSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (!muteSelected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .border(
                                                width = 1.dp,
                                                color = if (!muteSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outlineVariant,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .clickable { onVoiceFullMuteChange(false) }
                                            .testTag("voice_mode_soft_duck")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(horizontal = 8.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.GraphicEq,
                                                contentDescription = null,
                                                tint = if (!muteSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                strings.voiceDuckModeLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (!muteSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }

                                SliderSettingItem(
                                    title = strings.voiceSensitivityLabel,
                                    valueLabel = "${(settings.voiceSensitivity * 100).toInt()}%",
                                    value = settings.voiceSensitivity,
                                    range = 0.40f..0.85f,
                                    onValueChange = onVoiceSensitivityChange
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = strings.voiceLimitationNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Mask & Speed Tuning
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = strings.blurTuningTitle)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SwitchSettingRow(
                                title = strings.fullBodyBlurLabel,
                                description = strings.fullBodyBlurDesc,
                                checked = settings.fullBodyBlurEnabled,
                                testTag = "switch_full_body_blur",
                                onCheckedChange = onFullBodyBlurChange
                            )
                            SwitchSettingRow(
                                title = strings.nsfwShieldLabel,
                                description = strings.nsfwShieldDesc,
                                checked = settings.nsfwBlurEnabled,
                                testTag = "switch_nsfw_shield",
                                onCheckedChange = onNsfwBlurChange
                            )
                            if (settings.nsfwBlurEnabled) {
                                SliderSettingItem(
                                    title = strings.nsfwThresholdLabel,
                                    valueLabel = "${(settings.nsfwThreshold * 100).toInt()}%",
                                    value = settings.nsfwThreshold,
                                    range = 0.35f..0.90f,
                                    onValueChange = onNsfwThresholdChange
                                )
                            }
                            SliderSettingItem(
                                title = strings.scanSpeedLabel,
                                valueLabel = "${settings.scanIntervalMs} ms",
                                value = settings.scanIntervalMs.toFloat(),
                                range = 200f..750f,
                                onValueChange = { onScanIntervalChange(it.toInt()) }
                            )
                            SliderSettingItem(
                                title = strings.blurIntensityLabel,
                                valueLabel = "${(settings.blurIntensity * 100).toInt()}%",
                                value = settings.blurIntensity,
                                range = 0.25f..1.0f,
                                onValueChange = onBlurIntensityChange
                            )
                            SliderSettingItem(
                                title = strings.coverageAreaLabel,
                                valueLabel = "${(settings.coverageExpansion * 100).toInt()}%",
                                value = settings.coverageExpansion,
                                range = 0.1f..1.0f,
                                onValueChange = onCoverageChange
                            )
                            SliderSettingItem(
                                title = strings.thresholdLabel,
                                valueLabel = "${(settings.confidenceThreshold * 100).toInt()}%",
                                value = settings.confidenceThreshold,
                                range = 0.30f..0.90f,
                                onValueChange = onThresholdChange
                            )

                            SwitchSettingRow(
                                title = strings.indicatorDotLabel,
                                description = strings.indicatorDotDesc,
                                checked = settings.showIndicatorDot,
                                testTag = "switch_indicator_dot",
                                onCheckedChange = onIndicatorDotChange
                            )
                            SwitchSettingRow(
                                title = strings.floatingPillLabel,
                                description = strings.floatingPillDesc,
                                checked = settings.showFloatingPill,
                                testTag = "switch_floating_pill",
                                onCheckedChange = onFloatingPillChange
                            )
                            SwitchSettingRow(
                                title = strings.pauseOnLockLabel,
                                description = strings.pauseOnLockDesc,
                                checked = settings.pauseOnLockScreen,
                                testTag = "switch_pause_lock",
                                onCheckedChange = onPauseOnLockChange
                            )
                        }
                    }
                }
            }

            // Per-App Category Profiles (Room)
            item {
                SectionHeader(
                    title = strings.appProfilesTitle,
                    subtitle = strings.appProfilesDesc
                )
            }
            items(appProfiles, key = { it.id }) { profile ->
                val icon = when (profile.iconKey) {
                    "public" -> Icons.Rounded.Public
                    "play" -> Icons.Rounded.PlayCircleOutline
                    "language" -> Icons.Rounded.Language
                    "chat" -> Icons.Rounded.ChatBubbleOutline
                    else -> Icons.Rounded.PhotoLibrary
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = profile.appName,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(profile.appName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                profile.category,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = profile.enabled,
                            onCheckedChange = { onToggleProfileEnabled(profile.id, it) },
                            modifier = Modifier.testTag("profile_switch_${profile.id}")
                        )
                    }
                }
            }

            // Offline Zero-Network Privacy Guarantee Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.36f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WifiOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = strings.offlineGuaranteeTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = strings.offlineGuaranteeBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = strings.appName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.tagline,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = strings.developedBy,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun ModeRadioCard(
    selected: Boolean,
    icon: ImageVector,
    title: String,
    description: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(
                width = 1.2.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SliderSettingItem(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    description: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun BundledModelRow(
    label: String,
    badge: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}
