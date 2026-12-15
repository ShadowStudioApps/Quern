package com.quern.app.data.local

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import com.quern.app.domain.model.AppSettings
import com.quern.app.ui.components.isTvHardware
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsStoreStartupTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = base.getSharedPreferences("settings_startup_test", Context.MODE_PRIVATE)
    private val context = object : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
    }
    private val tv = isTvHardware(context)
    private val defaults = AppSettings(matchFrameRate = tv, sidebarAutoHide = tv)

    @Test fun emptyPreferencesLoadDefaults() {
        assertTrue(prefs.edit().clear().commit())
        val store = SettingsStore(context)
        store.flushBlocking()
        assertEquals(defaults, store.settings.value)
        assertTrue(prefs.getBoolean("amoled_mode_v1", false))
    }

    @Test fun resetThenReconstructLoadsDefaults() {
        assertTrue(prefs.edit().clear().commit())
        val store = SettingsStore(context)
        store.update { it.copy(amoledPureBlack = true) }
        store.flushBlocking()
        assertTrue(prefs.getBoolean("amoled_black", false))
        store.reset()
        assertTrue(prefs.all.isEmpty())
        val restarted = SettingsStore(context)
        restarted.flushBlocking()
        assertEquals(defaults, restarted.settings.value)
        assertTrue(prefs.getBoolean("amoled_mode_v1", false))
    }
}
