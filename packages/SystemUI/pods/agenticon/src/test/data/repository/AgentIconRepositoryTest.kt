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

package com.android.systemui.agenticon.data.repository

import android.content.res.mainResources
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.R
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    @Test
    fun supportsClick_enabled() =
        kosmos.runTest {
            context.orCreateTestableResources.addOverride(
                R.bool.config_doesAgentTaskFeatureSupportLaunching,
                true,
            )
            assertThat(AgentIconRepository(mainResources).doesAgentIconSupportClicks).isTrue()
        }

    @Test
    fun supportsClick_disabled() =
        kosmos.runTest {
            context.orCreateTestableResources.addOverride(
                R.bool.config_doesAgentTaskFeatureSupportLaunching,
                false,
            )
            assertThat(AgentIconRepository(mainResources).doesAgentIconSupportClicks).isFalse()
        }
}
