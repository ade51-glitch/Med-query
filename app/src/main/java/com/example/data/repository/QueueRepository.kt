package com.example.data.repository

import com.example.data.model.CallAnnouncementEvent
import com.example.data.model.ClinicSettings
import com.example.data.model.DeskRoom
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenItem
import com.example.data.model.VoiceLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Reactive Queue Repository contract.
 * Implemented locally via Room + SharedFlow for instant zero-backend synchronization,
 * and structured so a Firebase/Supabase remote implementation can be swapped in seamlessly.
 */
interface QueueRepository {
    val tokensFlow: Flow<List<TokenItem>>
    val desksFlow: Flow<List<DeskRoom>>
    val settingsFlow: Flow<ClinicSettings>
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
    suspend fun issueNewToken(category: ServiceCategory, desk: DeskRoom, patientName: String = ""): TokenItem
    suspend fun resetDailyCounter(clearExistingTokens: Boolean)

    suspend fun setActiveDesk(deskId: Long)
    suspend fun addDesk(name: String, urduName: String = "", category: ServiceCategory)
    suspend fun updateDesk(desk: DeskRoom)
    suspend fun deleteDesk(deskId: Long)

    suspend fun updateClinicName(name: String)
    suspend fun updateVoiceLanguage(language: VoiceLanguage)
    suspend fun updateVoiceSpeed(speed: Float)
    suspend fun updateChimeEnabled(enabled: Boolean)
    suspend fun updateSpeakOnMobileController(enabled: Boolean)
    suspend fun triggerTestAnnouncement()
}
