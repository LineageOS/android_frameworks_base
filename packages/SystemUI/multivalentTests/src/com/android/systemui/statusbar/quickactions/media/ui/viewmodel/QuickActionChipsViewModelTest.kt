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

package com.android.systemui.statusbar.quickactions.media.ui.viewmodel

import android.graphics.RectF
import android.platform.test.annotations.EnableFlags
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.media.remedia.data.repository.mediaRepository
import com.android.systemui.media.remedia.shared.flag.MediaControlsInComposeFlag
import com.android.systemui.shade.data.repository.fakeShadeDisplaysRepository
import com.android.systemui.statusbar.quickactions.StatusBarQuickActionChips
import com.android.systemui.statusbar.quickactions.media.domain.interactor.mediaControlChipInteractor
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.ui.viewmodel.QuickActionChipsViewModel
import com.android.systemui.statusbar.quickactions.ui.viewmodel.quickActionChipsViewModelFactory
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertIs
import kotlinx.coroutines.delay
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@EnableFlags(StatusBarQuickActionChips.FLAG_NAME)
@RunWith(AndroidJUnit4::class)
class QuickActionChipsViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private lateinit var underTest: QuickActionChipsViewModel

    @Before
    fun setUp() {
        kosmos.mediaControlChipInteractor.initialize()
        underTest = kosmos.quickActionChipsViewModelFactory.create(Display.DEFAULT_DISPLAY)
        underTest.activateIn(kosmos.testScope)
    }

    @Test
    fun shownPopupChips_allHidden_empty() = kosmos.runTest {
        val shownPopupChips = underTest.shownQuickActionChips
        assertThat(shownPopupChips).isEmpty()
    }

    @Test
    fun shownPopupChips_activeMedia_restHidden_mediaControlChipShown() = kosmos.runTest {
        val userMedia = MediaData(active = true, song = "test")

        updateMedia(userMedia)

        assertThat(underTest.shownQuickActionChips).hasSize(1)
        assertThat(underTest.shownQuickActionChips.first().chipId)
            .isEqualTo(QuickActionChipId.MediaControl)
    }

    @Test
    fun shownPopupChips_activeMediaOnLockscreen_mediaControlChipHidden() = kosmos.runTest {
        val userMedia = MediaData(active = true, song = "test")
        updateMedia(userMedia)

        assertThat(underTest.shownQuickActionChips).hasSize(1)

        kosmos.fakeKeyguardRepository.setKeyguardShowing(true)

        assertThat(underTest.shownQuickActionChips).isEmpty()

        kosmos.fakeKeyguardRepository.setKeyguardShowing(false)

        assertThat(underTest.shownQuickActionChips).hasSize(1)
    }

    @Test
    fun shownPopupChips_mediaChipToggled_popupShown() = kosmos.runTest {
        val userMedia = MediaData(active = true, song = "test")

        updateMedia(userMedia)

        assertThat(underTest.shownQuickActionChips).hasSize(1)
        val mediaChip =
            assertIs<QuickActionChipModel.PopupChip>(underTest.shownQuickActionChips.first())
        assertThat(mediaChip.isPopupShown).isFalse()

        mediaChip.togglePopup.invoke(RectF())
        val updatedChip =
            assertIs<QuickActionChipModel.PopupChip>(underTest.shownQuickActionChips.first())
        assertThat(updatedChip.isPopupShown).isTrue()
    }

    @Test
    fun isPopupShown_chipHiddenThenReshown_popupHidden() = kosmos.runTest {
        val userMedia = MediaData(active = true, song = "test")
        updateMedia(userMedia)

        assertThat(underTest.shownQuickActionChips).hasSize(1)
        var mediaChip =
            assertIs<QuickActionChipModel.PopupChip>(underTest.shownQuickActionChips.first())
        assertThat(mediaChip.isPopupShown).isFalse()

        mediaChip.togglePopup.invoke(RectF())

        val shownChip =
            assertIs<QuickActionChipModel.PopupChip>(underTest.shownQuickActionChips.first())
        assertThat(shownChip.isPopupShown).isTrue()

        // Update the media to hide the chip while the popup is still showing.
        val noMedia = MediaData(active = false, song = "")
        updateMedia(noMedia)

        // Wait for debounce delay
        delay(1001)

        assertThat(underTest.shownQuickActionChips).hasSize(0)

        updateMedia(userMedia)

        assertThat(underTest.shownQuickActionChips).hasSize(1)
        mediaChip =
            assertIs<QuickActionChipModel.PopupChip>(underTest.shownQuickActionChips.first())
        assertThat(mediaChip.isPopupShown).isFalse()
    }

    @Test
    fun isPopupShown_shadeWindowNotOnThisDisplay_popupNotShown() = kosmos.runTest {
        val userMedia = MediaData(active = true, song = "test")
        updateMedia(userMedia)

        assertThat(underTest.shownQuickActionChips).hasSize(1)
        var mediaChip =
            assertIs<QuickActionChipModel.PopupChip>(underTest.shownQuickActionChips.first())

        mediaChip.togglePopup.invoke(RectF())

        var shownChip =
            assertIs<QuickActionChipModel.PopupChip>(underTest.shownQuickActionChips.first())
        assertThat(shownChip.isPopupShown).isTrue()

        // Move the shade to a different display. The popup should no longer be shown here.
        fakeShadeDisplaysRepository.setPendingDisplayId(Display.DEFAULT_DISPLAY + 1)

        shownChip =
            assertIs<QuickActionChipModel.PopupChip>(underTest.shownQuickActionChips.first())
        assertThat(shownChip.isPopupShown).isFalse()

        // Move the shade back to this display. The popup should be shown again.
        fakeShadeDisplaysRepository.setPendingDisplayId(Display.DEFAULT_DISPLAY)

        shownChip =
            assertIs<QuickActionChipModel.PopupChip>(underTest.shownQuickActionChips.first())
        assertThat(shownChip.isPopupShown).isTrue()
    }

    private fun Kosmos.updateMedia(mediaData: MediaData) {
        if (MediaControlsInComposeFlag.isEnabled) {
            mediaRepository.addCurrentUserMediaEntry(mediaData)
        } else {
            mediaControlChipInteractor.updateMediaControlChipModelLegacy(mediaData)
        }
    }
}
