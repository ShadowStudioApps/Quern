package com.quern.app.ui

import android.content.Context
import android.media.MediaPlayer
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import com.quern.app.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The intro plays only when the app is opened plainly: not on restore, links, Safe Mode or recovery. */
internal fun shouldPlayIntro(freshStart: Boolean, hasLink: Boolean, safeMode: Boolean, recovering: Boolean): Boolean =
    freshStart && !hasLink && !safeMode && !recovering

/** VIDEO: the movie plays. HANDOFF: it is turning into the app. DONE: the app alone. */
internal enum class IntroStage { VIDEO, HANDOFF, DONE }

/** Where the intro is, and which key presses belong to it. Any key except volume skips it. */
internal class IntroGate(show: Boolean, private val onSkip: () -> Unit = {}) {
    var stage by mutableStateOf(if (show) IntroStage.VIDEO else IntroStage.DONE)
        private set

    val visible: Boolean get() = stage != IntroStage.DONE

    private val held = HashSet<Int>()

    /** The video reached its still logo. */
    fun handoff() {
        if (stage == IntroStage.VIDEO) stage = IntroStage.HANDOFF
    }

    /** The intro played out; its sound may still be fading. */
    fun finish() {
        stage = IntroStage.DONE
    }

    /** The user does not want the rest, picture or sound. */
    fun skip() {
        if (!visible) return
        finish()
        onSkip()
    }

    /**
     * True when nothing else may see this event. The intro is skipped on key release, so the release
     * of the same press can't activate whatever appears behind it.
     */
    fun key(keyCode: Int, action: Int): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        ) return false
        if (action == KeyEvent.ACTION_DOWN && (visible || keyCode in held)) {
            held += keyCode
            return true
        }
        if (action == KeyEvent.ACTION_UP && held.remove(keyCode)) {
            skip()
            return true
        }
        // A release without a press is left over from the key that opened the app.
        return visible
    }
}

/** The video and its sound. It outlives the picture, so the sound can ring out over the app. */
internal class IntroPlayer {
    private var player: MediaPlayer? = null
    private var released = false

    var rendering by mutableStateOf(false)
        private set

    val positionMs: Int get() = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)

    fun play(context: Context, holder: SurfaceHolder, onEnded: () -> Unit, onFailed: () -> Unit) {
        if (released || player != null) return
        val media = MediaPlayer()
        player = media
        runCatching {
            context.resources.openRawResourceFd(R.raw.intro).use {
                media.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            media.setDisplay(holder)
            media.setOnPreparedListener { it.start() }
            media.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) rendering = true
                false
            }
            media.setOnCompletionListener {
                onEnded()
                release()
            }
            media.setOnErrorListener { _, _, _ ->
                onFailed()
                release()
                true
            }
            media.prepareAsync()
        }.onFailure {
            onFailed()
            release()
        }
    }

    fun detachDisplay() {
        runCatching { player?.setDisplay(null) }
    }

    fun release() {
        released = true
        val media = player ?: return
        player = null
        runCatching { media.release() }
    }
}

private const val START_LIMIT_MS = 2_500L
private const val PLAY_LIMIT_MS = 5_000L
// The picture is all but still from here, so the dissolve into the app's copy of it can begin.
private const val LOGO_AT_MS = 2_600
private const val FLIGHT_AT_MS = 2_900
private const val PICKER_LIMIT_MS = 1_500L
internal val IntroBackground = Color(0xFF05030D)

/**
 * Plays the intro over [app]. With [flies] (the launch picker will show) the app is composed behind
 * the video and the picker finishes the movie; otherwise the logo fades and the app follows.
 */
@Composable
internal fun IntroHost(
    gate: IntroGate,
    handoff: IntroHandoff,
    player: IntroPlayer,
    flies: Boolean,
    app: @Composable () -> Unit
) {
    var showVideo by remember { mutableStateOf(true) }
    var showStill by remember { mutableStateOf(false) }
    var showCover by remember { mutableStateOf(true) }
    val coverAlpha = remember { Animatable(1f) }
    val stillAlpha = remember { Animatable(0f) }
    val still = if (gate.visible) rememberStill(R.drawable.intro_still) else null

    LaunchedEffect(gate.stage) {
        when (gate.stage) {
            IntroStage.VIDEO -> {
                // Never hold the user on a dark screen: give up if the video doesn't start, or stalls.
                if (withTimeoutOrNull(START_LIMIT_MS) { snapshotFlow { player.rendering }.first { it } } == null) {
                    gate.skip()
                    return@LaunchedEffect
                }
                withTimeoutOrNull(PLAY_LIMIT_MS) {
                    while (player.positionMs < LOGO_AT_MS) withFrameNanos { }
                }
                gate.handoff()
            }
            IntroStage.HANDOFF -> {
                // Dissolve the video into its own last picture before the surface goes: a video
                // layer is not always rendered in the same shades as the app's own drawing.
                if (still != null) {
                    showStill = true
                    stillAlpha.animateTo(1f, tween(220))
                }
                showVideo = false
                repeat(2) { withFrameNanos { } }
                if (flies) {
                    if (withTimeoutOrNull(PICKER_LIMIT_MS) { snapshotFlow { handoff.pickerReady }.first { it } } != null) {
                        // The movement starts where it does in the video, in step with the sound.
                        withTimeoutOrNull(FLIGHT_AT_MS - LOGO_AT_MS.toLong()) {
                            while (player.positionMs in 1 until FLIGHT_AT_MS) withFrameNanos { }
                        }
                        showCover = false
                        val start = withFrameNanos { it }
                        while (handoff.elapsedMs < IntroTimeline.END_MS) {
                            withFrameNanos { handoff.elapsedMs = (it - start) / 1_000_000f }
                        }
                    }
                } else {
                    coverAlpha.animateTo(0f, tween(300))
                }
                gate.finish()
            }
            IntroStage.DONE -> handoff.complete()
        }
    }

    val composeApp by remember(flies) {
        derivedStateOf { !gate.visible || (flies && (player.rendering || gate.stage != IntroStage.VIDEO)) }
    }
    Box(Modifier.fillMaxSize(), propagateMinConstraints = true) {
        if (composeApp) app()
        // Stays until the very end so no tap reaches a profile while the logo is still on its way.
        if (gate.visible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = coverAlpha.value }
                    .background(if (showVideo || !flies) IntroBackground else Color.Transparent)
                    .pointerInput(Unit) { detectTapGestures { gate.skip() } },
                contentAlignment = Alignment.Center
            ) {
                if (showCover) {
                    Box(Modifier.aspectRatio(16f / 9f)) {
                        if (showVideo) {
                            IntroVideo(gate, player)
                        }
                        if (showStill && still != null) {
                            Image(
                                still,
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = stillAlpha.value }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IntroVideo(gate: IntroGate, player: IntroPlayer) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            SurfaceView(context).apply {
                isFocusable = false
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        player.play(context, holder, onEnded = gate::handoff, onFailed = gate::skip)
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        player.detachDisplay()
                    }
                })
            }
        }
    )
}

