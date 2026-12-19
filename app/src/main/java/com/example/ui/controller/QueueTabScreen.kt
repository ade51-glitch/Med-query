package com.example.ui.controller

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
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
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.ClinicQueueUiState

private enum class QueueFilterTab(val label: String) {
    WAITING("Waiting"),
    DONE("Served/Done"),
    NO_SHOW("No-Show")
}

@Composable
fun QueueTabScreen(
    state: ClinicQueueUiState,
    onCallToken: (Long) -> Unit,
    onMarkTokenNoShow: (Long) -> Unit,
    onRecallToken: (Long) -> Unit,
    onUpdateTokenPayment: (Long, Int, PaymentStatus, PaymentMethod) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(QueueFilterTab.WAITING) }
    var searchQuery by remember { mutableStateOf("") }
    var editingPaymentToken by remember { mutableStateOf<TokenItem?>(null) }

    val baseList = when (selectedFilter) {
        QueueFilterTab.WAITING -> state.allWaitingTokens
        QueueFilterTab.DONE -> state.doneTokens
        QueueFilterTab.NO_SHOW -> state.noShowTokens
    }

    val displayedTokens = remember(baseList, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) baseList
        else baseList.filter { token ->
            token.tokenNumber.toString().contains(q, ignoreCase = true) ||
                token.patientName.contains(q, ignoreCase = true) ||
                token.deskName.contains(q, ignoreCase = true)
        }
    }

    val avgWaitMins = remember(state.doneTokens) {
        val waits = state.doneTokens.mapNotNull { t ->
            t.calledAtMillis?.let { ((it - t.issuedAtMillis) / 60_000L).coerceAtLeast(0L) }
        }
        if (waits.isEmpty()) 0L else waits.average().toLong()
    }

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
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column {
                    Text(
                        text = "Queue",
                        style = MaterialTheme.typography.headlineLarge,
                        color = Color.White
                    )
                    Text(
                        text = "${state.allWaitingTokens.size} waiting · ${state.doneTokens.size} served · Avg wait ${avgWaitMins}m",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }

                // Daily Quick Stats Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatMiniChip("Waiting", state.allWaitingTokens.size.toString(), Modifier.weight(1f))
                    StatMiniChip("Served", state.doneTokens.size.toString(), Modifier.weight(1f))
                    StatMiniChip("No-Show", state.noShowTokens.size.toString(), Modifier.weight(1f))
                    StatMiniChip("Avg Wait", "${avgWaitMins}m", Modifier.weight(1f))
                }
            }
        }

        // Segmented Filter Bar
        Surface(
            color = ClinicalSurface,
            border = BorderStroke(1.dp, ClinicalBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QueueFilterTab.entries.forEach { tab ->
                        val count = when (tab) {
                            QueueFilterTab.WAITING -> state.allWaitingTokens.size
                            QueueFilterTab.DONE -> state.doneTokens.size
                            QueueFilterTab.NO_SHOW -> state.noShowTokens.size
                        }
                        val selected = selectedFilter == tab
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) RoyalBlue else ClinicalSurfaceAlt,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedFilter = tab }
                                .testTag("queue_filter_${tab.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${tab.label} ($count)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else InkDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search token #, patient, or room...") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = SlateMuted)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = ClinicalBorder,
                        focusedBorderColor = RoyalBlue,
                        unfocusedContainerColor = ClinicalCanvas,
                        focusedContainerColor = ClinicalSurface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("queue_search_input")
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Daily Revenue & Payment Summary Card
            if (state.allTokens.isNotEmpty() && searchQuery.isBlank()) {
                item {
                    PaymentSummaryCard(state = state)
                }
            }

            if (state.currentServing != null && selectedFilter == QueueFilterTab.WAITING && searchQuery.isBlank()) {
                item {
                    val current = state.currentServing
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RoyalBlueSoft,
                        border = BorderStroke(1.5.dp, RoyalBlue.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = RoyalBlue
                                ) {
                                    Text(
                                        text = current.tokenNumber.toString(),
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "NOW AT DESK",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RoyalBlue,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = buildString {
                                            append(current.deskName)
                                            if (current.patientName.isNotBlank()) {
                                                append(" · ${current.patientName}")
                                            }
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = InkDark
                                    )
                                }
                            }
                            CategoryBadge(category = current.category)
                        }
                    }
                }
            }

            if (displayedTokens.isEmpty()) {
                item {
                    QueueEmptyState(filter = selectedFilter, isSearching = searchQuery.isNotBlank())
                }
            } else {
                items(
                    items = displayedTokens,
                    key = { it.id }
                ) { token ->
                    QueueTokenCard(
                        token = token,
                        nowMillis = state.nowMillis,
                        onCallNow = { onCallToken(token.id) },
                        onMarkNoShow = { onMarkTokenNoShow(token.id) },
                        onRecallToQueue = { onRecallToken(token.id) },
                        onEditPayment = { editingPaymentToken = token }
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    editingPaymentToken?.let { target ->
        EditPaymentDialog(
            token = target,
            onDismiss = { editingPaymentToken = null },
            onSave = { fee, status, method ->
                onUpdateTokenPayment(target.id, fee, status, method)
                editingPaymentToken = null
            }
        )
    }
}

@Composable
private fun PaymentSummaryCard(state: ClinicQueueUiState) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ClinicalSurface,
        border = BorderStroke(1.dp, ClinicalBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("payment_summary_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Payments,
                        contentDescription = null,
                        tint = EmeraldDark,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Today's Payments",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = InkDark
                    )
                }
                Text(
                    text = "${state.paidCount} paid · ${state.pendingCount} pending",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldSoft,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("COLLECTED", style = MaterialTheme.typography.labelSmall, color = EmeraldDark)
                        Text(
                            text = "Rs ${state.totalCollectedPkr}",
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = EmeraldDark
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AmberSoft,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("PENDING", style = MaterialTheme.typography.labelSmall, color = AmberDark)
                        Text(
                            text = "Rs ${state.totalPendingPkr}",
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = AmberDark
                        )
                    }
                }
            }
            val breakdown = buildList {
                if (state.cashTotalPkr > 0) add("Cash: Rs ${state.cashTotalPkr}")
                if (state.easypaisaTotalPkr > 0) add("Easypaisa: Rs ${state.easypaisaTotalPkr}")
                if (state.jazzcashTotalPkr > 0) add("JazzCash: Rs ${state.jazzcashTotalPkr}")
                if (state.cardTotalPkr > 0) add("Card: Rs ${state.cardTotalPkr}")
            }
            if (breakdown.isNotEmpty()) {
                Text(
                    text = breakdown.joinToString("  ·  "),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
        }
    }
}

@Composable
private fun EditPaymentDialog(
    token: TokenItem,
    onDismiss: () -> Unit,
    onSave: (Int, PaymentStatus, PaymentMethod) -> Unit
) {
    var feeText by remember(token.id) { mutableStateOf(token.feeAmount.toString()) }
    var status by remember(token.id) { mutableStateOf(token.paymentStatus) }
    var method by remember(token.id) {
        mutableStateOf(
            if (token.paymentMethod == PaymentMethod.NONE) PaymentMethod.CASH else token.paymentMethod
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Payment · Token #${token.tokenNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = if (status == PaymentStatus.FREE) "0" else feeText,
                    onValueChange = { feeText = it.filter { ch -> ch.isDigit() }.take(7) },
                    enabled = status != PaymentStatus.FREE,
                    label = { Text("Fee Amount (PKR)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PaymentStatus.entries.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = RoyalBlueSoft,
                                selectedLabelColor = RoyalBlue
                            )
                        )
                    }
                }
                if (status == PaymentStatus.PAID) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Payment Method", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(PaymentMethod.CASH, PaymentMethod.EASYPAISA).forEach { m ->
                                FilterChip(
                                    selected = method == m,
                                    onClick = { method = m },
                                    label = { Text(m.label) }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(PaymentMethod.JAZZCASH, PaymentMethod.CARD).forEach { m ->
                                FilterChip(
                                    selected = method == m,
                                    onClick = { method = m },
                                    label = { Text(m.label) }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val fee = if (status == PaymentStatus.FREE) 0 else feeText.toIntOrNull() ?: 0
                    val finalMethod = if (status == PaymentStatus.PAID) method else PaymentMethod.NONE
                    onSave(fee, status, finalMethod)
                },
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

@Composable
private fun StatMiniChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.14f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 7.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = Color.White
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun QueueTokenCard(
    token: TokenItem,
    nowMillis: Long,
    onCallNow: () -> Unit,
    onMarkNoShow: () -> Unit,
    onRecallToQueue: () -> Unit,
    onEditPayment: () -> Unit
) {
    val (badgeBg, badgeFg) = when (token.status) {
        TokenStatus.WAITING -> RoyalBlueSoft to RoyalBlue
        TokenStatus.SERVING -> RoyalBlue to Color.White
        TokenStatus.DONE -> EmeraldSoft to EmeraldDark
        TokenStatus.NO_SHOW -> CrimsonSoft to CrimsonDark
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ClinicalSurface,
        border = BorderStroke(1.dp, ClinicalBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("queue_item_${token.tokenNumber}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = badgeBg
                    ) {
                        Text(
                            text = "#${token.tokenNumber}",
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = buildString {
                                append(token.deskName)
                                if (token.patientName.isNotBlank()) {
                                    append(" · ${token.patientName}")
                                }
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = InkDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = when (token.status) {
                            TokenStatus.WAITING -> "Issued ${TimeFormatters.formatShortTime(token.issuedAtMillis)} · ${TimeFormatters.formatWaitDuration(token.issuedAtMillis, nowMillis)}"
                            TokenStatus.DONE -> "Served ${TimeFormatters.formatShortTime(token.completedAtMillis ?: token.calledAtMillis ?: token.issuedAtMillis)}"
                            TokenStatus.NO_SHOW -> "Skipped ${TimeFormatters.formatShortTime(token.completedAtMillis ?: token.issuedAtMillis)}"
                            TokenStatus.SERVING -> "At desk now"
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateMuted
                        )
                        val (payBg, payFg, payLabel) = when (token.paymentStatus) {
                            PaymentStatus.PAID -> Triple(EmeraldSoft, EmeraldDark, "Paid Rs ${token.feeAmount} · ${token.paymentMethod.label}")
                            PaymentStatus.PENDING -> Triple(AmberSoft, AmberDark, "Pending Rs ${token.feeAmount} · Tap to update")
                            PaymentStatus.FREE -> Triple(RoyalBlueSoft, RoyalBlue, "Free")
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = payBg,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onEditPayment)
                                .testTag("queue_pay_badge_${token.tokenNumber}")
                        ) {
                            Text(
                                text = payLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = payFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                CategoryBadge(category = token.category)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (token.status) {
                    TokenStatus.WAITING -> {
                        OutlinedButton(
                            onClick = onMarkNoShow,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CrimsonNoShow.copy(alpha = 0.4f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonNoShow),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("queue_noshow_${token.tokenNumber}")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("No-Show")
                        }
                        Button(
                            onClick = onCallNow,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("queue_call_${token.tokenNumber}")
                        ) {
                            Icon(Icons.Rounded.Campaign, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Call Now")
                        }
                    }

                    TokenStatus.DONE -> {
                        OutlinedButton(
                            onClick = onCallNow,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("queue_recall_done_${token.tokenNumber}")
                        ) {
                            Icon(Icons.Rounded.Campaign, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Call Again")
                        }
                    }

                    TokenStatus.NO_SHOW -> {
                        OutlinedButton(
                            onClick = onRecallToQueue,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("recall_to_queue_${token.tokenNumber}")
                        ) {
                            Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Back to Queue")
                        }
                        Button(
                            onClick = onCallNow,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = InkDark),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("call_noshow_now_${token.tokenNumber}")
                        ) {
                            Icon(Icons.Rounded.Campaign, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Call Now")
                        }
                    }

                    TokenStatus.SERVING -> Unit
                }
            }
        }
    }
}

@Composable
private fun QueueEmptyState(filter: QueueFilterTab, isSearching: Boolean) {
    val (icon, title, subtitle) = if (isSearching) {
        Triple(
            Icons.Rounded.Search,
            "No Matching Tokens",
            "Try searching a different token number, patient name, or room."
        )
    } else {
        when (filter) {
            QueueFilterTab.WAITING -> Triple(
                Icons.Rounded.Schedule,
                "No Waiting Patients",
                "New tokens issued at reception will appear here in order."
            )
            QueueFilterTab.DONE -> Triple(
                Icons.Rounded.CheckCircle,
                "No Served Tokens Yet",
                "Completed consultations appear here for quick lookup."
            )
            QueueFilterTab.NO_SHOW -> Triple(
                Icons.Rounded.PersonOff,
                "No Absent Patients",
                "Patients marked No-Show can be recalled into the queue anytime."
            )
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ClinicalSurface,
        border = BorderStroke(1.dp, ClinicalBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SlateMuted,
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = InkDark
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )
        }
    }
}
