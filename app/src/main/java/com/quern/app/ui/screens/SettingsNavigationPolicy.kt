package com.quern.app.ui.screens

/**
 * Result of resolving Settings' target group and subpage synchronously during composition so
 * deep-links ("Manage Addons", "Sign in", etc.) never race with rail focus restoration.
 */
data class SettingsLinkResolution(
    val group: SettingsGroup,
    val subPage: SettingsSubPage,
    val appliedNonce: Int,
    val isFromDeepLink: Boolean
)

object SettingsNavigationPolicy {
    fun resolve(
        navigationNonce: Int,
        lastAppliedNonce: Int,
        initialGroup: SettingsGroup,
        initialSubPage: SettingsSubPage,
        rememberedGroup: SettingsGroup,
        rememberedSubPage: SettingsSubPage
    ): SettingsLinkResolution {
        return if (navigationNonce > lastAppliedNonce) {
            SettingsLinkResolution(
                group = initialGroup,
                subPage = initialSubPage,
                appliedNonce = navigationNonce,
                isFromDeepLink = true
            )
        } else {
            SettingsLinkResolution(
                group = rememberedGroup,
                subPage = rememberedSubPage,
                appliedNonce = lastAppliedNonce,
                isFromDeepLink = false
            )
        }
    }

    /** Serializes group, subpage, and applied nav nonce into a single saveable string. */
    fun encodeSavedState(group: SettingsGroup, subPage: SettingsSubPage, appliedNonce: Int): String =
        "${group.name}|${subPage.name}|$appliedNonce"

    fun decodeSavedState(raw: String): Triple<SettingsGroup, SettingsSubPage, Int> {
        val parts = raw.split('|')
        val group = SettingsGroup.fromStoredKey(parts.getOrNull(0).orEmpty())
        val subPage = runCatching {
            SettingsSubPage.valueOf(parts.getOrNull(1).orEmpty())
        }.getOrDefault(SettingsSubPage.NONE)
        val appliedNonce = parts.getOrNull(2)?.toIntOrNull() ?: 0
        return Triple(group, subPage, appliedNonce)
    }
}
