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
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static com.google.common.truth.Truth.assertThat;

import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.testing.TestableContext;
import android.testing.TestableResources;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.R;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class DreamPolicyStateTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final TestableContext mContext = new TestableContext(getInstrumentation().getContext());

    private TestableResources mResources;

    @Before
    public void setUp() {
        mResources = mContext.getOrCreateTestableResources();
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
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, false);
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
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, false);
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
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, false);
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
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, false);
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
    public void isDreamConditionActive_allEnabled_activatesOnSleepTakesPrecedence() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, false);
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
    }

    @Test
    public void isDreamConditionActive_dockAndPosturedEnabled_activatesOnDockTakesPrecedence() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, false);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 1);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 1);
        DreamPolicyState policyState = createDreamPolicyState();
        setNotPostured(policyState);
        setNotCharging(policyState);

        setUndocked(policyState);
        assertThat(policyState.isDreamConditionActive()).isFalse();

        setDocked(policyState);
        assertThat(policyState.isDreamConditionActive()).isTrue();
    }

    @Test
    public void isDreamConditionActive_noneEnabled_returnsFalse() {
        mResources.addOverride(R.bool.config_supportDreamWirelessChargingRestriction, false);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        putSecureSetting(Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 0);
        DreamPolicyState policyState = createDreamPolicyState();
        setPostured(policyState);
        setDocked(policyState);
        setWiredCharging(policyState);

        assertThat(policyState.isDreamConditionActive()).isFalse();
    }

    private static void setWiredCharging(DreamPolicyState policyState) {
        policyState.updateBatteryStatus(/* isCharging= */ true, /* isWirelessCharging= */ false);
    }

    private static void setWirelessCharging(DreamPolicyState policyState) {
        policyState.updateBatteryStatus(/* isCharging= */ true, /* isWirelessCharging= */ true);
    }

    private static void setNotCharging(DreamPolicyState policyState) {
        policyState.updateBatteryStatus(/* isCharging= */ false, /* isWirelessCharging= */ false);
    }

    private static void setDocked(DreamPolicyState policyState) {
        policyState.updateDockStatus(/* isDocked= */ true);
    }

    private static void setUndocked(DreamPolicyState policyState) {
        policyState.updateDockStatus(/* isDocked= */ false);
    }

    private static void setPostured(DreamPolicyState policyState) {
        policyState.updatePosturedStatus(/* isPostured= */ true);
    }

    private static void setNotPostured(DreamPolicyState policyState) {
        policyState.updatePosturedStatus(/* isPostured= */ false);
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
        DreamPolicyState policyState = new DreamPolicyState(mResources.getResources());
        policyState.updateSettings(mContext.getContentResolver());
        return policyState;
    }
}
