package com.example

import android.app.Activity
import android.app.Application
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.DisplayMode
import com.example.ui.components.TvPairingDialog
import com.example.ui.controller.MobileControllerScreen
import com.example.ui.theme.ClinicQueueTheme
import com.example.ui.theme.InkDark
import com.example.ui.theme.TvColors
import com.example.ui.tv.TvDisplayScreen
import com.example.ui.viewmodel.ClinicQueueUiState
import com.example.ui.viewmodel.QueueViewModel
import com.example.ui.viewmodel.QueueViewModelFactory

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.model.LicenseAccessState
import com.example.ui.admin.AdminPanelScreen
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.GoogleAuthHelper
import com.example.ui.auth.GoogleAuthResult
import com.example.ui.license.AppUpdateDialog
import com.example.ui.license.LicenseLockScreen
import com.example.ui.theme.RoyalBlue
import com.example.ui.viewmodel.LicenseUiState
import com.example.ui.viewmodel.LicenseViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClinicQueueTheme {
                LicensedAppGate()
            }
        }
    }
}

@Composable
private fun LicensedAppGate() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }
    var isAuthBusy by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(Unit) {
        if (Firebase.auth.currentUser == null) {
            isAuthBusy = true
            GoogleAuthHelper.attemptAutoSignIn(context)
            isAuthBusy = false
        }
    }

    val signedInUser = currentUser
    if (signedInUser == null) {
        AuthScreen(
            isLoading = isAuthBusy,
            errorMessage = authError,
            onGoogleSignInClick = {
                scope.launch {
                    isAuthBusy = true
                    authError = null
                    when (val result = GoogleAuthHelper.signInInteractive(context)) {
                        GoogleAuthResult.Success -> Unit
                        GoogleAuthResult.Cancelled -> Unit
                        is GoogleAuthResult.Error -> authError = result.message
                    }
                    isAuthBusy = false
                }
            }
        )
        return
    }

    androidx.compose.runtime.key(signedInUser.uid) {
        val application = context.applicationContext as Application
        val licenseViewModel: LicenseViewModel = viewModel(
            key = signedInUser.uid,
            factory = viewModelFactory {
                initializer {
                    LicenseViewModel(
                        application = application,
                        uid = signedInUser.uid,
                        email = signedInUser.email.orEmpty(),
                        displayName = signedInUser.displayName.orEmpty(),
                        isEmailVerified = signedInUser.isEmailVerified
                    )
                }
            }
        )
        val licenseState by licenseViewModel.uiState.collectAsStateWithLifecycle()

        val handleSignOut: () -> Unit = {
            licenseViewModel.onSignOut()
            scope.launch {
                GoogleAuthHelper.signOut(context)
            }
        }

        if (licenseState.showAdminPanel && licenseState.isAdmin) {
            AdminPanelScreen(
                adminState = licenseState.adminState,
                appUpdateConfig = licenseState.appUpdateConfig,
                onBack = { licenseViewModel.setShowAdminPanel(false) },
                onExtend = licenseViewModel::adminExtend,
                onToggleBlock = licenseViewModel::adminToggleBlock,
                onResetDevice = licenseViewModel::adminResetDevice,
                onUpdateDetails = licenseViewModel::adminUpdateDetails,
                onGenerateCode = licenseViewModel::adminGenerateCode,
                onClearGeneratedCode = licenseViewModel::clearGeneratedCode,
                onPublishUpdate = licenseViewModel::adminPublishUpdate
            )
        } else {
            when (licenseState.accessState) {
                LicenseAccessState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = RoyalBlue,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }

                is LicenseAccessState.Allowed -> {
                    val allowed = licenseState.accessState as LicenseAccessState.Allowed
                    ClinicQueueApp(
                        userScopeKey = licenseState.uid,
                        initialClinicName = allowed.license.clinicName,
                        licenseUiState = licenseState,
                        onSyncClinicName = licenseViewModel::syncClinicNameIfChanged,
                        onRedeemLicenseKey = licenseViewModel::redeemLicenseKey,
                        onClearLicenseMessages = licenseViewModel::clearMessages,
                        onOpenAdminPanel = { licenseViewModel.setShowAdminPanel(true) },
                        onOpenUpdateDialog = licenseViewModel::reopenUpdateDialog,
                        onCheckForUpdates = licenseViewModel::checkForUpdatesNow,
                        onSignOut = handleSignOut
                    )
                }

                else -> {
                    LicenseLockScreen(
                        uiState = licenseState,
                        defaultClinicName = "",
                        onStartTrial = licenseViewModel::startFreeTrial,
                        onRedeemKey = licenseViewModel::redeemLicenseKey,
                        onRefresh = licenseViewModel::refreshLicense,
                        onOpenAdminPanel = { licenseViewModel.setShowAdminPanel(true) },
                        onSignOut = handleSignOut
                    )
                }
            }
        }

        val pendingUpdate = licenseState.availableUpdate
        if (pendingUpdate != null && licenseState.shouldShowUpdateDialog) {
            AppUpdateDialog(
                update = pendingUpdate,
                isAdmin = licenseState.isAdmin,
                onDismiss = licenseViewModel::dismissOptionalUpdate
            )
        }
    }
}

@Composable
fun ClinicQueueApp(
    userScopeKey: String = "default",
    initialClinicName: String = "My Clinic",
    licenseUiState: LicenseUiState? = null,
    onSyncClinicName: ((String) -> Unit)? = null,
    onRedeemLicenseKey: ((String) -> Unit)? = null,
    onClearLicenseMessages: (() -> Unit)? = null,
    onOpenAdminPanel: (() -> Unit)? = null,
    onOpenUpdateDialog: (() -> Unit)? = null,
    onCheckForUpdates: (() -> Unit)? = null,
    onSignOut: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val application = context.applicationContext as Application
    val viewModel: QueueViewModel = viewModel(
        key = "queue_$userScopeKey",
        factory = remember(application, userScopeKey, initialClinicName) {
            QueueViewModelFactory(
                application = application,
                userScopeKey = userScopeKey,
                initialClinicName = initialClinicName
            )
        }
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showTvPairingFromTv by remember { mutableStateOf(false) }

    LaunchedEffect(state.settings.clinicName) {
        onSyncClinicName?.invoke(state.settings.clinicName)
    }

    LaunchedEffect(licenseUiState?.actionMessage, licenseUiState?.actionError) {
        val msg = licenseUiState?.actionError ?: licenseUiState?.actionMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            onClearLicenseMessages?.invoke()
        }
    }

    // Apply landscape + immersive fullscreen when user toggles TV Landscape/Full mode
    DisposableEffect(state.displayMode, state.isTvFullscreen) {
        val win = activity?.window
        if (activity != null && win != null) {
            val controller = WindowCompat.getInsetsController(win, win.decorView)
            if (state.displayMode == DisplayMode.TV_DISPLAY && state.isTvFullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val disposeWin = activity?.window
            if (activity != null && disposeWin != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(disposeWin, disposeWin.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbar()
        }
    }

    if (state.displayMode != DisplayMode.MOBILE_CONTROLLER) {
        BackHandler {
            if (state.isTvFullscreen) {
                viewModel.toggleTvFullscreen()
            } else {
                viewModel.setDisplayMode(DisplayMode.MOBILE_CONTROLLER)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Crossfade(
            targetState = state.displayMode,
            label = "display_mode_crossfade"
        ) { mode ->
            when (mode) {
                DisplayMode.MOBILE_CONTROLLER -> {
                    ControllerHost(
                        state = state,
                        viewModel = viewModel,
                        licenseUiState = licenseUiState,
                        onRedeemLicenseKey = onRedeemLicenseKey,
                        onOpenAdminPanel = onOpenAdminPanel,
                        onOpenUpdateDialog = onOpenUpdateDialog,
                        onCheckForUpdates = onCheckForUpdates,
                        onSignOut = onSignOut
                    )
                }

                DisplayMode.TV_DISPLAY -> {
                    TvDisplayScreen(
                        state = state,
                        onToggleFullscreen = viewModel::toggleTvFullscreen,
                        onOpenTvPairing = { showTvPairingFromTv = true },
                        onBackToController = {
                            if (state.isTvFullscreen) {
                                viewModel.toggleTvFullscreen()
                            }
                            viewModel.setDisplayMode(DisplayMode.MOBILE_CONTROLLER)
                        }
                    )
                }

                DisplayMode.SPLIT_SCREEN -> {
                    SplitDemoView(
                        state = state,
                        viewModel = viewModel,
                        licenseUiState = licenseUiState,
                        onRedeemLicenseKey = onRedeemLicenseKey,
                        onOpenAdminPanel = onOpenAdminPanel,
                        onOpenUpdateDialog = onOpenUpdateDialog,
                        onCheckForUpdates = onCheckForUpdates,
                        onSignOut = onSignOut
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 76.dp, start = 16.dp, end = 16.dp)
        )
    }

    if (showTvPairingFromTv) {
        TvPairingDialog(
            serverStatus = state.lanServerStatus,
            remoteSnapshot = state.remoteTvSnapshot,
            onOpenLocalTv = { viewModel.setDisplayMode(DisplayMode.TV_DISPLAY) },
            onConnectRemoteHost = viewModel::connectRemoteController,
            onDisconnectRemote = viewModel::disconnectRemoteController,
            onDismiss = { showTvPairingFromTv = false }
        )
    }
}

@Composable
private fun ControllerHost(
    state: ClinicQueueUiState,
    viewModel: QueueViewModel,
    licenseUiState: LicenseUiState? = null,
    onRedeemLicenseKey: ((String) -> Unit)? = null,
    onOpenAdminPanel: (() -> Unit)? = null,
    onOpenUpdateDialog: (() -> Unit)? = null,
    onCheckForUpdates: (() -> Unit)? = null,
    onSignOut: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    MobileControllerScreen(
        state = state,
        onSelectTab = viewModel::setControllerTab,
        onCallNext = viewModel::callNext,
        onCallAgain = viewModel::callAgain,
        onMarkDone = viewModel::markDone,
        onMarkNoShow = viewModel::markNoShow,
        onCallSpecificNumber = viewModel::callSpecificNumber,
        onCallTokenById = viewModel::callTokenById,
        onRecallToken = viewModel::recallTokenToQueue,
        onMarkTokenNoShow = viewModel::markTokenNoShow,
        onIssueToken = viewModel::issueNewToken,
        onUpdateTokenPayment = viewModel::updateTokenPayment,
        onAddExpense = viewModel::addExpense,
        onDeleteExpense = viewModel::deleteExpense,
        onSaveDailyClosing = viewModel::saveDailyClosing,
        onDeleteClosing = viewModel::deleteClosing,
        onSavePrescription = viewModel::savePrescription,
        onDeletePrescription = viewModel::deletePrescription,
        onShowMessage = viewModel::showMessage,
        onResetCounter = viewModel::resetDailyCounter,
        onSetActiveDesk = viewModel::setActiveDesk,
        onAddDesk = viewModel::addDesk,
        onUpdateDesk = viewModel::updateDesk,
        onDeleteDesk = viewModel::deleteDesk,
        onUpdateClinicName = viewModel::updateClinicName,
        onUpdateDefaultFees = viewModel::updateDefaultFees,
        onUpdateVoiceLanguage = viewModel::updateVoiceLanguage,
        onUpdateVoiceSpeed = viewModel::updateVoiceSpeed,
        onUpdateChimeEnabled = viewModel::updateChimeEnabled,
        onToggleSpeakOnMobile = viewModel::updateSpeakOnMobileController,
        onToggleDeskFilter = viewModel::toggleFilterByActiveDesk,
        onOpenTvDisplay = { viewModel.setDisplayMode(DisplayMode.TV_DISPLAY) },
        onConnectRemoteHost = viewModel::connectRemoteController,
        onDisconnectRemote = viewModel::disconnectRemoteController,
        onPlayBellPreview = viewModel::playBellPreview,
        onTestAnnouncement = viewModel::testAnnouncement,
        onInstallUrduVoice = { viewModel.openInstallUrduVoice(context) },
        onRefreshCloudSync = viewModel::refreshCloudSync,
        licenseUiState = licenseUiState,
        onRedeemLicenseKey = onRedeemLicenseKey,
        onOpenAdminPanel = onOpenAdminPanel,
        onOpenUpdateDialog = onOpenUpdateDialog,
        onCheckForUpdates = onCheckForUpdates,
        onSignOut = onSignOut,
        modifier = modifier
    )
}

@Composable
private fun SplitDemoView(
    state: ClinicQueueUiState,
    viewModel: QueueViewModel,
    licenseUiState: LicenseUiState? = null,
    onRedeemLicenseKey: ((String) -> Unit)? = null,
    onOpenAdminPanel: (() -> Unit)? = null,
    onOpenUpdateDialog: (() -> Unit)? = null,
    onCheckForUpdates: (() -> Unit)? = null,
    onSignOut: (() -> Unit)? = null
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.NavyDeep)
    ) {
        val isWide = maxWidth >= 700.dp

        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .widthIn(min = 330.dp, max = 420.dp)
                        .weight(0.40f)
                        .fillMaxHeight()
                ) {
                    ControllerHost(
                        state = state,
                        viewModel = viewModel,
                        licenseUiState = licenseUiState,
                        onRedeemLicenseKey = onRedeemLicenseKey,
                        onOpenAdminPanel = onOpenAdminPanel,
                        onOpenUpdateDialog = onOpenUpdateDialog,
                        onCheckForUpdates = onCheckForUpdates,
                        onSignOut = onSignOut
                    )
                }

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .weight(0.60f)
                        .fillMaxHeight()
                ) {
                    TvDisplayScreen(
                        state = state,
                        isCompactSplitPreview = true
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(InkDark)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9.2f)
                            .clip(RoundedCornerShape(18.dp))
                    ) {
                        TvDisplayScreen(
                            state = state,
                            isCompactSplitPreview = true
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = Color.White,
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    ControllerHost(
                        state = state,
                        viewModel = viewModel,
                        licenseUiState = licenseUiState,
                        onRedeemLicenseKey = onRedeemLicenseKey,
                        onOpenAdminPanel = onOpenAdminPanel,
                        onOpenUpdateDialog = onOpenUpdateDialog,
                        onCheckForUpdates = onCheckForUpdates,
                        onSignOut = onSignOut
                    )
                }
            }
        }
    }
}
