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

package com.android.systemui.kairos

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
fun kairosTest(timeout: Duration = 3.seconds, block: suspend TestScope.(KairosNetwork) -> Unit) =
    runTest(timeout = timeout) {
        val network = backgroundScope.launchKairosNetwork()
        runCurrent()
        block(network)
    }

fun TestScope.activateSpec(network: KairosNetwork, spec: BuildSpec<*>) =
    backgroundScope.launch { network.activateSpec(spec = spec) }

suspend fun <R> TestScope.activateSpecWithResult(network: KairosNetwork, spec: BuildSpec<R>): R =
    CompletableDeferred<R>().apply { activateSpec(network) { complete(spec.applySpec()) } }.await()
