/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.dreams;

import static android.service.dreams.Flags.FLAG_DREAMS_V2;
import static android.service.dreams.Flags.FLAG_NAP_WHEN_DREAM_ENABLED;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static com.google.common.truth.Truth.assertThat;

import android.os.BatteryManager;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.service.dreams.DreamPolicy;
import android.testing.TestableContext;
import android.testing.TestableResources;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.R;

import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class DreamPolicyStateTest {
    @DreamPolicy.Restriction
    private static final int RESTRICTIONS_NONE = 0;
    @DreamPolicy.Restriction
    private static final int RESTRICTIONS_ALL = -1;

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final TestableContext mContext = new TestableContext(getInstrumentation().getContext());

    /** Test implementation of {@link DreamPolicyState.DreamPolicyCallback}. */
    private final static class TestDreamPolicyCallback
            implements DreamPolicyState.DreamPolicyCallback {
        private final List<DreamPolicy> mDreamPolicies = new ArrayList<>();

        List<DreamPolicy> reportedPolicies() {
            return mDreamPolicies;
        }

        void clearReportedPolicies() {
            mDreamPolicies.clear();
        }

        @Override
        public void onDreamPolicyChanged(DreamPolicy dreamPolicy) {
            mDreamPolicies.add(dreamPolicy);
        }
    }

    private TestableResources mResources;
    private TestDreamPolicyCallback mDreamPolicyCallback;

    @Before
    public void setUp() {
        mResources = mContext.getOrCreateTestableResources();
        mDreamPolicyCallback = new TestDreamPolicyCallback();
        mResources.addOverride(R.bool.config_dreamsSupported, true);
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, false);
        mResources.addOverride(R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig, false);
        mResources.addOverride(R.integer.config_dreamsBatteryLevelMinimumWhenPowered, -1);
        mResources.addOverride(R.integer.config_dreamsBatteryLevelMinimumWhenNotPowered, -1);
        mResources.addOverride(R.integer.config_dreamsBatteryLevelDrainCutoff, -1);
    }

    @Test
    public void areDreamsEnabled_noSetting_returnsDefaultValue() {
        removeSecureSetting(Settings.Secure.SCREENSAVER_ENABLED);

        mResources.addOverride(R.bool.config_dreamsEnabledByDefault, true);
        assertThat(createDreamPolicyState().areDreamsEnabled()).isTrue();

        mResources.addOverride(R.bool.config_dreamsEnabledByDefault, false);
        assertThat(createDreamPolicyState().areDreamsEnabled()).isFalse();
    }

    @Test
    public void areDreamsEnabled_returnsSettingValue() {
        mResources.addOverride(R.bool.config_dreamsEnabledByDefault, true);

        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 0);
        assertThat(createDreamPolicyState().areDreamsEnabled()).isFalse();

        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        assertThat(createDreamPolicyState().areDreamsEnabled()).isTrue();
    }

    @Test
    public void areDreamsDisabledByAmbientModeSuppression_returnsConfigValue() {
        mResources.addOverride(R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig, true);
        assertThat(createDreamPolicyState().areDreamsDisabledByAmbientModeSuppression()).isTrue();

        mResources.addOverride(R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig, false);
        assertThat(createDreamPolicyState().areDreamsDisabledByAmbientModeSuppression()).isFalse();
    }

    @Test
    public void shouldKeepDreamingWhenUnplugging_configEnabled_returnsTrueIfNoSystemComponent() {
        mResources.addOverride(R.bool.config_keepDreamingWhenUnplugging, true);
        DreamPolicyState policyState = createDreamPolicyState();

        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ false);
        assertThat(policyState.shouldKeepDreamingWhenUnplugging()).isTrue();

        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ true);
        assertThat(policyState.shouldKeepDreamingWhenUnplugging()).isFalse();
    }

    @Test
    public void shouldKeepDreamingWhenUnplugging_configDisabled_returnsFalse() {
        mResources.addOverride(R.bool.config_keepDreamingWhenUnplugging, false);
        DreamPolicyState policyState = createDreamPolicyState();

        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ false);
        assertThat(policyState.shouldKeepDreamingWhenUnplugging()).isFalse();

        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ true);
        assertThat(policyState.shouldKeepDreamingWhenUnplugging()).isFalse();
    }

    @Test
    public void isDreamConditionActive_noSetting_usesDefaultValue() {
        removeSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP);
        removeSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK);
        removeSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED);

        mResources.addOverride(R.bool.config_dreamsActivatedOnSleepByDefault, false);
        mResources.addOverride(R.bool.config_dreamsActivatedOnDockByDefault, false);
        mResources.addOverride(R.bool.config_dreamsActivatedOnPosturedByDefault, false);
        DreamPolicyState policyState = createDreamPolicyState();

        setWiredCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();

        mResources.addOverride(R.bool.config_dreamsActivatedOnSleepByDefault, true);
        policyState = createDreamPolicyState();

        setWiredCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();
    }

    @Test
    public void isDreamConditionActive_settingsUpdated_usesNewSettingValue() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setWiredCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        policyState.updateSettings(mContext.getContentResolver());
        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    @EnableFlags(FLAG_DREAMS_V2)
    @Test
    public void isDreamConditionActive_wirelessRestrictionEnabled_returnsTrueOnlyForWireless() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setWirelessCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setWiredCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();

        setNotCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    @EnableFlags(FLAG_DREAMS_V2)
    @Test
    public void isDreamConditionActive_wirelessRestrictionDisabled_returnsTrueWhenCharging() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setWirelessCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setWiredCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setNotCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    @EnableFlags(FLAG_DREAMS_V2)
    @Test
    public void isDreamConditionActive_wirelessRestrictionUnsupported_returnsTrueWhenCharging() {
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setWirelessCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setWiredCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setNotCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    @EnableFlags(FLAG_DREAMS_V2)
    @Test
    public void isDreamConditionActive_wirelessRestrictionOnPostured_returnsTrueOnlyForWireless() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setWirelessCharging(policyState);
        setPostured(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setWirelessCharging(policyState);
        setNotPostured(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();

        setWiredCharging(policyState);
        setPostured(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();

        setNotCharging(policyState);
        setPostured(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    @Test
    public void isDreamConditionActive_dreamOnSleepEnabled_returnsTrueWhenCharging() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setWirelessCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setWiredCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setNotCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    @Test
    public void isDreamConditionActive_dreamOnDockEnabled_returnsTrueWhenDocked() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1); // ignored
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setDocked(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setUndocked(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    @Test
    public void isDreamConditionActive_dreamOnPosturedEnabled_returnsTrueWhenPostured() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setPostured(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setNotPostured(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    @Test
    public void isDreamConditionActive_allEnabled_activatesOnAnyCondition() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 1);
        DreamPolicyState policyState = createDreamPolicyState();

        setNotPostured(policyState);
        setUndocked(policyState);
        setNotCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();

        setWiredCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setWirelessCharging(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setNotCharging(policyState);
        setPostured(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();

        setNotPostured(policyState);
        setDocked(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();
    }

    @Test
    public void isDreamConditionActive_noneEnabled_returnsFalse() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        DreamPolicyState policyState = createDreamPolicyState();
        setPostured(policyState);
        setDocked(policyState);
        setWiredCharging(policyState);

        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void dreamPolicyCallback_settingsChanged_onlyNotifiesWhenPolicyChanged() {
        mResources.addOverride(R.bool.config_keepDreamingWhenUnplugging, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setNotCharging(policyState);
        setUndocked(policyState);
        setNotPostured(policyState);
        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ false);
        policyState.updateSettings(mContext.getContentResolver());
        mDreamPolicyCallback.clearReportedPolicies();

        // Device not docked, so no change to dream policy.
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 1);
        policyState.updateSettings(mContext.getContentResolver());
        assertThat(mDreamPolicyCallback.reportedPolicies()).isEmpty();

        // Device charging, dream policy is notified.
        setWiredCharging(policyState);
        assertThat(mDreamPolicyCallback.reportedPolicies())
                .containsExactly(new DreamPolicy(
                        /* shouldRequestOnScreenTimeout= */ false,
                        /* shouldKeepDreamingWhenUnplugged= */ true,
                        /* isDreamEnabled= */ true,
                        /* dreamRestrictions= */ 0));
        mDreamPolicyCallback.clearReportedPolicies();

        // Device now charging wirelessly, no change to dream policy.
        setWirelessCharging(policyState);
        assertThat(mDreamPolicyCallback.reportedPolicies()).isEmpty();

        // Device is charging and setting enabled, dream policy is notified.
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 1);
        policyState.updateSettings(mContext.getContentResolver());
        assertThat(mDreamPolicyCallback.reportedPolicies())
                .containsExactly(new DreamPolicy(
                        /* shouldRequestOnScreenTimeout= */ true,
                        /* shouldKeepDreamingWhenUnplugged= */ true,
                        /* isDreamEnabled= */ true,
                        /* dreamRestrictions= */ 0));
        mDreamPolicyCallback.clearReportedPolicies();

        // Device not postured but still charging, so no change to dream policy.
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 1);
        policyState.updateSettings(mContext.getContentResolver());
        assertThat(mDreamPolicyCallback.reportedPolicies()).isEmpty();

        // Change to keep dreaming when unplugging, dream policy is dirty.
        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ true);
        assertThat(mDreamPolicyCallback.reportedPolicies())
                .containsExactly(new DreamPolicy(
                        /* shouldRequestOnScreenTimeout= */ true,
                        /* shouldKeepDreamingWhenUnplugged= */ false,
                        /* isDreamEnabled= */ true,
                        /* dreamRestrictions= */ 0));
    }

    @EnableFlags(FLAG_NAP_WHEN_DREAM_ENABLED)
    @Test
    public void getDreamPolicy_shouldRequestOnScreenTimeout_disabledByDreamsSetting() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 0);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState);
        assertThat(policyState.getDreamPolicy().shouldRequestOnScreenTimeout()).isFalse();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void getDreamPolicy_shouldRequestOnScreenTimeout_screenTimeoutDisabledBySettings() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState);
        assertThat(policyState.getDreamPolicy().shouldRequestOnScreenTimeout()).isFalse();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void getDreamPolicy_shouldRequestOnScreenTimeout_restrictedToWirelessCharging() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        DreamPolicyState policyState = createDreamPolicyState();

        setWiredCharging(policyState);
        assertThat(policyState.getDreamPolicy().shouldRequestOnScreenTimeout()).isFalse();

        setWirelessCharging(policyState);
        assertThat(policyState.getDreamPolicy().shouldRequestOnScreenTimeout()).isTrue();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void getDreamPolicy_shouldRequestOnScreenTimeout_enabledForWiredCharging() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState);
        assertThat(policyState.getDreamPolicy().shouldRequestOnScreenTimeout()).isTrue();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void getDreamPolicy_shouldRequestOnScreenTimeout_enabledForDocked() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1); // ignored
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        DreamPolicyState policyState = createDreamPolicyState();
        setDocked(policyState);
        assertThat(policyState.getDreamPolicy().shouldRequestOnScreenTimeout()).isTrue();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void getDreamPolicy_shouldRequestOnScreenTimeout_enabledForPostured() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setPostured(policyState);
        assertThat(policyState.getDreamPolicy().shouldRequestOnScreenTimeout()).isTrue();
    }

    @EnableFlags({FLAG_NAP_WHEN_DREAM_ENABLED, FLAG_DREAMS_V2})
    @Test
    public void getDreamPolicy_shouldRequestOnScreenTimeout_restrictedToWirelessForPostured() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setPostured(policyState);

        setWiredCharging(policyState);
        assertThat(policyState.getDreamPolicy().shouldRequestOnScreenTimeout()).isFalse();

        setWirelessCharging(policyState);
        assertThat(policyState.getDreamPolicy().shouldRequestOnScreenTimeout()).isTrue();
    }

    @Test
    public void getDreamPolicy_shouldKeepDreamingWhenUnplugged_configDisabled() {
        mResources.addOverride(R.bool.config_keepDreamingWhenUnplugging, false);
        DreamPolicyState policyState = createDreamPolicyState();

        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ false);
        assertThat(policyState.getDreamPolicy().shouldKeepDreamingWhenUnplugged()).isFalse();

        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ true);
        assertThat(policyState.getDreamPolicy().shouldKeepDreamingWhenUnplugged()).isFalse();
    }

    @Test
    public void getDreamPolicy_shouldKeepDreamingWhenUnplugged_configEnabled() {
        mResources.addOverride(R.bool.config_keepDreamingWhenUnplugging, true);
        DreamPolicyState policyState = createDreamPolicyState();

        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ false);
        assertThat(policyState.getDreamPolicy().shouldKeepDreamingWhenUnplugged()).isTrue();

        policyState.updateSystemComponentStatus(/* hasSystemDreamComponent= */ true);
        assertThat(policyState.getDreamPolicy().shouldKeepDreamingWhenUnplugged()).isFalse();
    }

    @Test
    public void getDreamPolicy_dreamAllowed_configDisabledNotAllowed() {
        mResources.addOverride(R.bool.config_dreamsSupported, false);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState);
        assertDreamNotAllowed(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_settingsDisabledNotAllowed() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 0);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState);
        assertDreamNotAllowed(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_enabledAndChargingAllowed() {
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState);
        assertDreamAllowedWithNoRestrictions(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_onBatteryDisabledAndNotChargingNotAllowed() {
        mResources.addOverride(R.bool.config_dreamsEnabledOnBattery, false);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setNotCharging(policyState);
        assertDreamNotAllowed(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_onBatteryEnabledAndNotChargingAllowed() {
        mResources.addOverride(R.bool.config_dreamsEnabledOnBattery, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setNotCharging(policyState);
        assertDreamAllowedWithNoRestrictions(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_minBatteryChargingRestriction() {
        mResources.addOverride(R.integer.config_dreamsBatteryLevelMinimumWhenPowered, 90);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();

        setWiredCharging(policyState, /* batteryLevel= */ 100);
        assertDreamAllowedWithNoRestrictions(policyState);

        setWiredCharging(policyState, /* batteryLevel= */ 89);
        assertDreamAllowedWithRestrictions(policyState, DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_minBatteryNotChargingNotAllowed() {
        mResources.addOverride(R.bool.config_dreamsEnabledOnBattery, true);
        mResources.addOverride(R.integer.config_dreamsBatteryLevelMinimumWhenNotPowered, 90);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();

        setNotCharging(policyState, /* batteryLevel= */ 100);
        assertDreamAllowedWithNoRestrictions(policyState);

        setNotCharging(policyState, /* batteryLevel= */ 89);
        assertDreamNotAllowed(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_drainCutoffDisabledAllowed() {
        mResources.addOverride(R.integer.config_dreamsBatteryLevelDrainCutoff, -1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState, /* batteryLevel= */ 100);
        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 50); // drain 50%
        assertDreamAllowedWithNoRestrictions(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_drainCutoffRestriction() {
        mResources.addOverride(R.integer.config_dreamsBatteryLevelDrainCutoff, 10);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState, /* batteryLevel= */ 100);

        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 90); // drain 10%
        assertDreamAllowedWithNoRestrictions(policyState);

        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 89); // drain 11%
        assertDreamAllowedWithRestrictions(policyState, DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_drainResetAllowed() {
        mResources.addOverride(R.integer.config_dreamsBatteryLevelDrainCutoff, 10);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState, /* batteryLevel= */ 100);

        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 89); // drain 11%
        assertDreamAllowedWithRestrictions(policyState, DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE);

        policyState.resetDreamsBatteryLevelDrain();
        assertDreamAllowedWithNoRestrictions(policyState);

        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 88); // drain 1%
        assertDreamAllowedWithNoRestrictions(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_drainAndChargingCalculatedCorrectly() {
        mResources.addOverride(R.integer.config_dreamsBatteryLevelDrainCutoff, 10);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState, /* batteryLevel= */ 100);

        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 95); // drain 5%
        assertDreamAllowedWithNoRestrictions(policyState);

        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 98); // drain still 5%
        assertDreamAllowedWithNoRestrictions(policyState);

        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 91); // drain 12% (5% + 7%)
        assertDreamAllowedWithRestrictions(policyState, DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_drainWhenNotDreamingAllowed() {
        mResources.addOverride(R.integer.config_dreamsBatteryLevelDrainCutoff, 10);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState, /* batteryLevel= */ 100);

        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 89); // drain 11%
        assertDreamAllowedWithRestrictions(policyState, DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE);

        setWiredCharging(policyState, /* batteryLevel= */ 88); // drain reset when not dreaming
        assertDreamAllowedWithNoRestrictions(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_drainWithOverheatProtectionAllowed() {
        mResources.addOverride(R.integer.config_dreamsBatteryLevelDrainCutoff, 10);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState, /* batteryLevel= */ 100);

        setWiredChargingWhileDreaming(policyState, /* batteryLevel= */ 90); // drain 10%
        assertDreamAllowedWithNoRestrictions(policyState);

        // drain under overheat protection ignored
        policyState.updateBatteryStatus(/* isCharging= */ true, /* isWirelessCharging= */ false,
                /* batteryLevel= */ 80, BatteryManager.BATTERY_HEALTH_OVERHEAT,
                /* isDreaming= */ false);
        assertDreamAllowedWithNoRestrictions(policyState);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_ambientSuppressionRestriction() {
        mResources.addOverride(R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig, true);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState);
        assertDreamAllowedWithRestrictions(policyState,
                DreamPolicy.RESTRICTION_AMBIENT_DISPLAY_NOT_SUPPRESSED);
    }

    @Test
    public void getDreamPolicy_dreamAllowed_multipleRestrictions() {
        mResources.addOverride(R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig, true);
        mResources.addOverride(R.integer.config_dreamsBatteryLevelMinimumWhenPowered, 90);
        putSecureSetting(Settings.Secure.SCREENSAVER_ENABLED, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setWiredCharging(policyState, /* batteryLevel= */ 50);
        assertDreamAllowedWithRestrictions(policyState,
                DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE
                        | DreamPolicy.RESTRICTION_AMBIENT_DISPLAY_NOT_SUPPRESSED);
    }

    private static void setWiredCharging(DreamPolicyState state) {
        setWiredCharging(state, /* batteryLevel= */ 100);
    }

    private static void setWiredCharging(DreamPolicyState state, int batteryLevel) {
        state.updateBatteryStatus(/* isCharging= */ true, /* isWirelessCharging= */ false,
                batteryLevel, BatteryManager.BATTERY_HEALTH_GOOD, /* isDreaming= */ false);
    }

    private static void setWiredChargingWhileDreaming(DreamPolicyState state, int batteryLevel) {
        state.updateBatteryStatus(/* isCharging= */ true, /* isWirelessCharging= */ false,
                batteryLevel, BatteryManager.BATTERY_HEALTH_GOOD, /* isDreaming= */ true);
    }

    private static void setWirelessCharging(DreamPolicyState state) {
        state.updateBatteryStatus(/* isCharging= */ true, /* isWirelessCharging= */ true,
                /* batteryLevel= */ 100, BatteryManager.BATTERY_HEALTH_GOOD,
                /* isDreaming= */ false);
    }

    private static void setNotCharging(DreamPolicyState state) {
        setNotCharging(state, /* batteryLevel= */ 100);
    }

    private static void setNotCharging(DreamPolicyState state, int batteryLevel) {
        state.updateBatteryStatus(/* isCharging= */ false, /* isWirelessCharging= */ false,
                batteryLevel, BatteryManager.BATTERY_HEALTH_GOOD, /* isDreaming= */ false);
    }

    private static void setDocked(DreamPolicyState state) {
        state.updateDockStatus(/* isDocked= */ true);
    }

    private static void setUndocked(DreamPolicyState state) {
        state.updateDockStatus(/* isDocked= */ false);
    }

    private static void setPostured(DreamPolicyState state) {
        state.updatePosturedStatus(/* isPostured= */ true);
    }

    private static void setNotPostured(DreamPolicyState state) {
        state.updatePosturedStatus(/* isPostured= */ false);
    }

    private void putSecureSetting(String name, int value) {
        Settings.Secure.putIntForUser(mContext.getContentResolver(), name, value,
                UserHandle.USER_CURRENT);
    }

    private void removeSecureSetting(String name) {
        Settings.Secure.putStringForUser(mContext.getContentResolver(), name, null,
                UserHandle.USER_CURRENT);
    }

    private DreamPolicyState createDreamPolicyState() {
        DreamPolicyState policyState = new DreamPolicyState(mResources.getResources(),
                mDreamPolicyCallback);
        policyState.updateSettings(mContext.getContentResolver());
        return policyState;
    }

    private static void assertDreamNotAllowed(DreamPolicyState policyState) {
        DreamPolicy policy = policyState.getDreamPolicy();
        assertThat(policy.isDreamEnabled()).isFalse();
        assertThat(policy.dreamRestrictions()).isEqualTo(0);
        assertThat(policy.isDreamAllowed(RESTRICTIONS_ALL)).isFalse();
    }

    private static void assertDreamAllowedWithNoRestrictions(DreamPolicyState policyState) {
        DreamPolicy policy = policyState.getDreamPolicy();
        assertThat(policy.isDreamEnabled()).isTrue();
        assertThat(policy.dreamRestrictions()).isEqualTo(RESTRICTIONS_NONE);
        assertThat(policy.isDreamAllowed(RESTRICTIONS_NONE)).isTrue();
        assertThat(policy.isDreamAllowed(RESTRICTIONS_ALL)).isTrue();
    }

    private static void assertDreamAllowedWithRestrictions(DreamPolicyState policyState,
            int expectedRestrictions) {
        DreamPolicy policy = policyState.getDreamPolicy();
        assertThat(policy.isDreamEnabled()).isTrue();
        assertThat(policy.dreamRestrictions()).isEqualTo(expectedRestrictions);
        assertThat(policy.isDreamAllowed(RESTRICTIONS_NONE)).isFalse();
        assertThat(policy.isDreamAllowed(expectedRestrictions)).isTrue();
        assertThat(policy.isDreamAllowed(RESTRICTIONS_ALL)).isTrue();
    }
}
