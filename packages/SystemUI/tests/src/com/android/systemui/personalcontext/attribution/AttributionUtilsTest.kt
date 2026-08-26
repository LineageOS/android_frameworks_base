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

import android.app.PendingIntent
import android.app.RemoteAction
import android.app.personalcontext.insight.ActionableInsight
import android.app.personalcontext.insight.DisplayInsight
import android.app.personalcontext.insight.InsightActionDetails
import android.app.personalcontext.insight.InsightDisplayDetails
import android.content.Context
import android.content.IntentSender
import android.graphics.drawable.Icon
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.util.mockito.any
import com.android.systemui.util.mockito.eq
import com.android.systemui.util.mockito.mock
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class AttributionUtilsTest : SysuiTestCase() {

    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        mockContext = mock()
    }

    @Test
    fun handleInsightAction_withActionableInsightPendingIntent_startsIntentSenderAndReturnsTrue() {
        val mockPendingIntent = mock<PendingIntent>()
        val mockIntentSender = mock<IntentSender>()
        `when`(mockPendingIntent.intentSender).thenReturn(mockIntentSender)

        val actionDetails =
            InsightActionDetails.Builder().setPendingIntent(mockPendingIntent).build()
        val displayDetails = InsightDisplayDetails.Builder("Title").build()
        val actionableInsight = ActionableInsight(actionDetails, displayDetails, null)

        val result = AttributionUtils.handleInsightAction(mockContext, actionableInsight)

        assertThat(result).isTrue()
        verify(mockContext)
            .startIntentSender(eq(mockIntentSender), isNull(), eq(0), eq(0), eq(0), any())
    }

    @Test
    fun handleInsightAction_withActionableInsightRemoteAction_startsIntentSenderAndReturnsTrue() {
        val mockPendingIntent = mock<PendingIntent>()
        val mockIntentSender = mock<IntentSender>()
        `when`(mockPendingIntent.intentSender).thenReturn(mockIntentSender)

        val mockIcon = mock<Icon>()
        val remoteAction = RemoteAction(mockIcon, "Action", "Description", mockPendingIntent)
        val actionDetails = InsightActionDetails.Builder().setRemoteAction(remoteAction).build()
        val displayDetails = InsightDisplayDetails.Builder("Title").build()
        val actionableInsight = ActionableInsight(actionDetails, displayDetails, null)

        val result = AttributionUtils.handleInsightAction(mockContext, actionableInsight)

        assertThat(result).isTrue()
        verify(mockContext)
            .startIntentSender(eq(mockIntentSender), isNull(), eq(0), eq(0), eq(0), any())
    }

    @Test
    fun handleInsightAction_withDisplayInsight_returnsFalse() {
        val displayDetails = InsightDisplayDetails.Builder("Title").build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()

        val result = AttributionUtils.handleInsightAction(mockContext, displayInsight)

        assertThat(result).isFalse()
    }

    @Test
    fun handleInsightAction_whenStartIntentSenderThrowsException_returnsFalse() {
        val mockPendingIntent = mock<PendingIntent>()
        val mockIntentSender = mock<IntentSender>()
        `when`(mockPendingIntent.intentSender).thenReturn(mockIntentSender)
        doThrow(IntentSender.SendIntentException())
            .`when`(mockContext)
            .startIntentSender(any(), isNull(), eq(0), eq(0), eq(0), any())

        val actionDetails =
            InsightActionDetails.Builder().setPendingIntent(mockPendingIntent).build()
        val displayDetails = InsightDisplayDetails.Builder("Title").build()
        val actionableInsight = ActionableInsight(actionDetails, displayDetails, null)

        val result = AttributionUtils.handleInsightAction(mockContext, actionableInsight)

        assertThat(result).isFalse()
    }
}
