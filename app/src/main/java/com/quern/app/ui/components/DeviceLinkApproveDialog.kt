package com.quern.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.R
import com.quern.app.data.sync.DeviceLinkClient
import com.quern.app.data.sync.DeviceLinkSubmitResult
import com.quern.app.data.sync.PendingDeviceLink
import com.quern.app.data.sync.QuernAccountState
import com.quern.app.data.sync.RelayConsumedStatus
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaRed
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Phone-side one-tap confirmation sheet opened from `quern://link?v=2&...`, the in-app QR scanner,
 * or same-Wi-Fi LAN TV discovery.
 *
 * Shows `"Sign in to <TV name>?"`, a TV icon, `"Only allow this if the TV is in front of you."`,
 * and primary `[Allow]` + `[Cancel]` (no 6-digit code to type). On Allow: seals credentials with
 * v2 ECDH + HKDF-SHA256 + AES-256-GCM, approves via the Supabase relay (works on mobile data) or
 * LAN fallback, and polls `consumed` for ~20 s until the TV finishes signing in.
 */
@Composable
fun DeviceLinkApproveDialog(
    request: PendingDeviceLink,
    accountState: QuernAccountState,
    canApprove: Boolean,
    httpClient: OkHttpClient,
    onApprove: suspend (PendingDeviceLink) -> DeviceLinkSubmitResult,
    onPollConsumed: suspend (String) -> RelayConsumedStatus,
    onOpenAccountSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val scope = rememberCoroutineScope()
    val allowFocus = remember { FocusRequester() }

    var tvName by remember(request.sessionId) { mutableStateOf(request.deviceName) }
    var busy by remember(request.sessionId) { mutableStateOf(false) }
    var waitingForTv by remember(request.sessionId) { mutableStateOf(false) }
    var succeeded by remember(request.sessionId) { mutableStateOf(false) }
    var statusError by remember(request.sessionId) { mutableStateOf<String?>(null) }
    var sessionInactive by remember(request.sessionId) { mutableStateOf(false) }

    val errExpired = qString(R.string.qr_link_approve_expired)
    val errUsed = qString(R.string.qr_link_approve_used)
    val errInactive = qString(R.string.qr_link_approve_inactive)
    val errNoInternet = qString(R.string.qr_link_approve_no_internet)
    val errLanNetwork = qString(R.string.qr_link_approve_network)
    val errTvTimeout = qString(R.string.qr_link_approve_tv_timeout)

    // For LAN fallback requests only, pre-check /api/link/info on Wi-Fi; relay QRs skip LAN entirely
    // so they work seamlessly on mobile data.
    LaunchedEffect(request.sessionId, request.tvOrigin, accountState.isSignedIn, canApprove) {
        if (request.isRelay || !accountState.isSignedIn || !canApprove) return@LaunchedEffect
        val info = DeviceLinkClient.fetchTvInfo(httpClient, request)
        if (info == null) {
            statusError = errLanNetwork
        } else {
            tvName = info.deviceName
            when {
                info.completed -> {
                    sessionInactive = true
                    statusError = errUsed
                }
                !info.active -> {
                    sessionInactive = true
                    statusError = if (info.expiresInSec <= 0L) errExpired else errInactive
                }
            }
        }
    }

    // Focus/primary on Allow when the confirm sheet opens.
    LaunchedEffect(request.sessionId, accountState.isSignedIn, canApprove, succeeded) {
        if (accountState.isSignedIn && canApprove && !succeeded && !sessionInactive) {
            runCatching { allowFocus.requestFocus() }
        }
    }

    QuernAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.surfaceElevated,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (succeeded) Icons.Default.CheckCircle else Icons.Default.Tv,
                    contentDescription = null,
                    tint = if (succeeded) LumaGreen else palette.focusRing,
                    modifier = Modifier.size(26.dp)
                )
                Text(
                    text = qString(R.string.qr_link_approve_title, tvName),
                    color = LumaTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    succeeded -> {
                        Text(
                            text = qString(R.string.qr_link_approve_success),
                            color = LumaGreen,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    !accountState.isSignedIn -> {
                        Text(
                            text = qString(R.string.qr_link_approve_not_signed_in),
                            color = LumaTextSecondary,
                            fontSize = 13.5.sp
                        )
                    }
                    !canApprove -> {
                        Text(
                            text = qString(R.string.qr_link_approve_resign_needed),
                            color = LumaTextSecondary,
                            fontSize = 13.5.sp
                        )
                    }
                    else -> {
                        Surface(
                            color = palette.surface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = qString(R.string.qr_link_approve_account, accountState.email),
                                color = LumaTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }

                        Text(
                            text = qString(R.string.qr_link_approve_warning),
                            color = LumaTextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp
                        )

                        if (waitingForTv) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = palette.focusRing,
                                    strokeWidth = 2.2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = qString(R.string.qr_link_approve_waiting_tv),
                                    color = LumaTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                statusError?.let { err ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = err,
                        color = LumaRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            when {
                succeeded -> {
                    Button(
                        interactionSource = rememberSoundInteractions(),
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(qString(R.string.common_close), fontWeight = FontWeight.Bold)
                    }
                }
                !accountState.isSignedIn || !canApprove -> {
                    Button(
                        interactionSource = rememberSoundInteractions(),
                        onClick = onOpenAccountSettings,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(qString(R.string.qr_link_approve_open_settings), fontWeight = FontWeight.Bold)
                    }
                }
                else -> {
                    Button(
                        interactionSource = rememberSoundInteractions(),
                        enabled = !busy && !sessionInactive,
                        onClick = {
                            if (busy || sessionInactive) return@Button
                            busy = true
                            waitingForTv = false
                            statusError = null
                            scope.launch {
                                val res = onApprove(request)
                                when (res) {
                                    is DeviceLinkSubmitResult.Success -> {
                                        busy = false
                                        succeeded = true
                                    }
                                    is DeviceLinkSubmitResult.ApprovedWaitingTv -> {
                                        waitingForTv = true
                                        var consumed = false
                                        var expired = false
                                        for (attempt in 0 until 20) {
                                            delay(1_000L)
                                            when (onPollConsumed(request.sessionId)) {
                                                RelayConsumedStatus.CONSUMED -> {
                                                    consumed = true
                                                    break
                                                }
                                                RelayConsumedStatus.EXPIRED -> {
                                                    expired = true
                                                    break
                                                }
                                                RelayConsumedStatus.PENDING,
                                                RelayConsumedStatus.NETWORK_ERROR -> Unit
                                            }
                                        }
                                        waitingForTv = false
                                        busy = false
                                        when {
                                            consumed -> succeeded = true
                                            expired -> {
                                                sessionInactive = true
                                                statusError = errExpired
                                            }
                                            else -> {
                                                sessionInactive = true
                                                statusError = errTvTimeout
                                            }
                                        }
                                    }
                                    DeviceLinkSubmitResult.Expired -> {
                                        busy = false
                                        sessionInactive = true
                                        statusError = errExpired
                                    }
                                    DeviceLinkSubmitResult.AlreadyUsed -> {
                                        busy = false
                                        sessionInactive = true
                                        statusError = errUsed
                                    }
                                    DeviceLinkSubmitResult.Inactive -> {
                                        busy = false
                                        sessionInactive = true
                                        statusError = errInactive
                                    }
                                    DeviceLinkSubmitResult.NoInternet -> {
                                        busy = false
                                        statusError = if (request.isRelay) errNoInternet else errLanNetwork
                                    }
                                    is DeviceLinkSubmitResult.Failed -> {
                                        busy = false
                                        statusError = when (res.detail) {
                                            "network" -> if (request.isRelay) errNoInternet else errLanNetwork
                                            else -> res.detail
                                        }
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier
                            .focusRequester(allowFocus)
                            .heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = if (busy) qString(R.string.qr_link_approve_sending) else qString(R.string.qr_link_approve_allow),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        },
        dismissButton = {
            if (!succeeded) {
                TextButton(
                    interactionSource = rememberSoundInteractions(),
                    enabled = !busy,
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(qString(R.string.common_cancel), color = LumaTextSecondary)
                }
            }
        }
    )
}
