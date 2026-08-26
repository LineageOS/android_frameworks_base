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

package com.android.server.systemconfig;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.testng.Assert.expectThrows;

import android.content.pm.Signature;
import android.content.pm.SignedPackage;
import android.os.Build;
import android.permission.PermissionManager.SplitPermissionInfo;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.SparseArray;
import android.util.Xml;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.pm.pkg.component.AconfigFlags;
import com.android.server.SystemConfig;

import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;

/**
 * Tests for {@link SystemConfig}.
 *
 * Build/Install/Run:
 *  atest FrameworksServicesTests:SystemConfigTest
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class SystemConfigTest {
    private static final String LOG_TAG = "SystemConfigTest";

    private static final String ALWAYS_ON_FLAG = "always.on.flag";
    private static final String ALWAYS_OFF_FLAG = "always.off.flag";
    private static final Map<String, Boolean> FLAG_VALUES = Map.of(
            ALWAYS_ON_FLAG, true,
            ALWAYS_OFF_FLAG, false
    );

    // From system/core/libcutils/include/private/android_filesystem_config.h
    private static final int MEDIA_UID = 1013;

    private SystemConfig mSysConfig;
    private File mFooJar;
    @ClassRule
    public static final SetFlagsRule.ClassRule mSetFlagsClassRule = new SetFlagsRule.ClassRule();

    @Rule public final SetFlagsRule mSetFlagsRule = mSetFlagsClassRule.createSetFlagsRule();

    @Rule public TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    @Rule public CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Before
    public void setUp() throws Exception {
        mSysConfig = new SystemConfigTestClass();
        mFooJar = createTempFile(
                mTemporaryFolder.getRoot().getCanonicalFile(), "foo.jar", "JAR");
        AconfigFlags.getInstance().addFlagValuesForTesting(FLAG_VALUES);
    }

    /**
     * Subclass of SystemConfig without running the constructor.
     */
    private class SystemConfigTestClass extends SystemConfig {
        SystemConfigTestClass() {
            super(false);
        }
    }

    private void readPermissions(File libraryDir, int permissionFlag) {
        final XmlPullParser parser = Xml.newPullParser();
        mSysConfig.readPermissions(parser, libraryDir, permissionFlag);
    }

    /**
     * Tests that readPermissions works correctly for the tag: install-in-user-type
     */
    @Test
    public void testInstallInUserType() throws Exception {
        final String contents1 =
                  "<permissions>\n"
                + "    <install-in-user-type package=\"com.android.package1\">\n"
                + "        <install-in user-type=\"FULL\" />\n"
                + "        <install-in user-type=\"PROFILE\" />\n"
                + "    </install-in-user-type>\n"
                + "    <install-in-user-type package=\"com.android.package2\">\n"
                + "        <install-in user-type=\"FULL\" />\n"
                + "        <install-in user-type=\"PROFILE\" />\n"
                + "        <do-not-install-in user-type=\"GUEST\" />\n"
                + "    </install-in-user-type>\n"
                + "</permissions>";

        final String contents2 =
                  "<permissions>\n"
                + "    <install-in-user-type package=\"com.android.package2\">\n"
                + "        <install-in user-type=\"SYSTEM\" />\n"
                + "        <do-not-install-in user-type=\"PROFILE\" />\n"
                + "    </install-in-user-type>\n"
                + "</permissions>";

        final String contents3 =
                  "<permissions>\n"
                + "    <install-in-user-type package=\"com.android.package2\">\n"
                + "        <install-in invalid-attribute=\"ADMIN\" />\n" // Ignore invalid attribute
                + "    </install-in-user-type>\n"
                + "    <install-in-user-type package=\"com.android.package2\">\n"
                + "        <install-in user-type=\"RESTRICTED\" />\n"  // Valid
                + "    </install-in-user-type>\n"
                + "    <install-in-user-type>\n" // Ignored since missing package name
                + "        <install-in user-type=\"ADMIN\" />\n"
                + "    </install-in-user-type>\n"
                + "</permissions>";

        Map<String, Set<String>> expectedWhite = new ArrayMap<>();
        expectedWhite.put("com.android.package1",
                new ArraySet<>(Arrays.asList("FULL", "PROFILE")));
        expectedWhite.put("com.android.package2",
                new ArraySet<>(Arrays.asList("FULL", "PROFILE", "RESTRICTED", "SYSTEM")));

        Map<String, Set<String>> expectedBlack = new ArrayMap<>();
        expectedBlack.put("com.android.package2",
                new ArraySet<>(Arrays.asList("GUEST", "PROFILE")));

        final File folder1 = createTempSubfolder("folder1");
        createTempFile(folder1, "permissionFile1.xml", contents1);

        final File folder2 = createTempSubfolder("folder2");
        createTempFile(folder2, "permissionFile2.xml", contents2);

        // Also, make a third file, but with the name folder1/permissionFile2.xml, to prove no
        // conflicts.
        createTempFile(folder1, "permissionFile2.xml", contents3);

        readPermissions(folder1, /* No permission needed anyway */ 0);
        readPermissions(folder2, /* No permission needed anyway */ 0);

        Map<String, Set<String>> actualWhite = mSysConfig.getAndClearPackageToUserTypeAllowlist();
        Map<String, Set<String>> actualBlack = mSysConfig.getAndClearPackageToUserTypeDenylist();

        assertEquals("Whitelist was not cleared", 0,
                mSysConfig.getAndClearPackageToUserTypeAllowlist().size());
        assertEquals("Blacklist was not cleared", 0,
                mSysConfig.getAndClearPackageToUserTypeDenylist().size());

        assertEquals("Incorrect whitelist.", expectedWhite, actualWhite);
        assertEquals("Incorrect blacklist", expectedBlack, actualBlack);
    }

    @Test
    public void testComponentOverride() throws Exception {
        final String contents =
                "<permissions>"
                + "    <component-override package=\"com.android.package1\">\n"
                + "        <component class=\"com.android.package1.Full\" enabled=\"true\"/>"
                + "        <component class=\".Relative\" enabled=\"false\" />\n"
                + "    </component-override>"
                + "    <component-override package=\"com.android.package2\" >\n"
                + "        <component class=\"com.android.package3.Relative2\" enabled=\"yes\" />\n"
                + "    </component-override>\n"
                + "</permissions>";

        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "component-override.xml", contents);

        readPermissions(folder, /* No permission needed anyway */ 0);

        final ArrayMap<String, Boolean> packageOneExpected = new ArrayMap<>();
        packageOneExpected.put("com.android.package1.Full", true);
        packageOneExpected.put("com.android.package1.Relative", false);

        final ArrayMap<String, Boolean> packageTwoExpected = new ArrayMap<>();
        packageTwoExpected.put("com.android.package3.Relative2", true);

        final Map<String, Boolean> packageOne = mSysConfig.getComponentsEnabledStates(
                "com.android.package1");
        assertEquals(packageOneExpected, packageOne);

        final Map<String, Boolean> packageTwo = mSysConfig.getComponentsEnabledStates(
                "com.android.package2");
        assertEquals(packageTwoExpected, packageTwo);
    }

    @Test
    public void testSplitPermission_featureFlagEnabled() throws Exception {
        final String contents =
                "<permissions>"
                        + "<split-permission name=\"android.permission.FOO\""
                        + "featureFlag=\"" + ALWAYS_ON_FLAG + "\""
                        + "targetSdk=\"36\">"
                        + "<new-permission name=\"android.permission.BAR\" />"
                        + "</split-permission>"
                        + "</permissions>";

        final File folder = createTempSubfolder("folder/etc/permissions");
        createTempFile(folder, "platform.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        SplitPermissionInfo expectedPermission =
                new SplitPermissionInfo(
                        "android.permission.FOO", List.of("android.permission.BAR"),
                        36, ALWAYS_ON_FLAG, false);

        final ArrayList<SplitPermissionInfo> permissions =
                mSysConfig.getSplitPermissions();
        assertThat(permissions.size()).isEqualTo(1);
        assertEquals(expectedPermission, permissions.getFirst());
    }

    @Test
    public void testSplitPermission_featureFlagDisabled() throws Exception {
        final String contents =
                "<permissions>"
                        + "<split-permission name=\"android.permission.FOO\""
                        + "featureFlag=\"" + ALWAYS_OFF_FLAG + "\""
                        + "targetSdk=\"36\">"
                        + "<new-permission name=\"android.permission.BAR\" />"
                        + "</split-permission>"
                        + "</permissions>";

        final File folder = createTempSubfolder("folder/etc/permissions");
        createTempFile(folder, "platform.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        final ArrayList<SplitPermissionInfo> permissions =
                mSysConfig.getSplitPermissions();
        assertThat(permissions).isEmpty();

        final ArrayList<SplitPermissionInfo> rawPermissions =
                mSysConfig.getSplitPermissions(true);
        assertThat(rawPermissions.size()).isEqualTo(1);
        assertThat(rawPermissions.get(0).getSplitPermission()).isEqualTo("android.permission.FOO");
        assertThat(rawPermissions.get(0).getFeatureFlag()).isEqualTo(ALWAYS_OFF_FLAG);
        assertThat(rawPermissions.get(0).isFeatureFlagNegated()).isFalse();
    }

    @Test
    public void testSplitPermission_featureFlagNegated() throws Exception {
        final String contents =
                "<permissions>"
                        + "<split-permission name=\"android.permission.FOO\""
                        + "featureFlag=\"!" + ALWAYS_OFF_FLAG + "\""
                        + "targetSdk=\"36\">"
                        + "<new-permission name=\"android.permission.BAR\" />"
                        + "</split-permission>"
                        + "</permissions>";

        final File folder = createTempSubfolder("folder/etc/permissions");
        createTempFile(folder, "platform.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        final ArrayList<SplitPermissionInfo> permissions =
                mSysConfig.getSplitPermissions();
        assertThat(permissions.size()).isEqualTo(1);
        assertThat(permissions.get(0).getSplitPermission()).isEqualTo("android.permission.FOO");
        assertThat(permissions.get(0).getFeatureFlag()).isEqualTo(ALWAYS_OFF_FLAG);
        assertThat(permissions.get(0).isFeatureFlagNegated()).isTrue();
    }

    @Test
    public void testAssignPermission_featureFlagEnabled() throws Exception {
        final String contents =
                "<permissions>"
                        + "<assign-permission name=\"android.permission.FOO\""
                        + "featureFlag=\"" + ALWAYS_ON_FLAG + "\""
                        + "uid=\"media\">"
                        + "</assign-permission>"
                        + "</permissions>";

        final File folder = createTempSubfolder("folder/etc/permissions");
        createTempFile(folder, "platform.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        final SparseArray<ArraySet<String>> permissions =
                mSysConfig.getSystemPermissions();
        assertThat(permissions.size()).isEqualTo(1);
        assertThat(permissions.get(MEDIA_UID)).containsExactly("android.permission.FOO");
    }

    @Test
    public void testAssignPermission_featureFlagDisabled() throws Exception {
        final String contents =
                "<permissions>"
                        + "<assign-permission name=\"android.permission.FOO\""
                        + "featureFlag=\"" + ALWAYS_OFF_FLAG + "\""
                        + "uid=\"media\">"
                        + "</assign-permission>"
                        + "</permissions>";

        final File folder = createTempSubfolder("folder/etc/permissions");
        createTempFile(folder, "platform.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        final SparseArray<ArraySet<String>> permissions =
                mSysConfig.getSystemPermissions();
        assertThat(permissions.size()).isEqualTo(0);
    }

    /**
     * Tests that readPermissions correctly parses and adds a feature when its associated
     * feature flag is enabled.
     */
    @Test
    public void testReadFeature_featureFlagEnabled() throws Exception {
        final String contents =
                "<permissions>\n"
                        + "    <feature name=\"android.hardware.camera\" "
                        + "featureFlag=\"" + ALWAYS_ON_FLAG + "\" />\n"
                        + "</permissions>";

        final File folder = createTempSubfolder("folder/etc/permissions");
        createTempFile(folder, "platform.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getAvailableFeatures()).containsKey("android.hardware.camera");
    }

    /**
     * Tests that readPermissions correctly skips a feature when its associated
     * feature flag is disabled.
     */
    @Test
    public void testReadFeature_featureFlagDisabled() throws Exception {
        final String contents =
                "<permissions>\n"
                        + "    <feature name=\"android.hardware.camera\" "
                        + "featureFlag=\"" + ALWAYS_OFF_FLAG + "\" />\n"
                        + "</permissions>";

        final File folder = createTempSubfolder("folder/etc/permissions");
        createTempFile(folder, "platform.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getAvailableFeatures()).doesNotContainKey("android.hardware.camera");
    }

    /**
     * Tests that readPermissions works correctly with {@link SystemConfig#ALLOW_APP_CONFIGS}
     * permission flag for the tag: allowlisted-staged-installer.
     */
    @Test
    public void readPermissions_allowAppConfigs_parsesStagedInstallerWhitelist()
            throws IOException {
        final String contents =
                "<config>\n"
                + "    <whitelisted-staged-installer package=\"com.android.package1\" />\n"
                + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "staged-installer-whitelist.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getWhitelistedStagedInstallers())
                .containsExactly("com.android.package1");
        assertThat(mSysConfig.getModulesInstallerPackageName()).isNull();
    }

    @Test
    public void readPermissions_parsesStagedInstallerWhitelist_modulesInstaller()
            throws IOException {
        final String contents =
                "<config>\n"
                + "    <whitelisted-staged-installer package=\"com.android.package1\" "
                + "         isModulesInstaller=\"true\" />\n"
                + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "staged-installer-whitelist.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getWhitelistedStagedInstallers())
                .containsExactly("com.android.package1");
        assertThat(mSysConfig.getModulesInstallerPackageName())
                .isEqualTo("com.android.package1");
    }

    @Test
    public void readPermissions_parsesStagedInstallerWhitelist_multipleModulesInstallers()
            throws IOException {
        final String contents =
                "<config>\n"
                + "    <whitelisted-staged-installer package=\"com.android.package1\" "
                + "         isModulesInstaller=\"true\" />\n"
                + "    <whitelisted-staged-installer package=\"com.android.package2\" "
                + "         isModulesInstaller=\"true\" />\n"
                + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "staged-installer-whitelist.xml", contents);

        IllegalStateException e = expectThrows(
                IllegalStateException.class,
                () -> readPermissions(folder, /* Grant all permission flags */ ~0));

        assertThat(e).hasMessageThat().contains("Multiple modules installers");
    }

    /**
     * Tests that readPermissions works correctly without {@link SystemConfig#ALLOW_APP_CONFIGS}
     * permission flag for the tag: allowlisted-staged-installer.
     */
    @Test
    public void readPermissions_notAllowAppConfigs_wontParseStagedInstallerWhitelist()
            throws IOException {
        final String contents =
                "<config>\n"
                + "    <whitelisted-staged-installer package=\"com.android.package1\" />\n"
                + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "staged-installer-whitelist.xml", contents);

        readPermissions(folder, /* Grant all but ALLOW_APP_CONFIGS flag */ ~0x08);

        assertThat(mSysConfig.getWhitelistedStagedInstallers()).isEmpty();
    }

    /**
     * Tests that readPermissions works correctly with {@link SystemConfig#ALLOW_VENDOR_APEX}
     * permission flag for the tag: {@code allowed-vendor-apex}.
     */
    @Test
    public void readPermissions_allowVendorApex_parsesVendorApexAllowList()
            throws IOException {
        final String contents =
                "<config>\n"
                        + "    <allowed-vendor-apex package=\"com.android.apex1\" "
                        + "installerPackage=\"com.installer\" />\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "vendor-apex-allowlist.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getAllowedVendorApexes())
                .containsExactly("com.android.apex1", "com.installer");
    }

    /**
     * Tests that readPermissions works correctly with {@link SystemConfig#ALLOW_VENDOR_APEX}
     * permission flag for the tag: {@code allowed-vendor-apex}.
     */
    @Test
    public void readPermissions_allowVendorApex_parsesVendorApexAllowList_noPackage()
            throws IOException {
        final String contents =
                "<config>\n"
                        + "    <allowed-vendor-apex/>\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "vendor-apex-allowlist.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getAllowedVendorApexes()).isEmpty();
    }


    /**
     * Tests that readPermissions works correctly without {@link SystemConfig#ALLOW_VENDOR_APEX}
     * permission flag for the tag: {@code allowed-oem-apex}.
     */
    @Test
    public void readPermissions_notAllowVendorApex_doesNotParseVendorApexAllowList()
            throws IOException {
        final String contents =
                "<config>\n"
                        + "    <allowed-vendor-apex package=\"com.android.apex1\" />\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "vendor-apex-allowlist.xml", contents);

        readPermissions(folder, /* Grant all but ALLOW_VENDOR_APEX flag */ ~0x400);

        assertThat(mSysConfig.getAllowedVendorApexes()).isEmpty();
    }

    /**
     * Tests that readPermissions works correctly for the tag: {@code install-constraints-allowed}.
     */
    @Test
    public void readPermissions_installConstraints_successful() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <install-constraints-allowed package=\"com.android.apex1\" />\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "install-constraints-allowlist.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getInstallConstraintsAllowlist())
                .containsExactly("com.android.apex1");
    }

    /**
     * Tests that readPermissions works correctly for the tag: {@code wear-prewarm-package}.
     */
    @Test
    public void readPermissions_wearPrewarmPackage() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <wear-prewarm-package package=\"com.example.prewarm1\" />\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "prewarm-allowlist.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getWearPrewarmPackages())
                .containsExactly("com.example.prewarm1");
    }

    /**
     * Tests that readPermissions works correctly for the tag: {@code wear-prewarm-packages}.
     */
    @Test
    public void readPermissions_wearPrewarmPackages() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <wear-prewarm-packages package=\"com.example.prewarm2\" />\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "prewarm-allowlist.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getWearPrewarmPackages())
                .containsExactly("com.example.prewarm2");
    }

    /**
     * Tests that readPermissions works correctly for the tag: {@code install-constraints-allowed}.
     */
    @Test
    public void readPermissions_installConstraints_noPackage() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <install-constraints-allowed/>\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "install-constraints-allowlist.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getInstallConstraintsAllowlist()).isEmpty();
    }

    /**
     * Tests that readPermissions works correctly for the tag {@code install-constraints-allowed}
     * without {@link SystemConfig#ALLOW_VENDOR_APEX}.
     */
    @Test
    public void readPermissions_installConstraints_noAppConfigs() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <install-constraints-allowed package=\"com.android.apex1\" />\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "install-constraints-allowlist.xml", contents);

        readPermissions(folder,  /* Grant all but ALLOW_APP_CONFIGS flag */ ~0x08);

        assertThat(mSysConfig.getInstallConstraintsAllowlist()).isEmpty();
    }

    @Test
    public void readApexPrivAppPermissions_addAllPermissions()
            throws Exception {
        final String contents =
                "<privapp-permissions package=\"com.android.apk_in_apex\">"
                        + "<permission name=\"android.permission.FOO\"/>"
                        + "<deny-permission name=\"android.permission.BAR\"/>"
                        + "</privapp-permissions>";
        File apexDir = createTempSubfolder("apex");
        File permissionFile = createTempFile(
                createTempSubfolder("apex/com.android.my_module/etc/permissions"),
                    "permissions.xml", contents);
        XmlPullParser parser = readXmlUntilStartTag(permissionFile);

        mSysConfig.readApexPrivAppPermissions(parser, permissionFile, apexDir.toPath());

        ArrayMap<String, Boolean> permissions = mSysConfig.getPermissionAllowlist()
                .getApexPrivilegedAppAllowlists().get("com.android.my_module")
                .get("com.android.apk_in_apex");
        assertThat(permissions)
            .containsExactly("android.permission.FOO", true, "android.permission.BAR", false);
    }

    /**
     * Tests that readPermissions works correctly for a library with on-bootclasspath-before
     * and on-bootclasspath-since.
     */
    @Test
    public void readPermissions_allowLibs_parsesSimpleLibrary() throws IOException {
        String contents =
                "<permissions>\n"
                        + "    <library \n"
                        + "        name=\"foo\"\n"
                        + "        file=\"" + mFooJar + "\"\n"
                        + "        on-bootclasspath-before=\"10\"\n"
                        + "        on-bootclasspath-since=\"20\"\n"
                        + "     />\n\n"
                        + " </permissions>";
        parseSharedLibraries(contents);
        assertFooIsOnlySharedLibrary();
        SystemConfig.SharedLibraryEntry entry = mSysConfig.getSharedLibraries().get("foo");
        assertThat(entry.onBootclasspathBefore).isEqualTo("10");
        assertThat(entry.onBootclasspathSince).isEqualTo("20");
    }

    /**
     * Tests that readPermissions works correctly for a library with on-bootclasspath-before
     * and on-bootclasspath-since that uses codenames.
     */
    @Test
    public void readPermissions_allowLibs_parsesSimpleLibraryWithCodenames() throws IOException {
        String contents =
                "<permissions>\n"
                        + "    <library \n"
                        + "        name=\"foo\"\n"
                        + "        file=\"" + mFooJar + "\"\n"
                        + "        on-bootclasspath-before=\"Q\"\n"
                        + "        on-bootclasspath-since=\"W\"\n"
                        + "     />\n\n"
                        + " </permissions>";
        parseSharedLibraries(contents);
        assertFooIsOnlySharedLibrary();
        SystemConfig.SharedLibraryEntry entry = mSysConfig.getSharedLibraries().get("foo");
        assertThat(entry.onBootclasspathBefore).isEqualTo("Q");
        assertThat(entry.onBootclasspathSince).isEqualTo("W");
    }

    /**
     * Tests that readPermissions works correctly for a library using the new
     * {@code apex-library} tag.
     */
    @Test
    public void readPermissions_allowLibs_parsesUpdatableLibrary() throws IOException {
        String contents =
                "<permissions>\n"
                        + "    <apex-library \n"
                        + "        name=\"foo\"\n"
                        + "        file=\"" + mFooJar + "\"\n"
                        + "        on-bootclasspath-before=\"10\"\n"
                        + "        on-bootclasspath-since=\"20\"\n"
                        + "     />\n\n"
                        + " </permissions>";
        parseSharedLibraries(contents);
        assertFooIsOnlySharedLibrary();
        SystemConfig.SharedLibraryEntry entry = mSysConfig.getSharedLibraries().get("foo");
        assertThat(entry.onBootclasspathBefore).isEqualTo("10");
        assertThat(entry.onBootclasspathSince).isEqualTo("20");
    }

    /**
     * Tests that readPermissions for a library with {@code min-device-sdk} lower than the current
     * SDK results in the library being added to the shared libraries.
     */
    @Test
    public void readPermissions_allowLibs_allowsOldMinSdk() throws IOException {
        String contents =
                "<permissions>\n"
                + "    <library \n"
                + "        name=\"foo\"\n"
                + "        file=\"" + mFooJar + "\"\n"
                + "        min-device-sdk=\"30\"\n"
                + "     />\n\n"
                + " </permissions>";
        parseSharedLibraries(contents);
        assertFooIsOnlySharedLibrary();
    }

    /**
     * Tests that readPermissions for a library with {@code min-device-sdk} equal to the current
     * SDK results in the library being added to the shared libraries.
     */
    @Test
    public void readPermissions_allowLibs_allowsCurrentMinSdk() throws IOException {
        String contents =
                "<permissions>\n"
                + "    <library \n"
                + "        name=\"foo\"\n"
                + "        file=\"" + mFooJar + "\"\n"
                + "        min-device-sdk=\"" + Build.VERSION.SDK_INT + "\"\n"
                + "     />\n\n"
                + " </permissions>";
        parseSharedLibraries(contents);
        assertFooIsOnlySharedLibrary();
    }

    /**
     * Tests that readPermissions for a library with {@code min-device-sdk} greater than the current
     * SDK results in the library being ignored.
     */
    @Test
    public void readPermissions_allowLibs_ignoresMinSdkInFuture() throws IOException {
        String contents =
                "<permissions>\n"
                + "    <library \n"
                + "        name=\"foo\"\n"
                + "        file=\"" + mFooJar + "\"\n"
                + "        min-device-sdk=\"" + (Build.VERSION.SDK_INT + 1) + "\"\n"
                + "     />\n\n"
                + " </permissions>";
        parseSharedLibraries(contents);
        assertThat(mSysConfig.getSharedLibraries()).isEmpty();
    }

    /**
     * Tests that readPermissions for a library with {@code max-device-sdk} less than the current
     * SDK results in the library being ignored.
     */
    @Test
    public void readPermissions_allowLibs_ignoredOldMaxSdk() throws IOException {
        String contents =
                "<permissions>\n"
                + "    <library \n"
                + "        name=\"foo\"\n"
                + "        file=\"" + mFooJar + "\"\n"
                + "        max-device-sdk=\"30\"\n"
                + "     />\n\n"
                + " </permissions>";
        parseSharedLibraries(contents);
        assertThat(mSysConfig.getSharedLibraries()).isEmpty();
    }

    /**
     * Tests that readPermissions for a library with {@code max-device-sdk} equal to the current
     * SDK results in the library being added to the shared libraries.
     */
    @Test
    public void readPermissions_allowLibs_allowsCurrentMaxSdk() throws IOException {
        // depending on whether this test is running before or after finalization, we need to
        // pass a different parameter
        String parameter;
        if ("REL".equals(Build.VERSION.CODENAME)) {
            parameter = "" + Build.VERSION.SDK_INT;
        } else {
            parameter = "ZZZ";
        }
        String contents =
                "<permissions>\n"
                + "    <library \n"
                + "        name=\"foo\"\n"
                + "        file=\"" + mFooJar + "\"\n"
                + "        max-device-sdk=\"" + parameter + "\"\n"
                + "     />\n\n"
                + " </permissions>";
        parseSharedLibraries(contents);
        assertFooIsOnlySharedLibrary();
    }

    /**
     * Tests that readPermissions for a library with {@code max-device-sdk} greater than the current
     * SDK results in the library being added to the shared libraries.
     */
    @Test
    public void readPermissions_allowLibs_allowsMaxSdkInFuture() throws IOException {
        String contents =
                "<permissions>\n"
                + "    <library \n"
                + "        name=\"foo\"\n"
                + "        file=\"" + mFooJar + "\"\n"
                + "        max-device-sdk=\"" + (Build.VERSION.SDK_INT + 1) + "\"\n"
                + "     />\n\n"
                + " </permissions>";
        parseSharedLibraries(contents);
        assertFooIsOnlySharedLibrary();
    }

    /**
     * Tests that readPermissions works correctly for the tag: {@code update-ownership}.
     */
    @Test
    public void readPermissions_updateOwnership_successful() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <update-ownership package=\"com.foo\" installer=\"com.bar\" />\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "update_ownership.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getSystemAppUpdateOwnerPackageName("com.foo"))
                .isEqualTo("com.bar");
    }

    /**
     * Tests that readPermissions works correctly for the tag: {@code update-ownership}.
     */
    @Test
    public void readPermissions_updateOwnership_noPackage() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <update-ownership />\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "update_ownership.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getSystemAppUpdateOwnerPackageName("com.foo")).isNull();
    }

    /**
     * Tests that readPermissions works correctly for the tag: {@code update-ownership}.
     */
    @Test
    public void readPermissions_updateOwnership_noInstaller() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <update-ownership package=\"com.foo\" />\n"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "update_ownership.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getSystemAppUpdateOwnerPackageName("com.foo")).isNull();
    }

    /**
     * Tests that SystemConfig::getEnhancedConfirmationTrustedInstallers correctly parses a list of
     * SignedPackage objects.
     */
    @Test
    @RequiresFlagsEnabled(
            android.permission.flags.Flags.FLAG_ENHANCED_CONFIRMATION_MODE_APIS_ENABLED)
    public void getEnhancedConfirmationTrustedInstallers_returnsTrustedInstallers()
            throws IOException {
        String packageName = "com.example.app";
        String certificateDigestStr = "E9:7A:BC:2C:D1:CA:8D:58:6A:57:0B:8C:F8:60:AA:D2:"
                + "8D:13:30:2A:FB:C9:00:2C:5D:53:B2:6C:09:A4:85:A0";

        byte[] certificateDigest = new Signature(certificateDigestStr.replace(":", ""))
                .toByteArray();
        String contents = "<config>"
                + "<" + "enhanced-confirmation-trusted-installer" + " "
                + "package=\"" + packageName + "\""
                + " sha256-cert-digest=\"" + certificateDigestStr + "\""
                + "/>"
                + "</config>";

        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "enhanced-confirmation.xml", contents);
        readPermissions(folder, /* Grant all permission flags */ ~0);

        ArraySet<SignedPackage> actualTrustedInstallers =
                mSysConfig.getEnhancedConfirmationTrustedInstallers();

        assertThat(actualTrustedInstallers.size()).isEqualTo(1);
        SignedPackage actual = actualTrustedInstallers.stream().findFirst().orElseThrow();
        SignedPackage expected = new SignedPackage(packageName, certificateDigest);

        assertThat(actual.getCertificateDigest()).isEqualTo(expected.getCertificateDigest());
        assertThat(actual.getPackageName()).isEqualTo(expected.getPackageName());
        assertThat(actual).isEqualTo(expected);
    }

    /**
     * Tests that readPermissions works correctly for the tags:
     * disabled-in-sku, enabled-in-sku-override.
     * I.e. that disabled-in-sku add package to block list and
     * enabled-in-sku-override removes package from the list.
     */
    @Test
    public void testDisablePackageInSku() throws Exception {
        final String disable_in_sku =
                "<config>\n"
                        + "    <disabled-in-sku package=\"com.sony.product1.app\"/>\n"
                        + "    <disabled-in-sku package=\"com.sony.product2.app\"/>\n"
                        + "</config>\n";

        final String enable_in_sku_override =
                "<config>\n"
                        + "    <enabled-in-sku-override package=\"com.sony.product2.app\"/>\n"
                        + "</config>\n";

        final File folder1 = createTempSubfolder("folder1");
        createTempFile(folder1, "permissionFile1.xml", disable_in_sku);

        final File folder2 = createTempSubfolder("folder2");
        createTempFile(folder2, "permissionFile2.xml", enable_in_sku_override);

        readPermissions(folder1, /* Grant all permission flags */ ~0);
        readPermissions(folder2, /* Grant all permission flags */ ~0);

        final ArraySet<String> blocklist = mSysConfig.getDisabledUntilUsedPreinstalledCarrierApps();

        assertThat(blocklist).contains("com.sony.product1.app");
        assertThat(blocklist).doesNotContain("com.sony.product2.app");
    }

    @Test
    @DisableFlags(android.security.Flags.FLAG_APP_LOCK_APIS)
    public void testAppLockExemptPackages_flagDisabled() throws Exception {
        final String appLockExempt =
                "<config>\n"
                        + "    <app-lock-exempt package=\"com.product1.app\"/>\n"
                        + "    <app-lock-exempt package=\"com.product2.app\"/>\n"
                        + "</config>\n";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "app_lock_exempt.xml", appLockExempt);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        // When the flag is disabled, the config should not be parsed.
        assertThat(mSysConfig.getAppLockExemptPackages()).isEmpty();
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_APP_LOCK_APIS)
    public void testAppLockExemptPackages() throws Exception {
        final String appLockExempt =
                "<config>\n"
                        + "    <app-lock-exempt package=\"com.product1.app\"/>\n"
                        + "    <app-lock-exempt package=\"com.product2.app\"/>\n"
                        + "</config>\n";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "app_lock_exempt.xml", appLockExempt);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getAppLockExemptPackages()).contains("com.product1.app");
        assertThat(mSysConfig.getAppLockExemptPackages()).contains("com.product2.app");
        assertThat(mSysConfig.getAppLockExemptPackages()).doesNotContain("com.product3.app");
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_APP_LOCK_APIS)
    public void testAppLockExemptPackages_incorrectElement() throws Exception {
        final String appLockExempt =
                "<config>\n"
                        + "    <app-lock-exempt package=\"com.product1.app\"/>\n"
                        // Misspelled tag
                        + "    <app-lock-exempted package=\"com.product2.app\"/>\n"
                        // Misspelled attribute
                        + "    <app-lock-exempt pakage=\"com.product3.app\"/>\n"
                        + "    <app-lock-exempt />\n" // Missing attribute
                        + "</config>\n";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "app_lock_exempt.xml", appLockExempt);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getAppLockExemptPackages()).containsExactly("com.product1.app");
    }

    /**
     * Tests that readPermissions works correctly for the tag: {@code strict-signature-required}.
     * when the verified dexopt aconfig flag is enabled.
     */
    @Test
    @EnableFlags(android.content.pm.Flags.FLAG_VERIFIED_DEXOPT)
    public void readPermissions_StrictSignatureRequired_successful() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <require-strict-signature package=\"com.foo\""
                        + " verified-compilation-enabled=\"\"/>"
                        + "    <require-strict-signature package=\"com.bar\" />"
                        + "    <require-strict-signature package=\"com.baz\""
                        + " verified-compilation-enabled=\"true\"/>"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "signaturechecking.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);
        Set<String> expectedPackagesWithStrictSignatureCheck = Set.of("com.foo", "com.bar",
         "com.baz");
        Set<String> expectedPackagesWithSecureCompilation = Set.of("com.foo", "com.baz");
        assertThat(mSysConfig.getPreinstallPackagesWithStrictSignatureCheck())
                .isEqualTo(expectedPackagesWithStrictSignatureCheck);
        assertThat(mSysConfig.getPreinstallPackagesWithVerifiedCompilation())
                .isEqualTo(expectedPackagesWithSecureCompilation);
    }

    /**
     * Tests that when the verified dexopt aconfig flag is disabled then no packages will be
     * marked as supporting verified compilation.
     */
    @Test
    @DisableFlags(android.content.pm.Flags.FLAG_VERIFIED_DEXOPT)
    public void readPermissions_StrictSignatureRequired_flagDisabled() throws IOException {
        final String contents =
                "<config>\n"
                        + "    <require-strict-signature package=\"com.foo\""
                        + " verified-compilation-enabled=\"\"/>"
                        + "    <require-strict-signature package=\"com.bar\" />"
                        + "    <require-strict-signature package=\"com.baz\""
                        + " verified-compilation-enabled=\"true\"/>"
                        + "</config>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "signaturechecking.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);
        Set<String> expectedPackagesWithStrictSignatureCheck = Set.of("com.foo", "com.bar",
         "com.baz");
        // When FLAG_VERIFIED_DEXOPT is disabled, no packages should be added to the verified dexopt
        // list, regardless of the 'verified-compilation-enabled' attribute.
        Set<String> expectedPackagesWithSecureCompilation = Set.of();
        assertThat(mSysConfig.getPreinstallPackagesWithStrictSignatureCheck())
                .isEqualTo(expectedPackagesWithStrictSignatureCheck);
        assertThat(mSysConfig.getPreinstallPackagesWithVerifiedCompilation())
                .isEqualTo(expectedPackagesWithSecureCompilation);
    }

    @Test
    public void readPermissions_immutableBackgroundAndDataSaver() throws IOException {
        final String contents =
                "<permissions>\n"
                    + "    <immutable-background-and-data-saver package=\"com.android.package1\""
                    + " />\n"
                    + "    <immutable-background-and-data-saver package=\"com.android.package2\""
                    + " />\n"
                    + "</permissions>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "immutablesaver.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getImmutableBackgroundAndDataSaver())
                .containsExactly("com.android.package1", "com.android.package2");
    }

    @Test
    public void readPermissions_immutableBackgroundAndDataSaver_invalidTag() throws IOException {
        final String contents =
                "<permissions>\n"
                    + "    <immutable-background-and-data-saver-wrong"
                    + " package=\"com.android.package1\" />\n"
                    + "    <immutable-background-and-data-saver"
                    + " package-wrong=\"com.android.package2\" />\n"
                    + "    <immutable-background-and-data-saver package=\"com.android.package3\""
                    + " />\n"
                    + "</permissions>";
        final File folder = createTempSubfolder("folder");
        createTempFile(folder, "immutablesaver.xml", contents);

        readPermissions(folder, /* Grant all permission flags */ ~0);

        assertThat(mSysConfig.getImmutableBackgroundAndDataSaver())
                .containsExactly("com.android.package3");
    }

    private void parseSharedLibraries(String contents) throws IOException {
        File folder = createTempSubfolder("permissions_folder");
        createTempFile(folder, "permissions.xml", contents);
        readPermissions(folder, /* permissionFlag = ALLOW_LIBS */ 0x02);
    }

    /**
     * Create an {@link XmlPullParser} for {@code permissionFile} and begin parsing it until
     * reaching the root tag.
     */
    private XmlPullParser readXmlUntilStartTag(File permissionFile)
            throws IOException, XmlPullParserException {
        FileReader permReader = new FileReader(permissionFile);
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(permReader);
        int type;
        do {
            type = parser.next();
        } while (type != parser.START_TAG && type != parser.END_DOCUMENT);
        if (type != parser.START_TAG) {
            throw new XmlPullParserException("No start tag found");
        }
        return parser;
    }

    /**
     * Creates folderName/fileName in the mTemporaryFolder and fills it with the contents.
     *
     * @param folderName subdirectory of mTemporaryFolder to put the file, creating if needed
     * @return the folder
     */
    private File createTempSubfolder(String folderName)
            throws IOException {
        File folder = new File(mTemporaryFolder.getRoot(), folderName);
        folder.mkdirs();
        return folder;
    }

    /**
     * Creates folderName/fileName in the mTemporaryFolder and fills it with the contents.
     *
     * @param folder   pre-existing subdirectory of mTemporaryFolder to put the file
     * @param fileName name of the file (e.g. filename.xml) to create
     * @param contents contents to write to the file
     * @return the newly created file
     */
    private File createTempFile(File folder, String fileName, String contents)
            throws IOException {
        File file = new File(folder, fileName);
        BufferedWriter bw = new BufferedWriter(new FileWriter(file));
        bw.write(contents);
        bw.close();

        // Print to logcat for test debugging.
        Log.d(LOG_TAG, "Contents of file " + file.getAbsolutePath());
        Scanner input = new Scanner(file);
        while (input.hasNextLine()) {
            Log.d(LOG_TAG, input.nextLine());
        }

        return file;
    }

    private void assertFooIsOnlySharedLibrary() {
        assertThat(mSysConfig.getSharedLibraries().size()).isEqualTo(1);
        SystemConfig.SharedLibraryEntry entry = mSysConfig.getSharedLibraries().get("foo");
        assertThat(entry.name).isEqualTo("foo");
        assertThat(entry.filename).isEqualTo(mFooJar.toString());
    }
}
