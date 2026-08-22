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

package com.android.systemui.personalcontext.attribution

import android.app.Instrumentation
import android.app.personalcontext.PersonalContextManager
import android.app.personalcontext.insight.DisplayInsight
import android.app.personalcontext.insight.InsightDisplayDetails
import android.app.personalcontext.understander.AttributionRequest
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class AttributionActivityTest : SysuiTestCase() {

    private var realInstrumentation: Instrumentation? = null

    @get:Rule
    val captureInstrumentationRule = TestRule { base, _ ->
        realInstrumentation = InstrumentationRegistry.getInstrumentation()
        base
    }

    private lateinit var scenario: ActivityScenario<AttributionActivity>

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        realInstrumentation?.let {
            InstrumentationRegistry.registerInstance(it, InstrumentationRegistry.getArguments())
        }
    }

    @After
    fun tearDown() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun onCreate_withoutAttributionRequest_finishesActivity() {
        val intent = Intent(mContext, AttributionActivity::class.java)
        scenario = ActivityScenario.launch(intent)
        assertThat(scenario.state).isEqualTo(Lifecycle.State.DESTROYED)
    }

    @Test
    fun onCreate_withValidInsight_doesNotFinishImmediately() {
        val displayDetails = InsightDisplayDetails.Builder("Title").build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val request = AttributionRequest(displayInsight)

        val intent =
            Intent(mContext, AttributionActivity::class.java).apply {
                putExtra(PersonalContextManager.EXTRA_ATTRIBUTION_REQUEST, request)
            }
        scenario = ActivityScenario.launch(intent)
        assertThat(scenario.state).isEqualTo(Lifecycle.State.RESUMED)
        scenario.onActivity { activity -> assertThat(activity.isFinishing).isFalse() }
    }
}
