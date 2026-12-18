package com.example.ui.license

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.data.model.AppUpdateConfigDoc
import com.example.ui.theme.AmberDark
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.InkDark
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueSoft
import com.example.ui.theme.SlateMuted

@Composable
fun AppUpdateDialog(
    update: AppUpdateConfigDoc,
    isAdmin: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isMandatory = update.forceUpdate && !isAdmin

    AlertDialog(
        onDismissRequest = { if (!isMandatory) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isMandatory,
            dismissOnClickOutside = !isMandatory
        ),
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = RoyalBlue,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = if (isMandatory) "Update Required" else "New Update Available",
                fontWeight = FontWeight.Bold,
                color = InkDark
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = RoyalBlueSoft
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} → v${update.latestVersionName}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = RoyalBlue,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    if (isMandatory) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = AmberSoft
                        ) {
                            Text(
                                text = "Required",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = AmberDark,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (update.releaseNotes.isNotBlank()) {
                    Text(
                        text = update.releaseNotes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkDark
                    )
                } else {
                    Text(
                        text = "A newer version of Clinic Queue is ready to download. Install it over your current app — all tokens and settings stay safe.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeUrl = update.apkUrl.trim()
                    if (safeUrl.startsWith("https://")) {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))
                            context.startActivity(intent)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                modifier = Modifier.testTag("download_update_button")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Download APK", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            if (!isMandatory) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dismiss_update_button")
                ) {
                    Text("Later")
                }
            }
        }
    )
}
