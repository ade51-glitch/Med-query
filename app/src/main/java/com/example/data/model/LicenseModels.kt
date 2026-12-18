package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

enum class LicenseStatus(val label: String) {
    TRIAL("Trial"),
    ACTIVE("Active"),
    EXPIRED("Expired"),
    BLOCKED("Blocked");

    companion object {
        fun fromRaw(raw: String?): LicenseStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: EXPIRED
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val deviceId: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ClinicLicenseDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val clinicName: String = "",
    val licenseKey: String = "",
    val lastRedeemedCode: String = "",
    val status: String = LicenseStatus.TRIAL.name,
    val boundDeviceId: String = "",
    val maxDevices: Long = 1L,
    val expiresAt: Timestamp? = null,
    val notes: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
    val lastVerifiedAt: Timestamp? = null
) {
    val parsedStatus: LicenseStatus
        get() = LicenseStatus.fromRaw(status)

    val expiresAtMillis: Long
        get() = expiresAt?.toDate()?.time ?: 0L

    fun daysRemaining(nowMillis: Long = System.currentTimeMillis()): Int {
        val exp = expiresAtMillis
        if (exp <= nowMillis) return 0
        val diff = exp - nowMillis
        return ((diff + 86_399_999L) / 86_400_000L).toInt()
    }

    fun isExpired(nowMillis: Long = System.currentTimeMillis()): Boolean {
        return expiresAtMillis in 1..nowMillis
    }
}

@Keep
@IgnoreExtraProperties
data class LicenseCodeDoc(
    @DocumentId val id: String = "",
    val clinicLabel: String = "",
    val durationDays: Long = 30L,
    val used: Boolean = false,
    val usedByUid: String = "",
    val usedAt: Timestamp? = null,
    val createdByUid: String = "",
    val createdAt: Timestamp? = null
)

sealed interface LicenseAccessState {
    data object Loading : LicenseAccessState

    data class NeedsTrial(val currentDeviceId: String) : LicenseAccessState

    data class Allowed(
        val license: ClinicLicenseDoc,
        val currentDeviceId: String,
        val daysRemaining: Int,
        val usingOfflineGrace: Boolean = false
    ) : LicenseAccessState

    data class Expired(
        val license: ClinicLicenseDoc,
        val currentDeviceId: String
    ) : LicenseAccessState

    data class Blocked(
        val license: ClinicLicenseDoc,
        val currentDeviceId: String
    ) : LicenseAccessState

    data class DeviceMismatch(
        val license: ClinicLicenseDoc,
        val currentDeviceId: String
    ) : LicenseAccessState

    data class Error(
        val message: String,
        val currentDeviceId: String
    ) : LicenseAccessState
}

@Keep
@IgnoreExtraProperties
data class AppUpdateConfigDoc(
    @DocumentId val id: String = "",
    val latestVersionCode: Long = 1L,
    val latestVersionName: String = "1.0",
    val apkUrl: String = "",
    val releaseNotes: String = "",
    val forceUpdate: Boolean = false,
    val updatedByUid: String = "",
    val updatedAt: Timestamp? = null,
    val githubRepo: String = ""
) {
    fun hasValidUpdateFor(installedVersionCode: Int): Boolean {
        return latestVersionCode > installedVersionCode && apkUrl.trim().startsWith("https://")
    }
}

const val ADMIN_BOOTSTRAP_EMAIL = "adebutt51@gmail.com"
const val TRIAL_DURATION_DAYS = 14
const val OFFLINE_GRACE_MILLIS = 3L * 24L * 60L * 60L * 1000L // 3 days
