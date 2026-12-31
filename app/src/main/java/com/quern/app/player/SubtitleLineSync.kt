package com.quern.app.player

import com.quern.app.ui.components.dialogSoundKeys
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import com.quern.app.R
import com.quern.app.domain.model.SubtitleTrack
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.SafeFocusRequester
import com.quern.app.ui.components.safeFocusRequester
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LocalQuernScaledDensity
import com.quern.app.ui.theme.qString
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToLong

/** One subtitle line with the time written in the file, before any timing offset. */
data class SubtitleLine(val startMs: Long, val text: String)

/** Lines a viewer can pick from: the loaded file, or why there is none. */
sealed interface SubtitleLines {
    data object Loading : SubtitleLines
    data object Unavailable : SubtitleLines
    data class Ready(val lines: List<SubtitleLine>) : SubtitleLines
}

enum class LineSyncStep { LISTEN, PICK }

object SubtitleLineSyncPolicy {
    /** Time between hearing a line and pressing the button. */
    const val REACTION_MS = 300L
    const val MAX_OFFSET_MS = 30_000L

    fun heardAtMs(positionMs: Long): Long = (positionMs - REACTION_MS).coerceAtLeast(0L)

    /** Lines that could be the one heard: within the largest supported offset of that moment. */
    fun candidates(lines: List<SubtitleLine>, heardMs: Long): List<SubtitleLine> =
        lines.filter { abs(it.startMs - heardMs) <= MAX_OFFSET_MS }

    /** The line shown closest to the heard moment with the current offset. */
    fun focusIndex(candidates: List<SubtitleLine>, heardMs: Long, currentOffsetMs: Long): Int =
        candidates.indices.minByOrNull { abs(candidates[it].startMs + currentOffsetMs - heardMs) } ?: 0

    /** The offset that shows [lineStartMs] at [heardMs], in tenths of a second. */
    fun offsetFor(heardMs: Long, lineStartMs: Long): Long =
        (((heardMs - lineStartMs) / 100.0).roundToLong() * 100L).coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)

    fun clock(ms: Long): String {
        val seconds = ms / 1000L
        return if (seconds >= 3600) {
            String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
        } else {
            String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
        }
    }

    /** Sorted by time, without blanks or the repeats some formats emit for overlapping lines. */
    fun tidy(lines: List<SubtitleLine>): List<SubtitleLine> {
        val result = ArrayList<SubtitleLine>(lines.size)
        lines.sortedBy { it.startMs }.forEach { line ->
            if (line.text.isNotBlank() && result.lastOrNull()?.text != line.text) result.add(line)
        }
        return result
    }

    /** Identifies a side-loaded track after the player has prefixed its format id. */
    fun sidecarId(url: String): String = "qsub-${url.hashCode()}"
}

private const val MAX_SUBTITLE_BYTES = 5 * 1024 * 1024

/** Downloads and parses a side-loaded subtitle through the player's own data source rules. */
@OptIn(UnstableApi::class)
internal suspend fun loadSubtitleLines(dataSource: DataSource, track: SubtitleTrack): List<SubtitleLine> =
    withContext(Dispatchers.IO) {
        val data = DataSourceInputStream(dataSource, DataSpec(Uri.parse(track.url))).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                require(out.size() <= MAX_SUBTITLE_BYTES) { "Subtitle file too large" }
            }
            out.toByteArray()
        }
        val format = Format.Builder().setSampleMimeType(track.mimeType).setLanguage(track.language).build()
        val factory = DefaultSubtitleParserFactory()
        require(factory.supportsFormat(format)) { "Unsupported subtitle format" }
        val bytes = SubtitleCharset.toUtf8(data, 0, data.size, format.language) ?: data
        val lines = ArrayList<SubtitleLine>()
        factory.create(format).parse(bytes, 0, bytes.size, SubtitleParser.OutputOptions.allCues()) { cues ->
            val text = cues.cues.mapNotNull { it.text?.toString() }.joinToString("\n").trim()
            if (text.isNotEmpty() && cues.startTimeUs >= 0L) {
                lines.add(SubtitleLine(cues.startTimeUs / 1000L, RtlSubtitleText.apply(text, format.language)))
            }
        }
        SubtitleLineSyncPolicy.tidy(lines)
    }

/** First step: the video plays until the viewer marks the start of a sentence. */
@Composable
internal fun LineSyncListenBar(
    lines: SubtitleLines,
    focusRequester: androidx.compose.ui.focus.FocusRequester,
    onHeard: () -> Unit,
    onCancel: () -> Unit,
    button: @Composable (label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) -> Unit
) {
    val palette = LocalQuernPalette.current
    Surface(
        color = Color(0xEB0B101A),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.5.dp, palette.focusRing),
        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val failed = lines == SubtitleLines.Unavailable
            Text(
                text = qString(
                    if (failed) R.string.player_line_sync_unavailable else R.string.player_line_sync_prompt
                ),
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // The first button stays in place in every state so it keeps the remote's focus.
                button(
                    qString(
                        when {
                            failed -> R.string.common_cancel
                            lines == SubtitleLines.Loading -> R.string.player_line_sync_loading
                            else -> R.string.player_line_sync_heard
                        }
                    ),
                    true,
                    Modifier.focusRequester(focusRequester)
                ) {
                    if (failed) onCancel() else if (lines is SubtitleLines.Ready) onHeard()
                }
                if (!failed) button(qString(R.string.common_cancel), false, Modifier, onCancel)
            }
        }
    }
}

/** Second step: the lines around that moment, to pick the one that was heard. */
@kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun LineSyncPicker(
    lines: List<SubtitleLine>,
    heardMs: Long,
    currentOffsetMs: Long,
    onPick: (SubtitleLine) -> Unit,
    onDismiss: () -> Unit
) {
    val candidates = remember(lines, heardMs) { SubtitleLineSyncPolicy.candidates(lines, heardMs) }
    val index = remember(candidates) {
        SubtitleLineSyncPolicy.focusIndex(candidates, heardMs, currentOffsetMs)
    }
    val compact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val tv = LocalQuernLayout.current == QuernLayoutClass.TV
    val accent = LocalQuernPalette.current.focusRing
    val initial = remember { SafeFocusRequester() }
    val scaledDensity = LocalQuernScaledDensity.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalDensity provides (scaledDensity ?: LocalDensity.current)) {
            Box(Modifier.fillMaxSize().dialogSoundKeys(), contentAlignment = if (compact) Alignment.BottomCenter else Alignment.CenterEnd) {
                Box(Modifier.matchParentSize().focusProperties { canFocus = false }.clickable(onClick = onDismiss))
                val bounds = if (compact) Modifier.fillMaxWidth().fillMaxHeight(.7f)
                    else Modifier.widthIn(max = 460.dp).fillMaxWidth(.95f).fillMaxHeight()
                Column(
                    bounds.clip(RoundedCornerShape(topStart = 22.dp, bottomStart = if (compact) 0.dp else 22.dp))
                        .background(Color(0xF210131B))
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        qString(R.string.player_line_sync_pick),
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (candidates.isEmpty()) {
                        Text(qString(R.string.player_line_sync_none_near), color = Color.LightGray, fontSize = 14.sp)
                        var focused by remember { mutableStateOf(false) }
                        Text(
                            qString(R.string.common_cancel),
                            Modifier.safeFocusRequester(initial).clip(RoundedCornerShape(24.dp))
                                .background(if (focused) Color.White else Color.White.copy(.12f))
                                .tvClickable(onFocusChangedState = { focused = it }, onClick = onDismiss)
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            color = if (focused) Color.Black else Color.White
                        )
                    } else {
                        // A few rows above the focused one, so earlier lines stay visible.
                        val state = rememberLazyListState((index - 3).coerceAtLeast(0))
                        LazyColumn(
                            state = state,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            itemsIndexed(candidates) { i, line ->
                                var focused by remember { mutableStateOf(false) }
                                val shape = RoundedCornerShape(12.dp)
                                Row(
                                    Modifier.fillMaxWidth().clip(shape)
                                        .background(Color.White.copy(if (focused) .16f else .045f))
                                        .border(2.dp, if (focused) accent else Color.Transparent, shape)
                                        .then(if (i == index) Modifier.safeFocusRequester(initial) else Modifier)
                                        .tvClickable(onFocusChangedState = { focused = it }, onClick = { onPick(line) })
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        SubtitleLineSyncPolicy.clock(line.startMs),
                                        color = Color(0xFF94A3B8),
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        line.text,
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        style = androidx.compose.material3.LocalTextStyle.current
                                            .copy(textDirection = TextDirection.Content),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val host = LocalView.current
            val window = LocalWindowInfo.current
            val input = LocalInputModeManager.current
            LaunchedEffect(candidates) {
                snapshotFlow { window.isWindowFocused }.first { it }
                if (tv) input.requestInputMode(InputMode.Keyboard)
                withFrameNanos { }
                initial.requestFocusWhenAttached(host)
            }
        }
    }
}
