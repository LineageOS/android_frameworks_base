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

package com.android.systemui.screencapture.sharescreen.ui.compose

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.res.R
import com.android.systemui.screencapture.data.repository.fakeScreenCaptureDeviceStateRepository
import com.android.systemui.screencapture.sharescreen.domain.interactor.screenCaptureShareScreenFeaturesInteractor
import com.android.systemui.screencapture.sharescreen.largescreen.ui.compose.PreShareToolbar
import com.android.systemui.screencapture.sharescreen.ui.viewmodel.ScreenCaptureShareScreenViewModel
import com.android.systemui.screencapture.sharescreen.ui.viewmodel.screenCaptureShareScreenViewModel
import com.android.systemui.testKosmosNew
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class PreShareToolbarTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Mock private lateinit var mockOnCloseClick: () -> Unit

    private val kosmos = testKosmosNew()
    private lateinit var viewModel: ScreenCaptureShareScreenViewModel

    @Before
    fun setUp() {
        kosmos.fakeScreenCaptureDeviceStateRepository.setLargeScreen(
            context.resources.getBoolean(R.bool.config_enableLargeScreenScreencapture)
        )

        assumeTrue(kosmos.screenCaptureShareScreenFeaturesInteractor.isLargeScreenSharingEnabled)

        MockitoAnnotations.openMocks(this)

        viewModel = kosmos.screenCaptureShareScreenViewModel
        viewModel.activateIn(kosmos.testScope)
    }

    @Test
    fun appContentButton_isDisplayed_andHasCorrectContentDescription() =
        verifyButtonIsDisplayedAndHasDescription(R.string.screen_share_tab_sharing_title)

    @Test
    fun appWindowButton_isDisplayed_andHasCorrectContentDescription() =
        verifyButtonIsDisplayedAndHasDescription(R.string.screen_share_app_window_sharing_title)

    @Test
    fun fullscreenButton_isDisplayed_andHasCorrectContentDescription() =
        verifyButtonIsDisplayedAndHasDescription(R.string.screen_share_entire_screen_sharing_title)

    @Test
    fun shareButton_isDisplayed_andHasCorrectContentDescription() =
        verifyButtonIsDisplayedAndHasDescription(R.string.screen_share_toolbar_share_button)

    @Test
    fun closeButton_isDisplayed_andHasCorrectContentDescription() =
        verifyButtonIsDisplayedAndHasDescription(R.string.underlay_close_button_content_description)

    @Test
    fun closeButton_whenClicked_firesCallback() =
        kosmos.runTest {
            composeTestRule.setContent {
                PreShareToolbar(
                    shareScreenViewModel = viewModel,
                    expanded = true,
                    onCloseClick = mockOnCloseClick,
                    shareButtonEnabled = true,
                )
            }

            val buttonDescription =
                context.getString(R.string.underlay_close_button_content_description)
            composeTestRule.onNodeWithContentDescription(buttonDescription).performClick()

            verify(mockOnCloseClick).invoke()
        }

    private fun verifyButtonIsDisplayedAndHasDescription(stringResId: Int) =
        kosmos.runTest {
            composeTestRule.setContent {
                PreShareToolbar(
                    shareScreenViewModel = viewModel,
                    expanded = true,
                    onCloseClick = {},
                    shareButtonEnabled = true,
                )
            }

            val buttonDescription = context.getString(stringResId)
            composeTestRule
                .onNodeWithContentDescription(buttonDescription)
                .assertExists()
                .assertIsDisplayed()
        }
}
