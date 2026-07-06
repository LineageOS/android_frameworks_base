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

package com.android.systemui.screencapture.record.smallscreen.domain.interactor

import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.mediaprojection.appselector.data.TestRecentTaskFactory
import com.android.systemui.screencapture.common.data.repository.fakeScreenCaptureRecentTaskRepository
import com.android.systemui.screencapture.common.shared.model.recordingUiParameters
import com.android.systemui.screencapture.record.control.shared.model.RecordingTarget
import com.android.systemui.screencapture.record.control.shared.model.RecordingUiParameters
import com.android.systemui.screencapture.record.smallscreen.shared.model.RecordDetailsTargetModel
import com.android.systemui.screencapture.record.smallscreen.shared.model.RecordDetailsTargetModel.EntireScreen
import com.android.systemui.screencapture.record.smallscreen.shared.model.RecordDetailsTargetModel.SingleApp
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.reflect.KClass
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

data class TestCase(
    val description: String,
    val parameters: RecordingUiParameters,
    val expectedTargetTypes: List<KClass<out RecordDetailsTargetModel>>,
    val expectedSelectedIndex: Int,
) {
    override fun toString(): String = description
}

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class RecordDetailsTargetInteractorParametersTest(private val testCase: TestCase) :
    SysuiTestCase() {

    private val kosmos: Kosmos =
        testKosmosNew().apply { recordingUiParameters = testCase.parameters }
    private val underTest: RecordDetailsTargetInteractor by lazy {
        kosmos.recordDetailsTargetInteractor
    }

    @Test
    fun model_reflectsRecordingTargetsAndDefaultTarget() =
        kosmos.runTest {
            val model by collectLastValue(underTest.model)
            setUpDefaultRecentTasks()

            assertThat(model!!.items.map { it::class })
                .containsExactlyElementsIn(testCase.expectedTargetTypes)
                .inOrder()
            assertThat(model!!.selectedIndex).isEqualTo(testCase.expectedSelectedIndex)
        }

    companion object {
        @Parameters(name = "{0}")
        @JvmStatic
        fun testCases(): Collection<TestCase> =
            listOf(
                TestCase(
                    description = "default params - returns both options, EntireScreen selected",
                    parameters = recordingUiParameters(),
                    expectedTargetTypes = listOf(EntireScreen::class, SingleApp::class),
                    expectedSelectedIndex = 0,
                ),
                TestCase(
                    description =
                        "default target ENTIRE_SCREEN - returns both options, EntireScreen selected",
                    parameters =
                        recordingUiParameters(
                            defaultRecordingTarget = RecordingTarget.ENTIRE_SCREEN
                        ),
                    expectedTargetTypes = listOf(EntireScreen::class, SingleApp::class),
                    expectedSelectedIndex = 0,
                ),
                TestCase(
                    description =
                        "default target SINGLE_APP - returns both options, SingleApp selected",
                    parameters =
                        recordingUiParameters(defaultRecordingTarget = RecordingTarget.SINGLE_APP),
                    expectedTargetTypes = listOf(EntireScreen::class, SingleApp::class),
                    expectedSelectedIndex = 1,
                ),
                TestCase(
                    description =
                        "filter ENTIRE_SCREEN only, no default - returns EntireScreen option, EntireScreen selected",
                    parameters =
                        recordingUiParameters(
                            recordingTargets = setOf(RecordingTarget.ENTIRE_SCREEN)
                        ),
                    expectedTargetTypes = listOf(EntireScreen::class),
                    expectedSelectedIndex = 0,
                ),
                TestCase(
                    description =
                        "filter SINGLE_APP only, no default - returns SingleApp option, SingleApp selected",
                    parameters =
                        recordingUiParameters(recordingTargets = setOf(RecordingTarget.SINGLE_APP)),
                    expectedTargetTypes = listOf(SingleApp::class),
                    expectedSelectedIndex = 0,
                ),
                TestCase(
                    description =
                        "explicit both targets, default SINGLE_APP - returns both options, SingleApp selected",
                    parameters =
                        recordingUiParameters(
                            recordingTargets =
                                setOf(RecordingTarget.ENTIRE_SCREEN, RecordingTarget.SINGLE_APP),
                            defaultRecordingTarget = RecordingTarget.SINGLE_APP,
                        ),
                    expectedTargetTypes = listOf(EntireScreen::class, SingleApp::class),
                    expectedSelectedIndex = 1,
                ),
            )
    }
}

private fun Kosmos.setUpDefaultRecentTasks() {
    fakeScreenCaptureRecentTaskRepository.setRecentTasks(TestRecentTaskFactory.createRecentTasks())
}
