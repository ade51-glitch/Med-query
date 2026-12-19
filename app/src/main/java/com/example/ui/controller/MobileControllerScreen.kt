package com.example.ui.controller

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ControllerTab
import com.example.data.model.DeskRoom
import com.example.data.model.ExpenseCategory
import com.example.data.model.IssueTokenRequest
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentUpdateRequest
import com.example.data.model.PrescriptionItem
import com.example.data.model.ServiceCategory
import com.example.data.model.VoiceLanguage
import com.example.ui.components.DeskPickerBottomSheet
import com.example.ui.components.TvPairingDialog
import com.example.ui.theme.ClinicalCanvas
import com.example.ui.theme.ClinicalSurface
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueSoft
import com.example.ui.theme.SlateMuted
import com.example.ui.viewmodel.ClinicQueueUiState
import com.example.ui.viewmodel.LicenseUiState

@Composable
fun MobileControllerScreen(
    state: ClinicQueueUiState,
    onSelectTab: (ControllerTab) -> Unit,
    onCallNext: () -> Unit,
    onCallAgain: () -> Unit,
    onMarkDone: () -> Unit,
    onMarkNoShow: () -> Unit,
    onCallSpecificNumber: (String) -> Unit,
    onCallTokenById: (Long) -> Unit,
    onRecallToken: (Long) -> Unit,
    onMarkTokenNoShow: (Long) -> Unit,
    onIssueToken: (IssueTokenRequest) -> Unit,
    onUpdateTokenPayment: (PaymentUpdateRequest) -> Unit,
    onAddExpense: (String, ExpenseCategory, Int, PaymentMethod, String) -> Unit = { _, _, _, _, _ -> },
    onDeleteExpense: (Long) -> Unit = {},
    onSaveDailyClosing: (String, Int, Int, String) -> Unit = { _, _, _, _ -> },
    onDeleteClosing: (String) -> Unit = {},
    onSavePrescription: (PrescriptionItem, (PrescriptionItem) -> Unit) -> Unit = { _, _ -> },
    onDeletePrescription: (Long) -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    onResetCounter: (Boolean) -> Unit,
    onSetActiveDesk: (Long) -> Unit,
    onAddDesk: (String, String, ServiceCategory, Int?, Int?) -> Unit,
    onUpdateDesk: (DeskRoom) -> Unit,
    onDeleteDesk: (Long) -> Unit,
    onUpdateClinicName: (String) -> Unit,
    onUpdateDefaultFees: (Int, Int, Int) -> Unit,
    onUpdateVoiceLanguage: (VoiceLanguage) -> Unit,
    onUpdateVoiceSpeed: (Float) -> Unit,
    onUpdateChimeEnabled: (Boolean) -> Unit,
    onToggleSpeakOnMobile: (Boolean) -> Unit,
    onToggleDeskFilter: () -> Unit,
    onOpenTvDisplay: () -> Unit,
    onConnectRemoteHost: (String) -> Unit,
    onDisconnectRemote: () -> Unit,
    onPlayBellPreview: () -> Unit,
    onTestAnnouncement: () -> Unit,
    onInstallUrduVoice: () -> Unit,
    onRefreshCloudSync: () -> Unit = {},
    licenseUiState: LicenseUiState? = null,
    onRedeemLicenseKey: ((String) -> Unit)? = null,
    onOpenAdminPanel: (() -> Unit)? = null,
    onOpenUpdateDialog: (() -> Unit)? = null,
    onCheckForUpdates: (() -> Unit)? = null,
    onSignOut: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showDeskPicker by remember { mutableStateOf(false) }
    var showTvPairing by remember { mutableStateOf(false) }

    if (state.currentTab != ControllerTab.CALL) {
        BackHandler {
            onSelectTab(ControllerTab.CALL)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ClinicalCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(
                containerColor = ClinicalSurface,
                tonalElevation = 4.dp,
                windowInsets = WindowInsets.navigationBars
            ) {
                ControllerTab.entries.forEach { tab ->
                    val selected = state.currentTab == tab
                    val icon = when (tab) {
                        ControllerTab.TOKENS -> if (selected) Icons.Rounded.ConfirmationNumber else Icons.Outlined.ConfirmationNumber
                        ControllerTab.CALL -> if (selected) Icons.Rounded.Campaign else Icons.Outlined.Campaign
                        ControllerTab.QUEUE -> if (selected) Icons.Rounded.FormatListNumbered else Icons.Outlined.FormatListNumbered
                        ControllerTab.ACCOUNTS -> if (selected) Icons.Rounded.AccountBalanceWallet else Icons.Outlined.AccountBalanceWallet
                        ControllerTab.MORE -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
                    }
                    NavigationBarItem(
                        selected = selected,
                        onClick = { onSelectTab(tab) },
                        icon = {
                            Icon(
                                imageVector = icon,
                                contentDescription = tab.label
                            )
                        },
                        label = {
                            Text(
                                text = tab.label,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = RoyalBlue,
                            selectedTextColor = RoyalBlue,
                            indicatorColor = RoyalBlueSoft,
                            unselectedIconColor = SlateMuted,
                            unselectedTextColor = SlateMuted
                        ),
                        modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            Crossfade(targetState = state.currentTab, label = "controller_tab_crossfade") { tab ->
                when (tab) {
                    ControllerTab.CALL -> CallTabScreen(
                        state = state,
                        onCallNext = onCallNext,
                        onCallAgain = onCallAgain,
                        onMarkDone = onMarkDone,
                        onMarkNoShow = onMarkNoShow,
                        onCallSpecificNumber = onCallSpecificNumber,
                        onCallWaitingToken = onCallTokenById,
                        onToggleSpeakOnMobile = onToggleSpeakOnMobile,
                        onToggleDeskFilter = onToggleDeskFilter,
                        onOpenTvDisplay = onOpenTvDisplay,
                        onOpenTvPairing = { showTvPairing = true },
                        onOpenDeskPicker = { showDeskPicker = true },
                        onBellClick = onPlayBellPreview,
                        onRetryCloudSync = onRefreshCloudSync,
                        onSavePrescription = onSavePrescription,
                        onDeletePrescription = onDeletePrescription,
                        onShowMessage = onShowMessage
                    )

                    ControllerTab.TOKENS -> TokensTabScreen(
                        state = state,
                        onIssueToken = onIssueToken,
                        onCallToken = onCallTokenById,
                        onResetCounter = onResetCounter
                    )

                    ControllerTab.QUEUE -> QueueTabScreen(
                        state = state,
                        onCallToken = onCallTokenById,
                        onMarkTokenNoShow = onMarkTokenNoShow,
                        onRecallToken = onRecallToken,
                        onUpdateTokenPayment = onUpdateTokenPayment
                    )

                    ControllerTab.ACCOUNTS -> AccountsTabScreen(
                        state = state,
                        onUpdateTokenPayment = onUpdateTokenPayment,
                        onAddExpense = onAddExpense,
                        onDeleteExpense = onDeleteExpense,
                        onSaveDailyClosing = onSaveDailyClosing,
                        onDeleteClosing = onDeleteClosing,
                        onShowMessage = onShowMessage
                    )

                    ControllerTab.MORE -> MoreTabScreen(
                        state = state,
                        onUpdateClinicName = onUpdateClinicName,
                        onUpdateDefaultFees = onUpdateDefaultFees,
                        onSetActiveDesk = onSetActiveDesk,
                        onAddDesk = onAddDesk,
                        onUpdateDesk = onUpdateDesk,
                        onDeleteDesk = onDeleteDesk,
                        onUpdateVoiceLanguage = onUpdateVoiceLanguage,
                        onUpdateVoiceSpeed = onUpdateVoiceSpeed,
                        onUpdateChimeEnabled = onUpdateChimeEnabled,
                        onOpenTvPairing = { showTvPairing = true },
                        onTestAnnouncement = onTestAnnouncement,
                        onInstallUrduVoice = onInstallUrduVoice,
                        onRefreshCloudSync = onRefreshCloudSync,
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

    if (showDeskPicker) {
        DeskPickerBottomSheet(
            desks = state.desks,
            activeDeskId = state.activeDesk.id,
            onSelectDesk = onSetActiveDesk,
            onAddDesk = { name, urduName, category -> onAddDesk(name, urduName, category, null, null) },
            onDismiss = { showDeskPicker = false }
        )
    }

    if (showTvPairing) {
        TvPairingDialog(
            serverStatus = state.lanServerStatus,
            remoteSnapshot = state.remoteTvSnapshot,
            onOpenLocalTv = onOpenTvDisplay,
            onConnectRemoteHost = onConnectRemoteHost,
            onDisconnectRemote = onDisconnectRemote,
            onDismiss = { showTvPairing = false }
        )
    }
}
