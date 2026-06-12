/*
 * Copyright (C) 2016 The Android Open Source Project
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
package com.android.server.pm;

import static com.android.server.pm.shortcutmanagertest.ShortcutManagerTestUtils.set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutServiceInternal;
import android.content.res.XmlResourceParser;
import android.os.Looper;
import android.platform.test.annotations.Presubmit;
import android.provider.Settings;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.LocalServices;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.Set;

/**
 * Unit tests for all the IPackageManager related methods in {@link ShortcutService}.
 *
 * All the tests here actually talks to the real IPackageManager, so we can't test complicated
 * cases.  Instead we just make sure they all work reasonably without at least crashing.
 */
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ShortcutManagerTest5 extends BaseShortcutManagerTest {
    private ShortcutService mShortcutService;

    private String mMyPackage;
    private int mMyUserId;

    private String mSettingsPackage;
    private ComponentName mSettingsActivity;
    private ComponentName mInvalidSettingsActivity;

    public static class ShortcutEnabled extends Activity {
    }

    public static class ShortcutDisabled extends Activity {
    }

    @Override
    public void setUp() throws Exception {
        super.setUp();

        LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        mShortcutService = new ShortcutService(getTestContext(), Looper.getMainLooper(),
                /* onyForPackageManagerApis */ true);

        mMyPackage = getTestContext().getPackageName();
        mMyUserId = android.os.Process.myUserHandle().getIdentifier();

        Intent settingsIntent = new Intent(Settings.ACTION_SETTINGS);
        PackageManager pm = getTestContext().getPackageManager();
        ResolveInfo settingsResolveInfo = pm.resolveActivity(
                settingsIntent, PackageManager.MATCH_DEFAULT_ONLY);
        if (settingsResolveInfo != null && settingsResolveInfo.activityInfo != null) {
            mSettingsPackage = settingsResolveInfo.activityInfo.packageName;
            Intent launcherIntent = new Intent(Intent.ACTION_MAIN);
            launcherIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            launcherIntent.setPackage(mSettingsPackage);
            ResolveInfo launcherResolveInfo = pm.resolveActivity(launcherIntent, 0);
            if (launcherResolveInfo != null && launcherResolveInfo.activityInfo != null) {
                mSettingsActivity = new ComponentName(
                        mSettingsPackage, launcherResolveInfo.activityInfo.name);
            } else {
                mSettingsActivity = new ComponentName(
                        mSettingsPackage, settingsResolveInfo.activityInfo.name);
            }
        } else {
            mSettingsPackage = "com.android.settings";
            mSettingsActivity = ComponentName.unflattenFromString("com.android.settings/.Settings");
        }
        mInvalidSettingsActivity = new ComponentName(mSettingsPackage, "xxx");
    }

    @Test
    public void testGetPackageUid() {
        assertTrue(mShortcutService.injectGetPackageUid(
                mMyPackage, mMyUserId) != 0);

        assertEquals(-1, mShortcutService.injectGetPackageUid(
                "no.such.package", mMyUserId));
    }

    @Test
    public void testGetPackageInfo() {
        PackageInfo pi = mShortcutService.getPackageInfo(
                mMyPackage, mMyUserId, /*signature*/ false);
        assertEquals(mMyPackage, pi.packageName);
        assertNull(pi.signatures);
        assertNull(pi.signingInfo);

        pi = mShortcutService.getPackageInfo(
                mMyPackage, mMyUserId, /*signature*/ true);
        assertEquals(mMyPackage, pi.packageName);
        assertNull(pi.signatures);
        assertNotNull(pi.signingInfo);

        pi = mShortcutService.getPackageInfo(
                "no.such.package", mMyUserId, /*signature*/ true);
        assertNull(pi);
    }

    @Test
    public void testGetApplicationInfo() {
        ApplicationInfo ai = mShortcutService.getApplicationInfo(
                mMyPackage, mMyUserId);
        assertEquals(mMyPackage, ai.packageName);

        ai = mShortcutService.getApplicationInfo(
                "no.such.package", mMyUserId);
        assertNull(ai);
    }

    @Test
    public void testGetActivityInfoWithMetadata() {
        // Disabled activity
        ActivityInfo ai = mShortcutService.getActivityInfoWithMetadata(
                new ComponentName(mMyPackage, "ShortcutDisabled"), mMyUserId);
        assertNull(ai);

        // Nonexistent
        ai = mShortcutService.getActivityInfoWithMetadata(
                new ComponentName("no.such.package", "ShortcutDisabled"), mMyUserId);
        assertNull(ai);

        // Existent, with no metadata.
        ai = mShortcutService.getActivityInfoWithMetadata(
                new ComponentName(mMyPackage, "a.ShortcutEnabled"), mMyUserId);
        assertEquals(mMyPackage, ai.packageName);
        assertEquals("a.ShortcutEnabled", ai.name);
        assertNull(ai.loadXmlMetaData(getTestContext().getPackageManager(),
                "android.app.shortcuts"));

        // Existent, with a shortcut metadata.
        ai = mShortcutService.getActivityInfoWithMetadata(
                new ComponentName(mMyPackage, "a.Shortcut1"), mMyUserId);
        assertEquals(mMyPackage, ai.packageName);
        assertEquals("a.Shortcut1", ai.name);
        XmlResourceParser meta = ai.loadXmlMetaData(getTestContext().getPackageManager(),
                "android.app.shortcuts");
        assertNotNull(meta);
        meta.close();
    }

    @Test
    public void testGetInstalledPackages() {
        List<PackageInfo> apks = mShortcutService.getInstalledPackages(mMyUserId);

        Set<String> expectedPackages = set(mSettingsPackage, mMyPackage);
        for (PackageInfo pi : apks) {
            expectedPackages.remove(pi.packageName);
        }
        assertEquals(set(), expectedPackages);
    }

    @Test
    public void testGetDefaultMainActivity() {
        ComponentName cn = mShortcutService.injectGetDefaultMainActivity(
                mSettingsPackage, mMyUserId);

        assertEquals(
                mSettingsActivity,
                cn);

        // This package has no main activity.
        assertNull(mShortcutService.injectGetDefaultMainActivity(
                mMyPackage, mMyUserId));

        // Nonexistent.
        assertNull(mShortcutService.injectGetDefaultMainActivity(
                "no.such.package", mMyUserId));
    }

    @Test
    public void testIsMainActivity() {
        assertTrue(mShortcutService.injectIsMainActivity(
                mSettingsActivity, mMyUserId));
        assertFalse(mShortcutService.injectIsMainActivity(
                mInvalidSettingsActivity, mMyUserId));
        assertFalse(mShortcutService.injectIsMainActivity(
                ComponentName.unflattenFromString("no.such.package/.xxx"), mMyUserId));

        assertFalse(mShortcutService.injectIsMainActivity(
                new ComponentName(mMyPackage, "a.DisabledMain"), mMyUserId));
        assertFalse(mShortcutService.injectIsMainActivity(
                new ComponentName(mMyPackage, "a.UnexportedMain"), mMyUserId));

    }

    @Test
    public void testGetMainActivities() {
        assertEquals(1, mShortcutService.injectGetMainActivities(
                mSettingsPackage, mMyUserId).size());

        // This APK has no main activities.
        assertEquals(0, mShortcutService.injectGetMainActivities(
                mMyPackage, mMyUserId).size());
    }

    @Test
    public void testIsActivityEnabledAndExported() {
        assertTrue(mShortcutService.injectIsActivityEnabledAndExported(
                mSettingsActivity, mMyUserId));
        assertFalse(mShortcutService.injectIsActivityEnabledAndExported(
                mInvalidSettingsActivity, mMyUserId));
        assertFalse(mShortcutService.injectIsActivityEnabledAndExported(
                ComponentName.unflattenFromString("no.such.package/.xxx"), mMyUserId));

        assertTrue(mShortcutService.injectIsActivityEnabledAndExported(
                new ComponentName(mMyPackage, "com.android.server.pm.ShortcutTestActivity"),
                mMyUserId));

        assertTrue(mShortcutService.injectIsActivityEnabledAndExported(
                new ComponentName(mMyPackage, "a.ShortcutEnabled"), mMyUserId));

        assertFalse(mShortcutService.injectIsActivityEnabledAndExported(
                new ComponentName(mMyPackage, "a.ShortcutDisabled"), mMyUserId));
        assertFalse(mShortcutService.injectIsActivityEnabledAndExported(
                new ComponentName(mMyPackage, "a.ShortcutUnexported"), mMyUserId));
    }

    @Test
    public void testIsEnabled() {
        ActivityInfo ai = mShortcutService.getActivityInfoWithMetadata(
            new ComponentName(mMyPackage, "a.Shortcut1"), mMyUserId);

        // Should return true for an existing and enabled activity.
        assertTrue(mShortcutService.isEnabled(ai, mMyUserId));

        // Should return false for an existing and disabled activity.
        ai = mShortcutService.getActivityInfoWithMetadata(
            new ComponentName(mMyPackage, "a.ShortcutDisabled"), mMyUserId);
        assertFalse(mShortcutService.isEnabled(ai, mMyUserId));

        // Should return false (not throw) for a nonexistent or null activity.
        ai = mock(ActivityInfo.class);
        when(ai.getComponentName()).thenReturn(
                mInvalidSettingsActivity);
        assertFalse(mShortcutService.isEnabled(ai, mMyUserId));

        ai = mock(ActivityInfo.class);
        when(ai.getComponentName()).thenReturn(
                ComponentName.unflattenFromString("no.such.package/.xxx"));
        assertFalse(mShortcutService.isEnabled(ai, mMyUserId));

        assertFalse(mShortcutService.isEnabled(null, mMyUserId));
    }
}
