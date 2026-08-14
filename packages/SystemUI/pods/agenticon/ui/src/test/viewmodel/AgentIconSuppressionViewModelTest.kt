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

package com.android.systemui.agenticon.ui.viewmodel

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeAgentIconInteractor
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.display.data.repository.testDisplayId
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconSuppressionViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { realAgentIconSuppressionViewModel }

    @Before fun setUp() = kosmos.run { agentIconInteractor = fakeAgentIconInteractor }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun isAgentWhispering_flagEnabled_defaultDisplay_emitsTrueOnShortWhisper() = kosmos.runTest {
        val isWhispering by collectLastValue(underTest.isAgentWhispering)

        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)

        assertThat(isWhispering).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun isAgentWhispering_flagEnabled_defaultDisplay_emitsFalseOnOtherScenes() = kosmos.runTest {
        val isWhispering by collectLastValue(underTest.isAgentWhispering)

        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(isWhispering).isTrue()

        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        assertThat(isWhispering).isFalse()

        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Gone)
        assertThat(isWhispering).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun isAgentWhispering_flagEnabled_secondaryDisplay_alwaysEmitsFalse() = kosmos.runTest {
        testDisplayId = EXTERNAL_DISPLAY_ID
        val isWhispering by collectLastValue(underTest.isAgentWhispering)

        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)

        assertThat(isWhispering).isFalse()
    }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun isAgentWhispering_flagDisabled_defaultDisplay_alwaysEmitsFalse() = kosmos.runTest {
        val isWhispering by collectLastValue(underTest.isAgentWhispering)

        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)

        assertThat(isWhispering).isFalse()
    }

    private companion object {
        const val EXTERNAL_DISPLAY_ID = 1
    }
}
