package com.royalyt.music.ui.components

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

const val NO_NETWORK_TITLE = "No Network Connected"
const val NO_NETWORK_MESSAGE = "Please turn on Mobile Data or Wi-Fi to stream online music and videos."

fun openSystemInternetPanel(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
    } else {
        Intent(Settings.ACTION_WIFI_SETTINGS)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/**
 * SN119: Unified non-blocking "No Network Connected" banner displayed across Home, Search,
 * Channel Profile, and Downloads when the device is offline.
 */
@Composable
fun NoNetworkConnectedBanner(
    downloadedCount: Int,
    onRetry: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("no_network_banner"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WifiOff,
                    contentDescription = NO_NETWORK_TITLE,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = NO_NETWORK_TITLE,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = NO_NETWORK_MESSAGE,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        openSystemInternetPanel(context)
                        onRetry()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("no_network_turn_on_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Turn On Internet", maxLines = 1)
                }
                Button(
                    onClick = onOpenDownloads,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("no_network_open_downloads_button")
                ) {
                    Icon(Icons.Rounded.DownloadDone, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (downloadedCount > 0) "Open Downloads ($downloadedCount)" else "Open Downloads",
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * SN119: Unified "No Network Connected" popup dialog shown when an online-only action is tapped offline.
 */
@Composable
fun NoNetworkConnectedDialog(
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onOpenDownloads: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WifiOff,
                contentDescription = NO_NETWORK_TITLE,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(text = NO_NETWORK_TITLE, fontWeight = FontWeight.Bold)
        },
        text = {
            Text(text = NO_NETWORK_MESSAGE, style = MaterialTheme.typography.bodyMedium)
        },
        dismissButton = {
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenDownloads()
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("no_network_dialog_downloads_button")
            ) {
                Text("Open Downloads")
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    openSystemInternetPanel(context)
                    onDismiss()
                    onRetry()
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("no_network_dialog_retry_button")
            ) {
                Text("Turn On Internet")
            }
        }
    )
}
