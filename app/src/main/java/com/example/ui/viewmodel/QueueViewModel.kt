package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.AnnouncementEngine
import com.example.data.local.AppDatabase
import com.example.data.model.CallAnnouncementEvent
import com.example.data.model.ClinicSettings
import com.example.data.model.ControllerTab
import com.example.data.model.DeskRoom
import com.example.data.model.DisplayMode
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenItem
import com.example.data.model.TokenStatus
import com.example.data.model.VoiceLanguage
import com.example.data.repository.FirestoreQueueRepository
import com.example.data.repository.QueueRepository
import com.example.data.repository.RoomQueueRepository
import com.example.network.ClinicLanServer
import com.example.network.LanServerStatus
import com.example.network.LanSyncClient
import com.example.network.RemoteTvSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ClinicQueueUiState(
    val isLoading: Boolean = true,
    val displayMode: DisplayMode = DisplayMode.MOBILE_CONTROLLER,
    val currentTab: ControllerTab = ControllerTab.CALL,
    val filterByActiveDesk: Boolean = false,
    val settings: ClinicSettings = ClinicSettings(),
    val desks: List<DeskRoom> = emptyList(),
    val activeDesk: DeskRoom = DeskRoom(
        id = 1L,
        name = "Doctor Room 1",
        urduName = "ڈاکٹر روم 1",
        category = ServiceCategory.DOCTOR
    ),
    val currentServing: TokenItem? = null,
    val waitingTokens: List<TokenItem> = emptyList(),
    val allWaitingTokens: List<TokenItem> = emptyList(),
    val doneTokens: List<TokenItem> = emptyList(),
    val noShowTokens: List<TokenItem> = emptyList(),
    val lastCalledTokens: List<TokenItem> = emptyList(),
    val latestIssuedToken: TokenItem? = null,
    val nowMillis: Long = System.currentTimeMillis(),
    val pulseTokenKey: Long = 0L,
    val lastAnnouncementEvent: CallAnnouncementEvent? = null,
    val announcementCaption: String? = null,
    val isUrduVoiceAvailable: Boolean = false,
    val lanServerStatus: LanServerStatus = LanServerStatus(),
    val remoteTvSnapshot: RemoteTvSnapshot? = null,
    val isTvFullscreen: Boolean = false,
    val snackbarMessage: String? = null,
    val isCloudSynced: Boolean = false
) {
    val allTokens: List<TokenItem>
        get() = buildList {
            currentServing?.let { add(it) }
            addAll(allWaitingTokens)
            addAll(doneTokens)
            addAll(noShowTokens)
        }
    val totalCollectedPkr: Int
        get() = allTokens.filter { it.paymentStatus == PaymentStatus.PAID }.sumOf { it.feeAmount }
    val totalPendingPkr: Int
        get() = allTokens.filter { it.paymentStatus == PaymentStatus.PENDING }.sumOf { it.feeAmount }
    val paidCount: Int
        get() = allTokens.count { it.paymentStatus == PaymentStatus.PAID }
    val pendingCount: Int
        get() = allTokens.count { it.paymentStatus == PaymentStatus.PENDING }
    val freeCount: Int
        get() = allTokens.count { it.paymentStatus == PaymentStatus.FREE }
    val cashTotalPkr: Int
        get() = allTokens.filter { it.paymentStatus == PaymentStatus.PAID && it.paymentMethod == PaymentMethod.CASH }.sumOf { it.feeAmount }
    val easypaisaTotalPkr: Int
        get() = allTokens.filter { it.paymentStatus == PaymentStatus.PAID && it.paymentMethod == PaymentMethod.EASYPAISA }.sumOf { it.feeAmount }
    val jazzcashTotalPkr: Int
        get() = allTokens.filter { it.paymentStatus == PaymentStatus.PAID && it.paymentMethod == PaymentMethod.JAZZCASH }.sumOf { it.feeAmount }
    val cardTotalPkr: Int
        get() = allTokens.filter { it.paymentStatus == PaymentStatus.PAID && it.paymentMethod == PaymentMethod.CARD }.sumOf { it.feeAmount }
    val nextWaitingToken: TokenItem? get() = waitingTokens.firstOrNull()
    val effectiveTvClinicName: String
        get() = remoteTvSnapshot?.clinicName ?: settings.clinicName
    val effectiveTvServing: TokenItem?
        get() = if (remoteTvSnapshot != null) remoteTvSnapshot.currentServing else currentServing
    val effectiveTvLastCalled: List<TokenItem>
        get() = if (remoteTvSnapshot != null) remoteTvSnapshot.lastCalled else lastCalledTokens
    val effectiveTvWaitingCount: Int
        get() = remoteTvSnapshot?.waitingCount ?: allWaitingTokens.size
}

class QueueViewModel(
    application: Application,
    private val repository: QueueRepository,
    private val announcementEngine: AnnouncementEngine,
    private val lanServer: ClinicLanServer,
    private val lanClient: LanSyncClient,
    private val initialClinicName: String = "My Clinic"
) : AndroidViewModel(application) {

    private val displayMode = MutableStateFlow(DisplayMode.MOBILE_CONTROLLER)
    private val currentTab = MutableStateFlow(ControllerTab.CALL)
    private val filterByActiveDesk = MutableStateFlow(false)
    private val isTvFullscreen = MutableStateFlow(false)
    private val latestIssuedTokenId = MutableStateFlow<Long?>(null)
    private val pulseTokenKey = MutableStateFlow(0L)
    private val lastAnnouncementEvent = MutableStateFlow<CallAnnouncementEvent?>(null)
    private val readyLanAnnouncementEvent = MutableStateFlow<CallAnnouncementEvent?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val isSeeded = MutableStateFlow(false)

    private val tickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1000L)
        }
    }

    private data class CoreData(
        val tokens: List<TokenItem>,
        val desks: List<DeskRoom>,
        val settings: ClinicSettings,
        val seeded: Boolean
    )

    private data class UiControlState(
        val mode: DisplayMode,
        val tab: ControllerTab,
        val deskFilter: Boolean,
        val tvFullscreen: Boolean,
        val issuedId: Long?,
        val pulseKey: Long,
        val lastEvent: CallAnnouncementEvent?,
        val caption: String?,
        val urduReady: Boolean,
        val serverStatus: LanServerStatus,
        val remoteSnapshot: RemoteTvSnapshot?,
        val message: String?
    )

    private val coreDataFlow = combine(
        repository.tokensFlow,
        repository.desksFlow,
        repository.settingsFlow,
        isSeeded
    ) { tokens, desks, settings, seeded ->
        CoreData(tokens, desks, settings, seeded)
    }

    private val networkAndVoiceFlow = combine(
        announcementEngine.lastAnnouncementCaption,
        announcementEngine.isUrduVoiceAvailable,
        lanServer.status,
        lanClient.snapshot,
        snackbarMessage
    ) { caption, urduReady, serverStatus, remoteSnap, message ->
        listOf(caption, urduReady, serverStatus, remoteSnap, message)
    }

    private val modeAndFlagsFlow = combine(
        displayMode,
        currentTab,
        filterByActiveDesk,
        isTvFullscreen,
        latestIssuedTokenId
    ) { mode, tab, deskFilter, tvFull, issuedId ->
        listOf(mode, tab, deskFilter, tvFull, issuedId)
    }

    private val controlStateFlow = combine(
        modeAndFlagsFlow,
        pulseTokenKey,
        lastAnnouncementEvent,
        networkAndVoiceFlow
    ) { flags, pulse, event, netVoice ->
        UiControlState(
            mode = flags[0] as DisplayMode,
            tab = flags[1] as ControllerTab,
            deskFilter = flags[2] as Boolean,
            tvFullscreen = flags[3] as Boolean,
            issuedId = flags[4] as Long?,
            pulseKey = pulse,
            lastEvent = event,
            caption = netVoice[0] as String?,
            urduReady = netVoice[1] as Boolean,
            serverStatus = netVoice[2] as LanServerStatus,
            remoteSnapshot = netVoice[3] as RemoteTvSnapshot?,
            message = netVoice[4] as String?
        )
    }

    val uiState: StateFlow<ClinicQueueUiState> = combine(
        coreDataFlow,
        controlStateFlow,
        tickerFlow
    ) { core, ctrl, now ->
        val activeDesk = core.desks.firstOrNull { it.id == core.settings.activeDeskId }
            ?: core.desks.firstOrNull()
            ?: DeskRoom(
                id = 1L,
                name = "Doctor Room 1",
                urduName = "ڈاکٹر روم 1",
                category = ServiceCategory.DOCTOR
            )

        val currentServing = core.tokens.firstOrNull { it.status == TokenStatus.SERVING }
        val allWaiting = core.tokens
            .filter { it.status == TokenStatus.WAITING }
            .sortedWith(compareBy<TokenItem> { it.tokenNumber }.thenBy { it.id })
        val displayedWaiting = if (ctrl.deskFilter) {
            allWaiting.filter { it.deskId == activeDesk.id }
        } else {
            allWaiting
        }
        val done = core.tokens
            .filter { it.status == TokenStatus.DONE }
            .sortedByDescending { it.calledAtMillis ?: it.completedAtMillis ?: it.issuedAtMillis }
        val noShow = core.tokens
            .filter { it.status == TokenStatus.NO_SHOW }
            .sortedByDescending { it.completedAtMillis ?: it.issuedAtMillis }

        val latestSlip = ctrl.issuedId?.let { id -> core.tokens.firstOrNull { it.id == id } }
            ?: allWaiting.lastOrNull()

        ClinicQueueUiState(
            isLoading = !core.seeded,
            displayMode = ctrl.mode,
            currentTab = ctrl.tab,
            filterByActiveDesk = ctrl.deskFilter,
            settings = core.settings,
            desks = core.desks,
            activeDesk = activeDesk,
            currentServing = currentServing,
            waitingTokens = displayedWaiting,
            allWaitingTokens = allWaiting,
            doneTokens = done,
            noShowTokens = noShow,
            lastCalledTokens = done.take(5),
            latestIssuedToken = latestSlip,
            nowMillis = now,
            pulseTokenKey = ctrl.pulseKey,
            lastAnnouncementEvent = ctrl.lastEvent,
            announcementCaption = ctrl.caption,
            isUrduVoiceAvailable = ctrl.urduReady,
            lanServerStatus = ctrl.serverStatus,
            remoteTvSnapshot = ctrl.remoteSnapshot,
            isTvFullscreen = ctrl.tvFullscreen,
            snackbarMessage = ctrl.message,
            isCloudSynced = repository is FirestoreQueueRepository
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ClinicQueueUiState()
    )

    init {
        lanServer.start(8765)

        viewModelScope.launch {
            repository.ensureSeeded(initialClinicName)
            isSeeded.value = true
        }

        // Push every state change to connected Wi-Fi TVs / browser displays
        viewModelScope.launch {
            coreDataFlow.collect { core ->
                if (!core.seeded) return@collect
                val activeDesk = core.desks.firstOrNull { it.id == core.settings.activeDeskId }
                    ?: core.desks.firstOrNull()
                    ?: DeskRoom(id = 1L, name = "Doctor Room 1", urduName = "ڈاکٹر روم 1", category = ServiceCategory.DOCTOR)
                val serving = core.tokens.firstOrNull { it.status == TokenStatus.SERVING }
                val done = core.tokens
                    .filter { it.status == TokenStatus.DONE }
                    .sortedByDescending { it.calledAtMillis ?: it.completedAtMillis ?: it.issuedAtMillis }
                val waitingCount = core.tokens.count { it.status == TokenStatus.WAITING }
                lanServer.broadcastState(
                    settings = core.settings,
                    activeDesk = activeDesk,
                    currentServing = serving,
                    lastCalled = done.take(5),
                    waitingCount = waitingCount,
                    announcementEvent = readyLanAnnouncementEvent.value
                )
            }
        }

        viewModelScope.launch {
            repository.announcements.collect { event ->
                lastAnnouncementEvent.value = event
                pulseTokenKey.value = event.eventId

                val snap = uiState.value
                val shouldSpeak = when (displayMode.value) {
                    DisplayMode.TV_DISPLAY -> snap.remoteTvSnapshot == null
                    DisplayMode.SPLIT_SCREEN -> true
                    DisplayMode.MOBILE_CONTROLLER -> snap.settings.speakOnMobileController
                }
                announcementEngine.announce(event, playAudio = shouldSpeak)

                // Synthesize exact phone voice WAV in parallel, then broadcast announcement with audioUrl
                launch {
                    val wavBytes = announcementEngine.synthesizeAnnouncementWav(event)
                    if (wavBytes != null) {
                        lanServer.putAnnouncementAudio(event.eventId, wavBytes)
                    }
                    readyLanAnnouncementEvent.value = event
                    val latest = uiState.value
                    lanServer.broadcastState(
                        settings = latest.settings,
                        activeDesk = latest.activeDesk,
                        currentServing = latest.currentServing,
                        lastCalled = latest.lastCalledTokens,
                        waitingCount = latest.allWaitingTokens.size,
                        announcementEvent = event
                    )
                }
            }
        }

        // Handle announcements coming from a paired remote Controller device when in Paired TV mode
        viewModelScope.launch {
            lanClient.remoteAnnouncements.collect { event ->
                lastAnnouncementEvent.value = event
                pulseTokenKey.value = event.eventId
                if (displayMode.value == DisplayMode.TV_DISPLAY || displayMode.value == DisplayMode.SPLIT_SCREEN) {
                    announcementEngine.announce(event, playAudio = true)
                }
            }
        }
    }

    fun setDisplayMode(mode: DisplayMode) {
        displayMode.value = mode
        if (mode != DisplayMode.TV_DISPLAY) {
            isTvFullscreen.value = false
        }
        lanServer.refreshIpAddress()
    }

    fun toggleTvFullscreen() {
        isTvFullscreen.value = !isTvFullscreen.value
    }

    fun setControllerTab(tab: ControllerTab) {
        currentTab.value = tab
    }

    fun toggleFilterByActiveDesk() {
        filterByActiveDesk.value = !filterByActiveDesk.value
    }

    fun callNext() {
        viewModelScope.launch {
            val called = repository.callNextToken(filterByActiveDesk.value)
            if (called == null) {
                snackbarMessage.value = "No waiting tokens left in queue"
            }
        }
    }

    fun callAgain() {
        viewModelScope.launch {
            if (uiState.value.currentServing == null) {
                snackbarMessage.value = "No token currently at desk"
            } else {
                repository.callAgain()
            }
        }
    }

    fun markDone() {
        viewModelScope.launch {
            if (uiState.value.currentServing != null) {
                val num = uiState.value.currentServing?.tokenNumber
                repository.markCurrentDone()
                snackbarMessage.value = "Token #$num marked completed"
            }
        }
    }

    fun markNoShow() {
        viewModelScope.launch {
            if (uiState.value.currentServing != null) {
                val num = uiState.value.currentServing?.tokenNumber
                repository.markCurrentNoShow()
                snackbarMessage.value = "Token #$num marked no-show"
            }
        }
    }

    fun callSpecificNumber(input: String) {
        val number = input.trim().toIntOrNull()
        if (number == null || number <= 0) {
            snackbarMessage.value = "Enter a valid token number"
            return
        }
        viewModelScope.launch {
            repository.callSpecificNumber(number)
        }
    }

    fun callTokenById(tokenId: Long) {
        viewModelScope.launch {
            repository.callTokenById(tokenId)
        }
    }

    fun recallTokenToQueue(tokenId: Long) {
        viewModelScope.launch {
            repository.recallTokenToQueue(tokenId)
            snackbarMessage.value = "Token returned to waiting queue"
        }
    }

    fun markTokenNoShow(tokenId: Long) {
        viewModelScope.launch {
            repository.markTokenNoShow(tokenId)
            snackbarMessage.value = "Token moved to No-Show"
        }
    }

    fun issueNewToken(
        category: ServiceCategory,
        desk: DeskRoom,
        patientName: String = "",
        feeAmount: Int = 0,
        paymentStatus: PaymentStatus = PaymentStatus.PAID,
        paymentMethod: PaymentMethod = PaymentMethod.CASH
    ) {
        viewModelScope.launch {
            val created = repository.issueNewToken(
                category = category,
                desk = desk,
                patientName = patientName,
                feeAmount = feeAmount,
                paymentStatus = paymentStatus,
                paymentMethod = paymentMethod
            )
            latestIssuedTokenId.value = created.id
            val payNote = when (created.paymentStatus) {
                PaymentStatus.FREE -> "Free"
                PaymentStatus.PENDING -> "Pending Rs ${created.feeAmount}"
                PaymentStatus.PAID -> "Paid Rs ${created.feeAmount} (${created.paymentMethod.label})"
            }
            snackbarMessage.value = "Token #${created.tokenNumber} issued · $payNote"
        }
    }

    fun updateTokenPayment(
        tokenId: Long,
        feeAmount: Int,
        paymentStatus: PaymentStatus,
        paymentMethod: PaymentMethod
    ) {
        viewModelScope.launch {
            repository.updateTokenPayment(tokenId, feeAmount, paymentStatus, paymentMethod)
            snackbarMessage.value = when (paymentStatus) {
                PaymentStatus.PAID -> "Payment marked Paid (Rs $feeAmount · ${paymentMethod.label})"
                PaymentStatus.PENDING -> "Payment marked Pending (Rs $feeAmount)"
                PaymentStatus.FREE -> "Marked Free / Complimentary"
            }
        }
    }

    fun resetDailyCounter(clearExistingTokens: Boolean) {
        viewModelScope.launch {
            repository.resetDailyCounter(clearExistingTokens)
            if (clearExistingTokens) {
                latestIssuedTokenId.value = null
            }
            snackbarMessage.value = if (clearExistingTokens) {
                "Queue cleared & token counter reset to #1"
            } else {
                "Next token counter reset to #1"
            }
        }
    }

    fun setActiveDesk(deskId: Long) {
        viewModelScope.launch {
            repository.setActiveDesk(deskId)
        }
    }

    fun addDesk(name: String, urduName: String, category: ServiceCategory) {
        viewModelScope.launch {
            repository.addDesk(name, urduName, category)
            snackbarMessage.value = "Added room \"$name\""
        }
    }

    fun updateDesk(desk: DeskRoom) {
        viewModelScope.launch {
            repository.updateDesk(desk)
            snackbarMessage.value = "Updated \"${desk.name}\""
        }
    }

    fun deleteDesk(deskId: Long) {
        viewModelScope.launch {
            if (uiState.value.desks.size <= 1) {
                snackbarMessage.value = "At least one active room is required"
            } else {
                repository.deleteDesk(deskId)
                snackbarMessage.value = "Room removed"
            }
        }
    }

    fun updateClinicName(name: String) {
        viewModelScope.launch {
            repository.updateClinicName(name)
            snackbarMessage.value = "Clinic name updated"
        }
    }

    fun updateDefaultFees(doctorFee: Int, labFee: Int, pharmacyFee: Int) {
        viewModelScope.launch {
            repository.updateDefaultFees(doctorFee, labFee, pharmacyFee)
            snackbarMessage.value = "Default consultation fees saved & synced"
        }
    }

    fun updateVoiceLanguage(language: VoiceLanguage) {
        viewModelScope.launch {
            repository.updateVoiceLanguage(language)
        }
    }

    fun updateVoiceSpeed(speed: Float) {
        viewModelScope.launch {
            repository.updateVoiceSpeed(speed)
        }
    }

    fun updateChimeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateChimeEnabled(enabled)
        }
    }

    fun updateSpeakOnMobileController(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSpeakOnMobileController(enabled)
        }
    }

    fun connectRemoteController(hostAddress: String) {
        if (hostAddress.isBlank()) {
            snackbarMessage.value = "Enter Controller IP address (e.g. 192.168.1.10)"
            return
        }
        lanClient.connect(hostAddress)
        displayMode.value = DisplayMode.TV_DISPLAY
        snackbarMessage.value = "Connecting TV to $hostAddress..."
    }

    fun disconnectRemoteController() {
        lanClient.disconnect()
        snackbarMessage.value = "Disconnected from remote controller"
    }

    fun openInstallUrduVoice(context: Context) {
        announcementEngine.openInstallTtsData(context)
    }

    fun refreshVoiceAvailability() {
        announcementEngine.refreshVoiceAvailability()
    }

    fun testAnnouncement() {
        viewModelScope.launch {
            val settings = uiState.value.settings
            val desk = uiState.value.activeDesk
            val current = uiState.value.currentServing
            val roomName = current?.deskName ?: desk.name
            val urduRoomName = current?.urduDeskName?.ifBlank { roomName }
                ?: desk.urduName.ifBlank { roomName }
            val event = CallAnnouncementEvent(
                tokenNumber = current?.tokenNumber ?: (settings.nextTokenNumber - 1).coerceAtLeast(1),
                roomName = roomName,
                urduRoomName = urduRoomName,
                category = current?.category ?: desk.category,
                isRepeatCall = true,
                voiceLanguage = settings.voiceLanguage,
                voiceSpeed = settings.voiceSpeed,
                chimeEnabled = settings.chimeEnabled
            )
            lastAnnouncementEvent.value = event
            pulseTokenKey.value = event.eventId
            announcementEngine.announce(event, playAudio = true)
            val wavBytes = announcementEngine.synthesizeAnnouncementWav(event)
            if (wavBytes != null) {
                lanServer.putAnnouncementAudio(event.eventId, wavBytes)
            }
            readyLanAnnouncementEvent.value = event
            val latest = uiState.value
            lanServer.broadcastState(
                settings = latest.settings,
                activeDesk = latest.activeDesk,
                currentServing = latest.currentServing,
                lastCalled = latest.lastCalledTokens,
                waitingCount = latest.allWaitingTokens.size,
                announcementEvent = event
            )
        }
    }

    fun playBellPreview() {
        announcementEngine.playChimeOnly()
    }

    fun clearSnackbar() {
        snackbarMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        lanClient.disconnect()
        lanServer.stop()
        announcementEngine.release()
    }
}

class QueueViewModelFactory(
    private val application: Application,
    private val userScopeKey: String = "default",
    private val initialClinicName: String = "My Clinic"
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val repository: QueueRepository = if (userScopeKey.isNotBlank() && userScopeKey != "default") {
            FirestoreQueueRepository(
                context = application,
                ownerUid = userScopeKey
            )
        } else {
            val db = AppDatabase.getInstance(application, userScopeKey)
            RoomQueueRepository(
                tokenDao = db.tokenDao(),
                deskDao = db.deskDao(),
                configDao = db.clinicConfigDao()
            )
        }
        val engine = AnnouncementEngine(application)
        val lanServer = ClinicLanServer(application)
        val lanClient = LanSyncClient()
        return QueueViewModel(
            application = application,
            repository = repository,
            announcementEngine = engine,
            lanServer = lanServer,
            lanClient = lanClient,
            initialClinicName = initialClinicName
        ) as T
    }
}
