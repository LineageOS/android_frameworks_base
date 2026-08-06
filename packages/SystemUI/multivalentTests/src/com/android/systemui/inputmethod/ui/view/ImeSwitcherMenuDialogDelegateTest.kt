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

package com.android.systemui.inputmethod.ui.view

import android.content.applicationContext
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.Gravity
import android.view.View
import android.view.inputmethod.Flags.FLAG_IME_SWITCHER_MENU_POSITION
import android.view.inputmethod.Flags.FLAG_IME_SWITCHER_MENU_SYSTEMUI_STYLE_UPDATE
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.inputmethod.ui.viewmodel.imeSwitcherMenuViewModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.runOnMainThreadAndWaitForIdleSync
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.systemUIDialogFactory
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [ImeSwitcherMenuDialogDelegate]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class ImeSwitcherMenuDialogDelegateTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    private val kosmos = testKosmos()

    /** Dialog instance to dismiss at the end of the test, if present. */
    private var toDismiss: SystemUIDialog? = null

    @Test
    @EnableFlags(FLAG_IME_SWITCHER_MENU_SYSTEMUI_STYLE_UPDATE)
    fun dialog_containsContent() {
        runTestAndDismiss {
            val underTest = createDelegate()

            composeTestRule.runOnUiThread {
                val dialog = underTest.createDialog()
                toDismiss = dialog
                dialog.show()
            }

            // It is expected to check for large_screen_ime_switcher_menu here because
            // when FLAG_IME_SWITCHER_MENU_SYSTEMUI_STYLE_UPDATE is enabled,
            // ImeSwitcherMenuDialogDelegate uses LargeScreenImeSwitcherMenuContent.
            composeTestRule.onNodeWithTag("large_screen_ime_switcher_menu").assertExists()
        }
    }

    @Test
    @DisableFlags(FLAG_IME_SWITCHER_MENU_POSITION)
    fun dialog_gravity_flagDisabled_defaultEntryPoint_returnsBottomRight() {
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_DEFAULT,
            expectedBaseGravity = Gravity.BOTTOM or Gravity.END,
        )
    }

    @Test
    @EnableFlags(FLAG_IME_SWITCHER_MENU_POSITION)
    fun dialog_gravity_defaultEntryPoint_returnsCenter() {
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_DEFAULT,
            expectedBaseGravity = Gravity.CENTER,
        )
    }

    @Test
    @EnableFlags(FLAG_IME_SWITCHER_MENU_POSITION)
    fun dialog_gravity_quickSettingsEntryPoint_returnsCenter() {
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS,
            expectedBaseGravity = Gravity.CENTER,
        )
    }

    @Test
    @EnableFlags(FLAG_IME_SWITCHER_MENU_POSITION)
    fun dialog_gravity_imsNavigationBar_ltr_returnsBottomRight() {
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_IMS_NAVIGATION_BAR,
            expectedBaseGravity = Gravity.BOTTOM or Gravity.END,
            layoutDirection = View.LAYOUT_DIRECTION_LTR,
        )
    }

    @Test
    @EnableFlags(FLAG_IME_SWITCHER_MENU_POSITION)
    fun dialog_gravity_imsNavigationBar_rtl_returnsBottomLeft() {
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_IMS_NAVIGATION_BAR,
            expectedBaseGravity = Gravity.BOTTOM or Gravity.END,
            layoutDirection = View.LAYOUT_DIRECTION_RTL,
        )
    }

    @Test
    @EnableFlags(FLAG_IME_SWITCHER_MENU_POSITION)
    fun dialog_gravity_sysuiNavigationBar_ltr_usesButtonGravity() {
        // expectedBaseGravity should be equal to buttonGravity.
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_SYSUI_NAVIGATION_BAR,
            buttonGravity = Gravity.TOP or Gravity.START,
            expectedBaseGravity = Gravity.TOP or Gravity.START,
            layoutDirection = View.LAYOUT_DIRECTION_LTR,
        )
    }

    @Test
    @EnableFlags(FLAG_IME_SWITCHER_MENU_POSITION)
    fun dialog_gravity_sysuiNavigationBar_rtl_usesButtonGravity() {
        // expectedBaseGravity should be equal to buttonGravity.
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_SYSUI_NAVIGATION_BAR,
            buttonGravity = Gravity.TOP or Gravity.START,
            expectedBaseGravity = Gravity.TOP or Gravity.START,
            layoutDirection = View.LAYOUT_DIRECTION_RTL,
        )
    }

    @Test
    @EnableFlags(FLAG_IME_SWITCHER_MENU_POSITION)
    fun dialog_gravity_updates_whenButtonGravityChanges() {
        verifyDialogGravityUpdatesOnFlowEmission(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_SYSUI_NAVIGATION_BAR,
            initialButtonGravity = Gravity.TOP or Gravity.LEFT,
            updatedButtonGravity = Gravity.BOTTOM or Gravity.LEFT,
            expectedInitialGravity = Gravity.TOP or Gravity.LEFT,
            expectedUpdatedGravity = Gravity.BOTTOM or Gravity.LEFT,
        )
    }

    @Test
    @EnableFlags(FLAG_IME_SWITCHER_MENU_POSITION)
    fun dialog_gravity_doesNotUpdate_whenButtonGravityChanges_forGestureNavBar() {
        verifyDialogGravityUpdatesOnFlowEmission(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_IMS_NAVIGATION_BAR,
            initialButtonGravity = Gravity.TOP or Gravity.LEFT,
            updatedButtonGravity = Gravity.BOTTOM or Gravity.LEFT,
            expectedInitialGravity = Gravity.BOTTOM or Gravity.RIGHT,
            expectedUpdatedGravity = Gravity.BOTTOM or Gravity.RIGHT,
        )
    }

    private fun verifyDialogGravityUpdatesOnFlowEmission(
        entryPoint: Int,
        initialButtonGravity: Int,
        updatedButtonGravity: Int,
        expectedInitialGravity: Int,
        expectedUpdatedGravity: Int,
    ) {
        runTestAndDismiss {
            val flow = MutableStateFlow(initialButtonGravity)
            var dialog: SystemUIDialog? = null
            val delegate = createDelegate(entryPoint = entryPoint, buttonGravity = flow)

            composeTestRule.runOnUiThread {
                dialog = delegate.createDialog()
                toDismiss = dialog
                dialog.show()
            }
            composeTestRule.waitForIdle()

            composeTestRule.runOnUiThread {
                assertThat(dialog?.window?.attributes?.gravity).isEqualTo(expectedInitialGravity)
            }

            // Update button gravity flow
            flow.value = updatedButtonGravity
            composeTestRule.waitForIdle()

            composeTestRule.runOnUiThread {
                assertThat(dialog?.window?.attributes?.gravity).isEqualTo(expectedUpdatedGravity)
            }
        }
    }

    private fun verifyDialogGravity(
        entryPoint: Int,
        expectedBaseGravity: Int,
        buttonGravity: Int = 0,
        layoutDirection: Int = View.LAYOUT_DIRECTION_LTR,
    ) {
        runTestAndDismiss {
            val originalConfig =
                android.content.res.Configuration(kosmos.applicationContext.resources.configuration)
            try {
                val locale =
                    if (layoutDirection == View.LAYOUT_DIRECTION_RTL)
                        java.util.Locale.forLanguageTag("ar")
                    else java.util.Locale.US
                kosmos.applicationContext.resources.configuration.setLayoutDirection(locale)

                val expectedResolvedGravity =
                    Gravity.getAbsoluteGravity(expectedBaseGravity, layoutDirection)

                val flow = MutableStateFlow(buttonGravity)
                var dialog: SystemUIDialog? = null

                composeTestRule.runOnUiThread {
                    dialog = createDelegate(entryPoint, flow).createDialog()
                    toDismiss = dialog
                    dialog.show()
                }

                composeTestRule.waitForIdle()

                composeTestRule.runOnUiThread {
                    assertThat(dialog?.window?.attributes?.gravity)
                        .isEqualTo(expectedResolvedGravity)
                }
            } finally {
                kosmos.applicationContext.resources.configuration.setTo(originalConfig)
            }
        }
    }

    private fun createDelegate(
        entryPoint: Int = InputMethodManager.IM_PICKER_ENTRY_POINT_DEFAULT,
        buttonGravity: StateFlow<Int> = MutableStateFlow(0),
    ) =
        ImeSwitcherMenuDialogDelegate(
            context = kosmos.applicationContext,
            entryPoint = entryPoint,
            buttonGravity = buttonGravity,
            viewModelFactory = { kosmos.imeSwitcherMenuViewModel },
            sysuiDialogFactory = kosmos.systemUIDialogFactory,
        )

    /** Runs the given test block and dismisses any dialog at the end. */
    private fun runTestAndDismiss(block: suspend Kosmos.() -> Unit) = kosmos.runTest {
        try {
            block()
        } finally {
            toDismiss?.let { runOnMainThreadAndWaitForIdleSync { it.dismiss() } }
            composeTestRule.waitForIdle()
        }
    }
}
