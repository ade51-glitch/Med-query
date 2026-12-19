package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.CallAnnouncementEvent
import com.example.data.model.ClinicSettings
import com.example.data.model.DeskRoom
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenItem
import com.example.data.model.TokenStatus
import com.example.data.model.VoiceLanguage
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Cloud-synced QueueRepository backed by Firebase Firestore under /clinics/{ownerUid}/...
 * Every mutation syncs live between the Android phone, Smart TV LAN server, and Laptop Web Dashboard.
 */
class FirestoreQueueRepository(
    context: Context,
    private val ownerUid: String,
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(
        context.getString(R.string.firestore_database_id)
    )
) : QueueRepository {

    private val clinicRoot = firestore.collection("clinics").document(ownerUid)
    private val settingsDoc = clinicRoot.collection("meta").document("settings")
    private val desksCol = clinicRoot.collection("desks")
    private val tokensCol = clinicRoot.collection("tokens")

    private val _announcements = MutableSharedFlow<CallAnnouncementEvent>(extraBufferCapacity = 16)
    override val announcements: SharedFlow<CallAnnouncementEvent> = _announcements.asSharedFlow()

    @Volatile
    private var latestSettings: ClinicSettings = ClinicSettings()

    @Volatile
    private var latestDesks: List<DeskRoom> = emptyList()

    @Volatile
    private var latestTokens: List<TokenItem> = emptyList()

    @Volatile
    private var lastObservedServingKey: String? = null

    @Volatile
    private var initialTokensLoaded: Boolean = false

    override val tokensFlow: Flow<List<TokenItem>> = callbackFlow {
        val reg = tokensCol.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
            if (err != null) {
                handleFirestoreError(err, OperationType.LIST, "clinics/$ownerUid/tokens")
                close(err)
                return@addSnapshotListener
            }
            val parsed = snap?.documents
                ?.mapNotNull { it.toTokenItem() }
                ?.sortedWith(compareBy<TokenItem> { it.tokenNumber }.thenBy { it.id })
                ?: emptyList()
            latestTokens = parsed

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

    override val desksFlow: Flow<List<DeskRoom>> = callbackFlow {
        val reg = desksCol.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
            if (err != null) {
                handleFirestoreError(err, OperationType.LIST, "clinics/$ownerUid/desks")
                close(err)
                return@addSnapshotListener
            }
            val parsed = snap?.documents
                ?.mapNotNull { it.toDeskRoom() }
                ?.sortedBy { it.id }
                ?: emptyList()
            latestDesks = parsed
            trySend(parsed)
        }
        awaitClose { reg.remove() }
    }

    override val settingsFlow: Flow<ClinicSettings> = callbackFlow {
        val reg = settingsDoc.addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
            if (err != null) {
                handleFirestoreError(err, OperationType.GET, "clinics/$ownerUid/meta/settings")
                close(err)
                return@addSnapshotListener
            }
            val parsed = snap?.takeIf { it.exists() }?.toClinicSettings() ?: ClinicSettings()
            latestSettings = parsed
            trySend(parsed)
        }
        awaitClose { reg.remove() }
    }

    override suspend fun ensureSeeded(initialClinicName: String) {
        requireUserId()
        runSafely(OperationType.WRITE, "clinics/$ownerUid") {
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
            }
        }
    }

    override suspend fun callNextToken(filterByActiveDesk: Boolean): TokenItem? {
        requireUserId()
        return runSafely(OperationType.UPDATE, "clinics/$ownerUid/tokens") {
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
            } ?: return@runSafely null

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
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/tokens") {
            val now = System.currentTimeMillis()
            val config = currentSettings()
            val current = fetchTokensSnapshot().firstOrNull { it.status == TokenStatus.SERVING }
                ?: return@runSafely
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
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/tokens") {
            val now = System.currentTimeMillis()
            val current = fetchTokensSnapshot().firstOrNull { it.status == TokenStatus.SERVING }
                ?: return@runSafely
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
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/tokens") {
            val now = System.currentTimeMillis()
            val current = fetchTokensSnapshot().firstOrNull { it.status == TokenStatus.SERVING }
                ?: return@runSafely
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
        return runSafely(OperationType.WRITE, "clinics/$ownerUid/tokens") {
            val now = System.currentTimeMillis()
            val config = currentSettings()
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
                if (safeNumber >= config.nextTokenNumber) {
                    batch.set(
                        settingsDoc,
                        mapOf(
                            "nextTokenNumber" to (safeNumber + 1L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    )
                }
                created
            }

            lastObservedServingKey = "${served.id}:$now"
            batch.commit().await()
            emitAnnouncement(served, config, isRepeat = false)
            served
        } ?: TokenItem(
            id = generateNumericId(),
            tokenNumber = safeNumber,
            category = ServiceCategory.DOCTOR,
            deskId = 1L,
            deskName = "Doctor Room 1",
            status = TokenStatus.SERVING,
            issuedAtMillis = System.currentTimeMillis()
        )
    }

    override suspend fun callTokenById(tokenId: Long): TokenItem? {
        requireUserId()
        return runSafely(OperationType.UPDATE, "clinics/$ownerUid/tokens/$tokenId") {
            val now = System.currentTimeMillis()
            val config = currentSettings()
            val desk = currentActiveDesk(config)
            val all = fetchTokensSnapshot()
            val target = all.firstOrNull { it.id == tokenId } ?: return@runSafely null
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
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/tokens/$tokenId") {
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
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/tokens/$tokenId") {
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
        paymentMethod: PaymentMethod
    ): TokenItem {
        requireUserId()
        val safeName = patientName.trim().take(100)
        val safeFee = if (paymentStatus == PaymentStatus.FREE) 0 else feeAmount.coerceIn(0, 1_000_000)
        val safeMethod = when (paymentStatus) {
            PaymentStatus.FREE, PaymentStatus.PENDING -> PaymentMethod.NONE
            PaymentStatus.PAID -> if (paymentMethod == PaymentMethod.NONE) PaymentMethod.CASH else paymentMethod
        }
        val now = System.currentTimeMillis()
        val newId = generateNumericId()

        return runSafely(OperationType.CREATE, "clinics/$ownerUid/tokens/$newId") {
            firestore.runTransaction { tx ->
                val settingsSnap = tx.get(settingsDoc)
                val currentNext = (settingsSnap.get("nextTokenNumber") as? Number)?.toInt()?.coerceAtLeast(1) ?: 1
                val token = TokenItem(
                    id = newId,
                    tokenNumber = currentNext,
                    patientName = safeName,
                    category = category,
                    deskId = desk.id,
                    deskName = desk.name.take(80),
                    urduDeskName = desk.urduName.take(80),
                    status = TokenStatus.WAITING,
                    feeAmount = safeFee,
                    paymentStatus = paymentStatus,
                    paymentMethod = safeMethod,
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
        } ?: TokenItem(
            id = newId,
            tokenNumber = latestSettings.nextTokenNumber,
            patientName = safeName,
            category = category,
            deskId = desk.id,
            deskName = desk.name,
            urduDeskName = desk.urduName,
            status = TokenStatus.WAITING,
            feeAmount = safeFee,
            paymentStatus = paymentStatus,
            paymentMethod = safeMethod,
            issuedAtMillis = now
        )
    }

    override suspend fun updateTokenPayment(
        tokenId: Long,
        feeAmount: Int,
        paymentStatus: PaymentStatus,
        paymentMethod: PaymentMethod
    ) {
        requireUserId()
        val safeFee = if (paymentStatus == PaymentStatus.FREE) 0 else feeAmount.coerceIn(0, 1_000_000)
        val safeMethod = when (paymentStatus) {
            PaymentStatus.FREE, PaymentStatus.PENDING -> PaymentMethod.NONE
            PaymentStatus.PAID -> if (paymentMethod == PaymentMethod.NONE) PaymentMethod.CASH else paymentMethod
        }
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/tokens/$tokenId") {
            tokensCol.document(tokenId.toString()).update(
                mapOf(
                    "feeAmount" to safeFee.toLong(),
                    "paymentStatus" to paymentStatus.name,
                    "paymentMethod" to safeMethod.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun resetDailyCounter(clearExistingTokens: Boolean) {
        requireUserId()
        runSafely(OperationType.WRITE, "clinics/$ownerUid/meta/settings") {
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
            settingsDoc.update(
                mapOf(
                    "nextTokenNumber" to 1L,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun setActiveDesk(deskId: Long) {
        requireUserId()
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            settingsDoc.update(
                mapOf(
                    "activeDeskId" to deskId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun addDesk(
        name: String,
        urduName: String,
        category: ServiceCategory,
        defaultFee: Int?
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
            defaultFee = defaultFee?.coerceIn(0, 1_000_000)
        )
        runSafely(OperationType.CREATE, "clinics/$ownerUid/desks/$id") {
            desksCol.document(id.toString()).set(desk.toFirestoreMap()).await()
        }
    }

    override suspend fun updateDesk(desk: DeskRoom) {
        requireUserId()
        val trimmed = desk.name.trim().take(80)
        if (trimmed.isEmpty()) return
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/desks/${desk.id}") {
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
            desksCol.document(desk.id.toString()).update(payload).await()
        }
    }

    override suspend fun deleteDesk(deskId: Long) {
        requireUserId()
        runSafely(OperationType.DELETE, "clinics/$ownerUid/desks/$deskId") {
            val snap = desksCol.get().await()
            if (snap.size() <= 1) return@runSafely
            desksCol.document(deskId.toString()).delete().await()
            val config = currentSettings()
            if (config.activeDeskId == deskId) {
                val fallback = snap.documents
                    .mapNotNull { it.toDeskRoom() }
                    .firstOrNull { it.id != deskId }
                if (fallback != null) {
                    settingsDoc.update(
                        mapOf(
                            "activeDeskId" to fallback.id,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
        }
    }

    override suspend fun updateClinicName(name: String) {
        requireUserId()
        val trimmed = name.trim().take(80)
        if (trimmed.isEmpty()) return
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            settingsDoc.update(
                mapOf(
                    "clinicName" to trimmed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun updateDefaultFees(doctorFee: Int, labFee: Int, pharmacyFee: Int) {
        requireUserId()
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            settingsDoc.update(
                mapOf(
                    "defaultDoctorFee" to doctorFee.coerceIn(0, 1_000_000).toLong(),
                    "defaultLabFee" to labFee.coerceIn(0, 1_000_000).toLong(),
                    "defaultPharmacyFee" to pharmacyFee.coerceIn(0, 1_000_000).toLong(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun updateVoiceLanguage(language: VoiceLanguage) {
        requireUserId()
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            settingsDoc.update(
                mapOf(
                    "voiceLanguage" to language.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun updateVoiceSpeed(speed: Float) {
        requireUserId()
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            settingsDoc.update(
                mapOf(
                    "voiceSpeed" to speed.coerceIn(0.6f, 1.4f).toDouble(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun updateChimeEnabled(enabled: Boolean) {
        requireUserId()
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            settingsDoc.update(
                mapOf(
                    "chimeEnabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun updateSpeakOnMobileController(enabled: Boolean) {
        requireUserId()
        runSafely(OperationType.UPDATE, "clinics/$ownerUid/meta/settings") {
            settingsDoc.update(
                mapOf(
                    "speakOnMobileController" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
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

    private fun requireUserId() {
        require(ownerUid.isNotBlank() && ownerUid != "default") {
            "Signed-in Google account required for cloud queue sync."
        }
    }

    private suspend fun currentSettings(): ClinicSettings {
        return try {
            val snap = settingsDoc.get().await()
            if (snap.exists()) snap.toClinicSettings().also { latestSettings = it } else latestSettings
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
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

    private suspend fun <T> runSafely(
        op: OperationType,
        path: String,
        block: suspend () -> T
    ): T? {
        return try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, op, path)
            null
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
        put("updatedAt", FieldValue.serverTimestamp())
    }

    private fun TokenItem.toCreateFirestoreMap(): Map<String, Any> = buildMap {
        put("tokenId", id.coerceAtLeast(1L))
        put("tokenNumber", tokenNumber.coerceIn(1, 999999).toLong())
        put("patientName", patientName.trim().take(100))
        put("category", category.displayName)
        put("deskId", deskId.coerceAtLeast(1L))
        put("deskName", deskName.trim().ifBlank { "Room" }.take(80))
        put("urduDeskName", urduDeskName.trim().take(80))
        put("status", status.name)
        put("feeAmount", feeAmount.coerceIn(0, 1_000_000).toLong())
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
            defaultFee = (data["defaultFee"] as? Number)?.toInt()?.coerceAtLeast(0)
        )
    }

    private fun DocumentSnapshot.toTokenItem(): TokenItem? {
        val data = data ?: return null
        val tokenId = (data["tokenId"] as? Number)?.toLong() ?: id.toLongOrNull() ?: return null
        val tokenNumber = (data["tokenNumber"] as? Number)?.toInt() ?: return null
        return TokenItem(
            id = tokenId,
            tokenNumber = tokenNumber,
            patientName = data["patientName"] as? String ?: "",
            category = ServiceCategory.fromString(data["category"] as? String ?: "Doctor"),
            deskId = (data["deskId"] as? Number)?.toLong() ?: 1L,
            deskName = (data["deskName"] as? String)?.ifBlank { "Room" } ?: "Room",
            urduDeskName = data["urduDeskName"] as? String ?: "",
            status = (data["status"] as? String)?.let { raw ->
                TokenStatus.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            } ?: TokenStatus.WAITING,
            feeAmount = (data["feeAmount"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            paymentStatus = PaymentStatus.fromString(data["paymentStatus"] as? String ?: "PAID"),
            paymentMethod = PaymentMethod.fromString(data["paymentMethod"] as? String ?: "CASH"),
            issuedAtMillis = (data["issuedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            calledAtMillis = (data["calledAtMillis"] as? Number)?.toLong(),
            completedAtMillis = (data["completedAtMillis"] as? Number)?.toLong()
        )
    }
}
