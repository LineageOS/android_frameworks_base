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

package com.android.systemui.display.domain.interactor

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.shade.data.repository.fakeFocusedDisplayRepository
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class FocusedDisplayInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val fakeRepository = kosmos.fakeFocusedDisplayRepository
    private val underTest = kosmos.focusedDisplayInteractor

    @Test
    fun isHomeFocused_globallyFocusedTaskActivityTypeHome_returnsTrue() =
        kosmos.runTest {
            val task =
                mock<RunningTaskInfo> {
                    on { activityType } doReturn WindowConfiguration.ACTIVITY_TYPE_HOME
                }
            fakeRepository.setGlobalTask(task)

            assertThat(underTest.isHomeFocused).isTrue()
        }

    @Test
    fun isHomeFocused_globallyFocusedTaskActivityTypeStandard_returnsFalse() =
        kosmos.runTest {
            val task =
                mock<RunningTaskInfo> {
                    on { activityType } doReturn WindowConfiguration.ACTIVITY_TYPE_STANDARD
                }
            fakeRepository.setGlobalTask(task)

            assertThat(underTest.isHomeFocused).isFalse()
        }

    @Test
    fun isHomeFocused_globallyFocusedTaskActivityTypeUndefined_returnsFalse() =
        kosmos.runTest {
            val task =
                mock<RunningTaskInfo> {
                    on { activityType } doReturn WindowConfiguration.ACTIVITY_TYPE_UNDEFINED
                }
            fakeRepository.setGlobalTask(task)

            assertThat(underTest.isHomeFocused).isFalse()
        }
}
