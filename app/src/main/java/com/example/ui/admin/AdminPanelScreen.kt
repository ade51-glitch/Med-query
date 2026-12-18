package com.example.ui.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PhonelinkErase
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.model.AppUpdateConfigDoc
import com.example.data.model.ClinicLicenseDoc
import com.example.data.model.LicenseStatus
import com.example.data.remote.GitHubUpdateChecker
import com.example.ui.theme.AmberDark
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.ClinicalBorder
import com.example.ui.theme.ClinicalCanvas
import com.example.ui.theme.ClinicalSurface
import com.example.ui.theme.CrimsonDark
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DeepIndigo
import com.example.ui.theme.EmeraldDark
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkDark
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueSoft
import com.example.ui.theme.SlateMuted
import com.example.ui.viewmodel.AdminUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AdminFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    TRIAL("Trial"),
    ATTENTION("Expired / Blocked")
}

@Composable
fun AdminPanelScreen(
    adminState: AdminUiState,
    appUpdateConfig: AppUpdateConfigDoc?,
    onBack: () -> Unit,
    onExtend: (ClinicLicenseDoc, Long) -> Unit,
    onToggleBlock: (ClinicLicenseDoc) -> Unit,
    onResetDevice: (ClinicLicenseDoc) -> Unit,
    onUpdateDetails: (ClinicLicenseDoc, String, Int) -> Unit,
    onGenerateCode: (String, Int) -> Unit,
    onClearGeneratedCode: () -> Unit,
    onPublishUpdate: (Int, String, String, String, Boolean, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(AdminFilter.ALL) }
    var showGenerateKeyDialog by remember { mutableStateOf(false) }
    var showPublishUpdateDialog by remember { mutableStateOf(false) }
    var editingLicense by remember { mutableStateOf<ClinicLicenseDoc?>(null) }

    BackHandler { onBack() }

    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }

    val activeCount = adminState.licenses.count {
        it.parsedStatus == LicenseStatus.ACTIVE && !it.isExpired()
    }
    val trialCount = adminState.licenses.count {
        it.parsedStatus == LicenseStatus.TRIAL && !it.isExpired()
    }
    val attentionCount = adminState.licenses.count {
        it.parsedStatus == LicenseStatus.BLOCKED || it.parsedStatus == LicenseStatus.EXPIRED || it.isExpired()
    }

    val filtered = remember(adminState.licenses, search, filter) {
        val q = search.trim().lowercase()
        adminState.licenses.filter { lic ->
            val matchesFilter = when (filter) {
                AdminFilter.ALL -> true
                AdminFilter.ACTIVE -> lic.parsedStatus == LicenseStatus.ACTIVE && !lic.isExpired()
                AdminFilter.TRIAL -> lic.parsedStatus == LicenseStatus.TRIAL && !lic.isExpired()
                AdminFilter.ATTENTION ->
                    lic.parsedStatus == LicenseStatus.BLOCKED ||
                        lic.parsedStatus == LicenseStatus.EXPIRED ||
                        lic.isExpired()
            }
            val matchesQuery = q.isBlank() ||
                lic.clinicName.lowercase().contains(q) ||
                lic.email.lowercase().contains(q) ||
                lic.licenseKey.lowercase().contains(q) ||
                lic.boundDeviceId.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ClinicalCanvas,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showGenerateKeyDialog = true },
                containerColor = RoyalBlue,
                contentColor = Color.White,
                modifier = Modifier
                    .navigationBarsPadding()
                    .testTag("admin_generate_key_fab")
            ) {
                Icon(Icons.Rounded.Key, contentDescription = "Generate License Key")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            // Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(DeepIndigo, RoyalBlue)))
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("admin_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White
                            )
                        }
                        Column {
                            Text(
                                text = "Admin License Panel",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Manage trials, subscriptions & updates",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }

                    IconButton(
                        onClick = { showPublishUpdateDialog = true },
                        modifier = Modifier.testTag("admin_app_update_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = "Publish App Update",
                            tint = Color.White
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // KPI Summary Row
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AdminStatTile("Clinics", adminState.licenses.size.toString(), RoyalBlueSoft, RoyalBlue, Modifier.weight(1f))
                        AdminStatTile("Active", activeCount.toString(), EmeraldSoft, EmeraldDark, Modifier.weight(1f))
                        AdminStatTile("Trial", trialCount.toString(), AmberSoft, AmberDark, Modifier.weight(1f))
                        AdminStatTile("Alert", attentionCount.toString(), CrimsonSoft, CrimsonDark, Modifier.weight(1f))
                    }
                }

                // Feedback banners
                if (!adminState.message.isNullOrBlank()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = EmeraldSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = adminState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldDark,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
                if (!adminState.error.isNullOrBlank()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CrimsonSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = adminState.error,
                                style = MaterialTheme.typography.bodySmall,
                                color = CrimsonDark,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                // Search & Filters
                item {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search clinic, email, key or device...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_search_input")
                    )
                }

                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AdminFilter.entries) { entry ->
                            FilterChip(
                                selected = filter == entry,
                                onClick = { filter = entry },
                                label = { Text(entry.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = RoyalBlueSoft,
                                    selectedLabelColor = RoyalBlue
                                )
                            )
                        }
                    }
                }

                if (adminState.isLoading) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = RoyalBlue)
                        }
                    }
                } else if (filtered.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = ClinicalSurface,
                            border = BorderStroke(1.dp, ClinicalBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No clinics match this filter yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SlateMuted,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { license ->
                        AdminLicenseCard(
                            license = license,
                            dateFormatter = dateFormatter,
                            onExtend = { days -> onExtend(license, days) },
                            onToggleBlock = { onToggleBlock(license) },
                            onResetDevice = { onResetDevice(license) },
                            onEditDetails = { editingLicense = license }
                        )
                    }
                }

                // Recent one-time keys section
                if (adminState.recentCodes.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Recent Generated Keys (${adminState.recentCodes.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = InkDark
                        )
                    }
                    items(adminState.recentCodes.take(8), key = { it.id }) { codeDoc ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ClinicalSurface,
                            border = BorderStroke(1.dp, ClinicalBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = codeDoc.id,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        color = if (codeDoc.used) SlateMuted else RoyalBlue
                                    )
                                    Text(
                                        text = "${codeDoc.clinicLabel.ifBlank { "Any clinic" }} • ${codeDoc.durationDays} days",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateMuted
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (codeDoc.used) ClinicalCanvas else EmeraldSoft
                                ) {
                                    Text(
                                        text = if (codeDoc.used) "Used" else "Ready",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (codeDoc.used) SlateMuted else EmeraldDark,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                if (!codeDoc.used) {
                                    IconButton(onClick = {
                                        shareKey(context, codeDoc.id, codeDoc.clinicLabel, codeDoc.durationDays.toInt())
                                    }) {
                                        Icon(Icons.Rounded.Share, contentDescription = "Share Key", tint = RoyalBlue)
                                    }
                                }
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    if (showGenerateKeyDialog) {
        GenerateKeyDialog(
            generatedCode = adminState.lastGeneratedCode,
            onGenerate = onGenerateCode,
            onShare = { code, label, days -> shareKey(context, code, label, days) },
            onCopy = { code ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("License Key", code))
            },
            onDismiss = {
                onClearGeneratedCode()
                showGenerateKeyDialog = false
            }
        )
    }

    editingLicense?.let { target ->
        EditLicenseNotesDialog(
            license = target,
            onSave = { notes, maxDevices ->
                onUpdateDetails(target, notes, maxDevices)
                editingLicense = null
            },
            onDismiss = { editingLicense = null }
        )
    }

    if (showPublishUpdateDialog) {
        PublishAppUpdateDialog(
            currentConfig = appUpdateConfig,
            onPublish = { code, name, url, notes, force, repo ->
                onPublishUpdate(code, name, url, notes, force, repo)
                showPublishUpdateDialog = false
            },
            onDismiss = { showPublishUpdateDialog = false }
        )
    }
}

@Composable
private fun AdminStatTile(
    label: String,
    value: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = fg
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg
            )
        }
    }
}

@Composable
private fun AdminLicenseCard(
    license: ClinicLicenseDoc,
    dateFormatter: SimpleDateFormat,
    onExtend: (Long) -> Unit,
    onToggleBlock: () -> Unit,
    onResetDevice: () -> Unit,
    onEditDetails: () -> Unit
) {
    val isBlocked = license.parsedStatus == LicenseStatus.BLOCKED
    val isExpired = license.isExpired()
    val badgeColor = when {
        isBlocked -> CrimsonSoft to CrimsonDark
        isExpired || license.parsedStatus == LicenseStatus.EXPIRED -> AmberSoft to AmberDark
        license.parsedStatus == LicenseStatus.TRIAL -> RoyalBlueSoft to RoyalBlue
        else -> EmeraldSoft to EmeraldDark
    }
    val badgeText = when {
        isBlocked -> "Blocked"
        isExpired -> "Expired"
        else -> "${license.parsedStatus.label} (${license.daysRemaining()}d)"
    }
    val expiryLabel = if (license.expiresAtMillis > 0L) {
        dateFormatter.format(Date(license.expiresAtMillis))
    } else {
        "N/A"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ClinicalSurface,
        border = BorderStroke(1.dp, ClinicalBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_license_card_${license.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = license.clinicName.ifBlank { "Unnamed Clinic" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = license.email.ifBlank { license.userId },
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeColor.first
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor.second,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Expires: $expiryLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkDark
                )
                Text(
                    text = if (license.boundDeviceId.isBlank()) "Unbound" else license.boundDeviceId,
                    fontFamily = JetBrainsMono,
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }

            if (license.notes.isNotBlank()) {
                Text(
                    text = "Note: ${license.notes}",
                    style = MaterialTheme.typography.bodySmall,
                    color = RoyalBlue
                )
            }

            // Quick Extend buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onExtend(7) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("extend_7_${license.id}")
                ) { Text("+7d", fontWeight = FontWeight.Bold) }
                OutlinedButton(
                    onClick = { onExtend(30) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("extend_30_${license.id}")
                ) { Text("+30d", fontWeight = FontWeight.Bold) }
                Button(
                    onClick = { onExtend(365) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("extend_365_${license.id}")
                ) { Text("+1yr", fontWeight = FontWeight.Bold) }
            }

            // Block / Reset Device / Notes
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleBlock,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("toggle_block_${license.id}")
                ) {
                    Icon(
                        imageVector = if (isBlocked) Icons.Rounded.CheckCircle else Icons.Rounded.Block,
                        contentDescription = null,
                        tint = if (isBlocked) EmeraldDark else CrimsonDark,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isBlocked) "Activate" else "Block", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onResetDevice,
                    enabled = license.boundDeviceId.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1.2f)
                        .height(48.dp)
                        .testTag("reset_device_${license.id}")
                ) {
                    Icon(Icons.Rounded.PhonelinkErase, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset Device", maxLines = 1)
                }
                IconButton(
                    onClick = onEditDetails,
                    modifier = Modifier.testTag("edit_notes_${license.id}")
                ) {
                    Icon(Icons.Rounded.EditNote, contentDescription = "Edit Notes", tint = RoyalBlue)
                }
            }
        }
    }
}

@Composable
private fun GenerateKeyDialog(
    generatedCode: String?,
    onGenerate: (String, Int) -> Unit,
    onShare: (String, String, Int) -> Unit,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var clinicLabel by remember { mutableStateOf("") }
    var days by remember { mutableIntStateOf(30) }
    val presets = listOf(7, 30, 90, 365)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generate One-Time Key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (generatedCode != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = EmeraldSoft,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Ready to Share", style = MaterialTheme.typography.labelMedium, color = EmeraldDark)
                            Text(
                                text = generatedCode,
                                fontFamily = JetBrainsMono,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = InkDark
                            )
                            Text("$days days • ${clinicLabel.ifBlank { "Any clinic" }}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onCopy(generatedCode) }) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy")
                                }
                                Button(
                                    onClick = { onShare(generatedCode, clinicLabel, days) },
                                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Share")
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = clinicLabel,
                        onValueChange = { clinicLabel = it },
                        label = { Text("Clinic Name (Label)") },
                        placeholder = { Text("e.g., City Care Clinic") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Subscription Duration", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { d ->
                            FilterChip(
                                selected = days == d,
                                onClick = { days = d },
                                label = { Text("${d}d") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = RoyalBlueSoft,
                                    selectedLabelColor = RoyalBlue
                                )
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (generatedCode == null) {
                Button(
                    onClick = { onGenerate(clinicLabel, days) },
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Create Key")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        },
        dismissButton = {
            if (generatedCode == null) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
private fun EditLicenseNotesDialog(
    license: ClinicLicenseDoc,
    onSave: (String, Int) -> Unit,
    onDismiss: () -> Unit
) {
    var notes by remember { mutableStateOf(license.notes) }
    var maxDevices by remember { mutableIntStateOf(license.maxDevices.toInt().coerceIn(1, 20)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${license.clinicName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Payment / Client Notes") },
                    placeholder = { Text("e.g., Paid Easypaisa 0300-xxxxxxx") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Max Devices", style = MaterialTheme.typography.labelLarge)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { maxDevices = (maxDevices - 1).coerceAtLeast(1) }) { Text("-") }
                        Text(maxDevices.toString(), fontWeight = FontWeight.Bold)
                        TextButton(onClick = { maxDevices = (maxDevices + 1).coerceAtMost(20) }) { Text("+") }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(notes, maxDevices) },
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun PublishAppUpdateDialog(
    currentConfig: AppUpdateConfigDoc?,
    onPublish: (Int, String, String, String, Boolean, String) -> Unit,
    onDismiss: () -> Unit
) {
    var githubRepo by remember {
        mutableStateOf(currentConfig?.githubRepo.orEmpty())
    }
    var versionCodeText by remember {
        mutableStateOf(((currentConfig?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()) + if (currentConfig == null) 1 else 0).toString())
    }
    var versionName by remember {
        mutableStateOf(
            if (currentConfig == null) "1.1" else currentConfig.latestVersionName
        )
    }
    var apkUrl by remember {
        mutableStateOf(currentConfig?.apkUrl.orEmpty())
    }
    var releaseNotes by remember {
        mutableStateOf(currentConfig?.releaseNotes.orEmpty())
    }
    var forceUpdate by remember {
        mutableStateOf(currentConfig?.forceUpdate ?: false)
    }

    val normalizedRepo = githubRepo.trim().removePrefix("https://github.com/").trim('/')
    val repoOk = normalizedRepo.isEmpty() || GitHubUpdateChecker.isValidRepo(normalizedRepo)
    val parsedCode = versionCodeText.toIntOrNull()
    val urlOk = apkUrl.isBlank() || apkUrl.trim().startsWith("https://")
    val hasSource = apkUrl.isNotBlank() || normalizedRepo.isNotEmpty()
    val canSubmit = parsedCode != null && parsedCode >= 1 && versionName.isNotBlank() && urlOk && repoOk && hasSource

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Publish App Update") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Installed build: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelMedium,
                    color = SlateMuted
                )
                OutlinedTextField(
                    value = githubRepo,
                    onValueChange = { githubRepo = it },
                    label = { Text("GitHub Repo (Auto Updates)") },
                    placeholder = { Text("username/clinic-queue") },
                    supportingText = {
                        Text(
                            text = if (!repoOk) {
                                "Use owner/repo format (e.g., ali/clinic-queue)"
                            } else {
                                "Every push auto-builds an APK and notifies all phones."
                            }
                        )
                    },
                    isError = !repoOk,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("publish_update_github_repo_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = versionCodeText,
                        onValueChange = { versionCodeText = it.filter(Char::isDigit) },
                        label = { Text("Code") },
                        singleLine = true,
                        modifier = Modifier.weight(0.45f)
                    )
                    OutlinedTextField(
                        value = versionName,
                        onValueChange = { versionName = it },
                        label = { Text("Version Name") },
                        placeholder = { Text("1.1") },
                        singleLine = true,
                        modifier = Modifier.weight(0.55f)
                    )
                }
                OutlinedTextField(
                    value = apkUrl,
                    onValueChange = { apkUrl = it },
                    label = { Text("Direct HTTPS APK Link (Optional)") },
                    placeholder = { Text("https://drive.google.com/...") },
                    isError = !urlOk,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!urlOk) {
                    Text(
                        text = "Link must start with https://",
                        style = MaterialTheme.typography.labelSmall,
                        color = CrimsonDark
                    )
                } else if (!hasSource) {
                    Text(
                        text = "Enter a GitHub repo (owner/repo) or an HTTPS APK link.",
                        style = MaterialTheme.typography.labelSmall,
                        color = CrimsonDark
                    )
                }
                OutlinedTextField(
                    value = releaseNotes,
                    onValueChange = { releaseNotes = it },
                    label = { Text("What's New (shown to clinics)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Force Update", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = "Block older versions until updated",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    }
                    Switch(
                        checked = forceUpdate,
                        onCheckedChange = { forceUpdate = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = RoyalBlue)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (parsedCode != null) {
                        onPublish(parsedCode, versionName, apkUrl, releaseNotes, forceUpdate, normalizedRepo)
                    }
                },
                enabled = canSubmit,
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                modifier = Modifier.testTag("confirm_publish_update_button")
            ) {
                Text(if (normalizedRepo.isNotEmpty() && apkUrl.isBlank()) "Save & Enable" else "Publish")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun shareKey(context: Context, code: String, clinicLabel: String, days: Int) {
    val labelText = if (clinicLabel.isBlank()) "your clinic" else clinicLabel
    val text = "Clinic Queue License Key for $labelText ($days days):\n$code\n\nOpen Clinic Queue -> More -> License -> Redeem Key."
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Share License Key"))
}
