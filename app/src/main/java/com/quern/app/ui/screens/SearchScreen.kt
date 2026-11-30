package com.quern.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.domain.model.CardCornerPreset
import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CardSizePreset
import com.quern.app.ui.ScreenMemory
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernHomeSpacing
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.R
import com.quern.app.domain.model.MediaItem
import com.quern.app.ui.components.LocalTvRailInset
import com.quern.app.ui.components.LumaPosterCard
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString

@Composable
fun SearchScreen(
    query: String,
    results: List<MediaItem>,
    isSearching: Boolean,
    isTv: Boolean,
    cardSize: CardSizePreset = CardSizePreset.STANDARD,
    showPosterLabels: Boolean = true,
    cardShape: CardShapePreset = CardShapePreset.PORTRAIT,
    cardCorner: CardCornerPreset = CardCornerPreset.ROUNDED,
    screenMemory: ScreenMemory? = null,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onItemClick: (MediaItem) -> Unit
) {
    val palette = LocalQuernPalette.current
    val layout = LocalQuernLayout.current
    val isCompact = layout == QuernLayoutClass.COMPACT
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val railInset = if (isTv) LocalTvRailInset.current else 0.dp
    val navBarBottom = if (isTv) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gridState = screenMemory?.searchGridState ?: rememberLazyGridState()
    val searchInputFocus = remember { FocusRequester() }
    val pendingRestore = screenMemory?.searchPendingRestore
    val restoreNonce = screenMemory?.searchRestoreNonce ?: 0
    val resolvedRestoreIndex = if (pendingRestore != null && results.isNotEmpty()) {
        val exact = results.indexOfFirst { "${it.origin}_${it.type}_${it.id}" == pendingRestore.itemKey }
        if (exact >= 0) exact else pendingRestore.itemIndex.coerceIn(0, results.lastIndex)
    } else -1
    val restoreRequester = remember { FocusRequester() }

    LaunchedEffect(restoreNonce, pendingRestore, results.size) {
        if (isTv && pendingRestore != null) {
            withFrameNanos { }
            if (resolvedRestoreIndex >= 0) {
                val alreadyVisible = gridState.layoutInfo.visibleItemsInfo.any { it.index == resolvedRestoreIndex }
                if (!alreadyVisible) {
                    gridState.scrollToItem(resolvedRestoreIndex)
                    withFrameNanos { }
                }
                val ok = runCatching { restoreRequester.requestFocus(); true }.getOrDefault(false)
                if (!ok) {
                    withFrameNanos { }
                    runCatching { restoreRequester.requestFocus() }
                }
            } else {
                runCatching { searchInputFocus.requestFocus() }
            }
            screenMemory?.clearSearchRestore()
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = if (isTv) railInset + 22.dp else 14.dp,
                end = if (isTv) 28.dp else 14.dp,
                top = if (isCompact) 14.dp else 18.dp,
                bottom = if (isTv) 18.dp else 0.dp
            )
    ) {
        Text(
            text = qString(R.string.search_title),
            color = LumaTextPrimary,
            fontSize = if (isTv) 26.sp else 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = qString(R.string.search_subtitle),
            color = LumaTextSecondary,
            fontSize = 13.sp
        )

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text(qString(R.string.search_placeholder), color = LumaTextSecondary) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.focusRing) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = palette.glassElevated,
                    unfocusedContainerColor = palette.glassSurface,
                    focusedBorderColor = palette.focusRing,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(searchInputFocus)
            )
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = onSearchSubmit,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(54.dp)
            ) {
                Text(qString(R.string.search_button), fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(18.dp))

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                isSearching -> {
                    CircularProgressIndicator(
                        color = palette.focusRing,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                results.isEmpty() && query.isNotBlank() -> {
                    Text(
                        text = qString(R.string.search_no_results, query),
                        color = LumaTextSecondary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                results.isEmpty() -> {
                    Text(
                        text = qString(R.string.search_prompt),
                        color = LumaTextSecondary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                else -> {
                    val tvCardWidthDp = if (cardShape == CardShapePreset.LANDSCAPE) {
                        (cardSize.tvWidthDp * 1.45f).toInt()
                    } else {
                        cardSize.tvWidthDp
                    }
                    val gridMinSize = if (isTv) {
                        maxOf(150.dp, (tvCardWidthDp + 24).dp)
                    } else {
                        val basePhoneDp = QuernHomeSpacing.posterWidth(cardSize, layout, screenWidthDp) - 6
                        val scaledPhoneDp = if (cardShape == CardShapePreset.LANDSCAPE) (basePhoneDp * 1.35f).toInt() else basePhoneDp
                        scaledPhoneDp.coerceAtLeast(88).dp
                    }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = gridMinSize),
                        contentPadding = PaddingValues(bottom = if (isTv) 44.dp else navBarBottom + 104.dp),
                        horizontalArrangement = Arrangement.spacedBy(QuernHomeSpacing.cardHorizontalGap(layout)),
                        verticalArrangement = Arrangement.spacedBy(if (isCompact) 14.dp else 18.dp)
                    ) {
                        itemsIndexed(results, key = { _, it -> "${it.origin}_${it.type}_${it.id}" }) { index, item ->
                            val itemKey = "${item.origin}_${item.type}_${item.id}"
                            LumaPosterCard(
                                item = item,
                                cardSize = cardSize,
                                cardShape = cardShape,
                                cardCorner = cardCorner,
                                showPosterLabels = showPosterLabels,
                                fillGridWidth = !isTv,
                                onClick = {
                                    screenMemory?.recordSearchTarget(itemKey, index)
                                    onItemClick(item)
                                },
                                onFocused = {
                                    screenMemory?.recordSearchTarget(itemKey, index)
                                },
                                modifier = if (index == resolvedRestoreIndex) {
                                    Modifier.focusRequester(restoreRequester)
                                } else Modifier
                            )
                        }
                    }
                }
            }
        }
    }
}
