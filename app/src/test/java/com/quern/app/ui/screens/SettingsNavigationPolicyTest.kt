package com.quern.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationPolicyTest {

    @Test
    fun deepLinkOverridesRememberedGroupSynchronouslyBeforeFocusRestore() {
        // Reproduces the bug: Settings was last on ACCOUNT, a link requests ADDONS (or ABOUT)
        // with a newer navigationNonce. Resolution must immediately return the requested group
        // so rail focus restoration targets the new group instead of clobbering it with ACCOUNT.
        val res = SettingsNavigationPolicy.resolve(
            navigationNonce = 2,
            lastAppliedNonce = 1,
            initialGroup = SettingsGroup.ABOUT,
            initialSubPage = SettingsSubPage.NONE,
            rememberedGroup = SettingsGroup.ACCOUNT,
            rememberedSubPage = SettingsSubPage.NONE
        )

        assertTrue(res.isFromDeepLink)
        assertEquals(SettingsGroup.ABOUT, res.group)
        assertEquals(SettingsSubPage.NONE, res.subPage)
        assertEquals(2, res.appliedNonce)
    }

    @Test
    fun openingSettingsFromSidebarKeepsRememberedGroupAndSubPage() {
        val res = SettingsNavigationPolicy.resolve(
            navigationNonce = 2,
            lastAppliedNonce = 2,
            initialGroup = SettingsGroup.ABOUT,
            initialSubPage = SettingsSubPage.NONE,
            rememberedGroup = SettingsGroup.ADDONS,
            rememberedSubPage = SettingsSubPage.PLUGINS
        )

        assertFalse(res.isFromDeepLink)
        assertEquals(SettingsGroup.ADDONS, res.group)
        assertEquals(SettingsSubPage.PLUGINS, res.subPage)
        assertEquals(2, res.appliedNonce)
    }

    @Test
    fun savedStateRoundTripPreservesGroupSubPageAndAppliedNonceAcrossRecreation() {
        val encoded = SettingsNavigationPolicy.encodeSavedState(
            group = SettingsGroup.ADDONS,
            subPage = SettingsSubPage.PLUGINS,
            appliedNonce = 5
        )
        val (group, subPage, nonce) = SettingsNavigationPolicy.decodeSavedState(encoded)
        assertEquals(SettingsGroup.ADDONS, group)
        assertEquals(SettingsSubPage.PLUGINS, subPage)
        assertEquals(5, nonce)
    }
}
