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

package com.android.systemui.contextualcursor.ui.viewmodel

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.hardware.input.Flags.FLAG_ENABLE_CONTEXTUAL_CURSOR_DESKTOP_ENTRYPOINTS
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.contextualcursor.domain.interactor.ContextualCursorInteractor
import com.android.systemui.contextualcursor.domain.interactor.ContextualCursorInteractor.EntryPointType
import com.android.systemui.contextualcursor.domain.interactor.ContextualCursorInteractor.StatusIconState
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.quickactions.shared.model.LaunchChipContent
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import kotlin.test.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ContextualCursorChipViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val fakeInteractor = FakeContextualCursorInteractor()

    private val underTest by lazy {
        ContextualCursorChipViewModel(
            optionalContextualCursorInteractor = Optional.of(fakeInteractor)
        )
    }

    @Test
    @EnableFlags(FLAG_ENABLE_CONTEXTUAL_CURSOR_DESKTOP_ENTRYPOINTS)
    fun chip_interactorAbsent_isHidden() =
        kosmos.runTest {
            val underTestAbsent =
                ContextualCursorChipViewModel(optionalContextualCursorInteractor = Optional.empty())

            assertThat(underTestAbsent.chip)
                .isEqualTo(QuickActionChipModel.Hidden(QuickActionChipId.ContextualCursor))
        }

    @Test
    @EnableFlags(FLAG_ENABLE_CONTEXTUAL_CURSOR_DESKTOP_ENTRYPOINTS)
    fun chip_interactorPresent_statusIconNull_isHidden() =
        kosmos.runTest {
            fakeInteractor.statusIcon = null

            assertThat(underTest.chip)
                .isEqualTo(QuickActionChipModel.Hidden(QuickActionChipId.ContextualCursor))
        }

    @Test
    @EnableFlags(FLAG_ENABLE_CONTEXTUAL_CURSOR_DESKTOP_ENTRYPOINTS)
    fun chip_interactorPresent_statusIconNonNull_isLaunchChip() =
        kosmos.runTest {
            val icon = Icon.Resource(resId = 123, contentDescription = null)
            fakeInteractor.statusIcon =
                StatusIconState(
                    isSelected = false,
                    icon = icon,
                    contentDescription = ContentDescription.Loaded("Test"),
                )

            val chip = underTest.chip as QuickActionChipModel.LaunchChip
            assertThat(chip.chipId).isEqualTo(QuickActionChipId.ContextualCursor)
            assertThat(chip.chipContent).isEqualTo(LaunchChipContent.IconOnly(icon))
            assertThat(chip.isSelected).isFalse()
        }

    @Test
    @EnableFlags(FLAG_ENABLE_CONTEXTUAL_CURSOR_DESKTOP_ENTRYPOINTS)
    fun chip_click_callsOnUserTrigger() =
        kosmos.runTest {
            val icon = Icon.Resource(resId = 123, contentDescription = null)
            fakeInteractor.statusIcon =
                StatusIconState(
                    isSelected = false,
                    icon = icon,
                    contentDescription = ContentDescription.Loaded("Test"),
                )
            val chip = underTest.chip as QuickActionChipModel.LaunchChip

            chip.onClick(null)

            assertThat(fakeInteractor.userTriggerCalled).isTrue()
            assertThat(fakeInteractor.triggeredEntryPoint).isEqualTo(EntryPointType.STATUS_BAR_ICON)
            assertThat(fakeInteractor.triggeredDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
            assertThat(fakeInteractor.triggeredX).isEqualTo(0f)
            assertThat(fakeInteractor.triggeredY).isEqualTo(0f)
        }

    @Test
    @DisableFlags(FLAG_ENABLE_CONTEXTUAL_CURSOR_DESKTOP_ENTRYPOINTS)
    fun chip_flagDisabled_isHidden() =
        kosmos.runTest {
            val icon = Icon.Resource(resId = 123, contentDescription = null)
            fakeInteractor.statusIcon =
                StatusIconState(
                    isSelected = false,
                    icon = icon,
                    contentDescription = ContentDescription.Loaded("Test"),
                )

            assertThat(underTest.chip)
                .isEqualTo(QuickActionChipModel.Hidden(QuickActionChipId.ContextualCursor))
        }

    class FakeContextualCursorInteractor : ContextualCursorInteractor {
        override var statusIcon: StatusIconState? by mutableStateOf(null)

        var userTriggerCalled = false
        var triggeredEntryPoint: EntryPointType? = null
        var triggeredDisplayId: Int? = null
        var triggeredX: Float = 0f
        var triggeredY: Float = 0f

        override fun onUserTrigger(entryPoint: EntryPointType, displayId: Int, x: Float, y: Float) {
            userTriggerCalled = true
            triggeredEntryPoint = entryPoint
            triggeredDisplayId = displayId
            triggeredX = x
            triggeredY = y
        }
    }
}
