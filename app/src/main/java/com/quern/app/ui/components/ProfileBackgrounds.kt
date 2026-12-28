package com.quern.app.ui.components

import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.transform.Transformation
import com.quern.app.R
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.UserProfile
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.QuernPalette
import com.quern.app.ui.theme.qString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Quern original profile wallpaper preset.
 * Vivid scenes are optional per-profile choices. Choosing one also applies its color
 * ([AppThemePreset.forBackground]); changing the theme later keeps the scene.
 */
data class ProfileBackgroundPreset(
    val key: String,
    @StringRes val nameRes: Int,
    val artwork: ProfileBackgroundArtwork
)

data class ProfileBackgroundArtwork(
    @DrawableRes val landscape: Int,
    @DrawableRes val portrait: Int,
    val dimAlpha: Float = 0.62f
)

private fun artworkPreset(
    key: String,
    @StringRes nameRes: Int,
    @DrawableRes landscape: Int,
    @DrawableRes portrait: Int,
    dimAlpha: Float = 0.62f
): ProfileBackgroundPreset = ProfileBackgroundPreset(
    key = key,
    nameRes = nameRes,
    artwork = ProfileBackgroundArtwork(landscape, portrait, dimAlpha)
)

val ProfileBackgroundSet: List<ProfileBackgroundPreset> = listOf(
    // Landscape and portrait artwork share a stable key across devices.
    artworkPreset(
        "vivid_ruby", R.string.profile_bg_vivid_ruby,
        R.drawable.bg_vivid_ruby_land, R.drawable.bg_vivid_ruby_port,
        dimAlpha = 0.45f
    ),
    artworkPreset(
        "vivid_amethyst", R.string.profile_bg_vivid_amethyst,
        R.drawable.bg_vivid_amethyst_land, R.drawable.bg_vivid_amethyst_port,
        dimAlpha = 0.50f
    ),
    artworkPreset(
        "vivid_aurora", R.string.profile_bg_vivid_aurora,
        R.drawable.bg_vivid_aurora_land, R.drawable.bg_vivid_aurora_port,
        dimAlpha = 0.50f
    ),
    artworkPreset(
        "vivid_amber", R.string.profile_bg_vivid_amber,
        R.drawable.bg_vivid_amber_land, R.drawable.bg_vivid_amber_port,
        dimAlpha = 0.50f
    ),
    artworkPreset(
        "vivid_emerald", R.string.profile_bg_vivid_emerald,
        R.drawable.bg_vivid_emerald_land, R.drawable.bg_vivid_emerald_port,
        dimAlpha = 0.45f
    ),
    artworkPreset(
        "vivid_rosegold", R.string.profile_bg_vivid_rosegold,
        R.drawable.bg_vivid_rosegold_land, R.drawable.bg_vivid_rosegold_port,
        dimAlpha = 0.50f
    ),
    artworkPreset(
        "vivid_meadow", R.string.profile_bg_vivid_meadow,
        R.drawable.bg_vivid_meadow_land, R.drawable.bg_vivid_meadow_port,
        dimAlpha = 0.68f
    ),
    artworkPreset(
        "vivid_orbit", R.string.profile_bg_vivid_orbit,
        R.drawable.bg_vivid_orbit_land, R.drawable.bg_vivid_orbit_port,
        dimAlpha = 0.32f
    ),
    artworkPreset(
        "vivid_forest", R.string.profile_bg_vivid_forest,
        R.drawable.bg_vivid_forest_land, R.drawable.bg_vivid_forest_port,
        dimAlpha = 0.42f
    ),
    artworkPreset(
        "vivid_rain", R.string.profile_bg_vivid_rain,
        R.drawable.bg_vivid_rain_land, R.drawable.bg_vivid_rain_port,
        dimAlpha = 0.38f
    ),
    // 6 Split Arc 3D theme wallpapers
    artworkPreset(
        "crystal_ruby", R.string.profile_bg_crystal_ruby,
        R.drawable.bg_ruby_land, R.drawable.bg_ruby_port
    ),
    artworkPreset(
        "crystal_amethyst", R.string.profile_bg_crystal_amethyst,
        R.drawable.bg_amethyst_land, R.drawable.bg_amethyst_port
    ),
    artworkPreset(
        "crystal_aurora", R.string.profile_bg_crystal_aurora,
        R.drawable.bg_aurora_land, R.drawable.bg_aurora_port
    ),
    artworkPreset(
        "crystal_amber", R.string.profile_bg_crystal_amber,
        R.drawable.bg_amber_land, R.drawable.bg_amber_port
    ),
    artworkPreset(
        "crystal_emerald", R.string.profile_bg_crystal_emerald,
        R.drawable.bg_emerald_land, R.drawable.bg_emerald_port
    ),
    artworkPreset(
        "crystal_rosegold", R.string.profile_bg_crystal_rosegold,
        R.drawable.bg_rosegold_land, R.drawable.bg_rosegold_port
    ),
    // 4 original serene natural landscape wallpapers (already dark twilight compositions)
    artworkPreset(
        "land_emerald_lake", R.string.profile_bg_land_emerald_lake,
        R.drawable.bg_land_emerald_lake_land, R.drawable.bg_land_emerald_lake_port,
        dimAlpha = 0.34f
    ),
    artworkPreset(
        "land_amber_dunes", R.string.profile_bg_land_amber_dunes,
        R.drawable.bg_land_amber_dunes_land, R.drawable.bg_land_amber_dunes_port,
        dimAlpha = 0.34f
    ),
    artworkPreset(
        "land_indigo_fjord", R.string.profile_bg_land_indigo_fjord,
        R.drawable.bg_land_indigo_fjord_land, R.drawable.bg_land_indigo_fjord_port,
        dimAlpha = 0.34f
    ),
    artworkPreset(
        "land_rose_violet_peaks", R.string.profile_bg_land_rose_violet_peaks,
        R.drawable.bg_land_rose_violet_peaks_land, R.drawable.bg_land_rose_violet_peaks_port,
        dimAlpha = 0.34f
    )
)

private val ProfileBackgroundByKey: Map<String, ProfileBackgroundPreset> =
    ProfileBackgroundSet.associateBy { it.key }

fun profileBackgroundFor(key: String?): ProfileBackgroundPreset =
    AppThemePreset.migrateBackgroundKey(key)
        ?.let { ProfileBackgroundByKey[it] }
        ?: ProfileBackgroundByKey.getValue(AppThemePreset.RUBY.backgroundKey)

/** True when the profile explicitly chose a bundled wallpaper or a valid custom HTTPS URL. */
fun UserProfile?.hasCustomBackground(): Boolean {
    if (this == null) return false
    if (normalizeCustomAvatarUrl(backgroundUrl) != null) return true
    val key = AppThemePreset.migrateBackgroundKey(
        backgroundKey?.takeIf { it.isNotBlank() }
    ) ?: return false
    return ProfileBackgroundByKey.containsKey(key)
}

/**
 * Full-screen or tile background for a [UserProfile]:
 * - Bundled WebP artwork decoded off-thread and veiled once for crisp UI readability.
 * - Optional custom HTTPS background image loaded once via Coil, downscaled to screen/tile and
 *   dimmed off-thread, falling back to the preset on error.
 * - Legacy removed keys fall back cleanly to the active theme's wallpaper.
 */
@Composable
fun ProfileBackgroundLayer(
    profile: UserProfile?,
    palette: QuernPalette = LocalQuernPalette.current,
    modifier: Modifier = Modifier,
    isTile: Boolean = false
) {
    if (palette.amoled) {
        Box(modifier.fillMaxSize().background(Color.Black))
        return
    }
    val key = remember(profile?.backgroundKey, palette.crystalBackgroundKey) {
        val migrated = AppThemePreset.migrateBackgroundKey(profile?.backgroundKey)
        if (migrated != null && ProfileBackgroundByKey.containsKey(migrated)) {
            migrated
        } else {
            palette.crystalBackgroundKey
        }
    }
    val preset = remember(key) { profileBackgroundFor(key) }
    val customUrl = remember(profile?.backgroundUrl) { normalizeCustomAvatarUrl(profile?.backgroundUrl) }
    ProfileBackgroundSurface(
        preset = preset,
        customUrl = customUrl,
        palette = palette,
        modifier = modifier,
        isTile = isTile
    )
}

@Composable
fun ProfileBackgroundSurface(
    preset: ProfileBackgroundPreset,
    customUrl: String?,
    palette: QuernPalette = LocalQuernPalette.current,
    modifier: Modifier = Modifier,
    isTile: Boolean = false
) {
    val context = LocalContext.current
    var customFailed by remember(customUrl) { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        if (customUrl == null || customFailed) {
            WallpaperBackground(preset.artwork, Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(palette.background))
        }

        if (customUrl != null && !customFailed) {
            val targetW = if (isTile) 360 else 1280
            val targetH = if (isTile) 220 else 720
            val request = remember(customUrl, targetW, targetH, isTile) {
                ImageRequest.Builder(context)
                    .data(customUrl)
                    .size(targetW, targetH)
                    .precision(Precision.INEXACT)
                    .transformations(ProfileBackgroundDimTransformation(dimAlpha = if (isTile) 0.44f else 0.62f))
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .crossfade(280)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                onError = { customFailed = true },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

// Bound simultaneous native decodes when focus or orientation changes, or the picker mounts tiles.
private val wallpaperDecodeDispatcher = Dispatchers.IO.limitedParallelism(1)

@Composable
private fun WallpaperBackground(artwork: ProfileBackgroundArtwork, modifier: Modifier) {
    val resources = LocalContext.current.resources
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val resource = if (landscape) artwork.landscape else artwork.portrait
    var target by remember { mutableStateOf(IntSize.Zero) }
    // The composition owns only the current, dimmed bitmap. Changing the resource or window
    // size drops the old reference without recycling a bitmap still in use by the renderer.
    var bitmap by remember(resources, resource, target, artwork.dimAlpha) {
        mutableStateOf<ImageBitmap?>(null)
    }
    LaunchedEffect(resources, resource, target, artwork.dimAlpha) {
        if (target.width > 0 && target.height > 0) {
            bitmap = withContext(wallpaperDecodeDispatcher) {
                decodeWallpaperBackground(resources, resource, target)?.let { decoded ->
                    applyBackgroundVeil(decoded, artwork.dimAlpha)
                    decoded.asImageBitmap()
                }
            }
        }
    }
    Box(modifier.background(Color(0xFF05070C)).onSizeChanged { target = it }) {
        bitmap?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

private fun decodeWallpaperBackground(
    resources: Resources,
    @DrawableRes resource: Int,
    target: IntSize
): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeResource(resources, resource, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    // Never decode below the target: art a little larger than the screen would be halved and blur.
    var sample = 1
    while (options.outWidth / (sample * 2) >= target.width &&
        options.outHeight / (sample * 2) >= target.height
    ) {
        sample *= 2
    }
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    options.inScaled = false
    options.inMutable = true
    // The veil is painted directly into this bitmap. Keep full precision for dark gradients.
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    return BitmapFactory.decodeResource(resources, resource, options)
}

/**
 * Bakes dark readability dimming + soft edge vignette ONCE off the UI thread when decoding a
 * custom HTTPS profile background image, so every frame costs ONE single opaque quad draw.
 */
private class ProfileBackgroundDimTransformation(
    private val dimAlpha: Float
) : Transformation {
    override val cacheKey: String = "ProfileBgDim_${(dimAlpha * 100).roundToInt()}"

    override suspend fun transform(input: Bitmap, size: coil.size.Size): Bitmap {
        val out = input.copy(Bitmap.Config.ARGB_8888, true)
        applyBackgroundVeil(out, dimAlpha)
        return out
    }
}

private fun applyBackgroundVeil(bitmap: Bitmap, dimAlpha: Float) {
    val w = bitmap.width
    val h = bitmap.height
    val canvas = android.graphics.Canvas(bitmap)
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // Uniform dark readability scrim
    p.shader = null
    p.color = android.graphics.Color.argb((dimAlpha.coerceIn(0f, 0.9f) * 255f).roundToInt(), 5, 7, 12)
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)

    // Bottom grounding gradient
    p.color = android.graphics.Color.WHITE
    p.shader = LinearGradient(
        0f, 0f, 0f, h.toFloat(),
        intArrayOf(
            android.graphics.Color.argb(32, 0, 0, 0),
            android.graphics.Color.TRANSPARENT,
            android.graphics.Color.argb(120, 0, 0, 0)
        ),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)

    // Soft outer vignette
    p.shader = RadialGradient(
        w * 0.5f, h * 0.46f, max(w, h) * 0.78f,
        intArrayOf(
            android.graphics.Color.TRANSPARENT,
            android.graphics.Color.argb(128, 0, 0, 0)
        ),
        floatArrayOf(0.35f, 1f),
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)

    bitmap.setHasAlpha(false)
}

/**
 * D-pad friendly wallpaper picker with a custom HTTPS background section.
 */
@Composable
fun ProfileBackgroundPicker(
    selectedKey: String?,
    customUrl: String?,
    onSelectPreset: (String) -> Unit,
    onApplyCustomUrl: (String?) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalQuernPalette.current
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val isTv = remember(context) { isTvHardware(context) }

    val activeKey = remember(selectedKey, palette.crystalBackgroundKey) {
        val migrated = AppThemePreset.migrateBackgroundKey(selectedKey)
        if (migrated != null && ProfileBackgroundByKey.containsKey(migrated)) {
            migrated
        } else {
            palette.crystalBackgroundKey
        }
    }
    val validCustomUrl = remember(customUrl) { normalizeCustomAvatarUrl(customUrl) }
    // Open at the new scenes when there is no explicit wallpaper. Do not jump on selection.
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = ProfileBackgroundSet.indexOfFirst {
            it.key == AppThemePreset.migrateBackgroundKey(selectedKey)
        }.coerceAtLeast(0)
    )

    val cardWidth = if (isCompact) 144.dp else 168.dp
    val cardHeight = if (isCompact) 92.dp else 104.dp

    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(ProfileBackgroundSet, key = { _, p -> p.key }) { _, preset ->
                val chosen = validCustomUrl == null && preset.key == activeKey
                var focused by remember { mutableStateOf(false) }
                val scale by animateFloatAsState(
                    targetValue = if (focused) 1.05f else 1f,
                    animationSpec = tween(140, easing = FastOutSlowInEasing),
                    label = "bgCardScale"
                )
                Box(
                    modifier = Modifier
                        .size(width = cardWidth, height = cardHeight)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .tvClickable(
                            onFocusChangedState = { focused = it },
                            onClick = { onSelectPreset(preset.key) }
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                            .border(
                                width = if (focused) 2.5.dp else if (chosen) 2.dp else 1.dp,
                                color = when {
                                    focused -> palette.focusRing
                                    chosen -> Color.White.copy(alpha = 0.88f)
                                    else -> Color.White.copy(alpha = 0.16f)
                                },
                                shape = RoundedCornerShape(14.dp)
                            )
                    ) {
                        ProfileBackgroundSurface(
                            preset = preset,
                            customUrl = null,
                            palette = palette,
                            isTile = true,
                            modifier = Modifier.fillMaxSize()
                        )
                        // Bottom label bar
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                    )
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = qString(preset.nameRes),
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = if (chosen || focused) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // The icon color this wallpaper applies when chosen.
                    AppThemePreset.forBackground(preset.key)?.let { color ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(7.dp)
                                .size(28.dp)
                                .background(Color.Black.copy(alpha = 0.62f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            QuernBrandMark(size = 24.dp, theme = color)
                        }
                    }

                    if (chosen) {
                        SelectedCheckBadge(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(7.dp),
                            badgeSize = 22.dp
                        )
                    }
                }
            }
        }

        val activePreset = profileBackgroundFor(activeKey)
        CustomHttpsImageUrlCard(
            titleRes = R.string.profile_bg_custom_url_title,
            placeholderRes = R.string.profile_bg_custom_url_placeholder,
            currentUrl = validCustomUrl,
            isTv = isTv,
            isCompact = isCompact,
            onApplyUrl = onApplyCustomUrl,
            leadingPreview = {
                if (validCustomUrl != null) {
                    Box(
                        modifier = Modifier
                            .size(width = 58.dp, height = 36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                    ) {
                        ProfileBackgroundSurface(
                            preset = activePreset,
                            customUrl = validCustomUrl,
                            palette = palette,
                            isTile = true,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Filled.Image,
                        contentDescription = null,
                        tint = LumaTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        )
    }
}
