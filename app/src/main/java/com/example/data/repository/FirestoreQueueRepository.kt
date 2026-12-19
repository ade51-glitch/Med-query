package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.CallAnnouncementEvent
import com.example.data.model.ClinicSettings
import com.example.data.model.DailyClosingRecord
import com.example.data.model.DeskRoom
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseItem
import com.example.data.model.MedicineEntry
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.PrescriptionItem
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenBillingMath
import com.example.data.model.TokenItem
import com.example.data.model.TokenStatus
import com.example.data.model.VoiceLanguage
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.tasks.await

/**
 * Cloud-synced QueueRepository backed by Firebase Firestore under /clinics/{ownerUid}/...
 * Every mutation syncs live between the Android phone, Smart TV LAN server, and Laptop Web Dashboard.
 * Never fabricates fake local records when a cloud write fails.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreQueueRepository(
    context: Context,
    val ownerUid: String,
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(
        context.getString(R.string.firestore_database_id)
    )
) : QueueRepository {

    private val clinicRoot = firestore.collection("clinics").document(ownerUid)
    private val settingsDoc = clinicRoot.collection("meta").document("settings")
    private val desksCol = clinicRoot.collection("desks")
    private val tokensCol = clinicRoot.collection("tokens")
    private val expensesCol = clinicRoot.collection("expenses")
    private val closingsCol = clinicRoot.collection("closings")
    private val prescriptionsCol = clinicRoot.collection("prescriptions")

    private val _announcements = MutableSharedFlow<CallAnnouncementEvent>(extraBufferCapacity = 16)
    override val announcements: SharedFlow<CallAnnouncementEvent> = _announcements.asSharedFlow()

    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError.asStateFlow()

    private val _isSyncHealthy = MutableStateFlow(false)
    val isSyncHealthy: StateFlow<Boolean> = _isSyncHealthy.asStateFlow()

    private val _lastSyncedAtMillis = MutableStateFlow<Long?>(null)
    val lastSyncedAtMillis: StateFlow<Long?> = _lastSyncedAtMillis.asStateFlow()

    private val listenerEpoch = MutableStateFlow(0)

    @Volatile
    private var latestSettings: ClinicSettings = ClinicSettings()

    @Volatile
    private var latestDesks: List<DeskRoom> = emptyList()

    @Volatile
    private var latestTokens: List<TokenItem> = emptyList()

    @Volatile
    private var latestExpenses: List<ExpenseItem> = emptyList()

    @Volatile
    private var latestClosings: List<DailyClosingRecord> = emptyList()

    @Volatile
    private var latestPrescriptions: List<PrescriptionItem> = emptyList()

    @Volatile
    private var lastObservedServingKey: String? = null

    @Volatile
    private var initialTokensLoaded: Boolean = false

    private fun markSyncSuccess() {
        _syncError.value = null
        _isSyncHealthy.value = true
        _lastSyncedAtMillis.value = System.currentTimeMillis()
    }

    private fun markSyncFailure(error: Throwable, op: OperationType, path: String): String {
        val message = handleFirestoreError(error, op, path)
        _syncError.value = message
        _isSyncHealthy.value = false
        return message
    }

    override val tokensFlow: Flow<List<TokenItem>> = listenerEpoch.flatMapLatest {
        callbackFlow {
            val reg = tokensCol.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (err != null) {
                    markSyncFailure(err, OperationType.LIST, "clinics/$ownerUid/tokens")
                    // Emit cached/empty value so downstream combine() never freezes on loading screen
                    trySend(latestTokens)
                    return@addSnapshotListener
                }
                val parsed = snap?.documents
                    ?.mapNotNull { it.toTokenItem() }
                    ?.sortedWith(compareBy<TokenItem> { it.tokenNumber }.thenBy { it.id })
                    ?: emptyList()
                latestTokens = parsed
                markSyncSuccess()

                // Emit announcement if another device (e.g. laptop dashboard) called or recalled a token
                val serving = parsed.firstOrNull { it.status == TokenStatus.SERVING }
                val newKey = serving?.let { "${it.id}:${it.calledAtMillis ?: 0L}" }
                if (initialTokensLoaded && serving != null && newKey != lastObservedServingKey) {
                    val isRepeat = lastObservedServingKey?.startsWith("${serving.id}:") == true
                    emitAnnouncement(serving, latestSettings, isRepeat = isRepeat)
                }
                lastObservedServingKey = newKey
                initialTokensLoaded = true

                trySend(parsed)
            }
            awaitClose { reg.remove() }
        }
    }

    override val desksFlow: Flow<List<DeskRoom>> = listenerEpoch.flatMapLatest {
        callbackFlow {
            val reg = desksCol.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (err != null) {
                    markSyncFailure(err, OperationType.LIST, "clinics/$ownerUid/desks")
                    trySend(latestDesks)
                    return@addSnapshotListener
                }
                val parsed = snap?.documents
                    ?.mapNotNull { it.toDeskRoom() }
                    ?.sortedBy { it.id }
                    ?: emptyList()
                latestDesks = parsed
                markSyncSuccess()
                trySend(parsed)
            }
            awaitClose { reg.remove() }
        }
    }

    override val settingsFlow: Flow<ClinicSettings> = listenerEpoch.flatMapLatest {
        callbackFlow {
            val reg = settingsDoc.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (err != null) {
                    markSyncFailure(err, OperationType.GET, "clinics/$ownerUid/meta/settings")
                    trySend(latestSettings)
                    return@addSnapshotListener
                }
                val parsed = snap?.takeIf { it.exists() }?.toClinicSettings() ?: ClinicSettings()
                latestSettings = parsed
                markSyncSuccess()
                trySend(parsed)
            }
            awaitClose { reg.remove() }
        }
    }

    override val expensesFlow: Flow<List<ExpenseItem>> = listenerEpoch.flatMapLatest {
        callbackFlow {
            val reg = expensesCol.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (err != null) {
                    markSyncFailure(err, OperationType.LIST, "clinics/$ownerUid/expenses")
                    trySend(latestExpenses)
                    return@addSnapshotListener
                }
                val parsed = snap?.documents
                    ?.mapNotNull { it.toExpenseItem() }
                    ?.sortedByDescending { it.spentAtMillis }
                    ?: emptyList()
                latestExpenses = parsed
                markSyncSuccess()
                trySend(parsed)
            }
            awaitClose { reg.remove() }
        }
    }

    override val closingsFlow: Flow<List<DailyClosingRecord>> = listenerEpoch.flatMapLatest {
        callbackFlow {
            val reg = closingsCol.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (err != null) {
                    markSyncFailure(err, OperationType.LIST, "clinics/$ownerUid/closings")
                    trySend(latestClosings)
                    return@addSnapshotListener
                }
                val parsed = snap?.documents
                    ?.mapNotNull { it.toDailyClosingRecord() }
                    ?.sortedByDescending { it.dateKey }
                    ?: emptyList()
                latestClosings = parsed
                markSyncSuccess()
                trySend(parsed)
            }
            awaitClose { reg.remove() }
        }
    }

    override val prescriptionsFlow: Flow<List<PrescriptionItem>> = listenerEpoch.flatMapLatest {
        callbackFlow {
            val reg = prescriptionsCol.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (err != null) {
                    markSyncFailure(err, OperationType.LIST, "clinics/$ownerUid/prescriptions")
                    trySend(latestPrescriptions)
                    return@addSnapshotListener
                }
                val parsed = snap?.documents
                    ?.mapNotNull { it.toPrescriptionItem() }
                    ?.sortedByDescending { it.issuedAtMillis }
                    ?: emptyList()
                latestPrescriptions = parsed
                markSyncSuccess()
                trySend(parsed)
            }
            awaitClose { reg.remove() }
        }
    }

    /**
     * Forces a fresh server read across settings, desks, tokens, expenses, and closings, and re-attaches live listeners.
     */
    suspend fun forceRefreshFromServer(initialClinicName: String = latestSettings.clinicName): Int {
        requireUserId()
        return runWriteOrThrow(OperationType.LIST, "clinics/$ownerUid") {
            ensureSeededInternal(initialClinicName)
            val sSnap = settingsDoc.get(Source.SERVER).await()
            if (sSnap.exists()) {
                latestSettings = sSnap.toClinicSettings()
            }
            val dSnap = desksCol.get(Source.SERVER).await()
            latestDesks = dSnap.documents
                .mapNotNull { it.toDeskRoom() }
                .sortedBy { it.id }
            val tSnap = tokensCol.get(Source.SERVER).await()
            latestTokens = tSnap.documents
                .mapNotNull { it.toTokenItem() }
                .sortedWith(compareBy<TokenItem> { it.tokenNumber }.thenBy { it.id })
            val eSnap = expensesCol.get(Source.SERVER).await()
            latestExpenses = eSnap.documents
                .mapNotNull { it.toExpenseItem() }
                .sortedByDescending { it.spentAtMillis }
            val cSnap = closingsCol.get(Source.SERVER).await()
            latestClosings = cSnap.documents
                .mapNotNull { it.toDailyClosingRecord() }
                .sortedByDescending { it.dateKey }
            val rxSnap = prescriptionsCol.get(Source.SERVER).await()
            latestPrescriptions = rxSnap.documents
                .mapNotNull { it.toPrescriptionItem() }
                .sortedByDescending { it.issuedAtMillis }
            markSyncSuccess()
            listenerEpoch.value = listenerEpoch.value + 1
            latestTokens.size
        }
    }

    override suspend fun ensureSeeded(initialClinicName: String) {
        requireUserId()
        try {
            ensureSeededInternal(initialClinicName)
            markSyncSuccess()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            markSyncFailure(e, OperationType.WRITE, "clinics/$ownerUid")
        }
    }

    private suspend fun ensureSeededInternal(initialClinicName: String) {
        val desksSnap = desksCol.get().await()
        if (desksSnap.isEmpty) {
            val batch = firestore.batch()
            val defaults = listOf(
                DeskRoom(1L, "Doctor Room 1", "ڈاکٹر روم 1", ServiceCategory.DOCTOR, null),
                DeskRoom(2L, "Diagnostic Lab", "لیبارٹری", ServiceCategory.LAB, null),
                DeskRoom(3L, "Pharmacy", "فارمیسی", ServiceCategory.PHARMACY, null)
            )
            defaults.forEach { desk ->
                batch.set(desksCol.document(desk.id.toString()), desk.toFirestoreMap())
            }
            batch.commit().await()
        }

        val settingsSnap = settingsDoc.get().await()
        if (!settingsSnap.exists()) {
            val safeName = initialClinicName.trim().ifBlank { "My Clinic" }.take(80)
            val initial = ClinicSettings(
                clinicName = safeName,
                activeDeskId = 1L,
                nextTokenNumber = 1,
                defaultDoctorFee = 500,
                defaultLabFee = 300,
                defaultPharmacyFee = 0,
                voiceLanguage = VoiceLanguage.URDU,
                voiceSpeed = 0.95f,
                chimeEnabled = true,
                speakOnMobileController = false
            )
            settingsDoc.set(initial.toFirestoreMap()).await()
            latestSettings = initial
        } else {
            latestSettings = settingsSnap.toClinicSettings()
        }
    }

    override suspend fun callNextToken(filterByActiveDesk: Boolean): TokenItem? {
        requireUserId()
        return runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/tokens") {
            val now = System.currentTimeMillis()
            val config = currentSettings()
            val desk = currentActiveDesk(config)
            val all = fetchTokensSnapshot()

            val current = all.firstOrNull { it.status == TokenStatus.SERVING }
            val next = if (filterByActiveDesk) {
                all.filter { it.status == TokenStatus.WAITING && it.deskId == desk.id }
                    .minWithOrNull(compareBy<TokenItem> { it.tokenNumber }.thenBy { it.id })
                    ?: all.filter { it.status == TokenStatus.WAITING }
                        .minWithOrNull(compareBy<TokenItem> { it.tokenNumber }.thenBy { it.id })
            } else {
                all.filter { it.status == TokenStatus.WAITING }
                    .minWithOrNull(compareBy<TokenItem> { it.tokenNumber }.thenBy { it.id })
            } ?: return@runWriteOrThrow null

            val batch = firestore.batch()
            if (current != null) {
                batch.update(
                    tokensCol.document(current.id.toString()),
                    mapOf(
                        "status" to TokenStatus.DONE.name,
                        "completedAtMillis" to now,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            val promoted = next.copy(
                status = TokenStatus.SERVING,
                deskId = desk.id,
                deskName = desk.name,
                urduDeskName = desk.urduName,
                calledAtMillis = now,
                completedAtMillis = null
            )
            batch.update(
                tokensCol.document(promoted.id.toString()),
                mapOf(
                    "status" to TokenStatus.SERVING.name,
                    "deskId" to desk.id,
                    "deskName" to desk.name.take(80),
                    "urduDeskName" to desk.urduName.take(80),
                    "calledAtMillis" to now,
                    "completedAtMillis" to FieldValue.delete(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            lastObservedServingKey = "${promoted.id}:$now"
            batch.commit().await()
            emitAnnouncement(promoted, config, isRepeat = false)
            promoted
        }
    }

    override suspend fun callAgain() {
        requireUserId()
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/tokens") {
            val now = System.currentTimeMillis()
            val config = currentSettings()
            val current = fetchTokensSnapshot().firstOrNull { it.status == TokenStatus.SERVING }
                ?: return@runWriteOrThrow
            lastObservedServingKey = "${current.id}:$now"
            tokensCol.document(current.id.toString()).update(
                mapOf(
                    "calledAtMillis" to now,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            emitAnnouncement(current.copy(calledAtMillis = now), config, isRepeat = true)
        }
    }

    override suspend fun markCurrentDone() {
        requireUserId()
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/tokens") {
            val now = System.currentTimeMillis()
            val current = fetchTokensSnapshot().firstOrNull { it.status == TokenStatus.SERVING }
                ?: return@runWriteOrThrow
            tokensCol.document(current.id.toString()).update(
                mapOf(
                    "status" to TokenStatus.DONE.name,
                    "completedAtMillis" to now,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun markCurrentNoShow() {
        requireUserId()
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/tokens") {
            val now = System.currentTimeMillis()
            val current = fetchTokensSnapshot().firstOrNull { it.status == TokenStatus.SERVING }
                ?: return@runWriteOrThrow
            tokensCol.document(current.id.toString()).update(
                mapOf(
                    "status" to TokenStatus.NO_SHOW.name,
                    "completedAtMillis" to now,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun callSpecificNumber(tokenNumber: Int): TokenItem {
        requireUserId()
        val safeNumber = tokenNumber.coerceIn(1, 999999)
        return runWriteOrThrow(OperationType.WRITE, "clinics/$ownerUid/tokens") {
            val now = System.currentTimeMillis()
            val settingsSnap = settingsDoc.get().await()
            val config = if (settingsSnap.exists()) {
                settingsSnap.toClinicSettings().also { latestSettings = it }
            } else {
                latestSettings
            }
            val desk = currentActiveDesk(config)
            val all = fetchTokensSnapshot()

            val current = all.firstOrNull { it.status == TokenStatus.SERVING }
            val existing = all.firstOrNull { it.tokenNumber == safeNumber }
            val batch = firestore.batch()

            if (current != null && current.tokenNumber != safeNumber) {
                batch.update(
                    tokensCol.document(current.id.toString()),
                    mapOf(
                        "status" to TokenStatus.DONE.name,
                        "completedAtMillis" to now,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            val served = if (existing != null) {
                val updated = existing.copy(
                    status = TokenStatus.SERVING,
                    deskId = desk.id,
                    deskName = desk.name,
                    urduDeskName = desk.urduName,
                    calledAtMillis = now,
                    completedAtMillis = null
                )
                batch.update(
                    tokensCol.document(existing.id.toString()),
                    mapOf(
                        "status" to TokenStatus.SERVING.name,
                        "deskId" to desk.id,
                        "deskName" to desk.name.take(80),
                        "urduDeskName" to desk.urduName.take(80),
                        "calledAtMillis" to now,
                        "completedAtMillis" to FieldValue.delete(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                updated
            } else {
                val newId = generateNumericId()
                val created = TokenItem(
                    id = newId,
                    tokenNumber = safeNumber,
                    patientName = "",
                    category = desk.category,
                    deskId = desk.id,
                    deskName = desk.name,
                    urduDeskName = desk.urduName,
                    status = TokenStatus.SERVING,
                    feeAmount = config.defaultFeeFor(desk.category, desk),
                    paymentStatus = PaymentStatus.PENDING,
                    paymentMethod = PaymentMethod.NONE,
                    issuedAtMillis = now,
                    calledAtMillis = now
                )
                batch.set(tokensCol.document(newId.toString()), created.toCreateFirestoreMap())
                if (!settingsSnap.exists()) {
                    batch.set(
                        settingsDoc,
                        config.copy(nextTokenNumber = maxOf(config.nextTokenNumber, safeNumber + 1)).toFirestoreMap()
                    )
                } else if (safeNumber >= config.nextTokenNumber) {
                    batch.update(
                        settingsDoc,
                        mapOf(
                            "nextTokenNumber" to (safeNumber + 1L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                created
            }

            lastObservedServingKey = "${served.id}:$now"
            batch.commit().await()
            emitAnnouncement(served, config, isRepeat = false)
            served
        }
    }

    override suspend fun callTokenById(tokenId: Long): TokenItem? {
        requireUserId()
        return runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/tokens/$tokenId") {
            val now = System.currentTimeMillis()
            val config = currentSettings()
            val desk = currentActiveDesk(config)
            val all = fetchTokensSnapshot()
            val target = all.firstOrNull { it.id == tokenId } ?: return@runWriteOrThrow null
            val current = all.firstOrNull { it.status == TokenStatus.SERVING }

            val batch = firestore.batch()
            if (current != null && current.id != tokenId) {
                batch.update(
                    tokensCol.document(current.id.toString()),
                    mapOf(
                        "status" to TokenStatus.DONE.name,
                        "completedAtMillis" to now,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            val updated = target.copy(
                status = TokenStatus.SERVING,
                deskId = desk.id,
                deskName = desk.name,
                urduDeskName = desk.urduName,
                calledAtMillis = now,
                completedAtMillis = null
            )
            batch.update(
                tokensCol.document(target.id.toString()),
                mapOf(
                    "status" to TokenStatus.SERVING.name,
                    "deskId" to desk.id,
                    "deskName" to desk.name.take(80),
                    "urduDeskName" to desk.urduName.take(80),
                    "calledAtMillis" to now,
                    "completedAtMillis" to FieldValue.delete(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            lastObservedServingKey = "${updated.id}:$now"
            batch.commit().await()
            emitAnnouncement(updated, config, isRepeat = false)
            updated
        }
    }

    override suspend fun recallTokenToQueue(tokenId: Long) {
        requireUserId()
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/tokens/$tokenId") {
            tokensCol.document(tokenId.toString()).update(
                mapOf(
                    "status" to TokenStatus.WAITING.name,
                    "calledAtMillis" to FieldValue.delete(),
                    "completedAtMillis" to FieldValue.delete(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun markTokenNoShow(tokenId: Long) {
        requireUserId()
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/tokens/$tokenId") {
            tokensCol.document(tokenId.toString()).update(
                mapOf(
                    "status" to TokenStatus.NO_SHOW.name,
                    "completedAtMillis" to System.currentTimeMillis(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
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
    ): TokenItem {
        requireUserId()
        val now = System.currentTimeMillis()
        val safeName = patientName.trim().take(100)
        val safeAge = patientAge.trim().take(20)
        val safeGender = patientGender.trim().let {
            if (it in setOf("Male", "Female", "Other")) it else ""
        }
        val safePhone = patientPhone.trim().take(24)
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
        val newId = generateNumericId()

        return runWriteOrThrow(OperationType.CREATE, "clinics/$ownerUid/tokens/$newId") {
            firestore.runTransaction { tx ->
                val settingsSnap = tx.get(settingsDoc)
                val currentNext = (settingsSnap.get("nextTokenNumber") as? Number)?.toInt()?.coerceAtLeast(1) ?: 1
                val token = TokenItem(
                    id = newId,
                    tokenNumber = currentNext,
                    patientName = safeName,
                    patientAge = safeAge,
                    patientGender = safeGender,
                    patientPhone = safePhone,
                    category = category,
                    deskId = desk.id,
                    deskName = desk.name.take(80),
                    urduDeskName = desk.urduName.take(80),
                    status = TokenStatus.WAITING,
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
                    issuedAtMillis = now
                )
                tx.set(tokensCol.document(newId.toString()), token.toCreateFirestoreMap())
                if (settingsSnap.exists()) {
                    tx.update(
                        settingsDoc,
                        mapOf(
                            "nextTokenNumber" to (currentNext + 1L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.set(
                        settingsDoc,
                        latestSettings.copy(nextTokenNumber = currentNext + 1).toFirestoreMap()
                    )
                }
                token
            }.await()
        }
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
        requireUserId()
        val existingRefundedAt = latestTokens.firstOrNull { it.id == tokenId }?.refundedAtMillis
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
            existingRefundedAtMillis = existingRefundedAt
        )
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/tokens/$tokenId") {
            val payload = mutableMapOf<String, Any>(
                "feeAmount" to bill.feeAmount.toLong(),
                "originalFee" to bill.originalFee.toLong(),
                "discountAmount" to bill.discountAmount.toLong(),
                "discountReason" to bill.discountReason,
                "paidAmount" to bill.paidAmount.toLong(),
                "refundAmount" to bill.refundAmount.toLong(),
                "refundReason" to bill.refundReason,
                "paymentStatus" to bill.paymentStatus.name,
                "paymentMethod" to bill.paymentMethod.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (bill.refundedAtMillis != null) {
                payload["refundedAtMillis"] = bill.refundedAtMillis
            } else {
                payload["refundedAtMillis"] = FieldValue.delete()
            }
            tokensCol.document(tokenId.toString()).update(payload).await()
        }
    }

    override suspend fun addExpense(
        title: String,
        category: ExpenseCategory,
        amount: Int,
        paymentMethod: PaymentMethod,
        notes: String,
        spentAtMillis: Long
    ): ExpenseItem {
        requireUserId()
        val trimmedTitle = title.trim().take(100)
        require(trimmedTitle.isNotEmpty()) { "Expense title is required." }
        val safeAmount = amount.coerceIn(1, 10_000_000)
        val safeMethod = if (paymentMethod == PaymentMethod.NONE) PaymentMethod.CASH else paymentMethod
        val safeNotes = notes.trim().take(200)
        val newId = generateNumericId()
        val item = ExpenseItem(
            id = newId,
            title = trimmedTitle,
            category = category,
            amount = safeAmount,
            paymentMethod = safeMethod,
            notes = safeNotes,
            spentAtMillis = spentAtMillis.coerceAtLeast(0L)
        )
        return runWriteOrThrow(OperationType.CREATE, "clinics/$ownerUid/expenses/$newId") {
            expensesCol.document(newId.toString()).set(
                mapOf(
                    "expenseId" to newId,
                    "title" to item.title,
                    "category" to item.category.name,
                    "amount" to item.amount.toLong(),
                    "paymentMethod" to item.paymentMethod.name,
                    "notes" to item.notes,
                    "spentAtMillis" to item.spentAtMillis,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            item
        }
    }

    override suspend fun deleteExpense(expenseId: Long) {
        requireUserId()
        runWriteOrThrow(OperationType.DELETE, "clinics/$ownerUid/expenses/$expenseId") {
            expensesCol.document(expenseId.toString()).delete().await()
        }
    }

    override suspend fun saveDailyClosing(closing: DailyClosingRecord) {
        requireUserId()
        val docRef = closingsCol.document(closing.dateKey)
        runWriteOrThrow(OperationType.WRITE, "clinics/$ownerUid/closings/${closing.dateKey}") {
            val snap = docRef.get().await()
            val common = mapOf(
                "closingId" to closing.dateKey,
                "dateKey" to closing.dateKey,
                "openingCash" to closing.openingCash.coerceIn(0, 100_000_000).toLong(),
                "grossCollected" to closing.grossCollected.coerceIn(0, 100_000_000).toLong(),
                "cashCollected" to closing.cashCollected.coerceIn(0, 100_000_000).toLong(),
                "easypaisaCollected" to closing.easypaisaCollected.coerceIn(0, 100_000_000).toLong(),
                "jazzcashCollected" to closing.jazzcashCollected.coerceIn(0, 100_000_000).toLong(),
                "cardCollected" to closing.cardCollected.coerceIn(0, 100_000_000).toLong(),
                "totalDiscounts" to closing.totalDiscounts.coerceIn(0, 100_000_000).toLong(),
                "totalRefunds" to closing.totalRefunds.coerceIn(0, 100_000_000).toLong(),
                "totalExpenses" to closing.totalExpenses.coerceIn(0, 100_000_000).toLong(),
                "cashExpenses" to closing.cashExpenses.coerceIn(0, 100_000_000).toLong(),
                "pendingDues" to closing.pendingDues.coerceIn(0, 100_000_000).toLong(),
                "expectedDrawerCash" to closing.expectedDrawerCash.coerceIn(-100_000_000, 100_000_000).toLong(),
                "actualDrawerCash" to closing.actualDrawerCash.coerceIn(0, 100_000_000).toLong(),
                "variance" to closing.variance.coerceIn(-100_000_000, 100_000_000).toLong(),
                "tokenCount" to closing.tokenCount.coerceIn(0, 1_000_000).toLong(),
                "notes" to closing.notes.trim().take(300),
                "closedAtMillis" to closing.closedAtMillis.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (snap.exists()) {
                // Preserve immutable createdAt field on update per firestore.rules
                docRef.update(common).await()
            } else {
                docRef.set(common + ("createdAt" to FieldValue.serverTimestamp())).await()
            }
        }
    }

    override suspend fun deleteClosing(closingId: String) {
        requireUserId()
        runWriteOrThrow(OperationType.DELETE, "clinics/$ownerUid/closings/$closingId") {
            closingsCol.document(closingId).delete().await()
        }
    }

    override suspend fun savePrescription(prescription: PrescriptionItem): PrescriptionItem {
        requireUserId()
        val safePatient = prescription.patientName.trim().ifBlank { "Patient" }.take(100)
        val isNew = prescription.id <= 0L
        val rxId = if (isNew) generateNumericId() else prescription.id
        val normalized = prescription.copy(
            id = rxId,
            tokenId = prescription.tokenId.coerceAtLeast(0L),
            tokenNumber = prescription.tokenNumber.coerceIn(0, 999999),
            deskId = prescription.deskId.coerceAtLeast(1L),
            doctorName = prescription.doctorName.trim().take(80),
            patientName = safePatient,
            patientAgeGender = prescription.patientAgeGender.trim().take(40),
            vitals = prescription.vitals.trim().take(120),
            diagnosis = prescription.diagnosis.trim().take(300),
            medicines = prescription.medicines
                .filter { it.name.isNotBlank() }
                .take(25)
                .map {
                    MedicineEntry(
                        name = it.name.trim().take(100),
                        dosage = it.dosage.trim().take(60),
                        frequency = it.frequency.trim().take(40),
                        duration = it.duration.trim().take(40),
                        instruction = it.instruction.trim().take(120)
                    )
                },
            advisoryNotes = prescription.advisoryNotes.trim().take(800),
            labTests = prescription.labTests.trim().take(300),
            followUpDate = prescription.followUpDate.trim().take(40),
            issuedAtMillis = prescription.issuedAtMillis.coerceAtLeast(0L)
        )
        val medMaps = normalized.medicines.map { m ->
            mapOf(
                "name" to m.name,
                "dosage" to m.dosage,
                "frequency" to m.frequency,
                "duration" to m.duration,
                "instruction" to m.instruction
            )
        }
        val common = mapOf(
            "rxId" to normalized.id,
            "tokenId" to normalized.tokenId,
            "tokenNumber" to normalized.tokenNumber.toLong(),
            "deskId" to normalized.deskId,
            "doctorName" to normalized.doctorName,
            "patientName" to normalized.patientName,
            "patientAgeGender" to normalized.patientAgeGender,
            "vitals" to normalized.vitals,
            "diagnosis" to normalized.diagnosis,
            "medicines" to medMaps,
            "advisoryNotes" to normalized.advisoryNotes,
            "labTests" to normalized.labTests,
            "followUpDate" to normalized.followUpDate,
            "issuedAtMillis" to normalized.issuedAtMillis,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        val docRef = prescriptionsCol.document(rxId.toString())
        return runWriteOrThrow(
            if (isNew) OperationType.CREATE else OperationType.UPDATE,
            "clinics/$ownerUid/prescriptions/$rxId"
        ) {
            if (isNew) {
                docRef.set(common + ("createdAt" to FieldValue.serverTimestamp())).await()
            } else {
                val snap = docRef.get().await()
                if (snap.exists()) {
                    docRef.update(common).await()
                } else {
                    docRef.set(common + ("createdAt" to FieldValue.serverTimestamp())).await()
                }
            }
            normalized
        }
    }

    override suspend fun deletePrescription(rxId: Long) {
        requireUserId()
        runWriteOrThrow(OperationType.DELETE, "clinics/$ownerUid/prescriptions/$rxId") {
            prescriptionsCol.document(rxId.toString()).delete().await()
        }
    }

    override suspend fun resetDailyCounter(clearExistingTokens: Boolean) {
        requireUserId()
        runWriteOrThrow(OperationType.WRITE, "clinics/$ownerUid/meta/settings") {
            if (clearExistingTokens) {
                val snap = tokensCol.get().await()
                val chunks = snap.documents.chunked(400)
                for (chunk in chunks) {
                    val batch = firestore.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
                lastObservedServingKey = null
            }
            upsertSettings(mapOf("nextTokenNumber" to 1L)) { it.copy(nextTokenNumber = 1) }
        }
    }

    override suspend fun setActiveDesk(deskId: Long) {
        requireUserId()
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            upsertSettings(mapOf("activeDeskId" to deskId)) { it.copy(activeDeskId = deskId) }
        }
    }

    override suspend fun addDesk(
        name: String,
        urduName: String,
        category: ServiceCategory,
        defaultFee: Int?,
        commissionPercent: Int?
    ) {
        requireUserId()
        val trimmed = name.trim().take(80)
        if (trimmed.isEmpty()) return
        val id = generateNumericId()
        val desk = DeskRoom(
            id = id,
            name = trimmed,
            urduName = urduName.trim().take(80),
            category = category,
            defaultFee = defaultFee?.coerceIn(0, 1_000_000),
            commissionPercent = commissionPercent?.coerceIn(0, 100)
        )
        runWriteOrThrow(OperationType.CREATE, "clinics/$ownerUid/desks/$id") {
            desksCol.document(id.toString()).set(desk.toFirestoreMap()).await()
        }
    }

    override suspend fun updateDesk(desk: DeskRoom) {
        requireUserId()
        val trimmed = desk.name.trim().take(80)
        if (trimmed.isEmpty()) return
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/desks/${desk.id}") {
            val payload = mutableMapOf<String, Any>(
                "deskId" to desk.id,
                "name" to trimmed,
                "urduName" to desk.urduName.trim().take(80),
                "category" to desk.category.displayName,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (desk.defaultFee != null) {
                payload["defaultFee"] = desk.defaultFee.coerceIn(0, 1_000_000).toLong()
            } else {
                payload["defaultFee"] = FieldValue.delete()
            }
            if (desk.commissionPercent != null) {
                payload["commissionPercent"] = desk.commissionPercent.coerceIn(0, 100).toLong()
            } else {
                payload["commissionPercent"] = FieldValue.delete()
            }
            desksCol.document(desk.id.toString()).update(payload).await()
        }
    }

    override suspend fun deleteDesk(deskId: Long) {
        requireUserId()
        runWriteOrThrow(OperationType.DELETE, "clinics/$ownerUid/desks/$deskId") {
            val snap = desksCol.get().await()
            if (snap.size() <= 1) return@runWriteOrThrow
            desksCol.document(deskId.toString()).delete().await()
            val config = currentSettings()
            if (config.activeDeskId == deskId) {
                val fallback = snap.documents
                    .mapNotNull { it.toDeskRoom() }
                    .firstOrNull { it.id != deskId }
                if (fallback != null) {
                    upsertSettings(mapOf("activeDeskId" to fallback.id)) {
                        it.copy(activeDeskId = fallback.id)
                    }
                }
            }
        }
    }

    override suspend fun updateClinicName(name: String) {
        requireUserId()
        val trimmed = name.trim().take(80)
        if (trimmed.isEmpty()) return
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            upsertSettings(mapOf("clinicName" to trimmed)) { it.copy(clinicName = trimmed) }
        }
    }

    override suspend fun updateDefaultFees(doctorFee: Int, labFee: Int, pharmacyFee: Int) {
        requireUserId()
        val dFee = doctorFee.coerceIn(0, 1_000_000)
        val lFee = labFee.coerceIn(0, 1_000_000)
        val pFee = pharmacyFee.coerceIn(0, 1_000_000)
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            upsertSettings(
                mapOf(
                    "defaultDoctorFee" to dFee.toLong(),
                    "defaultLabFee" to lFee.toLong(),
                    "defaultPharmacyFee" to pFee.toLong()
                )
            ) {
                it.copy(
                    defaultDoctorFee = dFee,
                    defaultLabFee = lFee,
                    defaultPharmacyFee = pFee
                )
            }
        }
    }

    override suspend fun updateVoiceLanguage(language: VoiceLanguage) {
        requireUserId()
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            upsertSettings(mapOf("voiceLanguage" to language.name)) { it.copy(voiceLanguage = language) }
        }
    }

    override suspend fun updateVoiceSpeed(speed: Float) {
        requireUserId()
        val safeSpeed = speed.coerceIn(0.6f, 1.4f)
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            upsertSettings(mapOf("voiceSpeed" to safeSpeed.toDouble())) { it.copy(voiceSpeed = safeSpeed) }
        }
    }

    override suspend fun updateChimeEnabled(enabled: Boolean) {
        requireUserId()
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            upsertSettings(mapOf("chimeEnabled" to enabled)) { it.copy(chimeEnabled = enabled) }
        }
    }

    override suspend fun updateSpeakOnMobileController(enabled: Boolean) {
        requireUserId()
        runWriteOrThrow(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            upsertSettings(mapOf("speakOnMobileController" to enabled)) {
                it.copy(speakOnMobileController = enabled)
            }
        }
    }

    override suspend fun triggerTestAnnouncement() {
        val config = latestSettings
        val desk = currentActiveDesk(config)
        val current = latestTokens.firstOrNull { it.status == TokenStatus.SERVING }
        val tokenNumber = current?.tokenNumber ?: (config.nextTokenNumber - 1).coerceAtLeast(1)
        val roomName = current?.deskName ?: desk.name
        val urduRoomName = current?.urduDeskName?.ifBlank { roomName }
            ?: desk.urduName.ifBlank { roomName }
        val category = current?.category ?: desk.category
        _announcements.tryEmit(
            CallAnnouncementEvent(
                tokenNumber = tokenNumber,
                roomName = roomName,
                urduRoomName = urduRoomName,
                category = category,
                isRepeatCall = true,
                voiceLanguage = config.voiceLanguage,
                voiceSpeed = config.voiceSpeed,
                chimeEnabled = config.chimeEnabled
            )
        )
    }

    /**
     * Safely updates settingsDoc if it exists, or creates a full valid settings doc matching firestore.rules.
     */
    private suspend fun upsertSettings(
        patch: Map<String, Any>,
        applyToLocal: (ClinicSettings) -> ClinicSettings
    ) {
        val snap = settingsDoc.get().await()
        if (snap.exists()) {
            settingsDoc.update(patch + ("updatedAt" to FieldValue.serverTimestamp())).await()
        } else {
            val full = applyToLocal(latestSettings)
            settingsDoc.set(full.toFirestoreMap()).await()
            latestSettings = full
        }
    }

    private fun requireUserId() {
        require(ownerUid.isNotBlank() && ownerUid != "default") {
            "Signed-in Google account required for cloud queue sync."
        }
    }

    private suspend fun currentSettings(): ClinicSettings {
        val snap = settingsDoc.get().await()
        return if (snap.exists()) {
            snap.toClinicSettings().also { latestSettings = it }
        } else {
            latestSettings
        }
    }

    private suspend fun fetchTokensSnapshot(): List<TokenItem> {
        val snap = tokensCol.get().await()
        return snap.documents
            .mapNotNull { it.toTokenItem() }
            .sortedWith(compareBy<TokenItem> { it.tokenNumber }.thenBy { it.id })
    }

    private fun currentActiveDesk(config: ClinicSettings): DeskRoom {
        return latestDesks.firstOrNull { it.id == config.activeDeskId }
            ?: latestDesks.firstOrNull()
            ?: DeskRoom(
                id = 1L,
                name = "Doctor Room 1",
                urduName = "ڈاکٹر روم 1",
                category = ServiceCategory.DOCTOR
            )
    }

    private fun emitAnnouncement(token: TokenItem, config: ClinicSettings, isRepeat: Boolean) {
        _announcements.tryEmit(
            CallAnnouncementEvent(
                tokenNumber = token.tokenNumber,
                roomName = token.deskName,
                urduRoomName = token.urduDeskName.ifBlank { token.deskName },
                category = token.category,
                isRepeatCall = isRepeat,
                voiceLanguage = config.voiceLanguage,
                voiceSpeed = config.voiceSpeed,
                chimeEnabled = config.chimeEnabled
            )
        )
    }

    private suspend fun <T> runWriteOrThrow(
        op: OperationType,
        path: String,
        block: suspend () -> T
    ): T {
        return try {
            val result = block()
            markSyncSuccess()
            result
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val message = markSyncFailure(e, op, path)
            throw IllegalStateException(message, e)
        }
    }

    private fun generateNumericId(): Long {
        val ts = System.currentTimeMillis()
        return (ts * 10L) + (1..9).random()
    }

    private fun ClinicSettings.toFirestoreMap(): Map<String, Any> = mapOf(
        "clinicName" to clinicName.trim().ifBlank { "My Clinic" }.take(80),
        "activeDeskId" to activeDeskId.coerceAtLeast(1L),
        "nextTokenNumber" to nextTokenNumber.coerceIn(1, 999999).toLong(),
        "defaultDoctorFee" to defaultDoctorFee.coerceIn(0, 1_000_000).toLong(),
        "defaultLabFee" to defaultLabFee.coerceIn(0, 1_000_000).toLong(),
        "defaultPharmacyFee" to defaultPharmacyFee.coerceIn(0, 1_000_000).toLong(),
        "voiceLanguage" to voiceLanguage.name,
        "voiceSpeed" to voiceSpeed.coerceIn(0.6f, 1.4f).toDouble(),
        "chimeEnabled" to chimeEnabled,
        "speakOnMobileController" to speakOnMobileController,
        "updatedAt" to FieldValue.serverTimestamp()
    )

    private fun DeskRoom.toFirestoreMap(): Map<String, Any> = buildMap {
        put("deskId", id.coerceAtLeast(1L))
        put("name", name.trim().ifBlank { "Room" }.take(80))
        put("urduName", urduName.trim().take(80))
        put("category", category.displayName)
        defaultFee?.let { put("defaultFee", it.coerceIn(0, 1_000_000).toLong()) }
        commissionPercent?.let { put("commissionPercent", it.coerceIn(0, 100).toLong()) }
        put("updatedAt", FieldValue.serverTimestamp())
    }

    private fun TokenItem.toCreateFirestoreMap(): Map<String, Any> = buildMap {
        put("tokenId", id.coerceAtLeast(1L))
        put("tokenNumber", tokenNumber.coerceIn(1, 999999).toLong())
        put("patientName", patientName.trim().take(100))
        put("patientAge", patientAge.trim().take(20))
        put("patientGender", patientGender.trim().let { if (it in setOf("Male", "Female", "Other")) it else "" })
        put("patientPhone", patientPhone.trim().take(24))
        put("category", category.displayName)
        put("deskId", deskId.coerceAtLeast(1L))
        put("deskName", deskName.trim().ifBlank { "Room" }.take(80))
        put("urduDeskName", urduDeskName.trim().take(80))
        put("status", status.name)
        put("feeAmount", feeAmount.coerceIn(0, 1_000_000).toLong())
        put("originalFee", effectiveOriginalFee.coerceIn(0, 1_000_000).toLong())
        put("discountAmount", discountAmount.coerceIn(0, 1_000_000).toLong())
        put("discountReason", discountReason.trim().take(120))
        put("paidAmount", effectivePaidAmount.coerceIn(0, 1_000_000).toLong())
        put("refundAmount", effectiveRefundAmount.coerceIn(0, 1_000_000).toLong())
        put("refundReason", refundReason.trim().take(120))
        refundedAtMillis?.let { put("refundedAtMillis", it.coerceAtLeast(0L)) }
        put("paymentStatus", paymentStatus.name)
        put("paymentMethod", paymentMethod.name)
        put("issuedAtMillis", issuedAtMillis.coerceAtLeast(0L))
        calledAtMillis?.let { put("calledAtMillis", it.coerceAtLeast(0L)) }
        completedAtMillis?.let { put("completedAtMillis", it.coerceAtLeast(0L)) }
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    private fun DocumentSnapshot.toClinicSettings(): ClinicSettings {
        val data = data ?: return ClinicSettings()
        return ClinicSettings(
            clinicName = (data["clinicName"] as? String)?.ifBlank { "My Clinic" } ?: "My Clinic",
            activeDeskId = (data["activeDeskId"] as? Number)?.toLong()?.coerceAtLeast(1L) ?: 1L,
            nextTokenNumber = (data["nextTokenNumber"] as? Number)?.toInt()?.coerceAtLeast(1) ?: 1,
            defaultDoctorFee = (data["defaultDoctorFee"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 500,
            defaultLabFee = (data["defaultLabFee"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 300,
            defaultPharmacyFee = (data["defaultPharmacyFee"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            voiceLanguage = (data["voiceLanguage"] as? String)?.let { raw ->
                VoiceLanguage.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            } ?: VoiceLanguage.URDU,
            voiceSpeed = ((data["voiceSpeed"] as? Number)?.toFloat() ?: 0.95f).coerceIn(0.6f, 1.4f),
            chimeEnabled = data["chimeEnabled"] as? Boolean ?: true,
            speakOnMobileController = data["speakOnMobileController"] as? Boolean ?: false
        )
    }

    private fun DocumentSnapshot.toDeskRoom(): DeskRoom? {
        val data = data ?: return null
        val deskId = (data["deskId"] as? Number)?.toLong() ?: id.toLongOrNull() ?: return null
        return DeskRoom(
            id = deskId,
            name = (data["name"] as? String)?.ifBlank { "Room $deskId" } ?: "Room $deskId",
            urduName = data["urduName"] as? String ?: "",
            category = ServiceCategory.fromString(data["category"] as? String ?: "Doctor"),
            defaultFee = (data["defaultFee"] as? Number)?.toInt()?.coerceAtLeast(0),
            commissionPercent = (data["commissionPercent"] as? Number)?.toInt()?.coerceIn(0, 100)
        )
    }

    private fun DocumentSnapshot.toTokenItem(): TokenItem? {
        val data = data ?: return null
        val tokenId = (data["tokenId"] as? Number)?.toLong() ?: id.toLongOrNull() ?: return null
        val tokenNumber = (data["tokenNumber"] as? Number)?.toInt() ?: return null
        val fee = (data["feeAmount"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
        return TokenItem(
            id = tokenId,
            tokenNumber = tokenNumber,
            patientName = data["patientName"] as? String ?: "",
            patientAge = data["patientAge"] as? String ?: "",
            patientGender = data["patientGender"] as? String ?: "",
            patientPhone = data["patientPhone"] as? String ?: "",
            category = ServiceCategory.fromString(data["category"] as? String ?: "Doctor"),
            deskId = (data["deskId"] as? Number)?.toLong() ?: 1L,
            deskName = (data["deskName"] as? String)?.ifBlank { "Room" } ?: "Room",
            urduDeskName = data["urduDeskName"] as? String ?: "",
            status = (data["status"] as? String)?.let { raw ->
                TokenStatus.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            } ?: TokenStatus.WAITING,
            feeAmount = fee,
            originalFee = (data["originalFee"] as? Number)?.toInt()?.coerceAtLeast(0) ?: fee,
            discountAmount = (data["discountAmount"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            discountReason = data["discountReason"] as? String ?: "",
            paidAmount = (data["paidAmount"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            refundAmount = (data["refundAmount"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            refundReason = data["refundReason"] as? String ?: "",
            refundedAtMillis = (data["refundedAtMillis"] as? Number)?.toLong(),
            paymentStatus = PaymentStatus.fromString(data["paymentStatus"] as? String ?: "PAID"),
            paymentMethod = PaymentMethod.fromString(data["paymentMethod"] as? String ?: "CASH"),
            issuedAtMillis = (data["issuedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            calledAtMillis = (data["calledAtMillis"] as? Number)?.toLong(),
            completedAtMillis = (data["completedAtMillis"] as? Number)?.toLong()
        )
    }

    private fun DocumentSnapshot.toExpenseItem(): ExpenseItem? {
        val data = data ?: return null
        val expenseId = (data["expenseId"] as? Number)?.toLong() ?: id.toLongOrNull() ?: return null
        val amount = (data["amount"] as? Number)?.toInt()?.coerceAtLeast(0) ?: return null
        return ExpenseItem(
            id = expenseId,
            title = (data["title"] as? String)?.ifBlank { "Expense" } ?: "Expense",
            category = ExpenseCategory.fromString(data["category"] as? String ?: "OTHER"),
            amount = amount,
            paymentMethod = PaymentMethod.fromString(data["paymentMethod"] as? String ?: "CASH"),
            notes = data["notes"] as? String ?: "",
            spentAtMillis = (data["spentAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    private fun DocumentSnapshot.toDailyClosingRecord(): DailyClosingRecord? {
        val data = data ?: return null
        val dateKey = (data["dateKey"] as? String)?.ifBlank { id } ?: id
        return DailyClosingRecord(
            dateKey = dateKey,
            openingCash = (data["openingCash"] as? Number)?.toInt() ?: 0,
            grossCollected = (data["grossCollected"] as? Number)?.toInt() ?: 0,
            cashCollected = (data["cashCollected"] as? Number)?.toInt() ?: 0,
            easypaisaCollected = (data["easypaisaCollected"] as? Number)?.toInt() ?: 0,
            jazzcashCollected = (data["jazzcashCollected"] as? Number)?.toInt() ?: 0,
            cardCollected = (data["cardCollected"] as? Number)?.toInt() ?: 0,
            totalDiscounts = (data["totalDiscounts"] as? Number)?.toInt() ?: 0,
            totalRefunds = (data["totalRefunds"] as? Number)?.toInt() ?: 0,
            totalExpenses = (data["totalExpenses"] as? Number)?.toInt() ?: 0,
            cashExpenses = (data["cashExpenses"] as? Number)?.toInt() ?: 0,
            pendingDues = (data["pendingDues"] as? Number)?.toInt() ?: 0,
            expectedDrawerCash = (data["expectedDrawerCash"] as? Number)?.toInt() ?: 0,
            actualDrawerCash = (data["actualDrawerCash"] as? Number)?.toInt() ?: 0,
            variance = (data["variance"] as? Number)?.toInt() ?: 0,
            tokenCount = (data["tokenCount"] as? Number)?.toInt() ?: 0,
            notes = data["notes"] as? String ?: "",
            closedAtMillis = (data["closedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    private fun DocumentSnapshot.toPrescriptionItem(): PrescriptionItem? {
        val data = data ?: return null
        val rxId = (data["rxId"] as? Number)?.toLong() ?: id.toLongOrNull() ?: return null
        val rawMeds = data["medicines"] as? List<*> ?: emptyList<Any>()
        val meds = rawMeds.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val name = (m["name"] as? String)?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            MedicineEntry(
                name = name,
                dosage = (m["dosage"] as? String).orEmpty(),
                frequency = (m["frequency"] as? String).orEmpty(),
                duration = (m["duration"] as? String).orEmpty(),
                instruction = (m["instruction"] as? String).orEmpty()
            )
        }
        return PrescriptionItem(
            id = rxId,
            tokenId = (data["tokenId"] as? Number)?.toLong() ?: 0L,
            tokenNumber = (data["tokenNumber"] as? Number)?.toInt() ?: 0,
            deskId = (data["deskId"] as? Number)?.toLong() ?: 1L,
            doctorName = (data["doctorName"] as? String).orEmpty(),
            patientName = (data["patientName"] as? String)?.ifBlank { "Patient" } ?: "Patient",
            patientAgeGender = (data["patientAgeGender"] as? String).orEmpty(),
            vitals = (data["vitals"] as? String).orEmpty(),
            diagnosis = (data["diagnosis"] as? String).orEmpty(),
            medicines = meds,
            advisoryNotes = (data["advisoryNotes"] as? String).orEmpty(),
            labTests = (data["labTests"] as? String).orEmpty(),
            followUpDate = (data["followUpDate"] as? String).orEmpty(),
            issuedAtMillis = (data["issuedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }
}
