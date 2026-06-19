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

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.FlagsParameterization
import androidx.compose.runtime.snapshotFlow
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.parameterizeSceneContainerFlag
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.media.controls.domain.pipeline.MediaDataManager
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.shared.model.MediaButton
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.media.remedia.data.repository.mediaRepository
import com.android.systemui.media.remedia.shared.flag.MediaControlsInComposeFlag
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.media.domain.interactor.mediaControlChipInteractor
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipStyle
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.junit.Before
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.MockitoAnnotations
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class MediaControlChipViewModelTest(flags: FlagsParameterization) : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val mediaControlChipInteractor by lazy { kosmos.mediaControlChipInteractor }
    private val Kosmos.underTest by
        Kosmos.Fixture { kosmos.mediaControlChipViewModelFactory.create() }
    @Captor lateinit var listener: ArgumentCaptor<MediaDataManager.Listener>

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return parameterizeSceneContainerFlag()
        }
    }

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        mediaControlChipInteractor.initialize()
        kosmos.underTest.activateIn(kosmos.testScope)
    }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Test
    fun chip_noActiveMedia_IsHidden() =
        kosmos.runTest {
            val chip = underTest.chip

            assertThat(chip).isInstanceOf(QuickActionChipModel.Hidden::class.java)
        }

    @Test
    fun chip_activeMedia_IsShown() =
        kosmos.runTest {
            val userMedia = MediaData(active = true, song = "test")
            updateMedia(userMedia)

            assertThat(underTest.chip).isInstanceOf(QuickActionChipModel.PopupChip::class.java)
        }

    @Test
    fun chip_visuallyIdenticalUpdates_doesNotEmitNewInstances() =
        kosmos.runTest {
            val emissions = mutableListOf<QuickActionChipModel>()
            testScope.backgroundScope.launch {
                snapshotFlow { underTest.chip }.collect { emissions.add(it) }
            }

            val testIcon = context.getDrawable(R.drawable.ic_music_note)!!

            // 1. Initial active media with a play/pause action
            val action1 =
                MediaAction(
                    icon = testIcon,
                    action = Runnable { /* play */ },
                    contentDescription = "Pause",
                    background = null,
                )
            val media1 =
                MediaData(
                    active = true,
                    song = "test",
                    app = "Spotify",
                    semanticActions = MediaButton(playOrPause = action1),
                )
            updateMedia(media1)

            // 2. Update with same metadata but different Runnable instance for action
            val action2 =
                MediaAction(
                    icon = testIcon,
                    action = Runnable { /* play */ },
                    contentDescription = "Pause",
                    background = null,
                )
            val media2 = media1.copy(semanticActions = MediaButton(playOrPause = action2))
            updateMedia(media2)

            // 3. Update again
            val action3 =
                MediaAction(
                    icon = testIcon,
                    action = Runnable { /* play */ },
                    contentDescription = "Pause",
                    background = null,
                )
            val media3 = media1.copy(semanticActions = MediaButton(playOrPause = action3))
            updateMedia(media3)

            // We expect:
            // 1. Hidden (initial)
            // 2. PopupChip (for media1)
            // If the bug is present, we will also get PopupChip for media2 and media3
            // because actions are not equal.
            val popupChipEmissions = emissions.filterIsInstance<QuickActionChipModel.PopupChip>()
            assertThat(popupChipEmissions.size).isEqualTo(1)
        }

    private fun updateMedia(mediaData: MediaData) {
        if (MediaControlsInComposeFlag.isEnabled) {
            kosmos.mediaRepository.addCurrentUserMediaEntry(mediaData)
        } else {
            mediaControlChipInteractor.updateMediaControlChipModelLegacy(mediaData)
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_UPDATED_MEDIA_CHIP)
    fun chip_activeMedia_hasCorrectStyle_flagEnabled() =
        kosmos.runTest {
            val userMedia = MediaData(active = true, song = "test_song")
            updateMedia(userMedia)

            val chip = underTest.chip
            assertThat(chip).isInstanceOf(QuickActionChipModel.PopupChip::class.java)
            val popupChip = chip as QuickActionChipModel.PopupChip
            assertThat(popupChip.style).isEqualTo(QuickActionChipStyle.DynamicHover)
        }

    @Test
    @DisableFlags(Flags.FLAG_UPDATED_MEDIA_CHIP)
    fun chip_activeMedia_hasCorrectStyle_flagDisabled() =
        kosmos.runTest {
            val userMedia = MediaData(active = true, song = "test_song")
            updateMedia(userMedia)

            val chip = underTest.chip
            assertThat(chip).isInstanceOf(QuickActionChipModel.PopupChip::class.java)
            val popupChip = chip as QuickActionChipModel.PopupChip
            assertThat(popupChip.style).isEqualTo(QuickActionChipStyle.Default)
        }

    @Test
    @EnableFlags(Flags.FLAG_UPDATED_MEDIA_CHIP)
    fun chip_activeMedia_hasCorrectIcons() =
        kosmos.runTest {
            val userMedia = MediaData(active = true, song = "test_song")
            updateMedia(userMedia)

            val chip = underTest.chip as QuickActionChipModel.PopupChip
            assertThat(chip.icons).isNotEmpty()
            assertThat(chip.hoverIcons).isNotEmpty()
        }
}
