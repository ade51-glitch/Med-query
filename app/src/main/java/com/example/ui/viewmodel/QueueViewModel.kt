package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.AnnouncementEngine
import com.example.data.local.AppDatabase
import com.example.data.model.AccountingCalculator
import com.example.data.model.CallAnnouncementEvent
import com.example.data.model.ClinicSettings
import com.example.data.model.ControllerTab
import com.example.data.model.DailyClosingRecord
import com.example.data.model.DeskRoom
import com.example.data.model.DisplayMode
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseItem
import com.example.data.model.IssueTokenRequest
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.PaymentUpdateRequest
import com.example.data.model.PrescriptionItem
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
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
    val isCloudSynced: Boolean = false,
    val isSyncHealthy: Boolean = false,
    val syncError: String? = null,
    val cloudOwnerUid: String = "",
    val lastSyncedAtMillis: Long? = null,
    val isRefreshingCloud: Boolean = false,
    val expenses: List<ExpenseItem> = emptyList(),
    val closings: List<DailyClosingRecord> = emptyList(),
    val prescriptions: List<PrescriptionItem> = emptyList()
) {
    val allTokens: List<TokenItem>
        get() = buildList {
            currentServing?.let { add(it) }
            addAll(allWaitingTokens)
            addAll(doneTokens)
            addAll(noShowTokens)
        }
    val totalCollectedPkr: Int
        get() = allTokens.sumOf { it.effectivePaidAmount }
    val totalRefundsPkr: Int
        get() = allTokens.sumOf { it.effectiveRefundAmount }
    val totalNetCollectedPkr: Int
        get() = (totalCollectedPkr - totalRefundsPkr).coerceAtLeast(0)
    val totalDiscountsPkr: Int
        get() = allTokens.sumOf { it.discountAmount.coerceAtLeast(0) }
    val totalPendingPkr: Int
        get() = allTokens.sumOf { it.dueAmount }
    val totalExpensesPkr: Int
        get() = expenses.sumOf { it.amount.coerceAtLeast(0) }
    val paidCount: Int
        get() = allTokens.count { it.paymentStatus == PaymentStatus.PAID }
    val partialCount: Int
        get() = allTokens.count { it.paymentStatus == PaymentStatus.PARTIAL }
    val pendingCount: Int
        get() = allTokens.count { it.paymentStatus == PaymentStatus.PENDING }
    val refundedCount: Int
        get() = allTokens.count { it.paymentStatus == PaymentStatus.REFUNDED }
    val freeCount: Int
        get() = allTokens.count { it.paymentStatus == PaymentStatus.FREE }
    val cashTotalPkr: Int
        get() = allTokens.filter { it.paymentMethod == PaymentMethod.CASH || it.paymentMethod == PaymentMethod.NONE }
            .sumOf { it.effectivePaidAmount }
    val easypaisaTotalPkr: Int
        get() = allTokens.filter { it.paymentMethod == PaymentMethod.EASYPAISA }.sumOf { it.effectivePaidAmount }
    val jazzcashTotalPkr: Int
        get() = allTokens.filter { it.paymentMethod == PaymentMethod.JAZZCASH }.sumOf { it.effectivePaidAmount }
    val cardTotalPkr: Int
        get() = allTokens.filter { it.paymentMethod == PaymentMethod.CARD }.sumOf { it.effectivePaidAmount }
    val pendingDueTokens: List<TokenItem>
        get() = allTokens.filter { it.dueAmount > 0 }.sortedByDescending { it.issuedAtMillis }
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
    private val isRefreshingCloud = MutableStateFlow(false)
    private val localFlowError = MutableStateFlow<String?>(null)

    private val cloudRepo: FirestoreQueueRepository? = repository as? FirestoreQueueRepository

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
        val expenses: List<ExpenseItem>,
        val closings: List<DailyClosingRecord>,
        val prescriptions: List<PrescriptionItem>,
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

    private val accountingDataFlow = combine(
        repository.expensesFlow.catch { err ->
            if (err is CancellationException) throw err
            localFlowError.value = err.message ?: "Expenses sync interrupted"
            emit(emptyList())
        },
        repository.closingsFlow.catch { err ->
            if (err is CancellationException) throw err
            localFlowError.value = err.message ?: "Closings sync interrupted"
            emit(emptyList())
        },
        repository.prescriptionsFlow.catch { err ->
            if (err is CancellationException) throw err
            localFlowError.value = err.message ?: "Prescriptions sync interrupted"
            emit(emptyList())
        }
    ) { expenses, closings, prescriptions -> Triple(expenses, closings, prescriptions) }

    private val coreDataFlow = combine(
        repository.tokensFlow.catch { err ->
            if (err is CancellationException) throw err
            localFlowError.value = err.message ?: "Tokens sync interrupted"
            emit(emptyList())
        },
        repository.desksFlow.catch { err ->
            if (err is CancellationException) throw err
            localFlowError.value = err.message ?: "Rooms sync interrupted"
            emit(emptyList())
        },
        repository.settingsFlow.catch { err ->
            if (err is CancellationException) throw err
            localFlowError.value = err.message ?: "Settings sync interrupted"
            emit(ClinicSettings())
        },
        accountingDataFlow,
        isSeeded
    ) { tokens, desks, settings, accounting, seeded ->
        CoreData(tokens, desks, settings, accounting.first, accounting.second, accounting.third, seeded)
    }

    private data class SyncMetaState(
        val isHealthy: Boolean,
        val error: String?,
        val lastSyncedAt: Long?,
        val isRefreshing: Boolean
    )

    private val syncMetaFlow = combine(
        cloudRepo?.isSyncHealthy ?: flowOf(false),
        cloudRepo?.syncError ?: flowOf(null),
        cloudRepo?.lastSyncedAtMillis ?: flowOf(null),
        isRefreshingCloud,
        localFlowError
    ) { healthy, cloudErr, lastSync, refreshing, flowErr ->
        SyncMetaState(
            isHealthy = healthy && flowErr == null,
            error = cloudErr ?: flowErr,
            lastSyncedAt = lastSync,
            isRefreshing = refreshing
        )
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
        syncMetaFlow,
        tickerFlow
    ) { core, ctrl, syncMeta, now ->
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
            isCloudSynced = cloudRepo != null,
            isSyncHealthy = syncMeta.isHealthy,
            syncError = syncMeta.error,
            cloudOwnerUid = cloudRepo?.ownerUid.orEmpty(),
            lastSyncedAtMillis = syncMeta.lastSyncedAt,
            isRefreshingCloud = syncMeta.isRefreshing,
            expenses = core.expenses,
            closings = core.closings,
            prescriptions = core.prescriptions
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

    private fun runCloudAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                snackbarMessage.value = "Sync error: ${e.message ?: "Unable to save to cloud"}"
            }
        }
    }

    fun refreshCloudSync() {
        val repo = cloudRepo ?: return
        if (isRefreshingCloud.value) return
        viewModelScope.launch {
            isRefreshingCloud.value = true
            localFlowError.value = null
            try {
                val count = repo.forceRefreshFromServer(initialClinicName)
                snackbarMessage.value = "Cloud synced · $count tokens loaded"
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                snackbarMessage.value = "Cloud refresh failed: ${e.message ?: "Check internet"}"
            } finally {
                isRefreshingCloud.value = false
            }
        }
    }

    fun callNext() {
        runCloudAction {
            val called = repository.callNextToken(filterByActiveDesk.value)
            if (called == null) {
                snackbarMessage.value = "No waiting tokens left in queue"
            }
        }
    }

    fun callAgain() {
        runCloudAction {
            if (uiState.value.currentServing == null) {
                snackbarMessage.value = "No token currently at desk"
            } else {
                repository.callAgain()
            }
        }
    }

    fun markDone() {
        runCloudAction {
            if (uiState.value.currentServing != null) {
                val num = uiState.value.currentServing?.tokenNumber
                repository.markCurrentDone()
                snackbarMessage.value = "Token #$num marked completed"
            }
        }
    }

    fun markNoShow() {
        runCloudAction {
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
        runCloudAction {
            repository.callSpecificNumber(number)
        }
    }

    fun callTokenById(tokenId: Long) {
        runCloudAction {
            repository.callTokenById(tokenId)
        }
    }

    fun recallTokenToQueue(tokenId: Long) {
        runCloudAction {
            repository.recallTokenToQueue(tokenId)
            snackbarMessage.value = "Token returned to waiting queue"
        }
    }

    fun markTokenNoShow(tokenId: Long) {
        runCloudAction {
            repository.markTokenNoShow(tokenId)
            snackbarMessage.value = "Token moved to No-Show"
        }
    }

    fun issueNewToken(request: IssueTokenRequest) {
        runCloudAction {
            val created = repository.issueNewToken(
                category = request.category,
                desk = request.desk,
                patientName = request.patientName,
                feeAmount = request.feeAmount,
                paymentStatus = request.paymentStatus,
                paymentMethod = request.paymentMethod,
                originalFee = request.originalFee,
                discountAmount = request.discountAmount,
                discountReason = request.discountReason,
                paidAmount = request.paidAmount,
                patientAge = request.patientAge,
                patientGender = request.patientGender,
                patientPhone = request.patientPhone
            )
            latestIssuedTokenId.value = created.id
            val payNote = when (created.paymentStatus) {
                PaymentStatus.FREE -> "Free"
                PaymentStatus.PENDING -> "Pending Rs ${created.dueAmount}"
                PaymentStatus.PARTIAL -> "Partial Rs ${created.effectivePaidAmount} (Due Rs ${created.dueAmount})"
                PaymentStatus.REFUNDED -> "Refunded Rs ${created.effectiveRefundAmount}"
                PaymentStatus.PAID -> "Paid Rs ${created.effectivePaidAmount} (${created.paymentMethod.label})"
            }
            snackbarMessage.value = "Token #${created.tokenNumber} issued · $payNote"
        }
    }

    fun updateTokenPayment(request: PaymentUpdateRequest) {
        runCloudAction {
            repository.updateTokenPayment(
                tokenId = request.tokenId,
                feeAmount = request.feeAmount,
                paymentStatus = request.paymentStatus,
                paymentMethod = request.paymentMethod,
                originalFee = request.originalFee,
                discountAmount = request.discountAmount,
                discountReason = request.discountReason,
                paidAmount = request.paidAmount,
                refundAmount = request.refundAmount,
                refundReason = request.refundReason
            )
            snackbarMessage.value = when (request.paymentStatus) {
                PaymentStatus.PAID -> "Payment marked Paid (Rs ${request.feeAmount} · ${request.paymentMethod.label})"
                PaymentStatus.PARTIAL -> "Partial payment saved (Paid Rs ${request.paidAmount.coerceAtLeast(0)} of Rs ${request.feeAmount})"
                PaymentStatus.PENDING -> "Payment marked Pending (Rs ${request.feeAmount})"
                PaymentStatus.REFUNDED -> "Refund recorded (Rs ${request.refundAmount.coerceAtLeast(0)})"
                PaymentStatus.FREE -> "Marked Free / Complimentary"
            }
        }
    }

    fun addExpense(
        title: String,
        category: ExpenseCategory,
        amount: Int,
        paymentMethod: PaymentMethod,
        notes: String
    ) {
        runCloudAction {
            if (title.isBlank() || amount <= 0) {
                snackbarMessage.value = "Enter expense title and amount > 0"
                return@runCloudAction
            }
            repository.addExpense(title, category, amount, paymentMethod, notes)
            snackbarMessage.value = "Expense added: Rs $amount (${category.label})"
        }
    }

    fun deleteExpense(expenseId: Long) {
        runCloudAction {
            repository.deleteExpense(expenseId)
            snackbarMessage.value = "Expense deleted"
        }
    }

    fun saveDailyClosing(
        dateKey: String,
        openingCash: Int,
        actualDrawerCash: Int,
        notes: String
    ) {
        runCloudAction {
            val snap = uiState.value
            val record = AccountingCalculator.buildDailyClosingRecord(
                dateKey = dateKey,
                openingCash = openingCash,
                actualDrawerCash = actualDrawerCash,
                notes = notes,
                tokens = snap.allTokens,
                expenses = snap.expenses
            )
            repository.saveDailyClosing(record)
            val diffLabel = when {
                record.variance == 0 -> "Exact match"
                record.variance > 0 -> "Excess +Rs ${record.variance}"
                else -> "Short Rs ${record.variance}"
            }
            snackbarMessage.value = "Cashbook closed for $dateKey ($diffLabel)"
        }
    }

    fun deleteClosing(closingId: String) {
        runCloudAction {
            repository.deleteClosing(closingId)
            snackbarMessage.value = "Closing record removed"
        }
    }

    fun savePrescription(
        prescription: PrescriptionItem,
        onSaved: (PrescriptionItem) -> Unit = {}
    ) {
        runCloudAction {
            val saved = repository.savePrescription(prescription)
            snackbarMessage.value = "Prescription saved for ${saved.patientName}"
            onSaved(saved)
        }
    }

    fun deletePrescription(rxId: Long) {
        runCloudAction {
            repository.deletePrescription(rxId)
            snackbarMessage.value = "Prescription deleted"
        }
    }

    fun showMessage(msg: String) {
        snackbarMessage.value = msg
    }

    fun resetDailyCounter(clearExistingTokens: Boolean) {
        runCloudAction {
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
        runCloudAction {
            repository.setActiveDesk(deskId)
        }
    }

    fun addDesk(
        name: String,
        urduName: String,
        category: ServiceCategory,
        defaultFee: Int? = null,
        commissionPercent: Int? = null
    ) {
        runCloudAction {
            repository.addDesk(name, urduName, category, defaultFee, commissionPercent)
            snackbarMessage.value = "Added room \"$name\""
        }
    }

    fun updateDesk(desk: DeskRoom) {
        runCloudAction {
            repository.updateDesk(desk)
            snackbarMessage.value = "Updated \"${desk.name}\""
        }
    }

    fun deleteDesk(deskId: Long) {
        runCloudAction {
            if (uiState.value.desks.size <= 1) {
                snackbarMessage.value = "At least one active room is required"
            } else {
                repository.deleteDesk(deskId)
                snackbarMessage.value = "Room removed"
            }
        }
    }

    fun updateClinicName(name: String) {
        runCloudAction {
            repository.updateClinicName(name)
            snackbarMessage.value = "Clinic name updated"
        }
    }

    fun updateDefaultFees(doctorFee: Int, labFee: Int, pharmacyFee: Int) {
        runCloudAction {
            repository.updateDefaultFees(doctorFee, labFee, pharmacyFee)
            snackbarMessage.value = "Default consultation fees saved & synced"
        }
    }

    fun updateVoiceLanguage(language: VoiceLanguage) {
        runCloudAction {
            repository.updateVoiceLanguage(language)
        }
    }

    fun updateVoiceSpeed(speed: Float) {
        runCloudAction {
            repository.updateVoiceSpeed(speed)
        }
    }

    fun updateChimeEnabled(enabled: Boolean) {
        runCloudAction {
            repository.updateChimeEnabled(enabled)
        }
    }

    fun updateSpeakOnMobileController(enabled: Boolean) {
        runCloudAction {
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
