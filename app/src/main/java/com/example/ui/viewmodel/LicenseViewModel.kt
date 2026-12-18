package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.LicenseCache
import com.example.data.model.ADMIN_BOOTSTRAP_EMAIL
import com.example.data.model.AppUpdateConfigDoc
import com.example.data.model.ClinicLicenseDoc
import com.example.data.model.LicenseAccessState
import com.example.data.model.LicenseCodeDoc
import com.example.data.model.LicenseStatus
import com.example.data.remote.DeviceIdProvider
import com.example.data.remote.GitHubUpdateChecker
import com.example.data.repository.LicenseRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AdminUiState(
    val isLoading: Boolean = false,
    val licenses: List<ClinicLicenseDoc> = emptyList(),
    val recentCodes: List<LicenseCodeDoc> = emptyList(),
    val lastGeneratedCode: String? = null,
    val message: String? = null,
    val error: String? = null
)

data class LicenseUiState(
    val uid: String,
    val email: String,
    val displayName: String,
    val isAdmin: Boolean,
    val currentDeviceId: String,
    val accessState: LicenseAccessState = LicenseAccessState.Loading,
    val isActionBusy: Boolean = false,
    val actionMessage: String? = null,
    val actionError: String? = null,
    val showAdminPanel: Boolean = false,
    val adminState: AdminUiState = AdminUiState(),
    val appUpdateConfig: AppUpdateConfigDoc? = null,
    val githubLatestUpdate: AppUpdateConfigDoc? = null,
    val isCheckingUpdate: Boolean = false,
    val isUpdateDismissed: Boolean = false
) {
    val availableUpdate: AppUpdateConfigDoc?
        get() {
            val best = listOfNotNull(githubLatestUpdate, appUpdateConfig)
                .filter { it.hasValidUpdateFor(BuildConfig.VERSION_CODE) }
                .maxByOrNull { it.latestVersionCode }
                ?: return null
            val forceFromFirestore = appUpdateConfig?.let {
                it.forceUpdate && it.latestVersionCode > BuildConfig.VERSION_CODE
            } ?: false
            return if (forceFromFirestore && !best.forceUpdate) {
                best.copy(forceUpdate = true)
            } else {
                best
            }
        }

    val shouldShowUpdateDialog: Boolean
        get() {
            val update = availableUpdate ?: return false
            return if (update.forceUpdate && !isAdmin) true else !isUpdateDismissed
        }
}

class LicenseViewModel(
    application: Application,
    private val uid: String,
    private val email: String,
    private val displayName: String,
    private val isEmailVerified: Boolean
) : AndroidViewModel(application) {

    private val repository = LicenseRepository(application)
    private val cache = LicenseCache(application)
    private val deviceId = DeviceIdProvider.getDeviceId(application)
    private val isAdmin = isEmailVerified && email.equals(ADMIN_BOOTSTRAP_EMAIL, ignoreCase = true)

    private val _uiState = MutableStateFlow(
        LicenseUiState(
            uid = uid,
            email = email,
            displayName = displayName,
            isAdmin = isAdmin,
            currentDeviceId = deviceId
        )
    )
    val uiState: StateFlow<LicenseUiState> = _uiState.asStateFlow()

    private var licenseObserveJob: Job? = null
    private var adminObserveJob: Job? = null
    private var githubCheckJob: Job? = null
    private var lastSyncedClinicName: String = ""

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(uid, email, displayName, deviceId)
        }
        startObservingMyLicense()
        startObservingAppUpdate()
        if (isAdmin) {
            startObservingAdminData()
        }
    }

    private fun startObservingAppUpdate() {
        viewModelScope.launch {
            repository.observeAppUpdateConfig()
                .catch { e -> if (e is CancellationException) throw e }
                .collect { config ->
                    val repo = config?.githubRepo?.trim().orEmpty()
                    _uiState.update { state ->
                        val versionChanged = state.appUpdateConfig?.latestVersionCode != config?.latestVersionCode
                        state.copy(
                            appUpdateConfig = config,
                            githubLatestUpdate = if (repo.isBlank()) null else state.githubLatestUpdate,
                            isUpdateDismissed = if (versionChanged) false else state.isUpdateDismissed
                        )
                    }
                    if (repo.isNotBlank() && GitHubUpdateChecker.isValidRepo(repo)) {
                        checkGitHubUpdate(repo, showFeedback = false)
                    }
                }
        }
    }

    private fun checkGitHubUpdate(repo: String, showFeedback: Boolean) {
        githubCheckJob?.cancel()
        githubCheckJob = viewModelScope.launch {
            _uiState.update { it.copy(isCheckingUpdate = true) }
            val release = GitHubUpdateChecker.fetchLatestRelease(repo)
            _uiState.update { state ->
                val hasNewer = release != null && release.hasValidUpdateFor(BuildConfig.VERSION_CODE)
                val versionChanged = hasNewer &&
                    state.githubLatestUpdate?.latestVersionCode != release?.latestVersionCode
                state.copy(
                    githubLatestUpdate = release ?: state.githubLatestUpdate,
                    isCheckingUpdate = false,
                    isUpdateDismissed = when {
                        showFeedback && hasNewer -> false
                        versionChanged -> false
                        else -> state.isUpdateDismissed
                    },
                    actionMessage = when {
                        !showFeedback -> state.actionMessage
                        hasNewer -> null
                        else -> "You're on the latest version (v${BuildConfig.VERSION_NAME})."
                    }
                )
            }
        }
    }

    fun checkForUpdatesNow() {
        val state = _uiState.value
        if (state.availableUpdate != null) {
            reopenUpdateDialog()
            return
        }
        val repo = state.appUpdateConfig?.githubRepo?.trim().orEmpty()
        if (repo.isNotBlank() && GitHubUpdateChecker.isValidRepo(repo)) {
            checkGitHubUpdate(repo, showFeedback = true)
        } else {
            _uiState.update {
                it.copy(actionMessage = "No update available yet (v${BuildConfig.VERSION_NAME}).")
            }
        }
    }

    fun dismissOptionalUpdate() {
        _uiState.update { it.copy(isUpdateDismissed = true) }
    }

    fun reopenUpdateDialog() {
        _uiState.update { it.copy(isUpdateDismissed = false) }
    }

    fun refreshLicense() {
        startObservingMyLicense()
        if (isAdmin) startObservingAdminData()
    }

    private fun startObservingMyLicense() {
        licenseObserveJob?.cancel()
        _uiState.update { it.copy(accessState = LicenseAccessState.Loading, actionError = null) }
        licenseObserveJob = viewModelScope.launch {
            repository.observeMyLicense(uid)
                .catch { e ->
                    if (e is CancellationException) throw e
                    val cached = cache.loadIfWithinGrace(uid)
                    if (cached != null) {
                        _uiState.update {
                            it.copy(accessState = evaluateAccess(cached, usingOfflineGrace = true))
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                accessState = LicenseAccessState.Error(
                                    message = e.message ?: "Internet connection required to verify your license.",
                                    currentDeviceId = deviceId
                                )
                            )
                        }
                    }
                }
                .collect { doc ->
                    if (doc == null) {
                        _uiState.update {
                            it.copy(accessState = LicenseAccessState.NeedsTrial(currentDeviceId = deviceId))
                        }
                    } else {
                        cache.saveVerifiedLicense(uid, doc)
                        // If admin cleared device lock (boundDeviceId is empty), automatically bind this device!
                        if (doc.boundDeviceId.isBlank() &&
                            doc.parsedStatus != LicenseStatus.BLOCKED &&
                            !doc.isExpired()
                        ) {
                            repository.bindCurrentDevice(uid, deviceId)
                        }
                        _uiState.update {
                            it.copy(accessState = evaluateAccess(doc, usingOfflineGrace = false))
                        }
                    }
                }
        }
    }

    private fun evaluateAccess(
        doc: ClinicLicenseDoc,
        usingOfflineGrace: Boolean
    ): LicenseAccessState {
        // Blocked takes highest priority
        if (doc.parsedStatus == LicenseStatus.BLOCKED) {
            return LicenseAccessState.Blocked(doc, deviceId)
        }
        // Single-device lock check (if already bound to another device)
        if (doc.boundDeviceId.isNotBlank() && doc.boundDeviceId != deviceId) {
            return LicenseAccessState.DeviceMismatch(doc, deviceId)
        }
        // Expiry check
        if (doc.parsedStatus == LicenseStatus.EXPIRED || doc.isExpired()) {
            return LicenseAccessState.Expired(doc, deviceId)
        }
        return LicenseAccessState.Allowed(
            license = doc,
            currentDeviceId = deviceId,
            daysRemaining = doc.daysRemaining(),
            usingOfflineGrace = usingOfflineGrace
        )
    }

    fun startFreeTrial(clinicName: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isActionBusy = true, actionError = null, actionMessage = null) }
            val result = repository.startFreeTrial(uid, email, clinicName, deviceId)
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        isActionBusy = false,
                        actionMessage = "14-day free trial activated on this device!"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isActionBusy = false,
                        actionError = err.message ?: "Failed to start trial."
                    )
                }
            }
        }
    }

    fun redeemLicenseKey(code: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isActionBusy = true, actionError = null, actionMessage = null) }
            val result = repository.redeemLicenseCode(uid, code, deviceId)
            result.onSuccess { days ->
                _uiState.update {
                    it.copy(
                        isActionBusy = false,
                        actionMessage = "License renewed successfully (+$days days)!"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isActionBusy = false,
                        actionError = err.message ?: "Invalid or already used key."
                    )
                }
            }
        }
    }

    fun syncClinicNameIfChanged(clinicName: String) {
        val current = _uiState.value.accessState
        if (current !is LicenseAccessState.Allowed) return
        val trimmed = clinicName.trim()
        if (trimmed.isBlank() || trimmed == lastSyncedClinicName || trimmed == current.license.clinicName) return
        lastSyncedClinicName = trimmed
        viewModelScope.launch {
            repository.updateHeartbeat(uid, email, trimmed)
        }
    }

    fun clearMessages() {
        _uiState.update {
            it.copy(
                actionMessage = null,
                actionError = null,
                adminState = it.adminState.copy(message = null, error = null)
            )
        }
    }

    fun setShowAdminPanel(show: Boolean) {
        if (!isAdmin) return
        _uiState.update { it.copy(showAdminPanel = show) }
    }

    // ─── Admin Actions ───────────────────────────────────────────────────────────

    private fun startObservingAdminData() {
        adminObserveJob?.cancel()
        _uiState.update { it.copy(adminState = it.adminState.copy(isLoading = true, error = null)) }
        adminObserveJob = viewModelScope.launch {
            launch {
                repository.adminObserveAllLicenses()
                    .catch { e ->
                        if (e is CancellationException) throw e
                        _uiState.update {
                            it.copy(
                                adminState = it.adminState.copy(
                                    isLoading = false,
                                    error = e.message ?: "Could not load clinics."
                                )
                            )
                        }
                    }
                    .collect { list ->
                        _uiState.update {
                            it.copy(
                                adminState = it.adminState.copy(
                                    isLoading = false,
                                    licenses = list
                                )
                            )
                        }
                    }
            }
            launch {
                repository.adminObserveRecentCodes()
                    .catch { e ->
                        if (e is CancellationException) throw e
                    }
                    .collect { codes ->
                        _uiState.update {
                            it.copy(adminState = it.adminState.copy(recentCodes = codes))
                        }
                    }
            }
        }
    }

    fun adminExtend(license: ClinicLicenseDoc, days: Long) {
        if (!isAdmin) return
        viewModelScope.launch {
            val res = repository.adminExtendLicense(license, days, LicenseStatus.ACTIVE.name)
            res.onSuccess {
                setAdminFeedback("Extended ${license.clinicName} by +$days days.")
            }.onFailure { err ->
                setAdminError(err.message ?: "Failed to extend license.")
            }
        }
    }

    fun adminToggleBlock(license: ClinicLicenseDoc) {
        if (!isAdmin) return
        val next = if (license.parsedStatus == LicenseStatus.BLOCKED) {
            LicenseStatus.ACTIVE
        } else {
            LicenseStatus.BLOCKED
        }
        viewModelScope.launch {
            val res = repository.adminSetStatus(license.id, next)
            res.onSuccess {
                setAdminFeedback("${license.clinicName} marked ${next.label}.")
            }.onFailure { err ->
                setAdminError(err.message ?: "Failed to update status.")
            }
        }
    }

    fun adminResetDevice(license: ClinicLicenseDoc) {
        if (!isAdmin) return
        viewModelScope.launch {
            val res = repository.adminResetDeviceLock(license.id)
            res.onSuccess {
                setAdminFeedback("Device lock cleared for ${license.clinicName}. Next phone will auto-bind.")
            }.onFailure { err ->
                setAdminError(err.message ?: "Failed to reset device lock.")
            }
        }
    }

    fun adminUpdateDetails(license: ClinicLicenseDoc, notes: String, maxDevices: Int) {
        if (!isAdmin) return
        viewModelScope.launch {
            val res = repository.adminUpdateNotesAndDevices(license.id, notes, maxDevices)
            res.onSuccess {
                setAdminFeedback("Saved notes for ${license.clinicName}.")
            }.onFailure { err ->
                setAdminError(err.message ?: "Failed to save notes.")
            }
        }
    }

    fun adminGenerateCode(clinicLabel: String, durationDays: Int) {
        if (!isAdmin) return
        viewModelScope.launch {
            val res = repository.adminCreateLicenseCode(uid, clinicLabel, durationDays)
            res.onSuccess { code ->
                _uiState.update {
                    it.copy(
                        adminState = it.adminState.copy(
                            lastGeneratedCode = code,
                            message = "Generated key: $code ($durationDays days)"
                        )
                    )
                }
            }.onFailure { err ->
                setAdminError(err.message ?: "Failed to generate key.")
            }
        }
    }

    fun clearGeneratedCode() {
        _uiState.update {
            it.copy(adminState = it.adminState.copy(lastGeneratedCode = null))
        }
    }

    fun adminPublishUpdate(
        latestVersionCode: Int,
        latestVersionName: String,
        apkUrl: String,
        releaseNotes: String,
        forceUpdate: Boolean,
        githubRepo: String = ""
    ) {
        if (!isAdmin) return
        val normalizedRepo = githubRepo.trim().removePrefix("https://github.com/").trim('/')
        viewModelScope.launch {
            val res = repository.adminPublishAppUpdate(
                adminUid = uid,
                latestVersionCode = latestVersionCode,
                latestVersionName = latestVersionName,
                apkUrl = apkUrl,
                releaseNotes = releaseNotes,
                forceUpdate = forceUpdate,
                githubRepo = normalizedRepo
            )
            res.onSuccess {
                val feedback = if (normalizedRepo.isNotEmpty()) {
                    "Auto-update linked to $normalizedRepo!"
                } else {
                    "Published update v$latestVersionName ($latestVersionCode)!"
                }
                setAdminFeedback(feedback)
                if (normalizedRepo.isNotEmpty() && GitHubUpdateChecker.isValidRepo(normalizedRepo)) {
                    checkGitHubUpdate(normalizedRepo, showFeedback = false)
                }
            }.onFailure { err ->
                setAdminError(err.message ?: "Failed to publish update.")
            }
        }
    }

    fun onSignOut() {
        cache.clear(uid)
    }

    private fun setAdminFeedback(msg: String) {
        _uiState.update { it.copy(adminState = it.adminState.copy(message = msg, error = null)) }
    }

    private fun setAdminError(err: String) {
        _uiState.update { it.copy(adminState = it.adminState.copy(error = err, message = null)) }
    }
}
