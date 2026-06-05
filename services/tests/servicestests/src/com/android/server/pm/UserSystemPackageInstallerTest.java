/*
 * Copyright (C) 2019 The Android Open Source Project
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

import static android.os.UserManager.USER_TYPE_FULL_GUEST;
import static android.os.UserManager.USER_TYPE_FULL_SECONDARY;
import static android.os.UserManager.USER_TYPE_PROFILE_MANAGED;

import static com.android.server.pm.UserSystemPackageInstaller.PACKAGE_ALLOWLIST_MODE_PROP;
import static com.android.server.pm.UserSystemPackageInstaller.USER_TYPE_PACKAGE_ALLOWLIST_MODE_DEVICE_DEFAULT;
import static com.android.server.pm.UserSystemPackageInstaller.USER_TYPE_PACKAGE_ALLOWLIST_MODE_DISABLE;
import static com.android.server.pm.UserSystemPackageInstaller.USER_TYPE_PACKAGE_ALLOWLIST_MODE_ENFORCE;
import static com.android.server.pm.UserSystemPackageInstaller.USER_TYPE_PACKAGE_ALLOWLIST_MODE_IGNORE_OTA;
import static com.android.server.pm.UserSystemPackageInstaller.USER_TYPE_PACKAGE_ALLOWLIST_MODE_IMPLICIT_ALLOWLIST;
import static com.android.server.pm.UserSystemPackageInstaller.USER_TYPE_PACKAGE_ALLOWLIST_MODE_IMPLICIT_ALLOWLIST_SYSTEM;
import static com.android.server.pm.UserSystemPackageInstaller.USER_TYPE_PACKAGE_ALLOWLIST_MODE_LOG;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeNotNull;
import static org.junit.Assume.assumeTrue;

import android.app.PropertyInvalidatedCache;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.os.Looper;
import android.os.SystemProperties;
import android.os.UserManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Postsubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.MediumTest;
import androidx.test.runner.AndroidJUnit4;
import androidx.test.uiautomator.UiDevice;

import com.android.internal.pm.parsing.pkg.PackageImpl;
import com.android.internal.pm.parsing.pkg.ParsedPackage;
import com.android.server.LocalServices;
import com.android.server.SystemConfig;
import com.android.server.pm.pkg.AndroidPackage;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Tests for UserSystemPackageInstaller.
 *
 * <p>Run with:<pre>
 * atest com.android.server.pm.UserSystemPackageInstallerTest
 * </pre>
 */
@Postsubmit
@RunWith(AndroidJUnit4.class)
@MediumTest
public class UserSystemPackageInstallerTest {
    private static final String TAG = "UserSystemPackageInstallerTest";

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private UserSystemPackageInstaller mUserSystemPackageInstaller;

    private Context mContext;

    /** Any users created during this test, for them to be removed when it's done. */
    private final List<Integer> mRemoveUsers = new ArrayList<>();
    /** Original value of PACKAGE_ALLOWLIST_MODE_PROP before the test, to reset at end. */
    private final int mOriginalAllowlistMode = SystemProperties.getInt(
            PACKAGE_ALLOWLIST_MODE_PROP, USER_TYPE_PACKAGE_ALLOWLIST_MODE_DEVICE_DEFAULT);

    @Before
    public void setup() {
        // Currently UserManagerService cannot be instantiated twice inside a VM without a cleanup
        // TODO: Remove once UMS supports proper dependency injection
        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
        // Disable binder caches in this process.
        PropertyInvalidatedCache.disableForTestMode();

        LocalServices.removeServiceForTest(UserManagerInternal.class);
        UserManagerService ums = new UserManagerService(InstrumentationRegistry.getContext());

        ArrayMap<String, UserTypeDetails> userTypes = UserTypeFactory.getUserTypes();
        mUserSystemPackageInstaller = new UserSystemPackageInstaller(ums, userTypes);
        mContext = InstrumentationRegistry.getTargetContext();
    }

    @After
    public void tearDown() {
        UserManager um = UserManager.get(mContext);
        for (int userId : mRemoveUsers) {
            um.removeUser(userId);
        }
        setUserTypePackageAllowlistMode(mOriginalAllowlistMode);
    }

    /**
     * Subclass of SystemConfig without running the constructor.
     */
    private class SystemConfigTestClass extends SystemConfig {
        SystemConfigTestClass(boolean readPermissions) {
            super(readPermissions);
        }
    }

    /**
     * Test that determineAllowlistedPackagesForUserTypes reads SystemConfig information properly.
     */
    @Test
    public void testDetermineAllowlistedPackagesForUserTypes() {
        SystemConfig sysConfig = new SystemConfigTestClass(false) {
            @Override
            public ArrayMap<String, Set<String>> getAndClearPackageToUserTypeAllowlist() {
                ArrayMap<String, Set<String>> r = new ArrayMap<>();
                r.put("com.android.package1", new ArraySet<>(Arrays.asList(
                        "PROFILE", "SYSTEM", USER_TYPE_FULL_GUEST, "invalid-garbage1")));
                r.put("com.android.package2", new ArraySet<>(Arrays.asList(
                        USER_TYPE_PROFILE_MANAGED)));
                r.put("com.android.package3", new ArraySet<>(Arrays.asList("FULL")));
                return r;
            }

            @Override
            public ArrayMap<String, Set<String>> getAndClearPackageToUserTypeDenylist() {
                ArrayMap<String, Set<String>> r = new ArrayMap<>();
                r.put("com.android.package1", new ArraySet<>(Arrays.asList(
                        USER_TYPE_PROFILE_MANAGED, "invalid-garbage2")));
                // com.android.package2 has nothing denylisted
                r.put("com.android.package3", new ArraySet<>(Arrays.asList("SYSTEM")));
                return r;
            }
        };

        final ArrayMap<String, UserTypeDetails> userTypes = UserTypeFactory.getUserTypes();
        // Determine the expected userTypeBitSets based on getUserTypeMask.
        long expectedUserTypeBitSet1 = 0;
        expectedUserTypeBitSet1
                |= mUserSystemPackageInstaller.getUserTypeMask(USER_TYPE_FULL_GUEST);
        for (int i = 0; i < userTypes.size(); i++) {
            final String userType = userTypes.keyAt(i);
            final UserTypeDetails details = userTypes.valueAt(i);
            if (details.isSystem() || details.isProfile()) {
                expectedUserTypeBitSet1 |= mUserSystemPackageInstaller.getUserTypeMask(userType);
            }
        }
        expectedUserTypeBitSet1
                &= ~mUserSystemPackageInstaller.getUserTypeMask(USER_TYPE_PROFILE_MANAGED);

        final long expectedUserTypeBitSet2 =
                mUserSystemPackageInstaller.getUserTypeMask(USER_TYPE_PROFILE_MANAGED);

        long expectedUserTypeBitSet3 = 0;
        for (int i = 0; i < userTypes.size(); i++) {
            final String userType = userTypes.keyAt(i);
            final UserTypeDetails details = userTypes.valueAt(i);
            if (details.isFull() && !details.isSystem()) {
                expectedUserTypeBitSet3 |= mUserSystemPackageInstaller.getUserTypeMask(userType);
            }
        }

        final ArrayMap<String, Long> expectedOutput = getNewPackageToAllowlistedBitSetMap();
        expectedOutput.put("com.android.package1", expectedUserTypeBitSet1);
        expectedOutput.put("com.android.package2", expectedUserTypeBitSet2);
        expectedOutput.put("com.android.package3", expectedUserTypeBitSet3);

        final ArrayMap<String, Long> actualOutput =
                mUserSystemPackageInstaller.determineAllowlistedPackagesForUserTypes(sysConfig);

        assertEquals("Incorrect package-to-user mapping.", expectedOutput, actualOutput);
    }

    /**
     * Test that determineAllowlistedPackagesForUserTypes does not include packages that were never
     * allowlisted properly, but does include packages that were allowlisted but then denylisted.
     */
    @Test
    public void testDetermineAllowlistedPackagesForUserTypes_noNetAllowlisting() {
        SystemConfig sysConfig = new SystemConfigTestClass(false) {
            @Override
            public ArrayMap<String, Set<String>> getAndClearPackageToUserTypeAllowlist() {
                ArrayMap<String, Set<String>> r = new ArrayMap<>();
                r.put("com.android.package1", new ArraySet<>(Arrays.asList("invalid1")));
                // com.android.package2 has no allowlisting
                r.put("com.android.package3", new ArraySet<>(Arrays.asList("PROFILE", "FULL")));
                r.put("com.android.package4", new ArraySet<>(Arrays.asList("PROFILE")));
                r.put("com.android.package5", new ArraySet<>());
                // com.android.package6 has no allowlisting
                return r;
            }

            @Override
            public ArrayMap<String, Set<String>> getAndClearPackageToUserTypeDenylist() {
                ArrayMap<String, Set<String>> r = new ArrayMap<>();
                // com.android.package1 has no denylisting
                r.put("com.android.package2", new ArraySet<>(Arrays.asList("FULL")));
                r.put("com.android.package3", new ArraySet<>(Arrays.asList("PROFILE", "FULL")));
                r.put("com.android.package4", new ArraySet<>(Arrays.asList("PROFILE", "invalid4")));
                // com.android.package5 has no denylisting
                r.put("com.android.package6", new ArraySet<>(Arrays.asList("invalid6")));
                return r;
            }
        };

        final ArrayMap<String, Long> expectedOutput = getNewPackageToAllowlistedBitSetMap();
        expectedOutput.put("com.android.package2", 0L);
        expectedOutput.put("com.android.package3", 0L);
        expectedOutput.put("com.android.package4", 0L);

        final ArrayMap<String, Long> actualOutput =
                mUserSystemPackageInstaller.determineAllowlistedPackagesForUserTypes(sysConfig);

        assertEquals("Incorrect package-to-user mapping.", expectedOutput, actualOutput);
    }

    /**
     * Tests that shouldInstallPackage correctly determines which packages should be installed.
     */
    @Test
    public void testShouldInstallPackage() {
        final String packageName1 = "pkg1"; // allowlisted
        final String packageName2 = "pkg2"; // allowlisted and denylisted
        final String packageName3 = "pkg3"; // allowlisted for a different user type
        final String packageName4 = "pkg4"; // not allowlisted nor denylisted at all

        // Allowlist: user type bitset for each pkg (for the test, all that matters is 0 vs non-0).
        final ArrayMap<String, Long> pkgBitSetMap = new ArrayMap<>();
        pkgBitSetMap.put(packageName1, 0b01L);
        pkgBitSetMap.put(packageName2, 0L);
        pkgBitSetMap.put(packageName3, 0b10L);

        // Allowlist of pkgs for this specific user, i.e. subset of pkgBitSetMap for this user.
        final Set<String> userAllowlist = new ArraySet<>();
        userAllowlist.add(packageName1);

        final AndroidPackage pkg1 = ((ParsedPackage) PackageImpl.forTesting(packageName1)
                .hideAsParsed()).hideAsFinal();
        final AndroidPackage pkg2 = ((ParsedPackage) PackageImpl.forTesting(packageName2)
                .hideAsParsed()).hideAsFinal();
        final AndroidPackage pkg3 = ((ParsedPackage) PackageImpl.forTesting(packageName3)
                .hideAsParsed()).hideAsFinal();
        final AndroidPackage pkg4 = ((ParsedPackage) PackageImpl.forTesting(packageName4)
                .hideAsParsed()).hideAsFinal();

        // No implicit allowlist, so only install pkg1.
        boolean implicit = false;
        assertTrue(UserSystemPackageInstaller.shouldInstallPackage(
                pkg1, pkgBitSetMap, userAllowlist, implicit));
        assertFalse(UserSystemPackageInstaller.shouldInstallPackage(
                pkg2, pkgBitSetMap, userAllowlist, implicit));
        assertFalse(UserSystemPackageInstaller.shouldInstallPackage(
                pkg3, pkgBitSetMap, userAllowlist, implicit));
        assertFalse(UserSystemPackageInstaller.shouldInstallPackage(
                pkg4, pkgBitSetMap, userAllowlist, implicit));

        // Use implicit allowlist, so install pkg1 and pkg4
        implicit = true;
        assertTrue(UserSystemPackageInstaller.shouldInstallPackage(
                pkg1, pkgBitSetMap, userAllowlist, implicit));
        assertFalse(UserSystemPackageInstaller.shouldInstallPackage(
                pkg2, pkgBitSetMap, userAllowlist, implicit));
        assertFalse(UserSystemPackageInstaller.shouldInstallPackage(
                pkg3, pkgBitSetMap, userAllowlist, implicit));
        assertTrue(UserSystemPackageInstaller.shouldInstallPackage(
                pkg4, pkgBitSetMap, userAllowlist, implicit));
    }

    /**
     * Tests that getAllowlistedPackagesForUserType works properly, assuming that
     * mAllowlistedPackagesForUserTypes (i.e. determineAllowlistedPackagesForUserTypes) is correct.
     */
    @Test
    public void testGetAllowlistedPackagesForUserType() {
        final String[] sortedUserTypes = new String[]{"type_a", "type_b", "type_c", "type_d"};
        final String nameOfTypeA = sortedUserTypes[0];
        final String nameOfTypeB = sortedUserTypes[1];
        final String nameOfTypeC = sortedUserTypes[2];
        final long maskOfTypeA = 0b0001L;
        final long maskOfTypeC = 0b0100L;

        final String packageName1 = "pkg1"; // allowlisted for user type A
        final String packageName2 = "pkg2"; // denylisted whenever allowlisted
        final String packageName3 = "pkg3"; // allowlisted for user type C
        final String packageName4 = "pkg4"; // allowlisted for user type A

        final ArrayMap<String, Long> pkgBitSetMap = new ArrayMap<>(); // Allowlist: bitset per pkg
        pkgBitSetMap.put(packageName1, maskOfTypeA);
        pkgBitSetMap.put(packageName2, 0L);
        pkgBitSetMap.put(packageName3, maskOfTypeC);
        pkgBitSetMap.put(packageName4, maskOfTypeA);

        UserSystemPackageInstaller uspi =
                new UserSystemPackageInstaller(null, pkgBitSetMap, sortedUserTypes);

        Set<String> output = uspi.getAllowlistedPackagesForUserType(nameOfTypeA);
        assertEquals("Allowlist for FULL is the wrong size", 2, output.size());
        assertTrue("Allowlist for A doesn't contain pkg1", output.contains(packageName1));
        assertTrue("Allowlist for A doesn't contain pkg4", output.contains(packageName4));

        output = uspi.getAllowlistedPackagesForUserType(nameOfTypeB);
        assertEquals("Allowlist for B is the wrong size", 0, output.size());

        output = uspi.getAllowlistedPackagesForUserType(nameOfTypeC);
        assertEquals("Allowlist for C is the wrong size", 1, output.size());
        assertTrue("Allowlist for C doesn't contain pkg1", output.contains(packageName3));
    }

    /**
     * Test that a newly created FULL user has the expected system packages.
     *
     * Assumes that SystemConfig and UserManagerService.determineAllowlistedPackagesForUserTypes
     * work correctly (they are tested separately).
     */
    @Test
    public void testPackagesForCreateUser_full() {
        final String userTypeToCreate = USER_TYPE_FULL_SECONDARY;
        final long userTypeMask = mUserSystemPackageInstaller.getUserTypeMask(userTypeToCreate);
        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_ENFORCE);
        PackageManager pm = mContext.getPackageManager();

        final SystemConfig sysConfig = new SystemConfigTestClass(true);
        final ArrayMap<String, Long> packageMap =
                mUserSystemPackageInstaller.determineAllowlistedPackagesForUserTypes(sysConfig);
        final Set<String> expectedPackages = new ArraySet<>(packageMap.size());
        for (int i = 0; i < packageMap.size(); i++) {
            if ((userTypeMask & packageMap.valueAt(i)) != 0) {
                expectedPackages.add(packageMap.keyAt(i));
            }
        }

        final UserManager um = UserManager.get(mContext);
        final UserInfo user = um.createUser("Test User", userTypeToCreate, 0);
        assertNotNull(user);
        mRemoveUsers.add(user.id);

        final List<PackageInfo> packageInfos = pm.getInstalledPackagesAsUser(
                PackageManager.MATCH_SYSTEM_ONLY
                        | PackageManager.MATCH_DISABLED_COMPONENTS
                        | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS,
                user.id);
        final Set<String> actualPackages = new ArraySet<>(packageInfos.size());
        for (PackageInfo p : packageInfos) {
            actualPackages.add(p.packageName);
        }

        // Add static overlays to expectedPackages if they were not explicitly mentioned but their
        // target is allowlisted (i.e. if they are implicitly allowlisted based on their target).
        for (PackageInfo p : packageInfos) {
            if (p.isStaticOverlayPackage()
                    && (!android.multiuser.Flags.enableExplicitStaticOverlayAllowlisting()
                        || !packageMap.containsKey(p.packageName))
                   && expectedPackages.contains(p.overlayTarget)) {
                expectedPackages.add(p.packageName);
            }
        }
        checkPackageDifferences(expectedPackages, actualPackages);
    }

    /**
     * Verify that preinstalled package allowlisting is actually working on the device, by verifying
     * that a real allowlisted package is installed on the allowlisted user types but not others.
     *
     * We purposefully do NOT read in the xml file, but rely on the device's actual boot-time
     * processing, since we want to catch cases in which the xml file itself doesn't exist.
     */
    @Test
    public void testPreinstalledPackageAllowlistDoesSomething() {
        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_ENFORCE);
        final UserManager um = UserManager.get(mContext);

        // We must choose a core package that is allowlisted on only certain user types.
        // We purposefully do NOT read in the xml file, since we want to catch cases in which the
        // xml file itself doesn't work (deleted, etc.). This means that if this package's allowlist
        // changes in the xml file, this test will need to be updated accordingly.
        final String targetPackageName = "com.android.egg";

        // Only run the test if the package exists on the device.
        try {
            mContext.getPackageManager().getPackageInfo(targetPackageName,
                    PackageManager.MATCH_ANY_USER
                            | PackageManager.MATCH_UNINSTALLED_PACKAGES
                            | PackageManager.MATCH_SYSTEM_ONLY);
        } catch (PackageManager.NameNotFoundException e) {
            assumeTrue("Package " + targetPackageName + " is not preinstalled on device", false);
        }

        // Create a secondary (FULL) user and verify the package is installed.
        final UserInfo secondaryUser = um.createUser(
                "Test Secondary User", USER_TYPE_FULL_SECONDARY, 0);
        assumeNotNull("Device does not support creating a secondary user", secondaryUser);
        mRemoveUsers.add(secondaryUser.id);

        assertTrue("Package should be installed on FULL secondary user",
                isPackageInstalledAsUser(targetPackageName, secondaryUser.id));

        // Find a user that can have a profile, create a profile, and verify that the package
        // is NOT installed on it.
        int parentUserId = -1;
        for (UserInfo u : um.getAliveUsers()) {
            if (um.canAddMoreProfilesToUser(UserManager.USER_TYPE_PROFILE_PRIVATE, u.id)) {
                parentUserId = u.id;
                break;
            }
        }
        assumeTrue("No user on the device can host a private profile", parentUserId != -1);

        final UserInfo profile = um.createProfileForUser(
                "Test Profile", UserManager.USER_TYPE_PROFILE_PRIVATE, 0, parentUserId);
        assumeNotNull("Device does not support creating a private profile", profile);
        mRemoveUsers.add(profile.id);

        // Verify that the package is not installed on our PROFILE user.
        assertFalse("Package should NOT be installed on PROFILE",
                isPackageInstalledAsUser(targetPackageName, profile.id));
    }

    /** Checks whether the specified package is installed for a given user. */
    private boolean isPackageInstalledAsUser(String packageName, int userId) {
        final PackageManager pm = mContext.getPackageManager();
        final List<PackageInfo> packages = pm.getInstalledPackagesAsUser(
                PackageManager.MATCH_SYSTEM_ONLY
                        | PackageManager.MATCH_DISABLED_COMPONENTS
                        | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS,
                userId);
        for (PackageInfo p : packages) {
            if (packageName.equals(p.packageName)) {
                return true;
            }
        }
        return false;
    }


    /**
     * Test that static overlay package not in allowlist at all should be implicitly installed
     * based on their targets.
     */
    @Test
    public void testInstallOverlayPackagesByDefault() {
        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_ENFORCE);

        final String[] userTypes = new String[]{"type"};
        final long maskOfType = 0b0001L;

        final String packageName1 = "allowlistedPkg";
        final String packageName2 = "nonAllowlistedPkg";
        final String overlayName1 = String.format("%s.auto_generated_rro_product__", packageName1);
        final String overlayName2 = String.format("%s.auto_generated_rro_product__", packageName2);
        final String overlayName3 = String.format("%s.non_static_overlay", packageName1);

        // Static overlay for allowlisted package1 -> should be installed, like package1
        final AndroidPackage overlayPackage1 = ((ParsedPackage) PackageImpl.forTesting(overlayName1)
                .setResourceOverlay(true)
                .setOverlayIsStatic(true)
                .setOverlayTarget(packageName1)
                .hideAsParsed())
                .hideAsFinal();

        // Static overlay for non-allowlisted package2 -> should not be installed, like package2
        final AndroidPackage overlayPackage2 = ((ParsedPackage) PackageImpl.forTesting(overlayName2)
                .setResourceOverlay(true)
                .setOverlayIsStatic(true)
                .setOverlayTarget(packageName2)
                .hideAsParsed())
                .hideAsFinal();

        // Non-static overlay for package1 -> not explicitly allowlisted, so shouldn't be installed
        final AndroidPackage overlayPackage3 = ((ParsedPackage) PackageImpl.forTesting(overlayName3)
                .setResourceOverlay(true)
                .setOverlayIsStatic(false) // non-static
                .setOverlayTarget(packageName1)
                .hideAsParsed())
                .hideAsFinal();

        final ArrayMap<String, Long> userTypeAllowlist = new ArrayMap<>();
        userTypeAllowlist.put(packageName1, maskOfType);

        final Set<String> userAllowlist = new ArraySet<>();
        userAllowlist.add(packageName1);

        boolean implicit = false;
        assertTrue("Should install static overlay for package1", UserSystemPackageInstaller
                .shouldInstallPackage(overlayPackage1, userTypeAllowlist, userAllowlist, implicit));
        assertFalse("Should not install static overlay for package2", UserSystemPackageInstaller
                .shouldInstallPackage(overlayPackage2, userTypeAllowlist, userAllowlist, implicit));
        assertFalse("Should not install regular overlay for package1", UserSystemPackageInstaller
                .shouldInstallPackage(overlayPackage3, userTypeAllowlist, userAllowlist, implicit));
    }

    /**
     * Test that static overlay packages that are explicitly in the allowlist should follow their
     * allowlisting, not that of their targets.
     */
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_ENABLE_EXPLICIT_STATIC_OVERLAY_ALLOWLISTING)
    public void testStaticOverlayExplicitAllowlisting() {
        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_ENFORCE);

        final String targetPkgName = "targetPkg";
        final String overlayName = "overlayPkg";

        final AndroidPackage overlayPkg = ((ParsedPackage) PackageImpl.forTesting(
                overlayName)
                .setResourceOverlay(true)
                .setOverlayIsStatic(true)
                .setOverlayTarget(targetPkgName)
                .hideAsParsed())
                .hideAsFinal();

        final ArrayMap<String, Long> userTypeAllowlist = new ArrayMap<>();
        final Set<String> userAllowlist = new ArraySet<>();

        // The target is allowlisted for this user.
        userTypeAllowlist.put(targetPkgName, 0b0011L);
        userAllowlist.add(targetPkgName);

        // First, let's check the implicit case, where the overlay is not mentioned at all.
        // Target is allowed, so the overlay is implicitly allowed too.
        assertTrue("Overlay should be installed when implicitly allowed",
                UserSystemPackageInstaller.shouldInstallPackage(
                        overlayPkg, userTypeAllowlist, userAllowlist, /* implicit= */ false));

        // Now, let's check the explicit cases, where the overlay is explicitly handled.
        userTypeAllowlist.put(overlayName, 0b0001L);

        // Target is allowed for this user, but not the overlay (since it is not in userAllowlist).
        assertFalse("Overlay should NOT be installed when explicitly denied",
                UserSystemPackageInstaller.shouldInstallPackage(
                        overlayPkg, userTypeAllowlist, userAllowlist, /* implicit= */ false));

        // Target and overlay are both allowed for this user.
        userAllowlist.add(overlayName);
        assertTrue("Overlay should be installed when explicitly allowed",
                UserSystemPackageInstaller.shouldInstallPackage(
                        overlayPkg, userTypeAllowlist, userAllowlist, /* implicit= */ false));
    }

    /** Asserts that actual is a subset of expected. */
    private void checkPackageDifferences(Set<String> expected, Set<String> actual) {
        final Set<String> uniqueToExpected = new ArraySet<>(expected);
        uniqueToExpected.removeAll(actual);
        final Set<String> uniqueToActual = new ArraySet<>(actual);
        uniqueToActual.removeAll(expected);

        Log.v(TAG, "Expected list uniquely has " + uniqueToExpected);
        Log.v(TAG, "Actual list uniquely has " + uniqueToActual);

        assertTrue("User's system packages includes non-allowlisted packages: " + uniqueToActual,
                uniqueToActual.isEmpty());
    }

    /**
     * Test that setEnableUserTypePackageAllowlist() has the correct effect.
     */
    @Test
    public void testSetAllowlistEnabledMode() {
        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_DISABLE);
        assertFalse(mUserSystemPackageInstaller.isLogMode());
        assertFalse(mUserSystemPackageInstaller.isEnforceMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistSystemMode());
        assertFalse(mUserSystemPackageInstaller.isIgnoreOtaMode());

        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_LOG);
        assertTrue(mUserSystemPackageInstaller.isLogMode());
        assertFalse(mUserSystemPackageInstaller.isEnforceMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistSystemMode());
        assertFalse(mUserSystemPackageInstaller.isIgnoreOtaMode());

        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_ENFORCE);
        assertFalse(mUserSystemPackageInstaller.isLogMode());
        assertTrue(mUserSystemPackageInstaller.isEnforceMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistSystemMode());
        assertFalse(mUserSystemPackageInstaller.isIgnoreOtaMode());

        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_IMPLICIT_ALLOWLIST);
        assertFalse(mUserSystemPackageInstaller.isLogMode());
        assertFalse(mUserSystemPackageInstaller.isEnforceMode());
        assertTrue(mUserSystemPackageInstaller.isImplicitAllowlistMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistSystemMode());
        assertFalse(mUserSystemPackageInstaller.isIgnoreOtaMode());

        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_IMPLICIT_ALLOWLIST_SYSTEM);
        assertFalse(mUserSystemPackageInstaller.isLogMode());
        assertFalse(mUserSystemPackageInstaller.isEnforceMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistMode());
        assertTrue(mUserSystemPackageInstaller.isImplicitAllowlistSystemMode());
        assertFalse(mUserSystemPackageInstaller.isIgnoreOtaMode());

        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_IGNORE_OTA);
        assertFalse(mUserSystemPackageInstaller.isLogMode());
        assertFalse(mUserSystemPackageInstaller.isEnforceMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistSystemMode());
        assertTrue(mUserSystemPackageInstaller.isIgnoreOtaMode());

        setUserTypePackageAllowlistMode(
                USER_TYPE_PACKAGE_ALLOWLIST_MODE_LOG | USER_TYPE_PACKAGE_ALLOWLIST_MODE_ENFORCE);
        assertTrue(mUserSystemPackageInstaller.isLogMode());
        assertTrue(mUserSystemPackageInstaller.isEnforceMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistSystemMode());
        assertFalse(mUserSystemPackageInstaller.isIgnoreOtaMode());

        setUserTypePackageAllowlistMode(USER_TYPE_PACKAGE_ALLOWLIST_MODE_IMPLICIT_ALLOWLIST
                | USER_TYPE_PACKAGE_ALLOWLIST_MODE_ENFORCE);
        assertFalse(mUserSystemPackageInstaller.isLogMode());
        assertTrue(mUserSystemPackageInstaller.isEnforceMode());
        assertTrue(mUserSystemPackageInstaller.isImplicitAllowlistMode());
        assertFalse(mUserSystemPackageInstaller.isImplicitAllowlistSystemMode());
        assertFalse(mUserSystemPackageInstaller.isIgnoreOtaMode());
    }

    /** Sets the allowlist mode to the desired value via adb's setprop. */
    private void setUserTypePackageAllowlistMode(int mode) {
        UiDevice uiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        try {
            String result = uiDevice.executeShellCommand(String.format("setprop %s %d",
                    PACKAGE_ALLOWLIST_MODE_PROP, mode));
            assertFalse("Failed to set sysprop " + PACKAGE_ALLOWLIST_MODE_PROP + ": " + result,
                    result != null && result.contains("Failed"));
        } catch (IOException e) {
            fail("Failed to set sysprop " + PACKAGE_ALLOWLIST_MODE_PROP + ":\n" + e);
        }
    }

    /** @see UserSystemPackageInstaller#mAllowlistedPackagesForUserTypes */
    private ArrayMap<String, Long> getNewPackageToAllowlistedBitSetMap() {
        final ArrayMap<String, Long> pkgBitSetMap = new ArrayMap<>();
        // "android" is always treated as allowlisted for all types, regardless of the xml file.
        pkgBitSetMap.put("android", ~0L);
        return pkgBitSetMap;
    }
}
