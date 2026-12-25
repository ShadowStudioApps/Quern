package com.quern.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.R
import com.quern.app.data.companion.CompanionAction
import com.quern.app.data.companion.CompanionApprovalRequest
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString

/** Asks on the TV before a paired browser changes or reads data. Focus starts on Cancel. */
@Composable
fun CompanionApprovalDialog(
    request: CompanionApprovalRequest,
    onAnswer: (Long, Boolean) -> Unit
) {
    key(request.id) {
        val palette = LocalQuernPalette.current
        val cancelFocus = remember { FocusRequester() }
        val action = when (request.action) {
            CompanionAction.BACKUP_DOWNLOAD -> R.string.companion_confirm_backup_download
            CompanionAction.BACKUP_MERGE -> R.string.companion_confirm_backup_merge
            CompanionAction.BACKUP_REPLACE -> R.string.companion_confirm_backup_replace
            CompanionAction.ADDON_INSTALL -> R.string.companion_confirm_addon_install
            CompanionAction.ADDON_REMOVE -> R.string.companion_confirm_addon_remove
            CompanionAction.JSON_IMPORT -> R.string.companion_confirm_json_import
            CompanionAction.SYNC_IMPORT -> R.string.companion_confirm_sync_import
            CompanionAction.SYNC_EXPORT -> R.string.companion_confirm_sync_export
            CompanionAction.SERVER_REMOVE -> R.string.companion_confirm_server_remove
        }
        QuernAlertDialog(
            onDismissRequest = { onAnswer(request.id, false) },
            containerColor = palette.surfaceElevated,
            title = {
                Text(
                    text = qString(R.string.companion_confirm_title),
                    color = LumaTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(qString(action), color = LumaTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    if (request.target.isNotBlank()) {
                        Text(request.target, color = LumaTextPrimary, fontSize = 13.sp)
                    }
                    Text(qString(R.string.companion_confirm_from, request.ip), color = LumaTextSecondary, fontSize = 12.sp)
                    Text(qString(R.string.companion_confirm_hint), color = LumaTextSecondary, fontSize = 12.sp)
                }
            },
            confirmButton = {
                ApprovalButton(qString(R.string.companion_confirm_allow)) { onAnswer(request.id, true) }
            },
            dismissButton = {
                // Inside the dialog window, so focus is requested once that window has it.
                val windowFocused = LocalWindowInfo.current.isWindowFocused
                LaunchedEffect(windowFocused) {
                    withFrameNanos { }
                    withFrameNanos { }
                    runCatching { cancelFocus.requestFocus() }
                }
                ApprovalButton(qString(R.string.common_cancel), Modifier.focusRequester(cancelFocus)) {
                    onAnswer(request.id, false)
                }
            }
        )
    }
}

@Composable
private fun ApprovalButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) palette.accent else palette.surface,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) palette.focusRing else palette.border),
        modifier = modifier
            .sizeIn(minHeight = if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) 48.dp else 0.dp)
            .clip(RoundedCornerShape(999.dp))
            .tvClickable(onFocusChangedState = { focused = it }, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(label, color = if (focused) palette.onAccent else LumaTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}
