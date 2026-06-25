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

package com.android.server.display.brightness.clamper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.os.IThermalService;
import android.os.RemoteException;
import android.os.Temperature;

import androidx.test.filters.SmallTest;

import com.android.server.display.config.SensorData;
import static com.android.server.display.config.DisplayDeviceConfigTestUtilsKt.createSensorData;
import com.android.server.testutils.TestHandler;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
public class ThermalStatusObserverTest {

    @Mock
    private IThermalService mMockThermalService;
    @Mock
    private ThermalStatusObserver.ThermalStatusListener mMockListener;

    private TestHandler mTestHandler;
    private ThermalStatusObserver mObserver;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mTestHandler = new TestHandler(null);
        mObserver = new ThermalStatusObserver(() -> mMockThermalService, mTestHandler,
                mMockListener);
    }

    @Test
    public void testRegisterSensor_registersListener() throws RemoteException {
        SensorData sensorData = createSensorData("SKIN", "test_sensor");

        mObserver.registerSensor(sensorData);

        verify(mMockThermalService).registerThermalEventListenerWithType(mObserver,
                Temperature.TYPE_SKIN);
    }

    @Test
    public void testRegisterSensor_nullSensor_doesNotCrashOrRegister() throws RemoteException {
        mObserver.registerSensor(null);
        verify(mMockThermalService, never()).registerThermalEventListenerWithType(any(),
                any(Integer.class));
    }

    @Test
    public void testRegisterSensor_handlesRemoteException() throws RemoteException {
        doThrow(new RemoteException("Test Exception")).when(mMockThermalService)
                .registerThermalEventListenerWithType(any(), any(Integer.class));

        SensorData sensorData = createSensorData("SKIN");
        mObserver.registerSensor(sensorData); // Should not crash
    }

    @Test
    public void testNotifyThrottling_matchingName_notifiesListener() {
        SensorData sensorData = createSensorData("SKIN", "matching_sensor");
        mObserver.registerSensor(sensorData);

        Temperature temp = new Temperature(35f, Temperature.TYPE_SKIN, "matching_sensor",
                Temperature.THROTTLING_LIGHT);
        mObserver.notifyThrottling(temp);
        mTestHandler.flush();

        verify(mMockListener).onThermalStatusChanged(Temperature.THROTTLING_LIGHT);
    }

    @Test
    public void testNotifyThrottling_mismatchedName_ignoresNotification() {
        SensorData sensorData = createSensorData("SKIN", "matching_sensor");
        mObserver.registerSensor(sensorData);

        Temperature temp = new Temperature(35f, Temperature.TYPE_SKIN, "mismatched_sensor",
                Temperature.THROTTLING_LIGHT);
        mObserver.notifyThrottling(temp);
        mTestHandler.flush();

        verify(mMockListener, never()).onThermalStatusChanged(any(Integer.class));
    }

    @Test
    public void testNotifyThrottling_nullSensorName_notifiesListenerForAnySensor() {
        SensorData sensorData = createSensorData("SKIN", null);
        mObserver.registerSensor(sensorData);

        Temperature temp = new Temperature(35f, Temperature.TYPE_SKIN, "any_sensor_name",
                Temperature.THROTTLING_LIGHT);
        mObserver.notifyThrottling(temp);
        mTestHandler.flush();

        verify(mMockListener).onThermalStatusChanged(Temperature.THROTTLING_LIGHT);
    }

    @Test
    public void testStopObserving_unregistersListener() throws RemoteException {
        SensorData sensorData = createSensorData("SKIN");
        mObserver.registerSensor(sensorData);

        mObserver.stopObserving();

        verify(mMockThermalService).unregisterThermalEventListener(mObserver);
    }

    @Test
    public void testStopObserving_handlesRemoteException() throws RemoteException {
        SensorData sensorData = createSensorData("SKIN");
        mObserver.registerSensor(sensorData);

        doThrow(new RemoteException("Test Exception")).when(mMockThermalService)
                .unregisterThermalEventListener(any());

        mObserver.stopObserving(); // Should not crash
    }
}
