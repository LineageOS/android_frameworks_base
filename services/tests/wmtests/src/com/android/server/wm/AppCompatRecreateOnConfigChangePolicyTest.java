/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.wm;

import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.content.pm.ActivityInfo.CONFIG_ASSETS_PATHS;
import static android.content.pm.ActivityInfo.CONFIG_COLOR_MODE;
import static android.content.pm.ActivityInfo.CONFIG_DENSITY;
import static android.content.pm.ActivityInfo.CONFIG_KEYBOARD;
import static android.content.pm.ActivityInfo.CONFIG_KEYBOARD_HIDDEN;
import static android.content.pm.ActivityInfo.CONFIG_NAVIGATION;
import static android.content.pm.ActivityInfo.CONFIG_RESOURCES_UNUSED;
import static android.content.pm.ActivityInfo.CONFIG_TOUCHSCREEN;
import static android.content.pm.ActivityInfo.CONFIG_UI_MODE;
import static android.content.pm.ActivityInfo.SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.window.flags.Flags.FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE;

import static android.content.pm.ActivityInfo.CONFIG_ORIENTATION;
import static android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE;
import static android.content.pm.ActivityInfo.FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES;
import static com.android.window.flags.Flags.FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.spy;

import android.content.ComponentName;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;

import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Tests for {@link AppCompatRecreateOnConfigChangePolicy}.
 *
 * Build/Install/Run:
 * atest WmTests:AppCompatRecreateOnConfigChangePolicyTest
 */
@Presubmit
@RunWith(WindowTestRunner.class)
public class AppCompatRecreateOnConfigChangePolicyTest extends WindowTestsBase {
    @Mock private Context mPackageContext; // App context
    @Mock private Resources mResources;

    private AppCompatRecreateOnConfigChangePolicy mPolicy;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.openMocks(this);

        final ActivityRecord activityRecord = new ActivityBuilder(mAtm).build();
        mPolicy = spy(activityRecord.mAppCompatController.getRecreateOnConfigChangePolicy());

        doReturn(mPackageContext).when(mAtm.mContext)
                .createPackageContextAsUser(anyString(), anyInt(), any(UserHandle.class));
        doReturn(mResources).when(mPackageContext).getResources();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testGetRecreateConfigMask_undefined_equalToZero() {
        Configuration config = new Configuration();
        config.keyboard = Configuration.KEYBOARD_UNDEFINED;
        config.keyboardHidden = Configuration.KEYBOARDHIDDEN_UNDEFINED;
        config.navigation = Configuration.NAVIGATION_UNDEFINED;
        config.touchscreen = Configuration.TOUCHSCREEN_UNDEFINED;
        config.colorMode = Configuration.COLOR_MODE_UNDEFINED;
        doReturn(new Configuration[]{config}).when(mResources).getResourceConfigurations();

        int result = mPolicy.getRecreateConfigMask();
        assertEquals(0, result & CONFIG_KEYBOARD);
        assertEquals(0, result & CONFIG_KEYBOARD_HIDDEN);
        assertEquals(0, result & CONFIG_NAVIGATION);
        assertEquals(0, result & CONFIG_TOUCHSCREEN);
        assertEquals(0, result & CONFIG_COLOR_MODE);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testGetRecreateConfigMask_defined_notEqualToZero() {
        Configuration config = new Configuration();
        config.keyboard = Configuration.KEYBOARD_QWERTY;
        config.keyboardHidden = Configuration.KEYBOARDHIDDEN_NO;
        config.navigation = Configuration.NAVIGATION_DPAD;
        config.touchscreen = Configuration.TOUCHSCREEN_FINGER;
        config.colorMode = Configuration.COLOR_MODE_WIDE_COLOR_GAMUT_YES;
        doReturn(new Configuration[]{config}).when(mResources).getResourceConfigurations();

        int result = mPolicy.getRecreateConfigMask();
        assertNotEquals(0, result & CONFIG_KEYBOARD);
        assertNotEquals(0, result & CONFIG_KEYBOARD_HIDDEN);
        assertNotEquals(0, result & CONFIG_NAVIGATION);
        assertNotEquals(0, result & CONFIG_TOUCHSCREEN);
        assertNotEquals(0, result & CONFIG_COLOR_MODE);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testShouldRelaunchLocked_resourcesUnused_returnsFalse() {
        mPolicy.mActivityRecord.info.configChanges |= CONFIG_RESOURCES_UNUSED;

        boolean result = mPolicy.shouldRelaunchLocked(CONFIG_KEYBOARD, new Configuration());
        assertEquals(false, result);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testShouldRelaunchLocked_vrMode_preO_returnsFalse() {
        mPolicy.mActivityRecord.info.applicationInfo.targetSdkVersion = Build.VERSION_CODES.N_MR1;
        mPolicy.mActivityRecord.requestedVrComponent = new ComponentName("pkg", "cls");
        mPolicy.mActivityRecord.getConfiguration().uiMode |= Configuration.UI_MODE_TYPE_VR_HEADSET;

        Configuration lastReportedConfig = new Configuration();

        boolean result = mPolicy.shouldRelaunchLocked(CONFIG_UI_MODE, lastReportedConfig);
        assertEquals(false, result);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testShouldRelaunchLocked_vrMode_postO_returnsTrue() {
        mPolicy.mActivityRecord.info.applicationInfo.targetSdkVersion = Build.VERSION_CODES.O;
        mPolicy.mActivityRecord.requestedVrComponent = new ComponentName("pkg", "cls");
        mPolicy.mActivityRecord.getConfiguration().uiMode |= Configuration.UI_MODE_TYPE_VR_HEADSET;

        Configuration lastReportedConfig = new Configuration();

        boolean result = mPolicy.shouldRelaunchLocked(CONFIG_UI_MODE, lastReportedConfig);
        assertEquals(true, result);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testShouldRelaunchLocked_deskMode_skipRelaunch() {
        Configuration nonDeskConfig = new Configuration();
        doReturn(new Configuration[] {nonDeskConfig}).when(mResources).getResourceConfigurations();

        mPolicy.mActivityRecord.getConfiguration().uiMode |= Configuration.UI_MODE_TYPE_DESK;

        Configuration lastReportedConfig = new Configuration();

        boolean result = mPolicy.shouldRelaunchLocked(CONFIG_UI_MODE, lastReportedConfig);
        assertEquals(false, result);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testShouldRelaunchLocked_pipMode_skipDensityRelaunch() {
        mPolicy.mActivityRecord.setWindowingMode(WINDOWING_MODE_PINNED);

        boolean result = mPolicy.shouldRelaunchLocked(CONFIG_DENSITY, new Configuration());
        assertEquals(false, result);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testShouldRelaunchLocked_assetsPaths_notAffectActivity_skipRelaunch() {
        mPolicy.mActivityRecord.info.configChanges &= ~CONFIG_ASSETS_PATHS;

        AppCompatResourceOverlayPolicy roPolicy =
                mPolicy.mActivityRecord.mAppCompatController.getResourceOverlayPolicy();
        spyOn(roPolicy);
        doReturn(false).when(roPolicy).doResourceOverlayChangesAffectActivity();

        boolean result = mPolicy.shouldRelaunchLocked(CONFIG_ASSETS_PATHS, new Configuration());
        assertEquals(false, result);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testShouldRelaunchLocked_deskMode_hasDeskResources_returnsTrue() {
        Configuration deskConfig = new Configuration();
        deskConfig.uiMode |= Configuration.UI_MODE_TYPE_DESK;
        doReturn(new Configuration[] {deskConfig}).when(mResources).getResourceConfigurations();

        mPolicy.mActivityRecord.getConfiguration().uiMode |= Configuration.UI_MODE_TYPE_DESK;

        Configuration lastReportedConfig = new Configuration();

        boolean result = mPolicy.shouldRelaunchLocked(CONFIG_UI_MODE, lastReportedConfig);
        assertEquals(true, result);
    }

    /**
     * Verifies that when {@link Flags#FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES} and {@link
     * ActivityInfo#FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES} are enabled, size-related config changes
     * (such as {@link ActivityInfo#CONFIG_SMALLEST_SCREEN_SIZE}) pass {@link
     * AppCompatRecreateOnConfigChangePolicy#shouldRelaunchLocked} and return false for an activity
     * declaring {@link ActivityInfo#CONFIG_ORIENTATION}.
     */
    @Test
    @EnableFlags(FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES)
    @EnableCompatChanges(FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES)
    public void testShouldRelaunchLocked_sizeConsolidated_suppressesRelaunch() {
        mPolicy.mActivityRecord.info.configChanges = CONFIG_ORIENTATION;

        boolean result =
                mPolicy.shouldRelaunchLocked(CONFIG_SMALLEST_SCREEN_SIZE, new Configuration());
        assertFalse(result);
    }

    /**
     * Verifies that {@link
     * AppCompatRecreateOnConfigChangePolicy#isConsolidateSizeConfigChangesOptOut()} correctly
     * returns false by default when no manifest opt-out property is declared.
     */
    @Test
    public void testIsConsolidateSizeConfigChangesOptOut_default_returnsFalse() {
        assertFalse(mPolicy.isConsolidateSizeConfigChangesOptOut());
    }
}
