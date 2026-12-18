package com.example.data.local

import android.content.Context
import com.example.data.model.ClinicLicenseDoc
import com.example.data.model.OFFLINE_GRACE_MILLIS
import com.google.firebase.Timestamp
import java.util.Date

class LicenseCache(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveVerifiedLicense(uid: String, license: ClinicLicenseDoc, nowMillis: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(key(uid, "userId"), license.userId)
            .putString(key(uid, "email"), license.email)
            .putString(key(uid, "clinicName"), license.clinicName)
            .putString(key(uid, "licenseKey"), license.licenseKey)
            .putString(key(uid, "status"), license.status)
            .putString(key(uid, "boundDeviceId"), license.boundDeviceId)
            .putLong(key(uid, "maxDevices"), license.maxDevices)
            .putLong(key(uid, "expiresAtMillis"), license.expiresAtMillis)
            .putLong(key(uid, "lastVerifiedLocalMillis"), nowMillis)
            .apply()
    }

    fun loadIfWithinGrace(uid: String, nowMillis: Long = System.currentTimeMillis()): ClinicLicenseDoc? {
        val savedUserId = prefs.getString(key(uid, "userId"), null) ?: return null
        val lastVerified = prefs.getLong(key(uid, "lastVerifiedLocalMillis"), 0L)
        if (lastVerified <= 0L) return null
        // Guard against clock rollback (> 5 minutes behind last verified time)
        if (nowMillis + CLOCK_SKEW_TOLERANCE_MILLIS < lastVerified) return null
        // Guard against exceeding offline grace window
        if (nowMillis - lastVerified > OFFLINE_GRACE_MILLIS) return null

        val expiresAtMillis = prefs.getLong(key(uid, "expiresAtMillis"), 0L)
        return ClinicLicenseDoc(
            id = uid,
            userId = savedUserId,
            email = prefs.getString(key(uid, "email"), "").orEmpty(),
            clinicName = prefs.getString(key(uid, "clinicName"), "Clinic").orEmpty(),
            licenseKey = prefs.getString(key(uid, "licenseKey"), "").orEmpty(),
            status = prefs.getString(key(uid, "status"), "EXPIRED").orEmpty(),
            boundDeviceId = prefs.getString(key(uid, "boundDeviceId"), "").orEmpty(),
            maxDevices = prefs.getLong(key(uid, "maxDevices"), 1L),
            expiresAt = if (expiresAtMillis > 0L) Timestamp(Date(expiresAtMillis)) else null
        )
    }

    fun clear(uid: String) {
        prefs.edit()
            .remove(key(uid, "userId"))
            .remove(key(uid, "email"))
            .remove(key(uid, "clinicName"))
            .remove(key(uid, "licenseKey"))
            .remove(key(uid, "status"))
            .remove(key(uid, "boundDeviceId"))
            .remove(key(uid, "maxDevices"))
            .remove(key(uid, "expiresAtMillis"))
            .remove(key(uid, "lastVerifiedLocalMillis"))
            .apply()
    }

    private fun key(uid: String, suffix: String) = "lic_${uid}_$suffix"

    companion object {
        private const val PREFS_NAME = "clinic_queue_license_cache"
        private const val CLOCK_SKEW_TOLERANCE_MILLIS = 5L * 60L * 1000L
    }
}
