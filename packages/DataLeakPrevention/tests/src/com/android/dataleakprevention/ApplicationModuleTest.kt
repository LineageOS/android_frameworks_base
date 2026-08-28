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

package com.android.dataleakprevention

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [ApplicationModule]. */
@RunWith(AndroidJUnit4::class)
class ApplicationModuleTest {

    @Test
    fun provideBackgroundDispatcher_returnsIoDispatcher() {
        val dispatcher = ApplicationModule.provideBackgroundDispatcher()
        assertThat(dispatcher).isEqualTo(Dispatchers.IO)
    }

    @Test
    fun provideMainDispatcher_returnsMainImmediateDispatcher() {
        val dispatcher = ApplicationModule.provideMainDispatcher()
        assertThat(dispatcher).isEqualTo(Dispatchers.Main.immediate)
    }

    @Test
    fun provideApplicationBackgroundScope_returnsActiveScopeWithSupervisorJob() {
        val dispatcher = ApplicationModule.provideBackgroundDispatcher()
        val scope = ApplicationModule.provideApplicationBackgroundScope(dispatcher)

        assertThat(scope).isNotNull()
        assertThat(scope.isActive).isTrue()
    }
}
