package com.quern.app.ui.screens

internal enum class SettingsBackTarget {
    CLOSE_SEARCH,
    CLOSE_SUBPAGE,
    RETURN_TO_GROUP_RAIL,
    EXIT_TO_SIDEBAR,
    PASS_THROUGH_TO_APP
}

internal object SettingsBackRoutingPolicy {

    /**
     * Pure routing decision for BACK in the WIDE/TV two-pane Settings screen:
     * 1. Search dialog open -> close search.
     * 2. Subpage open -> close subpage.
     * 3. Focus inside Settings pane -> return focus to the owning group item.
     * 4. Focus inside Settings group rail -> move focus to the app sidebar.
     * 5. Focus outside Settings (e.g. app sidebar) -> never intercept; let QuernApp handle it (switch to Home).
     */
    fun resolveTarget(
        showSearchDialog: Boolean,
        hasActiveSubPage: Boolean,
        paneFocused: Boolean,
        groupsFocused: Boolean
    ): SettingsBackTarget = when {
        showSearchDialog -> SettingsBackTarget.CLOSE_SEARCH
        hasActiveSubPage -> SettingsBackTarget.CLOSE_SUBPAGE
        paneFocused -> SettingsBackTarget.RETURN_TO_GROUP_RAIL
        groupsFocused -> SettingsBackTarget.EXIT_TO_SIDEBAR
        else -> SettingsBackTarget.PASS_THROUGH_TO_APP
    }
}
