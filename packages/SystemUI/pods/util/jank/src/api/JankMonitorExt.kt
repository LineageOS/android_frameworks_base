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

package com.android.systemui.util.jank

import android.view.View
import com.android.internal.jank.InteractionJankMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Traces jank for a suspend block.
 *
 * @param endOnCancellation If true, the jank trace will be ended (recorded) if the coroutine is
 *   cancelled. If false (default), the trace will be cancelled (discarded) upon cancellation.
 */
suspend inline fun InteractionJankMonitor.traceJank(
    cuj: Int,
    view: View,
    timeoutMs: Long,
    tag: String? = null,
    endOnCancellation: Boolean = false,
    crossinline block: suspend () -> Unit,
) {
    val builder =
        InteractionJankMonitor.Configuration.Builder.withView(cuj, view).setTimeout(timeoutMs)
    if (tag != null) {
        builder.setTag(tag)
    }
    begin(builder)
    var success = false
    try {
        block()
        success = true
    } catch (e: CancellationException) {
        if (endOnCancellation) {
            success = true
        }
        throw e
    } finally {
        if (success) {
            end(cuj)
        } else {
            cancel(cuj)
        }
    }
}

/** Launches a coroutine that traces jank for the given [block]. */
fun CoroutineScope.launchWithJankTrace(
    cuj: Int,
    view: View,
    timeoutMs: Long,
    tag: String? = null,
    endOnCancellation: Boolean = false,
    block: suspend () -> Unit,
): Job = launch {
    InteractionJankMonitor.getInstance()
        .traceJank(cuj, view, timeoutMs, tag, endOnCancellation, block)
}
