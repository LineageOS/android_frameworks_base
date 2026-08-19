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

package android.os;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.Executor;

@RunWith(AndroidJUnit4.class)
public class BatteryStateTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private Context mContext;
    @Mock
    private com.android.internal.app.IBatteryStats mBatteryStats;
    @Mock
    private IBatteryPropertiesRegistrar mBatteryPropertiesRegistrar;

    private AutoCloseable mCloseable;

    @Before
    public void setUp() throws Exception {
        mCloseable = MockitoAnnotations.openMocks(this);
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.targetSdkVersion = Build.VERSION_CODES.P;
        when(mContext.getApplicationInfo()).thenReturn(appInfo);
    }

    @After
    public void tearDown() throws Exception {
        if (mCloseable != null) {
            mCloseable.close();
        }
    }

    @Test
    public void testBatteryStateFlags_maskExhaustivenessAndDisjointness() {
        // Verify no overlap between unprivileged and BATTERY_STATS permission tiers
        assertThat(BatteryStateFlags.UNPRIVILEGED_PROPERTIES_MASK
                & BatteryStateFlags.BATTERY_STATS_PROPERTIES_MASK).isEqualTo(0);

        // Verify that the union of all permission tiers equals ALL_PROPERTIES_MASK
        assertThat(BatteryStateFlags.UNPRIVILEGED_PROPERTIES_MASK
                | BatteryStateFlags.BATTERY_STATS_PROPERTIES_MASK)
                .isEqualTo(BatteryStateFlags.ALL_PROPERTIES_MASK);

        int allIndividualFlags = BatteryStateFlags.FLAG_BATTERY_LEVEL
                | BatteryStateFlags.FLAG_BATTERY_STATUS
                | BatteryStateFlags.FLAG_PLUGGED_IN
                | BatteryStateFlags.FLAG_BATTERY_DEFENDER_ACTIVE
                | BatteryStateFlags.FLAG_INCOMPATIBLE_CHARGING
                | BatteryStateFlags.FLAG_POWER_SAVE
                | BatteryStateFlags.FLAG_EXTREME_POWER_SAVE
                | BatteryStateFlags.FLAG_STATE_UNKNOWN
                | BatteryStateFlags.FLAG_SHOW_BATTERY_PERCENT_SETTING
                | BatteryStateFlags.FLAG_BATTERY_TIME_REMAINING_ESTIMATE
                | BatteryStateFlags.FLAG_PLUGGED_TYPE;

        assertThat(allIndividualFlags).isEqualTo(BatteryStateFlags.ALL_PROPERTIES_MASK);
    }

    @Test
    public void testBatteryStateFilterBuilderAndGetters_allIncluded() {
        BatteryStateFilter filter = new BatteryStateFilter.Builder()
                .setBatteryLevelIncluded(true)
                .setBatteryStatusIncluded(true)
                .setPluggedInIncluded(true)
                .setBatteryDefenderActiveIncluded(true)
                .setIncompatibleChargingIncluded(true)
                .setPowerSaveIncluded(true)
                .setExtremePowerSaveIncluded(true)
                .setStateUnknownIncluded(true)
                .setShowBatteryPercentSettingIncluded(true)
                .setBatteryTimeRemainingEstimateIncluded(true)
                .setPluggedTypeIncluded(true)
                .build();

        assertThat(filter.isBatteryLevelIncluded()).isTrue();
        assertThat(filter.isBatteryStatusIncluded()).isTrue();
        assertThat(filter.isPluggedInIncluded()).isTrue();
        assertThat(filter.isBatteryDefenderActiveIncluded()).isTrue();
        assertThat(filter.isIncompatibleChargingIncluded()).isTrue();
        assertThat(filter.isPowerSaveIncluded()).isTrue();
        assertThat(filter.isExtremePowerSaveIncluded()).isTrue();
        assertThat(filter.isStateUnknownIncluded()).isTrue();
        assertThat(filter.isShowBatteryPercentSettingIncluded()).isTrue();
        assertThat(filter.isBatteryTimeRemainingEstimateIncluded()).isTrue();
        assertThat(filter.isPluggedTypeIncluded()).isTrue();

        int expectedFlags = BatteryStateFlags.FLAG_BATTERY_LEVEL
                | BatteryStateFlags.FLAG_BATTERY_STATUS
                | BatteryStateFlags.FLAG_PLUGGED_IN
                | BatteryStateFlags.FLAG_BATTERY_DEFENDER_ACTIVE
                | BatteryStateFlags.FLAG_INCOMPATIBLE_CHARGING
                | BatteryStateFlags.FLAG_POWER_SAVE
                | BatteryStateFlags.FLAG_EXTREME_POWER_SAVE
                | BatteryStateFlags.FLAG_STATE_UNKNOWN
                | BatteryStateFlags.FLAG_SHOW_BATTERY_PERCENT_SETTING
                | BatteryStateFlags.FLAG_BATTERY_TIME_REMAINING_ESTIMATE
                | BatteryStateFlags.FLAG_PLUGGED_TYPE;
        assertThat(filter.getFlags()).isEqualTo(expectedFlags);
    }

    @Test
    public void testBatteryStateFilterBuilderAndGetters_onlyLevel() {
        BatteryStateFilter filter = new BatteryStateFilter.Builder()
                .setBatteryLevelIncluded(true)
                .build();

        assertThat(filter.isBatteryLevelIncluded()).isTrue();
        assertThat(filter.isBatteryStatusIncluded()).isFalse();
        assertThat(filter.isPluggedInIncluded()).isFalse();
        assertThat(filter.isBatteryDefenderActiveIncluded()).isFalse();
        assertThat(filter.isIncompatibleChargingIncluded()).isFalse();
        assertThat(filter.isPowerSaveIncluded()).isFalse();
        assertThat(filter.isExtremePowerSaveIncluded()).isFalse();
        assertThat(filter.isStateUnknownIncluded()).isFalse();
        assertThat(filter.isShowBatteryPercentSettingIncluded()).isFalse();
        assertThat(filter.isBatteryTimeRemainingEstimateIncluded()).isFalse();
        assertThat(filter.isPluggedTypeIncluded()).isFalse();

        assertThat(filter.getFlags()).isEqualTo(BatteryStateFlags.FLAG_BATTERY_LEVEL);
    }

    @Test
    public void testBatteryStateFilterBuilderAndGetters_onlyStatus() {
        BatteryStateFilter filter = new BatteryStateFilter.Builder()
                .setBatteryStatusIncluded(true)
                .build();

        assertThat(filter.isBatteryLevelIncluded()).isFalse();
        assertThat(filter.isBatteryStatusIncluded()).isTrue();
        assertThat(filter.isPluggedInIncluded()).isFalse();
        assertThat(filter.isBatteryDefenderActiveIncluded()).isFalse();
        assertThat(filter.isIncompatibleChargingIncluded()).isFalse();
        assertThat(filter.isPowerSaveIncluded()).isFalse();
        assertThat(filter.isExtremePowerSaveIncluded()).isFalse();
        assertThat(filter.isStateUnknownIncluded()).isFalse();
        assertThat(filter.isShowBatteryPercentSettingIncluded()).isFalse();
        assertThat(filter.isBatteryTimeRemainingEstimateIncluded()).isFalse();
        assertThat(filter.isPluggedTypeIncluded()).isFalse();

        assertThat(filter.getFlags()).isEqualTo(BatteryStateFlags.FLAG_BATTERY_STATUS);
    }

    @Test
    public void testBatteryStateFilterBuilderAndGetters_none() {
        BatteryStateFilter filter = new BatteryStateFilter.Builder()
                .build();

        assertThat(filter.isBatteryLevelIncluded()).isFalse();
        assertThat(filter.isBatteryStatusIncluded()).isFalse();
        assertThat(filter.isPluggedInIncluded()).isFalse();
        assertThat(filter.isBatteryDefenderActiveIncluded()).isFalse();
        assertThat(filter.isIncompatibleChargingIncluded()).isFalse();
        assertThat(filter.isPowerSaveIncluded()).isFalse();
        assertThat(filter.isExtremePowerSaveIncluded()).isFalse();
        assertThat(filter.isStateUnknownIncluded()).isFalse();
        assertThat(filter.isShowBatteryPercentSettingIncluded()).isFalse();
        assertThat(filter.isBatteryTimeRemainingEstimateIncluded()).isFalse();
        assertThat(filter.isPluggedTypeIncluded()).isFalse();

        assertThat(filter.getFlags()).isEqualTo(0);
    }

    @Test
    public void testBatteryStateBuilderAndGetters() {
        BatteryState state = new BatteryState.Builder()
                .setBatteryLevel(80)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .setPluggedIn(true)
                .setPluggedType(BatteryManager.BATTERY_PLUGGED_USB)
                .setBatteryDefenderActive(true)
                .setIncompatibleCharging(true)
                .setPowerSaveEnabled(true)
                .setExtremePowerSaveEnabled(true)
                .setStateUnknown(true)
                .setShowBatteryPercentSettingEnabled(true)
                .setBatteryTimeRemainingEstimateMillis(3600000L)
                .build();

        assertThat(state.getBatteryLevel()).isEqualTo(80);
        assertThat(state.getBatteryStatus()).isEqualTo(BatteryManager.BATTERY_STATUS_CHARGING);
        assertThat(state.isPluggedIn()).isTrue();
        assertThat(state.getPluggedType()).isEqualTo(BatteryManager.BATTERY_PLUGGED_USB);
        assertThat(state.isBatteryDefenderActive()).isTrue();
        assertThat(state.isIncompatibleCharging()).isTrue();
        assertThat(state.isPowerSaveEnabled()).isTrue();
        assertThat(state.isExtremePowerSaveEnabled()).isTrue();
        assertThat(state.isStateUnknown()).isTrue();
        assertThat(state.isShowBatteryPercentSettingEnabled()).isTrue();
        assertThat(state.getBatteryTimeRemainingEstimateMillis()).isEqualTo(3600000L);
    }

    @Test
    public void testBatteryState_equalsAndHashCode() {
        BatteryState state1 = new BatteryState.Builder()
                .setBatteryLevel(80)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .setPluggedIn(true)
                .setPluggedType(BatteryManager.BATTERY_PLUGGED_USB)
                .setBatteryDefenderActive(true)
                .setIncompatibleCharging(false)
                .setPowerSaveEnabled(false)
                .setExtremePowerSaveEnabled(false)
                .setStateUnknown(false)
                .setShowBatteryPercentSettingEnabled(true)
                .setBatteryTimeRemainingEstimateMillis(3600000L)
                .build();

        BatteryState state2 = new BatteryState.Builder()
                .setBatteryLevel(80)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .setPluggedIn(true)
                .setPluggedType(BatteryManager.BATTERY_PLUGGED_USB)
                .setBatteryDefenderActive(true)
                .setIncompatibleCharging(false)
                .setPowerSaveEnabled(false)
                .setExtremePowerSaveEnabled(false)
                .setStateUnknown(false)
                .setShowBatteryPercentSettingEnabled(true)
                .setBatteryTimeRemainingEstimateMillis(3600000L)
                .build();

        BatteryState differentState = new BatteryState.Builder()
                .setBatteryLevel(79)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .setPluggedIn(true)
                .setPluggedType(BatteryManager.BATTERY_PLUGGED_USB)
                .setBatteryDefenderActive(true)
                .setIncompatibleCharging(false)
                .setPowerSaveEnabled(false)
                .setExtremePowerSaveEnabled(false)
                .setStateUnknown(false)
                .setShowBatteryPercentSettingEnabled(true)
                .setBatteryTimeRemainingEstimateMillis(3600000L)
                .build();

        assertThat(state1).isEqualTo(state2);
        assertThat(state1.hashCode()).isEqualTo(state2.hashCode());
        assertThat(state1).isNotEqualTo(differentState);
    }

    @Test
    public void testBatteryStateParcelable() {
        BatteryState state = new BatteryState.Builder()
                .setBatteryLevel(50)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_FULL)
                .setPluggedIn(true)
                .setPluggedType(BatteryManager.BATTERY_PLUGGED_AC)
                .setBatteryDefenderActive(false)
                .setIncompatibleCharging(false)
                .setPowerSaveEnabled(false)
                .setExtremePowerSaveEnabled(false)
                .setStateUnknown(false)
                .setShowBatteryPercentSettingEnabled(false)
                .setBatteryTimeRemainingEstimateMillis(-1L)
                .build();

        Parcel parcel = Parcel.obtain();
        state.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        BatteryState parceledState = BatteryState.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(parceledState.getBatteryLevel()).isEqualTo(state.getBatteryLevel());
        assertThat(parceledState.getBatteryStatus()).isEqualTo(state.getBatteryStatus());
        assertThat(parceledState.isPluggedIn()).isEqualTo(state.isPluggedIn());
        assertThat(parceledState.getPluggedType()).isEqualTo(state.getPluggedType());
        assertThat(parceledState.isBatteryDefenderActive())
                .isEqualTo(state.isBatteryDefenderActive());
        assertThat(parceledState.isIncompatibleCharging())
                .isEqualTo(state.isIncompatibleCharging());
        assertThat(parceledState.isPowerSaveEnabled()).isEqualTo(state.isPowerSaveEnabled());
        assertThat(parceledState.isExtremePowerSaveEnabled())
                .isEqualTo(state.isExtremePowerSaveEnabled());
        assertThat(parceledState.isStateUnknown()).isEqualTo(state.isStateUnknown());
        assertThat(parceledState.isShowBatteryPercentSettingEnabled())
                .isEqualTo(state.isShowBatteryPercentSettingEnabled());
        assertThat(parceledState.getBatteryTimeRemainingEstimateMillis())
                .isEqualTo(state.getBatteryTimeRemainingEstimateMillis());
        assertThat(parceledState.getPropertiesFilter()).isEqualTo(state.getPropertiesFilter());
        assertThat(parceledState.hasProperty(BatteryStateFlags.FLAG_BATTERY_LEVEL)).isTrue();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerRegisterCallback_nullParams() {
        BatteryManager bm = new BatteryManager(null, null, null);
        BatteryStateFilter properties = new BatteryStateFilter.Builder().build();
        Executor executor = Runnable::run;
        BatteryStateChangedCallback callback = new BatteryStateChangedCallback() {
            @Override
            public void onStateChanged(BatteryStateFilter p, BatteryState s) {}
            @Override
            public void onError(int errorCode, String errorMsg) {}
        };

        assertThrows(NullPointerException.class, () ->
                bm.registerBatteryStateChangedCallback(null, executor, callback));
        assertThrows(NullPointerException.class, () ->
                bm.registerBatteryStateChangedCallback(properties, null, callback));
        assertThrows(NullPointerException.class, () ->
                bm.registerBatteryStateChangedCallback(properties, executor, null));
    }

    @Test
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerRegisterCallback_throwsUnsupported() {
        BatteryManager bm = new BatteryManager(null, null, null);
        BatteryStateFilter properties = new BatteryStateFilter.Builder().build();
        Executor executor = Runnable::run;
        BatteryStateChangedCallback callback = new BatteryStateChangedCallback() {
            @Override
            public void onStateChanged(BatteryStateFilter p, BatteryState s) {}
            @Override
            public void onError(int errorCode, String errorMsg) {}
        };

        // registerBatteryStateChangedCallback is not yet implemented in this phase of the work,
        // so it unconditionally throws UnsupportedOperationException.
        assertThrows(UnsupportedOperationException.class, () ->
                bm.registerBatteryStateChangedCallback(properties, executor, callback));
    }

    @Test
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerUnregisterCallback_nullParam() {
        BatteryManager bm = new BatteryManager(null, null, null);
        assertThrows(NullPointerException.class, () ->
                bm.unregisterBatteryStateChangedCallback(null));
    }

    @Test
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerUnregisterCallback_throwsUnsupported() {
        BatteryManager bm = new BatteryManager(null, null, null);
        BatteryStateChangedCallback callback = new BatteryStateChangedCallback() {
            @Override
            public void onStateChanged(BatteryStateFilter p, BatteryState s) {}
            @Override
            public void onError(int errorCode, String errorMsg) {}
        };

        // unregisterBatteryStateChangedCallback is not yet implemented in this phase of the work,
        // so it unconditionally throws UnsupportedOperationException.
        assertThrows(UnsupportedOperationException.class, () ->
                bm.unregisterBatteryStateChangedCallback(callback));
    }

    @Test
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerGetBooleanProperty_nullRegistrarReturnsFalse() {
        BatteryManager bm = new BatteryManager(null, null, null);
        assertThat(bm.getBooleanProperty(BatteryManager.BATTERY_PROPERTY_PLUGGED_IN)).isFalse();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerGetBooleanProperty() throws Exception {
        IBatteryPropertiesRegistrar registrar = new IBatteryPropertiesRegistrar.Stub() {
            @Override
            public int getProperty(int id, BatteryProperty prop) {
                if (id == BatteryManager.BATTERY_PROPERTY_PLUGGED_IN) {
                    prop.setBoolean(true);
                    return 0;
                } else if (id == BatteryManager.BATTERY_PROPERTY_POWER_SAVE) {
                    prop.setBoolean(false);
                    return 0;
                } else if (id == BatteryManager.BATTERY_PROPERTY_EXTREME_POWER_SAVE) {
                    prop.setBoolean(false);
                    return 0;
                } else if (id == BatteryManager.BATTERY_PROPERTY_STATE_UNKNOWN) {
                    prop.setBoolean(false);
                    return 0;
                } else if (id == BatteryManager.BATTERY_PROPERTY_SHOW_BATTERY_PERCENT_SETTING) {
                    prop.setBoolean(true);
                    return 0;
                }
                return -1;
            }
            @Override
            public void scheduleUpdate() {}
            @Override
            public boolean registerBatteryStateChangedListener(
                    int filter, IBatteryStateListener listener) {
                return false;
            }
            @Override
            public boolean unregisterBatteryStateChangedListener(
                    IBatteryStateListener listener) {
                return false;
            }
            @Override
            public BatteryState getBatteryState() {
                return null;
            }
        };

        BatteryManager bm = new BatteryManager(null, null, registrar);
        assertThat(bm.getBooleanProperty(BatteryManager.BATTERY_PROPERTY_PLUGGED_IN)).isTrue();
        assertThat(bm.getBooleanProperty(BatteryManager.BATTERY_PROPERTY_POWER_SAVE)).isFalse();
        assertThat(bm.getBooleanProperty(
                BatteryManager.BATTERY_PROPERTY_EXTREME_POWER_SAVE)).isFalse();
        assertThat(bm.getBooleanProperty(BatteryManager.BATTERY_PROPERTY_STATE_UNKNOWN)).isFalse();
        assertThat(bm.getBooleanProperty(
                BatteryManager.BATTERY_PROPERTY_SHOW_BATTERY_PERCENT_SETTING)).isTrue();
        assertThat(bm.getBooleanProperty(999)).isFalse();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerGetLongProperty() throws Exception {
        IBatteryPropertiesRegistrar registrar = new IBatteryPropertiesRegistrar.Stub() {
            @Override
            public int getProperty(int id, BatteryProperty prop) {
                if (id == BatteryManager.BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE) {
                    prop.setLong(3600000L);
                    return 0;
                } else if (id == BatteryManager.BATTERY_PROPERTY_PLUGGED_TYPE) {
                    prop.setLong(BatteryManager.BATTERY_PLUGGED_USB);
                    return 0;
                }
                return -1;
            }
            @Override
            public void scheduleUpdate() {}
            @Override
            public boolean registerBatteryStateChangedListener(
                    int filter, IBatteryStateListener listener) {
                return false;
            }
            @Override
            public boolean unregisterBatteryStateChangedListener(
                    IBatteryStateListener listener) {
                return false;
            }
            @Override
            public BatteryState getBatteryState() {
                return null;
            }
        };

        BatteryManager bm = new BatteryManager(null, null, registrar);
        assertThat(bm.getLongProperty(
                BatteryManager.BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE))
                .isEqualTo(3600000L);
        assertThat(bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_PLUGGED_TYPE))
                .isEqualTo((long) BatteryManager.BATTERY_PLUGGED_USB);
        assertThat(bm.getLongProperty(999)).isEqualTo(Long.MIN_VALUE);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerQueryProperty_cachedWithinTimeout() throws Exception {
        BatteryManager batteryManager =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        BatteryState mockState1 = new BatteryState.Builder()
                .setBatteryLevel(80)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .build();
        BatteryState mockState2 = new BatteryState.Builder()
                .setBatteryLevel(75)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_DISCHARGING)
                .build();

        when(mBatteryPropertiesRegistrar.getBatteryState())
                .thenReturn(mockState1).thenReturn(mockState2);

        // Query capacity first time: cache miss, calls getBatteryState() and NOT getProperty()
        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .isEqualTo(80);
        verify(mBatteryPropertiesRegistrar, times(1)).getBatteryState();
        verify(mBatteryPropertiesRegistrar, never()).getProperty(anyInt(), any());

        // Query capacity second time immediately: cache hit, returns 80 and does not call registrar
        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .isEqualTo(80);
        // Query status immediately: cache hit, returns CHARGING and does not call registrar
        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS))
                .isEqualTo(BatteryManager.BATTERY_STATUS_CHARGING);
        verify(mBatteryPropertiesRegistrar, times(1)).getBatteryState();
        verify(mBatteryPropertiesRegistrar, never()).getProperty(anyInt(), any());

        // Simulate cache expiration (150ms timeout) without sleeping
        batteryManager.setCacheTimestampForTest(SystemClock.elapsedRealtime() - 200L);

        // Query capacity again: cache expired, calls getBatteryState() and NOT getProperty()
        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .isEqualTo(75);
        verify(mBatteryPropertiesRegistrar, times(2)).getBatteryState();
        verify(mBatteryPropertiesRegistrar, never()).getProperty(anyInt(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerCaching_instanceIsolation() throws Exception {
        BatteryManager bm1 =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);
        BatteryManager bm2 =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        BatteryState mockState1 = new BatteryState.Builder().setBatteryLevel(90).build();
        BatteryState mockState2 = new BatteryState.Builder().setBatteryLevel(50).build();

        when(mBatteryPropertiesRegistrar.getBatteryState())
                .thenReturn(mockState1).thenReturn(mockState2);

        // Query bm1: populates bm1's cache
        assertThat(bm1.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).isEqualTo(90);
        verify(mBatteryPropertiesRegistrar, times(1)).getBatteryState();

        // Query bm2: bm2 has its own cache, so it misses and fetches fresh state
        assertThat(bm2.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).isEqualTo(50);
        verify(mBatteryPropertiesRegistrar, times(2)).getBatteryState();
    }

    @Test
    @DisableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerQueryProperty_flagDisabled_callsGetPropertyEveryTime()
            throws Exception {
        BatteryManager batteryManager =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        when(mBatteryPropertiesRegistrar.getProperty(
                eq(BatteryManager.BATTERY_PROPERTY_CAPACITY), any(BatteryProperty.class)))
                .thenAnswer(invocation -> {
                    BatteryProperty prop = invocation.getArgument(1);
                    prop.setLong(80);
                    return 0;
                });

        // Query capacity with flag disabled: does NOT call getBatteryState(), calls getProperty()
        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .isEqualTo(80);
        verify(mBatteryPropertiesRegistrar, never()).getBatteryState();
        verify(mBatteryPropertiesRegistrar, times(1))
                .getProperty(eq(BatteryManager.BATTERY_PROPERTY_CAPACITY), any());

        // Query capacity again immediately: no caching, calls getProperty() a second time
        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .isEqualTo(80);
        verify(mBatteryPropertiesRegistrar, never()).getBatteryState();
        verify(mBatteryPropertiesRegistrar, times(2))
                .getProperty(eq(BatteryManager.BATTERY_PROPERTY_CAPACITY), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerQueryAllProperties_cachedWithinTimeout() throws Exception {
        BatteryManager batteryManager =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        BatteryState mockState = new BatteryState.Builder()
                .setBatteryLevel(80)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .setPluggedIn(true)
                .setBatteryDefenderActive(true)
                .setIncompatibleCharging(false)
                .setPowerSaveEnabled(true)
                .setExtremePowerSaveEnabled(false)
                .setStateUnknown(false)
                .setShowBatteryPercentSettingEnabled(true)
                .setBatteryTimeRemainingEstimateMillis(3600000L)
                .setPluggedType(BatteryManager.BATTERY_PLUGGED_AC)
                .build();

        when(mBatteryPropertiesRegistrar.getBatteryState()).thenReturn(mockState);

        // First call caches the state:
        assertThat(batteryManager.getBooleanProperty(BatteryManager.BATTERY_PROPERTY_PLUGGED_IN))
                .isTrue();
        verify(mBatteryPropertiesRegistrar, times(1)).getBatteryState();
        verify(mBatteryPropertiesRegistrar, never()).getProperty(anyInt(), any());

        // Subsequent queries within cache window use the cached state:
        assertThat(batteryManager.getIntProperty(
                BatteryManager.BATTERY_PROPERTY_CAPACITY)).isEqualTo(80);
        assertThat(batteryManager.getIntProperty(
                BatteryManager.BATTERY_PROPERTY_STATUS))
                .isEqualTo(BatteryManager.BATTERY_STATUS_CHARGING);

        assertThat(batteryManager.getBooleanProperty(
                BatteryManager.BATTERY_PROPERTY_BATTERY_DEFENDER_ACTIVE)).isTrue();
        assertThat(batteryManager.getBooleanProperty(
                BatteryManager.BATTERY_PROPERTY_INCOMPATIBLE_CHARGING)).isFalse();
        assertThat(batteryManager.getBooleanProperty(
                BatteryManager.BATTERY_PROPERTY_POWER_SAVE)).isTrue();
        assertThat(batteryManager.getBooleanProperty(
                BatteryManager.BATTERY_PROPERTY_EXTREME_POWER_SAVE)).isFalse();
        assertThat(batteryManager.getBooleanProperty(
                BatteryManager.BATTERY_PROPERTY_STATE_UNKNOWN)).isFalse();
        assertThat(batteryManager.getBooleanProperty(
                BatteryManager.BATTERY_PROPERTY_SHOW_BATTERY_PERCENT_SETTING)).isTrue();

        assertThat(batteryManager.getLongProperty(
                BatteryManager.BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE))
                .isEqualTo(3600000L);
        assertThat(batteryManager.getIntProperty(
                BatteryManager.BATTERY_PROPERTY_PLUGGED_TYPE))
                .isEqualTo(BatteryManager.BATTERY_PLUGGED_AC);

        // Verify still only 1 IPC call to getBatteryState() occurred and 0 to getProperty()
        verify(mBatteryPropertiesRegistrar, times(1)).getBatteryState();
        verify(mBatteryPropertiesRegistrar, never()).getProperty(anyInt(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerQueryProperty_uninitializedLevel_returnsIntegerMinValue()
            throws Exception {
        BatteryManager batteryManager =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        BatteryState uninitializedState = new BatteryState.Builder()
                .setBatteryLevel(-1)
                .setBatteryStatus(0)
                .build();

        when(mBatteryPropertiesRegistrar.getBatteryState()).thenReturn(uninitializedState);

        // When targetSdkVersion >= P, getIntProperty() maps Long.MIN_VALUE to Integer.MIN_VALUE
        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .isEqualTo(Integer.MIN_VALUE);
        assertThat(batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .isEqualTo(Long.MIN_VALUE);
        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS))
                .isEqualTo(Integer.MIN_VALUE);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerGetIntProperty_unprivileged_succeeds() throws Exception {
        BatteryManager batteryManager =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        BatteryState unprivilegedState = new BatteryState.Builder()
                .setBatteryLevel(88)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .build();
        when(mBatteryPropertiesRegistrar.getBatteryState()).thenReturn(unprivilegedState);

        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .isEqualTo(88);
        assertThat(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS))
                .isEqualTo(BatteryManager.BATTERY_STATUS_CHARGING);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerQueryProperty_uninitializedEstimate_returnsLongMinValue()
            throws Exception {
        BatteryManager batteryManager =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        BatteryState uninitializedState = new BatteryState.Builder()
                .setBatteryTimeRemainingEstimateMillis(-1L)
                .build();
        when(mBatteryPropertiesRegistrar.getBatteryState()).thenReturn(uninitializedState);

        assertThat(batteryManager.getLongProperty(
                BatteryManager.BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE))
                .isEqualTo(Long.MIN_VALUE);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerGetBooleanProperty_unprivileged_fallsThroughToService()
            throws Exception {
        BatteryManager batteryManager =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        // Service returns only unprivileged properties (level and status)
        BatteryState unprivilegedState = new BatteryState.Builder()
                .setBatteryLevel(88)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .build();
        when(mBatteryPropertiesRegistrar.getBatteryState()).thenReturn(unprivilegedState);

        // When unprivileged caller queries privileged boolean property, getBatteryState()
        // does not contain FLAG_PLUGGED_IN. BatteryManager falls through to getProperty(),
        // which throws SecurityException.
        when(mBatteryPropertiesRegistrar.getProperty(
                eq(BatteryManager.BATTERY_PROPERTY_PLUGGED_IN), any()))
                .thenThrow(new SecurityException("Requires BATTERY_STATS permission"));

        assertThrows(SecurityException.class, () ->
                batteryManager.getBooleanProperty(BatteryManager.BATTERY_PROPERTY_PLUGGED_IN));
    }

    @Test
    @DisableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManagerGetBooleanProperty_flagDisabled_callsGetPropertyEveryTime()
            throws Exception {
        BatteryManager batteryManager =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        when(mBatteryPropertiesRegistrar.getProperty(
                eq(BatteryManager.BATTERY_PROPERTY_PLUGGED_IN), any()))
                .thenAnswer(invocation -> {
                    BatteryProperty prop = invocation.getArgument(1);
                    prop.setBoolean(true);
                    return 0;
                });

        assertThat(batteryManager.getBooleanProperty(
                BatteryManager.BATTERY_PROPERTY_PLUGGED_IN)).isTrue();
        verify(mBatteryPropertiesRegistrar, times(1))
                .getProperty(eq(BatteryManager.BATTERY_PROPERTY_PLUGGED_IN), any());
        verify(mBatteryPropertiesRegistrar, never()).getBatteryState();
    }

    @Test
    public void testBatteryState_creatorNewArrayAndDescribeContents() {
        BatteryState[] array = BatteryState.CREATOR.newArray(5);
        assertThat(array).isNotNull();
        assertThat(array.length).isEqualTo(5);

        BatteryState state = new BatteryState.Builder().build();
        assertThat(state.describeContents()).isEqualTo(0);
    }

    @Test
    public void testBatteryState_equalsAndHashCodeComprehensive() {
        BatteryState base = new BatteryState.Builder()
                .setBatteryLevel(80)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .setPluggedIn(true)
                .setPluggedType(BatteryManager.BATTERY_PLUGGED_USB)
                .setBatteryDefenderActive(true)
                .setIncompatibleCharging(true)
                .setPowerSaveEnabled(true)
                .setExtremePowerSaveEnabled(true)
                .setStateUnknown(true)
                .setShowBatteryPercentSettingEnabled(true)
                .setBatteryTimeRemainingEstimateMillis(3600000L)
                .build();

        BatteryState same = new BatteryState.Builder()
                .setBatteryLevel(80)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .setPluggedIn(true)
                .setPluggedType(BatteryManager.BATTERY_PLUGGED_USB)
                .setBatteryDefenderActive(true)
                .setIncompatibleCharging(true)
                .setPowerSaveEnabled(true)
                .setExtremePowerSaveEnabled(true)
                .setStateUnknown(true)
                .setShowBatteryPercentSettingEnabled(true)
                .setBatteryTimeRemainingEstimateMillis(3600000L)
                .build();

        assertThat(base).isEqualTo(same);
        assertThat(base.hashCode()).isEqualTo(same.hashCode());
        assertThat(base).isNotEqualTo(null);
        assertThat(base.equals((Object) "not a BatteryState")).isFalse();

        BatteryState diffFilter = new BatteryState.Builder()
                .setPropertiesFilter(0)
                .build();
        assertThat(base).isNotEqualTo(diffFilter);

        assertThat(base).isNotEqualTo(
                new BatteryState.Builder().setBatteryLevel(50).build());
        assertThat(base).isNotEqualTo(new BatteryState.Builder()
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_FULL).build());
        assertThat(base).isNotEqualTo(
                new BatteryState.Builder().setPluggedIn(false).build());
        assertThat(base).isNotEqualTo(new BatteryState.Builder()
                .setPluggedType(BatteryManager.BATTERY_PLUGGED_AC).build());
        assertThat(base).isNotEqualTo(new BatteryState.Builder()
                .setBatteryDefenderActive(false).build());
        assertThat(base).isNotEqualTo(new BatteryState.Builder()
                .setIncompatibleCharging(false).build());
        assertThat(base).isNotEqualTo(new BatteryState.Builder()
                .setPowerSaveEnabled(false).build());
        assertThat(base).isNotEqualTo(new BatteryState.Builder()
                .setExtremePowerSaveEnabled(false).build());
        assertThat(base).isNotEqualTo(new BatteryState.Builder()
                .setStateUnknown(false).build());
        assertThat(base).isNotEqualTo(new BatteryState.Builder()
                .setShowBatteryPercentSettingEnabled(false).build());
        assertThat(base).isNotEqualTo(new BatteryState.Builder()
                .setBatteryTimeRemainingEstimateMillis(1000L).build());
    }

    @Test
    public void testBatteryState_hasPropertyForAllFlags() {
        BatteryState allState = new BatteryState.Builder()
                .setPropertiesFilter(BatteryStateFlags.ALL_PROPERTIES_MASK)
                .build();
        assertThat(allState.hasProperty(BatteryStateFlags.FLAG_BATTERY_LEVEL)).isTrue();
        assertThat(allState.hasProperty(BatteryStateFlags.FLAG_BATTERY_STATUS)).isTrue();
        assertThat(allState.hasProperty(BatteryStateFlags.FLAG_PLUGGED_IN)).isTrue();
        assertThat(allState.hasProperty(BatteryStateFlags.FLAG_BATTERY_DEFENDER_ACTIVE)).isTrue();
        assertThat(allState.hasProperty(BatteryStateFlags.FLAG_INCOMPATIBLE_CHARGING)).isTrue();
        assertThat(allState.hasProperty(BatteryStateFlags.FLAG_POWER_SAVE)).isTrue();
        assertThat(allState.hasProperty(BatteryStateFlags.FLAG_EXTREME_POWER_SAVE)).isTrue();
        assertThat(allState.hasProperty(BatteryStateFlags.FLAG_STATE_UNKNOWN)).isTrue();
        assertThat(allState.hasProperty(
                BatteryStateFlags.FLAG_SHOW_BATTERY_PERCENT_SETTING)).isTrue();
        assertThat(allState.hasProperty(
                BatteryStateFlags.FLAG_BATTERY_TIME_REMAINING_ESTIMATE)).isTrue();
        assertThat(allState.hasProperty(BatteryStateFlags.FLAG_PLUGGED_TYPE)).isTrue();

        BatteryState noneState = new BatteryState.Builder()
                .setPropertiesFilter(0)
                .build();
        assertThat(noneState.hasProperty(BatteryStateFlags.FLAG_BATTERY_LEVEL)).isFalse();
        assertThat(noneState.hasProperty(BatteryStateFlags.FLAG_BATTERY_STATUS)).isFalse();
        assertThat(noneState.hasProperty(BatteryStateFlags.FLAG_PLUGGED_IN)).isFalse();
        assertThat(noneState.hasProperty(BatteryStateFlags.FLAG_BATTERY_DEFENDER_ACTIVE)).isFalse();
        assertThat(noneState.hasProperty(BatteryStateFlags.FLAG_INCOMPATIBLE_CHARGING)).isFalse();
        assertThat(noneState.hasProperty(BatteryStateFlags.FLAG_POWER_SAVE)).isFalse();
        assertThat(noneState.hasProperty(BatteryStateFlags.FLAG_EXTREME_POWER_SAVE)).isFalse();
        assertThat(noneState.hasProperty(BatteryStateFlags.FLAG_STATE_UNKNOWN)).isFalse();
        assertThat(noneState.hasProperty(
                BatteryStateFlags.FLAG_SHOW_BATTERY_PERCENT_SETTING)).isFalse();
        assertThat(noneState.hasProperty(
                BatteryStateFlags.FLAG_BATTERY_TIME_REMAINING_ESTIMATE)).isFalse();
        assertThat(noneState.hasProperty(BatteryStateFlags.FLAG_PLUGGED_TYPE)).isFalse();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManager_queryStringProperty() throws Exception {
        BatteryManager bmNull = new BatteryManager(mContext, mBatteryStats, null);
        assertThat(bmNull.getStringProperty(BatteryManager.BATTERY_PROPERTY_MANUFACTURER)).isNull();

        when(mBatteryPropertiesRegistrar.getProperty(
                eq(BatteryManager.BATTERY_PROPERTY_MANUFACTURER), any(BatteryProperty.class)))
                .thenAnswer(invocation -> {
                    BatteryProperty prop = invocation.getArgument(1);
                    prop.setString("Google");
                    return 0;
                });
        when(mBatteryPropertiesRegistrar.getProperty(
                eq(BatteryManager.BATTERY_PROPERTY_MODEL_NAME), any(BatteryProperty.class)))
                .thenReturn(-1);

        BatteryManager bm =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);
        assertThat(bm.getStringProperty(BatteryManager.BATTERY_PROPERTY_MANUFACTURER))
                .isEqualTo("Google");
        assertThat(bm.getStringProperty(BatteryManager.BATTERY_PROPERTY_MODEL_NAME)).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManager_queryProperty_hardwarePropertiesFallthrough()
            throws Exception {
        BatteryManager bmNull = new BatteryManager(mContext, mBatteryStats, null);
        assertThat(bmNull.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER))
                .isEqualTo(Integer.MIN_VALUE);
        assertThat(bmNull.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER))
                .isEqualTo(Long.MIN_VALUE);

        when(mBatteryPropertiesRegistrar.getProperty(
                eq(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER), any(BatteryProperty.class)))
                .thenAnswer(invocation -> {
                    BatteryProperty prop = invocation.getArgument(1);
                    prop.setLong(3000000L);
                    return 0;
                });

        BatteryManager bm =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);
        assertThat(bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER))
                .isEqualTo(3000000L);
        verify(mBatteryPropertiesRegistrar, never()).getBatteryState();
        verify(mBatteryPropertiesRegistrar, times(1))
                .getProperty(eq(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATE_CHANGE_LISTENER)
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManager_resetCacheForTest() throws Exception {
        BatteryManager bm =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);

        BatteryState state1 = new BatteryState.Builder().setBatteryLevel(80).build();
        BatteryState state2 = new BatteryState.Builder().setBatteryLevel(90).build();

        when(mBatteryPropertiesRegistrar.getBatteryState())
                .thenReturn(state1).thenReturn(state2);

        assertThat(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).isEqualTo(80);
        verify(mBatteryPropertiesRegistrar, times(1)).getBatteryState();

        bm.resetCacheForTest();

        assertThat(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).isEqualTo(90);
        verify(mBatteryPropertiesRegistrar, times(2)).getBatteryState();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = BatteryManager.class)
    public void testBatteryManager_isChargingAndSetDelay() throws Exception {
        when(mBatteryStats.isCharging()).thenReturn(true);
        when(mBatteryStats.setChargingStateUpdateDelayMillis(500)).thenReturn(true);

        BatteryManager bm =
                new BatteryManager(mContext, mBatteryStats, mBatteryPropertiesRegistrar);
        assertThat(bm.isCharging()).isTrue();
        assertThat(bm.setChargingStateUpdateDelayMillis(500)).isTrue();
    }
}
