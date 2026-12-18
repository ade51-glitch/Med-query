package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AppUpdateConfigDoc
import com.example.data.model.ClinicLicenseDoc
import com.example.data.model.LicenseCodeDoc
import com.example.data.model.LicenseStatus
import com.example.data.model.TRIAL_DURATION_DAYS
import com.example.data.remote.GitHubUpdateChecker
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.Date

class LicenseRepository(
    context: Context,
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(
        context.getString(R.string.firestore_database_id)
    )
) {
    private val usersCol = firestore.collection("users")
    private val licensesCol = firestore.collection("licenses")
    private val codesCol = firestore.collection("license_codes")
    private val appConfigCol = firestore.collection("app_config")
    private val random = SecureRandom()

    suspend fun ensureUserProfile(
        uid: String,
        email: String,
        displayName: String,
        deviceId: String
    ): Result<Unit> = runFirestoreWrite(OperationType.WRITE, "users/$uid") {
        val docRef = usersCol.document(uid)
        val snap = docRef.get().await()
        val safeName = displayName.trim().ifBlank { "Clinic User" }.take(100)
        val safeEmail = email.trim().take(120)
        val safeDevice = deviceId.trim().take(128)
        if (!snap.exists()) {
            val payload = mapOf(
                "userId" to uid,
                "email" to safeEmail,
                "displayName" to safeName,
                "deviceId" to safeDevice,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
        } else {
            val updates = mapOf(
                "email" to safeEmail,
                "displayName" to safeName,
                "deviceId" to safeDevice,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
        }
    }

    fun observeMyLicense(uid: String): Flow<ClinicLicenseDoc?> = callbackFlow {
        val reg = licensesCol.document(uid).addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
            if (err != null) {
                handleFirestoreError(err, OperationType.GET, "licenses/$uid")
                close(err)
                return@addSnapshotListener
            }
            if (snap == null || !snap.exists()) {
                trySend(null)
            } else {
                trySend(snap.toLicenseDoc())
            }
        }
        awaitClose { reg.remove() }
    }

    suspend fun fetchMyLicenseOnce(uid: String): Result<ClinicLicenseDoc?> =
        runFirestoreWrite(OperationType.GET, "licenses/$uid") {
            val snap = licensesCol.document(uid).get().await()
            if (snap.exists()) snap.toLicenseDoc() else null
        }

    suspend fun startFreeTrial(
        uid: String,
        email: String,
        clinicName: String,
        deviceId: String
    ): Result<Unit> = runFirestoreWrite(OperationType.CREATE, "licenses/$uid") {
        val nowMillis = System.currentTimeMillis()
        val expiresMillis = nowMillis + (TRIAL_DURATION_DAYS * 86_400_000L)
        val trialKey = "TRIAL-${generateRandomCode(6)}"
        val payload = mapOf(
            "userId" to uid,
            "email" to email.trim().take(120),
            "clinicName" to clinicName.trim().ifBlank { "My Clinic" }.take(80),
            "licenseKey" to trialKey,
            "lastRedeemedCode" to "",
            "status" to LicenseStatus.TRIAL.name,
            "boundDeviceId" to deviceId.trim().take(128),
            "maxDevices" to 1L,
            "expiresAt" to Timestamp(Date(expiresMillis)),
            "notes" to "",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
            "lastVerifiedAt" to FieldValue.serverTimestamp()
        )
        licensesCol.document(uid).set(payload).await()
    }

    suspend fun bindCurrentDevice(uid: String, deviceId: String): Result<Unit> =
        runFirestoreWrite(OperationType.UPDATE, "licenses/$uid") {
            licensesCol.document(uid).update(
                mapOf(
                    "boundDeviceId" to deviceId.trim().take(128),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "lastVerifiedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun updateHeartbeat(
        uid: String,
        email: String,
        clinicName: String
    ): Result<Unit> = runFirestoreWrite(OperationType.UPDATE, "licenses/$uid") {
        val updates = mutableMapOf<String, Any>(
            "updatedAt" to FieldValue.serverTimestamp(),
            "lastVerifiedAt" to FieldValue.serverTimestamp()
        )
        if (email.isNotBlank()) updates["email"] = email.trim().take(120)
        if (clinicName.isNotBlank()) updates["clinicName"] = clinicName.trim().take(80)
        licensesCol.document(uid).update(updates).await()
    }

    suspend fun redeemLicenseCode(
        uid: String,
        rawCode: String,
        deviceId: String
    ): Result<Int> = runFirestoreWrite(OperationType.WRITE, "license_codes/${rawCode.trim().uppercase()}") {
        val normalizedCode = rawCode.trim().uppercase()
        require(normalizedCode.matches(Regex("^[A-Z0-9-]{6,32}$"))) {
            "Enter a valid license key (e.g., CQ-ABCD-1234)."
        }

        val codeRef = codesCol.document(normalizedCode)
        val licRef = licensesCol.document(uid)

        firestore.runTransaction { tx ->
            val codeSnap = tx.get(codeRef)
            if (!codeSnap.exists()) {
                throw IllegalStateException("License key not found. Check spelling and try again.")
            }
            val alreadyUsed = codeSnap.getBoolean("used") ?: false
            if (alreadyUsed) {
                throw IllegalStateException("This license key has already been used.")
            }
            val durationDays = (codeSnap.getLong("durationDays") ?: 0L).toInt()
            if (durationDays <= 0) {
                throw IllegalStateException("Invalid license key duration.")
            }

            val licSnap = tx.get(licRef)
            if (!licSnap.exists()) {
                throw IllegalStateException("Please start your free trial first, then redeem the key.")
            }
            val currentStatus = licSnap.getString("status") ?: ""
            if (currentStatus.equals(LicenseStatus.BLOCKED.name, ignoreCase = true)) {
                throw IllegalStateException("This clinic account is blocked. Contact admin.")
            }

            val nowMillis = System.currentTimeMillis()
            val currentExpMillis = licSnap.getTimestamp("expiresAt")?.toDate()?.time ?: nowMillis
            val baseMillis = if (currentExpMillis > nowMillis) currentExpMillis else nowMillis
            val newExpMillis = baseMillis + (durationDays * 86_400_000L)
            val existingDevice = licSnap.getString("boundDeviceId").orEmpty()

            val licUpdates = mutableMapOf<String, Any>(
                "status" to LicenseStatus.ACTIVE.name,
                "licenseKey" to normalizedCode,
                "lastRedeemedCode" to normalizedCode,
                "expiresAt" to Timestamp(Date(newExpMillis)),
                "updatedAt" to FieldValue.serverTimestamp(),
                "lastVerifiedAt" to FieldValue.serverTimestamp()
            )
            if (existingDevice.isBlank() && deviceId.isNotBlank()) {
                licUpdates["boundDeviceId"] = deviceId.trim().take(128)
            }

            tx.update(
                codeRef,
                mapOf(
                    "used" to true,
                    "usedByUid" to uid,
                    "usedAt" to FieldValue.serverTimestamp()
                )
            )
            tx.update(licRef, licUpdates)
            durationDays
        }.await()
    }

    // ─── Admin Operations ────────────────────────────────────────────────────────

    fun adminObserveAllLicenses(): Flow<List<ClinicLicenseDoc>> = callbackFlow {
        val reg = licensesCol
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "licenses")
                    close(err)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { it.toLicenseDoc() }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun adminObserveRecentCodes(): Flow<List<LicenseCodeDoc>> = callbackFlow {
        val reg = codesCol
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(40)
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "license_codes")
                    close(err)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    runCatching {
                        doc.toObject(
                            LicenseCodeDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }.getOrNull()
                }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    suspend fun adminExtendLicense(
        license: ClinicLicenseDoc,
        addDays: Long,
        newStatus: String? = LicenseStatus.ACTIVE.name
    ): Result<Unit> = runFirestoreWrite(OperationType.UPDATE, "licenses/${license.id}") {
        val nowMillis = System.currentTimeMillis()
        val baseMillis = if (license.expiresAtMillis > nowMillis) license.expiresAtMillis else nowMillis
        val newExpMillis = baseMillis + (addDays * 86_400_000L)
        val updates = mutableMapOf<String, Any>(
            "expiresAt" to Timestamp(Date(newExpMillis)),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (newStatus != null) {
            updates["status"] = newStatus
        }
        licensesCol.document(license.id).update(updates).await()
    }

    suspend fun adminSetStatus(licenseId: String, status: LicenseStatus): Result<Unit> =
        runFirestoreWrite(OperationType.UPDATE, "licenses/$licenseId") {
            licensesCol.document(licenseId).update(
                mapOf(
                    "status" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun adminResetDeviceLock(licenseId: String): Result<Unit> =
        runFirestoreWrite(OperationType.UPDATE, "licenses/$licenseId") {
            licensesCol.document(licenseId).update(
                mapOf(
                    "boundDeviceId" to "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun adminUpdateNotesAndDevices(
        licenseId: String,
        notes: String,
        maxDevices: Int
    ): Result<Unit> = runFirestoreWrite(OperationType.UPDATE, "licenses/$licenseId") {
        licensesCol.document(licenseId).update(
            mapOf(
                "notes" to notes.trim().take(250),
                "maxDevices" to maxDevices.coerceIn(1, 20).toLong(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun adminCreateLicenseCode(
        adminUid: String,
        clinicLabel: String,
        durationDays: Int
    ): Result<String> = runFirestoreWrite(OperationType.CREATE, "license_codes") {
        val code = "CQ-${generateRandomCode(4)}-${generateRandomCode(4)}"
        val safeDays = durationDays.coerceIn(1, 3650).toLong()
        val payload = mapOf(
            "clinicLabel" to clinicLabel.trim().take(80),
            "durationDays" to safeDays,
            "used" to false,
            "usedByUid" to "",
            "createdByUid" to adminUid,
            "createdAt" to FieldValue.serverTimestamp()
        )
        codesCol.document(code).set(payload).await()
        code
    }

    // ─── In-App Update Config ────────────────────────────────────────────────────

    fun observeAppUpdateConfig(): Flow<AppUpdateConfigDoc?> = callbackFlow {
        val reg = appConfigCol.document("latest").addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
            if (err != null) {
                handleFirestoreError(err, OperationType.GET, "app_config/latest")
                trySend(null)
                return@addSnapshotListener
            }
            if (snap == null || !snap.exists()) {
                trySend(null)
            } else {
                val doc = runCatching {
                    snap.toObject(
                        AppUpdateConfigDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }.getOrNull()
                trySend(doc)
            }
        }
        awaitClose { reg.remove() }
    }

    suspend fun adminPublishAppUpdate(
        adminUid: String,
        latestVersionCode: Int,
        latestVersionName: String,
        apkUrl: String,
        releaseNotes: String,
        forceUpdate: Boolean,
        githubRepo: String = ""
    ): Result<Unit> = runFirestoreWrite(OperationType.WRITE, "app_config/latest") {
        val trimmedUrl = apkUrl.trim()
        val trimmedRepo = githubRepo.trim().removePrefix("https://github.com/").trim('/')
        require(trimmedUrl.isEmpty() || trimmedUrl.startsWith("https://")) {
            "Download link must start with https://"
        }
        require(trimmedRepo.isEmpty() || GitHubUpdateChecker.isValidRepo(trimmedRepo)) {
            "GitHub repo must be in owner/repo format (e.g., myuser/clinic-queue)"
        }
        require(trimmedUrl.isNotEmpty() || trimmedRepo.isNotEmpty()) {
            "Enter either an HTTPS APK link or a GitHub repo (owner/repo)."
        }
        val payload = mapOf(
            "latestVersionCode" to latestVersionCode.coerceIn(1, 100000).toLong(),
            "latestVersionName" to latestVersionName.trim().ifBlank { "1.1" }.take(32),
            "apkUrl" to trimmedUrl.take(500),
            "releaseNotes" to releaseNotes.trim().take(400),
            "forceUpdate" to forceUpdate,
            "githubRepo" to trimmedRepo.take(120),
            "updatedByUid" to adminUid,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        appConfigCol.document("latest").set(payload).await()
    }

    private fun DocumentSnapshot.toLicenseDoc(): ClinicLicenseDoc? =
        runCatching {
            toObject(
                ClinicLicenseDoc::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
        }.getOrNull()

    private fun generateRandomCode(length: Int): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return buildString(length) {
            repeat(length) {
                append(chars[random.nextInt(chars.length)])
            }
        }
    }

    private suspend fun <T> runFirestoreWrite(
        op: OperationType,
        path: String,
        block: suspend () -> T
    ): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val friendly = handleFirestoreError(e, op, path)
        Result.failure(Exception(friendly, e))
    }
}
