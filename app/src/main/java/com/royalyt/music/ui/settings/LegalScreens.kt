package com.royalyt.music.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

import com.royalyt.music.util.DeveloperInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyPolicyScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    Surface(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("Privacy Policy", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("privacy_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    LegalHeroCard(
                        icon = Icons.Rounded.PrivacyTip,
                        title = "Ad-Free Royal YT Music",
                        subtitle = "Last Updated: 2026 • Developer: ${DeveloperInfo.DEVELOPER_NAME}"
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "1. Local-First Storage",
                        body = "Your Watch History, Search History, Likes, Shares, Comments, Playlists, Subscriptions, and Downloads are stored locally on your device by default — even without signing in. No account or email login is ever forced."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "2. Local Device Media Access",
                        body = "On-device MP4 videos and MP3/M4A audio files are scanned only after you grant device media permission. Scanned files stay strictly on your phone and are never uploaded to any server."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "3. Zero Ads & Zero Tracking SDKs",
                        body = "Royal YT Music contains zero ads and includes zero third-party ad or attribution tracking networks (no AdMob, Pangle, Vungle, AppsFlyer, AppLovin, Mintegral, Facebook SDK, or InMobi)."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "4. Permissions Explained",
                        body = "• POST_NOTIFICATIONS: Displays playback controls and download progress notifications.\n" +
                            "• READ_MEDIA_AUDIO / READ_MEDIA_VIDEO: Scans and plays your offline local songs and videos.\n" +
                            "• RECORD_AUDIO: Used solely when you tap the Voice Search microphone button.\n" +
                            "• SYSTEM_ALERT_WINDOW: Enables the optional draggable Floating Popup Video Player."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "5. Your Rights & Controls",
                        body = "You have full control to access your local data, pause Watch or Search history, export a JSON backup to a folder you choose, delete any individual history item or download one at a time, or contact us for data deletion inquiries."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "6. Security",
                        body = "Any optional session tokens or cookies you voluntarily sign in with are encrypted on-device using the Android Keystore system and excluded from plaintext backups."
                    )
                }
                item {
                    LegalContactCard(
                        label = "Developer & Privacy Support",
                        onWebsiteClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(DeveloperInfo.DEVELOPER_WEBSITE))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                }
                item { Spacer(modifier = Modifier.height(20.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TermsOfServiceScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    Surface(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("Terms of Service", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("terms_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    LegalHeroCard(
                        icon = Icons.Rounded.Gavel,
                        title = "User Agreement",
                        subtitle = "Royal YT Music • Developed by ${DeveloperInfo.DEVELOPER_NAME}"
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "1. Scope & Updates",
                        body = "By using Royal YT Music, you agree to these Terms of Service. Terms may be updated periodically to reflect new native features, security improvements, or legal requirements. Continued use indicates acceptance of updated terms."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "2. Prohibited Content & Use",
                        body = "You must not use this app to access, distribute, or promote illegal material, copyright-infringing content, violence, hate speech, explicit/18+ content, fraud, malware, or violations of another person's privacy."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "3. Intellectual Property",
                        body = "The Royal YT Music name, logo, UI design, and original source code are protected intellectual property of ${DeveloperInfo.DEVELOPER_NAME}. Third-party audio, video, thumbnails, and metadata remain the property of their respective owners."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "4. Optional Account & Safety",
                        body = "Core features require no account. If you voluntarily sign in with an external account, you are responsible for keeping your device secure and reviewing permissions granted to the app."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "5. Service Availability (\"As Is\")",
                        body = "Royal YT Music is provided \"as is\" without warranties of uninterrupted availability. External media availability depends on third-party servers and your internet connection."
                    )
                }
                item {
                    LegalSectionCard(
                        heading = "6. Violations & Reporting",
                        body = "Use the in-app Report option inside any track's 3-dots menu to hide broken or inappropriate items immediately from your feeds, or send feedback through Settings."
                    )
                }
                item {
                    LegalContactCard(
                        label = "Developer & Terms Support",
                        onWebsiteClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(DeveloperInfo.DEVELOPER_WEBSITE))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                }
                item { Spacer(modifier = Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
private fun LegalHeroCard(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LegalSectionCard(
    heading: String,
    body: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            HorizontalDivider()
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun LegalContactCard(
    label: String,
    onWebsiteClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${DeveloperInfo.DEVELOPER_NAME}\n${DeveloperInfo.DEVELOPER_WEBSITE}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onWebsiteClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("legal_open_website_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Website")
            }
        }
    }
}
