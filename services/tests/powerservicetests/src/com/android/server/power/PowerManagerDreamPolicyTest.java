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

package com.android.server.power;

import static android.service.dreams.Flags.FLAG_DREAMS_V2;
import static android.service.dreams.Flags.FLAG_NAP_WHEN_DREAM_ENABLED;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import android.content.Intent;
import android.os.BatteryManager;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.testing.TestableContext;
import android.testing.TestableResources;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class PowerManagerDreamPolicyTest {

    @Rule public TestableContext mContext = new TestableContext(getInstrumentation().getContext());
    @Rule public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private TestableResources mResources;
    private boolean mIsAmbientDisplaySuppressed;
    private boolean mIsPluggedIn;
    private int mPlugType;
    private int mBatteryLevel;
    private int mBatteryHealth;

    @Before
    public void setUp() {
        getInstrumentation().getUiAutomation().adoptShellPermissionIdentity();
        mResources = mContext.getOrCreateTestableResources();
        mResources.addOverride(com.android.internal.R.bool.config_dreamsSupported, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, true);
        mIsAmbientDisplaySuppressed = false;
        mIsPluggedIn = true;
        mPlugType = BatteryManager.BATTERY_PLUGGED_AC;
        mBatteryHealth = BatteryManager.BATTERY_HEALTH_GOOD;
        mBatteryLevel = 100;
    }

    @After
    public void tearDown() {
        getInstrumentation().getUiAutomation().dropShellPermissionIdentity();
    }

    @Test
    public void canDreamLocked_dreamsNotSupported_returnsFalse() {
        mResources.addOverride(com.android.internal.R.bool.config_dreamsSupported, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isFalse();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isFalse();
    }

    @Test
    public void canDreamLocked_dreamsNotEnabled_returnsFalse() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isFalse();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isFalse();
    }

    @Test
    public void canDreamLocked_dreamsSuppressedByAmbientMode_returnsFalse() {
        mResources.addOverride(
                com.android.internal.R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig,
                true);
        mIsAmbientDisplaySuppressed = true;
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isFalse();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isFalse();
    }

    @Test
    public void canDreamLocked_ambientModeSuppressionDisabled_ignoresAmbientModeSuppression() {
        mResources.addOverride(
                com.android.internal.R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig,
                false);
        mIsAmbientDisplaySuppressed = true;
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isTrue();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isTrue();
    }

    @Test
    public void canDreamLocked_dreamsOnBatteryDisabled_unplugged_returnsFalse() {
        mResources.addOverride(com.android.internal.R.bool.config_dreamsEnabledOnBattery, false);
        unplugged();
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isFalse();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isFalse();
    }

    @Test
    public void canDreamLocked_dreamsOnBatteryEnabled_unpluggedLowBattery_returnsFalse() {
        mResources.addOverride(com.android.internal.R.bool.config_dreamsEnabledOnBattery, true);
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenNotPowered, 50);
        unplugged();
        mBatteryLevel = 49;
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isFalse();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isFalse();
    }

    @Test
    public void canDreamLocked_dreamsOnBatteryEnabled_unpluggedGoodBattery_returnsTrue() {
        mResources.addOverride(com.android.internal.R.bool.config_dreamsEnabledOnBattery, true);
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenNotPowered, 50);
        unplugged();
        mBatteryLevel = 51;
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isTrue();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isTrue();
    }

    @Test
    public void canDreamLocked_dreamsOnBatteryEnabled_unpluggedNoMinBattery_returnsTrue() {
        mResources.addOverride(com.android.internal.R.bool.config_dreamsEnabledOnBattery, true);
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenNotPowered, -1);
        unplugged();
        mBatteryLevel = 1;
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isTrue();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isTrue();
    }

    @Test
    public void canDreamLocked_pluggedInLowBattery_onlyTrueWhenPowerGroupIsKeptAwake() {
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenPowered, 50);
        pluggedIn(BatteryManager.BATTERY_PLUGGED_AC);
        mBatteryLevel = 49;
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isFalse();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isTrue();
    }

    @Test
    public void canDreamLocked_pluggedInGoodBattery_returnsTrue() {
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenPowered, 50);
        pluggedIn(BatteryManager.BATTERY_PLUGGED_AC);
        mBatteryLevel = 51;
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isTrue();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isTrue();
    }

    @Test
    public void canDreamLocked_pluggedInNoMinBattery_returnsTrue() {
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenPowered, -1);
        pluggedIn(BatteryManager.BATTERY_PLUGGED_AC);
        mBatteryLevel = 1;
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ false)).isTrue();
        assertThat(policy.canDreamLocked(/* isPowerGroupBeingKeptAwake= */ true)).isTrue();
    }

    @DisableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_flagDisabled_ignoresDreamsEnabledSettingsAndReturnsTrue() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, true);
        PowerManagerDreamPolicy policy = createDreamPolicy();

        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, false);
        policy.updateSettingsLocked(mContext.getContentResolver());
        assertThat(policy.canNapAtBedTimeLocked()).isTrue();

        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, true);
        policy.updateSettingsLocked(mContext.getContentResolver());
        assertThat(policy.canNapAtBedTimeLocked()).isTrue();
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_dreamsDisabled_returnsFalse() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, false);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, true);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canNapAtBedTimeLocked()).isFalse();
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_dreamsOnSleepEnabled_returnsTrue() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, true);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canNapAtBedTimeLocked()).isTrue();
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_dreamsOnSleepDisabled_returnsFalse() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canNapAtBedTimeLocked()).isFalse();
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_dreamsOnDockEnabled_docked_returnsTrue() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.updateDockStateLocked(Intent.EXTRA_DOCK_STATE_DESK)).isTrue();
        assertThat(policy.canNapAtBedTimeLocked()).isTrue();
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_dreamsOnDockEnabled_undocked_returnsFalse() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        // Already undocked.
        assertThat(policy.updateDockStateLocked(Intent.EXTRA_DOCK_STATE_UNDOCKED)).isFalse();
        assertThat(policy.canNapAtBedTimeLocked()).isFalse();
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_dreamsOnDockDisabled_docked_returnsFalse() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, false);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.updateDockStateLocked(Intent.EXTRA_DOCK_STATE_DESK)).isTrue();
        assertThat(policy.canNapAtBedTimeLocked()).isFalse();
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_dreamsOnPosturedEnabled_postured_returnsTrue() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        policy.updatePosturedStateLocked(true);
        assertThat(policy.canNapAtBedTimeLocked()).isTrue();
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_dreamsOnPosturedEnabled_notPostured_returnsFalse() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        policy.updatePosturedStateLocked(false);
        assertThat(policy.canNapAtBedTimeLocked()).isFalse();
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void canNapAtBedTimeLocked_dreamsOnPosturedDisabled_postured_returnsFalse() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, false);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        policy.updatePosturedStateLocked(true);
        assertThat(policy.canNapAtBedTimeLocked()).isFalse();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void canNapAtBedTimeLocked_wirelessRestrictionEnabled_docked_ignoresRestriction() {
        mResources.addOverride(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.updateDockStateLocked(Intent.EXTRA_DOCK_STATE_DESK)).isTrue();
        assertThat(policy.canNapAtBedTimeLocked()).isTrue();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void canNapAtBedTimeLocked_wirelessRestrictionEnabled_postured_restrictionApplied() {
        mResources.addOverride(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, false);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        policy.updatePosturedStateLocked(true);
        assertThat(policy.canNapAtBedTimeLocked()).isFalse();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void canNapAtBedTimeLocked_wirelessRestrictionEnabled_pluggedIn_restrictionApplied() {
        mResources.addOverride(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, true);
        pluggedIn(BatteryManager.BATTERY_PLUGGED_AC);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canNapAtBedTimeLocked()).isFalse();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void canNapAtBedTimeLocked_wirelessRestrictionEnabled_unplugged_restrictionApplied() {
        mResources.addOverride(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, true);
        unplugged();
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canNapAtBedTimeLocked()).isFalse();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void canNapAtBedTimeLocked_wirelessRestrictionEnabled_wirelessCharging_returnsTrue() {
        mResources.addOverride(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, true);
        pluggedIn(BatteryManager.BATTERY_PLUGGED_WIRELESS);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canNapAtBedTimeLocked()).isTrue();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void canNapAtBedTimeLocked_wirelessRestrictionNotSupported_ignoresRestriction() {
        mResources.addOverride(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction, false);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, true);
        PowerManagerDreamPolicy policy = createDreamPolicy();
        assertThat(policy.canNapAtBedTimeLocked()).isTrue();
    }

    @Test
    public void canKeepDreamingOnCurrentBatteryLevelLocked_noCuttoff_allowsAfterDrain() {
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelDrainCutoff, -1);
        mBatteryLevel = 100;
        PowerManagerDreamPolicy policy = createDreamPolicy();

        mBatteryLevel = 90;
        updateBatteryState(policy, /* isDreaming= */ true);
        assertThat(policy.getDreamsBatteryLevelDrainLocked()).isEqualTo(10);
        assertThat(policy.canKeepDreamingOnCurrentBatteryLevelLocked()).isTrue();

        mBatteryLevel = 10;
        updateBatteryState(policy, /* isDreaming= */ true);
        assertThat(policy.getDreamsBatteryLevelDrainLocked()).isEqualTo(90);
        assertThat(policy.canKeepDreamingOnCurrentBatteryLevelLocked()).isTrue();
    }

    @Test
    public void canKeepDreamingOnCurrentBatteryLevelLocked_cuttoffSet_disallowsAfterDrain() {
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelDrainCutoff, 20);
        mBatteryLevel = 100;
        PowerManagerDreamPolicy policy = createDreamPolicy();

        mBatteryLevel = 90;
        updateBatteryState(policy, /* isDreaming= */ true);
        assertThat(policy.getDreamsBatteryLevelDrainLocked()).isEqualTo(10);
        assertThat(policy.canKeepDreamingOnCurrentBatteryLevelLocked()).isTrue();

        mBatteryLevel = 79;
        updateBatteryState(policy, /* isDreaming= */ true);
        assertThat(policy.getDreamsBatteryLevelDrainLocked()).isEqualTo(21);
        assertThat(policy.canKeepDreamingOnCurrentBatteryLevelLocked()).isFalse();
    }

    @Test
    public void canKeepDreamingOnCurrentBatteryLevelLocked_drainReset_allowsAfterMoreDrain() {
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelDrainCutoff, 20);
        mBatteryLevel = 100;
        PowerManagerDreamPolicy policy = createDreamPolicy();

        mBatteryLevel = 90;
        updateBatteryState(policy, /* isDreaming= */ true);
        assertThat(policy.getDreamsBatteryLevelDrainLocked()).isEqualTo(10);
        assertThat(policy.canKeepDreamingOnCurrentBatteryLevelLocked()).isTrue();

        policy.resetDreamsBatteryLevelDrainLocked();
        assertThat(policy.getDreamsBatteryLevelDrainLocked()).isEqualTo(0);

        mBatteryLevel = 79;
        updateBatteryState(policy, /* isDreaming= */ true);
        assertThat(policy.getDreamsBatteryLevelDrainLocked()).isEqualTo(11);
        assertThat(policy.canKeepDreamingOnCurrentBatteryLevelLocked()).isTrue();
    }

    @Test
    public void canKeepDreamingOnCurrentBatteryLevelLocked_overheatProtectionEnabled_allowsDrain() {
        mResources.addOverride(
                com.android.internal.R.integer.config_dreamsBatteryLevelDrainCutoff, 20);
        mBatteryLevel = 100;
        PowerManagerDreamPolicy policy = createDreamPolicy();

        mBatteryLevel = 90;
        updateBatteryState(policy, /* isDreaming= */ true);
        assertThat(policy.getDreamsBatteryLevelDrainLocked()).isEqualTo(10);
        assertThat(policy.canKeepDreamingOnCurrentBatteryLevelLocked()).isTrue();

        mBatteryHealth = BatteryManager.BATTERY_HEALTH_OVERHEAT;
        mBatteryLevel = 79;
        updateBatteryState(policy, /* isDreaming= */ true);
        assertThat(policy.getDreamsBatteryLevelDrainLocked()).isEqualTo(10);
        assertThat(policy.canKeepDreamingOnCurrentBatteryLevelLocked()).isTrue();
    }

    @Test
    public void canKeepDreamingWhenUnpluggingLocked_returnsValueSet() {
        PowerManagerDreamPolicy policy = createDreamPolicy();

        policy.updateKeepDreamingWhenUnpluggingLocked(true);
        assertThat(policy.canKeepDreamingWhenUnpluggingLocked()).isTrue();

        policy.updateKeepDreamingWhenUnpluggingLocked(false);
        assertThat(policy.canKeepDreamingWhenUnpluggingLocked()).isFalse();
    }

    private PowerManagerDreamPolicy createDreamPolicy() {
        PowerManagerDreamPolicy policy = new PowerManagerDreamPolicy(
                new PowerManagerDreamPolicy.Injector() {
                    @Override
                    public boolean isAmbientDisplaySuppressed() {
                        return mIsAmbientDisplaySuppressed;
                    }
                });
        policy.readConfigurationLocked(mResources.getResources());
        policy.updateSettingsLocked(mContext.getContentResolver());
        updateBatteryState(policy, /* isDreaming= */ false);
        return policy;
    }

    private void pluggedIn(int plugType) {
        mIsPluggedIn = true;
        mPlugType = plugType;
    }

    private void unplugged() {
        mIsPluggedIn = false;
        mPlugType = 0;
    }

    private void updateBatteryState(PowerManagerDreamPolicy policy, boolean isDreaming) {
        policy.updateBatteryStateLocked(mIsPluggedIn, mPlugType, mBatteryLevel, mBatteryHealth,
                isDreaming);
    }

    private void putSecureSetting(String name, boolean value) {
        Settings.Secure.putIntForUser(mContext.getContentResolver(), name, value ? 1 : 0,
                UserHandle.USER_CURRENT);
    }
}
