package com.example.ui.controller

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.PrescriptionItem
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenItem
import com.example.ui.components.LiveSyncBadge
import com.example.ui.theme.ClinicalBorder
import com.example.ui.theme.ClinicalCanvas
import com.example.ui.theme.ClinicalSurface
import com.example.ui.theme.ClinicalSurfaceAlt
import com.example.ui.theme.CrimsonNoShow
import com.example.ui.theme.DeepIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.InkDark
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueSoft
import com.example.ui.theme.SlateBody
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SpaceGrotesk
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.ClinicQueueUiState

@Composable
fun CallTabScreen(
    state: ClinicQueueUiState,
    onCallNext: () -> Unit,
    onCallAgain: () -> Unit,
    onMarkDone: () -> Unit,
    onMarkNoShow: () -> Unit,
    onCallSpecificNumber: (String) -> Unit,
    onCallWaitingToken: (Long) -> Unit,
    onToggleSpeakOnMobile: (Boolean) -> Unit,
    onToggleDeskFilter: () -> Unit,
    onOpenTvDisplay: () -> Unit,
    onOpenTvPairing: () -> Unit,
    onOpenDeskPicker: () -> Unit,
    onBellClick: () -> Unit,
    onRetryCloudSync: () -> Unit = {},
    onSavePrescription: (PrescriptionItem, (PrescriptionItem) -> Unit) -> Unit = { _, _ -> },
    onDeletePrescription: (Long) -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var manualNumberInput by remember { mutableStateOf("") }
    var showRxTab by remember { mutableStateOf(false) }
    var rxAutoFillKey by remember { mutableStateOf(0L) }
    val keyboardController = LocalSoftwareKeyboardController.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClinicalCanvas)
    ) {
        // Clean Compact Top Header (matches video's clean top bar)
        Surface(
            color = ClinicalSurface,
            border = BorderStroke(1.dp, ClinicalBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 18.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Call",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = InkDark
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, ClinicalBorder),
                        modifier = Modifier.testTag("call_header_brand_logo")
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.brand_logo_medlab),
                            contentDescription = "ML Med Lab",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .height(22.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LiveSyncBadge(
                        darkSurface = false,
                        connectedClients = state.lanServerStatus.connectedClients
                    )
                    IconButton(
                        onClick = onBellClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(ClinicalSurfaceAlt)
                            .testTag("call_header_bell_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = "Play Chime Alert",
                            tint = InkDark
                        )
                    }
                }
            }
        }

        // Dedicated Doctor's Desk Mode Switcher: Queue Desk | Rx & Advisory
        Surface(
            color = ClinicalSurface,
            border = BorderStroke(1.dp, ClinicalBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (!showRxTab) RoyalBlue else ClinicalSurfaceAlt,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showRxTab = false }
                        .testTag("desk_tab_queue")
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Campaign,
                            contentDescription = null,
                            tint = if (!showRxTab) Color.White else SlateMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Queue Desk",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (!showRxTab) Color.White else SlateBody,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (showRxTab) RoyalBlue else ClinicalSurfaceAlt,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showRxTab = true }
                        .testTag("desk_tab_rx_advisory")
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MedicalServices,
                            contentDescription = null,
                            tint = if (showRxTab) Color.White else SlateMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Rx & Advisory (${state.prescriptions.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (showRxTab) Color.White else SlateBody,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (showRxTab) {
            PrescriptionTabContent(
                state = state,
                autoFillTokenKey = rxAutoFillKey,
                onSavePrescription = onSavePrescription,
                onDeletePrescription = onDeletePrescription,
                onShowMessage = onShowMessage,
                modifier = Modifier.fillMaxSize()
            )
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Persistent Cloud Sync Error Banner (only visible when an error occurs)
            if (state.syncError != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFFEE2E2),
                        border = BorderStroke(1.dp, CrimsonNoShow.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("call_sync_error_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = "Sync error",
                                tint = CrimsonNoShow,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Sync error: ${state.syncError}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CrimsonNoShow,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onRetryCloudSync,
                                enabled = !state.isRefreshingCloud,
                                modifier = Modifier.testTag("call_retry_sync_button")
                            ) {
                                Text(
                                    text = if (state.isRefreshingCloud) "..." else "Retry",
                                    color = CrimsonNoShow,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Active Desk Bar (matches video: Room name + Doctor subtitle on left, Change desk on right)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.activeDesk.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = InkDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${state.activeDesk.category.displayName} · ${state.settings.clinicName}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    TextButton(
                        onClick = onOpenDeskPicker,
                        modifier = Modifier.testTag("change_desk_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = RoyalBlue
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Change desk",
                            color = RoyalBlue,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Centered Vibrant Royal Blue Now Serving Hero Card
            item {
                NowServingHeroCard(
                    servingToken = state.currentServing,
                    nowMillis = state.nowMillis,
                    activeDeskCategory = state.activeDesk.category
                )
            }

            // 3 Action Tiles: Call again | Done (solid green circle) | No-show (solid red circle)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ActionTileButton(
                        title = "Call again",
                        icon = Icons.Rounded.Campaign,
                        iconTint = RoyalBlue,
                        solidBadge = false,
                        badgeBg = RoyalBlueSoft,
                        enabled = state.currentServing != null,
                        onClick = onCallAgain,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("call_again_button")
                    )
                    ActionTileButton(
                        title = "Done",
                        icon = Icons.Rounded.Check,
                        iconTint = Color.White,
                        solidBadge = true,
                        badgeBg = EmeraldLive,
                        enabled = state.currentServing != null,
                        onClick = onMarkDone,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("done_button")
                    )
                    ActionTileButton(
                        title = "No-show",
                        icon = Icons.Rounded.Close,
                        iconTint = Color.White,
                        solidBadge = true,
                        badgeBg = CrimsonNoShow,
                        enabled = state.currentServing != null,
                        onClick = onMarkNoShow,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("no_show_button")
                    )
                }
            }

            // Quick shortcut to open Prescription & Medicine Advisory for the active patient
            if (state.currentServing != null) {
                item {
                    Button(
                        onClick = {
                            rxAutoFillKey = System.nanoTime()
                            showRxTab = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RoyalBlueSoft,
                            contentColor = DeepIndigo
                        ),
                        border = BorderStroke(1.dp, RoyalBlue.copy(alpha = 0.35f)),
                        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("write_rx_for_serving_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MedicalServices,
                            contentDescription = null,
                            tint = RoyalBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Write Prescription & Advisory · Token #${state.currentServing.tokenNumber}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = DeepIndigo,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Primary Black CTA Button: Call next · [Next Token #]
            item {
                val nextToken = state.nextWaitingToken
                Button(
                    onClick = onCallNext,
                    enabled = nextToken != null,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = InkDark,
                        contentColor = Color.White,
                        disabledContainerColor = InkDark.copy(alpha = 0.28f),
                        disabledContentColor = Color.White.copy(alpha = 0.7f)
                    ),
                    contentPadding = PaddingValues(vertical = 15.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("call_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayCircle,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (nextToken != null) {
                            "Call next · ${nextToken.tokenNumber}"
                        } else {
                            "No waiting tokens"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Manual Call Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = manualNumberInput,
                        onValueChange = { value ->
                            if (value.all { it.isDigit() } && value.length <= 4) {
                                manualNumberInput = value
                            }
                        },
                        placeholder = {
                            Text(
                                text = "Call a number...",
                                color = SlateMuted
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (manualNumberInput.isNotBlank()) {
                                    onCallSpecificNumber(manualNumberInput)
                                    manualNumberInput = ""
                                    keyboardController?.hide()
                                }
                            }
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = ClinicalBorder,
                            focusedBorderColor = RoyalBlue,
                            unfocusedContainerColor = ClinicalSurface,
                            focusedContainerColor = ClinicalSurface
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_call_input")
                    )

                    Button(
                        onClick = {
                            if (manualNumberInput.isNotBlank()) {
                                onCallSpecificNumber(manualNumberInput)
                                manualNumberInput = ""
                                keyboardController?.hide()
                            }
                        },
                        enabled = manualNumberInput.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RoyalBlueSoft,
                            contentColor = RoyalBlue,
                            disabledContainerColor = ClinicalSurfaceAlt,
                            disabledContentColor = SlateMuted
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                        modifier = Modifier.testTag("manual_call_submit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Campaign,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Call", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Quick Toggles & TV Display / Wi-Fi TV Pairing Links
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                onToggleSpeakOnMobile(!state.settings.speakOnMobileController)
                            }
                            .testTag("speak_on_mobile_checkbox"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = state.settings.speakOnMobileController,
                            onCheckedChange = onToggleSpeakOnMobile,
                            colors = CheckboxDefaults.colors(checkedColor = RoyalBlue)
                        )
                        Text(
                            text = "Say the call on this device too (when there is no TV)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateBody,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onOpenTvDisplay)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("open_tv_display_link"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tv,
                                contentDescription = null,
                                tint = RoyalBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Open the TV display",
                                style = MaterialTheme.typography.labelLarge,
                                color = RoyalBlue,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = RoyalBlueSoft,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onOpenTvPairing)
                                .testTag("wifi_tv_pair_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CastConnected,
                                    contentDescription = null,
                                    tint = RoyalBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Smart TV Link",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = RoyalBlue,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Waiting List Preview Header + Desk Filter Chip
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Waiting (${state.waitingTokens.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkDark,
                        fontWeight = FontWeight.Bold
                    )

                    FilterChip(
                        selected = state.filterByActiveDesk,
                        onClick = onToggleDeskFilter,
                        label = {
                            Text(
                                text = if (state.filterByActiveDesk) "This Desk Only" else "All Rooms",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = RoyalBlueSoft,
                            selectedLabelColor = RoyalBlue
                        ),
                        modifier = Modifier.testTag("desk_queue_filter_chip")
                    )
                }
            }

            if (state.waitingTokens.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ClinicalSurface,
                        border = BorderStroke(1.dp, ClinicalBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = SlateMuted,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "No patients waiting",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkDark
                            )
                            Text(
                                text = "Issue a new token in the Tokens tab or call a specific number above.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SlateMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(
                    items = state.waitingTokens,
                    key = { it.id }
                ) { token ->
                    WaitingPreviewRow(
                        token = token,
                        nowMillis = state.nowMillis,
                        onQuickCall = { onCallWaitingToken(token.id) }
                    )
                }
            }

            item { Spacer(Modifier.height(10.dp)) }
        }
    }
}

@Composable
private fun NowServingHeroCard(
    servingToken: TokenItem?,
    nowMillis: Long,
    activeDeskCategory: ServiceCategory
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_serving_hero_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(RoyalBlue, DeepIndigo)
                    )
                )
                .padding(horizontal = 20.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "At your desk now",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.86f)
                )

                AnimatedContent(
                    targetState = servingToken?.tokenNumber,
                    transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.85f)) togetherWith fadeOut() },
                    label = "hero_token_number"
                ) { number ->
                    Text(
                        text = number?.toString() ?: "--",
                        fontFamily = SpaceGrotesk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 66.sp,
                        lineHeight = 70.sp,
                        color = Color.White,
                        modifier = Modifier.testTag("hero_token_number")
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = buildString {
                            append((servingToken?.category ?: activeDeskCategory).displayName)
                            if (!servingToken?.patientName.isNullOrBlank()) {
                                append(" · ${servingToken?.patientName}")
                            }
                            if (!servingToken?.patientAgeGenderSummary.isNullOrBlank()) {
                                append(" (${servingToken?.patientAgeGenderSummary})")
                            }
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }

                val subtext = if (servingToken != null) {
                    val calledMillis = servingToken.calledAtMillis ?: servingToken.issuedAtMillis
                    val elapsed = TimeFormatters.formatElapsedAgo(calledMillis, nowMillis)
                    "called on... $elapsed"
                } else {
                    "Desk clear · Ready to call next"
                }

                Text(
                    text = subtext,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.testTag("hero_called_subtext")
                )
            }
        }
    }
}

@Composable
private fun ActionTileButton(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    solidBadge: Boolean,
    badgeBg: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (enabled) ClinicalSurface else ClinicalSurfaceAlt,
        border = BorderStroke(1.dp, ClinicalBorder),
        shadowElevation = if (enabled) 1.dp else 0.dp
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (!enabled) ClinicalBorder.copy(alpha = 0.6f)
                        else if (solidBadge) badgeBg
                        else badgeBg
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (enabled) iconTint else SlateMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) InkDark else SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WaitingPreviewRow(
    token: TokenItem,
    nowMillis: Long,
    onQuickCall: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ClinicalSurface,
        border = BorderStroke(1.dp, ClinicalBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("waiting_row_${token.tokenNumber}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Royal Blue Vertical Accent Bar (matches video)
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(RoyalBlue)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = token.tokenNumber.toString(),
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = RoyalBlue
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = buildString {
                                append(token.category.displayName)
                                if (token.patientName.isNotBlank()) {
                                    append(" · ${token.patientName}")
                                }
                                if (token.patientAgeGenderSummary.isNotBlank()) {
                                    append(" (${token.patientAgeGenderSummary})")
                                }
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 14.5.sp,
                            color = InkDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${TimeFormatters.formatShortTime(token.issuedAtMillis)} · ${TimeFormatters.formatWaitDuration(token.issuedAtMillis, nowMillis)} · ${token.deskName}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onQuickCall,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("quick_call_token_${token.tokenNumber}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Campaign,
                        contentDescription = "Call Token ${token.tokenNumber}",
                        tint = SlateMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
