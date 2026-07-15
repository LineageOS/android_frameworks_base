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

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentEgressInteractor
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.defaultAgentIcon
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.domain.interactor.enableAgentIconSetting
import com.android.systemui.agenticon.domain.interactor.iconSceneInteractor
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AppEgressModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(StatusBarAgentIcon.FLAG_NAME)
class IconSceneViewModelImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { iconSceneViewModelImpl }

    @Test
    fun nullIcon_noEgress_noEgressShowing() = kosmos.runTest {
        enableAgentIconSetting()
        runCurrent()
        assertThat(iconSceneInteractor.icon).isNull()
        assertThat(agentEgressInteractor.egress).isEqualTo(AppEgressModel.None)

        assertThat(underTest.isEgressShowing).isFalse()
    }

    @Test
    fun nonNullIcon_noEgress_noEgressShowing() = kosmos.runTest {
        enableAgentIconSetting()
        runCurrent()
        agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        runCurrent()
        assertThat(agentEgressInteractor.egress).isEqualTo(AppEgressModel.None)

        assertThat(underTest.isEgressShowing).isFalse()
    }

    @Test
    fun nullIcon_egress_noEgressShowing() = kosmos.runTest {
        enableAgentIconSetting()
        runCurrent()
        assertThat(iconSceneInteractor.icon).isNull()
        agentEgressInteractor.notePccEgressFromApp(AppEgressModel.Egress(PKG, USER_ID))

        assertThat(underTest.isEgressShowing).isFalse()
    }

    @Test
    fun nonNullIcon_egressWithNullPackage_egressShowing() = kosmos.runTest {
        enableAgentIconSetting()
        runCurrent()
        agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        runCurrent()
        agentEgressInteractor.notePccEgressFromApp(AppEgressModel.Egress(null, USER_ID))

        assertThat(underTest.isEgressShowing).isTrue()
    }

    @Test
    fun nonNullIcon_egressMatchesIconPackage_egress() = kosmos.runTest {
        enableAgentIconSetting()
        runCurrent()
        agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        runCurrent()
        agentEgressInteractor.notePccEgressFromApp(
            AppEgressModel.Egress(defaultAgentIcon.appPackageName, USER_ID)
        )

        assertThat(underTest.isEgressShowing).isTrue()
    }

    @Test
    fun nonNullIcon_egressDoesntMatchIconPackage_noEgress() = kosmos.runTest {
        enableAgentIconSetting()
        runCurrent()
        agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        runCurrent()
        agentEgressInteractor.notePccEgressFromApp(AppEgressModel.Egress(PKG, USER_ID))

        assertThat(underTest.isEgressShowing).isFalse()
    }

    private companion object {
        const val USER_ID = 0
        const val PKG = "pkg"
    }
}
