package com.quern.app.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalWindowInfo
import com.quern.app.domain.model.MediaItem
import com.quern.app.ui.screens.SettingsGroup
import com.quern.app.ui.screens.SettingsSubPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

internal const val HOME_ROW_HERO = "__hero__"
internal const val HOME_ROW_CONTINUE = "continue_watching"

internal data class HomeFocusTarget(
    val rowKey: String,
    val itemKey: String,
    val itemIndex: Int = 0
)

internal data class GridFocusTarget(
    val itemKey: String,
    val itemIndex: Int = 0
)

internal data class SettingsFocusTarget(
    val rowKey: String,
    val controlKey: String,
    val rowIndex: Int = 0
)

/**
 * Session-scoped UI memory created above [AnimatedContent], [ProfilePickerScreen], and
 * [QuernPlayerScreen] in [QuernApp]. Preserves scroll positions, active selections, and
 * exact focused item keys across Detail, Player, tab switches, Settings sub-pages, and dialogs.
 */
class ScreenMemory {
    // Prevents TV rail / top bar from stealing focus on BACK from Detail or Player.
    var initialRailFocused: Boolean = false

    // ---- Search ----
    internal var searchTypeFilter by mutableStateOf(com.quern.app.ui.screens.SearchTypeFilter.ALL)

    // ---- Home ----
    val homeTvListState = LazyListState()
    val homePhoneListState = LazyListState()
    var homeSelectedCategory by mutableStateOf("All")
    val homePendingHeroFocus = MutableStateFlow<Pair<MediaItem, Int>?>(null)
    val homeActiveHeroState = MutableStateFlow<Pair<MediaItem, Int>?>(null)
    var homeWasContinueWatching: Boolean? = null
    private val homeRowScrolls = mutableMapOf<String, Pair<Int, Int>>()
    internal var homeLastTarget: HomeFocusTarget? = null
    internal var homePendingRestore by mutableStateOf<HomeFocusTarget?>(null)
    var homeRestoreNonce by mutableIntStateOf(0)

    fun getHomeRowScroll(rowKey: String): Pair<Int, Int> = homeRowScrolls[rowKey] ?: (0 to 0)

    fun saveHomeRowScroll(rowKey: String, index: Int, offset: Int) {
        homeRowScrolls[rowKey] = index to offset
    }

    internal fun recordHomeTarget(rowKey: String, itemKey: String, itemIndex: Int = 0) {
        homeLastTarget = HomeFocusTarget(rowKey = rowKey, itemKey = itemKey, itemIndex = itemIndex)
    }

    fun requestHomeRestore() {
        val target = homeLastTarget ?: return
        homePendingRestore = target
        homeRestoreNonce += 1
    }

    fun clearHomeRestore() {
        homePendingRestore = null
    }

    // ---- Discover ----
    val discoverGridState = LazyGridState()
    var discoverLastFocusedFilterKey: String? = null
    internal var discoverLastTarget: GridFocusTarget? = null
    internal var discoverPendingRestore by mutableStateOf<GridFocusTarget?>(null)
    var discoverRestoreNonce by mutableIntStateOf(0)

    internal fun recordDiscoverTarget(itemKey: String, itemIndex: Int) {
        discoverLastTarget = GridFocusTarget(itemKey = itemKey, itemIndex = itemIndex)
    }

    fun requestDiscoverRestore() {
        val target = discoverLastTarget ?: return
        discoverPendingRestore = target
        discoverRestoreNonce += 1
    }

    fun clearDiscoverRestore() {
        discoverPendingRestore = null
    }

    // ---- Search ----
    val searchGridState = LazyGridState()
    internal var searchLastTarget: GridFocusTarget? = null
    internal var searchPendingRestore by mutableStateOf<GridFocusTarget?>(null)
    var searchRestoreNonce by mutableIntStateOf(0)

    internal fun recordSearchTarget(itemKey: String, itemIndex: Int) {
        searchLastTarget = GridFocusTarget(itemKey = itemKey, itemIndex = itemIndex)
    }

    fun requestSearchRestore() {
        val target = searchLastTarget ?: return
        searchPendingRestore = target
        searchRestoreNonce += 1
    }

    fun clearSearchRestore() {
        searchPendingRestore = null
    }

    // ---- Library ----
    var librarySelectedTab by mutableIntStateOf(0)
    val libraryFavGridState = LazyGridState()
    val libraryCloudListState = LazyListState()
    val libraryWebDavListState = LazyListState()
    private val libraryLastTargets = mutableMapOf<Int, GridFocusTarget>()
    internal var libraryPendingRestore by mutableStateOf<Pair<Int, GridFocusTarget>?>(null)
    var libraryRestoreNonce by mutableIntStateOf(0)

    internal fun recordLibraryTarget(tab: Int, itemKey: String, itemIndex: Int) {
        libraryLastTargets[tab] = GridFocusTarget(itemKey = itemKey, itemIndex = itemIndex)
    }

    fun requestLibraryRestore() {
        val tab = librarySelectedTab
        val target = libraryLastTargets[tab] ?: return
        libraryPendingRestore = tab to target
        libraryRestoreNonce += 1
    }

    fun clearLibraryRestore() {
        libraryPendingRestore = null
    }

    // ---- Settings ----
    var settingsSelectedGroup by mutableStateOf(SettingsGroup.ACCOUNT)
    var settingsActiveSubPage by mutableStateOf(SettingsSubPage.NONE)
    var settingsLastAppliedNavNonce: Int = 0
    val settingsRailListState = LazyListState()
    private val settingsGroupListStates = mutableMapOf<SettingsGroup, LazyListState>()
    private val settingsSubPageListStates = mutableMapOf<SettingsSubPage, LazyListState>()
    val serversListState = LazyListState()
    var homeRowOrderLastFocusedKey: String? = null
    var sourceOrderLastFocusedKey: String? = null
    private val settingsLastFocus = mutableMapOf<SettingsGroup, SettingsFocusTarget>()
    var settingsSubPageReturnTarget by mutableStateOf<SettingsSubPage?>(null)
    var settingsRestoreFocusToContent by mutableStateOf(false)
    var settingsRestoreNonce by mutableIntStateOf(0)

    private val activeControlRequesters = mutableMapOf<String, FocusRequester>()
    private val activeRowFirstRequesters = mutableMapOf<String, FocusRequester>()

    fun settingsListState(group: SettingsGroup): LazyListState =
        settingsGroupListStates.getOrPut(group) { LazyListState() }

    fun settingsSubPageListState(subPage: SettingsSubPage): LazyListState =
        settingsSubPageListStates.getOrPut(subPage) { LazyListState() }

    internal fun recordSettingsFocus(
        group: SettingsGroup,
        rowKey: String,
        controlKey: String,
        rowIndex: Int
    ) {
        settingsLastFocus[group] = SettingsFocusTarget(
            rowKey = rowKey,
            controlKey = controlKey,
            rowIndex = rowIndex
        )
        settingsRestoreFocusToContent = true
    }

    internal fun getSettingsFocus(group: SettingsGroup): SettingsFocusTarget? = settingsLastFocus[group]

    private data class SearchControl(
        val id: String,
        val requester: FocusRequester,
        val preferred: Boolean
    )
    private val searchControls = mutableMapOf<Pair<SettingsGroup, Int>, MutableList<SearchControl>>()

    internal fun registerSearchControl(group: SettingsGroup, row: Int, id: String,
                                       requester: FocusRequester, preferred: Boolean) {
        searchControls.getOrPut(group to row) { mutableListOf() }
            .add(SearchControl(id, requester, preferred))
    }

    internal fun unregisterSearchControl(group: SettingsGroup, row: Int, requester: FocusRequester) {
        val key = group to row
        searchControls[key]?.let { targets ->
            targets.removeAll { it.requester === requester }
            if (targets.isEmpty()) searchControls.remove(key)
        }
    }

    internal fun tryFocusSearchControl(group: SettingsGroup, row: Int, title: String): Boolean =
        searchControls[group to row].orEmpty()
            .sortedByDescending { if (it.id.substringAfter(':') == title) 2 else if (it.preferred) 1 else 0 }
            .any { runCatching { it.requester.requestFocus(); true }.getOrDefault(false) }

    internal fun registerSettingsControl(
        group: SettingsGroup,
        rowKey: String,
        controlKey: String,
        requester: FocusRequester
    ) {
        activeControlRequesters["${group.name}:$controlKey"] = requester
        activeRowFirstRequesters.putIfAbsent("${group.name}:$rowKey", requester)
    }

    internal fun unregisterSettingsControl(
        group: SettingsGroup,
        rowKey: String,
        controlKey: String,
        requester: FocusRequester
    ) {
        val fullControl = "${group.name}:$controlKey"
        if (activeControlRequesters[fullControl] === requester) {
            activeControlRequesters.remove(fullControl)
        }
        val fullRow = "${group.name}:$rowKey"
        if (activeRowFirstRequesters[fullRow] === requester) {
            activeRowFirstRequesters.remove(fullRow)
        }
    }

    internal fun tryFocusSettings(group: SettingsGroup, target: SettingsFocusTarget): Boolean {
        val exact = activeControlRequesters["${group.name}:${target.controlKey}"]
        if (exact != null && runCatching { exact.requestFocus(); true }.getOrDefault(false)) {
            return true
        }
        val rowFirst = activeRowFirstRequesters["${group.name}:${target.rowKey}"]
        if (rowFirst != null && runCatching { rowFirst.requestFocus(); true }.getOrDefault(false)) {
            return true
        }
        return false
    }

    fun requestRestoreForTab(tab: QuernTab) {
        when (tab) {
            QuernTab.HOME -> requestHomeRestore()
            QuernTab.DISCOVER -> requestDiscoverRestore()
            QuernTab.SEARCH -> requestSearchRestore()
            QuernTab.LIBRARY -> requestLibraryRestore()
            QuernTab.SETTINGS -> {
                if (settingsRestoreFocusToContent) {
                    settingsRestoreNonce += 1
                }
            }
        }
    }

    fun hasPendingRestore(tab: QuernTab): Boolean = when (tab) {
        QuernTab.HOME -> homePendingRestore != null
        QuernTab.DISCOVER -> discoverPendingRestore != null
        QuernTab.SEARCH -> searchPendingRestore != null
        QuernTab.LIBRARY -> libraryPendingRestore != null
        QuernTab.SETTINGS -> settingsRestoreFocusToContent || settingsSubPageReturnTarget != null
    }

    fun resetOnProfileSwitch() {
        homeSelectedCategory = "All"
        homePendingHeroFocus.value = null
        homeActiveHeroState.value = null
        homeWasContinueWatching = null
        homeRowScrolls.clear()
        homeLastTarget = null
        homePendingRestore = null
        discoverLastFocusedFilterKey = null
        discoverLastTarget = null
        discoverPendingRestore = null
        libraryLastTargets.clear()
        libraryPendingRestore = null
    }
}

internal data class SettingsRowScopeInfo(
    val memory: ScreenMemory,
    val group: SettingsGroup,
    val rowKey: String,
    val rowIndex: Int
)

internal val LocalSettingsRowScope = staticCompositionLocalOf<SettingsRowScopeInfo?> { null }

@Composable
internal fun SettingsRowFocusScope(
    memory: ScreenMemory?,
    group: SettingsGroup,
    rowKey: String,
    rowIndex: Int,
    content: @Composable () -> Unit
) {
    if (memory == null) {
        content()
        return
    }
    val info = remember(memory, group, rowKey, rowIndex) {
        SettingsRowScopeInfo(memory = memory, group = group, rowKey = rowKey, rowIndex = rowIndex)
    }
    CompositionLocalProvider(LocalSettingsRowScope provides info, content = content)
}

/**
 * Attaches a stable [FocusRequester] to a control inside [SettingsRowFocusScope] so leaving
 * Settings and returning restores focus to the exact row and control.
 */
@Composable
internal fun Modifier.rememberSettingsControlFocus(controlId: String, searchPreferred: Boolean = false): Modifier {
    val scope = LocalSettingsRowScope.current ?: return this
    val controlKey = "${scope.rowKey}:$controlId"
    val requester = remember(scope.group, controlKey) { FocusRequester() }
    DisposableEffect(scope.memory, scope.group, scope.rowKey, controlKey, requester, searchPreferred) {
        scope.memory.registerSettingsControl(scope.group, scope.rowKey, controlKey, requester)
        scope.memory.registerSearchControl(scope.group, scope.rowIndex, controlId, requester, searchPreferred)
        onDispose {
            scope.memory.unregisterSearchControl(scope.group, scope.rowIndex, requester)
            scope.memory.unregisterSettingsControl(scope.group, scope.rowKey, controlKey, requester)
        }
    }
    return this
        .focusRequester(requester)
        .onFocusChanged { state ->
            if (state.isFocused) {
                scope.memory.recordSettingsFocus(scope.group, scope.rowKey, controlKey, scope.rowIndex)
            }
        }
}

/**
 * Restores TV D-pad focus back to [openerFocus] after a dialog window closes and the host
 * window regains focus (matching the proven HomeUpdateBanner / DetailScreen pattern).
 */
@Composable
internal fun DialogFocusReturnEffect(
    isOpen: Boolean,
    isTv: Boolean,
    openerFocus: FocusRequester?
) {
    var pendingReturn by remember { mutableStateOf(false) }
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(isOpen) {
        if (isOpen && isTv) {
            pendingReturn = true
        }
    }
    LaunchedEffect(isOpen, windowInfo.isWindowFocused, pendingReturn, openerFocus) {
        if (!isTv || isOpen || !pendingReturn || !windowInfo.isWindowFocused || openerFocus == null) {
            return@LaunchedEffect
        }
        withFrameNanos { }
        delay(50L)
        if (!isOpen) {
            runCatching { openerFocus.requestFocus() }
        }
        pendingReturn = false
    }
}
