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

package com.android.systemui.statusbar.quickactions.av.ui.viewmodel

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DESKTOP_AV_CONTROLS_BEAMFORMING
import com.android.systemui.Flags.FLAG_DESKTOP_AV_CONTROLS_STUDIO_MIC_DRILL_IN
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.statusbar.quickactions.av.data.repository.fakeVideoChatRepository
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor.Companion.DESKTOP_EFFECTS_DIRECTIONAL_AUDIO_ISOLATION_KEY
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor.Companion.DESKTOP_EFFECTS_NOISE_CANCELLATION_KEY
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor.Companion.DESKTOP_EFFECTS_STUDIO_QUALITY_MIC_KEY
import com.android.systemui.statusbar.quickactions.av.shared.model.AvCapabilityFeature
import com.android.systemui.testKosmosNew
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class StudioMicButtonViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val Kosmos.underTest by
        Kosmos.Fixture {
            val res = studioMicButtonViewModelFactory.create(setCurrentPage = { currentPage = it })
            res.activateIn(testScope)
            res
        }
    private var currentPage = PageType.MAIN

    @Before
    fun setUp() {
        kosmos.fakeSettings.userId = 0
    }

    @Test
    fun initialState_disabled() =
        kosmos.runTest {
            assertThat(underTest.state.isEnabled).isFalse()
            assertThat(underTest.state.image)
                .isEqualTo(com.android.systemui.res.R.drawable.gs_mic_detect_auto)
            assertThat(underTest.state.mainTitle)
                .isEqualTo(com.android.systemui.res.R.string.av_studio_mic)
            assertThat(underTest.state.subTitle)
                .isEqualTo(com.android.systemui.res.R.string.av_studio_look_effects)
            assertThat(underTest.state.subTitleArg).isEqualTo(0)
        }

    @Test
    @EnableFlags(FLAG_DESKTOP_AV_CONTROLS_STUDIO_MIC_DRILL_IN)
    fun noiseCancellationEnabled_drillInFlag() =
        kosmos.runTest {
            kosmos.fakeSettings.putBool(DESKTOP_EFFECTS_NOISE_CANCELLATION_KEY, true)
            assertThat(underTest.state.isEnabled).isTrue()
            assertThat(underTest.state.subTitle)
                .isEqualTo(com.android.systemui.res.R.string.av_noise_cancellation)
            assertThat(underTest.state.subTitleArg).isNull()
        }

    @Test
    @EnableFlags(FLAG_DESKTOP_AV_CONTROLS_STUDIO_MIC_DRILL_IN)
    fun studioQualityMicEnabled_drillInFlag() =
        kosmos.runTest {
            kosmos.fakeSettings.putBool(DESKTOP_EFFECTS_STUDIO_QUALITY_MIC_KEY, true)
            assertThat(underTest.state.isEnabled).isTrue()
            assertThat(underTest.state.subTitle)
                .isEqualTo(com.android.systemui.res.R.string.av_studio_quality_mic)
            assertThat(underTest.state.subTitleArg).isNull()
        }

    @Test
    @EnableFlags(FLAG_DESKTOP_AV_CONTROLS_STUDIO_MIC_DRILL_IN, FLAG_DESKTOP_AV_CONTROLS_BEAMFORMING)
    fun directionalAudioIsolationEnabled_drillInFlag() =
        kosmos.runTest {
            kosmos.fakeVideoChatRepository.setCapabilities(setOf(AvCapabilityFeature.BEAMFORMING))
            kosmos.fakeSettings.putBool(DESKTOP_EFFECTS_DIRECTIONAL_AUDIO_ISOLATION_KEY, true)
            assertThat(underTest.state.isEnabled).isTrue()
            assertThat(underTest.state.subTitle)
                .isEqualTo(com.android.systemui.res.R.string.av_directional_audio_isolation)
            assertThat(underTest.state.subTitleArg).isNull()
        }

    @Test
    @EnableFlags(FLAG_DESKTOP_AV_CONTROLS_STUDIO_MIC_DRILL_IN)
    fun multipleEnabled_drillInFlag() =
        kosmos.runTest {
            kosmos.fakeSettings.putBool(DESKTOP_EFFECTS_NOISE_CANCELLATION_KEY, true)
            kosmos.fakeSettings.putBool(DESKTOP_EFFECTS_STUDIO_QUALITY_MIC_KEY, true)
            assertThat(underTest.state.isEnabled).isTrue()
            assertThat(underTest.state.subTitle)
                .isEqualTo(com.android.systemui.res.R.string.av_studio_look_effects)
            assertThat(underTest.state.subTitleArg).isEqualTo(2)
        }

    @Test
    fun onClick_setsPageToStudioMic() =
        kosmos.runTest {
            underTest.onClick()
            assertThat(currentPage).isEqualTo(PageType.STUDIO_MIC)
        }
}
