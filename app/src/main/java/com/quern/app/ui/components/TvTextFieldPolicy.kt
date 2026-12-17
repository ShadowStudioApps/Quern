package com.quern.app.ui.components

/**
 * Pure state machine for TV hardware text fields (Search, Profile avatar URL, Create Profile).
 * Never relies on `WindowInsets.ime`, because floating Android TV keyboards report inset height 0.
 *
 * - Remote OK (`DPAD_CENTER`) on a focused field ALWAYS enters editing mode and increments
 *   [TvTextFieldState.showKeyboardNonce] so `keyboard.show()` runs even if a floating IME was
 *   closed by the system while `isEditing` stayed true.
 * - `Enter` / `NumPadEnter` enters editing mode only when not editing (tracked from KeyDown to
 *   KeyUp via [TvTextFieldState.activateOnNextEnterUp]). While editing, Enter passes through
 *   unconsumed so the field's own submit/next/done action runs, and the matching KeyUp does not
 *   reopen the keyboard after `onSubmit` exits editing.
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
    val consumeNextBackUp: Boolean = false,
    val activateOnNextEnterUp: Boolean = false
)

object TvTextFieldPolicy {
    fun onRemoteActivate(state: TvTextFieldState): TvTextFieldState =
        state.copy(
            isEditing = true,
            showKeyboardNonce = state.showKeyboardNonce + 1,
            consumeNextBackUp = false,
            activateOnNextEnterUp = false
        )

    fun onPointerActivate(state: TvTextFieldState): TvTextFieldState =
        state.copy(
            isEditing = true,
            showKeyboardNonce = state.showKeyboardNonce + 1,
            consumeNextBackUp = false,
            activateOnNextEnterUp = false
        )

    /**
     * Handles `DirectionCenter` (remote OK) and `Enter` / `NumPadEnter` key events on TV text
     * fields:
     * - `DirectionCenter` always consumes KeyDown and activates on KeyUp, even while editing, so
     *   remote OK can reopen a dismissed floating keyboard.
     * - `Enter` / `NumPadEnter` while not editing consumes KeyDown and arms
     *   [TvTextFieldState.activateOnNextEnterUp], activating on the matching KeyUp.
     * - `Enter` / `NumPadEnter` while editing is not consumed so the field's own action runs
     *   (Search / Next / Done). Its subsequent KeyUp arrives after `onSubmit` with
     *   `activateOnNextEnterUp == false` and therefore never reopens the keyboard.
     */
    fun onActivateKeyEvent(
        state: TvTextFieldState,
        isDirectionCenter: Boolean,
        isEnter: Boolean,
        isKeyDown: Boolean,
        isKeyUp: Boolean
    ): Pair<TvTextFieldState, Boolean> = when {
        isDirectionCenter -> when {
            isKeyDown -> state.copy(activateOnNextEnterUp = false) to true
            isKeyUp -> onRemoteActivate(state) to true
            else -> state to true
        }
        isEnter -> when {
            isKeyDown && !state.isEditing ->
                state.copy(activateOnNextEnterUp = true) to true
            isKeyUp && state.activateOnNextEnterUp ->
                onRemoteActivate(state) to true
            else ->
                state to false
        }
        else -> state to false
    }

    fun onBack(state: TvTextFieldState): Pair<TvTextFieldState, Boolean> =
        if (state.isEditing) {
            state.copy(isEditing = false, consumeNextBackUp = false, activateOnNextEnterUp = false) to true
        } else {
            state.copy(consumeNextBackUp = false, activateOnNextEnterUp = false) to false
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
            state.copy(isEditing = false, consumeNextBackUp = true, activateOnNextEnterUp = false) to true
        isKeyUp && state.consumeNextBackUp ->
            state.copy(consumeNextBackUp = false, activateOnNextEnterUp = false) to true
        else ->
            state to false
    }

    fun onFocusLost(state: TvTextFieldState): TvTextFieldState =
        if (state.isEditing || state.consumeNextBackUp || state.activateOnNextEnterUp) {
            state.copy(isEditing = false, consumeNextBackUp = false, activateOnNextEnterUp = false)
        } else {
            state
        }

    fun onSubmit(state: TvTextFieldState): TvTextFieldState =
        if (state.isEditing || state.consumeNextBackUp || state.activateOnNextEnterUp) {
            state.copy(isEditing = false, consumeNextBackUp = false, activateOnNextEnterUp = false)
        } else {
            state
        }

    fun isReadOnly(isTvDevice: Boolean, state: TvTextFieldState): Boolean =
        isTvDevice && !state.isEditing

    /**
     * Sidebar OK entry rule for the Search tab:
     * - On TV hardware (`isTvDevice == true`), pressing OK on Search in the sidebar always moves
     *   focus straight to the search field with the keyboard closed — both on first entry and when
     *   Search is already the active tab (even if earlier results are on screen).
     * - Other tabs and non-TV hardware keep their existing behaviour.
     */
    fun shouldFocusSearchFieldOnSidebarOk(
        isTvDevice: Boolean,
        isSearchTab: Boolean
    ): Boolean = isTvDevice && isSearchTab
}
