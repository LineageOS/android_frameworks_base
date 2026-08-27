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

import android.app.Activity
import android.app.Instrumentation
import android.app.personalcontext.PersonalContextManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.widget.Button
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class RequestFeedbackConfirmationActivityTest : SysuiTestCase() {

    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private var realInstrumentation: Instrumentation? = null

    @get:Rule
    val captureInstrumentationRule = TestRule { base, _ ->
        realInstrumentation = InstrumentationRegistry.getInstrumentation()
        base
    }

    private companion object {
        const val FLAG_SURFACE_BASED_WORKFLOWS =
            "android.service.personalcontext.surface_based_workflows"
    }

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        realInstrumentation?.let {
            InstrumentationRegistry.registerInstance(it, InstrumentationRegistry.getArguments())
        }
    }

    @Test
    @RequiresFlagsEnabled(FLAG_SURFACE_BASED_WORKFLOWS)
    fun testActivity_missingResultReceiver_finishesImmediately() {
        val intent =
            Intent(mContext, RequestFeedbackConfirmationActivity::class.java).apply {
                putExtra(Intent.EXTRA_PACKAGE_NAME, "com.example.app")
            }

        ActivityScenario.launch<RequestFeedbackConfirmationActivity>(intent).use { scenario ->
            assertThat(scenario.state).isEqualTo(Lifecycle.State.DESTROYED)
        }
    }

    @Test
    @RequiresFlagsEnabled(FLAG_SURFACE_BASED_WORKFLOWS)
    fun testActivity_clickSendFeedback_sendsResultOkAndFinishes() {
        var receivedResultCode = -1
        val latch = CountDownLatch(1)
        val receiver =
            object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    receivedResultCode = resultCode
                    latch.countDown()
                }
            }

        val intent =
            Intent(mContext, RequestFeedbackConfirmationActivity::class.java).apply {
                putExtra(Intent.EXTRA_PACKAGE_NAME, mContext.packageName)
                putExtra(PersonalContextManager.EXTRA_FEEDBACK_RESULT_RECEIVER, receiver)
            }

        ActivityScenario.launch<RequestFeedbackConfirmationActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val sendButton = activity.dialog?.findViewById<Button>(R.id.button_send_feedback)
                assertThat(sendButton).isNotNull()
                sendButton?.performClick()
                assertThat(activity.isFinishing).isTrue()
            }
        }

        assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue()
        assertThat(receivedResultCode).isEqualTo(Activity.RESULT_OK)
    }

    @Test
    @RequiresFlagsEnabled(FLAG_SURFACE_BASED_WORKFLOWS)
    fun testActivity_clickDontSend_sendsResultCanceledAndFinishes() {
        var receivedResultCode = -1
        val latch = CountDownLatch(1)
        val receiver =
            object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    receivedResultCode = resultCode
                    latch.countDown()
                }
            }

        val intent =
            Intent(mContext, RequestFeedbackConfirmationActivity::class.java).apply {
                putExtra(Intent.EXTRA_PACKAGE_NAME, mContext.packageName)
                putExtra(PersonalContextManager.EXTRA_FEEDBACK_RESULT_RECEIVER, receiver)
            }

        ActivityScenario.launch<RequestFeedbackConfirmationActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val dontSendButton = activity.dialog?.findViewById<Button>(R.id.button_dont_send)
                assertThat(dontSendButton).isNotNull()
                dontSendButton?.performClick()
                assertThat(activity.isFinishing).isTrue()
            }
        }

        assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue()
        assertThat(receivedResultCode).isEqualTo(Activity.RESULT_CANCELED)
    }
}
