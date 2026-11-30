package com.quern.app.data.local

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.quern.app.domain.model.AppIconOption

/**
 * Dynamically changes the external Android Phone & Android TV launcher icon + TV banner
 * using PackageManager activity-alias switching.
 */
object AppIconManager {
    private const val PREFS_NAME = "quern_app_icon_state"
    private const val KEY_APPLIED_ICON = "applied_icon"
    private val applyLock = Any()

    fun needsApply(context: Context, selected: AppIconOption): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_APPLIED_ICON, null) != selected.name
    }

    /**
     * Serializes PackageManager alias updates and always reconciles against the latest saved
     * selection from [currentSelection], preventing overlapping startup/onStop calls from
     * applying a stale icon or leaving multiple aliases enabled.
     */
    fun reconcileSavedIcon(context: Context, currentSelection: () -> AppIconOption) {
        if (!needsApply(context, currentSelection())) return
        synchronized(applyLock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            var appliedInPm: String? = prefs.getString(KEY_APPLIED_ICON, null)
            while (true) {
                val selected = currentSelection()
                if (appliedInPm == selected.name) {
                    if (prefs.getString(KEY_APPLIED_ICON, null) != selected.name) {
                        prefs.edit().putString(KEY_APPLIED_ICON, selected.name).apply()
                    }
                    return
                }
                // Clear cached applied_icon before mutating aliases so neither an ABA change
                // nor an interruption mid-switch can rely on a stale pre-mutation value.
                prefs.edit().remove(KEY_APPLIED_ICON).apply()
                applyAliasesLocked(context, selected)
                appliedInPm = selected.name
                prefs.edit().putString(KEY_APPLIED_ICON, selected.name).apply()
                if (currentSelection() == selected) return
            }
        }
    }

    fun applySavedIcon(context: Context, selected: AppIconOption) {
        reconcileSavedIcon(context) { selected }
    }

    private fun applyAliasesLocked(context: Context, selected: AppIconOption) {
        val pm = context.packageManager
        val pkg = context.packageName
        val target = ComponentName(pkg, selected.aliasName)
        // Enable the target before changing any other launcher entry.
        if (!pm.isAliasEnabled(target)) {
            pm.setComponentEnabledSetting(
                target,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
        AppIconOption.entries.forEach { option ->
            if (option != selected) {
                val alias = ComponentName(pkg, option.aliasName)
                if (pm.isAliasEnabled(alias)) {
                    pm.setComponentEnabledSetting(
                        alias,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            }
        }
    }

    private fun PackageManager.isAliasEnabled(alias: ComponentName): Boolean =
        when (getComponentEnabledSetting(alias)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ->
                getActivityInfo(alias, PackageManager.MATCH_DISABLED_COMPONENTS).enabled
            else -> false
        }
}
