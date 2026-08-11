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

package com.android.systemui.communal.posturing.domain.interactor

import android.hardware.Sensor
import android.hardware.TriggerEventListener
import android.platform.test.annotations.EnableFlags
import android.service.dreams.Flags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.communal.posturing.data.model.DeviceAngle
import com.android.systemui.communal.posturing.data.model.PositionState
import com.android.systemui.communal.posturing.data.repository.fake
import com.android.systemui.communal.posturing.data.repository.posturingRepository
import com.android.systemui.communal.posturing.shared.model.ConfidenceLevel
import com.android.systemui.communal.posturing.shared.model.PosturedState
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.testKosmos
import com.android.systemui.util.sensors.asyncSensorManager
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.hours
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_COMMUNAL_POSTURING_INTERACTOR_REMOVE_SLIDING_WINDOW)
class PosturingInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val Kosmos.underTest by Kosmos.Fixture { kosmos.posturingInteractor }

    @Test
    fun testNoDebugOverride() = kosmos.runTest {
        val postured by collectLastValue(underTest.postured)
        assertThat(postured?.isPostured).isFalse()

        posturingRepository.fake.emitPositionState(
            PositionState(
                stationary = ConfidenceLevel.Positive(confidence = 1f),
                postured = ConfidenceLevel.Positive(confidence = 1f),
            )
        )

        assertThat(postured?.isPostured).isTrue()

        advanceTimeBy(9999.hours)
        // We should remain postured if no other updates are received.
        assertThat(postured?.isPostured).isTrue()
    }

    @Test
    fun testLiftGesture() = kosmos.runTest {
        val triggerSensor = stubSensorManager()
        val sensor = asyncSensorManager.getDefaultSensor(Sensor.TYPE_PICK_UP_GESTURE)!!

        val postured by collectLastValue(underTest.postured)
        assertThat(postured?.isPostured).isFalse()

        posturingRepository.fake.emitPositionState(
            PositionState(
                stationary = ConfidenceLevel.Positive(confidence = 1f),
                postured = ConfidenceLevel.Positive(confidence = 1f),
            )
        )

        assertThat(postured?.isPostured).isTrue()

        // If we detect a lift gesture, we should transition back to not postured immediately.
        triggerSensor(sensor)
        assertThat(postured?.isPostured).isFalse()

        advanceTimeBy(9999.hours)
        assertThat(postured?.isPostured).isFalse()
    }

    @Test
    fun testSignificantMotion() = kosmos.runTest {
        val triggerSensor = stubSensorManager()
        val sensor = asyncSensorManager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)!!

        val postured by collectLastValue(underTest.postured)
        assertThat(postured?.isPostured).isFalse()

        posturingRepository.fake.emitPositionState(
            PositionState(
                stationary = ConfidenceLevel.Positive(confidence = 1f),
                postured = ConfidenceLevel.Positive(confidence = 1f),
            )
        )

        assertThat(postured?.isPostured).isTrue()

        // If we detect significant motion, we should transition back to not postured immediately.
        triggerSensor(sensor)
        assertThat(postured?.isPostured).isFalse()

        advanceTimeBy(9999.hours)
        assertThat(postured?.isPostured).isFalse()
    }

    @Test
    fun testDebugOverride() = kosmos.runTest {
        val postured by collectLastValue(underTest.postured)
        assertThat(postured?.isPostured).isFalse()

        underTest.setValueForDebug(PosturedState.Postured(DeviceAngle.UNKNOWN))

        // Debug value should take effect immediately
        assertThat(postured?.isPostured).isTrue()

        // Emit not postured value into repository
        posturingRepository.fake.emitPositionState(
            PositionState(
                stationary = ConfidenceLevel.Negative(1f),
                postured = ConfidenceLevel.Negative(1f),
            )
        )

        // Repository value is overridden by debug value
        assertThat(postured?.isPostured).isTrue()

        underTest.setValueForDebug(
            PosturedState.NotPostured(
                isStationary = false,
                inOrientation = false,
                angle = DeviceAngle.UNKNOWN,
            )
        )

        assertThat(postured?.isPostured).isFalse()

        posturingRepository.fake.emitPositionState(
            PositionState(
                stationary = ConfidenceLevel.Positive(1f),
                postured = ConfidenceLevel.Positive(1f),
            )
        )

        // Repository value is overridden by debug value
        assertThat(postured?.isPostured).isFalse()

        underTest.setValueForDebug(PosturedState.Unknown)

        assertThat(postured?.isPostured).isTrue()
    }

    @Test
    fun testHysteresisThresholds() = kosmos.runTest {
        val postured by collectLastValue(underTest.postured)
        assertThat(postured?.isPostured).isFalse()

        // Stationary >= 0.8, orientation 0.6 (below 0.8 ENTER threshold)
        posturingRepository.fake.emitPositionState(
            PositionState(
                stationary = ConfidenceLevel.Positive(confidence = 0.8f),
                postured = ConfidenceLevel.Positive(confidence = 0.6f),
            )
        )
        assertThat(postured?.isPostured).isFalse()

        // Meets ENTER threshold (orientation >= 0.8) -> transitions to Postured
        posturingRepository.fake.emitPositionState(
            PositionState(
                stationary = ConfidenceLevel.Positive(confidence = 0.8f),
                postured = ConfidenceLevel.Positive(confidence = 0.8f),
            )
        )
        assertThat(postured?.isPostured).isTrue()

        // Orientation drops to 0.6 (above EXIT threshold 0.5) -> remains Postured
        posturingRepository.fake.emitPositionState(
            PositionState(
                stationary = ConfidenceLevel.Positive(confidence = 0.8f),
                postured = ConfidenceLevel.Positive(confidence = 0.6f),
            )
        )
        assertThat(postured?.isPostured).isTrue()

        // Orientation drops below EXIT threshold 0.5 -> exits to NotPostured
        posturingRepository.fake.emitPositionState(
            PositionState(
                stationary = ConfidenceLevel.Positive(confidence = 0.8f),
                postured = ConfidenceLevel.Positive(confidence = 0.4f),
            )
        )
        assertThat(postured?.isPostured).isFalse()
    }

    private fun Kosmos.stubSensorManager(): (Sensor) -> Unit {
        val triggers = mutableListOf<Pair<Sensor, TriggerEventListener>>()

        asyncSensorManager.stub {
            on { requestTriggerSensor(any(), any()) } doAnswer
                {
                    val listener = it.arguments[0] as TriggerEventListener
                    val sensor = it.arguments[1] as Sensor
                    triggers.add(sensor to listener)
                    true
                }
            on { cancelTriggerSensor(any(), any()) } doAnswer
                {
                    val listener = it.arguments[0] as TriggerEventListener
                    val sensor = it.arguments[1] as Sensor
                    triggers.remove(sensor to listener)
                    true
                }
            on { getDefaultSensor(any()) } doAnswer
                {
                    val type = it.arguments[0] as Int
                    mock<Sensor> { on { it.type } doReturn type }
                }
        }

        return { sensor ->
            triggers.find { it.first.type == sensor.type }?.second?.onTrigger(mock())
        }
    }
}
