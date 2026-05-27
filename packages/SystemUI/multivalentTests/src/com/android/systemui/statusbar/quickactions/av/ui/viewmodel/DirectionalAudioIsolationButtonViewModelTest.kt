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

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor.Companion.DESKTOP_EFFECTS_DIRECTIONAL_AUDIO_ISOLATION_KEY
import com.android.systemui.testKosmosNew
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DirectionalAudioIsolationButtonViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val Kosmos.underTest by
        Kosmos.Fixture {
            val res = directionalAudioIsolationButtonViewModelFactory.create()
            res.activateIn(testScope)
            res
        }

    @Before
    fun setUp() {
        kosmos.fakeSettings.userId = 0
    }

    @Test
    fun title() =
        kosmos.runTest {
            assertThat(underTest.state.mainTitle)
                .isEqualTo(com.android.systemui.res.R.string.av_directional_audio_isolation)
        }

    @Test
    fun initialState_directionalAudioIsolationDisabled() =
        kosmos.runTest {
            assertThat(underTest.state.isEnabled).isFalse()
            assertThat(underTest.state.image)
                .isEqualTo(com.android.systemui.res.R.drawable.ic_frame_person_mic)
        }

    @Test
    fun directionalAudioIsolationEnabled_stateEnabled() =
        kosmos.runTest {
            kosmos.fakeSettings.putBool(DESKTOP_EFFECTS_DIRECTIONAL_AUDIO_ISOLATION_KEY, true)
            assertThat(underTest.state.isEnabled).isTrue()
        }

    @Test
    fun onClick_togglesDirectionalAudioIsolation() =
        kosmos.runTest {
            assertThat(underTest.state.isEnabled).isFalse()

            underTest.onClick()
            assertThat(kosmos.fakeSettings.getBool(DESKTOP_EFFECTS_DIRECTIONAL_AUDIO_ISOLATION_KEY))
                .isTrue()
            assertThat(underTest.state.isEnabled).isTrue()

            underTest.onClick()
            assertThat(kosmos.fakeSettings.getBool(DESKTOP_EFFECTS_DIRECTIONAL_AUDIO_ISOLATION_KEY))
                .isFalse()
            assertThat(underTest.state.isEnabled).isFalse()
        }
}
