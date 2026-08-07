/*
 * Copyright (C) 2008 The Android Open Source Project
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

package android.os;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.never;

import android.os.test.TestLooper;
import android.view.Display;
import java.util.function.LongSupplier;
import java.lang.ref.WeakReference;
import java.lang.ref.ReferenceQueue;

import android.content.Context;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.ravenwood.RavenwoodRule;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.uiautomator.UiDevice;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import android.content.res.Resources;

import java.lang.reflect.Field;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood(blockedBy = PowerManager.class)
public class PowerManagerTest {

    private static final String TAG = "PowerManagerTest";
    private Context mContext;
    private PowerManager mPm;
    private UiDevice mUiDevice;
    private Executor mExec = Executors.newSingleThreadExecutor();
    @Mock
    private PowerManager.OnThermalStatusChangedListener mStatusListener1;
    @Mock
    private PowerManager.OnThermalStatusChangedListener mStatusListener2;
    @Mock
    private PowerManager.OnThermalHeadroomChangedListener mHeadroomListener1;
    @Mock
    private PowerManager.OnThermalHeadroomChangedListener mHeadroomListener2;
    private static final long CALLBACK_TIMEOUT_MILLI_SEC = 5000;
    private native Parcel nativeObtainPowerSaveStateParcel(boolean batterySaverEnabled,
            boolean globalBatterySaverEnabled, int locationMode, int soundTriggerMode,
            float brightnessFactor);
    private native void nativeUnparcelAndVerifyPowerSaveState(Parcel parcel,
            boolean batterySaverEnabled, boolean globalBatterySaverEnabled,
            int locationMode, int soundTriggerMode, float brightnessFactor);
    private native Parcel nativeObtainBSPConfigParcel(BatterySaverPolicyConfig bs,
            String[] keys, String[] values);
    private native void nativeUnparcelAndVerifyBSPConfig(Parcel parcel, BatterySaverPolicyConfig bs,
            String[] keys, String[] values);

    static {
        if (!RavenwoodRule.isOnRavenwood()) {
            System.loadLibrary("powermanagertest_jni");
        }
    }

    // Required for RequiresFlagsEnabled and RequiresFlagsDisabled annotations to take effect.
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    /**
     * Setup any common data for the upcoming tests.
     */
    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mUiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mPm = (PowerManager) mContext.getSystemService(Context.POWER_SERVICE);
        mUiDevice.executeShellCommand("cmd thermalservice override-status 0");
    }

    /**
     * Reset data for the upcoming tests.
     */
    @After
    public void tearDown() throws Exception {
        mUiDevice.executeShellCommand("cmd thermalservice reset");
    }

    /**
     * Confirm that the setup is good.
     *
     * @throws Exception
     */
    @Test
    @SmallTest
    public void testPreconditions() throws Exception {
        assertNotNull(mPm);
    }

    /**
     * Confirm that we can create functional wakelocks.
     *
     * @throws Exception
     */
    @Test
    @SmallTest
    public void testNewWakeLock() throws Exception {
        PowerManager.WakeLock wl = mPm.newWakeLock(PowerManager.FULL_WAKE_LOCK, "FULL_WAKE_LOCK");
        doTestWakeLock(wl);

        wl = mPm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "SCREEN_BRIGHT_WAKE_LOCK");
        doTestWakeLock(wl);

        wl = mPm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "SCREEN_DIM_WAKE_LOCK");
        doTestWakeLock(wl);

        wl = mPm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PARTIAL_WAKE_LOCK");
        doTestWakeLock(wl);

        // TODO: Some sort of functional test (maybe not in the unit test here?)
        // that confirms that things are really happening e.g. screen power, keyboard power.
    }

    /**
     * Confirm that we can't create dysfunctional wakelocks.
     *
     * @throws Exception
     */
    @Test
    @SmallTest
    public void testBadNewWakeLock() throws Exception {
        final int badFlags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                            | PowerManager.SCREEN_DIM_WAKE_LOCK;
        // wrap in try because we want the error here
        try {
            PowerManager.WakeLock wl = mPm.newWakeLock(badFlags, "foo");
        } catch (IllegalArgumentException e) {
            return;
        }
        fail("Bad WakeLock flag was not caught.");
    }

    /**
     * Ensure that we can have work sources with work chains when uid is not set directly on work
     * source, and that this doesn't crash system server.
     *
     * @throws Exception
     */
    @Test
    @SmallTest
    public void testWakeLockWithWorkChains() throws Exception {
        PowerManager.WakeLock wakeLock = mPm.newWakeLock(
                PowerManager.SCREEN_DIM_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "TEST_LOCK");
        WorkSource workSource = new WorkSource();
        WorkSource.WorkChain workChain = workSource.createWorkChain();
        workChain.addNode(1000, "test");
        wakeLock.setWorkSource(workSource);

        doTestWakeLock(wakeLock);
    }

    /**
     * Apply a few tests to a wakelock to make sure it's healthy.
     *
     * @param wl The wakelock to be tested.
     */
    private void doTestWakeLock(PowerManager.WakeLock wl) {
        // First try simple acquire/release
        wl.acquire();
        assertTrue(wl.isHeld());
        wl.release();
        assertFalse(wl.isHeld());

        // Try ref-counted acquire/release
        wl.setReferenceCounted(true);
        wl.acquire();
        assertTrue(wl.isHeld());
        wl.acquire();
        assertTrue(wl.isHeld());
        wl.release();
        assertTrue(wl.isHeld());
        wl.release();
        assertFalse(wl.isHeld());

        // Try non-ref-counted
        wl.setReferenceCounted(false);
        wl.acquire();
        assertTrue(wl.isHeld());
        wl.acquire();
        assertTrue(wl.isHeld());
        wl.release();
        assertFalse(wl.isHeld());

        // TODO: Threaded test (needs handler) to make sure timed wakelocks work too
    }

    /**
     * Confirm that we can get thermal status.
     *
     * @throws Exception
     */
    @Test
    public void testGetThermalStatus() throws Exception {
        int status = 0;
        assertEquals(status, mPm.getCurrentThermalStatus());
        status = 3;
        mUiDevice.executeShellCommand("cmd thermalservice override-status "
                + Integer.toString(status));
        assertEquals(status, mPm.getCurrentThermalStatus());
    }

    /**
     * Confirm that we can add/remove thermal status listener.
     *
     * @throws Exception
     */
    @Test
    public void testThermalStatusCallback() throws Exception {
        // Initial override status is THERMAL_STATUS_NONE
        int status = PowerManager.THERMAL_STATUS_NONE;
        // Add listener1
        mPm.addThermalStatusListener(mExec, mStatusListener1);
        verify(mStatusListener1, timeout(CALLBACK_TIMEOUT_MILLI_SEC)
                .times(1)).onThermalStatusChanged(status);
        reset(mStatusListener1);
        status = PowerManager.THERMAL_STATUS_SEVERE;
        mUiDevice.executeShellCommand("cmd thermalservice override-status "
                + Integer.toString(status));
        verify(mStatusListener1, timeout(CALLBACK_TIMEOUT_MILLI_SEC)
                .times(1)).onThermalStatusChanged(status);
        reset(mStatusListener1);
        // Add listener1 again
        try {
            mPm.addThermalStatusListener(mStatusListener1);
            fail("Expected exception not thrown");
        } catch (IllegalArgumentException expectedException) {
        }
        // Add listener2 on main thread.
        mPm.addThermalStatusListener(mStatusListener2);
        verify(mStatusListener2, timeout(CALLBACK_TIMEOUT_MILLI_SEC)
            .times(1)).onThermalStatusChanged(status);
        reset(mStatusListener2);
        status = PowerManager.THERMAL_STATUS_MODERATE;
        mUiDevice.executeShellCommand("cmd thermalservice override-status "
                + Integer.toString(status));
        verify(mStatusListener1, timeout(CALLBACK_TIMEOUT_MILLI_SEC)
                .times(1)).onThermalStatusChanged(status);
        verify(mStatusListener2, timeout(CALLBACK_TIMEOUT_MILLI_SEC)
                .times(1)).onThermalStatusChanged(status);
        reset(mStatusListener1);
        reset(mStatusListener2);
        // Remove listener1
        mPm.removeThermalStatusListener(mStatusListener1);
        // Remove listener1 again
        try {
            mPm.removeThermalStatusListener(mStatusListener1);
            fail("Expected exception not thrown");
        } catch (IllegalArgumentException expectedException) {
        }
        status = PowerManager.THERMAL_STATUS_LIGHT;
        mUiDevice.executeShellCommand("cmd thermalservice override-status "
                + Integer.toString(status));
        verify(mStatusListener1, timeout(CALLBACK_TIMEOUT_MILLI_SEC)
                .times(0)).onThermalStatusChanged(status);
        verify(mStatusListener2, timeout(CALLBACK_TIMEOUT_MILLI_SEC)
                .times(1)).onThermalStatusChanged(status);
    }

    /**
     * Confirm that we can add/remove thermal headroom listener.
     */
    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ALLOW_THERMAL_THRESHOLDS_CALLBACK)
    public void testThermalHeadroomCallback() throws Exception {
        float headroom = mPm.getThermalHeadroom(0);
        // If the device doesn't support thermal headroom, return early
        if (Float.isNaN(headroom)) {
            return;
        }
        // Add listener1
        mPm.addThermalHeadroomListener(mExec, mHeadroomListener1);
        verify(mHeadroomListener1, timeout(CALLBACK_TIMEOUT_MILLI_SEC)
                .times(1)).onThermalHeadroomChanged(anyFloat(), anyFloat(), anyInt(), any());
        reset(mHeadroomListener1);
        // Add listener1 again
        try {
            mPm.addThermalHeadroomListener(mHeadroomListener1);
            fail("Expected exception not thrown");
        } catch (IllegalArgumentException expectedException) {
        }
        // Add listener2 on main thread.
        mPm.addThermalHeadroomListener(mHeadroomListener2);
        verify(mHeadroomListener2, timeout(CALLBACK_TIMEOUT_MILLI_SEC)
                .times(1)).onThermalHeadroomChanged(anyFloat(), anyFloat(), anyInt(), any());
        reset(mHeadroomListener2);
        // Remove listener1
        mPm.removeThermalHeadroomListener(mHeadroomListener1);
        // Remove listener1 again
        try {
            mPm.removeThermalHeadroomListener(mHeadroomListener1);
            fail("Expected exception not thrown");
        } catch (IllegalArgumentException expectedException) {
        }
    }

    @Test
    public void testGetThermalHeadroom() throws Exception {
        float headroom = mPm.getThermalHeadroom(0);
        // If the device doesn't support thermal headroom, return early
        if (Float.isNaN(headroom)) {
            return;
        }
        assertTrue("Expected non-negative headroom", headroom >= 0.0f);
        assertTrue("Expected reasonably small headroom", headroom < 10.0f);

        // Call again immediately to ensure rate limiting works
        headroom = mPm.getThermalHeadroom(0);
        assertTrue("Expected NaN because of rate limiting", Float.isNaN(headroom));

        // Sleep for a second before attempting to call again so as to not get rate limited
        Thread.sleep(1000);
        headroom = mPm.getThermalHeadroom(5);
        assertFalse("Expected data to still be available", Float.isNaN(headroom));
        assertTrue("Expected non-negative headroom", headroom >= 0.0f);
        assertTrue("Expected reasonably small headroom", headroom < 10.0f);
    }

    @Test
    public void testUserspaceRebootNotSupported_throwsUnsupportedOperationException() {
        // Can't use assumption framework with AndroidTestCase :(
        if (mPm.isRebootingUserspaceSupported()) {
            return;
        }
        try {
            mPm.reboot(PowerManager.REBOOT_USERSPACE);
            fail("UnsupportedOperationException not thrown");
        } catch (UnsupportedOperationException expected) {
        }
    }

    /**
     * Helper function to obtain a PowerSaveState as parcel from native, with
     * specified parameters, and verify the PowerSaveState object created from the parcel.
     */
    private void unparcelPowerSaveStateFromNativeAndVerify(boolean batterySaverEnabled,
            boolean globalBatterySaverEnabled, int locationMode, int soundTriggerMode,
            float brightnessFactor) {
        // Obtain PowerSaveState as parcel from native, with parameters.
        Parcel psParcel = nativeObtainPowerSaveStateParcel(batterySaverEnabled,
                 globalBatterySaverEnabled, locationMode, soundTriggerMode, brightnessFactor);
        // Verify the parcel.
        PowerSaveState ps = PowerSaveState.CREATOR.createFromParcel(psParcel);
        assertEquals(ps.batterySaverEnabled, batterySaverEnabled);
        assertEquals(ps.globalBatterySaverEnabled, globalBatterySaverEnabled);
        assertEquals(ps.locationMode, locationMode);
        assertEquals(ps.soundTriggerMode, soundTriggerMode);
        assertEquals(ps.brightnessFactor, brightnessFactor, 0.01f);
    }

    /**
     * Helper function to send a PowerSaveState as parcel to native, with
     * specified parameters. Native will verify the PowerSaveState in native is expected.
     */
    private void parcelPowerSaveStateToNativeAndVerify(boolean batterySaverEnabled,
            boolean globalBatterySaverEnabled, int locationMode, int soundTriggerMode,
            float brightnessFactor) {
        Parcel psParcel = Parcel.obtain();
        // PowerSaveState API blocks Builder.build(), generate a parcel instead of object.
        PowerSaveState ps = new PowerSaveState.Builder()
                .setBatterySaverEnabled(batterySaverEnabled)
                .setGlobalBatterySaverEnabled(globalBatterySaverEnabled)
                .setLocationMode(locationMode)
                .setBrightnessFactor(brightnessFactor).build();
        ps.writeToParcel(psParcel, 0 /* flags */);
        psParcel.setDataPosition(0);
        //Set the PowerSaveState as parcel to native and verify in native space.
        nativeUnparcelAndVerifyPowerSaveState(psParcel, batterySaverEnabled,
                globalBatterySaverEnabled, locationMode, soundTriggerMode, brightnessFactor);
    }

    /**
     * Helper function to obtain a BatterySaverPolicyConfig as parcel from native, with
     * specified parameters, and verify the BatterySaverPolicyConfig object created from the parcel.
     */
    private void unparcelBatterySaverPolicyFromNativeAndVerify(BatterySaverPolicyConfig bsIn) {
        // Obtain BatterySaverPolicyConfig as parcel from native, with parameters.
        String[] keys = bsIn.getDeviceSpecificSettings().keySet().toArray(
                    new String[bsIn.getDeviceSpecificSettings().keySet().size()]);
        String[] values = bsIn.getDeviceSpecificSettings().values().toArray(
                    new String[bsIn.getDeviceSpecificSettings().values().size()]);
        Parcel bsParcel = nativeObtainBSPConfigParcel(bsIn, keys, values);
        BatterySaverPolicyConfig bsOut =
                BatterySaverPolicyConfig.CREATOR.createFromParcel(bsParcel);
        assertEquals(bsIn.toString(), bsOut.toString());
    }

    /**
     * Helper function to send a BatterySaverPolicyConfig as parcel to native, with
     * specified parameters.
     * Native will verify BatterySaverPolicyConfig from native is expected.
     */
    private void parcelBatterySaverPolicyConfigToNativeAndVerify(BatterySaverPolicyConfig bsIn) {
        Parcel bsParcel = Parcel.obtain();
        bsIn.writeToParcel(bsParcel, 0 /* flags */);
        bsParcel.setDataPosition(0);
        // Set the BatterySaverPolicyConfig as parcel to native.
        String[] keys = bsIn.getDeviceSpecificSettings().keySet().toArray(
                    new String[bsIn.getDeviceSpecificSettings().keySet().size()]);
        String[] values = bsIn.getDeviceSpecificSettings().values().toArray(
                    new String[bsIn.getDeviceSpecificSettings().values().size()]);
        // Set the BatterySaverPolicyConfig as parcel to native and verify in native space.
        nativeUnparcelAndVerifyBSPConfig(bsParcel, bsIn, keys, values);
    }

    /**
     * Confirm that we can pass PowerSaveState from native to Java.
     *
     * @throws Exception
     */
    @Test
    public void testPowerSaveStateNativeToJava() {
        unparcelPowerSaveStateFromNativeAndVerify(false /* batterySaverEnabled */,
                false /* globalBatterySaverEnabled */,
                PowerManager.LOCATION_MODE_FOREGROUND_ONLY,
                PowerManager.SOUND_TRIGGER_MODE_CRITICAL_ONLY,
                0.3f /* brightnessFactor */);
        unparcelPowerSaveStateFromNativeAndVerify(true /* batterySaverEnabled */,
                true  /* globalBatterySaverEnabled */,
                PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF,
                PowerManager.SOUND_TRIGGER_MODE_ALL_DISABLED,
                0.5f /* brightnessFactor */);
    }

    /**
     * Confirm that we can pass PowerSaveState from Java to native.
     *
     * @throws Exception
     */
    @Test
    public void testSetPowerSaveStateJavaToNative() {
        parcelPowerSaveStateToNativeAndVerify(false /* batterySaverEnabled */,
                false /* globalBatterySaverEnabled */,
                PowerManager.LOCATION_MODE_FOREGROUND_ONLY,
                PowerManager.SOUND_TRIGGER_MODE_CRITICAL_ONLY,
                0.3f /* brightnessFactor */);
        parcelPowerSaveStateToNativeAndVerify(true /* batterySaverEnabled */,
                true  /* globalBatterySaverEnabled */,
                PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF,
                PowerManager.SOUND_TRIGGER_MODE_ALL_DISABLED,
                0.5f /* brightnessFactor */);
    }

    /**
     * Confirm that we can pass BatterySaverPolicyConfig from native to Java.
     *
     * @throws Exception
     */
    @Test
    public void testBatterySaverPolicyConfigNativeToJava() {
        BatterySaverPolicyConfig bs1 = new BatterySaverPolicyConfig.Builder()
                .setAdjustBrightnessFactor(0.55f)
                .setAdvertiseIsEnabled(true)
                .setDeferFullBackup(true)
                .setForceBackgroundCheck(true)
                .setLocationMode(PowerManager.LOCATION_MODE_FOREGROUND_ONLY).build();
        BatterySaverPolicyConfig bs2 = new BatterySaverPolicyConfig.Builder()
                .setAdjustBrightnessFactor(0.55f)
                .setAdvertiseIsEnabled(true)
                .setLocationMode(PowerManager.LOCATION_MODE_FOREGROUND_ONLY)
                .addDeviceSpecificSetting("Key1" /* key */, "Value1" /* value */)
                .addDeviceSpecificSetting("Key2" /* key */, "Value2" /* value */)
                .setDeferFullBackup(true).build();

        unparcelBatterySaverPolicyFromNativeAndVerify(bs1);
        unparcelBatterySaverPolicyFromNativeAndVerify(bs2);
    }

    /**
     * Confirm that we can pass BatterySaverPolicyConfig from Java to native.
     *
     * @throws Exception
     */
    @Test
    public void testBatterySaverPolicyConfigFromJavaToNative() {
        BatterySaverPolicyConfig bs1 = new BatterySaverPolicyConfig.Builder()
                .setAdjustBrightnessFactor(0.55f)
                .setAdvertiseIsEnabled(true)
                .setDeferFullBackup(true).build();
        BatterySaverPolicyConfig bs2 = new BatterySaverPolicyConfig.Builder()
                .setAdjustBrightnessFactor(0.55f)
                .setAdvertiseIsEnabled(true)
                .addDeviceSpecificSetting("Key1" /* key */, "Value1" /* value */)
                .addDeviceSpecificSetting("Key2" /* key */, "Value2" /* value */)
                .setDeferFullBackup(true).build();
        parcelBatterySaverPolicyConfigToNativeAndVerify(bs1);
        parcelBatterySaverPolicyConfigToNativeAndVerify(bs2);
    }

    @Test
    public void testBatterySaverSupported_isSupported() throws RemoteException {
        IPowerManager powerManager = mock(IPowerManager.class);
        PowerManager pm = new PowerManager(mContext, powerManager,
                mock(IThermalService.class),
                Handler.createAsync(Looper.getMainLooper()));
        when(powerManager.isBatterySaverSupported()).thenReturn(true);

        assertTrue(pm.isBatterySaverSupported());
    }

    @Test
    public void testBatterySaverSupported_isNotSupported() throws RemoteException {
        IPowerManager powerManager = mock(IPowerManager.class);
        PowerManager pm = new PowerManager(mContext, powerManager,
                mock(IThermalService.class),
                Handler.createAsync(Looper.getMainLooper()));
        when(powerManager.isBatterySaverSupported()).thenReturn(false);

        assertFalse(pm.isBatterySaverSupported());
    }
    /**
     * Confirm that SleepLock is not reference counted.
     * Note: Requires isHeld() to be visible for testing in PowerManager.SleepLock.
    */
    @Test
    @SmallTest
    public void testSleepLock_isNotReferenceCounted() throws Exception {
        Context mockContext = mock(Context.class);
        Resources mockResources = mock(Resources.class);
        IPowerManager mockService = mock(IPowerManager.class);
        IThermalService mockThermalService = mock(IThermalService.class);

        when(mockContext.getApplicationContext()).thenReturn(mockContext);
        when(mockContext.getResources()).thenReturn(mockResources);
        when(mockContext.getOpPackageName()).thenReturn("android");

        when(mockResources.getBoolean(
            com.android.internal.R.bool.config_allowPartialSleepWakeLocks))
            .thenReturn(true);

        when(mockResources.getInteger(
            com.android.internal.R.integer.config_maximumPartialSleepWakeLockDuration))
            .thenReturn(10000);

        PowerManager pm = new PowerManager(mockContext, mockService, mockThermalService,
                Handler.createAsync(Looper.getMainLooper()));

        PowerManager.SleepLock lock = pm.newSleepLock(0, "PowerManagerTestTag");

        lock.acquire(100);
        lock.acquire(100);
        lock.release();

        assertFalse("SleepLock should NOT be reference counted", lock.isHeld());
    }


    @Test
    public void testWakeLockTimeout() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testTimeout");

        // Acquire with 100ms timeout.
        wl.acquire(100);
        assertTrue(wl.isHeld());

        // Wait for it to expire.
        env.advanceTime(200);

        // Verify it was released.
        assertFalse(wl.isHeld());
    }

    @Test
    public void testWakeLockZeroTimeout() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testZeroTimeout");

        // Acquire with 0ms timeout.
        wl.acquire(0);
        assertTrue(wl.isHeld());

        // Wait for it to expire.
        env.advanceTime(0);

        // Verify it was released.
        assertFalse(wl.isHeld());
    }

    @Test
    public void testWakeLockNegativeTimeout() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testNegativeTimeout");

        // Acquire with negative timeout.
        wl.acquire(-100);
        assertTrue(wl.isHeld());

        // Wait for it to expire.
        env.advanceTime(0);

        // Verify it was released.
        assertFalse(wl.isHeld());
    }

    @Test
    public void testWakeLockZeroTimeout_nonRefCounted() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testZeroTimeout_nonRefCounted");
        wl.setReferenceCounted(false);

        // Acquire with 0ms timeout.
        wl.acquire(0);
        assertTrue(wl.isHeld());

        // Wait for it to expire.
        env.advanceTime(0);

        // Verify it was released.
        assertFalse(wl.isHeld());
    }

    @Test
    public void testWakeLockNegativeTimeout_nonRefCounted() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testNegativeTimeout_nonRefCounted");
        wl.setReferenceCounted(false);

        // Acquire with negative timeout.
        wl.acquire(-100);
        assertTrue(wl.isHeld());

        // Wait for it to expire.
        env.advanceTime(0);

        // Verify it was released.
        assertFalse(wl.isHeld());
    }

    @Test
    public void testWakeLockTimeoutReschedule() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testReschedule");
        wl.setReferenceCounted(false);

        // Acquire with 500ms timeout.
        wl.acquire(500);
        assertTrue(wl.isHeld());
        assertEquals(1, env.testHandler.getMessagesPosted());
        env.testHandler.resetCount();

        // Wait 200ms.
        env.advanceTime(200);
        assertTrue(wl.isHeld());

        // Acquire again with 500ms timeout (extends to now + 500 = 700ms from start).
        // With lazy rescheduling, this should NOT post a new message immediately.
        wl.acquire(500);
        assertTrue(wl.isHeld());
        assertEquals(0, env.testHandler.getMessagesPosted());
        env.testHandler.resetCount();

        // Wait 400ms (total 600ms from start).
        // The first timeout (500ms) has passed, but the second one (700ms) has not.
        // The first timeout firing should have rescheduled the message to 700ms.
        env.advanceTime(400);
        assertTrue(wl.isHeld()); // Should still be held!
        assertEquals(1, env.testHandler.getMessagesPosted()); // Rescheduled message posted
        env.testHandler.resetCount();

        // Wait 200ms (total 800ms from start).
        env.advanceTime(200);
        assertFalse(wl.isHeld()); // Should be released now.
        assertEquals(0, env.testHandler.getMessagesPosted());
    }

    @Test
    public void testWakeLockTimeoutReduction() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testReduction");
        wl.setReferenceCounted(false);

        // Acquire with 500ms timeout.
        wl.acquire(500);
        assertTrue(wl.isHeld());

        // Let's advance time first to make it more interesting.
        env.advanceTime(200);
        // Now at T=200. Acquire with 100ms timeout -> expires at T=300.
        wl.acquire(100);
        assertTrue(wl.isHeld());

        // Wait 150ms (total 350ms from start).
        // It should have expired at T=300.
        env.advanceTime(150);
        assertFalse(wl.isHeld()); // Should be released!
    }

    @Test
    public void testWakeLockManualReleaseWithPendingTimeout() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testManualReleasePending");
        wl.setReferenceCounted(false);

        // Acquire with 500ms timeout.
        wl.acquire(500);
        assertTrue(wl.isHeld());

        // Manually release at T=200.
        env.advanceTime(200);
        wl.release();
        assertFalse(wl.isHeld());

        verify(env.mockService).acquireWakeLock(
                any(), anyInt(), any(), any(), any(), any(), anyInt(), any());
        verify(env.mockService).releaseWakeLock(any(), anyInt());

        // Reset mock to track subsequent calls.
        reset(env.mockService);

        // Advance past original timeout (T=500).
        env.advanceTime(400); // Now T=600.

        // Verify no more binder calls were made.
        verifyNoMoreInteractions(env.mockService);
    }

    @Test
    public void testWakeLockRefCountedTimeout() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testRefCountedTimeout");
        wl.setReferenceCounted(true);

        // Acquire 1: 500ms timeout.
        wl.acquire(500);
        assertTrue(wl.isHeld());

        // Acquire 2: 1_000ms timeout at T=200.
        env.advanceTime(200);
        wl.acquire(1_000); // expires at T=1_200.
        assertTrue(wl.isHeld());

        // Wait past first timeout (T=600).
        env.advanceTime(400); // Now T=600.
        assertTrue(wl.isHeld());

        // Wait past second timeout (T=1_300).
        env.advanceTime(700); // Now T=1_300.
        assertFalse(wl.isHeld());
    }

    @Test
    public void testWakeLockTimeoutOverriddenByIndefiniteAcquire() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testTimeoutOverridden");
        wl.setReferenceCounted(false);

        // Acquire with 500ms timeout.
        wl.acquire(500);
        assertTrue(wl.isHeld());

        // Acquire indefinitely at T=200.
        env.advanceTime(200);
        wl.acquire();
        assertTrue(wl.isHeld());

        // Advance past original timeout (T=600).
        env.advanceTime(400);
        assertTrue(wl.isHeld());
    }

    @Test
    public void testWakeLockRefCountedTimeoutMixedWithManualRelease() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testRefCountedMixed");
        wl.setReferenceCounted(true);

        // 1. wl.acquire(1_000) -> count=1, timeout=1_000.
        wl.acquire(1_000); // expires at T=1_000.
        assertTrue(wl.isHeld());

        // 2. wl.acquire() -> count=2. (does NOT cancel 1_000).
        env.advanceTime(200); // T=200.
        wl.acquire();
        assertTrue(wl.isHeld());

        // 3. wl.release() (manual) -> count=1. (releases indefinite, does NOT cancel 1_000).
        wl.release();
        assertTrue(wl.isHeld());

        // 4. Advance past original timeout (T=1_200).
        env.advanceTime(1_000); // T=1_200.
        assertFalse(wl.isHeld());
    }

    @Test
    public void testWakeLockRefCountedMultipleTimeoutsMixed() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testRefCountedMultipleMixed");
        wl.setReferenceCounted(true);

        // 1. wl.acquire(1_000) -> count=1, timeout=1_000.
        wl.acquire(1_000);
        assertTrue(wl.isHeld());

        // 2. wl.acquire(2_000) -> count=2, cancels 1_000, timeout=2_000 scheduled.
        env.advanceTime(200); // T=200
        wl.acquire(2_000); // expires at T=2_200
        assertTrue(wl.isHeld());

        // 3. wl.release() (manual) -> count=1.
        env.advanceTime(300); // T=500
        wl.release();
        assertTrue(wl.isHeld());

        // 4. Advance past first timeout (T=1_500).
        env.advanceTime(1_000); // T=1_500
        assertTrue(wl.isHeld());

        // 5. Advance past second timeout (T=2_500).
        env.advanceTime(1_000); // T=2_500
        assertFalse(wl.isHeld());
    }

    @Test
    public void testWakeLockGCedAfterEarlyRelease() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testGC");
        wl.setReferenceCounted(false);

        ReferenceQueue<PowerManager.WakeLock> queue = new ReferenceQueue<>();
        WeakReference<PowerManager.WakeLock> weakWl = new WeakReference<>(wl, queue);

        // Acquire with 10 minutes timeout.
        wl.acquire(600_000);
        assertTrue(wl.isHeld());

        // Release early.
        wl.release();
        assertFalse(wl.isHeld());

        // Null out strong reference.
        wl = null;

        // Force GC and wait for enqueue.
        java.lang.ref.Reference<? extends PowerManager.WakeLock> ref = null;
        for (int i = 0; i < 10; i++) {
            Runtime.getRuntime().gc();
            System.runFinalization();
            ref = queue.remove(100);
            if (ref != null) {
                break;
            }
        }

        org.junit.Assert.assertNotNull("WakeLock was not GC'ed", ref);
        org.junit.Assert.assertNull(weakWl.get());
    }

    @Test
    public void testWakeLockGCedRetentionWhileHeld() throws Exception {
        TestWakeLockEnv env = new TestWakeLockEnv();
        PowerManager.WakeLock wl = createTestWakeLock(env,
                PowerManager.PARTIAL_WAKE_LOCK, "testGCRetention");
        wl.setReferenceCounted(false);

        ReferenceQueue<PowerManager.WakeLock> queue = new ReferenceQueue<>();
        WeakReference<PowerManager.WakeLock> weakWl = new WeakReference<>(wl, queue);

        // Acquire with 1_000ms timeout.
        wl.acquire(1_000);
        assertTrue(wl.isHeld());

        // Null out strong reference.
        wl = null;

        // Force GC.
        Runtime.getRuntime().gc();
        System.runFinalization();

        // Verify it was NOT enqueued because the handler holds it strongly.
        java.lang.ref.Reference<? extends PowerManager.WakeLock> ref = queue.remove(200);
        org.junit.Assert.assertNull("WakeLock was prematurely GC'ed while held", ref);
        assertNotNull(weakWl.get());

        // Now advance time past timeout (T=1_000).
        // This should release the lock and clear the strong reference.
        env.advanceTime(1_100);

        // Verify it is released in mockService.
        verify(env.mockService).releaseWakeLock(any(), anyInt());

        // Force GC again. Now it should be GC'ed.
        for (int i = 0; i < 10; i++) {
            Runtime.getRuntime().gc();
            System.runFinalization();
            ref = queue.remove(100);
            if (ref != null) {
                break;
            }
        }
        org.junit.Assert.assertNotNull("WakeLock was not GC'ed after timeout", ref);
        org.junit.Assert.assertNull(weakWl.get());
    }

    private static class TestHandler extends Handler {
        private int mMessagesPosted = 0;

        TestHandler(Looper looper) {
            super(looper);
        }

        @Override
        public boolean sendMessageAtTime(Message msg, long uptimeMillis) {
            mMessagesPosted++;
            return super.sendMessageAtTime(msg, uptimeMillis);
        }

        int getMessagesPosted() {
            return mMessagesPosted;
        }

        void resetCount() {
            mMessagesPosted = 0;
        }
    }

    private static class TestWakeLockEnv {
        long time = 0;
        final TestLooper.Clock looperClock = () -> time;
        final TestLooper testLooper = new TestLooper(looperClock);
        final TestHandler testHandler = new TestHandler(testLooper.getLooper());
        final IPowerManager mockService = mock(IPowerManager.class);
        final LongSupplier clock = () -> time;

        void advanceTime(long ms) {
            time += ms;
            testLooper.dispatchAll();
        }
    }

    private PowerManager.WakeLock createTestWakeLock(TestWakeLockEnv env, int flags, String tag) {
        PowerManager pm = new PowerManager(mContext, env.mockService,
                mock(IThermalService.class), env.testHandler);
        return pm.new WakeLock(flags, tag, mContext.getOpPackageName(),
                Display.DEFAULT_DISPLAY, env.clock);
    }
}
