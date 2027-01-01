package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage
import com.example.model.BlurStyle
import com.example.model.ShieldStatus
import com.example.ui.strings.AppStrings

@Composable
fun OfflineBadgePill(
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
        modifier = modifier.border(
            width = 1.dp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
            shape = CircleShape
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WifiOff,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1
            )
        }
    }
}

@Composable
fun LanguageToggleChip(
    current: AppLanguage,
    onToggle: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    val next = if (current == AppLanguage.ENGLISH) AppLanguage.BANGLA else AppLanguage.ENGLISH
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
            .clickable { onToggle(next) }
            .testTag("language_toggle_chip")
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (current == AppLanguage.ENGLISH) "EN | বাং" else "বাং | EN",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
fun ShieldPowerOrb(
    status: ShieldStatus,
    overlayGranted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent by animateColorAsState(
        targetValue = when {
            status == ShieldStatus.ACTIVE -> MaterialTheme.colorScheme.primary
            status == ShieldStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
            !overlayGranted -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.secondary
        },
        animationSpec = tween(260),
        label = "orb_accent"
    )

    val infinite = rememberInfiniteTransition(label = "radar_pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.0f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_progress"
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )

    Box(
        modifier = modifier
            .size(210.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("shield_power_orb"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f

            // Ambient radial glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = if (status == ShieldStatus.ACTIVE) 0.28f else 0.14f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR
                ),
                radius = maxR,
                center = center
            )

            // Outer animated radar wave when active
            if (status == ShieldStatus.ACTIVE) {
                val waveRadius = maxR * (0.58f + pulse * 0.40f)
                drawCircle(
                    color = accent.copy(alpha = (1f - pulse) * 0.55f),
                    radius = waveRadius,
                    center = center,
                    style = Stroke(width = 2.5f)
                )
            }

            // Static precision concentric rings
            drawCircle(
                color = accent.copy(alpha = 0.22f),
                radius = maxR * 0.84f,
                center = center,
                style = Stroke(width = 1.5f)
            )
            drawCircle(
                color = accent.copy(alpha = 0.36f),
                radius = maxR * 0.68f * (if (status == ShieldStatus.ACTIVE) breathe else 1f),
                center = center,
                style = Stroke(width = 2.2f)
            )
        }

        // Core physical button
        Surface(
            modifier = Modifier
                .size(124.dp)
                .border(
                    width = 2.dp,
                    color = accent.copy(alpha = if (status == ShieldStatus.ACTIVE) 0.9f else 0.55f),
                    shape = CircleShape
                ),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
            tonalElevation = 8.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                accent.copy(alpha = if (status == ShieldStatus.ACTIVE) 0.24f else 0.10f),
                                Color.Transparent
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when {
                        status == ShieldStatus.PAUSED -> Icons.Rounded.Pause
                        !overlayGranted -> Icons.Outlined.Lock
                        else -> Icons.Rounded.Shield
                    },
                    contentDescription = "Toggle VeilShield Protection",
                    tint = accent,
                    modifier = Modifier.size(54.dp)
                )
            }
        }
    }
}

@Composable
fun TelemetryTile(
    label: String,
    value: String,
    accent: Color,
    subBadge: String? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(18.dp)
                )
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subBadge != null) {
                Text(
                    text = subBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun BlurStyleSelectorRow(
    selected: BlurStyle,
    strings: AppStrings,
    onSelect: (BlurStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        Triple(BlurStyle.FROSTED, strings.styleFrosted, Icons.Rounded.BlurOn),
        Triple(BlurStyle.MOSAIC, strings.styleMosaic, Icons.Rounded.GridOn),
        Triple(BlurStyle.SOLID, strings.styleSolid, Icons.Rounded.VisibilityOff),
        Triple(BlurStyle.DARK_VEIL, strings.styleDarkVeil, Icons.Rounded.DarkMode)
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEach { (style, label, icon) ->
            val isSelected = style == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                label = "style_bg"
            )
            val borderColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                label = "style_border"
            )
            val tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

            Surface(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.2.dp, borderColor, RoundedCornerShape(14.dp))
                    .clickable { onSelect(style) }
                    .testTag("blur_style_${style.key}"),
                shape = RoundedCornerShape(14.dp),
                color = bg
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun TargetGenderSelectorRow(
    selected: com.example.model.BlurTargetGender,
    strings: AppStrings,
    onSelect: (com.example.model.BlurTargetGender) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        com.example.model.BlurTargetGender.FEMALE to strings.genderFemale,
        com.example.model.BlurTargetGender.MALE to strings.genderMale,
        com.example.model.BlurTargetGender.ALL to strings.genderAll
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (gender, label) ->
            val isSelected = gender == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                label = "gender_bg"
            )
            val border by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                label = "gender_border"
            )
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.3.dp, border, RoundedCornerShape(14.dp))
                    .clickable { onSelect(gender) }
                    .testTag("gender_target_${gender.key}"),
                shape = RoundedCornerShape(14.dp),
                color = bg
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun MaskTintColorRow(
    selected: com.example.model.MaskTintColor,
    onSelect: (com.example.model.MaskTintColor) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.example.model.MaskTintColor.entries.forEach { tint ->
            val isSelected = tint == selected
            val swatchColor = Color(tint.argbHex)
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(44.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (isSelected) 2.5.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = CircleShape
                    )
                    .clickable { onSelect(tint) }
                    .padding(4.dp)
                    .testTag("mask_color_${tint.key}"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(swatchColor)
                )
            }
        }
    }
}
