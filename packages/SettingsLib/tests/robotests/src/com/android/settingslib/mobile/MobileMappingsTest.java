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

package com.android.settingslib.mobile;

import static com.android.settingslib.mobile.MobileMappings.toDisplayIconKey;
import static com.android.settingslib.mobile.MobileMappings.toIconKey;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.os.PersistableBundle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyDisplayInfo;
import android.telephony.TelephonyManager;

import com.android.internal.telephony.flags.Flags;
import com.android.settingslib.SignalIcon.MobileIconGroup;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;

import java.util.Map;

@RunWith(RobolectricTestRunner.class)
public final class MobileMappingsTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private Context mContext;
    @Mock
    private CarrierConfigManager mCarrierConfigManager;
    @Mock
    private SubscriptionManager mSubscriptionManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mContext.getSystemService(Context.CARRIER_CONFIG_SERVICE)).thenReturn(
                mCarrierConfigManager);
        when(mContext.getSystemService(SubscriptionManager.class)).thenReturn(mSubscriptionManager);
        when(mContext.getResources()).thenReturn(
                org.robolectric.RuntimeEnvironment.application.getResources());
    }

    @Test
    @EnableFlags(Flags.FLAG_CUSTOMIZE_LTE_PLUS_ICON)
    public void readConfig_flagEnabled_alwaysShowLtePlusForLteTrue_readsTrue() {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_ALWAYS_SHOW_LTE_PLUS_FOR_LTE_DATA_ICON_BOOL,
                true);
        when(mCarrierConfigManager.getConfigForSubId(anyInt())).thenReturn(bundle);

        MobileMappings.Config config = MobileMappings.Config.readConfig(mContext);

        assertThat(config.alwaysShowLtePlusForLte).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_CUSTOMIZE_LTE_PLUS_ICON)
    public void readConfig_flagEnabled_alwaysShowLtePlusForLteFalse_readsFalse() {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_ALWAYS_SHOW_LTE_PLUS_FOR_LTE_DATA_ICON_BOOL,
                false);
        when(mCarrierConfigManager.getConfigForSubId(anyInt())).thenReturn(bundle);

        MobileMappings.Config config = MobileMappings.Config.readConfig(mContext);

        assertThat(config.alwaysShowLtePlusForLte).isFalse();
    }

    @Test
    @DisableFlags(Flags.FLAG_CUSTOMIZE_LTE_PLUS_ICON)
    public void readConfig_flagDisabled_alwaysShowLtePlusForLteTrue_readsFalse() {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_ALWAYS_SHOW_LTE_PLUS_FOR_LTE_DATA_ICON_BOOL,
                true);
        when(mCarrierConfigManager.getConfigForSubId(anyInt())).thenReturn(bundle);

        MobileMappings.Config config = MobileMappings.Config.readConfig(mContext);

        assertThat(config.alwaysShowLtePlusForLte).isFalse();
    }

    @Test
    public void mapIconSets_alwaysShowLtePlusForLte_show4gForLte_returnsFourGPlus() {
        MobileMappings.Config config = new MobileMappings.Config();
        config.alwaysShowLtePlusForLte = true;
        config.show4gForLte = true;

        Map<String, MobileIconGroup> iconSets = MobileMappings.mapIconSets(config);

        assertThat(iconSets.get(toIconKey(TelephonyManager.NETWORK_TYPE_LTE))).isEqualTo(
                TelephonyIcons.FOUR_G_PLUS);
        assertThat(iconSets.get(
                toDisplayIconKey(TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA))).isEqualTo(
                TelephonyIcons.FOUR_G_PLUS);
    }

    @Test
    public void mapIconSets_alwaysShowLtePlusForLte_show4glteForLte_returnsFourGLtePlus() {
        MobileMappings.Config config = new MobileMappings.Config();
        config.alwaysShowLtePlusForLte = true;
        config.show4glteForLte = true;

        Map<String, MobileIconGroup> iconSets = MobileMappings.mapIconSets(config);

        assertThat(iconSets.get(toIconKey(TelephonyManager.NETWORK_TYPE_LTE))).isEqualTo(
                TelephonyIcons.FOUR_G_LTE_PLUS);
        assertThat(iconSets.get(
                toDisplayIconKey(TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA))).isEqualTo(
                TelephonyIcons.FOUR_G_LTE_PLUS);
    }

    @Test
    public void mapIconSets_alwaysShowLtePlusForLte_default_returnsLtePlus() {
        MobileMappings.Config config = new MobileMappings.Config();
        config.alwaysShowLtePlusForLte = true;

        Map<String, MobileIconGroup> iconSets = MobileMappings.mapIconSets(config);

        assertThat(iconSets.get(toIconKey(TelephonyManager.NETWORK_TYPE_LTE))).isEqualTo(
                TelephonyIcons.LTE_PLUS);
        assertThat(iconSets.get(
                toDisplayIconKey(TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA))).isEqualTo(
                TelephonyIcons.LTE_PLUS);
    }

    @Test
    public void mapIconSets_notAlwaysShowLtePlusForLte_show4gForLte_returnsFourG() {
        MobileMappings.Config config = new MobileMappings.Config();
        config.alwaysShowLtePlusForLte = false;
        config.show4gForLte = true;

        Map<String, MobileIconGroup> iconSets = MobileMappings.mapIconSets(config);

        assertThat(iconSets.get(toIconKey(TelephonyManager.NETWORK_TYPE_LTE))).isEqualTo(
                TelephonyIcons.FOUR_G);
        assertThat(iconSets.get(
                toDisplayIconKey(TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA))).isEqualTo(
                TelephonyIcons.FOUR_G_PLUS);
    }

    @Test
    public void mapIconSets_notAlwaysShowLtePlusForLte_hideLtePlus_returnsFourG() {
        MobileMappings.Config config = new MobileMappings.Config();
        config.alwaysShowLtePlusForLte = false;
        config.show4gForLte = true;
        config.hideLtePlus = true;

        Map<String, MobileIconGroup> iconSets = MobileMappings.mapIconSets(config);

        assertThat(iconSets.get(toIconKey(TelephonyManager.NETWORK_TYPE_LTE))).isEqualTo(
                TelephonyIcons.FOUR_G);
        assertThat(iconSets.get(
                toDisplayIconKey(TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA))).isEqualTo(
                TelephonyIcons.FOUR_G);
    }

    @Test
    public void mapIconSets_alwaysShowLtePlusForLte_and_hideLtePlus_show4gForLte_alwaysShowWins() {
        MobileMappings.Config config = new MobileMappings.Config();
        config.alwaysShowLtePlusForLte = true;
        config.hideLtePlus = true;
        config.show4gForLte = true;

        Map<String, MobileIconGroup> iconSets = MobileMappings.mapIconSets(config);

        // alwaysShowLtePlusForLte takes precedence, so LTE shows 4G+
        assertThat(iconSets.get(toIconKey(TelephonyManager.NETWORK_TYPE_LTE))).isEqualTo(
                TelephonyIcons.FOUR_G_PLUS);
        // and LTE_CA also shows 4G+ (ignoring hideLtePlus)
        assertThat(iconSets.get(
                toDisplayIconKey(TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA))).isEqualTo(
                TelephonyIcons.FOUR_G_PLUS);
    }
}
