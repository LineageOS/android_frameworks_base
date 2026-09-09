/*
 * Copyright (C) 2016 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */

package android.content.res;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.annotation.NonNull;
import android.app.ResourcesManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.loader.AssetsProvider;
import android.os.Binder;
import android.os.LocaleList;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.Postsubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Display;
import android.view.DisplayAdjustments;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

@Postsubmit
@RunWith(AndroidJUnit4.class)
public class ResourcesManagerTest {
    private static final int SECONDARY_DISPLAY_ID = 1;
    private static final String APP_ONE_RES_DIR = "app_one.apk";
    private static final String APP_ONE_RES_SPLIT_DIR = "app_one_split.apk";
    private static final String APP_TWO_RES_DIR = "app_two.apk";
    private static final String LIB_RES_DIR = "lib.apk";
    private static final String TEST_LIB = "com.android.frameworks.coretests.bdr_helper_app1";

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private ResourcesManager mResourcesManager;
    private ResourcesManager mOldResourcesManager;
    private Map<Integer, DisplayMetrics> mDisplayMetricsMap;

    @Before
    public void setUp() throws Exception {
        mDisplayMetricsMap = new HashMap<>();

        DisplayMetrics defaultDisplayMetrics = new DisplayMetrics();
        defaultDisplayMetrics.setToDefaults();

        // Override defaults (which take device specific properties).
        defaultDisplayMetrics.density = 1.0f;
        defaultDisplayMetrics.densityDpi = DisplayMetrics.DENSITY_DEFAULT;
        defaultDisplayMetrics.xdpi = DisplayMetrics.DENSITY_DEFAULT;
        defaultDisplayMetrics.ydpi = DisplayMetrics.DENSITY_DEFAULT;
        defaultDisplayMetrics.widthPixels = 1440;
        defaultDisplayMetrics.heightPixels = 2960;
        defaultDisplayMetrics.noncompatDensity = defaultDisplayMetrics.density;
        defaultDisplayMetrics.noncompatDensityDpi = defaultDisplayMetrics.densityDpi;
        defaultDisplayMetrics.noncompatXdpi = DisplayMetrics.DENSITY_DEFAULT;
        defaultDisplayMetrics.noncompatYdpi = DisplayMetrics.DENSITY_DEFAULT;
        defaultDisplayMetrics.noncompatWidthPixels = defaultDisplayMetrics.widthPixels;
        defaultDisplayMetrics.noncompatHeightPixels = defaultDisplayMetrics.heightPixels;
        mDisplayMetricsMap.put(Display.DEFAULT_DISPLAY, defaultDisplayMetrics);

        DisplayMetrics secondaryDisplayMetrics = new DisplayMetrics();
        secondaryDisplayMetrics.setTo(defaultDisplayMetrics);
        secondaryDisplayMetrics.widthPixels = 50;
        secondaryDisplayMetrics.heightPixels = 100;
        secondaryDisplayMetrics.noncompatWidthPixels = secondaryDisplayMetrics.widthPixels;
        secondaryDisplayMetrics.noncompatHeightPixels = secondaryDisplayMetrics.heightPixels;
        mDisplayMetricsMap.put(SECONDARY_DISPLAY_ID, secondaryDisplayMetrics);

        mResourcesManager = new ResourcesManager() {
            @Override
            protected AssetManager createAssetManager(@NonNull ResourcesKey key) {
                return new AssetManager();
            }

            @Override
            protected AssetManager createAssetManager(@NonNull final ResourcesKey key,
                    ResourcesManager.ApkAssetsSupplier apkSupplier) {
                return createAssetManager(key);
            }

            @Override
            public DisplayMetrics getDisplayMetrics(int displayId, DisplayAdjustments daj) {
                return mDisplayMetricsMap.get(displayId);
            }
        };
        mOldResourcesManager = ResourcesManager.setInstance(mResourcesManager);
    }

    @After
    public void tearDown() {
        ResourcesManager.setInstance(mOldResourcesManager);
    }

    private Context getContext() {
        return InstrumentationRegistry.getInstrumentation().getContext();
    }

    private PackageManager getPackageManager() {
        return getContext().getPackageManager();
    }

    @Test
    @SmallTest
    public void testMultipleCallsWithIdenticalParametersCacheReference() {
        Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources);

        Resources newResources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(newResources);
        assertSame(resources.getImpl(), newResources.getImpl());
    }

    @Test
    @SmallTest
    public void testMultipleCallsWithDifferentParametersReturnDifferentReferences() {
        Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources);

        Configuration overrideConfig = new Configuration();
        overrideConfig.smallestScreenWidthDp = 200;
        Resources newResources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, overrideConfig,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(newResources);
        assertNotSame(resources, newResources);
    }

    @Test
    @SmallTest
    public void testAddingASplitCreatesANewImpl() {
        Resources resources1 = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources1);

        Resources resources2 = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, new String[] { APP_ONE_RES_SPLIT_DIR }, null, null, null,
                null, null, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null,
                null);
        assertNotNull(resources2);

        assertNotSame(resources1, resources2);
        assertNotSame(resources1.getImpl(), resources2.getImpl());
    }

    @Test
    @SmallTest
    public void testUpdateConfigurationUpdatesAllAssetManagers() {
        Resources resources1 = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources1);

        Resources resources2 = mResourcesManager.getResources(
                null, APP_TWO_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources2);

        Binder activity = new Binder();
        final Configuration overrideConfig = new Configuration();
        overrideConfig.orientation = Configuration.ORIENTATION_LANDSCAPE;
        Resources resources3 = mResourcesManager.getResources(
                activity, APP_ONE_RES_DIR, null, null, null, null, null,
                overrideConfig, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources3);

        // No Resources object should be the same.
        assertNotSame(resources1, resources2);
        assertNotSame(resources1, resources3);
        assertNotSame(resources2, resources3);

        // Each ResourcesImpl should be different.
        assertNotSame(resources1.getImpl(), resources2.getImpl());
        assertNotSame(resources1.getImpl(), resources3.getImpl());
        assertNotSame(resources2.getImpl(), resources3.getImpl());

        Configuration newConfig = new Configuration();
        newConfig.orientation = Configuration.ORIENTATION_LANDSCAPE;
        mResourcesManager.applyConfigurationToResources(newConfig, null);

        final Configuration expectedConfig = new Configuration();
        expectedConfig.setToDefaults();
        expectedConfig.setLocales(LocaleList.getAdjustedDefault());
        expectedConfig.densityDpi = mDisplayMetricsMap.get(Display.DEFAULT_DISPLAY).densityDpi;
        expectedConfig.orientation = Configuration.ORIENTATION_LANDSCAPE;

        assertEquals(expectedConfig, resources1.getConfiguration());
        assertEquals(expectedConfig, resources2.getConfiguration());
        assertEquals(expectedConfig, resources3.getConfiguration());
    }

    @Test
    @SmallTest
    public void testTwoActivitiesWithIdenticalParametersShareImpl() {
        Binder activity1 = new Binder();
        Resources resources1 = mResourcesManager.getResources(
                activity1, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources1);

        Binder activity2 = new Binder();
        Resources resources2 = mResourcesManager.getResources(
                activity2, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources1);

        // The references themselves should be unique.
        assertNotSame(resources1, resources2);

        // The implementations should be the same.
        assertSame(resources1.getImpl(), resources2.getImpl());
    }

    @Test
    @SmallTest
    public void testThemesGetUpdatedWithNewImpl() {
        Binder activity1 = new Binder();
        Resources resources1 = mResourcesManager.createBaseTokenResources(
                activity1, APP_ONE_RES_DIR, null, null, null, null, Display.DEFAULT_DISPLAY, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources1);

        Resources.Theme theme = resources1.newTheme();
        assertSame(resources1, theme.getResources());
        theme.applyStyle(android.R.style.Theme_NoTitleBar, false);

        TypedValue value = new TypedValue();
        assertTrue(theme.resolveAttribute(android.R.attr.windowNoTitle, value, true));
        assertEquals(TypedValue.TYPE_INT_BOOLEAN, value.type);
        assertTrue(value.data != 0);

        final Configuration overrideConfig = new Configuration();
        overrideConfig.orientation = Configuration.ORIENTATION_LANDSCAPE;
        mResourcesManager.updateResourcesForActivity(activity1, overrideConfig,
                Display.DEFAULT_DISPLAY);
        assertSame(resources1, theme.getResources());

        // Make sure we can still access the data.
        assertTrue(theme.resolveAttribute(android.R.attr.windowNoTitle, value, true));
        assertEquals(TypedValue.TYPE_INT_BOOLEAN, value.type);
        assertTrue(value.data != 0);
    }

    @Test
    @SmallTest
    public void testMultipleResourcesForOneActivityGetUpdatedWhenActivityBaseUpdates() {
        Binder activity1 = new Binder();

        // Create a Resources for the Activity.
        Configuration config1 = new Configuration();
        config1.densityDpi = 280;
        Resources resources1 = mResourcesManager.createBaseTokenResources(
                activity1, APP_ONE_RES_DIR, null, null, null, null, Display.DEFAULT_DISPLAY,
                config1, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources1);

        // Create a Resources based on the Activity.
        Configuration config2 = new Configuration();
        config2.screenLayout |= Configuration.SCREENLAYOUT_ROUND_YES;
        Resources resources2 = mResourcesManager.getResources(
                activity1, APP_ONE_RES_DIR, null, null, null, null, null, config2,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources2);

        assertNotSame(resources1, resources2);
        assertNotSame(resources1.getImpl(), resources2.getImpl());

        final Configuration expectedConfig1 = new Configuration();
        expectedConfig1.setToDefaults();
        expectedConfig1.setLocales(LocaleList.getAdjustedDefault());
        expectedConfig1.densityDpi = 280;
        assertEquals(expectedConfig1, resources1.getConfiguration());

        // resources2 should be based on the Activity's override config, so the density should
        // be the same as resources1.
        final Configuration expectedConfig2 = new Configuration();
        expectedConfig2.setToDefaults();
        expectedConfig2.setLocales(LocaleList.getAdjustedDefault());
        expectedConfig2.densityDpi = 280;
        expectedConfig2.screenLayout |= Configuration.SCREENLAYOUT_ROUND_YES;
        assertEquals(expectedConfig2, resources2.getConfiguration());

        // Now update the Activity base override, and both resources should update.
        config1.orientation = Configuration.ORIENTATION_LANDSCAPE;
        mResourcesManager.updateResourcesForActivity(activity1, config1, Display.DEFAULT_DISPLAY);

        expectedConfig1.orientation = Configuration.ORIENTATION_LANDSCAPE;
        assertEquals(expectedConfig1, resources1.getConfiguration());

        expectedConfig2.orientation = Configuration.ORIENTATION_LANDSCAPE;
        assertEquals(expectedConfig2, resources2.getConfiguration());
    }

    @Test
    @SmallTest
    public void testChangingActivityDisplayDoesntOverrideDisplayRequestedByResources() {
        Binder activity = new Binder();

        // Create a base token resources that are based on the default display.
        Resources activityResources = mResourcesManager.createBaseTokenResources(
                activity, APP_ONE_RES_DIR, null, null, null,null, Display.DEFAULT_DISPLAY, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        // Create another resources that explicitly override the display of the base token above
        // and set it to DEFAULT_DISPLAY.
        Resources defaultDisplayResources = mResourcesManager.getResources(
                activity, APP_ONE_RES_DIR, null, null, null, null, Display.DEFAULT_DISPLAY, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);

        assertEquals(mDisplayMetricsMap.get(Display.DEFAULT_DISPLAY).widthPixels,
                activityResources.getDisplayMetrics().widthPixels);
        assertEquals(mDisplayMetricsMap.get(Display.DEFAULT_DISPLAY).heightPixels,
                activityResources.getDisplayMetrics().heightPixels);
        assertEquals(mDisplayMetricsMap.get(Display.DEFAULT_DISPLAY).widthPixels,
                defaultDisplayResources.getDisplayMetrics().widthPixels);
        assertEquals(mDisplayMetricsMap.get(Display.DEFAULT_DISPLAY).widthPixels,
                defaultDisplayResources.getDisplayMetrics().widthPixels);

        // Now change the display of the activity and ensure the activity's display metrics match
        // the new display, but the other resources remain based on the default display.
        mResourcesManager.updateResourcesForActivity(activity, null, SECONDARY_DISPLAY_ID);

        assertEquals(mDisplayMetricsMap.get(SECONDARY_DISPLAY_ID).widthPixels,
                activityResources.getDisplayMetrics().widthPixels);
        assertEquals(mDisplayMetricsMap.get(SECONDARY_DISPLAY_ID).heightPixels,
                activityResources.getDisplayMetrics().heightPixels);
        assertEquals(mDisplayMetricsMap.get(Display.DEFAULT_DISPLAY).widthPixels,
                defaultDisplayResources.getDisplayMetrics().widthPixels);
        assertEquals(mDisplayMetricsMap.get(Display.DEFAULT_DISPLAY).widthPixels,
                defaultDisplayResources.getDisplayMetrics().widthPixels);
    }

    @Test
    @SmallTest
    public void testUpdateResourcesForActivityUpdateWindowConfiguration() {
        final Binder activity = new Binder();
        final Binder activity2 = new Binder();
        final Configuration overrideConfig = new Configuration();
        final Resources resources = mResourcesManager.getResources(
                activity, APP_ONE_RES_DIR, null, null, null, null, Display.DEFAULT_DISPLAY,
                overrideConfig, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        final Resources resources2 = mResourcesManager.getResources(
                activity2, APP_ONE_RES_DIR, null, null, null, null, Display.DEFAULT_DISPLAY,
                overrideConfig, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        overrideConfig.windowConfiguration.getBounds().set(100, 100, 600, 1200);
        mResourcesManager.updateResourcesForActivity(activity, overrideConfig,
                Display.DEFAULT_DISPLAY);

        assertEquals(overrideConfig.windowConfiguration,
                resources.getConfiguration().windowConfiguration);
        assertEquals(overrideConfig.windowConfiguration,
                resources.getDisplayAdjustments().getConfiguration().windowConfiguration);
        assertNotEquals(resources.getConfiguration().windowConfiguration,
                resources2.getConfiguration().windowConfiguration);

        overrideConfig.windowConfiguration.getBounds().offset(10, 10);
        mResourcesManager.updateResourcesForActivity(activity2, overrideConfig,
                Display.DEFAULT_DISPLAY);

        assertEquals(overrideConfig.windowConfiguration,
                resources2.getConfiguration().windowConfiguration);
        assertNotEquals(resources.getConfiguration().windowConfiguration,
                resources2.getConfiguration().windowConfiguration);
    }

    @Test
    @SmallTest
    public void testUpdateActivityResourcesOverrideWindowConfiguration() {
        final Binder activity = new Binder();
        final Resources activityResources = mResourcesManager.createBaseTokenResources(
                activity, null, null, null, null, null, Display.DEFAULT_DISPLAY,
                null, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        final Configuration overrideConfig = new Configuration();
        overrideConfig.windowConfiguration.getBounds().set(0, 0, 500, 1000);
        // Simulate the usage of Activity#createConfigurationContext.
        final Resources overrideConfigResources = mResourcesManager.getResources(
                activity, null, null, null, null, null, Display.DEFAULT_DISPLAY,
                overrideConfig, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        // This is a key step to make the non-window configuration fields have the same value
        // (which were assigned from ResourcesManager#applyDisplayMetricsToConfiguration). And the
        // following update shouldn't create the ResourcesKey that finds the same ResourcesImpl.
        final Configuration newActivityOverrideConfig =
                new Configuration(overrideConfigResources.getConfiguration());
        newActivityOverrideConfig.windowConfiguration.getBounds().set(100, 200, 600, 1200);
        mResourcesManager.updateResourcesForActivity(activity, newActivityOverrideConfig,
                Display.DEFAULT_DISPLAY);

        // Verifies that the update applies the configuration to the correct ResourcesImpl.
        assertEquals(overrideConfig.windowConfiguration.getBounds(),
                overrideConfigResources.getConfiguration().windowConfiguration.getBounds());
        assertEquals(newActivityOverrideConfig.windowConfiguration.getBounds(),
                activityResources.getConfiguration().windowConfiguration.getBounds());
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testExistingResourcesAfterResourcePathsRegistration()
             throws PackageManager.NameNotFoundException {
        // Create a Resources before register resources' paths for a package.
        Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources);
        ResourcesImpl oriResImpl = resources.getImpl();

        ApplicationInfo appInfo = getPackageManager().getApplicationInfo(TEST_LIB, 0);
        Resources.registerResourcePaths(TEST_LIB, appInfo);

        assertNotSame(oriResImpl, resources.getImpl());

        ApkAssets[] loadedAssets = resources.getAssets().getApkAssets();
        assertTrue(containsPath(TEST_LIB, loadedAssets));

        // Package resources' paths should be cached in ResourcesManager.
        assertNotNull(ResourcesManager.getInstance().getRegisteredResourcePaths().get(TEST_LIB));
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testNewResourcesAfterResourcePathsRegistration()
            throws PackageManager.NameNotFoundException {
        ApplicationInfo appInfo = getPackageManager().getApplicationInfo(TEST_LIB, 0);
        Resources.registerResourcePaths(TEST_LIB, appInfo);

        // Create a Resources after register resources' paths for a package.
        Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources);

        ApkAssets[] loadedAssets = resources.getAssets().getApkAssets();
        assertTrue(containsPath(TEST_LIB, loadedAssets));

        // Package resources' paths should be cached in ResourcesManager.
        assertNotNull(ResourcesManager.getInstance().getRegisteredResourcePaths().get(TEST_LIB));
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testExistingResourcesCreatedByConstructorAfterResourcePathsRegistration()
            throws PackageManager.NameNotFoundException {
        // Create a Resources through constructor directly before register resources' paths.
        final DisplayMetrics metrics = new DisplayMetrics();
        metrics.setToDefaults();
        final Configuration config = new Configuration();
        config.setToDefaults();
        final var assets = new AssetManager();
        Resources resources = new Resources(assets, metrics, config);

        ResourcesImpl oriResImpl = resources.getImpl();

        ApplicationInfo appInfo = getPackageManager().getApplicationInfo(TEST_LIB, 0);
        Resources.registerResourcePaths(TEST_LIB, appInfo);

        assertNotSame(oriResImpl, resources.getImpl());

        ApkAssets[] loadedAssets = resources.getAssets().getApkAssets();
        assertTrue(containsPath(TEST_LIB, loadedAssets));

        // Package resources' paths should be cached in ResourcesManager.
        assertNotNull(ResourcesManager.getInstance().getRegisteredResourcePaths().get(TEST_LIB));

        // Now make sure that when constructing another custom Resources object its
        // AssetManager gets updated in place.
        final var anotherResources = new Resources(assets, metrics, config);
        assertSame(assets, anotherResources.getAssets());
        assertTrue(containsPath(TEST_LIB, anotherResources.getAssets().getApkAssets()));
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = ResourcesManager.class)
    public void testResourceConfigurationAppliedWhenOverrideDoesNotExist() {
        final int width = 240;
        final int height = 360;
        final float densityDpi = mDisplayMetricsMap.get(Display.DEFAULT_DISPLAY).densityDpi;
        final int widthDp = (int) (width / densityDpi + 0.5f);
        final int heightDp = (int) (height / densityDpi + 0.5f);

        final int overrideWidth = 480;
        final int overrideHeight = 720;
        final int overrideWidthDp = (int) (overrideWidth / densityDpi + 0.5f);
        final int overrideHeightDp = (int) (height / densityDpi + 0.5f);

        // The method to be tested is overridden for other tests to provide a setup environment.
        // Create a new one for this test only.
        final ResourcesManager resourcesManager = new ResourcesManager();

        Configuration newConfig = new Configuration();
        newConfig.windowConfiguration.setAppBounds(0, 0, width, height);
        newConfig.screenWidthDp = widthDp;
        newConfig.screenHeightDp = heightDp;
        resourcesManager.applyConfigurationToResources(newConfig, null);

        assertEquals(width, resourcesManager.getDisplayMetrics(Display.DEFAULT_DISPLAY,
                DisplayAdjustments.DEFAULT_DISPLAY_ADJUSTMENTS).widthPixels);
        assertEquals(height, resourcesManager.getDisplayMetrics(Display.DEFAULT_DISPLAY,
                DisplayAdjustments.DEFAULT_DISPLAY_ADJUSTMENTS).heightPixels);

        Configuration overrideConfig = new Configuration();
        overrideConfig.windowConfiguration.setAppBounds(0, 0, overrideWidth, overrideHeight);
        overrideConfig.screenWidthDp = overrideWidthDp;
        overrideConfig.screenHeightDp = overrideHeightDp;

        final DisplayAdjustments daj = new DisplayAdjustments(overrideConfig);

        assertEquals(overrideWidth, resourcesManager.getDisplayMetrics(
                Display.DEFAULT_DISPLAY, daj).widthPixels);
        assertEquals(overrideHeight, resourcesManager.getDisplayMetrics(
                Display.DEFAULT_DISPLAY, daj).heightPixels);
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testNewResourcesWithOutdatedImplAfterResourcePathsRegistration()
            throws PackageManager.NameNotFoundException {
        Resources old_resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(old_resources);
        ResourcesImpl oldImpl = old_resources.getImpl();

        ApplicationInfo appInfo = getPackageManager().getApplicationInfo(TEST_LIB, 0);
        Resources.registerResourcePaths(TEST_LIB, appInfo);

        // Create another resources with identical parameters.
        Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources);
        // For a normal ResourcesImpl redirect, new Resources may find an old ResourcesImpl cache
        // and reuse it based on the ResourcesKey. But for shared library ResourcesImpl redirect,
        // new created Resources should never reuse any old impl, it has to recreate a new impl
        // which has proper asset paths appended.
        assertNotSame(oldImpl, resources.getImpl());

        ApkAssets[] loadedAssets = resources.getAssets().getApkAssets();
        assertTrue(containsPath(TEST_LIB, loadedAssets));

        // Package resources' paths should be cached in ResourcesManager.
        assertNotNull(ResourcesManager.getInstance().getRegisteredResourcePaths().get(TEST_LIB));
    }


    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testRegisteringOwnApplicationInfo() {
        Resources old_resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(old_resources);
        ResourcesImpl oldImpl = old_resources.getImpl();

        ApplicationInfo appInfo =
                InstrumentationRegistry.getInstrumentation().getContext().getApplicationInfo();
        Resources.registerResourcePaths(TEST_LIB, appInfo);

        // Create another resources with identical parameters.
        Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources);
        assertNotSame(oldImpl, resources.getImpl());

        ApkAssets[] loadedAssets = resources.getAssets().getApkAssets();
        assertTrue(containsPath(appInfo.sourceDir, loadedAssets));

        assertNotNull(ResourcesManager.getInstance().getRegisteredResourcePaths().get(TEST_LIB));
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testRegisterPathWithExistingResourcesWithInvalidPath()
            throws PackageManager.NameNotFoundException, IOException {
        File filesDir = getContext().getFilesDir();
        File tmpName = new File(filesDir, "tmp.apk");
        ApplicationInfo appInfo = getPackageManager().getApplicationInfo(TEST_LIB, 0);
        try {
            // This test requires a proper setup:
            // 1. Create a temp location for an apk with resources. Make sure the file is a
            //    separate copy, not a link, so we can remove it completely later.
            Files.copy(Path.of(appInfo.sourceDir), tmpName.toPath());

            // 2. Load those resources using the real resource manager object
            ResourcesManager.setInstance(mOldResourcesManager);
            Resources tmpResources = ResourcesManager.getInstance().getResources(null,
                    tmpName.toString(),
                    null, null, null, null, null, null,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
            assertNotNull(tmpResources);

            // 3. Now remove the temporary apk - simulate an app uninstallation
            Files.delete(tmpName.toPath());

            // 4. Here comes the test - registering resources path is going to update all objects
            //    and it should not fail because our temporary resources backing file is gone
            Resources.registerResourcePaths(TEST_LIB, appInfo);
        } catch (Exception e) {
            Assert.fail("Shouldn't throw, but did: " + e);
        } finally {
            Files.deleteIfExists(tmpName.toPath());
        }
    }

    @Test
    @SmallTest
    @RequiresFlagsEnabled(Flags.FLAG_RESOURCES_MANAGER_CACHE_LEAK_CLEANUP)
    public void testCleanupResourceImpl() {
        final var hash1 = System.identityHashCode(
                mResourcesManager.getResources(
                        null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                        CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null).getImpl());
        final var hash2 = System.identityHashCode(
                mResourcesManager.getResources(
                        null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                        CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null).getImpl());

        // Should be the same impl object.
        assertEquals(hash1, hash2);

        // Force GC to collect the WeakReference referent
        Runtime.getRuntime().gc();
        Runtime.getRuntime().runFinalization();
        Runtime.getRuntime().gc();

        // This call should trigger the cleanup and return a new impl object.
        final var hash3 = System.identityHashCode(
                mResourcesManager.getResources(
                        null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                        CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null).getImpl());
        assertNotEquals(hash1, hash3);
    }

    @Test
    @SmallTest
    @RequiresFlagsEnabled(Flags.FLAG_RESOURCES_MANAGER_CACHE_LEAK_CLEANUP)
    public void testCleanupApkAssets() throws IOException {
        final var resourcesManager = new ResourcesManager() {
            @Override
            @NonNull
            protected ApkAssets loadApkAssetsRaw(@NonNull ResourcesManager.ApkKey key, int flags) {
                return ApkAssets.loadEmptyForLoader(flags, new AssetsProvider() {
                });
            }
        };

        final var hash1 = System.identityHashCode(resourcesManager.loadApkAssets(
                new ResourcesManager.ApkKey(APP_ONE_RES_DIR, false, false)));

        // Load again, should hit the cache and return the same object.
        final var hash2 = System.identityHashCode(resourcesManager.loadApkAssets(
                new ResourcesManager.ApkKey(APP_ONE_RES_DIR, false, false)));
        assertEquals(hash1, hash2);

        // Force GC to collect the WeakReference referent
        Runtime.getRuntime().gc();
        Runtime.getRuntime().runFinalization();
        Runtime.getRuntime().gc();

        // This call should trigger the cleanup and then load the assets again.
        final var hash3 = System.identityHashCode(resourcesManager.loadApkAssets(
                new ResourcesManager.ApkKey(APP_ONE_RES_DIR, false, false)));
        assertNotEquals(hash1, hash3);
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testRegisterResourcePathsWithPendingAppInfoUpdate() {
        final ArrayList<ResourcesKey> createdKeys = new ArrayList<>();
        final ResourcesManager resourcesManager = new ResourcesManager() {
            @Override
            protected AssetManager createAssetManager(@NonNull ResourcesKey key) {
                createdKeys.add(key);
                return new AssetManager();
            }

            @Override
            protected AssetManager createAssetManager(@NonNull final ResourcesKey key,
                    ResourcesManager.ApkAssetsSupplier apkSupplier) {
                return createAssetManager(key);
            }

            @Override
            public DisplayMetrics getDisplayMetrics(int displayId, DisplayAdjustments daj) {
                return mDisplayMetricsMap.get(displayId);
            }
        };
        ResourcesManager.setInstance(resourcesManager);

        try {
            Resources tmpResources = resourcesManager.getResources(null, APP_ONE_RES_DIR,
                    null, null, null, null, null, null,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
            assertNotNull(tmpResources);

            ApplicationInfo appInfo = new ApplicationInfo();
            appInfo.packageName = "com.android.frameworks.coretests";
            appInfo.uid = android.os.Process.myUid();
            appInfo.sourceDir = APP_ONE_RES_DIR;
            appInfo.splitSourceDirs = new String[] { APP_ONE_RES_SPLIT_DIR };
            resourcesManager.appendPendingAppInfoUpdate(new String[] { APP_ONE_RES_DIR }, appInfo);

            ApplicationInfo libInfo = new ApplicationInfo();
            libInfo.packageName = TEST_LIB;
            libInfo.sourceDir = "/path/to/library.apk";
            resourcesManager.registerResourcePaths(TEST_LIB, libInfo);

            boolean foundBoth = false;
            for (ResourcesKey key : createdKeys) {
                final var splits = key.mSplitResDirs;
                final var libs = key.mLibDirs;
                final boolean hasSplit = splits != null
                        && Arrays.asList(splits).contains(APP_ONE_RES_SPLIT_DIR);
                final boolean hasLib = libs != null
                        && Arrays.asList(libs).contains("/path/to/library.apk");
                if (hasSplit && hasLib) {
                    foundBoth = true;
                    break;
                }
            }
            assertTrue("Recreated ResourcesKey did not contain both "
                    + "split path and library path", foundBoth);
        } finally {
            ResourcesManager.setInstance(mOldResourcesManager);
        }
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testRegisterResourcePathsReverseOrder() {
        final ArrayList<ResourcesKey> createdKeys = new ArrayList<>();
        final ResourcesManager resourcesManager = new ResourcesManager() {
            @Override
            protected AssetManager createAssetManager(@NonNull ResourcesKey key) {
                createdKeys.add(key);
                return new AssetManager();
            }

            @Override
            protected AssetManager createAssetManager(@NonNull final ResourcesKey key,
                    ResourcesManager.ApkAssetsSupplier apkSupplier) {
                return createAssetManager(key);
            }

            @Override
            public DisplayMetrics getDisplayMetrics(int displayId, DisplayAdjustments daj) {
                return mDisplayMetricsMap.get(displayId);
            }
        };
        ResourcesManager.setInstance(resourcesManager);

        try {
            // 1. Initial resource creation
            Resources tmpResources = resourcesManager.getResources(null, APP_ONE_RES_DIR,
                    null, null, null, null, null, null,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
            assertNotNull(tmpResources);

            // 2. Register library paths first (WebView init simulation)
            ApplicationInfo libInfo = new ApplicationInfo();
            libInfo.packageName = TEST_LIB;
            libInfo.sourceDir = "/path/to/library.apk";
            resourcesManager.registerResourcePaths(TEST_LIB, libInfo);

            // Verify library path is applied
            boolean foundLib = false;
            for (ResourcesKey key : createdKeys) {
                final var libs = key.mLibDirs;
                if (libs != null && Arrays.asList(libs).contains("/path/to/library.apk")) {
                    foundLib = true;
                    break;
                }
            }
            assertTrue("Recreated ResourcesKey did not contain library path", foundLib);

            // 3. Queue split update (APK update simulation)
            ApplicationInfo appInfo = new ApplicationInfo();
            appInfo.packageName = "com.android.frameworks.coretests";
            appInfo.uid = android.os.Process.myUid();
            appInfo.sourceDir = APP_ONE_RES_DIR;
            appInfo.splitSourceDirs = new String[] { APP_ONE_RES_SPLIT_DIR };
            resourcesManager.appendPendingAppInfoUpdate(
                    new String[] { APP_ONE_RES_DIR }, appInfo);

            // 4. Trigger flush (simulate next resource lookup or configuration change
            // applying updates)
            resourcesManager.applyAllPendingAppInfoUpdates();

            // Verify that the active resources key now contains BOTH the library path and
            // the split path
            boolean foundBoth = false;
            for (ResourcesKey key : createdKeys) {
                final var splits = key.mSplitResDirs;
                final var libs = key.mLibDirs;
                final boolean hasSplit = splits != null
                        && Arrays.asList(splits).contains(APP_ONE_RES_SPLIT_DIR);
                final boolean hasLib = libs != null
                        && Arrays.asList(libs).contains("/path/to/library.apk");
                if (hasSplit && hasLib) {
                    foundBoth = true;
                    break;
                }
            }
            assertTrue("Final ResourcesKey did not contain both split path and library path",
                    foundBoth);
        } finally {
            ResourcesManager.setInstance(mOldResourcesManager);
        }
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testRegisterPathWithExistingResourcesNotUpToDate()
            throws PackageManager.NameNotFoundException, IOException, InterruptedException {
        File filesDir = getContext().getFilesDir();
        File tmpName = new File(filesDir, "tmp_not_uptodate.apk");
        ApplicationInfo appInfo = getPackageManager().getApplicationInfo(TEST_LIB, 0);
        try {
            Files.copy(Path.of(appInfo.sourceDir), tmpName.toPath());

            ResourcesManager.setInstance(mOldResourcesManager);
            Resources tmpResources = ResourcesManager.getInstance().getResources(null,
                    tmpName.toString(),
                    null, null, null, null, null, null,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
            assertNotNull(tmpResources);
            ResourcesImpl oriResImpl = tmpResources.getImpl();
            assertTrue(tmpResources.getAssets().isUpToDate());

            // Create an unmanaged Resources object pointing to the same APK.
            final DisplayMetrics metrics = new DisplayMetrics();
            metrics.setToDefaults();
            final Configuration config = new Configuration();
            config.setToDefaults();
            final AssetManager unmanagedAssets = new AssetManager();
            unmanagedAssets.addApkKeys(
                    Collections.singletonList(new ResourcesManager.ApkKey(
                            tmpName.toString(), false, false)), false);
            Resources unmanagedResources = new Resources(unmanagedAssets, metrics, config);
            ResourcesImpl oriUnmanagedResImpl = unmanagedResources.getImpl();
            assertTrue(unmanagedResources.getAssets().isUpToDate());

            // Simulate an APK update / dynamic feature split installation by modifying timestamp.
            Files.copy(Path.of(appInfo.sourceDir), tmpName.toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
            tmpName.setLastModified(System.currentTimeMillis() + 5000);
            assertFalse(tmpResources.getAssets().isUpToDate());
            assertFalse(unmanagedResources.getAssets().isUpToDate());

            ResourcesManager.getInstance().registerResourcePaths("test_not_uptodate_lib", appInfo);

            assertNotSame(oriResImpl, tmpResources.getImpl());
            assertTrue(containsPath(TEST_LIB, tmpResources.getAssets().getApkAssets()));

            assertNotSame(oriUnmanagedResImpl, unmanagedResources.getImpl());
            assertTrue(containsPath(TEST_LIB, unmanagedResources.getAssets().getApkAssets()));
        } finally {
            Files.deleteIfExists(tmpName.toPath());
        }
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    @SuppressWarnings("AssertionFailureIgnored")
    public void testRegisterPathWithExistingResourcesConcurrent() throws Exception {
        final Map<AssetManager, ResourcesKey> assetToKeyMap =
                Collections.synchronizedMap(new HashMap<>());
        final ResourcesManager resourcesManager = new ResourcesManager() {
            @Override
            protected AssetManager createAssetManager(@NonNull ResourcesKey key) {
                AssetManager assets = new AssetManager();
                assetToKeyMap.put(assets, key);
                return assets;
            }

            @Override
            protected AssetManager createAssetManager(@NonNull final ResourcesKey key,
                    ResourcesManager.ApkAssetsSupplier apkSupplier) {
                return createAssetManager(key);
            }

            @Override
            public DisplayMetrics getDisplayMetrics(int displayId, DisplayAdjustments daj) {
                return mDisplayMetricsMap.get(displayId);
            }
        };
        ResourcesManager.setInstance(resourcesManager);

        try {
            Resources tmpResources = resourcesManager.getResources(null, APP_ONE_RES_DIR,
                    null, null, null, null, null, null,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
            assertNotNull(tmpResources);

            final int iterations = 20;
            final Throwable[] threadExceptions = new Throwable[2];
            final CountDownLatch latch = new CountDownLatch(1);
            final java.util.concurrent.Semaphore splitSem = new java.util.concurrent.Semaphore(0);
            final java.util.concurrent.Semaphore libSem = new java.util.concurrent.Semaphore(0);

            final Thread[] threads = new Thread[2];

            threads[0] = new Thread(() -> {
                try {
                    latch.await();
                    for (int i = 0; i < iterations; i++) {
                        splitSem.acquire(); // Wait for apkUpdateThread to queue split i

                        ApplicationInfo info = new ApplicationInfo();
                        info.packageName = TEST_LIB + "_concurrent_" + i;
                        info.sourceDir = "/path/to/library_" + i + ".apk";
                        resourcesManager.registerResourcePaths(TEST_LIB + "_concurrent_" + i, info);

                        // Verify that immediately after registration, the active resources key
                        // contains the current split that was queued by the other thread.
                        AssetManager activeAssets = tmpResources.getAssets();
                        ResourcesKey activeKey = assetToKeyMap.get(activeAssets);
                        assertNotNull("Active ResourcesKey not found in mock mapping", activeKey);
                        final var splits = activeKey.mSplitResDirs;
                        String expectedSplit = APP_ONE_RES_SPLIT_DIR + "_" + i;
                        if (splits == null || !Arrays.asList(splits).contains(expectedSplit)) {
                            StringBuilder sb = new StringBuilder();
                            sb.append("Missing active split path: ")
                                    .append(expectedSplit)
                                    .append("\nActive splits:\n");
                            if (splits != null) {
                                for (String split : splits) {
                                    sb.append("  ").append(split).append("\n");
                                }
                            }
                            Assert.fail(sb.toString());
                        }

                        libSem.release(); // Signal apkUpdateThread to proceed to next iteration
                        Thread.sleep(2);
                    }
                } catch (Throwable t) {
                    threadExceptions[0] = t;
                    if (threads[1] != null) {
                        threads[1].interrupt(); // Interrupt apkUpdateThread
                    }
                    libSem.release(); // Avoid blocking the other thread on failure
                }
            });

            threads[1] = new Thread(() -> {
                try {
                    latch.await();
                    for (int i = 0; i < iterations; i++) {
                        ApplicationInfo appInfo = new ApplicationInfo();
                        appInfo.packageName = "com.android.frameworks.coretests";
                        appInfo.uid = android.os.Process.myUid();
                        appInfo.sourceDir = APP_ONE_RES_DIR;

                        // Simulate accumulating splits
                        String[] splits = new String[i + 1];
                        for (int j = 0; j <= i; j++) {
                            splits[j] = APP_ONE_RES_SPLIT_DIR + "_" + j;
                        }
                        appInfo.splitSourceDirs = splits;

                        // Queue the split update
                        resourcesManager.appendPendingAppInfoUpdate(
                                new String[] { APP_ONE_RES_DIR }, appInfo);

                        splitSem.release(); // Signal webViewThread that split i is queued
                        libSem.acquire(); // Wait for webViewThread to finish verifying iteration i

                        Thread.sleep(2);
                    }
                } catch (Throwable t) {
                    threadExceptions[1] = t;
                    if (threads[0] != null) {
                        threads[0].interrupt(); // Interrupt webViewThread
                    }
                    splitSem.release(); // Avoid blocking the other thread on failure
                }
            });

            Thread webViewThread = threads[0];
            Thread apkUpdateThread = threads[1];

            webViewThread.start();
            apkUpdateThread.start();

            latch.countDown();

            webViewThread.join(10000);
            apkUpdateThread.join(10000);

            if (threadExceptions[0] != null) {
                if (apkUpdateThread.isAlive()) {
                    apkUpdateThread.interrupt();
                }
                Assert.fail("WebView thread failed: " + threadExceptions[0]);
            }
            if (threadExceptions[1] != null) {
                if (webViewThread.isAlive()) {
                    webViewThread.interrupt();
                }
                Assert.fail("APK Update thread failed: " + threadExceptions[1]);
            }

            if (webViewThread.isAlive()) {
                webViewThread.interrupt();
                Assert.fail("WebView thread timed out");
            }
            if (apkUpdateThread.isAlive()) {
                apkUpdateThread.interrupt();
                Assert.fail("APK Update thread timed out");
            }
        } finally {
            ResourcesManager.setInstance(mOldResourcesManager);
        }
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testRedirectResourcesWithClosedAssetManagerDoesNotCrash()
            throws PackageManager.NameNotFoundException {
        final DisplayMetrics metrics = new DisplayMetrics();
        metrics.setToDefaults();
        final Configuration config = new Configuration();
        config.setToDefaults();
        // Create an AssetManager with at least one key to match test design.
        String apkPath = getContext().getApplicationInfo().sourceDir;
        final var assets = new AssetManager();
        assets.addApkKeys(Collections.singletonList(
                new ResourcesManager.ApkKey(apkPath, false, false)), false);
        Resources resources = new Resources(assets, metrics, config);

        mResourcesManager.registerAllResourcesReference(resources);

        assets.close();

        // Trigger redirect. We need to register a new library path to trigger it.
        // We need a valid ApplicationInfo.
        ApplicationInfo appInfo = getPackageManager().getApplicationInfo(TEST_LIB, 0);

        // This should not crash.
        Resources.registerResourcePaths(TEST_LIB, appInfo);
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testRegisterResourcePathsWithDeletedApkFile()
            throws PackageManager.NameNotFoundException, IOException {
        File filesDir = getContext().getFilesDir();
        File tmpName = new File(filesDir, "tmp_deleted.apk");
        ApplicationInfo appInfo = getPackageManager().getApplicationInfo(TEST_LIB, 0);
        try {
            Files.copy(Path.of(appInfo.sourceDir), tmpName.toPath());

            ResourcesManager.setInstance(mOldResourcesManager);
            Resources tmpResources = ResourcesManager.getInstance().getResources(null,
                    tmpName.toString(),
                    null, null, null, null, null, null,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
            assertNotNull(tmpResources);
            assertTrue(tmpResources.getAssets().isUpToDate());

            Resources tmpResources2 = ResourcesManager.getInstance().getResources(null,
                    tmpName.toString(),
                    null, null, null, null, null, null,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
            assertNotNull(tmpResources2);
            assertSame(tmpResources.getImpl(), tmpResources2.getImpl());

            // Delete the APK file on disk so that isUpToDate() becomes false.
            assertTrue(tmpName.delete());
            assertFalse(tmpResources.getAssets().isUpToDate());

            // Registering a library path should NOT attempt to reload the deleted base APK
            // from disk and should NOT throw a FileNotFoundException or crash.
            ResourcesManager.getInstance().registerResourcePaths("test_deleted_lib", appInfo);
            assertSame(tmpResources.getImpl(), tmpResources2.getImpl());
            assertTrue(containsPath(TEST_LIB, tmpResources.getAssets().getApkAssets()));
            assertTrue(containsPath(TEST_LIB, tmpResources2.getAssets().getApkAssets()));
        } finally {
            if (tmpName.exists()) {
                tmpName.delete();
            }
            ResourcesManager.setInstance(mOldResourcesManager);
        }
    }

    @Test
    @SmallTest
    @DisabledOnRavenwood(blockedBy = PackageManager.class)
    public void testRegisterResourcePaths_whenPathsAlreadyPresent_avoidsRecreation() {
        final ArrayList<ResourcesKey> createdKeys = new ArrayList<>();
        final ResourcesManager resourcesManager = new ResourcesManager() {
            @Override
            protected AssetManager createAssetManager(@NonNull ResourcesKey key) {
                createdKeys.add(key);
                return new AssetManager();
            }

            @Override
            protected AssetManager createAssetManager(@NonNull final ResourcesKey key,
                    ResourcesManager.ApkAssetsSupplier apkSupplier) {
                return createAssetManager(key);
            }

            @Override
            public DisplayMetrics getDisplayMetrics(int displayId, DisplayAdjustments daj) {
                return mDisplayMetricsMap.get(displayId);
            }
        };
        ResourcesManager.setInstance(resourcesManager);

        try {
            final String libPath = "/system/framework/test_lib.apk";
            final String[] libDirs = new String[] { libPath };

            // 1. Create a Resources object whose key already contains the library path
            final Resources initialRes = resourcesManager.getResources(
                    null, APP_ONE_RES_DIR, null, null, null, libDirs, null, null,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
            assertNotNull(initialRes);
            final ResourcesImpl initialImpl = initialRes.getImpl();
            assertEquals(1, createdKeys.size());

            // 2. Register the shared library
            final ApplicationInfo libInfo = new ApplicationInfo();
            libInfo.packageName = TEST_LIB;
            libInfo.sourceDir = libPath;
            resourcesManager.registerResourcePaths(TEST_LIB, libInfo);

            // 3. Verify the impl's hash was updated to reflect the registered library count
            assertEquals("Hash must be updated when library path is already present",
                    1, initialImpl.getAppliedSharedLibsHash());

            // 4. Request resources again with the exact same parameters
            final Resources subsequentRes = resourcesManager.getResources(
                    null, APP_ONE_RES_DIR, null, null, null, libDirs, null, null,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);

            // Must reuse the exact same ResourcesImpl without creating a new AssetManager
            assertSame("ResourcesImpl must be reused from cache, not recreated",
                    initialImpl, subsequentRes.getImpl());
            assertEquals("createAssetManager must NOT have been called a second time",
                    1, createdKeys.size());
        } finally {
            ResourcesManager.setInstance(mOldResourcesManager);
        }
    }

    @Test
    @SmallTest
    public void testResourcesImpl_hasResourcesKeySet() {
        final Configuration overrideConfig = new Configuration();
        overrideConfig.orientation = Configuration.ORIENTATION_LANDSCAPE;

        final Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, Display.DEFAULT_DISPLAY,
                overrideConfig, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources);

        final ResourcesImpl impl = resources.getImpl();
        assertNotNull(impl);

        final ResourcesKey key = impl.getResourcesKey();
        assertNotNull("ResourcesImpl should have a non-null ResourcesKey", key);
        assertEquals(APP_ONE_RES_DIR, key.mResDir);
        assertEquals(Display.DEFAULT_DISPLAY, key.mDisplayId);
        assertEquals(Configuration.ORIENTATION_LANDSCAPE,
                key.mOverrideConfiguration.orientation);
    }

    @Test
    @SmallTest
    public void testResourcesImpl_copyConstructorPreservesResourcesKey() {
        final Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        final ResourcesImpl orig = resources.getImpl();
        assertNotNull(orig.getResourcesKey());

        final ResourcesImpl clone = new ResourcesImpl(orig);
        assertEquals("Clone must retain the original ResourcesKey",
                orig.getResourcesKey(), clone.getResourcesKey());
    }

    @Test
    @SmallTest
    public void testResourcesImpl_updateAppliedSharedLibsHash() {
        final Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        final ResourcesImpl impl = resources.getImpl();

        assertEquals(0, impl.getAppliedSharedLibsHash());
        impl.updateAppliedSharedLibsHash(3);
        assertEquals(3, impl.getAppliedSharedLibsHash());
    }

    @Test
    @SmallTest
    public void testInvalidatePath_clearsResourcesKeyOnEvictedImpl() {
        final Resources resources = mResourcesManager.getResources(
                null, APP_ONE_RES_DIR, null, null, null, null, null, null,
                CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null, null);
        assertNotNull(resources);
        final ResourcesImpl impl = resources.getImpl();
        assertNotNull("ResourcesKey should be set initially", impl.getResourcesKey());

        mResourcesManager.invalidatePath(APP_ONE_RES_DIR);

        assertNull("invalidatePath must clear ResourcesKey on evicted ResourcesImpl",
                impl.getResourcesKey());
    }

    private static boolean containsPath(String substring, ApkAssets[] assets) {
        for (final var asset : assets) {
            if (asset.getAssetPath().contains(substring)) {
                return true;
            }
        }
        return false;
    }
}
