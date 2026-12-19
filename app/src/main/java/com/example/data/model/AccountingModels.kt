package com.example.data.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class ExpenseCategory(val label: String) {
    RENT("Rent"),
    UTILITIES("Utilities / Bills"),
    STAFF("Staff Advance"),
    SUPPLIES("Supplies"),
    OTHER("Other");

    companion object {
        fun fromString(value: String): ExpenseCategory =
            entries.firstOrNull {
                it.name.equals(value, ignoreCase = true) ||
                    it.label.equals(value, ignoreCase = true)
            } ?: OTHER
    }
}

data class ExpenseItem(
    val id: Long = 0L,
    val title: String,
    val category: ExpenseCategory = ExpenseCategory.OTHER,
    val amount: Int,
    val paymentMethod: PaymentMethod = PaymentMethod.CASH,
    val notes: String = "",
    val spentAtMillis: Long = System.currentTimeMillis()
)

data class DailyClosingRecord(
    val dateKey: String,
    val openingCash: Int = 0,
    val grossCollected: Int = 0,
    val cashCollected: Int = 0,
    val easypaisaCollected: Int = 0,
    val jazzcashCollected: Int = 0,
    val cardCollected: Int = 0,
    val totalDiscounts: Int = 0,
    val totalRefunds: Int = 0,
    val totalExpenses: Int = 0,
    val cashExpenses: Int = 0,
    val pendingDues: Int = 0,
    val expectedDrawerCash: Int = 0,
    val actualDrawerCash: Int = 0,
    val variance: Int = 0,
    val tokenCount: Int = 0,
    val notes: String = "",
    val closedAtMillis: Long = System.currentTimeMillis()
)

enum class ReportRange(val label: String) {
    TODAY("Today"),
    WEEK("7 Days"),
    MONTH("Month"),
    ALL("All"),
    CUSTOM("Custom")
}

data class DoctorShareRow(
    val deskId: Long,
    val deskName: String,
    val category: ServiceCategory,
    val totalPatients: Int,
    val completedCount: Int,
    val grossCollected: Int,
    val refunds: Int,
    val netCollected: Int,
    val commissionPercent: Int,
    val doctorShare: Int,
    val clinicShare: Int
)

data class AccountingSummary(
    val rangeLabel: String,
    val tokenCount: Int,
    val paidCount: Int,
    val partialCount: Int,
    val pendingCount: Int,
    val freeCount: Int,
    val refundedCount: Int,
    val grossCollected: Int,
    val cashCollected: Int,
    val easypaisaCollected: Int,
    val jazzcashCollected: Int,
    val cardCollected: Int,
    val cashRefunds: Int,
    val totalDiscounts: Int,
    val totalRefunds: Int,
    val pendingDues: Int,
    val totalExpenses: Int,
    val cashExpenses: Int,
    val netCollected: Int,
    val netProfit: Int
) {
    val digitalCollected: Int get() = easypaisaCollected + jazzcashCollected + cardCollected
}

data class NormalizedBilling(
    val feeAmount: Int,
    val originalFee: Int,
    val discountAmount: Int,
    val discountReason: String,
    val paidAmount: Int,
    val refundAmount: Int,
    val refundReason: String,
    val refundedAtMillis: Long?,
    val paymentStatus: PaymentStatus,
    val paymentMethod: PaymentMethod
)

data class IssueTokenRequest(
    val category: ServiceCategory,
    val desk: DeskRoom,
    val patientName: String = "",
    val patientAge: String = "",
    val patientGender: String = "",
    val patientPhone: String = "",
    val originalFee: Int = 0,
    val discountAmount: Int = 0,
    val discountReason: String = "",
    val feeAmount: Int = 0,
    val paidAmount: Int = -1,
    val paymentStatus: PaymentStatus = PaymentStatus.PAID,
    val paymentMethod: PaymentMethod = PaymentMethod.CASH
)

data class PaymentUpdateRequest(
    val tokenId: Long,
    val originalFee: Int = 0,
    val discountAmount: Int = 0,
    val discountReason: String = "",
    val feeAmount: Int = 0,
    val paidAmount: Int = -1,
    val refundAmount: Int = 0,
    val refundReason: String = "",
    val paymentStatus: PaymentStatus = PaymentStatus.PAID,
    val paymentMethod: PaymentMethod = PaymentMethod.CASH
)

object TokenBillingMath {
    private const val MAX_FEE = 1_000_000

    fun normalize(
        feeAmount: Int,
        paymentStatus: PaymentStatus,
        paymentMethod: PaymentMethod,
        originalFee: Int = 0,
        discountAmount: Int = 0,
        discountReason: String = "",
        paidAmount: Int = -1,
        refundAmount: Int = 0,
        refundReason: String = "",
        existingRefundedAtMillis: Long? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): NormalizedBilling {
        val safeReason = discountReason.trim().take(120)
        val safeRefundReason = refundReason.trim().take(120)

        if (paymentStatus == PaymentStatus.FREE) {
            return NormalizedBilling(
                feeAmount = 0,
                originalFee = originalFee.coerceIn(0, MAX_FEE),
                discountAmount = 0,
                discountReason = safeReason,
                paidAmount = 0,
                refundAmount = 0,
                refundReason = "",
                refundedAtMillis = null,
                paymentStatus = PaymentStatus.FREE,
                paymentMethod = PaymentMethod.NONE
            )
        }

        val safeDiscount = discountAmount.coerceIn(0, MAX_FEE)
        val baseOriginal = when {
            originalFee > 0 -> originalFee.coerceIn(0, MAX_FEE)
            safeDiscount > 0 -> (feeAmount.coerceAtLeast(0) + safeDiscount).coerceIn(0, MAX_FEE)
            else -> feeAmount.coerceIn(0, MAX_FEE)
        }
        val effectiveDiscount = safeDiscount.coerceAtMost(baseOriginal)
        val netFee = when {
            originalFee > 0 || safeDiscount > 0 -> (baseOriginal - effectiveDiscount).coerceIn(0, MAX_FEE)
            else -> feeAmount.coerceIn(0, MAX_FEE)
        }

        val safeMethod = when (paymentStatus) {
            PaymentStatus.PENDING, PaymentStatus.FREE -> PaymentMethod.NONE
            PaymentStatus.PAID, PaymentStatus.PARTIAL, PaymentStatus.REFUNDED ->
                if (paymentMethod == PaymentMethod.NONE) PaymentMethod.CASH else paymentMethod
        }

        val resolvedPaid = when (paymentStatus) {
            PaymentStatus.PENDING, PaymentStatus.FREE -> 0
            PaymentStatus.PAID -> if (paidAmount > 0) paidAmount.coerceIn(0, netFee) else netFee
            PaymentStatus.PARTIAL -> if (paidAmount >= 0) paidAmount.coerceIn(0, netFee) else 0
            PaymentStatus.REFUNDED -> when {
                paidAmount > 0 -> paidAmount.coerceIn(0, netFee)
                refundAmount > 0 -> refundAmount.coerceIn(0, netFee)
                else -> netFee
            }
        }

        val finalStatus = if (paymentStatus == PaymentStatus.PARTIAL && resolvedPaid >= netFee && netFee > 0) {
            PaymentStatus.PAID
        } else if (paymentStatus == PaymentStatus.PARTIAL && resolvedPaid == 0) {
            PaymentStatus.PENDING
        } else {
            paymentStatus
        }

        val finalMethod = when (finalStatus) {
            PaymentStatus.PENDING, PaymentStatus.FREE -> PaymentMethod.NONE
            else -> if (safeMethod == PaymentMethod.NONE) PaymentMethod.CASH else safeMethod
        }

        val resolvedRefund = when (finalStatus) {
            PaymentStatus.REFUNDED -> if (refundAmount > 0) refundAmount.coerceIn(0, resolvedPaid) else resolvedPaid
            PaymentStatus.PAID, PaymentStatus.PARTIAL -> refundAmount.coerceIn(0, resolvedPaid)
            PaymentStatus.PENDING, PaymentStatus.FREE -> 0
        }

        val resolvedRefundedAt = if (resolvedRefund > 0) {
            existingRefundedAtMillis ?: nowMillis
        } else {
            null
        }

        return NormalizedBilling(
            feeAmount = netFee,
            originalFee = baseOriginal,
            discountAmount = effectiveDiscount,
            discountReason = if (effectiveDiscount > 0) safeReason else "",
            paidAmount = if (finalStatus == PaymentStatus.PENDING) 0 else resolvedPaid,
            refundAmount = resolvedRefund,
            refundReason = if (resolvedRefund > 0) safeRefundReason else "",
            refundedAtMillis = resolvedRefundedAt,
            paymentStatus = finalStatus,
            paymentMethod = finalMethod
        )
    }
}

object AccountingCalculator {

    fun todayDateKey(nowMillis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))

    fun dateKeyToStartMillis(dateKey: String): Long? = try {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
        val parsed = sdf.parse(dateKey.trim()) ?: return null
        Calendar.getInstance().apply {
            time = parsed
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    } catch (_: Exception) {
        null
    }

    fun dateKeyToEndMillis(dateKey: String): Long? {
        val start = dateKeyToStartMillis(dateKey) ?: return null
        return Calendar.getInstance().apply {
            timeInMillis = start
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    fun rangeBounds(
        range: ReportRange,
        customFromKey: String,
        customToKey: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val endToday = (cal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
        val startToday = (cal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        return when (range) {
            ReportRange.TODAY -> startToday to endToday
            ReportRange.WEEK -> {
                val startWeek = (cal.clone() as Calendar).apply {
                    timeInMillis = startToday
                    add(Calendar.DAY_OF_YEAR, -6)
                }.timeInMillis
                startWeek to endToday
            }
            ReportRange.MONTH -> {
                val startMonth = (cal.clone() as Calendar).apply {
                    timeInMillis = startToday
                    set(Calendar.DAY_OF_MONTH, 1)
                }.timeInMillis
                startMonth to endToday
            }
            ReportRange.ALL -> 0L to Long.MAX_VALUE
            ReportRange.CUSTOM -> {
                val from = dateKeyToStartMillis(customFromKey) ?: startToday
                val to = dateKeyToEndMillis(customToKey) ?: endToday
                if (from <= to) from to to else to to from
            }
        }
    }

    fun rangeDisplayLabel(
        range: ReportRange,
        customFromKey: String,
        customToKey: String,
        nowMillis: Long = System.currentTimeMillis()
    ): String = when (range) {
        ReportRange.TODAY -> "Today (${todayDateKey(nowMillis)})"
        ReportRange.WEEK -> "Last 7 Days"
        ReportRange.MONTH -> SimpleDateFormat("MMMM yyyy", Locale.US).format(Date(nowMillis))
        ReportRange.ALL -> "All Records"
        ReportRange.CUSTOM -> "${customFromKey.ifBlank { "Start" }} to ${customToKey.ifBlank { "End" }}"
    }

    fun filterTokens(tokens: List<TokenItem>, bounds: Pair<Long, Long>): List<TokenItem> =
        tokens.filter { it.issuedAtMillis in bounds.first..bounds.second }

    fun filterExpenses(expenses: List<ExpenseItem>, bounds: Pair<Long, Long>): List<ExpenseItem> =
        expenses.filter { it.spentAtMillis in bounds.first..bounds.second }

    fun summarize(
        rangeLabel: String,
        tokens: List<TokenItem>,
        expenses: List<ExpenseItem>
    ): AccountingSummary {
        var grossCollected = 0
        var cashCollected = 0
        var easypaisaCollected = 0
        var jazzcashCollected = 0
        var cardCollected = 0
        var cashRefunds = 0
        var totalDiscounts = 0
        var totalRefunds = 0
        var pendingDues = 0
        var paidCount = 0
        var partialCount = 0
        var pendingCount = 0
        var freeCount = 0
        var refundedCount = 0

        for (t in tokens) {
            val paid = t.effectivePaidAmount
            val refund = t.effectiveRefundAmount
            val due = t.dueAmount
            val method = if (t.paymentMethod == PaymentMethod.NONE) PaymentMethod.CASH else t.paymentMethod

            when (t.paymentStatus) {
                PaymentStatus.PAID -> paidCount++
                PaymentStatus.PARTIAL -> partialCount++
                PaymentStatus.PENDING -> pendingCount++
                PaymentStatus.FREE -> freeCount++
                PaymentStatus.REFUNDED -> refundedCount++
            }

            if (paid > 0) {
                grossCollected += paid
                when (method) {
                    PaymentMethod.CASH -> cashCollected += paid
                    PaymentMethod.EASYPAISA -> easypaisaCollected += paid
                    PaymentMethod.JAZZCASH -> jazzcashCollected += paid
                    PaymentMethod.CARD -> cardCollected += paid
                    PaymentMethod.NONE -> cashCollected += paid
                }
            }
            if (refund > 0) {
                totalRefunds += refund
                if (method == PaymentMethod.CASH) {
                    cashRefunds += refund
                }
            }
            totalDiscounts += t.discountAmount.coerceAtLeast(0)
            pendingDues += due
        }

        val totalExpenses = expenses.sumOf { it.amount.coerceAtLeast(0) }
        val cashExpenses = expenses.filter { it.paymentMethod == PaymentMethod.CASH }
            .sumOf { it.amount.coerceAtLeast(0) }
        val netCollected = (grossCollected - totalRefunds).coerceAtLeast(0)
        val netProfit = netCollected - totalExpenses

        return AccountingSummary(
            rangeLabel = rangeLabel,
            tokenCount = tokens.size,
            paidCount = paidCount,
            partialCount = partialCount,
            pendingCount = pendingCount,
            freeCount = freeCount,
            refundedCount = refundedCount,
            grossCollected = grossCollected,
            cashCollected = cashCollected,
            easypaisaCollected = easypaisaCollected,
            jazzcashCollected = jazzcashCollected,
            cardCollected = cardCollected,
            cashRefunds = cashRefunds,
            totalDiscounts = totalDiscounts,
            totalRefunds = totalRefunds,
            pendingDues = pendingDues,
            totalExpenses = totalExpenses,
            cashExpenses = cashExpenses,
            netCollected = netCollected,
            netProfit = netProfit
        )
    }

    fun calculateDoctorShares(
        tokens: List<TokenItem>,
        desks: List<DeskRoom>
    ): List<DoctorShareRow> {
        val deskMap = desks.associateBy { it.id }
        val grouped = tokens.groupBy { it.deskId }
        val allDeskIds = (desks.map { it.id } + grouped.keys).distinct()

        return allDeskIds.mapNotNull { deskId ->
            val desk = deskMap[deskId]
            val deskTokens = grouped[deskId].orEmpty()
            if (desk == null && deskTokens.isEmpty()) return@mapNotNull null

            val gross = deskTokens.sumOf { it.effectivePaidAmount }
            val refunds = deskTokens.sumOf { it.effectiveRefundAmount }
            val net = (gross - refunds).coerceAtLeast(0)
            val commissionPct = (desk?.commissionPercent ?: 0).coerceIn(0, 100)
            val docShare = ((net * commissionPct) / 100.0).roundToInt()
            val clinicShare = (net - docShare).coerceAtLeast(0)

            DoctorShareRow(
                deskId = deskId,
                deskName = desk?.name ?: deskTokens.first().deskName,
                category = desk?.category ?: deskTokens.first().category,
                totalPatients = deskTokens.size,
                completedCount = deskTokens.count { it.status == TokenStatus.DONE },
                grossCollected = gross,
                refunds = refunds,
                netCollected = net,
                commissionPercent = commissionPct,
                doctorShare = docShare,
                clinicShare = clinicShare
            )
        }.sortedWith(compareByDescending<DoctorShareRow> { it.netCollected }.thenBy { it.deskName })
    }

    fun buildDailyClosingRecord(
        dateKey: String,
        openingCash: Int,
        actualDrawerCash: Int,
        notes: String,
        tokens: List<TokenItem>,
        expenses: List<ExpenseItem>,
        nowMillis: Long = System.currentTimeMillis()
    ): DailyClosingRecord {
        val start = dateKeyToStartMillis(dateKey) ?: 0L
        val end = dateKeyToEndMillis(dateKey) ?: Long.MAX_VALUE
        val dayTokens = filterTokens(tokens, start to end)
        val dayExpenses = filterExpenses(expenses, start to end)
        val sum = summarize(dateKey, dayTokens, dayExpenses)
        val safeOpening = openingCash.coerceIn(0, 100_000_000)
        val safeActual = actualDrawerCash.coerceIn(0, 100_000_000)
        val expectedDrawer = (safeOpening + sum.cashCollected - sum.cashRefunds - sum.cashExpenses)
            .coerceIn(-100_000_000, 100_000_000)
        val variance = (safeActual - expectedDrawer).coerceIn(-100_000_000, 100_000_000)

        return DailyClosingRecord(
            dateKey = dateKey,
            openingCash = safeOpening,
            grossCollected = sum.grossCollected,
            cashCollected = sum.cashCollected,
            easypaisaCollected = sum.easypaisaCollected,
            jazzcashCollected = sum.jazzcashCollected,
            cardCollected = sum.cardCollected,
            totalDiscounts = sum.totalDiscounts,
            totalRefunds = sum.totalRefunds,
            totalExpenses = sum.totalExpenses,
            cashExpenses = sum.cashExpenses,
            pendingDues = sum.pendingDues,
            expectedDrawerCash = expectedDrawer,
            actualDrawerCash = safeActual,
            variance = variance,
            tokenCount = sum.tokenCount,
            notes = notes.trim().take(300),
            closedAtMillis = nowMillis
        )
    }

    private fun csvCell(value: String): String =
        "\"${value.replace("\"", "\"\"")}\""

    fun buildExcelCsv(
        clinicName: String,
        summary: AccountingSummary,
        tokens: List<TokenItem>,
        expenses: List<ExpenseItem>,
        doctorShares: List<DoctorShareRow>
    ): String = buildString {
        // UTF-8 BOM so Microsoft Excel renders Urdu/PKR cleanly
        append('\uFEFF')
        appendLine("CLINIC QUEUE - FINANCIAL REPORT")
        appendLine("Clinic,${csvCell(clinicName)}")
        appendLine("Period,${csvCell(summary.rangeLabel)}")
        appendLine()
        appendLine("SUMMARY,AMOUNT (PKR)")
        appendLine("Total Tokens,${summary.tokenCount}")
        appendLine("Gross Collected,${summary.grossCollected}")
        appendLine("Total Refunds,${summary.totalRefunds}")
        appendLine("Net Collected,${summary.netCollected}")
        appendLine("Total Discounts,${summary.totalDiscounts}")
        appendLine("Pending Dues,${summary.pendingDues}")
        appendLine("Total Expenses,${summary.totalExpenses}")
        appendLine("Net Profit,${summary.netProfit}")
        appendLine("Cash Collected,${summary.cashCollected}")
        appendLine("Easypaisa Collected,${summary.easypaisaCollected}")
        appendLine("JazzCash Collected,${summary.jazzcashCollected}")
        appendLine("Card Collected,${summary.cardCollected}")
        appendLine("Cash Refunds,${summary.cashRefunds}")
        appendLine("Cash Expenses,${summary.cashExpenses}")
        appendLine()
        appendLine("DOCTOR / ROOM COMMISSION SHARE")
        appendLine("Room,Category,Total Patients,Completed,Gross PKR,Refunds PKR,Net Collected PKR,Share %,Doctor Share PKR,Clinic Share PKR")
        for (row in doctorShares) {
            appendLine(
                listOf(
                    csvCell(row.deskName),
                    csvCell(row.category.displayName),
                    row.totalPatients,
                    row.completedCount,
                    row.grossCollected,
                    row.refunds,
                    row.netCollected,
                    row.commissionPercent,
                    row.doctorShare,
                    row.clinicShare
                ).joinToString(",")
            )
        }
        appendLine()
        appendLine("TOKENS & PAYMENTS LEDGER")
        appendLine("Token #,Patient,Age,Gender,Phone,Category,Room,Queue Status,Original Fee,Discount,Discount Reason,Net Fee,Paid,Due,Refund,Refund Reason,Payment Status,Method,Issued At")
        val dtFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        for (t in tokens.sortedBy { it.issuedAtMillis }) {
            appendLine(
                listOf(
                    t.tokenNumber,
                    csvCell(t.patientName),
                    csvCell(t.patientAge),
                    csvCell(t.patientGender),
                    csvCell(t.patientPhone),
                    csvCell(t.category.displayName),
                    csvCell(t.deskName),
                    t.status.name,
                    t.effectiveOriginalFee,
                    t.discountAmount,
                    csvCell(t.discountReason),
                    t.feeAmount,
                    t.effectivePaidAmount,
                    t.dueAmount,
                    t.effectiveRefundAmount,
                    csvCell(t.refundReason),
                    t.paymentStatus.name,
                    t.paymentMethod.name,
                    csvCell(dtFmt.format(Date(t.issuedAtMillis)))
                ).joinToString(",")
            )
        }
        appendLine()
        appendLine("EXPENSES (CASHBOOK)")
        appendLine("Date,Title,Category,Method,Amount PKR,Notes")
        for (e in expenses.sortedBy { it.spentAtMillis }) {
            appendLine(
                listOf(
                    csvCell(dtFmt.format(Date(e.spentAtMillis))),
                    csvCell(e.title),
                    csvCell(e.category.label),
                    e.paymentMethod.name,
                    e.amount,
                    csvCell(e.notes)
                ).joinToString(",")
            )
        }
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    fun buildPrintableReportHtml(
        clinicName: String,
        summary: AccountingSummary,
        tokens: List<TokenItem>,
        expenses: List<ExpenseItem>,
        doctorShares: List<DoctorShareRow>,
        latestClosing: DailyClosingRecord? = null
    ): String {
        val dtFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
        val generatedAt = dtFmt.format(Date())
        val dues = tokens.filter { it.dueAmount > 0 }

        val shareRowsHtml = if (doctorShares.isEmpty()) {
            "<tr><td colspan='7' class='muted'>No room data in this period</td></tr>"
        } else {
            doctorShares.joinToString("") { r ->
                """<tr>
                    <td>${escapeHtml(r.deskName)}</td>
                    <td class='num'>${r.totalPatients} (${r.completedCount})</td>
                    <td class='num'>Rs ${r.grossCollected}</td>
                    <td class='num'>Rs ${r.refunds}</td>
                    <td class='num'>${r.commissionPercent}%</td>
                    <td class='num'><strong>Rs ${r.doctorShare}</strong></td>
                    <td class='num'>Rs ${r.clinicShare}</td>
                </tr>"""
            }
        }

        val expenseRowsHtml = if (expenses.isEmpty()) {
            "<tr><td colspan='5' class='muted'>No expenses recorded</td></tr>"
        } else {
            expenses.sortedByDescending { it.spentAtMillis }.joinToString("") { e ->
                """<tr>
                    <td>${escapeHtml(dtFmt.format(Date(e.spentAtMillis)))}</td>
                    <td>${escapeHtml(e.title)}</td>
                    <td>${escapeHtml(e.category.label)}</td>
                    <td>${escapeHtml(e.paymentMethod.label)}</td>
                    <td class='num'>Rs ${e.amount}</td>
                </tr>"""
            }
        }

        val duesRowsHtml = if (dues.isEmpty()) {
            "<tr><td colspan='5' class='muted'>No pending dues</td></tr>"
        } else {
            dues.joinToString("") { t ->
                """<tr>
                    <td>#${t.tokenNumber}</td>
                    <td>${escapeHtml(t.patientName.ifBlank { "Walk-in" })}</td>
                    <td>${escapeHtml(t.deskName)}</td>
                    <td class='num'>Rs ${t.effectivePaidAmount} / ${t.feeAmount}</td>
                    <td class='num'><strong>Rs ${t.dueAmount}</strong></td>
                </tr>"""
            }
        }

        val closingHtml = if (latestClosing != null) {
            """<div class='section'>
                <h3>Latest Cashbook Closing (${escapeHtml(latestClosing.dateKey)})</h3>
                <table>
                    <tr><th>Opening Cash</th><th>Cash In</th><th>Cash Expenses</th><th>Expected Drawer</th><th>Actual Drawer</th><th>Variance</th></tr>
                    <tr>
                        <td class='num'>Rs ${latestClosing.openingCash}</td>
                        <td class='num'>Rs ${latestClosing.cashCollected}</td>
                        <td class='num'>Rs ${latestClosing.cashExpenses}</td>
                        <td class='num'><strong>Rs ${latestClosing.expectedDrawerCash}</strong></td>
                        <td class='num'>Rs ${latestClosing.actualDrawerCash}</td>
                        <td class='num'><strong>Rs ${latestClosing.variance}</strong></td>
                    </tr>
                </table>
                ${if (latestClosing.notes.isNotBlank()) "<p class='muted'>Note: ${escapeHtml(latestClosing.notes)}</p>" else ""}
            </div>"""
        } else ""

        return """<!DOCTYPE html>
<html>
<head>
<meta charset='utf-8'/>
<title>${escapeHtml(clinicName)} - Financial Report</title>
<style>
  body { font-family: Arial, sans-serif; color: #0F172A; margin: 22px; font-size: 12px; }
  h1 { margin: 0; font-size: 20px; color: #165A8A; }
  h3 { margin: 16px 0 8px; font-size: 13px; color: #165A8A; border-bottom: 1px solid #CBD5E1; padding-bottom: 4px; }
  .sub { color: #64748B; font-size: 11px; margin-top: 3px; }
  .kpis { display: table; width: 100%; border-collapse: separate; border-spacing: 8px; margin: 12px -8px; }
  .kpi { display: table-cell; border: 1px solid #CBD5E1; border-radius: 6px; padding: 10px; background: #F8FAFC; }
  .kpi .lbl { font-size: 10px; color: #64748B; text-transform: uppercase; font-weight: bold; }
  .kpi .val { font-size: 16px; font-weight: bold; margin-top: 4px; color: #0F172A; }
  table { width: 100%; border-collapse: collapse; margin-top: 6px; }
  th, td { border: 1px solid #CBD5E1; padding: 6px 8px; text-align: left; }
  th { background: #E8F4FC; font-size: 11px; color: #165A8A; }
  .num { text-align: right; font-family: monospace; }
  .muted { color: #64748B; }
</style>
</head>
<body>
  <h1>${escapeHtml(clinicName)}</h1>
  <div class='sub'>Financial Summary Report · Period: <strong>${escapeHtml(summary.rangeLabel)}</strong> · Generated: ${escapeHtml(generatedAt)}</div>

  <div class='kpis'>
    <div class='kpi'><div class='lbl'>Net Collected</div><div class='val'>Rs ${summary.netCollected}</div></div>
    <div class='kpi'><div class='lbl'>Pending Dues</div><div class='val'>Rs ${summary.pendingDues}</div></div>
    <div class='kpi'><div class='lbl'>Discounts</div><div class='val'>Rs ${summary.totalDiscounts}</div></div>
    <div class='kpi'><div class='lbl'>Refunds</div><div class='val'>Rs ${summary.totalRefunds}</div></div>
    <div class='kpi'><div class='lbl'>Expenses</div><div class='val'>Rs ${summary.totalExpenses}</div></div>
    <div class='kpi'><div class='lbl'>Net Profit</div><div class='val'>Rs ${summary.netProfit}</div></div>
  </div>

  <h3>Payment Method Breakdown</h3>
  <table>
    <tr><th>Cash</th><th>Easypaisa</th><th>JazzCash</th><th>Card</th><th>Cash Refunds</th><th>Total Tokens</th></tr>
    <tr>
      <td class='num'>Rs ${summary.cashCollected}</td>
      <td class='num'>Rs ${summary.easypaisaCollected}</td>
      <td class='num'>Rs ${summary.jazzcashCollected}</td>
      <td class='num'>Rs ${summary.cardCollected}</td>
      <td class='num'>Rs ${summary.cashRefunds}</td>
      <td class='num'>${summary.tokenCount}</td>
    </tr>
  </table>

  <h3>Doctor / Room Commission Share</h3>
  <table>
    <tr><th>Doctor / Room</th><th class='num'>Patients (Done)</th><th class='num'>Gross</th><th class='num'>Refunds</th><th class='num'>Share %</th><th class='num'>Doctor Share</th><th class='num'>Clinic Share</th></tr>
    $shareRowsHtml
  </table>

  <h3>Pending Dues List (${dues.size})</h3>
  <table>
    <tr><th>Token</th><th>Patient</th><th>Room</th><th class='num'>Paid / Fee</th><th class='num'>Due</th></tr>
    $duesRowsHtml
  </table>

  <h3>Expenses / Cashbook (${expenses.size})</h3>
  <table>
    <tr><th>Date</th><th>Title</th><th>Category</th><th>Method</th><th class='num'>Amount</th></tr>
    $expenseRowsHtml
  </table>

  $closingHtml
</body>
</html>"""
    }
}
