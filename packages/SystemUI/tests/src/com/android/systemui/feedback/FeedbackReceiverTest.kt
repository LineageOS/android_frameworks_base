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

package com.android.systemui.feedback

import android.content.ComponentName
import android.content.Intent
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq

@SmallTest
@RunWith(AndroidJUnit4::class)
class FeedbackReceiverTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    @Mock private lateinit var feedbackLauncher: FeedbackLauncher

    private lateinit var receiver: FeedbackReceiver

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        receiver = FeedbackReceiver(feedbackLauncher)
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_ACTIONS_FEEDBACK_ACTIVITY_SCREENSHOT)
    fun testOnReceive_bugreportRequested_launchesFeedback() {
        val intent = Intent(FeedbackReceiver.INTENT_BUGREPORT_REQUESTED)
        val component = ComponentName("com.example.receiver", "com.example.receiver.TargetReceiver")
        intent.component = component

        receiver.onReceive(context, intent)

        verify(feedbackLauncher).launchFeedback(eq(component), anyOrNull())
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_ACTIONS_FEEDBACK_ACTIVITY_SCREENSHOT)
    fun testOnReceive_actionRequestFeedback_launchesFeedback() {
        val intent = Intent(Settings.ACTION_REQUEST_FEEDBACK)
        val component = ComponentName("com.example.receiver", "com.example.receiver.TargetReceiver")
        intent.component = component

        receiver.onReceive(context, intent)

        verify(feedbackLauncher).launchFeedback(eq(component), anyOrNull())
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_ACTIONS_FEEDBACK_ACTIVITY_SCREENSHOT)
    fun testOnReceive_unrelatedAction_ignored() {
        val intent = Intent("com.example.UNRELATED_ACTION")

        receiver.onReceive(context, intent)

        verifyNoMoreInteractions(feedbackLauncher)
    }

    @Test
    @DisableFlags(Flags.FLAG_GLOBAL_ACTIONS_FEEDBACK_ACTIVITY_SCREENSHOT)
    fun testOnReceive_flagDisabled_ignored() {
        val intent = Intent(Settings.ACTION_REQUEST_FEEDBACK)
        val component = ComponentName("com.example.receiver", "com.example.receiver.TargetReceiver")
        intent.component = component

        receiver.onReceive(context, intent)

        verifyNoMoreInteractions(feedbackLauncher)
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_ACTIONS_FEEDBACK_ACTIVITY_SCREENSHOT)
    fun testOnReceive_feedbackReceiverAsComponent_launchesFeedbackWithNullFallback() {
        val intent = Intent(FeedbackReceiver.INTENT_BUGREPORT_REQUESTED)
        val component = ComponentName(context, FeedbackReceiver::class.java)
        intent.component = component

        receiver.onReceive(context, intent)

        verify(feedbackLauncher).launchFeedback(eq(null), anyOrNull())
    }
}
