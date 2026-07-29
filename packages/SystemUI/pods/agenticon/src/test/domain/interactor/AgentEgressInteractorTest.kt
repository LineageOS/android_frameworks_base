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

package com.android.systemui.agenticon.domain.interactor

import android.os.UserHandle
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AppEgressModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentEgressInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { agentEgressInteractor }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun egressNoted_setInRepo_5seconds() = kosmos.runTest {
        enableAgentIconSetting()
        val userId = selectedUserInteractor.getSelectedUserId()
        val egress = AppEgressModel.Egress(PACKAGE, userId)

        underTest.notePccEgressFromApp(egress)

        assertThat(underTest.egress).isEqualTo(egress)

        advanceTimeBy(5.seconds)
        runCurrent()

        assertThat(underTest.egress).isEqualTo(AppEgressModel.None)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun egressNoted_newEgressInterrupts_timerReset() = kosmos.runTest {
        enableAgentIconSetting()
        val userId = selectedUserInteractor.getSelectedUserId()
        val egress = AppEgressModel.Egress(PACKAGE, userId)

        underTest.notePccEgressFromApp(egress)

        assertThat(underTest.egress).isEqualTo(egress)

        advanceTimeBy(2.seconds)
        runCurrent()

        underTest.notePccEgressFromApp(egress)
        assertThat(underTest.egress).isEqualTo(egress)

        // WHEN time goes beyond the original 5s
        advanceTimeBy(4.seconds)
        runCurrent()
        // THEN there's still egress
        assertThat(underTest.egress).isEqualTo(egress)

        // AND WHEN time goes to the end of the 5 seconds after the second event
        advanceTimeBy(1.seconds)
        runCurrent()
        // THEN the egress is cleared
        assertThat(underTest.egress).isEqualTo(AppEgressModel.None)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun egressRequestedForWrongUser_nothingHappens() = kosmos.runTest {
        enableAgentIconSetting()
        val userId = selectedUserInteractor.getSelectedUserId() + 1
        val egress = AppEgressModel.Egress(PACKAGE, userId)
        underTest.notePccEgressFromApp(egress)

        assertThat(underTest.egress).isEqualTo(AppEgressModel.None)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun egressRequestedForNullUser_egress() = kosmos.runTest {
        enableAgentIconSetting()
        val userId = UserHandle.USER_NULL
        val egress = AppEgressModel.Egress(PACKAGE, userId)
        underTest.notePccEgressFromApp(egress)

        assertThat(underTest.egress).isEqualTo(egress)
    }

    private companion object {
        const val PACKAGE = "pkg"
    }
}
