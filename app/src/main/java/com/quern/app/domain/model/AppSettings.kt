package com.quern.app.domain.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import kotlinx.serialization.Serializable
import java.util.Locale

enum class AppLanguage(val code: String, val displayName: String, val isRtl: Boolean) {
    SYSTEM("system", "System Default (Auto)", false),
    ARABIC("ar", "العربية", true),
    ENGLISH("en", "English", false),
    FRENCH("fr", "Français", false),
    SPANISH("es", "Español", false),
    GERMAN("de", "Deutsch", false),
    TURKISH("tr", "Türkçe", false),
    RUSSIAN("ru", "Русский", false),
    PORTUGUESE("pt", "Português", false);

    fun resolveEffective(): AppLanguage {
        if (this != SYSTEM) return this
        val deviceLang = Locale.getDefault().language.lowercase()
        return entries.firstOrNull { it != SYSTEM && it.code == deviceLang } ?: ENGLISH
    }
}

enum class AppThemePreset(
    val id: String,
    val displayNameEn: String,
    val displayNameAr: String,
    val accentHex: Long,
    val focusRingHex: Long,
    val onAccentHex: Long,
    val backgroundHex: Long,
    val surfaceTintHex: Long,
    val surfaceElevatedTintHex: Long,
    val ambientGlowHex: Long,
    val borderTintHex: Long = 0x00000000
) {
    ONYX(
        id = "onyx", displayNameEn = "Onyx", displayNameAr = "أونيكس",
        accentHex = 0xFF989DA4, focusRingHex = 0xFFD4D8DE, onAccentHex = 0xFF070910,
        backgroundHex = 0xFF030303, surfaceTintHex = 0xFF030303,
        surfaceElevatedTintHex = 0xFF101112, ambientGlowHex = 0xFF32353A
    ),
    SLATE(
        id = "slate", displayNameEn = "Slate", displayNameAr = "سليت",
        accentHex = 0xFF9BB0CA, focusRingHex = 0xFFCDDDF1, onAccentHex = 0xFF070910,
        backgroundHex = 0xFF121C2B, surfaceTintHex = 0xFF121C2B,
        surfaceElevatedTintHex = 0xFF1E2B3C, ambientGlowHex = 0xFF344761
    ),
    SILVER(
        id = "silver", displayNameEn = "Silver", displayNameAr = "فضي",
        accentHex = 0xFFC4CBD4, focusRingHex = 0xFFF1F4F7, onAccentHex = 0xFF070910,
        backgroundHex = 0xFF181A1F, surfaceTintHex = 0xFF181A1F,
        surfaceElevatedTintHex = 0xFF252830, ambientGlowHex = 0xFF454953
    ),
    SAPPHIRE(
        id = "sapphire", displayNameEn = "Sapphire", displayNameAr = "ياقوت أزرق",
        accentHex = 0xFF1FC1FB, focusRingHex = 0xFF91DFFF, onAccentHex = 0xFF070910,
        backgroundHex = 0xFF021743, surfaceTintHex = 0xFF021743,
        surfaceElevatedTintHex = 0xFF102951, ambientGlowHex = 0xFF114B82
    ),
    AURORA(
        id = "aurora", displayNameEn = "Aurora", displayNameAr = "الشفق",
        accentHex = 0xFF9490EF, focusRingHex = 0xFFC9C4FF, onAccentHex = 0xFF070910,
        backgroundHex = 0xFF02051C, surfaceTintHex = 0xFF02051C,
        surfaceElevatedTintHex = 0xFF141536, ambientGlowHex = 0xFF213E5A
    ),
    AMBER(
        id = "amber", displayNameEn = "Amber", displayNameAr = "كهرماني",
        accentHex = 0xFFF5D195, focusRingHex = 0xFFFFE9C6, onAccentHex = 0xFF070910,
        backgroundHex = 0xFF0E0805, surfaceTintHex = 0xFF0E0805,
        surfaceElevatedTintHex = 0xFF24170D, ambientGlowHex = 0xFF4C3319
    );

    val backgroundKey: String get() = "crystal_$id"

    companion object {
        fun fromStored(theme: String?, accent: String? = null): AppThemePreset? {
            val key = theme?.uppercase(java.util.Locale.ROOT)
            val current = entries.firstOrNull { it.name == key }
            if (current != null && (key != "AURORA" || accent == null || accent == "THEME_DEFAULT")) {
                return current
            }
            val accentMatch = when (accent?.uppercase(java.util.Locale.ROOT)) {
                "OCEAN_BLUE", "CYAN" -> SAPPHIRE
                "SLATE_BLUE" -> SLATE
                "ICE_GRAY" -> SILVER
                "EMERALD", "AURORA_MINT", "OBSIDIAN_VIOLET" -> AURORA
                "CRIMSON", "AMBER_GOLD", "EMBER_ORANGE" -> AMBER
                else -> null
            }
            return accentMatch ?: when (key) {
                "GLOSSY_BLACK" -> ONYX
                "LIGHT_DARK_BLUE" -> SLATE
                "LIGHT_GRAY" -> SILVER
                "OCEAN_BLUE", "MIDNIGHT_CONSOLE" -> SAPPHIRE
                "EMERALD", "AURORA", "OBSIDIAN_VIOLET" -> AURORA
                "CRIMSON", "AMBER_GOLD", "EMBER" -> AMBER
                else -> null
            }
        }
    }

    val accentColor: Color get() = Color(accentHex)
    val focusRingColor: Color get() = Color(focusRingHex)
    val onAccentColor: Color get() = Color(onAccentHex)
    val backgroundColor: Color get() = Color(backgroundHex)
    val surfaceTint: Color get() = Color(surfaceTintHex)
    val surfaceElevatedTint: Color get() = Color(surfaceElevatedTintHex)
    val ambientGlowColor: Color get() = Color(ambientGlowHex)
    val borderTint: Color get() = Color(borderTintHex)
}

enum class AccentColorChoice(
    val colorHex: Long?,
    val labelEn: String,
    val labelAr: String
) {
    THEME_DEFAULT(null, "Theme Default", "افتراضي السمة"),
    OCEAN_BLUE(0xFF2997FF, "Ocean Blue", "أزرق محيطي"),
    SLATE_BLUE(0xFF345372, "Slate Blue", "أزرق داكن"),
    EMERALD(0xFF10B981, "Emerald", "زمردي"),
    CRIMSON(0xFFCC1D42, "Crimson", "قرمزي"),
    AMBER_GOLD(0xFFF59E0B, "Cinema Gold", "ذهبي"),
    CYAN(0xFF00D4FF, "Cyan", "سماوي ساطع"),
    EMBER_ORANGE(0xFFFF6B2B, "Ember Orange", "برتقالي جمر"),
    AURORA_MINT(0xFF2EE6B8, "Aurora Mint", "نعناعي"),
    OBSIDIAN_VIOLET(0xFF9333EA, "Obsidian Violet", "بنفسجي"),
    ICE_GRAY(0xFFD3D3D3, "Light Gray", "رمادي فاتح")
}

enum class AppFontChoice(
    val labelEn: String,
    val labelAr: String
) {
    DEFAULT("System Default", "خط النظام"),
    SANS_SERIF("Clean Sans", "خط عصري Sans"),
    SERIF("Editorial Serif", "خط كلاسيكي Serif"),
    MONOSPACE("Monospace", "أحادي العرض Mono");

    val fontFamily: FontFamily
        get() = when (this) {
            DEFAULT -> FontFamily.Default
            SANS_SERIF -> FontFamily.SansSerif
            SERIF -> FontFamily.Serif
            MONOSPACE -> FontFamily.Monospace
        }
}

enum class FontScalePreset(
    val multiplier: Float,
    val labelEn: String,
    val labelAr: String
) {
    COMPACT(0.92f, "Compact (92%)", "مضغوط (92%)"),
    STANDARD(1.0f, "Standard (100%)", "قياسي (100%)"),
    LARGE(1.12f, "Large (112%)", "كبير (112%)")
}

enum class AppIconOption(
    val aliasName: String,
    val displayNameEn: String,
    val displayNameAr: String
) {
    SLATE_BLUE("com.quern.app.IconSlateBlue", "Slate", "سليت"),
    LIGHT_GRAY("com.quern.app.IconLightGray", "Silver", "فضي"),
    AMOLED("com.quern.app.IconAmoled", "Onyx", "أونيكس"),
    OCEAN_BLUE("com.quern.app.IconOceanBlue", "Sapphire", "ياقوت أزرق"),
    AURORA_GRADIENT("com.quern.app.IconAuroraGradient", "Aurora", "الشفق"),
    SUNSET_GRADIENT("com.quern.app.IconSunsetGradient", "Amber", "كهرماني")
}

enum class NavigationStyle(val labelEn: String, val labelAr: String) {
    SIDEBAR_LEFT("Left Sidebar", "شريط جانبي"),
    SIDEBAR_COLLAPSED("Auto-Hide Sidebar", "شريط جانبي مخفي"),
    TOP_BAR("Top Bar", "شريط علوي")
}

enum class SubtitleLanguage(val isoCode: String, val displayNameEn: String, val displayNameAr: String) {
    ARABIC("ar", "Arabic (العربية)", "العربية"),
    ENGLISH("en", "English", "الإنجليزية"),
    FRENCH("fr", "French (Français)", "الفرنسية"),
    SPANISH("es", "Spanish (Español)", "الإسبانية"),
    GERMAN("de", "German (Deutsch)", "الألمانية"),
    TURKISH("tr", "Turkish (Türkçe)", "التركية"),
    RUSSIAN("ru", "Russian (Русский)", "الروسية"),
    PORTUGUESE("pt", "Portuguese", "البرتغالية"),
    ITALIAN("it", "Italian", "الإيطالية"),
    JAPANESE("ja", "Japanese", "اليابانية"),
    OFF("", "Off (Disabled)", "إيقاف الترجمة")
}

enum class AudioLanguage(val isoCode: String, val displayNameEn: String, val displayNameAr: String) {
    ORIGINAL("", "Original Audio", "الصوت الأصلي"),
    ARABIC("ar", "Arabic (العربية)", "العربية"),
    ENGLISH("en", "English", "الإنجليزية"),
    FRENCH("fr", "French (Français)", "الفرنسية"),
    SPANISH("es", "Spanish (Español)", "الإسبانية"),
    GERMAN("de", "German (Deutsch)", "الألمانية"),
    TURKISH("tr", "Turkish (Türkçe)", "التركية"),
    JAPANESE("ja", "Japanese", "اليابانية"),
    RUSSIAN("ru", "Russian (Русский)", "الروسية"),
    PORTUGUESE("pt", "Portuguese", "البرتغالية")
}

enum class SubtitleSize(val spValue: Float, val displayNameEn: String, val displayNameAr: String) {
    SMALL(16f, "Small", "صغير"),
    MEDIUM(21f, "Medium", "متوسط"),
    LARGE(26f, "Large", "كبير"),
    XLARGE(32f, "Extra Large", "كبير جداً")
}

enum class PlayerEngine(
    val labelEn: String,
    val labelAr: String,
    val descEn: String,
    val descAr: String
) {
    MEDIA3_EXOPLAYER(
        labelEn = "Media3 ExoPlayer",
        labelAr = "Media3 ExoPlayer",
        descEn = "Built-in hardware 4K / HDR / Dolby Vision & FFmpeg audio player",
        descAr = "المشغل الداخلي المدمج بدعم 4K و HDR و Dolby Vision وصوتيات FFmpeg"
    ),
    EXTERNAL(
        labelEn = "External Player",
        labelAr = "مشغل خارجي",
        descEn = "Open stream in an installed player (VLC, MX Player, Just Player, mpv-android) or system chooser",
        descAr = "فتح الفيديو في مشغل مثبت (VLC أو MX Player أو Just Player أو mpv-android) أو اختيار النظام"
    )
}

enum class DefaultAspectMode(val labelEn: String, val labelAr: String) {
    FIT("Fit (Original)", "ملائم (الأصلي)"),
    ZOOM("Zoom (Crop)", "تكبير (ملء الشاشة)"),
    FILL("Stretch", "تمديد")
}

enum class BufferProfile(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val playbackBufferMs: Int,
    val rebufferMs: Int,
    val labelEn: String,
    val labelAr: String
) {
    LOW(10_000, 20_000, 1_500, 3_000, "Low (Save RAM)", "منخفض (توفير الذاكرة)"),
    BALANCED(20_000, 50_000, 2_500, 5_000, "Balanced", "متوازن"),
    HIGH(40_000, 120_000, 3_500, 6_000, "High (4K Remux)", "عالي (أفلام 4K)")
}

enum class CardSizePreset(val phoneWidthDp: Int, val tvWidthDp: Int, val labelEn: String, val labelAr: String) {
    COMPACT(64, 74, "Compact", "صغير"),
    STANDARD(74, 86, "Standard", "قياسي"),
    LARGE(92, 108, "Large", "كبير"),
    XLARGE(112, 130, "Extra Large", "كبير جداً")
}

enum class CardShapePreset(val aspectRatio: Float, val labelEn: String, val labelAr: String) {
    PORTRAIT(2f / 3f, "Portrait (2:3)", "عمودي (2:3)"),
    LANDSCAPE(16f / 9f, "Landscape (16:9)", "عريض (16:9)"),
    SQUARE(1f, "Square (1:1)", "مربع (1:1)")
}

enum class CardCornerPreset(val radiusDp: Int, val labelEn: String, val labelAr: String) {
    SHARP(4, "Sharp", "حواف حادة"),
    ROUNDED(14, "Rounded", "حواف دائرية"),
    EXTRA_ROUNDED(24, "Soft Curve", "حواف ناعمة جداً")
}

enum class ContinueWatchingSort(val labelEn: String, val labelAr: String) {
    RECENT("Recently Watched", "الأحدث مشاهدة"),
    PROGRESS_DESC("Most Completed", "الأقرب للانتهاء"),
    TITLE_AZ("Title (A–Z)", "الاسم (أ–ي)")
}

enum class ContinueWatchingAction(val labelEn: String, val labelAr: String) {
    OPEN_DETAILS("Open Details Page", "فتح صفحة التفاصيل"),
    RESUME_DIRECT("Resume Playback Directly", "استئناف التشغيل مباشرة")
}

enum class UpdateChannel(val labelEn: String, val labelAr: String) {
    STABLE("Stable", "مستقر (Stable)"),
    BETA("Beta", "تجريبي (Beta)")
}

enum class QuernDevicePreset {
    LOW_END
}

@Serializable
data class UserProfile(
    val id: String,
    val name: String,
    val avatarColorHex: Long,
    val pinCode: String? = null, // 4-digit optional PIN lock
    /** Built-in picture key (see ui/components/ProfileAvatars.kt); null = serif Monogram on avatarColorHex. */
    val avatarKey: String? = null,
    /** Optional custom HTTPS avatar image URL; takes precedence over avatarKey when valid. */
    val avatarUrl: String? = null,
    /** Built-in light-painting background key (see ui/components/ProfileBackgrounds.kt); null = Midnight (theme default). */
    val backgroundKey: String? = null,
    /** Optional custom HTTPS background image URL; dimmed for readability, falls back to backgroundKey on error. */
    val backgroundUrl: String? = null,
    /** Kids profile mode: restricts catalogs and search to family/kids-safe genres. */
    val isKids: Boolean = false
) {
    val isLocked: Boolean get() = !pinCode.isNullOrBlank()
}

@Serializable
enum class MaxResolutionCap(val maxHeight: Int, val labelEn: String, val labelAr: String) {
    UNLIMITED(Int.MAX_VALUE, "Unlimited (4K+)", "بدون حد (4K+)"),
    P1080(1080, "Up to 1080p", "حتى 1080p"),
    P720(720, "Up to 720p", "حتى 720p")
}

data class AppSettings(
    val language: AppLanguage = AppLanguage.SYSTEM,
    val theme: AppThemePreset = AppThemePreset.ONYX,
    val amoledPureBlack: Boolean = false,
    val accentColor: AccentColorChoice = AccentColorChoice.THEME_DEFAULT,
    val fontChoice: AppFontChoice = AppFontChoice.DEFAULT,
    val fontScale: FontScalePreset = FontScalePreset.STANDARD,
    val appIcon: AppIconOption = AppIconOption.AMOLED,
    val navigationStyle: NavigationStyle = NavigationStyle.SIDEBAR_LEFT,
    val sidebarAutoHide: Boolean = false,
    val subtitleLanguage: SubtitleLanguage = SubtitleLanguage.ARABIC,
    val subtitleSize: SubtitleSize = SubtitleSize.MEDIUM,
    val seekStepSeconds: Int = 10,
    val subtitleBackgroundHex: Long = 0x8C000000,
    val defaultSubtitleOffsetMs: Long = 0L,
    val showRatingBadges: Boolean = true,
    val subtitleColorHex: Long = 0xFFFFFFFF,
    val audioLanguage: AudioLanguage = AudioLanguage.ORIGINAL,
    val skipIntroEnabled: Boolean = true,
    val introDbLookupEnabled: Boolean = true,
    val skipOutroEnabled: Boolean = true,
    val autoPlayNext: Boolean = true,
    val nextEpisodeCountdownSec: Int = 10,
    val stillWatchingEnabled: Boolean = true,
    val stillWatchingEpisodes: Int = 3,
    val maxResolutionCap: MaxResolutionCap = MaxResolutionCap.UNLIMITED,
    val hideDolbyVision: Boolean = false,
    val hideRemux: Boolean = false,
    val cachedOnlySources: Boolean = false,
    val playerEngine: PlayerEngine = PlayerEngine.MEDIA3_EXOPLAYER,
    val preferredExternalPlayerPackage: String = "",
    val audioVolumeBoostEnabled: Boolean = false,
    val defaultPlaybackSpeed: Float = 1.0f,
    val defaultAspectMode: DefaultAspectMode = DefaultAspectMode.FIT,
    val bufferProfile: BufferProfile = BufferProfile.BALANCED,
    val showHeroBanner: Boolean = true,
    val showPosterLabels: Boolean = true,
    val hideUnreleasedContent: Boolean = false,
    val releaseAlertsEnabled: Boolean = false,
    val showContinueWatching: Boolean = true,
    val continueWatchingSort: ContinueWatchingSort = ContinueWatchingSort.RECENT,
    val continueWatchingAction: ContinueWatchingAction = ContinueWatchingAction.RESUME_DIRECT,
    val hideEpisodeSpoilers: Boolean = false,
    val cardSize: CardSizePreset = CardSizePreset.STANDARD,
    val cardShape: CardShapePreset = CardShapePreset.PORTRAIT,
    val cardCorner: CardCornerPreset = CardCornerPreset.ROUNDED,
    val uiModeOverride: UiModeOverride = UiModeOverride.AUTO,
    val screenScalePercent: Int = 100,
    val matchFrameRate: Boolean = false,
    val hiddenCatalogKeys: Set<String> = emptySet(),
    val homeRowOrder: List<String> = emptyList(),
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val showWhatsNewAfterUpdate: Boolean = true,
    val pluginsEnabled: Boolean = true,
    val activeProfileId: String = "main",
    // A fresh install starts with one profile; users add more from the picker's "+" or Settings.
    // Existing installs keep their saved profiles (SettingsStore only falls back to this when none are stored).
    val profiles: List<UserProfile> = listOf(
        UserProfile("main", "User", 0xFF345372, pinCode = null)
    )
) {
    val activeProfile: UserProfile
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()

    val effectiveLanguage: AppLanguage
        get() = language.resolveEffective()
}


fun AppSettings.withCrystalTheme(preset: AppThemePreset): AppSettings = copy(
    theme = preset,
    accentColor = AccentColorChoice.THEME_DEFAULT,
    profiles = profiles.map { profile ->
        if (profile.id == activeProfileId) profile.copy(backgroundKey = preset.backgroundKey, backgroundUrl = null)
        else profile
    }
)
