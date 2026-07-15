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

package com.android.systemui.keyguard.domain.startable

import android.app.ActivityManager.RunningTaskInfo
import android.platform.test.annotations.EnableFlags
import android.service.dreams.Flags.FLAG_DRIVE_DREAM_STATE_FROM_OCCLUSION
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.repository.keyguardOcclusionRepository
import com.android.systemui.keyguard.domain.interactor.keyguardOcclusionInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.testKosmos
import com.android.wm.shell.ShellTaskOrganizer.KeyguardOccludingTaskListener
import com.android.wm.shell.keyguard.keyguardTransitions
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
@EnableFlags(FLAG_DRIVE_DREAM_STATE_FROM_OCCLUSION)
class KeyguardOcclusionStartableTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val Kosmos.underTest by Kosmos.Fixture {
        KeyguardOcclusionStartable(
            keyguardTransitions = keyguardTransitions,
            interactor = keyguardOcclusionInteractor,
        )
    }

    @Test
    fun starts_registersListener() = kosmos.runTest {
        underTest.start()
        verify(keyguardTransitions).registerOccludingTaskListener(any())
    }

    @Test
    fun listener_defaultDisplay_forwardsToInteractor() = kosmos.runTest {
        underTest.start()
        val listener = getOccludingTaskListener()
        val taskInfo = RunningTaskInfo()

        val showWhenLockedActivityInfo by
            collectLastValue(keyguardOcclusionRepository.showWhenLockedActivityInfo)

        listener.onKeyguardOccludingTaskChanged(Display.DEFAULT_DISPLAY, taskInfo)

        assertThat(showWhenLockedActivityInfo?.taskInfo).isEqualTo(taskInfo)
    }

    @Test
    fun listener_nonDefaultDisplay_ignored() = kosmos.runTest {
        underTest.start()
        val listener = getOccludingTaskListener()
        val taskInfo = RunningTaskInfo()

        val showWhenLockedActivityInfo by
            collectLastValue(keyguardOcclusionRepository.showWhenLockedActivityInfo)

        listener.onKeyguardOccludingTaskChanged(Display.DEFAULT_DISPLAY + 1, taskInfo)

        assertThat(showWhenLockedActivityInfo?.taskInfo).isNull()
    }

    private fun Kosmos.getOccludingTaskListener(): KeyguardOccludingTaskListener {
        val captor = argumentCaptor<KeyguardOccludingTaskListener>()
        verify(keyguardTransitions).registerOccludingTaskListener(captor.capture())
        return captor.firstValue
    }
}
