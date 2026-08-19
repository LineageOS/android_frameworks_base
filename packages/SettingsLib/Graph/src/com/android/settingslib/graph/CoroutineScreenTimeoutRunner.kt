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

import android.util.Log
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * [ScreenTimeoutRunner] implementation using coroutine-native [withTimeout]. Preserves thread-local
 * context for Robolectric host unit tests.
 */
class CoroutineScreenTimeoutRunner : ScreenTimeoutRunner {
    override suspend fun <T> runWithTimeout(
        timeout: Duration,
        block: suspend CoroutineScope.() -> T,
    ): ScreenTimeoutResult<T> =
        try {
            val value = withTimeout(timeout) { block() }
            ScreenTimeoutResult.Success(value)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Screen execution timed out after ${timeout.inWholeMilliseconds}ms", e)
            ScreenTimeoutResult.TimedOut
        } catch (e: Exception) {
            Log.e(TAG, "Screen execution failed with exception: ${e.message}", e)
            ScreenTimeoutResult.Failure(e)
        }

    companion object {
        private const val TAG = "CoroutineScreenTimeoutRunner"
    }
}
