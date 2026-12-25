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

/** Split Arc UI icons: open machined body + detached glowing theme-coloured accent piece. */
enum class GemIcon {
    HOME, DISCOVER, SEARCH, LIBRARY, SETTINGS,
    ACCOUNT, PROFILE, ADDONS, APPEARANCE, LAYOUT, PLAYBACK, INTEGRATIONS, ADVANCED, ABOUT
}

private data class BodyMaterial(val top: Color, val mid: Color, val bot: Color, val rim: Color)

private fun bodyMaterialFor(preset: AppThemePreset): BodyMaterial = when (preset) {
    AppThemePreset.AURORA -> BodyMaterial(
        top = Color(0xFFF1F5F9), mid = Color(0xFFB8C6D6), bot = Color(0xFF64748B), rim = Color.White
    )
    AppThemePreset.AMBER -> BodyMaterial(
        top = Color(0xFFFFF4DF), mid = Color(0xFFE3D3B5), bot = Color(0xFFA8926B), rim = Color.White
    )
    AppThemePreset.RUBY -> BodyMaterial(
        top = Color.White, mid = Color(0xFFC9D0DC), bot = Color(0xFF737C8E), rim = Color.White
    )
    AppThemePreset.AMETHYST -> BodyMaterial(
        top = Color.White, mid = Color(0xFFE6E2F0), bot = Color(0xFFB4ADC7), rim = Color.White
    )
    AppThemePreset.EMERALD -> BodyMaterial(
        top = Color(0xFFF0FDF8), mid = Color(0xFFC4DDD5), bot = Color(0xFF759990), rim = Color.White
    )
    AppThemePreset.ROSE_GOLD -> BodyMaterial(
        top = Color(0xFFFFF1EE), mid = Color(0xFFE6CAC6), bot = Color(0xFFA87F82), rim = Color.White
    )
}

/** Remembered per icon, state and theme, so moving focus never rebuilds the vector. Draw it untinted. */
@Composable
fun GemIcon.vector(active: Boolean): ImageVector {
    val palette = LocalQuernPalette.current
    val hi = if (active) palette.gemHi else InactiveHi
    val mid = if (active) palette.accent else InactiveMid
    val lo = if (active) palette.gemLo else InactiveLo
    val mat = if (active) bodyMaterialFor(palette.themePreset) else InactiveMaterial
    return remember(this, active, hi, mid, lo, mat) {
        buildGemIcon(this, active, hi, mid, lo, mat.top, mat.mid, mat.bot, mat.rim)
    }
}

private val InactiveHi = Color(0xFF8B95A6)
private val InactiveMid = Color(0xFF647082)
private val InactiveLo = Color(0xFF3B4352)
private val InactiveMaterial = BodyMaterial(
    top = Color(0xFF7C8696), mid = Color(0xFF4C5564), bot = Color(0xFF2B313C), rim = Color(0xFF94A3B8)
)

/**
 * Builds one Split Arc UI icon inside a 24 x 24 viewport (zero mirroring in Arabic/RTL):
 * an open chamfered metallic/porcelain arc with a crisp negative-space break and a detached
 * glowing jewel-toned accent capsule or core.
 */
internal fun buildGemIcon(
    icon: GemIcon,
    active: Boolean,
    hi: Color,
    mid: Color,
    lo: Color,
    bodyTop: Color = if (active) Color(0xFFF1F5F9) else InactiveMaterial.top,
    bodyMid: Color = if (active) Color(0xFFB8C6D6) else InactiveMaterial.mid,
    bodyBot: Color = if (active) Color(0xFF64748B) else InactiveMaterial.bot,
    rimColor: Color = if (active) Color.White else InactiveMaterial.rim
): ImageVector {
    val bodyBrush = Brush.linearGradient(
        0f to bodyTop, 0.52f to bodyMid, 1f to bodyBot,
        start = Offset(3f, 2f), end = Offset(21f, 22f)
    )
    val rimBrush = SolidColor(rimColor)
    val accentBrush = Brush.linearGradient(
        0f to hi, 0.52f to mid, 1f to lo,
        start = Offset(5f, 5f), end = Offset(19f, 19f)
    )
    val sheenAlpha = if (active) 0.42f else 0.16f
    val glowAlpha = if (active) 0.24f else 0f
    val rimAlpha = if (active) 0.36f else 0.18f

    val builder = ImageVector.Builder(
        name = "SplitArc.${icon.name}.$active",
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

    fun bodyArc(path: String, width: Float = 2.8f) {
        stroke(path, bodyBrush, width)
        stroke(path, rimBrush, 0.55f, alpha = rimAlpha)
    }

    fun accentFillWithGlow(path: String, glowPath: String? = null) {
        if (active && glowPath != null) {
            fill(glowPath, SolidColor(mid), alpha = glowAlpha)
        }
        fill(path, accentBrush)
    }

    when (icon) {
        GemIcon.HOME -> {
            // Open house-arch with clean bottom split + floating glowing vertical door pill
            bodyArc(
                "M7.75 19H6.1C4.95 19 4.25 18.2 4.25 17.05V10.9C4.25 10.05 4.6 9.3 5.3 8.75L10.8 4.45C11.5 3.9 12.5 3.9 13.2 4.45L18.7 8.75C19.4 9.3 19.75 10.05 19.75 10.9V17.05C19.75 18.2 19.05 19 17.9 19H16.25"
            )
            accentFillWithGlow(
                rect(10.2f, 12.6f, 3.6f, 7.1f, 1.8f),
                rect(9.1f, 11.5f, 5.8f, 9.3f, 2.9f)
            )
            fill(rect(10.9f, 13.3f, 2.2f, 1.4f, 0.7f), SolidColor(Color.White), alpha = sheenAlpha)
        }

        GemIcon.DISCOVER -> {
            // Split-Arc compass ring + detached diagonal needle capsule
            bodyArc("M16.3 18.4A7.6 7.6 0 1 1 19.1 14.3")
            if (active) {
                stroke("M8.8 15.2L15.2 8.8", SolidColor(mid), 5.0f, alpha = glowAlpha)
            }
            stroke("M8.8 15.2L15.2 8.8", accentBrush, 3.5f)
            fill(circle(12f, 12f, 0.95f), SolidColor(Color(0xFF0A0D14)), alpha = 0.65f)
        }

        GemIcon.SEARCH -> {
            // Signature Quern Split Arc Q: open circular arc + detached diagonal handle pill
            bodyArc("M13.6 17.7A6.9 6.9 0 1 1 17.7 13.6")
            if (active) {
                stroke("M14.4 14.4L19.6 19.6", SolidColor(mid), 5.0f, alpha = glowAlpha)
            }
            stroke("M14.4 14.4L19.6 19.6", accentBrush, 3.2f)
            stroke("M14.6 14.6L16.1 16.1", SolidColor(Color.White), 0.75f, alpha = sheenAlpha)
        }

        GemIcon.LIBRARY -> {
            // Recessed back stack + open front poster frame + detached glowing play wedge
            stroke("M8 5.25H17.75C19.1 5.25 20 6.15 20 7.5V15.25", bodyBrush, 1.8f, alpha = 0.48f)
            bodyArc(
                "M16.25 17.25V18C16.25 19.1 15.35 20 14.25 20H6C4.9 20 4 19.1 4 18V9.75C4 8.65 4.9 7.75 6 7.75H14.25C15.35 7.75 16.25 8.65 16.25 9.75V10.5",
                width = 2.6f
            )
            if (active) {
                fill("M8.3 10.6L15.1 13.9L8.3 17.2Z", SolidColor(mid), alpha = glowAlpha)
            }
            fill("M8.9 11.4L14.25 13.875L8.9 16.35Z", accentBrush)
            stroke("M8.9 11.4L14.25 13.875L8.9 16.35Z", accentBrush, 1.5f)
        }

        GemIcon.SETTINGS -> {
            // Split squircle CNC dial ring + floating glowing core
            bodyArc(
                "M18.1 15.9C17.5 18.1 16.1 19.1 13.4 19.1H10.3C6.3 19.1 4.6 17.4 4.6 13.4V10.6C4.6 6.6 6.3 4.9 10.3 4.9H13.4C17.4 4.9 19.1 6.6 19.1 10.6V11.1"
            )
            accentFillWithGlow(circle(12f, 12f, 2.8f), circle(12f, 12f, 4.1f))
            fill(circle(11.2f, 11.1f, 0.8f), SolidColor(Color.White), alpha = sheenAlpha)
        }

        GemIcon.ACCOUNT -> {
            // Open shoulder arch + floating glowing head sphere
            bodyArc("M5.1 19.6C5.7 15.8 8.5 14 12 14C15.5 14 18.3 15.8 18.9 19.6")
            accentFillWithGlow(circle(12f, 8f, 3.6f), circle(12f, 8f, 4.9f))
            fill(circle(10.9f, 6.9f, 1.0f), SolidColor(Color.White), alpha = sheenAlpha)
        }

        GemIcon.PROFILE -> {
            // Recessed secondary profile + primary open arc + glowing avatar core
            stroke("M14.25 5.75C16.2 6.2 17.25 7.9 16.7 9.8C16.35 10.9 15.4 11.6 14.25 11.8", bodyBrush, 2.0f, alpha = 0.52f)
            stroke("M16.1 14.5C18.25 15.1 19.6 16.5 20 18.9", bodyBrush, 2.2f, alpha = 0.52f)
            bodyArc("M4 19.4C4.55 15.9 6.9 14.2 9.9 14.2C12.9 14.2 15.25 15.9 15.8 19.4", width = 2.7f)
            accentFillWithGlow(circle(9.9f, 8.4f, 3.2f), circle(9.9f, 8.4f, 4.4f))
        }

        GemIcon.ADDONS -> {
            // Open isometric cube block + detached glowing modular node
            bodyArc(
                "M17 12.75V16.1C17 16.9 16.55 17.6 15.8 18L12.8 19.7C12.2 20 11.5 20 10.9 19.7L5.3 16.55C4.65 16.2 4.25 15.5 4.25 14.75V8.75C4.25 8 4.65 7.3 5.3 6.95L10.9 3.8C11.5 3.45 12.2 3.45 12.8 3.8L14.25 4.6",
                width = 2.6f
            )
            stroke("M5.75 9L11.85 12.4V18.4", bodyBrush, 1.8f, alpha = 0.45f)
            accentFillWithGlow(circle(17.4f, 7.1f, 3.1f), circle(17.4f, 7.1f, 4.3f))
            fill(circle(16.5f, 6.2f, 0.85f), SolidColor(Color.White), alpha = sheenAlpha)
        }

        GemIcon.APPEARANCE -> {
            // Open teardrop prism shell + floating glowing droplet core
            bodyArc(
                "M16.25 17.75C14.9 19.1 13.4 19.7 12 19.7C8.25 19.7 5.5 17 5.5 13.4C5.5 9.8 9.6 5.9 11.4 4.1C11.75 3.75 12.25 3.75 12.6 4.1C14.4 5.9 18.5 9.8 18.5 13.4C18.5 13.8 18.45 14.25 18.35 14.65",
                width = 2.6f
            )
            accentFillWithGlow(circle(12f, 14.1f, 2.6f), circle(12f, 14.1f, 3.8f))
        }

        GemIcon.LAYOUT -> {
            // Architectural bento grid: 3 machined blocks + 1 glowing accent hero tile
            fill(rect(4.25f, 4.25f, 6.75f, 9.5f, 2.3f), bodyBrush)
            fill(rect(4.25f, 15.75f, 6.75f, 4.0f, 2.0f), bodyBrush, alpha = 0.62f)
            fill(rect(13.0f, 10.75f, 6.75f, 9.0f, 2.3f), bodyBrush, alpha = 0.84f)
            accentFillWithGlow(
                rect(13.0f, 4.25f, 6.75f, 4.5f, 2.1f),
                rect(12.0f, 3.25f, 8.75f, 6.5f, 3.1f)
            )
        }

        GemIcon.PLAYBACK -> {
            // Open rounded cinema screen + floating glowing play wedge
            bodyArc(
                "M18.1 17.9H6.1C4.6 17.9 3.5 16.8 3.5 15.3V8.7C3.5 7.2 4.6 6.1 6.1 6.1H17.9C19.4 6.1 20.5 7.2 20.5 8.7V11.25",
                width = 2.6f
            )
            if (active) {
                fill("M9.8 8.8L16.3 12L9.8 15.2Z", SolidColor(mid), alpha = glowAlpha)
            }
            fill("M10.5 9.6L15.6 12L10.5 14.4Z", accentBrush)
            stroke("M10.5 9.6L15.6 12L10.5 14.4Z", accentBrush, 1.5f)
        }

        GemIcon.INTEGRATIONS -> {
            // Interlocking split link arcs + floating glowing bridge capsule
            bodyArc("M10.7 16.3L8.55 18.45C6.85 20.15 4.2 17.5 5.9 15.8L8.05 13.65", width = 2.5f)
            bodyArc("M13.3 7.7L15.45 5.55C17.15 3.85 19.8 6.5 18.1 8.2L15.95 10.35", width = 2.5f)
            if (active) {
                stroke("M9 15L15 9", SolidColor(mid), 4.8f, alpha = glowAlpha)
            }
            stroke("M9 15L15 9", accentBrush, 3.2f)
            fill(circle(7.75f, 7.25f, 1.5f), bodyBrush, alpha = 0.6f)
            fill(circle(16.25f, 16.75f, 1.5f), bodyBrush, alpha = 0.6f)
        }

        GemIcon.ADVANCED -> {
            // Horizontal precision tracks + 2 glowing slider nodes
            stroke("M4 8H20", bodyBrush, 2.2f, alpha = 0.72f)
            stroke("M4 16H20", bodyBrush, 2.2f, alpha = 0.72f)
            accentFillWithGlow(circle(9f, 8f, 3.0f), circle(9f, 8f, 4.1f))
            accentFillWithGlow(circle(15.5f, 16f, 3.0f), circle(15.5f, 16f, 4.1f))
            fill(circle(8.2f, 7.15f, 0.8f), SolidColor(Color.White), alpha = sheenAlpha)
            fill(circle(14.7f, 15.15f, 0.8f), SolidColor(Color.White), alpha = sheenAlpha)
        }

        GemIcon.ABOUT -> {
            // Centered Split-Arc info ring + detached glowing vertical stem & dot
            bodyArc("M16.7 17.8A7.4 7.4 0 1 1 19.2 10.3", width = 2.6f)
            accentFillWithGlow(circle(12f, 8.1f, 1.6f), circle(12f, 8.1f, 2.6f))
            accentFillWithGlow(
                rect(10.5f, 11.4f, 3.0f, 5.7f, 1.5f),
                rect(9.5f, 10.4f, 5.0f, 7.7f, 2.5f)
            )
        }
    }
    return builder.build()
}

private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx - r} ${cy}a$r $r 0 1 1 ${2 * r} 0a$r $r 0 1 1 ${-2 * r} 0Z"

private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float): String =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}" +
        "h${2 * r - w}a$r $r 0 0 1 ${-r} ${-r}v${2 * r - h}a$r $r 0 0 1 $r ${-r}Z"
