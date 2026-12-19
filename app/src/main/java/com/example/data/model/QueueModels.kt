package com.example.data.model

enum class TokenStatus {
    WAITING,
    SERVING,
    DONE,
    NO_SHOW
}

enum class ServiceCategory(val displayName: String) {
    DOCTOR("Doctor"),
    LAB("Lab"),
    PHARMACY("Pharmacy");

    companion object {
        fun fromString(value: String): ServiceCategory =
            entries.firstOrNull { it.displayName.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) }
                ?: DOCTOR
    }
}

enum class VoiceLanguage(val label: String, val shortLabel: String) {
    URDU("Urdu", "اردو"),
    ENGLISH("English", "EN"),
    BILINGUAL("Bilingual (Urdu + English)", "اردو + EN")
}

enum class DisplayMode(val label: String) {
    MOBILE_CONTROLLER("Mobile"),
    TV_DISPLAY("TV Display"),
    SPLIT_SCREEN("Split Demo")
}

enum class ControllerTab(val label: String) {
    TOKENS("Tokens"),
    CALL("Call"),
    QUEUE("Queue"),
    ACCOUNTS("Accounts"),
    MORE("More")
}

enum class PaymentStatus(val label: String) {
    PAID("Paid"),
    PARTIAL("Partial"),
    PENDING("Pending"),
    FREE("Free"),
    REFUNDED("Refunded");

    companion object {
        fun fromString(value: String): PaymentStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) || it.label.equals(value, ignoreCase = true) }
                ?: PAID
    }
}

enum class PaymentMethod(val label: String) {
    CASH("Cash"),
    EASYPAISA("Easypaisa"),
    JAZZCASH("JazzCash"),
    CARD("Card"),
    NONE("None");

    companion object {
        fun fromString(value: String): PaymentMethod =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) || it.label.equals(value, ignoreCase = true) }
                ?: CASH
    }
}

data class TokenItem(
    val id: Long = 0,
    val tokenNumber: Int,
    val patientName: String = "",
    val patientAge: String = "",
    val patientGender: String = "",
    val patientPhone: String = "",
    val category: ServiceCategory,
    val deskId: Long,
    val deskName: String,
    val urduDeskName: String = "",
    val status: TokenStatus,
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
    val issuedAtMillis: Long,
    val calledAtMillis: Long? = null,
    val completedAtMillis: Long? = null
) {
    val patientAgeGenderSummary: String
        get() = listOf(
            patientAge.trim().let { age ->
                if (age.isNotEmpty() && age.all { it.isDigit() }) "$age yrs" else age
            },
            patientGender.trim()
        ).filter { it.isNotEmpty() }.joinToString(" / ")

    val effectiveOriginalFee: Int
        get() = if (originalFee > 0 || discountAmount > 0) originalFee else feeAmount

    val effectivePaidAmount: Int
        get() = when (paymentStatus) {
            PaymentStatus.PAID -> if (paidAmount > 0) paidAmount.coerceAtMost(feeAmount) else feeAmount
            PaymentStatus.PARTIAL -> paidAmount.coerceIn(0, feeAmount)
            PaymentStatus.REFUNDED -> when {
                paidAmount > 0 -> paidAmount.coerceAtMost(feeAmount)
                refundAmount > 0 -> refundAmount.coerceAtMost(feeAmount)
                else -> feeAmount
            }
            PaymentStatus.PENDING, PaymentStatus.FREE -> 0
        }

    val effectiveRefundAmount: Int
        get() = when (paymentStatus) {
            PaymentStatus.REFUNDED -> if (refundAmount > 0) refundAmount.coerceAtMost(effectivePaidAmount) else effectivePaidAmount
            PaymentStatus.PAID, PaymentStatus.PARTIAL -> refundAmount.coerceIn(0, effectivePaidAmount)
            PaymentStatus.PENDING, PaymentStatus.FREE -> 0
        }

    val dueAmount: Int
        get() = when (paymentStatus) {
            PaymentStatus.PENDING -> feeAmount.coerceAtLeast(0)
            PaymentStatus.PARTIAL -> (feeAmount - effectivePaidAmount).coerceAtLeast(0)
            PaymentStatus.PAID, PaymentStatus.FREE, PaymentStatus.REFUNDED -> 0
        }

    val netCollectedAmount: Int
        get() = (effectivePaidAmount - effectiveRefundAmount).coerceAtLeast(0)
}

data class DeskRoom(
    val id: Long = 0,
    val name: String,
    val urduName: String = "",
    val category: ServiceCategory,
    val defaultFee: Int? = null,
    val commissionPercent: Int? = null
)

data class ClinicSettings(
    val clinicName: String = "My Clinic",
    val activeDeskId: Long = 1L,
    val nextTokenNumber: Int = 1,
    val defaultDoctorFee: Int = 500,
    val defaultLabFee: Int = 300,
    val defaultPharmacyFee: Int = 0,
    val voiceLanguage: VoiceLanguage = VoiceLanguage.URDU,
    val voiceSpeed: Float = 0.95f,
    val chimeEnabled: Boolean = true,
    val speakOnMobileController: Boolean = false
) {
    fun defaultFeeFor(category: ServiceCategory, desk: DeskRoom? = null): Int {
        desk?.defaultFee?.let { if (it >= 0) return it }
        return when (category) {
            ServiceCategory.DOCTOR -> defaultDoctorFee
            ServiceCategory.LAB -> defaultLabFee
            ServiceCategory.PHARMACY -> defaultPharmacyFee
        }
    }
}

data class CallAnnouncementEvent(
    val eventId: Long = System.nanoTime(),
    val tokenNumber: Int,
    val roomName: String,
    val urduRoomName: String = roomName,
    val category: ServiceCategory,
    val isRepeatCall: Boolean = false,
    val voiceLanguage: VoiceLanguage,
    val voiceSpeed: Float,
    val chimeEnabled: Boolean,
    val remoteAudioUrl: String? = null
)
