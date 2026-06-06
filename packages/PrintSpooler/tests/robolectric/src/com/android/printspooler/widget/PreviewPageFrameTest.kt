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

package com.android.printspooler.widget

import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreviewPageFrameTest {

    private lateinit var context: Context
    private lateinit var previewPageFrame: PreviewPageFrame

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Initialize PreviewPageFrame. It requires AttributeSet, but we can pass null for testing
        previewPageFrame = PreviewPageFrame(context, null)
    }

    @Test
    fun testSetSelectedTrue_updatesStateDescriptionToChecked() {
        previewPageFrame.isSelected = true

        val resId = context.resources.getIdentifier("checked", "string", "android")
        val expectedDescription = context.getString(resId)
        assertThat(previewPageFrame.stateDescription).isEqualTo(expectedDescription)
    }

    @Test
    fun testSetSelectedFalse_updatesStateDescriptionToNotChecked() {
        previewPageFrame.isSelected = false

        val resId = context.resources.getIdentifier("not_checked", "string", "android")
        val expectedDescription = context.getString(resId)
        assertThat(previewPageFrame.stateDescription).isEqualTo(expectedDescription)
    }

    @Test
    fun testOnInitializeAccessibilityNodeInfo_setsCheckedCorrectly() {
        val nodeInfo = AccessibilityNodeInfo.obtain()

        // Case: Selected (Checked)
        previewPageFrame.isSelected = true
        previewPageFrame.onInitializeAccessibilityNodeInfo(nodeInfo)

        assertThat(nodeInfo.isSelected).isFalse()
        assertThat(nodeInfo.isCheckable).isTrue()
        assertThat(nodeInfo.isChecked).isTrue()

        // Case: Not Selected (Unchecked)
        previewPageFrame.isSelected = false
        previewPageFrame.onInitializeAccessibilityNodeInfo(nodeInfo)

        assertThat(nodeInfo.isSelected).isFalse()
        assertThat(nodeInfo.isCheckable).isTrue()
        assertThat(nodeInfo.isChecked).isFalse()
    }
}
