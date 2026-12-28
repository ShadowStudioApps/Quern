package com.quern.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppThemePresetTest {

    @Test
    fun entriesOrderAndDefaults_matchSixCrystalThemes() {
        assertEquals(
            listOf(
                AppThemePreset.RUBY,
                AppThemePreset.AMETHYST,
                AppThemePreset.AURORA,
                AppThemePreset.AMBER,
                AppThemePreset.EMERALD,
                AppThemePreset.ROSE_GOLD
            ),
            AppThemePreset.entries
        )
        assertEquals(AppThemePreset.AMETHYST, AppSettings().theme)
        assertEquals(AppSettings().theme.matchingIcon, AppSettings().appIcon)
        assertEquals("Sunset", AppThemePreset.AMBER.displayNameEn)
        assertEquals("الغروب", AppThemePreset.AMBER.displayNameAr)
        assertEquals("amber", AppThemePreset.AMBER.id)
        for (preset in AppThemePreset.entries) {
            assertEquals(0xFF070910L, preset.onAccentHex)
            assertEquals(preset.focusRingHex, preset.gemHiHex)
        }
    }

    @Test
    fun choosingEitherColorPairsThemeAndIconWithoutTouchingWallpapers() {
        val settings = AppSettings(profiles = listOf(
            UserProfile("main", "One", 0xFF345372L, backgroundKey = "vivid_rain"),
            UserProfile("second", "Two", 0xFF345372L, backgroundUrl = "https://example.com/bg.jpg")
        ))
        for (preset in AppThemePreset.entries) {
            assertEquals(preset.displayNameEn, preset.matchingIcon.displayNameEn)
            val themed = settings.withCrystalTheme(preset)
            assertEquals(preset, themed.theme)
            assertEquals(preset.matchingIcon, themed.appIcon)
            assertEquals(settings.profiles, themed.profiles)
            assertEquals(themed, settings.withLauncherIcon(preset.matchingIcon))
            val custom = settings.copy(activeProfileId = "second")
            assertEquals(settings.profiles, custom.withCrystalTheme(preset).profiles)
        }
    }

    @Test
    fun choosingAWallpaperAppliesItsColorToThemeAndIcon() {
        val settings = AppSettings(profiles = listOf(
            UserProfile("main", "One", 0xFF345372L, backgroundUrl = "https://example.com/bg.jpg"),
            UserProfile("second", "Two", 0xFF345372L, backgroundKey = "vivid_rain")
        ), activeProfileId = "main")

        val forest = settings.withProfileBackground("main", "vivid_forest")
        assertEquals(AppThemePreset.EMERALD, forest.theme)
        assertEquals(AppThemePreset.EMERALD.matchingIcon, forest.appIcon)
        assertEquals("vivid_forest", forest.activeProfile.backgroundKey)
        assertNull(forest.activeProfile.backgroundUrl)
        assertEquals(settings.profiles[1], forest.profiles[1])

        val ruby = forest.withProfileBackground("main", "crystal_ruby")
        assertEquals(AppThemePreset.RUBY, ruby.theme)
        assertEquals("crystal_ruby", ruby.activeProfile.backgroundKey)

        val landscape = forest.withProfileBackground("main", "land_amber_dunes")
        assertEquals(AppThemePreset.EMERALD, landscape.theme)
        assertEquals(forest.appIcon, landscape.appIcon)
        assertEquals("land_amber_dunes", landscape.activeProfile.backgroundKey)
    }

    @Test
    fun aCrystalSavedByTheThemeFollowsTheNextTheme() {
        // What 1.18 stored after the user picked the Ruby theme.
        val upgraded = AppSettings(
            theme = AppThemePreset.RUBY,
            profiles = listOf(UserProfile("main", "One", 0xFF345372L, backgroundKey = "crystal_ruby")),
            activeProfileId = "main"
        )
        assertNull(upgraded.withCrystalTheme(AppThemePreset.EMERALD).activeProfile.backgroundKey)

        val otherCrystal = upgraded.copy(theme = AppThemePreset.AMBER)
        assertEquals(
            "crystal_ruby",
            otherCrystal.withCrystalTheme(AppThemePreset.EMERALD).activeProfile.backgroundKey
        )
    }

    @Test
    fun fromStored_mapsCurrentNewKeys() {
        for (preset in AppThemePreset.entries) {
            assertEquals(preset, AppThemePreset.fromStored(preset.name))
            assertEquals(preset, AppThemePreset.fromStored(preset.name.lowercase()))
            assertEquals(preset, AppThemePreset.fromStored(preset.name, "THEME_DEFAULT"))
        }
    }

    @Test
    fun fromStored_mapsRetiredThemesAutomatically() {
        assertEquals(AppThemePreset.RUBY, AppThemePreset.fromStored("ONYX"))
        assertEquals(AppThemePreset.AURORA, AppThemePreset.fromStored("SLATE"))
        assertEquals(AppThemePreset.AMETHYST, AppThemePreset.fromStored("SILVER"))
        assertEquals(AppThemePreset.AURORA, AppThemePreset.fromStored("SAPPHIRE"))
    }

    @Test
    fun fromStored_mapsLegacyThemeKeysAndAccents() {
        assertEquals(AppThemePreset.RUBY, AppThemePreset.fromStored("GLOSSY_BLACK"))
        assertEquals(AppThemePreset.RUBY, AppThemePreset.fromStored("CRIMSON"))
        assertEquals(AppThemePreset.AURORA, AppThemePreset.fromStored("LIGHT_DARK_BLUE"))
        assertEquals(AppThemePreset.AURORA, AppThemePreset.fromStored("OCEAN_BLUE"))
        assertEquals(AppThemePreset.AURORA, AppThemePreset.fromStored("MIDNIGHT_CONSOLE"))
        assertEquals(AppThemePreset.AMETHYST, AppThemePreset.fromStored("LIGHT_GRAY"))
        assertEquals(AppThemePreset.AMETHYST, AppThemePreset.fromStored("OBSIDIAN_VIOLET"))
        assertEquals(AppThemePreset.AMBER, AppThemePreset.fromStored("AMBER_GOLD"))
        assertEquals(AppThemePreset.AMBER, AppThemePreset.fromStored("EMBER"))
        assertEquals(AppThemePreset.AMBER, AppThemePreset.fromStored("SUNSET"))
        assertEquals(AppThemePreset.ROSE_GOLD, AppThemePreset.fromStored("ROSEGOLD"))

        // Legacy accent overrides on AURORA and EMERALD
        assertEquals(AppThemePreset.RUBY, AppThemePreset.fromStored("AURORA", "CRIMSON"))
        assertEquals(AppThemePreset.EMERALD, AppThemePreset.fromStored("AURORA", "EMERALD"))
        assertEquals(AppThemePreset.AMETHYST, AppThemePreset.fromStored("AURORA", "OBSIDIAN_VIOLET"))
        assertEquals(AppThemePreset.AMETHYST, AppThemePreset.fromStored("AURORA", "ICE_GRAY"))
        assertEquals(AppThemePreset.AMBER, AppThemePreset.fromStored("AURORA", "AMBER_GOLD"))

        assertEquals(AppThemePreset.RUBY, AppThemePreset.fromStored("EMERALD", "CRIMSON"))
        assertEquals(AppThemePreset.AMETHYST, AppThemePreset.fromStored("EMERALD", "OBSIDIAN_VIOLET"))
        assertEquals(AppThemePreset.AURORA, AppThemePreset.fromStored("EMERALD", "OCEAN_BLUE"))
        assertEquals(AppThemePreset.EMERALD, AppThemePreset.fromStored("EMERALD", "THEME_DEFAULT"))
        assertEquals(AppThemePreset.EMERALD, AppThemePreset.fromStored("EMERALD", null))
    }

    @Test
    fun fromStored_returnsNullForMissingOrUnknown() {
        assertNull(AppThemePreset.fromStored(null))
        assertNull(AppThemePreset.fromStored(""))
        assertNull(AppThemePreset.fromStored("UNKNOWN_THEME"))
        assertNull(AppThemePreset.fromStored("UNKNOWN_THEME", "THEME_DEFAULT"))
    }

    @Test
    fun migrateBackgroundKey_mapsRetiredCrystalsAndPreservesOthers() {
        // Retired crystal keys
        assertEquals("crystal_ruby", AppThemePreset.migrateBackgroundKey("crystal_onyx"))
        assertEquals("crystal_aurora", AppThemePreset.migrateBackgroundKey("crystal_slate"))
        assertEquals("crystal_amethyst", AppThemePreset.migrateBackgroundKey("crystal_silver"))
        assertEquals("crystal_aurora", AppThemePreset.migrateBackgroundKey("crystal_sapphire"))

        // Current crystal keys stay untouched
        for (preset in AppThemePreset.entries) {
            assertEquals(preset.backgroundKey, AppThemePreset.migrateBackgroundKey(preset.backgroundKey))
        }

        // Code-drawn backgrounds stay untouched (note: "aurora" != "crystal_aurora")
        val codeDrawn = listOf("midnight", "ember", "aurora", "orchid", "tide", "dune", "nebula", "monsoon", "obsidian")
        for (key in codeDrawn) {
            assertEquals(key, AppThemePreset.migrateBackgroundKey(key))
        }

        // Missing or unknown stay untouched
        assertNull(AppThemePreset.migrateBackgroundKey(null))
        assertEquals("", AppThemePreset.migrateBackgroundKey(""))
        assertEquals("custom_unknown", AppThemePreset.migrateBackgroundKey("custom_unknown"))
    }

    @Test
    fun migrateProfiles_convertsAllProfilesWithoutTouchingCustomImageOrCodeDrawn() {
        val profiles = listOf(
            UserProfile(id = "p1", name = "One", avatarColorHex = 0xFF345372L, backgroundKey = "crystal_onyx"),
            UserProfile(id = "p2", name = "Two", avatarColorHex = 0xFF345372L, backgroundKey = "crystal_slate"),
            UserProfile(id = "p3", name = "Three", avatarColorHex = 0xFF345372L, backgroundKey = "crystal_silver"),
            UserProfile(id = "p4", name = "Four", avatarColorHex = 0xFF345372L, backgroundKey = "crystal_sapphire"),
            UserProfile(id = "p5", name = "Five", avatarColorHex = 0xFF345372L, backgroundKey = "aurora"),
            UserProfile(id = "p6", name = "Six", avatarColorHex = 0xFF345372L, backgroundKey = "midnight", backgroundUrl = "https://example.com/bg.jpg")
        )
        val migrated = profiles.map { it.copy(backgroundKey = AppThemePreset.migrateBackgroundKey(it.backgroundKey)) }
        assertEquals("crystal_ruby", migrated[0].backgroundKey)
        assertEquals("crystal_aurora", migrated[1].backgroundKey)
        assertEquals("crystal_amethyst", migrated[2].backgroundKey)
        assertEquals("crystal_aurora", migrated[3].backgroundKey)
        assertEquals("aurora", migrated[4].backgroundKey)
        assertEquals("midnight", migrated[5].backgroundKey)
        assertEquals("https://example.com/bg.jpg", migrated[5].backgroundUrl)
    }
}
