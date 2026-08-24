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

package com.android.server.pm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.admin.PackageDetails;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.content.pm.Signature;
import android.content.pm.SigningDetails;
import android.content.pm.parsing.PackageLite;
import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;
import android.util.PackageUtils;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.pm.parsing.pkg.ParsedPackage;
import com.android.internal.pm.pkg.component.ParsedActivity;
import com.android.internal.pm.pkg.component.ParsedIntentInfo;
import com.android.server.pm.pkg.AndroidPackage;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.Collections;
import java.util.Locale;

/**
 * Unit tests for {@link PackageMetricsHelper}.
 */
@Presubmit
@RunWith(AndroidJUnit4.class)
@SmallTest
public class PackageMetricsHelperTest {

    private InstallRequest createInstallRequest(AndroidPackage pkg, boolean isSystem) {
        return new InstallRequest(
                UserHandle.USER_SYSTEM,
                0 /* returnCode */,
                pkg,
                new int[] {UserHandle.USER_SYSTEM},
                null /* runnable */,
                10001 /* appId */,
                1000 /* installerUid */,
                isSystem);
    }

    private InstallRequest createInstallRequest(ParsedPackage parsedPackage, boolean isSystem) {
        return new InstallRequest(
                parsedPackage,
                0 /* parseFlags */,
                0 /* scanFlags */,
                UserHandle.SYSTEM,
                null /* scanResult */,
                null /* disabledPs */,
                null /* apexModuleName */,
                isSystem);
    }

    private InstallRequest createInstallRequestWithSession(
            String installerPackageName, PackageLite packageLite, SigningDetails signingDetails) {
        PackageInstaller.SessionParams sessionParams =
                new PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        InstallSource installSource =
                InstallSource.create(
                        null,
                        null,
                        installerPackageName,
                        1000,
                        1000,
                        installerPackageName,
                        null,
                        null,
                        0);
        PackageManagerService pm = mock(PackageManagerService.class);
        Computer computer = mock(Computer.class);
        when(pm.snapshotComputer()).thenReturn(computer);

        InstallingSession session =
                new InstallingSession(
                        123 /* sessionId */,
                        new File("/tmp/test_staged.apk"),
                        null /* observer */,
                        sessionParams,
                        installSource,
                        UserHandle.SYSTEM,
                        signingDetails != null ? signingDetails : SigningDetails.UNKNOWN,
                        1000 /* installerUid */,
                        packageLite,
                        null /* preVerifiedDomains */,
                        pm,
                        false /* hasAppMetadataFile */,
                        null /* developerVerificationStatus */,
                        Collections.emptyList() /* warnings */);
        return new InstallRequest(session);
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_fromAndroidPackage_userFacing()
            throws Exception {
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(pkg.getVersionName()).thenReturn("1.0.0");
        ParsedActivity activity = mock(ParsedActivity.class);
        when(activity.isEnabled()).thenReturn(true);
        when(activity.isExported()).thenReturn(true);
        ParsedIntentInfo intentInfo = mock(ParsedIntentInfo.class);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        when(intentInfo.getIntentFilter()).thenReturn(filter);
        when(activity.getIntents()).thenReturn(Collections.singletonList(intentInfo));
        when(pkg.getActivities()).thenReturn(Collections.singletonList(activity));

        Signature sig = new Signature("12345678");
        SigningDetails sd =
                new SigningDetails(
                        new Signature[] {sig},
                        SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V2,
                        null /* keys */,
                        null /* pastSigningCertificates */);

        InstallRequest request = createInstallRequestWithSession("com.installer.app", null, sd);
        request.setPkg(pkg);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.test.app", 100L, 10);

        assertNotNull(event);
        assertEquals("com.test.app", event.getPackageName());
        assertEquals(100L, event.getVersionCode());
        assertEquals("1.0.0", event.getVersionName());
        assertEquals("com.installer.app", event.getInstallerPackageName());
        assertEquals(PackageDetails.INSTALLATION_SOURCE_CUSTOM, event.getInstallationSource());

        String expectedCert =
                PackageUtils.computeSha256Digest(sig.toByteArray()).toLowerCase(Locale.ROOT);
        assertTrue(event.getSigningKeyCerts().contains(expectedCert));
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_systemAppUpdated() {
        InstallRequest request = createInstallRequest((ParsedPackage) null, true /* isSystem */);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.android.system.app", 200L, 0);

        assertEquals(
                PackageDetails.INSTALLATION_SOURCE_SYSTEM_APP_UPDATED,
                event.getInstallationSource());
        assertEquals(PackageDetails.USER_FACING_TYPE_NOT_USER_FACING, event.getUserFacingType());
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_systemAppFactory() {
        InstallRequest request = createInstallRequest((AndroidPackage) null, true /* isSystem */);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.android.system.app", 1L, 0);

        assertEquals(
                PackageDetails.INSTALLATION_SOURCE_SYSTEM_APP_FACTORY,
                event.getInstallationSource());
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_fallbackToParsedPackage() {
        ParsedPackage parsedPackage = mock(ParsedPackage.class);
        when(parsedPackage.getVersionName()).thenReturn("2.5-beta");
        when(parsedPackage.getSigningDetails()).thenReturn(SigningDetails.UNKNOWN);

        InstallRequest request = createInstallRequest(parsedPackage, false /* isSystem */);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.test.fallback", 300L, 5);

        assertEquals("2.5-beta", event.getVersionName());
        assertEquals(PackageDetails.USER_FACING_TYPE_NOT_USER_FACING, event.getUserFacingType());
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_userFacingType_userFacing() {
        AndroidPackage pkg = mock(AndroidPackage.class);
        ParsedActivity activity = mock(ParsedActivity.class);
        when(activity.isEnabled()).thenReturn(true);
        when(activity.isExported()).thenReturn(true);
        ParsedIntentInfo intentInfo = mock(ParsedIntentInfo.class);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        when(intentInfo.getIntentFilter()).thenReturn(filter);
        when(activity.getIntents()).thenReturn(Collections.singletonList(intentInfo));
        when(pkg.getActivities()).thenReturn(Collections.singletonList(activity));

        InstallRequest request = createInstallRequest(pkg, false /* isSystem */);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.test.userfacing", 100L, 0);

        assertEquals(PackageDetails.USER_FACING_TYPE_USER_FACING, event.getUserFacingType());
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_userFacingType_fromParsedPackage() {
        ParsedPackage parsedPackage = mock(ParsedPackage.class);
        when(parsedPackage.getSigningDetails()).thenReturn(SigningDetails.UNKNOWN);

        ParsedActivity activity = mock(ParsedActivity.class);
        when(activity.isEnabled()).thenReturn(true);
        when(activity.isExported()).thenReturn(true);
        ParsedIntentInfo intentInfo = mock(ParsedIntentInfo.class);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        when(intentInfo.getIntentFilter()).thenReturn(filter);
        when(activity.getIntents()).thenReturn(Collections.singletonList(intentInfo));
        when(parsedPackage.getActivities()).thenReturn(Collections.singletonList(activity));

        InstallRequest request = createInstallRequest(parsedPackage, false /* isSystem */);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.test.userfacing.parsed", 100L, 0);

        assertEquals(PackageDetails.USER_FACING_TYPE_USER_FACING, event.getUserFacingType());
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_fallbackToPackageLite() throws Exception {
        PackageLite lite = mock(PackageLite.class);
        Signature sig = new Signature("11223344");
        SigningDetails sd =
                new SigningDetails(
                        new Signature[] {sig},
                        SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V2,
                        null /* keys */,
                        null /* pastSigningCertificates */);
        when(lite.getSigningDetails()).thenReturn(sd);

        InstallRequest request = createInstallRequestWithSession("installer.test", lite, null);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.test.lite", 400L, 0);

        String expectedCert =
                PackageUtils.computeSha256Digest(sig.toByteArray()).toLowerCase(Locale.ROOT);
        assertTrue(event.getSigningKeyCerts().contains(expectedCert));
        assertEquals(PackageDetails.USER_FACING_TYPE_NOT_USER_FACING, event.getUserFacingType());
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_exceptionHandler_returnsMinimalEvent() {
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(pkg.getActivities()).thenThrow(new RuntimeException("Simulated exception"));

        InstallRequest request = createInstallRequest(pkg, false /* isSystem */);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.test.exception", 500L, 42);

        assertNotNull(event);
        assertEquals("com.test.exception", event.getPackageName());
        assertEquals(500L, event.getVersionCode());
        assertEquals(0, event.getInstallationSource());
        assertEquals(0, event.getUserFacingType());
        assertTrue(event.getSigningKeyCerts().isEmpty());
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_privilegedInstaller() {
        InstallRequest request =
                createInstallRequestWithSession(
                        "android", null, SigningDetails.UNKNOWN);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.test.privileged", 600L, 0);

        assertNotNull(event);
        assertEquals("android", event.getInstallerPackageName());
    }

    @Test
    public void testGetPackageDetailsForInstallFailed_signingDetailsNullOrEmpty() {
        InstallRequest request = createInstallRequest((AndroidPackage) null, false /* isSystem */);

        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForInstallFailed(
                        request, "com.test.nocerts", 700L, 0);

        assertNotNull(event);
        assertTrue(event.getSigningKeyCerts().isEmpty());
    }

    @Test
    public void testGetPackageDetailsForUninstallFailed() {
        PackageDetails event =
                PackageMetricsHelper.getPackageDetailsForUninstallFailed(
                        "com.test.uninstall", 800L, 0);

        assertNotNull(event);
        assertEquals("com.test.uninstall", event.getPackageName());
        assertEquals(800L, event.getVersionCode());
    }
}
