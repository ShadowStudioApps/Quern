package com.quern.app.ui.screens

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import com.quern.app.ui.components.QuernFocusTextButton
import com.quern.app.ui.components.QuernAlertDialog
import com.quern.app.data.local.PinHasher
import com.quern.app.data.local.PinMigrationState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import com.quern.app.ui.IntroBrandMark
import com.quern.app.ui.IntroPlate
import com.quern.app.ui.LocalIntroHandoff
import com.quern.app.ui.introFade
import com.quern.app.ui.introRise
import com.quern.app.ui.rememberStill
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.runtime.rememberCoroutineScope
import com.quern.app.ui.theme.LocalQuernStrings
import kotlinx.coroutines.launch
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.R
import com.quern.app.domain.model.UserProfile
import com.quern.app.player.findActivity
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.ProfileAvatarWithBadges
import com.quern.app.ui.components.ProfileBackgroundLayer
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString

/** "+" tile after the profiles: opens the create-profile dialog. Same size and focus style as a profile. */
@Composable
private fun AddProfileTile(avatarSize: Dp = 132.dp, focusRequester: FocusRequester, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale = animateFloatAsState(
        targetValue = if (focused) 1.1f else 1f,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "addProfileScale"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = if (focused) 1f else 0.7f
            }
            .focusRequester(focusRequester)
            .tvClickable(onFocusChangedState = { focused = it }, onClick = onClick)
            .padding(top = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .border(
                    width = if (focused) 2.dp else 0.dp,
                    color = if (focused) Color.White else Color.Transparent,
                    shape = CircleShape
                )
                .padding(2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (focused) 0.22f else 0.10f))
                    .border(2.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(avatarSize * 0.42f)
                )
            }
        }
        Spacer(Modifier.height(21.dp))
        Text(
            text = LocalQuernStrings.current.addProfileLabel,
            color = if (focused) Color.White else LumaTextSecondary,
            fontSize = 17.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            // Two lines: a wider font or language must not drop the last word.
            maxLines = 2,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Pure launch/rail PIN gate policy for profile selection and single-profile cold starts.
 */
object ProfileLaunchGatePolicy {
    /**
     * Returns true when selecting [profile] in the picker must prompt for its PIN.
     * - Launch gate ([isLaunchGate] == true): EVERY locked profile (including the active one)
     *   must pass the PIN keypad.
     * - Rail picker inside an already-unlocked session ([isLaunchGate] == false):
     *   only the profile already unlocked ([unlockedProfileId]) skips the PIN.
     */
    fun requiresPinForSelection(
        profile: UserProfile,
        isLaunchGate: Boolean,
        unlockedProfileId: String?
    ): Boolean {
        if (!profile.isLocked) return false
        if (isLaunchGate) return true
        return profile.id != unlockedProfileId
    }

    /**
     * Returns true when a cold start with a single locked profile (picker not shown) must
     * gate Home behind the PIN keypad before revealing content.
     */
    fun requiresSingleProfileLaunchPin(
        profiles: List<UserProfile>,
        activeProfile: UserProfile,
        unlockedProfileId: String?
    ): Boolean = profiles.size <= 1 && activeProfile.isLocked && unlockedProfileId != activeProfile.id

    /**
     * Returns true when BACK on the picker is allowed to dismiss straight to Home.
     * Disallowed on the launch gate when the active profile is locked.
     */
    fun canDismissPickerWithBack(
        isLaunchGate: Boolean,
        activeProfile: UserProfile?,
        unlockedProfileId: String?
    ): Boolean {
        if (!isLaunchGate) return true
        if (activeProfile == null || !activeProfile.isLocked) return true
        return unlockedProfileId == activeProfile.id
    }
}

/**
 * Full-screen PIN gate shown on cold start when there is a single locked profile (no picker).
 * BACK never reveals Home; only a valid PIN (or Forgot PIN reset) unlocks the session.
 */
@Composable
fun SingleProfileLaunchPinGate(
    profile: UserProfile,
    isAr: Boolean,
    pinMigrationState: PinMigrationState = PinMigrationState.DONE,
    onRetryPinMigration: () -> Unit = {},
    onClearProfilePin: (String) -> Unit = {},
    onUnlocked: (String) -> Unit
) {
    val palette = LocalQuernPalette.current
    var forgotPin by remember(profile.id) { mutableStateOf(false) }

    // Never reveal Home on BACK while locked at launch.
    BackHandler(enabled = true) {
        if (forgotPin) forgotPin = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ProfileBackgroundLayer(
            profile = profile,
            palette = palette
        )
        when {
            forgotPin -> ForgotProfilePinDialog(
                target = profile,
                isAr = isAr,
                onDismiss = { forgotPin = false },
                onConfirm = {
                    onClearProfilePin(profile.id)
                    forgotPin = false
                    onUnlocked(profile.id)
                }
            )
            pinMigrationState == PinMigrationState.MIGRATING || !PinHasher.isHashed(profile.pinCode) -> {
                val migrating = pinMigrationState == PinMigrationState.MIGRATING
                QuernAlertDialog(
                    onDismissRequest = { /* stay locked */ },
                    title = { Text(qString(R.string.profile_picker_pin_subtitle)) },
                    text = { Text(qString(if (migrating) R.string.profile_pin_migration_pending else R.string.profile_pin_migration_retry)) },
                    confirmButton = {
                        if (!migrating) {
                            QuernFocusTextButton(onClick = onRetryPinMigration) {
                                Text(qString(R.string.profile_pin_retry_button))
                            }
                        }
                    }
                )
            }
            else -> PinKeypadDialog(
                profileId = profile.id,
                title = profile.name,
                subtitle = qString(R.string.profile_picker_pin_subtitle),
                expectedPinHash = profile.pinCode,
                isAr = isAr,
                onForgotPin = { forgotPin = true },
                onDismiss = { /* BACK must not reveal Home on a locked single-profile launch */ },
                onPinAccepted = { onUnlocked(profile.id) }
            )
        }
    }
}

/**
 * Full-screen "Who's watching?" picker shown at launch and from the rail's profile button.
 * Locked profiles go through the existing PIN keypad (with its attempt lockout) before switching.
 */
@Composable
fun ProfilePickerScreen(
    profiles: List<UserProfile>,
    activeProfileId: String,
    isAr: Boolean,
    isLaunchGate: Boolean = true,
    unlockedProfileId: String? = null,
    onProfileChosen: (String) -> Unit,
    onDismiss: () -> Unit,
    onCreateProfile: (UserProfile) -> Unit,
    openedAtLaunch: Boolean = false,
    pinMigrationState: PinMigrationState = PinMigrationState.DONE,
    onRetryPinMigration: () -> Unit = {},
    onClearProfilePin: (String) -> Unit = {}
) {
    val palette = LocalQuernPalette.current
    val activeFocus = remember { FocusRequester() }
    var pinTargetId by remember { mutableStateOf<String?>(null) }
    val pinTarget = profiles.firstOrNull { it.id == pinTargetId }
    var forgotPin by remember { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    var showCreate by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var dialogOpener by remember { mutableStateOf<FocusRequester?>(null) }

    val activeProfile = profiles.firstOrNull { it.id == activeProfileId }
    // The picker the app opens with is its first screen, so BACK leaves the app from there.
    // A picker opened later closes, but never onto Home while the active profile is locked.
    val context = LocalContext.current
    BackHandler(enabled = pinTarget == null && !showCreate) {
        if (openedAtLaunch) {
            context.findActivity()?.moveTaskToBack(true)
        } else if (ProfileLaunchGatePolicy.canDismissPickerWithBack(isLaunchGate, activeProfile, unlockedProfileId)) {
            onDismiss()
        }
    }

    LaunchedEffect(windowFocused, pinTargetId, showCreate) {
        if (windowFocused && pinTargetId == null && !showCreate) {
            withFrameNanos { }
            runCatching { (dialogOpener ?: activeFocus).requestFocus() }
                .onFailure { runCatching { activeFocus.requestFocus() } }
            dialogOpener = null
        }
    }

    // At launch the intro video stops on the logo and this screen finishes it: the mark flies home,
    // the title fades in and the profiles arrive.
    val intro = LocalIntroHandoff.current
    val flying = isLaunchGate && intro.active
    var screen by remember { mutableStateOf(Rect.Zero) }
    val plate = if (flying) rememberStill(R.drawable.intro_plate) else null
    val wordmark = if (flying) rememberStill(R.drawable.intro_wordmark) else null
    LaunchedEffect(flying, plate, wordmark, screen) {
        if (flying && plate != null && wordmark != null && !screen.isEmpty) {
            withFrameNanos { }
            intro.pickerReady = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { screen = it.boundsInWindow() },
        contentAlignment = Alignment.Center
    ) {
        if (palette.amoled) {
            Box(Modifier.fillMaxSize().background(Color.Black))
        } else {
            Image(
                painter = painterResource(R.drawable.picker_backdrop),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (flying && plate != null && wordmark != null) {
            IntroPlate(intro, plate, wordmark)
        }

        val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
        val avatarSize = if (isCompact) 88.dp else 114.dp
        val avatarFontSp = if (isCompact) 28f else 36f
        val itemWidth = if (isCompact) 108.dp else 134.dp

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(bottom = if (isCompact) 40.dp else 57.dp)
        ) {
            IntroBrandMark(size = if (isCompact) 46.dp else 54.dp, intro = intro, flying = flying, screen = screen, launch = isLaunchGate)
            Spacer(Modifier.height(if (isCompact) 22.dp else 30.dp))
            Text(
                text = qString(R.string.profile_picker_title),
                color = Color.White,
                fontSize = if (isCompact) 26.sp else 34.sp,
                letterSpacing = 1.3.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.introFade(intro, flying)
            )
            Spacer(Modifier.height(6.dp))
            Row(
                // Six tiles, the most there can be, still fit a 960 dp TV without scrolling.
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(if (isCompact) 16.dp else 24.dp),
                verticalAlignment = Alignment.Top
            ) {
                val focusProfileId = profiles.firstOrNull { it.id == activeProfileId }?.id
                    ?: profiles.firstOrNull()?.id
                profiles.forEachIndexed { index, profile ->
                    val profileFocus = remember(profile.id) { FocusRequester() }
                    var focused by remember { mutableStateOf(false) }
                    val scale = animateFloatAsState(
                        targetValue = if (focused) 1.07f else 1f,
                        animationSpec = tween(150, easing = FastOutSlowInEasing),
                        label = "profilePickScale"
                    )
                    val isMain = ProfileManagementPolicy.isMainProfile(profiles, profile.id)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .introRise(intro, flying, index)
                            .width(itemWidth)
                            .focusRequester(if (profile.id == focusProfileId) activeFocus else profileFocus)
                            .graphicsLayer {
                                scaleX = scale.value
                                scaleY = scale.value
                            }
                            .tvClickable(
                                onFocusChangedState = { focused = it },
                                onClick = {
                                    if (ProfileLaunchGatePolicy.requiresPinForSelection(
                                            profile = profile,
                                            isLaunchGate = isLaunchGate,
                                            unlockedProfileId = unlockedProfileId
                                        )
                                    ) {
                                        dialogOpener = if (profile.id == activeProfileId) activeFocus else profileFocus
                                        pinTargetId = profile.id
                                    } else {
                                        onProfileChosen(profile.id)
                                    }
                                }
                            )
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(avatarSize + 12.dp)
                                .drawBehind {
                                    // Behind the avatar so the ring never crosses the badges; the main
                                    // profile's sits a little wider, around its own gold ring.
                                    if (focused) {
                                        val gap = if (isMain) 9.dp.toPx() else 5.dp.toPx()
                                        drawCircle(Color.White, avatarSize.toPx() / 2f + gap, style = Stroke(2.dp.toPx()))
                                    }
                                }
                        ) {
                            ProfileAvatarWithBadges(
                                profile = profile,
                                size = avatarSize,
                                fontSizeSp = avatarFontSp,
                                isMainProfile = isMain,
                                isActiveProfile = profile.id == activeProfileId,
                                badgeSize = if (isCompact) 22.dp else 26.dp
                            )
                        }
                        Spacer(Modifier.height(17.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (profile.isLocked) {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = if (focused) Color.White else LumaTextSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                            }
                            Text(
                                text = profile.name,
                                color = if (focused) Color.White else Color.White.copy(alpha = 0.72f),
                                fontSize = if (isCompact) 15.sp else 17.sp,
                                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (profiles.size < MAX_PROFILES) {
                    val addFocus = remember { FocusRequester() }
                    Box(Modifier.introRise(intro, flying, profiles.size).width(itemWidth), contentAlignment = Alignment.TopCenter) {
                        AddProfileTile(avatarSize = avatarSize, focusRequester = addFocus, onClick = {
                            dialogOpener = addFocus
                            showCreate = true
                        })
                    }
                }
            }
        }
    }
    if (showCreate) {
        CreateProfileDialog(
            onDismiss = { showCreate = false },
            onCreate = { name, colorHex, pin, avatarKey, avatarUrl ->
                showCreate = false
                scope.launch {
                    onCreateProfile(
                        buildNewProfile(name, colorHex, pin, avatarKey, avatarUrl)
                    )
                }
            }
        )
    }

    pinTarget?.let { target ->
        when {
            forgotPin -> ForgotProfilePinDialog(
                target = target,
                isAr = isAr,
                onDismiss = {
                    forgotPin = false
                    pinTargetId = null
                },
                onConfirm = {
                    onClearProfilePin(target.id)
                    forgotPin = false
                    pinTargetId = null
                }
            )
            pinMigrationState == PinMigrationState.MIGRATING || !PinHasher.isHashed(target.pinCode) -> {
                val migrating = pinMigrationState == PinMigrationState.MIGRATING
                QuernAlertDialog(
                    onDismissRequest = { pinTargetId = null },
                    title = { Text(qString(R.string.profile_picker_pin_subtitle)) },
                    text = { Text(qString(if (migrating) R.string.profile_pin_migration_pending else R.string.profile_pin_migration_retry)) },
                    confirmButton = {
                        QuernFocusTextButton(
                            onClick = if (migrating) ({ pinTargetId = null }) else onRetryPinMigration
                        ) {
                            Text(qString(if (migrating) R.string.common_cancel else R.string.profile_pin_retry_button))
                        }
                    },
                    dismissButton = if (migrating) null else ({
                        QuernFocusTextButton(onClick = { pinTargetId = null }) {
                            Text(qString(R.string.common_cancel))
                        }
                    })
                )
            }
            else -> PinKeypadDialog(
                profileId = target.id,
                title = target.name,
                subtitle = qString(R.string.profile_picker_pin_subtitle),
                expectedPinHash = target.pinCode,
                isAr = isAr,
                onForgotPin = { forgotPin = true },
                onDismiss = { pinTargetId = null },
                onPinAccepted = {
                    pinTargetId = null
                    onProfileChosen(target.id)
                }
            )
        }
    }
}
