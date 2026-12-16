package com.quern.app.ui.components

/**
 * Pure state machine for TV hardware text fields (Search, Profile avatar URL, Create Profile).
 * Never relies on `WindowInsets.ime`, because floating Android TV keyboards report inset height 0.
 *
 * - Remote OK / Enter / DPAD_CENTER on a focused field ALWAYS enters editing mode and increments
 *   [TvTextFieldState.showKeyboardNonce] so `keyboard.show()` runs even if a floating IME was
 *   closed by the system while `isEditing` stayed true.
 * - Touch tap or mouse click enters editing mode and schedules focus + `keyboard.show()` AFTER
 *   `readOnly` recomposes to `false`, so `CoreTextField` starts a `TextInputSession` on the very
 *   first tap/click.
 * - First BACK (handled in `onPreInterceptKeyBeforeSoftKeyboard` before the IME can swallow it)
 *   exits editing mode on KeyDown, consumes the matching KeyUp via [consumeNextBackUp], and hides
 *   the keyboard; the second BACK is never consumed so normal navigation proceeds immediately.
 */
data class TvTextFieldState(
    val isEditing: Boolean = false,
    val showKeyboardNonce: Int = 0,
    val consumeNextBackUp: Boolean = false
)

object TvTextFieldPolicy {
    fun onRemoteActivate(state: TvTextFieldState): TvTextFieldState =
        state.copy(
            isEditing = true,
            showKeyboardNonce = state.showKeyboardNonce + 1,
            consumeNextBackUp = false
        )

    fun onPointerActivate(state: TvTextFieldState): TvTextFieldState =
        state.copy(
            isEditing = true,
            showKeyboardNonce = state.showKeyboardNonce + 1,
            consumeNextBackUp = false
        )

    fun onBack(state: TvTextFieldState): Pair<TvTextFieldState, Boolean> =
        if (state.isEditing) {
            state.copy(isEditing = false, consumeNextBackUp = false) to true
        } else {
            state.copy(consumeNextBackUp = false) to false
        }

    /**
     * Handles BACK / ESCAPE key events (both KeyDown and KeyUp), designed for
     * `Modifier.onPreInterceptKeyBeforeSoftKeyboard` (and fallback `onPreviewKeyEvent`).
     * Consumes the 1st BACK's KeyDown + matching KeyUp while editing, and lets the 2nd BACK
     * pass through unconsumed.
     */
    fun onBackKeyEvent(
        state: TvTextFieldState,
        isKeyDown: Boolean,
        isKeyUp: Boolean
    ): Pair<TvTextFieldState, Boolean> = when {
        isKeyDown && state.isEditing ->
            state.copy(isEditing = false, consumeNextBackUp = true) to true
        isKeyUp && state.consumeNextBackUp ->
            state.copy(consumeNextBackUp = false) to true
        else ->
            state to false
    }

    fun onFocusLost(state: TvTextFieldState): TvTextFieldState =
        if (state.isEditing || state.consumeNextBackUp) {
            state.copy(isEditing = false, consumeNextBackUp = false)
        } else {
            state
        }

    fun onSubmit(state: TvTextFieldState): TvTextFieldState =
        if (state.isEditing || state.consumeNextBackUp) {
            state.copy(isEditing = false, consumeNextBackUp = false)
        } else {
            state
        }

    fun isReadOnly(isTvDevice: Boolean, state: TvTextFieldState): Boolean =
        isTvDevice && !state.isEditing
}
