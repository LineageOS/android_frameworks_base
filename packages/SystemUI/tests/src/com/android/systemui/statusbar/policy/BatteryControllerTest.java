/*
 * Copyright (C) 2018 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.systemui.statusbar.policy;

import static android.os.BatteryManager.EXTRA_PRESENT;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.inOrder;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.staticMockMarker;
import static com.android.settingslib.fuelgauge.BatterySaverLogging.SAVER_ENABLED_QS;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Intent;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbPort;
import android.hardware.usb.UsbPortStatus;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.PowerManager;
import android.os.PowerSaveState;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;

import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.StaticInOrder;
import com.android.settingslib.fuelgauge.BatterySaverUtils;
import com.android.settingslib.fuelgauge.Estimate;
import com.android.systemui.Flags;
import com.android.systemui.SysuiTestCase;
import com.android.systemui.animation.Expandable;
import com.android.systemui.broadcast.BroadcastDispatcher;
import com.android.systemui.demomode.DemoModeController;
import com.android.systemui.dump.DumpManager;
import com.android.systemui.power.EnhancedEstimates;
import com.android.systemui.statusbar.policy.BatteryController.BatteryStateChangeCallback;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@SmallTest
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper
public class BatteryControllerTest extends SysuiTestCase {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private PowerManager mPowerManager;
    @Mock private BroadcastDispatcher mBroadcastDispatcher;
    @Mock private DemoModeController mDemoModeController;
    @Mock private Expandable mExpandable;
    @Mock private UsbPort mUsbPort;
    @Mock private UsbManager mUsbManager;
    @Mock private UsbPortStatus mUsbPortStatus;
    @Mock private EnhancedEstimates mEnhancedEstimates;
    @Mock private BatteryEstimateProvider mBatteryEstimateProvider;
    private BatteryControllerImpl mBatteryController;
    private MockitoSession mMockitoSession;

    @Before
    public void setUp() throws IllegalStateException {
        MockitoAnnotations.initMocks(this);
        mMockitoSession = mockitoSession()
                .initMocks(this)
                .mockStatic(BatterySaverUtils.class)
                .startMocking();

        setPowerSave(false);
        setAodPowerSave(false);
        setNightModePowerSave(false);

        mBatteryController = new BatteryControllerImpl(getContext(),
                mEnhancedEstimates,
                mPowerManager,
                mBroadcastDispatcher,
                mDemoModeController,
                mock(DumpManager.class),
                mock(BatteryControllerLogger.class),
                () -> mBatteryEstimateProvider,
                new Handler(TestableLooper.get(this).getLooper()),
                new Handler(TestableLooper.get(this).getLooper()));

        // Can throw if updateEstimate is called on the main thread
        mBatteryController.init();
        TestableLooper.get(this).processAllMessages();
    }

    @After
    public void tearDown() {
        mMockitoSession.finishMocking();
    }

    @Test
    public void testBatteryInitialized() {
        Assert.assertTrue(mBatteryController.mHasReceivedBattery);
    }

    @Test
    public void testPowerSaverTurnOff() {
        // When power saver is off, power saving policies are always false.
        setPowerSave(false);
        setAodPowerSave(false);
        setNightModePowerSave(false);

        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));

        Assert.assertFalse(mBatteryController.isPowerSave());
        Assert.assertFalse(mBatteryController.isAodPowerSave());
        Assert.assertFalse(mBatteryController.isForceNightModePowerSave());
    }

    @Test
    public void testPowerSaverTurnOnWithAODPolicy_true() {
        setPowerSave(true);
        setAodPowerSave(true);

        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));

        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertTrue(mBatteryController.isAodPowerSave());
    }

    @Test
    public void testPowerSaverTurnOnWithAODPolicy_false() {
        setPowerSave(true);
        setAodPowerSave(false);

        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));

        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertFalse(mBatteryController.isAodPowerSave());
    }

    @Test
    public void testPowerSaverTurnOnWithForceNightModePolicy_true() {
        setPowerSave(true);
        setNightModePowerSave(true);

        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));

        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertTrue(mBatteryController.isForceNightModePowerSave());
    }

    @Test
    public void testPowerSaverTurnOnWithForceNightModePolicy_false() {
        setPowerSave(true);
        setNightModePowerSave(false);

        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));

        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertFalse(mBatteryController.isForceNightModePowerSave());
    }

    @Test
    public void testPowerSaverAODPolicyUpdated_true() {
        setPowerSave(true);
        setAodPowerSave(false);
        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertFalse(mBatteryController.isAodPowerSave());

        // Policy is updated while power saver is still on
        setAodPowerSave(true);
        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));

        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertTrue(mBatteryController.isAodPowerSave());
    }

    @Test
    public void testPowerSaverAODPolicyUpdated_false() {
        setPowerSave(true);
        setAodPowerSave(true);
        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertTrue(mBatteryController.isAodPowerSave());

        // Policy is updated while power saver is still on
        setAodPowerSave(false);
        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));

        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertFalse(mBatteryController.isAodPowerSave());
    }

    @Test
    public void testPowerSaverForceNightModePolicyUpdated_true() {
        setPowerSave(true);
        setNightModePowerSave(false);
        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertFalse(mBatteryController.isForceNightModePowerSave());

        // Policy is updated while power saver is still on
        setNightModePowerSave(true);
        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));

        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertTrue(mBatteryController.isForceNightModePowerSave());
    }

    @Test
    public void testPowerSaverForceNightModePolicyUpdated_false() {
        setPowerSave(true);
        setNightModePowerSave(true);
        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertTrue(mBatteryController.isForceNightModePowerSave());

        // Policy is updated while power saver is still on
        setNightModePowerSave(false);
        mBatteryController.onReceive(getContext(),
                new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));

        Assert.assertTrue(mBatteryController.isPowerSave());
        Assert.assertFalse(mBatteryController.isForceNightModePowerSave());
    }

    @Test
    public void testBatteryPresentState_notPresent() {
        // GIVEN a battery state callback listening for changes
        BatteryStateChangeCallback cb = mock(BatteryStateChangeCallback.class);
        mBatteryController.addCallback(cb);

        // WHEN the state of the battery becomes unknown
        Intent i = new Intent(Intent.ACTION_BATTERY_CHANGED);
        i.putExtra(EXTRA_PRESENT, false);
        mBatteryController.onReceive(getContext(), i);

        // THEN the callback is notified
        verify(cb, atLeastOnce()).onBatteryUnknownStateChanged(true);
    }

    @Test
    public void testBatteryPresentState_callbackAddedAfterStateChange() {
        // GIVEN a battery state callback
        BatteryController.BatteryStateChangeCallback cb =
                mock(BatteryController.BatteryStateChangeCallback.class);

        // GIVEN the state has changed before adding a new callback
        Intent i = new Intent(Intent.ACTION_BATTERY_CHANGED);
        i.putExtra(EXTRA_PRESENT, false);
        mBatteryController.onReceive(getContext(), i);

        // WHEN a callback is added
        mBatteryController.addCallback(cb);

        // THEN it is informed about the battery state
        verify(cb, atLeastOnce()).onBatteryUnknownStateChanged(true);
    }

    @Test
    public void testBatteryUtilsCalledOnSetPowerSaveMode() {
        mBatteryController.setPowerSaveMode(true, mExpandable);
        mBatteryController.setPowerSaveMode(false, mExpandable);

        StaticInOrder inOrder = inOrder(staticMockMarker(BatterySaverUtils.class));
        inOrder.verify(() -> BatterySaverUtils.setPowerSaveMode(getContext(), true, true,
                SAVER_ENABLED_QS));
        inOrder.verify(() -> BatterySaverUtils.setPowerSaveMode(getContext(), false, true,
                SAVER_ENABLED_QS));
    }

    @Test
    public void testSaveViewReferenceWhenSettingPowerSaveMode() {
        mBatteryController.setPowerSaveMode(false, mExpandable);

        Assert.assertNull(mBatteryController.getLastPowerSaverStartExpandable());

        mBatteryController.setPowerSaveMode(true, mExpandable);

        Assert.assertSame(mExpandable, mBatteryController.getLastPowerSaverStartExpandable().get());
    }

    @Test
    public void testClearViewReference() {
        mBatteryController.setPowerSaveMode(true, mExpandable);
        mBatteryController.clearLastPowerSaverStartExpandable();

        Assert.assertNull(mBatteryController.getLastPowerSaverStartExpandable());
    }

    @Test
    @DisableFlags(Flags.FLAG_BATTERY_CHANGE_REPORT_DEDUPLICATION)
    public void testBatteryEstimateFetch_oldBehaviour() throws IllegalStateException {
        when(mEnhancedEstimates.isHybridNotificationEnabled()).thenReturn(true);
        when(mEnhancedEstimates.getEstimate()).thenReturn(new Estimate(1000, true, 1000));

        BatteryController.EstimateFetchCompletion completion =
                mock(BatteryController.EstimateFetchCompletion.class);
        mBatteryController.getEstimatedTimeRemainingString(completion);

        TestableLooper.get(this).processAllMessages();

        verify(completion).onBatteryRemainingEstimateRetrieved(anyString());
        verify(mEnhancedEstimates).getEstimate();
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_CHANGE_REPORT_DEDUPLICATION)
    public void testBatteryEstimateFetch_newBehaviour() throws IllegalStateException {
        when(mEnhancedEstimates.isHybridNotificationEnabled()).thenReturn(true);
        doAnswer(invocation -> {
            Function1<Estimate, Unit> callback = invocation.getArgument(0);
            callback.invoke(new Estimate(1000, true, 1000));
            return null;
        }).when(mBatteryEstimateProvider).getEstimate(any());

        BatteryController.EstimateFetchCompletion completion =
                mock(BatteryController.EstimateFetchCompletion.class);
        mBatteryController.getEstimatedTimeRemainingString(completion);

        TestableLooper.get(this).processAllMessages();

        verify(completion).onBatteryRemainingEstimateRetrieved(anyString());
        verify(mBatteryEstimateProvider).getEstimate(any());
    }

    @Test
    @DisableFlags(Flags.FLAG_BATTERY_CHANGE_REPORT_DEDUPLICATION)
    public void testBatteryEstimateFetch_oldBehaviour_nullEstimate() throws IllegalStateException {
        when(mEnhancedEstimates.isHybridNotificationEnabled()).thenReturn(true);
        when(mEnhancedEstimates.getEstimate()).thenReturn(null);

        BatteryController.EstimateFetchCompletion completion =
                mock(BatteryController.EstimateFetchCompletion.class);
        mBatteryController.getEstimatedTimeRemainingString(completion);

        TestableLooper.get(this).processAllMessages();

        verify(completion).onBatteryRemainingEstimateRetrieved(null);
        verify(mEnhancedEstimates).getEstimate();
    }

    @Test
    @DisableFlags(Flags.FLAG_BATTERY_CHANGE_REPORT_DEDUPLICATION)
    public void testBatteryEstimateFetch_oldBehaviour_hybridDisabled()
            throws IllegalStateException {
        when(mEnhancedEstimates.isHybridNotificationEnabled()).thenReturn(false);

        BatteryController.EstimateFetchCompletion completion =
                mock(BatteryController.EstimateFetchCompletion.class);
        mBatteryController.getEstimatedTimeRemainingString(completion);

        TestableLooper.get(this).processAllMessages();

        verify(mEnhancedEstimates, never()).getEstimate();
        verify(completion).onBatteryRemainingEstimateRetrieved(null);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_CHANGE_REPORT_DEDUPLICATION)
    public void testBatteryEstimateFetch_newBehaviour_nullEstimate() throws IllegalStateException {
        when(mEnhancedEstimates.isHybridNotificationEnabled()).thenReturn(true);
        doAnswer(invocation -> {
            Function1<Estimate, Unit> callback = invocation.getArgument(0);
            callback.invoke(null);
            return null;
        }).when(mBatteryEstimateProvider).getEstimate(any());

        BatteryController.EstimateFetchCompletion completion =
                mock(BatteryController.EstimateFetchCompletion.class);
        mBatteryController.getEstimatedTimeRemainingString(completion);

        TestableLooper.get(this).processAllMessages();

        verify(completion).onBatteryRemainingEstimateRetrieved(null);
        verify(mBatteryEstimateProvider).getEstimate(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_CHANGE_REPORT_DEDUPLICATION)
    public void testBatteryEstimateFetch_newBehaviour_hybridDisabled()
            throws IllegalStateException {
        when(mEnhancedEstimates.isHybridNotificationEnabled()).thenReturn(false);

        BatteryController.EstimateFetchCompletion completion =
                mock(BatteryController.EstimateFetchCompletion.class);
        mBatteryController.getEstimatedTimeRemainingString(completion);

        TestableLooper.get(this).processAllMessages();

        verify(mBatteryEstimateProvider, never()).getEstimate(any());
        verify(completion).onBatteryRemainingEstimateRetrieved(null);
    }

    @Test
    public void batteryStateChanged_withChargingSourceDock_isChargingSourceDockTrue() {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING);
        intent.putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_DOCK);

        mBatteryController.onReceive(getContext(), intent);

        Assert.assertTrue(mBatteryController.isChargingSourceDock());
    }

    @Test
    public void batteryStateChanged_withChargingSourceNotDock_isChargingSourceDockFalse() {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
        intent.putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_WIRELESS);

        mBatteryController.onReceive(getContext(), intent);

        Assert.assertFalse(mBatteryController.isChargingSourceDock());
    }

    @Test
    public void batteryStateChanged_chargingStatusNotLongLife_outputsFalse() {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_CHARGING_STATUS,
                BatteryManager.CHARGING_POLICY_DEFAULT);

        mBatteryController.onReceive(getContext(), intent);

        Assert.assertFalse(mBatteryController.isBatteryDefender());
    }

    @Test
    public void batteryStateChanged_chargingStatusLongLife_outputsTrue() {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_CHARGING_STATUS,
                BatteryManager.CHARGING_POLICY_ADAPTIVE_LONGLIFE);

        mBatteryController.onReceive(getContext(), intent);

        Assert.assertTrue(mBatteryController.isBatteryDefender());
    }

    @Test
    public void batteryStateChanged_noChargingStatusGiven_outputsFalse() {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);

        mBatteryController.onReceive(getContext(), intent);

        Assert.assertFalse(mBatteryController.isBatteryDefender());
    }

    @Test
    public void complianceChanged_complianceIncompatible_outputsTrue() {
        mContext.addMockSystemService(UsbManager.class, mUsbManager);
        setupIncompatibleCharging();
        Intent intent = new Intent(UsbManager.ACTION_USB_PORT_COMPLIANCE_CHANGED);

        mBatteryController.onReceive(getContext(), intent);

        Assert.assertTrue(mBatteryController.isIncompatibleCharging());
    }

    @Test
    public void complianceChanged_emptyComplianceWarnings_outputsFalse() {
        mContext.addMockSystemService(UsbManager.class, mUsbManager);
        setupIncompatibleCharging();
        when(mUsbPortStatus.getComplianceWarnings()).thenReturn(new int[1]);
        Intent intent = new Intent(UsbManager.ACTION_USB_PORT_COMPLIANCE_CHANGED);

        mBatteryController.onReceive(getContext(), intent);

        Assert.assertFalse(mBatteryController.isIncompatibleCharging());
    }

    @Test
    public void callbackRemovedWhileDispatching_doesntCrash() {
        final AtomicBoolean remove = new AtomicBoolean(false);
        BatteryStateChangeCallback callback = new BatteryStateChangeCallback() {
            @Override
            public void onBatteryLevelChanged(int level, boolean pluggedIn, boolean charging) {
                if (remove.get()) {
                    mBatteryController.removeCallback(this);
                }
            }
        };
        mBatteryController.addCallback(callback);
        // Add another callback so the iteration continues
        mBatteryController.addCallback(new BatteryStateChangeCallback() {});
        remove.set(true);
        mBatteryController.fireBatteryLevelChanged();
    }

    @Test
    public void plugAndUnplugWhenInBatterySaver_stateUpdatedWithoutBatterySaverBroadcast() {
        setAodPowerSave(false);

        // Set up on power save and not charging
        setPowerSave(true);
        mBatteryController.onReceive(
                getContext(), new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
        mBatteryController.onReceive(getContext(), createChargingIntent(false));

        TestCallback callback = new TestCallback();
        mBatteryController.addCallback(callback);

        assertThat(callback.pluggedIn).isFalse();
        assertThat(callback.powerSaverOn).isTrue();

        // Plug in (battery saver turns off)
        setPowerSave(false);
        mBatteryController.onReceive(getContext(), createChargingIntent(true));

        assertThat(callback.pluggedIn).isTrue();
        assertThat(callback.powerSaverOn).isFalse();

        // Unplug (battery saver turns back on)
        setPowerSave(true);
        mBatteryController.onReceive(getContext(), createChargingIntent(false));

        assertThat(callback.pluggedIn).isFalse();
        assertThat(callback.powerSaverOn).isTrue();
    }

    @Test
    public void testBatteryLevel_defaultScale() {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 14);
        // Don't include EXTRA_SCALE value

        mBatteryController.onReceive(getContext(), intent);

        assertThat(mBatteryController.mLevel).isEqualTo(14);
    }

    @Test
    public void testBatteryLevel_positiveScale() {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 50);
        intent.putExtra(BatteryManager.EXTRA_SCALE, 200);

        mBatteryController.onReceive(getContext(), intent);

        // SysUI always adjusts the battery scale to be 0-100, so the level should be 1/4 of 100.
        assertThat(mBatteryController.mLevel).isEqualTo(25);
    }

    @Test
    public void testBatteryLevel_zeroScale() {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 50);
        intent.putExtra(BatteryManager.EXTRA_SCALE, 0);

        mBatteryController.onReceive(getContext(), intent);

        // Scale=0 should fall back to BATTERY_FULL=100
        assertThat(mBatteryController.mLevel).isEqualTo(50);
    }

    @Test
    public void testBatteryLevel_negativeScale() {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 50);
        intent.putExtra(BatteryManager.EXTRA_SCALE, -1);

        mBatteryController.onReceive(getContext(), intent);

        // Negative scale should fall back to BATTERY_FULL=100
        assertThat(mBatteryController.mLevel).isEqualTo(50);
    }

    private Intent createChargingIntent(boolean charging) {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        if (charging) {
            return intent
                .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                .putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC);
        } else {
            return intent
                .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
        }
    }

    private void setupIncompatibleCharging() {
        final List<UsbPort> usbPorts = new ArrayList<>();
        usbPorts.add(mUsbPort);
        when(mUsbManager.getPorts()).thenReturn(usbPorts);
        when(mUsbPort.getStatus()).thenReturn(mUsbPortStatus);
        when(mUsbPort.supportsComplianceWarnings()).thenReturn(true);
        when(mUsbPortStatus.isConnected()).thenReturn(true);
        when(mUsbPortStatus.getComplianceWarnings())
                .thenReturn(new int[]{UsbPortStatus.COMPLIANCE_WARNING_DEBUG_ACCESSORY});
    }

    private void setPowerSave(boolean enabled) {
        when(mPowerManager.isPowerSaveMode()).thenReturn(enabled);
    }

    private void setAodPowerSave(boolean enabled) {
        PowerSaveState state = new PowerSaveState.Builder()
                .setBatterySaverEnabled(enabled)
                .build();
        when(mPowerManager.getPowerSaveState(PowerManager.ServiceType.AOD)).thenReturn(state);
    }

    private void setNightModePowerSave(boolean enabled) {
        PowerSaveState state = new PowerSaveState.Builder()
                .setBatterySaverEnabled(enabled)
                .build();
        when(mPowerManager.getPowerSaveState(PowerManager.ServiceType.NIGHT_MODE))
                .thenReturn(state);
    }

    private static class TestCallback
        implements BatteryController.BatteryStateChangeCallback {
        boolean pluggedIn = false;
        boolean powerSaverOn = false;
        @Override
        public void onBatteryLevelChanged(int level, boolean pluggedIn, boolean charging) {
            this.pluggedIn = pluggedIn;
        }

        @Override
        public void onPowerSaveChanged(boolean isPowerSave) {
            this.powerSaverOn = isPowerSave;
        }
    }
}
