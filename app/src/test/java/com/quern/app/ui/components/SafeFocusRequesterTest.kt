package com.quern.app.ui.components

import androidx.compose.ui.focus.FocusRequester
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeFocusRequesterTest {

    @Test
    fun `fresh requester is detached and returns Default`() {
        val safe = SafeFocusRequester()
        assertFalse(safe.isAttached)
        assertSame(FocusRequester.Default, safe.destination())
        assertFalse(safe.requestFocusSafe())
    }

    @Test
    fun `attached requester returns underlying FocusRequester`() {
        val raw = FocusRequester()
        val safe = SafeFocusRequester(raw)

        safe.markAttached()

        assertTrue(safe.isAttached)
        assertSame(raw, safe.destination())
    }

    @Test
    fun `detached requester returns Default again`() {
        val raw = FocusRequester()
        val safe = SafeFocusRequester(raw)

        safe.markAttached()
        assertSame(raw, safe.destination())

        safe.markDetached()
        assertFalse(safe.isAttached)
        assertSame(FocusRequester.Default, safe.destination())
    }
}
