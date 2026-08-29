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

package com.android.systemui.personalcontext

import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.service.personalcontext.PersonalContextManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class RequestEnablePersonalContextUnderstanderActivityTest : SysuiTestCase() {

    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private var realInstrumentation: Instrumentation? = null

    @get:Rule
    val captureInstrumentationRule = TestRule { base, _ ->
        realInstrumentation = InstrumentationRegistry.getInstrumentation()
        base
    }

    private companion object {
        const val FLAG_ALLOW_UNDERSTANDER_REGISTRATION =
            "android.service.personalcontext.allow_understander_registration"
    }

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        realInstrumentation?.let {
            InstrumentationRegistry.registerInstance(it, InstrumentationRegistry.getArguments())
        }
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    fun testActivity_missingComponentName_finishesImmediately() {
        val intent =
            Intent(mContext, RequestEnablePersonalContextUnderstanderActivity::class.java).apply {
                putExtra(
                    PersonalContextManager.EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_TYPE,
                    PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                )
            }

        ActivityScenario.launch<RequestEnablePersonalContextUnderstanderActivity>(intent).use {
            scenario ->
            assertThat(scenario.state).isEqualTo(Lifecycle.State.DESTROYED)
        }
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    fun testActivity_unknownUnderstanderType_finishesImmediately() {
        val intent =
            Intent(mContext, RequestEnablePersonalContextUnderstanderActivity::class.java).apply {
                putExtra(
                    PersonalContextManager.EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_COMPONENT,
                    ComponentName(mContext, "com.example.TestService"),
                )
                putExtra(
                    PersonalContextManager.EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_TYPE,
                    PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN,
                )
            }

        ActivityScenario.launch<RequestEnablePersonalContextUnderstanderActivity>(intent).use {
            scenario ->
            assertThat(scenario.state).isEqualTo(Lifecycle.State.DESTROYED)
        }
    }
}
