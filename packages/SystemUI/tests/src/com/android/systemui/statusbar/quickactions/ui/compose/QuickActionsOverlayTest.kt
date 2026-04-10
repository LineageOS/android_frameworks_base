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

package com.android.systemui.statusbar.quickactions.ui.compose

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.TestContentScope
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testCase
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.avControlsPopupViewModelFactory
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class QuickActionsOverlayTest : SysuiTestCase() {
    @get:Rule val composeRule = createComposeRule()
    private val kosmos = Kosmos().apply { testCase = this@QuickActionsOverlayTest }

    @Test
    fun quickActionsPanel_requestsFocusOnDisplay() {
        val viewModel = kosmos.avControlsPopupViewModelFactory.create()
        composeRule.setContent {
            TestContentScope {
                QuickActionsPanel(
                    viewModel = viewModel,
                    anchorBounds = null,
                    onBoundsChanged = {},
                    modifier = Modifier.testTag("QuickActionsPanel"),
                )
            }
        }
        composeRule.onNodeWithTag("QuickActionsPanel").assertIsFocused()
    }
}
