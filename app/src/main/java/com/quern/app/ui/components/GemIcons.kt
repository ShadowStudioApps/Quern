package com.quern.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.quern.app.ui.theme.LocalQuernPalette

/** Smoked-glass icons with one gem part that takes the theme's colours while active. */
enum class GemIcon {
    HOME, DISCOVER, SEARCH, LIBRARY, SETTINGS,
    ACCOUNT, PROFILE, ADDONS, APPEARANCE, LAYOUT, PLAYBACK, INTEGRATIONS, ADVANCED, ABOUT
}

/** Remembered per icon, state and theme, so moving focus never rebuilds the vector. Draw it untinted. */
@Composable
fun GemIcon.vector(active: Boolean): ImageVector {
    val palette = LocalQuernPalette.current
    // Inactive icons look the same in every theme.
    val hi = if (active) palette.gemHi else InactiveHi
    val mid = if (active) palette.accent else InactiveMid
    val lo = if (active) palette.gemLo else InactiveLo
    return remember(this, active, hi, mid, lo) { buildGemIcon(this, active, hi, mid, lo) }
}

private val InactiveHi = Color(0xFFCBD5E1)
private val InactiveMid = Color(0xFF7C879C)
private val InactiveLo = Color(0xFF475569)
private val Pupil = Color(0xFF0E121A)

/** All coordinates are in the 24 x 24 viewport. */
internal fun buildGemIcon(icon: GemIcon, active: Boolean, hi: Color, mid: Color, lo: Color): ImageVector {
    val glassBottom = if (active) Color(0xFF111620) else Color(0xFF0E121A)
    val rimMid = if (active) Color(0xFFCBD5E1) else Color(0xFF526075)
    val rimBottom = if (active) Color(0xFF64748B) else Color(0xFF2E3748)
    val glass = Brush.linearGradient(
        listOf(if (active) Color(0xFF2C374A) else Color(0xFF202632), glassBottom),
        start = Offset(3f, 2f), end = Offset(21f, 22f)
    )
    val rim = Brush.linearGradient(
        listOf(if (active) Color.White else Color(0xFF94A3B8), rimMid, rimBottom),
        start = Offset(3f, 2f), end = Offset(21f, 22f)
    )
    val gem = Brush.linearGradient(
        0f to hi, 0.55f to mid, 1f to lo,
        start = Offset(6f, 6f), end = Offset(18f, 18f)
    )
    val sheen = Brush.linearGradient(
        listOf(Color.White.copy(alpha = if (active) 0.20f else 0.10f), Color.White.copy(alpha = 0f)),
        start = Offset(2f, 2f), end = Offset(16f, 16f)
    )

    val builder = ImageVector.Builder(
        name = "Gem.${icon.name}.$active",
        defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    )

    fun fill(path: String, brush: Brush, alpha: Float = 1f) {
        builder.addPath(addPathNodes(path), fill = brush, fillAlpha = alpha)
    }
    fun line(path: String, brush: Brush, width: Float, alpha: Float = 1f, cap: StrokeCap = StrokeCap.Round) {
        builder.addPath(
            addPathNodes(path), stroke = brush, strokeAlpha = alpha,
            strokeLineWidth = width, strokeLineCap = cap
        )
    }
    fun body(path: String) {
        builder.addPath(
            addPathNodes(path), fill = glass, stroke = rim,
            strokeLineWidth = if (active) 1.25f else 1f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
        )
    }

    when (icon) {
        GemIcon.HOME -> {
            body("M10.8 3.2C11.5 2.6 12.5 2.6 13.2 3.2L19.8 8.9C20.4 9.4 20.8 10.2 20.8 11V18.2C20.8 19.7 19.6 21 18 21H6C4.4 21 3.2 19.7 3.2 18.2V11C3.2 10.2 3.6 9.4 4.2 8.9L10.8 3.2Z")
            fill("M12 3.4L19.8 10.1C15.5 11.4 8.5 11.4 4.2 10.1L12 3.4Z", sheen)
            fill(rect(9.6f, 13.2f, 4.8f, 7.2f, 2.2f), gem)
        }
        GemIcon.DISCOVER -> {
            body(circle(12f, 12f, 9f))
            fill(DOME_SHEEN, sheen)
            fill("M16.1 7.9L13.7 13.7L10.3 10.3L16.1 7.9Z", gem)
            fill("M7.9 16.1L13.7 13.7L10.3 10.3L7.9 16.1Z", SolidColor(rimMid), if (active) 0.85f else 0.45f)
            fill(circle(12f, 12f, 1.15f), SolidColor(Pupil))
        }
        GemIcon.SEARCH -> {
            body(circle(10.6f, 10.6f, 7.2f))
            fill(circle(10.6f, 10.6f, 4.3f), SolidColor(Color(0xFF0B0E15)))
            line(circle(10.6f, 10.6f, 4.3f), SolidColor(rimMid), 0.7f, 0.35f, StrokeCap.Butt)
            line("M7.8 8.2A3.8 3.8 0 0 1 12.6 7.4", SolidColor(Color.White), 1.1f, if (active) 0.65f else 0.25f)
            line("M15.8 15.8L20.3 20.3", gem, 2.7f)
        }
        GemIcon.LIBRARY -> {
            val back = rect(7.4f, 3.2f, 13.2f, 14.2f, 3.2f)
            fill(back, SolidColor(glassBottom))
            line(back, SolidColor(rimBottom), 1f, cap = StrokeCap.Butt)
            body(rect(3.4f, 6.4f, 13.4f, 14.4f, 3.4f))
            fill("M4.2 9.4C4.2 7.7 5.5 6.8 7 6.8H13.4C14.9 6.8 16.2 7.7 16.2 9.4V11.8C12 13.2 8.2 13.2 4.2 11.8V9.4Z", sheen)
            fill("M8.2 10.8C8.2 10.1 9 9.7 9.6 10.1L13.8 12.6C14.4 12.9 14.4 13.9 13.8 14.2L9.6 16.7C9 17.1 8.2 16.7 8.2 16V10.8Z", gem)
        }
        GemIcon.SETTINGS -> {
            body(rect(3f, 3f, 18f, 18f, 6.2f))
            fill(TILE_SHEEN, sheen)
            fill(circle(12f, 12f, 3.6f), gem)
            fill(circle(12f, 12f, 1.4f), SolidColor(Pupil))
        }
        GemIcon.ACCOUNT -> {
            body("M4.2 18.8C4.8 15.4 7.8 13.6 12 13.6C16.2 13.6 19.2 15.4 19.8 18.8C20 19.8 19.2 20.6 18.2 20.6H5.8C4.8 20.6 4 19.8 4.2 18.8Z")
            fill(circle(12f, 7.4f, 3.9f), gem)
        }
        GemIcon.PROFILE -> {
            body("M3.2 18.8C3.8 15.6 6.2 14 9.2 14C12.2 14 14.6 15.6 15.2 18.8C15.4 19.7 14.7 20.4 13.8 20.4H4.6C3.7 20.4 3 19.7 3.2 18.8Z")
            fill(circle(9.2f, 8f, 3.3f), gem)
            body(circle(16.8f, 9f, 2.5f))
            body("M15.8 14.8C18.1 15 20.1 16.4 20.7 18.8C20.9 19.6 20.3 20.2 19.5 20.2H16.2")
        }
        GemIcon.ADDONS -> {
            body("M10.8 3.2C11.5 2.8 12.5 2.8 13.2 3.2L19.4 6.8C20.1 7.2 20.5 7.9 20.5 8.7V15.3C20.5 16.1 20.1 16.8 19.4 17.2L13.2 20.8C12.5 21.2 11.5 21.2 10.8 20.8L4.6 17.2C3.9 16.8 3.5 16.1 3.5 15.3V8.7C3.5 7.9 3.9 7.2 4.6 6.8L10.8 3.2Z")
            fill("M12 3.4L19.6 7.8L12 12.2L4.4 7.8Z", gem)
            line("M12 12.2V20.6", rim, 1.1f, cap = StrokeCap.Butt)
        }
        GemIcon.APPEARANCE -> {
            body(rect(3f, 3f, 18f, 18f, 6f))
            fill(TILE_SHEEN, sheen)
            fill("M12 6.8C13.6 9 15.6 10.8 15.6 13.2C15.6 15.2 14 16.8 12 16.8C10 16.8 8.4 15.2 8.4 13.2C8.4 10.8 10.4 9 12 6.8Z", gem)
        }
        GemIcon.LAYOUT -> {
            fill(rect(3.2f, 3.2f, 7.8f, 9.6f, 2.4f), gem)
            body(rect(13f, 3.2f, 7.8f, 6f, 2.2f))
            body(rect(13f, 11.2f, 7.8f, 9.6f, 2.4f))
            body(rect(3.2f, 14.8f, 7.8f, 6f, 2.2f))
        }
        GemIcon.PLAYBACK -> {
            body(rect(2.8f, 4.5f, 18.4f, 15f, 4.2f))
            fill("M4 8.2C4 6.2 5.4 5 7.4 5H16.6C18.6 5 20 6.2 20 8.2V11C15.2 12.4 8.8 12.4 4 11V8.2Z", sheen)
            fill("M9.6 8.8C9.6 8.1 10.4 7.7 11 8.1L15.8 11.1C16.4 11.5 16.4 12.5 15.8 12.9L11 15.9C10.4 16.3 9.6 15.9 9.6 15.2V8.8Z", gem)
        }
        GemIcon.INTEGRATIONS -> {
            line("M9.2 10.6L14.8 7.8M9.2 13.4L14.8 16.2", rim, 1.5f)
            fill(circle(6.6f, 12f, 3.2f), gem)
            body(circle(17.4f, 6.6f, 2.8f))
            body(circle(17.4f, 17.4f, 2.8f))
        }
        GemIcon.ADVANCED -> {
            line("M3.5 6.8H20.5M3.5 12H20.5M3.5 17.2H20.5", rim, 1.4f)
            body(circle(8.5f, 6.8f, 2.3f))
            fill(circle(15.5f, 12f, 2.5f), gem)
            body(circle(10.2f, 17.2f, 2.3f))
        }
        GemIcon.ABOUT -> {
            body(circle(12f, 12f, 9f))
            fill(DOME_SHEEN, sheen)
            fill(circle(12f, 7.8f, 1.35f), gem)
            fill(rect(10.9f, 10.8f, 2.2f, 6.2f, 1.1f), gem)
        }
    }
    return builder.build()
}

private const val DOME_SHEEN = "M5.5 6.8A8.2 8.2 0 0 1 18.5 6.8C15.5 9.6 8.5 9.6 5.5 6.8Z"
private const val TILE_SHEEN = "M4.5 7.5C4.5 5 6.2 3.6 9 3.6H15C17.8 3.6 19.5 5 19.5 7.5V10.5C15 12 9 12 4.5 10.5V7.5Z"

private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx - r} ${cy}a$r $r 0 1 1 ${2 * r} 0a$r $r 0 1 1 ${-2 * r} 0Z"

private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float): String =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}" +
        "h${2 * r - w}a$r $r 0 0 1 ${-r} ${-r}v${2 * r - h}a$r $r 0 0 1 $r ${-r}Z"