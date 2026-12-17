package com.quern.app.data.sync

import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.UserProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ThemeConversionSyncTest {
    private fun values(theme: String, language: String = "EN", seekPreview: Boolean? = true): JsonObject =
        buildJsonObject {
            put("language", language)
            put("theme", theme)
            put("accentColor", "THEME_DEFAULT")
            if (seekPreview != null) put("seekPreviewImagesEnabled", seekPreview)
            put("showRatingBadges", true)
        }

    private fun rebase(saved: JsonObject?, converted: JsonObject, storedTheme: String) =
        ThemeConversionSync.rebasedHash(
            saved?.toString().orEmpty(),
            ThemeConversionSync.settingsBefore(converted, storedTheme).map { it.toString() },
            converted.toString()
        )

    @Test
    fun cleanSettingsAdoptTheConvertedThemeWithoutUploading() {
        val converted = values("RUBY")
        val adopted = rebase(values("ONYX"), converted, "ONYX")
        assertEquals(converted.toString(), adopted)
        assertEquals(false, PasswordRecovery.dirty(converted.toString(), adopted!!))
        // The next real edit still differs from what was adopted.
        assertEquals(true, PasswordRecovery.dirty(values("EMERALD").toString(), adopted))
    }

    @Test
    fun cleanSettingsLastSyncedByV114AreRecognised() {
        val converted = values("AURORA")
        assertEquals(converted.toString(), rebase(values("SLATE", seekPreview = null), converted, "SLATE"))
    }

    @Test
    fun pendingEditMadeBeforeTheUpdateStaysDirty() {
        assertNull(rebase(values("ONYX", language = "EN"), values("RUBY", language = "AR"), "ONYX"))
        // The theme itself was the unsaved edit.
        assertNull(rebase(values("AMBER"), values("RUBY"), "ONYX"))
    }

    @Test
    fun signedOutDeviceAndSecondStartChangeNothing() {
        val converted = values("RUBY")
        assertNull(rebase(null, converted, "ONYX"))
        assertNull(rebase(converted, converted, "ONYX"))
    }

    @Test
    fun detectsOnlyRetiredThemesAndBackgrounds() {
        val old = UserProfile("a", "A", 1L, backgroundKey = "crystal_onyx")
        val new = old.copy(backgroundKey = AppThemePreset.migrateBackgroundKey(old.backgroundKey))
        val custom = old.copy(backgroundKey = "aurora", backgroundUrl = "https://example.com/a.jpg")

        val both = ThemeConversionSync.detect("SLATE", listOf(old),
            AppSettings(theme = AppThemePreset.AURORA, profiles = listOf(new)))
        assertEquals("SLATE", both?.storedTheme)
        assertEquals(listOf(old), both?.storedProfiles)

        val profilesOnly = ThemeConversionSync.detect("EMERALD", listOf(old),
            AppSettings(theme = AppThemePreset.EMERALD, profiles = listOf(new)))
        assertNotNull(profilesOnly)
        assertNull(profilesOnly?.storedTheme)

        // Converted data on the second start, a fresh install and untouched choices need nothing.
        assertNull(ThemeConversionSync.detect("AURORA", listOf(new),
            AppSettings(theme = AppThemePreset.AURORA, profiles = listOf(new))))
        assertNull(ThemeConversionSync.detect(null, AppSettings().profiles, AppSettings()))
        assertNull(ThemeConversionSync.detect("AMBER", listOf(custom),
            AppSettings(theme = AppThemePreset.AMBER, profiles = listOf(custom))))
    }

    @Test
    fun everyRetiredThemeNameConvertsToAnotherTheme() {
        listOf("ONYX", "SLATE", "SILVER", "SAPPHIRE").forEach { name ->
            val theme = AppThemePreset.fromStored(name)!!
            assertEquals(name, ThemeConversionSync.detect(name, AppSettings().profiles, AppSettings(theme = theme))?.storedTheme)
        }
    }
}