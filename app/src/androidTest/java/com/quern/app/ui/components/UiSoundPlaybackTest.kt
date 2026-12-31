package com.quern.app.ui.components

import androidx.compose.material3.TextButton
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.Column
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.quern.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UiSoundPlaybackTest {
    @Test fun remoteMoveBoundaryAndSelect() {
        val first = FocusRequester()
        var clicks = 0
        var focused = -1
        var target = Offset.Zero
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assumeTrue(Settings.System.getInt(activity.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0)
                activity.introGate.skip()
                activity.setContentView(ComposeView(activity).apply {
                    setContent {
                        CompositionLocalProvider(LocalUiSounds provides activity.uiSounds) {
                            Column {
                                Row {
                                    Text("A", Modifier.size(100.dp).focusRequester(first)
                                        .tvClickable(onFocused = { focused = 0 }) { clicks++ })
                                    Text("B", Modifier.size(100.dp)
                                        .tvClickable(onFocused = { focused = 1 }) { clicks++ })
                                }
                                TextButton(
                                    modifier = Modifier.onGloballyPositioned { target = it.boundsInWindow().center },
                                    interactionSource = rememberSoundInteractions(),
                                    onClick = { clicks++ }
                                ) { Text("Confirm") }
                            }
                        }
                    }
                })
            }
            // Let the window attach and both asynchronous SoundPool decodes complete.
            Thread.sleep(900)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            scenario.onActivity { first.requestFocus() }
            fun stream(): Int {
                var id = 0
                scenario.onActivity { id = it.uiSounds.stream }
                return id
            }
            fun key(code: Int) {
                instrumentation.sendKeyDownUpSync(code)
                instrumentation.waitForIdleSync()
                Thread.sleep(160)
            }
            assertEquals(0, stream())
            if (focused != 0) key(KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals("first tile focused", 0, focused)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            val move = stream()
            assertEquals("second tile focused", 1, focused)
            assertTrue("navigation sound started", move != 0)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals(move, stream())
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(1, clicks)
            val selected = stream()
            assertTrue(selected != 0 && selected != move)
            scenario.onActivity { activity ->
                val down = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, target.x, target.y, 0)
                    activity.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            instrumentation.waitForIdleSync()
            Thread.sleep(160)
            assertEquals(2, clicks)
            assertTrue("Material touch started a new sound", stream() != 0 && stream() != selected)
        }
    }
}
