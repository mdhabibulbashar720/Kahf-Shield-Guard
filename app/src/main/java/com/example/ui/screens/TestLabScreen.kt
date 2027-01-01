package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.BlurStyle
import com.example.model.BlurTargetGender
import com.example.model.DetectedTarget
import com.example.model.MaskTintColor
import com.example.model.ShieldSettings
import com.example.ui.components.BlurStyleSelectorRow
import com.example.ui.components.MaskTintColorRow
import com.example.ui.components.SectionHeader
import com.example.ui.components.TargetGenderSelectorRow
import com.example.ui.components.TelemetryTile
import com.example.ui.strings.AppStrings
import com.example.ui.viewmodel.SampleAsset
import com.example.ui.viewmodel.TestLabState

@Composable
fun TestLabScreen(
    labState: TestLabState,
    settings: ShieldSettings,
    strings: AppStrings,
    onSelectSample: (SampleAsset) -> Unit,
    onPhotoPicked: (android.net.Uri) -> Unit,
    onToggleShield: (Boolean) -> Unit,
    onToggleBoxes: (Boolean) -> Unit,
    onSelectTargetGender: (BlurTargetGender) -> Unit,
    onSelectMaskTint: (MaskTintColor) -> Unit,
    onSelectBlurStyle: (BlurStyle) -> Unit,
    onBlurIntensityChange: (Float) -> Unit,
    onCoverageChange: (Float) -> Unit,
    onReRun: () -> Unit,
    modifier: Modifier = Modifier
) {
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPhotoPicked(uri)
    }

    val previewBitmap = remember(labState.renderedBitmap, labState.sourceBitmap, labState.shieldEnabled) {
        labState.renderedBitmap ?: labState.sourceBitmap
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = strings.labTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = strings.labSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Source picker row (2 bundled samples + Android Photo Picker)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = labState.selectedSample == SampleAsset.PAIR_OUTDOOR,
                        onClick = { onSelectSample(SampleAsset.PAIR_OUTDOOR) },
                        label = { Text(strings.sampleGroupLabel, maxLines = 1) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("sample_pair_chip"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                    FilterChip(
                        selected = labState.selectedSample == SampleAsset.WOMAN_PORTRAIT,
                        onClick = { onSelectSample(SampleAsset.WOMAN_PORTRAIT) },
                        label = { Text(strings.sampleWomanLabel, maxLines = 1) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("sample_portrait_chip"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("lab_pick_photo_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = strings.pickPhotoLabel,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.pickPhotoLabel, maxLines = 1)
                    }
                }
            }

            // Live Protected Preview Canvas
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(24.dp)
                        ),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(
                                previewBitmap?.let {
                                    (it.width.toFloat() / it.height.toFloat()).coerceIn(0.72f, 1.45f)
                                } ?: (4f / 3f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = "Offline AI blurred preview",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        if (labState.isAnalyzing) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.62f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = strings.analyzingLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            }
                        }

                        // Latency pill badge overlay
                        labState.analysis?.let { result ->
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.background.copy(alpha = 0.86f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                        CircleShape
                                    )
                            ) {
                                Text(
                                    text = "${result.inferenceLatencyMs} ms • ${result.engineLabel.substringBefore(" (")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Quick Compare Toggles
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onToggleShield(!labState.shieldEnabled) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("lab_toggle_blur_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = if (labState.shieldEnabled) Icons.Rounded.BlurOn else Icons.Rounded.BlurOff,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (labState.shieldEnabled) strings.toggleShieldOn else strings.toggleShieldOff,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = { onToggleBoxes(!labState.showTrackingBoxes) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("lab_toggle_boxes_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CropFree,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.showBoxesLabel, maxLines = 1)
                    }
                }
            }

            // Metrics Summary Row
            labState.analysis?.let { result ->
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryTile(
                            label = strings.responseTimeLabel,
                            value = "${result.inferenceLatencyMs} ms",
                            accent = MaterialTheme.colorScheme.primary,
                            subBadge = if (result.inferenceLatencyMs < 1000L) "< 1s PASS" else "> 1s",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryTile(
                            label = strings.blurredLabel,
                            value = "${result.blurredCount}/${result.totalFaces}",
                            accent = MaterialTheme.colorScheme.secondary,
                            subBadge = if (result.bodyPoseDetected) "POSE BODY" else "EST BODY",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryTile(
                            label = strings.nsfwRiskLabel,
                            value = "${(result.nsfwScore * 100).toInt()}%",
                            accent = if (result.nsfwTriggered) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                            subBadge = if (result.nsfwTriggered) "BLOCKED" else "SAFE",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Live Blur Style & Sliders
            item {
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
                        Text(strings.targetGenderTitle, style = MaterialTheme.typography.labelLarge)
                        TargetGenderSelectorRow(
                            selected = settings.targetGender,
                            strings = strings,
                            onSelect = onSelectTargetGender
                        )
                        BlurStyleSelectorRow(
                            selected = settings.blurStyle,
                            strings = strings,
                            onSelect = onSelectBlurStyle
                        )
                        Text(strings.maskColorTitle, style = MaterialTheme.typography.labelLarge)
                        MaskTintColorRow(
                            selected = settings.maskTint,
                            onSelect = onSelectMaskTint
                        )

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(strings.blurIntensityLabel, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${(settings.blurIntensity * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = settings.blurIntensity,
                                onValueChange = onBlurIntensityChange,
                                valueRange = 0.25f..1.0f,
                                modifier = Modifier.testTag("lab_intensity_slider")
                            )
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(strings.coverageAreaLabel, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${(settings.coverageExpansion * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Slider(
                                value = settings.coverageExpansion,
                                onValueChange = onCoverageChange,
                                valueRange = 0.1f..1.0f,
                                modifier = Modifier.testTag("lab_coverage_slider")
                            )
                        }
                    }
                }
            }

            // Detection Breakdown List
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(title = strings.detectionBreakdownTitle)
                    OutlinedButton(
                        onClick = onReRun,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("lab_rescan_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.reRunLabel)
                    }
                }
            }

            val targets = labState.analysis?.targets.orEmpty()
            if (targets.isEmpty() && !labState.isAnalyzing) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = strings.noFacesDetected,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(targets.size) { index ->
                    TargetBreakdownCard(target = targets[index])
                }
            }

            // Honest AI Mode Notice
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = strings.betaAccuracyNotice,
                            style = MaterialTheme.typography.bodyMedium,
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
private fun TargetBreakdownCard(target: DetectedTarget) {
    val accent = if (target.shouldBlur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (target.shouldBlur) Icons.Rounded.BlurOn else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Track #${target.trackingId} • ${if (target.shouldBlur) { if (target.isFullBodyMask) "${target.matchedGenderLabel} BODY" else target.matchedGenderLabel } else "PASSED"}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = target.classifierTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = accent.copy(alpha = 0.16f)
            ) {
                Text(
                    text = "${(target.femaleConfidence * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = accent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}
