/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.systemui.util.concurrency

import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** A sub-class of [Executor] that allows Runnables to be delayed and/or cancelled. */
interface DelayableExecutor : Executor {
    /**
     * Execute supplied Runnable on the Executors thread after a specified delay.
     *
     * See [android.os.Handler.postDelayed].
     *
     * @return A Runnable that, when run, removes the supplied argument from the Executor queue.
     */
    fun executeDelayed(r: Runnable, delayMillis: Long): Runnable {
        return executeDelayed(r, delayMillis, TimeUnit.MILLISECONDS)
    }

    /**
     * Execute supplied Runnable on the Executors thread after a specified delay.
     *
     * See [android.os.Handler.postDelayed].
     *
     * @return A Runnable that, when run, removes the supplied argument from the Executor queue.
     */
    fun executeDelayed(r: Runnable, delay: Long, unit: TimeUnit): Runnable

    /**
     * Execute supplied Runnable on the Executors thread at a specified uptime.
     *
     * See [android.os.Handler.postAtTime].
     *
     * @return A Runnable that, when run, removes the supplied argument from the Executor queue.
     */
    fun executeAtTime(r: Runnable, uptime: Long): Runnable {
        return executeAtTime(r, uptime, TimeUnit.MILLISECONDS)
    }

    /**
     * Execute supplied Runnable on the Executors thread at a specified uptime.
     *
     * See [android.os.Handler.postAtTime].
     *
     * @return A Runnable that, when run, removes the supplied argument from the Executor queue.
     */
    fun executeAtTime(r: Runnable, uptimeMillis: Long, unit: TimeUnit): Runnable
}
