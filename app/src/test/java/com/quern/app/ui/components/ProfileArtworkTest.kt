package com.quern.app.ui.components

import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileArtworkTest {

    /** Every key a released version could have saved on a profile. */
    private val releasedAvatarKeys = listOf(
        "alien", "anchor", "artist", "astronaut", "aurora", "baby", "baseball_cap", "basketball", "bear", "bee", "bird", "bolt", "boy_mint", "bunny", "butterfly", "cake", "castle", "cat", "chef", "compass", "cook", "cow", "crown", "crystal_head", "detective", "diamond", "dog", "dragon", "eagle", "eagle_blue", "elder", "elephant", "elf", "family", "flower", "football", "fox", "frog", "gamer", "genie", "ghost", "girl_apricot", "girl_lilac", "head_crimson", "headphones", "heart", "icecream", "king", "koala", "lamassu", "lion", "mage", "man_beard", "man_flaxen", "man_navy", "man_paprika", "mask_aurora", "mask_jade", "mask_ruby", "moon", "movie", "music", "ninja", "octopus", "orbit", "owl", "palette", "panda", "panther", "paw", "pegasus", "penguin", "person_adam", "person_amara", "person_bob", "person_bun", "person_cap", "person_clara", "person_classic", "person_glasses", "person_hana", "person_karim", "person_kenji", "person_layla", "person_leo", "person_maya", "person_nora", "person_samira", "person_sara", "person_shades", "person_tariq", "person_yara", "person_zayd", "phoenix", "pig", "prism", "punk", "queen", "rabbit", "robot", "rocket", "ruby", "scientist", "sparkle", "star", "sun", "superhero", "teen_glasses", "tiger", "tree", "unicorn", "vampire", "viking", "wave", "whale", "wizard", "wolf", "woman_afro", "woman_amethyst", "woman_blue", "woman_hijab", "woman_orchid", "woman_peacock", "woman_rose", "woman_scarlet", "woman_vanilla"
    )

    @Test
    fun everyReleasedAvatarKeyStillHasAPicture() {
        assertEquals(emptyList<String>(), releasedAvatarKeys.filter { profileAvatarFor(it) == null })
    }

    @Test
    fun avatarKeysAreUnique() {
        assertEquals(ProfileAvatarSet.size, ProfileAvatarSet.map { it.key }.toSet().size)
    }

    @Test
    fun animalKeysFromEarlierVersionsShowTheirOwnAnimalAgain() {
        listOf("panther", "eagle", "dragon", "penguin", "cat", "fox", "bear", "pegasus", "lion", "unicorn", "bunny", "owl", "eagle_blue", "wolf", "phoenix", "koala", "frog", "dog", "panda", "elephant", "cow", "pig").forEach { key ->
            assertEquals(key, profileAvatarFor(key)?.key)
        }
    }

    @Test
    fun anyChosenWallpaperCountsAsCustom() {
        ProfileBackgroundSet.forEach { preset ->
            assertTrue(preset.key, profile(preset.key).hasCustomBackground())
        }
    }

    @Test
    fun noChoiceOrRemovedWallpaperFollowsTheTheme() {
        listOf(null, "", "midnight", "nebula", "obsidian").forEach { key ->
            assertFalse(key.toString(), profile(key).hasCustomBackground())
        }
    }

    @Test
    fun tenOptionalScenesHaveDistinctLandscapeAndPortraitResources() {
        val scenes = ProfileBackgroundSet.filter { it.key.startsWith("vivid_") }
        assertEquals(10, scenes.size)
        assertEquals(10, scenes.map { it.key }.distinct().size)
        assertEquals(20, scenes.flatMap { listOf(it.artwork.landscape, it.artwork.portrait) }.distinct().size)
        scenes.forEach { assertEquals(it, profileBackgroundFor(it.key)) }
        assertEquals("crystal_ruby", profileBackgroundFor(null).key)
    }

    @Test
    fun everySceneAndCrystalHasAColorAndLandscapesHaveNone() {
        ProfileBackgroundSet.forEach { preset ->
            val color = AppThemePreset.forBackground(preset.key)
            if (preset.key.startsWith("land_")) assertNull(preset.key, color)
            else assertNotNull(preset.key, color)
        }
    }

    private fun profile(backgroundKey: String?) =
        UserProfile(id = "p", name = "P", avatarColorHex = 0xFF345372L, backgroundKey = backgroundKey)
}
