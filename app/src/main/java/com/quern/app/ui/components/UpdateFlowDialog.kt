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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.quern.app.R
import com.quern.app.data.update.AvailableUpdate
import com.quern.app.data.update.UpdateDownloadState
import com.quern.app.data.update.UpdateErrorKind
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaRed
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString
import java.util.Locale

/**
 * Shared update progress / permission / error dialog used from both Home and Settings > About.
 * Traps focus inside the dialog window, places initial TV focus on Cancel / Close, and treats
 * BACK identically to Cancel.
 */
@Composable
fun UpdateFlowDialog(
    release: AvailableUpdate,
    downloadState: UpdateDownloadState,
    isTv: Boolean,
    onAllowPermission: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    val showDialog = downloadState is UpdateDownloadState.PermissionRequired ||
        downloadState is UpdateDownloadState.Downloading ||
        downloadState is UpdateDownloadState.Error
    if (!showDialog) return

    val palette = LocalQuernPalette.current
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val cancelFocus = remember { FocusRequester() }
    val stateKey = when (downloadState) {
        is UpdateDownloadState.PermissionRequired -> "perm_${downloadState.settingsUnavailable}"
        is UpdateDownloadState.Downloading -> "downloading"
        is UpdateDownloadState.Error -> "error_${downloadState.kind}"
        else -> ""
    }

    LaunchedEffect(stateKey, isTv) {
        if (!isTv) return@LaunchedEffect
        withFrameNanos { }
        runCatching { cancelFocus.requestFocus() }
    }

    QuernAlertDialog(
        onDismissRequest = onCancel,
        containerColor = palette.surface,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = downloadState !is UpdateDownloadState.Downloading
        ),
        title = {
            val titleText = when (downloadState) {
                is UpdateDownloadState.PermissionRequired -> qString(R.string.update_permission_dialog_title)
                is UpdateDownloadState.Downloading -> qString(R.string.update_dialog_downloading_title, release.version)
                is UpdateDownloadState.Error -> qString(R.string.update_dialog_failed_title, release.version)
                else -> ""
            }
            Text(
                text = titleText,
                color = LumaTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (downloadState) {
                    is UpdateDownloadState.PermissionRequired -> {
                        val bodyRes = if (downloadState.settingsUnavailable) {
                            R.string.update_unknown_sources_blocked
                        } else {
                            R.string.update_permission_dialog_body
                        }
                        Text(
                            text = qString(bodyRes),
                            color = LumaTextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp
                        )
                    }

                    is UpdateDownloadState.Downloading -> {
                        val pct = (downloadState.progress * 100f).toInt().coerceIn(0, 100)
                        val sizeText = if (downloadState.totalBytes > 0L) {
                            "${formatUpdateBytes(downloadState.downloadedBytes)} / ${formatUpdateBytes(downloadState.totalBytes)}"
                        } else {
                            formatUpdateBytes(downloadState.downloadedBytes)
                        }
                        Text(
                            text = qString(R.string.update_downloading, pct, sizeText),
                            color = palette.focusRing,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        LinearProgressIndicator(
                            progress = { downloadState.progress },
                            color = palette.focusRing,
                            trackColor = palette.surfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }

                    is UpdateDownloadState.Error -> {
                        val errRes = when (downloadState.kind) {
                            UpdateErrorKind.DOWNLOAD_FAILED -> R.string.update_download_failed
                            UpdateErrorKind.INSTALLER_UNAVAILABLE -> R.string.update_installer_unavailable
                        }
                        Text(
                            text = qString(errRes),
                            color = LumaRed,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    else -> Unit
                }
            }
        },
        confirmButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val cancelLabel = if (downloadState is UpdateDownloadState.Error) {
                    qString(R.string.update_action_close)
                } else {
                    qString(R.string.update_action_cancel)
                }
                UpdateDialogButton(
                    label = cancelLabel,
                    primary = false,
                    isCompact = isCompact,
                    modifier = Modifier.focusRequester(cancelFocus),
                    onClick = onCancel
                )
                when (downloadState) {
                    is UpdateDownloadState.PermissionRequired -> {
                        if (!downloadState.settingsUnavailable) {
                            UpdateDialogButton(
                                label = qString(R.string.update_action_allow),
                                primary = true,
                                isCompact = isCompact,
                                onClick = onAllowPermission
                            )
                        }
                    }

                    is UpdateDownloadState.Error -> {
                        UpdateDialogButton(
                            label = qString(R.string.update_action_retry),
                            primary = true,
                            isCompact = isCompact,
                            onClick = onRetry
                        )
                    }

                    else -> Unit
                }
            }
        }
    )
}

@Composable
private fun UpdateDialogButton(
    label: String,
    primary: Boolean,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    val heightMod = if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier
    Surface(
        color = when {
            focused -> palette.focusRing
            primary -> palette.accent
            else -> palette.surfaceElevated
        },
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            width = if (focused) 1.5.dp else 1.dp,
            color = if (focused) Color.White else palette.border
        ),
        modifier = modifier
            .then(heightMod)
            .clip(RoundedCornerShape(999.dp))
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Text(
            text = label,
            color = when {
                focused -> Color.Black
                primary -> palette.onAccent
                else -> LumaTextPrimary
            },
            fontSize = 13.sp,
            fontWeight = if (primary || focused) FontWeight.Bold else FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = if (isCompact) 12.dp else 8.dp)
        )
    }
}

private fun formatUpdateBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
