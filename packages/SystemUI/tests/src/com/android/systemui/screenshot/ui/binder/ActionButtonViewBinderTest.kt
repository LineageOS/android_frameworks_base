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

package com.android.systemui.screenshot.ui.binder

import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.android.systemui.screenshot.ui.viewmodel.ActionButtonAppearance
import com.android.systemui.screenshot.ui.viewmodel.ActionButtonViewModel
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ActionButtonViewBinderTest : SysuiTestCase() {
    private lateinit var binder: ActionButtonViewBinder
    private lateinit var view: View

    @Before
    fun setUp() {
        binder = ActionButtonViewBinder()
        view = LayoutInflater.from(mContext).inflate(R.layout.shelf_action_chip, null)
    }

    @Test
    fun testBind_setsButtonRole() {
        val viewModel =
            ActionButtonViewModel(
                appearance =
                    ActionButtonAppearance(
                        icon = null,
                        label = "Test",
                        description = "Test Description",
                    ),
                id = 1,
                visible = true,
                showDuringEntrance = true,
                onClicked = {},
            )

        binder.bind(view, viewModel)

        val nodeInfo = AccessibilityNodeInfoCompat.obtain()
        ViewCompat.onInitializeAccessibilityNodeInfo(view, nodeInfo)
        assertThat(nodeInfo.className).isEqualTo(Button::class.java.name)
    }
}
