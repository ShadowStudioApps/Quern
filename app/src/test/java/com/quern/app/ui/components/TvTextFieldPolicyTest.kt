package com.quern.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvTextFieldPolicyTest {

    @Test
    fun okBackOk_fiveTimesInARow_alwaysTriggersKeyboardShow() {
        var state = TvTextFieldState()
        assertTrue(TvTextFieldPolicy.isReadOnly(isTvDevice = true, state = state))

        repeat(5) { idx ->
            val beforeNonce = state.showKeyboardNonce
            state = TvTextFieldPolicy.onRemoteActivate(state)
            assertTrue("Cycle $idx: must enter editing", state.isEditing)
            assertFalse("Cycle $idx: must not be readOnly while editing", TvTextFieldPolicy.isReadOnly(true, state))
            assertEquals("Cycle $idx: nonce must increment", beforeNonce + 1, state.showKeyboardNonce)

            val (afterBack, consumed) = TvTextFieldPolicy.onBack(state)
            assertTrue("Cycle $idx: first BACK while editing must be consumed", consumed)
            assertFalse("Cycle $idx: BACK exits editing", afterBack.isEditing)
            assertTrue("Cycle $idx: readOnly restored after BACK", TvTextFieldPolicy.isReadOnly(true, afterBack))
            state = afterBack
        }
    }

    @Test
    fun floatingImeClosedWithoutBackReachingCompose_okStillTriggersKeyboardShow() {
        // Simulates Google TV floating IME (inset height 0) closing on BACK without Compose receiving BACK:
        // isEditing remains true, yet pressing OK again MUST still increment showKeyboardNonce.
        var state = TvTextFieldPolicy.onRemoteActivate(TvTextFieldState())
        assertTrue(state.isEditing)
        assertEquals(1, state.showKeyboardNonce)

        repeat(5) { idx ->
            val prevNonce = state.showKeyboardNonce
            state = TvTextFieldPolicy.onRemoteActivate(state)
            assertTrue(state.isEditing)
            assertEquals("Cycle $idx: OK must re-show keyboard even when already editing", prevNonce + 1, state.showKeyboardNonce)
        }
    }

    @Test
    fun pointerActivate_entersEditingAndRequestsKeyboardOnTvHardware() {
        val initial = TvTextFieldState()
        assertTrue(TvTextFieldPolicy.isReadOnly(isTvDevice = true, state = initial))

        val afterTap = TvTextFieldPolicy.onPointerActivate(initial)
        assertTrue(afterTap.isEditing)
        assertEquals(1, afterTap.showKeyboardNonce)
        assertFalse(TvTextFieldPolicy.isReadOnly(isTvDevice = true, state = afterTap))
    }

    @Test
    fun secondBack_isNotConsumed_soNavigationProceeds() {
        val editing = TvTextFieldPolicy.onRemoteActivate(TvTextFieldState())
        val (afterFirstBack, firstConsumed) = TvTextFieldPolicy.onBack(editing)
        assertTrue(firstConsumed)
        assertFalse(afterFirstBack.isEditing)

        val (afterSecondBack, secondConsumed) = TvTextFieldPolicy.onBack(afterFirstBack)
        assertFalse("Second BACK must not be consumed", secondConsumed)
        assertFalse(afterSecondBack.isEditing)
    }

    @Test
    fun focusLostAndSubmit_exitEditing_andNonTvIsNeverReadOnly() {
        val editing = TvTextFieldPolicy.onRemoteActivate(TvTextFieldState())
        assertFalse(TvTextFieldPolicy.onFocusLost(editing).isEditing)
        assertFalse(TvTextFieldPolicy.onSubmit(editing).isEditing)
        assertFalse("Phone/tablet is never readOnly", TvTextFieldPolicy.isReadOnly(isTvDevice = false, state = TvTextFieldState()))
    }

    @Test
    fun preImeBackKeyEvent_firstBackConsumesDownAndUp_secondBackPassesThrough() {
        var state = TvTextFieldPolicy.onRemoteActivate(TvTextFieldState())
        assertTrue(state.isEditing)

        // 1st BACK KeyDown -> exits editing, consumes, arms consumeNextBackUp
        val (afterDown1, consumedDown1) = TvTextFieldPolicy.onBackKeyEvent(state, isKeyDown = true, isKeyUp = false)
        assertTrue(consumedDown1)
        assertFalse(afterDown1.isEditing)
        assertTrue(afterDown1.consumeNextBackUp)

        // 1st BACK KeyUp -> consumed so BackHandler does not fire on 1st BACK
        val (afterUp1, consumedUp1) = TvTextFieldPolicy.onBackKeyEvent(afterDown1, isKeyDown = false, isKeyUp = true)
        assertTrue(consumedUp1)
        assertFalse(afterUp1.isEditing)
        assertFalse(afterUp1.consumeNextBackUp)

        // 2nd BACK KeyDown + KeyUp -> NOT consumed (leaves Search immediately!)
        val (afterDown2, consumedDown2) = TvTextFieldPolicy.onBackKeyEvent(afterUp1, isKeyDown = true, isKeyUp = false)
        assertFalse(consumedDown2)
        val (_, consumedUp2) = TvTextFieldPolicy.onBackKeyEvent(afterDown2, isKeyDown = false, isKeyUp = true)
        assertFalse(consumedUp2)
    }

    @Test
    fun okWhileNotEditing_consumesDownAndActivatesOnUp() {
        val initial = TvTextFieldState()
        val (afterDown, downConsumed) = TvTextFieldPolicy.onActivateKeyEvent(
            state = initial,
            isDirectionCenter = true,
            isEnter = false,
            isKeyDown = true,
            isKeyUp = false
        )
        assertTrue(downConsumed)
        assertFalse(afterDown.isEditing)

        val (afterUp, upConsumed) = TvTextFieldPolicy.onActivateKeyEvent(
            state = afterDown,
            isDirectionCenter = true,
            isEnter = false,
            isKeyDown = false,
            isKeyUp = true
        )
        assertTrue(upConsumed)
        assertTrue(afterUp.isEditing)
        assertEquals(1, afterUp.showKeyboardNonce)
    }

    @Test
    fun okWhileEditing_stillConsumesAndReTriggersKeyboardShow() {
        val editing = TvTextFieldPolicy.onRemoteActivate(TvTextFieldState())
        val (afterDown, downConsumed) = TvTextFieldPolicy.onActivateKeyEvent(
            state = editing,
            isDirectionCenter = true,
            isEnter = false,
            isKeyDown = true,
            isKeyUp = false
        )
        assertTrue(downConsumed)

        val (afterUp, upConsumed) = TvTextFieldPolicy.onActivateKeyEvent(
            state = afterDown,
            isDirectionCenter = true,
            isEnter = false,
            isKeyDown = false,
            isKeyUp = true
        )
        assertTrue(upConsumed)
        assertTrue(afterUp.isEditing)
        assertEquals(2, afterUp.showKeyboardNonce)
    }

    @Test
    fun enterWhileNotEditing_consumesDownAndActivatesOnMatchingUp() {
        val initial = TvTextFieldState()
        val (afterDown, downConsumed) = TvTextFieldPolicy.onActivateKeyEvent(
            state = initial,
            isDirectionCenter = false,
            isEnter = true,
            isKeyDown = true,
            isKeyUp = false
        )
        assertTrue(downConsumed)
        assertFalse(afterDown.isEditing)
        assertTrue(afterDown.activateOnNextEnterUp)

        val (afterUp, upConsumed) = TvTextFieldPolicy.onActivateKeyEvent(
            state = afterDown,
            isDirectionCenter = false,
            isEnter = true,
            isKeyDown = false,
            isKeyUp = true
        )
        assertTrue(upConsumed)
        assertTrue(afterUp.isEditing)
        assertFalse(afterUp.activateOnNextEnterUp)
        assertEquals(1, afterUp.showKeyboardNonce)
    }

    @Test
    fun enterWhileEditing_passesThroughAndKeyUpAfterSubmitDoesNotReopenKeyboard() {
        val editing = TvTextFieldPolicy.onRemoteActivate(TvTextFieldState())
        assertEquals(1, editing.showKeyboardNonce)

        // Enter KeyDown while editing -> NOT consumed so OutlinedTextField's keyboardAction runs
        val (afterDown, downConsumed) = TvTextFieldPolicy.onActivateKeyEvent(
            state = editing,
            isDirectionCenter = false,
            isEnter = true,
            isKeyDown = true,
            isKeyUp = false
        )
        assertFalse("Enter KeyDown while editing must pass through", downConsumed)
        assertTrue(afterDown.isEditing)
        assertFalse(afterDown.activateOnNextEnterUp)

        // TextField's keyboardAction runs on KeyDown and exits editing via onSubmit
        val afterSubmit = TvTextFieldPolicy.onSubmit(afterDown)
        assertFalse(afterSubmit.isEditing)
        assertFalse(afterSubmit.activateOnNextEnterUp)

        // Matching Enter KeyUp arrives while isEditing == false -> MUST NOT reopen keyboard
        val (afterUp, upConsumed) = TvTextFieldPolicy.onActivateKeyEvent(
            state = afterSubmit,
            isDirectionCenter = false,
            isEnter = true,
            isKeyDown = false,
            isKeyUp = true
        )
        assertFalse("Enter KeyUp after submit must not be consumed", upConsumed)
        assertFalse("Enter KeyUp after submit must not re-enter editing", afterUp.isEditing)
        assertEquals("Nonce must not increment on KeyUp after submit", 1, afterUp.showKeyboardNonce)
    }

    @Test
    fun sidebarOkOnSearchFocusesTheFieldOnTvOnly() {
        assertTrue(TvTextFieldPolicy.shouldFocusSearchFieldOnSidebarOk(isTvDevice = true, isSearchTab = true))
        assertFalse(TvTextFieldPolicy.shouldFocusSearchFieldOnSidebarOk(isTvDevice = true, isSearchTab = false))
        assertFalse(TvTextFieldPolicy.shouldFocusSearchFieldOnSidebarOk(isTvDevice = false, isSearchTab = true))
    }
}
