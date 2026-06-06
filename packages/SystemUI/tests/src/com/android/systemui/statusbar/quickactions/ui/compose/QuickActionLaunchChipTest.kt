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
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.shared.model.LaunchChipContent
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class QuickActionLaunchChipTest : SysuiTestCase() {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun launchChip_hasResTagAndClickActionAndSemanticsOnSameNode() {
        val chipId = QuickActionChipId.AssistantIcon
        val contentDescriptionText = "Test Assistant"
        val chipContent =
            LaunchChipContent.IconOnly(
                Icon.Resource(resId = R.drawable.ic_assistant_icon, contentDescription = null)
            )

        composeRule.setContent {
            androidx.compose.foundation.layout.Box(modifier = Modifier.sysUiResTagContainer()) {
                QuickActionLaunchChip(
                    isSelected = false,
                    chipContent = chipContent,
                    chipId = chipId,
                    contentDescription = ContentDescription.Loaded(contentDescriptionText),
                    onClick = {},
                    isDarkProvider = { false },
                )
            }
        }

        val expectedTag = "com.android.systemui:id/${chipId.value}"

        // Find the node with the resource ID tag
        val node = composeRule.onNodeWithTag(expectedTag)

        // Verify it exists, has click action, and has content description
        node.assertExists()
        node.assertHasClickAction()
        node.assertContentDescriptionEquals(contentDescriptionText)
    }
}
