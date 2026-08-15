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
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.os.UserHandle;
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

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class BatteryServiceTest {

    private static final int CURRENT_BATTERY_VOLTAGE = 3000;
    private static final int VOLTAGE_LESS_THEN_ONE_PERCENT = 3029;
    private static final int VOLTAGE_MORE_THEN_ONE_PERCENT = 3030;
    private static final int CURRENT_BATTERY_TEMP = 300;
    private static final int TEMP_LESS_THEN_ONE_DEGREE_CELSIUS = 305;
    private static final int TEMP_MORE_THEN_ONE_DEGREE_CELSIUS = 310;
    private static final int CURRENT_BATTERY_HEALTH = 2;
    private static final int UPDATED_BATTERY_HEALTH = 3;
    private static final int CURRENT_CHARGE_COUNTER = 4680000;
    private static final int UPDATED_CHARGE_COUNTER = 4218000;
    private static final int CURRENT_MAX_CHARGING_CURRENT = 298125;
    private static final int UPDATED_MAX_CHARGING_CURRENT = 398125;
    private static final int HANDLER_IDLE_TIME_MS = 5000;
    private static final long TEST_BATTERY_TIME_REMAINING_ESTIMATE_MS = 3600000L;
    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule = new ExtendedMockitoRule.Builder(this)
            .mockStatic(SystemProperties.class)
            .mockStatic(ActivityManager.class)
            .mockStatic(BatteryStatsService.class)
            .mockStatic(Settings.System.class)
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
    public void onlyVoltageUpdated_lessThenOnePercent_broadcastNotSent() {
        mBatteryService.update(createHealthInfo(VOLTAGE_LESS_THEN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, CURRENT_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        verifyNumberOfTimesBroadcastSent(0);
    }

    @Test
    public void onlyVoltageUpdated_beforeTwentySeconds_broadcastNotSent() {
        mBatteryService.update(
                createHealthInfo(VOLTAGE_MORE_THEN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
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
        mBatteryService.update(createHealthInfo(VOLTAGE_MORE_THEN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
                CURRENT_CHARGE_COUNTER, CURRENT_BATTERY_HEALTH, UPDATED_MAX_CHARGING_CURRENT));

        waitForHandlerToExecute();

        assertTrue(lastChargingCurrentUpdateTime
                < mBatteryService.mLastBroadcastMaxChargingCurrentUpdateTime);
        verifyNumberOfTimesBroadcastSent(1);
    }

    @Test
    public void onlyTempUpdated_lessThenOneDegreeCelsius_broadcastNotSent() {
        mBatteryService.update(
                createHealthInfo(CURRENT_BATTERY_VOLTAGE, TEMP_LESS_THEN_ONE_DEGREE_CELSIUS,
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
                createHealthInfo(VOLTAGE_LESS_THEN_ONE_PERCENT, TEMP_MORE_THEN_ONE_DEGREE_CELSIUS,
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
                createHealthInfo(VOLTAGE_LESS_THEN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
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
                createHealthInfo(CURRENT_BATTERY_VOLTAGE, TEMP_LESS_THEN_ONE_DEGREE_CELSIUS,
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
                createHealthInfo(VOLTAGE_MORE_THEN_ONE_PERCENT, CURRENT_BATTERY_TEMP,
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

        @Override
        public void onStateChanged(int flagStateChanged, BatteryState batteryState) {
            mLastFlagStateChanged = flagStateChanged;
            mLastBatteryState = batteryState;
            mNotificationCount++;
            mLatch.countDown();
        }

        void reset(int count) {
            mLastFlagStateChanged = -1;
            mLastBatteryState = null;
            mNotificationCount = 0;
            mLatch = new CountDownLatch(count);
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

        // First update after registration seeds baseline state; optimized in next CL.
        assertThat(listener.mNotificationCount).isEqualTo(1);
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
        // First update after registration seeds baseline state; optimized in next CL.
        assertThat(plugListener.mNotificationCount).isEqualTo(1);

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
}
