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

import android.platform.test.annotations.DisabledOnRavenwood;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.Executor;

@RunWith(AndroidJUnit4.class)
public class BatteryStateTest {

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
    }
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
        };

        BatteryManager bm = new BatteryManager(null, null, registrar);
        assertThat(bm.getLongProperty(
                BatteryManager.BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE))
                .isEqualTo(3600000L);
        assertThat(bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_PLUGGED_TYPE))
                .isEqualTo((long) BatteryManager.BATTERY_PLUGGED_USB);
        assertThat(bm.getLongProperty(999)).isEqualTo(Long.MIN_VALUE);
    }
}
