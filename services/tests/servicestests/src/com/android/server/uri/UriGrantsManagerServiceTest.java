/*
 * Copyright (C) 2020 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.server.uri;

import static android.platform.test.flag.junit.SetFlagsRule.DefaultInitValueType.NULL_DEFAULT;

import static com.android.server.uri.UriGrantsMockContext.FLAG_PERSISTABLE;
import static com.android.server.uri.UriGrantsMockContext.FLAG_PREFIX;
import static com.android.server.uri.UriGrantsMockContext.FLAG_READ;
import static com.android.server.uri.UriGrantsMockContext.PKG_CAMERA;
import static com.android.server.uri.UriGrantsMockContext.PKG_COMPLEX;
import static com.android.server.uri.UriGrantsMockContext.PKG_FORCE;
import static com.android.server.uri.UriGrantsMockContext.PKG_SOCIAL;
import static com.android.server.uri.UriGrantsMockContext.UID_PRIMARY_CAMERA;
import static com.android.server.uri.UriGrantsMockContext.UID_PRIMARY_COMPLEX;
import static com.android.server.uri.UriGrantsMockContext.UID_PRIMARY_FORCE;
import static com.android.server.uri.UriGrantsMockContext.UID_PRIMARY_PRIVATE;
import static com.android.server.uri.UriGrantsMockContext.UID_PRIMARY_PUBLIC;
import static com.android.server.uri.UriGrantsMockContext.UID_PRIMARY_SOCIAL;
import static com.android.server.uri.UriGrantsMockContext.UID_SECONDARY_CAMERA;
import static com.android.server.uri.UriGrantsMockContext.UID_SECONDARY_SOCIAL;
import static com.android.server.uri.UriGrantsMockContext.URI_FORCE;
import static com.android.server.uri.UriGrantsMockContext.URI_PHOTO_1;
import static com.android.server.uri.UriGrantsMockContext.URI_PRIVATE;
import static com.android.server.uri.UriGrantsMockContext.URI_PUBLIC;
import static com.android.server.uri.UriGrantsMockContext.USER_PRIMARY;
import static com.android.server.uri.UriGrantsMockContext.USER_SECONDARY;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.admin.dataleakprevention.DataLeakPreventionVerdictAllow;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictBlock;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Process;
import android.os.UserHandle;
import android.platform.test.annotations.AsbSecurityTest;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArraySet;
import android.util.Xml;

import com.android.modules.utils.TypedXmlPullParser;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

@RunWith(Parameterized.class)
public class UriGrantsManagerServiceTest {
    /**
     * Why this class needs to test all combinations of {@link
     * android.security.Flags#FLAG_CONTENT_URI_PERMISSION_APIS}:
     *
     * <p>Although tests in this class don't directly query the flag, its value is needed for {@link
     * UriGrantsManagerInternal#checkGrantUriPermissionFromIntent}. This is particularly important
     * for host side tests (Ravenwood), which cannot read flag values from the device and must have
     * them set explicitly.
     */
    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(
                android.security.Flags.FLAG_CONTENT_URI_PERMISSION_APIS);
    }

    public UriGrantsManagerServiceTest(FlagsParameterization flags) {
        mSetFlagsRule = new SetFlagsRule(NULL_DEFAULT, flags);
    }

    @Rule public final SetFlagsRule mSetFlagsRule;

    private UriGrantsMockContext mContext;
    private UriGrantsManagerInternal mService;
    private UriGrantsManagerService mServiceImplementation;

    // we expect the following only during grant if a grant is expected
    private void verifyNoVisibilityGrant() {
        verify(mContext.mPmInternal, never())
                .grantImplicitAccess(
                        anyInt(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
    }

    @Before
    public void setUp() throws Exception {
        mContext = new UriGrantsMockContext();
        mServiceImplementation = UriGrantsManagerService.createForTest(mContext.getFilesDir());
        mService = mServiceImplementation.getLocalService();
    }

    /**
     * Verify that a camera sharing a normally-private photo with a social media app in the same
     * user issues a grant.
     */
    @Test
    public void testNeeded_normal_sameUser() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);
        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PHOTO_1, FLAG_READ);

        final NeededUriGrants needed =
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY);
        assertEquals(PKG_SOCIAL, needed.targetPkg);
        assertEquals(UID_PRIMARY_SOCIAL, needed.targetUid);
        assertEquals(FLAG_READ, needed.flags);
        assertEquals(asSet(expectedGrant), needed.uris);
        verifyNoVisibilityGrant();
    }

    /**
     * Verify that a camera sharing a normally-private photo with a social media app in a different
     * user issues a grant.
     */
    @Test
    public void testNeeded_normal_differentUser() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);
        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PHOTO_1, FLAG_READ);

        final NeededUriGrants needed =
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_SECONDARY);
        assertEquals(PKG_SOCIAL, needed.targetPkg);
        assertEquals(UID_SECONDARY_SOCIAL, needed.targetUid);
        assertEquals(FLAG_READ, needed.flags);
        assertEquals(asSet(expectedGrant), needed.uris);
        verifyNoVisibilityGrant();
    }

    /** No need to issue grants for public authorities. */
    @Test
    public void testNeeded_public() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PUBLIC).addFlags(FLAG_READ);
        final NeededUriGrants needed =
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_PUBLIC, PKG_SOCIAL, USER_PRIMARY);
        assertNull(needed);
        verify(mContext.mPmInternal)
                .grantImplicitAccess(
                        eq(USER_PRIMARY),
                        isNull(),
                        eq(UserHandle.getAppId(UID_PRIMARY_SOCIAL)),
                        eq(UID_PRIMARY_PUBLIC),
                        eq(false));
    }

    /** But we're willing to issue grants to public authorities when crossing user boundaries. */
    @Test
    public void testNeeded_public_differentUser() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PUBLIC).addFlags(FLAG_READ);
        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PUBLIC, FLAG_READ);

        final NeededUriGrants needed =
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_PUBLIC, PKG_SOCIAL, USER_SECONDARY);
        assertEquals(PKG_SOCIAL, needed.targetPkg);
        assertEquals(UID_SECONDARY_SOCIAL, needed.targetUid);
        assertEquals(FLAG_READ, needed.flags);
        assertEquals(asSet(expectedGrant), needed.uris);
        verifyNoVisibilityGrant();
    }

    /** Refuse to issue grants for private authorities. */
    @Test
    public void testNeeded_private() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PRIVATE).addFlags(FLAG_READ);
        try {
            mService.checkGrantUriPermissionFromIntent(
                    intent, UID_PRIMARY_PRIVATE, PKG_SOCIAL, USER_PRIMARY);
            fail();
        } catch (SecurityException expected) {
        }
    }

    /**
     * Verify that {@link ProviderInfo#forceUriPermissions} forces permission grants, even when
     * receiver already holds permission.
     */
    @Test
    public void testNeeded_force() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_FORCE).addFlags(FLAG_READ);
        final NeededUriGrants needed =
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_FORCE, PKG_FORCE, USER_PRIMARY);
        assertEquals(asSet(new GrantUri(USER_PRIMARY, URI_FORCE, 0)), needed.uris);
    }

    /**
     * Verify that we can't grant permissions to top level of a provider with complex permission
     * model.
     */
    @Test
    public void testNeeded_complex_top() {
        final Uri uri = Uri.parse("content://" + PKG_COMPLEX + "/");
        {
            final Intent intent =
                    new Intent(Intent.ACTION_VIEW, uri)
                            .addFlags(FLAG_READ | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            assertNull(
                    mService.checkGrantUriPermissionFromIntent(
                            intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY));
        }
        {
            final Intent intent =
                    new Intent(Intent.ACTION_VIEW, uri).addFlags(FLAG_READ | FLAG_PREFIX);
            try {
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
                fail();
            } catch (SecurityException expected) {
            }
        }
        {
            final Intent intent =
                    new Intent(Intent.ACTION_VIEW, uri).addFlags(FLAG_READ | FLAG_PERSISTABLE);
            try {
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
                fail();
            } catch (SecurityException expected) {
            }
        }
    }

    /**
     * Verify that we allow special cross-user grants to top level of a provider that normally
     * wouldn't allow it. Only basic permission modes are allowed; advanced modes throw.
     */
    @Test
    public void testNeeded_complex_top_differentUser() {
        final Uri uri = Uri.parse("content://" + PKG_COMPLEX + "/");
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri).addFlags(FLAG_READ);
            final NeededUriGrants needed =
                    mService.checkGrantUriPermissionFromIntent(
                            intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_SECONDARY);
            assertEquals(FLAG_READ, needed.flags);
        }
        {
            final Intent intent =
                    new Intent(Intent.ACTION_VIEW, uri).addFlags(FLAG_READ | FLAG_PREFIX);
            try {
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_SECONDARY);
                fail();
            } catch (SecurityException expected) {
            }
        }
        {
            final Intent intent =
                    new Intent(Intent.ACTION_VIEW, uri).addFlags(FLAG_READ | FLAG_PERSISTABLE);
            try {
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_SECONDARY);
                fail();
            } catch (SecurityException expected) {
            }
        }
    }

    /**
     * Verify that we can grant permissions to middle level of a provider with complex permission
     * model.
     */
    @Test
    public void testNeeded_complex_middle() {
        final Uri uri = Uri.parse("content://" + PKG_COMPLEX + "/secure/12");
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri).addFlags(FLAG_READ);
            final NeededUriGrants needed =
                    mService.checkGrantUriPermissionFromIntent(
                            intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
            assertEquals(asSet(new GrantUri(USER_PRIMARY, uri, 0)), needed.uris);
        }
        {
            final Intent intent =
                    new Intent(Intent.ACTION_VIEW, uri).addFlags(FLAG_READ | FLAG_PREFIX);
            final NeededUriGrants needed =
                    mService.checkGrantUriPermissionFromIntent(
                            intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
            assertEquals(asSet(new GrantUri(USER_PRIMARY, uri, FLAG_PREFIX)), needed.uris);
        }
        {
            final Intent intent =
                    new Intent(Intent.ACTION_VIEW, uri).addFlags(FLAG_READ | FLAG_PERSISTABLE);
            final NeededUriGrants needed =
                    mService.checkGrantUriPermissionFromIntent(
                            intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
            assertEquals(asSet(new GrantUri(USER_PRIMARY, uri, 0)), needed.uris);
        }
    }

    /**
     * Verify that when we try sending a list of mixed items that the actual grants are verified
     * based on the capabilities of the caller.
     */
    @Test
    public void testNeeded_mixedPersistable() {
        final ClipData clip = ClipData.newRawUri("test", URI_PHOTO_1);
        clip.addItem(new ClipData.Item(URI_PUBLIC));

        final Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.addFlags(FLAG_READ | FLAG_PERSISTABLE);
        intent.setClipData(clip);

        {
            // The camera package shouldn't be able to see other packages or their providers,
            // so make sure the grant only succeeds for the camera's URIs.
            final NeededUriGrants nug =
                    mService.checkGrantUriPermissionFromIntent(
                            intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY);
            if (nug != null && nug.uris != null) {
                for (GrantUri gu : nug.uris) {
                    if (!gu.uri.getAuthority().equals(PKG_CAMERA)) {
                        fail();
                    }
                }
            }
        }
        {
            // The camera package shouldn't be able to see other packages or their providers,
            // so make sure the grant only succeeds for the camera's URIs.
            final NeededUriGrants nug =
                    mService.checkGrantUriPermissionFromIntent(
                            intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_SECONDARY);
            if (nug != null && nug.uris != null) {
                for (GrantUri gu : nug.uris) {
                    if (!gu.uri.getAuthority().equals(PKG_CAMERA)) {
                        fail();
                    }
                }
            }
        }
    }

    /**
     * Verify that two overlapping owners require separate grants and that they don't interfere with
     * each other.
     */
    @Test
    public void testGrant_overlap() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);

        final UriPermissionOwner activity = new UriPermissionOwner(mService, "activity");
        final UriPermissionOwner service = new UriPermissionOwner(mService, "service");

        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PHOTO_1, FLAG_READ);

        // Grant read via activity and write via service
        mService.grantUriPermissionUncheckedFromIntent(
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY),
                activity);
        mService.grantUriPermissionUncheckedFromIntent(
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY),
                service);

        // Verify that everything is good with the world
        assertTrue(
                mService.checkUriPermission(
                        expectedGrant,
                        UID_PRIMARY_SOCIAL,
                        FLAG_READ,
                        /* isFullAccessForContentUri */ false));

        // Finish activity; service should hold permission
        activity.removeUriPermissions();
        assertTrue(
                mService.checkUriPermission(
                        expectedGrant,
                        UID_PRIMARY_SOCIAL,
                        FLAG_READ,
                        /* isFullAccessForContentUri */ false));

        // And finishing service should wrap things up
        service.removeUriPermissions();
        assertFalse(
                mService.checkUriPermission(
                        expectedGrant,
                        UID_PRIMARY_SOCIAL,
                        FLAG_READ,
                        /* isFullAccessForContentUri */ false));
    }

    @Test
    @EnableFlags(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testCheckUriPermission_dlpBlocked() {
        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PHOTO_1, FLAG_READ);

        // Mock DLP for Check to return Block
        when(mContext.mDlpmi.isDataTransferDataLeakPreventionEnabled(USER_PRIMARY))
                .thenReturn(true);
        DataLeakPreventionVerdictBlock blockVerdict = new DataLeakPreventionVerdictBlock();
        when(mContext.mDlpmi.checkContentUriPermissionCheck(
                        eq(URI_PHOTO_1), eq(UID_PRIMARY_SOCIAL), any()))
                .thenReturn(blockVerdict);

        // Mock DLP for Grant to return Allow (so grant succeeds)
        DataLeakPreventionVerdictAllow allowVerdict = new DataLeakPreventionVerdictAllow();
        when(mContext.mDlpmi.checkContentUriPermissionGrant(
                        eq(URI_PHOTO_1), eq(UID_PRIMARY_SOCIAL), any()))
                .thenReturn(allowVerdict);

        // First grant permission normally so we can test checkUriPermission
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);
        final UriPermissionOwner owner = new UriPermissionOwner(mService, "test");
        mService.grantUriPermissionUncheckedFromIntent(
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY),
                owner);

        // Verify that DLP blocks access even if explicitly granted
        assertFalse(
                mService.checkUriPermission(
                        expectedGrant,
                        UID_PRIMARY_SOCIAL,
                        FLAG_READ,
                        /* isFullAccessForContentUri */ false));
        // Verify that DLP is checked.
        verify(mContext.mDlpmi)
                .checkContentUriPermissionCheck(eq(URI_PHOTO_1), eq(UID_PRIMARY_SOCIAL), any());
    }

    @Test
    @EnableFlags(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testCheckUriPermission_dlpAllowed() {
        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PHOTO_1, FLAG_READ);

        // Mock DLP for Check to return Allow
        when(mContext.mDlpmi.isDataTransferDataLeakPreventionEnabled(USER_PRIMARY))
                .thenReturn(true);
        DataLeakPreventionVerdictAllow allowVerdict = new DataLeakPreventionVerdictAllow();
        when(mContext.mDlpmi.checkContentUriPermissionCheck(
                        eq(URI_PHOTO_1), eq(UID_PRIMARY_SOCIAL), any()))
                .thenReturn(allowVerdict);

        // Mock DLP for Grant to return Allow
        when(mContext.mDlpmi.checkContentUriPermissionGrant(
                        eq(URI_PHOTO_1), eq(UID_PRIMARY_SOCIAL), any()))
                .thenReturn(allowVerdict);

        // First grant permission normally so we can test checkUriPermission
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);
        final UriPermissionOwner owner = new UriPermissionOwner(mService, "test");
        mService.grantUriPermissionUncheckedFromIntent(
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY),
                owner);

        // Verify that access is allowed when DLP allows
        assertTrue(
                mService.checkUriPermission(
                        expectedGrant,
                        UID_PRIMARY_SOCIAL,
                        FLAG_READ,
                        /* isFullAccessForContentUri */ false));
        // Verify that DLP is checked.
        verify(mContext.mDlpmi)
                .checkContentUriPermissionCheck(eq(URI_PHOTO_1), eq(UID_PRIMARY_SOCIAL), any());
    }

    @Test
    @EnableFlags(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testCheckGrantUriPermission_dlpBlocked() {
        // Mock DLP to enable checking and return Block
        when(mContext.mDlpmi.isDataTransferDataLeakPreventionEnabled(USER_PRIMARY))
                .thenReturn(true);
        DataLeakPreventionVerdictBlock blockVerdict = new DataLeakPreventionVerdictBlock();
        when(mContext.mDlpmi.checkContentUriPermissionGrant(
                        eq(URI_PHOTO_1), eq(UID_PRIMARY_SOCIAL), any()))
                .thenReturn(blockVerdict);

        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);

        try {
            mService.checkGrantUriPermissionFromIntent(
                    intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY);
            fail("Expected SecurityException");
        } catch (SecurityException e) {
            // Expected
            assertTrue(e.getMessage().contains("Data Leak Prevention policy blocked URI grant"));
        }
    }

    @Test
    public void testCheckAuthorityGrants() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);
        final UriPermissionOwner owner = new UriPermissionOwner(mService, "primary");

        final ProviderInfo cameraInfo =
                mContext.mPmInternal.resolveContentProvider(
                        PKG_CAMERA, 0, USER_PRIMARY, Process.SYSTEM_UID);

        // By default no social can see any camera
        assertFalse(
                mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL, cameraInfo, USER_PRIMARY, true));
        assertFalse(
                mService.checkAuthorityGrants(
                        UID_PRIMARY_SOCIAL, cameraInfo, USER_SECONDARY, true));
        assertFalse(
                mService.checkAuthorityGrants(
                        UID_SECONDARY_SOCIAL, cameraInfo, USER_PRIMARY, true));
        assertFalse(
                mService.checkAuthorityGrants(
                        UID_SECONDARY_SOCIAL, cameraInfo, USER_SECONDARY, true));

        // Granting primary camera to primary social
        mService.grantUriPermissionUncheckedFromIntent(
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY),
                owner);
        assertTrue(
                mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL, cameraInfo, USER_PRIMARY, true));
        assertFalse(
                mService.checkAuthorityGrants(
                        UID_PRIMARY_SOCIAL, cameraInfo, USER_SECONDARY, true));
        assertFalse(
                mService.checkAuthorityGrants(
                        UID_SECONDARY_SOCIAL, cameraInfo, USER_PRIMARY, true));
        assertFalse(
                mService.checkAuthorityGrants(
                        UID_SECONDARY_SOCIAL, cameraInfo, USER_SECONDARY, true));

        // Granting secondary camera to primary social
        mService.grantUriPermissionUncheckedFromIntent(
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_SECONDARY_CAMERA, PKG_SOCIAL, USER_PRIMARY),
                owner);
        assertTrue(
                mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL, cameraInfo, USER_PRIMARY, true));
        assertTrue(
                mService.checkAuthorityGrants(
                        UID_PRIMARY_SOCIAL, cameraInfo, USER_SECONDARY, true));
        assertFalse(
                mService.checkAuthorityGrants(
                        UID_SECONDARY_SOCIAL, cameraInfo, USER_PRIMARY, true));
        assertFalse(
                mService.checkAuthorityGrants(
                        UID_SECONDARY_SOCIAL, cameraInfo, USER_SECONDARY, true));

        // And releasing the grant means we lose access
        owner.removeUriPermissions();
        assertFalse(
                mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL, cameraInfo, USER_PRIMARY, true));
        assertFalse(
                mService.checkAuthorityGrants(
                        UID_PRIMARY_SOCIAL, cameraInfo, USER_SECONDARY, true));
    }

    @Test
    @AsbSecurityTest(cveBugId = 262884935)
    public void testPersistence_skipsMaliciouslyLongUri() throws Exception {
        final Uri safeUri = Uri.parse("content://com.example.safe/data");
        final GrantUri safeGrantUri = new GrantUri(USER_PRIMARY, safeUri, FLAG_READ);
        final UriPermission safePerm =
                new UriPermission(PKG_SOCIAL, PKG_CAMERA, UID_PRIMARY_CAMERA, safeGrantUri);
        // Create a Long URI (> XML serializer max string attr length)
        final String longString = new String(new char[65_536]).replace('\0', 'x');
        final Uri longUri = Uri.parse("content://com.example.long/" + longString);
        final GrantUri longGrantUri = new GrantUri(USER_PRIMARY, longUri, FLAG_READ);
        final UriPermission longPerm =
                new UriPermission(PKG_SOCIAL, PKG_CAMERA, UID_PRIMARY_CAMERA, longGrantUri);
        final UriPermission.Snapshot safeSnapshot = new UriPermission.Snapshot(safePerm);
        final UriPermission.Snapshot longSnapshot = new UriPermission.Snapshot(longPerm);
        final ArrayList<UriPermission.Snapshot> persistList = new ArrayList<>();
        persistList.add(safeSnapshot);
        persistList.add(longSnapshot);

        mServiceImplementation.writeGrantedUriPermissionWithSnapshot(
                null, System.currentTimeMillis(), persistList);

        File targetFile = new File(mContext.getFilesDir(), "urigrants.xml");
        String fileContent = readFileToString(targetFile);
        assertTrue(
                "Safe URI should be written to disk",
                fileContent.contains("com.example.safe/data"));
        assertFalse(
                "Malicious/Long URI should NOT be written to disk",
                fileContent.contains("com.example.long"));
        FileInputStream fis = new FileInputStream(targetFile);
        try {
            TypedXmlPullParser in = Xml.resolvePullParser(fis);
            int type;
            // Traverse the entire document. If it's malformed, this will throw an exception
            while ((type = in.next()) != TypedXmlPullParser.END_DOCUMENT) {
                // Just iterating through to validate structure
            }
        } catch (XmlPullParserException e) {
            fail("Generated XML is not well-formed: " + e.getMessage());
        } finally {
            fis.close();
        }
    }

    @Test
    public void testNeededUriGrants_retainAll() {
        final Uri uri1 = Uri.parse("content://com.example.provider/1");
        final Uri uri2 = Uri.parse("content://com.example.provider/2");
        final Uri uri3 = Uri.parse("content://com.example.provider/3");

        final GrantUri grantUri1 = new GrantUri(USER_PRIMARY, uri1, FLAG_READ);
        final GrantUri grantUri2 = new GrantUri(USER_PRIMARY, uri2, FLAG_READ);
        final GrantUri grantUri3 = new GrantUri(USER_PRIMARY, uri3, FLAG_READ);

        // Test null case on other
        NeededUriGrants a = new NeededUriGrants(PKG_SOCIAL, UID_PRIMARY_SOCIAL, FLAG_READ);
        a.uris.add(grantUri1);
        assertTrue(a.retainAll(null));
        assertTrue(a.isEmpty());

        // Test empty intersection
        a = new NeededUriGrants(PKG_SOCIAL, UID_PRIMARY_SOCIAL, FLAG_READ);
        NeededUriGrants b = new NeededUriGrants(PKG_SOCIAL, UID_PRIMARY_SOCIAL, FLAG_READ);
        a.uris.add(grantUri1);
        b.uris.add(grantUri2);
        assertTrue(a.retainAll(b));
        assertTrue(a.isEmpty());

        // Test non-empty intersection
        a = new NeededUriGrants(PKG_SOCIAL, UID_PRIMARY_SOCIAL, FLAG_READ);
        b = new NeededUriGrants(PKG_SOCIAL, UID_PRIMARY_SOCIAL, FLAG_READ);
        a.uris.add(grantUri1);
        a.uris.add(grantUri2);
        b.uris.add(grantUri2);
        b.uris.add(grantUri3);

        assertTrue(a.retainAll(b));
        assertFalse(a.isEmpty());
        assertEquals(1, a.uris.size());
        assertTrue(a.uris.contains(grantUri2));
        assertFalse(a.uris.contains(grantUri1));
        assertFalse(a.uris.contains(grantUri3));

        // Test no change intersection
        a = new NeededUriGrants(PKG_SOCIAL, UID_PRIMARY_SOCIAL, FLAG_READ);
        b = new NeededUriGrants(PKG_SOCIAL, UID_PRIMARY_SOCIAL, FLAG_READ);
        a.uris.add(grantUri1);
        b.uris.add(grantUri1);
        b.uris.add(grantUri2);
        assertFalse(a.retainAll(b));
        assertFalse(a.isEmpty());
        assertEquals(1, a.uris.size());
        assertTrue(a.uris.contains(grantUri1));
    }

    private String readFileToString(File file) throws Exception {
        FileInputStream fis = new FileInputStream(file);
        byte[] data = new byte[(int) file.length()];
        fis.read(data);
        fis.close();
        return new String(data, StandardCharsets.UTF_8);
    }

    private static <T> Set<T> asSet(T... values) {
        return new ArraySet<T>(Arrays.asList(values));
    }
}
