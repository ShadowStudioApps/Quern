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
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.ui.theme.LocalQuernPalette

/** Ribbon Play Q UI icons: overlapping folded gradient ribbons dynamic across all 6 themes. */
enum class GemIcon {
    HOME, DISCOVER, SEARCH, LIBRARY, SETTINGS,
    ACCOUNT, PROFILE, ADDONS, APPEARANCE, LAYOUT, PLAYBACK, INTEGRATIONS, ADVANCED, ABOUT
}

private data class RibbonMaterial(val top: Color, val mid: Color, val bot: Color, val rim: Color)

private fun ribbonMaterialFor(preset: AppThemePreset): RibbonMaterial = when (preset) {
    AppThemePreset.AURORA -> RibbonMaterial(
        top = Color(0xFFD4FFF4), mid = Color(0xFF2CE5D0), bot = Color(0xFF3B42E5), rim = Color.White
    )
    AppThemePreset.AMBER -> RibbonMaterial(
        top = Color(0xFFFFF2B8), mid = Color(0xFFFBBF24), bot = Color(0xFFC2410C), rim = Color.White
    )
    AppThemePreset.RUBY -> RibbonMaterial(
        top = Color(0xFFFFD6DF), mid = Color(0xFFFF4D6D), bot = Color(0xFF881337), rim = Color.White
    )
    AppThemePreset.AMETHYST -> RibbonMaterial(
        top = Color(0xFFF3E3FF), mid = Color(0xFFC084FC), bot = Color(0xFF4322A8), rim = Color.White
    )
    AppThemePreset.EMERALD -> RibbonMaterial(
        top = Color(0xFFD1FAE5), mid = Color(0xFF34D399), bot = Color(0xFF065F5B), rim = Color.White
    )
    AppThemePreset.ROSE_GOLD -> RibbonMaterial(
        top = Color(0xFFFFF0E6), mid = Color(0xFFF4A298), bot = Color(0xFF873D55), rim = Color.White
    )
}

/** Remembered per icon, state and theme, so moving focus never rebuilds the vector. Draw it untinted. */
@Composable
fun GemIcon.vector(active: Boolean): ImageVector {
    val palette = LocalQuernPalette.current
    val hi = if (active) palette.gemHi else InactiveHi
    val mid = if (active) palette.accent else InactiveMid
    val lo = if (active) palette.gemLo else InactiveLo
    val mat = if (active) ribbonMaterialFor(palette.themePreset) else InactiveMaterial
    return remember(this, active, hi, mid, lo, mat) {
        buildGemIcon(this, active, hi, mid, lo, mat.top, mat.mid, mat.bot, mat.rim)
    }
}

private val InactiveHi = Color(0xFFA0AABB)
private val InactiveMid = Color(0xFF6B7689)
private val InactiveLo = Color(0xFF2B323E)
private val InactiveMaterial = RibbonMaterial(
    top = Color(0xFF8A95A8), mid = Color(0xFF566174), bot = Color(0xFF2B323E), rim = Color(0xFFCBD5E1)
)

/**
 * Builds one Ribbon Play Q UI icon inside a 24 x 24 viewport (zero mirroring in Arabic/RTL):
 * two overlapping sculpted gradient ribbons with subtle fold crease shading and specular sheen.
 */
internal fun buildGemIcon(
    icon: GemIcon,
    active: Boolean,
    hi: Color,
    mid: Color,
    lo: Color,
    bodyTop: Color = if (active) hi else InactiveMaterial.top,
    bodyMid: Color = if (active) mid else InactiveMaterial.mid,
    bodyBot: Color = if (active) lo else InactiveMaterial.bot,
    rimColor: Color = if (active) Color.White else InactiveMaterial.rim
): ImageVector {
    val pHi = if (active) hi else InactiveHi
    val pMid = if (active) mid else InactiveMid
    val pLo = if (active) lo else InactiveLo

    val mainBrush = Brush.linearGradient(
        0f to pHi, 0.36f to bodyMid, 1f to bodyBot,
        start = Offset(2f, 2f), end = Offset(22f, 22f)
    )
    val foldBrush = Brush.linearGradient(
        0f to bodyTop, 0.52f to pMid, 1f to pLo,
        start = Offset(20f, 3f), end = Offset(4f, 20f)
    )
    val crestBrush = Brush.linearGradient(
        0f to rimColor.copy(alpha = if (active) 0.80f else 0.32f),
        1f to pHi.copy(alpha = 0f),
        start = Offset(3f, 2f), end = Offset(18f, 18f)
    )
    val creaseBrush = SolidColor(Color(0xFF05070C))
    val creaseAlpha = if (active) 0.30f else 0.38f

    val builder = ImageVector.Builder(
        name = "RibbonQ.${icon.name}.$active",
        defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    )

    fun fill(path: String, brush: Brush, alpha: Float = 1f) {
        builder.addPath(addPathNodes(path), fill = brush, fillAlpha = alpha)
    }

    fun stroke(
        path: String,
        brush: Brush,
        width: Float,
        alpha: Float = 1f,
        cap: StrokeCap = StrokeCap.Round,
        join: StrokeJoin = StrokeJoin.Round
    ) {
        builder.addPath(
            addPathNodes(path),
            stroke = brush, strokeAlpha = alpha,
            strokeLineWidth = width, strokeLineCap = cap, strokeLineJoin = join
        )
    }

    fun sheen(path: String, width: Float = 1.0f) {
        stroke(path, crestBrush, width)
    }

    fun shade(path: String, width: Float = 4.2f) {
        stroke(path, creaseBrush, width, alpha = creaseAlpha)
    }

    when (icon) {
        GemIcon.HOME -> {
            // Sculpted folded ribbon roof sweeping over house walls + glowing arched door tab
            stroke("M5.5 11.2V17.6C5.5 18.8 6.4 19.7 7.6 19.7H16.4C17.6 19.7 18.5 18.8 18.5 17.6V11.2", mainBrush, 3.1f)
            shade("M3.8 11.6L12 5L20.2 11.6", 4.6f)
            stroke("M3.8 11.2L10.7 5.5C11.45 4.88 12.55 4.88 13.3 5.5L20.2 11.2", foldBrush, 3.3f)
            sheen("M5.5 9.8L11.4 5.2C11.8 4.9 12.3 4.9 12.7 5.2", 1.1f)
            fill("M10 14.3C10 13.1 10.9 12.2 12 12.2C13.1 12.2 14 13.1 14 14.3V19.7H10Z", foldBrush, 0.98f)
            sheen("M10.9 14.4C10.9 13.6 11.4 13.1 12 13.1", 0.9f)
        }

        GemIcon.DISCOVER -> {
            // Sweeping two-tone ribbon compass ring + diagonal folded needle
            stroke("M12 4.1A7.9 7.9 0 1 1 5.4 16.3", mainBrush, 3.1f)
            stroke("M5.4 16.3A7.9 7.9 0 0 1 12 4.1", foldBrush, 3.1f)
            shade("M8.8 15.2L15.5 8.5", 4.6f)
            fill("M15.8 8.2L12.9 13.7L10.3 11.1Z", foldBrush)
            fill("M8.2 15.8L10.3 11.1L12.9 13.7Z", mainBrush, 0.92f)
            fill(circle(12f, 12f, 1.2f), SolidColor(Color.White), alpha = if (active) 0.92f else 0.45f)
            sheen("M6.5 8.1A7.9 7.9 0 0 1 12.5 4.2", 1.05f)
        }

        GemIcon.SEARCH -> {
            // Direct mini cousin of the Ribbon Play Q app icon
            stroke("M10.8 4.4A6.6 6.6 0 1 1 6.1 15.6", mainBrush, 3.3f)
            stroke("M6.1 15.6A6.6 6.6 0 0 1 10.8 4.4", foldBrush, 3.3f)
            shade("M15.3 15.3L19.4 19.4", 5.0f)
            stroke("M15.1 15.1L19.5 19.5", foldBrush, 3.6f)
            sheen("M6.3 7.5A6.6 6.6 0 0 1 11.8 4.5", 1.1f)
            sheen("M15.6 15.2L18.2 17.8", 0.9f)
        }

        GemIcon.LIBRARY -> {
            // Two overlapping folded cinema cards + crisp dark cutout play chevron
            fill(rect(6.5f, 3.2f, 12.3f, 13.4f, 2.0f), mainBrush, alpha = 0.58f)
            shade("M4.2 8.2C4.2 7.1 5.1 6.2 6.2 6.2H14.5C15.6 6.2 16.5 7.1 16.5 8.2V18C16.5 19.1 15.6 20 14.5 20H6.2C5.1 20 4.2 19.1 4.2 18Z", 2.0f)
            fill(rect(4.0f, 6.3f, 13.0f, 14.1f, 2.3f), foldBrush, alpha = 0.98f)
            fill("M9.2 10.8L13.1 13.3L9.2 15.8Z", creaseBrush, alpha = if (active) 0.78f else 0.55f)
            sheen("M5.8 7.3H12.6", 1.1f)
        }

        GemIcon.SETTINGS -> {
            // Sculpted rounded-ribbon dial ring with concentric overlapping fold
            fill(
                "M12 3.2C16.9 3.2 20.8 7.1 20.8 12C20.8 16.9 16.9 20.8 12 20.8C7.1 20.8 3.2 16.9 3.2 12C3.2 7.1 7.1 3.2 12 3.2ZM12 8.8C10.2 8.8 8.8 10.2 8.8 12C8.8 13.8 10.2 15.2 12 15.2C13.8 15.2 15.2 13.8 15.2 12C15.2 10.2 13.8 8.8 12 8.8Z",
                mainBrush
            )
            stroke("M12 4.9A7.1 7.1 0 0 1 18.8 9.8", foldBrush, 2.4f)
            stroke("M5.4 14.5A7.1 7.1 0 0 0 12 19.1", foldBrush, 2.2f)
            sheen("M7.5 6.4A7.3 7.3 0 0 1 13.8 4.8", 1.0f)
            fill(circle(12f, 12f, 2.1f), foldBrush)
        }

        GemIcon.ACCOUNT -> {
            // Ribbon bust: glossy head + curved overlapping shoulder ribbon
            fill("M4.2 19.2C4.6 15.3 7.9 13.2 12 13.2C16.1 13.2 19.4 15.3 19.8 19.2C19.9 20 19.2 20.7 18.4 20.7H5.6C4.8 20.7 4.1 20 4.2 19.2Z", mainBrush)
            fill("M4.6 18.8C5.5 15.7 8.4 13.9 12 13.9C13.5 13.9 14.9 14.2 16 14.8C11.5 15.5 8 17.5 6 20.4Z", foldBrush, 0.72f)
            fill(circle(12f, 8f, 4.1f), creaseBrush, alpha = creaseAlpha * 0.6f)
            fill(circle(12f, 8f, 3.9f), foldBrush)
            sheen("M9.8 6.4A3.2 3.2 0 0 1 13.1 5.4", 0.95f)
        }

        GemIcon.PROFILE -> {
            // Dual overlapping profile ribbons
            fill(circle(16.4f, 9.2f, 2.6f), mainBrush, alpha = 0.65f)
            fill("M13.5 14.2C15.2 13.5 17.9 13.7 19.4 15.3C20 16 20.4 17 20.5 18.2C20.6 18.9 20 19.5 19.3 19.5H14.8Z", mainBrush, 0.62f)
            shade("M3.6 19.2C4 15.4 6.6 13.4 10 13.4C13.4 13.4 16 15.4 16.4 19.2", 1.8f)
            fill("M3.4 19.2C3.8 15.5 6.5 13.5 10 13.5C13.5 13.5 16.2 15.5 16.6 19.2C16.7 19.9 16.1 20.5 15.4 20.5H4.6C3.9 20.5 3.3 19.9 3.4 19.2Z", foldBrush)
            fill(circle(10f, 8.4f, 3.6f), foldBrush)
            sheen("M8.2 6.8A2.9 2.9 0 0 1 11.2 6.0", 0.9f)
        }

        GemIcon.ADDONS -> {
            // Folded ribbon isometric cube (two luminous faces + folded cap)
            fill("M12 12L20 7.6V16.4C20 17.1 19.6 17.7 19 18L12 21.8Z", mainBrush, 0.78f)
            fill("M12 12L4 7.6V16.4C4 17.1 4.4 17.7 5 18L12 21.8Z", mainBrush, 0.98f)
            shade("M4 7.6L12 12L20 7.6", 1.4f)
            fill("M12 2.8L19.6 6.9C20.1 7.2 20.1 8 19.6 8.3L12 12.4L4.4 8.3C3.9 8 3.9 7.2 4.4 6.9Z", foldBrush)
            sheen("M6.5 6.7L11.5 4.0C11.9 3.8 12.4 3.8 12.8 4.0", 1.0f)
        }

        GemIcon.APPEARANCE -> {
            // Sculpted luminous ribbon teardrop with inner liquid fold
            fill("M12 3.1C12 3.1 5.2 10.6 5.2 14.9C5.2 18.6 8.2 21.4 12 21.4C15.8 21.4 18.8 18.6 18.8 14.9C18.8 10.6 12 3.1 12 3.1Z", mainBrush)
            fill("M12 3.8C12 3.8 16.5 9.8 16.8 14.2C16.9 16.8 15 19.2 12.2 19.8C14.2 17.8 14.1 13.8 12 10.2C10.8 8.2 12 3.8 12 3.8Z", foldBrush, 0.90f)
            sheen("M8.4 15.1C8.3 12.8 9.8 10.4 11.4 8.2", 1.15f)
        }

        GemIcon.LAYOUT -> {
            // Sculpted bento grid of overlapping rounded ribbon tiles
            fill(rect(3.8f, 3.6f, 8.0f, 11.6f, 2.0f), foldBrush)
            fill(rect(13.6f, 3.6f, 6.6f, 7.6f, 2.0f), mainBrush, alpha = 0.85f)
            fill(rect(13.6f, 12.6f, 6.6f, 7.8f, 2.0f), foldBrush, alpha = 0.92f)
            fill(rect(3.8f, 16.8f, 8.0f, 3.6f, 1.6f), mainBrush, alpha = 0.65f)
            sheen("M5.6 5.2H9.2", 1.0f)
        }

        GemIcon.PLAYBACK -> {
            // Signature mini folded Ribbon Play emblem
            fill("M5.4 5.2C5.4 3.7 7.1 2.9 8.4 3.7L19.2 10.6C20.3 11.3 20.3 12.9 19.2 13.6L8.4 20.5C7.1 21.3 5.4 20.5 5.4 19Z", mainBrush)
            fill("M7.8 4.4C11.8 7 15.8 9.6 19 11.6C19.6 12 19.4 12.9 18.6 13.2C14.6 14.2 10.4 13.2 5.4 10.2V5.5C5.4 4.3 6.7 3.7 7.8 4.4Z", foldBrush, 0.88f)
            shade("M8.2 18.8L16.2 13.7", 1.5f)
            sheen("M7.2 6.8V14.6", 1.1f)
        }

        GemIcon.INTEGRATIONS -> {
            // Curved overlapping ribbon bridge connecting 3 luminous nodes
            stroke("M6.5 12C9.5 12 11.5 7.4 16.6 6.6", foldBrush, 2.8f)
            stroke("M6.5 12C9.5 12 11.5 16.6 16.6 17.4", mainBrush, 2.8f)
            fill(circle(6.2f, 12f, 3.4f), foldBrush)
            fill(circle(17.2f, 6.6f, 2.9f), foldBrush)
            fill(circle(17.2f, 17.4f, 2.9f), mainBrush)
            sheen("M4.8 10.6A2.5 2.5 0 0 1 7.3 9.9", 0.9f)
        }

        GemIcon.ADVANCED -> {
            // Precision pill equalizer sliders with glowing folded thumb beads
            stroke("M4.2 7.2H19.8", mainBrush, 2.3f)
            stroke("M4.2 12H19.8", mainBrush, 2.3f)
            stroke("M4.2 16.8H19.8", mainBrush, 2.3f)
            fill(circle(9.2f, 7.2f, 2.9f), foldBrush)
            fill(circle(15.4f, 12f, 2.9f), foldBrush)
            fill(circle(10.8f, 16.8f, 2.9f), mainBrush)
            sheen("M8 6.1A2.1 2.1 0 0 1 10.2 5.6", 0.8f)
            sheen("M14.2 10.9A2.1 2.1 0 0 1 16.4 10.4", 0.8f)
        }

        GemIcon.ABOUT -> {
            // Open folded ribbon ring with rounded info stem & jewel dot
            stroke("M12 3.8A8.2 8.2 0 1 1 6.2 17.8", mainBrush, 2.9f)
            stroke("M6.2 17.8A8.2 8.2 0 0 1 12 3.8", foldBrush, 2.9f)
            fill(rect(10.6f, 10.0f, 2.8f, 7.6f, 1.4f), foldBrush)
            fill(circle(12f, 7.5f, 1.55f), foldBrush)
            sheen("M6.4 7.6A8.2 8.2 0 0 1 13.1 4.0", 1.0f)
        }
    }
    return builder.build()
}

private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx - r} ${cy}a$r $r 0 1 1 ${2 * r} 0a$r $r 0 1 1 ${-2 * r} 0Z"

private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float): String =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}" +
        "h${2 * r - w}a$r $r 0 0 1 ${-r} ${-r}v${2 * r - h}a$r $r 0 0 1 $r ${-r}Z"
