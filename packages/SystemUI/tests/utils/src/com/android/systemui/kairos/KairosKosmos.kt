/*
 * Copyright (C) 2024 The Android Open Source Project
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

import com.android.systemui.KairosActivatable
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.defaultTestTimeout
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

val Kosmos.kairos: KairosNetwork by Fixture { applicationCoroutineScope.launchKairosNetwork() }

fun Kosmos.activateKairosActivatable(activatable: KairosActivatable) {
    applicationCoroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
        kairos.activateSpec { activatable.run { activate() } }
    }
}

fun <T : KairosActivatable> ActivatedKairosFixture(block: Kosmos.() -> T) = Fixture {
    block().also { activateKairosActivatable(it) }
}

fun Kosmos.runKairosTest(
    timeout: Duration? = defaultTestTimeout,
    block: suspend KairosTestScope.() -> Unit,
) = runTest(timeout) { KairosTestScopeImpl(this, testScope, kairos).block() }

interface KairosTestScope : Kosmos {
    fun <T> State<T>.collectLastValue(): KairosValue<T?>

    suspend fun <T> State<T>.sample(): T

    fun <T : KairosActivatable> T.activated(): T
}

private class KairosTestScopeImpl(
    kosmos: Kosmos,
    val testScope: TestScope,
    val kairos: KairosNetwork,
) : KairosTestScope, Kosmos by kosmos {
    override fun <T> State<T>.collectLastValue(): KairosValue<T?> =
        testScope.collectLastValue(this@collectLastValue, kairos)

    override suspend fun <T> State<T>.sample(): T = kairos.transact { sample() }

    override fun <T : KairosActivatable> T.activated(): T =
        this.also { activateKairosActivatable(it) }
}
