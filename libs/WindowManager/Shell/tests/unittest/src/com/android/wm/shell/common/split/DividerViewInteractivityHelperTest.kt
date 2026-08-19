/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.wm.shell.common.split

import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [DividerViewInteractivityHelper]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class DividerViewInteractivityHelperTest : ShellTestCase() {

    private lateinit var helper: DividerViewInteractivityHelper

    @Before
    @UiThreadTest
    public fun setup() {
        helper = DividerViewInteractivityHelper()
    }

    @Test
    @UiThreadTest
    public fun testSingleReason_disablesAndEnables() {
        val disableResult =
            helper.addInteractivityStateRequest(
                interactive = false,
                hideHandle = true,
                reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
            )
        assertFalse("Divider should be non-interactive when requested", disableResult.interactive)
        assertTrue("Divider handle should be hidden when requested", disableResult.hideHandle)

        val enableResult =
            helper.addInteractivityStateRequest(
                interactive = true,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
            )
        assertTrue("Divider should be interactive when requested", enableResult.interactive)
        assertFalse(
            "Divider handle should not be hidden when the divider is interactive",
            enableResult.hideHandle,
        )
    }

    @Test
    @UiThreadTest
    public fun testMultipleReasons_requiresAllToEnable() {
        helper.addInteractivityStateRequest(
            interactive = false,
            hideHandle = false,
            reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
        )
        val disableResult =
            helper.addInteractivityStateRequest(
                interactive = false,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE,
            )
        assertFalse("Divider should be non-interactive when requested", disableResult.interactive)
        assertFalse("Divider handle should not be hidden", disableResult.hideHandle)

        val removeOneDisableReasonResult =
            helper.addInteractivityStateRequest(
                interactive = true,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
            )
        assertFalse(
            "Divider should still be non-interactive",
            removeOneDisableReasonResult.interactive,
        )
        assertFalse("Divider handle should not be hidden", removeOneDisableReasonResult.hideHandle)

        val removeBothDisableReasonsResult =
            helper.addInteractivityStateRequest(
                interactive = true,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE,
            )
        assertTrue(
            "Divider should be interactive since there are no remaining disable reasons",
            removeBothDisableReasonsResult.interactive,
        )
        assertFalse(
            "Divider handle should not be hidden when the divider is interactive",
            removeBothDisableReasonsResult.hideHandle,
        )
    }

    @Test
    @UiThreadTest
    public fun testForceReason_overridesAll() {
        helper.addInteractivityStateRequest(
            interactive = false,
            hideHandle = false,
            reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
        )
        val disableResult =
            helper.addInteractivityStateRequest(
                interactive = false,
                hideHandle = true,
                reason = DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE,
            )
        assertFalse("Divider should be non-interactive when requested", disableResult.interactive)
        assertTrue("Divider handle should be hidden", disableResult.hideHandle)

        val forcefulReasonResult =
            helper.addInteractivityStateRequest(
                interactive = true,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_FORCE_INITIALIZE,
            )
        assertTrue(
            "Divider should be interactive after using a forceful reason",
            forcefulReasonResult.interactive,
        )
        assertFalse(
            "Divider handle should not be hidden when the divider is interactive",
            forcefulReasonResult.hideHandle,
        )
    }

    @Test
    @UiThreadTest
    public fun testForceReason_canDisableAndHideHandle() {
        val result =
            helper.addInteractivityStateRequest(
                interactive = false,
                hideHandle = true,
                reason = DividerViewInteractivityHelper.REASON_FORCE_INITIALIZE,
            )

        assertFalse("Divider should be non-interactive", result.interactive)
        assertTrue("Divider handle should be hidden", result.hideHandle)
    }

    @Test
    @UiThreadTest
    public fun testForceReason_hideHandleWorksOnlyWhenNotInteractive() {
        val result =
            helper.addInteractivityStateRequest(
                interactive = true,
                hideHandle = true,
                reason = DividerViewInteractivityHelper.REASON_FORCE_INITIALIZE,
            )
        assertTrue(
            "Divider should be interactive after using a forceful reason",
            result.interactive,
        )
        assertFalse(
            "Divider handle should not be hidden when the divider is interactive",
            result.hideHandle,
        )
    }

    @Test
    @UiThreadTest
    public fun testHideHandle_requiresReasonToHide() {
        val disableResult =
            helper.addInteractivityStateRequest(
                interactive = false,
                hideHandle = true,
                reason = DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE,
            )
        assertFalse("Divider should be non-interactive when requested", disableResult.interactive)
        assertTrue("Divider handle should be hidden", disableResult.hideHandle)

        val secondResult =
            helper.addInteractivityStateRequest(
                interactive = false,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
            )
        assertFalse("Divider should still be non-interactive", secondResult.interactive)
        assertTrue("Divider handle should still be hidden", secondResult.hideHandle)

        val enableResult =
            helper.addInteractivityStateRequest(
                interactive = true,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE,
            )
        assertFalse("Divider should still be non-interactive", enableResult.interactive)
        assertFalse("Divider handle should not be hidden", enableResult.hideHandle)
    }

    @Test
    @UiThreadTest
    public fun testDuplicateDisableRequests_requireOnlySingleEnable() {
        // Disable twice with the same reason
        helper.addInteractivityStateRequest(
            interactive = false,
            hideHandle = false,
            reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
        )
        val doubleDisableResult =
            helper.addInteractivityStateRequest(
                interactive = false,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
            )
        assertFalse("Divider should be non-interactive", doubleDisableResult.interactive)

        // Enable once
        val enableResult =
            helper.addInteractivityStateRequest(
                interactive = true,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
            )

        assertTrue(
            "Divider should be interactive after a single enable request",
            enableResult.interactive,
        )
    }

    @Test
    @UiThreadTest
    public fun testEnableReason_whenNotDisabled_isNoOp() {
        helper.addInteractivityStateRequest(
            interactive = false,
            hideHandle = false,
            reason = DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE,
        )

        // Try to enable using a reason that has never been used.
        val result =
            helper.addInteractivityStateRequest(
                interactive = true,
                hideHandle = false,
                reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
            )

        assertFalse("Divider should remain non-interactive", result.interactive)
    }

    @Test
    @UiThreadTest
    public fun testNormalEnable_ignoresHideHandleParameter() {
        helper.addInteractivityStateRequest(
            interactive = false,
            hideHandle = true,
            reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
        )

        val result =
            helper.addInteractivityStateRequest(
                interactive = true,
                hideHandle = true,
                reason = DividerViewInteractivityHelper.REASON_IME_SHOWING,
            )

        assertTrue("Divider should be interactive", result.interactive)
        assertFalse(
            "Divider handle should NOT be hidden when interactive is true",
            result.hideHandle,
        )
    }
}
