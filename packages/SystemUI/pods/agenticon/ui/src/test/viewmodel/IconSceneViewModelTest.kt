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

package com.android.systemui.agenticon.ui.viewmodel

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.fakeIconSceneInteractor
import com.android.systemui.agenticon.domain.interactor.iconSceneInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.plugins.activityStarter
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class IconSceneViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { iconSceneViewModelImpl }

    private val clickIntent by lazy {
        PendingIntent.getActivity(context, 0, Intent("test_action"), PendingIntent.FLAG_IMMUTABLE)
    }

    @Before
    fun setUp() {
        kosmos.iconSceneInteractor = kosmos.fakeIconSceneInteractor
    }

    @Test
    fun launchAgentClickAction_withBounds_launchesClickActionWithSourceBounds() = kosmos.runTest {
        fakeIconSceneInteractor.clickIntent = clickIntent

        val bounds = Rect(10, 20, 30, 40)
        underTest.launchAgentClickAction(bounds)

        val fillIntIntentCaptor = argumentCaptor<Intent>()
        verify(activityStarter)
            .postStartActivityDismissingKeyguard(eq(clickIntent), fillIntIntentCaptor.capture())
        assertThat(fillIntIntentCaptor.firstValue.sourceBounds).isEqualTo(bounds)
    }

    @Test
    fun launchAgentClickAction_withoutBounds_launchesClickAction() = kosmos.runTest {
        fakeIconSceneInteractor.clickIntent = clickIntent

        underTest.launchAgentClickAction()

        verify(activityStarter)
            .postStartActivityDismissingKeyguard(eq(clickIntent), eq<Intent?>(null))
    }
}
