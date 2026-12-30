package com.quern.app.ui.screens

import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.quern.app.ui.components.QuernFocusTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.R
import com.quern.app.data.companion.DeviceLinkSessionState
import com.quern.app.data.sync.AccountCrypto
import com.quern.app.data.sync.AccountError
import com.quern.app.data.sync.AccountUiMessage
import com.quern.app.data.sync.DeviceLinkSubmitResult
import com.quern.app.data.sync.PendingDeviceLink
import com.quern.app.data.sync.QuernAccountState
import com.quern.app.data.sync.RelayConsumedStatus
import com.quern.app.data.sync.FreshStartOffer
import com.quern.app.data.sync.SyncStatus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.quern.app.ui.DialogFocusReturnEffect
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.PhoneLinkTvDialog
import com.quern.app.ui.components.QrCodeCard
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.QuernAlertDialog as AlertDialog
import com.quern.app.ui.components.isTvHardware
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaRed
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.util.Locale

/** Everything the account card needs, bundled so it can pass through the settings layers. */
class AccountUi(
    val state: QuernAccountState,
    val busy: Boolean,
    val message: AccountUiMessage?,
    val onSignIn: (email: String, password: String) -> Unit,
    val onSignUp: (email: String, password: String) -> Unit,
    val onResend: (email: String) -> Unit,
    val onSignOut: (discardUnsynced: Boolean) -> Unit,
    val onDelete: () -> Unit,
    val sync: SyncStatus = SyncStatus(),
    val onSyncNow: () -> Unit = {},
    val onStartFresh: (FreshStartOffer) -> Unit = {},
    val deviceLink: DeviceLinkSessionState = DeviceLinkSessionState(),
    val deviceLinkUrl: () -> String = { "" },
    val onStartDeviceLink: (deviceName: String) -> Unit = {},
    val onStopDeviceLink: () -> Unit = {},
    val onRefreshDeviceLink: (deviceName: String) -> Unit = {},
    val canApproveLink: Boolean = false,
    val httpClient: OkHttpClient? = null,
    val onApproveDeviceLink: suspend (PendingDeviceLink) -> DeviceLinkSubmitResult = { _ ->
        DeviceLinkSubmitResult.Failed("Unavailable")
    },
    val onPollDeviceLinkConsumed: suspend (String) -> RelayConsumedStatus = { _ ->
        RelayConsumedStatus.EXPIRED
    },
    val pendingLinkTvName: String? = null,
    val onCancelPendingLink: () -> Unit = {}
)

@Composable
private fun syncStatusText(sync: SyncStatus): String = when {
    sync.running -> qString(R.string.qa_sync_running)
    sync.freshStart != null -> qString(R.string.qa_previous_password)
    sync.keyMismatch -> qString(R.string.qa_sync_key_mismatch)
    sync.lastError != null -> qString(R.string.qa_sync_failed)
    sync.lastSyncAt > 0L && System.currentTimeMillis() - sync.lastSyncAt < DateUtils.MINUTE_IN_MILLIS ->
        qString(R.string.qa_sync_just_now)
    sync.lastSyncAt > 0L -> qString(
        R.string.qa_sync_last,
        DateUtils.getRelativeTimeSpanString(sync.lastSyncAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    )
    else -> qString(R.string.qa_sync_never)
}

@Composable
private fun accountMessageText(
    message: AccountUiMessage,
    state: QuernAccountState,
    isTvDevice: Boolean
): String = when (message) {
    AccountUiMessage.SignedIn -> qString(
        if (isTvDevice) R.string.qa_msg_signed_in else R.string.qa_msg_signed_in_phone
    )
    AccountUiMessage.SignedUp ->
        if (state.isSignedIn) qString(R.string.qa_msg_signed_up) else qString(R.string.qa_msg_signed_up_confirm)
    AccountUiMessage.ConfirmationResent -> qString(R.string.qa_msg_resent)
    AccountUiMessage.SavingBeforeSignOut -> qString(R.string.qa_saving_before_sign_out)
    AccountUiMessage.SignOutSaveFailed -> qString(R.string.qa_sign_out_save_failed)
    AccountUiMessage.SignedOut -> qString(R.string.qa_msg_signed_out)
    AccountUiMessage.Deleted -> qString(R.string.qa_msg_deleted)
    is AccountUiMessage.Failed -> when (message.reason) {
        AccountError.INVALID_EMAIL -> qString(R.string.qa_err_invalid_email)
        AccountError.WEAK_PASSWORD -> qString(R.string.qa_err_weak_password, AccountCrypto.MIN_PASSWORD_LENGTH)
        AccountError.WRONG_CREDENTIALS -> qString(R.string.qa_err_wrong)
        AccountError.EMAIL_NOT_CONFIRMED -> qString(R.string.qa_err_not_confirmed)
        AccountError.RATE_LIMITED -> qString(R.string.qa_err_rate)
        AccountError.NETWORK -> qString(
            if (isTvDevice) R.string.qa_err_network else R.string.qa_err_network_phone
        )
        AccountError.SERVER -> qString(R.string.qa_err_server)
    }
}

/** Quern account on Shadow Studio's server: QR sign-in on TV, sign up / sign in / sign out / delete. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuernAccountCard(account: AccountUi, onFullBackup: () -> Unit) {
    val palette = LocalQuernPalette.current
    val isTvDevice = isTvHardware(LocalContext.current)
    val state = account.state
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.focusRing,
        // Theme borders can be transparent; input fields always need a visible outline.
        unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
        focusedLabelColor = palette.focusRing,
        unfocusedLabelColor = LumaTextSecondary,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White
    )
    var email by remember(state.email, state.awaitingEmailConfirmation) {
        mutableStateOf(state.awaitingEmailConfirmation ?: state.email)
    }
    var password by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val signOutBtnFocus = remember { FocusRequester() }
    val deleteBtnFocus = remember { FocusRequester() }
    val isTvLayout = LocalQuernLayout.current == QuernLayoutClass.TV
    var showPhoneEmailHelp by remember { mutableStateOf(false) }
    var showLinkTvDialog by remember { mutableStateOf(false) }
    var dismissedSaveWarning by remember(account.message) { mutableStateOf(false) }
    val saveFailed = account.message == AccountUiMessage.SignOutSaveFailed && !dismissedSaveWarning
    DialogFocusReturnEffect(isOpen = confirmSignOut || saveFailed, isTv = isTvLayout, openerFocus = signOutBtnFocus)
    DialogFocusReturnEffect(isOpen = confirmDelete, isTv = isTvLayout, openerFocus = deleteBtnFocus)

    SettingSectionCard(title = qString(R.string.qa_title)) {
        if (state.isSignedIn) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(LumaGreen.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.CloudDone, null, tint = LumaGreen, modifier = Modifier.size(26.dp))
                Column {
                    Text(
                        qString(R.string.qa_signed_in_as, state.email),
                        color = LumaTextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        qString(if (isTvDevice) R.string.qa_signed_in_desc else R.string.qa_signed_in_desc_phone),
                        color = LumaTextSecondary,
                        fontSize = 12.sp
                    )
                    Text(
                        syncStatusText(account.sync),
                        color = if (account.sync.keyMismatch || account.sync.lastError != null) LumaRed else LumaTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            if (account.sync.keyMismatch) {
                var entering by remember(state.sessionGeneration) { mutableStateOf(false) }
                var newPassword by remember { mutableStateOf("") }
                if (!entering) {
                    account.sync.freshStart?.takeIf { it.generation == state.sessionGeneration }?.let { offer ->
                        var confirming by remember(offer) { mutableStateOf(false) }
                        val opener = remember { FocusRequester() }
                        DialogFocusReturnEffect(isOpen = confirming, isTv = isTvLayout, openerFocus = opener)
                        DestructiveSettingsPill(
                            label = qString(R.string.qa_start_fresh),
                            modifier = Modifier.focusRequester(opener)
                        ) {
                            if (!account.busy && !account.sync.running) confirming = true
                        }
                        if (confirming) {
                            val cancel = remember { FocusRequester() }
                            AlertDialog(
                                onDismissRequest = { confirming = false },
                                containerColor = palette.surfaceElevated,
                                title = { Text(qString(R.string.qa_start_fresh), color = Color.White) },
                                text = { Text(qString(R.string.qa_start_fresh_warning), color = LumaTextSecondary) },
                                confirmButton = {
                                    DestructiveSettingsPill(label = qString(R.string.qa_start_fresh)) {
                                        confirming = false
                                        if (!account.busy && !account.sync.running) account.onStartFresh(offer)
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { confirming = false }, modifier = Modifier.focusRequester(cancel)) {
                                        Text(qString(R.string.common_cancel), color = LumaTextSecondary)
                                    }
                                    LaunchedEffect(Unit) {
                                        withFrameNanos { }
                                        cancel.requestFocus()
                                    }
                                }
                            )
                        }
                    }
                    SelectablePillOption(qString(R.string.qa_enter_new_password), selected = false) {
                        if (!account.busy) entering = true
                    }
                } else {
                    if (isTvDevice) {
                        TvDeviceLinkQrPanel(account)
                    } else {
                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = { newPassword = it },
                            label = { Text(qString(R.string.qa_enter_new_password)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SelectablePillOption(qString(R.string.qa_sign_in), selected = true) {
                            if (!account.busy) {
                                account.onSignIn(state.email, newPassword)
                                newPassword = ""
                            }
                        }
                    }
                    TextButton(enabled = !account.busy, onClick = {
                        entering = false
                        newPassword = ""
                    }) { Text(qString(R.string.common_cancel)) }
                }
            }
            Spacer(Modifier.height(14.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SelectablePillOption(label = qString(R.string.qa_sync_now), selected = true, modifier = Modifier.settingsPaneEntry()) {
                    if (!account.sync.running) account.onSyncNow()
                }
                if (!isTvDevice && account.httpClient != null) {
                    SelectablePillOption(label = qString(R.string.qa_link_tv_btn), selected = false) {
                        if (!account.busy) showLinkTvDialog = true
                    }
                }
                DestructiveSettingsPill(
                    label = qString(R.string.qa_sign_out),
                    modifier = Modifier.focusRequester(signOutBtnFocus)
                ) {
                    if (!account.busy) confirmSignOut = true
                }
                DestructiveSettingsPill(
                    label = qString(R.string.qa_delete),
                    modifier = Modifier.focusRequester(deleteBtnFocus)
                ) {
                    if (!account.busy) confirmDelete = true
                }
            }
        } else {
            Text(
                qString(if (isTvDevice) R.string.qa_desc_signed_out else R.string.qa_desc_signed_out_phone),
                color = LumaTextSecondary,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(qString(R.string.qa_privacy_note), color = LumaTextSecondary, fontSize = 12.sp)

            if (isTvDevice) {
                Spacer(Modifier.height(12.dp))
                TvDeviceLinkQrPanel(account = account)
                Spacer(Modifier.height(10.dp))
                TextButton(modifier = Modifier.settingsPaneEntry(), onClick = { showPhoneEmailHelp = !showPhoneEmailHelp }) {
                    Text(qString(R.string.qa_phone_email_link), color = palette.focusRing, fontSize = 13.sp)
                }
                if (showPhoneEmailHelp) {
                    HelpTextLine(qString(R.string.qa_phone_email_help))
                }
            }

            if (!isTvDevice) {
                account.pendingLinkTvName?.takeIf { it.isNotBlank() }?.let { pendingTv ->
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        color = palette.focusRing.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, palette.focusRing.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = qString(R.string.qr_link_sign_in_first_banner, pendingTv),
                                color = LumaTextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = account.onCancelPendingLink) {
                                Text(qString(R.string.common_cancel), color = palette.focusRing, fontSize = 12.sp)
                            }
                        }
                    }
                }
                state.awaitingEmailConfirmation?.let { pending ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        qString(R.string.qa_awaiting, pending),
                        color = palette.focusRing,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(qString(R.string.qa_email)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().settingsPaneEntry()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(qString(R.string.qa_password, AccountCrypto.MIN_PASSWORD_LENGTH)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SelectablePillOption(label = qString(R.string.qa_sign_in), selected = true) {
                        if (!account.busy) account.onSignIn(email, password)
                    }
                    SelectablePillOption(label = qString(R.string.qa_create), selected = false) {
                        if (!account.busy) account.onSignUp(email, password)
                    }
                    if (state.awaitingEmailConfirmation != null) {
                        SelectablePillOption(label = qString(R.string.qa_resend), selected = false) {
                            if (!account.busy) account.onResend(email)
                        }
                    }
                }
            }
        }

        val message = account.message
        when {
            account.busy -> {
                Spacer(Modifier.height(10.dp))
                Text(
                    if (message == AccountUiMessage.SavingBeforeSignOut)
                        qString(R.string.qa_saving_before_sign_out) else qString(R.string.qa_working),
                    color = LumaTextSecondary,
                    fontSize = 13.sp
                )
            }
            message != null && message != AccountUiMessage.SignOutSaveFailed -> {
                Spacer(Modifier.height(10.dp))
                Text(
                    accountMessageText(message, state, isTvDevice),
                    color = if (message is AccountUiMessage.Failed) Color(0xFFFF8A80) else LumaGreen,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (showLinkTvDialog && !isTvDevice && account.httpClient != null) {
        PhoneLinkTvDialog(
            accountState = state,
            canApprove = account.canApproveLink,
            httpClient = account.httpClient,
            onApprove = account.onApproveDeviceLink,
            onPollConsumed = account.onPollDeviceLinkConsumed,
            onDismiss = { showLinkTvDialog = false }
        )
    }

    if (confirmSignOut || saveFailed) {
        val mismatch = account.sync.keyMismatch
        val cancelFocus = remember { FocusRequester() }
        val dismiss = {
            confirmSignOut = false
            dismissedSaveWarning = true
        }
        AlertDialog(
            onDismissRequest = dismiss,
            containerColor = palette.surfaceElevated,
            title = { Text(qString(R.string.qa_sign_out), color = Color.White) },
            text = {
                Text(
                    qString(when {
                        mismatch -> R.string.qa_private_loss
                        saveFailed -> R.string.qa_sign_out_save_failed
                        isTvDevice -> R.string.qa_sign_out_tv_confirm_body
                        else -> R.string.qa_sign_out_confirm_body
                    }),
                    color = LumaTextSecondary
                )
            },
            confirmButton = {
                SelectablePillOption(
                    label = qString(if (saveFailed || mismatch) R.string.qa_sign_out_anyway else R.string.qa_sign_out),
                    selected = false
                ) {
                    dismiss()
                    account.onSignOut(saveFailed || mismatch)
                }
            },
            dismissButton = {
                if (mismatch) {
                    TextButton(onClick = { dismiss(); onFullBackup() }) { Text(qString(R.string.backup_full)) }
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        cancelFocus.requestFocus()
                    }
                }
                SelectablePillOption(label = qString(R.string.common_cancel), selected = false,
                    modifier = Modifier.focusRequester(cancelFocus)) { dismiss() }
            }
        )
    }

    if (confirmDelete) {
        val cancelDeleteFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { cancelDeleteFocus.requestFocus() }
        }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = palette.surfaceElevated,
            title = { Text(qString(R.string.qa_delete_confirm_title), color = Color.White, fontWeight = FontWeight.Bold) },
            text = { Text(qString(R.string.qa_delete_confirm_body), color = LumaTextSecondary, fontSize = 13.sp) },
            confirmButton = {
                SelectablePillOption(label = qString(R.string.qa_delete_confirm_btn), selected = false) {
                    confirmDelete = false
                    account.onDelete()
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDelete = false },
                    modifier = Modifier.focusRequester(cancelDeleteFocus)
                ) {
                    Text(qString(R.string.common_cancel), color = LumaTextSecondary)
                }
            }
        )
    }
}

/**
 * TV-only one-scan QR sign-in panel (Home empty state and Settings → Accounts & Sync):
 * - Creates a 5-minute single-use relay session + ephemeral EC P-256 key pair while visible and
 *   in the foreground (stops polling and wipes keys immediately on dispose or ON_STOP/background).
 * - Encodes `quern://link?v=2&s=<sessionId>&pk=<tvPublicKey>&n=<tvName>` (zero secrets, no 6-digit code).
 * - Polls `quern_link_poll` every 2 s and auto-refreshes every 5 minutes.
 */
@Composable
internal fun TvDeviceLinkQrPanel(
    account: AccountUi,
    titleRes: Int = R.string.qr_link_title,
    stepsRes: Int = R.string.qr_link_steps,
    refreshRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    if (!isTvHardware(context)) return
    val palette = LocalQuernPalette.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val link = account.deviceLink
    val tvDeviceName = remember {
        runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: Build.MODEL.orEmpty().ifBlank { "Quern TV" }
    }

    // Bind strictly while visible AND foregrounded (ON_START -> start; ON_STOP or dispose -> stop polling & wipe key).
    DisposableEffect(lifecycleOwner, tvDeviceName) {
        var bound = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (!bound) {
                        bound = true
                        account.onStartDeviceLink(tvDeviceName)
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (bound) {
                        bound = false
                        account.onStopDeviceLink()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (bound) {
                bound = false
                account.onStopDeviceLink()
            }
        }
    }

    var nowMs by remember(link.sessionId, link.expiresAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(link.sessionId, link.expiresAtMs, link.isActive, link.isCompleted) {
        if (!link.isActive || link.isCompleted || link.expiresAtMs <= 0L) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= link.expiresAtMs) break
            delay(1000L)
        }
        // Automatically rotate expired QR after 5 minutes so the QR on screen always works.
        account.onRefreshDeviceLink(tvDeviceName)
    }

    val isExpired = link.isExpired(nowMs)
    val remainingSec = link.remainingSeconds(nowMs)
    val countdown = String.format(Locale.US, "%02d:%02d", remainingSec / 60, remainingSec % 60)
    val qrUrl = remember(link.sessionId, link.publicKeyB64, link.isActive) { account.deviceLinkUrl() }
    val dimmed = isExpired || !link.isActive

    val statusColor = when {
        link.isSignedIn || link.isSigningIn -> LumaGreen
        isExpired -> LumaRed
        else -> palette.focusRing
    }
    val statusText = when {
        link.isSignedIn -> qString(R.string.qr_link_signed_in)
        link.isSigningIn -> qString(R.string.qr_link_signing_in)
        isExpired -> qString(R.string.qr_link_expired)
        else -> qString(R.string.qr_link_waiting, countdown)
    }

    Surface(
        color = palette.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.2.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: big, high-contrast QR code (holds ONLY v=2, sessionId, public key, and TV name)
            Box(contentAlignment = Alignment.Center) {
                if (qrUrl.isNotBlank()) {
                    QrCodeCard(
                        content = qrUrl,
                        size = 196.dp,
                        modifier = Modifier.alpha(if (dimmed) 0.25f else 1f)
                    )
                }
            }

            // Right: title + live status + one short instruction line + Refresh button
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(Icons.Default.QrCode2, null, tint = palette.focusRing, modifier = Modifier.size(20.dp))
                        Text(
                            text = qString(titleRes),
                            color = LumaTextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Surface(
                        color = statusColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.65f))
                    ) {
                        Text(
                            text = statusText,
                            color = statusColor,
                            softWrap = false,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = qString(stepsRes),
                    color = LumaTextSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )

                link.lastError?.let { err ->
                    Text(
                        text = err,
                        color = Color(0xFFFF8A80),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                var refreshFocused by remember { mutableStateOf(false) }
                Surface(
                    color = if (refreshFocused || isExpired) palette.accent else palette.surfaceElevated,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(
                        width = if (refreshFocused) 2.5.dp else 1.dp,
                        color = if (refreshFocused) palette.focusRing else palette.border
                    ),
                    modifier = (refreshRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                        .clip(RoundedCornerShape(999.dp))
                        .tvClickable(
                            onFocusChangedState = { refreshFocused = it },
                            onClick = { account.onRefreshDeviceLink(tvDeviceName) }
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val fg = if (refreshFocused || isExpired) palette.onAccent else LumaTextPrimary
                        Icon(Icons.Default.Refresh, null, tint = fg, modifier = Modifier.size(14.dp))
                        Text(
                            text = qString(R.string.qr_link_refresh),
                            color = fg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
