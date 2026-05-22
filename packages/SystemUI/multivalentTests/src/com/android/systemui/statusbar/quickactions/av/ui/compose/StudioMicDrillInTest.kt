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

package com.android.systemui.statusbar.quickactions.av.ui.compose

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.studioMicDrillInViewModelFactory
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class StudioMicDrillInTest : SysuiTestCase() {
    @get:Rule val composeTestRule = createComposeRule()
    private val kosmos = testKosmosNew()

    @Test
    fun titleIsDisplayed() {
        val factory = kosmos.studioMicDrillInViewModelFactory

        composeTestRule.setContent {
            StudioMicDrillIn(viewModelFactory = factory, returnToMainPage = {})
        }

        val titleText = mContext.getString(com.android.systemui.res.R.string.av_studio_mic)
        composeTestRule.onNodeWithText(titleText).assertIsDisplayed()
    }

    @Test
    fun buttonsAreDisplayed() {
        val factory = kosmos.studioMicDrillInViewModelFactory

        composeTestRule.setContent {
            StudioMicDrillIn(viewModelFactory = factory, returnToMainPage = {})
        }

        val noiseCancellationText =
            mContext.getString(com.android.systemui.res.R.string.av_noise_cancellation)
        val studioQualityMicText =
            mContext.getString(com.android.systemui.res.R.string.av_studio_quality_mic)

        composeTestRule.onNodeWithText(noiseCancellationText).assertIsDisplayed()
        composeTestRule.onNodeWithText(studioQualityMicText).assertIsDisplayed()
    }

    @Test
    fun backButton_callsReturnToMainPage() {
        val factory = kosmos.studioMicDrillInViewModelFactory
        var returnToMainPageCalled = false

        composeTestRule.setContent {
            StudioMicDrillIn(
                viewModelFactory = factory,
                returnToMainPage = { returnToMainPageCalled = true },
            )
        }

        val backButtonDescription =
            mContext.getString(com.android.systemui.res.R.string.av_drill_in_return_to_main)
        composeTestRule.onNodeWithContentDescription(backButtonDescription).performClick()

        assertThat(returnToMainPageCalled).isTrue()
    }
}
