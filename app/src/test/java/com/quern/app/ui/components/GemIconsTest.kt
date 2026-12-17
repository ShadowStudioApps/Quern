package com.quern.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorPath
import com.quern.app.domain.model.AppThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GemIconsTest {
    private fun build(icon: GemIcon, active: Boolean, theme: AppThemePreset) =
        buildGemIcon(icon, active, theme.gemHiColor, theme.accentColor, theme.gemLoColor)

    @Test
    fun everyIconBuildsInEveryThemeWithoutMirroring() {
        for (theme in AppThemePreset.entries) for (icon in GemIcon.entries) for (active in listOf(true, false)) {
            val vector = build(icon, active, theme)
            assertEquals(24f, vector.viewportWidth)
            assertFalse("$icon mirrors in Arabic", vector.autoMirror)
            assertTrue("$icon is empty", vector.root.toList().size >= 2)
            vector.root.filterIsInstance<VectorPath>().forEach { path ->
                assertTrue("$icon has an empty path", path.pathData.size >= 2)
                assertTrue(path.pathData.first() is PathNode.MoveTo)
            }
        }
    }

    @Test
    fun activeIconsDifferBetweenThemes() {
        for (icon in GemIcon.entries) {
            assertNotEquals(
                build(icon, true, AppThemePreset.RUBY).root,
                build(icon, true, AppThemePreset.EMERALD).root
            )
            assertNotEquals(
                buildGemIcon(icon, true, Color.White, Color.White, Color.White).root,
                buildGemIcon(icon, false, Color.White, Color.White, Color.White).root
            )
        }
    }
}