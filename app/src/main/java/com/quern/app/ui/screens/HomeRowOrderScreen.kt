package com.quern.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VerticalAlignTop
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.R
import com.quern.app.data.SourceOrder
import com.quern.app.domain.model.HomeRowDescriptor
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.applyHomeRowOrder
import com.quern.app.domain.model.buildDefaultHomeRowDescriptors
import com.quern.app.ui.DialogFocusReturnEffect
import com.quern.app.ui.ScreenMemory
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernAlertDialog
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.frostedSheen
import com.quern.app.ui.theme.qString

@Composable
internal fun HomeRowOrderSubPage(
    addons: List<InstalledAddon>,
    mediaServers: List<MediaServerConfig>,
    tmdbConfig: TmdbConfig,
    hiddenCatalogKeys: Set<String>,
    homeRowOrder: List<String>,
    collectionRows: List<com.quern.app.domain.model.HomeRowDescriptor> = emptyList(),
    isTv: Boolean,
    listState: LazyListState = rememberLazyListState(),
    screenMemory: ScreenMemory? = null,
    onUpdateHomeRowOrder: (List<String>) -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit
) {
    val defaultRows = remember(addons, mediaServers, tmdbConfig, hiddenCatalogKeys, collectionRows) {
        buildDefaultHomeRowDescriptors(
            addons = addons,
            mediaServers = mediaServers,
            tmdbConfig = tmdbConfig,
            hiddenCatalogKeys = hiddenCatalogKeys
        ) + collectionRows
    }

    ReorderSubPage(
        defaultRows = defaultRows,
        order = homeRowOrder,
        texts = ReorderTexts(
            title = qString(R.string.home_row_order_title),
            notes = listOf(
                qString(R.string.home_row_order_hide_note),
                qString(R.string.home_row_order_cw_fixed_note)
            ),
            reset = qString(R.string.home_row_order_reset_btn),
            resetTitle = qString(R.string.home_row_order_reset_confirm_title),
            resetBody = qString(R.string.home_row_order_reset_confirm_body),
            resetDone = qString(R.string.home_row_order_reset_done),
            empty = qString(R.string.home_row_order_empty)
        ),
        isTv = isTv,
        listState = listState,
        savedFocusKey = { screenMemory?.homeRowOrderLastFocusedKey },
        onFocusKey = { screenMemory?.homeRowOrderLastFocusedKey = it },
        onUpdateOrder = onUpdateHomeRowOrder,
        onShowToast = onShowToast,
        onBack = onBack
    )
}

/** Where playback sources come from, in the order the user wants them listed and played. */
@Composable
internal fun SourceOrderSubPage(
    addons: List<InstalledAddon>,
    mediaServers: List<MediaServerConfig>,
    sourceOrder: List<String>,
    isTv: Boolean,
    listState: LazyListState = rememberLazyListState(),
    screenMemory: ScreenMemory? = null,
    onUpdateSourceOrder: (List<String>) -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit
) {
    val addonKind = qString(R.string.source_order_kind_addon)
    val serverKind = qString(R.string.source_order_kind_server)
    val defaultRows = remember(addons, mediaServers, addonKind, serverKind) {
        val servers = mediaServers.filter { it.enabled }.map {
            HomeRowDescriptor(SourceOrder.serverKey(it), it.name, serverKind)
        }
        val sources = addons.filter { it.enabled && it.manifest.supportsResource("stream") }.map {
            HomeRowDescriptor(SourceOrder.addonKey(it), it.manifest.name, addonKind)
        }
        val rows = servers + sources
        val counts = rows.groupingBy { it.displayLabel }.eachCount()
        val seen = mutableMapOf<String, Int>()
        rows.map { row ->
            if (counts[row.displayLabel] == 1) row else {
                val index = seen.getOrDefault(row.displayLabel, 0) + 1
                seen[row.displayLabel] = index
                row.copy(title = "${row.title} ($index)")
            }
        }
    }

    ReorderSubPage(
        defaultRows = defaultRows,
        order = remember(sourceOrder, addons, mediaServers) {
            SourceOrder.expandLegacy(sourceOrder, addons, mediaServers)
        },
        texts = ReorderTexts(
            title = qString(R.string.source_order_title),
            notes = listOf(qString(R.string.source_order_note), qString(R.string.source_order_others_note)),
            reset = qString(R.string.source_order_automatic),
            resetTitle = qString(R.string.source_order_reset_title),
            resetBody = qString(R.string.source_order_reset_body),
            resetDone = qString(R.string.source_order_reset_done),
            empty = qString(R.string.source_order_empty),
            explicit = ExplicitOrderTexts(
                use = qString(R.string.source_order_use),
                on = qString(R.string.source_order_on),
                off = qString(R.string.source_order_off)
            )
        ),
        isTv = isTv,
        listState = listState,
        savedFocusKey = { screenMemory?.sourceOrderLastFocusedKey },
        onFocusKey = { screenMemory?.sourceOrderLastFocusedKey = it },
        onUpdateOrder = onUpdateSourceOrder,
        onShowToast = onShowToast,
        onBack = onBack
    )
}

/** The wording that differs between the lists that are ordered by hand. */
internal data class ReorderTexts(
    val title: String,
    val notes: List<String>,
    val reset: String,
    val resetTitle: String,
    val resetBody: String,
    val resetDone: String,
    val empty: String,
    val explicit: ExplicitOrderTexts? = null
)

/** Extra wording for a list where the default order is not itself a chosen one. */
internal data class ExplicitOrderTexts(val use: String, val on: String, val off: String)

/**
 * A list the user orders by hand; an empty [order] means the default. With [ReorderTexts.explicit],
 * a chosen order is stored even when it matches the default, because the default behaves
 * differently there.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReorderSubPage(
    defaultRows: List<HomeRowDescriptor>,
    order: List<String>,
    texts: ReorderTexts,
    isTv: Boolean,
    listState: LazyListState,
    savedFocusKey: () -> String?,
    onFocusKey: (String) -> Unit,
    onUpdateOrder: (List<String>) -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val defaultKeys = remember(defaultRows) { defaultRows.map { it.key } }

    var movingRowKey by remember { mutableStateOf<String?>(null) }
    var draftOrder by remember { mutableStateOf<List<String>?>(null) }
    var pendingFocusKey by remember { mutableStateOf<String?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }

    val backFocus = remember { FocusRequester() }
    val resetBtnFocus = remember { FocusRequester() }
    val rowRequesters = remember { mutableMapOf<String, FocusRequester>() }
    DialogFocusReturnEffect(isOpen = showResetDialog, isTv = isTv, openerFocus = resetBtnFocus)

    // Remote presses can arrive before the screen recomposes, so key and click handlers work from
    // state written here at once rather than from values captured by the last composition.
    var committedOrder by remember(order) { mutableStateOf(order) }
    var focusedRowKey by remember { mutableStateOf<String?>(null) }

    val activeOrder = draftOrder ?: committedOrder
    val displayedRows = remember(defaultRows, activeOrder) {
        applyHomeRowOrder(defaultRows, activeOrder) { it.key }
    }

    fun currentKeys(): List<String> =
        applyHomeRowOrder(defaultRows, draftOrder ?: committedOrder) { it.key }.map { it.key }

    fun commitOrder(newKeys: List<String>) {
        val next = if (texts.explicit != null) {
            // Picking a row up and dropping it where it was is not a choice of an order.
            val before = applyHomeRowOrder(defaultRows, committedOrder) { it.key }.map { it.key }
            if (newKeys == before) return
            SourceOrder.merge(newKeys, committedOrder)
        } else {
            if (newKeys == defaultKeys) emptyList() else newKeys
        }
        committedOrder = next
        onUpdateOrder(next)
    }

    fun togglePickUp(rowKey: String) {
        val moving = movingRowKey
        if (moving == null) {
            draftOrder = currentKeys()
            movingRowKey = rowKey
        } else {
            val finalOrder = draftOrder
            movingRowKey = null
            draftOrder = null
            pendingFocusKey = moving
            if (finalOrder != null) commitOrder(finalOrder)
        }
    }

    fun stepMovingRow(delta: Int) {
        val moving = movingRowKey ?: return
        val current = draftOrder ?: return
        val from = current.indexOf(moving)
        val to = from + delta
        if (from < 0 || to !in current.indices) return
        draftOrder = current.toMutableList().also {
            it[from] = it[to]
            it[to] = moving
        }
    }

    // Back cancels an active TV move without saving.
    BackHandler(enabled = movingRowKey != null) {
        val canceled = movingRowKey
        movingRowKey = null
        draftOrder = null
        pendingFocusKey = canceled
    }

    // Restore saved row focus when opening the page on TV.
    LaunchedEffect(Unit) {
        if (!isTv) return@LaunchedEffect
        withFrameNanos { }
        val savedKey = savedFocusKey()
        val targetRow = displayedRows.firstOrNull { it.key == savedKey } ?: displayedRows.firstOrNull()
        if (targetRow != null) {
            val targetIdx = displayedRows.indexOfFirst { it.key == targetRow.key }
            if (targetIdx >= 0) {
                val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx }
                if (!visible) {
                    listState.scrollToItem((targetIdx - 1).coerceAtLeast(0))
                    withFrameNanos { }
                }
            }
            val focused = runCatching { rowRequesters[targetRow.key]?.requestFocus(); true }.getOrDefault(false)
            if (!focused) {
                withFrameNanos { }
                val retried = runCatching { rowRequesters[targetRow.key]?.requestFocus(); true }.getOrDefault(false)
                if (!retried) runCatching { backFocus.requestFocus() }
            }
        } else {
            runCatching { backFocus.requestFocus() }
        }
    }

    // Keep the moved row scrolled into view and focused after every move, drop, cancel, or Move-to-top.
    LaunchedEffect(movingRowKey, draftOrder, committedOrder, pendingFocusKey) {
        if (!isTv) return@LaunchedEffect
        val targetKey = movingRowKey ?: pendingFocusKey ?: return@LaunchedEffect
        val idx = displayedRows.indexOfFirst { it.key == targetKey }
        if (idx >= 0) {
            val visibleIndices = listState.layoutInfo.visibleItemsInfo.map { it.index }
            val firstVis = visibleIndices.minOrNull() ?: 0
            val lastVis = visibleIndices.maxOrNull() ?: 0
            if (idx <= firstVis && idx > 0) {
                listState.scrollToItem((idx - 1).coerceAtLeast(0))
            } else if (idx >= lastVis && idx < displayedRows.lastIndex) {
                listState.scrollToItem((idx - 2).coerceAtLeast(0))
            } else if (idx == 0) {
                listState.scrollToItem(0)
            }
            // A request can be refused without an error while the list is still settling.
            for (attempt in 0 until 5) {
                withFrameNanos { }
                runCatching { rowRequesters[targetKey]?.requestFocus() }
                if (focusedRowKey == targetKey) break
            }
        }
        if (movingRowKey == null && pendingFocusKey != null) {
            pendingFocusKey = null
        }
    }

    val hasCustomOrder = order.isNotEmpty()
    // One button with two jobs, so remote focus stays on it when the list turns on or off.
    val offerUse = texts.explicit != null && !hasCustomOrder
    val notes = listOfNotNull(texts.explicit?.let { if (hasCustomOrder) it.on else it.off }) + texts.notes

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SubPageTopBar(
            title = texts.title,
            onBack = {
                if (movingRowKey != null) {
                    val canceled = movingRowKey
                    movingRowKey = null
                    draftOrder = null
                    pendingFocusKey = canceled
                } else {
                    onBack()
                }
            },
            backFocusRequester = backFocus
        )

        // Note under title (no duplicate hide switches here)
        Surface(
            color = palette.glassSurface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .frostedSheen(cornerRadius = 16.dp, intensity = if (palette.isGlossy) 0.9f else 0.65f)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                notes.forEachIndexed { index, note ->
                    Text(
                        text = note,
                        color = LumaTextSecondary,
                        fontSize = if (index == 0) 12.sp else 11.5.sp
                    )
                }
                if (isTv && displayedRows.size > 1) {
                    Text(
                        text = qString(R.string.home_row_order_tv_hint),
                        color = palette.focusRing,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(Modifier.height(2.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HomeRowOrderActionPill(
                        label = if (offerUse) texts.explicit!!.use else texts.reset,
                        icon = if (offerUse) Icons.Default.Check else Icons.Default.RestartAlt,
                        enabled = movingRowKey == null && (hasCustomOrder || (offerUse && defaultKeys.isNotEmpty())),
                        isCompact = isCompact,
                        modifier = Modifier.focusRequester(resetBtnFocus),
                        onClick = {
                            if (offerUse) onUpdateOrder(SourceOrder.merge(defaultKeys, order)) else showResetDialog = true
                        }
                    )
                }
            }
        }

        if (displayedRows.isEmpty()) {
            Surface(
                color = palette.glassSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = texts.empty,
                    color = LumaTextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(20.dp)
                )
            }
        } else {
            val navBarBottom = if (isCompact) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = if (isTv) 48.dp else if (isCompact) navBarBottom + 112.dp else 112.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(displayedRows, key = { _, row -> row.key }) { index, row ->
                    val isMoving = movingRowKey == row.key
                    val rowRequester = rowRequesters.getOrPut(row.key) { FocusRequester() }
                    HomeRowOrderItemRow(
                        index = index,
                        totalCount = displayedRows.size,
                        row = row,
                        isTv = isTv,
                        isCompact = isCompact,
                        isMoving = isMoving,
                        isAnyMoving = movingRowKey != null,
                        rowFocusRequester = rowRequester,
                        onFocusChanged = { focused ->
                            if (focused) {
                                focusedRowKey = row.key
                                onFocusKey(row.key)
                            } else if (focusedRowKey == row.key) {
                                focusedRowKey = null
                            }
                        },
                        onTvTogglePickUp = { togglePickUp(row.key) },
                        isPickingNow = { movingRowKey != null },
                        onTvStep = ::stepMovingRow,
                        onPhoneMoveUp = {
                            if (index > 0) {
                                val next = displayedRows.map { it.key }.toMutableList()
                                next[index] = next[index - 1]
                                next[index - 1] = row.key
                                commitOrder(next)
                            }
                        },
                        onPhoneMoveDown = {
                            if (index < displayedRows.lastIndex) {
                                val next = displayedRows.map { it.key }.toMutableList()
                                next[index] = next[index + 1]
                                next[index + 1] = row.key
                                commitOrder(next)
                            }
                        },
                        onMoveToTop = {
                            val keys = currentKeys()
                            if (keys.indexOf(row.key) > 0) {
                                // The button leaves with the move, so focus goes to the row first.
                                runCatching { rowRequester.requestFocus() }
                                onFocusKey(row.key)
                                pendingFocusKey = row.key
                                commitOrder(listOf(row.key) + (keys - row.key))
                            }
                        }
                    )
                }
            }
        }
    }

    if (showResetDialog) {
        val confirmFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            if (isTv) {
                withFrameNanos { }
                runCatching { confirmFocus.requestFocus() }
            }
        }
        QuernAlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = palette.surfaceElevated,
            title = {
                Text(
                    text = texts.resetTitle,
                    color = LumaTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = texts.resetBody,
                    color = LumaTextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                HomeRowOrderActionPill(
                    label = qString(R.string.home_row_order_reset_confirm_action),
                    icon = Icons.Default.RestartAlt,
                    enabled = true,
                    selected = true,
                    isCompact = isCompact,
                    modifier = Modifier.focusRequester(confirmFocus),
                    onClick = {
                        showResetDialog = false
                        movingRowKey = null
                        draftOrder = null
                        onUpdateOrder(emptyList())
                        onShowToast(texts.resetDone)
                    }
                )
            },
            dismissButton = {
                HomeRowOrderActionPill(
                    label = qString(R.string.common_cancel),
                    icon = null,
                    enabled = true,
                    selected = false,
                    isCompact = isCompact,
                    onClick = { showResetDialog = false }
                )
            }
        )
    }
}

@Composable
private fun HomeRowOrderItemRow(
    index: Int,
    totalCount: Int,
    row: HomeRowDescriptor,
    isTv: Boolean,
    isCompact: Boolean,
    isMoving: Boolean,
    isAnyMoving: Boolean,
    rowFocusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onTvTogglePickUp: () -> Unit,
    isPickingNow: () -> Boolean,
    onTvStep: (Int) -> Unit,
    onPhoneMoveUp: () -> Unit,
    onPhoneMoveDown: () -> Unit,
    onMoveToTop: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var rowFocused by remember { mutableStateOf(false) }

    val rowBg = when {
        isMoving -> palette.accent
        rowFocused -> palette.accent.copy(alpha = 0.28f)
        else -> palette.glassSurface
    }
    val rowBorder = when {
        isMoving -> BorderStroke(2.5.dp, Color.White)
        rowFocused -> BorderStroke(2.dp, palette.focusRing)
        else -> BorderStroke(1.dp, palette.border)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val mainCardModifier = Modifier
            .weight(1f)
            .focusRequester(rowFocusRequester)
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (isTv) {
                    // Always attached: an arrow can follow OK before the row is redrawn as moving.
                    Modifier.onPreviewKeyEvent { ev ->
                        if (!isPickingNow()) return@onPreviewKeyEvent false
                        when (ev.key) {
                            Key.DirectionUp -> {
                                if (ev.type == KeyEventType.KeyDown) onTvStep(-1)
                                true
                            }
                            Key.DirectionDown -> {
                                if (ev.type == KeyEventType.KeyDown) onTvStep(1)
                                true
                            }
                            Key.DirectionLeft, Key.DirectionRight -> true
                            else -> false
                        }
                    }
                } else {
                    Modifier
                }
            )
            .then(
                if (isTv) {
                    // Every row stays focusable during a move: disabling the focused one drops
                    // focus out of the page.
                    Modifier.tvClickable(
                        onFocusChangedState = { focused ->
                            rowFocused = focused
                            onFocusChanged(focused)
                        },
                        onClick = onTvTogglePickUp
                    )
                } else {
                    Modifier
                }
            )

        Surface(
            color = rowBg,
            shape = RoundedCornerShape(14.dp),
            border = rowBorder,
            modifier = mainCardModifier
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = if (isTv) 12.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isMoving) Color.Black.copy(alpha = 0.22f)
                            else palette.surfaceElevated
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${index + 1}",
                        color = if (isMoving) palette.onAccent else palette.focusRing,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = row.displayLabel,
                        color = if (isMoving) palette.onAccent else LumaTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = if (isMoving || rowFocused) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isMoving) {
                        Text(
                            text = qString(R.string.home_row_order_moving_hint),
                            color = palette.onAccent.copy(alpha = 0.88f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isMoving) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapVert,
                                contentDescription = null,
                                tint = palette.onAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = qString(R.string.home_row_order_moving_badge),
                                color = palette.onAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        if (isTv) {
            if (index > 0 && !isAnyMoving) {
                HomeRowOrderActionPill(
                    label = qString(R.string.home_row_order_move_top),
                    icon = Icons.Default.VerticalAlignTop,
                    enabled = true,
                    isCompact = false,
                    onClick = onMoveToTop
                )
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HomeRowOrderIconBtn(
                    icon = Icons.Default.ArrowUpward,
                    contentDescription = qString(R.string.home_row_order_move_up),
                    enabled = index > 0,
                    onClick = onPhoneMoveUp
                )
                HomeRowOrderIconBtn(
                    icon = Icons.Default.ArrowDownward,
                    contentDescription = qString(R.string.home_row_order_move_down),
                    enabled = index < totalCount - 1,
                    onClick = onPhoneMoveDown
                )
                HomeRowOrderIconBtn(
                    icon = Icons.Default.VerticalAlignTop,
                    contentDescription = qString(R.string.home_row_order_move_top),
                    enabled = index > 0,
                    onClick = onMoveToTop
                )
            }
        }
    }
}

@Composable
private fun HomeRowOrderActionPill(
    label: String,
    icon: ImageVector?,
    enabled: Boolean,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        !enabled -> palette.surfaceElevated.copy(alpha = 0.4f)
        focused -> palette.accent
        selected -> palette.accent.copy(alpha = 0.78f)
        else -> palette.surfaceElevated
    }
    val fg = when {
        !enabled -> LumaTextSecondary.copy(alpha = 0.45f)
        focused || selected -> palette.onAccent
        else -> LumaTextPrimary
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = if (focused) BorderStroke(2.dp, palette.focusRing) else BorderStroke(1.dp, palette.border),
        modifier = modifier
            .then(if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier)
            .clip(RoundedCornerShape(999.dp))
            .tvClickable(
                enabled = enabled,
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(
                horizontal = 14.dp,
                vertical = if (isCompact) 12.dp else 8.dp
            )
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HomeRowOrderIconBtn(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    !enabled -> palette.surfaceElevated.copy(alpha = 0.35f)
                    focused -> palette.accent
                    else -> palette.surfaceElevated
                }
            )
            .then(
                if (focused) Modifier.border(2.dp, palette.focusRing, RoundedCornerShape(12.dp))
                else Modifier.border(1.dp, palette.border, RoundedCornerShape(12.dp))
            )
            .tvClickable(
                enabled = enabled,
                onFocusChangedState = { focused = it },
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                !enabled -> LumaTextSecondary.copy(alpha = 0.35f)
                focused -> palette.onAccent
                else -> LumaTextPrimary
            },
            modifier = Modifier.size(18.dp)
        )
    }
}
