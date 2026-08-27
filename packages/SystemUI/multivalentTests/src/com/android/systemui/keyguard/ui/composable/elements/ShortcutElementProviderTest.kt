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

package com.android.systemui.keyguard.ui.composable.elements

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.TestContentScope
import com.android.compose.theme.PlatformTheme
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.communal.ui.viewmodel.keyguardIndicationController
import com.android.systemui.keyguard.ui.lockscreen.elementproviders.shortcutElementProvider
import com.android.systemui.keyguard.ui.viewmodel.KeyguardQuickAffordanceViewModel
import com.android.systemui.keyguard.ui.viewmodel.KeyguardQuickAffordancesCombinedViewModel
import com.android.systemui.keyguard.ui.viewmodel.keyguardQuickAffordancesCombinedViewModel
import com.android.systemui.log.logcatLogBuffer
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementContext
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class ShortcutElementProviderTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    @get:Rule val composeTestRule = createComposeRule()

    private val startButtonFlow =
        MutableStateFlow(KeyguardQuickAffordanceViewModel(slotId = "bottom_start"))
    private val endButtonFlow =
        MutableStateFlow(KeyguardQuickAffordanceViewModel(slotId = "bottom_end"))
    private val currentAlphaForBlurFlow = MutableStateFlow(1f)

    private val underTest by lazy { kosmos.shortcutElementProvider }

    @Before
    fun setUp() {
        val viewModel = mock<KeyguardQuickAffordancesCombinedViewModel>()
        whenever(viewModel.startButton).thenReturn(startButtonFlow)
        whenever(viewModel.endButton).thenReturn(endButtonFlow)
        whenever(viewModel.currentAlphaForBlur).thenReturn(currentAlphaForBlurFlow)
        kosmos.keyguardQuickAffordancesCombinedViewModel = viewModel
    }

    @Test
    fun shortcut_withLongPress_hasClickAndLongClickSemantics() {
        val testContentDescription = "Test Shortcut"
        startButtonFlow.value =
            KeyguardQuickAffordanceViewModel(
                configKey = "bottom_start::test_affordance",
                isVisible = true,
                isClickable = true,
                useLongPress = true,
                icon =
                    Icon.Loaded(
                        drawable = ColorDrawable(Color.RED),
                        contentDescription = ContentDescription.Loaded(testContentDescription),
                    ),
                slotId = "bottom_start",
            )

        setContentForStartShortcut()

        val node = composeTestRule.onNodeWithContentDescription(testContentDescription)
        node.assertExists()
        node.assertHasClickAction()
    }

    @Test
    fun shortcut_withLongPress_clickSemanticsShowsIndicationAndLogsTap() {
        val testContentDescription = "Test Shortcut"
        var clickedParams: KeyguardQuickAffordanceViewModel.OnClickedParameters? = null
        startButtonFlow.value =
            KeyguardQuickAffordanceViewModel(
                configKey = "bottom_start::test_affordance",
                isVisible = true,
                isClickable = true,
                useLongPress = true,
                icon =
                    Icon.Loaded(
                        drawable = ColorDrawable(Color.RED),
                        contentDescription = ContentDescription.Loaded(testContentDescription),
                    ),
                onClicked = { clickedParams = it },
                slotId = "bottom_start",
            )

        setContentForStartShortcut()

        composeTestRule.onNodeWithContentDescription(testContentDescription).performClick()

        verify(kosmos.keyguardIndicationController)
            .showTransientIndication(R.string.keyguard_affordance_press_too_short)

        // Verify quick affordance action was NOT triggered on short click
        assertThat(clickedParams).isNull()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun shortcut_withLongPress_longClickSemanticsTriggersQuickAffordance() {
        val testContentDescription = "Test Shortcut"
        var clickedParams: KeyguardQuickAffordanceViewModel.OnClickedParameters? = null
        startButtonFlow.value =
            KeyguardQuickAffordanceViewModel(
                configKey = "bottom_start::test_affordance",
                isVisible = true,
                isClickable = true,
                useLongPress = true,
                icon =
                    Icon.Loaded(
                        drawable = ColorDrawable(Color.RED),
                        contentDescription = ContentDescription.Loaded(testContentDescription),
                    ),
                onClicked = { clickedParams = it },
                slotId = "bottom_start",
            )

        setContentForStartShortcut()

        composeTestRule
            .onNodeWithContentDescription(testContentDescription)
            .performSemanticsAction(SemanticsActions.OnLongClick)

        // Verify quick affordance action was triggered
        assertThat(clickedParams).isNotNull()
        assertThat(clickedParams?.configKey).isEqualTo("bottom_start::test_affordance")
        assertThat(clickedParams?.slotId).isEqualTo("bottom_start")

        // Verify short press indication was NOT displayed
        verify(kosmos.keyguardIndicationController, never())
            .showTransientIndication(R.string.keyguard_affordance_press_too_short)
    }

    @Test
    fun shortcut_withoutLongPress_clickSemanticsTriggersQuickAffordance() {
        val testContentDescription = "Direct Click Shortcut"
        var clickedParams: KeyguardQuickAffordanceViewModel.OnClickedParameters? = null
        startButtonFlow.value =
            KeyguardQuickAffordanceViewModel(
                configKey = "bottom_start::test_affordance",
                isVisible = true,
                isClickable = true,
                useLongPress = false,
                icon =
                    Icon.Loaded(
                        drawable = ColorDrawable(Color.BLUE),
                        contentDescription = ContentDescription.Loaded(testContentDescription),
                    ),
                onClicked = { clickedParams = it },
                slotId = "bottom_start",
            )

        setContentForStartShortcut()

        composeTestRule.onNodeWithContentDescription(testContentDescription).performClick()

        // Verify quick affordance action was triggered directly
        assertThat(clickedParams).isNotNull()
        assertThat(clickedParams?.configKey).isEqualTo("bottom_start::test_affordance")
        assertThat(clickedParams?.slotId).isEqualTo("bottom_start")

        // Verify short press indication was NOT displayed
        verify(kosmos.keyguardIndicationController, never())
            .showTransientIndication(R.string.keyguard_affordance_press_too_short)
    }

    @Test
    fun shortcut_endButton_clickSemanticsHandlesEndSlot() {
        val testContentDescription = "End Shortcut"
        var clickedParams: KeyguardQuickAffordanceViewModel.OnClickedParameters? = null
        endButtonFlow.value =
            KeyguardQuickAffordanceViewModel(
                configKey = "bottom_end::test_affordance",
                isVisible = true,
                isClickable = true,
                useLongPress = true,
                icon =
                    Icon.Loaded(
                        drawable = ColorDrawable(Color.GREEN),
                        contentDescription = ContentDescription.Loaded(testContentDescription),
                    ),
                onClicked = { clickedParams = it },
                slotId = "bottom_end",
            )

        val endElement = underTest.elements.first { it.key == LockscreenElementKeys.Shortcuts.End }

        composeTestRule.setContent {
            PlatformTheme {
                TestContentScope {
                    val lockscreenScope =
                        LockscreenScopeImpl(
                            contentScope = this,
                            factory =
                                LockscreenElementFactoryImpl(
                                    elements = mapOf(endElement.key to endElement),
                                    blueprintLog = logcatLogBuffer("LockscreenBlueprintLog"),
                                ),
                            context = LockscreenElementContext(),
                        )
                    with(lockscreenScope) { LockscreenElement(endElement.key, Modifier) }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(testContentDescription).performClick()

        verify(kosmos.keyguardIndicationController)
            .showTransientIndication(R.string.keyguard_affordance_press_too_short)
        assertThat(clickedParams).isNull()
    }

    private fun setContentForStartShortcut() {
        val startElement =
            underTest.elements.first { it.key == LockscreenElementKeys.Shortcuts.Start }

        composeTestRule.setContent {
            PlatformTheme {
                TestContentScope {
                    val lockscreenScope =
                        LockscreenScopeImpl(
                            contentScope = this,
                            factory =
                                LockscreenElementFactoryImpl(
                                    elements = mapOf(startElement.key to startElement),
                                    blueprintLog = logcatLogBuffer("LockscreenBlueprintLog"),
                                ),
                            context = LockscreenElementContext(),
                        )
                    with(lockscreenScope) { LockscreenElement(startElement.key, Modifier) }
                }
            }
        }
        composeTestRule.waitForIdle()
    }
}
