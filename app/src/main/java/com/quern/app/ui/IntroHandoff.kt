package com.quern.app.ui

import android.content.res.Resources
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.quern.app.R
import com.quern.app.ui.components.QuernBrandMark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What the intro video hands to the "Who's watching?" picker: the video stops on the full logo and
 * the picker itself finishes the movie with the real profiles. [active] while the intro still owns
 * the picker's look; [elapsedMs] counts from the video's last picture.
 */
@Stable
internal class IntroHandoff {
    var active by mutableStateOf(false)
    var elapsedMs by mutableFloatStateOf(0f)

    /** The picker is laid out behind the video and can take over without a gap. */
    var pickerReady by mutableStateOf(false)

    fun begin() {
        elapsedMs = 0f
        pickerReady = false
        active = true
    }

    fun complete() {
        elapsedMs = IntroTimeline.END_MS
        active = false
    }
}

internal val LocalIntroHandoff = staticCompositionLocalOf { IntroHandoff() }

/**
 * Timings measured frame by frame on the source video, in ms after its last still picture.
 * Every value runs 0 → 1, except [plate] and [wordmark] which fade out.
 */
internal object IntroTimeline {
    const val END_MS = 1_100f
    private val SineInOut = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)
    private val CubicOut = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

    private fun progress(ms: Float, start: Float, duration: Float) = ((ms - start) / duration).coerceIn(0f, 1f)

    fun mark(ms: Float) = SineInOut.transform(progress(ms, 100f, 755f))
    fun title(ms: Float) = SineInOut.transform(progress(ms, 70f, 650f))
    fun plate(ms: Float) = 1f - SineInOut.transform(progress(ms, 100f, 620f))
    fun wordmark(ms: Float) = 1f - progress(ms, 0f, 400f)

    /** The profiles arrive one after another, rising into place. */
    fun item(ms: Float, index: Int) = CubicOut.transform(progress(ms, 330f + 70f * index.coerceAtMost(5), 420f))
}

/** Where the video draws things, as fractions of its 1920×1080 frame. */
internal object IntroArt {
    const val MARK_CENTRE_X = 960f / 1920f
    const val MARK_CENTRE_Y = 458f / 1080f
    const val MARK_WIDTH = 240f / 1920f
    const val WORDMARK_LEFT = 786f / 1920f
    const val WORDMARK_TOP = 624f / 1080f
    const val WORDMARK_WIDTH = 370f / 1920f
    const val WORDMARK_HEIGHT = 92f / 1080f
    const val WORDMARK_RISE = 22f / 1080f
}

/** A full-screen still decoded off the UI thread, or null while it loads. */
@Composable
internal fun rememberStill(@DrawableRes id: Int): ImageBitmap? {
    val resources: Resources = LocalContext.current.resources
    val bitmap by produceState<ImageBitmap?>(initialValue = null, id) {
        value = withContext(Dispatchers.Default) {
            BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })?.asImageBitmap()
        }
    }
    return bitmap
}

/** The video's last picture without its logo: the horizon and the wordmark, both on their way out. */
@Composable
internal fun IntroPlate(intro: IntroHandoff, plate: ImageBitmap, wordmark: ImageBitmap) {
    Canvas(Modifier.fillMaxSize()) {
        val ms = intro.elapsedMs
        // The same 16:9 box the video played in.
        val height = min(size.height, size.width * 9f / 16f)
        val width = height * 16f / 9f
        val left = (size.width - width) / 2f
        val top = (size.height - height) / 2f
        val fade = IntroTimeline.plate(ms)
        if (fade > 0f) {
            clipRect(left, top, left + width, top + height, ClipOp.Difference) {
                drawRect(IntroBackground, alpha = fade)
            }
            drawImage(
                image = plate,
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(width.roundToInt(), height.roundToInt()),
                alpha = fade,
                filterQuality = FilterQuality.Medium
            )
        }
        val word = IntroTimeline.wordmark(ms)
        if (word > 0f) {
            val rise = IntroArt.WORDMARK_RISE * height * (1f - word)
            drawImage(
                image = wordmark,
                dstOffset = IntOffset(
                    (left + IntroArt.WORDMARK_LEFT * width).roundToInt(),
                    (top + IntroArt.WORDMARK_TOP * height - rise).roundToInt()
                ),
                dstSize = IntSize(
                    (IntroArt.WORDMARK_WIDTH * width).roundToInt(),
                    (IntroArt.WORDMARK_HEIGHT * height).roundToInt()
                ),
                alpha = word,
                filterQuality = FilterQuality.Medium
            )
        }
    }
}

/**
 * The app's mark above the picker. While the intro hands over it starts where the video left its
 * logo, the same size, and flies into place.
 */
@Composable
internal fun IntroBrandMark(size: Dp, intro: IntroHandoff, flying: Boolean, screen: Rect, launch: Boolean) {
    var home by remember { mutableStateOf(Rect.Zero) }
    Box(
        modifier = Modifier
            .size(size)
            .onGloballyPositioned { home = it.boundsInWindow() }
            .graphicsLayer {
                if (!flying || home.isEmpty || screen.isEmpty) return@graphicsLayer
                val progress = IntroTimeline.mark(intro.elapsedMs)
                val videoHeight = min(screen.height, screen.width * 9f / 16f)
                val videoWidth = videoHeight * 16f / 9f
                // QuernBrandMark draws the 432 px artwork at twice its layout size; the Q's opaque
                // box is 191 px of it and sits (2.5, 0.5) off the centre.
                val drawn = this.size.width * 2f
                val startScale = videoWidth * IntroArt.MARK_WIDTH / (drawn * 191f / 432f)
                val startX = screen.center.x + (IntroArt.MARK_CENTRE_X - 0.5f) * videoWidth
                val startY = screen.center.y + (IntroArt.MARK_CENTRE_Y - 0.5f) * videoHeight
                val scale = startScale + (1f - startScale) * progress
                scaleX = scale
                scaleY = scale
                translationX = (startX - home.center.x - drawn * 2.5f / 432f * startScale) * (1f - progress)
                translationY = (startY - home.center.y - drawn * 0.5f / 432f * startScale) * (1f - progress)
            },
        contentAlignment = Alignment.Center
    ) {
        // At launch it stays the video's own purple mark; elsewhere it follows the theme.
        if (launch) {
            QuernBrandMark(size = size, resId = R.mipmap.prism_icon_glossy_foreground)
        } else {
            QuernBrandMark(size = size)
        }
    }
}

/**
 * Not yet arrived, but still drawn: a layer at alpha 0 is skipped, so its images and text would all
 * be drawn for the first time in the middle of the flight, which drops frames.
 */
private const val UNSEEN_ALPHA = 0.004f

/** The title fades in; each profile also rises into its place. */
internal fun Modifier.introFade(intro: IntroHandoff, flying: Boolean): Modifier = graphicsLayer {
    alpha = if (flying) IntroTimeline.title(intro.elapsedMs).coerceAtLeast(UNSEEN_ALPHA) else 1f
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

internal fun Modifier.introRise(intro: IntroHandoff, flying: Boolean, index: Int): Modifier = graphicsLayer {
    val arrived = if (flying) IntroTimeline.item(intro.elapsedMs, index) else 1f
    alpha = arrived.coerceAtLeast(UNSEEN_ALPHA)
    translationY = (1f - arrived) * 30.dp.toPx()
    compositingStrategy = CompositingStrategy.ModulateAlpha
}