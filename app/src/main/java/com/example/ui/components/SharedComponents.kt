package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.DeskRoom
import com.example.data.model.ServiceCategory
import com.example.network.LanServerStatus
import com.example.network.RemoteTvSnapshot
import com.example.ui.theme.ClinicalBorder
import com.example.ui.theme.ClinicalSurface
import com.example.ui.theme.ClinicalSurfaceAlt
import com.example.ui.theme.DeepIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkDark
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueSoft
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TealLab
import com.example.ui.theme.TealLabSoft
import com.example.ui.theme.VioletPharmacy
import com.example.ui.theme.VioletPharmacySoft

@Composable
fun CategoryBadge(
    category: ServiceCategory,
    modifier: Modifier = Modifier,
    darkMode: Boolean = false
) {
    val (bg, fg, icon) = when (category) {
        ServiceCategory.DOCTOR -> Triple(
            if (darkMode) Color(0xFF1D4ED8).copy(alpha = 0.35f) else RoyalBlueSoft,
            if (darkMode) Color(0xFF93C5FD) else DeepIndigo,
            Icons.Rounded.LocalHospital
        )
        ServiceCategory.LAB -> Triple(
            if (darkMode) Color(0xFF0F766E).copy(alpha = 0.35f) else TealLabSoft,
            if (darkMode) Color(0xFF5EEAD4) else TealLab,
            Icons.Rounded.Science
        )
        ServiceCategory.PHARMACY -> Triple(
            if (darkMode) Color(0xFF6D28D9).copy(alpha = 0.35f) else VioletPharmacySoft,
            if (darkMode) Color(0xFFC4B5FD) else VioletPharmacy,
            Icons.Rounded.LocalPharmacy
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bg,
        border = if (darkMode) BorderStroke(1.dp, fg.copy(alpha = 0.35f)) else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = category.displayName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

@Composable
fun LiveSyncBadge(
    modifier: Modifier = Modifier,
    darkSurface: Boolean = false,
    connectedClients: Int = 0
) {
    val transition = rememberInfiniteTransition(label = "sync_pulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (darkSurface) Color.White.copy(alpha = 0.14f) else EmeraldSoft,
        border = BorderStroke(
            width = 1.dp,
            color = if (darkSurface) Color.White.copy(alpha = 0.22f) else EmeraldLive.copy(alpha = 0.35f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(pulseAlpha)
                    .clip(CircleShape)
                    .background(EmeraldLive)
            )
            Text(
                text = if (connectedClients > 0) "Live · $connectedClients TV" else "Live Sync",
                style = MaterialTheme.typography.labelMedium,
                color = if (darkSurface) Color.White else EmeraldLive,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeskPickerBottomSheet(
    desks: List<DeskRoom>,
    activeDeskId: Long,
    onSelectDesk: (Long) -> Unit,
    onAddDesk: (String, String, ServiceCategory) -> Unit,
    onDismiss: () -> Unit
) {
    var showAddForm by remember { mutableStateOf(false) }
    var newRoomName by remember { mutableStateOf("") }
    var newUrduName by remember { mutableStateOf("") }
    var newCategory by remember { mutableStateOf(ServiceCategory.DOCTOR) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ClinicalSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Select Active Desk",
                        style = MaterialTheme.typography.titleLarge,
                        color = InkDark
                    )
                    Text(
                        text = "Tokens called will announce this room",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                }
                TextButton(
                    onClick = { showAddForm = !showAddForm },
                    modifier = Modifier.testTag("toggle_add_desk_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAddForm) "Cancel" else "Add Room")
                }
            }

            AnimatedContent(targetState = showAddForm, label = "desk_sheet_form") { adding ->
                if (adding) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ClinicalSurfaceAlt,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = newRoomName,
                                onValueChange = { newRoomName = it },
                                label = { Text("Doctor or Room Name") },
                                placeholder = { Text("e.g., Room 3 · Dr. Ayesha") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("new_desk_name_input")
                            )
                            OutlinedTextField(
                                value = newUrduName,
                                onValueChange = { newUrduName = it },
                                label = { Text("Urdu Voice Name (Optional)") },
                                placeholder = { Text("e.g., روم 3، ڈاکٹر عائشہ") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ServiceCategory.entries.forEach { cat ->
                                    FilterChip(
                                        selected = newCategory == cat,
                                        onClick = { newCategory = cat },
                                        label = { Text(cat.displayName) }
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    if (newRoomName.isNotBlank()) {
                                        onAddDesk(newRoomName, newUrduName, newCategory)
                                        newRoomName = ""
                                        newUrduName = ""
                                        showAddForm = false
                                    }
                                },
                                enabled = newRoomName.isNotBlank(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("confirm_add_desk_btn"),
                                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                            ) {
                                Text("Save Room")
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        desks.forEach { desk ->
                            val isSelected = desk.id == activeDeskId
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        onSelectDesk(desk.id)
                                        onDismiss()
                                    }
                                    .testTag("desk_option_${desk.id}"),
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSelected) RoyalBlueSoft else ClinicalSurface,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) RoyalBlue else ClinicalBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isSelected) RoyalBlue else ClinicalSurfaceAlt),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MeetingRoom,
                                                contentDescription = null,
                                                tint = if (isSelected) Color.White else SlateMuted
                                            )
                                        }
                                        Column {
                                            Text(
                                                text = desk.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = InkDark
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            CategoryBadge(category = desk.category)
                                        }
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Active Desk",
                                            tint = RoyalBlue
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
}

@Composable
fun TvPairingDialog(
    serverStatus: LanServerStatus,
    remoteSnapshot: RemoteTvSnapshot?,
    onOpenLocalTv: () -> Unit,
    onConnectRemoteHost: (String) -> Unit,
    onDisconnectRemote: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var hostIpInput by remember { mutableStateOf(remoteSnapshot?.hostAddress ?: "") }
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.CastConnected, contentDescription = null, tint = RoyalBlue)
                Text("Waiting Area TV Sync")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Option 1: Open TV URL in Smart TV browser
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = RoyalBlueSoft,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "1. Open on any Smart TV / Browser",
                            style = MaterialTheme.typography.labelLarge,
                            color = DeepIndigo
                        )
                        Text(
                            text = "Keep this phone on clinic Wi-Fi and open this address on your TV or laptop browser:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkDark
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = serverStatus.url ?: "Wi-Fi not detected (port ${serverStatus.port})",
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = RoyalBlue,
                                modifier = Modifier.weight(1f)
                            )
                            if (serverStatus.url != null) {
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(serverStatus.url))
                                        copied = true
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy TV URL",
                                        tint = RoyalBlue
                                    )
                                }
                            }
                        }
                        if (copied) {
                            Text(
                                text = "Copied TV address!",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldLive
                            )
                        }
                    }
                }

                // Option 2: Connect THIS Android device to another Controller phone
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ClinicalSurfaceAlt,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "2. Pair this Android TV / Tablet to Doctor's Phone",
                            style = MaterialTheme.typography.labelLarge,
                            color = InkDark
                        )
                        OutlinedTextField(
                            value = hostIpInput,
                            onValueChange = { hostIpInput = it },
                            label = { Text("Doctor Phone IP") },
                            placeholder = { Text("e.g. 192.168.1.25") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onConnectRemoteHost(hostIpInput)
                                    onDismiss()
                                },
                                enabled = hostIpInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Connect as TV")
                            }
                            if (remoteSnapshot != null) {
                                OutlinedButton(
                                    onClick = {
                                        onDisconnectRemote()
                                        onDismiss()
                                    }
                                ) {
                                    Text("Unpair")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onOpenLocalTv()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = InkDark)
            ) {
                Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open TV View Here")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
