package com.quern.app.ui

internal enum class HomeBackTarget {
    MOVE_TO_SIDEBAR_HOME,
    EXIT_APP,
    PASS_THROUGH
}

internal object HomeBackRoutingPolicy {

    /**
     * Pure routing decision for BACK on the Home tab (TV / WIDE layout):
     * - While on Home content (no Details, no open folder): move focus to the sidebar Home tab.
     * - While on the sidebar Home tab: close the app.
     * - In any other state (Details, open folder, other tabs): pass through to that screen's handler.
     */
    fun resolveTarget(
        showingDetail: Boolean,
        currentTab: QuernTab,
        hasOpenFolder: Boolean,
        contentFocused: Boolean,
        sidebarFocused: Boolean
    ): HomeBackTarget = when {
        showingDetail || currentTab != QuernTab.HOME || hasOpenFolder -> HomeBackTarget.PASS_THROUGH
        contentFocused -> HomeBackTarget.MOVE_TO_SIDEBAR_HOME
        sidebarFocused -> HomeBackTarget.EXIT_APP
        else -> HomeBackTarget.PASS_THROUGH
    }
}
