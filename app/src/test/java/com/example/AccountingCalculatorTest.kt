package com.example

import com.example.data.model.AccountingCalculator
import com.example.data.model.DeskRoom
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseItem
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenBillingMath
import com.example.data.model.TokenItem
import com.example.data.model.TokenStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountingCalculatorTest {

    @Test
    fun normalize_discountAndPartialPayment_calculatesDueAndNetFee() {
        val norm = TokenBillingMath.normalize(
            feeAmount = 1000,
            paymentStatus = PaymentStatus.PARTIAL,
            paymentMethod = PaymentMethod.CASH,
            originalFee = 1000,
            discountAmount = 200,
            discountReason = "Follow-up",
            paidAmount = 300
        )
        assertEquals(800, norm.feeAmount)
        assertEquals(1000, norm.originalFee)
        assertEquals(200, norm.discountAmount)
        assertEquals("Follow-up", norm.discountReason)
        assertEquals(300, norm.paidAmount)
        assertEquals(PaymentStatus.PARTIAL, norm.paymentStatus)
        assertEquals(PaymentMethod.CASH, norm.paymentMethod)
    }

    @Test
    fun normalize_partialPaidFull_promotesToPaid() {
        val norm = TokenBillingMath.normalize(
            feeAmount = 500,
            paymentStatus = PaymentStatus.PARTIAL,
            paymentMethod = PaymentMethod.EASYPAISA,
            originalFee = 500,
            paidAmount = 500
        )
        assertEquals(PaymentStatus.PAID, norm.paymentStatus)
        assertEquals(500, norm.paidAmount)
        assertEquals(PaymentMethod.EASYPAISA, norm.paymentMethod)
    }

    @Test
    fun summarizeAndClosing_separatesCashVsDigitalAndAvoidsDoubleRefundSubtract() {
        val dayKey = "2026-12-19"
        val dayTs = AccountingCalculator.dateKeyToStartMillis(dayKey)!! + 3_600_000L

        val tokens = listOf(
            // Cash paid 1000 with 200 discount (net 800)
            TokenItem(
                id = 1L, tokenNumber = 1, category = ServiceCategory.DOCTOR,
                deskId = 1L, deskName = "Dr Ali", urduDeskName = "",
                status = TokenStatus.DONE, feeAmount = 800, originalFee = 1000,
                discountAmount = 200, discountReason = "Staff", paidAmount = 800,
                paymentStatus = PaymentStatus.PAID, paymentMethod = PaymentMethod.CASH,
                issuedAtMillis = dayTs
            ),
            // Easypaisa partial 300 / 500 (due 200)
            TokenItem(
                id = 2L, tokenNumber = 2, category = ServiceCategory.DOCTOR,
                deskId = 1L, deskName = "Dr Ali", urduDeskName = "",
                status = TokenStatus.WAITING, feeAmount = 500, originalFee = 500,
                paidAmount = 300, paymentStatus = PaymentStatus.PARTIAL,
                paymentMethod = PaymentMethod.EASYPAISA, issuedAtMillis = dayTs
            ),
            // Cash refunded 400
            TokenItem(
                id = 3L, tokenNumber = 3, category = ServiceCategory.LAB,
                deskId = 2L, deskName = "Lab", urduDeskName = "",
                status = TokenStatus.NO_SHOW, feeAmount = 400, originalFee = 400,
                paidAmount = 400, refundAmount = 400, refundReason = "Cancelled",
                paymentStatus = PaymentStatus.REFUNDED, paymentMethod = PaymentMethod.CASH,
                issuedAtMillis = dayTs
            )
        )

        val expenses = listOf(
            ExpenseItem(id = 10L, title = "Bill", category = ExpenseCategory.UTILITIES, amount = 250, paymentMethod = PaymentMethod.CASH, spentAtMillis = dayTs),
            ExpenseItem(id = 11L, title = "Supplies", category = ExpenseCategory.SUPPLIES, amount = 150, paymentMethod = PaymentMethod.JAZZCASH, spentAtMillis = dayTs)
        )

        val summary = AccountingCalculator.summarize("Test", tokens, expenses)
        assertEquals(1500, summary.grossCollected)
        assertEquals(1200, summary.cashCollected)
        assertEquals(300, summary.easypaisaCollected)
        assertEquals(400, summary.totalRefunds)
        assertEquals(400, summary.cashRefunds)
        assertEquals(1100, summary.netCollected)
        assertEquals(200, summary.totalDiscounts)
        assertEquals(200, summary.pendingDues)
        assertEquals(400, summary.totalExpenses)
        assertEquals(250, summary.cashExpenses)
        assertEquals(700, summary.netProfit)

        val closing = AccountingCalculator.buildDailyClosingRecord(
            dateKey = dayKey,
            openingCash = 1000,
            actualDrawerCash = 1500,
            notes = "Short 50",
            tokens = tokens,
            expenses = expenses
        )
        // Expected drawer = 1000 + 1200 - 400 - 250 = 1550
        assertEquals(1550, closing.expectedDrawerCash)
        assertEquals(-50, closing.variance)

        val desks = listOf(
            DeskRoom(id = 1L, name = "Dr Ali", urduName = "", category = ServiceCategory.DOCTOR, commissionPercent = 60),
            DeskRoom(id = 2L, name = "Lab", urduName = "", category = ServiceCategory.LAB, commissionPercent = 20)
        )
        val shares = AccountingCalculator.calculateDoctorShares(tokens, desks)
        val drAli = shares.first { it.deskId == 1L }
        assertEquals(2, drAli.totalPatients)
        assertEquals(1, drAli.completedCount)
        assertEquals(1100, drAli.netCollected)
        assertEquals(660, drAli.doctorShare)
        assertEquals(440, drAli.clinicShare)

        val lab = shares.first { it.deskId == 2L }
        assertEquals(0, lab.netCollected)
        assertEquals(0, lab.doctorShare)
    }

    @Test
    fun exports_includeBomAndEscapeHtml() {
        val html = AccountingCalculator.buildPrintableReportHtml(
            clinicName = "<Script>Clinic",
            summary = AccountingCalculator.summarize("Today", emptyList(), emptyList()),
            tokens = listOf(
                TokenItem(
                    id = 1L, tokenNumber = 1, patientName = "<b>Ali</b>",
                    category = ServiceCategory.DOCTOR, deskId = 1L, deskName = "Room 1",
                    urduDeskName = "", status = TokenStatus.WAITING, feeAmount = 500,
                    paymentStatus = PaymentStatus.PENDING, paymentMethod = PaymentMethod.NONE,
                    issuedAtMillis = 1_700_000_000_000L
                )
            ),
            expenses = emptyList(),
            doctorShares = emptyList()
        )
        assertFalse(html.contains("<Script>Clinic"))
        assertTrue(html.contains("&lt;Script&gt;Clinic"))
        assertTrue(html.contains("&lt;b&gt;Ali&lt;/b&gt;"))

        val csv = AccountingCalculator.buildExcelCsv(
            clinicName = "My Clinic",
            summary = AccountingCalculator.summarize("Today", emptyList(), emptyList()),
            tokens = emptyList(),
            expenses = emptyList(),
            doctorShares = emptyList()
        )
        assertTrue(csv.startsWith("\uFEFF"))
    }
}
