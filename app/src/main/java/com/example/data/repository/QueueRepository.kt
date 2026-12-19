package com.example.data.repository

import com.example.data.model.CallAnnouncementEvent
import com.example.data.model.ClinicSettings
import com.example.data.model.DailyClosingRecord
import com.example.data.model.DeskRoom
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseItem
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.PrescriptionItem
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenItem
import com.example.data.model.VoiceLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Reactive Queue Repository contract.
 * Implemented via FirestoreQueueRepository for live multi-device (phone + laptop) cloud sync
 * and RoomQueueRepository for local-only fallback and unit tests.
 */
interface QueueRepository {
    val tokensFlow: Flow<List<TokenItem>>
    val desksFlow: Flow<List<DeskRoom>>
    val settingsFlow: Flow<ClinicSettings>
    val expensesFlow: Flow<List<ExpenseItem>>
    val closingsFlow: Flow<List<DailyClosingRecord>>
    val prescriptionsFlow: Flow<List<PrescriptionItem>>
    val announcements: SharedFlow<CallAnnouncementEvent>

    suspend fun ensureSeeded(initialClinicName: String = "My Clinic")
    suspend fun callNextToken(filterByActiveDesk: Boolean = false): TokenItem?
    suspend fun callAgain()
    suspend fun markCurrentDone()
    suspend fun markCurrentNoShow()
    suspend fun callSpecificNumber(tokenNumber: Int): TokenItem
    suspend fun callTokenById(tokenId: Long): TokenItem?
    suspend fun recallTokenToQueue(tokenId: Long)
    suspend fun markTokenNoShow(tokenId: Long)
    suspend fun issueNewToken(
        category: ServiceCategory,
        desk: DeskRoom,
        patientName: String = "",
        feeAmount: Int = 0,
        paymentStatus: PaymentStatus = PaymentStatus.PAID,
        paymentMethod: PaymentMethod = PaymentMethod.CASH,
        originalFee: Int = 0,
        discountAmount: Int = 0,
        discountReason: String = "",
        paidAmount: Int = -1,
        patientAge: String = "",
        patientGender: String = "",
        patientPhone: String = ""
    ): TokenItem
    suspend fun updateTokenPayment(
        tokenId: Long,
        feeAmount: Int,
        paymentStatus: PaymentStatus,
        paymentMethod: PaymentMethod,
        originalFee: Int = 0,
        discountAmount: Int = 0,
        discountReason: String = "",
        paidAmount: Int = -1,
        refundAmount: Int = 0,
        refundReason: String = ""
    )
    suspend fun addExpense(
        title: String,
        category: ExpenseCategory,
        amount: Int,
        paymentMethod: PaymentMethod,
        notes: String = "",
        spentAtMillis: Long = System.currentTimeMillis()
    ): ExpenseItem
    suspend fun deleteExpense(expenseId: Long)
    suspend fun saveDailyClosing(closing: DailyClosingRecord)
    suspend fun deleteClosing(closingId: String)
    suspend fun savePrescription(prescription: PrescriptionItem): PrescriptionItem
    suspend fun deletePrescription(rxId: Long)
    suspend fun resetDailyCounter(clearExistingTokens: Boolean)

    suspend fun setActiveDesk(deskId: Long)
    suspend fun addDesk(
        name: String,
        urduName: String = "",
        category: ServiceCategory,
        defaultFee: Int? = null,
        commissionPercent: Int? = null
    )
    suspend fun updateDesk(desk: DeskRoom)
    suspend fun deleteDesk(deskId: Long)

    suspend fun updateClinicName(name: String)
    suspend fun updateDefaultFees(doctorFee: Int, labFee: Int, pharmacyFee: Int)
    suspend fun updateVoiceLanguage(language: VoiceLanguage)
    suspend fun updateVoiceSpeed(speed: Float)
    suspend fun updateChimeEnabled(enabled: Boolean)
    suspend fun updateSpeakOnMobileController(enabled: Boolean)
    suspend fun triggerTestAnnouncement()
}
