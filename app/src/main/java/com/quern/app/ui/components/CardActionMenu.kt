package com.quern.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.R
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.WatchProgress
import com.quern.app.domain.model.homeEpisodeTag
import com.quern.app.player.SeriesPlaybackPolicy
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaRose
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.quern.app.ui.theme.formatEpisodeTagForDisplay
import com.quern.app.ui.theme.qString

sealed class CardActionTarget {
    data class Poster(val item: MediaItem) : CardActionTarget()
    data class ContinueWatching(val progress: WatchProgress, val indexInRow: Int) : CardActionTarget()
}

enum class CardMenuAction {
    RESUME,
    OPEN_DETAILS,
    ADD_FAVORITE,
    REMOVE_FAVORITE,
    MARK_WATCHED,
    MARK_UNWATCHED,
    REMOVE_FROM_CONTINUE_WATCHING
}

sealed class ContinueWatchingRemovalFocusTarget {
    data class CardAt(val index: Int, val cardKey: String) : ContinueWatchingRemovalFocusTarget()
    data object NextRowFirstCard : ContinueWatchingRemovalFocusTarget()
    data object None : ContinueWatchingRemovalFocusTarget()
}

object CardActionMenuPolicy {

    fun actionsForPoster(
        item: MediaItem,
        isFavorite: Boolean,
        isWatched: Boolean
    ): List<CardMenuAction> = buildList {
        add(CardMenuAction.OPEN_DETAILS)
        add(if (isFavorite) CardMenuAction.REMOVE_FAVORITE else CardMenuAction.ADD_FAVORITE)
        if (item.type == MediaType.MOVIE) {
            add(if (isWatched) CardMenuAction.MARK_UNWATCHED else CardMenuAction.MARK_WATCHED)
        }
    }

    fun actionsForContinueWatching(
        progress: WatchProgress,
        isFavorite: Boolean
    ): List<CardMenuAction> = listOf(
        CardMenuAction.RESUME,
        CardMenuAction.OPEN_DETAILS,
        if (isFavorite) CardMenuAction.REMOVE_FAVORITE else CardMenuAction.ADD_FAVORITE,
        CardMenuAction.MARK_WATCHED,
        CardMenuAction.REMOVE_FROM_CONTINUE_WATCHING
    )

    fun dialogTitle(target: CardActionTarget): String = when (target) {
        is CardActionTarget.Poster -> target.item.title
        is CardActionTarget.ContinueWatching -> {
            val tag = if (target.progress.isEpisodic) target.progress.homeEpisodeTag() else null
            if (!tag.isNullOrBlank()) "${target.progress.title} · $tag" else target.progress.title
        }
    }

    fun isFavoriteItem(item: MediaItem, favoriteIds: Set<String>): Boolean {
        if (favoriteIds.isEmpty()) return false
        if (item.id in favoriteIds) return true
        val imdb = item.imdbId?.trim()
        return !imdb.isNullOrEmpty() && imdb in favoriteIds
    }

    /**
     * Resolves where TV focus should land after removing the Continue Watching card at [removedIndex]:
     * - Next card in the row (or previous card if the removed one was last).
     * - First card of the next Home row when the Continue Watching row becomes empty.
     */
    fun focusTargetAfterContinueWatchingRemoval(
        remainingCards: List<WatchProgress>,
        removedIndex: Int,
        hasNextRow: Boolean
    ): ContinueWatchingRemovalFocusTarget {
        if (remainingCards.isNotEmpty()) {
            val idx = removedIndex.coerceIn(0, remainingCards.lastIndex)
            return ContinueWatchingRemovalFocusTarget.CardAt(
                index = idx,
                cardKey = SeriesPlaybackPolicy.continueWatchingCardKey(remainingCards[idx])
            )
        }
        return if (hasNextRow) {
            ContinueWatchingRemovalFocusTarget.NextRowFirstCard
        } else {
            ContinueWatchingRemovalFocusTarget.None
        }
    }
}

@Composable
fun CardActionMenuDialog(
    title: String,
    actions: List<CardMenuAction>,
    onAction: (CardMenuAction) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }

    val isArabicUi = LocalLayoutDirection.current == LayoutDirection.Rtl
    QuernAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = {
            Text(
                text = formatEpisodeTagForDisplay(title, isArabicUi),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEachIndexed { idx, action ->
                    val (icon, label, tint) = when (action) {
                        CardMenuAction.RESUME -> Triple(Icons.Default.PlayArrow, qString(R.string.home_resume), null)
                        CardMenuAction.OPEN_DETAILS -> Triple(Icons.Default.Info, qString(R.string.card_action_open_details), null)
                        CardMenuAction.ADD_FAVORITE -> Triple(Icons.Default.FavoriteBorder, qString(R.string.detail_add_favorite), null)
                        CardMenuAction.REMOVE_FAVORITE -> Triple(Icons.Default.Favorite, qString(R.string.detail_remove_favorite), LumaRose)
                        CardMenuAction.MARK_WATCHED -> Triple(Icons.Default.CheckCircle, qString(R.string.detail_mark_watched), LumaGreen)
                        CardMenuAction.MARK_UNWATCHED -> Triple(Icons.Default.VisibilityOff, qString(R.string.detail_mark_unwatched), null)
                        CardMenuAction.REMOVE_FROM_CONTINUE_WATCHING -> Triple(Icons.Default.DeleteOutline, qString(R.string.card_action_remove_cw), LumaRose)
                    }
                    CardMenuActionRow(
                        icon = icon,
                        label = label,
                        iconTintOverride = tint,
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onClick = { onAction(action) }
                    )
                }
            }
        },
        confirmButton = {
            val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
            var closeFocused by remember { mutableStateOf(false) }
            Surface(
                color = if (closeFocused) palette.accent else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    width = if (closeFocused) 2.5.dp else 1.dp,
                    color = if (closeFocused) palette.focusRing else Color.White.copy(alpha = 0.22f)
                ),
                modifier = Modifier
                    .then(if (isCompact) Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp) else Modifier)
                    .clip(RoundedCornerShape(999.dp))
                    .tvClickable(
                        onFocusChangedState = { closeFocused = it },
                        onClick = onDismiss
                    )
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = qString(R.string.common_close),
                        color = if (closeFocused) palette.onAccent else Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    )
}

@Composable
private fun CardMenuActionRow(
    icon: ImageVector,
    label: String,
    iconTintOverride: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) palette.accent else palette.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            width = if (focused) 2.dp else 1.dp,
            color = if (focused) palette.focusRing else palette.border
        ),
        modifier = modifier
            .fillMaxWidth()
            .then(if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier)
            .clip(RoundedCornerShape(10.dp))
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) palette.onAccent else (iconTintOverride ?: Color.White),
                modifier = Modifier.size(19.dp)
            )
            Text(
                text = label,
                color = if (focused) palette.onAccent else Color.White,
                fontSize = 14.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
