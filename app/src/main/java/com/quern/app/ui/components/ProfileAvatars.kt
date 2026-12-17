@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.quern.app.ui.components

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import com.quern.app.ui.components.QuernFocusTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString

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
 * Artwork source (66 original images owned by Shadow Studio, bundled offline as 256x256 lossy WebP
 * in drawable-nodpi — see docs/avatar-sources.md):
 * - Animals (22), Characters (19), People (25)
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
    // Animals (22)
    ProfileAvatar("panther", R.drawable.av_panther, ProfileAvatarGroup.ANIMALS, 0xFF686D7A),
    ProfileAvatar("eagle", R.drawable.av_eagle, ProfileAvatarGroup.ANIMALS, 0xFFD0D3DC),
    ProfileAvatar("dragon", R.drawable.av_dragon, ProfileAvatarGroup.ANIMALS, 0xFF944228),
    ProfileAvatar("penguin", R.drawable.av_penguin, ProfileAvatarGroup.ANIMALS, 0xFF0690A0),
    ProfileAvatar("cat", R.drawable.av_cat, ProfileAvatarGroup.ANIMALS, 0xFFAF1662),
    ProfileAvatar("fox", R.drawable.av_fox, ProfileAvatarGroup.ANIMALS, 0xFFCA661C),
    ProfileAvatar("bear", R.drawable.av_bear, ProfileAvatarGroup.ANIMALS, 0xFFAFCD69),
    ProfileAvatar("pegasus", R.drawable.av_pegasus, ProfileAvatarGroup.ANIMALS, 0xFF26737A),
    ProfileAvatar("lion", R.drawable.av_lion, ProfileAvatarGroup.ANIMALS, 0xFF7A4D27),
    ProfileAvatar("unicorn", R.drawable.av_unicorn, ProfileAvatarGroup.ANIMALS, 0xFF433998),
    ProfileAvatar("bunny", R.drawable.av_bunny, ProfileAvatarGroup.ANIMALS, 0xFFDE9096),
    ProfileAvatar("owl", R.drawable.av_owl, ProfileAvatarGroup.ANIMALS, 0xFF2E7149),
    ProfileAvatar("eagle_blue", R.drawable.av_eagle_blue, ProfileAvatarGroup.ANIMALS, 0xFF1063D5),
    ProfileAvatar("wolf", R.drawable.av_wolf, ProfileAvatarGroup.ANIMALS, 0xFF29297A),
    ProfileAvatar("phoenix", R.drawable.av_phoenix, ProfileAvatarGroup.ANIMALS, 0xFFEC8667),
    ProfileAvatar("koala", R.drawable.av_koala, ProfileAvatarGroup.ANIMALS, 0xFF8C9BAD),
    ProfileAvatar("frog", R.drawable.av_frog, ProfileAvatarGroup.ANIMALS, 0xFFD8BF59),
    ProfileAvatar("dog", R.drawable.av_dog, ProfileAvatarGroup.ANIMALS, 0xFF955018),
    ProfileAvatar("panda", R.drawable.av_panda, ProfileAvatarGroup.ANIMALS, 0xFFC3C2C2),
    ProfileAvatar("elephant", R.drawable.av_elephant, ProfileAvatarGroup.ANIMALS, 0xFF93C0E5),
    ProfileAvatar("cow", R.drawable.av_cow, ProfileAvatarGroup.ANIMALS, 0xFF986F53),
    ProfileAvatar("pig", R.drawable.av_pig, ProfileAvatarGroup.ANIMALS, 0xFFEEB1B0),

    // Characters (19)
    ProfileAvatar("king", R.drawable.av_king, ProfileAvatarGroup.CHARACTERS, 0xFFB48950),
    ProfileAvatar("ruby", R.drawable.av_ruby, ProfileAvatarGroup.CHARACTERS, 0xFF890717),
    ProfileAvatar("robot", R.drawable.av_robot, ProfileAvatarGroup.CHARACTERS, 0xFFE7AE40),
    ProfileAvatar("star", R.drawable.av_star, ProfileAvatarGroup.CHARACTERS, 0xFF4BA6C2),
    ProfileAvatar("crystal_head", R.drawable.av_crystal_head, ProfileAvatarGroup.CHARACTERS, 0xFFEBE7E5),
    ProfileAvatar("mask_aurora", R.drawable.av_mask_aurora, ProfileAvatarGroup.CHARACTERS, 0xFF648BAB),
    ProfileAvatar("mask_jade", R.drawable.av_mask_jade, ProfileAvatarGroup.CHARACTERS, 0xFF407251),
    ProfileAvatar("lamassu", R.drawable.av_lamassu, ProfileAvatarGroup.CHARACTERS, 0xFF031F74),
    ProfileAvatar("head_crimson", R.drawable.av_head_crimson, ProfileAvatarGroup.CHARACTERS, 0xFF7A1330),
    ProfileAvatar("astronaut", R.drawable.av_astronaut, ProfileAvatarGroup.CHARACTERS, 0xFF117DCA),
    ProfileAvatar("mask_ruby", R.drawable.av_mask_ruby, ProfileAvatarGroup.CHARACTERS, 0xFF7A0513),
    ProfileAvatar("elf", R.drawable.av_elf, ProfileAvatarGroup.CHARACTERS, 0xFF2C7A14),
    ProfileAvatar("wizard", R.drawable.av_wizard, ProfileAvatarGroup.CHARACTERS, 0xFF5F70B4),
    ProfileAvatar("ghost", R.drawable.av_ghost, ProfileAvatarGroup.CHARACTERS, 0xFFB0C8E9),
    ProfileAvatar("alien", R.drawable.av_alien, ProfileAvatarGroup.CHARACTERS, 0xFF2D7A03),
    ProfileAvatar("vampire", R.drawable.av_vampire, ProfileAvatarGroup.CHARACTERS, 0xFF7A070E),
    ProfileAvatar("detective", R.drawable.av_detective, ProfileAvatarGroup.CHARACTERS, 0xFF604E7A),
    ProfileAvatar("ninja", R.drawable.av_ninja, ProfileAvatarGroup.CHARACTERS, 0xFFB8321E),
    ProfileAvatar("viking", R.drawable.av_viking, ProfileAvatarGroup.CHARACTERS, 0xFF9C7A3C),

    // People (25)
    ProfileAvatar("girl_lilac", R.drawable.av_girl_lilac, ProfileAvatarGroup.PEOPLE, 0xFFAB93D8),
    ProfileAvatar("woman_amethyst", R.drawable.av_woman_amethyst, ProfileAvatarGroup.PEOPLE, 0xFF4C257A),
    ProfileAvatar("boy_mint", R.drawable.av_boy_mint, ProfileAvatarGroup.PEOPLE, 0xFF5FBCA3),
    ProfileAvatar("elder", R.drawable.av_elder, ProfileAvatarGroup.PEOPLE, 0xFF725E53),
    ProfileAvatar("woman_rose", R.drawable.av_woman_rose, ProfileAvatarGroup.PEOPLE, 0xFFA66556),
    ProfileAvatar("man_navy", R.drawable.av_man_navy, ProfileAvatarGroup.PEOPLE, 0xFF253E7A),
    ProfileAvatar("family", R.drawable.av_family, ProfileAvatarGroup.PEOPLE, 0xFFD8D2CB),
    ProfileAvatar("woman_blue", R.drawable.av_woman_blue, ProfileAvatarGroup.PEOPLE, 0xFF0B8AE0),
    ProfileAvatar("chef", R.drawable.av_chef, ProfileAvatarGroup.PEOPLE, 0xFFD9BCA4),
    ProfileAvatar("artist", R.drawable.av_artist, ProfileAvatarGroup.PEOPLE, 0xFFD15A49),
    ProfileAvatar("woman_hijab", R.drawable.av_woman_hijab, ProfileAvatarGroup.PEOPLE, 0xFF5C85BE),
    ProfileAvatar("man_beard", R.drawable.av_man_beard, ProfileAvatarGroup.PEOPLE, 0xFF8E794D),
    ProfileAvatar("girl_apricot", R.drawable.av_girl_apricot, ProfileAvatarGroup.PEOPLE, 0xFFE6A06F),
    ProfileAvatar("man_paprika", R.drawable.av_man_paprika, ProfileAvatarGroup.PEOPLE, 0xFFA55637),
    ProfileAvatar("woman_afro", R.drawable.av_woman_afro, ProfileAvatarGroup.PEOPLE, 0xFF7D4527),
    ProfileAvatar("man_flaxen", R.drawable.av_man_flaxen, ProfileAvatarGroup.PEOPLE, 0xFFE6C685),
    ProfileAvatar("woman_scarlet", R.drawable.av_woman_scarlet, ProfileAvatarGroup.PEOPLE, 0xFFB43E34),
    ProfileAvatar("teen_glasses", R.drawable.av_teen_glasses, ProfileAvatarGroup.PEOPLE, 0xFF78797D),
    ProfileAvatar("woman_orchid", R.drawable.av_woman_orchid, ProfileAvatarGroup.PEOPLE, 0xFFBA7DA3),
    ProfileAvatar("baseball_cap", R.drawable.av_baseball_cap, ProfileAvatarGroup.PEOPLE, 0xFF6B6C42),
    ProfileAvatar("woman_peacock", R.drawable.av_woman_peacock, ProfileAvatarGroup.PEOPLE, 0xFF446B63),
    ProfileAvatar("gamer", R.drawable.av_gamer, ProfileAvatarGroup.PEOPLE, 0xFF6B3AC8),
    ProfileAvatar("woman_vanilla", R.drawable.av_woman_vanilla, ProfileAvatarGroup.PEOPLE, 0xFFE4C79A),
    ProfileAvatar("punk", R.drawable.av_punk, ProfileAvatarGroup.PEOPLE, 0xFFE0662A),
    ProfileAvatar("queen", R.drawable.av_queen, ProfileAvatarGroup.PEOPLE, 0xFF7A3D7E)
)

private val ProfileAvatarByKey: Map<String, ProfileAvatar> =
    ProfileAvatarSet.associateBy { it.key }

/**
 * Backward-compatibility table mapping removed persisted avatar keys (and older chained aliases)
 * to their closest current bundled crystal avatar so existing profiles and synced accounts keep a picture.
 */
private val LegacyAvatarKeyMap: Map<String, String> = mapOf(
    // Removed keys from the previous avatar set
    "tiger" to "panther",
    "rabbit" to "bunny",
    "octopus" to "frog",
    "mage" to "wizard",
    "superhero" to "man_navy",
    "genie" to "lamassu",
    "cook" to "chef",
    "scientist" to "crystal_head",
    "person_nora" to "woman_amethyst",
    "person_tariq" to "man_navy",
    "person_layla" to "woman_rose",
    "person_amara" to "woman_blue",
    "person_clara" to "girl_lilac",
    "person_kenji" to "head_crimson",
    "person_samira" to "artist",
    "person_zayd" to "king",
    "person_hana" to "chef",
    "person_karim" to "elder",
    "person_maya" to "girl_lilac",
    "person_adam" to "boy_mint",
    "person_yara" to "woman_amethyst",
    "person_leo" to "boy_mint",
    "person_sara" to "woman_rose",
    // Earlier legacy aliases chained to current crystal keys
    "paw" to "dog",
    "rocket" to "astronaut",
    "football" to "lion",
    "basketball" to "panther",
    "music" to "artist",
    "heart" to "cat",
    "moon" to "owl",
    "sun" to "fox",
    "flower" to "woman_rose",
    "tree" to "koala",
    "bolt" to "man_navy",
    "diamond" to "lamassu",
    "bee" to "frog",
    "bird" to "penguin",
    "movie" to "detective",
    "headphones" to "head_crimson",
    "palette" to "artist",
    "sparkle" to "wizard",
    "cake" to "chef",
    "icecream" to "bear",
    "castle" to "dragon",
    "wave" to "frog",
    "baby" to "bear",
    "anchor" to "wolf",
    "person_classic" to "woman_amethyst",
    "person_glasses" to "head_crimson",
    "person_shades" to "boy_mint",
    "person_cap" to "boy_mint",
    "person_bob" to "girl_lilac",
    "person_bun" to "woman_amethyst",
    "whale" to "frog",
    "butterfly" to "unicorn",
    "crown" to "lion",
    "aurora" to "elf",
    "prism" to "crystal_head",
    "orbit" to "astronaut",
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
private val AvatarBadgeDarkFill = Color(0xFF151921)
private val AvatarBadgeDarkRing = Color(0xFF0E1118)

/**
 * Circular profile avatar with optional overlay badges:
 * - Main profile: gold crown in a dark circle at top-left (always top-left, even in RTL).
 * - Active profile: white check in an accent circle at bottom-centre.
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
            Box(
                modifier = Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .offset(x = -(badgeSize * 0.14f), y = -(badgeSize * 0.14f))
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(AvatarBadgeDarkFill)
                    .border(1.dp, MainProfileCrownGold.copy(alpha = 0.72f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(badgeSize * 0.58f)) {
                    val w = this.size.width
                    val h = this.size.height
                    val crown = Path().apply {
                        moveTo(w * 0.10f, h * 0.80f)
                        lineTo(w * 0.06f, h * 0.28f)
                        lineTo(w * 0.32f, h * 0.52f)
                        lineTo(w * 0.50f, h * 0.14f)
                        lineTo(w * 0.68f, h * 0.52f)
                        lineTo(w * 0.94f, h * 0.28f)
                        lineTo(w * 0.90f, h * 0.80f)
                        close()
                    }
                    drawPath(crown, color = MainProfileCrownGold)
                }
            }
        }

        if (isActiveProfile) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = badgeSize * 0.24f)
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(palette.accent)
                    .border(1.5.dp, AvatarBadgeDarkRing, CircleShape),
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
