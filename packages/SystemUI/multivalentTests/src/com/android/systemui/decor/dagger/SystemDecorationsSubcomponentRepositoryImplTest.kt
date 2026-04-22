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

package com.android.systemui.decor.dagger

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.app.displaylib.DisplayInstanceLifecycleManager
import com.android.app.displaylib.PerDisplayInstanceProvider
import com.android.app.displaylib.PerDisplayInstanceRepositoryImpl
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.data.repository.PerDisplayRepoDumpHelper
import com.android.systemui.dump.realDumpManager
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@RunWith(AndroidJUnit4::class)
@SmallTest
class SystemDecorationsSubcomponentRepositoryImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val repoDumpHelper = PerDisplayRepoDumpHelper(kosmos.realDumpManager)

    private val displayId = 123
    private val perDisplayInstanceRepo =
        mock<PerDisplayInstanceRepositoryImpl<SystemDecorationsSubcomponent>>()

    private val repositoryFactory =
        object : PerDisplayInstanceRepositoryImpl.Factory<SystemDecorationsSubcomponent> {

            override fun create(
                debugName: String,
                instanceProvider: PerDisplayInstanceProvider<SystemDecorationsSubcomponent>,
                overrideLifecycleManager: DisplayInstanceLifecycleManager?,
                coroutineScope: CoroutineScope,
                createInstanceEagerly: Boolean,
                mainThreadForDefaultDisplayEagerlyCreation: Boolean,
            ): PerDisplayInstanceRepositoryImpl<SystemDecorationsSubcomponent> {
                repoDumpHelper.onInit(debugName, perDisplayInstanceRepo)
                return perDisplayInstanceRepo
            }
        }

    private val impl =
        SystemDecorationsSubcomponentRepositoryImpl(
            displayId = displayId,
            displayScope = kosmos.backgroundScope,
            repositoryFactory = repositoryFactory,
            instanceProvider = mock(),
            systemDecorationsSubcomponentInstanceLifecycleManager = mock(),
            perDisplayRepoDumpHelper = repoDumpHelper,
        )

    @Test
    fun start_dumpableIsRegistered() =
        kosmos.runTest {
            impl.start()

            assertThat(realDumpManager.getDumpables()).hasSize(1)
        }

    @Test
    fun stop_dumpableIsNotRegistered() =
        kosmos.runTest {
            impl.start()
            impl.stop()

            assertThat(realDumpManager.getDumpables()).isEmpty()
        }
}
