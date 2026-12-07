package com.quern.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsBackRoutingPolicyTest {

    @Test
    fun paneFocusedReturnsToOwningGroupItem() {
        assertEquals(
            SettingsBackTarget.RETURN_TO_GROUP_RAIL,
            SettingsBackRoutingPolicy.resolveTarget(
                showSearchDialog = false,
                hasActiveSubPage = false,
                paneFocused = true,
                groupsFocused = false
            )
        )
    }

    @Test
    fun groupItemFocusedExitsToAppSidebar() {
        assertEquals(
            SettingsBackTarget.EXIT_TO_SIDEBAR,
            SettingsBackRoutingPolicy.resolveTarget(
                showSearchDialog = false,
                hasActiveSubPage = false,
                paneFocused = false,
                groupsFocused = true
            )
        )
    }

    @Test
    fun sidebarFocusedPassesThroughToAppToReturnHome() {
        assertEquals(
            SettingsBackTarget.PASS_THROUGH_TO_APP,
            SettingsBackRoutingPolicy.resolveTarget(
                showSearchDialog = false,
                hasActiveSubPage = false,
                paneFocused = false,
                groupsFocused = false
            )
        )
    }

    @Test
    fun subpageAndSearchTakePrecedenceOverPaneAndGroup() {
        assertEquals(
            SettingsBackTarget.CLOSE_SUBPAGE,
            SettingsBackRoutingPolicy.resolveTarget(
                showSearchDialog = false,
                hasActiveSubPage = true,
                paneFocused = true,
                groupsFocused = false
            )
        )
        assertEquals(
            SettingsBackTarget.CLOSE_SEARCH,
            SettingsBackRoutingPolicy.resolveTarget(
                showSearchDialog = true,
                hasActiveSubPage = true,
                paneFocused = true,
                groupsFocused = false
            )
        )
    }
}
