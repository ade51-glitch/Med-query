package com.example.ui.controller

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AccountingCalculator
import com.example.data.model.AccountingSummary
import com.example.data.model.DailyClosingRecord
import com.example.data.model.DoctorShareRow
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseItem
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentUpdateRequest
import com.example.data.model.ReportRange
import com.example.data.model.TokenItem
import com.example.ui.components.CategoryBadge
import com.example.ui.theme.AmberDark
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.ClinicalBorder
import com.example.ui.theme.ClinicalCanvas
import com.example.ui.theme.ClinicalSurface
import com.example.ui.theme.ClinicalSurfaceAlt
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
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.ClinicQueueUiState
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AccountsSubTab(val label: String) {
    SUMMARY("Summary"),
    DUES("Dues"),
    CASHBOOK("Cashbook"),
    DOCTORS("Doctors")
}

@Composable
fun AccountsTabScreen(
    state: ClinicQueueUiState,
    onUpdateTokenPayment: (PaymentUpdateRequest) -> Unit,
    onAddExpense: (String, ExpenseCategory, Int, PaymentMethod, String) -> Unit,
    onDeleteExpense: (Long) -> Unit,
    onSaveDailyClosing: (String, Int, Int, String) -> Unit,
    onDeleteClosing: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val todayKey = remember { AccountingCalculator.todayDateKey() }

    var activeSubTab by remember { mutableStateOf(AccountsSubTab.SUMMARY) }
    var selectedRange by remember { mutableStateOf(ReportRange.TODAY) }
    var customFromKey by remember { mutableStateOf(todayKey) }
    var customToKey by remember { mutableStateOf(todayKey) }

    var editingPaymentToken by remember { mutableStateOf<TokenItem?>(null) }
    var pendingDeleteExpense by remember { mutableStateOf<ExpenseItem?>(null) }
    var pendingDeleteClosing by remember { mutableStateOf<DailyClosingRecord?>(null) }

    val rangeBounds = remember(selectedRange, customFromKey, customToKey, todayKey) {
        AccountingCalculator.rangeBounds(selectedRange, customFromKey, customToKey)
    }
    val rangeLabel = remember(selectedRange, customFromKey, customToKey, todayKey) {
        AccountingCalculator.rangeDisplayLabel(selectedRange, customFromKey, customToKey)
    }

    val allTokens = remember(
        state.currentServing,
        state.allWaitingTokens,
        state.doneTokens,
        state.noShowTokens
    ) { state.allTokens }

    val filteredTokens = remember(allTokens, rangeBounds) {
        AccountingCalculator.filterTokens(allTokens, rangeBounds)
    }
    val filteredExpenses = remember(state.expenses, rangeBounds) {
        AccountingCalculator.filterExpenses(state.expenses, rangeBounds)
            .sortedByDescending { it.spentAtMillis }
    }
    val summary = remember(rangeLabel, filteredTokens, filteredExpenses) {
        AccountingCalculator.summarize(rangeLabel, filteredTokens, filteredExpenses)
    }
    val doctorShares = remember(filteredTokens, state.desks) {
        AccountingCalculator.calculateDoctorShares(filteredTokens, state.desks)
    }
    val duesTokens = remember(filteredTokens) {
        filteredTokens.filter { it.dueAmount > 0 }.sortedByDescending { it.issuedAtMillis }
    }
    val latestClosing = remember(state.closings) {
        state.closings.maxByOrNull { it.dateKey }
    }

    val csvExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val csv = AccountingCalculator.buildExcelCsv(
                clinicName = state.settings.clinicName,
                summary = summary,
                tokens = filteredTokens,
                expenses = filteredExpenses,
                doctorShares = doctorShares
            )
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(csv.toByteArray(StandardCharsets.UTF_8))
            } ?: error("Could not open file output stream")
        }.onSuccess {
            onShowMessage("Excel CSV report saved")
        }.onFailure { err ->
            onShowMessage("Export failed: ${err.message ?: "Unknown error"}")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClinicalCanvas)
    ) {
        // Gradient Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(DeepIndigo, Color(0xFF1E3A8A)))
                )
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Accounts & Reports",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "${state.settings.clinicName} · $rangeLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.White.copy(alpha = 0.14f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "NET PROFIT",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 9.sp
                            )
                            Text(
                                text = "Rs ${summary.netProfit}",
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = if (summary.netProfit >= 0) Color(0xFF86EFAC) else Color(0xFFFCA5A5),
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                // Period Filter Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ReportRange.entries.forEach { range ->
                        val selected = selectedRange == range
                        FilterChip(
                            selected = selected,
                            onClick = { selectedRange = range },
                            label = {
                                Text(
                                    text = range.label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color.White,
                                selectedLabelColor = DeepIndigo,
                                containerColor = Color.White.copy(alpha = 0.12f),
                                labelColor = Color.White
                            ),
                            border = null,
                            modifier = Modifier.testTag("accounts_range_${range.name.lowercase()}")
                        )
                    }
                }

                if (selectedRange == ReportRange.CUSTOM) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customFromKey,
                            onValueChange = { customFromKey = it.take(10) },
                            label = { Text("From (YYYY-MM-DD)", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("accounts_custom_from"),
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = JetBrainsMono,
                                color = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = customToKey,
                            onValueChange = { customToKey = it.take(10) },
                            label = { Text("To (YYYY-MM-DD)", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("accounts_custom_to"),
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = JetBrainsMono,
                                color = Color.White
                            )
                        )
                    }
                }
            }
        }

        // Sub-Tab Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClinicalSurface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AccountsSubTab.entries.forEach { tab ->
                val selected = activeSubTab == tab
                val label = when (tab) {
                    AccountsSubTab.DUES -> if (duesTokens.isNotEmpty()) "Dues (${duesTokens.size})" else "Dues"
                    else -> tab.label
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) RoyalBlue else ClinicalSurfaceAlt,
                    border = if (selected) null else BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { activeSubTab = tab }
                        .testTag("accounts_subtab_${tab.name.lowercase()}")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color.White else InkDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Sub-Tab Content
        when (activeSubTab) {
            AccountsSubTab.SUMMARY -> SummarySection(
                summary = summary,
                duesCount = duesTokens.size,
                expenseCount = filteredExpenses.size,
                onExportCsv = {
                    val fileName = "clinic-report-${todayKey}.csv"
                    csvExporter.launch(fileName)
                },
                onPrintPdf = {
                    val html = AccountingCalculator.buildPrintableReportHtml(
                        clinicName = state.settings.clinicName,
                        summary = summary,
                        tokens = filteredTokens,
                        expenses = filteredExpenses,
                        doctorShares = doctorShares,
                        latestClosing = latestClosing
                    )
                    printHtmlReport(
                        context = context,
                        jobName = "Clinic Queue Report - $rangeLabel",
                        html = html,
                        onError = onShowMessage
                    )
                },
                onOpenDues = { activeSubTab = AccountsSubTab.DUES },
                onOpenCashbook = { activeSubTab = AccountsSubTab.CASHBOOK }
            )

            AccountsSubTab.DUES -> DuesSection(
                duesTokens = duesTokens,
                onCollectOrEdit = { editingPaymentToken = it }
            )

            AccountsSubTab.CASHBOOK -> CashbookSection(
                todayKey = todayKey,
                allTokens = allTokens,
                allExpenses = state.expenses,
                filteredExpenses = filteredExpenses,
                closings = state.closings,
                onAddExpense = onAddExpense,
                onRequestDeleteExpense = { pendingDeleteExpense = it },
                onSaveDailyClosing = onSaveDailyClosing,
                onRequestDeleteClosing = { pendingDeleteClosing = it },
                onShowMessage = onShowMessage
            )

            AccountsSubTab.DOCTORS -> DoctorsShareSection(
                doctorShares = doctorShares,
                rangeLabel = rangeLabel
            )
        }
    }

    editingPaymentToken?.let { token ->
        EditPaymentDialog(
            token = token,
            onDismiss = { editingPaymentToken = null },
            onSave = { req ->
                onUpdateTokenPayment(req)
                editingPaymentToken = null
            }
        )
    }

    pendingDeleteExpense?.let { expense ->
        AlertDialog(
            onDismissRequest = { pendingDeleteExpense = null },
            title = { Text("Delete Expense?") },
            text = { Text("Remove \"${expense.title}\" (Rs ${expense.amount}) from Cashbook?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteExpense(expense.id)
                        pendingDeleteExpense = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonDark)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteExpense = null }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteClosing?.let { closing ->
        AlertDialog(
            onDismissRequest = { pendingDeleteClosing = null },
            title = { Text("Delete Closing Record?") },
            text = { Text("Remove daily closing report for ${closing.dateKey}?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteClosing(closing.dateKey)
                        pendingDeleteClosing = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonDark)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteClosing = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SummarySection(
    summary: AccountingSummary,
    duesCount: Int,
    expenseCount: Int,
    onExportCsv: () -> Unit,
    onPrintPdf: () -> Unit,
    onOpenDues: () -> Unit,
    onOpenCashbook: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Export Action Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPrintPdf,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DeepIndigo),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("accounts_print_pdf_btn")
                ) {
                    Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Print / PDF", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onExportCsv,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, RoyalBlue),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = RoyalBlue),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("accounts_export_csv_btn")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Excel CSV", maxLines = 1)
                }
            }
        }

        // KPI Grid (3 rows x 2 cards)
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                KpiCard(
                    label = "Net Collected",
                    value = "Rs ${summary.netCollected}",
                    sub = "${summary.paidCount} paid · ${summary.partialCount} partial",
                    bg = EmeraldSoft,
                    fg = EmeraldDark,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    label = "Pending Dues",
                    value = "Rs ${summary.pendingDues}",
                    sub = "$duesCount token(s) due",
                    bg = AmberSoft,
                    fg = AmberDark,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenDues)
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                KpiCard(
                    label = "Discounts",
                    value = "Rs ${summary.totalDiscounts}",
                    sub = "Concessions given",
                    bg = RoyalBlueSoft,
                    fg = RoyalBlue,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    label = "Refunds",
                    value = "Rs ${summary.totalRefunds}",
                    sub = "${summary.refundedCount} refunded",
                    bg = CrimsonSoft,
                    fg = CrimsonDark,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                KpiCard(
                    label = "Expenses",
                    value = "Rs ${summary.totalExpenses}",
                    sub = "$expenseCount cashbook entry",
                    bg = ClinicalSurface,
                    fg = InkDark,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenCashbook)
                )
                KpiCard(
                    label = "Net Profit",
                    value = "Rs ${summary.netProfit}",
                    sub = "Net collected - expenses",
                    bg = if (summary.netProfit >= 0) EmeraldSoft else CrimsonSoft,
                    fg = if (summary.netProfit >= 0) EmeraldDark else CrimsonDark,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Payment Method Breakdown Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ClinicalSurface,
                border = BorderStroke(1.dp, ClinicalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Payments, contentDescription = null, tint = RoyalBlue, modifier = Modifier.size(20.dp))
                        Text(
                            text = "Payment Method Breakdown",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = InkDark
                        )
                    }
                    HorizontalDivider(color = ClinicalBorder)
                    BreakdownRow("Cash Collected", "Rs ${summary.cashCollected}", InkDark)
                    BreakdownRow("Easypaisa", "Rs ${summary.easypaisaCollected}", RoyalBlue)
                    BreakdownRow("JazzCash", "Rs ${summary.jazzcashCollected}", RoyalBlue)
                    BreakdownRow("Card / Bank", "Rs ${summary.cardCollected}", RoyalBlue)
                    HorizontalDivider(color = ClinicalBorder)
                    BreakdownRow("Cash Refunds", "- Rs ${summary.cashRefunds}", CrimsonDark)
                    BreakdownRow("Cash Expenses", "- Rs ${summary.cashExpenses}", CrimsonDark)
                    BreakdownRow("Total Tokens", "${summary.tokenCount} (${summary.freeCount} free)", SlateMuted)
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun DuesSection(
    duesTokens: List<TokenItem>,
    onCollectOrEdit: (TokenItem) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (duesTokens.isEmpty()) {
            item {
                AccountsEmptyCard(
                    icon = Icons.Rounded.CheckCircle,
                    title = "All Clear — No Pending Dues",
                    subtitle = "No unpaid or partially paid tokens in this date range."
                )
            }
        } else {
            item {
                val totalDue = duesTokens.sumOf { it.dueAmount }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmberSoft,
                    border = BorderStroke(1.dp, AmberDark.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${duesTokens.size} Pending / Partial Tokens",
                            fontWeight = FontWeight.Bold,
                            color = AmberDark
                        )
                        Text(
                            text = "Rs $totalDue Due",
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            color = AmberDark
                        )
                    }
                }
            }
            items(duesTokens, key = { it.id }) { token ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("due_item_${token.tokenNumber}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "#${token.tokenNumber}",
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    color = InkDark
                                )
                                Text(
                                    text = token.patientName.ifBlank { "Walk-in Patient" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = InkDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${token.deskName} · ${TimeFormatters.formatShortTime(token.issuedAtMillis)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                            Text(
                                text = "Paid Rs ${token.effectivePaidAmount} / ${token.feeAmount} · Due Rs ${token.dueAmount}",
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = AmberDark
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { onCollectOrEdit(token) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldDark),
                            modifier = Modifier.testTag("due_collect_${token.tokenNumber}")
                        ) {
                            Text("Collect", maxLines = 1)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun CashbookSection(
    todayKey: String,
    allTokens: List<TokenItem>,
    allExpenses: List<ExpenseItem>,
    filteredExpenses: List<ExpenseItem>,
    closings: List<DailyClosingRecord>,
    onAddExpense: (String, ExpenseCategory, Int, PaymentMethod, String) -> Unit,
    onRequestDeleteExpense: (ExpenseItem) -> Unit,
    onSaveDailyClosing: (String, Int, Int, String) -> Unit,
    onRequestDeleteClosing: (DailyClosingRecord) -> Unit,
    onShowMessage: (String) -> Unit
) {
    // Expense Form State
    var expTitle by remember { mutableStateOf("") }
    var expAmountText by remember { mutableStateOf("") }
    var expCategory by remember { mutableStateOf(ExpenseCategory.RENT) }
    var expMethod by remember { mutableStateOf(PaymentMethod.CASH) }
    var expNotes by remember { mutableStateOf("") }

    // Daily Closing Form State
    var closingDateKey by remember { mutableStateOf(todayKey) }
    var openingCashText by remember { mutableStateOf("0") }
    var actualDrawerText by remember { mutableStateOf("") }
    var closingNotes by remember { mutableStateOf("") }

    val closingPreview = remember(closingDateKey, openingCashText, actualDrawerText, closingNotes, allTokens, allExpenses) {
        AccountingCalculator.buildDailyClosingRecord(
            dateKey = closingDateKey,
            openingCash = openingCashText.toIntOrNull() ?: 0,
            actualDrawerCash = actualDrawerText.toIntOrNull() ?: 0,
            notes = closingNotes,
            tokens = allTokens,
            expenses = allExpenses
        )
    }
    val closingCashRefunds = remember(closingDateKey, allTokens, allExpenses) {
        val start = AccountingCalculator.dateKeyToStartMillis(closingDateKey) ?: 0L
        val end = AccountingCalculator.dateKeyToEndMillis(closingDateKey) ?: Long.MAX_VALUE
        val dayTokens = AccountingCalculator.filterTokens(allTokens, start to end)
        val dayExpenses = AccountingCalculator.filterExpenses(allExpenses, start to end)
        AccountingCalculator.summarize(closingDateKey, dayTokens, dayExpenses).cashRefunds
    }

    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Add Expense Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ClinicalSurface,
                border = BorderStroke(1.dp, ClinicalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.ReceiptLong, contentDescription = null, tint = RoyalBlue, modifier = Modifier.size(20.dp))
                        Text("Add Expense", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = InkDark)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = expTitle,
                            onValueChange = { expTitle = it.take(100) },
                            label = { Text("Expense Title") },
                            placeholder = { Text("e.g. Clinic Rent") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("expense_title_input")
                        )
                        OutlinedTextField(
                            value = expAmountText,
                            onValueChange = { expAmountText = it.filter { ch -> ch.isDigit() }.take(7) },
                            label = { Text("PKR") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(0.9f)
                                .testTag("expense_amount_input")
                        )
                    }

                    Text("Category", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ExpenseCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = expCategory == cat,
                                onClick = { expCategory = cat },
                                label = { Text(cat.label, fontSize = 12.sp) }
                            )
                        }
                    }

                    Text("Paid Via", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(PaymentMethod.CASH, PaymentMethod.EASYPAISA, PaymentMethod.JAZZCASH, PaymentMethod.CARD).forEach { m ->
                            FilterChip(
                                selected = expMethod == m,
                                onClick = { expMethod = m },
                                label = { Text(m.label, fontSize = 12.sp) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = expNotes,
                        onValueChange = { expNotes = it.take(200) },
                        label = { Text("Notes (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            val title = expTitle.trim()
                            val amt = expAmountText.toIntOrNull() ?: 0
                            if (title.isEmpty() || amt <= 0) {
                                onShowMessage("Enter expense title and amount > 0")
                                return@Button
                            }
                            onAddExpense(title, expCategory, amt, expMethod, expNotes.trim())
                            expTitle = ""
                            expAmountText = ""
                            expNotes = ""
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_expense_btn")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Record Expense")
                    }
                }
            }
        }

        // End-of-Day Cash Reconciliation Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ClinicalSurface,
                border = BorderStroke(1.dp, ClinicalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null, tint = EmeraldDark, modifier = Modifier.size(20.dp))
                        Text("Daily Closing (Cash Reconciliation)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = InkDark)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = closingDateKey,
                            onValueChange = { closingDateKey = it.take(10) },
                            label = { Text("Date (YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1.1f)
                        )
                        OutlinedTextField(
                            value = openingCashText,
                            onValueChange = { openingCashText = it.filter { ch -> ch.isDigit() }.take(7) },
                            label = { Text("Opening Cash") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ClinicalSurfaceAlt,
                        border = BorderStroke(1.dp, ClinicalBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            BreakdownRow("Cash Collected", "Rs ${closingPreview.cashCollected}", EmeraldDark)
                            BreakdownRow("Cash Refunds", "- Rs $closingCashRefunds", CrimsonDark)
                            BreakdownRow("Cash Expenses", "- Rs ${closingPreview.cashExpenses}", CrimsonDark)
                            BreakdownRow("Digital (EP/JC/Card)", "Rs ${closingPreview.easypaisaCollected + closingPreview.jazzcashCollected + closingPreview.cardCollected}", RoyalBlue)
                            HorizontalDivider(color = ClinicalBorder)
                            BreakdownRow("Expected Drawer Cash", "Rs ${closingPreview.expectedDrawerCash}", InkDark, bold = true)
                        }
                    }

                    OutlinedTextField(
                        value = actualDrawerText,
                        onValueChange = { actualDrawerText = it.filter { ch -> ch.isDigit() }.take(8) },
                        label = { Text("Actual Drawer Cash Counted (PKR)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("closing_actual_cash_input")
                    )

                    if (actualDrawerText.isNotBlank()) {
                        val (varBg, varFg, varText) = when {
                            closingPreview.variance == 0 -> Triple(EmeraldSoft, EmeraldDark, "Exact Match (Variance Rs 0)")
                            closingPreview.variance > 0 -> Triple(RoyalBlueSoft, RoyalBlue, "Cash Excess: +Rs ${closingPreview.variance}")
                            else -> Triple(CrimsonSoft, CrimsonDark, "Cash Short: -Rs ${-closingPreview.variance}")
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = varBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = varText,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = varFg,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = closingNotes,
                        onValueChange = { closingNotes = it.take(300) },
                        label = { Text("Closing Notes (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            if (AccountingCalculator.dateKeyToStartMillis(closingDateKey) == null) {
                                onShowMessage("Use YYYY-MM-DD date format")
                                return@Button
                            }
                            if (actualDrawerText.isBlank()) {
                                onShowMessage("Enter actual cash counted in drawer")
                                return@Button
                            }
                            onSaveDailyClosing(
                                closingDateKey.trim(),
                                openingCashText.toIntOrNull() ?: 0,
                                actualDrawerText.toIntOrNull() ?: 0,
                                closingNotes.trim()
                            )
                            actualDrawerText = ""
                            closingNotes = ""
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldDark),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_closing_btn")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Daily Closing")
                    }
                }
            }
        }

        // Recorded Expenses List
        item {
            Text(
                text = "Expenses (${filteredExpenses.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = SlateMuted
            )
        }
        if (filteredExpenses.isEmpty()) {
            item {
                AccountsEmptyCard(
                    icon = Icons.Rounded.ReceiptLong,
                    title = "No Expenses Recorded",
                    subtitle = "Add clinic rent, bills, staff advance, or supplies above."
                )
            }
        } else {
            items(filteredExpenses, key = { "exp_${it.id}" }) { exp ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(exp.title, fontWeight = FontWeight.Bold, color = InkDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${exp.category.label} · ${exp.paymentMethod.label} · ${dateFmt.format(Date(exp.spentAtMillis))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                            if (exp.notes.isNotBlank()) {
                                Text(exp.notes, style = MaterialTheme.typography.bodySmall, color = SlateMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text(
                            text = "Rs ${exp.amount}",
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            color = CrimsonDark
                        )
                        IconButton(onClick = { onRequestDeleteExpense(exp) }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete expense",
                                tint = SlateMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        // Saved Closings History
        if (closings.isNotEmpty()) {
            item {
                Text(
                    text = "Saved Closings (${closings.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = SlateMuted
                )
            }
            items(closings.sortedByDescending { it.dateKey }, key = { "cls_${it.dateKey}" }) { cls ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(cls.dateKey, fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold, color = InkDark)
                            Text(
                                text = "Expected Rs ${cls.expectedDrawerCash} · Actual Rs ${cls.actualDrawerCash}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                            Text(
                                text = "Variance: ${if (cls.variance >= 0) "+Rs ${cls.variance}" else "-Rs ${-cls.variance}"} · Expenses Rs ${cls.totalExpenses}",
                                fontFamily = JetBrainsMono,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (cls.variance == 0) EmeraldDark else if (cls.variance > 0) RoyalBlue else CrimsonDark
                            )
                        }
                        IconButton(onClick = { onRequestDeleteClosing(cls) }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete closing",
                                tint = SlateMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun DoctorsShareSection(
    doctorShares: List<DoctorShareRow>,
    rangeLabel: String
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = RoyalBlueSoft,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Tip: Set each doctor/room's commission % inside More → Rooms. Period: $rangeLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = RoyalBlue,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (doctorShares.isEmpty()) {
            item {
                AccountsEmptyCard(
                    icon = Icons.Rounded.Groups,
                    title = "No Room Activity",
                    subtitle = "Doctor commission shares will calculate automatically when tokens are issued."
                )
            }
        } else {
            items(doctorShares, key = { it.deskId }) { row ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(row.deskName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = InkDark)
                                Text(
                                    text = "${row.totalPatients} patients (${row.completedCount} served)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted
                                )
                            }
                            CategoryBadge(category = row.category)
                        }
                        HorizontalDivider(color = ClinicalBorder)
                        BreakdownRow("Gross Collected", "Rs ${row.grossCollected}", InkDark)
                        if (row.refunds > 0) {
                            BreakdownRow("Refunds", "- Rs ${row.refunds}", CrimsonDark)
                        }
                        BreakdownRow("Net Revenue", "Rs ${row.netCollected}", RoyalBlue, bold = true)
                        BreakdownRow("Doctor Share (${row.commissionPercent}%)", "Rs ${row.doctorShare}", EmeraldDark, bold = true)
                        BreakdownRow("Clinic Share", "Rs ${row.clinicShare}", InkDark)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun KpiCard(
    label: String,
    value: String,
    sub: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.18f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label.uppercase(Locale.US),
                style = MaterialTheme.typography.labelSmall,
                color = fg.copy(alpha = 0.85f),
                fontWeight = FontWeight.Bold
            )
            Text(
                text = value,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BreakdownRow(
    label: String,
    value: String,
    valueColor: Color,
    bold: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = if (bold) InkDark else SlateMuted
        )
        Text(
            text = value,
            fontFamily = JetBrainsMono,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            color = valueColor,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun AccountsEmptyCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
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
            Icon(icon, contentDescription = null, tint = SlateMuted, modifier = Modifier.size(34.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, color = InkDark)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = SlateMuted)
        }
    }
}

private fun printHtmlReport(
    context: Context,
    jobName: String,
    html: String,
    onError: (String) -> Unit
) {
    runCatching {
        val webView = WebView(context)
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                    ?: return
                val adapter = webView.createPrintDocumentAdapter(jobName)
                printManager.print(
                    jobName,
                    adapter,
                    PrintAttributes.Builder()
                        .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                        .build()
                )
            }
        }
        webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }.onFailure { err ->
        onError("Print failed: ${err.message ?: "Unknown error"}")
    }
}
