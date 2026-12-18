package com.quern.app.ui.components

import android.util.Log
import com.quern.app.BuildConfig
import com.quern.app.R
import com.quern.app.ui.DetailPlayerReturnPolicy
import com.quern.app.data.PosterArtworkResolver
import com.quern.app.data.ReleaseAlertHelper
import com.quern.app.data.WatchedPolicy
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import com.quern.app.ui.theme.qString
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.util.DisplayMetrics
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import com.quern.app.domain.model.AppIconOption
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.memory.MemoryCache
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import com.quern.app.domain.model.CardCornerPreset
import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CardSizePreset
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.UiModeOverride
import com.quern.app.domain.model.WatchProgress
import com.quern.app.domain.model.homeEpisodeTag
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LocalQuernScaledDensity
import com.quern.app.ui.theme.LocalQuernStrings
import com.quern.app.ui.theme.LumaAmber
import com.quern.app.ui.theme.LumaGlassBorder
import com.quern.app.ui.theme.LumaGlassFill
import com.quern.app.ui.theme.LumaGlassFillStrong
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import kotlin.math.abs

private val PillShape = RoundedCornerShape(999.dp)

/**
 * High-contrast, theme-aware Switch colors for both ON and OFF states.
 * Explicitly sets unchecked thumb, track, and subtle border so OFF switches never disappear
 * when the theme's Material3 outline color is transparent, and stays crisp across light and dark accents.
 */
@Composable
fun quernSwitchColors(onAccentSurface: Boolean = false): SwitchColors {
    val palette = LocalQuernPalette.current
    val isLightAccent = palette.onAccent != Color.White
    return SwitchDefaults.colors(
        checkedThumbColor = when {
            onAccentSurface && isLightAccent -> Color.White
            onAccentSurface -> palette.accent
            else -> palette.onAccent
        },
        checkedTrackColor = when {
            onAccentSurface && isLightAccent -> LumaGreen
            onAccentSurface -> Color.White
            else -> palette.accent
        },
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = Color(0xFFCBD5E1),
        uncheckedTrackColor = if (onAccentSurface) Color(0xFF0F131A).copy(alpha = 0.78f) else Color(0xFF1D232E),
        uncheckedBorderColor = if (onAccentSurface && isLightAccent) {
            Color(0xFF0F131A).copy(alpha = 0.45f)
        } else {
            Color(0xFF4B5568)
        }
    )
}

/**
 * TV-safe single-node focus + click modifier.
 * IMPORTANT: Never combine .focusable() with .clickable() in Jetpack Compose —
 * clickable() already registers a focus target that handles both D-Pad focus and OK/Enter!
 * Uses indication = null so Material3's default rectangular focus overlay/ripple node
 * isn't allocated or drawn behind custom TV focus cards.
 *
 * When rendered inside [LocalContentFocusMemory], automatically registers a remembered
 * [FocusRequester] and records it whenever this item gains focus so returning RIGHT (LEFT in RTL)
 * from the floating TV navigation rail restores this exact item reliably.
 */
@Composable
fun Modifier.tvClickable(
    enabled: Boolean = true,
    onFocusChangedState: (Boolean) -> Unit = {},
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier {
    val memory = LocalContentFocusMemory.current
    val rememberRequester = if (memory != null) remember { FocusRequester() } else null
    if (memory != null && rememberRequester != null) {
        DisposableEffect(memory, rememberRequester) {
            onDispose { memory.clear(rememberRequester) }
        }
    }
    val focusModifier = this
        .then(if (rememberRequester != null) Modifier.focusRequester(rememberRequester) else Modifier)
        .onFocusChanged { state ->
            val focused = state.isFocused
            if (focused && memory != null && rememberRequester != null) {
                memory.record(rememberRequester)
            }
            onFocusChangedState(focused)
            if (focused) onFocused()
        }
    return if (onLongClick != null) {
        focusModifier.tvLongClickable(
            enabled = enabled,
            onLongClick = onLongClick,
            onClick = onClick
        )
    } else {
        focusModifier.clickable(
            interactionSource = null,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.tvLongClickable(
    enabled: Boolean,
    onLongClick: () -> Unit,
    onClick: () -> Unit
): Modifier {
    var longPressConsumed by remember { mutableStateOf(false) }
    return this
        .onPreviewKeyEvent { event ->
            if (!enabled) return@onPreviewKeyEvent false
            when {
                event.key == Key.Menu -> {
                    if (event.type == KeyEventType.KeyDown) onLongClick()
                    true
                }
                event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        // The KeyUp of the last long press went to the menu dialog, so start clean.
                        longPressConsumed = false
                        false
                    } else if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount > 0) {
                        if (!longPressConsumed) {
                            longPressConsumed = true
                            onLongClick()
                        }
                        true
                    } else if (event.type == KeyEventType.KeyUp && longPressConsumed) {
                        longPressConsumed = false
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
        .combinedClickable(
            interactionSource = null,
            indication = null,
            enabled = enabled,
            onLongClick = onLongClick,
            onClick = onClick
        )
}

/**
 * Lets TV D-pad UP / DOWN escape a single-line text field cleanly instead of trapping focus
 * inside the field after the soft keyboard closes (mirrors the profile PIN field pattern).
 */
@Composable
fun Modifier.tvTextFieldFocusEscape(): Modifier {
    val focusManager = LocalFocusManager.current
    return this.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) {
            when (event.key) {
                Key.DirectionDown -> {
                    if (!focusManager.moveFocus(FocusDirection.Down)) {
                        focusManager.moveFocus(FocusDirection.Next)
                    }
                    true
                }
                Key.DirectionUp -> {
                    focusManager.moveFocus(FocusDirection.Up)
                    true
                }
                else -> false
            }
        } else {
            false
        }
    }
}

/**
 * Multi-line scrollable [OutlinedTextField] that stays scrollable with TV D-pad UP / DOWN while
 * escaping focus downward when the cursor is on the last line and upward when on the first line.
 */
@Composable
fun TvMultilineOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors()
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val textMeasurer = rememberTextMeasurer()
    val textStyle = LocalTextStyle.current
    val density = LocalDensity.current
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(if (readOnly) 0 else value.length))) }
    LaunchedEffect(value) {
        if (tfv.text != value) {
            tfv = TextFieldValue(value, TextRange(if (readOnly) 0 else value.length))
        }
    }
    var fieldWidthPx by remember { mutableIntStateOf(0) }
    var stalledDownCursor by remember { mutableIntStateOf(-1) }
    var stalledUpCursor by remember { mutableIntStateOf(-1) }

    OutlinedTextField(
        value = tfv,
        onValueChange = { updated ->
            stalledDownCursor = -1
            stalledUpCursor = -1
            if (readOnly) {
                tfv = updated.copy(text = value)
            } else {
                tfv = updated
                onValueChange(updated.text)
            }
        },
        readOnly = readOnly,
        maxLines = maxLines,
        label = label,
        placeholder = placeholder,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            keyboard?.hide()
            if (!focusManager.moveFocus(FocusDirection.Down)) {
                focusManager.moveFocus(FocusDirection.Next)
            }
        }),
        colors = colors,
        modifier = modifier
            .onSizeChanged { fieldWidthPx = it.width }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionDown, Key.DirectionUp -> {
                        val text = tfv.text
                        val cursor = tfv.selection.end.coerceIn(0, text.length)
                        val innerWidthPx = (fieldWidthPx - with(density) { 32.dp.roundToPx() }).coerceAtLeast(1)
                        val layout = if (text.isEmpty() || fieldWidthPx <= 0) null else {
                            textMeasurer.measure(
                                text = text,
                                style = textStyle,
                                constraints = Constraints(maxWidth = innerWidthPx)
                            )
                        }
                        if (event.key == Key.DirectionDown) {
                            stalledUpCursor = -1
                            val onLastLine = layout == null || cursor >= text.length ||
                                layout.getLineForOffset(cursor) >= layout.lineCount - 1
                            if (onLastLine || stalledDownCursor == cursor) {
                                stalledDownCursor = -1
                                if (!focusManager.moveFocus(FocusDirection.Down)) {
                                    focusManager.moveFocus(FocusDirection.Next)
                                }
                                true
                            } else {
                                stalledDownCursor = cursor
                                false
                            }
                        } else {
                            stalledDownCursor = -1
                            val onFirstLine = layout == null || cursor == 0 ||
                                layout.getLineForOffset(cursor) == 0
                            if (onFirstLine || stalledUpCursor == cursor) {
                                stalledUpCursor = -1
                                focusManager.moveFocus(FocusDirection.Up)
                                true
                            } else {
                                stalledUpCursor = cursor
                                false
                            }
                        }
                    }
                    else -> {
                        stalledDownCursor = -1
                        stalledUpCursor = -1
                        false
                    }
                }
            }
    )
}

/**
 * Remembers the last focused tvClickable inside a content area via its real [FocusRequester]
 * so focus coming back from the navigation rail (DPAD_RIGHT / DPAD_LEFT in RTL) always lands on
 * that exact item instead of a stale node or the geometrically nearest card.
 * Provided only around screen content, never around the rail.
 */
class ContentFocusMemory {
    private var lastRequester: FocusRequester? = null
    internal var fallbackEntry: (() -> Boolean)? = null

    fun record(requester: FocusRequester) {
        lastRequester = requester
    }

    fun clear(requester: FocusRequester) {
        if (lastRequester === requester) lastRequester = null
    }

    /** Drops the remembered item so the next entry uses the screen's own [fallbackEntry]. */
    fun forgetRemembered() {
        lastRequester = null
    }

    /** Requests focus on the remembered item, or a screen-registered fallback entry (e.g. Hero CTA). */
    fun restore(): Boolean = restoreRemembered() || fallbackEntry?.invoke() == true

    fun restoreRemembered(): Boolean {
        val req = lastRequester
        if (req != null) {
            val ok = runCatching { req.requestFocus(); true }.getOrDefault(false)
            if (ok) return true
            lastRequester = null
        }
        return false
    }
}

val LocalShowRatingBadges = staticCompositionLocalOf { true }

val LocalContentFocusMemory = staticCompositionLocalOf<ContentFocusMemory?> { null }

/**
 * Horizontal inset reserved for the floating TV navigation rail so full-bleed backgrounds
 * (like the Home hero backdrop and blurred theme glows) extend edge-to-edge behind the rail
 * while text and rows align cleanly to its right with zero visual separation.
 */

/**
 * Shared Home layout spacing constants used by the hero, Continue Watching, and every catalog
 * row so horizontal card gaps, title-to-card gaps, inter-row vertical gaps, and left/right edges
 * stay uniform across all rows at both 100% and smaller Interface Size scales.
 */
object QuernHomeSpacing {
    fun posterWidth(
        size: CardSizePreset,
        layout: QuernLayoutClass,
        screenWidthDp: Int = 640
    ): Int = when (layout) {
        QuernLayoutClass.TV -> size.tvWidthDp
        QuernLayoutClass.WIDE -> if (screenWidthDp >= 800) {
            // 10-11" tablets (>= 800 dp) get fuller posters while unfolded foldables (600-799 dp) stay unchanged.
            size.phoneWidthDp + 34
        } else {
            size.phoneWidthDp
        }
        QuernLayoutClass.COMPACT -> (110 + size.phoneWidthDp - CardSizePreset.STANDARD.phoneWidthDp).coerceIn(94, 152)
    }

    fun contentStartPadding(isTv: Boolean): Dp =
        if (isTv) 18.dp else 14.dp

    fun contentEndPadding(isTv: Boolean): Dp =
        if (isTv) 24.dp else 14.dp

    /** Uniform horizontal gap between sibling cards in Continue Watching and poster rows. */
    fun cardHorizontalGap(layout: QuernLayoutClass): Dp = when (layout) {
        QuernLayoutClass.TV -> 15.dp
        QuernLayoutClass.WIDE -> 12.dp
        QuernLayoutClass.COMPACT -> 10.dp
    }

    /** Uniform vertical gap between a row header title and its cards (leaves room for 6% focus lift). */
    fun titleToCardsGap(isTv: Boolean): Dp =
        if (isTv) 10.dp else 8.dp

    /** Uniform bottom clearance inside each LazyRow so focus scale/border never clips vertically. */
    fun rowCardsBottomPadding(isTv: Boolean): Dp =
        if (isTv) 8.dp else 6.dp

    /** Space between rows, in addition to the LazyRow's focus clearance. */
    val rowVerticalGap = 1.dp
}

fun isTvHardware(
    context: Context,
    configuration: Configuration = context.resources.configuration
): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
}

enum class QuernLayoutClass { TV, WIDE, COMPACT }

val LocalQuernLayout = androidx.compose.runtime.staticCompositionLocalOf { QuernLayoutClass.WIDE }

@Composable
fun currentQuernLayout(override: UiModeOverride = UiModeOverride.AUTO): QuernLayoutClass {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    return remember(context, override, config.uiMode, config.screenWidthDp) {
        when (override) {
            UiModeOverride.TV -> QuernLayoutClass.TV
            UiModeOverride.PHONE -> if (config.screenWidthDp >= 600) QuernLayoutClass.WIDE else QuernLayoutClass.COMPACT
            UiModeOverride.AUTO -> when {
                isTvHardware(context, config) -> QuernLayoutClass.TV
                config.screenWidthDp >= 600 -> QuernLayoutClass.WIDE
                else -> QuernLayoutClass.COMPACT
            }
        }
    }
}

@Composable
internal fun compactTouchTarget(): Modifier =
    if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) {
        Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
    } else {
        Modifier
    }

@Composable
internal fun QuernFocusTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val isTv = LocalQuernLayout.current == QuernLayoutClass.TV
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.then(
            if (isTv) Modifier.onFocusChanged { focused = it.isFocused }.drawBehind {
                if (focused) {
                    drawRoundRect(
                        color = palette.focusRing,
                        cornerRadius = CornerRadius(size.height / 2f),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            } else Modifier
        ).then(compactTouchTarget()),
        content = content
    )
}

/**
 * Decides what a dialog does with OK/Enter events before the user has pressed OK inside it.
 * Repeats and the KeyUp of a press that began before the dialog opened are swallowed; the first
 * fresh KeyDown arms the dialog so every later key passes through untouched.
 */
object HeldConfirmKeyGate {
    enum class Decision { PASS, ARM, SWALLOW }

    fun decide(isConfirmKey: Boolean, isKeyDown: Boolean, repeatCount: Int): Decision = when {
        !isConfirmKey -> Decision.PASS
        isKeyDown && repeatCount == 0 -> Decision.ARM
        else -> Decision.SWALLOW
    }
}

@Composable
fun QuernAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = AlertDialogDefaults.containerColor,
    properties: DialogProperties = DialogProperties()
) {
    // Android's Dialog creates its own ComposeView that resets LocalDensity to the system default.
    // Re-apply the app's root scaled density (LocalQuernScaledDensity) so dialogs match Interface Size.
    val scaledDensity = LocalQuernScaledDensity.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = properties.dismissOnClickOutside,
            usePlatformDefaultWidth = false
        )
    ) {
        val effectiveDensity = scaledDensity ?: LocalDensity.current
        CompositionLocalProvider(LocalDensity provides effectiveDensity) {
            val isTv = LocalQuernLayout.current == QuernLayoutClass.TV
            val focusManager = LocalFocusManager.current
            val windowFocused = LocalWindowInfo.current.isWindowFocused
            var hasDialogFocus by remember { mutableStateOf(false) }
            // A long-pressed OK that opened this dialog keeps sending repeats and then a KeyUp;
            // without this gate they reach the first focused action and click it.
            var confirmKeyArmed by remember { mutableStateOf(false) }
            LaunchedEffect(isTv, windowFocused) {
                if (isTv && windowFocused) {
                    withFrameNanos { }
                    if (!hasDialogFocus) focusManager.moveFocus(FocusDirection.Next)
                }
            }
            val defaultWidthMod = if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) {
                Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            } else if (properties.usePlatformDefaultWidth) {
                Modifier.widthIn(min = 280.dp, max = 560.dp)
            } else {
                Modifier
            }
            Surface(
                color = containerColor,
                shape = AlertDialogDefaults.shape,
                tonalElevation = AlertDialogDefaults.TonalElevation,
                modifier = defaultWidthMod.then(modifier).onPreviewKeyEvent { event ->
                    if (confirmKeyArmed) return@onPreviewKeyEvent false
                    val decision = HeldConfirmKeyGate.decide(
                        isConfirmKey = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter,
                        isKeyDown = event.type == KeyEventType.KeyDown,
                        repeatCount = event.nativeKeyEvent.repeatCount
                    )
                    if (decision == HeldConfirmKeyGate.Decision.ARM) confirmKeyArmed = true
                    decision == HeldConfirmKeyGate.Decision.SWALLOW
                }.then(
                    if (isTv) Modifier.onFocusChanged { hasDialogFocus = it.hasFocus }.focusGroup()
                    else Modifier
                )
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    if (title != null) {
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall) {
                            Box(modifier = Modifier.padding(bottom = 16.dp)) {
                                title()
                            }
                        }
                    }
                    if (text != null) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                            Box(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .padding(bottom = 20.dp)
                            ) {
                                text()
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

internal val LocalAppIconOption = staticCompositionLocalOf { AppIconOption.AMOLED }

private val xxxhdpiBrandMarkCache = ConcurrentHashMap<Int, ImageBitmap>()

private fun loadXxxhdpiBrandMark(context: Context, resId: Int): ImageBitmap? {
    xxxhdpiBrandMarkCache[resId]?.let { return it }
    val xxxConfig = Configuration(context.resources.configuration).apply {
        densityDpi = DisplayMetrics.DENSITY_XXXHIGH
    }
    val xxxRes = context.createConfigurationContext(xxxConfig).resources
    val opts = BitmapFactory.Options().apply { inScaled = false }
    val decoded = runCatching {
        BitmapFactory.decodeResource(xxxRes, resId, opts)?.asImageBitmap()
    }.getOrNull()
    if (decoded != null) {
        xxxhdpiBrandMarkCache[resId] = decoded
    }
    return decoded
}

@Composable
fun QuernBrandMark(
    size: Dp = 28.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val resId = themeBrandMarkRes(LocalQuernPalette.current.themePreset)
    val bitmap = remember(context, resId) { loadXxxhdpiBrandMark(context, resId) }
    val painter = remember(bitmap) {
        bitmap?.let { BitmapPainter(it, filterQuality = FilterQuality.High) }
    }
    // Lay out at the real final size (no graphicsLayer upscale) so the 432x432 xxxhdpi asset is
    // sampled once with FilterQuality.High while adaptive-icon padding falls cleanly outside `size`.
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painter ?: painterResource(resId),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.requiredSize(size * 2.4f)
        )
    }
}

@Composable
fun LumaBadgeChip(
    text: String,
    accentColor: Color = LocalQuernPalette.current.accent,
    modifier: Modifier = Modifier
) {
    Surface(
        color = accentColor.copy(alpha = 0.22f),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.3.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LumaHeroBanner(
    item: MediaItem,
    isTv: Boolean,
    onSelect: (MediaItem) -> Unit,
    onRefresh: (() -> Unit)? = null,
    selectedCategory: String = "All",
    onCategorySelected: ((String) -> Unit)? = null,
    activeServiceBadge: String? = null,
    firstRowFocusRequester: FocusRequester? = null,
    isFirstRowAttached: () -> Boolean = { false },
    totalSlides: Int = 1,
    activeSlideIndex: Int = 0,
    heroHeight: Dp = if (isTv) 405.dp else 280.dp,
    heroAspectRatio: Float = if (isTv) 2.37f else 1.45f,
    activeProgress: WatchProgress? = null,
    activeResume: com.quern.app.player.SeriesPlaybackPolicy.HeroResumeState? = null,
    onResumeDirect: ((WatchProgress) -> Unit)? = null,
    onHeroFocused: (() -> Unit)? = null,
    onHeroDetailsFocused: (() -> Unit)? = null,
    primaryCtaFocus: FocusRequester = remember { FocusRequester() },
    detailsCtaFocus: FocusRequester = remember { FocusRequester() },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalQuernPalette.current
    val strings = LocalQuernStrings.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val startPad = QuernHomeSpacing.contentStartPadding(isTv)
    val endPad = QuernHomeSpacing.contentEndPadding(isTv)
    val contentFocusMemory = LocalContentFocusMemory.current
    var primaryCtaAttached by remember { mutableStateOf(false) }
    val resumeCtaSafeFocus = rememberSafeFocusRequester()
    val viewDetailsCtaSafeFocus = rememberSafeFocusRequester()
    val activePrimaryCtaDestination: () -> FocusRequester = {
        when {
            resumeCtaSafeFocus.isAttached -> resumeCtaSafeFocus.destination()
            viewDetailsCtaSafeFocus.isAttached -> viewDetailsCtaSafeFocus.destination()
            else -> FocusRequester.Default
        }
    }
    if (isTv && contentFocusMemory != null) {
        DisposableEffect(contentFocusMemory, primaryCtaFocus) {
            val entry: () -> Boolean = {
                if (primaryCtaAttached) {
                    runCatching { primaryCtaFocus.requestFocus(); true }.getOrDefault(false)
                } else {
                    false
                }
            }
            contentFocusMemory.fallbackEntry = entry
            onDispose {
                if (contentFocusMemory.fallbackEntry === entry) {
                    contentFocusMemory.fallbackEntry = null
                }
            }
        }
    }
    val viewDetailsLabel = qString(R.string.hero_view_details)
    val heroTextShadow = remember {
        Shadow(color = Color.Black.copy(alpha = 0.68f), offset = Offset(0f, 1.5f), blurRadius = 5f)
    }
    val categories = remember(strings) {
        listOf(
            "All" to strings.all,
            "Movies" to strings.movies,
            "Series" to strings.series,
            "Servers" to strings.servers
        )
    }

    val shownBackdropKey = remember { arrayOfNulls<MemoryCache.Key>(1) }
    val imageModel = remember(item.backdropUrl, item.posterUrl, heroAspectRatio, isTv, isRtl) {
        val url = item.backdropUrl ?: item.posterUrl
        if (url.isNullOrBlank()) null else {
            buildHeroBackdropRequest(
                context = context,
                imageUrl = url,
                heroAspectRatio = heroAspectRatio,
                isTv = isTv,
                isRtl = isRtl,
                placeholderKey = shownBackdropKey[0],
                crossfadeMs = 240
            )
        }
    }

    // Seamless edge-to-edge hero: buildHeroBackdropRequest bakes both the localized readability
    // shadow and the bottom/rail alpha melt into one cached 800x450 bitmap off the UI thread
    // (ZERO duplicate original+transformed bitmaps, ZERO Offscreen FBO, ZERO per-frame radial gradients).
    val isCompactLayout = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val heroShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startPad, end = endPad, top = 8.dp)
            .height(heroHeight)
            .clip(heroShape)
            .background(Color.White.copy(alpha = 0.035f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), heroShape)
    ) {
        if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                onSuccess = { shownBackdropKey[0] = it.result.memoryCacheKey },
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(Modifier.fillMaxSize()) {
            // Top Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = startPad,
                        end = endPad,
                        top = if (isTv) 14.dp else 8.dp,
                        bottom = 6.dp
                    )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (!isTv) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            QuernBrandMark(size = 16.dp)
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "QUERN",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 2.sp
                            )
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            categories.forEach { (key, label) ->
                                GlassCategoryPill(
                                    label = label,
                                    selected = key == selectedCategory,
                                    modifier = Modifier.focusProperties { down = activePrimaryCtaDestination() },
                                    onClick = { onCategorySelected?.invoke(key) }
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!activeServiceBadge.isNullOrBlank()) {
                            Surface(
                                color = LumaGreen.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, LumaGreen.copy(alpha = 0.5f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Bolt, null, tint = LumaGreen, modifier = Modifier.size(10.dp))
                                    Spacer(Modifier.width(2.dp))
                                    Text(activeServiceBadge, color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        if (onRefresh != null) {
                            var refFocused by remember { mutableStateOf(false) }
                            Surface(
                                color = if (refFocused) palette.accent else LumaGlassFillStrong,
                                shape = CircleShape,
                                border = BorderStroke(
                                    width = if (refFocused) 2.dp else 1.dp,
                                    color = if (refFocused) palette.focusRing else LumaGlassBorder
                                ),
                                modifier = Modifier
                                    .then(compactTouchTarget()).size(30.dp)
                                    .focusProperties { down = activePrimaryCtaDestination() }
                                    .clip(CircleShape)
                                    .tvClickable(
                                        onFocusChangedState = { refFocused = it },
                                        onClick = onRefresh
                                    )
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = qString(R.string.a11y_refresh),
                                        tint = if (refFocused) palette.onAccent else Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                        if (isTv) {
                            TvTopRightClock()
                        }
                    }
                }

                if (!isTv && onCategorySelected != null) {
                    Spacer(Modifier.height(5.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        categories.forEach { (key, label) ->
                            GlassCategoryPill(
                                label = label,
                                selected = key == selectedCategory,
                                onClick = { onCategorySelected(key) }
                            )
                        }
                    }
                }
            }

            // Bottom Spotlight Info: Meta Logo (fallback large text), single metadata line, 2-line synopsis, smart CTA
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = startPad,
                        end = endPad,
                        bottom = when {
                            isTv -> 16.dp
                            isCompactLayout -> 34.dp
                            else -> 16.dp
                        }
                    )
                    .fillMaxWidth(if (isTv) 0.72f else 1f),
                verticalArrangement = Arrangement.Bottom
            ) {
                Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.BottomStart) {
                    val logoUrl = item.logoUrl?.takeIf { it.isNotBlank() }
                    var logoFailed by remember(logoUrl) { mutableStateOf(false) }
                    if (logoUrl != null && !logoFailed) {
                        val logoReq = remember(logoUrl) {
                            ImageRequest.Builder(context)
                                .data(logoUrl)
                                .size(560, 180)
                                .crossfade(180)
                                .build()
                        }
                        AsyncImage(
                            model = logoReq,
                            contentDescription = item.title,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.BottomStart,
                            onError = { logoFailed = true },
                            modifier = Modifier
                                .heightIn(max = if (isTv) 72.dp else 50.dp)
                                .widthIn(max = if (isTv) 300.dp else 210.dp)
                        )
                    } else {
                        Text(
                            text = item.title,
                            color = LumaTextPrimary,
                            fontSize = if (isTv) 30.sp else 22.sp,
                            lineHeight = if (isTv) 34.sp else 26.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            style = TextStyle(shadow = heroTextShadow),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item.year?.takeIf { it.isNotBlank() }?.let { year ->
                        Text(year, color = Color.White, fontSize = 12.sp, maxLines = 1)
                    }
                    item.rating?.takeIf { it.isNotBlank() }?.let { rating ->
                        if (!item.year.isNullOrBlank()) {
                            Text("·", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                        }
                        Icon(Icons.Default.Star, null, tint = LumaAmber, modifier = Modifier.size(13.dp))
                        Text(rating, color = Color.White, fontSize = 12.sp, maxLines = 1)
                    }
                    item.genres.firstOrNull()?.takeIf { it.isNotBlank() }?.let { genre ->
                        Surface(color = Color.White.copy(alpha = 0.13f), shape = RoundedCornerShape(999.dp)) {
                            Text(
                                genre,
                                color = Color.White,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (!item.overview.isNullOrBlank()) {
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = item.overview,
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        style = TextStyle(shadow = heroTextShadow),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Smart Hero CTA: "Resume S1 E15 · 34 min left" + smaller "View Details" when in Continue Watching;
                // otherwise a single primary "View Details" pill.
                val downTargetMod = Modifier.focusProperties {
                    down = if (firstRowFocusRequester != null && isFirstRowAttached()) {
                        firstRowFocusRequester
                    } else {
                        FocusRequester.Default
                    }
                }
                val ctaMinHeightMod = if (isCompactLayout) Modifier.heightIn(min = 48.dp) else Modifier
                val resolvedResume = activeResume ?: activeProgress?.let { prog ->
                    com.quern.app.player.SeriesPlaybackPolicy.resolveHeroResumeState(
                        item = item,
                        progressByTitleKey = mapOf(
                            com.quern.app.player.SeriesPlaybackPolicy.titleProgressKey(prog.contentId) to prog
                        )
                    )
                }
                if (resolvedResume != null && onResumeDirect != null) {
                    val minsLeft = resolvedResume.minutesLeft
                    val episodeTag = resolvedResume.episodeTag
                    val resumeAction = if (episodeTag == null) {
                        qString(R.string.home_resume)
                    } else {
                        qString(R.string.home_resume_episode, episodeTag)
                    }
                    val resumeLabel = if (minsLeft > 0) {
                        qString(R.string.home_resume_minutes_left, resumeAction, minsLeft)
                    } else resumeAction
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        var resumeFocused by remember { mutableStateOf(false) }
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .then(ctaMinHeightMod)
                                .heroPrimaryFocus { resumeFocused }
                                .focusRequester(primaryCtaFocus)
                                .safeFocusRequester(resumeCtaSafeFocus)
                                .onGloballyPositioned { coords -> primaryCtaAttached = coords.isAttached }
                                .then(downTargetMod)
                                .clip(RoundedCornerShape(999.dp))
                                .tvClickable(
                                    onFocusChangedState = { resumeFocused = it },
                                    onFocused = { onHeroFocused?.invoke() },
                                    onClick = {
                                        onHeroFocused?.invoke()
                                        onResumeDirect(resolvedResume.progress)
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = if (isCompactLayout) 18.dp else 16.dp,
                                    vertical = if (isCompactLayout) 12.dp else 8.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.Black,
                                    modifier = Modifier.size(if (isCompactLayout) 18.dp else 16.dp)
                                )
                                Text(
                                    text = resumeLabel,
                                    color = Color.Black,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = if (isCompactLayout) 13.sp else 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        var detailsFocused by remember { mutableStateOf(false) }
                        Surface(
                            color = if (detailsFocused) palette.accent else Color.Black.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(
                                width = if (detailsFocused) 2.dp else 1.dp,
                                color = if (detailsFocused) palette.focusRing else Color.White.copy(alpha = 0.28f)
                            ),
                            modifier = Modifier
                                .then(ctaMinHeightMod)
                                .focusRequester(detailsCtaFocus)
                                .then(downTargetMod)
                                .clip(RoundedCornerShape(999.dp))
                                .tvClickable(
                                    onFocusChangedState = { detailsFocused = it },
                                    onFocused = { onHeroDetailsFocused?.invoke() },
                                    onClick = {
                                        onHeroDetailsFocused?.invoke()
                                        onSelect(item)
                                    }
                                )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    Icons.Default.Info, null,
                                    tint = if (detailsFocused) palette.onAccent else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = qString(R.string.home_hero_details),
                                    color = if (detailsFocused) palette.onAccent else Color.White.copy(alpha = 0.92f),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = if (isCompactLayout) 13.sp else 11.sp
                                )
                            }
                        }
                    }
                } else {
                    var detailsFocused by remember { mutableStateOf(false) }
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .then(ctaMinHeightMod)
                            .heroPrimaryFocus { detailsFocused }
                            .focusRequester(primaryCtaFocus)
                            .safeFocusRequester(viewDetailsCtaSafeFocus)
                            .onGloballyPositioned { coords -> primaryCtaAttached = coords.isAttached }
                            .then(downTargetMod)
                            .clip(RoundedCornerShape(999.dp))
                            .tvClickable(
                                onFocusChangedState = { detailsFocused = it },
                                onFocused = { onHeroFocused?.invoke() },
                                onClick = {
                                    onHeroFocused?.invoke()
                                    onSelect(item)
                                }
                            )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                Icons.Default.Info, null,
                                tint = Color.Black,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = viewDetailsLabel,
                                color = Color.Black,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = if (isCompactLayout) 13.sp else 11.5.sp
                            )
                        }
                    }
                }
            }
        }

        // Bottom-Right Carousel Indicator Dots (━━ • • • • • • •)
        if (totalSlides > 1) {
            val dotCount = totalSlides.coerceAtMost(8)
            val currentDot = activeSlideIndex.coerceIn(0, dotCount - 1)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = endPad, vertical = if (isTv) 26.dp else if (isCompactLayout) 12.dp else 18.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(dotCount) { idx ->
                    val active = idx == currentDot
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 20.dp else 5.dp,
                        animationSpec = tween(180),
                        label = "heroDotWidth"
                    )
                    Box(
                        modifier = Modifier
                            .height(5.dp)
                            .width(dotWidth)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (active) Color.White else Color.White.copy(alpha = 0.42f)
                            )
                    )
                }
            }
        }
    }
}

private fun Modifier.heroPrimaryFocus(isFocused: () -> Boolean): Modifier =
    graphicsLayer {
        val scale = if (isFocused()) 1.04f else 1f
        scaleX = scale
        scaleY = scale
    }.drawWithCache {
        val gap = 3.dp.toPx()
        val stroke = 2.dp.toPx()
        onDrawWithContent {
            drawContent()
            if (isFocused()) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.94f),
                    topLeft = Offset(-gap, -gap),
                    size = androidx.compose.ui.geometry.Size(size.width + gap * 2, size.height + gap * 2),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2 + gap),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke)
                )
            }
        }
    }

/**
 * Isolated low-contrast HH:mm clock for top-right of TV Home; updates only at minute boundaries so
 * neither HomeScreen nor LumaHeroBanner recomposes.
 */
@Composable
private fun TvTopRightClock() {
    val formatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var timeText by remember { mutableStateOf(formatter.format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            timeText = formatter.format(Date(now))
            val msToNextMinute = 60_000L - (now % 60_000L) + 150L
            delay(msToNextMinute)
        }
    }
    Text(
        text = timeText,
        color = Color.White.copy(alpha = 0.52f),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.8.sp,
        style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 1f), 3f))
    )
}

@Composable
private fun GlassCategoryPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    var focused by remember { mutableStateOf(false) }

    val bg = when {
        focused -> palette.accent
        selected -> Color.White
        else -> LumaGlassFill
    }
    val textColor = when {
        focused -> palette.onAccent
        selected -> Color.Black
        else -> Color.White
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = if (focused) BorderStroke(2.dp, palette.focusRing) else null,
        modifier = modifier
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
                horizontal = if (isCompact) 14.dp else 9.dp,
                vertical = if (isCompact) 10.dp else 3.dp
            )
        ) {
            Text(
                text = label,
                color = textColor,
                fontSize = if (isCompact) 11.5.sp else 9.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeEdgeScrolling(
    enabled: Boolean,
    leadingInset: Dp,
    trailingInset: Dp,
    horizontal: Boolean = false,
    content: @Composable () -> Unit
) {
    if (!enabled) {
        content()
        return
    }

    val density = LocalDensity.current
    val isRtl = horizontal && LocalLayoutDirection.current == LayoutDirection.Rtl
    val leadingPx = with(density) { leadingInset.toPx() }
    val trailingPx = with(density) { trailingInset.toPx() }
    val stiffness = if (horizontal) Spring.StiffnessMedium else Spring.StiffnessMediumLow
    val spec = remember(leadingPx, trailingPx, stiffness, isRtl) {
        val startInset = if (isRtl) trailingPx else leadingPx
        val endInset = if (isRtl) leadingPx else trailingPx
        object : BringIntoViewSpec {
            override val scrollAnimationSpec = spring<Float>(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = stiffness
            )

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val start = startInset
                val end = containerSize - endInset
                val itemEnd = offset + size

                if (end <= start) return 0f
                // An oversized item can cover the entire usable viewport without needing to move.
                if (offset <= start && itemEnd >= end) return 0f

                val toStart = offset - start
                val toEnd = itemEnd - end
                return if (size > end - start) {
                    if (kotlin.math.abs(toStart) <= kotlin.math.abs(toEnd)) toStart else toEnd
                } else when {
                    offset < start -> toStart
                    itemEnd > end -> toEnd
                    else -> 0f
                }
            }
        }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

@Composable
fun LumaMediaCarouselRow(
    row: CatalogRow,
    isTv: Boolean,
    cardSize: CardSizePreset = CardSizePreset.STANDARD,
    cardShape: CardShapePreset = CardShapePreset.PORTRAIT,
    cardCorner: CardCornerPreset = CardCornerPreset.ROUNDED,
    showPosterLabels: Boolean = true,
    readyTitleKeys: Set<String> = emptySet(),
    watchedMovieIds: Set<String> = emptySet(),
    fallbackPosterLookup: ((MediaItem) -> String?)? = null,
    onItemClick: (MediaItem) -> Unit,
    onItemLongClick: ((MediaItem) -> Unit)? = null,
    onItemFocused: ((MediaItem, Int) -> Unit)? = null,
    onPreloadNextItems: ((List<MediaItem>) -> Unit)? = null,
    firstItemFocusRequester: FocusRequester? = null,
    onFirstItemAttachedChanged: ((Boolean) -> Unit)? = null,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onSaveScroll: ((Int, Int) -> Unit)? = null,
    onItemSelectedKey: ((String, Int) -> Unit)? = null,
    restoreItemKey: String? = null,
    restoreItemIndex: Int = 0,
    restoreNonce: Int = 0,
    isVisible: Boolean = true,
    onRestoreConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalQuernPalette.current
    val startPad = QuernHomeSpacing.contentStartPadding(isTv)
    val endPad = QuernHomeSpacing.contentEndPadding(isTv)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = row.sourceName?.let { row.title.removeSuffix(" • $it") } ?: row.title,
                color = LumaTextPrimary,
                fontSize = if (isTv) 18.sp else 16.sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            row.sourceName?.takeIf { it.isNotBlank() }?.let { sourceName ->
                Text(
                    text = sourceName,
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 120.dp)
                )
            }
        }

        val uniqueItems = remember(row.items) { row.items.distinctBy { "${it.type}_${it.id}" } }
        val cardGap = QuernHomeSpacing.cardHorizontalGap(LocalQuernLayout.current)
        val rowListState = remember(row.id) {
            LazyListState(
                firstVisibleItemIndex = initialScrollIndex.coerceAtLeast(0),
                firstVisibleItemScrollOffset = initialScrollOffset.coerceAtLeast(0)
            )
        }
        DisposableEffect(row.id, rowListState) {
            onDispose {
                onSaveScroll?.invoke(rowListState.firstVisibleItemIndex, rowListState.firstVisibleItemScrollOffset)
            }
        }
        val resolvedRestoreIndex = if (restoreItemKey != null && uniqueItems.isNotEmpty()) {
            val exact = uniqueItems.indexOfFirst { "${row.id}_${it.type}_${it.id}" == restoreItemKey }
            if (exact >= 0) exact else restoreItemIndex.coerceIn(0, uniqueItems.lastIndex)
        } else -1
        val hostView = LocalView.current
        val restoreRequester = rememberSafeFocusRequester(row.id)
        LaunchedEffect(isVisible, restoreNonce, resolvedRestoreIndex, restoreItemKey) {
            if (DetailPlayerReturnPolicy.shouldRunHomeRestore(
                    isTv = isTv,
                    tabFocusable = isVisible,
                    hasPendingRestore = restoreItemKey != null
                ) && resolvedRestoreIndex >= 0
            ) {
                withFrameNanos { }
                val alreadyVisible = rowListState.layoutInfo.visibleItemsInfo.any { it.index == resolvedRestoreIndex }
                if (!alreadyVisible) {
                    rowListState.scrollToItem(resolvedRestoreIndex)
                    withFrameNanos { }
                }
                val ok = restoreRequester.requestFocusWhenAttached(
                    hostView = hostView,
                    timeoutMs = 1_000L
                )
                if (BuildConfig.DEBUG) {
                    Log.d(
                        "QuernFocus",
                        "Home restore target=ROW idx=$resolvedRestoreIndex ok=$ok viewHasFocus=${hostView.hasFocus()} attached=${restoreRequester.isAttached}"
                    )
                }
                onRestoreConsumed?.invoke()
            }
        }
        HomeEdgeScrolling(isTv, startPad + cardGap, endPad + cardGap, horizontal = true) {
            LazyRow(
                state = rowListState,
                contentPadding = PaddingValues(
                    start = startPad,
                    end = endPad,
                    top = QuernHomeSpacing.titleToCardsGap(isTv),
                    bottom = QuernHomeSpacing.rowCardsBottomPadding(isTv)
                ),
                horizontalArrangement = Arrangement.spacedBy(cardGap)
            ) {
                itemsIndexed(
                    items = uniqueItems,
                    key = { _, item -> "${row.id}_${item.type}_${item.id}" },
                    contentType = { _, _ -> "poster" }
                ) { index, item ->
                    val itemKey = "${row.id}_${item.type}_${item.id}"
                    val isFirst = index == 0
                    val isRestoreTarget = index == resolvedRestoreIndex
                    if (isFirst && firstItemFocusRequester != null && onFirstItemAttachedChanged != null) {
                        DisposableEffect(row.id, item.id) {
                            onDispose { onFirstItemAttachedChanged(false) }
                        }
                    }
                    val isReady = remember(item.id, item.imdbId, item.title, readyTitleKeys) {
                        readyTitleKeys.isNotEmpty() && ReleaseAlertHelper.isItemReady(item, readyTitleKeys)
                    }
                    val readyBadgeLabel = if (isReady) qString(R.string.badge_ready) else null
                    val isWatched = remember(item.id, item.imdbId, item.type, watchedMovieIds) {
                        WatchedPolicy.isMovieWatched(item, watchedMovieIds)
                    }
                    val fallbackPosterUrl = remember(item.id, item.posterUrl, fallbackPosterLookup) {
                        fallbackPosterLookup?.invoke(item)
                    }
                    LumaPosterCard(
                        item = item,
                        cardSize = cardSize,
                        cardShape = if (row.id.startsWith("collection_")) CardShapePreset.LANDSCAPE else cardShape,
                        cardCorner = cardCorner,
                        showPosterLabels = showPosterLabels || row.id.startsWith("collection_"),
                        readyBadgeLabel = readyBadgeLabel,
                        isWatched = isWatched,
                        fallbackPosterUrl = fallbackPosterUrl,
                        onLongClick = if (onItemLongClick != null && !row.id.startsWith("collection_") && !item.id.startsWith("folder_")) {
                            { onItemLongClick(item) }
                        } else null,
                        onClick = {
                            onSaveScroll?.invoke(rowListState.firstVisibleItemIndex, rowListState.firstVisibleItemScrollOffset)
                            onItemSelectedKey?.invoke(itemKey, index)
                            onItemClick(item)
                        },
                        onFocused = if (onItemFocused != null || onPreloadNextItems != null || onItemSelectedKey != null || onSaveScroll != null) {
                            {
                                onSaveScroll?.invoke(rowListState.firstVisibleItemIndex, rowListState.firstVisibleItemScrollOffset)
                                onItemSelectedKey?.invoke(itemKey, index)
                                onItemFocused?.invoke(item, index)
                                if (onPreloadNextItems != null) {
                                    val nextTwo = buildList(2) {
                                        uniqueItems.getOrNull(index + 1)?.let(::add)
                                        uniqueItems.getOrNull(index + 2)?.let(::add)
                                    }
                                    if (nextTwo.isNotEmpty()) onPreloadNextItems(nextTwo)
                                }
                            }
                        } else null,
                        modifier = Modifier
                            .then(
                                if (isFirst && firstItemFocusRequester != null) {
                                    Modifier
                                        .focusRequester(firstItemFocusRequester)
                                        .onGloballyPositioned { coords ->
                                            onFirstItemAttachedChanged?.invoke(coords.isAttached)
                                        }
                                } else Modifier
                            )
                            .then(if (isRestoreTarget) Modifier.safeFocusRequester(restoreRequester) else Modifier)
                    )
                }
            }
        }
    }
}

@Composable
fun LumaPosterCard(
    item: MediaItem,
    cardSize: CardSizePreset = CardSizePreset.STANDARD,
    cardShape: CardShapePreset = CardShapePreset.PORTRAIT,
    cardCorner: CardCornerPreset = CardCornerPreset.ROUNDED,
    showPosterLabels: Boolean = true,
    fillGridWidth: Boolean = false,
    readyBadgeLabel: String? = null,
    isWatched: Boolean = false,
    fallbackPosterUrl: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalQuernPalette.current
    var isFocused by remember { mutableStateOf(false) }

    // One smooth critically-eased tween drives scale, sheen, and border inside graphicsLayer/draw only
    // (no recomposition on animation frames, and a calm 6% lift avoids row wobble/jitter).
    val focusProgress = animateFloatAsState(
        targetValue = if (isFocused) 1f else 0f,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "posterFocus"
    )
    val focusBorderColor = if (palette.isGlossy) palette.focusRing else Color.White
    val focusGlowColor = palette.focusRing
    val isGlossy = palette.isGlossy
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val baseWidth = QuernHomeSpacing.posterWidth(cardSize, LocalQuernLayout.current, screenWidthDp)
    val cardWidth = if (cardShape == CardShapePreset.LANDSCAPE) (baseWidth * 1.45f).toInt().dp else baseWidth.dp
    val cornerShape = remember(cardCorner) { RoundedCornerShape(cardCorner.radiusDp.dp) }
    val decodeWidthPx = remember(cardWidth, density.density) {
        with(density) { (cardWidth.toPx() * 1.15f).toInt().coerceIn(140, 480) }
    }
    val decodeHeightPx = remember(decodeWidthPx, cardShape) {
        (decodeWidthPx / cardShape.aspectRatio).toInt().coerceIn(140, 640)
    }

    val imageCandidates = remember(item.posterUrl, item.backdropUrl, item.sourceId, cardShape, fallbackPosterUrl) {
        PosterArtworkResolver.resolveCardImageCandidates(
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            cardShape = cardShape,
            fallbackPosterUrl = fallbackPosterUrl,
            baseUrl = item.sourceId
        )
    }
    var candidateIndex by remember(item.id, imageCandidates) { mutableIntStateOf(0) }
    val activeImageUrl = imageCandidates.getOrNull(candidateIndex)
    val imageModel = remember(activeImageUrl, decodeWidthPx, decodeHeightPx) {
        if (activeImageUrl == null) null else {
            ImageRequest.Builder(context)
                .data(activeImageUrl)
                .size(decodeWidthPx, decodeHeightPx)
                .crossfade(false)
                // No allowRgb565 here: Coil only applies it to ARGB_8888 decodes, which means turning off
                // hardware bitmaps. Measured on the TV, that cost +24 MB PSS and more jank (STEP 5).
                .build()
        }
    }

    val fallbackBg = remember(item.id) {
        val colors = listOf(Color(0xFF151C28), Color(0xFF1A222E), Color(0xFF171922), Color(0xFF121821))
        colors[abs(item.title.hashCode()) % colors.size]
    }

    Column(
        modifier = modifier
            .then(if (fillGridWidth) Modifier.fillMaxWidth() else Modifier.width(cardWidth))
            .zIndex(if (isFocused) 10f else 0f)
            .graphicsLayer {
                val s = 1f + 0.06f * focusProgress.value
                scaleX = s
                scaleY = s
            }
            .tvClickable(
                onFocusChangedState = { isFocused = it },
                onFocused = { onFocused?.invoke() },
                onLongClick = onLongClick,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(cardShape.aspectRatio)
                .clip(cornerShape)
                .background(fallbackBg)
                .drawWithCache {
                    val outline = cornerShape.createOutline(size, layoutDirection, this)
                    val thick = 2.dp.toPx()
                    val glowWidth = 7.dp.toPx()
                    val glossBrush = if (isGlossy) {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.White.copy(alpha = 0.11f),
                                0.30f to Color.White.copy(alpha = 0.04f),
                                0.70f to Color.White.copy(alpha = 0.01f),
                                1.0f to Color.Transparent
                            )
                        )
                    } else null
                    val watchedCircleRadius = 9.5.dp.toPx()
                    val watchedMargin = 6.dp.toPx()
                    val watchedStroke = 2.dp.toPx()
                    val watchedCenter = Offset(
                        x = if (layoutDirection == LayoutDirection.Rtl) watchedMargin + watchedCircleRadius else size.width - watchedMargin - watchedCircleRadius,
                        y = size.height - watchedMargin - watchedCircleRadius
                    )
                    val watchedCheckPath = if (isWatched) {
                        Path().apply {
                            moveTo(watchedCenter.x - watchedCircleRadius * 0.42f, watchedCenter.y + watchedCircleRadius * 0.04f)
                            lineTo(watchedCenter.x - watchedCircleRadius * 0.10f, watchedCenter.y + watchedCircleRadius * 0.34f)
                            lineTo(watchedCenter.x + watchedCircleRadius * 0.44f, watchedCenter.y - watchedCircleRadius * 0.28f)
                        }
                    } else null
                    onDrawWithContent {
                        drawContent()
                        if (watchedCheckPath != null) {
                            drawCircle(
                                color = Color(0xE622C55E),
                                radius = watchedCircleRadius,
                                center = watchedCenter
                            )
                            drawPath(
                                path = watchedCheckPath,
                                color = Color(0xFF04140B),
                                style = Stroke(
                                    width = watchedStroke,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                        val p = focusProgress.value
                        // Draw soft accent glow + crisp focus ring only while focused (zero GPU work on idle cards)
                        if (p > 0.01f) {
                            if (glossBrush != null) {
                                drawRect(brush = glossBrush, alpha = 0.85f * p)
                            }
                            drawOutline(
                                outline = outline,
                                color = focusGlowColor.copy(alpha = 0.28f * p),
                                style = Stroke(width = glowWidth * p)
                            )
                            drawOutline(
                                outline = outline,
                                color = focusBorderColor.copy(alpha = p),
                                style = Stroke(width = 2f * thick * p)
                            )
                        }
                    }
                }
        ) {
            if (imageModel != null) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = item.title,
                    contentScale = if (item.id.startsWith("folder_")) ContentScale.Fit else ContentScale.Crop,
                    onError = { candidateIndex++ },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                    if (!item.id.startsWith("folder_")) Text(
                        text = item.origin.displayName.uppercase(),
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopStart)
                    )
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart)
                    )
                }
            }

            // "Ready" badge when title is cached in Debrid cloud or has a known working source
            if (!readyBadgeLabel.isNullOrBlank()) {
                Text(
                    text = readyBadgeLabel,
                    color = Color(0xFF04140B),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .background(Color(0xFF22C55E).copy(alpha = 0.92f), PillShape)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                )
            }

            // Show rating and primary genre on focused cards ONLY (zero extra nodes on idle cards)
            if (isFocused) {
                if (LocalShowRatingBadges.current && !item.rating.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .background(Color.Black.copy(alpha = 0.80f), PillShape)
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Star, null, tint = LumaAmber, modifier = Modifier.size(8.5.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(item.rating, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    }
                }
                item.genres.firstOrNull()?.takeIf { it.isNotBlank() }?.let { genre ->
                    Text(
                        text = genre,
                        color = Color.White,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 5.dp, end = if (isWatched) 28.dp else 5.dp, bottom = 5.dp, top = 5.dp)
                            .background(Color.Black.copy(alpha = 0.78f), PillShape)
                            .padding(horizontal = 6.dp, vertical = 1.5.dp)
                    )
                }
            }
        }

        if (showPosterLabels) {
            // Fixed height so focused/unfocused cards always have identical layout bounds.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(33.dp)
                    .padding(horizontal = 2.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = item.title.trim(),
                    color = if (isFocused) palette.focusRing else LumaTextPrimary,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                item.year?.takeIf { it.isNotBlank() }?.let { yr ->
                    Text(
                        text = yr.trim(),
                        color = LumaTextSecondary,
                        fontSize = 8.5.sp,
                        lineHeight = 11.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
