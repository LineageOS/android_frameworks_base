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

import android.content.Context
import android.content.applicationContext
import android.platform.test.annotations.EnableFlags
import android.view.Gravity
import android.view.WindowManagerPolicyConstants
import android.view.inputmethod.Flags.FLAG_IME_SWITCHER_MENU_LARGE_SCREEN
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_SCENE_CONTAINER
import com.android.systemui.SysuiTestCase
import com.android.systemui.desktop.domain.interactor.desktopInteractor
import com.android.systemui.desktop.domain.interactor.disableDesktopStatusBar
import com.android.systemui.desktop.domain.interactor.enableUsingDesktopStatusBar
import com.android.systemui.inputmethod.ui.viewmodel.ImeSwitcherMenuViewModel
import com.android.systemui.inputmethod.ui.viewmodel.imeSwitcherMenuViewModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.navigationbar.navigationModeController
import com.android.systemui.runOnMainThreadAndWaitForIdleSync
import com.android.systemui.statusbar.core.StatusBarForDesktop
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.systemUIDialogFactory
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/** Tests for [LargeScreenImeSwitcherMenuDialogDelegate]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(
    FLAG_IME_SWITCHER_MENU_LARGE_SCREEN,
    StatusBarForDesktop.FLAG_NAME,
    FLAG_SCENE_CONTAINER,
)
class LargeScreenImeSwitcherMenuDialogDelegateTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    private val kosmos = testKosmos()
    private val viewModelFactory: (context: Context) -> ImeSwitcherMenuViewModel = mock()

    private val dialogFactory
        get() = kosmos.largeScreenImeSwitcherMenuDialogDelegateFactory

    /** Dialog instance to dismiss at the end of the test, if present. */
    private var toDismiss: SystemUIDialog? = null

    /** Verifies that the default dialog is used when the desktop status bar is disabled. */
    @Test
    fun create_whenDesktopStatusBarDisabled_returnsDefaultDialog() {
        runTestAndDismiss {
            val useDesktopStatusBar by
                collectLastValue(kosmos.desktopInteractor.useDesktopStatusBar)
            disableDesktopStatusBar()
            runCurrent()

            val underTest =
                dialogFactory.create(
                    context,
                    InputMethodManager.IM_PICKER_ENTRY_POINT_DEFAULT,
                    buttonGravity = MutableStateFlow(0),
                    viewModelFactory,
                )

            assertThat(underTest).isInstanceOf(ImeSwitcherMenuDialogDelegate::class.java)
        }
    }

    /** Verifies that the large screen dialog is used when the desktop status bar is enabled. */
    @Test
    fun create_whenDesktopStatusBarEnabled_returnsLargeScreenDialog() {
        runTestAndDismiss {
            val useDesktopStatusBar by
                collectLastValue(kosmos.desktopInteractor.useDesktopStatusBar)
            enableUsingDesktopStatusBar()
            runCurrent()

            val underTest =
                dialogFactory.create(
                    context,
                    InputMethodManager.IM_PICKER_ENTRY_POINT_DEFAULT,
                    buttonGravity = MutableStateFlow(0),
                    viewModelFactory,
                )

            assertThat(underTest).isInstanceOf(LargeScreenImeSwitcherMenuDialogDelegate::class.java)
        }
    }

    /**
     * Verifies that the large screen dialog contains the large screen IME Switcher Menu contents.
     */
    @Test
    fun dialog_containsLargeScreenContent() {
        runTestAndDismiss {
            val underTest = createDelegate()

            composeTestRule.runOnUiThread {
                val dialog = underTest.createDialog()
                toDismiss = dialog
                dialog.show()
            }

            composeTestRule.onNodeWithTag("large_screen_ime_switcher_menu").assertExists()
        }
    }

    /**
     * Verifies that the dialog has BOTTOM|END gravity for the default entry point in gesture mode.
     */
    @Test
    fun dialog_hasBottomEndGravity_forDefaultEntryPoint_inGestureMode() {
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_IMS_NAVIGATION_BAR,
            expectedBaseGravity = Gravity.BOTTOM or Gravity.END,
            navigationMode = WindowManagerPolicyConstants.NAV_BAR_MODE_GESTURAL,
        )
    }

    /**
     * Verifies that the dialog has BOTTOM|START gravity for the default entry point in 3-button
     * mode.
     */
    @Test
    fun dialog_hasBottomStartGravity_forDefaultEntryPoint_in3ButtonMode() {
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_SYSUI_NAVIGATION_BAR,
            expectedBaseGravity = Gravity.BOTTOM or Gravity.START,
            navigationMode = WindowManagerPolicyConstants.NAV_BAR_MODE_3BUTTON,
        )
    }

    /** Verifies that the dialog has TOP|END gravity for the status bar chip entry point. */
    @Test
    fun dialog_hasTopEndGravity_forStatusBarChipEntryPoint() {
        verifyDialogGravity(
            entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_STATUS_BAR_CHIP,
            expectedBaseGravity = Gravity.TOP or Gravity.END,
        )
    }

    private fun verifyDialogGravity(
        entryPoint: Int,
        expectedBaseGravity: Int,
        navigationMode: Int? = null,
    ) {
        // TODO(532875500): remove navigationMode after flag imeSwitcherMenuPosition is rolled out.
        runTestAndDismiss {
            if (navigationMode != null) {
                whenever(kosmos.navigationModeController.navigationMode).thenReturn(navigationMode)
            }
            composeTestRule.runOnUiThread {
                val dialog =
                    createDelegate(entryPoint, MutableStateFlow(expectedBaseGravity)).createDialog()
                toDismiss = dialog

                val expectedGravity =
                    Gravity.getAbsoluteGravity(
                        expectedBaseGravity,
                        kosmos.applicationContext.resources.configuration.layoutDirection,
                    )
                assertThat(dialog.window?.attributes?.gravity).isEqualTo(expectedGravity)
            }
        }
    }

    private fun createDelegate(
        entryPoint: Int = InputMethodManager.IM_PICKER_ENTRY_POINT_DEFAULT,
        buttonGravity: StateFlow<Int> = MutableStateFlow(0),
    ) =
        LargeScreenImeSwitcherMenuDialogDelegate(
            context = kosmos.applicationContext,
            entryPoint = entryPoint,
            buttonGravity = buttonGravity,
            viewModelFactory = { kosmos.imeSwitcherMenuViewModel },
            sysuiDialogFactory = kosmos.systemUIDialogFactory,
            navigationModeController = kosmos.navigationModeController,
        )

    /** Runs the given test block and dismisses any dialog at the end. */
    private fun runTestAndDismiss(block: suspend Kosmos.() -> Unit) =
        kosmos.runTest {
            try {
                block()
            } finally {
                toDismiss?.let { runOnMainThreadAndWaitForIdleSync { it.dismiss() } }
                composeTestRule.waitForIdle()
            }
        }
}
