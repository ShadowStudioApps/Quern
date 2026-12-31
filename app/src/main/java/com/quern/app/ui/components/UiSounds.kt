package com.quern.app.ui.components

import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.Modifier
import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.quern.app.R
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

internal val LocalUiSounds = staticCompositionLocalOf<UiSounds?> { null }

// One directional event can move focus through intermediate targets. Only sound the first move.
internal class UiSoundGate {
    private var pending: Long? = null
    private var lastMove = -100L
    private var lastSelect = -100L

    fun direction(now: Long) { pending = now }
    fun cancel() { pending = null }

    fun focus(now: Long): Boolean {
        val started = pending ?: return false
        cancel()
        if (now - started !in 0L..220L || now - lastMove < 90 || now - lastSelect < 90) return false
        lastMove = now
        return true
    }

    fun select(now: Long): Boolean {
        cancel()
        if (now - lastSelect < 90) return false
        lastSelect = now
        return true
    }
}

internal class UiSounds {
    private val gate = UiSoundGate()
    private var pool: SoundPool? = null
    private var moveId = 0
    private var selectId = 0
    // SoundPool calls go to the audio service, so they stay off the thread that draws focus moves.
    // One thread keeps play, stop and release in order.
    private var player: ExecutorService? = null
    @Volatile
    internal var stream = 0
        private set
    private var enabled = false

    fun resume(context: Context) {
        enabled = Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0
        if (!enabled || pool != null) return
        val effects = SoundPool.Builder()
            .setMaxStreams(1)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            ).build()
        pool = effects
        player = Executors.newSingleThreadExecutor()
        effects.setOnLoadCompleteListener { source, id, status ->
            if (source === pool && status == 0) {
                if (id == moveId) moveReady = true
                if (id == selectId) selectReady = true
            }
        }
        moveId = effects.load(context, R.raw.ui_navigate, 1)
        selectId = effects.load(context, R.raw.ui_select, 1)
    }

    private var moveReady = false
    private var selectReady = false

    fun pause() {
        enabled = false
        gate.cancel()
        val effects = pool ?: return
        player?.execute {
            if (stream != 0) effects.stop(stream)
            stream = 0
        }
    }

    fun release() {
        pause()
        val effects = pool ?: return
        pool = null
        player?.execute { effects.release() }
        player?.shutdown()
        player = null
        moveReady = false
        selectReady = false
    }

    fun key(event: KeyEvent) {
        if (!enabled || event.action != KeyEvent.ACTION_DOWN) return
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_TAB -> gate.direction(event.eventTime)
            else -> gate.cancel()
        }
    }

    fun focused() {
        if (enabled && gate.focus(SystemClock.uptimeMillis()) && moveReady) play(moveId)
    }

    fun selected() {
        if (enabled && gate.select(SystemClock.uptimeMillis()) && selectReady) play(selectId)
    }

    private fun play(id: Int) {
        val effects = pool ?: return
        player?.execute { stream = effects.play(id, 1f, 1f, 1, 0, 1f) }
    }
}

// Compose dialogs have their own window and do not pass keys through MainActivity.
@Composable
internal fun Modifier.dialogSoundKeys(): Modifier {
    val sounds = LocalUiSounds.current ?: return this
    return onPreviewKeyEvent { event ->
        sounds.key(event.nativeKeyEvent)
        false
    }
}

// Material controls emit releases for successful clicks and cancels for abandoned touches.
@Composable
internal fun rememberSoundInteractions(): MutableInteractionSource {
    val sounds = LocalUiSounds.current
    return remember(sounds) {
        val source = MutableInteractionSource()
        object : MutableInteractionSource by source {
            private fun feedback(interaction: Interaction) {
                when (interaction) {
                    is FocusInteraction.Focus -> sounds?.focused()
                    is PressInteraction.Release -> sounds?.selected()
                }
            }

            override suspend fun emit(interaction: Interaction) {
                source.emit(interaction)
                feedback(interaction)
            }

            override fun tryEmit(interaction: Interaction): Boolean =
                source.tryEmit(interaction).also { if (it) feedback(interaction) }
        }
    }
}
