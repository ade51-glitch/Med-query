package com.example.data.repository

import com.example.data.local.ClinicConfigDao
import com.example.data.local.ClinicConfigEntity
import com.example.data.local.DeskDao
import com.example.data.local.DeskEntity
import com.example.data.local.TokenDao
import com.example.data.local.TokenEntity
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
import com.example.data.model.TokenBillingMath
import com.example.data.model.TokenItem
import com.example.data.model.TokenStatus
import com.example.data.model.VoiceLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RoomQueueRepository(
    private val tokenDao: TokenDao,
    private val deskDao: DeskDao,
    private val configDao: ClinicConfigDao
) : QueueRepository {

    private data class BillingMeta(
        val feeAmount: Int = 0,
        val originalFee: Int = 0,
        val discountAmount: Int = 0,
        val discountReason: String = "",
        val paidAmount: Int = 0,
        val refundAmount: Int = 0,
        val refundReason: String = "",
        val refundedAtMillis: Long? = null,
        val paymentStatus: PaymentStatus = PaymentStatus.PAID,
        val paymentMethod: PaymentMethod = PaymentMethod.CASH,
        val patientAge: String = "",
        val patientGender: String = "",
        val patientPhone: String = ""
    )

    private data class DeskMeta(
        val defaultFee: Int? = null,
        val commissionPercent: Int? = null
    )

    private val mutex = Mutex()
    private val billingOverlay = MutableStateFlow<Map<Long, BillingMeta>>(emptyMap())
    private val deskMetaOverlay = MutableStateFlow<Map<Long, DeskMeta>>(emptyMap())
    private val expensesState = MutableStateFlow<List<ExpenseItem>>(emptyList())
    private val closingsState = MutableStateFlow<List<DailyClosingRecord>>(emptyList())
    private val prescriptionsState = MutableStateFlow<List<PrescriptionItem>>(emptyList())
    private val defaultFees = MutableStateFlow(Triple(500, 300, 0))
    private var nextExpenseId = 1L
    private var nextRxId = 1L

    private val _announcements = MutableSharedFlow<CallAnnouncementEvent>(extraBufferCapacity = 16)
    override val announcements: SharedFlow<CallAnnouncementEvent> = _announcements.asSharedFlow()

    override val tokensFlow: Flow<List<TokenItem>> =
        combine(tokenDao.observeAllTokens(), billingOverlay) { list, billing ->
            list.map { entity ->
                val meta = billing[entity.id]
                entity.toModel().copy(
                    patientAge = meta?.patientAge ?: "",
                    patientGender = meta?.patientGender ?: "",
                    patientPhone = meta?.patientPhone ?: "",
                    feeAmount = meta?.feeAmount ?: 0,
                    originalFee = meta?.originalFee ?: 0,
                    discountAmount = meta?.discountAmount ?: 0,
                    discountReason = meta?.discountReason ?: "",
                    paidAmount = meta?.paidAmount ?: 0,
                    refundAmount = meta?.refundAmount ?: 0,
                    refundReason = meta?.refundReason ?: "",
                    refundedAtMillis = meta?.refundedAtMillis,
                    paymentStatus = meta?.paymentStatus ?: PaymentStatus.PAID,
                    paymentMethod = meta?.paymentMethod ?: PaymentMethod.CASH
                )
            }
        }

    override val desksFlow: Flow<List<DeskRoom>> =
        combine(deskDao.observeAllDesks(), deskMetaOverlay) { list, metaMap ->
            list.map { entity ->
                val meta = metaMap[entity.id]
                entity.toModel().copy(
                    defaultFee = meta?.defaultFee,
                    commissionPercent = meta?.commissionPercent
                )
            }
        }

    override val settingsFlow: Flow<ClinicSettings> =
        combine(configDao.observeConfig(), defaultFees) { cfg, fees ->
            (cfg?.toModel() ?: ClinicSettings()).copy(
                defaultDoctorFee = fees.first,
                defaultLabFee = fees.second,
                defaultPharmacyFee = fees.third
            )
        }

    override val expensesFlow: Flow<List<ExpenseItem>> = expensesState
    override val closingsFlow: Flow<List<DailyClosingRecord>> = closingsState
    override val prescriptionsFlow: Flow<List<PrescriptionItem>> = prescriptionsState

    override suspend fun ensureSeeded(initialClinicName: String) {
        mutex.withLock {
            if (deskDao.getDeskCount() == 0) {
                deskDao.insertDesks(
                    listOf(
                        DeskEntity(
                            id = 1,
                            name = "Doctor Room 1",
                            urduName = "ڈاکٹر روم 1",
                            category = ServiceCategory.DOCTOR.displayName
                        ),
                        DeskEntity(
                            id = 2,
                            name = "Diagnostic Lab",
                            urduName = "لیبارٹری",
                            category = ServiceCategory.LAB.displayName
                        ),
                        DeskEntity(
                            id = 3,
                            name = "Pharmacy",
                            urduName = "فارمیسی",
                            category = ServiceCategory.PHARMACY.displayName
                        )
                    )
                )
            }

            if (configDao.getConfig() == null) {
                val safeName = initialClinicName.trim().ifBlank { "My Clinic" }
                configDao.saveConfig(
                    ClinicConfigEntity(
                        id = 1,
                        clinicName = safeName,
                        activeDeskId = 1L,
                        nextTokenNumber = 1,
                        voiceLanguage = VoiceLanguage.URDU.name,
                        voiceSpeed = 0.95f,
                        chimeEnabled = true,
                        speakOnMobileController = false
                    )
                )
            }
        }
    }

    private suspend fun currentConfig(): ClinicConfigEntity =
        configDao.getConfig() ?: ClinicConfigEntity().also { configDao.saveConfig(it) }

    private suspend fun activeDesk(config: ClinicConfigEntity): DeskEntity {
        return deskDao.getDeskById(config.activeDeskId)
            ?: deskDao.getFirstDesk()
            ?: DeskEntity(
                id = 1L,
                name = "Doctor Room 1",
                urduName = "ڈاکٹر روم 1",
                category = ServiceCategory.DOCTOR.displayName
            )
    }

    private fun emitAnnouncement(token: TokenEntity, config: ClinicConfigEntity, isRepeat: Boolean) {
        val spokenUrduRoom = token.urduDeskName.ifBlank { token.deskName }
        _announcements.tryEmit(
            CallAnnouncementEvent(
                tokenNumber = token.tokenNumber,
                roomName = token.deskName,
                urduRoomName = spokenUrduRoom,
                category = ServiceCategory.fromString(token.category),
                isRepeatCall = isRepeat,
                voiceLanguage = VoiceLanguage.entries.firstOrNull { it.name == config.voiceLanguage }
                    ?: VoiceLanguage.URDU,
                voiceSpeed = config.voiceSpeed,
                chimeEnabled = config.chimeEnabled
            )
        )
    }

    override suspend fun callNextToken(filterByActiveDesk: Boolean): TokenItem? = mutex.withLock {
        val now = System.currentTimeMillis()
        val config = currentConfig()
        val desk = activeDesk(config)

        val current = tokenDao.getCurrentServing()
        if (current != null) {
            tokenDao.updateToken(
                current.copy(
                    status = TokenStatus.DONE.name,
                    completedAtMillis = now
                )
            )
        }

        val next = if (filterByActiveDesk) {
            tokenDao.observeAllTokens().first()
                .filter { it.status == TokenStatus.WAITING.name && it.deskId == desk.id }
                .minWithOrNull(compareBy<TokenEntity> { it.tokenNumber }.thenBy { it.id })
                ?: tokenDao.getNextWaiting()
        } else {
            tokenDao.getNextWaiting()
        } ?: return@withLock null

        val promoted = next.copy(
            status = TokenStatus.SERVING.name,
            deskId = desk.id,
            deskName = desk.name,
            urduDeskName = desk.urduName,
            calledAtMillis = now,
            completedAtMillis = null
        )
        tokenDao.updateToken(promoted)
        emitAnnouncement(promoted, config, isRepeat = false)
        promoted.toModel()
    }

    override suspend fun callAgain() {
        mutex.withLock {
            val config = currentConfig()
            val current = tokenDao.getCurrentServing() ?: return@withLock
            emitAnnouncement(current, config, isRepeat = true)
        }
    }

    override suspend fun markCurrentDone() {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val current = tokenDao.getCurrentServing() ?: return@withLock
            tokenDao.updateToken(
                current.copy(
                    status = TokenStatus.DONE.name,
                    completedAtMillis = now
                )
            )
        }
    }

    override suspend fun markCurrentNoShow() {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val current = tokenDao.getCurrentServing() ?: return@withLock
            tokenDao.updateToken(
                current.copy(
                    status = TokenStatus.NO_SHOW.name,
                    completedAtMillis = now
                )
            )
        }
    }

    override suspend fun callSpecificNumber(tokenNumber: Int): TokenItem = mutex.withLock {
        val now = System.currentTimeMillis()
        val config = currentConfig()
        val desk = activeDesk(config)

        val current = tokenDao.getCurrentServing()
        if (current != null && current.tokenNumber != tokenNumber) {
            tokenDao.updateToken(
                current.copy(
                    status = TokenStatus.DONE.name,
                    completedAtMillis = now
                )
            )
        }

        val existing = tokenDao.findByTokenNumber(tokenNumber)
        val served = if (existing != null) {
            val updated = existing.copy(
                status = TokenStatus.SERVING.name,
                deskId = desk.id,
                deskName = desk.name,
                urduDeskName = desk.urduName,
                calledAtMillis = now,
                completedAtMillis = null
            )
            tokenDao.updateToken(updated)
            updated
        } else {
            val inserted = TokenEntity(
                tokenNumber = tokenNumber,
                category = desk.category,
                deskId = desk.id,
                deskName = desk.name,
                urduDeskName = desk.urduName,
                status = TokenStatus.SERVING.name,
                issuedAtMillis = now,
                calledAtMillis = now
            )
            val newId = tokenDao.insertToken(inserted)
            if (tokenNumber >= config.nextTokenNumber) {
                configDao.saveConfig(config.copy(nextTokenNumber = tokenNumber + 1))
            }
            inserted.copy(id = newId)
        }

        emitAnnouncement(served, config, isRepeat = false)
        served.toModel()
    }

    override suspend fun callTokenById(tokenId: Long): TokenItem? = mutex.withLock {
        val now = System.currentTimeMillis()
        val config = currentConfig()
        val desk = activeDesk(config)
        val target = tokenDao.findById(tokenId) ?: return@withLock null

        val current = tokenDao.getCurrentServing()
        if (current != null && current.id != tokenId) {
            tokenDao.updateToken(
                current.copy(
                    status = TokenStatus.DONE.name,
                    completedAtMillis = now
                )
            )
        }

        val updated = target.copy(
            status = TokenStatus.SERVING.name,
            deskId = desk.id,
            deskName = desk.name,
            urduDeskName = desk.urduName,
            calledAtMillis = now,
            completedAtMillis = null
        )
        tokenDao.updateToken(updated)
        emitAnnouncement(updated, config, isRepeat = false)
        updated.toModel()
    }

    override suspend fun recallTokenToQueue(tokenId: Long) {
        mutex.withLock {
            val target = tokenDao.findById(tokenId) ?: return@withLock
            tokenDao.updateToken(
                target.copy(
                    status = TokenStatus.WAITING.name,
                    calledAtMillis = null,
                    completedAtMillis = null
                )
            )
        }
    }

    override suspend fun markTokenNoShow(tokenId: Long) {
        mutex.withLock {
            val target = tokenDao.findById(tokenId) ?: return@withLock
            tokenDao.updateToken(
                target.copy(
                    status = TokenStatus.NO_SHOW.name,
                    completedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    override suspend fun issueNewToken(
        category: ServiceCategory,
        desk: DeskRoom,
        patientName: String,
        feeAmount: Int,
        paymentStatus: PaymentStatus,
        paymentMethod: PaymentMethod,
        originalFee: Int,
        discountAmount: Int,
        discountReason: String,
        paidAmount: Int,
        patientAge: String,
        patientGender: String,
        patientPhone: String
    ): TokenItem = mutex.withLock {
        val now = System.currentTimeMillis()
        val config = currentConfig()
        val number = config.nextTokenNumber
        val bill = TokenBillingMath.normalize(
            feeAmount = feeAmount,
            paymentStatus = paymentStatus,
            paymentMethod = paymentMethod,
            originalFee = originalFee,
            discountAmount = discountAmount,
            discountReason = discountReason,
            paidAmount = paidAmount,
            nowMillis = now
        )

        val entity = TokenEntity(
            tokenNumber = number,
            patientName = patientName.trim(),
            category = category.displayName,
            deskId = desk.id,
            deskName = desk.name,
            urduDeskName = desk.urduName,
            status = TokenStatus.WAITING.name,
            issuedAtMillis = now
        )
        val id = tokenDao.insertToken(entity)
        billingOverlay.value = billingOverlay.value + (
            id to BillingMeta(
                feeAmount = bill.feeAmount,
                originalFee = bill.originalFee,
                discountAmount = bill.discountAmount,
                discountReason = bill.discountReason,
                paidAmount = bill.paidAmount,
                refundAmount = bill.refundAmount,
                refundReason = bill.refundReason,
                refundedAtMillis = bill.refundedAtMillis,
                paymentStatus = bill.paymentStatus,
                paymentMethod = bill.paymentMethod,
                patientAge = patientAge.trim().take(20),
                patientGender = patientGender.trim().let { if (it in setOf("Male", "Female", "Other")) it else "" },
                patientPhone = patientPhone.trim().take(24)
            )
        )
        configDao.saveConfig(config.copy(nextTokenNumber = number + 1))
        entity.copy(id = id).toModel().copy(
            patientAge = patientAge.trim().take(20),
            patientGender = patientGender.trim().let { if (it in setOf("Male", "Female", "Other")) it else "" },
            patientPhone = patientPhone.trim().take(24),
            feeAmount = bill.feeAmount,
            originalFee = bill.originalFee,
            discountAmount = bill.discountAmount,
            discountReason = bill.discountReason,
            paidAmount = bill.paidAmount,
            refundAmount = bill.refundAmount,
            refundReason = bill.refundReason,
            refundedAtMillis = bill.refundedAtMillis,
            paymentStatus = bill.paymentStatus,
            paymentMethod = bill.paymentMethod
        )
    }

    override suspend fun updateTokenPayment(
        tokenId: Long,
        feeAmount: Int,
        paymentStatus: PaymentStatus,
        paymentMethod: PaymentMethod,
        originalFee: Int,
        discountAmount: Int,
        discountReason: String,
        paidAmount: Int,
        refundAmount: Int,
        refundReason: String
    ) {
        mutex.withLock {
            val prev = billingOverlay.value[tokenId]
            val bill = TokenBillingMath.normalize(
                feeAmount = feeAmount,
                paymentStatus = paymentStatus,
                paymentMethod = paymentMethod,
                originalFee = originalFee,
                discountAmount = discountAmount,
                discountReason = discountReason,
                paidAmount = paidAmount,
                refundAmount = refundAmount,
                refundReason = refundReason,
                existingRefundedAtMillis = prev?.refundedAtMillis
            )
            billingOverlay.value = billingOverlay.value + (
                tokenId to BillingMeta(
                    feeAmount = bill.feeAmount,
                    originalFee = bill.originalFee,
                    discountAmount = bill.discountAmount,
                    discountReason = bill.discountReason,
                    paidAmount = bill.paidAmount,
                    refundAmount = bill.refundAmount,
                    refundReason = bill.refundReason,
                    refundedAtMillis = bill.refundedAtMillis,
                    paymentStatus = bill.paymentStatus,
                    paymentMethod = bill.paymentMethod
                )
            )
        }
    }

    override suspend fun addExpense(
        title: String,
        category: ExpenseCategory,
        amount: Int,
        paymentMethod: PaymentMethod,
        notes: String,
        spentAtMillis: Long
    ): ExpenseItem = mutex.withLock {
        val safeMethod = if (paymentMethod == PaymentMethod.NONE) PaymentMethod.CASH else paymentMethod
        val item = ExpenseItem(
            id = nextExpenseId++,
            title = title.trim().take(100),
            category = category,
            amount = amount.coerceIn(1, 10_000_000),
            paymentMethod = safeMethod,
            notes = notes.trim().take(200),
            spentAtMillis = spentAtMillis
        )
        expensesState.value = (expensesState.value + item).sortedByDescending { it.spentAtMillis }
        item
    }

    override suspend fun deleteExpense(expenseId: Long) {
        mutex.withLock {
            expensesState.value = expensesState.value.filterNot { it.id == expenseId }
        }
    }

    override suspend fun saveDailyClosing(closing: DailyClosingRecord) {
        mutex.withLock {
            val rest = closingsState.value.filterNot { it.dateKey == closing.dateKey }
            closingsState.value = (rest + closing).sortedByDescending { it.dateKey }
        }
    }

    override suspend fun deleteClosing(closingId: String) {
        mutex.withLock {
            closingsState.value = closingsState.value.filterNot { it.dateKey == closingId }
        }
    }

    override suspend fun resetDailyCounter(clearExistingTokens: Boolean) {
        mutex.withLock {
            val config = currentConfig()
            if (clearExistingTokens) {
                tokenDao.clearAllTokens()
                billingOverlay.value = emptyMap()
            }
            configDao.saveConfig(config.copy(nextTokenNumber = 1))
        }
    }

    override suspend fun setActiveDesk(deskId: Long) {
        mutex.withLock {
            val config = currentConfig()
            configDao.saveConfig(config.copy(activeDeskId = deskId))
        }
    }

    override suspend fun addDesk(
        name: String,
        urduName: String,
        category: ServiceCategory,
        defaultFee: Int?,
        commissionPercent: Int?
    ) {
        mutex.withLock {
            val trimmed = name.trim()
            if (trimmed.isNotEmpty()) {
                val id = deskDao.insertDesk(
                    DeskEntity(
                        name = trimmed,
                        urduName = urduName.trim(),
                        category = category.displayName
                    )
                )
                deskMetaOverlay.value = deskMetaOverlay.value + (
                    id to DeskMeta(
                        defaultFee = defaultFee?.coerceIn(0, 1_000_000),
                        commissionPercent = commissionPercent?.coerceIn(0, 100)
                    )
                )
            }
        }
    }

    override suspend fun updateDesk(desk: DeskRoom) {
        mutex.withLock {
            val trimmed = desk.name.trim()
            if (trimmed.isNotEmpty()) {
                deskDao.updateDesk(
                    DeskEntity(
                        id = desk.id,
                        name = trimmed,
                        urduName = desk.urduName.trim(),
                        category = desk.category.displayName
                    )
                )
                deskMetaOverlay.value = deskMetaOverlay.value + (
                    desk.id to DeskMeta(
                        defaultFee = desk.defaultFee?.coerceIn(0, 1_000_000),
                        commissionPercent = desk.commissionPercent?.coerceIn(0, 100)
                    )
                )
            }
        }
    }

    override suspend fun deleteDesk(deskId: Long) {
        mutex.withLock {
            if (deskDao.getDeskCount() <= 1) return@withLock
            deskDao.deleteDeskById(deskId)
            deskMetaOverlay.value = deskMetaOverlay.value - deskId
            val config = currentConfig()
            if (config.activeDeskId == deskId) {
                val fallback = deskDao.getFirstDesk()
                if (fallback != null) {
                    configDao.saveConfig(config.copy(activeDeskId = fallback.id))
                }
            }
        }
    }

    override suspend fun updateClinicName(name: String) {
        mutex.withLock {
            val trimmed = name.trim()
            if (trimmed.isNotEmpty()) {
                val config = currentConfig()
                configDao.saveConfig(config.copy(clinicName = trimmed))
            }
        }
    }

    override suspend fun updateDefaultFees(doctorFee: Int, labFee: Int, pharmacyFee: Int) {
        mutex.withLock {
            defaultFees.value = Triple(
                doctorFee.coerceIn(0, 1_000_000),
                labFee.coerceIn(0, 1_000_000),
                pharmacyFee.coerceIn(0, 1_000_000)
            )
        }
    }

    override suspend fun updateVoiceLanguage(language: VoiceLanguage) {
        mutex.withLock {
            val config = currentConfig()
            configDao.saveConfig(config.copy(voiceLanguage = language.name))
        }
    }

    override suspend fun updateVoiceSpeed(speed: Float) {
        mutex.withLock {
            val config = currentConfig()
            configDao.saveConfig(config.copy(voiceSpeed = speed.coerceIn(0.6f, 1.4f)))
        }
    }

    override suspend fun updateChimeEnabled(enabled: Boolean) {
        mutex.withLock {
            val config = currentConfig()
            configDao.saveConfig(config.copy(chimeEnabled = enabled))
        }
    }

    override suspend fun updateSpeakOnMobileController(enabled: Boolean) {
        mutex.withLock {
            val config = currentConfig()
            configDao.saveConfig(config.copy(speakOnMobileController = enabled))
        }
    }

    override suspend fun triggerTestAnnouncement() {
        mutex.withLock {
            val config = currentConfig()
            val desk = activeDesk(config)
            val current = tokenDao.getCurrentServing()
            val tokenNumber = current?.tokenNumber ?: (config.nextTokenNumber - 1).coerceAtLeast(1)
            val roomName = current?.deskName ?: desk.name
            val urduRoomName = current?.urduDeskName?.ifBlank { roomName }
                ?: desk.urduName.ifBlank { roomName }
            val category = current?.let { ServiceCategory.fromString(it.category) }
                ?: ServiceCategory.fromString(desk.category)

            _announcements.tryEmit(
                CallAnnouncementEvent(
                    tokenNumber = tokenNumber,
                    roomName = roomName,
                    urduRoomName = urduRoomName,
                    category = category,
                    isRepeatCall = true,
                    voiceLanguage = VoiceLanguage.entries.firstOrNull { it.name == config.voiceLanguage }
                        ?: VoiceLanguage.URDU,
                    voiceSpeed = config.voiceSpeed,
                    chimeEnabled = config.chimeEnabled
                )
            )
        }
    }

    override suspend fun savePrescription(prescription: PrescriptionItem): PrescriptionItem {
        return mutex.withLock {
            val isNew = prescription.id <= 0L
            val id = if (isNew) nextRxId++ else prescription.id
            val saved = prescription.copy(
                id = id,
                patientName = prescription.patientName.trim().ifBlank { "Patient" }
            )
            val rest = prescriptionsState.value.filterNot { it.id == id }
            prescriptionsState.value = (listOf(saved) + rest).sortedByDescending { it.issuedAtMillis }
            saved
        }
    }

    override suspend fun deletePrescription(rxId: Long) {
        mutex.withLock {
            prescriptionsState.value = prescriptionsState.value.filterNot { it.id == rxId }
        }
    }
}
