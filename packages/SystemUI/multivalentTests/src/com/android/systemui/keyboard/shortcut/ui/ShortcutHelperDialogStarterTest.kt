/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.keyboard.shortcut.ui

import android.content.Context
import android.content.Context.INPUT_SERVICE
import android.content.applicationContext
import android.content.res.Configuration
import android.hardware.input.fakeInputManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.DisabledOnRavenwood
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.PRIVATE_FLAG_ALLOW_ACTION_KEY_EVENTS
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyboard.shortcut.appsShortcutCategoryRepository
import com.android.systemui.keyboard.shortcut.data.repository.FakeAppsShortcutCategoryRepository
import com.android.systemui.keyboard.shortcut.data.source.FakeKeyboardShortcutGroupsSource
import com.android.systemui.keyboard.shortcut.data.source.TestShortcuts
import com.android.systemui.keyboard.shortcut.shortcutCustomizationDialogStarterFactory
import com.android.systemui.keyboard.shortcut.shortcutHelperAccessibilityShortcutsSource
import com.android.systemui.keyboard.shortcut.shortcutHelperAppCategoriesShortcutsSource
import com.android.systemui.keyboard.shortcut.shortcutHelperCurrentAppShortcutsSource
import com.android.systemui.keyboard.shortcut.shortcutHelperInputShortcutsSource
import com.android.systemui.keyboard.shortcut.shortcutHelperMultiTaskingShortcutsSource
import com.android.systemui.keyboard.shortcut.shortcutHelperSystemShortcutsSource
import com.android.systemui.keyboard.shortcut.shortcutHelperTestHelper
import com.android.systemui.keyboard.shortcut.shortcutHelperViewModel
import com.android.systemui.keyboard.shortcut.ui.model.ShortcutsUiState
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testCase
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.plugins.activityStarter
import com.android.systemui.res.R
import com.android.systemui.runOnMainThreadAndWaitForIdleSync
import com.android.systemui.settings.FakeUserTracker
import com.android.systemui.settings.userTracker
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.systemUIDialogFactory
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@DisabledOnRavenwood
@RunWith(AndroidJUnit4::class)
class ShortcutHelperDialogStarterTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createEmptyComposeRule()
    @get:Rule val setFlagsRule = SetFlagsRule()

    private val fakeSystemSource = FakeKeyboardShortcutGroupsSource()
    private val fakeMultiTaskingSource = FakeKeyboardShortcutGroupsSource()
    private val mockUserContext: Context = mock()
    private val kosmos =
        testKosmos().also {
            it.testCase = this
            it.testDispatcher = UnconfinedTestDispatcher()
            it.shortcutHelperSystemShortcutsSource = fakeSystemSource
            it.shortcutHelperMultiTaskingShortcutsSource = fakeMultiTaskingSource
            it.shortcutHelperAccessibilityShortcutsSource = FakeKeyboardShortcutGroupsSource()
            it.shortcutHelperAppCategoriesShortcutsSource = FakeKeyboardShortcutGroupsSource()
            it.shortcutHelperInputShortcutsSource = FakeKeyboardShortcutGroupsSource()
            it.shortcutHelperCurrentAppShortcutsSource = FakeKeyboardShortcutGroupsSource()
            it.appsShortcutCategoryRepository = FakeAppsShortcutCategoryRepository()
            it.userTracker = FakeUserTracker(onCreateCurrentUserContext = { mockUserContext })
        }

    private val inputManager = kosmos.fakeInputManager.inputManager
    private val testHelper = kosmos.shortcutHelperTestHelper
    private val dialogFactory = kosmos.systemUIDialogFactory
    private val coroutineScope = kosmos.applicationCoroutineScope
    private val viewModel = kosmos.shortcutHelperViewModel

    private val starter: ShortcutHelperDialogStarter =
        with(kosmos) {
            ShortcutHelperDialogStarter(
                coroutineScope,
                applicationContext,
                viewModel,
                shortcutCustomizationDialogStarterFactory,
                dialogFactory,
                userTracker,
                activityStarter,
                testDispatcher,
            )
        }

    @Before
    fun setUp() {
        fakeSystemSource.setGroups(TestShortcuts.systemGroups)
        fakeMultiTaskingSource.setGroups(TestShortcuts.multitaskingGroups)
        whenever(mockUserContext.getSystemService(INPUT_SERVICE)).thenReturn(inputManager)
    }

    @Test
    fun start_doesNotShowDialogByDefault() = runTestAndDismiss {
        starter.start()

        assertThat(starter.dialog).isNull()
    }

    @Test
    @DisableFlags(Flags.FLAG_SHORTCUT_HELPER_DIALOG)
    fun start_onToggle_showsBottomSheetWhenFlagDisabled() = runTestAndDismiss {
        starter.start()

        runOnMainThreadAndWaitForIdleSync { testHelper.toggle(deviceId = 456) }

        assertThat(starter.dialog?.isShowing).isTrue()
        assertThat(starter.isBottomSheet).isTrue()
    }

    @Test
    fun start_onToggle_dialogHasNoAltFocusableImFlag() = runTestAndDismiss {
        starter.start()

        runOnMainThreadAndWaitForIdleSync { testHelper.toggle(deviceId = 456) }

        val windowFlags = starter.dialog?.window?.attributes?.flags ?: 0
        assertThat(windowFlags and WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM).isEqualTo(0)
        assertThat(starter.dialog?.window?.attributes?.type)
            .isEqualTo(WindowManager.LayoutParams.TYPE_STATUS_BAR_SUB_PANEL)
    }

    @Test
    fun start_onToggle_dialogHasPrivateAllowActionKeyEventsFlag() = runTestAndDismiss {
        starter.start()

        runOnMainThreadAndWaitForIdleSync { testHelper.toggle(deviceId = 456) }

        val privateFlags = starter.dialog?.window?.attributes?.privateFlags ?: 0
        assertThat(privateFlags and PRIVATE_FLAG_ALLOW_ACTION_KEY_EVENTS).isNotEqualTo(0)
    }

    @Test
    fun start_onToggle_noShortcuts_doesNotStartActivity() = runTestAndDismiss {
        fakeSystemSource.setGroups(emptyList())
        fakeMultiTaskingSource.setGroups(emptyList())

        starter.start()

        runOnMainThreadAndWaitForIdleSync { testHelper.toggle(deviceId = 456) }

        assertThat(starter.dialog).isNull()
    }

    @Test
    //    @UiThreadTest
    fun start_onRequestShowShortcuts_startsActivity() = runTestAndDismiss {
        starter.start()

        runOnMainThreadAndWaitForIdleSync { testHelper.showFromActivity() }

        assertThat(starter.dialog?.isShowing).isTrue()
    }

    @Test
    fun start_onRequestShowShortcuts_noShortcuts_doesNotStartActivity() = runTestAndDismiss {
        fakeSystemSource.setGroups(emptyList())
        fakeMultiTaskingSource.setGroups(emptyList())
        starter.start()

        runOnMainThreadAndWaitForIdleSync { testHelper.showFromActivity() }

        assertThat(starter.dialog).isNull()
    }

    @Test
    fun start_onRequestShowShortcuts_multipleTimes_startsActivityOnlyOnce() = runTestAndDismiss {
        starter.start()

        runOnMainThreadAndWaitForIdleSync {
            testHelper.showFromActivity()
            testHelper.showFromActivity()
            testHelper.showFromActivity()
        }

        assertThat(starter.dialog?.isShowing).isTrue()
    }

    @Test
    fun start_onRequestShowShortcuts_multipleTimes_startsActivityOnlyWhenNotStarted() =
        runTestAndDismiss {
            starter.start()

            assertThat(starter.dialog).isNull()
            runOnMainThreadAndWaitForIdleSync {
                // No-op. Already hidden.
                testHelper.hideFromActivity()
            }
            assertThat(starter.dialog).isNull()
            runOnMainThreadAndWaitForIdleSync {
                // No-op. Already hidden.
                testHelper.hideForSystem()
            }
            assertThat(starter.dialog).isNull()
            runOnMainThreadAndWaitForIdleSync {
                // Show 1st time.
                testHelper.toggle(deviceId = 987)
            }
            assertThat(starter.dialog).isNotNull()
            assertThat(starter.dialog?.isShowing).isTrue()
            runOnMainThreadAndWaitForIdleSync {
                // No-op. Already shown.
                testHelper.showFromActivity()
            }
            assertThat(starter.dialog?.isShowing).isTrue()
            runOnMainThreadAndWaitForIdleSync {
                // Hidden.
                testHelper.hideFromActivity()
            }
            assertThat(starter.dialog?.isShowing).isFalse()
            runOnMainThreadAndWaitForIdleSync {
                // No-op. Already hidden.
                testHelper.hideForSystem()
            }
            assertThat(starter.dialog?.isShowing).isFalse()
            runOnMainThreadAndWaitForIdleSync {
                // Show 2nd time.
                testHelper.toggle(deviceId = 456)
            }
            assertThat(starter.dialog?.isShowing).isTrue()
            runOnMainThreadAndWaitForIdleSync {
                // No-op. Already shown.
                testHelper.showFromActivity()
            }
            assertThat(starter.dialog?.isShowing).isTrue()
        }

    @Test
    fun start_onToggle_searchBarFocused_canInputText() = runTestAndDismiss {
        starter.start()

        runOnMainThreadAndWaitForIdleSync { testHelper.toggle(deviceId = 456) }

        val searchPlaceholder =
            kosmos.applicationContext.getString(
                com.android.systemui.res.R.string.shortcut_helper_search_placeholder
            )

        // Find search bar by placeholder and click it to focus
        composeTestRule.onNodeWithText(searchPlaceholder).performClick()

        // Input some text
        composeTestRule.onNodeWithText(searchPlaceholder).performTextInput("split")

        composeTestRule.waitForIdle()

        val activeState = viewModel.shortcutsUiState.value as? ShortcutsUiState.Active
        assertThat(activeState?.searchQuery).isEqualTo("split")
    }

    @Test
    @EnableFlags(Flags.FLAG_SHORTCUT_HELPER_DIALOG)
    fun start_onToggle_withFlagEnabled_onLargeScreen_showsCorrectDialogVisualsAndFlags() =
        runTestAndDismiss {
            val originalConfig = Configuration(context.resources.configuration)
            val newConfig =
                Configuration(originalConfig).apply {
                    screenWidthDp = 1024
                    screenHeightDp = 768
                    orientation = Configuration.ORIENTATION_LANDSCAPE
                }
            val configurationContext = context.createConfigurationContext(newConfig)
            val localStarter =
                ShortcutHelperDialogStarter(
                    coroutineScope,
                    configurationContext,
                    viewModel,
                    kosmos.shortcutCustomizationDialogStarterFactory,
                    dialogFactory,
                    kosmos.userTracker,
                    kosmos.activityStarter,
                    kosmos.testDispatcher,
                )
            localStarter.start()

            runOnMainThreadAndWaitForIdleSync { testHelper.toggle(deviceId = 456) }

            val dialog = localStarter.dialog
            assertThat(dialog?.isShowing).isTrue()
            assertThat(localStarter.isBottomSheet).isFalse()

            val window = dialog?.window
            val attributes = window?.attributes

            // Verify Width
            val expectedWidth =
                SystemUIDialog.calculateDialogWidthWithInsets(
                    dialog!!,
                    ShortcutHelperDialogStarter.LARGE_SCREEN_WIDTH_LANDSCAPE_DP,
                )
            assertThat(attributes?.width).isEqualTo(expectedWidth)

            // Verify Gravity
            assertThat(attributes?.gravity).isEqualTo(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)

            // Verify Private Flags
            val privateFlags = attributes?.privateFlags ?: 0
            assertThat(privateFlags and PRIVATE_FLAG_ALLOW_ACTION_KEY_EVENTS).isNotEqualTo(0)
        }

    @Test
    @EnableFlags(Flags.FLAG_SHORTCUT_HELPER_DIALOG)
    fun start_onToggle_withFlagEnabled_onCompactScreen_showsBottomSheet() = runTestAndDismiss {
        val originalConfig = Configuration(context.resources.configuration)
        val newConfig =
            Configuration(originalConfig).apply {
                screenWidthDp = 500
                screenHeightDp = 800
            }
        val configurationContext = context.createConfigurationContext(newConfig)
        val localStarter =
            ShortcutHelperDialogStarter(
                coroutineScope,
                configurationContext,
                viewModel,
                kosmos.shortcutCustomizationDialogStarterFactory,
                dialogFactory,
                kosmos.userTracker,
                kosmos.activityStarter,
                kosmos.testDispatcher,
            )
        localStarter.start()

        runOnMainThreadAndWaitForIdleSync { testHelper.toggle(deviceId = 456) }

        assertThat(localStarter.dialog?.isShowing).isTrue()
        assertThat(localStarter.isBottomSheet).isTrue()
    }

    /** Runs the given test block and dismisses any dialog at the end. */
    private fun runTestAndDismiss(block: suspend Kosmos.() -> Unit) =
        kosmos.runTest {
            try {
                block()
            } finally {
                runOnMainThreadAndWaitForIdleSync { testHelper.hideForSystem() }
                composeTestRule.waitForIdle()
            }
        }
}
