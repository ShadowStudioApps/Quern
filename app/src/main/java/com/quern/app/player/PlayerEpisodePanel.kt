package com.quern.app.player

import com.quern.app.ui.components.dialogSoundKeys
import com.quern.app.ui.components.rememberSoundInteractions
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import com.quern.app.ui.components.SafeFocusRequester
import com.quern.app.ui.components.safeFocusRequester
import com.quern.app.ui.theme.LocalQuernScaledDensity
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.first
import coil.compose.AsyncImage
import com.quern.app.R
import com.quern.app.data.WatchedPolicy
import com.quern.app.domain.model.Episode
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.screens.SpoilerShieldPolicy
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.qString

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun PlayerEpisodePanel(
    episodes: List<Episode>, currentId: String?, watched: Set<String>, progress: Map<String, Float>,
    hideUnreleased: Boolean, hideSpoilers: Boolean, switching: EpisodeSwitchState,
    onDismiss: () -> Unit, onChoose: (Episode) -> Unit
) {
    val today = WatchedPolicy.todayIso()
    val groups = remember(episodes, hideUnreleased, today) {
        PlayerEpisodes.ordered(episodes, hideUnreleased, today).groupBy { it.seasonNumber }
    }
    val seasons = groups.keys.toList()
    val currentSeason = episodes.find { it.id == currentId }?.seasonNumber
    var season by remember(currentId, seasons) { mutableIntStateOf(currentSeason?.takeIf { it in groups } ?: seasons.firstOrNull() ?: 0) }
    val rows = groups[season].orEmpty()
    val compact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val tv = LocalQuernLayout.current == QuernLayoutClass.TV
    val accent = LocalQuernPalette.current.focusRing
    val initial = remember { SafeFocusRequester() }
    val scaledDensity = LocalQuernScaledDensity.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = !compact)
    ) {
        if (compact) {
            // Floating dialog windows may still exclude the gesture area on large screens.
            val window = (LocalView.current.parent as DialogWindowProvider).window
            DisposableEffect(window) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    window.attributes = window.attributes.apply { setFitInsetsTypes(0) }
                }
                onDispose { }
            }
        }
        val effectiveDensity = scaledDensity ?: LocalDensity.current
        CompositionLocalProvider(LocalDensity provides effectiveDensity) {
            Box(Modifier.fillMaxSize().dialogSoundKeys(), contentAlignment = if (compact) Alignment.BottomCenter else Alignment.CenterEnd) {
                Box(Modifier.matchParentSize().focusProperties { canFocus = false }.clickable(onClick = onDismiss))
                val bounds = if (compact) Modifier.fillMaxWidth().fillMaxHeight(.78f)
                    else Modifier.widthIn(max = 440.dp).fillMaxWidth(.95f).fillMaxHeight()
                Column(bounds.clip(if (compact) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                        else RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp))
                    .background(Color(0xFA10131B))
                    .then(if (compact) Modifier.navigationBarsPadding() else Modifier)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(qString(R.string.detail_episodes), Modifier.weight(1f),
                            color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        IconButton(interactionSource = rememberSoundInteractions(), onClick = onDismiss) {
                            Icon(Icons.Default.Close, qString(R.string.common_close), tint = Color.White)
                        }
                    }
                    if (seasons.size > 1) {
                        val seasonState = rememberLazyListState(seasons.indexOf(season).coerceAtLeast(0))
                        val targets = remember(seasons) { seasons.associateWith { SafeFocusRequester() } }
                        val scope = rememberCoroutineScope()
                        val view = LocalView.current
                        LazyRow(state = seasonState, horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().focusProperties {
                                enter = { direction ->
                                    if (direction != FocusDirection.Up && direction != FocusDirection.Down) {
                                        FocusRequester.Default
                                    } else {
                                        val selected = season
                                        val target = targets.getValue(selected)
                                        val layout = seasonState.layoutInfo
                                        val visible = layout.visibleItemsInfo.any {
                                            it.key == selected && it.offset >= layout.viewportStartOffset &&
                                                it.offset + it.size <= layout.viewportEndOffset
                                        }
                                        if (visible && target.isAttached) target.destination() else {
                                            scope.launch {
                                                seasonState.scrollToItem(seasons.indexOf(selected))
                                                if (season == selected) target.requestFocusWhenAttached(view)
                                            }
                                            FocusRequester.Cancel
                                        }
                                    }
                                }
                            }.focusGroup()) {
                            items(seasons, key = { it }) { number ->
                                var focus by remember { mutableStateOf(false) }
                                Text(qString(R.string.detail_season_n, number),
                                    Modifier.safeFocusRequester(targets.getValue(number)).clip(RoundedCornerShape(24.dp))
                                        .background(if (focus) Color.White else if (number == season) accent.copy(.25f) else Color.White.copy(.08f))
                                        .tvClickable(onFocusChangedState = { focus = it },
                                            onFocused = { season = number }, onClick = { season = number })
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    color = if (focus) Color.Black else Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    switching.missing?.let {
                        Text(qString(R.string.toast_next_episode_missing, it.seasonNumber, it.episodeNumber),
                            color = Color(0xFFFFAB9B), fontSize = 14.sp)
                    }
                    key(season) {
                        val index = PlayerEpisodes.currentIndex(rows, currentId)
                        val list = rememberLazyListState(index)
                        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth()) {
                            itemsIndexed(rows, key = { _, ep -> ep.id }) { i, ep ->
                                val now = ep.id == currentId
                                val available = PlayerEpisodes.playable(ep, today)
                                val masked = SpoilerShieldPolicy.shouldMaskEpisode(hideSpoilers, ep.id, watched)
                                val loading = switching.loadingId == ep.id
                                val fraction = progress[ep.id]?.coerceIn(0f, 1f) ?: 0f
                                var focused by remember { mutableStateOf(false) }
                                val shape = RoundedCornerShape(14.dp)
                                Row(Modifier.fillMaxWidth().clip(shape)
                                    .background(Color.White.copy(if (focused) .15f else if (now) .10f else .045f))
                                    .border(2.dp, if (focused) accent else Color.Transparent, shape)
                                    .then(if (i == index) Modifier.safeFocusRequester(initial) else Modifier)
                                    .focusProperties { canFocus = true }
                                    .tvClickable(onFocusChangedState = { focused = it }, onClick = {
                                        if (now) onDismiss() else if (available) onChoose(ep)
                                    }).padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.width(if (compact) 82.dp else 106.dp).aspectRatio(16f / 9)
                                        .clip(RoundedCornerShape(9.dp)).background(Color(0xFF252C3C)),
                                        contentAlignment = Alignment.Center) {
                                        if (!masked && !ep.thumbnailUrl.isNullOrBlank()) {
                                            AsyncImage(ep.thumbnailUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        } else Text(ep.episodeNumber.toString(), color = Color.White, fontSize = 18.sp)
                                        if (ep.id !in watched && fraction > 0f) {
                                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.DarkGray)) {
                                                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(accent))
                                            }
                                        }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(qString(R.string.player_episode_number, ep.episodeNumber),
                                            color = Color(0xFFC2C9DA), fontSize = 12.sp)
                                        if (!masked) Text(ep.title, color = Color.White, fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        when {
                                            loading -> Text(qString(R.string.player_episode_loading), color = accent, fontSize = 13.sp)
                                            now -> Text(qString(R.string.player_now_playing), color = accent, fontSize = 13.sp)
                                            !available -> Text(ep.airDate.orEmpty(), color = Color.LightGray, fontSize = 13.sp)
                                        }
                                    }
                                    when {
                                        loading -> CircularProgressIndicator(Modifier.size(20.dp), color = accent, strokeWidth = 2.dp)
                                        now -> Icon(Icons.Default.PlayArrow, null, tint = accent)
                                        ep.id in watched -> Icon(Icons.Default.CheckCircle, qString(R.string.detail_watched_badge), tint = Color(0xFF68DFAB))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val host = LocalView.current
            val window = LocalWindowInfo.current
            val input = LocalInputModeManager.current
            LaunchedEffect(currentId) {
                if (rows.isNotEmpty()) {
                    snapshotFlow { window.isWindowFocused }.first { it }
                    if (tv) input.requestInputMode(InputMode.Keyboard)
                    withFrameNanos { }
                    initial.requestFocusWhenAttached(host)
                }
            }
        }
    }
}
