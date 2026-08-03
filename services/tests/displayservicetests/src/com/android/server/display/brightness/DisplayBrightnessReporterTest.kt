/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.display.brightness

import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.SensorEventListener
import android.os.Handler
import android.os.PowerManager
import androidx.test.filters.SmallTest
import com.android.internal.os.BackgroundThread
import com.android.internal.util.FrameworkStatsLog
import com.android.server.display.DisplayBrightnessState
import com.android.server.display.createSensor
import com.android.server.display.createSensorEvent
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import com.android.server.display.config.SensorData
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.Mock
import org.mockito.Mockito.any
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.eq
import org.mockito.Mockito.never
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(TestParameterInjector::class)
class DisplayBrightnessReporterTest {

    companion object {
        private const val TIMEOUT = 1000L
    }

    @Mock
    private lateinit var mockSensorManager: SensorManager
    @Mock
    private lateinit var mockBrightnessController: DisplayBrightnessController
    @Mock
    private lateinit var mockBrightnessState: DisplayBrightnessState

    private lateinit var lightSensor: Sensor
    private lateinit var colorSensor: Sensor

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        lightSensor = createSensor(Sensor.TYPE_LIGHT, Sensor.STRING_TYPE_LIGHT)
        // Set the stringType to match loadTempSensorUnspecifiedConfig() to
        // trick SensorUtils
        colorSensor = createSensor(Sensor.TYPE_AMBIENT_TEMPERATURE,
            SensorData.TEMPERATURE_TYPE_SKIN)
        whenever(mockSensorManager.getSensorList(Sensor.TYPE_ALL)).thenReturn(
            listOf(lightSensor, colorSensor))
    }

    @Test
    fun testMapLuxToProtoEnumBucket(@TestParameter testCase: LuxBucketTestCase)
    {
        val result = DisplayBrightnessReporter.mapLuxToProtoEnumBucket(
            testCase.luxValue)
        assertThat(result).isEqualTo(testCase.expectedBucket)
    }

    @Test
    fun testGetBrightnessDirection(
        @TestParameter testCase: BrightnessDirectionTestCase) {
        val result = DisplayBrightnessReporter.getBrightnessAdjustmentDirection(
            testCase.currentBrightnessInNits,
            testCase.lastReportedBrightnessInNits,
        )
        assertThat(result).isEqualTo(testCase.expectedDirection)
    }

    @Test
    fun testReport_registersCorrectly() {
        val reporter = DisplayBrightnessReporter(mockSensorManager,
            lightSensor, SensorData.loadTempSensorUnspecifiedConfig(), true)
        val event = BrightnessEvent(1)
        event.flags =
            BrightnessEvent.FLAG_INVALID_LUX or BrightnessEvent.FLAG_USER_SET
        event.ambientColorTemperature = -1f

        reporter.report(event, 0.5f, mockBrightnessState,
            0.5f, 0.5f, 0.5f, 0.5f, true)

        verify(mockSensorManager, timeout(TIMEOUT)).registerListener(
                any(SensorEventListener::class.java), eq(lightSensor),
                anyInt(), any(Handler::class.java))
        verify(mockSensorManager, timeout(TIMEOUT)).registerListener(
                any(SensorEventListener::class.java), eq(colorSensor),
                anyInt(), any(Handler::class.java))
    }

    @Test
    fun testReport_onlyRegistersNeeded() {
        val reporter = DisplayBrightnessReporter(
            mockSensorManager, lightSensor,
            SensorData.loadTempSensorUnspecifiedConfig(), true)
        val event = BrightnessEvent(1)
        event.flags = BrightnessEvent.FLAG_USER_SET
        event.lux = 100f // valid lux
        event.ambientColorTemperature = -1f // invalid color

        reporter.report(event, 0.5f, mockBrightnessState,
            0.5f, 0.5f, 0.5f, 0.5f, true)

        verify(mockSensorManager, timeout(TIMEOUT)).registerListener(
                any(SensorEventListener::class.java),
                eq(colorSensor), anyInt(), any(Handler::class.java))
        verify(mockSensorManager, never()).registerListener(
            any(SensorEventListener::class.java),
            eq(lightSensor), anyInt(), any(Handler::class.java))
    }

    @Test
    fun testReport_unregistersOnFinish() {
        val reporter = DisplayBrightnessReporter(
            mockSensorManager, lightSensor, null, true)
        val event = BrightnessEvent(1)
        event.flags =
            BrightnessEvent.FLAG_INVALID_LUX or BrightnessEvent.FLAG_USER_SET
        event.ambientColorTemperature = 6500f // valid color

        reporter.report(event, 0.5f, mockBrightnessState,
            0.5f, 0.5f, 0.5f, 0.5f, true)

        val captor = ArgumentCaptor.forClass(SensorEventListener::class.java)
        verify(mockSensorManager, timeout(TIMEOUT)).registerListener(
                captor.capture(), eq(lightSensor),
                anyInt(), any(Handler::class.java))

        val sensorEvent = createSensorEvent(lightSensor, 50f)
        captor.value.onSensorChanged(sensorEvent)

        verify(mockSensorManager, timeout(TIMEOUT)).unregisterListener(
                captor.value)
        // we can't easily assert the passed BrightnessEvent since the event
        // object is cloned, but the fact that it unregisters is proof that
        // it finished
    }

    @Test
    fun testStop_unregistersListener() {
        val reporter = DisplayBrightnessReporter(
            mockSensorManager, lightSensor, null, true)
        val event = BrightnessEvent(1)
        event.flags =
            BrightnessEvent.FLAG_INVALID_LUX or BrightnessEvent.FLAG_USER_SET

        reporter.report(event, 0.5f, mockBrightnessState,
            0.5f, 0.5f, 0.5f, 0.5f, true)

        // Wait for it to be registered first so that stop() actually unregisters
        verify(mockSensorManager, timeout(TIMEOUT)).registerListener(
                any(SensorEventListener::class.java), eq(lightSensor),
                anyInt(), any(Handler::class.java))

        reporter.stop()

        verify(mockSensorManager, timeout(TIMEOUT)).unregisterListener(
                any(SensorEventListener::class.java))
    }

    @Test
    fun testStop_asyncSensorReadingDisabled() {
        val reporter = DisplayBrightnessReporter(
            mockSensorManager, lightSensor, null, false)

        reporter.stop()

        // Flush background thread to ensure any posted runnable would have executed
        waitForBackgroundThread()

        verify(mockSensorManager, never()).unregisterListener(
            any(SensorEventListener::class.java))
    }

    private fun waitForBackgroundThread() {
        val latch = CountDownLatch(1)
        BackgroundThread.getHandler().post { latch.countDown() }
        assertThat(latch.await(TIMEOUT, TimeUnit.MILLISECONDS)).isTrue()
    }

    enum class LuxBucketTestCase(
        val luxValue: Float,
        val expectedBucket: Int
    ) {
        // [0, 0.1)
        LUX_0_0_TO_0_1_LOWER_BOUND(0.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_0_01),
        LUX_0_0_TO_0_1_MID_RANGE(0.05f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_0_01),
        LUX_0_0_TO_0_1_UPPER_BOUND(0.0999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_0_01),

        // [0.1, 0.3)
        LUX_0_1_TO_0_3_LOWER_BOUND(0.1f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_01_03),
        LUX_0_1_TO_0_3_MID_RANGE(0.2f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_01_03),
        LUX_0_1_TO_0_3_UPPER_BOUND(0.2999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_01_03),

        // [0.3, 1)
        LUX_0_3_TO_1_LOWER_BOUND(0.3f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_03_1),
        LUX_0_3_TO_1_MID_RANGE(0.5f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_03_1),
        LUX_0_3_TO_1_UPPER_BOUND(0.9999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_03_1),

        // [1, 3)
        LUX_1_TO_3_LOWER_BOUND(1.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_1_3),
        LUX_1_TO_3_MID_RANGE(2.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_1_3),
        LUX_1_TO_3_UPPER_BOUND(2.9999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_1_3),

        // [3, 10)
        LUX_3_TO_10_LOWER_BOUND(3.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_3_10),
        LUX_3_TO_10_MID_RANGE(5.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_3_10),
        LUX_3_TO_10_UPPER_BOUND(9.999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_3_10),

        // [10, 30)
        LUX_10_TO_30_LOWER_BOUND(10.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_10_30),
        LUX_10_TO_30_MID_RANGE(20.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_10_30),
        LUX_10_TO_30_UPPER_BOUND(29.999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_10_30),

        // [30, 100)
        LUX_30_TO_100_LOWER_BOUND(30.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_30_100),
        LUX_30_TO_100_MID_RANGE(50.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_30_100),
        LUX_30_TO_100_UPPER_BOUND(99.999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_30_100),

        // [100, 300)
        LUX_100_TO_300_LOWER_BOUND(100.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_100_300),
        LUX_100_TO_300_MID_RANGE(200.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_100_300),
        LUX_100_TO_300_UPPER_BOUND(299.999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_100_300),

        // [300, 1000)
        LUX_300_TO_1000_LOWER_BOUND(300.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_300_1000),
        LUX_300_TO_1000_MID_RANGE(500.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_300_1000),
        LUX_300_TO_1000_UPPER_BOUND(999.999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_300_1000),

        // [1000, 3000)
        LUX_1000_TO_3000_LOWER_BOUND(1000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_1000_3000),
        LUX_1000_TO_3000_MID_RANGE(2000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_1000_3000),
        LUX_1000_TO_3000_UPPER_BOUND(2999.999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_1000_3000),

        // [3000, 10000)
        LUX_3000_TO_10000_LOWER_BOUND(3000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_3000_10000),
        LUX_3000_TO_10000_MID_RANGE(5000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_3000_10000),
        LUX_3000_TO_10000_UPPER_BOUND(9999.999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_3000_10000),

        // [10000, 30000)
        LUX_10000_TO_30000_LOWER_BOUND(10000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_10000_30000),
        LUX_10000_TO_30000_MID_RANGE(20000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_10000_30000),
        LUX_10000_TO_30000_UPPER_BOUND(29999.999f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_10000_30000),

        // [30000, 100000)
        LUX_30000_TO_100000_LOWER_BOUND(30000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_30000_100000),
        LUX_30000_TO_100000_MID_RANGE(50000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_30000_100000),
        LUX_30000_TO_100000_UPPER_BOUND(99999.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_30000_100000),

        // >= 100000
        LUX_100000_TO_INF_LOWER_BOUND(100000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_100000_INF),
        LUX_100000_TO_INF_HIGH_VALUE(1000000.0f,
            FrameworkStatsLog.DISPLAY_BRIGHTNESS_CHANGED__LUX_BUCKET__LUX_RANGE_100000_INF),
    }

    enum class BrightnessDirectionTestCase(
        val currentBrightnessInNits: Float,
        val lastReportedBrightnessInNits: Float,
        val expectedDirection: Int
    ) {
        // --- Cases for DIRECTION_UNKNOWN ---
        // No change
        NO_CHANGE_EXACT(
            currentBrightnessInNits = 50f,
            lastReportedBrightnessInNits = 50f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_UNKNOWN
        ),

        // --- Cases for DIRECTION_INCREASE ---
        INCREASE_NORMAL(
            currentBrightnessInNits = 120f,
            lastReportedBrightnessInNits = 100f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_INCREASE
        ),
        INCREASE_VERY_SMALL_INCREMENT(
            currentBrightnessInNits = 50.0001f,
            lastReportedBrightnessInNits = 50.0000f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_INCREASE
        ),
        INCREASE_SMALL_INCREMENT(
            currentBrightnessInNits = 100.1f,
            lastReportedBrightnessInNits = 100.0f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_INCREASE
        ),
        INCREASE_FROM_MIN(
            currentBrightnessInNits = 0.5f,
            lastReportedBrightnessInNits = 0.0f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_INCREASE
        ),
        INCREASE_VERY_LARGE(
            currentBrightnessInNits = 5000f,
            lastReportedBrightnessInNits = 100f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_INCREASE
        ),

        // --- Cases for DIRECTION_DECREASE ---
        DECREASE_NORMAL(
            currentBrightnessInNits = 80f,
            lastReportedBrightnessInNits = 100f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_DECREASE
        ),
        DECREASE_VERY_SMALL_DECREMENT(
            currentBrightnessInNits = 50.0000f,
            lastReportedBrightnessInNits = 50.0001f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_DECREASE
        ),
        DECREASE_SMALL_DECREMENT(
            currentBrightnessInNits = 99.9f,
            lastReportedBrightnessInNits = 100.0f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_DECREASE
        ),
        DECREASE_TO_MIN(
            currentBrightnessInNits = 0.0f,
            lastReportedBrightnessInNits = 0.5f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_DECREASE
        ),
        DECREASE_VERY_LARGE(
            currentBrightnessInNits = 50f,
            lastReportedBrightnessInNits = 1000f,
            expectedDirection = FrameworkStatsLog
                .DISPLAY_BRIGHTNESS_CHANGED__BRIGHTNESS_DIRECTION__DIRECTION_DECREASE
        ),
    }
}
