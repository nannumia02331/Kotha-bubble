package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.AppLanguage
import com.example.core.AppStrings
import com.example.core.AutoPunctuator
import com.example.core.BubbleSettings
import com.example.core.RecognitionMode
import com.example.core.SpeechLocale
import com.example.core.ThemePreference
import com.example.ui.PermissionSnapshot
import com.example.ui.theme.SuccessGreen

@Composable
fun SettingsScreen(
    settings: BubbleSettings,
    strings: AppStrings,
    permissions: PermissionSnapshot,
    onUiLanguageChange: (AppLanguage) -> Unit,
    onThemeChange: (ThemePreference) -> Unit,
    onSpeechLocaleChange: (SpeechLocale) -> Unit,
    onModeChange: (RecognitionMode) -> Unit,
    onAutoPunctChange: (Boolean) -> Unit,
    onVoiceCommandsChange: (Boolean) -> Unit,
    onAutoCopyChange: (Boolean) -> Unit,
    onRequestMic: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenOfflinePacks: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCommandSheet by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // App Language & Theme
        item {
            SettingsCard(
                title = "${strings.appLanguageTitle} & ${strings.themeTitle}",
                modifier = Modifier.widthIn(max = 640.dp),
            ) {
                Text(
                    text = strings.appLanguageTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.uiLanguage == lang,
                            onClick = { onUiLanguageChange(lang) },
                            label = { Text(if (lang == AppLanguage.BENGALI) "বাংলা" else "English") },
                            modifier = Modifier.testTag("ui_lang_${lang.code}"),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = strings.themeTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemePreference.entries.forEach { pref ->
                        val label = when (pref) {
                            ThemePreference.SYSTEM -> strings.themeSystem
                            ThemePreference.LIGHT -> strings.themeLight
                            ThemePreference.DARK -> strings.themeDark
                        }
                        FilterChip(
                            selected = settings.themePreference == pref,
                            onClick = { onThemeChange(pref) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("theme_${pref.key}"),
                        )
                    }
                }
            }
        }

        // Permissions & System Setup
        item {
            SettingsCard(
                title = strings.permissionsSectionTitle,
                modifier = Modifier.widthIn(max = 640.dp),
            ) {
                PermissionRow(
                    icon = Icons.Rounded.Mic,
                    title = strings.permissionMic,
                    granted = permissions.micGranted,
                    strings = strings,
                    onClick = onRequestMic,
                    testTag = "settings_perm_mic",
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    icon = Icons.Rounded.Layers,
                    title = strings.permissionOverlay,
                    granted = permissions.overlayGranted,
                    strings = strings,
                    onClick = onOpenOverlay,
                    testTag = "settings_perm_overlay",
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    icon = Icons.Rounded.AccessibilityNew,
                    title = strings.permissionAccessibility,
                    granted = permissions.accessibilityEnabled,
                    strings = strings,
                    onClick = onOpenAccessibility,
                    testTag = "settings_perm_accessibility",
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    icon = Icons.Rounded.Notifications,
                    title = strings.permissionNotification,
                    granted = permissions.notificationGranted,
                    strings = strings,
                    onClick = onRequestNotification,
                    testTag = "settings_perm_notif",
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                ) {
                    Text(
                        text = strings.accessibilityInfo,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        // Speech Engine (Offline & Online) + Locale
        item {
            SettingsCard(
                title = strings.engineModeTitle,
                modifier = Modifier.widthIn(max = 640.dp),
            ) {
                RecognitionMode.entries.forEach { mode ->
                    val selected = settings.recognitionMode == mode
                    val icon = when (mode) {
                        RecognitionMode.AUTO -> Icons.Rounded.Sync
                        RecognitionMode.OFFLINE -> Icons.Rounded.CloudOff
                        RecognitionMode.ONLINE -> Icons.Rounded.CloudDone
                    }
                    Surface(
                        onClick = { onModeChange(mode) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_mode_${mode.key}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (strings.isBn) mode.labelBn else mode.labelEn,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (strings.isBn) mode.descBn else mode.descEn,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                // On-device offline readiness indicator
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (permissions.onDeviceAvailable) SuccessGreen.copy(alpha = 0.12f)
                            else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (permissions.onDeviceAvailable) strings.onDeviceAvailable else strings.onDeviceMissing,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (permissions.onDeviceAvailable) SuccessGreen else MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedButton(
                    onClick = onOpenOfflinePacks,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_offline_packs_button"),
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.openSpeechSettings)
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    text = strings.speechLocaleTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpeechLocale.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { locale ->
                                FilterChip(
                                    selected = settings.speechLocale == locale,
                                    onClick = { onSpeechLocaleChange(locale) },
                                    label = {
                                        Text(
                                            text = if (strings.isBn) locale.displayNameBn else locale.displayNameEn,
                                            maxLines = 1,
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_locale_${locale.tag}"),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Auto Punctuation & Spoken Commands
        item {
            SettingsCard(
                title = strings.punctuationTitle,
                modifier = Modifier.widthIn(max = 640.dp),
            ) {
                SwitchRow(
                    title = strings.autoPunctToggle,
                    subtitle = strings.autoPunctDesc,
                    checked = settings.autoPunctuation,
                    onCheckedChange = onAutoPunctChange,
                    testTag = "switch_auto_punct",
                )
                SwitchRow(
                    title = strings.voiceCommandToggle,
                    subtitle = strings.voiceCommandDesc,
                    checked = settings.voicePunctuationCommands,
                    onCheckedChange = onVoiceCommandsChange,
                    testTag = "switch_voice_commands",
                )
                SwitchRow(
                    title = strings.autoCopyToggle,
                    subtitle = strings.autoCopyDesc,
                    checked = settings.autoCopyClipboard,
                    onCheckedChange = onAutoCopyChange,
                    testTag = "switch_auto_copy",
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showCommandSheet = !showCommandSheet }
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = strings.commandSheetTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Icon(
                        imageVector = if (showCommandSheet) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                    )
                }

                AnimatedVisibility(visible = showCommandSheet) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val examples = if (strings.isBn) AutoPunctuator.commandExamplesBn else AutoPunctuator.commandExamplesEn
                        examples.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { (spoken, symbol) ->
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(spoken, style = MaterialTheme.typography.bodySmall)
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer)
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = symbol,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    granted: Boolean,
    strings: AppStrings,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (granted) SuccessGreen else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (granted) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                Text(strings.granted, style = MaterialTheme.typography.labelMedium, color = SuccessGreen)
            }
        } else {
            Button(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag(testTag),
            ) {
                Text(strings.grant, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
