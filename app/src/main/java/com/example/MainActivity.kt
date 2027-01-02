package com.example

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BubbleChart
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.AppLanguage
import com.example.core.AppStrings
import com.example.core.ThemePreference
import com.example.service.PermissionHelper
import com.example.ui.MainViewModel
import com.example.ui.screens.BubbleCustomizeScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.KothaBubbleTheme

private enum class AppTab(
    val route: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    STUDIO("studio", Icons.Rounded.Home, Icons.Outlined.Home),
    BUBBLE("bubble", Icons.Rounded.BubbleChart, Icons.Outlined.BubbleChart),
    HISTORY("history", Icons.Rounded.History, Icons.Outlined.History),
    SETTINGS("settings", Icons.Rounded.Settings, Icons.Outlined.Settings),
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themePreference) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }
            KothaBubbleTheme(
                darkTheme = darkTheme,
                isBengaliUi = settings.uiLanguage == AppLanguage.BENGALI,
            ) {
                KothaBubbleApp(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KothaBubbleApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val isBubbleRunning by viewModel.isBubbleRunning.collectAsStateWithLifecycle()
    val speechState by viewModel.speechState.collectAsStateWithLifecycle()
    val tinyAsrPackStates by viewModel.tinyAsrPackStates.collectAsStateWithLifecycle()
    val tinyAsrVadReady by viewModel.tinyAsrVadReady.collectAsStateWithLifecycle()
    val testPadText by viewModel.testPadText.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val strings = remember(settings.uiLanguage) {
        AppStrings(isBn = settings.uiLanguage == AppLanguage.BENGALI)
    }

    var currentTab by rememberSaveable { mutableStateOf(AppTab.STUDIO) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Return to Studio tab on back press from secondary tabs
    BackHandler(enabled = currentTab != AppTab.STUDIO) {
        currentTab = AppTab.STUDIO
    }

    // Refresh permissions whenever returning from Android Settings screens
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
                viewModel.refreshTinyAsrStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    var pendingActionAfterMic by remember { mutableStateOf<(() -> Unit)?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refreshPermissions()
        if (granted) {
            pendingActionAfterMic?.invoke()
        }
        pendingActionAfterMic = null
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshPermissions()
    }

    fun requestMicThen(action: () -> Unit) {
        if (PermissionHelper.hasMicrophonePermission(context)) {
            action()
        } else {
            pendingActionAfterMic = action
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun handleToggleBubble() {
        if (isBubbleRunning) {
            viewModel.stopFloatingBubble()
            return
        }
        requestMicThen {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !PermissionHelper.hasNotificationPermission(context)
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (!PermissionHelper.hasOverlayPermission(context)) {
                PermissionHelper.openOverlaySettings(context)
            } else {
                viewModel.startFloatingBubble()
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 700.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    title = {
                        Text(
                            text = when (currentTab) {
                                AppTab.STUDIO -> strings.appName
                                AppTab.BUBBLE -> strings.tabBubble
                                AppTab.HISTORY -> strings.tabHistory
                                AppTab.SETTINGS -> strings.tabSettings
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    actions = {
                        FilterChip(
                            selected = settings.uiLanguage == AppLanguage.BENGALI,
                            onClick = {
                                val next = if (settings.uiLanguage == AppLanguage.BENGALI) {
                                    AppLanguage.ENGLISH
                                } else {
                                    AppLanguage.BENGALI
                                }
                                viewModel.updateUiLanguage(next)
                            },
                            label = {
                                Text(
                                    text = if (settings.uiLanguage == AppLanguage.BENGALI) "বাংলা | EN" else "EN | বাংলা",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .testTag("header_language_toggle"),
                        )
                    },
                    modifier = Modifier.statusBarsPadding(),
                )
            },
            bottomBar = {
                if (!isExpanded) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            val label = tabLabel(tab, strings)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label,
                                    )
                                },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${tab.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (isExpanded) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            val label = tabLabel(tab, strings)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label,
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("rail_${tab.route}"),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Crossfade(
                        targetState = currentTab,
                        animationSpec = tween(durationMillis = 180),
                        label = "tab_crossfade",
                    ) { tab ->
                        when (tab) {
                            AppTab.STUDIO -> StudioScreen(
                                settings = settings,
                                strings = strings,
                                permissions = permissions,
                                tinyAsrPackStates = tinyAsrPackStates,
                                isBubbleRunning = isBubbleRunning,
                                speechState = speechState,
                                testPadText = testPadText,
                                onToggleBubble = { handleToggleBubble() },
                                onRequestMic = { requestMicThen {} },
                                onOpenOverlay = { PermissionHelper.openOverlaySettings(context) },
                                onOpenAccessibility = { PermissionHelper.openAccessibilitySettings(context) },
                                onSelectLocale = viewModel::updateSpeechLocale,
                                onSelectMode = viewModel::updateRecognitionMode,
                                onToggleAutoPunct = { viewModel.updateAutoPunctuation(!settings.autoPunctuation) },
                                onSelectDeliveryMode = viewModel::updateTextDeliveryMode,
                                onTestPadTextChange = viewModel::setTestPadText,
                                onToggleInAppMic = { requestMicThen { viewModel.toggleInAppListening() } },
                                onClearTestPad = viewModel::clearTestPad,
                                onCopyTestPad = {
                                    viewModel.copyToClipboard(testPadText, strings.copiedToast)
                                },
                                onRepunctuateTestPad = viewModel::repunctuateTestPad,
                                onOpenCustomizeTab = { currentTab = AppTab.BUBBLE },
                                onOpenSettingsTab = { currentTab = AppTab.SETTINGS },
                            )

                            AppTab.BUBBLE -> BubbleCustomizeScreen(
                                settings = settings,
                                strings = strings,
                                onSizeChange = viewModel::updateBubbleSize,
                                onOpacityChange = viewModel::updateBubbleOpacity,
                                onIconStyleSelect = viewModel::updateIconStyle,
                                onCustomIconPicked = viewModel::saveCustomIcon,
                                onClearCustomIcon = viewModel::clearCustomIcon,
                                onColorSelect = viewModel::updateBubbleColor,
                                onSnapToEdgeChange = viewModel::updateSnapToEdge,
                                onShowPillChange = viewModel::updateShowPill,
                                onVibrateChange = viewModel::updateVibrate,
                                onShowLangBadgeChange = viewModel::updateShowLangBadge,
                                onResetPosition = viewModel::resetFloatingPosition,
                            )

                            AppTab.HISTORY -> HistoryScreen(
                                history = history,
                                strings = strings,
                                onCopy = { text -> viewModel.copyToClipboard(text, strings.copiedToast) },
                                onDelete = viewModel::deleteHistoryEntry,
                                onClearAll = viewModel::clearHistory,
                            )

                            AppTab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                strings = strings,
                                permissions = permissions,
                                tinyAsrPackStates = tinyAsrPackStates,
                                tinyAsrVadReady = tinyAsrVadReady,
                                onUiLanguageChange = viewModel::updateUiLanguage,
                                onThemeChange = viewModel::updateTheme,
                                onSpeechLocaleChange = viewModel::updateSpeechLocale,
                                onModeChange = viewModel::updateRecognitionMode,
                                onSpeechEngineChange = viewModel::updateSpeechEngine,
                                onDownloadTinyAsrPack = viewModel::downloadTinyAsrPack,
                                onCancelTinyAsrDownload = viewModel::cancelTinyAsrDownload,
                                onDeleteTinyAsrPack = viewModel::deleteTinyAsrPack,
                                onAutoPunctChange = viewModel::updateAutoPunctuation,
                                onVoiceCommandsChange = viewModel::updateVoiceCommands,
                                onDeliveryModeChange = viewModel::updateTextDeliveryMode,
                                onRequestMic = { requestMicThen {} },
                                onOpenOverlay = { PermissionHelper.openOverlaySettings(context) },
                                onOpenAccessibility = { PermissionHelper.openAccessibilitySettings(context) },
                                onRequestNotification = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onOpenOfflinePacks = { PermissionHelper.openSpeechOfflinePackSettings(context) },
                                onOpenImeSettings = { PermissionHelper.openInputMethodSettings(context) },
                                onShowImePicker = { PermissionHelper.showInputMethodPicker(context) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun tabLabel(tab: AppTab, strings: AppStrings): String = when (tab) {
    AppTab.STUDIO -> strings.tabStudio
    AppTab.BUBBLE -> strings.tabBubble
    AppTab.HISTORY -> strings.tabHistory
    AppTab.SETTINGS -> strings.tabSettings
}
