@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.quern.app.ui.components

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.quern.app.R
import com.quern.app.domain.model.UserProfile
import com.quern.app.ui.DialogFocusReturnEffect
import com.quern.app.ui.components.QuernFocusTextButton as TextButton
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString
import kotlin.math.cos
import kotlin.math.sin

enum class ProfileAvatarGroup(@StringRes val labelRes: Int) {
    ANIMALS(R.string.profile_avatar_group_animals),
    CHARACTERS(R.string.profile_avatar_group_characters),
    PEOPLE(R.string.profile_avatar_group_people)
}

private enum class AvatarPickerTab(@StringRes val labelRes: Int) {
    ALL(R.string.profile_avatar_group_all),
    ANIMALS(R.string.profile_avatar_group_animals),
    CHARACTERS(R.string.profile_avatar_group_characters),
    PEOPLE(R.string.profile_avatar_group_people),
    MONOGRAM(R.string.profile_avatar_group_monogram)
}

/**
 * Bundled full-bleed crystal profile picture clipped to Quern's circular avatar medallion.
 *
 * Artwork source (84 unified 256x256 lossy WebP avatars in drawable-nodpi,
 * tightly cropped inside each medallion rim for full-bleed CircleShape rendering):
 * - Animals (27), Characters (20), People (37)
 */
data class ProfileAvatar(
    val key: String,
    @DrawableRes val drawableRes: Int,
    val group: ProfileAvatarGroup,
    val glowHex: Long
) {
    /** Alias preserved for ProfilePickerScreen focus aura tinting. */
    val from: Long get() = glowHex
}

/** 12 curated obsidian-glass tints for the serif Monogram option (includes all 6 legacy profile colours). */
val MonogramTintPalette: List<Long> = listOf(
    0xFFD3D3D3L, // Obsidian Silver
    0xFFD97736L, // Amber Ember
    0xFF8C3B5EL, // Burgundy Velvet
    0xFF0E7C7BL, // Deep Teal
    0xFF345372L, // Sapphire Slate
    0xFF10B981L, // Emerald Jade
    0xFF4F46E5L, // Midnight Indigo
    0xFF8B5CF6L, // Royal Violet
    0xFF06B6D4L, // Glacier Cyan
    0xFFEC4899L, // Rose Quartz
    0xFFD9A441L, // Champagne Gold
    0xFFBE3455L  // Crimson Velvet
)

val ProfileAvatarSet: List<ProfileAvatar> = listOf(
    // Animals (27)
    ProfileAvatar("red_panda", R.drawable.av_red_panda, ProfileAvatarGroup.ANIMALS, 0xFF9E7847),
    ProfileAvatar("arctic_fox", R.drawable.av_arctic_fox, ProfileAvatarGroup.ANIMALS, 0xFF6A93AC),
    ProfileAvatar("owl_mascot", R.drawable.av_owl_mascot, ProfileAvatarGroup.ANIMALS, 0xFF8F534F),
    ProfileAvatar("penguin_chick", R.drawable.av_penguin_chick, ProfileAvatarGroup.ANIMALS, 0xFFA49462),
    ProfileAvatar("tabby_cat", R.drawable.av_tabby_cat, ProfileAvatarGroup.ANIMALS, 0xFFE29A49),
    ProfileAvatar("panther", R.drawable.av_panther, ProfileAvatarGroup.ANIMALS, 0xFF747275),
    ProfileAvatar("eagle", R.drawable.av_eagle, ProfileAvatarGroup.ANIMALS, 0xFFD8CDCB),
    ProfileAvatar("dragon", R.drawable.av_dragon, ProfileAvatarGroup.ANIMALS, 0xFFCA6440),
    ProfileAvatar("penguin", R.drawable.av_penguin, ProfileAvatarGroup.ANIMALS, 0xFF57BBB0),
    ProfileAvatar("cat", R.drawable.av_cat, ProfileAvatarGroup.ANIMALS, 0xFFDF3E5D),
    ProfileAvatar("fox", R.drawable.av_fox, ProfileAvatarGroup.ANIMALS, 0xFFD77138),
    ProfileAvatar("bear", R.drawable.av_bear, ProfileAvatarGroup.ANIMALS, 0xFFA3C038),
    ProfileAvatar("pegasus", R.drawable.av_pegasus, ProfileAvatarGroup.ANIMALS, 0xFF2D8789),
    ProfileAvatar("lion", R.drawable.av_lion, ProfileAvatarGroup.ANIMALS, 0xFFBE742F),
    ProfileAvatar("unicorn", R.drawable.av_unicorn, ProfileAvatarGroup.ANIMALS, 0xFF43298A),
    ProfileAvatar("bunny", R.drawable.av_bunny, ProfileAvatarGroup.ANIMALS, 0xFFE07B71),
    ProfileAvatar("owl", R.drawable.av_owl, ProfileAvatarGroup.ANIMALS, 0xFF164C31),
    ProfileAvatar("eagle_blue", R.drawable.av_eagle_blue, ProfileAvatarGroup.ANIMALS, 0xFF042970),
    ProfileAvatar("wolf", R.drawable.av_wolf, ProfileAvatarGroup.ANIMALS, 0xFF383F53),
    ProfileAvatar("phoenix", R.drawable.av_phoenix, ProfileAvatarGroup.ANIMALS, 0xFFF36F3D),
    ProfileAvatar("koala", R.drawable.av_koala, ProfileAvatarGroup.ANIMALS, 0xFF8F8386),
    ProfileAvatar("frog", R.drawable.av_frog, ProfileAvatarGroup.ANIMALS, 0xFF919443),
    ProfileAvatar("dog", R.drawable.av_dog, ProfileAvatarGroup.ANIMALS, 0xFFDD8A46),
    ProfileAvatar("panda", R.drawable.av_panda, ProfileAvatarGroup.ANIMALS, 0xFF997559),
    ProfileAvatar("elephant", R.drawable.av_elephant, ProfileAvatarGroup.ANIMALS, 0xFF6E97BA),
    ProfileAvatar("cow", R.drawable.av_cow, ProfileAvatarGroup.ANIMALS, 0xFFC37A4C),
    ProfileAvatar("pig", R.drawable.av_pig, ProfileAvatarGroup.ANIMALS, 0xFFDD785C),

    // Characters (20)
    ProfileAvatar("gold_robot", R.drawable.av_gold_robot, ProfileAvatarGroup.CHARACTERS, 0xFFF1AB42),
    ProfileAvatar("green_alien", R.drawable.av_green_alien, ProfileAvatarGroup.CHARACTERS, 0xFF7FB318),
    ProfileAvatar("hooded_assassin", R.drawable.av_hooded_assassin, ProfileAvatarGroup.CHARACTERS, 0xFF932214),
    ProfileAvatar("gold_king", R.drawable.av_gold_king, ProfileAvatarGroup.CHARACTERS, 0xFFE49F5A),
    ProfileAvatar("red_diamond", R.drawable.av_red_diamond, ProfileAvatarGroup.CHARACTERS, 0xFFC4352D),
    ProfileAvatar("blue_crystal_star", R.drawable.av_blue_crystal_star, ProfileAvatarGroup.CHARACTERS, 0xFF46A6D8),
    ProfileAvatar("diamond_man", R.drawable.av_diamond_man, ProfileAvatarGroup.CHARACTERS, 0xFFB4B8C3),
    ProfileAvatar("iridescent_mask", R.drawable.av_iridescent_mask, ProfileAvatarGroup.CHARACTERS, 0xFF6E80B1),
    ProfileAvatar("green_orc", R.drawable.av_green_orc, ProfileAvatarGroup.CHARACTERS, 0xFF509255),
    ProfileAvatar("blue_winged_assyrian", R.drawable.av_blue_winged_assyrian, ProfileAvatarGroup.CHARACTERS, 0xFF4F4961),
    ProfileAvatar("dark_red_robot", R.drawable.av_dark_red_robot, ProfileAvatarGroup.CHARACTERS, 0xFF7D282A),
    ProfileAvatar("blue_astronaut", R.drawable.av_blue_astronaut, ProfileAvatarGroup.CHARACTERS, 0xFF1262B7),
    ProfileAvatar("red_gem_ring", R.drawable.av_red_gem_ring, ProfileAvatarGroup.CHARACTERS, 0xFFB1342E),
    ProfileAvatar("green_elf", R.drawable.av_green_elf, ProfileAvatarGroup.CHARACTERS, 0xFF7F8837),
    ProfileAvatar("blue_wizard", R.drawable.av_blue_wizard, ProfileAvatarGroup.CHARACTERS, 0xFF546BC4),
    ProfileAvatar("ghost", R.drawable.av_ghost, ProfileAvatarGroup.CHARACTERS, 0xFF91B1DF),
    ProfileAvatar("vampire", R.drawable.av_vampire, ProfileAvatarGroup.CHARACTERS, 0xFF812A2B),
    ProfileAvatar("detective", R.drawable.av_detective, ProfileAvatarGroup.CHARACTERS, 0xFFC56A39),
    ProfileAvatar("viking", R.drawable.av_viking, ProfileAvatarGroup.CHARACTERS, 0xFF7E7170),
    ProfileAvatar("crowned_purple_royal", R.drawable.av_crowned_purple_royal, ProfileAvatarGroup.CHARACTERS, 0xFF843A73),

    // People (37)
    ProfileAvatar("teal_bob_girl", R.drawable.av_teal_bob_girl, ProfileAvatarGroup.PEOPLE, 0xFFE78C4C),
    ProfileAvatar("silver_curls_boy", R.drawable.av_silver_curls_boy, ProfileAvatarGroup.PEOPLE, 0xFF5F4E81),
    ProfileAvatar("auburn_braid_woman", R.drawable.av_auburn_braid_woman, ProfileAvatarGroup.PEOPLE, 0xFFD6853F),
    ProfileAvatar("cyan_streak_boy", R.drawable.av_cyan_streak_boy, ProfileAvatarGroup.PEOPLE, 0xFF6F4E40),
    ProfileAvatar("curly_varsity_boy", R.drawable.av_curly_varsity_boy, ProfileAvatarGroup.PEOPLE, 0xFF7B954B),
    ProfileAvatar("pink_buns_girl", R.drawable.av_pink_buns_girl, ProfileAvatarGroup.PEOPLE, 0xFF8794AB),
    ProfileAvatar("silver_beard_man", R.drawable.av_silver_beard_man, ProfileAvatarGroup.PEOPLE, 0xFF9E6D51),
    ProfileAvatar("black_hair_star_girl", R.drawable.av_black_hair_star_girl, ProfileAvatarGroup.PEOPLE, 0xFFB46065),
    ProfileAvatar("ginger_boy", R.drawable.av_ginger_boy, ProfileAvatarGroup.PEOPLE, 0xFFAF6628),
    ProfileAvatar("box_braids_woman", R.drawable.av_box_braids_woman, ProfileAvatarGroup.PEOPLE, 0xFF63533E),
    ProfileAvatar("blue_hair_headphones_boy", R.drawable.av_blue_hair_headphones_boy, ProfileAvatarGroup.PEOPLE, 0xFF3D3D70),
    ProfileAvatar("blonde_ponytail_girl", R.drawable.av_blonde_ponytail_girl, ProfileAvatarGroup.PEOPLE, 0xFFDF9967),
    ProfileAvatar("bearded_man", R.drawable.av_bearded_man, ProfileAvatarGroup.PEOPLE, 0xFFBC8753),
    ProfileAvatar("curly_gold_headband_girl", R.drawable.av_curly_gold_headband_girl, ProfileAvatarGroup.PEOPLE, 0xFF9D4A33),
    ProfileAvatar("side_part_boy", R.drawable.av_side_part_boy, ProfileAvatarGroup.PEOPLE, 0xFFA59E76),
    ProfileAvatar("silver_bun_woman", R.drawable.av_silver_bun_woman, ProfileAvatarGroup.PEOPLE, 0xFF877F87),
    ProfileAvatar("mint_twintails_girl", R.drawable.av_mint_twintails_girl, ProfileAvatarGroup.PEOPLE, 0xFFBCA3A6),
    ProfileAvatar("blond_blazer_boy", R.drawable.av_blond_blazer_boy, ProfileAvatarGroup.PEOPLE, 0xFFA05E44),
    ProfileAvatar("teal_hijab_woman", R.drawable.av_teal_hijab_woman, ProfileAvatarGroup.PEOPLE, 0xFF816462),
    ProfileAvatar("blue_hijab_woman", R.drawable.av_blue_hijab_woman, ProfileAvatarGroup.PEOPLE, 0xFF6A8CB8),
    ProfileAvatar("crystal_family", R.drawable.av_crystal_family, ProfileAvatarGroup.PEOPLE, 0xFFDC8651),
    ProfileAvatar("blue_ponytail_woman", R.drawable.av_blue_ponytail_woman, ProfileAvatarGroup.PEOPLE, 0xFF5C9CC8),
    ProfileAvatar("chef", R.drawable.av_chef, ProfileAvatarGroup.PEOPLE, 0xFFEE9468),
    ProfileAvatar("artist_woman", R.drawable.av_artist_woman, ProfileAvatarGroup.PEOPLE, 0xFFE67B52),
    ProfileAvatar("gold_bearded_man", R.drawable.av_gold_bearded_man, ProfileAvatarGroup.PEOPLE, 0xFFE09F63),
    ProfileAvatar("peach_longhair_woman", R.drawable.av_peach_longhair_woman, ProfileAvatarGroup.PEOPLE, 0xFFEA9363),
    ProfileAvatar("red_beard_man", R.drawable.av_red_beard_man, ProfileAvatarGroup.PEOPLE, 0xFFE27A47),
    ProfileAvatar("bronze_afro_woman", R.drawable.av_bronze_afro_woman, ProfileAvatarGroup.PEOPLE, 0xFFD07540),
    ProfileAvatar("gold_man", R.drawable.av_gold_man, ProfileAvatarGroup.PEOPLE, 0xFFE89B59),
    ProfileAvatar("red_bob_woman", R.drawable.av_red_bob_woman, ProfileAvatarGroup.PEOPLE, 0xFFDA583F),
    ProfileAvatar("silver_glasses_boy", R.drawable.av_silver_glasses_boy, ProfileAvatarGroup.PEOPLE, 0xFF596988),
    ProfileAvatar("purple_curly_woman", R.drawable.av_purple_curly_woman, ProfileAvatarGroup.PEOPLE, 0xFFBF6B94),
    ProfileAvatar("worker_cap_man", R.drawable.av_worker_cap_man, ProfileAvatarGroup.PEOPLE, 0xFFF48F45),
    ProfileAvatar("teal_hair_woman", R.drawable.av_teal_hair_woman, ProfileAvatarGroup.PEOPLE, 0xFF3B7B6E),
    ProfileAvatar("purple_headphones_boy", R.drawable.av_purple_headphones_boy, ProfileAvatarGroup.PEOPLE, 0xFF9B54AB),
    ProfileAvatar("blonde_crystal_woman", R.drawable.av_blonde_crystal_woman, ProfileAvatarGroup.PEOPLE, 0xFFE8A973),
    ProfileAvatar("flame_hair_man", R.drawable.av_flame_hair_man, ProfileAvatarGroup.PEOPLE, 0xFFE3662F)
)

private val ProfileAvatarByKey: Map<String, ProfileAvatar> =
    ProfileAvatarSet.associateBy { it.key }

/**
 * Backward-compatibility table mapping removed persisted avatar keys (and older chained aliases)
 * to their closest current bundled crystal avatar so existing profiles and synced accounts keep a picture.
 */
private val LegacyAvatarKeyMap: Map<String, String> = mapOf(
    "king" to "gold_king",
    "ruby" to "red_diamond",
    "robot" to "gold_robot",
    "star" to "blue_crystal_star",
    "crystal_head" to "diamond_man",
    "mask_aurora" to "iridescent_mask",
    "mask_jade" to "green_orc",
    "lamassu" to "blue_winged_assyrian",
    "head_crimson" to "dark_red_robot",
    "astronaut" to "blue_astronaut",
    "mask_ruby" to "red_gem_ring",
    "elf" to "green_elf",
    "wizard" to "blue_wizard",
    "alien" to "green_alien",
    "ninja" to "hooded_assassin",
    "girl_lilac" to "mint_twintails_girl",
    "woman_amethyst" to "purple_curly_woman",
    "boy_mint" to "cyan_streak_boy",
    "elder" to "silver_beard_man",
    "woman_rose" to "peach_longhair_woman",
    "man_navy" to "blond_blazer_boy",
    "family" to "crystal_family",
    "woman_blue" to "blue_ponytail_woman",
    "artist" to "artist_woman",
    "woman_hijab" to "teal_hijab_woman",
    "man_beard" to "gold_bearded_man",
    "girl_apricot" to "blonde_ponytail_girl",
    "man_paprika" to "red_beard_man",
    "woman_afro" to "bronze_afro_woman",
    "man_flaxen" to "gold_man",
    "woman_scarlet" to "red_bob_woman",
    "teen_glasses" to "silver_glasses_boy",
    "woman_orchid" to "purple_curly_woman",
    "baseball_cap" to "worker_cap_man",
    "woman_peacock" to "teal_hair_woman",
    "gamer" to "purple_headphones_boy",
    "woman_vanilla" to "blonde_crystal_woman",
    "punk" to "flame_hair_man",
    "queen" to "crowned_purple_royal",
    "tiger" to "panther",
    "rabbit" to "bunny",
    "octopus" to "frog",
    "mage" to "blue_wizard",
    "superhero" to "dark_red_robot",
    "genie" to "blue_winged_assyrian",
    "cook" to "chef",
    "scientist" to "diamond_man",
    "person_nora" to "purple_curly_woman",
    "person_tariq" to "bearded_man",
    "person_layla" to "peach_longhair_woman",
    "person_amara" to "blue_ponytail_woman",
    "person_clara" to "teal_bob_girl",
    "person_kenji" to "blue_hair_headphones_boy",
    "person_samira" to "artist_woman",
    "person_zayd" to "gold_king",
    "person_hana" to "chef",
    "person_karim" to "silver_beard_man",
    "person_maya" to "black_hair_star_girl",
    "person_adam" to "cyan_streak_boy",
    "person_yara" to "teal_hijab_woman",
    "person_leo" to "ginger_boy",
    "person_sara" to "blonde_ponytail_girl",
    "paw" to "dog",
    "rocket" to "blue_astronaut",
    "football" to "lion",
    "basketball" to "panther",
    "music" to "blue_hair_headphones_boy",
    "heart" to "cat",
    "moon" to "owl",
    "sun" to "fox",
    "flower" to "peach_longhair_woman",
    "tree" to "koala",
    "bolt" to "flame_hair_man",
    "diamond" to "red_diamond",
    "bee" to "frog",
    "bird" to "penguin",
    "movie" to "detective",
    "headphones" to "purple_headphones_boy",
    "palette" to "artist_woman",
    "sparkle" to "blue_crystal_star",
    "cake" to "chef",
    "icecream" to "bear",
    "castle" to "dragon",
    "wave" to "frog",
    "baby" to "bear",
    "anchor" to "wolf",
    "person_classic" to "box_braids_woman",
    "person_glasses" to "silver_glasses_boy",
    "person_shades" to "side_part_boy",
    "person_cap" to "worker_cap_man",
    "person_bob" to "red_bob_woman",
    "person_bun" to "silver_bun_woman",
    "whale" to "frog",
    "butterfly" to "unicorn",
    "crown" to "lion",
    "aurora" to "green_elf",
    "prism" to "diamond_man",
    "orbit" to "blue_astronaut",
    "compass" to "detective"
)

fun profileAvatarFor(key: String?): ProfileAvatar? {
    if (key.isNullOrBlank()) return null
    return ProfileAvatarByKey[key] ?: LegacyAvatarKeyMap[key]?.let { ProfileAvatarByKey[it] }
}

/** Validates and trims an optional custom avatar URL (strictly https:// with a non-empty host). */
fun normalizeCustomAvatarUrl(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= 2048 } ?: return null
    if (!trimmed.startsWith("https://", ignoreCase = true)) return null
    val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host?.trim().orEmpty()
    if (scheme != "https" || host.isEmpty() || !host.contains('.')) return null
    return trimmed
}

/** Two-letter initials for a profile avatar ("Shadow" -> "SH", "Ali Ahmed" -> "AA"). */
fun profileInitials(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        words.size >= 2 -> "${words[0].first()}${words[1].first()}"
        words.size == 1 -> words[0].take(2)
        else -> "?"
    }.uppercase()
}

/**
 * Circular Quern profile avatar:
 * 1) Custom HTTPS URL (circle-cropped at displayed size via Coil, falling back to serif Monogram on error)
 * 2) Bundled 256x256 crystal WebP art drawn full-bleed (ContentScale.Crop, decoded at displayed size)
 * 3) Serif Monogram on a dark obsidian glass medallion tinted by [UserProfile.avatarColorHex]
 */
@Composable
fun ProfileAvatarCircle(profile: UserProfile, size: Dp, fontSizeSp: Float) {
    AvatarDisc(
        avatar = profileAvatarFor(profile.avatarKey),
        customUrl = normalizeCustomAvatarUrl(profile.avatarUrl),
        fallbackColor = profile.avatarColorHex,
        initials = profileInitials(profile.name),
        size = size,
        fontSizeSp = fontSizeSp
    )
}

private val MainProfileCrownGold = Color(0xFFF5C542)
private val AvatarBadgeDarkRing = Color(0xFF0E1118)

/**
 * Circular profile avatar with optional overlay badges:
 * - Main profile: gold ring around the picture that rises into a small crown.
 * - Active profile: white check in an accent circle, centred on the bottom of the ring.
 * Badges are offset overlays so they never alter the avatar's layout bounds.
 */
@Composable
fun ProfileAvatarWithBadges(
    profile: UserProfile,
    size: Dp,
    fontSizeSp: Float,
    isMainProfile: Boolean,
    isActiveProfile: Boolean,
    badgeSize: Dp = 19.dp,
    includeLockedInA11y: Boolean = true,
    modifier: Modifier = Modifier
) {
    val palette = LocalQuernPalette.current
    val mainLabel = qString(R.string.a11y_main_profile)
    val activeLabel = qString(R.string.a11y_active)
    val lockedLabel = qString(R.string.a11y_locked)
    val avatarCd = remember(profile.name, isMainProfile, isActiveProfile, profile.isLocked, mainLabel, activeLabel, lockedLabel) {
        buildList {
            add(profile.name)
            if (isMainProfile) add(mainLabel)
            if (isActiveProfile) add(activeLabel)
            if (includeLockedInA11y && profile.isLocked) add(lockedLabel)
        }.joinToString(", ")
    }

    Box(
        modifier = modifier
            .size(size)
            .semantics(mergeDescendants = true) { contentDescription = avatarCd },
        contentAlignment = Alignment.Center
    ) {
        ProfileAvatarCircle(profile = profile, size = size, fontSizeSp = fontSizeSp)

        if (isMainProfile) {
            MainProfileCrown(Modifier.matchParentSize())
        }

        if (isActiveProfile) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = badgeSize / 2)
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(AvatarBadgeDarkRing)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(badgeSize * 0.62f)
                )
            }
        }
    }
}

/**
 * Gold ring around the main profile's avatar, rising into a small crown at the top.
 * Ring and crown are one shape and scale with the avatar.
 */
@Composable
private fun MainProfileCrown(modifier: Modifier) {
    Box(
        modifier.drawWithCache {
            val unit = size.minDimension
            val radius = unit / 2f
            val centre = Offset(size.width / 2f, size.height / 2f)
            // Degrees are measured from the top of the circle, clockwise.
            fun point(degrees: Float, distance: Float): Offset {
                val angle = Math.toRadians(degrees.toDouble())
                return Offset(
                    centre.x + distance * sin(angle).toFloat(),
                    centre.y - distance * cos(angle).toFloat()
                )
            }
            // Starts on the avatar's edge, so nothing shows between the picture and the ring.
            val ringWidth = (unit * 0.045f).coerceAtLeast(2.dp.toPx())
            val ringRadius = radius + ringWidth / 2f - 0.5f
            val tips = listOf(
                point(-19f, radius + unit * 0.111f),
                point(0f, radius + unit * 0.156f),
                point(19f, radius + unit * 0.111f)
            )
            val valleys = listOf(
                point(-9f, radius + unit * 0.053f),
                point(9f, radius + unit * 0.053f)
            )
            val crown = Path().apply {
                val left = point(-27f, radius)
                val right = point(27f, radius)
                moveTo(left.x, left.y)
                lineTo(tips[0].x, tips[0].y)
                lineTo(valleys[0].x, valleys[0].y)
                lineTo(tips[1].x, tips[1].y)
                lineTo(valleys[1].x, valleys[1].y)
                lineTo(tips[2].x, tips[2].y)
                lineTo(right.x, right.y)
                arcTo(Rect(centre, radius), -63f, -54f, false)
                close()
            }
            val jewelRadius = (unit * 0.025f).coerceAtLeast(1.2.dp.toPx())
            val gold = Brush.verticalGradient(
                colors = listOf(Color(0xFFFFE59A), MainProfileCrownGold, Color(0xFFD9981A)),
                startY = tips[1].y - jewelRadius,
                endY = centre.y + ringRadius + ringWidth / 2f
            )
            val ring = Stroke(width = ringWidth)

            onDrawBehind {
                drawCircle(brush = gold, radius = ringRadius, center = centre, style = ring)
                drawPath(crown, brush = gold)
                tips.forEach { drawCircle(brush = gold, radius = jewelRadius, center = it) }
            }
        }
    )
}

@Composable
private fun AvatarDisc(
    avatar: ProfileAvatar?,
    customUrl: String?,
    fallbackColor: Long,
    initials: String,
    size: Dp,
    fontSizeSp: Float
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val targetPx = remember(size, density) {
        with(density) { size.roundToPx() }.coerceIn(48, 256)
    }
    val ringColor = Color(fallbackColor)
    var customImageLoaded by remember(customUrl) { mutableStateOf(false) }
    var customImageFailed by remember(customUrl) { mutableStateOf(false) }
    val showCustomImage = customUrl != null && !customImageFailed
    val showBundledCrystal = !showCustomImage && avatar != null

    if (showBundledCrystal) {
        val request = remember(avatar!!.drawableRes, targetPx) {
            ImageRequest.Builder(context)
                .data(avatar.drawableRes)
                .size(targetPx, targetPx)
                .crossfade(false)
                .build()
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .drawWithCache {
                    val rimWidth = 1.dp.toPx()
                    val rimBrush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.08f))
                    )
                    val rimRadius = (this.size.minDimension - rimWidth) / 2f
                    val rimStyle = Stroke(width = rimWidth)
                    onDrawWithContent {
                        drawContent()
                        drawCircle(brush = rimBrush, radius = rimRadius, style = rimStyle)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    val drawMonogramDisc = !showCustomImage || !customImageLoaded
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .drawWithCache {
                val obsidianBase = Brush.verticalGradient(
                    colors = listOf(Color(0xFF151923), Color(0xFF0A0C12), Color(0xFF07080D))
                )
                val innerGlow = Brush.radialGradient(
                    colors = listOf(
                        ringColor.copy(alpha = 0.44f),
                        ringColor.copy(alpha = 0.15f),
                        Color.Transparent
                    ),
                    center = Offset(this.size.width * 0.5f, this.size.height * 0.56f),
                    radius = this.size.minDimension * 0.56f
                )
                val topHighlight = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.04f), Color.Transparent),
                    center = Offset(this.size.width * 0.5f, this.size.height * 0.12f),
                    radius = this.size.minDimension * 0.52f
                )
                val ringStroke = (this.size.minDimension * 0.052f).coerceIn(1.4.dp.toPx(), 3.dp.toPx())
                val innerRimStroke = 1.dp.toPx()
                val innerRimBrush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.08f))
                )
                val innerRimRadius = (this.size.minDimension - ringStroke * 2f - innerRimStroke) / 2f
                val fullBleedRimRadius = (this.size.minDimension - innerRimStroke) / 2f
                val ringBrush = Brush.linearGradient(
                    colors = listOf(
                        lerp(ringColor, Color.White, 0.34f).copy(alpha = 0.90f),
                        ringColor.copy(alpha = 0.62f)
                    ),
                    start = Offset.Zero,
                    end = Offset(this.size.width, this.size.height)
                )
                val ringRadius = (this.size.minDimension - ringStroke) / 2f
                val innerRimStyle = Stroke(width = innerRimStroke)
                val ringStyle = Stroke(width = ringStroke)

                onDrawWithContent {
                    if (drawMonogramDisc) {
                        drawCircle(brush = obsidianBase)
                        drawCircle(brush = innerGlow)
                        drawCircle(brush = topHighlight)
                    }
                    drawContent()
                    if (drawMonogramDisc) {
                        drawCircle(brush = innerRimBrush, radius = innerRimRadius, style = innerRimStyle)
                        drawCircle(brush = ringBrush, radius = ringRadius, style = ringStyle)
                    } else {
                        drawCircle(brush = innerRimBrush, radius = fullBleedRimRadius, style = innerRimStyle)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (showCustomImage) {
            if (!customImageLoaded) {
                MonogramInitialsText(initials = initials, glowColor = ringColor, fontSizeSp = fontSizeSp)
            }
            val request = remember(customUrl, targetPx) {
                ImageRequest.Builder(context)
                    .data(customUrl)
                    .size(targetPx, targetPx)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { customImageLoaded = true },
                onError = { customImageFailed = true },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            MonogramInitialsText(initials = initials, glowColor = ringColor, fontSizeSp = fontSizeSp)
        }
    }
}

@Composable
private fun MonogramInitialsText(
    initials: String,
    glowColor: Color,
    fontSizeSp: Float
) {
    Text(
        text = initials,
        color = lerp(Color.White, glowColor, 0.14f),
        fontSize = fontSizeSp.sp,
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        maxLines = 1
    )
}

/**
 * Quern avatar picker:
 * - Scrollable tab row: All / Animals / Characters / People / Monogram (selected tab stays scrolled into view)
 * - Big glass-medallion previews in a D-pad friendly grid with check badge on the active choice
 * - Monogram tab with live serif preview + 12 curated obsidian-glass tint choices
 * - Optional custom HTTPS picture URL field below the picker (on TV hardware, keyboard opens ONLY on OK)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileAvatarGrid(
    profileName: String,
    colorHex: Long,
    selectedKey: String?,
    customUrl: String? = null,
    itemSize: Dp = 72.dp,
    onSelect: (String?) -> Unit,
    onSelectMonogram: (Long) -> Unit = { onSelect(null) },
    onApplyCustomUrl: ((String?) -> Unit)? = null
) {
    val context = LocalContext.current
    val palette = LocalQuernPalette.current
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val isTv = remember(context) { isTvHardware(context) }

    var activeTab by remember { mutableStateOf(AvatarPickerTab.ALL) }
    val tabListState = rememberLazyListState()
    LaunchedEffect(activeTab) {
        tabListState.animateScrollToItem(activeTab.ordinal)
    }

    val canonicalSelectedKey = remember(selectedKey) { profileAvatarFor(selectedKey)?.key }
    val validCustomUrl = remember(customUrl) { normalizeCustomAvatarUrl(customUrl) }
    val displayGroups = remember(activeTab) {
        when (activeTab) {
            AvatarPickerTab.ALL -> ProfileAvatarGroup.entries
            AvatarPickerTab.ANIMALS -> listOf(ProfileAvatarGroup.ANIMALS)
            AvatarPickerTab.CHARACTERS -> listOf(ProfileAvatarGroup.CHARACTERS)
            AvatarPickerTab.PEOPLE -> listOf(ProfileAvatarGroup.PEOPLE)
            AvatarPickerTab.MONOGRAM -> emptyList()
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        // Scrollable tab row: All / Animals / Characters / People / Monogram
        LazyRow(
            state = tabListState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(AvatarPickerTab.entries, key = { _, tab -> tab.name }) { _, tab ->
                ProfileOptionPill(
                    label = qString(tab.labelRes),
                    selected = activeTab == tab,
                    isCompact = isCompact,
                    onClick = { activeTab = tab }
                )
            }
        }

        if (activeTab == AvatarPickerTab.MONOGRAM) {
            MonogramTabContent(
                profileName = profileName,
                selectedColorHex = colorHex,
                isMonogramActive = canonicalSelectedKey == null && validCustomUrl == null,
                itemSize = (itemSize * 0.86f).coerceIn(50.dp, 64.dp),
                onSelectTint = onSelectMonogram
            )
        } else {
            displayGroups.forEach { grp ->
                val groupAvatars = remember(grp) { ProfileAvatarSet.filter { it.group == grp } }
                if (activeTab == AvatarPickerTab.ALL) {
                    Text(
                        text = qString(grp.labelRes),
                        color = LumaTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    groupAvatars.forEach { option ->
                        val chosen = validCustomUrl == null && option.key == canonicalSelectedKey
                        var focused by remember { mutableStateOf(false) }
                        val scale by animateFloatAsState(
                            targetValue = if (focused) 1.07f else 1f,
                            animationSpec = tween(140, easing = FastOutSlowInEasing),
                            label = "avatarItemScale"
                        )
                        Box(
                            modifier = Modifier
                                .size(itemSize + 10.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .tvClickable(
                                    onFocusChangedState = { focused = it },
                                    onClick = { onSelect(option.key) }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(itemSize + 8.dp)
                                    .border(
                                        width = if (focused) 2.8.dp else if (chosen) 2.dp else 0.dp,
                                        color = when {
                                            focused -> palette.focusRing
                                            chosen -> Color.White.copy(alpha = 0.85f)
                                            else -> Color.Transparent
                                        },
                                        shape = CircleShape
                                    )
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                AvatarDisc(
                                    avatar = option,
                                    customUrl = null,
                                    fallbackColor = colorHex,
                                    initials = "",
                                    size = itemSize,
                                    fontSizeSp = (itemSize.value * 0.34f)
                                )
                            }
                            if (chosen) {
                                SelectedCheckBadge(
                                    modifier = Modifier.align(Alignment.BottomEnd),
                                    badgeSize = (itemSize * 0.32f).coerceIn(18.dp, 24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (onApplyCustomUrl != null) {
            CustomHttpsImageUrlCard(
                titleRes = R.string.profile_avatar_custom_url_title,
                placeholderRes = R.string.profile_avatar_custom_url_placeholder,
                currentUrl = validCustomUrl,
                isTv = isTv,
                isCompact = isCompact,
                onApplyUrl = onApplyCustomUrl,
                modifier = Modifier.padding(top = 4.dp),
                leadingPreview = {
                    if (validCustomUrl != null) {
                        AvatarDisc(
                            avatar = null,
                            customUrl = validCustomUrl,
                            fallbackColor = colorHex,
                            initials = profileInitials(profileName.ifBlank { "Q" }),
                            size = 42.dp,
                            fontSizeSp = 15f
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Link,
                            contentDescription = null,
                            tint = LumaTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonogramTabContent(
    profileName: String,
    selectedColorHex: Long,
    isMonogramActive: Boolean,
    itemSize: Dp,
    onSelectTint: (Long) -> Unit
) {
    val palette = LocalQuernPalette.current
    val initials = remember(profileName) { profileInitials(profileName.ifBlank { "Q" }) }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Surface(
            color = palette.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                AvatarDisc(
                    avatar = null,
                    customUrl = null,
                    fallbackColor = selectedColorHex,
                    initials = initials,
                    size = 76.dp,
                    fontSizeSp = 28f
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = qString(R.string.profile_avatar_group_monogram),
                        color = LumaTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = qString(R.string.profile_avatar_monogram_hint),
                        color = LumaTextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            MonogramTintPalette.forEach { tintHex ->
                val chosen = isMonogramActive && tintHex == selectedColorHex
                var focused by remember { mutableStateOf(false) }
                val scale by animateFloatAsState(
                    targetValue = if (focused) 1.07f else 1f,
                    animationSpec = tween(140, easing = FastOutSlowInEasing),
                    label = "monogramTintScale"
                )
                Box(
                    modifier = Modifier
                        .size(itemSize + 8.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .tvClickable(
                            onFocusChangedState = { focused = it },
                            onClick = { onSelectTint(tintHex) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(itemSize + 6.dp)
                            .border(
                                width = if (focused) 2.8.dp else if (chosen) 2.dp else 0.dp,
                                color = when {
                                    focused -> palette.focusRing
                                    chosen -> Color.White.copy(alpha = 0.85f)
                                    else -> Color.Transparent
                                },
                                shape = CircleShape
                            )
                            .clip(CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        AvatarDisc(
                            avatar = null,
                            customUrl = null,
                            fallbackColor = tintHex,
                            initials = initials,
                            size = itemSize,
                            fontSizeSp = itemSize.value * 0.36f
                        )
                    }
                    if (chosen) {
                        SelectedCheckBadge(
                            modifier = Modifier.align(Alignment.BottomEnd),
                            badgeSize = 20.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CustomHttpsImageUrlCard(
    @StringRes titleRes: Int,
    @StringRes placeholderRes: Int,
    currentUrl: String?,
    isTv: Boolean,
    isCompact: Boolean,
    onApplyUrl: (String?) -> Unit,
    modifier: Modifier = Modifier,
    leadingPreview: @Composable () -> Unit
) {
    val palette = LocalQuernPalette.current
    var draft by remember(currentUrl) { mutableStateOf(currentUrl.orEmpty()) }
    var showError by remember { mutableStateOf(false) }
    var showTvInputDialog by remember { mutableStateOf(false) }
    val tvRowFocus = remember { FocusRequester() }
    DialogFocusReturnEffect(isOpen = showTvInputDialog, isTv = isTv, openerFocus = tvRowFocus)

    Surface(
        color = palette.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                leadingPreview()
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = qString(titleRes),
                        color = LumaTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = qString(R.string.profile_avatar_custom_url_privacy),
                        color = LumaTextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            if (isTv) {
                // On TV hardware, keyboard opens ONLY when user presses OK on this row.
                var rowFocused by remember { mutableStateOf(false) }
                Surface(
                    color = if (rowFocused) palette.accent.copy(alpha = 0.28f) else palette.glassElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        width = if (rowFocused) 2.dp else 1.dp,
                        color = if (rowFocused) palette.focusRing else palette.border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(tvRowFocus)
                        .clip(RoundedCornerShape(10.dp))
                        .tvClickable(
                            onFocusChangedState = { rowFocused = it },
                            onClick = {
                                draft = currentUrl.orEmpty()
                                showError = false
                                showTvInputDialog = true
                            }
                        )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = currentUrl ?: qString(R.string.profile_avatar_custom_url_tv_hint),
                            color = if (currentUrl != null) LumaTextPrimary else LumaTextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (currentUrl != null) {
                            Spacer(Modifier.width(8.dp))
                            SelectedCheckBadge(badgeSize = 18.dp)
                        }
                    }
                }
                if (currentUrl != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileOptionPill(
                            label = qString(R.string.profile_avatar_custom_url_clear),
                            selected = false,
                            isCompact = isCompact,
                            onClick = {
                                draft = ""
                                showError = false
                                onApplyUrl(null)
                            }
                        )
                    }
                }
            } else {
                val isTvDevice = isTvHardware(LocalContext.current)
                val inlineKeyboard = LocalSoftwareKeyboardController.current
                val inlineFieldRequester = remember { FocusRequester() }
                var inlineFieldState by remember { mutableStateOf(TvTextFieldState()) }
                LaunchedEffect(inlineFieldState.showKeyboardNonce) {
                    if (isTvDevice && inlineFieldState.showKeyboardNonce > 0) {
                        withFrameNanos { }
                        runCatching { inlineFieldRequester.requestFocus() }
                        withFrameNanos { }
                        inlineKeyboard?.show()
                    }
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        showError = false
                    },
                    readOnly = TvTextFieldPolicy.isReadOnly(isTvDevice, inlineFieldState),
                    placeholder = {
                        Text(
                            text = qString(placeholderRes),
                            color = LumaTextSecondary,
                            fontSize = 12.sp
                        )
                    },
                    singleLine = true,
                    isError = showError,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (isTvDevice) {
                                inlineFieldState = TvTextFieldPolicy.onSubmit(inlineFieldState)
                                inlineKeyboard?.hide()
                            }
                            val normalized = normalizeCustomAvatarUrl(draft)
                            if (draft.isBlank()) {
                                showError = false
                                onApplyUrl(null)
                            } else if (normalized != null) {
                                showError = false
                                onApplyUrl(normalized)
                            } else {
                                showError = true
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.focusRing,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(inlineFieldRequester)
                        .pointerInput(isTvDevice) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    if (isTvDevice && ev.changes.any { it.changedToDownIgnoreConsumed() }) {
                                        if (!inlineFieldState.isEditing) {
                                            ev.changes.forEach { it.consume() }
                                        }
                                        inlineFieldState = TvTextFieldPolicy.onPointerActivate(inlineFieldState)
                                    }
                                }
                            }
                        }
                        .onFocusChanged { if (!it.isFocused) inlineFieldState = TvTextFieldPolicy.onFocusLost(inlineFieldState) }
                        .onPreInterceptKeyBeforeSoftKeyboard { event ->
                            if (isTvDevice && (event.key == Key.Back || event.key == Key.Escape)) {
                                val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                    state = inlineFieldState,
                                    isKeyDown = event.type == KeyEventType.KeyDown,
                                    isKeyUp = event.type == KeyEventType.KeyUp
                                )
                                if (consumed) {
                                    inlineFieldState = next
                                    if (event.type == KeyEventType.KeyDown) {
                                        inlineKeyboard?.hide()
                                        runCatching { inlineFieldRequester.requestFocus() }
                                    }
                                    return@onPreInterceptKeyBeforeSoftKeyboard true
                                }
                            }
                            false
                        }
                        .onPreviewKeyEvent { event ->
                            when {
                                isTvDevice &&
                                    (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                                    val (next, consumed) = TvTextFieldPolicy.onActivateKeyEvent(
                                        state = inlineFieldState,
                                        isDirectionCenter = event.key == Key.DirectionCenter,
                                        isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter,
                                        isKeyDown = event.type == KeyEventType.KeyDown,
                                        isKeyUp = event.type == KeyEventType.KeyUp
                                    )
                                    inlineFieldState = next
                                    consumed
                                }
                                isTvDevice && (event.key == Key.Back || event.key == Key.Escape) -> {
                                    val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                        state = inlineFieldState,
                                        isKeyDown = event.type == KeyEventType.KeyDown,
                                        isKeyUp = event.type == KeyEventType.KeyUp
                                    )
                                    if (consumed) {
                                        inlineFieldState = next
                                        if (event.type == KeyEventType.KeyDown) {
                                            inlineKeyboard?.hide()
                                            runCatching { inlineFieldRequester.requestFocus() }
                                        }
                                        true
                                    } else false
                                }
                                else -> false
                            }
                        }
                )
                if (showError) {
                    Text(
                        text = qString(R.string.profile_avatar_custom_url_invalid),
                        color = Color(0xFFF87171),
                        fontSize = 11.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfileOptionPill(
                        label = qString(R.string.profile_avatar_custom_url_apply),
                        selected = true,
                        isCompact = isCompact,
                        onClick = {
                            val normalized = normalizeCustomAvatarUrl(draft)
                            if (normalized != null) {
                                showError = false
                                onApplyUrl(normalized)
                            } else {
                                showError = true
                            }
                        }
                    )
                    if (currentUrl != null || draft.isNotBlank()) {
                        ProfileOptionPill(
                            label = qString(R.string.profile_avatar_custom_url_clear),
                            selected = false,
                            isCompact = isCompact,
                            onClick = {
                                draft = ""
                                showError = false
                                onApplyUrl(null)
                            }
                        )
                    }
                }
            }
        }
    }

    if (showTvInputDialog) {
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val isTvDevice = isTvHardware(LocalContext.current)
        val dialogUrlRequester = remember { FocusRequester() }
        var dialogFieldState by remember { mutableStateOf(TvTextFieldState()) }
        LaunchedEffect(dialogFieldState.showKeyboardNonce) {
            if (isTvDevice && dialogFieldState.showKeyboardNonce > 0) {
                withFrameNanos { }
                runCatching { dialogUrlRequester.requestFocus() }
                withFrameNanos { }
                keyboard?.show()
            }
        }
        QuernAlertDialog(
            onDismissRequest = {
                if (isTvDevice && dialogFieldState.isEditing) {
                    dialogFieldState = TvTextFieldPolicy.onBack(dialogFieldState).first
                    keyboard?.hide()
                    runCatching { dialogUrlRequester.requestFocus() }
                } else {
                    showTvInputDialog = false
                }
            },
            containerColor = palette.surfaceElevated,
            title = {
                Text(
                    text = qString(titleRes),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = {
                            draft = it
                            showError = false
                        },
                        readOnly = TvTextFieldPolicy.isReadOnly(isTvDevice, dialogFieldState),
                        placeholder = {
                            Text(
                                text = qString(placeholderRes),
                                color = LumaTextSecondary,
                                fontSize = 12.sp
                            )
                        },
                        singleLine = true,
                        isError = showError,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = {
                            dialogFieldState = TvTextFieldPolicy.onSubmit(dialogFieldState)
                            keyboard?.hide()
                            if (isTvDevice) {
                                runCatching { dialogUrlRequester.requestFocus() }
                            } else if (!focusManager.moveFocus(FocusDirection.Down)) {
                                focusManager.moveFocus(FocusDirection.Next)
                            }
                        }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.focusRing,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(dialogUrlRequester)
                            .pointerInput(isTvDevice) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                                        if (isTvDevice && ev.changes.any { it.changedToDownIgnoreConsumed() }) {
                                            if (!dialogFieldState.isEditing) {
                                                ev.changes.forEach { it.consume() }
                                            }
                                            dialogFieldState = TvTextFieldPolicy.onPointerActivate(dialogFieldState)
                                        }
                                    }
                                }
                            }
                            .onFocusChanged { if (!it.isFocused) dialogFieldState = TvTextFieldPolicy.onFocusLost(dialogFieldState) }
                            .onPreInterceptKeyBeforeSoftKeyboard { event ->
                                if (isTvDevice && (event.key == Key.Back || event.key == Key.Escape)) {
                                    val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                        state = dialogFieldState,
                                        isKeyDown = event.type == KeyEventType.KeyDown,
                                        isKeyUp = event.type == KeyEventType.KeyUp
                                    )
                                    if (consumed) {
                                        dialogFieldState = next
                                        if (event.type == KeyEventType.KeyDown) {
                                            keyboard?.hide()
                                            runCatching { dialogUrlRequester.requestFocus() }
                                        }
                                        return@onPreInterceptKeyBeforeSoftKeyboard true
                                    }
                                }
                                false
                            }
                            .onPreviewKeyEvent { event ->
                                when {
                                    isTvDevice &&
                                        (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                                        val (next, consumed) = TvTextFieldPolicy.onActivateKeyEvent(
                                            state = dialogFieldState,
                                            isDirectionCenter = event.key == Key.DirectionCenter,
                                            isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter,
                                            isKeyDown = event.type == KeyEventType.KeyDown,
                                            isKeyUp = event.type == KeyEventType.KeyUp
                                        )
                                        dialogFieldState = next
                                        consumed
                                    }
                                    isTvDevice && (event.key == Key.Back || event.key == Key.Escape) -> {
                                        val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                            state = dialogFieldState,
                                            isKeyDown = event.type == KeyEventType.KeyDown,
                                            isKeyUp = event.type == KeyEventType.KeyUp
                                        )
                                        if (consumed) {
                                            dialogFieldState = next
                                            if (event.type == KeyEventType.KeyDown) {
                                                keyboard?.hide()
                                                runCatching { dialogUrlRequester.requestFocus() }
                                            }
                                            true
                                        } else false
                                    }
                                    else -> false
                                }
                            }
                            .tvTextFieldFocusEscape()
                    )
                    if (showError) {
                        Text(
                            text = qString(R.string.profile_avatar_custom_url_invalid),
                            color = Color(0xFFF87171),
                            fontSize = 11.sp
                        )
                    }
                    Text(
                        text = qString(R.string.profile_avatar_custom_url_privacy),
                        color = LumaTextSecondary,
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (draft.isBlank()) {
                            showError = false
                            showTvInputDialog = false
                            onApplyUrl(null)
                        } else {
                            val normalized = normalizeCustomAvatarUrl(draft)
                            if (normalized != null) {
                                showError = false
                                showTvInputDialog = false
                                onApplyUrl(normalized)
                            } else {
                                showError = true
                            }
                        }
                    }
                ) {
                    Text(qString(R.string.profile_avatar_custom_url_apply), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTvInputDialog = false }) {
                    Text(qString(R.string.common_cancel), color = LumaTextSecondary)
                }
            }
        )
    }
}

@Composable
internal fun SelectedCheckBadge(
    modifier: Modifier = Modifier,
    badgeSize: Dp = 20.dp,
    contentDescription: String? = null
) {
    Box(
        modifier = modifier
            .size(badgeSize)
            .clip(CircleShape)
            .background(LumaGreen)
            .border(1.5.dp, Color.Black, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Check,
            contentDescription = contentDescription,
            tint = Color.Black,
            modifier = Modifier.size(badgeSize * 0.62f)
        )
    }
}

@Composable
internal fun ProfileOptionPill(
    label: String,
    selected: Boolean,
    isCompact: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> palette.accent
        selected -> palette.accent.copy(alpha = 0.78f)
        else -> palette.glassElevated
    }
    val fg = if (focused || selected) palette.onAccent else LumaTextPrimary
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = if (focused) BorderStroke(2.dp, palette.focusRing) else null,
        modifier = Modifier
            .then(if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier)
            .clip(RoundedCornerShape(999.dp))
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(
                horizontal = 14.dp,
                vertical = if (isCompact) 11.dp else 7.dp
            )
        ) {
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
