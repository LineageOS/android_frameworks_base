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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ClipData;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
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
     * Why this class needs to test all combinations of
     * {@link android.security.Flags#FLAG_CONTENT_URI_PERMISSION_APIS}:
     *
     * <p>Although tests in this class don't directly query the flag, its value
     * is needed for {@link UriGrantsManagerInternal#checkGrantUriPermissionFromIntent}. This is
     * particularly important for host side tests (Ravenwood), which cannot read flag values from
     * the device and must have them set explicitly.
     */
    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(
                android.security.Flags.FLAG_CONTENT_URI_PERMISSION_APIS);
    }

    public UriGrantsManagerServiceTest(FlagsParameterization flags) {
        mSetFlagsRule = new SetFlagsRule(NULL_DEFAULT, flags);
    }

    @Rule
    public final SetFlagsRule mSetFlagsRule;

    private UriGrantsMockContext mContext;
    private UriGrantsManagerInternal mService;
    private UriGrantsManagerService mServiceImplementation;

    // we expect the following only during grant if a grant is expected
    private void verifyNoVisibilityGrant() {
        verify(mContext.mPmInternal, never()).grantImplicitAccess(
                anyInt(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
    }

    @Before
    public void setUp() throws Exception {
        mContext = new UriGrantsMockContext();
        mServiceImplementation = UriGrantsManagerService.createForTest(mContext.getFilesDir());
        mService = mServiceImplementation.getLocalService();
    }

    /**
     * Verify that a camera sharing a normally-private photo with a social media
     * app in the same user issues a grant.
     */
    @Test
    public void testNeeded_normal_sameUser() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);
        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PHOTO_1, FLAG_READ);

        final NeededUriGrants needed = mService.checkGrantUriPermissionFromIntent(
                intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY);
        assertEquals(PKG_SOCIAL, needed.targetPkg);
        assertEquals(UID_PRIMARY_SOCIAL, needed.targetUid);
        assertEquals(FLAG_READ, needed.flags);
        assertEquals(asSet(expectedGrant), needed.uris);
        verifyNoVisibilityGrant();
    }

    /**
     * Verify that a camera sharing a normally-private photo with a social media
     * app in a different user issues a grant.
     */
    @Test
    public void testNeeded_normal_differentUser() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);
        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PHOTO_1, FLAG_READ);

        final NeededUriGrants needed = mService.checkGrantUriPermissionFromIntent(
                intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_SECONDARY);
        assertEquals(PKG_SOCIAL, needed.targetPkg);
        assertEquals(UID_SECONDARY_SOCIAL, needed.targetUid);
        assertEquals(FLAG_READ, needed.flags);
        assertEquals(asSet(expectedGrant), needed.uris);
        verifyNoVisibilityGrant();
    }

    /**
     * No need to issue grants for public authorities.
     */
    @Test
    public void testNeeded_public() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PUBLIC).addFlags(FLAG_READ);
        final NeededUriGrants needed = mService.checkGrantUriPermissionFromIntent(
                intent, UID_PRIMARY_PUBLIC, PKG_SOCIAL, USER_PRIMARY);
        assertNull(needed);
        verify(mContext.mPmInternal).grantImplicitAccess(eq(USER_PRIMARY), isNull(), eq(
                UserHandle.getAppId(UID_PRIMARY_SOCIAL)), eq(UID_PRIMARY_PUBLIC), eq(false));
    }

    /**
     * But we're willing to issue grants to public authorities when crossing
     * user boundaries.
     */
    @Test
    public void testNeeded_public_differentUser() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PUBLIC).addFlags(FLAG_READ);
        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PUBLIC, FLAG_READ);

        final NeededUriGrants needed = mService.checkGrantUriPermissionFromIntent(
                intent, UID_PRIMARY_PUBLIC, PKG_SOCIAL, USER_SECONDARY);
        assertEquals(PKG_SOCIAL, needed.targetPkg);
        assertEquals(UID_SECONDARY_SOCIAL, needed.targetUid);
        assertEquals(FLAG_READ, needed.flags);
        assertEquals(asSet(expectedGrant), needed.uris);
        verifyNoVisibilityGrant();
    }

    /**
     * Refuse to issue grants for private authorities.
     */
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
     * Verify that {@link ProviderInfo#forceUriPermissions} forces permission
     * grants, even when receiver already holds permission.
     */
    @Test
    public void testNeeded_force() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_FORCE)
                .addFlags(FLAG_READ);
        final NeededUriGrants needed = mService.checkGrantUriPermissionFromIntent(
                intent, UID_PRIMARY_FORCE, PKG_FORCE, USER_PRIMARY);
        assertEquals(asSet(new GrantUri(USER_PRIMARY, URI_FORCE, 0)), needed.uris);
    }

    /**
     * Verify that we can't grant permissions to top level of a provider with
     * complex permission model.
     */
    @Test
    public void testNeeded_complex_top() {
        final Uri uri = Uri.parse("content://" + PKG_COMPLEX + "/");
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(FLAG_READ | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            assertNull(mService.checkGrantUriPermissionFromIntent(
                    intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY));
        }
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(FLAG_READ | FLAG_PREFIX);
            try {
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
                fail();
            } catch (SecurityException expected) {
            }
        }
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(FLAG_READ | FLAG_PERSISTABLE);
            try {
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
                fail();
            } catch (SecurityException expected) {
            }
        }
    }

    /**
     * Verify that we allow special cross-user grants to top level of a provider
     * that normally wouldn't allow it. Only basic permission modes are allowed;
     * advanced modes throw.
     */
    @Test
    public void testNeeded_complex_top_differentUser() {
        final Uri uri = Uri.parse("content://" + PKG_COMPLEX + "/");
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(FLAG_READ);
            final NeededUriGrants needed = mService.checkGrantUriPermissionFromIntent(
                    intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_SECONDARY);
            assertEquals(FLAG_READ, needed.flags);
        }
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(FLAG_READ | FLAG_PREFIX);
            try {
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_SECONDARY);
                fail();
            } catch (SecurityException expected) {
            }
        }
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(FLAG_READ | FLAG_PERSISTABLE);
            try {
                mService.checkGrantUriPermissionFromIntent(
                        intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_SECONDARY);
                fail();
            } catch (SecurityException expected) {
            }
        }
    }

    /**
     * Verify that we can grant permissions to middle level of a provider with
     * complex permission model.
     */
    @Test
    public void testNeeded_complex_middle() {
        final Uri uri = Uri.parse("content://" + PKG_COMPLEX + "/secure/12");
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(FLAG_READ);
            final NeededUriGrants needed = mService.checkGrantUriPermissionFromIntent(
                    intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
            assertEquals(asSet(new GrantUri(USER_PRIMARY, uri, 0)), needed.uris);
        }
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(FLAG_READ | FLAG_PREFIX);
            final NeededUriGrants needed = mService.checkGrantUriPermissionFromIntent(
                    intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
            assertEquals(asSet(new GrantUri(USER_PRIMARY, uri, FLAG_PREFIX)), needed.uris);
        }
        {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(FLAG_READ | FLAG_PERSISTABLE);
            final NeededUriGrants needed = mService.checkGrantUriPermissionFromIntent(
                    intent, UID_PRIMARY_COMPLEX, PKG_SOCIAL, USER_PRIMARY);
            assertEquals(asSet(new GrantUri(USER_PRIMARY, uri, 0)), needed.uris);
        }
    }

    /**
     * Verify that when we try sending a list of mixed items that the actual
     * grants are verified based on the capabilities of the caller.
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
            final NeededUriGrants nug = mService.checkGrantUriPermissionFromIntent(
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
            final NeededUriGrants nug = mService.checkGrantUriPermissionFromIntent(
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
     * Verify that two overlapping owners require separate grants and that they
     * don't interfere with each other.
     */
    @Test
    public void testGrant_overlap() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);

        final UriPermissionOwner activity = new UriPermissionOwner(mService, "activity");
        final UriPermissionOwner service = new UriPermissionOwner(mService, "service");

        final GrantUri expectedGrant = new GrantUri(USER_PRIMARY, URI_PHOTO_1, FLAG_READ);

        // Grant read via activity and write via service
        mService.grantUriPermissionUncheckedFromIntent(mService.checkGrantUriPermissionFromIntent(
                intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY), activity);
        mService.grantUriPermissionUncheckedFromIntent(mService.checkGrantUriPermissionFromIntent(
                intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY), service);

        // Verify that everything is good with the world
        assertTrue(mService.checkUriPermission(expectedGrant, UID_PRIMARY_SOCIAL, FLAG_READ,
                /* isFullAccessForContentUri */ false));

        // Finish activity; service should hold permission
        activity.removeUriPermissions();
        assertTrue(mService.checkUriPermission(expectedGrant, UID_PRIMARY_SOCIAL, FLAG_READ,
                /* isFullAccessForContentUri */ false));

        // And finishing service should wrap things up
        service.removeUriPermissions();
        assertFalse(mService.checkUriPermission(expectedGrant, UID_PRIMARY_SOCIAL, FLAG_READ,
                /* isFullAccessForContentUri */ false));
    }

    @Test
    public void testCheckAuthorityGrants() {
        final Intent intent = new Intent(Intent.ACTION_VIEW, URI_PHOTO_1).addFlags(FLAG_READ);
        final UriPermissionOwner owner = new UriPermissionOwner(mService, "primary");

        final ProviderInfo cameraInfo = mContext.mPmInternal.resolveContentProvider(
                PKG_CAMERA, 0, USER_PRIMARY, Process.SYSTEM_UID);

        // By default no social can see any camera
        assertFalse(mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL,
                cameraInfo, USER_PRIMARY, true));
        assertFalse(mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL,
                cameraInfo, USER_SECONDARY, true));
        assertFalse(mService.checkAuthorityGrants(UID_SECONDARY_SOCIAL,
                cameraInfo, USER_PRIMARY, true));
        assertFalse(mService.checkAuthorityGrants(UID_SECONDARY_SOCIAL,
                cameraInfo, USER_SECONDARY, true));

        // Granting primary camera to primary social
        mService.grantUriPermissionUncheckedFromIntent(mService.checkGrantUriPermissionFromIntent(
                intent, UID_PRIMARY_CAMERA, PKG_SOCIAL, USER_PRIMARY), owner);
        assertTrue(mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL,
                cameraInfo, USER_PRIMARY, true));
        assertFalse(mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL,
                cameraInfo, USER_SECONDARY, true));
        assertFalse(mService.checkAuthorityGrants(UID_SECONDARY_SOCIAL,
                cameraInfo, USER_PRIMARY, true));
        assertFalse(mService.checkAuthorityGrants(UID_SECONDARY_SOCIAL,
                cameraInfo, USER_SECONDARY, true));

        // Granting secondary camera to primary social
        mService.grantUriPermissionUncheckedFromIntent(mService.checkGrantUriPermissionFromIntent(
                intent, UID_SECONDARY_CAMERA, PKG_SOCIAL, USER_PRIMARY), owner);
        assertTrue(mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL,
                cameraInfo, USER_PRIMARY, true));
        assertTrue(mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL,
                cameraInfo, USER_SECONDARY, true));
        assertFalse(mService.checkAuthorityGrants(UID_SECONDARY_SOCIAL,
                cameraInfo, USER_PRIMARY, true));
        assertFalse(mService.checkAuthorityGrants(UID_SECONDARY_SOCIAL,
                cameraInfo, USER_SECONDARY, true));

        // And releasing the grant means we lose access
        owner.removeUriPermissions();
        assertFalse(mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL,
                cameraInfo, USER_PRIMARY, true));
        assertFalse(mService.checkAuthorityGrants(UID_PRIMARY_SOCIAL,
                cameraInfo, USER_SECONDARY, true));
    }

    @Test
    @AsbSecurityTest(cveBugId = 262884935)
    @EnableFlags(android.permission.flags.Flags.FLAG_URI_GRANT_ATTRIBUTE_SIZE_CHECK_ENABLED)
    public void testPersistence_skipsMaliciouslyLongUri() throws Exception {
        final Uri safeUri = Uri.parse("content://com.example.safe/data");
        final GrantUri safeGrantUri = new GrantUri(USER_PRIMARY, safeUri, FLAG_READ);
        final UriPermission safePerm = new UriPermission(PKG_SOCIAL, PKG_CAMERA,
                UID_PRIMARY_CAMERA, safeGrantUri);
        // Create a Long URI (> XML serializer max string attr length)
        final String longString = new String(new char[65_536]).replace('\0', 'x');
        final Uri longUri = Uri.parse("content://com.example.long/" + longString);
        final GrantUri longGrantUri = new GrantUri(USER_PRIMARY, longUri, FLAG_READ);
        final UriPermission longPerm = new UriPermission(PKG_SOCIAL, PKG_CAMERA,
                UID_PRIMARY_CAMERA, longGrantUri);
        final UriPermission.Snapshot safeSnapshot = new UriPermission.Snapshot(safePerm);
        final UriPermission.Snapshot longSnapshot = new UriPermission.Snapshot(longPerm);
        final ArrayList<UriPermission.Snapshot> persistList = new ArrayList<>();
        persistList.add(safeSnapshot);
        persistList.add(longSnapshot);

        mServiceImplementation.writeGrantedUriPermissionWithSnapshot(
                null, System.currentTimeMillis(), persistList);

        File targetFile = new File(mContext.getFilesDir(), "urigrants.xml");
        String fileContent = readFileToString(targetFile);
        assertTrue("Safe URI should be written to disk",
                fileContent.contains("com.example.safe/data"));
        assertFalse("Malicious/Long URI should NOT be written to disk",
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

    private String readFileToString(File file) throws Exception {
        FileInputStream fis = new FileInputStream(file);
        byte[] data = new byte[(int) file.length()];
        fis.read(data);
        fis.close();
        return new String(data, StandardCharsets.UTF_8);
    }

    @Test
    @AsbSecurityTest(cveBugId = 371192522)
    public void testCheckUriPermission_danglingGrant() {
        final int userId = USER_PRIMARY;
        final String authority = "dangling.authority";
        final Uri uri = Uri.parse("content://" + authority + "/");
        final GrantUri grantUri = new GrantUri(userId, uri, FLAG_READ);

        final ProviderInfo cameraProvider =
                createMockProvider(PKG_CAMERA, authority, UID_PRIMARY_CAMERA, true);

        when(mContext.mPmInternal.resolveContentProvider(
                eq(authority), anyLong(), eq(userId), anyInt()))
                .thenReturn(cameraProvider);

        final NeededUriGrants needed = new NeededUriGrants(PKG_CAMERA,
                UID_PRIMARY_CAMERA, FLAG_READ);
        needed.uris.addAll(asSet(grantUri));
        mService.grantUriPermissionUncheckedFromIntent(needed, null);

        assertTrue(mService.checkUriPermission(grantUri, UID_PRIMARY_CAMERA, FLAG_READ,
                /* isFullAccessForContentUri */ true));

        final ProviderInfo socialProvider =
                createMockProvider(PKG_SOCIAL, authority, UID_PRIMARY_SOCIAL, false);

        when(mContext.mPmInternal.resolveContentProvider(
                eq(authority), anyLong(), eq(userId), anyInt()))
                .thenReturn(socialProvider);

        assertFalse("Grant should be invalid because owner package changed",
                mService.checkUriPermission(grantUri, UID_PRIMARY_CAMERA, FLAG_READ,
                        /* isFullAccessForContentUri */ true));
    }

    /**
     * Regression test for b/513734504.
     *
     * <p>Root must keep its unconditional access even when the authority has no registered
     * content provider. Resolving the provider eagerly and denying on a null result broke
     * {@code CtsContentTestCases android.content.cts.ContextTest#testCheckUriPermissions}, which
     * queries the undeclared {@code ctstest1}/{@code ctstest2} authorities as uid 0.
     */
    @Test
    public void testCheckUriPermission_rootAllowedWhenProviderMissing() {
        final Uri uri = Uri.parse("content://no.such.authority/");
        final GrantUri grantUri = new GrantUri(USER_PRIMARY, uri, FLAG_READ);

        assertTrue("Root must retain access when the authority has no provider",
                mService.checkUriPermission(grantUri, Process.ROOT_UID, FLAG_READ,
                        /* isFullAccessForContentUri */ false));
    }

    /**
     * Regression test for b/513734504.
     *
     * <p>A grant whose authority no longer resolves to any provider (e.g. the provider was
     * removed by an update) must keep resolving the way it did before the package name check was
     * introduced. There is no provider left to impersonate in that state, so denying the grant
     * would be a behaviour change without any security benefit.
     */
    @Test
    public void testCheckUriPermission_grantHonouredWhenProviderRemoved() {
        final String authority = "dangling.authority";
        final Uri uri = Uri.parse("content://" + authority + "/");
        final GrantUri grantUri = new GrantUri(USER_PRIMARY, uri, FLAG_READ);

        // The grant is issued while the provider is still installed.
        when(mContext.mPmInternal.resolveContentProvider(
                eq(authority), anyLong(), eq(USER_PRIMARY), anyInt()))
                .thenReturn(createMockProvider(PKG_CAMERA, authority, UID_PRIMARY_CAMERA, true));

        final NeededUriGrants needed =
                new NeededUriGrants(PKG_SOCIAL, UID_PRIMARY_SOCIAL, FLAG_READ);
        needed.uris.addAll(asSet(grantUri));
        mService.grantUriPermissionUncheckedFromIntent(needed, null);

        assertTrue(mService.checkUriPermission(grantUri, UID_PRIMARY_SOCIAL, FLAG_READ,
                /* isFullAccessForContentUri */ false));

        // The provider is then removed, leaving the grant dangling with nothing to compare
        // against. The grant must still be honoured.
        when(mContext.mPmInternal.resolveContentProvider(
                eq(authority), anyLong(), eq(USER_PRIMARY), anyInt()))
                .thenReturn(null);

        assertTrue("Grant must survive when the authority no longer has a provider",
                mService.checkUriPermission(grantUri, UID_PRIMARY_SOCIAL, FLAG_READ,
                        /* isFullAccessForContentUri */ false));
    }

    /**
     * Regression test for b/509793763.
     *
     * <p>Callers are allowed to pass a null {@link Uri}; resolving the authority must not
     * dereference it.
     *
     * <p>The calling uid deliberately holds an unrelated grant here, so that its entry in
     * {@code mGrantedUriPermissions} is non-empty and the lookup actually reaches
     * {@link GrantUri#hashCode()}. Without a grant the check exits early and the null Uri is
     * never dereferenced, which makes the test pass for the wrong reason.
     */
    @Test
    public void testCheckUriPermission_nullUriDoesNotThrow() {
        final String authority = URI_PHOTO_1.getAuthority();
        when(mContext.mPmInternal.resolveContentProvider(
                eq(authority), anyLong(), eq(USER_PRIMARY), anyInt()))
                .thenReturn(createMockProvider(PKG_CAMERA, authority, UID_PRIMARY_CAMERA, true));

        final NeededUriGrants needed =
                new NeededUriGrants(PKG_SOCIAL, UID_PRIMARY_SOCIAL, FLAG_READ);
        needed.uris.addAll(asSet(new GrantUri(USER_PRIMARY, URI_PHOTO_1, FLAG_READ)));
        mService.grantUriPermissionUncheckedFromIntent(needed, null);

        final GrantUri nullGrantUri = new GrantUri(USER_PRIMARY, null, FLAG_READ);

        assertFalse(mService.checkUriPermission(nullGrantUri, UID_PRIMARY_SOCIAL, FLAG_READ,
                /* isFullAccessForContentUri */ false));
    }

    /**
     * Regression test for b/509793763.
     *
     * <p>Root must not be able to trip the null Uri path either. Root short-circuits the grant
     * lookup, so without an explicit guard it falls straight through to the Data Leak Prevention
     * check, which dereferences the Uri.
     */
    @Test
    public void testCheckUriPermission_nullUriRootDoesNotThrow() {
        final GrantUri nullGrantUri = new GrantUri(USER_PRIMARY, null, FLAG_READ);

        assertFalse(mService.checkUriPermission(nullGrantUri, Process.ROOT_UID, FLAG_READ,
                /* isFullAccessForContentUri */ false));
    }

    private ProviderInfo createMockProvider(
            String packageName, String authority, int uid, boolean exported) {
        ProviderInfo provider = new ProviderInfo();
        provider.packageName = packageName;
        provider.authority = authority;
        provider.exported = exported;
        provider.grantUriPermissions = true;
        provider.applicationInfo = new ApplicationInfo();
        provider.applicationInfo.uid = uid;
        return provider;
    }

    private static <T> Set<T> asSet(T... values) {
        return new ArraySet<T>(Arrays.asList(values));
    }
}
