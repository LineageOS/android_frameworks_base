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

package com.android.settingslib.graph

import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoroutineScreenTimeoutRunnerTest {

    private lateinit var runner: CoroutineScreenTimeoutRunner

    @Before
    fun setUp() {
        runner = CoroutineScreenTimeoutRunner()
    }

    @Test
    fun runWithTimeout_completesWithinTimeout_returnsSuccess() = runBlocking {
        val result = runner.runWithTimeout(1.seconds) { "result_data" }

        assertThat(result).isInstanceOf(ScreenTimeoutResult.Success::class.java)
        assertThat((result as ScreenTimeoutResult.Success).value).isEqualTo("result_data")
    }

    @Test
    fun runWithTimeout_exceedsTimeout_returnsTimedOut() = runBlocking {
        val result =
            runner.runWithTimeout(50.milliseconds) {
                delay(500)
                "too_late"
            }

        assertThat(result).isEqualTo(ScreenTimeoutResult.TimedOut)
    }

    @Test
    fun runWithTimeout_blockThrowsException_returnsFailure() = runBlocking {
        val exception = IllegalStateException("Test exception")
        val result = runner.runWithTimeout<String>(1.seconds) { throw exception }

        assertThat(result).isInstanceOf(ScreenTimeoutResult.Failure::class.java)
        assertThat((result as ScreenTimeoutResult.Failure).cause)
            .hasMessageThat()
            .contains("Test exception")
    }

    @Test
    fun runWithTimeout_returnsNullValue_returnsSuccessWithNull() = runBlocking {
        val result = runner.runWithTimeout<String?>(1.seconds) { null }

        assertThat(result).isInstanceOf(ScreenTimeoutResult.Success::class.java)
        assertThat((result as ScreenTimeoutResult.Success).value).isNull()
    }
}
