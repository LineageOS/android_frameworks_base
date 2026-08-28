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

package com.android.systemui.screencapture.record.smallscreen.ui.compose

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.theme.PlatformTheme
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.TouchableBounds
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.touchableBoundsViewModel
import com.android.systemui.screencapture.ui.viewmodel.ScreenCaptureUiDialogVisibilityState
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SmallScreenCaptureRecordContentTest : SysuiTestCase() {

    @get:Rule val composeTestRule: ComposeContentTestRule = createComposeRule()
    private val kosmos = testKosmosNew()

    @Test
    fun visibilityTransition_invisibleState_toolbarAndOverlayHidden() {
        val state = MutableTransitionState(ScreenCaptureUiDialogVisibilityState.invisible)
        composeTestRule.setSmallScreenCaptureRecordContent(state)

        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.TOOLBAR_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.OVERLAY_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertDoesNotExist()
    }

    @Test
    fun visibilityTransition_toolbarVisibleState_toolbarDisplayedAndOverlayHidden() {
        val state =
            MutableTransitionState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = true,
                    shouldShowOverlay = false,
                )
            )
        composeTestRule.setSmallScreenCaptureRecordContent(state)

        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.TOOLBAR_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.OVERLAY_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertDoesNotExist()
    }

    @Test
    fun visibilityTransition_overlayVisibleState_toolbarAndOverlayDisplayed() {
        val state =
            MutableTransitionState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = true,
                    shouldShowOverlay = true,
                )
            )
        composeTestRule.setSmallScreenCaptureRecordContent(state)

        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.TOOLBAR_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.OVERLAY_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertIsDisplayed()
    }

    @Test
    fun visibilityTransition_transitionFromInvisibleToVisible_updatesToolbarAndOverlayVisibility() {
        val state = MutableTransitionState(ScreenCaptureUiDialogVisibilityState.invisible)
        composeTestRule.setSmallScreenCaptureRecordContent(state)

        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.TOOLBAR_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.OVERLAY_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertDoesNotExist()

        state.targetState =
            ScreenCaptureUiDialogVisibilityState(shouldShowToolbar = true, shouldShowOverlay = true)

        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.TOOLBAR_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.OVERLAY_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertIsDisplayed()
    }

    @Test
    fun visibilityTransition_transitionFromVisibleToInvisible_hidesToolbarAndOverlay() {
        val state =
            MutableTransitionState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = true,
                    shouldShowOverlay = true,
                )
            )
        composeTestRule.setSmallScreenCaptureRecordContent(state)

        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.TOOLBAR_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.OVERLAY_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertIsDisplayed()

        state.targetState = ScreenCaptureUiDialogVisibilityState.invisible

        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.TOOLBAR_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithTag(
                testTag = SmallScreenCaptureRecordContent.OVERLAY_TEST_TAG,
                useUnmergedTree = true,
            )
            .assertDoesNotExist()
    }

    @Test
    fun visibilityTransition_toolbarDismissed_touchableBoundsSetToEmpty() = kosmos.runTest {
        val state =
            MutableTransitionState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = true,
                    shouldShowOverlay = true,
                )
            )
        with(touchableBoundsViewModel) {
            getBoundsRegion(TouchableBounds.Toolbar).set(0, 0, 100, 100)
            getBoundsRegion(TouchableBounds.Settings).set(0, 0, 100, 100)
            getBoundsRegion(TouchableBounds.Palette).set(0, 0, 100, 100)
        }
        composeTestRule.setSmallScreenCaptureRecordContent(state)

        state.targetState =
            ScreenCaptureUiDialogVisibilityState(
                shouldShowToolbar = false,
                shouldShowOverlay = true,
            )

        composeTestRule.waitForIdle()

        with(touchableBoundsViewModel) {
            assertThat(getBoundsRegion(TouchableBounds.Toolbar).isEmpty).isTrue()
            assertThat(getBoundsRegion(TouchableBounds.Settings).isEmpty).isTrue()
            assertThat(getBoundsRegion(TouchableBounds.Palette).isEmpty).isTrue()
        }
    }

    @Test
    fun visibilityTransition_overlayDismissed_touchableBoundsSetToEmpty() = kosmos.runTest {
        val state =
            MutableTransitionState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = true,
                    shouldShowOverlay = true,
                )
            )
        with(touchableBoundsViewModel) {
            getBoundsRegion(TouchableBounds.Toolbar).set(0, 0, 100, 100)
            getBoundsRegion(TouchableBounds.Settings).set(0, 0, 100, 100)
            getBoundsRegion(TouchableBounds.Palette).set(0, 0, 100, 100)
            getBoundsRegion(TouchableBounds.Camera).set(0, 0, 100, 100)
        }

        composeTestRule.setSmallScreenCaptureRecordContent(state)

        state.targetState =
            ScreenCaptureUiDialogVisibilityState(
                shouldShowToolbar = true,
                shouldShowOverlay = false,
            )

        composeTestRule.waitForIdle()

        with(touchableBoundsViewModel) {
            assertThat(getBoundsRegion(TouchableBounds.Camera).isEmpty).isTrue()
            assertThat(getBoundsRegion(TouchableBounds.Toolbar).isEmpty).isFalse()
            assertThat(getBoundsRegion(TouchableBounds.Settings).isEmpty).isFalse()
            assertThat(getBoundsRegion(TouchableBounds.Palette).isEmpty).isFalse()
        }
    }

    @Test
    fun visibilityTransition_transitionFromVisibleToInvisible_touchableBoundsSetToEmpty() =
        kosmos.runTest {
            val state =
                MutableTransitionState(
                    ScreenCaptureUiDialogVisibilityState(
                        shouldShowToolbar = true,
                        shouldShowOverlay = true,
                    )
                )
            with(touchableBoundsViewModel) {
                getBoundsRegion(TouchableBounds.Toolbar).set(0, 0, 100, 100)
                getBoundsRegion(TouchableBounds.Settings).set(0, 0, 100, 100)
                getBoundsRegion(TouchableBounds.Palette).set(0, 0, 100, 100)
                getBoundsRegion(TouchableBounds.Camera).set(0, 0, 100, 100)
            }

            composeTestRule.setSmallScreenCaptureRecordContent(state)

            state.targetState = ScreenCaptureUiDialogVisibilityState.invisible

            composeTestRule.waitForIdle()

            with(touchableBoundsViewModel) {
                assertThat(getBoundsRegion(TouchableBounds.Toolbar).isEmpty).isTrue()
                assertThat(getBoundsRegion(TouchableBounds.Settings).isEmpty).isTrue()
                assertThat(getBoundsRegion(TouchableBounds.Palette).isEmpty).isTrue()
                assertThat(getBoundsRegion(TouchableBounds.Camera).isEmpty).isTrue()
            }
        }

    private fun ComposeContentTestRule.setSmallScreenCaptureRecordContent(
        state: MutableTransitionState<ScreenCaptureUiDialogVisibilityState>
    ) {
        setContent {
            val transition = rememberTransition(state)
            val content =
                remember(transition) { kosmos.smallScreenCaptureRecordContent(transition) }
            PlatformTheme { content.Content() }
        }
    }
}
