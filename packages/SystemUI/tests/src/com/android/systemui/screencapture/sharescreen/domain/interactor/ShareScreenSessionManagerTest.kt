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

package com.android.systemui.screencapture.sharescreen.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ShareScreenSessionManagerTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest = kosmos.shareScreenSessionManager

    @Test
    fun createSession_generatesUniqueIdAndUpdatesActiveSessionId() =
        kosmos.runTest {
            val activeSessionId by collectLastValue(underTest.activeSessionId)

            val sessionId = underTest.createSession()

            assertThat(sessionId).isNotNull()
            assertThat(activeSessionId).isEqualTo(sessionId)
        }

    @Test
    fun createSession_consecutiveCallsGenerateDifferentIds() =
        kosmos.runTest {
            val activeSessionId by collectLastValue(underTest.activeSessionId)

            val firstSessionId = underTest.createSession()
            val secondSessionId = underTest.createSession()

            assertThat(firstSessionId).isNotEqualTo(secondSessionId)
            assertThat(activeSessionId).isEqualTo(secondSessionId)
        }

    @Test
    fun endSession_withMatchingId_clearsActiveSessionId() =
        kosmos.runTest {
            val activeSessionId by collectLastValue(underTest.activeSessionId)

            val sessionId = underTest.createSession()
            assertThat(activeSessionId).isEqualTo(sessionId)

            underTest.endSession(sessionId)

            assertThat(activeSessionId).isNull()
        }

    @Test
    fun endSession_withMismatchedId_doesNotClearActiveSessionId() =
        kosmos.runTest {
            val activeSessionId by collectLastValue(underTest.activeSessionId)

            val sessionId = underTest.createSession()
            assertThat(activeSessionId).isEqualTo(sessionId)

            val mismatchedId = sessionId + 100
            underTest.endSession(mismatchedId)

            assertThat(activeSessionId).isEqualTo(sessionId)
        }
}
