package com.quern.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onPlaced

/**
 * Tracks whether a [FocusRequester] is currently attached and placed in the composition tree.
 *
 * Returning an unattached [FocusRequester] from `Modifier.focusProperties { up/down/left/right/enter/exit = ... }`
 * throws `IllegalStateException: FocusRequester is not initialized` during DPAD key dispatch.
 * Use [destination] inside `focusProperties` so detached targets fall back to [FocusRequester.Default].
 */
class SafeFocusRequester(
    val requester: FocusRequester = FocusRequester()
) {
    @Volatile
    private var attached: Boolean = false

    val isAttached: Boolean
        get() = attached

    fun markAttached() {
        attached = true
    }

    fun markDetached() {
        attached = false
    }

    /** Returns [requester] only while attached; otherwise [FocusRequester.Default]. */
    fun destination(): FocusRequester = if (attached) requester else FocusRequester.Default

    /** Safely requests focus only when attached; returns true if the focus request succeeded. */
    fun requestFocusSafe(): Boolean =
        if (attached) runCatching { requester.requestFocus(); true }.getOrDefault(false) else false
}

@Composable
fun rememberSafeFocusRequester(): SafeFocusRequester = remember { SafeFocusRequester() }

@Composable
fun rememberSafeFocusRequester(key: Any?): SafeFocusRequester = remember(key) { SafeFocusRequester() }

/**
 * Attaches [safe] to this composable, marking it attached once placed and detached on disposal.
 */
fun Modifier.safeFocusRequester(safe: SafeFocusRequester): Modifier = composed {
    DisposableEffect(safe) {
        onDispose { safe.markDetached() }
    }
    this
        .focusRequester(safe.requester)
        .onPlaced { safe.markAttached() }
}
