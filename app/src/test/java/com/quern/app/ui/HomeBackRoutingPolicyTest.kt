package com.quern.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeBackRoutingPolicyTest {

    @Test
    fun homeContentFocusedMovesToSidebarHome() {
        assertEquals(
            HomeBackTarget.MOVE_TO_SIDEBAR_HOME,
            HomeBackRoutingPolicy.resolveTarget(
                showingDetail = false,
                currentTab = QuernTab.HOME,
                hasOpenFolder = false,
                contentFocused = true,
                sidebarFocused = false
            )
        )
    }

    @Test
    fun sidebarHomeFocusedExitsApp() {
        assertEquals(
            HomeBackTarget.EXIT_APP,
            HomeBackRoutingPolicy.resolveTarget(
                showingDetail = false,
                currentTab = QuernTab.HOME,
                hasOpenFolder = false,
                contentFocused = false,
                sidebarFocused = true
            )
        )
    }

    @Test
    fun detailsOpenFolderAndOtherTabsPassThrough() {
        assertEquals(
            HomeBackTarget.PASS_THROUGH,
            HomeBackRoutingPolicy.resolveTarget(
                showingDetail = true,
                currentTab = QuernTab.HOME,
                hasOpenFolder = false,
                contentFocused = true,
                sidebarFocused = false
            )
        )
        assertEquals(
            HomeBackTarget.PASS_THROUGH,
            HomeBackRoutingPolicy.resolveTarget(
                showingDetail = false,
                currentTab = QuernTab.HOME,
                hasOpenFolder = true,
                contentFocused = true,
                sidebarFocused = false
            )
        )
        assertEquals(
            HomeBackTarget.PASS_THROUGH,
            HomeBackRoutingPolicy.resolveTarget(
                showingDetail = false,
                currentTab = QuernTab.SETTINGS,
                hasOpenFolder = false,
                contentFocused = true,
                sidebarFocused = false
            )
        )
    }
}
