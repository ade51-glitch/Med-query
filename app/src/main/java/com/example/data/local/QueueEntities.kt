package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.ClinicSettings
import com.example.data.model.DeskRoom
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenItem
import com.example.data.model.TokenStatus
import com.example.data.model.VoiceLanguage

@Entity(tableName = "tokens")
data class TokenEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tokenNumber: Int,
    val patientName: String = "",
    val category: String,
    val deskId: Long,
    val deskName: String,
    val urduDeskName: String = "",
    val status: String,
    val issuedAtMillis: Long,
    val calledAtMillis: Long? = null,
    val completedAtMillis: Long? = null
) {
    fun toModel(): TokenItem = TokenItem(
        id = id,
        tokenNumber = tokenNumber,
        patientName = patientName,
        category = ServiceCategory.fromString(category),
        deskId = deskId,
        deskName = deskName,
        urduDeskName = urduDeskName,
        status = TokenStatus.entries.firstOrNull { it.name == status } ?: TokenStatus.WAITING,
        issuedAtMillis = issuedAtMillis,
        calledAtMillis = calledAtMillis,
        completedAtMillis = completedAtMillis
    )
}

@Entity(tableName = "desks")
data class DeskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val urduName: String = "",
    val category: String
) {
    fun toModel(): DeskRoom = DeskRoom(
        id = id,
        name = name,
        urduName = urduName,
        category = ServiceCategory.fromString(category)
    )
}

@Entity(tableName = "clinic_config")
data class ClinicConfigEntity(
    @PrimaryKey val id: Int = 1,
    val clinicName: String = "My Clinic",
    val activeDeskId: Long = 1L,
    val nextTokenNumber: Int = 1,
    val voiceLanguage: String = VoiceLanguage.URDU.name,
    val voiceSpeed: Float = 0.95f,
    val chimeEnabled: Boolean = true,
    val speakOnMobileController: Boolean = false
) {
    fun toModel(): ClinicSettings = ClinicSettings(
        clinicName = clinicName,
        activeDeskId = activeDeskId,
        nextTokenNumber = nextTokenNumber,
        voiceLanguage = VoiceLanguage.entries.firstOrNull { it.name == voiceLanguage } ?: VoiceLanguage.URDU,
        voiceSpeed = voiceSpeed,
        chimeEnabled = chimeEnabled,
        speakOnMobileController = speakOnMobileController
    )
}
