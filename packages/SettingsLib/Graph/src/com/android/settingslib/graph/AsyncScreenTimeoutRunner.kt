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
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * [ScreenTimeoutRunner] implementation using [ExecutorService] on a bounded thread pool. Provides
 * hard wall-clock timeout protection against uninterruptible CPU/Binder calls in production while
 * guarding against thread leakage and resource exhaustion.
 */
class AsyncScreenTimeoutRunner
@JvmOverloads
constructor(private val executor: ExecutorService = defaultExecutor) : ScreenTimeoutRunner {
    override suspend fun <T> runWithTimeout(
        timeout: Duration,
        block: suspend CoroutineScope.() -> T,
    ): ScreenTimeoutResult<T> =
        withContext(Dispatchers.IO) {
            var runningJob: Job? = null
            val future =
                try {
                    executor.submit<T> {
                        runBlocking {
                            runningJob = coroutineContext[Job]
                            block()
                        }
                    }
                } catch (e: RejectedExecutionException) {
                    Log.e(TAG, "Task rejected: thread pool saturated", e)
                    return@withContext ScreenTimeoutResult.Failure(e)
                }

            try {
                val value = future.get(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                ScreenTimeoutResult.Success(value)
            } catch (e: TimeoutException) {
                Log.e(TAG, "Screen execution timed out after ${timeout.inWholeMilliseconds}ms", e)
                runningJob?.cancel(CancellationException("Screen execution timed out", e))
                future.cancel(true)
                ScreenTimeoutResult.TimedOut
            } catch (e: ExecutionException) {
                Log.e(TAG, "Screen execution failed with exception: ${e.cause?.message}", e.cause)
                runningJob?.cancel()
                ScreenTimeoutResult.Failure(e.cause)
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error during screen execution", e)
                runningJob?.cancel()
                ScreenTimeoutResult.Failure(e)
            }
        }

    companion object {
        private const val TAG = "AsyncScreenTimeoutRunner"
        const val DEFAULT_MAX_PARALLELISM = 3

        /** Shared process-wide ExecutorService to prevent unmanaged thread pool leaks. */
        val defaultExecutor: ExecutorService by lazy {
            Executors.newFixedThreadPool(DEFAULT_MAX_PARALLELISM)
        }
    }
}
