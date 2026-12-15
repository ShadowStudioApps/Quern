package com.quern.app.player

import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.quern.app.MainActivity
import com.quern.app.domain.model.AppLanguage
import com.quern.app.domain.model.Episode
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.theme.QuernTheme
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerEpisodePanelTest {
    @Test fun focusStartsOnCurrentAndDownSelectsFollowingEpisode() = checkPanel(false)

    @Test fun upEntersSelectedMiddleSeasonWithoutChangingList() = checkPanel(true)

    private fun checkPanel(checkSeason: Boolean) {
        val args = InstrumentationRegistry.getArguments()
        val compact = args.getString("layout") == "phone"
        val arabic = args.getString("language") == "ar"
        val layout = if (compact) QuernLayoutClass.COMPACT else QuernLayoutClass.TV
        val language = if (arabic) AppLanguage.ARABIC else AppLanguage.ENGLISH
        val rows = (0..3).flatMap { s -> (1..12).map { n ->
            Episode("$s-$n", s, n, if (arabic) "عنوان تجريبي $n" else "Sample title $n")
        } }
        val result = AtomicReference<String>()
        val inst = InstrumentationRegistry.getInstrumentation()
        val options = android.os.Bundle().apply { putInt("android.activity.windowingMode", 1) }
        ActivityScenario.launch(MainActivity::class.java, options).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContentView(ComposeView(activity).apply {
                    setContent {
                        QuernTheme(language = language) {
                            CompositionLocalProvider(LocalQuernLayout provides layout) {
                                Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                                    listOf(Color(0xFF1A2641), Color(0xFF805C74), Color(0xFF0A1323)))))
                                PlayerEpisodePanel(rows, if (checkSeason) "2-1" else "2-5", setOf("2-6", "2-8"), mapOf("2-7" to .56f),
                                    false, false, EpisodeSwitchState(), { result.set("closed") }, { result.set(it.id) })
                            }
                        }
                    }
                })
            }
            inst.waitForIdleSync()
            Thread.sleep(1200)
            if (!checkSeason && args.getString("capture") == "yes") {
                val screen = inst.uiAutomation.takeScreenshot()
                File(inst.targetContext.cacheDir, "episode-panel.png").outputStream().use {
                    screen.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            if (checkSeason) {
                val automation = inst.uiAutomation
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                inst.waitForIdleSync()
                Thread.sleep(300)
                fun focusedNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                    for (index in 0 until node.childCount) {
                        node.getChild(index)?.let { focusedNode(it) }?.let { return it }
                    }
                    return node.takeIf { it.isFocused }
                }
                fun labelOf(node: AccessibilityNodeInfo): String =
                    node.text?.toString() ?: (0 until node.childCount).joinToString("") {
                        node.getChild(it)?.let(::labelOf).orEmpty()
                    }
                fun assertSeason(number: Int) {
                    if (android.os.Build.VERSION.SDK_INT >= 33) automation.clearCache()
                    val label = automation.rootInActiveWindow?.let(::focusedNode)?.let(::labelOf).orEmpty()
                    assertEquals("Focused season: $label", number, label.lastOrNull()?.digitToIntOrNull())
                }
                fun press(key: Int) {
                    inst.sendKeyDownUpSync(key)
                    inst.waitForIdleSync()
                    Thread.sleep(300)
                }
                assertSeason(2)
                press(KeyEvent.KEYCODE_DPAD_UP) // Close
                press(KeyEvent.KEYCODE_DPAD_DOWN)
                assertSeason(2)
                press(if (arabic) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
                assertSeason(3)
                press(if (arabic) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
                assertSeason(2)
            }
            inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            inst.waitForIdleSync()
            Thread.sleep(250)
            if (checkSeason) {
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                inst.waitForIdleSync()
                Thread.sleep(250)
            }
            inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            inst.waitForIdleSync()
            assertEquals(if (checkSeason) "2-2" else "2-6", result.get())
        }
    }
}
