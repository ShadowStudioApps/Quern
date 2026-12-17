package com.quern.app.ui.theme

import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.domain.model.AppLanguage
import com.quern.app.domain.model.AppThemePreset
import java.util.Locale

val LumaBackground = Color(0xFF000000)
val LumaSurface = Color(0xFF0A121B)
val LumaSurfaceElevated = Color(0xFF132131)

val LumaGlassFill = Color(0x18FFFFFF)
val LumaGlassFillStrong = Color(0x24FFFFFF)
val LumaGlassBorder = Color.Transparent

val LumaAccent = Color(0xFF3B5F85)
val LumaCyan = Color(0xFFD8DCE3)
val LumaGreen = Color(0xFF10B981)
val LumaAmber = Color(0xFFFBBF24)
val LumaRose = Color(0xFFF43F5E)
val LumaRed = Color(0xFFEF4444)

val LumaTextPrimary = Color(0xFFF8FAFC)
val LumaTextSecondary = Color(0xFFA1A8B6)
val LumaBorder = Color.Transparent

val QuernGlassBorderBrush = Brush.linearGradient(
    colors = listOf(Color(0x30FFFFFF), Color(0x0AFFFFFF))
)

@Immutable
data class QuernPalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val accent: Color,
    val focusRing: Color,
    val onAccent: Color,
    val border: Color,
    val ambientGlow: Color = Color(0xFF294E7A),
    val isGlossy: Boolean = false,
    val isMonochrome: Boolean = false,
    val amoled: Boolean = false,
    val themePreset: AppThemePreset = AppThemePreset.RUBY,
    val crystalBackgroundKey: String = AppThemePreset.RUBY.backgroundKey,
    val gemHi: Color = AppThemePreset.RUBY.gemHiColor,
    val gemLo: Color = AppThemePreset.RUBY.gemLoColor
) {
    /** Frosted translucent card surface that lets the blurred theme backdrop breathe through. */
    val glassSurface: Color
        get() = if (amoled) surface else surface.copy(alpha = if (isGlossy) 0.64f else 0.58f)

    /** Slightly denser frosted pill/input surface for high contrast over blurred glows. */
    val glassElevated: Color
        get() = if (amoled) surfaceElevated else surfaceElevated.copy(alpha = if (isGlossy) 0.74f else 0.68f)
}

/**
 * Lightweight GPU-only frosted specular sheen (subtle glass top-light without any border lines).
 */
fun Modifier.frostedSheen(
    cornerRadius: Dp = 18.dp,
    intensity: Float = 0.75f
): Modifier = this.drawWithCache {
    val radiusPx = cornerRadius.toPx()
    val cr = CornerRadius(radiusPx, radiusPx)
    val topSheen = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to Color.White.copy(alpha = (0.075f * intensity).coerceIn(0f, 0.14f)),
            0.26f to Color.White.copy(alpha = (0.025f * intensity).coerceIn(0f, 0.06f)),
            0.65f to Color.Transparent,
            1.0f to Color.Transparent
        ),
        startY = 0f,
        endY = size.height
    )
    onDrawWithContent {
        drawContent()
        drawRoundRect(
            brush = topSheen,
            cornerRadius = cr,
            size = Size(size.width, size.height)
        )
    }
}

/**
 * Lightweight GPU-only piano-black specular sheen for Glossy Black surfaces.
 * Uses a seamless full-height falloff with zero stroke/border lines.
 */
fun Modifier.glossySheen(
    enabled: Boolean,
    cornerRadius: Dp = 18.dp,
    intensity: Float = 1f
): Modifier {
    if (!enabled) return this
    return this.drawWithCache {
        val radiusPx = cornerRadius.toPx()
        val cr = CornerRadius(radiusPx, radiusPx)
        val topSheen = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = (0.095f * intensity).coerceIn(0f, 0.18f)),
                0.28f to Color.White.copy(alpha = (0.04f * intensity).coerceIn(0f, 0.08f)),
                0.65f to Color.White.copy(alpha = (0.01f * intensity).coerceIn(0f, 0.03f)),
                1.0f to Color.Transparent
            ),
            startY = 0f,
            endY = size.height
        )
        onDrawWithContent {
            drawContent()
            drawRoundRect(
                brush = topSheen,
                cornerRadius = cr,
                size = Size(size.width, size.height)
            )
        }
    }
}

val LocalQuernPalette = staticCompositionLocalOf {
    QuernPalette(
        background = Color(0xFF000000),
        surface = Color(0xFF0B111A),
        surfaceElevated = Color(0xFF141F2E),
        accent = Color(0xFF3B5F85),
        focusRing = Color(0xFF8EC3F0),
        onAccent = Color.White,
        border = Color.Transparent
    )
}

val LocalQuernAccent = staticCompositionLocalOf { Color(0xFF345372) }
/** Effective root-scaled + font-scaled Density so Dialog windows can re-apply it. */
val LocalQuernScaledDensity = staticCompositionLocalOf<Density?> { null }
val LocalQuernResources = staticCompositionLocalOf<Resources?> { null }

internal fun toWesternDigits(text: String): String {
    var hasNonAsciiDigit = false
    for (ch in text) {
        if (ch in '\u0660'..'\u0669' || ch in '\u06F0'..'\u06F9') {
            hasNonAsciiDigit = true
            break
        }
    }
    if (!hasNonAsciiDigit) return text
    val sb = StringBuilder(text.length)
    for (ch in text) {
        sb.append(
            when (ch) {
                in '\u0660'..'\u0669' -> ('0'.code + (ch.code - 0x0660)).toChar()
                in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - 0x06F0)).toChar()
                else -> ch
            }
        )
    }
    return sb.toString()
}

@Composable
fun qString(@StringRes id: Int, vararg args: Any): String {
    val res = LocalQuernResources.current ?: LocalContext.current.resources
    val raw = if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
    return toWesternDigits(raw)
}

@Composable
fun qPlural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String {
    val res = LocalQuernResources.current ?: LocalContext.current.resources
    val raw = if (args.isEmpty()) res.getQuantityString(id, quantity) else res.getQuantityString(id, quantity, *args)
    return toWesternDigits(raw)
}

private val DISPLAY_SEASON_EPISODE_REGEX = Regex("""\bS(\d+)\s*E(\d+)\b""", RegexOption.IGNORE_CASE)
private val DISPLAY_EPISODE_ONLY_REGEX = Regex("""\bE(\d+)\b""", RegexOption.IGNORE_CASE)
private val DISPLAY_SEASON_ONLY_REGEX = Regex("""\bS(\d+)\b""", RegexOption.IGNORE_CASE)

/**
 * Display-only localization for episode tags ("S1 E3" / "S1E3" -> "م1 ح3", "E3" -> "ح3", "S1" -> "م1")
 * in Arabic UI. Stored, synced, and parsed labels must keep the canonical "S1 E3" format.
 */
fun formatEpisodeTagForDisplay(raw: String, isArabic: Boolean): String {
    if (!isArabic || raw.isBlank()) return raw
    val withSeasonEp = DISPLAY_SEASON_EPISODE_REGEX.replace(raw) { m ->
        "م${m.groupValues[1]} ح${m.groupValues[2]}"
    }
    val withEp = DISPLAY_EPISODE_ONLY_REGEX.replace(withSeasonEp) { m ->
        "ح${m.groupValues[1]}"
    }
    return DISPLAY_SEASON_ONLY_REGEX.replace(withEp) { m ->
        "م${m.groupValues[1]}"
    }
}

private val QuernTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Black,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.8).sp,
        color = LumaTextPrimary
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp,
        color = LumaTextPrimary
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
        color = LumaTextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        color = LumaTextPrimary
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = LumaTextSecondary
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.6.sp,
        color = LumaTextSecondary
    )
)

@Composable
fun QuernTheme(
    themePreset: AppThemePreset = AppThemePreset.RUBY,
    amoledPureBlack: Boolean = false,
    language: AppLanguage = AppLanguage.SYSTEM,
    fontScaleMultiplier: Float = 1.0f,
    fontFamilyChoice: FontFamily = FontFamily.Default,
    content: @Composable () -> Unit
) {
    val baseContext = LocalContext.current
    val effectiveLang = language.resolveEffective()

    val localizedResources = remember(baseContext, effectiveLang) {
        val locale = if (effectiveLang == AppLanguage.ARABIC) {
            Locale.forLanguageTag("ar-u-nu-latn")
        } else {
            Locale(effectiveLang.code)
        }
        val cfg = Configuration(baseContext.resources.configuration)
        cfg.setLocale(locale)
        cfg.setLayoutDirection(locale)
        baseContext.createConfigurationContext(cfg).resources
    }

    val isGlossy = themePreset == AppThemePreset.RUBY && !amoledPureBlack
    val isMonochrome = false
    val bg = if (amoledPureBlack) Color.Black else themePreset.backgroundColor
    val surf = if (amoledPureBlack) Color(0xFF050505) else themePreset.surfaceTint
    val elev = if (amoledPureBlack) Color(0xFF101010) else themePreset.surfaceElevatedTint
    val border = if (amoledPureBlack) Color(0xFF373737) else themePreset.borderTint

    val palette = QuernPalette(
        background = bg,
        surface = surf,
        surfaceElevated = elev,
        accent = themePreset.accentColor,
        focusRing = themePreset.focusRingColor,
        onAccent = themePreset.onAccentColor,
        border = border,
        ambientGlow = themePreset.ambientGlowColor,
        isGlossy = isGlossy,
        isMonochrome = isMonochrome,
        amoled = amoledPureBlack,
        themePreset = themePreset,
        crystalBackgroundKey = themePreset.backgroundKey,
        gemHi = themePreset.gemHiColor,
        gemLo = themePreset.gemLoColor
    )

    val scaledTypography = remember(fontScaleMultiplier, fontFamilyChoice) {
        QuernTypography.copy(
            displaySmall = QuernTypography.displaySmall.copy(fontFamily = fontFamilyChoice, fontSize = QuernTypography.displaySmall.fontSize * fontScaleMultiplier),
            headlineMedium = QuernTypography.headlineMedium.copy(fontFamily = fontFamilyChoice, fontSize = QuernTypography.headlineMedium.fontSize * fontScaleMultiplier),
            titleLarge = QuernTypography.titleLarge.copy(fontFamily = fontFamilyChoice, fontSize = QuernTypography.titleLarge.fontSize * fontScaleMultiplier),
            titleMedium = QuernTypography.titleMedium.copy(fontFamily = fontFamilyChoice, fontSize = QuernTypography.titleMedium.fontSize * fontScaleMultiplier),
            bodyMedium = QuernTypography.bodyMedium.copy(fontFamily = fontFamilyChoice, fontSize = QuernTypography.bodyMedium.fontSize * fontScaleMultiplier),
            labelMedium = QuernTypography.labelMedium.copy(fontFamily = fontFamilyChoice, fontSize = QuernTypography.labelMedium.fontSize * fontScaleMultiplier)
        )
    }

    val themeScheme = darkColorScheme(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        secondary = palette.focusRing,
        onSecondary = Color(0xFF05080D),
        tertiary = LumaGreen,
        background = palette.background,
        onBackground = LumaTextPrimary,
        surface = palette.surface,
        onSurface = LumaTextPrimary,
        surfaceVariant = palette.surfaceElevated,
        onSurfaceVariant = LumaTextSecondary,
        outline = palette.border,
        error = LumaRed
    )

    val colorScheme = if (amoledPureBlack) themeScheme.copy(
        surfaceContainer = surf,
        surfaceContainerLow = surf,
        surfaceContainerLowest = Color.Black,
        surfaceContainerHigh = elev,
        surfaceContainerHighest = elev
    ) else themeScheme

    val layoutDir = if (effectiveLang.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, fontScaleMultiplier) {
        Density(
            density = baseDensity.density,
            fontScale = (baseDensity.fontScale * fontScaleMultiplier).coerceIn(0.8f, 1.5f)
        )
    }

    CompositionLocalProvider(
        LocalQuernPalette provides palette,
        LocalQuernAccent provides palette.accent,
        LocalQuernStrings provides stringsFor(effectiveLang),
        LocalQuernResources provides localizedResources,
        LocalLayoutDirection provides layoutDir,
        LocalDensity provides scaledDensity,
        LocalQuernScaledDensity provides scaledDensity
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = scaledTypography
        ) {
            CompositionLocalProvider(
                LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = fontFamilyChoice)
            ) {
                content()
            }
        }
    }
}
