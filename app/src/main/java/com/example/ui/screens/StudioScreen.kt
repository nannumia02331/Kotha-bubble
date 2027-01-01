package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.AppStrings
import com.example.core.BubbleSettings
import com.example.core.PackDownloadState
import com.example.core.RecognitionMode
import com.example.core.SpeechEngine
import com.example.core.SpeechLocale
import com.example.core.SpeechUiState
import com.example.core.TextDeliveryMode
import com.example.core.TinyAsrPack
import com.example.ui.PermissionSnapshot
import com.example.ui.components.BubblePreviewStage
import com.example.ui.components.WaveformBars
import com.example.ui.theme.HeroTealDeep
import com.example.ui.theme.SuccessGreen

@Composable
fun StudioScreen(
    settings: BubbleSettings,
    strings: AppStrings,
    permissions: PermissionSnapshot,
    tinyAsrPackStates: Map<TinyAsrPack, PackDownloadState>,
    isBubbleRunning: Boolean,
    speechState: SpeechUiState,
    testPadText: String,
    onToggleBubble: () -> Unit,
    onRequestMic: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onSelectLocale: (SpeechLocale) -> Unit,
    onSelectMode: (RecognitionMode) -> Unit,
    onToggleAutoPunct: () -> Unit,
    onSelectDeliveryMode: (TextDeliveryMode) -> Unit,
    onTestPadTextChange: (String) -> Unit,
    onToggleInAppMic: () -> Unit,
    onClearTestPad: () -> Unit,
    onCopyTestPad: () -> Unit,
    onRepunctuateTestPad: () -> Unit,
    onOpenCustomizeTab: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isListening = speechState is SpeechUiState.Listening || speechState is SpeechUiState.Starting
    val rmsDb = (speechState as? SpeechUiState.Listening)?.rmsDb ?: 0f
    val partialText = (speechState as? SpeechUiState.Listening)?.partialText.orEmpty()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 1. Hero Activation Card with Generated Acoustic Wave Art
        item {
            HeroActivationCard(
                strings = strings,
                isBubbleRunning = isBubbleRunning,
                settings = settings,
                onToggleBubble = onToggleBubble,
                onOpenCustomizeTab = onOpenCustomizeTab,
                modifier = Modifier.widthIn(max = 640.dp),
            )
        }

        // 2. Permission Readiness Strip
        item {
            PermissionReadinessRow(
                strings = strings,
                permissions = permissions,
                onRequestMic = onRequestMic,
                onOpenOverlay = onOpenOverlay,
                onOpenAccessibility = onOpenAccessibility,
                modifier = Modifier.widthIn(max = 640.dp),
            )
        }

        // 3. Quick Controls: Language + Offline/Online + Auto Punctuation + Text Delivery Mode
        item {
            val activePack = TinyAsrPack.forLocale(settings.speechLocale)
            val isActivePackReady = tinyAsrPackStates[activePack] is PackDownloadState.Ready
            QuickSpeechControls(
                settings = settings,
                strings = strings,
                accessibilityEnabled = permissions.accessibilityEnabled,
                tinyAsrPackReady = isActivePackReady,
                onSelectLocale = onSelectLocale,
                onSelectMode = onSelectMode,
                onToggleAutoPunct = onToggleAutoPunct,
                onSelectDeliveryMode = onSelectDeliveryMode,
                onOpenAccessibility = onOpenAccessibility,
                onOpenSettingsTab = onOpenSettingsTab,
                modifier = Modifier.widthIn(max = 640.dp),
            )
        }

        // 4. Built-in Live Voice Typing Test Pad
        item {
            VoiceTestPadCard(
                strings = strings,
                settings = settings,
                text = testPadText,
                partialText = partialText,
                isListening = isListening,
                isProcessing = speechState is SpeechUiState.Processing,
                rmsDb = rmsDb,
                onTextChange = onTestPadTextChange,
                onToggleMic = onToggleInAppMic,
                onClear = onClearTestPad,
                onCopy = onCopyTestPad,
                onRepunctuate = onRepunctuateTestPad,
                modifier = Modifier.widthIn(max = 640.dp),
            )
        }

        // 5. Interactive Draggable Bubble Preview
        item {
            BubblePreviewStage(
                settings = settings,
                strings = strings,
                modifier = Modifier.widthIn(max = 640.dp),
            )
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun HeroActivationCard(
    strings: AppStrings,
    isBubbleRunning: Boolean,
    settings: BubbleSettings,
    onToggleBubble: () -> Unit,
    onOpenCustomizeTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_hero_voice_studio_1798770632282)
    } else {
        null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = HeroTealDeep,
        shadowElevation = 4.dp,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            AsyncImage(
                model = R.drawable.img_hero_voice_studio_1798770632282,
                contentDescription = strings.appName,
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(26.dp)),
            )

            // Subtle dark teal scrim for crystal-clear foreground contrast
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                HeroTealDeep.copy(alpha = 0.72f),
                                HeroTealDeep.copy(alpha = 0.88f),
                            ),
                        ),
                    ),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Status pill
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.Black.copy(alpha = 0.34f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (isBubbleRunning) Color(0xFF4ADE80) else Color(0xFFFFA726)),
                        )
                        Text(
                            text = if (isBubbleRunning) strings.bubbleActive else strings.bubbleInactive,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    // Active locale/mode badge
                    Text(
                        text = "${settings.speechLocale.shortBadge} · ${
                            when (settings.recognitionMode) {
                                RecognitionMode.OFFLINE -> if (strings.isBn) "অফলাইন" else "OFFLINE"
                                RecognitionMode.ONLINE -> if (strings.isBn) "অনলাইন" else "ONLINE"
                                RecognitionMode.AUTO -> if (strings.isBn) "অটো" else "AUTO"
                            }
                        }",
                        color = Color(0xFFB2DFDB),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                    )
                    Text(
                        text = strings.appTagline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFE0F2F1),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onToggleBubble,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("toggle_bubble_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isBubbleRunning) Color(0xFFFF6B4A) else Color(0xFF26A69A),
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = if (isBubbleRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isBubbleRunning) strings.stopBubble else strings.startBubble,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    FilledTonalButton(
                        onClick = onOpenCustomizeTab,
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("customize_quick_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color.White.copy(alpha = 0.16f),
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(
                            text = strings.tabBubble,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionReadinessRow(
    strings: AppStrings,
    permissions: PermissionSnapshot,
    onRequestMic: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PermissionPillCard(
            title = strings.permissionMic,
            icon = Icons.Rounded.Mic,
            granted = permissions.micGranted,
            statusText = if (permissions.micGranted) strings.granted else strings.needed,
            onClick = onRequestMic,
            modifier = Modifier
                .weight(1f)
                .testTag("perm_mic_card"),
        )
        PermissionPillCard(
            title = strings.t("ওভারলে", "Overlay"),
            icon = Icons.Rounded.Layers,
            granted = permissions.overlayGranted,
            statusText = if (permissions.overlayGranted) strings.granted else strings.needed,
            onClick = onOpenOverlay,
            modifier = Modifier
                .weight(1f)
                .testTag("perm_overlay_card"),
        )
        PermissionPillCard(
            title = strings.t("অটো-টাইপ", "Auto-Type"),
            icon = Icons.Rounded.AccessibilityNew,
            granted = permissions.accessibilityEnabled,
            statusText = if (permissions.accessibilityEnabled) strings.granted else strings.optional,
            onClick = onOpenAccessibility,
            modifier = Modifier
                .weight(1f)
                .testTag("perm_accessibility_card"),
        )
    }
}

@Composable
private fun PermissionPillCard(
    title: String,
    icon: ImageVector,
    granted: Boolean,
    statusText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (granted) SuccessGreen.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (granted) SuccessGreen else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp),
                )
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = if (granted) SuccessGreen else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QuickSpeechControls(
    settings: BubbleSettings,
    strings: AppStrings,
    accessibilityEnabled: Boolean,
    tinyAsrPackReady: Boolean,
    onSelectLocale: (SpeechLocale) -> Unit,
    onSelectMode: (RecognitionMode) -> Unit,
    onToggleAutoPunct: () -> Unit,
    onSelectDeliveryMode: (TextDeliveryMode) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Language selector row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpeechLocale.entries.forEach { locale ->
                    FilterChip(
                        selected = settings.speechLocale == locale,
                        onClick = { onSelectLocale(locale) },
                        label = {
                            Text(
                                text = if (strings.isBn) locale.displayNameBn else locale.displayNameEn,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.testTag("locale_chip_${locale.tag}"),
                    )
                }
            }

            // Offline / Online / Auto + Auto Punctuation row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RecognitionMode.entries.forEach { mode ->
                    val icon = when (mode) {
                        RecognitionMode.AUTO -> Icons.Rounded.Sync
                        RecognitionMode.OFFLINE -> Icons.Rounded.CloudOff
                        RecognitionMode.ONLINE -> Icons.Rounded.CloudDone
                    }
                    FilterChip(
                        selected = settings.recognitionMode == mode,
                        onClick = { onSelectMode(mode) },
                        leadingIcon = {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                text = if (strings.isBn) mode.labelBn else mode.labelEn,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.testTag("mode_chip_${mode.key}"),
                    )
                }

                FilterChip(
                    selected = settings.autoPunctuation,
                    onClick = onToggleAutoPunct,
                    leadingIcon = {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text(if (strings.isBn) "অটো যতিচিহ্ন" else "Auto । ? .") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    modifier = Modifier.testTag("auto_punct_chip"),
                )
            }

            // Direct input vs Copy control row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextDeliveryMode.entries.forEach { mode ->
                    val icon = when (mode) {
                        TextDeliveryMode.DIRECT_ONLY -> Icons.Rounded.AccessibilityNew
                        TextDeliveryMode.DIRECT_WITH_FALLBACK -> Icons.Rounded.Sync
                        TextDeliveryMode.CLIPBOARD_ONLY -> Icons.Rounded.ContentCopy
                    }
                    FilterChip(
                        selected = settings.textDeliveryMode == mode,
                        onClick = { onSelectDeliveryMode(mode) },
                        leadingIcon = {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                text = if (strings.isBn) mode.shortBn else mode.shortEn,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.testTag("delivery_chip_${mode.key}"),
                    )
                }
            }

            AnimatedVisibility(visible = settings.textDeliveryMode == TextDeliveryMode.DIRECT_ONLY && !accessibilityEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))
                        .clickable(onClick = onOpenAccessibility)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccessibilityNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = strings.directOnlyEnableHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = strings.grant,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }

            val needsTinyDownload = !tinyAsrPackReady && (
                settings.speechEngine == SpeechEngine.TINY_ASR ||
                    settings.recognitionMode == RecognitionMode.OFFLINE
                )
            AnimatedVisibility(visible = needsTinyDownload) {
                val activePack = TinyAsrPack.forLocale(settings.speechLocale)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                        .clickable(onClick = onOpenSettingsTab)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (strings.isBn) {
                            "${activePack.labelBn} ডাউনলোড করে ১০০% অফলাইন টাইপিং চালু করুন"
                        } else {
                            "Download ${activePack.labelEn} for 100% offline typing"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = strings.downloadLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceTestPadCard(
    strings: AppStrings,
    settings: BubbleSettings,
    text: String,
    partialText: String,
    isListening: Boolean,
    isProcessing: Boolean,
    rmsDb: Float,
    onTextChange: (String) -> Unit,
    onToggleMic: () -> Unit,
    onClear: () -> Unit,
    onCopy: () -> Unit,
    onRepunctuate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isListening) 1.5.dp else 1.dp,
            color = if (isListening) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.testPadTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = strings.testPadHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Primary Mic Trigger Button (>= 48dp touch target)
                Surface(
                    onClick = onToggleMic,
                    shape = CircleShape,
                    color = if (isListening) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("in_app_mic_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (isListening) strings.stopBubble else strings.tapToSpeak,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isListening || isProcessing || partialText.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    WaveformBars(
                        rmsDb = rmsDb,
                        isListening = isListening,
                        color = if (isListening) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = when {
                            partialText.isNotBlank() -> partialText
                            isProcessing -> strings.processingSpeech
                            else -> strings.listeningNow
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                placeholder = {
                    Text(
                        text = if (settings.speechLocale.isBengali) {
                            "উদাহরণ: আমি ভালো আছি কিন্তু তুমি কেমন আছো"
                        } else {
                            "Example: hello how are you today"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("test_pad_textfield"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onRepunctuate,
                    enabled = text.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("repunctuate_button"),
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.repunctuate, style = MaterialTheme.typography.labelMedium)
                }

                Spacer(modifier = Modifier.weight(1f))

                IconButton(
                    onClick = onCopy,
                    enabled = text.isNotBlank(),
                    modifier = Modifier.testTag("copy_test_pad_button"),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copyText)
                }

                IconButton(
                    onClick = onClear,
                    enabled = text.isNotBlank(),
                    modifier = Modifier.testTag("clear_test_pad_button"),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.clearText)
                }
            }
        }
    }
}
