package com.example.ui.license

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.model.LicenseAccessState
import com.example.ui.theme.AmberDark
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.ClinicalBorder
import com.example.ui.theme.ClinicalCanvas
import com.example.ui.theme.ClinicalSurface
import com.example.ui.theme.CrimsonDark
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldDark
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkDark
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueSoft
import com.example.ui.theme.SlateMuted
import com.example.ui.viewmodel.LicenseUiState

@Composable
fun LicenseLockScreen(
    uiState: LicenseUiState,
    defaultClinicName: String,
    onStartTrial: (String) -> Unit,
    onRedeemKey: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenAdminPanel: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var clinicNameDraft by remember(defaultClinicName) {
        mutableStateOf(defaultClinicName)
    }
    var licenseKeyInput by remember { mutableStateOf("") }
    var copiedNotice by remember { mutableStateOf(false) }

    val access = uiState.accessState
    val isNeedsTrial = access is LicenseAccessState.NeedsTrial
    val isBlocked = access is LicenseAccessState.Blocked
    val isDeviceMismatch = access is LicenseAccessState.DeviceMismatch
    val isExpired = access is LicenseAccessState.Expired

    val (icon, tint, bgTint, title, subtitle) = when (access) {
        is LicenseAccessState.NeedsTrial -> Quint(
            Icons.Rounded.VerifiedUser,
            EmeraldDark,
            EmeraldSoft,
            "Start 14-Day Free Trial",
            "Activate your clinic on this phone. Your license will stay locked to this device for security."
        )
        is LicenseAccessState.Expired -> Quint(
            Icons.Rounded.TimerOff,
            AmberDark,
            AmberSoft,
            "Subscription Expired",
            "Your trial or monthly plan has ended. Enter a renewal key below or contact admin to extend your license."
        )
        is LicenseAccessState.Blocked -> Quint(
            Icons.Rounded.Block,
            CrimsonDark,
            CrimsonSoft,
            "License Blocked",
            "This clinic account has been paused by the administrator. Please contact support to restore access."
        )
        is LicenseAccessState.DeviceMismatch -> Quint(
            Icons.Rounded.PhonelinkLock,
            CrimsonDark,
            CrimsonSoft,
            "Registered on Another Phone",
            "This license is locked to a different device (${access.license.boundDeviceId}). Ask admin to reset device lock to switch phones."
        )
        is LicenseAccessState.Error -> Quint(
            Icons.Rounded.WifiOff,
            AmberDark,
            AmberSoft,
            "Verification Needed",
            access.message
        )
        else -> Quint(
            Icons.Rounded.Refresh,
            RoyalBlue,
            RoyalBlueSoft,
            "Checking License...",
            "Connecting securely to verify your subscription."
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClinicalCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 480.dp)
                .align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(12.dp))

            Surface(
                shape = CircleShape,
                color = bgTint,
                modifier = Modifier.size(76.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }

            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = InkDark,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted,
                textAlign = TextAlign.Center
            )

            // Main Action Card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = ClinicalSurface,
                border = BorderStroke(1.dp, ClinicalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (isNeedsTrial) {
                        OutlinedTextField(
                            value = clinicNameDraft,
                            onValueChange = { clinicNameDraft = it },
                            label = { Text("Clinic Name") },
                            placeholder = { Text("e.g., City Care Clinic") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("trial_clinic_name_input")
                        )
                        Button(
                            onClick = { onStartTrial(clinicNameDraft) },
                            enabled = !uiState.isActionBusy && clinicNameDraft.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("start_trial_button")
                        ) {
                            if (uiState.isActionBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Text("Activate 14-Day Free Trial", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (isExpired || isDeviceMismatch) {
                        OutlinedTextField(
                            value = licenseKeyInput,
                            onValueChange = { licenseKeyInput = it.uppercase() },
                            label = { Text("Renewal License Key") },
                            placeholder = { Text("CQ-XXXX-XXXX") },
                            leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("redeem_key_input")
                        )
                        Button(
                            onClick = { onRedeemKey(licenseKeyInput) },
                            enabled = !uiState.isActionBusy && licenseKeyInput.trim().length >= 6,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("redeem_key_button")
                        ) {
                            if (uiState.isActionBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Text("Activate Renewal Key", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Device & Account details box
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = RoyalBlueSoft.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Account: ${uiState.email}",
                                style = MaterialTheme.typography.labelMedium,
                                color = InkDark
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "This Device ID",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateMuted
                                    )
                                    Text(
                                        text = uiState.currentDeviceId,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        color = RoyalBlue,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(
                                            ClipData.newPlainText("Device ID", uiState.currentDeviceId)
                                        )
                                        copiedNotice = true
                                    },
                                    modifier = Modifier.testTag("copy_device_id_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy Device ID",
                                        tint = RoyalBlue
                                    )
                                }
                            }
                            if (copiedNotice) {
                                Text(
                                    text = "Device ID copied!",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldDark
                                )
                            }
                        }
                    }

                    if (!uiState.actionError.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CrimsonSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = uiState.actionError,
                                style = MaterialTheme.typography.bodySmall,
                                color = CrimsonDark,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (!uiState.actionMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = EmeraldSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = uiState.actionMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldDark,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    // Secondary actions row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRefresh,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("refresh_license_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Refresh")
                        }
                        if (isExpired || isBlocked || isDeviceMismatch) {
                            OutlinedButton(
                                onClick = {
                                    val msg = buildString {
                                        append("Clinic Queue License Request\n")
                                        append("Email: ${uiState.email}\n")
                                        append("Device ID: ${uiState.currentDeviceId}\n")
                                        append("Status: $title")
                                    }
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, msg)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Send to Admin"))
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("share_license_request_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send Info")
                            }
                        }
                    }
                }
            }

            if (uiState.isAdmin) {
                Button(
                    onClick = onOpenAdminPanel,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = InkDark),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("lock_open_admin_panel_button")
                ) {
                    Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Open Admin Panel", fontWeight = FontWeight.Bold)
                }
            }

            TextButton(
                onClick = onSignOut,
                modifier = Modifier.testTag("lock_sign_out_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = null,
                    tint = SlateMuted,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Sign Out", color = SlateMuted)
            }
        }
    }
}

private data class Quint<A, B, C, D, E>(
    val a: A,
    val b: B,
    val c: C,
    val d: D,
    val e: E
)
