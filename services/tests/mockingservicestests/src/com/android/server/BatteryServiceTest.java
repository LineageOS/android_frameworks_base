/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.health.HealthInfo;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbPort;
import android.hardware.usb.UsbPortStatus;
import android.os.BatteryManager;
import android.os.BatteryProperty;
import android.os.BatteryState;
import android.os.BatteryStateFlags;
import android.os.Flags;
import android.os.HandlerThread;
import android.os.IBatteryPropertiesRegistrar;
import android.os.IBatteryStateListener;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.R;
import com.android.internal.app.IBatteryStats;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.am.BatteryStatsService;
import com.android.server.lights.LightsManager;
import com.android.server.lights.LogicalLight;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class BatteryServiceTest {

    private static final int CURRENT_BATTERY_VOLTAGE = 3000;
    private static final int VOLTAGE_LESS_THAN_ONE_PERCENT = 3029;
    private static final int VOLTAGE_MORE_THAN_ONE_PERCENT = 3030;
    private static final int CURRENT_BATTERY_TEMP = 300;
    private static final int TEMP_LESS_THAN_ONE_DEGREE_CELSIUS = 305;
    private static final int TEMP_MORE_THAN_ONE_DEGREE_CELSIUS = 310;
    private static final int CURRENT_BATTERY_HEALTH = 2;
    private static final int UPDATED_BATTERY_HEALTH = 3;
    private static final int CURRENT_CHARGE_COUNTER = 4680000;
    private static final int UPDATED_CHARGE_COUNTER = 4218000;
    private static final int CURRENT_MAX_CHARGING_CURRENT = 298125;
    private static final int UPDATED_MAX_CHARGING_CURRENT = 398125;
    private static final int HANDLER_IDLE_TIME_MS = 5000;
    private static final long TEST_BATTERY_TIME_REMAINING_ESTIMATE_MS = 3600000L;
    private static final long TIMEOUT_SECONDS = 2;
    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule = new ExtendedMockitoRule.Builder(this)
            .mockStatic(SystemProperties.class)
            .mockStatic(ActivityManager.class)
            .mockStatic(BatteryStatsService.class)
            .mockStatic(Settings.System.class)
            .mockStatic(Settings.Secure.class)
            .build();
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Mock
    private Context mContextMock;
    @Mock
    private LightsManager mLightsManagerMock;
    @Mock
    private ActivityManagerInternal mActivityManagerInternalMock;
    @Mock
    private IBatteryStats mIBatteryStatsMock;

    private BatteryService mBatteryService;
    private String mSystemUiPackage;

    /**
     * Creates a mock and registers it to {@link LocalServices}.
     */
    private static <T> void addLocalServiceMock(Class<T> clazz, T mock) {
        LocalServices.removeServiceForTest(clazz);
        LocalServices.addService(clazz, mock);
    }

    @Before
    public void setUp() throws Exception {

        mSystemUiPackage = InstrumentationRegistry.getInstrumentation().getTargetContext()
                .getResources().getString(R.string.config_systemUi);

        when(mLightsManagerMock.getLight(anyInt())).thenReturn(mock(LogicalLight.class));
        when(mActivityManagerInternalMock.isSystemReady()).thenReturn(true);
        when(mContextMock.getResources()).thenReturn(
                InstrumentationRegistry.getInstrumentation().getTargetContext().getResources());
        when(mContextMock.getContentResolver()).thenReturn(
                InstrumentationRegistry.getInstrumentation().getTargetContext()
                        .getContentResolver());
        ExtendedMockito.when(BatteryStatsService.getService()).thenReturn(mIBatteryStatsMock);

        doNothing().when(mIBatteryStatsMock).setBatteryState(anyInt(), anyInt(), anyInt(), anyInt(),
                anyInt(), anyInt(), anyInt(), anyInt(), anyLong());
        doNothing().when(() -> SystemProperties.set(anyString(), anyString()));
        doNothing().when(() -> ActivityManager.broadcastStickyIntent(any(),
                eq(new String[]{mSystemUiPackage}), eq(AppOpsManager.OP_NONE),
                eq(BatteryService.BATTERY_CHANGED_OPTIONS), eq(UserHandle.USER_ALL)));
        ExtendedMockito.doCallRealMethod().when(() -> ActivityManager.getService());
        ExtendedMockito.doReturn(0).when(() -> Settings.Secure.getIntForUser(any(),
                any(), anyInt(), anyInt()));

        addLocalServiceMock(LightsManager.class, mLightsManagerMock);
        addLocalServiceMock(ActivityManagerInternal.class, mActivityManagerInternalMock);

        createBatteryService();
    }

    @After
    public void removeLocalServices() {
        LocalServices.removeAllServicesForTest();
    }

    @Test
    public void createBatteryService_withNullLooper_throwsNullPointerException() {
        assertThrows(NullPointerException.class, () -> new BatteryService(mContextMock));
    }

    @Test
    public void onlyVoltageUpdated_lessThanOnePercent_broadcastNotSent() {
        mBatteryService.update(createHealthInfo(VOLTAGE_LESS_THAN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        verifyNumberOfTimesBroadcastSent(0);
    }

    @Test
    public void onlyVoltageUpdated_beforeTwentySeconds_broadcastNotSent() {
        mBatteryService.update(
                createHealthInfo(VOLTAGE_MORE_THAN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
                        CURRENT_CHARGE_COUNTER,
                        CURRENT_BATTERY_HEALTH,
                        CURRENT_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        verifyNumberOfTimesBroadcastSent(0);
    }

    @Test
    public void voltageUpdated_withUpdateInChargingCurrent_broadcastSent() {
        mBatteryService.mLastBroadcastVoltageUpdateTime = SystemClock.elapsedRealtime() - 20000;
        long lastChargingCurrentUpdateTime =
                mBatteryService.mLastBroadcastMaxChargingCurrentUpdateTime;
        mBatteryService.update(createHealthInfo(VOLTAGE_MORE_THAN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, UPDATED_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        assertTrue(lastChargingCurrentUpdateTime
                < mBatteryService.mLastBroadcastMaxChargingCurrentUpdateTime);
        verifyNumberOfTimesBroadcastSent(1);
    }

    @Test
    public void onlyTempUpdated_lessThanOneDegreeCelsius_broadcastNotSent() {
        mBatteryService.update(
                createHealthInfo(CURRENT_BATTERY_VOLTAGE, TEMP_LESS_THAN_ONE_DEGREE_CELSIUS,
                        CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH,
                        CURRENT_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        verifyNumberOfTimesBroadcastSent(0);
    }

    @Test
    public void tempUpdated_broadcastSent() {
        long lastVoltageUpdateTime = mBatteryService.mLastBroadcastVoltageUpdateTime;
        long lastChargingCurrentUpdateTime =
                mBatteryService.mLastBroadcastMaxChargingCurrentUpdateTime;
        mBatteryService.update(
                createHealthInfo(VOLTAGE_LESS_THAN_ONE_PERCENT, TEMP_MORE_THAN_ONE_DEGREE_CELSIUS,
                        UPDATED_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH,
                        UPDATED_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        assertTrue(lastVoltageUpdateTime < mBatteryService.mLastBroadcastVoltageUpdateTime);
        assertTrue(lastChargingCurrentUpdateTime
                < mBatteryService.mLastBroadcastMaxChargingCurrentUpdateTime);
        verifyNumberOfTimesBroadcastSent(1);
    }

    @Test
    public void batteryHealthUpdated_withOtherExtrasConstant_broadcastSent() {
        long lastVoltageUpdateTime = mBatteryService.mLastBroadcastVoltageUpdateTime;
        long lastChargingCurrentUpdateTime =
                mBatteryService.mLastBroadcastMaxChargingCurrentUpdateTime;
        mBatteryService.update(
                createHealthInfo(VOLTAGE_LESS_THAN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
                        CURRENT_CHARGE_COUNTER,
                        UPDATED_BATTERY_HEALTH, UPDATED_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        verifyNumberOfTimesBroadcastSent(1);

        // updating counter just after the health update does not triggers broadcast.
        mBatteryService.update(
                createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                        UPDATED_CHARGE_COUNTER,
                        UPDATED_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        assertTrue(lastVoltageUpdateTime < mBatteryService.mLastBroadcastVoltageUpdateTime);
        assertTrue(lastChargingCurrentUpdateTime
                < mBatteryService.mLastBroadcastMaxChargingCurrentUpdateTime);
        verifyNumberOfTimesBroadcastSent(1);
    }

    @Test
    public void onlyChargeCounterUpdated_broadcastNotSent() {
        mBatteryService.update(
                createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                        UPDATED_CHARGE_COUNTER,
                        CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        verifyNumberOfTimesBroadcastSent(0);
    }

    @Test
    public void chargeCounterUpdated_tempUpdatedLessThanOneDegree_broadcastNotSent() {
        mBatteryService.update(
                createHealthInfo(CURRENT_BATTERY_VOLTAGE, TEMP_LESS_THAN_ONE_DEGREE_CELSIUS,
                        UPDATED_CHARGE_COUNTER,
                        CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        verifyNumberOfTimesBroadcastSent(0);
    }

    @Test
    public void onlyMaxChargingCurrentUpdated_beforeFiveSeconds_broadcastNotSent() {
        mBatteryService.update(
                createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                        CURRENT_CHARGE_COUNTER,
                        CURRENT_BATTERY_HEALTH,
                        UPDATED_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        verifyNumberOfTimesBroadcastSent(0);
    }

    @Test
    public void maxChargingCurrentUpdated_afterFiveSeconds_broadcastSent() {
        mBatteryService.mLastBroadcastMaxChargingCurrentUpdateTime =
                SystemClock.elapsedRealtime() - 5000;
        long lastVoltageUpdateTime = mBatteryService.mLastBroadcastVoltageUpdateTime;
        mBatteryService.update(
                createHealthInfo(VOLTAGE_MORE_THAN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
                        CURRENT_CHARGE_COUNTER,
                        CURRENT_BATTERY_HEALTH,
                        UPDATED_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        assertTrue(lastVoltageUpdateTime < mBatteryService.mLastBroadcastVoltageUpdateTime);
        verifyNumberOfTimesBroadcastSent(1);
    }

    private HealthInfo createHealthInfo(
            int batteryVoltage,
            int batteryTemperature,
            int batteryChargeCounter,
            int batteryHealth,
            int maxChargingCurrent) {
        HealthInfo h = new HealthInfo();
        h.batteryVoltageMillivolts = batteryVoltage;
        h.batteryTemperatureTenthsCelsius = batteryTemperature;
        h.batteryChargeCounterUah = batteryChargeCounter;
        h.batteryStatus = 5;
        h.batteryHealth = batteryHealth;
        h.batteryPresent = true;
        h.batteryLevel = 100;
        h.maxChargingCurrentMicroamps = maxChargingCurrent;
        h.batteryCurrentAverageMicroamps = -2812;
        h.batteryCurrentMicroamps = 298125;
        h.maxChargingVoltageMicrovolts = 3000;
        h.batteryCycleCount = 50;
        h.chargingState = 4;
        h.batteryCapacityLevel = 100;
        return h;
    }

    // Creates a new battery service objects and sets the initial values.
    private void createBatteryService() throws InterruptedException {
        final HandlerThread handlerThread = new HandlerThread("BatteryServiceTest");
        handlerThread.start();

        mBatteryService = new BatteryService(mContextMock, handlerThread.getLooper());

        // trigger the update to set the initial values.
        mBatteryService.update(
                createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                        CURRENT_CHARGE_COUNTER,
                        CURRENT_BATTERY_HEALTH,
                        CURRENT_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        mBatteryService.mBatteryPropertiesRegistrar =
                mBatteryService.new BatteryPropertiesRegistrar();
    }

    private void waitForHandlerToExecute() {
        final CountDownLatch latch = new CountDownLatch(1);
        mBatteryService.getHandlerForTest().post(latch::countDown);
        boolean isExecutionComplete = false;

        try {
            isExecutionComplete = latch.await(HANDLER_IDLE_TIME_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            fail("Handler interrupted before executing the message " + e);
        }

        assertTrue("Timed out while waiting for Handler to execute.", isExecutionComplete);
    }

    private void verifyNumberOfTimesBroadcastSent(int numberOfTimes) {
        // Increase the numberOfTimes by 1 as one broadcast was sent initially during the test
        // setUp.
        verify(() -> ActivityManager.broadcastStickyIntent(any(),
                        eq(new String[]{mSystemUiPackage}), eq(AppOpsManager.OP_NONE),
                        eq(BatteryService.BATTERY_CHANGED_OPTIONS), eq(UserHandle.USER_ALL)),
                times(++numberOfTimes));
    }

    @Test
    public void testBatteryPropertiesRegistrar_getProperty_pluggedIn() throws Exception {
        // Test BATTERY_PROPERTY_PLUGGED_IN
        // 1. Not plugged in
        HealthInfo infoUnplugged = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        mBatteryService.update(infoUnplugged);
        waitForHandlerToExecute();
        BatteryProperty prop = new BatteryProperty();
        int result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_PLUGGED_IN, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isFalse();

        // 2. Plugged in (AC)
        HealthInfo infoPlugged = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        infoPlugged.chargerAcOnline = true;
        mBatteryService.update(infoPlugged);
        waitForHandlerToExecute();
        result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_PLUGGED_IN, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isTrue();
    }

    @Test
    public void testBatteryPropertiesRegistrar_getProperty_batteryDefenderActive()
            throws Exception {
        // Test BATTERY_PROPERTY_BATTERY_DEFENDER_ACTIVE
        // 1. Not active
        HealthInfo healthInfo = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        healthInfo.chargingState = BatteryManager.CHARGING_POLICY_DEFAULT;
        mBatteryService.update(healthInfo);
        waitForHandlerToExecute();
        BatteryProperty prop = new BatteryProperty();
        int result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_BATTERY_DEFENDER_ACTIVE, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isFalse();

        // 2. Active
        healthInfo.chargingState = BatteryManager.CHARGING_POLICY_ADAPTIVE_LONGLIFE;
        mBatteryService.update(healthInfo);
        waitForHandlerToExecute();
        result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_BATTERY_DEFENDER_ACTIVE, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isTrue();
    }

    @Test
    public void testBatteryPropertiesRegistrar_getProperty_incompatibleCharging()
            throws Exception {
        // Test BATTERY_PROPERTY_INCOMPATIBLE_CHARGING
        // 1. Not incompatible
        BatteryProperty prop = new BatteryProperty();
        int result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_INCOMPATIBLE_CHARGING, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isFalse();

        // 2. Incompatible
        UsbManager usbManagerMock = mock(UsbManager.class);
        when(mContextMock.getSystemService(UsbManager.class)).thenReturn(usbManagerMock);
        UsbPort usbPortMock = mock(UsbPort.class);
        when(usbPortMock.supportsComplianceWarnings()).thenReturn(true);
        UsbPortStatus usbPortStatusMock = mock(UsbPortStatus.class);
        when(usbPortStatusMock.isConnected()).thenReturn(true);
        when(usbPortStatusMock.getComplianceWarnings()).thenReturn(new int[]{
                UsbPortStatus.COMPLIANCE_WARNING_DEBUG_ACCESSORY
        });
        when(usbPortMock.getStatus()).thenReturn(usbPortStatusMock);
        when(usbManagerMock.getPorts()).thenReturn(List.of(usbPortMock));

        result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_INCOMPATIBLE_CHARGING, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isTrue();
    }

    @Test
    public void testBatteryPropertiesRegistrar_getProperty_powerSave() throws Exception {
        // Test BATTERY_PROPERTY_POWER_SAVE
        // 1. Power save mode disabled
        PowerManager powerManagerMock = mock(PowerManager.class);
        when(mContextMock.getSystemService(PowerManager.class)).thenReturn(powerManagerMock);
        when(powerManagerMock.isPowerSaveMode()).thenReturn(false);
        BatteryProperty prop = new BatteryProperty();
        int result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_POWER_SAVE, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isFalse();

        // 2. Power save mode enabled
        when(powerManagerMock.isPowerSaveMode()).thenReturn(true);
        result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_POWER_SAVE, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isTrue();
    }

    @Test
    public void testBatteryPropertiesRegistrar_getProperty_pluggedType() throws Exception {
        // Test BATTERY_PROPERTY_PLUGGED_TYPE
        // 1. Not plugged in
        HealthInfo infoUnplugged = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        mBatteryService.update(infoUnplugged);
        waitForHandlerToExecute();
        BatteryProperty prop = new BatteryProperty();
        int result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_PLUGGED_TYPE, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getLong()).isEqualTo((long) BatteryManager.BATTERY_PLUGGED_NONE);

        // 2. Plugged in (USB)
        HealthInfo infoPluggedUsb = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        infoPluggedUsb.chargerUsbOnline = true;
        mBatteryService.update(infoPluggedUsb);
        waitForHandlerToExecute();
        result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_PLUGGED_TYPE, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getLong()).isEqualTo((long) BatteryManager.BATTERY_PLUGGED_USB);
    }

    @Test
    public void testBatteryPropertiesRegistrar_getProperty_extremePowerSave() throws Exception {
        BatteryProperty prop = new BatteryProperty();
        int result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_EXTREME_POWER_SAVE, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isFalse();
    }

    @Test
    public void testBatteryPropertiesRegistrar_getProperty_stateUnknown() throws Exception {
        // 1. Battery present
        HealthInfo infoPresent = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        infoPresent.batteryPresent = true;
        mBatteryService.update(infoPresent);
        waitForHandlerToExecute();
        BatteryProperty prop = new BatteryProperty();
        int result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_STATE_UNKNOWN, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isFalse();

        // 2. Battery not present
        HealthInfo infoNotPresent = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        infoNotPresent.batteryPresent = false;
        mBatteryService.update(infoNotPresent);
        waitForHandlerToExecute();
        result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_STATE_UNKNOWN, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isTrue();
    }

    @Test
    public void testBatteryPropertiesRegistrar_getProperty_showBatteryPercentSetting()
            throws Exception {
        BatteryProperty prop = new BatteryProperty();

        // 1. Disabled
        ExtendedMockito.doReturn(0).when(() -> Settings.System.getIntForUser(
                any(), eq(Settings.System.SHOW_BATTERY_PERCENT), anyInt(), anyInt()));
        int result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_SHOW_BATTERY_PERCENT_SETTING, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isFalse();

        // 2. Enabled
        ExtendedMockito.doReturn(1).when(() -> Settings.System.getIntForUser(
                any(), eq(Settings.System.SHOW_BATTERY_PERCENT), anyInt(), anyInt()));
        result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_SHOW_BATTERY_PERCENT_SETTING, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getBoolean()).isTrue();
    }

    @Test
    public void testBatteryPropertiesRegistrar_getProperty_batteryTimeRemainingEstimate()
            throws Exception {
        when(mIBatteryStatsMock.computeBatteryTimeRemaining())
                .thenReturn(TEST_BATTERY_TIME_REMAINING_ESTIMATE_MS);
        BatteryProperty prop = new BatteryProperty();
        int result = mBatteryService.mBatteryPropertiesRegistrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE, prop);
        assertThat(result).isEqualTo(0);
        assertThat(prop.getLong()).isEqualTo(TEST_BATTERY_TIME_REMAINING_ESTIMATE_MS);
    }

    private static class MockBatteryStateListener extends IBatteryStateListener.Stub {
        int mLastFlagStateChanged = -1;
        BatteryState mLastBatteryState = null;
        CountDownLatch mLatch = new CountDownLatch(1);
        int mNotificationCount = 0;
        volatile Runnable mOnStateChangedCallback = null;

        private volatile IBinder.FrozenStateChangeCallback mFrozenCallback = null;
        private volatile Executor mFrozenExecutor = null;

        @Override
        public void onStateChanged(int flagStateChanged, BatteryState batteryState) {
            mLastFlagStateChanged = flagStateChanged;
            mLastBatteryState = batteryState;
            mNotificationCount++;
            mLatch.countDown();
            final Runnable callback = mOnStateChangedCallback;
            if (callback != null) {
                callback.run();
            }
        }

        @Override
        public void addFrozenStateChangeCallback(
                Executor executor, IBinder.FrozenStateChangeCallback callback) {
            mFrozenCallback = callback;
            mFrozenExecutor = executor;
        }

        @Override
        public boolean removeFrozenStateChangeCallback(
                IBinder.FrozenStateChangeCallback callback) {
            mFrozenCallback = null;
            mFrozenExecutor = null;
            return true;
        }

        void triggerFrozenStateChange(int state) {
            final IBinder.FrozenStateChangeCallback callback = mFrozenCallback;
            final Executor executor = mFrozenExecutor;
            if (callback != null) {
                if (executor != null) {
                    executor.execute(() -> callback.onFrozenStateChanged(this, state));
                } else {
                    callback.onFrozenStateChanged(this, state);
                }
            }
        }

        void reset(int count) {
            mLastFlagStateChanged = -1;
            mLastBatteryState = null;
            mNotificationCount = 0;
            mLatch = new CountDownLatch(count);
            mOnStateChangedCallback = null;
        }

        boolean await(long timeoutMs) throws InterruptedException {
            return mLatch.await(timeoutMs, TimeUnit.MILLISECONDS);
        }
    }

    @Test
    public void testRegisterListener_flagDisabled_returnsFalse() throws Exception {
        mSetFlagsRule.disableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER);
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        boolean result = registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);

        assertThat(result).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterBatteryStateChangedListener_receivesInitialState()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        boolean result = registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);

        assertThat(result).isTrue();
        assertThat(listener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener.mLastBatteryState.getBatteryLevel()).isEqualTo(100);
        assertThat(listener.mLastFlagStateChanged).isEqualTo(
                BatteryStateFlags.FLAG_BATTERY_LEVEL);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testBatteryStateChanged_notifiesInterestedListeners()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);
        waitForHandlerToExecute();

        // Clear initial notification
        listener.reset(1);

        // Update battery level
        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.batteryLevel = 95;

        mBatteryService.update(h);
        waitForHandlerToExecute();

        assertThat(listener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener.mLastBatteryState.getBatteryLevel()).isEqualTo(95);
        assertThat(listener.mLastFlagStateChanged).isEqualTo(BatteryStateFlags.FLAG_BATTERY_LEVEL);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testBatteryStateChanged_doesNotNotifyUninterestedListeners()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_PLUGGED_IN,
                listener);
        waitForHandlerToExecute();

        // Clear initial notification
        listener.reset(1);

        // Update battery level (status remains same)
        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.batteryLevel = 95;

        mBatteryService.update(h);
        waitForHandlerToExecute();

        // Should not be notified
        assertThat(listener.mNotificationCount).isEqualTo(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testUnregisterBatteryStateChangedListener_stopsNotifications()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);
        waitForHandlerToExecute();

        // Unregister
        boolean result = registrar.unregisterBatteryStateChangedListener(listener);
        assertThat(result).isTrue();

        // Clear initial notification
        listener.reset(1);

        // Update battery level
        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.batteryLevel = 95;

        mBatteryService.update(h);
        waitForHandlerToExecute();

        // Should not be notified
        assertThat(listener.mNotificationCount).isEqualTo(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterBatteryStateChangedListener_receivesInitialState_allProperties()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        boolean result = registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL | BatteryStateFlags.FLAG_BATTERY_STATUS
                | BatteryStateFlags.FLAG_PLUGGED_IN | BatteryStateFlags.FLAG_PLUGGED_TYPE,
                listener);

        assertThat(result).isTrue();
        assertThat(listener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener.mLastBatteryState.getBatteryLevel()).isEqualTo(100);
        // BATTERY_STATUS_FULL
        assertThat(listener.mLastBatteryState.getBatteryStatus())
                .isEqualTo(BatteryManager.BATTERY_STATUS_FULL);
        assertThat(listener.mLastBatteryState.isPluggedIn()).isFalse();
        assertThat(listener.mLastBatteryState.getPluggedType())
                .isEqualTo(BatteryManager.BATTERY_PLUGGED_NONE);
        assertThat(listener.mLastFlagStateChanged).isEqualTo(
                BatteryStateFlags.FLAG_BATTERY_LEVEL | BatteryStateFlags.FLAG_BATTERY_STATUS
                | BatteryStateFlags.FLAG_PLUGGED_IN | BatteryStateFlags.FLAG_PLUGGED_TYPE);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testBatteryStateChanged_notifiesInterestedListeners_pluggedType()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_PLUGGED_TYPE,
                listener);
        waitForHandlerToExecute();

        // Clear initial notification
        listener.reset(1);

        // Update plug type to USB online
        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.chargerUsbOnline = true;

        mBatteryService.update(h);
        waitForHandlerToExecute();

        assertThat(listener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener.mLastBatteryState.getPluggedType())
                .isEqualTo(BatteryManager.BATTERY_PLUGGED_USB);
        assertThat(listener.mLastFlagStateChanged).isEqualTo(BatteryStateFlags.FLAG_PLUGGED_TYPE);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testBatteryStateChanged_doesNotNotifyUninterestedListeners_pluggedType()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);
        waitForHandlerToExecute();

        // Clear initial notification
        listener.reset(1);

        // Update plug type to USB online (battery level remains 100)
        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.chargerUsbOnline = true;

        mBatteryService.update(h);
        waitForHandlerToExecute();

        // Listener registered only for battery level must not be notified on plug type change
        assertThat(listener.mNotificationCount).isEqualTo(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterMultipleListeners_sameProperty_bothReceiveNotifications()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener1 = new MockBatteryStateListener();
        MockBatteryStateListener listener2 = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener1);
        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener2);
        waitForHandlerToExecute();

        // Clear initial notifications
        listener1.reset(1);
        listener2.reset(1);

        // Update battery level
        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.batteryLevel = 95;

        mBatteryService.update(h);
        waitForHandlerToExecute();

        assertThat(listener1.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener2.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener1.mLastBatteryState.getBatteryLevel()).isEqualTo(95);
        assertThat(listener2.mLastBatteryState.getBatteryLevel()).isEqualTo(95);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterMultipleListeners_differentProperties_receivesCorrectly()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener levelListener = new MockBatteryStateListener();
        MockBatteryStateListener plugListener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                levelListener);
        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_PLUGGED_TYPE,
                plugListener);
        waitForHandlerToExecute();

        // Level update triggers levelListener
        levelListener.reset(1);
        plugListener.reset(1);

        HealthInfo h1 = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h1.batteryLevel = 90;
        mBatteryService.update(h1);
        waitForHandlerToExecute();

        assertThat(levelListener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(levelListener.mLastBatteryState.getBatteryLevel()).isEqualTo(90);
        // plugListener must not be notified on battery level change
        assertThat(plugListener.mNotificationCount).isEqualTo(0);

        // Plug type update triggers plugListener
        levelListener.reset(1);
        plugListener.reset(1);

        HealthInfo h2 = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h2.batteryLevel = 90;
        h2.chargerUsbOnline = true;
        mBatteryService.update(h2);
        waitForHandlerToExecute();

        assertThat(plugListener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(plugListener.mLastBatteryState.getPluggedType())
                .isEqualTo(BatteryManager.BATTERY_PLUGGED_USB);
        assertThat(levelListener.mNotificationCount).isEqualTo(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterSameListener_differentProperties_updatesFilterMask()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        // Register initially for level
        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);
        waitForHandlerToExecute();

        // Re-register for plug type
        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_PLUGGED_TYPE,
                listener);
        waitForHandlerToExecute();

        listener.reset(1);

        // Update plug type (should be notified because listener is now registered for it)
        HealthInfo h1 = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h1.chargerUsbOnline = true;
        mBatteryService.update(h1);
        waitForHandlerToExecute();

        assertThat(listener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener.mLastBatteryState.getPluggedType())
                .isEqualTo(BatteryManager.BATTERY_PLUGGED_USB);

        // Update battery level (should NOT be notified because level filter is removed/replaced)
        listener.reset(1);
        HealthInfo h2 = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h2.chargerUsbOnline = true;
        h2.batteryLevel = 85;
        mBatteryService.update(h2);
        waitForHandlerToExecute();

        assertThat(listener.mNotificationCount).isEqualTo(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterSameListener_sameProperties_updatesRegistration()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        // First registration
        boolean result1 = registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);
        assertThat(result1).isTrue();
        waitForHandlerToExecute();

        // Clear initial notification
        listener.reset(1);

        // Second registration for same property
        boolean result2 = registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);
        // RemoteCallbackList.register returns true if it updates cookie
        assertThat(result2).isTrue();
        waitForHandlerToExecute();

        // Should receive initial callback again
        assertThat(listener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener.mLastBatteryState.getBatteryLevel()).isEqualTo(100);

        // Clear notification
        listener.reset(1);

        // Update battery level
        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.batteryLevel = 90;
        mBatteryService.update(h);
        waitForHandlerToExecute();

        // Should be notified (wait and verify we get exactly 1 callback)
        assertThat(listener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener.mLastBatteryState.getBatteryLevel()).isEqualTo(90);
        assertThat(listener.mNotificationCount).isEqualTo(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterListener_nullListener_throwsNPE() throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        try {
            registrar.registerBatteryStateChangedListener(
                    BatteryStateFlags.FLAG_BATTERY_LEVEL, null);
            fail("Expected NullPointerException");
        } catch (NullPointerException expected) {
            // Success
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testUnregisterListener_nullListener_throwsNPE() throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        try {
            registrar.unregisterBatteryStateChangedListener(null);
            fail("Expected NullPointerException");
        } catch (NullPointerException expected) {
            // Success
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterListener_noHealthInfo_receivesNegativeLevel() throws Exception {
        HandlerThread thread = new HandlerThread("BatteryServiceTest-NoHealth");
        thread.start();
        try {
            BatteryService service = new BatteryService(mContextMock, thread.getLooper());
            IBatteryPropertiesRegistrar registrar =
                    service.new BatteryPropertiesRegistrar();
            MockBatteryStateListener listener = new MockBatteryStateListener();

            boolean result = registrar.registerBatteryStateChangedListener(
                    BatteryStateFlags.FLAG_BATTERY_LEVEL, listener);

            assertThat(result).isTrue();
            assertThat(listener.await(HANDLER_IDLE_TIME_MS)).isTrue();
            assertThat(listener.mLastBatteryState.getBatteryLevel()).isEqualTo(-1);
        } finally {
            thread.quitSafely();
        }
    }

    @Test
    @EnableFlags({
            Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER,
            Flags.FLAG_REMOTE_CALLBACK_LIST_DEADLOCK_RESOLUTION,
            Flags.FLAG_REMOTE_CALLBACK_LIST_UNFROZEN_CALLBACK
    })
    public void testFrozenListener_noBatteryChange_noNotificationOnUnfreeze() throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);
        waitForHandlerToExecute();

        // Clear initial notification
        listener.reset(1);

        // Freeze the listener
        listener.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);
        waitForHandlerToExecute();

        // Unfreeze the listener
        listener.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);
        waitForHandlerToExecute();

        // Listener should not be notified since the state did not change
        assertThat(listener.mNotificationCount).isEqualTo(0);
    }

    @Test
    @EnableFlags({
            Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER,
            Flags.FLAG_REMOTE_CALLBACK_LIST_DEADLOCK_RESOLUTION,
            Flags.FLAG_REMOTE_CALLBACK_LIST_UNFROZEN_CALLBACK
    })
    public void testFrozenListener_batteryChangedWhileFrozen_oneNotificationOnUnfreeze()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);
        waitForHandlerToExecute();

        // Clear initial notification
        listener.reset(1);

        // Freeze the listener
        listener.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);
        waitForHandlerToExecute();

        // Update battery level while frozen
        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.batteryLevel = 90;
        mBatteryService.update(h);
        waitForHandlerToExecute();

        // Verification: listener must not be notified while frozen
        assertThat(listener.mNotificationCount).isEqualTo(0);

        // Unfreeze the listener
        listener.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);
        waitForHandlerToExecute();

        // Listener should be notified exactly once with the new state
        assertThat(listener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(listener.mLastBatteryState.getBatteryLevel()).isEqualTo(90);
        assertThat(listener.mNotificationCount).isEqualTo(1);
    }

    @Test
    @EnableFlags({
            Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER,
            Flags.FLAG_REMOTE_CALLBACK_LIST_DEADLOCK_RESOLUTION,
            Flags.FLAG_REMOTE_CALLBACK_LIST_UNFROZEN_CALLBACK
    })
    public void testFrozenListener_unsubscribedPropertyChangedWhileFrozen_noNotificationOnUnfreeze()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener levelListener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                levelListener);
        waitForHandlerToExecute();

        // Clear initial notification
        levelListener.reset(1);

        // Freeze the listener
        levelListener.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);
        waitForHandlerToExecute();

        // Update plug type while frozen (battery level remains unchanged at 100)
        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.chargerUsbOnline = true;
        mBatteryService.update(h);
        waitForHandlerToExecute();

        // Verification: listener must not be notified while frozen
        assertThat(levelListener.mNotificationCount).isEqualTo(0);

        // Unfreeze the listener
        levelListener.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);
        waitForHandlerToExecute();

        // Listener should not be notified since its subscribed property (level) didn't change
        assertThat(levelListener.mNotificationCount).isEqualTo(0);
    }

    @Test
    @EnableFlags({
            Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER,
            Flags.FLAG_REMOTE_CALLBACK_LIST_DEADLOCK_RESOLUTION,
            Flags.FLAG_REMOTE_CALLBACK_LIST_UNFROZEN_CALLBACK
    })
    public void testFrozenListener_stateRevertsWhileFrozen_noNotificationOnUnfreeze()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                listener);
        waitForHandlerToExecute();

        // Clear initial notification (initial level = 100)
        listener.reset(1);

        // Freeze the listener
        listener.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);
        waitForHandlerToExecute();

        // Update battery level to 90 while frozen
        HealthInfo h1 = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h1.batteryLevel = 90;
        mBatteryService.update(h1);
        waitForHandlerToExecute();

        // Update battery level back to 100 while still frozen
        HealthInfo h2 = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h2.batteryLevel = 100;
        mBatteryService.update(h2);
        waitForHandlerToExecute();

        // Verification: listener must not be notified while frozen
        assertThat(listener.mNotificationCount).isEqualTo(0);

        // Unfreeze the listener
        listener.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);
        waitForHandlerToExecute();

        // Listener should not be notified because state reverted to last delivered state
        assertThat(listener.mNotificationCount).isEqualTo(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterListener_afterPriorUpdate_notNotifiedOnOtherPropertyUpdates()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener levelListener = new MockBatteryStateListener();
        MockBatteryStateListener plugListener = new MockBatteryStateListener();

        // T=0: Initial state is set via an update (plug USB in, level=100)
        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL,
                levelListener);
        waitForHandlerToExecute();
        levelListener.reset(1);

        HealthInfo h0 = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h0.chargerUsbOnline = true;
        mBatteryService.update(h0);
        waitForHandlerToExecute();

        // T=1: plugListener registers after plug type was already updated to USB
        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_PLUGGED_TYPE,
                plugListener);
        waitForHandlerToExecute();

        // plugListener gets initial notification at T=1 reflecting current USB plug type
        assertThat(plugListener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(plugListener.mLastBatteryState.getPluggedType())
                .isEqualTo(BatteryManager.BATTERY_PLUGGED_USB);
        plugListener.reset(1);
        levelListener.reset(1);

        // T=2: Battery level changes to 85 (plug type unchanged as USB)
        HealthInfo h2 = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h2.chargerUsbOnline = true;
        h2.batteryLevel = 85;
        mBatteryService.update(h2);
        waitForHandlerToExecute();

        // levelListener receives the level update
        assertThat(levelListener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(levelListener.mLastBatteryState.getBatteryLevel()).isEqualTo(85);

        // plugListener must NOT be notified since plug type has not changed since T=1
        assertThat(plugListener.mNotificationCount).isEqualTo(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisterListener_duringInFlightUpdate_doesNotReceiveUnnecessaryBroadcast()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener l2 = new MockBatteryStateListener();

        CountDownLatch l1ReceivedBroadcast = new CountDownLatch(1);
        CountDownLatch l2Registered = new CountDownLatch(1);
        AtomicInteger l1Count = new AtomicInteger(0);

        IBatteryStateListener l1 = new IBatteryStateListener.Stub() {
            @Override
            public void onStateChanged(int flags, BatteryState state) {
                l1Count.incrementAndGet();
                if (state.getBatteryLevel() == 90) {
                    // Signal that update is in flight and L1 received it
                    l1ReceivedBroadcast.countDown();
                    try {
                        // Hold L1's callback until L2 completes registration
                        l2Registered.await(HANDLER_IDLE_TIME_MS, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        };

        // 1. L1 registers initially (initial level = 100)
        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL, l1);
        waitForHandlerToExecute();
        assertThat(l1Count.get()).isEqualTo(1); // Baseline initial state

        // 2. Dispatch update (100 -> 90) on a cached thread pool
        ExecutorService executor = Executors.newCachedThreadPool();
        try {
            Future<?> updateFuture = executor.submit(() -> {
                HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                        CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH,
                        CURRENT_MAX_CHARGING_CURRENT);
                h.batteryLevel = 90;
                mBatteryService.update(h);
            });

            // Wait until update is actively in flight and L1 is processing the 90% broadcast
            assertThat(l1ReceivedBroadcast.await(HANDLER_IDLE_TIME_MS, TimeUnit.MILLISECONDS))
                    .isTrue();

            // 3. Register L2 WHILE the update broadcast is in flight
            registrar.registerBatteryStateChangedListener(
                    BatteryStateFlags.FLAG_BATTERY_LEVEL, l2);

            // Signal L1 to finish the in-flight broadcast so update() releases mLock
            l2Registered.countDown();
            updateFuture.get(5, TimeUnit.SECONDS);
            waitForHandlerToExecute();

            // L2 receives its initial state (90%)
            assertThat(l2.await(HANDLER_IDLE_TIME_MS)).isTrue();
            assertThat(l2.mLastBatteryState.getBatteryLevel()).isEqualTo(90);

            // L1 processed exactly 1 update broadcast (total 2 including init)
            assertThat(l1Count.get()).isEqualTo(2);

            // L2 did NOT receive an unnecessary broadcast from the in-flight update
            assertThat(l2.mNotificationCount).isEqualTo(1);

            // 4. Subsequent update (90 -> 80) notifies both listeners
            l2.reset(1);
            HealthInfo h2 = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                    CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH,
                    CURRENT_MAX_CHARGING_CURRENT);
            h2.batteryLevel = 80;
            mBatteryService.update(h2);
            waitForHandlerToExecute();

            assertThat(l1Count.get()).isEqualTo(3);
            assertThat(l2.await(HANDLER_IDLE_TIME_MS)).isTrue();
            assertThat(l2.mLastBatteryState.getBatteryLevel()).isEqualTo(80);
            assertThat(l2.mNotificationCount).isEqualTo(1);
        } finally {
            l2Registered.countDown(); // Ensure thread never hangs on failure
            executor.shutdownNow();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testCallback_reentrantCallToService_doesNotDeadlock() throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean reentrantSuccess = new AtomicBoolean(false);

        IBatteryStateListener listener = new IBatteryStateListener.Stub() {
            @Override
            public void onStateChanged(int flags, BatteryState state) throws RemoteException {
                try {
                    // Re-entrant property query (acquires mLock internally in BatteryService)
                    BatteryProperty prop = new BatteryProperty();
                    int res = registrar.getProperty(
                            BatteryManager.BATTERY_PROPERTY_PLUGGED_IN, prop);

                    // Re-entrant unregistration
                    boolean unreg = registrar.unregisterBatteryStateChangedListener(this);

                    if (res == 0 && unreg) {
                        reentrantSuccess.set(true);
                    }
                } finally {
                    latch.countDown();
                }
            }
        };

        boolean registered = registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL, listener);
        assertThat(registered).isTrue();

        assertThat(latch.await(HANDLER_IDLE_TIME_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(reentrantSuccess.get()).isTrue();
    }

    /**
     * Verifies that a registered listener receives sequential updates in strict FIFO
     * monotonically decreasing order.
     */
    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testRegisteredListener_receivesUpdatesInStrictOrdering() throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();

        final int numUpdates = 20;
        final List<Integer> receivedLevels = Collections.synchronizedList(new ArrayList<>());

        IBatteryStateListener listener = new IBatteryStateListener.Stub() {
            @Override
            public void onStateChanged(int flags, BatteryState state) {
                receivedLevels.add(state.getBatteryLevel());
            }
        };

        // 1. Register listener first and settle the initial snapshot callback
        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL, listener);
        waitForHandlerToExecute();
        receivedLevels.clear();

        // 2. Stream updates with strictly decreasing battery levels
        for (int i = 1; i <= numUpdates; i++) {
            HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE,
                    CURRENT_BATTERY_TEMP, CURRENT_CHARGE_COUNTER,
                    CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
            h.batteryLevel = 100 - i;
            mBatteryService.update(h);
        }
        waitForHandlerToExecute();

        // 3. Verify strict monotonic ordering across all received updates and final convergence
        synchronized (receivedLevels) {
            assertThat(receivedLevels).isNotEmpty();
            for (int i = 1; i < receivedLevels.size(); i++) {
                assertThat(receivedLevels.get(i)).isAtMost(receivedLevels.get(i - 1));
            }
            assertThat(receivedLevels.get(receivedLevels.size() - 1))
                    .isEqualTo(100 - numUpdates);
        }
    }

    /**
     * Verifies that registering a listener concurrently while updates are actively streaming
     * is thread-safe and guarantees convergence to the final state.
     */
    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testConcurrentRegisterAndUpdate_convergesToFinalState() throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();

        final int numUpdates = 20;
        final List<Integer> receivedLevels = Collections.synchronizedList(new ArrayList<>());

        IBatteryStateListener listener = new IBatteryStateListener.Stub() {
            @Override
            public void onStateChanged(int flags, BatteryState state) {
                receivedLevels.add(state.getBatteryLevel());
            }
        };

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch startLatch = new CountDownLatch(1);

            // Thread 1: Register listener concurrently
            Future<?> regFuture = executor.submit(() -> {
                try {
                    startLatch.await();
                    registrar.registerBatteryStateChangedListener(
                            BatteryStateFlags.FLAG_BATTERY_LEVEL, listener);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            // Thread 2: Rapid updates running concurrently
            Future<?> updateFuture = executor.submit(() -> {
                try {
                    startLatch.await();
                    for (int i = 1; i <= numUpdates; i++) {
                        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE,
                                CURRENT_BATTERY_TEMP, CURRENT_CHARGE_COUNTER,
                                CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
                        h.batteryLevel = 100 - i;
                        mBatteryService.update(h);
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            startLatch.countDown();
            regFuture.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            updateFuture.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            waitForHandlerToExecute();

            // Verify concurrency guarantees:
            synchronized (receivedLevels) {
                assertThat(receivedLevels).isNotEmpty();

                // 1. Data integrity: all received values must be within valid bounds [80, 100]
                for (int level : receivedLevels) {
                    assertThat(level).isAtLeast(100 - numUpdates);
                    assertThat(level).isAtMost(100);
                }

                // 2. Final state convergence: last delivered state MUST be final update (80)
                assertThat(receivedLevels.get(receivedLevels.size() - 1))
                        .isEqualTo(100 - numUpdates);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testConcurrentUnregisterDuringBroadcast_threadSafe() throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL, listener);
        waitForHandlerToExecute();

        listener.reset(1);

        CountDownLatch broadcastEnteredLatch = new CountDownLatch(1);
        CountDownLatch unregisterDoneLatch = new CountDownLatch(1);
        listener.mOnStateChangedCallback = () -> {
            broadcastEnteredLatch.countDown();
            try {
                unregisterDoneLatch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            // Thread 2: Unregister while broadcast loop is actively executing onStateChanged
            Future<?> unregisterFuture = executor.submit(() -> {
                try {
                    assertThat(broadcastEnteredLatch.await(
                            TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                    registrar.unregisterBatteryStateChangedListener(listener);
                    unregisterDoneLatch.countDown();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            // Trigger update on Handler thread to start broadcast
            HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                    CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
            h.batteryLevel = 77;
            mBatteryService.update(h);

            unregisterFuture.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            waitForHandlerToExecute();

            int finalCount = listener.mNotificationCount;
            assertThat(finalCount).isEqualTo(1);

            // Trigger another update to ensure zero subsequent callbacks
            HealthInfo postUnreg = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                    CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
            postUnreg.batteryLevel = 10;
            mBatteryService.update(postUnreg);
            waitForHandlerToExecute();

            assertThat(listener.mNotificationCount).isEqualTo(finalCount);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testConcurrentMultiThreadedRegistrationAndUnregistration_allSucceed()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();

        final int numThreads = 8;
        final int iterations = 15;
        final ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(numThreads);
        final AtomicInteger successCount = new AtomicInteger(0);
        final ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();

        try {
            for (int i = 0; i < numThreads; i++) {
                executor.execute(() -> {
                    MockBatteryStateListener listener = new MockBatteryStateListener();
                    try {
                        startLatch.await();
                        for (int j = 0; j < iterations; j++) {
                            registrar.registerBatteryStateChangedListener(
                                    BatteryStateFlags.FLAG_BATTERY_LEVEL, listener);
                            registrar.unregisterBatteryStateChangedListener(listener);
                        }
                        successCount.incrementAndGet();
                    } catch (Throwable t) {
                        errors.add(t);
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            startLatch.countDown();
            assertThat(doneLatch.await(5, TimeUnit.SECONDS)).isTrue();
            waitForHandlerToExecute();
            assertThat(errors).isEmpty();
            assertThat(successCount.get()).isEqualTo(numThreads);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @EnableFlags({
            Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER,
            Flags.FLAG_REMOTE_CALLBACK_LIST_DEADLOCK_RESOLUTION,
            Flags.FLAG_REMOTE_CALLBACK_LIST_UNFROZEN_CALLBACK
    })
    public void testConcurrentUnfreezeAndUnregister_noDeadlock() throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        MockBatteryStateListener listener = new MockBatteryStateListener();

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL, listener);
        waitForHandlerToExecute();

        listener.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);
        waitForHandlerToExecute();

        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.batteryLevel = 88;
        mBatteryService.update(h);
        waitForHandlerToExecute();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch readyLatch = new CountDownLatch(2);

            Future<?> unfreezeFuture = executor.submit(() -> {
                readyLatch.countDown();
                try {
                    readyLatch.await();
                    listener.triggerFrozenStateChange(
                            IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            Future<?> unregisterFuture = executor.submit(() -> {
                readyLatch.countDown();
                try {
                    readyLatch.await();
                    registrar.unregisterBatteryStateChangedListener(listener);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            unfreezeFuture.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            unregisterFuture.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            waitForHandlerToExecute();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testListenerDead_remoteExceptionHandledGracefully() throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();

        MockBatteryStateListener normalListener = new MockBatteryStateListener();
        IBatteryStateListener dyingListener = new IBatteryStateListener.Stub() {
            @Override
            public void onStateChanged(int flags, BatteryState state) throws RemoteException {
                throw new RemoteException("Simulated binder process death");
            }
        };

        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL, dyingListener);
        registrar.registerBatteryStateChangedListener(
                BatteryStateFlags.FLAG_BATTERY_LEVEL, normalListener);
        waitForHandlerToExecute();

        normalListener.reset(1);

        HealthInfo h = createHealthInfo(CURRENT_BATTERY_VOLTAGE, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT);
        h.batteryLevel = 80;
        mBatteryService.update(h);
        waitForHandlerToExecute();

        assertThat(normalListener.await(HANDLER_IDLE_TIME_MS)).isTrue();
        assertThat(normalListener.mLastBatteryState.getBatteryLevel()).isEqualTo(80);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testBatteryPropertiesRegistrar_getBatteryState_privilegedCaller_returnsFullState()
            throws Exception {
        when(mContextMock.checkCallingOrSelfPermission(
                android.Manifest.permission.BATTERY_STATS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();

        HealthInfo h = new HealthInfo();
        h.batteryLevel = 85;
        h.batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING;
        h.batteryPresent = true;
        mBatteryService.update(h);
        waitForHandlerToExecute();

        BatteryState state = registrar.getBatteryState();
        assertThat(state).isNotNull();
        assertThat(state.getBatteryLevel()).isEqualTo(85);
        assertThat(state.getBatteryStatus()).isEqualTo(BatteryManager.BATTERY_STATUS_CHARGING);
        assertThat(state.isStateUnknown()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testBatteryPropertiesRegistrar_getBatteryState_unprivileged_returnsPublicOnly()
            throws Exception {
        when(mContextMock.checkCallingOrSelfPermission(
                android.Manifest.permission.BATTERY_STATS))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();

        HealthInfo h = new HealthInfo();
        h.batteryLevel = 85;
        h.batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING;
        h.batteryPresent = true;
        mBatteryService.update(h);
        waitForHandlerToExecute();

        BatteryState state = registrar.getBatteryState();
        assertThat(state).isNotNull();
        // Public unprivileged properties are populated
        assertThat(state.getBatteryLevel()).isEqualTo(85);
        assertThat(state.getBatteryStatus()).isEqualTo(BatteryManager.BATTERY_STATUS_CHARGING);
        // Privileged properties are not populated
        assertThat(state.isPluggedIn()).isFalse();
        assertThat(state.isBatteryDefenderActive()).isFalse();
        assertThat(state.getPluggedType()).isEqualTo(0);
    }

    @Test
    @DisableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testBatteryPropertiesRegistrar_getBatteryState_flagDisabled_returnsNull()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();
        assertThat(registrar.getBatteryState()).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    public void testBatteryPropertiesRegistrar_getPropertyAndBatteryState_permissionParity()
            throws Exception {
        IBatteryPropertiesRegistrar registrar =
                mBatteryService.getBatteryPropertiesRegistrarForTest();

        HealthInfo h = new HealthInfo();
        h.batteryLevel = 90;
        h.batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING;
        h.batteryPresent = true;
        mBatteryService.update(h);
        waitForHandlerToExecute();

        // 1. Test unprivileged caller: BATTERY_STATS denied
        when(mContextMock.checkCallingOrSelfPermission(
                android.Manifest.permission.BATTERY_STATS))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        ExtendedMockito.doThrow(new SecurityException())
                .when(mContextMock).enforceCallingPermission(
                        eq(android.Manifest.permission.BATTERY_STATS), any());

        BatteryState unprivilegedState = registrar.getBatteryState();
        assertThat(unprivilegedState).isNotNull();
        assertThat(unprivilegedState.getBatteryLevel()).isEqualTo(90);
        assertThat(unprivilegedState.getBatteryStatus())
                .isEqualTo(BatteryManager.BATTERY_STATUS_CHARGING);
        assertThat(unprivilegedState.isPluggedIn()).isFalse();
        assertThat(unprivilegedState.getPluggedType()).isEqualTo(0);

        // Verify getProperty parity for unprivileged caller
        BatteryProperty prop = new BatteryProperty();
        assertThrows(SecurityException.class, () ->
                registrar.getProperty(BatteryManager.BATTERY_PROPERTY_PLUGGED_IN, prop));
        assertThrows(SecurityException.class, () ->
                registrar.getProperty(BatteryManager.BATTERY_PROPERTY_PLUGGED_TYPE, prop));

        // 2. Test privileged caller: BATTERY_STATS granted
        when(mContextMock.checkCallingOrSelfPermission(
                android.Manifest.permission.BATTERY_STATS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        ExtendedMockito.doNothing()
                .when(mContextMock).enforceCallingPermission(
                        eq(android.Manifest.permission.BATTERY_STATS), any());

        BatteryState privilegedState = registrar.getBatteryState();
        assertThat(privilegedState).isNotNull();
        assertThat(privilegedState.getBatteryLevel()).isEqualTo(90);
        assertThat(privilegedState.getBatteryStatus())
                .isEqualTo(BatteryManager.BATTERY_STATUS_CHARGING);

        // Verify getProperty succeeds for privileged caller
        assertThat(registrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_PLUGGED_IN, prop)).isEqualTo(0);
        assertThat(registrar.getProperty(
                BatteryManager.BATTERY_PROPERTY_PLUGGED_TYPE, prop)).isEqualTo(0);
    }
}
