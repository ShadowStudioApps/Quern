package com.quern.app.domain.model

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test

class AppIconOptionTest {
    private val aliases: Map<String, Boolean> = run {
        val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        val nodes = xml.getElementsByTagName("activity-alias")
        (0 until nodes.length).associate { i ->
            val attributes = nodes.item(i).attributes
            "com.quern.app" + attributes.getNamedItem("android:name").nodeValue to
                attributes.getNamedItem("android:enabled").nodeValue.toBoolean()
        }
    }

    @Test
    fun everyOptionHasItsOwnAlias() {
        assertEquals(aliases.keys, AppIconOption.entries.map { it.aliasName }.toSet())
        assertEquals(aliases.size, AppIconOption.entries.size)
    }

    @Test
    fun onlyTheDefaultIconStartsEnabled() {
        assertEquals(setOf(AppSettings().appIcon.aliasName), aliases.filterValues { it }.keys)
        assertEquals("Amethyst", AppSettings().appIcon.displayNameEn)
    }

    @Test
    fun oldLocalAndSyncedChoicesKeepTheirColors() {
        assertEquals("Ruby", AppIconOption.fromStorageKey("AMOLED")?.displayNameEn)
        assertEquals("Amethyst", AppIconOption.fromStorageKey("LIGHT_GRAY")?.displayNameEn)
        AppIconOption.entries.forEach { option ->
            assertEquals(option, AppIconOption.fromStorageKey(option.storageKey))
        }
        assertEquals(null, AppIconOption.fromStorageKey(null))
        assertEquals(null, AppIconOption.fromStorageKey("unknown"))
    }

    /** A renamed or removed alias makes the app disappear from the launcher of anyone using it. */
    @Test
    fun releasedAliasesKeepTheirNames() {
        val released = mapOf(
            "SLATE_BLUE" to "com.quern.app.IconSlateBlue",
            "LIGHT_GRAY" to "com.quern.app.IconLightGray",
            "AMOLED" to "com.quern.app.IconAmoled",
            "OCEAN_BLUE" to "com.quern.app.IconOceanBlue",
            "AURORA_GRADIENT" to "com.quern.app.IconAuroraGradient",
            "SUNSET_GRADIENT" to "com.quern.app.IconSunsetGradient"
        )
        assertEquals(released, AppIconOption.entries.associate { it.name to it.aliasName }.filterKeys { it in released })
    }
}
