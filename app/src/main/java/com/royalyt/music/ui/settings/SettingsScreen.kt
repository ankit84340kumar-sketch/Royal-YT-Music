package com.royalyt.music.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.royalyt.music.R
import com.royalyt.music.auth.BiometricAuthHelper
import com.royalyt.music.auth.BiometricAuthResult
import com.royalyt.music.data.local.AdaptiveQualityPolicy
import com.royalyt.music.data.local.AppearanceMode
import com.royalyt.music.data.local.AudioQuality
import com.royalyt.music.data.local.BackgroundPlaybackMode
import com.royalyt.music.data.local.DownloadFormatOption
import com.royalyt.music.data.local.PlayerMediaMode
import com.royalyt.music.data.local.ThemeAccentColor
import com.royalyt.music.data.repository.AppDiagnosticLogger
import com.royalyt.music.ui.components.FeedbackBugReportDialog
import com.royalyt.music.ui.state.HomeFeedCatalogs
import com.royalyt.music.ui.state.MusicUiState
import com.royalyt.music.ui.state.SettingsSubPage
import com.royalyt.music.util.DeveloperInfo
import com.royalyt.music.util.ads.AdManager
import com.royalyt.music.util.permissions.PermissionGateHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: MusicUiState,
    onBack: () -> Unit,
    onNavigatePage: (SettingsSubPage) -> Unit,
    onAppearanceChange: (AppearanceMode) -> Unit,
    onAccentColorChange: (ThemeAccentColor) -> Unit,
    onDefaultModeChange: (PlayerMediaMode) -> Unit,
    onAdaptivePolicyChange: (AdaptiveQualityPolicy) -> Unit,
    onStreamQualityChange: (AudioQuality) -> Unit = {},
    onAudioOnlyMobileChange: (Boolean) -> Unit,
    onDownloadFormatChange: (DownloadFormatOption) -> Unit,
    onDownloadWifiOnlyChange: (Boolean) -> Unit,
    onSaveToMediaStoreChange: (Boolean) -> Unit,
    onBackgroundModeChange: (BackgroundPlaybackMode) -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onSkipSilenceChange: (Boolean) -> Unit,
    onSponsorBlockChange: (Boolean) -> Unit,
    onRestrictedModeChange: (Boolean) -> Unit,
    onPauseWatchHistoryChange: (Boolean) -> Unit,
    onPauseSearchHistoryChange: (Boolean) -> Unit,
    onBiometricLockChange: (Boolean) -> Unit,
    onCleanOrphanFiles: () -> Unit,
    onClearAllOfflineDownloads: () -> Unit = {},
    onExportBackupUri: (Uri) -> Unit,
    onImportBackupUri: (Uri) -> Unit,
    onSubmitFeedback: (category: String, message: String) -> Unit,
    onShowMessage: (String) -> Unit,
    onAutoResumeAfterCallChange: (Boolean) -> Unit = {},
    onPauseOnOtherAppAudioChange: (Boolean) -> Unit = {},
    onPlayMusicDuringCallChange: (Boolean) -> Unit = {},
    onPlayDuringCallAutoStop5MinChange: (Boolean) -> Unit = {}
) {
    val activePage = uiState.settingsSubPage
    val handleBack: () -> Unit = {
        if (activePage == SettingsSubPage.HUB) {
            onBack()
        } else {
            onNavigatePage(SettingsSubPage.HUB)
        }
    }

    if (activePage == SettingsSubPage.PRIVACY_POLICY) {
        PrivacyPolicyScreen(onBack = onBack)
        return
    }
    if (activePage == SettingsSubPage.TERMS_OF_SERVICE) {
        TermsOfServiceScreen(onBack = onBack)
        return
    }

    BackHandler(onBack = handleBack)
    val context = LocalContext.current
    val activity = PermissionGateHelper.findActivity(context) as? FragmentActivity
    val adDiagnostics by AdManager.diagnostics.collectAsStateWithLifecycle()
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var showClearDownloadsWarningStep1 by remember { mutableStateOf(false) }
    var showClearDownloadsWarningStep2 by remember { mutableStateOf(false) }

    val showBackupReminder = remember(uiState.lastBackupAtMs) {
        uiState.lastBackupAtMs == 0L ||
            (System.currentTimeMillis() - uiState.lastBackupAtMs) > 7L * 86_400_000L
    }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportBackupUri(uri)
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportBackupUri(uri)
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(activePage.title, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(
                        onClick = handleBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (activePage) {
                    SettingsSubPage.HUB -> {
                        item {
                            SettingsHubRow(
                                icon = Icons.Rounded.Palette,
                                title = "Appearance",
                                subtitle = "${uiState.appearanceMode.label} • ${uiState.themeAccentColor.label}",
                                onClick = { onNavigatePage(SettingsSubPage.APPEARANCE) }
                            )
                        }
                        item {
                            SettingsHubRow(
                                icon = Icons.Rounded.GraphicEq,
                                title = "Playback & Audio",
                                subtitle = "${uiState.defaultPlayerMode.label} • ${uiState.backgroundPlaybackMode.label}",
                                onClick = { onNavigatePage(SettingsSubPage.PLAYBACK) }
                            )
                        }
                        item {
                            SettingsHubRow(
                                icon = Icons.Rounded.Equalizer,
                                title = "Advanced Audio",
                                subtitle = "Skip Silence • SponsorBlock • Crossfade",
                                onClick = { onNavigatePage(SettingsSubPage.ADVANCED_AUDIO) }
                            )
                        }
                        item {
                            SettingsHubRow(
                                icon = Icons.Rounded.DownloadDone,
                                title = "Downloads & Storage",
                                subtitle = "${uiState.downloadFormat.badge} • ${HomeFeedCatalogs.formatBytes(uiState.totalDeviceStorageBytes)}",
                                onClick = { onNavigatePage(SettingsSubPage.DOWNLOADS_STORAGE) }
                            )
                        }
                        item {
                            SettingsHubRow(
                                icon = Icons.Rounded.Security,
                                title = "Account & Preferences",
                                subtitle = "History controls, Restricted mode & App lock",
                                onClick = { onNavigatePage(SettingsSubPage.ACCOUNT_PREFS) }
                            )
                        }
                        item {
                            SettingsHubRow(
                                icon = Icons.Rounded.SaveAlt,
                                title = "Backup & Restore",
                                subtitle = "Export or import your local library JSON",
                                onClick = { onNavigatePage(SettingsSubPage.BACKUP) }
                            )
                        }
                        item {
                            SettingsHubRow(
                                icon = Icons.Rounded.PrivacyTip,
                                title = "Privacy Policy",
                                subtitle = "Ad-free local storage & permissions explained",
                                onClick = { onNavigatePage(SettingsSubPage.PRIVACY_POLICY) }
                            )
                        }
                        item {
                            SettingsHubRow(
                                icon = Icons.Rounded.Gavel,
                                title = "Terms of Service",
                                subtitle = "User agreement & content safety policy",
                                onClick = { onNavigatePage(SettingsSubPage.TERMS_OF_SERVICE) }
                            )
                        }
                        item {
                            SettingsHubRow(
                                icon = Icons.Rounded.Info,
                                title = "About Royal YT Music",
                                subtitle = "Developer info, feedback & website",
                                onClick = { onNavigatePage(SettingsSubPage.ABOUT) }
                            )
                        }
                    }

                    SettingsSubPage.APPEARANCE -> {
                        item {
                            SettingsSectionCard(title = "Theme Mode") {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(AppearanceMode.entries) { mode ->
                                        FilterChip(
                                            selected = uiState.appearanceMode == mode,
                                            onClick = { onAppearanceChange(mode) },
                                            modifier = Modifier.height(48.dp),
                                            label = { Text(mode.label) }
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            SettingsSectionCard(title = "Accent Color") {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(ThemeAccentColor.entries) { accent ->
                                        FilterChip(
                                            selected = uiState.themeAccentColor == accent,
                                            onClick = { onAccentColorChange(accent) },
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("accent_chip_${accent.id}"),
                                            label = { Text(accent.label) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SettingsSubPage.PLAYBACK -> {
                        item {
                            SettingsSectionCard(title = "Player Defaults") {
                                Text("Default Media Mode", style = MaterialTheme.typography.titleSmall)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(PlayerMediaMode.entries) { mode ->
                                        FilterChip(
                                            selected = uiState.defaultPlayerMode == mode,
                                            onClick = { onDefaultModeChange(mode) },
                                            modifier = Modifier.height(48.dp),
                                            label = { Text(mode.label) }
                                        )
                                    }
                                }
                                Text("Background Playback", style = MaterialTheme.typography.titleSmall)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(BackgroundPlaybackMode.entries) { mode ->
                                        FilterChip(
                                            selected = uiState.backgroundPlaybackMode == mode,
                                            onClick = { onBackgroundModeChange(mode) },
                                            modifier = Modifier.height(48.dp),
                                            label = { Text(mode.label) }
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            SettingsSectionCard(title = "Audio Focus & Calls") {
                                SettingsSwitchRow(
                                    title = "Auto-resume after call",
                                    subtitle = "Resume playback after a call ends only if music was playing before",
                                    checked = uiState.autoResumeAfterCall,
                                    onCheckedChange = onAutoResumeAfterCallChange
                                )
                                SettingsSwitchRow(
                                    title = "Pause when another app plays audio",
                                    subtitle = "Keep one audio source active at a time (YouTube, Spotify, Reels)",
                                    checked = uiState.pauseOnOtherAppAudio,
                                    onCheckedChange = onPauseOnOtherAppAudioChange
                                )
                                SettingsSwitchRow(
                                    title = "Play Music During Voice Call",
                                    subtitle = "Allow manual force-play during calls instead of auto-pausing",
                                    checked = uiState.playMusicDuringCall,
                                    onCheckedChange = onPlayMusicDuringCallChange
                                )
                                Text(
                                    text = "Note: Standard Android restricts direct speaker-to-mic injection on normal calls, so the caller only hears ambient audio if speakerphone is active.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                if (uiState.playMusicDuringCall) {
                                    SettingsSwitchRow(
                                        title = "5-minute auto-stop timer during call",
                                        subtitle = "Automatically stop playback after 5 minutes while force-playing on a call",
                                        checked = uiState.playDuringCallAutoStop5Min,
                                        onCheckedChange = onPlayDuringCallAutoStop5MinChange
                                    )
                                }
                            }
                        }
                        item {
                            SettingsSectionCard(title = "Streaming & Data Saver") {
                                Text("Audio Streaming Quality", style = MaterialTheme.typography.titleSmall)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(
                                        listOf(
                                            AudioQuality.DATA_SAVER to "Data Saver (64–96 kbps)",
                                            AudioQuality.STANDARD_MP3 to "Normal (128 kbps)",
                                            AudioQuality.HIGH_QUALITY to "High (Best Opus/AAC)"
                                        )
                                    ) { (quality, chipLabel) ->
                                        val isSelected = when (quality) {
                                            AudioQuality.DATA_SAVER -> uiState.adaptiveQualityPolicy == AdaptiveQualityPolicy.ALWAYS_DATA_SAVER
                                            AudioQuality.STANDARD_MP3 -> uiState.adaptiveQualityPolicy == AdaptiveQualityPolicy.AUTO_ADAPTIVE
                                            AudioQuality.HIGH_QUALITY -> uiState.adaptiveQualityPolicy == AdaptiveQualityPolicy.ALWAYS_HIGH_QUALITY
                                        }
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = { onStreamQualityChange(quality) },
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("settings_stream_quality_${quality.name.lowercase()}"),
                                            label = { Text(chipLabel) }
                                        )
                                    }
                                }
                                AdaptiveQualityPolicy.entries.forEach { policy ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onAdaptivePolicyChange(policy) }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = uiState.adaptiveQualityPolicy == policy,
                                            onClick = { onAdaptivePolicyChange(policy) }
                                        )
                                        Column {
                                            Text(policy.label, style = MaterialTheme.typography.titleSmall)
                                            Text(policy.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                SettingsSwitchRow(
                                    title = "Audio-Only on Mobile Data",
                                    subtitle = "Prefer lightweight audio streams when off Wi-Fi",
                                    checked = uiState.audioOnlyOnMobileData,
                                    onCheckedChange = onAudioOnlyMobileChange
                                )
                            }
                        }
                    }

                    SettingsSubPage.ADVANCED_AUDIO -> {
                        item {
                            SettingsSectionCard(title = "Smart Audio Processing") {
                                Text("Crossfade: ${uiState.crossfadeSeconds}s", style = MaterialTheme.typography.titleSmall)
                                Slider(
                                    value = uiState.crossfadeSeconds.toFloat(),
                                    onValueChange = { onCrossfadeChange(it.toInt()) },
                                    valueRange = 0f..12f,
                                    steps = 11
                                )
                                SettingsSwitchRow(
                                    title = "Skip Silence",
                                    subtitle = "Automatically skip silent gaps in podcasts and talks",
                                    checked = uiState.skipSilenceEnabled,
                                    onCheckedChange = onSkipSilenceChange
                                )
                                SettingsSwitchRow(
                                    title = "SponsorBlock Auto-Skip",
                                    subtitle = "Automatically skip sponsors, intros & promos",
                                    checked = uiState.sponsorBlockEnabled,
                                    onCheckedChange = onSponsorBlockChange
                                )
                            }
                        }
                    }

                    SettingsSubPage.DOWNLOADS_STORAGE -> {
                        item {
                            SettingsSectionCard(title = "Offline Downloads & Storage") {
                                Text("Default Download Quality", style = MaterialTheme.typography.titleSmall)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(
                                        listOf(
                                            DownloadFormatOption.MP3_HIGH_160,
                                            DownloadFormatOption.MP3_ULTRA_320,
                                            DownloadFormatOption.MP3_SAVER_64,
                                            DownloadFormatOption.MP4_720P,
                                            DownloadFormatOption.MP4_360P
                                        )
                                    ) { opt ->
                                        FilterChip(
                                            selected = uiState.downloadFormat == opt,
                                            onClick = { onDownloadFormatChange(opt) },
                                            modifier = Modifier.height(48.dp),
                                            label = { Text(opt.badge) }
                                        )
                                    }
                                }
                                SettingsSwitchRow(
                                    title = "Download Over Wi-Fi Only",
                                    subtitle = "Pause active downloads on cellular data",
                                    checked = uiState.downloadOverWifiOnly,
                                    onCheckedChange = onDownloadWifiOnlyChange
                                )
                                SettingsSwitchRow(
                                    title = "Save Copies to Music/Movies Folder",
                                    subtitle = "Make downloads visible in device media gallery",
                                    checked = uiState.alsoSaveToMediaStore,
                                    onCheckedChange = onSaveToMediaStoreChange
                                )
                                val maxBytes = com.royalyt.music.data.repository.LocalMediaDownloadEngine.MAX_OFFLINE_STORAGE_BYTES
                                val usedBytes = uiState.totalDeviceStorageBytes.coerceAtLeast(0L)
                                val usageRatio = (usedBytes.toDouble() / maxBytes.toDouble()).toFloat().coerceIn(0f, 1f)
                                val usedLabel = HomeFeedCatalogs.formatStorageBytesExact(usedBytes)
                                val usageBarColor = when {
                                    usageRatio >= 0.97f -> Color(0xFFEF4444) // Red near/at full
                                    usageRatio >= 0.90f -> Color(0xFFF59E0B) // Amber above 90% (9 GB)
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Offline Storage",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "$usedLabel / 10 GB",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (usageRatio >= 0.90f) usageBarColor else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { usageRatio },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(10.dp)
                                            .testTag("offline_storage_progress_bar"),
                                        color = usageBarColor,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                        strokeCap = StrokeCap.Round
                                    )
                                    if (usageRatio >= 0.90f) {
                                        Text(
                                            text = "Storage is over 90% full (${String.format(java.util.Locale.US, "%.0f", usageRatio * 100f)}%). Free space before downloading large videos.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = usageBarColor
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "App Cache: ${HomeFeedCatalogs.formatStorageBytesExact(uiState.appCacheSizeBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        OutlinedButton(
                                            onClick = onCleanOrphanFiles,
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Clean Cache")
                                        }
                                    }
                                    Button(
                                        onClick = { showClearDownloadsWarningStep1 = true },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFFD32F2F),
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("clear_all_offline_downloads_button")
                                    ) {
                                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Clear")
                                    }
                                }
                            }
                        }
                    }

                    SettingsSubPage.ACCOUNT_PREFS -> {
                        item {
                            SettingsSectionCard(title = "History & Safety Controls") {
                                SettingsSwitchRow(
                                    title = "Restricted Safety Mode",
                                    subtitle = "Filter mature or age-restricted titles across search & feed",
                                    checked = uiState.restrictedMode,
                                    onCheckedChange = onRestrictedModeChange
                                )
                                SettingsSwitchRow(
                                    title = "Pause Watch History",
                                    subtitle = "Stop saving played songs to local history",
                                    checked = uiState.pauseWatchHistory,
                                    onCheckedChange = onPauseWatchHistoryChange
                                )
                                SettingsSwitchRow(
                                    title = "Pause Search History",
                                    subtitle = "Stop saving search queries locally",
                                    checked = uiState.pauseSearchHistory,
                                    onCheckedChange = onPauseSearchHistoryChange
                                )
                                SettingsSwitchRow(
                                    title = "Biometric App Lock",
                                    subtitle = "Require fingerprint, face, or device PIN on launch",
                                    checked = uiState.biometricLockEnabled,
                                    onCheckedChange = { enable ->
                                        if (!enable) {
                                            onBiometricLockChange(false)
                                        } else if (activity != null) {
                                            BiometricAuthHelper.authenticate(
                                                activity = activity,
                                                title = "Enable App Lock",
                                                subtitle = "Confirm device security to turn on App Lock"
                                            ) { result ->
                                                if (result is BiometricAuthResult.Success) {
                                                    onBiometricLockChange(true)
                                                } else {
                                                    onShowMessage("Biometric verification required")
                                                }
                                            }
                                        }
                                    }
                                )
                                Text(
                                    text = "Delete entries individually inside Search History or Library → History (no bulk wipe buttons).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!PermissionGateHelper.isIgnoringBatteryOptimizations(context)) {
                                    OutlinedButton(
                                        onClick = { PermissionGateHelper.requestIgnoreBatteryOptimizations(context) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                    ) {
                                        Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Allow Unrestricted Background Playback")
                                    }
                                }
                            }
                        }
                    }

                    SettingsSubPage.BACKUP -> {
                        item {
                            SettingsSectionCard(title = "Backup & Restore") {
                                if (showBackupReminder) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = if (uiState.lastBackupAtMs == 0L) {
                                                "Reminder: Export a local backup to protect your playlists & history."
                                            } else {
                                                "Reminder: Your last backup was over 7 days ago."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "Export your playlists, liked tracks, Saved videos, history, and preferences to a JSON file or restore anytime.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            exportBackupLauncher.launch("royal_yt_music_backup_${System.currentTimeMillis() / 1000L}.json")
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("export_library_backup_button")
                                    ) {
                                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Export")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("import_library_backup_button")
                                    ) {
                                        Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Restore")
                                    }
                                }
                            }
                        }
                    }

                    SettingsSubPage.ABOUT -> {
                        item {
                            SettingsSectionCard(title = "About Royal YT Music") {
                                Text(
                                    text = "${stringResource(R.string.app_name)} • v6.0",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "100% Native Jetpack Compose & Media3 ExoPlayer (Zero WebView • Ad-Free • 120Hz Adaptive).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Developer: ${DeveloperInfo.DEVELOPER_NAME}\nWebsite: ${DeveloperInfo.DEVELOPER_WEBSITE}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onNavigatePage(SettingsSubPage.PRIVACY_POLICY) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("settings_privacy_policy_button")
                                    ) {
                                        Icon(Icons.Rounded.PrivacyTip, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Privacy")
                                    }
                                    OutlinedButton(
                                        onClick = { onNavigatePage(SettingsSubPage.TERMS_OF_SERVICE) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("settings_terms_button")
                                    ) {
                                        Icon(Icons.Rounded.Gavel, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Terms")
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Start.io Ad Diagnostics",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "SDK Init: ${adDiagnostics.sdkInitialized} • TestMode: ${adDiagnostics.testModeEnabled}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "Banner (reqs=${adDiagnostics.bannerRequests}): ${adDiagnostics.bannerLastResult}\n" +
                                                "Home Native (reqs=${adDiagnostics.homeNativeRequests}): ${adDiagnostics.homeNativeLastResult}\n" +
                                                "Search Native (reqs=${adDiagnostics.searchNativeRequests}): ${adDiagnostics.searchNativeLastResult}\n" +
                                                "Interstitial (reqs=${adDiagnostics.interstitialRequests}): ${adDiagnostics.interstitialLastResult}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        val report = AppDiagnosticLogger.buildCopyableReport()
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Royal YT Music Error Log", report))
                                        onShowMessage("Error log copied to clipboard")
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("settings_copy_error_log_button")
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy Error Log")
                                }
                                OutlinedButton(
                                    onClick = { showFeedbackDialog = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("settings_feedback_button")
                                ) {
                                    Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Send Feedback / Report Bug")
                                }
                                Button(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(DeveloperInfo.DEVELOPER_WEBSITE))
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }.onFailure {
                                            onShowMessage("No browser app available to open website")
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("open_developer_website_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Open Website")
                                }
                            }
                        }
                    }

                    SettingsSubPage.PRIVACY_POLICY, SettingsSubPage.TERMS_OF_SERVICE -> {}
                }
            }
        }
    }

    if (showClearDownloadsWarningStep1) {
        AlertDialog(
            onDismissRequest = { showClearDownloadsWarningStep1 = false },
            title = { Text("Clear All Offline Downloads?") },
            text = {
                Text("This will permanently remove all downloaded songs and videos from your device storage. Are you sure you want to continue?")
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearDownloadsWarningStep1 = false },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDownloadsWarningStep1 = false
                        showClearDownloadsWarningStep2 = true
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("clear_downloads_dialog1_ok")
                ) {
                    Text("OK", color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showClearDownloadsWarningStep2) {
        AlertDialog(
            onDismissRequest = { showClearDownloadsWarningStep2 = false },
            title = { Text("Final Confirmation") },
            text = {
                Text("Your offline download storage will be wiped to 0 B / 10 GB. This action cannot be undone. Proceed?")
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearDownloadsWarningStep2 = false },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDownloadsWarningStep2 = false
                        onClearAllOfflineDownloads()
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("clear_downloads_dialog2_ok")
                ) {
                    Text("OK", color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showFeedbackDialog) {
        FeedbackBugReportDialog(
            onDismiss = { showFeedbackDialog = false },
            onSubmit = onSubmitFeedback
        )
    }
}
