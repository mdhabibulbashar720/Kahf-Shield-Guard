package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.ShieldStatus
import com.example.service.PrivacyGuardService
import com.example.ui.screens.ActivityLogScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ShieldDashboardScreen
import com.example.ui.screens.TestLabScreen
import com.example.ui.strings.stringsFor
import com.example.ui.theme.VeilShieldTheme
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch

const val ROUTE_SHIELD = "shield"
const val ROUTE_LAB = "lab"
const val ROUTE_ACTIVITY = "activity"
const val ROUTE_SETTINGS = "settings"

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            VeilShieldTheme(darkTheme = true) {
                VeilShieldRoot()
            }
        }
    }
}

@Composable
private fun VeilShieldRoot(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val settings by vm.settings.collectAsStateWithLifecycle()
    val telemetry by vm.liveTelemetry.collectAsStateWithLifecycle()
    val events by vm.recentEvents.collectAsStateWithLifecycle()
    val totalBlurred by vm.totalBlurredCount.collectAsStateWithLifecycle()
    val avgLatency by vm.averageLatencyMs.collectAsStateWithLifecycle()
    val fastestLatency by vm.fastestLatencyMs.collectAsStateWithLifecycle()
    val appProfiles by vm.appProfiles.collectAsStateWithLifecycle()
    val labState by vm.labState.collectAsStateWithLifecycle()
    val importMessage by vm.modelImportMessage.collectAsStateWithLifecycle()

    val strings = remember(settings.language) { stringsFor(settings.language) }

    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var batteryIgnored by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }
    var notifGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    var audioGranted by remember { mutableStateOf(hasAudioPermission(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = Settings.canDrawOverlays(context)
                batteryIgnored = isBatteryOptimizationIgnored(context)
                notifGranted = hasNotificationPermission(context)
                audioGranted = hasAudioPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(telemetry.errorMessage) {
        telemetry.errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        audioGranted = granted
        if (!granted) {
            scope.launch {
                snackbarHostState.showSnackbar("Audio permission is needed for Female Voice AI Guard.")
            }
        }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = Intent(context, PrivacyGuardService::class.java).apply {
                action = PrivacyGuardService.ACTION_START
                putExtra(PrivacyGuardService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(PrivacyGuardService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(context, intent)
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Screen capture permission is required for live guard.")
            }
        }
    }

    fun requestOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun requestBatteryOptimizationExemption() {
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Throwable) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {
            }
        }
    }

    fun openAppInfoSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    fun requestAudioGuardPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            scope.launch {
                snackbarHostState.showSnackbar("Female Voice playback capture requires Android 10 or newer.")
            }
            return
        }
        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun launchScreenCapture() {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    fun handlePrimaryOrbClick() {
        when (telemetry.status) {
            ShieldStatus.ACTIVE -> {
                context.startService(
                    Intent(context, PrivacyGuardService::class.java)
                        .setAction(PrivacyGuardService.ACTION_STOP)
                )
            }
            ShieldStatus.PAUSED -> {
                context.startService(
                    Intent(context, PrivacyGuardService::class.java)
                        .setAction(PrivacyGuardService.ACTION_TOGGLE_PAUSE)
                )
            }
            else -> {
                if (!overlayGranted) {
                    requestOverlaySettings()
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifGranted) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    launchScreenCapture()
                }
            }
        }
    }

    val destinations = remember(strings) {
        listOf(
            NavDestinationItem(ROUTE_SHIELD, strings.navShield, Icons.Rounded.Shield, Icons.Outlined.Shield, "nav_shield"),
            NavDestinationItem(ROUTE_LAB, strings.navLab, Icons.Rounded.Science, Icons.Outlined.Science, "nav_lab"),
            NavDestinationItem(ROUTE_ACTIVITY, strings.navActivity, Icons.Rounded.History, Icons.Outlined.History, "nav_activity"),
            NavDestinationItem(ROUTE_SETTINGS, strings.navSettings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
        )
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_SHIELD

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 4.dp,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_SHIELD
                    ) {
                        composable(ROUTE_SHIELD) {
                            ShieldDashboardScreen(
                                settings = settings,
                                telemetry = telemetry,
                                totalBlurredAllTime = totalBlurred,
                                avgLatencyAllTimeMs = avgLatency,
                                overlayPermissionGranted = overlayGranted,
                                batteryOptimizationIgnored = batteryIgnored,
                                notificationPermissionGranted = notifGranted,
                                audioPermissionGranted = audioGranted,
                                strings = strings,
                                onPrimaryOrbClick = ::handlePrimaryOrbClick,
                                onPauseResumeClick = {
                                    context.startService(
                                        Intent(context, PrivacyGuardService::class.java)
                                            .setAction(PrivacyGuardService.ACTION_TOGGLE_PAUSE)
                                    )
                                },
                                onStopClick = {
                                    context.startService(
                                        Intent(context, PrivacyGuardService::class.java)
                                            .setAction(PrivacyGuardService.ACTION_STOP)
                                    )
                                },
                                onRequestOverlayPermission = ::requestOverlaySettings,
                                onRequestScreenCapture = {
                                    if (!overlayGranted) requestOverlaySettings()
                                    else launchScreenCapture()
                                },
                                onRequestBatteryOptimization = ::requestBatteryOptimizationExemption,
                                onRequestNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onRequestAudioPermission = ::requestAudioGuardPermission,
                                onOpenAppInfo = ::openAppInfoSettings,
                                onSelectTargetGender = vm::setTargetGender,
                                onSelectMaskTint = vm::setMaskTint,
                                onSelectBlurStyle = vm::setBlurStyle,
                                onToggleLanguage = vm::setLanguage,
                                onOpenTestLab = { navigateTo(ROUTE_LAB) }
                            )
                        }

                        composable(ROUTE_LAB) {
                            TestLabScreen(
                                labState = labState,
                                settings = settings,
                                strings = strings,
                                onSelectSample = { vm.selectSample(it, logToDb = true) },
                                onPhotoPicked = vm::loadPickedPhoto,
                                onToggleShield = vm::toggleLabShield,
                                onToggleBoxes = vm::toggleLabBoxes,
                                onSelectTargetGender = vm::setTargetGender,
                                onSelectMaskTint = vm::setMaskTint,
                                onSelectBlurStyle = vm::setBlurStyle,
                                onBlurIntensityChange = vm::setBlurIntensity,
                                onCoverageChange = vm::setCoverageExpansion,
                                onReRun = vm::reRunCurrentLabScan
                            )
                        }

                        composable(ROUTE_ACTIVITY) {
                            ActivityLogScreen(
                                events = events,
                                totalBlurred = totalBlurred,
                                avgLatencyMs = avgLatency,
                                fastestLatencyMs = fastestLatency,
                                strings = strings,
                                onClearAll = vm::clearAllEvents
                            )
                        }

                        composable(ROUTE_SETTINGS) {
                            SettingsScreen(
                                settings = settings,
                                appProfiles = appProfiles,
                                importMessage = importMessage,
                                strings = strings,
                                onSelectMode = vm::setDetectionMode,
                                onSelectTargetGender = vm::setTargetGender,
                                onSelectMaskTint = vm::setMaskTint,
                                onImportModelUri = vm::importCustomModel,
                                onRemoveCustomModel = vm::removeCustomModel,
                                onDismissImportMessage = vm::clearImportMessage,
                                onBlurIntensityChange = vm::setBlurIntensity,
                                onCoverageChange = vm::setCoverageExpansion,
                                onFullBodyBlurChange = vm::setFullBodyBlur,
                                onNsfwBlurChange = vm::setNsfwBlur,
                                onNsfwThresholdChange = vm::setNsfwThreshold,
                                onScanIntervalChange = vm::setScanIntervalMs,
                                onThresholdChange = vm::setConfidenceThreshold,
                                onIndicatorDotChange = vm::setShowIndicatorDot,
                                onFloatingPillChange = vm::setShowFloatingPill,
                                onPauseOnLockChange = vm::setPauseOnLockScreen,
                                audioPermissionGranted = audioGranted,
                                onRequestAudioPermission = ::requestAudioGuardPermission,
                                onFemaleVoiceGuardChange = vm::setFemaleVoiceGuard,
                                onVoiceSensitivityChange = vm::setVoiceSensitivity,
                                onVoiceFullMuteChange = vm::setVoiceFullMute,
                                onLanguageChange = vm::setLanguage,
                                onToggleProfileEnabled = vm::setProfileEnabled
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun isBatteryOptimizationIgnored(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun hasNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun hasAudioPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED
}
