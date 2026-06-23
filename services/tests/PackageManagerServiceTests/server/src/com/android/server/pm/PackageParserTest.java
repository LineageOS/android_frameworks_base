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

import static android.content.UriRelativeFilter.PATH;
import static android.content.UriRelativeFilter.QUERY;
import static android.content.UriRelativeFilter.FRAGMENT;
import static android.content.UriRelativeFilterGroup.ACTION_ALLOW;
import static android.content.UriRelativeFilterGroup.ACTION_BLOCK;
import static android.content.pm.ApplicationInfo.PRIVATE_FLAG_EXT_ALLOWLISTED_FOR_HIDDEN_APIS;
import static android.content.pm.PermissionInfo.NO_TARGET_SDK_VERSION;
import static android.os.PatternMatcher.PATTERN_ADVANCED_GLOB;
import static android.os.PatternMatcher.PATTERN_LITERAL;
import static android.os.PatternMatcher.PATTERN_PREFIX;
import static android.os.PatternMatcher.PATTERN_SIMPLE_GLOB;
import static android.os.PatternMatcher.PATTERN_SUFFIX;

import static com.android.internal.pm.permission.CompatibilityPermissionInfo.COMPAT_PERMS;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import static java.lang.Boolean.TRUE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.util.stream.Collectors.toList;

import android.annotation.NonNull;
import android.content.Context;
import android.content.IntentFilter;
import android.content.UriRelativeFilter;
import android.content.UriRelativeFilterGroup;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ConfigurationInfo;
import android.content.pm.FeatureGroupInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.Flags;
import android.content.pm.MemoryBudget;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager.Property;
import android.content.pm.PackageParser;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.content.pm.SignedPackage;
import android.content.pm.SigningDetails;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsDisabled;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArraySet;

import androidx.annotation.Nullable;
import androidx.test.InstrumentationRegistry;
import androidx.test.filters.MediumTest;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.pm.parsing.PackageParser2;
import com.android.internal.pm.parsing.PackageParserException;
import com.android.internal.pm.parsing.pkg.PackageImpl;
import com.android.internal.pm.parsing.pkg.ParsedPackage;
import com.android.internal.pm.permission.CompatibilityPermissionInfo;
import com.android.internal.pm.pkg.component.AconfigFlags;
import com.android.internal.pm.pkg.component.ParsedActivity;
import com.android.internal.pm.pkg.component.ParsedActivityImpl;
import com.android.internal.pm.pkg.component.ParsedAllowComponentAccessPolicy;
import com.android.internal.pm.pkg.component.ParsedApexSystemService;
import com.android.internal.pm.pkg.component.ParsedComponent;
import com.android.internal.pm.pkg.component.ParsedInstrumentation;
import com.android.internal.pm.pkg.component.ParsedInstrumentationImpl;
import com.android.internal.pm.pkg.component.ParsedIntentInfo;
import com.android.internal.pm.pkg.component.ParsedIntentInfoImpl;
import com.android.internal.pm.pkg.component.ParsedPermission;
import com.android.internal.pm.pkg.component.ParsedPermissionGroup;
import com.android.internal.pm.pkg.component.ParsedPermissionGroupImpl;
import com.android.internal.pm.pkg.component.ParsedPermissionImpl;
import com.android.internal.pm.pkg.component.ParsedPermissionUtils;
import com.android.internal.pm.pkg.component.ParsedProcess;
import com.android.internal.pm.pkg.component.ParsedProvider;
import com.android.internal.pm.pkg.component.ParsedProviderImpl;
import com.android.internal.pm.pkg.component.ParsedService;
import com.android.internal.pm.pkg.component.ParsedServiceImpl;
import com.android.internal.pm.pkg.component.ParsedUsesPermission;
import com.android.internal.pm.pkg.component.ParsedUsesPermissionImpl;
import com.android.internal.pm.pkg.parsing.ParsingPackage;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.HexDump;
import com.android.server.pm.parsing.PackageCacher;
import com.android.server.pm.parsing.PackageInfoUtils;
import com.android.server.pm.parsing.PackageParserUtils;
import com.android.server.pm.parsing.TestPackageParser2;
import com.android.server.pm.parsing.pkg.AndroidPackageUtils;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.pm.pkg.PackageUserStateInternal;

import com.google.android.collect.Sets;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Presubmit
@RunWith(AndroidJUnit4.class)
@MediumTest
public class PackageParserTest {
    // TODO(b/135203078): Update this test with all fields and validate equality. Initial change
    //  was just migrating to new interfaces. Consider adding actual equals() methods.

    @Rule
    public TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private File mTmpDir;
    private static final File FRAMEWORK = new File("/system/framework/framework-res.apk");
    private static final String TEST_APP1_APK = "PackageParserTestApp1.apk";
    private static final String TEST_APP2_APK = "PackageParserTestApp2.apk";
    private static final String TEST_APP3_APK = "PackageParserTestApp3.apk";
    private static final String TEST_APP4_APK = "PackageParserTestApp4.apk";
    private static final String TEST_APP5_APK = "PackageParserTestApp5.apk";
    private static final String TEST_APP6_APK = "PackageParserTestApp6.apk";
    private static final String TEST_APP7_APK = "PackageParserTestApp7.apk";
    private static final String TEST_APP8_APK = "PackageParserTestApp8.apk";
    private static final String TEST_APP9_APK = "PackageParserTestApp9.apk";
    private static final String TEST_APP10_APK = "PackageParserTestApp10.apk";
    private static final String TEST_APP_PCC_APK = "PackageParserTestPcc.apk";
    private static final String TEST_APP_PCC_AND_ISOLATED_SERVICE_APK =
            "PackageParserTestPccAndIsolatedService.apk";
    private static final String TEST_APP_ALLOW_ACCESS_APK =
            "PackageParserTestAllowComponentAccess.apk";
    private static final String TEST_APP_ALLOW_ACCESS_MULTI_CERT_APK =
            "PackageParserAppAllowComponentAccessMultiCert.apk";
    private static final String TEST_APP_BACKUP_AGENT_PROCESS_PCC_APK =
            "PackageParserTestBackupAgentProcessPcc.apk";
    private static final String TEST_APP_BACKUP_AGENT_PROCESS_PCC_NO_PCC_COMPONENTS_APK =
            "PackageParserTestBackupAgentProcessPccNoPccComponents.apk";
    private static final String TEST_APP_BACKUP_AGENT_PROCESS_MAIN_APK =
            "PackageParserTestBackupAgentProcessMain.apk";
    private static final String TEST_APP_BACKUP_AGENT_PROCESS_NOT_SPECIFIED_APK =
            "PackageParserTestBackupAgentProcessNotSpecified.apk";
    private static final String TEST_APP_MEMORY_BUDGET_APK =
            "PackageParserTestAppMemoryBudget.apk";
    private static final String TEST_APP_MEMORY_BUDGET_WITH_FEATURES_APK =
            "PackageParserTestAppMemoryBudgetWithFeatures.apk";
    private static final String TEST_APP_MEMORY_BUDGET_FUTURE_ATTRIBUTE_APK =
            "PackageParserTestAppMemoryBudgetFutureAttribute.apk";
    private static final String TEST_APP_MEMORY_BUDGET_NO_STATE_APK =
            "PackageParserTestAppMemoryBudgetNoState.apk";
    private static final String TEST_APP_MEMORY_BUDGET_INVALID_MAX_MB_APK =
            "PackageParserTestAppMemoryBudgetInvalidMaxMb.apk";
    private static final String TEST_APP_MEMORY_BUDGET_INVALID_ADDITIONAL_BYTES_APK =
            "PackageParserTestAppMemoryBudgetInvalidAdditionalBytes.apk";
    private static final String TEST_APP_MEMORY_BUDGET_INVALID_DENSITY_APK =
            "PackageParserTestAppMemoryBudgetInvalidAdditionalMbPerDensity.apk";
    private static final String TEST_APP_MEMORY_BUDGET_INVALID_FEATURE_APK =
            "PackageParserTestAppMemoryBudgetInvalidFeature.apk";
    private static final String TEST_APP_MEMORY_BUDGET_DUPLICATE_STATE_APK =
            "PackageParserTestAppMemoryBudgetDuplicateState.apk";
    private static final String TEST_APP_MEMORY_BUDGET_PER_PROCESS_APK =
            "PackageParserTestAppMemoryBudgetPerProcess.apk";
    private static final String TEST_APP_MEMORY_BUDGET_PER_PROCESS_DUPLICATE_STATE_APK =
            "PackageParserTestAppMemoryBudgetPerProcessDuplicateState.apk";
    private static final String TEST_APP_MEMORY_BUDGET_PER_PROCESS_INVALID_MAX_MB_APK =
            "PackageParserTestAppMemoryBudgetPerProcessInvalidMaxMb.apk";
    private static final String TEST_APP_MEMORY_BUDGET_PER_PROCESS_INVALID_ADDITIONAL_BYTES_APK =
            "PackageParserTestAppMemoryBudgetPerProcessInvalidAdditionalBytes.apk";
    private static final String TEST_APP_MEMORY_BUDGET_PER_PROCESS_INVALID_DENSITY_APK =
            "PackageParserTestAppMemoryBudgetPerProcessInvalidAdditionalMbPerDensity.apk";
    private static final String TEST_APP_MEMORY_BUDGET_PER_PROCESS_MISSING_PKG_BUDGET_APK =
            "PackageParserTestAppMemoryBudgetPerProcessMissingPkgBudget.apk";
    private static final String TEST_APP_MEMORY_BUDGET_PER_PROCESS_PKG_BUDGET_ORDERING_APK =
            "PackageParserTestAppMemoryBudgetPerProcessPkgBudgetOrdering.apk";
    private static final String PACKAGE_NAME = "com.android.servicestests.apps.packageparserapp";

    private static final String DUMMY_CERT_PRIMARY =
            "635e6f8c317c93f40d97ff40af0baccd32fd60f1abde2caf1b9c1f972195703b";
    private static final String DUMMY_CERT_ADDITIONAL_1 =
            "aabbaabbaabbaabbaabbaabbaabbaabbaabbaabbaabbaabbaabbaabbaabbaabb";
    private static final String DUMMY_CERT_ADDITIONAL_2 =
            "ccddccddccddccddccddccddccddccddccddccddccddccddccddccddccddccdd";


    @Before
    public void setUp() throws IOException {
        // Create a new temporary directory for each of our tests.
        mTmpDir = mTemporaryFolder.newFolder("PackageParserTest");
    }

    @Test
    public void testParse_noCache() throws Exception {
        CachePackageNameParser pp = new CachePackageNameParser(null);
        ParsedPackage pkg = pp.parsePackage(FRAMEWORK, 0 /* parseFlags */,
                false /* useCaches */);
        assertNotNull(pkg);

        pp.setCacheDir(mTmpDir);
        pkg = pp.parsePackage(FRAMEWORK, 0 /* parseFlags */,
                false /* useCaches */);
        assertNotNull(pkg);

        // Make sure that we always write out a cache entry for future reference,
        // whether or not we're asked to use caches.
        assertEquals(1, mTmpDir.list().length);
    }

    @Test
    public void testParse_withCache() throws Exception {
        CachePackageNameParser pp = new CachePackageNameParser(null);

        pp.setCacheDir(mTmpDir);
        // The first parse will write this package to the cache.
        pp.parsePackage(FRAMEWORK, 0 /* parseFlags */, true /* useCaches */);

        // Now attempt to parse the package again, should return the
        // cached result.
        ParsedPackage pkg = pp.parsePackage(FRAMEWORK, 0 /* parseFlags */,
                true /* useCaches */);
        assertEquals("cache_android", pkg.getPackageName());

        // Try again, with useCaches == false, shouldn't return the parsed
        // result.
        pkg = pp.parsePackage(FRAMEWORK, 0 /* parseFlags */, false /* useCaches */);
        assertEquals("android", pkg.getPackageName());

        // We haven't set a cache directory here : the parse should still succeed,
        // just not using the cached results.
        pp = new CachePackageNameParser(null);
        pkg = pp.parsePackage(FRAMEWORK, 0 /* parseFlags */, true /* useCaches */);
        assertEquals("android", pkg.getPackageName());

        pkg = pp.parsePackage(FRAMEWORK, 0 /* parseFlags */, false /* useCaches */);
        assertEquals("android", pkg.getPackageName());
    }

    @Test
    public void testParse_withCache_hiddenApiAllowlist() throws Exception {
        CachePackageNameParser pp = new CachePackageNameParser(null);

        pp.setCacheDir(mTmpDir);
        // The first parse will write this package to the cache.
        pp.parsePackage(FRAMEWORK, 0 /* parseFlags */, true /* useCaches */);

        // Now attempt to parse the package again, should return the
        // cached result.
        ParsedPackage pkg = pp.parsePackage(FRAMEWORK, 0 /* parseFlags */,
                true /* useCaches */);
        assertEquals("cache_android", pkg.getPackageName());

        // Create application info
        pkg.hideAsFinal();
        ApplicationInfo aInfo = PackageInfoUtils.generateApplicationInfo(pkg, 0,
                PackageUserStateInternal.DEFAULT, 0, mockPkgSetting(pkg));

        // verify ext flag for hidden APIs allowlist
        assertEquals(PRIVATE_FLAG_EXT_ALLOWLISTED_FOR_HIDDEN_APIS,
                aInfo.privateFlagsExt & PRIVATE_FLAG_EXT_ALLOWLISTED_FOR_HIDDEN_APIS);
    }

    @Test
    public void test_serializePackage() throws Exception {
        try (PackageParser2 pp = PackageParserUtils.forParsingFileWithDefaults()) {
            AndroidPackage pkg = pp.parsePackage(FRAMEWORK, 0 /* parseFlags */,
                    true /* useCaches */).hideAsFinal();

            Parcel p = Parcel.obtain();
            ((Parcelable) pkg).writeToParcel(p, 0 /* flags */);

            p.setDataPosition(0);
            ParsedPackage deserialized = new PackageImpl(p);

            assertPackagesEqual(pkg, deserialized);
        }
    }

    @Test
    @SmallTest
    @Presubmit
    public void test_roundTripKnownFields() throws Exception {
        ParsingPackage pkg = PackageImpl.forTesting("foo");
        setKnownFields(pkg);

        Parcel p = Parcel.obtain();
        ((Parcelable) pkg).writeToParcel(p, 0 /* flags */);

        p.setDataPosition(0);
        ParsedPackage deserialized = new PackageImpl(p);
        assertAllFieldsExist(deserialized);
        assertEquals(1, deserialized.getMemoryBudgets().size());
        MemoryBudget b = deserialized.getMemoryBudgets().get(0);
        assertEquals(100, b.getMaxMb());
        assertEquals(MemoryBudget.STATE_FOREGROUND, b.getState());
        assertEquals(10, b.getAdditionalBytesPerDisplayPixel());
    }

    @Test
    public void test_toApplicationInfo_copiesMaxMb() throws Exception {
        ParsingPackage pkg = PackageImpl.forTesting("foo");
        pkg.addMemoryBudget(new MemoryBudget(100, MemoryBudget.STATE_FOREGROUND, 10, 4));
        assertEquals(1, pkg.getMemoryBudgets().size());
        AndroidPackage androidPackage = pkg.hideAsParsed().hideAsFinal();
        ApplicationInfo aInfo = PackageInfoUtils.generateApplicationInfo(androidPackage, 0,
                PackageUserStateInternal.DEFAULT, 0, mockPkgSetting(androidPackage));
        assertNotNull(aInfo);
        assertEquals(1, aInfo.memoryBudgets.size());
        MemoryBudget b = aInfo.memoryBudgets.get(0);
        assertEquals(100, b.getMaxMb());
        assertEquals(MemoryBudget.STATE_FOREGROUND, b.getState());
        assertEquals(10, b.getAdditionalBytesPerDisplayPixel());
    }

    @Test
    public void test_stringInterning() throws Exception {
        ParsingPackage pkg = PackageImpl.forTesting("foo");
        setKnownFields(pkg);

        Parcel p = Parcel.obtain();
        ((Parcelable) pkg.hideAsParsed().hideAsFinal()).writeToParcel(p, 0 /* flags */);

        p.setDataPosition(0);
        AndroidPackage deserialized = new PackageImpl(p);

        p.setDataPosition(0);
        AndroidPackage deserialized2 = new PackageImpl(p);

        assertSame(deserialized.getPackageName(), deserialized2.getPackageName());
        assertSame(deserialized.getPermission(),
                deserialized2.getPermission());

        List<String> protectedBroadcastsOne = new ArrayList<>(1);
        protectedBroadcastsOne.addAll(deserialized.getProtectedBroadcasts());

        List<String> protectedBroadcastsTwo = new ArrayList<>(1);
        protectedBroadcastsTwo.addAll(deserialized2.getProtectedBroadcasts());

        assertSame(protectedBroadcastsOne.get(0), protectedBroadcastsTwo.get(0));

        assertSame(deserialized.getUsesLibraries().get(0),
                deserialized2.getUsesLibraries().get(0));
        assertSame(deserialized.getUsesOptionalLibraries().get(0),
                deserialized2.getUsesOptionalLibraries().get(0));
        assertSame(deserialized.getVersionName(), deserialized2.getVersionName());
        assertSame(deserialized.getSharedUserId(), deserialized2.getSharedUserId());
    }

    private File extractFile(String filename) throws Exception {
        final Context context = InstrumentationRegistry.getTargetContext();
        final File tmpFile = File.createTempFile(filename, ".apk");
        try (InputStream inputStream = context.getAssets().openNonAsset(filename)) {
            Files.copy(inputStream, tmpFile.toPath(), REPLACE_EXISTING);
        }
        return tmpFile;
    }

    /**
     * Extracts the asset file to $mTmpDir/$dirname/$filename.
     */
    private File extractFile(String filename, String dirname) throws Exception {
        final Context context = InstrumentationRegistry.getTargetContext();
        File dir = new File(mTmpDir, dirname);
        dir.mkdir();
        final File tmpFile = new File(dir, filename);
        try (InputStream inputStream = context.getAssets().openNonAsset(filename)) {
            Files.copy(inputStream, tmpFile.toPath(), REPLACE_EXISTING);
        }
        return tmpFile;
    }

    /**
     * Tests the path of cached ParsedPackage.
     */
    @Test
    public void testCache_SameFileName() throws Exception {
        // Prepare 2 package files with the same name but different paths
        TestPackageParser2 parser = new TestPackageParser2(mTmpDir);
        final File f1 = extractFile(TEST_APP1_APK, "dir1");
        final File f2 = extractFile(TEST_APP1_APK, "dir2");
        // Sleep for a while so that the cache file will be newer and valid
        Thread.sleep(1000);
        ParsedPackage pr1 = parser.parsePackage(f1, 0, true);
        ParsedPackage pr2 = parser.parsePackage(f2, 0, true);
        // Check the path of cached ParsedPackage
        assertThat(pr1.getPath()).isEqualTo(f1.getAbsolutePath());
        assertThat(pr2.getPath()).isEqualTo(f2.getAbsolutePath());
    }

    /**
     * Tests AndroidManifest.xml with no android:isolatedSplits attribute.
     */
    @Test
    public void testParseIsolatedSplitsDefault() throws Exception {
        final File testFile = extractFile(TEST_APP1_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertFalse("isolatedSplits", pkg.isIsolatedSplitLoading());
        } finally {
            testFile.delete();
        }
    }

    /**
     * Tests AndroidManifest.xml with an android:isolatedSplits attribute set to a constant.
     */
    @Test
    public void testParseIsolatedSplitsConstant() throws Exception {
        final File testFile = extractFile(TEST_APP2_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertTrue("isolatedSplits", pkg.isIsolatedSplitLoading());
        } finally {
            testFile.delete();
        }
    }

    /**
     * Tests AndroidManifest.xml with an android:isolatedSplits attribute set to a resource.
     */
    @Test
    public void testParseIsolatedSplitsResource() throws Exception {
        final File testFile = extractFile(TEST_APP3_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertTrue("isolatedSplits", pkg.isIsolatedSplitLoading());
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testParseActivityRequiredDisplayCategoryValid() throws Exception {
        final File testFile = extractFile(TEST_APP4_APK);
        String actualDisplayCategory = null;
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final List<ParsedActivity> activities = pkg.getActivities();
            for (ParsedActivity activity : activities) {
                if ((PACKAGE_NAME + ".MyActivity").equals(activity.getName())) {
                    actualDisplayCategory = activity.getRequiredDisplayCategory();
                }
            }
        } finally {
            testFile.delete();
        }
        assertEquals("automotive", actualDisplayCategory);
    }

    @Test
    public void testParseActivityRequiredDisplayCategoryInvalid() throws Exception {
        final File testFile = extractFile(TEST_APP6_APK);
        String actualDisplayCategory = null;
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final List<ParsedActivity> activities = pkg.getActivities();
            for (ParsedActivity activity : activities) {
                if ((PACKAGE_NAME + ".MyActivity").equals(activity.getName())) {
                    actualDisplayCategory = activity.getRequiredDisplayCategory();
                }
            }
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains(
                    "requiredDisplayCategory attribute can only consist"
                            + " of alphanumeric characters, '_', and '.'");
        } finally {
            testFile.delete();
        }
        assertNotEquals("$automotive", actualDisplayCategory);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RELATIVE_REFERENCE_INTENT_FILTERS)
    public void testParseUriRelativeFilterGroups() throws Exception {
        final File testFile = extractFile(TEST_APP7_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final List<ParsedActivity> activities = pkg.getActivities();
            final List<ParsedIntentInfo> intents = activities.get(0).getIntents();
            final IntentFilter intentFilter = intents.get(0).getIntentFilter();
            assertEquals(7, intentFilter.countUriRelativeFilterGroups());

            UriRelativeFilterGroup group = intentFilter.getUriRelativeFilterGroup(0);
            Collection<UriRelativeFilter> filters = group.getUriRelativeFilters();
            assertEquals(ACTION_BLOCK, group.getAction());
            assertEquals(3, filters.size());
            assertTrue(filters.contains(new UriRelativeFilter(PATH, PATTERN_PREFIX, "/gizmos")));
            assertTrue(filters.contains(new UriRelativeFilter(QUERY, PATTERN_SIMPLE_GLOB,
                    ".*query=string.*")));
            assertTrue(filters.contains(new UriRelativeFilter(FRAGMENT, PATTERN_LITERAL,
                    "fragment")));

            group = intentFilter.getUriRelativeFilterGroup(1);
            filters = group.getUriRelativeFilters();
            assertEquals(ACTION_ALLOW, group.getAction());
            assertEquals(2, filters.size());
            assertTrue(filters.contains(new UriRelativeFilter(QUERY, PATTERN_LITERAL,
                    "query=string")));
            assertTrue(filters.contains(new UriRelativeFilter(FRAGMENT, PATTERN_SUFFIX,
                    "fragment")));

            group = intentFilter.getUriRelativeFilterGroup(2);
            filters = group.getUriRelativeFilters();
            assertEquals(ACTION_ALLOW, group.getAction());
            assertTrue(filters.contains(new UriRelativeFilter(PATH, PATTERN_LITERAL, "/gizmos")));
            assertTrue(filters.contains(new UriRelativeFilter(QUERY, PATTERN_LITERAL,
                    ".*query=string.*")));
            assertTrue(filters.contains(new UriRelativeFilter(FRAGMENT, PATTERN_LITERAL,
                    "fragment")));

            group = intentFilter.getUriRelativeFilterGroup(3);
            filters = group.getUriRelativeFilters();
            assertEquals(ACTION_ALLOW, group.getAction());
            assertTrue(filters.contains(new UriRelativeFilter(PATH, PATTERN_PREFIX, "/gizmos")));
            assertTrue(filters.contains(new UriRelativeFilter(QUERY, PATTERN_PREFIX,
                    ".*query=string.*")));
            assertTrue(filters.contains(new UriRelativeFilter(FRAGMENT, PATTERN_PREFIX,
                    "fragment")));

            group = intentFilter.getUriRelativeFilterGroup(4);
            filters = group.getUriRelativeFilters();
            assertEquals(ACTION_ALLOW, group.getAction());
            assertTrue(filters.contains(new UriRelativeFilter(PATH, PATTERN_SIMPLE_GLOB,
                    "/gizmos")));
            assertTrue(filters.contains(new UriRelativeFilter(QUERY, PATTERN_SIMPLE_GLOB,
                    ".*query=string.*")));
            assertTrue(filters.contains(new UriRelativeFilter(FRAGMENT, PATTERN_SIMPLE_GLOB,
                    "fragment")));

            group = intentFilter.getUriRelativeFilterGroup(5);
            filters = group.getUriRelativeFilters();
            assertEquals(ACTION_ALLOW, group.getAction());
            assertTrue(filters.contains(new UriRelativeFilter(PATH, PATTERN_ADVANCED_GLOB,
                    "/gizmos")));
            assertTrue(filters.contains(new UriRelativeFilter(QUERY, PATTERN_ADVANCED_GLOB,
                    ".*query=string.*")));
            assertTrue(filters.contains(new UriRelativeFilter(FRAGMENT, PATTERN_ADVANCED_GLOB,
                    "fragment")));

            group = intentFilter.getUriRelativeFilterGroup(6);
            filters = group.getUriRelativeFilters();
            assertEquals(ACTION_ALLOW, group.getAction());
            assertTrue(filters.contains(new UriRelativeFilter(PATH, PATTERN_SUFFIX, "/gizmos")));
            assertTrue(filters.contains(new UriRelativeFilter(QUERY, PATTERN_SUFFIX,
                    ".*query=string.*")));
            assertTrue(filters.contains(new UriRelativeFilter(FRAGMENT, PATTERN_SUFFIX,
                    "fragment")));
        } finally {
            testFile.delete();
        }
    }

    private static final int PROPERTY_TYPE_BOOLEAN = 1;
    private static final int PROPERTY_TYPE_FLOAT = 2;
    private static final int PROPERTY_TYPE_INTEGER = 3;
    private static final int PROPERTY_TYPE_RESOURCE = 4;
    private static final int PROPERTY_TYPE_STRING = 5;
    public void assertProperty(Map<String, Property> properties, String propertyName,
            int propertyType, Object propertyValue) {
        assertTrue(properties.containsKey(propertyName));

        final Property testProperty = properties.get(propertyName);
        assertEquals(propertyType, testProperty.getType());

        if (propertyType == PROPERTY_TYPE_BOOLEAN) {
            assertTrue(testProperty.isBoolean());
            assertFalse(testProperty.isFloat());
            assertFalse(testProperty.isInteger());
            assertFalse(testProperty.isResourceId());
            assertFalse(testProperty.isString());

            // assert the property's type is set correctly
            final Boolean boolValue = (Boolean) propertyValue;
            if (boolValue.booleanValue()) {
                assertTrue(testProperty.getBoolean());
            } else {
                assertFalse(testProperty.getBoolean());
            }
            // assert the other values have an appropriate default
            assertEquals(0.0f, testProperty.getFloat(), 0.0f);
            assertEquals(0, testProperty.getInteger());
            assertEquals(0, testProperty.getResourceId());
            assertEquals(null, testProperty.getString());
        } else if (propertyType == PROPERTY_TYPE_FLOAT) {
            assertFalse(testProperty.isBoolean());
            assertTrue(testProperty.isFloat());
            assertFalse(testProperty.isInteger());
            assertFalse(testProperty.isResourceId());
            assertFalse(testProperty.isString());

            // assert the property's type is set correctly
            final Float floatValue = (Float) propertyValue;
            assertEquals(floatValue.floatValue(), testProperty.getFloat(), 0.0f);
            // assert the other values have an appropriate default
            assertFalse(testProperty.getBoolean());
            assertEquals(0, testProperty.getInteger());
            assertEquals(0, testProperty.getResourceId());
            assertEquals(null, testProperty.getString());
        } else if (propertyType == PROPERTY_TYPE_INTEGER) {
            assertFalse(testProperty.isBoolean());
            assertFalse(testProperty.isFloat());
            assertTrue(testProperty.isInteger());
            assertFalse(testProperty.isResourceId());
            assertFalse(testProperty.isString());

            // assert the property's type is set correctly
            final Integer integerValue = (Integer) propertyValue;
            assertEquals(integerValue.intValue(), testProperty.getInteger());
            // assert the other values have an appropriate default
            assertFalse(testProperty.getBoolean());
            assertEquals(0.0f, testProperty.getFloat(), 0.0f);
            assertEquals(0, testProperty.getResourceId());
            assertEquals(null, testProperty.getString());
        } else if (propertyType == PROPERTY_TYPE_RESOURCE) {
            assertFalse(testProperty.isBoolean());
            assertFalse(testProperty.isFloat());
            assertFalse(testProperty.isInteger());
            assertTrue(testProperty.isResourceId());
            assertFalse(testProperty.isString());

            // assert the property's type is set correctly
            final Integer resourceValue = (Integer) propertyValue;
            assertEquals(resourceValue.intValue(), testProperty.getResourceId());
            // assert the other values have an appropriate default
            assertFalse(testProperty.getBoolean());
            assertEquals(0.0f, testProperty.getFloat(), 0.0f);
            assertEquals(0, testProperty.getInteger());
            assertEquals(null, testProperty.getString());
        } else if (propertyType == PROPERTY_TYPE_STRING) {
            assertFalse(testProperty.isBoolean());
            assertFalse(testProperty.isFloat());
            assertFalse(testProperty.isInteger());
            assertFalse(testProperty.isResourceId());
            assertTrue(testProperty.isString());

            // assert the property's type is set correctly
            final String stringValue = (String) propertyValue;
            assertEquals(stringValue, testProperty.getString());
            // assert the other values have an appropriate default
            assertFalse(testProperty.getBoolean());
            assertEquals(0.0f, testProperty.getFloat(), 0.0f);
            assertEquals(0, testProperty.getInteger());
            assertEquals(0, testProperty.getResourceId());
        } else {
            fail("Unknown property type");
        }
    }

    @Test
    public void testParseApplicationProperties() throws Exception {
        final File testFile = extractFile(TEST_APP4_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final Map<String, Property> properties = pkg.getProperties();
            assertEquals(10, properties.size());
            assertProperty(properties,
                    "android.cts.PROPERTY_RESOURCE_XML", PROPERTY_TYPE_RESOURCE, 0x7f060000);
            assertProperty(properties,
                    "android.cts.PROPERTY_RESOURCE_INTEGER", PROPERTY_TYPE_RESOURCE, 0x7f040000);
            assertProperty(properties,
                    "android.cts.PROPERTY_BOOLEAN", PROPERTY_TYPE_BOOLEAN, TRUE);
            assertProperty(properties,
                    "android.cts.PROPERTY_BOOLEAN_VIA_RESOURCE", PROPERTY_TYPE_BOOLEAN, TRUE);
            assertProperty(properties,
                    "android.cts.PROPERTY_FLOAT", PROPERTY_TYPE_FLOAT, 3.14f);
            assertProperty(properties,
                    "android.cts.PROPERTY_FLOAT_VIA_RESOURCE", PROPERTY_TYPE_FLOAT, 2.718f);
            assertProperty(properties,
                    "android.cts.PROPERTY_INTEGER", PROPERTY_TYPE_INTEGER, 42);
            assertProperty(properties,
                    "android.cts.PROPERTY_INTEGER_VIA_RESOURCE", PROPERTY_TYPE_INTEGER, 123);
            assertProperty(properties,
                    "android.cts.PROPERTY_STRING", PROPERTY_TYPE_STRING, "koala");
            assertProperty(properties,
                    "android.cts.PROPERTY_STRING_VIA_RESOURCE", PROPERTY_TYPE_STRING, "giraffe");
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testParseActivityProperties() throws Exception {
        final File testFile = extractFile(TEST_APP4_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final List<ParsedActivity> activities = pkg.getActivities();
            for (ParsedActivity activity : activities) {
                final Map<String, Property> properties = activity.getProperties();
                if ((PACKAGE_NAME + ".MyActivityAlias").equals(activity.getName())) {
                    assertEquals(2, properties.size());
                    assertProperty(properties,
                            "android.cts.PROPERTY_ACTIVITY_ALIAS", PROPERTY_TYPE_INTEGER, 123);
                    assertProperty(properties,
                            "android.cts.PROPERTY_COMPONENT", PROPERTY_TYPE_INTEGER, 123);
                } else if ((PACKAGE_NAME + ".MyActivity").equals(activity.getName())) {
                    assertEquals(3, properties.size());
                    assertProperty(properties,
                            "android.cts.PROPERTY_ACTIVITY", PROPERTY_TYPE_INTEGER, 123);
                    assertProperty(properties,
                            "android.cts.PROPERTY_COMPONENT", PROPERTY_TYPE_INTEGER, 123);
                    assertProperty(properties,
                            "android.cts.PROPERTY_STRING", PROPERTY_TYPE_STRING, "koala activity");
                } else if ("android.app.AppDetailsActivity".equals(activity.getName())) {
                    // ignore default added activity
                } else {
                    fail("Found unknown activity; name = " + activity.getName());
                }
            }
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testParseProviderProperties() throws Exception {
        final File testFile = extractFile(TEST_APP4_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final List<ParsedProvider> providers = pkg.getProviders();
            for (ParsedProvider provider : providers) {
                final Map<String, Property> properties = provider.getProperties();
                if ((PACKAGE_NAME + ".MyProvider").equals(provider.getName())) {
                    assertEquals(1, properties.size());
                    assertProperty(properties,
                            "android.cts.PROPERTY_PROVIDER", PROPERTY_TYPE_INTEGER, 123);
                } else {
                    fail("Found unknown provider; name = " + provider.getName());
                }
            }
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testParseReceiverProperties() throws Exception {
        final File testFile = extractFile(TEST_APP4_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final List<ParsedActivity> receivers = pkg.getReceivers();
            for (ParsedActivity receiver : receivers) {
                final Map<String, Property> properties = receiver.getProperties();
                if ((PACKAGE_NAME + ".MyReceiver").equals(receiver.getName())) {
                    assertEquals(2, properties.size());
                    assertProperty(properties,
                            "android.cts.PROPERTY_RECEIVER", PROPERTY_TYPE_INTEGER, 123);
                    assertProperty(properties,
                            "android.cts.PROPERTY_STRING", PROPERTY_TYPE_STRING, "koala receiver");
                } else {
                    fail("Found unknown receiver; name = " + receiver.getName());
                }
            }
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testParseServiceProperties() throws Exception {
        final File testFile = extractFile(TEST_APP4_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final List<ParsedService> services = pkg.getServices();
            for (ParsedService service : services) {
                final Map<String, Property> properties = service.getProperties();
                if ((PACKAGE_NAME + ".MyService").equals(service.getName())) {
                    assertEquals(2, properties.size());
                    assertProperty(properties,
                            "android.cts.PROPERTY_SERVICE", PROPERTY_TYPE_INTEGER, 123);
                    assertProperty(properties,
                            "android.cts.PROPERTY_COMPONENT", PROPERTY_TYPE_RESOURCE, 0x7f040000);
                } else {
                    fail("Found unknown service; name = " + service.getName());
                }
            }
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testParseApexSystemService() throws Exception {
        final File testFile = extractFile(TEST_APP4_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final List<ParsedApexSystemService> systemServices = pkg.getApexSystemServices();
            for (ParsedApexSystemService systemService: systemServices) {
                assertEquals(PACKAGE_NAME + ".SystemService", systemService.getName());
                assertEquals("service-test.jar", systemService.getJarPath());
                assertEquals("30", systemService.getMinSdkVersion());
                assertEquals("31", systemService.getMaxSdkVersion());
            }
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudget() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertEquals(2, pkg.getMemoryBudgets().size());

            MemoryBudget b1 = pkg.getMemoryBudgets().get(0);
            assertEquals(100, b1.getMaxMb());
            assertEquals(MemoryBudget.STATE_PERCEPTIBLE, b1.getState());
            assertEquals(10, b1.getAdditionalBytesPerDisplayPixel());
            assertEquals(2, b1.getAdditionalMbPerDensity());
            assertEquals("android.hardware.type.automotive", b1.getFeature());

            MemoryBudget b2 = pkg.getMemoryBudgets().get(1);
            assertEquals(200, b2.getMaxMb());
            assertEquals(MemoryBudget.STATE_BACKGROUND, b2.getState());
            assertEquals(20, b2.getAdditionalBytesPerDisplayPixel());
            assertEquals(3, b2.getAdditionalMbPerDensity());
            assertEquals("", b2.getFeature());
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetWithFeatures() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_WITH_FEATURES_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertEquals(4, pkg.getMemoryBudgets().size());

            MemoryBudget b1 = pkg.getMemoryBudgets().get(0);
            assertEquals(200, b1.getMaxMb());
            assertEquals(MemoryBudget.STATE_PERCEPTIBLE, b1.getState());
            assertEquals(10, b1.getAdditionalBytesPerDisplayPixel());
            assertEquals(4, b1.getAdditionalMbPerDensity());
            assertEquals("", b1.getFeature());

            MemoryBudget b2 = pkg.getMemoryBudgets().get(1);
            assertEquals(100, b2.getMaxMb());
            assertEquals(MemoryBudget.STATE_PERCEPTIBLE, b2.getState());
            assertEquals(8, b2.getAdditionalBytesPerDisplayPixel());
            assertEquals(3, b2.getAdditionalMbPerDensity());
            assertEquals("android.hardware.type.automotive", b2.getFeature());

            MemoryBudget b3 = pkg.getMemoryBudgets().get(2);
            assertEquals(50, b3.getMaxMb());
            assertEquals(MemoryBudget.STATE_PERCEPTIBLE, b3.getState());
            assertEquals(6, b3.getAdditionalBytesPerDisplayPixel());
            assertEquals(2, b3.getAdditionalMbPerDensity());
            assertEquals("android.software.leanback", b3.getFeature());

            MemoryBudget b4 = pkg.getMemoryBudgets().get(3);
            assertEquals(25, b4.getMaxMb());
            assertEquals(MemoryBudget.STATE_PERCEPTIBLE, b4.getState());
            assertEquals(4, b4.getAdditionalBytesPerDisplayPixel());
            assertEquals(1, b4.getAdditionalMbPerDensity());
            assertEquals("android.hardware.type.watch", b4.getFeature());
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetFutureAttribute() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_FUTURE_ATTRIBUTE_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            // The test manifest contains:
            // 1. A baseline budget of 200MB for BACKGROUND state.
            // 2. A "future" budget of 100MB for BACKGROUND state using an unknown attribute
            //    (android:enabled).
            //
            // We expect the second budget (with the unknown attribute) to be ignored entirely.
            // If it were not ignored, it would override the baseline budget due to the "last seen
            // wins" rule for the same state, resulting in a single budget of 100MB.
            // Since it should be ignored, we expect to find only the baseline budget (200MB).
            assertEquals(1, pkg.getMemoryBudgets().size());

            MemoryBudget b = pkg.getMemoryBudgets().get(0);
            assertEquals(200, b.getMaxMb());
            assertEquals(MemoryBudget.STATE_BACKGROUND, b.getState());
            assertEquals("", b.getFeature());
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetNoState() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_NO_STATE_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertEquals(1, pkg.getMemoryBudgets().size());
            MemoryBudget b = pkg.getMemoryBudgets().get(0);
            assertEquals(100, b.getMaxMb());
            assertEquals(MemoryBudget.STATE_FOREGROUND, b.getState()); // Default
            assertEquals(0, b.getAdditionalBytesPerDisplayPixel()); // Default
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetInvalidMaxMb() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_INVALID_MAX_MB_APK);
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Parsing should have failed for non-positive maxMb");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("maxMb must be a positive integer, got: 0");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetInvalidAdditionalBytes() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_INVALID_ADDITIONAL_BYTES_APK);
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Parsing should have failed for negative additionalBytesPerDisplayPixel");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("additionalBytesPerDisplayPixel must be a "
                    + "non-negative integer, got: -5");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetInvalidAdditionalMbPerDensity() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_INVALID_DENSITY_APK);
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Parsing should have failed for negative additionalMbPerDensity");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("additionalMbPerDensity must be a "
                    + "non-negative integer, got: -5");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetInvalidFeature() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_INVALID_FEATURE_APK);
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Parsing should have failed for an invalid feature");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("feature must be in the set of");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetDuplicateState() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_DUPLICATE_STATE_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg.getMemoryBudgets()).hasSize(1);
            MemoryBudget budget = pkg.getMemoryBudgets().get(0);
            assertThat(budget.getState()).isEqualTo(MemoryBudget.STATE_FOREGROUND);
            assertThat(budget.getMaxMb()).isEqualTo(200);
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetPerProcess() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_PER_PROCESS_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);

            Map<String, ParsedProcess> procs = pkg.getProcesses();
            assertEquals(1, procs.size());

            MemoryBudget b = procs.values().iterator().next().getMemoryBudgets().get(0);
            assertEquals(50, b.getMaxMb());
            assertEquals(MemoryBudget.STATE_BACKGROUND, b.getState());
            assertEquals(10, b.getAdditionalBytesPerDisplayPixel());
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetPerProcessDuplicateState() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_PER_PROCESS_DUPLICATE_STATE_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);

            Map<String, ParsedProcess> procs = pkg.getProcesses();
            assertEquals(1, procs.size());

            List<MemoryBudget> budgets = procs.values().iterator().next().getMemoryBudgets();
            // We expect the duplicate state budget to be overridden, leaving only 1 budget.
            assertEquals(1, budgets.size());

            MemoryBudget b = budgets.get(0);
            assertEquals(200, b.getMaxMb()); // Last one wins (200MB)
            assertEquals(MemoryBudget.STATE_FOREGROUND, b.getState());
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetPerProcessInvalidMaxMb() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_PER_PROCESS_INVALID_MAX_MB_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Parsing should have failed for non-positive maxMb");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("maxMb must be a positive integer, got: 0");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetPerProcessInvalidAdditionalBytes() throws Exception {
        final File testFile =
                extractFile(TEST_APP_MEMORY_BUDGET_PER_PROCESS_INVALID_ADDITIONAL_BYTES_APK);
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Parsing should have failed for negative additionalBytesPerDisplayPixel");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("additionalBytesPerDisplayPixel must be a "
                    + "non-negative integer, got: -5");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetPerProcessInvalidAdditionalMbPerDensity() throws Exception {
        final File testFile =
                extractFile(TEST_APP_MEMORY_BUDGET_PER_PROCESS_INVALID_DENSITY_APK);
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Parsing should have failed for negative additionalMbPerDensity");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("additionalMbPerDensity must be a "
                    + "non-negative integer, got: -5");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetPerProcessMissingPkgBudget() throws Exception {
        final File testFile =
                extractFile(TEST_APP_MEMORY_BUDGET_PER_PROCESS_MISSING_PKG_BUDGET_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            // No package-level budgets.
            assertEquals(0, pkg.getMemoryBudgets().size());

            Map<String, ParsedProcess> procs = pkg.getProcesses();
            assertEquals(1, procs.size());
            MemoryBudget b = procs.values().iterator().next().getMemoryBudgets().get(0);
            assertEquals(50, b.getMaxMb());
            assertEquals(MemoryBudget.STATE_BACKGROUND, b.getState());
            assertEquals(10, b.getAdditionalBytesPerDisplayPixel());
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudgetPerProcessPkgBudgetOrdering() throws Exception {
        final File testFile =
                extractFile(TEST_APP_MEMORY_BUDGET_PER_PROCESS_PKG_BUDGET_ORDERING_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);

            Map<String, ParsedProcess> procs = pkg.getProcesses();
            assertEquals(1, procs.size());

            MemoryBudget b = procs.values().iterator().next().getMemoryBudgets().get(0);
            assertEquals(50, b.getMaxMb());
            assertEquals(MemoryBudget.STATE_BACKGROUND, b.getState());
            assertEquals(10, b.getAdditionalBytesPerDisplayPixel());
        } finally {
            testFile.delete();
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_MEMORY_BUDGET_MANIFEST)
    public void testParseMemoryBudget_flagDisabled() throws Exception {
        final File testFile = extractFile(TEST_APP_MEMORY_BUDGET_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertTrue(pkg.getMemoryBudgets().isEmpty());
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testAddBudgetLimit() {
        List<MemoryBudget> list = new ArrayList<>();
        for (int i = 0; i < MemoryBudget.MAX_BUDGETS; i++) {
            MemoryBudget.addBudget(list, new MemoryBudget(
                    100, MemoryBudget.STATE_FOREGROUND, 0, 4, "feature_" + i));
        }
        assertEquals(MemoryBudget.MAX_BUDGETS, list.size());

        try {
            MemoryBudget.addBudget(list, new MemoryBudget(
                    100, MemoryBudget.STATE_FOREGROUND, 0, 4,
                    "feature_" + MemoryBudget.MAX_BUDGETS));
            fail("Should have thrown IllegalArgumentException for exceeding "
                    + MemoryBudget.MAX_BUDGETS + " budgets");
        } catch (IllegalArgumentException e) {
            assertThat(e.getMessage()).contains("Too many memory budgets");
        }

        // Duplicate should override and not increase size
        MemoryBudget.addBudget(list, new MemoryBudget(
                200, MemoryBudget.STATE_FOREGROUND, 0, 4, "feature_0"));
        assertEquals(MemoryBudget.MAX_BUDGETS, list.size());
        assertTrue(list.stream().anyMatch(
                b -> b.getMaxMb() == 200 && "feature_0".equals(b.getFeature())));
    }

    @Test
    public void testParseModernPackageHasNoCompatPermissions() throws Exception {
        final File testFile = extractFile(TEST_APP1_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2()
                    .parsePackage(testFile, 0 /*flags*/, false /*useCaches*/);
            final List<String> compatPermissions =
                    Arrays.stream(COMPAT_PERMS).map(CompatibilityPermissionInfo::getName)
                            .collect(toList());
            assertWithMessage(
                    "Compatibility permissions shouldn't be added into uses permissions.")
                    .that(pkg.getUsesPermissionMapping().values().stream()
                            .map(ParsedUsesPermission::getName).collect(toList()))
                    .containsNoneIn(compatPermissions);
            assertWithMessage(
                    "Compatibility permissions shouldn't be added into requested permissions.")
                    .that(pkg.getRequestedPermissions()).containsNoneIn(compatPermissions);
            assertWithMessage(
                    "Compatibility permissions shouldn't be added into implicit permissions.")
                    .that(pkg.getImplicitPermissions()).containsNoneIn(compatPermissions);
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testParseLegacyPackageHasCompatPermissions() throws Exception {
        final File testFile = extractFile(TEST_APP5_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2()
                    .parsePackage(testFile, 0 /*flags*/, false /*useCaches*/);
            assertWithMessage(
                    "Compatibility permissions should be added into uses permissions.")
                    .that(Arrays.stream(COMPAT_PERMS).map(CompatibilityPermissionInfo::getName)
                            .allMatch(pkg.getUsesPermissionMapping().values().stream()
                                    .map(ParsedUsesPermission::getName)
                            .collect(toList())::contains))
                    .isTrue();
            assertWithMessage(
                    "Compatibility permissions should be added into requested permissions.")
                    .that(Arrays.stream(COMPAT_PERMS).map(CompatibilityPermissionInfo::getName)
                            .allMatch(pkg.getRequestedPermissions()::contains))
                    .isTrue();
            assertWithMessage(
                    "Compatibility permissions should be added into implicit permissions.")
                    .that(Arrays.stream(COMPAT_PERMS).map(CompatibilityPermissionInfo::getName)
                            .allMatch(pkg.getImplicitPermissions()::contains))
                    .isTrue();
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testNoComponentMetadataIsCoercedToNullForInfoObject() throws Exception {
        final File testFile = extractFile(TEST_APP4_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            var pkgSetting = mockPkgSetting(pkg);
            ApplicationInfo appInfo = PackageInfoUtils.generateApplicationInfo(pkg, 0,
                    PackageUserStateInternal.DEFAULT, 0, pkgSetting);
            for (ParsedActivity activity : pkg.getActivities()) {
                assertNotNull(activity.getMetaData());
                assertNull(PackageInfoUtils.generateActivityInfo(pkg, activity, 0,
                        PackageUserStateInternal.DEFAULT, appInfo, 0, pkgSetting)
                        .metaData);
            }
            for (ParsedProvider provider : pkg.getProviders()) {
                assertNotNull(provider.getMetaData());
                assertNull(PackageInfoUtils.generateProviderInfo(pkg, provider, 0,
                        PackageUserStateInternal.DEFAULT, appInfo, 0, pkgSetting)
                        .metaData);
            }
            for (ParsedActivity receiver : pkg.getReceivers()) {
                assertNotNull(receiver.getMetaData());
                assertNull(PackageInfoUtils.generateActivityInfo(pkg, receiver, 0,
                        PackageUserStateInternal.DEFAULT, appInfo, 0, pkgSetting)
                        .metaData);
            }
            for (ParsedService service : pkg.getServices()) {
                assertNotNull(service.getMetaData());
                assertNull(PackageInfoUtils.generateServiceInfo(pkg, service, 0,
                        PackageUserStateInternal.DEFAULT, appInfo, 0, pkgSetting)
                        .metaData);
            }
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.content.res.Flags.FLAG_MANIFEST_FLAGGING)
    @DisableFlags(android.content.res.Flags.FLAG_USE_NEW_ACONFIG_STORAGE)
    public void testParseWithFeatureFlagAttributes_oldStorage() throws Exception {
        final File testFile = extractFile(TEST_APP8_APK);
        try (PackageParser2 parser = new TestPackageParser2()) {
            Map<String, Boolean> flagValues = new HashMap<>();
            flagValues.put("my.flag1", true);
            flagValues.put("my.flag2", false);
            flagValues.put("my.flag3", false);
            flagValues.put("my.flag4", true);
            AconfigFlags.getInstance().addFlagValuesForTesting(flagValues);

            // The manifest has:
            //    <permission android:name="PERM1" android:featureFlag="my.flag1 " />
            //    <permission android:name="PERM2" android:featureFlag=" !my.flag2" />
            //    <permission android:name="PERM3" android:featureFlag="my.flag3" />
            //    <permission android:name="PERM4" android:featureFlag="!my.flag4" />
            //    <permission android:name="PERM5" android:featureFlag="unknown.flag" />
            // Therefore with the above flag values, only PERM1 and PERM2 should be present.

            final ParsedPackage pkg = parser.parsePackage(testFile, 0, false);
            List<String> permissionNames =
                    pkg.getPermissions().stream().map(ParsedComponent::getName).toList();
            assertThat(permissionNames).contains(PACKAGE_NAME + ".PERM1");
            assertThat(permissionNames).contains(PACKAGE_NAME + ".PERM2");
            assertThat(permissionNames).doesNotContain(PACKAGE_NAME + ".PERM3");
            assertThat(permissionNames).doesNotContain(PACKAGE_NAME + ".PERM4");
            assertThat(permissionNames).doesNotContain(PACKAGE_NAME + ".PERM5");

            var activities = pkg.getActivities().stream().map(ParsedActivity::getName).toList();
            assertThat(activities).contains(PACKAGE_NAME + ".TestActivity");
            assertThat(activities).doesNotContain(PACKAGE_NAME + ".TestActivity2");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.content.res.Flags.FLAG_MANIFEST_FLAGGING)
    @EnableFlags(android.content.res.Flags.FLAG_USE_NEW_ACONFIG_STORAGE)
    public void testParseWithFeatureFlagAttributes_newStorage() throws Exception {
        final File testFile = extractFile(TEST_APP8_APK);
        try (PackageParser2 parser = new TestPackageParser2()) {
            Map<String, Boolean> flagValues = new HashMap<>();
            flagValues.put("my.flag1", true);
            flagValues.put("my.flag2", false);
            flagValues.put("my.flag3", false);
            flagValues.put("my.flag4", true);
            AconfigFlags.getInstance().addFlagValuesForTesting(flagValues);

            // The manifest has:
            //    <permission android:name="PERM1" android:featureFlag="my.flag1 " />
            //    <permission android:name="PERM2" android:featureFlag=" !my.flag2" />
            //    <permission android:name="PERM3" android:featureFlag="my.flag3" />
            //    <permission android:name="PERM4" android:featureFlag="!my.flag4" />
            //    <permission android:name="PERM5" android:featureFlag="unknown.flag" />
            // Therefore with the above flag values, only PERM1 and PERM2 should be present.

            final ParsedPackage pkg = parser.parsePackage(testFile, 0, false);
            List<String> permissionNames =
                    pkg.getPermissions().stream().map(ParsedComponent::getName).toList();
            assertThat(permissionNames).contains(PACKAGE_NAME + ".PERM1");
            assertThat(permissionNames).contains(PACKAGE_NAME + ".PERM2");
            assertThat(permissionNames).doesNotContain(PACKAGE_NAME + ".PERM3");
            assertThat(permissionNames).doesNotContain(PACKAGE_NAME + ".PERM4");
            assertThat(permissionNames).doesNotContain(PACKAGE_NAME + ".PERM5");

            var activities = pkg.getActivities().stream().map(ParsedActivity::getName).toList();
            assertThat(activities).contains(PACKAGE_NAME + ".TestActivity");
            assertThat(activities).doesNotContain(PACKAGE_NAME + ".TestActivity2");
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testParseBackupProperties_noBackupAgent() throws Exception {
        final File testFile = extractFile(TEST_APP9_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            // Supported without backupAgent - checks they are the non-default
            assertTrue("restoreAnyVersion", pkg.isRestoreAnyVersion());
            assertFalse("killAfterRestore", pkg.isKillAfterRestoreAllowed());

            // Not supported without backupAgent - checks they are the default
            // (opposite of what is in the manifest)
            assertFalse("fullBackupOnly", pkg.isFullBackupOnly());
            assertFalse("backupInForeground", pkg.isBackupInForeground());
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testParseBackupProperties_withBackupAgent() throws Exception {
        final File testFile = extractFile(TEST_APP10_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            // Non-default values
            assertTrue("restoreAnyVersion", pkg.isRestoreAnyVersion());
            assertFalse("killAfterRestore", pkg.isKillAfterRestoreAllowed());
            assertTrue("fullBackupOnly", pkg.isFullBackupOnly());
            assertTrue("backupInForeground", pkg.isBackupInForeground());
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParsePrivateComputeComponents_FlagEnabled() throws Exception {
        final File testFile = extractFile(TEST_APP_PCC_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);

            // Check HAS_PCC_COMPONENTS flag
            assertTrue(pkg.hasPccComponents());

            // Check activities
            final List<ParsedActivity> activities = pkg.getActivities();
            assertThat(activities.stream().map(ParsedActivity::getName).collect(toList()))
                    .containsAtLeast(
                            PACKAGE_NAME + ".PccActivity",
                            PACKAGE_NAME + ".PccActivityAlias",
                            PACKAGE_NAME + ".PccActivityAliasToNormal",
                            PACKAGE_NAME + ".MyActivity",
                            PACKAGE_NAME + ".MyActivityAliasToPcc",
                            PACKAGE_NAME + ".MyActivityExplicitlyNotPcc",
                            PACKAGE_NAME + ".MyActivityAliasExplicitlyNotPcc",
                            "android.app.AppDetailsActivity");

            for (ParsedActivity activity : activities) {
                final String name = activity.getName();
                if (name.equals(PACKAGE_NAME + ".PccActivity")
                        || name.equals(PACKAGE_NAME + ".PccActivityAlias")
                        || name.equals(PACKAGE_NAME + ".PccActivityAliasToNormal")) {
                    assertWithMessage("Activity " + name + " should be in PCC sandbox")
                            .that(activity.getFlags() & ActivityInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isNotEqualTo(0);
                } else if (name.equals(PACKAGE_NAME + ".MyActivity")
                        || name.equals(PACKAGE_NAME + ".MyActivityAliasToPcc")
                        || name.equals(PACKAGE_NAME + ".MyActivityExplicitlyNotPcc")
                        || name.equals(PACKAGE_NAME + ".MyActivityAliasExplicitlyNotPcc")) {
                    assertWithMessage("Activity " + name + " should not be in PCC sandbox")
                            .that(activity.getFlags() & ActivityInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                }
            }

            // Check services
            final List<ParsedService> services = pkg.getServices();
            assertThat(services.stream().map(ParsedService::getName).collect(toList()))
                    .containsAtLeast(PACKAGE_NAME + ".PccService", PACKAGE_NAME + ".MyService",
                            PACKAGE_NAME + ".MyServiceExplicitlyNotPcc");
            for (ParsedService service : services) {
                final String name = service.getName();
                if (name.equals(PACKAGE_NAME + ".PccService")) {
                    assertWithMessage("Service " + name + " should be in PCC sandbox")
                            .that(service.getFlags() & ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isNotEqualTo(0);
                } else if (name.equals(PACKAGE_NAME + ".MyService")
                        || name.equals(PACKAGE_NAME + ".MyServiceExplicitlyNotPcc")) {
                    assertWithMessage("Service " + name + " should not be in PCC sandbox")
                            .that(service.getFlags() & ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                }
            }

            // Check receivers
            final List<ParsedActivity> receivers = pkg.getReceivers();
            assertThat(receivers.stream().map(ParsedActivity::getName).collect(toList()))
                    .containsAtLeast(PACKAGE_NAME + ".PccReceiver", PACKAGE_NAME + ".MyReceiver",
                            PACKAGE_NAME + ".MyReceiverExplicitlyNotPcc");
            for (ParsedActivity receiver : receivers) {
                final String name = receiver.getName();
                if (name.equals(PACKAGE_NAME + ".PccReceiver")) {
                    assertWithMessage("Receiver " + name + " should be in PCC sandbox")
                            .that(receiver.getFlags() & ActivityInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isNotEqualTo(0);
                } else if (name.equals(PACKAGE_NAME + ".MyReceiver")
                        || name.equals(PACKAGE_NAME + ".MyReceiverExplicitlyNotPcc")) {
                    assertWithMessage("Receiver " + name + " should not be in PCC sandbox")
                            .that(receiver.getFlags() & ActivityInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                }
            }

            // Check providers
            final List<ParsedProvider> providers = pkg.getProviders();
            assertThat(providers.stream().map(ParsedProvider::getName).collect(toList()))
                    .containsAtLeast(PACKAGE_NAME + ".PccProvider", PACKAGE_NAME + ".MyProvider",
                            PACKAGE_NAME + ".MyProviderExplicitlyNotPcc");
            for (ParsedProvider provider : providers) {
                final String name = provider.getName();
                if (name.equals(PACKAGE_NAME + ".PccProvider")) {
                    assertWithMessage("Provider " + name + " should be in PCC sandbox")
                            .that(provider.getFlags() & ProviderInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isNotEqualTo(0);
                } else if (name.equals(PACKAGE_NAME + ".MyProvider")
                        || name.equals(PACKAGE_NAME + ".MyProviderExplicitlyNotPcc")) {
                    assertWithMessage("Provider " + name + " should not be in PCC sandbox")
                            .that(provider.getFlags() & ProviderInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                }
            }
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsDisabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParsePrivateComputeComponents_FlagDisabled() throws Exception {
        final File testFile = extractFile(TEST_APP_PCC_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);

            // Check HAS_PCC_COMPONENTS flag
            assertFalse(pkg.hasPccComponents());

            // Check that PCC components are parsed but don't have FLAG_RUN_IN_PCC_SANDBOX set.
            // Check activities
            final List<ParsedActivity> activities = pkg.getActivities();
            assertThat(activities.stream().map(ParsedActivity::getName).collect(toList()))
                    .containsAtLeast(
                            PACKAGE_NAME + ".PccActivity",
                            PACKAGE_NAME + ".PccActivityAlias",
                            PACKAGE_NAME + ".PccActivityAliasToNormal",
                            PACKAGE_NAME + ".MyActivity",
                            PACKAGE_NAME + ".MyActivityAliasToPcc",
                            PACKAGE_NAME + ".MyActivityExplicitlyNotPcc",
                            PACKAGE_NAME + ".MyActivityAliasExplicitlyNotPcc",
                            "android.app.AppDetailsActivity");

            for (ParsedActivity activity : activities) {
                final String name = activity.getName();
                if (name.equals(PACKAGE_NAME + ".PccActivity")
                        || name.equals(PACKAGE_NAME + ".PccActivityAlias")
                        || name.equals(PACKAGE_NAME + ".PccActivityAliasToNormal")) {
                    assertWithMessage("Activity " + name + " should be in PCC sandbox")
                            .that(activity.getFlags() & ActivityInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                } else if (name.equals(PACKAGE_NAME + ".MyActivity")
                        || name.equals(PACKAGE_NAME + ".MyActivityAliasToPcc")
                        || name.equals(PACKAGE_NAME + ".MyActivityExplicitlyNotPcc")
                        || name.equals(PACKAGE_NAME + ".MyActivityAliasExplicitlyNotPcc")) {
                    assertWithMessage("Activity " + name + " should not be in PCC sandbox")
                            .that(activity.getFlags() & ActivityInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                }
            }

            // Check services
            final List<ParsedService> services = pkg.getServices();
            assertThat(services.stream().map(ParsedService::getName).collect(toList()))
                    .containsAtLeast(PACKAGE_NAME + ".PccService", PACKAGE_NAME + ".MyService",
                            PACKAGE_NAME + ".MyServiceExplicitlyNotPcc");
            for (ParsedService service : services) {
                final String name = service.getName();
                if (name.equals(PACKAGE_NAME + ".PccService")) {
                    assertWithMessage("Service " + name + " should be in PCC sandbox")
                            .that(service.getFlags() & ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                } else if (name.equals(PACKAGE_NAME + ".MyService")
                        || name.equals(PACKAGE_NAME + ".MyServiceExplicitlyNotPcc")) {
                    assertWithMessage("Service " + name + " should not be in PCC sandbox")
                            .that(service.getFlags() & ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                }
            }

            // Check receivers
            final List<ParsedActivity> receivers = pkg.getReceivers();
            assertThat(receivers.stream().map(ParsedActivity::getName).collect(toList()))
                    .containsAtLeast(PACKAGE_NAME + ".PccReceiver", PACKAGE_NAME + ".MyReceiver",
                            PACKAGE_NAME + ".MyReceiverExplicitlyNotPcc");
            for (ParsedActivity receiver : receivers) {
                final String name = receiver.getName();
                if (name.equals(PACKAGE_NAME + ".PccReceiver")) {
                    assertWithMessage("Receiver " + name + " should be in PCC sandbox")
                            .that(receiver.getFlags() & ActivityInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                } else if (name.equals(PACKAGE_NAME + ".MyReceiver")
                        || name.equals(PACKAGE_NAME + ".MyReceiverExplicitlyNotPcc")) {
                    assertWithMessage("Receiver " + name + " should not be in PCC sandbox")
                            .that(receiver.getFlags() & ActivityInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                }
            }

            // Check providers
            final List<ParsedProvider> providers = pkg.getProviders();
            assertThat(providers.stream().map(ParsedProvider::getName).collect(toList()))
                    .containsAtLeast(PACKAGE_NAME + ".PccProvider", PACKAGE_NAME + ".MyProvider",
                            PACKAGE_NAME + ".MyProviderExplicitlyNotPcc");
            for (ParsedProvider provider : providers) {
                final String name = provider.getName();
                if (name.equals(PACKAGE_NAME + ".PccProvider")) {
                    assertWithMessage("Provider " + name + " should be in PCC sandbox")
                            .that(provider.getFlags() & ProviderInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                } else if (name.equals(PACKAGE_NAME + ".MyProvider")
                        || name.equals(PACKAGE_NAME + ".MyProviderExplicitlyNotPcc")) {
                    assertWithMessage("Provider " + name + " should not be in PCC sandbox")
                            .that(provider.getFlags() & ProviderInfo.FLAG_RUN_IN_PCC_SANDBOX)
                            .isEqualTo(0);
                }
            }
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParsePccAndIsolatedServiceFails() throws Exception {
        final File testFile = extractFile(TEST_APP_PCC_AND_ISOLATED_SERVICE_APK);
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Parsing a service with both privateComputeCore and isolatedProcess"
                    + " should fail.");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains(
                    "Service has both isIsolatedProcess and privateComputeCore set.");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_ALLOW_COMPONENT_ACCESS)
    public void testParseAllowComponentAccess() throws Exception {
        final File testFile = extractFile(TEST_APP_ALLOW_ACCESS_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);

            // 1. Verify Policy Existence
            ParsedAllowComponentAccessPolicy policy = pkg.getParsedAllowComponentAccessPolicy();
            assertNotNull("Policy should not be null", policy);

            List<SignedPackage> rules = policy.getParsedAllowlistedSignedPackages();
            assertEquals("Should have parsed exactly 2 rules", 2, rules.size());

            // 2. Verify Rule 1 (Name Only)
            SignedPackage rule1 = rules.get(0);
            assertEquals("com.example.partner", rule1.getPackageName());
            assertFalse("Cert digest should be null for name-only rule",
                    rule1.hasCertificateDigest());

            // 3. Verify Rule 2 (Name + Cert)
            SignedPackage rule2 = rules.get(1);
            assertEquals("com.example.signed", rule2.getPackageName());

            // Verify Hex Parsing (AA:BB:CC:DD -> 0xAABBCCDD)
            byte[] expectedCert = new byte[] {(byte) 0xAA, (byte) 0xBB, (byte) 0xCC, (byte) 0xDD};
            assertArrayEquals(
                    "Cert digest did not parse correctly",
                    expectedCert,
                    rule2.getCertificateDigest());

        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_ALLOW_COMPONENT_ACCESS)
    public void testParseAllowComponentAccess_MultiCert() throws Exception {
        final File testFile = extractFile(TEST_APP_ALLOW_ACCESS_MULTI_CERT_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            ParsedAllowComponentAccessPolicy policy = pkg.getParsedAllowComponentAccessPolicy();
            assertNotNull("Policy should be parsed", policy);

            // Expect 3 entries: 1 primary + 2 additional
            List<SignedPackage> rules = policy.getParsedAllowlistedSignedPackages();
            assertEquals("Should have parsed 3 certificate entries", 3, rules.size());

            Set<String> seenDigests = new HashSet<>();
            for (int i = 0; i < rules.size(); i++) {
                SignedPackage rule = rules.get(i);
                assertEquals("com.example.target", rule.getPackageName());
                String hexDigest = HexDump.toHexString(rule.getCertificateDigest()).toLowerCase();
                seenDigests.add(hexDigest);
            }

            Set<String> expectedDigests = Set.of(
                    DUMMY_CERT_PRIMARY,
                    DUMMY_CERT_ADDITIONAL_1,
                    DUMMY_CERT_ADDITIONAL_2
            );

            assertEquals("The policy must contain all unique certificates defined in the XML",
                    expectedDigests, seenDigests);
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsDisabled(
            android.app.privatecompute.flags.Flags.FLAG_ENABLE_ALLOW_COMPONENT_ACCESS)
    public void testParseAllowComponentAccess_FlagDisabled() throws Exception {
        final File testFile = extractFile(TEST_APP_ALLOW_ACCESS_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);

            // Verify Policy is NULL when flag is disabled
            ParsedAllowComponentAccessPolicy policy = pkg.getParsedAllowComponentAccessPolicy();
            assertNull("Policy should be null when flag is disabled", policy);
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParseBackupAgentProcess_Pcc_FlagEnabled() throws Exception {
        final File testFile = extractFile(TEST_APP_BACKUP_AGENT_PROCESS_PCC_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg.getBackupAgentProcess())
                    .isEqualTo(ApplicationInfo.BACKUP_AGENT_PROCESS_PCC);
            assertThat(pkg.hasPccComponents()).isTrue();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsDisabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParseBackupAgentProcess_Pcc_FlagDisabled() throws Exception {
        final File testFile = extractFile(TEST_APP_BACKUP_AGENT_PROCESS_PCC_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg.getBackupAgentProcess())
                    .isEqualTo(ApplicationInfo.BACKUP_AGENT_PROCESS_MAIN);
            assertThat(pkg.hasPccComponents()).isFalse();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParsetestParseBackupAgentProcess_Pcc_NoPccComponents_Fails() throws Exception {
        final File testFile = extractFile(TEST_APP_BACKUP_AGENT_PROCESS_PCC_NO_PCC_COMPONENTS_APK);
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Parsing a package setting backup agent process to pcc without pcc components "
                    + "should fail");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains(
                    "Application has private compute core backup agent without other"
                            + " private compute core components");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParseBackupAgentProcess_Default_FlagEnabled() throws Exception {
        final File testFile = extractFile(TEST_APP_BACKUP_AGENT_PROCESS_MAIN_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg.getBackupAgentProcess())
                    .isEqualTo(ApplicationInfo.BACKUP_AGENT_PROCESS_MAIN);
            assertThat(pkg.hasPccComponents()).isFalse();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsDisabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParseBackupAgentProcess_Default_FlagDisabled() throws Exception {
        final File testFile = extractFile(TEST_APP_BACKUP_AGENT_PROCESS_MAIN_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg.getBackupAgentProcess())
                    .isEqualTo(ApplicationInfo.BACKUP_AGENT_PROCESS_MAIN);
            assertThat(pkg.hasPccComponents()).isFalse();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsEnabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParseBackupAgentProcess_NotSpecified_FlagEnabled() throws Exception {
        final File testFile = extractFile(TEST_APP_BACKUP_AGENT_PROCESS_NOT_SPECIFIED_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg.getBackupAgentProcess())
                    .isEqualTo(ApplicationInfo.BACKUP_AGENT_PROCESS_MAIN);
            assertThat(pkg.hasPccComponents()).isFalse();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @RequiresFlagsDisabled(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT)
    public void testParseBackupAgentProcess_NotSpecified_FlagDisabled() throws Exception {
        final File testFile = extractFile(TEST_APP_BACKUP_AGENT_PROCESS_NOT_SPECIFIED_APK);
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg.getBackupAgentProcess())
                    .isEqualTo(ApplicationInfo.BACKUP_AGENT_PROCESS_MAIN);
            assertThat(pkg.hasPccComponents()).isFalse();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_InvalidActivity_ThrowsException() throws Exception {
        final File testFile = extractFile("PackageParserTestSingleUserProcessInvalidActivity.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("doesn't have necessary attribute "
                    + "systemUserOnly=true or singleUser=true");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_InvalidProvider_ThrowsException() throws Exception {
        final File testFile = extractFile("PackageParserTestSingleUserProcessInvalidProvider.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("doesn't have necessary attribute "
                    + "systemUserOnly=true or singleUser=true");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_InvalidReceiver_ThrowsException() throws Exception {
        final File testFile = extractFile("PackageParserTestSingleUserProcessInvalidReceiver.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("doesn't have necessary attribute "
                    + "systemUserOnly=true or singleUser=true");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_InvalidService_ThrowsException() throws Exception {
        final File testFile = extractFile("PackageParserTestSingleUserProcessInvalidService.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("doesn't have necessary attribute "
                    + "systemUserOnly=true or singleUser=true");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_InvalidSingleUserActivity_ThrowsException() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessInvalidSingleUserActivity.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException");
        } catch (PackageParserException e) {
            assertThat(e.getMessage()).contains("doesn't have necessary attribute "
                    + "systemUserOnly=true or singleUser=true");
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidServiceAndMultiUserProcess() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidServiceAndMultiUserProcess.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(2);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:multi_user")
                    .isSingleUser()).isFalse();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidProviderAndMultiUserProcess() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidProviderAndMultiUserProcess.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(2);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:multi_user")
                    .isSingleUser()).isFalse();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidReceiverAndMultiUserProcess() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidReceiverAndMultiUserProcess.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(2);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:multi_user")
                    .isSingleUser()).isFalse();
        } finally {
            testFile.delete();
        }
    }



    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidSingleUserProvider() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidSingleUserProvider.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidSingleUserReceiver() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidSingleUserReceiver.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidSingleUserService() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidSingleUserService.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidSystemUserOnlyActivity() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidSystemUserOnlyActivity.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidSystemUserOnlyProvider() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidSystemUserOnlyProvider.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidSystemUserOnlyReceiver() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidSystemUserOnlyReceiver.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserProcess_ValidSystemUserOnlyService() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserProcessValidSystemUserOnlyService.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:single_user")
                    .isSingleUser()).isTrue();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserService_MissingProcessesTag() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserServiceMissingProcessesTag.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(0);
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testSingleUserService_MissingSingleUserProcessTag() throws Exception {
        final File testFile = extractFile(
            "PackageParserTestSingleUserServiceMissingSingleUserProcessTag.apk");
        try {
            ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            assertThat(pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:multi_user")
                    .isSingleUser()).isFalse();
        } finally {
            testFile.delete();
        }
    }
    // Test: IAU_SINGLETON must not be in <allow-permission> within <process>
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUSingleton_processAllowPermission_throws() throws Exception {
        final File testFile = extractFile("IAUSingletonProcessAllowErrorApp.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException for allow-permission");
        } catch (PackageParserException e) {
            assertThat(e.getMessage())
                    .contains(
                            "Permission 'android.permission.INTERACT_ACROSS_USERS_SINGLETON' not"
                                + " allowed in allow-permission."
                                + " android.permission.INTERACT_ACROSS_USERS_SINGLETON is always"
                                + " allowed for singleUser processes.");
        } finally {
            testFile.delete();
        }
    }

    // Test: IAU_SINGLETON must not be in <deny-permission> within <process>
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUSingleton_processDenyPermission_throws() throws Exception {
        final File testFile = extractFile("IAUSingletonProcessDenyErrorApp.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException for deny-permission");
        } catch (PackageParserException e) {
            assertThat(e.getMessage())
                .contains("Permission 'android.permission.INTERACT_ACROSS_USERS_SINGLETON'"
                        + " not allowed in deny-permission. "
                        + "android.permission.INTERACT_ACROSS_USERS_SINGLETON is always denied for"
                        + " non-singleUser processes.");
        } finally {
            testFile.delete();
        }
    }

    // Test: IAU_SINGLETON must not be in <allow-permission> at top level of <processes>
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUSingleton_topLevelAllowPermission_throws() throws Exception {
        final File testFile = extractFile("IAUSingletonTopAllowErrorApp.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException for top level allow-permission");
        } catch (PackageParserException e) {
            assertThat(e.getMessage())
                .contains("Permission 'android.permission.INTERACT_ACROSS_USERS_SINGLETON'"
                        + " not allowed in allow-permission."
                        + " android.permission.INTERACT_ACROSS_USERS_SINGLETON"
                        + " is always allowed for singleUser processes.");
        } finally {
            testFile.delete();
        }
    }

    // Test: IAU_SINGLETON must not be in <deny-permission> at top level of <processes>
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUSingleton_topLevelDenyPermission_throws() throws Exception {
        final File testFile = extractFile("IAUSingletonTopDenyErrorApp.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException for top level deny-permission");
        } catch (PackageParserException e) {
            assertThat(e.getMessage())
                    .contains(" Permission 'android.permission.INTERACT_ACROSS_USERS_SINGLETON'"
                            + " not allowed in deny-permission. "
                            + "android.permission.INTERACT_ACROSS_USERS_SINGLETON"
                            + " is always denied for non-singleUser processes");
        } finally {
            testFile.delete();
        }
    }

    // Test: IAU_SINGLETON is GRANTED for singleUser="true" process
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUSingleton_singleUserTrue_Granted() throws Exception {
        final File testFile = extractFile("IAUSingletonSUTrueApp.apk");
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(2);
            ParsedProcess process = pkg.getProcesses()
                .get("com.android.servicestests.apps.packageparserapp:su_true");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isTrue();

            // Effectively granted means NOT in the denied set for this process
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON);

            // Verify default process
            process = pkg.getProcesses().get("com.android.servicestests.apps.packageparserapp");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isFalse();
            // Effectively granted means NOT in the denied set for this process
            assertThat(process.getDeniedPermissions())
                    .contains(android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON);
        } finally {
            testFile.delete();
        }
    }

    // Test: IAU_SINGLETON is GRANTED for singleUser="true" unnamed process
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUSingleton_unnamedSingleUserTrue_Granted() throws Exception {
        final File testFile = extractFile("IAUSingletonUnnamedSUTrueApp.apk");
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            ParsedProcess process = pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isTrue();
            // Effectively granted means NOT in the denied set for this process
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON);
        } finally {
            testFile.delete();
        }
    }

    // Test: IAU_SINGLETON is GRANTED for singleUser="true" package custom process name
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUSingleton_namedSingleUserTrue_Granted() throws Exception {
        final File testFile = extractFile("IAUSingletonNamedSUTrueApp.apk");
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(1);
            ParsedProcess process = pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:singleUser");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isTrue();
            // Effectively granted means NOT in the denied set for this process
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON);
        } finally {
            testFile.delete();
        }
    }

    // Test: IAU_SINGLETON is DENIED for singleUser="false" process
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUSingleton_singleUserFalse_Throws() throws Exception {
        final File testFile = extractFile("IAUSingletonSUFalseApp.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException for singleton process validation");
        } catch (PackageParserException e) {
            assertThat(e.getMessage())
                    .contains("Application declares "
                            + "android.permission.INTERACT_ACROSS_USERS_SINGLETON"
                            + " permission but single user process is not defined.");
        } finally {
            testFile.delete();
        }
    }

    // Test: IAU_SINGLETON is DENIED for process with singleUser attribute unset
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUSingleton_singleUserUnset_Throws() throws Exception {
        final File testFile = extractFile("IAUSingletonSUUnsetApp.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException for singleton process validation");
        } catch (PackageParserException e) {
            assertThat(e.getMessage())
                    .contains("Application declares "
                                    + "android.permission.INTERACT_ACROSS_USERS_SINGLETON"
                                    + " permission but single user process is not defined.");
        } finally {
            testFile.delete();
        }
    }

    // Test: INTERACT_ACROSS_USERS_FULL is not affected by singleUser status
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUFull_singleUserTrue_NotDenied() throws Exception {
        final File testFile = extractFile("IAUFullSUTrueApp.apk");
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(2);
            ParsedProcess process = pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:su_true");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isTrue();
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL);

            // Verify default process
            process = pkg.getProcesses().get("com.android.servicestests.apps.packageparserapp");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isFalse();
            // Effectively granted means NOT in the denied set for this process
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL);
        } finally {
            testFile.delete();
        }
    }

    // Test: INTERACT_ACROSS_USERS_FULL is not affected by singleUser status
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAUFull_singleUserFalse_NotDenied() throws Exception {
        final File testFile = extractFile("IAUFullSUFalseApp.apk");
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(2);
            ParsedProcess process = pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:su_false");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isFalse();
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL);

            // Verify default process
            process = pkg.getProcesses().get("com.android.servicestests.apps.packageparserapp");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isFalse();
            // Effectively granted means NOT in the denied set for this process
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL);
        } finally {
            testFile.delete();
        }
    }

    // Test: INTERACT_ACROSS_USERS is not affected by singleUser status
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAU_singleUserTrue_NotDenied() throws Exception {
        final File testFile = extractFile("IAUSUTrueApp.apk");
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(2);
            ParsedProcess process = pkg.getProcesses()
                    .get("com.android.servicestests.apps.packageparserapp:su_true");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isTrue();
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS);

            // Verify default process
            process = pkg.getProcesses().get("com.android.servicestests.apps.packageparserapp");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isFalse();
            // The default process should be denied, so INTERACT_ACROSS_USERS_SINGLETON should be
            // in denied permission list
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS);
        } finally {
            testFile.delete();
        }
    }

    // Test: INTERACT_ACROSS_USERS is not affected by singleUser status
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAU_singleUserFalse_NotDenied() throws Exception {
        final File testFile = extractFile("IAUSUFalseApp.apk");
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            assertThat(pkg).isNotNull();
            assertThat(pkg.getProcesses().size()).isEqualTo(2);
            ParsedProcess process = pkg.getProcesses()
                .get("com.android.servicestests.apps.packageparserapp:su_false");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isFalse();
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS);

            // Verify default process
            process = pkg.getProcesses().get("com.android.servicestests.apps.packageparserapp");
            assertThat(process).isNotNull();
            assertThat(process.isSingleUser()).isFalse();
            // Effectively granted means NOT in the denied set for this process
            assertThat(process.getDeniedPermissions())
                    .doesNotContain(android.Manifest.permission.INTERACT_ACROSS_USERS);
        } finally {
            testFile.delete();
        }
    }

    // Test: Throw an exception when processes tag is missing with INTERACT_ACROSS_USERS_SINGLETON
    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testIAU_missingProcessesTag_Throws() throws Exception {
        final File testFile = extractFile("IAUSingletonMissingProcessesTagApp.apk");
        try {
            new TestPackageParser2().parsePackage(testFile, 0, false);
            fail("Expected PackageParserException for deny-permission");
        } catch (PackageParserException e) {
            assertThat(e.getMessage())
                    .contains("Application declares"
                            + " android.permission.INTERACT_ACROSS_USERS_SINGLETON"
                            + " permission but has no processes defined.");
        } finally {
            testFile.delete();
        }
    }

    /**
     * A subclass of package parser that adds a "cache_" prefix to the package name for the cached
     * results. This is used by tests to tell if a ParsedPackage is generated from the cache or not.
     */
    public static class CachePackageNameParser extends PackageParser2 {

        private static final Callback CALLBACK = new Callback() {
            @Override
            public boolean isChangeEnabled(long changeId, @NonNull ApplicationInfo appInfo) {
                return true;
            }

            @Override
            public boolean hasFeature(String feature) {
                return false;
            }

            @Override
            public Set<String> getHiddenApiWhitelistedApps() {
                return Sets.newArraySet("cache_android");
            }

            @Override
            public Set<String> getInstallConstraintsAllowlist() {
                return new ArraySet<>();
            }
        };

        CachePackageNameParser(@Nullable File cacheDir) {
            super(null, null, null, CALLBACK);
            if (cacheDir != null) {
                setCacheDir(cacheDir);
            }
        }

        void setCacheDir(@NonNull File cacheDir) {
            this.mCacher = new PackageCacher(cacheDir, CALLBACK) {
                @Override
                public ParsedPackage fromCacheEntry(byte[] cacheEntry) {
                    ParsedPackage parsed = super.fromCacheEntry(cacheEntry);
                    parsed.setPackageName("cache_" + parsed.getPackageName());
                    return parsed;
                }
            };
        }
    }

    private static PackageSetting mockPkgSetting(AndroidPackage pkg) {
        return new PackageSettingBuilder()
                .setName(pkg.getPackageName())
                .setRealName(pkg.getManifestPackageName())
                .setCodePath(pkg.getPath())
                .setPrimaryCpuAbiString(AndroidPackageUtils.getRawPrimaryCpuAbi(pkg))
                .setSecondaryCpuAbiString(AndroidPackageUtils.getRawSecondaryCpuAbi(pkg))
                .setPVersionCode(pkg.getLongVersionCode())
                .setPkgFlags(PackageInfoUtils.appInfoFlags(pkg, null))
                .setPrivateFlags(PackageInfoUtils.appInfoPrivateFlags(pkg, null))
                .setSharedUserId(pkg.getSharedUserLabelResourceId())
                .build();
    }

    // NOTE: The equality assertions below are based on code autogenerated by IntelliJ.

    public static void assertPackagesEqual(AndroidPackage a, AndroidPackage b) {
        assertEquals(a.getBaseRevisionCode(), b.getBaseRevisionCode());
        assertEquals(a.isHardwareAccelerated(), b.isHardwareAccelerated());
        assertEquals(a.getLongVersionCode(), b.getLongVersionCode());
        assertEquals(a.getSharedUserLabelResourceId(), b.getSharedUserLabelResourceId());
        assertEquals(a.getInstallLocation(), b.getInstallLocation());
        assertEquals(a.isCoreApp(), b.isCoreApp());
        assertEquals(a.isRequiredForAllUsers(), b.isRequiredForAllUsers());
        assertEquals(a.getCompileSdkVersion(), b.getCompileSdkVersion());
        assertEquals(a.getCompileSdkVersionCodeName(), b.getCompileSdkVersionCodeName());
        assertEquals(a.is32BitAbiPreferred(), b.is32BitAbiPreferred());
        assertEquals(a.getPackageName(), b.getPackageName());
        assertArrayEquals(a.getSplitNames(), b.getSplitNames());
        assertEquals(a.getVolumeUuid(), b.getVolumeUuid());
        assertEquals(a.getPath(), b.getPath());
        assertEquals(a.getBaseApkPath(), b.getBaseApkPath());
        assertArrayEquals(a.getSplitCodePaths(), b.getSplitCodePaths());
        assertArrayEquals(a.getSplitRevisionCodes(), b.getSplitRevisionCodes());
        assertArrayEquals(a.getSplitFlags(), b.getSplitFlags());

        PackageInfo aInfo = PackageInfoUtils.generate(a, new int[]{}, 0, 0, 0,
                Collections.emptySet(), Collections.emptySet(), PackageUserStateInternal.DEFAULT, 0,
                mockPkgSetting(a));
        PackageInfo bInfo = PackageInfoUtils.generate(b, new int[]{}, 0, 0, 0,
                Collections.emptySet(), Collections.emptySet(), PackageUserStateInternal.DEFAULT, 0,
                mockPkgSetting(b));
        assertApplicationInfoEqual(aInfo.applicationInfo, bInfo.applicationInfo);

        assertEquals(ArrayUtils.size(a.getPermissions()), ArrayUtils.size(b.getPermissions()));
        for (int i = 0; i < ArrayUtils.size(a.getPermissions()); ++i) {
            assertPermissionsEqual(a.getPermissions().get(i), b.getPermissions().get(i));
        }

        assertEquals(ArrayUtils.size(a.getPermissionGroups()),
                ArrayUtils.size(b.getPermissionGroups()));
        for (int i = 0; i < a.getPermissionGroups().size(); ++i) {
            assertPermissionGroupsEqual(a.getPermissionGroups().get(i),
                    b.getPermissionGroups().get(i));
        }

        assertEquals(ArrayUtils.size(a.getActivities()), ArrayUtils.size(b.getActivities()));
        for (int i = 0; i < ArrayUtils.size(a.getActivities()); ++i) {
            assertActivitiesEqual(a, a.getActivities().get(i), b, b.getActivities().get(i));
        }

        assertEquals(ArrayUtils.size(a.getReceivers()), ArrayUtils.size(b.getReceivers()));
        for (int i = 0; i < ArrayUtils.size(a.getReceivers()); ++i) {
            assertActivitiesEqual(a, a.getReceivers().get(i), b, b.getReceivers().get(i));
        }

        assertEquals(ArrayUtils.size(a.getProviders()), ArrayUtils.size(b.getProviders()));
        for (int i = 0; i < ArrayUtils.size(a.getProviders()); ++i) {
            assertProvidersEqual(a, a.getProviders().get(i), b, b.getProviders().get(i));
        }

        assertEquals(ArrayUtils.size(a.getServices()), ArrayUtils.size(b.getServices()));
        for (int i = 0; i < ArrayUtils.size(a.getServices()); ++i) {
            assertServicesEqual(a, a.getServices().get(i), b, b.getServices().get(i));
        }

        assertEquals(ArrayUtils.size(a.getInstrumentations()),
                ArrayUtils.size(b.getInstrumentations()));
        for (int i = 0; i < ArrayUtils.size(a.getInstrumentations()); ++i) {
            assertInstrumentationEqual(a.getInstrumentations().get(i),
                    b.getInstrumentations().get(i));
        }

        assertEquals(a.getProperties().size(), b.getProperties().size());
        final Iterator<String> iter = a.getProperties().keySet().iterator();
        while (iter.hasNext()) {
            final String key = iter.next();
            assertEquals(a.getProperties().get(key), b.getProperties().get(key));
        }

        assertEquals(a.getRequestedPermissions(), b.getRequestedPermissions());
        assertEquals(a.getProtectedBroadcasts(), b.getProtectedBroadcasts());
        assertEquals(a.getLibraryNames(), b.getLibraryNames());
        assertEquals(a.getUsesLibraries(), b.getUsesLibraries());
        assertEquals(a.getUsesOptionalLibraries(), b.getUsesOptionalLibraries());
        assertEquals(a.getOriginalPackages(), b.getOriginalPackages());
        assertEquals(a.getManifestPackageName(), b.getManifestPackageName());
        assertEquals(a.getAdoptPermissions(), b.getAdoptPermissions());
        assertBundleApproximateEquals(a.getMetaData(), b.getMetaData());
        assertEquals(a.getVersionName(), b.getVersionName());
        assertEquals(a.getSharedUserId(), b.getSharedUserId());
        assertArrayEquals(a.getSigningDetails().getSignatures(),
                b.getSigningDetails().getSignatures());
        assertEquals(a.getRestrictedAccountType(), b.getRestrictedAccountType());
        assertEquals(a.getRequiredAccountType(), b.getRequiredAccountType());
        assertEquals(a.getOverlayTarget(), b.getOverlayTarget());
        assertEquals(a.getOverlayTargetOverlayableName(), b.getOverlayTargetOverlayableName());
        assertEquals(a.getOverlayCategory(), b.getOverlayCategory());
        assertEquals(a.getOverlayPriority(), b.getOverlayPriority());
        assertEquals(a.isOverlayIsStatic(), b.isOverlayIsStatic());
        assertEquals(a.getSigningDetails().getPublicKeys(), b.getSigningDetails().getPublicKeys());
        assertEquals(a.getUpgradeKeySets(), b.getUpgradeKeySets());
        assertEquals(a.getKeySetMapping(), b.getKeySetMapping());
        assertArrayEquals(a.getRestrictUpdateHash(), b.getRestrictUpdateHash());
    }

    private static void assertBundleApproximateEquals(Bundle a, Bundle b) {
        if (a == b) {
            return;
        }

        // Force the bundles to be unparceled.
        a.getBoolean("foo");
        b.getBoolean("foo");

        assertEquals(a.toString(), b.toString());
    }

    private static void assertComponentsEqual(ParsedComponent a, ParsedComponent b) {
        assertEquals(a.getName(), b.getName());
        assertBundleApproximateEquals(a.getMetaData(), b.getMetaData());
        assertEquals(a.getComponentName(), b.getComponentName());

        if (a.getIntents() != null && b.getIntents() != null) {
            assertEquals(a.getIntents().size(), b.getIntents().size());
        } else if (a.getIntents() == null || b.getIntents() == null) {
            return;
        }

        for (int i = 0; i < a.getIntents().size(); ++i) {
            ParsedIntentInfo aIntent = a.getIntents().get(i);
            ParsedIntentInfo bIntent = b.getIntents().get(i);

            assertEquals(aIntent.isHasDefault(), bIntent.isHasDefault());
            assertEquals(aIntent.getLabelRes(), bIntent.getLabelRes());
            assertEquals(aIntent.getNonLocalizedLabel(), bIntent.getNonLocalizedLabel());
            assertEquals(aIntent.getIcon(), bIntent.getIcon());
        }

        assertEquals(a.getProperties().size(), b.getProperties().size());
        final Iterator<String> iter = a.getProperties().keySet().iterator();
        while (iter.hasNext()) {
            final String key = iter.next();
            assertEquals(a.getProperties().get(key), b.getProperties().get(key));
        }
    }

    private static void assertPermissionsEqual(ParsedPermission a, ParsedPermission b) {
        assertComponentsEqual(a, b);
        assertEquals(a.isTree(), b.isTree());

        // Verify basic flags in PermissionInfo to make sure they're consistent. We don't perform
        // a full structural equality here because the code that serializes them isn't parser
        // specific and is tested elsewhere.
        assertEquals(ParsedPermissionUtils.getProtection(a),
                ParsedPermissionUtils.getProtection(b));
        assertEquals(a.getGroup(), b.getGroup());
        assertEquals(a.getFlags(), b.getFlags());

        if (a.getParsedPermissionGroup() != null && b.getParsedPermissionGroup() != null) {
            assertPermissionGroupsEqual(a.getParsedPermissionGroup(), b.getParsedPermissionGroup());
        } else if (a.getParsedPermissionGroup() != null || b.getParsedPermissionGroup() != null) {
            throw new AssertionError();
        }
    }

    private static void assertInstrumentationEqual(ParsedInstrumentation a,
            ParsedInstrumentation b) {
        assertComponentsEqual(a, b);

        // Validity check for InstrumentationInfo.
        assertEquals(a.getTargetPackage(), b.getTargetPackage());
        assertEquals(a.getTargetProcesses(), b.getTargetProcesses());
        assertEquals(a.isHandleProfiling(), b.isHandleProfiling());
        assertEquals(a.isFunctionalTest(), b.isFunctionalTest());
    }

    private static void assertServicesEqual(
            AndroidPackage aPkg,
            ParsedService a,
            AndroidPackage bPkg,
            ParsedService b
    ) {
        assertComponentsEqual(a, b);

        // Validity check for ServiceInfo.
        ServiceInfo aInfo = PackageInfoUtils.generateServiceInfo(aPkg, a, 0,
                PackageUserStateInternal.DEFAULT, 0, mockPkgSetting(aPkg));
        ServiceInfo bInfo = PackageInfoUtils.generateServiceInfo(bPkg, b, 0,
                PackageUserStateInternal.DEFAULT, 0, mockPkgSetting(bPkg));
        assertApplicationInfoEqual(aInfo.applicationInfo, bInfo.applicationInfo);
        assertEquals(a.getName(), b.getName());
    }

    private static void assertProvidersEqual(
            AndroidPackage aPkg,
            ParsedProvider a,
            AndroidPackage bPkg,
            ParsedProvider b
    ) {
        assertComponentsEqual(a, b);
        assertEquals(a.getName(), b.getName());
    }

    private static void assertActivitiesEqual(
            AndroidPackage aPkg,
            ParsedActivity a,
            AndroidPackage bPkg,
            ParsedActivity b
    ) {
        assertComponentsEqual(a, b);

        // Validity check for ActivityInfo.
        ActivityInfo aInfo = PackageInfoUtils.generateActivityInfo(aPkg, a, 0,
                PackageUserStateInternal.DEFAULT, 0, mockPkgSetting(aPkg));
        ActivityInfo bInfo = PackageInfoUtils.generateActivityInfo(bPkg, b, 0,
                PackageUserStateInternal.DEFAULT, 0, mockPkgSetting(bPkg));
        assertApplicationInfoEqual(aInfo.applicationInfo, bInfo.applicationInfo);
        assertEquals(a.getName(), b.getName());
    }

    private static void assertPermissionGroupsEqual(ParsedPermissionGroup a,
            ParsedPermissionGroup b) {
        assertComponentsEqual(a, b);

        // Validity check for PermissionGroupInfo.
        assertEquals(a.getName(), b.getName());
        assertEquals(a.getDescriptionRes(), b.getDescriptionRes());
    }

    private static void assertApplicationInfoEqual(ApplicationInfo a, ApplicationInfo that) {
        assertEquals(a.descriptionRes, that.descriptionRes);
        assertEquals(a.theme, that.theme);
        assertEquals(a.fullBackupContent, that.fullBackupContent);
        assertEquals(a.uiOptions, that.uiOptions);
        assertEquals(Integer.toBinaryString(a.flags), Integer.toBinaryString(that.flags));
        assertEquals(a.privateFlags, that.privateFlags);
        assertEquals(a.requiresSmallestWidthDp, that.requiresSmallestWidthDp);
        assertEquals(a.compatibleWidthLimitDp, that.compatibleWidthLimitDp);
        assertEquals(a.largestWidthLimitDp, that.largestWidthLimitDp);
        assertEquals(a.nativeLibraryRootRequiresIsa, that.nativeLibraryRootRequiresIsa);
        assertEquals(a.uid, that.uid);
        assertEquals(a.minSdkVersion, that.minSdkVersion);
        assertEquals(a.targetSdkVersion, that.targetSdkVersion);
        assertEquals(a.versionCode, that.versionCode);
        assertEquals(a.enabled, that.enabled);
        assertEquals(a.enabledSetting, that.enabledSetting);
        assertEquals(a.installLocation, that.installLocation);
        assertEquals(a.networkSecurityConfigRes, that.networkSecurityConfigRes);
        assertEquals(a.taskAffinity, that.taskAffinity);
        assertEquals(a.permission, that.permission);
        assertEquals(a.getKnownActivityEmbeddingCerts(), that.getKnownActivityEmbeddingCerts());
        assertEquals(a.processName, that.processName);
        assertEquals(a.className, that.className);
        assertEquals(a.manageSpaceActivityName, that.manageSpaceActivityName);
        assertEquals(a.backupAgentName, that.backupAgentName);
        assertEquals(a.volumeUuid, that.volumeUuid);
        assertEquals(a.scanSourceDir, that.scanSourceDir);
        assertEquals(a.scanPublicSourceDir, that.scanPublicSourceDir);
        assertEquals(a.sourceDir, that.sourceDir);
        assertEquals(a.publicSourceDir, that.publicSourceDir);
        assertArrayEquals(a.splitSourceDirs, that.splitSourceDirs);
        assertArrayEquals(a.splitPublicSourceDirs, that.splitPublicSourceDirs);
        assertArrayEquals(a.resourceDirs, that.resourceDirs);
        assertArrayEquals(a.overlayPaths, that.overlayPaths);
        assertEquals(a.seInfo, that.seInfo);
        assertArrayEquals(a.sharedLibraryFiles, that.sharedLibraryFiles);
        assertEquals(a.dataDir, that.dataDir);
        assertEquals(a.deviceProtectedDataDir, that.deviceProtectedDataDir);
        assertEquals(a.credentialProtectedDataDir, that.credentialProtectedDataDir);
        assertEquals(a.nativeLibraryDir, that.nativeLibraryDir);
        assertEquals(a.secondaryNativeLibraryDir, that.secondaryNativeLibraryDir);
        assertEquals(a.nativeLibraryRootDir, that.nativeLibraryRootDir);
        assertEquals(a.primaryCpuAbi, that.primaryCpuAbi);
        assertEquals(a.secondaryCpuAbi, that.secondaryCpuAbi);
    }

    public static void setKnownFields(ParsingPackage pkg) {
        Bundle bundle = new Bundle();
        bundle.putString("key", "value");

        ParsedPermissionImpl permission = new ParsedPermissionImpl();
        permission.setParsedPermissionGroup(new ParsedPermissionGroupImpl());
        permission.setRequiresGeneralPurposeTargetSdkVersion(NO_TARGET_SDK_VERSION);

        ((ParsedPackage) pkg.setBaseRevisionCode(100)
                .setHardwareAccelerated(true)
                .setSharedUserLabelResourceId(100)
                .setInstallLocation(100)
                .setRequiredForAllUsers(true)
                .asSplit(
                        new String[]{"foo2"},
                        new String[]{"foo6"},
                        new int[]{100},
                        null
                )
                .set32BitAbiPreferred(true)
                .setVolumeUuid("d52ef59a-7def-4541-bf21-4c28ed4b65a0")
                .addPermission(permission)
                .addPermissionGroup(new ParsedPermissionGroupImpl())
                .addActivity(new ParsedActivityImpl())
                .addReceiver(new ParsedActivityImpl())
                .addProvider(new ParsedProviderImpl())
                .addService(new ParsedServiceImpl())
                .addInstrumentation(new ParsedInstrumentationImpl())
                .addUsesPermission(new ParsedUsesPermissionImpl("foo7", 0, 0, Collections.emptySet(), Collections.emptySet()))
                .addImplicitPermission("foo25")
                .addProtectedBroadcast("foo8")
                .setSdkLibraryName("sdk12")
                .setSdkLibVersionMajor(42)
                .addUsesSdkLibrary("sdk23", 200, new String[]{"digest2"}, true)
                .setStaticSharedLibraryName("foo23")
                .setStaticSharedLibraryVersion(100)
                .addUsesStaticLibrary("foo23", 100, new String[]{"digest"})
                .addLibraryName("foo10")
                .addUsesLibrary("foo11")
                .addUsesOptionalLibrary("foo12")
                .addOriginalPackage("foo14")
                .addAdoptPermission("foo16")
                .setMetaData(bundle)
                .setVersionName("foo17")
                .setSharedUserId("foo18")
                .setSigningDetails(
                        new SigningDetails(
                                new Signature[]{new Signature(new byte[16])},
                                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V2,
                                new ArraySet<>(),
                                null)
                )
                .setRestrictedAccountType("foo19")
                .setRequiredAccountType("foo20")
                .setOverlayTarget("foo21")
                .setOverlayPriority(100)
                .setUpgradeKeySets(new ArraySet<>())
                .addPreferredActivityFilter("className", new ParsedIntentInfoImpl())
                .addConfigPreference(new ConfigurationInfo())
                .addReqFeature(new FeatureInfo())
                .addFeatureGroup(new FeatureGroupInfo())
                .setCompileSdkVersionCodeName("foo23")
                .setCompileSdkVersion(100)
                .setOverlayCategory("foo24")
                .setOverlayIsStatic(true)
                .setOverlayTargetOverlayableName("foo26")
                .setVisibleToInstantApps(true)
                .setSplitHasCode(0, true)
                .addMemoryBudget(new MemoryBudget(100, MemoryBudget.STATE_FOREGROUND, 10, 4))
                .hideAsParsed())
                .setBaseApkPath("foo5")
                .setPath("foo4")
                .setVersionCode(100)
                .setRestrictUpdateHash(new byte[16])
                .setVersionCodeMajor(100)
                .setCoreApp(true)
                .hideAsFinal();
    }

    private static void assertAllFieldsExist(ParsedPackage pkg) throws Exception {
        Field[] fields = ParsedPackage.class.getDeclaredFields();

        Set<String> nonSerializedFields = new HashSet<>();
        nonSerializedFields.add("mExtras");
        nonSerializedFields.add("packageUsageTimeMillis");
        nonSerializedFields.add("isStub");

        for (Field f : fields) {
            final Class<?> fieldType = f.getType();

            if (nonSerializedFields.contains(f.getName())) {
                continue;
            }

            if (List.class.isAssignableFrom(fieldType)) {
                // Validity check for list fields: Assume they're non-null and contain precisely
                // one element.
                List<?> list = (List<?>) f.get(pkg);
                assertNotNull("List was null: " + f, list);
                assertEquals(1, list.size());
            } else if (fieldType.getComponentType() != null) {
                // Validity check for array fields: Assume they're non-null and contain precisely
                // one element.
                Object array = f.get(pkg);
                assertNotNull(Array.get(array, 0));
            } else if (fieldType == String.class) {
                // String fields: Check that they're set to "foo".
                String value = (String) f.get(pkg);

                assertTrue("Bad value for field: " + f, value != null && value.startsWith("foo"));
            } else if (fieldType == int.class) {
                // int fields: Check that they're set to 100.
                int value = (int) f.get(pkg);
                assertEquals("Bad value for field: " + f, 100, value);
            } else if (fieldType == boolean.class) {
                // boolean fields: Check that they're set to true.
                boolean value = (boolean) f.get(pkg);
                assertTrue("Bad value for field: " + f, value);
            } else {
                // All other fields: Check that they're set.
                Object o = f.get(pkg);
                assertNotNull("Field was null: " + f, o);
            }
        }
    }

    @Test
    public void testParseActivityAlias_inheritPersistableMode() throws Exception {
        final File testFile = extractFile("PackageParserTestActivityAlias.apk");
        try {
            final ParsedPackage pkg = new TestPackageParser2().parsePackage(testFile, 0, false);
            final List<ParsedActivity> activities = pkg.getActivities();
            ParsedActivity activity = null;
            for (ParsedActivity act : activities) {
                if ((PACKAGE_NAME + ".AliasActivity").equals(act.getName())) {
                    activity = act;
                    break;
                }
            }
            assertNotNull(activity);
            assertEquals(ActivityInfo.PERSIST_ACROSS_REBOOTS, activity.getPersistableMode());
        } finally {
            testFile.delete();
        }
    }

    @Test
    public void testComputeTargetSdkVersion_RelPlatform_PreviewApp() {
        String[] outError = new String[1];
        // Test with "CinnamonBun"
        int targetSdk = PackageParser.computeTargetSdkVersion(0, "CinnamonBun",
                new String[0], outError);
        assertEquals(android.os.Build.VERSION.SDK_INT, targetSdk);
        assertNull(outError[0]);

        // Test with another codename
        targetSdk = PackageParser.computeTargetSdkVersion(0, "Zatanna", new String[0], outError);
        assertEquals(android.os.Build.VERSION.SDK_INT, targetSdk);
        assertNull(outError[0]);
    }

    @Test
    public void testComputeMinSdkVersion_RelPlatform_PreviewApp() {
        String[] outError = new String[1];
        // Test with "CinnamonBun"
        int minSdk = PackageParser.computeMinSdkVersion(1, "CinnamonBun",
                android.os.Build.VERSION.SDK_INT, new String[0], outError);
        assertEquals(android.os.Build.VERSION.SDK_INT, minSdk);
        assertNull(outError[0]);

        // Test with another codename
        minSdk = PackageParser.computeMinSdkVersion(1, "Zatanna",
                android.os.Build.VERSION.SDK_INT, new String[0], outError);
        assertEquals(android.os.Build.VERSION.SDK_INT, minSdk);
        assertNull(outError[0]);
    }

    @Test
    public void testComputeTargetSdkVersion_PreRelPlatform_MismatchedPreviewApp() {
        String[] outError = new String[1];
        String[] platformCodenames = new String[]{"CinnamonBun"};
        int targetSdk = PackageParser.computeTargetSdkVersion(0, "Zatanna",
                platformCodenames, outError);
        assertEquals(-1, targetSdk);
        assertNotNull(outError[0]);
        assertEquals("Requires development platform Zatanna, "
                + "incompatible with current development platform.", outError[0]);
    }

    @Test
    public void testComputeMinSdkVersion_PreRelPlatform_MismatchedPreviewApp() {
        String[] outError = new String[1];
        String[] platformCodenames = new String[]{"CinnamonBun"};
        int minSdk = PackageParser.computeMinSdkVersion(1, "Zatanna",
                android.os.Build.VERSION.SDK_INT, platformCodenames, outError);
        assertEquals(-1, minSdk);
        assertNotNull(outError[0]);
        assertEquals("Requires development platform Zatanna, "
                + "incompatible with current development platform.", outError[0]);
    }
}
