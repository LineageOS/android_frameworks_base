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

package com.android.systemui.screenshot.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenshotViewModelTest : SysuiTestCase() {
    private val appearance = ActionButtonAppearance(null, "Label", "Description")
    private val onclick = {}

    @Test
    fun testAddAction() {
        val viewModel = ScreenshotViewModel()

        assertThat(viewModel.actions.value).isEmpty()

        var onClickCalled = false
        viewModel.addAction(appearance, true) { onClickCalled = true }

        assertThat(viewModel.actions.value).hasSize(1)

        val added = viewModel.actions.value[0]
        assertThat(added.appearance).isEqualTo(appearance)
        assertThat(added.showDuringEntrance).isTrue()

        // Verify click invokes onClick callback when not animating
        added.onClicked?.invoke()
        assertThat(onClickCalled).isTrue()
    }

    @Test
    fun testRemoveAction() {
        val viewModel = ScreenshotViewModel()
        val firstId = viewModel.addAction(ActionButtonAppearance(null, "", ""), false, {})
        var onClickCalled = false
        val secondId = viewModel.addAction(appearance, false) { onClickCalled = true }

        assertThat(viewModel.actions.value).hasSize(2)
        assertThat(firstId).isNotEqualTo(secondId)

        viewModel.removeAction(firstId)

        assertThat(viewModel.actions.value).hasSize(1)

        val remaining = viewModel.actions.value[0]
        assertThat(remaining.appearance).isEqualTo(appearance)
        assertThat(remaining.showDuringEntrance).isFalse()

        // Verify click invokes onClick callback when not animating
        remaining.onClicked?.invoke()
        assertThat(onClickCalled).isTrue()
    }

    @Test
    fun testUpdateActionLabel() {
        val viewModel = ScreenshotViewModel()
        var onClickCalled = false
        val id = viewModel.addAction(appearance, false) { onClickCalled = true }
        val otherLabel = "Other"

        viewModel.updateActionLabel(id, otherLabel)

        assertThat(viewModel.actions.value).hasSize(1)
        val updated = viewModel.actions.value[0]
        assertThat(updated.appearance.icon).isEqualTo(appearance.icon)
        assertThat(updated.appearance.label).isEqualTo(otherLabel)

        // Verify click invokes onClick callback when not animating
        updated.onClicked?.invoke()
        assertThat(onClickCalled).isTrue()
    }

    @Test
    fun testPendingAction() {
        val viewModel = ScreenshotViewModel()
        var actionRun = false
        val action = { actionRun = true }

        assertThat(viewModel.pendingAction.value).isNull()

        viewModel.setPendingAction(action)
        assertThat(viewModel.pendingAction.value).isEqualTo(action)

        viewModel.pendingAction.value?.invoke()
        assertThat(actionRun).isTrue()

        viewModel.reset()
        assertThat(viewModel.pendingAction.value).isNull()
    }

    @Test
    fun testActionClicksWrappedWithAnimationCheck() {
        val viewModel = ScreenshotViewModel()
        viewModel.setIsAnimating(true)

        var actionClicked = false
        viewModel.addAction(appearance, true) { actionClicked = true }

        val action = viewModel.actions.value[0]

        // Click is deferred because isAnimating is true
        action.onClicked?.invoke()
        assertThat(actionClicked).isFalse()
        assertThat(viewModel.pendingAction.value).isNotNull()

        // Trigger pending action directly to verify execution
        viewModel.pendingAction.value?.invoke()
        assertThat(actionClicked).isTrue()
    }

    @Test
    fun testPreviewActionClicksWrappedWithAnimationCheck() {
        val viewModel = ScreenshotViewModel()
        viewModel.setIsAnimating(true)

        var previewClicked = false
        val previewAction = PreviewAction("Desc") { previewClicked = true }
        viewModel.setPreviewAction(previewAction)

        val action = viewModel.previewAction.value
        assertThat(action).isNotNull()

        // Click is deferred because isAnimating is true
        action?.onClick?.invoke()
        assertThat(previewClicked).isFalse()
        assertThat(viewModel.pendingAction.value).isNotNull()

        // Trigger pending action directly to verify execution
        viewModel.pendingAction.value?.invoke()
        assertThat(previewClicked).isTrue()
    }

    companion object {
        init {
            waitUntilMockitoCanBeInitialized()
        }
    }
}
