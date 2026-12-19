package com.example.ui.controller

import android.content.Context
import android.content.Intent
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.ui.text.input.KeyboardType
import com.example.data.model.DeskRoom
import com.example.data.model.IssueTokenRequest
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenItem
import com.example.data.model.TokenStatus
import com.example.ui.components.CategoryBadge
import com.example.ui.theme.AmberDark
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.ClinicalBorder
import com.example.ui.theme.ClinicalCanvas
import com.example.ui.theme.ClinicalSurface
import com.example.ui.theme.ClinicalSurfaceAlt
import com.example.ui.theme.CrimsonDark
import com.example.ui.theme.CrimsonNoShow
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DeepIndigo
import com.example.ui.theme.EmeraldDark
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkDark
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueSoft
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SpaceGrotesk
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.ClinicQueueUiState

@Composable
fun TokensTabScreen(
    state: ClinicQueueUiState,
    onIssueToken: (IssueTokenRequest) -> Unit,
    onCallToken: (Long) -> Unit,
    onResetCounter: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedCategory by remember { mutableStateOf(state.activeDesk.category) }
    var selectedDeskId by remember(state.desks, selectedCategory) {
        val matchingDesk = state.desks.firstOrNull { it.category == selectedCategory }
            ?: state.activeDesk
        mutableStateOf(matchingDesk.id)
    }
    var patientNameInput by remember { mutableStateOf("") }
    var patientAgeInput by remember { mutableStateOf("") }
    var patientGenderInput by remember { mutableStateOf("") }
    var patientPhoneInput by remember { mutableStateOf("") }
    var showResetDialog by remember { mutableStateOf(false) }

    val selectedDesk = state.desks.firstOrNull { it.id == selectedDeskId } ?: state.activeDesk
    val defaultFeeForSelection = remember(selectedCategory, selectedDesk, state.settings) {
        state.settings.defaultFeeFor(selectedCategory, selectedDesk)
    }
    var feeInput by remember(defaultFeeForSelection) {
        mutableStateOf(defaultFeeForSelection.toString())
    }
    var discountInput by remember { mutableStateOf("") }
    var discountReasonInput by remember { mutableStateOf("") }
    var paidNowInput by remember { mutableStateOf("") }
    var paymentStatus by remember { mutableStateOf(PaymentStatus.PAID) }
    var paymentMethod by remember { mutableStateOf(PaymentMethod.CASH) }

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
                    text = "Tokens",
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White
                )
                Text(
                    text = "Reception Desk · Issue & Print Patient Slips",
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
            // Issue Token Control Card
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
                        Text(
                            text = "Service Category",
                            style = MaterialTheme.typography.labelLarge,
                            color = InkDark
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ServiceCategory.entries.forEach { category ->
                                FilterChip(
                                    selected = selectedCategory == category,
                                    onClick = { selectedCategory = category },
                                    label = { Text(category.displayName) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = RoyalBlueSoft,
                                        selectedLabelColor = RoyalBlue
                                    ),
                                    modifier = Modifier.testTag("token_cat_${category.name.lowercase()}")
                                )
                            }
                        }

                        OutlinedTextField(
                            value = patientNameInput,
                            onValueChange = { if (it.length <= 100) patientNameInput = it },
                            label = { Text("Patient Name (Optional)") },
                            placeholder = { Text("Leave blank for quick token") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("patient_name_input")
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = patientAgeInput,
                                onValueChange = { if (it.length <= 20) patientAgeInput = it },
                                label = { Text("Age") },
                                placeholder = { Text("e.g. 28, 6m") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(0.9f)
                                    .testTag("patient_age_input")
                            )
                            OutlinedTextField(
                                value = patientPhoneInput,
                                onValueChange = { if (it.length <= 24) patientPhoneInput = it },
                                label = { Text("Phone / WhatsApp") },
                                placeholder = { Text("0300-1234567") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .testTag("patient_phone_input")
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Gender (Optional)",
                                style = MaterialTheme.typography.labelLarge,
                                color = InkDark
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                listOf("Male", "Female", "Other").forEach { gender ->
                                    val selected = patientGenderInput == gender
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            patientGenderInput = if (selected) "" else gender
                                        },
                                        label = {
                                            Text(
                                                text = gender,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = RoyalBlueSoft,
                                            selectedLabelColor = RoyalBlue
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("patient_gender_${gender.lowercase()}")
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Assign Room / Counter",
                            style = MaterialTheme.typography.labelLarge,
                            color = InkDark
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.desks.forEach { desk ->
                                val isSelected = desk.id == selectedDesk.id
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) RoyalBlueSoft else ClinicalSurfaceAlt,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) RoyalBlue else Color.Transparent
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedDeskId = desk.id }
                                        .testTag("token_desk_${desk.id}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = desk.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) DeepIndigo else InkDark
                                        )
                                        CategoryBadge(category = desk.category)
                                    }
                                }
                            }
                        }

                        // Fee & Payment Billing Controls
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ClinicalSurfaceAlt,
                            border = BorderStroke(1.dp, ClinicalBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Payments,
                                        contentDescription = null,
                                        tint = RoyalBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Fee & Payment (PKR)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = InkDark
                                    )
                                }

                                val originalFeeVal = if (paymentStatus == PaymentStatus.FREE) 0 else feeInput.toIntOrNull() ?: 0
                                val discountVal = if (paymentStatus == PaymentStatus.FREE) 0 else (discountInput.toIntOrNull() ?: 0).coerceIn(0, originalFeeVal)
                                val netFeeVal = (originalFeeVal - discountVal).coerceAtLeast(0)
                                val paidNowVal = when (paymentStatus) {
                                    PaymentStatus.PARTIAL -> (paidNowInput.toIntOrNull() ?: 0).coerceIn(0, netFeeVal)
                                    PaymentStatus.PAID -> netFeeVal
                                    else -> 0
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedTextField(
                                        value = if (paymentStatus == PaymentStatus.FREE) "0" else feeInput,
                                        onValueChange = { raw ->
                                            feeInput = raw.filter { it.isDigit() }.take(7)
                                        },
                                        enabled = paymentStatus != PaymentStatus.FREE,
                                        label = { Text("Fee (Rs)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("token_fee_input")
                                    )
                                    OutlinedTextField(
                                        value = if (paymentStatus == PaymentStatus.FREE) "0" else discountInput,
                                        onValueChange = { raw ->
                                            discountInput = raw.filter { it.isDigit() }.take(7)
                                        },
                                        enabled = paymentStatus != PaymentStatus.FREE,
                                        label = { Text("Discount (Rs)") },
                                        placeholder = { Text("0") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("token_discount_input")
                                    )
                                }

                                if (discountVal > 0 && paymentStatus != PaymentStatus.FREE) {
                                    OutlinedTextField(
                                        value = discountReasonInput,
                                        onValueChange = { discountReasonInput = it.take(120) },
                                        label = { Text("Discount Reason (Optional)") },
                                        placeholder = { Text("e.g., Follow-up, Staff, Poor patient") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("token_discount_reason_input")
                                    )
                                    Text(
                                        text = "Net Payable: Rs $netFeeVal (Saved Rs $discountVal)",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = EmeraldDark
                                    )
                                }

                                val issueStatuses = listOf(
                                    PaymentStatus.PAID,
                                    PaymentStatus.PARTIAL,
                                    PaymentStatus.PENDING,
                                    PaymentStatus.FREE
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    issueStatuses.forEach { st ->
                                        FilterChip(
                                            selected = paymentStatus == st,
                                            onClick = { paymentStatus = st },
                                            label = {
                                                Text(
                                                    text = st.label,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    fontSize = 11.sp
                                                )
                                            },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = when (st) {
                                                    PaymentStatus.PAID -> EmeraldSoft
                                                    PaymentStatus.PARTIAL -> AmberSoft
                                                    PaymentStatus.PENDING -> AmberSoft
                                                    PaymentStatus.FREE -> RoyalBlueSoft
                                                    PaymentStatus.REFUNDED -> CrimsonSoft
                                                },
                                                selectedLabelColor = when (st) {
                                                    PaymentStatus.PAID -> EmeraldDark
                                                    PaymentStatus.PARTIAL -> AmberDark
                                                    PaymentStatus.PENDING -> AmberDark
                                                    PaymentStatus.FREE -> RoyalBlue
                                                    PaymentStatus.REFUNDED -> CrimsonDark
                                                }
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("pay_status_${st.name.lowercase()}")
                                        )
                                    }
                                }

                                if (paymentStatus == PaymentStatus.PARTIAL) {
                                    OutlinedTextField(
                                        value = paidNowInput,
                                        onValueChange = { raw ->
                                            paidNowInput = raw.filter { it.isDigit() }.take(7)
                                        },
                                        label = { Text("Paid Now (Rs)") },
                                        supportingText = {
                                            Text("Remaining due: Rs ${(netFeeVal - paidNowVal).coerceAtLeast(0)}")
                                        },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("token_paid_now_input")
                                    )
                                }

                                if (paymentStatus == PaymentStatus.PAID || paymentStatus == PaymentStatus.PARTIAL) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(
                                            listOf(PaymentMethod.CASH, PaymentMethod.EASYPAISA),
                                            listOf(PaymentMethod.JAZZCASH, PaymentMethod.CARD)
                                        ).forEach { pair ->
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                pair.forEach { method ->
                                                    FilterChip(
                                                        selected = paymentMethod == method,
                                                        onClick = { paymentMethod = method },
                                                        label = { Text(method.label, maxLines = 1) },
                                                        colors = FilterChipDefaults.filterChipColors(
                                                            selectedContainerColor = RoyalBlueSoft,
                                                            selectedLabelColor = RoyalBlue
                                                        ),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .testTag("pay_method_${method.name.lowercase()}")
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val originalFeeVal = if (paymentStatus == PaymentStatus.FREE) 0 else feeInput.toIntOrNull() ?: 0
                        val discountVal = if (paymentStatus == PaymentStatus.FREE) 0 else (discountInput.toIntOrNull() ?: 0).coerceIn(0, originalFeeVal)
                        val resolvedFee = (originalFeeVal - discountVal).coerceAtLeast(0)
                        val resolvedPaid = when (paymentStatus) {
                            PaymentStatus.PARTIAL -> (paidNowInput.toIntOrNull() ?: 0).coerceIn(0, resolvedFee)
                            PaymentStatus.PAID -> resolvedFee
                            else -> 0
                        }
                        Button(
                            onClick = {
                                onIssueToken(
                                    IssueTokenRequest(
                                        category = selectedCategory,
                                        desk = selectedDesk,
                                        patientName = patientNameInput,
                                        patientAge = patientAgeInput,
                                        patientGender = patientGenderInput,
                                        patientPhone = patientPhoneInput,
                                        originalFee = originalFeeVal,
                                        discountAmount = discountVal,
                                        discountReason = discountReasonInput,
                                        feeAmount = resolvedFee,
                                        paidAmount = if (paymentStatus == PaymentStatus.PARTIAL) resolvedPaid else -1,
                                        paymentStatus = paymentStatus,
                                        paymentMethod = if (paymentStatus == PaymentStatus.PAID || paymentStatus == PaymentStatus.PARTIAL) {
                                            paymentMethod
                                        } else {
                                            PaymentMethod.NONE
                                        }
                                    )
                                )
                                patientNameInput = ""
                                patientAgeInput = ""
                                patientGenderInput = ""
                                patientPhoneInput = ""
                                discountInput = ""
                                discountReasonInput = ""
                                paidNowInput = ""
                                paymentStatus = PaymentStatus.PAID
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                            contentPadding = PaddingValues(vertical = 16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("issue_new_token_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when (paymentStatus) {
                                    PaymentStatus.FREE -> "Issue Token #${state.settings.nextTokenNumber} · Free"
                                    PaymentStatus.PENDING -> "Issue #${state.settings.nextTokenNumber} · Due Rs $resolvedFee"
                                    PaymentStatus.PARTIAL -> "Issue #${state.settings.nextTokenNumber} · Paid Rs $resolvedPaid"
                                    PaymentStatus.REFUNDED -> "Issue #${state.settings.nextTokenNumber} · Refunded"
                                    PaymentStatus.PAID -> "Issue #${state.settings.nextTokenNumber} · Paid Rs $resolvedFee"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Digital / Printable Token Slip Preview
            item {
                val slipToken = state.latestIssuedToken
                val peopleAhead = if (slipToken != null) {
                    val waitingAhead = state.allWaitingTokens.count { it.tokenNumber < slipToken.tokenNumber }
                    val servingOffset = if (state.currentServing != null && slipToken.status != TokenStatus.SERVING) 1 else 0
                    waitingAhead + servingOffset
                } else {
                    state.allWaitingTokens.size
                }

                TokenSlipPreviewCard(
                    clinicName = state.settings.clinicName,
                    token = slipToken,
                    peopleAhead = peopleAhead,
                    onPrintSlip = { token ->
                        printThermalSlip(context, state.settings.clinicName, token, peopleAhead)
                    },
                    onShareSlip = { token ->
                        val paymentLine = when (token.paymentStatus) {
                            PaymentStatus.FREE -> "Fee: FREE"
                            PaymentStatus.PENDING -> "Fee: Rs ${token.feeAmount} (PENDING)"
                            PaymentStatus.PARTIAL -> "Paid: Rs ${token.effectivePaidAmount} / ${token.feeAmount} (DUE: Rs ${token.dueAmount})"
                            PaymentStatus.REFUNDED -> "Refunded: Rs ${token.effectiveRefundAmount}"
                            PaymentStatus.PAID -> "Fee: Rs ${token.feeAmount} (PAID · ${token.paymentMethod.label})"
                        }
                        val shareText = buildString {
                            appendLine("=== ${state.settings.clinicName} ===")
                            appendLine("TOKEN #${token.tokenNumber}")
                            if (token.patientName.isNotBlank()) {
                                appendLine("Patient: ${token.patientName}")
                            }
                            if (token.patientAgeGenderSummary.isNotBlank()) {
                                appendLine("Age / Gender: ${token.patientAgeGenderSummary}")
                            }
                            if (token.patientPhone.isNotBlank()) {
                                appendLine("Phone: ${token.patientPhone}")
                            }
                            appendLine("Room: ${token.deskName}")
                            appendLine("Service: ${token.category.displayName}")
                            if (token.discountAmount > 0) {
                                appendLine("Original Fee: Rs ${token.effectiveOriginalFee}")
                                appendLine("Discount: -Rs ${token.discountAmount}${if (token.discountReason.isNotBlank()) " (${token.discountReason})" else ""}")
                            }
                            appendLine(paymentLine)
                            appendLine("Issued: ${TimeFormatters.formatSlipDateTime(token.issuedAtMillis)}")
                            appendLine("Patients ahead: $peopleAhead")
                        }
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Token Slip"))
                    },
                    onCallNow = { token -> onCallToken(token.id) }
                )
            }

            // Reset Daily Token Counter
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Daily Token Counter",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkDark
                            )
                            Text(
                                text = "Next token number is #${state.settings.nextTokenNumber}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SlateMuted
                            )
                        }
                        OutlinedButton(
                            onClick = { showResetDialog = true },
                            border = BorderStroke(1.dp, CrimsonNoShow.copy(alpha = 0.5f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonNoShow),
                            modifier = Modifier.testTag("reset_counter_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Reset to 1")
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Daily Token Counter?") },
            text = {
                Text("Choose whether to reset only the next token number to #1, or clear today's full queue list and restart from #1.\n\nTip: Before clearing tokens, open Accounts tab to save your Daily Closing or export Excel CSV. Expenses and saved closings are never deleted.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onResetCounter(true)
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonNoShow),
                    modifier = Modifier.testTag("confirm_clear_and_reset_btn")
                ) {
                    Text("Clear Queue & Reset")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showResetDialog = false }) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = {
                            onResetCounter(false)
                            showResetDialog = false
                        },
                        modifier = Modifier.testTag("confirm_counter_only_reset_btn")
                    ) {
                        Text("Counter Only")
                    }
                }
            }
        )
    }
}

private fun escapeHtml(text: String): String = text
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

private fun printThermalSlip(
    context: Context,
    clinicName: String,
    token: TokenItem,
    peopleAhead: Int
) {
    val safeClinic = escapeHtml(clinicName)
    val safePatient = escapeHtml(token.patientName)
    val safeAgeGender = escapeHtml(token.patientAgeGenderSummary)
    val safePhone = escapeHtml(token.patientPhone)
    val safeDesk = escapeHtml(token.deskName)
    val safeCategory = escapeHtml(token.category.displayName)
    val paymentLabel = when (token.paymentStatus) {
        PaymentStatus.FREE -> "FREE"
        PaymentStatus.PENDING -> "Rs ${token.feeAmount} · PENDING"
        PaymentStatus.PARTIAL -> "Paid Rs ${token.effectivePaidAmount} / ${token.feeAmount} · DUE Rs ${token.dueAmount}"
        PaymentStatus.REFUNDED -> "REFUNDED Rs ${token.effectiveRefundAmount}"
        PaymentStatus.PAID -> "Rs ${token.feeAmount} · PAID (${escapeHtml(token.paymentMethod.label)})"
    }
    val discountHtml = if (token.discountAmount > 0) {
        "<div style='font-size:11px;color:#444;margin-top:4px;'>Fee Rs ${token.effectiveOriginalFee} · Discount -Rs ${token.discountAmount}${if (token.discountReason.isNotBlank()) " (${escapeHtml(token.discountReason)})" else ""}</div>"
    } else ""
    val html = """
        <html>
        <body style="font-family:sans-serif;text-align:center;padding:18px;max-width:280px;margin:auto;border:1px dashed #333;">
            <div style="font-size:13px;font-weight:700;letter-spacing:1px;text-transform:uppercase;">$safeClinic</div>
            <hr style="border:none;border-top:1px dashed #999;margin:10px 0;"/>
            <div style="font-size:12px;color:#555;">TOKEN NUMBER</div>
            <div style="font-size:52px;font-weight:900;margin:6px 0;">#${token.tokenNumber}</div>
            ${if (safePatient.isNotBlank()) "<div style='font-size:14px;font-weight:600;'>$safePatient</div>" else ""}
            ${if (safeAgeGender.isNotBlank()) "<div style='font-size:11px;color:#444;margin-top:2px;'>$safeAgeGender</div>" else ""}
            ${if (safePhone.isNotBlank()) "<div style='font-size:11px;color:#444;margin-top:1px;'>Tel: $safePhone</div>" else ""}
            <div style="font-size:15px;font-weight:700;margin-top:6px;">$safeDesk</div>
            <div style="font-size:12px;color:#444;">$safeCategory</div>
            $discountHtml
            <div style="font-size:12px;font-weight:700;margin-top:8px;padding:4px 8px;border:1px solid #333;display:inline-block;">$paymentLabel</div>
            <hr style="border:none;border-top:1px dashed #999;margin:12px 0;"/>
            <div style="font-size:11px;color:#555;">${escapeHtml(TimeFormatters.formatSlipDateTime(token.issuedAtMillis))}</div>
            <div style="font-size:12px;font-weight:700;margin-top:4px;">Patients ahead: $peopleAhead</div>
        </body>
        </html>
    """.trimIndent()

    val webView = WebView(context)
    webView.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView?, url: String?) {
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
            val adapter = webView.createPrintDocumentAdapter("Token_${token.tokenNumber}")
            printManager.print(
                "Clinic Token #${token.tokenNumber}",
                adapter,
                PrintAttributes.Builder().build()
            )
        }
    }
    webView.loadDataWithBaseURL(null, html, "text/HTML", "UTF-8", null)
}

@Composable
private fun TokenSlipPreviewCard(
    clinicName: String,
    token: TokenItem?,
    peopleAhead: Int,
    onPrintSlip: (TokenItem) -> Unit,
    onShareSlip: (TokenItem) -> Unit,
    onCallNow: (TokenItem) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = ClinicalSurface,
        border = BorderStroke(1.dp, ClinicalBorder),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("token_slip_preview")
    ) {
        if (token == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ConfirmationNumber,
                    contentDescription = null,
                    tint = SlateMuted,
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    text = "No Slip Preview Yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = InkDark
                )
                Text(
                    text = "Tap \"Issue New Token\" above to generate a digital patient slip.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = clinicName.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        letterSpacing = 1.2.sp,
                        color = SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "#${token.tokenNumber}",
                        fontFamily = SpaceGrotesk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 54.sp,
                        lineHeight = 58.sp,
                        color = InkDark
                    )
                    if (token.patientName.isNotBlank()) {
                        Text(
                            text = token.patientName,
                            style = MaterialTheme.typography.titleMedium,
                            color = RoyalBlue,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    val patientMetaLine = listOf(
                        token.patientAgeGenderSummary,
                        token.patientPhone.trim().takeIf { it.isNotEmpty() }?.let { "Tel: $it" }.orEmpty()
                    ).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (patientMetaLine.isNotEmpty()) {
                        Text(
                            text = patientMetaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    }
                    Text(
                        text = token.deskName,
                        style = MaterialTheme.typography.titleMedium,
                        color = InkDark
                    )
                    CategoryBadge(category = token.category)
                }

                // Perforated ticket divider
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                ) {
                    val y = size.height / 2f
                    drawLine(
                        color = ClinicalBorder,
                        start = Offset(24f, y),
                        end = Offset(size.width - 24f, y),
                        strokeWidth = 3f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                    )
                    drawCircle(color = ClinicalCanvas, radius = 18f, center = Offset(0f, y))
                    drawCircle(color = ClinicalCanvas, radius = 18f, center = Offset(size.width, y))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Issued", style = MaterialTheme.typography.bodyMedium, color = SlateMuted)
                        Text(
                            text = TimeFormatters.formatSlipDateTime(token.issuedAtMillis),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = InkDark
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Patients ahead", style = MaterialTheme.typography.bodyMedium, color = SlateMuted)
                        Text(
                            text = "$peopleAhead waiting",
                            fontFamily = JetBrainsMono,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = RoyalBlue
                        )
                    }
                    if (token.discountAmount > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Discount", style = MaterialTheme.typography.bodyMedium, color = SlateMuted)
                            Text(
                                text = "-Rs ${token.discountAmount}${if (token.discountReason.isNotBlank()) " · ${token.discountReason}" else ""}",
                                fontFamily = JetBrainsMono,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldDark
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Fee / Payment", style = MaterialTheme.typography.bodyMedium, color = SlateMuted)
                        val (payText, payColor) = when (token.paymentStatus) {
                            PaymentStatus.FREE -> "FREE" to RoyalBlue
                            PaymentStatus.PENDING -> "Rs ${token.feeAmount} · Pending" to AmberDark
                            PaymentStatus.PARTIAL -> "Paid Rs ${token.effectivePaidAmount} · Due Rs ${token.dueAmount}" to AmberDark
                            PaymentStatus.REFUNDED -> "Refunded Rs ${token.effectiveRefundAmount}" to CrimsonDark
                            PaymentStatus.PAID -> "Rs ${token.feeAmount} · Paid (${token.paymentMethod.label})" to EmeraldDark
                        }
                        Text(
                            text = payText,
                            fontFamily = JetBrainsMono,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = payColor
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onPrintSlip(token) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("print_slip_button")
                        ) {
                            Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Print", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onShareSlip(token) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("share_slip_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share", maxLines = 1)
                        }
                        Button(
                            onClick = { onCallNow(token) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = InkDark),
                            modifier = Modifier
                                .weight(1.1f)
                                .testTag("slip_call_now_button")
                        ) {
                            Icon(Icons.Rounded.Campaign, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Call", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
