package com.quern.app.ui.components

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.R
import com.quern.app.data.companion.CompanionSessionState
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString
import kotlinx.coroutines.launch

/**
 * Displays the sanitized plain-text diagnostic report.
 * - On phone/tablet (!isTvHardware): exports via Android share sheet.
 * - On TV hardware (isTvHardware): offers the phone companion QR/URL to download the report.
 */
@Composable
fun DiagnosticReportDialog(
    reportText: String,
    isTv: Boolean,
    diagnosticsCompanionUrl: String,
    companionSession: CompanionSessionState,
    onRefreshCompanionSession: () -> Unit,
    onBindCompanionServer: () -> Unit,
    onUnbindCompanionServer: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalQuernPalette.current
    val isTvHw = remember(context) { isTvHardware(context) }
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val lines = remember(reportText) { reportText.lines() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val primaryFocus = remember { FocusRequester() }
    var showCompanionQr by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (isTv) {
            withFrameNanos { }
            runCatching { primaryFocus.requestFocus() }
        }
    }

    val handleScrollKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { event ->
        if (!(isTvHw && showCompanionQr) && event.type == KeyEventType.KeyDown) {
            when (event.key) {
                Key.DirectionDown -> {
                    scope.launch { listState.animateScrollBy(220f) }
                    true
                }
                Key.DirectionUp -> {
                    scope.launch { listState.animateScrollBy(-220f) }
                    true
                }
                else -> false
            }
        } else {
            false
        }
    }

    QuernAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        modifier = Modifier.onPreviewKeyEvent(handleScrollKey),
        title = {
            Text(
                text = qString(R.string.diagnostic_report_title),
                color = LumaTextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = qString(R.string.diagnostic_report_privacy_note),
                    color = LumaTextSecondary,
                    fontSize = 11.5.sp
                )
                if (isTvHw && showCompanionQr) {
                    QuernCompanionSignInCard(
                        url = diagnosticsCompanionUrl,
                        session = companionSession,
                        onRefreshSession = onRefreshCompanionSession,
                        onBindServer = onBindCompanionServer,
                        onUnbindServer = onUnbindCompanionServer,
                        compactVertical = true,
                        titleRes = R.string.diagnostic_report_companion_title
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isCompact) 320.dp else 280.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.surface)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(lines, key = { idx, _ -> idx }) { _, line ->
                            Text(
                                text = line,
                                color = LumaTextPrimary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                var actionFocused by remember { mutableStateOf(false) }
                Surface(
                    color = if (actionFocused) palette.focusRing else palette.accent,
                    shape = RoundedCornerShape(999.dp),
                    border = if (actionFocused) BorderStroke(1.5.dp, Color.White) else null,
                    modifier = Modifier
                        .focusRequester(primaryFocus)
                        .then(if (isCompact) Modifier.sizeIn(minHeight = 48.dp) else Modifier)
                        .clip(RoundedCornerShape(999.dp))
                        .tvClickable(
                            onFocusChangedState = { actionFocused = it },
                            onClick = {
                                if (isTvHw) {
                                    showCompanionQr = !showCompanionQr
                                } else {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "Quern Diagnostic Report")
                                        putExtra(Intent.EXTRA_TEXT, reportText)
                                    }
                                    runCatching {
                                        context.startActivity(
                                            Intent.createChooser(
                                                shareIntent,
                                                context.getString(R.string.diagnostic_report_share_chooser)
                                            )
                                        )
                                    }
                                }
                            }
                        )
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = if (isCompact) 12.dp else 8.dp)
                    ) {
                        val label = when {
                            !isTvHw -> qString(R.string.diagnostic_report_share)
                            showCompanionQr -> qString(R.string.diagnostic_report_view_text)
                            else -> qString(R.string.diagnostic_report_download_phone)
                        }
                        Text(
                            text = label,
                            color = if (actionFocused) Color.Black else palette.onAccent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        },
        dismissButton = {
            var closeFocused by remember { mutableStateOf(false) }
            Surface(
                color = if (closeFocused) palette.accent else palette.surface,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    width = if (closeFocused) 1.5.dp else 1.dp,
                    color = if (closeFocused) palette.focusRing else palette.border
                ),
                modifier = Modifier
                    .then(if (isCompact) Modifier.sizeIn(minHeight = 48.dp) else Modifier)
                    .clip(RoundedCornerShape(999.dp))
                    .tvClickable(
                        onFocusChangedState = { closeFocused = it },
                        onClick = onDismiss
                    )
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = if (isCompact) 12.dp else 8.dp)
                ) {
                    Text(
                        text = qString(R.string.common_close),
                        color = if (closeFocused) palette.onAccent else LumaTextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    )
}
