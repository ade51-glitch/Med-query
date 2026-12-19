package com.example.ui.controller

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.data.model.DeskRoom
import com.example.data.model.LicenseAccessState
import com.example.data.model.LicenseStatus
import com.example.data.model.ServiceCategory
import com.example.data.model.VoiceLanguage
import com.example.ui.components.CategoryBadge
import com.example.ui.theme.AmberDark
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.AmberWaiting
import com.example.ui.theme.ClinicalBorder
import com.example.ui.theme.ClinicalCanvas
import com.example.ui.theme.ClinicalSurface
import com.example.ui.theme.ClinicalSurfaceAlt
import com.example.ui.theme.CrimsonNoShow
import com.example.ui.theme.DeepIndigo
import com.example.ui.theme.EmeraldDark
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkDark
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueSoft
import com.example.ui.theme.SlateMuted
import com.example.ui.viewmodel.ClinicQueueUiState
import com.example.ui.viewmodel.LicenseUiState
import kotlin.math.roundToInt

@Composable
fun MoreTabScreen(
    state: ClinicQueueUiState,
    onUpdateClinicName: (String) -> Unit,
    onUpdateDefaultFees: (Int, Int, Int) -> Unit = { _, _, _ -> },
    onSetActiveDesk: (Long) -> Unit,
    onAddDesk: (String, String, ServiceCategory, Int?, Int?) -> Unit,
    onUpdateDesk: (DeskRoom) -> Unit,
    onDeleteDesk: (Long) -> Unit,
    onUpdateVoiceLanguage: (VoiceLanguage) -> Unit,
    onUpdateVoiceSpeed: (Float) -> Unit,
    onUpdateChimeEnabled: (Boolean) -> Unit,
    onOpenTvPairing: () -> Unit,
    onTestAnnouncement: () -> Unit,
    onInstallUrduVoice: (() -> Unit)? = null,
    onRefreshCloudSync: (() -> Unit)? = null,
    licenseUiState: LicenseUiState? = null,
    onRedeemLicenseKey: ((String) -> Unit)? = null,
    onOpenAdminPanel: (() -> Unit)? = null,
    onOpenUpdateDialog: (() -> Unit)? = null,
    onCheckForUpdates: (() -> Unit)? = null,
    onSignOut: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var clinicNameDraft by remember(state.settings.clinicName) {
        mutableStateOf(state.settings.clinicName)
    }
    var doctorFeeDraft by remember(state.settings.defaultDoctorFee) {
        mutableStateOf(state.settings.defaultDoctorFee.toString())
    }
    var labFeeDraft by remember(state.settings.defaultLabFee) {
        mutableStateOf(state.settings.defaultLabFee.toString())
    }
    var pharmacyFeeDraft by remember(state.settings.defaultPharmacyFee) {
        mutableStateOf(state.settings.defaultPharmacyFee.toString())
    }
    var editingDesk by remember { mutableStateOf<DeskRoom?>(null) }
    var showAddDeskDialog by remember { mutableStateOf(false) }
    var showRedeemKeyDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClinicalCanvas)
    ) {
        // Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(DeepIndigo, RoyalBlue)))
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 14.dp)
        ) {
            Column {
                Text(
                    text = "More",
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White
                )
                Text(
                    text = "Clinic Profile, Rooms, TV Wi-Fi & Voice",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.8f)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 0. Subscription, Trial & Device Lock Card
            if (licenseUiState != null) {
                item {
                    val allowed = licenseUiState.accessState as? LicenseAccessState.Allowed
                    val lic = allowed?.license
                    val isTrial = lic?.parsedStatus == LicenseStatus.TRIAL
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ClinicalSurface,
                        border = BorderStroke(1.dp, ClinicalBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VerifiedUser,
                                        contentDescription = null,
                                        tint = if (isTrial) AmberWaiting else EmeraldLive
                                    )
                                    Text(
                                        text = "License & Device Lock",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = InkDark
                                    )
                                }
                                if (allowed != null) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (isTrial) AmberSoft else EmeraldSoft
                                    ) {
                                        Text(
                                            text = "${lic?.parsedStatus?.label ?: "Active"} • ${allowed.daysRemaining}d left",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isTrial) AmberDark else EmeraldDark,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "Account: ${licenseUiState.email}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                            Text(
                                text = "Device ID: ${licenseUiState.currentDeviceId}",
                                fontFamily = JetBrainsMono,
                                style = MaterialTheme.typography.labelMedium,
                                color = RoyalBlue
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "App Version: v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SlateMuted
                                )
                                val pendingUpdate = licenseUiState.availableUpdate
                                if (pendingUpdate != null && onOpenUpdateDialog != null) {
                                    TextButton(
                                        onClick = onOpenUpdateDialog,
                                        modifier = Modifier.testTag("more_update_available_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SystemUpdate,
                                            contentDescription = null,
                                            tint = RoyalBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Update v${pendingUpdate.latestVersionName}",
                                            color = RoyalBlue,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                } else if (onCheckForUpdates != null) {
                                    TextButton(
                                        onClick = onCheckForUpdates,
                                        enabled = !licenseUiState.isCheckingUpdate,
                                        modifier = Modifier.testTag("more_check_updates_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = if (licenseUiState.isCheckingUpdate) SlateMuted else RoyalBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (licenseUiState.isCheckingUpdate) "Checking..." else "Check Updates",
                                            color = if (licenseUiState.isCheckingUpdate) SlateMuted else RoyalBlue,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            if (allowed?.usingOfflineGrace == true) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = AmberSoft,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Running in offline grace mode (connect to Wi-Fi within 3 days to re-verify).",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AmberDark,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (onRedeemLicenseKey != null) {
                                    OutlinedButton(
                                        onClick = { showRedeemKeyDialog = true },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("more_redeem_key_button")
                                    ) {
                                        Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Redeem Key", maxLines = 1)
                                    }
                                }
                                if (onSignOut != null) {
                                    OutlinedButton(
                                        onClick = onSignOut,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("more_sign_out_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Sign Out", maxLines = 1)
                                    }
                                }
                            }

                            if (licenseUiState.isAdmin && onOpenAdminPanel != null) {
                                Button(
                                    onClick = onOpenAdminPanel,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = InkDark),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("more_open_admin_panel_button")
                                ) {
                                    Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Open Admin License Panel", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // 1. Smart TV & Multi-Device Wi-Fi Sync Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CastConnected,
                                contentDescription = null,
                                tint = RoyalBlue
                            )
                            Text(
                                text = "Smart TV & Multi-Device Sync",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkDark
                            )
                        }
                        Text(
                            text = if (state.lanServerStatus.url != null) {
                                "Open ${state.lanServerStatus.url} on any Smart TV or tablet browser on the same Wi-Fi."
                            } else {
                                "Connect to clinic Wi-Fi to broadcast live TV display URL to Smart TVs."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateMuted
                        )
                        if (state.lanServerStatus.url != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = RoyalBlueSoft,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = state.lanServerStatus.url,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = RoyalBlue,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        Button(
                            onClick = onOpenTvPairing,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("more_open_tv_pairing_button")
                        ) {
                            Text("Manage TV Pairing & Live URL")
                        }
                    }
                }
            }

            // 2. Clinic Identity Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocalHospital,
                                contentDescription = null,
                                tint = RoyalBlue
                            )
                            Text(
                                text = "Clinic Name",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkDark
                            )
                        }
                        OutlinedTextField(
                            value = clinicNameDraft,
                            onValueChange = { clinicNameDraft = it },
                            label = { Text("Displayed on TV & Token Slips") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clinic_name_input")
                        )
                        Button(
                            onClick = { onUpdateClinicName(clinicNameDraft) },
                            enabled = clinicNameDraft.isNotBlank() && clinicNameDraft.trim() != state.settings.clinicName,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                            modifier = Modifier
                                .align(Alignment.End)
                                .testTag("save_clinic_name_button")
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Clinic Name")
                        }
                    }
                }
            }

            // 2b. Cloud Sync & Laptop Web Dashboard Card
            item {
                val dashboardUrl = "https://ade51-glitch.github.io/Med-query/"
                val syncErr = state.syncError
                val badgeBg = when {
                    !state.isCloudSynced -> AmberSoft
                    syncErr != null -> Color(0xFFFEE2E2)
                    state.isSyncHealthy -> EmeraldSoft
                    else -> AmberSoft
                }
                val badgeFg = when {
                    !state.isCloudSynced -> AmberDark
                    syncErr != null -> CrimsonNoShow
                    state.isSyncHealthy -> EmeraldDark
                    else -> AmberDark
                }
                val badgeLabel = when {
                    !state.isCloudSynced -> "Local Only"
                    syncErr != null -> "Sync Error"
                    state.isSyncHealthy -> "Cloud Live"
                    else -> "Connecting..."
                }
                val shortUid = state.cloudOwnerUid.take(8)
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, if (syncErr != null) CrimsonNoShow.copy(alpha = 0.45f) else ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LaptopMac,
                                    contentDescription = null,
                                    tint = RoyalBlue
                                )
                                Text(
                                    text = "Laptop Web Dashboard",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = InkDark
                                )
                            }
                            Surface(shape = RoundedCornerShape(50), color = badgeBg) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (syncErr != null || !state.isCloudSynced) {
                                            Icons.Rounded.WarningAmber
                                        } else {
                                            Icons.Rounded.CloudDone
                                        },
                                        contentDescription = null,
                                        tint = badgeFg,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = badgeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = badgeFg
                                    )
                                }
                            }
                        }

                        if (syncErr != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFFEE2E2),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Cloud sync error: $syncErr",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CrimsonNoShow,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }

                        if (state.isCloudSynced && state.cloudOwnerUid.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ClinicalSurfaceAlt,
                                border = BorderStroke(1.dp, ClinicalBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Sync Account ID: $shortUid",
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = InkDark
                                        )
                                        Text(
                                            text = "${state.allTokens.size} tokens synced · ${if (state.lastSyncedAtMillis != null) "Active" else "Waiting..."}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SlateMuted
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("Sync Account ID", state.cloudOwnerUid))
                                            Toast.makeText(context, "Full Account ID copied", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.testTag("copy_sync_uid_button")
                                    ) {
                                        Text("Copy ID")
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Match the same Google Email and Sync Account ID on both Phone and Laptop so tokens stay live.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateMuted
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = RoyalBlueSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = dashboardUrl,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = RoyalBlue,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("Dashboard URL", dashboardUrl))
                                    Toast.makeText(context, "Dashboard URL copied", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("copy_dashboard_url_button")
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Link", maxLines = 1)
                            }
                            if (state.isCloudSynced && onRefreshCloudSync != null) {
                                Button(
                                    onClick = onRefreshCloudSync,
                                    enabled = !state.isRefreshingCloud,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("force_cloud_sync_button")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.isRefreshingCloud) "Syncing..." else "Sync Now", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // 2c. Default Fees (PKR) Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Payments,
                                contentDescription = null,
                                tint = RoyalBlue
                            )
                            Text(
                                text = "Default Token Fees (PKR)",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkDark
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = doctorFeeDraft,
                                onValueChange = { doctorFeeDraft = it.filter { ch -> ch.isDigit() }.take(7) },
                                label = { Text("Doctor") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = labFeeDraft,
                                onValueChange = { labFeeDraft = it.filter { ch -> ch.isDigit() }.take(7) },
                                label = { Text("Lab") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = pharmacyFeeDraft,
                                onValueChange = { pharmacyFeeDraft = it.filter { ch -> ch.isDigit() }.take(7) },
                                label = { Text("Pharmacy") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Button(
                            onClick = {
                                onUpdateDefaultFees(
                                    doctorFeeDraft.toIntOrNull() ?: 0,
                                    labFeeDraft.toIntOrNull() ?: 0,
                                    pharmacyFeeDraft.toIntOrNull() ?: 0
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                            modifier = Modifier
                                .align(Alignment.End)
                                .testTag("save_default_fees_button")
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Fees")
                        }
                    }
                }
            }

            // 3. Doctors & Rooms Manager
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MeetingRoom,
                                    contentDescription = null,
                                    tint = RoyalBlue
                                )
                                Text(
                                    text = "Doctors & Rooms",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = InkDark
                                )
                            }
                            TextButton(
                                onClick = { showAddDeskDialog = true },
                                modifier = Modifier.testTag("more_add_room_button")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add Room")
                            }
                        }

                        state.desks.forEach { desk ->
                            val isActive = desk.id == state.activeDesk.id
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isActive) RoyalBlueSoft else ClinicalSurfaceAlt,
                                border = BorderStroke(
                                    1.dp,
                                    if (isActive) RoyalBlue else Color.Transparent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSetActiveDesk(desk.id) }
                                    .testTag("more_desk_row_${desk.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = desk.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = InkDark,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isActive) {
                                                Surface(
                                                    shape = RoundedCornerShape(50),
                                                    color = RoyalBlue
                                                ) {
                                                    Text(
                                                        text = "Active",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        if (desk.urduName.isNotBlank()) {
                                            Text(
                                                text = "Urdu Voice: ${desk.urduName}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = SlateMuted
                                            )
                                        }
                                        val metaBits = buildList {
                                            desk.defaultFee?.let { add("Fee: Rs $it") }
                                            desk.commissionPercent?.let { add("Doctor Share: $it%") }
                                        }
                                        if (metaBits.isNotEmpty()) {
                                            Text(
                                                text = metaBits.joinToString(" · "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = RoyalBlue,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        CategoryBadge(category = desk.category)
                                    }

                                    Row {
                                        IconButton(
                                            onClick = { editingDesk = desk },
                                            modifier = Modifier.testTag("edit_desk_${desk.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = "Edit ${desk.name}",
                                                tint = SlateMuted
                                            )
                                        }
                                        if (state.desks.size > 1) {
                                            IconButton(
                                                onClick = { onDeleteDesk(desk.id) },
                                                modifier = Modifier.testTag("delete_desk_${desk.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete ${desk.name}",
                                                    tint = CrimsonNoShow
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

            // 4. Voice Announcement Settings
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RecordVoiceOver,
                                contentDescription = null,
                                tint = RoyalBlue
                            )
                            Text(
                                text = "Voice Announcements (TTS)",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkDark
                            )
                        }

                        // Urdu Voice Status Banner
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (state.isUrduVoiceAvailable) EmeraldSoft else AmberSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = if (state.isUrduVoiceAvailable) {
                                            Icons.Rounded.CheckCircle
                                        } else {
                                            Icons.Rounded.WarningAmber
                                        },
                                        contentDescription = null,
                                        tint = if (state.isUrduVoiceAvailable) EmeraldLive else AmberWaiting,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (state.isUrduVoiceAvailable) {
                                            "Urdu (ur-PK) TTS voice is active"
                                        } else {
                                            "Urdu TTS pack not installed on device (using English fallback)"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (state.isUrduVoiceAvailable) EmeraldDark else AmberDark
                                    )
                                }
                                if (!state.isUrduVoiceAvailable && onInstallUrduVoice != null) {
                                    TextButton(onClick = onInstallUrduVoice) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Install")
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Announcement Language",
                            style = MaterialTheme.typography.labelLarge,
                            color = InkDark
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            VoiceLanguage.entries.forEach { lang ->
                                val selected = state.settings.voiceLanguage == lang
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) RoyalBlueSoft else ClinicalSurfaceAlt,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) RoyalBlue else Color.Transparent
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onUpdateVoiceLanguage(lang) }
                                        .testTag("voice_lang_${lang.name.lowercase()}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = lang.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) DeepIndigo else InkDark
                                        )
                                        Text(
                                            text = lang.shortLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) RoyalBlue else SlateMuted,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        // Voice Speed Slider
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val speedLabel = ((state.settings.voiceSpeed * 100).roundToInt() / 100f)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Voice Speed",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = InkDark
                                )
                                Text(
                                    text = "${speedLabel}x",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = RoyalBlue,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Slider(
                                value = state.settings.voiceSpeed,
                                onValueChange = onUpdateVoiceSpeed,
                                valueRange = 0.6f..1.4f,
                                colors = SliderDefaults.colors(
                                    thumbColor = RoyalBlue,
                                    activeTrackColor = RoyalBlue
                                ),
                                modifier = Modifier.testTag("voice_speed_slider")
                            )
                        }

                        // Chime Switch
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    tint = SlateMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = "Notification chime before call",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = InkDark
                                    )
                                    Text(
                                        text = "Synthesized hospital bell tone",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SlateMuted
                                    )
                                }
                            }
                            Switch(
                                checked = state.settings.chimeEnabled,
                                onCheckedChange = onUpdateChimeEnabled,
                                colors = SwitchDefaults.colors(checkedTrackColor = RoyalBlue),
                                modifier = Modifier.testTag("chime_toggle_switch")
                            )
                        }

                        OutlinedButton(
                            onClick = onTestAnnouncement,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("test_announcement_button")
                        ) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Test Chime & Voice Announcement")
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("more_creator_branding_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "CREATED & DEVELOPED BY",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp,
                            color = SlateMuted
                        )
                        Image(
                            painter = painterResource(id = R.drawable.brand_logo_medlab),
                            contentDescription = "ML Med Lab — Medical Laboratory",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .height(50.dp)
                        )
                        Text(
                            text = "ML Med Lab · Because We Care",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = SlateMuted
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showAddDeskDialog) {
        DeskEditorDialog(
            title = "Add Doctor / Room",
            initialName = "",
            initialUrduName = "",
            initialCategory = ServiceCategory.DOCTOR,
            initialDefaultFee = null,
            initialCommissionPercent = null,
            onDismiss = { showAddDeskDialog = false },
            onSave = { name, urduName, cat, feeOverride, commission ->
                onAddDesk(name, urduName, cat, feeOverride, commission)
                showAddDeskDialog = false
            }
        )
    }

    editingDesk?.let { target ->
        DeskEditorDialog(
            title = "Edit Room",
            initialName = target.name,
            initialUrduName = target.urduName,
            initialCategory = target.category,
            initialDefaultFee = target.defaultFee,
            initialCommissionPercent = target.commissionPercent,
            onDismiss = { editingDesk = null },
            onSave = { name, urduName, cat, feeOverride, commission ->
                onUpdateDesk(
                    target.copy(
                        name = name,
                        urduName = urduName,
                        category = cat,
                        defaultFee = feeOverride,
                        commissionPercent = commission
                    )
                )
                editingDesk = null
            }
        )
    }

    if (showRedeemKeyDialog && onRedeemLicenseKey != null) {
        var keyDraft by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRedeemKeyDialog = false },
            title = { Text("Redeem Renewal Key") },
            text = {
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it.uppercase() },
                    label = { Text("License Key") },
                    placeholder = { Text("CQ-XXXX-XXXX") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRedeemLicenseKey(keyDraft)
                        showRedeemKeyDialog = false
                    },
                    enabled = keyDraft.trim().length >= 6,
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                ) {
                    Text("Activate")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRedeemKeyDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun DeskEditorDialog(
    title: String,
    initialName: String,
    initialUrduName: String,
    initialCategory: ServiceCategory,
    initialDefaultFee: Int?,
    initialCommissionPercent: Int?,
    onDismiss: () -> Unit,
    onSave: (String, String, ServiceCategory, Int?, Int?) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var urduName by remember { mutableStateOf(initialUrduName) }
    var category by remember { mutableStateOf(initialCategory) }
    var feeText by remember { mutableStateOf(initialDefaultFee?.toString().orEmpty()) }
    var commissionText by remember { mutableStateOf(initialCommissionPercent?.toString().orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Room / Doctor Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = urduName,
                    onValueChange = { urduName = it },
                    label = { Text("Urdu Voice Name (Optional)") },
                    placeholder = { Text("e.g., ڈاکٹر علیز روم") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = feeText,
                        onValueChange = { feeText = it.filter { ch -> ch.isDigit() }.take(7) },
                        label = { Text("Fee (Rs)") },
                        placeholder = { Text("Default") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = commissionText,
                        onValueChange = { commissionText = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("Share %") },
                        placeholder = { Text("0-100") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ServiceCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.displayName) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = RoyalBlueSoft,
                                selectedLabelColor = RoyalBlue
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val feeVal = feeText.toIntOrNull()?.coerceIn(0, 1_000_000)
                    val commVal = commissionText.toIntOrNull()?.coerceIn(0, 100)
                    onSave(name, urduName, category, feeVal, commVal)
                },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
